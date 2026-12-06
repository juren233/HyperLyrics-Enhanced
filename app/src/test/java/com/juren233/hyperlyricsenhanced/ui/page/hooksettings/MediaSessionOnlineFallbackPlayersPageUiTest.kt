/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.PrefsBridge
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.navigation.LocalNavigator
import com.juren233.hyperlyricsenhanced.ui.navigation.Navigator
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

/**
 * 「更多App」页底部毛玻璃悬浮指引卡界面测试（使用 -PhleTestResources 跑）：
 * - `showGuide = false` 时不显示悬浮指引卡；
 * - `showGuide = true` 时显示标题、正文与「我知道了」按钮，点击后收起。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
class MediaSessionOnlineFallbackPlayersPageUiTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var context: Context
    private var controller: ActivityController<ComponentActivity>? = null

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        assumeTrue(runCatching { context.getString(R.string.media_session_fallback_more_apps) }.isSuccess)
        context.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE).edit(commit = true) { clear() }
        PrefsBridge.init(context)
    }

    @After
    fun tearDown() {
        compose.mainClock.autoAdvance = true
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
    }

    private fun launchPage(showGuide: Boolean) {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(LocalNavigator provides Navigator(mutableListOf())) {
                    MediaSessionOnlineFallbackPlayersPage(showGuide = showGuide)
                }
            }
        }
    }

    @Test
    fun `when showGuide is false, floating guide card is hidden`() {
        launchPage(showGuide = false)
        compose.waitForIdle()

        assertEquals(0, compose.onAllNodesWithText("在这里找到你的音乐 App").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("开启 App 后可立即生效，无需重启系统界面").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("我知道了").fetchSemanticsNodes().size)
    }

    @Test
    fun `when showGuide is true, floating guide card shows copy and dismisses on click`() {
        launchPage(showGuide = true)
        compose.waitForIdle()

        compose.onNodeWithText("在这里找到你的音乐 App").assertExists()
        compose.onNodeWithText("开启 App 后可立即生效，无需重启系统界面").assertExists()
        compose.onNodeWithText("我知道了").assertIsEnabled().performClick()
        compose.waitForIdle()

        assertEquals(0, compose.onAllNodesWithText("在这里找到你的音乐 App").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("开启 App 后可立即生效，无需重启系统界面").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("我知道了").fetchSemanticsNodes().size)
    }
}
