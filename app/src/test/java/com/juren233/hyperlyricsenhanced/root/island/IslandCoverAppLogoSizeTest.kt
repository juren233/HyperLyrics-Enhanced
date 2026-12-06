/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.island

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Icon
import android.view.View
import android.widget.ImageView
import com.juren233.hyperlyricsenhanced.root.island.IslandCoverSourceLogo.Source
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * 超级岛封面「应用 logo」的显示尺寸：通知小图标自带的透明留白要裁掉，
 * 不管图标四周留多少白，最后在 19dp 图标位里看得见的大小都和提供方 logo 一样。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IslandCoverAppLogoSizeTest {

    private val context = RuntimeEnvironment.getApplication()

    /** 系统媒体数据的替身：只带样式钩子会读的两个字段。 */
    @Suppress("unused")
    private class FakeMediaData(val packageName: String, val appIcon: Icon)

    @After
    fun tearDown() = IslandCoverSourceLogo.cleanup()

    @Test
    fun visibleBoundsCoversOnlyOpaquePixels() {
        val w = 6
        val h = 5
        val pixels = IntArray(w * h)
        pixels[1 * w + 2] = Color.WHITE
        pixels[3 * w + 4] = 0x80FFFFFF.toInt()
        // 抗锯齿淡边（不透明度不到一半）不算
        pixels[4 * w + 0] = 0x7FFFFFFF
        assertEquals(Rect(2, 1, 5, 4), IslandCoverSourceLogo.visibleBounds(pixels, w, h))
        assertNull(IslandCoverSourceLogo.visibleBounds(IntArray(w * h), w, h))
    }

    @Test
    fun paddedAndUnpaddedIconsHaveTheSameShapeAfterTrim() {
        val padded = IslandCoverSourceLogo.trimToVisible(BitmapDrawable(context.resources, square(canvas = 24, side = 16)))
        val tight = IslandCoverSourceLogo.trimToVisible(BitmapDrawable(context.resources, square(canvas = 16, side = 16)))
        assertNotNull(padded)
        assertNotNull(tight)
        // 两张都只剩图形本身：四边贴边，宽高比都是 1:1
        listOf(padded!!, tight!!).forEach { bmp ->
            val pixels = IntArray(bmp.width * bmp.height).also { bmp.getPixels(it, 0, bmp.width, 0, 0, bmp.width, bmp.height) }
            assertEquals(Rect(0, 0, bmp.width, bmp.height), IslandCoverSourceLogo.visibleBounds(pixels, bmp.width, bmp.height))
            assertEquals(bmp.width, bmp.height)
        }
        assertNull(IslandCoverSourceLogo.trimToVisible(BitmapDrawable(context.resources, Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888))))
    }

    /** 回归：通知小图标四周的留白让它在封面位上比 Apple Music 音符小一圈。 */
    @Test
    fun notificationIconShowsAsLargeAsProviderLogo() {
        // 提供方 logo 的比例照 Apple Music 插件：96×97 的图，音符 78×96
        val provider = BitmapDrawable(context.resources, rect(canvasW = 96, canvasH = 97, w = 78, h = 96))
        val providerSize = shownVisibleSize(IslandCoverSourceLogo.Resolved(provider, colorful = false, source = Source.PROVIDER))

        // 两个通知小图标：24 画布里 20 的图形（常见留白），以及 24 画布里只有 12 的图形（留白很多）
        for ((name, side) in listOf("com.example.a" to 20, "com.example.b" to 12)) {
            IslandCoverSourceLogo.record(FakeMediaData(name, Icon.createWithBitmap(square(canvas = 24, side = side))))
            val resolved = IslandCoverSourceLogo.resolve(context, name)
            assertNotNull(resolved)
            assertEquals(Source.NOTIFICATION, resolved!!.source)
            val size = shownVisibleSize(resolved)
            val longest = maxOf(size.width(), size.height())
            val providerLongest = maxOf(providerSize.width(), providerSize.height())
            assertTrue(
                "通知小图标 $name 显示 ${size.width()}×${size.height()}px，提供方 logo ${providerSize.width()}×${providerSize.height()}px",
                abs(longest - providerLongest) <= 1,
            )
        }
    }

    /** 按超级岛真实的 19dp 图标位（FIT_CENTER）显示，返回画出来的不透明区域。 */
    private fun shownVisibleSize(resolved: IslandCoverSourceLogo.Resolved): Rect {
        val slot = (19 * context.resources.displayMetrics.density).toInt()
        val view = ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        IslandCoverSourceLogo.show(view, resolved)
        view.measure(View.MeasureSpec.makeMeasureSpec(slot, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(slot, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, slot, slot)
        val bmp = Bitmap.createBitmap(slot, slot, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bmp))
        IslandCoverSourceLogo.release(view)
        val pixels = IntArray(slot * slot).also { bmp.getPixels(it, 0, slot, 0, 0, slot, slot) }
        // 只算实心部分，抗锯齿的半透明边不计
        for (i in pixels.indices) if (pixels[i] ushr 24 < 0x80) pixels[i] = 0
        return IslandCoverSourceLogo.visibleBounds(pixels, slot, slot)!!
    }

    private fun square(canvas: Int, side: Int): Bitmap = rect(canvas, canvas, side, side)

    private fun rect(canvasW: Int, canvasH: Int, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(canvasW, canvasH, Bitmap.Config.ARGB_8888)
        val left = (canvasW - w) / 2f
        val top = (canvasH - h) / 2f
        Canvas(bmp).drawRect(left, top, left + w, top + h, Paint().apply { color = Color.WHITE })
        return bmp
    }
}
