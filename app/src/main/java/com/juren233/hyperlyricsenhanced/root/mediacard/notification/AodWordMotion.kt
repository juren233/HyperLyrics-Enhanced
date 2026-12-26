/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import com.juren233.hyperlyricsenhanced.common.lyric.CjkLyricWordSegmenter
import com.juren233.hyperlyricsenhanced.common.lyric.CjkLyricWordSegmenter.CjkLanguage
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
 * - 强化条件（英文等非 `k0`/`l0`）：仅前景、词累计时长 D ≥ 1000ms、长度 ≤ 7 才启用
 *   白色 5dp 零偏移柔光（峰值 alpha 128）与 1.0→1.14 缩放（1s–2s 线性封顶）。
 * - 统一 CJK（中文 1–5 / 日文 1–7 / 韩文 1–7）前景词/成语强化：经 [CjkLyricWordSegmenter]
 *   按行判定语种并聚合同行无长停顿（≤ 160ms）且经标点剥离的连续片段，满足门槛后启用整词柔光
 *   （SDR + 局部 HDR）与英文同款缩放（每字严格从自身 `clusterBegin` 起跳防偷跑，并经
 *   [computeLineWordHorizontalShifts] 做无压字/无裁切弹性避让）。
 * - 普通短词、伴唱不额外发光或放大；保留 -2dp（stiffness 25 / damping 0.93）弹簧上浮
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

    /** 统一 CJK（中/日/韩）词/成语触发与聚合参数。 */
    const val CJK_WORD_GAP_MS = 160f
    const val HAN_WORD_GAP_MS = CJK_WORD_GAP_MS
    const val CJK_SOFT_BREAK_GAP_MS = 80f
    const val CJK_SOFT_BREAK_LONG_DUR_MS = 700f
    const val CJK_SOFT_BREAK_SHORT_DUR_MS = 350f
    const val CJK_SOFT_BREAK_RATIO = 2.5f
    const val CJK_WORD_MIN_SCALE = 1.04f
    const val HAN_WORD_MIN_SCALE = CJK_WORD_MIN_SCALE
    const val HAN_MAX_WORD_LENGTH = CjkLyricWordSegmenter.MAX_ZH_WORD_LENGTH
    const val JA_MAX_WORD_LENGTH = CjkLyricWordSegmenter.MAX_JA_WORD_LENGTH
    const val KO_MAX_WORD_LENGTH = CjkLyricWordSegmenter.MAX_KO_WORD_LENGTH
    const val HAN_CHAR_HOLD_MIN_MS = 800f
    const val HAN_2CHAR_MIN_MS = 1_100f
    const val HAN_3_4CHAR_MIN_MS = 1_500f
    const val ZH_3_5CHAR_MIN_MS = 1_500f
    const val JA_3_7CHAR_MIN_MS = 1_400f
    const val KO_3_7CHAR_MIN_MS = 1_350f

    const val HIGHLIGHT_RISE_MS = 280f
    const val HIGHLIGHT_TRAIL_FADE_MS = 600f
    /** 退光从左向右（RTL 镜像）扫过整词的起止延迟占比：前 40% 错峰铺开、每个位置自身 60%（360ms）C² 柔和渐变熄灭。 */
    const val HIGHLIGHT_TRAIL_DELAY_FRAC = 0.40f
    /** 预留一帧安全余量，确保切句前（激活态、零模糊、满 HDR）最后可见帧已完成左→右退光归零。 */
    const val TRAIL_LEAVE_MARGIN_MS = 16f
    /** 紧接切句时退光起点相对 [AodWordFill.SETTLE_MS] 补满起点的后移量（ms），避免像 250320 一样提前截断右半边。 */
    const val TRAIL_ACTIVE_LEAD_OFFSET_MS = 20f
    /** 未知 `leaveMs` 兜底切句回落窗口末尾预留的安全尾段时长（ms），防止 1–2 帧时差硬切归零。 */
    const val TRAIL_SETTLE_TAIL_MS = 40f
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
        val isHanWordEmphasis: Boolean = false,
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

        fun wordsForLine(line: Int): List<MotionWord> =
            if (line in wordsByLine.indices) wordsByLine[line] else emptyList()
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

    private val EXPLICIT_PUNCTUATION_CHARS: Set<Char> = hashSetOf(
        '，', '。', '、', '！', '？', '：', '；',
        '「', '」', '『', '』', '（', '）', '(', ')',
        '《', '》', '〈', '〉', '【', '】',
        '…', '—', '～', '~', '·', '・',
        ',', '.', '!', '?', ';', ':', '\'', '"',
    )

    fun isPunctuationCodePoint(cp: Int): Boolean {
        if (cp <= 0xFFFF && cp.toChar() in EXPLICIT_PUNCTUATION_CHARS) return true
        return when (Character.getType(cp).toByte()) {
            Character.CONNECTOR_PUNCTUATION,
            Character.DASH_PUNCTUATION,
            Character.START_PUNCTUATION,
            Character.END_PUNCTUATION,
            Character.INITIAL_QUOTE_PUNCTUATION,
            Character.FINAL_QUOTE_PUNCTUATION,
            Character.OTHER_PUNCTUATION,
            -> true
            else -> false
        }
    }

    private fun isCjkTargetCodePoint(cp: Int, language: CjkLanguage): Boolean = when (language) {
        CjkLanguage.CHINESE -> CjkLyricWordSegmenter.isHanCodePoint(cp)
        CjkLanguage.JAPANESE -> CjkLyricWordSegmenter.isJapaneseScriptCodePoint(cp)
        CjkLanguage.KOREAN -> CjkLyricWordSegmenter.isHangulCodePoint(cp)
    }

    private fun containsCjkTarget(text: String, start: Int, end: Int, language: CjkLanguage): Boolean {
        var index = start
        while (index < end) {
            val cp = Character.codePointAt(text, index)
            if (isCjkTargetCodePoint(cp, language)) return true
            index += Character.charCount(cp)
        }
        return false
    }

    private fun isAllCjkTarget(text: String, start: Int, end: Int, language: CjkLanguage): Boolean {
        if (start < 0 || end > text.length || start >= end) return false
        var index = start
        var hasAny = false
        while (index < end) {
            val cp = Character.codePointAt(text, index)
            if (!isCjkTargetCodePoint(cp, language)) return false
            hasAny = true
            index += Character.charCount(cp)
        }
        return hasAny
    }

    private fun isAllPunctuation(text: String, start: Int, end: Int): Boolean {
        if (start < 0 || end > text.length || start >= end) return false
        var index = start
        var hasAny = false
        while (index < end) {
            val cp = Character.codePointAt(text, index)
            if (!isPunctuationCodePoint(cp)) return false
            hasAny = true
            index += Character.charCount(cp)
        }
        return hasAny
    }

    /** 严格判定字形簇全部码点均为汉字（`UnicodeScript.HAN`），排除假名、标点、韩文、泰文、拉丁、阿拉伯与天城文。 */
    fun isHanCluster(text: String, start: Int, end: Int): Boolean =
        isAllCjkTarget(text, start, end, CjkLanguage.CHINESE)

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

    /**
     * 统一 CJK 前景词/成语高光与缩放门槛：
     * - `CHINESE` (1..5): `k==1: >=1000ms`; `k==2: (max>=800 && dur>=1000) || dur>=1100`; `k in 3..5: (max>=800 && dur>=1000) || dur>=1500`
     * - `JAPANESE` (1..7): `k==1: >=1000ms`; `k==2: (max>=800 && dur>=1000) || dur>=1100`; `k in 3..7: (max>=800 && dur>=1000) || dur>=1400`
     * - `KOREAN` (1..7): `k==1: >=1000ms`; `k==2: (max>=800 && dur>=1000) || dur>=1100`; `k in 3..7: (max>=800 && dur>=1000) || dur>=1350`
     */
    fun isCjkWordEmphasized(
        isBackground: Boolean,
        isL0: Boolean,
        language: CjkLanguage,
        charCount: Int,
        wordDurationMs: Float,
        maxCharDurationMs: Float,
    ): Boolean {
        val maxLen = when (language) {
            CjkLanguage.CHINESE -> HAN_MAX_WORD_LENGTH
            CjkLanguage.JAPANESE -> JA_MAX_WORD_LENGTH
            CjkLanguage.KOREAN -> KO_MAX_WORD_LENGTH
        }
        if (isBackground || isL0 || charCount !in 1..maxLen) return false
        val multiMinMs = when (language) {
            CjkLanguage.CHINESE -> ZH_3_5CHAR_MIN_MS
            CjkLanguage.JAPANESE -> JA_3_7CHAR_MIN_MS
            CjkLanguage.KOREAN -> KO_3_7CHAR_MIN_MS
        }
        return when (charCount) {
            1 -> wordDurationMs >= EMPHASIS_MIN_DURATION_MS
            2 -> (maxCharDurationMs >= HAN_CHAR_HOLD_MIN_MS && wordDurationMs >= EMPHASIS_MIN_DURATION_MS) ||
                wordDurationMs >= HAN_2CHAR_MIN_MS
            else -> (maxCharDurationMs >= HAN_CHAR_HOLD_MIN_MS && wordDurationMs >= EMPHASIS_MIN_DURATION_MS) ||
                wordDurationMs >= multiMinMs
        }
    }

    /** 中文前景纯汉字词/成语（k ∈ 1..5）兼容入口，委托 [isCjkWordEmphasized]。 */
    fun isHanWordSchemeAEmphasized(
        isBackground: Boolean,
        isL0: Boolean,
        charCount: Int,
        wordDurationMs: Float,
        maxCharDurationMs: Float,
    ): Boolean = isCjkWordEmphasized(
        isBackground = isBackground,
        isL0 = isL0,
        language = CjkLanguage.CHINESE,
        charCount = charCount,
        wordDurationMs = wordDurationMs,
        maxCharDurationMs = maxCharDurationMs,
    )

    /** 1 秒内 1.0，1–2 秒线性升至 1.14，超过 2 秒封顶 1.14。 */
    fun peakScale(durationMs: Float): Float {
        if (durationMs < EMPHASIS_MIN_DURATION_MS) return 1f
        val fraction = ((durationMs - SCALE_START_MS) / (SCALE_FULL_MS - SCALE_START_MS))
            .coerceIn(0f, 1f)
        return 1f + (SCALE_MAX - 1f) * fraction
    }

    /** 统一 CJK 词/成语缩放峰值：单调平滑，区间 `[1.04, 1.14]`。 */
    fun cjkWordPeakScale(wordDurationMs: Float): Float {
        if (wordDurationMs < EMPHASIS_MIN_DURATION_MS) return 1f
        return maxOf(CJK_WORD_MIN_SCALE, peakScale(wordDurationMs)).coerceAtMost(SCALE_MAX)
    }

    /** 中文方案 A 词/成语缩放峰值兼容入口，委托 [cjkWordPeakScale]。 */
    fun hanWordPeakScale(wordDurationMs: Float): Float = cjkWordPeakScale(wordDurationMs)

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
     * - 未知 `leaveMs` 或行间空档充裕（`leaveMs - 16ms >= endMs + 600ms`）：保持原版 `endMs .. endMs + 600ms`；
     * - `leaveMs - 16ms <= beginMs`：退化为空窗口 `beginMs .. beginMs`；
     * - 紧接切句或行间空档不足时：严格在 `leaveMs - 16ms` 前归零（绝不拖入切句后旧行模糊与掉透明度窗口），
     *   同时将 `fadeStart` 对齐 [AodWordFill.SETTLE_MS] 补满起点后移 `20ms`（不晚于 `endMs`、不早于入光段），
     *   避免将整个 600ms 窗过度前移到未唱完的左半段导致右半截断。
     */
    fun resolveGlowRunFadeWindow(
        beginMs: Float,
        endMs: Float,
        leaveMs: Float?,
    ): Pair<Float, Float> {
        val defaultEnd = endMs + HIGHLIGHT_TRAIL_FADE_MS
        if (leaveMs == null || !leaveMs.isFinite()) {
            return endMs to defaultEnd
        }
        val targetEnd = leaveMs - TRAIL_LEAVE_MARGIN_MS
        if (targetEnd <= beginMs) {
            return beginMs to beginMs
        }
        if (targetEnd >= defaultEnd) {
            return endMs to defaultEnd
        }
        val fillSettleStart = minOf(endMs, leaveMs - AodWordFill.SETTLE_MS.toFloat())
        val avail = (targetEnd - beginMs).coerceAtLeast(0f)
        val nominalRise = minOf(HIGHLIGHT_RISE_MS, (endMs - beginMs).coerceAtLeast(1f) * 0.25f).coerceAtLeast(1f)
        val minRise = minOf(nominalRise, avail * 0.30f)
        val fadeStart = minOf(
            endMs,
            maxOf(
                fillSettleStart + TRAIL_ACTIVE_LEAD_OFFSET_MS,
                targetEnd - HIGHLIGHT_TRAIL_FADE_MS,
                beginMs + minRise,
            ),
        ).coerceAtMost(targetEnd)
        return fadeStart to targetEnd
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

    /**
     * 切句回落期柔光/局部 HDR 尾段兜底系数：
     * - `0 .. durationMs - 40ms` 保持 `1f`，不干扰 [highlightSpatialFactor] 从左向右空间退光波；
     * - 最后 `40ms` 以 `1 - smootherStep` 平滑兜底归零，防止 1–2 帧时差硬切归零。
     */
    fun settleGlowTailFactor(elapsedMs: Float, settleDurationMs: Float): Float {
        if (settleDurationMs <= 0f || elapsedMs >= settleDurationMs) return 0f
        val tailStart = (settleDurationMs - TRAIL_SETTLE_TAIL_MS).coerceAtLeast(0f)
        if (elapsedMs <= tailStart) return 1f
        val tailDur = (settleDurationMs - tailStart).coerceAtLeast(1f)
        return (1f - smootherStep((elapsedMs - tailStart) / tailDur)).coerceIn(0f, 1f)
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
     * 计算同一视觉行各词当前帧因缩放产生的无压字、无裁切水平弹性避让偏移。
     * - 支持 LTR / RTL（按视觉 `left` 升序打包后写回原逻辑索引）；
     * - [alignment]：`-1` 左对齐（锁 `>= availableLeft`）、`0` 居中（对称展开）、`1` 右对齐（锁 `<= availableRight`）；
     * - 当整行剩余可用宽不足以容纳全部外扩量时，按比例收敛各词外扩系数（写入可选 [outScaleFactors]），
     *   保证绝不压字、绝不裁切边界，且随缩放同步丝滑归零。
     */
    fun computeLineWordHorizontalShifts(
        words: List<MotionWord>,
        leftExpansions: FloatArray,
        rightExpansions: FloatArray,
        lineLeft: Float,
        lineRight: Float,
        availableLeft: Float = lineLeft,
        availableRight: Float = lineRight,
        alignment: Int = 0,
        outShifts: FloatArray,
        outScaleFactors: FloatArray? = null,
        scratchOrder: IntArray? = null,
        scratchEffLeftExp: FloatArray? = null,
        scratchEffRightExp: FloatArray? = null,
        scratchPackShift: FloatArray? = null,
    ) {
        val n = words.size
        if (n == 0) return
        var anyExpansion = false
        for (i in 0 until n) {
            outShifts[i] = 0f
            if (outScaleFactors != null) outScaleFactors[i] = 1f
            if (leftExpansions[i] > 0.001f || rightExpansions[i] > 0.001f) {
                anyExpansion = true
            }
        }
        if (!anyExpansion) return

        // 若为单调递增 LTR，直接按 0..n-1；若存在 RTL/乱序，按视觉 left 排序。
        var sorted = true
        for (i in 1 until n) {
            if (words[i].left < words[i - 1].left) {
                sorted = false
                break
            }
        }
        val order = if (scratchOrder != null && scratchOrder.size >= n) {
            scratchOrder.also { arr ->
                for (i in 0 until n) arr[i] = i
            }
        } else {
            IntArray(n) { it }
        }
        if (!sorted) {
            for (i in 1 until n) {
                val key = order[i]
                val keyLeft = words[key].left
                var j = i - 1
                while (j >= 0 && words[order[j]].left > keyLeft) {
                    order[j + 1] = order[j]
                    j--
                }
                order[j + 1] = key
            }
        }

        val effLeftExp = if (scratchEffLeftExp != null && scratchEffLeftExp.size >= n) {
            scratchEffLeftExp
        } else {
            FloatArray(n)
        }
        val effRightExp = if (scratchEffRightExp != null && scratchEffRightExp.size >= n) {
            scratchEffRightExp
        } else {
            FloatArray(n)
        }
        var totalWordWidth = 0f
        var totalExp = 0f
        for (k in 0 until n) {
            val idx = order[k]
            val w = words[idx].width
            val le = leftExpansions[idx].coerceAtLeast(0f)
            val re = rightExpansions[idx].coerceAtLeast(0f)
            effLeftExp[k] = le
            effRightExp[k] = re
            totalWordWidth += w
            totalExp += le + re
        }

        val boundLeft = minOf(availableLeft, availableRight)
        val boundRight = maxOf(availableLeft, availableRight)
        val availSpan = (boundRight - boundLeft).coerceAtLeast(0f)
        val maxTotalExp = (availSpan - totalWordWidth).coerceAtLeast(0f)
        val damping = if (totalExp > maxTotalExp + 0.001f) {
            (maxTotalExp / totalExp).coerceIn(0f, 1f)
        } else {
            1f
        }
        if (damping < 1f) {
            for (k in 0 until n) {
                effLeftExp[k] *= damping
                effRightExp[k] *= damping
                if (outScaleFactors != null) outScaleFactors[order[k]] = damping
            }
        }

        // 第 1 遍：从左到右消除相邻重叠，形成互不重叠的紧致簇。
        val packShift = if (scratchPackShift != null && scratchPackShift.size >= n) {
            scratchPackShift.also { arr ->
                for (i in 0 until n) arr[i] = 0f
            }
        } else {
            FloatArray(n)
        }
        for (k in 1 until n) {
            val prevIdx = order[k - 1]
            val curIdx = order[k]
            val prevRight = words[prevIdx].right + effRightExp[k - 1] + packShift[k - 1]
            val curLeft = words[curIdx].left - effLeftExp[k]
            if (prevRight > curLeft) {
                packShift[k] = prevRight - curLeft
            }
        }

        // 第 2 遍：按连通重叠簇根据对齐方向定位（左/中/右），确保无扩张时其余词完全不动。
        var groupStart = 0
        while (groupStart < n) {
            var groupEnd = groupStart
            while (groupEnd + 1 < n) {
                val r = words[order[groupEnd]].right + effRightExp[groupEnd] + packShift[groupEnd]
                val nl = words[order[groupEnd + 1]].left - effLeftExp[groupEnd + 1] + packShift[groupEnd + 1]
                if (nl - r <= 0.05f) {
                    groupEnd++
                } else {
                    break
                }
            }
            var groupExpanding = false
            for (k in groupStart..groupEnd) {
                if (effLeftExp[k] > 0.001f || effRightExp[k] > 0.001f || packShift[k] > 0.001f) {
                    groupExpanding = true
                    break
                }
            }
            if (groupExpanding) {
                val origL = words[order[groupStart]].left
                val origR = words[order[groupEnd]].right
                val packL = words[order[groupStart]].left - effLeftExp[groupStart] + packShift[groupStart]
                val packR = words[order[groupEnd]].right + effRightExp[groupEnd] + packShift[groupEnd]
                var delta = when {
                    alignment < 0 -> origL - packL
                    alignment > 0 -> origR - packR
                    else -> (origL + origR) * 0.5f - (packL + packR) * 0.5f
                }
                if (packL + delta < boundLeft) delta = boundLeft - packL
                if (packR + delta > boundRight) delta = boundRight - packR
                for (k in groupStart..groupEnd) {
                    packShift[k] += delta
                }
            }
            groupStart = groupEnd + 1
        }

        // 第 3 遍：保证组间在对齐平移/边界钳制后仍无交叉重叠（先左→右推开，再右→左回压）。
        for (k in 1 until n) {
            val prevRight = words[order[k - 1]].right + effRightExp[k - 1] + packShift[k - 1]
            val curLeft = words[order[k]].left - effLeftExp[k] + packShift[k]
            if (prevRight > curLeft) {
                packShift[k] += prevRight - curLeft
            }
        }
        val lastRight = words[order[n - 1]].right + effRightExp[n - 1] + packShift[n - 1]
        if (lastRight > boundRight) {
            packShift[n - 1] -= lastRight - boundRight
            for (k in n - 2 downTo 0) {
                val curLeft = words[order[k + 1]].left - effLeftExp[k + 1] + packShift[k + 1]
                val prevRight = words[order[k]].right + effRightExp[k] + packShift[k]
                if (prevRight > curLeft) {
                    packShift[k] -= prevRight - curLeft
                }
            }
        }
        val firstLeft = words[order[0]].left - effLeftExp[0] + packShift[0]
        if (firstLeft < boundLeft) {
            val push = boundLeft - firstLeft
            packShift[0] += push
            for (k in 1 until n) {
                val prevRight = words[order[k - 1]].right + effRightExp[k - 1] + packShift[k - 1]
                val curLeft = words[order[k]].left - effLeftExp[k] + packShift[k]
                if (prevRight > curLeft) {
                    packShift[k] += prevRight - curLeft
                }
            }
        }

        for (k in 0 until n) {
            outShifts[order[k]] = packShift[k]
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

        data class CjkAtom(
            val charStart: Int,
            val charEnd: Int,
            val beginMs: Float,
            val endMs: Float,
            val left: Float,
            val right: Float,
        )

        fun buildGlowRuns(
            clusterArray: Array<MotionCluster>,
            fallbackBegin: Float,
            fallbackEnd: Float,
        ): Array<GlowRun> {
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
                    val gb = if (cl.glowBeginMs.isFinite()) cl.glowBeginMs else fallbackBegin
                    val ge = if (cl.glowEndMs.isFinite()) cl.glowEndMs else fallbackEnd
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
            return glowRunList.toTypedArray()
        }

        fun emitCjkSegmentedWord(
            line: Int,
            atoms: List<CjkAtom>,
            language: CjkLanguage,
            isLastOnLine: Boolean,
        ): MotionWord? {
            if (atoms.isEmpty()) return null
            val wordStart = atoms.first().charStart
            val wordEnd = atoms.last().charEnd
            val wordBegin = atoms.first().beginMs
            val wordEndMs = atoms.last().endMs
            val wordDur = wordEndMs - wordBegin
            if (wordDur <= 0f) return null
            var maxCharDur = 0f
            for (atom in atoms) {
                val d = atom.endMs - atom.beginMs
                if (d > maxCharDur) maxCharDur = d
            }
            val isL0 = isL0Text(text, wordStart, wordEnd)
            val cjkEmphasized = isCjkWordEmphasized(
                isBackground = isBackground,
                isL0 = isL0,
                language = language,
                charCount = atoms.size,
                wordDurationMs = wordDur,
                maxCharDurationMs = maxCharDur,
            )
            val peak = if (cjkEmphasized) cjkWordPeakScale(wordDur) else 1f
            val (fadeStart, fadeEnd) = if (cjkEmphasized) {
                resolveGlowRunFadeWindow(wordBegin, wordEndMs, leaveMs)
            } else {
                wordEndMs to wordEndMs
            }

            val clusters = Array(atoms.size) { idx ->
                val atom = atoms[idx]
                // 关键防偷跑：缩放 riseStart 与上浮 liftStart 均严格等于该字真实 beginMs；
                // 缩放起跳与回落时长与句末退光窗解耦，保持原版 600ms 柔顺起伏（切句时由 settling 顺接归零）。
                val riseStart = atom.beginMs
                val liftStart = atom.beginMs
                val fallStart: Float
                val phaseDuration: Float
                if (!cjkEmphasized || fadeEnd <= riseStart) {
                    fallStart = riseStart
                    phaseDuration = 0f
                } else if (riseStart < fadeStart) {
                    fallStart = fadeStart
                    phaseDuration = HIGHLIGHT_TRAIL_FADE_MS
                } else {
                    fallStart = (riseStart + fadeEnd) * 0.5f
                    phaseDuration = HIGHLIGHT_TRAIL_FADE_MS
                }
                if (cjkEmphasized) {
                    motionEndMs = maxOf(motionEndMs, fallStart + phaseDuration, fadeEnd)
                }
                if (!isL0) {
                    motionEndMs = maxOf(motionEndMs, liftStart + MOTION_TAIL_MS)
                }
                MotionCluster(
                    charStart = atom.charStart,
                    charEnd = atom.charEnd,
                    left = atom.left,
                    right = atom.right,
                    liftStartMs = liftStart,
                    liftEnabled = !isL0,
                    emphasisEnabled = cjkEmphasized,
                    riseStartMs = riseStart,
                    fallStartMs = fallStart,
                    phaseDurationMs = phaseDuration,
                    glowEnabled = cjkEmphasized,
                    hanGlowBeginMs = Float.NaN,
                    hanGlowEndMs = Float.NaN,
                    glowBeginMs = if (cjkEmphasized) wordBegin else Float.NaN,
                    glowEndMs = if (cjkEmphasized) wordEndMs else Float.NaN,
                )
            }

            val glowRuns = if (cjkEmphasized) {
                buildGlowRuns(clusters, wordBegin, wordEndMs)
            } else {
                emptyArray()
            }
            val wordLeft = clusters.minOf { it.left }
            val wordRight = clusters.maxOf { it.right }
            if (wordRight < wordLeft) return null
            val isJ0 = language != CjkLanguage.KOREAN
            val tailMs = if (isLastOnLine && isJ0) RUSH_TAIL_MS else 0f
            motionEndMs = maxOf(motionEndMs, wordEndMs + tailMs)
            if (wordBegin < firstStartMs) firstStartMs = wordBegin

            return MotionWord(
                line = line,
                charStart = wordStart,
                charEnd = wordEnd,
                beginMs = wordBegin,
                endMs = wordEndMs,
                left = wordLeft,
                right = wordRight,
                centerX = (wordLeft + wordRight) * 0.5f,
                charLength = atoms.size,
                isJ0 = isJ0,
                isK0 = true,
                isL0 = isL0,
                isLastOnLine = isLastOnLine,
                emphasized = cjkEmphasized,
                peakScale = peak,
                extraTravelPx = 0f,
                clusters = clusters,
                glowRuns = glowRuns,
                isHanWordEmphasis = cjkEmphasized,
            )
        }

        fun emitPunctuationAtom(
            line: Int,
            atom: CjkAtom,
            isJ0: Boolean,
            isLastOnLine: Boolean,
        ): MotionWord? {
            if (atom.endMs <= atom.beginMs || atom.right < atom.left) return null
            val cluster = MotionCluster(
                charStart = atom.charStart,
                charEnd = atom.charEnd,
                left = atom.left,
                right = atom.right,
                liftStartMs = atom.beginMs,
                liftEnabled = false,
                emphasisEnabled = false,
                riseStartMs = atom.beginMs,
                fallStartMs = atom.beginMs,
                phaseDurationMs = 0f,
                glowEnabled = false,
            )
            val tailMs = if (isLastOnLine && isJ0) RUSH_TAIL_MS else 0f
            motionEndMs = maxOf(motionEndMs, atom.endMs + tailMs)
            if (atom.beginMs < firstStartMs) firstStartMs = atom.beginMs
            return MotionWord(
                line = line,
                charStart = atom.charStart,
                charEnd = atom.charEnd,
                beginMs = atom.beginMs,
                endMs = atom.endMs,
                left = atom.left,
                right = atom.right,
                centerX = (atom.left + atom.right) * 0.5f,
                charLength = 1,
                isJ0 = isJ0,
                isK0 = true,
                isL0 = false,
                isLastOnLine = isLastOnLine,
                emphasized = false,
                peakScale = 1f,
                extraTravelPx = 0f,
                clusters = arrayOf(cluster),
                glowRuns = emptyArray(),
                isHanWordEmphasis = false,
            )
        }

        fun emitStandardRawWord(raw: RawWord, isLastOnLine: Boolean): MotionWord? {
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

            for (clusterIndex in 0 until clusterCount) {
                val cStart = if (splitByCluster) boundaries[clusterIndex] else raw.start
                val cEnd = if (splitByCluster) boundaries[clusterIndex + 1] else raw.end
                val cLeft = minOf(charLeft[cStart], charLeft[cEnd - 1])
                val cRight = maxOf(charRight[cStart], charRight[cEnd - 1])
                if (cRight < cLeft) return null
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
            if (clusters.isEmpty()) return null

            val clusterArray = clusters.toTypedArray()
            val glowRuns = buildGlowRuns(clusterArray, raw.beginMs, raw.endMs)

            val wordLeft = clusterArray.minOf { it.left }
            val wordRight = clusterArray.maxOf { it.right }
            if (wordRight < wordLeft) return null
            val extraTravel = featherPx * extraTravelFactor(isJ0, isLastOnLine, raw.charLength)
            if (raw.beginMs < firstStartMs) firstStartMs = raw.beginMs
            val tailMs = if (isLastOnLine && isJ0) RUSH_TAIL_MS else 0f
            motionEndMs = maxOf(motionEndMs, raw.endMs + tailMs)
            return MotionWord(
                line = raw.line,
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
                glowRuns = glowRuns,
            )
        }

        // 0 = raw non-CJK, 1 = CJK target atom, 2 = punctuation atom, 3 = other atom split from CJK word
        class LinePiece(
            val kind: Int,
            val raw: RawWord? = null,
            val atom: CjkAtom? = null,
        )

        for (line in 0 until lineCount) {
            val lineRaw = rawByLine[line]
            if (lineRaw.isEmpty()) continue

            if (isBackground) {
                for (wordIndex in lineRaw.indices) {
                    val mw = emitStandardRawWord(lineRaw[wordIndex], wordIndex == lineRaw.lastIndex) ?: return null
                    wordsByLine[line] += mw
                    allWords += mw
                }
                continue
            }

            val lineStartIdx = lineRaw.first().start
            val lineEndIdx = lineRaw.last().end
            val lineLang = CjkLyricWordSegmenter.detectLineCjkLanguage(text.substring(lineStartIdx, lineEndIdx))
            if (lineLang == null) {
                for (wordIndex in lineRaw.indices) {
                    val mw = emitStandardRawWord(lineRaw[wordIndex], wordIndex == lineRaw.lastIndex) ?: return null
                    wordsByLine[line] += mw
                    allWords += mw
                }
                continue
            }

            // 将包含目标 CJK 字符的 RawWord 展开并安全剥离前后/夹杂标点，英文/拉丁词与 l0 保持原样。
            val pieces = ArrayList<LinePiece>(lineRaw.size)
            for (r in lineRaw) {
                if (!containsCjkTarget(text, r.start, r.end, lineLang)) {
                    pieces += LinePiece(kind = 0, raw = r)
                    continue
                }
                val rDur = r.endMs - r.beginMs
                val boundaries = graphemeBoundaries(text, r.start, r.end)
                val count = if (boundaries != null && boundaries.size >= 2) boundaries.size - 1 else 1
                var nonWsCount = 0
                for (ci in 0 until count) {
                    val cStart = if (boundaries != null && boundaries.size >= 2) boundaries[ci] else r.start
                    val cEnd = if (boundaries != null && boundaries.size >= 2) boundaries[ci + 1] else r.end
                    if (!text.substring(cStart, cEnd).all(Char::isWhitespace)) nonWsCount++
                }
                if (nonWsCount <= 0) continue
                var nonWsIdx = 0
                for (ci in 0 until count) {
                    val cStart = if (boundaries != null && boundaries.size >= 2) boundaries[ci] else r.start
                    val cEnd = if (boundaries != null && boundaries.size >= 2) boundaries[ci + 1] else r.end
                    if (text.substring(cStart, cEnd).all(Char::isWhitespace)) continue
                    val cLeft = minOf(charLeft[cStart], charLeft[cEnd - 1])
                    val cRight = maxOf(charRight[cStart], charRight[cEnd - 1])
                    if (cRight < cLeft) return null
                    val cBegin = r.beginMs + (rDur / nonWsCount) * nonWsIdx
                    val cEndMs = r.beginMs + (rDur / nonWsCount) * (nonWsIdx + 1)
                    nonWsIdx++
                    val atom = CjkAtom(cStart, cEnd, cBegin, cEndMs, cLeft, cRight)
                    when {
                        isAllCjkTarget(text, cStart, cEnd, lineLang) -> pieces += LinePiece(kind = 1, atom = atom)
                        isAllPunctuation(text, cStart, cEnd) -> pieces += LinePiece(kind = 2, atom = atom)
                        else -> pieces += LinePiece(
                            kind = 3,
                            raw = RawWord(line, cStart, cEnd, cBegin, cEndMs, (cEnd - cStart).coerceAtLeast(1)),
                        )
                    }
                }
            }

            val maxSegLen = when (lineLang) {
                CjkLanguage.CHINESE -> HAN_MAX_WORD_LENGTH
                CjkLanguage.JAPANESE -> JA_MAX_WORD_LENGTH
                CjkLanguage.KOREAN -> KO_MAX_WORD_LENGTH
            }
            var pieceIdx = 0
            while (pieceIdx < pieces.size) {
                val piece = pieces[pieceIdx]
                when (piece.kind) {
                    1 -> {
                        var runEndIdx = pieceIdx
                        while (runEndIdx + 1 < pieces.size) {
                            val nextPiece = pieces[runEndIdx + 1]
                            if (nextPiece.kind != 1) break
                            val prevAtom = pieces[runEndIdx].atom!!
                            val nextAtom = nextPiece.atom!!
                            val gap = nextAtom.beginMs - prevAtom.endMs
                            if (prevAtom.charEnd == nextAtom.charStart && gap <= CJK_WORD_GAP_MS) {
                                runEndIdx++
                            } else {
                                break
                            }
                        }

                        val atoms = ArrayList<CjkAtom>(runEndIdx - pieceIdx + 1)
                        val runTextBuilder = StringBuilder()
                        val atomOffsets = ArrayList<Int>(runEndIdx - pieceIdx + 1)
                        for (pi in pieceIdx..runEndIdx) {
                            val atom = pieces[pi].atom!!
                            atomOffsets += runTextBuilder.length
                            runTextBuilder.append(text, atom.charStart, atom.charEnd)
                            atoms += atom
                        }
                        val runText = runTextBuilder.toString()
                        val atomEndOffsets = IntArray(atoms.size) { idx ->
                            if (idx + 1 < atoms.size) atomOffsets[idx + 1] else runText.length
                        }
                        val softBreakAfter = if (atoms.size > 1 && runText.isNotEmpty()) {
                            var anySoftBreak = false
                            val flags = BooleanArray(runText.length)
                            for (idx in 0 until atoms.size - 1) {
                                val cur = atoms[idx]
                                val nxt = atoms[idx + 1]
                                val gap = nxt.beginMs - cur.endMs
                                val curDur = cur.endMs - cur.beginMs
                                val nxtDur = nxt.endMs - nxt.beginMs
                                val isBreak = gap > CJK_SOFT_BREAK_GAP_MS ||
                                    (curDur >= CJK_SOFT_BREAK_LONG_DUR_MS &&
                                        nxtDur <= CJK_SOFT_BREAK_SHORT_DUR_MS &&
                                        curDur >= nxtDur * CJK_SOFT_BREAK_RATIO)
                                if (isBreak) {
                                    val pos = atomEndOffsets[idx] - 1
                                    if (pos in flags.indices) {
                                        flags[pos] = true
                                        anySoftBreak = true
                                    }
                                }
                            }
                            if (anySoftBreak) flags else null
                        } else {
                            null
                        }

                        val rawRanges = CjkLyricWordSegmenter.segmentRanges(
                            text = runText,
                            language = lineLang,
                            softBreakAfter = softBreakAfter,
                        )
                        val tokenSlices = ArrayList<List<CjkAtom>>()
                        var atomCursor = 0
                        for (range in rawRanges) {
                            val startAtom = atomCursor
                            while (atomCursor < atoms.size && atomEndOffsets[atomCursor] <= range.last + 1) {
                                atomCursor++
                            }
                            if (atomCursor > startAtom) {
                                val size = atomCursor - startAtom
                                if (size <= maxSegLen) {
                                    tokenSlices += atoms.subList(startAtom, atomCursor)
                                } else if (lineLang == CjkLanguage.CHINESE) {
                                    // 兜底分词器若返回超 5 字长片段，按单字切开防止误触。
                                    for (single in startAtom until atomCursor) {
                                        tokenSlices += atoms.subList(single, single + 1)
                                    }
                                } else {
                                    var cur = startAtom
                                    while (cur < atomCursor) {
                                        val endChunk = minOf(atomCursor, cur + maxSegLen)
                                        tokenSlices += atoms.subList(cur, endChunk)
                                        cur = endChunk
                                    }
                                }
                            }
                        }
                        while (atomCursor < atoms.size) {
                            tokenSlices += atoms.subList(atomCursor, atomCursor + 1)
                            atomCursor++
                        }

                        val isRunAtLineEnd = runEndIdx == pieces.lastIndex
                        for (ti in tokenSlices.indices) {
                            val isLast = isRunAtLineEnd && ti == tokenSlices.lastIndex
                            val motionWord = emitCjkSegmentedWord(line, tokenSlices[ti], lineLang, isLast) ?: return null
                            wordsByLine[line] += motionWord
                            allWords += motionWord
                        }
                        pieceIdx = runEndIdx + 1
                    }
                    2 -> {
                        val isLast = pieceIdx == pieces.lastIndex
                        val motionWord = emitPunctuationAtom(
                            line = line,
                            atom = piece.atom!!,
                            isJ0 = lineLang != CjkLanguage.KOREAN,
                            isLastOnLine = isLast,
                        ) ?: return null
                        wordsByLine[line] += motionWord
                        allWords += motionWord
                        pieceIdx++
                    }
                    else -> {
                        val isLast = pieceIdx == pieces.lastIndex
                        val motionWord = emitStandardRawWord(piece.raw!!, isLast) ?: return null
                        wordsByLine[line] += motionWord
                        allWords += motionWord
                        pieceIdx++
                    }
                }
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
