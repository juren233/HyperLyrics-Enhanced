/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root

import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.IslandRealRhythmConfig
import com.juren233.hyperlyricsenhanced.common.IslandTouchConfig
import com.juren233.hyperlyricsenhanced.common.MediaSessionOnlineFallbackPreferences
import com.juren233.hyperlyricsenhanced.common.UIConstants

/** Preference keys that require an immediate SystemUI runtime refresh after app-side changes. */
internal object LivePreferenceRefreshPolicy {
    private val keys = setOf(
        RootConstants.KEY_HOOK_FONT_WEIGHT_MODE,
        RootConstants.KEY_HOOK_FONT_WEIGHT,
        RootConstants.KEY_HOOK_ISLAND_DYNAMIC_LIMIT,
        RootConstants.KEY_HOOK_ISLAND_DYNAMIC_WIDTH,
        RootConstants.KEY_HOOK_ISLAND_DUET_FIXED_LENGTH,
        RootConstants.KEY_HOOK_LYRIC_MODE,
        RootConstants.KEY_HOOK_LYRIC_MODE_LANDSCAPE,
        RootConstants.KEY_HOOK_ISLAND_KEEP_VISIBLE,
        RootConstants.KEY_HOOK_NEXT_LYRIC_LINE,
        RootConstants.KEY_HOOK_ISLAND_NEXT_LINE_MODE,
        RootConstants.KEY_HOOK_ISLAND_FULL_NEXT_LINE_POSITION,
        RootConstants.KEY_HOOK_ISLAND_SHORT_LYRIC_SONG_INFO,
        RootConstants.KEY_HOOK_ISLAND_INTERLUDE_MINIMAL_DISPLAY,
        RootConstants.KEY_HOOK_ISLAND_INTERLUDE_MINIMAL_RIGHT,
        RootConstants.KEY_HOOK_ISLAND_PURE_MUSIC_MODE,
        RootConstants.KEY_HOOK_ISLAND_PURE_MUSIC_KEYWORDS,
        RootConstants.KEY_HOOK_ISLAND_PURE_MUSIC_KEYWORDS_SEEN_DEFAULTS,
        RootConstants.KEY_HOOK_ISLAND_PURE_MUSIC_SONG_INFO_POSITION,
        RootConstants.KEY_HOOK_ISLAND_PURE_MUSIC_SONG_INFO_RHYTHM,
        RootConstants.KEY_HOOK_ISLAND_CONTENT_LEFT,
        RootConstants.KEY_HOOK_ISLAND_CONTENT_RIGHT,
        RootConstants.KEY_HOOK_ISLAND_LEFT_LYRIC_POSITION,
        RootConstants.KEY_HOOK_ISLAND_RIGHT_LYRIC_POSITION,
        RootConstants.KEY_HOOK_CENTER_LYRIC,
        RootConstants.KEY_HOOK_CENTER_GROUP_VOCALS,
        RootConstants.KEY_HOOK_EXTRACT_COVER_TEXT_COLOR,
        RootConstants.KEY_HOOK_EXTRACT_COVER_TEXT_GRADIENT,
        RootConstants.KEY_HOOK_CUSTOM_TEXT_COLOR_ENABLED,
        RootConstants.KEY_HOOK_CUSTOM_TEXT_COLOR,
        RootConstants.KEY_HOOK_MONET_TEXT_COLOR,
        RootConstants.KEY_HOOK_STATUS_BAR_TEXT_COLOR,
        RootConstants.KEY_HOOK_ISLAND_APP_LOGO_TINT_MODE,
        RootConstants.KEY_HOOK_ISLAND_APP_LOGO_CUSTOM_COLOR,
        RootConstants.KEY_HOOK_ISLAND_PROGRESS_COLOR_MODE,
        RootConstants.KEY_HOOK_ISLAND_PROGRESS_CUSTOM_COLOR,
        RootConstants.KEY_HOOK_ISLAND_MUSIC_WAVE_COLOR,
        RootConstants.KEY_HOOK_ISLAND_MUSIC_WAVE_GRADIENT,
        RootConstants.KEY_HOOK_ISLAND_MUSIC_WAVE_COLOR_MODE,
        RootConstants.KEY_HOOK_ISLAND_ALBUM_COVER_STYLE_APP_WHITELIST,
        RootConstants.KEY_HOOK_ISLAND_ALBUM_COVER_STYLE_APP_WHITELIST_SEEN_CATALOG,
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ORIENTATION,
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ANIMATED_COVER,
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_LOCK_SCREEN_COVER_TAP,
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_PREVENT_SCREEN_OFF,
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_WORD_SYNC_EFFECT,
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_WORD_HIGHLIGHT_HDR,
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_INTERLUDE_DOTS,
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_LYRIC_SCROLL,
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_BURN_IN_PROTECTION,
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_MANUAL_EXIT_MODE,
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NOTIFICATION_MODE,
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NOTIFICATION_APP_WHITELIST,
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_STYLE,
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_WIDGETS,
        RootConstants.KEY_ACTIVE_MEDIA_SESSION_PACKAGES,
        UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC,
    )

    fun contains(key: String): Boolean = key in keys || key in IslandTouchConfig.preferenceKeys ||
        key in IslandRealRhythmConfig.preferenceKeys ||
        MediaSessionOnlineFallbackPreferences.isPreference(key)
}
