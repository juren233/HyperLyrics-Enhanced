/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.common.lyric

import com.juren233.hyperlyricsenhanced.lyric.model.LyricWord
import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RichLyricLineSplitterTest {
    private fun split(line: RichLyricLine, capacity: Float = 150f) =
        RichLyricLineSplitter.split(line, capacity, { it.length * 10f }, { it.length * 7f })

    @Test
    fun `pixel balance outweighs character count`() {
        val line = RichLyricLine(text = "W middle iii")
        val parts = RichLyricLineSplitter.split(
            line, 100f,
            measureMain = { text -> text.length + 6f * text.count { it == 'W' } },
            measureSecondary = { error("no secondary text") },
        )
        assertEquals("W ", parts.left.text)
        assertEquals("middle iii", parts.right.text)
    }

    @Test
    fun `a first word wider than the slot scrolls intact and leaves the rest visible`() {
        val parts = split(RichLyricLine(text = "Yesterday I"), 30f)
        assertEquals("Yesterday", parts.left.text)
        assertEquals(" I", parts.right.text)
    }

    @Test
    fun `long first word can cross the midpoint without swallowing the rest`() {
        val parts = split(RichLyricLine(text = "Yesterday I"))
        assertEquals("Yesterday", parts.left.text)
        assertEquals(" I", parts.right.text)
        assertNull(split(RichLyricLine(text = "Yesterday")).right.text)
    }

    @Test
    fun `word boundary respects capacity and keeps original timing`() {
        val line = RichLyricLine(text = "I remember you", end = 4000, words = listOf(
            LyricWord(begin = 0, end = 600, text = "I "),
            LyricWord(begin = 600, end = 2700, text = "remember"),
            LyricWord(begin = 2700, end = 4000, text = " you"),
        ))
        val parts = split(line)
        assertEquals("I remember", parts.left.text)
        assertEquals(" you", parts.right.text)
        assertEquals(2700L, parts.left.end)
        assertEquals(parts.left.end, parts.right.begin)
        assertEquals("I ", split(line, 90f).left.text)
    }

    @Test
    fun `each supplement uses its own measured midpoint and the physical slot limit`() {
        val extra = "一二三四五六七八九十"
        val line = RichLyricLine(text = "你好", translation = extra, secondary = extra, roma = "hello world")
        val parts = split(line)
        assertEquals("你", parts.left.text)
        assertEquals("好", parts.right.text)
        assertEquals("一二三四五", parts.left.translation)
        assertEquals("六七八九十", parts.right.secondary)
        assertEquals("hello ", parts.left.roma)
        assertEquals("world", parts.right.roma)
        assertEquals("一二三", split(line, 21f).left.translation)
    }

    @Test
    fun `separated mode splits at half text width when both halves fit`() {
        assertEquals(
            120f,
            RichLyricLineSplitter.separatedSplitWidthPx(
                textWidthPx = 240f,
                leftMaxWidthPx = 180f,
            ),
            0f,
        )
    }

    @Test
    fun `separated mode caps the left half at the available slot width`() {
        assertEquals(
            90f,
            RichLyricLineSplitter.separatedSplitWidthPx(
                textWidthPx = 240f,
                leftMaxWidthPx = 90f,
            ),
            0f,
        )
    }

    @Test
    fun `attached punctuation stays with the word on its left`() {
        // 词簇为 world,（6..11）：安全边界是词簇前 6 与逗号后 12
        assertEquals(
            6 to 12,
            RichLyricLineSplitter.nearestSafeSplitIndexes("Hello world, how are you", 11),
        )
    }

    @Test
    fun `contractions are never split at the apostrophe`() {
        assertEquals(0 to 3, RichLyricLineSplitter.nearestSafeSplitIndexes("I'm here", 1))
        assertEquals(0 to 3, RichLyricLineSplitter.nearestSafeSplitIndexes("I'm here", 2))
    }

    @Test
    fun `hyphenated words are never split at the hyphen`() {
        assertEquals(0 to 10, RichLyricLineSplitter.nearestSafeSplitIndexes("well-known song", 5))
    }

    @Test
    fun `mid word split snaps to the nearest word boundary`() {
        assertEquals(6 to 11, RichLyricLineSplitter.nearestSafeSplitIndexes("Hello world", 8))
    }

    @Test
    fun `space boundaries and non Latin text need no adjustment`() {
        assertNull(RichLyricLineSplitter.nearestSafeSplitIndexes("Hello world", 6))
        assertNull(RichLyricLineSplitter.nearestSafeSplitIndexes("你好世界", 2))
        assertNull(RichLyricLineSplitter.nearestSafeSplitIndexes("你好world", 2))
    }
}
