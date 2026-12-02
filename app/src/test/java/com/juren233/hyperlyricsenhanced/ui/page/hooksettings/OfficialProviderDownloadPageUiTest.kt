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
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.PrefsBridge
import com.juren233.hyperlyricsenhanced.common.ProjectLinks
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderInstaller
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderItem
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderUiState
import com.juren233.hyperlyricsenhanced.provider.ProviderCatalogEntry
import com.juren233.hyperlyricsenhanced.provider.ProviderCatalogRelease
import com.juren233.hyperlyricsenhanced.provider.ProviderPackManifest
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.navigation.LocalNavigator
import com.juren233.hyperlyricsenhanced.ui.navigation.Navigator
import com.juren233.hyperlyricsenhanced.ui.navigation.Route
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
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
 * 「未添加的插件」页界面测试（使用 -PhleTestResources 跑）：
 * - 首帧处于加载态且不闪「全部添加完」或错误态；
 * - 分组、已安装标签、行内提示、≥44dp 按钮区域与「全部添加」；
 * - 读不到应用列表时不分组且点击头卡才申请权限；
 * - 添加成功后合并更新不重载、待生效卡与缺失作用域显示、「稍后」收起与新添加重现；
 * - 全部添加完显示 GitHub 与酷安两个按钮。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
class OfficialProviderDownloadPageUiTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var context: Context
    private var controller: ActivityController<ComponentActivity>? = null

    @Before
    fun setUp() {
        OfficialProviderPendingRestartStore.resetForTest()
        context = RuntimeEnvironment.getApplication()
        assumeTrue(runCatching { context.getString(R.string.title_provider_downloads) }.isSuccess)
        context.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE).edit(commit = true) { clear() }
        PrefsBridge.init(context)
    }

    @After
    fun tearDown() {
        compose.mainClock.autoAdvance = true
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
        OfficialProviderPendingRestartStore.resetForTest()
    }

    private fun catalogItem(
        id: String,
        installedVersionCode: Int = 0,
        releaseVersionCode: Int? = 10,
        releaseVersionName: String? = "1.0.10",
    ): OfficialProviderItem {
        val definition = requireNotNull(OfficialProviderCatalog.definitionForId(id))
        return OfficialProviderItem(
            catalog = ProviderCatalogEntry(
                id = definition.id,
                displayName = definition.displayName,
                targetPackages = definition.targetPackages.toList(),
                available = releaseVersionCode != null,
                versionName = releaseVersionName,
                versionCode = releaseVersionCode,
            ),
            installedVersionCode = installedVersionCode,
            installedVersionName = installedVersionCode.takeIf { it > 0 }?.let { "1.0.$it" },
            enabled = installedVersionCode > 0,
            selectedRelease = releaseVersionCode?.let { code ->
                ProviderCatalogRelease(
                    versionCode = code,
                    versionName = releaseVersionName,
                    assetUrl = "https://github.com/juren233/HLE-Providers/releases/download/v$code/$id.hlp",
                    sha256 = "c".repeat(64),
                )
            },
        )
    }

    private fun manifest(id: String): ProviderPackManifest {
        val definition = requireNotNull(OfficialProviderCatalog.definitionForId(id))
        return ProviderPackManifest(
            schemaVersion = 1,
            pluginApiVersion = OfficialProviderCatalog.PLUGIN_API_VERSION,
            pluginId = id,
            displayName = definition.displayName,
            versionName = "1.0.10",
            versionCode = 10,
            minCoreVersionCode = 1,
            entryClass = "com.example.Entry",
            providerPackageName = OfficialProviderCatalog.OFFICIAL_PROVIDER_PACKAGE_PREFIX + id,
            targetPackages = definition.targetPackages.toList(),
            classesSha256 = "d".repeat(64),
        )
    }

    private fun launchPage(
        loadItems: suspend (Context) -> List<OfficialProviderItem>,
        installProvider: suspend (Context, OfficialProviderItem) -> ProviderPackManifest = { _, item -> manifest(item.catalog.id) },
        syncInstalled: suspend (
            Context,
            MutableStateFlow<OfficialProviderUiState>,
            (List<OfficialProviderItem>, List<OfficialProviderItem>) -> List<OfficialProviderItem>,
        ) -> Unit = { _, _, _ -> },
        permissionName: String? = null,
        permissionGranted: Boolean = true,
        isPermissionGrantedCheck: () -> Boolean = { permissionGranted },
        installedApps: Map<String, String> = emptyMap(),
        installedAppsProvider: () -> Map<String, String> = { installedApps },
        onLoadInstalledApps: () -> Unit = {},
        scopes: Set<String>? = emptySet(),
        openUrl: (Context, String) -> Unit = { _, _ -> },
        killTargetProcesses: suspend (Collection<String>) -> Boolean = { true },
        navigator: Navigator = Navigator(mutableListOf()),
    ) {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(LocalNavigator provides navigator) {
                    OfficialProviderDownloadScreen(
                        loadItems = loadItems,
                        installProvider = installProvider,
                        syncInstalled = syncInstalled,
                        resolvePermission = { permissionName },
                        isPermissionGranted = { _, _ -> isPermissionGrantedCheck() },
                        loadInstalledMusicApps = {
                            onLoadInstalledApps()
                            installedAppsProvider()
                        },
                        readCurrentScopes = { scopes },
                        loadAppIcon = { _, _ -> null },
                        openUrl = openUrl,
                        killTargetProcesses = killTargetProcesses,
                    )
                }
            }
        }
    }

    @Test
    fun `first frame stays in loading state without flashing all added or error`() {
        val gate = CompletableDeferred<List<OfficialProviderItem>>()
        var syncCalls = 0
        launchPage(
            loadItems = { gate.await() },
            syncInstalled = { _, _, _ -> syncCalls++ },
        )
        compose.waitForIdle()

        assertEquals(1, compose.onAllNodesWithText("正在加载插件目录").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("暂无更多可添加插件").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("想要更多音乐 App 获得适配？").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("列表没有你需要的插件？").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("带我去启用").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("插件目录加载失败").fetchSemanticsNodes().size)
        assertEquals(0, syncCalls)

        OfficialProviderInstaller.revision.bump()
        compose.waitForIdle()
        assertEquals(1, syncCalls)

        gate.complete(emptyList())
        compose.waitForIdle()
        assertEquals(1, compose.onAllNodesWithText("暂无更多可添加插件").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("列表没有你需要的插件？").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("带我去启用").fetchSemanticsNodes().size)
    }

    @Test
    fun `groups matched apps, omits single-app tags, puts hints in tag row, and enforces 44dp touch targets`() {
        launchPage(
            loadItems = {
                listOf(
                    catalogItem("qqmusic"),
                    catalogItem("netease"),
                    catalogItem("salt-player"),
                    catalogItem("qishui"),
                )
            },
            installedApps = mapOf(
                "com.tencent.qqmusic" to "QQ音乐",
                "com.luna.music" to "汽水音乐",
            ),
        )
        compose.waitForIdle()

        compose.onNodeWithText("2 个推荐插件").assertExists()
        compose.onNodeWithText("可按需添加").assertExists()
        compose.onNodeWithText("全部添加").assertExists().assertHeightIsAtLeast(44.dp)
        compose.onNodeWithText("推荐插件").assertExists()
        compose.onNodeWithText("其他插件").assertExists()
        // 多 App 插件显示不带「· 已安装」的标签，只用绿色区分。
        compose.onNodeWithText("QQ音乐").assertExists()
        compose.onNodeWithText("小米音乐").assertExists()
        assertEquals(0, compose.onAllNodesWithText("已安装", substring = true).fetchSemanticsNodes().size)
        // 只对应一个 App 的插件不再显示重复的 App 名标签（仅标题 1 处）。
        assertEquals(1, compose.onAllNodesWithText("网易云音乐").fetchSemanticsNodes().size)
        assertEquals(1, compose.onAllNodesWithText("汽水音乐").fetchSemanticsNodes().size)
        assertEquals(1, compose.onAllNodesWithText("椒盐音乐").fetchSemanticsNodes().size)
        // 提示进第二行标签位，第三行只留版本号。
        compose.onNodeWithText("不用勾选作用域，添加后自动生效").assertExists()
        compose.onNodeWithText("椒盐音乐 12.2.0 起无需此插件").assertExists()
        assertEquals(4, compose.onAllNodesWithText("v1.0.10").fetchSemanticsNodes().size)
        // 非 systemMediaRuntime 普通插件不写 LSPosed 作用域提示。
        assertEquals(0, compose.onAllNodesWithText("LSPosed", substring = true).fetchSemanticsNodes().size)
        compose.onAllNodesWithText("添加")[0].assertHeightIsAtLeast(44.dp)
    }

    @Test
    fun `unreadable app list hides matched group and requests permission only on action button click`() {
        launchPage(
            loadItems = { listOf(catalogItem("netease"), catalogItem("qqmusic")) },
            permissionName = "com.android.permission.GET_INSTALLED_APPS",
            permissionGranted = false,
            installedApps = mapOf("com.netease.cloudmusic" to "网易云音乐"),
        )
        compose.waitForIdle()

        // 进页不自动弹权限申请。
        assertNull(shadowOf(controller!!.get()).lastRequestedPermission)
        assertEquals(0, compose.onAllNodesWithText("推荐插件").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("全部添加").fetchSemanticsNodes().size)
        compose.onNodeWithText("给予权限可为你推荐插件").assertExists()
        compose.onNodeWithText("不授权不影响添加").assertExists()
        compose.onNodeWithText("去授权").assertExists().assertHeightIsAtLeast(44.dp)

        // 点头卡标题不再触发授权，只有点「去授权」按钮才请求权限。
        compose.onNodeWithText("给予权限可为你推荐插件").performClick()
        compose.waitForIdle()
        assertNull(shadowOf(controller!!.get()).lastRequestedPermission)

        compose.onNodeWithText("去授权").performClick()
        compose.waitForIdle()
        val request = shadowOf(controller!!.get()).lastRequestedPermission
        assertEquals(
            listOf("com.android.permission.GET_INSTALLED_APPS"),
            request?.requestedPermissions?.toList(),
        )
    }

    @Test
    fun `error hero shows localized message and retries on tap`() {
        var attempts = 0
        launchPage(
            loadItems = {
                attempts++
                if (attempts == 1) {
                    error("unable to resolve host")
                }
                listOf(catalogItem("netease"))
            },
        )
        compose.waitForIdle()

        compose.onNodeWithText("插件目录加载失败").assertExists()
        compose.onNodeWithText("点击重试").assertExists()
        assertEquals(0, compose.onAllNodesWithText("列表没有你需要的插件？").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("带我去启用").fetchSemanticsNodes().size)

        compose.onNodeWithText("插件目录加载失败").performClick()
        compose.waitForIdle()

        assertEquals(2, attempts)
        compose.onNodeWithText("添加").assertExists()
        assertTrue(compose.onAllNodesWithText("网易云音乐").fetchSemanticsNodes().isNotEmpty())
        compose.onNodeWithText("列表没有你需要的插件？").assertExists()
        compose.onNodeWithText("带我去启用").assertExists()
    }

    @Test
    fun `device done hero appears when all matched plugins added while others remain and directly kills targets`() {
        val killedBatches = mutableListOf<List<String>>()
        launchPage(
            loadItems = { listOf(catalogItem("qqmusic"), catalogItem("netease")) },
            installedApps = mapOf("com.tencent.qqmusic" to "QQ音乐"),
            killTargetProcesses = { packages ->
                killedBatches += packages.toList()
                true
            },
        )
        compose.waitForIdle()

        compose.onNodeWithText("全部添加").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("推荐插件均已添加").assertExists()
        compose.onNodeWithText("重启下方列出的进程后生效").assertExists()
        compose.onNodeWithText("已添加 1 个插件，重启后生效").assertExists()
        assertEquals(0, compose.onAllNodesWithText("系统界面").fetchSemanticsNodes().size)
        assertTrue(compose.onAllNodesWithText("QQ音乐").fetchSemanticsNodes().isNotEmpty())

        // 点击「一键刷新」直接强停，不弹二级弹窗；成功后待重启卡消失，头卡副标题切为「已全部生效」。
        compose.onNodeWithText("一键刷新").performClick()
        compose.waitForIdle()

        assertEquals(0, compose.onAllNodesWithText("取消").fetchSemanticsNodes().size)
        assertEquals(listOf(listOf("com.tencent.qqmusic")), killedBatches)
        assertEquals(0, compose.onAllNodesWithText("已添加 1 个插件，重启后生效").fetchSemanticsNodes().size)
        compose.onNodeWithText("推荐插件均已添加").assertExists()
        compose.onNodeWithText("已全部生效").assertExists()
        assertEquals(0, compose.onAllNodesWithText("重启下方列出的进程后生效").fetchSemanticsNodes().size)
    }

    @Test
    fun `adding only systemMediaRuntime plugin shows applied device done hero without pending card`() {
        launchPage(
            loadItems = { listOf(catalogItem("qishui"), catalogItem("netease")) },
            installedApps = mapOf("com.luna.music" to "汽水音乐"),
        )
        compose.waitForIdle()

        compose.onNodeWithText("全部添加").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("推荐插件均已添加").assertExists()
        compose.onNodeWithText("已全部生效").assertExists()
        assertEquals(0, compose.onAllNodesWithText("重启下方列出的进程后生效").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("重启后生效", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("一键刷新").fetchSemanticsNodes().size)
    }

    @Test
    fun `unreadable app list shows deduplicated fallback labels and kills plugin targetPackages on one tap refresh`() {
        val killedBatches = mutableListOf<List<String>>()
        launchPage(
            loadItems = { listOf(catalogItem("netease")) },
            permissionName = "com.android.permission.GET_INSTALLED_APPS",
            permissionGranted = false,
            killTargetProcesses = { packages ->
                killedBatches += packages.toList()
                true
            },
        )
        compose.waitForIdle()

        compose.onNodeWithText("添加").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("已添加 1 个插件，重启后生效").assertExists()
        assertEquals(0, compose.onAllNodesWithText("系统界面").fetchSemanticsNodes().size)
        // 已添加行收起退场后，待生效卡仍保留合并后的 1 个「网易云音乐」标签。
        assertEquals(1, compose.onAllNodesWithText("网易云音乐").fetchSemanticsNodes().size)

        compose.onNodeWithText("一键刷新").performClick()
        compose.waitForIdle()

        assertEquals(
            listOf(
                listOf(
                    "com.netease.cloudmusic",
                    "com.hihonor.cloudmusic",
                ),
            ),
            killedBatches,
        )
        assertEquals(0, compose.onAllNodesWithText("已添加 1 个插件，重启后生效").fetchSemanticsNodes().size)
    }

    @Test
    fun `batch add adds matched group only, skips systemMediaRuntime from pending card, and updates pending card`() {
        val gate = CompletableDeferred<Unit>()
        val installedIds = mutableListOf<String>()
        var qqAttempt = 0
        launchPage(
            loadItems = {
                listOf(
                    catalogItem("qqmusic"),
                    catalogItem("qishui"),
                    catalogItem("kuwo"),
                    catalogItem("netease"),
                )
            },
            installProvider = { _, item ->
                installedIds += item.catalog.id
                if (item.catalog.id == "qqmusic") {
                    qqAttempt++
                    if (qqAttempt == 1) {
                        gate.await()
                        error("网络超时")
                    }
                }
                manifest(item.catalog.id)
            },
            installedApps = mapOf(
                "com.tencent.qqmusic" to "QQ音乐",
                "com.luna.music" to "汽水音乐",
                "cn.kuwo.player" to "酷我音乐",
            ),
            scopes = setOf("com.android.systemui"),
        )
        compose.waitForIdle()

        compose.onNodeWithText("全部添加").performClick()
        compose.waitForIdle()

        // 进行中：「全部添加」变为禁用并显示「正在添加」，其余「添加」按钮也禁用。
        assertTrue(compose.onAllNodesWithText("正在添加").fetchSemanticsNodes().isNotEmpty())
        val addNodes = compose.onAllNodesWithText("添加")
        val addCount = addNodes.fetchSemanticsNodes().size
        assertTrue(addCount > 0)
        for (i in 0 until addCount) {
            addNodes[i].assertIsNotEnabled()
        }

        gate.complete(Unit)
        compose.waitForIdle()

        // 只添加匹配组（qqmusic、qishui、kuwo），不添加其他插件（netease）；qqmusic 失败后继续添加了 qishui 与 kuwo。
        assertEquals(listOf("qqmusic", "qishui", "kuwo"), installedIds)
        assertEquals(0, compose.onAllNodesWithText("正在加载插件目录").fetchSemanticsNodes().size)
        compose.onNodeWithText("以下插件添加失败：QQ音乐 & 小米音乐").assertExists()
        // qishui 自动生效不进待生效卡，仅 kuwo 计入待生效卡且不含系统界面。
        compose.onNodeWithText("已添加 1 个插件，重启后生效").assertExists()
        assertEquals(0, compose.onAllNodesWithText("系统界面").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("汽水音乐").fetchSemanticsNodes().size)
        assertEquals(1, compose.onAllNodesWithText("酷我音乐").fetchSemanticsNodes().size)

        // 点「稍后」收起待生效卡，重试添加失败的已装匹配插件 qqmusic 后卡片重新出现并变为 2 个。
        compose.onNodeWithText("稍后").performClick()
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("已添加 1 个插件，重启后生效").fetchSemanticsNodes().size)

        compose.onAllNodesWithText("添加")[0].performClick()
        compose.waitForIdle()
        compose.onNodeWithText("已添加 2 个插件，重启后生效").assertExists()
        assertEquals(0, compose.onAllNodesWithText("系统界面").fetchSemanticsNodes().size)
        assertEquals(1, compose.onAllNodesWithText("酷我音乐").fetchSemanticsNodes().size)
        assertTrue(compose.onAllNodesWithText("QQ音乐").fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `pending card shows missing scope when absent and hides when satisfied or unreadable`() {
        // 1. 缺失网易云作用域时显示提示。
        launchPage(
            loadItems = { listOf(catalogItem("netease")) },
            installedApps = mapOf("com.netease.cloudmusic" to "网易云音乐"),
            scopes = setOf("com.android.systemui"),
        )
        compose.waitForIdle()
        compose.onNodeWithText("添加").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("已添加 1 个插件，重启后生效").assertExists()
        compose.onNodeWithText("以下音乐 App 缺少 LSPosed 作用域：网易云音乐").assertExists()
        ComposeMainDispatcher.closeActivity(controller!!)
        controller = null

        // 2. 作用域已齐时不显示提示。
        launchPage(
            loadItems = { listOf(catalogItem("netease")) },
            installedApps = mapOf("com.netease.cloudmusic" to "网易云音乐"),
            scopes = setOf("com.android.systemui", "com.netease.cloudmusic"),
        )
        compose.waitForIdle()
        compose.onNodeWithText("添加").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("已添加 1 个插件，重启后生效").assertExists()
        assertEquals(0, compose.onAllNodesWithText("缺少 LSPosed 作用域", substring = true).fetchSemanticsNodes().size)
        ComposeMainDispatcher.closeActivity(controller!!)
        controller = null

        // 3. 读不到作用域（null）时不显示提示。
        launchPage(
            loadItems = { listOf(catalogItem("netease")) },
            installedApps = mapOf("com.netease.cloudmusic" to "网易云音乐"),
            scopes = null,
        )
        compose.waitForIdle()
        compose.onNodeWithText("添加").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("已添加 1 个插件，重启后生效").assertExists()
        assertEquals(0, compose.onAllNodesWithText("缺少 LSPosed 作用域", substring = true).fetchSemanticsNodes().size)
    }

    @Test
    fun `missing plugin fallback card shows when plugins remain and navigates with showGuide`() {
        // 1. Matched 态（同时覆盖点击「带我去启用」导航至带指引的「更多App」页）。
        val matchedNavigator = Navigator(mutableListOf(Route.LyricProviderDownloads))
        launchPage(
            loadItems = { listOf(catalogItem("netease"), catalogItem("qqmusic")) },
            installedApps = mapOf("com.netease.cloudmusic" to "网易云音乐"),
            navigator = matchedNavigator,
        )
        compose.waitForIdle()
        compose.onNodeWithText("列表没有你需要的插件？").assertExists()
        compose.onNodeWithText(
            "你可以选择使用第二页的独立 Provider 模块（部分音乐软件内置 Lyricon 接口，它们也在那一页），也可以选择「三方在线源」进行获取在线歌词，直接使用",
        ).assertExists()
        compose.onNodeWithText("带我去启用").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(
            Route.MediaSessionOnlineFallbackPlayers(showGuide = true),
            matchedNavigator.backStack.last(),
        )
        ComposeMainDispatcher.closeActivity(controller!!)
        controller = null

        // 2. DeviceDone 态（本会话添加完推荐插件但仍有其他插件未添加）。
        launchPage(
            loadItems = { listOf(catalogItem("qishui"), catalogItem("netease")) },
            installedApps = mapOf("com.luna.music" to "汽水音乐"),
        )
        compose.waitForIdle()
        compose.onNodeWithText("全部添加").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("推荐插件均已添加").assertExists()
        compose.onNodeWithText("列表没有你需要的插件？").assertExists()
        compose.onNodeWithText("带我去启用").assertExists()
        ComposeMainDispatcher.closeActivity(controller!!)
        controller = null

        // 3. NoPermission 态。
        launchPage(
            loadItems = { listOf(catalogItem("netease")) },
            permissionName = "com.android.permission.GET_INSTALLED_APPS",
            permissionGranted = false,
        )
        compose.waitForIdle()
        compose.onNodeWithText("给予权限可为你推荐插件").assertExists()
        compose.onNodeWithText("列表没有你需要的插件？").assertExists()
        compose.onNodeWithText("带我去启用").assertExists()
        ComposeMainDispatcher.closeActivity(controller!!)
        controller = null

        // 4. Neutral 态。
        launchPage(
            loadItems = { listOf(catalogItem("netease")) },
            installedApps = emptyMap(),
        )
        compose.waitForIdle()
        compose.onNodeWithText("在下方寻找你需要的").assertExists()
        compose.onNodeWithText("列表没有你需要的插件？").assertExists()
        compose.onNodeWithText("带我去启用").assertExists()
    }

    @Test
    fun `all added state shows updated copy, online sources action, and github and coolapk buttons`() {
        val openedUrls = mutableListOf<String>()
        val navigator = Navigator(mutableListOf(Route.LyricProviderDownloads))
        launchPage(
            loadItems = { listOf(catalogItem("netease", installedVersionCode = 10)) },
            openUrl = { _, url -> openedUrls += url },
            navigator = navigator,
        )
        compose.waitForIdle()

        compose.onNodeWithText("暂无更多可添加插件").assertExists()
        compose.onNodeWithText("听得还挺多嘛 :3").assertExists()
        assertEquals(0, compose.onAllNodesWithText("列表没有你需要的插件？").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("带我去启用").fetchSemanticsNodes().size)
        compose.onNodeWithText("想要更多音乐 App 获得适配？").assertExists()
        compose.onNodeWithText("在 GitHub 上提 issue 或酷安 App 发帖 @juren233 告诉我，或许你的愿望真的会被实现呢？").assertExists()
        compose.onNodeWithText("你也可以选择「三方在线源」进行获取在线歌词，直接使用").assertExists()
        compose.onNodeWithText("跳转「三方在线源配置」页面").assertIsEnabled().performClick()
        compose.waitForIdle()
        assertEquals(Route.OnlineTranslationSources, navigator.backStack.last())

        compose.onNodeWithText("GitHub 提建议").assertIsEnabled().performClick()
        compose.onNodeWithText("酷安 @juren233").assertIsEnabled().performClick()

        assertEquals(listOf(ProjectLinks.NEW_ISSUE, ProjectLinks.COOLAPK_PROFILE), openedUrls)
    }

    @Test
    fun `skeleton renders 4 staggered rows aligned with content card and crossfades over 300ms`() {
        val gate = CompletableDeferred<List<OfficialProviderItem>>()
        launchPage(loadItems = { gate.await() })
        compose.waitForIdle()

        compose.onNodeWithTag(DOWNLOAD_SKELETON_SECTION_TAG).assertExists()
        compose.onNodeWithTag(DOWNLOAD_SKELETON_HEADER_TAG).assertExists()
        val skeletonCardBounds = compose.onNodeWithTag(DOWNLOAD_SKELETON_CARD_TAG).getUnclippedBoundsInRoot()
        val skeletonRowNodes = (0..3).map { index ->
            compose.onNodeWithTag(downloadSkeletonRowTag(index))
        }
        val skeletonRowPixelHeights = skeletonRowNodes.map { it.fetchSemanticsNode().size.height }
        val skeletonRowBounds = skeletonRowNodes.map { it.getUnclippedBoundsInRoot() }
        // 4 行共享同一行高，按真实行三层高度（93dp）对齐，并与父卡片同宽。
        skeletonRowPixelHeights.forEach { height ->
            assertEquals(skeletonRowPixelHeights.first(), height)
        }
        skeletonRowBounds.forEach { bounds ->
            assertEquals(skeletonCardBounds.left, bounds.left)
            assertEquals(skeletonCardBounds.right, bounds.right)
        }
        assertEquals(93f, (skeletonRowBounds.first().bottom - skeletonRowBounds.first().top).value, 0.01f)

        compose.mainClock.autoAdvance = false
        gate.complete(listOf(catalogItem("netease")))
        compose.mainClock.advanceTimeBy(100)

        assertEquals(1, compose.onAllNodesWithTag(DOWNLOAD_SKELETON_SECTION_TAG).fetchSemanticsNodes().size)
        assertEquals(1, compose.onAllNodesWithTag("download_provider_row_netease").fetchSemanticsNodes().size)

        compose.mainClock.advanceTimeBy(300)
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        assertEquals(0, compose.onAllNodesWithTag(DOWNLOAD_SKELETON_SECTION_TAG).fetchSemanticsNodes().size)
        val realRowBounds = compose.onNodeWithTag("download_provider_row_netease").getUnclippedBoundsInRoot()
        assertEquals(skeletonCardBounds.left, realRowBounds.left)
        assertEquals(skeletonCardBounds.right, realRowBounds.right)
    }

    @Test
    fun `external permission grant on resume reads installed music apps only once`() {
        var granted = false
        var loadCalls = 0
        launchPage(
            loadItems = { listOf(catalogItem("netease")) },
            permissionName = "com.android.permission.GET_INSTALLED_APPS",
            isPermissionGrantedCheck = { granted },
            installedApps = mapOf("com.netease.cloudmusic" to "网易云音乐"),
            onLoadInstalledApps = { loadCalls++ },
        )
        compose.waitForIdle()

        assertEquals(0, loadCalls)
        assertEquals(0, compose.onAllNodesWithText("推荐插件").fetchSemanticsNodes().size)

        granted = true
        controller!!.pause()
        controller!!.resume()
        compose.waitForIdle()

        assertEquals(1, loadCalls)
        compose.onNodeWithText("推荐插件").assertExists()
        compose.onNodeWithText("1 个推荐插件").assertExists()
    }

    @Test
    fun `already granted permission rereads installed apps on resume to reflect newly installed app`() {
        var currentApps = emptyMap<String, String>()
        var loadCalls = 0
        launchPage(
            loadItems = { listOf(catalogItem("netease")) },
            permissionName = "com.android.permission.GET_INSTALLED_APPS",
            permissionGranted = true,
            installedAppsProvider = { currentApps },
            onLoadInstalledApps = { loadCalls++ },
        )
        compose.waitForIdle()

        assertEquals(1, loadCalls)
        compose.onNodeWithText("在下方寻找你需要的").assertExists()
        compose.onNodeWithText("添加完按指引重启进程").assertExists()
        assertEquals(0, compose.onAllNodesWithText("推荐插件").fetchSemanticsNodes().size)

        currentApps = mapOf("com.netease.cloudmusic" to "网易云音乐")
        controller!!.pause()
        controller!!.resume()
        compose.waitForIdle()

        assertEquals(2, loadCalls)
        compose.onNodeWithText("推荐插件").assertExists()
        compose.onNodeWithText("1 个推荐插件").assertExists()
    }
}
