/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleBackground
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** TopAppBar 的 bottomContent 里固定内容的左右边距（与页面卡片一致）与底部留白。 */
private val TopBarContentHorizontalPadding = 12.dp
private val TopBarContentBottomPadding = 8.dp

// 底部已有 [TopBarContentBottomPadding]，列表顶部再补 4.dp，与卡片间 12.dp 垂直节奏统一。
val TopBarTabsContentSpacing = 4.dp

internal const val TOP_BAR_BOTTOM_CONTENT_TEST_TAG = "top_bar_bottom_content"

/** 固定在顶栏里的内容（分段标签、预览卡）的外边距，用在 TopAppBar 的 bottomContent。 */
fun Modifier.topBarBottomContent(): Modifier =
    testTag(TOP_BAR_BOTTOM_CONTENT_TEST_TAG)
        .fillMaxWidth()
        .padding(horizontal = TopBarContentHorizontalPadding)
        .padding(bottom = TopBarContentBottomPadding)

/** 固定在顶栏下方的 [SwipeableSegmentedTabs]，用作 TopAppBar 的 bottomContent。 */
@Composable
fun TopBarSegmentedTabs(labels: List<String>, pagerState: PagerState) {
    SwipeableSegmentedTabs(
        labels = labels,
        pagerState = pagerState,
        modifier = Modifier.topBarBottomContent(),
    )
}

/**
 * Segmented switcher whose thumb tracks [pagerState] live. Dragging the thumb scrolls the pager
 * with it and settles on the nearest page; tapping a segment animates to that page. Looks and
 * gestures come from [SegmentedTrack], shared with [SegmentedTabs].
 */
@Composable
fun SwipeableSegmentedTabs(
    labels: List<String>,
    pagerState: PagerState,
    modifier: Modifier = Modifier,
    trackColor: Color = MiuixTheme.colorScheme.surfaceContainer,
    thumbColor: Color = MiuixTheme.colorScheme.primary,
    selectedContentColor: Color = MiuixTheme.colorScheme.onPrimary,
    contentColor: Color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
) {
    val count = labels.size
    val scope = rememberCoroutineScope()
    fun goTo(index: Int) {
        scope.launch { pagerState.animateScrollToPage(index.coerceIn(0, count - 1)) }
    }
    SegmentedTrack(
        labels = labels,
        position = pagerState.currentPage + pagerState.currentPageOffsetFraction,
        selectedIndex = pagerState.currentPage,
        onSelect = ::goTo,
        onDrag = { segments ->
            val pageSize = pagerState.layoutInfo.pageSize + pagerState.layoutInfo.pageSpacing
            // One segment of thumb travel equals one pager page.
            if (pageSize > 0) pagerState.dispatchRawDelta(segments * pageSize)
        },
        onDragEnd = { goTo((pagerState.currentPage + pagerState.currentPageOffsetFraction).roundToInt()) },
        modifier = modifier,
        trackColor = trackColor,
        thumbColor = thumbColor,
        selectedContentColor = selectedContentColor,
        contentColor = contentColor,
    )
}

/**
 * [SwipeableSegmentedTabs] without a pager: a choice held by [selectedIndex]. Tapping a segment, or
 * dragging the thumb onto it, reports it through [onSelect]; the thumb then slides to the selection.
 */
@Composable
fun SegmentedTabs(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    trackColor: Color = MiuixTheme.colorScheme.surfaceContainer,
    thumbColor: Color = MiuixTheme.colorScheme.primary,
    selectedContentColor: Color = MiuixTheme.colorScheme.onPrimary,
    contentColor: Color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
) {
    val last = (labels.size - 1).coerceAtLeast(0).toFloat()
    val scope = rememberCoroutineScope()
    val settled = remember { Animatable(selectedIndex.toFloat()) }
    var dragged by remember { mutableStateOf<Float?>(null) }
    // 与 pager 版点按后的 animateScrollToPage 一样用默认弹簧。
    LaunchedEffect(selectedIndex) { settled.animateTo(selectedIndex.toFloat()) }
    SegmentedTrack(
        labels = labels,
        position = dragged ?: settled.value,
        selectedIndex = selectedIndex,
        onSelect = { onSelect(it.coerceIn(0, labels.lastIndex)) },
        onDrag = { segments -> dragged = ((dragged ?: settled.value) + segments).coerceIn(0f, last) },
        onDragEnd = {
            dragged?.let { end ->
                val target = end.roundToInt()
                scope.launch {
                    settled.snapTo(end)
                    dragged = null
                    settled.animateTo(target.toFloat())
                }
                if (target != selectedIndex) onSelect(target)
            }
        },
        modifier = modifier,
        trackColor = trackColor,
        thumbColor = thumbColor,
        selectedContentColor = selectedContentColor,
        contentColor = contentColor,
    )
}

private val SegmentLabelPadding = 4.dp

/**
 * The look and gestures shared by both segmented switchers. [position] is the thumb position in
 * segments, [onDrag] reports thumb travel in segments. Sizes and colors follow miuix's
 * TabRowWithContour so it sits beside the other tab rows unchanged.
 */
@Composable
private fun SegmentedTrack(
    labels: List<String>,
    position: Float,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onDrag: (segments: Float) -> Unit,
    onDragEnd: () -> Unit,
    modifier: Modifier,
    trackColor: Color,
    thumbColor: Color,
    selectedContentColor: Color,
    contentColor: Color,
) {
    val count = labels.size
    val thumb = position.coerceIn(0f, (count - 1).coerceAtLeast(0).toFloat())
    val select by rememberUpdatedState(onSelect)
    val drag by rememberUpdatedState(onDrag)
    val dragEnd by rememberUpdatedState(onDragEnd)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(45.dp)
            .squircleBackground(color = trackColor, cornerRadius = 13.dp)
            .padding(5.dp)
            .pointerInput(count) {
                detectTapGestures { offset -> select((offset.x / (size.width / count)).toInt()) }
            }
            .pointerInput(count) {
                detectHorizontalDragGestures(
                    onDragEnd = { dragEnd() },
                    onDragCancel = { dragEnd() },
                ) { change, deltaX ->
                    change.consume()
                    drag(deltaX / (size.width / count))
                }
            },
    ) {
        val segmentWidth = maxWidth / count
        val segmentPx = with(LocalDensity.current) { segmentWidth.toPx() }
        Box(
            modifier = Modifier
                .width(segmentWidth)
                .fillMaxHeight()
                .offset { IntOffset((thumb * segmentPx).roundToInt(), 0) }
                .squircleBackground(color = thumbColor, cornerRadius = 8.dp),
        )
        Row(modifier = Modifier.fillMaxSize()) {
            labels.forEachIndexed { index, label ->
                val nearness = (1f - abs(thumb - index)).coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .semantics {
                            role = Role.Tab
                            selected = selectedIndex == index
                            onClick { select(index); true }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        fontSize = MiuixTheme.textStyles.body2.fontSize,
                        fontWeight = if (nearness >= 0.5f) FontWeight.Bold else FontWeight.Normal,
                        color = lerp(contentColor, selectedContentColor, nearness),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        // 四等分时每段很窄，英文标签（如 Components）需要尽量多的宽度。
                        modifier = Modifier.padding(horizontal = SegmentLabelPadding),
                    )
                }
            }
        }
    }
}
