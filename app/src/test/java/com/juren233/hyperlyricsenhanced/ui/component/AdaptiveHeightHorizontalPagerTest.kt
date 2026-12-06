/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.component

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs

/**
 * [AdaptiveHeightHorizontalPager] 高度自适应与置顶防跳动 Robolectric 测试。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "w393dp-h852dp-xxhdpi")
class AdaptiveHeightHorizontalPagerTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private var controller: ActivityController<ComponentActivity>? = null

    @After
    fun tearDown() {
        compose.mainClock.autoAdvance = true
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
        assertNull("Compose 主线程调度器还有没跑的任务", ComposeMainDispatcher.pendingWork())
    }

    private fun launchContent(content: @Composable () -> Unit) {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                content()
            }
        }
        compose.waitForIdle()
    }

    private fun heightDp(tag: String): Dp {
        val bounds = compose.onNodeWithTag(tag).getUnclippedBoundsInRoot()
        return bounds.bottom - bounds.top
    }

    private fun assertHeightNear(expected: Dp, actual: Dp, tolerance: Dp = 1.dp) {
        assertTrue(
            "预期高度 $expected，实际 $actual（允许误差 $tolerance）",
            abs(expected.value - actual.value) <= tolerance.value,
        )
    }

    @Test
    fun switchesBetweenTallAndShortPagesAndRestoresTallHeight() {
        lateinit var pagerState: PagerState
        lateinit var scope: CoroutineScope

        launchContent {
            pagerState = rememberPagerState { 2 }
            scope = rememberCoroutineScope()
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                item(key = "pager") {
                    AdaptiveHeightHorizontalPager(
                        state = pagerState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pager"),
                        minHeight = 0.dp,
                        beyondViewportPageCount = 1,
                    ) { page ->
                        val height = if (page == 0) 1200.dp else 160.dp
                        Box(modifier = Modifier.fillMaxWidth().height(height))
                    }
                }
            }
        }

        assertHeightNear(1200.dp, heightDp("pager"))

        compose.runOnUiThread {
            scope.launch { pagerState.animateScrollToPage(1) }
        }
        compose.waitForIdle()
        assertEquals(1, pagerState.currentPage)
        assertHeightNear(160.dp, heightDp("pager"))

        compose.runOnUiThread {
            scope.launch { pagerState.animateScrollToPage(0) }
        }
        compose.waitForIdle()
        assertEquals(0, pagerState.currentPage)
        assertHeightNear(1200.dp, heightDp("pager"))
    }

    @Test
    fun expandingNeighborPageZeroWhileOnPageOneDoesNotAffectPageOneHeight() {
        lateinit var pagerState: PagerState
        lateinit var scope: CoroutineScope
        var page0Height by mutableStateOf(1200.dp)

        launchContent {
            pagerState = rememberPagerState { 2 }
            scope = rememberCoroutineScope()
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                item(key = "pager") {
                    AdaptiveHeightHorizontalPager(
                        state = pagerState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pager"),
                        minHeight = 0.dp,
                        beyondViewportPageCount = 1,
                    ) { page ->
                        val height = if (page == 0) page0Height else 160.dp
                        Box(modifier = Modifier.fillMaxWidth().height(height))
                    }
                }
            }
        }

        compose.runOnUiThread {
            scope.launch { pagerState.scrollToPage(1) }
        }
        compose.waitForIdle()
        assertHeightNear(160.dp, heightDp("pager"))

        // 模拟页 0（不可见邻页）内卡片展开变高，页 1 高度必须不受影响。
        page0Height = 1600.dp
        compose.waitForIdle()
        assertHeightNear(160.dp, heightDp("pager"))

        compose.runOnUiThread {
            scope.launch { pagerState.scrollToPage(0) }
        }
        compose.waitForIdle()
        assertHeightNear(1600.dp, heightDp("pager"))
    }

    @Test
    fun expandingActiveShortPageGrowsContainerEvenWhenNeighborIsTaller() {
        lateinit var pagerState: PagerState
        lateinit var scope: CoroutineScope
        var page1Height by mutableStateOf(160.dp)

        launchContent {
            pagerState = rememberPagerState { 2 }
            scope = rememberCoroutineScope()
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                item(key = "pager") {
                    AdaptiveHeightHorizontalPager(
                        state = pagerState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pager"),
                        minHeight = 0.dp,
                        beyondViewportPageCount = 1,
                    ) { page ->
                        val height = if (page == 0) 1200.dp else page1Height
                        Box(modifier = Modifier.fillMaxWidth().height(height))
                    }
                }
            }
        }

        compose.runOnUiThread {
            scope.launch { pagerState.scrollToPage(1) }
        }
        compose.waitForIdle()
        assertHeightNear(160.dp, heightDp("pager"))

        // 页 0 仍高 1200dp（HorizontalPager 自身高度未变），但当前短页 1 展开时容器仍应随页 1 变高。
        page1Height = 320.dp
        compose.waitForIdle()
        assertHeightNear(320.dp, heightDp("pager"))
    }

    @Test
    fun enforcesMinHeightFloorInterpolatesDuringScrollAndAllowsSwipeInBlankArea() {
        lateinit var pagerState: PagerState
        lateinit var scope: CoroutineScope

        launchContent {
            pagerState = rememberPagerState { 2 }
            scope = rememberCoroutineScope()
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                item(key = "pager") {
                    AdaptiveHeightHorizontalPager(
                        state = pagerState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pager"),
                        minHeight = 400.dp,
                        beyondViewportPageCount = 1,
                    ) { page ->
                        val height = if (page == 0) 1200.dp else 160.dp
                        Box(modifier = Modifier.fillMaxWidth().height(height))
                    }
                }
            }
        }

        assertHeightNear(1200.dp, heightDp("pager"))

        // 半程滑动位置：1200dp 与 160dp 线性插值到 680dp。
        compose.runOnUiThread {
            scope.launch { pagerState.scrollToPage(0, 0.5f) }
        }
        compose.waitForIdle()
        assertHeightNear(680.dp, heightDp("pager"), tolerance = 2.dp)

        // 切到短页后受 minHeight = 400dp 保护，不缩成 160dp 也不维持 1200dp。
        compose.runOnUiThread {
            scope.launch { pagerState.scrollToPage(1) }
        }
        compose.waitForIdle()
        assertEquals(1, pagerState.currentPage)
        assertHeightNear(400.dp, heightDp("pager"))

        // 在短页内容（160dp）下方、minHeight 空白区（y = 300dp）内右滑，仍能切回页 0。
        compose.onNodeWithTag("pager").performTouchInput {
            val blankY = 300.dp.toPx()
            assertTrue("空白区 y=$blankY 应位于分页高度 $height 之内", blankY < height)
            swipe(
                start = Offset(width * 0.15f, blankY),
                end = Offset(width * 0.85f, blankY),
                durationMillis = 150,
            )
        }
        compose.waitForIdle()
        assertEquals(0, pagerState.currentPage)
        assertHeightNear(1200.dp, heightDp("pager"))
    }

    @Test
    fun pinnedHeaderStaysPinnedWhenSwitchingToShortPageWithMinHeight() {
        lateinit var pagerState: PagerState
        lateinit var scope: CoroutineScope
        lateinit var listState: LazyListState
        var resolvedMinHeight = 0.dp

        launchContent {
            pagerState = rememberPagerState { 2 }
            scope = rememberCoroutineScope()
            listState = rememberLazyListState()
            val headerState = rememberPinnedHeaderState("test_tabs")
            val minHeight = rememberPinnedHeaderContentMinHeight(headerState, listState)
            resolvedMinHeight = minHeight

            Scaffold(
                topBar = {
                    PinnedHeaderBarLayout(
                        state = headerState,
                        listState = listState,
                        background = MiuixTheme.colorScheme.surface,
                    ) {
                        Box(modifier = Modifier.fillMaxWidth().height(64.dp)) {
                            Text("TopBar")
                        }
                    }
                },
            ) { innerPadding ->
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        top = innerPadding.calculateTopPadding(),
                        bottom = innerPadding.calculateBottomPadding(),
                    ),
                ) {
                    item(key = "hero") {
                        Box(modifier = Modifier.fillMaxWidth().height(180.dp))
                    }
                    pinnedHeader(headerState, listState) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .testTag("pinned_tabs"),
                        ) {
                            Text("Tabs")
                        }
                    }
                    item(key = "pages") {
                        AdaptiveHeightHorizontalPager(
                            state = pagerState,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("pager"),
                            minHeight = minHeight,
                            beyondViewportPageCount = 1,
                        ) { page ->
                            val height = if (page == 0) 1500.dp else 160.dp
                            Box(modifier = Modifier.fillMaxWidth().height(height))
                        }
                    }
                }
            }
        }

        // 先将列表滚到标签栏恰好置顶（hero 滚出视野）。
        compose.runOnUiThread {
            scope.launch { listState.scrollToItem(1) }
        }
        compose.waitForIdle()

        val headerTopBefore = compose.onNodeWithTag("pinned_tabs").getUnclippedBoundsInRoot().top
        val tallPagerHeight = heightDp("pager")
        assertHeightNear(1500.dp, tallPagerHeight)
        assertTrue("resolvedMinHeight 应大于短页高度 160dp，实际 $resolvedMinHeight", resolvedMinHeight > 160.dp)
        assertTrue("resolvedMinHeight 应远小于长页高度 1500dp，实际 $resolvedMinHeight", resolvedMinHeight < 1000.dp)

        // 切到短页：分页高度缩至 minHeight（填满标签栏以下可视区），置顶标签栏不跳动回弹。
        compose.runOnUiThread {
            scope.launch { pagerState.scrollToPage(1) }
        }
        compose.waitForIdle()

        val shortPagerHeight = heightDp("pager")
        val headerTopAfter = compose.onNodeWithTag("pinned_tabs").getUnclippedBoundsInRoot().top
        assertHeightNear(resolvedMinHeight, shortPagerHeight, tolerance = 2.dp)
        assertEquals(1, listState.firstVisibleItemIndex)
        assertHeightNear(0.dp, abs(headerTopAfter.value - headerTopBefore.value).dp, tolerance = 1.dp)
    }
}
