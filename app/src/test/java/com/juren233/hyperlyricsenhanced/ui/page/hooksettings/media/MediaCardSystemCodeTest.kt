package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.media

import android.app.WallpaperColors
import android.graphics.drawable.BitmapDrawable
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.background.NotificationMediaBackgroundRenderer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 预览在本 App 进程里借用系统界面的 ColorScheme 算配色。真机上 ColorScheme 取种子色时调用的
 * WallpaperColors.getAllColors() 是隐藏 API，App 进程里没有豁免就抛 NoSuchMethodError。
 * Robolectric 不拦隐藏 API，这里用一个按同样规则抛错的 ColorScheme 替身复现。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MediaCardSystemCodeTest {
    private class FakeSystemUiClassLoader : ClassLoader(MediaCardSystemCodeTest::class.java.classLoader) {
        override fun loadClass(name: String): Class<*> = when (name) {
            "com.android.systemui.monet.ColorScheme" -> FakeColorScheme::class.java
            "com.android.systemui.monet.TonalPalette" -> FakeTonalPalette::class.java
            else -> super.loadClass(name)
        }
    }

    private val context get() = RuntimeEnvironment.getApplication()
    private fun cover() = BitmapDrawable(context.resources, MediaCardPreviewArt.sampleCover())

    private fun NotificationMediaBackgroundRenderer.render(style: Int) = renderDrawable(
        context, cover(), context.packageName, style, 8, true, 0, 300, 150,
    )

    @Before fun resetHiddenApiPolicy() {
        FakeHiddenApiPolicy.exempted.clear()
    }

    @Test fun `without a WallpaperColors exemption all five custom styles come back empty`() {
        val failures = mutableListOf<Throwable>()
        val renderer = NotificationMediaBackgroundRenderer(FakeSystemUiClassLoader()) { failures += it }
        (1..5).forEach { style -> assertNull("style $style", renderer.render(style)) }
        assertTrue(failures.isNotEmpty())
        assertTrue(failures.all { it is NoSuchMethodError })
    }

    @Test fun `preview loader exempts WallpaperColors before rendering custom backgrounds`() {
        val code = MediaCardSystemCodeLoader.create(FakeSystemUiClassLoader(), FakeHiddenApiPolicy::exempt)
        assertEquals(setOf(WALLPAPER_COLORS_HIDDEN_API), FakeHiddenApiPolicy.exempted)
        val renderer = checkNotNull(code.renderer)
        // 拼贴封面和模糊封面要走硬件模糊，本机测试环境没有硬件缓冲，只验证不依赖它的三种。
        listOf(3, 4, 5).forEach { style ->
            val rendered = renderer.render(style)
            assertNotNull("style $style", rendered)
            assertEquals(300, rendered!!.bitmap.width)
            assertEquals(150, rendered.bitmap.height)
        }
    }

    @Test fun `exemption failure is not fatal`() {
        val code = MediaCardSystemCodeLoader.create(FakeSystemUiClassLoader()) { error("blocked") }
        assertNotNull(code.renderer)
        assertNull(code.renderer!!.render(5))
    }
}

/** 模拟 App 进程的隐藏 API 策略：只有加过豁免的签名前缀才能调用。 */
object FakeHiddenApiPolicy {
    val exempted = mutableSetOf<String>()

    fun exempt(signaturePrefix: String): Boolean = exempted.add(signaturePrefix) || true

    fun requireAccess(signature: String) {
        if (exempted.none { signature.startsWith(it) }) {
            throw NoSuchMethodError("No virtual method ${signature.substringAfter("->")} in class ${signature.substringBefore("->")}")
        }
    }
}

class FakeTonalPalette(@JvmField val allShades: List<Int>)

/** 和系统界面 ColorScheme(WallpaperColors, boolean, int) 同签名；取种子色前先过隐藏 API 检查。 */
class FakeColorScheme(colors: WallpaperColors, @Suppress("UNUSED_PARAMETER") dark: Boolean, @Suppress("UNUSED_PARAMETER") style: Int) {
    @JvmField val mNeutral1: FakeTonalPalette
    @JvmField val mNeutral2: FakeTonalPalette
    @JvmField val mAccent1: FakeTonalPalette
    @JvmField val mAccent2: FakeTonalPalette

    init {
        FakeHiddenApiPolicy.requireAccess("Landroid/app/WallpaperColors;->getAllColors()Ljava/util/Map;")
        val seed = colors.primaryColor.toArgb()
        fun shades(alpha: Int) = List(13) { index -> (alpha shl 24) or (seed and 0xffffff) xor (index * 0x101010) }
        mNeutral1 = FakeTonalPalette(shades(0xff))
        mNeutral2 = FakeTonalPalette(shades(0xff))
        mAccent1 = FakeTonalPalette(shades(0xff))
        mAccent2 = FakeTonalPalette(shades(0xff))
    }
}
