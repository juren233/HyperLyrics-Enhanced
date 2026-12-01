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
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import com.juren233.hyperlyricsenhanced.update.ModuleBuildVariant
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateChannel
import com.juren233.hyperlyricsenhanced.update.ModuleUpdatePrefs
import com.juren233.hyperlyricsenhanced.update.ModuleUpdater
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
 * 装的包和「模块自动更新」选的通道不同时：不显示「立即切换至 Debug / Release 包」，改为「立即切换至某通道版本」；
 * 点它时当前构建号比所选通道新就不能切，弹窗说明原因；包类型跟随「Debug 调试包」。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
class ModuleChannelSwitchUiTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app get() = RuntimeEnvironment.getApplication()
    private var controller: ActivityController<ComponentActivity>? = null
    private val requests = mutableListOf<ModuleUpdater.Request>()
    private var outcome: ModuleUpdater.Outcome = ModuleUpdater.Outcome.UpToDate

    @Before
    fun setUp() {
        // 界面要取 App 文案，只有带 -PhleTestResources 运行时才有资源；平时跳过。
        assumeTrue(runCatching { app.getString(R.string.module_update_title) }.isSuccess)
        runCatching { WorkManager.initialize(app, Configuration.Builder().build()) }
        app.getSharedPreferences(ModuleUpdatePrefs.PREF_NAME, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        controller?.let(ComposeMainDispatcher::closeActivity)
    }

    private fun show(channel: ModuleUpdateChannel, debugPreferred: Boolean, installedChannel: ModuleUpdateChannel) {
        ModuleUpdatePrefs(app).apply {
            this.channel = channel
            this.debugPreferred = debugPreferred
        }
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                ModuleUpdateSettingsCard(
                    installedChannel = installedChannel,
                    runUpdate = { request ->
                        requests += request
                        outcome
                    },
                )
            }
        }
        compose.waitForIdle()
    }

    private fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    @Test
    fun `different channel shows switch to that channel instead of switch package`() {
        show(ModuleUpdateChannel.STABLE, debugPreferred = !BuildConfig.DEBUG, installedChannel = ModuleUpdateChannel.CANARY)
        assertEquals(1, count("立即切换至正式版"))
        assertEquals(0, count("立即切换至 Release 包"))
        assertEquals(0, count("立即切换至 Debug 包"))
    }

    @Test
    fun `each channel has its own wording`() {
        show(ModuleUpdateChannel.BETA, debugPreferred = false, installedChannel = ModuleUpdateChannel.CANARY)
        assertEquals(1, count("立即切换至 Beta 版本"))
    }

    @Test
    fun `canary wording`() {
        show(ModuleUpdateChannel.CANARY, debugPreferred = false, installedChannel = ModuleUpdateChannel.STABLE)
        assertEquals(1, count("立即切换至 Canary 版本"))
    }

    @Test
    fun `same channel keeps the package switch row and shows no channel row`() {
        assumeTrue(BuildConfig.DEBUG)
        show(ModuleUpdateChannel.STABLE, debugPreferred = false, installedChannel = ModuleUpdateChannel.STABLE)
        assertEquals(1, count("立即切换至 Release 包"))
        assertEquals(0, count("立即切换至正式版"))
    }

    @Test
    fun `switching follows the debug package choice`() {
        show(ModuleUpdateChannel.STABLE, debugPreferred = true, installedChannel = ModuleUpdateChannel.CANARY)
        compose.onNodeWithText("立即切换至正式版").performClick()
        compose.waitForIdle()
        assertEquals(listOf(ModuleUpdater.Request.SwitchChannel(ModuleUpdateChannel.STABLE, ModuleBuildVariant.DEBUG)), requests)

        requests.clear()
        compose.onNodeWithText("Debug 调试包").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("立即切换至正式版").performClick()
        compose.waitForIdle()
        assertEquals(listOf(ModuleUpdater.Request.SwitchChannel(ModuleUpdateChannel.STABLE, ModuleBuildVariant.RELEASE)), requests)
    }

    @Test
    fun `downgrade is explained in a dialog`() {
        outcome = ModuleUpdater.Outcome.Downgrade("8.4.1", 241011)
        show(ModuleUpdateChannel.STABLE, debugPreferred = false, installedChannel = ModuleUpdateChannel.CANARY)
        compose.onNodeWithText("立即切换至正式版").performClick()
        compose.waitForIdle()
        assertEquals(1, count("无法切换"))
        assertEquals(1, count("当前版本比所选通道版本更高，无法降级。"))
        // 行还在，只是点了才说明。
        assertEquals(1, count("立即切换至正式版"))

        compose.onNodeWithText("确认").performClick()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        assertEquals(0, count("无法切换"))
    }

    @Test
    fun `channel row collapses with the unified transition`() {
        show(ModuleUpdateChannel.STABLE, debugPreferred = false, installedChannel = ModuleUpdateChannel.CANARY)
        compose.onNodeWithText("模块自动更新").performClick()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onAllNodesWithText("不开启")
            .fetchSemanticsNodes()
            .let { assumeTrue("下拉菜单没弹出来", it.isNotEmpty()) }
        compose.onAllNodesWithText("不开启")[0].performClick()
        compose.mainClock.advanceTimeBy(100)
        assertEquals("动画进行中这一行还应在", 1, count("立即切换至正式版"))
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(0, count("立即切换至正式版"))
    }
}
