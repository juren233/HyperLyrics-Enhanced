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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.IslandRealRhythmConfig
import com.juren233.hyperlyricsenhanced.common.PrefsBridge
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.WindowScreenshot
import com.juren233.hyperlyricsenhanced.ui.navigation.LocalNavigator
import com.juren233.hyperlyricsenhanced.ui.navigation.Navigator
import com.juren233.hyperlyricsenhanced.ui.page.HookSettingsPage
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.HyperIslandWorkspaceTab
import com.juren233.hyperlyricsenhanced.ui.page.hyperIslandTabListTestTag
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.display.LyricDisplayPage
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.scroll.LyricScrollPage
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.translation.LyricTranslationPage
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.verbatim.VerbatimLyricPage
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import java.io.File
import java.time.Duration
import org.junit.After
import org.junit.Assert.assertEquals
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

private const val EXPANDED_HEIGHT_DP = 2600
private const val COLLAPSED_HEIGHT_DP = 640
private const val COMPACT_SUBPAGE_HEIGHT_DP = 320
private const val WORKSPACE_LYRICS_COLLAPSED_HEIGHT_DP = 440
private const val SCREEN = "w393dp-h${EXPANDED_HEIGHT_DP}dp-xxhdpi"

@Config(sdk = [37], qualifiers = "en-rUS-$SCREEN")
class IslandTextFitEnglishUiTest : IslandTextFitUiTest("en")

@Config(sdk = [37], qualifiers = "zh-rCN-$SCREEN")
class IslandTextFitChineseUiTest : IslandTextFitUiTest("zh")

/**
 * 「超级岛歌词」4 个标签与各子页在 393dp 宽下（含顶栏展开与收起两种状态）的文字完整性：
 * 每个 Text 都不能省略、溢出或被容器裁掉。
 * 需要 -PhleTestResources；每页渲染图存到 app/build/island-text-fit-250152/<语言>/。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
abstract class IslandTextFitUiTest(private val language: String) {

    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var context: Context
    private lateinit var prefs: SharedPreferences
    private var controller: ActivityController<ComponentActivity>? = null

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

    private fun show(heightDp: Int = EXPANDED_HEIGHT_DP, content: @Composable () -> Unit) {
        assumeTrue(runCatching { context.getString(R.string.tab_island_layout) }.isSuccess)
        val locale = if (language == "zh") "zh-rCN" else "en-rUS"
        RuntimeEnvironment.setQualifiers("$locale-w393dp-h${heightDp}dp-xxhdpi")
        val activityController = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller = activityController
        activityController.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(
                    LocalNavigator provides Navigator(mutableListOf<NavKey>()),
                    content = content,
                )
            }
        }
        compose.waitForIdle()
    }

    private fun openTab(labelRes: Int) {
        compose.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and
                hasAnyDescendant(hasText(context.getString(labelRes))),
            useUnmergedTree = true,
        ).performClick()
        compose.waitForIdle()
    }

    /** 当前界面里所有文字节点的问题清单。 */
    private fun textProblems(): List<String> {
        val nodes = compose.onAllNodes(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.Text),
            useUnmergedTree = true,
        )
        val count = nodes.fetchSemanticsNodes().size
        assertTrue("页面上应有文字", count > 0)
        return (0 until count).flatMap { index ->
            val node = nodes[index].fetchSemanticsNode()
            val text = node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }.orEmpty()
            val layouts = mutableListOf<TextLayoutResult>()
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
            val problems = mutableListOf<String>()
            assertTrue("「$text」读不到排版结果", text.isEmpty() || layouts.isNotEmpty())
            layouts.forEach { problems += overflowOf(it) }
            val visible = node.boundsInRoot
            val chip = chipInScrollingRow(node)
            if (chip != null) {
                // 横向滑动行里的筛选项可以暂时滑出视口，只要求文字没有被自己的筛选项裁掉。
                val outer = Rect(chip.positionInRoot, chip.size.toSize())
                val inner = Rect(node.positionInRoot, node.size.toSize())
                if (inner.left < outer.left - 1f || inner.right > outer.right + 1f ||
                    inner.top < outer.top - 1f || inner.bottom > outer.bottom + 1f
                ) {
                    problems += "超出所在筛选项（文字 $inner，筛选项 $outer）"
                }
            } else if (text.isNotEmpty() &&
                (visible.width < node.size.width - 1f || visible.height < node.size.height - 1f)
            ) {
                problems += "被容器裁掉（可见 ${visible.width}x${visible.height}，应为 ${node.size.width}x${node.size.height}）"
            }
            problems.map { "「$text」$it" }
        }
    }

    /** [node] 在动画分类的横向滑动行里时，返回它所在的筛选项。 */
    private fun chipInScrollingRow(node: SemanticsNode): SemanticsNode? {
        val ancestors = generateSequence(node.parent) { it.parent }.toList()
        if (ancestors.none { it.config.getOrNull(SemanticsProperties.TestTag) == LYRIC_ANIMATION_CATEGORY_ROW_TEST_TAG }) {
            return null
        }
        return ancestors.first { it.config.getOrNull(SemanticsProperties.Role) == Role.RadioButton }
    }

    /**
     * 一段文字排版后缺了什么。不能直接用 hasVisualOverflow：语义里取回的排版结果段落宽度是约束的最大宽度，
     * 节点只占文字本身的宽度，所以它的横向溢出标记对没截断的单行文字也为真；这里改为逐行核对实际行宽。
     */
    private fun overflowOf(layout: TextLayoutResult): List<String> {
        val problems = mutableListOf<String>()
        val lines = 0 until layout.lineCount
        if (lines.any(layout::isLineEllipsized)) problems += "省略号截断"
        if (layout.didOverflowHeight) problems += "高度放不下"
        if (layout.multiParagraph.didExceedMaxLines) problems += "超过最大行数"
        if (lines.any { layout.getLineRight(it) - layout.getLineLeft(it) > layout.size.width + 1f }) problems += "行宽超出"
        if (layout.lineCount > 0 && layout.getLineEnd(layout.lineCount - 1) < layout.layoutInput.text.length) {
            problems += "末尾缺字"
        }
        return problems
    }

    private fun check(page: String) {
        compose.waitForIdle()
        savePng(page)
        val problems = textProblems()
        assertEquals("$language $page 的文字应完整显示", emptyList<String>(), problems)
        checkDropdowns(page)
    }

    /** 逐个展开页面上的下拉项，弹出的选项文字同样要完整。 */
    private fun checkDropdowns(page: String) {
        val dropdowns = compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.DropdownList))
        val closedTexts = textCount()
        repeat(dropdowns.fetchSemanticsNodes().size) { index ->
            val node = dropdowns[index]
            if (node.fetchSemanticsNode().config.contains(SemanticsProperties.Disabled)) return@repeat
            node.performClick()
            compose.waitForIdle()
            assertTrue("$language $page 第 $index 个下拉项应已展开", textCount() > closedTexts)
            assertEquals("$language $page 第 $index 个下拉项的选项应完整显示", emptyList<String>(), textProblems())
            controller!!.get().onBackPressedDispatcher.onBackPressed()
            compose.waitForIdle()
            assertEquals("$language $page 第 $index 个下拉项应已收起", closedTexts, textCount())
        }
    }

    private fun textCount(): Int = compose.onAllNodes(
        SemanticsMatcher.keyIsDefined(SemanticsProperties.Text),
        useUnmergedTree = true,
    ).fetchSemanticsNodes().size

    private fun savePng(page: String) {
        val screen = WindowScreenshot.capture(controller!!.get())
        // 页面比内容高得多，裁掉底部的空白；只看左边三分之二，右下角的悬浮按钮不算内容。
        val background = screen.getPixel(screen.width / 2, screen.height - 1)
        var bottom = screen.height - 1
        val row = IntArray(screen.width * 2 / 3)
        while (bottom > 0) {
            screen.getPixels(row, 0, screen.width, 0, bottom, row.size, 1)
            if (row.any { it != background }) break
            bottom--
        }
        val cropped = Bitmap.createBitmap(screen, 0, 0, screen.width, (bottom + 48).coerceAtMost(screen.height))
        val directory = File("build/island-text-fit-250152/$language").apply { mkdirs() }
        File(directory, "$page.png").outputStream().use { cropped.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** 上滑收起顶栏并校验收起态标题单行完整、无省略溢出，且副标题在指定折叠标题生效后隐藏。 */
    private fun collapseAndCheck(
        page: String,
        collapsedTitleRes: Int,
        hiddenSubtitleRes: Int? = null,
        anchorTextRes: Int? = null,
        scrollableTag: String? = null,
    ) {
        compose.waitForIdle()
        val collapsedTitle = context.getString(collapsedTitleRes)
        val hiddenSubtitle = hiddenSubtitleRes?.let(context::getString)
        if (hiddenSubtitle != null) {
            assertTrue(
                "$language $page 展开时应显示副标题「$hiddenSubtitle」",
                compose.onAllNodes(hasText(hiddenSubtitle), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(),
            )
        }
        val anchorBeforeTop = anchorTextRes?.let { res ->
            compose.onAllNodes(hasText(context.getString(res)), useUnmergedTree = true)
                .fetchSemanticsNodes().first().positionInRoot.y
        }
        val titleBefore = findCollapsedBarTitleNode(collapsedTitle)
        assertTrue(
            "$language $page 展开时收起标题槽位应未显影",
            !hasDarkTextPixels(titleBefore.first.boundsInWindow),
        )
        val target = if (scrollableTag != null) compose.onNodeWithTag(scrollableTag) else compose.onRoot()
        repeat(2) {
            target.performTouchInput {
                swipeUp(startY = bottom * 0.88f, endY = top + 40f, durationMillis = 300)
            }
            compose.waitForIdle()
        }
        if (hiddenSubtitle != null) {
            assertEquals(
                "$language $page 收起后应隐藏副标题「$hiddenSubtitle」",
                0,
                compose.onAllNodes(hasText(hiddenSubtitle), useUnmergedTree = true).fetchSemanticsNodes().size,
            )
        }
        if (anchorBeforeTop != null) {
            val anchorAfterTop = compose.onAllNodes(hasText(context.getString(anchorTextRes)), useUnmergedTree = true)
                .fetchSemanticsNodes().first().positionInRoot.y
            val density = context.resources.displayMetrics.density
            assertTrue(
                "$language $page 顶栏应已收起并上移（before=$anchorBeforeTop, after=$anchorAfterTop）",
                anchorBeforeTop - anchorAfterTop >= 30f * density,
            )
        }
        val (titleNode, titleLayout) = findCollapsedBarTitleNode(collapsedTitle)
        assertTrue(
            "$language $page 收起标题「$collapsedTitle」应已在顶栏显影",
            hasDarkTextPixels(titleNode.boundsInWindow),
        )
        assertTrue(
            "$language $page 收起标题字号应小于大标题：${titleLayout.layoutInput.style.fontSize}",
            titleLayout.layoutInput.style.fontSize < 24.sp,
        )
        assertEquals("$language $page 收起标题「$collapsedTitle」应保持单行", 1, titleLayout.lineCount)
        assertEquals(
            "$language $page 收起标题「$collapsedTitle」存在排版问题",
            emptyList<String>(),
            overflowOf(titleLayout),
        )
        val visible = titleNode.boundsInRoot
        assertTrue(
            "$language $page 收起标题「$collapsedTitle」不应被容器裁掉（${visible.width}x${visible.height} vs ${titleNode.size.width}x${titleNode.size.height}）",
            visible.width >= titleNode.size.width - 1f && visible.height >= titleNode.size.height - 1f,
        )
        // 检查当前顶栏与页面上未因滚动边缘裁半的文字均无排版问题。
        val visibleProblems = compose.onAllNodes(
            SemanticsMatcher.keyIsDefined(SemanticsProperties.Text),
            useUnmergedTree = true,
        ).fetchSemanticsNodes().flatMap { node ->
            val text = node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }.orEmpty()
            val layouts = mutableListOf<TextLayoutResult>()
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
            val probs = layouts.flatMap(::overflowOf)
            probs.map { "「$text」$it" }
        }
        assertEquals("$language $page 收起状态文字不应省略或溢出", emptyList<String>(), visibleProblems)
        savePng("$page-collapsed")
    }

    private fun findCollapsedBarTitleNode(collapsedTitle: String): Pair<SemanticsNode, TextLayoutResult> {
        val candidates = compose.onAllNodes(hasText(collapsedTitle), useUnmergedTree = true).fetchSemanticsNodes()
        return candidates.mapNotNull { node ->
            val layouts = mutableListOf<TextLayoutResult>()
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
            layouts.firstOrNull()?.let { node to it }
        }.minByOrNull { (_, layout) -> layout.layoutInput.style.fontSize.value }
            ?: throw AssertionError("$language 应能找到收起后的顶栏标题「$collapsedTitle」")
    }

    private fun hasDarkTextPixels(rect: Rect): Boolean {
        val screen = WindowScreenshot.capture(controller!!.get())
        val left = rect.left.toInt().coerceIn(0, screen.width - 1)
        val right = rect.right.toInt().coerceIn(left, screen.width)
        val top = rect.top.toInt().coerceIn(0, screen.height - 1)
        val bottom = rect.bottom.toInt().coerceIn(top, screen.height)
        for (x in left until right) {
            for (y in top until bottom) {
                val pixel = screen.getPixel(x, y)
                if (android.graphics.Color.red(pixel) < 120 &&
                    android.graphics.Color.green(pixel) < 120 &&
                    android.graphics.Color.blue(pixel) < 120
                ) {
                    return true
                }
            }
        }
        return false
    }

    private fun workspacePrefs(portrait: Int, landscape: Int) {
        prefs.edit(commit = true) {
            putInt(RootConstants.KEY_HOOK_LYRIC_MODE, portrait)
            putInt(RootConstants.KEY_HOOK_LYRIC_MODE_LANDSCAPE, landscape)
        }
    }

    @Test
    fun layoutTab() {
        workspacePrefs(RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE, RootConstants.HOOK_LYRIC_MODE_FULL_ISLAND)
        prefs.edit(commit = true) {
            putBoolean(RootConstants.KEY_HOOK_ISLAND_DYNAMIC_WIDTH, true)
            putBoolean(RootConstants.KEY_HOOK_ISLAND_DYNAMIC_LIMIT, false)
        }
        show { HookSettingsPage() }
        check("1-tab-layout")
    }

    @Test
    fun componentsTab() {
        prefs.edit(commit = true) {
            putInt(RootConstants.KEY_HOOK_ISLAND_ALBUM_COVER_STYLE, RootConstants.ISLAND_ALBUM_COVER_STYLE_CIRCLE)
            putInt(IslandRealRhythmConfig.KEY_MODE, IslandRealRhythmConfig.MODE_CUSTOM)
            putInt(RootConstants.KEY_HOOK_ISLAND_PROGRESS_COLOR_MODE, RootConstants.ISLAND_PROGRESS_COLOR_MODE_CUSTOM)
        }
        show { HookSettingsPage() }
        openTab(R.string.tab_island_components)
        check("2-tab-components")
    }

    @Test
    fun scenesTab_fullPreview() = scenes(RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_FULL, "3-tab-scenes")

    @Test
    fun scenesTab_halfPreview() = scenes(RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_HALF, "3-tab-scenes-half-preview")

    private fun scenes(previewStyle: Int, name: String) {
        workspacePrefs(RootConstants.HOOK_LYRIC_MODE_FULL_ISLAND, RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE)
        prefs.edit(commit = true) {
            putBoolean(RootConstants.KEY_HOOK_NEXT_LYRIC_LINE, true)
            putBoolean(RootConstants.KEY_HOOK_ISLAND_INTERLUDE_MINIMAL_DISPLAY, true)
            putInt(RootConstants.KEY_HOOK_ISLAND_PURE_MUSIC_MODE, RootConstants.ISLAND_PURE_MUSIC_MODE_SONG_INFO)
            putBoolean(RootConstants.KEY_HOOK_ISLAND_RIGHT_ICON, false)
            putInt(RootConstants.KEY_HOOK_ISLAND_NEXT_SONG_PREVIEW_STYLE, previewStyle)
        }
        show { HookSettingsPage() }
        openTab(R.string.tab_island_scenes)
        check(name)
    }

    @Test
    fun lyricsTab_withLongestSummaries() {
        workspacePrefs(RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE, RootConstants.HOOK_LYRIC_MODE_FOLLOW_PORTRAIT)
        prefs.edit(commit = true) {
            putBoolean(RootConstants.KEY_HOOK_CUSTOM_TEXT_COLOR_ENABLED, false)
            putBoolean(RootConstants.KEY_HOOK_STATUS_BAR_TEXT_COLOR, true)
            putInt(RootConstants.KEY_HOOK_FONT_WEIGHT_MODE, 1)
            putInt(RootConstants.KEY_HOOK_TRANSLATION_DISPLAY, RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_PRONUNCIATION)
            putBoolean(RootConstants.KEY_HOOK_TRANSLATION_FALLBACK, true)
            putBoolean(RootConstants.KEY_HOOK_SWAP_TRANSLATION, true)
            putBoolean(RootConstants.KEY_HOOK_GRADIENT_PROGRESS, true)
            putBoolean(RootConstants.KEY_HOOK_SYLLABLE_RELATIVE, true)
            putBoolean(RootConstants.KEY_HOOK_WORD_MOTION_ENABLED, true)
            putBoolean(RootConstants.KEY_HOOK_MARQUEE_MODE, true)
            putBoolean(RootConstants.KEY_HOOK_MARQUEE_METADATA_MODE, true)
            putBoolean(RootConstants.KEY_HOOK_ANIM_ENABLE, true)
            putString(RootConstants.KEY_HOOK_ANIM_ID, "fade_out_right_zoom_in_left")
            putString(RootConstants.KEY_HOOK_SWITCH_ANIM_RATE, RootConstants.SWITCH_ANIM_RATE_CUSTOM)
        }
        show { HookSettingsPage() }
        openTab(R.string.tab_island_lyrics)
        check("4-tab-lyrics")
    }

    @Test
    fun textStylePage() {
        prefs.edit(commit = true) {
            putBoolean(RootConstants.KEY_HOOK_CUSTOM_TEXT_COLOR_ENABLED, true)
            putInt(RootConstants.KEY_HOOK_FONT_WEIGHT_MODE, 1)
        }
        show { LyricDisplayPage() }
        check("sub-text-style")
    }

    @Test
    fun translationPage() {
        prefs.edit(commit = true) {
            putInt(RootConstants.KEY_HOOK_TRANSLATION_DISPLAY, RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_TRANSLATION)
        }
        show { LyricTranslationPage() }
        check("sub-translation")
    }

    @Test
    fun verbatimPage() {
        prefs.edit(commit = true) { putBoolean(RootConstants.KEY_HOOK_WORD_MOTION_ENABLED, true) }
        show { VerbatimLyricPage() }
        check("sub-verbatim")
    }

    @Test
    fun scrollPage() {
        prefs.edit(commit = true) {
            putBoolean(RootConstants.KEY_HOOK_MARQUEE_MODE, true)
            putBoolean(RootConstants.KEY_HOOK_MARQUEE_INFINITE, true)
            putBoolean(RootConstants.KEY_HOOK_MARQUEE_METADATA_MODE, true)
            putBoolean(RootConstants.KEY_HOOK_MARQUEE_METADATA_INFINITE, true)
        }
        show { LyricScrollPage() }
        check("sub-scroll")
    }

    @Test
    fun animationPage_includingEveryPreviewLine() {
        prefs.edit(commit = true) {
            // 动画开着，速率下拉才可展开。
            putBoolean(RootConstants.KEY_HOOK_ANIM_ENABLE, true)
            putString(RootConstants.KEY_HOOK_SWITCH_ANIM_RATE, RootConstants.SWITCH_ANIM_RATE_CUSTOM)
        }
        show { LyricAnimationPage() }
        check("sub-animation")
        assertCategoryChipsScrollInOneRow()
        // 试播胶囊里的示例歌词是原生 TextView：三句都要整句放在一行里。
        repeat(3) {
            assertPreviewLineFits()
            compose.onNodeWithTag(LYRIC_ANIMATION_PREVIEW_TEST_TAG).performClick()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
            compose.waitForIdle()
        }
    }

    /** 分类筛选排成一行，首尾留白与页面卡片对齐，滑到头时末项完整可见。 */
    private fun assertCategoryChipsScrollInOneRow() {
        val density = context.resources.displayMetrics.density
        val inset = 12f * density
        val screenWidth = context.resources.displayMetrics.widthPixels.toFloat()
        val chips = compose.onAllNodes(
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton) and
                hasAnyAncestor(hasTestTag(LYRIC_ANIMATION_CATEGORY_ROW_TEST_TAG)),
        )
        val atStart = chips.fetchSemanticsNodes()
        assertEquals(LyricAnimationCategory.entries.size, atStart.size)
        assertEquals("筛选项应在同一行", 1, atStart.map { it.positionInRoot.y }.distinct().size)
        assertEquals(inset, atStart.first().positionInRoot.x, 1f)
        compose.onNodeWithTag(LYRIC_ANIMATION_CATEGORY_ROW_TEST_TAG)
            .performSemanticsAction(SemanticsActions.ScrollBy) { it(screenWidth, 0f) }
        compose.waitForIdle()
        val last = chips.fetchSemanticsNodes().last()
        assertEquals("末项应完整可见", last.size.width.toFloat(), last.boundsInRoot.width, 1f)
        assertTrue("末项右侧应留出页面边距", last.positionInRoot.x + last.size.width <= screenWidth - inset + 1f)
        savePng("sub-animation-categories-scrolled")
        compose.onNodeWithTag(LYRIC_ANIMATION_CATEGORY_ROW_TEST_TAG)
            .performSemanticsAction(SemanticsActions.ScrollBy) { it(-screenWidth, 0f) }
        compose.waitForIdle()
    }

    private fun assertPreviewLineFits() {
        fun collect(view: View): List<TextView> = when (view) {
            is TextView -> listOf(view)
            is ViewGroup -> (0 until view.childCount).flatMap { collect(view.getChildAt(it)) }
            else -> emptyList()
        }
        val lines = collect(controller!!.get().window.decorView)
        assertEquals(1, lines.size)
        val view = lines.single()
        val layout = view.layout
        assertEquals("「${view.text}」应整句排在一行", 1, layout.lineCount)
        assertEquals("「${view.text}」不应省略", 0, layout.getEllipsisCount(0))
        assertTrue("「${view.text}」不应超出胶囊", layout.getLineWidth(0) <= view.width)
    }

    @Test
    fun coverWhitelistPage() {
        show { HyperIslandAlbumCoverWhitelistPage() }
        check("sub-cover-whitelist")
    }

    @Test
    fun realRhythmPage_andItsResetDialog() {
        show { HyperIslandRealRhythmCustomPage() }
        check("sub-real-rhythm")
        compose.onNodeWithContentDescription(context.getString(R.string.action_real_rhythm_reset)).performClick()
        compose.waitForIdle()
        assertEquals("恢复默认确认框的文字应完整显示", emptyList<String>(), textProblems())
    }

    @Test
    fun pureMusicKeywordsPage() {
        show { HyperIslandPureMusicKeywordsPage() }
        check("sub-pure-music-keywords")
    }

    @Test
    fun layoutTab_collapsed() {
        workspacePrefs(RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE, RootConstants.HOOK_LYRIC_MODE_FULL_ISLAND)
        show(COLLAPSED_HEIGHT_DP) { HookSettingsPage() }
        collapseAndCheck(
            page = "1-tab-layout",
            collapsedTitleRes = R.string.title_hyper_island_lyrics,
            anchorTextRes = R.string.tab_island_layout,
            scrollableTag = hyperIslandTabListTestTag(HyperIslandWorkspaceTab.Layout),
        )
    }

    @Test
    fun componentsTab_collapsed() {
        prefs.edit(commit = true) {
            putInt(RootConstants.KEY_HOOK_ISLAND_ALBUM_COVER_STYLE, RootConstants.ISLAND_ALBUM_COVER_STYLE_CIRCLE)
            putInt(RootConstants.KEY_HOOK_ISLAND_PROGRESS_COLOR_MODE, RootConstants.ISLAND_PROGRESS_COLOR_MODE_SYSTEM_BLUE)
        }
        show(COLLAPSED_HEIGHT_DP) { HookSettingsPage() }
        openTab(R.string.tab_island_components)
        collapseAndCheck(
            page = "2-tab-components",
            collapsedTitleRes = R.string.title_hyper_island_lyrics,
            anchorTextRes = R.string.tab_island_components,
            scrollableTag = hyperIslandTabListTestTag(HyperIslandWorkspaceTab.Components),
        )
    }

    @Test
    fun scenesTab_collapsed() {
        workspacePrefs(RootConstants.HOOK_LYRIC_MODE_FULL_ISLAND, RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE)
        show(COLLAPSED_HEIGHT_DP) { HookSettingsPage() }
        openTab(R.string.tab_island_scenes)
        collapseAndCheck(
            page = "3-tab-scenes",
            collapsedTitleRes = R.string.title_hyper_island_lyrics,
            anchorTextRes = R.string.tab_island_scenes,
            scrollableTag = hyperIslandTabListTestTag(HyperIslandWorkspaceTab.Scenes),
        )
    }

    @Test
    fun lyricsTab_collapsed() {
        show(WORKSPACE_LYRICS_COLLAPSED_HEIGHT_DP) { HookSettingsPage() }
        openTab(R.string.tab_island_lyrics)
        collapseAndCheck(
            page = "4-tab-lyrics",
            collapsedTitleRes = R.string.title_hyper_island_lyrics,
            anchorTextRes = R.string.tab_island_lyrics,
            scrollableTag = hyperIslandTabListTestTag(HyperIslandWorkspaceTab.Lyrics),
        )
    }

    @Test
    fun textStylePage_collapsed() {
        show(COLLAPSED_HEIGHT_DP) { LyricDisplayPage() }
        collapseAndCheck("sub-text-style", R.string.title_text)
    }

    @Test
    fun translationPage_collapsed() {
        show(COMPACT_SUBPAGE_HEIGHT_DP) { LyricTranslationPage() }
        collapseAndCheck("sub-translation", R.string.title_translation)
    }

    @Test
    fun verbatimPage_collapsed() {
        show(COLLAPSED_HEIGHT_DP) { VerbatimLyricPage() }
        collapseAndCheck("sub-verbatim", R.string.title_verbatim_lyric)
    }

    @Test
    fun scrollPage_collapsed() {
        show(COLLAPSED_HEIGHT_DP) { LyricScrollPage() }
        collapseAndCheck("sub-scroll", R.string.title_marquee)
    }

    @Test
    fun animationPage_collapsed() {
        show(COLLAPSED_HEIGHT_DP) { LyricAnimationPage() }
        collapseAndCheck("sub-animation", R.string.title_lyric_anim)
    }

    @Test
    fun coverWhitelistPage_collapsed() {
        show(COMPACT_SUBPAGE_HEIGHT_DP) { HyperIslandAlbumCoverWhitelistPage() }
        collapseAndCheck("sub-cover-whitelist", R.string.title_island_album_cover_app_whitelist)
    }

    @Test
    fun realRhythmPage_collapsed() {
        show(COLLAPSED_HEIGHT_DP) { HyperIslandRealRhythmCustomPage() }
        collapseAndCheck("sub-real-rhythm", R.string.title_real_rhythm_custom)
    }

    @Test
    fun pureMusicKeywordsPage_collapsed() {
        show(COMPACT_SUBPAGE_HEIGHT_DP) { HyperIslandPureMusicKeywordsPage() }
        collapseAndCheck("sub-pure-music-keywords", R.string.title_island_pure_music_keywords)
    }
}
