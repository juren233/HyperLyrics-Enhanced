/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.log

import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderItem
import com.juren233.hyperlyricsenhanced.provider.ProviderCatalogEntry
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.navigation.LocalNavigator
import com.juren233.hyperlyricsenhanced.ui.navigation.Navigator
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.OfficialProviderPendingRestartStore
import com.juren233.hyperlyricsenhanced.ui.page.main.LocalAppProcessKiller
import com.juren233.hyperlyricsenhanced.ui.page.main.OneTapRefreshSelectionPolicy
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import com.juren233.hyperlyricsenhanced.utils.loganalysis.LogFinding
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
import org.robolectric.shadows.ShadowToast

/**
 * 日志分析页「一键重启」通过共用入口同步更新待生效状态（使用 -PhleTestResources 跑）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
class LogAnalysisRestartUiTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app get() = RuntimeEnvironment.getApplication()
    private var controller: ActivityController<ComponentActivity>? = null

    @Before
    fun setUp() {
        OfficialProviderPendingRestartStore.resetForTest()
        ShadowToast.reset()
        assumeTrue(runCatching { app.getString(R.string.log_analysis_action_restart) }.isSuccess)
    }

    @After
    fun tearDown() {
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
        OfficialProviderPendingRestartStore.resetForTest()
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

    private fun providerItem(id: String): OfficialProviderItem {
        val definition = requireNotNull(OfficialProviderCatalog.definitionForId(id))
        return OfficialProviderItem(
            catalog = ProviderCatalogEntry(
                id = definition.id,
                displayName = definition.displayName,
                targetPackages = definition.targetPackages.toList(),
                available = true,
                versionName = "1.0.10",
                versionCode = 10,
            ),
            installedVersionCode = 10,
            installedVersionName = "1.0.10",
            enabled = true,
        )
    }

    private fun showRestartFinding(
        packages: List<String>,
        onReanalyze: () -> Unit = {},
        killProcesses: suspend (Collection<String>) -> Boolean,
    ) {
        val finding = LogFinding.StaleModule(
            processes = packages.map { pkg ->
                LogFinding.StaleProcess(
                    process = pkg,
                    packageName = pkg,
                    loadedVersionCode = 1L,
                    confirmedRunning = true,
                )
            },
            installedVersionCode = 2,
            evidence = emptyList(),
        )
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(
                    LocalNavigator provides Navigator(mutableListOf()),
                    LocalAppProcessKiller provides killProcesses,
                ) {
                    FindingDetails(
                        finding = finding,
                        startPadding = 0.dp,
                        onReanalyze = onReanalyze,
                        initiallyShowEvidence = false,
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun `confirming log analysis restart clears matching pending entry and keeps un-restarted entry`() {
        installApps(
            "com.netease.cloudmusic" to "网易云音乐",
            "com.tencent.qqmusic" to "QQ音乐",
        )
        OfficialProviderPendingRestartStore.record(providerItem("netease"), requiresScope = true)
        OfficialProviderPendingRestartStore.record(providerItem("qqmusic"), requiresScope = true)

        val killed = mutableListOf<List<String>>()
        var reanalyzeCalls = 0
        showRestartFinding(
            packages = listOf("com.netease.cloudmusic"),
            onReanalyze = { reanalyzeCalls++ },
            killProcesses = { pkgs ->
                killed += pkgs.toList()
                true
            },
        )

        compose.onNodeWithText("一键重启").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("确认").performClick()
        compose.waitUntil(timeoutMillis = 5000L) {
            shadowOf(Looper.getMainLooper()).idle()
            reanalyzeCalls == 1
        }
        compose.waitForIdle()

        assertEquals(
            listOf(listOf("com.netease.cloudmusic")),
            killed,
        )
        assertEquals(
            listOf("qqmusic"),
            OfficialProviderPendingRestartStore.state.value.entries.map { it.pluginId },
        )
    }

    @Test
    fun `partial or failed log analysis restart preserves pending entries`() {
        installApps(
            "com.tencent.qqmusic" to "QQ音乐",
            "com.miui.player" to "小米音乐",
        )
        OfficialProviderPendingRestartStore.record(providerItem("qqmusic"), requiresScope = true)

        val killed = mutableListOf<List<String>>()
        var reanalyzeCalls = 0
        showRestartFinding(
            packages = listOf("com.tencent.qqmusic"),
            onReanalyze = { reanalyzeCalls++ },
            killProcesses = { pkgs ->
                killed += pkgs.toList()
                true
            },
        )

        compose.onNodeWithText("一键重启").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("确认").performClick()
        compose.waitUntil(timeoutMillis = 5000L) {
            shadowOf(Looper.getMainLooper()).idle()
            reanalyzeCalls == 1
        }
        compose.waitForIdle()

        assertEquals(
            listOf("qqmusic"),
            OfficialProviderPendingRestartStore.state.value.entries.map { it.pluginId },
        )

        ComposeMainDispatcher.closeActivity(controller!!)
        controller = null
        killed.clear()

        // 仅重启系统界面时，音乐 App 插件待生效条目仍保留。
        showRestartFinding(
            packages = listOf(OneTapRefreshSelectionPolicy.SYSTEM_UI_PACKAGE),
            onReanalyze = { reanalyzeCalls++ },
            killProcesses = { pkgs ->
                killed += pkgs.toList()
                true
            },
        )
        compose.onNodeWithText("一键重启").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("确认").performClick()
        compose.waitUntil(timeoutMillis = 5000L) {
            shadowOf(Looper.getMainLooper()).idle()
            reanalyzeCalls == 2
        }
        compose.waitForIdle()

        assertEquals(
            listOf("qqmusic"),
            OfficialProviderPendingRestartStore.state.value.entries.map { it.pluginId },
        )

        ComposeMainDispatcher.closeActivity(controller!!)
        controller = null
        killed.clear()
        ShadowToast.reset()

        showRestartFinding(
            packages = listOf("com.tencent.qqmusic", "com.miui.player"),
            killProcesses = { pkgs ->
                killed += pkgs.toList()
                false
            },
        )

        compose.onNodeWithText("一键重启").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("确认").performClick()
        compose.waitUntil(timeoutMillis = 5000L) {
            shadowOf(Looper.getMainLooper()).idle()
            ShadowToast.shownToastCount() == 1
        }
        compose.waitForIdle()

        assertEquals(
            listOf("qqmusic"),
            OfficialProviderPendingRestartStore.state.value.entries.map { it.pluginId },
        )
    }
}
