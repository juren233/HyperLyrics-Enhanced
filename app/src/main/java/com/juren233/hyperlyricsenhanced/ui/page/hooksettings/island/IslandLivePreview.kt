/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island

import android.content.SharedPreferences
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.scale
import com.juren233.hyperlyricsenhanced.common.FloatPreferences
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.root.utils.CoverColorHelper
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.PreviewSong
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.rememberAppIcon
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.rememberPreviewSong

/**
 * 「超级岛歌词」工作台里各个小岛示意图要画的当前播放内容；没在播放时整页为 null，示意图画各自的示例内容。
 *
 * - [cover] 为 null 时封面仍画示例封面；[coverColor]、[coverGradient] 是岛上边缘光效「封面色 / 封面渐变色」实际会取的颜色。
 * - [logo] 是岛上「应用 logo」样式此刻用的那张 logo（系统界面推来），为 null 时岛上改显示彩色应用图标 [appIcon]。
 */
@Immutable
internal class IslandLiveSong(
    val title: String,
    val artist: String,
    val lyric: String,
    val nextLyric: String,
    val packageName: String,
    val cover: ImageBitmap?,
    val coverEdgeColumn: (Int) -> IntArray?,
    val coverColor: Color?,
    val coverGradient: List<Color>?,
    val logo: ImageBitmap?,
    val logoColorful: Boolean,
    val appIcon: ImageBitmap?,
    /** 下一首的歌名、歌手；播放器不支持或查不到时为空，示意图画示例。 */
    val nextSongTitle: String = "",
    val nextSongArtist: String = "",
)

internal val LocalIslandLiveSong = compositionLocalOf<IslandLiveSong?> { null }

/** 「文字样式」里的「多行模式下文字大小比例」：示意图第二行字号按它缩放，与真机岛上第二行同一来源。 */
internal val LocalIslandSecondLineRatio = compositionLocalOf { RootConstants.DEFAULT_HOOK_TEXT_SIZE_RATIO }

/** 读「多行模式下文字大小比例」，与真机岛上（LyricStyleHelper）同一个键、同一个默认值。 */
internal fun readIslandSecondLineRatio(prefs: SharedPreferences): Float =
    FloatPreferences.read(prefs, RootConstants.KEY_HOOK_TEXT_SIZE_RATIO, RootConstants.DEFAULT_HOOK_TEXT_SIZE_RATIO)

/** 只用来判断有没有在播放：示意图的示例文字各自取自字符串资源。 */
private val NoSample = PreviewSong(title = "", artist = "", lyric = "")

/** 页面在前台时跟着当前播放走；没在播放返回 null。 */
@Composable
internal fun rememberIslandLiveSong(): IslandLiveSong? {
    val song = rememberPreviewSong(NoSample)
    val packageName = song.packageName
    val appIcon by rememberAppIcon(packageName)
    val cover = song.cover
    val coverImage = remember(cover) { cover?.asImageBitmap() }
    val colors = remember(cover, song.coverKey) { cover?.let { IslandLiveCoverColors.resolve(it, song.coverKey) } }
    val logo = song.logo.takeIf { song.hasLogo }
    val logoImage = remember(logo) { logo?.asImageBitmap() }
    if (packageName == null) return null
    return remember(song, appIcon, coverImage, colors, logoImage) {
        IslandLiveSong(
            title = song.title,
            artist = song.artist,
            lyric = song.lyric,
            nextLyric = song.nextLyric,
            packageName = packageName,
            cover = coverImage,
            coverEdgeColumn = { height -> cover?.let { IslandLiveCoverColors.rightEdgeColumn(it, height) } },
            coverColor = colors?.single?.let(::Color),
            coverGradient = colors?.gradient?.map(::Color),
            logo = logoImage,
            logoColorful = song.logoColorful,
            appIcon = appIcon,
            nextSongTitle = song.nextSongTitle,
            nextSongArtist = song.nextSongArtist,
        )
    }
}

/** 封面取色与系统界面边缘光效同一条路径（IslandProgressGlowController）：取暗色组，取不到时用封面采样兜底色。 */
internal object IslandLiveCoverColors {
    class Colors(val single: Int, val gradient: List<Int>)

    fun resolve(cover: Bitmap, coverKey: String?): Colors? {
        val single = progressColors(cover, useGradient = false, coverKey)?.firstOrNull() ?: return null
        val gradient = progressColors(cover, useGradient = true, coverKey)?.toList() ?: listOf(single)
        return Colors(single, gradient)
    }

    private fun progressColors(cover: Bitmap, useGradient: Boolean, coverKey: String?): IntArray? {
        val palette = runCatching { CoverColorHelper.resolveTextColors(cover, useGradient, coverKey) }.getOrNull()
        palette?.colors?.second?.takeIf { it.isNotEmpty() }?.let { return it }
        return runCatching { CoverColorHelper.fallbackArtworkColor(cover) }.getOrNull()?.let { intArrayOf(it) }
    }

    /** 封面缩到 [height] 见方后最右一列的颜色：「渐变封面」从这一列向右扩散。 */
    fun rightEdgeColumn(cover: Bitmap, height: Int): IntArray? = runCatching {
        val side = height.coerceAtLeast(1)
        val scaled = cover.scale(side, side)
        val column = IntArray(side)
        scaled.getPixels(column, 0, 1, side - 1, 0, 1, side)
        if (scaled !== cover) scaled.recycle()
        column
    }.getOrNull()
}

/**
 * 一句歌词在挖孔两侧怎么分：有空格时在最靠近中间的空格处分开，否则按字数对半分（不拆开代理对）。
 * 只有一个字时整句放在左边。
 */
internal fun splitAcrossHole(text: String): Pair<String, String> {
    val trimmed = text.trim()
    if (trimmed.codePointCount(0, trimmed.length) < 2) return trimmed to ""
    val middle = trimmed.length / 2
    val space = trimmed.indices
        .filter { trimmed[it] == ' ' }
        .minByOrNull { kotlin.math.abs(it - middle) }
    if (space != null) {
        val left = trimmed.substring(0, space).trim()
        val right = trimmed.substring(space + 1).trim()
        if (left.isNotEmpty() && right.isNotEmpty()) return left to right
    }
    var cut = middle
    if (Character.isLowSurrogate(trimmed[cut])) cut++
    return trimmed.substring(0, cut) to trimmed.substring(cut)
}
