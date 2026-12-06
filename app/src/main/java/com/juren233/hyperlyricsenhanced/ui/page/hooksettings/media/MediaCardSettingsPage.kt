package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.media

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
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

/**
 * 媒体通知卡片：顶部分段标签在「通知中心」和「超级岛展开」之间切换，两页结构相同。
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
    val tabsHeader = rememberPinnedHeaderState(key = "media_card_tabs")
    // 分页至少填满标签栏以下的区域：标签栏停住时切到较短的一页，列表不会被拉回。
    val pagesMinHeight = rememberPinnedHeaderContentMinHeight(tabsHeader, listState)

    XposedLyricSettingPage(
        title = stringResource(R.string.title_media_cards),
        subtitle = stringResource(R.string.summary_media_cards),
        listState = listState,
        pinnedHeader = tabsHeader,
    ) {
        pinnedHeader(tabsHeader, listState) {
            SwipeableSegmentedTabs(
                labels = MediaCardSurface.entries.map { stringResource(it.label) },
                pagerState = pagerState,
                modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp),
            )
        }
        item(key = "media_card_pages") {
            AdaptiveHeightHorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxWidth(),
                minHeight = pagesMinHeight,
            ) { page -> MediaCardSurfaceSettings(states[page], previewTimeMillis) }
        }
    }
}
