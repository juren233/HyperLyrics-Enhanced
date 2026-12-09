/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.IslandSideLength
import com.juren233.hyperlyricsenhanced.common.LyricModeResolver
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.ui.component.SectionEnter
import com.juren233.hyperlyricsenhanced.ui.component.SectionExit
import com.juren233.hyperlyricsenhanced.ui.component.lyricModeScopedSummary
import kotlin.math.roundToInt
import com.juren233.hyperlyricsenhanced.ui.component.preference.BasicComponent
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import com.juren233.hyperlyricsenhanced.ui.component.preference.OverlayDropdownPreference
import com.juren233.hyperlyricsenhanced.ui.component.preference.SwitchPreference
import top.yukonga.miuix.kmp.squircle.squircleBackground
import top.yukonga.miuix.kmp.squircle.squircleClip
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 「布局」标签：歌词模式与横屏状态、单侧内容、长度与留白。 */
internal fun LazyListScope.hyperIslandLayoutTab(state: HyperIslandWorkspaceState) {
    item(key = "display_mode_title") { SmallTitle(text = stringResource(R.string.title_island_display_mode)) }
    item(key = "display_mode") { DisplayModeCard(state) }
    item(key = "width_title") { SmallTitle(text = stringResource(R.string.title_island_width_and_padding)) }
    item(key = "width") { WidthAndPaddingCard(state) }
}

@Composable
private fun DisplayModeCard(state: HyperIslandWorkspaceState) {
    val modeValues = listOf(
        RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE,
        RootConstants.HOOK_LYRIC_MODE_FULL_ISLAND,
        RootConstants.HOOK_LYRIC_MODE_SEPARATED,
    )
    val modeLabels = listOf(
        stringResource(R.string.lyric_mode_single_side),
        stringResource(R.string.lyric_mode_full_island),
        stringResource(R.string.option_lyric_mode_short_separated),
    )
    // 第 0 项「跟随竖屏」，其后与竖屏选项一一对应（存储值 = 下标 - 1）。
    val landscapeOptions = listOf(
        stringResource(R.string.option_lyric_mode_follow_portrait),
        stringResource(R.string.lyric_mode_single_side),
        stringResource(R.string.lyric_mode_full_island),
        stringResource(R.string.lyric_mode_separated),
    )
    val contentOptions = listOf(
        R.string.option_content_none,
        R.string.option_content_title,
        R.string.option_content_artist,
        R.string.option_content_album,
        R.string.option_content_title_artist,
        R.string.option_content_title_plus_artist,
        R.string.option_content_title_plus_artist_album,
        R.string.option_content_lyric,
    ).map { stringResource(it) }
    WorkspaceCard {
        // 分类标题「显示模式」已在卡片上方，胶囊图不再重复标题。
        CardOptionBlock(searchTitle = stringResource(R.string.title_island_display_mode)) {
            VisualOptionGrid(
                values = modeValues,
                labels = modeLabels,
                selected = state.lyricMode,
                onSelect = state::updateLyricMode,
            ) { LyricModeSchematic(it) }
        }
        OverlayDropdownPreference(
            title = stringResource(R.string.title_lyric_mode_landscape),
            items = landscapeOptions,
            selectedIndex = (LyricModeResolver.landscapeOverride(state.landscapeLyricMode)
                ?: RootConstants.HOOK_LYRIC_MODE_FOLLOW_PORTRAIT) + 1,
            onSelectedIndexChange = { state.updateLandscapeLyricMode(it - 1) },
        )
        val singleSideScope = state.singleSideScope
        AnimatedVisibility(visible = singleSideScope != null, enter = SectionEnter, exit = SectionExit) {
            Column {
                OverlayDropdownPreference(
                    title = stringResource(R.string.title_hyper_island_left_content),
                    summary = lyricModeScopedSummary(singleSideScope),
                    items = contentOptions,
                    selectedIndex = state.islandContentLeft,
                    onSelectedIndexChange = state::updateIslandContentLeft,
                )
                OverlayDropdownPreference(
                    title = stringResource(R.string.title_hyper_island_right_content),
                    summary = lyricModeScopedSummary(singleSideScope),
                    items = contentOptions,
                    selectedIndex = state.islandContentRight,
                    onSelectedIndexChange = state::updateIslandContentRight,
                )
            }
        }
    }
}

@Composable
private fun WidthAndPaddingCard(state: HyperIslandWorkspaceState) {
    WorkspaceCard {
        SwitchPreference(
            title = stringResource(R.string.title_island_dynamic_width),
            summary = stringResource(R.string.summary_island_dynamic_width),
            checked = state.dynamicWidth,
            onCheckedChange = state::updateDynamicWidth,
        )
        AnimatedVisibility(visible = state.dynamicWidth, enter = SectionEnter, exit = SectionExit) {
            SwitchPreference(
                title = stringResource(R.string.title_island_duet_fixed_length),
                summary = stringResource(R.string.summary_island_duet_fixed_length),
                checked = state.duetFixedLength,
                onCheckedChange = state::updateDuetFixedLength,
            )
        }
        OverlayDropdownPreference(
            title = stringResource(R.string.title_island_side_length_limit),
            items = listOf(
                stringResource(R.string.option_island_side_length_limit_auto),
                stringResource(R.string.option_island_side_length_limit_manual),
            ),
            selectedIndex = sideLengthLimitIndex(state.dynamicLimit),
            onSelectedIndexChange = { state.updateDynamicLimit(isDynamicSideLengthLimit(it)) },
        )
        AnimatedVisibility(visible = !state.dynamicLimit, enter = SectionEnter, exit = SectionExit) {
            BasicComponent(
                title = stringResource(R.string.title_island_side_length),
                summary = stringResource(R.string.summary_island_side_length),
                endActions = {
                    Text(
                        text = if (state.sideLength == IslandSideLength.UNLIMITED) {
                            stringResource(R.string.value_island_side_length_unlimited)
                        } else {
                            stringResource(R.string.format_island_side_length_dp, state.sideLength)
                        },
                        fontSize = MiuixTheme.textStyles.body2.fontSize,
                        color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        modifier = Modifier.clickable { state.showSideLengthDialog = true },
                    )
                },
                bottomAction = {
                    Slider(
                        value = state.sideLength.toFloat(),
                        onValueChange = { state.previewSideLength(it.roundToInt()) },
                        onValueChangeFinished = { state.commitSideLength() },
                        valueRange = IslandSideLength.UNLIMITED.toFloat()..IslandSideLength.MAX.toFloat(),
                    )
                },
            )
        }
        CardOptionBlock(title = stringResource(R.string.title_island_content_padding)) {
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PaddingBox(
                    label = stringResource(R.string.label_island_left_content),
                    value = stringResource(R.string.format_padding_labeled, state.leftPaddingLeft, state.leftPaddingRight),
                    onClick = { state.showLeftPaddingDialog = true },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                PaddingBox(
                    label = stringResource(R.string.label_island_right_content),
                    value = stringResource(R.string.format_padding_labeled, state.rightPaddingLeft, state.rightPaddingRight),
                    onClick = { state.showRightPaddingDialog = true },
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
        }
    }
}

/** 「单侧长度上限」选择列表：第 0 项「跟随时间位置」（动态上限），第 1 项「自定义」。 */
internal fun sideLengthLimitIndex(dynamicLimit: Boolean): Int = if (dynamicLimit) 0 else 1

internal fun isDynamicSideLengthLimit(index: Int): Boolean = index == 0

/** 一侧内容的内边距格：点按弹出内边距输入框。 */
@Composable
private fun PaddingBox(label: String, value: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .squircleClip(12.dp)
            .squircleBackground(color = islandOptionWellColor(), cornerRadius = 12.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = label,
            fontSize = MiuixTheme.textStyles.body2.fontSize,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        Text(
            text = value,
            fontSize = MiuixTheme.textStyles.body1.fontSize,
            fontWeight = FontWeight.Medium,
            color = MiuixTheme.colorScheme.onSurface,
        )
    }
}
