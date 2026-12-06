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

    class Artwork(val cover: Bitmap) {
        /** 封面占比最高的几种颜色；系统界面的动态流光取主色拿不到时，用第一种代替。 */
        val rawColors: List<Int> = ColorExtractor.extractThemePalette(cover, 3).rawColors

        /** 「封面色流光」的主色：与系统界面里的取色是同一条代码路径（先缩样再取色）。 */
        val coverFlowColor: Int? = MediaArtworkSampler.sample(cover)?.let { sample ->
            try {
                MediaAmbientFlowPaletteExtractor.extractCoverMainColor(sample)
            } finally {
                sample.recycle()
            }
        }
    }
}
