/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.ui.component

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.work.Configuration
import androidx.work.WorkManager
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.PreferenceKeys
import com.juren233.hyperlyricsenhanced.common.PrefsBridge
import com.juren233.hyperlyricsenhanced.provider.auto.ProviderAutoUpdatePolicy
import com.juren233.hyperlyricsenhanced.ui.page.ModuleUpdateSettingsCard
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.ProviderAutoUpdateChoice
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.rememberProviderAutoUpdateChoice
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateChannel
import com.juren233.hyperlyricsenhanced.update.ModuleUpdatePrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast

/**
 * 「自动更新频率」的「自定义」：下拉末尾一项，选中自定义值时显示「自定义（N 小时）」；
 * 弹窗按整数小时填 1–720，超范围弹提示、弹窗留着、不保存。模块和插件共用同一套。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
class CustomUpdateIntervalUiTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        // 界面要取 App 文案，只有带 -PhleTestResources 运行时才有资源；平时跳过。
        assumeTrue(runCatching { app.getString(R.string.update_interval_custom) }.isSuccess)
        runCatching { WorkManager.initialize(app, Configuration.Builder().build()) }
        app.getSharedPreferences(ModuleUpdatePrefs.PREF_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences(PreferenceKeys.PREF_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        PrefsBridge.init(app)
    }

    private fun setContent(content: @androidx.compose.runtime.Composable () -> Unit) {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent { ThemeUtils.MiuixThemeWrapper { content() } }
        compose.waitForIdle()
    }

    private fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    @Test
    fun `module users who had 6 hours see it as custom 6 hours`() {
        app.getSharedPreferences(ModuleUpdatePrefs.PREF_NAME, Context.MODE_PRIVATE).edit()
            .putInt("interval_hours", 6).commit()
        ModuleUpdatePrefs(app).channel = ModuleUpdateChannel.STABLE
        setContent { ModuleUpdateSettingsCard() }
        assertEquals(1, count("自定义（6 小时）"))
    }

    @Test
    fun `out of range hours show a hint and are not saved`() {
        var confirmed: Int? = null
        var show by mutableStateOf(true)
        setContent {
            CustomUpdateIntervalDialog(show = show, initialHours = 12, onDismiss = { show = false }, onConfirm = { confirmed = it })
        }
        for (bad in listOf("0", "721")) {
            compose.onNode(hasSetTextAction()).performTextReplacement(bad)
            compose.onNodeWithText("确认").performClick()
            compose.waitForIdle()
            assertNull("超范围的 $bad 不应保存", confirmed)
            assertEquals("请输入 1–720 之间的整数", ShadowToast.getTextOfLatestToast())
            assertEquals("弹窗应留着", true, show)
        }
        compose.onNode(hasSetTextAction()).performTextReplacement("720")
        compose.onNodeWithText("确认").performClick()
        compose.waitForIdle()
        assertEquals(720, confirmed)
        assertEquals(false, show)
    }

    @Test
    fun `plugin keeps its presets and adds custom at the end`() {
        ProviderAutoUpdatePolicy.putIntervalHours(36)
        var choice: ProviderAutoUpdateChoice? = null
        setContent { choice = rememberProviderAutoUpdateChoice() }
        val c = choice!!
        assertEquals(
            listOf("不开启", "1 小时", "2 小时", "6 小时", "12 小时", "24 小时", "自定义（36 小时）"),
            c.items,
        )
        assertEquals(6, c.selectedIndex)
        assertEquals("36 小时", c.currentLabel)
    }

    @Test
    fun `plugin presets still select directly and custom opens the shared dialog`() {
        ProviderAutoUpdatePolicy.putIntervalHours(6)
        var choice: ProviderAutoUpdateChoice? = null
        setContent { choice = rememberProviderAutoUpdateChoice() }
        assertEquals("自定义", choice!!.items.last())
        choice!!.select(4)
        compose.waitForIdle()
        assertEquals(12, ProviderAutoUpdatePolicy.intervalHours())
        choice!!.select(6)
        compose.waitForIdle()
        assertEquals(1, count("自定义更新频率"))
        compose.onNode(hasSetTextAction()).performTextReplacement("48")
        compose.onNodeWithText("确认").performClick()
        compose.waitForIdle()
        assertEquals(48, ProviderAutoUpdatePolicy.intervalHours())
    }
}
