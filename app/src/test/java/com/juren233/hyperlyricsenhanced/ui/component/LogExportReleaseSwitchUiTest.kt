/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.ui.component

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.work.Configuration
import androidx.work.WorkManager
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import com.juren233.hyperlyricsenhanced.update.ModuleBuildVariant
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateChannel
import com.juren233.hyperlyricsenhanced.update.ModuleUpdatePrefs
import com.juren233.hyperlyricsenhanced.update.ModuleUpdater
import com.juren233.hyperlyricsenhanced.utils.LogExportSource
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/**
 * Release 包导出日志时的「当前为 release 版本」弹窗：点「立即切换至 Debug 包」和设置页打开「Debug 调试包」后点「立即切换」一样，
 * 记下要 Debug 包，再走模块更新的切换（进度弹窗和通知由它显示），不再打开下载页。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
class LogExportReleaseSwitchUiTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app get() = RuntimeEnvironment.getApplication()
    private var controller: ActivityController<ComponentActivity>? = null
    private val requests = mutableListOf<ModuleUpdater.Request>()
    private var outcome: ModuleUpdater.Outcome = ModuleUpdater.Outcome.UpToDate
    private var exported = false

    @Before
    fun setUp() {
        assumeTrue(runCatching { app.getString(R.string.log_export_guide_release_title) }.isSuccess)
        runCatching { WorkManager.initialize(app, Configuration.Builder().build()) }
        app.getSharedPreferences(ModuleUpdatePrefs.PREF_NAME, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        controller?.let(ComposeMainDispatcher::closeActivity)
    }

    /** 以 Release 包的身份点「导出全部日志」，弹出引导弹窗后点「立即切换至 Debug 包」。 */
    private fun exportOnReleaseAndSwitch(channel: ModuleUpdateChannel) {
        ModuleUpdatePrefs(app).channel = channel
        val state = LogExportGuideState()
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(
                    LocalModuleSwitchRunner provides { _, request ->
                        requests += request
                        outcome
                    },
                ) {
                    LogExportGuideDialog(state = state)
                }
            }
        }
        compose.runOnIdle {
            state.request(app, LogExportSource.EXPORT_ALL, debugBuild = false) { exported = true }
        }
        compose.waitForIdle()
        assertEquals(1, count("当前为 release 版本"))
        compose.onNodeWithText("立即切换至 Debug 包").performClick()
        compose.waitForIdle()
    }

    private fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    @Test
    fun `auto update off switches this build to the debug package`() {
        exportOnReleaseAndSwitch(ModuleUpdateChannel.OFF)

        assertEquals(listOf<ModuleUpdater.Request>(ModuleUpdater.Request.SwitchVariant(ModuleBuildVariant.DEBUG)), requests)
        assertTrue("应同时打开「Debug 调试包」", ModuleUpdatePrefs(app).debugPreferred)
        assertFalse("切换不是导出日志", exported)
        assertEquals("弹窗应收起", 0, count("当前为 release 版本"))
    }

    @Test
    fun `when the selected channel differs from the installed one it switches to that channel's debug package`() {
        val targetChannel = if (ModuleUpdater.installedChannel == ModuleUpdateChannel.STABLE) {
            ModuleUpdateChannel.BETA
        } else {
            ModuleUpdateChannel.STABLE
        }
        exportOnReleaseAndSwitch(targetChannel)

        assertEquals(
            listOf<ModuleUpdater.Request>(ModuleUpdater.Request.SwitchChannel(targetChannel, ModuleBuildVariant.DEBUG)),
            requests,
        )
    }

    @Test
    fun `a downgrade shows the same cannot switch dialog as settings`() {
        outcome = ModuleUpdater.Outcome.Downgrade("8.4.1", 241011)
        exportOnReleaseAndSwitch(ModuleUpdateChannel.STABLE)

        assertEquals(1, count("无法切换"))
    }
}
