/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root

import com.juren233.hyperlyricsenhanced.common.lyric.LyricMetadataKeys
import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.model.Song
import com.juren233.hyperlyricsenhanced.lyric.model.lyricMetadataOf
import com.juren233.hyperlyricsenhanced.lyric.view.InterludeTracker
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LyriconDataBridgeTest {

    @After
    fun tearDown() {
        LyriconDataBridge.configureEarlyNextLinePreview(0, 100)
        LyriconDataBridge.clearState()
    }

    @Test
    fun `preview presets switch relative to current line end and retain next timing`() {
        listOf(1 to 0L, 2 to 100L, 3 to 200L, 4 to 300L, 5 to 400L, 6 to 650L)
            .forEach { (mode, leadMs) ->
                LyriconDataBridge.configureEarlyNextLinePreview(mode, 650)
                preparePreviewSong()
                LyriconDataBridge.updatePosition(2000 - leadMs - 1)
                assertEquals("Current", LyriconDataBridge.currentLyric)
                assertTrue(LyriconDataBridge.updatePosition(2000 - leadMs))
                assertEquals("Next", LyriconDataBridge.currentLyric)
                assertEquals(4000L, LyriconDataBridge.currentLyricLine?.begin)
                assertEquals("Next translation", LyriconDataBridge.currentLyricLine?.translation)
                assertEquals("Last", LyriconDataBridge.currentNextLyricLine?.text)
                assertFalse(LyriconDataBridge.updatePosition(3000))
                assertFalse(LyriconDataBridge.updatePosition(4000))
            }
    }

    @Test
    fun `preview disabled preserves the current line across the gap`() {
        preparePreviewSong()
        LyriconDataBridge.updatePosition(3000)
        assertEquals("Current", LyriconDataBridge.currentLyric)
        LyriconDataBridge.configureEarlyNextLinePreview(2, 100)
        assertTrue(LyriconDataBridge.updateEstimatedPosition(3000))
        assertEquals("Next", LyriconDataBridge.currentLyric)
        LyriconDataBridge.configureEarlyNextLinePreview(0, 100)
        assertTrue(LyriconDataBridge.updateEstimatedPosition(3000))
        assertEquals("Current", LyriconDataBridge.currentLyric)
    }

    @Test
    fun `preview handles backward seek repeated callback and last line`() {
        LyriconDataBridge.configureEarlyNextLinePreview(2, 100)
        preparePreviewSong()
        LyriconDataBridge.updatePosition(1900)
        LyriconDataBridge.updateLyricLine(RichLyricLine(begin = 1000, end = 2000, text = "Current"))
        assertEquals("Next", LyriconDataBridge.currentLyric)
        assertTrue(LyriconDataBridge.updatePosition(1500))
        assertEquals("Current", LyriconDataBridge.currentLyric)
        LyriconDataBridge.updatePosition(9000)
        assertEquals("Last", LyriconDataBridge.currentLyric)
        assertEquals(null, LyriconDataBridge.currentNextLyricLine)
    }

    @Test
    fun `interlude dots take over the long gap and hand over early when preview is enabled`() {
        LyriconDataBridge.configureEarlyNextLinePreview(2, 100)
        LyriconDataBridge.updateSong(Song(lyrics = listOf(
            RichLyricLine(begin = 0, end = 1000, text = "Current"),
            RichLyricLine(begin = 10000, end = 11000, text = "Next"),
        )))
        LyriconDataBridge.updatePosition(899)
        assertEquals("Current", LyriconDataBridge.currentLyric)

        assertTrue(LyriconDataBridge.updatePosition(900))
        assertEquals(InterludeTracker.Type.INTERLUDE, LyriconDataBridge.currentInterludeType)
        assertEquals("•••", LyriconDataBridge.currentLyric)
        assertEquals(900L, LyriconDataBridge.currentLyricLine?.begin)
        assertTrue(
            LyriconDataBridge.currentLyricLine?.metadata
                ?.getBoolean(LyricMetadataKeys.INSTRUMENTAL) == true
        )
        assertEquals("Next", LyriconDataBridge.currentNextLyricLine?.text)

        assertFalse(LyriconDataBridge.updatePosition(5000))

        assertTrue(LyriconDataBridge.updatePosition(9900))
        assertEquals(null, LyriconDataBridge.currentInterludeType)
        assertEquals("Next", LyriconDataBridge.currentLyric)
        assertFalse(LyriconDataBridge.updatePosition(10000))
    }

    @Test
    fun `early preview does not shift intro dots without a current line`() {
        LyriconDataBridge.configureEarlyNextLinePreview(2, 100)
        LyriconDataBridge.updateSong(
            Song(lyrics = listOf(RichLyricLine(begin = 8000, end = 10_000, text = "First line")))
        )

        LyriconDataBridge.updatePosition(7900)
        assertEquals(InterludeTracker.Type.INTRO, LyriconDataBridge.currentInterludeType)
        assertEquals("•••", LyriconDataBridge.currentLyric)

        assertTrue(LyriconDataBridge.updatePosition(8000))
        assertEquals(null, LyriconDataBridge.currentInterludeType)
        assertEquals("First line", LyriconDataBridge.currentLyric)
    }

    @Test
    fun `large custom preview cannot cascade past the immediate successor or preview a title`() {
        LyriconDataBridge.configureEarlyNextLinePreview(6, Int.MAX_VALUE)
        preparePreviewSong()
        LyriconDataBridge.updatePosition(500)
        assertEquals("Song", LyriconDataBridge.currentLyric)
        LyriconDataBridge.updatePosition(1000)
        assertEquals("Next", LyriconDataBridge.currentLyric)
        LyriconDataBridge.updatePosition(1001)
        assertEquals("Next", LyriconDataBridge.currentLyric)
    }

    @Test
    fun `preview state is replaced on song switch and ignored for plain text`() {
        LyriconDataBridge.configureEarlyNextLinePreview(2, 100)
        preparePreviewSong()
        LyriconDataBridge.updatePosition(1900)
        LyriconDataBridge.updateSong(Song(lyrics = listOf(
            RichLyricLine(begin = 0, end = 1000, text = "Other song"),
        )))
        LyriconDataBridge.updatePosition(900)
        assertEquals("Other song", LyriconDataBridge.currentLyric)
        LyriconDataBridge.updateLyric("Plain text")
        assertFalse(LyriconDataBridge.updatePosition(950))
        assertEquals("Plain text", LyriconDataBridge.currentLyric)
    }

    private fun preparePreviewSong() {
        LyriconDataBridge.updateSong(Song(name = "Song", lyrics = listOf(
            RichLyricLine(begin = 1000, end = 2000, text = "Current"),
            RichLyricLine(begin = 4000, end = 5000, text = "Next", translation = "Next translation"),
            RichLyricLine(begin = 6000, end = 7000, text = "Last"),
        )))
    }

    @Test
    fun `refreshes when consecutive lyric lines have the same text`() {
        LyriconDataBridge.updateSong(
            Song(
                lyrics = listOf(
                    RichLyricLine(begin = 0, end = 999, text = "Repeat"),
                    RichLyricLine(begin = 1000, end = 1999, text = "Repeat")
                )
            )
        )

        assertTrue(LyriconDataBridge.updatePosition(500))
        assertEquals(0L, LyriconDataBridge.currentLyricLine?.begin)
        assertFalse(LyriconDataBridge.updatePosition(600))

        assertTrue(LyriconDataBridge.updatePosition(1500))
        assertEquals("Repeat", LyriconDataBridge.currentLyric)
        assertEquals(1000L, LyriconDataBridge.currentLyricLine?.begin)
    }

    @Test
    fun `exposes Apple style dots during an intro`() {
        LyriconDataBridge.updateSong(
            Song(
                name = "Intro song",
                lyrics = listOf(RichLyricLine(begin = 8000, end = 10_000, text = "First line"))
            )
        )

        assertTrue(LyriconDataBridge.updatePosition(1000))
        assertEquals(InterludeTracker.Type.INTRO, LyriconDataBridge.currentInterludeType)
        assertEquals("•••", LyriconDataBridge.currentLyric)
        assertTrue(
            LyriconDataBridge.currentLyricLine?.metadata
                ?.getBoolean(LyricMetadataKeys.INSTRUMENTAL) == true
        )
        assertEquals("First line", LyriconDataBridge.currentNextLyricLine?.text)

        assertTrue(LyriconDataBridge.updatePosition(8500))
        assertEquals(null, LyriconDataBridge.currentInterludeType)
        assertEquals("First line", LyriconDataBridge.currentLyric)
    }

    @Test
    fun `does not expose dots during a short intro`() {
        LyriconDataBridge.updateSong(
            Song(
                lyrics = listOf(RichLyricLine(begin = 5000, end = 7000, text = "First line"))
            )
        )

        assertTrue(LyriconDataBridge.updatePosition(1000))
        assertEquals(null, LyriconDataBridge.currentInterludeType)
        assertEquals("", LyriconDataBridge.currentLyric)
    }

    @Test
    fun `keeps the previous lyric across an ordinary multi-second gap`() {
        LyriconDataBridge.updateSong(
            Song(
                lyrics = listOf(
                    RichLyricLine(begin = 0, end = 1000, text = "Before"),
                    RichLyricLine(begin = 5000, end = 6000, text = "After")
                )
            )
        )

        assertTrue(LyriconDataBridge.updatePosition(2500))
        assertEquals(null, LyriconDataBridge.currentInterludeType)
        assertEquals("Before", LyriconDataBridge.currentLyric)
    }

    @Test
    fun `exposes Apple style dots during a seven second interlude`() {
        LyriconDataBridge.updateSong(
            Song(
                lyrics = listOf(
                    RichLyricLine(begin = 0, end = 1000, text = "Before"),
                    RichLyricLine(begin = 8000, end = 9000, text = "After")
                )
            )
        )

        assertTrue(LyriconDataBridge.updatePosition(500))
        assertTrue(LyriconDataBridge.updatePosition(2500))
        assertEquals(InterludeTracker.Type.INTERLUDE, LyriconDataBridge.currentInterludeType)
        assertEquals("•••", LyriconDataBridge.currentLyric)
        assertEquals("After", LyriconDataBridge.currentNextLyricLine?.text)
    }

    @Test
    fun `keeps simultaneous lyrics in one timeline node until both finish`() {
        useAppleMusic()
        val main = RichLyricLine(
            begin = 1_000,
            end = 2_000,
            text = "Main",
            isAlignedRight = false,
        )
        val overlapping = RichLyricLine(
            begin = 1_000,
            end = 2_200,
            text = "Overlapping",
            isAlignedRight = true,
        )
        LyriconDataBridge.updateSong(
            Song(
                lyrics = listOf(
                    RichLyricLine(begin = 0, end = 999, text = "Previous"),
                    main,
                    overlapping,
                    RichLyricLine(begin = 2_201, end = 3_000, text = "Next"),
                )
            )
        )

        assertTrue(LyriconDataBridge.updatePosition(500))
        assertEquals("Main", LyriconDataBridge.currentNextLyricLine?.text)
        assertEquals("Overlapping", LyriconDataBridge.currentNextLyricLine?.secondary)

        assertTrue(LyriconDataBridge.updatePosition(1_500))
        assertEquals("Main", LyriconDataBridge.currentLyricLine?.text)
        assertEquals("Overlapping", LyriconDataBridge.currentLyricLine?.secondary)
        assertTrue(
            LyriconDataBridge.currentLyricLine?.metadata?.getBoolean(
                LyricMetadataKeys.OVERLAPPING_LYRICS_GROUP
            ) == true
        )
        assertEquals("Next", LyriconDataBridge.currentNextLyricLine?.text)

        assertFalse(LyriconDataBridge.updatePosition(2_100))
        assertEquals("Main", LyriconDataBridge.currentLyricLine?.text)
        assertEquals("Overlapping", LyriconDataBridge.currentLyricLine?.secondary)

        assertTrue(LyriconDataBridge.updatePosition(2_201))
        assertEquals("Next", LyriconDataBridge.currentLyricLine?.text)
        assertEquals(null, LyriconDataBridge.currentLyricLine?.secondary)
    }

    @Test
    fun `keeps the merged current vocal group when next line display is disabled`() {
        useAppleMusic()
        val main = RichLyricLine(begin = 1_000, end = 2_000, text = "Main")
        val overlapping = RichLyricLine(begin = 1_000, end = 2_200, text = "Overlapping")
        LyriconDataBridge.updateSong(
            Song(lyrics = listOf(main, overlapping))
        )

        LyriconDataBridge.updatePosition(1_500)

        assertEquals("Main", LyriconDataBridge.currentLyricLineForIsland(true)?.text)
        assertEquals(
            "Main",
            LyriconDataBridge.currentLyricLineForIsland(false)?.text
        )
        assertEquals(
            "Overlapping",
            LyriconDataBridge.currentLyricLineForIsland(false)?.secondary
        )
    }

    @Test
    fun `preserves the delayed word timing of an overlapping second line`() {
        useAppleMusic()
        val main = RichLyricLine(
            begin = 1_000,
            end = 3_000,
            text = "Main",
            words = listOf(
                com.juren233.hyperlyricsenhanced.lyric.model.LyricWord(
                    begin = 1_000,
                    end = 3_000,
                    text = "Main"
                )
            )
        )
        val delayedSecond = RichLyricLine(
            begin = 1_800,
            end = 2_800,
            text = "Second",
            words = listOf(
                com.juren233.hyperlyricsenhanced.lyric.model.LyricWord(
                    begin = 1_800,
                    end = 2_800,
                    text = "Second"
                )
            )
        )
        LyriconDataBridge.updateSong(
            Song(
                lyrics = listOf(
                    main,
                    delayedSecond,
                    RichLyricLine(begin = 3_001, end = 4_000, text = "Next")
                )
            )
        )

        LyriconDataBridge.updatePosition(1_200)
        assertEquals("Main", LyriconDataBridge.currentLyricLine?.text)
        assertEquals("Second", LyriconDataBridge.currentLyricLine?.secondary)
        assertEquals(
            1_800L,
            LyriconDataBridge.currentLyricLine?.secondaryWords.orEmpty().single().begin
        )
        assertEquals(
            2_800L,
            LyriconDataBridge.currentLyricLine?.secondaryWords.orEmpty().single().end
        )
    }

    @Test
    fun `keeps both overlapping lyric backing vocals and translations in group metadata`() {
        useAppleMusic()
        val primary = RichLyricLine(
            begin = 1_000,
            end = 3_000,
            text = "First",
            translation = "第一句翻译",
            secondary = "First backing",
            metadata = com.juren233.hyperlyricsenhanced.lyric.model.lyricMetadataOf(
                LyricMetadataKeys.BACKGROUND_VOCALS_TRANSLATION to "第一句伴唱翻译"
            )
        )
        val secondary = RichLyricLine(
            begin = 1_500,
            end = 3_200,
            text = "Second",
            translation = "第二句翻译",
            secondary = "Second backing",
            metadata = com.juren233.hyperlyricsenhanced.lyric.model.lyricMetadataOf(
                LyricMetadataKeys.BACKGROUND_VOCALS_TRANSLATION to "第二句伴唱翻译"
            )
        )
        LyriconDataBridge.updateSong(Song(lyrics = listOf(primary, secondary)))

        LyriconDataBridge.updatePosition(2_000)
        val line = LyriconDataBridge.currentLyricLine
        val metadata = line?.metadata
        assertEquals("First", line?.text)
        assertEquals("Second", line?.secondary)
        assertEquals("第一句翻译", line?.translation)
        assertEquals(
            "第二句翻译",
            metadata?.getString(LyricMetadataKeys.BACKGROUND_VOCALS_TRANSLATION)
        )
        assertEquals(
            "First backing",
            metadata?.getString(LyricMetadataKeys.OVERLAPPING_PRIMARY_BACKING)
        )
        assertEquals(
            "第一句伴唱翻译",
            metadata?.getString(
                LyricMetadataKeys.OVERLAPPING_PRIMARY_BACKING_TRANSLATION
            )
        )
        assertEquals(
            "Second backing",
            metadata?.getString(LyricMetadataKeys.OVERLAPPING_SECONDARY_BACKING)
        )
        assertEquals(
            "第二句伴唱翻译",
            metadata?.getString(
                LyricMetadataKeys.OVERLAPPING_SECONDARY_BACKING_TRANSLATION
            )
        )
    }

    @Test
    fun `leaves ordinary sequential lyrics as separate timeline nodes`() {
        val first = RichLyricLine(begin = 0, end = 999, text = "First")
        val second = RichLyricLine(begin = 1_000, end = 1_999, text = "Second")
        val third = RichLyricLine(begin = 2_000, end = 3_000, text = "Third")
        LyriconDataBridge.updateSong(
            Song(lyrics = listOf(first, second, third))
        )

        LyriconDataBridge.updatePosition(500)
        assertEquals("First", LyriconDataBridge.currentLyricLine?.text)
        assertEquals(null, LyriconDataBridge.currentLyricLine?.secondary)
        assertEquals("Second", LyriconDataBridge.currentNextLyricLine?.text)

        LyriconDataBridge.updatePosition(1_500)
        assertEquals("Second", LyriconDataBridge.currentLyricLine?.text)
        assertEquals(null, LyriconDataBridge.currentLyricLine?.secondary)
        assertEquals("Third", LyriconDataBridge.currentNextLyricLine?.text)
    }

    @Test
    fun `ignores a stale overlapping callback after advancing to the next group`() {
        useAppleMusic()
        val main = RichLyricLine(begin = 1_000, end = 2_000, text = "Main")
        val overlapping = RichLyricLine(begin = 1_200, end = 2_200, text = "Overlapping")
        val next = RichLyricLine(begin = 2_201, end = 3_000, text = "Next")
        LyriconDataBridge.updateSong(
            Song(lyrics = listOf(main, overlapping, next))
        )

        LyriconDataBridge.updateLyricLine(overlapping)
        assertEquals("Main", LyriconDataBridge.currentLyricLine?.text)
        assertEquals("Overlapping", LyriconDataBridge.currentLyricLine?.secondary)

        LyriconDataBridge.updatePosition(2_201)
        assertEquals("Next", LyriconDataBridge.currentLyricLine?.text)

        LyriconDataBridge.updateLyricLine(overlapping)
        assertEquals("Next", LyriconDataBridge.currentLyricLine?.text)
    }

    @Test
    fun `does not return to older long lines after a third overlapping line starts`() {
        useAppleMusic()
        val first = RichLyricLine(begin = 1_000, end = 10_000, text = "A")
        val second = RichLyricLine(begin = 2_000, end = 5_000, text = "B")
        val third = RichLyricLine(begin = 3_000, end = 6_000, text = "C")
        val fourth = RichLyricLine(begin = 10_001, end = 11_000, text = "D")
        LyriconDataBridge.updateSong(
            Song(lyrics = listOf(first, second, third, fourth))
        )

        LyriconDataBridge.updatePosition(2_500)
        assertEquals("A", LyriconDataBridge.currentLyricLine?.text)
        assertEquals("B", LyriconDataBridge.currentLyricLine?.secondary)

        LyriconDataBridge.updatePosition(3_500)
        assertEquals("C", LyriconDataBridge.currentLyricLine?.text)
        assertEquals(null, LyriconDataBridge.currentLyricLine?.secondary)
        assertEquals(
            "C",
            LyriconDataBridge.currentLyricLineForIsland(false)?.text
        )

        LyriconDataBridge.updatePosition(6_500)
        assertEquals("C", LyriconDataBridge.currentLyricLine?.text)
        assertEquals(
            "C",
            LyriconDataBridge.currentLyricLineForIsland(false)?.text
        )

        LyriconDataBridge.updateLyricLine(first)
        assertEquals("C", LyriconDataBridge.currentLyricLine?.text)
        LyriconDataBridge.updateLyricLine(second)
        assertEquals("C", LyriconDataBridge.currentLyricLine?.text)

        LyriconDataBridge.updatePosition(10_001)
        assertEquals("D", LyriconDataBridge.currentLyricLine?.text)
    }

    @Test
    fun `does not merge adjacent lyric callbacks at a shared boundary`() {
        val previous = RichLyricLine(begin = 0, end = 1_000, text = "Previous")
        val next = RichLyricLine(begin = 1_000, end = 2_000, text = "Next")
        LyriconDataBridge.updateSong(Song(lyrics = listOf(previous, next)))

        LyriconDataBridge.updateLyricLine(previous)
        assertEquals("Previous", LyriconDataBridge.currentLyricLine?.text)
        assertEquals(null, LyriconDataBridge.currentLyricLine?.secondary)

        LyriconDataBridge.updateLyricLine(next)
        assertEquals("Next", LyriconDataBridge.currentLyricLine?.text)
        assertEquals(null, LyriconDataBridge.currentLyricLine?.secondary)
    }

    @Test
    fun `keeps only one active line for non Apple providers`() {
        LyriconDataBridge.updateLyricPackage("cn.kuwo.player")
        LyriconDataBridge.updateSong(
            Song(
                lyrics = listOf(
                    RichLyricLine(begin = 1_000, end = 3_000, text = "Earlier"),
                    RichLyricLine(begin = 1_800, end = 2_800, text = "Current"),
                    RichLyricLine(begin = 3_001, end = 4_000, text = "Next"),
                )
            )
        )

        LyriconDataBridge.updatePosition(2_000)

        assertEquals("Current", LyriconDataBridge.currentLyricLine?.text)
        assertEquals(null, LyriconDataBridge.currentLyricLine?.secondary)
        assertEquals("Current", LyriconDataBridge.currentLyricLineForIsland(true)?.text)
        assertEquals("Current", LyriconDataBridge.currentLyricLineForIsland(false)?.text)
        assertEquals("Next", LyriconDataBridge.currentNextLyricLine?.text)
    }

    @Test
    fun `translation refresh keeps non Apple providers on a single active line`() {
        LyriconDataBridge.updateLyricPackage("cn.kuwo.player")
        val translatedSong = Song(
            lyrics = listOf(
                RichLyricLine(
                    begin = 1_000,
                    end = 3_000,
                    text = "Earlier",
                    translation = "Earlier translated",
                ),
                RichLyricLine(
                    begin = 1_800,
                    end = 2_800,
                    text = "Current",
                    translation = "Current translated",
                ),
            )
        )
        LyriconDataBridge.updateSong(translatedSong)
        LyriconDataBridge.applyTranslation(translatedSong)

        LyriconDataBridge.updatePosition(2_000)

        assertEquals("Current", LyriconDataBridge.currentLyricLine?.text)
        assertEquals("Current translated", LyriconDataBridge.currentLyricLine?.translation)
        assertEquals(null, LyriconDataBridge.currentLyricLine?.secondary)
    }

    @Test
    fun `same song content replacement keeps visible state until position is reapplied`() {
        useAppleMusic()
        val originalSong = Song(
            id = "song-1",
            name = "Song",
            artist = "Artist",
            lyrics = listOf(
                RichLyricLine(begin = 1_000, end = 2_000, text = "Current")
            ),
        )
        LyriconDataBridge.updateSong(originalSong)
        LyriconDataBridge.updatePlaybackState(true)
        LyriconDataBridge.updatePosition(1_500)
        val originalLine = LyriconDataBridge.currentLyricLine
        val versionBeforeReplacement = LyriconDataBridge.versionCounter.get()

        val replaced = LyriconDataBridge.replaceSameSongContent(
            originalSong.copy(
                lyrics = listOf(
                    RichLyricLine(
                        begin = 1_000,
                        end = 2_000,
                        text = "Current",
                        translation = "Translation",
                    )
                )
            )
        )

        assertTrue(replaced)
        assertEquals(1_500L, LyriconDataBridge.currentPosition)
        assertEquals(true, LyriconDataBridge.currentPlaybackState)
        assertEquals("Current", LyriconDataBridge.currentLyric)
        assertSame(originalLine, LyriconDataBridge.currentLyricLine)
        assertEquals(null, LyriconDataBridge.currentLyricLine?.translation)
        assertEquals(versionBeforeReplacement + 1, LyriconDataBridge.versionCounter.get())

        assertTrue(LyriconDataBridge.updatePosition(1_500))
        assertEquals(1_500L, LyriconDataBridge.currentPosition)
        assertEquals("Translation", LyriconDataBridge.currentLyricLine?.translation)
    }

    @Test
    fun `identical same song content replacement is not reported as a line change`() {
        useAppleMusic()
        val lines = listOf(
            RichLyricLine(begin = 1_000, end = 2_000, text = "Current"),
            RichLyricLine(begin = 2_000, end = 3_000, text = "Next"),
        )
        val originalSong = Song(id = "song-1", name = "Song", artist = "Artist", lyrics = lines)
        LyriconDataBridge.updateSong(originalSong)
        LyriconDataBridge.updatePlaybackState(true)
        LyriconDataBridge.updatePosition(1_500)

        assertTrue(
            LyriconDataBridge.replaceSameSongContent(
                originalSong.copy(lyrics = lines.map { it.copy() })
            )
        )

        assertFalse(LyriconDataBridge.updatePosition(1_520))
        assertEquals("Current", LyriconDataBridge.currentLyric)
        assertTrue(LyriconDataBridge.updatePosition(2_100))
        assertEquals("Next", LyriconDataBridge.currentLyric)
    }

    @Test
    fun `consecutive identical lyric lines still switch line by line`() {
        useAppleMusic()
        val lines = listOf(
            RichLyricLine(begin = 1_000, end = 2_000, text = "La la la"),
            RichLyricLine(begin = 2_000, end = 3_000, text = "La la la"),
            RichLyricLine(begin = 3_000, end = 4_000, text = "La la la"),
        )
        val song = Song(id = "song-1", name = "Song", artist = "Artist", lyrics = lines)
        LyriconDataBridge.updateSong(song)
        LyriconDataBridge.updatePlaybackState(true)

        assertTrue(LyriconDataBridge.updatePosition(1_100))
        assertEquals(1_000L, LyriconDataBridge.currentLyricLine?.begin)
        assertFalse(LyriconDataBridge.updatePosition(1_500))
        // 文字相同、时间不同：仍然是换句。
        assertTrue(LyriconDataBridge.updatePosition(2_100))
        assertEquals(2_000L, LyriconDataBridge.currentLyricLine?.begin)

        // 句中重发同一份歌词：同一句不算换句，下一句照常换。
        assertTrue(
            LyriconDataBridge.replaceSameSongContent(song.copy(lyrics = lines.map { it.copy() }))
        )
        assertFalse(LyriconDataBridge.updatePosition(2_500))
        assertEquals(2_000L, LyriconDataBridge.currentLyricLine?.begin)
        assertTrue(LyriconDataBridge.updatePosition(3_100))
        assertEquals(3_000L, LyriconDataBridge.currentLyricLine?.begin)
    }

    @Test
    fun `different song still uses full reset`() {
        val firstSong = Song(
            id = "song-1",
            name = "First",
            artist = "Artist",
            lyrics = listOf(
                RichLyricLine(begin = 0, end = 2_000, text = "First line")
            ),
        )
        LyriconDataBridge.updateSong(firstSong)
        LyriconDataBridge.updatePosition(1_000)

        val secondSong = Song(
            id = "song-2",
            name = "Second",
            artist = "Artist",
            lyrics = listOf(
                RichLyricLine(begin = 0, end = 2_000, text = "Second line")
            ),
        )
        assertFalse(LyriconDataBridge.replaceSameSongContent(secondSong))

        LyriconDataBridge.updateSong(secondSong)

        assertEquals(0L, LyriconDataBridge.currentPosition)
        assertEquals(null, LyriconDataBridge.currentLyric)
        assertEquals(null, LyriconDataBridge.currentLyricLine)
        assertEquals("Second", LyriconDataBridge.currentSongName)
    }

    @Test
    fun `display leaves the line when the next line starts right after it`() {
        // 12:57 日志：「看看从前」唱到 192996，下一句 193006 就开始，中间只有 10 ms。
        LyriconDataBridge.updateSong(Song(name = "Song", lyrics = listOf(
            RichLyricLine(begin = 189_444, end = 192_996, text = "看看从前"),
            RichLyricLine(begin = 193_006, end = 196_333, text = "看看从前"),
        )))
        LyriconDataBridge.updatePosition(192_000)
        assertEquals(189_444L, LyriconDataBridge.currentLyricLine?.begin)
        assertEquals(193_006L, LyriconDataBridge.displayLeaveMs())
        // 开了提前预览时，按提前量更早换句（日志里设为 100 ms）。
        LyriconDataBridge.configureEarlyNextLinePreview(2, 100)
        LyriconDataBridge.updatePosition(192_000)
        assertEquals(192_896L, LyriconDataBridge.displayLeaveMs())
        LyriconDataBridge.configureEarlyNextLinePreview(4, 300)
        LyriconDataBridge.updatePosition(192_000)
        assertEquals(192_696L, LyriconDataBridge.displayLeaveMs())
    }

    @Test
    fun `display leaves the line at its end when a long interlude follows`() {
        LyriconDataBridge.updateSong(Song(name = "Song", lyrics = listOf(
            RichLyricLine(begin = 1_000, end = 2_000, text = "Before"),
            RichLyricLine(begin = 12_000, end = 13_000, text = "After"),
        )))
        LyriconDataBridge.updatePosition(1_500)
        assertEquals(2_001L, LyriconDataBridge.displayLeaveMs())
    }

    @Test
    fun `display keeps the line across a short gap and stays on the last line`() {
        preparePreviewSong()
        LyriconDataBridge.updatePosition(1_500)
        assertEquals(4_000L, LyriconDataBridge.displayLeaveMs())
        LyriconDataBridge.updatePosition(6_500)
        assertEquals(null, LyriconDataBridge.displayLeaveMs())
    }

    @Test
    fun `next display change defaults to current line end without preview`() {
        preparePreviewSong()
        // 无预览（mode 0 = null）：候选只剩当前行结束与下一行起点。
        assertEquals(2_000L, LyriconDataBridge.nextDisplayChangeMs(1_200))
        assertEquals(4_000L, LyriconDataBridge.nextDisplayChangeMs(2_500))
        assertEquals(7_000L, LyriconDataBridge.nextDisplayChangeMs(6_100))
    }

    @Test
    fun `next display change accounts for preview lead`() {
        preparePreviewSong()
        LyriconDataBridge.configureEarlyNextLinePreview(4, 300)
        // 预览提前量让候选提前到 end-300 / next.begin-300。
        assertEquals(1_700L, LyriconDataBridge.nextDisplayChangeMs(1_200))
        assertEquals(3_700L, LyriconDataBridge.nextDisplayChangeMs(2_500))
    }

    @Test
    fun `next display change returns null past last line or in text mode`() {
        preparePreviewSong()
        assertEquals(null, LyriconDataBridge.nextDisplayChangeMs(8_000))
        // 无词歌：预处理器补「歌名」占位行延伸到远期，边界极远但存在，由调用方收敛到最大间隔。
        LyriconDataBridge.updateSong(Song(name = "Song"))
        assertEquals(Long.MAX_VALUE, LyriconDataBridge.nextDisplayChangeMs(500))
        LyriconDataBridge.updateLyric("纯文本歌词")
        assertEquals(null, LyriconDataBridge.nextDisplayChangeMs(500))
    }

    @Test
    fun `next display change before first line accounts for title placeholder`() {
        preparePreviewSong()
        // 首行前有预处理器补的「歌名」占位行（0..999），最早的切换候选是它的结束。
        assertEquals(999L, LyriconDataBridge.nextDisplayChangeMs(0))
        LyriconDataBridge.configureEarlyNextLinePreview(4, 300)
        assertEquals(699L, LyriconDataBridge.nextDisplayChangeMs(0))
    }

    @Test
    fun `replaceSameSongContent clears all interlude fields so replaced content re-evaluates cleanly`() {
        val originalSong = Song(
            id = "song-interlude",
            name = "Song",
            artist = "Artist",
            lyrics = listOf(
                RichLyricLine(begin = 1_000, end = 2_000, text = "Before"),
                RichLyricLine(begin = 15_000, end = 17_000, text = "After"),
            ),
        )
        LyriconDataBridge.updateSong(originalSong)
        assertTrue(LyriconDataBridge.updatePosition(5_000))
        assertEquals(InterludeTracker.Type.INTERLUDE, LyriconDataBridge.currentInterludeType)
        assertEquals("•••", LyriconDataBridge.currentLyric)
        assertEquals("After", LyriconDataBridge.currentNextLyricLine?.text)

        val customSourceSongWithNewLine = originalSong.copy(
            lyrics = listOf(
                RichLyricLine(begin = 1_000, end = 3_000, text = "Before"),
                RichLyricLine(begin = 4_000, end = 7_000, text = "Bridge vocal"),
                RichLyricLine(begin = 15_000, end = 17_000, text = "After updated"),
            ),
        )
        assertTrue(LyriconDataBridge.replaceSameSongContent(customSourceSongWithNewLine))
        // Immediately cleared alongside currentInterlude before position is reapplied.
        assertEquals(null, LyriconDataBridge.currentInterludeType)

        assertTrue(LyriconDataBridge.updatePosition(5_000))
        assertEquals(null, LyriconDataBridge.currentInterludeType)
        assertEquals("Bridge vocal", LyriconDataBridge.currentLyric)

        // Switching back to a custom source that DOES have a long interlude at 8s..16s must show dots.
        val customSourceWithInterlude = originalSong.copy(
            lyrics = listOf(
                RichLyricLine(begin = 1_000, end = 3_000, text = "Before"),
                RichLyricLine(begin = 4_000, end = 7_000, text = "Bridge vocal"),
                RichLyricLine(begin = 16_000, end = 19_000, text = "After custom"),
            ),
        )
        assertTrue(LyriconDataBridge.replaceSameSongContent(customSourceWithInterlude))
        assertEquals(null, LyriconDataBridge.currentInterludeType)
        assertTrue(LyriconDataBridge.updatePosition(8_000))
        assertEquals(InterludeTracker.Type.INTERLUDE, LyriconDataBridge.currentInterludeType)
        assertEquals("•••", LyriconDataBridge.currentLyric)
        assertEquals("After custom", LyriconDataBridge.currentNextLyricLine?.text)
    }

    @Test
    fun `custom word-timed source with stretched line end exposes interlude dots`() {
        LyriconDataBridge.updateLyricPackage("com.netease.cloudmusic")
        LyriconDataBridge.updateSong(
            Song(
                id = "custom-word-stretched",
                name = "Song",
                lyrics = listOf(
                    RichLyricLine(
                        begin = 1_000,
                        end = 15_000,
                        text = "Hello world",
                        words = listOf(
                            com.juren233.hyperlyricsenhanced.lyric.model.LyricWord(1_000, 2_000, text = "Hello "),
                            com.juren233.hyperlyricsenhanced.lyric.model.LyricWord(2_000, 3_000, text = "world"),
                        ),
                    ),
                    RichLyricLine(
                        begin = 15_000,
                        end = 18_000,
                        text = "Next verse",
                        words = listOf(
                            com.juren233.hyperlyricsenhanced.lyric.model.LyricWord(15_000, 16_500, text = "Next "),
                            com.juren233.hyperlyricsenhanced.lyric.model.LyricWord(16_500, 18_000, text = "verse"),
                        ),
                    ),
                ),
            )
        )

        assertTrue(LyriconDataBridge.updatePosition(2_500))
        assertEquals("Hello world", LyriconDataBridge.currentLyric)
        assertEquals(3_000L, LyriconDataBridge.nextDisplayChangeMs(2_500))
        assertEquals(3_001L, LyriconDataBridge.displayLeaveMs())

        assertTrue(LyriconDataBridge.updatePosition(5_000))
        assertEquals(InterludeTracker.Type.INTERLUDE, LyriconDataBridge.currentInterludeType)
        assertEquals("•••", LyriconDataBridge.currentLyric)
        assertTrue(
            LyriconDataBridge.currentLyricLine?.metadata
                ?.getBoolean(LyricMetadataKeys.INSTRUMENTAL) == true
        )
        assertEquals("Next verse", LyriconDataBridge.currentNextLyricLine?.text)
    }

    @Test
    fun `custom source with blank spacer lines exposes intro and interlude dots`() {
        LyriconDataBridge.updateLyricPackage("com.custom.player")
        LyriconDataBridge.updateSong(
            Song(
                id = "custom-blank-spacer",
                name = "Song",
                lyrics = listOf(
                    RichLyricLine(begin = 0, end = 10_000, text = ""),
                    RichLyricLine(begin = 10_000, end = 13_000, text = "First line"),
                    RichLyricLine(begin = 13_000, end = 25_000, text = "   "),
                    RichLyricLine(begin = 25_000, end = 28_000, text = "Second line"),
                ),
            )
        )

        assertTrue(LyriconDataBridge.updatePosition(4_000))
        assertEquals(InterludeTracker.Type.INTRO, LyriconDataBridge.currentInterludeType)
        assertEquals("•••", LyriconDataBridge.currentLyric)
        assertEquals("First line", LyriconDataBridge.currentNextLyricLine?.text)

        assertTrue(LyriconDataBridge.updatePosition(11_000))
        assertEquals(null, LyriconDataBridge.currentInterludeType)
        assertEquals("First line", LyriconDataBridge.currentLyric)

        assertTrue(LyriconDataBridge.updatePosition(16_000))
        assertEquals(InterludeTracker.Type.INTERLUDE, LyriconDataBridge.currentInterludeType)
        assertEquals("•••", LyriconDataBridge.currentLyric)
        assertEquals("Second line", LyriconDataBridge.currentNextLyricLine?.text)
    }

    @Test
    fun `ai translation arriving mid interlude keeps interlude state and translated next line`() {
        fun song(translated: Boolean) = Song(
            id = "song-ai-interlude",
            name = "Song",
            artist = "Artist",
            lyrics = listOf(
                RichLyricLine(begin = 1_000, end = 2_000, text = "Before", translation = if (translated) "前" else null),
                RichLyricLine(begin = 15_000, end = 17_000, text = "After", translation = if (translated) "后" else null),
            ),
        )
        LyriconDataBridge.updateSong(song(translated = false))
        assertTrue(LyriconDataBridge.updatePosition(6_000))
        val dotsLine = LyriconDataBridge.currentLyricLine
        assertEquals("•••", dotsLine?.text)

        LyriconDataBridge.applyTranslation(song(translated = true))

        // The island refreshes right after the translation lands, before the next position tick.
        assertEquals(InterludeTracker.Type.INTERLUDE, LyriconDataBridge.currentInterludeType)
        assertEquals(dotsLine, LyriconDataBridge.currentLyricLine)
        assertEquals("后", LyriconDataBridge.currentNextLyricLine?.translation)
        assertFalse(LyriconDataBridge.updatePosition(6_200))
    }

    @Test
    fun `timelineSnapshot exposes prepared lines, current index, interlude insertion, and text mode fallback`() {
        LyriconDataBridge.updateSong(
            Song(
                id = "timeline-test",
                name = "Title",
                artist = "Artist",
                lyrics = listOf(
                    RichLyricLine(begin = 5_000, end = 8_000, text = "Line 1"),
                    RichLyricLine(begin = 8_000, end = 10_000, text = "Line 2"),
                    RichLyricLine(begin = 20_000, end = 24_000, text = "Line 3"),
                ),
            )
        )

        // 短前奏期间（TitleLine 激活）：时间轴不含 TitleLine，currentIndex = -1。
        LyriconDataBridge.updatePosition(1_000)
        val beforeFirst = LyriconDataBridge.timelineSnapshot()
        assertEquals(listOf("Line 1", "Line 2", "Line 3"), beforeFirst.lines.map { it.text })
        assertEquals(-1, beforeFirst.currentIndex)

        // 正常演唱第 2 句。
        LyriconDataBridge.updatePosition(8_500)
        val atSecond = LyriconDataBridge.timelineSnapshot()
        assertEquals(1, atSecond.currentIndex)
        assertEquals("Line 2", atSecond.lines[atSecond.currentIndex].text)

        // 长间奏（10s..20s）：在 Line 2 与 Line 3 之间插入间奏指示行并定位到该行。
        LyriconDataBridge.updatePosition(13_000)
        val atInterlude = LyriconDataBridge.timelineSnapshot()
        assertEquals(4, atInterlude.lines.size)
        assertEquals(2, atInterlude.currentIndex)
        assertEquals("•••", atInterlude.lines[2].text)
        assertEquals("Line 3", atInterlude.lines[3].text)

        // 纯文本模式平滑降级为单行快照。
        LyriconDataBridge.updateLyric("Fallback Line\nTranslation")
        val textMode = LyriconDataBridge.timelineSnapshot()
        assertTrue(textMode.isTextMode)
        assertEquals(1, textMode.lines.size)
        assertEquals(0, textMode.currentIndex)
        assertEquals("Fallback Line", textMode.lines[0].text)

        // 清空后返回空快照。
        LyriconDataBridge.clearState()
        val cleared = LyriconDataBridge.timelineSnapshot()
        assertTrue(cleared.lines.isEmpty())
        assertEquals(-1, cleared.currentIndex)
    }

    @Test
    fun `songVersion tracks song switches and clears without bumping on same-song replace or translation`() {
        val songA = Song(
            id = "song-a",
            name = "Steady",
            artist = "Artist",
            lyrics = listOf(
                RichLyricLine(begin = 1_000, end = 4_000, text = "Line 1"),
                RichLyricLine(begin = 4_000, end = 8_000, text = "Line 2"),
            ),
        )
        LyriconDataBridge.updateSong(songA)
        val initialVersion = LyriconDataBridge.versionCounter.get()
        val initialSongVersion = LyriconDataBridge.songVersionCounter.get()
        assertEquals(initialSongVersion, LyriconDataBridge.timelineSnapshot().songVersion)

        // 同曲内容更新：versionCounter 递增（供 AI 翻译取消过期任务），但 songVersionCounter 保持不变。
        val sameSongExpanded = songA.copy(
            lyrics = listOf(
                RichLyricLine(begin = 1_000, end = 4_000, text = "Line 1"),
                RichLyricLine(begin = 4_000, end = 6_000, text = "Line 2a"),
                RichLyricLine(begin = 6_000, end = 8_000, text = "Line 2b"),
            ),
        )
        assertTrue(LyriconDataBridge.replaceSameSongContent(sameSongExpanded))
        assertTrue(LyriconDataBridge.versionCounter.get() > initialVersion)
        assertEquals(initialSongVersion, LyriconDataBridge.songVersionCounter.get())
        assertEquals(initialSongVersion, LyriconDataBridge.timelineSnapshot().songVersion)

        // applyTranslation 同样保持 songVersionCounter 不变。
        LyriconDataBridge.applyTranslation(
            sameSongExpanded.copy(
                lyrics = sameSongExpanded.lyrics!!.map {
                    it.copy(translation = "中文")
                }
            )
        )
        assertEquals(initialSongVersion, LyriconDataBridge.songVersionCounter.get())

        // 真实换歌和 clearState 必须递增 songVersionCounter。
        LyriconDataBridge.updateSong(
            Song(
                id = "song-b",
                name = "Next Song",
                artist = "Artist",
                lyrics = listOf(RichLyricLine(begin = 1_000, end = 5_000, text = "Hello")),
            )
        )
        val songBVersion = LyriconDataBridge.songVersionCounter.get()
        assertTrue(songBVersion > initialSongVersion)
        assertEquals(songBVersion, LyriconDataBridge.timelineSnapshot().songVersion)

        LyriconDataBridge.clearState()
        assertTrue(LyriconDataBridge.songVersionCounter.get() > songBVersion)
    }

    @Test
    fun `stale or expired updateLyricLine callbacks preserve active interlude state`() {
        LyriconDataBridge.updateSong(
            Song(
                id = "interlude-callback-guard",
                name = "Interlude",
                artist = "Artist",
                lyrics = listOf(
                    RichLyricLine(begin = 1_000, end = 3_000, text = "First line"),
                    RichLyricLine(begin = 14_000, end = 18_000, text = "Second line"),
                ),
            )
        )
        LyriconDataBridge.updatePosition(2_000L)
        assertEquals("First line", LyriconDataBridge.currentLyric)

        // 进入长间奏（3s..14s）。
        LyriconDataBridge.updatePosition(8_000L)
        assertEquals(InterludeTracker.Type.INTERLUDE, LyriconDataBridge.currentInterludeType)
        assertEquals("•••", LyriconDataBridge.currentLyric)

        // 收到已过期行回调（preparedLine != null && currentPosition >= preparedLine.end）：必须丢弃且不得破坏当前活跃间奏。
        LyriconDataBridge.updateLyricLine(RichLyricLine(begin = 1_000, end = 3_000, text = "First line"))
        assertEquals(InterludeTracker.Type.INTERLUDE, LyriconDataBridge.currentInterludeType)
        assertEquals("•••", LyriconDataBridge.currentLyric)

        // 前奏活跃时收到过期旧句：同样不得破坏前奏。
        LyriconDataBridge.updateSong(
            Song(
                id = "intro-callback-guard",
                name = "Intro",
                artist = "Artist",
                lyrics = listOf(
                    RichLyricLine(begin = 10_000, end = 12_000, text = "Late start"),
                    RichLyricLine(begin = 12_000, end = 16_000, text = "Line 2"),
                ),
            )
        )
        LyriconDataBridge.updatePosition(5_000L)
        assertEquals(InterludeTracker.Type.INTRO, LyriconDataBridge.currentInterludeType)
        LyriconDataBridge.updatePosition(13_000L)
        // 进入 Line 2 后再推进至更后面，旧回调应被 stale_callback_line 拦截。
        LyriconDataBridge.updateSong(
            Song(
                id = "stale-guard",
                name = "Stale",
                artist = "Artist",
                lyrics = listOf(
                    RichLyricLine(begin = 1_000, end = 3_000, text = "L1"),
                    RichLyricLine(begin = 14_000, end = 16_000, text = "L2"),
                ),
            )
        )
        LyriconDataBridge.updatePosition(8_000L)
        assertEquals(InterludeTracker.Type.INTERLUDE, LyriconDataBridge.currentInterludeType)
        LyriconDataBridge.updateLyricLine(RichLyricLine(begin = 500, end = 900, text = "Before L1"))
        assertEquals(InterludeTracker.Type.INTERLUDE, LyriconDataBridge.currentInterludeType)
        assertEquals("•••", LyriconDataBridge.currentLyric)
    }

    @Test
    fun `timelineSnapshot preserves full baseLines when active line is a blank spacer and wouldPositionChangeDisplayLine stays read only`() {
        LyriconDataBridge.updateSong(
            Song(
                id = "blank-spacer-snapshot",
                name = "Spacer",
                artist = "Artist",
                lyrics = listOf(
                    RichLyricLine(begin = 1_000, end = 3_000, text = "Real 1"),
                    RichLyricLine(begin = 3_000, end = 5_000, text = ""),
                    RichLyricLine(begin = 5_000, end = 8_000, text = "Real 2"),
                ),
            )
        )
        LyriconDataBridge.updatePosition(1_500L)
        val snapAtFirst = LyriconDataBridge.timelineSnapshot()
        assertEquals(listOf("Real 1", "Real 2"), snapAtFirst.lines.map { it.text })
        assertEquals(0, snapAtFirst.currentIndex)

        // 只读预判：3_500ms 命中空白间隔行不会塌缩，2_000ms 不切句，5_500ms 切到 Real 2。
        val versionBefore = LyriconDataBridge.versionCounter.get()
        val lineBefore = LyriconDataBridge.currentLyricLine
        assertEquals(false, LyriconDataBridge.wouldPositionChangeDisplayLine(2_000L))
        assertTrue(LyriconDataBridge.wouldPositionChangeDisplayLine(5_500L))
        assertEquals(1_500L, LyriconDataBridge.currentPosition)
        assertEquals(lineBefore, LyriconDataBridge.currentLyricLine)
        assertEquals(versionBefore, LyriconDataBridge.versionCounter.get())

        // 切到空白间隔行位置（3_500ms）：保持完整 baseLines，不退化成 1 行空白，索引回到最近上一句 Real 1（index = 0）。
        LyriconDataBridge.updatePosition(3_500L)
        val snapAtSpacer = LyriconDataBridge.timelineSnapshot()
        assertEquals(listOf("Real 1", "Real 2"), snapAtSpacer.lines.map { it.text })
        assertEquals(0, snapAtSpacer.currentIndex)
    }

    private fun useAppleMusic() {
        LyriconDataBridge.updateLyricPackage(
            OfficialProviderCatalog.APPLE_MUSIC_PACKAGE_NAME
        )
    }

    @Test
    fun `untimed multi line lyrics anchor first line without interlude and expose untimed snapshot`() {
        LyriconDataBridge.updateSong(
            Song(
                id = "untimed-multi",
                name = "Untimed",
                artist = "Artist",
                lyrics = listOf(
                    RichLyricLine(begin = 0L, end = 0L, text = "Line 1"),
                    RichLyricLine(begin = 0L, end = 0L, text = "Line 2"),
                    RichLyricLine(begin = 0L, end = 0L, text = "Line 3"),
                ),
            )
        )
        val before = LyriconDataBridge.timelineSnapshot()
        assertTrue(before.isUntimed)
        assertEquals(0, before.currentIndex)
        assertEquals(listOf("Line 1", "Line 2", "Line 3"), before.lines.map { it.text })

        assertTrue(LyriconDataBridge.updatePosition(120_000L))
        assertEquals("Line 1", LyriconDataBridge.currentLyric)
        assertEquals("Line 2", LyriconDataBridge.currentNextLyricLine?.text)
        assertEquals(null, LyriconDataBridge.currentInterludeType)
        assertEquals(null, LyriconDataBridge.nextDisplayChangeMs(120_000L))
        assertEquals(null, LyriconDataBridge.displayLeaveMs())
        assertFalse(LyriconDataBridge.updatePosition(500L))
        assertEquals("Line 1", LyriconDataBridge.currentLyric)
        val after = LyriconDataBridge.timelineSnapshot()
        assertTrue(after.isUntimed)
        assertEquals(0, after.currentIndex)
        assertEquals(3, after.lines.size)
    }

    @Test
    fun `untimed detection covers shared begin forms and rejects mixed word timed and streaming lyrics`() {
        // Spotify UNSYNCED：全部 begin=0,end=duration。
        LyriconDataBridge.updateSong(
            Song(
                lyrics = listOf(
                    RichLyricLine(begin = 0L, end = 180_000L, text = "A"),
                    RichLyricLine(begin = 0L, end = 180_000L, text = "B"),
                )
            )
        )
        assertTrue(LyriconDataBridge.timelineSnapshot().isUntimed)

        // 全 [99:59.00] 无 end 的 LRC。
        LyriconDataBridge.updateSong(
            Song(
                lyrics = listOf(
                    RichLyricLine(begin = 3_599_000L, end = 3_599_000L, text = "A"),
                    RichLyricLine(begin = 3_599_000L, end = 3_599_000L, text = "B"),
                )
            )
        )
        assertTrue(LyriconDataBridge.timelineSnapshot().isUntimed)

        // 混合时间轴（只有 begin 递增、end=0 的标准逐行 LRC）不是无时间轴。
        LyriconDataBridge.updateSong(
            Song(
                lyrics = listOf(
                    RichLyricLine(begin = 0L, end = 0L, text = "A"),
                    RichLyricLine(begin = 1_000L, end = 0L, text = "B"),
                )
            )
        )
        assertFalse(LyriconDataBridge.timelineSnapshot().isUntimed)
        LyriconDataBridge.updatePosition(1_500L)
        assertEquals("B", LyriconDataBridge.currentLyric)

        // 任一真实行带有效逐字时间则不是无时间轴。
        LyriconDataBridge.updateSong(
            Song(
                lyrics = listOf(
                    RichLyricLine(
                        begin = 0L,
                        end = 0L,
                        text = "A",
                        words = listOf(
                            com.juren233.hyperlyricsenhanced.lyric.model.LyricWord(
                                begin = 0L,
                                end = 500L,
                                text = "A",
                            )
                        ),
                    ),
                    RichLyricLine(begin = 0L, end = 0L, text = "B"),
                )
            )
        )
        assertFalse(LyriconDataBridge.timelineSnapshot().isUntimed)

        // 实时逐句流式回调（单行 end == Long.MAX_VALUE）不是静态无时间轴正文。
        LyriconDataBridge.updateSong(
            Song(lyrics = listOf(RichLyricLine(begin = 0L, end = Long.MAX_VALUE, text = "Live")))
        )
        assertFalse(LyriconDataBridge.timelineSnapshot().isUntimed)

        // 单行非流式明确无时间轴，以及带 Apple 原生无时间轴标记的单行。
        LyriconDataBridge.updateSong(
            Song(lyrics = listOf(RichLyricLine(begin = 0L, end = 0L, text = "Solo")))
        )
        assertTrue(LyriconDataBridge.timelineSnapshot().isUntimed)
        LyriconDataBridge.updateSong(
            Song(
                metadata = lyricMetadataOf(LyricMetadataKeys.APPLE_NATIVE_LYRICS_UNTIMED to "true"),
                lyrics = listOf(RichLyricLine(begin = 500L, end = 500L, text = "Solo")),
            )
        )
        assertTrue(LyriconDataBridge.timelineSnapshot().isUntimed)
        LyriconDataBridge.updateSong(
            Song(lyrics = listOf(RichLyricLine(begin = 500L, end = 500L, text = "Solo")))
        )
        assertFalse(LyriconDataBridge.timelineSnapshot().isUntimed)
    }

    @Test
    fun `untimed apple overlapping rows skip overlap grouping`() {
        useAppleMusic()
        LyriconDataBridge.updateSong(
            Song(
                id = "untimed-overlap",
                lyrics = listOf(
                    RichLyricLine(begin = 0L, end = 1_000L, text = "First"),
                    RichLyricLine(begin = 0L, end = 1_000L, text = "Second"),
                ),
            )
        )
        val snapshot = LyriconDataBridge.timelineSnapshot()
        assertTrue(snapshot.isUntimed)
        assertEquals(listOf("First", "Second"), snapshot.lines.map { it.text })
        assertEquals(null, snapshot.lines.first().secondary)
    }

    @Test
    fun `plain text keeps full untimed body for three or more lines and preserves two line translation protocol`() {
        LyriconDataBridge.updateLyric(
            "[ti:Song]\n[ar:Artist]\n<html>error</html>\n{\"code\":500}\n暂无歌词\n第一句\n第二句\n第三句"
        )
        val snapshot = LyriconDataBridge.timelineSnapshot()
        assertTrue(snapshot.isUntimed)
        assertTrue(snapshot.isTextMode)
        assertEquals(0, snapshot.currentIndex)
        assertEquals(listOf("第一句", "第二句", "第三句"), snapshot.lines.map { it.text })
        assertEquals("第一句", LyriconDataBridge.currentLyric)

        LyriconDataBridge.updateLyric("[ti:Song]\n[ar:Artist]\n正文\n译文")
        val twoLines = LyriconDataBridge.timelineSnapshot()
        assertTrue(twoLines.isTextMode)
        assertFalse(twoLines.isUntimed)
        assertEquals(1, twoLines.lines.size)
        assertEquals("正文", twoLines.lines[0].text)
        assertEquals("译文", LyriconDataBridge.currentLyricLine?.translation)
    }

    @Test
    fun `empty or fully filtered plain text never leaks raw error lines and pure music declaration stays out of untimed body`() {
        LyriconDataBridge.updateLyric(null)
        assertEquals(null, LyriconDataBridge.currentLyric)
        assertEquals(null, LyriconDataBridge.currentLyricLine)
        assertTrue(LyriconDataBridge.timelineSnapshot().lines.isEmpty())

        LyriconDataBridge.updateLyric("<html><body>502 Bad Gateway</body></html>")
        assertEquals(null, LyriconDataBridge.currentLyric)
        assertEquals(null, LyriconDataBridge.currentLyricLine)
        assertTrue(LyriconDataBridge.timelineSnapshot().lines.isEmpty())

        LyriconDataBridge.updateLyric("[ti:Song]\n[ar:Artist]\n暂无歌词")
        assertEquals(null, LyriconDataBridge.currentLyric)
        assertTrue(LyriconDataBridge.timelineSnapshot().lines.isEmpty())

        LyriconDataBridge.updateLyric("纯音乐，请欣赏\n作词：无\n作曲：无")
        assertEquals(null, LyriconDataBridge.currentLyric)
        assertTrue(LyriconDataBridge.timelineSnapshot().lines.isEmpty())
        assertEquals(listOf("纯音乐，请欣赏", "作词：无", "作曲：无"), LyriconDataBridge.pureMusicCandidateTextsSnapshot())
    }

}
