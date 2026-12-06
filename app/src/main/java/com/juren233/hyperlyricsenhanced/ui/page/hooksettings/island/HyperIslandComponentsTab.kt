/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.IslandProgressColorMode
import com.juren233.hyperlyricsenhanced.common.IslandRealRhythmConfig
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.ui.component.CustomFontColorPreview
import com.juren233.hyperlyricsenhanced.ui.component.SectionEnter
import com.juren233.hyperlyricsenhanced.ui.component.SectionExit
import com.juren233.hyperlyricsenhanced.ui.navigation.LocalNavigator
import com.juren233.hyperlyricsenhanced.ui.navigation.Route
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference

/** 「组件」标签：音频封面、音频律动、边缘光效进度条；同一功能的开关、样式与子项同卡。 */
internal fun LazyListScope.hyperIslandComponentsTab(state: HyperIslandWorkspaceState) {
    item(key = "audio_cover") { AudioCoverCard(state) }
    item(key = "audio_rhythm") { AudioRhythmCard(state) }
    item(key = "edge_glow_title") { SmallTitle(text = stringResource(R.string.title_island_progress_glow)) }
    item(key = "edge_glow") { EdgeGlowCard(state) }
}

/** 封面样式的显示顺序与名称（存储值见 [RootConstants]）。 */
private val AudioCoverStyles = listOf(
    RootConstants.ISLAND_ALBUM_COVER_STYLE_DEFAULT to R.string.option_audio_cover_style_default,
    RootConstants.ISLAND_ALBUM_COVER_STYLE_CIRCLE to R.string.option_audio_cover_style_short_circle,
    RootConstants.ISLAND_ALBUM_COVER_STYLE_ROTATING_CIRCLE to R.string.option_audio_cover_style_short_rotating,
    RootConstants.ISLAND_ALBUM_COVER_STYLE_GRADIENT to R.string.option_audio_cover_style_gradient,
    RootConstants.ISLAND_ALBUM_COVER_STYLE_APP_ICON to R.string.option_audio_cover_style_app_icon,
    RootConstants.ISLAND_ALBUM_COVER_STYLE_SOURCE_LOGO to R.string.option_audio_cover_style_source_logo,
)

/** 六种样式排成两行三列，避免一行六格把名称挤成两行。 */
private const val AUDIO_COVER_STYLE_COLUMNS = 3

@Composable
private fun AudioCoverCard(state: HyperIslandWorkspaceState) {
    val navigator = LocalNavigator.current
    WorkspaceCard {
        SwitchPreference(
            title = stringResource(R.string.title_audio_cover),
            checked = state.audioCover,
            onCheckedChange = state::updateAudioCover,
        )
        // 常驻封面关闭时，间奏极简与无歌词歌曲信息仍用这份样式，因此样式与白名单始终留在本卡。
        CardOptionBlock(title = stringResource(R.string.title_audio_cover_style)) {
            VisualOptionGrid(
                values = AudioCoverStyles.map { it.first },
                labels = AudioCoverStyles.map { stringResource(it.second) },
                selected = state.audioCoverStyle,
                onSelect = state::updateAudioCoverStyle,
                columns = AUDIO_COVER_STYLE_COLUMNS,
            ) { CoverStyleGlyph(it) }
        }
        AnimatedVisibility(
            visible = state.audioCoverStyle != RootConstants.ISLAND_ALBUM_COVER_STYLE_DEFAULT,
            enter = SectionEnter,
            exit = SectionExit,
        ) {
            ArrowPreference(
                title = stringResource(R.string.title_island_album_cover_app_whitelist),
                onClick = { navigator.navigate(Route.HyperIslandAlbumCoverWhitelist) },
            )
        }
    }
}

@Composable
private fun AudioRhythmCard(state: HyperIslandWorkspaceState) {
    val navigator = LocalNavigator.current
    val realRhythmModes = listOf(IslandRealRhythmConfig.MODE_OFF, IslandRealRhythmConfig.MODE_ON, IslandRealRhythmConfig.MODE_CUSTOM)
    val waveColorModes = listOf(
        RootConstants.ISLAND_MUSIC_WAVE_COLOR_MODE_DISABLED,
        RootConstants.ISLAND_MUSIC_WAVE_COLOR_MODE_COVER,
        RootConstants.ISLAND_MUSIC_WAVE_COLOR_MODE_COVER_GRADIENT,
    )
    // 律动除常驻外，还会在极简显示与纯音乐系统短岛期间出现，子设置因此始终显示。
    WorkspaceCard {
        SwitchPreference(
            title = stringResource(R.string.title_audio_rhythm_always),
            checked = state.audioRhythm,
            onCheckedChange = state::updateAudioRhythm,
        )
        OverlayDropdownPreference(
            title = stringResource(R.string.title_audio_rhythm_real_rhythm),
            summary = stringResource(R.string.summary_audio_rhythm_real_rhythm),
            items = listOf(
                stringResource(R.string.option_real_rhythm_off),
                stringResource(R.string.option_real_rhythm_on),
                stringResource(R.string.option_real_rhythm_custom),
            ),
            selectedIndex = realRhythmModes.indexOf(state.realRhythmMode).coerceAtLeast(0),
            onSelectedIndexChange = { state.updateRealRhythmMode(realRhythmModes[it]) },
        )
        AnimatedVisibility(
            visible = state.realRhythmMode == IslandRealRhythmConfig.MODE_CUSTOM,
            enter = SectionEnter,
            exit = SectionExit,
        ) {
            ArrowPreference(
                title = stringResource(R.string.title_real_rhythm_custom),
                onClick = { navigator.navigate(Route.HyperIslandRealRhythmCustom) },
            )
        }
        OverlayDropdownPreference(
            title = stringResource(R.string.title_audio_rhythm_cover_color),
            items = listOf(
                stringResource(R.string.option_music_wave_color_mode_off),
                stringResource(R.string.option_music_wave_color_mode_cover),
                stringResource(R.string.option_music_wave_color_mode_cover_gradient),
            ),
            selectedIndex = waveColorModes.indexOf(state.musicWaveColorMode).coerceAtLeast(0),
            onSelectedIndexChange = { state.updateMusicWaveColorMode(waveColorModes[it]) },
        )
    }
}

/** 光效颜色色板的显示顺序与名称。 */
private val GlowColorModes = listOf(
    RootConstants.ISLAND_PROGRESS_COLOR_MODE_DISABLED to R.string.option_island_progress_disabled,
    RootConstants.ISLAND_PROGRESS_COLOR_MODE_SYSTEM_BLUE to R.string.option_island_progress_short_blue,
    RootConstants.ISLAND_PROGRESS_COLOR_MODE_MONET to R.string.option_island_progress_monet,
    RootConstants.ISLAND_PROGRESS_COLOR_MODE_COVER to R.string.option_island_progress_cover,
    RootConstants.ISLAND_PROGRESS_COLOR_MODE_COVER_GRADIENT to R.string.option_island_progress_cover_gradient,
    RootConstants.ISLAND_PROGRESS_COLOR_MODE_CUSTOM to R.string.option_island_progress_custom,
)

/** 进度轨道样式：宫格里的短名，完整名称（option_island_progress_*）作为无障碍说明。第一行顺时针、第二行双向，均按上、下、左、右排列。 */
private val GlowTrackStyles = listOf(
    Triple(RootConstants.ISLAND_PROGRESS_STYLE_TOP_CLOCKWISE, R.string.option_island_progress_track_top_cw, R.string.option_island_progress_top_clockwise),
    Triple(RootConstants.ISLAND_PROGRESS_STYLE_BOTTOM_CLOCKWISE, R.string.option_island_progress_track_bottom_cw, R.string.option_island_progress_bottom_clockwise),
    Triple(RootConstants.ISLAND_PROGRESS_STYLE_LEFT_CLOCKWISE, R.string.option_island_progress_track_left_cw, R.string.option_island_progress_left_clockwise),
    Triple(RootConstants.ISLAND_PROGRESS_STYLE_RIGHT_CLOCKWISE, R.string.option_island_progress_track_right_cw, R.string.option_island_progress_right_clockwise),
    Triple(RootConstants.ISLAND_PROGRESS_STYLE_TOP_BIDIRECTIONAL, R.string.option_island_progress_track_top_bi, R.string.option_island_progress_top_bidirectional),
    Triple(RootConstants.ISLAND_PROGRESS_STYLE_BOTTOM_BIDIRECTIONAL, R.string.option_island_progress_track_bottom_bi, R.string.option_island_progress_bottom_bidirectional),
    Triple(RootConstants.ISLAND_PROGRESS_STYLE_LEFT_BIDIRECTIONAL, R.string.option_island_progress_track_left_bi, R.string.option_island_progress_left_bidirectional),
    Triple(RootConstants.ISLAND_PROGRESS_STYLE_RIGHT_BIDIRECTIONAL, R.string.option_island_progress_track_right_bi, R.string.option_island_progress_right_bidirectional),
)

private const val GLOW_TRACK_COLUMNS = 4

/** 光效颜色色板的列数；每格左图右字。 */
private const val GLOW_COLOR_COLUMNS = 2

@Composable
private fun EdgeGlowCard(state: HyperIslandWorkspaceState) {
    // 选「不开启」后轨道区块收起，收起动画期间沿用上一个颜色。
    var lastEnabledMode by remember { mutableIntStateOf(state.progressColorMode) }
    val trackMode = state.progressColorMode.takeIf(IslandProgressColorMode::isEnabled) ?: lastEnabledMode
    SideEffect { lastEnabledMode = trackMode }
    WorkspaceCard {
        CardOptionBlock(title = stringResource(R.string.title_island_progress_color)) {
            VisualOptionGrid(
                values = GlowColorModes.map { it.first },
                labels = GlowColorModes.map { stringResource(it.second) },
                selected = state.progressColorMode,
                onSelect = state::updateProgressColorMode,
                columns = GLOW_COLOR_COLUMNS,
                horizontal = true,
            ) { GlowColorSwatchDot(it) }
        }
        AnimatedVisibility(
            visible = state.progressColorMode == RootConstants.ISLAND_PROGRESS_COLOR_MODE_CUSTOM,
            enter = SectionEnter,
            exit = SectionExit,
        ) {
            BasicComponent(
                title = stringResource(R.string.title_custom_font_color),
                onClick = { state.showProgressCustomColorDialog = true },
                endActions = { CustomFontColorPreview(color = state.progressCustomColor) },
            )
        }
        AnimatedVisibility(
            visible = IslandProgressColorMode.isEnabled(state.progressColorMode),
            enter = SectionEnter,
            exit = SectionExit,
        ) {
            CardOptionBlock(title = stringResource(R.string.title_island_progress_style)) {
                val trackColors = glowColors(trackMode, state.progressCustomColor)
                VisualOptionGrid(
                    values = GlowTrackStyles.map { it.first },
                    labels = GlowTrackStyles.map { stringResource(it.second) },
                    contentDescriptions = GlowTrackStyles.map { stringResource(it.third) },
                    selected = state.progressStyle,
                    onSelect = state::updateProgressStyle,
                    columns = GLOW_TRACK_COLUMNS,
                ) { GlowTrackSchematic(it, trackColors) }
            }
        }
    }
}
