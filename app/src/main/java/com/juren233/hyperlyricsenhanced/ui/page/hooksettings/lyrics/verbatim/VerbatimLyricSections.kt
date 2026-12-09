package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.verbatim

import com.juren233.hyperlyricsenhanced.ui.component.SectionEnter
import com.juren233.hyperlyricsenhanced.ui.component.SectionExit
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.juren233.hyperlyricsenhanced.R
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import com.juren233.hyperlyricsenhanced.ui.component.preference.ArrowPreference
import com.juren233.hyperlyricsenhanced.ui.component.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

fun LazyListScope.verbatimLyricSections(
    gradientStyle: Boolean,
    onGradientStyleChange: (Boolean) -> Unit,
    syllableRelative: Boolean,
    onSyllableRelativeChange: (Boolean) -> Unit,
    syllableHighlight: Boolean,
    onSyllableHighlightChange: (Boolean) -> Unit,
    wordMotionEnabled: Boolean,
    onWordMotionEnabledChange: (Boolean) -> Unit,
    wordMotionCjkLift: Float,
    onWordMotionCjkLiftClick: () -> Unit,
    wordMotionCjkWave: Float,
    onWordMotionCjkWaveClick: () -> Unit,
    wordMotionLatinLift: Float,
    onWordMotionLatinLiftClick: () -> Unit,
    wordMotionLatinWave: Float,
    onWordMotionLatinWaveClick: () -> Unit
) {
    item(key = "verbatim_lyric") {
        Column {
            SmallTitle(text = stringResource(id = R.string.title_verbatim_progress_style))
            Card(modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp).fillMaxWidth()) {
                Column {
                    SwitchPreference(
                        title = stringResource(id = R.string.title_gradient_progress),
                        checked = gradientStyle,
                        onCheckedChange = onGradientStyleChange
                    )
                    SwitchPreference(
                        title = stringResource(id = R.string.title_syllable_relative),
                        summary = stringResource(id = R.string.summary_syllable_relative),
                        checked = syllableRelative,
                        onCheckedChange = onSyllableRelativeChange
                    )
                    SwitchPreference(
                        title = stringResource(id = R.string.title_syllable_highlight),
                        checked = syllableHighlight,
                        onCheckedChange = onSyllableHighlightChange
                    )
                }
            }
            SmallTitle(text = stringResource(id = R.string.title_verbatim_word_motion_section))
            Card(modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp).fillMaxWidth()) {
                Column {
                    SwitchPreference(
                        title = stringResource(id = R.string.title_word_motion),
                        checked = wordMotionEnabled,
                        onCheckedChange = onWordMotionEnabledChange
                    )
                    AnimatedVisibility(visible = wordMotionEnabled, enter = SectionEnter, exit = SectionExit) {
                        Column {
                            ArrowPreference(
                                title = stringResource(id = R.string.title_word_motion_cjk_lift),
                                summary = stringResource(id = R.string.label_word_motion_lift_range),
                                onClick = onWordMotionCjkLiftClick,
                                endActions = {
                                    Text(
                                        String.format("%.2f", wordMotionCjkLift),
                                        fontSize = MiuixTheme.textStyles.body2.fontSize,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantActions
                                    )
                                }
                            )
                            ArrowPreference(
                                title = stringResource(id = R.string.title_word_motion_cjk_wave),
                                summary = stringResource(id = R.string.label_word_motion_wave_range),
                                endActions = {
                                    Text(
                                        String.format("%.2f", wordMotionCjkWave),
                                        fontSize = MiuixTheme.textStyles.body2.fontSize,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantActions
                                    )
                                },
                                onClick = onWordMotionCjkWaveClick
                            )
                            ArrowPreference(
                                title = stringResource(id = R.string.title_word_motion_latin_lift),
                                summary = stringResource(id = R.string.label_word_motion_lift_range),
                                endActions = {
                                    Text(
                                        String.format("%.2f", wordMotionLatinLift),
                                        fontSize = MiuixTheme.textStyles.body2.fontSize,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantActions
                                    )
                                },
                                onClick = onWordMotionLatinLiftClick
                            )
                            ArrowPreference(
                                title = stringResource(id = R.string.title_word_motion_latin_wave),
                                summary = stringResource(id = R.string.label_word_motion_wave_range),
                                endActions = {
                                    Text(
                                        String.format("%.2f", wordMotionLatinWave),
                                        fontSize = MiuixTheme.textStyles.body2.fontSize,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantActions
                                    )
                                },
                                onClick = onWordMotionLatinWaveClick
                            )
                        }
                    }
                }
            }
        }
    }
}
