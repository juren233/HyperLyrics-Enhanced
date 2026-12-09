package com.juren233.hyperlyricsenhanced.ui.page.hooksettings

import android.content.Context
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.PluralsRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.InstalledAppsPermission
import com.juren233.hyperlyricsenhanced.common.PrefsBridge
import com.juren233.hyperlyricsenhanced.common.ProjectLinks
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderAcquisitionLog
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderHealthStore
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderInstallSync
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderInstaller
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderItem
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderRepository
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderUiState
import com.juren233.hyperlyricsenhanced.provider.ProviderPackManifest
import com.juren233.hyperlyricsenhanced.root.utils.ShellUtils
import com.juren233.hyperlyricsenhanced.ui.component.SectionEnter
import com.juren233.hyperlyricsenhanced.ui.component.SectionExit
import com.juren233.hyperlyricsenhanced.ui.component.TopBarSegmentedTabs
import com.juren233.hyperlyricsenhanced.ui.component.TopBarTabsContentSpacing
import com.juren233.hyperlyricsenhanced.ui.component.stateChangeTween
import com.juren233.hyperlyricsenhanced.ui.navigation.LocalNavigator
import com.juren233.hyperlyricsenhanced.ui.navigation.Route
import com.juren233.hyperlyricsenhanced.ui.page.main.restartAppProcesses
import com.juren233.hyperlyricsenhanced.ui.search.SettingsLocateEffect
import com.juren233.hyperlyricsenhanced.ui.search.SettingsTab
import com.juren233.hyperlyricsenhanced.ui.search.SettingsTabLocateEffect
import com.juren233.hyperlyricsenhanced.ui.utils.BlurredBar
import com.juren233.hyperlyricsenhanced.ui.utils.LocalPageBlurBackdrop
import com.juren233.hyperlyricsenhanced.ui.utils.pageScrollModifiers
import com.juren233.hyperlyricsenhanced.ui.utils.rememberBlurBackdrop
import com.juren233.hyperlyricsenhanced.utils.LyricProviderManager
import com.juren233.hyperlyricsenhanced.utils.ProviderUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SnackbarDuration
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun LyricProviderPage() {
    LyricProviderScreen()
}

@Composable
internal fun LyricProviderScreen(
    loadLocalState: suspend (
        Context,
        MutableStateFlow<ProviderUiState>,
        MutableStateFlow<OfficialProviderUiState>,
    ) -> Unit = { context, providerUiStateFlow, officialUiStateFlow ->
        loadLocalProviderState(context, providerUiStateFlow, officialUiStateFlow)
    },
    syncInstalled: suspend (
        Context,
        MutableStateFlow<OfficialProviderUiState>,
        (List<OfficialProviderItem>, List<OfficialProviderItem>) -> List<OfficialProviderItem>,
    ) -> Unit = ::syncInstalledProviders,
    resolvePermission: (Context) -> String? = InstalledAppsPermission::resolve,
    isPermissionGranted: (Context, String?) -> Boolean = InstalledAppsPermission::isGranted,
    loadInstalledMusicApps: suspend (Context) -> Map<String, String> = ::loadInstalledMusicAppLabels,
    readCurrentScopes: suspend () -> Set<String>? = ::readCurrentXposedScopes,
    downloadAndInstall: suspend (Context, OfficialProviderItem) -> ProviderPackManifest =
        OfficialProviderRepository::downloadAndInstall,
    repairProvider: suspend (Context, OfficialProviderItem) -> ProviderPackManifest =
        OfficialProviderRepository::repair,
    killTargetProcesses: suspend (Collection<String>) -> Boolean = ShellUtils::killAppProcesses,
    clearPluginHealthMarkers: suspend (String, Collection<String>) -> Unit =
        OfficialProviderHealthStore::clearLoadMarkers,
    clearRemovedPluginState: suspend (String, Collection<String>) -> Unit =
        OfficialProviderHealthStore::clearAllPluginState,
) {
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    val backdrop = rememberBlurBackdrop()
    val blurActive = backdrop != null
    val barColor = if (blurActive) Color.Transparent else MiuixTheme.colorScheme.surface
    val topAppBarScrollBehavior = MiuixScrollBehavior()
    val coroutineScope = rememberCoroutineScope()
    val providerUiStateFlow = remember { MutableStateFlow(ProviderUiState()) }
    val providerUiState = providerUiStateFlow.collectAsState()
    val officialUiStateFlow = remember {
        MutableStateFlow(
            OfficialProviderUiState(
                items = OfficialProviderRepository.peekInstalledItems(context),
            ),
        )
    }
    val officialUiState = officialUiStateFlow.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val pendingStoreState by OfficialProviderPendingRestartStore.state.collectAsState()
    val hasPendingEntries = pendingStoreState.entries.isNotEmpty()
    val installedAppsPermission = remember(context) { resolvePermission(context) }
    var hasInstalledAppsPermission by remember(context, installedAppsPermission) {
        mutableStateOf(isPermissionGranted(context, installedAppsPermission))
    }
    var installedAppsRefreshEpoch by remember { mutableIntStateOf(0) }
    var installedPackageLabels by remember { mutableStateOf<Map<String, String>?>(null) }
    var currentScopes by remember { mutableStateOf<Set<String>?>(null) }
    var pendingCardHeight by remember { mutableStateOf(0.dp) }
    val applyNowSuccessMessage = stringResource(R.string.provider_apply_now_success)
    val applyNowFailedMessage = stringResource(R.string.provider_apply_now_failed)
    val unknownText = stringResource(R.string.unknown)
    val updateFailedFormat = stringResource(R.string.provider_update_failed)
    val repairFailedFormat = stringResource(R.string.provider_repair_failed)
    val removeFailedFormat = stringResource(R.string.provider_remove_failed)
    val legacyProviderReleaseHome = stringResource(R.string.legacy_provider_release_home)
    val providerErrorTexts = rememberProviderErrorTexts()
    val autoUpdate = rememberProviderAutoUpdateChoice()
    val pagerState = rememberPagerState { LyriconTab.entries.size }
    SettingsTabLocateEffect(pagerState)
    val pluginsListState = rememberLazyListState()
    val legacyListState = rememberLazyListState()

    LaunchedEffect(Unit) {
        loadLocalState(context, providerUiStateFlow, officialUiStateFlow)
    }
    // 添加插件页、后台自动更新改了安装状态：返回本页（或平行窗口另一栏）时列表已是新的。
    // 首进由 loadLocalProviderState 读取，只在 revision 真正变化后同步，避免并发重复读盘。
    ProviderRevisionSyncEffect(OfficialProviderInstaller.revision.value) {
        syncInstalled(context, officialUiStateFlow, OfficialProviderInstallSync::installedList)
    }
    LaunchedEffect(hasPendingEntries, hasInstalledAppsPermission, installedAppsRefreshEpoch) {
        installedPackageLabels = if (hasPendingEntries && hasInstalledAppsPermission) {
            loadInstalledMusicApps(context)
        } else {
            null
        }
    }
    LaunchedEffect(pendingStoreState.entries) {
        if (pendingStoreState.entries.isNotEmpty()) {
            currentScopes = readCurrentScopes()
        }
    }
    var hasResumedOnce by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        if (!hasResumedOnce) {
            hasResumedOnce = true
        } else {
            val wasGranted = hasInstalledAppsPermission
            val granted = isPermissionGranted(context, installedAppsPermission)
            hasInstalledAppsPermission = granted
            if (OfficialProviderPendingRestartStore.state.value.entries.isNotEmpty()) {
                // 权限刚从未授予变为已授予时交给 LaunchedEffect 读一次；原本已授予时递增计数重读已装 App。
                if (wasGranted && granted) {
                    installedAppsRefreshEpoch++
                }
                coroutineScope.launch {
                    currentScopes = readCurrentScopes()
                }
            }
        }
        onPauseOrDispose { }
    }

    val activeInstalledLabels = if (hasInstalledAppsPermission) installedPackageLabels else null
    val latestInstalledKeys by rememberUpdatedState(activeInstalledLabels?.keys)
    val pendingUi = rememberPendingRestartUi(
        pendingStoreState = pendingStoreState,
        installedLabels = activeInstalledLabels,
        currentScopes = currentScopes,
        snackbarHostState = snackbarHostState,
        killTargetProcesses = killTargetProcesses,
    )

    val othersCategoryName = stringResource(id = R.string.category_others)
    val groupedModules = remember(providerUiState.value.modules) {
        LyricProviderManager.categorizeModules(providerUiState.value.modules, othersCategoryName)
    }
    val expandedStates = remember { mutableStateMapOf<String, Boolean>() }

    val setOfficialProviderEnabled: (OfficialProviderItem, Boolean) -> Unit = { item, enabled ->
        OfficialProviderRepository.setEnabled(item.catalog.id, enabled)
        officialUiStateFlow.update { state ->
            state.copy(
                items = state.items.map {
                    if (it.catalog.id == item.catalog.id) it.copy(enabled = enabled) else it
                },
            )
        }
        if (enabled) {
            OfficialProviderPendingRestartStore.record(item, requiresScope = true)
        } else {
            OfficialProviderPendingRestartStore.remove(item.catalog.id)
        }
    }

    val updateOfficialProvider: (OfficialProviderItem) -> Unit = { item ->
        if (item.updateAvailable && item.catalog.id !in officialUiStateFlow.value.busyPluginIds) {
            officialUiStateFlow.update {
                it.copy(busyPluginIds = it.busyPluginIds + item.catalog.id)
            }
            coroutineScope.launch {
                OfficialProviderAcquisitionLog.info("开始更新插件: id=${item.catalog.id}")
                runCatching {
                    downloadAndInstall(context, item)
                }.onSuccess { manifest ->
                    officialUiStateFlow.update { state ->
                        state.copy(
                            items = state.items.map { current ->
                                if (current.catalog.id == item.catalog.id) {
                                    current.copy(
                                        installedVersionCode = manifest.versionCode,
                                        installedVersionName = manifest.versionName,
                                        displayVersionName = manifest.versionName,
                                        enabled = true,
                                    )
                                } else {
                                    current
                                }
                            },
                            busyPluginIds = state.busyPluginIds - item.catalog.id,
                        )
                    }
                    OfficialProviderPendingRestartStore.record(item, requiresScope = true)
                }.onFailure { error ->
                    OfficialProviderAcquisitionLog.error(
                        "插件更新失败: id=${item.catalog.id} " +
                            "error=${OfficialProviderAcquisitionLog.describe(error)}",
                    )
                    officialUiStateFlow.update {
                        it.copy(busyPluginIds = it.busyPluginIds - item.catalog.id)
                    }
                    snackbarHostState.showSnackbar(
                        message = updateFailedFormat.replace(
                            "%1\$s",
                            localizeProviderError(error.message, providerErrorTexts, unknownText),
                        ),
                        duration = SnackbarDuration.Custom(3500L),
                    )
                }
            }
        }
    }

    val repairOfficialProvider: (OfficialProviderItem) -> Unit = { item ->
        if (item.catalog.id !in officialUiStateFlow.value.busyPluginIds) {
            officialUiStateFlow.update {
                it.copy(busyPluginIds = it.busyPluginIds + item.catalog.id)
            }
            coroutineScope.launch {
                OfficialProviderAcquisitionLog.info("开始修复插件: id=${item.catalog.id}")
                runCatching {
                    repairProvider(context, item)
                }.onSuccess { manifest ->
                    officialUiStateFlow.update { state ->
                        state.copy(
                            items = state.items.map { current ->
                                if (current.catalog.id == item.catalog.id) {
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
                            busyPluginIds = state.busyPluginIds - item.catalog.id,
                        )
                    }
                    OfficialProviderPendingRestartStore.record(item, requiresScope = true)
                }.onFailure { error ->
                    OfficialProviderAcquisitionLog.error(
                        "插件修复失败: id=${item.catalog.id} " +
                            "error=${OfficialProviderAcquisitionLog.describe(error)}",
                    )
                    officialUiStateFlow.update {
                        it.copy(busyPluginIds = it.busyPluginIds - item.catalog.id)
                    }
                    snackbarHostState.showSnackbar(
                        message = repairFailedFormat.replace(
                            "%1\$s",
                            localizeProviderError(error.message, providerErrorTexts, unknownText),
                        ),
                        duration = SnackbarDuration.Custom(3500L),
                    )
                }
            }
        }
    }

    // 目标进程只在启动时加载插件；更新后目标应用仍在运行旧版本，这里提供
    // 强行停止目标应用让下次打开直接生效的入口（需要 root）。
    val applyNowOfficialProvider: (OfficialProviderItem) -> Unit = { item ->
        val targets = item.catalog.targetPackages.toList()
        coroutineScope.launch {
            val stopped = restartAppProcesses(
                context = context,
                packages = targets,
                installedMusicPackages = { latestInstalledKeys },
                killProcesses = killTargetProcesses,
            )
            if (stopped) {
                // 没有进程再运行旧版本：记下已对当前版本执行过，并立即撤掉「重启后生效」提示。
                val installedVersionCode = PrefsBridge.getInt(
                    OfficialProviderCatalog.installedVersionKey(item.catalog.id),
                    0,
                )
                PrefsBridge.putInt(
                    OfficialProviderCatalog.appliedVersionKey(item.catalog.id),
                    installedVersionCode,
                )
                officialUiStateFlow.update { state ->
                    state.copy(
                        items = state.items.map {
                            if (it.catalog.id == item.catalog.id) {
                                it.copy(
                                    restartPending = false,
                                    loadedVersionCode = it.installedVersionCode,
                                    displayVersionName = it.installedVersionName,
                                )
                            } else {
                                it
                            }
                        },
                    )
                }
                // 强停发生在目标进程「健康宽限期」内时会被算作一次崩溃计数，
                // 趁手上有 root 把标记清掉，避免两次强停被误判成连续崩溃回退。
                clearPluginHealthMarkers(item.catalog.id, targets)
            }
            OfficialProviderAcquisitionLog.info(
                "插件立即生效${if (stopped) "完成" else "失败"}: id=${item.catalog.id} " +
                    "targets=${targets.joinToString()}",
            )
            snackbarHostState.showSnackbar(
                message = if (stopped) applyNowSuccessMessage else applyNowFailedMessage,
                duration = SnackbarDuration.Custom(2500L),
            )
        }
    }

    val removeOfficialProvider: (OfficialProviderItem) -> Unit = { item ->
        runCatching {
            OfficialProviderInstaller.delete(context, item.catalog.id)
            officialUiStateFlow.update { state ->
                state.copy(items = state.items.filterNot { it.catalog.id == item.catalog.id })
            }
        }.onSuccess {
            OfficialProviderPendingRestartStore.remove(item.catalog.id)
            // 有 root 时顺带清掉目标 App filesDir 里该插件的全部状态
            // （崩溃标记/坏版本/已加载版本），避免删除后重装继承旧的坏版本记录。
            coroutineScope.launch {
                clearRemovedPluginState(item.catalog.id, item.catalog.targetPackages)
            }
        }.onFailure { error ->
            OfficialProviderAcquisitionLog.error(
                "插件移除失败: id=${item.catalog.id} " +
                    "error=${OfficialProviderAcquisitionLog.describe(error)}",
            )
            coroutineScope.launch {
                snackbarHostState.showSnackbar(
                    message = removeFailedFormat.replace(
                        "%1\$s",
                        localizeProviderError(error.message, providerErrorTexts, unknownText),
                    ),
                    duration = SnackbarDuration.Custom(3500L),
                )
            }
        }
    }

    Scaffold(
        snackbarHost = {
            PendingRestartSnackbarHost(
                snackbarHostState = snackbarHostState,
                showPendingCard = pendingUi.showCard,
                pendingCardHeight = pendingCardHeight,
            )
        },
        topBar = {
            BlurredBar(backdrop, blurActive) {
                TopAppBar(
                    color = barColor,
                    title = stringResource(id = R.string.title_lyric_provider),
                    scrollBehavior = topAppBarScrollBehavior,
                    navigationIcon = {
                        IconButton(onClick = { navigator.pop() }) {
                            Icon(
                                imageVector = MiuixIcons.Back,
                                contentDescription = stringResource(id = R.string.back),
                            )
                        }
                    },
                    bottomContent = {
                        TopBarSegmentedTabs(
                            labels = LyriconTab.entries.map { stringResource(it.label) },
                            pagerState = pagerState,
                        )
                    },
                )
            }
        },
    ) { innerPadding ->
        val top = innerPadding.calculateTopPadding()
        val bottom = innerPadding.calculateBottomPadding() +
            if (pendingUi.showCard) pendingCardHeight else 0.dp
        val refreshContentPadding = remember(top) { PaddingValues(top = top) }
        val listContentPadding = remember(top, bottom) {
            PaddingValues(
                top = top + TopBarTabsContentSpacing,
                start = 0.dp,
                end = 0.dp,
                bottom = bottom,
            )
        }
        CompositionLocalProvider(LocalPageBlurBackdrop provides backdrop) {
            Box(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier),
                ) {
                    HorizontalPager(
                        state = pagerState,
                        verticalAlignment = Alignment.Top,
                        beyondViewportPageCount = 1,
                        modifier = Modifier.fillMaxSize(),
                    ) { page ->
                        val tab = LyriconTab.entries[page]
                        val listState = when (tab) {
                            LyriconTab.Plugins -> pluginsListState
                            LyriconTab.Legacy -> legacyListState
                        }
                        val listTag = when (tab) {
                            LyriconTab.Plugins -> LYRICON_PLUGINS_LIST_TEST_TAG
                            LyriconTab.Legacy -> LYRICON_LEGACY_LIST_TEST_TAG
                        }
                        SettingsTab(page) {
                            SettingsLocateEffect(listState)
                            LyriconTabRefreshList(
                                listState = listState,
                                listTestTag = listTag,
                                topAppBarScrollBehavior = topAppBarScrollBehavior,
                                refreshContentPadding = refreshContentPadding,
                                listContentPadding = listContentPadding,
                                onRefresh = {
                                    loadLocalState(context, providerUiStateFlow, officialUiStateFlow)
                                },
                            ) {
                                when (tab) {
                                    LyriconTab.Plugins -> lyriconPluginsSections(
                                        official = officialUiState.value,
                                        autoUpdate = autoUpdate,
                                        onOpenDownloads = { navigator.navigate(Route.LyricProviderDownloads) },
                                        pluginContent = {
                                            OfficialProviderTabContent(
                                                officialUiState = officialUiState.value,
                                                expandedStates = expandedStates,
                                                onOfficialEnabledChange = setOfficialProviderEnabled,
                                                onUpdateOfficial = updateOfficialProvider,
                                                onRepairOfficial = repairOfficialProvider,
                                                onRemoveOfficial = removeOfficialProvider,
                                                onApplyNowOfficial = applyNowOfficialProvider,
                                            )
                                        },
                                    )
                                    LyriconTab.Legacy -> item(key = "lyricon_legacy_content") {
                                        LegacyProviderTabContent(
                                            uiState = providerUiState.value,
                                            groupedModules = groupedModules,
                                            expandedStates = expandedStates,
                                            legacyProviderReleaseHome = legacyProviderReleaseHome,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                PendingRestartFloatingCardHost(
                    visible = pendingUi.showCard,
                    summary = pendingUi.summary,
                    isRefreshing = pendingUi.isRefreshing,
                    titleRes = R.plurals.lyricon_pending_restart_title,
                    onOneTapRefresh = pendingUi.refresh,
                    onMeasuredHeight = { height -> pendingCardHeight = height },
                )
            }
        }
    }
}

@Composable
private fun LyriconTabRefreshList(
    listState: LazyListState,
    listTestTag: String,
    topAppBarScrollBehavior: ScrollBehavior,
    refreshContentPadding: PaddingValues,
    listContentPadding: PaddingValues,
    onRefresh: suspend () -> Unit,
    content: LazyListScope.() -> Unit,
) {
    val coroutineScope = rememberCoroutineScope()
    val pullToRefreshState = rememberPullToRefreshState()
    var isManualRefreshing by remember { mutableStateOf(false) }
    PullToRefresh(
        isRefreshing = isManualRefreshing,
        onRefresh = {
            if (!isManualRefreshing) {
                coroutineScope.launch {
                    isManualRefreshing = true
                    try {
                        onRefresh()
                    } finally {
                        isManualRefreshing = false
                    }
                }
            }
        },
        pullToRefreshState = pullToRefreshState,
        topAppBarScrollBehavior = topAppBarScrollBehavior,
        contentPadding = refreshContentPadding,
        refreshTexts = listOf(
            stringResource(id = R.string.refresh_pull_down),
            stringResource(id = R.string.refresh_release),
            stringResource(id = R.string.refreshing),
            stringResource(id = R.string.refresh_success),
        ),
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(listTestTag)
                // PullToRefresh 已挂载 topAppBarScrollBehavior 的 nestedScrollConnection，这里保持 false 避免重复挂载与 contentOffset 翻倍。
                .pageScrollModifiers(
                    enableScrollEndHaptic = true,
                    showTopAppBar = false,
                    topAppBarScrollBehavior = topAppBarScrollBehavior,
                ),
            contentPadding = listContentPadding,
            content = content,
        )
    }
}

private enum class DownloadBodyState {
    Loading,
    Error,
    Content,
}

@Composable
fun OfficialProviderDownloadPage() {
    OfficialProviderDownloadScreen()
}

@Composable
internal fun OfficialProviderDownloadScreen(
    loadItems: suspend (Context) -> List<OfficialProviderItem> = { context ->
        OfficialProviderRepository.loadItems(context)
    },
    installProvider: suspend (Context, OfficialProviderItem) -> ProviderPackManifest = { context, item ->
        OfficialProviderRepository.downloadAndInstall(context, item)
    },
    syncInstalled: suspend (
        Context,
        MutableStateFlow<OfficialProviderUiState>,
        (List<OfficialProviderItem>, List<OfficialProviderItem>) -> List<OfficialProviderItem>,
    ) -> Unit = ::syncInstalledProviders,
    resolvePermission: (Context) -> String? = InstalledAppsPermission::resolve,
    isPermissionGranted: (Context, String?) -> Boolean = InstalledAppsPermission::isGranted,
    loadInstalledMusicApps: suspend (Context) -> Map<String, String> = ::loadInstalledMusicAppLabels,
    readCurrentScopes: suspend () -> Set<String>? = ::readCurrentXposedScopes,
    loadAppIcon: suspend (Context, String) -> Bitmap? = { context, packageName ->
        InstalledAppRepository.loadIcon(context.applicationContext, packageName)
    },
    openUrl: (Context, String) -> Unit = ::openExternalUrl,
    killTargetProcesses: suspend (Collection<String>) -> Boolean = ShellUtils::killAppProcesses,
) {
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    val backdrop = rememberBlurBackdrop()
    val blurActive = backdrop != null
    val barColor = if (blurActive) Color.Transparent else MiuixTheme.colorScheme.surface
    val topAppBarScrollBehavior = MiuixScrollBehavior()
    val coroutineScope = rememberCoroutineScope()
    val stateFlow = remember { MutableStateFlow(OfficialProviderUiState(isLoading = true)) }
    val state = stateFlow.collectAsState()
    val pullToRefreshState = rememberPullToRefreshState()
    var isManualRefreshing by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val pendingStoreState by OfficialProviderPendingRestartStore.state.collectAsState()
    val unknownText = stringResource(R.string.unknown)
    val addFailedFormat = stringResource(R.string.provider_add_failed)
    val batchFailedFormat = stringResource(R.string.provider_download_batch_failed)
    val nameSeparator = stringResource(R.string.lyricon_name_separator)
    val providerErrorTexts = rememberProviderErrorTexts()

    val installedAppsPermission = remember(context) { resolvePermission(context) }
    var hasInstalledAppsPermission by remember(context, installedAppsPermission) {
        mutableStateOf(isPermissionGranted(context, installedAppsPermission))
    }
    var installedAppsRefreshEpoch by remember { mutableIntStateOf(0) }
    var skipNextResumeAppRefresh by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val nowGranted = granted || isPermissionGranted(context, installedAppsPermission)
        if (!hasInstalledAppsPermission && nowGranted) {
            skipNextResumeAppRefresh = true
        }
        hasInstalledAppsPermission = nowGranted
    }
    var installedPackageLabels by remember { mutableStateOf<Map<String, String>?>(null) }
    var everFinishedInitialLoad by remember { mutableStateOf(false) }
    var isBatchAdding by remember { mutableStateOf(false) }
    var sessionAddedPlugins by remember { mutableStateOf<List<OfficialProviderItem>>(emptyList()) }
    var currentScopes by remember { mutableStateOf<Set<String>?>(null) }
    var sessionDisplayedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pendingCardHeight by remember { mutableStateOf(0.dp) }

    LaunchedEffect(Unit) {
        refreshDownloadProviders(context, stateFlow, loadItems)
    }
    // 平行窗口另一栏的插件页移除了插件：只在 revision 真正变化后同步，避免进页并发多读一次。
    ProviderRevisionSyncEffect(OfficialProviderInstaller.revision.value) {
        syncInstalled(context, stateFlow, OfficialProviderInstallSync::catalogList)
    }
    LaunchedEffect(hasInstalledAppsPermission, installedAppsRefreshEpoch) {
        installedPackageLabels = if (hasInstalledAppsPermission) {
            loadInstalledMusicApps(context)
        } else {
            null
        }
    }
    LaunchedEffect(state.value.isLoading, state.value.error, hasInstalledAppsPermission, installedPackageLabels) {
        if (!state.value.isLoading && (state.value.error != null || !hasInstalledAppsPermission || installedPackageLabels != null)) {
            everFinishedInitialLoad = true
        }
    }
    LaunchedEffect(pendingStoreState.entries) {
        if (pendingStoreState.entries.isNotEmpty()) {
            currentScopes = readCurrentScopes()
        }
    }
    LaunchedEffect(state.value.items) {
        if (sessionAddedPlugins.isNotEmpty()) {
            val installedById = state.value.items.filter { it.installed }.associateBy { it.catalog.id }
            val synced = sessionAddedPlugins.filter { it.catalog.id in installedById }
            if (synced.size != sessionAddedPlugins.size) {
                sessionAddedPlugins = synced
            }
        }
    }
    var hasResumedOnce by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        if (!hasResumedOnce) {
            hasResumedOnce = true
        } else {
            val wasGranted = hasInstalledAppsPermission
            val granted = isPermissionGranted(context, installedAppsPermission)
            val skipRefresh = skipNextResumeAppRefresh
            skipNextResumeAppRefresh = false
            hasInstalledAppsPermission = granted
            // 权限刚从未授予变为已授予时交给 LaunchedEffect 读一次；权限原本就有且未变时递增计数以重读一次新装的 App。
            if (wasGranted && granted && !skipRefresh) {
                installedAppsRefreshEpoch++
            }
            if (OfficialProviderPendingRestartStore.state.value.entries.isNotEmpty()) {
                coroutineScope.launch {
                    currentScopes = readCurrentScopes()
                }
            }
        }
        onPauseOrDispose { }
    }

    val effectiveUiState = if (!everFinishedInitialLoad && state.value.error == null) {
        state.value.copy(isLoading = true)
    } else {
        state.value
    }
    val availableItems = remember(effectiveUiState.items) {
        availableDownloadProviders(effectiveUiState.items)
    }
    LaunchedEffect(availableItems) {
        if (availableItems.isNotEmpty()) {
            sessionDisplayedIds = sessionDisplayedIds + availableItems.map { it.catalog.id }
        }
    }
    val activeInstalledLabels = if (hasInstalledAppsPermission) installedPackageLabels else null
    val partition = remember(availableItems, activeInstalledLabels) {
        partitionDownloadProviders(availableItems, activeInstalledLabels?.keys)
    }
    val pendingUi = rememberPendingRestartUi(
        pendingStoreState = pendingStoreState,
        installedLabels = activeInstalledLabels,
        currentScopes = currentScopes,
        snackbarHostState = snackbarHostState,
        killTargetProcesses = killTargetProcesses,
    )
    val hasPendingRestart = pendingUi.summary != null
    val heroState = remember(
        effectiveUiState,
        availableItems,
        partition,
        sessionAddedPlugins,
        hasPendingRestart,
    ) {
        resolveDownloadHeroState(
            uiState = effectiveUiState,
            availableItems = availableItems,
            partition = partition,
            hasSessionAddedPlugins = sessionAddedPlugins.isNotEmpty(),
            hasPendingRestart = hasPendingRestart,
        )
    }

    val recordAddedPlugin: (OfficialProviderItem) -> Unit = { added ->
        sessionAddedPlugins = sessionAddedPlugins.filterNot { it.catalog.id == added.catalog.id } + added
        OfficialProviderPendingRestartStore.record(added, requiresScope = true)
    }

    val installSingle: (OfficialProviderItem) -> Unit = { item ->
        if (!isBatchAdding && item.catalog.id !in stateFlow.value.busyPluginIds) {
            coroutineScope.launch {
                val result = installDownloadableProvider(
                    item = item,
                    stateFlow = stateFlow,
                    onAdded = recordAddedPlugin,
                    install = { target -> installProvider(context, target) },
                )
                result.onFailure { error ->
                    snackbarHostState.showSnackbar(
                        message = addFailedFormat.replace(
                            "%1\$s",
                            localizeProviderError(error.message, providerErrorTexts, unknownText),
                        ),
                        duration = SnackbarDuration.Custom(3500L),
                    )
                }
            }
        }
    }

    val installAllMatched: () -> Unit = {
        if (!isBatchAdding && stateFlow.value.busyPluginIds.isEmpty()) {
            val targets = partition.matched.toList()
            coroutineScope.launch {
                val failed = installMatchedProvidersBatch(
                    targets = targets,
                    stateFlow = stateFlow,
                    onBatchStateChange = { isBatchAdding = it },
                    onAdded = recordAddedPlugin,
                    install = { target -> installProvider(context, target) },
                )
                if (failed.isNotEmpty()) {
                    val failedNames = failed.joinToString(nameSeparator) { it.catalog.displayName }
                    snackbarHostState.showSnackbar(
                        message = batchFailedFormat.replace("%1\$s", failedNames),
                        duration = SnackbarDuration.Custom(3500L),
                    )
                }
            }
        }
    }

    Scaffold(
        snackbarHost = {
            PendingRestartSnackbarHost(
                snackbarHostState = snackbarHostState,
                showPendingCard = pendingUi.showCard,
                pendingCardHeight = pendingCardHeight,
            )
        },
        topBar = {
            BlurredBar(backdrop, blurActive) {
                TopAppBar(
                    color = barColor,
                    title = stringResource(R.string.title_provider_downloads),
                    scrollBehavior = topAppBarScrollBehavior,
                    navigationIcon = {
                        IconButton(onClick = { navigator.pop() }) {
                            Icon(
                                imageVector = MiuixIcons.Back,
                                contentDescription = stringResource(id = R.string.back),
                            )
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        CompositionLocalProvider(LocalPageBlurBackdrop provides backdrop) {
            Box(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier),
                ) {
                    PullToRefresh(
                        isRefreshing = isManualRefreshing,
                        onRefresh = {
                            coroutineScope.launch {
                                isManualRefreshing = true
                                try {
                                    refreshDownloadProviders(context, stateFlow, loadItems)
                                } finally {
                                    isManualRefreshing = false
                                }
                            }
                        },
                        pullToRefreshState = pullToRefreshState,
                        topAppBarScrollBehavior = topAppBarScrollBehavior,
                        contentPadding = PaddingValues(top = innerPadding.calculateTopPadding()),
                        refreshTexts = listOf(
                            stringResource(id = R.string.refresh_pull_down),
                            stringResource(id = R.string.refresh_release),
                            stringResource(id = R.string.refreshing),
                            stringResource(id = R.string.refresh_success),
                        ),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        val lazyListState = rememberLazyListState()
                        val displayPartition = remember(
                            effectiveUiState.items,
                            sessionDisplayedIds,
                            activeInstalledLabels,
                        ) {
                            val displayed = effectiveUiState.items.filter { item ->
                                OfficialProviderCatalog.shouldShowInDownloadList(item.catalog.id) &&
                                    (!item.installed || item.catalog.id in sessionDisplayedIds)
                            }
                            partitionDownloadProviders(displayed, activeInstalledLabels?.keys)
                        }
                        val otherGroupTitle = stringResource(
                            when {
                                !partition.canReadInstalledApps -> R.string.provider_download_group_all
                                partition.matched.isNotEmpty() || sessionAddedPlugins.isNotEmpty() ->
                                    R.string.provider_download_group_other
                                else -> R.string.provider_download_group_all
                            },
                        )
                        val bottomSpacer = innerPadding.calculateBottomPadding() +
                            if (pendingUi.showCard) pendingCardHeight else 16.dp
                        LazyColumn(
                            state = lazyListState,
                            modifier = Modifier.pageScrollModifiers(
                                enableScrollEndHaptic = true,
                                showTopAppBar = false,
                                topAppBarScrollBehavior = topAppBarScrollBehavior,
                            ),
                            contentPadding = PaddingValues(
                                top = innerPadding.calculateTopPadding(),
                                bottom = bottomSpacer,
                            ),
                        ) {
                            item(key = "download_hero") {
                                DownloadHeroCard(
                                    heroState = heroState,
                                    providerErrorTexts = providerErrorTexts,
                                    unknownText = unknownText,
                                    isBatchAdding = isBatchAdding,
                                    hasBusyPlugin = effectiveUiState.busyPluginIds.isNotEmpty(),
                                    onRetry = {
                                        coroutineScope.launch {
                                            refreshDownloadProviders(context, stateFlow, loadItems)
                                        }
                                    },
                                    onRequestAppListPermission = {
                                        installedAppsPermission?.let(permissionLauncher::launch)
                                    },
                                    onAddAllMatched = installAllMatched,
                                )
                            }
                            item(key = "download_body") {
                                val bodyState = when (heroState.kind) {
                                    DownloadHeroKind.Loading -> DownloadBodyState.Loading
                                    DownloadHeroKind.Error -> DownloadBodyState.Error
                                    else -> DownloadBodyState.Content
                                }
                                Crossfade(
                                    targetState = bodyState,
                                    animationSpec = stateChangeTween(),
                                    label = "downloadBodyCrossfade",
                                ) { target ->
                                    when (target) {
                                        DownloadBodyState.Loading -> DownloadLoadingPlaceholderSection()
                                        DownloadBodyState.Error -> Spacer(modifier = Modifier.fillMaxWidth())
                                        DownloadBodyState.Content -> Column {
                                            DownloadProviderGroupSection(
                                                title = stringResource(R.string.provider_download_group_device_apps),
                                                items = displayPartition.matched,
                                                visible = partition.matched.isNotEmpty(),
                                                isMatchedGroup = true,
                                                installedPackages = activeInstalledLabels?.keys,
                                                busyPluginIds = effectiveUiState.busyPluginIds,
                                                isBatchAdding = isBatchAdding,
                                                loadAppIcon = loadAppIcon,
                                                onAddClick = installSingle,
                                            )
                                            DownloadProviderGroupSection(
                                                title = otherGroupTitle,
                                                items = displayPartition.others,
                                                visible = partition.others.isNotEmpty(),
                                                isMatchedGroup = false,
                                                installedPackages = activeInstalledLabels?.keys,
                                                busyPluginIds = effectiveUiState.busyPluginIds,
                                                isBatchAdding = isBatchAdding,
                                                loadAppIcon = loadAppIcon,
                                                onAddClick = installSingle,
                                            )
                                            AnimatedVisibility(
                                                visible = heroState.kind != DownloadHeroKind.AllAdded,
                                                enter = SectionEnter,
                                                exit = SectionExit,
                                            ) {
                                                MissingPluginFallbackCard(
                                                    onEnableFallback = {
                                                        navigator.navigate(
                                                            Route.MediaSessionOnlineFallbackPlayers(showGuide = true),
                                                        )
                                                    },
                                                )
                                            }
                                            AnimatedVisibility(
                                                visible = heroState.kind == DownloadHeroKind.AllAdded,
                                                enter = SectionEnter,
                                                exit = SectionExit,
                                            ) {
                                                AllAddedFeedbackCard(
                                                    onOpenOnlineSources = {
                                                        navigator.navigate(Route.OnlineTranslationSources)
                                                    },
                                                    onOpenGithub = { openUrl(context, ProjectLinks.NEW_ISSUE) },
                                                    onOpenCoolapk = { openUrl(context, ProjectLinks.COOLAPK_PROFILE) },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                PendingRestartFloatingCardHost(
                    visible = pendingUi.showCard,
                    summary = pendingUi.summary,
                    isRefreshing = pendingUi.isRefreshing,
                    titleRes = R.plurals.provider_download_pending_title,
                    onOneTapRefresh = pendingUi.refresh,
                    onMeasuredHeight = { height -> pendingCardHeight = height },
                )
            }
        }
    }
}

private data class PendingRestartUiState(
    val summary: PendingRestartSummary?,
    val showCard: Boolean,
    val isRefreshing: Boolean,
    val refresh: (PendingRestartSummary) -> Unit,
)

@Composable
private fun rememberPendingRestartUi(
    pendingStoreState: PendingRestartStoreState,
    installedLabels: Map<String, String>?,
    currentScopes: Set<String>?,
    snackbarHostState: SnackbarHostState,
    killTargetProcesses: suspend (Collection<String>) -> Boolean,
): PendingRestartUiState {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val noRootMessage = stringResource(R.string.toast_one_tap_refresh_no_root)
    val summary = remember(pendingStoreState.entries, installedLabels, currentScopes) {
        buildPendingRestartSummary(
            entries = pendingStoreState.entries,
            installedPackageLabels = installedLabels,
            currentScopes = currentScopes,
        )
    }
    var isRefreshing by remember { mutableStateOf(false) }
    val latestInstalledKeys by rememberUpdatedState(installedLabels?.keys)
    val latestKillTargetProcesses by rememberUpdatedState(killTargetProcesses)
    val latestNoRootMessage by rememberUpdatedState(noRootMessage)
    val refresh: (PendingRestartSummary) -> Unit = remember(context, coroutineScope, snackbarHostState) {
        { targetSummary ->
            val packages = targetSummary.refreshPackages
            if (!isRefreshing && packages.isNotEmpty()) {
                isRefreshing = true
                coroutineScope.launch {
                    val success = try {
                        restartAppProcesses(
                            context = context,
                            packages = packages,
                            installedMusicPackages = { latestInstalledKeys },
                            killProcesses = latestKillTargetProcesses,
                        )
                    } finally {
                        isRefreshing = false
                    }
                    if (!success) {
                        snackbarHostState.showSnackbar(
                            message = latestNoRootMessage,
                            duration = SnackbarDuration.Custom(2000L),
                        )
                    }
                }
            }
        }
    }
    return remember(summary, pendingStoreState.dismissed, isRefreshing, refresh) {
        PendingRestartUiState(
            summary = summary,
            showCard = summary != null && !pendingStoreState.dismissed,
            isRefreshing = isRefreshing,
            refresh = refresh,
        )
    }
}

@Composable
private fun PendingRestartSnackbarHost(
    snackbarHostState: SnackbarHostState,
    showPendingCard: Boolean,
    pendingCardHeight: Dp,
) {
    Box(
        modifier = Modifier.padding(
            bottom = if (showPendingCard) pendingCardHeight else 0.dp,
        ),
    ) {
        SnackbarHost(state = snackbarHostState)
    }
}

private class LastNonNullSummaryHolder(var value: PendingRestartSummary? = null)

@Composable
private fun BoxScope.PendingRestartFloatingCardHost(
    visible: Boolean,
    summary: PendingRestartSummary?,
    @PluralsRes titleRes: Int,
    onOneTapRefresh: (PendingRestartSummary) -> Unit,
    onMeasuredHeight: (Dp) -> Unit,
    isRefreshing: Boolean = false,
) {
    // 清空条目时 summary 与 visible 同帧变空，缓存最后一次非空摘要以走完 SectionExit 退场动画。
    val cachedSummary = remember { LastNonNullSummaryHolder() }
    if (summary != null) {
        cachedSummary.value = summary
    }
    val displaySummary = summary ?: cachedSummary.value
    AnimatedVisibility(
        visible = visible,
        enter = SectionEnter,
        exit = SectionExit,
        modifier = Modifier.align(Alignment.BottomCenter),
    ) {
        if (displaySummary != null) {
            PendingRestartFloatingCard(
                summary = displaySummary,
                isRefreshing = isRefreshing,
                title = pluralStringResource(
                    titleRes,
                    displaySummary.addedCount,
                    displaySummary.addedCount,
                ),
                onDismiss = { if (summary != null) OfficialProviderPendingRestartStore.dismiss() },
                onOneTapRefresh = { summary?.let(onOneTapRefresh) },
                onMeasuredHeight = onMeasuredHeight,
            )
        }
    }
}
