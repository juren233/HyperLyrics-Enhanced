/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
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
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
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
 * 正在播放的长句在小岛示意图里和真机一样：字号不变（与全岛滚动的字一样高），放不下的一端裁断并渐隐，
 * 不缩小字号把整句塞进去。覆盖「单侧滚动」、下一句位置「第二行」「右侧」、下首歌曲信息预览「不显示」。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IslandLongLyricCutPixelTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private var controller: ActivityController<ComponentActivity>? = null

    @Before
    fun needsResources() {
        // 示意图里的示例文字是字符串资源，要带 -PhleTestResources 才读得到（CI 带着跑）；本地不带时跳过。
        assumeTrue(runCatching { RuntimeEnvironment.getApplication().getString(R.string.sample_island_lyric) }.isSuccess)
    }

    @After
    fun tearDown() {
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
    }

    // 只有大写 H：墨迹高度就是大写字母高，没有降部；竖笔多，裁断处一眼看得出是否渐隐。
    private val longLine = List(10) { "HHHH" }.joinToString(" ")

    private fun snapshot() = NowPlayingSnapshot(
        packageName = "com.example.island.cut",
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

    private fun render(content: @Composable (Modifier) -> Unit): Island {
        val activityController = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller = activityController
        val activity = activityController.get()
        var bounds = Rect.Zero
        activity.setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(LocalNowPlayingOverride provides NowPlayingOverride(snapshot())) {
                    CompositionLocalProvider(LocalIslandLiveSong provides rememberIslandLiveSong()) {
                        // 黑底：胶囊外也是黑的，亮的只有文字。
                        Box(Modifier.background(Color.Black)) {
                            content(Modifier.width(140.dp).onGloballyPositioned { bounds = it.boundsInWindow() })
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

    /** 挖孔右侧（[fromY]..[toY] 为岛高的比例）的文字：墨迹高度（像素）、最亮处，以及最右几列墨迹的亮度。 */
    private class Ink(val height: Int, val peak: Int, val tailPeak: Int)

    private fun Island.rightInk(fromY: Float = 0f, toY: Float = 1f): Ink {
        val left = (bounds.left + bounds.width * 0.58f).toInt()
        val right = bounds.right.toInt() - 1
        val top = (bounds.top + bounds.height * fromY).toInt()
        val bottom = (bounds.top + bounds.height * toY).toInt() - 1
        val columnPeak = IntArray(right - left + 1)
        var firstRow = -1
        var lastRow = -1
        for (y in top..bottom) {
            var rowHasInk = false
            for (x in left..right) {
                val l = luminance(pixels.getPixel(x, y))
                if (l > columnPeak[x - left]) columnPeak[x - left] = l
                if (l > INK) rowHasInk = true
            }
            if (rowHasInk) {
                if (firstRow < 0) firstRow = y
                lastRow = y
            }
        }
        val lastInkColumn = columnPeak.indexOfLast { it > INK }
        assertTrue("挖孔右侧应有文字", lastInkColumn >= 0 && firstRow >= 0)
        val tail = columnPeak.slice(maxOf(0, lastInkColumn - TAIL_COLUMNS + 1)..lastInkColumn)
        return Ink(lastRow - firstRow + 1, columnPeak.max(), tail.max())
    }

    /** 全岛滚动的长句是正常字号（右端裁断渐隐），拿它的字高当标准。 */
    private fun referenceHeight(): Int =
        render { LyricModeSchematic(RootConstants.HOOK_LYRIC_MODE_FULL_ISLAND, it) }.rightInk().height
            .also { tearDown() }

    private fun assertCutAndFaded(name: String, ink: Ink, reference: Int) {
        assertTrue("$name：长句应与全岛滚动同样字高 $reference px，实际 ${ink.height} px（被缩字了）", abs(ink.height - reference) <= 1)
        assertTrue(
            "$name：右端应渐隐，最右几列亮度 ${ink.tailPeak} 应明显低于文字最亮处 ${ink.peak}",
            ink.tailPeak < ink.peak * 0.6f,
        )
    }

    @Test
    fun singleSideLongLyricKeepsItsSizeAndFadesAtTheEnd() {
        val reference = referenceHeight()
        val ink = render { LyricModeSchematic(RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE, it) }.rightInk()
        assertCutAndFaded("单侧滚动", ink, reference)
    }

    @Test
    fun secondLineLongLyricKeepsItsSizeAndFadesAtTheEnd() {
        val reference = referenceHeight()
        // 上面一行是当前句，和全岛滚动同字号；只看岛的上半部分。
        val ink = render { NextLyricPositionSchematic(IslandNextLineMode.SECOND_LINE, it) }.rightInk(toY = 0.52f)
        assertCutAndFaded("下一句位置「第二行」", ink, reference)
    }

    @Test
    fun nextLineOnRightKeepsItsSizeAndFadesAtTheEnd() {
        val reference = referenceHeight()
        val ink = render { NextLyricPositionSchematic(IslandNextLineMode.RIGHT, it) }.rightInk()
        assertCutAndFaded("下一句位置「右侧」", ink, reference)
    }

    @Test
    fun nextSongPreviewOffKeepsLyricSizeAndFadesAtTheEnd() {
        val reference = referenceHeight()
        val ink = render { NextSongPreviewSchematic(RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_NONE, it) }.rightInk()
        assertCutAndFaded("下首歌曲信息预览「不显示」", ink, reference)
    }

    private companion object {
        const val INK = 60
        const val TAIL_COLUMNS = 3
    }
}
