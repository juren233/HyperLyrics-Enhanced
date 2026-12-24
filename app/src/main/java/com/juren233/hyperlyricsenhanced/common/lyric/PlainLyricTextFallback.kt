/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.common.lyric

import com.juren233.hyperlyricsenhanced.common.IslandPureMusicPolicy

/**
 * 无时间戳纯文本歌词的安全回退解析（单一来源）。
 * 过滤空白行、LRC 元数据标签、常见接口错误/占位提示与纯音乐占位行，仅保留真实正文行。
 */
internal object PlainLyricTextFallback {
    private val METADATA_TAG = Regex("^\\[[a-zA-Z#]+:[^]]*]\\s*$")
    private val LRC_TIMESTAMP = Regex("\\[\\d{1,3}:\\d{2}(?:[.:]\\d{1,3})?]")
    private val STRUCTURED_TIMED = Regex(
        "(?m)^\\s*\\[\\d+\\s*,\\s*\\d+]|^\\s*\\[\\d{1,3}:\\d{2}(?:[.:]\\d{1,3})?]|" +
            "<\\d+\\s*,\\s*\\d+\\s*,\\s*\\d+>"
    )
    private val STRUCTURED_LINE = Regex(
        "^\\s*(?:\\[\\d+\\s*,\\s*\\d+]|\\[\\d{1,3}:\\d{2}(?:[.:]\\d{1,3})?]|<\\d+\\s*,\\s*\\d+\\s*,\\s*\\d+>)"
    )
    private val HTML_LIKE = Regex("^\\s*<[!/?a-zA-Z][\\s\\S]*>\\s*$")
    private val JSON_LIKE = Regex("^\\s*[{\\[][\\s\\S]*[}\\]]\\s*$")

    private val ERROR_OR_PLACEHOLDER = setOf(
        "暂无歌词",
        "暂时没有歌词",
        "没有找到歌词",
        "未找到歌词",
        "找不到歌词",
        "歌词加载失败",
        "歌词获取失败",
        "歌词不存在",
        "歌词未找到",
        "获取歌词失败",
        "请求失败",
        "请求异常",
        "网络异常",
        "网络错误",
        "接口错误",
        "服务器错误",
        "加载失败",
        "解析失败",
        "系统繁忙",
        "未知错误",
        "服务异常",
        "数据异常",
        "内容为空",
        "notfound",
        "nolyrics",
        "lyricsnotfound",
        "lyricnotfound",
    )

    private val PURE_MUSIC_KEYWORD_SET: Set<String> =
        IslandPureMusicPolicy.DEFAULT_KEYWORDS
            .map(IslandPureMusicPolicy::normalize)
            .filter(String::isNotEmpty)
            .toSet()

    fun looksLikeStructuredTimed(raw: String?): Boolean =
        raw != null && STRUCTURED_TIMED.containsMatchIn(raw)

    fun hasLrcTimestamp(raw: String?): Boolean =
        raw != null && LRC_TIMESTAMP.containsMatchIn(raw)

    fun parseBodyLines(raw: String?, filterPureMusic: Boolean = true): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        val whole = raw.trim().trim('\uFEFF').trim()
        if (isWholeBlockError(whole)) return emptyList()
        val result = ArrayList<String>()
        whole.lines().forEach { rawLine ->
            val line = rawLine.trim().trim('\uFEFF').trim()
            if (line.isEmpty()) return@forEach
            if (STRUCTURED_LINE.containsMatchIn(line)) return@forEach
            if (isMetadataTag(line)) return@forEach
            if (isInterfaceErrorOrPlaceholder(line)) return@forEach
            result += line
        }
        if (result.isEmpty()) return emptyList()
        if (filterPureMusic && IslandPureMusicPolicy.isPureMusic(result, PURE_MUSIC_KEYWORD_SET)) {
            return emptyList()
        }
        return result
    }

    private fun isWholeBlockError(whole: String): Boolean {
        if (whole.isEmpty()) return false
        val lower = whole.lowercase()
        val htmlBlock = HTML_LIKE.matches(whole) ||
            ((lower.startsWith("<!doctype") || lower.startsWith("<html") || lower.startsWith("<body")) &&
                whole.endsWith(">"))
        if (htmlBlock) return true
        val jsonBlock = (whole.startsWith("{") && whole.endsWith("}") && whole.contains("\"")) ||
            (whole.startsWith("[") && whole.endsWith("]") &&
                (whole.contains("\"") || whole.contains("{")))
        return jsonBlock
    }

    private fun isMetadataTag(line: String): Boolean = METADATA_TAG.matches(line)

    private fun isInterfaceErrorOrPlaceholder(line: String): Boolean {
        if (HTML_LIKE.matches(line)) return true
        if (line.startsWith("<!DOCTYPE", ignoreCase = true) ||
            line.contains("<html", ignoreCase = true) ||
            line.contains("<body", ignoreCase = true) ||
            line.contains("<script", ignoreCase = true)
        ) return true
        if (JSON_LIKE.matches(line) && (line.startsWith("{") || line.contains("\""))) return true
        if (line.startsWith("{") && line.endsWith("}") && line.contains("\"")) return true
        val normalized = IslandPureMusicPolicy.normalize(line)
        if (normalized in ERROR_OR_PLACEHOLDER) return true
        if (normalized.startsWith("暂无歌词") || normalized.startsWith("暂时没有歌词")) return true
        return false
    }
}
