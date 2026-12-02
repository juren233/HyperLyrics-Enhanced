/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.ui.page

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.work.Configuration
import androidx.work.WorkManager
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateChannel
import com.juren233.hyperlyricsenhanced.update.ModuleUpdatePrefs
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 「更新」分类里随状态出现/消失的子项要走全 App 统一的展开收起过渡（SectionEnter/SectionExit），
 * 不能一帧之内直接消失。做法：暂停动画时钟，触发隐藏后只往前走 100ms，这一行应该还在（正在收起），
 * 走完整段动画后才没有。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
class ModuleUpdateSettingsAnimationTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    /** [installedChannel]：假定装着的包属于哪个通道；和所选通道相同时才显示「立即切换至 Debug / Release 包」。 */
    private fun show(
        channel: ModuleUpdateChannel,
        debugPreferred: Boolean,
        installedChannel: ModuleUpdateChannel = channel,
        intervalHours: Int = ModuleUpdatePrefs.DEFAULT_INTERVAL_HOURS,
        customIntervalMode: Boolean = false,
    ) {
        val app = RuntimeEnvironment.getApplication()
        // 界面要取 App 文案，只有带 -PhleTestResources 运行时才有资源；平时跳过。
        assumeTrue(runCatching { app.getString(R.string.module_update_title) }.isSuccess)
        runCatching { WorkManager.initialize(app, Configuration.Builder().build()) }
        app.getSharedPreferences(ModuleUpdatePrefs.PREF_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        ModuleUpdatePrefs(app).apply {
            this.channel = channel
            this.debugPreferred = debugPreferred
            this.intervalHours = intervalHours
            this.customIntervalMode = customIntervalMode
            if (customIntervalMode) this.customIntervalHours = intervalHours
        }
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent { ThemeUtils.MiuixThemeWrapper { ModuleUpdateSettingsCard(installedChannel = installedChannel) } }
        compose.waitForIdle()
    }

    private fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    @Test
    fun `打开 Debug 调试包后立即切换那一行要收起而不是一下消失`() {
        // 单测跑的是 Debug 包：「Debug 调试包」关着时会显示「立即切换至 Release 包」。
        assumeTrue(BuildConfig.DEBUG)
        show(ModuleUpdateChannel.STABLE, debugPreferred = false)
        assertEquals(1, count(SWITCH_TO_RELEASE))

        compose.mainClock.autoAdvance = false
        compose.onNodeWithText(DEBUG_TITLE).performClick()
        compose.mainClock.advanceTimeBy(100)
        assertEquals("动画进行中这一行还应在", 1, count(SWITCH_TO_RELEASE))

        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(0, count(SWITCH_TO_RELEASE))
    }

    @Test
    fun `通道改回不开启后频率和调试包两行要收起而不是一下消失`() {
        show(ModuleUpdateChannel.STABLE, debugPreferred = BuildConfig.DEBUG)
        assertEquals(1, count(INTERVAL_TITLE))
        assertEquals(1, count(DEBUG_TITLE))

        compose.onNodeWithText(MODULE_UPDATE_TITLE).performClick()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onAllNodesWithText(CHANNEL_OFF)
            .fetchSemanticsNodes()
            .let { assumeTrue("下拉菜单没弹出来", it.isNotEmpty()) }
        compose.onAllNodesWithText(CHANNEL_OFF)[0].performClick()
        compose.mainClock.advanceTimeBy(100)
        assertEquals("动画进行中频率这一行还应在", 1, count(INTERVAL_TITLE))
        assertEquals("动画进行中调试包这一行还应在", 1, count(DEBUG_TITLE))

        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(0, count(INTERVAL_TITLE))
        assertEquals(0, count(DEBUG_TITLE))
    }

    @Test
    fun `频率从自定义切回预设后自定义更新频率行要收起而不是一下消失`() {
        show(
            channel = ModuleUpdateChannel.STABLE,
            debugPreferred = BuildConfig.DEBUG,
            intervalHours = 36,
            customIntervalMode = true,
        )
        assertEquals(1, count(CUSTOM_INTERVAL_TITLE))

        compose.onNodeWithText(INTERVAL_TITLE).performClick()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onAllNodesWithText(INTERVAL_24H)
            .fetchSemanticsNodes()
            .let { assumeTrue("下拉菜单没弹出来", it.isNotEmpty()) }
        compose.onAllNodesWithText(INTERVAL_24H)[0].performClick()
        compose.mainClock.advanceTimeBy(100)
        assertEquals("动画进行中自定义更新频率这一行还应在", 1, count(CUSTOM_INTERVAL_TITLE))

        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(0, count(CUSTOM_INTERVAL_TITLE))
    }

    private companion object {
        const val MODULE_UPDATE_TITLE = "模块自动更新"
        const val CHANNEL_OFF = "不开启"
        const val INTERVAL_TITLE = "自动更新频率"
        const val INTERVAL_24H = "24 小时"
        const val CUSTOM_INTERVAL_TITLE = "自定义更新频率"
        const val DEBUG_TITLE = "Debug 调试包"
        const val SWITCH_TO_RELEASE = "立即切换至 Release 包"
    }
}
