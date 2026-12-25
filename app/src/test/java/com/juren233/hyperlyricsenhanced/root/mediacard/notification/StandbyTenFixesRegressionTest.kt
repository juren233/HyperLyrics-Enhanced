/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.lyric.model.LyricMetadata
import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.view.SongPreprocessor
import com.juren233.hyperlyricsenhanced.root.LyriconDataBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
class StandbyTenFixesRegressionTest {

    private val w = 1179
    private val h = 2556

    private fun makePrefs(name: String) =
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
                putBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_BURN_IN_PROTECTION, true)
            }
        }

    private fun createOverlay(
        name: String,
        width: Int = w,
        height: Int = h,
        orientationMode: Int = RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT,
    ): Pair<FrameLayout, StandbyOverlay> {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val host = FrameLayout(activity)
        activity.setContentView(host, FrameLayout.LayoutParams(width, height))
        val overlay = NotificationMediaAodLyricHooker.createStandbyOverlay(host, activity)
        overlay.root.updateOrientationMode(orientationMode)
        overlay.clockMillisProviderForTest = { 1_766_365_200_000L }
        overlay.localeOverrideForTest = Locale.SIMPLIFIED_CHINESE
        overlay.timeZoneOverrideForTest = TimeZone.getTimeZone("Asia/Singapore")
        val cover = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFF4F7A8C.toInt()) }
        overlay.commitArtworkForTest(cover, null)
        overlay.minimalNotificationIconsView?.snapshotProviderForTest = {
            StandbyNotificationHooker.LiveNotificationIconsSnapshot(
                icons = listOf(StandbyNotificationHooker.LiveNotificationIcon("k1", "pkg.a", 100L, ColorDrawable(Color.WHITE))),
                overflowCount = 0,
                sourceAvailable = true,
            )
        }
        return host to overlay
    }

    private fun layout(host: FrameLayout, width: Int = w, height: Int = h, times: Int = 3) {
        repeat(times) {
            host.layoutParams = FrameLayout.LayoutParams(width, height)
            host.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
            )
            host.layout(0, 0, width, height)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    private fun prepared(
        text: String,
        begin: Long = 1000L,
        isInterlude: Boolean = false,
        isNextPreview: Boolean = false,
        isTitlePlaceholder: Boolean = false,
    ): StandbyPreparedLine {
        val source = if (isNextPreview) null else RichLyricLine(
            begin = begin,
            end = begin + 2000L,
            text = text,
            metadata = if (isTitlePlaceholder) {
                LyricMetadata(mapOf(SongPreprocessor.KEY_TITLE_LINE to "true"))
            } else {
                null
            },
        )
        return StandbyPreparedLine(
            sourceLine = source,
            content = AodLyricContent(
                main = if (isNextPreview) "" else text,
                translation = "", backing = "", backingTranslation = "",
                overlappingMain = "", overlappingTranslation = "", overlappingBacking = "",
                overlappingBackingTranslation = "", next = if (isNextPreview) text else "",
                mainAlignment = AodLyricAlignment.LEFT, backingAlignment = AodLyricAlignment.LEFT,
                overlappingAlignment = AodLyricAlignment.LEFT, overlappingBackingAlignment = AodLyricAlignment.LEFT,
                nextAlignment = AodLyricAlignment.CENTER,
            ),
            isInterlude = isInterlude,
            isNextSongPreview = isNextPreview,
        )
    }

    private fun bindOverlay(
        overlay: StandbyOverlay,
        prefsName: String,
        lines: List<StandbyPreparedLine>,
        activeIndex: Int = 0,
        minimalMode: Boolean = false,
        nextSongPreview: String = "",
        styleOverride: (AodTextStyleConfig) -> AodTextStyleConfig = { it },
    ) {
        val p = makePrefs(prefsName)
        val style = styleOverride(lockScreenAodTextStyle(p))
        overlay.bind(
            title = "Test Song",
            artist = "Test Artist",
            packageName = "com.example.music",
            artworkIcon = null,
            fallbackAlbumDrawable = null,
            timeline = LyriconDataBridge.LyricTimelineSnapshot(
                version = 1, songVersion = 1, isTextMode = false, lines = emptyList(), currentIndex = activeIndex,
            ),
            preparedLines = lines,
            activeIndex = activeIndex,
            style = style,
            simplifyTraditional = false,
            removeCjkSpaces = false,
            playing = false,
            aodActive = true,
            mainTypeface = null,
            secondaryTypeface = null,
            minimalMode = minimalMode,
            playbackSnapshot = StandbyPlaybackSnapshot(positionMs = 30_000L, durationMs = 180_000L, playing = false),
            nextSongPreviewText = nextSongPreview,
            explicitNextSongPreview = true,
            prefsOverride = p,
        )
    }

    private fun centerInRoot(target: View, root: ViewGroup): Pair<Float, Float> {
        val rect = viewRectInContainer(target, root)
        if (rect != null) return rect.centerX to rect.centerY
        val tl = IntArray(2)
        val rl = IntArray(2)
        target.getLocationOnScreen(tl)
        root.getLocationOnScreen(rl)
        return (tl[0] - rl[0] + target.width / 2f) to (tl[1] - rl[1] + target.height / 2f)
    }

    private fun sendTouch(root: View, action: Int, x: Float, y: Float, downTime: Long, eventTime: Long = downTime) {
        val ev = MotionEvent.obtain(downTime, eventTime, action, x, y, 0)
        root.dispatchTouchEvent(ev)
        ev.recycle()
    }

    @Test
    fun `minimal progress and next song share song burn-in shift without overwriting transition y`() {
        val (host, overlay) = createOverlay("burn_in_minimal")
        try {
            var offset = 59_800L - SystemClock.uptimeMillis()
            overlay.clockMillisProviderForTest = { SystemClock.uptimeMillis() + offset }
            bindOverlay(overlay, "burn_in_minimal", emptyList(), activeIndex = -1, minimalMode = true, nextSongPreview = "Next Song")
            layout(host)
            overlay.applyMinimalTransitionFrame(0.6f)
            val transitionY = overlay.minimalExtrasTransitionYForTest
            assertTrue("expected non-zero transitionY=$transitionY", abs(transitionY) > 0.01f)

            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(250 + StandbyPixelShift.DURATION_MS))
            val sy = overlay.songShiftYForTest
            val trackRow = requireNotNull(overlay.minimalTrackRow)
            val progressView = requireNotNull(overlay.minimalProgressView)
            val nextSongView = requireNotNull(overlay.minimalNextSongView)
            assertEquals(trackRow.translationX, progressView.translationX, 0.001f)
            assertEquals(trackRow.translationX, nextSongView.translationX, 0.001f)
            assertEquals(transitionY + sy, progressView.translationY, 0.001f)
            assertEquals(transitionY + sy, nextSongView.translationY, 0.001f)

            // 再次应用过渡帧不得抹掉防烧屏位移 sy
            overlay.applyMinimalTransitionFrame(0.8f)
            assertEquals(overlay.minimalExtrasTransitionYForTest + sy, progressView.translationY, 0.001f)
            assertEquals(overlay.minimalExtrasTransitionYForTest + sy, nextSongView.translationY, 0.001f)
        } finally {
            overlay.release()
        }
    }

    @Test
    fun `portrait minimal switching to landscape resets notification icons gravity to END`() {
        val (host, overlay) = createOverlay("gravity_reset", orientationMode = RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT)
        try {
            bindOverlay(overlay, "gravity_reset", emptyList(), activeIndex = -1, minimalMode = true)
            layout(host)
            val icons = overlay.minimalNotificationIconsView!!
            assertEquals(Gravity.CENTER_VERTICAL, (icons.layoutParams as LinearLayout.LayoutParams).gravity)

            overlay.root.updateOrientationMode(RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE)
            layout(host, width = h, height = w)
            assertEquals(Gravity.END, (icons.layoutParams as LinearLayout.LayoutParams).gravity)
        } finally {
            overlay.release()
        }
    }

    @Test
    fun `narrow portrait clock scales down only when overflowing available width`() {
        val (host, overlay) = createOverlay("narrow_clock", width = 1000, height = 2200)
        try {
            bindOverlay(overlay, "narrow_clock", emptyList(), activeIndex = -1, minimalMode = true) {
                it.copy(standbyClockShowSeconds = true)
            }
            val container = overlay.minimalContainer as StandbyMinimalContainerLayout
            val clockRow = overlay.minimalClockRow as StandbyMinimalClockRowLayout
            container.updateLandscapeBounds(isPortrait = true, safeTopPx = 0f, safeBottomPx = 1000f)

            // 宽屏足够放下：scale 保持 1f 不放大
            container.measure(
                View.MeasureSpec.makeMeasureSpec(1000, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
            )
            assertEquals(1f, container.lastClockFitScale, 0.001f)

            // 窄屏超出：仅此时缩小
            val natural = clockRow.measureNaturalClockWidthPx()
            val narrowW = (natural * 0.7f).toInt().coerceAtLeast(10)
            container.measure(
                View.MeasureSpec.makeMeasureSpec(narrowW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY),
            )
            assertTrue("expected scale < 1f for narrowW=$narrowW natural=$natural", container.lastClockFitScale < 1f)
            assertTrue(container.lastClockFitScale >= StandbyNoLyricPolicy.MINIMAL_PORTRAIT_CLOCK_MIN_SCALE)
        } finally {
            overlay.release()
        }
    }

    @Test
    fun `static cover view guards recycled and zero-sized bitmaps`() {
        val ctx = RuntimeEnvironment.getApplication()
        val view = StandbyStaticCoverView(ctx)
        view.layout(0, 0, 200, 200)
        val bmp = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        view.setImageDrawable(BitmapDrawable(ctx.resources, bmp))
        assertTrue(view.updatePortraitFit(1f, 200f, 200f))
        bmp.recycle()
        assertFalse(view.updatePortraitFit(1f, 200f, 200f))
        // 直接 draw 也不得抛出回收异常
        view.draw(Canvas(Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)))
    }

    @Test
    fun `static cover view extends bottom edge with clamp instead of mirrored reflection`() {
        val ctx = RuntimeEnvironment.getApplication()
        val view = StandbyStaticCoverView(ctx)
        view.layout(0, 0, 100, 200)
        // 上半红、下半蓝：若仍为 MIRROR，底部延展区会反折出红色；CLAMP 则保持蓝色
        val bmp = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888).apply {
            val c = Canvas(this)
            c.drawColor(Color.RED)
            val p = android.graphics.Paint().apply { color = Color.BLUE }
            c.drawRect(0f, 50f, 100f, 100f, p)
        }
        view.setImageDrawable(BitmapDrawable(ctx.resources, bmp))
        assertTrue(view.updatePortraitFit(1f, 100f, 100f))
        val out = Bitmap.createBitmap(100, 200, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(out))
        assertEquals(Color.RED, out.getPixel(50, 20))
        assertEquals(Color.BLUE, out.getPixel(50, 80))
        assertEquals("extended area below original image must stay clamped blue", Color.BLUE, out.getPixel(50, 180))
    }

    @Test
    fun `timed lyrics manual scroll enters review, auto exits after 4s, and tap seeks without exiting standby`() {
        val (host, overlay) = createOverlay("timed_review")
        try {
            val lines = (0 until 20).map { i ->
                when (i) {
                    0 -> prepared("Title", begin = 0L, isTitlePlaceholder = true)
                    1 -> prepared("•••", begin = 500L, isInterlude = true)
                    19 -> prepared("下一首：Next", begin = -1L, isNextPreview = true)
                    else -> prepared("Lyric line $i", begin = i * 3000L)
                }
            }
            var seekedTo: Long? = null
            var exited = false
            bindOverlay(overlay, "timed_review", lines, activeIndex = 5)
            overlay.setManualLockScreenMode(
                touchExitEnabled = true,
                preventScreenOffEnabled = false,
                exitMode = RootConstants.AOD_STANDBY_MANUAL_EXIT_ANY_TAP,
                onManualExitRequested = { exited = true },
                onSeekRequested = { seekedTo = it },
            )
            layout(host)

            val (vx, vy) = centerInRoot(overlay.lyricsViewport, overlay.root)
            val slop = ViewConfiguration.get(host.context).scaledTouchSlop.toFloat()
            val t0 = SystemClock.uptimeMillis()
            sendTouch(overlay.root, MotionEvent.ACTION_DOWN, vx, vy, t0)
            // 首帧越过 slop 重锚 lastTouchY，第二帧产生实际竖向位移进入回看态
            sendTouch(overlay.root, MotionEvent.ACTION_MOVE, vx, vy - slop - 20f, t0, t0 + 30)
            sendTouch(overlay.root, MotionEvent.ACTION_MOVE, vx, vy - slop - 140f, t0, t0 + 60)
            sendTouch(overlay.root, MotionEvent.ACTION_UP, vx, vy - slop - 140f, t0, t0 + 100)
            assertTrue(overlay.isTimedLyricsReviewActiveForTest)
            assertFalse(exited)

            // 惯性滑行停稳后再等待 4 秒自动退出回看态
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1_000))
            assertTrue("review stays active during/right after fling", overlay.isTimedLyricsReviewActiveForTest)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(StandbyOverlay.TIMED_REVIEW_AUTO_EXIT_MS + 100))
            assertFalse(overlay.isTimedLyricsReviewActiveForTest)

            // 点击有效歌词行跳转进度并消费点击（不触发 ANY_TAP 退出）
            val targetItem = overlay.lyricsColumn.getChildAt(5)
            val (lx, ly) = centerInRoot(targetItem, overlay.root)
            val t1 = t0 + 5000L
            sendTouch(overlay.root, MotionEvent.ACTION_DOWN, lx, ly, t1)
            sendTouch(overlay.root, MotionEvent.ACTION_UP, lx, ly, t1, t1 + 40)
            assertEquals(15_000L, seekedTo)
            assertFalse(exited)

            // 息屏 AOD（touchExitEnabled=false）禁止触控
            seekedTo = null
            overlay.setManualLockScreenMode(false, false, RootConstants.AOD_STANDBY_MANUAL_EXIT_ANY_TAP, { exited = true }, { seekedTo = it })
            val t2 = t1 + 200L
            sendTouch(overlay.root, MotionEvent.ACTION_DOWN, lx, ly, t2)
            sendTouch(overlay.root, MotionEvent.ACTION_UP, lx, ly, t2, t2 + 40)
            assertEquals(null, seekedTo)
        } finally {
            overlay.release()
        }
    }

    @Test
    fun `track info area swipe skips next or previous and double tap toggles play without exiting standby`() {
        val (host, overlay) = createOverlay("track_gestures")
        try {
            var nextCount = 0
            var prevCount = 0
            var toggleCount = 0
            var exitCount = 0
            bindOverlay(overlay, "track_gestures", listOf(prepared("Line 1")), activeIndex = 0)
            overlay.setManualLockScreenMode(
                touchExitEnabled = true,
                preventScreenOffEnabled = false,
                exitMode = RootConstants.AOD_STANDBY_MANUAL_EXIT_ANY_TAP,
                onManualExitRequested = { exitCount++ },
                onSkipToNextRequested = { nextCount++ },
                onSkipToPreviousRequested = { prevCount++ },
                onTogglePlayPauseRequested = { toggleCount++ },
            )
            layout(host)

            val (tx, ty) = centerInRoot(overlay.titleView, overlay.root)
            val threshold = StandbyOverlay.TRACK_SWIPE_THRESHOLD_DP * host.resources.displayMetrics.density
            val t0 = SystemClock.uptimeMillis()

            // 右往左滑 -> 下一首
            sendTouch(overlay.root, MotionEvent.ACTION_DOWN, tx, ty, t0)
            sendTouch(overlay.root, MotionEvent.ACTION_MOVE, tx - threshold - 40f, ty, t0, t0 + 50)
            sendTouch(overlay.root, MotionEvent.ACTION_UP, tx - threshold - 40f, ty, t0, t0 + 100)
            assertEquals(1, nextCount)
            assertEquals(0, prevCount)
            assertEquals(0, exitCount)

            // 左往右滑 -> 上一首
            val t1 = t0 + 300L
            sendTouch(overlay.root, MotionEvent.ACTION_DOWN, tx, ty, t1)
            sendTouch(overlay.root, MotionEvent.ACTION_MOVE, tx + threshold + 40f, ty, t1, t1 + 50)
            sendTouch(overlay.root, MotionEvent.ACTION_UP, tx + threshold + 40f, ty, t1, t1 + 100)
            assertEquals(1, prevCount)
            assertEquals(0, exitCount)

            // 双击歌曲信息区 -> 播放/暂停，且不退出 Standby
            val t2 = t1 + 300L
            sendTouch(overlay.root, MotionEvent.ACTION_DOWN, tx, ty, t2)
            sendTouch(overlay.root, MotionEvent.ACTION_UP, tx, ty, t2, t2 + 30)
            sendTouch(overlay.root, MotionEvent.ACTION_DOWN, tx, ty, t2 + 80)
            sendTouch(overlay.root, MotionEvent.ACTION_UP, tx, ty, t2 + 80, t2 + 110)
            assertEquals(1, toggleCount)
            assertEquals(0, exitCount)
        } finally {
            overlay.release()
        }
    }

    @Test
    fun `notification and charging overlays block cover exit until dismissed`() {
        val (host, overlay) = createOverlay("overlay_block")
        try {
            var exitCount = 0
            bindOverlay(overlay, "overlay_block", listOf(prepared("Line 1")), activeIndex = 0)
            overlay.setManualLockScreenMode(
                touchExitEnabled = true,
                preventScreenOffEnabled = false,
                exitMode = RootConstants.AOD_STANDBY_MANUAL_EXIT_COVER_TAP,
                onManualExitRequested = { exitCount++ },
            )
            layout(host)
            val (cx, cy) = centerInRoot(overlay.coverCard, overlay.root)

            // 通知显示期间点封面绝不触发退出
            overlay.showNotification(
                payload = StandbyNotificationPayload(
                    mode = RootConstants.STANDBY_NOTIFICATION_MODE_CONTENT,
                    key = "test_notif_key",
                    packageName = "com.example.chat",
                    appName = "Test",
                    primaryTitle = "Title",
                    shortSubtitle = "Sub",
                    metaText = "now",
                    bodyText = "Body",
                    useCircularAvatar = false,
                    hasAppBadge = false,
                    supportsStageTwo = false,
                ),
                mainIcon = null,
                badgeIcon = null,
            )
            assertTrue(overlay.isNotificationActiveForTest)
            val t0 = SystemClock.uptimeMillis()
            sendTouch(overlay.root, MotionEvent.ACTION_DOWN, cx, cy, t0)
            sendTouch(overlay.root, MotionEvent.ACTION_UP, cx, cy, t0, t0 + 30)
            assertEquals(0, exitCount)

            // 通知退场后恢复
            overlay.cancelNotification()
            assertFalse(overlay.isNotificationActiveForTest)
            val t1 = t0 + 200L
            sendTouch(overlay.root, MotionEvent.ACTION_DOWN, cx, cy, t1)
            sendTouch(overlay.root, MotionEvent.ACTION_UP, cx, cy, t1, t1 + 30)
            assertEquals(1, exitCount)

            // 充电浮层显示期间也阻塞
            overlay.showCharging(
                StandbyChargingPayload(
                    levelPercent = 66,
                    statusText = "Charging",
                    isWireless = false,
                    isFull = false,
                ),
            )
            assertTrue(overlay.isChargingActiveForTest)
            val t2 = t1 + 200L
            sendTouch(overlay.root, MotionEvent.ACTION_DOWN, cx, cy, t2)
            sendTouch(overlay.root, MotionEvent.ACTION_UP, cx, cy, t2, t2 + 30)
            assertEquals(1, exitCount)

            overlay.cancelCharging()
            assertFalse(overlay.isChargingActiveForTest)
            val t3 = t2 + 200L
            sendTouch(overlay.root, MotionEvent.ACTION_DOWN, cx, cy, t3)
            sendTouch(overlay.root, MotionEvent.ACTION_UP, cx, cy, t3, t3 + 30)
            assertEquals(2, exitCount)
        } finally {
            overlay.release()
        }
    }

    @Test
    fun `hero canvas portrait no lyric plan A relayout runs synchronously without post delay`() {
        val (host, overlay) = createOverlay("sync_plan_a")
        try {
            bindOverlay(overlay, "sync_plan_a", emptyList(), activeIndex = -1, minimalMode = true)
            layout(host)
            val heroCanvas = overlay.root.heroCoverLayer.heroCanvas
            val beforeTop = overlay.coverCard.top
            heroCanvas.setPortraitNoLyricPlanA(0.5f, 320f)
            // 不调用 shadowOf(Looper.getMainLooper()).idle()，确认同步完成重排
            val midTop = overlay.coverCard.top
            heroCanvas.setPortraitNoLyricPlanA(1.0f, 320f)
            val afterTop = overlay.coverCard.top
            assertTrue("expected synchronous relayout change: before=$beforeTop mid=$midTop after=$afterTop", beforeTop != afterTop || midTop != afterTop)
        } finally {
            overlay.release()
        }
    }

    @Test
    fun `landscape plus 90 and minus 90 gestures follow visual canvas axes`() {
        for (targetAngle in listOf(90f, -90f)) {
            val mode = if (targetAngle > 0f) {
                RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE
            } else {
                RootConstants.AOD_STANDBY_ORIENTATION_AUTO
            }
            val (host, overlay) = createOverlay("rot_${targetAngle.toInt()}", width = w, height = h, orientationMode = mode)
            try {
                overlay.root.displayRotationProviderForTest = { StandbyAodPolicy.DISPLAY_ROTATION_0 }
                if (targetAngle < 0f) {
                    overlay.root.notifySensorOrientationForTest(90)
                }
                val lines = (0 until 20).map { i -> prepared("Lyric line $i", begin = i * 3000L) }
                var nextCount = 0
                var prevCount = 0
                bindOverlay(overlay, "rot_${targetAngle.toInt()}", lines, activeIndex = 5) {
                    it.copy(standbyOrientationMode = mode)
                }
                overlay.setManualLockScreenMode(
                    touchExitEnabled = true,
                    preventScreenOffEnabled = false,
                    exitMode = RootConstants.AOD_STANDBY_MANUAL_EXIT_COVER_TAP,
                    onManualExitRequested = {},
                    onSkipToNextRequested = { nextCount++ },
                    onSkipToPreviousRequested = { prevCount++ },
                )
                layout(host)
                val geometry = overlay.root.resolveCurrentCanvasGeometry()
                assertEquals("angle mismatch for mode=$mode", targetAngle, geometry.rotationDegrees, 0.01f)

                val slop = ViewConfiguration.get(host.context).scaledTouchSlop.toFloat()
                val threshold = StandbyOverlay.TRACK_SWIPE_THRESHOLD_DP * host.resources.displayMetrics.density
                val (vx, vy) = centerInRoot(overlay.lyricsViewport, overlay.root)
                val t0 = SystemClock.uptimeMillis()

                // 视觉水平（+90°: 物理竖直；-90°: 物理竖直）滑动不得触发歌词竖向回看滚动
                val pVisualRight = StandbyAodPolicy.mapCanvasPointToContainer(geometry, geometry.pivotX + slop + 120f, geometry.pivotY)
                val pOrigin = StandbyAodPolicy.mapCanvasPointToContainer(geometry, geometry.pivotX, geometry.pivotY)
                val horizDx = pVisualRight.x - pOrigin.x
                val horizDy = pVisualRight.y - pOrigin.y
                sendTouch(overlay.root, MotionEvent.ACTION_DOWN, vx, vy, t0)
                sendTouch(overlay.root, MotionEvent.ACTION_MOVE, vx + horizDx * 0.5f, vy + horizDy * 0.5f, t0, t0 + 20)
                sendTouch(overlay.root, MotionEvent.ACTION_MOVE, vx + horizDx, vy + horizDy, t0, t0 + 50)
                sendTouch(overlay.root, MotionEvent.ACTION_UP, vx + horizDx, vy + horizDy, t0, t0 + 80)
                assertFalse("angle=$targetAngle visual horizontal swipe should not start lyrics review", overlay.isTimedLyricsReviewActiveForTest)

                // 视觉竖直上滑（localDy < 0）必须触发回看并向上滚动（scrollY 减小）
                val pVisualUp = StandbyAodPolicy.mapCanvasPointToContainer(geometry, geometry.pivotX, geometry.pivotY - (slop + 160f))
                val upDx = pVisualUp.x - pOrigin.x
                val upDy = pVisualUp.y - pOrigin.y
                val scrollBefore = overlay.lyricsColumn.translationY
                val t1 = t0 + 200L
                sendTouch(overlay.root, MotionEvent.ACTION_DOWN, vx, vy, t1)
                sendTouch(overlay.root, MotionEvent.ACTION_MOVE, vx + upDx * 0.35f, vy + upDy * 0.35f, t1, t1 + 20)
                sendTouch(overlay.root, MotionEvent.ACTION_MOVE, vx + upDx, vy + upDy, t1, t1 + 50)
                sendTouch(overlay.root, MotionEvent.ACTION_UP, vx + upDx, vy + upDy, t1, t1 + 80)
                assertTrue("angle=$targetAngle visual up swipe should start lyrics review", overlay.isTimedLyricsReviewActiveForTest)
                assertTrue(
                    "angle=$targetAngle visual up swipe should decrease scrollY: before=$scrollBefore after=${overlay.timedReviewScrollYForTest}",
                    overlay.timedReviewScrollYForTest < scrollBefore,
                )

                // 歌曲信息区：视觉「右往左滑」（localDx < 0）→ skipToNext；视觉「左往右滑」（localDx > 0）→ skipToPrevious
                val (tx, ty) = centerInRoot(overlay.titleView, overlay.root)
                val pNext = StandbyAodPolicy.mapCanvasPointToContainer(geometry, geometry.pivotX - (threshold + 60f), geometry.pivotY)
                val nextDx = pNext.x - pOrigin.x
                val nextDy = pNext.y - pOrigin.y
                val t2 = t1 + 200L
                sendTouch(overlay.root, MotionEvent.ACTION_DOWN, tx, ty, t2)
                sendTouch(overlay.root, MotionEvent.ACTION_MOVE, tx + nextDx, ty + nextDy, t2, t2 + 40)
                sendTouch(overlay.root, MotionEvent.ACTION_UP, tx + nextDx, ty + nextDy, t2, t2 + 80)
                assertEquals("angle=$targetAngle visual swipe left should trigger skipToNext", 1, nextCount)
                assertEquals(0, prevCount)

                val pPrev = StandbyAodPolicy.mapCanvasPointToContainer(geometry, geometry.pivotX + (threshold + 60f), geometry.pivotY)
                val prevDx = pPrev.x - pOrigin.x
                val prevDy = pPrev.y - pOrigin.y
                val t3 = t2 + 200L
                sendTouch(overlay.root, MotionEvent.ACTION_DOWN, tx, ty, t3)
                sendTouch(overlay.root, MotionEvent.ACTION_MOVE, tx + prevDx, ty + prevDy, t3, t3 + 40)
                sendTouch(overlay.root, MotionEvent.ACTION_UP, tx + prevDx, ty + prevDy, t3, t3 + 80)
                assertEquals("angle=$targetAngle visual swipe right should trigger skipToPrevious", 1, prevCount)
                assertEquals(1, nextCount)
            } finally {
                overlay.release()
            }
        }
    }

    @Test
    fun `timed lyric tap seek resists stale previous index for 500ms and clears after timeout`() {
        val (host, overlay) = createOverlay("seek_guard")
        try {
            val lines = (0 until 20).map { i -> prepared("Lyric line $i", begin = i * 3000L) }
            var seekedTo: Long? = null
            bindOverlay(overlay, "seek_guard", lines, activeIndex = 5)
            overlay.setManualLockScreenMode(
                touchExitEnabled = true,
                preventScreenOffEnabled = false,
                exitMode = RootConstants.AOD_STANDBY_MANUAL_EXIT_ANY_TAP,
                onManualExitRequested = {},
                onSeekRequested = { seekedTo = it },
            )
            layout(host)

            val targetItem = overlay.lyricsColumn.getChildAt(8)
            val (lx, ly) = centerInRoot(targetItem, overlay.root)
            val t0 = SystemClock.uptimeMillis()
            sendTouch(overlay.root, MotionEvent.ACTION_DOWN, lx, ly, t0)
            sendTouch(overlay.root, MotionEvent.ACTION_UP, lx, ly, t0, t0 + 30)
            assertEquals(24_000L, seekedTo)
            assertEquals(8, overlay.appliedCurrentIndexForTest)

            // 500ms 内旧进度带回 previousIndex=5 时不回弹（仅推进系统时钟，避免 idleFor 将 720ms 波浪动画整段跑完）
            org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMillis(200))
            bindOverlay(overlay, "seek_guard", lines, activeIndex = 5)
            assertEquals(8, overlay.appliedCurrentIndexForTest)

            // 超过 500ms 后保护解除，允许更新回真实索引 5
            org.robolectric.shadows.ShadowSystemClock.advanceBy(Duration.ofMillis(StandbyOverlay.SEEK_OPTIMISTIC_GUARD_MS))
            bindOverlay(overlay, "seek_guard", lines, activeIndex = 5)
            assertEquals(5, overlay.appliedCurrentIndexForTest)
        } finally {
            overlay.release()
        }
    }

    @Test
    fun `tapping first lyric below intro or mid-song interlude stays on tapped first line after interlude disappears`() {
        // 1) 前奏指示器（index 0）显示期间点击下方第一句（index 1）：
        // 跳转生效后前奏行移除、第一句前移到 index 0，不得因 0 == pendingSeekFromIndex 误跳到第二句（index 1）。
        val (introHost, introOverlay) = createOverlay("seek_skip_intro")
        try {
            val line1 = prepared("第一句歌词", begin = 10_000L)
            val line2 = prepared("第二句歌词", begin = 14_000L)
            val line3 = prepared("第三句歌词", begin = 18_000L)
            val withIntro = listOf(
                prepared("•••", begin = 0L, isInterlude = true),
                line1,
                line2,
                line3,
            )
            val withoutIntro = listOf(line1, line2, line3)
            var seekedTo: Long? = null
            bindOverlay(introOverlay, "seek_skip_intro", withIntro, activeIndex = 0)
            introOverlay.setManualLockScreenMode(
                touchExitEnabled = true,
                preventScreenOffEnabled = false,
                exitMode = RootConstants.AOD_STANDBY_MANUAL_EXIT_ANY_TAP,
                onManualExitRequested = {},
                onSeekRequested = { seekedTo = it },
            )
            layout(introHost)

            val firstLyricItem = introOverlay.lyricsColumn.getChildAt(1)
            val (lx, ly) = centerInRoot(firstLyricItem, introOverlay.root)
            val t0 = SystemClock.uptimeMillis()
            sendTouch(introOverlay.root, MotionEvent.ACTION_DOWN, lx, ly, t0)
            sendTouch(introOverlay.root, MotionEvent.ACTION_UP, lx, ly, t0, t0 + 30)
            assertEquals(10_000L, seekedTo)
            assertEquals(1, introOverlay.appliedCurrentIndexForTest)

            // 50ms 后 seek 尚未落地，仍带前奏行的旧状态（activeIndex=0）应继续停留在乐观目标 index 1（第一句）
            ShadowSystemClock.advanceBy(Duration.ofMillis(50))
            bindOverlay(introOverlay, "seek_skip_intro", withIntro, activeIndex = 0)
            assertEquals(1, introOverlay.appliedCurrentIndexForTest)

            // 100ms 后 seek 落地（仍在 500ms 保护期内），前奏行移除、第一句变为 index 0：必须停在 index 0（第一句），而非 index 1（第二句）
            ShadowSystemClock.advanceBy(Duration.ofMillis(50))
            bindOverlay(introOverlay, "seek_skip_intro", withoutIntro, activeIndex = 0)
            assertEquals(0, introOverlay.appliedCurrentIndexForTest)
            val firstRowGroup = introOverlay.lyricsColumn.getChildAt(0) as ViewGroup
            val firstMainText = (0 until firstRowGroup.childCount)
                .map { firstRowGroup.getChildAt(it) }
                .filterIsInstance<android.widget.TextView>()
                .first()
                .text
                .toString()
            assertEquals("第一句歌词", firstMainText)
        } finally {
            introOverlay.release()
        }

        // 2) 曲中间奏指示器（index 1）显示期间点击下方第一句（index 2），含重复副歌文案防混淆校验。
        val (midHost, midOverlay) = createOverlay("seek_skip_interlude")
        try {
            val prevLine = prepared("前一句", begin = 0L)
            val after1 = prepared("副歌重复", begin = 15_000L)
            val after2 = prepared("副歌重复", begin = 19_000L)
            val withInterlude = listOf(
                prevLine,
                prepared("•••", begin = 5_000L, isInterlude = true),
                after1,
                after2,
            )
            val withoutInterlude = listOf(prevLine, after1, after2)
            var seekedTo: Long? = null
            bindOverlay(midOverlay, "seek_skip_interlude", withInterlude, activeIndex = 1)
            midOverlay.setManualLockScreenMode(
                touchExitEnabled = true,
                preventScreenOffEnabled = false,
                exitMode = RootConstants.AOD_STANDBY_MANUAL_EXIT_ANY_TAP,
                onManualExitRequested = {},
                onSeekRequested = { seekedTo = it },
            )
            layout(midHost)

            val firstAfterInterlude = midOverlay.lyricsColumn.getChildAt(2)
            val (lx, ly) = centerInRoot(firstAfterInterlude, midOverlay.root)
            val t0 = SystemClock.uptimeMillis()
            sendTouch(midOverlay.root, MotionEvent.ACTION_DOWN, lx, ly, t0)
            sendTouch(midOverlay.root, MotionEvent.ACTION_UP, lx, ly, t0, t0 + 30)
            assertEquals(15_000L, seekedTo)
            assertEquals(2, midOverlay.appliedCurrentIndexForTest)

            // 仍带间奏行的陈旧回调不回弹回间奏
            ShadowSystemClock.advanceBy(Duration.ofMillis(60))
            bindOverlay(midOverlay, "seek_skip_interlude", withInterlude, activeIndex = 1)
            assertEquals(2, midOverlay.appliedCurrentIndexForTest)

            // 间奏行移除后，点击的第一句前移至 index 1，必须准确停在 index 1，不得错跳到 index 2（第二句）
            ShadowSystemClock.advanceBy(Duration.ofMillis(60))
            bindOverlay(midOverlay, "seek_skip_interlude", withoutInterlude, activeIndex = 1)
            assertEquals(1, midOverlay.appliedCurrentIndexForTest)
        } finally {
            midOverlay.release()
        }
    }

    @Test
    fun `track info press scales down, release restores, and double tap plays full scale pulse`() {
        val (host, overlay) = createOverlay("track_press_scale")
        try {
            var toggleCount = 0
            bindOverlay(overlay, "track_press_scale", listOf(prepared("Line 1")), activeIndex = 0)
            overlay.setManualLockScreenMode(
                touchExitEnabled = true,
                preventScreenOffEnabled = false,
                exitMode = RootConstants.AOD_STANDBY_MANUAL_EXIT_ANY_TAP,
                onManualExitRequested = {},
                onTogglePlayPauseRequested = { toggleCount++ },
            )
            layout(host)
            val (tx, ty) = centerInRoot(overlay.titleView, overlay.root)
            val t0 = SystemClock.uptimeMillis()

            // 按下缩小
            sendTouch(overlay.root, MotionEvent.ACTION_DOWN, tx, ty, t0)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(120))
            assertTrue("expected press scale < 1f, got ${overlay.trackPressScaleForTest}", overlay.trackPressScaleForTest < 0.98f)
            // 抬手复原
            sendTouch(overlay.root, MotionEvent.ACTION_UP, tx, ty, t0, t0 + 120)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(260))
            assertEquals(1f, overlay.trackPressScaleForTest, 0.01f)

            // 快速双击触发完整缩放脉冲并最终复原至 1f（通过逐帧采样确认中途确实缩至 < 0.95f）
            var minPulseScale = 1f
            val sampler = object : android.view.Choreographer.FrameCallback {
                override fun doFrame(frameTimeNanos: Long) {
                    val s = overlay.trackPressScaleForTest
                    if (s < minPulseScale) minPulseScale = s
                    if (overlay.trackPressScaleForTest < 0.999f || minPulseScale > 0.95f) {
                        android.view.Choreographer.getInstance().postFrameCallback(this)
                    }
                }
            }
            val t1 = SystemClock.uptimeMillis()
            sendTouch(overlay.root, MotionEvent.ACTION_DOWN, tx, ty, t1)
            sendTouch(overlay.root, MotionEvent.ACTION_UP, tx, ty, t1, t1 + 20)
            sendTouch(overlay.root, MotionEvent.ACTION_DOWN, tx, ty, t1 + 50)
            sendTouch(overlay.root, MotionEvent.ACTION_UP, tx, ty, t1 + 50, t1 + 70)
            assertEquals(1, toggleCount)
            android.view.Choreographer.getInstance().postFrameCallback(sampler)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
            android.view.Choreographer.getInstance().removeFrameCallback(sampler)
            assertTrue("expected double tap pulse min scale < 0.95f, got $minPulseScale", minPulseScale < 0.95f)
            assertEquals(1f, overlay.trackPressScaleForTest, 0.01f)
            assertEquals(1f, overlay.titleView.scaleX, 0.01f)
            assertEquals(1f, overlay.artistView.scaleX, 0.01f)
        } finally {
            overlay.release()
        }
    }

    @Test
    fun `lyrics fast fling continues scrolling in portrait and rotated landscape, stops on tap without seek, and waits to start 4s timer`() {
        val configs = listOf(
            Triple(RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT, 0f, false),
            Triple(RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE, 90f, false),
            Triple(RootConstants.AOD_STANDBY_ORIENTATION_AUTO, -90f, true),
        )
        for ((mode, angle, setSensor) in configs) {
            val (host, overlay) = createOverlay("fling_${angle.toInt()}", width = w, height = h, orientationMode = mode)
            try {
                overlay.root.displayRotationProviderForTest = { StandbyAodPolicy.DISPLAY_ROTATION_0 }
                if (setSensor) overlay.root.notifySensorOrientationForTest(90)
                val lines = (0 until 40).map { i -> prepared("Lyric line $i", begin = i * 3000L) }
                var seekCount = 0
                bindOverlay(overlay, "fling_${angle.toInt()}", lines, activeIndex = 10) {
                    it.copy(standbyOrientationMode = mode)
                }
                overlay.setManualLockScreenMode(
                    touchExitEnabled = true,
                    preventScreenOffEnabled = false,
                    exitMode = RootConstants.AOD_STANDBY_MANUAL_EXIT_ANY_TAP,
                    onManualExitRequested = {},
                    onSeekRequested = { seekCount++ },
                )
                layout(host)
                val geometry = overlay.root.resolveCurrentCanvasGeometry()
                assertEquals(angle, geometry.rotationDegrees, 0.01f)

                val pOrigin = StandbyAodPolicy.mapCanvasPointToContainer(geometry, geometry.pivotX, geometry.pivotY)
                fun deltaFor(localDy: Float): Pair<Float, Float> {
                    val moved = StandbyAodPolicy.mapCanvasPointToContainer(geometry, geometry.pivotX, geometry.pivotY + localDy)
                    return (moved.x - pOrigin.x) to (moved.y - pOrigin.y)
                }
                val (vx, vy) = centerInRoot(overlay.lyricsViewport, overlay.root)
                val t0 = SystemClock.uptimeMillis()
                val (d1x, d1y) = deltaFor(-80f)
                val (d2x, d2y) = deltaFor(-260f)
                val (d3x, d3y) = deltaFor(-480f)

                sendTouch(overlay.root, MotionEvent.ACTION_DOWN, vx, vy, t0)
                sendTouch(overlay.root, MotionEvent.ACTION_MOVE, vx + d1x, vy + d1y, t0, t0 + 16)
                sendTouch(overlay.root, MotionEvent.ACTION_MOVE, vx + d2x, vy + d2y, t0, t0 + 32)
                sendTouch(overlay.root, MotionEvent.ACTION_MOVE, vx + d3x, vy + d3y, t0, t0 + 48)
                sendTouch(overlay.root, MotionEvent.ACTION_UP, vx + d3x, vy + d3y, t0, t0 + 56)

                assertTrue("angle=$angle expected fling active after fast swipe", overlay.isLyricsFlingActiveForTest)
                val yAtRelease = overlay.timedReviewScrollYForTest
                // 推进几帧：惯性继续沿视觉上滑方向减小 scrollY
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(80))
                val yAfterFling = overlay.timedReviewScrollYForTest
                assertTrue("angle=$angle fling should keep moving: release=$yAtRelease after=$yAfterFling", yAfterFling < yAtRelease)

                // 惯性滑行途中按下刹停，不触发点句跳转
                val targetItem = overlay.lyricsColumn.getChildAt(10)
                val (lx, ly) = centerInRoot(targetItem, overlay.root)
                val tStop = SystemClock.uptimeMillis()
                sendTouch(overlay.root, MotionEvent.ACTION_DOWN, lx, ly, tStop)
                assertFalse("angle=$angle down during fling should stop fling", overlay.isLyricsFlingActiveForTest)
                sendTouch(overlay.root, MotionEvent.ACTION_UP, lx, ly, tStop, tStop + 30)
                assertEquals("angle=$angle tap stopping fling must not seek", 0, seekCount)

                // 停稳后 4s 自动退出回看态
                assertTrue(overlay.isTimedLyricsReviewActiveForTest)
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(StandbyOverlay.TIMED_REVIEW_AUTO_EXIT_MS - 500))
                assertTrue("review should still be active before 4s", overlay.isTimedLyricsReviewActiveForTest)
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(700))
                assertFalse("review should exit after 4s idle", overlay.isTimedLyricsReviewActiveForTest)
            } finally {
                overlay.release()
            }
        }
    }

    private fun advanceAnimFrames(totalMs: Long, stepMs: Long = 16L) {
        var elapsed = 0L
        while (elapsed < totalMs) {
            val step = minOf(stepMs, totalMs - elapsed)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(step))
            elapsed += step
        }
    }

    @Test
    fun `notification tap dismisses early from stage one and stage two without exiting standby`() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val (host, overlay) = createOverlay(
            name = "notif_early_exit",
            orientationMode = RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE,
        )
        var exitCount = 0
        try {
            val lines = listOf(prepared("Line 0", 0L), prepared("Line 1", 3000L))
            bindOverlay(
                overlay = overlay,
                prefsName = "notif_early_exit",
                lines = lines,
                activeIndex = 0,
                styleOverride = { it.copy(standbyOrientationMode = RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE) },
            )
            overlay.setManualLockScreenMode(
                touchExitEnabled = true,
                preventScreenOffEnabled = false,
                exitMode = RootConstants.AOD_STANDBY_MANUAL_EXIT_ANY_TAP,
                onManualExitRequested = { exitCount++ },
            )
            layout(host)
            assertTrue("root must be shown before showNotification", overlay.root.isShown)
            val payload = StandbyNotificationPayload(
                mode = RootConstants.STANDBY_NOTIFICATION_MODE_CONTENT,
                key = "notif-early-exit",
                packageName = "com.example.chat",
                appName = "Chat",
                primaryTitle = "Alice",
                shortSubtitle = "Hello",
                metaText = "Chat · now",
                bodyText = "Message body for stage two",
                useCircularAvatar = false,
                hasAppBadge = false,
                supportsStageTwo = true,
            )

            // 1. 阶段一点击提前退场
            overlay.showNotification(payload, null, null)
            assertTrue("active immediately after showNotification", overlay.isNotificationActiveForTest)
            advanceAnimFrames(300L)
            assertTrue("active 300ms after showNotification (phase=${overlay.currentNotificationFrameForTest.phase})", overlay.isNotificationActiveForTest)
            assertNotEquals(StandbyNotificationPhase.EXITING, overlay.currentNotificationFrameForTest.phase)
            val t1 = SystemClock.uptimeMillis()
            sendTouch(overlay.root, MotionEvent.ACTION_DOWN, 600f, 1200f, t1)
            sendTouch(overlay.root, MotionEvent.ACTION_UP, 600f, 1200f, t1, t1 + 30)
            assertEquals("stage1 notification tap must not exit standby", 0, exitCount)
            advanceAnimFrames(120L)
            assertEquals(StandbyNotificationPhase.EXITING, overlay.currentNotificationFrameForTest.phase)
            advanceAnimFrames(StandbyNotificationPolicy.EXIT_DURATION_MS + 100L)
            assertFalse(overlay.isNotificationActiveForTest)
            assertEquals(0, exitCount)

            // 2. 阶段二点击提前退场
            overlay.showNotification(payload, null, null)
            val timeline = StandbyNotificationPolicy.buildTimeline(supportsStageTwo = true)
            advanceAnimFrames(timeline.stageTwoHoldStartMs + 200L)
            assertEquals(StandbyNotificationPhase.STAGE_TWO_HOLD, overlay.currentNotificationFrameForTest.phase)
            val t2 = SystemClock.uptimeMillis()
            sendTouch(overlay.root, MotionEvent.ACTION_DOWN, 600f, 1200f, t2)
            sendTouch(overlay.root, MotionEvent.ACTION_UP, 600f, 1200f, t2, t2 + 30)
            assertEquals("stage2 notification tap must not exit standby", 0, exitCount)
            advanceAnimFrames(120L)
            assertEquals(StandbyNotificationPhase.EXITING, overlay.currentNotificationFrameForTest.phase)
            advanceAnimFrames(StandbyNotificationPolicy.EXIT_DURATION_MS + 100L)
            assertFalse(overlay.isNotificationActiveForTest)
            assertEquals(0, exitCount)

            // 3. 退场完成后正常恢复底层点击退出
            val t3 = SystemClock.uptimeMillis()
            sendTouch(overlay.root, MotionEvent.ACTION_DOWN, 600f, 1200f, t3)
            sendTouch(overlay.root, MotionEvent.ACTION_UP, 600f, 1200f, t3, t3 + 30)
            assertEquals(1, exitCount)
        } finally {
            overlay.release()
            ShadowChoreographer.setPaused(false)
        }
    }

    @Test
    fun `orientation transition cross direction fade crops cover outline to core when frame fade hits zero`() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        val (host, overlay) = createOverlay(
            name = "orientation_crop_bleed",
            orientationMode = RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT,
        )
        try {
            val lines = listOf(prepared("Line 0", 0L), prepared("Line 1", 3000L))
            bindOverlay(
                overlay = overlay,
                prefsName = "orientation_crop_bleed",
                lines = lines,
                activeIndex = 0,
                styleOverride = {
                    it.copy(
                        standbyOrientationMode = RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT,
                        standbyAnimatedCoverMode = RootConstants.AOD_STANDBY_ANIMATED_COVER_ALWAYS,
                    )
                },
            )
            overlay.root.visibility = View.VISIBLE
            layout(host)
            advanceAnimFrames(StandbyAodPolicy.FULL_HEIGHT_STYLE_TRANSITION_DURATION_MS + 100L)
            layout(host)
            assertEquals(1f, overlay.fullHeightCoverFractionForTest, 0.001f)
            assertEquals(StandbyDisplayOrientation.PORTRAIT, overlay.root.resolveCurrentCanvasGeometry().displayOrientation)

            // 切至横屏触发 crossDirectionFade；中段 p ≈ 0.35（~158ms）时 frameFade -> 0，必须严格收拢裁切框到横屏核心封面矩形，绝不露左右外扩区。
            overlay.root.updateOrientationMode(RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE)
            // 先推进 1 帧锚定 ValueAnimator mStartTime，再推至 ~158ms（p ≈ 0.35）。
            advanceAnimFrames(16L)
            advanceAnimFrames(158L)

            val coverCard = overlay.coverCard
            val outlineProvider = coverCard.outlineProvider as StandbyCoverOutlineProvider
            val fadeLayout = coverCard as StandbyCoverFadeFrameLayout
            val coreLeft = fadeLayout.resolvedCoreLeftPx(coverCard.width).toFloat()
            val coreWidth = fadeLayout.resolvedCoreWidthPx(coverCard.width).toFloat()
            val coreHeight = fadeLayout.resolvedCoreHeightPx(coverCard.height).toFloat()
            assertEquals(coreLeft, requireNotNull(outlineProvider.outlineLeftPx), 2f)
            assertEquals(0f, requireNotNull(outlineProvider.outlineTopPx), 2f)
            assertEquals(coreWidth, requireNotNull(outlineProvider.outlineWidthPx), 2f)
            assertEquals(coreHeight, requireNotNull(outlineProvider.outlineHeightPx), 2f)
            assertTrue(
                "landscape horizontal bleed outside core must be clipped during mid-rotation (coreW=$coreWidth cardW=${coverCard.width})",
                requireNotNull(outlineProvider.outlineWidthPx) < coverCard.width.toFloat() - 1f,
            )

            // 动画结束后恢复完整稳态外扩轮廓
            advanceAnimFrames(StandbyAodPolicy.ORIENTATION_TRANSITION_DURATION_MS + 100L)
            assertEquals(0f, requireNotNull(outlineProvider.outlineLeftPx), 1f)
            assertEquals(0f, requireNotNull(outlineProvider.outlineTopPx), 1f)
            assertEquals(coverCard.width.toFloat(), requireNotNull(outlineProvider.outlineWidthPx), 1f)
            assertEquals(coverCard.height.toFloat(), requireNotNull(outlineProvider.outlineHeightPx), 1f)
        } finally {
            overlay.release()
            ShadowChoreographer.setPaused(false)
        }
    }
}
