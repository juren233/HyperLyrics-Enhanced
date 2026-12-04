package com.juren233.hyperlyricsenhanced.lyric

data class LrcLine(
    val startTimeMs: Long,
    val content: String,
    val translation: String? = null,
    val romanization: String? = null,
    val endTimeMs: Long? = null,
)

data class LyricSearchParams(
    val title: String,
    val artist: String,
    val album: String,
    val packageName: String,
    val duration: Long
)

interface ILyricProvider {
    suspend fun fetchLyrics(params: LyricSearchParams): List<LrcLine>?
}
