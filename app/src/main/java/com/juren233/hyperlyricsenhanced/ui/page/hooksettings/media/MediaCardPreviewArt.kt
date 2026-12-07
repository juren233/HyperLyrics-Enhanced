package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.media

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.juren233.hyperlyricsenhanced.common.color.ColorExtractor
import com.juren233.hyperlyricsenhanced.root.mediacard.MediaAmbientFlowPaletteExtractor
import com.juren233.hyperlyricsenhanced.root.mediacard.MediaArtworkSampler
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.drawSampleCoverContent

/** 媒体卡片预览用的示例封面「海上日落」，和超级岛各处示意图同一张。 */
internal object MediaCardPreviewArt {
    const val COVER_SIZE = 264

    fun sampleCover(size: Int = COVER_SIZE): Bitmap {
        val image = ImageBitmap(size, size)
        CanvasDrawScope().draw(
            Density(1f),
            LayoutDirection.Ltr,
            androidx.compose.ui.graphics.Canvas(image),
            Size(size.toFloat(), size.toFloat()),
        ) {
            drawSampleCoverContent(size.toFloat())
        }
        return image.asAndroidBitmap()
    }

    /** 后台提取好的封面配色：供通知中心与超级岛展开态两张预览卡共享。 */
    class Palette(
        val rawColors: List<Int>,
        val coverFlowColor: Int?,
    )

    @Volatile
    internal var onPaletteExtractedForTest: (() -> Unit)? = null

    fun extractPalette(cover: Bitmap): Palette {
        onPaletteExtractedForTest?.invoke()
        val rawColors = ColorExtractor.extractThemePalette(cover, 3).rawColors
        val coverFlowColor = MediaArtworkSampler.sample(cover)?.let { sample ->
            try {
                MediaAmbientFlowPaletteExtractor.extractCoverMainColor(sample)
            } finally {
                sample.recycle()
            }
        }
        return Palette(rawColors = rawColors, coverFlowColor = coverFlowColor)
    }

    class Artwork(val cover: Bitmap) {
        private val palette = extractPalette(cover)

        /** 封面占比最高的几种颜色；系统界面的动态流光取主色拿不到时，用第一种代替。 */
        val rawColors: List<Int> get() = palette.rawColors

        /** 「封面色流光」的主色：与系统界面里的取色是同一条代码路径（先缩样再取色）。 */
        val coverFlowColor: Int? get() = palette.coverFlowColor
    }
}
