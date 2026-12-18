/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.os.BatteryManager
import java.util.Locale
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/** 全屏 Standby 横屏充电覆盖层的展示载荷。 */
internal data class StandbyChargingPayload(
    val levelPercent: Int,
    val statusText: String,
    val isWireless: Boolean,
    val isFull: Boolean,
    val percentText: String = "$levelPercent%",
    val labelText: String = statusText,
)

/** 充电提示动效阶段枚举。 */
internal enum class StandbyChargingPhase {
    IDLE,
    ENTER,
    HOLD,
    EXIT,
}

/** 一次充电覆盖层展示的默认时间轴边界（ms）。 */
internal data class StandbyChargingTimeline(
    val enterDurationMs: Long = StandbyChargingPolicy.ENTER_DURATION_MS,
    val holdDurationMs: Long = StandbyChargingPolicy.HOLD_DURATION_MS,
    val exitDurationMs: Long = StandbyChargingPolicy.EXIT_DURATION_MS,
    val totalDurationMs: Long = enterDurationMs + holdDurationMs + exitDurationMs,
)

/** 横屏 Standby 画布下悬浮 MagSafe 光环与双行文本的单一来源几何度量（px / sp）。 */
internal data class StandbyChargingLayout(
    val ringCenterX: Float,
    val ringCenterY: Float,
    val ringDiameterPx: Float,
    val ringStrokePx: Float,
    val boltSizePx: Float,
    val textTopY: Float,
    val statusTextSizeSp: Float,
    val percentTextSizeSp: Float = statusTextSizeSp,
    val labelTextSizeSp: Float = StandbyChargingPolicy.LABEL_TEXT_SIZE_SP,
    val labelGapPx: Float = 0f,
    val backdropDiameterPx: Float = ringDiameterPx * StandbyChargingPolicy.RING_BACKDROP_DIAMETER_FRACTION,
)

/** 单个时间点 `elapsedMs` 对应的完整 Standby 悬浮 MagSafe 充电覆盖层帧状态。 */
internal data class StandbyChargingFrame(
    val active: Boolean,
    val phase: StandbyChargingPhase,
    val progress: Float,
    val displayedProgress: Float,
    val ringScale: Float,
    val ringAlpha: Float,
    val glowAlpha: Float,
    val splashScale: Float,
    val splashAlpha: Float,
    val boltScale: Float,
    val boltAlpha: Float,
    val boltFlashFraction: Float,
    val textAlpha: Float,
    val textTranslationYPx: Float,
    val textScale: Float,
    val blurFraction: Float,
    val blurRadiusDp: Float,
    val scrimAlpha: Float,
    val underlayScale: Float,
) {
    companion object {
        val INACTIVE = StandbyChargingFrame(
            active = false,
            phase = StandbyChargingPhase.IDLE,
            progress = 0f,
            displayedProgress = 0f,
            ringScale = 1f,
            ringAlpha = 0f,
            glowAlpha = 0f,
            splashScale = 1f,
            splashAlpha = 0f,
            boltScale = 1f,
            boltAlpha = 0f,
            boltFlashFraction = 0f,
            textAlpha = 0f,
            textTranslationYPx = 0f,
            textScale = 1f,
            blurFraction = 0f,
            blurRadiusDp = 0f,
            scrimAlpha = 0f,
            underlayScale = 1f,
        )
    }
}

/** 电池广播与控制器的充电触发判别动作。 */
internal enum class StandbyChargingTriggerAction {
    NONE,
    TRIGGER,
    UPDATE,
    CANCEL,
}

/**
 * 充电提示防抖与边沿触发追踪器：
 * - 忽略首次注册 `ACTION_BATTERY_CHANGED` 产生的粘性广播；
 * - 仅在未插电 → 插电、有线 ↔ 无线切换，或控制器明确触发且超出防抖窗口时触发入场动画；
 * - 覆盖层已展示期间电量递增或重复回调返回 [StandbyChargingTriggerAction.UPDATE]；
 * - 拔电或无线断连返回 [StandbyChargingTriggerAction.CANCEL]（若当前展示中）。
 */
internal class StandbyChargingTriggerTracker(
    private val dedupeWindowMs: Long = StandbyChargingPolicy.TRIGGER_DEDUPE_WINDOW_MS,
) {
    private var initializedFromBroadcast: Boolean = false
    private var lastPluggedActive: Boolean = false
    private var lastPlugged: Int = 0
    private var lastWireState: Int = 0
    private var lastTriggerUptimeMs: Long = -1L

    @Synchronized
    fun onBatteryStateChanged(
        levelPercent: Int,
        status: Int,
        plugged: Int,
        wireState: Int,
        fromControllerHook: Boolean,
        overlayCurrentlyShowing: Boolean,
        nowUptimeMs: Long,
        canPresent: Boolean = true,
    ): StandbyChargingTriggerAction {
        val pluggedActive = StandbyChargingPolicy.isPluggedCharging(
            plugged = plugged,
            wireState = wireState,
            status = status,
        )
        if (!pluggedActive) {
            val shouldCancel = overlayCurrentlyShowing
            initializedFromBroadcast = true
            lastPluggedActive = false
            lastPlugged = 0
            lastWireState = wireState
            return if (shouldCancel) {
                StandbyChargingTriggerAction.CANCEL
            } else {
                StandbyChargingTriggerAction.NONE
            }
        }

        if (!fromControllerHook && !initializedFromBroadcast) {
            initializedFromBroadcast = true
            lastPluggedActive = true
            lastPlugged = plugged
            lastWireState = wireState
            return StandbyChargingTriggerAction.NONE
        }

        val wasPlugged = lastPluggedActive
        val wasWireless = wasPlugged && StandbyChargingPolicy.isWirelessCharging(lastPlugged, lastWireState)
        val nowWireless = StandbyChargingPolicy.isWirelessCharging(plugged, wireState)
        val unplugToPlug = !wasPlugged
        val modeSwitched = wasPlugged && (wasWireless != nowWireless)

        val inDedupeWindow = lastTriggerUptimeMs >= 0L &&
            (nowUptimeMs - lastTriggerUptimeMs) in 0L until dedupeWindowMs

        if (modeSwitched) {
            if (!overlayCurrentlyShowing && !canPresent) {
                return StandbyChargingTriggerAction.NONE
            }
            initializedFromBroadcast = true
            lastPluggedActive = true
            lastPlugged = plugged
            lastWireState = wireState
            lastTriggerUptimeMs = nowUptimeMs
            return StandbyChargingTriggerAction.TRIGGER
        }

        if (unplugToPlug) {
            if (!overlayCurrentlyShowing && !canPresent) {
                return StandbyChargingTriggerAction.NONE
            }
            initializedFromBroadcast = true
            lastPluggedActive = true
            lastPlugged = plugged
            lastWireState = wireState
            if (inDedupeWindow && overlayCurrentlyShowing) {
                return StandbyChargingTriggerAction.UPDATE
            }
            lastTriggerUptimeMs = nowUptimeMs
            return StandbyChargingTriggerAction.TRIGGER
        }

        initializedFromBroadcast = true
        lastPluggedActive = true
        lastPlugged = plugged
        lastWireState = wireState

        if (overlayCurrentlyShowing) {
            return StandbyChargingTriggerAction.UPDATE
        }

        if (fromControllerHook) {
            if (!canPresent) {
                return StandbyChargingTriggerAction.NONE
            }
            if (!inDedupeWindow) {
                lastTriggerUptimeMs = nowUptimeMs
                return StandbyChargingTriggerAction.TRIGGER
            }
            return StandbyChargingTriggerAction.NONE
        }

        return StandbyChargingTriggerAction.NONE
    }

    @Synchronized
    fun reset() {
        initializedFromBroadcast = false
        lastPluggedActive = false
        lastPlugged = 0
        lastWireState = 0
        lastTriggerUptimeMs = -1L
    }
}

/**
 * 全屏 Standby iOS StandBy 风格充电提示的单一来源策略：
 * 几何尺寸、圆环/文字动效、背板景深与毛玻璃、充电模式文案与边沿触发判别。
 */
internal object StandbyChargingPolicy {
    const val BATTERY_STATUS_CHARGING = BatteryManager.BATTERY_STATUS_CHARGING
    const val BATTERY_STATUS_FULL = BatteryManager.BATTERY_STATUS_FULL
    const val BATTERY_PLUGGED_WIRELESS = BatteryManager.BATTERY_PLUGGED_WIRELESS
    const val MIUI_WIRE_STATE_DISCONNECTED = -1
    const val MIUI_WIRE_STATE_WIRELESS = 10

    const val RING_APPEAR_DURATION_MS = 520L
    const val RING_ENTER_START_SCALE = 0.45f
    const val RING_ALPHA_FADE_DURATION_MS = 170L
    const val BOLT_ENTER_DELAY_MS = 140L
    const val BOLT_ENTER_DURATION_MS = 420L
    const val BOLT_ENTER_START_SCALE = 0.62f
    const val PROGRESS_SWEEP_DELAY_MS = 400L
    const val PROGRESS_SWEEP_DURATION_MS = 1_300L
    const val ENTER_DURATION_MS = PROGRESS_SWEEP_DELAY_MS + PROGRESS_SWEEP_DURATION_MS
    const val HOLD_DURATION_MS = 1_640L
    const val EXIT_DURATION_MS = 560L
    const val TOTAL_DURATION_MS = ENTER_DURATION_MS + HOLD_DURATION_MS + EXIT_DURATION_MS
    const val PROGRESS_SMOOTH_DURATION_MS = 480L
    const val TRIGGER_DEDUPE_WINDOW_MS = 1_500L

    // ---- 正统 Apple MagSafe 纯净绿环与淡白圆形遮罩几何比例（物理整屏居中，含状态栏区） ----
    const val RING_DIAMETER_HEIGHT_FRACTION = 0.45f
    const val RING_DIAMETER_MAX_WIDTH_FRACTION = 0.48f
    const val RING_BACKDROP_DIAMETER_FRACTION = 1.16f
    const val RING_STROKE_DIAMETER_FRACTION = 0.094f
    const val BOLT_INNER_DIAMETER_FRACTION = 0.51f
    const val STATUS_TOP_GAP_DP = 18f
    const val LABEL_TOP_GAP_DP = 2f
    const val PERCENT_TEXT_SIZE_SP = 34f
    const val LABEL_TEXT_SIZE_SP = 16f
    const val STATUS_TEXT_SIZE_SP = PERCENT_TEXT_SIZE_SP
    const val TEXT_ENTER_DELAY_MS = 150L
    const val TEXT_ENTER_DURATION_MS = 420L
    const val TEXT_ENTER_TRANSLATION_DP = 10f
    const val SPLASH_DURATION_MS = 540L
    const val SPLASH_START_SCALE = 0.94f
    const val SPLASH_END_SCALE = 1.38f
    const val SPLASH_PEAK_ALPHA = 0f

    // ---- 背板模糊与压暗缩放（温和柔焦透出专辑色彩） ----
    const val MAX_BLUR_RADIUS_DP = 28f
    const val MAX_SCRIM_ALPHA = 0.42f
    const val UNDERLAY_MIN_SCALE = 0.97f

    // ---- 正统 Apple MagSafe 纯净色彩定义（零黑影、零硬描边、通透淡白衬底） ----
    const val COLOR_RING_BACKDROP_ARGB = 0x24FFFFFF
    const val COLOR_RING_GREEN_ARGB = 0xFF32D75B.toInt()
    const val COLOR_RING_GRADIENT_TOP_ARGB = 0xFF38DC62.toInt()
    const val COLOR_RING_GRADIENT_MID_ARGB = 0xFF32D75B.toInt()
    const val COLOR_RING_GRADIENT_BOTTOM_ARGB = 0xFF2AC750.toInt()
    const val COLOR_RING_TRACK_ARGB = 0x3830D158
    const val COLOR_BOLT_ARGB = 0xFF32D75B.toInt()
    const val COLOR_PERCENT_TEXT_ARGB = 0xF5FFFFFF.toInt()
    const val COLOR_LABEL_TEXT_ARGB = 0xADFFFFFF.toInt()
    const val COLOR_STATUS_TEXT_ARGB = COLOR_PERCENT_TEXT_ARGB
    const val COLOR_STATUS_SHADOW_ARGB = 0x45000000

    private const val RING_SPRING_DAMPING = 0.62f
    private const val RING_SPRING_OMEGA = 6.4f
    private const val BOLT_SPRING_DAMPING = 0.70f
    private const val BOLT_SPRING_OMEGA = 10.2f

    fun resolveTargetProgress(levelPercent: Int, isFull: Boolean = levelPercent >= 100): Float {
        val displayLevel = if (isFull) 100 else levelPercent.coerceIn(0, 100)
        return displayLevel / 100f
    }

    fun resolveTargetProgress(payload: StandbyChargingPayload): Float =
        resolveTargetProgress(levelPercent = payload.levelPercent, isFull = payload.isFull)

    fun interpolateTargetProgress(
        fromProgress: Float,
        toProgress: Float,
        transitionFraction: Float,
    ): Float = lerp(
        fromProgress.coerceIn(0f, 1f),
        toProgress.coerceIn(0f, 1f),
        smootherStep(transitionFraction.coerceIn(0f, 1f)),
    )

    fun isPluggedCharging(plugged: Int, wireState: Int, status: Int): Boolean {
        if (wireState == MIUI_WIRE_STATE_DISCONNECTED) return false
        return plugged > 0 || status == BATTERY_STATUS_CHARGING || status == BATTERY_STATUS_FULL
    }

    fun isWirelessCharging(plugged: Int, wireState: Int): Boolean =
        (plugged and BATTERY_PLUGGED_WIRELESS) != 0 || wireState == MIUI_WIRE_STATE_WIRELESS

    fun buildPayload(
        levelPercent: Int,
        status: Int,
        plugged: Int,
        wireState: Int,
        locale: Locale,
    ): StandbyChargingPayload {
        val clampedLevel = levelPercent.coerceIn(0, 100)
        val isWireless = isWirelessCharging(plugged, wireState)
        val isFull = clampedLevel >= 100 || status == BATTERY_STATUS_FULL
        val zh = StandbyClockPolicy.isChineseLocale(locale)
        val displayLevel = if (isFull) 100 else clampedLevel
        val percentText = "$displayLevel%"
        val labelText = if (zh) {
            if (isFull) "已充满" else "已充电"
        } else {
            "Charged"
        }
        val statusText = if (zh) {
            if (isFull) "已充满 100%" else "已充电 $clampedLevel%"
        } else {
            if (isFull) "100% Charged" else "$clampedLevel% Charged"
        }
        return StandbyChargingPayload(
            levelPercent = clampedLevel,
            statusText = statusText,
            isWireless = isWireless,
            isFull = isFull,
            percentText = percentText,
            labelText = labelText,
        )
    }

    fun resolveLayout(
        canvasWidthPx: Int,
        canvasHeightPx: Int,
        density: Float,
        @Suppress("UNUSED_PARAMETER")
        cutoutInsets: StandbyLandscapeCutoutInsets = StandbyLandscapeCutoutInsets(0, 0, 0, 0),
        estimatedTextHeightPx: Float? = null,
    ): StandbyChargingLayout {
        val safeW = canvasWidthPx.coerceAtLeast(1).toFloat()
        val safeH = canvasHeightPx.coerceAtLeast(1).toFloat()
        val safeDensity = density.coerceAtLeast(0.01f)
        val shortSidePx = minOf(safeW, safeH)
        val heightScale = (shortSidePx / (StandbyAodPolicy.REFERENCE_LANDSCAPE_HEIGHT_DP * safeDensity))
            .coerceIn(0.72f, 1.35f)

        val ringDiameter = (shortSidePx * RING_DIAMETER_HEIGHT_FRACTION)
            .coerceAtMost(safeW * RING_DIAMETER_MAX_WIDTH_FRACTION)
            .coerceAtLeast(64f * safeDensity)
        val backdropDiameter = ringDiameter * RING_BACKDROP_DIAMETER_FRACTION
        val stroke = (ringDiameter * RING_STROKE_DIAMETER_FRACTION).coerceAtLeast(3f * safeDensity)
        val innerDiameter = (ringDiameter - stroke * 2f).coerceAtLeast(1f)
        val boltSize = innerDiameter * BOLT_INNER_DIAMETER_FRACTION

        val percentSizeSp = PERCENT_TEXT_SIZE_SP * heightScale
        val labelSizeSp = LABEL_TEXT_SIZE_SP * heightScale
        val statusGapPx = STATUS_TOP_GAP_DP * safeDensity * heightScale
        val labelGapPx = LABEL_TOP_GAP_DP * safeDensity * heightScale
        val textHeightPx = estimatedTextHeightPx?.takeIf { it > 0f }
            ?: (percentSizeSp * safeDensity * 1.15f + labelGapPx + labelSizeSp * safeDensity * 1.25f)

        // 严格按完整物理画布（含状态栏与挖孔区）绝对居中，绝不因 cutoutInsets 向右/向下偏移。
        val blockHeight = backdropDiameter + statusGapPx + textHeightPx
        val blockTop = (safeH - blockHeight) * 0.5f
        val ringCenterX = safeW * 0.5f
        val ringCenterY = blockTop + backdropDiameter * 0.5f
        val textTopY = blockTop + backdropDiameter + statusGapPx

        return StandbyChargingLayout(
            ringCenterX = ringCenterX,
            ringCenterY = ringCenterY,
            ringDiameterPx = ringDiameter,
            ringStrokePx = stroke,
            boltSizePx = boltSize,
            textTopY = textTopY,
            statusTextSizeSp = percentSizeSp,
            percentTextSizeSp = percentSizeSp,
            labelTextSizeSp = labelSizeSp,
            labelGapPx = labelGapPx,
            backdropDiameterPx = backdropDiameter,
        )
    }

    fun evaluateFrame(
        elapsedMs: Float,
        levelPercent: Int,
        timeline: StandbyChargingTimeline,
        density: Float,
        isFull: Boolean = levelPercent >= 100,
        fromProgress: Float? = null,
        progressTransitionFraction: Float = 1f,
        initialBlurFraction: Float = 0f,
        initialScrimAlpha: Float = 0f,
        initialUnderlayScale: Float = 1f,
    ): StandbyChargingFrame {
        val total = timeline.totalDurationMs.coerceAtLeast(1L).toFloat()
        val safeElapsed = elapsedMs.coerceIn(0f, total)
        val safeDensity = density.coerceAtLeast(0.01f)
        val targetProgress = resolveTargetProgress(levelPercent = levelPercent, isFull = isFull)
        val effectiveTarget = interpolateTargetProgress(
            fromProgress = fromProgress ?: targetProgress,
            toProgress = targetProgress,
            transitionFraction = progressTransitionFraction,
        )

        val enterEnd = timeline.enterDurationMs.coerceAtLeast(1L).toFloat()
        val exitStart = (timeline.enterDurationMs + timeline.holdDurationMs).coerceAtLeast(1L).toFloat()
        val exitDuration = timeline.exitDurationMs.coerceAtLeast(1L).toFloat()

        val phase = when {
            safeElapsed >= total -> StandbyChargingPhase.IDLE
            safeElapsed < enterEnd -> StandbyChargingPhase.ENTER
            safeElapsed < exitStart -> StandbyChargingPhase.HOLD
            else -> StandbyChargingPhase.EXIT
        }
        if (phase == StandbyChargingPhase.IDLE) {
            return StandbyChargingFrame.INACTIVE
        }

        val blurFraction: Float
        val scrimAlpha: Float
        val underlayScale: Float
        val ringScale: Float
        val ringAlpha: Float
        val glowAlpha: Float
        val splashScale: Float
        val splashAlpha: Float
        val boltScale: Float
        val boltAlpha: Float
        val boltFlashFraction: Float
        val displayedProgress: Float
        val textAlpha: Float
        val textTranslationY: Float
        val textScale: Float

        when (phase) {
            StandbyChargingPhase.ENTER -> {
                val backdropEase = smootherStep((safeElapsed / 340f).coerceIn(0f, 1f))
                blurFraction = lerp(initialBlurFraction.coerceIn(0f, 1f), 1f, backdropEase)
                scrimAlpha = lerp(initialScrimAlpha.coerceIn(0f, 1f), MAX_SCRIM_ALPHA, backdropEase)
                underlayScale = lerp(
                    initialUnderlayScale.coerceIn(0.5f, 1f),
                    UNDERLAY_MIN_SCALE,
                    backdropEase,
                )

                val appearFraction = (safeElapsed / RING_APPEAR_DURATION_MS.toFloat()).coerceIn(0f, 1f)
                val springVal = dampedSpring(appearFraction, RING_SPRING_DAMPING, RING_SPRING_OMEGA)
                ringScale = lerp(RING_ENTER_START_SCALE, 1f, springVal)
                ringAlpha = cubicOut((safeElapsed / RING_ALPHA_FADE_DURATION_MS.toFloat()).coerceIn(0f, 1f))

                // 圆环基本展开后，进度弧自 PROGRESS_SWEEP_DELAY_MS 起历时 1300ms 缓起缓停扫向目标电量
                val sweepEnd = enterEnd.coerceAtLeast(PROGRESS_SWEEP_DELAY_MS + 1f)
                val sweepDuration = (sweepEnd - PROGRESS_SWEEP_DELAY_MS).coerceAtLeast(1f)
                val arcRaw = ((safeElapsed - PROGRESS_SWEEP_DELAY_MS) / sweepDuration).coerceIn(0f, 1f)
                displayedProgress = effectiveTarget * smootherStep(arcRaw)

                splashScale = 1f
                splashAlpha = 0f
                glowAlpha = 0f

                val boltRaw = ((safeElapsed - BOLT_ENTER_DELAY_MS) / BOLT_ENTER_DURATION_MS.toFloat())
                    .coerceIn(0f, 1f)
                val boltSpring = dampedSpring(boltRaw, BOLT_SPRING_DAMPING, BOLT_SPRING_OMEGA)
                boltScale = lerp(BOLT_ENTER_START_SCALE, 1f, boltSpring)
                boltAlpha = smootherStep((boltRaw / 0.52f).coerceIn(0f, 1f))
                boltFlashFraction = 0f

                val textRaw = ((safeElapsed - TEXT_ENTER_DELAY_MS) / TEXT_ENTER_DURATION_MS.toFloat())
                    .coerceIn(0f, 1f)
                textAlpha = smootherStep((textRaw / 0.62f).coerceIn(0f, 1f))
                textTranslationY = lerp(TEXT_ENTER_TRANSLATION_DP * safeDensity, 0f, cubicOut(textRaw))
                textScale = lerp(0.95f, 1f, smootherStep(textRaw))
            }

            StandbyChargingPhase.HOLD -> {
                blurFraction = 1f
                scrimAlpha = MAX_SCRIM_ALPHA
                underlayScale = UNDERLAY_MIN_SCALE
                ringScale = 1f
                ringAlpha = 1f
                glowAlpha = 0f
                splashScale = 1f
                splashAlpha = 0f
                boltScale = 1f
                boltAlpha = 1f
                boltFlashFraction = 0f
                displayedProgress = effectiveTarget
                textAlpha = 1f
                textTranslationY = 0f
                textScale = 1f
            }

            StandbyChargingPhase.EXIT -> {
                val exitFraction = ((safeElapsed - exitStart) / exitDuration).coerceIn(0f, 1f)
                val fgOut = smootherStep((exitFraction / 0.65f).coerceIn(0f, 1f))
                val bgOut = smootherStep(((exitFraction - 0.18f) / 0.82f).coerceIn(0f, 1f))

                blurFraction = lerp(1f, 0f, bgOut)
                scrimAlpha = lerp(MAX_SCRIM_ALPHA, 0f, bgOut)
                underlayScale = lerp(UNDERLAY_MIN_SCALE, 1f, bgOut)
                ringScale = lerp(1f, 0.92f, fgOut)
                ringAlpha = lerp(1f, 0f, fgOut)
                glowAlpha = 0f
                splashScale = 1f
                splashAlpha = 0f
                boltScale = lerp(1f, 0.92f, fgOut)
                boltAlpha = lerp(1f, 0f, fgOut)
                boltFlashFraction = 0f
                displayedProgress = effectiveTarget
                textAlpha = lerp(1f, 0f, fgOut)
                textTranslationY = lerp(0f, 6f * safeDensity, fgOut)
                textScale = lerp(1f, 0.95f, fgOut)
            }

            StandbyChargingPhase.IDLE -> {
                return StandbyChargingFrame.INACTIVE
            }
        }

        val clampedRingAlpha = ringAlpha.coerceIn(0f, 1f)
        return StandbyChargingFrame(
            active = true,
            phase = phase,
            progress = targetProgress,
            displayedProgress = displayedProgress.coerceIn(0f, 1f),
            ringScale = ringScale,
            ringAlpha = clampedRingAlpha,
            glowAlpha = glowAlpha.coerceIn(0f, 1f),
            splashScale = splashScale,
            splashAlpha = splashAlpha.coerceIn(0f, 1f),
            boltScale = boltScale,
            boltAlpha = boltAlpha.coerceIn(0f, 1f),
            boltFlashFraction = boltFlashFraction.coerceIn(0f, 1f),
            textAlpha = textAlpha.coerceIn(0f, 1f),
            textTranslationYPx = textTranslationY,
            textScale = textScale,
            blurFraction = blurFraction.coerceIn(0f, 1f),
            blurRadiusDp = MAX_BLUR_RADIUS_DP * blurFraction.coerceIn(0f, 1f),
            scrimAlpha = scrimAlpha.coerceIn(0f, 1f),
            underlayScale = underlayScale.coerceIn(0.5f, 1f),
        )
    }

    private fun lerp(start: Float, end: Float, fraction: Float): Float =
        start + (end - start) * fraction

    private fun smootherStep(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * x * (x * (x * 6f - 15f) + 10f)
    }

    private fun cubicOut(t: Float): Float {
        val inv = 1f - t.coerceIn(0f, 1f)
        return 1f - inv * inv * inv
    }

    private fun dampedSpring(t: Float, zeta: Float, omega0: Float): Float {
        val x = t.coerceIn(0f, 1f)
        if (x <= 0f) return 0f
        if (x >= 1f) return 1f
        val dampFactor = exp(-zeta * omega0 * x)
        val omegaD = omega0 * sqrt(1f - zeta * zeta)
        val oscillation = cos(omegaD * x) + (zeta / sqrt(1f - zeta * zeta)) * sin(omegaD * x)
        val raw = 1f - dampFactor * oscillation
        // 归一到末帧严格 1.0f 防止在 enter -> hold 边界轻微阶跃
        val endRaw = 1f - exp(-zeta * omega0) *
            (cos(omegaD) + (zeta / sqrt(1f - zeta * zeta)) * sin(omegaD))
        return (raw / endRaw.coerceAtLeast(0.01f)).coerceIn(0f, 1.15f)
    }
}
