/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.island

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Insets
import android.graphics.Rect
import android.os.Looper
import android.view.DisplayCutout
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.juren233.hyperlyricsenhanced.common.IslandNextLineMode
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.lyric.model.LyricWord
import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.model.Song
import com.juren233.hyperlyricsenhanced.lyric.view.RichLyricLineView
import com.juren233.hyperlyricsenhanced.lyric.view.SpaceGateRichLyricLineView
import com.juren233.hyperlyricsenhanced.root.HookEntry
import com.juren233.hyperlyricsenhanced.root.LyriconDataBridge
import com.juren233.hyperlyricsenhanced.root.island.view.MaxWidthFrameLayout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDisplay
import sun.misc.Unsafe
import java.lang.reflect.Proxy
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [37], qualifiers = "w890dp-h400dp-land-480dpi")
class IslandGaplessSeamWidthIntegrationTest {

    private lateinit var activity: Activity
    private lateinit var miuiResources: SyntheticMiuiResources
    private lateinit var hostContext: Context

    // MIUI 计算结果 & 参数桩（与 IslandDynamicLimitProfile / PhoneHelper 反射契约一致）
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
    class FakeParams(private val screenWidth: Int) {
        fun getScreenWidth(): Int = screenWidth
    }

    @Suppress("unused")
    class FakeHelper(private val islandHeight: Int) {
        fun getIslandViewHeight(): Int = islandHeight
    }

    @Suppress("DEPRECATION")
    private class SyntheticMiuiResources(base: Resources) : Resources(base.assets, base.displayMetrics, base.configuration) {
        private val nameToId = HashMap<String, Int>()
        private val idToName = HashMap<Int, String>()
        private var nextId = 0x7f0a0100

        fun idFor(name: String): Int = nameToId.getOrPut(name) {
            val id = nextId++
            idToName[id] = name
            id
        }

        @Deprecated("Overrides Resources.getIdentifier")
        override fun getIdentifier(name: String?, defType: String?, defPackage: String?): Int {
            if (defType == "id" && (defPackage == "miui.systemui.plugin" || defPackage == "com.android.systemui") && name != null) {
                return nameToId[name] ?: 0
            }
            return super.getIdentifier(name, defType, defPackage)
        }

        override fun getResourceEntryName(resid: Int): String =
            idToName[resid] ?: super.getResourceEntryName(resid)
    }

    private class HostViews(
        val contentView: FrameLayout,
        val bigContainer: LinearLayout,
        val areaLeft: FrameLayout,
        val areaCutout: View,
        val areaRight: FrameLayout,
        val leftModule: FrameLayout,
        val rightModule: FrameLayout,
    )

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        // 横屏无顶部挖孔：density=3f，宽 2670（接近 Xiaomi 15 横屏），display.cutout 默认为空。
        val baseResources = activity.resources
        baseResources.displayMetrics.density = 3f
        baseResources.displayMetrics.widthPixels = 2670
        baseResources.displayMetrics.heightPixels = 1200
        baseResources.configuration.orientation = Configuration.ORIENTATION_LANDSCAPE
        miuiResources = SyntheticMiuiResources(baseResources)
        hostContext = object : ContextWrapper(activity) {
            override fun getResources(): Resources = miuiResources
        }
        IslandSlotRuntimeConfig.invalidate()
        IslandRuntimePreferenceOverrides.clear()
    }

    @After
    fun tearDown() {
        setHookEntry(null)
        IslandDynamicWidthLimiter.calculatingContent = null
        IslandWidthHooker.lyricWidthCalculationActive = false
        IslandSlotContentAssembler.invalidate()
        IslandRuntimePreferenceOverrides.clear()
        LyriconDataBridge.clearState()
    }

    private fun buildHostTree(showAlbum: Boolean = false, showRhythm: Boolean = false): HostViews {
        val oneDp = 3
        val contentView = FrameLayout(hostContext)
        val bigContainer = LinearLayout(hostContext).apply {
            id = miuiResources.idFor("big_container")
            orientation = LinearLayout.HORIZONTAL
        }
        val areaLeft = FrameLayout(hostContext).apply {
            id = miuiResources.idFor("area_left")
            setPaddingRelative(0, 0, oneDp, 0)
        }
        val areaCutout = View(hostContext).apply {
            id = miuiResources.idFor("area_cutout")
            visibility = View.VISIBLE
        }
        val areaRight = FrameLayout(hostContext).apply {
            id = miuiResources.idFor("area_right")
            setPaddingRelative(oneDp, 0, 0, 0)
        }

        fun buildModule(moduleName: String, gravity: Int, iconStart: Boolean, iconVisible: Boolean): FrameLayout {
            val module = FrameLayout(hostContext).apply {
                id = miuiResources.idFor(moduleName)
            }
            val icon = View(hostContext).apply {
                id = miuiResources.idFor("island_container_module_icon")
                visibility = if (iconVisible) View.VISIBLE else View.GONE
            }
            val textContainer = FrameLayout(hostContext).apply {
                id = miuiResources.idFor("island_container_module_text")
            }
            val iconReservePx = if (iconVisible) 90 else 0
            val textLp = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ).apply {
                if (iconStart) marginStart = iconReservePx else marginEnd = iconReservePx
            }
            val iconLp = FrameLayout.LayoutParams(
                90,
                FrameLayout.LayoutParams.MATCH_PARENT,
            ).apply {
                this.gravity = if (iconStart) Gravity.START else Gravity.END
            }
            module.addView(icon, iconLp)
            module.addView(textContainer, textLp)
            return module
        }

        val leftModule = buildModule(
            IslandProbeUtils.LEFT_PARENT_NAME,
            Gravity.START or Gravity.CENTER_VERTICAL,
            iconStart = true,
            iconVisible = showAlbum,
        )
        val rightModule = buildModule(
            IslandProbeUtils.RIGHT_PARENT_NAME,
            Gravity.END or Gravity.CENTER_VERTICAL,
            iconStart = false,
            iconVisible = showRhythm,
        )
        areaLeft.addView(leftModule, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
            Gravity.START or Gravity.CENTER_VERTICAL,
        ))
        // 原生 image_text_2 默认 gravity = END|CENTER_VERTICAL
        areaRight.addView(rightModule, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
            Gravity.END or Gravity.CENTER_VERTICAL,
        ))

        bigContainer.addView(areaLeft, LinearLayout.LayoutParams(0, 108, 1f))
        bigContainer.addView(areaCutout, LinearLayout.LayoutParams(61, 108))
        bigContainer.addView(areaRight, LinearLayout.LayoutParams(0, 108, 1f))
        contentView.addView(bigContainer, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.WRAP_CONTENT,
            108,
        ))
        activity.setContentView(contentView)
        // 给根容器全屏可用宽度，模拟 DynamicIslandContentView（MATCH_PARENT = screenWidth）
        contentView.measure(
            View.MeasureSpec.makeMeasureSpec(2670, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(108, View.MeasureSpec.EXACTLY),
        )
        contentView.layout(0, 0, 2670, 108)
        return HostViews(contentView, bigContainer, areaLeft, areaCutout, areaRight, leftModule, rightModule)
    }

    private fun installHookEntryWithPrefs(prefs: SharedPreferences) {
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

    private fun preferences(
        dynamicWidth: Boolean,
        dynamicLimit: Boolean = false,
        sideLengthDp: Int = 100,
        showAlbum: Boolean = false,
        showRhythm: Boolean = false,
        shortLyricSongInfo: Boolean = false,
        nextLineOnRight: Boolean = false,
        lyricMode: Int = RootConstants.HOOK_LYRIC_MODE_FULL_ISLAND,
    ): SharedPreferences {
        val values = mutableMapOf<String, Any>(
            RootConstants.KEY_HOOK_ENABLE_HYPER_ISLAND to true,
            RootConstants.KEY_HOOK_LYRIC_MODE to lyricMode,
            RootConstants.KEY_HOOK_LYRIC_MODE_LANDSCAPE to RootConstants.HOOK_LYRIC_MODE_FOLLOW_PORTRAIT,
            RootConstants.KEY_HOOK_ISLAND_DYNAMIC_WIDTH to dynamicWidth,
            RootConstants.KEY_HOOK_ISLAND_DYNAMIC_LIMIT to dynamicLimit,
            RootConstants.KEY_HOOK_ISLAND_SIDE_LENGTH to sideLengthDp,
            RootConstants.KEY_HOOK_ISLAND_LEFT_ALBUM to showAlbum,
            RootConstants.KEY_HOOK_ISLAND_RIGHT_ICON to showRhythm,
            RootConstants.KEY_HOOK_ISLAND_SHORT_LYRIC_SONG_INFO to shortLyricSongInfo,
            RootConstants.KEY_HOOK_ISLAND_LEFT_PADDING_LEFT to 0,
            RootConstants.KEY_HOOK_ISLAND_LEFT_PADDING_RIGHT to 0,
            RootConstants.KEY_HOOK_ISLAND_RIGHT_PADDING_LEFT to 0,
            RootConstants.KEY_HOOK_ISLAND_RIGHT_PADDING_RIGHT to 0,
            RootConstants.KEY_HOOK_ANIM_ENABLE to false,
        )
        if (nextLineOnRight) {
            values[RootConstants.KEY_HOOK_NEXT_LYRIC_LINE] = true
            values[RootConstants.KEY_HOOK_ISLAND_FULL_NEXT_LINE_POSITION] = IslandNextLineMode.RIGHT
        }
        return Proxy.newProxyInstance(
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
    }

    private fun runCalculationPass(
        views: HostViews,
        prefs: SharedPreferences,
        cutoutWidth: Int = 61,
        screenWidth: Int = 2670,
        cappedTotalWidth: Int? = null,
    ): FakeResult {
        val config = IslandSlotRuntimeConfig.from(prefs)
        IslandLyricTextInjector.injectSlots(views.contentView, reconfigureExisting = false)
        IslandLyricTextInjector.refreshCurrentContent(views.contentView)
        // 模拟原生在当前槽位宽度下的初始测量（去间隙同步前），避免空 LinearLayout 默认 measuredWidth=3。
        if (views.areaLeft.measuredWidth <= 10 || views.areaRight.measuredWidth <= 10) {
            val wSpec = View.MeasureSpec.makeMeasureSpec(screenWidth, View.MeasureSpec.AT_MOST)
            val hSpec = View.MeasureSpec.makeMeasureSpec(108, View.MeasureSpec.EXACTLY)
            views.areaLeft.measure(wSpec, hSpec)
            views.areaRight.measure(wSpec, hSpec)
        }
        IslandGaplessSeam.sync(views.contentView, config)
        IslandViewHelper.forceLayoutIslandAreasIfDynamicWidth(views.contentView)

        val measuredLeft = views.areaLeft.measuredWidth
        val measuredRight = views.areaRight.measuredWidth
        val maxSide = maxOf(measuredLeft, measuredRight)
        val rawWidth = cutoutWidth + 2 * maxSide
        val nativeResult = if (cappedTotalWidth != null && cappedTotalWidth < rawWidth) {
            val side = (cappedTotalWidth - cutoutWidth) / 2
            FakeResult(cappedTotalWidth, side, side, (screenWidth - cappedTotalWidth) / 2, 0, 0, 0, 0, 0)
        } else {
            FakeResult(rawWidth, maxSide, maxSide, (screenWidth - rawWidth) / 2, 0, 0, 0, 0, 0)
        }

        IslandDynamicWidthLimiter.calculatingContent = views.contentView
        IslandWidthHooker.lyricWidthCalculationActive = true
        return try {
            IslandFullIslandDynamicWidth.apply(
                nativeResult,
                FakeParams(screenWidth),
                FakeHelper(108),
                pad = false,
            ) as FakeResult
        } finally {
            IslandWidthHooker.lyricWidthCalculationActive = false
            IslandDynamicWidthLimiter.calculatingContent = null
        }
    }

    private fun layoutHostAtResult(views: HostViews, result: FakeResult) {
        views.bigContainer.layoutParams = views.bigContainer.layoutParams.apply {
            width = result.getBigIslandViewWidth()
        }
        views.contentView.measure(
            View.MeasureSpec.makeMeasureSpec(2670, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(108, View.MeasureSpec.EXACTLY),
        )
        views.contentView.layout(0, 0, 2670, 108)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
    }

    private fun xInContainer(view: View, container: ViewGroup): Int {
        var x = view.left
        var parent = view.parent
        while (parent is View && parent !== container) {
            x += parent.left
            parent = parent.parent
        }
        return x
    }

    @Test
    fun `disabled dynamic width with fixed side length and gapless removes fallback cutout and meets at center`() {
        val prefs = preferences(dynamicWidth = false, dynamicLimit = false, sideLengthDp = 100)
        installHookEntryWithPrefs(prefs)
        val longLine = RichLyricLine(
            begin = 0,
            end = 5_000,
            text = "This is a very long landscape full island lyric sentence that scrolls continuously across both slots",
            words = listOf(LyricWord(begin = 0, end = 5_000, text = "This is a very long landscape full island lyric sentence that scrolls continuously across both slots")),
        )
        LyriconDataBridge.updateSong(Song(name = "Song", artist = "Artist", lyrics = listOf(longLine)))
        LyriconDataBridge.updatePosition(1_000)

        val views = buildHostTree()
        val result = runCalculationPass(views, prefs, cutoutWidth = 61)
        layoutHostAtResult(views, result)

        val leftView = views.contentView.findViewWithTag<SpaceGateRichLyricLineView>(IslandProbeUtils.LEFT_TEST_VIEW_TAG)
        val rightView = views.contentView.findViewWithTag<SpaceGateRichLyricLineView>(IslandProbeUtils.RIGHT_TEST_VIEW_TAG)
        assertNotNull(leftView)
        assertNotNull(rightView)
        assertFalse(leftView.seamOcclusion)
        assertEquals(View.GONE, views.areaCutout.visibility)

        // 单侧 100dp * 3 = 300px，横屏去间隙总宽应为 600px（不含 61px 保底挖孔宽），两槽各 300px。
        assertEquals(600, result.getBigIslandViewWidth())
        assertEquals(300, result.getBigIslandLeftWidth())
        assertEquals(300, result.getBigIslandRightWidth())
        assertEquals(300, leftView.width)
        assertEquals(300, rightView.width)

        // 两槽在 big_container 中线处严丝合缝，不能裂出黑缝
        val leftSlotRightEdge = xInContainer(leftView, views.bigContainer) + leftView.width
        val rightSlotLeftEdge = xInContainer(rightView, views.bigContainer)
        assertEquals(300, leftSlotRightEdge)
        assertEquals(leftSlotRightEdge, rightSlotLeftEdge)
    }

    @Test
    fun `dynamic width with fixed side length caps long lyric at maxWidthPx without left center crack`() {
        val prefs = preferences(dynamicWidth = true, dynamicLimit = false, sideLengthDp = 100)
        installHookEntryWithPrefs(prefs)
        val longLine = RichLyricLine(
            begin = 0,
            end = 5_000,
            text = "A very long lyric line that exceeds the 600px manual width and hits the side cap",
        )
        LyriconDataBridge.updateSong(Song(name = "Song", artist = "Artist", lyrics = listOf(longLine)))
        LyriconDataBridge.updatePosition(1_000)

        val views = buildHostTree()
        val result = runCalculationPass(views, prefs, cutoutWidth = 61)
        layoutHostAtResult(views, result)

        val leftWrapper = views.contentView.findViewWithTag<MaxWidthFrameLayout>(IslandProbeUtils.LEFT_TEST_WRAPPER_TAG)
        val leftView = views.contentView.findViewWithTag<SpaceGateRichLyricLineView>(IslandProbeUtils.LEFT_TEST_VIEW_TAG)
        val rightView = views.contentView.findViewWithTag<SpaceGateRichLyricLineView>(IslandProbeUtils.RIGHT_TEST_VIEW_TAG)
        assertEquals(300, leftWrapper.maxWidthPx)

        // 第 5 点：即使开启了动态长度，手动单侧 300px 触顶时也不能把左区撑成 330px 导致中线左侧裂 30px 缝
        assertEquals(600, result.getBigIslandViewWidth())
        assertEquals(300, result.getBigIslandLeftWidth())
        assertEquals(300, result.getBigIslandRightWidth())
        assertEquals(300, views.areaLeft.width)
        assertEquals(300, views.areaRight.width)

        val leftSlotRightEdge = xInContainer(leftView, views.bigContainer) + leftView.width
        val rightSlotLeftEdge = xInContainer(rightView, views.bigContainer)
        assertEquals(300, leftSlotRightEdge)
        assertEquals(leftSlotRightEdge, rightSlotLeftEdge)
    }

    @Test
    fun `disabled dynamic width with album and rhythm icons keeps exact side length and meets at center`() {
        val prefs = preferences(
            dynamicWidth = false,
            dynamicLimit = false,
            sideLengthDp = 120,
            showAlbum = true,
            showRhythm = true,
        )
        installHookEntryWithPrefs(prefs)
        val longLine = RichLyricLine(
            begin = 0,
            end = 5_000,
            text = "Continuous lyric across left and right slots with album cover and rhythm icon visible",
        )
        LyriconDataBridge.updateSong(Song(name = "Song", artist = "Artist", lyrics = listOf(longLine)))
        LyriconDataBridge.updatePosition(1_000)

        val views = buildHostTree(showAlbum = true, showRhythm = true)
        val result = runCalculationPass(views, prefs, cutoutWidth = 61)
        layoutHostAtResult(views, result)

        val leftWrapper = views.contentView.findViewWithTag<MaxWidthFrameLayout>(IslandProbeUtils.LEFT_TEST_WRAPPER_TAG)
        val rightWrapper = views.contentView.findViewWithTag<MaxWidthFrameLayout>(IslandProbeUtils.RIGHT_TEST_WRAPPER_TAG)
        val leftView = views.contentView.findViewWithTag<SpaceGateRichLyricLineView>(IslandProbeUtils.LEFT_TEST_VIEW_TAG)
        val rightView = views.contentView.findViewWithTag<SpaceGateRichLyricLineView>(IslandProbeUtils.RIGHT_TEST_VIEW_TAG)
        // 120dp * 3 = 360px 单侧总预算；图标各自预留 90px，文字包装层各 270px，总岛宽 720px（不含 61px 保底宽）
        assertEquals(270, leftWrapper.maxWidthPx)
        assertEquals(270, rightWrapper.maxWidthPx)
        assertEquals(720, result.getBigIslandViewWidth())
        assertEquals(360, result.getBigIslandLeftWidth())
        assertEquals(360, result.getBigIslandRightWidth())

        val leftSlotRightEdge = xInContainer(leftView, views.bigContainer) + leftView.width
        val rightSlotLeftEdge = xInContainer(rightView, views.bigContainer)
        assertEquals(360, leftSlotRightEdge)
        assertEquals(leftSlotRightEdge, rightSlotLeftEdge)
    }

    @Test
    fun `disabled dynamic width with automatic limit and odd or even cutout strips middle gap`() {
        val prefs = preferences(dynamicWidth = false, dynamicLimit = true)
        installHookEntryWithPrefs(prefs)
        val longLine = RichLyricLine(
            begin = 0,
            end = 5_000,
            text = "Automatic limit landscape continuous lyric without dynamic width",
        )
        LyriconDataBridge.updateSong(Song(name = "Song", artist = "Artist", lyrics = listOf(longLine)))
        LyriconDataBridge.updatePosition(1_000)

        val views = buildHostTree()
        // 奇数 61px 保底挖孔（动态上限截断到 1923 = 931 + 931 + 61）
        val oddResult = runCalculationPass(views, prefs, cutoutWidth = 61, cappedTotalWidth = 1923)
        layoutHostAtResult(views, oddResult)
        assertEquals(1922, oddResult.getBigIslandViewWidth())
        assertEquals(961, oddResult.getBigIslandLeftWidth())
        assertEquals(961, oddResult.getBigIslandRightWidth())

        val leftView = views.contentView.findViewWithTag<SpaceGateRichLyricLineView>(IslandProbeUtils.LEFT_TEST_VIEW_TAG)
        val rightView = views.contentView.findViewWithTag<SpaceGateRichLyricLineView>(IslandProbeUtils.RIGHT_TEST_VIEW_TAG)
        assertEquals(961, xInContainer(leftView, views.bigContainer) + leftView.width)
        assertEquals(961, xInContainer(rightView, views.bigContainer))

        // 偶数 60px 保底挖孔（动态上限截断到 1920 = 930 + 930 + 60）
        val evenResult = runCalculationPass(views, prefs, cutoutWidth = 60, cappedTotalWidth = 1920)
        layoutHostAtResult(views, evenResult)
        assertEquals(1920, evenResult.getBigIslandViewWidth())
        assertEquals(960, evenResult.getBigIslandLeftWidth())
        assertEquals(960, evenResult.getBigIslandRightWidth())
        assertEquals(960, xInContainer(leftView, views.bigContainer) + leftView.width)
        assertEquals(960, xInContainer(rightView, views.bigContainer))
    }

    @Test
    fun `next line on right with gapless strips fallback cutout regardless of dynamic width`() {
        val line = RichLyricLine(begin = 0, end = 5_000, text = "Current line")
        val next = RichLyricLine(begin = 5_000, end = 9_000, text = "Next line")
        LyriconDataBridge.updateSong(Song(name = "Song", artist = "Artist", lyrics = listOf(line, next)))
        LyriconDataBridge.updatePosition(1_000)

        for (dynamicWidth in listOf(false, true)) {
            val prefs = preferences(
                dynamicWidth = dynamicWidth,
                dynamicLimit = false,
                sideLengthDp = 100,
                nextLineOnRight = true,
            )
            installHookEntryWithPrefs(prefs)
            IslandSlotRuntimeConfig.invalidate()
            IslandSlotContentAssembler.invalidate()
            val views = buildHostTree()
            val result = runCalculationPass(views, prefs, cutoutWidth = 61)
            layoutHostAtResult(views, result)
            assertEquals(600, result.getBigIslandViewWidth())
            assertEquals(300, result.getBigIslandLeftWidth())
            assertEquals(300, result.getBigIslandRightWidth())
            val leftView = views.contentView.findViewWithTag<SpaceGateRichLyricLineView>(IslandProbeUtils.LEFT_TEST_VIEW_TAG)
            val rightView = views.contentView.findViewWithTag<SpaceGateRichLyricLineView>(IslandProbeUtils.RIGHT_TEST_VIEW_TAG)
            assertEquals(300, xInContainer(leftView, views.bigContainer) + leftView.width)
            assertEquals(300, xInContainer(rightView, views.bigContainer))
        }
    }

    @Test
    fun `dynamic width with fixed side length still shrinks short lyric below cap`() {
        val prefs = preferences(dynamicWidth = true, dynamicLimit = false, sideLengthDp = 120)
        installHookEntryWithPrefs(prefs)
        val shortLine = RichLyricLine(begin = 0, end = 5_000, text = "Hello")
        LyriconDataBridge.updateSong(Song(name = "Song", artist = "Artist", lyrics = listOf(shortLine)))
        LyriconDataBridge.updatePosition(1_000)

        val views = buildHostTree()
        val result = runCalculationPass(views, prefs, cutoutWidth = 61)
        layoutHostAtResult(views, result)

        assertTrue(result.getBigIslandViewWidth() < 720)
        assertEquals(result.getBigIslandLeftWidth() * 2, result.getBigIslandViewWidth())
        val leftView = views.contentView.findViewWithTag<SpaceGateRichLyricLineView>(IslandProbeUtils.LEFT_TEST_VIEW_TAG)
        val rightView = views.contentView.findViewWithTag<SpaceGateRichLyricLineView>(IslandProbeUtils.RIGHT_TEST_VIEW_TAG)
        assertFalse(leftView.seamOcclusion)
        assertEquals(
            result.getBigIslandLeftWidth(),
            xInContainer(leftView, views.bigContainer) + leftView.width,
        )
        assertEquals(
            xInContainer(leftView, views.bigContainer) + leftView.width,
            xInContainer(rightView, views.bigContainer),
        )
    }

    @Test
    fun `top cutout, independent slots, and non full island modes stay untouched`() {
        // 1) 顶部有挖孔（如竖屏）：关闭动态长度时保留挖孔宽
        val display = checkNotNull(viewsDisplay())
        shadowOf(display).setDisplayCutout(
            DisplayCutout(
                Insets.of(0, 80, 0, 0),
                Rect(),
                Rect(560, 0, 640, 80),
                Rect(),
                Rect(),
            ),
        )
        try {
            val prefs = preferences(dynamicWidth = false, dynamicLimit = false, sideLengthDp = 100)
            installHookEntryWithPrefs(prefs)
            LyriconDataBridge.updateSong(Song(name = "Song", artist = "Artist", lyrics = listOf(
                RichLyricLine(begin = 0, end = 5_000, text = "Portrait cutout lyric"),
            )))
            LyriconDataBridge.updatePosition(1_000)

            val topCutoutViews = buildHostTree()
            val topCutoutResult = runCalculationPass(topCutoutViews, prefs, cutoutWidth = 80)
            val leftView = topCutoutViews.contentView.findViewWithTag<SpaceGateRichLyricLineView>(IslandProbeUtils.LEFT_TEST_VIEW_TAG)
            assertTrue(leftView.seamOcclusion)
            assertEquals(View.VISIBLE, topCutoutViews.areaCutout.visibility)
            // 非去间隙保留 area_left/area_right 各 1dp (3px) 原生内边距：80 + 2 * (300 + 3) = 686
            assertEquals(686, topCutoutResult.getBigIslandViewWidth())
        } finally {
            shadowOf(display).setDisplayCutout(null)
        }

        // 2) 横屏全岛独立槽（如前奏标题）：保留 61px 挖孔宽与原生内边距
        val prefsIndependent = preferences(dynamicWidth = false, dynamicLimit = false, sideLengthDp = 100)
        installHookEntryWithPrefs(prefsIndependent)
        IslandSlotRuntimeConfig.invalidate()
        IslandSlotContentAssembler.invalidate()
        LyriconDataBridge.updateSong(Song(name = "Song", artist = "Artist", lyrics = listOf(
            RichLyricLine(begin = 5_000, end = 9_000, text = "First lyric"),
        )))
        LyriconDataBridge.updatePosition(1_000)
        val independentViews = buildHostTree()
        val independentResult = runCalculationPass(independentViews, prefsIndependent, cutoutWidth = 61)
        val leftInd = independentViews.contentView.findViewWithTag<SpaceGateRichLyricLineView>(IslandProbeUtils.LEFT_TEST_VIEW_TAG)
        assertTrue(leftInd.seamOcclusion)
        assertEquals(View.VISIBLE, independentViews.areaCutout.visibility)
        assertEquals(667, independentResult.getBigIslandViewWidth())

        // 3) 对半分离与单侧模式：不进入全岛去间隙处理
        for (mode in listOf(RootConstants.HOOK_LYRIC_MODE_SEPARATED, RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE)) {
            val modePrefs = preferences(
                dynamicWidth = false,
                dynamicLimit = false,
                sideLengthDp = 100,
                lyricMode = mode,
            )
            installHookEntryWithPrefs(modePrefs)
            IslandSlotRuntimeConfig.invalidate()
            IslandSlotContentAssembler.invalidate()
            LyriconDataBridge.updateSong(Song(name = "Song", artist = "Artist", lyrics = listOf(
                RichLyricLine(begin = 0, end = 5_000, text = "Separated or single side lyric"),
            )))
            LyriconDataBridge.updatePosition(1_000)
            val modeViews = buildHostTree()
            val modeResult = runCalculationPass(modeViews, modePrefs, cutoutWidth = 61)
            assertTrue(modeViews.contentView.findViewWithTag<View>(IslandProbeUtils.RIGHT_TEST_VIEW_TAG) is RichLyricLineView)
            assertEquals(View.VISIBLE, modeViews.areaCutout.visibility)
            assertEquals(667, modeResult.getBigIslandViewWidth())
        }
    }

    @Test
    fun `gapless transition between intro title and lyric updates area_cutout and seam state even with dynamic width off`() {
        val prefs = preferences(dynamicWidth = false, dynamicLimit = false, sideLengthDp = 100)
        installHookEntryWithPrefs(prefs)
        LyriconDataBridge.updateSong(Song(name = "Song", artist = "Artist", lyrics = listOf(
            RichLyricLine(begin = 5_000, end = 9_000, text = "Continuous lyric after intro"),
        )))
        LyriconDataBridge.updatePosition(1_000)

        val views = buildHostTree()
        val introResult = runCalculationPass(views, prefs, cutoutWidth = 61)
        assertEquals(667, introResult.getBigIslandViewWidth())
        assertFalse(IslandGaplessSeam.isActive(views.contentView))
        assertEquals(View.VISIBLE, views.areaCutout.visibility)

        // 进入正式歌词后（关闭动态长度），refreshCurrentContent 内 syncFromSlot 即触发状态翻转并同步视图
        LyriconDataBridge.updatePosition(5_000)
        val before = IslandGaplessSeam.isActive(views.contentView)
        IslandLyricTextInjector.refreshCurrentContent(views.contentView)
        val after = IslandGaplessSeam.isActive(views.contentView)
        assertFalse(before)
        assertTrue(after)
        assertEquals(View.GONE, views.areaCutout.visibility)

        val lyricResult = runCalculationPass(views, prefs, cutoutWidth = 61)
        layoutHostAtResult(views, lyricResult)
        assertEquals(600, lyricResult.getBigIslandViewWidth())
        val leftView = views.contentView.findViewWithTag<SpaceGateRichLyricLineView>(IslandProbeUtils.LEFT_TEST_VIEW_TAG)
        val rightView = views.contentView.findViewWithTag<SpaceGateRichLyricLineView>(IslandProbeUtils.RIGHT_TEST_VIEW_TAG)
        assertEquals(300, xInContainer(leftView, views.bigContainer) + leftView.width)
        assertEquals(300, xInContainer(rightView, views.bigContainer))
    }

    private fun viewsDisplay() = ShadowDisplay.getDefaultDisplay()
}
