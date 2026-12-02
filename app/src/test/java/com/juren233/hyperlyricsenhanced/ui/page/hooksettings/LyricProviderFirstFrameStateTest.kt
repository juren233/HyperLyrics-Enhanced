/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.ui.page.hooksettings

import android.content.Context
import android.content.SharedPreferences
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.DataRevision
import com.juren233.hyperlyricsenhanced.common.PrefsBridge
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderInstaller
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderItem
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderRepository
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderUiState
import com.juren233.hyperlyricsenhanced.provider.ProviderBaselinePack
import com.juren233.hyperlyricsenhanced.provider.ProviderCatalogEntry
import com.juren233.hyperlyricsenhanced.provider.ProviderCatalogRelease
import com.juren233.hyperlyricsenhanced.root.RootApplication
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.navigation.LocalNavigator
import com.juren233.hyperlyricsenhanced.ui.navigation.Navigator
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import com.juren233.hyperlyricsenhanced.utils.ProviderUiState
import io.github.libxposed.service.XposedService
import java.io.File
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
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
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

/**
 * Lyricon 配置页首帧同步快照与合并刷新的回归测试：
 * - 进页首帧用内存与基线条目判断真实状态，不先闪「还没有添加插件」；
 * - 不读 .hlp、不走 xposedService、不验签、不编造占位版本号；
 * - 下拉刷新合并本地读取，保留「有更新」「重启后生效」与 busyPluginIds。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
class LyricProviderFirstFrameStateTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val appleId = OfficialProviderCatalog.APPLE_MUSIC_PLUGIN_ID
    private lateinit var context: Context
    private lateinit var prefs: SharedPreferences
    private lateinit var workDir: File
    private var originalSourceDir: String? = null
    private var controller: ActivityController<ComponentActivity>? = null

    @Before
    fun setUp() {
        OfficialProviderPendingRestartStore.resetForTest()
        context = RuntimeEnvironment.getApplication()
        prefs = context.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit(commit = true) { clear() }
        PrefsBridge.init(context)
        workDir = Files.createTempDirectory("lyric-provider-snapshot").toFile()
        originalSourceDir = context.applicationInfo.sourceDir
        setService(null)
    }

    @After
    fun tearDown() {
        compose.mainClock.autoAdvance = true
        controller?.let(ComposeMainDispatcher::closeActivity)
        setService(null)
        context.applicationInfo.sourceDir = originalSourceDir
        workDir.deleteRecursively()
        OfficialProviderPendingRestartStore.resetForTest()
    }

    @Test
    fun `peek installed and enabled maps to Ready without touching xposedService or hlp`() {
        // 即使 xposedService 抛异常、本地也没有 .hlp 文件，同步快照仍按内存记录工作且不标 needsRepair。
        setService(throwingXposedService())
        context.applicationInfo.sourceDir = moduleApk(withBundledPack = false).path
        prefs.edit(commit = true) {
            putBoolean(OfficialProviderCatalog.removedKey(appleId), true)
            putInt(OfficialProviderCatalog.installedVersionKey("netease"), 29)
            putString(OfficialProviderCatalog.installedVersionNameKey("netease"), "1.0.28")
            putBoolean(OfficialProviderCatalog.enabledKey("netease"), true)
        }

        val items = OfficialProviderRepository.peekInstalledItems(context)

        assertEquals(listOf("netease"), items.map { it.catalog.id })
        val netease = items.single()
        assertEquals(29, netease.installedVersionCode)
        assertEquals("1.0.28", netease.installedVersionName)
        assertTrue(netease.enabled)
        assertFalse(netease.needsRepair)
        assertEquals(
            LyriconOverview(LyriconOverviewKind.Ready, 1, listOf("网易云音乐")),
            lyriconOverview(items, emptySet()),
        )
    }

    @Test
    fun `baseline snapshot opens the apk only when asked and caches what it found`() {
        val apk = moduleApk(withBundledPack = true)

        // 不允许读档时不碰 APK：条目其实存在，但内存里还没有结果，所以返回不存在。
        assertFalse(ProviderBaselinePack.snapshot(apk.path, appleId, checkArchive = false).present)
        assertTrue(ProviderBaselinePack.snapshot(apk.path, appleId, checkArchive = true).present)

        // 查过一次后结果留在内存，之后不允许读档也能拿到；删掉文件证明没有再打开 APK。
        assertTrue(apk.delete())
        assertTrue(ProviderBaselinePack.snapshot(apk.path, appleId, checkArchive = false).present)
    }

    @Test
    fun `peek with an install record does not open the apk for the baseline`() {
        // APK 路径不存在：一旦去打开就会失败；有安装记录时插件照样按记录出现。
        context.applicationInfo.sourceDir = File(workDir, "missing.apk").path
        prefs.edit(commit = true) {
            putInt(OfficialProviderCatalog.installedVersionKey(appleId), 40)
            putString(OfficialProviderCatalog.installedVersionNameKey(appleId), "1.0.40")
            putBoolean(OfficialProviderCatalog.enabledKey(appleId), true)
        }

        val apple = OfficialProviderRepository.peekInstalledItems(context).single { it.catalog.id == appleId }

        assertEquals(40, apple.installedVersionCode)
        assertEquals("1.0.40", apple.installedVersionName)
        assertTrue(apple.enabled)
    }

    @Test
    fun `peek installed and all disabled maps to AllDisabled`() {
        context.applicationInfo.sourceDir = moduleApk(withBundledPack = false).path
        prefs.edit(commit = true) {
            putBoolean(OfficialProviderCatalog.removedKey(appleId), true)
            putInt(OfficialProviderCatalog.installedVersionKey("netease"), 29)
            putString(OfficialProviderCatalog.installedVersionNameKey("netease"), "1.0.28")
            putBoolean(OfficialProviderCatalog.enabledKey("netease"), false)
            putInt(OfficialProviderCatalog.installedVersionKey("qqmusic"), 31)
            putString(OfficialProviderCatalog.installedVersionNameKey("qqmusic"), "1.0.30")
            putBoolean(OfficialProviderCatalog.enabledKey("qqmusic"), false)
        }

        val items = OfficialProviderRepository.peekInstalledItems(context)

        assertEquals(listOf("netease", "qqmusic"), items.map { it.catalog.id })
        assertEquals(
            LyriconOverview(LyriconOverviewKind.AllDisabled, 2, listOf("网易云音乐", "QQ音乐 & 小米音乐")),
            lyriconOverview(items, emptySet()),
        )
    }

    @Test
    fun `peek all removed maps to true Empty`() {
        context.applicationInfo.sourceDir = moduleApk(withBundledPack = true, bytes = "placeholder".toByteArray()).path
        prefs.edit(commit = true) {
            putBoolean(OfficialProviderCatalog.removedKey(appleId), true)
            putBoolean(OfficialProviderCatalog.removedKey("netease"), true)
        }

        val items = OfficialProviderRepository.peekInstalledItems(context)

        assertTrue(items.isEmpty())
        assertEquals(
            LyriconOverview(LyriconOverviewKind.Empty, 0, emptyList()),
            lyriconOverview(items, emptySet()),
        )
    }

    @Test
    fun `peek Apple Music uncached baseline exists without fabricated version`() {
        // 条目内容故意不是合法 .hlp：证明未缓存时只检查条目是否存在，不读内容也不验签。
        val apk = moduleApk(withBundledPack = true, bytes = "not-a-valid-hlp".toByteArray())
        context.applicationInfo.sourceDir = apk.path

        val items = OfficialProviderRepository.peekInstalledItems(context)

        val apple = items.single()
        assertEquals(appleId, apple.catalog.id)
        assertEquals(0, apple.installedVersionCode)
        assertNull(apple.installedVersionName)
        assertNull(apple.displayVersionName)
        assertTrue(apple.enabled)
        assertFalse(apple.needsRepair)
        assertFalse(apple.updateAvailable)
        assertEquals(
            LyriconOverview(LyriconOverviewKind.Ready, 1, listOf("Apple Music")),
            lyriconOverview(items, emptySet()),
        )
    }

    @Test
    fun `peek Apple Music cached baseline reuses manifest version`() {
        val asset = File("src/main/assets/providers/applemusic.hlp")
        assertTrue("缺少内置包 ${asset.absolutePath}", asset.isFile)
        val realBytes = asset.readBytes()
        val expectedManifest = requireNotNull(ProviderPackVerifierManifest(realBytes))
        val apk = moduleApk(withBundledPack = true, bytes = realBytes)
        context.applicationInfo.sourceDir = apk.path

        // 先预热缓存；随后即使不读文件也能同步拿到真实版本。
        val cached = ProviderBaselinePack.verified(context, appleId)
        assertEquals(expectedManifest.versionCode, cached?.manifest?.versionCode)

        val items = OfficialProviderRepository.peekInstalledItems(context)
        val apple = items.single()
        assertEquals(expectedManifest.versionCode, apple.installedVersionCode)
        assertEquals(expectedManifest.versionName, apple.installedVersionName)
        assertEquals(expectedManifest.versionName, apple.displayVersionName)
        assertTrue(apple.enabled)
    }

    @Test
    fun `peek Apple Music removed does not fall back to baseline`() {
        context.applicationInfo.sourceDir = moduleApk(withBundledPack = true, bytes = "placeholder".toByteArray()).path
        prefs.edit(commit = true) {
            putBoolean(OfficialProviderCatalog.removedKey(appleId), true)
        }

        val items = OfficialProviderRepository.peekInstalledItems(context)

        assertTrue(items.isEmpty())
    }

    @Test
    fun `peek Apple Music without baseline entry in slim apk is absent`() {
        context.applicationInfo.sourceDir = moduleApk(withBundledPack = false).path

        val items = OfficialProviderRepository.peekInstalledItems(context)

        assertTrue(items.isEmpty())
        assertEquals(
            LyriconOverview(LyriconOverviewKind.Empty, 0, emptyList()),
            lyriconOverview(items, emptySet()),
        )
    }

    @Test
    fun `providerRevisionSyncEffect skips initial entry and runs only after revision bumps`() {
        val revision = DataRevision()
        var syncCalls = 0

        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ProviderRevisionSyncEffect(revision.value) {
                syncCalls++
            }
        }
        compose.waitForIdle()
        assertEquals(0, syncCalls)

        revision.bump()
        compose.waitForIdle()
        assertEquals(1, syncCalls)

        revision.bump()
        compose.waitForIdle()
        assertEquals(2, syncCalls)
    }

    @Test
    fun `loadLocalProviderState merges without losing update restartPending and busyPluginIds`() = runBlocking {
        val neteaseShown = OfficialProviderItem(
            catalog = ProviderCatalogEntry(
                id = "netease",
                displayName = "网易云音乐",
                targetPackages = listOf("com.netease.cloudmusic"),
                available = true,
            ),
            installedVersionCode = 29,
            installedVersionName = "1.0.28",
            enabled = true,
            needsRepair = false,
            selectedRelease = ProviderCatalogRelease(
                versionCode = 30,
                versionName = "1.0.29",
                assetUrl = "https://github.com/juren233/HLE-Providers/releases/download/v30/netease.hlp",
                sha256 = "a".repeat(64),
            ),
            restartPending = true,
            loadedVersionCode = 28,
            displayVersionName = "1.0.27",
        )
        val providerFlow = MutableStateFlow(ProviderUiState())
        val officialFlow = MutableStateFlow(
            OfficialProviderUiState(
                items = listOf(neteaseShown),
                busyPluginIds = setOf("qqmusic"),
            ),
        )
        val localNetease = OfficialProviderItem(
            catalog = neteaseShown.catalog.copy(available = false),
            installedVersionCode = 29,
            installedVersionName = "1.0.28",
            enabled = false,
            needsRepair = true,
        )

        loadLocalProviderState(
            context = context,
            providerUiStateFlow = providerFlow,
            officialUiStateFlow = officialFlow,
            loadInstalled = { listOf(localNetease) },
            loadLegacyProviders = { _, _ -> },
            refreshUpdates = { _, _ -> },
        )

        val state = officialFlow.value
        assertEquals(setOf("qqmusic"), state.busyPluginIds)
        val merged = state.items.single()
        assertEquals(false, merged.enabled)
        assertTrue(merged.needsRepair)
        assertTrue(merged.restartPending)
        assertEquals(30, merged.selectedRelease?.versionCode)
        assertEquals(28, merged.loadedVersionCode)
        assertEquals("1.0.27", merged.displayVersionName)
    }

    @Test
    fun `loadLocalProviderState preserves updateAvailable when local file is intact`() = runBlocking {
        val neteaseShown = OfficialProviderItem(
            catalog = ProviderCatalogEntry(
                id = "netease",
                displayName = "网易云音乐",
                targetPackages = listOf("com.netease.cloudmusic"),
                available = true,
            ),
            installedVersionCode = 29,
            installedVersionName = "1.0.28",
            enabled = true,
            needsRepair = false,
            selectedRelease = ProviderCatalogRelease(
                versionCode = 30,
                versionName = "1.0.29",
                assetUrl = "https://github.com/juren233/HLE-Providers/releases/download/v30/netease.hlp",
                sha256 = "a".repeat(64),
            ),
            restartPending = true,
        )
        val officialFlow = MutableStateFlow(
            OfficialProviderUiState(
                items = listOf(neteaseShown),
                busyPluginIds = setOf("qqmusic"),
            ),
        )
        val localNetease = OfficialProviderItem(
            catalog = neteaseShown.catalog.copy(available = false),
            installedVersionCode = 29,
            installedVersionName = "1.0.28",
            enabled = true,
            needsRepair = false,
        )

        loadLocalProviderState(
            context = context,
            providerUiStateFlow = MutableStateFlow(ProviderUiState()),
            officialUiStateFlow = officialFlow,
            loadInstalled = { listOf(localNetease) },
            loadLegacyProviders = { _, _ -> },
            refreshUpdates = { _, _ -> },
        )

        val merged = officialFlow.value.items.single()
        assertTrue(merged.updateAvailable)
        assertTrue(merged.restartPending)
        assertEquals(setOf("qqmusic"), officialFlow.value.busyPluginIds)
    }

    @Test
    fun `unknown version card hides unknown version text until loaded`() {
        assumeTrue(runCatching { context.getString(R.string.provider_status_disabled) }.isSuccess)
        val enabledUnknown = OfficialProviderItem(
            catalog = ProviderCatalogEntry(
                id = appleId,
                displayName = "Apple Music",
                targetPackages = listOf(OfficialProviderCatalog.APPLE_MUSIC_PACKAGE_NAME),
                available = false,
            ),
            installedVersionCode = 0,
            installedVersionName = null,
            enabled = true,
        )
        val disabledUnknown = enabledUnknown.copy(enabled = false)

        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                val expanded = remember { mutableStateMapOf<String, Boolean>() }
                OfficialProviderTabContent(
                    officialUiState = OfficialProviderUiState(items = listOf(enabledUnknown)),
                    expandedStates = expanded,
                    onOfficialEnabledChange = { _, _ -> },
                    onUpdateOfficial = {},
                    onRepairOfficial = {},
                    onRemoveOfficial = {},
                    onApplyNowOfficial = {},
                )
            }
        }
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("未知", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("版本号", substring = true).fetchSemanticsNodes().size)
        assertEquals(1, compose.onAllNodesWithText(OfficialProviderCatalog.APPLE_MUSIC_PACKAGE_NAME).fetchSemanticsNodes().size)

        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                val expanded = remember { mutableStateMapOf<String, Boolean>() }
                OfficialProviderTabContent(
                    officialUiState = OfficialProviderUiState(items = listOf(disabledUnknown)),
                    expandedStates = expanded,
                    onOfficialEnabledChange = { _, _ -> },
                    onUpdateOfficial = {},
                    onRepairOfficial = {},
                    onRemoveOfficial = {},
                    onApplyNowOfficial = {},
                )
            }
        }
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("未知", substring = true).fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithText("版本号", substring = true).fetchSemanticsNodes().size)
        assertEquals(
            1,
            compose.onAllNodesWithText("未启用\n${OfficialProviderCatalog.APPLE_MUSIC_PACKAGE_NAME}").fetchSemanticsNodes().size,
        )
    }

    @Test
    fun `lyricProviderPage first frame renders real overview without flashing empty`() {
        assumeTrue(runCatching { context.getString(R.string.lyricon_hero_empty) }.isSuccess)
        context.applicationInfo.sourceDir = moduleApk(withBundledPack = true, bytes = "not-verified-yet".toByteArray()).path

        val gate = CompletableDeferred<Unit>()
        var loadCalls = 0
        var syncCalls = 0
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(LocalNavigator provides Navigator(mutableListOf())) {
                    LyricProviderScreen(
                        loadLocalState = { _, _, _ ->
                            loadCalls++
                            gate.await()
                        },
                        syncInstalled = { _, _, _ ->
                            syncCalls++
                        },
                    )
                }
            }
        }
        compose.waitForIdle()
        // 后台 loadLocalState 尚未完成时，首帧已按同步快照显示 Ready，不先闪「还没有添加插件」，
        // 且 providerRevision 未变化时不触发 syncInstalledProviders 并发重复读。
        assertEquals(0, compose.onAllNodesWithText("还没有添加插件").fetchSemanticsNodes().size)
        assertEquals(1, compose.onAllNodesWithText("1 个插件已启用").fetchSemanticsNodes().size)
        assertEquals(1, loadCalls)
        assertEquals(0, syncCalls)

        // revision 真正变化后，触发一次 syncInstalledProviders。
        OfficialProviderInstaller.revision.bump()
        compose.waitForIdle()
        assertEquals(1, syncCalls)

        gate.complete(Unit)
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null

        // 停用时首帧直接显示 AllDisabled。
        prefs.edit(commit = true) { putBoolean(OfficialProviderCatalog.enabledKey(appleId), false) }
        val gateDisabled = CompletableDeferred<Unit>()
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(LocalNavigator provides Navigator(mutableListOf())) {
                    LyricProviderScreen(
                        loadLocalState = { _, _, _ -> gateDisabled.await() },
                        syncInstalled = { _, _, _ -> },
                    )
                }
            }
        }
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("还没有添加插件").fetchSemanticsNodes().size)
        assertEquals(1, compose.onAllNodesWithText("插件都没有启用").fetchSemanticsNodes().size)
        gateDisabled.complete(Unit)
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null

        // 真为空（已移除内置插件）时首帧显示「还没有添加插件」。
        prefs.edit(commit = true) { putBoolean(OfficialProviderCatalog.removedKey(appleId), true) }
        val gateEmpty = CompletableDeferred<Unit>()
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(LocalNavigator provides Navigator(mutableListOf())) {
                    LyricProviderScreen(
                        loadLocalState = { _, _, _ -> gateEmpty.await() },
                        syncInstalled = { _, _, _ -> },
                    )
                }
            }
        }
        compose.waitForIdle()
        assertEquals(1, compose.onAllNodesWithText("还没有添加插件").fetchSemanticsNodes().size)
        gateEmpty.complete(Unit)
    }

    private fun moduleApk(withBundledPack: Boolean, bytes: ByteArray = ByteArray(0)): File {
        val apk = File(workDir, "module-${System.nanoTime()}.apk")
        ZipOutputStream(apk.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("AndroidManifest.xml"))
            zip.write(ByteArray(8))
            zip.closeEntry()
            if (withBundledPack) {
                val entry = ZipEntry(ProviderBaselinePack.assetEntry(appleId)).apply {
                    method = ZipEntry.STORED
                    size = bytes.size.toLong()
                    compressedSize = bytes.size.toLong()
                    crc = CRC32().apply { update(bytes) }.value
                }
                zip.putNextEntry(entry)
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return apk
    }

    private fun throwingXposedService(): XposedService {
        val binderClass = Class.forName("io.github.libxposed.service.IXposedService")
        val binder = Proxy.newProxyInstance(binderClass.classLoader, arrayOf(binderClass)) { _, method, _ ->
            error("同步快照不该调用 XposedService.${method.name}")
        }
        return XposedService::class.java.getDeclaredConstructor(binderClass)
            .apply { isAccessible = true }
            .newInstance(binder)
    }

    private fun setService(service: XposedService?) {
        RootApplication::class.java.getDeclaredField("xposedService").apply {
            isAccessible = true
            set(null, service)
        }
    }

    private fun ProviderPackVerifierManifest(packBytes: ByteArray) =
        com.juren233.hyperlyricsenhanced.provider.ProviderPackVerifier.readManifest(packBytes.inputStream())
}
