/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.lyric.view.line

import org.junit.Assert.assertEquals
import org.junit.Test

class LineRendererTest {

    @Test
    fun `right aligns short plain text`() {
        assertEquals(
            60f,
            resolvePlainTextOffset(40f, 100f, 0f, isAlignedRight = true, centerIfPossible = false)
        )
    }

    @Test
    fun `centers short plain text when requested`() {
        assertEquals(
            30f,
            resolvePlainTextOffset(40f, 100f, 0f, isAlignedRight = false, centerIfPossible = true)
        )
    }

    @Test
    fun `explicit right position overrides centered or source alignment`() {
        assertEquals(
            60f,
            resolvePlainTextOffset(
                textWidth = 40f,
                viewWidth = 100f,
                scrollOffset = 0f,
                isAlignedRight = false,
                centerIfPossible = true,
                alignRight = true
            )
        )
    }

    @Test
    fun `explicit center position overrides a source right aligned line`() {
        assertEquals(
            30f,
            resolvePlainTextOffset(
                textWidth = 40f,
                viewWidth = 100f,
                scrollOffset = 0f,
                isAlignedRight = true,
                centerIfPossible = true,
                alignRight = false
            )
        )
    }

    @Test
    fun `keeps the scroll offset for overflowing text`() {
        assertEquals(
            -12f,
            resolvePlainTextOffset(140f, 100f, -12f, isAlignedRight = true, centerIfPossible = true)
        )
    }

    @Test
    fun `interlude dots follow normal line alignment rules`() {
        assertEquals(
            30f,
            resolveInterludeDotsStartX(40f, 100f, isAlignedRight = false, centerIfPossible = true)
        )
        assertEquals(
            60f,
            resolveInterludeDotsStartX(40f, 100f, isAlignedRight = true, centerIfPossible = false)
        )
        assertEquals(
            0f,
            resolveInterludeDotsStartX(40f, 100f, isAlignedRight = false, centerIfPossible = false)
        )
    }

    @Test
    fun `interlude dot size and max width follow +30 percent scale`() {
        assertEquals(10.8f, resolveInterludeDotSize(24f), 0.001f)
        assertEquals(14.4f, resolveInterludeDotSize(32f), 0.001f)
        assertEquals(10.8f * (4.2f + DOT_EDGE_INSET_IN_DIAMETERS) * 1.3f, interludeDotsWidth(24f), 0.001f)
    }

    @Test
    fun `interlude anchors and dot bounds stay pinned at 1_0x and 1_3x`() {
        assertEquals(
            InterludeDotsAnchor.START,
            resolveInterludeDotsAnchor(isAlignedRight = false, centerIfPossible = false, alignRight = false)
        )
        assertEquals(
            InterludeDotsAnchor.CENTER,
            resolveInterludeDotsAnchor(isAlignedRight = false, centerIfPossible = true, alignRight = false)
        )
        assertEquals(
            InterludeDotsAnchor.END,
            resolveInterludeDotsAnchor(isAlignedRight = true, centerIfPossible = false, alignRight = false)
        )
        assertEquals(
            InterludeDotsAnchor.END,
            resolveInterludeDotsAnchor(isAlignedRight = false, centerIfPossible = true, alignRight = true)
        )

        val textSize = 24f
        val d = resolveInterludeDotSize(textSize)
        val totalWidth = interludeDotsWidth(textSize)
        val startX = 20f

        assertEquals(startX, resolveInterludeDotsAnchorX(startX, totalWidth, InterludeDotsAnchor.START), 0.001f)
        assertEquals(
            startX + totalWidth / 2f,
            resolveInterludeDotsAnchorX(startX, totalWidth, InterludeDotsAnchor.CENTER),
            0.001f
        )
        assertEquals(
            startX + totalWidth,
            resolveInterludeDotsAnchorX(startX, totalWidth, InterludeDotsAnchor.END),
            0.001f
        )

        // START: dot 0 keeps Apple Music 0.6d edge inset from startX; at 1.3x dot 2 right edge hits startX + totalWidth
        for (scale in listOf(1.0f, 1.3f)) {
            val r = d * scale / 2f
            val leftEdge = resolveInterludeDotCenterX(startX, textSize, scale, 0, InterludeDotsAnchor.START) - r
            assertEquals(startX + DOT_EDGE_INSET_IN_DIAMETERS * d * scale, leftEdge, 0.001f)
        }
        assertEquals(
            startX + totalWidth,
            resolveInterludeDotCenterX(startX, textSize, 1.3f, 2, InterludeDotsAnchor.START) + d * 1.3f / 2f,
            0.001f
        )

        // END: dot 2 keeps symmetric 0.6d edge inset from startX + totalWidth; at 1.3x dot 0 left edge hits startX
        for (scale in listOf(1.0f, 1.3f)) {
            val r = d * scale / 2f
            val rightEdge = resolveInterludeDotCenterX(startX, textSize, scale, 2, InterludeDotsAnchor.END) + r
            assertEquals(startX + totalWidth - DOT_EDGE_INSET_IN_DIAMETERS * d * scale, rightEdge, 0.001f)
        }
        assertEquals(
            startX,
            resolveInterludeDotCenterX(startX, textSize, 1.3f, 0, InterludeDotsAnchor.END) - d * 1.3f / 2f,
            0.001f
        )

        // CENTER: dot 1 stays centered; at 1.3x outer edges stay symmetrically inset within [startX, startX + totalWidth]
        for (scale in listOf(1.0f, 1.3f)) {
            assertEquals(
                startX + totalWidth / 2f,
                resolveInterludeDotCenterX(startX, textSize, scale, 1, InterludeDotsAnchor.CENTER),
                0.001f
            )
        }
        val centerMargin = (DOT_EDGE_INSET_IN_DIAMETERS / 2f) * d * 1.3f
        assertEquals(
            startX + centerMargin,
            resolveInterludeDotCenterX(startX, textSize, 1.3f, 0, InterludeDotsAnchor.CENTER) - d * 1.3f / 2f,
            0.001f
        )
        assertEquals(
            startX + totalWidth - centerMargin,
            resolveInterludeDotCenterX(startX, textSize, 1.3f, 2, InterludeDotsAnchor.CENTER) + d * 1.3f / 2f,
            0.001f
        )
    }

    @Test
    fun `apple breath lut and cubic bezier match reference samples`() {
        assertEquals(0f, evaluateAppleBreathLut(0f), 1e-6f)
        assertEquals(0.5f, evaluateAppleBreathLut(0.5f), 1e-6f)
        assertEquals(1f, evaluateAppleBreathLut(1f), 1e-6f)
        assertEquals(0.00025f, evaluateAppleBreathLut(0.5f / 96f), 1e-6f)

        val t = 0.35
        fun bez(p1: Double, p2: Double, u: Double): Double =
            3 * (1 - u) * (1 - u) * u * p1 + 3 * (1 - u) * u * u * p2 + u * u * u
        val curves = listOf(
            listOf(0.0f, 0.25f, 1.0f, 0.58f),
            listOf(0.25f, 0.1f, 0.25f, 1.0f),
            listOf(0.25f, 0.0f, 1.0f, 0.2f),
        )
        for ((x1, y1, x2, y2) in curves) {
            assertEquals(0f, cubicBezier(x1, y1, x2, y2, 0f), 1e-6f)
            assertEquals(1f, cubicBezier(x1, y1, x2, y2, 1f), 1e-6f)
            val x = bez(x1.toDouble(), x2.toDouble(), t).toFloat()
            val expectedY = bez(y1.toDouble(), y2.toDouble(), t).toFloat()
            assertEquals(expectedY, cubicBezier(x1, y1, x2, y2, x), 1e-5f)
        }
    }

    @Test
    fun `interlude dots follow apple timing stagger breath quantization and rtl order`() {
        val initial = resolveInterludeDotsFrame(positionMs = 0L, beginMs = 0L, endMs = 10_000L)
        assertEquals(listOf(0, 0, 0), initial.dotAlphas)
        assertEquals(1f, initial.groupScale, 0.001f)
        assertEquals(255, initial.groupAlpha)

        // At 100ms in LTR order dot 0 has progressed 100ms, dot 1 50ms, dot 2 still 0ms; RTL reverses
        val at400Ltr = resolveInterludeDotsFrame(positionMs = 400L, beginMs = 0L, endMs = 10_000L)
        val at400Rtl = resolveInterludeDotsFrame(
            positionMs = 400L,
            beginMs = 0L,
            endMs = 10_000L,
            reverseDotOrder = true
        )
        assertEquals(true, at400Ltr.dotAlphas[2] < at400Ltr.dotAlphas[1])
        assertEquals(true, at400Rtl.dotAlphas[2] > at400Ltr.dotAlphas[2])
        assertEquals(true, at400Rtl.dotAlphas[0] < at400Ltr.dotAlphas[0])

        // After 850ms all three enter fades are complete (dots 1 and 2 rest at DOTS_DIM_ALPHA=46)
        val afterEnter = resolveInterludeDotsFrame(positionMs = 850L, beginMs = 0L, endMs = 10_000L)
        assertEquals(46, afterEnter.dotAlphas[1])
        assertEquals(46, afterEnter.dotAlphas[2])

        // 0..10_000ms => active=9_000ms, 2 quantized cycles of 4_500ms, dotStep=3_250ms
        val firstComplete = resolveInterludeDotsFrame(3_250L, 0L, 10_000L)
        assertEquals(listOf(240, 46, 46), firstComplete.dotAlphas)

        val secondComplete = resolveInterludeDotsFrame(6_500L, 0L, 10_000L)
        assertEquals(listOf(240, 240, 46), secondComplete.dotAlphas)

        val peak1 = resolveInterludeDotsFrame(2_250L, 0L, 10_000L)
        val valley = resolveInterludeDotsFrame(4_500L, 0L, 10_000L)
        val peak2 = resolveInterludeDotsFrame(6_750L, 0L, 10_000L)
        val preExit = resolveInterludeDotsFrame(8_999L, 0L, 10_000L)
        assertEquals(1.3f, peak1.groupScale, 0.001f)
        assertEquals(1.0f, valley.groupScale, 0.001f)
        assertEquals(1.3f, peak2.groupScale, 0.001f)
        assertEquals(1.0f, preExit.groupScale, 0.001f)

        // 0..15_000ms => active=14_000ms, 3 quantized cycles of 4_666.67ms
        val peak15s = resolveInterludeDotsFrame(2_333L, 0L, 15_000L)
        val preExit15s = resolveInterludeDotsFrame(13_999L, 0L, 15_000L)
        assertEquals(1.3f, peak15s.groupScale, 0.002f)
        assertEquals(1.0f, preExit15s.groupScale, 0.001f)

        // Short interlude (< 4_000ms active) does not breathe
        val shortMid = resolveInterludeDotsFrame(1_500L, 0L, 4_000L)
        assertEquals(1.0f, shortMid.groupScale, 0.001f)

        val finished = resolveInterludeDotsFrame(positionMs = 10_000L, beginMs = 0L, endMs = 10_000L)
        assertEquals(listOf(240, 240, 240), finished.dotAlphas)
        assertEquals(0.5f, finished.groupScale, 0.001f)
        assertEquals(0, finished.groupAlpha)
    }

    @Test
    fun `interlude exit runs dot completion and grow in parallel then collapses in 250ms`() {
        val start = InterludeDotsFrame(listOf(240, 240, 195), groupScale = 1f)

        val midParallel = resolveInterludeExitFrame(start, 375L)
        assertEquals(218, midParallel.dotAlphas[2])
        assertEquals(true, midParallel.groupScale > 1.15f && midParallel.groupScale < 1.3f)
        assertEquals(255, midParallel.groupAlpha)

        val growDone = resolveInterludeExitFrame(start, 750L)
        assertEquals(listOf(240, 240, 240), growDone.dotAlphas)
        assertEquals(1.3f, growDone.groupScale, 0.001f)
        assertEquals(255, growDone.groupAlpha)

        val midCollapse = resolveInterludeExitFrame(start, 875L)
        assertEquals(listOf(240, 240, 240), midCollapse.dotAlphas)
        assertEquals(true, midCollapse.groupScale in 0.5f..1.3f)
        assertEquals(true, midCollapse.groupAlpha in 1..254)

        val collapsed = resolveInterludeExitFrame(start, 1_000L)
        assertEquals(listOf(240, 240, 240), collapsed.dotAlphas)
        assertEquals(0.5f, collapsed.groupScale, 0.001f)
        assertEquals(0, collapsed.groupAlpha)
    }
}
