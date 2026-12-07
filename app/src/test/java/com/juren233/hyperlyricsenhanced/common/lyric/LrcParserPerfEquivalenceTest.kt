/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.common.lyric

import com.juren233.hyperlyricsenhanced.lyric.LrcLine
import com.juren233.hyperlyricsenhanced.online.model.LyricsLine
import com.juren233.hyperlyricsenhanced.online.model.LyricsWord
import com.juren233.hyperlyricsenhanced.online.source.kugou.KugouLyricsParser
import com.juren233.hyperlyricsenhanced.online.utils.LrcParserUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.util.regex.Pattern

/**
 * 第 3 项对照测试：三处 LRC 解析把 O(N²) 的 drop(i + 1) 改为单调下标扫描后，
 * 每句的起止时间戳、时长与文本必须与原 drop(i + 1) 参考实现逐条完全一致。
 */
class LrcParserPerfEquivalenceTest {

    private fun buildEdgeLrc(): String = buildString {
        appendLine("[ti:测试歌曲]")
        appendLine("[00:01.00]第一句正文")
        appendLine("[00:01.00]第一句同步行")
        appendLine("[00:01.00]  ")
        appendLine("[00:03.50]第二句正文")
        appendLine("[00:03.20]轻微回退时间戳行")
        appendLine("[00:05.00]")
        appendLine("[00:08.25]第四句正文")
        appendLine("[00:08.25]")
        appendLine("[00:12.00]结尾一句")
    }

    private fun buildLongLrc(lineCount: Int): String = buildString {
        for (i in 0 until lineCount) {
            val totalSeconds = i * 2
            val min = totalSeconds / 60
            val sec = totalSeconds % 60
            val cs = (i % 10) * 10
            val ts = "[%02d:%02d.%02d]".format(min, sec, cs)
            if (i % 5 == 0) {
                appendLine("${ts}第${i}句上半")
                appendLine("${ts}第${i}句下半")
            } else {
                appendLine("${ts}第${i}句歌词内容")
            }
            if (i % 17 == 0) {
                val endTs = "[%02d:%02d.%02d]".format((totalSeconds + 1) / 60, (totalSeconds + 1) % 60, cs)
                appendLine(endTs)
            }
        }
    }

    private fun referenceCommonLrc(lrcText: String): List<LrcLine> {
        val timedLines = mutableListOf<Pair<Long, String>>()
        val timeRegex = Regex("\\[(\\d{2}):(\\d{2})\\.(\\d{2,3})]")
        lrcText.lines().forEach { line ->
            val trimmedLine = line.trim()
            if (trimmedLine.isEmpty()) return@forEach
            val matches = timeRegex.findAll(trimmedLine).toList()
            if (matches.isNotEmpty()) {
                val content = trimmedLine.replace(timeRegex, "").trim()
                matches.forEach { match ->
                    val min = match.groupValues[1].toLong()
                    val sec = match.groupValues[2].toLong()
                    val msRaw = match.groupValues[3]
                    val ms = if (msRaw.length == 2) msRaw.toLong() * 10 else msRaw.toLong()
                    timedLines.add(min * 60000 + sec * 1000 + ms to content)
                }
            }
        }
        timedLines.sortBy { it.first }
        val lines = mutableListOf<LrcLine>()
        for (i in timedLines.indices) {
            val (timeMs, content) = timedLines[i]
            if (content.isEmpty()) continue
            val next = timedLines.drop(i + 1).firstOrNull { it.first > timeMs }
            val endTimeMs = next?.first?.takeIf { next.second.isEmpty() }
            lines.add(LrcLine(startTimeMs = timeMs, content = content, endTimeMs = endTimeMs))
        }
        return lines
    }

    private fun referenceKugouLrc(content: String, durationMs: Long): List<LyricsLine> {
        val lrcTimestamp = Regex("\\[(\\d{1,3})[:.]([0-5]\\d)(?:[:.]([0-9]{1,3}))?]")
        val rows = content.lineSequence().flatMap { raw ->
            val matches = lrcTimestamp.findAll(raw).toList()
            if (matches.isEmpty() || matches.first().range.first != 0) emptySequence()
            else {
                val text = raw.substring(matches.last().range.last + 1).trim()
                matches.asSequence().map { match ->
                    val min = match.groupValues[1].toLong()
                    val sec = match.groupValues[2].toLong()
                    val msRaw = match.groupValues[3]
                    val ms = when (msRaw.length) {
                        0 -> 0L
                        1 -> msRaw.toLong() * 100L
                        2 -> msRaw.toLong() * 10L
                        else -> msRaw.take(3).toLong()
                    }
                    (min * 60_000L + sec * 1_000L + ms) to text
                }
            }
        }.toList().sortedBy { it.first }
        return rows.mapIndexed { index, (begin, text) ->
            val end = rows.drop(index + 1).firstOrNull { it.first > begin }?.first
                ?: durationMs.takeIf { it > begin }
                ?: (begin + 5_000L)
            LyricsLine(begin, end, listOf(LyricsWord(begin, end, text)))
        }
    }

    private fun referenceOnlineUtilsLrc(lrc: String): List<LyricsLine> {
        val pattern = Pattern.compile("\\[(\\d{2}):(\\d{2})[.:](\\d{2,3})]")
        val timedLines = mutableListOf<Pair<Long, String>>()
        lrc.lines().forEach { line ->
            val trimmedLine = line.trim()
            val matcher = pattern.matcher(trimmedLine)
            val timestamps = mutableListOf<Long>()
            var contentStart = 0
            while (matcher.find()) {
                val min = matcher.group(1)?.toLongOrNull() ?: 0L
                val sec = matcher.group(2)?.toLongOrNull() ?: 0L
                val msPart = (matcher.group(3) ?: "0").padEnd(3, '0')
                val ms = msPart.toLongOrNull() ?: 0L
                timestamps.add(min * 60000 + sec * 1000 + ms)
                contentStart = matcher.end()
            }
            if (timestamps.isNotEmpty()) {
                val content = trimmedLine.substring(contentStart).trim()
                timestamps.forEach { time -> timedLines.add(time to content) }
            }
        }
        timedLines.sortBy { it.first }
        val lines = mutableListOf<LyricsLine>()
        for (i in timedLines.indices) {
            val (startTime, text) = timedLines[i]
            if (text.isEmpty()) continue
            val endTime = timedLines.drop(i + 1).firstOrNull { it.first > startTime }?.first
                ?: (startTime + 3000)
            lines.add(LyricsLine(start = startTime, end = endTime, words = listOf(LyricsWord(startTime, endTime, text))))
        }
        return lines
    }

    @Test
    fun commonLrcParserMatchesReferenceDropImpl() {
        for (lrc in listOf(buildEdgeLrc(), buildLongLrc(600))) {
            assertEquals(referenceCommonLrc(lrc), LrcParser.parse(lrc))
        }
    }

    @Test
    fun kugouLyricsParserMatchesReferenceEndTimings() {
        val samples = listOf(
            buildEdgeLrc() to 20_000L,
            buildLongLrc(600) to 1_500_000L,
            "[00:02.00]唯一歌词行\n" to 12_345L,
            "[00:10.00]最后一句\n" to 5_000L,
        )
        for ((lrc, durationMs) in samples) {
            val result = KugouLyricsParser.parse(lrc.toByteArray(Charsets.UTF_8), durationMs)
            assertNotNull(result)
            assertEquals(referenceKugouLrc(lrc, durationMs), result!!.original)
        }
    }

    @Test
    fun onlineUtilsLrcParserMatchesReferenceEndTimings() {
        for (lrc in listOf(buildEdgeLrc(), buildLongLrc(600))) {
            assertEquals(referenceOnlineUtilsLrc(lrc), LrcParserUtils.parseLrc(lrc))
        }
    }
}
