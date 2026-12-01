package com.juren233.hyperlyricsenhanced.ui

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.HardwareRenderer
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.media.ImageReader
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.PixelCopy
import android.view.View
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import androidx.compose.ui.graphics.Color as ComposeColor

/**
 * [WindowScreenshot]：截到的必须是调用这一刻的界面，不能是窗口最后一次画出来的旧帧。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w393dp-h851dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WindowScreenshotTest {

    private val looper get() = shadowOf(Looper.getMainLooper())

    private fun center(bitmap: Bitmap): Int = bitmap.getPixel(bitmap.width / 2, bitmap.height / 2)

    /** 窗口自己的渲染器（ViewRootImpl 用来出帧的那个）。 */
    private fun windowRenderer(view: View): HardwareRenderer {
        val attachInfo = View::class.java.getDeclaredField("mAttachInfo").apply { isAccessible = true }.get(view)
        return attachInfo.javaClass.getDeclaredField("mThreadedRenderer").apply { isAccessible = true }.get(attachInfo) as HardwareRenderer
    }

    /** 读窗口最后画出来的那一帧（PixelCopy 读窗口画面）。 */
    private fun lastWindowFrame(activity: ComponentActivity): Bitmap {
        val decor = activity.window.decorView
        val bitmap = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
        var result = -1
        PixelCopy.request(activity.window, bitmap, { result = it }, Handler(Looper.getMainLooper()))
        looper.idle()
        assertEquals(PixelCopy.SUCCESS, result)
        return bitmap
    }

    @Test
    fun `同一刷新周期的第二帧会被丢掉_画面停在上一帧`() {
        val reader = ImageReader.newInstance(100, 100, PixelFormat.RGBA_8888, 1)
        val node = RenderNode("frames").apply { setPosition(0, 0, 100, 100) }
        val renderer = HardwareRenderer().apply {
            setSurface(reader.surface)
            setContentRoot(node)
        }
        fun paint(color: Int) {
            val canvas = node.beginRecording()
            canvas.drawColor(color)
            node.endRecording()
        }
        fun read(): Int {
            val image = reader.acquireNextImage()
            try {
                val bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
                bitmap.copyPixelsFromBuffer(image.planes[0].buffer)
                return center(bitmap)
            } finally {
                image.close()
            }
        }
        fun draw(vsync: Long): Int =
            renderer.createRenderRequest().setVsyncTime(vsync).setWaitForPresent(true).syncAndDraw()
        try {
            // 帧时间用（暂停的）系统时钟，和窗口出帧一致；Robolectric 出帧前会再加上真实经过的时间，
            // 所以两帧实际相隔多少取决于真实时间。第二帧扣掉两次调用之间的真实间隔，两帧落在同一个刷新周期里。
            // 两次调用之间如果正好被打断超过 2 毫秒（比如 GC），这一轮不算，隔一会儿再试，最多 5 轮。
            val vsync = SystemClock.uptimeNanos()
            var dropped = false
            for (attempt in 1..5) {
                Thread.sleep(20)
                paint(Color.BLUE)
                val t1 = System.nanoTime()
                assertEquals("第 $attempt 轮第一帧应正常画出", 0, draw(vsync))
                assertEquals(Color.BLUE, read())

                paint(Color.RED)
                val t2 = System.nanoTime()
                val sync = draw(vsync - (t2 - t1))
                if (sync and HardwareRenderer.SYNC_FRAME_DROPPED != 0) {
                    assertEquals("被丢掉后画面应停在上一帧", Color.BLUE, read())
                    dropped = true
                    break
                }
                read()
            }
            assertTrue("同一刷新周期的第二帧应被当作重复帧丢掉", dropped)

            // 对照：同样的画法，隔过一个刷新周期再画就正常画出来。
            Thread.sleep(20)
            paint(Color.GREEN)
            assertEquals(0, draw(vsync))
            assertEquals(Color.GREEN, read())
        } finally {
            renderer.destroy()
            reader.close()
        }
    }

    @Test
    fun `窗口最后一帧落后于当前界面时_截到的是当前界面`() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val decor = activity.window.decorView
        // 窗口画面停在 setup 画出的那一帧（窗口的第一帧，不会被当作重复帧丢掉）。
        val oldFrame = center(lastWindowFrame(activity))

        // 让窗口的下一帧画不出来，界面已经变了，窗口画面还停在旧帧（CI 上丢帧时就是这个状态）。
        val renderer = windowRenderer(decor)
        renderer.stop()
        try {
            decor.setBackgroundColor(Color.BLUE)
            looper.idle()
            assertNotEquals("旧帧不应已经是新界面的颜色", Color.BLUE, oldFrame)
            assertEquals("窗口画面应还是旧帧", oldFrame, center(lastWindowFrame(activity)))
            assertEquals("截图应是当前界面", Color.BLUE, center(WindowScreenshot.capture(activity)))
        } finally {
            renderer.start()
        }
    }

    @Test
    fun `窗口那一帧没画出来时新出现的 Compose 图层_截图里也画出来`() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        var show by mutableStateOf(false)
        var bounds = Rect.Zero
        activity.setContent {
            Box(Modifier.fillMaxSize().background(ComposeColor.Blue)) {
                if (show) {
                    // 离屏合成的图层：硬件渲染时这个节点画到单独的图层里。
                    Box(
                        Modifier.size(100.dp)
                            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                            .background(ComposeColor.Red)
                            .onGloballyPositioned { bounds = it.boundsInWindow() },
                    )
                }
            }
        }
        looper.idleFor(Duration.ofSeconds(1))

        // 图层出现的那一帧窗口没画出来（CI 上两帧挨得太近被丢弃时就是这样）：图层建好了，内容没画进去。
        val renderer = windowRenderer(activity.window.decorView)
        renderer.stop()
        try {
            show = true
            looper.idleFor(Duration.ofSeconds(1))
        } finally {
            renderer.start()
        }
        val shot = WindowScreenshot.capture(activity)
        assertEquals("截图里应画出图层内容", Color.RED, shot.getPixel(bounds.center.x.toInt(), bounds.center.y.toInt()))
    }

    @Test
    fun `窗口那一帧没画出来时新出现的硬件图层 View_截图里也画出来`() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val container = FrameLayout(activity).apply { setBackgroundColor(Color.BLUE) }
        activity.setContentView(container)
        looper.idle()

        val renderer = windowRenderer(activity.window.decorView)
        renderer.stop()
        val layered = View(activity).apply {
            setBackgroundColor(Color.RED)
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
        }
        try {
            container.addView(layered, FrameLayout.LayoutParams(300, 300))
            looper.idle()
        } finally {
            renderer.start()
        }
        val location = IntArray(2).also { layered.getLocationInWindow(it) }
        val shot = WindowScreenshot.capture(activity)
        assertEquals("截图里应画出图层内容", Color.RED, shot.getPixel(location[0] + 150, location[1] + 150))
    }

    @Test
    fun `连续截图_每次都是当时的界面`() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val decor = activity.window.decorView
        var previous = 0
        for (i in 1..20) {
            val color = Color.rgb(i * 10, 255 - i * 10, 128)
            decor.setBackgroundColor(color)
            val shot = center(WindowScreenshot.capture(activity))
            assertEquals("第 $i 次截图", color, shot)
            assertNotEquals(previous, shot)
            previous = shot
        }
    }

    @Test
    fun `截图尺寸和窗口一致`() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val decor = activity.window.decorView
        val shot = WindowScreenshot.capture(activity)
        assertEquals(decor.width, shot.width)
        assertEquals(decor.height, shot.height)
    }
}
