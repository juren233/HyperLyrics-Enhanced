/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.IslandNextLineMode
import com.juren233.hyperlyricsenhanced.common.IslandRealRhythmConfig
import com.juren233.hyperlyricsenhanced.common.IslandSystemColors
import com.juren233.hyperlyricsenhanced.common.PrefsBridge
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.lyric.view.yoyo.YoYoPresets
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.WindowScreenshot
import com.juren233.hyperlyricsenhanced.ui.component.TOP_BAR_BOTTOM_CONTENT_TEST_TAG
import com.juren233.hyperlyricsenhanced.ui.component.TopBarTabsContentSpacing
import com.juren233.hyperlyricsenhanced.ui.navigation.LocalNavigator
import com.juren233.hyperlyricsenhanced.ui.navigation.Navigator
import com.juren233.hyperlyricsenhanced.ui.navigation.Route
import com.juren233.hyperlyricsenhanced.ui.page.HookSettingsPage
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.COMPACT_ISLAND_WIDTH
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.GlowColorSwatchDot
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.HyperIslandWorkspaceTab
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.INTERLUDE_BOTH_ISLAND_WIDTH
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.ISLAND_WIDTH
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.InterludeRightSchematic
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.IslandCapsuleShape
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.IslandSampleCover
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.LyricModeSchematic
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.NEXT_LINE_ISLAND_WIDTH
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.NextLyricPositionSchematic
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.NextSongPreviewSchematic
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.PureMusicModeSchematic
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.display.LYRIC_DISPLAY_PREVIEW_TEST_TAG
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.LocalNowPlayingOverride
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.NowPlayingOverride
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.display.LyricDisplayPage
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.scroll.LyricScrollPage
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.translation.LyricTranslationPage
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.verbatim.VerbatimLyricPage
import com.juren233.hyperlyricsenhanced.ui.page.hyperIslandTabListTestTag
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import java.io.File
import java.time.Duration
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
import top.yukonga.miuix.kmp.nav.core.NavKey

/** 4 标签工作台与精修子页的界面结构、显隐条件和点按写入（需要 -PhleTestResources）。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h2400dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HyperIslandWorkspaceUiTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var context: Context
    private lateinit var prefs: SharedPreferences
    private var controller: ActivityController<ComponentActivity>? = null
    private val backStack = mutableListOf<NavKey>(Route.HookSettings)

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        prefs = context.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit(commit = true) { clear() }
        PrefsBridge.init(context)
    }

    @After
    fun tearDown() {
        compose.mainClock.autoAdvance = true
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
        assertNull("Compose 主线程调度器还有没跑的任务", ComposeMainDispatcher.pendingWork())
    }

    private fun show(content: @Composable () -> Unit) {
        assumeTrue(runCatching { context.getString(R.string.tab_island_layout) }.isSuccess)
        val activityController = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller = activityController
        activityController.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(
                    LocalNavigator provides Navigator(backStack),
                    // 预览一律按「没在播放」显示示例内容，不向系统界面请求当前播放。
                    LocalNowPlayingOverride provides NowPlayingOverride(null),
                    content = content,
                )
            }
        }
        compose.waitForIdle()
    }

    private fun openTab(label: String) {
        compose.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and hasAnyDescendant(hasText(label)),
            useUnmergedTree = true,
        ).performClick()
        compose.waitForIdle()
    }

    private fun scrollTo(tab: HyperIslandWorkspaceTab, text: String) {
        compose.onNodeWithTag(hyperIslandTabListTestTag(tab)).performScrollToNode(hasText(text))
        compose.waitForIdle()
    }

    private fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    private fun click(text: String) {
        compose.onNodeWithText(text).performClick()
        compose.waitForIdle()
    }

    /** 点可视化选项（同名文字还可能是某个下拉的当前值）。 */
    private fun pickOption(label: String) {
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton) and hasText(label))
            .performClick()
        compose.waitForIdle()
    }

    @Test
    fun workspace_hasFourTabs_andLayoutTabHoldsModeAndLength() {
        show { HookSettingsPage() }

        listOf("超级岛歌词", "显示模式", "单侧滚动", "全岛滚动", "对半分离", "横屏状态").forEach {
            assertTrue(it, count(it) > 0)
        }
        listOf("组件", "场景").forEach { assertTrue(it, count(it) > 0) }
        // 默认单侧滚动：左右内容紧跟模式，与下方「内容内边距」各自标题共出现两次。
        assertEquals(2, count("左侧内容"))
        assertEquals(2, count("右侧内容"))
        // 「单侧长度上限」选择列表收起时只显示当前值「自定义」。
        assertEquals(0, count("跟随时间位置"))
        assertEquals(1, count("自定义"))
        // 纯文字旧入口与旧开关不再出现；页标题不再带「配置」与副标题，内容标题不再带「超级岛」前缀。
        assertEquals(0, count("超级岛左侧内容"))
        assertEquals(0, count("超级岛右侧内容"))
        assertEquals(0, count("动态上限调节"))
        assertEquals(0, count("超级岛"))
        assertEquals(0, count("超级岛歌词配置"))
        assertEquals(0, count("暂停或切换音乐后生效"))

        click("全岛滚动")
        compose.onNodeWithText("全岛滚动").assertIsSelected()
        assertEquals(RootConstants.HOOK_LYRIC_MODE_FULL_ISLAND, prefs.getInt(RootConstants.KEY_HOOK_LYRIC_MODE, -1))
        // 全岛滚动隐藏单侧内容下拉，仅保留下方「内容内边距」的左右两项。
        assertEquals(1, count("左侧内容"))
        assertEquals(1, count("右侧内容"))
    }

    @Test
    fun optionTiles_ofOneRowShareOneHeightAroundTheirDrawings() {
        show { HookSettingsPage() }
        assertTileHeights(listOf("单侧滚动", "全岛滚动", "对半分离"), 55f..95f)
        openTab("组件")
        // 封面样式两列横排：同一行的两格等高；「应用 logo」带两行副标题，它那一行整行跟着长高。
        assertTileHeights(listOf("默认", "圆形"), 45f..62f)
        assertTileHeights(listOf("旋转圆形", "渐变封面"), 45f..62f)
        assertTileHeights(listOf("应用图标", "应用 logo"), 45f..90f)
    }

    private fun assertTileHeights(labels: List<String>, expected: ClosedFloatingPointRange<Float>) {
        val heights = labels.map { label ->
            val bounds = compose
                .onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton) and hasText(label))
                .getUnclippedBoundsInRoot()
            (bounds.bottom - bounds.top).value
        }
        heights.forEach { assertTrue("$labels 高度 $heights", it in expected) }
        assertEquals("$labels 高度 $heights", 0f, heights.max() - heights.min(), 0.5f)
    }

    @Test
    fun sideLengthLimit_isASelectionListStoredInTheOldKey() {
        show { HookSettingsPage() }

        // 「单侧长度上限」是选择列表，收起时只显示当前值；不再有可拖动的分段滑块。
        sideLengthLimitList().assertIsDisplayed()
        assertEquals(0, count("跟随时间位置"))
        assertEquals(0, segmentCount("跟随时间位置") + segmentCount("自定义"))
        assertEquals(1, count("单侧长度"))

        pickSideLengthLimit("跟随时间位置")
        assertTrue(prefs.getBoolean(RootConstants.KEY_HOOK_ISLAND_DYNAMIC_LIMIT, false))
        assertEquals(1, count("跟随时间位置"))
        assertEquals(0, count("单侧长度"))

        pickSideLengthLimit("自定义")
        assertFalse(prefs.getBoolean(RootConstants.KEY_HOOK_ISLAND_DYNAMIC_LIMIT, true))
        assertEquals(1, count("自定义"))
        assertEquals(1, count("单侧长度"))
    }

    @Test
    fun sideLengthLimit_listShowsTheValueSavedBeforeTheChange() {
        // 改成选择列表前存下的「跟随时间位置」（旧键 true）照样读出来。
        prefs.edit(commit = true) { putBoolean(RootConstants.KEY_HOOK_ISLAND_DYNAMIC_LIMIT, true) }
        show { HookSettingsPage() }

        sideLengthLimitList().assert(hasAnyDescendant(hasText("跟随时间位置")))
        assertEquals(0, count("自定义"))
        assertEquals(0, count("单侧长度"))
    }

    private fun sideLengthLimitList() = compose.onNode(
        SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.DropdownList) and
            hasAnyDescendant(hasText("单侧长度上限")),
        useUnmergedTree = true,
    )

    private fun pickSideLengthLimit(label: String) {
        sideLengthLimitList().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText(label)
            .fetchSemanticsNodes()
            .let { assumeTrue("下拉菜单没弹出来", it.isNotEmpty()) }
        // 弹出的列表在最后；当前值本身也可能同名。
        compose.onAllNodesWithText(label).let { nodes ->
            nodes[nodes.fetchSemanticsNodes().size - 1].performClick()
        }
        compose.waitForIdle()
    }

    private fun segmentCount(label: String) = compose.onAllNodes(
        SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and hasAnyDescendant(hasText(label)),
        useUnmergedTree = true,
    ).fetchSemanticsNodes().size

    @Test
    fun glowSwatches_showTheColorsSystemUiDraws_withoutRings() {
        show {
            Column {
                listOf(
                    RootConstants.ISLAND_PROGRESS_COLOR_MODE_SYSTEM_BLUE,
                    RootConstants.ISLAND_PROGRESS_COLOR_MODE_MONET,
                    RootConstants.ISLAND_PROGRESS_COLOR_MODE_COVER,
                ).forEach { mode -> Box(Modifier.testTag("swatch_$mode")) { GlowColorSwatchDot(mode) } }
            }
        }
        val screen = WindowScreenshot.capture(controller!!.get())
        mapOf(
            RootConstants.ISLAND_PROGRESS_COLOR_MODE_SYSTEM_BLUE to IslandSystemColors.PROGRESS_BLUE,
            RootConstants.ISLAND_PROGRESS_COLOR_MODE_MONET to context.getColor(android.R.color.system_accent1_200),
            RootConstants.ISLAND_PROGRESS_COLOR_MODE_COVER to IslandSampleCover.Primary.toArgb(),
        ).forEach { (mode, expected) ->
            val bounds = compose.onNodeWithTag("swatch_$mode").fetchSemanticsNode().boundsInWindow
            // 圆心与贴近圆边处都是纯色：圆点直径就是 26dp 画布，没有另一圈描边。
            listOf(0f, 0.47f).forEach { fromCenter ->
                val x = (bounds.center.x + bounds.width * fromCenter).toInt()
                val y = bounds.center.y.toInt()
                assertColor("色板 $mode 偏离圆心 $fromCenter", expected, screen.getPixel(x, y))
            }
        }
    }

    @Test
    fun glowColorOptions_areTwoColumnsOfDotThenBodyText() {
        show { HookSettingsPage() }
        openTab("组件")
        scrollTo(HyperIslandWorkspaceTab.Components, "进度条颜色")
        val labels = listOf("不开启", "系统蓝", "莫奈取色", "封面色", "封面渐变色", "自定义")
        fun tile(label: String) = compose
            .onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton) and hasText(label))
            .getUnclippedBoundsInRoot()
        val tiles = labels.map(::tile)
        // 两列三行：成对同行、同宽，三行依次向下。
        tiles.chunked(2).forEach { (left, right) ->
            assertEquals(left.top.value, right.top.value, 0.5f)
            assertTrue(left.right < right.left)
            assertEquals((left.right - left.left).value, (right.right - right.left).value, 1f)
            assertTrue("两列的格子应是宽的横条：$left", (left.right - left.left).value > 140f)
        }
        assertEquals(3, tiles.map { it.top }.distinct().size)
        var bodySize = TextUnit.Unspecified
        labels.forEachIndexed { index, label ->
            val matcher = hasText(label) and hasAnyAncestor(
                SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton),
            )
            val node = compose.onNode(matcher, useUnmergedTree = true)
            val text = node.getUnclippedBoundsInRoot()
            val box = tiles[index]
            // 左边让出内边距 12、色点 26 与间距 10；文字在格内垂直居中。
            assertEquals(label, 48f, (text.left - box.left).value, 1f)
            assertEquals(label, ((box.top + box.bottom) / 2).value, ((text.top + text.bottom) / 2).value, 1f)
            val layouts = mutableListOf<TextLayoutResult>()
            node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            bodySize = layouts.single().layoutInput.style.fontSize
            assertEquals(label, 14f, bodySize.value, 0.01f)
        }
        click("封面渐变色")
        assertEquals(
            RootConstants.ISLAND_PROGRESS_COLOR_MODE_COVER_GRADIENT,
            prefs.getInt(RootConstants.KEY_HOOK_ISLAND_PROGRESS_COLOR_MODE, -1),
        )
    }

    @Test
    fun coverStyles_areTwoColumns_andAppLogoRevealsItsTintSetting() {
        prefs.edit(commit = true) {
            putInt(RootConstants.KEY_HOOK_ISLAND_APP_LOGO_TINT_MODE, RootConstants.ISLAND_APP_LOGO_TINT_CUSTOM)
        }
        show { HookSettingsPage() }
        openTab("组件")
        val labels = listOf("默认", "圆形", "旋转圆形", "渐变封面", "应用图标", "应用 logo")
        val tiles = labels.map { label ->
            compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton) and hasText(label))
                .getUnclippedBoundsInRoot()
        }
        // 与「进度条颜色」一样两列三行：成对同行、同宽的横条。
        tiles.chunked(2).forEach { (left, right) ->
            assertEquals(left.top.value, right.top.value, 0.5f)
            assertTrue(left.right < right.left)
            assertEquals((left.right - left.left).value, (right.right - right.left).value, 1f)
            assertTrue("两列的格子应是宽的横条：$left", (left.right - left.left).value > 140f)
        }
        assertEquals(3, tiles.map { it.top }.distinct().size)
        // 名称在小图右侧，各格名称左对齐。
        val textLefts = labels.map { label ->
            compose.onNode(
                hasText(label) and hasAnyAncestor(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton)),
                useUnmergedTree = true,
            ).getUnclippedBoundsInRoot().left
        }
        labels.indices.forEach { i ->
            assertTrue("${labels[i]} 的名称应在小图右侧", (textLefts[i] - tiles[i].left).value > 40f)
            assertEquals(labels[i], (textLefts[i % 2] - tiles[i % 2].left).value, (textLefts[i] - tiles[i].left).value, 1f)
        }
        assertEquals(1, count("无可用 logo 时回退图标"))

        assertEquals(0, count("logo 着色"))
        pickOption("应用 logo")
        assertEquals(RootConstants.ISLAND_ALBUM_COVER_STYLE_APP_LOGO, prefs.getInt(RootConstants.KEY_HOOK_ISLAND_ALBUM_COVER_STYLE, -1))
        assertEquals(1, count("logo 着色"))
        // 着色已是「自定义」，自定义颜色一并展开。
        assertEquals(1, count("自定义颜色"))

        click("logo 着色")
        click("原始白色")
        assertEquals(RootConstants.ISLAND_APP_LOGO_TINT_WHITE, prefs.getInt(RootConstants.KEY_HOOK_ISLAND_APP_LOGO_TINT_MODE, -1))
        assertEquals(0, count("自定义颜色"))

        pickOption("圆形")
        assertEquals(0, count("logo 着色"))
    }

    @Test
    fun islandSchematics_keepLyricTextOutOfThePunchHole() = assertSchematicsKeepThePunchHoleClear()

    @Test
    @Config(qualifiers = "en-rUS-w393dp-h2400dp-xxhdpi")
    fun islandSchematics_keepEnglishTextOutOfThePunchHole() = assertSchematicsKeepThePunchHoleClear()

    private fun assertSchematicsKeepThePunchHoleClear() {
        val schematics: List<Pair<String, @Composable (Modifier) -> Unit>> =
            listOf(
                RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE,
                RootConstants.HOOK_LYRIC_MODE_FULL_ISLAND,
                RootConstants.HOOK_LYRIC_MODE_SEPARATED,
            ).map { mode -> "mode_$mode" to @Composable { m: Modifier -> LyricModeSchematic(mode, m) } } +
                listOf(IslandNextLineMode.SECOND_LINE, IslandNextLineMode.RIGHT).map { position ->
                    "next_line_$position" to @Composable { m: Modifier -> NextLyricPositionSchematic(position, m) }
                } +
                (0..2).map { value -> "interlude_$value" to @Composable { m: Modifier -> InterludeRightSchematic(value, m) } } +
                (0..2).map { value -> "pure_$value" to @Composable { m: Modifier -> PureMusicModeSchematic(value, m) } } +
                (0..2).map { value -> "next_song_$value" to @Composable { m: Modifier -> NextSongPreviewSchematic(value, m) } }
        show {
            // 与三列选项块里的小岛同宽；底色用纯红，便于认出画到胶囊外面的内容。
            Column(Modifier.background(Color.Red)) {
                schematics.forEach { (tag, draw) -> draw(Modifier.width(104.dp).testTag(tag)) }
            }
        }
        val screen = WindowScreenshot.capture(controller!!.get())
        schematics.forEach { (tag, _) ->
            val bounds = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInWindow
            // 挖孔半径是岛高的 0.2；留 1px 抗锯齿。
            val radius = bounds.height * 0.2f - 1f
            var checked = 0
            for (x in (bounds.center.x - radius).toInt()..(bounds.center.x + radius).toInt()) {
                for (y in (bounds.center.y - radius).toInt()..(bounds.center.y + radius).toInt()) {
                    val dx = x - bounds.center.x
                    val dy = y - bounds.center.y
                    if (dx * dx + dy * dy > radius * radius) continue
                    val pixel = screen.getPixel(x, y)
                    assertTrue(
                        "$tag 的挖孔里有别的内容：($x,$y)=#${Integer.toHexString(pixel)}",
                        android.graphics.Color.red(pixel) < 60 && android.graphics.Color.green(pixel) < 60,
                    )
                    checked++
                }
            }
            assertTrue(tag, checked > 50)
            assertNothingOutsideTheCapsule(screen, tag, bounds)
        }
    }

    /** 小岛画布在节点左右各留 2dp；返回画布左缘与一个岛内单位的像素数。 */
    private fun islandMetrics(bounds: androidx.compose.ui.geometry.Rect, viewWidth: Float): Pair<Float, Float> {
        val inset = 2f * context.resources.displayMetrics.density
        return bounds.left + inset to (bounds.width - inset * 2f) / viewWidth
    }

    private fun assertNothingOutsideTheCapsule(
        screen: android.graphics.Bitmap,
        tag: String,
        bounds: androidx.compose.ui.geometry.Rect,
    ) {
        val viewWidth = if (tag.startsWith("next_line")) NEXT_LINE_ISLAND_WIDTH else ISLAND_WIDTH
        val capsuleWidth = when (tag) {
            "interlude_${RootConstants.ISLAND_INTERLUDE_MINIMAL_RIGHT_DOTS}",
            "interlude_${RootConstants.ISLAND_INTERLUDE_MINIMAL_RIGHT_RHYTHM}",
            "pure_${RootConstants.ISLAND_PURE_MUSIC_MODE_SYSTEM_COMPACT}",
            "pure_${RootConstants.ISLAND_PURE_MUSIC_MODE_SONG_INFO}" -> COMPACT_ISLAND_WIDTH
            "interlude_${RootConstants.ISLAND_INTERLUDE_MINIMAL_RIGHT_BOTH}" -> INTERLUDE_BOTH_ISLAND_WIDTH
            else -> viewWidth
        }
        val (left, unit) = islandMetrics(bounds, viewWidth)
        val capsuleLeft = left + (viewWidth - capsuleWidth) / 2f * unit
        // 胶囊轮廓向外放宽 1.5px 容纳抗锯齿，再放大 4 倍按子像素判断像素中心在不在里面。
        val slack = 1.5f
        val inside = capsuleRegion(
            androidx.compose.ui.geometry.Rect(
                capsuleLeft - slack,
                bounds.center.y - 13f * unit - slack,
                capsuleLeft + capsuleWidth * unit + slack,
                bounds.center.y + 13f * unit + slack,
            ),
        )
        for (x in left.toInt() until (left + viewWidth * unit).toInt()) {
            for (y in bounds.top.toInt() until bounds.bottom.toInt()) {
                if (inside.contains(((x + 0.5f) * REGION_SCALE).toInt(), ((y + 0.5f) * REGION_SCALE).toInt())) continue
                val pixel = screen.getPixel(x, y)
                assertTrue(
                    "$tag 有内容画到了胶囊外：($x,$y)=#${Integer.toHexString(pixel)}",
                    android.graphics.Color.red(pixel) > 200 && android.graphics.Color.green(pixel) < 60,
                )
            }
        }
    }

    /** [bounds] 大小的超级岛胶囊占据的区域，坐标放大 [REGION_SCALE] 倍。 */
    private fun capsuleRegion(bounds: androidx.compose.ui.geometry.Rect): android.graphics.Region {
        val outline = IslandCapsuleShape.createOutline(
            androidx.compose.ui.geometry.Size(bounds.width * REGION_SCALE, bounds.height * REGION_SCALE),
            LayoutDirection.Ltr,
            Density(1f),
        ) as Outline.Generic
        val path = outline.path.asAndroidPath()
        path.offset(bounds.left * REGION_SCALE, bounds.top * REGION_SCALE)
        val region = android.graphics.Region()
        region.setPath(path, android.graphics.Region(-100_000, -100_000, 100_000, 100_000))
        return region
    }

    @Test
    fun islandCapsule_isSquarerThanASemicircularEnd() {
        show {
            Box(Modifier.background(Color.Red)) {
                Box(Modifier.width(300.dp).height(78.dp).testTag("capsule").clip(IslandCapsuleShape).background(Color.Black))
            }
        }
        val bounds = compose.onNodeWithTag("capsule").fetchSemanticsNode().boundsInWindow
        val screen = WindowScreenshot.capture(controller!!.get())
        val radius = bounds.height / 2f
        fun redOnDiagonal(inset: Float) =
            android.graphics.Color.red(screen.getPixel((bounds.left + radius * inset).toInt(), (bounds.top + radius * inset).toInt()))
        // 45° 方向上正半圆的边缘距角点 0.293 个半径；squircle 向外鼓到约 0.26。
        assertTrue("正半圆之外的这一点应在胶囊里", redOnDiagonal(0.277f) < 60)
        assertTrue("再靠角一些应在胶囊外", redOnDiagonal(0.23f) > 200)
    }

    @Test
    fun modeSchematics_showOneContinuousLineVersusTwoHalves_withTheSmallerCover() = assertModeSchematics()

    @Test
    @Config(qualifiers = "en-rUS-w393dp-h2400dp-xxhdpi")
    fun modeSchematics_inEnglish_showOneContinuousLineVersusTwoHalves() = assertModeSchematics()

    private fun assertModeSchematics() {
        show {
            Column {
                listOf(
                    RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE,
                    RootConstants.HOOK_LYRIC_MODE_FULL_ISLAND,
                    RootConstants.HOOK_LYRIC_MODE_SEPARATED,
                ).forEach { LyricModeSchematic(it, Modifier.width(104.dp).testTag("island_$it")) }
            }
        }
        val screen = WindowScreenshot.capture(controller!!.get())
        fun shot(mode: Int): Triple<androidx.compose.ui.geometry.Rect, Float, Float> {
            val bounds = compose.onNodeWithTag("island_$mode").fetchSemanticsNode().boundsInWindow
            val (left, unit) = islandMetrics(bounds, 100f)
            return Triple(bounds, left, unit)
        }
        /** 横向 [from]..[to]（岛内单位）里文字最亮处。胶囊纯黑、文字白色，红色分量就是亮度。 */
        fun brightest(mode: Int, from: Float, to: Float): Int {
            val (bounds, left, unit) = shot(mode)
            var best = 0
            for (x in (left + from * unit).toInt() until (left + to * unit).toInt()) {
                for (y in (bounds.top + 7f * unit).toInt() until (bounds.top + 19f * unit).toInt()) {
                    best = maxOf(best, android.graphics.Color.red(screen.getPixel(x, y)))
                }
            }
            return best
        }
        val single = RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE
        val full = RootConstants.HOOK_LYRIC_MODE_FULL_ISLAND
        val separated = RootConstants.HOOK_LYRIC_MODE_SEPARATED
        // 单侧滚动：右侧歌词同样带逐字进度，前半已唱全白，后半未唱半透明。
        assertTrue("单侧歌词前半应全白", brightest(single, 58f, 68f) > 220)
        assertTrue("单侧歌词后半应半透明：${brightest(single, 80f, 90f)}", brightest(single, 80f, 90f) in 70..150)
        // 全岛：挖孔左边与右边开头已唱（白），进度之后半透明，一直排到右端并渐隐。
        assertTrue(brightest(full, 23f, 42f) > 220)
        if (context.resources.configuration.locales[0].language == "zh") {
            // 中文左段正好放下三个字「月光如」，紧挨封面排起；英文按整词断开，放得下多少算多少。
            assertTrue("全岛左段应紧挨封面排起", brightest(full, 23f, 25f) > 150)
        }
        assertTrue(brightest(full, 58f, 64f) > 220)
        assertTrue(brightest(full, 69f, 83f) in 70..150)
        assertTrue("长句应一直排到右端", brightest(full, 84f, 90f) > 30)
        assertTrue("右端应渐隐：${brightest(full, 94f, 96f)}", brightest(full, 94f, 96f) < 40)
        // 对半分离：左半句全白，贴着挖孔收尾，外侧渐隐；右半句整体左移呈滚动状，两头裁断并渐隐，进度停在右半句中间。
        assertTrue(brightest(separated, 34f, 44f) > 220)
        assertTrue("左半句应向左渐隐：${brightest(separated, 22.6f, 24f)}", brightest(separated, 22.6f, 24f) < 70)
        assertTrue("左半句应放不下、一直排到裁断处", brightest(separated, 24f, 29f) > 30)
        assertTrue("右半句开头应从挖孔右侧被裁并渐隐：${brightest(separated, 56f, 57.5f)}", brightest(separated, 56f, 57.5f) < 70)
        assertTrue("右半句开头紧邻挖孔处应有文字", brightest(separated, 59f, 64f) > 30)
        assertTrue("右半句中间以前应已唱全白", brightest(separated, 66f, 74f) > 220)
        assertTrue("右半句中间以后应未唱半透明：${brightest(separated, 78f, 86f)}", brightest(separated, 78f, 86f) in 70..150)
        assertTrue("右半句应放不下、一直排到右端", brightest(separated, 87f, 93f) > 30)
        assertTrue("右端应渐隐：${brightest(separated, 95f, 96f)}", brightest(separated, 95f, 96f) < 70)
        // 两半之间只有挖孔，封面与文字起点之间也没有字。
        assertTrue(brightest(separated, 44.6f, 55.4f) < 60)
        listOf(single, full, separated).forEach { assertTrue("文字不应压到封面上", brightest(it, 20.4f, 22.2f) < 60) }

        // 封面边长 14，与胶囊左端同心：左边距等于上下边距 6。胶囊纯黑、周围是浅色页面底，有彩度的像素就是封面。
        listOf(full, separated).forEach { mode ->
            val (bounds, left, unit) = shot(mode)
            var minX = Float.MAX_VALUE
            var maxX = 0f
            var minY = Float.MAX_VALUE
            var maxY = 0f
            for (x in left.toInt() until (left + 21.5f * unit).toInt()) {
                for (y in bounds.top.toInt() until bounds.bottom.toInt()) {
                    val pixel = screen.getPixel(x, y)
                    val channels = intArrayOf(
                        android.graphics.Color.red(pixel),
                        android.graphics.Color.green(pixel),
                        android.graphics.Color.blue(pixel),
                    )
                    if (channels.max() - channels.min() < 60) continue
                    minX = minOf(minX, (x - left) / unit)
                    maxX = maxOf(maxX, (x + 1 - left) / unit)
                    minY = minOf(minY, (y - bounds.top) / unit)
                    maxY = maxOf(maxY, (y + 1 - bounds.top) / unit)
                }
            }
            val bottomMargin = bounds.height / unit - maxY
            assertEquals("封面左边距应等于上边距", minY, minX, 0.5f)
            assertEquals("封面左边距应等于下边距", bottomMargin, minX, 0.5f)
            assertEquals(6f, minX, 0.6f)
            assertEquals(14f, maxX - minX, 0.8f)
            assertEquals(14f, maxY - minY, 0.8f)
        }
    }

    @Test
    fun afterPauseBehavior_sitsInItsOwnCard() {
        show { HookSettingsPage() }
        openTab("场景")
        scrollTo(HyperIslandWorkspaceTab.Scenes, "暂停音乐后行为")
        val preview = compose.onNodeWithText("下首歌曲信息预览").fetchSemanticsNode().boundsInWindow
        val pause = compose.onNodeWithText("暂停音乐后行为").fetchSemanticsNode().boundsInWindow
        val screen = WindowScreenshot.capture(controller!!.get())
        val pageColor = screen.getPixel(2, pause.center.y.toInt())
        // 卡片左内边距里的一列：两张卡之间会露出页面底色。
        val x = (20f * context.resources.displayMetrics.density).toInt()
        val gaps = (preview.bottom.toInt() until pause.top.toInt()).count { screen.getPixel(x, it) == pageColor }
        assertTrue("「暂停音乐后行为」应与预览分在两张卡里：露出页面底色的行数 $gaps", gaps > 20)
    }

    private fun assertColor(message: String, expected: Int, actual: Int) {
        listOf(android.graphics.Color::red, android.graphics.Color::green, android.graphics.Color::blue)
            .forEach { channel ->
                assertTrue(
                    "$message：期望 #${Integer.toHexString(expected)} 实际 #${Integer.toHexString(actual)}",
                    abs(channel(expected) - channel(actual)) <= 2,
                )
            }
    }

    @Test
    fun componentsTab_keepsCoverStyleInItsCard_evenWhenAlwaysOnCoverIsOff() {
        prefs.edit(commit = true) { putBoolean(RootConstants.KEY_HOOK_ISLAND_LEFT_ALBUM, false) }
        show { HookSettingsPage() }
        openTab("组件")

        assertEquals(1, count("音频封面样式"))
        assertEquals("组件页不应再单独显示「音频封面」分组标题", 1, count("音频封面"))
        assertEquals("组件页不应再单独显示「音频律动」分组标题", 0, count("音频律动"))
        assertEquals(0, count("作用于常驻封面、间奏极简与无歌词歌曲信息"))
        listOf("默认", "圆形", "旋转圆形", "渐变封面", "应用图标").forEach { assertTrue(it, count(it) > 0) }
        assertEquals(0, count("应用白名单"))

        click("旋转圆形")
        assertEquals(
            RootConstants.ISLAND_ALBUM_COVER_STYLE_ROTATING_CIRCLE,
            prefs.getInt(RootConstants.KEY_HOOK_ISLAND_ALBUM_COVER_STYLE, -1),
        )
        click("应用白名单")
        assertEquals(Route.HyperIslandAlbumCoverWhitelist, backStack.last())
    }

    @Test
    fun componentsTab_glowSwatchesAndEightTracks() {
        show { HookSettingsPage() }
        openTab("组件")
        prefs.edit(commit = true) { remove(RootConstants.KEY_HOOK_ISLAND_PROGRESS_STYLE) }

        scrollTo(HyperIslandWorkspaceTab.Components, "进度条颜色")
        click("系统蓝")
        assertEquals(
            RootConstants.ISLAND_PROGRESS_COLOR_MODE_SYSTEM_BLUE,
            prefs.getInt(RootConstants.KEY_HOOK_ISLAND_PROGRESS_COLOR_MODE, -1),
        )
        assertTrue(prefs.getBoolean(RootConstants.KEY_HOOK_ISLAND_PROGRESS_GLOW, false))
        scrollTo(HyperIslandWorkspaceTab.Components, "进度轨道样式")
        // 显示顺序第一行顺时针、第二行双向，均按「上、下、左、右」排列。
        val displayRows = listOf(
            listOf(
                R.string.option_island_progress_top_clockwise,
                R.string.option_island_progress_bottom_clockwise,
                R.string.option_island_progress_left_clockwise,
                R.string.option_island_progress_right_clockwise,
            ),
            listOf(
                R.string.option_island_progress_top_bidirectional,
                R.string.option_island_progress_bottom_bidirectional,
                R.string.option_island_progress_left_bidirectional,
                R.string.option_island_progress_right_bidirectional,
            ),
        ).map { row -> row.map(context::getString) }
        val rowBounds = displayRows.map { row ->
            row.map { compose.onNodeWithContentDescription(it).getUnclippedBoundsInRoot() }
        }
        assertTrue("第一行应在第二行上方", rowBounds[0].first().top < rowBounds[1].first().top)
        rowBounds.forEach { row ->
            val tops = row.map { it.top.value }
            assertEquals("同行轨道顶部应齐平：$tops", 0f, tops.max() - tops.min(), 0.5f)
            row.zipWithNext().forEach { (left, right) ->
                assertTrue("同行轨道应按从左到右排列", left.right <= right.left)
            }
        }
        // 存储值仍按 RootConstants 0..7 写入，不随显示顺序改变。
        val tracks = listOf(
            R.string.option_island_progress_top_clockwise,
            R.string.option_island_progress_right_clockwise,
            R.string.option_island_progress_bottom_clockwise,
            R.string.option_island_progress_left_clockwise,
            R.string.option_island_progress_left_bidirectional,
            R.string.option_island_progress_top_bidirectional,
            R.string.option_island_progress_bottom_bidirectional,
            R.string.option_island_progress_right_bidirectional,
        ).map(context::getString)
        tracks.forEachIndexed { index, description ->
            compose.onNodeWithContentDescription(description).performScrollTo().performClick()
            compose.waitForIdle()
            assertEquals(description, index, prefs.getInt(RootConstants.KEY_HOOK_ISLAND_PROGRESS_STYLE, -1))
        }

        assertEquals(0, count("自定义颜色"))
        click("自定义")
        assertEquals(1, count("自定义颜色"))
        pickOption("不开启")
        assertFalse(prefs.getBoolean(RootConstants.KEY_HOOK_ISLAND_PROGRESS_GLOW, true))
        assertEquals(0, compose.onAllNodesWithContentDescription(tracks.first()).fetchSemanticsNodes().size)
    }

    @Test
    fun scenesTab_followsModeScope_andHasNoPureMusicKeywordShortcut() {
        prefs.edit(commit = true) {
            putInt(RootConstants.KEY_HOOK_LYRIC_MODE, RootConstants.HOOK_LYRIC_MODE_FULL_ISLAND)
            putInt(RootConstants.KEY_HOOK_LYRIC_MODE_LANDSCAPE, RootConstants.HOOK_LYRIC_MODE_FOLLOW_PORTRAIT)
            putBoolean(RootConstants.KEY_HOOK_NEXT_LYRIC_LINE, true)
            putBoolean(RootConstants.KEY_HOOK_ISLAND_RIGHT_ICON, true)
        }
        show { HookSettingsPage() }
        openTab("场景")

        listOf("歌词预览", "前奏与间奏", "无歌词与纯音乐", "切歌与暂停").forEach { scrollTo(HyperIslandWorkspaceTab.Scenes, it) }
        scrollTo(HyperIslandWorkspaceTab.Scenes, "下一句位置")
        click("右侧")
        assertEquals(1, prefs.all.keys.count { it == RootConstants.KEY_HOOK_ISLAND_FULL_NEXT_LINE_POSITION })

        scrollTo(HyperIslandWorkspaceTab.Scenes, "歌曲信息")
        assertEquals(1, count("无词状态"))
        assertEquals(0, count("音乐岛状态"))
        assertEquals(0, count("同时作用在无歌词与纯音乐"))
        click("歌曲信息")
        assertEquals(1, count("歌曲信息位置"))
        // 常驻律动开启时不出现歌曲信息下的律动开关。
        assertEquals(0, count("音频律动"))
        assertEquals(0, count("纯音乐判定关键词"))

        scrollTo(HyperIslandWorkspaceTab.Scenes, "切歌前半岛显示")
        click("切歌前半岛显示")
        scrollTo(HyperIslandWorkspaceTab.Scenes, "预览信息权重")
        assertEquals(1, count("切歌前显示时长"))
        assertEquals(1, count("强制显示下首歌曲信息"))
        assertEquals(1, count("预览信息位置"))
        // 没用到单侧模式：位置当前值回落到「左侧」。
        assertEquals(0, count("歌词另一侧"))
        click("切歌前全岛显示")
        scrollTo(HyperIslandWorkspaceTab.Scenes, "强制显示下首歌曲信息")
        assertEquals(1, count("切歌前显示时长"))
        assertEquals(1, count("强制显示下首歌曲信息"))
        assertEquals(0, count("预览信息权重"))
        click("不显示")
        assertEquals(0, count("切歌前显示时长"))
        assertEquals(0, count("强制显示下首歌曲信息"))
        assertEquals(0, count("预览信息权重"))
        scrollTo(HyperIslandWorkspaceTab.Scenes, "暂停音乐后行为")
    }

    @Test
    fun scenesTab_showsRhythmSwitchOnlyWhenAlwaysOnRhythmIsOff() {
        prefs.edit(commit = true) {
            putBoolean(RootConstants.KEY_HOOK_ISLAND_RIGHT_ICON, false)
            putInt(RootConstants.KEY_HOOK_ISLAND_PURE_MUSIC_MODE, RootConstants.ISLAND_PURE_MUSIC_MODE_SONG_INFO)
        }
        show { HookSettingsPage() }
        openTab("场景")
        scrollTo(HyperIslandWorkspaceTab.Scenes, "歌曲信息位置")
        assertEquals(1, count("音频律动"))
    }

    @Test
    fun lyricsTab_listsFiveSubpagesWithSummaries() {
        show { HookSettingsPage() }
        openTab("歌词")

        assertEquals(1, count("排版与语言"))
        assertEquals(1, count("动效与滚动"))
        mapOf(
            "文字样式" to Route.LyricDisplay,
            "翻译与发音" to Route.LyricTranslation,
            "逐字歌词" to Route.VerbatimLyric,
            "滚动显示" to Route.LyricScroll,
            "歌词切换动画" to Route.LyricAnimation,
        ).forEach { (title, route) ->
            while (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
            click(title)
            assertEquals(title, route, backStack.last())
        }

        prefs.edit(commit = true) { putBoolean(RootConstants.KEY_HOOK_ANIM_ENABLE, false) }
        compose.waitForIdle()
        assertEquals(1, count("无动画"))
    }

    @Test
    fun textStylePage_showsPreviewAndThreeGroups() {
        show { LyricDisplayPage() }

        compose.onNodeWithTag(LYRIC_DISPLAY_PREVIEW_TEST_TAG).assertIsDisplayed()
        listOf("字号与对齐", "文字颜色", "字体与字形").forEach { assertEquals(it, 1, count(it)) }
    }

    @Test
    fun translationPage_collapsesLayoutSwitchesWhenOff() {
        prefs.edit(commit = true) {
            putInt(RootConstants.KEY_HOOK_TRANSLATION_DISPLAY, RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_OFF)
        }
        show { LyricTranslationPage() }

        assertEquals(1, count("显示模式"))
        listOf("排版行为", "仅显示翻译", "原词翻译对调位置", "无翻译/发音时显示另一个").forEach { assertEquals(it, 0, count(it)) }
    }

    @Test
    fun scrollPage_collapsesWithMasterSwitch_andHidesLoopIntervalWithoutInfiniteLoop() {
        prefs.edit(commit = true) {
            putInt(RootConstants.KEY_HOOK_LYRIC_MODE, RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE)
            putBoolean(RootConstants.KEY_HOOK_MARQUEE_MODE, false)
            putBoolean(RootConstants.KEY_HOOK_MARQUEE_INFINITE, false)
            putBoolean(RootConstants.KEY_HOOK_MARQUEE_METADATA_MODE, true)
            putBoolean(RootConstants.KEY_HOOK_MARQUEE_METADATA_INFINITE, false)
        }
        show { LyricScrollPage() }

        assertEquals(1, count("无时间轴歌词"))
        assertEquals(1, count("单侧歌曲信息"))
        // 歌词滚动关闭：它的子项全部收起，只剩歌曲信息组的一份。
        assertEquals(1, count("滚动速度"))
        assertEquals(1, count("无限循环"))
        assertEquals(0, count("循环间隔"))

        click("歌词滚动")
        assertEquals(2, count("滚动速度"))
        assertEquals(0, count("循环间隔"))
        compose.onAllNodesWithText("无限循环")[0].performClick()
        compose.waitForIdle()
        assertTrue(prefs.getBoolean(RootConstants.KEY_HOOK_MARQUEE_INFINITE, false))
        assertEquals(1, count("循环间隔"))
    }

    @Test
    fun verbatimPage_hasGroupTitles_andRangeHintsOnlyWhileWordMotionIsOn() {
        prefs.edit(commit = true) { putBoolean(RootConstants.KEY_HOOK_WORD_MOTION_ENABLED, false) }
        show { VerbatimLyricPage() }

        assertEquals(1, count("进度样式"))
        assertEquals(1, count("逐字上浮微动效"))
        assertEquals(0, count("范围：0 ~ 10"))
        click("字词上浮动画")
        assertEquals(2, count("范围：0 ~ 0.2"))
        assertEquals(2, count("范围：0 ~ 10"))
    }

    @Test
    fun animationPage_filtersByStyle_keepsNoAnimationFirst_andReplaysOnTappingThePreview() {
        show { LyricAnimationPage() }

        assertEquals(1, count("按风格挑选"))
        click("滑动位移")
        assertEquals(1, count("无动画"))
        assertEquals(1, count("左侧滑出＆右侧滑入"))
        assertEquals(1, count("右侧滑出＆左侧滑入"))
        assertEquals(0, count("渐隐渐现"))
        click("翻转旋转")
        assertEquals(1, count("无动画"))
        assertEquals(1, count("X轴翻转"))
        assertEquals(0, count("左侧滑出＆右侧滑入"))

        click("X轴翻转")
        assertEquals("flip_out_x_flip_in_x", prefs.getString(RootConstants.KEY_HOOK_ANIM_ID, null))
        settleViewAnimations()
        val afterPick = previewTexts()
        assertEquals(0, count("试播"))
        assertEquals(1, count("点击试看"))
        // 点预览卡正中（盖着原生 TextView 的胶囊）也要能重播。
        compose.onNodeWithTag(LYRIC_ANIMATION_PREVIEW_TEST_TAG).performTouchInput { click() }
        settleViewAnimations()
        assertTrue("点预览卡后胶囊里的示例歌词应换到下一句：$afterPick -> ${previewTexts()}", afterPick != previewTexts())

        // 换回进入页面时选中的动画，也要自动播一次。
        click("淡入淡出")
        val beforeReturn = previewTexts()
        click("默认")
        settleViewAnimations()
        assertTrue("换回默认动画后也应播放：$beforeReturn -> ${previewTexts()}", beforeReturn != previewTexts())
    }

    @Test
    @Config(qualifiers = "zh-rCN-w393dp-h640dp-xxhdpi")
    fun animationPage_keepsThePreviewInTheTopBar() = assertAnimationPreviewInTopBar()

    @Test
    @Config(qualifiers = "en-rUS-w393dp-h640dp-xxhdpi")
    fun animationPage_keepsThePreviewInTheTopBar_inEnglish() = assertAnimationPreviewInTopBar()

    @Test
    @Config(qualifiers = "zh-rCN-w393dp-h640dp-xxhdpi")
    fun textStylePage_keepsThePreviewInTheTopBar_withoutTapHint() = assertTextStylePreviewInTopBar()

    @Test
    @Config(qualifiers = "en-rUS-w393dp-h640dp-xxhdpi")
    fun textStylePage_keepsThePreviewInTheTopBar_inEnglish() = assertTextStylePreviewInTopBar()

    @Test
    fun workbenchTabs_useTheSameTopBarBottomContent() {
        show { HookSettingsPage() }

        val slot = topBarBottomContent()
        assertEquals(4, descendants(slot).count { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab })
    }

    private fun assertAnimationPreviewInTopBar() {
        show { LyricAnimationPage() }
        val density = context.resources.displayMetrics.density
        // 静止时列表首张卡片紧接在顶栏下方，间距与工作台标签页同为 TopBarTabsContentSpacing。
        val slotBottom = topBarBottomContent().boundsInRoot.bottom.toInt()
        val screen = WindowScreenshot.capture(controller!!.get())
        val firstCardTop = (slotBottom until screen.height).first { screen.getPixel(screen.width / 2, it) == CARD_COLOR }
        assertEquals(slotBottom + TopBarTabsContentSpacing.value * density, firstCardTop.toFloat(), 1f)

        assertPreviewStaysInTopBar(
            LYRIC_ANIMATION_PREVIEW_TEST_TAG,
            context.getString(animationLabelRes(YoYoPresets.registry.keys.last())!!),
        )
        assertEquals(1, count(context.getString(R.string.hint_anim_tap_to_preview)))
    }

    private fun assertTextStylePreviewInTopBar() {
        show { LyricDisplayPage() }

        assertPreviewStaysInTopBar(LYRIC_DISPLAY_PREVIEW_TEST_TAG, context.getString(R.string.title_lyric_display_font_style))
        assertEquals(0, count(context.getString(R.string.hint_anim_tap_to_preview)))
        assertFalse(
            compose.onNodeWithTag(LYRIC_DISPLAY_PREVIEW_TEST_TAG).fetchSemanticsNode()
                .config.contains(SemanticsActions.OnClick),
        )
    }

    /** 页面上唯一的顶栏固定内容（[topBarBottomContent] 修饰的节点），它不在任何滚动列表里。 */
    private fun topBarBottomContent(): SemanticsNode {
        val node = compose.onNodeWithTag(TOP_BAR_BOTTOM_CONTENT_TEST_TAG, useUnmergedTree = true).fetchSemanticsNode()
        assertTrue(
            "顶栏固定内容不应在列表里",
            ancestors(node).none { it.config.contains(SemanticsActions.ScrollToIndex) },
        )
        assertEquals(context.resources.displayMetrics.widthPixels.toFloat(), node.boundsInRoot.width, 1f)
        return node
    }

    private fun ancestors(node: SemanticsNode) = generateSequence(node.parent) { it.parent }

    private fun descendants(node: SemanticsNode): List<SemanticsNode> =
        node.children.flatMap { listOf(it) + descendants(it) }

    /**
     * 预览卡在顶栏固定内容里：大标题收起时随顶栏上移，之后列表继续滚到 [target] 位置不变；
     * 卡片下方的顶栏留白透出滚过的列表（走顶栏的模糊，不另铺页面底色）。
     */
    private fun assertPreviewStaysInTopBar(tag: String, target: String) {
        fun preview(): SemanticsNode {
            val node = compose.onNodeWithTag(tag, useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode()
            assertTrue(
                "预览卡应在顶栏固定内容里",
                ancestors(node).any { it.config.getOrNull(SemanticsProperties.TestTag) == TOP_BAR_BOTTOM_CONTENT_TEST_TAG },
            )
            return node
        }
        fun save(name: String) {
            val language = context.resources.configuration.locales[0].language
            val directory = File("build/island-text-fit/$language").apply { mkdirs() }
            File(directory, "$tag-$name.png").outputStream().use {
                WindowScreenshot.capture(controller!!.get()).compress(Bitmap.CompressFormat.PNG, 100, it)
            }
        }
        val atRest = preview().boundsInRoot
        save("top")
        val list = compose.onNode(hasScrollToNodeAction())
        repeat(2) {
            list.performTouchInput { swipeUp() }
            compose.waitForIdle()
        }
        val collapsed = preview().boundsInRoot
        assertTrue("大标题收起时预览卡随顶栏上移：${atRest.top} -> ${collapsed.top}", collapsed.top < atRest.top)
        list.performScrollToNode(hasText(target))
        compose.waitForIdle()
        val scrolled = preview().boundsInRoot
        assertEquals(collapsed.top, scrolled.top, 1f)
        assertEquals(collapsed.height, scrolled.height, 1f)
        save("scrolled")

        val density = context.resources.displayMetrics.density
        val slot = topBarBottomContent().boundsInRoot
        val screen = WindowScreenshot.capture(controller!!.get())
        val inset = (24f * density).toInt()
        val strip = ((slot.bottom - 6f * density).toInt() until slot.bottom.toInt() - 1)
            .flatMap { y -> (inset until screen.width - inset).map { x -> screen.getPixel(x, y) } }
        val surface = screen.getPixel(1, screen.height - 1)
        assertTrue("卡片下方应透出列表而不是纯页面底色", strip.count { it != surface } > strip.size / 2)
    }

    @Test
    fun realRhythmPage_groupsSevenParameters_andResetKeepsTheMode() {
        prefs.edit(commit = true) {
            putInt(IslandRealRhythmConfig.KEY_MODE, IslandRealRhythmConfig.MODE_CUSTOM)
            IslandRealRhythmConfig.intParams.forEach { putInt(it.key, it.max) }
            putBoolean(IslandRealRhythmConfig.KEY_WEAK_BAND, !IslandRealRhythmConfig.DEFAULT_WEAK_BAND)
        }
        show { HyperIslandRealRhythmCustomPage() }

        assertEquals(1, count("响应灵敏度"))
        assertEquals(1, count("动态范围与静音"))
        compose.onNodeWithContentDescription("恢复默认").performClick()
        compose.waitForIdle()
        // 确认前不动任何参数。
        assertEquals(IslandRealRhythmConfig.ENVELOPE_MS.max, prefs.getInt(IslandRealRhythmConfig.ENVELOPE_MS.key, -1))
        click(context.getString(R.string.confirm))

        IslandRealRhythmConfig.intParams.forEach { assertEquals(it.key, it.default, prefs.getInt(it.key, -1)) }
        assertEquals(
            IslandRealRhythmConfig.DEFAULT_WEAK_BAND,
            prefs.getBoolean(IslandRealRhythmConfig.KEY_WEAK_BAND, !IslandRealRhythmConfig.DEFAULT_WEAK_BAND),
        )
        assertEquals(IslandRealRhythmConfig.MODE_CUSTOM, prefs.getInt(IslandRealRhythmConfig.KEY_MODE, -1))
        assertEquals(1, count("75 ms"))
    }

    @Test
    fun pureMusicCompact_centersRhythmBarsBetweenHoleAndCapsuleRight() {
        show {
            Box(Modifier.background(Color.Red)) {
                PureMusicModeSchematic(
                    mode = RootConstants.ISLAND_PURE_MUSIC_MODE_SYSTEM_COMPACT,
                    modifier = Modifier.width(104.dp).testTag("pure_compact"),
                )
            }
        }
        val bounds = compose.onNodeWithTag("pure_compact").fetchSemanticsNode().boundsInWindow
        val screen = WindowScreenshot.capture(controller!!.get())
        val centerX = bounds.center.x.toInt()
        val centerY = bounds.center.y.toInt()
        // 从中线向右找挖孔右边缘（深灰挖孔像素切换为纯黑胶囊像素处）。
        var holeRightPx = -1
        for (x in centerX until bounds.right.toInt()) {
            val pixel = screen.getPixel(x, centerY)
            if (android.graphics.Color.red(pixel) < 10 &&
                android.graphics.Color.green(pixel) < 10 &&
                android.graphics.Color.blue(pixel) < 10
            ) {
                holeRightPx = x
                break
            }
        }
        assertTrue("未找到挖孔右边缘：$holeRightPx", holeRightPx > centerX)
        // 向右找胶囊右边缘（纯黑胶囊像素切换回外部红底处）。
        var capsuleRightPx = -1
        for (x in holeRightPx until bounds.right.toInt()) {
            val pixel = screen.getPixel(x, centerY)
            if (android.graphics.Color.red(pixel) > 150 && android.graphics.Color.green(pixel) < 50) {
                capsuleRightPx = x
                break
            }
        }
        assertTrue("未找到短岛胶囊右边缘：$capsuleRightPx", capsuleRightPx > holeRightPx)
        // 在挖孔右边缘与胶囊右边缘之间找出律动条的左右边界（白色像素）。
        var rhythmLeftPx = Int.MAX_VALUE
        var rhythmRightPx = -1
        for (x in holeRightPx until capsuleRightPx) {
            for (y in bounds.top.toInt() until bounds.bottom.toInt()) {
                val pixel = screen.getPixel(x, y)
                if (android.graphics.Color.red(pixel) > 180 &&
                    android.graphics.Color.green(pixel) > 180 &&
                    android.graphics.Color.blue(pixel) > 180
                ) {
                    rhythmLeftPx = minOf(rhythmLeftPx, x)
                    rhythmRightPx = maxOf(rhythmRightPx, x + 1)
                }
            }
        }
        assertTrue("未找到律动条像素：$rhythmLeftPx..$rhythmRightPx", rhythmLeftPx < rhythmRightPx)
        val leftGap = rhythmLeftPx - holeRightPx
        val rightGap = capsuleRightPx - rhythmRightPx
        assertTrue("律动条两侧应各有留白：左=$leftGap，右=$rightGap", leftGap > 0 && rightGap > 0)
        assertTrue("律动条应居中（左侧留白=$leftGap，右侧留白=$rightGap）", kotlin.math.abs(leftGap - rightGap) <= 2)
    }

    @Test
    fun compactSchematics_shareEqualCapsuleLengthAcrossInterludeAndPureMusic() {
        val tags = listOf(
            "interlude_dots" to @Composable { m: Modifier -> InterludeRightSchematic(RootConstants.ISLAND_INTERLUDE_MINIMAL_RIGHT_DOTS, m) },
            "interlude_rhythm" to @Composable { m: Modifier -> InterludeRightSchematic(RootConstants.ISLAND_INTERLUDE_MINIMAL_RIGHT_RHYTHM, m) },
            "interlude_both" to @Composable { m: Modifier -> InterludeRightSchematic(RootConstants.ISLAND_INTERLUDE_MINIMAL_RIGHT_BOTH, m) },
            "pure_keep" to @Composable { m: Modifier -> PureMusicModeSchematic(RootConstants.ISLAND_PURE_MUSIC_MODE_KEEP, m) },
            "pure_compact" to @Composable { m: Modifier -> PureMusicModeSchematic(RootConstants.ISLAND_PURE_MUSIC_MODE_SYSTEM_COMPACT, m) },
            "pure_song_info" to @Composable { m: Modifier -> PureMusicModeSchematic(RootConstants.ISLAND_PURE_MUSIC_MODE_SONG_INFO, m) },
            "next_second" to @Composable { m: Modifier -> NextLyricPositionSchematic(IslandNextLineMode.SECOND_LINE, m) },
            "next_right" to @Composable { m: Modifier -> NextLyricPositionSchematic(IslandNextLineMode.RIGHT, m) },
        )
        show {
            Column(Modifier.background(Color.Red)) {
                tags.forEach { (tag, draw) -> draw(Modifier.width(108.dp).testTag(tag)) }
            }
        }
        val screen = WindowScreenshot.capture(controller!!.get())
        /** 沿垂直中线从左右红底向内扫描，量出最宽处胶囊的精确像素区间。 */
        fun capsuleSpanPx(tag: String): IntRange {
            val bounds = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInWindow
            val y = bounds.center.y.toInt()
            var minX = -1
            for (x in bounds.left.toInt() until bounds.right.toInt()) {
                val pixel = screen.getPixel(x, y)
                if (android.graphics.Color.red(pixel) < 30 &&
                    android.graphics.Color.green(pixel) < 30 &&
                    android.graphics.Color.blue(pixel) < 30
                ) {
                    minX = x
                    break
                }
            }
            var maxX = -1
            for (x in bounds.right.toInt() - 1 downTo bounds.left.toInt()) {
                val pixel = screen.getPixel(x, y)
                if (android.graphics.Color.red(pixel) < 30 &&
                    android.graphics.Color.green(pixel) < 30 &&
                    android.graphics.Color.blue(pixel) < 30
                ) {
                    maxX = x
                    break
                }
            }
            assertTrue("$tag 应能找到胶囊黑色区域：$minX..$maxX", minX in 0..maxX)
            return minX..maxX
        }
        fun widthPx(tag: String) = capsuleSpanPx(tag).let { it.last - it.first + 1 }

        val compactWidths = listOf("interlude_dots", "interlude_rhythm", "pure_song_info", "pure_compact")
            .associateWith(::widthPx)
        assertTrue(
            "极简右侧前两格、歌曲信息格与系统短岛的胶囊长度应相等：$compactWidths",
            compactWidths.values.max() - compactWidths.values.min() <= 1,
        )
        val bothWidth = widthPx("interlude_both")
        val keepWidth = widthPx("pure_keep")
        assertTrue(
            "短岛宽（${compactWidths.values.first()}）应小于同时显示（$bothWidth）与保持现状（$keepWidth）",
            compactWidths.values.max() < bothWidth && bothWidth < keepWidth,
        )
        val nextSecondWidth = widthPx("next_second")
        val nextRightWidth = widthPx("next_right")
        assertTrue(
            "「下一句位置」两格胶囊宽度应一致：$nextSecondWidth vs $nextRightWidth",
            kotlin.math.abs(nextSecondWidth - nextRightWidth) <= 1,
        )

        // 倒计时圆点在短岛中同样处于挖孔右侧与胶囊右端正中，两侧留白相等。
        val dotsBounds = compose.onNodeWithTag("interlude_dots").fetchSemanticsNode().boundsInWindow
        val dotsCapsuleRightPx = capsuleSpanPx("interlude_dots").last + 1
        val dotsCenterX = dotsBounds.center.x.toInt()
        val dotsCenterY = dotsBounds.center.y.toInt()
        var holeRightPx = -1
        for (x in dotsCenterX until dotsCapsuleRightPx) {
            val pixel = screen.getPixel(x, dotsCenterY)
            if (android.graphics.Color.red(pixel) < 10 &&
                android.graphics.Color.green(pixel) < 10 &&
                android.graphics.Color.blue(pixel) < 10
            ) {
                holeRightPx = x
                break
            }
        }
        var dotsLeftPx = Int.MAX_VALUE
        var dotsRightPx = -1
        for (x in holeRightPx until dotsCapsuleRightPx) {
            for (y in dotsBounds.top.toInt() until dotsBounds.bottom.toInt()) {
                val pixel = screen.getPixel(x, y)
                if (android.graphics.Color.red(pixel) > 40 &&
                    android.graphics.Color.green(pixel) > 40 &&
                    android.graphics.Color.blue(pixel) > 40
                ) {
                    dotsLeftPx = minOf(dotsLeftPx, x)
                    dotsRightPx = maxOf(dotsRightPx, x + 1)
                }
            }
        }
        val dotsLeftGap = dotsLeftPx - holeRightPx
        val dotsRightGap = dotsCapsuleRightPx - dotsRightPx
        assertTrue("圆点应居中（左留白=$dotsLeftGap，右留白=$dotsRightGap）", dotsLeftGap > 0 && kotlin.math.abs(dotsLeftGap - dotsRightGap) <= 2)
    }

    @Test
    fun coverWhitelistPage_explainsItsScopeAtTheTop() {
        show { HyperIslandAlbumCoverWhitelistPage() }

        assertEquals(1, count("仅对已启用的音乐应用套用非默认封面样式"))
        assertEquals(1, count("已启用"))
        assertEquals(1, count("未启用"))
    }

    private fun settleViewAnimations() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        compose.waitForIdle()
    }

    private fun previewTexts(): List<String> {
        fun collect(view: View): List<String> = when (view) {
            is TextView -> listOf(view.text.toString())
            is ViewGroup -> (0 until view.childCount).flatMap { collect(view.getChildAt(it)) }
            else -> emptyList()
        }
        return collect(controller!!.get().window.decorView)
    }

    private companion object {
        /** 浅色主题下卡片的底色。 */
        const val CARD_COLOR = -1
        /** 胶囊区域判断用的子像素放大倍数。 */
        const val REGION_SCALE = 4f
    }
}
