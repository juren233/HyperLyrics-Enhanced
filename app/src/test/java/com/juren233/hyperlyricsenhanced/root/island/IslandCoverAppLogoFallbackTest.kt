/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.island

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.content.Context
import android.graphics.Paint
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import com.juren233.hyperlyricsenhanced.root.island.IslandCoverSourceLogo.Source
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 超级岛封面「应用 logo」遇到通知小图标就是彩色应用图标的 App（波点音乐、QQ 音乐简洁版、椒盐音乐）：
 * 不能把彩色图标按歌词颜色整块染成色块。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IslandCoverAppLogoFallbackTest {

    private val context = RuntimeEnvironment.getApplication()

    @Suppress("unused")
    private class FakeMediaData(val packageName: String, val appIcon: Icon)

    /** 假的应用资源：按包名给白色 logo 和桌面图标单色层，并记下被查了几次。 */
    private class FakeDrawables(
        val whiteLogos: Map<String, Drawable> = emptyMap(),
        val monochromes: Map<String, Drawable> = emptyMap(),
    ) : IslandCoverSourceLogo.AppDrawables {
        val namedLookups = mutableListOf<Pair<String, String>>()
        var monochromeLookups = 0

        override fun named(context: Context, packageName: String, name: String): Drawable? {
            namedLookups += packageName to name
            return if (name == "notification_white_logo") whiteLogos[packageName] else null
        }

        override fun launcherMonochrome(context: Context, packageName: String): Drawable? {
            monochromeLookups++
            return monochromes[packageName]
        }
    }

    private val originalDrawables = IslandCoverSourceLogo.appDrawables

    @After
    fun tearDown() {
        IslandCoverSourceLogo.cleanup()
        IslandCoverSourceLogo.appDrawables = originalDrawables
    }

    @Test
    fun silhouetteNeedsOneDominantColor() {
        val white = Color.WHITE
        val clear = Color.TRANSPARENT
        // 白色图形，带一圈抗锯齿淡边和极少的杂色：算剪影
        val mono = IntArray(100) { if (it < 60) white else clear }.also {
            it[60] = 0x40FFFFFF
            it[61] = 0xFFFEFEFE.toInt()
        }
        assertTrue(IslandCoverSourceLogo.isSilhouette(mono))
        // 整块不透明、多种颜色：不算
        val colorful = IntArray(100) { if (it < 50) 0xFF1E6FFF.toInt() else 0xFFFF8A00.toInt() }
        assertFalse(IslandCoverSourceLogo.isSilhouette(colorful))
        // 白底蓝字（椒盐音乐在澎湃 OS 上的通知小图标那样，白色约占 86%）：不算
        val mostlyWhite = IntArray(100) { if (it < 86) white else 0xFF2D6BFF.toInt() }
        assertFalse(IslandCoverSourceLogo.isSilhouette(mostlyWhite))
        assertFalse(IslandCoverSourceLogo.isSilhouette(IntArray(100)))
    }

    @Test
    fun silhouetteNotificationIconIsStillUsedFirst() {
        val fake = FakeDrawables(monochromes = mapOf("com.example.mono" to BitmapDrawable(context.resources, whiteShape())))
        IslandCoverSourceLogo.appDrawables = fake
        IslandCoverSourceLogo.record(FakeMediaData("com.example.mono", Icon.createWithBitmap(whiteShape())))
        assertEquals(Source.NOTIFICATION, IslandCoverSourceLogo.resolve(context, "com.example.mono")?.source)
        assertEquals(0, fake.monochromeLookups)
    }

    @Test
    fun bodianAndQqMusicLiteUseTheirOwnWhiteLogo() {
        for (pkg in listOf("cn.wenyu.bodian", "com.tencent.freemusic")) {
            val fake = FakeDrawables(whiteLogos = mapOf(pkg to BitmapDrawable(context.resources, whiteShape())))
            IslandCoverSourceLogo.appDrawables = fake
            IslandCoverSourceLogo.record(FakeMediaData(pkg, Icon.createWithBitmap(colorfulIcon())))
            val resolved = IslandCoverSourceLogo.resolve(context, pkg)
            assertEquals(pkg, Source.WHITE_LOGO, resolved?.source)
            assertFalse(resolved!!.colorful)
            assertEquals(listOf(pkg to "notification_white_logo"), fake.namedLookups)
        }
    }

    @Test
    fun otherAppsFallBackToLauncherMonochrome() {
        // 椒盐音乐：通知小图标是彩色的，桌面图标带单色层
        val fake = FakeDrawables(
            whiteLogos = mapOf("com.salt.music" to BitmapDrawable(context.resources, whiteShape())),
            monochromes = mapOf("com.salt.music" to BitmapDrawable(context.resources, whiteShape())),
        )
        IslandCoverSourceLogo.appDrawables = fake
        IslandCoverSourceLogo.record(FakeMediaData("com.salt.music", Icon.createWithBitmap(colorfulIcon())))
        assertEquals(Source.LAUNCHER_MONOCHROME, IslandCoverSourceLogo.resolve(context, "com.salt.music")?.source)
        // 不在名单里的应用不按名字找白色 logo
        assertTrue(fake.namedLookups.isEmpty())
    }

    @Test
    fun appWithoutNotificationIconStillGetsLauncherMonochrome() {
        IslandCoverSourceLogo.appDrawables =
            FakeDrawables(monochromes = mapOf("com.example.none" to BitmapDrawable(context.resources, whiteShape())))
        assertEquals(Source.LAUNCHER_MONOCHROME, IslandCoverSourceLogo.resolve(context, "com.example.none")?.source)
    }

    @Test
    fun colorfulMonochromeLayerIsRejectedToo() {
        IslandCoverSourceLogo.appDrawables =
            FakeDrawables(monochromes = mapOf("com.example.colorful" to BitmapDrawable(context.resources, colorfulIcon())))
        IslandCoverSourceLogo.record(FakeMediaData("com.example.colorful", Icon.createWithBitmap(colorfulIcon())))
        assertNull(IslandCoverSourceLogo.resolve(context, "com.example.colorful"))
    }

    @Test
    fun lookupResultIsCachedUntilTheNotificationIconChanges() {
        val fake = FakeDrawables(monochromes = mapOf("com.salt.music" to BitmapDrawable(context.resources, whiteShape())))
        IslandCoverSourceLogo.appDrawables = fake
        IslandCoverSourceLogo.record(FakeMediaData("com.salt.music", Icon.createWithBitmap(colorfulIcon())))
        repeat(3) { IslandCoverSourceLogo.resolve(context, "com.salt.music") }
        assertEquals(1, fake.monochromeLookups)
        IslandCoverSourceLogo.record(FakeMediaData("com.salt.music", Icon.createWithBitmap(colorfulIcon())))
        IslandCoverSourceLogo.resolve(context, "com.salt.music")
        assertEquals(2, fake.monochromeLookups)
    }

    @Test
    fun lookupFailureFallsThrough() {
        IslandCoverSourceLogo.appDrawables = object : IslandCoverSourceLogo.AppDrawables {
            override fun named(context: Context, packageName: String, name: String): Drawable? =
                throw SecurityException("no access")

            override fun launcherMonochrome(context: Context, packageName: String): Drawable? =
                BitmapDrawable(context.resources, whiteShape())
        }
        IslandCoverSourceLogo.record(FakeMediaData("cn.wenyu.bodian", Icon.createWithBitmap(colorfulIcon())))
        assertEquals(Source.LAUNCHER_MONOCHROME, IslandCoverSourceLogo.resolve(context, "cn.wenyu.bodian")?.source)
    }

    /** 回归：彩色不透明的通知小图标（像波点音乐那样）被当成单色 logo 染色，岛上成了一块方色块。 */
    @Test
    fun colorfulNotificationIconIsNotTintedIntoABlock() {
        IslandCoverSourceLogo.record(FakeMediaData("com.example.colorful", Icon.createWithBitmap(colorfulIcon())))
        // 这个包没有已知白色 logo，也没有桌面图标单色层：交给调用方显示彩色应用图标，不染色
        assertNull(IslandCoverSourceLogo.resolve(context, "com.example.colorful"))
    }

    /** 48×48 透明画布上的白色圆角图形，带抗锯齿边：通知小图标该有的样子。 */
    private fun whiteShape(): Bitmap {
        val bmp = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawRoundRect(8f, 6f, 40f, 42f, 6f, 6f, Paint().apply { color = Color.WHITE; isAntiAlias = true })
        return bmp
    }

    /** 48×48 不透明彩色方块：上半蓝、下半橙，中间一个白色标志，和波点音乐的通知小图标一样整块不透明。 */
    private fun colorfulIcon(): Bitmap {
        val bmp = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawRect(0f, 0f, 48f, 24f, Paint().apply { color = 0xFF1E6FFF.toInt() })
        canvas.drawRect(0f, 24f, 48f, 48f, Paint().apply { color = 0xFFFF8A00.toInt() })
        canvas.drawCircle(24f, 24f, 10f, Paint().apply { color = Color.WHITE })
        return bmp
    }
}
