/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.source

import com.juren233.hyperlyricsenhanced.lyric.source.LyricSink
import com.juren233.hyperlyricsenhanced.lyric.source.TimelineContent
import com.juren233.hyperlyricsenhanced.timeline.model.TrackIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricInfoPublisherStateTest {

    @Test
    fun `pending placeholder triggers single onStop and later real lyrics republish`() {
        val state = LyricInfoPublisherState()
        val sink = RecordingSink()
        val sessionA = Any()
        val pkg = "com.test.player"
        val track = TrackIdentity(packageName = pkg, title = "Song", artist = "Artist", mediaId = "m1")

        val songA = """{"songName":"A","artist":"Artist","lyric":"[00:01.00]First"}"""
        val pending = """{"songName":"B","artist":"Artist","lyric":"","rawLyric":""}"""
        val songB = """{"songName":"B","artist":"Artist","rawLyric":"[00:01.000]<00:01.000>Second"}"""

        assertTrue(state.publish(sessionA, songA, sink, { track.copy(title = "A") }) is LyricInfoPublishOutcome.Published)
        assertEquals(1, sink.contents.size)
        assertEquals(0, sink.stops)

        // 首次占位包清屏
        assertEquals(LyricInfoPublishOutcome.Stopped, state.publish(sessionA, pending, sink, { track.copy(title = "B", mediaId = "m2") }))
        assertEquals(1, sink.stops)

        // 重复占位包不重复触发 onStop
        assertEquals(LyricInfoPublishOutcome.Ignored, state.publish(sessionA, pending, sink, { track.copy(title = "B", mediaId = "m2") }))
        assertEquals(1, sink.stops)

        // 异步歌词到达后正常提交
        assertTrue(state.publish(sessionA, songB, sink, { track.copy(title = "B", mediaId = "m2") }) is LyricInfoPublishOutcome.Published)
        assertEquals(2, sink.contents.size)
        assertEquals("Second", sink.contents.last().song!!.lyrics!!.single().text)
    }

    @Test
    fun `same package secondary session cannot clear or hijack active session`() {
        val state = LyricInfoPublisherState()
        val sink = RecordingSink()
        val sessionA = Any()
        val sessionB = Any()
        val pkg = "com.same.player"
        val track = TrackIdentity(packageName = pkg, title = "A", artist = "Artist", mediaId = "m1")

        val songA = """{"songName":"A","artist":"Artist","lyric":"[00:01.00]First"}"""
        val pending = """{"songName":"A","artist":"Artist","lyric":""}"""

        assertTrue(state.publish(sessionA, songA, sink, { track }) is LyricInfoPublishOutcome.Published)

        // 同包另一会话 B 发送空串或占位包，不得清掉 A
        assertEquals(LyricInfoPublishOutcome.Ignored, state.publish(sessionB, "", sink, { track }))
        assertEquals(LyricInfoPublishOutcome.Ignored, state.publish(sessionB, pending, sink, { track }))
        assertEquals(0, sink.stops)

        // 同包另一会话 B 发送相同原文，不得抢走 activeSessionKey
        assertEquals(LyricInfoPublishOutcome.Ignored, state.publish(sessionB, songA, sink, { track }))
        assertEquals(1, sink.contents.size)

        // A 自己发空串仍能正常清屏，说明归属权仍在 A
        assertEquals(LyricInfoPublishOutcome.Stopped, state.publish(sessionA, "", sink, { track }))
        assertEquals(1, sink.stops)
    }

    @Test
    fun `malformed or truncated JSON is ignored without stopping active session`() {
        val state = LyricInfoPublisherState()
        val sink = RecordingSink()
        val sessionA = Any()
        val track = TrackIdentity(packageName = "com.test.player", title = "A", artist = "Artist", mediaId = "m1")

        val songA = """{"songName":"A","artist":"Artist","lyric":"[00:01.00]First"}"""
        assertTrue(state.publish(sessionA, songA, sink, { track }) is LyricInfoPublishOutcome.Published)

        assertEquals(LyricInfoPublishOutcome.Ignored, state.publish(sessionA, """{"lyric":"[00:01.00""", sink, { track }))
        assertEquals(LyricInfoPublishOutcome.Ignored, state.publish(sessionA, """{"foo":"bar"}""", sink, { track }))
        assertEquals(LyricInfoPublishOutcome.Ignored, state.publish(sessionA, """{"lyric":"plain garbage"}""", sink, { track }))
        assertEquals(0, sink.stops)
    }

    @Test
    fun `same raw string with different mediaId republishes instead of dropping`() {
        val state = LyricInfoPublisherState()
        val sink = RecordingSink()
        val sessionA = Any()
        val raw = """{"songName":"A","artist":"Artist","lyric":"[00:01.00]First"}"""
        val track1 = TrackIdentity(packageName = "com.test.player", title = "A", artist = "Artist", mediaId = "m1")
        val track2 = track1.copy(mediaId = "m2")

        assertTrue(state.publish(sessionA, raw, sink, { track1 }) is LyricInfoPublishOutcome.Published)
        assertEquals(LyricInfoPublishOutcome.Unchanged, state.publish(sessionA, raw, sink, { track1 }))
        assertTrue(state.publish(sessionA, raw, sink, { track2 }) is LyricInfoPublishOutcome.Published)
        assertEquals(2, sink.contents.size)
        assertEquals("m2", sink.contents.last().track?.mediaId)
    }

    private class RecordingSink : LyricSink {
        val contents = mutableListOf<TimelineContent>()
        var stops = 0

        override fun onTimelineContent(content: TimelineContent) {
            contents += content
        }
        override fun onStop() {
            stops++
        }
        override fun onLyricLine(line: Any?) = Unit
        override fun onPlainText(text: String?) = Unit
        override fun onMetadata(title: String?, artist: String?, album: String?, publisher: String?) = Unit
        override fun onPositionChanged(position: Long) = Unit
        override fun onSongChanged(song: Any?) = Unit
        override fun onPlaybackStateChanged(isPlaying: Boolean) = Unit
    }
}
