/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.island

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.root.HookEntry
import com.juren233.hyperlyricsenhanced.root.LyriconDataBridge
import com.juren233.hyperlyricsenhanced.root.island.renderer.BaseIslandRenderer
import io.github.libxposed.api.XposedInterface
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import sun.misc.Unsafe
import java.lang.reflect.Executable
import java.lang.reflect.Proxy

/**
 * 验证岛宽上限改写（解除长度限制 / 单侧长度上限「跟随时间位置」）严格限定在歌词岛作用域，
 * 不会波及充电、通知等非媒体原生岛，也不会影响未注入歌词的普通媒体岛。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w417dp-h907dp-port-460dpi")
class IslandWidthHookerScopeTest {

    private lateinit var activity: Activity

    @Suppress("unused")
    class FakeResult(
        private val viewWidth: Int,
        private val leftWidth: Int,
        private val rightWidth: Int,
        private val x: Int,
        private val marginWidth: Int,
        private val viewWidthHasSmall: Int,
        private val leftWidthHasSmall: Int,
        private val rightWidthHasSmall: Int,
        private val xHasSmall: Int,
    ) {
        fun getBigIslandViewWidth(): Int = viewWidth
        fun getBigIslandLeftWidth(): Int = leftWidth
        fun getBigIslandRightWidth(): Int = rightWidth
        fun getBigIslandX(): Int = x
        fun getBigIslandMarginWidth(): Int = marginWidth
        fun getBigIslandViewWidthHasSmallIsland(): Int = viewWidthHasSmall
        fun getBigIslandLeftWidthHasSmallIsland(): Int = leftWidthHasSmall
        fun getBigIslandRightWidthHasSmallIsland(): Int = rightWidthHasSmall
        fun getBigIslandXHasSmallIsland(): Int = xHasSmall
    }

    @Suppress("unused")
    class FakeParams(
        private val screenWidth: Int,
        private val areaLeft: Int,
        private val areaRight: Int,
        private val cutoutWidth: Int,
    ) {
        fun getScreenWidth(): Int = screenWidth
        fun getBigIslandAreaLeftWidth(): Int = areaLeft
        fun getBigIslandAreaRightWidth(): Int = areaRight
        fun getCutoutWidth(): Int = cutoutWidth
    }

    @Suppress("unused")
    class FakeHelper(private val islandHeight: Int) {
        fun getIslandViewHeight(): Int = islandHeight
    }

    @Suppress("unused")
    class FakeIslandData(private val dataExtras: Bundle) {
        fun getExtras(): Bundle = dataExtras
    }

    @Suppress("unused")
    class FakeContentView(
        context: Context,
        private val data: Any?,
        private val datePosX: Int = 160,
    ) : FrameLayout(context) {
        fun getCurrentIslandData(): Any? = data
        fun getBigIslandViewWidth(): Int = 0
        fun getStatusBarDatePosX(): Int = datePosX
    }

    private class FakeChain(
        private val receiver: Any?,
        private val argumentList: List<Any?> = emptyList(),
        private val onProceed: () -> Any? = { null },
    ) : XposedInterface.Chain {
        override fun getExecutable(): Executable = Any::class.java.getMethod("toString")
        override fun getThisObject(): Any? = receiver
        override fun getArgs(): List<Any?> = argumentList
        override fun getArg(index: Int): Any? = argumentList[index]
        override fun proceed(): Any? = onProceed()
        override fun proceed(args: Array<out Any?>): Any? = onProceed()
        override fun proceedWith(thisObject: Any): Any? = onProceed()
        override fun proceedWith(thisObject: Any, args: Array<out Any?>): Any? = onProceed()
    }

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        // 模拟 Issue #88 机型：宽 1200px，density 2.875（gap=17px，floor=107px），宽双行时钟+温功耗文本右缘 361px。
        activity.resources.displayMetrics.density = 2.875f
        activity.resources.displayMetrics.widthPixels = 1200
        activity.resources.displayMetrics.heightPixels = 2608
        IslandSlotRuntimeConfig.invalidate()
        IslandRuntimePreferenceOverrides.clear()
        LyriconDataBridge.clearState()
        seedPhoneWideClockObstacles()
    }

    @After
    fun tearDown() {
        setPlaybackActive(true)
        setHookEntry(null)
        IslandWidthHooker.lyricWidthCalculationActive = false
        IslandWidthHooker.widthLimitCalculationActive = false
        IslandDynamicWidthLimiter.calculatingContent = null
        IslandStatusBarSpaceMonitor.restoreAfterReload(listOf(emptyArray<Any>(), intArrayOf(0)))
        IslandSlotRuntimeConfig.invalidate()
        IslandRuntimePreferenceOverrides.clear()
        LyriconDataBridge.clearState()
    }

    private fun seedPhoneWideClockObstacles(screenWidth: Int = 1200) {
        // bit0=text(1), bit1=clock(2) -> 复现日志中 right=361 的宽状态栏左侧文本障碍
        val encoded = intArrayOf(
            screenWidth,
            109, 281, 1,
            290, 361, 1,
            951, 1020, 0,
        )
        IslandStatusBarSpaceMonitor.restoreAfterReload(listOf(emptyArray<Any>(), encoded))
    }

    private fun installPrefs(
        dynamicLimit: Boolean,
        unlockLength: Boolean,
        pauseBehavior: Int = 1,
    ) {
        val values = mutableMapOf<String, Any>(
            RootConstants.KEY_HOOK_ENABLE_HYPER_ISLAND to true,
            RootConstants.KEY_HOOK_ISLAND_DYNAMIC_LIMIT to dynamicLimit,
            RootConstants.KEY_HOOK_UNLOCK_ISLAND_LENGTH to unlockLength,
            RootConstants.KEY_HOOK_ISLAND_DYNAMIC_WIDTH to true,
            RootConstants.KEY_HOOK_ISLAND_BEHAVIOR_AFTER_PAUSE to pauseBehavior,
            RootConstants.KEY_HOOK_LYRIC_MODE to RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE,
        )
        val prefs = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getAll" -> values
                "contains" -> values.containsKey(args!![0])
                "getInt" -> (values[args!![0] as String] as? Int) ?: args[1]
                "getBoolean" -> (values[args!![0] as String] as? Boolean) ?: args[1]
                "getFloat" -> (values[args!![0] as String] as? Float) ?: args[1]
                "getString" -> (values[args!![0] as String] as? String) ?: args[1]
                "getLong" -> (values[args!![0] as String] as? Long) ?: args[1]
                "getStringSet" -> args!![1]
                "edit" -> error("Test prefs read-only")
                else -> null
            }
        } as SharedPreferences

        val unsafeField = Unsafe::class.java.getDeclaredField("theUnsafe").apply { isAccessible = true }
        val unsafe = unsafeField.get(null) as Unsafe
        val entry = unsafe.allocateInstance(HookEntry::class.java) as HookEntry
        val prefsField = HookEntry::class.java.getDeclaredField("_prefs").apply { isAccessible = true }
        prefsField.set(entry, prefs)
        setHookEntry(entry)
    }

    private fun setHookEntry(entry: HookEntry?) {
        val instanceField = HookEntry::class.java.getDeclaredField("instance").apply { isAccessible = true }
        instanceField.set(null, entry)
    }

    private fun setPlaybackActive(active: Boolean) {
        val field = BaseIslandRenderer::class.java.getDeclaredField("playbackActive").apply { isAccessible = true }
        field.setBoolean(BaseIslandRenderer, active)
    }

    private fun chargingData(): FakeIslandData =
        FakeIslandData(Bundle().apply { putString("miui.pkg.name", "com.android.systemui") })

    private fun mediaData(packageName: String): FakeIslandData {
        val pendingIntent = PendingIntent.getActivity(
            activity,
            0,
            Intent("test.action.MEDIA"),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return FakeIslandData(
            Bundle().apply {
                putString("miui.pkg.name", packageName)
                putParcelable("miui.pending.intent", pendingIntent)
            },
        )
    }

    private fun runPhonePipeline(
        contentView: FakeContentView,
        nativeResult: FakeResult,
        params: FakeParams,
    ): FakeResult {
        val calcHook = IslandWidthHooker.CalculateWidthHook()
        val phoneHook = IslandWidthHooker.PhoneMaxWidthUnlockHook(FakeResult::class.java)
        val helper = FakeHelper(islandHeight = 102)
        var captured: FakeResult? = null
        calcHook.intercept(
            FakeChain(receiver = contentView) {
                captured = phoneHook.intercept(
                    FakeChain(receiver = helper, argumentList = listOf(params)) { nativeResult },
                ) as FakeResult
                captured
            },
        )
        return requireNotNull(captured)
    }

    private fun runPadPipeline(
        contentView: FakeContentView,
        nativeResult: FakeResult,
        params: FakeParams,
    ): FakeResult {
        val calcHook = IslandWidthHooker.CalculateWidthHook()
        val padHook = IslandWidthHooker.PadMaxWidthUnlockHook(FakeResult::class.java)
        val helper = FakeHelper(islandHeight = 102)
        var captured: FakeResult? = null
        calcHook.intercept(
            FakeChain(receiver = contentView) {
                captured = padHook.intercept(
                    FakeChain(receiver = helper, argumentList = listOf(params)) { nativeResult },
                ) as FakeResult
                captured
            },
        )
        return requireNotNull(captured)
    }

    @Test
    fun `charging island is untouched by dynamic limit and unlock length on phone`() {
        installPrefs(dynamicLimit = true, unlockLength = true)
        LyriconDataBridge.currentLyricPackageName = "com.luna.music"

        val chargingView = FakeContentView(activity, chargingData())
        val nativeCharging = FakeResult(806, 367, 367, 197, 0, 647, 313, 262, 251)
        val params = FakeParams(screenWidth = 1200, areaLeft = 450, areaRight = 450, cutoutWidth = 72)

        val actual = runPhonePipeline(chargingView, nativeCharging, params)

        assertSame(nativeCharging, actual)
        assertEquals(806, actual.getBigIslandViewWidth())
        assertEquals(367, actual.getBigIslandLeftWidth())
        assertEquals(367, actual.getBigIslandRightWidth())
        assertEquals(197, actual.getBigIslandX())
        assertFalse(IslandWidthHooker.shouldCustomizeMaxWidth())
        assertNull(IslandDynamicWidthLimiter.calculatingContent)
    }

    @Test
    fun `charging island is untouched by unlock length and dynamic limit on pad`() {
        installPrefs(dynamicLimit = true, unlockLength = true)
        LyriconDataBridge.currentLyricPackageName = "com.luna.music"
        // 平板 2000px 屏宽，右侧图标在 520px
        IslandStatusBarSpaceMonitor.restoreAfterReload(
            listOf(emptyArray<Any>(), intArrayOf(2000, 160, 320, 1, 520, 620, 0)),
        )

        val chargingView = FakeContentView(activity, chargingData(), datePosX = 160)
        val nativeCharging = FakeResult(465, 225, 225, 767, 15, 0, 0, 0, 0)
        val params = FakeParams(screenWidth = 2000, areaLeft = 320, areaRight = 380, cutoutWidth = 0)

        val actual = runPadPipeline(chargingView, nativeCharging, params)

        assertSame(nativeCharging, actual)
        assertEquals(465, actual.getBigIslandViewWidth())
    }

    @Test
    fun `non lyric media app island is untouched by dynamic limit and unlock length`() {
        installPrefs(dynamicLimit = true, unlockLength = true)
        LyriconDataBridge.currentLyricPackageName = "com.luna.music"

        val videoView = FakeContentView(activity, mediaData("tv.danmaku.bili"))
        val nativeResult = FakeResult(806, 367, 367, 197, 0, 647, 313, 262, 251)
        val params = FakeParams(screenWidth = 1200, areaLeft = 450, areaRight = 450, cutoutWidth = 72)

        val actual = runPhonePipeline(videoView, nativeResult, params)

        assertSame(nativeResult, actual)
        assertEquals(806, actual.getBigIslandViewWidth())
    }

    @Test
    fun `lyric media island when not rendering injected content stays native and never unlocks overlong`() {
        // pauseBehavior=0 且已暂停 -> shouldRenderInjectedIsland() == false
        setPlaybackActive(false)
        installPrefs(dynamicLimit = true, unlockLength = true, pauseBehavior = 0)
        LyriconDataBridge.currentLyricPackageName = "com.luna.music"
        assertFalse(IslandTextHookerSupport.shouldRenderInjectedIsland())

        val pausedMusicView = FakeContentView(activity, mediaData("com.luna.music"))
        val nativeResult = FakeResult(806, 367, 367, 197, 0, 647, 313, 262, 251)
        val params = FakeParams(screenWidth = 1200, areaLeft = 450, areaRight = 450, cutoutWidth = 72)

        val actual = runPhonePipeline(pausedMusicView, nativeResult, params)

        // 不解锁成 72 + 2*450 = 972（超长岛），也不误压原生短岛
        assertSame(nativeResult, actual)
        assertEquals(806, actual.getBigIslandViewWidth())
    }

    @Test
    fun `active lyric island still applies dynamic limit and unlock length on phone`() {
        installPrefs(dynamicLimit = true, unlockLength = true)
        LyriconDataBridge.currentLyricPackageName = "com.luna.music"

        val lyricView = FakeContentView(activity, mediaData("com.luna.music"))
        val nativeResult = FakeResult(806, 367, 367, 197, 0, 647, 313, 262, 251)
        val params = FakeParams(screenWidth = 1200, areaLeft = 450, areaRight = 450, cutoutWidth = 72)

        val actual = runPhonePipeline(lyricView, nativeResult, params)

        // 活跃歌词岛仍受动态上限约束：2 * (600 - 361 - 17) = 444px
        assertEquals(444, actual.getBigIslandViewWidth())
        assertEquals(186, actual.getBigIslandLeftWidth())
        assertEquals(186, actual.getBigIslandRightWidth())
        assertEquals(378, actual.getBigIslandX())
        assertEquals(392, actual.getBigIslandViewWidthHasSmallIsland())

        // 关闭动态上限、保留解除长度限制：活跃歌词岛仍可正常解锁宽度（72 + 2 * 450 = 972）
        installPrefs(dynamicLimit = false, unlockLength = true)
        val unlocked = runPhonePipeline(lyricView, nativeResult, params)
        assertEquals(972, unlocked.getBigIslandViewWidth())
        assertEquals(450, unlocked.getBigIslandLeftWidth())
        assertEquals(450, unlocked.getBigIslandRightWidth())
        assertEquals(114, unlocked.getBigIslandX())
    }

    @Test
    fun `preserved injected media island during transient empty lyric package still applies dynamic limit`() {
        installPrefs(dynamicLimit = true, unlockLength = true)
        LyriconDataBridge.currentLyricPackageName = null

        val mediaView = FakeContentView(activity, mediaData("com.luna.music")).apply {
            addView(View(activity).apply {
                tag = IslandProbeUtils.RIGHT_TEST_VIEW_TAG
                visibility = View.VISIBLE
            })
        }
        val nativeResult = FakeResult(806, 367, 367, 197, 0, 647, 313, 262, 251)
        val params = FakeParams(screenWidth = 1200, areaLeft = 450, areaRight = 450, cutoutWidth = 72)

        val preserved = runPhonePipeline(mediaView, nativeResult, params)
        assertEquals(444, preserved.getBigIslandViewWidth())

        // 一旦歌词包名切到其他应用，即使旧视图尚未清理也不再沿用该窗口
        LyriconDataBridge.currentLyricPackageName = "com.apple.android.music"
        val switched = runPhonePipeline(mediaView, nativeResult, params)
        assertSame(nativeResult, switched)
    }

    @Test
    fun `nested charging width calculation inside active lyric calculation stays native and restores outer scope`() {
        installPrefs(dynamicLimit = true, unlockLength = true)
        LyriconDataBridge.currentLyricPackageName = "com.luna.music"

        val lyricView = FakeContentView(activity, mediaData("com.luna.music"))
        val chargingView = FakeContentView(activity, chargingData())
        val nativeResult = FakeResult(806, 367, 367, 197, 0, 647, 313, 262, 251)
        val params = FakeParams(screenWidth = 1200, areaLeft = 450, areaRight = 450, cutoutWidth = 72)
        val calcHook = IslandWidthHooker.CalculateWidthHook()
        val phoneHook = IslandWidthHooker.PhoneMaxWidthUnlockHook(FakeResult::class.java)
        val helper = FakeHelper(islandHeight = 102)

        var innerChargingResult: FakeResult? = null
        var outerLyricResult: FakeResult? = null
        var outerActiveAfterInner = false
        var outerContentAfterInner: View? = null

        calcHook.intercept(
            FakeChain(receiver = lyricView) {
                // 内层重入一次充电岛计算
                calcHook.intercept(
                    FakeChain(receiver = chargingView) {
                        innerChargingResult = phoneHook.intercept(
                            FakeChain(receiver = helper, argumentList = listOf(params)) { nativeResult },
                        ) as FakeResult
                        innerChargingResult
                    },
                )
                outerActiveAfterInner = IslandWidthHooker.lyricWidthCalculationActive
                outerContentAfterInner = IslandDynamicWidthLimiter.calculatingContent
                outerLyricResult = phoneHook.intercept(
                    FakeChain(receiver = helper, argumentList = listOf(params)) { nativeResult },
                ) as FakeResult
                outerLyricResult
            },
        )

        assertSame(nativeResult, innerChargingResult)
        assertTrue(outerActiveAfterInner)
        assertSame(lyricView, outerContentAfterInner)
        val resolvedOuter = requireNotNull(outerLyricResult)
        assertNotEquals(nativeResult.getBigIslandViewWidth(), resolvedOuter.getBigIslandViewWidth())
        assertEquals(444, resolvedOuter.getBigIslandViewWidth())
        assertFalse(IslandWidthHooker.shouldCustomizeMaxWidth())
        assertNull(IslandDynamicWidthLimiter.calculatingContent)
    }
}
