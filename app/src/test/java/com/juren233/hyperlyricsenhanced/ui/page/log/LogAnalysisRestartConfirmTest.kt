/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.log

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.res.Configuration
import android.os.Looper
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
import com.juren233.hyperlyricsenhanced.utils.loganalysis.FeatureSwitches
import com.juren233.hyperlyricsenhanced.utils.loganalysis.LogAnalysisEnvironment
import com.juren233.hyperlyricsenhanced.utils.loganalysis.LogAnalyzer
import com.juren233.hyperlyricsenhanced.utils.loganalysis.LogFinding
import com.juren233.hyperlyricsenhanced.utils.loganalysis.ModuleLogScan
import com.juren233.hyperlyricsenhanced.utils.loganalysis.ModuleLogSourceStatus
import java.util.Locale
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/**
 * 日志分析「重启进程」确认弹窗说明文案：
 * 按目标进程（仅音乐 App / 仅系统界面 / 两者都有）与分析得出的 root 状态（有 / 无）区分显示。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
class LogAnalysisRestartConfirmTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app get() = RuntimeEnvironment.getApplication()
    private var controller: ActivityController<ComponentActivity>? = null

    @Before
    fun setUp() {
        assumeTrue(runCatching { app.getString(R.string.log_analysis_action_restart) }.isSuccess)
    }

    @After
    fun tearDown() {
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
    }

    private fun localizedContext(locale: Locale): Context {
        val config = Configuration(app.resources.configuration)
        config.setLocale(locale)
        return app.createConfigurationContext(config)
    }

    private fun installApps(vararg packages: Pair<String, String>) {
        val shadowPm = shadowOf(app.packageManager)
        packages.forEach { (pkg, label) ->
            shadowPm.installPackage(
                PackageInfo().apply {
                    packageName = pkg
                    applicationInfo = ApplicationInfo().apply {
                        packageName = pkg
                        nonLocalizedLabel = label
                    }
                },
            )
        }
    }

    @Test
    fun `confirm summary distinguishes package combinations and root status in zh and en`() {
        installApps(
            "com.android.systemui" to "System UI",
            "com.apple.android.music" to "Apple Music",
        )
        val zhContext = localizedContext(Locale.SIMPLIFIED_CHINESE)
        val enContext = localizedContext(Locale.ENGLISH)

        // 1. 仅音乐 App
        assertEquals(
            "Apple Music 会被关闭，需要重新打开。",
            restartConfirmSummary(zhContext, listOf("com.apple.android.music"), hasRoot = true),
        )
        assertEquals(
            "需要 root 权限。Apple Music 会被关闭，需要重新打开。",
            restartConfirmSummary(zhContext, listOf("com.apple.android.music"), hasRoot = false),
        )
        assertEquals(
            "Apple Music will be closed and will need to be reopened.",
            restartConfirmSummary(enContext, listOf("com.apple.android.music"), hasRoot = true),
        )
        assertEquals(
            "Needs root. Apple Music will be closed and will need to be reopened.",
            restartConfirmSummary(enContext, listOf("com.apple.android.music"), hasRoot = false),
        )

        // 2. 仅系统界面
        assertEquals(
            "系统界面会闪一下。",
            restartConfirmSummary(zhContext, listOf(LogAnalyzer.SYSTEM_UI), hasRoot = true),
        )
        assertEquals(
            "需要 root 权限。系统界面会闪一下。",
            restartConfirmSummary(zhContext, listOf(LogAnalyzer.SYSTEM_UI), hasRoot = false),
        )
        assertEquals(
            "System UI will flicker.",
            restartConfirmSummary(enContext, listOf(LogAnalyzer.SYSTEM_UI), hasRoot = true),
        )
        assertEquals(
            "Needs root. System UI will flicker.",
            restartConfirmSummary(enContext, listOf(LogAnalyzer.SYSTEM_UI), hasRoot = false),
        )

        // 3. 系统界面 + 音乐 App 两者都有
        val both = listOf(LogAnalyzer.SYSTEM_UI, "com.apple.android.music")
        assertEquals(
            "系统界面会闪一下。Apple Music 会被关闭，需要重新打开。",
            restartConfirmSummary(zhContext, both, hasRoot = true),
        )
        assertEquals(
            "需要 root 权限。系统界面会闪一下。Apple Music 会被关闭，需要重新打开。",
            restartConfirmSummary(zhContext, both, hasRoot = false),
        )
        assertEquals(
            "System UI will flicker. Apple Music will be closed and will need to be reopened.",
            restartConfirmSummary(enContext, both, hasRoot = true),
        )
        assertEquals(
            "Needs root. System UI will flicker. Apple Music will be closed and will need to be reopened.",
            restartConfirmSummary(enContext, both, hasRoot = false),
        )
    }

    @Test
    fun `hasRoot flows from LogAnalyzer report to restart confirmation dialog UI`() {
        installApps(
            "com.android.systemui" to "系统界面",
            "com.apple.android.music" to "Apple Music",
        )
        val envBase = LogAnalysisEnvironment(
            installedVersionCode = 2,
            logSource = ModuleLogSourceStatus.Ok,
            moduleServiceBound = true,
            scope = setOf(LogAnalyzer.SYSTEM_UI, "com.apple.android.music"),
            pluginScopeTargets = setOf("com.apple.android.music"),
            runningTargets = null,
            pidsOfProcess = { setOf(100) },
            activePlayerPackage = "com.apple.android.music",
            installedPluginIds = setOf("apple_music"),
            enabledPluginIds = setOf("apple_music"),
            dynamicIslandEnabled = true,
            aodFocusNotificationEnabled = false,
            hasPostNotificationPermission = true,
            hasNotificationListenerAccess = true,
            featureSwitches = FeatureSwitches(),
        )
        val staleFinding = LogFinding.StaleModule(
            processes = listOf(
                LogFinding.StaleProcess("com.apple.android.music", "com.apple.android.music", 1L, true),
            ),
            installedVersionCode = 2,
            evidence = emptyList(),
        )

        val reportWithRoot = LogAnalyzer.report(listOf(staleFinding), envBase.copy(logSource = ModuleLogSourceStatus.Ok))
        assertEquals(true, reportWithRoot.hasRoot)

        val reportWithoutRoot = LogAnalyzer.report(listOf(staleFinding), envBase.copy(logSource = ModuleLogSourceStatus.NoRoot))
        assertEquals(false, reportWithoutRoot.hasRoot)

        // 先测无 root 的报告弹窗（来自 LogAnalysisReport.hasRoot = false）
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(
                    LocalNavigator provides Navigator(mutableListOf()),
                    LocalAppProcessKiller provides { true },
                ) {
                    LogAnalysisPageContent(
                        state = LogAnalysisUiState(reportWithoutRoot),
                        onAnalyze = {},
                    )
                }
            }
        }
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        compose.onNodeWithText("一键重启").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("需要 root 权限。Apple Music 会被关闭，需要重新打开。").assertIsDisplayed()

        ComposeMainDispatcher.closeActivity(controller!!)
        controller = null

        // 再测有 root 的报告弹窗（不显示「需要 root 权限」）
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(
                    LocalNavigator provides Navigator(mutableListOf()),
                    LocalAppProcessKiller provides { true },
                ) {
                    LogAnalysisPageContent(
                        state = LogAnalysisUiState(reportWithRoot),
                        onAnalyze = {},
                    )
                }
            }
        }
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idle()
        compose.onNodeWithText("一键重启").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Apple Music 会被关闭，需要重新打开。").assertIsDisplayed()
    }
}
