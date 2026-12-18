/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.aod

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.lyric.AppleLyricsBlurPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 锁屏 AOD / 自定义 AOD 设置页改版后，设置的存储键、默认值、取值范围和写入键与改版前一致。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class AodSettingsStateTest {

    private lateinit var prefs: SharedPreferences
    private val saved = mutableListOf<Pair<String, Any>>()

    @Before
    fun setUp() {
        prefs = RuntimeEnvironment.getApplication()
            .getSharedPreferences("aod_settings_state_test", Context.MODE_PRIVATE)
        prefs.edit(commit = true) { clear() }
        saved.clear()
    }

    private fun state(spec: AodSettingsSpec) = AodSettingsState(spec, prefs) { key, value -> saved += key to value }

    @Test
    fun `lock screen spec keeps its storage keys and has no song info`() {
        val spec = AodSettingsSpec.LockScreen
        assertEquals(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_MAIN_TEXT_SIZE, spec.mainTextSizeKey)
        assertEquals(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_BACKING_TEXT_SIZE, spec.backingTextSizeKey)
        assertEquals(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_TRANSLATION_TEXT_SIZE, spec.translationTextSizeKey)
        assertEquals(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_SHOW_NEXT_LYRIC, spec.showNextLyricKey)
        assertEquals(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_NEXT_LYRIC_STYLE, spec.nextLyricStyleKey)
        assertEquals(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_DUET_LYRICS, spec.duetLyricsKey)
        assertEquals(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_PAUSE_STYLE, spec.pauseStyleKey)
        assertEquals(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_TRANSLATION_DISPLAY, spec.translationDisplayKey)
        assertEquals(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_WORD_SYNC_EFFECT, spec.wordSyncEffectKey)
        assertEquals(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STYLE, spec.styleKey)
        assertTrue(spec.hasStyleSelector)
        assertEquals(RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_MAIN_TEXT_SIZE, spec.defaultMainTextSize)
        assertEquals(RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_BACKING_TEXT_SIZE, spec.defaultBackingTextSize)
        assertEquals(RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_TRANSLATION_TEXT_SIZE, spec.defaultTranslationTextSize)
        assertFalse(spec.hasSongInfo)
        assertTrue(spec.hasDynamicEffects)
    }

    @Test
    fun `classic spec keeps its storage keys including song info`() {
        val spec = AodSettingsSpec.Classic
        assertEquals(RootConstants.KEY_HOOK_CLASSIC_AOD_MAIN_TEXT_SIZE, spec.mainTextSizeKey)
        assertEquals(RootConstants.KEY_HOOK_CLASSIC_AOD_TRANSLATION_DISPLAY, spec.translationDisplayKey)
        assertEquals(RootConstants.KEY_HOOK_CLASSIC_AOD_SONG_INFO_DISPLAY_STYLE, spec.songInfoDisplayStyleKey)
        assertEquals(RootConstants.KEY_HOOK_CLASSIC_AOD_SONG_INFO_FORMAT, spec.songInfoFormatKey)
        assertEquals(RootConstants.KEY_HOOK_CLASSIC_AOD_SONG_INFO_POSITION, spec.songInfoPositionKey)
        assertEquals(RootConstants.KEY_HOOK_CLASSIC_AOD_SONG_INFO_TEXT_SIZE, spec.songInfoTextSizeKey)
        assertEquals(RootConstants.KEY_HOOK_CLASSIC_AOD_SONG_INFO_SHOW_ICON, spec.songInfoShowIconKey)
        assertEquals(RootConstants.DEFAULT_HOOK_CLASSIC_AOD_MAIN_TEXT_SIZE, spec.defaultMainTextSize)
        assertTrue(spec.hasSongInfo)
        assertFalse(spec.hasStyleSelector)
        assertEquals(null, spec.styleKey)
    }

    @Test
    fun `empty prefs read as the existing defaults`() {
        val state = state(AodSettingsSpec.Classic)
        assertEquals(RootConstants.DEFAULT_HOOK_CLASSIC_AOD_MAIN_TEXT_SIZE, state.mainTextSize)
        assertEquals(RootConstants.DEFAULT_HOOK_CLASSIC_AOD_TRANSLATION_TEXT_SIZE, state.translationTextSize)
        assertEquals(RootConstants.DEFAULT_HOOK_AOD_SHOW_NEXT_LYRIC, state.showNextLyric)
        assertEquals(RootConstants.DEFAULT_HOOK_AOD_NEXT_LYRIC_STYLE, state.nextLyricStyle)
        assertEquals(RootConstants.DEFAULT_HOOK_AOD_TRANSLATION_DISPLAY_MODE, state.translationDisplayMode)
        assertFalse(state.translationDisplayed)
        assertEquals(RootConstants.DEFAULT_HOOK_AOD_NEXT_SONG_PREVIEW, state.nextSongPreview)
        assertEquals(RootConstants.DEFAULT_HOOK_AOD_NEXT_SONG_PREVIEW_POSITION, state.nextSongPreviewPosition)
        assertEquals(RootConstants.DEFAULT_HOOK_AOD_HIDE_PURE_MUSIC_PLACEHOLDER, state.hidePureMusicPlaceholder)
        assertEquals(RootConstants.AOD_SONG_INFO_DISPLAY_STYLE_NONE, state.songInfoDisplayStyle)
        assertEquals(RootConstants.DEFAULT_HOOK_CLASSIC_AOD_SONG_INFO_FORMAT, state.songInfoFormat)
        assertEquals(RootConstants.DEFAULT_HOOK_CLASSIC_AOD_SONG_INFO_POSITION, state.songInfoPosition)
        assertEquals(RootConstants.DEFAULT_HOOK_CLASSIC_AOD_SONG_INFO_SHOW_ICON, state.showSongInfoIcon)
    }

    @Test
    fun `out of range sizes are clamped like before`() {
        prefs.edit(commit = true) {
            putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_MAIN_TEXT_SIZE, 99)
            putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_TRANSLATION_TEXT_SIZE, 1)
        }
        val state = state(AodSettingsSpec.LockScreen)
        assertEquals(RootConstants.MAX_HOOK_AOD_MAIN_TEXT_SIZE, state.mainTextSize)
        assertEquals(RootConstants.MIN_HOOK_AOD_TRANSLATION_TEXT_SIZE, state.translationTextSize)
    }

    @Test
    fun `updates write to the spec keys`() {
        val state = state(AodSettingsSpec.Classic)
        state.updateMainTextSize(30)
        state.updateTranslationDisplayMode(RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_TRANSLATION)
        state.updateShowNextLyric(true)
        state.updateSongInfoDisplayStyle(RootConstants.AOD_SONG_INFO_DISPLAY_STYLE_TEXT_EMBEDDED)
        state.updateSongInfoPosition(RootConstants.AOD_SONG_INFO_POSITION_RIGHT)
        state.updateNextSongPreviewPosition(RootConstants.AOD_NEXT_SONG_PREVIEW_POSITION_LEFT)
        state.updateLyricScroll(true)
        assertEquals(
            listOf<Pair<String, Any>>(
                RootConstants.KEY_HOOK_CLASSIC_AOD_MAIN_TEXT_SIZE to 30,
                RootConstants.KEY_HOOK_CLASSIC_AOD_TRANSLATION_DISPLAY to
                    RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_TRANSLATION,
                RootConstants.KEY_HOOK_CLASSIC_AOD_SHOW_NEXT_LYRIC to true,
                RootConstants.KEY_HOOK_CLASSIC_AOD_SONG_INFO_DISPLAY_STYLE to
                    RootConstants.AOD_SONG_INFO_DISPLAY_STYLE_TEXT_EMBEDDED,
                RootConstants.KEY_HOOK_CLASSIC_AOD_SONG_INFO_POSITION to RootConstants.AOD_SONG_INFO_POSITION_RIGHT,
                RootConstants.KEY_HOOK_CLASSIC_AOD_NEXT_SONG_PREVIEW_POSITION to
                    RootConstants.AOD_NEXT_SONG_PREVIEW_POSITION_LEFT,
                RootConstants.KEY_HOOK_CLASSIC_AOD_LYRIC_SCROLL to true,
            ),
            saved,
        )
        assertTrue(state.translationDisplayed)
        assertEquals(30, state.mainTextSize)
    }

    @Test
    fun `lock screen ignores song info updates`() {
        val state = state(AodSettingsSpec.LockScreen)
        state.updateSongInfoDisplayStyle(RootConstants.AOD_SONG_INFO_DISPLAY_STYLE_TEXT_EMBEDDED)
        state.updateSongInfoTextSize(20)
        assertTrue(saved.isEmpty())
        assertEquals(RootConstants.AOD_SONG_INFO_DISPLAY_STYLE_NONE, state.songInfoDisplayStyle)
    }

    @Test
    fun `lock screen aod style defaults to card, sanitizes invalid values, and persists updates`() {
        val defaultState = state(AodSettingsSpec.LockScreen)
        assertEquals(RootConstants.LOCK_SCREEN_AOD_STYLE_CARD, defaultState.aodStyle)
        assertFalse(defaultState.isStandbyStyle)

        defaultState.updateAodStyle(RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY)
        assertEquals(RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY, defaultState.aodStyle)
        assertTrue(defaultState.isStandbyStyle)
        assertEquals(
            listOf<Pair<String, Any>>(
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STYLE to RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
            ),
            saved,
        )

        prefs.edit(commit = true) { putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STYLE, 99) }
        val invalidState = state(AodSettingsSpec.LockScreen)
        assertEquals(RootConstants.LOCK_SCREEN_AOD_STYLE_CARD, invalidState.aodStyle)
        assertFalse(invalidState.isStandbyStyle)

        val classicState = state(AodSettingsSpec.Classic)
        saved.clear()
        classicState.updateAodStyle(RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY)
        classicState.updateStandbyBlurEffect(AppleLyricsBlurPolicy.ADVANCED_MATERIAL)
        classicState.updateStandbyBlurAnimation(true)
        classicState.updateStandbyNativeBlurRadiusRange(2f, 8f)
        classicState.updateStandbyAdvancedBlurRadiusRange(10, 30)
        assertTrue(saved.isEmpty())
        assertFalse(classicState.isStandbyStyle)
    }

    @Test
    fun `standby blur keys exist only on lock screen spec and persist sanitized values`() {
        val lockSpec = AodSettingsSpec.LockScreen
        assertEquals(
            RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_BLUR_EFFECT,
            lockSpec.standbyBlurEffectKey,
        )
        assertEquals(
            RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_BLUR_ANIMATION,
            lockSpec.standbyBlurAnimationKey,
        )
        assertEquals(
            RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NATIVE_BLUR_MIN_RADIUS_DP,
            lockSpec.standbyNativeBlurMinRadiusDpKey,
        )
        assertEquals(
            RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NATIVE_BLUR_MAX_RADIUS_DP,
            lockSpec.standbyNativeBlurMaxRadiusDpKey,
        )
        assertEquals(
            RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ADVANCED_BLUR_MIN_RADIUS_PX,
            lockSpec.standbyAdvancedBlurMinRadiusPxKey,
        )
        assertEquals(
            RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ADVANCED_BLUR_MAX_RADIUS_PX,
            lockSpec.standbyAdvancedBlurMaxRadiusPxKey,
        )

        val classicSpec = AodSettingsSpec.Classic
        assertEquals(null, classicSpec.standbyBlurEffectKey)
        assertEquals(null, classicSpec.standbyBlurAnimationKey)
        assertEquals(null, classicSpec.standbyNativeBlurMinRadiusDpKey)
        assertEquals(null, classicSpec.standbyNativeBlurMaxRadiusDpKey)
        assertEquals(null, classicSpec.standbyAdvancedBlurMinRadiusPxKey)
        assertEquals(null, classicSpec.standbyAdvancedBlurMaxRadiusPxKey)

        val defaultState = state(lockSpec)
        assertEquals(AppleLyricsBlurPolicy.NATIVE, defaultState.standbyBlurEffect)
        assertFalse(defaultState.standbyBlurAnimation)
        assertEquals(3f, defaultState.standbyNativeBlurMinRadiusDp, 0.001f)
        assertEquals(6.5f, defaultState.standbyNativeBlurMaxRadiusDp, 0.001f)
        assertEquals(13, defaultState.standbyAdvancedBlurMinRadiusPx)
        assertEquals(26, defaultState.standbyAdvancedBlurMaxRadiusPx)

        defaultState.updateStandbyBlurEffect(AppleLyricsBlurPolicy.ADVANCED_MATERIAL)
        defaultState.updateStandbyBlurAnimation(true)
        defaultState.updateStandbyNativeBlurRadiusRange(8f, 2f)
        defaultState.updateStandbyAdvancedBlurRadiusRange(40, 120)

        assertEquals(AppleLyricsBlurPolicy.ADVANCED_MATERIAL, defaultState.standbyBlurEffect)
        assertTrue(defaultState.standbyBlurAnimation)
        assertEquals(2f, defaultState.standbyNativeBlurMinRadiusDp, 0.001f)
        assertEquals(8f, defaultState.standbyNativeBlurMaxRadiusDp, 0.001f)
        assertEquals(40, defaultState.standbyAdvancedBlurMinRadiusPx)
        assertEquals(100, defaultState.standbyAdvancedBlurMaxRadiusPx)
        assertEquals(
            listOf<Pair<String, Any>>(
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_BLUR_EFFECT to AppleLyricsBlurPolicy.ADVANCED_MATERIAL,
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_BLUR_ANIMATION to true,
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NATIVE_BLUR_MIN_RADIUS_DP to 2f,
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NATIVE_BLUR_MAX_RADIUS_DP to 8f,
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ADVANCED_BLUR_MIN_RADIUS_PX to 40,
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ADVANCED_BLUR_MAX_RADIUS_PX to 100,
            ),
            saved,
        )
    }

    @Test
    fun `standby clock keys exist only on lock screen spec and enforce defaults and mutual exclusion`() {
        val lockSpec = AodSettingsSpec.LockScreen
        assertEquals(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_MODE, lockSpec.standbyClockModeKey)
        assertEquals(
            RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_SHOW_SECONDS,
            lockSpec.standbyClockShowSecondsKey,
        )
        assertEquals(
            RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_EXTRA_FLAGS,
            lockSpec.standbyClockExtraFlagsKey,
        )

        val classicSpec = AodSettingsSpec.Classic
        assertEquals(null, classicSpec.standbyClockModeKey)
        assertEquals(null, classicSpec.standbyClockShowSecondsKey)
        assertEquals(null, classicSpec.standbyClockExtraFlagsKey)

        val lockState = state(lockSpec)
        assertEquals(RootConstants.STANDBY_CLOCK_MODE_SYSTEM, lockState.standbyClockMode)
        assertFalse(lockState.standbyClockShowSeconds)
        assertEquals(0, lockState.standbyClockExtraFlags)

        lockState.updateStandbyClockMode(RootConstants.STANDBY_CLOCK_MODE_12H)
        lockState.updateStandbyClockShowSeconds(true)
        lockState.toggleStandbyClockExtraFlag(RootConstants.STANDBY_CLOCK_EXTRA_DATE)
        lockState.toggleStandbyClockExtraFlag(RootConstants.STANDBY_CLOCK_EXTRA_MONTH_DAY)
        lockState.toggleStandbyClockExtraFlag(RootConstants.STANDBY_CLOCK_EXTRA_LUNAR)
        lockState.toggleStandbyClockExtraFlag(RootConstants.STANDBY_CLOCK_EXTRA_WEEKDAY)

        assertEquals(RootConstants.STANDBY_CLOCK_MODE_12H, lockState.standbyClockMode)
        assertTrue(lockState.standbyClockShowSeconds)
        assertEquals(
            RootConstants.STANDBY_CLOCK_EXTRA_MONTH_DAY or
                RootConstants.STANDBY_CLOCK_EXTRA_LUNAR or
                RootConstants.STANDBY_CLOCK_EXTRA_WEEKDAY,
            lockState.standbyClockExtraFlags,
        )

        val classicState = state(classicSpec)
        saved.clear()
        classicState.updateStandbyClockMode(RootConstants.STANDBY_CLOCK_MODE_24H)
        classicState.updateStandbyClockShowSeconds(true)
        classicState.toggleStandbyClockExtraFlag(RootConstants.STANDBY_CLOCK_EXTRA_LUNAR)
        assertTrue(saved.isEmpty())
    }

    @Test
    fun `standby lock screen cover tap keys exist only on lock screen spec with expected defaults and sanitization`() {
        val lockSpec = AodSettingsSpec.LockScreen
        assertEquals(
            RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_LOCK_SCREEN_COVER_TAP,
            lockSpec.standbyLockScreenCoverTapKey,
        )
        assertEquals(
            RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_PREVENT_SCREEN_OFF,
            lockSpec.standbyPreventScreenOffKey,
        )
        assertEquals(
            RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_MANUAL_EXIT_MODE,
            lockSpec.standbyManualExitModeKey,
        )

        val classicSpec = AodSettingsSpec.Classic
        assertEquals(null, classicSpec.standbyLockScreenCoverTapKey)
        assertEquals(null, classicSpec.standbyPreventScreenOffKey)
        assertEquals(null, classicSpec.standbyManualExitModeKey)

        val lockState = state(lockSpec)
        assertFalse(lockState.standbyLockScreenCoverTap)
        assertFalse(lockState.standbyPreventScreenOff)
        assertEquals(RootConstants.AOD_STANDBY_MANUAL_EXIT_COVER_TAP, lockState.standbyManualExitMode)

        lockState.updateStandbyLockScreenCoverTap(true)
        lockState.updateStandbyPreventScreenOff(true)
        lockState.updateStandbyManualExitMode(RootConstants.AOD_STANDBY_MANUAL_EXIT_DOUBLE_TAP)
        assertTrue(lockState.standbyLockScreenCoverTap)
        assertTrue(lockState.standbyPreventScreenOff)
        assertEquals(RootConstants.AOD_STANDBY_MANUAL_EXIT_DOUBLE_TAP, lockState.standbyManualExitMode)

        lockState.updateStandbyManualExitMode(999)
        assertEquals(RootConstants.AOD_STANDBY_MANUAL_EXIT_COVER_TAP, lockState.standbyManualExitMode)

        val classicState = state(classicSpec)
        saved.clear()
        classicState.updateStandbyLockScreenCoverTap(true)
        classicState.updateStandbyPreventScreenOff(true)
        classicState.updateStandbyManualExitMode(RootConstants.AOD_STANDBY_MANUAL_EXIT_ANY_TAP)
        assertTrue(saved.isEmpty())
    }

    @Test
    fun `standby orientation defaults to auto on missing key and persists updates on lock screen spec`() {
        val lockState = state(AodSettingsSpec.LockScreen)
        assertEquals(
            RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ORIENTATION,
            lockState.spec.standbyOrientationKey,
        )
        assertEquals(
            RootConstants.AOD_STANDBY_ORIENTATION_AUTO,
            lockState.standbyOrientationMode,
        )

        lockState.updateStandbyOrientationMode(RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT)
        assertEquals(
            RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT,
            lockState.standbyOrientationMode,
        )
        assertEquals(
            RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ORIENTATION to
                RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT,
            saved.last(),
        )

        lockState.updateStandbyOrientationMode(RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE)
        assertEquals(
            RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE,
            lockState.standbyOrientationMode,
        )

        lockState.updateStandbyOrientationMode(999)
        assertEquals(
            RootConstants.AOD_STANDBY_ORIENTATION_AUTO,
            lockState.standbyOrientationMode,
        )

        val classicState = state(AodSettingsSpec.Classic)
        assertEquals(null, classicState.spec.standbyOrientationKey)
        saved.clear()
        classicState.updateStandbyOrientationMode(RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT)
        assertTrue(saved.isEmpty())
    }
}
