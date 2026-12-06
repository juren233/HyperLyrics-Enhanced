package com.juren233.hyperlyricsenhanced.root.mediacard

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.media.MediaCardSystemCodeLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class SystemMainColorApiTest {
    /** 只认系统界面那两个类名，其余照常委托；用来模拟手机上的系统界面类加载器。 */
    private class FakeSystemUiClassLoader(private val classes: Map<String, Class<*>>) :
        ClassLoader(SystemMainColorApiTest::class.java.classLoader) {
        override fun loadClass(name: String): Class<*> = classes[name] ?: super.loadClass(name)
    }

    @Test fun `create fails when the system classes are missing`() {
        val result = runCatching { SystemMainColorApi.create(FakeSystemUiClassLoader(emptyMap())) }
        assertTrue(result.exceptionOrNull() is ClassNotFoundException)
    }

    @Test fun `create fails when MiPalette has no getMainColorHCT`() {
        val loader = FakeSystemUiClassLoader(
            mapOf(
                "com.miui.utils.DrawableUtils" to FakeDrawableUtilsSized::class.java,
                "miuix.mipalette.MiPalette" to EmptyMiPalette::class.java,
            )
        )
        assertTrue(runCatching { SystemMainColorApi.create(loader) }.exceptionOrNull() is NoSuchMethodException)
    }

    @Test fun `main colour goes through drawable2Bitmap with size then getMainColorHCT after init`() {
        FakeMiPalette.initCalls = 0
        FakeDrawableUtilsSized.lastSize = null
        val loader = FakeSystemUiClassLoader(
            mapOf(
                "com.miui.utils.DrawableUtils" to FakeDrawableUtilsSized::class.java,
                "miuix.mipalette.MiPalette" to FakeMiPalette::class.java,
            )
        )
        val api = SystemMainColorApi.create(loader)
        assertEquals(1, FakeMiPalette.initCalls)
        val drawable = object : ColorDrawable(Color.RED) {
            override fun getIntrinsicWidth() = 12
            override fun getIntrinsicHeight() = 8
        }
        assertEquals(Color.RED, api.mainColor(drawable))
        assertEquals(12 to 8, FakeDrawableUtilsSized.lastSize)
    }

    @Test fun `single argument drawable2Bitmap is used when the sized one is absent`() {
        val loader = FakeSystemUiClassLoader(
            mapOf(
                "com.miui.utils.DrawableUtils" to FakeDrawableUtilsSingle::class.java,
                "miuix.mipalette.MiPalette" to FakeMiPalette::class.java,
            )
        )
        assertEquals(Color.BLUE, SystemMainColorApi.create(loader).mainColor(ColorDrawable(Color.BLUE)))
    }

    @Test fun `preview loader falls back to no system code when SystemUI is not installed`() {
        val code = MediaCardSystemCodeLoader.get(RuntimeEnvironment.getApplication())
        assertNull(code.renderer)
        assertNull(code.mainColor)
    }
}

private fun solid(drawable: Drawable, width: Int, height: Int): Bitmap =
    Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
        eraseColor((drawable as ColorDrawable).color)
    }

object FakeDrawableUtilsSized {
    var lastSize: Pair<Int, Int>? = null

    @JvmStatic fun drawable2Bitmap(drawable: Drawable, width: Int, height: Int): Bitmap {
        lastSize = width to height
        return solid(drawable, width, height)
    }
}

object FakeDrawableUtilsSingle {
    @JvmStatic fun drawable2Bitmap(drawable: Drawable): Bitmap = solid(drawable, 4, 4)
}

object FakeMiPalette {
    var initCalls = 0

    @JvmStatic fun init() {
        initCalls++
    }

    @JvmStatic fun getMainColorHCT(bitmap: Bitmap): Int = bitmap.getPixel(0, 0)
}

object EmptyMiPalette
