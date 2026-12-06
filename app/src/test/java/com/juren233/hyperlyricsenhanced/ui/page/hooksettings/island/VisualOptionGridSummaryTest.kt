/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 两列横排格子的说明文字：最多 3 行完整显示，所在格子与同行格子一起自动长高。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VisualOptionGridSummaryTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private var controller: ActivityController<ComponentActivity>? = null

    @After
    fun tearDown() {
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
        assertNull("Compose 主线程调度器还有没跑的任务", ComposeMainDispatcher.pendingWork())
    }

    private fun render(summary: String) {
        val activityController = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller = activityController
        activityController.get().setContent {
            MiuixTheme(controller = ThemeUtils.themeController(1, 0)) {
                // 与设置页一样：卡片内两列，左右各留出卡片内边距。
                Box(Modifier.padding(horizontal = 24.dp)) {
                    VisualOptionGrid(
                        values = STYLES,
                        labels = LABELS,
                        selected = STYLES.first(),
                        onSelect = {},
                        columns = 2,
                        horizontal = true,
                        summaries = listOf(null, null, null, summary),
                    ) { CoverStyleRowGlyph(it) }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun tileHeight(label: String): Float =
        compose.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.RadioButton) and hasText(label))
            .getUnclippedBoundsInRoot().let { (it.bottom - it.top).value }

    private fun summaryLayout(summary: String): TextLayoutResult {
        val node = compose.onNode(hasText(summary), useUnmergedTree = true).fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        return layouts.single()
    }

    @Test
    fun threeLineSummary_isShownInFull_andGrowsItsRow() {
        render(THREE_LINE_SUMMARY)
        val layout = summaryLayout(THREE_LINE_SUMMARY)
        assertEquals("这段说明在两列格子里要排 3 行", 3, layout.lineCount)
        assertFalse("3 行以内不应出现省略号", (0 until layout.lineCount).any(layout::isLineEllipsized))
        assertFalse(layout.multiParagraph.didExceedMaxLines)
        assertEquals(THREE_LINE_SUMMARY.length, layout.getLineEnd(layout.lineCount - 1))

        val withSummary = tileHeight("应用 logo")
        assertEquals("同行两格等高", withSummary, tileHeight("应用图标"), 0.5f)
        assertTrue("带 3 行说明的格子应比没说明的行高（$withSummary vs ${tileHeight("默认")}）", withSummary > tileHeight("默认") + 20f)
    }

    @Test
    fun summary_isCappedAtThreeLines() {
        assertEquals(3, OPTION_TILE_SUMMARY_MAX_LINES)
        render(TOO_LONG_SUMMARY)
        val layout = summaryLayout(TOO_LONG_SUMMARY)
        assertEquals(OPTION_TILE_SUMMARY_MAX_LINES, layout.lineCount)
        assertTrue(layout.isLineEllipsized(layout.lineCount - 1))
    }

    private companion object {
        val STYLES = listOf(
            RootConstants.ISLAND_ALBUM_COVER_STYLE_DEFAULT,
            RootConstants.ISLAND_ALBUM_COVER_STYLE_CIRCLE,
            RootConstants.ISLAND_ALBUM_COVER_STYLE_APP_ICON,
            RootConstants.ISLAND_ALBUM_COVER_STYLE_APP_LOGO,
        )
        val LABELS = listOf("默认", "圆形", "应用图标", "应用 logo")
        const val THREE_LINE_SUMMARY = "Falls back to the app icon when no logo is available"
        const val TOO_LONG_SUMMARY =
            "Falls back to the app icon when no logo is available, and keeps following the lyric color afterwards"
    }
}
