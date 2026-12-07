/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.common.IslandNextLineMode
import com.juren233.hyperlyricsenhanced.common.IslandRealRhythmConfig
import com.juren233.hyperlyricsenhanced.common.IslandSideLength
import com.juren233.hyperlyricsenhanced.common.PrefsBridge
import com.juren233.hyperlyricsenhanced.common.RootConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 工作台各可视化选项与开关的持久化写入（含旧键同步），以及旧配置的读取回退。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class HyperIslandWorkspaceStateTest {

    /** 页面直接写的偏好；与 [PrefsBridge] 分开放，才能分别核对两处都写到了。 */
    private lateinit var prefs: SharedPreferences
    private lateinit var bridge: SharedPreferences

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        PrefsBridge.init(context)
        bridge = PrefsBridge.getPrefs().also { it.edit(commit = true) { clear() } }
        prefs = context.getSharedPreferences("workspace_state_under_test", Context.MODE_PRIVATE)
            .also { it.edit(commit = true) { clear() } }
    }

    private fun assertStored(expected: Map<String, Any>) {
        expected.forEach { (key, value) ->
            assertEquals("页面偏好 $key", value, prefs.all[key])
            assertEquals("PrefsBridge $key", value, bridge.all[key])
        }
    }

    @Test
    fun progressColorSwatch_writesModeAndThreeLegacyKeys() {
        val state = HyperIslandWorkspaceState(prefs)
        // 色板值 → (进度光效, 封面取色, 封面渐变)。
        val expectations = mapOf(
            RootConstants.ISLAND_PROGRESS_COLOR_MODE_DISABLED to Triple(false, false, false),
            RootConstants.ISLAND_PROGRESS_COLOR_MODE_SYSTEM_BLUE to Triple(true, false, false),
            RootConstants.ISLAND_PROGRESS_COLOR_MODE_MONET to Triple(true, false, false),
            RootConstants.ISLAND_PROGRESS_COLOR_MODE_COVER to Triple(true, true, false),
            RootConstants.ISLAND_PROGRESS_COLOR_MODE_COVER_GRADIENT to Triple(true, true, true),
            RootConstants.ISLAND_PROGRESS_COLOR_MODE_CUSTOM to Triple(true, false, false),
        )
        expectations.forEach { (mode, legacy) ->
            state.updateProgressColorMode(mode)
            assertEquals(mode, state.progressColorMode)
            assertStored(
                mapOf(
                    RootConstants.KEY_HOOK_ISLAND_PROGRESS_COLOR_MODE to mode,
                    RootConstants.KEY_HOOK_ISLAND_PROGRESS_GLOW to legacy.first,
                    RootConstants.KEY_HOOK_ISLAND_GLOW_EXTRACT_COLOR to legacy.second,
                    RootConstants.KEY_HOOK_ISLAND_PROGRESS_GRADIENT to legacy.third,
                ),
            )
        }
    }

    @Test
    fun musicWaveColor_writesModeAndTwoLegacyKeys() {
        val state = HyperIslandWorkspaceState(prefs)
        mapOf(
            RootConstants.ISLAND_MUSIC_WAVE_COLOR_MODE_DISABLED to (false to false),
            RootConstants.ISLAND_MUSIC_WAVE_COLOR_MODE_COVER to (true to false),
            RootConstants.ISLAND_MUSIC_WAVE_COLOR_MODE_COVER_GRADIENT to (true to true),
        ).forEach { (mode, legacy) ->
            state.updateMusicWaveColorMode(mode)
            assertStored(
                mapOf(
                    RootConstants.KEY_HOOK_ISLAND_MUSIC_WAVE_COLOR_MODE to mode,
                    RootConstants.KEY_HOOK_ISLAND_MUSIC_WAVE_COLOR to legacy.first,
                    RootConstants.KEY_HOOK_ISLAND_MUSIC_WAVE_GRADIENT to legacy.second,
                ),
            )
        }
    }

    @Test
    fun everyOtherControl_writesItsOwnKeyToBothStores() {
        val state = HyperIslandWorkspaceState(prefs)
        state.updateLyricMode(RootConstants.HOOK_LYRIC_MODE_SEPARATED)
        state.updateLandscapeLyricMode(RootConstants.HOOK_LYRIC_MODE_FULL_ISLAND)
        state.updateIslandContentLeft(3)
        state.updateIslandContentRight(5)
        state.updateDynamicWidth(false)
        state.updateDuetFixedLength(true)
        state.updateDynamicLimit(false)
        state.commitSideLength(120)
        state.updateLeftPadding(1, 2)
        state.updateRightPadding(3, 4)
        state.updateAudioCover(false)
        state.updateAudioCoverStyle(RootConstants.ISLAND_ALBUM_COVER_STYLE_GRADIENT)
        state.updateAudioRhythm(false)
        state.updateRealRhythmMode(IslandRealRhythmConfig.MODE_CUSTOM)
        state.updateProgressCustomColor(0x11223344)
        state.updateProgressStyle(RootConstants.ISLAND_PROGRESS_STYLE_BOTTOM_BIDIRECTIONAL)
        state.updateNextLyricLine(true)
        state.updateFullIslandNextLinePosition(IslandNextLineMode.RIGHT)
        state.updateShortLyricSongInfo(true)
        state.updateInterludeMinimalDisplay(true)
        state.updateInterludeMinimalRight(RootConstants.ISLAND_INTERLUDE_MINIMAL_RIGHT_BOTH)
        state.updatePureMusicMode(RootConstants.ISLAND_PURE_MUSIC_MODE_SONG_INFO)
        state.updatePureMusicSongInfoPosition(RootConstants.ISLAND_LYRIC_POSITION_RIGHT)
        state.updatePureMusicSongInfoRhythm(false)
        state.updateNextSongPreviewStyle(RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_HALF)
        state.updateNextSongDurationSeconds(4)
        state.updateForceNextSongAtEnd(true)
        state.updateNextSongPreviewPosition(RootConstants.ISLAND_NEXT_SONG_PREVIEW_POSITION_RIGHT)
        state.updateNextSongPreviewWeight(RootConstants.ISLAND_NEXT_SONG_PREVIEW_WEIGHT_BOTTOM)
        state.updateAfterPauseBehavior(1)

        assertStored(
            mapOf(
                RootConstants.KEY_HOOK_LYRIC_MODE to RootConstants.HOOK_LYRIC_MODE_SEPARATED,
                RootConstants.KEY_HOOK_LYRIC_MODE_LANDSCAPE to RootConstants.HOOK_LYRIC_MODE_FULL_ISLAND,
                RootConstants.KEY_HOOK_ISLAND_CONTENT_LEFT to 3,
                RootConstants.KEY_HOOK_ISLAND_CONTENT_RIGHT to 5,
                RootConstants.KEY_HOOK_ISLAND_DYNAMIC_WIDTH to false,
                RootConstants.KEY_HOOK_ISLAND_DUET_FIXED_LENGTH to true,
                RootConstants.KEY_HOOK_ISLAND_DYNAMIC_LIMIT to false,
                RootConstants.KEY_HOOK_ISLAND_SIDE_LENGTH to 120,
                RootConstants.KEY_HOOK_ISLAND_LEFT_PADDING_LEFT to 1,
                RootConstants.KEY_HOOK_ISLAND_LEFT_PADDING_RIGHT to 2,
                RootConstants.KEY_HOOK_ISLAND_RIGHT_PADDING_LEFT to 3,
                RootConstants.KEY_HOOK_ISLAND_RIGHT_PADDING_RIGHT to 4,
                RootConstants.KEY_HOOK_ISLAND_LEFT_ALBUM to false,
                RootConstants.KEY_HOOK_ISLAND_ALBUM_COVER_STYLE to RootConstants.ISLAND_ALBUM_COVER_STYLE_GRADIENT,
                RootConstants.KEY_HOOK_ISLAND_RIGHT_ICON to false,
                IslandRealRhythmConfig.KEY_MODE to IslandRealRhythmConfig.MODE_CUSTOM,
                RootConstants.KEY_HOOK_ISLAND_PROGRESS_CUSTOM_COLOR to 0x11223344,
                RootConstants.KEY_HOOK_ISLAND_PROGRESS_STYLE to RootConstants.ISLAND_PROGRESS_STYLE_BOTTOM_BIDIRECTIONAL,
                RootConstants.KEY_HOOK_NEXT_LYRIC_LINE to true,
                RootConstants.KEY_HOOK_ISLAND_FULL_NEXT_LINE_POSITION to IslandNextLineMode.RIGHT,
                RootConstants.KEY_HOOK_ISLAND_SHORT_LYRIC_SONG_INFO to true,
                RootConstants.KEY_HOOK_ISLAND_INTERLUDE_MINIMAL_DISPLAY to true,
                RootConstants.KEY_HOOK_ISLAND_INTERLUDE_MINIMAL_RIGHT to RootConstants.ISLAND_INTERLUDE_MINIMAL_RIGHT_BOTH,
                RootConstants.KEY_HOOK_ISLAND_PURE_MUSIC_MODE to RootConstants.ISLAND_PURE_MUSIC_MODE_SONG_INFO,
                RootConstants.KEY_HOOK_ISLAND_PURE_MUSIC_SONG_INFO_POSITION to RootConstants.ISLAND_LYRIC_POSITION_RIGHT,
                RootConstants.KEY_HOOK_ISLAND_PURE_MUSIC_SONG_INFO_RHYTHM to false,
                RootConstants.KEY_HOOK_ISLAND_NEXT_SONG_PREVIEW_STYLE to RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_HALF,
                RootConstants.KEY_HOOK_ISLAND_NEXT_SONG_DURATION to 4,
                RootConstants.KEY_HOOK_ISLAND_FORCE_NEXT_SONG_AT_END to true,
                RootConstants.KEY_HOOK_ISLAND_NEXT_SONG_PREVIEW_POSITION to RootConstants.ISLAND_NEXT_SONG_PREVIEW_POSITION_RIGHT,
                RootConstants.KEY_HOOK_ISLAND_NEXT_SONG_PREVIEW_WEIGHT to RootConstants.ISLAND_NEXT_SONG_PREVIEW_WEIGHT_BOTTOM,
                RootConstants.KEY_HOOK_ISLAND_BEHAVIOR_AFTER_PAUSE to 1,
            ),
        )
    }

    @Test
    fun followingTheClock_closesSideLengthDialogAndIgnoresSideLengthCommits() {
        val state = HyperIslandWorkspaceState(prefs)
        state.updateDynamicLimit(false)
        state.showSideLengthDialog = true
        state.updateDynamicLimit(true)
        assertFalse(state.showSideLengthDialog)
        state.commitSideLength(IslandSideLength.MAX)
        assertFalse(prefs.contains(RootConstants.KEY_HOOK_ISLAND_SIDE_LENGTH))
        assertStored(mapOf(RootConstants.KEY_HOOK_ISLAND_DYNAMIC_LIMIT to true))
    }

    @Test
    fun openingTheWorkspace_writesNothing_andReadsLegacySettings() {
        prefs.edit(commit = true) {
            putBoolean(RootConstants.KEY_HOOK_ISLAND_PROGRESS_GLOW, true)
            putBoolean(RootConstants.KEY_HOOK_ISLAND_GLOW_EXTRACT_COLOR, true)
            putBoolean(RootConstants.KEY_HOOK_ISLAND_PROGRESS_GRADIENT, true)
            putBoolean(RootConstants.KEY_HOOK_ISLAND_MUSIC_WAVE_COLOR, true)
            putInt(RootConstants.KEY_HOOK_ISLAND_NEXT_SONG_DURATION, 3)
        }
        val before = prefs.all.toMap()
        val state = HyperIslandWorkspaceState(prefs)

        assertEquals(RootConstants.ISLAND_PROGRESS_COLOR_MODE_COVER_GRADIENT, state.progressColorMode)
        assertEquals(RootConstants.ISLAND_MUSIC_WAVE_COLOR_MODE_COVER, state.musicWaveColorMode)
        assertEquals(RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_FULL, state.nextSongPreviewStyle)
        assertEquals(3, state.nextSongDurationSeconds)
        assertEquals(before, prefs.all)
        assertEquals(emptyMap<String, Any>(), bridge.all)
    }

    @Test
    fun audioCoverStyle_appLogoIsStoredAndReadBack() {
        val state = HyperIslandWorkspaceState(prefs)
        state.updateAudioCoverStyle(RootConstants.ISLAND_ALBUM_COVER_STYLE_APP_LOGO)
        assertEquals(RootConstants.ISLAND_ALBUM_COVER_STYLE_APP_LOGO, state.audioCoverStyle)
        assertStored(mapOf(RootConstants.KEY_HOOK_ISLAND_ALBUM_COVER_STYLE to RootConstants.ISLAND_ALBUM_COVER_STYLE_APP_LOGO))
        assertEquals(
            RootConstants.ISLAND_ALBUM_COVER_STYLE_APP_LOGO,
            HyperIslandWorkspaceState(prefs).audioCoverStyle,
        )
    }

    @Test
    fun appLogoTint_defaultsToFollowLyric_storesModeAndCustomColor() {
        val state = HyperIslandWorkspaceState(prefs)
        assertEquals(RootConstants.ISLAND_APP_LOGO_TINT_FOLLOW_LYRIC, state.appLogoTintMode)
        assertEquals(RootConstants.DEFAULT_HOOK_ISLAND_APP_LOGO_CUSTOM_COLOR, state.appLogoCustomColor)

        state.updateAppLogoTintMode(RootConstants.ISLAND_APP_LOGO_TINT_CUSTOM)
        state.updateAppLogoCustomColor(0xFF3366CC.toInt())
        assertStored(
            mapOf(
                RootConstants.KEY_HOOK_ISLAND_APP_LOGO_TINT_MODE to RootConstants.ISLAND_APP_LOGO_TINT_CUSTOM,
                RootConstants.KEY_HOOK_ISLAND_APP_LOGO_CUSTOM_COLOR to 0xFF3366CC.toInt(),
            ),
        )
        val reopened = HyperIslandWorkspaceState(prefs)
        assertEquals(RootConstants.ISLAND_APP_LOGO_TINT_CUSTOM, reopened.appLogoTintMode)
        assertEquals(0xFF3366CC.toInt(), reopened.appLogoCustomColor)

        // 越界值收回到合法范围，不会让下拉框落空。
        state.updateAppLogoTintMode(99)
        assertEquals(RootConstants.ISLAND_APP_LOGO_TINT_MAX, state.appLogoTintMode)
    }

    @Test
    fun sideLengthLimitList_mapsBothWaysOntoTheStoredSwitch() {
        // 第 0 项「跟随时间位置」= 动态上限开，第 1 项「自定义」= 关；沿用原布尔键，老设置不用迁移。
        assertEquals(0, sideLengthLimitIndex(dynamicLimit = true))
        assertEquals(1, sideLengthLimitIndex(dynamicLimit = false))
        assertEquals(true, isDynamicSideLengthLimit(0))
        assertEquals(false, isDynamicSideLengthLimit(1))

        prefs.edit(commit = true) { putBoolean(RootConstants.KEY_HOOK_ISLAND_DYNAMIC_LIMIT, true) }
        val state = HyperIslandWorkspaceState(prefs)
        assertEquals(0, sideLengthLimitIndex(state.dynamicLimit))
        state.updateDynamicLimit(isDynamicSideLengthLimit(1))
        assertStored(mapOf(RootConstants.KEY_HOOK_ISLAND_DYNAMIC_LIMIT to false))
    }
}
