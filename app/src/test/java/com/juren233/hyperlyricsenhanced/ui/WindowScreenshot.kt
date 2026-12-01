package com.juren233.hyperlyricsenhanced.ui

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.HardwareRenderer
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.media.ImageReader
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ViewRootForTest
import org.robolectric.Shadows.shadowOf

/**
 * 测试用：把窗口当前的界面同步画一帧再截下来。
 *
 * 每次截图都新建一个硬件渲染器，把 decorView 当前的显示列表录进去，画完一帧（等到出图）才返回，
 * 截到的就是调用这一刻的界面。新渲染器没有画过别的帧，这一帧不会因为和上一帧挨得太近被丢弃。
 * 录之前把所有 View 和 Compose 图层标记为需要重画：带图层的节点（离屏合成、硬件图层）在这一帧里重新画进图层，
 * 不沿用窗口上次留下的图层内容（窗口那一帧没画出来时，新建的图层里是空的）。
 * 走硬件渲染，miuix 卡片圆角用的 RuntimeShader 能正常画出来；光源和阴影参数按窗口渲染器的取法设置，阴影和窗口截图一致。
 */
internal object WindowScreenshot {

    fun capture(activity: Activity): Bitmap = capture(activity.window.decorView)

    /** 截任意一个窗口的根 View，比如弹窗自己的窗口。 */
    fun capture(decor: View): Bitmap {
        shadowOf(Looper.getMainLooper()).idle()
        val width = decor.width
        val height = decor.height
        check(width > 0 && height > 0) { "窗口还没有布局：${width}x$height" }

        // 标记之后直接录，中间不跑主线程消息，图层的新内容由这次截图的渲染器第一个同步、画进图层。
        invalidateAll(decor)
        val node = RenderNode("WindowScreenshot").apply { setPosition(0, 0, width, height) }
        val canvas = node.beginRecording(width, height)
        try {
            decor.draw(canvas)
        } finally {
            node.endRecording()
        }

        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 1)
        val renderer = HardwareRenderer()
        try {
            renderer.setSurface(reader.surface)
            renderer.setContentRoot(node)
            applyWindowLighting(renderer, decor)
            val sync = renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw()
            check(sync and HardwareRenderer.SYNC_FRAME_DROPPED == 0) { "截图这一帧没有画出来：sync=$sync" }
            val image = reader.acquireNextImage()
            try {
                val plane = image.planes[0]
                val rowPixels = plane.rowStride / plane.pixelStride
                val padded = Bitmap.createBitmap(rowPixels, height, Bitmap.Config.ARGB_8888)
                padded.copyPixelsFromBuffer(plane.buffer)
                return if (rowPixels == width) padded else Bitmap.createBitmap(padded, 0, 0, width, height)
            } finally {
                image.close()
            }
        } finally {
            renderer.destroy()
            reader.close()
            node.discardDisplayList()
        }
    }

    private fun invalidateAll(view: View) {
        view.invalidate()
        if (view is ViewRootForTest) view.invalidateDescendants()
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) invalidateAll(view.getChildAt(i))
        }
    }

    /** 光源位置、半径和阴影透明度：取主题里的 Lighting 属性，和窗口渲染器的设置一致。 */
    private fun applyWindowLighting(renderer: HardwareRenderer, view: View) {
        val context = view.context
        val metrics = context.resources.displayMetrics
        val lighting = Class.forName("com.android.internal.R\$styleable").getField("Lighting").get(null) as IntArray
        val a = context.obtainStyledAttributes(null, lighting, 0, 0)
        try {
            val lightY = a.getDimension(LIGHT_Y, 0f)
            val lightZ = a.getDimension(LIGHT_Z, 600f * metrics.density)
            val lightRadius = a.getDimension(LIGHT_RADIUS, 800f * metrics.density)
            val ambientAlpha = a.getFloat(AMBIENT_SHADOW_ALPHA, 0.039f)
            val spotAlpha = a.getFloat(SPOT_SHADOW_ALPHA, 0.19f)
            renderer.setLightSourceGeometry(metrics.widthPixels / 2f, lightY, lightZ, lightRadius)
            renderer.setLightSourceAlpha(ambientAlpha, spotAlpha)
        } finally {
            a.recycle()
        }
    }

    // com.android.internal.R.styleable.Lighting 里各属性的下标。
    private const val AMBIENT_SHADOW_ALPHA = 0
    private const val SPOT_SHADOW_ALPHA = 1
    private const val LIGHT_RADIUS = 2
    private const val LIGHT_Y = 3
    private const val LIGHT_Z = 4
}
