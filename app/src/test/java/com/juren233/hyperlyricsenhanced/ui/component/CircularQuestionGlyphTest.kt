/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.component

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.WindowScreenshot
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.Duration
import kotlin.math.abs

/**
 * 蓝色圆形问号共用组件测试：底色与符号色沿用 `StatusGlyph` 的 `SoftFillAlpha` 与 `heroPalette(HeroTone.Accent)`。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w393dp-h851dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CircularQuestionGlyphTest {

    @After
    fun composeMainDispatcherHasNoPendingWork() {
        assertNull("Compose 主线程调度器还有没跑的任务", ComposeMainDispatcher.pendingWork())
    }

    private fun near(a: Color, b: Color, tol: Float = 4f / 255f) =
        abs(a.red - b.red) <= tol && abs(a.green - b.green) <= tol && abs(a.blue - b.blue) <= tol

    private fun hex(c: Color) = "#%06X".format(c.toArgb() and 0xFFFFFF)

    private fun verifyPalette(themeMode: Int) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        var box = Rect.Zero
        var expectedFill = Color.Unspecified
        var expectedInk = Color.Unspecified
        activity.setContent {
            MiuixTheme(controller = ThemeUtils.themeController(themeMode, 0)) {
                val palette = heroPalette(HeroTone.Accent)
                val bg = MiuixTheme.colorScheme.surfaceContainer
                expectedFill = palette.content.copy(alpha = StatusGlyphDefaults.SoftFillAlpha).compositeOver(bg)
                expectedInk = palette.glyphInk
                Box(Modifier.fillMaxSize().background(bg).padding(24.dp)) {
                    Box(Modifier.onGloballyPositioned { box = it.boundsInWindow() }) {
                        CircularQuestionGlyph(tone = HeroTone.Accent, size = 48.dp)
                    }
                }
            }
        }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        val bitmap = WindowScreenshot.capture(activity)
        ComposeMainDispatcher.closeActivity(controller)

        fun pixelAt(ux: Float, uy: Float): Color =
            Color(bitmap.getPixel((box.left + box.width * ux / 24f).toInt(), (box.top + box.height * uy / 24f).toInt()))

        val sampledFill = pixelAt(5f, 18f)
        val sampledDotInk = pixelAt(12f, 17.5f)
        assertTrue(
            "mode=$themeMode 圆底应为 ${hex(expectedFill)}，实际 ${hex(sampledFill)}",
            near(sampledFill, expectedFill),
        )
        assertTrue(
            "mode=$themeMode 问号圆点应为 ${hex(expectedInk)}，实际 ${hex(sampledDotInk)}",
            near(sampledDotInk, expectedInk),
        )
    }

    @Test
    fun lightAndDarkModesUseAccentTonalFillAndGlyphInk() {
        verifyPalette(1)
        verifyPalette(2)
    }
}
