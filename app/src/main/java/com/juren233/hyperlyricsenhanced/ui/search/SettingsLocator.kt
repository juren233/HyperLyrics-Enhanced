/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.search

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.juren233.hyperlyricsenhanced.ui.component.stateChangeTween
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first

/** 高亮最深时的不透明度。 */
private const val HIGHLIGHT_ALPHA = 0.2f
/** 高亮闪几次，每次一深一浅各走一遍 [stateChangeTween]。 */
private const val HIGHLIGHT_FLASHES = 2
/** 定位后，设置项停在可视区域里离顶端多远（占剩余高度的比例）。 */
private const val TARGET_POSITION_FRACTION = 0.3f
/** 找不到时每次往下翻的距离（占可视高度的比例），留一点重叠。 */
private const val SCAN_STEP_FRACTION = 0.8f

/** 页面上的一个设置项：标题加上（有重名时）所在分组。 */
data class SettingsAnchorKey(val title: String, val section: Int? = null)

/** 设置项在页面上的实际位置。 */
internal class SettingsAnchor {
    var coordinates: LayoutCoordinates? = null
}

/**
 * 一次定位：到 [page] 的第 [tab] 个标签，找 [keys] 里的第一项；它没显示出来（上级开关关着）时，
 * 依次改找后面的上级项。
 */
@Stable
class SettingsLocateRequest(
    val page: SettingsPage,
    val tab: Int?,
    val keys: List<SettingsAnchorKey>,
) {
    internal val anchors = mutableStateMapOf<SettingsAnchorKey, SettingsAnchor>()
    internal val flash = Animatable(0f)
    internal var readyTab by mutableStateOf<Int?>(null)
        private set

    /** 正在高亮的设置项。 */
    var highlighted by mutableStateOf<SettingsAnchorKey?>(null)
        private set

    internal fun markTabReady(tab: Int) {
        readyTab = tab
    }

    /** 滚到目标；返回 false 表示目标和它的上级都不在页面上。 */
    internal suspend fun scrollToTarget(listState: LazyListState): Boolean {
        if (tab != null) {
            snapshotFlow { readyTab == tab }.first { it }
        }
        // 等第一次布局完成，设置项才登记得上。
        repeat(2) { withFrameNanos { } }
        val key = reveal(listState) ?: return false
        listState.alignAnchor(anchors[key])
        highlighted = key
        return true
    }

    internal suspend fun highlight() {
        repeat(HIGHLIGHT_FLASHES) {
            flash.animateTo(1f, stateChangeTween())
            flash.animateTo(0f, stateChangeTween())
        }
    }

    /** 让目标（或它的上级）进入列表已组合的范围，返回实际找到的那一项。 */
    private suspend fun reveal(listState: LazyListState): SettingsAnchorKey? {
        val target = keys.first()
        val fallbacks = keys.drop(1)
        if (target !in anchors && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)) {
            // 列表可能已停在下方（如保活标签页或双栏右侧），先回到顶部再从上往下找。
            scrollUnlessInterrupted { listState.scrollToItem(0) }
            withFrameNanos { }
        }
        var parentPassed = false
        while (target !in anchors) {
            // 子项紧跟在上级后面：已经看到上级、又往下翻了一屏还没有，就是没显示出来。
            if (parentPassed) break
            parentPassed = fallbacks.any { it in anchors }
            if (!listState.scrollScreen(1)) break
        }
        if (target in anchors) return target
        return fallbacks.firstOrNull { fallback ->
            while (fallback !in anchors) {
                if (!listState.scrollScreen(-1)) break
            }
            fallback in anchors
        }
    }
}

/** 往 [direction] 翻不到一屏；已经到头时返回 false。 */
private suspend fun LazyListState.scrollScreen(direction: Int): Boolean {
    if (if (direction > 0) !canScrollForward else !canScrollBackward) return false
    val index = firstVisibleItemIndex
    val offset = firstVisibleItemScrollOffset
    scrollUnlessInterrupted { animateScrollBy(direction * layoutInfo.viewportSize.height * SCAN_STEP_FRACTION, stateChangeTween()) }
    // 等新露出的列表项组合完。
    withFrameNanos { }
    return firstVisibleItemIndex != index || firstVisibleItemScrollOffset != offset
}

private suspend fun LazyListState.alignAnchor(anchor: SettingsAnchor?) {
    val coordinates = anchor?.coordinates?.takeIf { it.isAttached } ?: return
    val visibleTop = layoutInfo.beforeContentPadding
    val visibleBottom = layoutInfo.viewportSize.height - layoutInfo.afterContentPadding
    val room = (visibleBottom - visibleTop - coordinates.size.height).coerceAtLeast(0)
    val position = visibleTop + room * TARGET_POSITION_FRACTION
    // 各页的列表都从窗口顶端开始（画在顶栏底下），所以项在窗口里的位置就是它在列表里的位置。
    val top = coordinates.positionInRoot().y
    if (top >= position && top + coordinates.size.height <= visibleBottom) return
    scrollUnlessInterrupted { animateScrollBy(top - position, stateChangeTween()) }
}

/** 用户在滚动途中按住列表，或页面自己也在滚动时，这次滚动会被打断；打断了就停在原处，不取消整个定位。 */
private suspend fun scrollUnlessInterrupted(scroll: suspend () -> Unit) {
    try {
        scroll()
    } catch (_: CancellationException) {
        currentCoroutineContext().ensureActive()
    }
}

/** 从设置搜索跳到某个设置项时，记下要定位到哪一项；由目标页面取用。 */
@Stable
class SettingsLocator {
    var request by mutableStateOf<SettingsLocateRequest?>(null)
        private set

    fun locate(request: SettingsLocateRequest) {
        this.request = request
    }

    fun clear(request: SettingsLocateRequest) {
        if (this.request === request) this.request = null
    }
}

val LocalSettingsLocator = staticCompositionLocalOf<SettingsLocator?> { null }

/** 当前位置（页面、标签）要处理的定位请求；没有时为 null。 */
@Composable
private fun currentLocateRequest(tab: Int? = LocalSettingsTab.current): SettingsLocateRequest? {
    val request = LocalSettingsLocator.current?.request ?: return null
    if (request.page != LocalSettingsPage.current) return null
    return request.takeIf { tab == null || it.tab == null || it.tab == tab }
}

/** 页面的列表按定位请求滚动并高亮目标；每个设置页的列表放一个。[tab] 是列表所在的标签，列表管整页时为 null。 */
@Composable
fun SettingsLocateEffect(listState: LazyListState, tab: Int? = LocalSettingsTab.current) {
    val locator = LocalSettingsLocator.current ?: return
    val request = currentLocateRequest(tab) ?: return
    LaunchedEffect(request, listState) {
        if (request.scrollToTarget(listState)) request.highlight()
        locator.clear(request)
    }
    // 没等高亮完就离开页面：请求作废，下次正常进来不再高亮。
    DisposableEffect(request) { onDispose { locator.clear(request) } }
}

/** 带标签的页面按定位请求切到目标所在的标签。 */
@Composable
fun SettingsTabLocateEffect(pagerState: PagerState) {
    val request = currentLocateRequest() ?: return
    val tab = request.tab ?: return
    LaunchedEffect(request, tab, pagerState) {
        if (tab < pagerState.pageCount && pagerState.currentPage != tab) pagerState.scrollToPage(tab)
        request.markTabReady(tab)
    }
}

/** 标明 [content] 属于页面里的第 [index] 个标签。 */
@Composable
fun SettingsTab(index: Int, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSettingsTab provides index, content = content)
}

/** 标明 [content] 属于标题为 [title] 的分组，用来区分同一页里的同名设置项。 */
@Composable
fun SettingsSection(title: Int, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalSettingsSection provides title, content = content)
}

/**
 * 标明这是标题为 [title] 的设置项，从设置搜索跳过来时能滚到这里并高亮。
 * 项目里的设置项组件（`ui.component.preference`、磁贴、可视化选项块）都已挂上，自己画的设置项才需要另外挂。
 */
@Composable
fun Modifier.settingsAnchor(title: String?, cornerRadius: Dp = 0.dp): Modifier {
    val request = currentLocateRequest() ?: return this
    val section = LocalSettingsSection.current
    val key = request.keys.firstOrNull { it.title == title && it.section == section } ?: return this
    val anchor = remember(request, key) { SettingsAnchor() }
    DisposableEffect(request, key) {
        request.anchors[key] = anchor
        onDispose { if (request.anchors[key] === anchor) request.anchors.remove(key) }
    }
    val color = MiuixTheme.colorScheme.primary
    return this
        .onGloballyPositioned { anchor.coordinates = it }
        .drawWithContent {
            drawContent()
            if (request.highlighted == key) {
                drawRoundRect(
                    color = color,
                    cornerRadius = CornerRadius(cornerRadius.toPx()),
                    alpha = request.flash.value * HIGHLIGHT_ALPHA,
                )
            }
        }
}
