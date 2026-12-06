/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import com.juren233.hyperlyricsenhanced.common.IslandSystemColors
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.color.PerceptualGradient
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.WindowScreenshot
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 光效颜色的像素校验：进度轨道发光线跟随所选颜色，「自定义」色板是环形彩色渐变。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GlowColorPixelTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private var controller: ActivityController<ComponentActivity>? = null

    @After
    fun tearDown() {
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
        assertNull("Compose 主线程调度器还有没跑的任务", ComposeMainDispatcher.pendingWork())
    }

    private class Shot(private val screen: Bitmap, private val bounds: Map<String, Rect>) {
        /** [key] 那个图形里按视口坐标 (x, y)（视口宽 [viewWidth]）取像素。 */
        fun pixel(key: String, x: Float, y: Float, viewWidth: Float): Int {
            val box = bounds.getValue(key)
            val unit = box.width / viewWidth
            return screen.getPixel((box.left + x * unit).toInt(), (box.top + y * unit).toInt())
        }
    }

    private fun render(items: List<Pair<String, @Composable (Modifier) -> Unit>>): Shot {
        val activityController = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller = activityController
        val activity = activityController.get()
        val bounds = mutableMapOf<String, Rect>()
        activity.setContent {
            MiuixTheme(controller = ThemeUtils.themeController(1, 0)) {
                Column(Modifier.background(MiuixTheme.colorScheme.surfaceContainer)) {
                    items.forEach { (key, draw) ->
                        Box(Modifier.padding(2.dp)) {
                            draw(Modifier.onGloballyPositioned { bounds[key] = it.boundsInWindow() })
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        return Shot(WindowScreenshot.capture(activity), bounds)
    }

    private fun assertColor(message: String, expected: Color, actual: Int, tolerance: Int) {
        val argb = expected.toArgb()
        CHANNELS.forEach { channel ->
            assertTrue(
                "$message：期望 #${Integer.toHexString(argb)} 实际 #${Integer.toHexString(actual)}",
                abs(channel(argb) - channel(actual)) <= tolerance,
            )
        }
    }

    private fun track(key: String, style: Int, mode: Int): Pair<String, @Composable (Modifier) -> Unit> =
        key to @Composable { modifier: Modifier -> GlowTrackSchematic(style, glowColors(mode, CUSTOM), modifier) }

    @Test
    fun trackGlow_takesTheSelectedSolidColor() {
        val monet = Color(RuntimeEnvironment.getApplication().getColor(android.R.color.system_accent1_200))
        val expected = mapOf(
            RootConstants.ISLAND_PROGRESS_COLOR_MODE_SYSTEM_BLUE to Color(IslandSystemColors.PROGRESS_BLUE),
            RootConstants.ISLAND_PROGRESS_COLOR_MODE_MONET to monet,
            RootConstants.ISLAND_PROGRESS_COLOR_MODE_COVER to IslandSampleCover.Primary,
            RootConstants.ISLAND_PROGRESS_COLOR_MODE_CUSTOM to Color(CUSTOM),
        )
        val shot = render(expected.keys.map { track("$it", RootConstants.ISLAND_PROGRESS_STYLE_TOP_CLOCKWISE, it) })
        expected.forEach { (mode, color) ->
            // 发光线在上边右段与箭头上翼各取一点。
            assertColor("模式 $mode 的发光线", color, shot.pixel("$mode", 44f, 3f, TRACK_WIDTH), 2)
            assertColor("模式 $mode 的箭头", color, shot.pixel("$mode", 36.2f, 15.6f, TRACK_WIDTH), 12)
            assertColor("起点圆点保持白色", Color.White, shot.pixel("$mode", 29f, 3f, TRACK_WIDTH), 2)
        }
    }

    @Test
    fun coverGradientTrack_runsLeftToRightForAllEightStyles() {
        // 每种轨道取发光线上的点；同一横坐标的上下两支颜色应相同。
        val samples = mapOf(
            RootConstants.ISLAND_PROGRESS_STYLE_TOP_CLOCKWISE to listOf(Offset(44f, 3f), Offset(36.2f, 15.6f)),
            RootConstants.ISLAND_PROGRESS_STYLE_RIGHT_CLOCKWISE to listOf(Offset(30f, 17f), Offset(45f, 17f)),
            RootConstants.ISLAND_PROGRESS_STYLE_BOTTOM_CLOCKWISE to listOf(Offset(15f, 17f), Offset(22f, 17f)),
            RootConstants.ISLAND_PROGRESS_STYLE_LEFT_CLOCKWISE to listOf(Offset(15f, 3f), Offset(35f, 3f)),
            RootConstants.ISLAND_PROGRESS_STYLE_LEFT_BIDIRECTIONAL to listOf(Offset(22f, 3f), Offset(22f, 17f)),
            RootConstants.ISLAND_PROGRESS_STYLE_TOP_BIDIRECTIONAL to listOf(Offset(14f, 3f), Offset(44f, 3f)),
            RootConstants.ISLAND_PROGRESS_STYLE_BOTTOM_BIDIRECTIONAL to listOf(Offset(14f, 17f), Offset(44f, 17f)),
            RootConstants.ISLAND_PROGRESS_STYLE_RIGHT_BIDIRECTIONAL to listOf(Offset(36f, 3f), Offset(36f, 17f)),
        )
        val shot = render(
            samples.keys.map { track("$it", it, RootConstants.ISLAND_PROGRESS_COLOR_MODE_COVER_GRADIENT) },
        )
        val anchors = PerceptualGradient
            .threeColorAnchors(IslandSampleCover.Primary.toArgb(), IslandSampleCover.Secondary.toArgb())
            .map(::Color)
        samples.forEach { (style, points) ->
            points.forEach { point ->
                // 胶囊从 x=3 到 x=55，与真实封面渐变色一样使用 PerceptualGradient 的三锚点线性插值。
                val color = threeStopSrgbMix(anchors, (point.x - 3f) / 52f)
                assertColor("轨道 $style 在 $point", color, shot.pixel("$style", point.x, point.y, TRACK_WIDTH), 10)
            }
        }
    }

    @Test
    fun coverGradientSwatch_usesPerceptualMidpointWithoutMuddyGray() {
        val shot = render(
            listOf(
                "cover_gradient" to @Composable { modifier: Modifier ->
                    GlowColorSwatchDot(RootConstants.ISLAND_PROGRESS_COLOR_MODE_COVER_GRADIENT, modifier)
                },
            ),
        )
        val anchors = PerceptualGradient
            .threeColorAnchors(IslandSampleCover.Primary.toArgb(), IslandSampleCover.Secondary.toArgb())
            .map(::Color)
        val centerPixel = shot.pixel("cover_gradient", 13f, 13f, 26f)
        assertColor("封面渐变色色板中心应为 OKLCH 中点", anchors[1], centerPixel, 6)
        assertTrue(
            "色板中心彩度不应发灰发脏：#${Integer.toHexString(centerPixel)}",
            PerceptualGradient.oklchChroma(centerPixel) >= 0.12,
        )
    }

    private fun threeStopSrgbMix(anchors: List<Color>, fraction: Float): Color {
        val t = fraction.coerceIn(0f, 1f)
        return if (t <= 0.5f) {
            srgbMix(anchors[0], anchors[1], t * 2f)
        } else {
            srgbMix(anchors[1], anchors[2], (t - 0.5f) * 2f)
        }
    }

    private fun srgbMix(from: Color, to: Color, fraction: Float) = Color(
        red = from.red + (to.red - from.red) * fraction,
        green = from.green + (to.green - from.green) * fraction,
        blue = from.blue + (to.blue - from.blue) * fraction,
    )

    @Test
    fun customSwatch_isABrightRingFrom200DegreesWithoutOverlay() {
        val shot = render(
            listOf(
                "custom" to @Composable { modifier: Modifier ->
                    GlowColorSwatchDot(RootConstants.ISLAND_PROGRESS_COLOR_MODE_CUSTOM, modifier)
                },
            ),
        )
        val ring = listOf(0xFFFF6B7A, 0xFFFFA94D, 0xFFFFD43B, 0xFF69DB7C, 0xFF4DABF7, 0xFF748FFC, 0xFFB197FC, 0xFFF783AC)
        ring.forEachIndexed { index, argb ->
            // 角度按顶部起顺时针；靠中心与靠边缘颜色一致，说明没有中心提亮或中心点。
            val radians = Math.toRadians(200.0 + index * 45.0)
            listOf(5f, 11f).forEach { radius ->
                val x = 13f + radius * sin(radians).toFloat()
                val y = 13f - radius * cos(radians).toFloat()
                // 起点处首尾相接，两侧颜色变化方向不同，放宽一些。
                val tolerance = if (index == 0) 24 else 16
                assertColor("环形第 $index 色 半径 $radius", Color(argb), shot.pixel("custom", x, y, 26f), tolerance)
            }
        }
    }

    private companion object {
        const val TRACK_WIDTH = 58f
        const val CUSTOM = 0xFF22C55E.toInt()
        val CHANNELS: List<(Int) -> Int> =
            listOf(android.graphics.Color::red, android.graphics.Color::green, android.graphics.Color::blue)
    }
}
