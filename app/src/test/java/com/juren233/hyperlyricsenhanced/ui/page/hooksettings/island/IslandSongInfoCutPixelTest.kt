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
 * 正在播放的歌名、歌手在小岛示意图里和真机一样：字号固定（歌名与全岛滚动的字一样高），放不下的一端裁断并渐隐，
 * 不缩小字号塞进去。覆盖「单侧滚动」、无词状态「保持现状」「歌曲信息」。
 * 下首歌曲信息预览「切歌前全岛显示」「切歌前半岛显示」画真实的下一首，同样字号固定、裁断渐隐；
 * 播放器给不出下一首时画示例。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IslandSongInfoCutPixelTest {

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

    private fun snapshot(nextTitle: String = "", nextArtist: String = "") = NowPlayingSnapshot(
        packageName = "com.example.island.songinfo",
        isPlaying = true,
        title = longLine,
        artist = longLine,
        lyric = longLine,
        translation = "",
        roma = "",
        nextLyric = longLine,
        coverKey = "",
        nextSongTitle = nextTitle,
        nextSongArtist = nextArtist,
    )

    private class Island(val pixels: Bitmap, val bounds: Rect)

    private fun render(snapshot: NowPlayingSnapshot = snapshot(), content: @Composable (Modifier) -> Unit): Island {
        val activityController = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller = activityController
        val activity = activityController.get()
        var bounds = Rect.Zero
        activity.setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(LocalNowPlayingOverride provides NowPlayingOverride(snapshot)) {
                    CompositionLocalProvider(LocalIslandLiveSong provides rememberIslandLiveSong()) {
                        // 黑底：胶囊外也是黑的，亮的只有文字（和封面，量的范围避开封面）。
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

    /** 一块区域里的文字：墨迹高度（像素）、最亮处，以及最右几列墨迹的亮度。 */
    private class Ink(val height: Int, val peak: Int, val tailPeak: Int)

    /** [fromX]..[toX]、[fromY]..[toY] 都是岛宽、岛高的比例。 */
    private fun Island.ink(fromX: Float, toX: Float, fromY: Float, toY: Float, name: String): Ink {
        val left = (bounds.left + bounds.width * fromX).toInt()
        val right = (bounds.left + bounds.width * toX).toInt() - 1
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
        assertTrue("$name：应有文字", lastInkColumn >= 0 && firstRow >= 0)
        val tail = columnPeak.slice(maxOf(0, lastInkColumn - TAIL_COLUMNS + 1)..lastInkColumn)
        return Ink(lastRow - firstRow + 1, columnPeak.max(), tail.max())
    }

    // 挖孔左侧：封面右边到挖孔；挖孔右侧：挖孔到岛的右端。上一行、下一行以岛高一半为界。
    private fun Island.leftUpper(name: String) = ink(LEFT_FROM, LEFT_TO, 0f, ROW_SPLIT, name)
    private fun Island.leftLower(name: String) = ink(LEFT_FROM, LEFT_TO, ROW_SPLIT, 1f, name)
    private fun Island.rightUpper(name: String) = ink(RIGHT_FROM, 1f, 0f, ROW_SPLIT, name)
    private fun Island.rightLower(name: String) = ink(RIGHT_FROM, 1f, ROW_SPLIT, 1f, name)

    /** 全岛滚动的长句是正常字号（右端裁断渐隐），拿它的字高当歌名该有的字高。 */
    private fun referenceHeight(): Int =
        render { LyricModeSchematic(RootConstants.HOOK_LYRIC_MODE_FULL_ISLAND, it) }
            .ink(RIGHT_FROM, 1f, 0f, 1f, "全岛滚动").height
            .also { tearDown() }

    private fun assertFixedSize(name: String, ink: Ink, reference: Int) {
        assertTrue("$name：应与全岛滚动同样字高 $reference px，实际 ${ink.height} px（被缩字了）", abs(ink.height - reference) <= 1)
    }

    private fun assertFaded(name: String, ink: Ink) {
        assertTrue(
            "$name：放不下应裁断渐隐，最右几列亮度 ${ink.tailPeak} 应明显低于文字最亮处 ${ink.peak}",
            ink.tailPeak < ink.peak * FADED,
        )
    }

    @Test
    fun singleSideTitleAndArtistKeepTheirSizeAndFade() {
        val reference = referenceHeight()
        val island = render { LyricModeSchematic(RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE, it) }
        val title = island.leftUpper("单侧滚动 歌名")
        assertFixedSize("单侧滚动 歌名", title, reference)
        assertFaded("单侧滚动 歌名", title)
        assertFaded("单侧滚动 歌手", island.leftLower("单侧滚动 歌手"))
    }

    @Test
    fun pureMusicKeepTitleAndArtistKeepTheirSizeAndFade() {
        val reference = referenceHeight()
        val island = render { PureMusicModeSchematic(RootConstants.ISLAND_PURE_MUSIC_MODE_KEEP, it) }
        val title = island.leftUpper("无词状态「保持现状」 歌名")
        assertFixedSize("无词状态「保持现状」 歌名", title, reference)
        assertFaded("无词状态「保持现状」 歌名", title)
        assertFaded("无词状态「保持现状」 歌手", island.leftLower("无词状态「保持现状」 歌手"))
    }

    @Test
    fun pureMusicSongInfoTitleAndArtistKeepTheirSizeAndFade() {
        val reference = referenceHeight()
        val island = render { PureMusicModeSchematic(RootConstants.ISLAND_PURE_MUSIC_MODE_SONG_INFO, it) }
        val title = island.rightUpper("无词状态「歌曲信息」 歌名")
        assertFixedSize("无词状态「歌曲信息」 歌名", title, reference)
        assertFaded("无词状态「歌曲信息」 歌名", title)
        assertFaded("无词状态「歌曲信息」 歌手", island.rightLower("无词状态「歌曲信息」 歌手"))
    }

    @Test
    fun fullNextSongPreviewShowsTheRealNextSong() {
        val reference = referenceHeight()
        val island = render(snapshot(nextTitle = longLine, nextArtist = longLine)) {
            NextSongPreviewSchematic(RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_FULL, it)
        }
        val title = island.rightUpper("切歌前全岛显示 下一首歌名")
        assertFixedSize("切歌前全岛显示 下一首歌名", title, reference)
        assertFaded("切歌前全岛显示 下一首歌名", title)
        assertFaded("切歌前全岛显示 下一首歌手", island.rightLower("切歌前全岛显示 下一首歌手"))
    }

    @Test
    fun halfNextSongPreviewShowsTheRealNextSong() {
        val reference = referenceHeight()
        val island = render(snapshot(nextTitle = longLine, nextArtist = longLine)) {
            NextSongPreviewSchematic(RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_HALF, it)
        }
        val info = island.rightUpper("切歌前半岛显示 下一首「歌名-歌手」")
        assertFixedSize("切歌前半岛显示 下一首「歌名-歌手」", info, reference)
        assertFaded("切歌前半岛显示 下一首「歌名-歌手」", info)
    }

    @Test
    fun nextSongPreviewFallsBackToTheSampleWithoutANextSong() {
        // 播放器给不出下一首：画写成放得下的示例，整行放下，不裁断。
        val island = render(snapshot()) {
            NextSongPreviewSchematic(RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_FULL, it)
        }
        val title = island.rightUpper("切歌前全岛显示 示例歌名")
        assertTrue(
            "没有下一首时应画放得下的示例，不应裁断渐隐（最右几列 ${title.tailPeak}，最亮处 ${title.peak}）",
            title.tailPeak >= title.peak * FADED,
        )
    }

    private companion object {
        const val INK = 60
        const val TAIL_COLUMNS = 3
        const val FADED = 0.6f
        const val LEFT_FROM = 0.25f
        const val LEFT_TO = 0.47f
        const val RIGHT_FROM = 0.58f
        const val ROW_SPLIT = 0.52f
    }
}
