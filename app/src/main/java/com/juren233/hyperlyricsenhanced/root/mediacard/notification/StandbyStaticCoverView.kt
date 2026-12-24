/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.widget.ImageView

internal data class StandbyCoverFit(val scale: Float, val left: Float, val top: Float)

/** 从媒体卡片的居中裁剪平滑过渡到顶部对齐的完整原图。 */
internal fun portraitCoverFit(
    width: Float, height: Float,
    bitmapWidth: Float, bitmapHeight: Float,
    visibleWidth: Float, visibleHeight: Float,
    fraction: Float,
): StandbyCoverFit {
    val crop = maxOf(visibleWidth / bitmapWidth, visibleHeight / bitmapHeight)
    val fit = minOf(width / bitmapWidth, height / bitmapHeight)
    val scale = crop * (1f - fraction) + fit * fraction
    return StandbyCoverFit(
        scale,
        (width - bitmapWidth * scale) * 0.5f,
        (height - bitmapHeight * scale) * 0.5f * (1f - fraction),
    )
}

/** 边缘钳位延展补齐原图之外的区域（避免 1:1 倒影），沿用外层的底部模糊和渐隐。 */
// 由 SystemUI 的宿主 Context 直接创建，不能假定存在 AppCompat 主题。
@SuppressLint("AppCompatCustomView")
internal class StandbyStaticCoverView(context: Context) : ImageView(context) {
    private val mirrorPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val transform = Matrix()
    private var source: Bitmap? = null

    override fun setImageDrawable(drawable: Drawable?) {
        if (source != null) {
            source = null
            mirrorPaint.shader = null
        }
        super.setImageDrawable(drawable)
    }

    fun updatePortraitFit(fraction: Float, visibleWidth: Float, visibleHeight: Float): Boolean {
        val bitmap = (drawable as? BitmapDrawable)?.bitmap
        if (fraction <= 0f || bitmap == null || bitmap.isRecycled ||
            bitmap.width <= 0 || bitmap.height <= 0 || width <= 0 || height <= 0
        ) {
            if (source != null) {
                source = null
                mirrorPaint.shader = null
                invalidate()
            }
            return false
        }
        if (source !== bitmap) {
            source = bitmap
            mirrorPaint.shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        val fit = portraitCoverFit(
            width.toFloat(), height.toFloat(), bitmap.width.toFloat(), bitmap.height.toFloat(),
            visibleWidth, visibleHeight, fraction,
        )
        transform.setScale(fit.scale, fit.scale)
        transform.postTranslate(fit.left, fit.top)
        mirrorPaint.shader?.setLocalMatrix(transform)
        invalidate()
        return true
    }

    override fun onDraw(canvas: Canvas) {
        val current = source
        if (current == null || current.isRecycled) {
            if (current != null) {
                source = null
                mirrorPaint.shader = null
            }
            val bitmap = (drawable as? BitmapDrawable)?.bitmap
            if (bitmap != null && bitmap.isRecycled) return
            super.onDraw(canvas)
        } else {
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), mirrorPaint)
        }
    }
}
