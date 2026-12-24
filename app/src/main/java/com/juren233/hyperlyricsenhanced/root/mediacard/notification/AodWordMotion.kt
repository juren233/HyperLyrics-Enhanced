/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import com.juren233.hyperlyricsenhanced.lyric.model.LyricWord
import java.text.BreakIterator
import java.util.Locale
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 全屏 Standby 逐字动效纯 Kotlin 模型：
 * - 亮度进度与停顿/句尾/提前切行补满一律以 [AodWordFill.profile] 为唯一来源，通过
 *   [compositeAlphaColor] / [writeProfileMaskStops] 在动效图层上单次 `DST_IN` 合成
 *   （主唱已唱 255、未唱沿用 `withDimAlpha` 40%；伴唱保留原色透明度与 `SRC_OVER` 等价规则）。
 * - 强化条件：仅前景、词累计时长 D ≥ 1000ms、长度 ≤ 7、排除 `k0`/`l0` 字符集才启用
 *   白色 5dp 零偏移柔光（峰值 alpha 128）与 1.0→1.14 缩放（1s–2s 线性封顶）。
 * - 普通短词、中文、伴唱不额外发光或放大；保留 -2dp（stiffness 25 / damping 0.93）弹簧上浮
 *   与中文多字错峰，排除 `l0` 字符集上浮。
 * - 不持有 Android View/Animator 状态，全部由播放位置直接求值，保证暂停/拖动/跳转/重绑一致。
 */
internal object AodWordMotion {

    const val LIFT_DP = 2f
    const val SPRING_STIFFNESS = 25f
    const val SPRING_DAMPING_RATIO = 0.93f

    const val GLOW_RADIUS_DP = 5f
    const val GLOW_PEAK_ALPHA = 128f
    const val SCALE_MAX = 1.14f
    const val SCALE_START_MS = 1_000f
    const val SCALE_FULL_MS = 2_000f

    const val GRADIENT_FEATHER_DP = 30f
    const val FG_SUNG_ALPHA = 240
    const val BG_SUNG_ALPHA = 89
    const val UNSUNG_ALPHA = 46
    const val RUSH_TAIL_MS = 500f

    const val EMPHASIS_MIN_DURATION_MS = 1_000f
    const val EMPHASIS_MAX_LENGTH = 7
    const val EMPHASIS_MAX_PHASE_MS = 3_000f
    const val EMPHASIS_MAX_STAGGER_MS = 400f
    const val EMPHASIS_STAGGER_FACTOR = 0.4f

    const val HIGHLIGHT_RISE_MS = 280f
    const val HIGHLIGHT_TRAIL_FADE_MS = 600f
    /** 退光从左向右（RTL 镜像）扫过整词的起止延迟占比：前 40% 错峰铺开、每个位置自身 60%（360ms）C² 柔和归零。 */
    const val HIGHLIGHT_TRAIL_DELAY_FRAC = 0.40f
    /** 预留一帧安全余量，确保切行前最后可见帧已平滑落至近零。 */
    const val TRAIL_LEAVE_MARGIN_MS = 16f
    const val HAN_GLOW_RISE_MS = HIGHLIGHT_RISE_MS
    const val HAN_GLOW_FALL_MS = HIGHLIGHT_TRAIL_FADE_MS

    const val EASE_X1 = 0.25f
    const val EASE_Y1 = 0.1f
    const val EASE_X2 = 0.25f
    const val EASE_Y2 = 1f

    /** 弹簧 25 / 0.93 约 1s 收敛到 99%。 */
    const val MOTION_TAIL_MS = 1_000f

    private const val SPRING_SETTLE_SECONDS = 2.0

    /** `kka.j0`：汉字与日文假名（默认额外行程 0，行尾触发 500ms rush 拖尾）。 */
    private val J0_BLOCKS = setOf(
        Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS,
        Character.UnicodeBlock.HIRAGANA,
        Character.UnicodeBlock.KATAKANA,
    )

    /** `kka.l0`：阿拉伯与天城文（不做强化与上浮）。 */
    private val L0_BLOCKS = setOf(
        Character.UnicodeBlock.ARABIC,
        Character.UnicodeBlock.ARABIC_SUPPLEMENT,
        Character.UnicodeBlock.ARABIC_EXTENDED_A,
        Character.UnicodeBlock.ARABIC_PRESENTATION_FORMS_A,
        Character.UnicodeBlock.ARABIC_PRESENTATION_FORMS_B,
        Character.UnicodeBlock.DEVANAGARI,
    )

    /** `kka.k0`：不启用长词柔光/缩放强化的脚本集合（含 `j0`、`l0`、泰文、韩文）。 */
    private val K0_BLOCKS = J0_BLOCKS + L0_BLOCKS + setOf(
        Character.UnicodeBlock.THAI,
        Character.UnicodeBlock.HANGUL_SYLLABLES,
        Character.UnicodeBlock.HANGUL_JAMO,
        Character.UnicodeBlock.HANGUL_COMPATIBILITY_JAMO,
    )

    /** 词内连续可发光字形簇区间（SDR 额外柔光与 HDR Gainmap 共享同一空间退光包络，含切句截断前移窗口）。 */
    data class GlowRun(
        val firstCluster: Int,
        val lastCluster: Int,
        val charStart: Int,
        val charEnd: Int,
        val beginMs: Float,
        val endMs: Float,
        val left: Float,
        val right: Float,
        val fadeStartMs: Float = endMs,
        val fadeEndMs: Float = endMs + HIGHLIGHT_TRAIL_FADE_MS,
    )

    data class MotionCluster(
        val charStart: Int,
        val charEnd: Int,
        val left: Float,
        val right: Float,
        val liftStartMs: Float,
        val liftEnabled: Boolean,
        val emphasisEnabled: Boolean,
        val riseStartMs: Float,
        val fallStartMs: Float,
        val phaseDurationMs: Float,
        val glowEnabled: Boolean = emphasisEnabled,
        val hanGlowBeginMs: Float = Float.NaN,
        val hanGlowEndMs: Float = Float.NaN,
        val glowBeginMs: Float = hanGlowBeginMs,
        val glowEndMs: Float = hanGlowEndMs,
    ) {
        val width: Float get() = (right - left).coerceAtLeast(0f)
        val centerX: Float get() = (left + right) * 0.5f
        val isHanGlow: Boolean get() = glowEnabled && !emphasisEnabled && hanGlowBeginMs.isFinite() && hanGlowEndMs.isFinite()
    }

    data class MotionWord(
        val line: Int,
        val charStart: Int,
        val charEnd: Int,
        val beginMs: Float,
        val endMs: Float,
        val left: Float,
        val right: Float,
        val centerX: Float,
        val charLength: Int,
        val isJ0: Boolean,
        val isK0: Boolean,
        val isL0: Boolean,
        val isLastOnLine: Boolean,
        val emphasized: Boolean,
        val peakScale: Float,
        val extraTravelPx: Float,
        val clusters: Array<MotionCluster>,
        val glowRuns: Array<GlowRun> = emptyArray(),
    ) {
        val width: Float get() = (right - left).coerceAtLeast(0f)
        val hasClusterGlow: Boolean get() = glowRuns.isNotEmpty() || clusters.any { it.glowEnabled }
    }

    data class LineMaskState(
        /** 归一化渐变头位置（LTR 为羽化右端，RTL 为羽化左端），可略大于 1 或小于 0 让羽化完整滑出。 */
        val headNorm: Float,
        val featherNorm: Float,
        val isRtl: Boolean,
        val fullyUnsung: Boolean,
        val fullySung: Boolean,
    )

    class AodWordMotionPlan(
        private val wordsByLine: Array<List<MotionWord>>,
        private val lineIsRtl: BooleanArray,
        val allWords: List<MotionWord>,
        val isBackground: Boolean,
        val firstStartMs: Float,
        val motionEndMs: Float,
    ) {
        val hasAnimatable: Boolean get() = allWords.isNotEmpty()
        val lineCount: Int get() = wordsByLine.size

        fun wordsForLine(line: Int): List<MotionWord> = wordsByLine[line]
        fun isLineRtl(line: Int): Boolean = if (line in lineIsRtl.indices) lineIsRtl[line] else false
    }

    fun containsBlock(text: String, start: Int, end: Int, blocks: Set<Character.UnicodeBlock>): Boolean {
        var index = start
        while (index < end) {
            val codePoint = Character.codePointAt(text, index)
            val block = Character.UnicodeBlock.of(codePoint)
            if (block != null && block in blocks) return true
            index += Character.charCount(codePoint)
        }
        return false
    }

    fun isJ0Text(text: String, start: Int = 0, end: Int = text.length): Boolean =
        containsBlock(text, start, end, J0_BLOCKS)

    fun isK0Text(text: String, start: Int = 0, end: Int = text.length): Boolean =
        containsBlock(text, start, end, K0_BLOCKS)

    fun isL0Text(text: String, start: Int = 0, end: Int = text.length): Boolean =
        containsBlock(text, start, end, L0_BLOCKS)

    /** 严格判定字形簇全部码点均为汉字（`UnicodeScript.HAN`），排除假名、标点、韩文、泰文、拉丁、阿拉伯与天城文。 */
    fun isHanCluster(text: String, start: Int, end: Int): Boolean {
        if (start < 0 || end > text.length || start >= end) return false
        var index = start
        var hasAny = false
        while (index < end) {
            val codePoint = Character.codePointAt(text, index)
            if (Character.UnicodeScript.of(codePoint) != Character.UnicodeScript.HAN) return false
            hasAny = true
            index += Character.charCount(codePoint)
        }
        return hasAny
    }

    /** 严格对齐 `kka_bad.java:2886-2915`：仅前景、时长 ≥ 1000ms、长度 ≤ 7、排除 `k0`/`l0` 才强化。 */
    fun isEmphasizedWord(
        isBackground: Boolean,
        durationMs: Float,
        charLength: Int,
        isK0: Boolean,
        isL0: Boolean,
    ): Boolean = !isBackground &&
        durationMs >= EMPHASIS_MIN_DURATION_MS &&
        charLength <= EMPHASIS_MAX_LENGTH &&
        !isK0 &&
        !isL0

    /** 1 秒内 1.0，1–2 秒线性升至 1.14，超过 2 秒封顶 1.14。 */
    fun peakScale(durationMs: Float): Float {
        if (durationMs < EMPHASIS_MIN_DURATION_MS) return 1f
        val fraction = ((durationMs - SCALE_START_MS) / (SCALE_FULL_MS - SCALE_START_MS))
            .coerceIn(0f, 1f)
        return 1f + (SCALE_MAX - 1f) * fraction
    }

    /** `kka.a0` 额外行程系数：调整的是额外扫过行程，不改变 30dp 羽化宽度。 */
    fun extraTravelFactor(isJ0: Boolean, isLastOnLine: Boolean, charLength: Int): Float = when {
        isJ0 -> 0f
        isLastOnLine -> 1.0f
        charLength <= 2 -> 0.5f
        else -> 0.25f
    }

    /** 标准三次贝塞尔缓动 (0.25, 0.1, 0.25, 1)。 */
    fun ease(value: Float): Float = cubicBezier(
        value = value,
        x1 = EASE_X1,
        y1 = EASE_Y1,
        x2 = EASE_X2,
        y2 = EASE_Y2,
    )

    private fun cubicBezier(value: Float, x1: Float, y1: Float, x2: Float, y2: Float): Float {
        val x = value.coerceIn(0f, 1f)
        if (x == 0f || x == 1f) return x
        var lo = 0f
        var hi = 1f
        repeat(20) {
            val mid = (lo + hi) * 0.5f
            if (bezier(mid, x1, x2) < x) lo = mid else hi = mid
        }
        return bezier((lo + hi) * 0.5f, y1, y2)
    }

    private fun bezier(t: Float, p1: Float, p2: Float): Float {
        val inverse = 1f - t
        return 3f * inverse * inverse * t * p1 + 3f * inverse * t * t * p2 + t * t * t
    }

    /**
     * 强化进度 `[0, 1]`，严格按 `kka.f`/`kka.g` 两段机制：
     * - 第一段 `[riseStart, fallStart)`：`ease((t - riseStart) / phaseDur)`；
     * - 第二段 `[fallStart, fallStart + phaseDur]`：取消第一段，从取消瞬间实际值按
     *   `1 - ease((t - fallStart) / phaseDur)` 回落到 0。
     */
    fun emphasisAt(
        riseStartMs: Float,
        fallStartMs: Float,
        phaseDurationMs: Float,
        positionMs: Double,
    ): Float {
        if (phaseDurationMs <= 0f || positionMs <= riseStartMs) return 0f
        val p = positionMs.toFloat()
        if (p < fallStartMs) {
            val riseFrac = ((p - riseStartMs) / phaseDurationMs).coerceIn(0f, 1f)
            return ease(riseFrac)
        }
        val cancelRiseFrac = ((fallStartMs - riseStartMs) / phaseDurationMs).coerceIn(0f, 1f)
        val actualAtCancel = ease(cancelRiseFrac)
        val fallFrac = ((p - fallStartMs) / phaseDurationMs).coerceIn(0f, 1f)
        if (fallFrac >= 1f) return 0f
        return actualAtCancel * (1f - ease(fallFrac))
    }

    private fun smootherStep(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return c * c * c * (c * (6f * c - 15f) + 10f)
    }

    /**
     * 计算 [GlowRun] 的独立空间退光起止窗口 `[fadeStartMs, fadeEndMs]`：
     * - 正常情况（无 `leaveMs` 或间隔充裕）：保持 `endMs .. endMs + 600ms`；
     * - 若 `leaveMs` 早于完整退光完成：将 600ms 空间退光窗口整体前移至 `leaveMs - 16ms` 前
     *   （不早于入光完成、不提前点亮未唱字；可用时间极短时平滑压缩并保留入光）。
     */
    fun resolveGlowRunFadeWindow(
        beginMs: Float,
        endMs: Float,
        leaveMs: Float?,
    ): Pair<Float, Float> {
        val defaultEnd = endMs + HIGHLIGHT_TRAIL_FADE_MS
        if (leaveMs == null || !leaveMs.isFinite() || leaveMs >= defaultEnd + TRAIL_LEAVE_MARGIN_MS) {
            return endMs to defaultEnd
        }
        val targetFadeEnd = maxOf(beginMs, leaveMs - TRAIL_LEAVE_MARGIN_MS)
        val avail = targetFadeEnd - beginMs
        if (avail <= 0f) return beginMs to beginMs
        val nominalRise = minOf(HIGHLIGHT_RISE_MS, (endMs - beginMs).coerceAtLeast(1f) * 0.25f).coerceAtLeast(1f)
        val minRise = minOf(nominalRise, avail * 0.30f)
        return if (avail >= HIGHLIGHT_TRAIL_FADE_MS + minRise) {
            (targetFadeEnd - HIGHLIGHT_TRAIL_FADE_MS) to targetFadeEnd
        } else {
            val fadeStart = (beginMs + minRise).coerceAtMost(targetFadeEnd)
            fadeStart to targetFadeEnd
        }
    }

    /**
     * 共用词级空间退光包络 `[0, 1]`（SDR 额外柔光与 HDR Gainmap 唯一来源，缩放轨迹仍独立走 [emphasisAt]）：
     * - 未唱到（`t <= beginMs`）：严格为 `0`，不提前不误亮；
     * - 入光段：在 `min(280ms, dur * 0.25, fadeStart - begin)` 内平滑升至 `1.0`；
     * - 持续段（直到 `fadeStartMs`）：保持 `1.0`，确保退光启动前有真实可退光量；
     * - 退光段（`fadeStartMs .. fadeEndMs`）：沿词宽（含单汉字内部）从左向右
     *   （RTL 镜像从右向左）以 C² 五次曲线柔和退至 `0.0`，无硬切、无接缝、无逐字重启。
     */
    fun highlightSpatialFactor(
        beginMs: Float,
        endMs: Float,
        normX: Float,
        positionMs: Double,
        isRtl: Boolean = false,
        fadeStartMs: Float = endMs,
        fadeEndMs: Float = endMs + HIGHLIGHT_TRAIL_FADE_MS,
    ): Float {
        val dur = endMs - beginMs
        if (dur <= 0f || fadeEndMs <= beginMs || positionMs <= beginMs) return 0f
        val p = positionMs.toFloat()
        if (p >= fadeEndMs) return 0f
        val safeFadeStart = fadeStartMs.coerceIn(beginMs, fadeEndMs)
        val riseCap = (safeFadeStart - beginMs).coerceAtLeast(0f)
        val riseDur = minOf(HIGHLIGHT_RISE_MS, dur * 0.25f, riseCap)
        if (riseDur > 0.5f && p < beginMs + riseDur) {
            return ease(((p - beginMs) / riseDur).coerceIn(0f, 1f))
        }
        if (p <= safeFadeStart) return 1f
        val trailDur = (fadeEndMs - safeFadeStart).coerceAtLeast(1f)
        val elapsed = p - safeFadeStart
        if (elapsed >= trailDur) return 0f
        val dirNorm = (if (isRtl) 1f - normX else normX).coerceIn(0f, 1f)
        val delaySpan = trailDur * HIGHLIGHT_TRAIL_DELAY_FRAC
        val fadeDur = (trailDur - delaySpan).coerceAtLeast(1f)
        val delay = dirNorm * delaySpan
        val local = ((elapsed - delay) / fadeDur).coerceIn(0f, 1f)
        return (1f - smootherStep(local)).coerceIn(0f, 1f)
    }

    /**
     * 汉字长音柔光强度 `[0, 1]`（不缩放，仅柔光）：委托给共用 [highlightSpatialFactor]（默认中心采样 `0.5f`）。
     */
    fun hanGlowAt(beginMs: Float, endMs: Float, positionMs: Double): Float {
        if (endMs - beginMs < EMPHASIS_MIN_DURATION_MS) return 0f
        return highlightSpatialFactor(beginMs, endMs, normX = 0.5f, positionMs = positionMs, isRtl = false)
    }

    /** 统一求值字形簇中心柔光强度（英文强化与汉字长音共用 [highlightSpatialFactor]，与缩放轨迹解耦）。 */
    fun glowIntensityAt(cluster: MotionCluster, positionMs: Double): Float = when {
        !cluster.glowEnabled -> 0f
        cluster.glowBeginMs.isFinite() && cluster.glowEndMs.isFinite() ->
            highlightSpatialFactor(cluster.glowBeginMs, cluster.glowEndMs, normX = 0.5f, positionMs = positionMs, isRtl = false)
        cluster.isHanGlow -> hanGlowAt(cluster.hanGlowBeginMs, cluster.hanGlowEndMs, positionMs)
        cluster.emphasisEnabled -> emphasisAt(
            cluster.riseStartMs,
            cluster.fallStartMs,
            cluster.phaseDurationMs,
            positionMs,
        )
        else -> 0f
    }

    /** 强化阴影 alpha（白色、零偏移、5dp、峰值 128）。 */
    fun emphasisGlowAlpha(emphasis: Float, motionFactor: Float = 1f): Int =
        (GLOW_PEAK_ALPHA * emphasis * motionFactor).roundToInt().coerceIn(0, GLOW_PEAK_ALPHA.toInt())

    /** 阻尼弹簧阶跃响应：从 0 到 [targetPx]，stiffness 25、dampingRatio 0.93。 */
    fun liftAt(liftStartMs: Float, positionMs: Double, targetPx: Float): Float {
        val seconds = (positionMs - liftStartMs) / 1_000.0
        if (seconds <= 0.0) return 0f
        if (seconds >= SPRING_SETTLE_SECONDS) return targetPx
        val omega = sqrt(SPRING_STIFFNESS.toDouble())
        val zeta = SPRING_DAMPING_RATIO.toDouble()
        val sigma = zeta * omega
        val damped = omega * sqrt(1.0 - zeta * zeta)
        val decay = exp(-sigma * seconds)
        val response = 1.0 - decay * (cos(damped * seconds) + (sigma / damped) * sin(damped * seconds))
        return (targetPx * response).toFloat()
    }

    /** 切行回落系数：1 表示保持当前偏移，0 表示落回基线。 */
    fun settleFactor(elapsedMs: Float, durationMs: Float): Float {
        if (durationMs <= 0f) return 0f
        if (elapsedMs <= 0f) return 1f
        if (elapsedMs >= durationMs) return 0f
        return 1f - ease(elapsedMs / durationMs)
    }

    fun shouldUseMotion(
        enabled: Boolean,
        plan: AodWordMotionPlan?,
    ): Boolean = enabled && plan != null && plan.hasAnimatable

    /**
     * 将原版 `drawLineSweep` 的「底层 [dimColor] + 顶层 `SRC_OVER` [brightColor] * [brightness]」
     * 等价合并为单次 `DST_IN` 遮罩色（白色带目标 alpha：`outA = B*b + D*(1 - B*b)`）。
     * - 前景（`0xFFFFFFFF` / `0x66FFFFFF`）：未唱 `102`（40%），已唱 `255`；
     * - 伴唱（`0xBFFFFFFF` / `0x4CFFFFFF`）：未唱 `76`，已唱 `210`（与原 `SRC_OVER` 完全一致）。
     */
    fun compositeAlphaColor(brightColor: Int, dimColor: Int, brightness: Double): Int {
        val b = brightness.coerceIn(0.0, 1.0)
        val brightA = ((brightColor ushr 24) and 0xFF) / 255.0
        val dimA = ((dimColor ushr 24) and 0xFF) / 255.0
        val topA = brightA * b
        val outA = (topA + dimA * (1.0 - topA)).coerceIn(0.0, 1.0)
        val alphaByte = (outA * 255.0).roundToInt().coerceIn(0, 255)
        return (alphaByte shl 24) or 0x00FFFFFF
    }

    /**
     * 把 [AodWordFill.profile] 输出的 `(coord, brightness)` 折线转为单次 `DST_IN` 遮罩停靠点。
     * 支持 LTR 与 RTL；当屏幕 X 随字符坐标递减（RTL）时自动反转为升序写入 `[0f, 1f]`。
     * 返回写入的停靠点数（`< 2` 时调用方应改用纯色 `DST_IN`）。
     */
    fun writeProfileMaskStops(
        profileBuffer: DoubleArray,
        profileCount: Int,
        lineStart: Int,
        lineEnd: Int,
        textLength: Int,
        charLeft: FloatArray,
        charRight: FloatArray,
        maskLeft: Float,
        maskRight: Float,
        isRtl: Boolean,
        brightColor: Int,
        dimColor: Int,
        outColors: IntArray,
        outPositions: FloatArray,
    ): Int {
        val rawStops = profileCount / 2
        if (rawStops <= 0 || maskRight <= maskLeft || textLength <= 0) return 0
        val width = maskRight - maskLeft
        val lastValid = (lineEnd - 1).coerceAtLeast(lineStart).coerceAtMost(textLength - 1)
        fun coordToNorm(coord: Double): Float {
            val index = coord.toInt().coerceIn(lineStart, lastValid)
            val fraction = (coord - index).coerceIn(0.0, 1.0).toFloat()
            val x = if (isRtl) {
                charRight[index] + (charLeft[index] - charRight[index]) * fraction
            } else {
                charLeft[index] + (charRight[index] - charLeft[index]) * fraction
            }
            return ((x - maskLeft) / width).coerceIn(0f, 1f)
        }
        val firstNorm = coordToNorm(profileBuffer[0])
        val lastNorm = coordToNorm(profileBuffer[(rawStops - 1) * 2])
        val reversed = rawStops >= 2 && lastNorm < firstNorm
        var previous = 0f
        for (i in 0 until rawStops) {
            val src = if (reversed) rawStops - 1 - i else i
            val pos = coordToNorm(profileBuffer[src * 2]).coerceIn(previous, 1f)
            outPositions[i] = pos
            previous = pos
            outColors[i] = compositeAlphaColor(brightColor, dimColor, profileBuffer[src * 2 + 1])
        }
        return rawStops
    }

    /**
     * 计算视觉行统一 `DST_IN` 遮罩进度（匹配 `kka.b0` + `dka` + `eka`）：
     * 继承上一词终点，线性推进，行尾 `j0` 词完成后在 500ms 内将 30dp 羽化完整推出行尾。
     */
    fun computeLineMaskState(
        words: List<MotionWord>,
        maskLeft: Float,
        maskRight: Float,
        featherPx: Float,
        isRtl: Boolean,
        positionMs: Double,
    ): LineMaskState {
        val width = (maskRight - maskLeft).coerceAtLeast(1f)
        val featherNorm = (featherPx / width).coerceIn(0f, 1f)
        if (words.isEmpty()) {
            return LineMaskState(
                headNorm = if (isRtl) 1f else 0f,
                featherNorm = featherNorm,
                isRtl = isRtl,
                fullyUnsung = true,
                fullySung = false,
            )
        }
        val firstBegin = words.first().beginMs
        if (positionMs < firstBegin) {
            return LineMaskState(
                headNorm = if (isRtl) 1f else 0f,
                featherNorm = featherNorm,
                isRtl = isRtl,
                fullyUnsung = true,
                fullySung = false,
            )
        }
        var headNorm = if (isRtl) 1f else 0f
        for (word in words) {
            val wordStartNorm = if (isRtl) {
                ((word.right - maskLeft) / width).coerceIn(0f, 1f)
            } else {
                ((word.left - maskLeft) / width).coerceIn(0f, 1f)
            }
            val startHead = if (isRtl) minOf(headNorm, wordStartNorm) else maxOf(headNorm, wordStartNorm)
            val wordWidthNorm = (word.width / width).coerceAtLeast(0f)
            val extraNorm = (word.extraTravelPx / width).coerceAtLeast(0f)
            val overlap = if (isRtl) wordStartNorm - startHead else startHead - wordStartNorm
            val travelNorm = (wordWidthNorm + extraNorm - overlap).coerceAtLeast(0f)
            val endHead = if (isRtl) startHead - travelNorm else startHead + travelNorm

            if (positionMs < word.beginMs) {
                break
            }
            if (positionMs < word.endMs) {
                val dur = (word.endMs - word.beginMs).coerceAtLeast(1f)
                val frac = ((positionMs.toFloat() - word.beginMs) / dur).coerceIn(0f, 1f)
                headNorm = if (isRtl) startHead - travelNorm * frac else startHead + travelNorm * frac
                return LineMaskState(
                    headNorm = headNorm,
                    featherNorm = featherNorm,
                    isRtl = isRtl,
                    fullyUnsung = false,
                    fullySung = false,
                )
            }
            headNorm = endHead
        }
        val lastWord = words.last()
        if (lastWord.isJ0 && positionMs >= lastWord.endMs) {
            val rushTarget = if (isRtl) -featherNorm else 1f + featherNorm
            val rushFrac = ((positionMs.toFloat() - lastWord.endMs) / RUSH_TAIL_MS).coerceIn(0f, 1f)
            headNorm = headNorm + (rushTarget - headNorm) * rushFrac
        }
        val fullySung = if (isRtl) headNorm + featherNorm <= 0f else headNorm - featherNorm >= 1f
        val fullyUnsung = if (isRtl) headNorm >= 1f else headNorm <= 0f
        return LineMaskState(
            headNorm = headNorm,
            featherNorm = featherNorm,
            isRtl = isRtl,
            fullyUnsung = fullyUnsung,
            fullySung = fullySung,
        )
    }

    /** 写入 4 个 `DST_IN` 渐变停靠点颜色与位置（复用调用方数组，零帧内分配）。 */
    fun writeMaskStops(
        state: LineMaskState,
        isBackground: Boolean,
        outColors: IntArray,
        outPositions: FloatArray,
    ) {
        val sungColor = ((if (isBackground) BG_SUNG_ALPHA else FG_SUNG_ALPHA) shl 24) or 0x00FFFFFF
        val unsungColor = (UNSUNG_ALPHA shl 24) or 0x00FFFFFF
        if (state.isRtl) {
            val p1 = state.headNorm.coerceIn(0f, 1f)
            val p2 = (state.headNorm + state.featherNorm).coerceIn(p1, 1f)
            outPositions[0] = 0f
            outPositions[1] = p1
            outPositions[2] = p2
            outPositions[3] = 1f
            outColors[0] = unsungColor
            outColors[1] = unsungColor
            outColors[2] = sungColor
            outColors[3] = sungColor
        } else {
            val p1 = (state.headNorm - state.featherNorm).coerceIn(0f, 1f)
            val p2 = state.headNorm.coerceIn(p1, 1f)
            outPositions[0] = 0f
            outPositions[1] = p1
            outPositions[2] = p2
            outPositions[3] = 1f
            outColors[0] = sungColor
            outColors[1] = sungColor
            outColors[2] = unsungColor
            outColors[3] = unsungColor
        }
    }

    /** 按同一份行遮罩状态计算指定横坐标处的高光已唱进度系数 `[0, 1]`（供局部 HDR Gainmap 同步渐变）。 */
    fun maskAlphaFraction(
        state: LineMaskState,
        x: Float,
        maskLeft: Float,
        maskRight: Float,
    ): Float {
        val width = (maskRight - maskLeft).coerceAtLeast(1f)
        val norm = ((x - maskLeft) / width).coerceIn(0f, 1f)
        return if (state.isRtl) {
            val p1 = state.headNorm.coerceIn(0f, 1f)
            val p2 = (state.headNorm + state.featherNorm).coerceIn(p1, 1f)
            when {
                norm >= p2 -> 1f
                norm <= p1 || p2 <= p1 -> 0f
                else -> (norm - p1) / (p2 - p1)
            }
        } else {
            val p1 = (state.headNorm - state.featherNorm).coerceIn(0f, 1f)
            val p2 = state.headNorm.coerceIn(p1, 1f)
            when {
                norm <= p1 -> 1f
                norm >= p2 || p2 <= p1 -> 0f
                else -> (p2 - norm) / (p2 - p1)
            }
        }
    }

    /** 计算强化词各字形簇在水平居中补偿后的目标 X 偏移量（避免放大后相邻字重叠）。 */
    fun computeCenteredOffsets(
        clusters: Array<MotionCluster>,
        scales: FloatArray,
        wordCenterX: Float,
        outDx: FloatArray,
    ) {
        var totalScaledWidth = 0f
        for (i in clusters.indices) {
            totalScaledWidth += clusters[i].width * scales[i]
        }
        var cursor = wordCenterX - totalScaledWidth * 0.5f
        for (i in clusters.indices) {
            val scaledWidth = clusters[i].width * scales[i]
            val targetCenter = cursor + scaledWidth * 0.5f
            outDx[i] = targetCenter - clusters[i].centerX
            cursor += scaledWidth
        }
    }

    /**
     * 建立全屏 Standby 逐字动效计划。
     * - 校验非空白字符完全匹配；
     * - 跨换行或几何无效时返回 null（调用方回退原逻辑）。
     */
    fun plan(
        text: String,
        words: List<LyricWord>,
        lineOf: IntArray,
        lineCount: Int,
        charLeft: FloatArray,
        charRight: FloatArray,
        lineLeft: FloatArray,
        lineRight: FloatArray,
        lineIsRtl: BooleanArray = BooleanArray(lineCount),
        featherPx: Float = 90f,
        isBackground: Boolean = false,
        leaveMs: Float? = null,
    ): AodWordMotionPlan? {
        val length = text.length
        if (length == 0 || lineCount <= 0 || lineOf.size < length ||
            charLeft.size < length || charRight.size < length ||
            lineLeft.size < lineCount || lineRight.size < lineCount
        ) return null

        val nonWhitespace = IntArray(length)
        var nonWhitespaceCount = 0
        for (index in 0 until length) {
            if (!text[index].isWhitespace()) nonWhitespace[nonWhitespaceCount++] = index
        }
        if (nonWhitespaceCount == 0) return null

        val expected = StringBuilder(nonWhitespaceCount)
        for (i in 0 until nonWhitespaceCount) expected.append(text[nonWhitespace[i]])
        val actual = StringBuilder(nonWhitespaceCount)
        for (word in words) {
            val wt = word.text.orEmpty()
            for (ch in wt) {
                if (!ch.isWhitespace()) actual.append(ch)
            }
        }
        if (expected.length != actual.length) return null
        for (i in 0 until expected.length) {
            if (expected[i] != actual[i]) return null
        }

        data class RawWord(
            val line: Int,
            val start: Int,
            val end: Int,
            val beginMs: Float,
            val endMs: Float,
            val charLength: Int,
        )

        val rawByLine = Array(lineCount) { ArrayList<RawWord>() }
        var cursor = 0
        for (word in words) {
            val wordText = word.text.orEmpty()
            val count = wordText.count { !it.isWhitespace() }
            if (count == 0) continue
            if (cursor + count > nonWhitespaceCount) return null
            val start = nonWhitespace[cursor]
            val end = nonWhitespace[cursor + count - 1] + 1
            cursor += count
            val beginMs = word.begin.toFloat()
            val endMs = AodWordProgress.effectiveEnd(word).toFloat()
            if (endMs <= beginMs) continue
            val line = lineOf[start]
            if (line !in 0 until lineCount || lineOf[end - 1] != line) return null
            rawByLine[line] += RawWord(line, start, end, beginMs, endMs, count)
        }
        if (cursor != nonWhitespaceCount) return null

        val wordsByLine = Array(lineCount) { ArrayList<MotionWord>() }
        val allWords = ArrayList<MotionWord>()
        var firstStartMs = Float.MAX_VALUE
        var motionEndMs = 0f

        for (line in 0 until lineCount) {
            val lineRaw = rawByLine[line]
            for (wordIndex in lineRaw.indices) {
                val raw = lineRaw[wordIndex]
                val isLastOnLine = wordIndex == lineRaw.lastIndex
                val isJ0 = isJ0Text(text, raw.start, raw.end)
                val isK0 = isK0Text(text, raw.start, raw.end)
                val isL0 = isL0Text(text, raw.start, raw.end)
                val duration = raw.endMs - raw.beginMs
                val emphasized = isEmphasizedWord(
                    isBackground = isBackground,
                    durationMs = duration,
                    charLength = raw.charLength,
                    isK0 = isK0,
                    isL0 = isL0,
                )
                val peak = if (emphasized) peakScale(duration) else 1f
                val boundaries = graphemeBoundaries(text, raw.start, raw.end)
                val rawClusterCount = if (boundaries != null && boundaries.size >= 2) boundaries.size - 1 else 1
                // 强化前景词与非 l0 的 k0 多字词按字形簇拆分，普通短词/伴唱非 k0 保持整词单元。
                val splitByCluster = boundaries != null && rawClusterCount > 1 &&
                    (emphasized || (isK0 && !isL0))
                val clusterCount = if (splitByCluster) rawClusterCount else 1
                val clusters = ArrayList<MotionCluster>(clusterCount)
                val phaseDuration = minOf(duration, EMPHASIS_MAX_PHASE_MS)
                val emphasisStagger = minOf(EMPHASIS_STAGGER_FACTOR * duration / clusterCount, EMPHASIS_MAX_STAGGER_MS)
                val fallOffset = 2f * duration / clusterCount
                var valid = true

                for (clusterIndex in 0 until clusterCount) {
                    val cStart = if (splitByCluster) boundaries[clusterIndex] else raw.start
                    val cEnd = if (splitByCluster) boundaries[clusterIndex + 1] else raw.end
                    val cLeft = minOf(charLeft[cStart], charLeft[cEnd - 1])
                    val cRight = maxOf(charRight[cStart], charRight[cEnd - 1])
                    if (cRight < cLeft) {
                        valid = false
                        break
                    }
                    val clusterBegin = raw.beginMs + (duration / clusterCount) * clusterIndex
                    val clusterEnd = raw.beginMs + (duration / clusterCount) * (clusterIndex + 1)
                    val clusterDuration = clusterEnd - clusterBegin
                    val hanGlow = !isBackground && !emphasized && !isL0 &&
                        isHanCluster(text, cStart, cEnd) &&
                        clusterDuration >= EMPHASIS_MIN_DURATION_MS
                    val liftStart = when {
                        emphasized -> raw.beginMs + clusterIndex * emphasisStagger
                        splitByCluster -> clusterBegin
                        else -> raw.beginMs
                    }
                    val riseStart = raw.beginMs + clusterIndex * emphasisStagger
                    val fallStart = riseStart + fallOffset
                    clusters += MotionCluster(
                        charStart = cStart,
                        charEnd = cEnd,
                        left = cLeft,
                        right = cRight,
                        liftStartMs = liftStart,
                        liftEnabled = !isL0,
                        emphasisEnabled = emphasized,
                        riseStartMs = riseStart,
                        fallStartMs = fallStart,
                        phaseDurationMs = phaseDuration,
                        glowEnabled = emphasized || hanGlow,
                        hanGlowBeginMs = if (hanGlow) clusterBegin else Float.NaN,
                        hanGlowEndMs = if (hanGlow) clusterEnd else Float.NaN,
                        glowBeginMs = when {
                            emphasized -> raw.beginMs
                            hanGlow -> clusterBegin
                            else -> Float.NaN
                        },
                        glowEndMs = when {
                            emphasized -> raw.endMs
                            hanGlow -> clusterEnd
                            else -> Float.NaN
                        },
                    )
                    if (emphasized) {
                        motionEndMs = maxOf(motionEndMs, fallStart + phaseDuration, raw.endMs + HIGHLIGHT_TRAIL_FADE_MS)
                    }
                    if (hanGlow) {
                        motionEndMs = maxOf(motionEndMs, clusterEnd + HIGHLIGHT_TRAIL_FADE_MS)
                    }
                    if (!isL0) {
                        motionEndMs = maxOf(motionEndMs, liftStart + MOTION_TAIL_MS)
                    }
                }
                if (!valid || clusters.isEmpty()) return null

                val clusterArray = clusters.toTypedArray()
                val glowRunList = ArrayList<GlowRun>()
                var rStart = 0
                while (rStart < clusterArray.size) {
                    if (!clusterArray[rStart].glowEnabled) {
                        rStart++
                        continue
                    }
                    var rEnd = rStart
                    while (rEnd + 1 < clusterArray.size && clusterArray[rEnd + 1].glowEnabled) {
                        rEnd++
                    }
                    var runBegin = Float.POSITIVE_INFINITY
                    var runEnd = Float.NEGATIVE_INFINITY
                    var runLeft = Float.POSITIVE_INFINITY
                    var runRight = Float.NEGATIVE_INFINITY
                    for (k in rStart..rEnd) {
                        val cl = clusterArray[k]
                        val gb = if (cl.glowBeginMs.isFinite()) cl.glowBeginMs else raw.beginMs
                        val ge = if (cl.glowEndMs.isFinite()) cl.glowEndMs else raw.endMs
                        if (gb < runBegin) runBegin = gb
                        if (ge > runEnd) runEnd = ge
                        if (cl.left < runLeft) runLeft = cl.left
                        if (cl.right > runRight) runRight = cl.right
                    }
                    if (runEnd > runBegin && runRight >= runLeft) {
                        val (fadeStart, fadeEnd) = resolveGlowRunFadeWindow(runBegin, runEnd, leaveMs)
                        glowRunList += GlowRun(
                            firstCluster = rStart,
                            lastCluster = rEnd,
                            charStart = clusterArray[rStart].charStart,
                            charEnd = clusterArray[rEnd].charEnd,
                            beginMs = runBegin,
                            endMs = runEnd,
                            left = runLeft,
                            right = runRight,
                            fadeStartMs = fadeStart,
                            fadeEndMs = fadeEnd,
                        )
                        motionEndMs = maxOf(motionEndMs, fadeEnd)
                    }
                    rStart = rEnd + 1
                }

                val wordLeft = clusterArray.minOf { it.left }
                val wordRight = clusterArray.maxOf { it.right }
                if (wordRight < wordLeft) return null
                val extraTravel = featherPx * extraTravelFactor(isJ0, isLastOnLine, raw.charLength)
                val motionWord = MotionWord(
                    line = line,
                    charStart = raw.start,
                    charEnd = raw.end,
                    beginMs = raw.beginMs,
                    endMs = raw.endMs,
                    left = wordLeft,
                    right = wordRight,
                    centerX = (wordLeft + wordRight) * 0.5f,
                    charLength = raw.charLength,
                    isJ0 = isJ0,
                    isK0 = isK0,
                    isL0 = isL0,
                    isLastOnLine = isLastOnLine,
                    emphasized = emphasized,
                    peakScale = peak,
                    extraTravelPx = extraTravel,
                    clusters = clusterArray,
                    glowRuns = glowRunList.toTypedArray(),
                )
                wordsByLine[line] += motionWord
                allWords += motionWord
                if (raw.beginMs < firstStartMs) firstStartMs = raw.beginMs
                val tailMs = if (isLastOnLine && isJ0) RUSH_TAIL_MS else 0f
                motionEndMs = maxOf(motionEndMs, raw.endMs + tailMs)
            }
        }
        if (allWords.isEmpty()) return null
        val rtlCopy = BooleanArray(lineCount) { line -> if (line < lineIsRtl.size) lineIsRtl[line] else false }
        return AodWordMotionPlan(
            wordsByLine = Array(lineCount) { line -> wordsByLine[line] },
            lineIsRtl = rtlCopy,
            allWords = allWords,
            isBackground = isBackground,
            firstStartMs = firstStartMs,
            motionEndMs = motionEndMs,
        )
    }

    /** 按 Unicode 字形簇切分 [start, end)，保留代理对、组合字与 ZWJ 连字。 */
    fun graphemeBoundaries(text: String, start: Int, end: Int): IntArray? {
        if (start < 0 || end > text.length || start >= end) return null
        val iterator = BreakIterator.getCharacterInstance(Locale.ROOT)
        iterator.setText(text.substring(start, end))
        val result = ArrayList<Int>()
        var boundary = iterator.first()
        while (boundary != BreakIterator.DONE) {
            result += start + boundary
            boundary = iterator.next()
        }
        if (result.firstOrNull() != start || result.lastOrNull() != end) return null
        return result.toIntArray()
    }
}
