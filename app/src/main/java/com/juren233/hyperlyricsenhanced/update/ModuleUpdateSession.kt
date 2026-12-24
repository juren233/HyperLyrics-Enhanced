/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

import android.content.Context
import android.content.Intent
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.utils.UpdateData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.isActive
import java.util.concurrent.atomic.AtomicLong

/**
 * 正在进行的那一次模块更新（关于页点版本号、设置页立即切换、定时自动检查共用）。
 *
 * 更新本身放在不受页面影响的后台任务里跑（[ModuleUpdateRunWorker]），页面离开、App 切到后台都不会停；
 * 这里保存进度给进度弹窗、进度通知用。同一时间只跑一次。
 */
object ModuleUpdateSession {

    data class Running(
        val id: Long,
        val request: ModuleUpdater.Request,
        val progress: ModuleUpdateProgress? = null,
        /** 进度弹窗是否显示；「后台更新」、返回键会把它收起，点进度通知再显示。 */
        val dialogVisible: Boolean,
    ) {
        /** 进入安装那一步后停不下来，「取消更新」置灰。 */
        val cancellable: Boolean get() = progress?.stage != ModuleUpdateProgress.Stage.VERIFY
    }

    private data class Finished(val id: Long, val outcome: ModuleUpdater.Outcome)

    const val ACTION_SHOW_PROGRESS = "com.juren233.hyperlyricsenhanced.action.SHOW_MODULE_UPDATE_PROGRESS"

    private val ids = AtomicLong()
    private val _running = MutableStateFlow<Running?>(null)
    val running: StateFlow<Running?> = _running.asStateFlow()
    private val finished = MutableSharedFlow<Finished>(extraBufferCapacity = 16)

    /** 正在跑的那次更新本身；「取消更新」取消它。 */
    @Volatile
    private var activeRun: Pair<Long, Deferred<ModuleUpdater.Outcome>>? = null

    /** 怎样在后台开始一次更新；测试里换成直接在测试作用域里跑 [execute]。 */
    @Volatile
    var launcher: (Context, Long, ModuleUpdater.Request) -> Unit = { context, id, request ->
        ModuleUpdateRunWorker.enqueue(context, id, request)
    }

    /** 实际执行更新；测试里换成假的。 */
    @Volatile
    var runner: suspend (Context, ModuleUpdater.Request, (ModuleUpdateProgress) -> Unit) -> ModuleUpdater.Outcome =
        { context, request, onProgress -> ModuleUpdater.run(context, request, onProgress = onProgress) }

    /** 带前后台静默标识的内部执行入口；测试替换 [runner] 时自动沿用。 */
    @Volatile
    internal var runnerWithMode: (suspend (Context, ModuleUpdater.Request, Boolean, (ModuleUpdateProgress) -> Unit) -> ModuleUpdater.Outcome)? = null

    /**
     * 用户点出来的更新：在后台开始一次并等它结束，进度弹窗默认显示。
     * 已经有一次在跑时不重复开始，把它的弹窗显示出来：同一种更新就一起等它的结果，不同种返回 [ModuleUpdater.Outcome.Busy]。
     */
    suspend fun runAndAwait(context: Context, request: ModuleUpdater.Request): ModuleUpdater.Outcome {
        val current = _running.value
        if (current != null) {
            showDialog()
            return if (current.request == request) await(current.id) else ModuleUpdater.Outcome.Busy
        }
        val id = ids.incrementAndGet()
        if (!_running.compareAndSet(null, Running(id, request, dialogVisible = true))) {
            showDialog()
            return ModuleUpdater.Outcome.Busy
        }
        return coroutineScope {
            // 先订阅结果再启动，免得结束得太快错过。
            val waiting = async(start = CoroutineStart.UNDISPATCHED) { await(id) }
            try {
                launcher(context.applicationContext ?: context, id, request)
            } catch (e: Exception) {
                ModuleUpdateLog.warn("模块更新没能开始", e)
                finish(id, ModuleUpdater.Outcome.Failed(e.message ?: e.javaClass.simpleName), null)
            }
            waiting.await()
        }
    }

    private suspend fun await(id: Long): ModuleUpdater.Outcome = finished.first { it.id == id }.outcome

    /**
     * 在后台任务里执行一次更新：更新进度和通知，结束时发出结果。
     * 定时检查也走这里（[id] 为 0，弹窗默认不显示，点进度通知才显示）。
     */
    suspend fun execute(
        context: Context,
        id: Long,
        request: ModuleUpdater.Request,
        notifier: ModuleUpdateProgressNotifier? = null,
    ): ModuleUpdater.Outcome {
        val runId = if (id == 0L) ids.incrementAndGet() else id
        // 定时检查开始时没有人在等，自己登记；用户点的那次在 runAndAwait 里已登记。
        if (id == 0L && !_running.compareAndSet(null, Running(runId, request, dialogVisible = false))) {
            ModuleUpdateLog.info("已有一次模块更新在进行，这次不重复开始")
            return ModuleUpdater.Outcome.Busy
        }
        if (_running.value?.id != runId) {
            // 还没开始就被取消了。
            finished.tryEmit(Finished(runId, ModuleUpdater.Outcome.Cancelled))
            return ModuleUpdater.Outcome.Cancelled
        }
        // 用户点的更新一开始就占住前台，检查阶段切到后台也不会被冻结。
        if (id != 0L) notifier?.onStarted(request)
        val outcome = try {
            coroutineScope {
                val work = async {
                    val onProgress: (ModuleUpdateProgress) -> Unit = { progress ->
                        val current = _running.updateAndGet { if (it?.id == runId) it.copy(progress = progress) else it }
                        if (current?.id == runId) notifier?.onProgress(request, progress)
                    }
                    val silentBackground = id == 0L
                    val custom = runnerWithMode
                    if (custom != null) {
                        custom(context, request, silentBackground, onProgress)
                    } else if (runner === DEFAULT_RUNNER) {
                        ModuleUpdater.run(
                            context = context,
                            request = request,
                            silentBackground = silentBackground,
                            onProgress = onProgress,
                        )
                    } else {
                        runner(context, request, onProgress)
                    }
                }
                activeRun = runId to work
                work.await()
            }
        } catch (e: CancellationException) {
            if (currentCoroutineContext().isActive) {
                // 只是这次更新被「取消更新」停了，后台任务本身还在：正常结束。
                ModuleUpdater.Outcome.Cancelled
            } else {
                // 后台任务被系统停了：还在等的人要知道没装上。
                finish(runId, ModuleUpdater.Outcome.Failed(context.getString(R.string.module_update_stopped_by_system)), notifier)
                throw e
            }
        } catch (e: Exception) {
            ModuleUpdateLog.warn("模块更新出错", e)
            ModuleUpdater.Outcome.Failed(e.message ?: e.javaClass.simpleName)
        } finally {
            if (activeRun?.first == runId) activeRun = null
        }
        finish(runId, outcome, notifier)
        return outcome
    }

    private fun finish(id: Long, outcome: ModuleUpdater.Outcome, notifier: ModuleUpdateProgressNotifier?) {
        val current = _running.value
        if (current?.id == id) {
            _running.compareAndSet(current, null)
            notifier?.onFinished(outcome, current.dialogVisible)
            ModuleUpdateLog.info("模块更新结束: $outcome")
        } else {
            notifier?.cancel()
        }
        finished.tryEmit(Finished(id, outcome))
    }

    /** 「取消更新」：停止下载、清掉临时文件，「正在更新」恢复成「有新版本」。安装那一步开始后不能取消。 */
    fun cancel(context: Context): Boolean {
        val current = _running.value ?: return false
        if (!current.cancellable) return false
        if (!_running.compareAndSet(current, null)) return false
        ModuleUpdateLog.info("用户取消了模块更新")
        activeRun?.takeIf { it.first == current.id }?.second?.cancel()
        // 下载线程要读到下一段数据才停，界面不等它。
        ModuleUpdateProgressNotifier(context).cancel()
        UpdateData.updating.value?.let(UpdateData::endUpdating)
        finished.tryEmit(Finished(current.id, ModuleUpdater.Outcome.Cancelled))
        return true
    }

    /** 「后台更新」、返回键：收起弹窗，更新继续。 */
    fun hideDialog() {
        _running.update { it?.copy(dialogVisible = false) }
    }

    fun showDialog() {
        _running.update { it?.copy(dialogVisible = true) }
    }

    /** 从进度通知点进来：重新显示弹窗。 */
    fun handleIntent(intent: Intent?) {
        if (intent?.action == ACTION_SHOW_PROGRESS) showDialog()
    }

    /** 测试用：清空状态。 */
    internal fun resetForTest() {
        activeRun?.second?.cancel()
        activeRun = null
        _running.value = null
        launcher = { context, id, request -> ModuleUpdateRunWorker.enqueue(context, id, request) }
        runner = DEFAULT_RUNNER
        runnerWithMode = null
    }

    private val DEFAULT_RUNNER: suspend (Context, ModuleUpdater.Request, (ModuleUpdateProgress) -> Unit) -> ModuleUpdater.Outcome =
        { context, request, onProgress -> ModuleUpdater.run(context, request, onProgress = onProgress) }
}
