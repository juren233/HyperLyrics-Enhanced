/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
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
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 「超级岛歌词」工作台的小岛示意图跟着当前播放走：封面位画当前封面，「应用图标」画当前播放器图标，
 * 「应用 logo」画系统界面推来的 logo（取不到时与岛上一样改画彩色应用图标），「封面色」色板用岛上同一条取色路径；
 * 没在播放时仍是示例内容。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IslandLivePreviewPixelTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private var controller: ActivityController<ComponentActivity>? = null

    @After
    fun tearDown() {
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
    }

    // 应用图标有进程级缓存，别的测试也用过 com.example.player，这里换个包名免得读到它们的图标。
    private val player = "com.example.island.player"
    private val coverColor = android.graphics.Color.rgb(32, 192, 96)
    private val iconColor = android.graphics.Color.rgb(229, 50, 45)

    private fun solid(size: Int, color: Int) =
        Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

    private fun snapshot(withLogo: Boolean) = NowPlayingSnapshot(
        packageName = player,
        isPlaying = true,
        title = "测试歌名",
        artist = "测试歌手",
        lyric = "测试歌词",
        translation = "",
        roma = "",
        nextLyric = "",
        coverKey = "$player#cover",
        cover = solid(128, coverColor),
        logoKey = "$player#logo",
        hasLogo = withLogo,
        logo = if (withLogo) solid(48, android.graphics.Color.WHITE) else null,
    )

    private class Shot(val screen: Bitmap, val bounds: Map<String, Rect>, val primary: Int, val density: Float) {
        /** [key] 那块图形里按 dp 偏移取一个像素。 */
        fun pixel(key: String, xDp: Float, yDp: Float): Int {
            val rect = bounds.getValue(key)
            return screen.getPixel((rect.left + xDp * density).toInt(), (rect.top + yDp * density).toInt())
        }
    }

    private fun render(nowPlaying: NowPlayingSnapshot?): Shot {
        val activityController = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller = activityController
        val activity = activityController.get()
        shadowOf(activity.packageManager).installPackage(
            PackageInfo().apply {
                packageName = player
                applicationInfo = ApplicationInfo().apply { packageName = player }
            },
        )
        shadowOf(activity.packageManager).setApplicationIcon(player, BitmapDrawable(activity.resources, solid(96, iconColor)))
        val bounds = mutableMapOf<String, Rect>()
        var primary = Color.Unspecified
        activity.setContent {
            ThemeUtils.MiuixThemeWrapper {
                primary = MiuixTheme.colorScheme.primary
                CompositionLocalProvider(LocalNowPlayingOverride provides NowPlayingOverride(nowPlaying)) {
                    CompositionLocalProvider(LocalIslandLiveSong provides rememberIslandLiveSong()) {
                        Column(Modifier.background(Color.Gray)) {
                            fun Modifier.track(key: String) = onGloballyPositioned { bounds[key] = it.boundsInWindow() }
                            Box(Modifier.padding(8.dp)) {
                                LyricModeSchematic(RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE, Modifier.width(104.dp).track("island"))
                            }
                            listOf(
                                RootConstants.ISLAND_ALBUM_COVER_STYLE_DEFAULT,
                                RootConstants.ISLAND_ALBUM_COVER_STYLE_APP_ICON,
                                RootConstants.ISLAND_ALBUM_COVER_STYLE_APP_LOGO,
                            ).forEach { style ->
                                Box(Modifier.padding(8.dp)) { CoverStyleGlyph(style, Modifier.track("style$style")) }
                            }
                            Box(Modifier.padding(8.dp)) {
                                GlowColorSwatchDot(RootConstants.ISLAND_PROGRESS_COLOR_MODE_COVER, Modifier.track("swatch"))
                            }
                        }
                    }
                }
            }
        }
        // 播放器图标在后台线程读出来。
        repeat(10) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            compose.waitForIdle()
            Thread.sleep(20)
        }
        return Shot(WindowScreenshot.capture(activity), bounds, primary.toArgb(), activity.resources.displayMetrics.density)
    }

    private fun near(expected: Int, actual: Int, tolerance: Int = 30): Boolean =
        abs(android.graphics.Color.red(expected) - android.graphics.Color.red(actual)) <= tolerance &&
            abs(android.graphics.Color.green(expected) - android.graphics.Color.green(actual)) <= tolerance &&
            abs(android.graphics.Color.blue(expected) - android.graphics.Color.blue(actual)) <= tolerance

    private fun hex(color: Int) = "#" + Integer.toHexString(color)

    /** 小岛封面中心：胶囊左侧 2dp 留白 + 封面左边距 6 + 封面一半 7（岛高 26 单位 = 26dp）。 */
    private fun Shot.islandCover() = pixel("island", 2f + 13f, 13f)

    /** 封面样式图形中心：38dp 画布、24 单位格子的正中。 */
    private fun Shot.styleCenter(style: Int) = pixel("style$style", 19f, 19f)

    @Test
    fun playingSongDrawsItsCoverIconLogoAndCoverColor() {
        val shot = render(snapshot(withLogo = true))

        assertTrue("小岛封面应是当前封面：${hex(shot.islandCover())}", near(coverColor, shot.islandCover()))
        val default = shot.styleCenter(RootConstants.ISLAND_ALBUM_COVER_STYLE_DEFAULT)
        assertTrue("「默认」应是当前封面：${hex(default)}", near(coverColor, default))
        val icon = shot.styleCenter(RootConstants.ISLAND_ALBUM_COVER_STYLE_APP_ICON)
        assertTrue("「应用图标」应是当前播放器图标：${hex(icon)}", near(iconColor, icon))
        val logo = shot.styleCenter(RootConstants.ISLAND_ALBUM_COVER_STYLE_APP_LOGO)
        assertTrue("「应用 logo」应是推来的单色 logo 染主题色：${hex(logo)}", near(shot.primary, logo))

        val expected = IslandLiveCoverColors.resolve(solid(128, coverColor), "$player#cover")!!.single
        val swatch = shot.pixel("swatch", 13f, 13f)
        assertTrue("「封面色」色板应是岛上从当前封面取的颜色 ${hex(expected)}：${hex(swatch)}", near(expected, swatch, 6))
    }

    @Test
    fun playerWithoutMonochromeLogoShowsItsAppIconLikeTheIsland() {
        val shot = render(snapshot(withLogo = false))

        val logo = shot.styleCenter(RootConstants.ISLAND_ALBUM_COVER_STYLE_APP_LOGO)
        assertTrue("取不到单色 logo 时应画彩色应用图标：${hex(logo)}", near(iconColor, logo))
    }

    @Test
    fun nothingPlayingKeepsTheSampleContent() {
        // 示例歌名、歌词是字符串资源，要带 -PhleTestResources 才读得到（CI 带着跑）；本地不带时跳过。
        assumeTrue(runCatching { RuntimeEnvironment.getApplication().getString(R.string.sample_island_song_title) }.isSuccess)
        val shot = render(nowPlaying = null)

        val sampleSky = IslandSampleCover.Primary.toArgb()
        // 示例封面上半是橙色天空：取封面上方 1/4 处。
        val islandSky = shot.pixel("island", 2f + 13f, 6f + 3.5f)
        assertTrue("没在播放时小岛封面应是示例封面：${hex(islandSky)}", near(sampleSky, islandSky, 60))
        val icon = shot.styleCenter(RootConstants.ISLAND_ALBUM_COVER_STYLE_APP_ICON)
        assertTrue("没在播放时「应用图标」不应画任何播放器图标：${hex(icon)}", !near(iconColor, icon))
        val swatch = shot.pixel("swatch", 13f, 13f)
        assertTrue("没在播放时「封面色」色板应是示例封面色：${hex(swatch)}", near(sampleSky, swatch, 6))
    }

    @Test
    fun lyricIsSplitAcrossThePunchHole() {
        assertEquals("测试" to "歌词", splitAcrossHole("测试歌词"))
        assertEquals("hello there" to "my friend", splitAcrossHole("hello there my friend"))
        assertEquals("啊" to "", splitAcrossHole("啊"))
        // 代理对（emoji）不能从中间拆开。
        val (left, right) = splitAcrossHole("a😀b")
        assertEquals("a😀b", left + right)
        assertTrue(!Character.isLowSurrogate(right.firstOrNull() ?: 'x'))
    }
}
