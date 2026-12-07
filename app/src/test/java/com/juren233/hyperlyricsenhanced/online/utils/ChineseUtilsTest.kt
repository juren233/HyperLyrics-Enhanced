/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.online.utils

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ChineseUtilsTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        ChineseUtils.clearTestDictionary()
    }

    @After
    fun tearDown() {
        ChineseUtils.clearTestDictionary()
    }

    @Test
    fun `non Han text takes fast skip without loading dictionary`() {
        assertFalse(ChineseUtils.containsHan("Never gonna give you up 123!"))
        assertFalse(ChineseUtils.containsHan("あいさつ ・ 안녕하세요"))
        assertTrue(ChineseUtils.containsHan("繁體歌詞"))

        // 若未命中快速跳过，未配置字典时若依赖真实 assets 会加载；这里确认纯非汉字文本直接原样返回。
        assertEquals("We are the world!", ChineseUtils.toSimplified(context, "We are the world!"))
        assertEquals("あいうえお ♪", ChineseUtils.toSimplified(context, "あいうえお ♪"))
    }

    @Test
    fun `test dictionary handles phrases characters and bounded cache eviction`() {
        ChineseUtils.setTestDictionary(
            phrases = mapOf("複雜" to "复杂", "乾坤" to "乾坤"),
            chars = mapOf('體' to '体', '詞' to '词', '乾' to '干', '複' to '复', '雜' to '杂'),
        )

        assertEquals("复杂乾坤歌词", ChineseUtils.toSimplified(context, "複雜乾坤歌純".replace("純", "詞")))

        // 超过缓存上限 512 后仍可正常转换（验证淘汰不崩溃、结果始终准确）
        for (i in 0..600) {
            assertEquals("体$i", ChineseUtils.toSimplified(context, "體$i"))
        }
        assertEquals("体0", ChineseUtils.toSimplified(context, "體0"))
    }

    @Test
    fun `real assets dictionary converts traditional chinese lyrics accurately`() {
        val hasAssets = runCatching {
            context.assets.open("dictionary/TSCharacters.txt").close()
        }.isSuccess
        assumeTrue(hasAssets)

        ChineseUtils.warmUp(context)
        assertEquals(
            "爱在西元前，繁星点亮夜空",
            ChineseUtils.toSimplified(context, "愛在西元前，繁星點亮夜空"),
        )
    }
}
