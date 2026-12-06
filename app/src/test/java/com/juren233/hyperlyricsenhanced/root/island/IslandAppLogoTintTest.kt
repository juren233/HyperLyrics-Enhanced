/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.island

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.BitmapDrawable
import android.os.Looper
import android.widget.ImageView
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.root.island.IslandCoverSourceLogo.Source
import com.juren233.hyperlyricsenhanced.root.utils.LyricStyleHelper
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 「应用 logo」的「logo 着色」七种方式：各自的取色、实时换色，以及彩色 logo 不染色。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IslandAppLogoTintTest {

    private val context = RuntimeEnvironment.getApplication()

    @After
    fun tearDown() = IslandCoverSourceLogo.cleanup()

    private fun showLogo(colorful: Boolean = false): ImageView {
        val bitmap = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val view = ImageView(context)
        IslandCoverSourceLogo.show(view, IslandCoverSourceLogo.Resolved(BitmapDrawable(context.resources, bitmap), colorful, Source.NOTIFICATION))
        return view
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun srcIn(color: Int) = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)

    private fun ownColors(mode: Int, bitmap: Bitmap? = null, custom: Int = Color.WHITE, songKey: String = "song|artist") =
        IslandCoverSourceLogo.ownColorsFor(mode, context.resources, bitmap, songKey, custom)

    /** 左红右蓝的封面，封面色与封面渐变色都取得到颜色。 */
    private fun twoToneCover(): Bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
        for (x in 0 until 64) for (y in 0 until 64) setPixel(x, y, if (x < 32) 0xFFE53935.toInt() else 0xFF1E88E5.toInt())
    }

    @Test
    fun followLyricIsTheDefaultAndTracksLyricColor() {
        assertEquals(RootConstants.ISLAND_APP_LOGO_TINT_FOLLOW_LYRIC, IslandCoverSourceLogo.tintMode)
        val view = showLogo()
        IslandCoverSourceLogo.onLyricPrimaryColors(intArrayOf(0xFFFF7043.toInt()))
        idle()
        assertEquals(srcIn(0xFFFF7043.toInt()), view.colorFilter)
    }

    @Test
    fun originalWhiteIgnoresLyricColor() {
        val view = showLogo()
        IslandCoverSourceLogo.onTintSettings(RootConstants.ISLAND_APP_LOGO_TINT_WHITE, ownColors(RootConstants.ISLAND_APP_LOGO_TINT_WHITE))
        IslandCoverSourceLogo.onLyricPrimaryColors(intArrayOf(0xFFFF7043.toInt()))
        idle()
        assertEquals(srcIn(Color.WHITE), view.colorFilter)
    }

    @Test
    fun customUsesTheChosenColor() {
        val view = showLogo()
        val colors = ownColors(RootConstants.ISLAND_APP_LOGO_TINT_CUSTOM, custom = 0xFF00C853.toInt())
        assertArrayEquals(intArrayOf(0xFF00C853.toInt()), colors)
        IslandCoverSourceLogo.onTintSettings(RootConstants.ISLAND_APP_LOGO_TINT_CUSTOM, colors)
        idle()
        assertEquals(srcIn(0xFF00C853.toInt()), view.colorFilter)
    }

    @Test
    fun monetAndCoverUseTheLyricFontColorAlgorithm() {
        val cover = twoToneCover()
        assertArrayEquals(
            LyricStyleHelper.resolveTextColors(LyricStyleHelper.TextColorSource.MONET, context.resources, null, null).primary,
            ownColors(RootConstants.ISLAND_APP_LOGO_TINT_MONET),
        )
        assertArrayEquals(
            LyricStyleHelper.resolveTextColors(LyricStyleHelper.TextColorSource.COVER, context.resources, cover, "song|artist").primary,
            ownColors(RootConstants.ISLAND_APP_LOGO_TINT_COVER, cover),
        )
        // 另一首歌没有封面、也没有取色缓存时，与歌词一样退回白色。
        assertArrayEquals(intArrayOf(Color.WHITE), ownColors(RootConstants.ISLAND_APP_LOGO_TINT_COVER, songKey = "other|song"))
        // 「跟随歌词」「跟随状态栏颜色」实时跟随，不在这里取色。
        assertNull(ownColors(RootConstants.ISLAND_APP_LOGO_TINT_FOLLOW_LYRIC))
        assertNull(ownColors(RootConstants.ISLAND_APP_LOGO_TINT_STATUS_BAR))
    }

    @Test
    fun coverGradientPaintsTheLogoLeftToRight() {
        val view = showLogo()
        IslandCoverSourceLogo.onTintSettings(
            RootConstants.ISLAND_APP_LOGO_TINT_COVER_GRADIENT,
            intArrayOf(0xFFFF0000.toInt(), 0xFF0000FF.toInt()),
        )
        idle()
        assertNull(view.colorFilter)
        val drawable = view.drawable as IslandCoverSourceLogo.AppLogoDrawable
        assertNotNull(drawable.gradientColors)
        val out = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, 100, 100)
        drawable.draw(Canvas(out))
        val left = out.getPixel(30, 50)
        val right = out.getPixel(70, 50)
        assertTrue("左侧偏红 ${Integer.toHexString(left)}", Color.red(left) > Color.blue(left))
        assertTrue("右侧偏蓝 ${Integer.toHexString(right)}", Color.blue(right) > Color.red(right))
        // 留白处保持透明，渐变只画在 logo 图形上。
        assertEquals(0, Color.alpha(out.getPixel(2, 2)))
    }

    @Test
    fun statusBarModeFollowsStatusBarRecolor() {
        var statusBar = Color.BLACK
        IslandCoverSourceLogo.statusBarColorOf = { statusBar }
        val view = showLogo()
        IslandCoverSourceLogo.onTintSettings(RootConstants.ISLAND_APP_LOGO_TINT_STATUS_BAR, null)
        idle()
        assertEquals(srcIn(Color.BLACK), view.colorFilter)

        statusBar = Color.WHITE
        IslandCoverSourceLogo.onStatusBarTintChanged()
        idle()
        assertEquals(srcIn(Color.WHITE), view.colorFilter)

        // 歌词换色不影响这一模式。
        IslandCoverSourceLogo.onLyricPrimaryColors(intArrayOf(0xFFFF7043.toInt()))
        idle()
        assertEquals(srcIn(Color.WHITE), view.colorFilter)
    }

    @Test
    fun statusBarRecolorDoesNotTouchOtherModes() {
        IslandCoverSourceLogo.statusBarColorOf = { Color.BLACK }
        val view = showLogo()
        IslandCoverSourceLogo.onTintSettings(RootConstants.ISLAND_APP_LOGO_TINT_CUSTOM, intArrayOf(0xFF00C853.toInt()))
        IslandCoverSourceLogo.onStatusBarTintChanged()
        idle()
        assertEquals(srcIn(0xFF00C853.toInt()), view.colorFilter)
    }

    @Test
    fun colorfulLogoStaysUntintedInEveryMode() {
        IslandCoverSourceLogo.statusBarColorOf = { Color.BLACK }
        val view = showLogo(colorful = true)
        for (mode in RootConstants.ISLAND_APP_LOGO_TINT_FOLLOW_LYRIC..RootConstants.ISLAND_APP_LOGO_TINT_MAX) {
            IslandCoverSourceLogo.onTintSettings(mode, intArrayOf(0xFF00C853.toInt(), 0xFF2962FF.toInt()))
            IslandCoverSourceLogo.onStatusBarTintChanged()
            IslandCoverSourceLogo.onLyricPrimaryColors(intArrayOf(Color.GREEN, Color.RED))
            idle()
            assertNull("模式 $mode", view.colorFilter)
            assertNull("模式 $mode", (view.drawable as IslandCoverSourceLogo.AppLogoDrawable).gradientColors)
        }
    }

    @Test
    fun switchingBackFromGradientToSingleColorClearsTheGradient() {
        val view = showLogo()
        IslandCoverSourceLogo.onLyricPrimaryColors(intArrayOf(Color.RED, Color.BLUE))
        idle()
        assertNotNull((view.drawable as IslandCoverSourceLogo.AppLogoDrawable).gradientColors)
        IslandCoverSourceLogo.onTintSettings(RootConstants.ISLAND_APP_LOGO_TINT_WHITE, intArrayOf(Color.WHITE))
        idle()
        assertNull((view.drawable as IslandCoverSourceLogo.AppLogoDrawable).gradientColors)
        assertEquals(srcIn(Color.WHITE), view.colorFilter)
    }
}
