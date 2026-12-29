package com.juren233.hyperlyricsenhanced.root

import android.content.SharedPreferences
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.root.island.IslandRuntimePreferenceReader
import com.juren233.hyperlyricsenhanced.root.utils.LyricRuntimeDiagnostics

internal object SystemUiEnhancementGate {
    internal fun isAppleMusicOptimizationEnabled(prefs: SharedPreferences): Boolean =
        IslandRuntimePreferenceReader.getBoolean(
            prefs,
            UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC,
            true,
        )

    fun isAppleMusicOptimizationEnabled(): Boolean {
        val entry = HookEntry.instance ?: return true
        return runCatching { isAppleMusicOptimizationEnabled(entry.prefs) }.getOrDefault(true)
    }

    fun isEnabled(): Boolean {
        val entry = HookEntry.instance ?: return false
        return runCatching {
            entry.prefs.getBoolean(
                RootConstants.KEY_HOOK_ENABLE_HYPER_ISLAND,
                RootConstants.DEFAULT_HOOK_ENABLE_HYPER_ISLAND
            )
        }.getOrDefault(false)
    }

    fun isLyricRuntimeEnabled(): Boolean = lyricRuntimeMode() != SystemUiLyricRuntimeMode.DISABLED

    internal fun resolveLyricRuntimeMode(prefs: SharedPreferences): SystemUiLyricRuntimeMode {
        val appleOptEnabled = isAppleMusicOptimizationEnabled(prefs)
        return SystemUiLyricRuntimeMode.resolve(
            hyperIsland = prefs.getBoolean(
                RootConstants.KEY_HOOK_ENABLE_HYPER_ISLAND,
                RootConstants.DEFAULT_HOOK_ENABLE_HYPER_ISLAND,
            ),
            aodLyrics = prefs.getBoolean(
                RootConstants.KEY_HOOK_ENABLE_AOD_LYRICS,
                RootConstants.DEFAULT_HOOK_ENABLE_AOD_LYRICS,
            ),
            dynamicIsland = prefs.getBoolean(
                RootConstants.KEY_HOOK_ENABLE_DYNAMIC_ISLAND,
                RootConstants.DEFAULT_HOOK_ENABLE_DYNAMIC_ISLAND,
            ),
            nativeAppleTranslation = appleOptEnabled && prefs.getBoolean(
                RootConstants.KEY_HOOK_APPLE_MUSIC_NATIVE_ONLINE_TRANSLATION,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_NATIVE_ONLINE_TRANSLATION,
            ),
            fillMissingAppleLyrics = appleOptEnabled && prefs.getBoolean(
                RootConstants.KEY_HOOK_APPLE_MUSIC_FILL_MISSING_LYRICS,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_FILL_MISSING_LYRICS,
            ),
            lineToWordLyrics = appleOptEnabled && prefs.getInt(
                RootConstants.KEY_HOOK_APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE,
            ) != RootConstants.APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE_OFF,
        )
    }

    fun lyricRuntimeMode(): SystemUiLyricRuntimeMode {
        val entry = HookEntry.instance ?: run {
            LyricRuntimeDiagnostics.record("runtime_mode_resolved") { "mode=DISABLED reason=no_hook_entry_instance" }
            return SystemUiLyricRuntimeMode.DISABLED
        }
        return runCatching {
            resolveLyricRuntimeMode(entry.prefs)
        }.onSuccess { mode ->
            LyricRuntimeDiagnostics.record("runtime_mode_resolved") {
                "mode=$mode hyperIsland=${isEnabled()} " +
                    "aod=${entry.prefs.getBoolean(RootConstants.KEY_HOOK_ENABLE_AOD_LYRICS, RootConstants.DEFAULT_HOOK_ENABLE_AOD_LYRICS)} " +
                    "dynamicIsland=${entry.prefs.getBoolean(RootConstants.KEY_HOOK_ENABLE_DYNAMIC_ISLAND, RootConstants.DEFAULT_HOOK_ENABLE_DYNAMIC_ISLAND)}"
            }
        }.onFailure { error ->
            LyricRuntimeDiagnostics.record("runtime_mode_resolved") {
                "mode=DISABLED reason=resolve_failed error=${error.javaClass.name}:${error.message}"
            }
        }.getOrDefault(SystemUiLyricRuntimeMode.DISABLED)
    }
}
