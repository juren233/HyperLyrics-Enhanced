/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.aod

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.FloatPreferences
import com.juren233.hyperlyricsenhanced.common.PrefsBridge
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.StringSetPreferences
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.common.lyric.AppleLyricsBlurPolicy
import com.juren233.hyperlyricsenhanced.common.media.NowPlayingLyricLine
import com.juren233.hyperlyricsenhanced.common.media.NowPlayingSnapshot
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyNotificationPolicy
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.WindowScreenshot
import com.juren233.hyperlyricsenhanced.ui.component.TOP_BAR_BOTTOM_CONTENT_TEST_TAG
import com.juren233.hyperlyricsenhanced.ui.navigation.LocalNavigator
import com.juren233.hyperlyricsenhanced.ui.navigation.Navigator
import com.juren233.hyperlyricsenhanced.ui.navigation.Route
import top.yukonga.miuix.kmp.nav.core.NavKey
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.LocalNowPlayingOverride
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.NowPlayingOverride
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import kotlin.math.abs
import kotlin.math.roundToInt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/**
 * 锁屏 AOD / 自定义 AOD 设置页改版界面测试（使用 -PhleTestResources 跑）：
 * 设置按标签页分组，顶栏实时预览随设置变化，依赖上一项的子设置只在需要时出现。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h2400dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AodSettingsPageUiTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var prefs: SharedPreferences
    private var controller: ActivityController<ComponentActivity>? = null

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        assumeTrue(runCatching { context.getString(R.string.title_aod_section_content) }.isSuccess)
        prefs = context.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit(commit = true) { clear() }
        PrefsBridge.init(context)
    }

    @After
    fun tearDown() {
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
    }

    /** 默认按「没在播放」启动，预览显示示例内容；[nowPlaying] 是系统界面的当前快照。 */
    private fun launch(nowPlaying: NowPlayingSnapshot? = null, page: @Composable () -> Unit) {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(
                    LocalNavigator provides Navigator(mutableListOf()),
                    LocalNowPlayingOverride provides NowPlayingOverride(nowPlaying),
                ) { page() }
            }
        }
        compose.waitForIdle()
    }

    private fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    private fun previewCount(text: String, substring: Boolean = false) = compose.onAllNodes(
        hasText(text, substring = substring) and hasAnyAncestor(hasTestTag(AOD_PREVIEW_TEST_TAG)),
    ).fetchSemanticsNodes().size

    private fun previewNode(text: String) = compose.onNode(
        hasText(text) and hasAnyAncestor(hasTestTag(AOD_PREVIEW_TEST_TAG)),
    )

    private fun playing(isPlaying: Boolean = true) = NowPlayingSnapshot(
        packageName = "com.example.player",
        isPlaying = isPlaying,
        title = "测试歌名",
        artist = "测试歌手",
        lyric = "测试歌词第一句",
        translation = "",
        roma = "",
        nextLyric = "测试歌词第二句",
        coverKey = "key-1",
    )

    @Test
    fun `dynamic effects come first and lock screen page has three tabs`() {
        launch { LockScreenAodSettingsPage() }
        assertEquals(1, count("动态效果"))
        assertEquals(1, count("歌词"))
        assertEquals(1, count("播放"))
        assertEquals(0, count("样式"))
        assertEquals(0, count("歌曲信息"))
        // 默认打开第一个标签：动态效果
        assertEquals(1, count("歌词动效"))
        assertEquals(1, count("逐字效果"))
        controller?.let(ComposeMainDispatcher::closeActivity)

        launch { ClassicAodSettingsPage() }
        assertEquals(1, count("歌曲信息"))
        assertEquals(1, count("逐字效果"))
    }

    @Test
    fun `lyrics tab holds content, text size and duet`() {
        launch { LockScreenAodSettingsPage(initialTab = 1) }
        assertEquals(1, count("歌词内容"))
        assertEquals(1, count("视觉"))
        assertEquals(1, count("对唱"))
    }

    @Test
    fun `tapping a tab switches to its settings`() {
        launch { ClassicAodSettingsPage() }
        assertEquals(0, count("暂停与切歌"))
        compose.onNodeWithText("播放").performClick()
        compose.waitForIdle()
        assertEquals(1, count("暂停与切歌"))
    }

    @Test
    fun `translation children appear only when translation is shown`() {
        launch { LockScreenAodSettingsPage(initialTab = 1) }
        compose.onNodeWithTag(AOD_PREVIEW_TEST_TAG).assertExists()
        assertEquals(0, count("原词翻译对调位置"))
        assertEquals(0, count("下句歌词样式"))
        assertEquals(0, previewCount("在星星坠落的夜晚"))
        // 锁屏 AOD 没有歌曲信息分组
        assertEquals(0, count("显示方式"))

        compose.onNodeWithText("显示下一句歌词").performClick()
        compose.waitForIdle()
        assertEquals(1, count("下句歌词样式"))
        assertEquals(1, previewCount("君の名前を呼んだ"))
    }

    @Test
    fun `preview hides the next line while translation is shown`() {
        prefs.edit(commit = true) {
            putInt(
                RootConstants.KEY_HOOK_CLASSIC_AOD_TRANSLATION_DISPLAY,
                RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_TRANSLATION,
            )
            putBoolean(RootConstants.KEY_HOOK_CLASSIC_AOD_SHOW_NEXT_LYRIC, true)
        }
        launch { ClassicAodSettingsPage(initialTab = 1) }
        assertEquals(1, count("原词翻译对调位置"))
        assertEquals(1, previewCount("在星星坠落的夜晚"))
        assertEquals(0, previewCount("君の名前を呼んだ"))
    }

    @Test
    fun `picking embedded song info saves it and shows its options`() {
        launch { ClassicAodSettingsPage(initialTab = 2) }
        assertEquals(0, count("歌曲信息格式"))
        assertEquals(0, count("歌曲信息位置"))

        compose.onNodeWithText("文本嵌入样式").performClick()
        compose.waitForIdle()

        assertEquals(
            RootConstants.AOD_SONG_INFO_DISPLAY_STYLE_TEXT_EMBEDDED,
            prefs.getInt(RootConstants.KEY_HOOK_CLASSIC_AOD_SONG_INFO_DISPLAY_STYLE, -1),
        )
        assertEquals(1, count("歌曲信息格式"))
        assertEquals(1, count("歌曲信息位置"))
        assertEquals(1, previewCount("星降る夜"))
    }

    @Test
    fun `lock screen preview shows the playing song and falls back to the sample when paused`() {
        launch(nowPlaying = playing()) { LockScreenAodSettingsPage(initialTab = 1) }
        assertEquals(1, previewCount("测试歌名"))
        assertEquals(1, previewCount("测试歌手"))
        assertEquals(1, previewCount("测试歌词第一句"))
        assertEquals(0, previewCount("星降る夜"))
        assertEquals(0, previewCount("星が降る夜に"))
        controller?.let(ComposeMainDispatcher::closeActivity)

        launch(nowPlaying = playing(isPlaying = false)) { LockScreenAodSettingsPage(initialTab = 1) }
        assertEquals(0, previewCount("测试歌名"))
        assertEquals(0, previewCount("测试歌词第一句"))
        assertEquals(1, previewCount("星降る夜"))
        assertEquals(1, previewCount("星が降る夜に"))
    }

    @Test
    fun `classic preview lyric and embedded song info follow the playing song`() {
        prefs.edit(commit = true) {
            putInt(
                RootConstants.KEY_HOOK_CLASSIC_AOD_SONG_INFO_DISPLAY_STYLE,
                RootConstants.AOD_SONG_INFO_DISPLAY_STYLE_TEXT_EMBEDDED,
            )
            putBoolean(RootConstants.KEY_HOOK_CLASSIC_AOD_SHOW_NEXT_LYRIC, true)
        }
        launch(nowPlaying = playing()) { ClassicAodSettingsPage(initialTab = 1) }
        assertEquals(1, previewCount("测试歌词第一句"))
        assertEquals(1, previewCount("测试歌词第二句"))
        assertEquals(1, previewCount("测试歌名", substring = true))
        assertEquals(0, previewCount("星降る夜", substring = true))
        assertEquals(0, previewCount("星が降る夜に"))
        assertEquals(0, previewCount("君の名前を呼んだ"))
        controller?.let(ComposeMainDispatcher::closeActivity)

        launch { ClassicAodSettingsPage(initialTab = 1) }
        assertEquals(0, previewCount("测试歌词第一句"))
        assertEquals(1, previewCount("星が降る夜に"))
        assertEquals(1, previewCount("君の名前を呼んだ"))
        assertEquals(1, previewCount("星降る夜", substring = true))
    }

    private fun ancestors(node: SemanticsNode) = generateSequence(node.parent) { it.parent }

    private fun scrollAxisValue(tab: AodSettingsTab): Float =
        compose.onNodeWithTag(aodTabListTestTag(tab))
            .fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange]
            .value()

    @Test
    @Config(qualifiers = "zh-rCN-w393dp-h560dp-xxhdpi")
    fun `tabs remember independent scroll positions and preview stays fixed in top bar`() {
        // 展开歌词页子项，让内容明显超过一屏，能完整滚出顶栏并验证独立滚动。
        prefs.edit(commit = true) {
            putInt(
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_TRANSLATION_DISPLAY,
                RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_TRANSLATION,
            )
            putBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_SHOW_NEXT_LYRIC, true)
            putBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_DUET_LYRICS, true)
        }
        launch { LockScreenAodSettingsPage(initialTab = 1) }

        val topBarSlot = compose.onNodeWithTag(TOP_BAR_BOTTOM_CONTENT_TEST_TAG, useUnmergedTree = true).fetchSemanticsNode()
        assertTrue(
            "标签栏与预览应在列表外部的顶栏固定槽位里",
            ancestors(topBarSlot).none { it.config.contains(SemanticsActions.ScrollToIndex) },
        )
        val previewNode = compose.onNodeWithTag(AOD_PREVIEW_TEST_TAG, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
        assertTrue(
            "AOD 预览应位于顶栏固定槽位内",
            ancestors(previewNode).any { it.config.getOrNull(SemanticsProperties.TestTag) == TOP_BAR_BOTTOM_CONTENT_TEST_TAG },
        )
        val previewAtRest = compose.onNodeWithTag(AOD_PREVIEW_TEST_TAG, useUnmergedTree = true).getUnclippedBoundsInRoot()
        assertEquals(0f, scrollAxisValue(AodSettingsTab.LYRICS), 1f)

        // 触控落在顶栏下方的可见列表区域内：在「歌词」页向下滚动，顶栏折叠后预览保持固定在顶栏下方。
        val lastItemText = RuntimeEnvironment.getApplication().getString(R.string.title_center_group_vocals)
        val topBarBottomPx = topBarSlot.boundsInRoot.bottom
        compose.onNodeWithTag(aodTabListTestTag(AodSettingsTab.LYRICS)).performTouchInput {
            val swipeStartY = bottom * 0.9f
            val swipeEndY = (topBarBottomPx + 24f).coerceAtMost(swipeStartY - 100f)
            swipe(start = Offset(centerX, swipeStartY), end = Offset(centerX, swipeEndY))
        }
        compose.waitForIdle()
        compose.onNodeWithTag(aodTabListTestTag(AodSettingsTab.LYRICS)).performScrollToNode(hasText(lastItemText))
        compose.waitForIdle()

        compose.onNodeWithText("歌词内容").assertIsNotDisplayed()
        compose.onNodeWithText(lastItemText).assertIsDisplayed()
        val previewCollapsed = compose.onNodeWithTag(AOD_PREVIEW_TEST_TAG, useUnmergedTree = true)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertTrue(
            "顶栏收起后预览应随顶栏上移：${previewAtRest.top} -> ${previewCollapsed.top}",
            previewCollapsed.top < previewAtRest.top,
        )
        assertEquals((previewAtRest.bottom - previewAtRest.top).value, (previewCollapsed.bottom - previewCollapsed.top).value, 1f)

        val scrolledLyricsAxis = scrollAxisValue(AodSettingsTab.LYRICS)
        assertTrue("向下滚动后歌词页滚动位置应大于 0，实际 $scrolledLyricsAxis", scrolledLyricsAxis > 0f)
        val lastItemBoundsBeforeSwitch = compose.onNodeWithText(lastItemText).getUnclippedBoundsInRoot()

        // 左滑切到「播放」页：起点避开右侧 Switch 控件，确保由横向分页消费手势。
        val collapsedBottomPx = compose.onNodeWithTag(TOP_BAR_BOTTOM_CONTENT_TEST_TAG, useUnmergedTree = true)
            .fetchSemanticsNode()
            .boundsInRoot
            .bottom
        compose.onNodeWithTag(aodTabListTestTag(AodSettingsTab.LYRICS)).performTouchInput {
            val y = (collapsedBottomPx + bottom) / 2f
            swipe(
                start = Offset(right * 0.65f, y),
                end = Offset(right * 0.15f, y),
                durationMillis = 150,
            )
        }
        compose.waitForIdle()

        compose.onNodeWithTag(aodTabListTestTag(AodSettingsTab.PLAYBACK)).assertIsDisplayed()
        compose.onNodeWithText("暂停与切歌").assertIsDisplayed()
        assertEquals("切换到播放页时播放页应仍在顶部", 0f, scrollAxisValue(AodSettingsTab.PLAYBACK), 1f)
        val previewOnPlayback = compose.onNodeWithTag(AOD_PREVIEW_TEST_TAG, useUnmergedTree = true)
            .assertIsDisplayed()
            .getUnclippedBoundsInRoot()
        assertEquals(previewCollapsed.top.value, previewOnPlayback.top.value, 1f)

        // 右滑切回「歌词」页：保持刚才的滚动位置，不回顶。
        compose.onNodeWithTag(aodTabListTestTag(AodSettingsTab.PLAYBACK)).performTouchInput {
            val y = (collapsedBottomPx + bottom) / 2f
            swipe(
                start = Offset(right * 0.15f, y),
                end = Offset(right * 0.65f, y),
                durationMillis = 150,
            )
        }
        compose.waitForIdle()

        compose.onNodeWithText("歌词内容").assertIsNotDisplayed()
        compose.onNodeWithText(lastItemText).assertIsDisplayed()
        val restoredLyricsAxis = scrollAxisValue(AodSettingsTab.LYRICS)
        assertTrue(
            "切回歌词页应保持先前的滚动位置：before=$scrolledLyricsAxis restored=$restoredLyricsAxis",
            abs(scrolledLyricsAxis - restoredLyricsAxis) <= 2f,
        )
        val lastItemBoundsAfterSwitch = compose.onNodeWithText(lastItemText).getUnclippedBoundsInRoot()
        assertEquals(lastItemBoundsBeforeSwitch.top.value, lastItemBoundsAfterSwitch.top.value, 2f)

        // 点标签切到「动态效果」再切回「歌词」，同样保持各自滚动位置。
        compose.onNodeWithText("动态效果").performClick()
        compose.waitForIdle()
        assertEquals("切换到动态效果页时该页应仍在顶部", 0f, scrollAxisValue(AodSettingsTab.EFFECTS), 1f)
        compose.onNodeWithText("歌词").performClick()
        compose.waitForIdle()
        assertEquals(scrolledLyricsAxis, scrollAxisValue(AodSettingsTab.LYRICS), 2f)
        compose.onNodeWithTag(AOD_PREVIEW_TEST_TAG, useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `selecting standby shows lyric effects and hides next lyric option while switching preview`() {
        launch(nowPlaying = playing()) { LockScreenAodSettingsPage() }
        assertEquals(1, count("显示样式"))
        assertEquals(1, count("歌词卡片"))
        assertEquals(1, count("全屏Standby"))
        assertEquals(1, count("逐字效果"))
        assertEquals(1, count("灵动圆点"))
        assertEquals(1, count("歌词滚动"))
        compose.onNodeWithTag(AOD_STANDBY_PREVIEW_TEST_TAG).assertDoesNotExist()

        compose.onNodeWithText("全屏Standby").performClick()
        compose.waitForIdle()

        assertEquals(
            RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
            prefs.getInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STYLE, -1),
        )
        compose.onNodeWithTag(aodTabListTestTag(AodSettingsTab.EFFECTS))
            .performScrollToNode(hasText("减少烧屏可能性"))
        assertEquals(1, count("歌词动效"))
        assertEquals(1, count("减少烧屏可能性"))
        assertEquals(1, count("逐字效果"))
        assertEquals(1, count("灵动圆点"))
        assertEquals(1, count("歌词滚动"))
        // 「动态效果」页在 Standby 模式下不再显示 3 项歌词模糊设置。
        assertEquals(0, count("歌词模糊效果"))
        assertEquals(0, count("模糊值自定义"))
        assertEquals(0, count("歌词模糊动画"))
        compose.onNodeWithTag(AOD_STANDBY_PREVIEW_TEST_TAG, useUnmergedTree = true).assertIsDisplayed()
        assertEquals(1, previewCount("测试歌名"))
        assertEquals(1, previewCount("测试歌手"))
        assertEquals(1, previewCount("测试歌词第一句"))
        assertEquals(1, previewCount("测试歌词第二句"))

        // 切到「歌词」标签页验证 3 项 Standby 模糊设置已迁入「视觉」分组且「歌词模糊动画」无副标题。
        val blurAnimationSummary = RuntimeEnvironment.getApplication().getString(
            R.string.summary_apple_music_lyrics_blur_animation,
        )
        compose.onNodeWithText("歌词").performClick()
        compose.waitForIdle()
        assertEquals(1, count("视觉"))
        assertEquals(1, count("歌词模糊效果"))
        assertEquals(1, count("原生模糊"))
        assertEquals(1, count("模糊值自定义"))
        assertEquals(1, count("3–6.5 dp"))
        assertEquals(1, count("歌词模糊动画"))
        assertEquals(0, count(blurAnimationSummary))
        assertEquals(0, count("显示下一句歌词"))
        assertEquals(1, count("翻译/发音显示"))
        assertEquals(0, count("纯音乐隐藏占位歌词"))
        assertEquals(1, count("无词状态显示样式"))
        // 开启对唱歌词后，Standby 仅保留「合唱歌词居中显示」，隐藏不生效的「非对唱歌曲恢复居中」。
        val centerNonDuetText = RuntimeEnvironment.getApplication().getString(R.string.title_aod_center_non_duet_song)
        val centerGroupText = RuntimeEnvironment.getApplication().getString(R.string.title_center_group_vocals)
        compose.onNodeWithText("对唱歌词").performClick()
        compose.waitForIdle()
        assertEquals(0, count(centerNonDuetText))
        assertEquals(1, count(centerGroupText))
        // 切回歌词卡片样式后，「视觉」分组内的 Standby 模糊卡片收起，「非对唱歌曲恢复居中」恢复显示。
        compose.onNodeWithText("动态效果").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag(aodTabListTestTag(AodSettingsTab.EFFECTS))
            .performScrollToNode(hasText("歌词卡片"))
        compose.onNodeWithText("歌词卡片").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("歌词").performClick()
        compose.waitForIdle()
        assertEquals(1, count("视觉"))
        assertEquals(0, count("歌词模糊效果"))
        assertEquals(0, count("模糊值自定义"))
        assertEquals(1, count("纯音乐隐藏占位歌词"))
        assertEquals(0, count("无词状态显示样式"))
        assertEquals(0, count("歌词模糊动画"))
        assertEquals(1, count(centerNonDuetText))
        assertEquals(1, count(centerGroupText))
    }

    @Test
    fun `standby blur settings support dropdown modes, custom range dialogs, animation switch, and stay absent in classic aod`() {
        val blurAnimationSummary = RuntimeEnvironment.getApplication().getString(
            R.string.summary_apple_music_lyrics_blur_animation,
        )
        launch(nowPlaying = playing()) { LockScreenAodSettingsPage() }
        compose.onNodeWithText("全屏Standby").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("歌词").performClick()
        compose.waitForIdle()
        assertEquals(0, count(blurAnimationSummary))

        // 默认「原生模糊」，打开 FloatRangeInputDialog 修改自定义范围并保存。
        compose.onNodeWithText("模糊值自定义").performClick()
        compose.waitForIdle()
        val inputsNative = compose.onAllNodes(hasSetTextAction())
        assertEquals(2, inputsNative.fetchSemanticsNodes().size)
        inputsNative[0].performTextReplacement("2.5")
        inputsNative[1].performTextReplacement("8")
        compose.onNodeWithText("确认").performClick()
        compose.waitForIdle()
        assertEquals(2.5f, FloatPreferences.read(prefs, RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NATIVE_BLUR_MIN_RADIUS_DP, -1f), 0.001f)
        assertEquals(8f, FloatPreferences.read(prefs, RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NATIVE_BLUR_MAX_RADIUS_DP, -1f), 0.001f)
        assertEquals(1, count("2.5–8 dp"))

        // 打开「歌词模糊效果」悬浮列表切换为「高级材质」（英文规范名 Advanced textures），显示 px 范围与整数弹窗。
        compose.onNodeWithText("歌词模糊效果").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("高级材质").performClick()
        compose.waitForIdle()
        assertEquals(
            AppleLyricsBlurPolicy.ADVANCED_MATERIAL,
            prefs.getInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_BLUR_EFFECT, -1),
        )
        assertEquals(1, count("13–26 px"))

        compose.onNodeWithText("模糊值自定义").performClick()
        compose.waitForIdle()
        val inputsAdv = compose.onAllNodes(hasSetTextAction())
        assertEquals(2, inputsAdv.fetchSemanticsNodes().size)
        inputsAdv[0].performTextReplacement("10")
        inputsAdv[1].performTextReplacement("30")
        compose.onNodeWithText("确认").performClick()
        compose.waitForIdle()
        assertEquals(10, prefs.getInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ADVANCED_BLUR_MIN_RADIUS_PX, -1))
        assertEquals(30, prefs.getInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ADVANCED_BLUR_MAX_RADIUS_PX, -1))
        assertEquals(1, count("10–30 px"))

        // 打开「歌词模糊动画」开关。
        compose.onNodeWithText("歌词模糊动画").performClick()
        compose.waitForIdle()
        assertEquals(
            true,
            prefs.getBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_BLUR_ANIMATION, false),
        )

        // 切到「不开启」后隐藏自定义与动画两项。
        compose.onNodeWithText("歌词模糊效果").performClick()
        compose.waitForIdle()
        compose.onNode(hasText("不开启") and isSelectable()).performClick()
        compose.waitForIdle()
        assertEquals(0, count("模糊值自定义"))
        assertEquals(0, count("歌词模糊动画"))

        // 自定义 AOD 不应包含 Standby 模糊 3 项。
        controller?.let(ComposeMainDispatcher::closeActivity)
        launch(nowPlaying = playing()) { ClassicAodSettingsPage() }
        assertEquals(0, count("歌词模糊效果"))
        assertEquals(0, count("模糊值自定义"))
        assertEquals(0, count("歌词模糊动画"))
    }

    @Test
    fun `center non duet song switch centers sample and non duet live songs while preserving live duet`() {
        val centerNonDuetText = RuntimeEnvironment.getApplication().getString(R.string.title_aod_center_non_duet_song)
        prefs.edit(commit = true) {
            putBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_DUET_LYRICS, true)
            putBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_SHOW_NEXT_LYRIC, true)
            putBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_CENTER_NON_DUET_SONG, false)
        }

        // 1. 示例歌曲：未居中时主句靠左、下句靠右；开启「非对唱歌曲恢复居中」后两行同时居中。
        launch(nowPlaying = null) { LockScreenAodSettingsPage(initialTab = 1) }
        val previewBox = compose.onNodeWithTag(AOD_PREVIEW_TEST_TAG).getUnclippedBoundsInRoot()
        val previewCenterX = (previewBox.left.value + previewBox.right.value) / 2f
        val sampleMainBefore = previewNode("星が降る夜に").getUnclippedBoundsInRoot()
        val sampleNextBefore = previewNode("君の名前を呼んだ").getUnclippedBoundsInRoot()
        assertTrue("示例主句关闭居中时应在左侧: $sampleMainBefore", sampleMainBefore.left.value < previewCenterX - 20f)
        assertTrue("示例下一句关闭居中时应在右侧: $sampleNextBefore", sampleNextBefore.right.value > previewCenterX + 20f)

        compose.onNodeWithText(centerNonDuetText).performClick()
        compose.waitForIdle()
        val sampleMainAfter = previewNode("星が降る夜に").getUnclippedBoundsInRoot()
        val sampleNextAfter = previewNode("君の名前を呼んだ").getUnclippedBoundsInRoot()
        val sampleMainCenterAfter = (sampleMainAfter.left.value + sampleMainAfter.right.value) / 2f
        val sampleNextCenterAfter = (sampleNextAfter.left.value + sampleNextAfter.right.value) / 2f
        assertEquals(previewCenterX, sampleMainCenterAfter, 6f)
        assertEquals(previewCenterX, sampleNextCenterAfter, 6f)
        controller?.let(ComposeMainDispatcher::closeActivity)

        // 2. 实时非对唱歌曲：开关关闭靠左，开启后居中。
        prefs.edit(commit = true) {
            putBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_CENTER_NON_DUET_SONG, false)
        }
        val nonDuetLive = playing().copy(
            isDuetSong = false,
            lyricAlignedRight = false,
            nextLyricAlignedRight = false,
        )
        launch(nowPlaying = nonDuetLive) { LockScreenAodSettingsPage(initialTab = 1) }
        val liveNonDuetBefore = previewNode("测试歌词第一句").getUnclippedBoundsInRoot()
        assertTrue("非对唱实时歌曲未居中时应靠左: $liveNonDuetBefore", liveNonDuetBefore.left.value < previewCenterX - 20f)

        compose.onNodeWithText(centerNonDuetText).performClick()
        compose.waitForIdle()
        val liveNonDuetAfter = previewNode("测试歌词第一句").getUnclippedBoundsInRoot()
        val liveNonDuetCenterAfter = (liveNonDuetAfter.left.value + liveNonDuetAfter.right.value) / 2f
        assertEquals(previewCenterX, liveNonDuetCenterAfter, 6f)
        controller?.let(ComposeMainDispatcher::closeActivity)

        // 3. 实时对唱歌曲：即使开启「非对唱歌曲恢复居中」，仍保持左右对唱对齐。
        val duetLive = playing().copy(
            isDuetSong = true,
            lyricAlignedRight = false,
            nextLyricAlignedRight = true,
        )
        launch(nowPlaying = duetLive) { LockScreenAodSettingsPage(initialTab = 1) }
        val duetMain = previewNode("测试歌词第一句").getUnclippedBoundsInRoot()
        val duetNext = previewNode("测试歌词第二句").getUnclippedBoundsInRoot()
        assertTrue("对唱左句应保持靠左: $duetMain", duetMain.left.value < previewCenterX - 20f)
        assertTrue("对唱右句应保持靠右: $duetNext", duetNext.right.value > previewCenterX + 20f)
    }

    @Test
    fun `standby preview renders multi line context for live and sample songs without clipping current line`() {
        prefs.edit(commit = true) {
            putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STYLE, RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY)
            putInt(
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_TRANSLATION_DISPLAY,
                RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_TRANSLATION,
            )
            putBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_DUET_LYRICS, true)
            putBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_CENTER_GROUP_VOCALS, true)
        }

        // 1. 实时多行快照（含上一句、当前句、4 句后续及对唱/合唱对齐、翻译）
        val multiLineLive = NowPlayingSnapshot(
            packageName = "com.example.player",
            isPlaying = true,
            title = "Standby 测试歌",
            artist = "测试歌手",
            lyric = "当前正在唱的一句",
            translation = "Current line translation",
            roma = "",
            nextLyric = "后续第一句右唱",
            coverKey = "key-standby",
            isDuetSong = true,
            lyricAlignedRight = false,
            lyricGroupVocals = false,
            nextLyricAlignedRight = true,
            nextLyricGroupVocals = false,
            prevLyrics = listOf(
                NowPlayingLyricLine(
                    text = "上一句真实歌词",
                    translation = "Prev line translation",
                    alignedRight = false,
                ),
            ),
            nextLyrics = listOf(
                NowPlayingLyricLine(text = "后续第一句右唱", translation = "Next 1", alignedRight = true),
                NowPlayingLyricLine(text = "后续第二句合唱", translation = "Next 2", groupVocals = true),
                NowPlayingLyricLine(text = "后续第三句", translation = "Next 3"),
                NowPlayingLyricLine(text = "后续第四句", translation = "Next 4"),
            ),
        )
        launch(nowPlaying = multiLineLive) { LockScreenAodSettingsPage(initialTab = 1) }
        val standbyBox = compose.onNodeWithTag(AOD_STANDBY_PREVIEW_TEST_TAG).getBoundsInRoot()
        assertEquals(1, previewCount("上一句真实歌词"))
        assertEquals(1, previewCount("当前正在唱的一句"))
        assertEquals(1, previewCount("Current line translation"))
        assertEquals(1, previewCount("后续第一句右唱"))
        assertEquals(1, previewCount("后续第二句合唱"))
        assertEquals(1, previewCount("后续第三句"))
        assertEquals(1, previewCount("后续第四句"))
        // 不得混入示例歌词
        assertEquals(0, previewCount("星が降る夜に"))

        val liveCurrentBounds = previewNode("当前正在唱的一句").getBoundsInRoot()
        assertTrue(
            "Standby 当前句应稳居视口内且不被裁切: current=$liveCurrentBounds standby=$standbyBox",
            liveCurrentBounds.top >= standbyBox.top && liveCurrentBounds.bottom <= standbyBox.bottom,
        )
        // 验证对唱右对齐与合唱居中（基于右侧歌词区宽度对比）
        val rightNextBounds = previewNode("后续第一句右唱").getUnclippedBoundsInRoot()
        val groupNextBounds = previewNode("后续第二句合唱").getUnclippedBoundsInRoot()
        assertTrue("对唱右句应显著偏右于左对齐当前句", rightNextBounds.right > liveCurrentBounds.right + 20.dp)
        assertTrue("合唱句应居中于左对齐当前句与右对齐句之间", groupNextBounds.left > liveCurrentBounds.left + 10.dp)
        controller?.let(ComposeMainDispatcher::closeActivity)

        // 2. 示例模式开启翻译（1.3x 字号）：上下多句与翻译均可渲染，且当前句及翻译不被裁出视口。
        launch(nowPlaying = null) { LockScreenAodSettingsPage(initialTab = 1) }
        val sampleStandbyBox = compose.onNodeWithTag(AOD_STANDBY_PREVIEW_TEST_TAG).getBoundsInRoot()
        assertEquals(1, previewCount("風が吹く街角"))
        assertEquals(1, previewCount("星が降る夜に"))
        assertEquals(1, previewCount("在星星坠落的夜晚"))
        assertEquals(1, previewCount("君の名前を呼んだ"))
        assertEquals(1, previewCount("消えない光を抱いて"))
        assertEquals(1, previewCount("夢の続きを歩こう"))
        val sampleCurrentBounds = previewNode("星が降る夜に").getBoundsInRoot()
        val sampleTransBounds = previewNode("在星星坠落的夜晚").getBoundsInRoot()
        assertTrue(
            "示例当前句应在 Standby 画布内不被裁切: $sampleCurrentBounds in $sampleStandbyBox",
            sampleCurrentBounds.top >= sampleStandbyBox.top && sampleCurrentBounds.bottom <= sampleStandbyBox.bottom,
        )
        assertTrue(
            "示例当前句翻译应在 Standby 画布内不被裁切: $sampleTransBounds in $sampleStandbyBox",
            sampleTransBounds.top >= sampleStandbyBox.top && sampleTransBounds.bottom <= sampleStandbyBox.bottom,
        )
        controller?.let(ComposeMainDispatcher::closeActivity)

        // 3. 实时纯文本单句模式（无上下文）：只展示真实当前句，不混入假示例歌词。
        val singleLineLive = NowPlayingSnapshot(
            packageName = "com.example.player",
            isPlaying = true,
            title = "纯文本歌名",
            artist = "歌手",
            lyric = "纯文本实时单句",
            translation = "",
            roma = "",
            nextLyric = "",
            coverKey = "key-text",
        )
        launch(nowPlaying = singleLineLive) { LockScreenAodSettingsPage(initialTab = 1) }
        assertEquals(1, previewCount("纯文本实时单句"))
        assertEquals(0, previewCount("風が吹く街角"))
        assertEquals(0, previewCount("星が降る夜に"))
        assertEquals(0, previewCount("消えない光を抱いて"))
    }

    @Test
    fun `standby interface clock settings support dropdown modes, multi-select extra flags with mutual exclusion, preview sync, and stay absent in classic aod`() {
        val shanghaiTz = java.util.TimeZone.getTimeZone("Asia/Shanghai")
        val fixedClockMillis = java.util.Calendar.getInstance(shanghaiTz, java.util.Locale.CHINA).apply {
            set(2026, java.util.Calendar.DECEMBER, 14, 23, 54, 8)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        val savedDefaultTz = java.util.TimeZone.getDefault()
        java.util.TimeZone.setDefault(shanghaiTz)
        try {
            controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
            controller!!.get().setContent {
                ThemeUtils.MiuixThemeWrapper {
                    CompositionLocalProvider(
                        LocalNavigator provides Navigator(mutableListOf()),
                        LocalNowPlayingOverride provides NowPlayingOverride(playing()),
                        LocalStandbyPreviewClockMillis provides { fixedClockMillis },
                        LocalStandbyPreviewIs24Hour provides true,
                    ) {
                        LockScreenAodSettingsPage()
                    }
                }
            }
            compose.waitForIdle()

            // 卡片模式下不显示 Standby「界面」分组。
            assertEquals(0, count("界面"))
            assertEquals(0, count("时间显示"))
            assertEquals(0, count("时间秒数"))
            assertEquals(0, count("额外显示"))

            // 切到全屏 Standby：「界面」分组出现，预览显示默认跟随系统（24小时制）时间 23:54，且与歌名顶栏同行对齐。
            compose.onNodeWithText("全屏Standby").performClick()
            compose.waitForIdle()
            assertEquals(1, count("界面"))
            assertEquals(1, count("时间显示"))
            assertEquals(1, count("跟随系统"))
            assertEquals(1, count("时间秒数"))
            assertEquals(1, count("额外显示"))
            assertEquals(1, previewCount("23:54"))
            val titleBounds = previewNode("测试歌名").getUnclippedBoundsInRoot()
            val clockBounds = previewNode("23:54").getUnclippedBoundsInRoot()
            val artistInitBounds = previewNode("测试歌手").getUnclippedBoundsInRoot()
            assertTrue(
                "时钟应与歌名处于同一顶栏行内: title=$titleBounds clock=$clockBounds artist=$artistInitBounds",
                clockBounds.top < artistInitBounds.top &&
                    abs(titleBounds.top.value - clockBounds.top.value) <= 6f,
            )

            // 展开「时间显示」：4 个选项均不带「（默认）」字样，切换到「12小时制」。
            compose.onNodeWithText("时间显示").performClick()
            compose.waitForIdle()
            assertEquals(0, count("跟随系统（默认）"))
            assertTrue(count("不显示") >= 2)
            assertTrue(count("跟随系统") >= 2)
            assertEquals(1, count("12小时制"))
            assertEquals(1, count("24小时制"))
            compose.onNodeWithText("12小时制").performClick()
            compose.waitForIdle()
            assertEquals(
                RootConstants.STANDBY_CLOCK_MODE_12H,
                prefs.getInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_MODE, -1),
            )
            assertEquals(1, previewCount("下午 11:54"))

            // 开启「时间秒数」。
            compose.onNodeWithText("时间秒数").performClick()
            compose.waitForIdle()
            assertEquals(
                true,
                prefs.getBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_SHOW_SECONDS, false),
            )
            assertEquals(1, previewCount("下午 11:54:08"))

            // 打开「额外显示」多选列表：连续点击不收起，且「日期」与「月日」互斥；按「日期/月日 → 星期 → 农历」单空格拼接。
            compose.onNodeWithText("额外显示").performClick()
            compose.waitForIdle()
            compose.onNodeWithText("日期").performClick()
            compose.waitForIdle()
            assertEquals(
                RootConstants.STANDBY_CLOCK_EXTRA_DATE,
                prefs.getInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_EXTRA_FLAGS, -1),
            )
            assertEquals(1, previewCount("14日"))
            // 多选弹窗保持展开，点击「月日」会自动互斥取消「日期」。
            compose.onNodeWithText("月日").performClick()
            compose.waitForIdle()
            assertEquals(
                RootConstants.STANDBY_CLOCK_EXTRA_MONTH_DAY,
                prefs.getInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_EXTRA_FLAGS, -1),
            )
            assertEquals(1, previewCount("12月14日"))
            // 继续勾选「农历」和「星期」，预览单行拼接为「12月14日 周一 冬月初六」，并与歌手行同行对齐。
            compose.onNodeWithText("农历").performClick()
            compose.waitForIdle()
            assertEquals(1, previewCount("12月14日 冬月初六"))
            compose.onNodeWithText("星期").performClick()
            compose.waitForIdle()
            assertEquals(
                RootConstants.STANDBY_CLOCK_EXTRA_MONTH_DAY or
                    RootConstants.STANDBY_CLOCK_EXTRA_LUNAR or
                    RootConstants.STANDBY_CLOCK_EXTRA_WEEKDAY,
                prefs.getInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_EXTRA_FLAGS, -1),
            )
            assertEquals(1, count("月日、农历、星期"))
            assertEquals(1, previewCount("12月14日 周一 冬月初六"))
            val artistBounds = previewNode("测试歌手").getUnclippedBoundsInRoot()
            val extraBounds = previewNode("12月14日 周一 冬月初六").getUnclippedBoundsInRoot()
            assertEquals(artistBounds.top.value, extraBounds.top.value, 6f)

            // 点击弹窗外关闭弹窗（或按返回），再将「时间显示」切为「不显示」，隐藏子项与预览时钟。
            compose.onNodeWithText("时间显示").performClick()
            compose.waitForIdle()
            // 先把额外显示弹窗关闭后再切时间显示；若点「时间显示」时仅关闭了 popup，则再点一次展开「时间显示」。
            if (compose.onAllNodesWithText("24小时制").fetchSemanticsNodes().isEmpty()) {
                compose.onNodeWithText("时间显示").performClick()
                compose.waitForIdle()
            }
            compose.onNode(hasText("不显示") and isSelectable()).performClick()
            compose.waitForIdle()
            assertEquals(0, count("时间秒数"))
            assertEquals(0, count("额外显示"))
            assertEquals(0, previewCount("下午 11:54:08"))
            assertEquals(0, previewCount("12月14日 周一 冬月初六"))

            // 自定义 AOD 不包含上述设置。
            controller?.let(ComposeMainDispatcher::closeActivity)
            launch(nowPlaying = playing()) { ClassicAodSettingsPage() }
            assertEquals(0, count("界面"))
            assertEquals(0, count("时间显示"))
            assertEquals(0, count("时间秒数"))
            assertEquals(0, count("额外显示"))
        } finally {
            java.util.TimeZone.setDefault(savedDefaultTz)
        }
    }

    @Test
    fun `standby notification card supports modes, whitelist navigation with count sync, preview playback, and stop`() {
        val backStack = mutableListOf<NavKey>()
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(
                    LocalNavigator provides Navigator(backStack),
                    LocalNowPlayingOverride provides NowPlayingOverride(playing()),
                ) {
                    LockScreenAodSettingsPage()
                }
            }
        }
        compose.waitForIdle()

        // 卡片模式下不显示通知提醒卡片。
        assertEquals(0, count("通知提醒"))
        assertEquals(0, count("应用白名单"))
        assertEquals(0, count("预览通知效果"))

        // 切到全屏 Standby：「通知提醒」独立卡片位于时间设置卡下方，默认不显示，子项收起。
        compose.onNodeWithText("全屏Standby").performClick()
        compose.waitForIdle()
        assertEquals(1, count("通知提醒"))
        assertEquals(0, count("应用白名单"))
        assertEquals(0, count("预览通知效果"))
        val clockRowBounds = compose.onNodeWithText("时间显示").getUnclippedBoundsInRoot()
        val notifRowBounds = compose.onNodeWithText("通知提醒").getUnclippedBoundsInRoot()
        assertTrue(
            "通知提醒独立卡片应位于时间设置卡下方: clock=$clockRowBounds notif=$notifRowBounds",
            notifRowBounds.top > clockRowBounds.bottom,
        )

        // 展开「通知提醒」，选项不含「（默认）」字样；选中「仅图标与应用名」。
        compose.onNodeWithText("通知提醒").performClick()
        compose.waitForIdle()
        assertEquals(0, count("不显示（默认）"))
        assertEquals(1, count("仅图标与应用名"))
        assertEquals(1, count("显示通知内容"))
        compose.onNodeWithText("仅图标与应用名").performClick()
        compose.waitForIdle()
        assertEquals(
            RootConstants.STANDBY_NOTIFICATION_MODE_ICON_AND_APP,
            prefs.getInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NOTIFICATION_MODE, -1),
        )
        assertEquals(1, count("应用白名单"))
        assertEquals(1, count("未选择"))
        assertEquals(1, count("预览通知效果"))

        // 点击「应用白名单」跳转白名单子页。
        compose.onNodeWithText("应用白名单").performClick()
        compose.waitForIdle()
        assertEquals(Route.StandbyNotificationWhitelist, backStack.last())

        // 白名单偏好变更后，设置页右侧计数实时同步。
        prefs.edit(commit = true) {
            putStringSet(
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NOTIFICATION_APP_WHITELIST,
                setOf("com.tencent.mm", "com.eg.android.AlipayGphone"),
            )
        }
        compose.waitForIdle()
        assertEquals(1, count("已选 2 个应用"))

        // 在「仅图标与应用名」模式下点击「预览通知效果」，演示隐私模式（只显示应用名，不显示联系人/正文）。
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("预览通知效果").performClick()
        compose.mainClock.advanceTimeBy(StandbyNotificationPolicy.ENTER_DURATION_MS + 200L)
        compose.waitForIdle()
        compose.onNodeWithTag(AOD_STANDBY_NOTIFICATION_PREVIEW_TEST_TAG).assertExists()
        assertEquals(1, previewCount("信息"))
        assertEquals(0, previewCount("林间微风"))

        // 切回「不显示」立即停止预览（保持 autoAdvance = false，避免空转等待完整 3s 动画）。
        compose.onNodeWithText("通知提醒").performClick()
        compose.mainClock.advanceTimeBy(300L)
        compose.waitForIdle()
        compose.onNode(hasText("不显示") and isSelectable()).performClick()
        compose.mainClock.advanceTimeBy(300L)
        compose.waitForIdle()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodes(hasTestTag(AOD_STANDBY_NOTIFICATION_PREVIEW_TEST_TAG)).fetchSemanticsNodes().size)
        assertEquals(0, count("应用白名单"))
        assertEquals(0, count("预览通知效果"))

        // 切到「显示通知内容」并预览：
        // 1) 默认竖屏预览（AUTO + 竖屏配置）仅显示单阶段居中头像 + 标题 + 正文，不进入二阶段（无「信息 · 刚刚」）。
        compose.onNodeWithText("通知提醒").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("显示通知内容").performClick()
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText("预览通知效果").performClick()
        val twoStage = StandbyNotificationPolicy.buildTimeline(supportsStageTwo = true)
        compose.mainClock.advanceTimeBy(twoStage.stageTwoHoldStartMs + 200L)
        compose.waitForIdle()
        compose.onNodeWithTag(AOD_STANDBY_NOTIFICATION_PREVIEW_TEST_TAG).assertExists()
        assertEquals(0, previewCount("信息 · 刚刚"))
        assertEquals(1, previewCount("林间微风"))
        assertEquals(1, previewCount("今晚一起去听音乐会吗？演出八点半开始，别忘了带耳机。"))

        // 2) 切换到「横屏」后，预览保留原有二阶段（「信息 · 刚刚」+ 标题 + 正文），最后切回「歌词卡片」立即停止。
        compose.onNodeWithText("Standby方向").performClick()
        compose.mainClock.advanceTimeBy(300L)
        compose.waitForIdle()
        compose.onNode(hasText("横屏") and isSelectable()).performClick()
        compose.mainClock.advanceTimeBy(twoStage.stageTwoHoldStartMs + 500L)
        compose.waitForIdle()
        compose.onNodeWithTag(AOD_STANDBY_NOTIFICATION_PREVIEW_TEST_TAG).assertExists()
        assertEquals(1, previewCount("信息 · 刚刚"))
        assertEquals(1, previewCount("林间微风"))
        assertEquals(1, previewCount("今晚一起去听音乐会吗？演出八点半开始，别忘了带耳机。"))

        compose.onNodeWithText("歌词卡片").performClick()
        compose.mainClock.advanceTimeBy(400L)
        compose.waitForIdle()
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodes(hasTestTag(AOD_STANDBY_NOTIFICATION_PREVIEW_TEST_TAG)).fetchSemanticsNodes().size)
        assertEquals(0, count("通知提醒"))

        // 自定义 AOD 不包含上述设置。
        controller?.let(ComposeMainDispatcher::closeActivity)
        launch(nowPlaying = playing()) { ClassicAodSettingsPage() }
        assertEquals(0, count("通知提醒"))
        assertEquals(0, count("应用白名单"))
        assertEquals(0, count("预览通知效果"))
    }

    @Test
    fun `standby notification whitelist page starts empty without top notice`() {
        launch { StandbyNotificationWhitelistPage() }
        assertEquals(0, count("仅已勾选的应用会在全屏 Standby 下弹出通知提醒"))
        assertEquals(1, count("已启用"))
        assertEquals(1, count("未启用"))
        assertTrue(
            StringSetPreferences.read(
                prefs,
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NOTIFICATION_APP_WHITELIST,
                emptySet(),
            ).orEmpty().isEmpty(),
        )
    }

    @Test
    fun `standby notification preview keeps flow background unscaled without black border on all four edges`() {
        val brightCover = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(AndroidColor.rgb(255, 190, 90))
        }
        val brightPlaying = playing().copy(cover = brightCover)
        prefs.edit(commit = true) {
            putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STYLE, RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY)
            putInt(
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NOTIFICATION_MODE,
                RootConstants.STANDBY_NOTIFICATION_MODE_ICON_AND_APP,
            )
        }
        val holdElapsedMs = StandbyNotificationPolicy.ENTER_DURATION_MS + 100f
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller!!.get()
        activity.setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(
                    LocalNavigator provides Navigator(mutableListOf()),
                    LocalNowPlayingOverride provides NowPlayingOverride(brightPlaying),
                    LocalStandbyNotificationPreviewElapsedMs provides holdElapsedMs,
                ) {
                    LockScreenAodSettingsPage()
                }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("预览通知效果").performClick()
        repeat(4) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            compose.waitForIdle()
        }
        val standbyNode = compose.onNodeWithTag(AOD_STANDBY_PREVIEW_TEST_TAG, useUnmergedTree = true)
            .assertIsDisplayed()
            .fetchSemanticsNode()
        val standbyBounds: Rect = standbyNode.boundsInWindow
        compose.onNodeWithTag(AOD_STANDBY_NOTIFICATION_PREVIEW_TEST_TAG).assertExists()

        val screen = WindowScreenshot.capture(activity)
        val left = standbyBounds.left.roundToInt().coerceIn(0, screen.width - 1)
        val top = standbyBounds.top.roundToInt().coerceIn(0, screen.height - 1)
        val right = standbyBounds.right.roundToInt().coerceIn(left + 1, screen.width)
        val bottom = standbyBounds.bottom.roundToInt().coerceIn(top + 1, screen.height)
        val midX = (left + right) / 2
        val midY = (top + bottom) / 2

        fun maxChannel(pixel: Int): Int = maxOf(
            AndroidColor.red(pixel),
            AndroidColor.green(pixel),
            AndroidColor.blue(pixel),
        )

        // 若背景错误套用 0.935f 景深缩放，四周会缩进 >=3.25%，紧贴 4 条画布边缘 2px 内采样必为纯黑 (0,0,0)。
        val edgeSamples = mapOf(
            "top" to screen.getPixel(midX, (top + 2).coerceAtMost(bottom - 1)),
            "bottom" to screen.getPixel(midX, (bottom - 3).coerceAtLeast(top)),
            "left" to screen.getPixel((left + 2).coerceAtMost(right - 1), midY),
            "right" to screen.getPixel((right - 3).coerceAtLeast(left), midY),
        )
        edgeSamples.forEach { (edge, pixel) ->
            val maxRgb = maxChannel(pixel)
            assertTrue(
                "Standby 通知预览激活期 $edge 边缘像素不得因背景内缩出现纯黑边: " +
                    "rgb=(${AndroidColor.red(pixel)},${AndroidColor.green(pixel)},${AndroidColor.blue(pixel)}) " +
                    "bounds=$standbyBounds",
                maxRgb > 10,
            )
        }
    }

    @Test
    fun `standby orientation card appears directly above animated cover card with auto portrait landscape options`() {
        prefs.edit(commit = true) {
            putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STYLE, RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY)
        }
        launch { LockScreenAodSettingsPage() }

        val orientationLabel = RuntimeEnvironment.getApplication().getString(R.string.title_aod_standby_orientation)
        val animatedCoverLabel = RuntimeEnvironment.getApplication().getString(R.string.title_aod_standby_animated_cover)
        val autoLabel = RuntimeEnvironment.getApplication().getString(R.string.option_aod_standby_orientation_auto)
        val portraitLabel = RuntimeEnvironment.getApplication().getString(R.string.option_aod_standby_orientation_portrait)
        val landscapeLabel = RuntimeEnvironment.getApplication().getString(R.string.option_aod_standby_orientation_landscape)

        val orientationBounds = compose.onNodeWithText(orientationLabel).getUnclippedBoundsInRoot()
        val animatedBounds = compose.onNodeWithText(animatedCoverLabel).getUnclippedBoundsInRoot()
        assertTrue(orientationBounds.top < animatedBounds.top)
        assertEquals(1, count(autoLabel))

        compose.onNodeWithText(orientationLabel).performClick()
        compose.waitForIdle()
        assertTrue(count(autoLabel) >= 1)
        assertEquals(1, count(portraitLabel))
        assertEquals(1, count(landscapeLabel))

        compose.onNodeWithText(portraitLabel).performClick()
        compose.waitForIdle()
        assertEquals(
            RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT,
            prefs.getInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ORIENTATION, -1),
        )
    }

    @Test
    fun `standby animated cover card renders above time card and updates full-height preview without black borders`() {
        val brightCover = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(AndroidColor.rgb(255, 190, 90))
        }
        val brightPlaying = playing().copy(cover = brightCover)
        prefs.edit(commit = true) {
            putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STYLE, RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY)
            putInt(
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ORIENTATION,
                RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE,
            )
        }
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller!!.get()
        activity.setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(
                    LocalNavigator provides Navigator(mutableListOf()),
                    LocalNowPlayingOverride provides NowPlayingOverride(brightPlaying),
                ) {
                    LockScreenAodSettingsPage()
                }
            }
        }
        compose.waitForIdle()

        val animatedCoverLabel = RuntimeEnvironment.getApplication().getString(R.string.title_aod_standby_animated_cover)
        val animatedCoverSummary = RuntimeEnvironment.getApplication().getString(R.string.summary_aod_standby_animated_cover)
        val clockModeLabel = RuntimeEnvironment.getApplication().getString(R.string.title_aod_standby_clock_mode)
        val offLabel = RuntimeEnvironment.getApplication().getString(R.string.option_aod_standby_animated_cover_off)
        val onLabel = RuntimeEnvironment.getApplication().getString(R.string.option_aod_standby_animated_cover_on)
        val alwaysLabel = RuntimeEnvironment.getApplication().getString(R.string.option_aod_standby_animated_cover_always)

        val animatedBounds = compose.onNodeWithText(animatedCoverLabel).getUnclippedBoundsInRoot()
        val clockBounds = compose.onNodeWithText(clockModeLabel).getUnclippedBoundsInRoot()
        assertTrue(animatedBounds.top < clockBounds.top)
        assertEquals(1, count(animatedCoverSummary))
        assertEquals(1, count(offLabel))

        compose.onNodeWithText(animatedCoverLabel).performClick()
        compose.waitForIdle()
        assertTrue(count(offLabel) >= 1)
        assertEquals(1, count(onLabel))
        assertEquals(1, count(alwaysLabel))
        assertEquals(0, count("非动态封面也使用该样式"))

        compose.onNodeWithText(onLabel).performClick()
        compose.waitForIdle()
        assertEquals(
            RootConstants.AOD_STANDBY_ANIMATED_COVER_ON,
            prefs.getInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ANIMATED_COVER, -1),
        )
        val onStandbyNode = compose.onNodeWithTag(AOD_STANDBY_PREVIEW_TEST_TAG, useUnmergedTree = true)
            .assertIsDisplayed()
            .fetchSemanticsNode()
        val onBounds: Rect = onStandbyNode.boundsInWindow
        val onScreen = WindowScreenshot.capture(activity)
        val onRegion = android.graphics.Bitmap.createBitmap(
            onScreen,
            onBounds.left.roundToInt().coerceIn(0, onScreen.width - 1),
            onBounds.top.roundToInt().coerceIn(0, onScreen.height - 1),
            (onBounds.right.roundToInt() - onBounds.left.roundToInt()).coerceAtLeast(1),
            (onBounds.bottom.roundToInt() - onBounds.top.roundToInt()).coerceAtLeast(1),
        )

        compose.onNodeWithText(animatedCoverLabel).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(alwaysLabel).performClick()
        compose.waitForIdle()
        assertEquals(
            RootConstants.AOD_STANDBY_ANIMATED_COVER_ALWAYS,
            prefs.getInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ANIMATED_COVER, -1),
        )

        val standbyNode = compose.onNodeWithTag(AOD_STANDBY_PREVIEW_TEST_TAG, useUnmergedTree = true)
            .assertIsDisplayed()
            .fetchSemanticsNode()
        val standbyBounds: Rect = standbyNode.boundsInWindow
        val screen = WindowScreenshot.capture(activity)
        val left = standbyBounds.left.roundToInt().coerceIn(0, screen.width - 1)
        val top = standbyBounds.top.roundToInt().coerceIn(0, screen.height - 1)
        val right = standbyBounds.right.roundToInt().coerceIn(left + 1, screen.width)
        val bottom = standbyBounds.bottom.roundToInt().coerceIn(top + 1, screen.height)
        val alwaysRegion = android.graphics.Bitmap.createBitmap(
            screen,
            left,
            top,
            (right - left).coerceAtLeast(1),
            (bottom - top).coerceAtLeast(1),
        )
        assertTrue(
            "「开启」与「始终」预览像素应完全一致",
            onRegion.sameAs(alwaysRegion),
        )
        val midY = (top + bottom) / 2
        val leftCutoutPixel = screen.getPixel((left + 4).coerceAtMost(right - 1), midY)
        assertTrue(
            "方案 C 全高态左侧摄像头区应由不透明渐进模糊封面完全覆盖（不露流光也不现黑底）",
            AndroidColor.red(leftCutoutPixel) > 120 && AndroidColor.green(leftCutoutPixel) > 80,
        )
    }

    @Test
    fun `standby lock screen cover tap card sits below animated cover and reveals prevent screen off and exit mode when enabled`() {
        prefs.edit(commit = true) {
            putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STYLE, RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY)
        }
        launch { LockScreenAodSettingsPage() }

        val animatedBounds = compose.onNodeWithText("动态封面").getUnclippedBoundsInRoot()
        val coverTapBounds = compose.onNodeWithText("锁屏封面点击进入Standby").getUnclippedBoundsInRoot()
        val clockBounds = compose.onNodeWithText("时间显示").getUnclippedBoundsInRoot()
        assertTrue(coverTapBounds.top > animatedBounds.bottom)
        assertTrue(coverTapBounds.bottom < clockBounds.top)

        // 主开关默认关闭，子项不展开。
        assertEquals(0, count("阻止锁屏状态下Standby息屏"))
        assertEquals(0, count("退出方式"))
        assertEquals(
            false,
            prefs.getBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_LOCK_SCREEN_COVER_TAP, false),
        )

        // 开启主开关后展开两个子设置，且默认值分别为关闭和点击封面。
        compose.onNodeWithText("锁屏封面点击进入Standby").performClick()
        compose.waitForIdle()
        assertEquals(
            true,
            prefs.getBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_LOCK_SCREEN_COVER_TAP, false),
        )
        assertEquals(1, count("阻止锁屏状态下Standby息屏"))
        assertEquals(1, count("退出方式"))
        assertEquals(1, count("点击封面"))
        assertEquals(
            false,
            prefs.getBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_PREVENT_SCREEN_OFF, false),
        )
        assertEquals(
            RootConstants.AOD_STANDBY_MANUAL_EXIT_COVER_TAP,
            prefs.getInt(
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_MANUAL_EXIT_MODE,
                RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_MANUAL_EXIT_MODE,
            ),
        )

        // 开启防息屏子开关并切换三种退出方式。
        compose.onNodeWithText("阻止锁屏状态下Standby息屏").performClick()
        compose.waitForIdle()
        assertEquals(
            true,
            prefs.getBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_PREVENT_SCREEN_OFF, false),
        )

        compose.onNodeWithText("退出方式").performClick()
        compose.waitForIdle()
        assertEquals(1, count("点击任意位置"))
        assertEquals(1, count("双击任意位置"))

        compose.onNodeWithText("点击任意位置").performClick()
        compose.waitForIdle()
        assertEquals(
            RootConstants.AOD_STANDBY_MANUAL_EXIT_ANY_TAP,
            prefs.getInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_MANUAL_EXIT_MODE, -1),
        )

        compose.onNodeWithText("退出方式").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("双击任意位置").performClick()
        compose.waitForIdle()
        assertEquals(
            RootConstants.AOD_STANDBY_MANUAL_EXIT_DOUBLE_TAP,
            prefs.getInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_MANUAL_EXIT_MODE, -1),
        )
    }

    @Test
    fun `standby no lyric card hides legacy toggle enforces mutual exclusion and preserves widgets across style switch`() {
        prefs.edit(commit = true) {
            putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STYLE, RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY)
            putBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_HIDE_PURE_MUSIC_PLACEHOLDER, true)
        }
        launch { LockScreenAodSettingsPage() }

        compose.onNodeWithText("歌词").performClick()
        compose.waitForIdle()

        // 全屏 Standby 下隐藏旧开关（但保留存值），并在下面显示新卡片
        assertEquals(0, count("纯音乐隐藏占位歌词"))
        assertTrue(
            prefs.getBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_HIDE_PURE_MUSIC_PLACEHOLDER, false),
        )
        assertEquals(1, count("无词状态显示样式"))
        assertEquals(1, count("极简显示"))
        assertEquals(1, count("小组件展示"))
        assertEquals(1, count("不展示"))

        // 多选互斥：勾选「音频律动」与「进度条」，再勾选「不展示」清零
        compose.onNodeWithText("小组件展示").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("音频律动").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("进度条").performClick()
        compose.waitForIdle()
        val expectedBoth = RootConstants.STANDBY_NO_LYRIC_WIDGET_AUDIO_RHYTHM or
            RootConstants.STANDBY_NO_LYRIC_WIDGET_PROGRESS_BAR
        assertEquals(
            expectedBoth,
            prefs.getInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_WIDGETS, -1),
        )

        // 切至「退出Standby」隐藏子设置但保留小组件选择
        compose.runOnUiThread { controller!!.get().onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        compose.onNodeWithText("无词状态显示样式").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("退出Standby").performClick()
        compose.waitForIdle()
        assertEquals(0, count("小组件展示"))
        assertEquals(
            expectedBoth,
            prefs.getInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_WIDGETS, -1),
        )

        // 切回「极简显示」恢复显示原有选择
        compose.onNodeWithText("无词状态显示样式").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("极简显示").performClick()
        compose.waitForIdle()
        assertEquals(1, count("小组件展示"))
        assertEquals(
            expectedBoth,
            prefs.getInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_WIDGETS, -1),
        )

        // 选「不展示」清空其他项
        compose.onNodeWithText("小组件展示").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("不展示").performClick()
        compose.waitForIdle()
        assertEquals(
            RootConstants.STANDBY_NO_LYRIC_WIDGET_NONE,
            prefs.getInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_WIDGETS, -1),
        )
    }

    @Test
    fun `non standby style keeps legacy pure music toggle and hides standby no lyric card`() {
        prefs.edit(commit = true) {
            putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STYLE, RootConstants.LOCK_SCREEN_AOD_STYLE_CARD)
        }
        launch { LockScreenAodSettingsPage() }

        compose.onNodeWithText("歌词").performClick()
        compose.waitForIdle()

        assertEquals(1, count("纯音乐隐藏占位歌词"))
        assertEquals(0, count("无词状态显示样式"))
        assertEquals(0, count("小组件展示"))
    }
}
