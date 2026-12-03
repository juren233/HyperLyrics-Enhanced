/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.common.lyric

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CustomLyricsEndTimingTest {

    @Test
    fun `LrcParser records explicit endTimeMs from blank gap marker lines`() {
        val parsed = LrcParser.parse(
            """
            [00:10.00]Before break
            [00:10.00]Duplicate line
            [00:13.50]
            [00:25.00]After break
            [00:29.00]Continuous next
            """.trimIndent()
        )

        assertEquals(4, parsed.size)
        assertEquals(10_000L, parsed[0].startTimeMs)
        assertEquals(13_500L, parsed[0].endTimeMs)
        assertEquals(10_000L, parsed[1].startTimeMs)
        assertEquals(13_500L, parsed[1].endTimeMs)
        assertEquals(25_000L, parsed[2].startTimeMs)
        assertNull(parsed[2].endTimeMs)
        assertEquals(29_000L, parsed[3].startTimeMs)
        assertNull(parsed[3].endTimeMs)
    }

    @Test
    fun `LyricInfoParser preserves blank gap marker in LRC and trailing end tag in ELRC`() {
        val lrcJson = """
            {
              "format": "lrc",
              "lyric": "[00:10.00]Before break\n[00:13.00]\n[00:25.00]After break"
            }
        """.trimIndent()
        val lrcSong = LyricInfoParser.parse(lrcJson, "Song", "Artist")!!
        assertEquals(2, lrcSong.lyrics?.size)
        assertEquals(13_000L, lrcSong.lyrics!![0].end)
        assertEquals(3_000L, lrcSong.lyrics!![0].duration)

        val elrcJson = """
            {
              "format": "elrc",
              "lyric": "[00:10.00]<00:10.00>Hel<00:11.00>lo<00:13.25>\n[00:25.00]<00:25.00>World<00:27.00>"
            }
        """.trimIndent()
        val elrcSong = LyricInfoParser.parse(elrcJson, "Song", "Artist")!!
        assertEquals(2, elrcSong.lyrics?.size)
        assertEquals(13_250L, elrcSong.lyrics!![0].end)
        assertEquals(13_250L, elrcSong.lyrics!![0].words!!.last().end)
        assertEquals(27_000L, elrcSong.lyrics!![1].end)
    }
}
