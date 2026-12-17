/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.aod

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AodWordSyncPreviewTest {

    @Test
    fun `empty or zero width returns no segments`() {
        assertTrue(computeWordSyncLineSegments(emptyList(), 300f).isEmpty())
        assertTrue(
            computeWordSyncLineSegments(
                listOf(WordSyncLineGeometry(0f, 100f, 0f, 20f)),
                containerWidth = 0f,
            ).isEmpty(),
        )
        assertTrue(
            computeWordSyncLineSegments(
                listOf(WordSyncLineGeometry(0f, 0f, 0f, 20f)),
                containerWidth = 300f,
            ).isEmpty(),
        )
    }

    @Test
    fun `single line LTR matches 50 to 60 percent sweep across centered or right aligned text`() {
        // Centered text width=200 inside container=400 => [100, 300].
        val segments = computeWordSyncLineSegments(
            lines = listOf(WordSyncLineGeometry(left = 100f, right = 300f, top = 0f, bottom = 40f)),
            containerWidth = 400f,
            progress = 0.5f,
            edge = 0.1f,
            dimAlpha = 0.4f,
        )
        assertEquals(1, segments.size)
        val seg = segments[0]
        assertEquals(WordSyncLineFill.GRADIENT, seg.fill)
        assertEquals(200f, seg.gradientStartX, 0.01f)
        assertEquals(220f, seg.gradientEndX, 0.01f)
        assertEquals(1f, seg.startAlpha, 0.001f)
        assertEquals(0.4f, seg.endAlpha, 0.001f)

        // Right-aligned text width=100 inside container=400 => [300, 400].
        val rightSeg = computeWordSyncLineSegments(
            lines = listOf(WordSyncLineGeometry(left = 300f, right = 400f, top = 0f, bottom = 40f)),
            containerWidth = 400f,
        ).single()
        assertEquals(WordSyncLineFill.GRADIENT, rightSeg.fill)
        assertEquals(350f, rightSeg.gradientStartX, 0.01f)
        assertEquals(360f, rightSeg.gradientEndX, 0.01f)
    }

    @Test
    fun `two equal wrapped lines keep first line bright and second line starting gradient at left`() {
        val segments = computeWordSyncLineSegments(
            lines = listOf(
                WordSyncLineGeometry(left = 0f, right = 200f, top = 0f, bottom = 30f),
                WordSyncLineGeometry(left = 0f, right = 200f, top = 30f, bottom = 60f),
            ),
            containerWidth = 200f,
            progress = 0.5f,
            edge = 0.1f,
            dimAlpha = 0.4f,
        )
        // Total width = 400; sweepEnd = 200, edgePx = 40 => line 0 [0..200] is FULL_BRIGHT,
        // line 1 [200..400] fades from 0..40!
        assertEquals(2, segments.size)
        assertEquals(WordSyncLineFill.FULL_BRIGHT, segments[0].fill)
        assertEquals(WordSyncLineFill.GRADIENT, segments[1].fill)
        assertEquals(0f, segments[1].gradientStartX, 0.01f)
        assertEquals(40f, segments[1].gradientEndX, 0.01f)
        assertEquals(1f, segments[1].startAlpha, 0.001f)
        assertEquals(0.4f, segments[1].endAlpha, 0.001f)
    }

    @Test
    fun `three wrapped lines interpolate soft edge cleanly across line boundary`() {
        // Line 0: width=180, Line 1: width=180, Line 2: width=40 => total=400.
        // progress=0.40 => sweepEnd=160, edge=0.10 => edgePx=40 => fadeEnd=200.
        // Soft edge [160..200] spans line 0 end [160..180] (alpha 1.0 -> 0.7) and line 1 start [180..200] (alpha 0.7 -> 0.4),
        // while line 2 [360..400] is FULL_DIM!
        val segments = computeWordSyncLineSegments(
            lines = listOf(
                WordSyncLineGeometry(left = 0f, right = 180f, top = 0f, bottom = 25f),
                WordSyncLineGeometry(left = 0f, right = 180f, top = 25f, bottom = 50f),
                WordSyncLineGeometry(left = 0f, right = 40f, top = 50f, bottom = 75f),
            ),
            containerWidth = 200f,
            progress = 0.40f,
            edge = 0.10f,
            dimAlpha = 0.4f,
        )
        assertEquals(3, segments.size)
        assertEquals(WordSyncLineFill.GRADIENT, segments[0].fill)
        assertEquals(160f, segments[0].gradientStartX, 0.01f)
        assertEquals(180f, segments[0].gradientEndX, 0.01f)
        assertEquals(1f, segments[0].startAlpha, 0.001f)
        assertEquals(0.7f, segments[0].endAlpha, 0.001f)

        assertEquals(WordSyncLineFill.GRADIENT, segments[1].fill)
        assertEquals(0f, segments[1].gradientStartX, 0.01f)
        assertEquals(20f, segments[1].gradientEndX, 0.01f)
        assertEquals(0.7f, segments[1].startAlpha, 0.001f)
        assertEquals(0.4f, segments[1].endAlpha, 0.001f)

        assertEquals(WordSyncLineFill.FULL_DIM, segments[2].fill)
    }

    @Test
    fun `RTL lines sweep right to left with valid ascending gradient coordinates`() {
        val segments = computeWordSyncLineSegments(
            lines = listOf(
                WordSyncLineGeometry(left = 50f, right = 250f, top = 0f, bottom = 30f, isRtl = true),
                WordSyncLineGeometry(left = 50f, right = 250f, top = 30f, bottom = 60f, isRtl = true),
            ),
            containerWidth = 300f,
            progress = 0.25f,
            edge = 0.1f,
            dimAlpha = 0.4f,
        )
        // Total = 400; sweepEnd = 100, edgePx = 40 => fade [100..140] on line 0 [0..200] from right (250) leftward:
        // brightEndX = 250 - 100 = 150, dimStartX = 250 - 140 = 110.
        assertEquals(2, segments.size)
        val first = segments[0]
        assertEquals(WordSyncLineFill.GRADIENT, first.fill)
        assertTrue(first.gradientStartX < first.gradientEndX)
        assertEquals(110f, first.gradientStartX, 0.01f)
        assertEquals(150f, first.gradientEndX, 0.01f)
        assertEquals(0.4f, first.startAlpha, 0.001f)
        assertEquals(1f, first.endAlpha, 0.001f)
        assertEquals(WordSyncLineFill.FULL_DIM, segments[1].fill)
    }
}
