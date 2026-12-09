package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.media

import android.content.SharedPreferences
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.ui.component.SectionEnter
import com.juren233.hyperlyricsenhanced.ui.component.SectionExit
import com.juren233.hyperlyricsenhanced.ui.component.settingsCard
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.media.MediaCardSurface.Companion.BACKGROUND_BLURRED_COVER
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.media.MediaCardSurface.Companion.BACKGROUND_LINEAR_GRADIENT
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.media.MediaCardSurface.Companion.BACKGROUND_SOFT_COVER
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.media.MediaCardSurface.Companion.BACKGROUND_SYSTEM
import com.juren233.hyperlyricsenhanced.ui.component.preference.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import com.juren233.hyperlyricsenhanced.ui.component.preference.OverlayDropdownPreference
import com.juren233.hyperlyricsenhanced.ui.component.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

/** 一个分页（通知中心或超级岛展开态）的设置值：从配置读出，改动时写回并同步给系统界面。 */
@Stable
internal class MediaCardSurfaceState(
    val surface: MediaCardSurface,
    prefs: SharedPreferences,
    private val save: (String, Any) -> Unit,
) {
    private fun SharedPreferences.int(key: String, default: Int, range: IntRange) =
        getInt(key, default).coerceIn(range)

    var backgroundStyle by mutableIntStateOf(
        prefs.int(surface.backgroundStyleKey, surface.defaultBackgroundStyle, MediaCardSurface.BACKGROUND_STYLES)
    )
        private set
    var cardTheme by mutableIntStateOf(prefs.getInt(surface.cardThemeKey, surface.defaultCardTheme))
        private set
    var flowMode by mutableIntStateOf(prefs.getInt(surface.flowModeKey, surface.defaultFlowMode))
        private set
    var flowPauseRestore by mutableStateOf(
        surface.flowPauseRestoreKey?.let { prefs.getBoolean(it, surface.defaultFlowPauseRestore) }
            ?: surface.defaultFlowPauseRestore
    )
        private set
    var softCoverTone by mutableIntStateOf(prefs.getInt(surface.softCoverToneKey, surface.defaultSoftCoverTone))
        private set
    var blur by mutableIntStateOf(prefs.int(surface.blurKey, surface.defaultBlur, MediaCardSurface.BLUR_RANGE))
        private set
    var autoInvert by mutableStateOf(prefs.getBoolean(surface.autoInvertKey, surface.defaultAutoInvert))
        private set
    var colorAnimation by mutableStateOf(prefs.getBoolean(surface.colorAnimationKey, surface.defaultColorAnimation))
        private set
    var coverStyle by mutableIntStateOf(
        prefs.int(surface.coverStyleKey, surface.defaultCoverStyle, MediaCardSurface.COVER_STYLES)
    )
        private set
    var hideCoverSource by mutableStateOf(prefs.getBoolean(surface.hideCoverSourceKey, surface.defaultHideCoverSource))
        private set
    var hideDeviceSwitch by mutableStateOf(prefs.getBoolean(surface.hideDeviceSwitchKey, surface.defaultHideDeviceSwitch))
        private set

    fun updateBackgroundStyle(value: Int) { backgroundStyle = value; save(surface.backgroundStyleKey, value) }
    fun updateCardTheme(value: Int) { cardTheme = value; save(surface.cardThemeKey, value) }
    fun updateFlowMode(value: Int) { flowMode = value; save(surface.flowModeKey, value) }
    fun updateFlowPauseRestore(value: Boolean) {
        val key = surface.flowPauseRestoreKey ?: return
        flowPauseRestore = value
        save(key, value)
    }
    fun updateSoftCoverTone(value: Int) { softCoverTone = value; save(surface.softCoverToneKey, value) }
    fun updateBlur(value: Int) { blur = value; save(surface.blurKey, value) }
    fun updateAutoInvert(value: Boolean) { autoInvert = value; save(surface.autoInvertKey, value) }
    fun updateColorAnimation(value: Boolean) { colorAnimation = value; save(surface.colorAnimationKey, value) }
    fun updateCoverStyle(value: Int) { coverStyle = value; save(surface.coverStyleKey, value) }
    fun updateHideCoverSource(value: Boolean) { hideCoverSource = value; save(surface.hideCoverSourceKey, value) }
    fun updateHideDeviceSwitch(value: Boolean) { hideDeviceSwitch = value; save(surface.hideDeviceSwitchKey, value) }
}

/** 一个分页的内容：「背景」一组、「封面与按钮」一组（卡片预览随标签栏固定在页面顶部）。只跟某种背景有关的项随背景样式展开收起。 */
@Composable
internal fun MediaCardSurfaceSettings(state: MediaCardSurfaceState) {
    val surface = state.surface
    Column {
        SmallTitle(text = stringResource(R.string.media_card_group_background))
        Card(modifier = Modifier.settingsCard()) {
            OverlayDropdownPreference(
                title = stringResource(R.string.media_card_background_style),
                items = listOf(
                    stringResource(R.string.media_card_option_system_default),
                    stringResource(R.string.option_notification_media_background_cover_art),
                    stringResource(R.string.option_notification_media_background_blurred_cover),
                    stringResource(R.string.option_notification_media_background_radial_gradient),
                    stringResource(R.string.option_notification_media_background_linear_gradient),
                    stringResource(R.string.option_notification_media_background_soft_cover),
                ),
                selectedIndex = state.backgroundStyle,
                onSelectedIndexChange = state::updateBackgroundStyle,
            )
            val systemBackground = state.backgroundStyle == BACKGROUND_SYSTEM
            // 系统默认背景：明暗跟流光都叠在系统背景上。
            AnimatedVisibility(visible = systemBackground, enter = SectionEnter, exit = SectionExit) {
                Column {
                    OverlayDropdownPreference(
                        title = stringResource(R.string.media_card_background_tone),
                        items = listOf(
                            stringResource(R.string.option_media_card_theme_follow_system),
                            stringResource(R.string.option_media_card_theme_always_light),
                            stringResource(R.string.option_media_card_theme_always_dark),
                        ),
                        selectedIndex = MediaCardSurface.CARD_THEMES.indexOf(state.cardTheme).coerceAtLeast(0),
                        onSelectedIndexChange = { state.updateCardTheme(MediaCardSurface.CARD_THEMES[it]) },
                    )
                    OverlayDropdownPreference(
                        title = stringResource(R.string.media_card_flow),
                        items = listOf(
                            stringResource(R.string.media_card_option_off),
                            stringResource(R.string.media_card_option_flow_dynamic),
                            stringResource(R.string.media_card_option_flow_cover_color),
                            stringResource(R.string.media_card_option_flow_cover),
                        ),
                        selectedIndex = surface.flowModeValues.indexOf(state.flowMode).coerceAtLeast(0),
                        onSelectedIndexChange = { state.updateFlowMode(surface.flowModeValues[it]) },
                    )
                    AnimatedVisibility(
                        visible = surface.showsFlowPauseSwitch(state.flowMode),
                        enter = SectionEnter,
                        exit = SectionExit,
                    ) {
                        SwitchPreference(
                            title = stringResource(R.string.media_card_flow_stop_on_pause),
                            summary = stringResource(R.string.media_card_flow_stop_on_pause_summary),
                            checked = state.flowPauseRestore,
                            onCheckedChange = state::updateFlowPauseRestore,
                        )
                    }
                }
            }
            AnimatedVisibility(
                visible = state.backgroundStyle == BACKGROUND_SOFT_COVER,
                enter = SectionEnter,
                exit = SectionExit,
            ) {
                OverlayDropdownPreference(
                    title = stringResource(R.string.media_card_background_tone),
                    items = listOf(
                        stringResource(R.string.option_media_soft_cover_tone_light),
                        stringResource(R.string.option_media_soft_cover_tone_dark),
                    ),
                    selectedIndex = MediaCardSurface.SOFT_COVER_TONES.indexOf(state.softCoverTone).coerceAtLeast(0),
                    onSelectedIndexChange = { state.updateSoftCoverTone(MediaCardSurface.SOFT_COVER_TONES[it]) },
                )
            }
            AnimatedVisibility(
                visible = state.backgroundStyle == BACKGROUND_BLURRED_COVER,
                enter = SectionEnter,
                exit = SectionExit,
            ) {
                BlurSlider(value = state.blur, onValueChange = state::updateBlur)
            }
            AnimatedVisibility(
                visible = state.backgroundStyle == BACKGROUND_LINEAR_GRADIENT,
                enter = SectionEnter,
                exit = SectionExit,
            ) {
                SwitchPreference(
                    title = stringResource(R.string.media_card_light_cover_invert),
                    summary = stringResource(R.string.media_card_light_cover_invert_summary),
                    checked = state.autoInvert,
                    onCheckedChange = state::updateAutoInvert,
                )
            }
            AnimatedVisibility(visible = !systemBackground, enter = SectionEnter, exit = SectionExit) {
                SwitchPreference(
                    title = stringResource(R.string.media_card_background_crossfade),
                    checked = state.colorAnimation,
                    onCheckedChange = state::updateColorAnimation,
                )
            }
        }
        SmallTitle(text = stringResource(R.string.media_card_group_cover))
        Card(modifier = Modifier.settingsCard()) {
            OverlayDropdownPreference(
                title = stringResource(R.string.media_card_cover_style),
                items = listOf(
                    stringResource(R.string.media_card_option_system_default),
                    stringResource(R.string.option_audio_cover_style_short_circle),
                    stringResource(R.string.option_audio_cover_style_short_rotating),
                    stringResource(R.string.media_card_option_hidden),
                ),
                selectedIndex = state.coverStyle,
                onSelectedIndexChange = state::updateCoverStyle,
            )
            SwitchPreference(
                title = stringResource(R.string.media_card_hide_cover_app_icon),
                checked = state.hideCoverSource,
                onCheckedChange = state::updateHideCoverSource,
            )
            SwitchPreference(
                title = stringResource(R.string.title_hide_media_device_switch),
                checked = state.hideDeviceSwitch,
                onCheckedChange = state::updateHideDeviceSwitch,
            )
        }
    }
}

@Composable
private fun BlurSlider(value: Int, onValueChange: (Int) -> Unit) {
    var sliderValue by remember(value) { mutableIntStateOf(value) }
    BasicComponent(
        title = stringResource(R.string.media_card_blur),
        endActions = {
            Text(
                text = sliderValue.toString(),
                fontSize = MiuixTheme.textStyles.body2.fontSize,
                color = MiuixTheme.colorScheme.onSurfaceVariantActions,
            )
        },
        bottomAction = {
            Slider(
                value = sliderValue.toFloat(),
                onValueChange = {
                    sliderValue = it.roundToInt().coerceIn(MediaCardSurface.BLUR_RANGE)
                },
                onValueChangeFinished = { onValueChange(sliderValue) },
                valueRange = MediaCardSurface.BLUR_RANGE.first.toFloat()..MediaCardSurface.BLUR_RANGE.last.toFloat(),
                steps = MediaCardSurface.BLUR_RANGE.last - MediaCardSurface.BLUR_RANGE.first - 1,
            )
        },
    )
}
