package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.scroll

import com.juren233.hyperlyricsenhanced.common.LyricModeUsage
import com.juren233.hyperlyricsenhanced.ui.component.lyricModeScopedSummary
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.ui.component.SectionEnter
import com.juren233.hyperlyricsenhanced.ui.component.SectionExit
import com.juren233.hyperlyricsenhanced.ui.component.settingsCard
import com.juren233.hyperlyricsenhanced.ui.search.SettingsSection
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import com.juren233.hyperlyricsenhanced.ui.component.preference.ArrowPreference
import com.juren233.hyperlyricsenhanced.ui.component.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

fun LazyListScope.lyricScrollSections(
    /** 单侧模式专属的歌曲信息滚动设置：为 null 时不显示，只对一个方向生效时副标题标出方向。 */
    marqueeMetadataScope: LyricModeUsage.Scope?,
    marqueeMode: Boolean,
    onMarqueeModeChange: (Boolean) -> Unit,
    marqueeSpeed: Int,
    onMarqueeSpeedClick: () -> Unit,
    marqueeDelay: Int,
    onMarqueeDelayClick: () -> Unit,
    marqueeInfinite: Boolean,
    onMarqueeInfiniteChange: (Boolean) -> Unit,
    marqueeLoop: Int,
    onMarqueeLoopClick: () -> Unit,
    marqueeStopEnd: Boolean,
    onMarqueeStopEndChange: (Boolean) -> Unit,
    marqueeMetadataMode: Boolean,
    onMarqueeMetadataModeChange: (Boolean) -> Unit,
    marqueeMetadataSpeed: Int,
    onMarqueeMetadataSpeedClick: () -> Unit,
    marqueeMetadataDelay: Int,
    onMarqueeMetadataDelayClick: () -> Unit,
    marqueeMetadataInfinite: Boolean,
    onMarqueeMetadataInfiniteChange: (Boolean) -> Unit,
    marqueeMetadataLoopDelay: Int,
    onMarqueeMetadataLoopClick: () -> Unit
) {
    item(key = "lyric_scroll") {
        Column {
            SmallTitle(text = stringResource(id = R.string.title_scroll_untimed_lyrics))
            Card(modifier = Modifier.settingsCard()) {
                Column {
                    SwitchPreference(
                        title = stringResource(id = R.string.title_lyric_marquee),
                        summary = stringResource(id = R.string.summary_lyric_marquee),
                        checked = marqueeMode,
                        onCheckedChange = onMarqueeModeChange
                    )
                    AnimatedVisibility(visible = marqueeMode, enter = SectionEnter, exit = SectionExit) {
                        Column {
                            ArrowPreference(
                                title = stringResource(id = R.string.title_marquee_speed),
                                endActions = { ScrollValueText("$marqueeSpeed") },
                                onClick = onMarqueeSpeedClick,
                            )
                            ArrowPreference(
                                title = stringResource(id = R.string.title_marquee_delay),
                                endActions = { ScrollValueText(stringResource(id = R.string.format_ms, marqueeDelay)) },
                                onClick = onMarqueeDelayClick,
                            )
                            SwitchPreference(
                                title = stringResource(id = R.string.title_infinite_loop),
                                checked = marqueeInfinite,
                                onCheckedChange = onMarqueeInfiniteChange,
                            )
                            // 不无限循环时只滚一遍，用不上循环间隔。
                            AnimatedVisibility(visible = marqueeInfinite, enter = SectionEnter, exit = SectionExit) {
                                ArrowPreference(
                                    title = stringResource(id = R.string.title_marquee_loop),
                                    endActions = { ScrollValueText(stringResource(id = R.string.format_ms, marqueeLoop)) },
                                    onClick = onMarqueeLoopClick,
                                )
                            }
                            SwitchPreference(
                                title = stringResource(id = R.string.title_stop_at_end),
                                checked = marqueeStopEnd,
                                onCheckedChange = onMarqueeStopEndChange,
                            )
                        }
                    }
                }
            }
            if (marqueeMetadataScope != null) {
                SmallTitle(text = stringResource(id = R.string.title_scroll_single_side_song_info))
                SettingsSection(R.string.title_scroll_single_side_song_info) {
                    Card(modifier = Modifier.settingsCard()) {
                        Column {
                            SwitchPreference(
                                title = stringResource(id = R.string.title_marquee_metadata_mode),
                                summary = lyricModeScopedSummary(
                                    marqueeMetadataScope,
                                    stringResource(id = R.string.summary_marquee_metadata_mode),
                                ),
                                checked = marqueeMetadataMode,
                                onCheckedChange = onMarqueeMetadataModeChange
                            )
                            AnimatedVisibility(visible = marqueeMetadataMode, enter = SectionEnter, exit = SectionExit) {
                                Column {
                                    ArrowPreference(
                                        title = stringResource(id = R.string.title_marquee_metadata_speed),
                                        endActions = { ScrollValueText("$marqueeMetadataSpeed") },
                                        onClick = onMarqueeMetadataSpeedClick,
                                    )
                                    ArrowPreference(
                                        title = stringResource(id = R.string.title_marquee_metadata_delay),
                                        endActions = { ScrollValueText(stringResource(id = R.string.format_ms, marqueeMetadataDelay)) },
                                        onClick = onMarqueeMetadataDelayClick,
                                    )
                                    SwitchPreference(
                                        title = stringResource(id = R.string.title_marquee_metadata_infinite),
                                        checked = marqueeMetadataInfinite,
                                        onCheckedChange = onMarqueeMetadataInfiniteChange,
                                    )
                                    AnimatedVisibility(visible = marqueeMetadataInfinite, enter = SectionEnter, exit = SectionExit) {
                                        ArrowPreference(
                                            title = stringResource(id = R.string.title_marquee_metadata_loop),
                                            endActions = { ScrollValueText(stringResource(id = R.string.format_ms, marqueeMetadataLoopDelay)) },
                                            onClick = onMarqueeMetadataLoopClick,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScrollValueText(text: String) {
    Text(
        text = text,
        fontSize = MiuixTheme.textStyles.body2.fontSize,
        color = MiuixTheme.colorScheme.onSurfaceVariantActions,
    )
}
