/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.ui.page.hooksettings

import androidx.compose.animation.core.EaseInOut
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderItem
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderUiState
import com.juren233.hyperlyricsenhanced.provider.ProviderCatalogEntry
import com.juren233.hyperlyricsenhanced.provider.ProviderCatalogRelease
import com.juren233.hyperlyricsenhanced.provider.ProviderPackManifest
import com.juren233.hyperlyricsenhanced.ui.component.HeroTone
import com.juren233.hyperlyricsenhanced.ui.page.main.OneTapRefreshSelectionPolicy
import com.juren233.hyperlyricsenhanced.ui.page.setupProviderAddSuccessMessage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Download
import top.yukonga.miuix.kmp.icon.extended.MoreCircle
import top.yukonga.miuix.kmp.icon.extended.Ok

class OfficialProviderDownloadModelTest {

    @Before
    fun setUp() {
        OfficialProviderPendingRestartStore.resetForTest()
    }

    @After
    fun tearDown() {
        OfficialProviderPendingRestartStore.resetForTest()
    }

    private fun item(
        id: String,
        installedVersionCode: Int = 0,
        releaseVersionCode: Int? = 10,
        releaseVersionName: String? = "1.0.10",
    ): OfficialProviderItem {
        val definition = requireNotNull(OfficialProviderCatalog.definitionForId(id)) {
            "未知插件 id: $id"
        }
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
                    sha256 = "a".repeat(64),
                )
            },
        )
    }

    private fun manifest(id: String, versionCode: Int = 10, versionName: String = "1.0.10"): ProviderPackManifest {
        val definition = requireNotNull(OfficialProviderCatalog.definitionForId(id))
        return ProviderPackManifest(
            schemaVersion = 1,
            pluginApiVersion = OfficialProviderCatalog.PLUGIN_API_VERSION,
            pluginId = id,
            displayName = definition.displayName,
            versionName = versionName,
            versionCode = versionCode,
            minCoreVersionCode = 1,
            entryClass = "com.example.Entry",
            providerPackageName = OfficialProviderCatalog.OFFICIAL_PROVIDER_PACKAGE_PREFIX + id,
            targetPackages = definition.targetPackages.toList(),
            classesSha256 = "b".repeat(64),
        )
    }

    @Test
    fun `partition splits matched and others in catalog order`() {
        val items = listOf(item("netease"), item("qqmusic"), item("kugou"), item("qishui"))

        val withMatch = partitionDownloadProviders(items, setOf("com.miui.player", "com.luna.music"))
        assertTrue(withMatch.canReadInstalledApps)
        assertEquals(listOf("qqmusic", "qishui"), withMatch.matched.map { it.catalog.id })
        assertEquals(listOf("netease", "kugou"), withMatch.others.map { it.catalog.id })

        val noMatch = partitionDownloadProviders(items, emptySet())
        assertTrue(noMatch.canReadInstalledApps)
        assertTrue(noMatch.matched.isEmpty())
        assertEquals(listOf("netease", "qqmusic", "kugou", "qishui"), noMatch.others.map { it.catalog.id })

        val unreadable = partitionDownloadProviders(items, null)
        assertFalse(unreadable.canReadInstalledApps)
        assertTrue(unreadable.matched.isEmpty())
        assertEquals(listOf("netease", "qqmusic", "kugou", "qishui"), unreadable.others.map { it.catalog.id })
    }

    @Test
    fun `package tags use target display names and mark installed only when app list readable`() {
        val qq = item("qqmusic")

        val tags = packageTagsFor(qq, setOf("com.tencent.qqmusic", "com.miui.player"))
        assertEquals(
            listOf(
                DownloadPackageTag("com.tencent.qqmusic", "QQ音乐", installed = true),
                DownloadPackageTag("com.tencent.qqmusicpad", "QQ音乐HD", installed = false),
                DownloadPackageTag("com.miui.player", "小米音乐", installed = true),
                DownloadPackageTag("com.tencent.freemusic", "QQ音乐简洁版", installed = false),
            ),
            tags,
        )

        val unreadableTags = packageTagsFor(qq, null)
        assertTrue(unreadableTags.none { it.installed })

        // 合并同名渠道后只对应 1 个 App 时不显示 App 名标签。
        assertTrue(packageTagsFor(item("netease"), emptySet()).isEmpty())
        assertTrue(packageTagsFor(item("netease"), setOf("com.hihonor.cloudmusic")).isEmpty())
        assertTrue(packageTagsFor(item("qishui"), setOf("com.luna.music")).isEmpty())
        assertTrue(packageTagsFor(item("salt-player"), emptySet()).isEmpty())
        assertTrue(packageTagsFor(item("spotify"), emptySet()).isEmpty())
    }

    @Test
    fun `row hints apply only to system media runtime and salt player`() {
        assertEquals(DownloadRowHint.SYSTEM_MEDIA_RUNTIME, downloadRowHintFor(item("qishui")))
        assertEquals(DownloadRowHint.SALT_PLAYER_UPGRADE, downloadRowHintFor(item("salt-player")))
        assertNull(downloadRowHintFor(item("netease")))
        assertNull(downloadRowHintFor(item("qqmusic")))
        assertNull(downloadRowHintFor(item("applemusic")))
    }

    @Test
    fun `only loading hero uses neutral tone and other states match expected icons and permission state`() {
        val neutralKinds = DownloadHeroKind.entries.filter { downloadHeroAppearance(it).first == HeroTone.Neutral }
        assertEquals(listOf(DownloadHeroKind.Loading), neutralKinds)
        assertEquals(HeroTone.Neutral to MiuixIcons.MoreCircle, downloadHeroAppearance(DownloadHeroKind.Loading))
        assertEquals(HeroTone.Accent to MiuixIcons.Download, downloadHeroAppearance(DownloadHeroKind.NoPermission))
        assertEquals(MiuixIcons.Ok, downloadHeroAppearance(DownloadHeroKind.AllAdded).second)
        assertSame(
            downloadHeroAppearance(DownloadHeroKind.AllAdded).second,
            downloadHeroAppearance(DownloadHeroKind.DeviceDone).second,
        )

        val idleState = OfficialProviderUiState(items = listOf(item("netease")), isLoading = false)
        val noPermHero = resolveDownloadHeroState(
            uiState = idleState,
            availableItems = availableDownloadProviders(idleState.items),
            partition = partitionDownloadProviders(availableDownloadProviders(idleState.items), null),
            hasSessionAddedPlugins = false,
        )
        assertEquals(DownloadHeroKind.NoPermission, noPermHero.kind)

        val neutralHero = resolveDownloadHeroState(
            uiState = idleState,
            availableItems = availableDownloadProviders(idleState.items),
            partition = partitionDownloadProviders(availableDownloadProviders(idleState.items), emptySet()),
            hasSessionAddedPlugins = false,
        )
        assertEquals(DownloadHeroKind.Neutral, neutralHero.kind)
    }

    @Test
    fun `first frame loading state never reports all added or error`() {
        val state = OfficialProviderUiState(isLoading = true)
        val available = availableDownloadProviders(state.items)
        val partition = partitionDownloadProviders(available, emptySet())
        val hero = resolveDownloadHeroState(state, available, partition, hasSessionAddedPlugins = false)

        assertEquals(DownloadHeroKind.Loading, hero.kind)
    }

    @Test
    fun `single install merges state without reloading catalog or toggling isLoading`() = runBlocking {
        val netease = item("netease")
        val qqmusic = item("qqmusic")
        val stateFlow = MutableStateFlow(OfficialProviderUiState(items = listOf(netease, qqmusic), isLoading = false))
        val added = mutableListOf<String>()

        val result = installDownloadableProvider(
            item = netease,
            stateFlow = stateFlow,
            onAdded = { added += it.catalog.id },
            install = { manifest("netease", versionCode = 10, versionName = "1.0.10") },
        )

        assertTrue(result.isSuccess)
        assertEquals(listOf("netease"), added)
        assertFalse(stateFlow.value.isLoading)
        assertTrue(stateFlow.value.busyPluginIds.isEmpty())
        val mergedNetease = stateFlow.value.items.first { it.catalog.id == "netease" }
        val untouchedQq = stateFlow.value.items.first { it.catalog.id == "qqmusic" }
        assertTrue(mergedNetease.installed)
        assertEquals("1.0.10", mergedNetease.displayVersionName)
        assertFalse(untouchedQq.installed)
        assertSame(qqmusic, untouchedQq)
    }

    @Test
    fun `batch install adds only matched downloadable items and continues past failures`() = runBlocking {
        val matchedDownloadable1 = item("netease")
        val matchedUnavailable = item("kugou", releaseVersionCode = null, releaseVersionName = null)
        val matchedDownloadable2 = item("qqmusic")
        val unmatched = item("spotify")
        val stateFlow = MutableStateFlow(
            OfficialProviderUiState(
                items = listOf(matchedDownloadable1, matchedUnavailable, matchedDownloadable2, unmatched),
                isLoading = false,
            ),
        )
        val attempted = mutableListOf<String>()
        val added = mutableListOf<String>()
        val batchStates = mutableListOf<Boolean>()

        val failed = installMatchedProvidersBatch(
            targets = listOf(matchedDownloadable1, matchedUnavailable, matchedDownloadable2),
            stateFlow = stateFlow,
            onBatchStateChange = { batchStates += it },
            onAdded = { added += it.catalog.id },
            install = { target ->
                attempted += target.catalog.id
                if (target.catalog.id == "netease") {
                    error("网络超时")
                }
                manifest(target.catalog.id)
            },
        )

        assertEquals(listOf(true, false), batchStates)
        assertEquals(listOf("netease", "qqmusic"), attempted)
        assertEquals(listOf("netease"), failed.map { it.catalog.id })
        assertEquals(listOf("qqmusic"), added)
        assertFalse(stateFlow.value.items.first { it.catalog.id == "netease" }.installed)
        assertTrue(stateFlow.value.items.first { it.catalog.id == "qqmusic" }.installed)
        assertFalse(stateFlow.value.items.first { it.catalog.id == "spotify" }.installed)
        assertTrue(stateFlow.value.busyPluginIds.isEmpty())
    }

    @Test
    fun `installDownloadableProvider rejects duplicate tap while busy`() = runBlocking {
        val netease = item("netease")
        val stateFlow = MutableStateFlow(OfficialProviderUiState(items = listOf(netease), isLoading = false))
        val gate = CompletableDeferred<Unit>()
        var installCalls = 0

        val firstJob = async {
            installDownloadableProvider(
                item = netease,
                stateFlow = stateFlow,
                onAdded = {},
                install = {
                    installCalls++
                    gate.await()
                    manifest("netease")
                },
            )
        }
        // 等到第一个协程挂在 gate 上，此时 busyPluginIds 包含 netease。
        while ("netease" !in stateFlow.value.busyPluginIds) {
            kotlinx.coroutines.yield()
        }

        val duplicateResult = installDownloadableProvider(
            item = netease,
            stateFlow = stateFlow,
            onAdded = {},
            install = {
                installCalls++
                manifest("netease")
            },
        )
        assertTrue(duplicateResult.isFailure)
        assertEquals(1, installCalls)

        gate.complete(Unit)
        assertTrue(firstJob.await().isSuccess)
    }

    @Test
    fun `pending summary lists installed non-system music apps only and ignores systemMediaRuntime`() {
        val summary = requireNotNull(
            buildPendingRestartSummary(
                addedPlugins = listOf(item("qishui"), item("qqmusic")),
                installedPackageLabels = mapOf(
                    "com.luna.music" to "汽水音乐",
                    "com.tencent.qqmusic" to "QQ音乐",
                    "com.miui.player" to "小米音乐",
                ),
                currentScopes = setOf("com.android.systemui", "com.tencent.qqmusic", "com.miui.player"),
            ),
        )

        assertEquals(1, summary.addedCount)
        assertEquals(
            listOf(
                PendingProcessTarget("com.tencent.qqmusic", "QQ音乐"),
                PendingProcessTarget("com.miui.player", "小米音乐"),
            ),
            summary.processTargets,
        )
        assertEquals(
            listOf(
                "com.tencent.qqmusic",
                "com.miui.player",
            ),
            summary.refreshPackages,
        )
    }

    @Test
    fun `pending summary returns null when no process requires restart`() {
        assertNull(
            buildPendingRestartSummary(
                addedPlugins = listOf(item("qishui")),
                installedPackageLabels = mapOf("com.luna.music" to "汽水音乐"),
                currentScopes = emptySet(),
            ),
        )
        assertNull(
            buildPendingRestartSummary(
                addedPlugins = listOf(item("qqmusic")),
                installedPackageLabels = mapOf("com.netease.cloudmusic" to "网易云音乐"),
                currentScopes = emptySet(),
            ),
        )
    }

    @Test
    fun `pending summary shows missing scopes only when missing and scopes are readable`() {
        val installed = mapOf(
            "com.tencent.qqmusic" to "QQ音乐",
            "com.miui.player" to "小米音乐",
            "com.luna.music" to "汽水音乐",
        )
        val added = listOf(item("qqmusic"), item("qishui"))

        // 缺小米音乐作用域：仅列出小米音乐，不列出未安装的 QQ音乐HD/简洁版，也不列汽水音乐。
        val missing = requireNotNull(
            buildPendingRestartSummary(
                addedPlugins = added,
                installedPackageLabels = installed,
                currentScopes = setOf("com.android.systemui", "com.tencent.qqmusic"),
            ),
        )
        assertEquals(listOf("小米音乐"), missing.missingScopeLabels)

        // 都不缺：不显示。
        val noneMissing = requireNotNull(
            buildPendingRestartSummary(
                addedPlugins = added,
                installedPackageLabels = installed,
                currentScopes = setOf("com.android.systemui", "com.tencent.qqmusic", "com.miui.player"),
            ),
        )
        assertTrue(noneMissing.missingScopeLabels.isEmpty())

        // 读不到作用域：不显示。
        val unreadableScope = requireNotNull(
            buildPendingRestartSummary(
                addedPlugins = added,
                installedPackageLabels = installed,
                currentScopes = null,
            ),
        )
        assertTrue(unreadableScope.missingScopeLabels.isEmpty())
    }

    @Test
    fun `skeleton motion spec and row variations match scheme A`() {
        assertEquals(0.45f, DownloadSkeletonMotionSpec.MinAlpha)
        assertEquals(1.0f, DownloadSkeletonMotionSpec.MaxAlpha)
        assertEquals(1600, DownloadSkeletonMotionSpec.CycleDurationMs)
        assertEquals(800, DownloadSkeletonMotionSpec.HalfCycleDurationMs)
        assertEquals(140, DownloadSkeletonMotionSpec.StaggerStepMs)
        assertSame(EaseInOut, DownloadSkeletonMotionSpec.Easing)
        assertEquals(
            listOf(0, 140, 280, 420),
            (0..3).map(DownloadSkeletonMotionSpec::rowDelayMs),
        )

        assertEquals(4, DownloadSkeletonRows.size)
        assertEquals(4, DownloadSkeletonRows.map { it.titleWidthFraction }.distinct().size)
        assertEquals(4, DownloadSkeletonRows.map { it.versionWidthFraction }.distinct().size)
        DownloadSkeletonRows.forEach { row ->
            assertTrue(row.tagWidths.size in 1..3)
        }
    }

    @Test
    fun `feedback buttons stay side by side when both labels fit half the width`() {
        assertFalse(shouldStackButtonPair(naturalWidths = listOf(300, 320), availableWidth = 700, spacing = 24))
    }

    @Test
    fun `feedback buttons stack when either label is wider than half the width`() {
        assertTrue(shouldStackButtonPair(naturalWidths = listOf(300, 400), availableWidth = 700, spacing = 24))
        assertTrue(shouldStackButtonPair(naturalWidths = listOf(339, 100), availableWidth = 700, spacing = 24))
    }

    @Test
    fun `pending restart store deduplicates by pluginId, updates requiresScope, and reopens after dismiss`() {
        val netease = item("netease")
        val updatedNetease = netease.copy(
            catalog = netease.catalog.copy(targetPackages = listOf("com.netease.cloudmusic")),
        )

        OfficialProviderPendingRestartStore.record(netease, requiresScope = true)
        OfficialProviderPendingRestartStore.dismiss()
        assertTrue(OfficialProviderPendingRestartStore.state.value.dismissed)

        OfficialProviderPendingRestartStore.record(updatedNetease, requiresScope = false)
        val state = OfficialProviderPendingRestartStore.state.value
        assertFalse(state.dismissed)
        assertEquals(1, state.entries.size)
        val entry = state.entries.single()
        assertEquals("netease", entry.pluginId)
        assertEquals(listOf("com.netease.cloudmusic"), entry.targetPackages)
        assertFalse(entry.requiresScope)
        assertFalse(entry.systemMediaRuntime)
    }

    @Test
    fun `pending restart store remove keeps dismissed while non-empty and resets when emptied`() {
        OfficialProviderPendingRestartStore.record(item("netease"), requiresScope = true)
        OfficialProviderPendingRestartStore.record(item("qqmusic"), requiresScope = false)
        OfficialProviderPendingRestartStore.dismiss()

        OfficialProviderPendingRestartStore.remove("netease")
        assertEquals(listOf("qqmusic"), OfficialProviderPendingRestartStore.state.value.entries.map { it.pluginId })
        assertTrue(OfficialProviderPendingRestartStore.state.value.dismissed)

        OfficialProviderPendingRestartStore.remove("qqmusic")
        assertTrue(OfficialProviderPendingRestartStore.state.value.entries.isEmpty())
        assertFalse(OfficialProviderPendingRestartStore.state.value.dismissed)
    }

    @Test
    fun `pending restart store record ignores systemMediaRuntime and keeps dismissed state`() {
        OfficialProviderPendingRestartStore.record(item("qishui"), requiresScope = true)
        assertTrue(OfficialProviderPendingRestartStore.state.value.entries.isEmpty())

        OfficialProviderPendingRestartStore.record(item("netease"), requiresScope = true)
        OfficialProviderPendingRestartStore.dismiss()
        OfficialProviderPendingRestartStore.record(item("qishui"), requiresScope = true)

        val state = OfficialProviderPendingRestartStore.state.value
        assertEquals(listOf("netease"), state.entries.map { it.pluginId })
        assertTrue(state.dismissed)
    }

    @Test
    fun `pending restart store onProcessesRestarted clears matching music apps without system ui and keeps partial restarts`() {
        val installed = setOf("com.tencent.qqmusic", "com.miui.player", "com.luna.music")
        OfficialProviderPendingRestartStore.record(item("qishui"), requiresScope = true)
        OfficialProviderPendingRestartStore.record(item("qqmusic"), requiresScope = true)
        OfficialProviderPendingRestartStore.dismiss()
        assertEquals(listOf("qqmusic"), OfficialProviderPendingRestartStore.state.value.entries.map { it.pluginId })

        // 仅重启系统界面时，音乐 App 插件仍需重启对应音乐 App，保留条目。
        OfficialProviderPendingRestartStore.onProcessesRestarted(
            restartedPackages = listOf(OneTapRefreshSelectionPolicy.SYSTEM_UI_PACKAGE),
            installedPackages = installed,
        )
        assertEquals(listOf("qqmusic"), OfficialProviderPendingRestartStore.state.value.entries.map { it.pluginId })
        assertTrue(OfficialProviderPendingRestartStore.state.value.dismissed)

        // 仅重启部分已安装音乐 App：保留条目。
        OfficialProviderPendingRestartStore.onProcessesRestarted(
            restartedPackages = listOf("com.tencent.qqmusic"),
            installedPackages = installed,
        )
        assertEquals(listOf("qqmusic"), OfficialProviderPendingRestartStore.state.value.entries.map { it.pluginId })
        assertTrue(OfficialProviderPendingRestartStore.state.value.dismissed)

        // 仅重启余下另一半音乐 App（未在同一次重启里覆盖全部已装目标）：不做跨多次重启累计，仍保留。
        OfficialProviderPendingRestartStore.onProcessesRestarted(
            restartedPackages = listOf("com.miui.player"),
            installedPackages = installed,
        )
        assertEquals(listOf("qqmusic"), OfficialProviderPendingRestartStore.state.value.entries.map { it.pluginId })
        assertTrue(OfficialProviderPendingRestartStore.state.value.dismissed)

        // 单次重启覆盖全部已安装的音乐 App（无需重启系统界面）：移空并重置 dismissed。
        OfficialProviderPendingRestartStore.onProcessesRestarted(
            restartedPackages = listOf("com.tencent.qqmusic", "com.miui.player"),
            installedPackages = installed,
        )
        assertTrue(OfficialProviderPendingRestartStore.state.value.entries.isEmpty())
        assertFalse(OfficialProviderPendingRestartStore.state.value.dismissed)
    }

    @Test
    fun `pending restart store onProcessesRestarted with null installedPackages keeps normal plugins on system ui only`() {
        OfficialProviderPendingRestartStore.record(item("qishui"), requiresScope = true)
        OfficialProviderPendingRestartStore.record(item("netease"), requiresScope = true)
        OfficialProviderPendingRestartStore.dismiss()

        OfficialProviderPendingRestartStore.onProcessesRestarted(
            restartedPackages = listOf(OneTapRefreshSelectionPolicy.SYSTEM_UI_PACKAGE),
            installedPackages = null,
        )

        assertEquals(listOf("netease"), OfficialProviderPendingRestartStore.state.value.entries.map { it.pluginId })
        assertTrue(OfficialProviderPendingRestartStore.state.value.dismissed)
    }

    @Test
    fun `pending restart store onProcessesRestarted with null installedPackages requires all non-system targetPackages in one restart`() {
        OfficialProviderPendingRestartStore.record(item("netease"), requiresScope = true)
        OfficialProviderPendingRestartStore.dismiss()

        // 只覆盖部分非系统目标包，且两次分别重启也不累计，仍保留。
        OfficialProviderPendingRestartStore.onProcessesRestarted(
            restartedPackages = listOf("com.netease.cloudmusic"),
            installedPackages = null,
        )
        assertEquals(listOf("netease"), OfficialProviderPendingRestartStore.state.value.entries.map { it.pluginId })
        assertTrue(OfficialProviderPendingRestartStore.state.value.dismissed)

        OfficialProviderPendingRestartStore.onProcessesRestarted(
            restartedPackages = listOf("com.hihonor.cloudmusic"),
            installedPackages = null,
        )
        assertEquals(listOf("netease"), OfficialProviderPendingRestartStore.state.value.entries.map { it.pluginId })
        assertTrue(OfficialProviderPendingRestartStore.state.value.dismissed)

        // 单次重启覆盖全部非系统目标包（不含系统界面）：清除并重置 dismissed。
        OfficialProviderPendingRestartStore.onProcessesRestarted(
            restartedPackages = listOf("com.netease.cloudmusic", "com.hihonor.cloudmusic"),
            installedPackages = null,
        )
        assertTrue(OfficialProviderPendingRestartStore.state.value.entries.isEmpty())
        assertFalse(OfficialProviderPendingRestartStore.state.value.dismissed)
    }

    @Test
    fun `buildPendingRestartSummary skips scope check when requiresScope is false and filters per entry`() {
        assertNull(buildPendingRestartSummary(emptyList<PendingRestartEntry>(), emptyMap(), emptySet()))

        val installed = mapOf(
            "com.netease.cloudmusic" to "网易云音乐",
            "com.tencent.qqmusic" to "QQ音乐",
        )
        // requiresScope = false：即使 currentScopes 为空也不提示缺少 LSPosed 作用域。
        val withoutScopeCheck = requireNotNull(
            buildPendingRestartSummary(
                entries = listOf(
                    PendingRestartEntry("netease", listOf("com.netease.cloudmusic"), requiresScope = false),
                ),
                installedPackageLabels = installed,
                currentScopes = setOf("com.android.systemui"),
            ),
        )
        assertEquals(1, withoutScopeCheck.addedCount)
        assertEquals(listOf("com.netease.cloudmusic"), withoutScopeCheck.refreshPackages)
        assertTrue(withoutScopeCheck.missingScopeLabels.isEmpty())

        // 混合条目：进程列表包含两者已装 App，作用域校验仅针对 requiresScope = true 的条目。
        val mixed = requireNotNull(
            buildPendingRestartSummary(
                entries = listOf(
                    PendingRestartEntry("netease", listOf("com.netease.cloudmusic"), requiresScope = false),
                    PendingRestartEntry("qqmusic", listOf("com.tencent.qqmusic"), requiresScope = true),
                ),
                installedPackageLabels = installed,
                currentScopes = setOf("com.android.systemui"),
            ),
        )
        assertEquals(2, mixed.addedCount)
        assertEquals(
            listOf(
                "com.netease.cloudmusic",
                "com.tencent.qqmusic",
            ),
            mixed.refreshPackages,
        )
        assertEquals(listOf("QQ音乐"), mixed.missingScopeLabels)
    }

    @Test
    fun `buildPendingRestartSummary falls back to deduplicated display labels and non-system targetPackages when app list unreadable`() {
        assertNull(
            buildPendingRestartSummary(
                entries = listOf(
                    PendingRestartEntry("qishui", listOf("com.luna.music"), requiresScope = true),
                ),
                installedPackageLabels = null,
                currentScopes = emptySet(),
            ),
        )

        val qqSummary = requireNotNull(
            buildPendingRestartSummary(
                entries = listOf(
                    PendingRestartEntry(
                        "qqmusic",
                        OfficialProviderCatalog.definitionForId("qqmusic")!!.targetPackages.toList(),
                        requiresScope = true,
                    ),
                ),
                installedPackageLabels = null,
                currentScopes = emptySet(),
            ),
        )
        assertEquals(
            listOf(
                PendingProcessTarget("com.tencent.qqmusic", "QQ音乐"),
                PendingProcessTarget("com.tencent.qqmusicpad", "QQ音乐HD"),
                PendingProcessTarget("com.miui.player", "小米音乐"),
                PendingProcessTarget("com.tencent.freemusic", "QQ音乐简洁版"),
            ),
            qqSummary.processTargets,
        )
        assertEquals(
            listOf(
                "com.tencent.qqmusic",
                "com.tencent.qqmusicpad",
                "com.miui.player",
                "com.tencent.freemusic",
            ),
            qqSummary.refreshPackages,
        )

        val normalPlugins = requireNotNull(
            buildPendingRestartSummary(
                entries = listOf(
                    PendingRestartEntry("qishui", listOf("com.luna.music"), requiresScope = true),
                    PendingRestartEntry(
                        "netease",
                        listOf(
                            OneTapRefreshSelectionPolicy.SYSTEM_UI_PACKAGE,
                            "com.netease.cloudmusic",
                            "android",
                            "com.hihonor.cloudmusic",
                        ),
                        requiresScope = true,
                    ),
                    PendingRestartEntry(
                        "duplicate",
                        listOf("com.netease.cloudmusic", "com.tencent.qqmusic"),
                        requiresScope = false,
                        systemMediaRuntime = false,
                    ),
                ),
                installedPackageLabels = null,
                currentScopes = emptySet(),
            ),
        )
        assertEquals(2, normalPlugins.addedCount)
        assertEquals(
            listOf(
                "com.netease.cloudmusic",
                "com.hihonor.cloudmusic",
                "com.tencent.qqmusic",
            ),
            normalPlugins.refreshPackages,
        )
        assertEquals(
            listOf(
                PendingProcessTarget("com.netease.cloudmusic", "网易云音乐"),
                PendingProcessTarget("com.tencent.qqmusic", "com.tencent.qqmusic"),
            ),
            normalPlugins.processTargets,
        )
        assertTrue(normalPlugins.missingScopeLabels.isEmpty())
    }

    @Test
    fun `setup add success message skips restart prompt for systemMediaRuntime`() {
        assertEquals(
            "插件已添加，已自动生效",
            setupProviderAddSuccessMessage(
                item = item("qishui"),
                restartFormat = "插件已添加，请重启%1\$s",
                autoApplyMessage = "插件已添加，已自动生效",
            ),
        )
        assertEquals(
            "插件已添加，请重启网易云音乐",
            setupProviderAddSuccessMessage(
                item = item("netease"),
                restartFormat = "插件已添加，请重启%1\$s",
                autoApplyMessage = "插件已添加，已自动生效",
            ),
        )
    }

    @Test
    fun `device done hero state propagates hasPendingRestart flag`() {
        val available = listOf(item("netease"))
        val partition = partitionDownloadProviders(available, setOf("com.luna.music"))
        val idle = OfficialProviderUiState(items = available, isLoading = false)

        val pendingHero = resolveDownloadHeroState(
            uiState = idle,
            availableItems = available,
            partition = partition,
            hasSessionAddedPlugins = true,
            hasPendingRestart = true,
        )
        assertEquals(DownloadHeroKind.DeviceDone, pendingHero.kind)
        assertTrue(pendingHero.hasPendingRestart)

        val appliedHero = resolveDownloadHeroState(
            uiState = idle,
            availableItems = available,
            partition = partition,
            hasSessionAddedPlugins = true,
            hasPendingRestart = false,
        )
        assertEquals(DownloadHeroKind.DeviceDone, appliedHero.kind)
        assertFalse(appliedHero.hasPendingRestart)
    }
}
