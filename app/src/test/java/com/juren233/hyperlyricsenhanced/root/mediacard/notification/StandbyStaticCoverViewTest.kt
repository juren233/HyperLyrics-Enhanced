/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import org.junit.Assert.assertEquals
import org.junit.Test

class StandbyStaticCoverViewTest {
    @Test
    fun squareCoverKeepsBothEdgesAndLeavesBottomForReflection() {
        val fit = portraitCoverFit(1080f, 1440f, 1000f, 1000f, 1080f, 1440f, 1f)
        assertEquals(1.08f, fit.scale, 0.001f)
        assertEquals(0f, fit.left, 0.001f)
        assertEquals(0f, fit.top, 0.001f)
        assertEquals(360f, 1440f - fit.scale * 1000f, 0.001f)
    }

    @Test
    fun wideAndTallArtworkStayInsideTheAvailableArea() {
        val wide = portraitCoverFit(900f, 1200f, 1200f, 800f, 900f, 1200f, 1f)
        assertEquals(StandbyCoverFit(0.75f, 0f, 0f), wide)
        val tall = portraitCoverFit(900f, 1200f, 800f, 1600f, 900f, 1200f, 1f)
        assertEquals(StandbyCoverFit(0.75f, 150f, 0f), tall)
    }

    @Test
    fun squareCoverMovesUpFromCenteredMediaCardDuringExpansion() {
        fun fit(t: Float) = portraitCoverFit(900f, 1200f, 900f, 900f, 900f, 900f, t)
        assertEquals(150f, fit(0f).top, 0.001f)
        assertEquals(75f, fit(0.5f).top, 0.001f)
        assertEquals(0f, fit(1f).top, 0.001f)
    }
}
