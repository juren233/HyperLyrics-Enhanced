/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.island

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import com.juren233.hyperlyricsenhanced.common.RootConstants
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** SystemUI 侧实际画出的边缘光效进度路径（用原生图形把它画到位图上核对）。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IslandProgressGlowPathTest {

    /** 超级岛背景视图里绘制光效要读取的几个取值方法。 */
    @Suppress("unused")
    class FakeIslandBackground(context: Context) : View(context) {
        fun getActualLeft(): Int = LEFT
        fun getActualTop(): Int = TOP
        fun getActualWidth(): Int = RIGHT
        fun getActualHeight(): Int = BOTTOM
        fun getStokeWidth(): Int = 6
    }

    @After
    fun tearDown() = IslandProgressGlowHooker.clearAllMediaProgress()

    private fun draw(style: Int, fraction: Float): Bitmap {
        val view = FakeIslandBackground(RuntimeEnvironment.getApplication())
        IslandProgressGlowHooker.setMediaProgress(view, fraction, intArrayOf(Color.RED), Color.TRANSPARENT, style)
        val field = IslandProgressGlowHooker::class.java.getDeclaredField("stateByBackgroundView")
        field.isAccessible = true
        val state = (field.get(IslandProgressGlowHooker) as Map<*, *>)[view]!!
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        state.javaClass.getDeclaredMethod("draw", Canvas::class.java)
            .apply { isAccessible = true }
            .invoke(state, Canvas(bitmap))
        return bitmap
    }

    private fun Bitmap.painted(x: Int, y: Int): Boolean = Color.alpha(getPixel(x, y)) > 127

    /** 两张图（经 [map] 对应后）不一致的像素数。 */
    private fun mismatches(first: Bitmap, second: Bitmap, map: (Int, Int) -> Pair<Int, Int>): Int {
        var count = 0
        for (x in 0 until WIDTH) {
            for (y in 0 until HEIGHT) {
                val (mappedX, mappedY) = map(x, y)
                if (abs(Color.alpha(first.getPixel(x, y)) - Color.alpha(second.getPixel(mappedX, mappedY))) > 96) count++
            }
        }
        return count
    }

    @Test
    fun rightBidirectional_growsSymmetricallyFromTheRightMiddle() {
        val right = RootConstants.ISLAND_PROGRESS_STYLE_RIGHT_BIDIRECTIONAL
        assertEquals(7, right)
        listOf(0.1f, 0.4f, 0.8f).forEach { fraction ->
            val shot = draw(right, fraction)
            assertTrue("右侧中点应有进度 $fraction", (RIGHT - 4..RIGHT + 3).any { shot.painted(it, MIDDLE_Y) })
            assertTrue("左侧中点还不该有进度 $fraction", (LEFT - 4..LEFT + 4).none { shot.painted(it, MIDDLE_Y) })
            val asymmetric = mismatches(shot, shot) { x, y -> x to (TOP + BOTTOM - 1 - y) }
            assertTrue("应以右侧起点上下对称展开 $fraction：$asymmetric", asymmetric <= 8)
        }
        // 两支各走进度的一半：占 40% 时上下两边都向左画出同样长度。
        val shot = draw(right, 0.4f)
        val topReach = (0 until WIDTH).first { x -> (0 until MIDDLE_Y).any { shot.painted(x, it) } }
        val bottomReach = (0 until WIDTH).first { x -> (MIDDLE_Y until HEIGHT).any { shot.painted(x, it) } }
        assertEquals(topReach.toFloat(), bottomReach.toFloat(), 1f)
        assertTrue(topReach in LEFT + 20 until RIGHT - 60)
    }

    @Test
    fun rightBidirectional_mirrorsTheLeftBidirectionalStyle() {
        val left = draw(RootConstants.ISLAND_PROGRESS_STYLE_LEFT_BIDIRECTIONAL, 0.4f)
        val right = draw(RootConstants.ISLAND_PROGRESS_STYLE_RIGHT_BIDIRECTIONAL, 0.4f)
        val different = mismatches(right, left) { x, y -> (LEFT + RIGHT - 1 - x) to y }
        assertTrue("应与左侧起点双向互为镜像：$different", different <= 16)
    }

    private companion object {
        const val LEFT = 20
        const val TOP = 20
        const val RIGHT = 320
        const val BOTTOM = 90
        const val MIDDLE_Y = (TOP + BOTTOM) / 2
        const val WIDTH = LEFT + RIGHT
        const val HEIGHT = TOP + BOTTOM
    }
}
