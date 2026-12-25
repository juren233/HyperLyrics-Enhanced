/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.common.lyric

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ChineseLyricWordSegmenterTest {

    @Before
    fun setUp() {
        ChineseLyricWordSegmenter.resetForTest()
    }

    @After
    fun tearDown() {
        ChineseLyricWordSegmenter.resetForTest()
    }

    @Test
    fun `loads bundled xz dictionary and keeps four-character idioms intact`() {
        assertEquals(listOf("海阔天空"), ChineseLyricWordSegmenter.segment("海阔天空"))
        assertTrue(ChineseLyricWordSegmenter.isLoaded)
        assertEquals(listOf("风花雪月"), ChineseLyricWordSegmenter.segment("风花雪月"))
        assertEquals(
            listOf("灯火阑珊", "处", "蓦然回首"),
            ChineseLyricWordSegmenter.segment("灯火阑珊处蓦然回首"),
        )
        assertEquals(listOf("我们", "的", "歌"), ChineseLyricWordSegmenter.segment("我们的歌"))
        assertEquals(listOf("千言万语"), ChineseLyricWordSegmenter.segment("千言万语"))
        assertEquals(listOf("朝朝暮暮"), ChineseLyricWordSegmenter.segment("朝朝暮暮"))
        assertEquals(listOf("一见钟情"), ChineseLyricWordSegmenter.segment("一见钟情"))
        assertEquals(listOf("天荒地老"), ChineseLyricWordSegmenter.segment("天荒地老"))
        assertEquals(listOf("一去不复返"), ChineseLyricWordSegmenter.segment("一去不复返"))
    }

    @Test
    fun `traditional input segments via simplified form and preserves original ranges`() {
        val tradMap = mapOf(
            '闊' to '阔',
            '燈' to '灯',
            '闌' to '阑',
            '處' to '处',
            '驀' to '蓦',
        )
        val simplify: (String) -> String = { s ->
            buildString(s.length) {
                for (ch in s) append(tradMap[ch] ?: ch)
            }
        }
        val input1 = "海闊天空"
        val r1 = ChineseLyricWordSegmenter.segmentRanges(input1, simplify = simplify)
        assertEquals(listOf(0..3), r1)
        assertEquals(listOf("海闊天空"), r1.map { input1.substring(it.first, it.last + 1) })

        val input2 = "燈火闌珊處驀然回首"
        val r2 = ChineseLyricWordSegmenter.segmentRanges(input2, simplify = simplify)
        assertEquals(listOf("燈火闌珊", "處", "驀然回首"), r2.map { input2.substring(it.first, it.last + 1) })

        // 若简化后长度不一致，安全回退原文而不越界。
        val r3 = ChineseLyricWordSegmenter.segmentRanges("海阔天空", simplify = { "短" })
        assertEquals(listOf(0..3), r3)
    }

    @Test
    fun `custom test dictionary overrides bundled dictionary and restores cleanly`() {
        ChineseLyricWordSegmenter.setTestDictionary(
            mapOf(
                "测试" to 60,
                "词组" to 55,
            ),
        )
        assertEquals(listOf("测试", "词组"), ChineseLyricWordSegmenter.segment("测试词组"))
        ChineseLyricWordSegmenter.clearTestDictionary()
        assertEquals(listOf("海阔天空"), ChineseLyricWordSegmenter.segment("海阔天空"))
    }

    @Test
    fun `handles empty text mixed scripts and surrogate pairs safely`() {
        assertEquals(emptyList<String>(), ChineseLyricWordSegmenter.segment(""))
        assertEquals(listOf("Hello ", "海阔天空", "!"), ChineseLyricWordSegmenter.segment("Hello 海阔天空!"))
        val extB = "爱\uD842\uDFB7歌"
        val result = ChineseLyricWordSegmenter.segment(extB)
        assertEquals(extB, result.joinToString(""))
        assertTrue(result.contains("\uD842\uDFB7"))
    }

    @Test
    fun `cache handles more than 512 distinct lines without error`() {
        for (i in 0 until 600) {
            val res = ChineseLyricWordSegmenter.segment("海阔天空$i")
            assertEquals("海阔天空", res.first())
        }
    }
}
