package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.common

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import com.juren233.hyperlyricsenhanced.ui.search.BindPullDownSearch
import com.juren233.hyperlyricsenhanced.ui.search.PullDownSearchBarSlot
import com.juren233.hyperlyricsenhanced.ui.search.PullDownSearchHost
import com.juren233.hyperlyricsenhanced.ui.search.PullDownSearchTopBarContent
import com.juren233.hyperlyricsenhanced.ui.search.SettingsLocateEffect
import com.juren233.hyperlyricsenhanced.ui.utils.LocalPageBlurBackdrop
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.PrefsBridge
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.ui.component.CompactBarTitle
import com.juren233.hyperlyricsenhanced.ui.component.PinnedHeaderBarLayout
import com.juren233.hyperlyricsenhanced.ui.component.PinnedHeaderState
import com.juren233.hyperlyricsenhanced.ui.component.TopBarTabsContentSpacing
import com.juren233.hyperlyricsenhanced.ui.component.pinnedHeaderProgress
import com.juren233.hyperlyricsenhanced.ui.navigation.LocalNavigator
import com.juren233.hyperlyricsenhanced.ui.utils.BlurredBar
import com.juren233.hyperlyricsenhanced.ui.utils.pageScrollModifiers
import com.juren233.hyperlyricsenhanced.ui.utils.rememberBlurBackdrop
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 大标题开始收起为顶栏小标题的收起比例，与 miuix 顶栏内部阈值一致。 */
private const val COLLAPSED_TITLE_FRACTION = 1f / 3f

/**
 * 支持独立 [collapsedTitle] 的顶栏：收起（[COLLAPSED_TITLE_FRACTION]）后切为短标题并隐藏副标题，
 * 展开时仍显示原 [title] 与 [subtitle]。
 */
@Composable
internal fun CollapsingTopAppBar(
    color: Color,
    title: String,
    subtitle: String = "",
    collapsedTitle: String? = null,
    scrollBehavior: ScrollBehavior,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    bottomContent: @Composable () -> Unit = {},
) {
    // 指定折叠标题时，标题收回顶栏后只显示该标题，不再带小副标题。
    val collapsed by remember(scrollBehavior) {
        derivedStateOf {
            scrollBehavior.state.collapsedFraction >= COLLAPSED_TITLE_FRACTION
        }
    }
    if (collapsedTitle != null) {
        // 收起后只显示 collapsedTitle 并隐藏副标题，展开时仍是原来的大标题与副标题。
        TopAppBar(
            color = color,
            title = collapsedTitle,
            largeTitle = title,
            subtitle = if (collapsed) "" else subtitle,
            scrollBehavior = scrollBehavior,
            navigationIcon = navigationIcon,
            actions = actions,
            bottomContent = bottomContent,
        )
    } else {
        // 未指定折叠标题：完全沿用原有标题与副标题行为。
        TopAppBar(
            color = color,
            title = title,
            subtitle = subtitle,
            scrollBehavior = scrollBehavior,
            navigationIcon = navigationIcon,
            actions = actions,
            bottomContent = bottomContent,
        )
    }
}

@Composable
internal fun rememberHookPrefs(): SharedPreferences {
    val context = LocalContext.current
    return remember(context) {
        context.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE)
    }
}

@Composable
internal fun rememberHookConfigSaver(prefs: SharedPreferences): (String, Any) -> Unit {
    return remember(prefs) {
        { key: String, value: Any ->
            prefs.edit {
                when (value) {
                    is Int -> putInt(key, value)
                    is Boolean -> putBoolean(key, value)
                    is Float -> putFloat(key, value)
                    is String -> putString(key, value)
                }
            }
            when (value) {
                is Int -> PrefsBridge.putInt(key, value)
                is Boolean -> PrefsBridge.putBoolean(key, value)
                is Float -> PrefsBridge.putFloat(key, value)
                is String -> PrefsBridge.putString(key, value)
            }
        }
    }
}

@Composable
internal fun XposedLyricSettingPage(
    title: String,
    subtitle: String = "",
    outerPadding: PaddingValues = PaddingValues(),
    showNavigationIcon: Boolean = true,
    collapsedTitle: String? = null,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    floatingActionButton: (@Composable () -> Unit)? = null,
    listState: LazyListState = rememberLazyListState(),
    pinnedHeader: PinnedHeaderState? = null,
    /** 固定在顶栏里、标题下方的内容（如预览卡），即 TopAppBar 的 bottomContent；自身用 Modifier.topBarBottomContent() 定外边距。 */
    topBarBottomContent: (@Composable () -> Unit)? = null,
    pullDownSearch: PullDownSearchHost? = null,
    bottomOverlayHeight: Dp = 0.dp,
    bottomOverlay: (@Composable BoxScope.() -> Unit)? = null,
    content: LazyListScope.() -> Unit
) {
    SettingsLocateEffect(listState)
    val navigator = LocalNavigator.current
    val backdrop = rememberBlurBackdrop()
    val blurActive = backdrop != null
    val barColor = if (blurActive) Color.Transparent else MiuixTheme.colorScheme.surface
    val topAppBarScrollBehavior = MiuixScrollBehavior()
    if (pullDownSearch != null) {
        BindPullDownSearch(
            state = pullDownSearch.state,
            listState = listState,
            topBarScrollBehavior = topAppBarScrollBehavior,
        )
    }
    val pinnedHeaderHeight = with(LocalDensity.current) { (pinnedHeader?.heightPx ?: 0).toDp() }
    val pinnedProgress by remember(listState, pinnedHeader) {
        derivedStateOf { pinnedHeader?.let(listState::pinnedHeaderProgress) ?: 0f }
    }
    val navigationIconContent: @Composable () -> Unit = {
        when {
            leadingContent != null -> leadingContent()
            showNavigationIcon -> {
                IconButton(onClick = { navigator.pop() }) {
                    Icon(
                        imageVector = MiuixIcons.Back,
                        contentDescription = stringResource(id = R.string.back)
                    )
                }
            }
        }
    }

    Scaffold(
        floatingActionButton = {
            CompositionLocalProvider(LocalPageBlurBackdrop provides backdrop) { floatingActionButton?.invoke() }
        },
        topBar = {
            val bar: @Composable () -> Unit = {
                BlurredBar(
                    backdrop = backdrop,
                    blurEnabled = blurActive,
                    pinnedHeight = pinnedHeaderHeight,
                    pinnedProgress = pinnedProgress,
                ) {
                    // 顶栏左右都有按钮时，收起标题用略小字号。
                    val barContent: @Composable () -> Unit = {
                        CollapsingTopAppBar(
                            color = barColor,
                            title = title,
                            subtitle = subtitle,
                            collapsedTitle = collapsedTitle,
                            scrollBehavior = topAppBarScrollBehavior,
                            navigationIcon = navigationIconContent,
                            actions = { trailingContent?.invoke() },
                            bottomContent = {
                                topBarBottomContent?.invoke()
                                pullDownSearch?.let {
                                    PullDownSearchBarSlot(
                                        host = it,
                                        hasSubtitle = subtitle.isNotBlank(),
                                    )
                                }
                            },
                        )
                    }
                    val hasLeadingSlot = leadingContent != null || showNavigationIcon
                    PullDownSearchTopBarContent(pullDownSearch = pullDownSearch) {
                        if (hasLeadingSlot && trailingContent != null) {
                            CompactBarTitle { barContent() }
                        } else {
                            barContent()
                        }
                    }
                }
            }
            if (pinnedHeader == null) {
                bar()
            } else {
                // 分组头在顶栏这一层画在顶栏之上，见 PinnedHeader.kt。
                PinnedHeaderBarLayout(
                    state = pinnedHeader,
                    listState = listState,
                    // 没有模糊（设备不支持）时顶栏是实色，头也铺同一底色。
                    background = if (blurActive) null else MiuixTheme.colorScheme.surface,
                    bar = bar,
                )
            }
        }
    ) { padding ->
        val topPadding = padding.calculateTopPadding() +
            if (topBarBottomContent != null) TopBarTabsContentSpacing else 0.dp
        val bottomPadding = padding.calculateBottomPadding()
        // 外层（主界面）只取底部：顶部的状态栏已由本页顶栏计入，再加外层顶部会重复留出一段空白，与主页的 pageContentPadding 一致。
        val outerBottomPadding = outerPadding.calculateBottomPadding()
        val extraBottomPadding = if (bottomOverlayHeight > 0.dp) bottomOverlayHeight else 16.dp
        val contentPadding = remember(
            topPadding,
            bottomPadding,
            outerBottomPadding,
            extraBottomPadding,
        ) {
            PaddingValues(
                top = topPadding,
                start = 0.dp,
                end = 0.dp,
                bottom = bottomPadding + outerBottomPadding + extraBottomPadding,
            )
        }
        CompositionLocalProvider(LocalPageBlurBackdrop provides backdrop) {
            Box(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier),
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.pageScrollModifiers(
                            enableScrollEndHaptic = true,
                            showTopAppBar = true,
                            topAppBarScrollBehavior = topAppBarScrollBehavior,
                            pullDownSearch = pullDownSearch?.state,
                        ),
                        contentPadding = contentPadding,
                        content = content
                    )
                }
                bottomOverlay?.invoke(this)
            }
        }
    }
}
