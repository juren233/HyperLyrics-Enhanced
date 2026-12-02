/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.ui.page.hooksettings

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.PrefsBridge
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderItem
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderUiState
import com.juren233.hyperlyricsenhanced.provider.ProviderCatalogEntry
import com.juren233.hyperlyricsenhanced.provider.ProviderCatalogRelease
import com.juren233.hyperlyricsenhanced.provider.ProviderPackManifest
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.navigation.LocalNavigator
import com.juren233.hyperlyricsenhanced.ui.navigation.Navigator
import com.juren233.hyperlyricsenhanced.ui.page.main.OneTapRefreshSelectionPolicy
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

/**
 * 「Lyricon 配置」插件管理页待重启浮动卡与跨页衔接界面测试（使用 -PhleTestResources 跑）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
class LyricProviderPageUiTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var context: Context
    private var controller: ActivityController<ComponentActivity>? = null

    @Before
    fun setUp() {
        OfficialProviderPendingRestartStore.resetForTest()
        context = RuntimeEnvironment.getApplication()
        assumeTrue(runCatching { context.getString(R.string.title_lyric_provider) }.isSuccess)
        context.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE).edit(commit = true) { clear() }
        PrefsBridge.init(context)
        context.filesDir.listFiles()
            ?.filter { it.name.startsWith("hle-provider-") && it.name.endsWith(".hlp") }
            ?.forEach { it.delete() }
        // 移除内置 Apple Music 基线回退，避免干扰各用例预置的插件列表。
        PrefsBridge.putBoolean(OfficialProviderCatalog.removedKey(OfficialProviderCatalog.APPLE_MUSIC_PLUGIN_ID), true)
    }

    @After
    fun tearDown() {
        compose.mainClock.autoAdvance = true
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
        OfficialProviderPendingRestartStore.resetForTest()
    }

    private fun providerItem(
        id: String,
        installedVersionCode: Int = 10,
        enabled: Boolean = true,
        updateVersionCode: Int? = null,
        needsRepair: Boolean = false,
        restartPending: Boolean = false,
    ): OfficialProviderItem {
        val definition = requireNotNull(OfficialProviderCatalog.definitionForId(id))
        return OfficialProviderItem(
            catalog = ProviderCatalogEntry(
                id = definition.id,
                displayName = definition.displayName,
                targetPackages = definition.targetPackages.toList(),
                available = true,
                versionName = "1.0.${updateVersionCode ?: installedVersionCode}",
                versionCode = updateVersionCode ?: installedVersionCode,
            ),
            installedVersionCode = installedVersionCode,
            installedVersionName = "1.0.$installedVersionCode",
            enabled = enabled,
            needsRepair = needsRepair,
            selectedRelease = updateVersionCode?.let { code ->
                ProviderCatalogRelease(
                    versionCode = code,
                    versionName = "1.0.$code",
                    assetUrl = "https://github.com/juren233/HLE-Providers/releases/download/v$code/$id.hlp",
                    sha256 = "e".repeat(64),
                )
            },
            restartPending = restartPending,
            displayVersionName = "1.0.$installedVersionCode",
        )
    }

    private fun manifest(id: String, versionCode: Int = 20): ProviderPackManifest {
        val definition = requireNotNull(OfficialProviderCatalog.definitionForId(id))
        return ProviderPackManifest(
            schemaVersion = 1,
            pluginApiVersion = OfficialProviderCatalog.PLUGIN_API_VERSION,
            pluginId = id,
            displayName = definition.displayName,
            versionName = "1.0.$versionCode",
            versionCode = versionCode,
            minCoreVersionCode = 1,
            entryClass = "com.example.Entry",
            providerPackageName = OfficialProviderCatalog.OFFICIAL_PROVIDER_PACKAGE_PREFIX + id,
            targetPackages = definition.targetPackages.toList(),
            classesSha256 = "f".repeat(64),
        )
    }

    private fun launchPage(
        items: List<OfficialProviderItem>,
        permissionName: String? = null,
        permissionGranted: Boolean = true,
        isPermissionGrantedCheck: () -> Boolean = { permissionGranted },
        installedApps: Map<String, String> = emptyMap(),
        installedAppsProvider: () -> Map<String, String> = { installedApps },
        onLoadInstalledApps: () -> Unit = {},
        scopes: Set<String>? = emptySet(),
        scopesProvider: () -> Set<String>? = { scopes },
        onReadScopes: () -> Unit = {},
        downloadAndInstall: suspend (Context, OfficialProviderItem) -> ProviderPackManifest = { _, item ->
            manifest(item.catalog.id, versionCode = (item.selectedRelease?.versionCode ?: 20))
        },
        repairProvider: suspend (Context, OfficialProviderItem) -> ProviderPackManifest = { _, item ->
            manifest(item.catalog.id, versionCode = item.installedVersionCode)
        },
        killTargetProcesses: suspend (Collection<String>) -> Boolean = { true },
    ) {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(LocalNavigator provides Navigator(mutableListOf())) {
                    LyricProviderScreen(
                        loadLocalState = { _, _, officialFlow ->
                            officialFlow.value = OfficialProviderUiState(items = items)
                        },
                        syncInstalled = { _, _, _ -> },
                        resolvePermission = { permissionName },
                        isPermissionGranted = { _, _ -> isPermissionGrantedCheck() },
                        loadInstalledMusicApps = {
                            onLoadInstalledApps()
                            installedAppsProvider()
                        },
                        readCurrentScopes = {
                            onReadScopes()
                            scopesProvider()
                        },
                        downloadAndInstall = downloadAndInstall,
                        repairProvider = repairProvider,
                        killTargetProcesses = killTargetProcesses,
                        clearPluginHealthMarkers = { _, _ -> },
                        clearRemovedPluginState = { _, _ -> },
                    )
                }
            }
        }
    }

    private fun isSwitchMatcher(): SemanticsMatcher =
        SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch) or isToggleable()

    @Test
    fun `cross page handoff shows management pending card and one tap refresh kills targets directly without dialog`() {
        val killedBatches = mutableListOf<List<String>>()
        OfficialProviderPendingRestartStore.record(providerItem("netease"), requiresScope = true)

        launchPage(
            items = listOf(providerItem("netease")),
            installedApps = mapOf("com.netease.cloudmusic" to "网易云音乐"),
            scopes = setOf("com.android.systemui"),
            killTargetProcesses = { packages ->
                killedBatches += packages.toList()
                true
            },
        )
        compose.waitForIdle()

        compose.onNodeWithText("有 1 个插件改动，重启后生效").assertExists()
        compose.onNodeWithText("系统界面").assertExists()
        assertEquals(2, compose.onAllNodesWithText("网易云音乐").fetchSemanticsNodes().size)
        compose.onNodeWithText("以下音乐 App 缺少 LSPosed 作用域：网易云音乐").assertExists()

        // 点击「一键刷新」不再弹出二级勾选弹窗，直接强停目标进程并清空待重启卡。
        compose.onNodeWithText("一键刷新").performClick()
        compose.waitForIdle()

        assertEquals(0, compose.onAllNodesWithText("取消").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("所有音乐App").fetchSemanticsNodes().size)
        assertEquals(
            listOf(listOf(OneTapRefreshSelectionPolicy.SYSTEM_UI_PACKAGE, "com.netease.cloudmusic")),
            killedBatches,
        )
        assertEquals(0, compose.onAllNodesWithText("有 1 个插件改动，重启后生效").fetchSemanticsNodes().size)
    }

    @Test
    fun `one tap refresh failure keeps floating card visible and shows no-root snackbar`() {
        OfficialProviderPendingRestartStore.record(providerItem("netease"), requiresScope = true)

        launchPage(
            items = listOf(providerItem("netease")),
            installedApps = mapOf("com.netease.cloudmusic" to "网易云音乐"),
            scopes = setOf("com.android.systemui"),
            killTargetProcesses = { false },
        )
        compose.waitForIdle()

        compose.onNodeWithText("一键刷新").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("无root权限无法一键刷新").assertExists()
        compose.onNodeWithText("有 1 个插件改动，重启后生效").assertExists()
    }

    @Test
    fun `rapid clicks on one tap refresh while kill is in flight trigger only once`() {
        val gate = CompletableDeferred<Boolean>()
        var killCalls = 0
        OfficialProviderPendingRestartStore.record(providerItem("netease"), requiresScope = true)

        launchPage(
            items = listOf(providerItem("netease")),
            installedApps = mapOf("com.netease.cloudmusic" to "网易云音乐"),
            scopes = setOf("com.android.systemui"),
            killTargetProcesses = {
                killCalls++
                gate.await()
            },
        )
        compose.waitForIdle()

        compose.onNodeWithText("一键刷新").performClick()
        compose.waitForIdle()
        assertEquals(1, killCalls)
        compose.onNodeWithText("一键刷新").assertIsNotEnabled()

        compose.onNodeWithText("一键刷新").performClick()
        compose.waitForIdle()
        assertEquals(1, killCalls)

        gate.complete(true)
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("有 1 个插件改动，重启后生效").fetchSemanticsNodes().size)
    }

    @Test
    fun `disabling and removing plugin shows pending card without scope warning or old snackbar`() {
        launchPage(
            items = listOf(providerItem("netease", enabled = true)),
            installedApps = mapOf("com.netease.cloudmusic" to "网易云音乐"),
            scopes = emptySet(),
        )
        compose.waitForIdle()

        // 停用插件：弹出待重启浮动卡，绝不报缺少 LSPosed 作用域，也不弹旧 snackbar。
        compose.onAllNodes(isSwitchMatcher()).onFirst().performClick()
        compose.waitForIdle()

        compose.onNodeWithText("有 1 个插件改动，重启后生效").assertExists()
        compose.onNodeWithText("系统界面").assertExists()
        assertEquals(0, compose.onAllNodesWithText("缺少 LSPosed 作用域", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("更改已生效", substring = true).fetchSemanticsNodes().size)

        // 点「稍后」收起，再打开开关后重新唤出且正常提示缺失作用域。
        compose.onNodeWithText("稍后").performClick()
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("有 1 个插件改动，重启后生效").fetchSemanticsNodes().size)

        compose.onAllNodes(isSwitchMatcher()).onFirst().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("有 1 个插件改动，重启后生效").assertExists()
        compose.onNodeWithText("以下音乐 App 缺少 LSPosed 作用域：网易云音乐").assertExists()

        // 移除插件：弹出待重启卡（requiresScope = false），不报缺失作用域，也不弹「插件已移除」snackbar。
        compose.onNodeWithText("稍后").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("网易云音乐").onFirst().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("移除插件").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("有 1 个插件改动，重启后生效").assertExists()
        assertEquals(0, compose.onAllNodesWithText("缺少 LSPosed 作用域", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("插件已移除").fetchSemanticsNodes().size)
    }

    @Test
    fun `update repair and applyNow synchronize pending restart store without old success snackbars`() {
        launchPage(
            items = listOf(
                providerItem("netease", installedVersionCode = 10, updateVersionCode = 11),
                providerItem("qqmusic", installedVersionCode = 10, needsRepair = true, restartPending = true),
            ),
            installedApps = mapOf(
                "com.netease.cloudmusic" to "网易云音乐",
                "com.tencent.qqmusic" to "QQ音乐",
            ),
            scopes = setOf("com.android.systemui"),
            killTargetProcesses = { true },
        )
        compose.waitForIdle()

        // 1. 更新插件：记录 requiresScope = true，不弹「插件更新成功」snackbar。
        compose.onNodeWithText("网易云音乐").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("更新").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("有 1 个插件改动，重启后生效").assertExists()
        compose.onNodeWithText("以下音乐 App 缺少 LSPosed 作用域：网易云音乐").assertExists()
        assertEquals(0, compose.onAllNodesWithText("插件更新成功", substring = true).fetchSemanticsNodes().size)

        // 2. 修复插件：记录 requiresScope = true，不弹「插件已修复」snackbar。
        compose.onNode(hasText("QQ音乐 & 小米音乐") and hasClickAction()).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("修复插件").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("有 2 个插件改动，重启后生效").assertExists()
        assertEquals(0, compose.onAllNodesWithText("插件已修复", substring = true).fetchSemanticsNodes().size)

        // 3. 立即生效强停成功：将 qqmusic 移出待重启 store，并保留「立即生效」snackbar。
        compose.onNodeWithText("立即生效（强行停止音乐 App）").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("已停止音乐 App，重新打开后生效").assertExists()
        compose.onNodeWithText("有 1 个插件改动，重启后生效").assertExists()
    }

    @Test
    fun `does not request permission or scan apps and scopes when empty, and refreshes on resume when pending`() {
        var granted = false
        var loadAppsCalls = 0
        var readScopesCalls = 0
        var currentScopes: Set<String>? = setOf("com.android.systemui")

        launchPage(
            items = listOf(providerItem("netease", enabled = false)),
            permissionName = "com.android.permission.GET_INSTALLED_APPS",
            isPermissionGrantedCheck = { granted },
            installedApps = mapOf("com.netease.cloudmusic" to "网易云音乐"),
            onLoadInstalledApps = { loadAppsCalls++ },
            scopesProvider = { currentScopes },
            onReadScopes = { readScopesCalls++ },
        )
        compose.waitForIdle()

        assertNull(shadowOf(controller!!.get()).lastRequestedPermission)
        assertEquals(0, loadAppsCalls)
        assertEquals(0, readScopesCalls)

        // 仍无待重启改动时返回页面：不主动申请权限，也不读已装 App 或作用域。
        controller!!.pause()
        controller!!.resume()
        compose.waitForIdle()
        assertNull(shadowOf(controller!!.get()).lastRequestedPermission)
        assertEquals(0, loadAppsCalls)
        assertEquals(0, readScopesCalls)

        // 打开插件开关产生待重启改动（未授权时不读已装 App，只读作用域，也不申请权限）。
        compose.onAllNodes(isSwitchMatcher()).onFirst().performClick()
        compose.waitForIdle()
        assertNull(shadowOf(controller!!.get()).lastRequestedPermission)
        assertEquals(0, loadAppsCalls)
        assertEquals(1, readScopesCalls)

        // 模拟用户从系统设置授权后返回本页：权限从未授予变为已授予，只读一次已装 App（防双读）并重读作用域。
        granted = true
        controller!!.pause()
        controller!!.resume()
        compose.waitForIdle()
        assertEquals(1, loadAppsCalls)
        assertEquals(2, readScopesCalls)
        compose.onNodeWithText("以下音乐 App 缺少 LSPosed 作用域：网易云音乐").assertExists()

        // 模拟去 LSPosed 勾选作用域后返回本页：已授权态重读一次已装 App 与作用域，缺失提示立即消失。
        currentScopes = setOf("com.android.systemui", "com.netease.cloudmusic")
        controller!!.pause()
        controller!!.resume()
        compose.waitForIdle()

        assertEquals(2, loadAppsCalls)
        assertEquals(3, readScopesCalls)
        assertEquals(0, compose.onAllNodesWithText("缺少 LSPosed 作用域", substring = true).fetchSemanticsNodes().size)
    }

    @Test
    fun `legacy restartPending item on enter does not populate bottom floating card`() {
        launchPage(
            items = listOf(providerItem("netease", restartPending = true)),
            installedApps = mapOf("com.netease.cloudmusic" to "网易云音乐"),
            scopes = emptySet(),
        )
        compose.waitForIdle()

        compose.onNodeWithText("1 个插件重启后生效").assertExists()
        assertEquals(0, compose.onAllNodesWithText("重启后生效", substring = true).fetchSemanticsNodes().count {
            it.config.toString().contains("插件改动")
        })
        assertEquals(0, compose.onAllNodesWithText("有 1 个插件改动，重启后生效").fetchSemanticsNodes().size)
    }

    @Test
    fun `clearing pending entries plays section exit animation instead of disappearing immediately`() {
        val netease = providerItem("netease", restartPending = true)
        OfficialProviderPendingRestartStore.record(netease, requiresScope = true)

        launchPage(
            items = listOf(netease),
            installedApps = mapOf("com.netease.cloudmusic" to "网易云音乐"),
            scopes = setOf("com.android.systemui"),
            killTargetProcesses = { true },
        )
        compose.waitForIdle()

        compose.onNodeWithText("有 1 个插件改动，重启后生效").assertExists()
        compose.onNode(hasText("网易云音乐") and hasClickAction()).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("立即生效（强行停止音乐 App）").assertExists()

        // 暂停时钟后清空唯一待重启条目（visible=false 且 summary=null），确认动画中途卡片仍在，
        // 退场期间点击保护不会误置 dismissed，走完退场时长后卡片完全消失。
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("立即生效（强行停止音乐 App）").performClick()
        compose.mainClock.advanceTimeBy(50)

        compose.onNodeWithText("有 1 个插件改动，重启后生效").assertExists()
        compose.onNodeWithText("系统界面").assertExists()
        compose.onNodeWithText("稍后").performClick()
        assertFalse(OfficialProviderPendingRestartStore.state.value.dismissed)

        compose.mainClock.advanceTimeBy(1000)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        assertEquals(0, compose.onAllNodesWithText("有 1 个插件改动，重启后生效").fetchSemanticsNodes().size)
    }
}
