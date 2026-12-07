/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.display

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.media.NowPlayingSnapshot
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.LocalNowPlayingOverride
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.NowPlayingOverride
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 超级岛「文字样式」顶部预览（使用 -PhleTestResources 跑）：有歌在播放时显示当前这句和它的翻译，
 * 没有翻译时只剩一行；没在播放时显示示例歌词。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LyricDisplayPreviewNowPlayingUiTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private var controller: ActivityController<ComponentActivity>? = null

    @After
    fun tearDown() {
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
    }

    private fun show(nowPlaying: NowPlayingSnapshot?, fontColorMode: Int = FONT_COLOR_MODE_COVER) {
        val context = RuntimeEnvironment.getApplication()
        assumeTrue(runCatching { context.getString(R.string.sample_lyric_display_primary) }.isSuccess)
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(LocalNowPlayingOverride provides NowPlayingOverride(nowPlaying)) {
                    LyricDisplayPreview(
                        textSize = 15,
                        textSizeRatio = 0.8f,
                        fontColorMode = fontColorMode,
                        customFontColor = AndroidColor.WHITE,
                        customFontPath = "",
                        fontWeight = 400,
                        fontWeightMode = 0,
                        fontItalic = false,
                        narrowLatinFont = false,
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun previewCount(text: String) = compose.onAllNodes(
        hasText(text) and hasAnyAncestor(hasTestTag(LYRIC_DISPLAY_PREVIEW_TEST_TAG)),
    ).fetchSemanticsNodes().size

    private val snapshot = NowPlayingSnapshot(
        packageName = "com.example.player",
        isPlaying = true,
        title = "测试歌名",
        artist = "测试歌手",
        lyric = "测试歌词",
        translation = "test lyric",
        roma = "",
        nextLyric = "",
        coverKey = "key-1",
        cover = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(AndroidColor.rgb(30, 120, 200)) },
    )

    @Test
    fun playingSongReplacesTheSampleLines() {
        val context = RuntimeEnvironment.getApplication()
        show(snapshot)
        assertEquals(1, previewCount("测试歌词"))
        assertEquals(1, previewCount("test lyric"))
        assertEquals(0, previewCount(context.getString(R.string.sample_lyric_display_primary)))
        assertEquals(0, previewCount(context.getString(R.string.sample_lyric_display_secondary)))
    }

    @Test
    fun playingSongWithoutTranslationShowsOneLine() {
        show(snapshot.copy(translation = ""))
        assertEquals(1, previewCount("测试歌词"))
        assertEquals(0, previewCount("test lyric"))
    }

    @Test
    fun nothingPlayingShowsTheSampleLines() {
        val context = RuntimeEnvironment.getApplication()
        show(snapshot.copy(isPlaying = false))
        assertEquals(0, previewCount("测试歌词"))
        assertEquals(1, previewCount(context.getString(R.string.sample_lyric_display_primary)))
        assertEquals(1, previewCount(context.getString(R.string.sample_lyric_display_secondary)))
    }
}
