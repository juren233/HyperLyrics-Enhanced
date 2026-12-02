package com.juren233.hyperlyricsenhanced.common.lyric

object LyricMetadataKeys {
    const val APPLE_CATALOG_GENRE = "appleCatalogGenre"

    /**
     * Provider 携带的 MediaSession MEDIA_ID（小米音乐专用通道）。小米音乐车载歌词
     * 会持续把会话标题/歌手改写成歌词行，锚点侧唯一逐曲稳定且不被污染的身份是
     * mediaId；Provider 在发布歌曲时把它写入该键，Source 用它参与 TrackIdentity
     * 匹配（两侧都有 mediaId 时按 包名+mediaId 严格判定）。
     */
    const val SESSION_MEDIA_ID = "hleSessionMediaId"
    const val APPLE_PRONUNCIATION_LANGUAGES = "applePronunciationLanguages"
    const val APPLE_ORIGINAL_TITLE = "appleOriginalTitle"
    const val APPLE_ORIGINAL_ARTIST = "appleOriginalArtist"
    const val APPLE_ORIGINAL_ALBUM = "appleOriginalAlbum"
    const val APPLE_ORIGINAL_METADATA_RESOLVED = "appleOriginalMetadataResolved"
    const val APPLE_LYRICS_CACHE_SOURCE = "appleLyricsCacheSource"
    const val APPLE_NATIVE_LYRICS_CONFIRMED = "appleNativeLyricsConfirmed"
    const val APPLE_NATIVE_LYRICS_UNTIMED = "appleNativeLyricsUntimed"

    /**
     * 补充歌词携带的同曲 Apple 原生歌词各行正文、开始时间、译文与发音，编码见 AppleNativeCompanionCodec。
     * 切歌时缓存补充歌词先于 Apple 原生歌曲送达，核心在原生歌曲到达前用它计算「Apple Music 原生」翻译与发音。
     */
    const val APPLE_NATIVE_COMPANION = "appleNativeCompanion"
    /**
     * Set by the Apple Music Pack on a confirmed native publication when it has withdrawn a
     * TTML catalog supplement for the song, so the core stops treating that catalog as the
     * displayed lyrics (translation matching must follow the native line timings).
     */
    const val APPLE_SUPPLEMENT_REVOKED = "appleSupplementRevoked"
    const val ONLINE_TRANSLATION_SOURCE = "onlineTranslationSource"
    const val ONLINE_TRANSLATION_MATCH_STATS = "onlineTranslationMatchStats"
    /** Per-source search outcome for the translation/pronunciation menus; see [OnlineSourceContentStatesCodec]. */
    const val ONLINE_SOURCE_CONTENT_STATES = "onlineSourceContentStates"
    const val ONLINE_PRONUNCIATION_SOURCE = "onlinePronunciationSource"
    const val ONLINE_PRONUNCIATION_MATCH_STATS = "onlinePronunciationMatchStats"
    /**
     * "true" when the user picked the translation/pronunciation source by hand and its lines
     * replace Apple's own content instead of only filling the lines Apple left empty.
     */
    const val ONLINE_TRANSLATION_OVERRIDES_NATIVE = "onlineTranslationOverridesNative"
    const val ONLINE_PRONUNCIATION_OVERRIDES_NATIVE = "onlinePronunciationOverridesNative"
    /**
     * Per-source lyric search outcome for a track that already has Apple lyrics, encoded like
     * [APPLE_MISSING_LYRICS_SOURCE_STATUSES]; feeds the lyrics source dialog.
     */
    const val ONLINE_LYRICS_SOURCE_STATUSES = "onlineLyricsSourceStatuses"
    const val APPLE_MISSING_LYRICS_SUPPLEMENT = "appleMissingLyricsSupplement"
    const val APPLE_MISSING_LYRICS_SOURCE = "appleMissingLyricsSource"
    const val APPLE_MISSING_LYRICS_SOURCE_STATUSES = "appleMissingLyricsSourceStatuses"
    /** Newline-separated songwriter/lyricist credits extracted from 3rd-party lyrics for Apple Music footer. */
    const val APPLE_MISSING_LYRICS_SONGWRITERS = "appleMissingLyricsSongwriters"
    // The wire values predate AMLL and still read "lunaBeat*": songs cached by earlier builds
    // carry them, so only the Kotlin names are source-neutral.
    const val TTML_SOURCE_RAW = "lunaBeatRawTtml"
    const val TTML_SOURCE_LYRIC_ID = "lunaBeatHubId"
    const val TTML_SOURCE_SHA256 = "lunaBeatTtmlSha256"
    const val GROUP_VOCALS = "groupVocals"
    const val BACKGROUND_VOCALS_TRANSLATION = "backgroundVocalsTranslation"
    const val CONCURRENT_SECONDARY_ALIGNED_RIGHT = "concurrentSecondaryAlignedRight"
    const val OVERLAPPING_LYRICS_GROUP = "overlappingLyricsGroup"
    const val OVERLAPPING_PRIMARY_BACKING = "overlappingPrimaryBacking"
    const val OVERLAPPING_PRIMARY_BACKING_TRANSLATION =
        "overlappingPrimaryBackingTranslation"
    const val OVERLAPPING_SECONDARY_TRANSLATION = "overlappingSecondaryTranslation"
    const val OVERLAPPING_SECONDARY_BACKING = "overlappingSecondaryBacking"
    const val OVERLAPPING_SECONDARY_BACKING_TRANSLATION =
        "overlappingSecondaryBackingTranslation"
    /** 重叠分组里两句各自伴唱的逐字时间轴，JSON 编码，见 LyricWordsMetadataCodec。 */
    const val OVERLAPPING_PRIMARY_BACKING_WORDS = "overlappingPrimaryBackingWords"
    const val OVERLAPPING_SECONDARY_BACKING_WORDS = "overlappingSecondaryBackingWords"
    /**
     * Provider 自己的取词（含它自带的重试）彻底结束、确认没有歌词时，写在占位歌曲上的标记。
     * 值为 "true"。没有这个标记的占位歌曲只表示「还在加载」，不能当作无歌词。
     */
    const val LYRICS_UNAVAILABLE = "hleLyricsUnavailable"
    const val INSTRUMENTAL = "instrumental"
    const val INSTRUMENTAL_TYPE = "instrumentalType"
}
