/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.ui.page.hooksettings

import androidx.compose.ui.graphics.vector.ImageVector
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderAcquisitionLog
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderItem
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderScopeManager
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderUiState
import com.juren233.hyperlyricsenhanced.provider.ProviderPackManifest
import com.juren233.hyperlyricsenhanced.ui.component.HeroTone
import com.juren233.hyperlyricsenhanced.ui.component.StatusGlyphs
import com.juren233.hyperlyricsenhanced.ui.page.main.OneTapRefreshSelectionPolicy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Download
import top.yukonga.miuix.kmp.icon.extended.MoreCircle
import top.yukonga.miuix.kmp.icon.extended.Ok

/** 可添加插件页分组结果；顺序沿用 [OfficialProviderCatalog.definitions]。 */
internal data class DownloadProviderPartition(
    val matched: List<OfficialProviderItem>,
    val others: List<OfficialProviderItem>,
    val canReadInstalledApps: Boolean,
)

/** 插件目标包名对应的展示标签。 */
internal data class DownloadPackageTag(
    val packageName: String,
    val label: String,
    val installed: Boolean,
)

/** 行内第三行的补充提示类型（仅特定插件显示）。 */
internal enum class DownloadRowHint {
    SYSTEM_MEDIA_RUNTIME,
    SALT_PLAYER_UPGRADE,
}

internal enum class DownloadHeroKind {
    Loading,
    Error,
    AllAdded,
    DeviceDone,
    Matched,
    NoPermission,
    Neutral,
}

internal data class DownloadHeroState(
    val kind: DownloadHeroKind,
    val availableCount: Int = 0,
    val matchedCount: Int = 0,
    val canReadInstalledApps: Boolean = true,
    val showAddAllButton: Boolean = false,
    val hasPendingRestart: Boolean = false,
    val errorMessage: String? = null,
)

private fun isNonSystemTargetPackage(packageName: String): Boolean =
    packageName != OneTapRefreshSelectionPolicy.SYSTEM_UI_PACKAGE && packageName != "android"

/** 底部「待生效」卡列出的需要重启的进程。 */
internal data class PendingProcessTarget(
    val packageName: String,
    val label: String,
)

/** 底部「待生效」卡所需的完整状态。 */
internal data class PendingRestartSummary(
    val addedCount: Int,
    val processTargets: List<PendingProcessTarget>,
    val refreshPackages: List<String>,
    val missingScopeLabels: List<String>,
)

/** 跨页共享的待重启条目；[requiresScope] 为 true 时才校验并提示缺失的 LSPosed 作用域。 */
internal data class PendingRestartEntry(
    val pluginId: String,
    val targetPackages: List<String>,
    val requiresScope: Boolean,
    val systemMediaRuntime: Boolean = OfficialProviderCatalog.definitionForId(pluginId)?.systemMediaRuntime == true,
)

/** 跨页共享的待重启卡状态。 */
internal data class PendingRestartStoreState(
    val entries: List<PendingRestartEntry> = emptyList(),
    val dismissed: Boolean = false,
)

/**
 * 「未添加的插件」页与「Lyricon 配置」页共用的进程级待重启状态。
 * 只记录本次进程会话内的用户操作，避免把后台遗留状态直接弹在页面底部。
 */
internal object OfficialProviderPendingRestartStore {
    private val _state = MutableStateFlow(PendingRestartStoreState())
    val state: StateFlow<PendingRestartStoreState> = _state.asStateFlow()

    fun record(item: OfficialProviderItem, requiresScope: Boolean) {
        val isSystemMedia =
            OfficialProviderCatalog.definitionForId(item.catalog.id)?.systemMediaRuntime == true
        if (isSystemMedia) {
            remove(item.catalog.id)
            return
        }
        val entry = PendingRestartEntry(
            pluginId = item.catalog.id,
            targetPackages = item.catalog.targetPackages.toList(),
            requiresScope = requiresScope,
        )
        _state.update { current ->
            PendingRestartStoreState(
                entries = current.entries.filterNot { it.pluginId == entry.pluginId } + entry,
                dismissed = false,
            )
        }
    }

    fun remove(pluginId: String) {
        _state.update { current ->
            val remaining = current.entries.filterNot { it.pluginId == pluginId }
            PendingRestartStoreState(
                entries = remaining,
                dismissed = if (remaining.isEmpty()) false else current.dismissed,
            )
        }
    }

    fun dismiss() {
        _state.update { it.copy(dismissed = true) }
    }

    fun onProcessesRestarted(
        restartedPackages: Collection<String>,
        installedPackages: Set<String>?,
    ) {
        val restartedSet = restartedPackages.toSet()
        if (restartedSet.isEmpty()) return
        _state.update { current ->
            val remaining = current.entries.filterNot { entry ->
                val isSystemMedia = entry.systemMediaRuntime ||
                    OfficialProviderCatalog.definitionForId(entry.pluginId)?.systemMediaRuntime == true
                if (isSystemMedia) {
                    true
                } else {
                    val requiredPackages = if (installedPackages == null) {
                        entry.targetPackages.filter(::isNonSystemTargetPackage)
                    } else {
                        entry.targetPackages.filter {
                            it in installedPackages && isNonSystemTargetPackage(it)
                        }
                    }
                    requiredPackages.all { it in restartedSet }
                }
            }
            PendingRestartStoreState(
                entries = remaining,
                dismissed = if (remaining.isEmpty()) false else current.dismissed,
            )
        }
    }

    fun resetForTest() {
        _state.value = PendingRestartStoreState()
    }
}

/** 完成态头卡（「手机上的 App 都加好了」与「全部添加完」）共用的装饰图标。 */
internal val DownloadDoneDecorationIcon: ImageVector get() = MiuixIcons.Ok

internal fun downloadHeroAppearance(kind: DownloadHeroKind): Pair<HeroTone, ImageVector> = when (kind) {
    DownloadHeroKind.Loading -> HeroTone.Neutral to MiuixIcons.MoreCircle
    DownloadHeroKind.Error -> HeroTone.Warning to StatusGlyphs.Warning
    DownloadHeroKind.AllAdded -> HeroTone.Success to DownloadDoneDecorationIcon
    DownloadHeroKind.DeviceDone -> HeroTone.Success to DownloadDoneDecorationIcon
    DownloadHeroKind.Matched -> HeroTone.Accent to MiuixIcons.Download
    DownloadHeroKind.NoPermission -> HeroTone.Accent to MiuixIcons.Download
    DownloadHeroKind.Neutral -> HeroTone.Accent to MiuixIcons.Download
}

internal fun availableDownloadProviders(items: List<OfficialProviderItem>): List<OfficialProviderItem> =
    items.filter { item ->
        !item.installed && OfficialProviderCatalog.shouldShowInDownloadList(item.catalog.id)
    }

/**
 * 将可添加插件分成「你手机上的 App」与「其他插件」。
 * [installedPackages] 为 null 表示无法读取应用列表：不分组，全部放入 [DownloadProviderPartition.others]。
 */
internal fun partitionDownloadProviders(
    availableItems: List<OfficialProviderItem>,
    installedPackages: Set<String>?,
): DownloadProviderPartition {
    if (installedPackages == null) {
        return DownloadProviderPartition(
            matched = emptyList(),
            others = availableItems,
            canReadInstalledApps = false,
        )
    }
    val matched = mutableListOf<OfficialProviderItem>()
    val others = mutableListOf<OfficialProviderItem>()
    availableItems.forEach { item ->
        if (item.catalog.targetPackages.any { it in installedPackages }) {
            matched += item
        } else {
            others += item
        }
    }
    return DownloadProviderPartition(
        matched = matched,
        others = others,
        canReadInstalledApps = true,
    )
}

private fun mergedPackageTags(
    targetPackages: Iterable<String>,
    definition: OfficialProviderCatalog.Definition?,
    installedPackages: Set<String>?,
): List<DownloadPackageTag> = targetPackages
    .map { packageName ->
        DownloadPackageTag(
            packageName = packageName,
            label = definition?.displayNameForPackage(packageName) ?: packageName,
            installed = installedPackages != null && packageName in installedPackages,
        )
    }
    // 同名不同渠道包（如网易云音乐官包与荣耀版）合并为一个标签；任一已安装即标为已安装。
    .groupBy(DownloadPackageTag::label)
    .values
    .map { group ->
        group.first().copy(installed = group.any(DownloadPackageTag::installed))
    }

internal fun packageTagsFor(
    item: OfficialProviderItem,
    installedPackages: Set<String>?,
): List<DownloadPackageTag> {
    val merged = mergedPackageTags(
        targetPackages = item.catalog.targetPackages,
        definition = OfficialProviderCatalog.definitionForId(item.catalog.id),
        installedPackages = installedPackages,
    )
    // 合并后只对应一个 App 名时标题已直接说明该 App，不再重复显示 App 名标签。
    return if (merged.size <= 1) emptyList() else merged
}

internal fun firstInstalledTargetPackage(
    item: OfficialProviderItem,
    installedPackages: Set<String>?,
): String? =
    if (installedPackages == null) null
    else item.catalog.targetPackages.firstOrNull { it in installedPackages }

internal fun downloadVersionText(item: OfficialProviderItem): String? =
    item.selectedRelease?.versionName ?: item.catalog.versionName

internal fun downloadRowHintFor(item: OfficialProviderItem): DownloadRowHint? {
    val definition = OfficialProviderCatalog.definitionForId(item.catalog.id)
    return when {
        definition?.systemMediaRuntime == true -> DownloadRowHint.SYSTEM_MEDIA_RUNTIME
        item.catalog.id == "salt-player" -> DownloadRowHint.SALT_PLAYER_UPGRADE
        else -> null
    }
}

internal fun resolveDownloadHeroState(
    uiState: OfficialProviderUiState,
    availableItems: List<OfficialProviderItem>,
    partition: DownloadProviderPartition,
    hasSessionAddedPlugins: Boolean,
    hasPendingRestart: Boolean = false,
): DownloadHeroState {
    if (uiState.isLoading && uiState.items.isEmpty()) {
        return DownloadHeroState(kind = DownloadHeroKind.Loading)
    }
    if (uiState.error != null) {
        return DownloadHeroState(
            kind = DownloadHeroKind.Error,
            errorMessage = uiState.error,
        )
    }
    if (availableItems.isEmpty()) {
        return DownloadHeroState(
            kind = DownloadHeroKind.AllAdded,
            availableCount = 0,
            canReadInstalledApps = partition.canReadInstalledApps,
        )
    }
    if (partition.matched.isNotEmpty()) {
        return DownloadHeroState(
            kind = DownloadHeroKind.Matched,
            availableCount = availableItems.size,
            matchedCount = partition.matched.size,
            canReadInstalledApps = true,
            showAddAllButton = partition.matched.any { it.selectedRelease != null },
        )
    }
    if (partition.canReadInstalledApps && hasSessionAddedPlugins) {
        return DownloadHeroState(
            kind = DownloadHeroKind.DeviceDone,
            availableCount = availableItems.size,
            canReadInstalledApps = true,
            hasPendingRestart = hasPendingRestart,
        )
    }
    if (!partition.canReadInstalledApps) {
        return DownloadHeroState(
            kind = DownloadHeroKind.NoPermission,
            availableCount = availableItems.size,
            canReadInstalledApps = false,
        )
    }
    return DownloadHeroState(
        kind = DownloadHeroKind.Neutral,
        availableCount = availableItems.size,
        canReadInstalledApps = true,
    )
}

internal fun markPluginInstalled(
    state: OfficialProviderUiState,
    pluginId: String,
    manifest: ProviderPackManifest,
): OfficialProviderUiState = state.copy(
    items = state.items.map { current ->
        if (current.catalog.id == pluginId) {
            current.copy(
                installedVersionCode = manifest.versionCode,
                installedVersionName = manifest.versionName,
                displayVersionName = manifest.versionName,
                enabled = true,
                needsRepair = false,
            )
        } else {
            current
        }
    },
    busyPluginIds = state.busyPluginIds - pluginId,
    error = null,
)

/**
 * 汇总待生效插件所需的重启进程与缺失的 LSPosed 作用域。
 * - 不包含系统界面，也不包含自动生效的 systemMediaRuntime 插件；
 * - 有应用列表权限时，只列出各条目目标 App 中已安装的非系统音乐 App；
 * - 无权限时（[installedPackageLabels] 为 null），[PendingRestartSummary.refreshPackages] 兜底取
 *   全部非系统目标包名，[PendingRestartSummary.processTargets] 按 [OfficialProviderCatalog.Definition.displayNameForPackage]
 *   转成显示名并合并同名标签，让用户知道一键刷新会停止哪些 App；
 * - 没有任何进程需要重启时返回 `null`，卡片不显示；
 * - 仅 [PendingRestartEntry.requiresScope] 为 true 的条目会收集作用域校验；
 * - 作用域缺失复用 [OfficialProviderScopeManager.scopeTargets]、[OfficialProviderScopeManager.filterInstalledScopes]
 *   与 [OfficialProviderScopeManager.missingScopes]，读不到 [currentScopes] 或都不缺时返回空列表。
 */
internal fun buildPendingRestartSummary(
    entries: List<PendingRestartEntry>,
    installedPackageLabels: Map<String, String>?,
    currentScopes: Set<String>?,
): PendingRestartSummary? {
    if (entries.isEmpty()) return null
    val targets = mutableListOf<PendingProcessTarget>()
    val seenPackages = linkedSetOf<String>()
    val seenLabels = linkedSetOf<String>()
    val refreshPackageSet = linkedSetOf<String>()
    val desiredScopes = linkedSetOf<String>()
    var pendingCount = 0
    entries.forEach { entry ->
        val definition = OfficialProviderCatalog.definitionForId(entry.pluginId)
        val isSystemMedia = entry.systemMediaRuntime || definition?.systemMediaRuntime == true
        if (isSystemMedia) {
            return@forEach
        }
        val nonSystemTargets = entry.targetPackages.filter(::isNonSystemTargetPackage)
        var entryHasRestartTarget = false
        if (installedPackageLabels != null) {
            nonSystemTargets.forEach { packageName ->
                val label = installedPackageLabels[packageName] ?: return@forEach
                entryHasRestartTarget = true
                if (seenPackages.add(packageName) && seenLabels.add(label)) {
                    targets += PendingProcessTarget(packageName = packageName, label = label)
                }
                refreshPackageSet += packageName
            }
        } else if (nonSystemTargets.isNotEmpty()) {
            entryHasRestartTarget = true
            refreshPackageSet += nonSystemTargets
            mergedPackageTags(
                targetPackages = nonSystemTargets,
                definition = definition,
                installedPackages = null,
            ).forEach { tag ->
                if (seenPackages.add(tag.packageName) && seenLabels.add(tag.label)) {
                    targets += PendingProcessTarget(packageName = tag.packageName, label = tag.label)
                }
            }
        }
        if (entryHasRestartTarget) {
            pendingCount++
            if (entry.requiresScope) {
                desiredScopes += definition?.let(OfficialProviderScopeManager::scopeTargets).orEmpty()
            }
        }
    }
    if (refreshPackageSet.isEmpty()) return null
    val installedDesired = if (installedPackageLabels != null) {
        OfficialProviderScopeManager.filterInstalledScopes(desiredScopes, installedPackageLabels.keys)
    } else {
        emptySet()
    }
    val missingScopes = if (currentScopes != null) {
        OfficialProviderScopeManager.missingScopes(installedDesired, currentScopes)
    } else {
        emptySet()
    }
    val missingScopeLabels = installedDesired
        .filter { it in missingScopes }
        .mapNotNull { pkg -> installedPackageLabels?.get(pkg) }
        .distinct()

    return PendingRestartSummary(
        addedCount = pendingCount,
        processTargets = targets,
        refreshPackages = refreshPackageSet.toList(),
        missingScopeLabels = missingScopeLabels,
    )
}

@JvmName("buildPendingRestartSummaryFromItems")
internal fun buildPendingRestartSummary(
    addedPlugins: List<OfficialProviderItem>,
    installedPackageLabels: Map<String, String>?,
    currentScopes: Set<String>?,
): PendingRestartSummary? = buildPendingRestartSummary(
    entries = addedPlugins.map { item ->
        PendingRestartEntry(
            pluginId = item.catalog.id,
            targetPackages = item.catalog.targetPackages.toList(),
            requiresScope = true,
        )
    },
    installedPackageLabels = installedPackageLabels,
    currentScopes = currentScopes,
)

/** 添加单个插件并在成功后合并进列表（不重拉目录、不置 isLoading）。 */
internal suspend fun installDownloadableProvider(
    item: OfficialProviderItem,
    stateFlow: MutableStateFlow<OfficialProviderUiState>,
    onAdded: (OfficialProviderItem) -> Unit,
    install: suspend (OfficialProviderItem) -> ProviderPackManifest,
): Result<ProviderPackManifest> {
    val pluginId = item.catalog.id
    if (pluginId in stateFlow.value.busyPluginIds) {
        return Result.failure(IllegalStateException("Plugin $pluginId is already installing"))
    }
    stateFlow.update { it.copy(busyPluginIds = it.busyPluginIds + pluginId) }
    OfficialProviderAcquisitionLog.info("开始添加插件: id=$pluginId")
    return runCatching {
        install(item)
    }.onSuccess { manifest ->
        stateFlow.update { current -> markPluginInstalled(current, pluginId, manifest) }
        onAdded(item)
    }.onFailure { error ->
        OfficialProviderAcquisitionLog.error(
            "插件添加失败: id=$pluginId error=${OfficialProviderAcquisitionLog.describe(error)}",
        )
        stateFlow.update { current ->
            current.copy(
                busyPluginIds = current.busyPluginIds - pluginId,
                error = null,
            )
        }
    }
}

/** 按顺序逐个添加「你手机上的 App」组里可下载的插件；单个失败不中断后续，返回失败的插件列表。 */
internal suspend fun installMatchedProvidersBatch(
    targets: List<OfficialProviderItem>,
    stateFlow: MutableStateFlow<OfficialProviderUiState>,
    onBatchStateChange: (Boolean) -> Unit,
    onAdded: (OfficialProviderItem) -> Unit,
    install: suspend (OfficialProviderItem) -> ProviderPackManifest,
): List<OfficialProviderItem> {
    val downloadableTargets = targets.filter { it.selectedRelease != null && !it.installed }
    if (downloadableTargets.isEmpty()) return emptyList()
    onBatchStateChange(true)
    val failed = mutableListOf<OfficialProviderItem>()
    try {
        downloadableTargets.forEach { item ->
            val result = installDownloadableProvider(
                item = item,
                stateFlow = stateFlow,
                onAdded = onAdded,
                install = install,
            )
            if (result.isFailure) {
                failed += item
            }
        }
    } finally {
        onBatchStateChange(false)
    }
    return failed
}
