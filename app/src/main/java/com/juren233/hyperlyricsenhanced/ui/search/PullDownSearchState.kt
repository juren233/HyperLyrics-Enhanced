/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.search

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.ui.component.SearchBarFake
import com.juren233.hyperlyricsenhanced.ui.component.SearchStatus
import com.juren233.hyperlyricsenhanced.ui.component.stateChangeTween
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SearchBarDefaults
import top.yukonga.miuix.kmp.utils.LocalOverScrollState

/** 设置搜索下拉条与浮层共用的视觉及手势参数（单一来源）。 */
internal object SettingsSearchDefaults {
    val HorizontalPadding = 12.dp
    val SearchBarTopMargin = 8.dp
    val SearchBarSubtitleTopMargin = 2.dp
    val SearchBarBottomMargin = 8.dp
    val PullDownSearchBarBottomMargin = 0.dp
    val DefaultRevealSlotHeight = 53.dp
    const val REVEAL_TRIGGER_FRACTION = 0.45f
    val FlingVelocityThreshold = 300.dp
    val ResultCardBottomMargin = 8.dp
    val ResultPathTopMargin = 4.dp
    val EmptyStateVerticalPadding = 48.dp
    val EmptyStateHorizontalPadding = 24.dp
    val EmptyIconSize = 40.dp
    val EmptyContentSpacing = 12.dp
}

/**
 * 下拉露出搜索框的状态：在列表滑到最顶端且顶栏完全展开时，接住多出来的下滑距离展开搜索框；
 * 达到阈值松手后停留在标题与大磁铁之间，上滑滚动列表时优先收起。
 */
@Stable
class PullDownSearchState internal constructor(
    private val scope: CoroutineScope,
    defaultSlotHeightPx: Int,
    private val flingThresholdPx: Float,
) {
    internal var slotHeightPx by mutableIntStateOf(defaultSlotHeightPx.coerceAtLeast(1))
        private set

    var dragOffsetPx by mutableFloatStateOf(0f)
        private set

    internal var canStartPull: () -> Boolean = { true }
    internal var isOverScrollActive: () -> Boolean = { false }
    internal var topBarScrollBehavior: ScrollBehavior? = null

    private var animationJob: Job? = null

    val revealFraction: Float
        get() = (dragOffsetPx / slotHeightPx.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)

    val isRevealed: Boolean
        get() = revealFraction >= SettingsSearchDefaults.REVEAL_TRIGGER_FRACTION

    internal fun updateSlotHeight(heightPx: Int) {
        if (heightPx <= 0 || heightPx == slotHeightPx) return
        val wasFullyExpanded = dragOffsetPx >= slotHeightPx - 1f
        slotHeightPx = heightPx
        if (wasFullyExpanded && animationJob == null) {
            dragOffsetPx = heightPx.toFloat()
        }
    }

    internal fun onPress() {
        animationJob?.cancel()
        animationJob = null
    }

    internal fun onRelease(velocityY: Float = 0f) {
        if (dragOffsetPx <= 0f) return
        val targetPx = slotHeightPx.toFloat()
        val shouldReveal = when {
            velocityY >= flingThresholdPx -> true
            velocityY <= -flingThresholdPx -> false
            else -> dragOffsetPx >= targetPx * SettingsSearchDefaults.REVEAL_TRIGGER_FRACTION
        }
        animateTo(if (shouldReveal) targetPx else 0f)
    }

    fun reveal() {
        animateTo(slotHeightPx.toFloat())
    }

    fun collapse() {
        animateTo(0f)
    }

    fun snapClosed() {
        animationJob?.cancel()
        animationJob = null
        dragOffsetPx = 0f
    }

    private fun animateTo(targetPx: Float) {
        animationJob?.cancel()
        val start = dragOffsetPx
        if (start == targetPx) {
            animationJob = null
            return
        }
        animationJob = scope.launch {
            try {
                animate(
                    initialValue = start,
                    targetValue = targetPx,
                    animationSpec = stateChangeTween(),
                ) { value, _ ->
                    dragOffsetPx = value
                }
            } finally {
                animationJob = null
            }
        }
    }

    private fun isTopBarExpanded(): Boolean {
        val behavior = topBarScrollBehavior ?: return true
        return behavior.state.heightOffset >= -0.5f
    }

    /** 挂在 Miuix overScrollVertical 之后、topAppBarScrollBehavior 之前：接住多余下拉并按需收起搜索框。 */
    internal val nestedScrollConnection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (source != NestedScrollSource.UserInput) return Offset.Zero
            if (available.y < 0f && dragOffsetPx > 0f && !isOverScrollActive()) {
                animationJob?.cancel()
                animationJob = null
                val previous = dragOffsetPx
                val next = (previous + available.y).coerceAtLeast(0f)
                dragOffsetPx = next
                return Offset(0f, next - previous)
            }
            return Offset.Zero
        }

        override fun onPostScroll(
            consumed: Offset,
            available: Offset,
            source: NestedScrollSource,
        ): Offset {
            if (source != NestedScrollSource.UserInput) return Offset.Zero
            if (available.y > 0f && canStartPull() && isTopBarExpanded()) {
                val targetPx = slotHeightPx.toFloat()
                if (dragOffsetPx < targetPx) {
                    animationJob?.cancel()
                    animationJob = null
                    val previous = dragOffsetPx
                    val next = (previous + available.y).coerceAtMost(targetPx)
                    dragOffsetPx = next
                    return Offset(0f, next - previous)
                }
            }
            return Offset.Zero
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (dragOffsetPx <= 0f || isOverScrollActive()) return Velocity.Zero
            val targetPx = slotHeightPx.toFloat()
            val midTransition = dragOffsetPx in 1f..(targetPx - 1f)
            val collapsingFling = available.y < -flingThresholdPx
            val revealingFling = available.y > flingThresholdPx && dragOffsetPx < targetPx - 1f
            if (collapsingFling || revealingFling || midTransition) {
                onRelease(available.y)
                return Velocity(0f, available.y)
            }
            return Velocity.Zero
        }

        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
            if (dragOffsetPx > 0f && animationJob == null && !isOverScrollActive()) {
                onRelease(available.y)
            }
            return Velocity.Zero
        }
    }
}

/** 将页面里的下拉状态、搜索浮层开关状态与点击打开回调打包，主页与 Apple Music 页共用同一接口。 */
@Stable
data class PullDownSearchHost(
    val state: PullDownSearchState,
    val searchStatus: SearchStatus,
    val onOpenSearch: (offsetY: Dp) -> Unit,
    val onSearchBarOffsetChanged: (Dp) -> Unit,
)

@Composable
fun rememberPullDownSearchState(key: Any = Unit): PullDownSearchState {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val defaultSlotHeightPx = with(density) { SettingsSearchDefaults.DefaultRevealSlotHeight.roundToPx() }
    val flingThresholdPx = with(density) { SettingsSearchDefaults.FlingVelocityThreshold.toPx() }
    return remember(key, scope, defaultSlotHeightPx, flingThresholdPx) {
        PullDownSearchState(
            scope = scope,
            defaultSlotHeightPx = defaultSlotHeightPx,
            flingThresholdPx = flingThresholdPx,
        )
    }
}

/** 让 [PullDownSearchState] 感知目标列表是否滑到最顶端、是否处于回弹过冲中，以及顶栏大标题是否已完全展开。 */
@Composable
fun BindPullDownSearch(
    state: PullDownSearchState,
    listState: LazyListState,
    topBarScrollBehavior: ScrollBehavior,
) {
    val overScrollState = LocalOverScrollState.current
    SideEffect {
        state.canStartPull = {
            listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
        }
        state.isOverScrollActive = { overScrollState.isOverScrollActive }
        state.topBarScrollBehavior = topBarScrollBehavior
    }
}

/** 挂在 Miuix `overScrollVertical()` 之后、`topAppBarScrollBehavior` 之前（由 [com.juren233.hyperlyricsenhanced.ui.utils.pageScrollModifiers] 统一装配）。 */
fun Modifier.pullDownSearch(state: PullDownSearchState): Modifier = this
    .nestedScroll(state.nestedScrollConnection)
    .pointerInput(state) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            state.onPress()
            do {
                val event = awaitPointerEvent(PointerEventPass.Final)
            } while (event.changes.any { it.pressed })
            state.onRelease()
        }
    }

/**
 * 下拉搜索浮层展开/收起时平滑隐现顶栏内容（不加不透明底色，保留顶栏渐进模糊）：
 * 展开时快速淡出，避免真实搜索框上滑时穿过标题；收起时等搜索框回落到标题下方后再平滑淡入。
 */
@Composable
internal fun PullDownSearchTopBarContent(
    pullDownSearch: PullDownSearchHost?,
    content: @Composable () -> Unit,
) {
    if (pullDownSearch == null) {
        content()
        return
    }
    val expanding = pullDownSearch.searchStatus.shouldExpand()
    val alpha by animateFloatAsState(
        targetValue = if (expanding) 0f else 1f,
        animationSpec = if (expanding) {
            tween(durationMillis = 120, easing = FastOutSlowInEasing)
        } else {
            tween(durationMillis = 160, delayMillis = 140, easing = FastOutSlowInEasing)
        },
        label = "PullDownSearchTopBarAlpha",
    )
    Box(modifier = Modifier.graphicsLayer { this.alpha = alpha }) {
        content()
    }
}

/**
 * 放在顶栏 `bottomContent` 里的下拉露出搜索框：
 * 未拉出时高度为 0（不占页面任何空间），拉出时通过真实高度缩放与渐隐渐显在标题与大磁铁之间展开；
 * 复用项目已有的 [SearchBarFake]。
 */
@Composable
fun PullDownSearchBarSlot(
    host: PullDownSearchHost,
    modifier: Modifier = Modifier,
    hasSubtitle: Boolean = false,
) {
    val state = host.state
    val fraction = state.revealFraction
    val density = LocalDensity.current
    val topPadding = if (hasSubtitle) {
        SettingsSearchDefaults.SearchBarSubtitleTopMargin
    } else {
        SettingsSearchDefaults.SearchBarTopMargin
    }
    val fullSlotHeightPx = with(density) {
        (SearchBarDefaults.InputFieldMinHeight + topPadding + SettingsSearchDefaults.PullDownSearchBarBottomMargin)
            .roundToPx()
    }
    SideEffect {
        state.updateSlotHeight(fullSlotHeightPx)
    }

    val visible = fraction > 0f || !host.searchStatus.isCollapsed()
    if (!visible) return

    var latestOffsetY by remember { mutableIntStateOf(0) }
    val interactionSource = remember { MutableInteractionSource() }
    val label = stringResource(R.string.search_settings_placeholder)
    val currentTopPadding = topPadding * fraction
    val currentBottomPadding = SettingsSearchDefaults.PullDownSearchBarBottomMargin * fraction
    val currentPillHeight = SearchBarDefaults.InputFieldMinHeight * fraction
    val pillAlpha = if (host.searchStatus.isCollapsed()) {
        (fraction / 0.75f).coerceIn(0f, 1f)
    } else {
        0f
    }
    val contentAlpha = ((fraction - 0.35f) / 0.65f).coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .clipToBounds()
            .graphicsLayer { alpha = pillAlpha }
            .semantics {
                stateDescription = label
            }
            .clickable(
                enabled = host.searchStatus.isCollapsed() && fraction > 0.1f,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClickLabel = label,
            ) {
                val offsetDp = with(density) { latestOffsetY.toDp() }
                host.onOpenSearch(offsetDp)
            },
    ) {
        SearchBarFake(
            label = label,
            topPadding = currentTopPadding,
            bottomPadding = currentBottomPadding,
            contentAlpha = contentAlpha,
            pillModifier = Modifier
                .height(currentPillHeight)
                .clip(CircleShape)
                .onGloballyPositioned { coordinates ->
                    val yPx = coordinates.positionInWindow().y.roundToInt()
                    if (yPx != latestOffsetY) {
                        latestOffsetY = yPx
                        with(density) { host.onSearchBarOffsetChanged(yPx.toDp()) }
                    }
                },
        )
    }
}
