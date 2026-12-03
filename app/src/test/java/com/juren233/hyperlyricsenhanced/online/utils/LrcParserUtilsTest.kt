package com.juren233.hyperlyricsenhanced.online.utils

import com.juren233.hyperlyricsenhanced.online.model.LyricsLine
import com.juren233.hyperlyricsenhanced.online.model.LyricsWord
import org.junit.Assert.assertEquals
import org.junit.Test

class LrcParserUtilsTest {
    @Test
    fun `parses netease colon centisecond timestamps`() {
        val parsed = LrcParserUtils.parseLrc(
            "[00:27:76]瞳映る　静かな世界　なにを見てたんだろう\n" +
                "[00:39:15]優しい思い出　ふさいだ鍵穴"
        )

        assertEquals(2, parsed.size)
        assertEquals(27_760L, parsed[0].start)
        assertEquals("瞳映る　静かな世界　なにを見てたんだろう", parsed[0].words.single().text)
        assertEquals(39_150L, parsed[1].start)
    }

    @Test
    fun `keeps parsing dot millisecond timestamps`() {
        val parsed = LrcParserUtils.parseLrc(
            "[00:27.760]瞳映る\n" +
                "[00:39.15]優しい"
        )

        assertEquals(2, parsed.size)
        assertEquals(27_760L, parsed[0].start)
        assertEquals(39_150L, parsed[1].start)
    }

    @Test
    fun `preserves empty break marker end and skips duplicate timestamps`() {
        val parsed = LrcParserUtils.parseLrc(
            "[00:10.00]First\n" +
                "[00:10.00]Duplicate\n" +
                "[00:14.00]\n" +
                "[00:25.00]Next"
        )

        assertEquals(3, parsed.size)
        assertEquals(14_000L, parsed[0].end)
        assertEquals(14_000L, parsed[1].end)
        assertEquals(25_000L, parsed[2].start)
    }

    @Test
    fun `matches translation to the nearest original timestamp instead of the next window entry`() {
        val original = listOf(
            line(47_780L, "Eating halal"),
            line(49_490L, "Told that I am sorry"),
            line(51_250L, "Bout my coins like Mario")
        )
        val translations = listOf(
            line(47_380L, "开着兰博基尼"),
            line(49_260L, "告诉那个人我很抱歉"),
            line(50_930L, "我的硬币像 Mario 一样")
        )

        val merged = LrcParserUtils.lyricsMerge(original, translations)

        assertEquals(
            listOf("开着兰博基尼", "告诉那个人我很抱歉", "我的硬币像 Mario 一样"),
            merged?.map { lyricLine -> lyricLine.words.joinToString("") { it.text } }
        )
    }

    private fun line(start: Long, text: String) = LyricsLine(
        start = start,
        end = start + 1_000L,
        words = listOf(LyricsWord(start, start + 1_000L, text))
    )
}
