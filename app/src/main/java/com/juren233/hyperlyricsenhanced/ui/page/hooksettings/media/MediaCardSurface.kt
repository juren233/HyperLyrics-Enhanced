package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.media

import androidx.annotation.StringRes
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.RootConstants

/**
 * 媒体通知卡片页的一个分页：通知中心或超级岛展开态。两边的设置项一一对应，只有存储键、
 * 默认值和流光取值不同，界面共用 [MediaCardSurfaceSettings]。
 */
internal enum class MediaCardSurface(
    @param:StringRes val label: Int,
    val backgroundStyleKey: String,
    val defaultBackgroundStyle: Int,
    val cardThemeKey: String,
    val defaultCardTheme: Int,
    val flowModeKey: String,
    val defaultFlowMode: Int,
    /** 依次对应「关闭 / 动态流光 / 封面色流光 / 封面流光」。 */
    val flowModeValues: List<Int>,
    /** 暂停时停止流光；只有通知中心有。 */
    val flowPauseRestoreKey: String?,
    val defaultFlowPauseRestore: Boolean,
    val softCoverToneKey: String,
    val defaultSoftCoverTone: Int,
    val blurKey: String,
    val defaultBlur: Int,
    val autoInvertKey: String,
    val defaultAutoInvert: Boolean,
    val colorAnimationKey: String,
    val defaultColorAnimation: Boolean,
    val coverStyleKey: String,
    val defaultCoverStyle: Int,
    val hideCoverSourceKey: String,
    val defaultHideCoverSource: Boolean,
    val hideDeviceSwitchKey: String,
    val defaultHideDeviceSwitch: Boolean,
) {
    NotificationCenter(
        label = R.string.media_card_tab_notification_center,
        backgroundStyleKey = RootConstants.KEY_HOOK_NOTIFICATION_MEDIA_BACKGROUND_STYLE,
        defaultBackgroundStyle = RootConstants.DEFAULT_HOOK_NOTIFICATION_MEDIA_BACKGROUND_STYLE,
        cardThemeKey = RootConstants.KEY_HOOK_NOTIFICATION_MEDIA_CARD_THEME,
        defaultCardTheme = RootConstants.DEFAULT_HOOK_NOTIFICATION_MEDIA_CARD_THEME,
        flowModeKey = RootConstants.KEY_HOOK_NOTIFICATION_MEDIA_AMBIENT_FLOW_MODE,
        defaultFlowMode = RootConstants.DEFAULT_HOOK_NOTIFICATION_MEDIA_AMBIENT_FLOW_MODE,
        flowModeValues = listOf(
            RootConstants.NOTIFICATION_MEDIA_AMBIENT_FLOW_MODE_DISABLED,
            RootConstants.NOTIFICATION_MEDIA_AMBIENT_FLOW_MODE_DYNAMIC,
            RootConstants.NOTIFICATION_MEDIA_AMBIENT_FLOW_MODE_COVER_COLOR,
            RootConstants.NOTIFICATION_MEDIA_AMBIENT_FLOW_MODE_CUSTOM_FULL,
        ),
        flowPauseRestoreKey = RootConstants.KEY_HOOK_NOTIFICATION_MEDIA_AMBIENT_FLOW_PAUSE_RESTORE_DEFAULT,
        defaultFlowPauseRestore = RootConstants.DEFAULT_HOOK_NOTIFICATION_MEDIA_AMBIENT_FLOW_PAUSE_RESTORE_DEFAULT,
        softCoverToneKey = RootConstants.KEY_HOOK_NOTIFICATION_MEDIA_SOFT_COVER_TONE,
        defaultSoftCoverTone = RootConstants.DEFAULT_HOOK_NOTIFICATION_MEDIA_SOFT_COVER_TONE,
        blurKey = RootConstants.KEY_HOOK_NOTIFICATION_MEDIA_BACKGROUND_BLUR,
        defaultBlur = RootConstants.DEFAULT_HOOK_NOTIFICATION_MEDIA_BACKGROUND_BLUR,
        autoInvertKey = RootConstants.KEY_HOOK_NOTIFICATION_MEDIA_BACKGROUND_AUTO_INVERT,
        defaultAutoInvert = RootConstants.DEFAULT_HOOK_NOTIFICATION_MEDIA_BACKGROUND_AUTO_INVERT,
        colorAnimationKey = RootConstants.KEY_HOOK_NOTIFICATION_MEDIA_BACKGROUND_COLOR_ANIMATION,
        defaultColorAnimation = RootConstants.DEFAULT_HOOK_NOTIFICATION_MEDIA_BACKGROUND_COLOR_ANIMATION,
        coverStyleKey = RootConstants.KEY_HOOK_NOTIFICATION_MEDIA_COVER_STYLE,
        defaultCoverStyle = RootConstants.DEFAULT_HOOK_NOTIFICATION_MEDIA_COVER_STYLE,
        hideCoverSourceKey = RootConstants.KEY_HOOK_NOTIFICATION_MEDIA_HIDE_COVER_SOURCE,
        defaultHideCoverSource = RootConstants.DEFAULT_HOOK_NOTIFICATION_MEDIA_HIDE_COVER_SOURCE,
        hideDeviceSwitchKey = RootConstants.KEY_HOOK_NOTIFICATION_MEDIA_HIDE_DEVICE_SWITCH,
        defaultHideDeviceSwitch = RootConstants.DEFAULT_HOOK_NOTIFICATION_MEDIA_HIDE_DEVICE_SWITCH,
    ),
    IslandExpanded(
        label = R.string.media_card_tab_island_expanded,
        backgroundStyleKey = RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE,
        defaultBackgroundStyle = RootConstants.DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE,
        cardThemeKey = RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_CARD_THEME,
        defaultCardTheme = RootConstants.DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_CARD_THEME,
        flowModeKey = RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_AMBIENT_FLOW_MODE,
        defaultFlowMode = RootConstants.DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_AMBIENT_FLOW_MODE,
        flowModeValues = listOf(
            RootConstants.ISLAND_EXPANDED_MEDIA_AMBIENT_FLOW_MODE_DISABLED,
            RootConstants.ISLAND_EXPANDED_MEDIA_AMBIENT_FLOW_MODE_DEFAULT,
            RootConstants.ISLAND_EXPANDED_MEDIA_AMBIENT_FLOW_MODE_COVER_COLOR,
            RootConstants.ISLAND_EXPANDED_MEDIA_AMBIENT_FLOW_MODE_CUSTOM_FULL,
        ),
        flowPauseRestoreKey = null,
        defaultFlowPauseRestore = false,
        softCoverToneKey = RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_SOFT_COVER_TONE,
        defaultSoftCoverTone = RootConstants.DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_SOFT_COVER_TONE,
        blurKey = RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_BLUR,
        defaultBlur = RootConstants.DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_BLUR,
        autoInvertKey = RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_AUTO_INVERT,
        defaultAutoInvert = RootConstants.DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_AUTO_INVERT,
        colorAnimationKey = RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_COLOR_ANIMATION,
        defaultColorAnimation = RootConstants.DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_COLOR_ANIMATION,
        coverStyleKey = RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_COVER_STYLE,
        defaultCoverStyle = RootConstants.DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_COVER_STYLE,
        hideCoverSourceKey = RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_HIDE_COVER_SOURCE,
        defaultHideCoverSource = RootConstants.DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_HIDE_COVER_SOURCE,
        hideDeviceSwitchKey = RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_HIDE_DEVICE_SWITCH,
        defaultHideDeviceSwitch = RootConstants.DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_HIDE_DEVICE_SWITCH,
    );

    /** 「暂停时停止流光」只在动态流光和封面色流光下有意义。 */
    fun showsFlowPauseSwitch(flowMode: Int): Boolean =
        flowPauseRestoreKey != null && (flowMode == flowModeValues[1] || flowMode == flowModeValues[2])

    companion object {
        /** 背景样式依次为「系统默认 / 拼贴封面 / 模糊封面 / 径向渐变 / 线性渐变 / 柔光封面」，两边取值相同。 */
        const val BACKGROUND_SYSTEM = 0
        const val BACKGROUND_COVER_ART = 1
        const val BACKGROUND_BLURRED_COVER = 2
        const val BACKGROUND_RADIAL_GRADIENT = 3
        const val BACKGROUND_LINEAR_GRADIENT = 4
        const val BACKGROUND_SOFT_COVER = 5
        val BACKGROUND_STYLES = BACKGROUND_SYSTEM..BACKGROUND_SOFT_COVER

        /** 封面样式依次为「系统默认 / 圆形 / 旋转圆形 / 隐藏」，两边取值相同。 */
        val COVER_STYLES = 0..3

        val CARD_THEMES = listOf(
            RootConstants.MEDIA_CARD_THEME_FOLLOW_SYSTEM,
            RootConstants.MEDIA_CARD_THEME_ALWAYS_LIGHT,
            RootConstants.MEDIA_CARD_THEME_ALWAYS_DARK,
        )
        val SOFT_COVER_TONES = listOf(
            RootConstants.MEDIA_SOFT_COVER_TONE_LIGHT,
            RootConstants.MEDIA_SOFT_COVER_TONE_DARK,
        )
        val BLUR_RANGE = 1..20
    }
}
