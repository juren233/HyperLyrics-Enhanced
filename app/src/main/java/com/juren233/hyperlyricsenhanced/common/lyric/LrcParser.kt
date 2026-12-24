package com.juren233.hyperlyricsenhanced.common.lyric

import com.juren233.hyperlyricsenhanced.lyric.LrcLine

object LrcParser {
    fun parse(lrcText: String): List<LrcLine> {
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
                    val timeMs = min * 60000 + sec * 1000 + ms
                    timedLines.add(timeMs to content)
                }
            }
        }
        timedLines.sortBy { it.first }
        val lines = mutableListOf<LrcLine>()
        var nextIndex = 0
        for (i in timedLines.indices) {
            val (timeMs, content) = timedLines[i]
            if (content.isEmpty()) continue
            if (nextIndex <= i) nextIndex = i + 1
            while (nextIndex < timedLines.size && timedLines[nextIndex].first <= timeMs) {
                nextIndex++
            }
            val next = timedLines.getOrNull(nextIndex)
            val endTimeMs = next?.first?.takeIf { next.second.isEmpty() }
            lines.add(LrcLine(startTimeMs = timeMs, content = content, endTimeMs = endTimeMs))
        }
        if (lines.isNotEmpty()) return lines
        val plainLines = PlainLyricTextFallback.parseBodyLines(lrcText)
        if (plainLines.isEmpty()) return emptyList()
        return plainLines.map { content ->
            LrcLine(startTimeMs = 0L, content = content)
        }
    }
}
