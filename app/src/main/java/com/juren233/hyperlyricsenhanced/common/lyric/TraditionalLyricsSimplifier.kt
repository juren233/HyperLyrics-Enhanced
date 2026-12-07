package com.juren233.hyperlyricsenhanced.common.lyric

import com.juren233.hyperlyricsenhanced.lyric.model.LyricMetadata
import com.juren233.hyperlyricsenhanced.lyric.model.LyricWord
import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.model.Song
import com.juren233.hyperlyricsenhanced.lyric.model.interfaces.IRichLyricLine

object TraditionalLyricsSimplifier {
    private val displayedMetadataKeys = setOf(
        LyricMetadataKeys.BACKGROUND_VOCALS_TRANSLATION,
        LyricMetadataKeys.OVERLAPPING_PRIMARY_BACKING,
        LyricMetadataKeys.OVERLAPPING_PRIMARY_BACKING_TRANSLATION,
        LyricMetadataKeys.OVERLAPPING_SECONDARY_TRANSLATION,
        LyricMetadataKeys.OVERLAPPING_SECONDARY_BACKING,
        LyricMetadataKeys.OVERLAPPING_SECONDARY_BACKING_TRANSLATION,
    )

    /**
     * 转换所有展示字段：歌名/歌手名同样可能来自繁体的原地区元数据。
     * `metadata` 里的原名键（在线检索用）保持原值，不在此处转换。
     */
    fun simplify(song: Song, convert: (String) -> String): Song =
        song.copy(
            name = song.name?.let(convert),
            artist = song.artist?.let(convert),
            lyrics = song.lyrics?.map { line -> simplifyLine(line, convert) }
        )

    /**
     * 仅转换歌词行展示文本与逐字文本（保留逐字时间戳与发音 `roma`），不修改原对象。
     */
    fun simplifyLine(
        line: IRichLyricLine,
        convert: (String) -> String
    ): RichLyricLine = RichLyricLine(
        begin = line.begin,
        end = line.end,
        duration = line.duration,
        isAlignedRight = line.isAlignedRight,
        metadata = simplifyMetadata(line.metadata, convert),
        text = line.text.convertWith(convert),
        words = simplifyWords(line.words, convert),
        secondary = line.secondary.convertWith(convert),
        secondaryWords = simplifyWords(line.secondaryWords, convert),
        translation = line.translation.convertWith(convert),
        translationWords = simplifyWords(line.translationWords, convert),
        roma = line.roma,
    )

    /**
     * 按整行拼接语境执行词组级繁简转换后再按原词长度切分回各 [LyricWord]，
     * 确保跨字词组与 `line.text` 结果一致，同时保留每个逐字时间轴与对齐。
     */
    fun simplifyWords(
        words: List<LyricWord>?,
        convert: (String) -> String
    ): List<LyricWord>? {
        words ?: return null
        if (words.isEmpty()) return words
        val joined = words.joinToString("") { it.text.orEmpty() }
        if (joined.isEmpty()) return words
        val convertedJoined = convert(joined)
        if (convertedJoined.length == joined.length) {
            var offset = 0
            return words.map { word ->
                val rawText = word.text
                if (rawText == null) {
                    word.copy()
                } else {
                    val slice = convertedJoined.substring(offset, offset + rawText.length)
                    offset += rawText.length
                    word.copy(text = slice)
                }
            }
        }
        return words.map { word ->
            word.copy(text = word.text.convertWith(convert))
        }
    }

    private fun simplifyMetadata(
        metadata: LyricMetadata?,
        convert: (String) -> String
    ): LyricMetadata? {
        metadata ?: return null
        var changed = false
        val updated = metadata.mapValues { (key, value) ->
            if (key in displayedMetadataKeys) {
                val converted = value?.let(convert)
                if (converted != value) changed = true
                converted
            } else {
                value
            }
        }
        return if (changed) LyricMetadata(updated) else metadata
    }

    private fun String?.convertWith(convert: (String) -> String): String? =
        this?.let(convert)
}
