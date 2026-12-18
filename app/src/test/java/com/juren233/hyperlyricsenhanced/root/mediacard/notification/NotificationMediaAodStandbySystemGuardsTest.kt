/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.animation.Animator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.BatteryManager
import android.os.Bundle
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

    private class FakeBatteryStatus(
        @JvmField val level: Int,
        @JvmField val status: Int,
        @JvmField val plugged: Int,
        @JvmField val wireState: Int,
    )

    private class FakeMiuiChargeController(
        @JvmField var mChargeAnimationShowing: Boolean = false,
        @JvmField var mMiuiWirelessChargeSlowlyView: View? = null,
        @JvmField var mBatteryStatus: FakeBatteryStatus? = null,
    ) {
        val dismissedReasons = mutableListOf<String>()
        val missedTipArgs = mutableListOf<Boolean>()

        @Suppress("unused")
        fun dismissChargeAnimationAndCancelScreenOff(reason: String) {
            dismissedReasons += reason
            mChargeAnimationShowing = false
        }

        @Suppress("unused")
        fun showMissedTip(show: Boolean) {
            missedTipArgs += show
            if (!show) mMiuiWirelessChargeSlowlyView = null
        }
    }

    private class FakeDynamicIslandController {
        val removed = mutableListOf<Pair<String, Boolean>>()

        @Suppress("unused")
        fun removeDynamicIslandView(id: String, animate: Boolean) {
            removed += id to animate
        }
    }

    private class FakeDeviceNotifHandler(
        @JvmField val controller: FakeDynamicIslandController,
    )

    private class FakeDeviceNotificationListener(
        @JvmField var chargeIslandShowing: Boolean = false,
        @JvmField val valueAnimator: Animator? = null,
        @JvmField val deviceNotificationHandler: FakeDeviceNotifHandler,
    )

    @Test
    fun `standby suppresses system charging screen and hyperisland charge capsule and dismisses active ones on entry`() {
        val islandController = FakeDynamicIslandController()
        val islandAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 500L
            start()
        }
        val slowView = View(activity)
        val mcc = FakeMiuiChargeController(
            mChargeAnimationShowing = true,
            mMiuiWirelessChargeSlowlyView = slowView,
            mBatteryStatus = FakeBatteryStatus(
                level = 77,
                status = BatteryManager.BATTERY_STATUS_CHARGING,
                plugged = BatteryManager.BATTERY_PLUGGED_AC,
                wireState = 0,
            ),
        )
        val listener = FakeDeviceNotificationListener(
            chargeIslandShowing = true,
            valueAnimator = islandAnim,
            deviceNotificationHandler = FakeDeviceNotifHandler(islandController),
        )
        NotificationMediaAodStandbySystemGuards.setHostInstancesForTest(
            miuiChargeController = mcc,
            deviceNotificationListener = listener,
        )

        // 进入 Standby 前全部系统充电弹窗均不抑制，并锁定实机 DEX 完整类名
        assertEquals(
            "com.miui.systemui.interfacesmanager.InterfacesImplManager",
            NotificationMediaAodStandbySystemGuards.INTERFACES_IMPL_MANAGER_CLASS,
        )
        assertFalse(NotificationMediaAodStandbySystemGuards.isStandbyChargeOverlaySuppressed())
        assertFalse(NotificationMediaAodStandbySystemGuards.handleShowChargeAnimation(mcc))
        assertFalse(NotificationMediaAodStandbySystemGuards.handlePrepareChargeAnimation(mcc))
        assertFalse(NotificationMediaAodStandbySystemGuards.handleShowMissedTip(mcc, true))
        val chargeBundle = Bundle().apply { putString("notifyId", "charge") }
        val otherBundle = Bundle().apply { putString("notifyId", "focus") }
        assertFalse(NotificationMediaAodStandbySystemGuards.handleDeviceNotification(listener, chargeBundle))
        assertFalse(NotificationMediaAodStandbySystemGuards.handleStartAnimationForChargeNumber(listener))

        // 启动手动 Standby -> 立即切换抑制并主动关闭已展示的充电动画 / 无线提示 / 充电胶囊
        val (_, state, albumImage) = setupHarness(preventScreenOff = false)
        assertTrue(albumImage.performClick())
        layoutWindow()
        val standby = state.standbyOverlay!!

        assertTrue(NotificationMediaAodStandbySystemGuards.isStandbyChargeOverlaySuppressed())
        assertEquals(listOf("isOccluded"), mcc.dismissedReasons)
        assertEquals(listOf(false), mcc.missedTipArgs)
        assertFalse("激活 Standby 时应取消 HyperIsland 充电动画", islandAnim.isStarted)
        assertEquals(listOf("charge" to false), islandController.removed)

        // Standby 激活期间拦截所有系统充电展示并按白名单转发至 Standby 充电覆盖层
        assertTrue(NotificationMediaAodStandbySystemGuards.handleShowChargeAnimation(mcc))
        assertTrue("showChargeAnimation 拦截后应转调 Standby 显示充电覆盖层", standby.isChargingActiveForTest)
        assertEquals(77, standby.currentChargingPayloadForTest?.levelPercent)

        assertTrue(NotificationMediaAodStandbySystemGuards.handlePrepareChargeAnimation(mcc))
        assertTrue(NotificationMediaAodStandbySystemGuards.handleShowMissedTip(mcc, true))
        assertFalse("showMissedTip(false) 清理调用不得被屏蔽", NotificationMediaAodStandbySystemGuards.handleShowMissedTip(mcc, false))
        assertTrue(NotificationMediaAodStandbySystemGuards.handleDeviceNotification(listener, chargeBundle))
        assertFalse("非充电 notifyId 不得被屏蔽", NotificationMediaAodStandbySystemGuards.handleDeviceNotification(listener, otherBundle))
        assertTrue(NotificationMediaAodStandbySystemGuards.handleStartAnimationForChargeNumber(listener))

        // checkBatteryStatus 转发电量更新到 Standby 充电覆盖层
        NotificationMediaAodStandbySystemGuards.handleCheckBatteryStatus(
            mcc,
            FakeBatteryStatus(
                level = 78,
                status = BatteryManager.BATTERY_STATUS_CHARGING,
                plugged = BatteryManager.BATTERY_PLUGGED_AC,
                wireState = 0,
            ),
        )
        assertEquals(78, standby.currentChargingPayloadForTest?.levelPercent)

        // 热重载快照保留宿主引用并在 releaseAll 后恢复可用
        val snapshot = NotificationMediaAodStandbySystemGuards.snapshotForReload()
        NotificationMediaAodLyricHooker.onDirectUnlockDetected("biometric_mode_1")
        assertFalse(NotificationMediaAodStandbySystemGuards.isStandbyChargeOverlaySuppressed())
        NotificationMediaAodLyricHooker.releaseAll()
        assertFalse(NotificationMediaAodStandbySystemGuards.handleShowChargeAnimation(mcc))

        NotificationMediaAodStandbySystemGuards.restoreAfterReload(snapshot)
        assertSame(mcc, NotificationMediaAodStandbySystemGuards.resolveMiuiChargeController())
    }

    private class FakeWakeLifecycle(
        @JvmField val mLastWakeReason: Int,
    )

    private class FakeWakeHandler(
        @JvmField val mWakefulnessLifecycle: FakeWakeLifecycle,
    )

    @Test
    fun `charging wake captures lifecycle reason restores snapshot detects unplug and exits on touch without blocking fingerprint`() {
        val (_, state, albumImage) = setupHarness(preventScreenOff = true)
        val shadeWindow = player.rootView as ViewGroup

        val mccPlugged = FakeMiuiChargeController(
            mBatteryStatus = FakeBatteryStatus(
                level = 58,
                status = BatteryManager.BATTERY_STATUS_CHARGING,
                plugged = BatteryManager.BATTERY_PLUGGED_AC,
                wireState = 11,
            ),
        )
        val mccUnplugged = FakeMiuiChargeController(
            mBatteryStatus = FakeBatteryStatus(
                level = 58,
                status = BatteryManager.BATTERY_STATUS_DISCHARGING,
                plugged = 0,
                wireState = StandbyChargingPolicy.MIUI_WIRE_STATE_DISCONNECTED,
            ),
        )
        val wakeLifecycle = FakeWakeLifecycle(NotificationMediaAodStandbySystemGuards.WAKE_REASON_PLUGGED_IN)
        val wakeHandler = FakeWakeHandler(wakeLifecycle)

        NotificationMediaAodStandbySystemGuards.setHostInstancesForTest(miuiChargeController = mccPlugged)
        assertTrue(NotificationMediaAodStandbySystemGuards.isDeviceCurrentlyPlugged(activity))

        NotificationMediaAodStandbySystemGuards.handleKeyguardLifecycleMessage(
            handlerInstance = wakeHandler,
            what = NotificationMediaAodStandbySystemGuards.MSG_STARTED_WAKING_UP,
            arg1 = NotificationMediaAodStandbySystemGuards.WAKE_REASON_PLUGGED_IN,
        )
        assertEquals(
            NotificationMediaAodStandbySystemGuards.WAKE_REASON_PLUGGED_IN,
            NotificationMediaAodStandbySystemGuards.resolveRecentWakeReason(),
        )

        val reloadSnapshot = NotificationMediaAodStandbySystemGuards.snapshotForReload()
        NotificationMediaAodStandbySystemGuards.releaseAll()
        NotificationMediaAodStandbySystemGuards.restoreAfterReload(reloadSnapshot)
        // 清理时间窗缓存后仍可经由恢复的 mWakefulnessLifecycle 兜底读取 mLastWakeReason
        assertEquals(
            NotificationMediaAodStandbySystemGuards.WAKE_REASON_PLUGGED_IN,
            NotificationMediaAodStandbySystemGuards.resolveRecentWakeReason(),
        )

        NotificationMediaAodStandbySystemGuards.setHostInstancesForTest(miuiChargeController = mccUnplugged)
        assertFalse(
            "拔电产生的 WAKE_REASON_PLUGGED_IN=3 不得误判为供电中",
            NotificationMediaAodStandbySystemGuards.isDeviceCurrentlyPlugged(activity),
        )

        // 先构造活跃 Standby，再切换为 chargingWakeStandby：不得屏蔽指纹，且 ACTION_DOWN 立即拦截消费并退出
        NotificationMediaAodStandbySystemGuards.setHostInstancesForTest(miuiChargeController = mccPlugged)
        assertTrue(albumImage.performClick())
        layoutWindow()
        val standby = state.standbyOverlay!!
        standby.setManualLockScreenMode(
            touchExitEnabled = true,
            preventScreenOffEnabled = true,
            exitMode = RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_MANUAL_EXIT_MODE,
            onManualExitRequested = null,
        )
        state.manualLockScreenStandby = false
        state.chargingWakeStandby = true
        NotificationMediaAodStandbySystemGuards.syncStandbySystemGuards()

        assertFalse(
            "chargingWakeStandby 期间绝不屏蔽指纹解锁",
            NotificationMediaAodStandbySystemGuards.computeDesiredFingerprintBlocked(listOf(state)),
        )
        assertFalse(NotificationMediaAodStandbySystemGuards.isManualStandbyFingerprintBlocked())

        val down = MotionEvent.obtain(2_000L, 2_000L, MotionEvent.ACTION_DOWN, 500f, 1200f, 0)
        val move = MotionEvent.obtain(2_000L, 2_020L, MotionEvent.ACTION_MOVE, 500f, 1180f, 0)
        val up = MotionEvent.obtain(2_000L, 2_040L, MotionEvent.ACTION_UP, 500f, 1180f, 0)
        assertEquals(
            true,
            NotificationMediaAodStandbySystemGuards.handleShadeWindowDispatchTouchEvent(shadeWindow, down),
        )
        assertFalse("chargingWakeStandby 触屏 ACTION_DOWN 后必须立刻退出留守态", state.chargingWakeStandby)
        assertEquals(
            true,
            NotificationMediaAodStandbySystemGuards.handleShadeWindowDispatchTouchEvent(shadeWindow, move),
        )
        assertEquals(
            true,
            NotificationMediaAodStandbySystemGuards.handleShadeWindowDispatchTouchEvent(shadeWindow, up),
        )
        down.recycle()
        move.recycle()
        up.recycle()

        // 验证拔电沿追踪：先插电后拔电应记录最近一次拔电沿时间，供 Full AOD 拔电熄屏回落判定
        val baseTime = android.os.SystemClock.uptimeMillis()
        NotificationMediaAodStandbySystemGuards.setWakeTestOverrides(
            recentWakeReason = NotificationMediaAodStandbySystemGuards.WAKE_REASON_PLUGGED_IN,
            recentWakeReasonUptimeMs = baseTime,
            lastPlugInEdgeMs = baseTime - 2_000L,
            lastUnplugEdgeMs = baseTime,
            lastPluggedActive = false,
            sleepRequester = { true },
        )
        assertEquals(0L, NotificationMediaAodStandbySystemGuards.recentUnplugEdgeElapsedMs(baseTime))
        NotificationMediaAodStandbySystemGuards.releaseAll()
        assertNull(NotificationMediaAodStandbySystemGuards.recentUnplugEdgeElapsedMs(baseTime + 10L))
    }

    private class FakePendingRequestFlow(
        @JvmField var value: Any? = null,
    ) {
        val setValueHistory = mutableListOf<Any?>()

        @Suppress("unused")
        fun setValue(newValue: Any?) {
            value = newValue
            setValueHistory += newValue
        }
    }

    private class FakeFaceAuthRepository(
        @JvmField val pendingAuthenticateRequest: FakePendingRequestFlow = FakePendingRequestFlow("pending"),
    ) {
        var cancelCalls: Int = 0

        @Suppress("unused")
        fun cancel() {
            cancelCalls++
        }
    }

    private class FakeFaceAuthInteractor(
        @JvmField val repository: Any,
    )

    private class FakeKumWithFaceAuth(
        @JvmField val mFaceAuthInteractor: Any,
    )

    private class FakeFaceUnlockManager(
        var stayScreen: Boolean,
    ) {
        @Suppress("unused")
        fun isFaceUnlockSuccessAndStayScreen(): Boolean = stayScreen
    }

    private class FakeKumInjectorStub(
        var fingerprintUnlock: Boolean,
    ) {
        @Suppress("unused")
        fun isFingerprintUnlock(): Boolean = fingerprintUnlock
    }

    private class FakeKeyguardViewController(
        var bouncerShowing: Boolean,
    ) {
        @Suppress("unused")
        fun primaryBouncerIsOrWillBeShowing(): Boolean = bouncerShowing
    }

    private class FakeBiometricUnlockController(
        @JvmField val mKeyguardViewController: FakeKeyguardViewController,
    )

    @Test
    fun `face auth is blocked in manual standby regardless of preventScreenOff and in chargingWakeStandby without blocking Full AOD`() {
        val repo = FakeFaceAuthRepository()
        val kumWithFace = FakeKumWithFaceAuth(FakeFaceAuthInteractor(repo))
        NotificationMediaAodStandbySystemGuards.setHostInstancesForTest(
            keyguardUpdateMonitor = kumWithFace,
        )

        val (controller, state, albumImage) = setupHarness(preventScreenOff = false)
        assertFalse(NotificationMediaAodStandbySystemGuards.isStandbyFaceAuthBlocked())
        assertFalse(NotificationMediaAodStandbySystemGuards.isAppliedFaceAuthBlockedForTest)
        assertFalse(NotificationMediaAodStandbySystemGuards.handleRequestFaceAuthenticate(repo))
        assertSame(repo, NotificationMediaAodStandbySystemGuards.resolveFaceAuthRepository())

        // 1. 手动亮屏 Standby（防息屏关闭）：仍必须激活人脸屏蔽，清空 pendingAuthenticateRequest 并调用 cancel()
        assertTrue(albumImage.performClick())
        layoutWindow()
        assertTrue(state.manualLockScreenStandby)
        assertFalse(NotificationMediaAodStandbySystemGuards.isManualStandbyFingerprintBlocked())
        assertTrue(NotificationMediaAodStandbySystemGuards.isAppliedFaceAuthBlockedForTest)
        assertTrue(NotificationMediaAodStandbySystemGuards.isStandbyFaceAuthBlocked())
        assertTrue(NotificationMediaAodStandbySystemGuards.handleRequestFaceAuthenticate(repo))
        assertNull("激活人脸屏蔽瞬间必须清空 pendingAuthenticateRequest", repo.pendingAuthenticateRequest.value)
        assertEquals(listOf<Any?>(null), repo.pendingAuthenticateRequest.setValueHistory)
        assertEquals("激活人脸屏蔽瞬间必须调用 repo.cancel()", 1, repo.cancelCalls)

        // 打开防息屏开关后人脸屏蔽依然保持开启
        prefs.edit().putBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_PREVENT_SCREEN_OFF, true).commit()
        NotificationMediaAodLyricHooker.refresh()
        assertTrue(NotificationMediaAodStandbySystemGuards.isAppliedFaceAuthBlockedForTest)
        assertTrue(NotificationMediaAodStandbySystemGuards.isManualStandbyFingerprintBlocked())

        // 2. 手动退出 Standby -> 立刻解除人脸屏蔽，恢复放行 requestAuthenticate
        NotificationMediaAodLyricHooker.exitManualLockScreenStandby(controller, state)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(state.manualLockScreenStandby)
        assertFalse(NotificationMediaAodStandbySystemGuards.isAppliedFaceAuthBlockedForTest)
        assertFalse(NotificationMediaAodStandbySystemGuards.handleRequestFaceAuthenticate(repo))

        // 3. 再次进入手动 Standby -> 息屏移交普通 Full AOD：不置 appliedFaceAuthBlocked，确保按电源键/抬起亮屏不阻断人脸
        shadowOf(Looper.getMainLooper()).idleFor(
            Duration.ofMillis(StandbyAodPolicy.EXIT_MORPH_DURATION_MS + 100L),
        )
        repo.pendingAuthenticateRequest.value = "pending-2"
        assertTrue(albumImage.performClick())
        layoutWindow()
        assertTrue(NotificationMediaAodStandbySystemGuards.isAppliedFaceAuthBlockedForTest)
        assertEquals(2, repo.cancelCalls)

        shadowOf(activity.getSystemService(PowerManager::class.java)).setIsInteractive(false)
        NotificationMediaAodLyricHooker.onScreenOffForStandby()
        state.fullAod = true
        NotificationMediaAodStandbySystemGuards.syncStandbySystemGuards()
        assertFalse("普通息屏 Full AOD 不得屏蔽人脸解锁", NotificationMediaAodStandbySystemGuards.isAppliedFaceAuthBlockedForTest)
        assertFalse(NotificationMediaAodStandbySystemGuards.handleRequestFaceAuthenticate(repo))

        // 4. chargingWakeStandby 必须激活人脸屏蔽，并在退出 chargingWakeStandby 时恢复放行
        shadowOf(activity.getSystemService(PowerManager::class.java)).setIsInteractive(true)
        state.fullAod = false
        repo.pendingAuthenticateRequest.value = "pending-3"
        state.chargingWakeStandby = true
        NotificationMediaAodStandbySystemGuards.syncStandbySystemGuards()
        assertTrue("chargingWakeStandby 必须屏蔽人脸解锁", NotificationMediaAodStandbySystemGuards.isAppliedFaceAuthBlockedForTest)
        assertTrue(NotificationMediaAodStandbySystemGuards.handleRequestFaceAuthenticate(repo))
        assertNull(repo.pendingAuthenticateRequest.value)
        assertEquals(3, repo.cancelCalls)

        NotificationMediaAodLyricHooker.exitChargingWakeStandbyToLockScreen(controller, state, "test_exit")
        assertFalse(NotificationMediaAodStandbySystemGuards.isAppliedFaceAuthBlockedForTest)
        assertFalse(NotificationMediaAodStandbySystemGuards.handleRequestFaceAuthenticate(repo))

        // 5. detach（removeStandbyOverlay）与热重载快照/恢复、releaseAll 清理
        shadowOf(Looper.getMainLooper()).idleFor(
            Duration.ofMillis(StandbyAodPolicy.EXIT_MORPH_DURATION_MS + 100L),
        )
        assertTrue(albumImage.performClick())
        layoutWindow()
        assertTrue(NotificationMediaAodStandbySystemGuards.isAppliedFaceAuthBlockedForTest)
        NotificationMediaAodLyricHooker.removeStandbyOverlay(state)
        assertFalse("removeStandbyOverlay/detach 后必须立刻恢复人脸放行", NotificationMediaAodStandbySystemGuards.isAppliedFaceAuthBlockedForTest)
        assertFalse(NotificationMediaAodStandbySystemGuards.handleRequestFaceAuthenticate(repo))

        assertTrue(albumImage.performClick())
        layoutWindow()
        assertTrue(NotificationMediaAodStandbySystemGuards.isAppliedFaceAuthBlockedForTest)
        val snapshot = NotificationMediaAodStandbySystemGuards.snapshotForReload()
        NotificationMediaAodLyricHooker.releaseAll()
        assertFalse(NotificationMediaAodStandbySystemGuards.isAppliedFaceAuthBlockedForTest)
        assertFalse(NotificationMediaAodStandbySystemGuards.handleRequestFaceAuthenticate(null))
        assertNull(NotificationMediaAodStandbySystemGuards.resolveFaceAuthRepository())

        NotificationMediaAodStandbySystemGuards.restoreAfterReload(snapshot)
        assertSame(repo, NotificationMediaAodStandbySystemGuards.resolveFaceAuthRepository())
    }

    @Test
    fun `biometric startWakeAndUnlock mode 5 skips stay-screen face unlock without dismissing Standby and preserves real unlocks`() {
        val faceUnlockMgr = FakeFaceUnlockManager(stayScreen = true)
        val kumStub = FakeKumInjectorStub(fingerprintUnlock = false)
        val keyguardViewController = FakeKeyguardViewController(bouncerShowing = false)
        val bioController = FakeBiometricUnlockController(keyguardViewController)
        NotificationMediaAodStandbySystemGuards.setFaceUnlockDecisionOverridesForTest(
            faceUnlockManager = faceUnlockMgr,
            kumInjectorStub = kumStub,
        )

        val (_, state, albumImage) = setupHarness(preventScreenOff = false)
        assertTrue(albumImage.performClick())
        layoutWindow()
        val standby = state.standbyOverlay!!

        // 1. 人脸解锁成功且系统停留在锁屏（非指纹、无密码页）：mode = 5 不得误撤 Standby
        assertFalse(NotificationMediaAodLyricHooker.handleBiometricStartWakeAndUnlock(5, bioController))
        assertSame(standby, state.standbyOverlay)
        assertTrue(state.manualLockScreenStandby)

        // 2. 密码页正在/将要显示时：mode = 5 正常触发直进撤除
        keyguardViewController.bouncerShowing = true
        assertTrue(NotificationMediaAodLyricHooker.handleBiometricStartWakeAndUnlock(5, bioController))
        assertNull(state.standbyOverlay)
        assertFalse(state.manualLockScreenStandby)

        // 3. 指纹解锁（isFingerprintUnlock = true）时：即使 stayScreen = true，mode = 5 也必须正常触发直进撤除
        NotificationMediaAodLyricHooker.releaseAll()
        NotificationMediaAodStandbySystemGuards.setFaceUnlockDecisionOverridesForTest(faceUnlockMgr, kumStub)
        val (_, state2, albumImage2) = setupHarness(preventScreenOff = false)
        assertTrue(albumImage2.performClick())
        layoutWindow()
        keyguardViewController.bouncerShowing = false
        kumStub.fingerprintUnlock = true
        assertTrue(NotificationMediaAodLyricHooker.handleBiometricStartWakeAndUnlock(5, bioController))
        assertNull(state2.standbyOverlay)

        // 4. 人脸解锁直接进桌面（stayScreen = false）时：mode = 5 正常触发直进撤除
        NotificationMediaAodLyricHooker.releaseAll()
        NotificationMediaAodStandbySystemGuards.setFaceUnlockDecisionOverridesForTest(faceUnlockMgr, kumStub)
        val (_, state3, albumImage3) = setupHarness(preventScreenOff = false)
        assertTrue(albumImage3.performClick())
        layoutWindow()
        kumStub.fingerprintUnlock = false
        faceUnlockMgr.stayScreen = false
        assertTrue(NotificationMediaAodLyricHooker.handleBiometricStartWakeAndUnlock(5, bioController))
        assertNull(state3.standbyOverlay)

        // 5. mode = 1（息屏指纹直进）与无宿主探测能力回退：均正常触发直进撤除
        NotificationMediaAodLyricHooker.releaseAll()
        NotificationMediaAodStandbySystemGuards.setFaceUnlockDecisionOverridesForTest(faceUnlockMgr, kumStub)
        faceUnlockMgr.stayScreen = true
        val (_, state4, albumImage4) = setupHarness(preventScreenOff = false)
        assertTrue(albumImage4.performClick())
        layoutWindow()
        assertTrue(NotificationMediaAodLyricHooker.handleBiometricStartWakeAndUnlock(1, bioController))
        assertNull(state4.standbyOverlay)

        NotificationMediaAodLyricHooker.releaseAll()
        val (_, state5, albumImage5) = setupHarness(preventScreenOff = false)
        assertTrue(albumImage5.performClick())
        layoutWindow()
        assertTrue(NotificationMediaAodLyricHooker.handleBiometricStartWakeAndUnlock(5, null))
        assertNull(state5.standbyOverlay)
    }

    @Test
    fun `battery snapshot arbitration prevents stale MiuiChargeController or stale sticky from overriding newer direction`() {
        NotificationMediaAodLyricHooker.releaseAll()
        // 1. 拔电写入后 mcc 未更新（仍为 4 秒前 status=3, plugged=0），更新的广播 plug-in 必须胜出
        val mccStaleUnplug = FakeMiuiChargeController(
            mBatteryStatus = FakeBatteryStatus(
                level = 64,
                status = BatteryManager.BATTERY_STATUS_DISCHARGING,
                plugged = 0,
                wireState = StandbyChargingPolicy.MIUI_WIRE_STATE_DISCONNECTED,
            ),
        )
        NotificationMediaAodStandbySystemGuards.setHostInstancesForTest(miuiChargeController = mccStaleUnplug)
        assertFalse(NotificationMediaAodStandbySystemGuards.isDeviceCurrentlyPlugged(activity))

        NotificationMediaAodStandbySystemGuards.recordBroadcastBatterySnapshot(
            levelPercent = 64,
            status = BatteryManager.BATTERY_STATUS_CHARGING,
            plugged = 0,
            wireState = 0,
        )
        assertTrue(
            "unchanged stale mcc 绝不能覆盖更新的广播插电快照",
            NotificationMediaAodStandbySystemGuards.isDeviceCurrentlyPlugged(activity),
        )
        assertFalse(
            "最新边沿为插电时，isLatestBatteryEdgeUnplug 必须返回 false",
            NotificationMediaAodStandbySystemGuards.isLatestBatteryEdgeUnplug(),
        )

        // 2. 相反回调顺序：真实拔电时 checkBatteryStatus(unplug) 先于系统 sticky 更新，新拔电必须胜出
        activity.sendStickyBroadcast(
            Intent(Intent.ACTION_BATTERY_CHANGED).apply {
                putExtra(BatteryManager.EXTRA_LEVEL, 64)
                putExtra(BatteryManager.EXTRA_SCALE, 100)
                putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_CHARGING)
                putExtra(BatteryManager.EXTRA_PLUGGED, BatteryManager.BATTERY_PLUGGED_AC)
            },
        )
        assertTrue(NotificationMediaAodStandbySystemGuards.isDeviceCurrentlyPlugged(activity))

        val unplugStatus = FakeBatteryStatus(
            level = 64,
            status = BatteryManager.BATTERY_STATUS_DISCHARGING,
            plugged = 0,
            wireState = StandbyChargingPolicy.MIUI_WIRE_STATE_DISCONNECTED,
        )
        mccStaleUnplug.mBatteryStatus = unplugStatus
        NotificationMediaAodStandbySystemGuards.handleCheckBatteryStatus(mccStaleUnplug, unplugStatus)
        assertFalse(
            "checkBatteryStatus 率先更新为拔电时，旧 sticky 广播不得盖过新拔电证据",
            NotificationMediaAodStandbySystemGuards.isDeviceCurrentlyPlugged(activity),
        )
        assertTrue(
            "最新边沿为刚发生的拔电时，isLatestBatteryEdgeUnplug 必须返回 true",
            NotificationMediaAodStandbySystemGuards.isLatestBatteryEdgeUnplug(),
        )

        // 3. 快速同毫秒插->拔->再插：plugSeq 超过 unplugSeq 后不得判为拔电边沿
        val t = NotificationMediaAodLyricHooker.monotonicUptimeMs()
        NotificationMediaAodStandbySystemGuards.setWakeTestOverrides(
            recentWakeReason = NotificationMediaAodStandbySystemGuards.WAKE_REASON_PLUGGED_IN,
            recentWakeReasonUptimeMs = t,
            lastUnplugEdgeMs = t,
            lastPlugInEdgeMs = t,
            lastPluggedActive = true,
        )
        assertFalse(NotificationMediaAodStandbySystemGuards.isLatestBatteryEdgeUnplug(t))
    }
}
