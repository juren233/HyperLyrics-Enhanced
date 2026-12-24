/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import com.juren233.hyperlyricsenhanced.lyric.model.LyricWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AodWordMotionTest {

    private class Geometry(
        val text: String,
        val lineOf: IntArray,
        val charLeft: FloatArray,
        val charRight: FloatArray,
        val lineLeft: FloatArray,
        val lineRight: FloatArray,
    )

    private fun geometry(
        text: String,
        lines: List<IntRange>,
        width: (Char) -> Float,
    ): Geometry {
        val lineOf = IntArray(text.length)
        val charLeft = FloatArray(text.length)
        val charRight = FloatArray(text.length)
        val lineLeft = FloatArray(lines.size)
        val lineRight = FloatArray(lines.size)
        lines.forEachIndexed { line, range ->
            var x = 0f
            lineLeft[line] = 0f
            for (index in range) {
                lineOf[index] = line
                charLeft[index] = x
                x += width(text[index])
                charRight[index] = x
            }
            lineRight[line] = x
        }
        return Geometry(text, lineOf, charLeft, charRight, lineLeft, lineRight)
    }

    private fun plan(
        text: String,
        words: List<LyricWord>,
        lines: List<IntRange>,
        width: (Char) -> Float = { 10f },
        isBackground: Boolean = false,
        lineIsRtl: BooleanArray = BooleanArray(lines.size),
        featherPx: Float = 90f,
    ): AodWordMotion.AodWordMotionPlan? {
        val geo = geometry(text, lines, width)
        return AodWordMotion.plan(
            text = text,
            words = words,
            lineOf = geo.lineOf,
            lineCount = lines.size,
            charLeft = geo.charLeft,
            charRight = geo.charRight,
            lineLeft = geo.lineLeft,
            lineRight = geo.lineRight,
            lineIsRtl = lineIsRtl,
            featherPx = featherPx,
            isBackground = isBackground,
        )
    }

    private fun words(vararg spec: Triple<Long, Long, String>): List<LyricWord> =
        spec.map { (begin, end, text) -> LyricWord(begin = begin, end = end, text = text) }

    @Test
    fun `emphasis strictly requires foreground duration at least 1000ms length at most 7 and excludes k0 and l0`() {
        assertTrue(AodWordMotion.isEmphasizedWord(isBackground = false, durationMs = 1_000f, charLength = 7, isK0 = false, isL0 = false))
        assertFalse(AodWordMotion.isEmphasizedWord(isBackground = true, durationMs = 2_000f, charLength = 4, isK0 = false, isL0 = false))
        assertFalse(AodWordMotion.isEmphasizedWord(isBackground = false, durationMs = 999f, charLength = 4, isK0 = false, isL0 = false))
        assertFalse(AodWordMotion.isEmphasizedWord(isBackground = false, durationMs = 2_000f, charLength = 8, isK0 = false, isL0 = false))
        assertFalse(AodWordMotion.isEmphasizedWord(isBackground = false, durationMs = 2_000f, charLength = 4, isK0 = true, isL0 = false))
        assertFalse(AodWordMotion.isEmphasizedWord(isBackground = false, durationMs = 2_000f, charLength = 4, isK0 = true, isL0 = true))
    }

    @Test
    fun `short english chinese and backing words do not receive glow or scale`() {
        val shortAndLong = "Hello world long"
        val fg = plan(
            shortAndLong,
            words(
                Triple(0, 600, "Hello "),
                Triple(600, 1_400, "world "),
                Triple(1_400, 3_400, "long"),
            ),
            listOf(0 until shortAndLong.length),
        )!!
        assertFalse(fg.allWords[0].emphasized)
        assertEquals(1f, fg.allWords[0].peakScale, 0.0001f)
        assertEquals(1, fg.allWords[0].clusters.size)
        assertTrue(fg.allWords[0].clusters[0].liftEnabled)
        assertFalse(fg.allWords[1].emphasized)
        assertTrue(fg.allWords[2].emphasized)
        assertEquals(1.14f, fg.allWords[2].peakScale, 0.0001f)
        assertEquals(4, fg.allWords[2].clusters.size)

        val bg = plan(
            shortAndLong,
            words(
                Triple(0, 600, "Hello "),
                Triple(600, 1_400, "world "),
                Triple(1_400, 3_400, "long"),
            ),
            listOf(0 until shortAndLong.length),
            isBackground = true,
        )!!
        assertTrue(bg.allWords.none { it.emphasized })
        assertTrue(bg.allWords.all { it.peakScale == 1f })

        val cjk = "我们的歌"
        val cjkPlan = plan(cjk, words(Triple(0, 2_000, cjk)), listOf(0 until cjk.length), width = { 40f })!!
        val cjkWord = cjkPlan.allWords.single()
        assertFalse("Chinese must not get emphasis glow/scale", cjkWord.emphasized)
        assertEquals(1f, cjkWord.peakScale, 0.0001f)
        assertEquals(4, cjkWord.clusters.size)
        assertTrue(cjkWord.clusters.all { it.liftEnabled && !it.emphasisEnabled })
        assertEquals(listOf(0f, 500f, 1_000f, 1_500f), cjkWord.clusters.map { it.liftStartMs })
    }

    @Test
    fun `arabic and devanagari l0 words skip both emphasis and lift while keeping line mask`() {
        val arabic = "\u0645\u0631\u062D\u0628\u0627"
        val result = plan(
            arabic,
            words(Triple(0, 2_000, arabic)),
            listOf(0 until arabic.length),
            lineIsRtl = booleanArrayOf(true),
        )!!
        val word = result.allWords.single()
        assertTrue(word.isL0)
        assertFalse(word.emphasized)
        assertTrue(word.clusters.none { it.liftEnabled })
        val midMask = AodWordMotion.computeLineMaskState(
            result.wordsForLine(0), 0f, 100f, 30f, isRtl = true, positionMs = 1_000.0,
        )
        assertTrue(midMask.isRtl)
        assertFalse(midMask.fullyUnsung)
        assertFalse(midMask.fullySung)
    }

    @Test
    fun `peak scale is linear between one and two seconds and capped at 1_14`() {
        assertEquals(1f, AodWordMotion.peakScale(500f), 0.0001f)
        assertEquals(1f, AodWordMotion.peakScale(1_000f), 0.0001f)
        assertEquals(1.07f, AodWordMotion.peakScale(1_500f), 0.0001f)
        assertEquals(1.14f, AodWordMotion.peakScale(2_000f), 0.0001f)
        assertEquals(1.14f, AodWordMotion.peakScale(3_500f), 0.0001f)
    }

    @Test
    fun `emphasis cancels rise at fall start and falls continuously from actual value`() {
        val text = "love"
        val result = plan(text, words(Triple(0, 2_000, text)), listOf(0 until text.length))!!
        val word = result.allWords.single()
        assertTrue(word.emphasized)
        // D=2000, N=4 -> stagger=min(0.4*2000/4, 400)=200ms, phaseDur=min(2000, 3000)=2000ms, fallOffset=2*2000/4=1000ms
        val c0 = word.clusters[0]
        assertEquals(0f, c0.riseStartMs, 0.001f)
        assertEquals(1_000f, c0.fallStartMs, 0.001f)
        assertEquals(2_000f, c0.phaseDurationMs, 0.001f)
        assertEquals(200f, word.clusters[1].riseStartMs, 0.001f)

        val justBeforeCancel = AodWordMotion.emphasisAt(c0.riseStartMs, c0.fallStartMs, c0.phaseDurationMs, 999.0)
        val atCancel = AodWordMotion.emphasisAt(c0.riseStartMs, c0.fallStartMs, c0.phaseDurationMs, 1_000.0)
        val justAfterCancel = AodWordMotion.emphasisAt(c0.riseStartMs, c0.fallStartMs, c0.phaseDurationMs, 1_001.0)
        val later = AodWordMotion.emphasisAt(c0.riseStartMs, c0.fallStartMs, c0.phaseDurationMs, 2_000.0)
        val done = AodWordMotion.emphasisAt(c0.riseStartMs, c0.fallStartMs, c0.phaseDurationMs, 3_000.0)

        assertEquals(justBeforeCancel, atCancel, 0.01f)
        assertEquals(atCancel, justAfterCancel, 0.01f)
        assertTrue(later < atCancel && later > 0f)
        assertEquals(0f, done, 0.0001f)
        assertTrue(AodWordMotion.emphasisGlowAlpha(atCancel) in 1..128)
    }

    @Test
    fun `a0 extra travel factor keeps 30dp feather intact and matches bytecode rules`() {
        assertEquals(0f, AodWordMotion.extraTravelFactor(isJ0 = true, isLastOnLine = true, charLength = 4), 0.0001f)
        assertEquals(1.0f, AodWordMotion.extraTravelFactor(isJ0 = false, isLastOnLine = true, charLength = 5), 0.0001f)
        assertEquals(0.5f, AodWordMotion.extraTravelFactor(isJ0 = false, isLastOnLine = false, charLength = 2), 0.0001f)
        assertEquals(0.25f, AodWordMotion.extraTravelFactor(isJ0 = false, isLastOnLine = false, charLength = 5), 0.0001f)
    }

    @Test
    fun `line mask carries over previous edge and applies 500ms rush tail for trailing j0 line`() {
        val text = "我们的歌"
        val result = plan(
            text,
            words(Triple(0, 1_000, "我们"), Triple(1_000, 2_000, "的歌")),
            listOf(0 until text.length),
            width = { 40f },
            featherPx = 90f,
        )!!
        val lineWords = result.wordsForLine(0)
        val before = AodWordMotion.computeLineMaskState(lineWords, 0f, 160f, 90f, isRtl = false, positionMs = -10.0)
        val endOfWords = AodWordMotion.computeLineMaskState(lineWords, 0f, 160f, 90f, isRtl = false, positionMs = 2_000.0)
        val midRush = AodWordMotion.computeLineMaskState(lineWords, 0f, 160f, 90f, isRtl = false, positionMs = 2_250.0)
        val afterRush = AodWordMotion.computeLineMaskState(lineWords, 0f, 160f, 90f, isRtl = false, positionMs = 2_500.0)

        assertTrue(before.fullyUnsung)
        assertFalse(endOfWords.fullySung)
        assertTrue(midRush.headNorm > endOfWords.headNorm)
        assertTrue(afterRush.fullySung)

        val fgColors = IntArray(4)
        val bgColors = IntArray(4)
        val pos = FloatArray(4)
        AodWordMotion.writeMaskStops(midRush, isBackground = false, fgColors, pos)
        AodWordMotion.writeMaskStops(midRush, isBackground = true, bgColors, pos)
        assertEquals(240, (fgColors[0] ushr 24) and 0xFF)
        assertEquals(46, (fgColors[3] ushr 24) and 0xFF)
        assertEquals(89, (bgColors[0] ushr 24) and 0xFF)
        assertEquals(46, (bgColors[3] ushr 24) and 0xFF)
    }

    @Test
    fun `horizontal centering compensation keeps scaled emphasized word centered without overlap`() {
        val text = "love"
        val word = plan(text, words(Triple(0, 2_000, text)), listOf(0 until text.length), width = { 20f })!!.allWords.single()
        val scales = floatArrayOf(1.14f, 1.14f, 1.0f, 1.0f)
        val dx = FloatArray(4)
        AodWordMotion.computeCenteredOffsets(word.clusters, scales, word.centerX, dx)
        assertTrue(dx[0] < 0f)
        assertTrue(dx[3] > 0f)
        val scaledRight0 = word.clusters[0].centerX + dx[0] + word.clusters[0].width * scales[0] * 0.5f
        val scaledLeft1 = word.clusters[1].centerX + dx[1] - word.clusters[1].width * scales[1] * 0.5f
        assertEquals(scaledRight0, scaledLeft1, 0.001f)
    }

    @Test
    fun `lift spring starts at zero and stays lifted after note ends`() {
        val target = -2f
        assertEquals(0f, AodWordMotion.liftAt(0f, 0.0, target), 0.0001f)
        assertTrue(AodWordMotion.liftAt(0f, 100.0, target) < 0f)
        assertTrue(AodWordMotion.liftAt(0f, 1_000.0, target) < target * 0.95f)
        assertEquals(target, AodWordMotion.liftAt(0f, 2_000.0, target), 0.0001f)
        assertEquals(target, AodWordMotion.liftAt(0f, 8_000.0, target), 0.0001f)
    }

    @Test
    fun `grapheme boundaries preserve surrogate pairs combining marks and zwj`() {
        val text = "a\uD83D\uDE00e\u0301"
        assertEquals(listOf(0, 1, 3, 5), AodWordMotion.graphemeBoundaries(text, 0, text.length)!!.toList())
        val zwj = "\uD83D\uDC69\u200D\uD83D\uDCBB"
        assertEquals(listOf(0, zwj.length), AodWordMotion.graphemeBoundaries(zwj, 0, zwj.length)!!.toList())
    }

    @Test
    fun `word spanning line break and mismatched text fall back to null`() {
        assertNull(plan("Hello\nworld", words(Triple(0, 1_000, "Helloworld")), listOf(0..5, 6 until 11)))
        assertNull(plan("Hello world", words(Triple(0, 1_000, "Hello "), Triple(1_000, 2_000, "earth")), listOf(0 until 11)))
        assertNull(plan("Hello", words(Triple(100, 100, "Hello")), listOf(0 until 5)))
        assertNull(plan("Hello", emptyList(), listOf(0 until 5)))
    }

    @Test
    fun `settle factor eases smoothly from one down to zero`() {
        assertEquals(1f, AodWordMotion.settleFactor(0f, 320f), 0.0001f)
        assertEquals(0f, AodWordMotion.settleFactor(320f, 320f), 0.0001f)
        assertEquals(0f, AodWordMotion.settleFactor(500f, 320f), 0.0001f)
        val mid = AodWordMotion.settleFactor(160f, 320f)
        assertTrue(mid > 0f && mid < 1f)
        assertTrue(AodWordMotion.settleFactor(80f, 320f) > mid)
        assertTrue(mid > AodWordMotion.settleFactor(240f, 320f))
    }

    @Test
    fun `plan is deterministic and does not mutate source words`() {
        val text = "Hello long"
        val source = words(Triple(0, 600, "Hello "), Triple(600, 2_600, "long"))
        val before = source.map { it.begin to it.end }
        val first = plan(text, source, listOf(0 until text.length))!!
        val second = plan(text, source, listOf(0 until text.length))!!
        assertEquals(first.allWords.size, second.allWords.size)
        assertEquals(first.firstStartMs, second.firstStartMs, 0.0001f)
        assertEquals(first.motionEndMs, second.motionEndMs, 0.0001f)
        assertEquals(before, source.map { it.begin to it.end })
        assertNotNull(first.allWords.firstOrNull())
    }

    @Test
    fun `composite alpha color matches original drawLineSweep SRC_OVER for foreground and backing`() {
        val fgBright = 0xFFFFFFFF.toInt()
        val fgDim = AodWordSyncTextView.withDimAlpha(fgBright)
        assertEquals(102, (AodWordMotion.compositeAlphaColor(fgBright, fgDim, 0.0) ushr 24) and 0xFF)
        assertEquals(179, (AodWordMotion.compositeAlphaColor(fgBright, fgDim, 0.5) ushr 24) and 0xFF)
        assertEquals(255, (AodWordMotion.compositeAlphaColor(fgBright, fgDim, 1.0) ushr 24) and 0xFF)

        val bgBright = StandbyAodPolicy.BACKING_TEXT_COLOR_ARGB // 0xBFFFFFFF (191)
        val bgDim = AodWordSyncTextView.withDimAlpha(bgBright) // 76
        assertEquals(76, (AodWordMotion.compositeAlphaColor(bgBright, bgDim, 0.0) ushr 24) and 0xFF)
        assertEquals(210, (AodWordMotion.compositeAlphaColor(bgBright, bgDim, 1.0) ushr 24) and 0xFF)
    }

    @Test
    fun `writeProfileMaskStops orders LTR and RTL positions monotonically ascending`() {
        val fgBright = 0xFFFFFFFF.toInt()
        val fgDim = AodWordSyncTextView.withDimAlpha(fgBright)
        // LTR: 0..2 mapped to x=[0..20, 20..40]
        val profile = doubleArrayOf(0.0, 1.0, 1.0, 0.5, 2.0, 0.0)
        val ltrLeft = floatArrayOf(0f, 20f)
        val ltrRight = floatArrayOf(20f, 40f)
        val outColors = IntArray(3)
        val outPos = FloatArray(3)
        val nLtr = AodWordMotion.writeProfileMaskStops(
            profile, profile.size, 0, 2, 2,
            ltrLeft, ltrRight, 0f, 40f, isRtl = false,
            fgBright, fgDim, outColors, outPos,
        )
        assertEquals(3, nLtr)
        assertEquals(0f, outPos[0], 0.001f)
        assertEquals(0.5f, outPos[1], 0.001f)
        assertEquals(1f, outPos[2], 0.001f)
        assertEquals(255, (outColors[0] ushr 24) and 0xFF)
        assertEquals(102, (outColors[2] ushr 24) and 0xFF)

        // RTL: char 0 sits at [20..40], char 1 sits at [0..20] -> reversed to ascending [0, 0.5, 1]
        val rtlLeft = floatArrayOf(20f, 0f)
        val rtlRight = floatArrayOf(40f, 20f)
        val nRtl = AodWordMotion.writeProfileMaskStops(
            profile, profile.size, 0, 2, 2,
            rtlLeft, rtlRight, 0f, 40f, isRtl = true,
            fgBright, fgDim, outColors, outPos,
        )
        assertEquals(3, nRtl)
        assertEquals(0f, outPos[0], 0.001f)
        assertEquals(0.5f, outPos[1], 0.001f)
        assertEquals(1f, outPos[2], 0.001f)
        assertEquals(102, (outColors[0] ushr 24) and 0xFF)
        assertEquals(255, (outColors[2] ushr 24) and 0xFF)
    }

    @Test
    fun `isHanCluster strictly matches Han ideographs only`() {
        assertTrue(AodWordMotion.isHanCluster("爱", 0, 1))
        assertTrue(AodWordMotion.isHanCluster("\uD842\uDFB7", 0, 2)) // CJK Ext B surrogate pair '𠮷'
        assertFalse(AodWordMotion.isHanCluster("あ", 0, 1)) // Hiragana
        assertFalse(AodWordMotion.isHanCluster("ア", 0, 1)) // Katakana
        assertFalse(AodWordMotion.isHanCluster("。", 0, 1)) // CJK punctuation
        assertFalse(AodWordMotion.isHanCluster("—", 0, 1))
        assertFalse(AodWordMotion.isHanCluster("한", 0, 1)) // Hangul
        assertFalse(AodWordMotion.isHanCluster("ก", 0, 1)) // Thai
        assertFalse(AodWordMotion.isHanCluster("a", 0, 1)) // Latin
        assertFalse(AodWordMotion.isHanCluster("\u0645", 0, 1)) // Arabic
        assertFalse(AodWordMotion.isHanCluster("爱。", 0, 2)) // mixed
    }

    @Test
    fun `han long note glow triggers at 1000ms per cluster without scaling or leaking to unsung or non-han`() {
        // 单字边界：999ms 无光，1000ms 有光，均不缩放且不走英文 emphasized 路径。
        val shortHan = plan("爱", words(Triple(0, 999, "爱")), listOf(0 until 1), width = { 40f })!!.allWords.single()
        assertFalse(shortHan.emphasized)
        assertFalse(shortHan.clusters[0].glowEnabled)
        assertEquals(1f, shortHan.peakScale, 0.0001f)

        val longHan = plan("爱", words(Triple(0, 1_000, "爱")), listOf(0 until 1), width = { 40f })!!.allWords.single()
        assertFalse(longHan.emphasized)
        assertFalse(longHan.clusters[0].emphasisEnabled)
        assertTrue(longHan.clusters[0].glowEnabled)
        assertTrue(longHan.clusters[0].isHanGlow)
        assertEquals(1f, longHan.peakScale, 0.0001f)
        // 柔光包络：起唱前 0，持续期 1.0，结束后 600ms 内从左向右柔和退光至 0。
        val hc = longHan.clusters[0]
        assertEquals(0f, AodWordMotion.glowIntensityAt(hc, 0.0), 0.0001f)
        assertTrue(AodWordMotion.glowIntensityAt(hc, 100.0) in 0.01f..0.99f)
        assertEquals(1f, AodWordMotion.glowIntensityAt(hc, 500.0), 0.0001f)
        assertEquals(1f, AodWordMotion.glowIntensityAt(hc, 1_000.0), 0.0001f)
        val fading = AodWordMotion.glowIntensityAt(hc, 1_210.0)
        assertTrue("Expected smooth decay mid-fade, got $fading", fading in 0.1f..0.9f)
        assertEquals(0f, AodWordMotion.glowIntensityAt(hc, 1_600.0), 0.0001f)

        // 空间退光方向：LTR 左侧先退右侧后退，RTL 镜像右侧先退左侧后退；单字内部连续。
        val midTrailLeft = AodWordMotion.highlightSpatialFactor(0f, 1_000f, normX = 0f, positionMs = 1_300.0, isRtl = false)
        val midTrailCenter = AodWordMotion.highlightSpatialFactor(0f, 1_000f, normX = 0.5f, positionMs = 1_300.0, isRtl = false)
        val midTrailRight = AodWordMotion.highlightSpatialFactor(0f, 1_000f, normX = 1f, positionMs = 1_300.0, isRtl = false)
        assertTrue("LTR trail must fade left before center before right: $midTrailLeft / $midTrailCenter / $midTrailRight",
            midTrailLeft < midTrailCenter && midTrailCenter < midTrailRight)
        val rtlLeft = AodWordMotion.highlightSpatialFactor(0f, 1_000f, normX = 0f, positionMs = 1_300.0, isRtl = true)
        val rtlRight = AodWordMotion.highlightSpatialFactor(0f, 1_000f, normX = 1f, positionMs = 1_300.0, isRtl = true)
        assertEquals(midTrailRight, rtlLeft, 0.0001f)
        assertEquals(midTrailLeft, rtlRight, 0.0001f)

        // 英文长词：词末仍保持满光（不再被原缩放脉冲提前归零），缩放轨迹与光晕解耦。
        val enLongPlan = plan("falling", words(Triple(0, 1_500, "falling")), listOf(0 until 7), width = { 16f })!!
        val enWord = enLongPlan.allWords.single()
        assertTrue(enWord.emphasized)
        assertEquals(1, enWord.glowRuns.size)
        val enRun = enWord.glowRuns[0]
        assertEquals(1f, AodWordMotion.highlightSpatialFactor(enRun.beginMs, enRun.endMs, 0f, 1_500.0), 0.0001f)
        assertEquals(1f, AodWordMotion.highlightSpatialFactor(enRun.beginMs, enRun.endMs, 1f, 1_500.0), 0.0001f)
        val enTrailL = AodWordMotion.highlightSpatialFactor(enRun.beginMs, enRun.endMs, 0f, 1_800.0)
        val enTrailR = AodWordMotion.highlightSpatialFactor(enRun.beginMs, enRun.endMs, 1f, 1_800.0)
        assertTrue("English trailing fade must sweep L->R: $enTrailL < $enTrailR", enTrailL < enTrailR)
        assertEquals(0f, AodWordMotion.highlightSpatialFactor(enRun.beginMs, enRun.endMs, 1f, 2_100.0), 0.0001f)
        assertTrue("motionEndMs must cover 600ms trail", enLongPlan.motionEndMs >= 1_500f + AodWordMotion.HIGHLIGHT_TRAIL_FADE_MS)
        // 原缩放脉冲在词末已衰减（证明已与光晕强度解耦且未改缩放曲线）。
        val c0 = enWord.clusters[0]
        val scaleEmphasisAtEnd = AodWordMotion.emphasisAt(c0.riseStartMs, c0.fallStartMs, c0.phaseDurationMs, 1_500.0)
        assertTrue("Scale emphasis still follows original pulse (<0.5 at word end), got $scaleEmphasisAtEnd", scaleEmphasisAtEnd < 0.5f)

        // 多汉字单一时间段：保守均分，禁止总时长误点亮每个短字。
        val multiShort = plan("我们的歌", words(Triple(0, 2_000, "我们的歌")), listOf(0 until 4), width = { 40f })!!.allWords.single()
        assertTrue("4 chars in 2000ms (500ms each) must NOT glow", multiShort.clusters.none { it.glowEnabled })

        val multiLongPlan = plan("我们的歌", words(Triple(0, 4_000, "我们的歌")), listOf(0 until 4), width = { 40f })!!
        val multiLong = multiLongPlan.allWords.single()
        assertTrue(multiLong.clusters.all { it.glowEnabled && !it.emphasisEnabled })
        assertEquals(1f, multiLong.peakScale, 0.0001f)
        // t=500ms 只点亮第 0 字，未唱的第 1/2/3 字严格为 0。
        assertEquals(1f, AodWordMotion.glowIntensityAt(multiLong.clusters[0], 500.0), 0.0001f)
        assertEquals(0f, AodWordMotion.glowIntensityAt(multiLong.clusters[1], 500.0), 0.0001f)
        assertEquals(0f, AodWordMotion.glowIntensityAt(multiLong.clusters[2], 500.0), 0.0001f)
        assertEquals(0f, AodWordMotion.glowIntensityAt(multiLong.clusters[3], 500.0), 0.0001f)
        assertTrue(multiLongPlan.motionEndMs >= 4_000f + AodWordMotion.HAN_GLOW_FALL_MS)

        // 混合汉字 + 假名 + 标点：仅汉字发光，假名与标点不发光。
        val mixed = plan("爱かな。", words(Triple(0, 4_000, "爱かな。")), listOf(0 until 4), width = { 40f })!!.allWords.single()
        assertEquals(listOf(true, false, false, false), mixed.clusters.map { it.glowEnabled })

        // 伴唱汉字不发光。
        val backingHan = plan("爱", words(Triple(0, 2_000, "爱")), listOf(0 until 1), width = { 40f }, isBackground = true)!!.allWords.single()
        assertFalse(backingHan.clusters[0].glowEnabled)
        assertEquals(1f, backingHan.peakScale, 0.0001f)

        // 假名单独长音不发光。
        val kanaLong = plan("あ", words(Triple(0, 2_000, "あ")), listOf(0 until 1), width = { 40f })!!.allWords.single()
        assertFalse(kanaLong.clusters[0].glowEnabled)
    }

    @Test
    fun `resolveGlowRunFadeWindow shifts 600ms trail before leaveMs and compresses ultra-short windows cleanly`() {
        // 间隔 >= 600ms+16ms 或未知 leaveMs：保持 end..end+600。
        assertEquals(1_500f to 2_100f, AodWordMotion.resolveGlowRunFadeWindow(0f, 1_500f, leaveMs = null))
        assertEquals(1_500f to 2_100f, AodWordMotion.resolveGlowRunFadeWindow(0f, 1_500f, leaveMs = 2_200f))

        // 紧接切句（leave=1500ms）与短间隔（1600/1800ms）：完整 600ms 退光窗口整体前移至 leave-16ms。
        val (s0, e0) = AodWordMotion.resolveGlowRunFadeWindow(0f, 1_500f, leaveMs = 1_500f)
        assertEquals(884f, s0, 0.01f)
        assertEquals(1_484f, e0, 0.01f)
        val (s100, e100) = AodWordMotion.resolveGlowRunFadeWindow(0f, 1_500f, leaveMs = 1_600f)
        assertEquals(984f, s100, 0.01f)
        assertEquals(1_584f, e100, 0.01f)
        val (s300, e300) = AodWordMotion.resolveGlowRunFadeWindow(0f, 1_500f, leaveMs = 1_800f)
        assertEquals(1_184f, s300, 0.01f)
        assertEquals(1_784f, e300, 0.01f)

        // 提前截断极短窗口（leave=500ms, dur=1500ms）：保留入光且在 leave-16ms 前完成。
        val (ss, es) = AodWordMotion.resolveGlowRunFadeWindow(0f, 1_500f, leaveMs = 500f)
        assertTrue("fadeStart must stay strictly after beginMs for entry rise: $ss", ss > 0f && ss < es)
        assertEquals(484f, es, 0.01f)
        assertEquals(0f, AodWordMotion.highlightSpatialFactor(0f, 1_500f, 1f, 484.0, false, ss, es), 0.0001f)
        assertEquals(0f, AodWordMotion.highlightSpatialFactor(0f, 1_500f, 0f, 0.0, false, ss, es), 0.0001f)
    }
}
