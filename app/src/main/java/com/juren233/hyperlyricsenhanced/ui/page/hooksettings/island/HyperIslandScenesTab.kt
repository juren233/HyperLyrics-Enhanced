/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.IslandNextLineMode
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.ui.component.SectionEnter
import com.juren233.hyperlyricsenhanced.ui.component.SectionExit
import com.juren233.hyperlyricsenhanced.ui.component.lyricModeScopedSummary
import top.yukonga.miuix.kmp.basic.SmallTitle
import com.juren233.hyperlyricsenhanced.ui.component.preference.OverlayDropdownPreference
import com.juren233.hyperlyricsenhanced.ui.component.preference.SwitchPreference

/** 「场景」标签，按听歌的时间顺序排列：歌词预览、前奏与间奏、无歌词与纯音乐、切歌与暂停。 */
internal fun LazyListScope.hyperIslandScenesTab(state: HyperIslandWorkspaceState) {
    item(key = "lyric_supplement_title") { SmallTitle(text = stringResource(R.string.title_island_scene_lyric_supplement)) }
    item(key = "lyric_supplement") { LyricSupplementCard(state) }
    item(key = "interlude_title") { SmallTitle(text = stringResource(R.string.title_island_scene_interlude)) }
    item(key = "interlude") { InterludeCard(state) }
    item(key = "pure_music_title") { SmallTitle(text = stringResource(R.string.title_island_scene_pure_music)) }
    item(key = "pure_music") { PureMusicCard(state) }
    item(key = "track_and_pause_title") { SmallTitle(text = stringResource(R.string.title_island_scene_track_and_pause)) }
    item(key = "next_song_preview") { NextSongPreviewCard(state) }
    item(key = "after_pause") { AfterPauseCard(state) }
}

@Composable
private fun LyricSupplementCard(state: HyperIslandWorkspaceState) {
    val fullIslandScope = state.fullIslandScope
    val positions = listOf(IslandNextLineMode.SECOND_LINE, IslandNextLineMode.RIGHT)
    WorkspaceCard {
        // 所有模式共用；「右侧」只有全岛有。下一句预览由时间轴数据驱动，不按取词来源隐藏入口。
        SwitchPreference(
            title = stringResource(R.string.title_next_lyric_line),
            summary = stringResource(R.string.summary_next_lyric_line),
            checked = state.nextLyricLine,
            onCheckedChange = state::updateNextLyricLine,
        )
        AnimatedVisibility(
            visible = state.nextLyricLine && fullIslandScope != null,
            enter = SectionEnter,
            exit = SectionExit,
        ) {
            CardOptionBlock(
                title = stringResource(R.string.title_island_next_line_position_short),
                summary = lyricModeScopedSummary(fullIslandScope),
            ) {
                VisualOptionGrid(
                    values = positions,
                    labels = listOf(
                        stringResource(R.string.island_next_line_second_line),
                        stringResource(R.string.island_next_line_right),
                    ),
                    selected = state.fullIslandNextLinePosition,
                    onSelect = state::updateFullIslandNextLinePosition,
                ) { NextLyricPositionSchematic(it) }
            }
        }
        AnimatedVisibility(visible = fullIslandScope != null, enter = SectionEnter, exit = SectionExit) {
            SwitchPreference(
                title = stringResource(R.string.title_island_short_lyric_song_info),
                summary = lyricModeScopedSummary(
                    fullIslandScope,
                    stringResource(R.string.summary_island_short_lyric_song_info),
                ),
                checked = state.shortLyricSongInfo,
                onCheckedChange = state::updateShortLyricSongInfo,
            )
        }
    }
}

@Composable
private fun InterludeCard(state: HyperIslandWorkspaceState) {
    WorkspaceCard {
        SwitchPreference(
            title = stringResource(R.string.title_island_interlude_minimal_display),
            summary = stringResource(R.string.summary_island_interlude_minimal_display),
            checked = state.interludeMinimalDisplay,
            onCheckedChange = state::updateInterludeMinimalDisplay,
        )
        AnimatedVisibility(visible = state.interludeMinimalDisplay, enter = SectionEnter, exit = SectionExit) {
            CardOptionBlock(title = stringResource(R.string.title_island_interlude_minimal_right)) {
                VisualOptionGrid(
                    values = listOf(
                        RootConstants.ISLAND_INTERLUDE_MINIMAL_RIGHT_DOTS,
                        RootConstants.ISLAND_INTERLUDE_MINIMAL_RIGHT_RHYTHM,
                        RootConstants.ISLAND_INTERLUDE_MINIMAL_RIGHT_BOTH,
                    ),
                    labels = listOf(
                        stringResource(R.string.option_island_interlude_minimal_right_dots),
                        stringResource(R.string.title_audio_rhythm),
                        stringResource(R.string.option_island_interlude_minimal_right_both),
                    ),
                    selected = state.interludeMinimalRight,
                    onSelect = state::updateInterludeMinimalRight,
                ) { InterludeRightSchematic(it) }
            }
        }
    }
}

@Composable
private fun PureMusicCard(state: HyperIslandWorkspaceState) {
    val songInfoPositions = listOf(RootConstants.ISLAND_LYRIC_POSITION_CENTER, RootConstants.ISLAND_LYRIC_POSITION_RIGHT)
    WorkspaceCard {
        CardOptionBlock(
            title = stringResource(R.string.title_island_pure_music_state_short),
        ) {
            VisualOptionGrid(
                values = listOf(
                    RootConstants.ISLAND_PURE_MUSIC_MODE_KEEP,
                    RootConstants.ISLAND_PURE_MUSIC_MODE_SYSTEM_COMPACT,
                    RootConstants.ISLAND_PURE_MUSIC_MODE_SONG_INFO,
                ),
                labels = listOf(
                    stringResource(R.string.option_island_pure_music_keep),
                    stringResource(R.string.option_island_pure_music_system_compact),
                    stringResource(R.string.option_island_pure_music_song_info),
                ),
                selected = state.pureMusicMode,
                onSelect = state::updatePureMusicMode,
            ) { PureMusicModeSchematic(it) }
        }
        AnimatedVisibility(
            visible = state.pureMusicMode == RootConstants.ISLAND_PURE_MUSIC_MODE_SONG_INFO,
            enter = SectionEnter,
            exit = SectionExit,
        ) {
            Column {
                OverlayDropdownPreference(
                    title = stringResource(R.string.title_island_pure_music_song_info_position),
                    items = listOf(
                        stringResource(R.string.option_lyric_position_center),
                        stringResource(R.string.option_lyric_position_right),
                    ),
                    selectedIndex = songInfoPositions.indexOf(state.pureMusicSongInfoPosition).coerceAtLeast(0),
                    onSelectedIndexChange = { state.updatePureMusicSongInfoPosition(songInfoPositions[it]) },
                )
                // 「音频律动常驻」开启时律动已在岛上，这个开关只在常驻关闭时有意义。
                AnimatedVisibility(visible = !state.audioRhythm, enter = SectionEnter, exit = SectionExit) {
                    SwitchPreference(
                        title = stringResource(R.string.title_audio_rhythm),
                        checked = state.pureMusicSongInfoRhythm,
                        onCheckedChange = state::updatePureMusicSongInfoRhythm,
                    )
                }
            }
        }
    }
}

@Composable
private fun NextSongPreviewCard(state: HyperIslandWorkspaceState) {
    // 「歌词另一侧」只在用到单侧模式时可选。
    val positionValues = buildList {
        if (state.singleSideScope != null) add(RootConstants.ISLAND_NEXT_SONG_PREVIEW_POSITION_OTHER_SIDE)
        add(RootConstants.ISLAND_NEXT_SONG_PREVIEW_POSITION_LEFT)
        add(RootConstants.ISLAND_NEXT_SONG_PREVIEW_POSITION_RIGHT)
    }
    val positionLabels = positionValues.map { value ->
        stringResource(
            when (value) {
                RootConstants.ISLAND_NEXT_SONG_PREVIEW_POSITION_OTHER_SIDE -> R.string.option_island_next_song_preview_other_side
                RootConstants.ISLAND_NEXT_SONG_PREVIEW_POSITION_LEFT -> R.string.option_island_next_song_preview_left
                else -> R.string.option_island_next_song_preview_right
            },
        )
    }
    WorkspaceCard {
        CardOptionBlock(
            title = stringResource(R.string.title_island_next_song_preview),
            summary = stringResource(R.string.summary_island_next_song_preview),
        ) {
            VisualOptionGrid(
                values = listOf(
                    RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_NONE,
                    RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_FULL,
                    RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_HALF,
                ),
                labels = listOf(
                    stringResource(R.string.option_island_next_song_preview_none),
                    stringResource(R.string.option_island_next_song_preview_full),
                    stringResource(R.string.option_island_next_song_preview_half),
                ),
                selected = state.nextSongPreviewStyle,
                onSelect = state::updateNextSongPreviewStyle,
            ) { NextSongPreviewSchematic(it) }
        }
        AnimatedVisibility(
            visible = state.nextSongPreviewStyle == RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_FULL,
            enter = SectionEnter,
            exit = SectionExit,
        ) {
            Column {
                OverlayDropdownPreference(
                    title = stringResource(R.string.title_next_song_duration_short),
                    summary = stringResource(R.string.summary_next_song_at_end),
                    items = listOf(
                        R.string.option_next_song_duration_1,
                        R.string.option_next_song_duration_2,
                        R.string.option_next_song_duration_3,
                        R.string.option_next_song_duration_4,
                        R.string.option_next_song_duration_5,
                    ).map { stringResource(it) },
                    selectedIndex = state.nextSongDurationSeconds - 1,
                    onSelectedIndexChange = { state.updateNextSongDurationSeconds(it + 1) },
                )
                SwitchPreference(
                    title = stringResource(R.string.title_force_next_song_at_end),
                    summary = stringResource(R.string.summary_force_next_song_at_end),
                    checked = state.forceNextSongAtEnd,
                    onCheckedChange = state::updateForceNextSongAtEnd,
                )
            }
        }
        AnimatedVisibility(
            visible = state.nextSongPreviewStyle == RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_HALF,
            enter = SectionEnter,
            exit = SectionExit,
        ) {
            Column {
                OverlayDropdownPreference(
                    title = stringResource(R.string.title_island_next_song_preview_position),
                    items = positionLabels,
                    selectedIndex = positionValues.indexOf(state.nextSongPreviewPosition).coerceAtLeast(0),
                    onSelectedIndexChange = { index ->
                        state.updateNextSongPreviewPosition(
                            positionValues.getOrNull(index) ?: RootConstants.ISLAND_NEXT_SONG_PREVIEW_POSITION_LEFT,
                        )
                    },
                )
                OverlayDropdownPreference(
                    title = stringResource(R.string.title_island_next_song_preview_weight),
                    items = listOf(
                        stringResource(R.string.option_island_next_song_preview_weight_top),
                        stringResource(R.string.option_island_next_song_preview_weight_bottom),
                    ),
                    selectedIndex = state.nextSongPreviewWeight,
                    onSelectedIndexChange = state::updateNextSongPreviewWeight,
                )
            }
        }
    }
}

@Composable
private fun AfterPauseCard(state: HyperIslandWorkspaceState) {
    WorkspaceCard {
        OverlayDropdownPreference(
            title = stringResource(R.string.title_behavior_after_pause),
            items = listOf(
                stringResource(R.string.option_after_pause_default),
                stringResource(R.string.option_after_pause_keep),
            ),
            selectedIndex = state.afterPauseBehavior,
            onSelectedIndexChange = state::updateAfterPauseBehavior,
        )
    }
}
