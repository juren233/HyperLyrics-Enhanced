/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings

import android.content.Context
import android.content.SharedPreferences
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.IslandTouchConfig
import com.juren233.hyperlyricsenhanced.common.PrefsBridge
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.WindowScreenshot
import com.juren233.hyperlyricsenhanced.ui.navigation.LocalNavigator
import com.juren233.hyperlyricsenhanced.ui.navigation.Navigator
import com.juren233.hyperlyricsenhanced.ui.page.DynamicIslandNotificationPage
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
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
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import top.yukonga.miuix.kmp.nav.core.NavKey

private const val COLLAPSED_SCREEN = "w393dp-h640dp-xxhdpi"

@Config(sdk = [37], qualifiers = "en-rUS-$COLLAPSED_SCREEN")
class CollapsedTopBarTitleEnglishUiTest : CollapsedTopBarTitleUiTest("en")

@Config(sdk = [37], qualifiers = "zh-rCN-$COLLAPSED_SCREEN")
class CollapsedTopBarTitleChineseUiTest : CollapsedTopBarTitleUiTest("zh")

/**
 * 工作台以外页面在 393dp 宽下顶栏收起后的标题检查：
 * - Apple Music体验优化、超级岛触控配置：校验收起短标题与副标题隐藏；
 * - 三方在线源、通知型灵动岛歌词：只断言收起后不截断、不折行（不断言宽度占比）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
abstract class CollapsedTopBarTitleUiTest(private val language: String) {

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

    private fun show(heightDp: Int = 640, content: @Composable () -> Unit) {
        assumeTrue(runCatching { context.getString(R.string.title_apple_music_optimization_page) }.isSuccess)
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

    private fun assertCollapsedTitleFits(
        page: String,
        collapsedTitleRes: Int,
        hiddenSubtitleRes: Int? = null,
    ) {
        val collapsedTitle = context.getString(collapsedTitleRes)
        val hiddenSubtitle = hiddenSubtitleRes?.let(context::getString)
        if (hiddenSubtitle != null) {
            assertTrue(
                "$language $page 展开时应显示副标题「$hiddenSubtitle」",
                compose.onAllNodes(hasText(hiddenSubtitle), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty(),
            )
        }
        val titleBefore = findCollapsedBarTitleNode(collapsedTitle)
        assertTrue(
            "$language $page 展开时收起标题槽位应未显影",
            !hasDarkTextPixels(titleBefore.first.boundsInWindow),
        )

        repeat(2) {
            compose.onRoot().performTouchInput {
                swipeUp(startY = bottom * 0.85f, endY = top + 40f, durationMillis = 300)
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

        val (titleNode, layout) = findCollapsedBarTitleNode(collapsedTitle)
        assertTrue(
            "$language $page 收起标题「$collapsedTitle」应已在顶栏显影",
            hasDarkTextPixels(titleNode.boundsInWindow),
        )
        assertTrue(
            "$language $page 收起标题字号应小于大标题：${layout.layoutInput.style.fontSize}",
            layout.layoutInput.style.fontSize < 24.sp,
        )
        assertEquals("$language $page 收起标题「$collapsedTitle」不能折行", 1, layout.lineCount)
        assertTrue("$language $page 收起标题「$collapsedTitle」不能省略截断", !layout.isLineEllipsized(0))
        assertTrue("$language $page 收起标题「$collapsedTitle」不能高度溢出", !layout.didOverflowHeight)
        assertTrue("$language $page 收起标题「$collapsedTitle」不能超出最大行数", !layout.multiParagraph.didExceedMaxLines)
        assertTrue(
            "$language $page 收起标题「$collapsedTitle」行宽不应超出容器",
            layout.getLineRight(0) - layout.getLineLeft(0) <= layout.size.width + 1f,
        )
        val visible = titleNode.boundsInRoot
        assertTrue(
            "$language $page 收起标题「$collapsedTitle」不应被容器裁掉（${visible.width}x${visible.height} vs ${titleNode.size.width}x${titleNode.size.height}）",
            visible.width >= titleNode.size.width - 1f && visible.height >= titleNode.size.height - 1f,
        )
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

    @Test
    fun appleMusicOptimizationPage_collapsedTitleFitsWithoutSubtitle() {
        show { AppleMusicOptimizationPage() }
        assertCollapsedTitleFits(
            page = "AppleMusicOptimizationPage",
            collapsedTitleRes = R.string.title_apple_music_collapsed,
            hiddenSubtitleRes = R.string.summary_apple_music_optimization_page,
        )
    }

    @Test
    fun hyperIslandTouchSettingsPage_collapsedTitleFits() {
        prefs.edit(commit = true) { putBoolean(IslandTouchConfig.ENABLED, true) }
        show { HyperIslandTouchSettingsPage() }
        assertCollapsedTitleFits(
            page = "HyperIslandTouchSettingsPage",
            collapsedTitleRes = R.string.title_island_touch_collapsed,
        )
    }

    @Test
    fun onlineTranslationSourcesPage_collapsedTitleDoesNotTruncateOrWrap() {
        show { OnlineTranslationSourcesPage() }
        assertCollapsedTitleFits(
            page = "OnlineTranslationSourcesPage",
            collapsedTitleRes = R.string.title_online_translation_sources,
        )
    }

    @Test
    fun dynamicIslandNotificationPage_collapsedTitleDoesNotTruncateOrWrap() {
        show { DynamicIslandNotificationPage() }
        assertCollapsedTitleFits(
            page = "DynamicIslandNotificationPage",
            collapsedTitleRes = R.string.title_dynamic_island_lyrics,
        )
    }
}
