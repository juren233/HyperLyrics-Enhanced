package com.juren233.hyperlyricsenhanced.root.island

import com.juren233.hyperlyricsenhanced.common.RootConstants

/** Pure timing and formatting policy for the end-of-song next-track preview. */
internal object NextSongPreviewPolicy {
    fun formatSongInfo(title: String, artist: String): String =
        listOf(title.trim(), artist.trim())
            .filter { it.isNotBlank() }
            .joinToString(" - ")

    fun reservesSlot(
        previewStyle: Int,
        targetIsLeft: Boolean?,
        slotIsLeft: Boolean
    ): Boolean {
        return when (previewStyle) {
            RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_FULL -> true
            RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_HALF ->
                targetIsLeft == slotIsLeft
            else -> false
        }
    }

    fun resolveTrackDuration(mediaDurationMs: Long, lyricDurationMs: Long): Long {
        return mediaDurationMs.takeIf { it > 0L }
            ?: lyricDurationMs.takeIf { it > 0L }
            ?: -1L
    }

    fun shouldShow(
        positionMs: Long,
        durationMs: Long,
        lastLyricStartMs: Long,
        lastSyllableEndMs: Long?,
        previewDurationMs: Long,
        force: Boolean
    ): Boolean {
        if (positionMs < 0L || durationMs <= 0L || previewDurationMs <= 0L) return false
        if (!force) {
            val previewStartMs = durationMs - previewDurationMs
            if (lastSyllableEndMs != null) {
                if (lastSyllableEndMs >= previewStartMs) return false
            } else if (lastLyricStartMs < 0L || lastLyricStartMs > previewStartMs) {
                return false
            }
        }
        return positionMs >= durationMs - previewDurationMs && positionMs < durationMs
    }

    /**
     * 下一首信息缺失里属于正常业务状态（播放器不支持下一首预告、当前已是队列末尾、队列为空或包名为空）的情况，
     * 记为 d 级；其余查询异常或会话/队列匹配异常仍保留 w 级以便暴露真实问题。
     */
    fun isNormalNoNextTrackReason(reason: String): Boolean =
        reason == "package_empty" ||
            reason == "next_track_unsupported" ||
            reason == "provider_miss_queue_empty" ||
            reason == "queue_next_missing"
}
