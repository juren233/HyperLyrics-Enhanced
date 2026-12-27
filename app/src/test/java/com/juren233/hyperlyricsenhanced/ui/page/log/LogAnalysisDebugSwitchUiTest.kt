/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.ui.page.log

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.work.Configuration
import androidx.work.WorkManager
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.component.LocalModuleSwitchRunner
import com.juren233.hyperlyricsenhanced.ui.navigation.LocalNavigator
import com.juren233.hyperlyricsenhanced.ui.navigation.Navigator
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import com.juren233.hyperlyricsenhanced.update.ModuleBuildVariant
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateChannel
import com.juren233.hyperlyricsenhanced.update.ModuleUpdatePrefs
import com.juren233.hyperlyricsenhanced.update.ModuleUpdater
import com.juren233.hyperlyricsenhanced.utils.loganalysis.LogFinding
import com.juren233.hyperlyricsenhanced.utils.loganalysis.StartupComponent
import com.juren233.hyperlyricsenhanced.utils.loganalysis.SystemFeature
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

/**
 * 日志分析里 release 包的反馈按钮：每种会出这个按钮的结论都显示「立即切换至 Debug 包」，
 * 点了和设置页的切换同一套（记下要 Debug 包，再按所选通道切换），不再打开下载页。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
class LogAnalysisDebugSwitchUiTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app get() = RuntimeEnvironment.getApplication()
    private var controller: ActivityController<ComponentActivity>? = null
    private val requests = mutableListOf<ModuleUpdater.Request>()
    private var outcome: ModuleUpdater.Outcome = ModuleUpdater.Outcome.UpToDate

    @Before
    fun setUp() {
        assumeTrue(runCatching { app.getString(R.string.module_update_switch_to_debug) }.isSuccess)
        runCatching { WorkManager.initialize(app, Configuration.Builder().build()) }
        app.getSharedPreferences(ModuleUpdatePrefs.PREF_NAME, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        controller?.let(ComposeMainDispatcher::closeActivity)
    }

    private fun show(finding: LogFinding) {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(
                    LocalNavigator provides Navigator(mutableListOf()),
                    LocalModuleSwitchRunner provides { _, request ->
                        requests += request
                        outcome
                    },
                ) {
                    FindingDetails(finding, startPadding = 0.dp, onReanalyze = {}, initiallyShowEvidence = false)
                }
            }
        }
        compose.waitForIdle()
    }

    private fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    private val releaseFindings = listOf(
        LogFinding.SystemUiStartupFailed(listOf(StartupComponent.LYRIC_SOURCE), emptyList(), debugBuild = false),
        LogFinding.FeatureUnsupported(SystemFeature.ISLAND_COVER_STYLE, emptyList(), debugBuild = false),
        LogFinding.FeatureUnsupported(SystemFeature.NARROW_LATIN_FONT, emptyList(), debugBuild = false),
        LogFinding.TranslationCacheFailing(emptyList(), debugBuild = false),
        LogFinding.UnrecognizedProblems(errorCount = 2, warningCount = 1, debugBuild = false),
    )

    @Test
    fun `every release finding with a feedback button switches to the debug package`() {
        releaseFindings.forEach { finding ->
            requests.clear()
            app.getSharedPreferences(ModuleUpdatePrefs.PREF_NAME, Context.MODE_PRIVATE).edit().clear().commit()
            show(finding)
            assertEquals(finding.toString(), 1, count("立即切换至 Debug 包"))
            assertEquals(finding.toString(), 0, count("下载 debug 包"))

            compose.onNodeWithText("立即切换至 Debug 包").performClick()
            compose.waitForIdle()

            assertEquals(
                finding.toString(),
                listOf<ModuleUpdater.Request>(ModuleUpdater.Request.SwitchVariant(ModuleBuildVariant.DEBUG)),
                requests,
            )
            assertTrue("应同时打开「Debug 调试包」", ModuleUpdatePrefs(app).debugPreferred)
            controller?.let(ComposeMainDispatcher::closeActivity)
            controller = null
        }
    }

    @Test
    fun `follows the selected channel and shows cannot switch on a downgrade`() {
        val targetChannel = if (ModuleUpdater.installedChannel == ModuleUpdateChannel.STABLE) {
            ModuleUpdateChannel.BETA
        } else {
            ModuleUpdateChannel.STABLE
        }
        ModuleUpdatePrefs(app).channel = targetChannel
        outcome = ModuleUpdater.Outcome.Downgrade("8.5.0", 250000)
        show(LogFinding.UnrecognizedProblems(errorCount = 1, warningCount = 0, debugBuild = false))

        compose.onNodeWithText("立即切换至 Debug 包").performClick()
        compose.waitForIdle()

        assertEquals(
            listOf<ModuleUpdater.Request>(ModuleUpdater.Request.SwitchChannel(targetChannel, ModuleBuildVariant.DEBUG)),
            requests,
        )
        assertEquals(1, count("无法切换"))
    }
}
