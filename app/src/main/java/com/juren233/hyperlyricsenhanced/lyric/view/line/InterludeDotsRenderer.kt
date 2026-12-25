package com.juren233.hyperlyricsenhanced.lyric.view.line

import android.graphics.Canvas
import android.graphics.Paint
import android.os.SystemClock
import android.text.TextPaint
import com.juren233.hyperlyricsenhanced.common.lyric.LyricMetadataKeys
import com.juren233.hyperlyricsenhanced.lyric.view.line.model.LyricModel
import kotlin.math.abs
import kotlin.math.roundToInt

internal const val INTERLUDE_ENTER_DOT_DURATION_MS = 750L
internal const val INTERLUDE_ENTER_DOT_STAGGER_MS = 50L
internal const val INTERLUDE_BREATH_DURATION_MS = 4_000L
internal const val INTERLUDE_EXIT_DURATION_MS = 1_000L

internal enum class InterludeDotsAnchor {
    START,
    CENTER,
    END,
}

internal class InterludeDotsRenderer {
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var playbackPositionMs = Long.MIN_VALUE
    private var positionUpdatedAtMs = 0L
    private var playbackActive = true

    fun isIndicator(model: LyricModel): Boolean =
        model.metadata?.getBoolean(LyricMetadataKeys.INSTRUMENTAL) == true

    fun reset() {
        playbackPositionMs = Long.MIN_VALUE
        positionUpdatedAtMs = 0L
        playbackActive = true
    }

    fun updatePosition(positionMs: Long, nowMs: Long = SystemClock.uptimeMillis()) {
        playbackPositionMs = positionMs
        positionUpdatedAtMs = nowMs
    }

    fun setPlaybackActive(active: Boolean, nowMs: Long = SystemClock.uptimeMillis()) {
        if (playbackActive == active) return
        if (!active && playbackPositionMs != Long.MIN_VALUE) {
            playbackPositionMs += nowMs - positionUpdatedAtMs
        }
        positionUpdatedAtMs = nowMs
        playbackActive = active
    }

    fun width(textSize: Float): Float = interludeDotsWidth(textSize)

    fun draw(
        canvas: Canvas,
        model: LyricModel,
        textPaint: TextPaint,
        viewWidth: Int,
        viewHeight: Int,
        centerIfPossible: Boolean,
        alignRight: Boolean = false,
        nowMs: Long = SystemClock.uptimeMillis()
    ) {
        val positionMs = resolvePlaybackPosition(model, nowMs)
        val frame = resolveInterludeDotsFrame(positionMs, model.begin, model.end)

        val totalWidth = width(textPaint.textSize)
        val anchor = resolveInterludeDotsAnchor(
            isAlignedRight = model.isAlignedRight,
            centerIfPossible = centerIfPossible,
            alignRight = alignRight
        )
        val startX = resolveInterludeDotsStartX(
            totalWidth = totalWidth,
            viewWidth = viewWidth.toFloat(),
            isAlignedRight = model.isAlignedRight,
            centerIfPossible = centerIfPossible,
            alignRight = alignRight
        )

        dotPaint.color = textPaint.color
        dotPaint.shader = textPaint.shader
        drawInterludeDots(
            canvas = canvas,
            paint = dotPaint,
            frame = frame,
            textSize = textPaint.textSize,
            startX = startX,
            centerY = viewHeight / 2f,
            anchor = anchor
        )
    }

    private fun resolvePlaybackPosition(model: LyricModel, nowMs: Long): Long {
        if (playbackPositionMs == Long.MIN_VALUE) {
            playbackPositionMs = model.begin
            positionUpdatedAtMs = nowMs
        }
        val extrapolated = if (playbackActive) {
            playbackPositionMs + nowMs - positionUpdatedAtMs
        } else {
            playbackPositionMs
        }
        return extrapolated.coerceIn(model.begin, maxOf(model.begin, model.end))
    }
}

private const val DOT_COUNT = 3
private const val DOT_STEP_IN_DIAMETERS = 1.6f
/** Apple Music 7.1.0 `lyrics_instrumental_dot_margin_horiz` (6dp) / `dot_size` (10dp) = 0.6d 边缘留白。 */
internal const val DOT_EDGE_INSET_IN_DIAMETERS = 0.6f
private const val DOTS_VISUAL_WIDTH_IN_DIAMETERS = 4.2f + DOT_EDGE_INSET_IN_DIAMETERS
internal const val DOTS_MAX_SCALE = 1.3f
internal const val DOTS_EXIT_SCALE = 0.5f
internal const val DOTS_DIM_ALPHA = 46
internal const val DOTS_FULL_ALPHA = 240

private const val INTERLUDE_FINAL_DOT_COMPLETION_MS = 750L
private const val INTERLUDE_EXIT_GROW_MS = 750L
private const val INTERLUDE_EXIT_COLLAPSE_MS = 250L

private val APPLE_BREATH_LUT = floatArrayOf(
    0.0f, 5.0E-4f, 0.002f, 0.004f, 0.007f, 0.01f, 0.0138f, 0.02f,
    0.026f, 0.032f, 0.039f, 0.048f, 0.058f, 0.071f, 0.086f, 0.102f,
    0.119f, 0.135f, 0.153f, 0.172f, 0.194f, 0.215f, 0.234f, 0.257f,
    0.279f, 0.299f, 0.32f, 0.34f, 0.358f, 0.373f, 0.389f, 0.404f,
    0.418f, 0.43f, 0.44f, 0.45f, 0.458f, 0.466f, 0.473f, 0.479f,
    0.483f, 0.4875f, 0.491f, 0.494f, 0.496f, 0.498f, 0.499f, 0.4995f,
    0.5f, 0.5005f, 0.502f, 0.504f, 0.507f, 0.51f, 0.5138f, 0.52f,
    0.526f, 0.532f, 0.539f, 0.548f, 0.558f, 0.571f, 0.586f, 0.602f,
    0.619f, 0.635f, 0.653f, 0.672f, 0.694f, 0.715f, 0.734f, 0.757f,
    0.779f, 0.799f, 0.82f, 0.84f, 0.858f, 0.873f, 0.889f, 0.904f,
    0.918f, 0.93f, 0.94f, 0.95f, 0.958f, 0.966f, 0.973f, 0.979f,
    0.983f, 0.9875f, 0.991f, 0.994f, 0.996f, 0.998f, 0.999f, 0.9995f,
    1.0f
)

/** 间奏指示点整体宽度（含最大呼吸缩放）；超级岛、锁屏卡片 AOD 与 Standby 共用。 */
internal fun interludeDotsWidth(textSize: Float): Float =
    resolveInterludeDotSize(textSize) * DOTS_VISUAL_WIDTH_IN_DIAMETERS * DOTS_MAX_SCALE

internal fun resolveInterludeDotsAnchor(
    isAlignedRight: Boolean,
    centerIfPossible: Boolean,
    alignRight: Boolean = false
): InterludeDotsAnchor = when {
    alignRight -> InterludeDotsAnchor.END
    centerIfPossible -> InterludeDotsAnchor.CENTER
    isAlignedRight -> InterludeDotsAnchor.END
    else -> InterludeDotsAnchor.START
}

internal fun resolveInterludeDotsAnchorX(
    startX: Float,
    totalWidth: Float,
    anchor: InterludeDotsAnchor
): Float = when (anchor) {
    InterludeDotsAnchor.START -> startX
    InterludeDotsAnchor.CENTER -> startX + totalWidth / 2f
    InterludeDotsAnchor.END -> startX + totalWidth
}

internal fun resolveInterludeDotCenterX(
    startX: Float,
    textSize: Float,
    scale: Float,
    index: Int,
    anchor: InterludeDotsAnchor
): Float {
    val diameter = resolveInterludeDotSize(textSize)
    val step = diameter * DOT_STEP_IN_DIAMETERS
    val pivotX = resolveInterludeDotsAnchorX(startX, interludeDotsWidth(textSize), anchor)
    return when (anchor) {
        InterludeDotsAnchor.START ->
            pivotX + (DOT_EDGE_INSET_IN_DIAMETERS + 0.5f + index * DOT_STEP_IN_DIAMETERS) * diameter * scale
        InterludeDotsAnchor.CENTER ->
            pivotX + (index - 1) * step * scale
        InterludeDotsAnchor.END ->
            pivotX - (DOT_EDGE_INSET_IN_DIAMETERS + 0.5f + (DOT_COUNT - 1 - index) * DOT_STEP_IN_DIAMETERS) * diameter * scale
    }
}

/**
 * 按 [frame] 画三个指示点，[startX] 为点组预留槽位左缘、[centerY] 为垂直中心、
 * [anchor] 为缩放锚点（左对齐锚左缘、居中锚中心、右对齐锚右缘）；
 * [paint] 的颜色/着色器由调用方设好，透明度在这里按帧覆盖。超级岛、锁屏卡片 AOD 与 Standby 共用这一份绘制。
 */
internal fun drawInterludeDots(
    canvas: Canvas,
    paint: Paint,
    frame: InterludeDotsFrame,
    textSize: Float,
    startX: Float,
    centerY: Float,
    anchor: InterludeDotsAnchor = InterludeDotsAnchor.CENTER,
) {
    val diameter = resolveInterludeDotSize(textSize)
    val radius = diameter / 2f
    repeat(DOT_COUNT) { index ->
        paint.alpha = frame.dotAlphas[index] * frame.groupAlpha / 255
        canvas.drawCircle(
            resolveInterludeDotCenterX(startX, textSize, frame.groupScale, index, anchor),
            centerY,
            radius * frame.groupScale,
            paint
        )
    }
}

internal fun resolveInterludeDotSize(textSize: Float): Float =
    textSize * 0.45f

internal data class InterludeDotsFrame(
    val dotAlphas: List<Int>,
    val groupScale: Float,
    val groupAlpha: Int = 255
)

internal fun resolveInterludeDotsFrame(
    positionMs: Long,
    beginMs: Long,
    endMs: Long,
    reverseDotOrder: Boolean = false
): InterludeDotsFrame {
    val durationMs = maxOf(1L, endMs - beginMs)
    val elapsedMs = (positionMs - beginMs).coerceIn(0L, durationMs)
    val exitStartMs = maxOf(1L, durationMs - INTERLUDE_EXIT_DURATION_MS)
    val startFrame = resolveInterludeActiveFrame(exitStartMs, exitStartMs, reverseDotOrder)

    return if (elapsedMs < exitStartMs) {
        resolveInterludeActiveFrame(elapsedMs, exitStartMs, reverseDotOrder)
    } else {
        resolveInterludeExitFrame(startFrame, elapsedMs - exitStartMs)
    }
}

private fun resolveInterludeActiveFrame(
    elapsedMs: Long,
    activeDurationMs: Long,
    reverseDotOrder: Boolean = false
): InterludeDotsFrame {
    val dotStepMs = (activeDurationMs + INTERLUDE_FINAL_DOT_COMPLETION_MS) / 3f

    val dotAlphas = List(DOT_COUNT) { index ->
        val startMs = index * dotStepMs
        val phaseDurationMs = if (index < 2) {
            dotStepMs
        } else {
            maxOf(1f, activeDurationMs - startMs)
        }
        val rawProgress = ((elapsedMs - startMs) / phaseDurationMs).coerceIn(0f, 1f)
        val targetFraction = (phaseDurationMs / dotStepMs).coerceIn(0f, 1f)
        val eased = cubicBezier(0.0f, 0.25f, 1.0f, 0.58f, rawProgress) * targetFraction
        val baseAlpha = lerp(DOTS_DIM_ALPHA.toFloat(), DOTS_FULL_ALPHA.toFloat(), eased)
        val enterOrder = if (reverseDotOrder) DOT_COUNT - 1 - index else index
        val enterProgress = (
            (elapsedMs - enterOrder * INTERLUDE_ENTER_DOT_STAGGER_MS) /
                INTERLUDE_ENTER_DOT_DURATION_MS.toFloat()
            ).coerceIn(0f, 1f)
        val enterFactor = enterProgress * enterProgress
        (baseAlpha * enterFactor).roundToInt().coerceIn(0, DOTS_FULL_ALPHA)
    }

    return InterludeDotsFrame(
        dotAlphas = dotAlphas,
        groupScale = resolveBreathingScale(elapsedMs, activeDurationMs)
    )
}

internal fun resolveInterludeExitFrame(
    startFrame: InterludeDotsFrame,
    elapsedMs: Long
): InterludeDotsFrame {
    val elapsed = elapsedMs.coerceIn(0L, INTERLUDE_EXIT_DURATION_MS)
    return if (elapsed < INTERLUDE_EXIT_GROW_MS) {
        val dotProgress = elapsed.toFloat() / INTERLUDE_FINAL_DOT_COMPLETION_MS
        val scaleProgress = cubicBezier(
            0.25f,
            0.1f,
            0.25f,
            1.0f,
            elapsed.toFloat() / INTERLUDE_EXIT_GROW_MS
        )
        InterludeDotsFrame(
            dotAlphas = startFrame.dotAlphas.map {
                lerp(it.toFloat(), DOTS_FULL_ALPHA.toFloat(), dotProgress)
                    .roundToInt()
                    .coerceIn(0, DOTS_FULL_ALPHA)
            },
            groupScale = lerp(startFrame.groupScale, DOTS_MAX_SCALE, scaleProgress),
            groupAlpha = 255
        )
    } else {
        val progress = cubicBezier(
            0.25f,
            0.0f,
            1.0f,
            0.2f,
            (elapsed - INTERLUDE_EXIT_GROW_MS).toFloat() / INTERLUDE_EXIT_COLLAPSE_MS
        )
        InterludeDotsFrame(
            dotAlphas = List(DOT_COUNT) { DOTS_FULL_ALPHA },
            groupScale = lerp(DOTS_MAX_SCALE, DOTS_EXIT_SCALE, progress),
            groupAlpha = lerp(255f, 0f, progress).roundToInt().coerceIn(0, 255)
        )
    }
}

private fun resolveBreathingScale(elapsedMs: Long, activeDurationMs: Long): Float {
    val cycles = (activeDurationMs / INTERLUDE_BREATH_DURATION_MS).toInt()
    if (cycles <= 0) return 1.0f
    val cycleDurationMs = activeDurationMs.toFloat() / cycles
    val cyclePhase = ((elapsedMs % cycleDurationMs) / cycleDurationMs).coerceIn(0f, 1f)
    val mapped = evaluateAppleBreathLut(cyclePhase)
    val pulse = if (mapped <= 0.5f) mapped * 2f else (1f - mapped) * 2f
    return lerp(1f, DOTS_MAX_SCALE, pulse)
}

internal fun evaluateAppleBreathLut(fraction: Float): Float {
    if (fraction >= 1f) return 1f
    if (fraction <= 0f) return 0f
    val index = minOf((96f * fraction).toInt(), 95)
    val step = 1f / 96f
    val local = (fraction - index * step) / step
    val start = APPLE_BREATH_LUT[index]
    val end = APPLE_BREATH_LUT[index + 1]
    return start + (end - start) * local
}

internal fun cubicBezier(x1: Float, y1: Float, x2: Float, y2: Float, fraction: Float): Float {
    if (fraction <= 0f) return 0f
    if (fraction >= 1f) return 1f
    val target = fraction.toDouble()
    val cx1 = x1.toDouble()
    val cy1 = y1.toDouble()
    val cx2 = x2.toDouble()
    val cy2 = y2.toDouble()
    var lo = 0.0
    var hi = 1.0
    var t = target
    repeat(32) {
        val x = sampleCubicBezier(cx1, cx2, t) - target
        if (abs(x) < 1e-7) {
            return sampleCubicBezier(cy1, cy2, t).toFloat()
        }
        if (x < 0.0) lo = t else hi = t
        val dx = sampleCubicBezierDerivative(cx1, cx2, t)
        val next = if (dx > 1e-7) t - x / dx else Double.NaN
        t = if (next > lo && next < hi) next else 0.5 * (lo + hi)
    }
    return sampleCubicBezier(cy1, cy2, t).toFloat()
}

private fun sampleCubicBezier(p1: Double, p2: Double, t: Double): Double {
    val a = 1.0 - 3.0 * p2 + 3.0 * p1
    val b = 3.0 * p2 - 6.0 * p1
    val c = 3.0 * p1
    return ((a * t + b) * t + c) * t
}

private fun sampleCubicBezierDerivative(p1: Double, p2: Double, t: Double): Double {
    val a = 1.0 - 3.0 * p2 + 3.0 * p1
    val b = 3.0 * p2 - 6.0 * p1
    val c = 3.0 * p1
    return (3.0 * a * t + 2.0 * b) * t + c
}

private fun lerp(start: Float, end: Float, fraction: Float): Float =
    start + (end - start) * fraction.coerceIn(0f, 1f)

internal fun resolveInterludeDotsStartX(
    totalWidth: Float,
    viewWidth: Float,
    isAlignedRight: Boolean,
    centerIfPossible: Boolean,
    alignRight: Boolean = false
): Float = when {
    totalWidth >= viewWidth -> 0f
    alignRight -> viewWidth - totalWidth
    centerIfPossible -> (viewWidth - totalWidth) / 2f
    isAlignedRight -> viewWidth - totalWidth
    else -> 0f
}
