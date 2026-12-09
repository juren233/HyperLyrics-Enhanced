package com.juren233.hyperlyricsenhanced.ui.page

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.IslandSideLength
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.ui.component.CustomFontColorPickerDialog
import com.juren233.hyperlyricsenhanced.ui.component.NumberInputDialog
import com.juren233.hyperlyricsenhanced.ui.component.PaddingInputDialog
import com.juren233.hyperlyricsenhanced.ui.component.TopBarSegmentedTabs
import com.juren233.hyperlyricsenhanced.ui.component.TopBarTabsContentSpacing
import com.juren233.hyperlyricsenhanced.ui.navigation.LocalNavigator
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.HyperIslandWorkspaceState
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.HyperIslandWorkspaceTab
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.LocalIslandSecondLineRatio
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.ProvideIslandLivePreview
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.readIslandSecondLineRatio
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.hyperIslandComponentsTab
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.hyperIslandLayoutTab
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.hyperIslandLyricsTab
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.hyperIslandScenesTab
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.rememberHyperIslandWorkspaceState
import com.juren233.hyperlyricsenhanced.ui.search.SettingsLocateEffect
import com.juren233.hyperlyricsenhanced.ui.search.SettingsTab
import com.juren233.hyperlyricsenhanced.ui.search.SettingsTabLocateEffect
import com.juren233.hyperlyricsenhanced.ui.utils.BlurredBar
import com.juren233.hyperlyricsenhanced.ui.utils.LocalPageBlurBackdrop
import com.juren233.hyperlyricsenhanced.ui.utils.pageScrollModifiers
import com.juren233.hyperlyricsenhanced.ui.utils.rememberBlurBackdrop
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 各标签页列表的测试标签。 */
internal fun hyperIslandTabListTestTag(tab: HyperIslandWorkspaceTab): String = "hyper_island_tab_${tab.name}"

/** 「超级岛歌词」：布局 / 组件 / 场景 / 歌词 4 标签工作台。 */
@Composable
fun HookSettingsPage() {
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    val backdrop = rememberBlurBackdrop()
    val blurActive = backdrop != null
    val barColor = if (blurActive) Color.Transparent else MiuixTheme.colorScheme.surface
    val topAppBarScrollBehavior = MiuixScrollBehavior()
    val prefs = remember { context.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE) }
    val state = rememberHyperIslandWorkspaceState(prefs)
    val pagerState = rememberPagerState { HyperIslandWorkspaceTab.entries.size }
    SettingsTabLocateEffect(pagerState)
    // 每个标签各自记住滚动位置。
    val listStates = HyperIslandWorkspaceTab.entries.map { rememberLazyListState() }

    Scaffold(
        topBar = {
            BlurredBar(backdrop, blurActive) {
                TopAppBar(
                    color = barColor,
                    title = stringResource(R.string.title_hyper_island_lyrics),
                    scrollBehavior = topAppBarScrollBehavior,
                    navigationIcon = {
                        IconButton(onClick = { navigator.pop() }) {
                            Icon(imageVector = MiuixIcons.Back, contentDescription = stringResource(R.string.back))
                        }
                    },
                    bottomContent = {
                        TopBarSegmentedTabs(
                            labels = HyperIslandWorkspaceTab.entries.map { stringResource(it.labelRes) },
                            pagerState = pagerState,
                        )
                    },
                )
            }
        },
    ) { innerPadding ->
        HyperIslandWorkspaceDialogs(state)
        val top = innerPadding.calculateTopPadding()
        val bottom = innerPadding.calculateBottomPadding()
        val contentPadding = remember(top, bottom) {
            PaddingValues(top = top + TopBarTabsContentSpacing, bottom = bottom + 16.dp)
        }
        // 第二行字号比例在「文字样式」子页里改，回到这里时随偏好变化刷新；
        // 各标签的小岛示意图按不常变的歌曲信息与逐句歌词拆开提供，避免换句触发非歌词卡片重组。
        val secondLineRatio by remember(state) {
            derivedStateOf {
                state.prefsRevision
                readIslandSecondLineRatio(state.prefs)
            }
        }
        CompositionLocalProvider(
            LocalPageBlurBackdrop provides backdrop,
            LocalIslandSecondLineRatio provides secondLineRatio,
        ) {
            ProvideIslandLivePreview {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier),
                ) {
                HorizontalPager(
                    state = pagerState,
                    verticalAlignment = Alignment.Top,
                    modifier = Modifier.fillMaxSize(),
                ) { page ->
                    val tab = HyperIslandWorkspaceTab.entries[page]
                    SettingsTab(page) {
                        SettingsLocateEffect(listStates[page])
                        LazyColumn(
                            state = listStates[page],
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag(hyperIslandTabListTestTag(tab))
                                .pageScrollModifiers(
                                    enableScrollEndHaptic = true,
                                    showTopAppBar = true,
                                    topAppBarScrollBehavior = topAppBarScrollBehavior,
                                ),
                            contentPadding = contentPadding,
                        ) {
                            when (tab) {
                                HyperIslandWorkspaceTab.Layout -> hyperIslandLayoutTab(state)
                                HyperIslandWorkspaceTab.Components -> hyperIslandComponentsTab(state)
                                HyperIslandWorkspaceTab.Scenes -> hyperIslandScenesTab(state)
                                HyperIslandWorkspaceTab.Lyrics -> hyperIslandLyricsTab(state)
                            }
                        }
                    }
                }
                }
            }
        }
    }
}

@Composable
private fun HyperIslandWorkspaceDialogs(state: HyperIslandWorkspaceState) {
    NumberInputDialog(
        show = state.showSideLengthDialog && !state.dynamicLimit,
        title = stringResource(R.string.title_island_side_length),
        label = stringResource(R.string.label_content_width_range),
        initialValue = state.sideLength,
        min = IslandSideLength.UNLIMITED,
        max = IslandSideLength.MAX,
        onDismiss = { state.showSideLengthDialog = false },
        onConfirm = { state.commitSideLength(it) },
    )
    PaddingInputDialog(
        show = state.showLeftPaddingDialog,
        title = stringResource(R.string.title_left_padding),
        initialLeft = state.leftPaddingLeft,
        initialRight = state.leftPaddingRight,
        onDismiss = { state.showLeftPaddingDialog = false },
        onConfirm = state::updateLeftPadding,
    )
    PaddingInputDialog(
        show = state.showRightPaddingDialog,
        title = stringResource(R.string.title_right_padding),
        initialLeft = state.rightPaddingLeft,
        initialRight = state.rightPaddingRight,
        onDismiss = { state.showRightPaddingDialog = false },
        onConfirm = state::updateRightPadding,
    )
    CustomFontColorPickerDialog(
        show = state.showProgressCustomColorDialog,
        initialColor = state.progressCustomColor,
        onDismiss = { state.showProgressCustomColorDialog = false },
        onConfirm = state::updateProgressCustomColor,
    )
    CustomFontColorPickerDialog(
        show = state.showAppLogoCustomColorDialog,
        initialColor = state.appLogoCustomColor,
        onDismiss = { state.showAppLogoCustomColorDialog = false },
        onConfirm = state::updateAppLogoCustomColor,
    )
}
