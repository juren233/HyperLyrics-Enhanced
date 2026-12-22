/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 关于页点版本号：立即检查一次模块更新。
 * - 开了自动更新（任一通道）：走和后台一样的更新流程（补丁优先、root 静默安装），带进度；
 * - 没开：只查正式版，有新版本就提示，不安装；
 * - 检查或安装进行中再点不会重复触发。
 */
internal class ModuleUpdateManualCheck(
    private val channel: () -> ModuleUpdateChannel,
    private val update: suspend (onProgress: (ModuleUpdateProgress) -> Unit) -> ModuleUpdater.Outcome,
    private val checkStable: suspend () -> StableCheck,
) {
    sealed interface StableCheck {
        data class Available(val versionName: String) : StableCheck
        data object UpToDate : StableCheck
        data class Failed(val reason: String) : StableCheck
    }

    sealed interface State {
        data object Idle : State

        /** 检查或安装中；[installing] 表示走的是更新流程，[progress] 为空时还在检查。 */
        data class Running(val installing: Boolean, val progress: ModuleUpdateProgress?) : State

        data class Finished(val result: Result) : State
    }

    sealed interface Result {
        data object UpToDate : Result
        data object Installed : Result

        /** 没开自动更新，正式版有新版本。 */
        data class Available(val versionName: String) : Result
        data object NoRoot : Result
        data class Failed(val reason: String) : Result
        data class InstallFailed(val versionName: String) : Result

        /** 用户点了「取消更新」，或已有一次更新在跑：不另外提示。 */
        data object Cancelled : Result
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    /** 开始检查；已在进行中时返回 false，什么也不做。 */
    fun start(scope: CoroutineScope): Boolean {
        val current = _state.value
        if (current is State.Running) return false
        val enabled = channel() != ModuleUpdateChannel.OFF
        if (!_state.compareAndSet(current, State.Running(installing = enabled, progress = null))) return false
        scope.launch {
            val result = try {
                if (enabled) runUpdate() else runStableCheck()
            } catch (e: CancellationException) {
                _state.value = State.Idle
                throw e
            } catch (e: Exception) {
                Result.Failed(e.message ?: e.javaClass.simpleName)
            }
            ModuleUpdateLog.info("手动检查更新结束: $result")
            _state.value = State.Finished(result)
        }
        return true
    }

    /** 结果提示看过了，回到空闲。 */
    fun dismiss() {
        if (_state.value is State.Finished) _state.value = State.Idle
    }

    private suspend fun runUpdate(): Result =
        when (val outcome = update { _state.value = State.Running(installing = true, progress = it) }) {
            // 检查途中通道被关掉了：退回只查正式版。
            ModuleUpdater.Outcome.Disabled -> runStableCheck()
            ModuleUpdater.Outcome.NoRoot -> Result.NoRoot
            ModuleUpdater.Outcome.UpToDate -> Result.UpToDate
            ModuleUpdater.Outcome.Installed -> Result.Installed
            is ModuleUpdater.Outcome.Failed -> Result.Failed(outcome.reason)
            is ModuleUpdater.Outcome.InstallFailed -> Result.InstallFailed(outcome.versionName)
            // 只有切换通道会返回降级，点版本号走的自动更新不会。
            is ModuleUpdater.Outcome.Downgrade -> Result.UpToDate
            ModuleUpdater.Outcome.Cancelled, ModuleUpdater.Outcome.Busy -> Result.Cancelled
        }

    private suspend fun runStableCheck(): Result = when (val found = checkStable()) {
        is StableCheck.Available -> Result.Available(found.versionName)
        StableCheck.UpToDate -> Result.UpToDate
        is StableCheck.Failed -> Result.Failed(found.reason)
    }
}
