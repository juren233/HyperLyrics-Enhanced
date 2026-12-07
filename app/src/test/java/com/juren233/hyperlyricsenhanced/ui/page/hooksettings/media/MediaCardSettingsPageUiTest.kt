package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.media

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.common.media.NowPlayingSnapshot
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.navigation.LocalNavigator
import com.juren233.hyperlyricsenhanced.ui.navigation.Navigator
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.LocalNowPlayingOverride
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.NowPlayingOverride
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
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
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.coroutines.EmptyCoroutineContext

/**
 * 「媒体通知卡片」页：卡片预览和标签栏一起吸在顶栏下方，滚到底也看得到（使用 -PhleTestResources 跑）。
 * 窗口故意调矮，让设置项比一屏长，预览要是跟着列表走就会滚出屏幕。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h560dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MediaCardSettingsPageUiTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private var controller: ActivityController<ComponentActivity>? = null

    @After
    fun tearDown() {
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
    }

    private fun launch(nowPlaying: NowPlayingSnapshot? = null) {
        val context = RuntimeEnvironment.getApplication()
        assumeTrue(runCatching { context.getString(R.string.title_media_cards) }.isSuccess)
        context.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE).edit(commit = true) { clear() }
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(
                    LocalNavigator provides Navigator(mutableListOf()),
                    // 没有系统界面代码：预览画系统默认底色，不去加载系统界面。
                    LocalMediaCardSystemCode provides MediaCardSystemCode(null, null, EmptyCoroutineContext),
                    LocalNowPlayingOverride provides NowPlayingOverride(nowPlaying),
                ) {
                    MediaCardSettingsPage(previewTimeMillis = 0L)
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun `preview stays pinned below the top bar after scrolling to the last setting`() {
        launch()
        val previewTitle = RuntimeEnvironment.getApplication().getString(R.string.media_card_preview_title)
        val lastSetting = RuntimeEnvironment.getApplication().getString(R.string.title_hide_media_device_switch)
        repeat(3) {
            compose.onRoot().performTouchInput { swipeUp(startY = bottom * 0.9f, endY = top + bottom * 0.3f) }
            compose.waitForIdle()
        }
        compose.onAllNodesWithText(lastSetting).onFirst().assertIsDisplayed()
        compose.onAllNodesWithText(previewTitle).onFirst().assertIsDisplayed()
    }

    @Test
    fun `page title has no subtitle line`() {
        launch()
        compose.onAllNodesWithText(RuntimeEnvironment.getApplication().getString(R.string.title_media_cards)).onFirst().assertIsDisplayed()
        assertEquals(0, compose.onAllNodesWithText("重启系统界面", substring = true).fetchSemanticsNodes().size)
    }

    @Test
    fun `preview alpha follows the pager position`() {
        assertEquals(1f, previewAlpha(0f, 0))
        assertEquals(0f, previewAlpha(0f, 1))
        assertEquals(0.75f, previewAlpha(0.25f, 0))
        assertEquals(0.25f, previewAlpha(0.25f, 1))
        assertEquals(1f, previewAlpha(1f, 1))
        assertEquals(0f, previewAlpha(1f, 0))
    }

    private fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    @Test
    fun `card preview shows the playing song and falls back to the sample when nothing plays`() {
        val snapshot = NowPlayingSnapshot(
            packageName = "com.example.player",
            isPlaying = true,
            title = "测试歌名",
            artist = "测试歌手",
            lyric = "测试歌词",
            translation = "",
            roma = "",
            nextLyric = "",
            coverKey = "key-1",
        )
        launch(nowPlaying = snapshot)
        val context = RuntimeEnvironment.getApplication()
        val sampleTitle = context.getString(R.string.media_card_preview_title)
        val sampleArtist = context.getString(R.string.media_card_preview_artist)
        // 页面里每个标签页各有一张卡片预览，只看示例文字是否全部换掉。
        val liveCards = count("测试歌名")
        assertTrue(liveCards > 0)
        assertEquals(liveCards, count("测试歌手"))
        assertEquals(0, count(sampleTitle))
        assertEquals(0, count(sampleArtist))
        controller?.let(ComposeMainDispatcher::closeActivity)

        launch(nowPlaying = snapshot.copy(isPlaying = false))
        assertEquals(0, count("测试歌名"))
        assertEquals(0, count("测试歌手"))
        assertEquals(liveCards, count(sampleTitle))
        assertEquals(liveCards, count(sampleArtist))
    }
}
