/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island

import android.content.SharedPreferences
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.scale
import com.juren233.hyperlyricsenhanced.common.FloatPreferences
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.coroutines.ModuleDispatchers
import com.juren233.hyperlyricsenhanced.root.utils.CoverColorHelper
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.PreviewSong
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.rememberAppIcon
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.rememberPreviewSong
import java.lang.ref.WeakReference
import kotlinx.coroutines.withContext

/**
 * 「超级岛歌词」工作台里不随歌词逐句变化的歌曲信息；没在播放时为 null，示意图画各自的示例内容。
 *
 * 与 [IslandLiveLyrics] 拆开提供，换句时只让真正显示歌词的示意图重组。
 * - [cover] 为 null 时封面仍画示例封面；[coverColor]、[coverGradient] 是岛上边缘光效「封面色 / 封面渐变色」实际会取的颜色。
 * - [logo] 是岛上「应用 logo」样式此刻用的那张 logo（系统界面推来），为 null 时岛上改显示彩色应用图标 [appIcon]。
 */
@Immutable
internal class IslandLiveTrackInfo(
    val title: String,
    val artist: String,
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

/**
 * 「超级岛歌词」工作台里的当前歌词与下一句；拆成独立状态避免换句触发非歌词示意卡重组。
 */
@Immutable
internal data class IslandLiveLyrics(
    val lyric: String,
    val nextLyric: String,
)

internal val LocalIslandLiveTrackInfo = compositionLocalOf<IslandLiveTrackInfo?> { null }

internal val LocalIslandLiveLyrics = compositionLocalOf<IslandLiveLyrics?> { null }

/** 「文字样式」里的「多行模式下文字大小比例」：示意图第二行字号按它缩放，与真机岛上第二行同一来源。 */
internal val LocalIslandSecondLineRatio = compositionLocalOf { RootConstants.DEFAULT_HOOK_TEXT_SIZE_RATIO }

/** 读「多行模式下文字大小比例」，与真机岛上（LyricStyleHelper）同一个键、同一个默认值。 */
internal fun readIslandSecondLineRatio(prefs: SharedPreferences): Float =
    FloatPreferences.read(prefs, RootConstants.KEY_HOOK_TEXT_SIZE_RATIO, RootConstants.DEFAULT_HOOK_TEXT_SIZE_RATIO)

/** 只用来判断有没有在播放：示意图的示例文字各自取自字符串资源。 */
private val NoSample = PreviewSong(title = "", artist = "", lyric = "")

/**
 * 提供 [LocalIslandLiveTrackInfo] 与 [LocalIslandLiveLyrics]：
 * - 在内部读取当前播放，并把封面 K-means 取色放到后台 [ModuleDispatchers.Default] 计算；
 * - 歌词变化只更新 [LocalIslandLiveLyrics]，不触发外层页面或只读歌曲信息的示意图重组。
 */
@Composable
internal fun ProvideIslandLivePreview(content: @Composable () -> Unit) {
    val song = rememberPreviewSong(NoSample)
    val packageName = song.packageName
    val appIcon by rememberAppIcon(packageName)
    val cover = song.cover
    val coverKey = song.coverKey
    val coverImage = remember(cover) { cover?.asImageBitmap() }
    val colors by produceState<IslandLiveCoverColors.Colors?>(
        initialValue = cover?.let { IslandLiveCoverColors.cached(it, coverKey) },
        key1 = cover,
        key2 = coverKey,
    ) {
        if (cover == null) {
            value = null
            return@produceState
        }
        val cached = IslandLiveCoverColors.cached(cover, coverKey)
        if (cached != null) {
            value = cached
            return@produceState
        }
        value = withContext(ModuleDispatchers.Default) {
            IslandLiveCoverColors.resolve(cover, coverKey)
        }
    }
    val logo = song.logo.takeIf { song.hasLogo }
    val logoImage = remember(logo) { logo?.asImageBitmap() }
    val trackInfo = remember(
        packageName,
        song.title,
        song.artist,
        cover,
        coverImage,
        colors,
        logoImage,
        song.logoColorful,
        appIcon,
        song.nextSongTitle,
        song.nextSongArtist,
    ) {
        if (packageName == null) {
            null
        } else {
            IslandLiveTrackInfo(
                title = song.title,
                artist = song.artist,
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
    val lyrics = remember(packageName, song.lyric, song.nextLyric) {
        if (packageName == null) {
            null
        } else {
            IslandLiveLyrics(
                lyric = song.lyric,
                nextLyric = song.nextLyric,
            )
        }
    }
    CompositionLocalProvider(
        LocalIslandLiveTrackInfo provides trackInfo,
        LocalIslandLiveLyrics provides lyrics,
        content = content,
    )
}

/** 封面取色与系统界面边缘光效同一条路径（IslandProgressGlowController）：取暗色组，取不到时用封面采样兜底色。 */
internal object IslandLiveCoverColors {
    class Colors(val single: Int, val gradient: List<Int>)

    private class CacheEntry(
        val bitmapRef: WeakReference<Bitmap>,
        val generationId: Int,
        val coverKey: String?,
        val colors: Colors,
    )

    private const val MAX_CACHE_ENTRIES = 8
    private val cacheLock = Any()
    private val cache = ArrayList<CacheEntry>(MAX_CACHE_ENTRIES)

    fun cached(cover: Bitmap, coverKey: String?): Colors? {
        if (cover.isRecycled) return null
        val generationId = cover.generationId
        synchronized(cacheLock) {
            cache.removeAll { it.bitmapRef.get()?.let { b -> b.isRecycled } ?: true }
            val index = cache.indexOfLast {
                it.bitmapRef.get() === cover && it.generationId == generationId && it.coverKey == coverKey
            }
            if (index < 0) return null
            val entry = cache.removeAt(index)
            cache.add(entry)
            return entry.colors
        }
    }

    fun resolve(cover: Bitmap, coverKey: String?): Colors? {
        cached(cover, coverKey)?.let { return it }
        val single = progressColors(cover, useGradient = false, coverKey)?.firstOrNull() ?: return null
        val gradient = progressColors(cover, useGradient = true, coverKey)?.toList() ?: listOf(single)
        val result = Colors(single, gradient)
        val generationId = cover.generationId
        synchronized(cacheLock) {
            cache.removeAll {
                val target = it.bitmapRef.get()
                target == null || target.isRecycled ||
                    (target === cover && it.coverKey == coverKey)
            }
            if (cache.size >= MAX_CACHE_ENTRIES) cache.removeAt(0)
            cache.add(CacheEntry(WeakReference(cover), generationId, coverKey, result))
        }
        return result
    }

    internal fun clearCacheForTest() {
        synchronized(cacheLock) {
            cache.clear()
        }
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
