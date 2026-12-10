/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.search

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.WindowScreenshot
import com.juren233.hyperlyricsenhanced.ui.navigation.AppNavigation
import com.juren233.hyperlyricsenhanced.ui.navigation.Route
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.HyperIslandWorkspaceTab
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import java.io.File
import java.time.Duration
import kotlin.math.abs
import kotlin.math.max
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

/**
 * 全局设置搜索端到端 UI 测试（需要 -PhleTestResources）：
 * - 主页下拉在标题与顶部大卡片之间露出搜索框
 * - 仅开启「Apple Music 体验优化」（Apple Music 页作为首页）同样具备下拉搜索框
 * - 标题/副标题命中、空结果提示、取消关闭与跳转定位到目标页与标签页
 * - 生成浅色/深色关键界面预览截图至 build/settings-search-preview/
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsSearchUiTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app get() = RuntimeEnvironment.getApplication()
    private var controller: ActivityController<ComponentActivity>? = null

    @Before
    fun setUp() {
        assumeTrue(runCatching { app.getString(R.string.search_settings_placeholder) }.isSuccess)
    }

    @After
    fun tearDown() {
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
    }

    private fun mountMainApp(
        hyperIsland: Boolean,
        aod: Boolean,
        dynamicIsland: Boolean,
        appleMusic: Boolean,
        themeMode: Int = 1,
        lyricSource: String = RootConstants.DEFAULT_HOOK_LYRIC_SOURCE,
    ): ComponentActivity {
        app.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE).edit(commit = true) {
            clear()
            putBoolean(UIConstants.KEY_FEATURE_ENTRY_HYPER_ISLAND, hyperIsland)
            putBoolean(UIConstants.KEY_FEATURE_ENTRY_AOD_LYRICS, aod)
            putBoolean(UIConstants.KEY_FEATURE_ENTRY_DYNAMIC_ISLAND, dynamicIsland)
            putBoolean(UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC, appleMusic)
            putInt(UIConstants.KEY_THEME_MODE, themeMode)
            putString(RootConstants.KEY_HOOK_LYRIC_SOURCE, lyricSource)
        }
        val actController = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller = actController
        actController.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                AppNavigation(startRoute = Route.Main)
            }
        }
        settleUi()
        return actController.get()
    }

    private fun settleUi() {
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(600))
        compose.waitForIdle()
    }

    private fun saveScreenshot(activity: ComponentActivity, name: String): Bitmap {
        val outDir = File("build/settings-search-preview").apply { mkdirs() }
        val bitmap = WindowScreenshot.capture(activity)
        File(outDir, "$name.png").outputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        return bitmap
    }

    private fun colorDistance(a: Int, b: Int): Int {
        return max(
            abs(Color.red(a) - Color.red(b)),
            max(abs(Color.green(a) - Color.green(b)), abs(Color.blue(a) - Color.blue(b))),
        )
    }

    /**
     * 基于实际截图像素测量顶栏文字底边 -> 搜索胶囊顶边、搜索胶囊底边 -> 头卡顶边的视觉间距。
     */
    private fun assertSearchBarVerticalSymmetry(
        label: String,
        activity: ComponentActivity,
        bitmap: Bitmap,
        headerBounds: androidx.compose.ui.geometry.Rect,
        heroBounds: androidx.compose.ui.geometry.Rect,
    ) {
        val density = activity.resources.displayMetrics.density
        val bgColor = bitmap.getPixel(bitmap.width / 2, (10f * density).roundToInt())
        val sampleX = (bitmap.width * 3) / 4

        val scanInkStartX = headerBounds.left.roundToInt().coerceIn(0, bitmap.width - 1)
        val scanInkEndX = headerBounds.right.roundToInt().coerceIn(scanInkStartX + 1, bitmap.width)
        val scanInkStartY = headerBounds.top.roundToInt().coerceIn(0, bitmap.height - 1)
        val scanInkEndY = (headerBounds.bottom + 4f * density).roundToInt().coerceIn(scanInkStartY + 1, bitmap.height)
        var headerInkBottomY = -1
        for (y in scanInkStartY until scanInkEndY) {
            var hasInk = false
            for (x in scanInkStartX until scanInkEndX) {
                if (colorDistance(bitmap.getPixel(x, y), bgColor) >= 40) {
                    hasInk = true
                    break
                }
            }
            if (hasInk) headerInkBottomY = y
        }
        assertTrue("$label 未检测到顶栏文字墨迹底边", headerInkBottomY > 0)

        val pillSearchStart = headerInkBottomY + 1
        val pillSearchEnd = (heroBounds.top + 8f * density).roundToInt().coerceAtMost(bitmap.height)
        var pillTopY = -1
        for (y in pillSearchStart until pillSearchEnd) {
            if (colorDistance(bitmap.getPixel(sampleX, y), bgColor) >= 8) {
                pillTopY = y
                break
            }
        }
        assertTrue("$label 未检测到搜索框胶囊顶边", pillTopY > headerInkBottomY)

        var pillBottomY = -1
        for (y in pillTopY until pillSearchEnd) {
            if (colorDistance(bitmap.getPixel(sampleX, y), bgColor) < 8) {
                pillBottomY = y
                break
            }
        }
        assertTrue("$label 未检测到搜索框胶囊底边", pillBottomY > pillTopY)

        var heroTopY = -1
        for (y in pillBottomY until pillSearchEnd) {
            if (colorDistance(bitmap.getPixel(sampleX, y), bgColor) >= 8) {
                heroTopY = y
                break
            }
        }
        assertTrue("$label 未检测到头卡顶边", heroTopY > pillBottomY)

        val topGapDp = (pillTopY - headerInkBottomY) / density
        val bottomGapDp = (heroTopY - pillBottomY) / density
        val diffDp = abs(topGapDp - bottomGapDp)
        println(
            "[$label] headerInkBottomY=$headerInkBottomY, pill=[$pillTopY,$pillBottomY), " +
                "heroTopY=$heroTopY, topGapDp=%.2f, bottomGapDp=%.2f, diffDp=%.2f".format(
                    topGapDp,
                    bottomGapDp,
                    diffDp,
                ),
        )
        assertTrue(
            "$label 上下视觉间距差应 <= 2.5dp: top=%.2fdp, bottom=%.2fdp, diff=%.2fdp".format(
                topGapDp,
                bottomGapDp,
                diffDp,
            ),
            diffDp <= 2.5f,
        )
        assertTrue(
            "$label 下视觉间距应约为 12dp: bottom=%.2fdp".format(bottomGapDp),
            bottomGapDp in 10.5f..13.5f,
        )
    }

    @Test
    fun `home pull-down reveals search bar between title and hero card and jumps to target tab`() {
        val activity = mountMainApp(
            hyperIsland = true,
            aod = true,
            dynamicIsland = true,
            appleMusic = true,
            themeMode = 1,
        )

        val searchPlaceholder = app.getString(R.string.search_settings_placeholder)
        // 默认未下拉时不显示搜索框。
        assertTrue(compose.onAllNodesWithText(searchPlaceholder).fetchSemanticsNodes().isEmpty())

        // 在主页列表顶端下拉露出搜索框。
        val homeHeroText = app.getString(R.string.title_lyric_source)
        compose.onNodeWithText(homeHeroText).performTouchInput {
            swipeDown(startY = centerY, endY = bottom + 260f, durationMillis = 300L)
        }
        settleUi()

        val searchNode = compose.onNodeWithText(searchPlaceholder)
        searchNode.assertIsDisplayed()

        // 验证位置：在顶部标题下方、大磁铁（home_hero）上方。
        val titleBounds = compose.onAllNodesWithText("HyperLyrics Enhanced").onFirst().getUnclippedBoundsInRoot()
        val searchBounds = searchNode.getUnclippedBoundsInRoot()
        val heroBounds = compose.onNodeWithText(homeHeroText).getUnclippedBoundsInRoot()
        assertTrue("搜索框应在标题下方: title=${titleBounds.bottom}, search=${searchBounds.top}", searchBounds.top >= titleBounds.bottom)
        assertTrue("搜索框应在大磁铁上方: search=${searchBounds.bottom}, hero=${heroBounds.top}", searchBounds.bottom <= heroBounds.top)

        val homeBitmap = saveScreenshot(activity, "01-home-pulldown-search-light")
        val homeTitleBounds = compose.onAllNodesWithText("HyperLyrics Enhanced")
            .fetchSemanticsNodes()
            .maxBy { it.boundsInRoot.bottom }
            .boundsInRoot
        assertSearchBarVerticalSymmetry(
            label = "HomePage",
            activity = activity,
            bitmap = homeBitmap,
            headerBounds = homeTitleBounds,
            heroBounds = compose.onNodeWithText(homeHeroText).fetchSemanticsNode().boundsInRoot,
        )

        // 点搜索框进入浮层。
        searchNode.performClick()
        settleUi()

        compose.onNodeWithText(app.getString(R.string.search_settings_hint)).assertIsDisplayed()
        compose.onNodeWithText(app.getString(android.R.string.cancel)).assertIsDisplayed()
        saveScreenshot(activity, "02-search-overlay-hint-light")

        // 搜不存在的词展示空结果提示。
        compose.onNode(hasSetTextAction()).performTextInput("不存在的设置项xyz")
        settleUi()
        compose.onNodeWithText(app.getString(R.string.search_settings_empty, "不存在的设置项xyz")).assertIsDisplayed()
        saveScreenshot(activity, "03-search-overlay-empty-light")

        // 搜副标题命中（「内置插件」仅存在于 summary_lyric_source_apple_music_builtin）。
        compose.onNode(hasSetTextAction()).performTextReplacement("内置插件")
        settleUi()
        compose.onNodeWithText(app.getString(R.string.summary_lyric_source_apple_music_builtin)).assertIsDisplayed()
        compose.onNodeWithText(app.getString(R.string.title_lyric_settings)).assertIsDisplayed()

        // 搜组件标签页设置项并点击跳转到超级岛组件标签页。
        val targetTitle = app.getString(R.string.title_island_progress_color)
        compose.onNode(hasSetTextAction()).performTextReplacement(targetTitle)
        settleUi()
        compose.onNodeWithText("超级岛歌词 › 组件").assertIsDisplayed()
        saveScreenshot(activity, "04-search-overlay-results-light")

        compose.onNodeWithText("超级岛歌词 › 组件").performClick()
        settleUi()

        // 应跳转到「超级岛歌词」页并自动切换到「组件」标签、定位并滚动到该设置项。
        val componentsTabLabel = app.getString(HyperIslandWorkspaceTab.Components.labelRes)
        compose.onNode(
            SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab) and hasAnyDescendant(hasText(componentsTabLabel)),
            useUnmergedTree = true,
        ).assertIsSelected()
        compose.onNodeWithText(targetTitle).assertIsDisplayed()
        saveScreenshot(activity, "05-search-jump-target-light")
    }

    @Test
    fun `home cancel closes search overlay and dark theme previews render cleanly`() {
        val activity = mountMainApp(
            hyperIsland = true,
            aod = false,
            dynamicIsland = true,
            appleMusic = false,
            themeMode = 5,
        )

        val searchPlaceholder = app.getString(R.string.search_settings_placeholder)
        compose.onNodeWithText(app.getString(R.string.title_lyric_source)).performTouchInput {
            swipeDown(startY = centerY, endY = bottom + 260f, durationMillis = 300L)
        }
        settleUi()
        saveScreenshot(activity, "07-home-pulldown-dark")

        val pillNodeBefore = compose.onNodeWithText(searchPlaceholder)
        val pillTopBefore = pillNodeBefore.fetchSemanticsNode().boundsInRoot.top
        pillNodeBefore.performClick()
        settleUi()
        compose.onNode(hasSetTextAction()).performTextInput(app.getString(R.string.title_remove_focus_whitelist))
        settleUi()
        saveScreenshot(activity, "08-search-overlay-results-dark")

        // 点取消按钮回到主页。
        compose.onNodeWithText(app.getString(android.R.string.cancel)).performClick()
        settleUi()
        assertTrue(compose.onAllNodesWithText(app.getString(R.string.search_settings_hint)).fetchSemanticsNodes().isEmpty())
        val pillNodeAfter = compose.onNodeWithText(searchPlaceholder)
        pillNodeAfter.assertIsDisplayed()
        assertEquals(pillTopBefore, pillNodeAfter.fetchSemanticsNode().boundsInRoot.top, 0.5f)
    }

    @Test
    fun `apple music optimization page as sole home reveals pull-down search bar`() {
        val activity = mountMainApp(
            hyperIsland = false,
            aod = false,
            dynamicIsland = false,
            appleMusic = true,
            themeMode = 1,
            lyricSource = "lyricinfo",
        )

        // 此时主页已隐藏，直接以 Apple Music 体验优化页为首页。
        val amTitle = app.getString(R.string.title_apple_music_optimization_page)
        val amSubtitle = app.getString(R.string.summary_apple_music_optimization_page)
        val amHeroTitle = app.getString(R.string.apple_music_hero_unavailable)
        compose.onNodeWithText(amTitle).assertIsDisplayed()
        compose.onNodeWithText(amHeroTitle).assertIsDisplayed()

        val searchPlaceholder = app.getString(R.string.search_settings_placeholder)
        assertTrue(compose.onAllNodesWithText(searchPlaceholder).fetchSemanticsNodes().isEmpty())

        compose.onNodeWithText(amHeroTitle).performTouchInput {
            swipeDown(startY = centerY, endY = bottom + 260f, durationMillis = 300L)
        }
        settleUi()

        val searchNode = compose.onNodeWithText(searchPlaceholder)
        searchNode.assertIsDisplayed()

        val subtitleBottomPx = compose.onAllNodesWithText(amSubtitle)
            .fetchSemanticsNodes()
            .maxOf { it.boundsInRoot.bottom }
        val searchPxBounds = searchNode.fetchSemanticsNode().boundsInRoot
        val heroPxBounds = compose.onNodeWithText(amHeroTitle).fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Apple Music 首页搜索框应在副标题下方: subtitleBottom=$subtitleBottomPx, searchTop=${searchPxBounds.top}",
            searchPxBounds.top >= subtitleBottomPx,
        )
        assertTrue(
            "Apple Music 首页搜索框应在大磁铁上方: searchBottom=${searchPxBounds.bottom}, heroTop=${heroPxBounds.top}",
            searchPxBounds.bottom <= heroPxBounds.top,
        )
        val amBitmap = saveScreenshot(activity, "06-apple-music-pulldown-search-light")
        val amSubtitleBounds = compose.onAllNodesWithText(amSubtitle)
            .fetchSemanticsNodes()
            .maxBy { it.boundsInRoot.bottom }
            .boundsInRoot
        assertSearchBarVerticalSymmetry(
            label = "AppleMusicOptimizationPage",
            activity = activity,
            bitmap = amBitmap,
            headerBounds = amSubtitleBounds,
            heroBounds = heroPxBounds,
        )

        // 搜索被自动重映射到「应用设置」页的「移除焦点通知白名单」并跳转。
        searchNode.performClick()
        settleUi()
        val whitelistTitle = app.getString(R.string.title_remove_focus_whitelist)
        compose.onNode(hasSetTextAction()).performTextInput(whitelistTitle)
        settleUi()
        val appSettingsPath = app.getString(R.string.title_settings_page)
        compose.onNodeWithText(appSettingsPath).assertIsDisplayed()
        compose.onNodeWithText(appSettingsPath).performClick()
        settleUi()

        compose.onNodeWithText(whitelistTitle).assertIsDisplayed()
    }

    @Test
    fun `home mid pull-down clips search bar strictly below title without occluding title pixels`() {
        val activity = mountMainApp(
            hyperIsland = true,
            aod = true,
            dynamicIsland = true,
            appleMusic = true,
            themeMode = 1,
        )

        val searchPlaceholder = app.getString(R.string.search_settings_placeholder)
        val slotMatcher = SemanticsMatcher.expectValue(
            SemanticsProperties.StateDescription,
            searchPlaceholder,
        )
        val titleBounds = compose.onAllNodesWithText("HyperLyrics Enhanced")
            .fetchSemanticsNodes()
            .maxBy { it.boundsInRoot.bottom }
            .boundsInRoot
        val baselineBitmap = WindowScreenshot.capture(activity)

        val homeHeroText = app.getString(R.string.title_lyric_source)
        val density = activity.resources.displayMetrics.density
        val fullSlotHeightPx = SettingsSearchDefaults.DefaultRevealSlotHeight.value * density
        // 按住不松手向下拖入半展开区间（revealFraction ∈ [0.35f, 0.55f]）。
        compose.onNodeWithText(homeHeroText).performTouchInput {
            down(center)
            moveBy(Offset(0f, 96f))
        }
        compose.waitForIdle()
        var slotHeightPx = compose.onNode(slotMatcher).fetchSemanticsNode().boundsInRoot.height
        while (slotHeightPx < fullSlotHeightPx * 0.40f) {
            compose.onNodeWithText(homeHeroText).performTouchInput {
                moveBy(Offset(0f, 12f))
            }
            compose.waitForIdle()
            slotHeightPx = compose.onNode(slotMatcher).fetchSemanticsNode().boundsInRoot.height
        }
        val revealFraction = slotHeightPx / fullSlotHeightPx
        assertTrue(
            "半展开 revealFraction 应在 0.35..0.55 区间，实际=$revealFraction",
            revealFraction in 0.35f..0.55f,
        )

        val midBitmap = saveScreenshot(activity, "09-home-pulldown-mid-reveal-light")
        compose.onNodeWithText(homeHeroText).performTouchInput { up() }

        // 忽略 HeroCard 自身 1-LSB 环境阴影随下移造成的 246↔247 微差，任何 >= 2 的变化（胶囊最小差值为 6）即判越界。
        val titleClipBottomY = titleBounds.bottom.toInt().coerceIn(1, baselineBitmap.height)
        var changedTitlePixels = 0
        var maxDiff = 0
        var minDiffY = Int.MAX_VALUE
        var maxDiffY = -1
        for (y in 0 until titleClipBottomY) {
            for (x in 0 until baselineBitmap.width) {
                val basePx = baselineBitmap.getPixel(x, y)
                val midPx = midBitmap.getPixel(x, y)
                val dist = colorDistance(basePx, midPx)
                if (dist > maxDiff) maxDiff = dist
                if (dist > 1) {
                    changedTitlePixels++
                    if (y < minDiffY) minDiffY = y
                    if (y > maxDiffY) maxDiffY = y
                }
            }
        }
        assertEquals(
            "半拉开状态下标题区域（y < $titleClipBottomY）不应有像素越界变化 " +
                "(maxDiff=$maxDiff, yRange=[$minDiffY..$maxDiffY])",
            0,
            changedTitlePixels,
        )

        // 确认槽位内部确实画出了半展开的搜索框胶囊，而不是完全透明未绘制。
        val sampleX = (midBitmap.width * 3) / 4
        val bgColor = baselineBitmap.getPixel(sampleX, (10f * density).roundToInt())
        val slotStartY = titleClipBottomY
        val slotEndY = (titleClipBottomY + slotHeightPx.roundToInt() + (12f * density).roundToInt())
            .coerceAtMost(midBitmap.height)
        var revealedSlotPixels = 0
        for (y in slotStartY until slotEndY) {
            if (colorDistance(midBitmap.getPixel(sampleX, y), bgColor) >= 4) {
                revealedSlotPixels++
            }
        }
        assertTrue(
            "半展开槽位内应可见渐显的搜索框像素，实际=$revealedSlotPixels",
            revealedSlotPixels > 0,
        )
    }

    @Test
    fun `search overlay scrolls results behind blurred top bar with accurate top padding`() {
        val activity = mountMainApp(
            hyperIsland = true,
            aod = true,
            dynamicIsland = true,
            appleMusic = true,
            themeMode = 5,
        )
        app.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE).edit(commit = true) {
            putBoolean(UIConstants.KEY_TOP_BAR_PROGRESSIVE_BLUR, true)
        }
        settleUi()

        val searchPlaceholder = app.getString(R.string.search_settings_placeholder)
        compose.onNodeWithText(app.getString(R.string.title_lyric_source)).performTouchInput {
            swipeDown(startY = centerY, endY = bottom + 260f, durationMillis = 300L)
        }
        settleUi()
        compose.onNodeWithText(searchPlaceholder).performClick()
        settleUi()

        compose.onNode(hasSetTextAction()).performTextInput("歌词")
        settleUi()

        val inputNode = compose.onNode(hasSetTextAction())
        val inputBoundsBefore = inputNode.fetchSemanticsNode().boundsInRoot
        val resultCountMatcher = hasText("找到", substring = true)
        val countBoundsBefore = compose.onNode(resultCountMatcher).fetchSemanticsNode().boundsInRoot
        assertTrue(
            "进入 EXPANDED 首帧结果统计不应被搜索顶栏遮挡: countTop=${countBoundsBefore.top}, inputBottom=${inputBoundsBefore.bottom}",
            countBoundsBefore.top >= inputBoundsBefore.bottom,
        )

        // 向上滑动结果列表，使结果卡片滚入搜索顶栏背后。
        compose.onNode(resultCountMatcher).performTouchInput {
            swipeUp(startY = bottom + 360f, endY = top - 240f, durationMillis = 350L)
        }
        settleUi()

        val inputBoundsAfter = inputNode.fetchSemanticsNode().boundsInRoot
        assertEquals(
            "滚动结果列表时搜索顶栏应固定在顶部",
            inputBoundsBefore.top,
            inputBoundsAfter.top,
            1f,
        )
        compose.onNodeWithText(app.getString(android.R.string.cancel)).assertIsDisplayed()

        // 验证结果列表确实向上滚动并进入顶栏背后区域（结果统计行已滚出顶部或高于顶栏底边）。
        val countNodesAfter = compose.onAllNodes(resultCountMatcher).fetchSemanticsNodes()
        val scrolledBehindTopBar = countNodesAfter.isEmpty() ||
            countNodesAfter.first().boundsInRoot.top < inputBoundsAfter.bottom
        assertTrue("结果列表向上滚动后应进入搜索顶栏背后", scrolledBehindTopBar)

        val scrolledBitmap = saveScreenshot(activity, "10-search-overlay-scrolled-dark")
        assertTrue("滚动截图尺寸应有效", scrolledBitmap.width > 0 && scrolledBitmap.height > 0)

        // 切换为整栏模糊同样正常渲染不崩溃。
        app.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE).edit(commit = true) {
            putBoolean(UIConstants.KEY_TOP_BAR_PROGRESSIVE_BLUR, false)
        }
        settleUi()
        inputNode.assertIsDisplayed()
    }

    @Test
    fun `home pull-down keeps search bar fully expanded during overscroll return and collapses only after reaching top`() {
        val activity = mountMainApp(
            hyperIsland = true,
            aod = true,
            dynamicIsland = true,
            appleMusic = true,
            themeMode = 1,
        )

        val searchPlaceholder = app.getString(R.string.search_settings_placeholder)
        val slotMatcher = SemanticsMatcher.expectValue(
            SemanticsProperties.StateDescription,
            searchPlaceholder,
        )
        val homeHeroText = app.getString(R.string.title_lyric_source)
        val density = activity.resources.displayMetrics.density
        val fullSlotHeightPx = SettingsSearchDefaults.DefaultRevealSlotHeight.value * density
        val heroBaselineTop = compose.onNodeWithText(homeHeroText).fetchSemanticsNode().boundsInRoot.top

        // 场景 A：按住不松手持续下拉，完全展开搜索框后继续下拉触发 Miuix 回弹过冲。
        compose.onNodeWithText(homeHeroText).performTouchInput {
            down(center)
            moveBy(Offset(0f, 30f))
            moveBy(Offset(0f, fullSlotHeightPx))
            moveBy(Offset(0f, 260f))
        }
        compose.waitForIdle()

        val searchNode = compose.onNodeWithText(searchPlaceholder)
        searchNode.assertIsDisplayed()
        val expandedSlotHeightPx = compose.onNode(slotMatcher).fetchSemanticsNode().boundsInRoot.height
        assertEquals(
            "完全下拉后搜索框槽位应达到完整高度",
            fullSlotHeightPx,
            expandedSlotHeightPx,
            2f,
        )
        val heroOverscrolledTop = compose.onNodeWithText(homeHeroText).fetchSemanticsNode().boundsInRoot.top
        assertTrue(
            "继续下拉应触发列表向下回弹过冲: heroOverscrolledTop=$heroOverscrolledTop, " +
                "expected > ${heroBaselineTop + expandedSlotHeightPx + 10f}",
            heroOverscrolledTop > heroBaselineTop + expandedSlotHeightPx + 10f,
        )

        // 保持手指不松开，向上回推一小段距离（仍在过冲区间、列表头卡尚未回到顶部）。
        compose.onNodeWithText(homeHeroText).performTouchInput {
            moveBy(Offset(0f, -45f))
        }
        compose.waitForIdle()

        searchNode.assertIsDisplayed()
        val slotHeightDuringOverscrollReturn = compose.onNode(slotMatcher).fetchSemanticsNode().boundsInRoot.height
        val heroDuringOverscrollReturnTop = compose.onNodeWithText(homeHeroText).fetchSemanticsNode().boundsInRoot.top
        assertTrue(
            "向上回推应先回退列表过冲位置: before=$heroOverscrolledTop, after=$heroDuringOverscrollReturnTop",
            heroDuringOverscrollReturnTop < heroOverscrolledTop,
        )
        assertTrue(
            "列表头卡此时应仍停在回弹区、尚未回到顶栏下方基准线: top=$heroDuringOverscrollReturnTop, " +
                "baseline=${heroBaselineTop + expandedSlotHeightPx}",
            heroDuringOverscrollReturnTop > heroBaselineTop + expandedSlotHeightPx + 2f,
        )
        assertEquals(
            "过冲未回顶前搜索框应保持完全展开、绝不提前收缩",
            expandedSlotHeightPx,
            slotHeightDuringOverscrollReturn,
            0.5f,
        )

        // 场景 B：继续不松手往上推，过冲归零并进一步上滑挤压，搜索框才顺滑收起消失。
        compose.onNodeWithText(homeHeroText).performTouchInput {
            moveBy(Offset(0f, -320f))
            up()
        }
        settleUi()

        assertTrue(
            "过冲回顶并继续上滑挤压后搜索框应收起消失",
            compose.onAllNodesWithText(searchPlaceholder).fetchSemanticsNodes().isEmpty(),
        )
    }

    @Test
    fun `home search excludes settings of disabled feature entries and updates when toggled`() {
        mountMainApp(
            hyperIsland = true,
            aod = false,
            dynamicIsland = false,
            appleMusic = false,
            themeMode = 1,
        )

        val searchPlaceholder = app.getString(R.string.search_settings_placeholder)
        val homeHeroText = app.getString(R.string.title_lyric_source)
        compose.onNodeWithText(homeHeroText).performTouchInput {
            swipeDown(startY = centerY, endY = bottom + 260f, durationMillis = 300L)
        }
        settleUi()

        compose.onNodeWithText(searchPlaceholder).performClick()
        settleUi()

        // 已关闭的功能入口（AOD、通知型灵动岛、Apple Music）及其设置项搜不到。
        val closedLockScreenAod = app.getString(R.string.title_lock_screen_aod)
        compose.onNode(hasSetTextAction()).performTextInput(closedLockScreenAod)
        settleUi()
        compose.onNodeWithText(app.getString(R.string.search_settings_empty, closedLockScreenAod)).assertIsDisplayed()

        val closedNotificationConfig = app.getString(R.string.title_dynamic_island_config)
        compose.onNode(hasSetTextAction()).performTextReplacement(closedNotificationConfig)
        settleUi()
        compose.onNodeWithText(app.getString(R.string.search_settings_empty, closedNotificationConfig)).assertIsDisplayed()

        val closedAppleMusicSetting = app.getString(R.string.title_apple_music_hide_mandarin_pinyin)
        compose.onNode(hasSetTextAction()).performTextReplacement(closedAppleMusicSetting)
        settleUi()
        compose.onNodeWithText(app.getString(R.string.search_settings_empty, closedAppleMusicSetting)).assertIsDisplayed()

        // 已开启的「米系超级岛歌词」仍可搜到。
        val islandProgressColor = app.getString(R.string.title_island_progress_color)
        compose.onNode(hasSetTextAction()).performTextReplacement(islandProgressColor)
        settleUi()
        compose.onNodeWithText("超级岛歌词 › 组件").assertIsDisplayed()

        // 取消搜索，进入应用设置，开启「米系息屏歌词」并关闭「米系超级岛歌词」。
        compose.onNodeWithText(app.getString(android.R.string.cancel)).performClick()
        settleUi()
        compose.onNodeWithContentDescription(app.getString(R.string.title_app_settings)).performClick()
        settleUi()

        compose.onNode(
            hasText(app.getString(R.string.title_aod_lyrics)) and
                hasText(app.getString(R.string.feature_entry_state_hidden)),
        ).performScrollTo().performClick()
        settleUi()
        compose.onNode(
            hasText(app.getString(R.string.title_miui_systemui_enhancement)) and
                hasText(app.getString(R.string.feature_entry_state_shown)),
        ).performScrollTo().performClick()
        settleUi()
        compose.onNodeWithContentDescription(app.getString(R.string.back)).performClick()
        settleUi()

        // 回到主页重新打开搜索：刚关闭的超级岛设置（含子页面/触控/媒体卡片）已搜不到，刚开启的 AOD 可搜到。
        compose.onNodeWithText(searchPlaceholder).performClick()
        settleUi()

        compose.onNode(hasSetTextAction()).performTextInput(islandProgressColor)
        settleUi()
        compose.onNodeWithText(app.getString(R.string.search_settings_empty, islandProgressColor)).assertIsDisplayed()

        val islandTouchTap = app.getString(R.string.island_touch_tap)
        compose.onNode(hasSetTextAction()).performTextReplacement(islandTouchTap)
        settleUi()
        compose.onNodeWithText(app.getString(R.string.search_settings_empty, islandTouchTap)).assertIsDisplayed()

        val mediaCardBg = app.getString(R.string.media_card_background_style)
        compose.onNode(hasSetTextAction()).performTextReplacement(mediaCardBg)
        settleUi()
        compose.onNodeWithText(app.getString(R.string.search_settings_empty, mediaCardBg)).assertIsDisplayed()

        val verbatimGradient = app.getString(R.string.title_gradient_progress)
        compose.onNode(hasSetTextAction()).performTextReplacement(verbatimGradient)
        settleUi()
        compose.onNodeWithText(app.getString(R.string.search_settings_empty, verbatimGradient)).assertIsDisplayed()

        compose.onNode(hasSetTextAction()).performTextReplacement(closedLockScreenAod)
        settleUi()
        compose.onNodeWithText("主页").assertIsDisplayed()
    }
}
