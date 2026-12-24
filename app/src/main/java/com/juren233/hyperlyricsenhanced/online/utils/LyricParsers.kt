package com.juren233.hyperlyricsenhanced.online.utils

import com.juren233.hyperlyricsenhanced.online.model.LyricsData
import com.juren233.hyperlyricsenhanced.online.model.LyricsLine
import com.juren233.hyperlyricsenhanced.online.model.LyricsResult
import com.juren233.hyperlyricsenhanced.online.model.LyricsWord
import java.util.regex.Pattern

internal object LrcParserUtils {
    val LRC_TIME_TAG_PATTERN: Pattern =
        Pattern.compile("\\[(\\d{2}):(\\d{2})[.:](\\d{2,3})]")

    fun parseLrc(lrc: String): List<LyricsLine> {
        val timedLines = mutableListOf<Pair<Long, String>>()

        lrc.lines().forEach { line ->
            val trimmedLine = line.trim()
            val timeTagMatcher = LRC_TIME_TAG_PATTERN.matcher(trimmedLine)

            val timestamps = mutableListOf<Long>()
            var contentStart = 0

            while (timeTagMatcher.find()) {
                val min = timeTagMatcher.group(1)?.toLongOrNull() ?: 0L
                val sec = timeTagMatcher.group(2)?.toLongOrNull() ?: 0L
                val msPart = (timeTagMatcher.group(3) ?: "0").padEnd(3, '0')
                val ms = msPart.toLongOrNull() ?: 0L
                timestamps.add(min * 60000 + sec * 1000 + ms)
                contentStart = timeTagMatcher.end()
            }

            if (timestamps.isNotEmpty()) {
                val content = trimmedLine.substring(contentStart).trim()
                timestamps.forEach { time ->
                    timedLines.add(time to content)
                }
            }
        }

        timedLines.sortBy { it.first }

        val lines = mutableListOf<LyricsLine>()
        var nextIndex = 0
        for (i in timedLines.indices) {
            val (startTime, text) = timedLines[i]

            if (text.isEmpty()) continue

            if (nextIndex <= i) nextIndex = i + 1
            while (nextIndex < timedLines.size && timedLines[nextIndex].first <= startTime) {
                nextIndex++
            }
            val endTime = timedLines.getOrNull(nextIndex)?.first
                ?: (startTime + 3000)

            val word = LyricsWord(start = startTime, end = endTime, text = text)
            lines.add(LyricsLine(start = startTime, end = endTime, words = listOf(word)))
        }
        if (lines.isNotEmpty()) return lines
        return parsePlainTextFallback(lrc)
    }

    fun parsePlainTextFallback(raw: String?): List<LyricsLine> =
        com.juren233.hyperlyricsenhanced.common.lyric.PlainLyricTextFallback
            .parseBodyLines(raw)
            .map { text ->
                val word = LyricsWord(start = 0L, end = 0L, text = text)
                LyricsLine(start = 0L, end = 0L, words = listOf(word))
            }

    fun lyricsMerge(
        originalLines: List<LyricsLine>,
        transLines: List<LyricsLine>?,
        wordSeparator: String = "",
    ): List<LyricsLine>? {
        if (transLines.isNullOrEmpty()) return null

        val sortedTransLines = transLines.sortedBy { it.start }
        val used = BooleanArray(sortedTransLines.size)
        return originalLines.map { original ->
            val matchIndex = sortedTransLines.indices
                .asSequence()
                .filter { index ->
                    !used[index] &&
                        kotlin.math.abs(sortedTransLines[index].start - original.start) <=
                        MAX_ALIGNMENT_OFFSET_MS
                }
                .minWithOrNull(
                    compareBy<Int> { index ->
                        kotlin.math.abs(sortedTransLines[index].start - original.start)
                    }.thenBy { index -> sortedTransLines[index].start }
                )
            val matchedText = matchIndex?.let { index ->
                used[index] = true
                sortedTransLines[index].words
                    .map { it.text.trim() }
                    .filter(String::isNotEmpty)
                    .joinToString(wordSeparator)
            }.orEmpty()
            LyricsLine(
                original.start,
                original.end,
                listOf(LyricsWord(original.start, original.end, matchedText))
            )
        }
    }

    private const val MAX_ALIGNMENT_OFFSET_MS = 1_000L
}

object QrcParser {
    private val QRC_LINE_PATTERN: Pattern = Pattern.compile("^\\[(\\d+),(\\d+)](.*)$")
    // QRC 的逐字格式是「文字(开始,时长)」：时间戳跟在它所属的文字后面。
    private val QRC_WORD_PATTERN: Pattern = Pattern.compile("(.*?)\\((\\d+),(\\d+)\\)")
    private val QRC_XML_PATTERN = Pattern.compile("<Lyric_1 LyricType=\"1\" LyricContent=\"(.*?)\"/>", Pattern.DOTALL)
    private val TAG_PATTERN = Pattern.compile("^\\[(\\w+):([^]]*)]$")


    fun parse(qrcData: LyricsData): LyricsResult {
        val tags = mutableMapOf<String, String>()

        val originalLines = (when (qrcData.type) {
            "qrc" -> {
                if (!qrcData.original.isNullOrEmpty()) {
                    parseQrc(qrcData.original).ifEmpty {
                        if (!com.juren233.hyperlyricsenhanced.common.lyric.PlainLyricTextFallback
                                .looksLikeStructuredTimed(qrcData.original)
                        ) {
                            LrcParserUtils.parsePlainTextFallback(qrcData.original)
                        } else {
                            emptyList()
                        }
                    }
                } else {
                    emptyList()
                }
            }
            "lrc" -> {
                if (!qrcData.original.isNullOrEmpty()) LrcParserUtils.parseLrc(qrcData.original) else emptyList()
            }
            else -> {
                if (!qrcData.original.isNullOrEmpty()) {
                    LrcParserUtils.parsePlainTextFallback(qrcData.original)
                } else {
                    emptyList()
                }
            }
        }).sortedBy { it.start }

        val translatedLinesRaw = parseAuxiliaryLyrics(qrcData.translated)
        val romanizationLinesRaw = parseAuxiliaryLyrics(qrcData.romanization)

        val translatedLinesAligned = LrcParserUtils.lyricsMerge(originalLines, translatedLinesRaw)
        val romanizationLinesAligned = LrcParserUtils.lyricsMerge(
            originalLines,
            romanizationLinesRaw,
            wordSeparator = " ",
        )

        return LyricsResult(tags, originalLines, translatedLinesAligned, romanizationLinesAligned)
    }

    /**
     * QQ returns translation/romanization in either QRC XML or plain LRC.
     * Trying QRC first is necessary because QRC timestamps such as [730,1817]
     * are intentionally not accepted by the LRC parser.
     */
    private fun parseAuxiliaryLyrics(rawLyrics: String?): List<LyricsLine>? {
        val lyrics = rawLyrics?.takeIf { it.isNotEmpty() } ?: return null
        return parseQrc(lyrics).takeIf { it.isNotEmpty() }
            ?: LrcParserUtils.parseLrc(lyrics)
    }

    /**
     * 解析 QRC 格式
     */
    private fun parseQrc(qrc: String): List<LyricsLine> {
        val origList = ArrayList<LyricsLine>()
        var content = qrc
        val xmlMatcher = QRC_XML_PATTERN.matcher(qrc)
        if (xmlMatcher.find()) {
            content = xmlMatcher.group(1) ?: ""
        }

        val lines = content.lines()
        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            val tagMatcher = TAG_PATTERN.matcher(line)
            if (tagMatcher.matches()) {
                continue
            }

            val lineMatcher = QRC_LINE_PATTERN.matcher(line)
            if (lineMatcher.matches()) {
                val lineStart = lineMatcher.group(1)!!.toLong()
                val lineDuration = lineMatcher.group(2)!!.toLong()
                val lineEnd = lineStart + lineDuration
                val lineContent = lineMatcher.group(3) ?: ""

                val words = ArrayList<LyricsWord>()
                val wordMatcher = QRC_WORD_PATTERN.matcher(lineContent)

                var lastWordEnd = lineStart

                var currentPos = 0
                while (wordMatcher.find(currentPos)) {
                    val wordText = wordMatcher.group(1) ?: ""
                    val wordStart = wordMatcher.group(2)!!.toLong()
                    val wordDuration = wordMatcher.group(3)!!.toLong()
                    val wordEnd = wordStart + wordDuration

                    val previous = words.lastOrNull()
                    if (wordText.isBlank() && previous != null) {
                        // 有些 QRC 给词本身只标 1ms，把这个词的实际时长标在紧跟着的空格或空段上，
                        // 例如 you're(6698,1) (6699,369) 或 you're (6698,1)(6699,369)。
                        // 这段时长并回前一个词，前一个词一直唱到它结束，逐字才是连续推进的。
                        words[words.lastIndex] = previous.copy(
                            end = maxOf(previous.end, wordEnd),
                            text = previous.text + wordText,
                        )
                    } else if (wordText.isNotEmpty()) {
                        words.add(LyricsWord(start = wordStart, end = wordEnd, text = wordText))
                    }
                    lastWordEnd = maxOf(lastWordEnd, wordEnd)
                    currentPos = wordMatcher.end()
                }

                val remainingText = lineContent.substring(currentPos)
                if (remainingText.isNotBlank()) {
                    words.add(LyricsWord(lastWordEnd, lineEnd, remainingText.trim()))
                }

                if (words.isEmpty() && lineContent.isNotBlank()) {
                    words.add(LyricsWord(lineStart, lineEnd, lineContent.trim()))
                } else if (words.isEmpty() && lineContent.isBlank()) {
                    words.add(LyricsWord(lineStart, lineEnd, ""))
                }

                origList.add(LyricsLine(lineStart, lineEnd, words))
            }
        }
        return origList
    }
}

object YrcParser {
    private val YRC_LINE_PATTERN: Pattern = Pattern.compile("^\\[(\\d+),(\\d+)](.*)$")
    private val YRC_WORD_PATTERN: Pattern = Pattern.compile("\\((\\d+),(\\d+),\\d+\\)([^()]*)")

    fun parse(yrc: String?, lrc: String?, tlyric: String?, romalrc: String?): LyricsResult? {
        if (yrc.isNullOrEmpty() && lrc.isNullOrEmpty()) return null

        val originalLines = (if (!yrc.isNullOrEmpty()) {
            parseYrc(yrc).ifEmpty { LrcParserUtils.parseLrc(yrc) }
        } else {
            LrcParserUtils.parseLrc(lrc!!)
        }).sortedBy { it.start }

        val translatedLinesRaw = tlyric?.takeIf { it.isNotEmpty() }?.let { LrcParserUtils.parseLrc(it) }
        val romanizationLinesRaw = romalrc?.takeIf { it.isNotEmpty() }?.let { LrcParserUtils.parseLrc(it) }

        val translatedLinesAligned = LrcParserUtils.lyricsMerge(originalLines, translatedLinesRaw)
        val romanizationLinesAligned = LrcParserUtils.lyricsMerge(
            originalLines,
            romanizationLinesRaw,
            wordSeparator = " ",
        )

        return LyricsResult(
            tags = emptyMap(),
            original = originalLines,
            translated = translatedLinesAligned,
            romanization = romanizationLinesAligned
        )
    }


    private fun parseYrc(yrc: String): List<LyricsLine> {
        val lines = mutableListOf<LyricsLine>()
        yrc.lines().forEach { line ->
            val trimmedLine = line.trim()
            if (trimmedLine.isEmpty()) return@forEach
            val lineMatcher = YRC_LINE_PATTERN.matcher(trimmedLine)
            if (lineMatcher.find()) {
                val lineStart = lineMatcher.group(1)?.toLongOrNull() ?: 0L
                val lineDuration = lineMatcher.group(2)?.toLongOrNull() ?: 0L
                val content = lineMatcher.group(3) ?: ""
                val lineEnd = lineStart + lineDuration

                val words = mutableListOf<LyricsWord>()
                val wordMatcher = YRC_WORD_PATTERN.matcher(content)
                while (wordMatcher.find()) {
                    val wordStart = wordMatcher.group(1)?.toLongOrNull() ?: 0L
                    val wordDuration = wordMatcher.group(2)?.toLongOrNull() ?: 0L
                    val wordText = wordMatcher.group(3) ?: ""
                    words.add(LyricsWord(start = wordStart, end = wordStart + wordDuration, text = wordText))
                }

                if (words.isEmpty() && content.isNotEmpty()) {
                    words.add(LyricsWord(start = lineStart, end = lineEnd, text = content))
                }

                if (words.isNotEmpty()) {
                    words.sortBy { it.start }
                    lines.add(LyricsLine(start = lineStart, end = lineEnd, words = words))
                }
            }
        }
        return lines
    }
}
