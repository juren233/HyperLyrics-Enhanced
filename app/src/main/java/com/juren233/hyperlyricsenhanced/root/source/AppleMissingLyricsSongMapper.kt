/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.source

import com.juren233.hyperlyricsenhanced.common.lyric.LyricMetadataKeys
import com.juren233.hyperlyricsenhanced.common.lyric.AppleMissingLyricsSourceInfo
import com.juren233.hyperlyricsenhanced.common.lyric.AppleMissingLyricsSourceMetadata
import com.juren233.hyperlyricsenhanced.common.lyric.OnlineTranslationContentPolicy
import com.juren233.hyperlyricsenhanced.lyric.model.LyricWord
import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.model.Song
import com.juren233.hyperlyricsenhanced.lyric.model.lyricMetadataOf
import com.juren233.hyperlyricsenhanced.lyric.LrcLine
import com.juren233.hyperlyricsenhanced.online.isWordTimedOnlineLyrics
import com.juren233.hyperlyricsenhanced.online.model.LyricsLine
import com.juren233.hyperlyricsenhanced.online.model.Source

/**
 * 把三方在线源命中结果映射为「无歌词歌曲补充」回传载荷。
 * 逐字时间轴优先保留（[LyricsLine.words]），无逐字信息时行级文本仍可回退显示。
 */
internal object AppleMissingLyricsSongMapper {
    private const val DEFAULT_LAST_LINE_DURATION_MS = 5_000L

    fun map(baseSong: Song, lines: List<LyricsLine>): Song? {
        return map(
            baseSong = baseSong,
            wordLines = lines,
            lrcLines = null,
            sourceInfo = null,
        )
    }

    fun map(
        baseSong: Song,
        wordLines: List<LyricsLine>?,
        lrcLines: List<LrcLine>?,
        sourceInfo: AppleMissingLyricsSourceInfo?,
        rawAppleTtml: String? = null,
        sourceLyricId: String? = null,
        sourceLyricSha256: String? = null,
    ): Song? {
        val inputLines = wordLines.orEmpty()
        val fetchedTranslationLines = lrcLines.orEmpty()
        val preserveSourceWhitespace = Source.isTtmlCatalogName(sourceInfo?.selectedSource)
        val previousTranslationLines = baseSong.lyrics.orEmpty()
        val filteredWordLines = inputLines
            .asSequence()
            .filter { line ->
                line.start >= 0L &&
                    line.words.joinToString("") { it.text }.trim().isNotEmpty()
            }
            .sortedBy(LyricsLine::start)
            .toList()
        val wordStarts = filteredWordLines.map(LyricsLine::start).distinct()
        val sharedWordStart = wordStarts.singleOrNull()
        val filteredWordTimed = isWordTimedOnlineLyrics(filteredWordLines)
        val appleNativeUntimed = baseSong.metadata
            ?.getString(LyricMetadataKeys.APPLE_NATIVE_LYRICS_UNTIMED)
            ?.toBoolean() == true
        val allWordEndsSame = filteredWordLines.map { it.end }.distinct().size == 1
        val preserveUntimedWordMultiLine = !preserveSourceWhitespace &&
            !filteredWordTimed &&
            filteredWordLines.size >= 2 &&
            wordStarts.size == 1 &&
            sharedWordStart != null &&
            (
                sharedWordStart == 0L ||
                    (baseSong.duration > 0L && sharedWordStart >= baseSong.duration) ||
                    (filteredWordLines.size >= 3 && allWordEndsSame) ||
                    appleNativeUntimed
                )
        val normalizedLines = if (preserveSourceWhitespace || preserveUntimedWordMultiLine) {
            filteredWordLines
        } else {
            // Distinct TTML paragraphs may start together and carry different voices.
            filteredWordLines.distinctBy(LyricsLine::start)
        }
        val wordTimed = isWordTimedOnlineLyrics(normalizedLines)
        val richLines = if (normalizedLines.isNotEmpty()) {
            val singleUntimedPlain = normalizedLines.size == 1 &&
                !wordTimed &&
                normalizedLines.single().start == 0L &&
                normalizedLines.single().end <= normalizedLines.single().start &&
                normalizedLines.single().words.none { it.end > it.start }
            normalizedLines.mapIndexed { index, line ->
                val words = line.words.map { word ->
                    LyricWord(
                        begin = word.start,
                        end = word.end,
                        text = word.text,
                    )
                }
                val joinedWordText = words.joinToString("") { it.text.orEmpty() }
                val sourceLineText = fetchedTranslationLines
                    .firstOrNull {
                        it.startTimeMs == line.start &&
                            (!preserveSourceWhitespace || it.content == joinedWordText)
                    }
                    ?.content
                    ?.takeIf(String::isNotBlank)
                val text = (sourceLineText ?: joinedWordText).let { value ->
                    if (preserveSourceWhitespace) value else value.trim()
                }
                val nextStart = normalizedLines
                    .getOrNull(index + 1)
                    ?.start
                    ?.takeIf { it > line.start }
                val explicitEnd = listOfNotNull(
                    line.end.takeIf { it > line.start },
                    words.maxOfOrNull(LyricWord::end)?.takeIf { it > line.start },
                    line.secondaryWords.maxOfOrNull { it.end }?.takeIf { it > line.start },
                ).maxOrNull()
                val end = when {
                    preserveSourceWhitespace -> explicitEnd
                    preserveUntimedWordMultiLine -> explicitEnd ?: line.start
                    singleUntimedPlain -> line.start
                    nextStart != null -> explicitEnd?.coerceAtMost(nextStart)
                    wordTimed -> explicitEnd
                    else -> null
                } ?: nextStart
                    ?: baseSong.duration.takeIf { it > line.start }
                    ?: explicitEnd
                    ?: (line.start + DEFAULT_LAST_LINE_DURATION_MS)
                RichLyricLine(
                    begin = line.start,
                    end = end,
                    duration = end - line.start,
                    text = text,
                    words = words,
                    secondary = line.secondaryWords.joinToString("") { it.text }
                        .takeIf(String::isNotBlank),
                    secondaryWords = line.secondaryWords.takeIf { it.isNotEmpty() }?.map { word ->
                        LyricWord(begin = word.start, end = word.end, text = word.text)
                    },
                    translation = findTranslation(
                        startTimeMs = line.start,
                        text = text,
                        fetchedLines = fetchedTranslationLines,
                        previousLines = previousTranslationLines,
                        matchTextAtSameTime = preserveSourceWhitespace,
                    ),
                )
            }
        } else {
            val filteredLrcLines = lrcLines.orEmpty()
                .asSequence()
                .filter { it.startTimeMs >= 0L && it.content.trim().isNotEmpty() }
                .sortedBy(LrcLine::startTimeMs)
                .toList()
            val lrcStarts = filteredLrcLines.map(LrcLine::startTimeMs).distinct()
            val sharedLrcStart = lrcStarts.singleOrNull()
            val allLrcEndsSame = filteredLrcLines.map { it.endTimeMs }.distinct().size == 1
            val preserveUntimedLrcMultiLine = filteredLrcLines.size >= 2 &&
                lrcStarts.size == 1 &&
                sharedLrcStart != null &&
                (
                    sharedLrcStart == 0L ||
                        (baseSong.duration > 0L && sharedLrcStart >= baseSong.duration) ||
                        (filteredLrcLines.size >= 3 && allLrcEndsSame) ||
                        appleNativeUntimed
                    )
            val normalizedLrcLines = if (preserveUntimedLrcMultiLine) {
                filteredLrcLines
            } else {
                filteredLrcLines.distinctBy(LrcLine::startTimeMs)
            }
            val singleUntimedPlainLrc = normalizedLrcLines.size == 1 &&
                normalizedLrcLines.single().startTimeMs == 0L &&
                normalizedLrcLines.single().endTimeMs == null
            normalizedLrcLines.mapIndexed { index, line ->
                val nextStart = normalizedLrcLines
                    .getOrNull(index + 1)
                    ?.startTimeMs
                    ?.takeIf { it > line.startTimeMs }
                val sourceEnd = line.endTimeMs?.takeIf { it > line.startTimeMs }
                val end = when {
                    preserveUntimedLrcMultiLine -> sourceEnd ?: line.startTimeMs
                    singleUntimedPlainLrc -> line.startTimeMs
                    nextStart != null -> sourceEnd?.coerceAtMost(nextStart) ?: nextStart
                    else -> baseSong.duration.takeIf { it > line.startTimeMs }
                        ?: sourceEnd
                        ?: (line.startTimeMs + DEFAULT_LAST_LINE_DURATION_MS)
                }
                RichLyricLine(
                    begin = line.startTimeMs,
                    end = end,
                    duration = end - line.startTimeMs,
                    text = if (preserveSourceWhitespace) line.content else line.content.trim(),
                    words = emptyList(),
                    translation = line.translation?.trim()?.takeIf(String::isNotEmpty)
                        ?: findTranslation(
                            startTimeMs = line.startTimeMs,
                            text = line.content,
                            fetchedLines = fetchedTranslationLines,
                            previousLines = previousTranslationLines,
                        ),
                )
            }
        }
        if (richLines.isEmpty()) return null

        val ttmlSourceMetadataKeys = setOf(
            LyricMetadataKeys.TTML_SOURCE_RAW,
            LyricMetadataKeys.TTML_SOURCE_LYRIC_ID,
            LyricMetadataKeys.TTML_SOURCE_SHA256,
        )
        val metadataPairs = buildList<Pair<String, String?>> {
            addAll(baseSong.metadata.orEmpty().entries
                .filterNot { it.key in ttmlSourceMetadataKeys }
                .map { it.key to it.value })
            add(LyricMetadataKeys.APPLE_MISSING_LYRICS_SUPPLEMENT to "true")
            sourceInfo?.selectedSource?.let {
                add(LyricMetadataKeys.APPLE_MISSING_LYRICS_SOURCE to it)
            }
            sourceInfo?.statuses?.let {
                AppleMissingLyricsSourceMetadata.encodeStatuses(it)?.let { encoded ->
                    add(LyricMetadataKeys.APPLE_MISSING_LYRICS_SOURCE_STATUSES to encoded)
                }
            }
            if (Source.isTtmlCatalogName(sourceInfo?.selectedSource) && !rawAppleTtml.isNullOrEmpty()) {
                add(LyricMetadataKeys.TTML_SOURCE_RAW to rawAppleTtml)
                sourceLyricId?.takeIf(String::isNotBlank)?.let {
                    add(LyricMetadataKeys.TTML_SOURCE_LYRIC_ID to it)
                }
                sourceLyricSha256?.takeIf(String::isNotBlank)?.let {
                    add(LyricMetadataKeys.TTML_SOURCE_SHA256 to it.lowercase())
                }
            }
        }
        return baseSong.copy(
            duration = baseSong.duration.takeIf { it > 0L } ?: richLines.last().end,
            metadata = lyricMetadataOf(*metadataPairs.toTypedArray()),
            lyrics = richLines,
        )
    }

    private fun findTranslation(
        startTimeMs: Long,
        text: String?,
        fetchedLines: List<LrcLine>,
        previousLines: List<com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine>,
        matchTextAtSameTime: Boolean = false,
    ): String? {
        fun meaningful(value: String?): String? = value
            ?.trim()
            ?.takeIf(OnlineTranslationContentPolicy::isMeaningful)

        val normalizedText = normalizeText(text)
        val fetched = fetchedLines.firstOrNull {
            it.startTimeMs == startTimeMs && (!matchTextAtSameTime || normalizeText(it.content) == normalizedText)
        }
            ?.let { meaningful(it.translation) }
            ?: fetchedLines
                .asSequence()
                .filter { normalizeText(it.content) == normalizedText }
                .minByOrNull { kotlin.math.abs(it.startTimeMs - startTimeMs) }
                ?.let { meaningful(it.translation) }
        if (fetched != null) return fetched

        return previousLines
            .asSequence()
            .filter { normalizeText(it.text) == normalizedText }
            .minByOrNull { kotlin.math.abs(it.begin - startTimeMs) }
            ?.let { meaningful(it.translation) }
    }

    private fun normalizeText(text: String?): String = text.orEmpty()
        .replace(Regex("\\s+"), " ")
        .trim()
}
