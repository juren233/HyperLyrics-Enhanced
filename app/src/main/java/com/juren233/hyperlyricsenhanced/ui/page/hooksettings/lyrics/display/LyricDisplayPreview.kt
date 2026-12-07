/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.display

import android.content.res.AssetManager
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily as PlatformFontFamily
import android.graphics.fonts.FontStyle
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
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
    val fontFamily = remember(customFontPath, fontWeight, fontWeightMode, fontItalic, narrowLatinFont) {
        FontFamily(
            previewTypeface(
                assets = context.assets,
                customFontPath = customFontPath,
                weight = if (fontWeightMode == IslandFontWeightMode.CUSTOM) fontWeight else FontStyle.FONT_WEIGHT_NORMAL,
                italic = fontItalic,
                narrowLatin = narrowLatinFont,
            ),
        )
    }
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
 * 示例内容、非封面取色或取不到时为 null，调用方退回示例封面的颜色。
 */
@Composable
private fun rememberLiveCoverColors(song: PreviewSong, fontColorMode: Int): List<Color>? {
    val context = LocalContext.current
    val cover = song.cover
    return remember(cover, song.coverKey, fontColorMode) {
        val source = when (fontColorMode) {
            FONT_COLOR_MODE_COVER -> LyricStyleHelper.TextColorSource.COVER
            FONT_COLOR_MODE_COVER_GRADIENT -> LyricStyleHelper.TextColorSource.COVER_GRADIENT
            else -> null
        }
        if (cover == null || source == null) return@remember null
        runCatching {
            LyricStyleHelper.resolveTextColors(
                source = source,
                res = context.resources,
                albumBitmap = cover,
                mediaColorKey = song.coverKey,
            ).takeIf { it.fallbackReason == null }?.primary?.map(::Color)
        }.getOrNull()
    }
}

private fun previewTypeface(
    assets: AssetManager,
    customFontPath: String,
    weight: Int,
    italic: Boolean,
    narrowLatin: Boolean,
): Typeface {
    val customFile = customFontPath.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.canRead() }
    val coercedWeight = weight.coerceIn(FontStyle.FONT_WEIGHT_MIN, FontStyle.FONT_WEIGHT_MAX)
    if (narrowLatin) {
        val slant = if (italic) FontStyle.FONT_SLANT_ITALIC else FontStyle.FONT_SLANT_UPRIGHT
        runCatching {
            val narrow = Font.Builder(assets, FontHelper.NARROW_FONT_ASSET_PATH)
                .setFontVariationSettings("'wght' $coercedWeight, 'wdth' ${FontHelper.NARROW_FONT_WIDTH}")
                .setWeight(coercedWeight)
                .setSlant(slant)
                .build()
            val builder = Typeface.CustomFallbackBuilder(PlatformFontFamily.Builder(narrow).build())
            customFile?.let { builder.addCustomFallback(PlatformFontFamily.Builder(Font.Builder(it).build()).build()) }
            builder.setStyle(FontStyle(coercedWeight, slant)).build()
        }.getOrNull()?.let { return it }
    }
    val base = customFile?.let { runCatching { Typeface.createFromFile(it) }.getOrNull() } ?: Typeface.DEFAULT
    return Typeface.create(base, coercedWeight, italic)
}
