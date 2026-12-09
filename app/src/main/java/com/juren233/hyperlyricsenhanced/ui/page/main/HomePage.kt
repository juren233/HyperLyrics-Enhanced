package com.juren233.hyperlyricsenhanced.ui.page.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import android.content.SharedPreferences
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.ui.component.LyricSourceOptions
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.common.rememberHookPrefs
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.ui.component.AppSettingsIconButton
import com.juren233.hyperlyricsenhanced.ui.component.CompactBarTitle
import com.juren233.hyperlyricsenhanced.ui.component.LyricHookSwitchController
import com.juren233.hyperlyricsenhanced.ui.search.BindPullDownSearch
import com.juren233.hyperlyricsenhanced.ui.search.PullDownSearchBarSlot
import com.juren233.hyperlyricsenhanced.ui.search.PullDownSearchHost
import com.juren233.hyperlyricsenhanced.ui.search.PullDownSearchTopBarContent
import com.juren233.hyperlyricsenhanced.ui.search.SettingsLocateEffect
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Refresh
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.juren233.hyperlyricsenhanced.ui.utils.BlurredBar
import com.juren233.hyperlyricsenhanced.ui.utils.pageContentPadding
import com.juren233.hyperlyricsenhanced.ui.utils.pageScrollModifiers
import com.juren233.hyperlyricsenhanced.ui.utils.rememberBlurBackdrop

@Composable
fun HomePage(
    outerPadding: PaddingValues,
    availableUpdateVersion: String?,
    updatingVersion: String?,
    showHyperIslandEntry: Boolean,
    showAodLyricsEntry: Boolean,
    showDynamicIslandEntry: Boolean,
    lyricHookSwitches: LyricHookSwitchController,
    enableHyperIsland: Boolean,
    onHyperIslandToggle: (Boolean) -> Unit,
    enableAodLyrics: Boolean,
    onAodLyricsToggle: (Boolean) -> Unit,
    onHyperIslandConfigClick: () -> Unit,
    onHyperIslandTouchConfigClick: () -> Unit,
    onMediaCardConfigClick: () -> Unit,
    onLyricSettingsClick: () -> Unit,
    onDynamicIslandConfigClick: () -> Unit,
    onLockScreenAodConfigClick: () -> Unit,
    onClassicAodConfigClick: () -> Unit,
    onRefreshClick: () -> Unit,
    onAppSettingsClick: () -> Unit,
    pullDownSearch: PullDownSearchHost? = null,
    sectionLimit: Int = Int.MAX_VALUE,
) {
    val backdrop = rememberBlurBackdrop()
    val blurActive = backdrop != null
    val barColor = if (blurActive) Color.Transparent else MiuixTheme.colorScheme.surface
    val topAppBarScrollBehavior = MiuixScrollBehavior()
    val lazyListState = rememberLazyListState()
    SettingsLocateEffect(lazyListState)
    if (pullDownSearch != null) {
        BindPullDownSearch(
            state = pullDownSearch.state,
            listState = lazyListState,
            topBarScrollBehavior = topAppBarScrollBehavior,
        )
    }
    val prefs = rememberHookPrefs()
    var lyricSource by remember {
        mutableStateOf(prefs.getString(RootConstants.KEY_HOOK_LYRIC_SOURCE, RootConstants.DEFAULT_HOOK_LYRIC_SOURCE))
    }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == RootConstants.KEY_HOOK_LYRIC_SOURCE) {
                lyricSource = prefs.getString(RootConstants.KEY_HOOK_LYRIC_SOURCE, RootConstants.DEFAULT_HOOK_LYRIC_SOURCE)
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val lyricSourceLabel = stringResource(LyricSourceOptions.labelOf(lyricSource))

    Scaffold(
        topBar = {
            BlurredBar(backdrop, blurActive) {
                // 顶栏左右都有按钮时，收起标题用略小字号。
                PullDownSearchTopBarContent(pullDownSearch = pullDownSearch) {
                    CompactBarTitle {
                        TopAppBar(
                            color = barColor,
                            title = "HyperLyrics Enhanced",
                            scrollBehavior = topAppBarScrollBehavior,
                            navigationIcon = {
                                AppSettingsIconButton(onClick = onAppSettingsClick)
                            },
                            actions = {
                                IconButton(onClick = onRefreshClick) {
                                    Icon(
                                        imageVector = MiuixIcons.Refresh,
                                        contentDescription = stringResource(R.string.title_one_tap_refresh),
                                        modifier = Modifier.size(26.dp),
                                    )
                                }
                            },
                            bottomContent = {
                                pullDownSearch?.let { PullDownSearchBarSlot(it) }
                            },
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        val contentPadding = pageContentPadding(
            innerPadding = innerPadding,
            outerPadding = outerPadding,
            isWideScreen = false,
            extraStart = 0.dp,
            extraEnd = 0.dp,
        )

        Box(modifier = if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier) {
            LazyColumn(
                state = lazyListState,
                modifier = Modifier.pageScrollModifiers(
                    enableScrollEndHaptic = true,
                    showTopAppBar = true,
                    topAppBarScrollBehavior = topAppBarScrollBehavior,
                    pullDownSearch = pullDownSearch?.state,
                ),
                contentPadding = contentPadding,
            ) {
                homePageSections(
                    availableUpdateVersion = availableUpdateVersion,
                    updatingVersion = updatingVersion,
                    lyricSourceLabel = lyricSourceLabel,
                    showHyperIslandEntry = showHyperIslandEntry,
                    showAodLyricsEntry = showAodLyricsEntry,
                    showDynamicIslandEntry = showDynamicIslandEntry,
                    lyricHookSwitches = lyricHookSwitches,
                    enableHyperIsland = enableHyperIsland,
                    onHyperIslandToggle = onHyperIslandToggle,
                    enableAodLyrics = enableAodLyrics,
                    onAodLyricsToggle = onAodLyricsToggle,
                    onHyperIslandConfigClick = onHyperIslandConfigClick,
                    onHyperIslandTouchConfigClick = onHyperIslandTouchConfigClick,
                    onMediaCardConfigClick = onMediaCardConfigClick,
                    onLyricSettingsClick = onLyricSettingsClick,
                    onDynamicIslandConfigClick = onDynamicIslandConfigClick,
                    onLockScreenAodConfigClick = onLockScreenAodConfigClick,
                    onClassicAodConfigClick = onClassicAodConfigClick,
                    sectionLimit = sectionLimit,
                )
            }
        }
    }
}
