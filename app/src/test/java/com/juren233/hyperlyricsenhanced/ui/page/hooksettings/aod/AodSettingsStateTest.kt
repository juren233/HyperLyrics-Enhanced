/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.aod

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.common.RootConstants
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
}
