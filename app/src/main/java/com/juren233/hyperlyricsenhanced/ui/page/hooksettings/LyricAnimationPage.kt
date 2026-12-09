package com.juren233.hyperlyricsenhanced.ui.page.hooksettings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.FloatPreferences
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.lyric.view.yoyo.YoYoPresets
import com.juren233.hyperlyricsenhanced.ui.component.FloatInputDialog
import com.juren233.hyperlyricsenhanced.ui.component.SectionEnter
import com.juren233.hyperlyricsenhanced.ui.component.SectionExit
import com.juren233.hyperlyricsenhanced.ui.component.settingsCard
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.OptionChip
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.common.XposedLyricSettingPage
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.common.rememberHookConfigSaver
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.common.rememberHookPrefs
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import com.juren233.hyperlyricsenhanced.ui.component.preference.ArrowPreference
import com.juren233.hyperlyricsenhanced.ui.component.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal const val LYRIC_ANIMATION_CATEGORY_ROW_TEST_TAG = "lyric_animation_categories"

internal fun animationLabelRes(id: String): Int? = animLabelResMap[id]

private val animLabelResMap = mapOf(
    "default" to R.string.option_anim_default,
    "fade_out_fade_in" to R.string.option_anim_fade,
    "fade_out_up_fade_in_up" to R.string.option_anim_fade_up,
    "fade_out_down_fade_in_down" to R.string.option_anim_fade_down,
    "fade_out_left_fade_in_right" to R.string.option_anim_fade_left_right,
    "fade_out_left_fade_in_up" to R.string.option_anim_fade_left_up,
    "fade_out_left_zoom_in" to R.string.option_anim_fade_left_zoom,
    "fade_out_left_landing" to R.string.option_anim_fade_left_landing,
    "fade_out_right_fade_in_left" to R.string.option_anim_fade_right_left,
    "fade_out_right_fade_in_up" to R.string.option_anim_fade_right_up,
    "fade_out_right_zoom_in" to R.string.option_anim_fade_right_zoom,
    "fade_out_right_landing" to R.string.option_anim_fade_right_landing_focus,
    "fade_out_left_zoom_in_right" to R.string.option_anim_fade_left_zoom_right,
    "fade_out_right_zoom_in_left" to R.string.option_anim_fade_right_zoom_left,
    "slide_out_left_slide_in_right" to R.string.option_anim_slide_left_right,
    "slide_out_left_fade_in_up" to R.string.option_anim_slide_left_up,
    "slide_out_left_zoom_in" to R.string.option_anim_slide_left_zoom,
    "slide_out_left_landing" to R.string.option_anim_slide_left_landing,
    "slide_out_right_slide_in_left" to R.string.option_anim_slide_right_left,
    "slide_out_right_fade_in_up" to R.string.option_anim_slide_right_up,
    "slide_out_right_zoom_in" to R.string.option_anim_slide_right_zoom,
    "slide_out_right_landing" to R.string.option_anim_slide_right_landing,
    "flip_out_x_flip_in_x" to R.string.option_anim_flip_x,
    "flip_out_y_flip_in_y" to R.string.option_anim_flip_y,
    "rotate_out_rotate_in" to R.string.option_anim_rotate,
    "zoom_out_zoom_in" to R.string.option_anim_zoom,
)

@Composable
fun LyricAnimationPage() {
    val prefs = rememberHookPrefs()
    val saveConfig = rememberHookConfigSaver(prefs)
    // 无动画=样式切换动画关闭，此时动画速率整卡置灰（速率只作用于样式切换动画）。
    var animEnable by remember {
        mutableStateOf(prefs.getBoolean(RootConstants.KEY_HOOK_ANIM_ENABLE, RootConstants.DEFAULT_HOOK_ANIM_ENABLE))
    }
    var animId by remember {
        mutableStateOf(prefs.getString(RootConstants.KEY_HOOK_ANIM_ID, RootConstants.DEFAULT_HOOK_ANIM_ID) ?: RootConstants.DEFAULT_HOOK_ANIM_ID)
    }
    var rate by remember {
        mutableStateOf(
            prefs.getString(RootConstants.KEY_HOOK_SWITCH_ANIM_RATE, RootConstants.DEFAULT_HOOK_SWITCH_ANIM_RATE)
                ?: RootConstants.DEFAULT_HOOK_SWITCH_ANIM_RATE
        )
    }
    var customRate by remember {
        mutableFloatStateOf(FloatPreferences.read(prefs, RootConstants.KEY_HOOK_SWITCH_ANIM_CUSTOM_RATE, RootConstants.DEFAULT_HOOK_SWITCH_ANIM_CUSTOM_RATE))
    }
    var category by rememberSaveable { mutableStateOf(LyricAnimationCategory.All) }
    var showDurationDialog by remember { mutableStateOf(false) }

    FloatInputDialog(
        show = showDurationDialog,
        title = stringResource(id = R.string.title_switch_anim_custom_rate),
        label = stringResource(id = R.string.label_switch_anim_custom_rate_range),
        initialValue = customRate,
        min = RootConstants.SWITCH_ANIM_CUSTOM_RATE_MIN,
        max = RootConstants.SWITCH_ANIM_CUSTOM_RATE_MAX,
        onDismiss = { showDurationDialog = false },
        onConfirm = { value ->
            customRate = value
            saveConfig(RootConstants.KEY_HOOK_SWITCH_ANIM_CUSTOM_RATE, value)
        }
    )
    XposedLyricSettingPage(
        title = stringResource(id = R.string.title_lyric_anim),
        topBarBottomContent = {
            LyricAnimationPreview(
                animEnable = animEnable,
                animId = animId,
                rateFactor = RootConstants.resolveSwitchAnimRateFactor(rate, customRate),
            )
        },
    ) {
        item(key = "animation_rate") {
            AnimationRateCard(
                enabled = animEnable,
                rate = rate,
                customRate = customRate,
                onRateChange = { value ->
                    rate = value
                    saveConfig(RootConstants.KEY_HOOK_SWITCH_ANIM_RATE, value)
                },
                onCustomRateClick = { showDurationDialog = true },
            )
        }
        item(key = "animation_category_title") {
            SmallTitle(text = stringResource(R.string.title_anim_pick_by_style))
        }
        item(key = "animation_categories") {
            AnimationCategoryChips(selected = category, onSelect = { category = it })
        }
        item(key = "animation_options") {
            Card(modifier = Modifier.settingsCard()) {
                Column {
                    // 「无动画」不属于任何风格分类，固定在第一行。
                    RadioButtonPreference(
                        title = stringResource(id = R.string.option_anim_none),
                        selected = !animEnable,
                        onClick = {
                            animEnable = false
                            saveConfig(RootConstants.KEY_HOOK_ANIM_ENABLE, false)
                        }
                    )
                    YoYoPresets.registry.keys.filter(category::contains).forEach { key ->
                        val labelRes = animationLabelRes(key)
                        RadioButtonPreference(
                            title = if (labelRes != null) stringResource(id = labelRes) else key,
                            selected = animEnable && animId == key,
                            onClick = {
                                animEnable = true
                                saveConfig(RootConstants.KEY_HOOK_ANIM_ENABLE, true)
                                animId = key
                                saveConfig(RootConstants.KEY_HOOK_ANIM_ID, key)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AnimationRateCard(
    enabled: Boolean,
    rate: String,
    customRate: Float,
    onRateChange: (String) -> Unit,
    onCustomRateClick: () -> Unit,
) {
    val rateValues = listOf(
        RootConstants.SWITCH_ANIM_RATE_SWIFT,
        RootConstants.SWITCH_ANIM_RATE_MODERATE,
        RootConstants.SWITCH_ANIM_RATE_ELEGANT,
        RootConstants.SWITCH_ANIM_RATE_CUSTOM,
    )
    val rateLabels = listOf(
        stringResource(id = R.string.option_switch_anim_rate_swift),
        stringResource(id = R.string.option_switch_anim_rate_moderate),
        stringResource(id = R.string.option_switch_anim_rate_elegant),
        stringResource(id = R.string.option_switch_anim_rate_custom),
    )
    Card(modifier = Modifier.settingsCard()) {
        Column {
            OverlayDropdownPreference(
                title = stringResource(id = R.string.title_switch_anim_rate),
                items = rateLabels,
                selectedIndex = rateValues.indexOf(rate).coerceAtLeast(0),
                enabled = enabled,
                onSelectedIndexChange = { index -> onRateChange(rateValues[index]) }
            )
            AnimatedVisibility(
                visible = rate == RootConstants.SWITCH_ANIM_RATE_CUSTOM,
                enter = SectionEnter,
                exit = SectionExit
            ) {
                ArrowPreference(
                    title = stringResource(id = R.string.title_switch_anim_custom_rate),
                    enabled = enabled,
                    endActions = {
                        Text(
                            String.format("%.1f", customRate) + "x",
                            fontSize = MiuixTheme.textStyles.body2.fontSize,
                            color = if (enabled) {
                                MiuixTheme.colorScheme.onSurfaceVariantActions
                            } else {
                                MiuixTheme.colorScheme.disabledOnSecondaryVariant
                            }
                        )
                    },
                    onClick = onCustomRateClick
                )
            }
        }
    }
}

@Composable
private fun AnimationCategoryChips(
    selected: LyricAnimationCategory,
    onSelect: (LyricAnimationCategory) -> Unit,
) {
    // 一行横向滑动；首尾留白与页面卡片的左右边距一致。
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(LYRIC_ANIMATION_CATEGORY_ROW_TEST_TAG)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp)
            .padding(bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        LyricAnimationCategory.entries.forEach { entry ->
            OptionChip(
                label = stringResource(entry.labelRes),
                selected = entry == selected,
                onClick = { onSelect(entry) },
            )
        }
    }
}
