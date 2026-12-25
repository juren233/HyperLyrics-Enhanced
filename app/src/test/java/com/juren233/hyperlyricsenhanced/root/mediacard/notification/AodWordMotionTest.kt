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
        assertEquals(3, cjkPlan.allWords.size)
        assertEquals(listOf("我们", "的", "歌"), cjkPlan.allWords.map { cjk.substring(it.charStart, it.charEnd) })
        assertTrue("Short segmented Chinese words must not get emphasis glow/scale", cjkPlan.allWords.none { it.emphasized })
        assertTrue(cjkPlan.allWords.all { it.peakScale == 1f })
        val cjkClusters = cjkPlan.allWords.flatMap { it.clusters.toList() }
        assertEquals(4, cjkClusters.size)
        assertTrue(cjkClusters.all { it.liftEnabled && !it.emphasisEnabled })
        assertEquals(listOf(0f, 500f, 1_000f, 1_500f), cjkClusters.map { it.liftStartMs })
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
        // 单字边界：999ms 无光无缩放，1000ms 命中方案 A（整词柔光 + 1.04x 起步缩放）。
        val shortHan = plan("爱", words(Triple(0, 999, "爱")), listOf(0 until 1), width = { 40f })!!.allWords.single()
        assertFalse(shortHan.emphasized)
        assertFalse(shortHan.clusters[0].glowEnabled)
        assertEquals(1f, shortHan.peakScale, 0.0001f)

        val longHan = plan("爱", words(Triple(0, 1_000, "爱")), listOf(0 until 1), width = { 40f })!!.allWords.single()
        assertTrue(longHan.emphasized)
        assertTrue(longHan.isHanWordEmphasis)
        assertTrue(longHan.clusters[0].emphasisEnabled)
        assertTrue(longHan.clusters[0].glowEnabled)
        assertEquals(1.04f, longHan.peakScale, 0.0001f)
        // 柔光包络：起唱前 0，持续期 1.0，结束后 600ms 内从左向右柔和渐变熄灭至 0。
        val hc = longHan.clusters[0]
        assertEquals(0f, AodWordMotion.glowIntensityAt(hc, 0.0), 0.0001f)
        assertTrue(AodWordMotion.glowIntensityAt(hc, 100.0) in 0.01f..0.99f)
        assertEquals(1f, AodWordMotion.glowIntensityAt(hc, 500.0), 0.0001f)
        assertEquals(1f, AodWordMotion.glowIntensityAt(hc, 1_000.0), 0.0001f)
        val fading = AodWordMotion.glowIntensityAt(hc, 1_300.0)
        assertTrue("Expected smooth decay mid-fade, got $fading", fading in 0.1f..0.9f)
        assertEquals(0f, AodWordMotion.glowIntensityAt(hc, 1_600.0), 0.0001f)
        // 缩放防偷跑：起唱前严格 0，唱中 600ms 柔顺抬升，词尾 600ms 平滑回落至 0。
        assertEquals(0f, AodWordMotion.emphasisAt(hc.riseStartMs, hc.fallStartMs, hc.phaseDurationMs, 0.0), 0.0001f)
        assertTrue(AodWordMotion.emphasisAt(hc.riseStartMs, hc.fallStartMs, hc.phaseDurationMs, 600.0) > 0.99f)
        assertEquals(0f, AodWordMotion.emphasisAt(hc.riseStartMs, hc.fallStartMs, hc.phaseDurationMs, 1_600.0), 0.0001f)

        // 空间退光方向：LTR 左侧先退右侧后退，RTL 镜像右侧先退左侧后退；单字内部柔和连续渐变。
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

        // 多汉字单一时间段："我们的歌"切分为["我们","的","歌"]，2000ms均分后均未达方案 A 门槛。
        val multiShortPlan = plan("我们的歌", words(Triple(0, 2_000, "我们的歌")), listOf(0 until 4), width = { 40f })!!
        assertEquals(3, multiShortPlan.allWords.size)
        assertTrue("Segmented '我们'(1000ms)/'的'(500ms)/'歌'(500ms) must NOT glow or scale",
            multiShortPlan.allWords.all { !it.emphasized && it.clusters.none { c -> c.glowEnabled } })

        // 4000ms 均分："我们"(2000ms, k=2 -> 1.14x)、"的"(1000ms, k=1 -> 1.04x)、"歌"(1000ms, k=1 -> 1.04x)。
        val multiLongPlan = plan("我们的歌", words(Triple(0, 4_000, "我们的歌")), listOf(0 until 4), width = { 40f })!!
        assertEquals(3, multiLongPlan.allWords.size)
        val women = multiLongPlan.allWords[0]
        assertTrue(women.emphasized && women.isHanWordEmphasis)
        assertEquals(1.14f, women.peakScale, 0.0001f)
        assertEquals(2, women.clusters.size)
        // t=500ms："我们" 第 0 字起唱放大发光，未唱的第 1 字严格不放大（riseStart=1000ms）。
        assertTrue(AodWordMotion.emphasisAt(women.clusters[0].riseStartMs, women.clusters[0].fallStartMs, women.clusters[0].phaseDurationMs, 500.0) > 0f)
        assertEquals(0f, AodWordMotion.emphasisAt(women.clusters[1].riseStartMs, women.clusters[1].fallStartMs, women.clusters[1].phaseDurationMs, 500.0), 0.0001f)
        assertEquals(0f, AodWordMotion.emphasisAt(women.clusters[1].riseStartMs, women.clusters[1].fallStartMs, women.clusters[1].phaseDurationMs, 1_000.0), 0.0001f)
        assertTrue(multiLongPlan.motionEndMs >= 4_000f + AodWordMotion.HAN_GLOW_FALL_MS)

        // 混合汉字 + 假名 + 标点：按行判定为日文，标点独立为非发光非缩放普通原子。
        val mixedPlan = plan("爱かな。", words(Triple(0, 4_000, "爱かな。")), listOf(0 until 4), width = { 40f })!!
        val mixedPunct = mixedPlan.allWords.last()
        assertEquals("。", "爱かな。".substring(mixedPunct.charStart, mixedPunct.charEnd))
        assertFalse(mixedPunct.emphasized)
        assertEquals(1f, mixedPunct.peakScale, 0.0001f)
        assertFalse(mixedPunct.clusters[0].glowEnabled)
        assertTrue(mixedPlan.allWords.dropLast(1).all { it.emphasized && it.peakScale > 1f })

        // 伴唱汉字不发光也不缩放。
        val backingHan = plan("爱", words(Triple(0, 2_000, "爱")), listOf(0 until 1), width = { 40f }, isBackground = true)!!.allWords.single()
        assertFalse(backingHan.clusters[0].glowEnabled)
        assertEquals(1f, backingHan.peakScale, 0.0001f)

        // 假名单独长音：统一 CJK 规则下 <1000ms 不发光，>=1000ms 整词发光与缩放。
        val kanaShort = plan("あ", words(Triple(0, 999, "あ")), listOf(0 until 1), width = { 40f })!!.allWords.single()
        assertFalse(kanaShort.clusters[0].glowEnabled)
        assertEquals(1f, kanaShort.peakScale, 0.0001f)
        val kanaLong = plan("あ", words(Triple(0, 2_000, "あ")), listOf(0 until 1), width = { 40f })!!.allWords.single()
        assertTrue(kanaLong.emphasized && kanaLong.clusters[0].glowEnabled)
        assertEquals(1.14f, kanaLong.peakScale, 0.0001f)
    }

    @Test
    fun `chinese scheme A thresholds and han peak scale match specification`() {
        // k == 1
        assertFalse(AodWordMotion.isHanWordSchemeAEmphasized(false, false, 1, 999f, 999f))
        assertTrue(AodWordMotion.isHanWordSchemeAEmphasized(false, false, 1, 1_000f, 1_000f))
        // k == 2
        assertFalse(AodWordMotion.isHanWordSchemeAEmphasized(false, false, 2, 1_000f, 500f))
        assertFalse(AodWordMotion.isHanWordSchemeAEmphasized(false, false, 2, 1_000f, 799f))
        assertTrue(AodWordMotion.isHanWordSchemeAEmphasized(false, false, 2, 1_000f, 800f))
        assertTrue(AodWordMotion.isHanWordSchemeAEmphasized(false, false, 2, 1_100f, 550f))
        assertFalse(AodWordMotion.isHanWordSchemeAEmphasized(false, false, 2, 1_099f, 550f))
        // k == 3 / 4
        assertFalse(AodWordMotion.isHanWordSchemeAEmphasized(false, false, 3, 1_499f, 500f))
        assertTrue(AodWordMotion.isHanWordSchemeAEmphasized(false, false, 3, 1_500f, 500f))
        assertTrue(AodWordMotion.isHanWordSchemeAEmphasized(false, false, 4, 1_000f, 800f))
        assertFalse(AodWordMotion.isHanWordSchemeAEmphasized(false, false, 4, 1_000f, 799f))
        assertFalse(AodWordMotion.isHanWordSchemeAEmphasized(false, false, 4, 1_499f, 400f))
        assertTrue(AodWordMotion.isHanWordSchemeAEmphasized(false, false, 4, 1_500f, 400f))
        // 伴唱 / l0 / k > 5 (中文)
        assertFalse(AodWordMotion.isHanWordSchemeAEmphasized(true, false, 4, 3_000f, 1_000f))
        assertFalse(AodWordMotion.isHanWordSchemeAEmphasized(false, true, 4, 3_000f, 1_000f))
        assertTrue(AodWordMotion.isHanWordSchemeAEmphasized(false, false, 5, 1_500f, 300f))
        assertFalse(AodWordMotion.isHanWordSchemeAEmphasized(false, false, 5, 1_499f, 300f))
        assertFalse(AodWordMotion.isHanWordSchemeAEmphasized(false, false, 6, 3_000f, 1_000f))

        // 日文 (1..7) 与韩文 (1..7) 门槛验证
        val ja = com.juren233.hyperlyricsenhanced.common.lyric.CjkLyricWordSegmenter.CjkLanguage.JAPANESE
        val ko = com.juren233.hyperlyricsenhanced.common.lyric.CjkLyricWordSegmenter.CjkLanguage.KOREAN
        assertTrue(AodWordMotion.isCjkWordEmphasized(false, false, ja, 4, 1_400f, 350f))
        assertFalse(AodWordMotion.isCjkWordEmphasized(false, false, ja, 4, 1_399f, 350f))
        assertTrue(AodWordMotion.isCjkWordEmphasized(false, false, ja, 7, 1_400f, 200f))
        assertFalse(AodWordMotion.isCjkWordEmphasized(false, false, ja, 8, 3_000f, 1_000f))
        assertTrue(AodWordMotion.isCjkWordEmphasized(false, false, ko, 4, 1_350f, 340f))
        assertFalse(AodWordMotion.isCjkWordEmphasized(false, false, ko, 4, 1_349f, 340f))
        assertTrue(AodWordMotion.isCjkWordEmphasized(false, false, ko, 7, 1_350f, 200f))
        assertFalse(AodWordMotion.isCjkWordEmphasized(false, false, ko, 8, 3_000f, 1_000f))

        // hanWordPeakScale 单调且严格封顶 1.14f
        assertEquals(1f, AodWordMotion.hanWordPeakScale(999f), 0.0001f)
        assertEquals(1.04f, AodWordMotion.hanWordPeakScale(1_000f), 0.0001f)
        assertEquals(1.04f, AodWordMotion.hanWordPeakScale(1_200f), 0.0001f)
        assertEquals(1.07f, AodWordMotion.hanWordPeakScale(1_500f), 0.0001f)
        assertEquals(1.14f, AodWordMotion.hanWordPeakScale(2_000f), 0.0001f)
        assertEquals(1.14f, AodWordMotion.hanWordPeakScale(4_000f), 0.0001f)
    }

    @Test
    fun `chinese idiom aggregation merges per-char words across gaps up to 300ms and prevents premature scale`() {
        // 1) 逐字输入的四字成语 "海阔天空"（词长1500ms，无长停顿）-> 聚合成单个 MotionWord，保留各自真实起唱时间。
        val idiom = "海阔天空"
        val perChar = plan(
            idiom,
            words(
                Triple(0, 300, "海"),
                Triple(300, 600, "阔"),
                Triple(600, 900, "天"),
                Triple(900, 1_500, "空"),
            ),
            listOf(0 until idiom.length),
            width = { 40f },
        )!!
        assertEquals(1, perChar.allWords.size)
        val merged = perChar.allWords.single()
        assertTrue(merged.emphasized && merged.isHanWordEmphasis)
        assertEquals(1, merged.glowRuns.size)
        assertEquals(1.07f, merged.peakScale, 0.0001f)
        assertEquals(listOf(0f, 300f, 600f, 900f), merged.clusters.map { it.liftStartMs })
        assertEquals(listOf(0f, 300f, 600f, 900f), merged.clusters.map { it.riseStartMs })
        // 关键防偷跑：在 600ms 时前两字已放大，"天"(600) 和 "空"(900) 必须严格为 1.0。
        val s0 = 1f + (merged.peakScale - 1f) * AodWordMotion.emphasisAt(merged.clusters[0].riseStartMs, merged.clusters[0].fallStartMs, merged.clusters[0].phaseDurationMs, 600.0)
        val s1 = 1f + (merged.peakScale - 1f) * AodWordMotion.emphasisAt(merged.clusters[1].riseStartMs, merged.clusters[1].fallStartMs, merged.clusters[1].phaseDurationMs, 600.0)
        val s2 = 1f + (merged.peakScale - 1f) * AodWordMotion.emphasisAt(merged.clusters[2].riseStartMs, merged.clusters[2].fallStartMs, merged.clusters[2].phaseDurationMs, 600.0)
        val s3 = 1f + (merged.peakScale - 1f) * AodWordMotion.emphasisAt(merged.clusters[3].riseStartMs, merged.clusters[3].fallStartMs, merged.clusters[3].phaseDurationMs, 600.0)
        assertTrue("Expected first two chars scaled at 600ms: s0=$s0 s1=$s1", s0 > 1.05f && s1 > 1.02f)
        assertEquals(1f, s2, 0.0001f)
        assertEquals(1f, s3, 0.0001f)

        // 2) 中间停顿 200ms (> 160ms) 必须拆断，不再聚合成四字成语。
        val gapped = plan(
            idiom,
            words(
                Triple(0, 300, "海"),
                Triple(300, 600, "阔"),
                Triple(800, 1_100, "天"),
                Triple(1_100, 1_700, "空"),
            ),
            listOf(0 until idiom.length),
            width = { 40f },
        )!!
        assertTrue("Pause > 160ms must split idiom", gapped.allWords.size >= 2)
        assertTrue("Split pieces under Scheme A threshold must not emphasize", gapped.allWords.none { it.emphasized })

        // 2b) 五字成语 "一去不复返"（1500ms）整词高光与缩放。
        val idiom5 = "一去不复返"
        val idiom5Plan = plan(
            idiom5,
            words(
                Triple(0, 300, "一"),
                Triple(300, 600, "去"),
                Triple(600, 900, "不"),
                Triple(900, 1_200, "复"),
                Triple(1_200, 1_500, "返"),
            ),
            listOf(0 until idiom5.length),
            width = { 40f },
        )!!
        assertEquals(1, idiom5Plan.allWords.size)
        val w5 = idiom5Plan.allWords.single()
        assertTrue(w5.emphasized && w5.isHanWordEmphasis)
        assertEquals(1.07f, w5.peakScale, 0.001f)

        // 2c) 粘连标点 "海阔天空，勇敢前行"：逗号剥离为普通原子，不截断前方四字成语。
        val punctLine = "海阔天空，勇敢前行"
        val punctPlan = plan(
            punctLine,
            words(
                Triple(0, 400, "海"),
                Triple(400, 800, "阔"),
                Triple(800, 1_200, "天"),
                Triple(1_200, 2_000, "空，"),
                Triple(2_000, 2_400, "勇"),
                Triple(2_400, 2_800, "敢"),
                Triple(2_800, 3_200, "前"),
                Triple(3_200, 3_600, "行"),
            ),
            listOf(0 until punctLine.length),
            width = { 40f },
        )!!
        val punctTexts = punctPlan.allWords.map { punctLine.substring(it.charStart, it.charEnd) }
        assertTrue("Punctuation must not truncate idiom: $punctTexts", punctTexts.first() == "海阔天空")
        assertTrue("Comma must be standalone non-glow atom: $punctTexts", punctTexts.contains("，"))
        val commaWord = punctPlan.allWords.first { punctLine.substring(it.charStart, it.charEnd) == "，" }
        assertFalse(commaWord.emphasized)
        assertEquals(1f, commaWord.peakScale, 0.0001f)
        assertFalse(commaWord.clusters[0].glowEnabled)
        assertTrue(punctPlan.allWords.first().emphasized)

        // 2d) softBreakAfter 软断句：句内停顿 120ms（<=160ms 硬断，>80ms 软断）打断非成语词 "开心"。
        val softWord = "开心"
        val softPlan = plan(
            softWord,
            words(
                Triple(0, 400, "开"),
                Triple(520, 920, "心"),
            ),
            listOf(0 until softWord.length),
            width = { 40f },
        )!!
        val softTexts = softPlan.allWords.map { softWord.substring(it.charStart, it.charEnd) }
        assertEquals("Soft break (>80ms gap) should split '开心'", listOf("开", "心"), softTexts)

        // 2e) 韩文连续音节 사+랑+해 聚合为整词高光与缩放。
        val koLine = "사랑해"
        val koPlan = plan(
            koLine,
            words(
                Triple(0, 450, "사"),
                Triple(450, 900, "랑"),
                Triple(900, 1_400, "해"),
            ),
            listOf(0 until koLine.length),
            width = { 40f },
        )!!
        assertEquals(1, koPlan.allWords.size)
        val koWord = koPlan.allWords.single()
        assertTrue("Korean eojeol '사랑해' (1400ms >= 1350ms) should emphasize", koWord.emphasized && koWord.isHanWordEmphasis)
        assertTrue(koWord.peakScale >= 1.04f)
        assertEquals(1, koWord.glowRuns.size)

        // 2f) 日文粘连标点 "サヨナラ！"（总时长 2000ms，按字均分后 "サヨナラ" = 1600ms >= 1400ms）
        val jaPunct = "サヨナラ！"
        val jaPlan = plan(
            jaPunct,
            words(Triple(0, 2_000, "サヨナラ！")),
            listOf(0 until jaPunct.length),
            width = { 40f },
        )!!
        assertEquals(listOf("サヨナラ", "！"), jaPlan.allWords.map { jaPunct.substring(it.charStart, it.charEnd) })
        assertTrue(jaPlan.allWords[0].emphasized)
        assertFalse(jaPlan.allWords[1].emphasized)
        assertFalse(jaPlan.allWords[1].clusters[0].glowEnabled)

        // 3) 多字合并 LyricWord "风花雪月" (1100ms, 均分 275ms) 未达 1500 且无单字 >=800 -> 不触发。
        val fastIdiom = plan("风花雪月", words(Triple(0, 1_100, "风花雪月")), listOf(0 until 4), width = { 40f })!!
        assertFalse(fastIdiom.allWords.single().emphasized)

        // 4) 拖尾字 800ms 的四字成语 "风花雪月" (100+100+100+800=1100ms) -> 命中方案 A。
        val heldIdiom = plan(
            "风花雪月",
            words(
                Triple(0, 100, "风"),
                Triple(100, 200, "花"),
                Triple(200, 300, "雪"),
                Triple(300, 1_100, "月"),
            ),
            listOf(0 until 4),
            width = { 40f },
        )!!
        assertEquals(1, heldIdiom.allWords.size)
        assertTrue(heldIdiom.allWords.single().emphasized)
        assertEquals(1.04f, heldIdiom.allWords.single().peakScale, 0.0001f)

        // 5) 长句 "灯火阑珊处蓦然回首"：切分为["灯火阑珊", "处", "蓦然回首"]。
        val poem = "灯火阑珊处蓦然回首"
        val poemPlan = plan(
            poem,
            words(
                Triple(0, 400, "灯"),
                Triple(400, 800, "火"),
                Triple(800, 1_200, "阑"),
                Triple(1_200, 1_600, "珊"),
                Triple(1_600, 2_000, "处"),
                Triple(2_000, 2_400, "蓦"),
                Triple(2_400, 2_800, "然"),
                Triple(2_800, 3_200, "回"),
                Triple(3_200, 4_200, "首"),
            ),
            listOf(0 until poem.length),
            width = { 40f },
        )!!
        assertEquals(3, poemPlan.allWords.size)
        assertEquals(listOf("灯火阑珊", "处", "蓦然回首"), poemPlan.allWords.map { poem.substring(it.charStart, it.charEnd) })
        assertEquals(listOf(true, false, true), poemPlan.allWords.map { it.emphasized })
        assertEquals(1.084f, poemPlan.allWords[0].peakScale, 0.001f) // 1600ms
        assertEquals(1.14f, poemPlan.allWords[2].peakScale, 0.001f)  // 2200ms capped

        // 6) 快唱句 "一起走到最后"（每字 200ms）-> 全部不触发强化。
        val fastLine = "一起走到最后"
        val fastPlan = plan(
            fastLine,
            words(
                Triple(0, 200, "一"),
                Triple(200, 400, "起"),
                Triple(400, 600, "走"),
                Triple(600, 800, "到"),
                Triple(800, 1_000, "最"),
                Triple(1_000, 1_200, "后"),
            ),
            listOf(0 until fastLine.length),
            width = { 40f },
        )!!
        assertTrue(fastPlan.allWords.none { it.emphasized })
        assertTrue(fastPlan.allWords.all { it.peakScale == 1f && it.glowRuns.isEmpty() })

        // 7) tight leaveMs：光晕在 leaveMs - 16ms 前完成左→右柔和渐变熄灭；CJK 缩放保持 600ms 柔顺起伏（不被压成硬弹）。
        val geo = geometry(idiom, listOf(0 until 4)) { 40f }
        val tightPlan = AodWordMotion.plan(
            text = idiom,
            words = words(
                Triple(0, 300, "海"),
                Triple(300, 600, "阔"),
                Triple(600, 900, "天"),
                Triple(900, 1_500, "空"),
            ),
            lineOf = geo.lineOf,
            lineCount = 1,
            charLeft = geo.charLeft,
            charRight = geo.charRight,
            lineLeft = geo.lineLeft,
            lineRight = geo.lineRight,
            leaveMs = 1_500f,
        )!!
        val tw = tightPlan.allWords.single()
        val run = tw.glowRuns.single()
        assertEquals(1_220f, run.fadeStartMs, 0.01f)
        assertEquals(1_484f, run.fadeEndMs, 0.01f)
        val tightMidL = AodWordMotion.highlightSpatialFactor(run.beginMs, run.endMs, 0f, 1_352.0, false, run.fadeStartMs, run.fadeEndMs)
        val tightMidR = AodWordMotion.highlightSpatialFactor(run.beginMs, run.endMs, 1f, 1_352.0, false, run.fadeStartMs, run.fadeEndMs)
        assertTrue("Tight leave mid-fade must fade left before right: L=$tightMidL R=$tightMidR", tightMidL < tightMidR && tightMidR > 0.7f)
        assertEquals(0f, AodWordMotion.highlightSpatialFactor(run.beginMs, run.endMs, 1f, 1_484.0, false, run.fadeStartMs, run.fadeEndMs), 0.0001f)
        // CJK 缩放保持原版 600ms 柔顺起伏，不再被句末退光窗压缩成 132ms 硬蹦。
        for (c in tw.clusters) {
            assertEquals(AodWordMotion.HIGHLIGHT_TRAIL_FADE_MS, c.phaseDurationMs, 0.01f)
            assertEquals(0f, AodWordMotion.emphasisAt(c.riseStartMs, c.fallStartMs, c.phaseDurationMs, 1_820.0), 0.0001f)
        }

        // 打印典型连续帧数值核对表。
        println("=== ZH SCHEME A TRACE (灯火阑珊处蓦然回首) ===")
        val leftExp = FloatArray(poemPlan.allWords.size)
        val rightExp = FloatArray(poemPlan.allWords.size)
        val shifts = FloatArray(poemPlan.allWords.size)
        val damping = FloatArray(poemPlan.allWords.size)
        for (t in listOf(0, 300, 800, 1_500, 1_800, 2_200, 3_300, 4_200, 4_500, 4_800)) {
            val scalesText = poemPlan.allWords.mapIndexed { wi, w ->
                var scaledW = 0f
                val cs = w.clusters.map { c ->
                    val emp = AodWordMotion.emphasisAt(c.riseStartMs, c.fallStartMs, c.phaseDurationMs, t.toDouble())
                    val sc = 1f + (w.peakScale - 1f) * emp
                    scaledW += c.width * sc
                    "%.3f".format(sc)
                }
                val exp = ((scaledW - w.width) * 0.5f).coerceAtLeast(0f)
                leftExp[wi] = exp
                rightExp[wi] = exp
                cs.joinToString(",")
            }
            AodWordMotion.computeLineWordHorizontalShifts(
                words = poemPlan.allWords,
                leftExpansions = leftExp,
                rightExpansions = rightExp,
                lineLeft = 0f,
                lineRight = 360f,
                availableLeft = -80f,
                availableRight = 440f,
                alignment = 0,
                outShifts = shifts,
                outScaleFactors = damping,
            )
            val glows = poemPlan.allWords.map { w ->
                w.glowRuns.firstOrNull()?.let { r ->
                    "%.2f".format(AodWordMotion.highlightSpatialFactor(r.beginMs, r.endMs, 0.5f, t.toDouble(), false, r.fadeStartMs, r.fadeEndMs))
                } ?: "0.00"
            }
            println("t=${t}ms scales=$scalesText glows=$glows shifts=${shifts.map { "%.2f".format(it) }}")
        }
    }

    @Test
    fun `horizontal shifts prevent overlap and clipping across center left right tight and rtl lines`() {
        val text = "前风花雪月后"
        val p = plan(
            text,
            words(
                Triple(0, 300, "前"),
                Triple(300, 2_300, "风花雪月"),
                Triple(2_300, 2_600, "后"),
            ),
            listOf(0 until text.length),
            width = { 40f },
        )!!
        assertEquals(3, p.allWords.size)
        val leftExp = floatArrayOf(0f, 10f, 0f)
        val rightExp = floatArrayOf(0f, 10f, 0f)
        val shifts = FloatArray(3)
        val damp = FloatArray(3)

        // 1) 居中行对称展开："风花雪月"原地放大，前后各推开 10px，绝不重叠。
        AodWordMotion.computeLineWordHorizontalShifts(
            p.allWords, leftExp, rightExp, 0f, 240f, -100f, 340f, alignment = 0, shifts, damp,
        )
        assertEquals(-10f, shifts[0], 0.01f)
        assertEquals(0f, shifts[1], 0.01f)
        assertEquals(10f, shifts[2], 0.01f)
        assertEquals(1f, damp[1], 0.001f)

        // 2) 左对齐行：左边界锁住 >= availableLeft(0f)，整体向右顺推。
        AodWordMotion.computeLineWordHorizontalShifts(
            p.allWords, leftExp, rightExp, 0f, 240f, 0f, 340f, alignment = -1, shifts, damp,
        )
        assertEquals(0f, shifts[0], 0.01f)
        assertEquals(10f, shifts[1], 0.01f)
        assertEquals(20f, shifts[2], 0.01f)

        // 3) 右对齐行：右边界锁住 <= availableRight(240f)，整体向左顺推。
        AodWordMotion.computeLineWordHorizontalShifts(
            p.allWords, leftExp, rightExp, 0f, 240f, -100f, 240f, alignment = 1, shifts, damp,
        )
        assertEquals(-20f, shifts[0], 0.01f)
        assertEquals(-10f, shifts[1], 0.01f)
        assertEquals(0f, shifts[2], 0.01f)

        // 4) 紧张行宽：总剩余空间仅 10px < 总需求 20px -> 比例收敛至 0.5x，不压字不越界。
        AodWordMotion.computeLineWordHorizontalShifts(
            p.allWords, leftExp, rightExp, 0f, 240f, 0f, 250f, alignment = 0, shifts, damp,
        )
        assertEquals(0.5f, damp[1], 0.001f)
        assertTrue(p.allWords[0].left - leftExp[0] * damp[0] + shifts[0] >= -0.01f)
        assertTrue(p.allWords[2].right + rightExp[2] * damp[2] + shifts[2] <= 250.01f)

        // 5) 零扩张同步归零。
        AodWordMotion.computeLineWordHorizontalShifts(
            p.allWords, FloatArray(3), FloatArray(3), 0f, 240f, 0f, 340f, alignment = 0, shifts, damp,
        )
        assertEquals(0f, shifts[0], 0.0001f)
        assertEquals(0f, shifts[1], 0.0001f)
        assertEquals(0f, shifts[2], 0.0001f)
        assertEquals(1f, damp[1], 0.0001f)

        // 6) 带足够空格的英文词：相邻词完全不受影响。
        val enLine = "Hi love you"
        val enPlan = plan(
            enLine,
            words(Triple(0, 400, "Hi "), Triple(400, 2_400, "love "), Triple(2_400, 2_800, "you")),
            listOf(0 until enLine.length),
            width = { 20f },
        )!!
        AodWordMotion.computeLineWordHorizontalShifts(
            enPlan.allWords, floatArrayOf(0f, 6f, 0f), floatArrayOf(0f, 6f, 0f), 0f, 220f, 0f, 220f, 0, shifts, damp,
        )
        assertEquals(0f, shifts[0], 0.001f)
        assertEquals(0f, shifts[1], 0.001f)
        assertEquals(0f, shifts[2], 0.001f)
    }

    @Test
    fun `resolveGlowRunFadeWindow preserves 600ms non-line-end trail and avoids premature right cutoff at line end`() {
        // 未知 leaveMs 或间隔充裕（leave - 16 >= end + 600）：完整保持原版 end..end+600。
        assertEquals(1_500f to 2_100f, AodWordMotion.resolveGlowRunFadeWindow(0f, 1_500f, leaveMs = null))
        assertEquals(1_500f to 2_100f, AodWordMotion.resolveGlowRunFadeWindow(0f, 1_500f, leaveMs = 2_200f))
        assertEquals(1_500f to 2_100f, AodWordMotion.resolveGlowRunFadeWindow(0f, 1_500f, leaveMs = 2_116f))

        // 紧接切句（leave=1500ms）与短间隔（1600/1800ms）：
        // fadeStart 对齐 fillSettleStart+20ms（避免像 250320 前移到 leave-616 截断右半），fadeEnd 停在 leave-16ms。
        assertEquals(1_220f to 1_484f, AodWordMotion.resolveGlowRunFadeWindow(0f, 1_500f, leaveMs = 1_500f))
        assertEquals(1_320f to 1_584f, AodWordMotion.resolveGlowRunFadeWindow(0f, 1_500f, leaveMs = 1_600f))
        assertEquals(1_500f to 1_784f, AodWordMotion.resolveGlowRunFadeWindow(0f, 1_500f, leaveMs = 1_800f))

        // 提前截断（leave=500ms, end=1500ms）：保留入光段并在 leave-16ms 平滑归零。
        assertEquals(220f to 484f, AodWordMotion.resolveGlowRunFadeWindow(0f, 1_500f, leaveMs = 500f))
        // 退化边界 leave - 16 <= begin。
        assertEquals(100f to 100f, AodWordMotion.resolveGlowRunFadeWindow(100f, 1_500f, leaveMs = 50f))
        assertEquals(100f to 100f, AodWordMotion.resolveGlowRunFadeWindow(100f, 1_500f, leaveMs = 116f))
    }

    @Test
    fun `cjk trailing single char avoids premature right cutoff and softly fades L to R before departure`() {
        for ((endMs, leaveMs) in listOf(1_000L to 1_000L, 2_000L to 2_000L, 1_000L to 1_150L, 1_000L to 700L)) {
            val fill = AodWordFill.build(
                text = "爱",
                words = listOf(LyricWord(begin = 0L, end = endMs, text = "爱")),
                charWidth = { 72.0 },
                edgePx = 43.2, // 0.6 * textSize，匹配真实字形宽与柔边比例
                leaveMs = leaveMs.toDouble(),
            )!!
            val (fadeStart, fadeEnd) = AodWordMotion.resolveGlowRunFadeWindow(0f, endMs.toFloat(), leaveMs.toFloat())
            assertTrue("fadeStart($fadeStart) must be < fadeEnd($fadeEnd)", fadeStart < fadeEnd)
            assertEquals(minOf(endMs + AodWordMotion.HIGHLIGHT_TRAIL_FADE_MS, leaveMs - AodWordMotion.TRAIL_LEAVE_MARGIN_MS), fadeEnd, 0.01f)
            assertTrue("fadeEnd($fadeEnd) must finish strictly before leaveMs($leaveMs)", fadeEnd <= leaveMs - AodWordMotion.TRAIL_LEAVE_MARGIN_MS + 0.01f)

            fun glowAt(normX: Float, tMs: Double): Float {
                val b = fill.brightnessAt(normX.toDouble(), tMs).toFloat()
                val env = AodWordMotion.highlightSpatialFactor(
                    beginMs = 0f,
                    endMs = endMs.toFloat(),
                    normX = normX,
                    positionMs = tMs,
                    isRtl = false,
                    fadeStartMs = fadeStart,
                    fadeEndMs = fadeEnd,
                )
                return b * env
            }

            // 1) 全字 5 个横向位置 [0.1, 0.3, 0.5, 0.7, 0.9] 右缘峰值显著高于 250320 的 0.08（至少 0.30/0.38）。
            val xs = floatArrayOf(0.1f, 0.3f, 0.5f, 0.7f, 0.9f)
            val peaks = FloatArray(xs.size)
            val peakTs = IntArray(xs.size)
            var maxActiveWipeContrast = 0f
            for (t in 0..fadeEnd.toInt() step 10) {
                for (i in xs.indices) {
                    val g = glowAt(xs[i], t.toDouble())
                    if (g > peaks[i]) {
                        peaks[i] = g
                        peakTs[i] = t
                    }
                }
                if (t in fadeStart.toInt()..fadeEnd.toInt()) {
                    val contrast = glowAt(0.9f, t.toDouble()) - glowAt(0.1f, t.toDouble())
                    if (contrast > maxActiveWipeContrast) maxActiveWipeContrast = contrast
                }
            }
            val minExpectedPeak = if (leaveMs < endMs) 0.22f else 0.38f
            for (i in xs.indices) {
                assertTrue(
                    "end=$endMs leave=$leaveMs x=${xs[i]} peak=${peaks[i]} < $minExpectedPeak",
                    peaks[i] >= minExpectedPeak,
                )
            }
            // 2) 峰值到达时刻从左向右推进，且切句前激活态呈现柔和左暗右亮退场渐变。
            assertTrue("end=$endMs leave=$leaveMs peak times must advance L->R: ${peakTs.toList()}", peakTs[0] < peakTs[2] && peakTs[2] < peakTs[4])
            assertTrue(
                "end=$endMs leave=$leaveMs active-line L->R exit contrast too weak: $maxActiveWipeContrast",
                maxActiveWipeContrast >= minExpectedPeak,
            )

            // 3) fadeEnd（<= leaveMs - 16ms）全字归零，绝不残留到旧行模糊窗口。
            assertEquals(0f, glowAt(0f, fadeEnd.toDouble()), 0.0001f)
            assertEquals(0f, glowAt(0.5f, fadeEnd.toDouble()), 0.0001f)
            assertEquals(0f, glowAt(1f, fadeEnd.toDouble()), 0.0001f)
        }
    }

    @Test
    fun `settleGlowTailFactor holds full glow through 280ms then eases to zero by 320ms`() {
        val duration = StandbyAodPolicy.VISUAL_TRANSITION_DURATION_MS.toFloat()
        assertEquals(1f, AodWordMotion.settleGlowTailFactor(0f, duration), 0.0001f)
        assertEquals(1f, AodWordMotion.settleGlowTailFactor(140f, duration), 0.0001f)
        assertEquals(1f, AodWordMotion.settleGlowTailFactor(280f, duration), 0.0001f)
        val midTail = AodWordMotion.settleGlowTailFactor(300f, duration)
        assertEquals(0.5f, midTail, 0.01f)
        assertTrue(AodWordMotion.settleGlowTailFactor(290f, duration) > midTail)
        assertTrue(midTail > AodWordMotion.settleGlowTailFactor(310f, duration))
        assertEquals(0f, AodWordMotion.settleGlowTailFactor(320f, duration), 0.0001f)
        assertEquals(0f, AodWordMotion.settleGlowTailFactor(400f, duration), 0.0001f)
    }

    @Test
    fun `computeLineWordHorizontalShifts with dirty scratch buffers matches default allocation`() {
        val text = "前风花雪月后"
        val p = plan(
            text,
            words(
                Triple(0, 300, "前"),
                Triple(300, 2_300, "风花雪月"),
                Triple(2_300, 2_600, "后"),
            ),
            listOf(0 until text.length),
            width = { 40f },
        )!!
        val leftExp = floatArrayOf(0f, 10f, 0f)
        val rightExp = floatArrayOf(0f, 10f, 0f)
        val expectedShifts = FloatArray(3)
        val expectedDamp = FloatArray(3)
        val actualShifts = FloatArray(3)
        val actualDamp = FloatArray(3)
        val scratchOrder = intArrayOf(99, 98, 97, 96)
        val scratchLeft = floatArrayOf(777f, 888f, 999f, 111f)
        val scratchRight = floatArrayOf(666f, 555f, 444f, 333f)
        val scratchPack = floatArrayOf(123f, 456f, 789f, 321f)

        for (align in listOf(-1, 0, 1)) {
            AodWordMotion.computeLineWordHorizontalShifts(
                words = p.allWords,
                leftExpansions = leftExp,
                rightExpansions = rightExp,
                lineLeft = 0f,
                lineRight = 240f,
                availableLeft = 0f,
                availableRight = 250f,
                alignment = align,
                outShifts = expectedShifts,
                outScaleFactors = expectedDamp,
            )
            AodWordMotion.computeLineWordHorizontalShifts(
                words = p.allWords,
                leftExpansions = leftExp,
                rightExpansions = rightExp,
                lineLeft = 0f,
                lineRight = 240f,
                availableLeft = 0f,
                availableRight = 250f,
                alignment = align,
                outShifts = actualShifts,
                outScaleFactors = actualDamp,
                scratchOrder = scratchOrder,
                scratchEffLeftExp = scratchLeft,
                scratchEffRightExp = scratchRight,
                scratchPackShift = scratchPack,
            )
            for (i in 0 until 3) {
                assertEquals(expectedShifts[i], actualShifts[i], 0.0001f)
                assertEquals(expectedDamp[i], actualDamp[i], 0.0001f)
            }
        }
    }
}
