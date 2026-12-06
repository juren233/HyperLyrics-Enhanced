package com.juren233.hyperlyricsenhanced.root.utils

import com.juren233.hyperlyricsenhanced.common.IslandSystemColors
import com.juren233.hyperlyricsenhanced.common.FloatPreferences
import android.content.SharedPreferences
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Color
import android.util.TypedValue
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.color.CoverGradientTextContrastOptimizer
import com.juren233.hyperlyricsenhanced.common.color.CoverTextGradientPaletteOptimizer
import com.juren233.hyperlyricsenhanced.root.island.IslandRuntimePreferenceReader
import com.juren233.hyperlyricsenhanced.root.island.IslandSlotContentAssembler
import com.juren233.hyperlyricsenhanced.root.island.IslandSlotRuntimeConfig
import com.juren233.hyperlyricsenhanced.lyric.view.Highlight
import com.juren233.hyperlyricsenhanced.lyric.view.LyricViewStyle
import com.juren233.hyperlyricsenhanced.lyric.view.Marquee
import com.juren233.hyperlyricsenhanced.lyric.view.TextLook
import com.juren233.hyperlyricsenhanced.lyric.view.TitleSlot
import com.juren233.hyperlyricsenhanced.lyric.view.WordMotion

/**
 * 歌词样式构建助手
 * 负责根据用户配置和歌曲信息（如封面）生成 RichLyricLineView 所需的样式对象
 */
object LyricStyleHelper {

    internal enum class FallbackReason {
        SETTING_DISABLED,
        NO_ARTWORK_OR_CACHE
    }

    internal data class ColorResolution(
        val useMonetColor: Boolean,
        val useStatusBarColor: Boolean,
        val useCoverColor: Boolean,
        val useCoverGradient: Boolean,
        val paletteSource: CoverColorHelper.PaletteSource?,
        val requestedKey: String?,
        val resolvedKey: String?,
        val artworkSignature: Int?,
        val contrastAdjustment: CoverGradientTextContrastOptimizer.Adjustment?,
        val fallbackReason: FallbackReason?,
        val primaryColors: IntArray,
        val backgroundColors: IntArray,
        val highlightColors: IntArray
    ) {
        val usesDefaultColors: Boolean
            get() = fallbackReason != null
    }

    internal data class CustomTextColorPalette(
        val primary: IntArray,
        val background: IntArray,
        val highlight: IntArray,
    )

    internal fun customTextColorPalette(color: Int): CustomTextColorPalette {
        val alpha = (color ushr 24) and 0xFF
        val backgroundAlpha = alpha * 3 / 4
        val backgroundColor = (backgroundAlpha shl 24) or (color and 0x00FFFFFF)
        return CustomTextColorPalette(
            primary = intArrayOf(color),
            background = intArrayOf(backgroundColor),
            highlight = intArrayOf(color),
        )
    }

    internal fun withStatusBarTextColor(style: LyricViewStyle, color: Int): LyricViewStyle {
        val palette = customTextColorPalette(color)
        return style.copy(
            primary = style.primary.copy(color = palette.primary),
            secondary = style.secondary.copy(
                color = if (style.secondary.size > 0f) palette.primary else intArrayOf(Color.TRANSPARENT),
            ),
            highlight = style.highlight.copy(background = palette.background, foreground = palette.highlight),
        )
    }

    internal fun monetTextColorPalette(color: Int): CustomTextColorPalette =
        customTextColorPalette(color)

    internal data class StyleBuildResult(
        val style: LyricViewStyle,
        val colorResolution: ColorResolution
    )

    /**
     * 构建歌词样式对象
     */
    fun buildStyle(
        prefs: SharedPreferences,
        res: Resources,
        mode: Int,
        albumBitmap: Bitmap? = null,
        mediaColorKey: String? = CoverColorHelper.currentMediaKey()
    ): LyricViewStyle = buildStyleWithDiagnostics(
        prefs = prefs,
        res = res,
        mode = mode,
        albumBitmap = albumBitmap,
        mediaColorKey = mediaColorKey
    ).style

    internal fun buildStyleWithDiagnostics(
        prefs: SharedPreferences,
        res: Resources,
        mode: Int,
        albumBitmap: Bitmap? = null,
        mediaColorKey: String? = CoverColorHelper.currentMediaKey(),
        statusBarTextColor: Int = Color.WHITE,
    ): StyleBuildResult {
        val fontSize = prefs.getInt(RootConstants.KEY_HOOK_TEXT_SIZE, RootConstants.DEFAULT_HOOK_TEXT_SIZE)
        val baseTf = FontHelper.loadBaseTypeface(prefs)
        val narrowTf = FontHelper.loadNarrowTypeface(prefs)

        val textSizeRatio = FloatPreferences.read(prefs, RootConstants.KEY_HOOK_TEXT_SIZE_RATIO, RootConstants.DEFAULT_HOOK_TEXT_SIZE_RATIO)
        val primarySizePx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, fontSize.toFloat(), res.displayMetrics)

        val isMetadataDualLine = (mode == 5 || mode == 6)
        // Style 层永远允许 secondary 显示；翻译开关通过 view.displayTranslation/displayRoma
        // 控制 assembler 选什么内容，无内容时 assembler 返回 alwaysShow=false → secondary GONE
        val showSecondary = isMetadataDualLine || mode == 7

        val isLyricMode = mode == 7
        val isMarqueeEnabled = if (isLyricMode) {
            prefs.getBoolean(RootConstants.KEY_HOOK_MARQUEE_MODE, RootConstants.DEFAULT_HOOK_MARQUEE_MODE)
        } else {
            prefs.getBoolean(RootConstants.KEY_HOOK_MARQUEE_METADATA_MODE, RootConstants.DEFAULT_HOOK_MARQUEE_METADATA_MODE)
        }
        val marqueeSpeed = if (isLyricMode) {
            prefs.getInt(RootConstants.KEY_HOOK_MARQUEE_SPEED, RootConstants.DEFAULT_HOOK_MARQUEE_SPEED)
        } else {
            prefs.getInt(RootConstants.KEY_HOOK_MARQUEE_METADATA_SPEED, RootConstants.DEFAULT_HOOK_MARQUEE_METADATA_SPEED)
        }
        val marqueeDelay = if (isLyricMode) {
            prefs.getInt(RootConstants.KEY_HOOK_MARQUEE_DELAY, RootConstants.DEFAULT_HOOK_MARQUEE_DELAY)
        } else {
            prefs.getInt(RootConstants.KEY_HOOK_MARQUEE_METADATA_DELAY, RootConstants.DEFAULT_HOOK_MARQUEE_METADATA_DELAY)
        }
        val marqueeLoopDelay = if (isLyricMode) {
            prefs.getInt(RootConstants.KEY_HOOK_MARQUEE_LOOP_DELAY, RootConstants.DEFAULT_HOOK_MARQUEE_LOOP_DELAY)
        } else {
            prefs.getInt(RootConstants.KEY_HOOK_MARQUEE_METADATA_LOOP_DELAY, RootConstants.DEFAULT_HOOK_MARQUEE_METADATA_LOOP_DELAY)
        }
        val infinite = if (isLyricMode) {
            prefs.getBoolean(RootConstants.KEY_HOOK_MARQUEE_INFINITE, RootConstants.DEFAULT_HOOK_MARQUEE_INFINITE)
        } else {
            prefs.getBoolean(RootConstants.KEY_HOOK_MARQUEE_METADATA_INFINITE, RootConstants.DEFAULT_HOOK_MARQUEE_METADATA_INFINITE)
        }
        val stopAtEnd = if (isLyricMode) {
            prefs.getBoolean(RootConstants.KEY_HOOK_MARQUEE_STOP_END, RootConstants.DEFAULT_HOOK_MARQUEE_STOP_END)
        } else {
            true
        }

        val useStatusBarColor = IslandRuntimePreferenceReader.getBoolean(
            prefs,
            RootConstants.KEY_HOOK_STATUS_BAR_TEXT_COLOR,
            RootConstants.DEFAULT_HOOK_STATUS_BAR_TEXT_COLOR,
        )
        // Resolve the selected font color without changing the renderer.
        val useCustomColor = IslandRuntimePreferenceReader.getBoolean(
            prefs,
            RootConstants.KEY_HOOK_CUSTOM_TEXT_COLOR_ENABLED,
            RootConstants.DEFAULT_HOOK_CUSTOM_TEXT_COLOR_ENABLED
        )
        val customTextColor = IslandRuntimePreferenceReader.getInt(
            prefs,
            RootConstants.KEY_HOOK_CUSTOM_TEXT_COLOR,
            RootConstants.DEFAULT_HOOK_CUSTOM_TEXT_COLOR
        )
        val useMonetColor = IslandRuntimePreferenceReader.getBoolean(
            prefs,
            RootConstants.KEY_HOOK_MONET_TEXT_COLOR,
            RootConstants.DEFAULT_HOOK_MONET_TEXT_COLOR
        )
        val useCoverColor = IslandRuntimePreferenceReader.getBoolean(
            prefs,
            RootConstants.KEY_HOOK_EXTRACT_COVER_TEXT_COLOR,
            RootConstants.DEFAULT_HOOK_EXTRACT_COVER_TEXT_COLOR
        )
        val useCoverGradient = IslandRuntimePreferenceReader.getBoolean(
            prefs,
            RootConstants.KEY_HOOK_EXTRACT_COVER_TEXT_GRADIENT,
            RootConstants.DEFAULT_HOOK_EXTRACT_COVER_TEXT_GRADIENT
        )
        val gradientCoverBackgroundActive =
            IslandSlotContentAssembler.isAlbumPlaced(IslandSlotRuntimeConfig.from(prefs)) &&
                IslandRuntimePreferenceReader.getInt(
                    prefs,
                    RootConstants.KEY_HOOK_ISLAND_ALBUM_COVER_STYLE,
                    RootConstants.DEFAULT_HOOK_ISLAND_ALBUM_COVER_STYLE,
                ) == RootConstants.ISLAND_ALBUM_COVER_STYLE_GRADIENT

        val source = when {
            useStatusBarColor -> TextColorSource.STATUS_BAR
            useCustomColor -> TextColorSource.CUSTOM
            useMonetColor -> TextColorSource.MONET
            useCoverColor && useCoverGradient -> TextColorSource.COVER_GRADIENT
            useCoverColor -> TextColorSource.COVER
            else -> TextColorSource.DEFAULT
        }
        val resolved = resolveTextColors(
            source = source,
            res = res,
            albumBitmap = albumBitmap,
            mediaColorKey = mediaColorKey,
            statusBarTextColor = statusBarTextColor,
            customTextColor = customTextColor,
            gradientCoverBackgroundActive = gradientCoverBackgroundActive,
        )
        val primaryColors = resolved.primary
        val bgColors = resolved.background
        val hlColors = resolved.highlight
        val resolvedPalette = resolved.palette
        val contrastAdjustment = resolved.contrastAdjustment
        val fallbackReason = resolved.fallbackReason

        val style = LyricViewStyle(
            primary = TextLook(
                color = primaryColors,
                size = primarySizePx,
                typeface = baseTf,
                narrowTypeface = narrowTf,
                relativeProgress = prefs.getBoolean(RootConstants.KEY_HOOK_SYLLABLE_RELATIVE, RootConstants.DEFAULT_HOOK_SYLLABLE_RELATIVE),
                relativeHighlight = prefs.getBoolean(RootConstants.KEY_HOOK_SYLLABLE_HIGHLIGHT, RootConstants.DEFAULT_HOOK_SYLLABLE_HIGHLIGHT),
            ),
            secondary = TextLook(
                color = if (showSecondary) primaryColors else intArrayOf(Color.TRANSPARENT),
                size = if (showSecondary) primarySizePx * textSizeRatio else 0f,
                typeface = baseTf,
                narrowTypeface = narrowTf,
            ),
            highlight = Highlight(
                background = bgColors,
                foreground = hlColors,
            ),
            marquee = Marquee(
                speed = if (isMarqueeEnabled) marqueeSpeed.toFloat() else 0f,
                initialDelay = marqueeDelay,
                loopDelay = marqueeLoopDelay,
                repeatCount = if (!isMarqueeEnabled) 0 else if (infinite) -1 else 1,
                stopAtEnd = stopAtEnd,
            ),
            gradient = prefs.getBoolean(RootConstants.KEY_HOOK_GRADIENT_PROGRESS, RootConstants.DEFAULT_HOOK_GRADIENT_PROGRESS),
            fadingEdge = prefs.getInt(RootConstants.KEY_HOOK_FADING_EDGE_LENGTH, RootConstants.DEFAULT_HOOK_FADING_EDGE_LENGTH),
            wordMotion = WordMotion(
                enabled = prefs.getBoolean(RootConstants.KEY_HOOK_WORD_MOTION_ENABLED, RootConstants.DEFAULT_HOOK_WORD_MOTION_ENABLED),
                cjkLiftFactor = FloatPreferences.read(prefs, RootConstants.KEY_HOOK_WORD_MOTION_CJK_LIFT, RootConstants.DEFAULT_HOOK_WORD_MOTION_CJK_LIFT),
                cjkWaveFactor = FloatPreferences.read(prefs, RootConstants.KEY_HOOK_WORD_MOTION_CJK_WAVE, RootConstants.DEFAULT_HOOK_WORD_MOTION_CJK_WAVE),
                latinLiftFactor = FloatPreferences.read(prefs, RootConstants.KEY_HOOK_WORD_MOTION_LATIN_LIFT, RootConstants.DEFAULT_HOOK_WORD_MOTION_LATIN_LIFT),
                latinWaveFactor = FloatPreferences.read(prefs, RootConstants.KEY_HOOK_WORD_MOTION_LATIN_WAVE, RootConstants.DEFAULT_HOOK_WORD_MOTION_LATIN_WAVE),
            ),
            placeholder = TitleSlot.NONE,
            centerIfPossible = false,
            alignRight = false,
        )
        return StyleBuildResult(
            style = style,
            colorResolution = ColorResolution(
                useStatusBarColor = useStatusBarColor,
                useMonetColor = !useStatusBarColor && !useCustomColor && useMonetColor,
                useCoverColor = !useStatusBarColor && !useCustomColor && !useMonetColor && useCoverColor,
                useCoverGradient = !useStatusBarColor && !useCustomColor && !useMonetColor && useCoverColor && useCoverGradient,
                paletteSource = resolvedPalette?.source,
                requestedKey = resolvedPalette?.requestedKey,
                resolvedKey = resolvedPalette?.resolvedKey,
                artworkSignature = resolvedPalette?.artworkSignature,
                contrastAdjustment = contrastAdjustment,
                fallbackReason = fallbackReason,
                primaryColors = primaryColors,
                backgroundColors = bgColors,
                highlightColors = hlColors
            )
        )
    }

    /** 歌词「字体颜色」的几种取色方式；超级岛封面位「应用 logo」的着色也按同一套算法取色。 */
    internal enum class TextColorSource { DEFAULT, MONET, COVER, COVER_GRADIENT, STATUS_BAR, CUSTOM }

    internal data class ResolvedTextColors(
        val primary: IntArray,
        val background: IntArray,
        val highlight: IntArray,
        val palette: CoverColorHelper.ResolvedPalette?,
        val contrastAdjustment: CoverGradientTextContrastOptimizer.Adjustment?,
        val fallbackReason: FallbackReason?,
    )

    /** 按取色方式算出文字的主色、未唱到色和已唱到色；封面取色拿不到封面时退回白色。 */
    internal fun resolveTextColors(
        source: TextColorSource,
        res: Resources,
        albumBitmap: Bitmap?,
        mediaColorKey: String?,
        statusBarTextColor: Int = Color.WHITE,
        customTextColor: Int = RootConstants.DEFAULT_HOOK_CUSTOM_TEXT_COLOR,
        gradientCoverBackgroundActive: Boolean = false,
    ): ResolvedTextColors {
        fun solid(palette: CustomTextColorPalette) = ResolvedTextColors(
            primary = palette.primary,
            background = palette.background,
            highlight = palette.highlight,
            palette = null,
            contrastAdjustment = null,
            fallbackReason = null,
        )
        fun white(reason: FallbackReason) = ResolvedTextColors(
            primary = intArrayOf(Color.WHITE),
            background = intArrayOf(Color.argb(128, 255, 255, 255)),
            highlight = intArrayOf(Color.WHITE),
            palette = null,
            contrastAdjustment = null,
            fallbackReason = reason,
        )
        return when (source) {
            TextColorSource.STATUS_BAR -> solid(customTextColorPalette(statusBarTextColor))
            TextColorSource.CUSTOM -> solid(customTextColorPalette(customTextColor))
            TextColorSource.MONET -> solid(monetTextColorPalette(resolveMonetTextColor(res)))
            TextColorSource.DEFAULT -> white(FallbackReason.SETTING_DISABLED)
            TextColorSource.COVER, TextColorSource.COVER_GRADIENT -> {
                val useCoverGradient = source == TextColorSource.COVER_GRADIENT
                val resolvedPalette = CoverColorHelper.resolveTextColors(
                    bitmap = albumBitmap,
                    useGradient = useCoverGradient,
                    songKey = mediaColorKey
                ) ?: return white(FallbackReason.NO_ARTWORK_OR_CACHE)
                val extractedTextColors = if (useCoverGradient) {
                    CoverTextGradientPaletteOptimizer.optimize(resolvedPalette.colors.second)
                } else {
                    resolvedPalette.colors.second
                }
                val contrastAdjustment = if (CoverGradientTextContrastOptimizer.shouldOptimize(
                        useCustomColor = false,
                        useMonetColor = false,
                        useCoverColor = true,
                        gradientCoverBackgroundActive = gradientCoverBackgroundActive,
                        hasArtwork = albumBitmap != null,
                    ) && albumBitmap != null
                ) {
                    val backgroundAnchors =
                        CoverGradientTextContrastOptimizer.sampleBackgroundAnchors(albumBitmap)
                    CoverGradientTextContrastOptimizer.optimize(
                        textColors = extractedTextColors,
                        backgroundAnchors = backgroundAnchors,
                    )
                } else {
                    null
                }
                val darkColors = contrastAdjustment?.colors ?: extractedTextColors
                val translucentDarkColors = darkColors.map { Color.argb(191, Color.red(it), Color.green(it), Color.blue(it)) }.toIntArray()
                ResolvedTextColors(
                    primary = darkColors,   // 无逐字/标题 -> 封面颜色
                    background = translucentDarkColors, // 未唱到 -> 封面颜色(75%透明度)
                    highlight = darkColors,        // 已唱到 -> 封面颜色
                    palette = resolvedPalette,
                    contrastAdjustment = contrastAdjustment,
                    fallbackReason = null,
                )
            }
        }
    }

    private fun resolveMonetTextColor(res: Resources): Int =
        IslandSystemColors.monetAccent(res, Color.WHITE)

}
