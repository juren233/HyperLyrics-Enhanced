package com.juren233.hyperlyricsenhanced.root.source

import com.juren233.hyperlyricsenhanced.lyric.LrcLine
import com.juren233.hyperlyricsenhanced.lyric.model.Song
import com.juren233.hyperlyricsenhanced.lyric.model.lyricMetadataOf
import com.juren233.hyperlyricsenhanced.common.lyric.LyricMetadataKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineFallbackSongMapperTest {

    @Test
    fun `maps sorted lrc lines to rich lyric timing`() {
        val song = Song(id = "apple-id", name = "Song", artist = "Artist", duration = 10_000L)

        val mapped = OnlineFallbackSongMapper.map(
            song,
            listOf(
                LrcLine(4_000L, "Second"),
                LrcLine(1_000L, "First")
            )
        )

        assertNotNull(mapped)
        assertEquals("apple-id", mapped?.id)
        assertEquals(1_000L, mapped?.lyrics?.get(0)?.begin)
        assertEquals(4_000L, mapped?.lyrics?.get(0)?.end)
        assertEquals(4_000L, mapped?.lyrics?.get(1)?.begin)
        assertEquals(10_000L, mapped?.lyrics?.get(1)?.end)
    }

    @Test
    fun `drops blank and duplicate timestamp lines`() {
        val mapped = OnlineFallbackSongMapper.map(
            Song(name = "Song"),
            listOf(
                LrcLine(1_000L, ""),
                LrcLine(2_000L, "First"),
                LrcLine(2_000L, "Duplicate")
            )
        )

        assertEquals(1, mapped?.lyrics?.size)
        assertEquals("First", mapped?.lyrics?.single()?.text)
        assertEquals(7_000L, mapped?.lyrics?.single()?.end)
    }

    @Test
    fun `carries online translation into rich lyric line`() {
        val mapped = OnlineFallbackSongMapper.map(
            Song(name = "Song", duration = 10_000L),
            listOf(
                LrcLine(1_000L, "First", "第一句"),
                LrcLine(4_000L, "Second", "   ")
            )
        )

        assertEquals("第一句", mapped?.lyrics?.get(0)?.translation)
        assertNull(mapped?.lyrics?.get(1)?.translation)
    }

    @Test
    fun `drops slash only translation placeholders from fallback song`() {
        val mapped = OnlineFallbackSongMapper.map(
            Song(name = "Song", duration = 10_000L),
            listOf(
                LrcLine(1_000L, "First", "// //"),
                LrcLine(4_000L, "Second", "真实 / 译文"),
            )
        )

        assertNull(mapped?.lyrics?.get(0)?.translation)
        assertEquals("真实 / 译文", mapped?.lyrics?.get(1)?.translation)
    }

    @Test
    fun `carries online pronunciation into rich lyric line`() {
        val mapped = OnlineFallbackSongMapper.map(
            Song(name = "Song", duration = 10_000L),
            listOf(
                LrcLine(
                    startTimeMs = 1_000L,
                    content = "君の名は",
                    romanization = "Kimi no na wa",
                ),
                LrcLine(
                    startTimeMs = 4_000L,
                    content = "次の行",
                    romanization = "   ",
                ),
            )
        )

        assertEquals("Kimi no na wa", mapped?.lyrics?.get(0)?.roma)
        assertNull(mapped?.lyrics?.get(1)?.roma)
    }

    @Test
    fun `drops non Roman and copied pronunciation from fallback song`() {
        val mapped = OnlineFallbackSongMapper.map(
            Song(name = "Song", duration = 10_000L),
            listOf(
                LrcLine(
                    startTimeMs = 1_000L,
                    content = "Getting washed",
                    romanization = "ゲッティング ウォッシュト",
                ),
                LrcLine(
                    startTimeMs = 4_000L,
                    content = "Home",
                    romanization = "HOME",
                ),
            ),
        )

        assertNull(mapped?.lyrics?.get(0)?.roma)
        assertNull(mapped?.lyrics?.get(1)?.roma)
    }

    @Test
    fun `preserves explicit lrc endTimeMs before an instrumental gap`() {
        val mapped = OnlineFallbackSongMapper.map(
            Song(name = "Song", duration = 30_000L),
            listOf(
                LrcLine(1_000L, "First", endTimeMs = 3_500L),
                LrcLine(15_000L, "Second"),
            )
        )

        assertEquals(3_500L, mapped?.lyrics?.get(0)?.end)
        assertEquals(2_500L, mapped?.lyrics?.get(0)?.duration)
        assertEquals(30_000L, mapped?.lyrics?.get(1)?.end)
    }

    @Test
    fun `preserves explicit sourceLines ends including word timed last line`() {
        val mapped = OnlineFallbackSongMapper.map(
            baseSong = Song(name = "Song", duration = 30_000L),
            lines = listOf(LrcLine(1_000L, "First"), LrcLine(15_000L, "Second")),
            sourceLines = listOf(
                com.juren233.hyperlyricsenhanced.online.model.LyricsLine(
                    start = 1_000L,
                    end = 4_000L,
                    words = listOf(
                        com.juren233.hyperlyricsenhanced.online.model.LyricsWord(1_000L, 2_500L, "Fir"),
                        com.juren233.hyperlyricsenhanced.online.model.LyricsWord(2_500L, 4_000L, "st"),
                    ),
                ),
                com.juren233.hyperlyricsenhanced.online.model.LyricsLine(
                    start = 15_000L,
                    end = 18_000L,
                    words = listOf(
                        com.juren233.hyperlyricsenhanced.online.model.LyricsWord(15_000L, 16_500L, "Sec"),
                        com.juren233.hyperlyricsenhanced.online.model.LyricsWord(16_500L, 18_000L, "ond"),
                    ),
                ),
            ),
        ) ?: error("expected mapped song")

        assertEquals(4_000L, mapped.lyrics!![0].end)
        assertEquals(3_000L, mapped.lyrics!![0].duration)
        assertEquals(18_000L, mapped.lyrics!![1].end)
    }

    @Test
    fun `returns null when no usable lines exist`() {
        assertNull(
            OnlineFallbackSongMapper.map(
                Song(name = "Song"),
                listOf(LrcLine(-1L, "Invalid"), LrcLine(0L, " "))
            )
        )
    }
    @Test
    fun `preserves multi line plain text fallback sharing begin zero as untimed lyrics`() {
        val mapped = OnlineFallbackSongMapper.map(
            Song(name = "Song", duration = 10_000L),
            listOf(
                LrcLine(0L, "第一句"),
                LrcLine(0L, "第二句"),
                LrcLine(0L, "第三句"),
            )
        )
        assertEquals(listOf("第一句", "第二句", "第三句"), mapped?.lyrics?.map { it.text })
        assertTrue(mapped?.lyrics.orEmpty().all { it.begin == 0L && it.end == 0L })
    }

    @Test
    fun `preserves single plain line at begin zero without inventing duration`() {
        val mapped = OnlineFallbackSongMapper.map(
            Song(name = "Song", duration = 10_000L),
            listOf(LrcLine(0L, "单行纯文本"))
        )
        assertEquals(0L, mapped?.lyrics?.single()?.begin)
        assertEquals(0L, mapped?.lyrics?.single()?.end)
    }

    @Test
    fun `preserves mid song three or more shared timestamp lines with identical end`() {
        val mapped = OnlineFallbackSongMapper.map(
            Song(name = "Song", duration = 10_000L),
            listOf(
                LrcLine(5_000L, "第一句"),
                LrcLine(5_000L, "第二句"),
                LrcLine(5_000L, "第三句"),
            )
        ) ?: error("expected mapped song")
        assertEquals(listOf("第一句", "第二句", "第三句"), mapped.lyrics?.map { it.text })
        assertTrue(mapped.lyrics.orEmpty().all { it.begin == 5_000L && it.end == 5_000L })
    }

    @Test
    fun `preserves shared timestamp lines when apple native untimed marker is present`() {
        val mapped = OnlineFallbackSongMapper.map(
            Song(
                name = "Song",
                duration = 10_000L,
                metadata = lyricMetadataOf(LyricMetadataKeys.APPLE_NATIVE_LYRICS_UNTIMED to "true"),
            ),
            listOf(
                LrcLine(5_000L, "第一句"),
                LrcLine(5_000L, "第二句"),
            )
        ) ?: error("expected mapped song")
        assertEquals(listOf("第一句", "第二句"), mapped.lyrics?.map { it.text })
    }

}
