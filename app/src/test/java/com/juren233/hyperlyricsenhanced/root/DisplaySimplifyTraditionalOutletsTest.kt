/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.common.lyric.LyricMetadataKeys
import com.juren233.hyperlyricsenhanced.common.lyric.LyricSplitter
import com.juren233.hyperlyricsenhanced.lyric.DynamicLyricData
import com.juren233.hyperlyricsenhanced.lyric.model.LyricWord
import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.model.Song
import com.juren233.hyperlyricsenhanced.lyric.model.lyricMetadataOf
import com.juren233.hyperlyricsenhanced.online.utils.ChineseUtils
import com.juren233.hyperlyricsenhanced.root.island.IslandRuntimePreferenceOverrides
import com.juren233.hyperlyricsenhanced.root.island.IslandSlotContentAssembler
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.AodLyricRowsApply
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.AodTextStyleConfig
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.AodWordProgress
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.NotificationMediaAodLyricHooker
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.currentContent
import com.juren233.hyperlyricsenhanced.service.NotificationPresenter
import com.juren233.hyperlyricsenhanced.service.source.SyncData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class DisplaySimplifyTraditionalOutletsTest {
    private lateinit var context: Context
    private lateinit var prefs: SharedPreferences

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        prefs = context.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit(commit = true) { clear() }
        IslandRuntimePreferenceOverrides.clear()
        LyriconDataBridge.clearState()
        ChineseUtils.setTestDictionary(
            phrases = mapOf("歌聲" to "歌声", "歌詞" to "歌词"),
            chars = mapOf(
                '繁' to '繁',
                '體' to '体',
                '愛' to '爱',
                '戀' to '恋',
                '譯' to '译',
                '響' to '响',
                '這' to '这',
                '裡' to '里',
                '裏' to '里',
                '歌' to '歌',
                '詞' to '词',
                '聲' to '声',
            ),
        )
    }

    @After
    fun tearDown() {
        IslandRuntimePreferenceOverrides.clear()
        prefs.edit(commit = true) { clear() }
        LyriconDataBridge.clearState()
        ChineseUtils.clearTestDictionary()
    }

    @Test
    fun `hyper island displayLyricLine simplifies non apple music and reverts cleanly`() {
        val rawLine = RichLyricLine(
            begin = 1_000L,
            end = 4_000L,
            text = "繁體歌聲",
            words = listOf(
                LyricWord(begin = 1_000L, end = 2_500L, text = "繁體"),
                LyricWord(begin = 2_500L, end = 4_000L, text = "歌聲"),
            ),
            secondary = "這裡響起",
            translation = "翻譯歌詞",
            roma = "fan ti ge sheng 繁體發音",
            metadata = lyricMetadataOf(
                LyricMetadataKeys.BACKGROUND_VOCALS_TRANSLATION to "歌聲翻譯",
            ),
        )
        LyriconDataBridge.currentLyricLine = rawLine
        LyriconDataBridge.updateLyricPackage("com.spotify.music")

        prefs.edit(commit = true) {
            putBoolean(RootConstants.KEY_HOOK_SIMPLIFY_TRADITIONAL_LYRICS, true)
        }
        val simplified = IslandSlotContentAssembler.displayLyricLine(
            prefs = prefs,
            line = rawLine,
            simplifyText = { ChineseUtils.toSimplified(context, it) },
        )!!
        assertEquals("繁体歌声", simplified.text)
        assertEquals(listOf("繁体", "歌声"), simplified.words.orEmpty().map { it.text })
        assertEquals(listOf(1_000L, 2_500L), simplified.words.orEmpty().map { it.begin })
        assertEquals("这里响起", simplified.secondary)
        assertEquals("翻译歌词", simplified.translation)
        assertEquals("fan ti ge sheng 繁體發音", simplified.roma)
        assertEquals(
            "歌声翻译",
            simplified.metadata?.getString(LyricMetadataKeys.BACKGROUND_VOCALS_TRANSLATION)?.replace("翻", "翻"),
        )
        // 源对象与缓存未被污染
        assertEquals("繁體歌聲", rawLine.text)

        // 关闭开关即时恢复繁体原文
        prefs.edit(commit = true) {
            putBoolean(RootConstants.KEY_HOOK_SIMPLIFY_TRADITIONAL_LYRICS, false)
        }
        val reverted = IslandSlotContentAssembler.displayLyricLine(
            prefs = prefs,
            line = rawLine,
            simplifyText = { ChineseUtils.toSimplified(context, it) },
        )!!
        assertEquals("繁體歌聲", reverted.text)

        // Apple Music 隔离：本开关打开也不介入
        prefs.edit(commit = true) {
            putBoolean(RootConstants.KEY_HOOK_SIMPLIFY_TRADITIONAL_LYRICS, true)
        }
        LyriconDataBridge.updateLyricPackage("com.apple.android.music")
        val apple = IslandSlotContentAssembler.displayLyricLine(
            prefs = prefs,
            line = rawLine,
            simplifyText = { ChineseUtils.toSimplified(context, it) },
        )!!
        assertEquals("繁體歌聲", apple.text)
    }

    @Test
    fun `aod content and word sync simplify non apple music and keep alignment`() {
        val rawLine = RichLyricLine(
            begin = 1_000L,
            end = 4_000L,
            text = "繁體歌聲",
            words = listOf(
                LyricWord(begin = 1_000L, end = 2_500L, text = "繁體"),
                LyricWord(begin = 2_500L, end = 4_000L, text = "歌聲"),
            ),
            secondary = "這裡",
            translation = "愛戀",
            roma = "fan ti",
        )
        val nextLine = RichLyricLine(begin = 4_000L, end = 6_000L, text = "歌詞響起")
        LyriconDataBridge.currentSong = Song(
            id = "song-1",
            name = "歌名",
            artist = "歌手",
            lyrics = listOf(rawLine, nextLine),
        )
        LyriconDataBridge.currentLyricLine = rawLine
        LyriconDataBridge.currentNextLyricLine = nextLine
        LyriconDataBridge.updateLyricPackage("com.netease.cloudmusic")
        prefs.edit(commit = true) {
            putBoolean(RootConstants.KEY_HOOK_SIMPLIFY_TRADITIONAL_LYRICS, true)
        }

        val style = AodTextStyleConfig(
            mainTextSize = 14,
            backingTextSize = 12,
            translationTextSize = 12,
            showNextLyric = true,
            nextLyricStyle = RootConstants.AOD_NEXT_LYRIC_STYLE_TRANSLATION,
            duetLyrics = false,
            centerNonDuetSong = true,
            centerGroupVocals = true,
            pauseStyle = RootConstants.AOD_PAUSE_STYLE_RESTORE,
            translationDisplayMode = RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_TRANSLATION,
            translationFallback = false,
            swapTranslation = false,
            nextSongPreview = false,
            nextSongPreviewPosition = RootConstants.AOD_NEXT_SONG_PREVIEW_POSITION_CENTER,
            wordSyncEffect = true,
        )

        val content = NotificationMediaAodLyricHooker.currentContent(
            style = style,
            playerPackageName = "com.netease.cloudmusic",
            context = context,
            prefsOverride = prefs,
        )
        assertEquals("繁体歌声", content.main)
        assertEquals("这里", content.backing)
        assertEquals("爱恋", content.translation)

        val rowWords = AodLyricRowsApply.currentWords(
            style = style,
            mainText = content.main,
            simplifyTraditional = true,
            context = context,
        )
        assertNotNull(rowWords.main)
        val simplifiedMainWords = rowWords.main!!
        assertEquals(listOf("繁体", "歌声"), simplifiedMainWords.map { it.text })
        // 逐字进度与简体展示文本完全对齐
        assertEquals(2f, AodWordProgress.progressChars(content.main, simplifiedMainWords, 2_500L)!!, 0.001f)
        // 连续轮询返回同一个缓存实例
        val rowWordsSecondPoll = AodLyricRowsApply.currentWords(
            style = style,
            mainText = content.main,
            simplifyTraditional = true,
            context = context,
        )
        assertSame(rowWords.main, rowWordsSecondPoll.main)

        // Apple Music 隔离
        val appleContent = NotificationMediaAodLyricHooker.currentContent(
            style = style,
            playerPackageName = "com.apple.android.music",
            context = context,
            prefsOverride = prefs,
        )
        assertEquals("繁體歌聲", appleContent.main)
        assertEquals("這裡", appleContent.backing)
        assertEquals("愛戀", appleContent.translation)
    }

    @Test
    fun `live notification presenter simplifies lyric only for non apple music without changing title`() {
        val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
        try {
            val paint = android.graphics.Paint()
            val presenter = NotificationPresenter(
                context = context,
                scope = scope,
                lyricSplitter = LyricSplitter(paint, context.resources.displayMetrics),
            )
            prefs.edit(commit = true) {
                putBoolean(RootConstants.KEY_HOOK_SIMPLIFY_TRADITIONAL_LYRICS, true)
                putBoolean(com.juren233.hyperlyricsenhanced.common.ServiceConstants.KEY_NOTIFICATION_ISLAND_DISABLE_LYRIC_SPLIT, true)
            }

            val spotifyData = SyncData(
                identityTitle = "繁體歌名",
                identityArtist = "繁體歌手",
                identityAlbum = "繁體專輯",
                dynamicTitle = "繁體歌手 - 繁體歌名",
                duration = 180_000L,
                position = 1_500L,
                isPlaying = true,
                currentPackageName = "com.spotify.music",
                isNewSong = false,
                albumBitmap = null,
                notificationAlbumBitmap = null,
                notificationAlbumBitmapCircular = null,
                identifier = "spotify-track-1",
            )
            presenter.dispatchLyricContent("繁體歌聲", spotifyData, hasScrollLyrics = true)
            assertEquals("繁体歌声", DynamicLyricData.currentState.songLyric)
            assertEquals("繁體歌名", DynamicLyricData.currentState.trackTitle)
            assertEquals("繁體歌手", DynamicLyricData.currentState.trackArtist)

            // 开关关闭恢复繁体
            prefs.edit(commit = true) {
                putBoolean(RootConstants.KEY_HOOK_SIMPLIFY_TRADITIONAL_LYRICS, false)
            }
            presenter.dispatchLyricContent("繁體歌聲", spotifyData, hasScrollLyrics = true)
            assertEquals("繁體歌聲", DynamicLyricData.currentState.songLyric)

            // Apple Music 不介入
            prefs.edit(commit = true) {
                putBoolean(RootConstants.KEY_HOOK_SIMPLIFY_TRADITIONAL_LYRICS, true)
            }
            val appleData = spotifyData.copy(currentPackageName = "com.apple.android.music")
            presenter.dispatchLyricContent("繁體歌聲", appleData, hasScrollLyrics = true)
            assertEquals("繁體歌聲", DynamicLyricData.currentState.songLyric)
        } finally {
            scope.cancel()
        }
    }
}
