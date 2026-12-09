package com.juren233.hyperlyricsenhanced.ui.component

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.zIndex
import com.juren233.hyperlyricsenhanced.ui.utils.BlurredBar
import com.juren233.hyperlyricsenhanced.ui.utils.rememberBlurBackdrop
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.InputField
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.basic.Search
import top.yukonga.miuix.kmp.icon.basic.SearchCleanup
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

// Search Pager Composable
@Composable
fun SearchStatus.SearchPager(
    onSearchStatusChange: (SearchStatus) -> Unit,
    offsetY: Dp,
    defaultResult: @Composable () -> Unit,
    expandBar: @Composable (SearchStatus, (SearchStatus) -> Unit) -> Unit = { searchStatus, onStatusChange ->
        SearchBar(searchStatus, onStatusChange)
    },
    result: LazyListScope.() -> Unit,
) {
    val searchStatus = this
    val onSearchStatusChangeUpdated = rememberUpdatedState(onSearchStatusChange)
    val searchStatusUpdated = rememberUpdatedState(searchStatus)
    val onCancelSearch = remember {
        {
            onSearchStatusChangeUpdated.value(
                searchStatusUpdated.value.copy(
                    searchText = "",
                    current = SearchStatus.Status.COLLAPSING,
                ),
            )
        }
    }
    val systemBarsPadding = WindowInsets.systemBars.asPaddingValues().calculateTopPadding()
    val topPadding by animateDpAsState(
        targetValue = if (searchStatus.shouldExpand()) {
            systemBarsPadding + 12.dp
        } else {
            max(offsetY, 0.dp)
        },
        animationSpec = tween(300, easing = LinearOutSlowInEasing),
        label = "SearchPagerTopPadding",
    ) {
        onSearchStatusChange(searchStatus.onAnimationComplete())
    }
    val expanding = searchStatus.shouldExpand()
    val surfaceAlpha by animateFloatAsState(
        targetValue = if (expanding) 1f else 0f,
        animationSpec = if (expanding) {
            tween(durationMillis = 140, easing = FastOutSlowInEasing)
        } else {
            tween(durationMillis = 160, delayMillis = 140, easing = FastOutSlowInEasing)
        },
        label = "SearchPagerSurfaceAlpha",
    )

    val backdrop = rememberBlurBackdrop()
    val blurActive = backdrop != null
    val barBlurEnabled = blurActive && searchStatus.isExpand()
    val barBackgroundColor = if (searchStatus.isExpand() && !barBlurEnabled) {
        MiuixTheme.colorScheme.surface
    } else {
        Color.Transparent
    }
    val density = LocalDensity.current
    var barRowHeightPx by remember { mutableIntStateOf(0) }
    val barRowHeightDp = with(density) { barRowHeightPx.toDp() }
    val topBarContentPadding = systemBarsPadding + 12.dp + barRowHeightDp
    val navigationBarsBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val contentPadding = remember(topBarContentPadding, navigationBarsBottom) {
        PaddingValues(
            top = topBarContentPadding,
            bottom = navigationBarsBottom + 16.dp,
        )
    }

    val surfaceColor = MiuixTheme.colorScheme.surface
    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(5f)
            .drawBehind { drawRect(surfaceColor.copy(alpha = surfaceAlpha)) }
            .semantics { onClick { false } }
            .then(
                if (!searchStatus.isCollapsed()) Modifier.pointerInput(Unit) { } else Modifier,
            ),
    ) {
        AnimatedVisibility(
            visible = searchStatus.isExpand(),
            modifier = Modifier.fillMaxSize(),
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier),
            ) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .scrollEndHaptic()
                        .overScrollVertical(),
                    contentPadding = contentPadding,
                ) {
                    result()
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .zIndex(1f),
        ) {
            BlurredBar(
                backdrop = backdrop,
                blurEnabled = barBlurEnabled,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(barBackgroundColor)
                        .padding(top = topPadding),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onSizeChanged { barRowHeightPx = it.height },
                        horizontalArrangement = Arrangement.Start,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!searchStatus.isCollapsed()) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .background(barBackgroundColor),
                            ) {
                                expandBar(searchStatus, onSearchStatusChange)
                            }
                        }
                        AnimatedVisibility(
                            visible = searchStatus.isExpand() || searchStatus.isAnimatingExpand(),
                            enter = expandHorizontally() + slideInHorizontally(initialOffsetX = { it }),
                            exit = shrinkHorizontally() + slideOutHorizontally(targetOffsetX = { it }),
                        ) {
                            Text(
                                text = stringResource(android.R.string.cancel),
                                fontWeight = FontWeight.Bold,
                                color = MiuixTheme.colorScheme.primary,
                                modifier = Modifier
                                    .padding(end = 16.dp, bottom = 6.dp)
                                    .clickable(
                                        interactionSource = null,
                                        enabled = searchStatus.isExpand(),
                                        indication = null,
                                        onClick = onCancelSearch,
                                    ),
                            )
                            BackHandler(enabled = searchStatus.isExpand()) {
                                onSearchStatusChange(
                                    searchStatus.copy(searchText = "", current = SearchStatus.Status.COLLAPSING)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SearchBar(
    searchStatus: SearchStatus,
    onSearchStatusChange: (SearchStatus) -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val onSearchStatusChangeUpdated = rememberUpdatedState(onSearchStatusChange)
    val searchStatusUpdated = rememberUpdatedState(searchStatus)
    val onClearSearch = remember {
        { onSearchStatusChangeUpdated.value(searchStatusUpdated.value.copy(searchText = "")) }
    }

    InputField(
        query = searchStatus.searchText,
        onQueryChange = { onSearchStatusChange(searchStatus.copy(searchText = it)) },
        label = searchStatus.label,
        leadingIcon = {
            Icon(
                imageVector = MiuixIcons.Basic.Search,
                contentDescription = "search",
                modifier = Modifier
                    .size(44.dp)
                    .padding(start = 16.dp, end = 8.dp),
                tint = MiuixTheme.colorScheme.onSurfaceContainerHigh,
            )
        },
        trailingIcon = {
            AnimatedVisibility(
                searchStatus.searchText.isNotEmpty(),
                enter = fadeIn() + scaleIn(),
                exit = fadeOut() + scaleOut(),
            ) {
                Icon(
                    imageVector = MiuixIcons.Basic.SearchCleanup,
                    tint = MiuixTheme.colorScheme.onSurface,
                    contentDescription = "Clean",
                    modifier = Modifier
                        .size(44.dp)
                        .padding(start = 8.dp, end = 16.dp)
                        .clickable(
                            interactionSource = null,
                            indication = null,
                            onClick = onClearSearch,
                        ),
                )
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp)
            .padding(bottom = 8.dp)
            .focusRequester(focusRequester),
        onSearch = {},
        expanded = searchStatus.shouldExpand(),
        onExpandedChange = {
            onSearchStatusChange(
                searchStatus.copy(
                    current = if (it) SearchStatus.Status.EXPANDED else SearchStatus.Status.COLLAPSED,
                ),
            )
        },
    )
    LaunchedEffect(Unit) {
        if (!expanded && searchStatus.shouldExpand()) {
            focusRequester.requestFocus()
            expanded = true
        }
    }
}

@Composable
fun SearchBarFake(
    label: String,
    topPadding: Dp = 0.dp,
    bottomPadding: Dp = 8.dp,
    contentAlpha: Float = 1f,
    pillModifier: Modifier = Modifier,
) {
    val contentAlphaClamped = contentAlpha.coerceIn(0f, 1f)
    val baseColors = MiuixTheme.colorScheme
    val themedColors = if (contentAlphaClamped < 1f) {
        baseColors.copy(
            onSurfaceContainerHigh = baseColors.onSurfaceContainerHigh.copy(
                alpha = baseColors.onSurfaceContainerHigh.alpha * contentAlphaClamped,
            ),
        )
    } else {
        baseColors
    }
    MiuixTheme(colors = themedColors, textStyles = MiuixTheme.textStyles) {
        InputField(
            query = "",
            onQueryChange = { },
            label = label,
            leadingIcon = {
                Icon(
                    imageVector = MiuixIcons.Basic.Search,
                    contentDescription = "Search",
                    modifier = Modifier
                        .size(44.dp)
                        .padding(start = 16.dp, end = 8.dp)
                        .graphicsLayer { alpha = contentAlphaClamped },
                    tint = baseColors.onSurfaceContainerHigh,
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .padding(top = topPadding, bottom = bottomPadding)
                .then(pillModifier),
            onSearch = { },
            enabled = false,
            expanded = false,
            onExpandedChange = { },
        )
    }
}

@Composable
fun SearchStatus.SearchBox(
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier.graphicsLayer {
            alpha = if (this@SearchBox.shouldCollapsed()) 1f else 0f
        }
    ) {
        content()
    }
}
