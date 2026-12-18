/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import com.juren233.hyperlyricsenhanced.common.lyric.LyricMetadataKeys
import com.juren233.hyperlyricsenhanced.common.media.MediaMetadataHelper
import com.juren233.hyperlyricsenhanced.common.media.NowPlayingLyricLine
import com.juren233.hyperlyricsenhanced.common.media.NowPlayingSnapshot
import com.juren233.hyperlyricsenhanced.common.media.NowPlayingSnapshotIpc
import com.juren233.hyperlyricsenhanced.lyric.model.interfaces.IRichLyricLine
import com.juren233.hyperlyricsenhanced.root.diagnostics.SystemUiLyricDiagnostics
import com.juren233.hyperlyricsenhanced.root.island.IslandCoverSourceLogo
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger

/** 一次读取的结果：[cover]、[logo] 只在要推给还没有它的订阅者时才压缩传出。 */
internal data class NowPlayingCapture(
    val snapshot: NowPlayingSnapshot,
    val cover: Bitmap?,
    val logo: Bitmap? = null,
)

/**
 * 系统界面一侧（只在 [NowPlayingSnapshotPublisher] 的工作线程上调用）：从 AOD 与超级岛共用的 [LyriconDataBridge] 读出当前歌词行、歌名、歌手和播放器，
 * 封面与播放状态补自系统媒体会话（[MediaMetadataHelper]），「应用 logo」取自超级岛同一个取图入口 [IslandCoverSourceLogo]。
 * 没有播放器时返回 null。
 */
internal object NowPlayingSnapshotCapture {
    fun capture(context: Context): NowPlayingCapture? {
        val packageName = LyriconDataBridge.currentLyricPackageName?.takeIf { it.isNotBlank() }
            ?: LyriconDataBridge.activePackageName?.takeIf { it.isNotBlank() }
            ?: return null
        val media = MediaMetadataHelper.getMediaInfo(context, packageName, HookLogger)
        val isPlaying = LyriconDataBridge.currentPlaybackState
            ?: MediaMetadataHelper.getPlaybackProgress(context, packageName).isPlaying
        val song = LyriconDataBridge.currentSong
        val previewLyrics = LyriconDataBridge.currentPreviewLyricLines()
        val line = previewLyrics.current
        val next = previewLyrics.next
        val fallbackLyric = LyriconDataBridge.currentLyric.clean()
            .takeUnless(LyriconDataBridge::isInterludeIndicatorText)
            .orEmpty()
        val cover = media.albumArt?.takeIf { !it.isRecycled }
        val coverKey = packageName + "\u0001" + (cover?.let(::fingerprint) ?: "none")
        // 与岛上「应用 logo」同一个取图结果；取不到单色 logo 时岛上显示彩色应用图标。
        val logo = runCatching { IslandCoverSourceLogo.resolve(context, packageName) }
            .onFailure { HookLogger.w(TAG, "当前播放的应用 logo 读取失败: pkg=$packageName", it) }
            .getOrNull()
        val logoBitmap = (logo?.drawable as? BitmapDrawable)?.bitmap?.takeIf { !it.isRecycled }
        val logoKey = packageName + "\u0001" + (
            logoBitmap?.let { "${logo.source}\u0001${logo.colorful}\u0001${System.identityHashCode(it)}" } ?: "none"
            )
        // 与岛上「下首歌曲信息预览」同一个查询：歌词侧歌名只在歌词来自同一个播放器时才可信。
        val lyricSong = song?.takeIf { LyriconDataBridge.currentLyricPackageName == packageName }
        val nextSong = runCatching {
            MediaMetadataHelper.getNextMediaLookup(
                context = context,
                packageName = packageName,
                current = media,
                lyricTitle = lyricSong?.name,
                lyricArtist = lyricSong?.artist,
            ).mediaInfo
        }.onFailure { HookLogger.w(TAG, "下一首歌曲信息读取失败: pkg=$packageName", it) }
            .getOrNull()
        val isDuetSong = song?.lyrics.orEmpty().any { it.isAlignedRight }
        val resolvedLyric = line?.text.clean().ifBlank { fallbackLyric }
        if (SystemUiLyricDiagnostics.enabled && isPlaying && resolvedLyric.isBlank() &&
            LyriconDataBridge.currentInterludeType == null &&
            !LyriconDataBridge.isInterludeIndicatorText(LyriconDataBridge.currentLyric)
        ) {
            val trackRef = if (song == null) "none" else SystemUiLyricDiagnostics.resolveTrackRef(
                packageName = packageName,
                title = song.name,
                artist = song.artist,
                songId = song.id,
            )
            val sig = "$packageName|$trackRef|${LyriconDataBridge.songVersionCounter.get()}|${song?.lyrics?.size ?: 0}"
            SystemUiLyricDiagnostics.recordIfChanged(
                dedupeKey = "preview/empty_while_playing",
                signature = sig,
                stage = "preview",
                event = "preview_empty_while_playing",
                reason = if (song == null) "no_bridge_song" else if (song.lyrics.isNullOrEmpty()) "bridge_song_empty_lyrics" else "no_preview_line",
                playerPkg = packageName,
                trackRef = trackRef,
                lines = song?.lyrics?.size ?: 0,
                playing = isPlaying,
            )
        }
        val snapshot = NowPlayingSnapshot(
            packageName = packageName,
            isPlaying = isPlaying,
            title = song?.name.clean().ifBlank { media.title.trim() },
            artist = song?.artist.clean().ifBlank { media.artist.trim() },
            lyric = resolvedLyric,
            translation = line?.translation.clean(),
            roma = line?.roma.clean(),
            nextLyric = next?.text.clean(),
            coverKey = coverKey,
            logoKey = logoKey,
            hasLogo = logoBitmap != null,
            logoColorful = logo?.colorful == true,
            nextSongTitle = nextSong?.title.clean(),
            nextSongArtist = nextSong?.artist.clean(),
            isDuetSong = isDuetSong,
            lyricAlignedRight = line?.isAlignedRight == true,
            lyricGroupVocals = line.isGroupVocals(),
            nextLyricAlignedRight = next?.isAlignedRight == true,
            nextLyricGroupVocals = next.isGroupVocals(),
            prevLyrics = previewLyrics.previousLines.map { it.toSnapshotLine() },
            nextLyrics = previewLyrics.nextLines.map { it.toSnapshotLine() },
        )
        return NowPlayingCapture(snapshot, cover, logoBitmap)
    }

    private const val TAG = "NowPlayingPublisher"

    private fun String?.clean(): String = this?.trim().orEmpty()

    private fun IRichLyricLine?.isGroupVocals(): Boolean =
        this?.metadata?.getBoolean(LyricMetadataKeys.GROUP_VOCALS) == true

    private fun IRichLyricLine.toSnapshotLine(): NowPlayingLyricLine = NowPlayingLyricLine(
        text = text.clean(),
        translation = translation.clean(),
        roma = roma.clean(),
        alignedRight = isAlignedRight,
        groupVocals = isGroupVocals(),
    )

    // 同一个位图对象只算一次指纹；只在推送用的工作线程上调用。
    @Volatile
    private var lastFingerprintSource: Bitmap? = null
    @Volatile
    private var lastFingerprint: String? = null

    internal fun currentFingerprintSourceForTest(): Bitmap? = lastFingerprintSource

    fun clearCache() {
        lastFingerprintSource = null
        lastFingerprint = null
    }

    private fun fingerprint(bitmap: Bitmap): String {
        if (bitmap === lastFingerprintSource) lastFingerprint?.let { return it }
        val value = NowPlayingSnapshotIpc.coverFingerprint(bitmap)
            ?: "${bitmap.width}x${bitmap.height}#${System.identityHashCode(bitmap)}"
        lastFingerprintSource = bitmap
        lastFingerprint = value
        return value
    }
}
