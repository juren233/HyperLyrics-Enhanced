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
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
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
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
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
        assertEquals(0, compose.onAllNodesWithText("系统界面").fetchSemanticsNodes().size)
        assertEquals(2, compose.onAllNodesWithText("网易云音乐").fetchSemanticsNodes().size)
        compose.onNodeWithText("以下音乐 App 缺少 LSPosed 作用域：网易云音乐").assertExists()

        // 点击「一键刷新」不再弹出二级勾选弹窗，直接强停音乐 App 进程并清空待重启卡（不含系统界面）。
        compose.onNodeWithText("一键刷新").performClick()
        compose.waitForIdle()

        assertEquals(0, compose.onAllNodesWithText("取消").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("所有音乐App").fetchSemanticsNodes().size)
        assertEquals(
            listOf(listOf("com.netease.cloudmusic")),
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
    fun `disabling and removing plugin does not record pending card and clears existing entry`() {
        launchPage(
            items = listOf(
                providerItem("netease", enabled = true),
                providerItem("qishui", enabled = false),
            ),
            installedApps = mapOf(
                "com.netease.cloudmusic" to "网易云音乐",
                "com.luna.music" to "汽水音乐",
            ),
            scopes = emptySet(),
        )
        compose.waitForIdle()

        // 停用插件：不进待生效卡片，也不弹旧 snackbar。
        compose.onAllNodes(isSwitchMatcher()).onFirst().performClick()
        compose.waitForIdle()

        assertEquals(0, compose.onAllNodesWithText("有 1 个插件改动，重启后生效").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("更改已生效", substring = true).fetchSemanticsNodes().size)

        // 启用普通插件：弹出待生效卡（不含系统界面）并正常提示缺失作用域。
        compose.onAllNodes(isSwitchMatcher()).onFirst().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("有 1 个插件改动，重启后生效").assertExists()
        assertEquals(0, compose.onAllNodesWithText("系统界面").fetchSemanticsNodes().size)
        compose.onNodeWithText("以下音乐 App 缺少 LSPosed 作用域：网易云音乐").assertExists()

        // 已有待生效条目时停用该插件：同步删掉待生效条目，卡片消失。
        compose.onAllNodes(isSwitchMatcher()).onFirst().performClick()
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("有 1 个插件改动，重启后生效").fetchSemanticsNodes().size)
        assertTrue(OfficialProviderPendingRestartStore.state.value.entries.isEmpty())

        // 启用 systemMediaRuntime（汽水音乐）：自动生效，不进待生效卡片。
        compose.onAllNodes(isSwitchMatcher())[1].performClick()
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("有 1 个插件改动，重启后生效").fetchSemanticsNodes().size)
        assertTrue(OfficialProviderPendingRestartStore.state.value.entries.isEmpty())

        // 再次启用网易云使其进入待生效卡片，然后移除该插件：同步删掉待生效条目，且不弹「插件已移除」snackbar。
        compose.onAllNodes(isSwitchMatcher()).onFirst().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("有 1 个插件改动，重启后生效").assertExists()

        compose.onAllNodesWithText("网易云音乐").onFirst().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("移除插件").performClick()
        compose.waitForIdle()

        assertEquals(0, compose.onAllNodesWithText("有 1 个插件改动，重启后生效").fetchSemanticsNodes().size)
        assertTrue(OfficialProviderPendingRestartStore.state.value.entries.isEmpty())
        assertEquals(0, compose.onAllNodesWithText("插件已移除").fetchSemanticsNodes().size)
    }

    @Test
    fun `update repair and applyNow synchronize pending restart store without old success snackbars`() {
        val killedBatches = mutableListOf<List<String>>()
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
            killTargetProcesses = { packages ->
                killedBatches += packages.toList()
                true
            },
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

        // 3. 立即生效强停成功：走 AppProcessRestarter.restartAppProcesses 统一清掉 qqmusic，保留 netease 与「立即生效」snackbar。
        compose.onNodeWithText("立即生效（强行停止音乐 App）").performClick()
        compose.waitForIdle()

        assertEquals(
            listOf(OfficialProviderCatalog.definitionForId("qqmusic")!!.targetPackages.toList()),
            killedBatches,
        )
        assertEquals(listOf("netease"), OfficialProviderPendingRestartStore.state.value.entries.map { it.pluginId })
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
        assertEquals(0, compose.onAllNodesWithText("系统界面").fetchSemanticsNodes().size)
        assertTrue(compose.onAllNodesWithText("网易云音乐").fetchSemanticsNodes().size >= 2)
        compose.onNodeWithText("稍后").performClick()
        assertFalse(OfficialProviderPendingRestartStore.state.value.dismissed)

        compose.mainClock.advanceTimeBy(1000)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        assertEquals(0, compose.onAllNodesWithText("有 1 个插件改动，重启后生效").fetchSemanticsNodes().size)
    }

    @Test
    fun `applyNow uses restartAppProcesses and removes sole pending card without system ui`() {
        val killedBatches = mutableListOf<List<String>>()
        val qq = providerItem("qqmusic", installedVersionCode = 10, restartPending = true)
        OfficialProviderPendingRestartStore.record(qq, requiresScope = true)

        launchPage(
            items = listOf(qq),
            installedApps = mapOf("com.tencent.qqmusic" to "QQ音乐"),
            scopes = setOf("com.android.systemui"),
            killTargetProcesses = { packages ->
                killedBatches += packages.toList()
                true
            },
        )
        compose.waitForIdle()

        compose.onNodeWithText("有 1 个插件改动，重启后生效").assertExists()
        compose.onNode(hasText("QQ音乐 & 小米音乐") and hasClickAction()).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("立即生效（强行停止音乐 App）").performClick()
        compose.waitForIdle()

        assertEquals(
            listOf(OfficialProviderCatalog.definitionForId("qqmusic")!!.targetPackages.toList()),
            killedBatches,
        )
        assertTrue(OfficialProviderPendingRestartStore.state.value.entries.isEmpty())
        assertEquals(0, compose.onAllNodesWithText("有 1 个插件改动，重启后生效").fetchSemanticsNodes().size)
        compose.onNodeWithText("已停止音乐 App，重新打开后生效").assertExists()
    }

    @Test
    fun `plugins and legacy tabs scroll independently without dragging plugins back to top`() {
        val allOfficialItems = OfficialProviderCatalog.definitions.map { providerItem(it.id) }
        val firstPluginName = allOfficialItems.first().catalog.displayName
        val lastPluginName = allOfficialItems.last().catalog.displayName
        launchPage(items = allOfficialItems)
        compose.waitForIdle()

        // 1. 两页对应两个独立的 LazyColumn 节点，且 LyriconHeroCard 仅位于「插件」页内。
        compose.onNodeWithTag(LYRICON_PLUGINS_LIST_TEST_TAG).assertExists()
        compose.onNodeWithTag(LYRICON_LEGACY_LIST_TEST_TAG).assertExists()
        compose.onNode(
            hasTestTag(LYRICON_PLUGINS_LIST_TEST_TAG) and hasAnyDescendant(hasTestTag(LYRICON_HERO_CARD_TEST_TAG)),
        ).assertExists()
        compose.onNode(
            hasTestTag(LYRICON_LEGACY_LIST_TEST_TAG) and hasAnyDescendant(hasTestTag(LYRICON_HERO_CARD_TEST_TAG)),
        ).assertDoesNotExist()
        compose.onNodeWithTag(LYRICON_HERO_CARD_TEST_TAG).assertIsDisplayed()
        compose.onNodeWithText(firstPluginName).assertIsDisplayed()
        val tabsTopExpanded = compose.onNodeWithText("插件").getUnclippedBoundsInRoot().top

        // 2. 在「插件」页触控上划，验证可顺畅折叠顶栏大标题，再大幅滚到底部使顶部头卡/首项滚出视口。
        compose.onNodeWithTag(LYRICON_PLUGINS_LIST_TEST_TAG).performTouchInput {
            swipeUp()
        }
        compose.waitForIdle()
        val tabsTopCollapsed = compose.onNodeWithText("插件").getUnclippedBoundsInRoot().top
        assertTrue(
            "插件页上划应通过 PullToRefresh 折叠顶栏大标题：expanded=$tabsTopExpanded collapsed=$tabsTopCollapsed",
            tabsTopCollapsed < tabsTopExpanded - 5.dp,
        )

        compose.onNodeWithText(lastPluginName).performScrollTo()
        compose.waitForIdle()

        compose.onNodeWithTag(LYRICON_HERO_CARD_TEST_TAG).assertIsNotDisplayed()
        compose.onNodeWithText(firstPluginName).assertIsNotDisplayed()
        compose.onNodeWithText(lastPluginName).assertIsDisplayed()
        val scrolledLastBounds = compose.onNodeWithText(lastPluginName).getUnclippedBoundsInRoot()
        val scrolledPluginsAxis = compose.onNodeWithTag(LYRICON_PLUGINS_LIST_TEST_TAG)
            .fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange]
            .value()
        assertTrue("向下滚动后插件列表滚动位置应大于 0，实际 $scrolledPluginsAxis", scrolledPluginsAxis > 0f)

        // 3. 切到「独立 Provider (APP)」页：从顶部干净显示，且不能继续向下滚出大片空白，同时可顺畅展开顶栏。
        compose.onNodeWithText("独立 Provider (APP)").performClick()
        compose.waitForIdle()

        compose.onNodeWithTag(LYRICON_HERO_CARD_TEST_TAG).assertIsNotDisplayed()
        val legacyEmptyCard = compose.onNodeWithText("未发现独立 Provider 模块")
        legacyEmptyCard.assertIsDisplayed()
        val legacyAxis = compose.onNodeWithTag(LYRICON_LEGACY_LIST_TEST_TAG)
            .fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange]
        assertEquals(
            "独立 Provider 页在空状态下不应存在可向下滚出的长空白区域",
            0f,
            legacyAxis.maxValue(),
            1f,
        )
        // 在短页先下划展开顶栏大标题，再上划验证列表不会滚出大片空白。
        compose.onNodeWithTag(LYRICON_LEGACY_LIST_TEST_TAG).performTouchInput {
            swipeDown(startY = centerY - 60f, endY = centerY + 120f)
        }
        compose.waitForIdle()
        val tabsTopReExpanded = compose.onNodeWithText("插件").getUnclippedBoundsInRoot().top
        assertTrue(
            "切到独立 Provider 页后下划应能重新展开顶栏：collapsed=$tabsTopCollapsed reExpanded=$tabsTopReExpanded",
            tabsTopReExpanded > tabsTopCollapsed + 5.dp,
        )
        val legacyTopBeforeSwipe = legacyEmptyCard.getUnclippedBoundsInRoot().top
        compose.onNodeWithTag(LYRICON_LEGACY_LIST_TEST_TAG).performTouchInput {
            swipeUp()
        }
        compose.waitForIdle()
        legacyEmptyCard.assertIsDisplayed()
        val legacyTopAfterSwipe = legacyEmptyCard.getUnclippedBoundsInRoot().top
        assertTrue(
            "独立 Provider 页上划后应停留在顶部（仅允许顶栏折叠差值）：before=$legacyTopBeforeSwipe after=$legacyTopAfterSwipe",
            legacyTopAfterSwipe >= legacyTopBeforeSwipe - (tabsTopExpanded - tabsTopCollapsed) - 2.dp,
        )

        // 4. 再切回「插件」页：保持先前滚动位置不回顶。
        compose.onNodeWithText("插件").performClick()
        compose.waitForIdle()

        compose.onNodeWithTag(LYRICON_HERO_CARD_TEST_TAG).assertIsNotDisplayed()
        compose.onNodeWithText(firstPluginName).assertIsNotDisplayed()
        compose.onNodeWithText(lastPluginName).assertIsDisplayed()
        val restoredPluginsAxis = compose.onNodeWithTag(LYRICON_PLUGINS_LIST_TEST_TAG)
            .fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange]
            .value()
        assertTrue(
            "切回插件页应保持先前的滚动位置：before=$scrolledPluginsAxis restored=$restoredPluginsAxis",
            kotlin.math.abs(scrolledPluginsAxis - restoredPluginsAxis) <= 2f,
        )
        val restoredLastBounds = compose.onNodeWithText(lastPluginName).getUnclippedBoundsInRoot()
        assertTrue(
            "切回插件页末项位置应保持不变：before=$scrolledLastBounds restored=$restoredLastBounds",
            kotlin.math.abs(scrolledLastBounds.top.value - restoredLastBounds.top.value) <= 2f,
        )
    }
}
