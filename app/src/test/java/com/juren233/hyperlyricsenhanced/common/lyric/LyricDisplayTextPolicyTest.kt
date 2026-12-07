/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.common.lyric

import com.juren233.hyperlyricsenhanced.lyric.model.LyricWord
import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.model.lyricMetadataOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricDisplayTextPolicyTest {
    private val replacements = mapOf(
        "愛 你" to "爱 你",
        "愛" to "爱",
        "你" to "你",
        "伴 唱" to "伴 唱",
        "伴 唱 詞" to "伴 唱 词",
        "翻 譯" to "翻 译",
        "伴 唱 翻 譯" to "伴 唱 翻 译",
        "主 句 伴 唱" to "主 句 伴 唱",
        "重 疊 主 翻 譯" to "重 叠 主 翻 译",
        "重 疊 伴 唱" to "重 叠 伴 唱",
        "重 疊 伴 唱 翻 譯" to "重 叠 伴 唱 翻 译",
    )

    private fun fakeConvert(text: String): String {
        replacements[text]?.let { return it }
        if (text == "乾坤") return "乾坤"
        return text
            .replace("愛", "爱")
            .replace("詞", "词")
            .replace("譯", "译")
            .replace("疊", "叠")
            .replace("體", "体")
            .replace("語", "语")
            .replace("乾", "干")
    }

    @Test
    fun `apple music package is strictly isolated`() {
        assertFalse(
            LyricDisplayTextPolicy.isTraditionalLyricsSimplificationApplicable(
                "com.apple.android.music"
            )
        )
        assertFalse(
            LyricDisplayTextPolicy.shouldSimplifyTraditionalLyrics(
                enabled = true,
                packageName = "com.apple.android.music",
            )
        )
        listOf(
            "com.spotify.music",
            "com.netease.cloudmusic",
            "com.tencent.qqmusic",
            "com.kugou.android",
            "cn.kuwo.player",
            "com.luna.music",
            "com.salt.music",
            null,
        ).forEach { pkg ->
            assertTrue(
                "expected applicable for $pkg",
                LyricDisplayTextPolicy.shouldSimplifyTraditionalLyrics(
                    enabled = true,
                    packageName = pkg,
                )
            )
        }
        assertFalse(
            LyricDisplayTextPolicy.shouldSimplifyTraditionalLyrics(
                enabled = false,
                packageName = "com.spotify.music",
            )
        )
    }

    @Test
    fun `transforms every lyric layer and metadata while preserving timestamps roma and source`() {
        val source = RichLyricLine(
            begin = 1_000L,
            end = 4_500L,
            duration = 3_500L,
            isAlignedRight = true,
            text = "愛 你",
            words = listOf(
                LyricWord(begin = 1_000L, end = 2_000L, duration = 1_000L, text = "愛 "),
                LyricWord(begin = 2_000L, end = 4_500L, duration = 2_500L, text = "你"),
            ),
            secondary = "伴 唱 詞",
            secondaryWords = listOf(
                LyricWord(begin = 1_500L, end = 3_000L, duration = 1_500L, text = "伴 唱 詞"),
            ),
            translation = "翻 譯",
            translationWords = listOf(
                LyricWord(begin = 1_000L, end = 4_500L, duration = 3_500L, text = "翻 譯"),
            ),
            roma = "ai ni 繁體發音不改",
            metadata = lyricMetadataOf(
                LyricMetadataKeys.BACKGROUND_VOCALS_TRANSLATION to "伴 唱 翻 譯",
                LyricMetadataKeys.OVERLAPPING_PRIMARY_BACKING to "主 句 伴 唱",
                LyricMetadataKeys.OVERLAPPING_PRIMARY_BACKING_TRANSLATION to "伴 唱 翻 譯",
                LyricMetadataKeys.OVERLAPPING_SECONDARY_TRANSLATION to "重 疊 主 翻 譯",
                LyricMetadataKeys.OVERLAPPING_SECONDARY_BACKING to "重 疊 伴 唱",
                LyricMetadataKeys.OVERLAPPING_SECONDARY_BACKING_TRANSLATION to "重 疊 伴 唱 翻 譯",
                LyricMetadataKeys.GROUP_VOCALS to "true",
            ),
        )

        val simplifiedOnly = LyricDisplayTextPolicy.transformLine(
            line = source,
            simplifyTraditional = true,
            removeCjkSpaces = false,
            simplify = ::fakeConvert,
        )

        assertNotSame(source, simplifiedOnly)
        assertEquals("爱 你", simplifiedOnly.text)
        assertEquals(listOf("爱 ", "你"), simplifiedOnly.words.orEmpty().map { it.text })
        assertEquals(listOf(1_000L, 2_000L), simplifiedOnly.words.orEmpty().map { it.begin })
        assertEquals(listOf(2_000L, 4_500L), simplifiedOnly.words.orEmpty().map { it.end })
        assertEquals(listOf(1_000L, 2_500L), simplifiedOnly.words.orEmpty().map { it.duration })
        assertEquals("伴 唱 词", simplifiedOnly.secondary)
        assertEquals("伴 唱 词", simplifiedOnly.secondaryWords.orEmpty().single().text)
        assertEquals("翻 译", simplifiedOnly.translation)
        assertEquals("翻 译", simplifiedOnly.translationWords.orEmpty().single().text)
        assertEquals("ai ni 繁體發音不改", simplifiedOnly.roma)
        assertTrue(simplifiedOnly.isAlignedRight)
        assertEquals(
            "伴 唱 翻 译",
            simplifiedOnly.metadata?.getString(LyricMetadataKeys.BACKGROUND_VOCALS_TRANSLATION),
        )
        assertEquals(
            "重叠主翻译".replace("重", "重 ").replace("叠", "叠 ").replace("主", "主 ").replace("翻", "翻 "),
            simplifiedOnly.metadata?.getString(LyricMetadataKeys.OVERLAPPING_SECONDARY_TRANSLATION),
        )
        assertEquals(
            "重 叠 伴 唱",
            simplifiedOnly.metadata?.getString(LyricMetadataKeys.OVERLAPPING_SECONDARY_BACKING),
        )
        assertEquals(
            "重 叠 伴 唱 翻 译",
            simplifiedOnly.metadata?.getString(LyricMetadataKeys.OVERLAPPING_SECONDARY_BACKING_TRANSLATION),
        )
        assertEquals(true, simplifiedOnly.metadata?.getBoolean(LyricMetadataKeys.GROUP_VOCALS))

        // 源对象未被修改
        assertEquals("愛 你", source.text)
        assertEquals("伴 唱 詞", source.secondary)
        assertEquals("翻 譯", source.translation)
        assertEquals(
            "重 疊 伴 唱",
            source.metadata?.getString(LyricMetadataKeys.OVERLAPPING_SECONDARY_BACKING),
        )

        // 两个开关同时启用时：先繁转简，再移除 CJK 空格
        val both = LyricDisplayTextPolicy.transformLine(
            line = source,
            simplifyTraditional = true,
            removeCjkSpaces = true,
            simplify = ::fakeConvert,
        )
        assertEquals("爱你", both.text)
        assertEquals(listOf("爱", "你"), both.words.orEmpty().map { it.text })
        assertEquals("伴唱词", both.secondary)
        assertEquals("翻译", both.translation)
        assertEquals("ai ni 繁體發音不改", both.roma)

        // 开关关闭时原样返回，无额外副本
        val disabled = LyricDisplayTextPolicy.transformLine(
            line = source,
            simplifyTraditional = false,
            removeCjkSpaces = false,
            simplify = ::fakeConvert,
        )
        assertSame(source, disabled)
    }

    @Test
    fun `simplifyWords uses full-line context across word boundaries`() {
        val words = listOf(
            LyricWord(begin = 100L, end = 200L, text = "乾"),
            LyricWord(begin = 200L, end = 400L, text = "坤"),
        )
        val result = TraditionalLyricsSimplifier.simplifyWords(words, ::fakeConvert).orEmpty()
        assertEquals(listOf("乾", "坤"), result.map { it.text })
        assertEquals(listOf(100L, 200L), result.map { it.begin })
        assertEquals(listOf(200L, 400L), result.map { it.end })
    }
}
