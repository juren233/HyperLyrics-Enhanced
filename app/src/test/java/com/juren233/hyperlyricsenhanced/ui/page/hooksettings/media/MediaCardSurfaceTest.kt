package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.media

import com.juren233.hyperlyricsenhanced.common.RootConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 页面改版只换了界面，每个选项写进去的存储键和取值必须和改版前一致，否则已有设置会错位。 */
class MediaCardSurfaceTest {
    private val notification = MediaCardSurface.NotificationCenter
    private val island = MediaCardSurface.IslandExpanded

    @Test fun `background style values match both surfaces' constants`() {
        assertEquals(
            listOf(
                RootConstants.NOTIFICATION_MEDIA_BACKGROUND_STYLE_DEFAULT,
                RootConstants.NOTIFICATION_MEDIA_BACKGROUND_STYLE_COVER_ART,
                RootConstants.NOTIFICATION_MEDIA_BACKGROUND_STYLE_BLURRED_COVER,
                RootConstants.NOTIFICATION_MEDIA_BACKGROUND_STYLE_RADIAL_GRADIENT,
                RootConstants.NOTIFICATION_MEDIA_BACKGROUND_STYLE_LINEAR_GRADIENT,
                RootConstants.NOTIFICATION_MEDIA_BACKGROUND_STYLE_SOFT_COVER,
            ),
            MediaCardSurface.BACKGROUND_STYLES.toList(),
        )
        assertEquals(
            listOf(
                RootConstants.ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_DEFAULT,
                RootConstants.ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_COVER_ART,
                RootConstants.ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_BLURRED_COVER,
                RootConstants.ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_RADIAL_GRADIENT,
                RootConstants.ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_LINEAR_GRADIENT,
                RootConstants.ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_SOFT_COVER,
            ),
            MediaCardSurface.BACKGROUND_STYLES.toList(),
        )
        assertEquals(RootConstants.NOTIFICATION_MEDIA_BACKGROUND_STYLE_DEFAULT, MediaCardSurface.BACKGROUND_SYSTEM)
        assertEquals(RootConstants.NOTIFICATION_MEDIA_BACKGROUND_STYLE_COVER_ART, MediaCardSurface.BACKGROUND_COVER_ART)
        assertEquals(RootConstants.NOTIFICATION_MEDIA_BACKGROUND_STYLE_BLURRED_COVER, MediaCardSurface.BACKGROUND_BLURRED_COVER)
        assertEquals(RootConstants.NOTIFICATION_MEDIA_BACKGROUND_STYLE_RADIAL_GRADIENT, MediaCardSurface.BACKGROUND_RADIAL_GRADIENT)
        assertEquals(RootConstants.NOTIFICATION_MEDIA_BACKGROUND_STYLE_LINEAR_GRADIENT, MediaCardSurface.BACKGROUND_LINEAR_GRADIENT)
        assertEquals(RootConstants.NOTIFICATION_MEDIA_BACKGROUND_STYLE_SOFT_COVER, MediaCardSurface.BACKGROUND_SOFT_COVER)
    }

    @Test fun `cover style values match both surfaces' constants`() {
        assertEquals(
            listOf(
                RootConstants.NOTIFICATION_MEDIA_COVER_STYLE_DEFAULT,
                RootConstants.NOTIFICATION_MEDIA_COVER_STYLE_CIRCLE,
                RootConstants.NOTIFICATION_MEDIA_COVER_STYLE_ROTATING_CIRCLE,
                RootConstants.NOTIFICATION_MEDIA_COVER_STYLE_HIDDEN,
            ),
            MediaCardSurface.COVER_STYLES.toList(),
        )
        assertEquals(
            listOf(
                RootConstants.ISLAND_EXPANDED_MEDIA_COVER_STYLE_DEFAULT,
                RootConstants.ISLAND_EXPANDED_MEDIA_COVER_STYLE_CIRCLE,
                RootConstants.ISLAND_EXPANDED_MEDIA_COVER_STYLE_ROTATING_CIRCLE,
                RootConstants.ISLAND_EXPANDED_MEDIA_COVER_STYLE_HIDDEN,
            ),
            MediaCardSurface.COVER_STYLES.toList(),
        )
    }

    @Test fun `flow modes keep the old stored values, only the order on screen changed`() {
        // 改版前界面顺序是 动态 / 封面色 / 封面流光 / 关闭，现在把「关闭」挪到最前，取值不变。
        assertEquals(
            listOf(
                RootConstants.NOTIFICATION_MEDIA_AMBIENT_FLOW_MODE_DISABLED,
                RootConstants.NOTIFICATION_MEDIA_AMBIENT_FLOW_MODE_DYNAMIC,
                RootConstants.NOTIFICATION_MEDIA_AMBIENT_FLOW_MODE_COVER_COLOR,
                RootConstants.NOTIFICATION_MEDIA_AMBIENT_FLOW_MODE_CUSTOM_FULL,
            ),
            notification.flowModeValues,
        )
        assertEquals(
            listOf(
                RootConstants.ISLAND_EXPANDED_MEDIA_AMBIENT_FLOW_MODE_DISABLED,
                RootConstants.ISLAND_EXPANDED_MEDIA_AMBIENT_FLOW_MODE_DEFAULT,
                RootConstants.ISLAND_EXPANDED_MEDIA_AMBIENT_FLOW_MODE_COVER_COLOR,
                RootConstants.ISLAND_EXPANDED_MEDIA_AMBIENT_FLOW_MODE_CUSTOM_FULL,
            ),
            island.flowModeValues,
        )
        MediaCardSurface.entries.forEach { surface ->
            assertEquals(4, surface.flowModeValues.toSet().size)
            assertTrue(surface.defaultFlowMode in surface.flowModeValues)
        }
    }

    @Test fun `theme and soft cover tone values are unchanged`() {
        assertEquals(
            listOf(
                RootConstants.MEDIA_CARD_THEME_FOLLOW_SYSTEM,
                RootConstants.MEDIA_CARD_THEME_ALWAYS_LIGHT,
                RootConstants.MEDIA_CARD_THEME_ALWAYS_DARK,
            ),
            MediaCardSurface.CARD_THEMES,
        )
        assertEquals(
            listOf(RootConstants.MEDIA_SOFT_COVER_TONE_LIGHT, RootConstants.MEDIA_SOFT_COVER_TONE_DARK),
            MediaCardSurface.SOFT_COVER_TONES,
        )
    }

    @Test fun `notification center keys and defaults are the ones the old page wrote`() {
        with(notification) {
            assertEquals(RootConstants.KEY_HOOK_NOTIFICATION_MEDIA_BACKGROUND_STYLE, backgroundStyleKey)
            assertEquals(RootConstants.DEFAULT_HOOK_NOTIFICATION_MEDIA_BACKGROUND_STYLE, defaultBackgroundStyle)
            assertEquals(RootConstants.KEY_HOOK_NOTIFICATION_MEDIA_CARD_THEME, cardThemeKey)
            assertEquals(RootConstants.DEFAULT_HOOK_NOTIFICATION_MEDIA_CARD_THEME, defaultCardTheme)
            assertEquals(RootConstants.KEY_HOOK_NOTIFICATION_MEDIA_AMBIENT_FLOW_MODE, flowModeKey)
            assertEquals(RootConstants.DEFAULT_HOOK_NOTIFICATION_MEDIA_AMBIENT_FLOW_MODE, defaultFlowMode)
            assertEquals(RootConstants.KEY_HOOK_NOTIFICATION_MEDIA_AMBIENT_FLOW_PAUSE_RESTORE_DEFAULT, flowPauseRestoreKey)
            assertEquals(RootConstants.DEFAULT_HOOK_NOTIFICATION_MEDIA_AMBIENT_FLOW_PAUSE_RESTORE_DEFAULT, defaultFlowPauseRestore)
            assertEquals(RootConstants.KEY_HOOK_NOTIFICATION_MEDIA_SOFT_COVER_TONE, softCoverToneKey)
            assertEquals(RootConstants.DEFAULT_HOOK_NOTIFICATION_MEDIA_SOFT_COVER_TONE, defaultSoftCoverTone)
            assertEquals(RootConstants.KEY_HOOK_NOTIFICATION_MEDIA_BACKGROUND_BLUR, blurKey)
            assertEquals(RootConstants.DEFAULT_HOOK_NOTIFICATION_MEDIA_BACKGROUND_BLUR, defaultBlur)
            assertEquals(RootConstants.KEY_HOOK_NOTIFICATION_MEDIA_BACKGROUND_AUTO_INVERT, autoInvertKey)
            assertEquals(RootConstants.DEFAULT_HOOK_NOTIFICATION_MEDIA_BACKGROUND_AUTO_INVERT, defaultAutoInvert)
            assertEquals(RootConstants.KEY_HOOK_NOTIFICATION_MEDIA_BACKGROUND_COLOR_ANIMATION, colorAnimationKey)
            assertEquals(RootConstants.DEFAULT_HOOK_NOTIFICATION_MEDIA_BACKGROUND_COLOR_ANIMATION, defaultColorAnimation)
            assertEquals(RootConstants.KEY_HOOK_NOTIFICATION_MEDIA_COVER_STYLE, coverStyleKey)
            assertEquals(RootConstants.DEFAULT_HOOK_NOTIFICATION_MEDIA_COVER_STYLE, defaultCoverStyle)
            assertEquals(RootConstants.KEY_HOOK_NOTIFICATION_MEDIA_HIDE_COVER_SOURCE, hideCoverSourceKey)
            assertEquals(RootConstants.DEFAULT_HOOK_NOTIFICATION_MEDIA_HIDE_COVER_SOURCE, defaultHideCoverSource)
            assertEquals(RootConstants.KEY_HOOK_NOTIFICATION_MEDIA_HIDE_DEVICE_SWITCH, hideDeviceSwitchKey)
            assertEquals(RootConstants.DEFAULT_HOOK_NOTIFICATION_MEDIA_HIDE_DEVICE_SWITCH, defaultHideDeviceSwitch)
        }
    }

    @Test fun `expanded island keys and defaults are the ones the old page wrote`() {
        with(island) {
            assertEquals(RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE, backgroundStyleKey)
            assertEquals(RootConstants.DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE, defaultBackgroundStyle)
            assertEquals(RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_CARD_THEME, cardThemeKey)
            assertEquals(RootConstants.DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_CARD_THEME, defaultCardTheme)
            assertEquals(RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_AMBIENT_FLOW_MODE, flowModeKey)
            assertEquals(RootConstants.DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_AMBIENT_FLOW_MODE, defaultFlowMode)
            assertNull(flowPauseRestoreKey)
            assertEquals(RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_SOFT_COVER_TONE, softCoverToneKey)
            assertEquals(RootConstants.DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_SOFT_COVER_TONE, defaultSoftCoverTone)
            assertEquals(RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_BLUR, blurKey)
            assertEquals(RootConstants.DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_BLUR, defaultBlur)
            assertEquals(RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_AUTO_INVERT, autoInvertKey)
            assertEquals(RootConstants.DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_AUTO_INVERT, defaultAutoInvert)
            assertEquals(RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_COLOR_ANIMATION, colorAnimationKey)
            assertEquals(RootConstants.DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_COLOR_ANIMATION, defaultColorAnimation)
            assertEquals(RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_COVER_STYLE, coverStyleKey)
            assertEquals(RootConstants.DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_COVER_STYLE, defaultCoverStyle)
            assertEquals(RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_HIDE_COVER_SOURCE, hideCoverSourceKey)
            assertEquals(RootConstants.DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_HIDE_COVER_SOURCE, defaultHideCoverSource)
            assertEquals(RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_HIDE_DEVICE_SWITCH, hideDeviceSwitchKey)
            assertEquals(RootConstants.DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_HIDE_DEVICE_SWITCH, defaultHideDeviceSwitch)
        }
    }

    @Test fun `pause switch shows only for dynamic and cover colour flow on the notification center`() {
        assertFalse(notification.showsFlowPauseSwitch(RootConstants.NOTIFICATION_MEDIA_AMBIENT_FLOW_MODE_DISABLED))
        assertTrue(notification.showsFlowPauseSwitch(RootConstants.NOTIFICATION_MEDIA_AMBIENT_FLOW_MODE_DYNAMIC))
        assertTrue(notification.showsFlowPauseSwitch(RootConstants.NOTIFICATION_MEDIA_AMBIENT_FLOW_MODE_COVER_COLOR))
        assertFalse(notification.showsFlowPauseSwitch(RootConstants.NOTIFICATION_MEDIA_AMBIENT_FLOW_MODE_CUSTOM_FULL))
        island.flowModeValues.forEach { assertFalse(island.showsFlowPauseSwitch(it)) }
    }
}
