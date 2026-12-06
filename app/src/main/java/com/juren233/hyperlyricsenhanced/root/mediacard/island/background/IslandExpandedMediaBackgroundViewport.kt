package com.juren233.hyperlyricsenhanced.root.mediacard.island.background

import android.graphics.Rect
import com.juren233.hyperlyricsenhanced.common.RootConstants

/** 超级岛展开态自定义背景的尺寸取法；注入端和 App 里的卡片预览共用。 */
internal object IslandExpandedMediaBackgroundViewport {
    /** 背景按多高渲染：线性渐变按视图高度，其余按宽高里较大的一边，显示时再居中裁到视口。 */
    fun renderHeight(style: Int, width: Int, height: Int): Int =
        if (style == RootConstants.ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_LINEAR_GRADIENT) {
            height
        } else {
            maxOf(width, height)
        }

    /** 从位图里居中裁出和视口同比例的一块。 */
    fun centerCropSourceRect(
        bitmapWidth: Int,
        bitmapHeight: Int,
        targetWidth: Int,
        targetHeight: Int
    ): Rect {
        return if (bitmapWidth.toLong() * targetHeight > bitmapHeight.toLong() * targetWidth) {
            val sourceWidth = (bitmapHeight.toLong() * targetWidth / targetHeight)
                .toInt()
                .coerceIn(1, bitmapWidth)
            val left = (bitmapWidth - sourceWidth) / 2
            Rect(left, 0, left + sourceWidth, bitmapHeight)
        } else {
            val sourceHeight = (bitmapWidth.toLong() * targetHeight / targetWidth)
                .toInt()
                .coerceIn(1, bitmapHeight)
            val top = (bitmapHeight - sourceHeight) / 2
            Rect(0, top, bitmapWidth, top + sourceHeight)
        }
    }
}
