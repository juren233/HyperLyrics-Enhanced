/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.component.preference

import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.juren233.hyperlyricsenhanced.ui.search.settingsAnchor
import top.yukonga.miuix.kmp.basic.DropdownArrowEndAction
import top.yukonga.miuix.kmp.basic.DropdownDefaults
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.popup.OverlayDropdownPopup
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.basic.BasicComponent as MiuixBasicComponent
import top.yukonga.miuix.kmp.preference.ArrowPreference as MiuixArrowPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference as MiuixOverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference as MiuixSwitchPreference
import top.yukonga.miuix.kmp.preference.WindowDropdownPreference as MiuixWindowDropdownPreference
import top.yukonga.miuix.kmp.preference.WindowSpinnerPreference as MiuixWindowSpinnerPreference

/*
 * 设置页用的设置项：外观与行为就是 Miuix 的同名组件，只多挂一个 [settingsAnchor]，
 * 从设置搜索跳过来时能滚到这一项并高亮。设置页一律用这里的，不直接用 Miuix 的。
 */

@Composable
fun SwitchPreference(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    startAction: @Composable (() -> Unit)? = null,
    enabled: Boolean = true,
) = MiuixSwitchPreference(
    checked = checked,
    onCheckedChange = onCheckedChange,
    title = title,
    modifier = modifier.settingsAnchor(title),
    summary = summary,
    startAction = startAction,
    enabled = enabled,
)

@Composable
fun ArrowPreference(
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    endActions: @Composable RowScope.() -> Unit = {},
    onClick: (() -> Unit)? = null,
    holdDownState: Boolean = false,
    enabled: Boolean = true,
) = MiuixArrowPreference(
    title = title,
    modifier = modifier.settingsAnchor(title),
    summary = summary,
    endActions = endActions,
    onClick = onClick,
    holdDownState = holdDownState,
    enabled = enabled,
)

@Composable
fun OverlayDropdownPreference(
    items: List<String>,
    selectedIndex: Int,
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    enabled: Boolean = true,
    onSelectedIndexChange: ((Int) -> Unit)? = null,
) = MiuixOverlayDropdownPreference(
    items = items,
    selectedIndex = selectedIndex,
    title = title,
    modifier = modifier.settingsAnchor(title),
    summary = summary,
    enabled = enabled,
    onSelectedIndexChange = onSelectedIndexChange,
)

@Composable
fun OverlayDropdownPreference(
    entry: DropdownEntry,
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
) = MiuixOverlayDropdownPreference(
    entry = entry,
    title = title,
    modifier = modifier.settingsAnchor(title),
    summary = summary,
)

/**
 * 多选下拉设置项：复用 Miuix 的 [DropdownArrowEndAction] 与 [OverlayDropdownPopup]
 * （`collapseOnSelection = false`、`renderInRootScaffold = true`），支持弹窗内连续勾选/取消并实时更新右侧摘要。
 */
@Composable
fun MultiSelectOverlayDropdownPreference(
    entry: DropdownEntry,
    value: String,
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    enabled: Boolean = true,
) {
    var expanded by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val actionColor = if (enabled) {
        MiuixTheme.colorScheme.onSurfaceVariantActions
    } else {
        MiuixTheme.colorScheme.disabledOnSecondaryVariant
    }
    MiuixBasicComponent(
        modifier = modifier.settingsAnchor(title),
        title = title,
        summary = summary,
        enabled = enabled,
        holdDownState = expanded,
        onClick = if (enabled) {
            {
                expanded = !expanded
                if (expanded) haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
            }
        } else {
            null
        },
        endActions = {
            Text(
                text = value,
                modifier = Modifier
                    .padding(start = 16.dp, end = 8.dp)
                    .weight(1f, fill = false),
                fontSize = MiuixTheme.textStyles.body2.fontSize,
                color = actionColor,
                textAlign = TextAlign.End,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            DropdownArrowEndAction(actionColor = actionColor)
            OverlayDropdownPopup(
                entry = entry,
                show = expanded,
                onDismiss = { expanded = false },
                onDismissFinished = {},
                maxHeight = null,
                dropdownColors = DropdownDefaults.dropdownColors(),
                renderInRootScaffold = true,
                collapseOnSelection = false,
            )
        },
    )
}

@Composable
fun WindowDropdownPreference(
    items: List<String>,
    selectedIndex: Int,
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = null,
    onSelectedIndexChange: ((Int) -> Unit)? = null,
) = MiuixWindowDropdownPreference(
    items = items,
    selectedIndex = selectedIndex,
    title = title,
    modifier = modifier.settingsAnchor(title),
    summary = summary,
    onSelectedIndexChange = onSelectedIndexChange,
)

@Composable
fun WindowSpinnerPreference(
    items: List<DropdownItem>,
    selectedIndex: Int,
    title: String,
    modifier: Modifier = Modifier,
    onSelectedIndexChange: ((Int) -> Unit)? = null,
) = MiuixWindowSpinnerPreference(
    items = items,
    selectedIndex = selectedIndex,
    title = title,
    modifier = modifier.settingsAnchor(title),
    onSelectedIndexChange = onSelectedIndexChange,
)

/** 标题 + 副标题 + 右侧内容 / 底部内容（滑块等）的设置项。 */
@Composable
fun BasicComponent(
    modifier: Modifier = Modifier,
    title: String? = null,
    summary: String? = null,
    endActions: @Composable (RowScope.() -> Unit)? = null,
    bottomAction: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    holdDownState: Boolean = false,
) = MiuixBasicComponent(
    modifier = modifier.settingsAnchor(title),
    title = title,
    summary = summary,
    endActions = endActions,
    bottomAction = bottomAction,
    onClick = onClick,
    holdDownState = holdDownState,
)

/** 歌词模糊自定义范围展示文案（Apple Music 与全屏 Standby 共用格式）。 */
internal fun formatLyricsBlurRangeText(
    minRadius: Float,
    maxRadius: Float,
    unit: String,
): String = "${minRadius.displayValue()}–${maxRadius.displayValue()} $unit"

private fun Float.displayValue(): String =
    if (this % 1f == 0f) toInt().toString() else toString()

/** 歌词模糊自定义范围展示值（Apple Music 与全屏 Standby 共用格式）。 */
@Composable
fun LyricsBlurRangeValue(
    minRadius: Float,
    maxRadius: Float,
    unit: String,
) {
    Text(
        text = formatLyricsBlurRangeText(minRadius, maxRadius, unit),
        fontSize = MiuixTheme.textStyles.body2.fontSize,
        color = MiuixTheme.colorScheme.onSurfaceVariantActions,
    )
}
