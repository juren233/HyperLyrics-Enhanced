/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root

import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ResultReceiver
import com.juren233.hyperlyricsenhanced.common.lyric.LyricMetadataKeys
import com.juren233.hyperlyricsenhanced.common.media.NowPlayingSnapshotIpc
import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.model.Song
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 超级岛 / AOD / 文字样式等设置页实时预览使用的当前播放快照不应把间奏指示器（•••）
 * 当作歌词显示：前奏期间展示即将到来的第一句真实歌词，间奏期间保持最近一句真实歌词。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NowPlayingPreviewInterludeFilterTest {

    private val context = RuntimeEnvironment.getApplication()

    @After
    fun tearDown() {
        LyriconDataBridge.clearState()
    }

    private fun sampleSongWithIntroAndInterlude(): Song = Song(
        id = "song-interlude-1",
        name = "星降る夜",
        artist = "Hoshino",
        duration = 60_000L,
        lyrics = listOf(
            RichLyricLine(
                begin = 12_000L,
                end = 16_000L,
                duration = 4_000L,
                text = "星が降る夜に",
                translation = "在星落的夜晚",
                roma = "hoshi ga furu yoru ni",
            ),
            RichLyricLine(
                begin = 16_500L,
                end = 20_000L,
                duration = 3_500L,
                text = "君の名前を呼んだ",
                translation = "呼唤了你的名字",
                roma = "kimi no namae wo yonda",
            ),
            // 20s -> 34s 为 14 秒长间奏（>= 7s），LyriconDataBridge 会切到 ••• 间奏指示行。
            RichLyricLine(
                begin = 34_000L,
                end = 39_000L,
                duration = 5_000L,
                text = "もう一度会えるまで",
                translation = "直到再次相见",
                roma = "mou ichido aeru made",
            ),
        ),
    )

    @Test
    fun introInterlude_keepsFirstRealLyricInsteadOfInterludeIndicator() {
        LyriconDataBridge.updateLyricPackage("com.example.player")
        LyriconDataBridge.updatePlaybackState(true)
        LyriconDataBridge.updateSong(sampleSongWithIntroAndInterlude())
        LyriconDataBridge.updatePosition(2_000L)

        // 超级岛/AOD 真机数据桥此时处于前奏间奏指示器状态（•••）
        assertEquals("•••", LyriconDataBridge.currentLyricLine?.text)
        assertTrue(LyriconDataBridge.currentLyricLine?.metadata?.getBoolean(LyricMetadataKeys.INSTRUMENTAL) == true)

        val captured = NowPlayingSnapshotCapture.capture(context)
        assertNotNull(captured)
        assertEquals("星が降る夜に", captured!!.snapshot.lyric)
        assertEquals("在星落的夜晚", captured.snapshot.translation)
        assertEquals("hoshi ga furu yoru ni", captured.snapshot.roma)
        assertEquals("君の名前を呼んだ", captured.snapshot.nextLyric)
    }

    @Test
    fun midSongInterlude_retainsPreviousRealLyricAndUpcomingNextLyric() {
        LyriconDataBridge.updateLyricPackage("com.example.player")
        LyriconDataBridge.updatePlaybackState(true)
        LyriconDataBridge.updateSong(sampleSongWithIntroAndInterlude())

        // 唱到第 2 句
        LyriconDataBridge.updatePosition(17_500L)
        val duringLine2 = NowPlayingSnapshotCapture.capture(context)!!
        assertEquals("君の名前を呼んだ", duringLine2.snapshot.lyric)
        assertEquals("もう一度会えるまで", duringLine2.snapshot.nextLyric)

        // 进入第 2 句与第 3 句之间的长间奏
        LyriconDataBridge.updatePosition(25_000L)
        assertEquals("•••", LyriconDataBridge.currentLyricLine?.text)

        val duringInterlude = NowPlayingSnapshotCapture.capture(context)!!
        assertEquals("君の名前を呼んだ", duringInterlude.snapshot.lyric)
        assertEquals("呼唤了你的名字", duringInterlude.snapshot.translation)
        assertEquals("kimi no namae wo yonda", duringInterlude.snapshot.roma)
        assertEquals("もう一度会えるまで", duringInterlude.snapshot.nextLyric)

        // 间奏结束切到第 3 句
        LyriconDataBridge.updatePosition(35_000L)
        val duringLine3 = NowPlayingSnapshotCapture.capture(context)!!
        assertEquals("もう一度会えるまで", duringLine3.snapshot.lyric)
        assertEquals("", duringLine3.snapshot.nextLyric)
    }

    @Test
    fun midSongInterlude_afterBlankSpacerLine_walksBackToPreviousRealLyric() {
        val song = Song(
            id = "song-blank-spacer",
            name = "Blank Spacer",
            artist = "Artist",
            duration = 50_000L,
            lyrics = listOf(
                RichLyricLine(begin = 1_000L, end = 5_000L, duration = 4_000L, text = "第一句真实歌词"),
                RichLyricLine(begin = 5_000L, end = 5_000L, duration = 0L, text = ""),
                RichLyricLine(begin = 20_000L, end = 25_000L, duration = 5_000L, text = "第二句真实歌词"),
            ),
        )
        LyriconDataBridge.updateLyricPackage("com.example.player")
        LyriconDataBridge.updatePlaybackState(true)
        LyriconDataBridge.updateSong(song)
        LyriconDataBridge.updatePosition(10_000L)

        assertEquals("•••", LyriconDataBridge.currentLyricLine?.text)
        val captured = NowPlayingSnapshotCapture.capture(context)!!
        assertEquals("第一句真实歌词", captured.snapshot.lyric)
        assertEquals("第二句真实歌词", captured.snapshot.nextLyric)
    }

    @Test
    fun textMode_interludeIndicatorRetainsPreviousRealLyric() {
        LyriconDataBridge.updateLyricPackage("com.example.player")
        LyriconDataBridge.updatePlaybackState(true)
        LyriconDataBridge.updateLyric("纯文本模式第一句")
        assertEquals("纯文本模式第一句", NowPlayingSnapshotCapture.capture(context)!!.snapshot.lyric)

        LyriconDataBridge.updateLyric("•••")
        assertEquals("纯文本模式第一句", NowPlayingSnapshotCapture.capture(context)!!.snapshot.lyric)
    }

    @Test
    fun songWithoutLyrics_keepsEmptyLyricWithoutBreakingFallback() {
        LyriconDataBridge.updateLyricPackage("com.example.player")
        LyriconDataBridge.updatePlaybackState(true)
        LyriconDataBridge.updateSong(
            Song(id = "pure-1", name = "纯音乐曲目", artist = "演奏者", duration = 120_000L, lyrics = emptyList()),
        )

        val captured = NowPlayingSnapshotCapture.capture(context)!!
        assertEquals("纯音乐曲目", captured.snapshot.title)
        assertEquals("", captured.snapshot.lyric)
        assertNull(LyriconDataBridge.currentPreviewLyricLines().current)
    }

    @Test
    fun publisherSkipsRedundantPushWhenEnteringMidSongInterlude() {
        val pushes = mutableListOf<Bundle>()
        val receiver = object : ResultReceiver(null) {
            override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                if (resultCode == NowPlayingSnapshotIpc.RESULT_SNAPSHOT && resultData != null) pushes += resultData
            }
        }
        val token = Binder()
        val publisher = NowPlayingSnapshotPublisher(
            isAlive = { true },
            workerFactory = { Handler(Looper.getMainLooper()) },
        )
        try {
            LyriconDataBridge.updateLyricPackage("com.example.player")
            LyriconDataBridge.updatePlaybackState(true)
            LyriconDataBridge.updateSong(sampleSongWithIntroAndInterlude())
            LyriconDataBridge.updatePosition(17_500L)

            publisher.handle(context, NowPlayingSnapshotIpc.Request.Subscribe(token, receiver, null), -1)
            assertEquals(1, pushes.size)
            assertEquals("君の名前を呼んだ", NowPlayingSnapshotIpc.decode(pushes.last())!!.lyric)

            // 切进间奏：快照歌词仍保持上一句，发布器去重，不发冗余推送
            LyriconDataBridge.updatePosition(25_000L)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(NowPlayingSnapshotPublisher.COALESCE_MS + 10))
            assertEquals(1, pushes.size)

            // 切出间奏到下一句：正常推送新歌词
            LyriconDataBridge.updatePosition(35_000L)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(NowPlayingSnapshotPublisher.COALESCE_MS + 10))
            assertEquals(2, pushes.size)
            assertEquals("もう一度会えるまで", NowPlayingSnapshotIpc.decode(pushes.last())!!.lyric)
        } finally {
            publisher.handle(context, NowPlayingSnapshotIpc.Request.Unsubscribe(token), -1)
        }
    }

    @Test
    fun captureIncludesContextWindowFilteringInterludesAndPreservesDuetMetadataAcrossIpc() {
        val song = Song(
            id = "song-duet-context",
            name = "对唱上下文",
            artist = "歌手A / 歌手B",
            duration = 90_000L,
            lyrics = listOf(
                RichLyricLine(
                    begin = 1_000L,
                    end = 4_000L,
                    duration = 3_000L,
                    text = "第一句左唱",
                    translation = "Line 1",
                    roma = "line 1",
                    isAlignedRight = false,
                ),
                RichLyricLine(
                    begin = 4_500L,
                    end = 8_000L,
                    duration = 3_500L,
                    text = "第二句右唱",
                    translation = "Line 2",
                    roma = "line 2",
                    isAlignedRight = true,
                ),
                // 8s -> 20s 为长间奏（12s >= 7s），期间也有占位空行
                RichLyricLine(begin = 8_000L, end = 8_000L, duration = 0L, text = ""),
                RichLyricLine(
                    begin = 20_000L,
                    end = 24_000L,
                    duration = 4_000L,
                    text = "第三句合唱",
                    translation = "Line 3",
                    roma = "line 3",
                    isAlignedRight = false,
                    metadata = com.juren233.hyperlyricsenhanced.lyric.model.lyricMetadataOf(
                        LyricMetadataKeys.GROUP_VOCALS to "true",
                    ),
                ),
                RichLyricLine(begin = 24_500L, end = 28_000L, duration = 3_500L, text = "第四句右唱", isAlignedRight = true),
                RichLyricLine(begin = 28_500L, end = 32_000L, duration = 3_500L, text = "第五句", isAlignedRight = false),
                RichLyricLine(begin = 32_500L, end = 36_000L, duration = 3_500L, text = "第六句", isAlignedRight = false),
                RichLyricLine(begin = 36_500L, end = 40_000L, duration = 3_500L, text = "第七句", isAlignedRight = false),
            ),
        )
        LyriconDataBridge.updateLyricPackage("com.example.player")
        LyriconDataBridge.updatePlaybackState(true)
        LyriconDataBridge.updateSong(song)

        // 位于第 2 句（右唱）时：上一句为第 1 句，后续窗口跳过空白占位行取到第 3..6 句（最多 4 句）
        LyriconDataBridge.updatePosition(5_000L)
        val capturedAtLine2 = NowPlayingSnapshotCapture.capture(context)!!.snapshot
        assertTrue(capturedAtLine2.isDuetSong)
        assertTrue(capturedAtLine2.lyricAlignedRight)
        assertFalse(capturedAtLine2.lyricGroupVocals)
        assertFalse(capturedAtLine2.nextLyricAlignedRight)
        assertTrue(capturedAtLine2.nextLyricGroupVocals)
        assertEquals(listOf("第一句左唱"), capturedAtLine2.prevLyrics.map { it.text })
        assertEquals(listOf("第三句合唱", "第四句右唱", "第五句", "第六句"), capturedAtLine2.nextLyrics.map { it.text })
        assertTrue(capturedAtLine2.nextLyrics[0].groupVocals)
        assertTrue(capturedAtLine2.nextLyrics[1].alignedRight)

        // 经 IPC 编解码往返后完全一致
        val roundTripped = NowPlayingSnapshotIpc.decode(NowPlayingSnapshotIpc.encode(capturedAtLine2, null, null))
        assertEquals(capturedAtLine2, roundTripped)

        // 进入长间奏（•••）：仍保持第 2 句及其上下文，不出现 •••
        LyriconDataBridge.updatePosition(12_000L)
        assertEquals("•••", LyriconDataBridge.currentLyricLine?.text)
        val capturedInInterlude = NowPlayingSnapshotCapture.capture(context)!!.snapshot
        assertEquals("第二句右唱", capturedInInterlude.lyric)
        assertEquals(listOf("第一句左唱"), capturedInInterlude.prevLyrics.map { it.text })
        assertEquals(listOf("第三句合唱", "第四句右唱", "第五句", "第六句"), capturedInInterlude.nextLyrics.map { it.text })
    }
}
