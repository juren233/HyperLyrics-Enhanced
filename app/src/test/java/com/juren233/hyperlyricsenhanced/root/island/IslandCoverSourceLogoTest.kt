/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.island

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.InsetDrawable
import android.os.Looper
import android.view.View
import android.widget.ImageView
import com.juren233.hyperlyricsenhanced.lyric.view.LyricViewStyle
import com.juren233.hyperlyricsenhanced.root.island.IslandCoverSourceLogo.Source
import com.juren233.hyperlyricsenhanced.root.utils.LyricStyleHelper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** 超级岛封面「应用 logo」的取图顺序、染色规则，以及歌词换色后已显示的 logo 跟着换色。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class IslandCoverSourceLogoTest {

    @After
    fun tearDown() = IslandCoverSourceLogo.cleanup()

    @Test
    fun providerLogoWinsOnlyForItsOwnPlayer() {
        assertEquals(Source.PROVIDER, IslandCoverSourceLogo.pickSource("com.apple.android.music", "com.apple.android.music", true, true))
        // 活动提供方是别的播放器时，不能把它的 logo 挂到当前岛上。
        assertEquals(Source.NOTIFICATION, IslandCoverSourceLogo.pickSource("com.netease.cloudmusic", "com.apple.android.music", true, true))
        assertEquals(Source.NOTIFICATION, IslandCoverSourceLogo.pickSource("com.netease.cloudmusic", "com.netease.cloudmusic", false, true))
        assertEquals(Source.NONE, IslandCoverSourceLogo.pickSource("com.netease.cloudmusic", null, false, false))
        assertEquals(Source.NONE, IslandCoverSourceLogo.pickSource(null, null, true, true))
    }

    @Test
    fun colorfulLogoKeepsItsOwnColors() {
        assertNull(IslandCoverSourceLogo.tintFor(colorful = true, primaryColors = intArrayOf(Color.RED)))
        assertEquals(Color.RED, IslandCoverSourceLogo.tintFor(colorful = false, primaryColors = intArrayOf(Color.RED, Color.BLUE)))
        assertEquals(Color.WHITE, IslandCoverSourceLogo.tintFor(colorful = false, primaryColors = null))
        assertEquals(Color.WHITE, IslandCoverSourceLogo.tintFor(colorful = false, primaryColors = intArrayOf()))
    }

    @Test
    fun shownLogoFollowsLyricColorAndReleaseClearsTint() {
        val context = RuntimeEnvironment.getApplication()
        val view = ImageView(context)
        val logo = BitmapDrawable(context.resources, Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888))
        IslandCoverSourceLogo.show(view, IslandCoverSourceLogo.Resolved(logo, colorful = false, source = Source.PROVIDER))
        assertTrue(view.drawable is InsetDrawable)
        assertEquals(PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN), view.colorFilter)

        IslandCoverSourceLogo.onLyricPrimaryColors(intArrayOf(0xFFFFC107.toInt()))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(PorterDuffColorFilter(0xFFFFC107.toInt(), PorterDuff.Mode.SRC_IN), view.colorFilter)

        IslandCoverSourceLogo.release(view)
        assertNull(view.colorFilter)
        assertFalse(IslandCoverSourceLogo.isShowing(view))
    }

    @Test
    fun colorfulLogoIsNotRetinted() {
        val context = RuntimeEnvironment.getApplication()
        val view = ImageView(context)
        val logo = BitmapDrawable(context.resources, Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888))
        IslandCoverSourceLogo.show(view, IslandCoverSourceLogo.Resolved(logo, colorful = true, source = Source.PROVIDER))
        IslandCoverSourceLogo.onLyricPrimaryColors(intArrayOf(Color.GREEN))
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(view.colorFilter)
    }

    /**
     * 字体颜色选「跟随状态栏颜色」时，状态栏反色只走换色路径（不整套重建歌词样式）；
     * 封面位的应用 logo 必须在同一时机跟着换成新颜色。
     */
    @Test
    fun statusBarRecolorRetintsShownLogoAtTheSameTime() {
        val context = RuntimeEnvironment.getApplication()
        val lyricSlot = View(context)
        val logoView = ImageView(context)
        val logo = BitmapDrawable(context.resources, Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888))
        try {
            IslandCoverSourceLogo.show(logoView, IslandCoverSourceLogo.Resolved(logo, colorful = false, source = Source.NOTIFICATION))
            IslandSlotContentAssembler.recordAppliedStyle(
                lyricSlot,
                LyricStyleHelper.withStatusBarTextColor(LyricViewStyle(), Color.WHITE),
            )
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN), logoView.colorFilter)

            IslandSlotContentAssembler.applyStatusBarColor(lyricSlot, Color.BLACK)
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(PorterDuffColorFilter(Color.BLACK, PorterDuff.Mode.SRC_IN), logoView.colorFilter)
        } finally {
            IslandSlotContentAssembler.invalidate(lyricSlot)
        }
    }
}
