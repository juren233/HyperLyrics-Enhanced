/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.common.lyric

import android.app.Activity
import com.juren233.hyperlyricsenhanced.common.lyric.CjkLyricWordSegmenter.CjkLanguage
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 统一 CJK 离线分词器验证（Robolectric SDK 35，含真实 `android.icu.text.BreakIterator(Locale.JAPANESE)`
 * 与全部 5 个 `.xz` 离线模型协同）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class CjkLyricWordSegmenterTest {

    @Before
    fun setUp() {
        CjkLyricWordSegmenter.resetForTest()
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        CjkLyricWordSegmenter.warmUp(activity)
    }

    @After
    fun tearDown() {
        CjkLyricWordSegmenter.resetForTest()
    }

    @Test
    fun `detectLineCjkLanguage prioritizes japanese over korean over chinese`() {
        assertEquals(CjkLanguage.JAPANESE, CjkLyricWordSegmenter.detectLineCjkLanguage("桜の花びら"))
        assertEquals(CjkLanguage.JAPANESE, CjkLyricWordSegmenter.detectLineCjkLanguage("サヨナラは言わないで"))
        assertEquals(CjkLanguage.JAPANESE, CjkLyricWordSegmenter.detectLineCjkLanguage("愛ー"))
        assertEquals(CjkLanguage.KOREAN, CjkLyricWordSegmenter.detectLineCjkLanguage("사랑해 너를"))
        assertEquals(CjkLanguage.CHINESE, CjkLyricWordSegmenter.detectLineCjkLanguage("海阔天空"))
        assertNull(CjkLanguage.CHINESE.takeIf { CjkLyricWordSegmenter.detectLineCjkLanguage("Hello world!") != null })
        assertNull(CjkLyricWordSegmenter.detectLineCjkLanguage("مرحبا"))
    }

    @Test
    fun `simplified chinese handles idioms 5-char idioms budoux penalty hmm guards and soft breaks`() {
        assertTrue(CjkLyricWordSegmenter.isLoaded)
        assertTrue(CjkLyricWordSegmenter.isBudouxJaLoaded)

        // 不跨句误并 `天花`
        val qiaoKe = CjkLyricWordSegmenter.segment("为你翘课的那一天花落的那一天")
        println("ZH 翘课: $qiaoKe")
        assertFalse("Must not produce '天花': $qiaoKe", qiaoKe.contains("天花"))

        // 常见歌词词语、四字成语与五字成语
        val lyricWords = listOf(
            "枫叶", "放晴", "凄美", "笔锋", "折煞", "发如雪",
            "一转眼", "一眨眼", "岁月如梭", "一去不复返",
            "海阔天空", "灯火阑珊", "蓦然回首", "流年似水",
            "浮生若梦", "人间烟火", "漫漫长夜",
        )
        for (w in lyricWords) {
            val seg = CjkLyricWordSegmenter.segment(w)
            assertEquals("Expected '$w' intact, got $seg", listOf(w), seg)
        }

        // HMM 双保护：`爱爱爱爱` 不粘 `爱爱爱`，`上一次看才二十三` 不粘 `看才`
        val repeatAi = CjkLyricWordSegmenter.segment("爱爱爱爱")
        println("ZH 爱爱爱爱: $repeatAi")
        assertFalse("Must not merge >=3 identical chars via HMM: $repeatAi", repeatAi.any { it.length >= 3 && it.toSet().size == 1 })

        val kanCai = CjkLyricWordSegmenter.segment("上一次看才二十三")
        println("ZH 上一次看才二十三: $kanCai")
        assertFalse("Must not merge '看才': $kanCai", kanCai.contains("看才"))

        // softBreakAfter 阻止跨分句合并（非成语词受 -24 惩罚拆分为单字；成语在 -10 软惩罚下保持稳健）
        val kaiXin = "开心"
        val kaiXinNormal = CjkLyricWordSegmenter.segment(kaiXin, language = CjkLanguage.CHINESE)
        val kaiXinBroken = CjkLyricWordSegmenter.segment(kaiXin, language = CjkLanguage.CHINESE, softBreakAfter = booleanArrayOf(true))
        println("ZH 开心 normal=$kaiXinNormal softBreak=$kaiXinBroken")
        assertEquals(listOf("开心"), kaiXinNormal)
        assertEquals(listOf("开", "心"), kaiXinBroken)

        val phrase = "那一天花落"
        val softBreak = BooleanArray(phrase.length - 1) { it == 2 } // 在 `天|花` 之间打软断句
        val broken = CjkLyricWordSegmenter.segment(phrase, language = CjkLanguage.CHINESE, softBreakAfter = softBreak)
        println("ZH 那一天|花落 (softBreak): $broken")
        assertFalse("softBreakAfter must prevent '天花': $broken", broken.contains("天花"))

        // 成语词库权重较高，测试用软断句在词典双半均存在时也能按 -10 惩罚生效（如 setTestDictionary）
        // 正常：27 + 21 - 107 = -59 > (75-107)+(75-107) = -64 -> 保持成语
        // 软断句：27 + 21 - 10 - 107 = -69 < -64 -> 拆分
        CjkLyricWordSegmenter.setTestDictionary(
            mapOf("测词" to 75, "成组" to 75, "测词成组" to 27),
            idioms = setOf("测词成组"),
        )
        assertEquals(listOf("测词成组"), CjkLyricWordSegmenter.segment("测词成组", language = CjkLanguage.CHINESE))
        assertEquals(
            listOf("测词", "成组"),
            CjkLyricWordSegmenter.segment(
                "测词成组",
                language = CjkLanguage.CHINESE,
                softBreakAfter = booleanArrayOf(false, true, false),
            ),
        )
        CjkLyricWordSegmenter.clearTestDictionary()
    }

    @Test
    fun `traditional chinese uses budoux zh hant and preserves original ranges`() {
        val tradMap = mapOf(
            '闊' to '阔',
            '燈' to '灯',
            '闌' to '阑',
            '處' to '处',
            '驀' to '蓦',
            '翹' to '翘',
            '課' to '课',
            '楓' to '枫',
            '葉' to '叶',
            '歲' to '岁',
            '返' to '返',
            '復' to '复',
        )
        val simplify: (String) -> String = { s ->
            buildString(s.length) {
                for (ch in s) append(tradMap[ch] ?: ch)
            }
        }

        val line1 = "為你翹課的那一天花落的那一天"
        val r1 = CjkLyricWordSegmenter.segmentRanges(line1, language = CjkLanguage.CHINESE, simplify = simplify)
            .map { line1.substring(it.first, it.last + 1) }
        println("ZH-Hant 翹課: $r1")
        assertFalse("Traditional line must not produce '天花': $r1", r1.contains("天花"))

        val line2 = "燈火闌珊處驀然回首"
        val r2 = CjkLyricWordSegmenter.segmentRanges(line2, language = CjkLanguage.CHINESE, simplify = simplify)
            .map { line2.substring(it.first, it.last + 1) }
        assertEquals(listOf("燈火闌珊", "處", "驀然回首"), r2)

        val line3 = "一去不復返"
        val r3 = CjkLyricWordSegmenter.segmentRanges(line3, language = CjkLanguage.CHINESE, simplify = simplify)
            .map { line3.substring(it.first, it.last + 1) }
        assertEquals(listOf("一去不復返"), r3)
    }

    @Test
    fun `japanese icu plus budoux ja produces natural lyric tokens without swallowing particles`() {
        val cases = listOf(
            "桜の花びらが舞い散る",
            "ありがとう君と出会えてよかった",
            "サヨナラは言わないで",
            "いつまでも愛してる",
            "忘れないであの日の約束",
            "大丈夫きっとうまくいくよ",
            "君の笑顔が僕を強くする",
            "永遠に消えない光",
        )
        for (line in cases) {
            val seg = CjkLyricWordSegmenter.segment(line, language = CjkLanguage.JAPANESE)
            println("JA: $line -> ${seg.joinToString(" | ")}")
            assertEquals("Segments must reconstruct original line", line, seg.joinToString(""))
        }

        val arigatou = CjkLyricWordSegmenter.segment("ありがとう君と出会えてよかった", language = CjkLanguage.JAPANESE)
        assertFalse("Must not merge 'ありがとう君と': $arigatou", arigatou.any { it.contains("ありがとう君") })

        val wasurenai = CjkLyricWordSegmenter.segment("忘れないであの日の約束", language = CjkLanguage.JAPANESE)
        assertFalse("Must not merge '忘れないであの': $wasurenai", wasurenai.any { it.contains("あの") && it.contains("忘れ") })

        val daijoubu = CjkLyricWordSegmenter.segment("大丈夫きっとうまくいくよ", language = CjkLanguage.JAPANESE)
        assertFalse("Must not merge '大丈夫きっと': $daijoubu", daijoubu.any { it.contains("大丈夫") && it.contains("きっと") })

        val egao = CjkLyricWordSegmenter.segment("君の笑顔が僕を強くする", language = CjkLanguage.JAPANESE)
        assertTrue("Must keep '笑顔' intact: $egao", egao.contains("笑顔"))

        val sayonara = CjkLyricWordSegmenter.segment("サヨナラは言わないで", language = CjkLanguage.JAPANESE)
        assertTrue("Must keep 'サヨナラ' intact: $sayonara", sayonara.contains("サヨナラ"))

        val aishiteru = CjkLyricWordSegmenter.segment("いつまでも愛してる", language = CjkLanguage.JAPANESE)
        assertTrue("Must keep '愛してる' intact: $aishiteru", aishiteru.contains("愛してる"))

        val eien = CjkLyricWordSegmenter.segment("永遠に消えない光", language = CjkLanguage.JAPANESE)
        assertTrue("Must keep '永遠' intact: $eien", eien.contains("永遠"))
        assertTrue("Must keep '消えない' intact: $eien", eien.contains("消えない"))

        assertTrue("Must keep '忘れないで' intact: $wasurenai", wasurenai.contains("忘れないで"))
        assertTrue("Must keep '言わないで' intact: $sayonara", sayonara.contains("言わないで"))
        assertTrue("Must keep '出会えて' intact: $arigatou", arigatou.contains("出会えて"))
        assertTrue("Must keep 'よかった' intact: $arigatou", arigatou.contains("よかった"))
        assertTrue("Must keep '強く' intact: $egao", egao.contains("強く"))
    }

    @Test
    fun `korean keeps natural eojeol and splits overlong runs cleanly`() {
        val line1 = "사랑해 너를 영원히 기억할게"
        val s1 = CjkLyricWordSegmenter.segment(line1, language = CjkLanguage.KOREAN)
        println("KO: $line1 -> ${s1.joinToString(" | ")}")
        assertEquals(listOf("사랑해", " ", "너를", " ", "영원히", " ", "기억할게"), s1)

        val line2 = "보고 싶어"
        val s2 = CjkLyricWordSegmenter.segment(line2, language = CjkLanguage.KOREAN)
        assertEquals(listOf("보고", " ", "싶어"), s2)

        // >7 音节无空格谚文串安全切分，单段 <= 7
        val longKo = "사랑해요영원히기억할게요"
        val s3 = CjkLyricWordSegmenter.segment(longKo, language = CjkLanguage.KOREAN)
        println("KO long: $longKo -> ${s3.joinToString(" | ")}")
        assertEquals(longKo, s3.joinToString(""))
        assertTrue("Each Korean segment must be <= 7 syllables: $s3", s3.all { it.length <= CjkLyricWordSegmenter.MAX_KO_WORD_LENGTH })
        assertTrue(s3.size >= 2)
    }

    @Test
    fun `hld1 pos-filtered dictionary retains modern lyric words and drops noise`() {
        assertTrue(CjkLyricWordSegmenter.isLoaded)
        val count = CjkLyricWordSegmenter.dictionaryWordCountForTest()
        println("HLD1 loaded word count: $count")
        assertTrue("Expected POS-filtered dictionary count ~165k, got $count", count in 160_000..175_000)

        val coreLyricWords = listOf(
            "牵手", "救赎", "白月光", "明白", "阳光", "黎明", "释怀", "桑田",
            "晴天", "星星", "放不下", "回不去", "暴风雨", "安全感", "蒲公英",
            "满天星", "天青色", "发如雪", "听不见", "想不起", "一眨眼",
        )
        for (word in coreLyricWords) {
            assertTrue("Expected '$word' in HLD1 dictionary", CjkLyricWordSegmenter.hasDictionaryWordForTest(word))
            val seg = CjkLyricWordSegmenter.segment(word, language = CjkLanguage.CHINESE)
            assertEquals("Expected '$word' intact, got $seg", listOf(word), seg)
        }
        // `那一刻` 仍保留在 HLD1 词库中（pos=r, weight=8，与清洗前一致）；受 BudouX 边界惩罚影响单独切分为 [那, 一刻]。
        assertTrue("Expected '那一刻' in HLD1 dictionary", CjkLyricWordSegmenter.hasDictionaryWordForTest("那一刻"))

        val noiseWords = listOf("五氧化二磷", "胎盘球蛋白", "河北省政府", "第七十三回", "史桂堂")
        for (noise in noiseWords) {
            assertFalse("Expected noise '$noise' dropped from HLD1 dictionary", CjkLyricWordSegmenter.hasDictionaryWordForTest(noise))
        }
        // `史桂堂` 已被词典剔除；作为 3 字未知串单独送入时，finalseg HMM 会按人名概率合并（非词典命中）。
        for (noise in noiseWords - "史桂堂") {
            val seg = CjkLyricWordSegmenter.segment(noise, language = CjkLanguage.CHINESE)
            assertFalse("Expected noise '$noise' not emitted as single token, got $seg", seg == listOf(noise))
        }
    }

    @Test
    fun `all dictionary xz assets have tightened lzma2 dictionary headers`() {
        val limits = mapOf(
            "zh_lyric_words.xz" to 1024 * 1024,
            "zh_hmm.xz" to 512 * 1024,
            "budoux_zh_hans.xz" to 128 * 1024,
            "budoux_zh_hant.xz" to 128 * 1024,
            "budoux_ja.xz" to 64 * 1024,
        )
        val baseDir = listOf(
            java.io.File("src/main/assets/dictionary"),
            java.io.File("app/src/main/assets/dictionary"),
        ).firstOrNull { it.isDirectory }
            ?: error("Could not locate dictionary assets directory")

        for ((name, maxDictBytes) in limits) {
            val file = java.io.File(baseDir, name)
            assertTrue("Missing dictionary asset: ${file.path}", file.isFile)
            val raw = file.readBytes()
            val actualDictBytes = readXzLzma2DictSize(raw)
            assertTrue(
                "$name LZMA2 dict_size=$actualDictBytes exceeds limit=$maxDictBytes",
                actualDictBytes in 1..maxDictBytes,
            )
            if (name != "zh_lyric_words.xz") {
                assertTrue(
                    "$name LZMA2 dict_size=$actualDictBytes exceeds 512 KiB cap",
                    actualDictBytes <= 512 * 1024,
                )
            }
        }
    }

    @Test
    fun `softBreakAfter normalizes all-false and isolates distinct break signatures in cache`() {
        val text = "开心"
        val normal = CjkLyricWordSegmenter.segmentRanges(text, language = CjkLanguage.CHINESE, softBreakAfter = null)
        val allFalse = CjkLyricWordSegmenter.segmentRanges(
            text,
            language = CjkLanguage.CHINESE,
            softBreakAfter = booleanArrayOf(false),
        )
        val broken1 = CjkLyricWordSegmenter.segmentRanges(
            text,
            language = CjkLanguage.CHINESE,
            softBreakAfter = booleanArrayOf(true),
        )
        val broken2 = CjkLyricWordSegmenter.segmentRanges(
            text,
            language = CjkLanguage.CHINESE,
            softBreakAfter = booleanArrayOf(true),
        )
        assertEquals(normal, allFalse)
        assertEquals(listOf(0..1), normal.map { it.first..it.last })
        assertEquals(listOf(0..0, 1..1), broken1.map { it.first..it.last })
        assertEquals(broken1, broken2)

        // 含冒号与数字前缀的文本不得与软断句键碰撞
        val tricky = "0:开心"
        val trickyNormal = CjkLyricWordSegmenter.segmentRanges(tricky, language = CjkLanguage.CHINESE, softBreakAfter = null)
        val trickyBroken = CjkLyricWordSegmenter.segmentRanges(
            tricky,
            language = CjkLanguage.CHINESE,
            softBreakAfter = booleanArrayOf(false, false, true),
        )
        assertFalse("Soft break key must not collide with normal key", trickyNormal == trickyBroken)
    }

    private fun readXzLzma2DictSize(raw: ByteArray): Int {
        assertTrue("Too short for XZ stream header", raw.size > 20)
        // XZ stream header = 12 bytes; block header starts at offset 12
        val headerSize = ((raw[12].toInt() and 0xFF) + 1) * 4
        var idx = 14 // skip headerSize (1) + flags (1)
        val flags = raw[13].toInt() and 0xFF
        fun skipVli() {
            while ((raw[idx++].toInt() and 0x80) != 0) {
                assertTrue(idx < 12 + headerSize)
            }
        }
        if ((flags and 0x40) != 0) skipVli()
        if ((flags and 0x80) != 0) skipVli()
        val filterId = raw[idx++].toInt() and 0xFF
        assertEquals("Expected LZMA2 filter (0x21)", 0x21, filterId)
        val propsSize = raw[idx++].toInt() and 0xFF
        assertEquals("Expected 1-byte LZMA2 props", 1, propsSize)
        val props = raw[idx].toInt() and 0x3F
        if (props == 40) return Int.MAX_VALUE
        return (2 or (props and 1)) shl (props / 2 + 11)
    }
}
