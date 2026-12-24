/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import com.juren233.hyperlyricsenhanced.common.lyric.AppleLyricsBlurPolicy
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "zh-rCN-w400dp-h890dp-xxhdpi")
class StandbyBottomBlurAndFadeVisualTest {

    @Test
    fun `bottom twenty percent viewport fade zeroes alpha cleanly on real StandbyLyricsViewport`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val viewport = StandbyLyricsViewport(activity)
        val column = StandbyLyricsColumn(activity)
        val w = 900
        val h = 1000
        val solidBar = object : View(activity) {
            private val paint = Paint().apply { color = Color.WHITE }
            override fun onDraw(canvas: Canvas) {
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            }
        }
        column.addView(solidBar, FrameLayout.LayoutParams(w, h))
        viewport.addView(column, FrameLayout.LayoutParams(w, h))
        viewport.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
        )
        viewport.layout(0, 0, w, h)

        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.TRANSPARENT)
        viewport.draw(Canvas(bmp))

        val aMid = Color.alpha(bmp.getPixel(w / 2, (h * 0.50f).toInt()))
        val aFadeStart = Color.alpha(bmp.getPixel(w / 2, (h * 0.80f).toInt()))
        val a90 = Color.alpha(bmp.getPixel(w / 2, (h * 0.90f).toInt()))
        val a96 = Color.alpha(bmp.getPixel(w / 2, (h * 0.96f).toInt()))
        val aBottom = Color.alpha(bmp.getPixel(w / 2, h - 1))

        assertTrue("mid alpha expected ~255, got $aMid", aMid >= 250)
        assertTrue("80% alpha expected ~255, got $aFadeStart", aFadeStart >= 245)
        assertTrue("90% alpha expected ~127, got $a90", a90 in 110..145)
        assertTrue("96% alpha expected ~51, got $a96", a96 in 36..66)
        assertTrue("bottom edge alpha expected ~0, got $aBottom", aBottom <= 3)
    }

    @Test
    fun `render offline before and after comparison for intro dots plus eight portrait lines`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val density = 3f
        val minDp = 3f
        val maxDp = 6.5f
        val panelW = 1040
        val panelH = 1280
        val lines = listOf(
            "• • •",
            "When the night starts falling down",
            "Shadows stretch across the room",
            "Hold my breath and count the lights",
            "Every echo fades to blue",
            "Distant rain against the glass",
            "Keep the quiet melody",
            "Nothing left to pull us back",
            "Floating softly out of sight",
        )
        val rowHeight = 132
        val tops = IntArray(lines.size) { 24 + it * rowHeight }
        val bottoms = IntArray(lines.size) { 24 + (it + 1) * rowHeight }
        val visibleRange = StandbyAodPolicy.resolveVisibleBlurRange(
            itemCount = lines.size,
            viewportHeight = panelH,
            minColumnY = 0f,
            maxColumnY = 0f,
            bleedYPx = StandbyAodPolicy.LYRIC_BLUR_BLEED_Y_DP * density,
            prefetchPx = StandbyAodPolicy.BLUR_VIEWPORT_PREFETCH_DP * density,
            itemTopAt = { tops[it] },
            itemBottomAt = { bottoms[it] },
        )!!
        // 行 7（第 7 行歌词）和行 8 均位于视口内且必须保留最远档模糊。
        assertTrue(7 in visibleRange)
        assertTrue(8 in visibleRange)
        val expectedMaxPx = AppleLyricsBlurPolicy.nativeBlurRadiusPx(5, minDp, maxDp, density)
        assertEquals(
            expectedMaxPx,
            StandbyAodPolicy.blurRadiusPx(
                distance = 7,
                mode = AppleLyricsBlurPolicy.NATIVE,
                nativeMinRadiusDp = minDp,
                nativeMaxRadiusDp = maxDp,
                advancedMinRadiusPx = 13,
                advancedMaxRadiusPx = 26,
                density = density,
                inViewportWindow = true,
            ),
        )
        assertEquals(
            expectedMaxPx,
            StandbyAodPolicy.blurRadiusPx(
                distance = 8,
                mode = AppleLyricsBlurPolicy.NATIVE,
                nativeMinRadiusDp = minDp,
                nativeMaxRadiusDp = maxDp,
                advancedMinRadiusPx = 13,
                advancedMaxRadiusPx = 26,
                density = density,
                inViewportWindow = true,
            ),
        )

        fun renderColumn(useOldHardCutoff: Boolean, label: String): Bitmap {
            val viewport = StandbyLyricsViewport(activity)
            val column = StandbyLyricsColumn(activity).apply {
                setPadding(36, 24, 36, 24)
            }
            lines.forEachIndexed { idx, text ->
                val radiusPx = if (useOldHardCutoff && idx > StandbyAodPolicy.MAX_BLUR_WINDOW_DISTANCE) {
                    0
                } else {
                    StandbyAodPolicy.blurRadiusPx(
                        distance = idx,
                        mode = AppleLyricsBlurPolicy.NATIVE,
                        nativeMinRadiusDp = minDp,
                        nativeMaxRadiusDp = maxDp,
                        advancedMinRadiusPx = 13,
                        advancedMaxRadiusPx = 26,
                        density = density,
                        inViewportWindow = idx in visibleRange,
                    )
                }
                val row = object : TextView(activity) {
                    override fun onDraw(canvas: Canvas) {
                        val p = paint
                        p.maskFilter = if (radiusPx > 0) {
                            BlurMaskFilter(radiusPx.toFloat(), BlurMaskFilter.Blur.NORMAL)
                        } else {
                            null
                        }
                        super.onDraw(canvas)
                        p.maskFilter = null
                    }
                }.apply {
                    this.text = text
                    textSize = 22f
                    typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                    setTextColor(Color.WHITE)
                    alpha = StandbyAodPolicy.alphaForDistance(idx)
                    includeFontPadding = false
                }
                column.addView(row, FrameLayout.LayoutParams(panelW - 72, rowHeight))
            }
            viewport.addView(column, FrameLayout.LayoutParams(panelW, panelH))
            viewport.measure(
                View.MeasureSpec.makeMeasureSpec(panelW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(panelH, View.MeasureSpec.EXACTLY),
            )
            viewport.layout(0, 0, panelW, panelH)

            val out = Bitmap.createBitmap(panelW, panelH + 80, Bitmap.Config.ARGB_8888)
            val c = Canvas(out)
            c.drawColor(Color.rgb(18, 18, 22))
            val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 34f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            c.drawText(label, 36f, 52f, labelPaint)
            c.save()
            c.translate(0f, 80f)
            viewport.draw(c)
            c.restore()

            val tagPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(160, 210, 255)
                textSize = 22f
            }
            lines.indices.forEach { idx ->
                val r = if (useOldHardCutoff && idx > StandbyAodPolicy.MAX_BLUR_WINDOW_DISTANCE) {
                    0
                } else {
                    StandbyAodPolicy.blurRadiusPx(
                        distance = idx,
                        mode = AppleLyricsBlurPolicy.NATIVE,
                        nativeMinRadiusDp = minDp,
                        nativeMaxRadiusDp = maxDp,
                        advancedMinRadiusPx = 13,
                        advancedMaxRadiusPx = 26,
                        density = density,
                        inViewportWindow = idx in visibleRange,
                    )
                }
                c.drawText("d=$idx r=${r}px", panelW - 180f, 80f + 24f + idx * rowHeight + 48f, tagPaint)
            }
            return out
        }

        val before = renderColumn(useOldHardCutoff = true, label = "BEFORE 250300 (distance > 6 -> r=0px)")
        val after = renderColumn(useOldHardCutoff = false, label = "AFTER (viewport blur window, max=${expectedMaxPx}px)")

        val combined = Bitmap.createBitmap(before.width + after.width + 24, before.height, Bitmap.Config.ARGB_8888)
        Canvas(combined).apply {
            drawColor(Color.BLACK)
            drawBitmap(before, 0f, 0f, null)
            drawBitmap(after, before.width + 24f, 0f, null)
        }
        val outDir = File("build/reports/standby-bottom-blur").apply { mkdirs() }
        val outFile = File(outDir, "before_after.png")
        FileOutputStream(outFile).use { combined.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue(outFile.isFile && outFile.length() > 10_000L)
    }
}
