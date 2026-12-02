/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.source

import com.juren233.hyperlyricsenhanced.lyric.model.LyricWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppleWordTimingNormalizerTest {

    @Test
    fun `synthesizes proportional Latin word timings without standalone blank tokens`() {
        val text = "I love extraordinary music"
        val words = AppleWordTimingNormalizer.synthesizeWordTimings(text, 1_000L, 5_000L)

        assertEquals(4, words.size)
        assertEquals(text, words.joinToString("") { it.text.orEmpty() })
        assertTrue(words.all { !it.text.isNullOrBlank() && it.end > it.begin })
        assertEquals(1_000L, words.first().begin)
        assertEquals(5_000L, words.last().end)
        assertTrue(
            "longer word should receive longer sweep duration",
            words[2].duration > words[0].duration * 4,
        )
    }

    @Test
    fun `synthesizes CJK and mixed text without standalone whitespace units`() {
        val text = "你好 世界 Apple"
        val words = AppleWordTimingNormalizer.synthesizeWordTimings(text, 0L, 3_000L)

        assertEquals(text, words.joinToString("") { it.text.orEmpty() })
        assertTrue(words.size >= 5)
        assertTrue(words.all { !it.text.isNullOrBlank() && it.end > it.begin })
    }

    @Test
    fun `folds blank tokens stretches instant glitches and clamps word bounds`() {
        val raw = listOf(
            LyricWord(begin = 800L, end = 801L, text = "Hello"),
            LyricWord(begin = 801L, end = 1_100L, text = " "),
            LyricWord(begin = 1_500L, end = 1_500L, text = "world"),
            LyricWord(begin = 2_000L, end = 3_500L, text = "!"),
        )
        val normalized = AppleWordTimingNormalizer.normalizeForAppleMusic(
            rawWords = raw,
            lineText = "Hello world!",
            lineBegin = 1_000L,
            lineEnd = 3_000L,
        )

        assertEquals(3, normalized.size)
        assertEquals("Hello ", normalized[0].text)
        assertEquals(1_000L, normalized[0].begin)
        assertEquals(1_100L, normalized[0].end)
        assertEquals("world", normalized[1].text)
        assertTrue(normalized[1].end > normalized[1].begin)
        assertEquals(3_000L, normalized[2].end)
        assertTrue(normalized.all { it.begin >= 1_000L && it.end <= 3_000L && it.end > it.begin })
    }

    @Test
    fun `caps plain LRC line end only when a long instrumental break follows`() {
        val normalEnd = AppleWordTimingNormalizer.capPlainLineEndIfLongBreak(
            text = "Hello world",
            begin = 1_000L,
            candidateEnd = 7_000L,
        )
        assertEquals(7_000L, normalEnd)

        val cappedEnd = AppleWordTimingNormalizer.capPlainLineEndIfLongBreak(
            text = "Hello world",
            begin = 1_000L,
            candidateEnd = 25_000L,
        )
        assertTrue("capped end should finish singing naturally", cappedEnd in 4_500L..9_000L)
        assertTrue("remaining break should trigger >=7s interlude dots", 25_000L - cappedEnd >= 7_000L)
    }
}
