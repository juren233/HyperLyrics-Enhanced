/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.model.Song
import com.juren233.hyperlyricsenhanced.root.LyriconDataBridge
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class NotificationMediaAodStandbySystemGuardsTest {

    private lateinit var activity: Activity
    private lateinit var prefs: SharedPreferences
    private lateinit var windowRoot: FrameLayout
    private lateinit var player: FrameLayout
    private val retainedKeys = mutableListOf<Any>()

    private class FakeHolder(
        @JvmField val player: android.view.ViewGroup,
        @JvmField val mediaBg: View?,
        @JvmField val albumView: View?,
        @JvmField val albumImageView: ImageView?,
        @JvmField val titleText: TextView,
        @JvmField val artistText: TextView,
    )

    private class FakeMediaData(
        @JvmField val isPlaying: Boolean = true,
        @JvmField val packageName: String = "com.example.music",
    )

    private class FakeController(
        @JvmField val holder: FakeHolder,
        @JvmField val mediaData: FakeMediaData,
        @JvmField val mediaController: android.media.session.MediaController? = null,
    )

    private class FakeKeyguardUpdateMonitor {
        val updateReasons = mutableListOf<Int>()

        @Suppress("unused")
        fun updateFingerprintListeningState(action: Int) {
            updateReasons += action
        }
    }

    private class FakeLazy(private val value: Any) {
        @Suppress("unused")
        fun get(): Any = value
    }

    private class FakeStub(
        @JvmField val keyguardUpdateMonitor: FakeLazy,
    )

    private class FakeMiuiGxzwManager(
        @JvmField val mKeyguardUpdateMonitor: FakeStub,
        @JvmField var keyguardAuthen: Boolean = true,
    ) {
        var updateCalls: Int = 0

        @Suppress("unused")
        fun updateGxzwState() {
            updateCalls++
        }

        @Suppress("unused")
        fun getKeyguardAuthen(): Boolean = keyguardAuthen
    }

    @Before
    fun setUp() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        shadowOf(activity.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        shadowOf(activity.getSystemService(PowerManager::class.java)).setIsInteractive(true)
        prefs = activity.getSharedPreferences("standby_guards_test_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        windowRoot = FrameLayout(activity)
        player = FrameLayout(activity).apply {
            layoutParams = FrameLayout.LayoutParams(1000, 500).apply {
                leftMargin = 40
                topMargin = 900
            }
        }
        windowRoot.addView(player)
        activity.setContentView(windowRoot)
        layoutWindow()
    }

    @After
    fun tearDown() {
        NotificationMediaAodLyricHooker.releaseAll()
        retainedKeys.clear()
        LyriconDataBridge.clearState()
    }

    private fun layoutWindow() {
        windowRoot.measure(
            View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2670, View.MeasureSpec.EXACTLY),
        )
        windowRoot.layout(0, 0, 1200, 2670)
    }

    private fun setupHarness(
        preventScreenOff: Boolean = false,
        exitMode: Int = RootConstants.AOD_STANDBY_MANUAL_EXIT_ANY_TAP,
        playing: Boolean = true,
    ): Triple<FakeController, ControllerState, ImageView> {
        prefs.edit().apply {
            putBoolean(RootConstants.KEY_HOOK_ENABLE_AOD_LYRICS, true)
            putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STYLE, RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY)
            putBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_LOCK_SCREEN_COVER_TAP, true)
            putBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_PREVENT_SCREEN_OFF, preventScreenOff)
            putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_MANUAL_EXIT_MODE, exitMode)
            commit()
        }
        NotificationMediaAodLyricHooker.prefsOverrideForTest = prefs
        val mediaBg = FrameLayout(activity).apply { layoutParams = FrameLayout.LayoutParams(1000, 500) }
        val albumImage = ImageView(activity).apply {
            setImageDrawable(ColorDrawable(Color.BLUE))
            layoutParams = FrameLayout.LayoutParams(180, 180).apply { leftMargin = 40; topMargin = 40 }
        }
        val titleText = TextView(activity).apply { text = "Guard Song" }
        val artistText = TextView(activity).apply { text = "Guard Artist" }
        player.addView(mediaBg)
        player.addView(albumImage)
        player.addView(titleText)
        player.addView(artistText)
        layoutWindow()

        val api = NativeApi.createForTest(
            holderClass = FakeHolder::class.java,
            controllerClass = FakeController::class.java,
            mediaDataClass = FakeMediaData::class.java,
        )
        NotificationMediaAodLyricHooker.nativeApis[FakeController::class.java.classLoader!!] = api
        val holder = FakeHolder(player, mediaBg, albumImage, albumImage, titleText, artistText)
        val mediaData = FakeMediaData(isPlaying = playing, packageName = "com.example.music")
        val controller = FakeController(holder, mediaData)
        val state = ControllerState(holder = holder, mediaData = mediaData, playing = playing)
        retainedKeys += controller
        NotificationMediaAodLyricHooker.states[controller] = state

        LyriconDataBridge.updateSong(
            Song(
                id = "guard-song",
                name = "Guard Song",
                artist = "Guard Artist",
                lyrics = listOf(RichLyricLine(begin = 1_000L, end = 6_000L, text = "Guard lyric")),
            ),
        )
        LyriconDataBridge.updatePlaybackState(playing)
        LyriconDataBridge.updatePosition(2_000L)
        NotificationMediaAodLyricHooker.applyState(controller, state)
        return Triple(controller, state, albumImage)
    }

    @Test
    fun `shade touch guard passes through outside manual standby and intercepts lock screen gestures during manual standby`() {
        val (_, state, albumImage) = setupHarness(
            preventScreenOff = false,
            exitMode = RootConstants.AOD_STANDBY_MANUAL_EXIT_ANY_TAP,
        )

        val shadeWindow = player.rootView as ViewGroup
        // 1. 非手动亮屏 Standby 时：完全放行系统触摸。
        val downBefore = MotionEvent.obtain(100L, 100L, MotionEvent.ACTION_DOWN, 500f, 1800f, 0)
        assertNull(
            NotificationMediaAodStandbySystemGuards.handleShadeWindowDispatchTouchEvent(shadeWindow, downBefore),
        )
        downBefore.recycle()

        // 2. 点击封面进入手动 Standby：此时防息屏未开，应拦截全部锁屏手势而不屏蔽指纹。
        assertTrue(albumImage.performClick())
        val standby = state.standbyOverlay!!
        assertSame(shadeWindow, standby.hostContainer)
        layoutWindow()
        shadowOf(Looper.getMainLooper()).idleFor(
            Duration.ofMillis(StandbyAodPolicy.ENTER_TOTAL_DURATION_MS + 100L),
        )
        assertFalse(NotificationMediaAodStandbySystemGuards.isManualStandbyFingerprintBlocked())

        // 上滑手势（ACTION_DOWN + 大幅度 ACTION_MOVE + ACTION_UP）必须全程被拦截且不得触发点击退出。
        val swipeDown = MotionEvent.obtain(1_000L, 1_000L, MotionEvent.ACTION_DOWN, 600f, 2200f, 0)
        val swipeMove = MotionEvent.obtain(1_000L, 1_030L, MotionEvent.ACTION_MOVE, 600f, 1500f, 0)
        val swipeUp = MotionEvent.obtain(1_000L, 1_060L, MotionEvent.ACTION_UP, 600f, 1500f, 0)
        assertEquals(
            true,
            NotificationMediaAodStandbySystemGuards.handleShadeWindowDispatchTouchEvent(shadeWindow, swipeDown),
        )
        assertEquals(
            true,
            NotificationMediaAodStandbySystemGuards.handleShadeWindowDispatchTouchEvent(shadeWindow, swipeMove),
        )
        assertEquals(
            true,
            NotificationMediaAodStandbySystemGuards.handleShadeWindowDispatchTouchEvent(shadeWindow, swipeUp),
        )
        swipeDown.recycle(); swipeMove.recycle(); swipeUp.recycle()
        assertTrue("滑动手势必须被拦截且不触发退出", state.manualLockScreenStandby)
        assertEquals(0, NotificationMediaAodStandbySystemGuards.activeTouchStreamCountForTest)

        // 验证 scrollX / standbyRoot.left 坐标偏移传递及点击退出。
        shadeWindow.scrollX = 20
        shadeWindow.scrollY = 30
        standby.root.left = 10
        standby.root.top = 15
        val deliveredDown = AtomicBoolean(false)
        val deliveredX = FloatArray(1)
        val deliveredY = FloatArray(1)
        standby.root.setOnTouchListener { _, ev ->
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
                deliveredDown.set(true)
                deliveredX[0] = ev.x
                deliveredY[0] = ev.y
            }
            false
        }
        val tapDown = MotionEvent.obtain(2_000L, 2_000L, MotionEvent.ACTION_DOWN, 400f, 800f, 0)
        val tapUp = MotionEvent.obtain(2_000L, 2_020L, MotionEvent.ACTION_UP, 400f, 800f, 0)
        assertEquals(
            true,
            NotificationMediaAodStandbySystemGuards.handleShadeWindowDispatchTouchEvent(shadeWindow, tapDown),
        )
        assertTrue(deliveredDown.get())
        assertEquals(400f + 20f - 10f, deliveredX[0], 0.01f)
        assertEquals(800f + 30f - 15f, deliveredY[0], 0.01f)
        assertEquals(
            true,
            NotificationMediaAodStandbySystemGuards.handleShadeWindowDispatchTouchEvent(shadeWindow, tapUp),
        )
        tapDown.recycle(); tapUp.recycle()
        shadeWindow.scrollX = 0
        shadeWindow.scrollY = 0
        assertFalse("点击任意位置应触发退出并放行后续触摸", state.manualLockScreenStandby)
        assertEquals(0, NotificationMediaAodStandbySystemGuards.activeTouchStreamCountForTest)

        val downAfterExit = MotionEvent.obtain(3_000L, 3_000L, MotionEvent.ACTION_DOWN, 400f, 800f, 0)
        assertNull(
            NotificationMediaAodStandbySystemGuards.handleShadeWindowDispatchTouchEvent(shadeWindow, downAfterExit),
        )
        downAfterExit.recycle()
    }

    @Test
    fun `mid-stream standby dismissal sends ACTION_CANCEL once and swallows headless events until UP`() {
        val (_, state, albumImage) = setupHarness(preventScreenOff = false)
        assertTrue(albumImage.performClick())
        val standby = state.standbyOverlay!!
        val shadeWindow = standby.hostContainer
        layoutWindow()

        val seenActions = mutableListOf<Int>()
        standby.root.setOnTouchListener { _, ev ->
            seenActions += ev.actionMasked
            false
        }

        val down = MotionEvent.obtain(100L, 100L, MotionEvent.ACTION_DOWN, 400f, 900f, 0)
        assertEquals(
            true,
            NotificationMediaAodStandbySystemGuards.handleShadeWindowDispatchTouchEvent(shadeWindow, down),
        )
        down.recycle()

        // 流途中触发指纹直进解锁撤除 Standby。
        NotificationMediaAodLyricHooker.onDirectUnlockDetected("biometric_mode_1")

        val move = MotionEvent.obtain(100L, 120L, MotionEvent.ACTION_MOVE, 410f, 910f, 0)
        val up = MotionEvent.obtain(100L, 140L, MotionEvent.ACTION_UP, 410f, 910f, 0)
        assertEquals(
            "死流 MOVE 不得漏给系统",
            true,
            NotificationMediaAodStandbySystemGuards.handleShadeWindowDispatchTouchEvent(shadeWindow, move),
        )
        assertEquals(
            "死流 UP 不得漏给系统",
            true,
            NotificationMediaAodStandbySystemGuards.handleShadeWindowDispatchTouchEvent(shadeWindow, up),
        )
        move.recycle(); up.recycle()

        assertEquals(listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_CANCEL), seenActions)
        assertEquals(0, NotificationMediaAodStandbySystemGuards.activeTouchStreamCountForTest)

        // 下一笔新的 DOWN 应恢复正常放行。
        val nextDown = MotionEvent.obtain(200L, 200L, MotionEvent.ACTION_DOWN, 400f, 900f, 0)
        assertNull(
            NotificationMediaAodStandbySystemGuards.handleShadeWindowDispatchTouchEvent(shadeWindow, nextDown),
        )
        nextDown.recycle()
    }

    @Test
    fun `preventScreenOff blocks fingerprint listening and GXZW icon and restores immediately across all exit paths`() {
        val kum = FakeKeyguardUpdateMonitor()
        val gxzw = FakeMiuiGxzwManager(FakeStub(FakeLazy(kum)))
        NotificationMediaAodStandbySystemGuards.setHostInstancesForTest(
            keyguardUpdateMonitor = kum,
            gxzwManager = gxzw,
        )

        val (_, state, albumImage) = setupHarness(preventScreenOff = true)
        assertFalse(NotificationMediaAodStandbySystemGuards.isManualStandbyFingerprintBlocked())
        assertFalse(NotificationMediaAodStandbySystemGuards.shouldBlockShouldListenForFingerprint(kum))
        assertNull(NotificationMediaAodStandbySystemGuards.resolveDismissGxzwOverride(gxzw))
        assertFalse(NotificationMediaAodStandbySystemGuards.shouldBlockGxzwTouchDown())

        // 1. 进入手动 Standby 且开启防息屏 -> 立即阻塞指纹并刷新系统状态。
        assertTrue(albumImage.performClick())
        layoutWindow()
        assertTrue(NotificationMediaAodStandbySystemGuards.isManualStandbyFingerprintBlocked())
        assertTrue(NotificationMediaAodStandbySystemGuards.shouldBlockShouldListenForFingerprint(kum))
        assertEquals(true, NotificationMediaAodStandbySystemGuards.resolveDismissGxzwOverride(gxzw))
        assertTrue(NotificationMediaAodStandbySystemGuards.shouldBlockGxzwTouchDown())
        assertEquals(listOf(NotificationMediaAodStandbySystemGuards.BIOMETRIC_ACTION_UPDATE), kum.updateReasons)
        assertEquals(1, gxzw.updateCalls)

        // 非 keyguardAuthen 态不强制改写 dismissGxzwIconView。
        gxzw.keyguardAuthen = false
        assertNull(NotificationMediaAodStandbySystemGuards.resolveDismissGxzwOverride(gxzw))
        gxzw.keyguardAuthen = true

        // 2. 关闭防息屏开关 -> 立即恢复指纹监听与图标，同时保持手动 Standby 与触控拦截。
        prefs.edit().putBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_PREVENT_SCREEN_OFF, false).commit()
        NotificationMediaAodLyricHooker.refresh()
        assertFalse(NotificationMediaAodStandbySystemGuards.isManualStandbyFingerprintBlocked())
        assertTrue(state.manualLockScreenStandby)
        assertEquals(2, kum.updateReasons.size)
        assertEquals(2, gxzw.updateCalls)

        // 3. 重新打开防息屏 -> 再度屏蔽；随后进入息屏 fullAod 过渡 -> 立即解除指纹屏蔽（不耽误息屏指纹解锁）。
        prefs.edit().putBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_PREVENT_SCREEN_OFF, true).commit()
        NotificationMediaAodLyricHooker.refresh()
        assertTrue(NotificationMediaAodStandbySystemGuards.isManualStandbyFingerprintBlocked())
        assertEquals(3, kum.updateReasons.size)

        shadowOf(activity.getSystemService(PowerManager::class.java)).setIsInteractive(false)
        NotificationMediaAodLyricHooker.onScreenOffForStandby()
        assertFalse("息屏瞬间必须立即恢复指纹识别", NotificationMediaAodStandbySystemGuards.isManualStandbyFingerprintBlocked())
        assertEquals(4, kum.updateReasons.size)
        assertEquals(4, gxzw.updateCalls)

        // 4. 恢复亮屏再次进入，然后验证点击退出和 releaseAll 均立即恢复。
        NotificationMediaAodLyricHooker.releaseAll()
        NotificationMediaAodStandbySystemGuards.setHostInstancesForTest(kum, gxzw)
        shadowOf(activity.getSystemService(PowerManager::class.java)).setIsInteractive(true)
        val (_, state2, albumImage2) = setupHarness(
            preventScreenOff = true,
            exitMode = RootConstants.AOD_STANDBY_MANUAL_EXIT_ANY_TAP,
        )
        assertTrue(albumImage2.performClick())
        layoutWindow()
        shadowOf(Looper.getMainLooper()).idleFor(
            Duration.ofMillis(StandbyAodPolicy.ENTER_TOTAL_DURATION_MS + 100L),
        )
        assertTrue(NotificationMediaAodStandbySystemGuards.isManualStandbyFingerprintBlocked())

        val shadeWindow2 = state2.standbyOverlay!!.hostContainer
        val down = MotionEvent.obtain(SystemClock.uptimeMillis(), SystemClock.uptimeMillis(), MotionEvent.ACTION_DOWN, 500f, 900f, 0)
        val up = MotionEvent.obtain(SystemClock.uptimeMillis(), SystemClock.uptimeMillis() + 10L, MotionEvent.ACTION_UP, 500f, 900f, 0)
        NotificationMediaAodStandbySystemGuards.handleShadeWindowDispatchTouchEvent(shadeWindow2, down)
        NotificationMediaAodStandbySystemGuards.handleShadeWindowDispatchTouchEvent(shadeWindow2, up)
        down.recycle(); up.recycle()
        assertFalse(state2.manualLockScreenStandby)
        assertFalse("退出 Standby 后必须立即解除指纹屏蔽", NotificationMediaAodStandbySystemGuards.isManualStandbyFingerprintBlocked())

        // 5. 热重载快照与 releaseAll 清理（先恢复后清空）。
        shadowOf(Looper.getMainLooper()).idleFor(
            Duration.ofMillis(StandbyAodPolicy.EXIT_MORPH_DURATION_MS + 100L),
        )
        val snapshot = NotificationMediaAodStandbySystemGuards.snapshotForReload()
        assertEquals(2, snapshot.size)
        assertTrue(albumImage2.performClick())
        assertTrue(NotificationMediaAodStandbySystemGuards.isManualStandbyFingerprintBlocked())
        val prevUpdateCount = kum.updateReasons.size
        NotificationMediaAodLyricHooker.releaseAll()
        assertFalse(NotificationMediaAodStandbySystemGuards.isManualStandbyFingerprintBlocked())
        assertEquals("releaseAll 必须先刷新 SystemUI 恢复指纹再清空引用", prevUpdateCount + 1, kum.updateReasons.size)
        assertNull(NotificationMediaAodStandbySystemGuards.resolveGxzwManager())
        assertNull(NotificationMediaAodStandbySystemGuards.resolveKeyguardUpdateMonitor())

        NotificationMediaAodStandbySystemGuards.restoreAfterReload(snapshot)
        assertSame(gxzw, NotificationMediaAodStandbySystemGuards.resolveGxzwManager())
        assertSame(kum, NotificationMediaAodStandbySystemGuards.resolveKeyguardUpdateMonitor())
    }
}
