/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.source

import com.juren233.hyperlyricsenhanced.common.lyric.AppleNativeCompanionCodec
import com.juren233.hyperlyricsenhanced.common.lyric.AppleNativeCompanionLine
import com.juren233.hyperlyricsenhanced.common.lyric.LyricMetadataKeys
import com.juren233.hyperlyricsenhanced.common.lyric.OnlineSourceContentStatesCodec
import com.juren233.hyperlyricsenhanced.lyric.LrcLine
import com.juren233.hyperlyricsenhanced.lyric.model.LyricWord
import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.model.Song
import com.juren233.hyperlyricsenhanced.lyric.model.lyricMetadataOf
import com.juren233.hyperlyricsenhanced.online.model.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 当前歌词来自三方（原生逐行自动升级成三方逐字，或用户手动换了歌词源）时：
 * - 翻译、发音默认跟着歌词源一对一；
 * - 在翻译 / 发音切换里手选「Apple Music 原生」时显示 Apple 自己的译文 / 发音（按行对到当前歌词上），
 *   弹窗也不提示暂无；
 * - 手选其他来源照旧；
 * - 手选之后 Apple 的译文 / 发音才到，也会重新合成，不用再选一次或切歌。
 *
 * 每个用例按 [LyriconSource.handleAppleSong] 的顺序走真实的状态与合并代码（[LyriconPublication]、
 * [mergeMissingLyricsSupplementMetadata]、[appleNativeContentChangedUnderSupplement]），再用翻译落地时
 * 取到的歌曲交给 [OnlineTranslationSelection] 组合，与 LyriconSourceOnlineApply 的
 * captureTranslationApplySnapshot → composeMatched 一致。
 */
class AppleNativeTranslationAcrossLyricsSourcesTest {
    /** 一首歌的 Apple 原生内容：外文歌带中文译文；日文歌另带罗马音发音。歌词为测试自拟。 */
    private data class Track(
        val id: String,
        val name: String,
        val texts: List<String>,
        val translations: List<String>,
        val pronunciations: List<String>? = null,
    ) {
        val begins = listOf(15_790L, 21_910L, 27_130L, 32_650L)
        val ends = listOf(21_910L, 27_130L, 32_650L, 36_000L)
    }

    private val english = Track(
        id = "1833384255",
        name = "Everything Goes On",
        texts = listOf(
            "Morning light is spilling over quiet streets",
            "Every step I take is leading back to you",
            "Hold the moment, let the worry fade away",
            "We keep moving on and on",
        ),
        translations = listOf(
            "晨光洒满安静的街道",
            "我走的每一步都通向你",
            "抓住这一刻，让担忧散去",
            "我们一直向前走",
        ),
    )

    private val japanese = Track(
        id = "1556175419",
        name = "帰り道",
        texts = listOf(
            "きみと歩いた帰り道",
            "夕焼けがまだ消えない",
            "ことばにできないまま",
            "明日もここで待ってる",
        ),
        translations = listOf(
            "和你一起走过的归途",
            "晚霞还没有消散",
            "依旧说不出口",
            "明天也在这里等你",
        ),
        pronunciations = listOf(
            "kimi to aruita kaerimichi",
            "yuuyake ga mada kienai",
            "kotoba ni dekinai mama",
            "ashita mo koko de matteru",
        ),
    )

    private val thirdPartySources = listOf(Source.AMLL, Source.LB, Source.QM, Source.NE, Source.KUWO, Source.KUGOU)

    // ---------- 原生歌词：基线 ----------

    @Test
    fun `native lyrics with Apple native translation selected show Apple translation`() {
        val flow = AppleFlow()
        flow.deliver(nativeSong(english, translated = false))
        flow.deliver(nativeSong(english, translated = true))

        val result = flow.composeWith(appleNativeTranslation())

        assertAppleTranslationOnEveryLine(english, result)
        assertAppleNativeReported(result, translation = true)
    }

    // ---------- 翻译：当前歌词来自三方 ----------

    @Test
    fun `third party lyrics default translation still follows the lyrics source`() {
        forEachThirdPartyLyrics(english) { label, source, flow ->
            val result = flow.composeWith(nothingSelected(), onlineLines = allSourceLines(english))

            assertEquals(label, source.name, result.song.metadata?.getString(LyricMetadataKeys.ONLINE_TRANSLATION_SOURCE))
            result.song.lyrics.orEmpty().forEachIndexed { i, line ->
                assertEquals("$label 默认 第 ${i + 1} 行", sourceTranslation(source, i), line.translation)
            }
        }
    }

    @Test
    fun `third party lyrics with Apple native translation picked show Apple translation`() {
        forEachThirdPartyLyrics(english) { label, _, flow ->
            val result = flow.composeWith(appleNativeTranslation(), onlineLines = allSourceLines(english))

            assertAppleTranslationOnEveryLine(english, result, "$label 手选 Apple 原生")
            assertAppleNativeReported(result, translation = true, label = label)
        }
    }

    @Test
    fun `third party lyrics with another translation source picked show that source`() {
        forEachThirdPartyLyrics(english) { label, source, flow ->
            val other = thirdPartySources.first { it != source }

            val result = flow.composeWith(
                nothingSelected(),
                onlineLines = allSourceLines(english),
                forcedTranslationSource = other,
            )

            result.song.lyrics.orEmpty().forEachIndexed { i, line ->
                assertEquals("$label 手选 $other 第 ${i + 1} 行", sourceTranslation(other, i), line.translation)
            }
            val states = contentStates(result)
            thirdPartySources.forEach { candidate ->
                assertTrue("$label 翻译切换里 $candidate 不应提示暂无翻译", states[candidate.name]?.hasTranslation == true)
            }
        }
    }

    @Test
    fun `Apple translation that arrives after the upgrade is used once Apple native is picked`() {
        val flow = AppleFlow(authoritativeSource = Source.NE, lineToWordReplaced = true)
        flow.deliver(nativeSong(english, translated = false))
        flow.deliver(wordTimedSupplement(english, Source.NE))
        // Apple 带译文的原生歌词晚于逐字歌词到达：正文保留逐字，译文要留着给手选用。
        flow.deliver(nativeSong(english, translated = true))

        val result = flow.composeWith(appleNativeTranslation(), onlineLines = allSourceLines(english))

        assertEquals(Source.NE.name, flow.currentLyricsSource())
        assertAppleTranslationOnEveryLine(english, result)
    }

    @Test
    fun `upgraded lyrics split differently get Apple translation on the lines that line up`() {
        val flow = AppleFlow(authoritativeSource = Source.NE, lineToWordReplaced = true)
        flow.deliver(nativeSong(english, translated = false))
        flow.deliver(nativeSong(english, translated = true))
        // 网易把第 1 句拆成两行，其余三句与 Apple 一一对应。
        val split = supplement(
            english,
            Source.NE,
            listOf(
                wordLine(15_790L, 18_800L, "Morning light is spilling"),
                wordLine(18_800L, 21_910L, "over quiet streets"),
            ) + (1..3).map { i -> wordLine(english.begins[i] + 150L, english.ends[i] + 150L, english.texts[i]) },
        )
        flow.deliver(split)

        val lines = flow.composeWith(appleNativeTranslation()).song.lyrics.orEmpty()

        assertEquals(5, lines.size)
        assertEquals(english.translations[1], lines[2].translation)
        assertEquals(english.translations[2], lines[3].translation)
        assertEquals(english.translations[3], lines[4].translation)
    }

    // ---------- 发音：当前歌词来自三方 ----------

    @Test
    fun `third party lyrics default pronunciation still follows the lyrics source`() {
        forEachThirdPartyLyrics(japanese) { label, source, flow ->
            val result = flow.composeWith(nothingSelected(), onlineLines = allSourceLines(japanese))

            assertEquals(label, source.name, result.song.metadata?.getString(LyricMetadataKeys.ONLINE_PRONUNCIATION_SOURCE))
            result.song.lyrics.orEmpty().forEachIndexed { i, line ->
                assertEquals("$label 默认发音 第 ${i + 1} 行", sourcePronunciation(source, i), line.roma)
            }
        }
    }

    @Test
    fun `third party lyrics with Apple native pronunciation picked show Apple pronunciation`() {
        forEachThirdPartyLyrics(japanese) { label, _, flow ->
            val result = flow.composeWith(appleNativePronunciation(), onlineLines = allSourceLines(japanese))

            assertApplePronunciationOnEveryLine(result, "$label 手选 Apple 原生发音")
            assertAppleNativeReported(result, pronunciation = true, label = label)
        }
    }

    @Test
    fun `third party lyrics with another pronunciation source picked show that source`() {
        forEachThirdPartyLyrics(japanese) { label, source, flow ->
            val other = thirdPartySources.first { it != source }

            val result = flow.composeWith(
                nothingSelected(),
                onlineLines = allSourceLines(japanese),
                forcedPronunciationSource = other,
            )

            result.song.lyrics.orEmpty().forEachIndexed { i, line ->
                assertEquals("$label 手选发音 $other 第 ${i + 1} 行", sourcePronunciation(other, i), line.roma)
            }
        }
    }

    // ---------- 手选之后 Apple 内容才到：自动重新合成 ----------

    @Test
    fun `Apple translation arriving after Apple native was picked is shown without picking again`() {
        forEachThirdPartyLyrics(english, nativeTranslatedBeforeSwitch = false) { label, _, flow ->
            // 用户已在翻译切换里选了「Apple Music 原生」，此时 Apple 的译文还没到。
            val before = flow.composeWith(appleNativeTranslation(), onlineLines = allSourceLines(english))
            assertFalse("$label 译文到之前", contentStates(before)[OnlineSourceOverride.APPLE_NATIVE]?.hasTranslation == true)

            val refresh = flow.deliver(nativeSong(english, translated = true))

            assertTrue("$label Apple 译文到达后要重新合成", refresh)
            val after = flow.composeWith(appleNativeTranslation(), onlineLines = allSourceLines(english))
            assertAppleTranslationOnEveryLine(english, after, "$label 译文晚到")
            assertAppleNativeReported(after, translation = true, label = label)
        }
    }

    @Test
    fun `Apple pronunciation arriving after Apple native was picked is shown without picking again`() {
        forEachThirdPartyLyrics(japanese, nativeTranslatedBeforeSwitch = false) { label, _, flow ->
            val before = flow.composeWith(appleNativePronunciation(), onlineLines = allSourceLines(japanese))
            assertFalse("$label 发音到之前", contentStates(before)[OnlineSourceOverride.APPLE_NATIVE]?.hasPronunciation == true)

            val refresh = flow.deliver(nativeSong(japanese, translated = true))

            assertTrue("$label Apple 发音到达后要重新合成", refresh)
            val after = flow.composeWith(appleNativePronunciation(), onlineLines = allSourceLines(japanese))
            assertApplePronunciationOnEveryLine(after, "$label 发音晚到")
            assertAppleNativeReported(after, pronunciation = true, label = label)
        }
    }

    @Test
    fun `repeated Apple callbacks without new content do not recompose`() {
        forEachThirdPartyLyrics(english) { label, _, flow ->
            assertFalse("$label 同样内容重发", flow.deliver(nativeSong(english, translated = true)))
        }
        // 当前就是原生歌词时，译文到达走原有的原生歌词更新流程，不另外重算。
        val nativeFlow = AppleFlow()
        nativeFlow.deliver(nativeSong(english, translated = false))
        assertFalse("原生歌词", nativeFlow.deliver(nativeSong(english, translated = true)))
    }

    @Test
    fun `in-app Apple song reports Apple translation arriving under third party lyrics`() {
        val slot = AppleInAppSong()
        val hasNative: (Song?) -> Boolean = { it != null && !it.isSupplement() && !it.lyrics.isNullOrEmpty() }
        val isSupplement: (Song?) -> Boolean = { it?.isSupplement() == true }
        slot.accept(nativeSong(english, translated = false), hasNative, isSupplement)
        slot.acceptSupplement(
            lineTimedSupplement(english, Source.QM),
            ConfirmedLyricsSourceSelection(songId = english.id, source = Source.QM.name),
        )

        val arrived = slot.accept(nativeSong(english, translated = true), hasNative, isSupplement)
        val repeated = slot.accept(nativeSong(english, translated = true), hasNative, isSupplement)

        assertEquals(AppleInAppSong.Update.SAME_TRACK, arrived.update)
        assertTrue("应用内：Apple 译文到达要重新合成", arrived.nativeContentChanged)
        assertFalse("应用内：同样内容重发不重算", repeated.nativeContentChanged)
        assertEquals(Source.QM.name, slot.song()?.metadata?.getString(LyricMetadataKeys.APPLE_MISSING_LYRICS_SOURCE))
        val composed = requireNotNull(
            OnlineTranslationSelection(control = appleNativeTranslation()).compose(
                latestNativeSong = requireNotNull(slot.song()),
                currentPublishedSong = null,
                appleNativeSong = slot.nativeSong(),
            ),
        )
        assertAppleTranslationOnEveryLine(english, composed, "应用内")
    }

    // ---------- 手选那一刻发出的内容 ----------

    @Test
    fun `picking Apple native translation never emits a step without Apple translation`() {
        forEachThirdPartyLyrics(english) { label, _, flow ->
            val published = flow.composeWith(nothingSelected(), onlineLines = allSourceLines(english)).song

            val emitted = flow.pickAppleNative(published, translation = true, onlineLines = allSourceLines(english))

            assertEquals("$label 立即还原一次 + 重新合成一次", 2, emitted.size)
            emitted.forEachIndexed { step, song ->
                song.lyrics.orEmpty().forEachIndexed { i, line ->
                    assertEquals("$label 第 ${step + 1} 次发出 第 ${i + 1} 行", english.translations[i], line.translation)
                }
            }
        }
    }

    @Test
    fun `picking Apple native pronunciation never emits a step without Apple pronunciation`() {
        forEachThirdPartyLyrics(japanese) { label, _, flow ->
            val published = flow.composeWith(nothingSelected(), onlineLines = allSourceLines(japanese)).song

            val emitted = flow.pickAppleNative(published, translation = false, onlineLines = allSourceLines(japanese))

            assertEquals("$label 立即还原一次 + 重新合成一次", 2, emitted.size)
            emitted.forEachIndexed { step, song ->
                song.lyrics.orEmpty().forEachIndexed { i, line ->
                    assertEquals("$label 第 ${step + 1} 次发出 第 ${i + 1} 行", japanese.pronunciations!![i], line.roma)
                }
            }
        }
    }

    // ---------- 切歌 ----------

    @Test
    fun `song change never borrows the previous song's Apple translation`() {
        val flow = AppleFlow(authoritativeSource = Source.NE, lineToWordReplaced = true)
        flow.deliver(nativeSong(english, translated = true))
        // 切到另一首：Apple 进程从缓存恢复的是这首的逐字歌词，这首的原生译文还没到。
        flow.deliver(wordTimedSupplement(english, Source.NE, id = "6814997402"))

        val result = flow.composeWith(appleNativeTranslation())

        result.song.lyrics.orEmpty().forEach { line ->
            assertTrue("不能用上一首的 Apple 译文: ${line.translation}", line.translation !in english.translations)
        }
    }

    // ---------- 切歌：缓存恢复的补充歌词先到，Apple 原生歌曲还没到 ----------

    @Test
    fun `cached lyrics restored on track change show Apple translation before Apple native arrives`() {
        thirdPartySources.forEach { source ->
            val flow = restoredFromCache(english, previous = japanese, source = source)

            val result = flow.composeWith(appleNativeTranslation(), onlineLines = allSourceLines(english))

            assertAppleTranslationOnEveryLine(english, result, "缓存恢复 $source 手选 Apple 原生")
            assertAppleNativeReported(result, translation = true, label = "缓存恢复 $source")
        }
    }

    @Test
    fun `cached lyrics restored on track change show Apple pronunciation before Apple native arrives`() {
        thirdPartySources.forEach { source ->
            val flow = restoredFromCache(japanese, previous = english, source = source)

            val result = flow.composeWith(appleNativePronunciation(), onlineLines = allSourceLines(japanese))

            assertApplePronunciationOnEveryLine(result, "缓存恢复 $source 手选 Apple 原生发音")
            assertAppleNativeReported(result, pronunciation = true, label = "缓存恢复 $source")
        }
    }

    @Test
    fun `picking Apple native right after a cache restore emits Apple content on every step`() {
        thirdPartySources.forEach { source ->
            val translationFlow = restoredFromCache(english, previous = japanese, source = source)
            val published = translationFlow.composeWith(nothingSelected(), onlineLines = allSourceLines(english)).song
            translationFlow.pickAppleNative(published, translation = true, onlineLines = allSourceLines(english))
                .forEachIndexed { step, song ->
                    song.lyrics.orEmpty().forEachIndexed { i, line ->
                        assertEquals("缓存恢复 $source 第 ${step + 1} 次发出 第 ${i + 1} 行", english.translations[i], line.translation)
                    }
                }

            val pronunciationFlow = restoredFromCache(japanese, previous = english, source = source)
            val publishedJapanese = pronunciationFlow.composeWith(nothingSelected(), onlineLines = allSourceLines(japanese)).song
            pronunciationFlow.pickAppleNative(publishedJapanese, translation = false, onlineLines = allSourceLines(japanese))
                .forEachIndexed { step, song ->
                    song.lyrics.orEmpty().forEachIndexed { i, line ->
                        assertEquals("缓存恢复 $source 发音 第 ${step + 1} 次发出 第 ${i + 1} 行", japanese.pronunciations!![i], line.roma)
                    }
                }
        }
    }

    @Test
    fun `cached lyrics restored on track change keep the lyrics source translation by default`() {
        thirdPartySources.forEach { source ->
            val flow = restoredFromCache(english, previous = japanese, source = source)

            val result = flow.composeWith(nothingSelected(), onlineLines = allSourceLines(english))

            result.song.lyrics.orEmpty().forEachIndexed { i, line ->
                assertEquals("缓存恢复 $source 默认 第 ${i + 1} 行", sourceTranslation(source, i), line.translation)
            }
        }
    }

    @Test
    fun `Apple native arriving after a cache restore only recomposes when its content differs`() {
        val same = restoredFromCache(english, previous = japanese, source = Source.NE)
        assertFalse("原生先到无译文版本，不重算", same.deliver(nativeSong(english, translated = false)))
        assertFalse("原生带同样译文，不重算", same.deliver(nativeSong(english, translated = true)))
        assertAppleTranslationOnEveryLine(english, same.composeWith(appleNativeTranslation(), onlineLines = allSourceLines(english)))

        val changed = restoredFromCache(english, previous = japanese, source = Source.NE)
        val updated = nativeSong(english, translated = true).let { song ->
            song.copy(lyrics = song.lyrics.orEmpty().map { it.copy(translation = "更新后的 ${it.translation}") })
        }
        assertTrue("原生译文与缓存里的不同，要重算", changed.deliver(updated))
        changed.composeWith(appleNativeTranslation(), onlineLines = allSourceLines(english)).song.lyrics.orEmpty()
            .forEachIndexed { i, line -> assertEquals("第 ${i + 1} 行用最新的 Apple 译文", "更新后的 ${english.translations[i]}", line.translation) }
    }

    @Test
    fun `cached lyrics of another song never lend their Apple translation`() {
        val flow = AppleFlow(authoritativeSource = Source.NE, lineToWordReplaced = true)
        flow.deliver(nativeSong(japanese, translated = true))
        // 缓存里带的是另一首歌的 Apple 原生内容：不能用到这首上。
        flow.deliver(cachedSupplement(english, Source.NE, companionOf = japanese))

        val result = flow.composeWith(appleNativeTranslation(), onlineLines = allSourceLines(english))

        result.song.lyrics.orEmpty().forEach { line ->
            assertTrue("不能用别的歌的 Apple 译文: ${line.translation}", line.translation !in japanese.translations)
        }
    }

    // ---------- helpers ----------

    /**
     * 按 handleAppleSong 的顺序驱动真实的 [LyriconPublication] 与 [mergeMissingLyricsSupplementMetadata]：
     * 记下上一份原生歌曲；非补充歌曲 rememberNative；同曲按已确认来源合并；切歌时 beginAppleTrack；
     * 最后 acceptAppleInput。返回 handleAppleSong 据以重新合成的判定。
     */
    private inner class AppleFlow(
        private val authoritativeSource: Source? = null,
        private val manualSourceReplacesNative: Boolean = false,
        private val lineToWordReplaced: Boolean = false,
    ) {
        val publication = LyriconPublication()

        fun deliver(incoming: Song): Boolean {
            val previous = publication.currentAppleSong
            val previousNative = publication.currentAppleNativeSong
            if (!incoming.isSupplement()) publication.rememberNative(incoming)
            val sameTrack = previous != null && previous.id == incoming.id
            val merged = mergeMissingLyricsSupplementMetadata(
                previousSong = previous,
                incomingSong = incoming,
                sameTrack = sameTrack,
                authoritativeSource = authoritativeSource?.name?.takeIf { sameTrack },
                manualSourceReplacesNative = manualSourceReplacesNative,
                lineToWordReplaced = lineToWordReplaced,
            )!!
            val nativeContentChanged = sameTrack &&
                appleNativeContentChangedUnderSupplement(previousNative, incoming, merged)
            if (!sameTrack) publication.beginAppleTrack(incoming.takeUnless { it.isSupplement() })
            publication.acceptAppleInput(merged, !merged.isSupplement() && !merged.lyrics.isNullOrEmpty())
            if (merged.isSupplement() && authoritativeSource != null) {
                publication.confirmLyricsSource(
                    ConfirmedLyricsSourceSelection(songId = merged.id!!, source = authoritativeSource.name),
                )
            }
            return nativeContentChanged
        }

        /**
         * 与 LyriconSourceDirectBridgeCallbacks.restoreAppleNativeOnlineContent 一致：已发布内容与当前歌词不同时，
         * 先在已发布内容上立即换成「Apple Music 原生」并发出；随后重排的检索按手选状态重新合成再发出。
         * 返回依次发出的歌曲。
         */
        fun pickAppleNative(
            published: Song,
            translation: Boolean,
            onlineLines: Map<Source, List<LrcLine>>,
        ): List<Song> {
            val base = requireNotNull(publication.currentAppleSong)
            val emitted = mutableListOf<Song>()
            if (OnlineSourceOverride.changesContent(base, published)) {
                emitted += restoreAppleNativeContent(
                    published = published,
                    currentSong = base,
                    appleNativeSong = publication.currentAppleNativeSong?.takeIf { it.id == base.id },
                    translation = translation,
                )
            }
            val control = if (translation) appleNativeTranslation() else appleNativePronunciation()
            emitted += composeWith(control, onlineLines = onlineLines).song
            return emitted
        }

        fun currentLyricsSource(): String? =
            publication.currentAppleSong?.metadata?.getString(LyricMetadataKeys.APPLE_MISSING_LYRICS_SOURCE)

        /** 与 captureTranslationApplySnapshot 取到的基准歌曲和原生歌曲相同，再走 composeMatched。 */
        fun composeWith(
            control: OnlineSourceControl,
            onlineLines: Map<Source, List<LrcLine>> = emptyMap(),
            forcedTranslationSource: Source? = null,
            forcedPronunciationSource: Source? = null,
        ): OnlineTranslationMatcher.Result {
            val base = requireNotNull(publication.currentAppleSong)
            val selection = OnlineTranslationSelection(
                onlineLinesBySource = onlineLines,
                sourceOrder = onlineLines.keys.toList(),
                forcedTranslationSource = forcedTranslationSource,
                forcedPronunciationSource = forcedPronunciationSource,
                pronunciationRequested = true,
                control = control,
            )
            return requireNotNull(
                selection.compose(
                    latestNativeSong = base,
                    currentPublishedSong = null,
                    // 与 captureTranslationApplySnapshot 一致：同曲的 currentAppleNativeSong。
                    appleNativeSong = publication.currentAppleNativeSong?.takeIf { it.id == base.id },
                ),
            )
        }
    }

    /**
     * 上一首 [previous] 播完切到 [track]：Apple Music 先从缓存恢复这首的三方逐字歌词（补充歌词），
     * 缓存里带着上次 Apple 原生歌词的译文与发音；这首的 Apple 原生歌曲还没到。
     */
    private fun restoredFromCache(track: Track, previous: Track, source: Source) =
        AppleFlow(authoritativeSource = source, lineToWordReplaced = true).apply {
            deliver(nativeSong(previous, translated = true))
            deliver(cachedSupplement(track, source))
        }

    /** 缓存恢复的补充歌词：与插件发布的一样，带 [companionOf] 那首 Apple 原生歌词的各行内容。 */
    private fun cachedSupplement(track: Track, source: Source, companionOf: Track = track): Song {
        val song = wordTimedSupplement(track, source)
        val companion = AppleNativeCompanionCodec.encode(
            companionOf.texts.indices.map { i ->
                AppleNativeCompanionLine(
                    begin = companionOf.begins[i],
                    text = companionOf.texts[i],
                    translation = companionOf.translations[i],
                    roma = companionOf.pronunciations?.get(i),
                )
            },
        )
        val entries = song.metadata.orEmpty().entries.map { it.key to it.value } +
            (LyricMetadataKeys.APPLE_NATIVE_COMPANION to companion)
        return song.copy(metadata = lyricMetadataOf(*entries.toTypedArray()))
    }

    /** 来源弹窗开启、本曲没手选（与 LyriconSourceOnlineTranslation.sourceControl() 一致）。 */
    private fun nothingSelected() = OnlineSourceControl(automaticFill = true)

    /** 在翻译切换里手选了「Apple Music 原生」（AppleManualSourceRequestState.selectNativeTranslation）。 */
    private fun appleNativeTranslation() = OnlineSourceControl(automaticFill = true, translationNativeOnly = true)

    /** 在发音切换里手选了「Apple Music 原生」（AppleManualSourceRequestState.selectNativePronunciation）。 */
    private fun appleNativePronunciation() = OnlineSourceControl(automaticFill = true, pronunciationNativeOnly = true)

    /**
     * 原生逐行之后，当前歌词换成三方：
     * - 自动升级：「原生逐行歌词转用三方逐字歌词」换上该来源的逐字歌词；
     * - 手动换源：「始终显示切换源按钮」下用户在歌词切换里选了该来源（逐行歌词）。
     * [nativeTranslatedBeforeSwitch] 为 false 时，Apple 的译文 / 发音在换源之前还没到。
     */
    private fun forEachThirdPartyLyrics(
        track: Track,
        nativeTranslatedBeforeSwitch: Boolean = true,
        block: (label: String, source: Source, flow: AppleFlow) -> Unit,
    ) {
        thirdPartySources.forEach { source ->
            val upgraded = AppleFlow(authoritativeSource = source, lineToWordReplaced = true).apply {
                deliver(nativeSong(track, translated = false))
                if (nativeTranslatedBeforeSwitch) deliver(nativeSong(track, translated = true))
                deliver(wordTimedSupplement(track, source))
            }
            val switched = AppleFlow(authoritativeSource = source, manualSourceReplacesNative = true).apply {
                deliver(nativeSong(track, translated = false))
                if (nativeTranslatedBeforeSwitch) deliver(nativeSong(track, translated = true))
                deliver(lineTimedSupplement(track, source))
            }
            listOf("自动升级到 $source" to upgraded, "手动换歌词源到 $source" to switched).forEach { (label, flow) ->
                assertEquals(label, source.name, flow.currentLyricsSource())
                block(label, source, flow)
            }
        }
    }

    private fun contentStates(result: OnlineTranslationMatcher.Result) = OnlineSourceContentStatesCodec.decode(
        result.song.metadata?.getString(LyricMetadataKeys.ONLINE_SOURCE_CONTENT_STATES),
    )

    private fun assertAppleNativeReported(
        result: OnlineTranslationMatcher.Result,
        translation: Boolean = false,
        pronunciation: Boolean = false,
        label: String = "",
    ) {
        val state = contentStates(result)[OnlineSourceOverride.APPLE_NATIVE]
        if (translation) {
            assertTrue("$label 翻译切换里「Apple Music 原生」不应提示暂无翻译", state?.hasTranslation == true)
        }
        if (pronunciation) {
            assertTrue("$label 发音切换里「Apple Music 原生」不应提示暂无发音", state?.hasPronunciation == true)
        }
    }

    private fun assertAppleTranslationOnEveryLine(
        track: Track,
        result: OnlineTranslationMatcher.Result,
        label: String = "",
    ) {
        val lines = result.song.lyrics.orEmpty()
        assertEquals("$label 行数", track.texts.size, lines.size)
        lines.forEachIndexed { index, line ->
            assertEquals("$label 第 ${index + 1} 行", track.translations[index], line.translation)
        }
    }

    private fun assertApplePronunciationOnEveryLine(result: OnlineTranslationMatcher.Result, label: String = "") {
        val lines = result.song.lyrics.orEmpty()
        assertEquals("$label 行数", japanese.texts.size, lines.size)
        lines.forEachIndexed { index, line ->
            assertEquals("$label 第 ${index + 1} 行", japanese.pronunciations!![index], line.roma)
        }
    }

    /** Apple 原生歌词：[translated] 为 true 时带 Apple 的译文（日文歌另带罗马音），否则只有正文。 */
    private fun nativeSong(track: Track, translated: Boolean) = Song(
        id = track.id,
        name = track.name,
        artist = "Artist",
        duration = 202_000L,
        metadata = lyricMetadataOf(
            LyricMetadataKeys.APPLE_LYRICS_CACHE_SOURCE to "apple",
            LyricMetadataKeys.APPLE_NATIVE_LYRICS_CONFIRMED to "true",
        ),
        lyrics = track.texts.indices.map { i ->
            RichLyricLine(
                begin = track.begins[i],
                end = track.ends[i],
                text = track.texts[i],
                translation = track.translations[i].takeIf { translated },
                roma = track.pronunciations?.get(i)?.takeIf { translated },
            )
        },
    )

    /** 自动升级换上的三方逐字歌词：时间与 Apple 相差一百多毫秒，行上不带译文和发音。 */
    private fun wordTimedSupplement(track: Track, source: Source, id: String = track.id) = supplement(
        track,
        source,
        track.texts.indices.map { i -> wordLine(track.begins[i] + 120L, track.ends[i] + 120L, track.texts[i]) },
        id = id,
    )

    /** 手动换的三方逐行歌词：时间与 Apple 略有偏差，行上不带译文和发音。 */
    private fun lineTimedSupplement(track: Track, source: Source) = supplement(
        track,
        source,
        track.texts.indices.map { i ->
            RichLyricLine(begin = track.begins[i] - 200L, end = track.ends[i] - 200L, text = track.texts[i])
        },
    )

    private fun wordLine(begin: Long, end: Long, text: String): RichLyricLine {
        val words = text.split(" ")
        val step = (end - begin) / words.size
        return RichLyricLine(
            begin = begin,
            end = end,
            text = text,
            words = words.mapIndexed { w, word ->
                LyricWord(begin = begin + step * w, end = begin + step * (w + 1), text = "$word ")
            },
        )
    }

    private fun supplement(track: Track, source: Source, lines: List<RichLyricLine>, id: String = track.id) = Song(
        id = id,
        name = track.name,
        artist = "Artist",
        duration = 202_000L,
        metadata = lyricMetadataOf(
            LyricMetadataKeys.APPLE_MISSING_LYRICS_SUPPLEMENT to "true",
            LyricMetadataKeys.APPLE_MISSING_LYRICS_SOURCE to source.name,
        ),
        lyrics = lines,
    )

    /** 每个来源各自的在线译文（日文歌另带发音），与它的歌词同行同轴。 */
    private fun allSourceLines(track: Track): Map<Source, List<LrcLine>> = thirdPartySources.associateWith { source ->
        track.texts.indices.map { i ->
            LrcLine(
                startTimeMs = track.begins[i] + 120L,
                content = track.texts[i],
                translation = sourceTranslation(source, i),
                romanization = sourcePronunciation(source, i).takeIf { track.pronunciations != null },
            )
        }
    }

    private fun sourceTranslation(source: Source, index: Int) = "${source.name} 的译文 ${index + 1}"

    private fun sourcePronunciation(source: Source, index: Int) = "${source.name.lowercase()} roma ${index + 1}"

    private fun Song.isSupplement(): Boolean =
        metadata?.getString(LyricMetadataKeys.APPLE_MISSING_LYRICS_SUPPLEMENT).toBoolean()
}
