/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.content.pm.ActivityInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.View
import android.view.WindowManager
import androidx.annotation.RequiresApi
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger
import java.lang.ref.WeakReference
import java.util.concurrent.Executor
import java.util.function.Consumer

/**
 * 锁屏 Standby 歌词高光局部 HDR 的窗口色彩模式受控控制器（API 34+）。
 *
 * 原则：
 * - 严格按官方 SDK API 等级隔离：`getHighestHdrSdrRatio()` 仅在 API 36+ 调用（`Api36Display`）；
 *   API 34/35 仅使用 `isHdr`、`isHdrSdrRatioAvailable`、`getHdrSdrRatio`（`Api34Display`）；
 * - 拆分「窗口已请求/已应用 HDR」与「系统实测 headroom > 1.01」两个状态：
 *   不以初始 `hdrSdrRatio == 1f` 否决首次 `COLOR_MODE_HDR` 请求（避免死锁），
 *   但在系统未实际提升比值时返回 `1f`，不在 SDR 画面上继续叠印白色字形变亮；
 * - 提交 `updateViewLayout` 时始终使用 `WindowManager.LayoutParams` 副本，绝不原地污染宿主 `lp`；
 *   抛异常时保留原 `lp` 并标记失败根视图避免逐帧重试风暴；
 * - 更换根视图时先释放旧所有权；恢复时仅在当前 `colorMode` 仍等于本控制器写入值时用副本恢复，
 *   绝不覆盖系统或其他模块的修改；
 * - 低频 `BuildConfig.DEBUG` 诊断仅记录状态与显示比，不含歌词文本。
 */
internal class StandbyHdrWindowController(
    private val sdkInt: Int = Build.VERSION.SDK_INT,
    private val displayProbe: DisplayProbe = SystemDisplayProbe,
    private val windowOps: WindowOps = SystemWindowOps,
    private val callbackExecutor: Executor = MainThreadExecutor,
) {
    private var requested: Boolean = false
    private var ownedRootRef: WeakReference<View>? = null
    private var failedRootRef: WeakReference<View>? = null
    private var ratioListenerDisplayRef: WeakReference<Display>? = null
    private var unregisterRatioListenerHandle: (() -> Unit)? = null
    private var listenerGeneration: Int = 0
    private var savedColorMode: Int = ActivityInfo.COLOR_MODE_DEFAULT
    private var lastAppliedColorMode: Int = ActivityInfo.COLOR_MODE_DEFAULT
    private var lastDiagKey: String = ""

    /** `Display.hdrSdrRatio` 异步变化时在主线程回调，供上层及时把当前活跃行从 SDR 切到 HDR。 */
    internal var onHeadroomChanged: (() -> Unit)? = null

    /** 本控制器是否已向窗口写入 `COLOR_MODE_HDR` 并持有恢复所有权。 */
    var isWindowHdrRequested: Boolean = false
        private set

    /** 当前窗口 `colorMode` 是否实际为 `COLOR_MODE_HDR`（可能是本控制器请求或系统/外部已有）。 */
    var isWindowHdrApplied: Boolean = false
        private set

    /** 当前显示器在 HDR 窗口下是否实测存在可用的 SDR→HDR headroom（`hdrSdrRatio > 1.01f`）。 */
    var hasMeasuredHdrHeadroom: Boolean = false
        private set

    /** 当前是否允许向底层 HDR `Gainmap` 叠印局部增益（仅在窗口为 HDR 且实测 headroom > 1.01f 时为 true）。 */
    var isHdrWindowActive: Boolean = false
        private set

    /** 当前目标 HDR/SDR 峰值增益比（不支持、未请求或未实测到 headroom 时为 `1f`）。 */
    var activeTargetRatio: Float = 1f
        private set

    fun update(targetView: View, shouldRequestHdr: Boolean): Float {
        if (sdkInt < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            releaseInternal(reason = "sdk_below_34")
            return 1f
        }
        if (!shouldRequestHdr) {
            releaseInternal(reason = "condition_off")
            return 1f
        }
        val rootView = targetView.rootView ?: targetView
        // 根视图切换时先释放旧所有权，避免新根视图已有 HDR 时提前返回导致旧窗口漏恢复。
        val previousOwnedRoot = ownedRootRef?.get()
        if (requested && previousOwnedRoot !== rootView) {
            releaseInternal(reason = "root_changed")
        }
        val failedRoot = failedRootRef?.get()
        if (failedRoot != null && failedRoot !== rootView) {
            failedRootRef = null
        }

        val display = displayProbe.getDisplay(targetView)
        if (display == null) {
            releaseInternal(reason = "no_display")
            logDiagOnce("no_display") { "Standby HDR skipped: display is null" }
            return 1f
        }
        val snapshot = displayProbe.snapshot(display, sdkInt)
        if (!snapshot.isHdrCapable) {
            releaseInternal(reason = "display_not_hdr")
            logDiagOnce(
                "no_hdr|sdk=$sdkInt|hw=${targetView.isHardwareAccelerated}|hdr=${snapshot.isHdr}|avail=${snapshot.ratioAvailable}|high=${"%.2f".format(snapshot.highestRatio)}",
            ) {
                "Standby HDR skipped: display not HDR capable (sdk=$sdkInt, isHdr=${snapshot.isHdr}, " +
                    "ratioAvail=${snapshot.ratioAvailable}, highest=${"%.2f".format(snapshot.highestRatio)})"
            }
            return 1f
        }

        val currentMode = windowOps.readColorMode(rootView)
        val hasWindow = windowOps.canUpdateWindow(rootView)
        val isHw = targetView.isHardwareAccelerated

        if (currentMode == ActivityInfo.COLOR_MODE_HDR) {
            // 窗口已为 HDR（本控制器写入，或系统/外部原本即处于 HDR）；不抢占所有权。
            isWindowHdrRequested = requested && ownedRootRef?.get() === rootView
            isWindowHdrApplied = true
            updateMeasuredHeadroomState(isHw = isHw, snapshot = snapshot)
            ensureRatioListenerRegistered(display)
            logDiagOnce(
                "hdr_active|sdk=$sdkInt|owned=$isWindowHdrRequested|headroom=$hasMeasuredHdrHeadroom|" +
                    "cur=${"%.2f".format(snapshot.currentRatio)}|high=${"%.2f".format(snapshot.highestRatio)}|" +
                    "target=${"%.2f".format(activeTargetRatio)}",
            ) {
                "Standby HDR window=HDR (sdk=$sdkInt, owned=$isWindowHdrRequested, " +
                    "headroom=$hasMeasuredHdrHeadroom, current=${"%.2f".format(snapshot.currentRatio)}, " +
                    "highest=${"%.2f".format(snapshot.highestRatio)}, target=${"%.2f".format(activeTargetRatio)})"
            }
            return activeTargetRatio
        }

        // 若本控制器曾为同一根视图请求过 HDR 但当前 colorMode 已不再是 HDR，说明系统拒绝或外部改写了模式，不再逐帧重申。
        if (requested && ownedRootRef?.get() === rootView) {
            isWindowHdrRequested = true
            isWindowHdrApplied = false
            clearHeadroomState()
            unregisterRatioListener()
            logDiagOnce("mode_revoked|mode=$currentMode") {
                "Standby HDR window mode changed away from HDR (mode=$currentMode), fallback SDR without retry"
            }
            return 1f
        }

        // 上一次向同一根视图请求抛异常时，禁止逐帧重试风暴；需先关闭条件或更换根视图才会再次尝试。
        if (failedRootRef?.get() === rootView) {
            isWindowHdrRequested = false
            isWindowHdrApplied = false
            clearHeadroomState()
            unregisterRatioListener()
            return 1f
        }

        if (!hasWindow || currentMode == null) {
            isWindowHdrRequested = false
            isWindowHdrApplied = false
            clearHeadroomState()
            unregisterRatioListener()
            logDiagOnce("no_window|hasWin=$hasWindow|mode=$currentMode") {
                "Standby HDR fallback to SDR: window unavailable (hasWindow=$hasWindow)"
            }
            return 1f
        }

        return try {
            val previousMode = currentMode
            val applied = windowOps.applyColorModeCopy(rootView, ActivityInfo.COLOR_MODE_HDR)
            if (!applied) {
                failedRootRef = WeakReference(rootView)
                isWindowHdrRequested = false
                isWindowHdrApplied = false
                clearHeadroomState()
                unregisterRatioListener()
                logDiagOnce("apply_false") {
                    "Standby HDR request declined (applyColorModeCopy returned false), fallback SDR"
                }
                return 1f
            }
            failedRootRef = null
            requested = true
            ownedRootRef = WeakReference(rootView)
            savedColorMode = previousMode
            lastAppliedColorMode = ActivityInfo.COLOR_MODE_HDR
            isWindowHdrRequested = true
            val actualMode = windowOps.readColorMode(rootView)
            isWindowHdrApplied = actualMode == ActivityInfo.COLOR_MODE_HDR
            val postSnapshot = if (isWindowHdrApplied) {
                displayProbe.snapshot(display, sdkInt)
            } else {
                snapshot
            }
            if (isWindowHdrApplied) {
                updateMeasuredHeadroomState(isHw = isHw, snapshot = postSnapshot)
                ensureRatioListenerRegistered(display)
            } else {
                clearHeadroomState()
                unregisterRatioListener()
            }
            logDiagOnce(
                "req|sdk=$sdkInt|prev=$previousMode|actual=$actualMode|headroom=$hasMeasuredHdrHeadroom|" +
                    "cur=${"%.2f".format(postSnapshot.currentRatio)}|high=${"%.2f".format(postSnapshot.highestRatio)}|" +
                    "target=${"%.2f".format(activeTargetRatio)}",
            ) {
                "Standby HDR requested: sdk=$sdkInt, prevMode=$previousMode, actualMode=$actualMode, " +
                    "headroom=$hasMeasuredHdrHeadroom, current=${"%.2f".format(postSnapshot.currentRatio)}, " +
                    "highest=${"%.2f".format(postSnapshot.highestRatio)}, target=${"%.2f".format(activeTargetRatio)}"
            }
            activeTargetRatio
        } catch (t: Throwable) {
            failedRootRef = WeakReference(rootView)
            requested = false
            ownedRootRef = null
            isWindowHdrRequested = false
            isWindowHdrApplied = false
            clearHeadroomState()
            unregisterRatioListener()
            logDiagOnce("err|${t.javaClass.simpleName}") {
                "Standby HDR request failed, fallback SDR (no retry): ${t.javaClass.simpleName}: ${t.message}"
            }
            1f
        }
    }

    fun release() {
        releaseInternal(reason = "explicit_release")
    }

    private fun updateMeasuredHeadroomState(isHw: Boolean, snapshot: DisplayHdrSnapshot) {
        val measured = snapshot.ratioAvailable && snapshot.currentRatio.isFinite() && snapshot.currentRatio > HEADROOM_EPSILON
        hasMeasuredHdrHeadroom = isHw && measured
        if (!hasMeasuredHdrHeadroom) {
            isHdrWindowActive = false
            activeTargetRatio = 1f
            return
        }
        // API 36+ 有 highestHdrSdrRatio 时优先以硬件峰值上限钳制；API 34/35 以实测当前比值钳制。
        val ratioSource = if (snapshot.highestRatio.isFinite() && snapshot.highestRatio > 1.0f) {
            snapshot.highestRatio
        } else {
            snapshot.currentRatio
        }
        val target = resolveTargetHdrRatioValue(ratioSource)
        isHdrWindowActive = target > HEADROOM_EPSILON
        activeTargetRatio = if (isHdrWindowActive) target else 1f
    }

    private fun clearHeadroomState() {
        hasMeasuredHdrHeadroom = false
        isHdrWindowActive = false
        activeTargetRatio = 1f
    }

    private fun ensureRatioListenerRegistered(display: Display) {
        if (sdkInt < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        if (unregisterRatioListenerHandle != null && ratioListenerDisplayRef?.get() === display) return
        unregisterRatioListener()
        val generation = ++listenerGeneration
        val handle = displayProbe.registerHdrSdrRatioListener(
            display = display,
            sdkInt = sdkInt,
            executor = callbackExecutor,
            onChanged = {
                if (generation == listenerGeneration && isWindowHdrApplied) {
                    onHeadroomChanged?.invoke()
                }
            },
        )
        if (handle != null) {
            ratioListenerDisplayRef = WeakReference(display)
            unregisterRatioListenerHandle = handle
        }
    }

    private fun unregisterRatioListener() {
        listenerGeneration++
        val handle = unregisterRatioListenerHandle
        unregisterRatioListenerHandle = null
        ratioListenerDisplayRef = null
        if (handle != null) {
            runCatching { handle.invoke() }
        }
    }

    private fun releaseInternal(reason: String) {
        clearHeadroomState()
        isWindowHdrApplied = false
        isWindowHdrRequested = false
        failedRootRef = null
        unregisterRatioListener()
        if (!requested) return
        val rootView = ownedRootRef?.get()
        val restoreMode = savedColorMode
        val appliedMode = lastAppliedColorMode
        requested = false
        ownedRootRef = null
        if (rootView == null || !windowOps.isAttached(rootView)) {
            logDiagOnce("rel_detached|$reason") {
                "Standby HDR released without layout restore (detached, reason=$reason)"
            }
            return
        }
        val currentMode = windowOps.readColorMode(rootView) ?: return
        if (!shouldRestoreOnRelease(alreadyOwned = true, currentColorMode = currentMode, lastAppliedMode = appliedMode)) {
            logDiagOnce("rel_external|mode=$currentMode|$reason") {
                "Standby HDR release skipped restore: colorMode changed externally to $currentMode (reason=$reason)"
            }
            return
        }
        try {
            windowOps.applyColorModeCopy(rootView, restoreMode)
            logDiagOnce("rel_ok|$restoreMode|$reason") {
                "Standby HDR restored colorMode=$restoreMode (reason=$reason)"
            }
        } catch (t: Throwable) {
            logDiagOnce("rel_err|${t.javaClass.simpleName}") {
                "Standby HDR restore failed: ${t.javaClass.simpleName}: ${t.message}"
            }
        }
    }

    private inline fun logDiagOnce(key: String, message: () -> String) {
        if (!BuildConfig.DEBUG || key == lastDiagKey) return
        lastDiagKey = key
        HookLogger.i(TAG, message())
    }

    internal data class DisplayHdrSnapshot(
        val isHdr: Boolean,
        val ratioAvailable: Boolean,
        val currentRatio: Float,
        val highestRatio: Float,
    ) {
        val isHdrCapable: Boolean
            get() = isHdr && (ratioAvailable || (highestRatio.isFinite() && highestRatio > 1.0f))
    }

    internal interface DisplayProbe {
        fun getDisplay(view: View): Display?
        fun snapshot(display: Display, sdkInt: Int): DisplayHdrSnapshot
        /** 注册 `Display.hdrSdrRatio` 异步变化监听，返回取消注册句柄；不支持或不可用时返回 `null`。 */
        fun registerHdrSdrRatioListener(
            display: Display,
            sdkInt: Int,
            executor: Executor,
            onChanged: () -> Unit,
        ): (() -> Unit)? = null
    }

    internal interface WindowOps {
        fun isAttached(rootView: View): Boolean
        fun canUpdateWindow(rootView: View): Boolean
        fun readColorMode(rootView: View): Int?
        /** 必须基于原 `LayoutParams` 的副本提交 `colorMode`，抛异常时不得修改原对象。 */
        fun applyColorModeCopy(rootView: View, colorMode: Int): Boolean
    }

    private object SystemDisplayProbe : DisplayProbe {
        override fun getDisplay(view: View): Display? = view.display

        override fun snapshot(display: Display, sdkInt: Int): DisplayHdrSnapshot {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
                sdkInt < Build.VERSION_CODES.UPSIDE_DOWN_CAKE
            ) {
                return DisplayHdrSnapshot(isHdr = false, ratioAvailable = false, currentRatio = 1f, highestRatio = 1f)
            }
            val isHdr = runCatching { display.isHdr }.getOrDefault(false)
            val ratioAvailable = Api34Display.isHdrSdrRatioAvailable(display)
            val currentRatio = if (ratioAvailable) Api34Display.getHdrSdrRatio(display) else 1f
            val highestRatio = if (Build.VERSION.SDK_INT >= 36 && sdkInt >= API_LEVEL_BAKLAVA) {
                Api36Display.getHighestHdrSdrRatio(display)
            } else {
                1f
            }
            return DisplayHdrSnapshot(
                isHdr = isHdr,
                ratioAvailable = ratioAvailable,
                currentRatio = currentRatio,
                highestRatio = highestRatio,
            )
        }

        override fun registerHdrSdrRatioListener(
            display: Display,
            sdkInt: Int,
            executor: Executor,
            onChanged: () -> Unit,
        ): (() -> Unit)? {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
                sdkInt < Build.VERSION_CODES.UPSIDE_DOWN_CAKE
            ) {
                return null
            }
            return Api34Display.registerHdrSdrRatioListener(display, executor, onChanged)
        }
    }

    private object MainThreadExecutor : Executor {
        @Volatile
        private var cachedLooper: Looper? = null
        @Volatile
        private var cachedHandler: Handler? = null

        override fun execute(command: Runnable) {
            val mainLooper = Looper.getMainLooper()
            val handler = if (cachedLooper === mainLooper) {
                cachedHandler
            } else {
                null
            } ?: Handler(mainLooper).also {
                cachedLooper = mainLooper
                cachedHandler = it
            }
            handler.post(command)
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private object Api34Display {
        fun isHdrSdrRatioAvailable(display: Display): Boolean =
            try {
                display.isHdrSdrRatioAvailable
            } catch (_: Throwable) {
                false
            }

        fun getHdrSdrRatio(display: Display): Float =
            try {
                display.hdrSdrRatio.takeIf { it.isFinite() && it > 0f } ?: 1f
            } catch (_: Throwable) {
                1f
            }

        fun registerHdrSdrRatioListener(
            display: Display,
            executor: Executor,
            onChanged: () -> Unit,
        ): (() -> Unit)? {
            if (!isHdrSdrRatioAvailable(display)) return null
            val listener = Consumer<Display> { onChanged() }
            return try {
                display.registerHdrSdrRatioChangedListener(executor, listener)
                val unregister: () -> Unit = {
                    runCatching { display.unregisterHdrSdrRatioChangedListener(listener) }
                }
                unregister
            } catch (_: Throwable) {
                null
            }
        }
    }

    @RequiresApi(API_LEVEL_BAKLAVA)
    private object Api36Display {
        fun getHighestHdrSdrRatio(display: Display): Float =
            try {
                display.highestHdrSdrRatio.takeIf { it.isFinite() && it > 0f } ?: 1f
            } catch (_: Throwable) {
                1f
            }
    }

    private object SystemWindowOps : WindowOps {
        override fun isAttached(rootView: View): Boolean = rootView.isAttachedToWindow

        override fun canUpdateWindow(rootView: View): Boolean {
            if (!rootView.isAttachedToWindow) return false
            if (rootView.layoutParams !is WindowManager.LayoutParams) return false
            return rootView.context.getSystemService(WindowManager::class.java) != null
        }

        override fun readColorMode(rootView: View): Int? =
            (rootView.layoutParams as? WindowManager.LayoutParams)?.colorMode

        override fun applyColorModeCopy(rootView: View, colorMode: Int): Boolean {
            val currentLp = rootView.layoutParams as? WindowManager.LayoutParams ?: return false
            val wm = rootView.context.getSystemService(WindowManager::class.java) ?: return false
            val copyLp = WindowManager.LayoutParams().apply {
                copyFrom(currentLp)
                this.colorMode = colorMode
            }
            wm.updateViewLayout(rootView, copyLp)
            return true
        }
    }

    internal companion object {
        private const val TAG = "StandbyHdrWindow"

        /** `Display.getHighestHdrSdrRatio()` 在 Android SDK `api-versions.xml` 中为 since=36。 */
        const val API_LEVEL_BAKLAVA = 36

        /** 判定系统已实际提供大于 SDR 白的 headroom 阈值。 */
        const val HEADROOM_EPSILON = 1.01f

        /** 克制的歌词局部 HDR 峰值增益上限，避免暗光环境下 8x 白字刺眼。 */
        const val MAX_WORD_HDR_RATIO = 2.5f

        /** HDR/SDR 比例量化步长：过滤自动亮度引发的微小 headroom 抖动，避免反复重建 Gainmap。 */
        const val HDR_RATIO_QUANTIZE_STEP = 0.05f

        /** 量化分母（1 / HDR_RATIO_QUANTIZE_STEP），用整数除得精确十进制浮点值。 */
        private const val HDR_RATIO_QUANTIZE_INV = 20f

        /** 纯决策辅助函数，便于覆盖所有边界分支。 */
        fun decideAction(
            sdkInt: Int,
            shouldRequest: Boolean,
            displayIsHdr: Boolean,
            currentColorMode: Int,
            alreadyOwned: Boolean,
            hasWindow: Boolean,
        ): WindowAction {
            if (sdkInt < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                return if (alreadyOwned) WindowAction.RESTORE else WindowAction.NO_OP_SDR
            }
            if (!shouldRequest || !displayIsHdr) {
                return if (alreadyOwned) WindowAction.RESTORE else WindowAction.NO_OP_SDR
            }
            if (currentColorMode == ActivityInfo.COLOR_MODE_HDR) {
                return WindowAction.USE_EXISTING_HDR
            }
            if (alreadyOwned) return WindowAction.NO_OP_SDR
            return if (hasWindow) WindowAction.REQUEST_HDR else WindowAction.NO_OP_SDR
        }

        fun shouldRestoreOnRelease(alreadyOwned: Boolean, currentColorMode: Int, lastAppliedMode: Int): Boolean =
            alreadyOwned && currentColorMode == lastAppliedMode

        fun resolveTargetHdrRatioValue(rawRatio: Float): Float {
            if (!rawRatio.isFinite() || rawRatio <= HEADROOM_EPSILON) return 1f
            val clamped = minOf(rawRatio, MAX_WORD_HDR_RATIO)
            val quantized = Math.round(clamped * HDR_RATIO_QUANTIZE_INV) / HDR_RATIO_QUANTIZE_INV
            return quantized.coerceIn(1f, MAX_WORD_HDR_RATIO)
        }
    }

    internal enum class WindowAction {
        NO_OP_SDR,
        REQUEST_HDR,
        USE_EXISTING_HDR,
        RESTORE,
    }
}
