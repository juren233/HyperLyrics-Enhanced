package com.juren233.hyperlyricsenhanced.root.mediacard.island.background

import android.graphics.Rect
import com.juren233.hyperlyricsenhanced.common.RootConstants
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class IslandExpandedMediaBackgroundViewportTest {
    @Test fun `linear gradient renders at view height, other styles at the longer side`() {
        assertEquals(
            300,
            IslandExpandedMediaBackgroundViewport.renderHeight(
                RootConstants.ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_LINEAR_GRADIENT, 1000, 300
            )
        )
        listOf(
            RootConstants.ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_COVER_ART,
            RootConstants.ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_BLURRED_COVER,
            RootConstants.ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_RADIAL_GRADIENT,
            RootConstants.ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_SOFT_COVER,
        ).forEach { style ->
            assertEquals(1000, IslandExpandedMediaBackgroundViewport.renderHeight(style, 1000, 300))
            assertEquals(800, IslandExpandedMediaBackgroundViewport.renderHeight(style, 400, 800))
        }
    }

    @Test fun `square bitmap into a wide viewport keeps the middle band`() {
        assertEquals(
            Rect(0, 350, 1000, 650),
            IslandExpandedMediaBackgroundViewport.centerCropSourceRect(1000, 1000, 1000, 300)
        )
    }

    @Test fun `wide bitmap into a square viewport keeps the middle column`() {
        assertEquals(
            Rect(250, 0, 750, 500),
            IslandExpandedMediaBackgroundViewport.centerCropSourceRect(1000, 500, 200, 200)
        )
    }

    @Test fun `same aspect keeps the whole bitmap`() {
        assertEquals(
            Rect(0, 0, 1000, 300),
            IslandExpandedMediaBackgroundViewport.centerCropSourceRect(1000, 300, 500, 150)
        )
    }

    @Test fun `crop never shrinks below one pixel`() {
        assertEquals(
            Rect(0, 0, 10, 1),
            IslandExpandedMediaBackgroundViewport.centerCropSourceRect(10, 1, 1000, 1)
        )
    }
}
