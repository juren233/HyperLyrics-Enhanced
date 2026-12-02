package com.juren233.hyperlyricsenhanced.common.lyric

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class LyricInfoParserTest {
    @Test
    fun `lrc parser caps line end at blank instrumental break timestamp`() {
        val json = """
            {
              "format": "lrc",
              "lyric": "[00:10.00]First\n[00:14.00]\n[00:25.00]Second"
            }
        """.trimIndent()

        val song = LyricInfoParser.parse(json, "Song", "Artist")

        assertNotNull(song)
        assertEquals(2, song!!.lyrics!!.size)
        assertEquals(10_000L, song.lyrics!![0].begin)
        assertEquals(14_000L, song.lyrics!![0].end)
        assertEquals(4_000L, song.lyrics!![0].duration)
        assertEquals(25_000L, song.lyrics!![1].begin)
    }
}
