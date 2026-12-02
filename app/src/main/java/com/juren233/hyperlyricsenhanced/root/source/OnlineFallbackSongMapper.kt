package com.juren233.hyperlyricsenhanced.root.source

import com.juren233.hyperlyricsenhanced.common.lyric.RomanizationPolicy
import com.juren233.hyperlyricsenhanced.common.lyric.OnlineTranslationContentPolicy
import com.juren233.hyperlyricsenhanced.lyric.LrcLine
import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.model.Song
import com.juren233.hyperlyricsenhanced.online.isWordTimedOnlineLyrics
import com.juren233.hyperlyricsenhanced.online.model.LyricsLine
import com.juren233.hyperlyricsenhanced.online.model.LyricsWord

internal object OnlineFallbackSongMapper {
    private const val DEFAULT_LAST_LINE_DURATION_MS = 5_000L

    fun map(
        baseSong: Song,
        lines: List<LrcLine>,
        sourceLines: List<LyricsLine>? = null,
    ): Song? {
        val normalizedLines = lines
            .asSequence()
            .filter { it.startTimeMs >= 0L && it.content.isNotBlank() }
            .sortedBy(LrcLine::startTimeMs)
            .distinctBy(LrcLine::startTimeMs)
            .toList()
        if (normalizedLines.isEmpty()) return null

        val normalizedSourceLines = sourceLines.orEmpty()
            .filter { it.start >= 0L && it.words.any { word -> word.text.isNotBlank() } }
        val wordTimed = isWordTimedOnlineLyrics(normalizedSourceLines)
        val sourceLineAt = normalizedSourceLines
            .groupBy(LyricsLine::start)
            .mapValues { it.value.first() }

        val richLines = normalizedLines.mapIndexed { index, line ->
            val nextStart = normalizedLines
                .getOrNull(index + 1)
                ?.startTimeMs
                ?.takeIf { it > line.startTimeMs }
            val sourceLine = sourceLineAt[line.startTimeMs]
            val explicitEnd = sourceLine?.let { candidate ->
                listOfNotNull(
                    candidate.end.takeIf { it > line.startTimeMs },
                    candidate.words.maxOfOrNull(LyricsWord::end)?.takeIf { it > line.startTimeMs },
                    candidate.secondaryWords.maxOfOrNull(LyricsWord::end)?.takeIf { it > line.startTimeMs },
                ).maxOrNull()
            }
            val end = when {
                nextStart != null -> explicitEnd?.coerceAtMost(nextStart)
                wordTimed -> explicitEnd
                else -> null
            } ?: nextStart
                ?: baseSong.duration.takeIf { it > line.startTimeMs }
                ?: explicitEnd
                ?: (line.startTimeMs + DEFAULT_LAST_LINE_DURATION_MS)
            RichLyricLine(
                begin = line.startTimeMs,
                end = end,
                duration = end - line.startTimeMs,
                text = line.content,
                translation = OnlineTranslationContentPolicy.sanitize(line.translation),
                roma = RomanizationPolicy.sanitize(line.content, line.romanization),
            )
        }

        return baseSong.copy(
            duration = baseSong.duration.takeIf { it > 0L } ?: richLines.last().end,
            lyrics = richLines
        )
    }
}
