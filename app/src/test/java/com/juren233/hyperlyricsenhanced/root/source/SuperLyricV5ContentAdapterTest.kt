/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.source

import com.hchen.superlyricapi.LyricView
import com.hchen.superlyricapi.model.Line
import com.hchen.superlyricapi.model.Lyric
import com.hchen.superlyricapi.model.PlaybackState
import com.hchen.superlyricapi.model.Stop
import com.hchen.superlyricapi.model.StopReason
import com.hchen.superlyricapi.model.Word
import com.juren233.hyperlyricsenhanced.lyric.source.LyricSink
import com.juren233.hyperlyricsenhanced.lyric.source.TimelineContent
import com.juren233.hyperlyricsenhanced.root.timeline.TimelineContentPolicy
import com.juren233.hyperlyricsenhanced.timeline.model.TrackIdentity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SuperLyricV5ContentAdapterTest {
    private val sink = RecordingSink()
    private val adapter = SuperLyricV5ContentAdapter()

    @Test
    fun `full LyricView maps fields cleanly with phonetic to roma and isDuet to isAlignedRight`() {
        assertTrue(adapter.publish(view(), sink))

        val content = sink.contents.single()
        assertEquals("superlyric", content.sourceId)
        assertEquals(PLAYER, content.track?.packageName)
        assertNull("lyric.id 不得写入 TrackIdentity.mediaId", content.track?.mediaId)
        assertEquals("fp-1", content.song?.id)
        assertEquals("Song", content.song?.name)
        assertEquals("Artist", content.song?.artist)
        assertEquals(9000L, content.song?.duration)

        val lines = content.song!!.lyrics!!
        assertEquals(2, lines.size)
        assertEquals("Hello", lines[0].text)
        assertEquals("你好", lines[0].translation)
        assertEquals("ni hao", lines[0].roma)
        assertNull("phonetic 绝不能写入 secondary 槽位", lines[0].secondary)
        assertFalse(lines[0].isAlignedRight)
        assertEquals(1000L, lines[0].words!!.single().begin)
        assertEquals(2500L, lines[0].words!!.single().end)

        assertEquals("World", lines[1].text)
        assertEquals("世界", lines[1].translation)
        assertEquals("shi jie", lines[1].roma)
        assertNull(lines[1].secondary)
        assertTrue(lines[1].isAlignedRight)
        assertNull(lines[1].words)

        assertTrue(sink.positions.isEmpty())
        assertEquals(0, sink.stops)

        val anchor = TrackIdentity(PLAYER, "session-media-id", "Song", "Artist", "Album")
        assertEquals(
            TimelineContentPolicy.Decision.APPLY,
            TimelineContentPolicy.decide("superlyric", anchor, content),
        )
    }

    @Test
    fun `index, position, and state changes deduplicate and never push position`() {
        assertTrue(adapter.publish(view(index = 0, position = 1000L, state = PlaybackState.PLAYING), sink))
        assertFalse(adapter.publish(view(index = 1, position = 4500L, state = PlaybackState.PLAYING), sink))
        assertFalse(adapter.publish(view(index = 1, position = 5000L, state = PlaybackState.BUFFERING), sink))
        assertFalse(adapter.publish(view(index = 1, position = 5200L, state = PlaybackState.PAUSED), sink))

        assertEquals(1, sink.contents.size)
        assertTrue(sink.positions.isEmpty())
        assertEquals(0, sink.stops)
    }

    @Test
    fun `downstream mutation does not break deduplication`() {
        assertTrue(adapter.publish(view(), sink))
        sink.contents.single().song!!.lyrics!![0].translation = "mutated"
        assertFalse(adapter.publish(view(position = 2000L), sink))
        assertEquals(1, sink.contents.size)
    }

    @Test
    fun `blank title is ignored`() {
        val noTitle = view(lyric = sampleLyric(title = "   "))
        assertFalse(adapter.publish(noTitle, sink))
        assertTrue(sink.contents.isEmpty())
    }

    @Test
    fun `matching stop clears state and allows republish while mismatched stop is ignored`() {
        val lyric = sampleLyric()
        assertTrue(adapter.publish(view(lyric = lyric), sink))

        // 同一 Lyric 实例身份快路直接短路
        assertFalse(adapter.publish(view(lyric = lyric, index = 1, position = 4200L), sink))

        // 异包同 id stop 忽略
        assertFalse(adapter.onStop(Stop("fp-1", StopReason.STOPPED, "other.player")))
        // 同包矛盾 id stop 忽略（防 A->B->迟到 Stop(A) 抹掉 B）
        assertFalse(adapter.onStop(Stop("old-id", StopReason.STOPPED, PLAYER)))
        // publisher 为空但 id 不匹配 忽略
        assertFalse(adapter.onStop(Stop("wrong-id", StopReason.STOPPED, null)))
        assertFalse(adapter.publish(view(lyric = lyric, position = 2000L), sink))
        assertEquals(1, sink.contents.size)

        // 同包匹配 id -> 清屏
        assertTrue(adapter.onStop(Stop("fp-1", StopReason.STOPPED, PLAYER)))
        assertTrue(adapter.publish(view(lyric = lyric, position = 2000L), sink))
        assertEquals(2, sink.contents.size)

        // 同包缺 id -> 允许包级兜底清屏
        assertTrue(adapter.onStop(Stop("", StopReason.STOPPED, PLAYER)))
        assertTrue(adapter.publish(view(lyric = lyric, position = 2500L), sink))
        assertEquals(3, sink.contents.size)

        // publisher 为空且 id 匹配 -> 清屏
        assertTrue(adapter.onStop(Stop("fp-1", StopReason.CLEARED, null)))
        assertTrue(adapter.publish(view(lyric = lyric), sink))
        assertEquals(4, sink.contents.size)
    }

    @Test
    fun `zero duration lines prefer valid word end and positive line end expands to cover words`() {
        val lyric = Lyric(
            id = "fp-word-end",
            title = "Song",
            artist = "Artist",
            album = "Album",
            duration = 60_000L,
            lines = listOf(
                // end <= start 但词尾有效 -> 优先用词尾 12_500，不拉长到下一行/整首结尾
                Line("ValidWords", 10_000L, 10_000L, listOf(Word("ValidWords", 10_000L, 12_500L))),
                // end > start 但词尾越界 -> 行尾扩至词尾 19_000
                Line("ShortLine", 15_000L, 17_000L, listOf(Word("ShortLine", 15_000L, 19_000L))),
            ),
        )
        assertTrue(adapter.publish(view(lyric = lyric), sink))
        val lines = sink.contents.single().song!!.lyrics!!
        assertEquals(12_500L, lines[0].end)
        assertEquals(19_000L, lines[1].end)
    }

    @Test
    fun `zero duration lines fall back to next strictly later start, duration, or 5000ms`() {
        val lyric = Lyric(
            id = "fp-zero",
            title = "Song",
            artist = "Artist",
            album = "Album",
            duration = 18_000L,
            lines = listOf(
                Line("A", 10_000L, 10_000L, listOf(Word("A", 10_000L, 10_000L))),
                Line("B", 10_000L, 10_000L, emptyList()),
                Line("C", 14_000L, 15_500L, listOf(Word("C", 14_000L, 15_500L))),
                Line("D", 16_000L, 16_000L, listOf(Word("D", 16_000L, 16_000L))),
            ),
        )
        assertTrue(adapter.publish(view(lyric = lyric), sink))
        val lines = sink.contents.single().song!!.lyrics!!
        assertEquals(14_000L, lines[0].end)
        assertEquals(14_000L, lines[0].words!!.last().end)
        assertEquals(14_000L, lines[1].end)
        // 合法的 end > start 行原样保留
        assertEquals(15_500L, lines[2].end)
        assertEquals(15_500L, lines[2].words!!.last().end)
        // 末行使用歌曲 duration 18_000L
        assertEquals(18_000L, lines[3].end)
        assertEquals(18_000L, lines[3].words!!.last().end)

        val noDurationLyric = Lyric(
            id = "fp-zero-2",
            title = "Song",
            artist = "Artist",
            album = "Album",
            duration = 0L,
            lines = listOf(Line("Only", 10_000L, 10_000L, listOf(Word("Only", 10_000L, 10_000L)))),
        )
        assertTrue(adapter.publish(view(lyric = noDurationLyric), sink))
        val lastLine = sink.contents.last().song!!.lyrics!!.single()
        assertEquals(15_000L, lastLine.end)
        assertEquals(15_000L, lastLine.words!!.last().end)
    }

    private fun sampleLyric(title: String = "Song") = Lyric(
        id = "fp-1",
        title = title,
        artist = "Artist",
        album = "Album",
        duration = 9000L,
        lines = listOf(
            Line(
                text = "Hello",
                start = 1000L,
                end = 3000L,
                words = listOf(Word("Hello", 1000L, 2500L)),
                translation = "你好",
                phonetic = "ni hao",
                isDuet = false,
            ),
            Line(
                text = "World",
                start = 4000L,
                end = 6000L,
                words = emptyList(),
                translation = "世界",
                phonetic = "shi jie",
                isDuet = true,
            ),
        ),
    )

    private fun view(
        lyric: Lyric = sampleLyric(),
        index: Int = 0,
        position: Long = 1000L,
        state: PlaybackState = PlaybackState.PLAYING,
        publisher: String? = PLAYER,
    ): LyricView = LyricView::class.java
        .getDeclaredConstructor(
            Lyric::class.java,
            Int::class.javaPrimitiveType,
            Long::class.javaPrimitiveType,
            Float::class.javaPrimitiveType,
            PlaybackState::class.java,
            String::class.java,
            Long::class.javaPrimitiveType,
        )
        .newInstance(lyric, index, position, 1.0f, state, publisher, 12345L)

    private class RecordingSink : LyricSink {
        val contents = mutableListOf<TimelineContent>()
        val positions = mutableListOf<Long>()
        var stops = 0

        override fun onTimelineContent(content: TimelineContent) {
            contents += content
        }
        override fun onPositionChanged(position: Long) {
            positions += position
        }
        override fun onStop() {
            stops++
        }
        override fun onLyricLine(line: Any?) = Unit
        override fun onPlainText(text: String?) = Unit
        override fun onMetadata(title: String?, artist: String?, album: String?, publisher: String?) = Unit
        override fun onSongChanged(song: Any?) = error("Full songs must enter the unified timeline")
        override fun onPlaybackStateChanged(isPlaying: Boolean) = Unit
    }

    private companion object {
        const val PLAYER = "test.player"
    }
}
