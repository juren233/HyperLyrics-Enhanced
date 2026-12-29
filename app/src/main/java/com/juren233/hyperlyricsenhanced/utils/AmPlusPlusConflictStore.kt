/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.utils

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.VisibleForTesting
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.juren233.hyperlyricsenhanced.common.coroutines.ModuleDispatchers
import com.juren233.hyperlyricsenhanced.root.RootApplication
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

/**
 * 进程级 AM++ 共存检测状态源，同时供 Compose 页面、日志分析与 RootApplication 远程偏好同步使用。
 *
 * 所有检测、服务绑定对账与外部结果提交统一收拢至单线程串行 IO 管道：
 * - 避免主线程同步 PackageManager IPC；
 * - 合并同帧多次刷新（在途任务复用 + 最多 1 次尾随刷新），避免并发起多个 `su` 进程；
 * - 未知结果绝不覆盖已确认冲突状态；
 * - 结合服务代次确保远端写入按最新有效值对账并在失败时可重试。
 */
object AmPlusPlusConflictStore {
    private const val REFRESH_DEBOUNCE_MS = 3_000L
    private const val SAME_RESUME_COALESCE_MS = 150L

    @OptIn(ExperimentalCoroutinesApi::class)
    private val defaultSerialDispatcher: CoroutineDispatcher =
        ModuleDispatchers.IO.limitedParallelism(1)

    @Volatile
    private var serialDispatcher: CoroutineDispatcher = defaultSerialDispatcher

    @Volatile
    private var scope: CoroutineScope = CoroutineScope(SupervisorJob() + defaultSerialDispatcher)

    private val mainHandler = Handler(Looper.getMainLooper())
    private val stateLock = Any()
    private val stateVersion = AtomicLong(0L)

    private var committedState: AmPlusPlusConflictState = AmPlusPlusConflictState.unknown()
    private var inFlightJob: Job? = null
    private var inFlightStartedAtMs: Long = 0L
    private var pendingTrailingRefresh: Boolean = false
    private var lastCompletedAtMs: Long = 0L

    @Volatile
    internal var detectProvider: suspend (Context) -> AmPlusPlusConflictState =
        { ctx -> AmPlusPlusConflictDetector.detect(ctx) }

    @Volatile
    internal var reconcileProvider: (Context, Boolean, Long?) -> Boolean =
        { ctx, conflictActive, serviceGen ->
            RootApplication.reconcileAppleMusicFeatureEntry(ctx, conflictActive, serviceGen)
        }

    @Volatile
    internal var clockMsProvider: () -> Long = { SystemClock.elapsedRealtime() }

    @Volatile
    internal var publishUiState: (AmPlusPlusConflictState) -> Unit = { next ->
        if (Looper.myLooper() == Looper.getMainLooper()) {
            state = next
        } else {
            mainHandler.post { state = next }
        }
    }

    var state by mutableStateOf(AmPlusPlusConflictState.unknown())
        private set

    val isActive: Boolean get() = state.active
    val isKnown: Boolean get() = synchronized(stateLock) { committedState.isKnown }

    fun currentStateVersion(): Long = stateVersion.get()

    fun refresh(context: Context, force: Boolean = false) {
        val appContext = context.applicationContext ?: context
        val now = clockMsProvider()
        synchronized(stateLock) {
            if (inFlightJob?.isActive == true) {
                if (force && now - inFlightStartedAtMs >= SAME_RESUME_COALESCE_MS) {
                    pendingTrailingRefresh = true
                }
                return
            }
            if (!force && lastCompletedAtMs > 0L && now - lastCompletedAtMs < REFRESH_DEBOUNCE_MS) {
                return
            }
            inFlightStartedAtMs = now
            pendingTrailingRefresh = false
            inFlightJob = scope.launch {
                runCoalescedRefreshLoop(appContext)
            }
        }
    }

    /** XposedService 每次绑定（含重绑）时在串行管道中完成对账，避免未检测完成前抢先放行。 */
    internal fun onServiceBound(context: Context, serviceGeneration: Long) {
        val appContext = context.applicationContext ?: context
        val needsDetection = synchronized(stateLock) { !committedState.isKnown }
        if (needsDetection) {
            refresh(appContext, force = true)
            return
        }
        scope.launch {
            val snapshot = synchronized(stateLock) { committedState }
            if (snapshot.isKnown) {
                reconcileProvider(appContext, snapshot.active, serviceGeneration)
            }
            val now = clockMsProvider()
            val stale = synchronized(stateLock) {
                lastCompletedAtMs == 0L || now - lastCompletedAtMs >= REFRESH_DEBOUNCE_MS
            }
            if (stale) {
                refresh(appContext, force = false)
            }
        }
    }

    /** 供日志分析等调用方在串行管道中提交观测结果；[expectedVersion] 可拦住过时扫描覆盖较新 DB 结果。 */
    fun submitObservedState(
        context: Context,
        observed: AmPlusPlusConflictState,
        expectedVersion: Long? = null,
    ) {
        val appContext = context.applicationContext ?: context
        scope.launch {
            commitOnSerial(
                appContext = appContext,
                observed = observed,
                expectedVersion = expectedVersion,
                expectedServiceGeneration = RootApplication.currentServiceGeneration(),
            )
        }
    }

    private suspend fun runCoalescedRefreshLoop(appContext: Context) {
        try {
            var keepRunning = true
            while (keepRunning) {
                val detected = runCatching { detectProvider(appContext) }
                    .getOrElse { AmPlusPlusConflictState.unknown() }
                val serviceGen = RootApplication.currentServiceGeneration()
                commitOnSerial(
                    appContext = appContext,
                    observed = detected,
                    expectedVersion = null,
                    expectedServiceGeneration = serviceGen,
                )
                keepRunning = synchronized(stateLock) {
                    lastCompletedAtMs = clockMsProvider()
                    if (pendingTrailingRefresh) {
                        pendingTrailingRefresh = false
                        inFlightStartedAtMs = clockMsProvider()
                        true
                    } else {
                        inFlightJob = null
                        false
                    }
                }
            }
        } finally {
            synchronized(stateLock) {
                if (inFlightJob?.isActive != true) {
                    inFlightJob = null
                    pendingTrailingRefresh = false
                }
            }
        }
    }

    private fun commitOnSerial(
        appContext: Context,
        observed: AmPlusPlusConflictState,
        expectedVersion: Long?,
        expectedServiceGeneration: Long,
    ) {
        val nextState: AmPlusPlusConflictState? = synchronized(stateLock) {
            if (expectedVersion != null && stateVersion.get() != expectedVersion) {
                return@synchronized null
            }
            val current = committedState
            when {
                observed.isKnown -> {
                    committedState = observed
                    stateVersion.incrementAndGet()
                    observed
                }
                // 未知不覆盖已确认状态（尤其不能把已确认冲突降回无冲突）。
                current.isKnown -> current
                // 尚未确认过状态且本次仍未知（如无 Root）：不弹冲突页，仍允许按当前本地开关对账远端。
                else -> current
            }
        }
        if (nextState == null) return
        publishUiState(nextState)
        reconcileProvider(appContext, nextState.active, expectedServiceGeneration)
    }

    @VisibleForTesting
    internal fun setStateForTest(newState: AmPlusPlusConflictState) {
        synchronized(stateLock) {
            inFlightJob?.cancel()
            inFlightJob = null
            pendingTrailingRefresh = false
            lastCompletedAtMs = 0L
            committedState = newState
            stateVersion.incrementAndGet()
        }
        state = newState
    }

    @VisibleForTesting
    internal fun configureForTest(
        dispatcher: CoroutineDispatcher = defaultSerialDispatcher,
        detector: suspend (Context) -> AmPlusPlusConflictState = { ctx -> AmPlusPlusConflictDetector.detect(ctx) },
        reconciler: (Context, Boolean, Long?) -> Boolean = { ctx, conflictActive, gen ->
            RootApplication.reconcileAppleMusicFeatureEntry(ctx, conflictActive, gen)
        },
        clockMs: () -> Long = { SystemClock.elapsedRealtime() },
        uiPublisher: (AmPlusPlusConflictState) -> Unit = { next -> state = next },
    ) {
        synchronized(stateLock) {
            inFlightJob?.cancel()
            inFlightJob = null
            pendingTrailingRefresh = false
            lastCompletedAtMs = 0L
            committedState = AmPlusPlusConflictState.unknown()
            stateVersion.set(0L)
        }
        serialDispatcher = dispatcher
        scope = CoroutineScope(SupervisorJob() + dispatcher)
        detectProvider = detector
        reconcileProvider = reconciler
        clockMsProvider = clockMs
        publishUiState = uiPublisher
        state = AmPlusPlusConflictState.unknown()
    }

    @VisibleForTesting
    internal fun resetForTest() {
        configureForTest(
            dispatcher = defaultSerialDispatcher,
            detector = { ctx -> AmPlusPlusConflictDetector.detect(ctx) },
            reconciler = { ctx, conflictActive, gen ->
                RootApplication.reconcileAppleMusicFeatureEntry(ctx, conflictActive, gen)
            },
            clockMs = { SystemClock.elapsedRealtime() },
            uiPublisher = { next ->
                if (Looper.myLooper() == Looper.getMainLooper()) {
                    state = next
                } else {
                    mainHandler.post { state = next }
                }
            },
        )
    }
}
