/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.log

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.navigation.LocalNavigator
import com.juren233.hyperlyricsenhanced.ui.navigation.Navigator
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import com.juren233.hyperlyricsenhanced.utils.loganalysis.LogEvidence
import com.juren233.hyperlyricsenhanced.utils.loganalysis.LogFinding
import org.junit.After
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

/**
 * 验证日志分析结论卡展开/收起「查看依据」时，下方操作按钮随高度连续移动，
 * 不会在展开首帧或收起末帧（AnimatedVisibility 退场移除节点时）突然跳动 6dp。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
class LogAnalysisEvidenceCollapseUiTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app get() = RuntimeEnvironment.getApplication()
    private var controller: ActivityController<ComponentActivity>? = null

    @Before
    fun setUp() {
        assumeTrue(runCatching { app.getString(R.string.log_analysis_hide_evidence) }.isSuccess)
    }

    @After
    fun tearDown() {
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
    }

    private fun sampleFinding(): LogFinding.AmPlusPlusConflict = LogFinding.AmPlusPlusConflict(
        packages = listOf("dev.amenhancer.module"),
        standalonePlayerDetected = true,
        isXiaomiDevice = true,
        evidence = listOf(
            LogEvidence.Line(
                "[ 2026-12-29T21:44:03.880     10361: 11382: 11382 I/LSPosedFramework ] " +
                    "(com.apple.android.music)[dev.amenhancer.module,AppleMusicEnhancer,2c76-1,0,1] " +
                    "standalone_player: ACTIVE - 独立播放器已就绪 [7.1.0 (1635)]",
            ),
        ),
    )

    private fun showFinding(initiallyShowEvidence: Boolean) {
        val finding = sampleFinding()
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(LocalNavigator provides Navigator(mutableListOf())) {
                    FindingDetails(
                        finding = finding,
                        startPadding = 0.dp,
                        onReanalyze = {},
                        initiallyShowEvidence = initiallyShowEvidence,
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun collapsingEvidence_movesActionButtonSmoothlyWithoutTailSnap() {
        showFinding(initiallyShowEvidence = true)
        val buttonLabel = app.getString(R.string.action_open_lsposed_manager)
        val hideLabel = app.getString(R.string.log_analysis_hide_evidence)

        val expandedButtonTop = compose.onNodeWithText(buttonLabel).getUnclippedBoundsInRoot().top.value

        compose.mainClock.autoAdvance = false
        compose.onNodeWithText(hideLabel).performClick()

        val tops = mutableListOf(expandedButtonTop)
        repeat(45) {
            compose.mainClock.advanceTimeBy(16L)
            compose.waitForIdle()
            tops += compose.onNodeWithText(buttonLabel).getUnclippedBoundsInRoot().top.value
        }

        val collapsedButtonTop = tops.last()
        assertTrue(
            "收起依据后按钮应明显上移 (expanded=$expandedButtonTop, collapsed=$collapsedButtonTop)",
            expandedButtonTop - collapsedButtonTop > 40f,
        )

        // 校验每帧单调上移且减速后不再出现突然回弹/末帧跳变（旧版 spacedBy 在末帧会突然跳升 6dp）。
        val deltas = tops.zipWithNext { prev, curr -> prev - curr }
        deltas.forEachIndexed { frame, delta ->
            assertTrue("第 $frame 帧按钮不应反向回落 (delta=$delta)", delta >= -0.05f)
        }
        val peakIndex = deltas.indices.maxByOrNull { deltas[it] } ?: 0
        for (i in (peakIndex + 1) until deltas.size) {
            assertTrue(
                "收起尾段第 $i 帧出现突跳: prev=${deltas[i - 1]}dp, curr=${deltas[i]}dp, all=$deltas",
                deltas[i] <= deltas[i - 1] + 0.75f,
            )
        }
    }

    @Test
    fun expandingEvidence_doesNotJumpOnFirstFrameBeforeGrowing() {
        showFinding(initiallyShowEvidence = false)
        val buttonLabel = app.getString(R.string.action_open_lsposed_manager)
        val showLabel = app.getString(R.string.log_analysis_show_evidence)

        val collapsedButtonTop = compose.onNodeWithText(buttonLabel).getUnclippedBoundsInRoot().top.value

        compose.mainClock.autoAdvance = false
        compose.onNodeWithText(showLabel).performClick()
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()

        val firstFrameTop = compose.onNodeWithText(buttonLabel).getUnclippedBoundsInRoot().top.value
        assertTrue(
            "展开首帧按钮不应在依据区高度仍为 0 时突跳 6dp (collapsed=$collapsedButtonTop, firstFrame=$firstFrameTop)",
            firstFrameTop - collapsedButtonTop < 1.5f,
        )
    }
}
