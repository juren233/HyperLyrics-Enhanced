/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.ui.page.hooksettings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderItem
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderUiState
import com.juren233.hyperlyricsenhanced.ui.component.HeroCard
import com.juren233.hyperlyricsenhanced.ui.component.HeroTone
import com.juren233.hyperlyricsenhanced.ui.component.PinnedHeaderState
import com.juren233.hyperlyricsenhanced.ui.component.SettingsTile
import com.juren233.hyperlyricsenhanced.ui.component.SettingsTileSpec
import com.juren233.hyperlyricsenhanced.ui.component.StatusGlyphs
import com.juren233.hyperlyricsenhanced.ui.component.SwipeableSegmentedTabs
import com.juren233.hyperlyricsenhanced.ui.component.pinnedHeader
import com.juren233.hyperlyricsenhanced.ui.component.settingsHeroCard
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.ListPopupDefaults
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Download
import top.yukonga.miuix.kmp.icon.extended.MoreCircle
import top.yukonga.miuix.kmp.icon.extended.Music
import top.yukonga.miuix.kmp.icon.extended.Refresh
import top.yukonga.miuix.kmp.window.WindowCascadingListPopup

/*
 * Lyricon 配置页的头卡、标签切换器与「插件」标签页顶部的两枚小磁贴。
 * 页面外壳（顶栏、下拉刷新、提示条）和插件 / 独立 Provider 卡片在 LyricProviderPage.kt 与 LyricProviderPageSupport.kt。
 */

/** Lyricon 配置页的两个标签页，按显示顺序。 */
internal enum class LyriconTab(val label: Int) {
    Plugins(R.string.lyricon_tab_plugins),
    Legacy(R.string.lyricon_tab_legacy),
}

/** 标签切换器停在顶栏下方所需的状态，见 PinnedHeader.kt。 */
internal class LyriconTabsState(
    val pagerState: PagerState,
    val header: PinnedHeaderState,
    val listState: LazyListState,
    val pagesMinHeight: Dp,
)

/**
 * Lyricon 配置页：状态头卡 → 标签切换器 → 两个标签页。
 * 「插件」标签页顶部是「插件自动更新」「添加插件」两枚小磁贴，下面是原来的插件卡片；
 * 「独立 Provider (APP)」标签页是原来的独立 Provider 模块列表。
 */
internal fun LazyListScope.lyriconSections(
    official: OfficialProviderUiState,
    autoUpdate: ProviderAutoUpdateChoice,
    tabs: LyriconTabsState,
    onOpenDownloads: () -> Unit,
    pluginContent: @Composable () -> Unit,
    legacyContent: @Composable () -> Unit,
) {
    item(key = "lyricon_hero") {
        LyriconHeroCard(
            overview = lyriconOverview(official.items, official.busyPluginIds),
            onOpenDownloads = onOpenDownloads,
        )
    }
    // 标签切换器滚动时固定在顶栏下方；滑块跟随下方分页移动，也可拖动或点按切换。
    pinnedHeader(tabs.header, tabs.listState) {
        SwipeableSegmentedTabs(
            labels = LyriconTab.entries.map { stringResource(it.label) },
            pagerState = tabs.pagerState,
            modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp),
        )
    }
    item(key = "lyricon_tab_pages") {
        HorizontalPager(
            state = tabs.pagerState,
            modifier = Modifier.fillMaxWidth().heightIn(min = tabs.pagesMinHeight),
            verticalAlignment = Alignment.Top,
            beyondViewportPageCount = 1,
        ) { page ->
            when (LyriconTab.entries[page]) {
                LyriconTab.Plugins -> Column {
                    LyriconQuickTiles(autoUpdate, onOpenDownloads)
                    pluginContent()
                }
                LyriconTab.Legacy -> legacyContent()
            }
        }
    }
}

/** 「插件」标签页顶部：左「插件自动更新」，右「添加插件」。 */
@Composable
private fun LyriconQuickTiles(autoUpdate: ProviderAutoUpdateChoice, onOpenDownloads: () -> Unit) {
    Row(
        modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp).fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AutoUpdateTile(autoUpdate, Modifier.weight(1f))
        SettingsTile(
            tile = SettingsTileSpec(
                key = "lyricon_add_plugin",
                title = stringResource(R.string.lyricon_tile_add_plugin),
                status = stringResource(R.string.lyricon_tile_add_plugin_summary),
                active = false,
                onClick = onOpenDownloads,
            ) { tint, modifier -> Icon(MiuixIcons.Download, null, modifier, tint) },
            modifier = Modifier.weight(1f),
        )
    }
}

/** 「插件自动更新」小磁贴：开着时用主题色底，点按弹出间隔选项（与原下拉框同一组选项）。 */
@Composable
private fun AutoUpdateTile(autoUpdate: ProviderAutoUpdateChoice, modifier: Modifier) {
    var show by remember { mutableStateOf(false) }
    val on = autoUpdate.selectedIndex != 0
    Box(modifier = modifier) {
        SettingsTile(
            tile = SettingsTileSpec(
                key = "lyricon_auto_update",
                title = stringResource(R.string.lyricon_tile_auto_update),
                status = if (on) {
                    stringResource(R.string.lyricon_tile_auto_update_every, autoUpdate.items[autoUpdate.selectedIndex])
                } else {
                    stringResource(R.string.lyricon_tile_auto_update_off)
                },
                active = on,
                onClick = { show = true },
            ) { tint, iconModifier -> Icon(MiuixIcons.Refresh, null, iconModifier, tint) },
            modifier = Modifier.fillMaxWidth(),
        )
        WindowCascadingListPopup(
            show = show,
            entries = listOf(
                DropdownEntry(
                    items = autoUpdate.items.mapIndexed { index, label ->
                        DropdownItem(
                            text = label,
                            selected = index == autoUpdate.selectedIndex,
                            onClick = { autoUpdate.select(index) },
                        )
                    },
                ),
            ),
            alignment = PopupPositionProvider.Align.TopStart,
            popupPositionProvider = ListPopupDefaults.ContextMenuPositionProvider,
            onDismissRequest = { show = false },
        )
    }
}

@Composable
private fun LyriconHeroCard(
    overview: LyriconOverview,
    onOpenDownloads: () -> Unit,
) {
    val names = overview.names.joinToString(stringResource(R.string.lyricon_name_separator))
    val count = overview.count
    val (tone, icon) = lyriconHeroAppearance(overview.kind)
    HeroCard(
        title = when (overview.kind) {
            LyriconOverviewKind.Empty -> stringResource(R.string.lyricon_hero_empty)
            LyriconOverviewKind.NeedsRepair -> pluralStringResource(R.plurals.lyricon_hero_needs_repair, count, count)
            LyriconOverviewKind.Busy -> stringResource(R.string.lyricon_hero_busy)
            LyriconOverviewKind.RestartPending -> pluralStringResource(R.plurals.lyricon_hero_restart_pending, count, count)
            LyriconOverviewKind.UpdatesAvailable -> pluralStringResource(R.plurals.lyricon_hero_updates, count, count)
            LyriconOverviewKind.AllDisabled -> stringResource(R.string.lyricon_hero_all_disabled)
            LyriconOverviewKind.Ready -> pluralStringResource(R.plurals.lyricon_hero_ready, count, count)
        },
        subtitle = lyriconHeroSummaryRes(overview.kind)?.let { stringResource(it) } ?: names,
        tone = tone,
        decorationIcon = icon,
        // 还没有插件时头卡也是添加入口。
        onClick = if (overview.kind == LyriconOverviewKind.Empty) onOpenDownloads else null,
        modifier = Modifier.settingsHeroCard(),
    )
}

/** 头卡副标题用固定文案的状态返回对应字符串；返回 null 时副标题列出 [LyriconOverview.names]。 */
internal fun lyriconHeroSummaryRes(kind: LyriconOverviewKind): Int? = when (kind) {
    LyriconOverviewKind.Empty -> R.string.lyricon_hero_empty_summary
    LyriconOverviewKind.AllDisabled -> R.string.lyricon_hero_all_disabled_summary
    LyriconOverviewKind.Ready -> R.string.lyricon_hero_ready_summary
    else -> null
}

internal fun lyriconHeroAppearance(kind: LyriconOverviewKind): Pair<HeroTone, ImageVector> = when (kind) {
    LyriconOverviewKind.Empty -> HeroTone.Accent to MiuixIcons.Download
    LyriconOverviewKind.NeedsRepair -> HeroTone.Error to StatusGlyphs.Error
    LyriconOverviewKind.Busy -> HeroTone.Neutral to MiuixIcons.MoreCircle
    LyriconOverviewKind.RestartPending -> HeroTone.Warning to StatusGlyphs.Warning
    LyriconOverviewKind.UpdatesAvailable -> HeroTone.Accent to MiuixIcons.Download
    LyriconOverviewKind.AllDisabled -> HeroTone.Warning to StatusGlyphs.Warning
    LyriconOverviewKind.Ready -> HeroTone.Success to MiuixIcons.Music
}

/** 插件页头卡要说的事，按优先级只说一件：需要修复 > 处理中 > 等待重启 > 可更新 > 都没启用 > 一切就绪。 */
internal enum class LyriconOverviewKind {
    Empty,
    NeedsRepair,
    Busy,
    RestartPending,
    UpdatesAvailable,
    AllDisabled,
    Ready,
}

/** [count] 是这件事涉及的插件数（就绪时是已启用的插件数），[names] 是涉及的插件名，按列表顺序。 */
internal data class LyriconOverview(
    val kind: LyriconOverviewKind,
    val count: Int,
    val names: List<String>,
)

internal fun lyriconOverview(items: List<OfficialProviderItem>, busyIds: Set<String>): LyriconOverview {
    if (items.isEmpty()) return LyriconOverview(LyriconOverviewKind.Empty, 0, emptyList())
    fun pick(kind: LyriconOverviewKind, predicate: (OfficialProviderItem) -> Boolean): LyriconOverview? {
        val matched = items.filter(predicate)
        return if (matched.isEmpty()) null else LyriconOverview(kind, matched.size, matched.map { it.catalog.displayName })
    }
    return pick(LyriconOverviewKind.NeedsRepair) {
        it.catalog.id !in busyIds && (it.needsRepair || it.disabledByBadVersion)
    }
        ?: pick(LyriconOverviewKind.Busy) { it.catalog.id in busyIds }
        ?: pick(LyriconOverviewKind.RestartPending) { it.restartPending }
        ?: pick(LyriconOverviewKind.UpdatesAvailable) { it.updateAvailable }
        ?: pick(LyriconOverviewKind.Ready) { it.enabled }
        ?: LyriconOverview(LyriconOverviewKind.AllDisabled, items.size, items.map { it.catalog.displayName })
}
