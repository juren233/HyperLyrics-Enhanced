/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.common.lyric

import com.juren233.hyperlyricsenhanced.lyric.model.LyricWord
import com.juren233.hyperlyricsenhanced.lyric.model.interfaces.IRichLyricLine

/**
 * 非 Apple Music 歌词展示边界的繁简转换与空白处理统一策略。
 *
 * - 只在最终展示层生成副本，不回写内存/磁盘缓存与在线检索用的原始歌名/歌手。
 * - `com.apple.android.music` 完全隔离：Apple Music 仍只受其专属设置控制。
 * - 不修改 `roma` 发音与歌名/歌手/专辑信息。
 */
internal object LyricDisplayTextPolicy {
    const val APPLE_MUSIC_PACKAGE = "com.apple.android.music"

    fun isTraditionalLyricsSimplificationApplicable(packageName: String?): Boolean =
        packageName?.trim() != APPLE_MUSIC_PACKAGE

    fun shouldSimplifyTraditionalLyrics(
        enabled: Boolean,
        packageName: String?,
    ): Boolean = enabled && isTraditionalLyricsSimplificationApplicable(packageName)

    fun transformText(
        text: String?,
        simplifyTraditional: Boolean,
        removeCjkSpaces: Boolean,
        simplify: (String) -> String,
    ): String? {
        text ?: return null
        val simplified = if (simplifyTraditional) simplify(text) else text
        return if (removeCjkSpaces) {
            CjkLyricWhitespacePolicy.transformText(simplified)
        } else {
            simplified
        }
    }

    fun transformWords(
        words: List<LyricWord>?,
        simplifyTraditional: Boolean,
        simplify: (String) -> String,
    ): List<LyricWord>? {
        words ?: return null
        if (!simplifyTraditional) return words
        return TraditionalLyricsSimplifier.simplifyWords(words, simplify)
    }

    fun transformLine(
        line: IRichLyricLine,
        simplifyTraditional: Boolean,
        removeCjkSpaces: Boolean,
        simplify: (String) -> String,
    ): IRichLyricLine {
        if (!simplifyTraditional && !removeCjkSpaces) return line
        val simplified = if (simplifyTraditional) {
            TraditionalLyricsSimplifier.simplifyLine(line, simplify)
        } else {
            line
        }
        return if (removeCjkSpaces) {
            CjkLyricWhitespacePolicy.transformLine(simplified)
        } else {
            simplified
        }
    }
}
