/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.common.lyric

import android.content.Context
import java.lang.reflect.Method
import java.text.BreakIterator
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Standby 与 Apple Music 歌词页共用的 CJK 词级高光、曲线与 HDR 增益参数（单一来源）。
 *
 * 本类不依赖核心内部类或三方压缩库，可同步到 Apple Music Provider Pack 独立编译；
 * 运行时通过核心类加载器（parent-first）桥接核心的离线 jieba + HMM + BudouX 分词器，
 * 在旧核心或独立单测环境下安全回退至 `BreakIterator`。
 */
object CjkLyricsHighlightPolicy {

    const val LANGUAGE_CHINESE = 0
    const val LANGUAGE_JAPANESE = 1
    const val LANGUAGE_KOREAN = 2

    const val MAX_ZH_WORD_LENGTH = 5
    const val MAX_JA_WORD_LENGTH = 7
    const val MAX_KO_WORD_LENGTH = 7

    const val GLOW_RADIUS_DP = 5f
    const val GLOW_PEAK_ALPHA = 128f
    const val SCALE_MAX = 1.14f
    const val SCALE_START_MS = 1_000f
    const val SCALE_FULL_MS = 2_000f
    const val EMPHASIS_MIN_DURATION_MS = 1_000f
    const val EMPHASIS_MAX_LENGTH = 7

    const val CJK_WORD_GAP_MS = 160f
    const val CJK_SOFT_BREAK_GAP_MS = 80f
    const val CJK_SOFT_BREAK_LONG_DUR_MS = 700f
    const val CJK_SOFT_BREAK_SHORT_DUR_MS = 350f
    const val CJK_SOFT_BREAK_RATIO = 2.5f
    const val CJK_WORD_MIN_SCALE = 1.04f

    const val HAN_CHAR_HOLD_MIN_MS = 800f
    const val HAN_2CHAR_MIN_MS = 1_100f
    const val ZH_3_5CHAR_MIN_MS = 1_500f
    const val JA_3_7CHAR_MIN_MS = 1_400f
    const val KO_3_7CHAR_MIN_MS = 1_350f

    const val HIGHLIGHT_RISE_MS = 280f
    const val HIGHLIGHT_TRAIL_FADE_MS = 600f
    const val HIGHLIGHT_TRAIL_DELAY_FRAC = 0.40f
    const val TRAIL_LEAVE_MARGIN_MS = 16f
    const val TRAIL_ACTIVE_LEAD_OFFSET_MS = 20f
    const val DEFAULT_FILL_SETTLE_MS = 300f

    const val EASE_X1 = 0.25f
    const val EASE_Y1 = 0.1f
    const val EASE_X2 = 0.25f
    const val EASE_Y2 = 1f

    /** HDR 局部高光共用参数（与 StandbyHdrWindowController 一致）。 */
    const val HDR_HEADROOM_EPSILON = 1.01f
    const val MAX_WORD_HDR_RATIO = 2.5f
    const val HDR_RATIO_QUANTIZE_STEP = 0.05f
    private const val HDR_RATIO_QUANTIZE_INV = 20f

    private val L0_BLOCKS = setOf(
        Character.UnicodeBlock.ARABIC,
        Character.UnicodeBlock.ARABIC_SUPPLEMENT,
        Character.UnicodeBlock.ARABIC_EXTENDED_A,
        Character.UnicodeBlock.ARABIC_PRESENTATION_FORMS_A,
        Character.UnicodeBlock.ARABIC_PRESENTATION_FORMS_B,
        Character.UnicodeBlock.DEVANAGARI,
    )

    private val EXPLICIT_PUNCTUATION_CHARS: Set<Char> = hashSetOf(
        '，', '。', '、', '！', '？', '：', '；',
        '「', '」', '『', '』', '（', '）', '(', ')',
        '《', '》', '〈', '〉', '【', '】',
        '…', '—', '～', '~', '·', '・',
        ',', '.', '!', '?', ';', ':', '\'', '"',
    )

    private const val SEGMENTER_CLASS_NAME =
        "com.juren233.hyperlyricsenhanced.common.lyric.CjkLyricWordSegmenter"

    @Volatile
    private var bridgeLookupDone: Boolean = false

    @Volatile
    private var bridgeWarmUpMethod: Method? = null

    @Volatile
    private var bridgeSegmentMethod: Method? = null

    fun resolveTargetHdrRatioValue(rawRatio: Float): Float {
        if (!rawRatio.isFinite() || rawRatio <= HDR_HEADROOM_EPSILON) return 1f
        val clamped = minOf(rawRatio, MAX_WORD_HDR_RATIO)
        val quantized = Math.round(clamped * HDR_RATIO_QUANTIZE_INV) / HDR_RATIO_QUANTIZE_INV
        return quantized.coerceIn(1f, MAX_WORD_HDR_RATIO)
    }

    fun isHanCodePoint(cp: Int): Boolean =
        Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN

    fun isJapaneseKanaOrLong(cp: Int): Boolean =
        cp in 0x3040..0x309F ||
            cp in 0x30A0..0x30FF ||
            cp in 0x31F0..0x31FF ||
            cp == 0x30FC

    fun isJapaneseScriptCodePoint(cp: Int): Boolean =
        isHanCodePoint(cp) || isJapaneseKanaOrLong(cp) || cp == 0x3005

    fun isHangulCodePoint(cp: Int): Boolean =
        cp in 0xAC00..0xD7AF ||
            cp in 0x1100..0x11FF ||
            cp in 0x3130..0x318F

    fun isCjkTargetCodePoint(cp: Int, language: Int): Boolean = when (language) {
        LANGUAGE_CHINESE -> isHanCodePoint(cp)
        LANGUAGE_JAPANESE -> isJapaneseScriptCodePoint(cp)
        LANGUAGE_KOREAN -> isHangulCodePoint(cp)
        else -> false
    }

    fun detectLineCjkLanguage(text: String): Int? {
        var hasHangul = false
        var hasHan = false
        var i = 0
        while (i < text.length) {
            val cp = Character.codePointAt(text, i)
            if (isJapaneseKanaOrLong(cp)) return LANGUAGE_JAPANESE
            if (isHangulCodePoint(cp)) {
                hasHangul = true
            } else if (isHanCodePoint(cp)) {
                hasHan = true
            }
            i += Character.charCount(cp)
        }
        return when {
            hasHangul -> LANGUAGE_KOREAN
            hasHan -> LANGUAGE_CHINESE
            else -> null
        }
    }

    fun maxWordLength(language: Int): Int = when (language) {
        LANGUAGE_CHINESE -> MAX_ZH_WORD_LENGTH
        LANGUAGE_JAPANESE -> MAX_JA_WORD_LENGTH
        LANGUAGE_KOREAN -> MAX_KO_WORD_LENGTH
        else -> MAX_ZH_WORD_LENGTH
    }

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

    fun isL0Text(text: String, start: Int = 0, end: Int = text.length): Boolean {
        var index = start
        while (index < end) {
            val cp = Character.codePointAt(text, index)
            val block = Character.UnicodeBlock.of(cp)
            if (block != null && block in L0_BLOCKS) return true
            index += Character.charCount(cp)
        }
        return false
    }

    fun isAllCjkTarget(text: String, start: Int, end: Int, language: Int): Boolean {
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

    fun containsCjkTarget(text: String, start: Int, end: Int, language: Int): Boolean {
        var index = start
        while (index < end) {
            val cp = Character.codePointAt(text, index)
            if (isCjkTargetCodePoint(cp, language)) return true
            index += Character.charCount(cp)
        }
        return false
    }

    fun isAllPunctuation(text: String, start: Int, end: Int): Boolean {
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

    fun isCjkWordEmphasized(
        isBackground: Boolean,
        isL0: Boolean,
        language: Int,
        charCount: Int,
        wordDurationMs: Float,
        maxCharDurationMs: Float,
    ): Boolean {
        val maxLen = maxWordLength(language)
        if (isBackground || isL0 || charCount !in 1..maxLen) return false
        val multiMinMs = when (language) {
            LANGUAGE_CHINESE -> ZH_3_5CHAR_MIN_MS
            LANGUAGE_JAPANESE -> JA_3_7CHAR_MIN_MS
            LANGUAGE_KOREAN -> KO_3_7CHAR_MIN_MS
            else -> ZH_3_5CHAR_MIN_MS
        }
        return when (charCount) {
            1 -> wordDurationMs >= EMPHASIS_MIN_DURATION_MS
            2 -> (maxCharDurationMs >= HAN_CHAR_HOLD_MIN_MS && wordDurationMs >= EMPHASIS_MIN_DURATION_MS) ||
                wordDurationMs >= HAN_2CHAR_MIN_MS
            else -> (maxCharDurationMs >= HAN_CHAR_HOLD_MIN_MS && wordDurationMs >= EMPHASIS_MIN_DURATION_MS) ||
                wordDurationMs >= multiMinMs
        }
    }

    fun peakScale(durationMs: Float): Float {
        if (durationMs < EMPHASIS_MIN_DURATION_MS) return 1f
        val fraction = ((durationMs - SCALE_START_MS) / (SCALE_FULL_MS - SCALE_START_MS))
            .coerceIn(0f, 1f)
        return 1f + (SCALE_MAX - 1f) * fraction
    }

    fun cjkWordPeakScale(wordDurationMs: Float): Float {
        if (wordDurationMs < EMPHASIS_MIN_DURATION_MS) return 1f
        return maxOf(CJK_WORD_MIN_SCALE, peakScale(wordDurationMs)).coerceAtMost(SCALE_MAX)
    }

    fun ease(value: Float): Float = cubicBezier(value, EASE_X1, EASE_Y1, EASE_X2, EASE_Y2)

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

    fun smootherStep(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        return c * c * c * (c * (6f * c - 15f) + 10f)
    }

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

    fun resolveGlowRunFadeWindow(
        beginMs: Float,
        endMs: Float,
        leaveMs: Float?,
        fillSettleMs: Float = DEFAULT_FILL_SETTLE_MS,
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
        val fillSettleStart = minOf(endMs, leaveMs - fillSettleMs)
        val avail = (targetEnd - beginMs).coerceAtLeast(0f)
        val nominalRise = minOf(HIGHLIGHT_RISE_MS, (endMs - beginMs).coerceAtLeast(1f) * 0.25f)
            .coerceAtLeast(1f)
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

    fun emphasisGlowAlpha(emphasis: Float, motionFactor: Float = 1f): Int =
        (GLOW_PEAK_ALPHA * emphasis * motionFactor).roundToInt().coerceIn(0, GLOW_PEAK_ALPHA.toInt())

    fun shouldSoftBreak(
        prevBeginMs: Float,
        prevEndMs: Float,
        nextBeginMs: Float,
        nextEndMs: Float,
    ): Boolean {
        val gap = nextBeginMs - prevEndMs
        val curDur = prevEndMs - prevBeginMs
        val nxtDur = nextEndMs - nextBeginMs
        return gap > CJK_SOFT_BREAK_GAP_MS ||
            (curDur >= CJK_SOFT_BREAK_LONG_DUR_MS &&
                nxtDur <= CJK_SOFT_BREAK_SHORT_DUR_MS &&
                curDur >= nxtDur * CJK_SOFT_BREAK_RATIO)
    }

    /**
     * 计算同一视觉行各段（词）因缩放产生的无压字、无裁切水平弹性避让偏移。
     * 与 `AodWordMotion.computeLineWordHorizontalShifts` 同一算法，供 Apple Music CJK 高光共用。
     */
    fun computeSpanHorizontalShifts(
        spanLefts: FloatArray,
        spanRights: FloatArray,
        leftExpansions: FloatArray,
        rightExpansions: FloatArray,
        availableLeft: Float,
        availableRight: Float,
        alignment: Int = -1,
        outShifts: FloatArray,
        outScaleFactors: FloatArray? = null,
    ) {
        val n = spanLefts.size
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

        val order = IntArray(n) { it }
        var sorted = true
        for (i in 1 until n) {
            if (spanLefts[i] < spanLefts[i - 1]) {
                sorted = false
                break
            }
        }
        if (!sorted) {
            for (i in 1 until n) {
                val key = order[i]
                val keyLeft = spanLefts[key]
                var j = i - 1
                while (j >= 0 && spanLefts[order[j]] > keyLeft) {
                    order[j + 1] = order[j]
                    j--
                }
                order[j + 1] = key
            }
        }

        val effLeftExp = FloatArray(n)
        val effRightExp = FloatArray(n)
        var totalWordWidth = 0f
        var totalExp = 0f
        for (k in 0 until n) {
            val idx = order[k]
            val w = (spanRights[idx] - spanLefts[idx]).coerceAtLeast(0f)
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

        val packShift = FloatArray(n)
        for (k in 1 until n) {
            val prevIdx = order[k - 1]
            val curIdx = order[k]
            val prevRight = spanRights[prevIdx] + effRightExp[k - 1] + packShift[k - 1]
            val curLeft = spanLefts[curIdx] - effLeftExp[k]
            if (prevRight > curLeft) {
                packShift[k] = prevRight - curLeft
            }
        }

        var groupStart = 0
        while (groupStart < n) {
            var groupEnd = groupStart
            while (groupEnd + 1 < n) {
                val r = spanRights[order[groupEnd]] + effRightExp[groupEnd] + packShift[groupEnd]
                val nl = spanLefts[order[groupEnd + 1]] - effLeftExp[groupEnd + 1] + packShift[groupEnd + 1]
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
                val origL = spanLefts[order[groupStart]]
                val origR = spanRights[order[groupEnd]]
                val packL = spanLefts[order[groupStart]] - effLeftExp[groupStart] + packShift[groupStart]
                val packR = spanRights[order[groupEnd]] + effRightExp[groupEnd] + packShift[groupEnd]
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

        for (k in 1 until n) {
            val prevRight = spanRights[order[k - 1]] + effRightExp[k - 1] + packShift[k - 1]
            val curLeft = spanLefts[order[k]] - effLeftExp[k] + packShift[k]
            if (prevRight > curLeft) {
                packShift[k] += prevRight - curLeft
            }
        }
        val lastRight = spanRights[order[n - 1]] + effRightExp[n - 1] + packShift[n - 1]
        if (lastRight > boundRight) {
            packShift[n - 1] -= lastRight - boundRight
            for (k in n - 2 downTo 0) {
                val curLeft = spanLefts[order[k + 1]] - effLeftExp[k + 1] + packShift[k + 1]
                val prevRight = spanRights[order[k]] + effRightExp[k] + packShift[k]
                if (prevRight > curLeft) {
                    packShift[k] -= prevRight - curLeft
                }
            }
        }
        val firstLeft = spanLefts[order[0]] - effLeftExp[0] + packShift[0]
        if (firstLeft < boundLeft) {
            val push = boundLeft - firstLeft
            packShift[0] += push
            for (k in 1 until n) {
                val prevRight = spanRights[order[k - 1]] + effRightExp[k - 1] + packShift[k - 1]
                val curLeft = spanLefts[order[k]] - effLeftExp[k] + packShift[k]
                if (prevRight > curLeft) {
                    packShift[k] += prevRight - curLeft
                }
            }
        }

        for (k in 0 until n) {
            outShifts[order[k]] = packShift[k]
        }
    }

    private fun ensureBridgeResolved() {
        if (bridgeLookupDone) return
        synchronized(this) {
            if (bridgeLookupDone) return
            runCatching {
                val clazz = CjkLyricsHighlightPolicy::class.java.classLoader
                    ?.loadClass(SEGMENTER_CLASS_NAME)
                    ?: Class.forName(SEGMENTER_CLASS_NAME)
                bridgeWarmUpMethod = clazz.getMethod(
                    "warmUpFromHostBridge",
                    Context::class.java,
                    String::class.java,
                )
                bridgeSegmentMethod = clazz.getMethod(
                    "segmentRangesBridge",
                    String::class.java,
                    Int::class.javaPrimitiveType,
                    BooleanArray::class.java,
                )
            }
            bridgeLookupDone = true
        }
    }

    /** 后台预热核心离线 CJK 分词资产（jieba + HMM + BudouX）；不可用时静默跳过。 */
    fun warmUpOfflineSegmenter(context: Context?, moduleApkPath: String?) {
        if (context == null) return
        ensureBridgeResolved()
        val warmUp = bridgeWarmUpMethod ?: return
        runCatching { warmUp.invoke(null, context, moduleApkPath) }
    }

    /**
     * 切分连续 CJK 片段为词区间列表：优先走核心完整离线模型，旧核心或无模型环境安全回退 BreakIterator。
     */
    fun segmentCjkRanges(
        text: String,
        language: Int,
        softBreakAfter: BooleanArray? = null,
    ): List<IntRange> {
        if (text.isEmpty()) return emptyList()
        ensureBridgeResolved()
        val bridge = bridgeSegmentMethod
        if (bridge != null) {
            val flat = runCatching {
                bridge.invoke(null, text, language, softBreakAfter) as? IntArray
            }.getOrNull()
            if (flat != null && flat.size >= 2 && flat.size % 2 == 0) {
                val ranges = ArrayList<IntRange>(flat.size / 2)
                var i = 0
                while (i + 1 < flat.size) {
                    val start = flat[i]
                    val endInclusive = flat[i + 1]
                    if (start in 0..endInclusive && endInclusive < text.length) {
                        ranges += start..endInclusive
                    }
                    i += 2
                }
                if (ranges.isNotEmpty()) return ranges
            }
        }
        return fallbackSegmentRanges(text, language, softBreakAfter)
    }

    internal fun fallbackSegmentRanges(
        text: String,
        language: Int,
        softBreakAfter: BooleanArray? = null,
    ): List<IntRange> {
        if (text.isEmpty()) return emptyList()
        val locale = when (language) {
            LANGUAGE_JAPANESE -> Locale.JAPANESE
            LANGUAGE_KOREAN -> Locale.KOREAN
            else -> Locale.SIMPLIFIED_CHINESE
        }
        val iterator = BreakIterator.getWordInstance(locale)
        iterator.setText(text)
        val raw = ArrayList<IntRange>()
        var start = iterator.first()
        var end = iterator.next()
        while (end != BreakIterator.DONE) {
            if (end > start) {
                raw += start until end
            }
            start = end
            end = iterator.next()
        }
        if (raw.isEmpty()) return listOf(0 until text.length)
        if (softBreakAfter == null) return raw
        val split = ArrayList<IntRange>(raw.size)
        for (range in raw) {
            var segStart = range.first
            for (pos in range.first until range.last) {
                if (pos < softBreakAfter.size && softBreakAfter[pos]) {
                    split += segStart..pos
                    segStart = pos + 1
                }
            }
            if (segStart <= range.last) {
                split += segStart..range.last
            }
        }
        return split
    }
}
