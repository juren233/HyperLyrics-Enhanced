/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.common.lyric

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CjkLyricsHighlightPolicyTest {

    @Test
    fun `detectLineCjkLanguage classifies zh ja ko and returns null for latin`() {
        assertEquals(
            CjkLyricsHighlightPolicy.LANGUAGE_CHINESE,
            CjkLyricsHighlightPolicy.detectLineCjkLanguage("你是我唯一的执着"),
        )
        assertEquals(
            CjkLyricsHighlightPolicy.LANGUAGE_JAPANESE,
            CjkLyricsHighlightPolicy.detectLineCjkLanguage("君の声が聞こえる"),
        )
        assertEquals(
            CjkLyricsHighlightPolicy.LANGUAGE_KOREAN,
            CjkLyricsHighlightPolicy.detectLineCjkLanguage("너의 목소리가 들려"),
        )
        assertNull(CjkLyricsHighlightPolicy.detectLineCjkLanguage("Hello world forever"))
    }

    @Test
    fun `isCjkWordEmphasized enforces language thresholds and excludes background and L0`() {
        assertFalse(
            CjkLyricsHighlightPolicy.isCjkWordEmphasized(
                isBackground = true,
                isL0 = false,
                language = CjkLyricsHighlightPolicy.LANGUAGE_CHINESE,
                charCount = 2,
                wordDurationMs = 1200f,
                maxCharDurationMs = 700f,
            ),
        )
        assertFalse(
            CjkLyricsHighlightPolicy.isCjkWordEmphasized(
                isBackground = false,
                isL0 = true,
                language = CjkLyricsHighlightPolicy.LANGUAGE_CHINESE,
                charCount = 2,
                wordDurationMs = 1200f,
                maxCharDurationMs = 700f,
            ),
        )
        // 中文单字 >= 1000ms 触发，999ms 不触发
        assertFalse(
            CjkLyricsHighlightPolicy.isCjkWordEmphasized(
                isBackground = false,
                isL0 = false,
                language = CjkLyricsHighlightPolicy.LANGUAGE_CHINESE,
                charCount = 1,
                wordDurationMs = 999f,
                maxCharDurationMs = 999f,
            ),
        )
        assertTrue(
            CjkLyricsHighlightPolicy.isCjkWordEmphasized(
                isBackground = false,
                isL0 = false,
                language = CjkLyricsHighlightPolicy.LANGUAGE_CHINESE,
                charCount = 1,
                wordDurationMs = 1000f,
                maxCharDurationMs = 1000f,
            ),
        )
        // 中文双字词 >= 1100ms 或（词长 >= 1000ms 且单字拖音 >= 800ms）触发
        assertTrue(
            CjkLyricsHighlightPolicy.isCjkWordEmphasized(
                isBackground = false,
                isL0 = false,
                language = CjkLyricsHighlightPolicy.LANGUAGE_CHINESE,
                charCount = 2,
                wordDurationMs = 1100f,
                maxCharDurationMs = 550f,
            ),
        )
        assertTrue(
            CjkLyricsHighlightPolicy.isCjkWordEmphasized(
                isBackground = false,
                isL0 = false,
                language = CjkLyricsHighlightPolicy.LANGUAGE_CHINESE,
                charCount = 2,
                wordDurationMs = 1000f,
                maxCharDurationMs = 800f,
            ),
        )
        assertFalse(
            CjkLyricsHighlightPolicy.isCjkWordEmphasized(
                isBackground = false,
                isL0 = false,
                language = CjkLyricsHighlightPolicy.LANGUAGE_CHINESE,
                charCount = 2,
                wordDurationMs = 1050f,
                maxCharDurationMs = 600f,
            ),
        )
        // 日文 3 字词需 >= 1400ms 或（词长 >= 1000ms 且单字拖音 >= 800ms）
        assertFalse(
            CjkLyricsHighlightPolicy.isCjkWordEmphasized(
                isBackground = false,
                isL0 = false,
                language = CjkLyricsHighlightPolicy.LANGUAGE_JAPANESE,
                charCount = 3,
                wordDurationMs = 1350f,
                maxCharDurationMs = 500f,
            ),
        )
        assertTrue(
            CjkLyricsHighlightPolicy.isCjkWordEmphasized(
                isBackground = false,
                isL0 = false,
                language = CjkLyricsHighlightPolicy.LANGUAGE_JAPANESE,
                charCount = 3,
                wordDurationMs = 1400f,
                maxCharDurationMs = 500f,
            ),
        )
    }

    @Test
    fun `cjkWordPeakScale smoothly maps duration to 1_04 through 1_14`() {
        assertEquals(1.0f, CjkLyricsHighlightPolicy.cjkWordPeakScale(999f), 0.001f)
        assertEquals(1.04f, CjkLyricsHighlightPolicy.cjkWordPeakScale(1000f), 0.001f)
        assertEquals(1.07f, CjkLyricsHighlightPolicy.cjkWordPeakScale(1500f), 0.001f)
        assertEquals(1.14f, CjkLyricsHighlightPolicy.cjkWordPeakScale(2000f), 0.001f)
        assertEquals(1.14f, CjkLyricsHighlightPolicy.cjkWordPeakScale(3000f), 0.001f)
    }

    @Test
    fun `resolveGlowRunFadeWindow finishes fade before line leave`() {
        val (fadeStart, fadeEnd) = CjkLyricsHighlightPolicy.resolveGlowRunFadeWindow(
            beginMs = 1000f,
            endMs = 2200f,
            leaveMs = 2300f,
        )
        assertTrue(fadeEnd <= 2300f)
        assertTrue(fadeStart <= fadeEnd)
        assertTrue(fadeStart >= 1000f)

        val (noLeaveStart, noLeaveEnd) = CjkLyricsHighlightPolicy.resolveGlowRunFadeWindow(
            beginMs = 1000f,
            endMs = 2200f,
            leaveMs = null,
        )
        assertEquals(2200f, noLeaveStart, 0.01f)
        assertEquals(2800f, noLeaveEnd, 0.01f)
    }

    @Test
    fun `highlightSpatialFactor rises smoothly, holds at peak, and fades left-to-right`() {
        val beforeStart = CjkLyricsHighlightPolicy.highlightSpatialFactor(
            beginMs = 1000f,
            endMs = 2000f,
            normX = 0.5f,
            positionMs = 999.0,
            isRtl = false,
            fadeStartMs = 2000f,
            fadeEndMs = 2600f,
        )
        val rising = CjkLyricsHighlightPolicy.highlightSpatialFactor(
            beginMs = 1000f,
            endMs = 2000f,
            normX = 0.5f,
            positionMs = 1100.0,
            isRtl = false,
            fadeStartMs = 2000f,
            fadeEndMs = 2600f,
        )
        val holding = CjkLyricsHighlightPolicy.highlightSpatialFactor(
            beginMs = 1000f,
            endMs = 2000f,
            normX = 0.5f,
            positionMs = 1500.0,
            isRtl = false,
            fadeStartMs = 2000f,
            fadeEndMs = 2600f,
        )
        assertEquals(0f, beforeStart, 0.001f)
        assertTrue("Should smoothly rise ($rising)", rising in 0.1f..0.95f)
        assertEquals(1f, holding, 0.001f)

        val fadingLeft = CjkLyricsHighlightPolicy.highlightSpatialFactor(
            beginMs = 1000f,
            endMs = 2000f,
            normX = 0.1f,
            positionMs = 2300.0,
            isRtl = false,
            fadeStartMs = 2000f,
            fadeEndMs = 2600f,
        )
        val fadingRight = CjkLyricsHighlightPolicy.highlightSpatialFactor(
            beginMs = 1000f,
            endMs = 2000f,
            normX = 0.9f,
            positionMs = 2300.0,
            isRtl = false,
            fadeStartMs = 2000f,
            fadeEndMs = 2600f,
        )
        assertTrue("Left side should fade earlier ($fadingLeft < $fadingRight)", fadingLeft < fadingRight)
    }

    @Test
    fun `computeSpanHorizontalShifts eliminates neighbor overlap within bounds`() {
        val lefts = floatArrayOf(0f, 100f, 200f)
        val rights = floatArrayOf(100f, 200f, 300f)
        val leftExp = floatArrayOf(0f, 15f, 0f)
        val rightExp = floatArrayOf(0f, 15f, 0f)
        val shifts = FloatArray(3)
        val damp = FloatArray(3)

        CjkLyricsHighlightPolicy.computeSpanHorizontalShifts(
            spanLefts = lefts,
            spanRights = rights,
            leftExpansions = leftExp,
            rightExpansions = rightExp,
            availableLeft = 0f,
            availableRight = 360f,
            alignment = -1,
            outShifts = shifts,
            outScaleFactors = damp,
        )

        assertEquals(1f, damp[1], 0.001f)
        val r0 = rights[0] + shifts[0]
        val l1 = lefts[1] - leftExp[1] * damp[1] + shifts[1]
        val r1 = rights[1] + rightExp[1] * damp[1] + shifts[1]
        val l2 = lefts[2] + shifts[2]
        assertTrue("Span 0 and 1 must not overlap: $r0 <= $l1", r0 <= l1 + 0.05f)
        assertTrue("Span 1 and 2 must not overlap: $r1 <= $l2", r1 <= l2 + 0.05f)
        assertTrue("Leftmost stays >= availableLeft", lefts[0] + shifts[0] >= -0.05f)
        assertTrue("Rightmost stays <= availableRight", rights[2] + shifts[2] <= 360.05f)
    }

    @Test
    fun `resolveTargetHdrRatioValue clamps and quantizes headroom`() {
        assertEquals(1f, CjkLyricsHighlightPolicy.resolveTargetHdrRatioValue(1.0f), 0.0001f)
        assertEquals(1f, CjkLyricsHighlightPolicy.resolveTargetHdrRatioValue(1.005f), 0.0001f)
        assertEquals(1f, CjkLyricsHighlightPolicy.resolveTargetHdrRatioValue(Float.NaN), 0.0001f)
        assertEquals(1.65f, CjkLyricsHighlightPolicy.resolveTargetHdrRatioValue(1.63f), 0.001f)
        assertEquals(1.60f, CjkLyricsHighlightPolicy.resolveTargetHdrRatioValue(1.62f), 0.001f)
        assertEquals(2.5f, CjkLyricsHighlightPolicy.resolveTargetHdrRatioValue(5.0f), 0.001f)
    }
}
