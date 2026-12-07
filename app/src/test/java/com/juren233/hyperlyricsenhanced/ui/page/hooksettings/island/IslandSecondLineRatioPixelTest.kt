/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.IslandNextLineMode
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.media.NowPlayingSnapshot
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.WindowScreenshot
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.LocalNowPlayingOverride
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.NowPlayingOverride
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import java.time.Duration
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 下一句位置「第二行」的第二行字号和真机同一来源：主句字号乘「多行模式下文字大小比例」
 *（[RootConstants.KEY_HOOK_TEXT_SIZE_RATIO]，默认 0.7），不是写死的倍数。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IslandSecondLineRatioPixelTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private var controller: ActivityController<ComponentActivity>? = null

    @After
    fun tearDown() {
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
    }

    // 只有大写 H：墨迹高度就是大写字母高。两句都放不下，挖孔右侧上下两行都有字。
    private val longLine = List(10) { "HHHH" }.joinToString(" ")

    private fun snapshot() = NowPlayingSnapshot(
        packageName = "com.example.island.ratio",
        isPlaying = true,
        title = "T",
        artist = "A",
        lyric = longLine,
        translation = "",
        roma = "",
        nextLyric = longLine,
        coverKey = "",
    )

    private class Island(val pixels: Bitmap, val bounds: Rect)

    /** [ratio] 为 null 时不提供比例，示意图用默认值。 */
    private fun renderSecondLine(ratio: Float?): Island {
        // 示意图里的示例文字是字符串资源，要带 -PhleTestResources 才读得到（CI 带着跑）；本地不带时跳过。
        assumeTrue(runCatching { RuntimeEnvironment.getApplication().getString(R.string.sample_island_lyric) }.isSuccess)
        val activityController = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller = activityController
        val activity = activityController.get()
        var bounds = Rect.Zero
        activity.setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(LocalNowPlayingOverride provides NowPlayingOverride(snapshot())) {
                    CompositionLocalProvider(LocalIslandLiveSong provides rememberIslandLiveSong()) {
                        Box(Modifier.background(Color.Black)) {
                            val island = Modifier.width(140.dp).onGloballyPositioned { bounds = it.boundsInWindow() }
                            if (ratio == null) {
                                NextLyricPositionSchematic(IslandNextLineMode.SECOND_LINE, island)
                            } else {
                                CompositionLocalProvider(LocalIslandSecondLineRatio provides ratio) {
                                    NextLyricPositionSchematic(IslandNextLineMode.SECOND_LINE, island)
                                }
                            }
                        }
                    }
                }
            }
        }
        repeat(5) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            compose.waitForIdle()
        }
        return Island(WindowScreenshot.capture(activity), bounds)
    }

    private fun luminance(color: Int) =
        (AndroidColor.red(color) * 299 + AndroidColor.green(color) * 587 + AndroidColor.blue(color) * 114) / 1000

    /** 挖孔右侧、岛高 [fromY]..[toY] 范围内文字的墨迹高度（像素）。 */
    private fun Island.inkHeight(fromY: Float, toY: Float): Int {
        val left = (bounds.left + bounds.width * 0.58f).toInt()
        val right = bounds.right.toInt() - 1
        val top = (bounds.top + bounds.height * fromY).toInt()
        val bottom = (bounds.top + bounds.height * toY).toInt() - 1
        val rows = (top..bottom).filter { y -> (left..right).any { x -> luminance(pixels.getPixel(x, y)) > INK } }
        assertTrue("挖孔右侧 $fromY..$toY 应有文字", rows.isNotEmpty())
        return rows.last() - rows.first() + 1
    }

    private fun assertSecondLineFollows(ratio: Float, island: Island) {
        val upper = island.inkHeight(0f, SPLIT_Y)
        val lower = island.inkHeight(SPLIT_Y, 1f)
        val expected = upper * ratio
        assertTrue(
            "第二行字高应是第一行 $upper px 的 $ratio 倍（约 $expected px），实际 $lower px",
            abs(lower - expected) <= TOLERANCE_PX,
        )
    }

    @Test
    fun secondLineUsesDefaultRatioOfSevenTenths() {
        assertSecondLineFollows(RootConstants.DEFAULT_HOOK_TEXT_SIZE_RATIO, renderSecondLine(null))
    }

    @Test
    fun secondLineFollowsFullRatio() {
        assertSecondLineFollows(1f, renderSecondLine(1f))
    }

    @Test
    fun secondLineFollowsHalfRatio() {
        assertSecondLineFollows(0.5f, renderSecondLine(0.5f))
    }

    @Test
    fun ratioIsReadFromTheSameKeyAsTheIsland() {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("island_ratio_test", Context.MODE_PRIVATE)
        assertEquals(RootConstants.DEFAULT_HOOK_TEXT_SIZE_RATIO, readIslandSecondLineRatio(prefs), 0f)
        prefs.edit { putFloat(RootConstants.KEY_HOOK_TEXT_SIZE_RATIO, 0.55f) }
        assertEquals(0.55f, readIslandSecondLineRatio(prefs), 0f)
        // 备份恢复会把 1.0 写成整数 1，读取仍要得到 1.0。
        prefs.edit { putInt(RootConstants.KEY_HOOK_TEXT_SIZE_RATIO, 1) }
        assertEquals(1f, readIslandSecondLineRatio(prefs), 0f)
    }

    private companion object {
        const val INK = 60
        const val SPLIT_Y = 0.52f
        const val TOLERANCE_PX = 1.5f
    }
}
