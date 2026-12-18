/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.aod

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.PrefsBridge
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.common.media.NowPlayingSnapshot
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.WindowScreenshot
import com.juren233.hyperlyricsenhanced.ui.navigation.LocalNavigator
import com.juren233.hyperlyricsenhanced.ui.navigation.Navigator
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.LocalNowPlayingOverride
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.NowPlayingOverride
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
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
import java.time.Duration
import kotlin.math.roundToInt

/**
 * Standby / 锁屏 AOD 预览逐字扫光多行累计进度像素测试（使用 -PhleTestResources 跑）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h2400dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AodWordSyncPreviewPixelTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private var controller: ActivityController<ComponentActivity>? = null

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        assumeTrue(runCatching { context.getString(R.string.title_aod_section_content) }.isSuccess)
        context.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE).edit(commit = true) {
            clear()
        }
        PrefsBridge.init(context)
    }

    @After
    fun tearDown() {
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
    }

    private fun renderAndCapture(nowPlaying: NowPlayingSnapshot, tag: String): Pair<Bitmap, Rect> {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller!!.get()
        activity.setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(
                    LocalNavigator provides Navigator(mutableListOf()),
                    LocalNowPlayingOverride provides NowPlayingOverride(nowPlaying),
                    LocalStandbyPreviewClockMillis provides { 1_700_000_000_000L },
                ) {
                    LockScreenAodSettingsPage()
                }
            }
        }
        repeat(4) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            compose.waitForIdle()
        }
        val bounds = compose.onNodeWithTag(tag, useUnmergedTree = true)
            .fetchSemanticsNode()
            .boundsInWindow
        return WindowScreenshot.capture(activity) to bounds
    }

    private fun maxLuminanceInRect(
        bitmap: Bitmap,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
    ): Int {
        var maxLum = 0
        val l = left.coerceIn(0, bitmap.width - 1)
        val r = right.coerceIn(l + 1, bitmap.width)
        val t = top.coerceIn(0, bitmap.height - 1)
        val b = bottom.coerceIn(t + 1, bitmap.height)
        for (y in t until b) {
            for (x in l until r) {
                val p = bitmap.getPixel(x, y)
                val lum = maxOf(AndroidColor.red(p), AndroidColor.green(p), AndroidColor.blue(p))
                if (lum > maxLum) maxLum = lum
            }
        }
        return maxLum
    }

    @Test
    fun `standby wrapped current lyric keeps first line left bright and second line left dimmed`() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE).edit(commit = true) {
            putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STYLE, RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY)
            putInt(
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ORIENTATION,
                RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE,
            )
        }
        // 使用黑色封面保持流光背景接近纯黑，避免亮色背景抬高暗态字形采样亮度；
        // 使用多段文本确保在 Standby 预览栏中稳定折成 3 行以上，末行完全处于 progress(0.5) 之后的暗态。
        val darkCover = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply {
            eraseColor(AndroidColor.BLACK)
        }
        val wrappedLyric = "MMMMMMMMMM MMMMMMMMMM MMMMMMMMMM MMMMMMMMMM MMMMMMMMMM MMMMMMMMMM MMMMMMMMMM"
        val snapshot = NowPlayingSnapshot(
            packageName = "com.example.player",
            isPlaying = true,
            title = "Wrapped Title",
            artist = "Artist",
            lyric = wrappedLyric,
            translation = "",
            roma = "",
            nextLyric = "",
            cover = darkCover,
            coverKey = "wrapped-cover-black",
        )
        val (screen, bounds) = renderAndCapture(snapshot, AOD_STANDBY_ACTIVE_MAIN_TEST_TAG)

        val w = bounds.width
        val h = bounds.height
        assertTrue("期望 Standby 换行当前句高度足够拆成多行: bounds=$bounds", h > 30f && w > 60f)

        // 第一行左半部分（y: 5%..30%, x: 5%..45%）处于已扫光亮态；
        // 最后一行左半部分（y: 70%..95%, x: 5%..45%）必须仍处于压暗态，绝不同步亮起。
        val topLeftLum = maxLuminanceInRect(
            bitmap = screen,
            left = (bounds.left + w * 0.05f).roundToInt(),
            top = (bounds.top + h * 0.05f).roundToInt(),
            right = (bounds.left + w * 0.45f).roundToInt(),
            bottom = (bounds.top + h * 0.30f).roundToInt(),
        )
        val bottomLeftLum = maxLuminanceInRect(
            bitmap = screen,
            left = (bounds.left + w * 0.05f).roundToInt(),
            top = (bounds.top + h * 0.70f).roundToInt(),
            right = (bounds.left + w * 0.45f).roundToInt(),
            bottom = (bounds.top + h * 0.95f).roundToInt(),
        )
        assertTrue(
            "第一行左侧应为高亮主色: topLeftLum=$topLeftLum, bottomLeftLum=$bottomLeftLum, bounds=$bounds",
            topLeftLum >= 170,
        )
        assertTrue(
            "换行后末行左侧必须处于压暗态，不可与第一行同步亮起: topLeftLum=$topLeftLum, bottomLeftLum=$bottomLeftLum",
            bottomLeftLum < topLeftLum * 0.65f,
        )
    }

    @Test
    fun `single line card preview with word sync stays bright on left and dimmed on right`() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE).edit(commit = true) {
            putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STYLE, RootConstants.LOCK_SCREEN_AOD_STYLE_CARD)
            putBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_WORD_SYNC_EFFECT, true)
        }
        val snapshot = NowPlayingSnapshot(
            packageName = "com.example.player",
            isPlaying = true,
            title = "Card Title",
            artist = "Artist",
            lyric = "MMMMMMMMMMMM MMMMMMMMMMMM",
            translation = "",
            roma = "",
            nextLyric = "",
            coverKey = "card-cover",
        )
        val (screen, bounds) = renderAndCapture(snapshot, AOD_PREVIEW_MAIN_LINE_TEST_TAG)

        val w = bounds.width
        val h = bounds.height
        val leftLum = maxLuminanceInRect(
            bitmap = screen,
            left = (bounds.left + w * 0.05f).roundToInt(),
            top = bounds.top.roundToInt(),
            right = (bounds.left + w * 0.40f).roundToInt(),
            bottom = (bounds.top + h).roundToInt(),
        )
        val rightLum = maxLuminanceInRect(
            bitmap = screen,
            left = (bounds.left + w * 0.65f).roundToInt(),
            top = bounds.top.roundToInt(),
            right = (bounds.left + w * 0.95f).roundToInt(),
            bottom = (bounds.top + h).roundToInt(),
        )
        assertTrue("单行 AOD 预览左侧应为高亮: leftLum=$leftLum, rightLum=$rightLum", leftLum >= 170)
        assertTrue("单行 AOD 预览右侧应为压暗: leftLum=$leftLum, rightLum=$rightLum", rightLum < leftLum * 0.65f)
    }
}
