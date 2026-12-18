/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.island

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.content.res.Resources
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import com.juren233.hyperlyricsenhanced.common.IslandNextLineMode
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.lyric.model.LyricWord
import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.model.Song
import com.juren233.hyperlyricsenhanced.lyric.view.RichLyricLineView
import com.juren233.hyperlyricsenhanced.lyric.view.SpaceGateRichLyricLineView
import com.juren233.hyperlyricsenhanced.online.OnlineTranslationSourcePreferences
import com.juren233.hyperlyricsenhanced.root.HookEntry
import com.juren233.hyperlyricsenhanced.root.LyriconDataBridge
import com.juren233.hyperlyricsenhanced.root.island.renderer.BaseIslandRenderer
import org.junit.After
import org.junit.Assert.assertEquals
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
import sun.misc.Unsafe
import java.lang.reflect.Proxy
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [37])
class IslandTranslationPresentationTest {

    private val testPlayerPackage = OnlineTranslationSourcePreferences.QQ_MUSIC_PACKAGE
    private lateinit var activity: Activity
    private lateinit var miuiResources: SyntheticMiuiResources
    private lateinit var hostContext: Context

    @Suppress("DEPRECATION")
    private class SyntheticMiuiResources(base: Resources) :
        Resources(base.assets, base.displayMetrics, base.configuration) {
        private val nameToId = HashMap<String, Int>()
        private val idToName = HashMap<Int, String>()
        private var nextId = 0x7f0b0100

        fun idFor(name: String): Int = nameToId.getOrPut(name) {
            val id = nextId++
            idToName[id] = name
            id
        }

        @Deprecated("Overrides Resources.getIdentifier")
        override fun getIdentifier(name: String?, defType: String?, defPackage: String?): Int {
            if (defType == "id" &&
                (defPackage == "miui.systemui.plugin" || defPackage == "com.android.systemui") &&
                name != null
            ) {
                return nameToId[name] ?: 0
            }
            return super.getIdentifier(name, defType, defPackage)
        }

        override fun getResourceEntryName(resid: Int): String =
            idToName[resid] ?: super.getResourceEntryName(resid)
    }

    private class HostViews(
        val contentView: FrameLayout,
        val rightModule: FrameLayout,
    )

    @Before
    fun setUp() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))

        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        activity.resources.displayMetrics.density = 3f
        activity.resources.displayMetrics.widthPixels = 1200
        activity.resources.displayMetrics.heightPixels = 2670
        miuiResources = SyntheticMiuiResources(activity.resources)
        hostContext = object : ContextWrapper(activity) {
            override fun getResources(): Resources = miuiResources
        }
        IslandSlotRuntimeConfig.invalidate()
        IslandRuntimePreferenceOverrides.clear()
        LyriconDataBridge.clearState()
    }

    @After
    fun tearDown() {
        BaseIslandRenderer.clearAllViews()
        idle(50)
        setHookEntry(null)
        IslandSlotContentAssembler.invalidate()
        IslandMinimalCoverTransition.cancel()
        IslandRuntimePreferenceOverrides.clear()
        IslandSlotRuntimeConfig.invalidate()
        LyriconDataBridge.clearState()
        IslandViewRegistry.releaseForReload()
        IslandLyricTextInjector.removeOwnedWrappersForReload()
    }

    private fun idle(ms: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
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

    private fun mutablePreferences(
        lyricMode: Int = RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE,
        leftMode: Int = 6,
        rightMode: Int = 7,
        swapTranslation: Boolean = false,
        translationOnly: Boolean = false,
        translationDisplayMode: Int = RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_TRANSLATION,
        translationFallback: Boolean = false,
        nextLyricLine: Boolean = true,
        nextLineOnRight: Boolean = false,
        shortLyricSongInfo: Boolean = false,
        interludeMinimalDisplay: Boolean = true,
        animationEnabled: Boolean = false,
        sideLengthDp: Int = 140,
    ): Pair<MutableMap<String, Any>, SharedPreferences> {
        val values = mutableMapOf<String, Any>(
            RootConstants.KEY_HOOK_ENABLE_HYPER_ISLAND to true,
            RootConstants.KEY_HOOK_LYRIC_MODE to lyricMode,
            RootConstants.KEY_HOOK_LYRIC_MODE_LANDSCAPE to RootConstants.HOOK_LYRIC_MODE_FOLLOW_PORTRAIT,
            RootConstants.KEY_HOOK_ISLAND_CONTENT_LEFT to leftMode,
            RootConstants.KEY_HOOK_ISLAND_CONTENT_RIGHT to rightMode,
            RootConstants.KEY_HOOK_ISLAND_SIDE_LENGTH to sideLengthDp,
            RootConstants.KEY_HOOK_ISLAND_DYNAMIC_LIMIT to false,
            RootConstants.KEY_HOOK_ISLAND_DYNAMIC_WIDTH to false,
            RootConstants.KEY_HOOK_ISLAND_LEFT_ALBUM to false,
            RootConstants.KEY_HOOK_ISLAND_RIGHT_ICON to false,
            RootConstants.KEY_HOOK_ISLAND_SHORT_LYRIC_SONG_INFO to shortLyricSongInfo,
            RootConstants.KEY_HOOK_ISLAND_INTERLUDE_MINIMAL_DISPLAY to interludeMinimalDisplay,
            RootConstants.KEY_HOOK_ISLAND_INTERLUDE_MINIMAL_RIGHT to RootConstants.ISLAND_INTERLUDE_MINIMAL_RIGHT_DOTS,
            RootConstants.KEY_HOOK_SWAP_TRANSLATION to swapTranslation,
            RootConstants.KEY_HOOK_TRANSLATION_ONLY to translationOnly,
            RootConstants.KEY_HOOK_TRANSLATION_DISPLAY to translationDisplayMode,
            RootConstants.KEY_HOOK_TRANSLATION_FALLBACK to translationFallback,
            RootConstants.KEY_HOOK_NEXT_LYRIC_LINE to nextLyricLine,
            RootConstants.KEY_HOOK_ISLAND_FULL_NEXT_LINE_POSITION to if (nextLineOnRight) {
                IslandNextLineMode.RIGHT
            } else {
                IslandNextLineMode.SECOND_LINE
            },
            RootConstants.KEY_HOOK_ANIM_ENABLE to animationEnabled,
            RootConstants.KEY_HOOK_REMOVE_CJK_LYRIC_SPACES to false,
            RootConstants.KEY_HOOK_SIMPLIFY_TRADITIONAL_LYRICS to false,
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
                "getLong" -> (values[args!![0] as String] as? Long) ?: args[1]
                "getString" -> (values[args!![0] as String] as? String) ?: args[1]
                "getStringSet" -> args!![1]
                "edit" -> error("Test prefs read-only")
                else -> null
            }
        } as SharedPreferences
        return values to prefs
    }

    private fun buildHostTree(): HostViews {
        val contentView = FrameLayout(hostContext)
        val bigContainer = LinearLayout(hostContext).apply {
            id = miuiResources.idFor("big_container")
            orientation = LinearLayout.HORIZONTAL
        }
        val areaLeft = FrameLayout(hostContext).apply {
            id = miuiResources.idFor("area_left")
        }
        val areaCutout = View(hostContext).apply {
            id = miuiResources.idFor("area_cutout")
            visibility = View.VISIBLE
        }
        val areaRight = FrameLayout(hostContext).apply {
            id = miuiResources.idFor("area_right")
        }

        fun buildModule(moduleName: String): FrameLayout {
            val module = FrameLayout(hostContext).apply {
                id = miuiResources.idFor(moduleName)
            }
            val icon = View(hostContext).apply {
                id = miuiResources.idFor("island_container_module_icon")
                visibility = View.GONE
            }
            val textContainer = FrameLayout(hostContext).apply {
                id = miuiResources.idFor("island_container_module_text")
            }
            module.addView(icon, FrameLayout.LayoutParams(90, FrameLayout.LayoutParams.MATCH_PARENT))
            module.addView(
                textContainer,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
            return module
        }

        val leftModule = buildModule(IslandProbeUtils.LEFT_PARENT_NAME)
        val rightModule = buildModule(IslandProbeUtils.RIGHT_PARENT_NAME)
        areaLeft.addView(
            leftModule,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.START or Gravity.CENTER_VERTICAL,
            ),
        )
        areaRight.addView(
            rightModule,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.END or Gravity.CENTER_VERTICAL,
            ),
        )

        bigContainer.addView(areaLeft, LinearLayout.LayoutParams(0, 108, 1f))
        bigContainer.addView(areaCutout, LinearLayout.LayoutParams(61, 108))
        bigContainer.addView(areaRight, LinearLayout.LayoutParams(0, 108, 1f))
        contentView.addView(bigContainer, FrameLayout.LayoutParams(1200, 108))
        activity.setContentView(contentView)
        contentView.measure(
            View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(108, View.MeasureSpec.EXACTLY),
        )
        contentView.layout(0, 0, 1200, 108)
        return HostViews(contentView, rightModule)
    }

    private fun prepareHost(prefs: SharedPreferences): HostViews {
        installHookEntryWithPrefs(prefs)
        BaseIslandRenderer.onPlaybackStateChanged(true)
        idle(20)
        val host = buildHostTree()
        IslandViewRegistry.register(host.contentView, testPlayerPackage)
        idle(50)
        IslandLyricTextInjector.injectSlots(host.contentView, reconfigureExisting = true, suppressAnimation = true)
        IslandViewRegistry.refreshInjectedViews(host.contentView)
        return host
    }

    private fun slotLine(host: HostViews, tag: String): Pair<String?, String?> {
        val view = host.contentView.findViewWithTag<View>(tag)
        return when (view) {
            is RichLyricLineView -> view.line?.text to view.line?.translation
            is SpaceGateRichLyricLineView -> view.line?.text to view.line?.translation
            else -> error("Missing injected view for $tag")
        }
    }

    private fun lineWithTranslation(
        begin: Long,
        end: Long,
        original: String,
        translation: String,
        roma: String? = null,
    ) = RichLyricLine(
        begin = begin,
        end = end,
        duration = end - begin,
        text = original,
        words = listOf(LyricWord(begin = begin, end = end, duration = end - begin, text = original)),
        translation = translation,
        translationWords = listOf(LyricWord(begin = begin, end = end, duration = end - begin, text = translation)),
        roma = roma,
    )

    @Test
    fun `left 6 right 7 swapTranslation stays swapped across consecutive line changes`() {
        val (_, prefs) = mutablePreferences(
            lyricMode = RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE,
            leftMode = 6,
            rightMode = 7,
            swapTranslation = true,
        )
        val song = Song(
            id = "qq-swap-1",
            name = "Song",
            artist = "Artist",
            duration = 20_000L,
            lyrics = listOf(
                lineWithTranslation(1_000L, 4_000L, "Original One", "译文一"),
                lineWithTranslation(4_000L, 8_000L, "Original Two", "译文二"),
                lineWithTranslation(8_000L, 12_000L, "Original Three", "译文三"),
            ),
        )
        LyriconDataBridge.updateLyricPackage(testPlayerPackage)
        LyriconDataBridge.updateSong(song)
        val host = prepareHost(prefs)

        for ((pos, expected) in listOf(
            1_500L to ("译文一" to "Original One"),
            4_500L to ("译文二" to "Original Two"),
            8_500L to ("译文三" to "Original Three"),
        )) {
            LyriconDataBridge.updatePosition(pos)
            BaseIslandRenderer.updateLyricLine()
            idle(50)
            assertEquals(expected, slotLine(host, IslandProbeUtils.RIGHT_TEST_VIEW_TAG))
        }
    }

    @Test
    fun `alternating full refresh incremental line update and same line refresh keep swap order`() {
        val (_, prefs) = mutablePreferences(
            lyricMode = RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE,
            leftMode = 6,
            rightMode = 7,
            swapTranslation = true,
        )
        val song = Song(
            id = "qq-swap-alt",
            name = "Song",
            artist = "Artist",
            duration = 20_000L,
            lyrics = listOf(
                lineWithTranslation(1_000L, 4_000L, "First Line", "第一句译文"),
                lineWithTranslation(4_000L, 8_000L, "Second Line", "第二句译文"),
            ),
        )
        LyriconDataBridge.updateLyricPackage(testPlayerPackage)
        LyriconDataBridge.updateSong(song)
        LyriconDataBridge.updatePosition(1_500L)
        val host = prepareHost(prefs)

        // 全量刷新
        BaseIslandRenderer.refreshActiveIsland()
        idle(50)
        assertEquals("第一句译文" to "First Line", slotLine(host, IslandProbeUtils.RIGHT_TEST_VIEW_TAG))

        // 同句刷新（增量入口 & 轻量强制刷新）
        BaseIslandRenderer.updateLyricLine()
        idle(50)
        assertEquals("第一句译文" to "First Line", slotLine(host, IslandProbeUtils.RIGHT_TEST_VIEW_TAG))

        IslandLyricTextInjector.refreshCurrentContent(host.contentView, force = true, suppressAnimation = true)
        assertEquals("第一句译文" to "First Line", slotLine(host, IslandProbeUtils.RIGHT_TEST_VIEW_TAG))

        // 增量换句
        LyriconDataBridge.updatePosition(4_500L)
        BaseIslandRenderer.updateLyricLine()
        idle(50)
        assertEquals("第二句译文" to "Second Line", slotLine(host, IslandProbeUtils.RIGHT_TEST_VIEW_TAG))

        // 再次全量刷新
        BaseIslandRenderer.refreshActiveIsland()
        idle(50)
        assertEquals("第二句译文" to "Second Line", slotLine(host, IslandProbeUtils.RIGHT_TEST_VIEW_TAG))
    }

    @Test
    fun `late translation arrival and swap toggle apply presentation once`() {
        val (values, prefs) = mutablePreferences(
            lyricMode = RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE,
            leftMode = 6,
            rightMode = 7,
            swapTranslation = true,
            nextLyricLine = true,
        )
        val untranslated = Song(
            id = "qq-late",
            name = "Late Song",
            artist = "Artist",
            duration = 20_000L,
            lyrics = listOf(
                RichLyricLine(begin = 1_000L, end = 5_000L, text = "Raw One"),
                RichLyricLine(begin = 5_000L, end = 9_000L, text = "Raw Two"),
            ),
        )
        LyriconDataBridge.updateLyricPackage(testPlayerPackage)
        LyriconDataBridge.updateSong(untranslated)
        LyriconDataBridge.updatePosition(1_500L)
        val host = prepareHost(prefs)

        BaseIslandRenderer.updateLyricLine()
        idle(50)
        val rightView = host.contentView.findViewWithTag<RichLyricLineView>(IslandProbeUtils.RIGHT_TEST_VIEW_TAG)
        assertEquals("Raw One", rightView.line?.text)
        assertEquals("Raw Two", rightView.line?.secondary)

        // 译文迟到：同曲内容更新补全翻译
        val translated = Song(
            id = "qq-late",
            name = "Late Song",
            artist = "Artist",
            duration = 20_000L,
            lyrics = listOf(
                lineWithTranslation(1_000L, 5_000L, "Raw One", "迟到译文一"),
                lineWithTranslation(5_000L, 9_000L, "Raw Two", "迟到译文二"),
            ),
        )
        LyriconDataBridge.applyTranslation(translated)
        BaseIslandRenderer.updateLyricLine()
        idle(50)
        assertEquals("迟到译文一" to "Raw One", slotLine(host, IslandProbeUtils.RIGHT_TEST_VIEW_TAG))

        // 关闭开关立即恢复原序
        values[RootConstants.KEY_HOOK_SWAP_TRANSLATION] = false
        IslandSlotRuntimeConfig.invalidate()
        BaseIslandRenderer.refreshActiveIsland()
        idle(50)
        assertEquals("Raw One" to "迟到译文一", slotLine(host, IslandProbeUtils.RIGHT_TEST_VIEW_TAG))

        // 重新开启并换句
        values[RootConstants.KEY_HOOK_SWAP_TRANSLATION] = true
        IslandSlotRuntimeConfig.invalidate()
        LyriconDataBridge.updatePosition(5_500L)
        BaseIslandRenderer.updateLyricLine()
        idle(50)
        assertEquals("迟到译文二" to "Raw Two", slotLine(host, IslandProbeUtils.RIGHT_TEST_VIEW_TAG))
    }

    @Test
    fun `animated left 6 right 7 swapTranslation never reverts across line switches`() {
        val (_, prefs) = mutablePreferences(
            lyricMode = RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE,
            leftMode = 6,
            rightMode = 7,
            swapTranslation = true,
            animationEnabled = true,
        )
        val song = Song(
            id = "qq-anim-swap",
            name = "Anim Song",
            artist = "Artist",
            duration = 20_000L,
            lyrics = listOf(
                lineWithTranslation(1_000L, 4_000L, "Orig A", "译文 A"),
                lineWithTranslation(4_000L, 8_000L, "Orig B", "译文 B"),
                lineWithTranslation(8_000L, 12_000L, "Orig C", "译文 C"),
            ),
        )
        LyriconDataBridge.updateLyricPackage(testPlayerPackage)
        LyriconDataBridge.updateSong(song)
        val host = prepareHost(prefs)

        for ((pos, expected) in listOf(
            1_500L to ("译文 A" to "Orig A"),
            4_500L to ("译文 B" to "Orig B"),
            8_500L to ("译文 C" to "Orig C"),
        )) {
            LyriconDataBridge.updatePosition(pos)
            BaseIslandRenderer.updateLyricLine()
            idle(500)
            assertEquals(expected, slotLine(host, IslandProbeUtils.RIGHT_TEST_VIEW_TAG))
            // 模拟宿主布局刷新再次触发无 override 的轻量刷新
            IslandLyricTextInjector.refreshCurrentContent(host.contentView)
            idle(500)
            assertEquals(expected, slotLine(host, IslandProbeUtils.RIGHT_TEST_VIEW_TAG))
        }
    }

    @Test
    fun `animated separated transition and raw override in separated mode swap once`() {
        val (_, prefs) = mutablePreferences(
            lyricMode = RootConstants.HOOK_LYRIC_MODE_SEPARATED,
            leftMode = 7,
            rightMode = 7,
            swapTranslation = true,
            interludeMinimalDisplay = true,
            sideLengthDp = 60,
            animationEnabled = true,
        )
        val song = Song(
            id = "qq-sep-anim",
            name = "Sep Anim",
            artist = "Artist",
            duration = 30_000L,
            lyrics = listOf(
                lineWithTranslation(
                    10_000L,
                    15_000L,
                    "Original Split Sentence One",
                    "这是第一句足够长将被拆分到左右两侧的中文译文内容",
                ),
                lineWithTranslation(
                    15_000L,
                    20_000L,
                    "Original Split Sentence Two",
                    "这是第二句足够长将被拆分到左右两侧的中文译文内容",
                ),
            ),
        )
        LyriconDataBridge.updateLyricPackage(testPlayerPackage)
        LyriconDataBridge.updateSong(song)
        LyriconDataBridge.updatePosition(0L)
        val host = prepareHost(prefs)

        BaseIslandRenderer.updateLyricLine()
        idle(500)
        assertEquals("•••" to null, slotLine(host, IslandProbeUtils.RIGHT_TEST_VIEW_TAG))

        // 间奏结束进入分离正文（触发 IslandSeparatedLyricTransition）
        LyriconDataBridge.updatePosition(10_500L)
        BaseIslandRenderer.updateLyricLine()
        idle(700)
        assertEquals(
            "这是第一句足够长将被拆分到左右两侧的中文译文内容",
            slotLine(host, IslandProbeUtils.LEFT_TEST_VIEW_TAG).first.orEmpty() +
                slotLine(host, IslandProbeUtils.RIGHT_TEST_VIEW_TAG).first.orEmpty(),
        )

        // 直传原始行进入分离模式同样只应用一次对调并拆分
        val leftView = host.contentView.findViewWithTag<RichLyricLineView>(IslandProbeUtils.LEFT_TEST_VIEW_TAG)
        val rightView = host.contentView.findViewWithTag<RichLyricLineView>(IslandProbeUtils.RIGHT_TEST_VIEW_TAG)
        val config = IslandSlotRuntimeConfig.from(prefs)
        val rawLine = lineWithTranslation(
            20_000L,
            25_000L,
            "Direct Raw Separated Line",
            "这是直传原始行在分离模式下拆分显示的中文译文内容",
        )
        IslandSlotContentAssembler.applyLyricLineContent(
            view = leftView,
            prefs = prefs,
            config = config,
            lineOverride = rawLine,
            playbackActive = true,
        )
        IslandSlotContentAssembler.applyLyricLineContent(
            view = rightView,
            prefs = prefs,
            config = config,
            lineOverride = rawLine,
            playbackActive = true,
        )
        idle(700)
        assertEquals(
            "这是直传原始行在分离模式下拆分显示的中文译文内容",
            slotLine(host, IslandProbeUtils.LEFT_TEST_VIEW_TAG).first.orEmpty() +
                slotLine(host, IslandProbeUtils.RIGHT_TEST_VIEW_TAG).first.orEmpty(),
        )
    }

    @Test
    fun `adjacent background translation and explicit preparedLine skip applyTranslationPresentation`() {
        val (values, prefs) = mutablePreferences(
            lyricMode = RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE,
            leftMode = 5,
            rightMode = 7,
            swapTranslation = false,
        )
        values[RootConstants.KEY_HOOK_ADJACENT_BACKGROUND_TRANSLATION] = true
        IslandSlotRuntimeConfig.invalidate()

        val lineWithBacking = RichLyricLine(
            begin = 1_000L,
            end = 4_000L,
            text = "Main Lyric",
            translation = "主句译文",
            secondary = "Backing Vocal",
            metadata = com.juren233.hyperlyricsenhanced.lyric.model.lyricMetadataOf(
                com.juren233.hyperlyricsenhanced.common.lyric.LyricMetadataKeys.BACKGROUND_VOCALS_TRANSLATION to "伴唱译文",
            ),
        )
        LyriconDataBridge.updateLyricPackage(testPlayerPackage)
        LyriconDataBridge.updateSong(
            Song(id = "adj", name = "Adj", artist = "A", duration = 10_000L, lyrics = listOf(lineWithBacking))
        )
        LyriconDataBridge.updatePosition(1_500L)
        val host = prepareHost(prefs)

        BaseIslandRenderer.refreshActiveIsland()
        idle(50)
        val (leftText, _) = slotLine(host, IslandProbeUtils.LEFT_TEST_VIEW_TAG)
        val leftView = host.contentView.findViewWithTag<RichLyricLineView>(IslandProbeUtils.LEFT_TEST_VIEW_TAG)
        assertEquals("主句译文", leftText)
        assertEquals("伴唱译文", leftView.line?.secondary)

        // 若显式传入已 buildSlotLyricLine 的成品作为 preparedLine，即使开启对调也不二次翻转
        values[RootConstants.KEY_HOOK_SWAP_TRANSLATION] = true
        values[RootConstants.KEY_HOOK_ADJACENT_BACKGROUND_TRANSLATION] = false
        IslandSlotRuntimeConfig.invalidate()
        val rightView = host.contentView.findViewWithTag<RichLyricLineView>(IslandProbeUtils.RIGHT_TEST_VIEW_TAG)
        val swapConfig = IslandSlotRuntimeConfig.from(prefs)
        val alreadyPrepared = IslandSlotContentAssembler.buildSlotLyricLine(
            view = rightView,
            prefs = prefs,
            config = swapConfig,
            isLeft = false,
        )
        IslandSlotContentAssembler.applySlotContent(
            view = rightView,
            prefs = prefs,
            config = swapConfig,
            mode = 7,
            force = true,
            preparedLine = alreadyPrepared,
        )
        assertEquals("主句译文" to "Main Lyric", slotLine(host, IslandProbeUtils.RIGHT_TEST_VIEW_TAG))
    }

    @Test
    fun `translationOnly with fallback and roma keeps translation instead of falling back twice`() {
        val (_, prefs) = mutablePreferences(
            lyricMode = RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE,
            leftMode = 6,
            rightMode = 7,
            swapTranslation = false,
            translationOnly = true,
            translationDisplayMode = RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_TRANSLATION,
            translationFallback = true,
        )
        val song = Song(
            id = "qq-trans-only",
            name = "Song",
            artist = "Artist",
            duration = 20_000L,
            lyrics = listOf(
                lineWithTranslation(1_000L, 5_000L, "Kana Line", "中文译文", roma = "kana romaji"),
                lineWithTranslation(5_000L, 9_000L, "Second Line", "第二句译文", roma = "second romaji"),
            ),
        )
        LyriconDataBridge.updateLyricPackage(testPlayerPackage)
        LyriconDataBridge.updateSong(song)
        LyriconDataBridge.updatePosition(1_500L)
        val host = prepareHost(prefs)

        BaseIslandRenderer.updateLyricLine()
        idle(50)
        assertEquals("中文译文" to null, slotLine(host, IslandProbeUtils.RIGHT_TEST_VIEW_TAG))

        LyriconDataBridge.updatePosition(5_500L)
        BaseIslandRenderer.updateLyricLine()
        idle(50)
        assertEquals("第二句译文" to null, slotLine(host, IslandProbeUtils.RIGHT_TEST_VIEW_TAG))
    }

    @Test
    fun `full island next line preview and short lyric swapTranslation keep swapped order`() {
        val (_, prefs) = mutablePreferences(
            lyricMode = RootConstants.HOOK_LYRIC_MODE_FULL_ISLAND,
            leftMode = 7,
            rightMode = 7,
            swapTranslation = true,
            nextLyricLine = true,
            nextLineOnRight = true,
            shortLyricSongInfo = true,
            animationEnabled = true,
        )
        val song = Song(
            id = "qq-full-next",
            name = "Full Song",
            artist = "Artist",
            duration = 20_000L,
            lyrics = listOf(
                RichLyricLine(begin = 1_000L, end = 4_000L, text = "No Trans"),
                lineWithTranslation(4_000L, 8_000L, "Short", "短句译"),
                lineWithTranslation(8_000L, 12_000L, "Very Long Lyric Line For Full Island", "很长很长的一句完整中文翻译歌词"),
            ),
        )
        LyriconDataBridge.updateLyricPackage(testPlayerPackage)
        LyriconDataBridge.updateSong(song)
        LyriconDataBridge.updatePosition(1_500L)
        val host = prepareHost(prefs)

        BaseIslandRenderer.updateLyricLine()
        idle(500)
        assertEquals("No Trans" to null, slotLine(host, IslandProbeUtils.RIGHT_TEST_VIEW_TAG))

        LyriconDataBridge.updatePosition(4_500L)
        BaseIslandRenderer.updateLyricLine()
        idle(500)
        assertEquals("短句译" to "Short", slotLine(host, IslandProbeUtils.RIGHT_TEST_VIEW_TAG))

        LyriconDataBridge.updatePosition(8_500L)
        BaseIslandRenderer.updateLyricLine()
        idle(500)
        assertEquals(
            "很长很长的一句完整中文翻译歌词" to "Very Long Lyric Line For Full Island",
            slotLine(host, IslandProbeUtils.RIGHT_TEST_VIEW_TAG),
        )
    }

    @Test
    fun `separated mode and minimal interlude exit keep swapped translation in both slots`() {
        val (_, prefs) = mutablePreferences(
            lyricMode = RootConstants.HOOK_LYRIC_MODE_SEPARATED,
            leftMode = 7,
            rightMode = 7,
            swapTranslation = true,
            interludeMinimalDisplay = true,
            sideLengthDp = 60,
            animationEnabled = false,
        )
        val song = Song(
            id = "qq-sep",
            name = "Sep Song",
            artist = "Artist",
            duration = 30_000L,
            lyrics = listOf(
                lineWithTranslation(
                    10_000L,
                    15_000L,
                    "Original English Lyric Line That Splits",
                    "这是一句足够长会被拆分到左右两侧的中文译文歌词内容",
                ),
            ),
        )
        LyriconDataBridge.updateLyricPackage(testPlayerPackage)
        LyriconDataBridge.updateSong(song)
        LyriconDataBridge.updatePosition(0L)
        val host = prepareHost(prefs)

        // 前奏 >= 7s：右槽为 •••，左槽极简清空
        BaseIslandRenderer.updateLyricLine()
        idle(50)
        assertEquals("" to null, slotLine(host, IslandProbeUtils.LEFT_TEST_VIEW_TAG))
        assertEquals("•••" to null, slotLine(host, IslandProbeUtils.RIGHT_TEST_VIEW_TAG))

        // 离开间奏进入正文拆分歌词
        LyriconDataBridge.updatePosition(10_500L)
        BaseIslandRenderer.updateLyricLine()
        idle(50)
        val (leftText, leftTrans) = slotLine(host, IslandProbeUtils.LEFT_TEST_VIEW_TAG)
        val (rightText, rightTrans) = slotLine(host, IslandProbeUtils.RIGHT_TEST_VIEW_TAG)
        assertEquals(
            "这是一句足够长会被拆分到左右两侧的中文译文歌词内容",
            leftText.orEmpty() + rightText.orEmpty(),
        )
        assertTrue(
            "分离对调后主文本应在左右槽拆分，当前 left=$leftText right=$rightText",
            !leftText.isNullOrEmpty() && !rightText.isNullOrEmpty(),
        )
        assertEquals(
            "Original English Lyric Line That Splits",
            leftTrans.orEmpty() + rightTrans.orEmpty(),
        )
    }

    @Test
    fun `direct raw lineOverride applies swap once while preparedLine skips re-swapping`() {
        val (_, prefs) = mutablePreferences(
            lyricMode = RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE,
            leftMode = 6,
            rightMode = 7,
            swapTranslation = true,
        )
        val host = prepareHost(prefs)
        val rightView = host.contentView.findViewWithTag<RichLyricLineView>(IslandProbeUtils.RIGHT_TEST_VIEW_TAG)
        val config = IslandSlotRuntimeConfig.from(prefs)
        val rawLine = lineWithTranslation(1_000L, 4_000L, "Direct Original", "直接传入的译文")

        // 直传原始行：应只交换一次
        IslandSlotContentAssembler.applyLyricLineContent(
            view = rightView,
            prefs = prefs,
            config = config,
            lineOverride = rawLine,
            playbackActive = true,
        )
        assertEquals("直接传入的译文" to "Direct Original", slotLine(host, IslandProbeUtils.RIGHT_TEST_VIEW_TAG))

        // 通过 applySlotContent 直传原始行：同样只交换一次
        val rawLine2 = lineWithTranslation(4_000L, 8_000L, "Direct Two", "第二条直传译文")
        IslandSlotContentAssembler.applySlotContent(
            view = rightView,
            prefs = prefs,
            config = config,
            mode = 7,
            lineOverride = rawLine2,
            force = true,
            playbackActive = true,
        )
        assertEquals("第二条直传译文" to "Direct Two", slotLine(host, IslandProbeUtils.RIGHT_TEST_VIEW_TAG))
    }
}
