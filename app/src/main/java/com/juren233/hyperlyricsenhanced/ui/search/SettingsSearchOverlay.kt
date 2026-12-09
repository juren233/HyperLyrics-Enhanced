/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.ui.component.SearchPager
import com.juren233.hyperlyricsenhanced.ui.component.SearchStatus
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.basic.Search
import top.yukonga.miuix.kmp.icon.extended.ChevronForward
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 全局设置搜索浮层：复用项目已有的 [SearchStatus] 与 [SearchPager]（底层为 Miuix [top.yukonga.miuix.kmp.basic.InputField]、
 * 取消按钮与返回键拦截），结果列表复用 Miuix [Card]、[BasicComponent] 与 [MiuixIcons.ChevronForward]。
 */
@Composable
fun SettingsSearchOverlay(
    searchStatus: SearchStatus,
    onSearchStatusChange: (SearchStatus) -> Unit,
    mainPageLayout: MainPageLayout,
    onSelectResult: (ResolvedSettingsSearchItem) -> Unit,
) {
    val resources = LocalResources.current
    val resolvedItems = remember(mainPageLayout, resources) {
        SettingsSearchIndex.resolve(
            catalogEntries = SettingsSearchCatalog.entriesFor(mainPageLayout),
            resources = resources,
        )
    }
    val trimmedQuery = searchStatus.searchText.trim()
    val results = remember(resolvedItems, trimmedQuery) {
        SettingsSearchIndex.search(resolvedItems, trimmedQuery)
    }

    // 保证起止高度恰好相等（animateDpAsState 不会触发 finishedListener）时也能顺利落定。
    LaunchedEffect(searchStatus.current, searchStatus.offsetY) {
        if (searchStatus.current == SearchStatus.Status.EXPANDING ||
            searchStatus.current == SearchStatus.Status.COLLAPSING
        ) {
            delay(400L)
            val completed = searchStatus.onAnimationComplete()
            if (completed != searchStatus) {
                onSearchStatusChange(completed)
            }
        }
    }

    searchStatus.SearchPager(
        onSearchStatusChange = onSearchStatusChange,
        offsetY = searchStatus.offsetY,
        defaultResult = {},
    ) {
        when {
            trimmedQuery.isEmpty() -> {
                item(key = "settings_search_hint") {
                    SearchEmptyState(text = stringResource(R.string.search_settings_hint))
                }
            }
            results.isEmpty() -> {
                item(key = "settings_search_empty") {
                    SearchEmptyState(text = stringResource(R.string.search_settings_empty, trimmedQuery))
                }
            }
            else -> {
                item(key = "settings_search_count") {
                    SmallTitle(
                        text = pluralStringResource(
                            R.plurals.search_settings_result_count,
                            results.size,
                            results.size,
                        ),
                    )
                }
                items(
                    items = results,
                    key = { item ->
                        "${item.entry.page.name}:${item.entry.tab}:${item.entry.section}:${item.entry.title}:${item.entry.opensPage}"
                    },
                ) { item ->
                    SearchResultCard(
                        item = item,
                        onClick = { onSelectResult(item) },
                    )
                }
                item(key = "settings_search_bottom_spacer") {
                    Spacer(Modifier.height(SettingsSearchDefaults.SearchBarBottomMargin))
                }
            }
        }
    }
}

@Composable
private fun SearchEmptyState(text: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                horizontal = SettingsSearchDefaults.EmptyStateHorizontalPadding,
                vertical = SettingsSearchDefaults.EmptyStateVerticalPadding,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(SettingsSearchDefaults.EmptyContentSpacing),
    ) {
        Icon(
            imageVector = MiuixIcons.Basic.Search,
            contentDescription = null,
            tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
            modifier = Modifier.size(SettingsSearchDefaults.EmptyIconSize),
        )
        Text(
            text = text,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            fontSize = MiuixTheme.textStyles.body2.fontSize,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SearchResultCard(
    item: ResolvedSettingsSearchItem,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .padding(horizontal = SettingsSearchDefaults.HorizontalPadding)
            .padding(bottom = SettingsSearchDefaults.ResultCardBottomMargin)
            .fillMaxWidth(),
    ) {
        BasicComponent(
            title = item.title,
            summary = item.summaryText,
            bottomAction = {
                Text(
                    text = item.locationPath,
                    fontSize = MiuixTheme.textStyles.footnote1.fontSize,
                    color = MiuixTheme.colorScheme.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = SettingsSearchDefaults.ResultPathTopMargin),
                )
            },
            endActions = {
                Icon(
                    imageVector = MiuixIcons.ChevronForward,
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onSurfaceVariantActions,
                )
            },
            insideMargin = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            onClick = onClick,
        )
    }
}
