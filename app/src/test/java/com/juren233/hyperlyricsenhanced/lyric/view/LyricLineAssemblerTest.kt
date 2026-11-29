/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.lyric.view

import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.lyric.LyricMetadataKeys
import com.juren233.hyperlyricsenhanced.lyric.model.LyricLine
import com.juren233.hyperlyricsenhanced.lyric.model.LyricWord
import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.model.lyricMetadataOf
import com.juren233.hyperlyricsenhanced.lyric.view.line.model.createModel
import com.juren233.hyperlyricsenhanced.root.island.IslandSlotContentAssembler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricLineAssemblerTest {

    @Test
    fun `left secondary word gap after main split does not complete the row`() {
        val source = RichLyricLine(
            begin = 1_000, end = 2_800, text = "主行左半",
            secondary = "伴唱",
            secondaryWords = listOf(
                LyricWord(begin = 1_000, end = 2_200, text = "伴"),
                LyricWord(begin = 3_300, end = 4_600, text = "唱"),
            ),
        )

        for (textUnitProgress in listOf(false, true)) {
            val assembler = LyricLineAssembler(secondaryTextUnitProgress = textUnitProgress)
            val row = assembler.buildSecondary(source).line.normalize().createModel()
            assertNull(row.wordTimingNavigator.first(3_000))
            assertTrue("a word gap must not meet the renderer's row-end condition", 3_000 < row.end)
            assertEquals(4_600L, row.end)
            assertEquals(3_600L, row.duration)
            assertEquals("唱", row.wordTimingNavigator.first(3_500)?.text)
            assertEquals(2_800L, assembler.buildMain(source).line.end)
            assertEquals(2_800L, source.end)
        }
    }

    @Test
    fun `secondary starting after the main left half retains its own start and end`() {
        val source = RichLyricLine(
            begin = 1_000, end = 2_800, text = "主行左半",
            secondary = "伴唱",
            secondaryWords = listOf(LyricWord(begin = 3_500, end = 5_000, text = "伴唱")),
        )
        val result = LyricLineAssembler().buildSecondary(source)
        val row = result.line.normalize().createModel()

        assertTrue(result.alwaysShow)
        assertFalse(result.isScrollOnly)
        assertEquals(3_500L, row.begin)
        assertEquals(5_000L, row.end)
        assertEquals(1_500L, row.duration)
        assertNull(row.wordTimingNavigator.first(3_000))
        assertTrue(3_000 < row.begin && 3_000 < row.end)
    }

    @Test
    fun `right secondary can begin before the main right half without resetting in a gap`() {
        val source = RichLyricLine(
            begin = 2_800, end = 7_000, text = "主行右半",
            secondary = "伴唱",
            secondaryWords = listOf(
                LyricWord(begin = 2_000, end = 2_400, text = "伴"),
                LyricWord(begin = 4_000, end = 4_800, text = "唱"),
            ),
        )
        val row = LyricLineAssembler().buildSecondary(source).line.normalize().createModel()

        assertEquals(2_000L, row.begin)
        assertEquals(4_800L, row.end)
        assertEquals(2_800L, row.duration)
        assertNull(row.wordTimingNavigator.first(2_600))
        assertTrue(2_600 > row.begin && 2_600 < row.end)
        assertEquals(listOf(2_000L, 4_000L), row.words.map { it.begin })
        assertEquals(listOf(2_400L, 4_800L), row.words.map { it.end })
    }

    @Test
    fun `secondary bounds include overlapping words ending after the last word`() {
        val row = LyricLineAssembler().buildSecondary(
            RichLyricLine(
                begin = 1_000, end = 2_800, text = "主行左半",
                secondary = "伴唱",
                secondaryWords = listOf(
                    LyricWord(begin = 1_500, end = 5_000, text = "伴"),
                    LyricWord(begin = 3_000, end = 4_000, text = "唱"),
                ),
            ),
        ).line

        assertEquals(1_500L, row.begin)
        assertEquals(5_000L, row.end)
        assertEquals(3_500L, row.duration)
    }

    @Test
    fun `timed translation uses its own bounds when selected as the secondary row`() {
        val source = RichLyricLine(
            begin = 1_000, end = 2_800, text = "Main",
            translation = "翻译",
            translationWords = listOf(
                LyricWord(begin = 1_200, end = 2_000, text = "翻"),
                LyricWord(begin = 3_400, end = 5_000, text = "译"),
            ),
        )
        val row = LyricLineAssembler(
            displayMode = RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_TRANSLATION,
        ).buildSecondary(source).line

        assertEquals(1_200L, row.begin)
        assertEquals(5_000L, row.end)
        assertEquals(3_800L, row.duration)
        assertEquals(source.translationWords, row.words)
    }

    @Test
    fun `untimed secondary translation and pronunciation keep the separated half windows`() {
        for ((begin, end) in listOf(1_000L to 2_800L, 2_800L to 7_000L)) {
            for (content in listOf("secondary", "translation", "roma")) {
                val row = LyricLineAssembler(
                    displayMode = RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_TRANSLATION,
                    fallback = true,
                    secondaryTextUnitProgress = true,
                ).buildSecondary(
                    RichLyricLine(
                        begin = begin, end = end, text = "Main",
                        secondary = "伴唱".takeIf { content == "secondary" },
                        translation = "翻译".takeIf { content == "translation" },
                        roma = "かな".takeIf { content == "roma" },
                    ),
                ).line

                assertEquals(begin, row.begin)
                assertEquals(end, row.end)
                assertEquals(end - begin, row.duration)
                assertEquals(begin, row.words.orEmpty().first().begin)
                assertEquals(end, row.words.orEmpty().last().end)
            }
        }
    }

    @Test
    fun `next line preview remains untimed even if secondary words are supplied`() {
        val result = LyricLineAssembler(secondaryTextUnitProgress = true).buildSecondary(
            RichLyricLine(
                begin = 1_000, end = 2_800, text = "Current",
                secondary = "Next",
                secondaryWords = listOf(LyricWord(begin = 3_000, end = 5_000, text = "Next")),
                metadata = lyricMetadataOf(METADATA_NEXT_LINE_PREVIEW to "true"),
            ),
        )

        assertTrue(result.isNextLinePreview)
        assertTrue(result.line.words.isNullOrEmpty())
        assertEquals(1_000L, result.line.begin)
        assertEquals(2_800L, result.line.end)
    }

    @Test
    fun `text unit progress keeps English translation as complete words`() {
        val result = LyricLineAssembler(
            displayMode = com.juren233.hyperlyricsenhanced.common.RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_TRANSLATION,
            secondaryTextUnitProgress = true,
        ).buildSecondary(
            RichLyricLine(
                begin = 1_000,
                end = 4_000,
                text = "Main",
                translation = "Hello, brave world!",
            )
        )

        val words = result.line.normalize().words.orEmpty()
        assertEquals(listOf("Hello, ", "brave ", "world!"), words.map { it.text })
        assertEquals(listOf(1_000L, 2_000L, 3_000L), words.map { it.begin })
        assertEquals(listOf(2_000L, 3_000L, 4_000L), words.map { it.end })
        assertTrue(result.isScrollOnly)
    }

    @Test
    fun `text unit progress preserves source timing while splitting pronunciation glyphs`() {
        val result = LyricLineAssembler(
            displayMode = com.juren233.hyperlyricsenhanced.common.RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_PRONUNCIATION,
            secondaryTextUnitProgress = true,
        ).buildSecondary(
            RichLyricLine(
                begin = 2_000,
                end = 4_000,
                text = "Main",
                roma = "かな",
            )
        )

        val words = result.line.normalize().words.orEmpty()
        assertEquals(listOf("か", "な"), words.map { it.text })
        assertEquals(2_000L, words.first().begin)
        assertEquals(4_000L, words.last().end)
    }

    @Test
    fun `text unit progress keeps Latin words intact in mixed translation`() {
        val result = LyricLineAssembler(
            displayMode = com.juren233.hyperlyricsenhanced.common.RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_TRANSLATION,
            secondaryTextUnitProgress = true,
        ).buildSecondary(
            RichLyricLine(
                begin = 1_000,
                end = 4_000,
                text = "Main",
                translation = "我 love 你",
            )
        )

        val words = result.line.normalize().words.orEmpty()
        assertEquals(listOf("我", " love ", "你"), words.map { it.text })
        assertEquals("我 love 你", words.joinToString("") { it.text.orEmpty() })
    }

    @Test
    fun `keeps delayed secondary vocals visible with their original timing`() {
        val source = RichLyricLine(
            begin = 1000,
            end = 8000,
            text = "Main lyric",
            secondary = "Yeah",
            secondaryWords = listOf(
                LyricWord(begin = 6500, end = 7200, text = "Yeah")
            )
        )

        val result = LyricLineAssembler().buildSecondary(source)

        assertTrue(result.alwaysShow)
        assertEquals("Yeah", result.line.text)
        assertEquals(6500L, result.line.words.orEmpty().single().begin)
        assertEquals(7200L, result.line.words.orEmpty().single().end)
    }

    @Test
    fun `keeps an empty secondary line hidden`() {
        val result = LyricLineAssembler().buildSecondary(
            RichLyricLine(begin = 1000, end = 8000, text = "Main lyric")
        )

        assertFalse(result.alwaysShow)
    }

    @Test
    fun `uses the next lyric direction for a next line preview`() {
        val result = LyricLineAssembler().buildSecondary(
            RichLyricLine(
                text = "Current",
                secondary = "Next",
                isAlignedRight = false,
                metadata = lyricMetadataOf(
                    METADATA_NEXT_LINE_PREVIEW to "true",
                    METADATA_NEXT_LINE_PREVIEW_ALIGNED_RIGHT to "true"
                )
            )
        )

        assertTrue(result.isNextLinePreview)
        assertTrue(result.line.isAlignedRight)
    }

    @Test
    fun `uses the concurrent lyric direction for a simultaneous duet secondary line`() {
        val result = LyricLineAssembler().buildSecondary(
            RichLyricLine(
                text = "Left duet",
                secondary = "Right duet",
                isAlignedRight = false,
                metadata = lyricMetadataOf(
                    LyricMetadataKeys.CONCURRENT_SECONDARY_ALIGNED_RIGHT to "true"
                )
            )
        )

        assertTrue(result.alwaysShow)
        assertTrue(result.line.isAlignedRight)
    }

    @Test
    fun `promotes an existing preview even when the new line has other secondary content`() {
        assertTrue(
            shouldPromoteNextLinePreview(
                wasPreview = true,
                currentMainText = "Current",
                previewText = "Next",
                nextMainText = "Next",
                lineAdvanced = true
            )
        )
        assertFalse(
            shouldPromoteNextLinePreview(
                wasPreview = true,
                currentMainText = "Current",
                previewText = "Different",
                nextMainText = "Next",
                lineAdvanced = true
            )
        )
    }

    @Test
    fun `identical consecutive lyrics still promote when the timeline advances`() {
        val previous = RichLyricLine(begin = 1_000, end = 2_000, text = "Again")
        val target = RichLyricLine(begin = 2_000, end = 3_000, text = "Again")

        assertTrue(hasLyricLineAdvanced(previous, target))
        assertTrue(
            shouldPromoteNextLinePreview(
                wasPreview = true,
                currentMainText = "Again",
                previewText = "Again",
                nextMainText = "Again",
                lineAdvanced = hasLyricLineAdvanced(previous, target)
            )
        )
    }

    @Test
    fun `same lyric refresh does not trigger preview promotion`() {
        val previous = RichLyricLine(begin = 1_000, end = 2_000, text = "Again")
        val target = RichLyricLine(begin = 1_000, end = 2_000, text = "Again")

        assertFalse(hasLyricLineAdvanced(previous, target))
        assertFalse(
            shouldPromoteNextLinePreview(
                wasPreview = true,
                currentMainText = "Again",
                previewText = "Again",
                nextMainText = "Again",
                lineAdvanced = hasLyricLineAdvanced(previous, target)
            )
        )
    }

    @Test
    fun `interlude indicator uses outer transition instead of preview promotion`() {
        assertFalse(
            canAnimateNextLinePromotion(
                wasPreview = true,
                currentMainText = "Current lyric",
                previewText = "Next lyric",
                nextMainText = "•••",
                lineAdvanced = true,
                attached = true,
                mainHeight = 40,
                secondaryHeight = 24
            )
        )
    }

    @Test
    fun `matching laid out preview uses internal promotion`() {
        assertTrue(
            canAnimateNextLinePromotion(
                wasPreview = true,
                currentMainText = "•••",
                previewText = "Next lyric",
                nextMainText = "Next lyric",
                lineAdvanced = true,
                attached = true,
                mainHeight = 40,
                secondaryHeight = 24
            )
        )
    }

    @Test
    fun `unmeasured preview falls back to outer transition`() {
        assertFalse(
            canAnimateNextLinePromotion(
                wasPreview = true,
                currentMainText = "Current lyric",
                previewText = "Next lyric",
                nextMainText = "Next lyric",
                lineAdvanced = true,
                attached = true,
                mainHeight = 0,
                secondaryHeight = 0
            )
        )
    }

    @Test
    fun `assembler respects displayMode and fallback behavior`() {
        val lineWithBoth = RichLyricLine(
            text = "Main",
            translation = "Translation",
            roma = "Roma"
        )
        val lineWithRomaOnly = RichLyricLine(
            text = "Main",
            translation = null,
            roma = "Roma"
        )
        val lineWithTransOnly = RichLyricLine(
            text = "Main",
            translation = "Translation",
            roma = null
        )

        // Translation mode, fallback = false
        val transNoFallback = LyricLineAssembler(
            displayMode = com.juren233.hyperlyricsenhanced.common.RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_TRANSLATION,
            fallback = false
        )
        assertEquals("Translation", transNoFallback.buildSecondary(lineWithBoth).line.text)
        assertFalse(transNoFallback.buildSecondary(lineWithRomaOnly).alwaysShow)

        // Translation mode, fallback = true
        val transWithFallback = LyricLineAssembler(
            displayMode = com.juren233.hyperlyricsenhanced.common.RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_TRANSLATION,
            fallback = true
        )
        assertEquals("Translation", transWithFallback.buildSecondary(lineWithBoth).line.text)
        assertEquals("Roma", transWithFallback.buildSecondary(lineWithRomaOnly).line.text)

        // Pronunciation mode, fallback = false
        val romaNoFallback = LyricLineAssembler(
            displayMode = com.juren233.hyperlyricsenhanced.common.RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_PRONUNCIATION,
            fallback = false
        )
        assertEquals("Roma", romaNoFallback.buildSecondary(lineWithBoth).line.text)
        assertFalse(romaNoFallback.buildSecondary(lineWithTransOnly).alwaysShow)

        // Pronunciation mode, fallback = true
        val romaWithFallback = LyricLineAssembler(
            displayMode = com.juren233.hyperlyricsenhanced.common.RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_PRONUNCIATION,
            fallback = true
        )
        assertEquals("Roma", romaWithFallback.buildSecondary(lineWithBoth).line.text)
        assertEquals("Translation", romaWithFallback.buildSecondary(lineWithTransOnly).line.text)

        // Off mode
        val offAssembler = LyricLineAssembler(
            displayMode = com.juren233.hyperlyricsenhanced.common.RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_OFF,
            fallback = true
        )
        assertFalse(offAssembler.buildSecondary(lineWithBoth).alwaysShow)
    }
    @Test
    fun `superlyric shaped row keeps both translation and roma behind the display switch`() {
        // superlyric 适配层产出的形态：正文 + 翻译 + 罗马音，绝无 secondary。
        val superLyricRow = RichLyricLine(
            begin = 1_000, end = 3_000, text = "Hello",
            translation = "你好",
            roma = "ni hao",
        )
        val off = LyricLineAssembler(
            displayMode = RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_OFF,
            hideSecondaryContent = true,
        )
        val offResult = off.buildSecondary(superLyricRow)
        assertFalse("关闭档第二行必须为空", offResult.alwaysShow)
        assertNull(offResult.line.text)

        val pronunciation = LyricLineAssembler(
            displayMode = RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_PRONUNCIATION,
            hideSecondaryContent = false,
        )
        assertEquals("ni hao", pronunciation.buildSecondary(superLyricRow).line.text)

        val translation = LyricLineAssembler(
            displayMode = RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_TRANSLATION,
            hideSecondaryContent = false,
        )
        assertEquals("你好", translation.buildSecondary(superLyricRow).line.text)

        // 对唱 secondary 是歌词本体，不受翻译/发音开关控制——因此开关闸门必须留在
        // superlyric 适配层（不写入 secondary），不能加在这个分支上。
        val duetRow = RichLyricLine(
            begin = 1_000, end = 3_000, text = "Main",
            secondary = "Duet",
        )
        assertTrue(off.buildSecondary(duetRow).alwaysShow)
    }

    @Test
    fun `new timeline line preempts a running preview promotion`() {
        val promoted = RichLyricLine(begin = 1_000, end = 1_180, text = "Second")
        val incoming = RichLyricLine(begin = 1_180, end = 1_360, text = "Third")

        assertTrue(
            shouldFinishRunningPromotionBeforeApplying(
                promotionRunning = true,
                promotedLine = promoted,
                incomingLine = incoming,
            )
        )
    }

    @Test
    fun `same timeline line refresh does not preempt promotion`() {
        val promoted = RichLyricLine(begin = 1_000, end = 2_000, text = "Second")
        val refreshed = RichLyricLine(begin = 1_000, end = 2_000, text = "Second updated")

        assertFalse(
            shouldFinishRunningPromotionBeforeApplying(
                promotionRunning = true,
                promotedLine = promoted,
                incomingLine = refreshed,
            )
        )
        assertFalse(
            shouldFinishRunningPromotionBeforeApplying(
                promotionRunning = false,
                promotedLine = promoted,
                incomingLine = RichLyricLine(begin = 2_000, end = 3_000, text = "Third"),
            )
        )
    }

    @Test
    fun `two-line song metadata with zero timing stays plain text without generated words under text unit progress`() {
        val metadataLine = IslandSlotContentAssembler.buildMetadataLine(
            mode = 5,
            songName = "Song Title",
            artistName = "Artist Name",
            albumName = "Album Name",
        )!!
        val assembler = LyricLineAssembler(
            displayMode = RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_TRANSLATION,
            fallback = true,
            hideSecondaryContent = false,
            enableRelativeProgress = true,
            enableRelativeHighlight = false,
            secondaryTextUnitProgress = true,
        )

        val main = assembler.buildMain(metadataLine)
        val secondary = assembler.buildSecondary(metadataLine)

        assertTrue(main.line.words.isNullOrEmpty())
        assertFalse(main.isScrollOnly)
        assertTrue(secondary.alwaysShow)
        assertEquals("Artist Name", secondary.line.text)
        assertTrue("歌曲信息第二行不得生成逐字词表", secondary.line.words.isNullOrEmpty())
        assertFalse("歌曲信息第二行 generated 必须为 false（isScrollOnly=false）", secondary.isScrollOnly)
        assertTrue(secondary.line.createModel().isPlainText)
    }

    @Test
    fun `relative word builders skip word generation when timing window is invalid`() {
        val builder = RelativeWordBuilder()
        val invalidLines = listOf(
            RichLyricLine(begin = 0, end = 0, text = "Zero window", secondary = "Zero secondary"),
            RichLyricLine(begin = 1_000, end = 1_000, text = "Zero span", secondary = "Zero span"),
            RichLyricLine(begin = 2_000, end = 1_000, text = "Reversed", secondary = "Reversed"),
            RichLyricLine(begin = -1, end = 1_000, text = "Negative begin", secondary = "Negative begin"),
        )
        for (line in invalidLines) {
            assertNull(builder.build(line, line.text, null))
            assertNull(builder.buildByTextUnit(line, line.secondary, null))
            val existing = emptyList<LyricWord>()
            assertEquals(existing, builder.build(line, line.text, existing))
            assertEquals(existing, builder.buildByTextUnit(line, line.secondary, existing))
        }

        val untimedRoma = RichLyricLine(begin = 0, end = 0, text = "Main", roma = "ka na")
        val romaResult = LyricLineAssembler(
            displayMode = RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_PRONUNCIATION,
            enableRelativeHighlight = false,
            secondaryTextUnitProgress = true,
        ).buildSecondary(untimedRoma)
        assertNull(romaResult.line.words)
        assertFalse(romaResult.isScrollOnly)
    }

    @Test
    fun `static content metadata forces plain text even with valid timings or words`() {
        val staticLine = RichLyricLine(
            begin = 1_000,
            end = 5_000,
            text = "Static main",
            words = listOf(LyricWord(begin = 1_000, end = 5_000, text = "Static main")),
            secondary = "Static secondary",
            secondaryWords = listOf(LyricWord(begin = 1_000, end = 5_000, text = "Static secondary")),
            metadata = lyricMetadataOf(METADATA_STATIC_CONTENT to "true"),
        )
        val assembler = LyricLineAssembler(
            enableRelativeProgress = true,
            enableRelativeHighlight = false,
            secondaryTextUnitProgress = true,
        )

        val main = assembler.buildMain(staticLine)
        val secondary = assembler.buildSecondary(staticLine)

        assertTrue(main.line.words.isNullOrEmpty())
        assertFalse(main.isScrollOnly)
        assertTrue(main.line.createModel().isPlainText)
        assertTrue(secondary.line.words.isNullOrEmpty())
        assertFalse(secondary.isScrollOnly)
        assertTrue(secondary.line.createModel().isPlainText)
        assertTrue(
            LyricLine(
                begin = 1_000,
                end = 5_000,
                text = "Direct",
                words = listOf(LyricWord(begin = 1_000, end = 5_000, text = "Direct")),
                metadata = lyricMetadataOf(METADATA_STATIC_CONTENT to "true"),
            ).createModel().isPlainText,
        )
    }

    @Test
    fun `buildByTextUnit keeps duration fallback window for untimed translation while rejecting zero duration`() {
        val builder = RelativeWordBuilder()
        val durationOnlyTranslation = RichLyricLine(
            begin = 1_000,
            end = 0,
            duration = 2_000,
            text = "Main",
            translation = "你好世界",
        )
        val builtUnits = builder.buildByTextUnit(durationOnlyTranslation, durationOnlyTranslation.translation, null)
        assertEquals(listOf("你", "好", "世", "界"), builtUnits?.map { it.text })
        assertEquals(1_000L, builtUnits?.first()?.begin)
        assertEquals(3_000L, builtUnits?.last()?.end)
        assertEquals(listOf(1_000L to 1_500L, 1_500L to 2_000L, 2_000L to 2_500L, 2_500L to 3_000L), builtUnits?.map { it.begin to it.end })

        val assembler = LyricLineAssembler(
            displayMode = RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_TRANSLATION,
            enableRelativeHighlight = false,
            secondaryTextUnitProgress = true,
        )
        val translationResult = assembler.buildSecondary(durationOnlyTranslation)
        assertEquals(1_000L, translationResult.line.words?.first()?.begin)
        assertEquals(3_000L, translationResult.line.words?.last()?.end)
        assertTrue(translationResult.isScrollOnly)

        val zeroTranslation = RichLyricLine(
            begin = 0,
            end = 0,
            duration = 0,
            text = "Main",
            translation = "你好世界",
        )
        assertNull(builder.buildByTextUnit(zeroTranslation, zeroTranslation.translation, null))
        val zeroResult = assembler.buildSecondary(zeroTranslation)
        assertNull(zeroResult.line.words)
        assertFalse(zeroResult.isScrollOnly)
    }

}
