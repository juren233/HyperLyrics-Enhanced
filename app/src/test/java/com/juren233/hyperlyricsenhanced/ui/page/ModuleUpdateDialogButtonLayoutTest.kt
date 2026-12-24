/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModuleUpdateDialogButtonLayoutTest {

    @Test
    fun `buttons stay side by side when both fit inside half width`() {
        assertFalse(
            shouldStackDialogButtons(
                availableWidthPx = 300f,
                spacingPx = 20f,
                cancelTextWidthPx = 70f,
                backgroundTextWidthPx = 80f,
                horizontalPaddingPerButtonPx = 32f,
            ),
        )
    }

    @Test
    fun `buttons stack vertically when either text overflows half width`() {
        assertTrue(
            shouldStackDialogButtons(
                availableWidthPx = 300f,
                spacingPx = 20f,
                cancelTextWidthPx = 120f,
                backgroundTextWidthPx = 60f,
                horizontalPaddingPerButtonPx = 32f,
            ),
        )
        assertTrue(
            shouldStackDialogButtons(
                availableWidthPx = 300f,
                spacingPx = 20f,
                cancelTextWidthPx = 60f,
                backgroundTextWidthPx = 115f,
                horizontalPaddingPerButtonPx = 32f,
            ),
        )
    }

    @Test
    fun `buttons stack when available width leaves no positive button space`() {
        assertTrue(
            shouldStackDialogButtons(
                availableWidthPx = 16f,
                spacingPx = 20f,
                cancelTextWidthPx = 10f,
                backgroundTextWidthPx = 10f,
                horizontalPaddingPerButtonPx = 32f,
            ),
        )
    }
}
