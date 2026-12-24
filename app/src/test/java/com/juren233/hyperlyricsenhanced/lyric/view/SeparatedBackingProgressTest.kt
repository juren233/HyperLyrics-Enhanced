package com.juren233.hyperlyricsenhanced.lyric.view

import com.juren233.hyperlyricsenhanced.common.lyric.RichLyricLineSplitter
import com.juren233.hyperlyricsenhanced.lyric.model.LyricWord
import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.view.line.LineState
import com.juren233.hyperlyricsenhanced.lyric.view.line.WordSyncRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [37])
class SeparatedBackingProgressTest {
    private fun right(backing: Boolean) = RichLyricLineSplitter.split(
        RichLyricLine(
            begin = 1000, end = if (backing) 7000 else 5000,
            text = "甲乙丙丁",
            words = listOf(
                LyricWord(begin = 1000, end = 2000, text = "甲乙"),
                LyricWord(begin = 2000, end = 3000, text = "丙"),
                LyricWord(begin = 4000, end = 5000, text = "丁"),
            ),
            secondary = if (backing) "伴唱" else null,
            secondaryWords = if (backing) listOf(LyricWord(begin = 3000, end = 7000, text = "伴唱")) else null,
        ), 100f, { it.length * 10f }, { it.length * 7f },
    ).right

    private fun view() = RichLyricLineView(RuntimeEnvironment.getApplication()).apply {
        setSecondaryTextUnitProgress(true)
        line = right(true)
        assertEquals("丙丁", main.boundText)
        assertEquals("唱", secondary.boundText)
    }

    @Test
    fun `seeking into backing tail keeps completed right main highlighted`() {
        val view = view()
        view.seekTo(6000)
        assertTrue(view.main.isFinished)
        assertTrue(view.secondary.isStarted)
        assertFalse(view.secondary.isFinished)
        view.seekTo(4500)
        assertTrue(view.main.isStarted)
        assertFalse(view.main.isFinished)
        assertFalse(view.secondary.isStarted)
        view.seekTo(1500)
        assertFalse(view.main.isStarted)
    }

    @Test
    fun `playback resuming between words and during backing tail restores the right main`() {
        val main = view().main
        val renderer = WordSyncRenderer(main)
        val state = LineState()
        val model = main.model
        renderer.update(model, state, 3500, 300, 60)
        renderer.step(16_000_000, model, state, 300)
        assertTrue(renderer.isStarted)
        assertFalse(renderer.isFinished)
        renderer.update(model, state, 6000, 300, 60)
        renderer.step(16_000_000, model, state, 300)
        assertTrue(renderer.isFinished)
    }

    @Test
    fun `right main keeps sung words in the gap while backing plays`() {
        val view = view()
        view.seekTo(3500)
        assertTrue(view.main.isStarted)
        assertFalse(view.main.isFinished)
        assertFalse(view.secondary.isStarted)
    }

    @Test
    fun `late backing update does not restart right main or carry it into a new line`() {
        val view = view()
        view.line = right(false)
        view.seekTo(4500)
        assertTrue(view.main.isStarted)
        view.line = right(true)
        assertTrue(view.main.isStarted)
        assertFalse(view.main.isFinished)
        view.line = RichLyricLine(begin = 8000, end = 9000, text = "丙丁",
            words = listOf(LyricWord(begin = 8000, end = 9000, text = "丙丁")))
        assertFalse(view.main.isStarted)
    }

    @Test
    fun `lyric line view preserves scroll flags on backing update and resets on new line`() {
        val view = com.juren233.hyperlyricsenhanced.lyric.view.line.LyricLineView(RuntimeEnvironment.getApplication())
        val base = com.juren233.hyperlyricsenhanced.lyric.model.LyricLine(
            begin = 1000, end = 5000, duration = 4000, text = "甲乙丙丁",
            words = listOf(
                LyricWord(begin = 1000, end = 2000, duration = 1000, text = "甲乙"),
                LyricWord(begin = 2000, end = 5000, duration = 3000, text = "丙丁"),
            ),
        )
        view.setLyric(base)
        val unlockedField = view.javaClass.getDeclaredField("scrollUnlocked").apply { isAccessible = true }
        val startedField = view.javaClass.getDeclaredField("scrollStarted").apply { isAccessible = true }
        unlockedField.setBoolean(view, true)
        startedField.setBoolean(view, true)

        view.setLyric(base.copy(end = 7000, duration = 6000))
        assertTrue(unlockedField.getBoolean(view))
        assertTrue(startedField.getBoolean(view))

        view.setLyric(base.copy(begin = 8000, end = 9000, duration = 1000, words = listOf(LyricWord(begin = 8000, end = 9000, duration = 1000, text = "甲乙丙丁"))))
        assertFalse(unlockedField.getBoolean(view))
        assertFalse(startedField.getBoolean(view))
    }

    @Test
    fun `space gate lyric line view preserves scroll flags on backing update and resets on new line`() {
        val view = com.juren233.hyperlyricsenhanced.lyric.view.line.SpaceGateLyricLineView(RuntimeEnvironment.getApplication())
        val base = com.juren233.hyperlyricsenhanced.lyric.model.LyricLine(
            begin = 1000, end = 5000, duration = 4000, text = "甲乙丙丁",
            words = listOf(
                LyricWord(begin = 1000, end = 2000, duration = 1000, text = "甲乙"),
                LyricWord(begin = 2000, end = 5000, duration = 3000, text = "丙丁"),
            ),
        )
        view.setLyric(base)
        val unlockedField = view.javaClass.getDeclaredField("scrollUnlocked").apply { isAccessible = true }
        val startedField = view.javaClass.getDeclaredField("scrollStarted").apply { isAccessible = true }
        unlockedField.setBoolean(view, true)
        startedField.setBoolean(view, true)

        view.setLyric(base.copy(end = 7000, duration = 6000))
        assertTrue(unlockedField.getBoolean(view))
        assertTrue(startedField.getBoolean(view))

        view.setLyric(base.copy(begin = 8000, end = 9000, duration = 1000, words = listOf(LyricWord(begin = 8000, end = 9000, duration = 1000, text = "甲乙丙丁"))))
        assertFalse(unlockedField.getBoolean(view))
        assertFalse(startedField.getBoolean(view))
    }
}
