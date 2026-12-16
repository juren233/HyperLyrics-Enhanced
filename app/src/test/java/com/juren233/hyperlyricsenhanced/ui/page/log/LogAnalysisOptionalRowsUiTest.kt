/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.ui.page.log

import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.navigation.LocalNavigator
import com.juren233.hyperlyricsenhanced.ui.navigation.Navigator
import com.juren233.hyperlyricsenhanced.ui.page.main.LocalAppProcessKiller
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import com.juren233.hyperlyricsenhanced.utils.loganalysis.LogAnalysisEnvironment
import com.juren233.hyperlyricsenhanced.utils.loganalysis.LogAnalysisReport
import com.juren233.hyperlyricsenhanced.utils.loganalysis.LogAnalyzer
import com.juren233.hyperlyricsenhanced.utils.loganalysis.LogCheck
import com.juren233.hyperlyricsenhanced.utils.loganalysis.LogCheckSkipReason
import com.juren233.hyperlyricsenhanced.utils.loganalysis.LogCheckStatus
import com.juren233.hyperlyricsenhanced.utils.loganalysis.ModuleLogScan
import com.juren233.hyperlyricsenhanced.utils.loganalysis.ModuleLogSourceStatus
import org.junit.After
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
class LogAnalysisOptionalRowsUiTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app get() = RuntimeEnvironment.getApplication()
    private var controller: ActivityController<ComponentActivity>? = null

    @Before
    fun setUp() {
        assumeTrue(runCatching { app.getString(R.string.log_analysis_title) }.isSuccess)
    }

    @After
    fun tearDown() {
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
    }

    private fun env(
        listener: Boolean,
        logSource: ModuleLogSourceStatus = ModuleLogSourceStatus.Ok,
        activePlayerPackage: String? = "com.apple.android.music",
        dynamicIsland: Boolean = false,
        aodFocus: Boolean = false,
    ) = LogAnalysisEnvironment(
        installedVersionCode = 2,
        logSource = logSource,
        moduleServiceBound = true,
        scope = setOf(LogAnalyzer.SYSTEM_UI, "com.apple.android.music"),
        pluginScopeTargets = setOf("com.apple.android.music"),
        runningTargets = null,
        pidsOfProcess = { emptySet() },
        activePlayerPackage = activePlayerPackage,
        installedPluginIds = setOf("applemusic"),
        enabledPluginIds = setOf("applemusic"),
        dynamicIslandEnabled = dynamicIsland,
        aodFocusNotificationEnabled = aodFocus,
        hasPostNotificationPermission = true,
        hasNotificationListenerAccess = listener,
    )

    private fun report(env: LogAnalysisEnvironment): LogAnalysisReport =
        LogAnalyzer.report(ModuleLogScan(), env)

    private fun show(report: LogAnalysisReport) {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(
                    LocalNavigator provides Navigator(mutableListOf()),
                    LocalAppProcessKiller provides { true },
                ) {
                    LogAnalysisPageContent(
                        state = LogAnalysisUiState(report),
                        onAnalyze = {},
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun `optional notification listener row shows not enabled and opens settings when tapped`() {
        val report = report(env(listener = false))
        assertEquals(LogCheckStatus.SKIPPED, report[LogCheck.NOTIFICATION].status)
        assertEquals(LogCheckSkipReason.NOTIFICATION_LISTENER_OPTIONAL, report[LogCheck.NOTIFICATION].skipReason)
        show(report)

        compose.onNodeWithText("未开启").assertIsDisplayed()
        compose.onNodeWithText("点击此处去开启").assertIsDisplayed()
        compose.onNodeWithText("点击此处去开启").performClick()
        compose.waitForIdle()

        val intent = shadowOf(controller!!.get()).nextStartedActivity
        assertEquals(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, intent.action)
    }

    @Test
    fun `optional notification listener enabled shows pass summary`() {
        val report = report(env(listener = true))
        assertEquals(LogCheckStatus.PASS, report[LogCheck.NOTIFICATION].status)
        show(report)

        compose.onNodeWithText("已开启通知使用权").assertIsDisplayed()
    }

    @Test
    fun `plugin row without listener or root explains requires notification access and is not clickable`() {
        val report = report(
            env(
                listener = false,
                logSource = ModuleLogSourceStatus.NoRoot,
                activePlayerPackage = null,
            ),
        )
        assertEquals(LogCheckStatus.SKIPPED, report[LogCheck.PLUGIN].status)
        assertEquals(LogCheckSkipReason.PLAYBACK_DETECTION_UNAVAILABLE, report[LogCheck.PLUGIN].skipReason)
        show(report)

        compose.onNodeWithText("需要通知使用权").assertIsDisplayed()
        compose.onNodeWithText("需要通知使用权").performClick()
        compose.waitForIdle()
        assertNull(shadowOf(controller!!.get()).nextStartedActivity)
    }
}
