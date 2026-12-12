/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page

import android.content.Context
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
import com.juren233.hyperlyricsenhanced.root.RootApplication
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.navigation.AppNavigation
import com.juren233.hyperlyricsenhanced.ui.navigation.Route
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import io.github.libxposed.service.XposedService
import java.lang.reflect.Proxy
import java.time.Duration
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 回归验证 MainPage 覆写 popupHost 后，其内嵌的主页（特殊功能）与 Apple Music 页中的
 * OverlayDropdownPreference 都能正常弹出悬浮选择卡片、点击生效且不遮挡全局设置搜索。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MainPageDropdownPopupUiTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app get() = RuntimeEnvironment.getApplication()
    private val prefs get() = app.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE)
    private var controller: org.robolectric.android.controller.ActivityController<ComponentActivity>? = null

    @Before
    fun setUp() {
        assumeTrue(runCatching { app.getString(R.string.title_island_keep_visible) }.isSuccess)
    }

    @After
    fun tearDown() {
        setXposedService(null)
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
    }

    private fun fakeXposedService(): XposedService {
        val binderClass = Class.forName("io.github.libxposed.service.IXposedService")
        val binder = Proxy.newProxyInstance(binderClass.classLoader, arrayOf(binderClass)) { _, _, _ -> null }
        return XposedService::class.java.getDeclaredConstructor(binderClass)
            .apply { isAccessible = true }
            .newInstance(binder)
    }

    private fun setXposedService(service: XposedService?) {
        RootApplication::class.java.getDeclaredField("xposedService").apply {
            isAccessible = true
            set(null, service)
        }
    }

    private fun mountMain(
        hyperIsland: Boolean,
        appleMusic: Boolean,
    ) {
        prefs.edit(commit = true) {
            clear()
            putBoolean(UIConstants.KEY_FEATURE_ENTRY_HYPER_ISLAND, hyperIsland)
            putBoolean(UIConstants.KEY_FEATURE_ENTRY_AOD_LYRICS, hyperIsland)
            putBoolean(UIConstants.KEY_FEATURE_ENTRY_DYNAMIC_ISLAND, false)
            putBoolean(UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC, appleMusic)
            putString(RootConstants.KEY_HOOK_LYRIC_SOURCE, "lyricon")
            putBoolean(
                OfficialProviderCatalog.enabledKey(OfficialProviderCatalog.APPLE_MUSIC_PLUGIN_ID),
                true,
            )
            putBoolean(
                OfficialProviderCatalog.removedKey(OfficialProviderCatalog.APPLE_MUSIC_PLUGIN_ID),
                false,
            )
        }
        val actController = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller = actController
        actController.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                AppNavigation(startRoute = Route.Main)
            }
        }
        settleUi()
    }

    private fun settleUi() {
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        compose.waitForIdle()
    }

    @Test
    fun `home tab OverlayDropdownPreference opens popup card, persists choice, and preserves search overlay`() {
        setXposedService(fakeXposedService())
        mountMain(hyperIsland = true, appleMusic = true)

        val dropdownTitle = app.getString(R.string.title_island_keep_visible)
        val optionAll = app.getString(R.string.option_island_keep_visible_all)
        val optionHidden = app.getString(R.string.option_island_keep_visible_status_bar_hidden)

        compose.onNodeWithText(dropdownTitle).performScrollTo().performClick()
        settleUi()

        compose.onNodeWithText(optionHidden).assertIsDisplayed()
        compose.onNodeWithText(optionAll).assertIsDisplayed()
        compose.onNodeWithText(optionAll).performClick()
        settleUi()

        assertEquals(
            RootConstants.ISLAND_KEEP_VISIBLE_ALL,
            prefs.getInt(RootConstants.KEY_HOOK_ISLAND_KEEP_VISIBLE, -1),
        )

        // 确认下拉框关闭后，回到顶部并下拉触发全局设置搜索仍能正常展开与取消关闭。
        compose.onNodeWithText(app.getString(R.string.title_lyric_source)).performScrollTo()
            .performTouchInput {
                swipeDown(startY = centerY, endY = bottom + 260f, durationMillis = 300L)
            }
        settleUi()
        val searchPlaceholder = app.getString(R.string.search_settings_placeholder)
        compose.onNodeWithText(searchPlaceholder).assertIsDisplayed().performClick()
        settleUi()
        val cancelLabel = app.getString(R.string.cancel)
        compose.onNodeWithText(cancelLabel).assertIsDisplayed().performClick()
        settleUi()
        assertTrue(compose.onAllNodesWithText(cancelLabel).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `apple music tab OverlayDropdownPreference opens popup card and saves selected blur effect`() {
        mountMain(hyperIsland = false, appleMusic = true)

        val blurTitle = app.getString(R.string.title_apple_music_lyrics_blur_effect)
        val optionNative = app.getString(R.string.option_apple_music_lyrics_blur_effect_native)
        val optionAdvanced =
            app.getString(R.string.option_apple_music_lyrics_blur_effect_advanced_material)

        compose.onNodeWithText(blurTitle).performScrollTo().performClick()
        settleUi()

        compose.onNodeWithText(optionNative).assertIsDisplayed()
        compose.onNodeWithText(optionAdvanced).assertIsDisplayed()
        compose.onNodeWithText(optionAdvanced).performClick()
        settleUi()

        assertEquals(
            RootConstants.APPLE_MUSIC_LYRICS_BLUR_EFFECT_ADVANCED_MATERIAL,
            prefs.getInt(RootConstants.KEY_HOOK_APPLE_MUSIC_LYRICS_BLUR_EFFECT, -1),
        )
    }
}
