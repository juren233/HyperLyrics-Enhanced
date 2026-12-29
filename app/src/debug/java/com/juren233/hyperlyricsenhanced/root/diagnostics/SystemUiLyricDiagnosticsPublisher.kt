/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.diagnostics

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import com.juren233.hyperlyricsenhanced.common.coroutines.ModuleThreads
import com.juren233.hyperlyricsenhanced.common.diagnostics.SystemUiLyricDiagnosticsIpc
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger

/**
 * SystemUI 侧仅 Debug 的诊断快照响应器。
 *
 * - 独立于 `NowPlayingSnapshotPublisher` 预览订阅，按需一次性应答。
 * - 验证请求方仅限 HyperLyrics Enhanced 应用（签名权限 + API 34+ 严格比对发送方 UID，拒绝未知 UID）。
 * - 工作线程按需懒创建，并在 `release()` / 热重载时清理退出。
 */
internal class SystemUiLyricDiagnosticsPublisher(
    private val isAlive: () -> Boolean,
    private val snapshotProvider: () -> SystemUiLyricDiagnosticBuffer.DiagnosticsPayload,
    private val lookupExpectedUid: (Context) -> Int = { ctx ->
        SystemUiLyricDiagnosticsIpc.resolvePackageUid(ctx, SystemUiLyricDiagnosticsIpc.APP_PACKAGE)
    },
    private val sdkInt: Int = Build.VERSION.SDK_INT,
    private val maxWireBytes: Int = SystemUiLyricDiagnosticsIpc.MAX_WIRE_BYTES,
    private val maxRawBytes: Int = SystemUiLyricDiagnosticsIpc.MAX_RAW_PAYLOAD_BYTES,
    workerFactory: () -> Handler = ::defaultWorker,
) {
    private val workerLazy = lazy(workerFactory)
    private val worker: Handler by workerLazy
    private val host: IBinder = Binder()

    @Volatile
    private var released = false

    @Volatile
    private var cachedExpectedUid = -1

    val receiver: BroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (released || !isAlive()) return
            val request = SystemUiLyricDiagnosticsIpc.parseRequest(intent) ?: return
            val senderUid =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                    sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
                ) {
                    sentFromUid
                } else {
                    -1
                }
            val senderPackage =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                    sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
                ) {
                    sentFromPackage
                } else {
                    null
                }
            val appContext = context.applicationContext ?: context
            if (released) return
            worker.post { handle(appContext, request, senderUid, senderPackage) }
        }
    }

    fun release() {
        released = true
        if (!workerLazy.isInitialized()) return
        worker.post {
            worker.removeCallbacksAndMessages(null)
            worker.looper.quitSafely()
        }
    }

    internal fun handle(
        context: Context,
        request: SystemUiLyricDiagnosticsIpc.Request,
        senderUid: Int,
        senderPackage: String? = null,
    ) {
        if (released) return
        val expectedUid = resolveExpectedUid(context)
        if (expectedUid < 0) {
            HookLogger.w(TAG, "[debug] 拒绝诊断请求: reason=app_uid_unavailable")
            return
        }
        if (sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            if (senderUid < 0) {
                HookLogger.w(TAG, "[debug] 拒绝未知 UID 诊断请求: senderUid=$senderUid")
                return
            }
            if (senderUid != expectedUid) {
                HookLogger.w(TAG, "[debug] 拒绝非 HyperLyrics 诊断请求: senderUid=$senderUid expectedUid=$expectedUid")
                return
            }
            if (senderPackage != null && senderPackage != SystemUiLyricDiagnosticsIpc.APP_PACKAGE) {
                HookLogger.w(TAG, "[debug] 拒绝异常包名诊断请求: senderPackage=$senderPackage")
                return
            }
        } else if (senderUid >= 0 && senderUid != expectedUid) {
            HookLogger.w(TAG, "[debug] 拒绝非 HyperLyrics 诊断请求: senderUid=$senderUid expectedUid=$expectedUid")
            return
        }

        if (!isAlive()) {
            sendError(request, "systemui_not_alive")
            return
        }

        val payload = runCatching { snapshotProvider() }
            .onFailure { HookLogger.w(TAG, "[debug] 读取 SystemUI 诊断快照失败", it) }
            .getOrNull()
        if (payload == null) {
            sendError(request, "snapshot_capture_failed")
            return
        }

        val encoded = SystemUiLyricDiagnosticsIpc.encodeBoundedPayload(
            payload = payload,
            maxWireBytes = maxWireBytes,
            maxRawBytes = maxRawBytes,
        )
        if (encoded == null) {
            sendError(request, "payload_too_large")
            return
        }

        runCatching {
            request.receiver.send(
                SystemUiLyricDiagnosticsIpc.RESULT_OK,
                SystemUiLyricDiagnosticsIpc.encodeOkBundle(request.requestId, host, encoded),
            )
        }.onFailure { error ->
            HookLogger.w(TAG, "[debug] 回传 SystemUI 诊断快照失败", error)
        }
    }

    private fun sendError(request: SystemUiLyricDiagnosticsIpc.Request, reason: String) {
        runCatching {
            request.receiver.send(
                SystemUiLyricDiagnosticsIpc.RESULT_ERROR,
                SystemUiLyricDiagnosticsIpc.encodeErrorBundle(request.requestId, host, reason),
            )
        }
    }

    private fun resolveExpectedUid(context: Context): Int {
        val cached = cachedExpectedUid
        if (cached >= 0) return cached
        val resolved = lookupExpectedUid(context)
        if (resolved >= 0) cachedExpectedUid = resolved
        return resolved
    }

    companion object {
        private const val TAG = "SystemUiLyricDiagPub"

        private fun defaultWorker(): Handler {
            val thread: HandlerThread = ModuleThreads.handlerThread("HyperLyrics-LyricDiag").apply { start() }
            return Handler(thread.looper)
        }
    }
}
