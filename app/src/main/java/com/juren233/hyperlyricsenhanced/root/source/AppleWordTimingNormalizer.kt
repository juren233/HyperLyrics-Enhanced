/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.source

import com.juren233.hyperlyricsenhanced.common.lyric.SecondaryLyricTextUnits
import com.juren233.hyperlyricsenhanced.lyric.model.LyricWord

/**
 * Normalizes and synthesizes Apple Music-compatible word timings for non-TTML third-party
 * lyrics sources so Apple Music's native Lyric View (`itunes:timing="Word"`) renders smooth
 * word-by-word sweep/lift/bounce animations and instrumental break dots just like native lyrics.
 */
internal object AppleWordTimingNormalizer {
    private const val MIN_WORD_SWEEP_MS = 80L
    private const val INTERLUDE_MIN_GAP_MS = 7_000L
    private const val MIN_ESTIMATED_LINE_MS = 3_500L
    private const val MAX_ESTIMATED_LINE_MS = 8_000L
    private const val BREATHING_MARGIN_MS = 1_500L
    private const val CJK_UNIT_MS = 550L
    private const val LATIN_WORD_BASE_MS = 450L
    private const val LATIN_CHAR_MS = 60L

    /**
     * For plain line-timed LRC without an explicit end marker, caps overly long gaps so
     * synthesized word timings sweep at a natural singing pace and long instrumental breaks
     * (>= 7s after estimated singing duration) still trigger Apple Music's countdown dots.
     */
    fun capPlainLineEndIfLongBreak(
        text: String,
        begin: Long,
        candidateEnd: Long,
    ): Long {
        if (candidateEnd <= begin || text.isBlank()) return candidateEnd
        val estimatedMs = estimatePlainLineDurationMs(text)
        return if (candidateEnd - begin >= estimatedMs + INTERLUDE_MIN_GAP_MS) {
            begin + estimatedMs
        } else {
            candidateEnd
        }
    }

    internal fun estimatePlainLineDurationMs(text: String): Long {
        val units = foldedUnitRanges(text)
        if (units.isEmpty()) return MIN_ESTIMATED_LINE_MS
        var estimated = BREATHING_MARGIN_MS
        for (range in units) {
            val segment = text.substring(range.first, range.last + 1)
            val latinChars = segment.count { it.code < 128 && it.isLetterOrDigit() }
            estimated += if (latinChars > 0) {
                LATIN_WORD_BASE_MS + latinChars * LATIN_CHAR_MS
            } else {
                CJK_UNIT_MS
            }
        }
        return estimated.coerceIn(MIN_ESTIMATED_LINE_MS, MAX_ESTIMATED_LINE_MS)
    }

    /**
     * Produces clean, monotonic, non-blank [LyricWord]s bounded inside [lineBegin]..[lineEnd]:
     * - Folds whitespace-only tokens into adjacent words so TTML normalization never drops spaces.
     * - Clamps timings into [lineBegin, lineEnd] and stretches zero/instant-duration glitches so
     *   every span has positive duration (`begin < end`) for smooth Apple Music word animations.
     * - When fewer than 2 non-blank words exist (plain LRC or single-token fallback), synthesizes
     *   proportional word/grapheme timings across `[lineBegin, lineEnd]` so Apple Music enables
     *   `itunes:timing="Word"`.
     */
    fun normalizeForAppleMusic(
        rawWords: List<LyricWord>,
        lineText: String,
        lineBegin: Long,
        lineEnd: Long,
    ): List<LyricWord> {
        val effectiveEnd = maxOf(lineBegin, lineEnd)
        val folded = foldBlankWords(rawWords)
        if (folded.size < 2) {
            val synthesized = synthesizeWordTimings(lineText, lineBegin, effectiveEnd)
            if (synthesized.size >= 2) return synthesized
            if (folded.isEmpty()) return synthesized
        }
        return clampAndSmoothWords(folded, lineBegin, effectiveEnd)
    }

    /**
     * Synthesizes proportional per-word (Latin) / per-grapheme (CJK) timings across
     * `[begin, end]` with whitespace folded into adjacent non-blank units.
     */
    fun synthesizeWordTimings(
        text: String,
        begin: Long,
        end: Long,
    ): List<LyricWord> {
        if (text.isBlank() || end <= begin) return emptyList()
        val ranges = foldedUnitRanges(text)
        if (ranges.isEmpty()) return emptyList()
        if (ranges.size == 1) {
            val unitText = text.substring(ranges[0].first, ranges[0].last + 1)
            return listOf(LyricWord(begin = begin, end = end, duration = end - begin, text = unitText))
        }

        val unitTexts = ranges.map { text.substring(it.first, it.last + 1) }
        val weights = unitTexts.map(::visibleCharWeight)
        val totalWeight = weights.sum().coerceAtLeast(1)
        val totalDuration = end - begin

        val result = ArrayList<LyricWord>(unitTexts.size)
        var cumulativeWeight = 0
        var previousEnd = begin
        for (index in unitTexts.indices) {
            val isLast = index == unitTexts.lastIndex
            val rawStart = begin + totalDuration * cumulativeWeight / totalWeight
            cumulativeWeight += weights[index]
            val rawEnd = if (isLast) end else begin + totalDuration * cumulativeWeight / totalWeight

            val unitBegin = if (index == 0) begin else maxOf(previousEnd, rawStart).coerceAtMost(end)
            val minEnd = if (unitBegin < end) unitBegin + 1L else end
            val remainingUnits = unitTexts.lastIndex - index
            val maxAllowedEnd = (end - remainingUnits.toLong()).coerceAtLeast(minEnd)
            val unitEnd = if (isLast) {
                end
            } else {
                rawEnd.coerceIn(minEnd, maxAllowedEnd)
            }
            result += LyricWord(
                begin = unitBegin,
                end = unitEnd,
                duration = (unitEnd - unitBegin).coerceAtLeast(0L),
                text = unitTexts[index],
            )
            previousEnd = unitEnd
        }
        return result
    }

    private fun foldBlankWords(rawWords: List<LyricWord>): List<LyricWord> {
        val result = ArrayList<LyricWord>(rawWords.size)
        var leadingWhitespace = StringBuilder()
        var leadingBegin: Long? = null

        for (word in rawWords) {
            val text = word.text ?: continue
            if (text.isEmpty()) continue
            if (text.isBlank()) {
                val previous = result.lastOrNull()
                if (previous != null) {
                    val mergedEnd = maxOf(previous.end, word.end)
                    result[result.lastIndex] = previous.copy(
                        end = mergedEnd,
                        duration = (mergedEnd - previous.begin).coerceAtLeast(0L),
                        text = previous.text.orEmpty() + text,
                    )
                } else {
                    leadingWhitespace.append(text)
                    leadingBegin = leadingBegin?.let { minOf(it, word.begin) } ?: word.begin
                }
                continue
            }

            if (leadingWhitespace.isNotEmpty()) {
                val mergedBegin = leadingBegin?.let { minOf(it, word.begin) } ?: word.begin
                result += LyricWord(
                    begin = mergedBegin,
                    end = word.end,
                    duration = (word.end - mergedBegin).coerceAtLeast(0L),
                    text = leadingWhitespace.toString() + text,
                    metadata = word.metadata,
                )
                leadingWhitespace = StringBuilder()
                leadingBegin = null
            } else {
                result += LyricWord(
                    begin = word.begin,
                    end = word.end,
                    duration = (word.end - word.begin).coerceAtLeast(0L),
                    text = text,
                    metadata = word.metadata,
                )
            }
        }
        return result
    }

    private fun clampAndSmoothWords(
        words: List<LyricWord>,
        lineBegin: Long,
        lineEnd: Long,
    ): List<LyricWord> {
        if (words.isEmpty()) return emptyList()
        val result = ArrayList<LyricWord>(words.size)
        for (index in words.indices) {
            val current = words[index]
            val previousBegin = result.lastOrNull()?.begin ?: lineBegin
            val clampedBegin = current.begin.coerceIn(previousBegin, lineEnd)
            val nextBegin = words.getOrNull(index + 1)
                ?.begin
                ?.coerceIn(clampedBegin, lineEnd)
                ?: lineEnd

            var clampedEnd = current.end.coerceIn(clampedBegin, lineEnd)
            if (clampedEnd <= clampedBegin) {
                clampedEnd = when {
                    nextBegin > clampedBegin -> minOf(nextBegin, clampedBegin + MIN_WORD_SWEEP_MS)
                    clampedBegin < lineEnd -> clampedBegin + 1L
                    else -> lineEnd
                }
            } else if (clampedEnd - clampedBegin < MIN_WORD_SWEEP_MS && nextBegin > clampedEnd) {
                clampedEnd = minOf(nextBegin, clampedBegin + MIN_WORD_SWEEP_MS)
            }

            result += LyricWord(
                begin = clampedBegin,
                end = clampedEnd,
                duration = (clampedEnd - clampedBegin).coerceAtLeast(0L),
                text = current.text,
                metadata = current.metadata,
            )
        }
        return result
    }

    /**
     * Splits [text] with [SecondaryLyricTextUnits.ranges] and folds any standalone whitespace-only
     * units into an adjacent non-blank unit so every resulting unit is non-blank.
     */
    private fun foldedUnitRanges(text: String): List<IntRange> {
        val raw = SecondaryLyricTextUnits.ranges(text)
        if (raw.isEmpty()) return emptyList()
        val merged = ArrayList<IntRange>(raw.size)
        var pendingLeadingStart: Int? = null

        for (range in raw) {
            val segment = text.substring(range.first, range.last + 1)
            if (segment.isBlank()) {
                if (merged.isNotEmpty()) {
                    val last = merged[merged.lastIndex]
                    merged[merged.lastIndex] = last.first..range.last
                } else if (pendingLeadingStart == null) {
                    pendingLeadingStart = range.first
                }
            } else {
                val start = pendingLeadingStart ?: range.first
                pendingLeadingStart = null
                merged += start..range.last
            }
        }
        return merged
    }

    private fun visibleCharWeight(text: String): Int {
        var count = 0
        var offset = 0
        while (offset < text.length) {
            val codePoint = text.codePointAt(offset)
            if (!Character.isWhitespace(codePoint) && !Character.isSpaceChar(codePoint)) {
                count++
            }
            offset += Character.charCount(codePoint)
        }
        return count.coerceAtLeast(1)
    }
}
