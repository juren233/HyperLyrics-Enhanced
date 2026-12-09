package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.display

import com.juren233.hyperlyricsenhanced.common.LyricModeUsage
import com.juren233.hyperlyricsenhanced.ui.component.lyricModeScopedSummary
import com.juren233.hyperlyricsenhanced.ui.component.SectionEnter
import com.juren233.hyperlyricsenhanced.ui.component.SectionExit
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.IslandFontWeightMode
import com.juren233.hyperlyricsenhanced.ui.component.CustomFontColorPreview
import com.juren233.hyperlyricsenhanced.ui.component.preference.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import com.juren233.hyperlyricsenhanced.ui.component.preference.ArrowPreference
import com.juren233.hyperlyricsenhanced.ui.component.preference.OverlayDropdownPreference
import com.juren233.hyperlyricsenhanced.ui.component.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

fun LazyListScope.lyricDisplaySections(
    textSize: Int,
    onTextSizeClick: () -> Unit,
    textSizeRatio: Float,
    onTextSizeRatioClick: () -> Unit,
    fadingEdge: Int,
    onFadingEdgeClick: () -> Unit,
    fontColorMode: Int,
    onFontColorModeChange: (Int) -> Unit,
    customFontColor: Int,
    onCustomFontColorClick: () -> Unit,
    customFontPath: String,
    onFontPathClick: () -> Unit,
    fontWeight: Int,
    fontWeightMode: Int,
    onFontWeightModeChange: (Int) -> Unit,
    onFontWeightClick: () -> Unit,
    fontItalic: Boolean,
    onFontItalicChange: (Boolean) -> Unit,
    narrowLatinFont: Boolean,
    onNarrowLatinFontChange: (Boolean) -> Unit,
    leftLyricPosition: Int,
    onLeftLyricPositionChange: (Int) -> Unit,
    rightLyricPosition: Int,
    onRightLyricPositionChange: (Int) -> Unit,
    centerGroupVocals: Boolean,
    onCenterGroupVocalsChange: (Boolean) -> Unit,
    /** 为 null 时不显示；只对一个方向生效时副标题标出方向。 */
    centerGroupVocalsScope: LyricModeUsage.Scope?,
    sideLyricPositionScope: LyricModeUsage.Scope?,
    sideLyricPositionsNonScrollingOnly: Boolean
) {
    item(key = "lyric_display") {
        Column {
            SmallTitle(text = stringResource(id = R.string.title_lyric_display_size_align))
            Card(modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp).fillMaxWidth()) {
                Column {
                    ArrowPreference(
                        title = stringResource(id = R.string.title_size),
                        endActions = {
                            Text(
                                "$textSize",
                                fontSize = MiuixTheme.textStyles.body2.fontSize,
                                color = MiuixTheme.colorScheme.onSurfaceVariantActions
                            )
                        },
                        onClick = onTextSizeClick
                    )
                    ArrowPreference(
                        title = stringResource(id = R.string.title_text_size_ratio),
                        endActions = {
                            Text(
                                stringResource(id = R.string.format_percent, (textSizeRatio * 100).toInt()),
                                fontSize = MiuixTheme.textStyles.body2.fontSize,
                                color = MiuixTheme.colorScheme.onSurfaceVariantActions
                            )
                        },
                        onClick = onTextSizeRatioClick
                    )
                    ArrowPreference(
                        title = stringResource(id = R.string.title_fading_edge),
                        endActions = {
                            Text(
                                "$fadingEdge",
                                fontSize = MiuixTheme.textStyles.body2.fontSize,
                                color = MiuixTheme.colorScheme.onSurfaceVariantActions
                            )
                        },
                        onClick = onFadingEdgeClick
                    )
                    val positionOptions = listOf(
                        stringResource(id = R.string.option_lyric_position_default),
                        stringResource(id = R.string.option_lyric_position_center),
                        stringResource(id = R.string.option_lyric_position_right),
                    )
                    AnimatedVisibility(
                        visible = sideLyricPositionScope != null,
                        enter = SectionEnter,
                        exit = SectionExit,
                    ) {
                        Column {
                            val positionSummary = lyricModeScopedSummary(
                                sideLyricPositionScope,
                                if (sideLyricPositionsNonScrollingOnly) {
                                    stringResource(R.string.summary_lyric_position_non_scrolling)
                                } else null,
                            )
                            OverlayDropdownPreference(
                                title = stringResource(id = R.string.title_left_lyric_position),
                                summary = positionSummary,
                                items = positionOptions,
                                selectedIndex = leftLyricPosition.coerceIn(0, positionOptions.lastIndex),
                                onSelectedIndexChange = onLeftLyricPositionChange
                            )
                            OverlayDropdownPreference(
                                title = stringResource(id = R.string.title_right_lyric_position),
                                summary = positionSummary,
                                items = positionOptions,
                                selectedIndex = rightLyricPosition.coerceIn(0, positionOptions.lastIndex),
                                onSelectedIndexChange = onRightLyricPositionChange
                            )
                        }
                    }
                    AnimatedVisibility(visible = centerGroupVocalsScope != null, enter = SectionEnter, exit = SectionExit) {
                        SwitchPreference(
                            title = stringResource(id = R.string.title_center_group_vocals),
                            summary = lyricModeScopedSummary(centerGroupVocalsScope),
                            checked = centerGroupVocals,
                            onCheckedChange = onCenterGroupVocalsChange
                        )
                    }
                }
            }
            SmallTitle(text = stringResource(id = R.string.title_lyric_display_color))
            Card(modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp).fillMaxWidth()) {
                Column {
                    val fontColorOptions = listOf(
                        stringResource(id = R.string.option_font_color_default),
                        stringResource(id = R.string.option_font_color_monet),
                        stringResource(id = R.string.option_font_color_cover),
                        stringResource(id = R.string.option_font_color_cover_gradient),
                        stringResource(id = R.string.option_font_color_status_bar),
                        stringResource(id = R.string.option_font_color_custom),
                    )
                    OverlayDropdownPreference(
                        title = stringResource(id = R.string.title_font_color),
                        items = fontColorOptions,
                        selectedIndex = fontColorMode.coerceIn(0, fontColorOptions.lastIndex),
                        onSelectedIndexChange = onFontColorModeChange
                    )
                    AnimatedVisibility(
                        visible = fontColorMode == FONT_COLOR_MODE_CUSTOM,
                        enter = SectionEnter,
                        exit = SectionExit,
                    ) {
                        BasicComponent(
                            title = stringResource(R.string.title_custom_font_color),
                            onClick = onCustomFontColorClick,
                            endActions = {
                                CustomFontColorPreview(color = customFontColor)
                            },
                        )
                    }
                }
            }
            SmallTitle(text = stringResource(id = R.string.title_lyric_display_font_style))
            Card(modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp).fillMaxWidth()) {
                Column {
                    SwitchPreference(
                        title = stringResource(id = R.string.title_narrow_latin_font),
                        checked = narrowLatinFont,
                        onCheckedChange = onNarrowLatinFontChange
                    )
                    ArrowPreference(
                        title = stringResource(id = R.string.title_custom_font),
                        endActions = {
                            Text(
                                customFontPath.ifEmpty { stringResource(id = R.string.summary_default_font) },
                                fontSize = MiuixTheme.textStyles.body2.fontSize,
                                color = MiuixTheme.colorScheme.onSurfaceVariantActions
                            )
                        },
                        onClick = onFontPathClick
                    )
                    OverlayDropdownPreference(
                        title = stringResource(id = R.string.title_font_weight),
                        items = listOf(
                            stringResource(R.string.option_font_weight_system),
                            stringResource(R.string.option_font_weight_custom),
                        ),
                        selectedIndex = fontWeightMode,
                        onSelectedIndexChange = onFontWeightModeChange,
                    )
                    AnimatedVisibility(
                        visible = fontWeightMode == IslandFontWeightMode.CUSTOM,
                        enter = SectionEnter,
                        exit = SectionExit,
                    ) {
                        ArrowPreference(
                            title = stringResource(R.string.title_custom_font_weight),
                            endActions = {
                                Text(
                                    fontWeight.toString(),
                                    fontSize = MiuixTheme.textStyles.body2.fontSize,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                )
                            },
                            onClick = onFontWeightClick,
                        )
                    }
                    SwitchPreference(
                        title = stringResource(id = R.string.title_italic),
                        checked = fontItalic,
                        onCheckedChange = onFontItalicChange
                    )
                }
            }
        }
    }
}
