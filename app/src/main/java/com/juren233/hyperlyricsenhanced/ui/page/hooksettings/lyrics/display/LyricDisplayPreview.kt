/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.display

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily as PlatformFontFamily
import android.graphics.fonts.FontStyle
import android.util.LruCache
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.IslandFontWeightMode
import com.juren233.hyperlyricsenhanced.common.coroutines.ModuleDispatchers
import com.juren233.hyperlyricsenhanced.root.utils.FontHelper
import com.juren233.hyperlyricsenhanced.root.utils.LyricStyleHelper
import com.juren233.hyperlyricsenhanced.ui.component.SectionEnter
import com.juren233.hyperlyricsenhanced.ui.component.SectionExit
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.PreviewSong
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.rememberPreviewSong
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.IslandPreviewCard
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.IslandSampleCover
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.systemMonetAccent
import java.io.File
import java.lang.ref.WeakReference
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text

internal const val LYRIC_DISPLAY_PREVIEW_TEST_TAG = "lyric_display_preview"

/** 次要行相对主行的不透明度。 */
private const val SECONDARY_LINE_ALPHA = 0.6f

/**
 * 「文字样式」顶部的实时字样预览：黑色胶囊里按当前字号、次要行比例、颜色来源与字体字形显示两行歌词。
 * 有歌在播放时显示当前这句和它的翻译（没有翻译时只显示一行），封面色与封面渐变色按超级岛同一条取色代码从当前封面取；
 * 没在播放时用示例歌词和示意图里那张示例封面的颜色。
 */
@Composable
internal fun LyricDisplayPreview(
    textSize: Int,
    textSizeRatio: Float,
    fontColorMode: Int,
    customFontColor: Int,
    customFontPath: String,
    fontWeight: Int,
    fontWeightMode: Int,
    fontItalic: Boolean,
    narrowLatinFont: Boolean,
) {
    val context = LocalContext.current
    val samplePrimary = stringResource(R.string.sample_lyric_display_primary)
    val sampleSecondary = stringResource(R.string.sample_lyric_display_secondary)
    val sample = remember(samplePrimary, sampleSecondary) {
        PreviewSong(title = "", artist = "", lyric = samplePrimary, translation = sampleSecondary)
    }
    val song = rememberPreviewSong(sample)
    val secondaryText = song.translation.ifBlank { song.roma }
    val coverColors = rememberLiveCoverColors(song, fontColorMode)
    val monet = systemMonetAccent(fallback = Color.White)
    val brush = when (fontColorMode) {
        FONT_COLOR_MODE_COVER_GRADIENT ->
            Brush.horizontalGradient(coverColors?.takeIf { it.size >= 2 } ?: IslandSampleCover.Colors)
        else -> null
    }
    val color = when (fontColorMode) {
        FONT_COLOR_MODE_MONET -> monet
        FONT_COLOR_MODE_COVER -> coverColors?.firstOrNull() ?: IslandSampleCover.Primary
        FONT_COLOR_MODE_CUSTOM -> Color(customFontColor)
        // 默认与跟随状态栏颜色：超级岛深色底上为白字。
        else -> Color.White
    }
    val effectiveWeight = (if (fontWeightMode == IslandFontWeightMode.CUSTOM) fontWeight else FontStyle.FONT_WEIGHT_NORMAL)
        .coerceIn(FontStyle.FONT_WEIGHT_MIN, FontStyle.FONT_WEIGHT_MAX)
    val fontFamily = rememberPreviewFontFamily(
        assets = context.assets,
        customFontPath = customFontPath,
        weight = effectiveWeight,
        italic = fontItalic,
        narrowLatin = narrowLatinFont,
    )
    val base = if (brush != null) TextStyle(brush = brush) else TextStyle(color = color)
    IslandPreviewCard(modifier = Modifier.testTag(LYRIC_DISPLAY_PREVIEW_TEST_TAG)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = song.lyric,
                style = base,
                fontSize = textSize.sp,
                fontFamily = fontFamily,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // 隐藏时文字保留上一次的值，收起动画里不闪空行。
            val shownSecondary = remember { mutableListOf(secondaryText) }
            if (secondaryText.isNotEmpty()) shownSecondary[0] = secondaryText
            AnimatedVisibility(visible = secondaryText.isNotEmpty(), enter = SectionEnter, exit = SectionExit) {
                Text(
                    text = shownSecondary[0],
                    style = base,
                    fontSize = (textSize * textSizeRatio).sp,
                    fontFamily = fontFamily,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.alpha(SECONDARY_LINE_ALPHA),
                )
            }
        }
    }
}

/**
 * 当前封面的文字色：走超级岛注入端同一条取色代码（[LyricStyleHelper.resolveTextColors]）。
 * K-means 取色放到后台 [ModuleDispatchers.Default] 计算，并用内存缓存避免换句或重复切页重算；
 * 示例内容、非封面取色或取不到时为 null，调用方退回示例封面的颜色。
 */
@Composable
private fun rememberLiveCoverColors(song: PreviewSong, fontColorMode: Int): List<Color>? {
    val context = LocalContext.current
    val cover = song.cover
    val coverKey = song.coverKey
    val source = when (fontColorMode) {
        FONT_COLOR_MODE_COVER -> LyricStyleHelper.TextColorSource.COVER
        FONT_COLOR_MODE_COVER_GRADIENT -> LyricStyleHelper.TextColorSource.COVER_GRADIENT
        else -> null
    }
    val colors by produceState<List<Color>?>(
        initialValue = if (cover != null && source != null) LiveCoverColorCache.get(cover, coverKey, source) else null,
        key1 = cover,
        key2 = coverKey,
        key3 = source,
    ) {
        if (cover == null || source == null) {
            value = null
            return@produceState
        }
        val cached = LiveCoverColorCache.get(cover, coverKey, source)
        if (cached != null) {
            value = cached
            return@produceState
        }
        val res = context.resources
        value = withContext(ModuleDispatchers.Default) {
            runCatching {
                LyricStyleHelper.resolveTextColors(
                    source = source,
                    res = res,
                    albumBitmap = cover,
                    mediaColorKey = coverKey,
                ).takeIf { it.fallbackReason == null }?.primary?.map(::Color)
            }.getOrNull()?.also { resolved ->
                LiveCoverColorCache.put(cover, coverKey, source, resolved)
            }
        }
    }
    return colors
}

private object LiveCoverColorCache {
    private class Entry(
        val bitmapRef: WeakReference<Bitmap>,
        val generationId: Int,
        val coverKey: String?,
        val source: LyricStyleHelper.TextColorSource,
        val colors: List<Color>,
    )

    private const val MAX_ENTRIES = 8
    private val lock = Any()
    private val entries = ArrayList<Entry>(MAX_ENTRIES)

    fun get(
        cover: Bitmap,
        coverKey: String?,
        source: LyricStyleHelper.TextColorSource,
    ): List<Color>? {
        if (cover.isRecycled) return null
        val generationId = cover.generationId
        synchronized(lock) {
            entries.removeAll { it.bitmapRef.get()?.isRecycled != false }
            val index = entries.indexOfLast {
                it.bitmapRef.get() === cover &&
                    it.generationId == generationId &&
                    it.coverKey == coverKey &&
                    it.source == source
            }
            if (index < 0) return null
            val entry = entries.removeAt(index)
            entries.add(entry)
            return entry.colors
        }
    }

    fun put(
        cover: Bitmap,
        coverKey: String?,
        source: LyricStyleHelper.TextColorSource,
        colors: List<Color>,
    ) {
        if (cover.isRecycled) return
        val generationId = cover.generationId
        synchronized(lock) {
            entries.removeAll {
                val target = it.bitmapRef.get()
                target == null || target.isRecycled ||
                    (target === cover && it.coverKey == coverKey && it.source == source)
            }
            if (entries.size >= MAX_ENTRIES) entries.removeAt(0)
            entries.add(Entry(WeakReference(cover), generationId, coverKey, source, colors))
        }
    }
}

internal data class PreviewTypefaceKey(
    val customFontPath: String,
    val weight: Int,
    val italic: Boolean,
    val narrowLatin: Boolean,
)

/**
 * 缓存预览使用的字体与自定义字体源文件解析结果：
 * 拖动字重滑块时命中缓存直接复用，未命中则在 [ModuleDispatchers.IO] 上构建，不在主线程反复重建 Typeface。
 */
internal object PreviewTypefaceCache {
    private const val MAX_FONT_FAMILIES = 32
    private const val MAX_CUSTOM_FILES = 4

    private val lock = Any()
    private val fontFamilies = LruCache<PreviewTypefaceKey, FontFamily>(MAX_FONT_FAMILIES)
    private val customBaseTypefaces = LruCache<String, Typeface>(MAX_CUSTOM_FILES)
    private val customFallbackFamilies = LruCache<String, PlatformFontFamily>(MAX_CUSTOM_FILES)

    var cacheHits: Int = 0
        private set
    var builds: Int = 0
        private set

    fun getOrNull(key: PreviewTypefaceKey): FontFamily? = synchronized(lock) {
        fontFamilies.get(key)?.also { cacheHits++ }
    }

    fun getOrCreate(key: PreviewTypefaceKey, assets: AssetManager): FontFamily {
        getOrNull(key)?.let { return it }
        val built = FontFamily(buildTypeface(assets, key))
        synchronized(lock) {
            fontFamilies.get(key)?.let { return it }
            fontFamilies.put(key, built)
            builds++
        }
        return built
    }

    internal fun clearForTest() {
        synchronized(lock) {
            fontFamilies.evictAll()
            customBaseTypefaces.evictAll()
            customFallbackFamilies.evictAll()
            cacheHits = 0
            builds = 0
        }
    }

    private fun resolveCustomFile(path: String): File? =
        path.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.canRead() }

    private fun customBaseTypeface(path: String): Typeface? {
        if (path.isBlank()) return null
        synchronized(lock) {
            customBaseTypefaces.get(path)?.let { return it }
        }
        val file = resolveCustomFile(path) ?: return null
        val loaded = runCatching { Typeface.createFromFile(file) }.getOrNull() ?: return null
        synchronized(lock) {
            customBaseTypefaces.put(path, loaded)
        }
        return loaded
    }

    private fun customFallbackFamily(path: String): PlatformFontFamily? {
        if (path.isBlank()) return null
        synchronized(lock) {
            customFallbackFamilies.get(path)?.let { return it }
        }
        val file = resolveCustomFile(path) ?: return null
        val built = runCatching { PlatformFontFamily.Builder(Font.Builder(file).build()).build() }.getOrNull()
            ?: return null
        synchronized(lock) {
            customFallbackFamilies.put(path, built)
        }
        return built
    }

    private fun buildTypeface(assets: AssetManager, key: PreviewTypefaceKey): Typeface {
        val coercedWeight = key.weight.coerceIn(FontStyle.FONT_WEIGHT_MIN, FontStyle.FONT_WEIGHT_MAX)
        if (key.narrowLatin) {
            val slant = if (key.italic) FontStyle.FONT_SLANT_ITALIC else FontStyle.FONT_SLANT_UPRIGHT
            runCatching {
                val narrow = Font.Builder(assets, FontHelper.NARROW_FONT_ASSET_PATH)
                    .setFontVariationSettings("'wght' $coercedWeight, 'wdth' ${FontHelper.NARROW_FONT_WIDTH}")
                    .setWeight(coercedWeight)
                    .setSlant(slant)
                    .build()
                val builder = Typeface.CustomFallbackBuilder(PlatformFontFamily.Builder(narrow).build())
                customFallbackFamily(key.customFontPath)?.let(builder::addCustomFallback)
                builder.setStyle(FontStyle(coercedWeight, slant)).build()
            }.getOrNull()?.let { return it }
        }
        val base = customBaseTypeface(key.customFontPath) ?: Typeface.DEFAULT
        return Typeface.create(base, coercedWeight, key.italic)
    }
}

@Composable
private fun rememberPreviewFontFamily(
    assets: AssetManager,
    customFontPath: String,
    weight: Int,
    italic: Boolean,
    narrowLatin: Boolean,
): FontFamily {
    val key = PreviewTypefaceKey(
        customFontPath = customFontPath,
        weight = weight,
        italic = italic,
        narrowLatin = narrowLatin,
    )
    val cached = PreviewTypefaceCache.getOrNull(key)
    var lastResolved by remember { mutableStateOf(cached ?: FontFamily.Default) }
    val resolved by produceState(
        initialValue = cached ?: lastResolved,
        key1 = key,
        key2 = assets,
    ) {
        val hit = PreviewTypefaceCache.getOrNull(key)
        if (hit != null) {
            lastResolved = hit
            value = hit
            return@produceState
        }
        val built = withContext(ModuleDispatchers.IO) {
            PreviewTypefaceCache.getOrCreate(key, assets)
        }
        lastResolved = built
        value = built
    }
    return cached ?: resolved
}
