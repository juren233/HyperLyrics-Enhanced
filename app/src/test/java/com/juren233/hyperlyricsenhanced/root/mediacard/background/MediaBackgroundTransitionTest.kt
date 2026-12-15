/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.mediacard.background

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.TransitionDrawable
import android.os.SystemClock
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.background.MediaMonetPalette
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.background.NotificationMediaBackgroundRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MediaBackgroundTransitionTest {

    @Test
    fun `transition midpoint stays fully opaque on transparent canvas while blending colors`() {
        val prev = ColorDrawable(Color.rgb(200, 20, 20))
        val next = ColorDrawable(Color.rgb(20, 200, 20))
        val transition = MediaBackgroundTransition.create(prev, next)
        assertFalse(transition.isCrossFadeEnabled)
        transition.setBounds(0, 0, 16, 16)

        transition.startTransition(MediaBackgroundTransition.DURATION_MS)
        // 首次 draw 锁存起始 uptimeMillis，随后推进到 50% 中点。
        val initBitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        transition.draw(Canvas(initBitmap))
        val startPixel = initBitmap.getPixel(8, 8)
        assertEquals("过渡起点必须保持 100% 不透明", 255, Color.alpha(startPixel))
        initBitmap.recycle()

        ShadowSystemClock.advanceBy(Duration.ofMillis((MediaBackgroundTransition.DURATION_MS / 2).toLong()))
        assertTrue(SystemClock.uptimeMillis() > 0)

        val midBitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        // 画布初始完全透明，若存在 cross-fade 空洞则中点 alpha 会跌至 ~191。
        midBitmap.eraseColor(Color.TRANSPARENT)
        transition.draw(Canvas(midBitmap))
        val midPixel = midBitmap.getPixel(8, 8)
        midBitmap.recycle()

        assertEquals("过渡中点必须保持 100% 不透明，零透底", 255, Color.alpha(midPixel))
        assertTrue("中点应包含旧图红色分量，实际 R=${Color.red(midPixel)}", Color.red(midPixel) in 80..140)
        assertTrue("中点应包含新图绿色分量，实际 G=${Color.green(midPixel)}", Color.green(midPixel) in 80..140)
    }

    @Test
    fun `create unwraps nested TransitionDrawable to avoid multi-layer stacking`() {
        val a = ColorDrawable(Color.RED)
        val b = ColorDrawable(Color.GREEN)
        val c = ColorDrawable(Color.BLUE)

        val first = MediaBackgroundTransition.create(a, b)
        val second = MediaBackgroundTransition.create(first, c)

        assertFalse(second.isCrossFadeEnabled)
        assertFalse(second.getDrawable(0) is TransitionDrawable)
        assertSame(b, second.getDrawable(0))
        assertSame(c, second.getDrawable(1))
    }

    @Test
    fun `renderer fills opaque backdrop even when source artwork has transparent corners`() {
        val context = RuntimeEnvironment.getApplication()
        val transparentCornerArtwork = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.TRANSPARENT)
            // 仅中心 32x32 有颜色，四周完全透明（模拟透明底应用图标回退）。
            for (x in 16 until 48) {
                for (y in 16 until 48) {
                    setPixel(x, y, Color.rgb(180, 60, 40))
                }
            }
        }
        val renderer = NotificationMediaBackgroundRenderer {
            val shades = List(13) { idx -> Color.rgb(30 + idx * 15, 25 + idx * 12, 40 + idx * 10) }
            MediaMonetPalette(shades, shades, shades, shades)
        }
        val drawable = BitmapDrawable(context.resources, transparentCornerArtwork)

        // 样式 3（径向渐变）、4（线性渐变）、5（柔光封面）不依赖硬件模糊，可直接全像素验收。
        listOf(3, 4, 5).forEach { style ->
            val rendered = renderer.renderDrawable(
                context = context,
                artworkDrawable = drawable,
                packageName = context.packageName,
                style = style,
                blurAmount = 10,
                autoInvert = true,
                softCoverTone = 0,
                width = 120,
                height = 60,
            )
            assertNotNull("style=$style 应成功渲染", rendered)
            val bitmap = rendered!!.bitmap
            listOf(
                0 to 0,
                bitmap.width - 1 to 0,
                0 to bitmap.height - 1,
                bitmap.width - 1 to bitmap.height - 1,
                bitmap.width / 2 to bitmap.height / 2,
            ).forEach { (x, y) ->
                assertEquals(
                    "style=$style 坐标 ($x,$y) 必须保持 100% 不透明",
                    255,
                    Color.alpha(bitmap.getPixel(x, y))
                )
            }
            bitmap.recycle()
        }
        transparentCornerArtwork.recycle()
        renderer.close()
    }
}
