/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.ui.page.hooksettings

import com.juren233.hyperlyricsenhanced.ui.component.SectionEnter
import com.juren233.hyperlyricsenhanced.ui.component.SectionExit
import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.CustomUpdateInterval
import com.juren233.hyperlyricsenhanced.common.PrefsBridge
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderAcquisitionLog
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderInstallSync
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderInstaller
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderItem
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderRepository
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderUiState
import com.juren233.hyperlyricsenhanced.provider.auto.ProviderAutoUpdatePolicy
import com.juren233.hyperlyricsenhanced.provider.auto.ProviderAutoUpdateScheduler
import com.juren233.hyperlyricsenhanced.ui.component.CustomUpdateIntervalDialog
import com.juren233.hyperlyricsenhanced.ui.component.ProComponent
import com.juren233.hyperlyricsenhanced.ui.component.SuperSwitchPreference
import com.juren233.hyperlyricsenhanced.ui.component.TagComponent
import com.juren233.hyperlyricsenhanced.ui.navigation.LocalNavigator
import com.juren233.hyperlyricsenhanced.ui.navigation.Route
import com.juren233.hyperlyricsenhanced.ui.search.settingsAnchor
import com.juren233.hyperlyricsenhanced.ui.utils.BlurredBar
import com.juren233.hyperlyricsenhanced.ui.utils.pageScrollModifiers
import com.juren233.hyperlyricsenhanced.ui.utils.rememberBlurBackdrop
import com.juren233.hyperlyricsenhanced.utils.LyricModule
import com.juren233.hyperlyricsenhanced.utils.LyricProviderManager
import com.juren233.hyperlyricsenhanced.utils.ModuleCategory
import com.juren233.hyperlyricsenhanced.utils.ModuleTag
import com.juren233.hyperlyricsenhanced.utils.ProviderUiState
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SnackbarDuration
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.SliderDefaults
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.icon.extended.Download
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.Layout

internal suspend fun loadLocalProviderState(
    context: android.content.Context,
    providerUiStateFlow: MutableStateFlow<ProviderUiState>,
    officialUiStateFlow: MutableStateFlow<OfficialProviderUiState>,
    loadInstalled: suspend (Context) -> List<OfficialProviderItem> =
        OfficialProviderRepository::loadInstalledItems,
    loadLegacyProviders: suspend (Context, MutableStateFlow<ProviderUiState>) -> Unit =
        LyricProviderManager::loadProviders,
    refreshUpdates: suspend (Context, MutableStateFlow<OfficialProviderUiState>) -> Unit =
        ::refreshInstalledProviderUpdates,
) {
    val local = loadInstalled(context)
    officialUiStateFlow.update {
        it.copy(items = OfficialProviderInstallSync.installedList(it.items, local))
    }
    coroutineScope {
        launch {
            loadLegacyProviders(context, providerUiStateFlow)
        }
        launch {
            refreshUpdates(context, officialUiStateFlow)
        }
    }
}

/**
 * 把本机安装记录并进 [stateFlow]（不请求插件目录），见 [OfficialProviderInstallSync]。
 * 插件页与添加插件页在 [OfficialProviderInstaller.revision] 变化时调用。
 */
internal suspend fun syncInstalledProviders(
    context: Context,
    stateFlow: MutableStateFlow<OfficialProviderUiState>,
    merge: (shown: List<OfficialProviderItem>, local: List<OfficialProviderItem>) -> List<OfficialProviderItem>,
) {
    val local = OfficialProviderRepository.loadInstalledItems(context)
    stateFlow.update { it.copy(items = merge(it.items, local)) }
}

@Composable
internal fun ProviderRevisionSyncEffect(
    revisionFlow: StateFlow<Long>,
    onRevisionChanged: suspend () -> Unit,
) {
    val providerRevision by revisionFlow.collectAsState()
    var handledRevision by remember { mutableLongStateOf(providerRevision) }
    LaunchedEffect(providerRevision) {
        if (providerRevision == handledRevision) return@LaunchedEffect
        handledRevision = providerRevision
        onRevisionChanged()
    }
}

internal suspend fun refreshInstalledProviderUpdates(
    context: Context,
    stateFlow: MutableStateFlow<OfficialProviderUiState>,
) {
    val remoteItems = runCatching { OfficialProviderRepository.loadItems(context) }
        .onFailure { error ->
            OfficialProviderAcquisitionLog.warn(
                "检查已安装插件更新失败: error=${OfficialProviderAcquisitionLog.describe(error)}",
            )
        }
        .getOrNull() ?: return
    val remoteById = remoteItems.associateBy { it.catalog.id }
    stateFlow.update { state ->
        state.copy(
            items = state.items.map { localItem ->
                val remoteItem = remoteById[localItem.catalog.id]
                remoteItem?.copy(
                    installedVersionCode = localItem.installedVersionCode,
                    installedVersionName = localItem.installedVersionName
                        ?: remoteItem.installedVersionName,
                    loadedVersionCode = remoteItem.loadedVersionCode,
                    displayVersionName = remoteItem.displayVersionName
                        ?: localItem.installedVersionName,
                    enabled = localItem.enabled,
                    needsRepair = localItem.needsRepair || remoteItem.needsRepair,
                ) ?: localItem
            },
        )
    }
}

internal class ProviderDelayEditorState(initialDelay: Int) {
    var currentDelay by mutableIntStateOf(initialDelay)
        private set

    var sliderPosition by mutableFloatStateOf(initialDelay.toFloat())
        private set

    fun updateSlider(sliderValue: Float) {
        sliderPosition = sliderValue
        currentDelay = quantizeProviderDelay(sliderValue)
    }

    fun finishSlider(): Int {
        val finalValue = quantizeProviderDelay(sliderPosition)
        sliderPosition = finalValue.toFloat()
        currentDelay = finalValue
        return finalValue
    }
}

internal fun quantizeProviderDelay(sliderValue: Float): Int =
    (sliderValue / 50f).roundToInt() * 50

internal fun formatProviderDelay(delay: Int): String =
    if (delay > 0) "+$delay ms" else "$delay ms"

@Composable
internal fun rememberProviderDelayEditorState(delayKey: String): ProviderDelayEditorState =
    remember(delayKey) {
        ProviderDelayEditorState(
            PrefsBridge.getInt(delayKey, RootConstants.DEFAULT_HOOK_LYRICON_PROVIDER_DELAY),
        )
    }

/** 插件自动更新间隔的选项与当前选择：插件页与基础设置的歌词源步骤共用。 */
internal class ProviderAutoUpdateChoice(
    val items: List<String>,
    val selectedIndex: Int,
    /** 当前间隔的简短文字（如「12 小时」「36 小时」），磁贴状态里用。 */
    val currentLabel: String,
    val summary: String,
    val isCustom: Boolean,
    val customHours: Int,
    val openCustomDialog: () -> Unit,
    /** 下拉行模式（引导页）：选「自定义」切到自定义模式（生效值取 [customHours]），不直接弹窗。 */
    val selectFromDropdown: (Int) -> Unit,
    /** 弹出菜单模式（插件页小磁贴）：无下方独立设置行空间，选「自定义」直接弹窗。 */
    val selectFromPopup: (Int) -> Unit,
)

/**
 * 末尾的「自定义」和模块自动更新共用同一个弹窗；
 * 引导页下拉选中「自定义」时切到自定义模式，由下方展开行打开输入框；
 * 插件页小磁贴无下方设置行空间，点选「自定义」时直接弹窗。
 */
@Composable
internal fun rememberProviderAutoUpdateChoice(): ProviderAutoUpdateChoice {
    val context = LocalContext.current
    var intervalHours by remember { mutableIntStateOf(ProviderAutoUpdatePolicy.intervalHours()) }
    var customMode by remember { mutableStateOf(ProviderAutoUpdatePolicy.isCustomMode()) }
    var customHours by remember { mutableIntStateOf(ProviderAutoUpdatePolicy.customIntervalHours()) }
    var showCustom by remember { mutableStateOf(false) }
    val presets = ProviderAutoUpdatePolicy.CHOICE_HOURS
    val apply: (Int) -> Unit = { hours ->
        intervalHours = hours
        ProviderAutoUpdatePolicy.putIntervalHours(hours)
        // 立即应用调度变化（如改为不开启时取消已排任务）。
        ProviderAutoUpdateScheduler.onAppOpened(context)
    }
    val selectPreset: (Int) -> Unit = { hours ->
        customMode = false
        ProviderAutoUpdatePolicy.putCustomMode(false)
        apply(hours)
    }
    CustomUpdateIntervalDialog(
        show = showCustom,
        initialHours = customHours,
        onDismiss = { showCustom = false },
        onConfirm = { hours ->
            customHours = hours
            ProviderAutoUpdatePolicy.putCustomIntervalHours(hours)
            customMode = true
            ProviderAutoUpdatePolicy.putCustomMode(true)
            apply(hours)
        },
    )
    val items = listOf(
        stringResource(R.string.provider_auto_update_interval_off),
        stringResource(R.string.provider_auto_update_interval_1h),
        stringResource(R.string.provider_auto_update_interval_2h),
        stringResource(R.string.provider_auto_update_interval_6h),
        stringResource(R.string.provider_auto_update_interval_12h),
        stringResource(R.string.provider_auto_update_interval_24h),
        stringResource(R.string.update_interval_custom),
    )
    val selectedIndex = CustomUpdateInterval.selectedIndex(presets, intervalHours, customMode)
    val isCustom = CustomUpdateInterval.isCustomIndex(presets, selectedIndex)
    return ProviderAutoUpdateChoice(
        items = items,
        selectedIndex = selectedIndex,
        currentLabel = if (isCustom) {
            stringResource(R.string.update_interval_custom_hours, customHours)
        } else {
            items[selectedIndex]
        },
        summary = stringResource(
            if (intervalHours == ProviderAutoUpdatePolicy.INTERVAL_OFF) {
                R.string.provider_auto_update_summary_off
            } else {
                R.string.provider_auto_update_summary
            },
        ),
        isCustom = isCustom,
        customHours = customHours,
        openCustomDialog = { showCustom = true },
        selectFromDropdown = { index ->
            if (CustomUpdateInterval.isCustomIndex(presets, index)) {
                customMode = true
                ProviderAutoUpdatePolicy.putCustomMode(true)
                apply(customHours)
            } else {
                selectPreset(presets[index])
            }
        },
        selectFromPopup = { index ->
            if (CustomUpdateInterval.isCustomIndex(presets, index)) {
                showCustom = true
            } else {
                selectPreset(presets[index])
            }
        },
    )
}

/**
 * 「插件」标签页：已添加的插件卡片（开关 + 点开展开歌词延迟与操作按钮），与改版前一致。
 * 标签页放在横向分页里，不在 LazyColumn 中，所以用 Column 排列。
 */
@Composable
internal fun OfficialProviderTabContent(
    officialUiState: OfficialProviderUiState,
    expandedStates: MutableMap<String, Boolean>,
    onOfficialEnabledChange: (OfficialProviderItem, Boolean) -> Unit,
    onUpdateOfficial: (OfficialProviderItem) -> Unit,
    onRepairOfficial: (OfficialProviderItem) -> Unit,
    onRemoveOfficial: (OfficialProviderItem) -> Unit,
    onApplyNowOfficial: (OfficialProviderItem) -> Unit,
) {
    // 没有插件时不再放空状态卡片：上方头卡和「添加插件」磁贴已经说明并给出入口。
    Column {
        officialUiState.items.forEach { item ->
            key(item.catalog.id) {
                val packageName = OfficialProviderCatalog.OFFICIAL_PROVIDER_PACKAGE_PREFIX + item.catalog.id
                // Apple Music 走直连桥，上报的提供器包名是主程序包名。
                val delayPackageName = if (
                    item.catalog.id == OfficialProviderCatalog.APPLE_MUSIC_PLUGIN_ID
                ) {
                    OfficialProviderCatalog.CORE_PACKAGE_NAME
                } else {
                    packageName
                }
                val isExpanded = expandedStates[packageName] ?: false
                val busy = item.catalog.id in officialUiState.busyPluginIds
                val installedVersionName = item.displayVersionName ?: stringResource(R.string.unknown)
                val providerDescription = OfficialProviderCatalog
                    .definitionForId(item.catalog.id)
                    ?.description
                Card(
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 12.dp)
                        .fillMaxWidth(),
                    onClick = { expandedStates[packageName] = !isExpanded },
                ) {
                    Column {
                        SuperSwitchPreference(
                            checked = item.enabled,
                            onCheckedChange = { onOfficialEnabledChange(item, it) },
                            title = item.catalog.displayName,
                            summary = buildString {
                                when {
                                    busy -> append(stringResource(R.string.provider_status_downloading))
                                    item.needsRepair -> append(
                                        stringResource(
                                            R.string.provider_status_needs_repair,
                                            installedVersionName,
                                        ),
                                    )
                                    // 快照里尚未拿到真实版本号的内置基线插件不显示「版本号 v未知」，等后台补齐后再展示。
                                    item.installedVersionCode <= 0 -> if (!item.enabled) {
                                        append(stringResource(R.string.provider_status_disabled))
                                    }
                                    item.enabled -> append(
                                        stringResource(
                                            R.string.provider_status_installed_enabled,
                                            installedVersionName,
                                        ),
                                    )
                                    else -> append(
                                        stringResource(
                                            R.string.provider_status_installed_disabled,
                                            installedVersionName,
                                        ),
                                    )
                                }
                                fun appendSegment(separator: String, text: String) {
                                    if (isNotEmpty()) append(separator)
                                    append(text)
                                }
                                if (!busy && item.updateAvailable) {
                                    appendSegment(
                                        " · ",
                                        stringResource(
                                            R.string.provider_status_update_available,
                                            item.updateVersionName ?: stringResource(R.string.unknown),
                                        ),
                                    )
                                }
                                if (!busy && item.coreUpdateRequired && !item.updateAvailable) {
                                    appendSegment(
                                        " · ",
                                        stringResource(R.string.provider_status_core_update_required),
                                    )
                                }
                                if (!busy && item.rolledBack) {
                                    appendSegment(
                                        " · ",
                                        stringResource(
                                            R.string.provider_status_rolled_back,
                                            item.rolledBackVersionName ?: stringResource(R.string.unknown),
                                        ),
                                    )
                                } else if (!busy && item.disabledByBadVersion) {
                                    appendSegment(
                                        " · ",
                                        stringResource(R.string.provider_status_disabled_by_bad_version),
                                    )
                                } else if (!busy && item.restartPending) {
                                    appendSegment(
                                        " · ",
                                        stringResource(R.string.provider_status_restart_pending),
                                    )
                                }
                                providerDescription?.takeIf(String::isNotBlank)?.let { description ->
                                    appendSegment("\n", description)
                                }
                                if (item.catalog.id == "salt-player") {
                                    appendSegment(
                                        "\n",
                                        stringResource(R.string.provider_salt_player_upgrade_hint),
                                    )
                                }
                                appendSegment("\n", item.catalog.targetPackages.joinToString())
                            },
                            onClick = { expandedStates[packageName] = !isExpanded },
                            enabled = !busy,
                        )
                        AnimatedVisibility(visible = isExpanded, enter = SectionEnter, exit = SectionExit) {
                            ProviderDelayEditor(
                                delayKey = RootConstants.KEY_HOOK_LYRICON_PROVIDER_DELAY_PREFIX + delayPackageName,
                                onUpdate = if (item.updateAvailable && !busy) {
                                    { onUpdateOfficial(item) }
                                } else {
                                    null
                                },
                                // 因坏版本被停用时同样提供重装入口：重装会清掉目标进程里的坏版本记录。
                                onRepair = if ((item.needsRepair || item.disabledByBadVersion) && !busy) {
                                    { onRepairOfficial(item) }
                                } else {
                                    null
                                },
                                onRemove = if (!busy) {
                                    { onRemoveOfficial(item) }
                                } else {
                                    null
                                },
                                onApplyNow = if (item.restartPending && !busy) {
                                    { onApplyNowOfficial(item) }
                                } else {
                                    null
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 「独立 Provider (APP)」标签页：原仓库下载入口与已安装的独立 Provider 模块，与改版前一致。 */
@Composable
internal fun LegacyProviderTabContent(
    uiState: ProviderUiState,
    groupedModules: List<ModuleCategory>,
    expandedStates: MutableMap<String, Boolean>,
    legacyProviderReleaseHome: String,
) {
    Column {
        val context = LocalContext.current
        Card(
            modifier = Modifier
                .padding(horizontal = 12.dp)
                .padding(bottom = 12.dp)
                .fillMaxWidth(),
        ) {
            ProComponent(
                title = stringResource(R.string.title_legacy_provider_repository),
                summary = stringResource(R.string.summary_legacy_provider_repository),
                startAction = {
                    Icon(
                        painter = painterResource(R.drawable.ic_github),
                        contentDescription = stringResource(R.string.github),
                        tint = MiuixTheme.colorScheme.onBackground,
                        modifier = Modifier.size(40.dp),
                    )
                },
                onClick = {
                    runCatching {
                        context.startActivity(
                                Intent(
                                    Intent.ACTION_VIEW,
                                legacyProviderReleaseHome.toUri(),
                            ),
                        )
                    }
                },
            )
        }
        if (!uiState.isLoading && uiState.modules.isEmpty()) {
            Card(
                modifier = Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp)
                    .fillMaxWidth(),
            ) {
                ProComponent(
                    title = stringResource(id = R.string.title_no_legacy_provider),
                    summary = stringResource(id = R.string.summary_no_legacy_provider),
                    showIndication = false,
                )
            }
        } else {
            groupedModules.forEach { category ->
                if (category.name.isNotBlank()) {
                    SmallTitle(text = category.name)
                }
                category.items.forEach { module ->
                    key(module.packageInfo.packageName) {
                        LegacyProviderCard(
                            module = module,
                            expandedStates = expandedStates,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun LegacyProviderCard(
    module: LyricModule,
    expandedStates: MutableMap<String, Boolean>,
) {
    val packageName = module.packageInfo.packageName
    val isExpanded = expandedStates[packageName] ?: false
    val delayKey = RootConstants.KEY_HOOK_LYRICON_PROVIDER_DELAY_PREFIX + packageName
    val delayState = rememberProviderDelayEditorState(delayKey)
    Card(
        modifier = Modifier
            .padding(horizontal = 12.dp)
            .padding(bottom = 12.dp)
            .fillMaxWidth(),
        onClick = { expandedStates[packageName] = !isExpanded },
    ) {
        Column {
            ProComponent(
                title = module.label,
                summary = stringResource(
                    id = R.string.format_version_author,
                    module.packageInfo.versionName ?: stringResource(id = R.string.unknown),
                    module.author ?: stringResource(id = R.string.unknown_author),
                ),
                onClick = { expandedStates[packageName] = !isExpanded },
                startAction = {
                    val pm = LocalContext.current.packageManager
                    val appInfo = module.packageInfo.applicationInfo
                    val icon = remember(packageName) { appInfo?.loadIcon(pm) }
                    if (icon != null) {
                        Box(modifier = Modifier.size(40.dp)) {
                            androidx.compose.ui.viewinterop.AndroidView(
                                factory = { context ->
                                    android.widget.ImageView(context).apply { setImageDrawable(icon) }
                                },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                },
                endActions = {
                    Text(
                        text = formatProviderDelay(delayState.currentDelay),
                        color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                        fontSize = 14.sp,
                    )
                },
                showIndication = false,
            )
            AnimatedVisibility(visible = isExpanded, enter = SectionEnter, exit = SectionExit) {
                ProviderDelayEditor(
                    delayKey = delayKey,
                    state = delayState,
                    description = module.description,
                    tags = module.tags,
                    onRemove = null,
                )
            }
        }
    }
}

/**
 * The delay title with its summary beside it when both fit on one line; otherwise the summary goes
 * below as a subtitle, styled like a [ProComponent] summary. Decided by the measured width, not by
 * language, so it adapts to any translation and screen width.
 */
@Composable
private fun DelayEditorHeading(title: String, summary: String, modifier: Modifier = Modifier) {
    Layout(
        modifier = modifier,
        content = {
            Text(
                text = title,
                color = MiuixTheme.colorScheme.onBackground,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.layoutId(HEADING_TITLE),
            )
            Text(
                text = summary,
                color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                fontSize = 12.sp,
                maxLines = 1,
                softWrap = false,
                modifier = Modifier.layoutId(HEADING_SUMMARY_BESIDE),
            )
            Text(
                text = summary,
                color = BasicComponentDefaults.summaryColor().color,
                fontSize = MiuixTheme.textStyles.body2.fontSize,
                modifier = Modifier.layoutId(HEADING_SUMMARY_BELOW),
            )
        },
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val gap = 8.dp.roundToPx()
        val titlePlaceable = measurables.first { it.layoutId == HEADING_TITLE }.measure(loose)
        val beside = measurables.first { it.layoutId == HEADING_SUMMARY_BESIDE }
        // Only one summary is placed; the other is never drawn. The reported size must honour the
        // incoming minimums (the weighted Row passes minWidth == maxWidth): a smaller size would be
        // centred by the parent, pushing the heading off the start edge.
        if (titlePlaceable.width + gap + beside.maxIntrinsicWidth(Constraints.Infinity) <= constraints.maxWidth) {
            val summaryPlaceable = beside.measure(loose)
            val height = constraints.constrainHeight(maxOf(titlePlaceable.height, summaryPlaceable.height))
            layout(constraints.constrainWidth(titlePlaceable.width + gap + summaryPlaceable.width), height) {
                titlePlaceable.placeRelative(0, (height - titlePlaceable.height) / 2)
                summaryPlaceable.placeRelative(titlePlaceable.width + gap, (height - summaryPlaceable.height) / 2)
            }
        } else {
            val summaryPlaceable = measurables.first { it.layoutId == HEADING_SUMMARY_BELOW }.measure(loose)
            val contentHeight = titlePlaceable.height + summaryPlaceable.height
            val height = constraints.constrainHeight(contentHeight)
            layout(constraints.constrainWidth(maxOf(titlePlaceable.width, summaryPlaceable.width)), height) {
                val top = (height - contentHeight) / 2
                titlePlaceable.placeRelative(0, top)
                summaryPlaceable.placeRelative(0, top + titlePlaceable.height)
            }
        }
    }
}

private const val HEADING_TITLE = "title"
private const val HEADING_SUMMARY_BESIDE = "summary_beside"
private const val HEADING_SUMMARY_BELOW = "summary_below"

@Composable
internal fun ProviderDelayEditor(
    delayKey: String,
    state: ProviderDelayEditorState? = null,
    description: String? = null,
    tags: List<ModuleTag> = emptyList(),
    onUpdate: (() -> Unit)? = null,
    onRepair: (() -> Unit)? = null,
    onRemove: (() -> Unit)?,
    onApplyNow: (() -> Unit)? = null,
) {
    val editorState = if (state != null) {
        state
    } else {
        rememberProviderDelayEditorState(delayKey)
    }

    Column(modifier = Modifier.padding(bottom = 16.dp)) {
        HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
        if (description != null) {
            ProComponent(
                summary = description,
                insideMargin = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 0.dp),
            )
        }
        if (tags.isNotEmpty()) {
            ModuleTagsFlow(tags)
        }
        Column(
            modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Takes only the width the value leaves, so the value is never squeezed.
                DelayEditorHeading(
                    title = stringResource(R.string.title_lyric_delay),
                    summary = stringResource(R.string.summary_lyric_delay),
                    modifier = Modifier.weight(1f).settingsAnchor(stringResource(R.string.title_lyric_delay)),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = formatProviderDelay(editorState.currentDelay),
                    color = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                    fontSize = 14.sp,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Slider(
                value = editorState.sliderPosition,
                onValueChange = editorState::updateSlider,
                onValueChangeFinished = {
                    val finalValue = editorState.finishSlider()
                    PrefsBridge.putInt(delayKey, finalValue)
                },
                valueRange = RootConstants.MIN_HOOK_LYRICON_PROVIDER_DELAY.toFloat()..RootConstants.MAX_HOOK_LYRICON_PROVIDER_DELAY.toFloat(),
                steps = 199,
                showKeyPoints = true,
                keyPoints = listOf(-5000f, -4000f, -3000f, -2000f, -1000f, 0f, 1000f, 2000f, 3000f, 4000f, 5000f),
                hapticEffect = SliderDefaults.SliderHapticEffect.Step,
            )
            if (onUpdate != null || onRepair != null || onRemove != null || onApplyNow != null) {
                Spacer(modifier = Modifier.height(16.dp))
            }
            if (onApplyNow != null) {
                TextButton(
                    text = stringResource(R.string.provider_action_apply_now),
                    onClick = onApplyNow,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (onUpdate != null || onRepair != null || onRemove != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
            if (onUpdate != null) {
                TextButton(
                    text = stringResource(R.string.provider_action_update),
                    onClick = onUpdate,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (onRepair != null) {
                if (onUpdate != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                }
                TextButton(
                    text = stringResource(R.string.provider_action_repair),
                    onClick = onRepair,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (onRemove != null) {
                if (onUpdate != null || onRepair != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                }
                TextButton(
                    text = stringResource(R.string.provider_remove),
                    onClick = onRemove,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ModuleTagsFlow(tags: List<ModuleTag>) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(top = 10.dp),
        horizontalArrangement = Arrangement.Start,
    ) {
        tags.forEach { tag ->
            val title = if (tag.titleRes != -1) stringResource(tag.titleRes) else tag.title.orEmpty()
            TagComponent(
                text = title,
                iconRes = tag.iconRes,
                imageVector = tag.imageVector,
                isRainbow = tag.isRainbow,
                modifier = Modifier.padding(end = 10.dp),
            )
        }
    }
}

internal data class ProviderErrorTexts(
    val network: String,
    val http: String,
    val catalogSignature: String,
    val catalogVersion: String,
    val catalogDuplicate: String,
    val catalogTarget: String,
    val catalogUrl: String,
    val catalogData: String,
    val unavailable: String,
    val integrity: String,
    val incompatible: String,
    val unsupportedTarget: String,
    val storage: String,
    val generic: String,
)

@Composable
internal fun rememberProviderErrorTexts() = ProviderErrorTexts(
    network = stringResource(R.string.provider_error_network),
    http = stringResource(R.string.provider_error_http),
    catalogSignature = stringResource(R.string.provider_error_catalog_signature),
    catalogVersion = stringResource(R.string.provider_error_catalog_version),
    catalogDuplicate = stringResource(R.string.provider_error_catalog_duplicate),
    catalogTarget = stringResource(R.string.provider_error_catalog_target),
    catalogUrl = stringResource(R.string.provider_error_catalog_url),
    catalogData = stringResource(R.string.provider_error_catalog_data),
    unavailable = stringResource(R.string.provider_error_unavailable),
    integrity = stringResource(R.string.provider_error_integrity),
    incompatible = stringResource(R.string.provider_error_incompatible),
    unsupportedTarget = stringResource(R.string.provider_error_unsupported_target),
    storage = stringResource(R.string.provider_error_storage),
    generic = stringResource(R.string.provider_error_generic),
)

// 旧版 App 遇到目录新增/变更内容时的原始消息：归因是 App 版本过旧，必须引导更新
// App 而不是让用户"等待项目仓库修复"。必须精确匹配原始消息，防止误伤其他目录错误。
private val CATALOG_VERSION_ERRORS = setOf(
    "Provider 目录包含未知插件",
    "Provider 目录与内置允许列表不一致",
    "Provider 目录格式不兼容",
)

internal fun localizeProviderError(
    rawMessage: String?,
    texts: ProviderErrorTexts,
    unknownText: String,
): String {
    val message = rawMessage?.trim().orEmpty()
    if (message.isEmpty()) {
        return texts.generic.replace("%1\$s", unknownText)
    }
    val lowerMessage = message.lowercase()
    return when {
        "http " in lowerMessage -> {
            val status = message.substringAfter("HTTP ", unknownText)
                .substringBefore(' ')
                .ifEmpty { unknownText }
            val host = message.substringAfterLast(" (", "")
                .removeSuffix(")")
                .takeIf { candidate -> candidate.isNotEmpty() && !candidate.contains(' ') }
            texts.http
                .replace("%1\$s", status)
                .replace("%2\$s", host ?: unknownText)
        }
        listOf(
            "unable to resolve host",
            "failed to connect",
            "connection reset",
            "network is unreachable",
            "timeout",
            "timed out",
            "socket",
            "ssl",
            "handshake",
            "certificate",
            "prematurely closed",
            "unexpected end of stream",
            "connection abort",
        ).any(lowerMessage::contains) -> texts.network
        "目录签名" in message -> texts.catalogSignature
        message in CATALOG_VERSION_ERRORS -> texts.catalogVersion
        "Provider 目录包含重复插件" in message -> texts.catalogDuplicate
        "Provider 目录目标包名无效" in message -> texts.catalogTarget
        "下载地址" in message -> texts.catalogUrl
        "Provider 目录" in message ||
            "插件目录" in message -> texts.catalogData
        "尚未发布" in message -> texts.unavailable
        "写入" in message ||
            "原子替换" in message ||
            "临时文件清理" in message ||
            "permission" in lowerMessage -> texts.storage
        "不兼容" in message ||
            "需要更新版本" in message ||
            "不支持的 Provider Pack 格式" in message ||
            "插件 API" in message -> texts.incompatible
        "不支持当前音乐软件" in message ||
            "与当前音乐软件不匹配" in message -> texts.unsupportedTarget
        "摘要" in message ||
            "签名无效" in message ||
            "校验" in message ||
            "DEX" in message ||
            "文件集合" in message ||
            "包含不允许" in message ||
            "重复文件" in message ||
            "超过大小限制" in message ||
            "对应了不同内容" in message ||
            "与目录不一致" in message -> texts.integrity
        else -> texts.generic.replace("%1\$s", message)
    }
}

internal suspend fun refreshOfficialProviders(
    context: Context,
    stateFlow: MutableStateFlow<OfficialProviderUiState>,
) {
    stateFlow.update { it.copy(isLoading = true, error = null) }
    runCatching {
        OfficialProviderRepository.loadItems(context)
    }.onSuccess { items ->
        stateFlow.update {
            it.copy(
                items = items,
                isLoading = false,
                busyPluginIds = emptySet(),
                error = null,
            )
        }
    }.onFailure { error ->
        OfficialProviderAcquisitionLog.error(
            "插件目录刷新失败: error=${OfficialProviderAcquisitionLog.describe(error)}",
        )
        stateFlow.update {
            it.copy(
                isLoading = false,
                busyPluginIds = emptySet(),
                error = error.message,
            )
        }
    }
}
