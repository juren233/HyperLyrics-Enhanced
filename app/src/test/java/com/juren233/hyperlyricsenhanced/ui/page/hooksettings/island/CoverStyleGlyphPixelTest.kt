/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.WindowScreenshot
import com.juren233.hyperlyricsenhanced.ui.utils.LicenseProvider
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 封面样式图形的像素校验：旋转圆形去掉箭头并实时连续旋转、渐变封面左圆角贴边并向右扩散透明渐隐（无黑底）、音符居中与主题色。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CoverStyleGlyphPixelTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private var controller: ActivityController<ComponentActivity>? = null

    @After
    fun tearDown() {
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
        assertNull("Compose 主线程调度器还有没跑的任务", ComposeMainDispatcher.pendingWork())
    }

    /** 一个图形的截图：坐标默认用高度对应的 24 单位格子，支持按宽高比例取样。 */
    private class Glyph(
        private val screen: Bitmap,
        val bounds: Rect,
        val primary: Int,
        val background: Int,
    ) {
        private val unit = bounds.height / 24f

        fun pixel(x: Float, y: Float): Int =
            screen.getPixel((bounds.left + x * unit).toInt(), (bounds.top + y * unit).toInt())

        fun fractionPixel(fx: Float, fy: Float): Int =
            screen.getPixel((bounds.left + bounds.width * fx).toInt(), (bounds.top + bounds.height * fy).toInt())

        /** 覆盖过半的主题色像素。 */
        fun isSolid(color: Int): Boolean = distance(color, primary) < distance(color, background)

        /** 明显不同于背景的图形像素（用于同时包含示例封面与主题色图形的包围盒计算）。 */
        fun isInk(color: Int): Boolean = distance(color, background) > 24

        /** 所有满足 [ink] 的像素的包围盒（格子坐标）；取样范围比格子略大。 */
        fun inkBounds(ink: (Int) -> Boolean): Rect {
            var left = Float.MAX_VALUE
            var top = Float.MAX_VALUE
            var right = -Float.MAX_VALUE
            var bottom = -Float.MAX_VALUE
            for (px in (bounds.left - unit).toInt()..(bounds.right + unit).toInt()) {
                for (py in (bounds.top - unit).toInt()..(bounds.bottom + unit).toInt()) {
                    if (!ink(screen.getPixel(px, py))) continue
                    left = minOf(left, (px - bounds.left) / unit)
                    top = minOf(top, (py - bounds.top) / unit)
                    right = maxOf(right, (px + 1 - bounds.left) / unit)
                    bottom = maxOf(bottom, (py + 1 - bounds.top) / unit)
                }
            }
            return Rect(left, top, right, bottom)
        }

        private fun distance(a: Int, b: Int): Int = CHANNELS.sumOf { abs(it(a) - it(b)) }
    }

    private fun render(themeMode: Int): Map<Int, Glyph> {
        val activityController = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller = activityController
        val activity = activityController.get()
        val bounds = mutableMapOf<Int, Rect>()
        var primary = Color.Unspecified
        var background = Color.Unspecified
        activity.setContent {
            MiuixTheme(controller = ThemeUtils.themeController(themeMode, 0)) {
                primary = MiuixTheme.colorScheme.primary
                background = MiuixTheme.colorScheme.surfaceContainer
                Column(Modifier.background(background)) {
                    STYLES.forEach { style ->
                        // 四周留白：包围盒取样会比图形格子略大一圈。
                        Box(Modifier.background(background).padding(8.dp)) {
                            CoverStyleGlyph(style, Modifier.onGloballyPositioned { bounds[style] = it.boundsInWindow() })
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        val screen = WindowScreenshot.capture(activity)
        return STYLES.associateWith { Glyph(screen, bounds.getValue(it), primary.toArgb(), background.toArgb()) }
    }

    @Test
    fun rotatingCircle_hasNoArrow_andMatchesCircleGeometry() {
        val glyphs = render(themeMode = 1)
        val circle = glyphs.getValue(RootConstants.ISLAND_ALBUM_COVER_STYLE_CIRCLE).inkBounds { it ->
            glyphs.getValue(RootConstants.ISLAND_ALBUM_COVER_STYLE_CIRCLE).isInk(it)
        }
        val rotating = glyphs.getValue(RootConstants.ISLAND_ALBUM_COVER_STYLE_ROTATING_CIRCLE)
        val rotatingInk = rotating.inkBounds(rotating::isInk)
        assertEquals("旋转圆形应居中且无外侧箭头：$rotatingInk", 12f, rotatingInk.center.x, 0.35f)
        assertEquals("旋转圆形应居中且无外侧箭头：$rotatingInk", 12f, rotatingInk.center.y, 0.35f)
        assertEquals("旋转圆形宽应与静止圆形一致：$rotatingInk vs $circle", circle.width, rotatingInk.width, 0.4f)
        assertEquals("旋转圆形高应与静止圆形一致：$rotatingInk vs $circle", circle.height, rotatingInk.height, 0.4f)
        // 原箭头所在右上角外侧不应有像素。
        assertTrue("右上角外侧不应保留箭头", !rotating.isInk(rotating.pixel(21.5f, 6.0f)))
    }

    @Test
    fun rotatingCircle_rotatesContinuouslyOverTime() {
        compose.mainClock.autoAdvance = false
        val activityController = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller = activityController
        val activity = activityController.get()
        var bounds = Rect.Zero
        var primary = Color.Unspecified
        var background = Color.Unspecified
        activity.setContent {
            MiuixTheme(controller = ThemeUtils.themeController(1, 0)) {
                primary = MiuixTheme.colorScheme.primary
                background = MiuixTheme.colorScheme.surfaceContainer
                Box(Modifier.background(background).padding(8.dp)) {
                    CoverStyleGlyph(
                        RootConstants.ISLAND_ALBUM_COVER_STYLE_ROTATING_CIRCLE,
                        Modifier.onGloballyPositioned { bounds = it.boundsInWindow() },
                    )
                }
            }
        }
        compose.waitForIdle()
        val atZero = Glyph(WindowScreenshot.capture(activity), bounds, primary.toArgb(), background.toArgb())
        val zeroTop = atZero.pixel(12f, 5.8f)
        assertTrue("0s 时上方应是日落橙色天空：#${Integer.toHexString(zeroTop)}",
            android.graphics.Color.red(zeroTop) > 220 && android.graphics.Color.blue(zeroTop) < 140)

        // 20s 一圈：5s 后顺时针转 90°，天空转向右侧、海面转向左侧。
        compose.mainClock.advanceTimeBy(5_000L)
        compose.waitForIdle()
        val atQuarter = Glyph(WindowScreenshot.capture(activity), bounds, primary.toArgb(), background.toArgb())
        val quarterRight = atQuarter.pixel(18.2f, 12f)
        val quarterLeft = atQuarter.pixel(5.8f, 12f)
        assertTrue("5s 后右侧应转成日落橙色天空：#${Integer.toHexString(quarterRight)}",
            android.graphics.Color.red(quarterRight) > 220 && android.graphics.Color.blue(quarterRight) < 140)
        assertTrue("5s 后左侧应转成蓝色海面：#${Integer.toHexString(quarterLeft)}",
            android.graphics.Color.blue(quarterLeft) > android.graphics.Color.red(quarterLeft) + 80)
    }

    @Test
    fun appIconNote_isCenteredAndThirteenUnitsTall() {
        val glyph = render(themeMode = 1).getValue(RootConstants.ISLAND_ALBUM_COVER_STYLE_APP_ICON)
        val note = glyph.inkBounds(glyph::isSolid)
        assertEquals("音符水平居中：$note", 12f, note.center.x, 0.3f)
        assertEquals("音符垂直居中：$note", 12f, note.center.y, 0.3f)
        assertEquals("音符高 13：$note", 13f, note.height, 0.5f)
    }

    @Test
    fun stylesRenderSampleCoversAndRealGradientEffect_inLightTheme() = assertGlyphColors(themeMode = 1)

    @Test
    fun stylesRenderSampleCoversAndRealGradientEffect_inDarkTheme() = assertGlyphColors(themeMode = 2)

    private fun assertGlyphColors(themeMode: Int) {
        val glyphs = render(themeMode)
        listOf(
            RootConstants.ISLAND_ALBUM_COVER_STYLE_DEFAULT,
            RootConstants.ISLAND_ALBUM_COVER_STYLE_CIRCLE,
            RootConstants.ISLAND_ALBUM_COVER_STYLE_ROTATING_CIRCLE,
        ).forEach { style ->
            val glyph = glyphs.getValue(style)
            val sky = glyph.pixel(12f, 5.8f)
            assertTrue("样式 $style 上半应是日落橙色天空：#${Integer.toHexString(sky)}",
                android.graphics.Color.red(sky) > 220 && android.graphics.Color.blue(sky) < 140)
            assertColor(
                "样式 $style 太阳应与示例封面一致",
                IslandSampleCover.Sun.toArgb(),
                glyph.pixel(12f, 12.3f),
                tolerance = 6,
            )
            val sea = glyph.pixel(8.0f, 16.5f)
            assertTrue("样式 $style 下半应是蓝色海面：#${Integer.toHexString(sea)}",
                android.graphics.Color.blue(sea) > android.graphics.Color.red(sea) + 80)
        }

        // 方角与圆形的裁切差异：对角线距中心 √(6.4²+6.4²)≈9.05 > 圆半径 7.6，仍在 squircle 内。
        assertTrue(
            "默认方形封面斜角应保留封面像素",
            glyphs.getValue(RootConstants.ISLAND_ALBUM_COVER_STYLE_DEFAULT).let { it.isInk(it.pixel(5.6f, 5.6f)) },
        )
        assertTrue(
            "圆形封面斜角应裁成背景",
            !glyphs.getValue(RootConstants.ISLAND_ALBUM_COVER_STYLE_CIRCLE).let { it.isInk(it.pixel(5.6f, 5.6f)) },
        )

        // 渐变封面：无黑底，左圆角贴边嵌入示例封面，向右垂直扩散并渐隐至背景。
        val gradient = glyphs.getValue(RootConstants.ISLAND_ALBUM_COVER_STYLE_GRADIENT)
        assertTrue("渐变封面区域外应保持页面底色", !gradient.isInk(gradient.fractionPixel(0.50f, 0.08f)))
        assertTrue("渐变封面左上圆角外应保持页面底色", !gradient.isInk(gradient.fractionPixel(0.03f, 0.20f)))
        val gradSky = gradient.fractionPixel(0.27f, 0.29f)
        assertTrue("渐变封面左端上方应是日落橙色天空：#${Integer.toHexString(gradSky)}",
            android.graphics.Color.red(gradSky) > 220 && android.graphics.Color.blue(gradSky) < 140)
        assertColor(
            "渐变封面左端太阳应与示例封面一致",
            IslandSampleCover.Sun.toArgb(),
            gradient.fractionPixel(0.27f, 0.51f),
            tolerance = 8,
        )
        val gradSea = gradient.fractionPixel(0.27f, 0.74f)
        assertTrue("渐变封面左端下方应是蓝色海面：#${Integer.toHexString(gradSea)}",
            android.graphics.Color.blue(gradSea) > android.graphics.Color.red(gradSea) + 80)

        val diffusedUpper = gradient.fractionPixel(0.65f, 0.34f)
        val diffusedLower = gradient.fractionPixel(0.65f, 0.66f)
        assertTrue("渐变封面右缘上方应保留扩散橙色过渡且不叠黑底：#${Integer.toHexString(diffusedUpper)}",
            gradient.isInk(diffusedUpper) && android.graphics.Color.red(diffusedUpper) > android.graphics.Color.blue(diffusedUpper) + 25)
        assertTrue("渐变封面右缘下方应保留扩散蓝色过渡且不叠黑底：#${Integer.toHexString(diffusedLower)}",
            gradient.isInk(diffusedLower) && android.graphics.Color.blue(diffusedLower) > android.graphics.Color.red(diffusedLower) + 20)
        assertColor(
            "渐变封面最右端应渐隐回页面底色（无黑底）",
            gradient.background,
            gradient.fractionPixel(0.98f, 0.50f),
            tolerance = 8,
        )

        // 应用图标仍使用主题色。
        val appIcon = glyphs.getValue(RootConstants.ISLAND_ALBUM_COVER_STYLE_APP_ICON)
        assertColor(
            "应用图标音符应是主题色 #${Integer.toHexString(appIcon.primary)}",
            appIcon.primary,
            appIcon.pixel(12.87f, 12f),
            tolerance = 4,
        )
    }

    private fun assertColor(message: String, expected: Int, actual: Int, tolerance: Int) {
        CHANNELS.forEach { channel ->
            assertTrue(
                "$message：期望 #${Integer.toHexString(expected)} 实际 #${Integer.toHexString(actual)}",
                abs(channel(expected) - channel(actual)) <= tolerance,
            )
        }
    }

    @Test
    fun musicNoteSource_isListedOnTheLicensesPage() {
        assertTrue(LicenseProvider.getLicenses().any { it.name == "Material Symbols" })
    }

    private companion object {
        val STYLES = listOf(
            RootConstants.ISLAND_ALBUM_COVER_STYLE_DEFAULT,
            RootConstants.ISLAND_ALBUM_COVER_STYLE_CIRCLE,
            RootConstants.ISLAND_ALBUM_COVER_STYLE_ROTATING_CIRCLE,
            RootConstants.ISLAND_ALBUM_COVER_STYLE_GRADIENT,
            RootConstants.ISLAND_ALBUM_COVER_STYLE_APP_ICON,
        )
        val CHANNELS: List<(Int) -> Int> =
            listOf(android.graphics.Color::red, android.graphics.Color::green, android.graphics.Color::blue)
    }
}
