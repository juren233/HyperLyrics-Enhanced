/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.lyric.view

import com.juren233.hyperlyricsenhanced.common.lyric.LyricMetadataKeys
import com.juren233.hyperlyricsenhanced.lyric.model.interfaces.IRichLyricLine

/**
 * 全屏 Standby 无时间轴歌词的统一判定（单一来源）。
 *
 * 只有整首真实歌词没有任何可用时间轴时才算无时间轴歌词：
 * - 任一行带有效逐字时间（words / secondaryWords 存在 end > begin 或 duration > 0）→ 有时间轴；
 * - 存在两个及以上不同 begin 的真实行（含只有 begin 递增、end 为 0 的标准逐行 LRC）→ 有时间轴；
 * - 实时逐句流式回调（单行 end == Long.MAX_VALUE）→ 不是静态无时间轴正文；
 * - 多行真实歌词共享同一 begin 且无逐字时间（Apple 原生 begin=0,end=0、Spotify UNSYNCED 全 begin=0,
 *   end=duration、全 [00:00.00] / 全 [99:59.00] LRC）→ 无时间轴；
 * - 单行非流式且明确无时间轴（begin == 0 且 end <= 0，或带 Apple 原生无时间轴标记且 end <= begin）→ 无时间轴。
 */
internal object UntimedLyricPolicy {
    private const val INTERLUDE_INDICATOR_TEXT = "•••"

    fun isRealLyricLine(line: IRichLyricLine): Boolean {
        if (line.metadata?.getBoolean(SongPreprocessor.KEY_TITLE_LINE) == true) return false
        if (line.metadata?.getBoolean(LyricMetadataKeys.INSTRUMENTAL) == true) return false
        if (line.text?.trim() == INTERLUDE_INDICATOR_TEXT) return false
        if (line.text.isNullOrBlank() && line.secondary.isNullOrBlank()) return false
        return true
    }

    private fun hasValidWordTiming(line: IRichLyricLine): Boolean {
        val words = line.words.orEmpty() + line.secondaryWords.orEmpty()
        return words.any { word -> word.end > word.begin || word.duration > 0L }
    }

    fun isUntimedLyrics(
        lines: List<IRichLyricLine>,
        appleNativeUntimed: Boolean = false,
        pureMusicKeywordMatch: Boolean = false,
    ): Boolean {
        if (pureMusicKeywordMatch) return false
        val realLines = lines.filter(::isRealLyricLine)
        if (realLines.isEmpty()) return false
        if (realLines.any(::hasValidWordTiming)) return false
        if (realLines.size == 1 && realLines.single().end == Long.MAX_VALUE) return false
        if (realLines.map { it.begin }.distinct().size >= 2) return false
        if (realLines.size >= 2) {
            val sharedBegin = realLines.first().begin
            val allEndsAtOrBeforeBegin = realLines.all { it.end <= sharedBegin }
            val allEndsEqual = realLines.map { it.end }.distinct().size == 1
            // 同一 begin 且各行各自有不同结束时间的真实重叠行（如 Apple Music 对唱组）仍有时间轴。
            return allEndsAtOrBeforeBegin || allEndsEqual
        }
        val line = realLines.single()
        if (line.begin == 0L && line.end <= 0L) return true
        return appleNativeUntimed && line.end <= line.begin
    }
}
