/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.layout
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateMeasurement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.juren233.hyperlyricsenhanced.ui.search.SettingsTab
import kotlin.math.ceil
import kotlin.math.floor

/**
 * 随当前页自然内容高度自适应的 [HorizontalPager]：
 * 保留 [beyondViewportPageCount] 预热邻页的同时，外层容器只取当前页（滑动中按相邻两页线性插值）
 * 与 [minHeight] 的较大值，避免放在 `LazyColumn` 等纵向无界容器内时短页被迫拉高到长页高度。
 */
@Composable
internal fun AdaptiveHeightHorizontalPager(
    state: PagerState,
    modifier: Modifier = Modifier,
    minHeight: Dp = 0.dp,
    beyondViewportPageCount: Int = 1,
    pageContent: @Composable (page: Int) -> Unit,
) {
    val heightState = remember(state) { AdaptivePagerHeightState() }
    Box(
        modifier = modifier
            .clipToBounds()
            .then(AdaptiveHeightPagerModifierElement(state, heightState, minHeight)),
    ) {
        HorizontalPager(
            state = state,
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            beyondViewportPageCount = beyondViewportPageCount,
        ) { page ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints.copy(minHeight = 0))
                        heightState.recordPageHeight(page, placeable.height)
                        layout(placeable.width, placeable.height) {
                            placeable.place(0, 0)
                        }
                    },
            ) {
                // 分页就是设置页里的标签：标明各页是第几个，设置搜索按它定位。
                SettingsTab(page) { pageContent(page) }
            }
        }
    }
}

private class AdaptivePagerHeightState {
    val pageHeights = HashMap<Int, Int>()
    var outerNode: AdaptivePagerLayoutNode? = null
    var measuringOuter: Boolean = false
    var activeStartPage: Int = 0
    var activeEndPage: Int = 0

    fun recordPageHeight(page: Int, height: Int) {
        val previous = pageHeights.put(page, height)
        if (previous != height && !measuringOuter && page in activeStartPage..activeEndPage) {
            outerNode?.invalidateMeasurement()
        }
    }
}

private data class AdaptiveHeightPagerModifierElement(
    val pagerState: PagerState,
    val heightState: AdaptivePagerHeightState,
    val minHeight: Dp,
) : ModifierNodeElement<AdaptivePagerLayoutNode>() {

    override fun create(): AdaptivePagerLayoutNode =
        AdaptivePagerLayoutNode(pagerState, heightState, minHeight)

    override fun update(node: AdaptivePagerLayoutNode) {
        node.update(pagerState, heightState, minHeight)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "adaptiveHeightPager"
        properties["minHeight"] = minHeight
    }
}

private class AdaptivePagerLayoutNode(
    private var pagerState: PagerState,
    private var heightState: AdaptivePagerHeightState,
    private var minHeight: Dp,
) : Modifier.Node(), LayoutModifierNode {

    override fun onAttach() {
        heightState.outerNode = this
    }

    override fun onDetach() {
        if (heightState.outerNode === this) {
            heightState.outerNode = null
        }
    }

    fun update(
        pagerState: PagerState,
        heightState: AdaptivePagerHeightState,
        minHeight: Dp,
    ) {
        val changed = this.pagerState !== pagerState ||
            this.heightState !== heightState ||
            this.minHeight != minHeight
        if (this.heightState !== heightState) {
            if (this.heightState.outerNode === this) {
                this.heightState.outerNode = null
            }
            this.heightState = heightState
            if (isAttached) {
                heightState.outerNode = this
            }
        }
        this.pagerState = pagerState
        this.minHeight = minHeight
        if (changed) {
            invalidateMeasurement()
        }
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val minHeightPx = minHeight.roundToPx().coerceIn(constraints.minHeight, constraints.maxHeight)
        val pagerConstraints = constraints.copy(minHeight = minHeightPx)
        heightState.measuringOuter = true
        val placeable = try {
            measurable.measure(pagerConstraints)
        } finally {
            heightState.measuringOuter = false
        }
        val pageCount = pagerState.pageCount
        val targetHeight = if (pageCount <= 0) {
            placeable.height
        } else {
            val position = (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                .coerceIn(0f, (pageCount - 1).toFloat())
            val leftIndex = floor(position).toInt()
            val rightIndex = ceil(position).toInt()
            heightState.activeStartPage = leftIndex
            heightState.activeEndPage = rightIndex
            val fraction = position - leftIndex
            val leftHeight = heightState.pageHeights[leftIndex]
            val rightHeight = heightState.pageHeights[rightIndex]
            val interpolatedHeight = when {
                leftHeight != null && rightHeight != null -> lerp(leftHeight, rightHeight, fraction)
                leftHeight != null -> leftHeight
                rightHeight != null -> rightHeight
                else -> placeable.height
            }
            maxOf(minHeightPx, interpolatedHeight)
        }.coerceIn(constraints.minHeight, constraints.maxHeight)
        return layout(placeable.width, targetHeight) {
            placeable.place(0, 0)
        }
    }
}
