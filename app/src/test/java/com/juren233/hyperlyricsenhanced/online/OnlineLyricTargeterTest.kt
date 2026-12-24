package com.juren233.hyperlyricsenhanced.online

import com.juren233.hyperlyricsenhanced.lyric.LrcLine
import com.juren233.hyperlyricsenhanced.online.model.LyricsLine
import com.juren233.hyperlyricsenhanced.online.model.SongSearchResult
import com.juren233.hyperlyricsenhanced.online.model.LyricsResult
import com.juren233.hyperlyricsenhanced.online.model.LyricsWord
import com.juren233.hyperlyricsenhanced.online.model.Source
import org.junit.Assert.assertEquals
import org.junit.Test

class OnlineLyricTargeterTest {

    @Test
    fun `exact version rejects cover artists and changed recordings despite matching title`() {
        fun matches(artist: String, duration: Long, title: String = "寂寞的恋人啊") =
            OnlineLyricTargeter.isExactVersionMatch(
                localTitle = "寂寞的恋人啊", localArtists = listOf("莫文蔚"), localDurationMs = 248_360,
                remoteTitle = title, remoteArtists = listOf(artist), remoteDurationMs = duration,
            )
        assertEquals(true, matches("莫文蔚", 248_000))
        assertEquals(false, matches("翻唱莫文蔚", 248_000))
        assertEquals(false, matches("莫文蔚", 260_000))
        assertEquals(false, matches("莫文蔚", 0))
        assertEquals(false, matches("莫文蔚", 248_000, "寂寞的恋人啊live"))
    }

    @Test
    fun `exact version requires nonempty exact artist credits but ignores their order`() {
        assertEquals(true, OnlineLyricTargeter.isExactVersionMatch(
            "song", listOf("a", "b"), 180_000, "song", listOf("b", "a"), 180_001,
        ))
        assertEquals(false, OnlineLyricTargeter.isExactVersionMatch(
            "song", listOf("a"), 180_000, "song", listOf("a", "b"), 180_001,
        ))
        assertEquals(false, OnlineLyricTargeter.isExactVersionMatch(
            "song", emptyList(), 180_000, "song", emptyList(), 180_001,
        ))
    }

    @Test
    fun `version labels cannot disappear through title bracket normalization`() {
        val studio = OnlineLyricTargeter.versionFeatures("Song")
        val live = OnlineLyricTargeter.versionFeatures("Song (Live)")
        assertEquals(listOf("live"), live)
        assertEquals(live, OnlineLyricTargeter.versionFeatures("Song（现场版）"))
        assertEquals(emptyList<String>(), OnlineLyricTargeter.versionFeatures("Olivia"))
        assertEquals(false, OnlineLyricTargeter.isExactVersionMatch(
            "song", listOf("artist"), 180_000, "song", listOf("artist"), 180_001, studio, live,
        ))
        assertEquals(true, OnlineLyricTargeter.isExactVersionMatch(
            "song", listOf("artist"), 180_000, "song", listOf("artist"), 180_001, live, live,
        ))
    }

    @Test
    fun `candidates with version labels the local title lacks are a different recording`() {
        val studio = OnlineLyricTargeter.versionFeatures("Young").toSet()
        assertEquals(true, OnlineLyricTargeter.hasExtraVersionFeatures(studio, "Young (KOYU Remix)"))
        assertEquals(true, OnlineLyricTargeter.hasExtraVersionFeatures(studio, "Young (Live)"))
        assertEquals(true, OnlineLyricTargeter.hasExtraVersionFeatures(studio, "Young（混音版）"))
        assertEquals(false, OnlineLyricTargeter.hasExtraVersionFeatures(studio, "Young"))
        assertEquals(false, OnlineLyricTargeter.hasExtraVersionFeatures(studio, "Young (Edit)"))
        assertEquals(false, OnlineLyricTargeter.hasExtraVersionFeatures(studio, "Young Hearts"))

        val remix = OnlineLyricTargeter.versionFeatures("Young (KOYU Remix)").toSet()
        assertEquals(false, OnlineLyricTargeter.hasExtraVersionFeatures(remix, "Young (KOYU Remix)"))
        assertEquals(false, OnlineLyricTargeter.hasExtraVersionFeatures(remix, "Young"))
    }

    @Test
    fun `netease preference searches netease first`() {
        assertEquals(
            listOf(Source.NE, Source.QM),
            OnlineLyricTargeter.resolveSourceOrder("com.apple.android.music", Source.NE)
        )
    }

    @Test
    fun `qq preference searches qq first`() {
        assertEquals(
            listOf(Source.QM, Source.NE),
            OnlineLyricTargeter.resolveSourceOrder("com.apple.android.music", Source.QM)
        )
    }

    @Test
    fun `strict source lookup does not fall back to the other provider`() {
        assertEquals(
            listOf(Source.QM),
            OnlineLyricTargeter.resolveSourceOrder(
                pkgName = "com.apple.android.music",
                preferredSource = Source.QM,
                fallbackToOtherSources = false
            )
        )
    }

    @Test
    fun `automatic order keeps the playing app preference`() {
        assertEquals(
            listOf(Source.NE, Source.QM),
            OnlineLyricTargeter.resolveSourceOrder("com.netease.cloudmusic", null)
        )
        assertEquals(
            listOf(Source.QM, Source.NE),
            OnlineLyricTargeter.resolveSourceOrder("com.tencent.qqmusic", null)
        )
        assertEquals(
            listOf(Source.QM, Source.NE),
            OnlineLyricTargeter.resolveSourceOrder("com.tencent.qqmusicpad", null)
        )
    }

    @Test
    fun `strict Kuwo and Kugou lookups stay on the requested provider`() {
        assertEquals(
            listOf(Source.KUWO),
            OnlineLyricTargeter.resolveSourceOrder(
                pkgName = "com.spotify.music",
                preferredSource = Source.KUWO,
                fallbackToOtherSources = false,
            )
        )
        assertEquals(
            listOf(Source.KUGOU),
            OnlineLyricTargeter.resolveSourceOrder(
                pkgName = "com.spotify.music",
                preferredSource = Source.KUGOU,
                fallbackToOtherSources = false,
            )
        )
    }

    @Test
    fun `strict source switch does not wait for unrelated status providers`() {
        assertEquals(
            false,
            OnlineLyricTargeter.shouldWaitForStatusOnlySources(
                candidateSourceCount = 1,
                statusOnlySourceCount = 3,
            )
        )
        assertEquals(
            true,
            OnlineLyricTargeter.shouldWaitForStatusOnlySources(
                candidateSourceCount = 4,
                statusOnlySourceCount = 0,
            )
        )
    }

    @Test
    fun `retries when Apple internal metadata differs`() {
        assertEquals(
            true,
            OnlineLyricTargeter.shouldRetryWithOriginalMetadata(
                "Kawakiwoameku",
                "Minami",
                "カワキヲアメク",
                "美波"
            )
        )
        assertEquals(
            false,
            OnlineLyricTargeter.shouldRetryWithOriginalMetadata(
                "カワキヲアメク",
                "美波",
                "カワキヲアメク",
                "美波"
            )
        )
    }

    @Test
    fun `searches Apple original metadata first when correction is enabled`() {
        assertEquals(
            listOf(true, false),
            OnlineLyricTargeter.resolveMetadataSearchOrder(
                preferOriginalMetadata = true,
                hasDistinctOriginalMetadata = true,
            )
        )
        assertEquals(
            listOf(false, true),
            OnlineLyricTargeter.resolveMetadataSearchOrder(
                preferOriginalMetadata = false,
                hasDistinctOriginalMetadata = true,
            )
        )
        assertEquals(
            listOf(false),
            OnlineLyricTargeter.resolveMetadataSearchOrder(
                preferOriginalMetadata = true,
                hasDistinctOriginalMetadata = false,
            )
        )
    }

    @Test
    fun `near miss requires exact title containment match`() {
        assertEquals(
            true,
            OnlineLyricTargeter.isStrongTitleMatch("reply", "reply")
        )
        assertEquals(
            true,
            OnlineLyricTargeter.isStrongTitleMatch("reply", "reply (tv size)")
        )
        assertEquals(
            false,
            OnlineLyricTargeter.isStrongTitleMatch("reply", "replay")
        )
        assertEquals(
            false,
            OnlineLyricTargeter.isStrongTitleMatch("", "reply")
        )
    }

    @Test
    fun `near miss requires duration within the strong identity tolerance`() {
        assertEquals(
            true,
            OnlineLyricTargeter.isStrongDurationMatch(269_342, 269_343)
        )
        assertEquals(
            true,
            OnlineLyricTargeter.isStrongDurationMatch(0, 269_343)
        )
        assertEquals(
            false,
            OnlineLyricTargeter.isStrongDurationMatch(269_342, 272_000)
        )
    }

    @Test
    fun `near miss eligibility keeps the score floor and identity flags`() {
        assertEquals(true, OnlineLyricTargeter.isNearMissEligible(60, true, true))
        assertEquals(false, OnlineLyricTargeter.isNearMissEligible(49, true, true))
        assertEquals(false, OnlineLyricTargeter.isNearMissEligible(60, false, true))
        assertEquals(false, OnlineLyricTargeter.isNearMissEligible(60, true, false))
    }

    @Test
    fun `multi credit artists require at least two non blank tokens`() {
        assertEquals(
            true,
            OnlineLyricTargeter.isMultiCreditArtist(listOf("kz", "cosmic princess kaguya!"))
        )
        assertEquals(false, OnlineLyricTargeter.isMultiCreditArtist(listOf("livetune")))
        assertEquals(false, OnlineLyricTargeter.isMultiCreditArtist(listOf("livetune", "")))
    }

    @Test
    fun `common artist requires an intersecting token`() {
        assertEquals(
            true,
            OnlineLyricTargeter.hasCommonArtist(
                listOf("a", "b"),
                listOf("b", "c"),
            )
        )
        assertEquals(
            false,
            OnlineLyricTargeter.hasCommonArtist(
                listOf("kz", "cosmic princess kaguya!"),
                listOf("livetune", "夏吉ゆうこ"),
            )
        )
    }

    @Test
    fun `lyric fallback applies only when duration is unverified for multi credit songs`() {
        assertEquals(true, OnlineLyricTargeter.isLyricFallbackEligible(true, true, false))
        assertEquals(false, OnlineLyricTargeter.isLyricFallbackEligible(true, true, true))
        assertEquals(false, OnlineLyricTargeter.isLyricFallbackEligible(false, true, false))
        assertEquals(false, OnlineLyricTargeter.isLyricFallbackEligible(true, false, false))
    }

    @Test
    fun `artist identity near miss only applies when explicitly allowed`() {
        // 默认（未开启）行为不变：单人署名且时长不符仍不可兜底
        assertEquals(
            false,
            OnlineLyricTargeter.isLyricFallbackEligible(
                titleMatched = true,
                multiCredit = false,
                durationClose = false,
            )
        )
        // 开启后：标题+歌手双匹配、时长不符可进入行级配对兜底
        assertEquals(
            true,
            OnlineLyricTargeter.isLyricFallbackEligible(
                titleMatched = true,
                multiCredit = false,
                durationClose = false,
                artistMatched = true,
            )
        )
        // 歌手不匹配（如同名错歌）即使开启也不放行
        assertEquals(
            false,
            OnlineLyricTargeter.isLyricFallbackEligible(
                titleMatched = true,
                multiCredit = false,
                durationClose = false,
                artistMatched = false,
            )
        )
        // 标题不符或时长相符时该通道不参与
        assertEquals(
            false,
            OnlineLyricTargeter.isLyricFallbackEligible(
                titleMatched = false,
                multiCredit = false,
                durationClose = false,
                artistMatched = true,
            )
        )
        assertEquals(
            false,
            OnlineLyricTargeter.isLyricFallbackEligible(
                titleMatched = true,
                multiCredit = false,
                durationClose = true,
                artistMatched = true,
            )
        )
    }

    @Test
    fun `normalizes internal spaces in Apple original artist names`() {
        assertEquals(
            "藤井風",
            OnlineLyricTargeter.compactWhitespace("藤井 風")
        )
    }

    @Test
    fun `accepts catalog duration drift up to five seconds`() {
        assertEquals(10, OnlineLyricTargeter.durationScore(315_000L, 310_000L))
        assertEquals(15, OnlineLyricTargeter.durationScore(315_000L, 315_386L))
        assertEquals(-30, OnlineLyricTargeter.durationScore(315_000L, 309_999L))
    }

    @Test
    fun `album comparison rewards exact match and penalizes mismatch`() {
        assertEquals(10, OnlineLyricTargeter.albumScore("midnights", "midnights"))
        assertEquals(0, OnlineLyricTargeter.albumScore("midnights", "folklore"))
        assertEquals(0, OnlineLyricTargeter.albumScore("", "midnights"))
        assertEquals(0, OnlineLyricTargeter.albumScore("midnights", ""))
    }

    @Test
    fun `album version suffixes are treated as the same base album`() {
        assertEquals(5, OnlineLyricTargeter.albumScore("midnights", "midnights deluxe edition"))
        assertEquals(5, OnlineLyricTargeter.albumScore("midnights", "midnights豪华版"))
        assertEquals(5, OnlineLyricTargeter.albumScore("midnights", "midnights - live"))
        assertEquals(10, OnlineLyricTargeter.albumScore("midnights live", "midnights live"))
    }

    @Test
    fun `album suffix stripping keeps ordinary names intact`() {
        assertEquals("greatest hits", OnlineLyricTargeter.stripAlbumVersionSuffixes("greatest hits"))
        assertEquals("alive", OnlineLyricTargeter.stripAlbumVersionSuffixes("alive"))
        assertEquals("midnights", OnlineLyricTargeter.stripAlbumVersionSuffixes("midnights 不插电版"))
        assertEquals("", OnlineLyricTargeter.stripAlbumVersionSuffixes("现场版"))
    }

    @Test
    fun `album character normalization maps full width forms to half width`() {
        assertEquals(
            "Midnights(Live)",
            OnlineLyricTargeter.normalizeAlbumCharacters("Ｍｉｄｎｉｇｈｔｓ（Ｌｉｖｅ）")
        )
    }

    @Test
    fun `keeps timestamp-aligned translation in fallback lines`() {
        val result = LyricsResult(
            tags = emptyMap(),
            original = listOf(
                lyricLine(1_000L, "First"),
                lyricLine(4_000L, "Second")
            ),
            translated = listOf(
                lyricLine(1_000L, "第一句"),
                lyricLine(4_000L, "")
            ),
            romanization = null
        )

        val lines = OnlineLyricTargeter.toLrcLines(result)

        assertEquals("第一句", lines[0].translation)
        assertEquals(null, lines[1].translation)
    }

    @Test
    fun `drops slash only translation placeholders from provider results`() {
        val result = LyricsResult(
            tags = emptyMap(),
            original = listOf(
                lyricLine(1_000L, "First"),
                lyricLine(4_000L, "Second"),
                lyricLine(7_000L, "Third"),
            ),
            translated = listOf(
                lyricLine(1_000L, "// //"),
                lyricLine(4_000L, "///"),
                lyricLine(7_000L, "真实 / 译文"),
            ),
            romanization = null,
        )

        val lines = OnlineLyricTargeter.toLrcLines(result)

        assertEquals(listOf(null, null, "真实 / 译文"), lines.map { it.translation })
    }

    @Test
    fun `does not attach translation from a different timestamp`() {
        val result = LyricsResult(
            tags = emptyMap(),
            original = listOf(lyricLine(1_000L, "First")),
            translated = listOf(lyricLine(1_500L, "Wrong line")),
            romanization = null
        )

        assertEquals(null, OnlineLyricTargeter.toLrcLines(result).single().translation)
    }

    @Test
    fun `keeps timestamp aligned romanization in online lines`() {
        val result = LyricsResult(
            tags = emptyMap(),
            original = listOf(
                lyricLine(1_000L, "君の名は"),
                lyricLine(4_000L, "次の行"),
            ),
            translated = null,
            romanization = listOf(
                lyricLine(1_000L, "Kimi no na wa"),
                lyricLine(4_500L, "Wrong timestamp"),
            ),
        )

        val lines = OnlineLyricTargeter.toLrcLines(result)

        assertEquals("Kimi no na wa", lines[0].romanization)
        assertEquals(null, lines[1].romanization)
    }

    @Test
    fun `drops non Roman and copied pronunciation in online lines`() {
        val result = LyricsResult(
            tags = emptyMap(),
            original = listOf(
                lyricLine(1_000L, "Getting washed"),
                lyricLine(4_000L, "Home"),
            ),
            translated = null,
            romanization = listOf(
                lyricLine(1_000L, "ゲッティング ウォッシュト"),
                lyricLine(4_000L, "HOME"),
            ),
        )

        val lines = OnlineLyricTargeter.toLrcLines(result)

        assertEquals(null, lines[0].romanization)
        assertEquals(null, lines[1].romanization)
    }

    private fun lyricLine(start: Long, text: String): LyricsLine {
        return LyricsLine(
            start = start,
            end = start + 1_000L,
            words = listOf(LyricsWord(start, start + 1_000L, text))
        )
    }
    private fun normalizedAlbumScore(local: String, remote: String): Int =
        OnlineLyricTargeter.albumScore(
            OnlineLyricTargeter.normalizeAlbumForComparison(local) { it },
            OnlineLyricTargeter.normalizeAlbumForComparison(remote) { it },
        )

    @Test
    fun `normalized album variants retain single and multi word suffix bonuses`() {
        for (remote in listOf(
            "Midnights Deluxe Edition", "Midnights Live", "Midnights - Live",
            "Midnights - Deluxe Edition", "Midnights  Deluxe   Edition",
            "Midnights\tDeluxe\nEdition", "Ｍｉｄｎｉｇｈｔｓ　Ｄｅｌｕｘｅ　Ｅｄｉｔｉｏｎ",
            "Midnights Deluxe Edition Live", "Midnights豪华版",
        )) {
            assertEquals(remote, 5, normalizedAlbumScore("Midnights", remote))
            assertEquals(remote, 5, normalizedAlbumScore(remote, "Midnights"))
        }
    }

    @Test
    fun `normalized exact empty and unrelated albums keep existing scores`() {
        assertEquals(10, normalizedAlbumScore("Midnights Deluxe Edition", "midnights deluxe edition"))
        assertEquals(10, normalizedAlbumScore("Greatest Hits", "GreatestHits"))
        assertEquals(10, normalizedAlbumScore("Midnights", "Ｍｉｄｎｉｇｈｔｓ（Ｌｉｖｅ）"))
        assertEquals(0, normalizedAlbumScore("", "Midnights"))
        assertEquals(0, normalizedAlbumScore("Midnights", ""))
        assertEquals(0, normalizedAlbumScore("  ", ""))
        assertEquals(0, normalizedAlbumScore("Midnights", "Folklore"))
        assertEquals(0, normalizedAlbumScore("Live", "Deluxe Edition"))
    }

    @Test
    fun `normalization keeps english suffix word boundary protection`() {
        assertEquals(0, normalizedAlbumScore("A", "Alive"))
        assertEquals(0, normalizedAlbumScore("Dis", "Discover"))
        assertEquals(0, normalizedAlbumScore("Greatest", "Greatest Hits"))
        assertEquals(0, normalizedAlbumScore("Midnights", "MidnightsLive"))
        assertEquals(10, normalizedAlbumScore("Alive", "Alive"))
    }

    @Test
    fun `album simplification preserves boundaries for subsequent scoring`() {
        var simplifierInput = ""
        val normalized = OnlineLyricTargeter.normalizeAlbumForComparison("專輯　Deluxe Edition") {
            simplifierInput = it
            it.replace("專輯", "专辑")
        }
        assertEquals("專輯 deluxe edition", simplifierInput)
        assertEquals("专辑 deluxe edition", normalized)
        assertEquals(5, OnlineLyricTargeter.albumScore("专辑", normalized))
    }

    @Test
    fun `cv annotation artist degrades to bracket free then first token variants`() {
        assertEquals(
            listOf("MILGRAM コトコ", "MILGRAM"),
            OnlineLyricTargeter.artistSearchVariants("MILGRAM コトコ (CV: 愛美)"),
        )
    }

    @Test
    fun `full width cv annotation is stripped the same way`() {
        assertEquals(
            listOf("MILGRAM コトコ", "MILGRAM"),
            OnlineLyricTargeter.artistSearchVariants("MILGRAM コトコ（CV: 愛美）"),
        )
    }

    @Test
    fun `bracket free multi token artist still gets first token variant`() {
        assertEquals(
            listOf("MILGRAM"),
            OnlineLyricTargeter.artistSearchVariants("MILGRAM コトコ"),
        )
    }

    @Test
    fun `single token artist has no search variants`() {
        assertEquals(emptyList<String>(), OnlineLyricTargeter.artistSearchVariants("愛美"))
        assertEquals(emptyList<String>(), OnlineLyricTargeter.artistSearchVariants("  "))
        assertEquals(emptyList<String>(), OnlineLyricTargeter.artistSearchVariants("(CV: 愛美)"))
    }

    @Test
    fun `bracket stripping scans nested and mixed width segments without regex`() {
        assertEquals(
            "MILGRAM コトコ",
            stripBracketedAnnotations("MILGRAM (コトコ (CV: 愛美)) コトコ"),
        )
        assertEquals(
            "MILGRAM コトコ",
            stripBracketedAnnotations("MILGRAM（CV: 愛美）コトコ"),
        )
        assertEquals("a d", stripBracketedAnnotations("a [b {c}] d"))
        assertEquals("愛美", stripBracketedAnnotations("愛美"))
    }

    @Test
    fun `better source attempt never trades fetched lines for duration flags`() {
        val song = SongSearchResult(
            id = "1",
            title = "ドラマ",
            artist = "MILGRAM",
            album = "ドラマ",
            duration = 178_281L,
            source = Source.NE,
        )
        val lineless = SourceAttempt(
            song = song.copy(id = "2", title = "モニタリング"),
            score = 40,
            durationClose = true,
        )
        val withLines = SourceAttempt(
            lines = listOf(LrcLine(32L, "裏切りのHARROW")),
            song = song,
            score = 90,
            durationClose = false,
        )
        // 变体重试拿回的带词结果不得因 durationClose 标志差异被无词候选替换
        assertEquals(
            withLines,
            OnlineLyricTargeter.betterSourceAttempt(lineless, withLines),
        )
        assertEquals(
            withLines,
            OnlineLyricTargeter.betterSourceAttempt(withLines, lineless),
        )
    }
    @Test
    fun `timed lyrics are preferred over untimed plain text fallback lines`() {
        assertEquals(
            false,
            OnlineLyricTargeter.hasTimedOnlineLyrics(
                listOf(
                    LrcLine(0L, "第一句"),
                    LrcLine(0L, "第二句"),
                    LrcLine(0L, "第三句"),
                )
            ),
        )
        assertEquals(
            true,
            OnlineLyricTargeter.hasTimedOnlineLyrics(
                listOf(
                    LrcLine(1_000L, "第一句"),
                    LrcLine(2_000L, "第二句"),
                )
            ),
        )
        assertEquals(
            true,
            OnlineLyricTargeter.hasTimedOnlineLyrics(listOf(LrcLine(5_000L, "单行有时间轴"))),
        )
        val sameStartLines = listOf(
            LrcLine(5_000L, "同一时间戳一"),
            LrcLine(5_000L, "同一时间戳二"),
        )
        val wordTimedLines = listOf(
            LyricsLine(
                start = 5_000L,
                end = 6_000L,
                words = listOf(
                    LyricsWord(5_000L, 5_500L, "同一"),
                    LyricsWord(5_500L, 6_000L, "时间戳"),
                ),
            ),
        )
        assertEquals(false, OnlineLyricTargeter.hasTimedOnlineLyrics(sameStartLines, null))
        assertEquals(true, OnlineLyricTargeter.hasTimedOnlineLyrics(sameStartLines, wordTimedLines))
    }

}
