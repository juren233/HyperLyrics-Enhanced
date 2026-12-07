/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.aod

import android.content.Context
import android.content.SharedPreferences
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasAnyAncestor
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.PrefsBridge
import com.juren233.hyperlyricsenhanced.common.RootConstants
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
import org.junit.Assume.assumeTrue
import org.junit.Before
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
 * 锁屏 AOD / 自定义 AOD 设置页改版界面测试（使用 -PhleTestResources 跑）：
 * 设置按标签页分组，顶栏实时预览随设置变化，依赖上一项的子设置只在需要时出现。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h2400dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AodSettingsPageUiTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var prefs: SharedPreferences
    private var controller: ActivityController<ComponentActivity>? = null

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        assumeTrue(runCatching { context.getString(R.string.title_aod_section_content) }.isSuccess)
        prefs = context.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit(commit = true) { clear() }
        PrefsBridge.init(context)
    }

    @After
    fun tearDown() {
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
    }

    /** 默认按「没在播放」启动，预览显示示例内容；[nowPlaying] 是系统界面的当前快照。 */
    private fun launch(nowPlaying: NowPlayingSnapshot? = null, page: @Composable () -> Unit) {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(
                    LocalNavigator provides Navigator(mutableListOf()),
                    LocalNowPlayingOverride provides NowPlayingOverride(nowPlaying),
                ) { page() }
            }
        }
        compose.waitForIdle()
    }

    private fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    private fun previewCount(text: String, substring: Boolean = false) = compose.onAllNodes(
        hasText(text, substring = substring) and hasAnyAncestor(hasTestTag(AOD_PREVIEW_TEST_TAG)),
    ).fetchSemanticsNodes().size

    private fun playing(isPlaying: Boolean = true) = NowPlayingSnapshot(
        packageName = "com.example.player",
        isPlaying = isPlaying,
        title = "测试歌名",
        artist = "测试歌手",
        lyric = "测试歌词第一句",
        translation = "",
        roma = "",
        nextLyric = "测试歌词第二句",
        coverKey = "key-1",
    )

    @Test
    fun `dynamic effects come first and lock screen page has three tabs`() {
        launch { LockScreenAodSettingsPage() }
        assertEquals(1, count("动态效果"))
        assertEquals(1, count("歌词"))
        assertEquals(1, count("播放"))
        assertEquals(0, count("样式"))
        assertEquals(0, count("歌曲信息"))
        // 默认打开第一个标签：动态效果
        assertEquals(1, count("歌词动效"))
        assertEquals(1, count("逐字效果"))
        controller?.let(ComposeMainDispatcher::closeActivity)

        launch { ClassicAodSettingsPage() }
        assertEquals(1, count("歌曲信息"))
        assertEquals(1, count("逐字效果"))
    }

    @Test
    fun `lyrics tab holds content, text size and duet`() {
        launch { LockScreenAodSettingsPage(initialTab = 1) }
        assertEquals(1, count("歌词内容"))
        assertEquals(1, count("字号"))
        assertEquals(1, count("对唱"))
    }

    @Test
    fun `tapping a tab switches to its settings`() {
        launch { ClassicAodSettingsPage() }
        assertEquals(0, count("暂停与切歌"))
        compose.onNodeWithText("播放").performClick()
        compose.waitForIdle()
        assertEquals(1, count("暂停与切歌"))
    }

    @Test
    fun `translation children appear only when translation is shown`() {
        launch { LockScreenAodSettingsPage(initialTab = 1) }
        compose.onNodeWithTag(AOD_PREVIEW_TEST_TAG).assertExists()
        assertEquals(0, count("原词翻译对调位置"))
        assertEquals(0, count("下句歌词样式"))
        assertEquals(0, previewCount("在星星坠落的夜晚"))
        // 锁屏 AOD 没有歌曲信息分组
        assertEquals(0, count("显示方式"))

        compose.onNodeWithText("显示下一句歌词").performClick()
        compose.waitForIdle()
        assertEquals(1, count("下句歌词样式"))
        assertEquals(1, previewCount("君の名前を呼んだ"))
    }

    @Test
    fun `preview hides the next line while translation is shown`() {
        prefs.edit(commit = true) {
            putInt(
                RootConstants.KEY_HOOK_CLASSIC_AOD_TRANSLATION_DISPLAY,
                RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_TRANSLATION,
            )
            putBoolean(RootConstants.KEY_HOOK_CLASSIC_AOD_SHOW_NEXT_LYRIC, true)
        }
        launch { ClassicAodSettingsPage(initialTab = 1) }
        assertEquals(1, count("原词翻译对调位置"))
        assertEquals(1, previewCount("在星星坠落的夜晚"))
        assertEquals(0, previewCount("君の名前を呼んだ"))
    }

    @Test
    fun `picking embedded song info saves it and shows its options`() {
        launch { ClassicAodSettingsPage(initialTab = 2) }
        assertEquals(0, count("歌曲信息格式"))
        assertEquals(0, count("歌曲信息位置"))

        compose.onNodeWithText("文本嵌入样式").performClick()
        compose.waitForIdle()

        assertEquals(
            RootConstants.AOD_SONG_INFO_DISPLAY_STYLE_TEXT_EMBEDDED,
            prefs.getInt(RootConstants.KEY_HOOK_CLASSIC_AOD_SONG_INFO_DISPLAY_STYLE, -1),
        )
        assertEquals(1, count("歌曲信息格式"))
        assertEquals(1, count("歌曲信息位置"))
        assertEquals(1, previewCount("星降る夜"))
    }

    @Test
    fun `lock screen preview shows the playing song and falls back to the sample when paused`() {
        launch(nowPlaying = playing()) { LockScreenAodSettingsPage(initialTab = 1) }
        assertEquals(1, previewCount("测试歌名"))
        assertEquals(1, previewCount("测试歌手"))
        assertEquals(1, previewCount("测试歌词第一句"))
        assertEquals(0, previewCount("星降る夜"))
        assertEquals(0, previewCount("星が降る夜に"))
        controller?.let(ComposeMainDispatcher::closeActivity)

        launch(nowPlaying = playing(isPlaying = false)) { LockScreenAodSettingsPage(initialTab = 1) }
        assertEquals(0, previewCount("测试歌名"))
        assertEquals(0, previewCount("测试歌词第一句"))
        assertEquals(1, previewCount("星降る夜"))
        assertEquals(1, previewCount("星が降る夜に"))
    }

    @Test
    fun `classic preview lyric and embedded song info follow the playing song`() {
        prefs.edit(commit = true) {
            putInt(
                RootConstants.KEY_HOOK_CLASSIC_AOD_SONG_INFO_DISPLAY_STYLE,
                RootConstants.AOD_SONG_INFO_DISPLAY_STYLE_TEXT_EMBEDDED,
            )
            putBoolean(RootConstants.KEY_HOOK_CLASSIC_AOD_SHOW_NEXT_LYRIC, true)
        }
        launch(nowPlaying = playing()) { ClassicAodSettingsPage(initialTab = 1) }
        assertEquals(1, previewCount("测试歌词第一句"))
        assertEquals(1, previewCount("测试歌词第二句"))
        assertEquals(1, previewCount("测试歌名", substring = true))
        assertEquals(0, previewCount("星降る夜", substring = true))
        assertEquals(0, previewCount("星が降る夜に"))
        assertEquals(0, previewCount("君の名前を呼んだ"))
        controller?.let(ComposeMainDispatcher::closeActivity)

        launch { ClassicAodSettingsPage(initialTab = 1) }
        assertEquals(0, previewCount("测试歌词第一句"))
        assertEquals(1, previewCount("星が降る夜に"))
        assertEquals(1, previewCount("君の名前を呼んだ"))
        assertEquals(1, previewCount("星降る夜", substring = true))
    }
}
