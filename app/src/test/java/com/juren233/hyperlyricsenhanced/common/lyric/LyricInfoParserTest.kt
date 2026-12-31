/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.common.lyric

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricInfoParserTest {

    @Test
    fun `new schema parses rawLyric word timings with independent translation and roma lanes`() {
        val json = """
            {
              "songName": "Song",
              "artist": "Artist",
              "album": "Album",
              "songId": "123",
              "songMid": "abcMid",
              "rawLyric": "[00:10.000]<00:10.020>Kon<00:10.500>nichi<00:11.000>wa\n[00:15.000]<00:15.000>Se<00:15.600>kai",
              "lyric": "[00:10.000]Konnichiwa\n[00:15.000]Sekai",
              "translation": "[00:10.000]你好\n[00:15.000]世界",
              "roma": "[00:10.000]ko n ni chi wa\n[00:15.000]se ka i"
            }
        """.trimIndent()

        val song = LyricInfoParser.parse(json, "Fallback", "FallbackArtist")
        assertNotNull(song)
        val lines = song!!.lyrics!!
        assertEquals(2, lines.size)

        assertEquals("Konnichiwa", lines[0].text)
        assertEquals(10_020L, lines[0].begin)
        assertEquals(15_000L, lines[0].end)
        assertEquals(3, lines[0].words!!.size)
        assertEquals(15_000L, lines[0].words!!.last().end)
        assertEquals("你好", lines[0].translation)
        assertEquals("ko n ni chi wa", lines[0].roma)
        assertNull("roma 绝不能写入 secondary 槽位", lines[0].secondary)

        assertEquals("Sekai", lines[1].text)
        assertEquals(15_000L, lines[1].begin)
        assertEquals(20_000L, lines[1].end)
        assertEquals("世界", lines[1].translation)
        assertEquals("se ka i", lines[1].roma)
        assertNull(lines[1].secondary)
    }

    @Test
    fun `lane alignment matches lineTagMs exactly and falls back within 50ms tolerance`() {
        val json = """
            {
              "rawLyric": "[00:10.000]<00:10.045>First\n[00:12.000]<00:12.030>Second\n[00:14.000]<00:14.000>Third",
              "translation": "[00:10.000]精确匹配\n[00:12.040]容差匹配\n[00:14.120]超容差忽略",
              "roma": "[00:09.960]f1\n[00:12.000]f2"
            }
        """.trimIndent()

        val lines = LyricInfoParser.parse(json, "Song", "Artist")!!.lyrics!!
        assertEquals(listOf("精确匹配", "容差匹配", null), lines.map { it.translation })
        assertEquals(listOf("f1", "f2", null), lines.map { it.roma })
        assertTrue(lines.all { it.secondary == null })
    }

    @Test
    fun `same timestamp duplicate lines consume lanes one-to-one in order`() {
        val json = """
            {
              "rawLyric": "[00:10.000]<00:10.000>LineA\n[00:10.000]<00:10.000>LineB",
              "translation": "[00:10.000]译文A\n[00:10.000]译文B",
              "roma": "[00:10.000]romaA\n[00:10.000]romaB"
            }
        """.trimIndent()

        val lines = LyricInfoParser.parse(json, "Song", "Artist")!!.lyrics!!
        assertEquals(listOf("LineA", "LineB"), lines.map { it.text })
        assertEquals(listOf("译文A", "译文B"), lines.map { it.translation })
        assertEquals(listOf("romaA", "romaB"), lines.map { it.roma })
    }

    @Test
    fun `rawLyric skips metadata lines and falls back to plain LRC for lines without word tags`() {
        val json = """
            {
              "rawLyric": "[ti:Song]\n[ar:Artist]\n[al:Album]\n[00:00.00]作词：张三\n[00:05.00]<00:05.00>Hel<00:06.00>lo"
            }
        """.trimIndent()

        val lines = LyricInfoParser.parse(json, "Song", "Artist")!!.lyrics!!
        assertEquals(2, lines.size)
        assertEquals("作词：张三", lines[0].text)
        assertNull(lines[0].words)
        assertEquals(0L, lines[0].begin)
        assertEquals(5_000L, lines[0].end)

        assertEquals("Hello", lines[1].text)
        assertEquals(2, lines[1].words!!.size)
        assertEquals(5_000L, lines[1].begin)
        assertEquals(10_000L, lines[1].end)
    }

    @Test
    fun `rawLyric without trailing end tag extends last word and honors blank gap markers`() {
        val json = """
            {
              "rawLyric": "[00:10.000]<00:10.000>Hel<00:11.000>lo\n[00:13.000]\n[00:25.000]<00:25.000>Long<00:31.000>End"
            }
        """.trimIndent()

        val lines = LyricInfoParser.parse(json, "Song", "Artist")!!.lyrics!!
        assertEquals(2, lines.size)
        assertEquals(13_000L, lines[0].end)
        assertEquals(13_000L, lines[0].words!!.last().end)
        assertEquals(2_000L, lines[0].words!!.last().duration)

        // 末行：max(lastWord.begin + 500, lineBegin + 5000) = max(31500, 30000) = 31500
        assertEquals(31_500L, lines[1].end)
        assertEquals(31_500L, lines[1].words!!.last().end)
    }

    @Test
    fun `new schema with only lyric and no rawLyric parses cleanly`() {
        val json = """
            {
              "lyric": "[00:10.00]Hello\n[00:15.00]World",
              "translation": "[00:10.00]你好\n[00:15.00]世界",
              "roma": "[00:10.00]ni hao\n[00:15.00]shi jie"
            }
        """.trimIndent()

        val lines = LyricInfoParser.parse(json, "Song", "Artist")!!.lyrics!!
        assertEquals(2, lines.size)
        assertEquals(listOf("Hello", "World"), lines.map { it.text })
        assertEquals(listOf("你好", "世界"), lines.map { it.translation })
        assertEquals(listOf("ni hao", "shi jie"), lines.map { it.roma })
        assertTrue(lines.all { it.secondary == null })
    }

    @Test
    fun `pending placeholder JSON with blank lyric returns null`() {
        val pending = """{"songName":"Song","artist":"Artist","lyric":"","rawLyric":"","translation":"","roma":""}"""
        assertNull(LyricInfoParser.parse(pending, "Song", "Artist"))
        assertNull(LyricInfoParser.parse("""{"lyric":""}""", "Song", "Artist"))
    }

    @Test
    fun `legacy format with embedded translation remains backward compatible`() {
        val json = """
            {
              "format": "elrc",
              "translation": "lrc",
              "lyric": "[00:10.00]<00:10.00>Hel<00:11.00>lo<00:13.25>\n[00:10.00]你好\n[00:20.00]<00:20.00>World<00:22.00>\n[00:20.00]世界"
            }
        """.trimIndent()

        val lines = LyricInfoParser.parse(json, "Song", "Artist")!!.lyrics!!
        assertEquals(2, lines.size)
        assertEquals(listOf("Hello", "World"), lines.map { it.text })
        assertEquals(listOf("你好", "世界"), lines.map { it.translation })
        assertEquals(13_250L, lines[0].end)
        assertEquals(13_250L, lines[0].words!!.last().end)
        assertEquals(22_000L, lines[1].end)
    }

    @Test
    fun `timestamps support zero, one, two, and three fractional digits`() {
        val json = """
            {
              "rawLyric": "[00:10]<00:10>A<00:10.5>B<00:10.75>C<00:11.123>D<00:12>"
            }
        """.trimIndent()

        val line = LyricInfoParser.parse(json, "Song", "Artist")!!.lyrics!!.single()
        assertEquals(10_000L, line.begin)
        assertEquals(12_000L, line.end)
        assertEquals(listOf(10_000L, 10_500L, 10_750L, 11_123L), line.words!!.map { it.begin })
        assertEquals(listOf(10_500L, 10_750L, 11_123L, 12_000L), line.words!!.map { it.end })
    }

    @Test
    fun `diagnose exposes new metadata and lane length fields`() {
        val json = """
            {
              "songName": "S",
              "artist": "A",
              "album": "Al",
              "songId": "1",
              "songMid": "mid-1",
              "format": "lrc",
              "lyric": "[00:01.00]Hi",
              "rawLyric": "[00:01.000]<00:01.000>Hi",
              "translation": "[00:01.000]嗨",
              "roma": "[00:01.000]hi"
            }
        """.trimIndent()

        val d = LyricInfoParser.diagnose(json)!!
        assertEquals("S", d.songName)
        assertEquals("A", d.artist)
        assertEquals("Al", d.album)
        assertEquals("1", d.songId)
        assertEquals("mid-1", d.songMid)
        assertEquals("lrc", d.format)
        assertEquals("[00:01.00]Hi".length, d.lyricLength)
        assertEquals("[00:01.000]<00:01.000>Hi".length, d.rawLyricLength)
        assertEquals("[00:01.000]嗨".length, d.translationLength)
        assertEquals("[00:01.000]hi".length, d.romaLength)
    }

    @Test
    fun `isLegacyFormatDeclaration matches lrc and elrc case-insensitively`() {
        assertTrue(LyricInfoParser.isLegacyFormatDeclaration("lrc"))
        assertTrue(LyricInfoParser.isLegacyFormatDeclaration("LRC"))
        assertTrue(LyricInfoParser.isLegacyFormatDeclaration("elrc"))
        assertTrue(LyricInfoParser.isLegacyFormatDeclaration("ELRC"))
        assertTrue(!LyricInfoParser.isLegacyFormatDeclaration("[00:01.00]hello"))
        assertTrue(!LyricInfoParser.isLegacyFormatDeclaration(""))
    }

    @Test
    fun `legacy schema with blank rawLyric and roma stays on legacy path`() {
        val json = """
            {
              "format": "elrc",
              "translation": "lrc",
              "rawLyric": "",
              "roma": "",
              "lyric": "[00:10.00]<00:10.00>Hel<00:11.00>lo<00:13.25>\n[00:10.00]你好\n[00:20.00]<00:20.00>World<00:22.00>\n[00:20.00]世界"
            }
        """.trimIndent()

        val lines = LyricInfoParser.parse(json, "Song", "Artist")!!.lyrics!!
        assertEquals(2, lines.size)
        assertEquals(listOf("Hello", "World"), lines.map { it.text })
        assertEquals(listOf("你好", "世界"), lines.map { it.translation })
        assertEquals(13_250L, lines[0].end)
        assertEquals(13_250L, lines[0].words!!.last().end)
    }

    @Test
    fun `gap marker equal to lastWord begin is ignored so word duration stays positive`() {
        val json = """
            {
              "rawLyric": "[00:10.000]<00:10.000>Hel<00:11.000>lo\n[00:11.000]\n[00:15.000]<00:15.000>Next"
            }
        """.trimIndent()

        val lines = LyricInfoParser.parse(json, "Song", "Artist")!!.lyrics!!
        assertEquals(2, lines.size)
        assertEquals(15_000L, lines[0].end)
        assertEquals(4_000L, lines[0].words!!.last().duration)
    }

    @Test
    fun `same timestamp parallel lines extend end to next strictly later line`() {
        val json = """
            {
              "rawLyric": "[00:10.000]<00:10.000>A<00:10.400>1\n[00:10.000]<00:10.000>B<00:10.400>2\n[00:15.000]<00:15.000>C"
            }
        """.trimIndent()

        val lines = LyricInfoParser.parse(json, "Song", "Artist")!!.lyrics!!
        assertEquals(3, lines.size)
        assertEquals(15_000L, lines[0].end)
        assertEquals(15_000L, lines[0].words!!.last().end)
        assertEquals(15_000L, lines[1].end)
        assertEquals(15_000L, lines[1].words!!.last().end)
        assertEquals(20_000L, lines[2].end)
    }

    @Test
    fun `legacy translation declaration without format stays on legacy schema`() {
        val json = """
            {
              "translation": "lrc",
              "lyric": "[00:10.00]Hello\n[00:10.00]你好\n[00:15.00]World\n[00:15.00]世界"
            }
        """.trimIndent()

        val lines = LyricInfoParser.parse(json, "Song", "Artist")!!.lyrics!!
        assertEquals(2, lines.size)
        assertEquals(listOf("Hello", "World"), lines.map { it.text })
        assertEquals(listOf("你好", "世界"), lines.map { it.translation })
    }

    @Test
    fun `new schema with word tags only in lyric preserves word timings`() {
        val json = """
            {
              "lyric": "[00:10.000]<00:10.000>Hel<00:10.500>lo<00:12.000>"
            }
        """.trimIndent()

        val line = LyricInfoParser.parse(json, "Song", "Artist")!!.lyrics!!.single()
        assertEquals("Hello", line.text)
        assertEquals(2, line.words!!.size)
        assertEquals(12_000L, line.end)
    }

    @Test
    fun `prefix text and inter-word spaces are preserved in word timings`() {
        val json = """
            {
              "rawLyric": "[00:10.000]Pre <00:10.300>Hello<00:10.800> <00:11.000>world<00:12.000>"
            }
        """.trimIndent()

        val line = LyricInfoParser.parse(json, "Song", "Artist")!!.lyrics!!.single()
        assertEquals("Pre Hello world", line.text)
        assertEquals(listOf("Pre ", "Hello ", "world"), line.words!!.map { it.text })
        assertEquals(listOf(10_000L, 10_300L, 11_000L), line.words!!.map { it.begin })
        assertEquals(listOf(10_300L, 11_000L, 12_000L), line.words!!.map { it.end })
    }

    @Test
    fun `reversed word timestamps fall back to plain line LRC without negative duration`() {
        val json = """
            {
              "rawLyric": "[00:10.000]<00:11.000>Bad<00:10.500>Order\n[00:15.000]Next"
            }
        """.trimIndent()

        val lines = LyricInfoParser.parse(json, "Song", "Artist")!!.lyrics!!
        assertEquals(2, lines.size)
        assertEquals("BadOrder", lines[0].text)
        assertNull(lines[0].words)
        assertEquals(10_000L, lines[0].begin)
        assertEquals(15_000L, lines[0].end)
        assertTrue(lines[0].duration >= 0L)
    }

    @Test
    fun `next line equal to lastWord begin does not compress last word to zero duration`() {
        val json = """
            {
              "rawLyric": "[00:10.000]<00:10.000>Hel<00:12.000>lo\n[00:12.000]<00:12.000>Overlap\n[00:16.000]<00:16.000>After"
            }
        """.trimIndent()

        val lines = LyricInfoParser.parse(json, "Song", "Artist")!!.lyrics!!
        assertEquals(16_000L, lines[0].end)
        assertEquals(4_000L, lines[0].words!!.last().duration)
    }

    @Test
    fun `blank translation placeholder keeps duplicate timestamp alignment`() {
        val json = """
            {
              "rawLyric": "[00:10.000]Line1\n[00:10.000]Line2",
              "translation": "[00:10.000]\n[00:10.000]译文2"
            }
        """.trimIndent()

        val lines = LyricInfoParser.parse(json, "Song", "Artist")!!.lyrics!!
        assertEquals(listOf(null, "译文2"), lines.map { it.translation })
    }

    @Test
    fun `tolerance matching uses ordered two-pointer so both close lines align`() {
        val json = """
            {
              "rawLyric": "[00:01.000]First\n[00:01.040]Second",
              "translation": "[00:00.960]第一\n[00:01.010]第二"
            }
        """.trimIndent()

        val lines = LyricInfoParser.parse(json, "Song", "Artist")!!.lyrics!!
        assertEquals(listOf("第一", "第二"), lines.map { it.translation })
    }

    @Test
    fun `parseResult distinguishes valid, pending placeholder, and malformed payloads`() {
        val valid = LyricInfoParser.parseResult(
            json = """{"lyric":"[00:01.00]1\n[00:02.00]2\n[00:03.00]3\n[00:04.00]4"}""",
            songName = "S",
            artist = "A",
            includePreview = false,
        )
        assertTrue(valid is LyricInfoParseResult.Valid)
        assertTrue((valid as LyricInfoParseResult.Valid).diagnosis.lyricPreview.isEmpty())

        val pending = LyricInfoParser.parseResult("""{"songName":"S","lyric":""}""", "S", "A")
        assertTrue(pending is LyricInfoParseResult.PendingPlaceholder)

        assertTrue(LyricInfoParser.parseResult("""{"foo":"bar"}""", "S", "A") is LyricInfoParseResult.MalformedOrUnsupported)
        assertTrue(LyricInfoParser.parseResult("""{broken""", "S", "A") is LyricInfoParseResult.MalformedOrUnsupported)
        assertTrue(LyricInfoParser.parseResult("""{"lyric":"not-lrc-text"}""", "S", "A") is LyricInfoParseResult.MalformedOrUnsupported)
    }
}
