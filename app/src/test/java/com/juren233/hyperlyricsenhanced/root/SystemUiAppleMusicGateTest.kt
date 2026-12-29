/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.lyric.LrcLine
import com.juren233.hyperlyricsenhanced.lyric.model.Song as LocalSong
import com.juren233.hyperlyricsenhanced.lyric.source.LyricSink
import com.juren233.hyperlyricsenhanced.online.OnlineLyricTargeter
import com.juren233.hyperlyricsenhanced.online.model.LyricsLine
import com.juren233.hyperlyricsenhanced.online.model.LyricsWord
import com.juren233.hyperlyricsenhanced.online.model.Source
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
import com.juren233.hyperlyricsenhanced.root.island.IslandRuntimePreferenceOverrides
import com.juren233.hyperlyricsenhanced.root.island.IslandSlotContentAssembler
import com.juren233.hyperlyricsenhanced.root.source.LyriconSource
import com.juren233.hyperlyricsenhanced.root.source.applyFallbackResult
import com.juren233.hyperlyricsenhanced.root.source.onPreferenceChanged
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class SystemUiAppleMusicGateTest {

    @After
    fun tearDown() {
        IslandRuntimePreferenceOverrides.clear()
    }

    @Test
    fun `isAppleMusicOptimizationEnabled reads prefs and runtime overrides`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("apple_music_gate_test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        assertTrue(SystemUiEnhancementGate.isAppleMusicOptimizationEnabled(prefs))

        prefs.edit().putBoolean(UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC, false).commit()
        assertFalse(SystemUiEnhancementGate.isAppleMusicOptimizationEnabled(prefs))

        IslandRuntimePreferenceOverrides.put(UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC, true)
        assertTrue(SystemUiEnhancementGate.isAppleMusicOptimizationEnabled(prefs))

        IslandRuntimePreferenceOverrides.put(UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC, false)
        assertFalse(SystemUiEnhancementGate.isAppleMusicOptimizationEnabled(prefs))
    }

    @Test
    fun `resolveLyricRuntimeMode gates Apple Music direct mode without affecting display mode`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("apple_music_mode_test", Context.MODE_PRIVATE)
        prefs.edit()
            .clear()
            .putBoolean(RootConstants.KEY_HOOK_ENABLE_HYPER_ISLAND, false)
            .putBoolean(RootConstants.KEY_HOOK_ENABLE_AOD_LYRICS, false)
            .putBoolean(RootConstants.KEY_HOOK_ENABLE_DYNAMIC_ISLAND, false)
            .putBoolean(RootConstants.KEY_HOOK_APPLE_MUSIC_NATIVE_ONLINE_TRANSLATION, true)
            .putBoolean(RootConstants.KEY_HOOK_APPLE_MUSIC_FILL_MISSING_LYRICS, true)
            .putInt(
                RootConstants.KEY_HOOK_APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE,
                RootConstants.APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE_ALL,
            )
            .putBoolean(UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC, true)
            .commit()

        assertEquals(
            SystemUiLyricRuntimeMode.APPLE_DIRECT,
            SystemUiEnhancementGate.resolveLyricRuntimeMode(prefs),
        )

        prefs.edit().putBoolean(UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC, false).commit()
        assertEquals(
            SystemUiLyricRuntimeMode.DISABLED,
            SystemUiEnhancementGate.resolveLyricRuntimeMode(prefs),
        )

        prefs.edit().putBoolean(RootConstants.KEY_HOOK_ENABLE_HYPER_ISLAND, true).commit()
        assertEquals(
            SystemUiLyricRuntimeMode.LYRIC_DISPLAY,
            SystemUiEnhancementGate.resolveLyricRuntimeMode(prefs),
        )
    }

    @Test
    fun `LyriconSource disables all 7 optimization switches but keeps online translation for Apple Music`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("lyricon_source_gate_test", Context.MODE_PRIVATE)
        prefs.edit()
            .clear()
            .putBoolean(UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC, false)
            .putBoolean(RootConstants.KEY_HOOK_APPLE_MUSIC_MATCH_ONLINE_TRANSLATION, true)
            .putBoolean(RootConstants.KEY_HOOK_APPLE_MUSIC_NATIVE_ONLINE_TRANSLATION, true)
            .putBoolean(RootConstants.KEY_HOOK_APPLE_MUSIC_FILL_MISSING_LYRICS, true)
            .putBoolean(RootConstants.KEY_HOOK_APPLE_MUSIC_ALWAYS_SHOW_SOURCE_SWITCH, true)
            .putInt(
                RootConstants.KEY_HOOK_APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE,
                RootConstants.APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE_ALL,
            )
            .putBoolean(RootConstants.KEY_HOOK_APPLE_MUSIC_HIDE_MANDARIN_PINYIN, true)
            .putBoolean(RootConstants.KEY_HOOK_APPLE_MUSIC_RESTORE_CJK_ORIGINAL_METADATA, true)
            .putBoolean(RootConstants.KEY_HOOK_APPLE_MUSIC_SIMPLIFY_TRADITIONAL_CONTENT, true)
            .commit()

        val source = LyriconSource().apply { this.prefs = prefs }

        assertFalse(source.isAppleMusicOptimizationEnabled())
        assertFalse(source.isNativeOnlineTranslationEnabled())
        assertFalse(source.isFillMissingLyricsEnabled())
        assertFalse(source.isAlwaysShowSourceSwitchEnabled())
        assertEquals(
            RootConstants.APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE_OFF,
            source.lineToWordSourceMode(),
        )
        assertFalse(source.isHideMandarinPinyinEnabled())
        assertFalse(source.shouldPreferAppleOriginalMetadata())
        assertFalse(source.isSimplifyTraditionalLyricsEnabled())

        assertTrue(source.isOnlineTranslationEnabledFor(LyriconSource.APPLE_MUSIC_PACKAGE))

        IslandRuntimePreferenceOverrides.put(UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC, true)
        assertTrue(source.isAppleMusicOptimizationEnabled())
        assertTrue(source.isNativeOnlineTranslationEnabled())
        assertTrue(source.isFillMissingLyricsEnabled())
        assertTrue(source.isAlwaysShowSourceSwitchEnabled())
        assertEquals(
            RootConstants.APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE_ALL,
            source.lineToWordSourceMode(),
        )
        assertTrue(source.isHideMandarinPinyinEnabled())
        assertTrue(source.shouldPreferAppleOriginalMetadata())
        assertTrue(source.isSimplifyTraditionalLyricsEnabled())
    }

    @Test
    fun `LivePreferenceRefreshPolicy contains Apple Music feature entry key`() {
        assertTrue(LivePreferenceRefreshPolicy.contains(UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC))
    }

    @Test
    fun `IslandSlotContentAssembler gates restoreOriginalMetadata by Apple Music optimization entry`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("assembler_apple_gate_test", Context.MODE_PRIVATE)
        prefs.edit()
            .clear()
            .putBoolean(RootConstants.KEY_HOOK_APPLE_MUSIC_RESTORE_CJK_ORIGINAL_METADATA, true)
            .putBoolean(UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC, false)
            .commit()

        val preferSessionWhenDisabled = IslandSlotContentAssembler.shouldPreferMediaSessionMetadata(
            packageName = OfficialProviderCatalog.APPLE_MUSIC_PACKAGE_NAME,
            prefs = prefs,
        )
        assertFalse(preferSessionWhenDisabled)
        assertEquals(
            "Provider Title",
            IslandSlotContentAssembler.resolveMetadataSongName(
                lyricSongName = "Provider Title",
                currentSongName = null,
                mediaTitle = "MediaSession Original Title",
                preferSessionMetadata = preferSessionWhenDisabled,
            ),
        )
        assertEquals(
            "Provider Artist",
            IslandSlotContentAssembler.resolveMetadataArtistName(
                lyricArtist = "Provider Artist",
                mediaArtist = "MediaSession Original Artist",
                preferSessionMetadata = preferSessionWhenDisabled,
            ),
        )

        IslandRuntimePreferenceOverrides.put(UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC, true)
        val preferSessionWhenEnabled = IslandSlotContentAssembler.shouldPreferMediaSessionMetadata(
            packageName = OfficialProviderCatalog.APPLE_MUSIC_PACKAGE_NAME,
            prefs = prefs,
        )
        assertTrue(preferSessionWhenEnabled)
        assertEquals(
            "MediaSession Original Title",
            IslandSlotContentAssembler.resolveMetadataSongName(
                lyricSongName = "Provider Title",
                currentSongName = null,
                mediaTitle = "MediaSession Original Title",
                preferSessionMetadata = preferSessionWhenEnabled,
            ),
        )
        assertEquals(
            "MediaSession Original Artist",
            IslandSlotContentAssembler.resolveMetadataArtistName(
                lyricArtist = "Provider Artist",
                mediaArtist = "MediaSession Original Artist",
                preferSessionMetadata = preferSessionWhenEnabled,
            ),
        )
    }

    @Test
    fun `LyriconSourceFallback keeps TTML catalog fallback island-only when Apple Music optimization disabled`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val prefs = app.getSharedPreferences("fallback_ttml_gate_test", Context.MODE_PRIVATE)
        prefs.edit()
            .clear()
            .putBoolean(UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC, false)
            .putBoolean(RootConstants.KEY_HOOK_APPLE_MUSIC_MATCH_ONLINE_TRANSLATION, true)
            .putBoolean(RootConstants.KEY_HOOK_APPLE_MUSIC_FILL_MISSING_LYRICS, true)
            .commit()

        val publishedSongs = mutableListOf<LocalSong>()
        val sink = object : LyricSink {
            override fun onSongChanged(song: Any?) {
                if (song is LocalSong) publishedSongs += song
            }
            override fun onLyricLine(line: Any?) = Unit
            override fun onPlainText(text: String?) = Unit
            override fun onStop() = Unit
            override fun onMetadata(title: String?, artist: String?, album: String?, publisher: String?) = Unit
            override fun onPlaybackStateChanged(isPlaying: Boolean) = Unit
            override fun onPositionChanged(position: Long) = Unit
        }
        val source = LyriconSource().apply {
            this.prefs = prefs
            this.sink = sink
        }
        val emptyNativeSong = LocalSong(
            id = "am-song-1",
            name = "Messy",
            artist = "Lola Young",
            lyrics = emptyList(),
        )
        source.publication.acceptAppleInput(emptyNativeSong, hasNativeLyrics = false)
        val gen = source.appleFallbackRequest.generation()
        val ttmlOutcome = OnlineLyricTargeter.FetchOutcome(
            lines = listOf(LrcLine(startTimeMs = 1000L, content = "Hello world", translation = "你好世界", endTimeMs = 3000L)),
            wordLines = listOf(
                LyricsLine(
                    start = 1000L,
                    end = 3000L,
                    words = listOf(LyricsWord(start = 1000L, end = 3000L, text = "Hello world")),
                ),
            ),
            selectedSource = Source.AMLL,
        )

        source.applyFallbackResult(
            generation = gen,
            baseSong = emptyNativeSong,
            outcome = ttmlOutcome,
            application = app,
            fallbackEnabled = true,
        )
        shadowOf(Looper.getMainLooper()).idle()

        // 超级岛/AOD 仍收到 TTML 兜底歌词与翻译；但不应确认应用内来源，也不应回写/替换 currentAppleSong。
        assertTrue("岛端应收到在线兜底歌词", publishedSongs.isNotEmpty())
        assertTrue(publishedSongs.last().lyrics.orEmpty().isNotEmpty())
        assertNull("隔离态不应确认应用内歌词来源", source.confirmedLyricsSourceSelection)
        assertTrue(
            "隔离态不应把补充歌词写入 currentAppleSong",
            source.currentAppleSong?.lyrics.isNullOrEmpty(),
        )
    }

    @Test
    fun `LyriconSourcePreferenceAppliers deduplicates unchanged Apple Music entry updates`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("applier_dedup_test", Context.MODE_PRIVATE)
        prefs.edit()
            .clear()
            .putBoolean(UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC, false)
            .commit()

        val source = LyriconSource().apply { this.prefs = prefs }
        assertNull(source.lastAppliedAppleMusicOptimizationEnabled)

        source.onPreferenceChanged(UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(false, source.lastAppliedAppleMusicOptimizationEnabled)

        // 相同有效值再次到达时直接跳过，不改写已记录态。
        source.onPreferenceChanged(UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(false, source.lastAppliedAppleMusicOptimizationEnabled)

        // 有效值变化后才重新应用。
        IslandRuntimePreferenceOverrides.put(UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC, true)
        source.onPreferenceChanged(UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(true, source.lastAppliedAppleMusicOptimizationEnabled)
    }
}
