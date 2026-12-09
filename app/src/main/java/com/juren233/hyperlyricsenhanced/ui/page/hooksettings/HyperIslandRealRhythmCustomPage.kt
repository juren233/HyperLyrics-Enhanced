/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.IslandRealRhythmConfig
import com.juren233.hyperlyricsenhanced.ui.component.CollapsibleHelpCard
import com.juren233.hyperlyricsenhanced.ui.component.SimpleDialog
import com.juren233.hyperlyricsenhanced.ui.component.settingsCard
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.common.XposedLyricSettingPage
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.common.rememberHookConfigSaver
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.common.rememberHookPrefs
import com.juren233.hyperlyricsenhanced.ui.component.preference.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Reset
import com.juren233.hyperlyricsenhanced.ui.component.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.Locale
import kotlin.math.roundToInt

/** 「跟随音乐真实律动」选「自定义」时的参数页；项与范围见 [IslandRealRhythmConfig]。 */
@Composable
fun HyperIslandRealRhythmCustomPage() {
    val prefs = rememberHookPrefs()
    val saveConfig = rememberHookConfigSaver(prefs)
    var values by remember {
        mutableStateOf(IslandRealRhythmConfig.intParams.associate { it.key to it.coerce(prefs.getInt(it.key, it.default)) })
    }
    var weakBand by remember {
        mutableStateOf(prefs.getBoolean(IslandRealRhythmConfig.KEY_WEAK_BAND, IslandRealRhythmConfig.DEFAULT_WEAK_BAND))
    }
    var showResetDialog by remember { mutableStateOf(false) }
    val msFormat = stringResource(R.string.format_real_rhythm_ms)
    val secondsFormat = stringResource(R.string.format_real_rhythm_seconds)
    val ms: (Int) -> String = { String.format(Locale.ROOT, msFormat, it) }
    val decimal: (Int, Int, Int) -> String = { value, divisor, digits ->
        String.format(Locale.ROOT, "%.${digits}f", value.toFloat() / divisor)
    }
    // 拖动时只更新显示，松手后保存（SystemUI 随即按新值刷新）。
    val slider: @Composable (Int, IslandRealRhythmConfig.IntParam, (Int) -> String) -> Unit = { titleRes, param, format ->
        RhythmParamSlider(
            title = stringResource(titleRes),
            param = param,
            value = values.getValue(param.key),
            format = format,
            onValueChange = { values = values + (param.key to it) },
            onValueChangeFinished = { saveConfig(param.key, values.getValue(param.key)) },
        )
    }

    fun resetToDefaults() {
        IslandRealRhythmConfig.intParams.forEach { saveConfig(it.key, it.default) }
        saveConfig(IslandRealRhythmConfig.KEY_WEAK_BAND, IslandRealRhythmConfig.DEFAULT_WEAK_BAND)
        values = IslandRealRhythmConfig.intParams.associate { it.key to it.default }
        weakBand = IslandRealRhythmConfig.DEFAULT_WEAK_BAND
    }

    XposedLyricSettingPage(
        title = stringResource(R.string.title_real_rhythm_custom),
        trailingContent = {
            IconButton(onClick = { showResetDialog = true }) {
                Icon(
                    imageVector = MiuixIcons.Reset,
                    contentDescription = stringResource(R.string.action_real_rhythm_reset),
                )
            }
        },
    ) {
        item(key = "real_rhythm_response_title") {
            SmallTitle(text = stringResource(R.string.title_real_rhythm_group_response))
        }
        item(key = "real_rhythm_response") {
            Card(modifier = Modifier.settingsCard()) {
                Column {
                    slider(R.string.title_real_rhythm_envelope, IslandRealRhythmConfig.ENVELOPE_MS, ms)
                    slider(R.string.title_real_rhythm_hold, IslandRealRhythmConfig.HOLD_MS, ms)
                    slider(R.string.title_real_rhythm_up, IslandRealRhythmConfig.UP_PERCENT) { decimal(it, 100, 2) }
                    slider(R.string.title_real_rhythm_down, IslandRealRhythmConfig.DOWN_PERCENT) { decimal(it, 100, 2) }
                }
            }
        }
        item(key = "real_rhythm_range_title") {
            SmallTitle(text = stringResource(R.string.title_real_rhythm_group_range))
        }
        item(key = "real_rhythm_range") {
            Card(modifier = Modifier.settingsCard()) {
                Column {
                    slider(R.string.title_real_rhythm_stats_window, IslandRealRhythmConfig.STATS_MS) {
                        String.format(Locale.ROOT, secondsFormat, it / 1000f)
                    }
                    slider(R.string.title_real_rhythm_deviations, IslandRealRhythmConfig.DEVIATIONS_TENTHS) { decimal(it, 10, 1) }
                    SwitchPreference(
                        title = stringResource(R.string.title_real_rhythm_weak_band),
                        checked = weakBand,
                        onCheckedChange = {
                            weakBand = it
                            saveConfig(IslandRealRhythmConfig.KEY_WEAK_BAND, it)
                        },
                    )
                }
            }
        }
        item(key = "real_rhythm_custom_help") {
            CollapsibleHelpCard(
                title = R.string.title_real_rhythm_help,
                sections = listOf(
                    R.string.real_rhythm_help_overview_title to R.string.real_rhythm_help_overview_body,
                    R.string.title_real_rhythm_envelope to R.string.real_rhythm_help_envelope_body,
                    R.string.title_real_rhythm_stats_window to R.string.real_rhythm_help_stats_window_body,
                    R.string.title_real_rhythm_deviations to R.string.real_rhythm_help_deviations_body,
                    R.string.title_real_rhythm_hold to R.string.real_rhythm_help_hold_body,
                    R.string.real_rhythm_help_speed_title to R.string.real_rhythm_help_speed_body,
                    R.string.title_real_rhythm_weak_band to R.string.real_rhythm_help_weak_band_body,
                ),
                modifier = Modifier.padding(horizontal = 12.dp),
            )
        }
    }

    SimpleDialog(
        show = showResetDialog,
        title = stringResource(R.string.action_real_rhythm_reset),
        summary = stringResource(R.string.summary_real_rhythm_reset),
        onDismiss = { showResetDialog = false },
        onConfirm = ::resetToDefaults,
    )
}

/** 一项整数参数的滑块。 */
@Composable
private fun RhythmParamSlider(
    title: String,
    param: IslandRealRhythmConfig.IntParam,
    value: Int,
    format: (Int) -> String,
    onValueChange: (Int) -> Unit,
    onValueChangeFinished: () -> Unit,
) {
    BasicComponent(
        title = title,
        endActions = {
            Text(
                text = format(value),
                fontSize = MiuixTheme.textStyles.body2.fontSize,
                color = MiuixTheme.colorScheme.onSurfaceVariantActions,
            )
        },
        bottomAction = {
            Slider(
                value = value.toFloat(),
                onValueChange = { onValueChange(param.coerce(it.roundToInt())) },
                onValueChangeFinished = onValueChangeFinished,
                valueRange = param.min.toFloat()..param.max.toFloat(),
                steps = param.steps,
            )
        },
    )
}
