/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.search

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.time.Duration

/**
 * [SettingsLocator] 滚动定位与 [SettingsTab] 标签隔离行为测试。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
class SettingsLocatorTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private var controller: ActivityController<ComponentActivity>? = null

    @After
    fun tearDown() {
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
    }

    private fun settleUi(millis: Long = 1000L) {
        compose.waitForIdle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis))
        compose.waitForIdle()
    }

    @Test
    fun `locating top item from scrolled bottom returns to top and highlights target`() {
        val locator = SettingsLocator()
        var listStateRef: LazyListState? = null
        val observedHighlights = mutableListOf<SettingsAnchorKey?>()
        val request = SettingsLocateRequest(
            page = SettingsPage.AppSettings,
            tab = null,
            keys = listOf(SettingsAnchorKey("item_0")),
        )

        val actController = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller = actController
        actController.get().setContent {
            MiuixTheme {
                CompositionLocalProvider(
                    LocalSettingsLocator provides locator,
                    LocalSettingsPage provides SettingsPage.AppSettings,
                ) {
                    val listState = rememberLazyListState(initialFirstVisibleItemIndex = 39)
                    listStateRef = listState
                    LaunchedEffect(request) {
                        snapshotFlow { request.highlighted }.collect { observedHighlights += it }
                    }
                    SettingsLocateEffect(listState)
                    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                        items(40) { index ->
                            val title = "item_$index"
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(80.dp)
                                    .settingsAnchor(title),
                            ) {
                                Text(title)
                            }
                        }
                    }
                }
            }
        }

        settleUi(300L)
        val listState = listStateRef!!
        assertTrue("初始应已滑到底部且无法继续下滑", !listState.canScrollForward)
        assertTrue(listState.firstVisibleItemIndex > 0)
        assertTrue(compose.onAllNodesWithText("item_0").fetchSemanticsNodes().isEmpty())

        locator.locate(request)
        settleUi(1500L)

        assertEquals(0, listState.firstVisibleItemIndex)
        assertTrue(
            "应先高亮目标项 item_0，实际记录: $observedHighlights",
            SettingsAnchorKey("item_0") in observedHighlights,
        )
        compose.onNodeWithText("item_0").assertIsDisplayed()
        assertNull("高亮动画结束后应清除定位请求", locator.request)
    }

    @Test
    fun `locating item already in viewport does not jump back to top`() {
        val locator = SettingsLocator()
        var listStateRef: LazyListState? = null
        val observedFirstVisibleIndices = mutableListOf<Int>()
        val observedHighlights = mutableListOf<SettingsAnchorKey?>()
        val request = SettingsLocateRequest(
            page = SettingsPage.AppSettings,
            tab = null,
            keys = listOf(SettingsAnchorKey("item_24")),
        )

        val actController = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller = actController
        actController.get().setContent {
            MiuixTheme {
                CompositionLocalProvider(
                    LocalSettingsLocator provides locator,
                    LocalSettingsPage provides SettingsPage.AppSettings,
                ) {
                    val listState = rememberLazyListState(initialFirstVisibleItemIndex = 20)
                    listStateRef = listState
                    LaunchedEffect(listState) {
                        snapshotFlow { listState.firstVisibleItemIndex }.collect {
                            observedFirstVisibleIndices += it
                        }
                    }
                    LaunchedEffect(request) {
                        snapshotFlow { request.highlighted }.collect { observedHighlights += it }
                    }
                    SettingsLocateEffect(listState)
                    LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                        items(40) { index ->
                            val title = "item_$index"
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(80.dp)
                                    .settingsAnchor(title),
                            ) {
                                Text(title)
                            }
                        }
                    }
                }
            }
        }

        settleUi(300L)
        compose.onNodeWithText("item_24").assertIsDisplayed()
        observedFirstVisibleIndices.clear()

        locator.locate(request)
        settleUi(1500L)

        val listState = listStateRef!!
        assertTrue(
            "目标项已在视口内时不应跳回顶部，观察到的首项索引: $observedFirstVisibleIndices",
            observedFirstVisibleIndices.all { it >= 20 },
        )
        assertTrue(listState.firstVisibleItemIndex >= 20)
        assertTrue(SettingsAnchorKey("item_24") in observedHighlights)
        compose.onNodeWithText("item_24").assertIsDisplayed()
        assertNull(locator.request)
    }

    @Test
    fun `SettingsTab isolates anchors across offscreen composed pager tabs`() {
        val locator = SettingsLocator()
        val request = SettingsLocateRequest(
            page = SettingsPage.NotificationIsland,
            tab = 1,
            keys = listOf(SettingsAnchorKey("shared_title")),
        )

        val actController = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller = actController
        actController.get().setContent {
            MiuixTheme {
                CompositionLocalProvider(
                    LocalSettingsLocator provides locator,
                    LocalSettingsPage provides SettingsPage.NotificationIsland,
                ) {
                    val pagerState = rememberPagerState { 2 }
                    val tab0ListState = rememberLazyListState()
                    val tab1ListState = rememberLazyListState()
                    SettingsTabLocateEffect(pagerState)
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxSize(),
                        beyondViewportPageCount = 1,
                    ) { page ->
                        SettingsTab(page) {
                            val state = if (page == 0) tab0ListState else tab1ListState
                            SettingsLocateEffect(state, tab = page)
                            LazyColumn(state = state, modifier = Modifier.fillMaxSize()) {
                                item {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(80.dp)
                                            .settingsAnchor("shared_title"),
                                    ) {
                                        Text("tab_${page}_shared_title")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        settleUi(300L)
        locator.locate(request)
        settleUi(1500L)

        compose.onNodeWithText("tab_1_shared_title").assertIsDisplayed()
        assertNull(locator.request)
    }
}
