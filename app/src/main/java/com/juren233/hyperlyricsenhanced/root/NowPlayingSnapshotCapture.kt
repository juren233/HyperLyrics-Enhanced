/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root

import android.content.Context
import android.graphics.Bitmap
import com.juren233.hyperlyricsenhanced.common.media.MediaMetadataHelper
import com.juren233.hyperlyricsenhanced.common.media.NowPlayingSnapshot
import com.juren233.hyperlyricsenhanced.common.media.NowPlayingSnapshotIpc
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger

/**
 * 系统界面一侧（只在 [NowPlayingSnapshotPublisher] 的工作线程上调用）：从 AOD 与超级岛共用的 [LyriconDataBridge] 读出当前歌词行、歌名、歌手和播放器，
 * 封面与播放状态补自系统媒体会话（[MediaMetadataHelper]）。没有播放器时返回 null。
 */
internal object NowPlayingSnapshotCapture {
    fun capture(context: Context): Pair<NowPlayingSnapshot, Bitmap?>? {
        val packageName = LyriconDataBridge.currentLyricPackageName?.takeIf { it.isNotBlank() }
            ?: LyriconDataBridge.activePackageName?.takeIf { it.isNotBlank() }
            ?: return null
        val media = MediaMetadataHelper.getMediaInfo(context, packageName, HookLogger)
        val isPlaying = LyriconDataBridge.currentPlaybackState
            ?: MediaMetadataHelper.getPlaybackProgress(context, packageName).isPlaying
        val song = LyriconDataBridge.currentSong
        val line = LyriconDataBridge.currentLyricLine
        val next = LyriconDataBridge.currentNextLyricLine
        val cover = media.albumArt?.takeIf { !it.isRecycled }
        val coverKey = packageName + "\u0001" + (cover?.let(::fingerprint) ?: "none")
        val snapshot = NowPlayingSnapshot(
            packageName = packageName,
            isPlaying = isPlaying,
            title = song?.name.clean().ifBlank { media.title.trim() },
            artist = song?.artist.clean().ifBlank { media.artist.trim() },
            lyric = line?.text.clean().ifBlank { LyriconDataBridge.currentLyric.clean() },
            translation = line?.translation.clean(),
            roma = line?.roma.clean(),
            nextLyric = next?.text.clean(),
            coverKey = coverKey,
        )
        return snapshot to cover
    }

    private fun String?.clean(): String = this?.trim().orEmpty()

    // 同一个位图对象只算一次指纹；只在推送用的工作线程上调用。
    private var lastFingerprintSource: Bitmap? = null
    private var lastFingerprint: String? = null

    private fun fingerprint(bitmap: Bitmap): String {
        if (bitmap === lastFingerprintSource) lastFingerprint?.let { return it }
        val value = NowPlayingSnapshotIpc.coverFingerprint(bitmap)
            ?: "${bitmap.width}x${bitmap.height}#${System.identityHashCode(bitmap)}"
        lastFingerprintSource = bitmap
        lastFingerprint = value
        return value
    }
}
