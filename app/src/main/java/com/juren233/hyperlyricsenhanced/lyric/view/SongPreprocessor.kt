/*
 * Copyright 2026 Proify, Tomakino, juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.lyric.view

import com.juren233.hyperlyricsenhanced.common.lyric.LyricMetadataKeys
import com.juren233.hyperlyricsenhanced.common.lyric.LyricWordsMetadataCodec
import com.juren233.hyperlyricsenhanced.lyric.model.LyricWord
import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.model.Song
import com.juren233.hyperlyricsenhanced.lyric.model.interfaces.IRichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.model.lyricMetadataOf

internal class SongPreprocessor(
    private val placeholder: TitleSlot,
    private val mergeOverlappingLyrics: Boolean = true
) {

    companion object {
        internal const val KEY_TITLE_LINE = "TitleLine"
        private const val MIN_OVERLAP_GROUP_MS = 100L
    }

    fun prepare(song: Song): List<TimedLine> {
        val rawLyrics = song.lyrics.orEmpty()
        val untimed = UntimedLyricPolicy.isUntimedLyrics(
            lines = rawLyrics,
            appleNativeUntimed = song.metadata
                ?.getString(LyricMetadataKeys.APPLE_NATIVE_LYRICS_UNTIMED)
                ?.toBoolean() == true,
        )
        val filled = fillGap(song)
        val grouped = if (mergeOverlappingLyrics && !untimed) {
            groupOverlappingLyrics(filled.lyrics.orEmpty())
        } else {
            filled.lyrics.orEmpty()
        }
        val preparedLyrics = normalizeStretchedWordTimedEnds(grouped)
        val lines = mutableListOf<TimedLine>()
        var prev: TimedLine? = null
        preparedLyrics.forEach { lyric ->
            val tl = TimedLine(lyric).also {
                it.previous = prev
                prev?.next = it
            }
            lines.add(tl)
            prev = tl
        }
        return lines
    }

    /**
     * 部分第三方/自定义歌词源会把行尾时间拉长到下一句起点（或未填 end），即使逐字时间轴
     * 早已结束，从而遮蔽 7s 以上间奏。仅在 end 缺失或贴近下一句起点且逐字结束后存在有效
     * 间奏空档时按逐字实际尾时收口，避免影响普通连续歌词与重叠对唱分组。
     */
    private fun normalizeStretchedWordTimedEnds(
        lyrics: List<IRichLyricLine>,
    ): List<IRichLyricLine> {
        if (lyrics.isEmpty()) return lyrics
        return lyrics.mapIndexed { index, line ->
            if (line.isTitleLine() ||
                line.metadata?.getBoolean(LyricMetadataKeys.OVERLAPPING_LYRICS_GROUP) == true
            ) {
                return@mapIndexed line
            }
            val vocalEnd = resolveVocalEndMs(line) ?: return@mapIndexed line
            val nextLyricBegin = nextLyricBegin(lyrics, index)
            val missingEnd = line.end <= line.begin
            val stretchedAcrossInterlude = nextLyricBegin != null &&
                line.end >= nextLyricBegin - 1L &&
                nextLyricBegin - vocalEnd >= InterludeTracker.DEFAULT_MIN_GAP_MS
            if (!missingEnd && !stretchedAcrossInterlude) return@mapIndexed line
            val adjustedEnd = if (nextLyricBegin != null) {
                vocalEnd.coerceAtMost(nextLyricBegin)
            } else {
                vocalEnd
            }
            if (adjustedEnd <= line.begin || adjustedEnd == line.end) return@mapIndexed line
            RichLyricLine(
                begin = line.begin,
                end = adjustedEnd,
                duration = adjustedEnd - line.begin,
                isAlignedRight = line.isAlignedRight,
                metadata = line.metadata,
                text = line.text,
                words = line.words,
                secondary = line.secondary,
                secondaryWords = line.secondaryWords,
                translation = line.translation,
                translationWords = line.translationWords,
                roma = line.roma,
            )
        }
    }

    private fun resolveVocalEndMs(line: IRichLyricLine): Long? {
        if (!line.secondary.isNullOrBlank() && line.secondaryWords.isNullOrEmpty()) return null
        val words = line.words.orEmpty()
        val secondaryWords = line.secondaryWords.orEmpty()
        if (words.isEmpty() && secondaryWords.isEmpty()) return null
        var maxEnd = Long.MIN_VALUE
        for (word in words) {
            val end = effectiveWordEnd(word)
            if (end > word.begin && end > maxEnd) maxEnd = end
        }
        for (word in secondaryWords) {
            val end = effectiveWordEnd(word)
            if (end > word.begin && end > maxEnd) maxEnd = end
        }
        return maxEnd.takeIf { it > line.begin }
    }

    private fun effectiveWordEnd(word: LyricWord): Long = when {
        word.end > word.begin -> word.end
        word.duration > 0L -> word.begin + word.duration
        else -> word.end
    }

    private fun nextLyricBegin(lyrics: List<IRichLyricLine>, index: Int): Long? {
        val currentBegin = lyrics[index].begin
        for (i in index + 1 until lyrics.size) {
            val candidate = lyrics[i]
            if (candidate.isTitleLine()) continue
            if (candidate.text.isNullOrBlank() && candidate.secondary.isNullOrBlank()) continue
            return candidate.begin.takeIf { it > currentBegin }
        }
        return null
    }

    private fun groupOverlappingLyrics(
        lyrics: List<IRichLyricLine>
    ): List<IRichLyricLine> {
        if (lyrics.size < 2) return lyrics

        val grouped = mutableListOf<IRichLyricLine>()
        var index = 0
        while (index < lyrics.size) {
            val primary = lyrics[index]
            val secondary = lyrics.getOrNull(index + 1)
            if (secondary != null && canGroup(primary, secondary)) {
                grouped += mergeOverlappingLines(primary, secondary)
                index += 2
            } else {
                grouped += primary
                index += 1
            }
        }
        return grouped
    }

    private fun canGroup(
        primary: IRichLyricLine,
        secondary: IRichLyricLine
    ): Boolean {
        if (primary.isTitleLine() || secondary.isTitleLine()) return false
        val overlap = minOf(primary.end, secondary.end) -
            maxOf(primary.begin, secondary.begin)
        return overlap >= MIN_OVERLAP_GROUP_MS
    }

    private fun mergeOverlappingLines(
        primary: IRichLyricLine,
        secondary: IRichLyricLine
    ): IRichLyricLine {
        val groupEnd = maxOf(primary.end, secondary.end)
        val primaryBackingTranslation = primary.metadata?.getString(
            LyricMetadataKeys.BACKGROUND_VOCALS_TRANSLATION
        )
        val secondaryBackingTranslation = secondary.metadata?.getString(
            LyricMetadataKeys.BACKGROUND_VOCALS_TRANSLATION
        )
        val metadata = lyricMetadataOf(
            *(primary.metadata?.entries?.map { it.key to it.value } ?: emptyList())
                .toTypedArray(),
            LyricMetadataKeys.OVERLAPPING_LYRICS_GROUP to "true",
            LyricMetadataKeys.CONCURRENT_SECONDARY_ALIGNED_RIGHT to
                secondary.isAlignedRight.toString(),
            LyricMetadataKeys.BACKGROUND_VOCALS_TRANSLATION to secondary.translation,
            LyricMetadataKeys.OVERLAPPING_PRIMARY_BACKING to primary.secondary,
            LyricMetadataKeys.OVERLAPPING_PRIMARY_BACKING_TRANSLATION to
                primaryBackingTranslation,
            LyricMetadataKeys.OVERLAPPING_SECONDARY_TRANSLATION to
                secondary.translation,
            LyricMetadataKeys.OVERLAPPING_SECONDARY_BACKING to secondary.secondary,
            LyricMetadataKeys.OVERLAPPING_SECONDARY_BACKING_TRANSLATION to
                secondaryBackingTranslation,
            LyricMetadataKeys.OVERLAPPING_PRIMARY_BACKING_WORDS to
                LyricWordsMetadataCodec.encode(primary.secondaryWords),
            LyricMetadataKeys.OVERLAPPING_SECONDARY_BACKING_WORDS to
                LyricWordsMetadataCodec.encode(secondary.secondaryWords),
        )
        return RichLyricLine(
            begin = primary.begin,
            end = groupEnd,
            duration = groupEnd - primary.begin,
            isAlignedRight = primary.isAlignedRight,
            metadata = metadata,
            text = primary.text,
            words = primary.words.withFallbackTiming(primary),
            secondary = secondary.text,
            secondaryWords = secondary.words.withFallbackTiming(secondary),
            translation = primary.translation,
            translationWords = primary.translationWords,
            roma = primary.roma,
        )
    }

    private fun List<LyricWord>?.withFallbackTiming(
        line: IRichLyricLine
    ): List<LyricWord>? {
        if (!isNullOrEmpty() || line.text.isNullOrBlank()) return this
        return listOf(
            LyricWord(
                begin = line.begin,
                end = line.end,
                duration = line.duration,
                text = line.text,
            )
        )
    }

    private fun fillGap(song: Song): Song {
        val title = songTitle(song) ?: return song
        val lyrics = song.lyrics?.toMutableList() ?: mutableListOf()
        if (lyrics.isEmpty()) {
            val d = if (song.duration > 0) song.duration else Long.MAX_VALUE
            lyrics.add(titleLine(d, d, title))
        } else {
            val first = lyrics.first()
            if (first.begin > 0) {
                var end = first.begin
                if (end > 1) end--
                lyrics.add(0, titleLine(end, end, title))
            }
        }
        song.lyrics = lyrics
        return song
    }

    private fun titleLine(end: Long, duration: Long, text: String) =
        RichLyricLine(end = end, duration = duration, text = text).apply {
            metadata = lyricMetadataOf(KEY_TITLE_LINE to "true")
        }

    private fun songTitle(song: Song): String? {
        val name = song.name
        val artist = song.artist
        return when (placeholder) {
            TitleSlot.NONE -> null
            TitleSlot.NAME_ARTIST -> when {
                !name.isNullOrBlank() && !artist.isNullOrBlank() -> "$name - $artist"
                !name.isNullOrBlank() -> name
                else -> null
            }
            TitleSlot.NAME -> name?.takeIf { it.isNotBlank() }
        }
    }
}

internal class TimedLine(val line: IRichLyricLine) : IRichLyricLine by line {
    var previous: TimedLine? = null
    var next: TimedLine? = null
}
