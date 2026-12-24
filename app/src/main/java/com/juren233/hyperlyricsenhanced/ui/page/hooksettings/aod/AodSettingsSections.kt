/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.aod

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.lyric.AppleLyricsBlurPolicy
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyClockPolicy
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyNoLyricPolicy
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyNotificationPolicy
import com.juren233.hyperlyricsenhanced.ui.component.SectionEnter
import com.juren233.hyperlyricsenhanced.ui.component.SectionExit
import com.juren233.hyperlyricsenhanced.ui.navigation.LocalNavigator
import com.juren233.hyperlyricsenhanced.ui.navigation.Route
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.CardOptionBlock
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.VisualOptionGrid
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.WorkspaceCard
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import com.juren233.hyperlyricsenhanced.ui.component.preference.ArrowPreference
import com.juren233.hyperlyricsenhanced.ui.component.preference.BasicComponent
import com.juren233.hyperlyricsenhanced.ui.component.preference.LyricsBlurRangeValue
import com.juren233.hyperlyricsenhanced.ui.component.preference.MultiSelectOverlayDropdownPreference
import com.juren233.hyperlyricsenhanced.ui.component.preference.OverlayDropdownPreference
import com.juren233.hyperlyricsenhanced.ui.component.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 改字号、歌曲信息字号的弹窗入口：由页面持有弹窗状态。 */
internal class AodTextSizeActions(
    val onMainClick: () -> Unit,
    val onBackingClick: () -> Unit,
    val onTranslationClick: () -> Unit,
    val onSongInfoClick: () -> Unit,
)

/** 设置页的标签。「动态效果」排第一，后续动效类功能都放这里；「歌曲信息」只有自定义 AOD 有。 */
internal enum class AodSettingsTab(@StringRes val label: Int) {
    EFFECTS(R.string.title_aod_dynamic_effects),
    LYRICS(R.string.tab_aod_lyrics),
    SONG_INFO(R.string.title_aod_song_info),
    PLAYBACK(R.string.tab_aod_playback),
}

internal val AodSettingsSpec.tabs: List<AodSettingsTab>
    get() = AodSettingsTab.entries.filter {
        when (it) {
            AodSettingsTab.SONG_INFO -> hasSongInfo
            AodSettingsTab.EFFECTS -> hasDynamicEffects
            else -> true
        }
    }

/**
 * 一个标签页的内容：
 * 动态效果 → 歌词（显示哪些行、字号、对唱）→ 歌曲信息（仅自定义 AOD）→ 播放（暂停与切歌）。
 * 依赖上一项的子项在上一项打开时才展开。
 */
internal fun LazyListScope.aodSettingsTabContent(
    tab: AodSettingsTab,
    state: AodSettingsState,
    textSizeActions: AodTextSizeActions,
    onSongInfoDisplayStyleSelected: (Int) -> Unit,
    onStandbyBlurValuesClick: () -> Unit = {},
) {
    when (tab) {
        AodSettingsTab.EFFECTS -> {
            if (state.spec.hasStyleSelector) {
                item(key = "aod_style_title") {
                    SmallTitle(text = stringResource(R.string.title_lock_screen_aod_style))
                }
                item(key = "aod_style") {
                    AodStyleCard(state)
                }
                item(key = "aod_standby_interface_group") {
                    AnimatedVisibility(
                        visible = state.isStandbyStyle,
                        enter = SectionEnter,
                        exit = SectionExit,
                    ) {
                        Column {
                            SmallTitle(text = stringResource(R.string.title_aod_standby_section_interface))
                            AodStandbyOrientationCard(state)
                            AodStandbyAnimatedCoverCard(state)
                            AodStandbyLockScreenTriggerCard(state)
                            AodStandbyInterfaceCard(state)
                            AodStandbyNotificationCard(state)
                        }
                    }
                }
            }
            item(key = "aod_effects_group") {
                Column {
                    SmallTitle(text = stringResource(R.string.title_aod_section_lyric_motion))
                    AodDynamicEffectsCard(state)
                    AnimatedVisibility(
                        visible = state.isStandbyStyle && state.standbyWordSyncEffect,
                        enter = SectionEnter,
                        exit = SectionExit,
                    ) {
                        WorkspaceCard {
                            SwitchPreference(
                                title = stringResource(R.string.title_aod_standby_word_highlight_hdr),
                                summary = stringResource(R.string.summary_aod_standby_word_highlight_hdr),
                                checked = state.standbyWordHighlightHdr,
                                onCheckedChange = state::updateStandbyWordHighlightHdr,
                            )
                        }
                    }
                    if (state.isStandbyStyle) {
                        WorkspaceCard {
                            SwitchPreference(
                                title = stringResource(R.string.title_aod_standby_burn_in_protection),
                                summary = stringResource(R.string.summary_aod_standby_burn_in_protection),
                                checked = state.standbyBurnInProtection,
                                onCheckedChange = state::updateStandbyBurnInProtection,
                            )
                        }
                    }
                }
            }
        }
        AodSettingsTab.LYRICS -> {
            item(key = "aod_content_title") {
                SmallTitle(text = stringResource(R.string.title_aod_section_content))
            }
            item(key = "aod_content") {
                AodContentCard(state)
            }
            if (state.spec.hasStyleSelector) {
                item(key = "aod_standby_no_lyric") {
                    AnimatedVisibility(
                        visible = state.isStandbyStyle,
                        enter = SectionEnter,
                        exit = SectionExit,
                    ) {
                        AodStandbyNoLyricCard(state)
                    }
                }
            }
            item(key = "aod_text_size_title") {
                SmallTitle(text = stringResource(R.string.title_aod_section_text_size))
            }
            item(key = "aod_text_size") {
                AodTextSizeCard(state, textSizeActions)
            }
            if (state.spec.hasStyleSelector) {
                item(key = "aod_standby_blur") {
                    AnimatedVisibility(
                        visible = state.isStandbyStyle,
                        enter = SectionEnter,
                        exit = SectionExit,
                    ) {
                        AodStandbyBlurCard(
                            state = state,
                            onBlurValuesClick = onStandbyBlurValuesClick,
                        )
                    }
                }
            }
            item(key = "aod_duet_title") {
                SmallTitle(text = stringResource(R.string.title_aod_section_duet))
            }
            item(key = "aod_duet") {
                AodDuetCard(state)
            }
        }
        AodSettingsTab.SONG_INFO -> aodSongInfoGroups(
            state = state,
            onTextSizeClick = textSizeActions.onSongInfoClick,
            onDisplayStyleSelected = onSongInfoDisplayStyleSelected,
        )
        AodSettingsTab.PLAYBACK -> {
            item(key = "aod_playback_title") {
                SmallTitle(text = stringResource(R.string.title_aod_section_playback))
            }
            item(key = "aod_playback") {
                AodPlaybackCard(state)
            }
        }
    }
}

@Composable
private fun AodContentCard(state: AodSettingsState) {
    WorkspaceCard {
        OverlayDropdownPreference(
            title = stringResource(R.string.title_translation_pronunciation_display),
            items = listOf(
                stringResource(R.string.option_translation_pronunciation_off),
                stringResource(R.string.option_translation_pronunciation_translation),
                stringResource(R.string.option_translation_pronunciation_pronunciation),
            ),
            selectedIndex = state.translationDisplayMode,
            onSelectedIndexChange = state::updateTranslationDisplayMode,
        )
        // 翻译/发音关闭时这两项都不起作用，跟着收起。
        AnimatedVisibility(visible = state.translationDisplayed, enter = SectionEnter, exit = SectionExit) {
            Column {
                SwitchPreference(
                    title = stringResource(R.string.title_translation_pronunciation_fallback),
                    checked = state.translationFallback,
                    onCheckedChange = state::updateTranslationFallback,
                )
                SwitchPreference(
                    title = stringResource(R.string.title_swap_translation),
                    checked = state.swapTranslation,
                    onCheckedChange = state::updateSwapTranslation,
                )
            }
        }
        AnimatedVisibility(
            visible = !state.isStandbyStyle,
            enter = SectionEnter,
            exit = SectionExit,
        ) {
            Column {
                SwitchPreference(
                    title = stringResource(R.string.title_next_lyric_line),
                    summary = stringResource(R.string.summary_aod_show_next_lyric),
                    checked = state.showNextLyric,
                    onCheckedChange = state::updateShowNextLyric,
                )
                AnimatedVisibility(visible = state.showNextLyric, enter = SectionEnter, exit = SectionExit) {
                    OverlayDropdownPreference(
                        title = stringResource(R.string.title_aod_next_lyric_style),
                        items = listOf(
                            stringResource(R.string.option_aod_next_lyric_backing),
                            stringResource(R.string.option_aod_next_lyric_translation),
                        ),
                        selectedIndex = state.nextLyricStyle,
                        onSelectedIndexChange = state::updateNextLyricStyle,
                    )
                }
            }
        }
        AnimatedVisibility(
            visible = !state.isStandbyStyle,
            enter = SectionEnter,
            exit = SectionExit,
        ) {
            SwitchPreference(
                title = stringResource(R.string.title_aod_hide_pure_music_placeholder),
                checked = state.hidePureMusicPlaceholder,
                onCheckedChange = state::updateHidePureMusicPlaceholder,
            )
        }
    }
}

@Composable
private fun AodStandbyNoLyricCard(state: AodSettingsState) {
    WorkspaceCard {
        OverlayDropdownPreference(
            title = stringResource(R.string.title_aod_standby_no_lyric_style),
            items = listOf(
                stringResource(R.string.option_aod_standby_no_lyric_minimal),
                stringResource(R.string.option_aod_standby_no_lyric_exit),
            ),
            selectedIndex = state.standbyNoLyricStyle,
            onSelectedIndexChange = state::updateStandbyNoLyricStyle,
        )
        AnimatedVisibility(
            visible = state.standbyNoLyricStyle == RootConstants.STANDBY_NO_LYRIC_STYLE_MINIMAL,
            enter = SectionEnter,
            exit = SectionExit,
        ) {
            val widgetOptions = listOf(
                RootConstants.STANDBY_NO_LYRIC_WIDGET_NONE to
                    stringResource(R.string.option_aod_standby_no_lyric_widget_none),
                RootConstants.STANDBY_NO_LYRIC_WIDGET_AUDIO_RHYTHM to
                    stringResource(R.string.title_audio_rhythm),
                RootConstants.STANDBY_NO_LYRIC_WIDGET_PROGRESS_BAR to
                    stringResource(R.string.option_aod_standby_no_lyric_widget_progress_bar),
                RootConstants.STANDBY_NO_LYRIC_WIDGET_NOTIFICATION_ICONS to
                    stringResource(R.string.option_aod_standby_no_lyric_widget_notification_icons),
            )
            val activeLocale = StandbyClockPolicy.resolveLocale(
                LocalConfiguration.current.locales.takeIf { !it.isEmpty }?.get(0),
            )
            val separator = if (StandbyClockPolicy.isChineseLocale(activeLocale)) "、" else ", "
            val selectedLabels = widgetOptions.mapNotNull { (flag, label) ->
                val selected = if (flag == RootConstants.STANDBY_NO_LYRIC_WIDGET_NONE) {
                    StandbyNoLyricPolicy.isWidgetNone(state.standbyNoLyricWidgets)
                } else {
                    (state.standbyNoLyricWidgets and flag) != 0
                }
                if (selected) label else null
            }
            MultiSelectOverlayDropdownPreference(
                title = stringResource(R.string.title_aod_standby_no_lyric_widgets),
                value = selectedLabels.joinToString(separator),
                entry = DropdownEntry(
                    items = widgetOptions.map { (flag, label) ->
                        val selected = if (flag == RootConstants.STANDBY_NO_LYRIC_WIDGET_NONE) {
                            StandbyNoLyricPolicy.isWidgetNone(state.standbyNoLyricWidgets)
                        } else {
                            (state.standbyNoLyricWidgets and flag) != 0
                        }
                        DropdownItem(
                            text = label,
                            selected = selected,
                            onClick = { state.toggleStandbyNoLyricWidgetFlag(flag) },
                        )
                    },
                ),
            )
        }
    }
}

private fun LazyListScope.aodSongInfoGroups(
    state: AodSettingsState,
    onTextSizeClick: () -> Unit,
    onDisplayStyleSelected: (Int) -> Unit,
) {
    item(key = "aod_song_info_style_title") {
        SmallTitle(text = stringResource(R.string.title_aod_song_info_display_style))
    }
    item(key = "aod_song_info_style") {
        AodSongInfoStyleCard(state, onDisplayStyleSelected)
    }
    // 不显示歌曲信息时，下面这组都不起作用，整组收起。
    item(key = "aod_song_info_layout") {
        AnimatedVisibility(
            visible = state.songInfoDisplayStyle != RootConstants.AOD_SONG_INFO_DISPLAY_STYLE_NONE,
            enter = SectionEnter,
            exit = SectionExit,
        ) {
            AodSongInfoLayoutSection(state, onTextSizeClick)
        }
    }
}

@Composable
private fun AodSongInfoStyleCard(
    state: AodSettingsState,
    onDisplayStyleSelected: (Int) -> Unit,
) {
    WorkspaceCard {
        CardOptionBlock(searchTitle = stringResource(R.string.title_aod_song_info_display_style)) {
            VisualOptionGrid(
                values = listOf(
                    RootConstants.AOD_SONG_INFO_DISPLAY_STYLE_NONE,
                    RootConstants.AOD_SONG_INFO_DISPLAY_STYLE_FOCUS_NOTIFICATION,
                    RootConstants.AOD_SONG_INFO_DISPLAY_STYLE_TEXT_EMBEDDED,
                ),
                labels = listOf(
                    stringResource(R.string.option_aod_song_info_none),
                    stringResource(R.string.option_aod_song_info_focus_notification),
                    stringResource(R.string.option_aod_song_info_text_embedded),
                ),
                selected = state.songInfoDisplayStyle,
                onSelect = {
                    state.updateSongInfoDisplayStyle(it)
                    onDisplayStyleSelected(it)
                },
            ) { AodSongInfoStyleGlyph(it) }
            // 焦点通知样式要先完成系统侧设置，选中时在宫格下方提示。
            AnimatedVisibility(
                visible = state.songInfoDisplayStyle == RootConstants.AOD_SONG_INFO_DISPLAY_STYLE_FOCUS_NOTIFICATION,
                enter = SectionEnter,
                exit = SectionExit,
            ) {
                Text(
                    text = stringResource(R.string.summary_aod_song_info_focus_notification),
                    fontSize = MiuixTheme.textStyles.body2.fontSize,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun AodSongInfoLayoutSection(
    state: AodSettingsState,
    onTextSizeClick: () -> Unit,
) {
    val positions = listOf(
        RootConstants.AOD_SONG_INFO_POSITION_LEFT,
        RootConstants.AOD_SONG_INFO_POSITION_CENTER,
        RootConstants.AOD_SONG_INFO_POSITION_RIGHT,
    )
    Column {
        SmallTitle(text = stringResource(R.string.title_aod_song_info_layout))
        WorkspaceCard {
            OverlayDropdownPreference(
                title = stringResource(R.string.title_aod_song_info_format),
                items = listOf(
                    stringResource(R.string.option_aod_song_info_title),
                    stringResource(R.string.option_aod_song_info_title_artist),
                    stringResource(R.string.option_aod_song_info_artist_title),
                ),
                selectedIndex = state.songInfoFormat - RootConstants.AOD_SONG_INFO_FORMAT_TITLE,
                onSelectedIndexChange = {
                    state.updateSongInfoFormat(it + RootConstants.AOD_SONG_INFO_FORMAT_TITLE)
                },
            )
            // 字号、位置、音乐图标只作用于文本嵌入样式；焦点通知由系统排版。
            AnimatedVisibility(
                visible = state.songInfoDisplayStyle == RootConstants.AOD_SONG_INFO_DISPLAY_STYLE_TEXT_EMBEDDED,
                enter = SectionEnter,
                exit = SectionExit,
            ) {
                Column {
                    ArrowPreference(
                        title = stringResource(R.string.title_aod_song_info_text_size),
                        endActions = { AodTextSizeValue(value = state.songInfoTextSize) },
                        onClick = onTextSizeClick,
                    )
                    SwitchPreference(
                        title = stringResource(R.string.title_aod_song_info_icon),
                        checked = state.showSongInfoIcon,
                        onCheckedChange = state::updateShowSongInfoIcon,
                    )
                    CardOptionBlock(title = stringResource(R.string.title_aod_song_info_position)) {
                        VisualOptionGrid(
                            values = positions,
                            labels = listOf(
                                stringResource(R.string.option_aod_song_info_position_left),
                                stringResource(R.string.option_aod_song_info_position_center),
                                stringResource(R.string.option_aod_song_info_position_right),
                            ),
                            selected = state.songInfoPosition,
                            onSelect = state::updateSongInfoPosition,
                        ) { AodAlignmentGlyph(position = it, songInfo = true) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AodTextSizeCard(state: AodSettingsState, actions: AodTextSizeActions) {
    WorkspaceCard {
        ArrowPreference(
            title = stringResource(R.string.title_aod_main_text_size),
            endActions = { AodTextSizeValue(value = state.mainTextSize) },
            onClick = actions.onMainClick,
        )
        ArrowPreference(
            title = stringResource(R.string.title_aod_backing_text_size),
            endActions = { AodTextSizeValue(value = state.backingTextSize) },
            onClick = actions.onBackingClick,
        )
        ArrowPreference(
            title = stringResource(R.string.title_aod_translation_text_size),
            endActions = { AodTextSizeValue(value = state.translationTextSize) },
            onClick = actions.onTranslationClick,
        )
    }
}

@Composable
private fun AodDuetCard(state: AodSettingsState) {
    WorkspaceCard {
        SwitchPreference(
            title = stringResource(R.string.title_aod_duet_lyrics),
            summary = stringResource(R.string.summary_aod_duet_lyrics),
            checked = state.duetLyrics,
            onCheckedChange = state::updateDuetLyrics,
        )
        AnimatedVisibility(visible = state.duetLyrics, enter = SectionEnter, exit = SectionExit) {
            Column {
                AnimatedVisibility(
                    visible = !state.isStandbyStyle,
                    enter = SectionEnter,
                    exit = SectionExit,
                ) {
                    SwitchPreference(
                        title = stringResource(R.string.title_aod_center_non_duet_song),
                        checked = state.centerNonDuetSong,
                        onCheckedChange = state::updateCenterNonDuetSong,
                    )
                }
                SwitchPreference(
                    title = stringResource(R.string.title_center_group_vocals),
                    checked = state.centerGroupVocals,
                    onCheckedChange = state::updateCenterGroupVocals,
                )
            }
        }
    }
}

@Composable
private fun AodStyleCard(state: AodSettingsState) {
    WorkspaceCard {
        CardOptionBlock(searchTitle = stringResource(R.string.title_lock_screen_aod_style)) {
            VisualOptionGrid(
                values = listOf(
                    RootConstants.LOCK_SCREEN_AOD_STYLE_CARD,
                    RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
                ),
                labels = listOf(
                    stringResource(R.string.option_lock_screen_aod_style_card),
                    stringResource(R.string.option_lock_screen_aod_style_standby),
                ),
                selected = state.aodStyle,
                onSelect = state::updateAodStyle,
            ) { AodLockScreenStyleGlyph(it) }
        }
    }
}

@Composable
private fun AodStandbyOrientationCard(state: AodSettingsState) {
    WorkspaceCard {
        OverlayDropdownPreference(
            title = stringResource(R.string.title_aod_standby_orientation),
            items = listOf(
                stringResource(R.string.option_aod_standby_orientation_auto),
                stringResource(R.string.option_aod_standby_orientation_portrait),
                stringResource(R.string.option_aod_standby_orientation_landscape),
            ),
            selectedIndex = state.standbyOrientationMode,
            onSelectedIndexChange = state::updateStandbyOrientationMode,
        )
    }
}

@Composable
private fun AodStandbyAnimatedCoverCard(state: AodSettingsState) {
    WorkspaceCard {
        OverlayDropdownPreference(
            title = stringResource(R.string.title_aod_standby_animated_cover),
            summary = stringResource(R.string.summary_aod_standby_animated_cover),
            entry = DropdownEntry(
                items = listOf(
                    DropdownItem(
                        text = stringResource(R.string.option_aod_standby_animated_cover_off),
                        selected = state.standbyAnimatedCoverMode == RootConstants.AOD_STANDBY_ANIMATED_COVER_OFF,
                        onClick = {
                            state.updateStandbyAnimatedCoverMode(RootConstants.AOD_STANDBY_ANIMATED_COVER_OFF)
                        },
                    ),
                    DropdownItem(
                        text = stringResource(R.string.option_aod_standby_animated_cover_on),
                        selected = state.standbyAnimatedCoverMode == RootConstants.AOD_STANDBY_ANIMATED_COVER_ON,
                        onClick = {
                            state.updateStandbyAnimatedCoverMode(RootConstants.AOD_STANDBY_ANIMATED_COVER_ON)
                        },
                    ),
                    DropdownItem(
                        text = stringResource(R.string.option_aod_standby_animated_cover_always),
                        selected = state.standbyAnimatedCoverMode == RootConstants.AOD_STANDBY_ANIMATED_COVER_ALWAYS,
                        summary = stringResource(R.string.summary_aod_standby_animated_cover_always),
                        onClick = {
                            state.updateStandbyAnimatedCoverMode(RootConstants.AOD_STANDBY_ANIMATED_COVER_ALWAYS)
                        },
                    ),
                ),
            ),
        )
    }
}

@Composable
private fun AodStandbyLockScreenTriggerCard(state: AodSettingsState) {
    WorkspaceCard {
        SwitchPreference(
            title = stringResource(R.string.title_aod_standby_lock_screen_cover_tap),
            checked = state.standbyLockScreenCoverTap,
            onCheckedChange = state::updateStandbyLockScreenCoverTap,
        )
        AnimatedVisibility(
            visible = state.standbyLockScreenCoverTap,
            enter = SectionEnter,
            exit = SectionExit,
        ) {
            Column {
                SwitchPreference(
                    title = stringResource(R.string.title_aod_standby_prevent_screen_off),
                    checked = state.standbyPreventScreenOff,
                    onCheckedChange = state::updateStandbyPreventScreenOff,
                )
                OverlayDropdownPreference(
                    title = stringResource(R.string.title_aod_standby_manual_exit_mode),
                    items = listOf(
                        stringResource(R.string.option_aod_standby_manual_exit_cover_tap),
                        stringResource(R.string.option_aod_standby_manual_exit_any_tap),
                        stringResource(R.string.option_aod_standby_manual_exit_double_tap),
                    ),
                    selectedIndex = state.standbyManualExitMode,
                    onSelectedIndexChange = state::updateStandbyManualExitMode,
                )
            }
        }
    }
}

@Composable
private fun AodStandbyInterfaceCard(state: AodSettingsState) {
    WorkspaceCard {
        OverlayDropdownPreference(
            title = stringResource(R.string.title_aod_standby_clock_mode),
            items = listOf(
                stringResource(R.string.option_aod_standby_clock_off),
                stringResource(R.string.option_aod_standby_clock_system),
                stringResource(R.string.option_aod_standby_clock_12h),
                stringResource(R.string.option_aod_standby_clock_24h),
            ),
            selectedIndex = state.standbyClockMode,
            onSelectedIndexChange = state::updateStandbyClockMode,
        )
        AnimatedVisibility(
            visible = StandbyClockPolicy.isClockEnabled(state.standbyClockMode),
            enter = SectionEnter,
            exit = SectionExit,
        ) {
            Column {
                SwitchPreference(
                    title = stringResource(R.string.title_aod_standby_clock_show_seconds),
                    checked = state.standbyClockShowSeconds,
                    onCheckedChange = state::updateStandbyClockShowSeconds,
                )
                val extraOptions = listOf(
                    RootConstants.STANDBY_CLOCK_EXTRA_DATE to
                        stringResource(R.string.option_aod_standby_clock_extra_date),
                    RootConstants.STANDBY_CLOCK_EXTRA_MONTH_DAY to
                        stringResource(R.string.option_aod_standby_clock_extra_month_day),
                    RootConstants.STANDBY_CLOCK_EXTRA_LUNAR to
                        stringResource(R.string.option_aod_standby_clock_extra_lunar),
                    RootConstants.STANDBY_CLOCK_EXTRA_WEEKDAY to
                        stringResource(R.string.option_aod_standby_clock_extra_weekday),
                )
                val activeLocale = StandbyClockPolicy.resolveLocale(
                    LocalConfiguration.current.locales.takeIf { !it.isEmpty }?.get(0),
                )
                val separator = if (StandbyClockPolicy.isChineseLocale(activeLocale)) "、" else ", "
                val selectedLabels = extraOptions.mapNotNull { (flag, label) ->
                    if ((state.standbyClockExtraFlags and flag) != 0) label else null
                }
                val summaryValue = if (selectedLabels.isEmpty()) {
                    stringResource(R.string.option_aod_standby_clock_off)
                } else {
                    selectedLabels.joinToString(separator)
                }
                MultiSelectOverlayDropdownPreference(
                    title = stringResource(R.string.title_aod_standby_clock_extra_display),
                    value = summaryValue,
                    entry = DropdownEntry(
                        items = extraOptions.map { (flag, label) ->
                            DropdownItem(
                                text = label,
                                selected = (state.standbyClockExtraFlags and flag) != 0,
                                onClick = { state.toggleStandbyClockExtraFlag(flag) },
                            )
                        },
                    ),
                )
            }
        }
    }
}

@Composable
private fun AodStandbyNotificationCard(state: AodSettingsState) {
    val navigator = LocalNavigator.current
    WorkspaceCard {
        OverlayDropdownPreference(
            title = stringResource(R.string.title_aod_standby_notification_mode),
            items = listOf(
                stringResource(R.string.option_aod_standby_notification_off),
                stringResource(R.string.option_aod_standby_notification_icon_and_app),
                stringResource(R.string.option_aod_standby_notification_content),
            ),
            selectedIndex = state.standbyNotificationMode,
            onSelectedIndexChange = state::updateStandbyNotificationMode,
        )
        AnimatedVisibility(
            visible = StandbyNotificationPolicy.isEnabled(state.standbyNotificationMode),
            enter = SectionEnter,
            exit = SectionExit,
        ) {
            Column {
                val whitelistCount = state.standbyNotificationWhitelist.size
                val whitelistValue = if (whitelistCount == 0) {
                    stringResource(R.string.value_aod_standby_notification_whitelist_none)
                } else {
                    stringResource(R.string.format_aod_standby_notification_whitelist_count, whitelistCount)
                }
                ArrowPreference(
                    title = stringResource(R.string.title_aod_standby_notification_whitelist),
                    endActions = {
                        Text(
                            text = whitelistValue,
                            fontSize = MiuixTheme.textStyles.body2.fontSize,
                            color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                        )
                    },
                    onClick = { navigator.navigate(Route.StandbyNotificationWhitelist) },
                )
                BasicComponent(
                    title = stringResource(R.string.title_aod_standby_notification_preview),
                    onClick = state::triggerStandbyNotificationPreview,
                )
            }
        }
    }
}

@Composable
private fun AodDynamicEffectsCard(state: AodSettingsState) {
    WorkspaceCard {
        if (state.spec.wordSyncEffectKey != null) {
            SwitchPreference(
                title = stringResource(R.string.title_aod_word_sync_effect),
                summary = stringResource(R.string.summary_aod_word_sync_effect),
                checked = if (state.isStandbyStyle) state.standbyWordSyncEffect else state.wordSyncEffect,
                onCheckedChange = if (state.isStandbyStyle) state::updateStandbyWordSyncEffect else state::updateWordSyncEffect,
            )
        }
        if (state.spec.interludeDotsKey != null) {
            SwitchPreference(
                title = stringResource(R.string.title_aod_interlude_dots),
                summary = stringResource(R.string.summary_aod_interlude_dots),
                checked = if (state.isStandbyStyle) state.standbyInterludeDots else state.interludeDots,
                onCheckedChange = if (state.isStandbyStyle) state::updateStandbyInterludeDots else state::updateInterludeDots,
            )
        }
        if (state.spec.lyricScrollKey != null) {
            SwitchPreference(
                title = stringResource(R.string.title_aod_lyric_scroll),
                summary = stringResource(
                    if (state.isStandbyStyle) R.string.summary_aod_standby_lyric_scroll
                    else R.string.summary_aod_lyric_scroll,
                ),
                checked = if (state.isStandbyStyle) state.standbyLyricScroll else state.lyricScroll,
                onCheckedChange = if (state.isStandbyStyle) state::updateStandbyLyricScroll else state::updateLyricScroll,
            )
        }
    }
}

@Composable
private fun AodStandbyBlurCard(
    state: AodSettingsState,
    onBlurValuesClick: () -> Unit,
) {
    WorkspaceCard {
        OverlayDropdownPreference(
            title = stringResource(R.string.title_apple_music_lyrics_blur_effect),
            items = listOf(
                stringResource(R.string.option_apple_music_lyrics_blur_effect_off),
                stringResource(R.string.option_apple_music_lyrics_blur_effect_native),
                stringResource(R.string.option_apple_music_lyrics_blur_effect_advanced_material),
            ),
            selectedIndex = state.standbyBlurEffect,
            onSelectedIndexChange = state::updateStandbyBlurEffect,
        )
        AnimatedVisibility(
            visible = state.standbyBlurEffect != AppleLyricsBlurPolicy.OFF,
            enter = SectionEnter,
            exit = SectionExit,
        ) {
            ArrowPreference(
                title = stringResource(R.string.title_apple_music_lyrics_blur_custom_values),
                endActions = {
                    if (state.standbyBlurEffect == AppleLyricsBlurPolicy.NATIVE) {
                        LyricsBlurRangeValue(
                            minRadius = state.standbyNativeBlurMinRadiusDp,
                            maxRadius = state.standbyNativeBlurMaxRadiusDp,
                            unit = "dp",
                        )
                    } else {
                        LyricsBlurRangeValue(
                            minRadius = state.standbyAdvancedBlurMinRadiusPx.toFloat(),
                            maxRadius = state.standbyAdvancedBlurMaxRadiusPx.toFloat(),
                            unit = "px",
                        )
                    }
                },
                onClick = onBlurValuesClick,
            )
        }
        AnimatedVisibility(
            visible = state.standbyBlurEffect != AppleLyricsBlurPolicy.OFF,
            enter = SectionEnter,
            exit = SectionExit,
        ) {
            SwitchPreference(
                title = stringResource(R.string.title_apple_music_lyrics_blur_animation),
                checked = state.standbyBlurAnimation,
                onCheckedChange = state::updateStandbyBlurAnimation,
            )
        }
    }
}

@Composable
private fun AodPlaybackCard(state: AodSettingsState) {
    WorkspaceCard {
        OverlayDropdownPreference(
            title = stringResource(R.string.title_aod_pause_style),
            items = listOf(
                stringResource(R.string.option_aod_pause_style_restore),
                stringResource(R.string.option_aod_pause_style_keep_lyrics),
            ),
            selectedIndex = state.pauseStyle,
            onSelectedIndexChange = state::updatePauseStyle,
        )
        SwitchPreference(
            title = stringResource(R.string.title_aod_next_song_preview),
            summary = stringResource(R.string.summary_island_next_song_preview),
            checked = state.nextSongPreview,
            onCheckedChange = state::updateNextSongPreview,
        )
        AnimatedVisibility(visible = state.nextSongPreview, enter = SectionEnter, exit = SectionExit) {
            CardOptionBlock(title = stringResource(R.string.title_aod_next_song_preview_position)) {
                VisualOptionGrid(
                    values = listOf(
                        RootConstants.AOD_NEXT_SONG_PREVIEW_POSITION_LEFT,
                        RootConstants.AOD_NEXT_SONG_PREVIEW_POSITION_CENTER,
                        RootConstants.AOD_NEXT_SONG_PREVIEW_POSITION_RIGHT,
                    ),
                    labels = listOf(
                        stringResource(R.string.option_aod_song_info_position_left),
                        stringResource(R.string.option_aod_song_info_position_center),
                        stringResource(R.string.option_aod_song_info_position_right),
                    ),
                    selected = state.nextSongPreviewPosition,
                    onSelect = state::updateNextSongPreviewPosition,
                ) { AodAlignmentGlyph(position = it, songInfo = false) }
            }
        }
    }
}

@Composable
internal fun AodTextSizeValue(value: Int) {
    Text(
        text = value.toString(),
        fontSize = MiuixTheme.textStyles.body2.fontSize,
        color = MiuixTheme.colorScheme.onSurfaceVariantActions,
    )
}
