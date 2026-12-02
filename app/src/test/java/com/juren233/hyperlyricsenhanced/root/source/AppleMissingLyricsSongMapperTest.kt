/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.source

import com.juren233.hyperlyricsenhanced.common.lyric.LyricMetadataKeys
import com.juren233.hyperlyricsenhanced.common.lyric.AppleMissingLyricsSourceInfo
import com.juren233.hyperlyricsenhanced.common.lyric.AppleMissingLyricsSourceStatus
import com.juren233.hyperlyricsenhanced.lyric.model.Song
import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.model.lyricMetadataOf
import com.juren233.hyperlyricsenhanced.lyric.LrcLine
import com.juren233.hyperlyricsenhanced.online.model.LyricsLine
import com.juren233.hyperlyricsenhanced.online.model.LyricsWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppleMissingLyricsSongMapperTest {

    private fun word(start: Long, end: Long, text: String) = LyricsWord(start, end, text)

    private fun line(start: Long, words: List<LyricsWord>) = LyricsLine(
        start = start,
        end = start + 1_000L,
        words = words,
    )

    @Test
    fun `map preserves per-word timelines and marks supplement payload`() {
        val baseSong = Song(
            id = "123",
            name = "无歌词歌曲",
            artist = "测试歌手",
            duration = 5_000L,
        )
        val mapped = AppleMissingLyricsSongMapper.map(
            baseSong = baseSong,
            lines = listOf(
                line(0L, listOf(word(0L, 300L, "第一"), word(300L, 700L, "句"))),
                line(1_000L, listOf(word(1_000L, 2_000L, "第二句"))),
            ),
        ) ?: error("expected mapped song")

        assertEquals("123", mapped.id)
        assertTrue(
            mapped.metadata?.getString(LyricMetadataKeys.APPLE_MISSING_LYRICS_SUPPLEMENT)
                .toBoolean()
        )
        assertEquals(2, mapped.lyrics?.size)
        val first = mapped.lyrics!![0]
        assertEquals("第一句", first.text)
        assertEquals(2, first.words?.size)
        assertEquals("第一", first.words!![0].text)
        assertEquals(0L, first.words!![0].begin)
        assertEquals(300L, first.words!![0].end)
        assertEquals(1_000L, first.end)
    }

    @Test
    fun `map preserves base metadata entries`() {
        val baseSong = Song(
            id = "123",
            name = "歌",
            duration = 5_000L,
            metadata = lyricMetadataOf("customKey" to "customValue"),
        )
        val mapped = AppleMissingLyricsSongMapper.map(
            baseSong = baseSong,
            lines = listOf(line(0L, listOf(word(0L, 1_000L, "词")))),
        ) ?: error("expected mapped song")

        assertEquals("customValue", mapped.metadata?.getString("customKey"))
    }

    @Test
    fun `map rejects blank or invalid lines`() {
        val baseSong = Song(id = "123", name = "歌", duration = 5_000L)
        assertNull(
            AppleMissingLyricsSongMapper.map(baseSong, emptyList())
        )
        assertNull(
            AppleMissingLyricsSongMapper.map(
                baseSong,
                listOf(line(0L, listOf(word(0L, 1_000L, "   ")))),
            )
        )
    }

    @Test
    fun `map fills last line end from duration`() {
        val baseSong = Song(id = "123", name = "歌", duration = 9_000L)
        val mapped = AppleMissingLyricsSongMapper.map(
            baseSong = baseSong,
            lines = listOf(line(1_000L, listOf(word(1_000L, 2_000L, "尾句")))),
        ) ?: error("expected mapped song")

        val last = mapped.lyrics!!.last()
        assertEquals(9_000L, last.end)
        assertEquals(8_000L, last.duration)
    }

    @Test
    fun `map preserves translation and source selection metadata`() {
        val baseSong = Song(id = "123", name = "歌", duration = 5_000L)
        val mapped = AppleMissingLyricsSongMapper.map(
            baseSong = baseSong,
            wordLines = listOf(line(0L, listOf(word(0L, 1_000L, "原句")))),
            lrcLines = listOf(LrcLine(0L, "原句", translation = "译句")),
            sourceInfo = AppleMissingLyricsSourceInfo(
                selectedSource = "KUWO",
                statuses = listOf(
                    AppleMissingLyricsSourceStatus("KUWO", true, true, false, 1),
                ),
            ),
        ) ?: error("expected mapped song")

        assertEquals("译句", mapped.lyrics!!.single().translation)
        assertEquals("KUWO", mapped.metadata?.getString(LyricMetadataKeys.APPLE_MISSING_LYRICS_SOURCE))
        assertEquals(
            "KUWO|true|true|false|1",
            mapped.metadata?.getString(LyricMetadataKeys.APPLE_MISSING_LYRICS_SOURCE_STATUSES),
        )
    }

    @Test
    fun `map reuses previous translation when switched source shifts line timing`() {
        val baseSong = Song(
            id = "123",
            name = "歌",
            duration = 5_000L,
            lyrics = listOf(
                RichLyricLine(
                    begin = 0L,
                    end = 1_000L,
                    text = "原句",
                    translation = "旧翻译",
                ),
            ),
        )
        val mapped = AppleMissingLyricsSongMapper.map(
            baseSong = baseSong,
            wordLines = listOf(line(240L, listOf(word(240L, 1_240L, "原句")))),
            lrcLines = listOf(LrcLine(240L, "原句")),
            sourceInfo = AppleMissingLyricsSourceInfo("KUGOU", emptyList()),
        ) ?: error("expected mapped song")

        assertEquals("旧翻译", mapped.lyrics!!.single().translation)
    }

    @Test
    fun `map synthesizes Apple word timings when source only has line timed lrc`() {
        val baseSong = Song(id = "123", name = "歌", duration = 5_000L)
        val mapped = AppleMissingLyricsSongMapper.map(
            baseSong = baseSong,
            wordLines = null,
            lrcLines = listOf(
                LrcLine(0L, "第一句", translation = "译句"),
                LrcLine(1_000L, "Hello world"),
            ),
            sourceInfo = AppleMissingLyricsSourceInfo(
                selectedSource = "NE",
                statuses = listOf(
                    AppleMissingLyricsSourceStatus("NE", true, true, false, 2),
                ),
            ),
        ) ?: error("expected mapped song")

        assertEquals(listOf("第一句", "Hello world"), mapped.lyrics!!.map { it.text })
        assertEquals(listOf("第", "一", "句"), mapped.lyrics!![0].words!!.map { it.text })
        assertEquals(listOf("Hello ", "world"), mapped.lyrics!![1].words!!.map { it.text })
        assertTrue(mapped.lyrics!!.all { line ->
            line.words!!.all { it.begin >= line.begin && it.end <= line.end && it.end > it.begin }
        })
        assertEquals("译句", mapped.lyrics!![0].translation)
        assertEquals("NE", mapped.metadata?.getString(LyricMetadataKeys.APPLE_MISSING_LYRICS_SOURCE))
    }
    @Test
    fun `LunaBeat map preserves source spaces timing and raw TTML metadata`() {
        val rawTtml = "<tt><p><span>I've</span> <span>said</span></p></tt>"
        val mapped = AppleMissingLyricsSongMapper.map(
            baseSong = Song(id = "123", name = "歌", duration = 5_000L),
            wordLines = listOf(
                LyricsLine(
                    start = 1_000L,
                    end = 2_877L,
                    words = listOf(
                        word(1_000L, 1_400L, "I've "),
                        word(1_400L, 1_800L, "said "),
                        word(1_800L, 2_100L, "it "),
                        word(2_100L, 2_877L, "all"),
                    ),
                )
            ),
            lrcLines = listOf(LrcLine(1_000L, "I've said it all")),
            sourceInfo = AppleMissingLyricsSourceInfo("LB", emptyList()),
            rawAppleTtml = rawTtml,
            sourceLyricId = "hub-id",
            sourceLyricSha256 = "A".repeat(64),
        ) ?: error("expected mapped song")

        val line = mapped.lyrics!!.single()
        assertEquals("I've said it all", line.text)
        assertEquals("I've said it all", line.words!!.joinToString("") { it.text.orEmpty() })
        assertEquals(2_877L, line.end)
        assertEquals(rawTtml, mapped.metadata?.getString(LyricMetadataKeys.TTML_SOURCE_RAW))
        assertEquals("hub-id", mapped.metadata?.getString(LyricMetadataKeys.TTML_SOURCE_LYRIC_ID))
        assertEquals("a".repeat(64), mapped.metadata?.getString(LyricMetadataKeys.TTML_SOURCE_SHA256))
    }

    @Test
    fun `non LunaBeat map removes stale raw TTML metadata`() {
        val mapped = AppleMissingLyricsSongMapper.map(
            baseSong = Song(
                id = "123",
                duration = 5_000L,
                metadata = lyricMetadataOf(
                    LyricMetadataKeys.TTML_SOURCE_RAW to "stale",
                    LyricMetadataKeys.TTML_SOURCE_LYRIC_ID to "stale-id",
                    LyricMetadataKeys.TTML_SOURCE_SHA256 to "f".repeat(64),
                ),
            ),
            wordLines = listOf(line(0L, listOf(word(0L, 1_000L, "普通歌词")))),
            lrcLines = null,
            sourceInfo = AppleMissingLyricsSourceInfo("NE", emptyList()),
        ) ?: error("expected mapped song")

        assertNull(mapped.metadata?.getString(LyricMetadataKeys.TTML_SOURCE_RAW))
        assertNull(mapped.metadata?.getString(LyricMetadataKeys.TTML_SOURCE_LYRIC_ID))
        assertNull(mapped.metadata?.getString(LyricMetadataKeys.TTML_SOURCE_SHA256))
    }

    @Test
    fun `non TTML word timed source preserves instrumental break gaps and clamps overrun`() {
        val mapped = AppleMissingLyricsSongMapper.map(
            baseSong = Song(id = "123", name = "歌", duration = 40_000L),
            wordLines = listOf(
                LyricsLine(
                    start = 1_000L,
                    end = 4_000L,
                    words = listOf(word(1_000L, 2_500L, "第一"), word(2_500L, 4_000L, "句")),
                ),
                LyricsLine(
                    start = 15_000L,
                    end = 21_000L,
                    words = listOf(word(15_000L, 17_500L, "第二"), word(17_500L, 20_500L, "句")),
                ),
                LyricsLine(
                    start = 20_000L,
                    end = 23_000L,
                    words = listOf(word(20_000L, 21_500L, "尾"), word(21_500L, 23_000L, "句")),
                ),
            ),
            lrcLines = null,
            sourceInfo = AppleMissingLyricsSourceInfo("QM", emptyList()),
        ) ?: error("expected mapped song")

        assertEquals(4_000L, mapped.lyrics!![0].end)
        assertEquals(3_000L, mapped.lyrics!![0].duration)
        assertEquals(20_000L, mapped.lyrics!![1].end)
        assertEquals(23_000L, mapped.lyrics!![2].end)
    }

    @Test
    fun `non TTML line timed LRC preserves break marker end before next line`() {
        val mapped = AppleMissingLyricsSongMapper.map(
            baseSong = Song(id = "123", name = "歌", duration = 40_000L),
            wordLines = listOf(
                LyricsLine(1_000L, 4_000L, listOf(word(1_000L, 4_000L, "第一句"))),
                LyricsLine(15_000L, 18_000L, listOf(word(15_000L, 18_000L, "第二句"))),
            ),
            lrcLines = null,
            sourceInfo = AppleMissingLyricsSourceInfo("NE", emptyList()),
        ) ?: error("expected mapped song")

        assertEquals(4_000L, mapped.lyrics!![0].end)
        assertEquals(listOf("第", "一", "句"), mapped.lyrics!![0].words!!.map { it.text })
        assertTrue("plain LRC long outro should cap singing end", mapped.lyrics!![1].end < 40_000L)
    }

    @Test
    fun `non TTML plain LRC with long gap caps singing end for interlude dots and word sweep`() {
        val mapped = AppleMissingLyricsSongMapper.map(
            baseSong = Song(id = "123", name = "歌", duration = 40_000L),
            wordLines = listOf(
                LyricsLine(1_000L, 25_000L, listOf(word(1_000L, 25_000L, "Hello world"))),
                LyricsLine(25_000L, 29_000L, listOf(word(25_000L, 29_000L, "Next verse"))),
            ),
            lrcLines = null,
            sourceInfo = AppleMissingLyricsSourceInfo("QM", emptyList()),
        ) ?: error("expected mapped song")

        val first = mapped.lyrics!![0]
        assertTrue("gap should be >=7s for countdown dots", 25_000L - first.end >= 7_000L)
        assertEquals(listOf("Hello ", "world"), first.words!!.map { it.text })
        assertEquals(first.end, first.words!!.last().end)
    }

    @Test
    fun `AMLL TTML injects native Apple songwriters block and updates sha256`() {
        val rawTtml = """
            <tt xmlns="http://www.w3.org/ns/ttml"
                xmlns:itunes="http://music.apple.com/lyric-ttml-internal"
                itunes:timing="Word">
              <head><metadata/></head>
              <body><div>
                <p begin="0.000" end="1.000"><span begin="0.000" end="0.500">作词：</span><span begin="0.500" end="1.000">方文山</span></p>
                <p begin="1.000" end="2.000"><span begin="1.000" end="1.500">作曲：</span><span begin="1.500" end="2.000">周杰伦</span></p>
              </div></body>
            </tt>
        """.trimIndent()
        val mapped = AppleMissingLyricsSongMapper.map(
            baseSong = Song(id = "123", name = "歌", duration = 5_000L),
            wordLines = listOf(
                LyricsLine(0L, 1_000L, listOf(word(0L, 500L, "作词："), word(500L, 1_000L, "方文山"))),
                LyricsLine(1_000L, 2_000L, listOf(word(1_000L, 1_500L, "作曲："), word(1_500L, 2_000L, "周杰伦"))),
            ),
            lrcLines = null,
            sourceInfo = AppleMissingLyricsSourceInfo("AMLL", emptyList()),
            rawAppleTtml = rawTtml,
            sourceLyricId = "am-lyrics/123",
            sourceLyricSha256 = "b".repeat(64),
        ) ?: error("expected mapped song")

        val enrichedTtml = requireNotNull(mapped.metadata?.getString(LyricMetadataKeys.TTML_SOURCE_RAW))
        assertTrue(enrichedTtml.contains("<songwriters><songwriter>方文山</songwriter><songwriter>周杰伦</songwriter></songwriters>"))
        assertEquals(
            com.juren233.hyperlyricsenhanced.online.source.ttml.TtmlCatalogIo.sha256(enrichedTtml.toByteArray()),
            mapped.metadata?.getString(LyricMetadataKeys.TTML_SOURCE_SHA256),
        )
        assertEquals(
            "方文山\n周杰伦",
            mapped.metadata?.getString(LyricMetadataKeys.APPLE_MISSING_LYRICS_SONGWRITERS),
        )
    }

    @Test
    fun `non TTML source extracts songwriters metadata for Apple Music footer`() {
        val mapped = AppleMissingLyricsSongMapper.map(
            baseSong = Song(id = "123", name = "歌", duration = 10_000L),
            wordLines = listOf(
                LyricsLine(0L, 1_000L, listOf(word(0L, 500L, "Written by: "), word(500L, 1_000L, "Taylor Swift"))),
                LyricsLine(2_000L, 5_000L, listOf(word(2_000L, 3_500L, "Hello "), word(3_500L, 5_000L, "world"))),
            ),
            lrcLines = null,
            sourceInfo = AppleMissingLyricsSourceInfo("QM", emptyList()),
        ) ?: error("expected mapped song")

        assertEquals(
            "Taylor Swift",
            mapped.metadata?.getString(LyricMetadataKeys.APPLE_MISSING_LYRICS_SONGWRITERS),
        )
    }

}
