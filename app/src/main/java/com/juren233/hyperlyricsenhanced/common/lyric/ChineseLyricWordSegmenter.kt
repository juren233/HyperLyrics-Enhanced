/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.common.lyric

import android.content.Context
import com.juren233.hyperlyricsenhanced.online.utils.ChineseUtils

/**
 * 中文歌词分词兼容门面：保持既有对外签名 100% 兼容，内部统一委托 [CjkLyricWordSegmenter]。
 */
internal object ChineseLyricWordSegmenter {
    const val MAX_WORD_LENGTH = CjkLyricWordSegmenter.MAX_ZH_WORD_LENGTH
    const val LOG_TOTAL = CjkLyricWordSegmenter.LOG_TOTAL
    const val DEFAULT_1C = CjkLyricWordSegmenter.DEFAULT_1C
    const val IDIOM_4_BONUS = CjkLyricWordSegmenter.IDIOM_4_BONUS
    const val IDIOM_5_BONUS = CjkLyricWordSegmenter.IDIOM_5_BONUS

    private val defaultSimplifier: (String) -> String = ChineseUtils::toSimplified

    val isLoaded: Boolean get() = CjkLyricWordSegmenter.isLoaded

    fun setRuntimeContext(context: Context?) {
        CjkLyricWordSegmenter.setRuntimeContext(context)
    }

    fun setModuleApkPath(path: String?) {
        CjkLyricWordSegmenter.setModuleApkPath(path)
    }

    /** 在后台线程预加载词典（同时预热繁简转换表与全部 CJK 模型）。 */
    fun warmUp(context: Context) {
        CjkLyricWordSegmenter.warmUp(context)
    }

    internal fun setTestDictionary(entries: Map<String, Int>, idioms: Set<String> = emptySet()) {
        CjkLyricWordSegmenter.setTestDictionary(entries, idioms)
    }

    internal fun clearTestDictionary() {
        CjkLyricWordSegmenter.clearTestDictionary()
    }

    internal fun resetForTest() {
        CjkLyricWordSegmenter.resetForTest()
    }

    /**
     * 对 [text] 进行中文分词并返回词语字符串列表。
     */
    fun segment(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val ranges = segmentRanges(text)
        return ranges.map { range -> text.substring(range.first, range.last + 1) }
    }

    /**
     * 对 [text] 进行中文分词并返回原始字符索引闭区间列表（`start..endInclusive`）。
     */
    fun segmentRanges(
        text: String,
        simplify: (String) -> String = defaultSimplifier,
        softBreakAfter: BooleanArray? = null,
    ): List<IntRange> {
        if (text.isEmpty()) return emptyList()
        return CjkLyricWordSegmenter.segmentRanges(
            text = text,
            language = CjkLyricWordSegmenter.CjkLanguage.CHINESE,
            softBreakAfter = softBreakAfter,
            simplify = simplify,
        )
    }
}
