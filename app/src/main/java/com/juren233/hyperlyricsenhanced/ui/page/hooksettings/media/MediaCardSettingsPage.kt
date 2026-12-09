package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.media

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.ui.component.AdaptiveHeightHorizontalPager
import com.juren233.hyperlyricsenhanced.ui.component.SwipeableSegmentedTabs
import com.juren233.hyperlyricsenhanced.ui.component.pinnedHeader
import com.juren233.hyperlyricsenhanced.ui.component.rememberPinnedHeaderContentMinHeight
import com.juren233.hyperlyricsenhanced.ui.component.rememberPinnedHeaderState
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.common.XposedLyricSettingPage
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.common.rememberHookConfigSaver
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.common.rememberHookPrefs
import com.juren233.hyperlyricsenhanced.ui.search.SettingsTabLocateEffect
import kotlin.math.abs

/**
 * 媒体通知卡片：顶部分段标签在「通知中心」和「超级岛展开」之间切换，两页结构相同。
 * 标签栏和当前标签的卡片预览是同一个吸顶头，滚动时一起停在顶栏下方。
 * [initialTab] 只给预览渲染用。
 */
@Composable
fun MediaCardSettingsPage(initialTab: Int = 0, previewTimeMillis: Long? = null) {
    val prefs = rememberHookPrefs()
    val save = rememberHookConfigSaver(prefs)
    val states = remember(prefs, save) {
        MediaCardSurface.entries.map { MediaCardSurfaceState(it, prefs, save) }
    }
    val listState = rememberLazyListState()
    val pagerState = rememberPagerState(initialPage = initialTab) { states.size }
    SettingsTabLocateEffect(pagerState)
    val tabsHeader = rememberPinnedHeaderState(key = "media_card_tabs")
    // 分页至少填满吸顶头以下的区域：头停住时切到较短的一页，列表不会被拉回。
    val pagesMinHeight = rememberPinnedHeaderContentMinHeight(tabsHeader, listState)
    val needCoverFlow = states.any { state ->
        state.backgroundStyle == MediaCardSurface.BACKGROUND_SYSTEM &&
            state.flowMode == state.surface.flowModeValues.lastOrNull()
    }
    val sharedResources = rememberMediaCardPreviewResources(needCoverFlow = needCoverFlow)

    XposedLyricSettingPage(
        title = stringResource(R.string.title_media_cards),
        listState = listState,
        pinnedHeader = tabsHeader,
    ) {
        pinnedHeader(tabsHeader, listState) {
            Column {
                SwipeableSegmentedTabs(
                    labels = MediaCardSurface.entries.map { stringResource(it.label) },
                    pagerState = pagerState,
                    modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp),
                )
                // 两个标签的预览叠在一起常驻（不用每次切换都重新渲染背景），按左右滑动的位置交叉淡入淡出。
                Box {
                    states.forEachIndexed { page, state ->
                        val previewVisible by remember(pagerState, page) {
                            derivedStateOf { previewAlpha(pagerState, page) > 0f }
                        }
                        MediaCardPreview(
                            state = state,
                            frozenTimeMillis = previewTimeMillis,
                            visible = previewVisible,
                            sharedResources = sharedResources,
                            modifier = Modifier.graphicsLayer { alpha = previewAlpha(pagerState, page) },
                        )
                    }
                }
            }
        }
        item(key = "media_card_pages") {
            AdaptiveHeightHorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxWidth(),
                minHeight = pagesMinHeight,
            ) { page -> MediaCardSurfaceSettings(states[page]) }
        }
    }
}

/** 第 [page] 个标签的预览不透明度：正停在这一页为 1，滑到相邻页为 0，中间线性过渡。 */
internal fun previewAlpha(pagerState: PagerState, page: Int): Float =
    previewAlpha(pagerState.currentPage + pagerState.currentPageOffsetFraction, page)

internal fun previewAlpha(position: Float, page: Int): Float = (1f - abs(position - page)).coerceIn(0f, 1f)
