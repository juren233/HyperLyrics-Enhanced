/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.root.LyriconDataBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

/** 竖屏无词 Standby 方案 A（左对齐极简）布局几何验证。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
class StandbyPortraitNoLyricPlanATest {

    private val w = 1179
    private val h = 2556

    private class Harness(val host: FrameLayout, val overlay: StandbyOverlay, val style: AodTextStyleConfig, val cover: Bitmap)

    private fun prefs(name: String) =
        RuntimeEnvironment.getApplication().getSharedPreferences(name, Context.MODE_PRIVATE).also { p ->
            p.edit(commit = true) {
                clear()
                putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STYLE, RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY)
                putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_MODE, RootConstants.STANDBY_CLOCK_MODE_24H)
                putInt(
                    RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_EXTRA_FLAGS,
                    RootConstants.STANDBY_CLOCK_EXTRA_MONTH_DAY or RootConstants.STANDBY_CLOCK_EXTRA_WEEKDAY,
                )
                putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_STYLE, RootConstants.STANDBY_NO_LYRIC_STYLE_MINIMAL)
                putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_WIDGETS, StandbyNoLyricPolicy.ALL_WIDGET_FLAGS)
            }
        }

    private fun create(name: String): Harness {
        val p = prefs(name)
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val host = FrameLayout(activity)
        activity.setContentView(host, FrameLayout.LayoutParams(w, h))
        val overlay = NotificationMediaAodLyricHooker.createStandbyOverlay(host, activity)
        overlay.root.updateOrientationMode(RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT)
        overlay.clockMillisProviderForTest = { 1_766_365_200_000L }
        overlay.localeOverrideForTest = Locale.SIMPLIFIED_CHINESE
        overlay.timeZoneOverrideForTest = TimeZone.getTimeZone("Asia/Singapore")
        val cover = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF7FA99D.toInt()) }
        overlay.commitArtworkForTest(cover, null)
        overlay.minimalNotificationIconsView?.snapshotProviderForTest = {
            StandbyNotificationHooker.LiveNotificationIconsSnapshot(
                icons = listOf(
                    StandbyNotificationHooker.LiveNotificationIcon("k1", "pkg.a", 100L, ColorDrawable(Color.WHITE)),
                    StandbyNotificationHooker.LiveNotificationIcon("k2", "pkg.b", 90L, ColorDrawable(Color.WHITE)),
                ),
                overflowCount = 0,
                sourceAvailable = true,
            )
        }
        overlay.minimalRhythmView?.externalRhythmOverrideForTest = {}
        return Harness(host, overlay, lockScreenAodTextStyle(p), cover)
    }

    private fun Harness.bind(minimal: Boolean, styleOverride: AodTextStyleConfig = style, withLyrics: Boolean = !minimal) {
        overlay.bind(
            title = "Floating Flowers",
            artist = "RUMTUM",
            packageName = "com.example.music",
            artworkIcon = null,
            fallbackAlbumDrawable = null,
            timeline = LyriconDataBridge.LyricTimelineSnapshot(
                version = 1, songVersion = 1, isTextMode = false, lines = emptyList(), currentIndex = if (withLyrics) 0 else -1,
            ),
            preparedLines = if (withLyrics) {
                listOf(
                    StandbyPreparedLine(
                        sourceLine = null,
                        content = AodLyricContent(
                            main = "Hello world", translation = "", backing = "", backingTranslation = "",
                            overlappingMain = "", overlappingTranslation = "", overlappingBacking = "",
                            overlappingBackingTranslation = "", next = "",
                            mainAlignment = AodLyricAlignment.LEFT, backingAlignment = AodLyricAlignment.LEFT,
                            overlappingAlignment = AodLyricAlignment.LEFT, overlappingBackingAlignment = AodLyricAlignment.LEFT,
                            nextAlignment = AodLyricAlignment.CENTER,
                        ),
                        isInterlude = false,
                        isNextSongPreview = false,
                    ),
                )
            } else {
                emptyList()
            },
            activeIndex = if (withLyrics) 0 else -1,
            style = styleOverride,
            simplifyTraditional = false,
            removeCjkSpaces = false,
            playing = false,
            aodActive = true,
            mainTypeface = null,
            secondaryTypeface = null,
            minimalMode = minimal,
            playbackSnapshot = StandbyPlaybackSnapshot(positionMs = 92_000L, durationMs = 174_000L, playing = false),
            prefsOverride = prefs("unused_" + hashCode()),
        )
    }

    private fun Harness.layout(times: Int = 4) {
        repeat(times) {
            host.layoutParams = FrameLayout.LayoutParams(w, h)
            host.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
            )
            host.layout(0, 0, w, h)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun Harness.bounds(v: View?): Rect {
        val view = requireNotNull(v)
        val loc = IntArray(2)
        view.getLocationOnScreen(loc)
        val rootLoc = IntArray(2)
        overlay.root.getLocationOnScreen(rootLoc)
        val l = loc[0] - rootLoc[0]
        val t = loc[1] - rootLoc[1]
        return Rect(l, t, l + view.width, t + view.height)
    }

    private fun basePortraitMetrics(overlay: StandbyOverlay): StandbyLayoutMetrics {
        val insets = overlay.root.landscapeCutoutInsets
        val d = overlay.root.resources.displayMetrics.density
        return StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = w.toFloat(),
            canvasHeight = h.toFloat(),
            cutoutLeft = insets.left.toFloat(),
            cutoutRight = insets.right.toFloat(),
            density = d,
            fullHeightFraction = 0f,
            cutoutTop = insets.top.toFloat(),
            cutoutBottom = insets.bottom.toFloat(),
        )
    }

    @Test
    fun `portrait no lyric plan A aligns cover with bottom content and stacks date above clock`() {
        val hs = create("plan_a_static")
        hs.bind(minimal = true)
        hs.layout()
        val o = hs.overlay
        val base = basePortraitMetrics(o)
        assertTrue(base.isPortraitLayout)
        val cover = hs.bounds(o.coverCard)
        val progress = hs.bounds(o.minimalProgressView)
        val date = hs.bounds(o.minimalDateView)
        val icons = hs.bounds(o.minimalNotificationIconsView)
        val clock = hs.bounds(o.minimalClockTimeView)
        val track = hs.bounds(o.minimalTrackRow)

        // 1. 封面与进度条 / 信息块左右边完全对齐，且等于 rightPanel 左右边
        assertEquals(base.rightPanelLeft.toInt().toFloat(), cover.left.toFloat(), 1.5f)
        assertEquals(base.rightPanelRight, cover.right.toFloat(), 1.5f)
        assertEquals(cover.left, progress.left)
        assertEquals(cover.right, progress.right)
        assertEquals(cover.width(), cover.height())

        // 2. 日期在大时钟上方，左对齐
        assertEquals(View.VISIBLE, o.minimalDateView!!.visibility)
        assertTrue("date bottom ${date.bottom} <= clock top ${clock.top}", date.bottom <= clock.top)
        assertEquals(cover.left, date.left)
        assertEquals(cover.left, clock.left)
        assertEquals(LinearLayout.HORIZONTAL, o.minimalClockMetaColumn!!.orientation)

        // 3. 通知图标位于日期右侧同一行，且不超出内容右边界
        assertTrue(o.minimalNotificationIconsView!!.hasAnyIcons)
        assertTrue(icons.left >= date.right)
        assertTrue(icons.top < date.bottom && date.top < icons.bottom)
        assertTrue(icons.right <= cover.right)

        // 4. 封面与信息块间距收紧，整组垂直居中
        val density = o.root.resources.displayMetrics.density
        val gap = date.top - cover.bottom
        assertEquals(StandbyNoLyricPolicy.PORTRAIT_NO_LYRIC_COVER_TO_INFO_GAP_DP * density, gap.toFloat(), 2f)
        val stackBottom = progress.bottom
        val topSpace = cover.top
        val bottomSpace = h - stackBottom
        assertTrue("top=$topSpace bottom=$bottomSpace", abs(topSpace - bottomSpace) <= 3)
        assertTrue(track.top >= clock.bottom)
        o.release()
    }


    @Test
    fun `portrait dynamic full bleed cover keeps top edge to edge layout while using plan A text stack`() {
        val hs = create("plan_a_dynamic")
        hs.bind(minimal = true, styleOverride = hs.style.copy(standbyAnimatedCoverMode = RootConstants.AOD_STANDBY_ANIMATED_COVER_ALWAYS))
        hs.setDynamic()
        hs.layout()
        val o = hs.overlay
        assertEquals(1f, o.fullHeightCoverFractionForTest, 0.001f)
        val cover = hs.bounds(o.coverCard)
        assertEquals(0, cover.left)
        assertEquals(0, cover.top)
        assertEquals(w, cover.width())
        val date = hs.bounds(o.minimalDateView)
        val clock = hs.bounds(o.minimalClockTimeView)
        val icons = hs.bounds(o.minimalNotificationIconsView)
        val progress = hs.bounds(o.minimalProgressView)
        assertTrue(date.bottom <= clock.top)
        assertTrue(icons.left >= date.right)
        assertTrue(date.top > cover.top)
        assertTrue(progress.bottom <= h)
        assertTrue("info block should not overlap clock oddly", clock.bottom <= progress.top)
        o.release()
    }

    private fun Harness.setDynamic() {
        overlay.setCoverAspectRatioForTest(0.75f)
    }

    @Test
    fun `portrait with lyrics layout keeps legacy static cover geometry`() {
        val hs = create("plan_a_lyrics")
        hs.bind(minimal = false)
        hs.layout()
        val o = hs.overlay
        val base = basePortraitMetrics(o)
        val cover = hs.bounds(o.coverCard)
        assertEquals(base.coverLeft, cover.left.toFloat(), 1.5f)
        assertEquals(base.coverTop, cover.top.toFloat(), 1.5f)
        assertEquals(base.coverWidth, cover.width().toFloat(), 1.5f)
        assertEquals(View.VISIBLE, o.lyricsViewport.visibility)
        o.release()
    }

    @Test
    fun `portrait lyric to no lyric transition morphs cover continuously and preserves enter exit fade`() {
        val hs = create("plan_a_transition")
        hs.bind(minimal = false)
        hs.layout()
        val o = hs.overlay
        val lyricCover = hs.bounds(o.coverCard)
        hs.bind(minimal = true)
        hs.layout()
        val widths = mutableListOf<Int>()
        for (p in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) {
            o.applyMinimalTransitionFrame(p)
            hs.layout(3)
            widths += hs.bounds(o.coverCard).width()
        }
        // 本机尺寸下旧静态封面略宽于信息块，过渡期间封面宽度单调收敛到信息块宽度
        assertEquals(lyricCover.width(), widths.first())
        for (i in 1 until widths.size) assertTrue("monotonic cover width $widths", widths[i] <= widths[i - 1])
        assertEquals(basePortraitMetrics(o).rightPanelRight - basePortraitMetrics(o).rightPanelLeft, widths.last().toFloat(), 1.5f)
        // 反向回到有词
        o.applyMinimalTransitionFrame(0f)
        hs.layout(3)
        assertEquals(lyricCover.width(), hs.bounds(o.coverCard).width())

        o.applyMinimalTransitionFrame(1f)
        hs.layout(3)
        val minimal = requireNotNull(o.minimalContainer)
        for (p in listOf(0f, 0.3f, 0.6f, 1f)) {
            o.applyMorphFrame(p, entering = true)
            assertEquals(o.rightPanel.alpha, minimal.alpha, 0.0001f)
        }
        o.applyMorphFrame(0.5f, entering = false)
        o.applyMinimalTransitionFrame(1f)
        assertEquals(o.rightPanel.alpha, minimal.alpha, 0.0001f)
        assertTrue(minimal.alpha < 1f)
        o.release()
    }

    @Test
    fun `plan A policy only applies to portrait and fades out for dynamic full bleed cover`() {
        val portrait = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 393f, canvasHeight = 852f, cutoutLeft = 0f, cutoutRight = 0f, density = 1f, fullHeightFraction = 0f,
        )
        val plan = StandbyNoLyricPolicy.resolvePortraitNoLyricPlanA(
            metrics = portrait, canvasHeight = 852f, density = 1f, fullHeightFraction = 0f, planFraction = 1f, infoHeightPx = 200f,
        )
        assertNotNull(plan)
        plan!!
        assertEquals(portrait.rightPanelLeft, plan.coverLeft, 0.01f)
        assertEquals(portrait.rightPanelRight - portrait.rightPanelLeft, plan.coverWidth, 0.01f)
        assertEquals(plan.coverWidth, plan.coverHeight, 0.01f)
        assertEquals(36f, plan.infoTop - (plan.coverTop + plan.coverHeight), 0.01f)
        assertEquals(plan.coverTop, 852f - (plan.infoTop + 200f), 0.01f)

        assertNull(
            StandbyNoLyricPolicy.resolvePortraitNoLyricPlanA(
                metrics = portrait, canvasHeight = 852f, density = 1f, fullHeightFraction = 1f, planFraction = 1f, infoHeightPx = 200f,
            ),
        )
        assertNull(
            StandbyNoLyricPolicy.resolvePortraitNoLyricPlanA(
                metrics = portrait, canvasHeight = 852f, density = 1f, fullHeightFraction = 0f, planFraction = 0f, infoHeightPx = 200f,
            ),
        )
        val landscape = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 852f, canvasHeight = 393f, cutoutLeft = 0f, cutoutRight = 0f, density = 1f, fullHeightFraction = 0f,
        )
        assertNull(
            StandbyNoLyricPolicy.resolvePortraitNoLyricPlanA(
                metrics = landscape, canvasHeight = 393f, density = 1f, fullHeightFraction = 0f, planFraction = 1f, infoHeightPx = 200f,
            ),
        )
    }
}
