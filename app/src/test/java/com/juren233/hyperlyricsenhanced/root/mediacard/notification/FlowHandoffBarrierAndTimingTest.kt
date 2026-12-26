/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.ColorDrawable
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.model.Song
import com.juren233.hyperlyricsenhanced.root.LyriconDataBridge
import com.juren233.hyperlyricsenhanced.root.mediacard.background.AppleLyricsFlowRenderer
import com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaFlowArtwork
import com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaFlowBackgroundView
import com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaFlowTimeline
import com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaFlowTone
import com.juren233.hyperlyricsenhanced.root.mediacard.background.SharedAmbientFlowClock
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FlowHandoffBarrierAndTimingTest {
    private lateinit var activity: Activity
    private lateinit var rootContainer: FrameLayout
    private lateinit var artworkBmp: Bitmap
    private lateinit var altArtworkBmp: Bitmap
    private lateinit var artwork: MediaFlowArtwork
    private lateinit var altArtwork: MediaFlowArtwork

    @Before
    fun setUp() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        SharedAmbientFlowClock.resetForTest()
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        shadowOf(activity.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        rootContainer = FrameLayout(activity)
        activity.setContentView(rootContainer)
        rootContainer.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
        )
        rootContainer.layout(0, 0, 1080, 2400)
        artworkBmp = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888).apply {
            val c = Canvas(this)
            val p = Paint()
            p.color = Color.rgb(30, 95, 220)
            c.drawRect(0f, 0f, 64f, 64f, p)
            p.color = Color.rgb(235, 115, 45)
            c.drawRect(64f, 0f, 128f, 64f, p)
            p.color = Color.rgb(25, 185, 145)
            c.drawRect(0f, 64f, 64f, 128f, p)
            p.color = Color.rgb(205, 65, 195)
            c.drawRect(64f, 64f, 128f, 128f, p)
        }
        altArtworkBmp = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888).apply {
            val c = Canvas(this)
            val p = Paint()
            p.color = Color.rgb(240, 210, 45)
            c.drawRect(0f, 0f, 64f, 128f, p)
            p.color = Color.rgb(35, 175, 235)
            c.drawRect(64f, 0f, 128f, 128f, p)
        }
        artwork = requireNotNull(MediaFlowArtwork.prepare(artworkBmp))
        altArtwork = requireNotNull(MediaFlowArtwork.prepare(altArtworkBmp))
    }

    @After
    fun tearDown() {
        NotificationMediaAodLyricHooker.releaseAll()
        LyriconDataBridge.clearState()
        clearHookerStates()
        if (::artworkBmp.isInitialized && !artworkBmp.isRecycled) artworkBmp.recycle()
        if (::altArtworkBmp.isInitialized && !altArtworkBmp.isRecycled) altArtworkBmp.recycle()
    }

    @Suppress("UNCHECKED_CAST")
    private fun hookerStatesMap(): MutableMap<Any, AmbientFlowControllerState> {
        val field = NotificationMediaAmbientFlowHooker::class.java.getDeclaredField("states")
        field.isAccessible = true
        return field.get(NotificationMediaAmbientFlowHooker) as MutableMap<Any, AmbientFlowControllerState>
    }

    private fun clearHookerStates() {
        val map = hookerStatesMap()
        synchronized(map) { map.clear() }
    }

    private fun registerCardState(key: Any, view: MediaFlowBackgroundView, hasColors: Boolean = true) {
        val state = AmbientFlowControllerState(
            view = view,
            customView = true,
            hasColors = hasColors,
            flowActive = hasColors,
        )
        val map = hookerStatesMap()
        synchronized(map) { map[key] = state }
    }

    private fun advanceFrames(totalMs: Long, stepMs: Long = 16L) {
        val mainLooper = shadowOf(Looper.getMainLooper())
        var elapsed = 0L
        while (elapsed < totalMs) {
            val step = minOf(stepMs, totalMs - elapsed)
            mainLooper.idleFor(Duration.ofMillis(step))
            elapsed += step
        }
    }

    private fun awaitWorkerIdle(renderer: AppleLyricsFlowRenderer, timeoutMs: Long = 2_000L) {
        val deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        while (renderer.isWorkerActiveForTest) {
            renderer.lastWorkerErrorForTest?.let {
                throw AssertionError("后台流光渲染线程异常", it)
            }
            if (System.nanoTime() >= deadlineNanos) {
                throw AssertionError("等待后台流光渲染线程空闲超时 (${timeoutMs}ms)")
            }
            Thread.sleep(5L)
        }
        renderer.lastWorkerErrorForTest?.let {
            throw AssertionError("后台流光渲染线程异常", it)
        }
    }

    private fun createStandbyAndLayout(): StandbyOverlay {
        val prefs = activity.getSharedPreferences("handoff_timing_test", Context.MODE_PRIVATE)
        prefs.edit().clear()
            .putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ORIENTATION, RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT)
            .commit()
        val style = lockScreenAodTextStyle(prefs).copy(
            lockScreenStyle = RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
            standbyOrientationMode = RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT,
        )
        LyriconDataBridge.updateSong(
            Song("hs", "Handoff", "Tester", lyrics = listOf(RichLyricLine(begin = 0L, end = 10_000L, text = "Line 1"))),
        )
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        val timeline = LyriconDataBridge.timelineSnapshot()
        val (prep, idx) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(timeline, style, "p", activity, prefs)
        standby.bind("Handoff", "Tester", "p", null, ColorDrawable(Color.BLUE), timeline, prep, idx, style, false, false, true, true, null, null)
        standby.root.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
        )
        standby.root.layout(0, 0, 1080, 2400)
        return standby
    }

    private fun createCard(left: Int, top: Int, width: Int, height: Int): Triple<FrameLayout, MediaFlowBackgroundView, ImageView> {
        val container = FrameLayout(activity)
        val flow = MediaFlowBackgroundView(activity, MediaFlowTimeline.sharedPhase(), appleMusicStyle = true)
        val album = ImageView(activity)
        container.addView(flow, FrameLayout.LayoutParams(width, height))
        container.addView(album, FrameLayout.LayoutParams(160, 160))
        rootContainer.addView(container, FrameLayout.LayoutParams(width, height))
        container.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        container.layout(left, top, left + width, top + height)
        return Triple(container, flow, album)
    }

    private fun rgbDiffStats(a: Bitmap, b: Bitmap, rectTopFrac: Float = 0f, rectBottomFrac: Float = 1f): Pair<Int, Float> {
        val w = minOf(a.width, b.width)
        val y0 = (minOf(a.height, b.height) * rectTopFrac).toInt().coerceIn(0, minOf(a.height, b.height) - 1)
        val y1 = (minOf(a.height, b.height) * rectBottomFrac).toInt().coerceIn(y0 + 1, minOf(a.height, b.height))
        var maxDiff = 0
        var sumDiff = 0L
        var count = 0
        for (y in y0 until y1 step 6) {
            for (x in 0 until w step 6) {
                val pa = a.getPixel(x, y)
                val pb = b.getPixel(x, y)
                val dr = abs(Color.red(pa) - Color.red(pb))
                val dg = abs(Color.green(pa) - Color.green(pb))
                val db = abs(Color.blue(pa) - Color.blue(pb))
                val m = maxOf(dr, maxOf(dg, db))
                if (m > maxDiff) maxDiff = m
                sumDiff += dr + dg + db
                count += 3
            }
        }
        return maxDiff to (if (count > 0) sumDiff.toFloat() / count else 0f)
    }

    @Test
    fun `stale in-flight async frame arriving after handoff must not overwrite handed-off frontBuffer and normal crossfade still works`() {
        val renderer = AppleLyricsFlowRenderer(activity, artwork)
        val out = Bitmap.createBitmap(300, 600, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val enteredWorker = CountDownLatch(1)
        val releaseWorker = CountDownLatch(1)
        try {
            renderer.draw(canvas, 300, 600, seconds = 0f, fraction = 1f, tone = MediaFlowTone.DARK)
            assertEquals(0f, renderer.lastRenderedSecondsForTest, 0.001f)

            val genBefore = renderer.handoffGenerationForTest
            renderer.beforeWorkerPublishForTest = { sec ->
                if (abs(sec - 10f) < 0.01f) {
                    enteredWorker.countDown()
                    releaseWorker.await(3, TimeUnit.SECONDS)
                }
            }
            renderer.draw(canvas, 300, 600, seconds = 10f, fraction = 1f, tone = MediaFlowTone.DARK)
            assertTrue("后台线程应已进入 seconds=10f 渲染", enteredWorker.await(3, TimeUnit.SECONDS))

            // 交接发生：递增代次、失效陈旧帧并同步绘制新相位 25f。
            renderer.markFrameStale()
            assertEquals(genBefore + 1L, renderer.handoffGenerationForTest)
            renderer.draw(canvas, 300, 600, seconds = 25f, fraction = 1f, tone = MediaFlowTone.DARK)
            assertEquals(25f, renderer.lastRenderedSecondsForTest, 0.001f)

            // 放行迟到的旧异步帧 10f。
            releaseWorker.countDown()
            awaitWorkerIdle(renderer)

            renderer.draw(canvas, 300, 600, seconds = 25f, fraction = 1f, tone = MediaFlowTone.DARK)
            val afterSeconds = renderer.lastRenderedSecondsForTest
            val dropped = renderer.droppedStaleHandoffFramesForTest
            println("RACE_TEST afterLatePublish renderedSeconds=$afterSeconds hasPending=${renderer.hasPendingSwap} dropped=$dropped")
            assertEquals(
                "交接前同尺寸同封面的迟到异步帧严禁倒灌覆盖 25f (实际=$afterSeconds)",
                25f,
                afterSeconds,
                0.001f,
            )
            assertTrue("迟到的旧异步帧应被交接代次屏障明确丢弃 (dropped=$dropped)", dropped >= 1)

            // 验证正常封面渐变（updateArtwork）不会被交接屏障误伤。
            val genBeforeCrossfade = renderer.handoffGenerationForTest
            renderer.beforeWorkerPublishForTest = null
            renderer.updateArtwork(altArtwork, playing = true)
            assertEquals("正常封面渐变不应递增交接代次", genBeforeCrossfade, renderer.handoffGenerationForTest)
            val beforeCrossfade = out.copy(Bitmap.Config.ARGB_8888, false)
            renderer.draw(canvas, 300, 600, seconds = 25.5f, fraction = 0.5f, tone = MediaFlowTone.DARK)
            awaitWorkerIdle(renderer)
            renderer.draw(canvas, 300, 600, seconds = 25.5f, fraction = 0.5f, tone = MediaFlowTone.DARK)
            assertEquals(25.5f, renderer.lastRenderedSecondsForTest, 0.01f)
            assertTrue("正常封面渐变应切换至新封面", renderer.currentArtworkForTest === altArtwork)
            val (cfMax, _) = rgbDiffStats(beforeCrossfade, out)
            beforeCrossfade.recycle()
            assertTrue("正常封面渐变应产生可见像素更新 (maxDiff=$cfMax)", cfMax > 5)
        } finally {
            releaseWorker.countDown()
            renderer.beforeWorkerPublishForTest = null
            renderer.release()
            out.recycle()
        }
    }

    @Test
    fun `multi-card isolation matches only anchor target card and never mutates unrelated card`() {
        val (_, cardA, _) = createCard(left = 90, top = 200, width = 900, height = 360)
        val (_, cardB, albumB) = createCard(left = 90, top = 800, width = 900, height = 360)
        val bmp = Bitmap.createBitmap(900, 360, Bitmap.Config.ARGB_8888)
        try {
            cardA.update(artwork, MediaFlowTone.DARK, playing = false)
            cardA.syncToHandoffFrame(10.0f, MediaFlowTone.DARK, artwork)
            cardA.draw(Canvas(bmp))

            cardB.update(altArtwork, MediaFlowTone.LIGHT, playing = false)
            cardB.syncToHandoffFrame(25.0f, MediaFlowTone.LIGHT, altArtwork)
            cardB.draw(Canvas(bmp))

            registerCardState("ctrlA", cardA)
            registerCardState("ctrlB", cardB)

            // 1. 按 anchorView（albumB）精确命中 cardB，忽略先注册的无关 cardA。
            val byAnchor = NotificationMediaAmbientFlowHooker.activeCustomFlowSnapshot(
                anchorView = albumB,
                targetCardRect = StandbyRect(90f, 800f, 990f, 1160f),
            )
            assertNotNull(byAnchor)
            assertEquals(25.0f, byAnchor!!.seconds, 0.01f)
            assertEquals(MediaFlowTone.LIGHT, byAnchor.tone)

            // 2. 仅传屏幕矩形也能命中最近的 cardB。
            val byRect = NotificationMediaAmbientFlowHooker.activeCustomFlowSnapshot(
                anchorView = null,
                targetCardRect = StandbyRect(90f, 800f, 990f, 1160f),
            )
            assertNotNull(byRect)
            assertEquals(25.0f, byRect!!.seconds, 0.01f)

            // 3. 同步目标卡片只改 cardB，cardA 纹丝不动保持 10.0s。
            val mutated = NotificationMediaAmbientFlowHooker.syncTargetCustomFlowPhase(
                anchorView = albumB,
                targetCardRect = StandbyRect(90f, 800f, 990f, 1160f),
                seconds = 42.0f,
                artwork = altArtwork,
            )
            assertTrue("应精确返回并修改目标 cardB", mutated === cardB)
            cardA.draw(Canvas(bmp))
            cardB.draw(Canvas(bmp))
            assertEquals("无关 cardA 绝不能被误改", 10.0f, cardA.displayedSeconds, 0.01f)
            assertEquals("目标 cardB 应同步至 42.0s", 42.0f, cardB.displayedSeconds, 0.01f)
            assertEquals("目标 cardB 色调应保留 LIGHT", MediaFlowTone.LIGHT, cardB.displayedTone)

            // 4. 传入与任何卡片都不匹配的矩形时返回 null（严禁误取/误改其他卡片）。
            val miss = NotificationMediaAmbientFlowHooker.activeCustomFlowSnapshot(
                anchorView = null,
                targetCardRect = StandbyRect(90f, 1800f, 990f, 2160f),
            )
            assertNull("锚点不匹配时不应任意回退到无关卡片", miss)
        } finally {
            cardA.release()
            cardB.release()
            bmp.recycle()
        }
    }

    @Test
    fun `exit reveal window syncs and locks target card before p reaches 0_06 via real hooker path and resumes at 1x`() {
        val standby = createStandbyAndLayout()
        val (_, cardFlow, albumView) = createCard(left = 90, top = 800, width = 900, height = 360)
        val cardBmp = Bitmap.createBitmap(900, 360, Bitmap.Config.ARGB_8888)
        val standbyBmp = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
        try {
            cardFlow.update(artwork, MediaFlowTone.LIGHT, playing = true)
            cardFlow.syncToHandoffFrame(4.0f, MediaFlowTone.LIGHT, artwork)
            cardFlow.draw(Canvas(cardBmp))
            registerCardState("card", cardFlow)

            val cardRect = StandbyRect(90f, 800f, 990f, 1160f)
            val anchor = StandbyTransitionAnchor(
                cardRect = cardRect,
                albumRect = StandbyRect(120f, 840f, 280f, 1000f),
                cardCornerRadiusPx = 48f,
            )

            // 入场：Standby 首帧应精确对齐卡片 4.0s，同时锁定目标卡片。
            standby.animateEnter(anchor = anchor, nativeAlbumView = albumView, fromDesktop = false)
            assertTrue("入场交接期间目标卡片应保持 handoffFrozen", cardFlow.isHandoffFrozenForTest)
            standby.flowBackground.draw(Canvas(standbyBmp))
            assertEquals("入场首帧 Standby 应与卡片同相位", 4.0f, standby.flowBackground.displayedSeconds, 0.05f)

            advanceFrames(StandbyAodPolicy.ENTER_MORPH_DURATION_MS + 100L)
            assertFalse("入场结束后应释放目标卡片 handoffFrozen", cardFlow.isHandoffFrozenForTest)

            // 模拟播放一段时间后 Standby 推进到 18.0s。
            standby.flowBackground.syncToHandoffFrame(18.0f, MediaFlowTone.DARK, artwork)
            standby.flowBackground.draw(Canvas(standbyBmp))

            // 退场：逐帧推进到 p < 0.06（透出卡片窗口），校验卡片已在露出前同步并锁定在 18.0s。
            var finished = false
            standby.animateExit(anchor = anchor, nativeAlbumView = albumView, onFinished = { finished = true })
            assertTrue("退场启动瞬间即应锁定目标卡片", cardFlow.isHandoffFrozenForTest)

            val duration = StandbyAodPolicy.EXIT_MORPH_DURATION_MS
            var sawRevealWindow = false
            var cardSecAtReveal = Float.NaN
            var pAtReveal = Float.NaN
            var totalStepped = 0L
            while (totalStepped < duration + 80L && !finished) {
                advanceFrames(16L)
                totalStepped += 16L
                val p = standby.morphProgressForTest
                if (!sawRevealWindow && !finished && p in 0.005f..0.06f) {
                    sawRevealWindow = true
                    pAtReveal = p
                    cardFlow.draw(Canvas(cardBmp))
                    cardSecAtReveal = cardFlow.displayedSeconds
                    assertTrue("透出窗口 p=$p 期间目标卡片仍应锁定", cardFlow.isHandoffFrozenForTest)
                }
            }
            println(
                "EXIT_REAL_HOOKER sawReveal=$sawRevealWindow pAtReveal=$pAtReveal " +
                    "cardSecAtReveal=$cardSecAtReveal standbySec=${standby.flowBackground.displayedSeconds} finished=$finished",
            )
            assertTrue("退场动画应顺利完成", finished)
            assertTrue("应观测到 p<=0.06 的卡片透出窗口", sawRevealWindow)
            assertEquals("透出窗口内卡片必须已精确对齐 18.0s", 18.0f, cardSecAtReveal, 0.05f)
            assertFalse("退场结束后必须释放目标卡片 handoffFrozen", cardFlow.isHandoffFrozenForTest)

            // 归还后继续播放，验证从 18.0s 严格以 1x 匀速前进。
            val clockBeforeNanos = android.os.SystemClock.elapsedRealtimeNanos()
            advanceFrames(500L)
            val elapsedSec = (android.os.SystemClock.elapsedRealtimeNanos() - clockBeforeNanos) / 1_000_000_000f
            assertEquals("advanceFrames(500L) 应实际推进 500ms", 0.500f, elapsedSec, 0.005f)
            val rf = requireNotNull(cardFlow.appleRendererForTest) { "目标卡片应使用 AppleLyricsFlowRenderer" }
            awaitWorkerIdle(rf)
            cardFlow.draw(Canvas(cardBmp))
            val secAfter = cardFlow.displayedSeconds
            val expectedSec = 18.0f + elapsedSec
            println(
                "POST_HANDBACK_1X secAfter=$secAfter elapsedSec=$elapsedSec expected=$expectedSec " +
                    "isFrozen=${cardFlow.isFrozenForTest} playing=${cardFlow.isCurrentlyPlaying} shown=${cardFlow.isShown}",
            )
            assertTrue(
                "归还后应以 1x 匀速推进至约 ${"%.3f".format(expectedSec)}s (实际=$secAfter, elapsed=$elapsedSec)",
                abs(secAfter - expectedSec) <= 0.10f,
            )
        } finally {
            standby.release()
            cardFlow.release()
            cardBmp.recycle()
            standbyBmp.recycle()
        }
    }

    @Test
    fun `reversal mid-exit keeps lock until completion and release or desktop exit unlock cleanly`() {
        val standby = createStandbyAndLayout()
        val (_, cardFlow, albumView) = createCard(left = 90, top = 800, width = 900, height = 360)
        val bmp = Bitmap.createBitmap(900, 360, Bitmap.Config.ARGB_8888)
        try {
            cardFlow.update(artwork, MediaFlowTone.DARK, playing = true)
            cardFlow.syncToHandoffFrame(7.0f, MediaFlowTone.DARK, artwork)
            cardFlow.draw(Canvas(bmp))
            registerCardState("card", cardFlow)

            val anchor = StandbyTransitionAnchor(
                cardRect = StandbyRect(90f, 800f, 990f, 1160f),
                albumRect = StandbyRect(120f, 840f, 280f, 1000f),
                cardCornerRadiusPx = 48f,
            )
            standby.animateEnter(anchor = anchor, nativeAlbumView = albumView, fromDesktop = false)
            advanceFrames(StandbyAodPolicy.ENTER_MORPH_DURATION_MS + 100L)
            assertFalse(cardFlow.isHandoffFrozenForTest)

            // 退场中途反转回入场。
            var exitFinished = false
            standby.animateExit(anchor = anchor, nativeAlbumView = albumView, onFinished = { exitFinished = true })
            advanceFrames(160L)
            assertTrue("退场中途应锁定卡片", cardFlow.isHandoffFrozenForTest)

            standby.cancelExitAndAnimateEnter(anchor = anchor, nativeAlbumView = albumView)
            assertTrue("反向接续入场期间仍应保持锁定", cardFlow.isHandoffFrozenForTest)
            advanceFrames(StandbyAodPolicy.ENTER_MORPH_DURATION_MS + 100L)
            assertFalse("原退场不应触发 onFinished", exitFinished)
            assertFalse("反向入场完成后应解锁卡片", cardFlow.isHandoffFrozenForTest)

            // 退场中途直接 release 必须安全解锁卡片。
            standby.animateExit(anchor = anchor, nativeAlbumView = albumView, onFinished = {})
            advanceFrames(80L)
            assertTrue(cardFlow.isHandoffFrozenForTest)
            standby.release()
            assertFalse("release 必须释放卡片 handoffFrozen 防止永久冻结", cardFlow.isHandoffFrozenForTest)
        } finally {
            standby.release()
            cardFlow.release()
            bmp.recycle()
        }

        // 无卡片桌面入/退场不应误锁或报错。
        val desktopStandby = createStandbyAndLayout()
        val (_, unrelatedCard, _) = createCard(left = 90, top = 800, width = 900, height = 360)
        try {
            unrelatedCard.update(artwork, MediaFlowTone.DARK, playing = true)
            registerCardState("unrelated", unrelatedCard)
            desktopStandby.animateEnter(anchor = null, nativeAlbumView = null, fromDesktop = true)
            assertFalse("桌面无卡片入场不应锁定无关卡片", unrelatedCard.isHandoffFrozenForTest)
            advanceFrames(StandbyAodPolicy.ENTER_MORPH_DURATION_MS + 100L)
            var done = false
            desktopStandby.animateExit(anchor = null, nativeAlbumView = null, onFinished = { done = true })
            advanceFrames(StandbyAodPolicy.EXIT_MORPH_DURATION_MS + 100L)
            assertTrue(done)
            assertFalse(unrelatedCard.isHandoffFrozenForTest)
        } finally {
            desktopStandby.release()
            unrelatedCard.release()
        }
    }

    @Test
    fun `real render consecutive frames measure RGB diff and frame time for LIGHT and DARK cards`() {
        val w = 360
        val h = 800
        val cardBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val standbyBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val tones = listOf(MediaFlowTone.LIGHT, MediaFlowTone.DARK)
        for (tone in tones) {
            val cardRenderer = AppleLyricsFlowRenderer(activity, artwork)
            val standbyRenderer = AppleLyricsFlowRenderer(activity, artwork)
            try {
                val enterSec = 12.0f
                val t0 = System.nanoTime()
                cardRenderer.draw(Canvas(cardBmp), w, h, seconds = enterSec, fraction = 1f, tone = tone)
                val cardEnterMs = (System.nanoTime() - t0) / 1_000_000.0

                // 入场 p=0 与 p=0.08（浅色卡片叠加 GPU lightToneBlend，暗色卡片恒 0）。
                val enterBlend0 = if (tone == MediaFlowTone.LIGHT) 1f - StandbyAodPolicy.smootherStep(0f) else 0f
                val enterBlend08 = if (tone == MediaFlowTone.LIGHT) 1f - StandbyAodPolicy.smootherStep(0.08f) else 0f
                val t1 = System.nanoTime()
                standbyRenderer.draw(
                    Canvas(standbyBmp), w, h, seconds = enterSec, fraction = 1f,
                    tone = MediaFlowTone.DARK, lightToneBlend = enterBlend0,
                )
                val standbyEnter0Ms = (System.nanoTime() - t1) / 1_000_000.0
                val (enter0Max, enter0Mean) = rgbDiffStats(cardBmp, standbyBmp)

                standbyRenderer.draw(
                    Canvas(standbyBmp), w, h, seconds = enterSec, fraction = 1f,
                    tone = MediaFlowTone.DARK, lightToneBlend = enterBlend08,
                )
                val (enter08Max, enter08Mean) = rgbDiffStats(cardBmp, standbyBmp)

                // 退场末段 p=0.06 -> 0.03 -> 0.00 及归还后 +16ms / +200ms / +500ms（重复第 1、2 轮）。
                for (cycle in 1..2) {
                    val exitSec = if (cycle == 1) 18.0f else 29.0f
                    standbyRenderer.markFrameStale()
                    cardRenderer.markFrameStale()
                    cardRenderer.draw(Canvas(cardBmp), w, h, seconds = exitSec, fraction = 1f, tone = tone)

                    val revealResults = mutableListOf<String>()
                    for (p in listOf(0.06f, 0.03f, 0.00f)) {
                        val blend = if (tone == MediaFlowTone.LIGHT) 1f - StandbyAodPolicy.smootherStep(p) else 0f
                        val ts = System.nanoTime()
                        standbyRenderer.draw(
                            Canvas(standbyBmp), w, h, seconds = exitSec, fraction = 1f,
                            tone = MediaFlowTone.DARK, lightToneBlend = blend,
                        )
                        val dtMs = (System.nanoTime() - ts) / 1_000_000.0
                        val (mx, mn) = rgbDiffStats(cardBmp, standbyBmp)
                        revealResults += "p=${"%.2f".format(p)}(max=$mx,mean=${"%.2f".format(mn)},${"%.2f".format(dtMs)}ms)"
                        if (p == 0.00f) {
                            assertTrue(
                                "tone=$tone cycle=$cycle 退场 p=0 交接帧色差必须极小 (max=$mx, mean=$mn)",
                                mx <= 3 && mn <= 1.5f,
                            )
                        }
                    }

                    // 归还后 +16ms / +200ms / +500ms 连续帧：与前一帧对比确保平滑无跳变。
                    val prevBmp = cardBmp.copy(Bitmap.Config.ARGB_8888, true)
                    val postResults = mutableListOf<String>()
                    for (deltaMs in listOf(16L, 200L, 500L)) {
                        val sec = exitSec + deltaMs / 1000f
                        cardRenderer.markFrameStale()
                        val ts = System.nanoTime()
                        cardRenderer.draw(Canvas(cardBmp), w, h, seconds = sec, fraction = 1f, tone = tone)
                        val dtMs = (System.nanoTime() - ts) / 1_000_000.0
                        val (mx, mn) = rgbDiffStats(prevBmp, cardBmp)
                        postResults += "+${deltaMs}ms(max=$mx,mean=${"%.2f".format(mn)},${"%.2f".format(dtMs)}ms)"
                        Canvas(prevBmp).drawBitmap(cardBmp, 0f, 0f, null)
                    }
                    prevBmp.recycle()

                    println(
                        "RENDER_HANDOFF tone=$tone cycle=$cycle " +
                            "enter0=(max=$enter0Max,mean=${"%.2f".format(enter0Mean)},card=${"%.2f".format(cardEnterMs)}ms,sb=${"%.2f".format(standbyEnter0Ms)}ms) " +
                            "enter08=(max=$enter08Max,mean=${"%.2f".format(enter08Mean)}) " +
                            "exit=[${revealResults.joinToString(", ")}] " +
                            "post=[${postResults.joinToString(", ")}]",
                    )
                }
                assertTrue(
                    "tone=$tone 入场 p=0 交接帧色差必须极小 (max=$enter0Max, mean=$enter0Mean)",
                    enter0Max <= 3 && enter0Mean <= 1.5f,
                )
            } finally {
                cardRenderer.release()
                standbyRenderer.release()
            }
        }
        cardBmp.recycle()
        standbyBmp.recycle()
    }

    @Test
    fun `handoff exit after async song switch never flashes previous song cached in syncCurrBitmap`() {
        val w = 180
        val h = 320
        val cardFlow = MediaFlowBackgroundView(activity, appleMusicStyle = true)
        val standbyFlow = MediaFlowBackgroundView(activity, appleMusicStyle = true)
        val altArtworkCopy = requireNotNull(MediaFlowArtwork.prepare(altArtworkBmp))
        val songARefRenderer = AppleLyricsFlowRenderer(activity, artwork)
        val songARefBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cardBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val standbyBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val postBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            rootContainer.addView(cardFlow, FrameLayout.LayoutParams(w, h))
            rootContainer.addView(standbyFlow, FrameLayout.LayoutParams(w, h))
            rootContainer.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            rootContainer.layout(0, 0, 1080, 2400)
            cardFlow.layout(0, 0, w, h)
            standbyFlow.layout(0, 0, w, h)

            // 1. cardFlow 首帧冷绘制 songA（将 songA 缓存进 syncCurrBitmap）。
            cardFlow.update(artwork = artwork, tone = MediaFlowTone.DARK, playing = true)
            cardFlow.draw(Canvas(cardBmp))
            val cardRenderer = requireNotNull(cardFlow.appleRendererForTest)
            assertEquals(artwork, cardRenderer.currentArtworkForTest)

            // 2. 播放中切到 songB，经异步 worker 完成切换（仅更新 workerCurrBitmap，syncCurrBitmap 仍残留 songA）。
            cardFlow.update(artwork = altArtwork, tone = MediaFlowTone.DARK, playing = true)
            advanceFrames(950L)
            cardFlow.draw(Canvas(cardBmp))
            awaitWorkerIdle(cardRenderer)
            advanceFrames(32L)
            cardFlow.draw(Canvas(cardBmp))
            assertEquals(altArtwork, cardRenderer.currentArtworkForTest)

            // 3. 退场交接：Standby 与 cardFlow 同步同一个独立实例 altArtworkCopy（模拟 1024px vs 156px 解码）。
            val handoffSec = 14.5f
            standbyFlow.syncToHandoffFrame(seconds = handoffSec, tone = MediaFlowTone.DARK, artwork = altArtworkCopy)
            standbyFlow.draw(Canvas(standbyBmp))

            cardFlow.syncToHandoffFrame(seconds = handoffSec, tone = MediaFlowTone.DARK, artwork = altArtworkCopy)
            cardFlow.setHandoffFrozen(true)
            cardFlow.draw(Canvas(cardBmp))

            songARefRenderer.draw(Canvas(songARefBmp), w, h, seconds = handoffSec, fraction = 1f, tone = MediaFlowTone.DARK)
            val (vsStandbyMax, _) = rgbDiffStats(cardBmp, standbyBmp)
            val (vsSongAMax, _) = rgbDiffStats(cardBmp, songARefBmp)
            assertTrue("handoff must not revert to songA (maxDiff vs songA=$vsSongAMax)", vsSongAMax > 25)
            assertTrue("frozen card handoff frame must match standby songB (maxDiff=$vsStandbyMax)", vsStandbyMax <= 5)

            // 4. 解冻后继续渲染也必须保持平滑无跳变。
            cardFlow.setHandoffFrozen(false)
            cardFlow.draw(Canvas(postBmp))
            awaitWorkerIdle(cardRenderer)
            advanceFrames(32L)
            cardFlow.draw(Canvas(postBmp))
            val (postDiffMax, _) = rgbDiffStats(cardBmp, postBmp)
            assertTrue("unfreezing after handoff must not jump (maxDiff=$postDiffMax)", postDiffMax <= 8)
        } finally {
            songARefRenderer.release()
            cardFlow.release()
            standbyFlow.release()
            rootContainer.removeView(cardFlow)
            rootContainer.removeView(standbyFlow)
            songARefBmp.recycle()
            cardBmp.recycle()
            standbyBmp.recycle()
            postBmp.recycle()
        }
    }

    @Test
    fun `renderer sync and async paths both resolve new artwork when paused switching songs`() {
        val w = 160
        val h = 240
        val songARenderer = AppleLyricsFlowRenderer(activity, artwork)
        val expectedBRenderer = AppleLyricsFlowRenderer(activity, altArtwork)
        val syncRenderer = AppleLyricsFlowRenderer(activity, artwork)
        val asyncRenderer = AppleLyricsFlowRenderer(activity, artwork)
        val bmpA = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val expectedB = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val bmpSyncB = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val bmpAsyncB = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            val sec = 9.0f
            songARenderer.draw(Canvas(bmpA), w, h, seconds = sec, fraction = 1f, tone = MediaFlowTone.DARK)
            expectedBRenderer.draw(Canvas(expectedB), w, h, seconds = sec, fraction = 1f, tone = MediaFlowTone.DARK)

            // 路径 1：sync（markFrameStale + renderSyncFrame）
            syncRenderer.draw(Canvas(bmpSyncB), w, h, seconds = sec, fraction = 1f, tone = MediaFlowTone.DARK)
            syncRenderer.updateArtwork(altArtwork, playing = false)
            syncRenderer.markFrameStale()
            syncRenderer.draw(Canvas(bmpSyncB), w, h, seconds = sec, fraction = 1f, tone = MediaFlowTone.DARK)
            val (syncVsA, _) = rgbDiffStats(bmpSyncB, bmpA)
            val (syncVsB, _) = rgbDiffStats(bmpSyncB, expectedB)
            assertTrue("sync path must leave songA (diff=$syncVsA)", syncVsA > 25)
            assertTrue("sync path must match songB (diff=$syncVsB)", syncVsB <= 3)

            // 路径 2：async（processWorkerRequest）
            asyncRenderer.draw(Canvas(bmpAsyncB), w, h, seconds = sec, fraction = 1f, tone = MediaFlowTone.DARK)
            asyncRenderer.updateArtwork(altArtwork, playing = false)
            asyncRenderer.draw(Canvas(bmpAsyncB), w, h, seconds = sec, fraction = 1f, tone = MediaFlowTone.DARK)
            awaitWorkerIdle(asyncRenderer)
            asyncRenderer.draw(Canvas(bmpAsyncB), w, h, seconds = sec, fraction = 1f, tone = MediaFlowTone.DARK)
            val (asyncVsA, _) = rgbDiffStats(bmpAsyncB, bmpA)
            val (asyncVsB, _) = rgbDiffStats(bmpAsyncB, expectedB)
            assertTrue("async path must leave songA (diff=$asyncVsA)", asyncVsA > 25)
            assertTrue("async path must match songB (diff=$asyncVsB)", asyncVsB <= 3)
        } finally {
            songARenderer.release()
            expectedBRenderer.release()
            syncRenderer.release()
            asyncRenderer.release()
            bmpA.recycle()
            expectedB.recycle()
            bmpSyncB.recycle()
            bmpAsyncB.recycle()
        }
    }

    @Test
    fun `syncToHandoffFrame snaps crossfade cleanly without triggering fake crossfade or paused loop`() {
        val flow = MediaFlowBackgroundView(activity, appleMusicStyle = true)
        val altArtworkCopy = requireNotNull(MediaFlowArtwork.prepare(altArtworkBmp))
        val bmp = Bitmap.createBitmap(160, 240, Bitmap.Config.ARGB_8888)
        try {
            rootContainer.addView(flow, FrameLayout.LayoutParams(160, 240))
            flow.layout(0, 0, 160, 240)
            flow.update(artwork = artwork, tone = MediaFlowTone.DARK, playing = false)
            flow.draw(Canvas(bmp))
            // 触发一次进行中的跨曲 crossfade
            flow.update(artwork = altArtwork, tone = MediaFlowTone.DARK, playing = false)
            assertTrue("crossfade should be active before handoff snap", flow.isCrossfadeActiveForTest)

            // 交接独立实例 altArtworkCopy：立即瞬切、清除 crossfade、暂停态不调度帧循环。
            flow.syncToHandoffFrame(seconds = 5.0f, tone = MediaFlowTone.DARK, artwork = altArtworkCopy)
            assertFalse("syncToHandoffFrame must clear crossfade", flow.isCrossfadeActiveForTest)
            assertFalse("paused handoff must not keep frame loop scheduled", flow.isFrameScheduledForTest)
            assertEquals(altArtworkCopy, flow.displayedArtwork)
            assertEquals(altArtworkCopy, flow.appleRendererForTest?.currentArtworkForTest)
        } finally {
            flow.release()
            rootContainer.removeView(flow)
            bmp.recycle()
        }
    }

    @Test
    fun `standby enter handoff ignores delayed same-token commitArtwork overwrite but allows new song`() {
        val (cardContainer, cardView, albumView) = createCard(left = 48, top = 920, width = 180, height = 320)
        val cardArtwork = requireNotNull(MediaFlowArtwork.prepare(altArtworkBmp))
        val delayedStandbyArt = requireNotNull(MediaFlowArtwork.prepare(artworkBmp))
        val nextSongArt = requireNotNull(MediaFlowArtwork.prepare(altArtworkBmp))
        val cardBmp = Bitmap.createBitmap(180, 320, Bitmap.Config.ARGB_8888)
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            cardView.update(artwork = cardArtwork, tone = MediaFlowTone.DARK, playing = false)
            cardView.syncToHandoffFrame(12.0f, MediaFlowTone.DARK, cardArtwork)
            cardView.draw(Canvas(cardBmp))
            registerCardState("card_key", cardView, hasColors = true)

            val prefs = activity.getSharedPreferences("handoff_same_token", Context.MODE_PRIVATE)
            prefs.edit().putInt(
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STYLE,
                RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
            ).commit()
            val style = lockScreenAodTextStyle(prefs)
            val timelineA = LyriconDataBridge.LyricTimelineSnapshot(
                version = 1, songVersion = 1, isTextMode = false,
                lines = listOf(RichLyricLine(begin = 0L, end = 5000L, text = "Line A")),
                currentIndex = 0,
            )
            standby.bind(
                title = "Song A", artist = "Artist A", packageName = "com.example.music",
                artworkIcon = null, fallbackAlbumDrawable = null,
                timeline = timelineA, preparedLines = emptyList(), activeIndex = 0,
                style = style, simplifyTraditional = false, removeCjkSpaces = false,
                playing = false, aodActive = true, mainTypeface = null, secondaryTypeface = null,
                prefsOverride = prefs,
            )
            val anchor = StandbyTransitionAnchor(
                cardRect = StandbyRect(48f, 920f, 228f, 1240f),
                albumRect = StandbyRect(68f, 940f, 148f, 1020f),
                cardCornerRadiusPx = 28f,
            )
            standby.animateEnter(anchor = anchor, nativeAlbumView = albumView)
            assertEquals(
                "animateEnter should hand off cardView artwork",
                cardArtwork,
                standby.flowBackground.displayedArtwork,
            )

            // 同曲延迟 commitArtwork 回写不得覆盖交接过来的 cardArtwork。
            standby.commitArtworkForTest(bitmap = artworkBmp.copy(Bitmap.Config.ARGB_8888, false), flowArtwork = delayedStandbyArt)
            assertEquals(
                "delayed same-token commitArtwork must not overwrite handoff artwork",
                cardArtwork,
                standby.flowBackground.displayedArtwork,
            )

            // 切新歌后正常放行更新。
            val timelineB = timelineA.copy(version = 2, songVersion = 2)
            standby.bind(
                title = "Song B", artist = "Artist B", packageName = "com.example.music",
                artworkIcon = null, fallbackAlbumDrawable = null,
                timeline = timelineB, preparedLines = emptyList(), activeIndex = 0,
                style = style, simplifyTraditional = false, removeCjkSpaces = false,
                playing = false, aodActive = true, mainTypeface = null, secondaryTypeface = null,
                prefsOverride = prefs,
            )
            standby.commitArtworkForTest(bitmap = altArtworkBmp.copy(Bitmap.Config.ARGB_8888, false), flowArtwork = nextSongArt)
            assertEquals(
                "new song commitArtwork must update flowBackground artwork",
                nextSongArt,
                standby.flowBackground.displayedArtwork,
            )
        } finally {
            standby.release()
            cardView.release()
            rootContainer.removeView(cardContainer)
            cardBmp.recycle()
        }
    }

    @Test
    fun `shared flow blur executor serves multiple renderers and survives releasing one instance`() {
        val rendererA = AppleLyricsFlowRenderer(activity, artwork)
        val rendererB = AppleLyricsFlowRenderer(activity, altArtwork)
        val surfaceA = Bitmap.createBitmap(80, 120, Bitmap.Config.ARGB_8888)
        val surfaceB = Bitmap.createBitmap(80, 120, Bitmap.Config.ARGB_8888)
        try {
            // 同步首帧准备 frontBuffer，使后续 requestAsyncFrame 走后台共享执行器。
            rendererA.draw(Canvas(surfaceA), 80, 120, 0f, 1f, MediaFlowTone.DARK)
            rendererB.draw(Canvas(surfaceB), 80, 120, 0f, 1f, MediaFlowTone.DARK)

            assertTrue(rendererA.requestAsyncFrame(80, 120, 1.0f, 1f, MediaFlowTone.DARK))
            assertTrue(rendererB.requestAsyncFrame(80, 120, 2.0f, 1f, MediaFlowTone.DARK))
            awaitWorkerIdle(rendererA)
            awaitWorkerIdle(rendererB)
            assertFalse("shared executor must not be shut down", AppleLyricsFlowRenderer.sharedFlowBlurExecutor.isShutdown)
            assertTrue(
                "shared executor must allow core thread timeout so retired SystemUI generations can unload",
                AppleLyricsFlowRenderer.sharedFlowBlurExecutor.allowsCoreThreadTimeOut(),
            )
            assertEquals(
                com.juren233.hyperlyricsenhanced.common.coroutines.ModuleDispatchers.IDLE_THREAD_KEEP_ALIVE_SECONDS,
                AppleLyricsFlowRenderer.sharedFlowBlurExecutor.getKeepAliveTime(java.util.concurrent.TimeUnit.SECONDS),
            )

            // 释放实例 A 不得关闭共享执行器，实例 B 应继续正常异步渲染。
            rendererA.release()
            assertFalse("releasing one renderer must not shut down shared executor", AppleLyricsFlowRenderer.sharedFlowBlurExecutor.isShutdown)
            assertTrue(rendererA.isReleasedForTest)

            rendererB.draw(Canvas(surfaceB), 80, 120, 2.0f, 1f, MediaFlowTone.DARK)
            assertTrue(rendererB.requestAsyncFrame(80, 120, 3.5f, 1f, MediaFlowTone.DARK))
            awaitWorkerIdle(rendererB)
            rendererB.draw(Canvas(surfaceB), 80, 120, 3.5f, 1f, MediaFlowTone.DARK)
            assertEquals(3.5f, rendererB.lastRenderedSecondsForTest, 0.01f)
            assertEquals(null, rendererB.lastWorkerErrorForTest)
        } finally {
            rendererA.release()
            rendererB.release()
            surfaceA.recycle()
            surfaceB.recycle()
        }
    }
}
