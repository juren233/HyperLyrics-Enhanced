/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.ui.component

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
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
import com.juren233.hyperlyricsenhanced.ui.page.SetupProviderAutoUpdateSection
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.AutoUpdateTile
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.ProviderAutoUpdateChoice
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.rememberProviderAutoUpdateChoice
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateChannel
import com.juren233.hyperlyricsenhanced.update.ModuleUpdatePrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Scaffold

/**
 * 「自动更新频率」的「自定义」：下拉末尾固定为纯「自定义」；
 * 下拉模式（模块自动更新、引导页插件自动更新）选中「自定义」后在下方展开独立的「自定义更新频率」设置行，
 * 点按该行再弹出 1–720 小时输入框；小磁贴弹出菜单无下方设置行空间，点选「自定义」直接弹窗。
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
    fun `module users who had 6 hours see custom dropdown and expanded row with 6 hours`() {
        app.getSharedPreferences(ModuleUpdatePrefs.PREF_NAME, Context.MODE_PRIVATE).edit()
            .putInt("interval_hours", 6).commit()
        ModuleUpdatePrefs(app).channel = ModuleUpdateChannel.STABLE
        setContent { ModuleUpdateSettingsCard() }
        assertEquals(1, count("自定义"))
        assertEquals(0, count("自定义（6 小时）"))
        assertEquals(1, count("自定义更新频率"))
        assertEquals(1, count("6 小时"))
    }

    @Test
    fun `module custom toggles row without auto dialog, remembers last custom hours, and keeps preset value in custom mode`() {
        val prefs = ModuleUpdatePrefs(app).apply {
            channel = ModuleUpdateChannel.STABLE
            intervalHours = 12
        }
        setContent { ModuleUpdateSettingsCard() }
        assertEquals(0, count("自定义更新频率"))

        // 1. 下拉选「自定义」：展开子项，不自动弹窗。
        compose.onNodeWithText("自动更新频率").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("自定义").onLast().performClick()
        compose.waitForIdle()
        assertEquals(0, count("间隔小时数（1–720）"))
        assertEquals(1, count("自定义更新频率"))
        assertEquals(1, count("12 小时"))
        assertTrue(prefs.customIntervalMode)
        assertEquals(12, prefs.intervalHours)

        // 2. 点按展开的子项弹窗并输入 36 确认：更新为 36 小时并持久化。
        compose.onNodeWithText("自定义更新频率").performClick()
        compose.waitForIdle()
        assertEquals(1, count("间隔小时数（1–720）"))
        compose.onNode(hasSetTextAction()).performTextReplacement("36")
        compose.onNodeWithText("确认").performClick()
        compose.waitForIdle()
        assertEquals(0, count("间隔小时数（1–720）"))
        assertEquals(1, count("自定义更新频率"))
        assertEquals(1, count("36 小时"))
        assertEquals(36, prefs.intervalHours)
        assertEquals(36, prefs.customIntervalHours)
        assertTrue(prefs.customIntervalMode)

        // 3. 切回预设「24 小时」：子项收起，但仍记住上次的 36 小时。
        compose.onNodeWithText("自动更新频率").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("24 小时").onLast().performClick()
        compose.waitForIdle()
        assertEquals(0, count("自定义更新频率"))
        assertFalse(prefs.customIntervalMode)
        assertEquals(24, prefs.intervalHours)
        assertEquals(36, prefs.customIntervalHours)

        // 4. 再切回「自定义」：恢复上次保存的 36 小时，仍不直接弹窗。
        compose.onNodeWithText("自动更新频率").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("自定义").onLast().performClick()
        compose.waitForIdle()
        assertEquals(0, count("间隔小时数（1–720）"))
        assertEquals(1, count("自定义更新频率"))
        assertEquals(1, count("36 小时"))
        assertTrue(prefs.customIntervalMode)
        assertEquals(36, prefs.intervalHours)

        // 5. 自定义模式下输入与预设相同的 12 确认：保持自定义模式，子项不收起。
        compose.onNodeWithText("自定义更新频率").performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performTextReplacement("12")
        compose.onNodeWithText("确认").performClick()
        compose.waitForIdle()
        assertTrue(prefs.customIntervalMode)
        assertEquals(12, prefs.customIntervalHours)
        assertEquals(12, prefs.intervalHours)
        assertEquals(1, count("自定义更新频率"))
        assertEquals(1, count("自定义"))
        assertEquals(1, count("12 小时"))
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
    fun `plugin keeps its presets and adds pure custom at the end`() {
        ProviderAutoUpdatePolicy.putIntervalHours(36)
        var choice: ProviderAutoUpdateChoice? = null
        setContent { choice = rememberProviderAutoUpdateChoice() }
        val c = choice!!
        assertEquals(
            listOf("不开启", "1 小时", "2 小时", "6 小时", "12 小时", "24 小时", "自定义"),
            c.items,
        )
        assertEquals(6, c.selectedIndex)
        assertTrue(c.isCustom)
        assertEquals(36, c.customHours)
        assertEquals("36 小时", c.currentLabel)
    }

    @Test
    fun `plugin setup dropdown expands custom row without auto dialog and restores custom hours`() {
        ProviderAutoUpdatePolicy.putIntervalHours(6)
        setContent {
            Scaffold {
                Card {
                    SetupProviderAutoUpdateSection()
                }
            }
        }
        assertEquals(0, count("自定义更新频率"))

        // 下拉选「自定义」：切到 isCustom = true 并展开子项，不自动弹窗。
        compose.onNodeWithText("自动更新插件").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("自定义").onLast().performClick()
        compose.waitForIdle()
        assertEquals(0, count("间隔小时数（1–720）"))
        assertEquals(1, count("自定义更新频率"))
        assertEquals(1, count("6 小时"))
        assertTrue(ProviderAutoUpdatePolicy.isCustomMode())
        assertEquals(6, ProviderAutoUpdatePolicy.intervalHours())

        // 点按展开的子项弹窗并输入 48 确认保存。
        compose.onNodeWithText("自定义更新频率").performClick()
        compose.waitForIdle()
        assertEquals(1, count("间隔小时数（1–720）"))
        compose.onNode(hasSetTextAction()).performTextReplacement("48")
        compose.onNodeWithText("确认").performClick()
        compose.waitForIdle()
        assertEquals(0, count("间隔小时数（1–720）"))
        assertEquals(1, count("48 小时"))
        assertEquals(48, ProviderAutoUpdatePolicy.intervalHours())
        assertEquals(48, ProviderAutoUpdatePolicy.customIntervalHours())

        // 切回预设 12 小时后子项收起，再切回「自定义」恢复 48 小时。
        compose.onNodeWithText("自动更新插件").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("12 小时").onLast().performClick()
        compose.waitForIdle()
        assertEquals(0, count("自定义更新频率"))
        assertFalse(ProviderAutoUpdatePolicy.isCustomMode())
        assertEquals(12, ProviderAutoUpdatePolicy.intervalHours())

        compose.onNodeWithText("自动更新插件").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("自定义").onLast().performClick()
        compose.waitForIdle()
        assertEquals(1, count("自定义更新频率"))
        assertEquals(1, count("48 小时"))
        assertEquals(48, ProviderAutoUpdatePolicy.intervalHours())

        // 自定义模式下输入与预设相同的 12，仍保持自定义模式，子项不收起。
        compose.onNodeWithText("自定义更新频率").performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performTextReplacement("12")
        compose.onNodeWithText("确认").performClick()
        compose.waitForIdle()
        assertTrue(ProviderAutoUpdatePolicy.isCustomMode())
        assertEquals(1, count("自定义更新频率"))
        assertEquals(1, count("12 小时"))
    }

    @Test
    fun `plugin tile popup keeps pure custom item and opens dialog directly`() {
        ProviderAutoUpdatePolicy.putIntervalHours(6)
        setContent {
            AutoUpdateTile(
                autoUpdate = rememberProviderAutoUpdateChoice(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        assertEquals(1, count("每 6 小时"))

        compose.onNodeWithText("插件自动更新").performClick()
        compose.waitForIdle()
        assertEquals(1, count("自定义"))
        assertEquals(0, count("自定义（6 小时）"))

        compose.onAllNodesWithText("自定义").onLast().performClick()
        compose.waitForIdle()
        assertEquals(1, count("间隔小时数（1–720）"))

        compose.onNode(hasSetTextAction()).performTextReplacement("72")
        compose.onNodeWithText("确认").performClick()
        compose.waitForIdle()
        assertEquals(1, count("每 72 小时"))
        assertTrue(ProviderAutoUpdatePolicy.isCustomMode())
        assertEquals(72, ProviderAutoUpdatePolicy.customIntervalHours())
        assertEquals(72, ProviderAutoUpdatePolicy.intervalHours())
    }
}
