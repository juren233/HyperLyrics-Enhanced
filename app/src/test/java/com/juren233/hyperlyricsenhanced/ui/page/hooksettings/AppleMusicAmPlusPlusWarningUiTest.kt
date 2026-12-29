/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.ui.page.hooksettings

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.PrefsBridge
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.navigation.LocalNavigator
import com.juren233.hyperlyricsenhanced.ui.navigation.Navigator
import com.juren233.hyperlyricsenhanced.ui.page.main.MainTab
import com.juren233.hyperlyricsenhanced.ui.search.HomeTile
import com.juren233.hyperlyricsenhanced.ui.search.MainPageLayout
import com.juren233.hyperlyricsenhanced.ui.search.SettingsPage
import com.juren233.hyperlyricsenhanced.ui.search.SettingsSearchCatalog
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import com.juren233.hyperlyricsenhanced.utils.AmPlusPlusConflictSource
import com.juren233.hyperlyricsenhanced.utils.AmPlusPlusConflictState
import com.juren233.hyperlyricsenhanced.utils.AmPlusPlusConflictStore
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
import top.yukonga.miuix.kmp.nav.core.NavKey

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h851dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AppleMusicAmPlusPlusWarningUiTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var context: Context
    private var controller: ActivityController<ComponentActivity>? = null

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE)
            .edit(commit = true) { clear() }
        PrefsBridge.init(context)
        AmPlusPlusConflictStore.resetForTest()
    }

    @After
    fun tearDown() {
        AmPlusPlusConflictStore.resetForTest()
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
    }

    private fun show(lifecycleState: Lifecycle.State = Lifecycle.State.RESUMED, content: @Composable () -> Unit) {
        assumeTrue(runCatching { context.getString(R.string.apple_music_am_plus_plus_warning_title) }.isSuccess)
        val activityController = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller = activityController
        val customOwner = if (lifecycleState != Lifecycle.State.RESUMED) {
            object : LifecycleOwner {
                private val registry = LifecycleRegistry(this).apply { currentState = lifecycleState }
                override val lifecycle: Lifecycle get() = registry
            }
        } else {
            null
        }
        activityController.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                val base: @Composable () -> Unit = {
                    CompositionLocalProvider(
                        LocalNavigator provides Navigator(mutableListOf<NavKey>()),
                        content = content,
                    )
                }
                if (customOwner != null) {
                    CompositionLocalProvider(LocalLifecycleOwner provides customOwner, content = base)
                } else {
                    base()
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun warningContent_xiaomi_showsExactChineseWordingAndTriggersCallback() {
        var clicked = 0
        show {
            AppleMusicAmPlusPlusWarningContent(
                isXiaomiDevice = true,
                onOpenLsposedClick = { clicked++ },
            )
        }
        compose.onNodeWithText("检测到 AM++ 已启用").assertIsDisplayed()
        compose.onNodeWithText("发生什么了？").assertIsDisplayed()
        compose.onNodeWithText(
            "检测到您的设备存在 AM++ 模块并处于启用状态，当前 HyperLyrics Enhanced 的「Apple Music 体验优化」功能将无法正常运作，这并不是 HLE 的问题，也不是你的问题。",
        ).assertIsDisplayed()
        compose.onNodeWithText("我应该怎么做？").assertIsDisplayed()
        compose.onNodeWithText(
            "请根据您的自身需求，抉择需要使用的模块，如您仍需使用 AM++ 且不愿意丢弃 HyperLyrics Enhanced 的米系超级岛/AOD歌词功能，则只需前往应用设置关闭「Apple Music 体验优化」入口即可，关闭期间将与当前禁用状态保持一致；如您选择继续使用 HLE 的「Apple Music 体验优化」，请前往 LSPosed 管理器停用 AM++ 模块。不便之处，敬请谅解！",
        ).assertIsDisplayed()
        val mainTitleLeft = compose.onNodeWithText("检测到 AM++ 已启用").fetchSemanticsNode().boundsInRoot.left
        val subTitleLeft = compose.onNodeWithText("发生什么了？").fetchSemanticsNode().boundsInRoot.left
        assertEquals("主标题与第二大标题应保持左对齐一致", subTitleLeft, mainTitleLeft, 1f)
        compose.onNodeWithText("前往 LSPosed 管理器").assertIsDisplayed().performClick()
        assertEquals(1, clicked)
    }

    @Test
    fun warningContent_nonXiaomi_showsNonXiaomiWordingWithoutHyperIslandHint() {
        show {
            AppleMusicAmPlusPlusWarningContent(
                isXiaomiDevice = false,
                onOpenLsposedClick = {},
            )
        }
        compose.onNodeWithText("检测到 AM++ 已启用").assertIsDisplayed()
        compose.onNodeWithText("发生什么了？").assertIsDisplayed()
        compose.onNodeWithText("我应该怎么做？").assertIsDisplayed()
        compose.onNodeWithText(
            "请根据您的自身需求，抉择需要使用的模块。如您选择继续使用 HLE 的「Apple Music 体验优化」，请前往 LSPosed 管理器停用 AM++ 模块。不便之处，敬请谅解！",
        ).assertIsDisplayed()
        assertTrue(
            compose.onAllNodes(hasText("米系超级岛/AOD歌词功能", substring = true), useUnmergedTree = true)
                .fetchSemanticsNodes()
                .isEmpty(),
        )
    }

    @Test
    fun page_whenConflictActive_showsWarningOnlyAndHidesAllSettings() {
        AmPlusPlusConflictStore.setStateForTest(
            AmPlusPlusConflictState.enabled(
                matchedPackages = listOf("dev.amenhancer.module"),
                source = AmPlusPlusConflictSource.LSPOSED_CONFIG_DB,
            ),
        )
        // 保持 STARTED，避免 Robolectric 下无 AM++ 安装环境时 LifecycleResumeEffect 清掉测试态。
        show(lifecycleState = Lifecycle.State.STARTED) {
            AppleMusicOptimizationPage(showNavigationIcon = false)
        }
        compose.onNodeWithText("检测到 AM++ 已启用").assertIsDisplayed()
        compose.onNodeWithText("发生什么了？").assertIsDisplayed()
        compose.onNodeWithText("我应该怎么做？").assertIsDisplayed()
        compose.onNodeWithText("前往 LSPosed 管理器").assertIsDisplayed()

        val oldPageTitle = context.getString(R.string.title_apple_music_optimization_page)
        assertTrue(
            "纯警告页不应再保留原大标题「$oldPageTitle」",
            compose.onAllNodes(hasText(oldPageTitle), useUnmergedTree = true).fetchSemanticsNodes().isEmpty(),
        )

        val hiddenLabel = context.getString(R.string.title_apple_music_fill_missing_lyrics)
        assertTrue(
            "冲突态不应显示原设置项「$hiddenLabel」",
            compose.onAllNodes(hasText(hiddenLabel), useUnmergedTree = true).fetchSemanticsNodes().isEmpty(),
        )
        val hiddenTab = context.getString(R.string.tab_apple_music_lyrics)
        assertTrue(
            "冲突态不应显示分组标签「$hiddenTab」",
            compose.onAllNodes(hasText(hiddenTab), useUnmergedTree = true).fetchSemanticsNodes().isEmpty(),
        )
    }

    @Test
    fun page_whenConflictInactive_showsNormalOptimizationSettings() {
        AmPlusPlusConflictStore.setStateForTest(AmPlusPlusConflictState.disabled())
        show {
            AppleMusicOptimizationPage()
        }
        assertTrue(
            compose.onAllNodes(hasText("检测到 AM++ 已启用"), useUnmergedTree = true).fetchSemanticsNodes().isEmpty(),
        )
        compose.onNodeWithText(context.getString(R.string.title_apple_music_fill_missing_lyrics)).assertIsDisplayed()
    }

    @Test
    fun searchCatalog_whenConflictActive_keepsPageEntryAndFiltersInnerItemsAndSubpages() {
        val layout = MainPageLayout(
            tabs = listOf(MainTab.Home, MainTab.AppleMusic, MainTab.About),
            homeTiles = HomeTile.entries.toSet(),
            appleMusicConflictActive = true,
        )
        val entries = SettingsSearchCatalog.entriesFor(layout)
        assertTrue(entries.any { it.page == SettingsPage.AppleMusic && it.opensPage })
        assertTrue(entries.none { it.page == SettingsPage.AppleMusic && !it.opensPage })
        assertTrue(entries.none { it.page == SettingsPage.LyricsImageBackground })
        assertTrue(entries.none { it.page == SettingsPage.LyricsImageBackgroundColor })

        val normalLayout = layout.copy(appleMusicConflictActive = false)
        val normalEntries = SettingsSearchCatalog.entriesFor(normalLayout)
        assertTrue(normalEntries.any { it.page == SettingsPage.AppleMusic && !it.opensPage })
        assertTrue(normalEntries.any { it.page == SettingsPage.LyricsImageBackground })
        assertTrue(normalEntries.any { it.page == SettingsPage.LyricsImageBackgroundColor })
    }
}
