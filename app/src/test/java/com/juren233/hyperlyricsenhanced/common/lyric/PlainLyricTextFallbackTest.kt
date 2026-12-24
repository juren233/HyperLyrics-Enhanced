/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.common.lyric

import com.juren233.hyperlyricsenhanced.lyric.LrcLine
import com.juren233.hyperlyricsenhanced.online.toLrcLines
import com.juren233.hyperlyricsenhanced.online.OnlineLyricTargeter
import com.juren233.hyperlyricsenhanced.online.hasTimedOnlineLyrics
import com.juren233.hyperlyricsenhanced.online.utils.LrcParserUtils
import com.juren233.hyperlyricsenhanced.service.source.MetadataLrcLyricSource
import com.juren233.hyperlyricsenhanced.service.source.SyncData
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlainLyricTextFallbackTest {

    private val plainText = """
        [ti:Song]
        [ar:Artist]
        [al:Album]
        [by:Uploader]
        [offset:0]
        [re:Editor]
        [ve:1.0]

        <html><body>502 Bad Gateway</body></html>
        {"code":500,"message":"server error"}
        暂无歌词
        第一句正文
        第二句正文
        第三句正文
    """.trimIndent()

    @Test
    fun `lrc parser falls back to filtered untimed plain text when no timestamps exist`() {
        val parsed = LrcParser.parse(plainText)
        assertEquals(listOf("第一句正文", "第二句正文", "第三句正文"), parsed.map { it.content })
        assertTrue(parsed.all { it.startTimeMs == 0L })
        assertTrue(parsed.all { it.endTimeMs == null })

        // 有时间轴输入保持原有解析结果，不进入纯文本回退。
        val timed = LrcParser.parse("[00:10.00]First\n[00:20.00]Second")
        assertEquals(listOf(10_000L, 20_000L), timed.map { it.startTimeMs })
        assertEquals(listOf("First", "Second"), timed.map { it.content })
    }

    @Test
    fun `metadata lrc source returns untimed multi line body instead of dropping it`() = runBlocking {
        val source = MetadataLrcLyricSource()
        val lines = source.getLyrics(syncData(lyricRaw = plainText))
        assertEquals(listOf("第一句正文", "第二句正文", "第三句正文"), lines?.map { it.content })
        assertTrue(lines.orEmpty().all { it.startTimeMs == 0L })
    }

    @Test
    fun `online lrc utils plain fallback preserves multiple lines and timed parser stays unchanged`() {
        val plain = LrcParserUtils.parseLrc(plainText)
        assertEquals(listOf("第一句正文", "第二句正文", "第三句正文"), plain.map { line ->
            line.words.joinToString("") { it.text }
        })
        assertTrue(plain.all { it.start == 0L && it.end == 0L })

        val timed = LrcParserUtils.parseLrc("[00:10.00]First\n[00:20.00]Second")
        assertEquals(listOf(10_000L, 20_000L), timed.map { it.start })
        assertEquals(listOf("First", "Second"), timed.map { it.words.single().text })

        val result = com.juren233.hyperlyricsenhanced.online.model.LyricsResult(
            tags = emptyMap(),
            original = plain,
            translated = null,
            romanization = null,
        )
        val lrcLines = OnlineLyricTargeter.toLrcLines(result)
        assertEquals(3, lrcLines.size)
        assertTrue(lrcLines.all { it.startTimeMs == 0L })
        assertEquals(
            false,
            OnlineLyricTargeter.hasTimedOnlineLyrics(lrcLines),
        )
    }

    private fun syncData(lyricRaw: String?): SyncData = SyncData(
        identityTitle = "Song",
        identityArtist = "Artist",
        identityAlbum = "Album",
        dynamicTitle = "Song",
        duration = 180_000L,
        position = 0L,
        isPlaying = true,
        currentPackageName = "com.example.music",
        isNewSong = true,
        albumBitmap = null,
        notificationAlbumBitmap = null,
        notificationAlbumBitmapCircular = null,
        identifier = "id",
        lyricRaw = lyricRaw,
    )
    @Test
    fun `whole block html and multi line formatted json are rejected`() {
        val html = """
            <!DOCTYPE html>
            <html>
              <body>
                <div>502 Bad Gateway</div>
              </body>
            </html>
        """.trimIndent()
        assertTrue(PlainLyricTextFallback.parseBodyLines(html).isEmpty())

        val json = """
            {
              "code": 500,
              "message": "server error",
              "detail": {
                "reason": "upstream timeout"
              }
            }
        """.trimIndent()
        assertTrue(PlainLyricTextFallback.parseBodyLines(json).isEmpty())

        val arrayJson = """
            [
              {"code": 404},
              {"message": "not found"}
            ]
        """.trimIndent()
        assertTrue(PlainLyricTextFallback.parseBodyLines(arrayJson).isEmpty())
    }

    @Test
    fun `pure music batch filtering respects five line rule and can be disabled for protocol lines`() {
        val pureWithCredits = listOf(
            "纯音乐，请欣赏",
            "作词：无",
            "作曲：无",
            "编曲：无",
            "制作人：无",
        )
        assertTrue(PlainLyricTextFallback.parseBodyLines(pureWithCredits.joinToString("\n")).isEmpty())
        assertEquals(
            5,
            PlainLyricTextFallback.parseBodyLines(
                pureWithCredits.joinToString("\n"),
                filterPureMusic = false,
            ).size,
        )

        val longLyrics = (1..6).map { idx ->
            if (idx == 3) "我在纯音乐里听见 instrumental 的风" else "第${idx}句正常歌词"
        }
        assertEquals(6, PlainLyricTextFallback.parseBodyLines(longLyrics.joinToString("\n")).size)
    }

}
