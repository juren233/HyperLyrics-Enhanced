/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.ui.page.hooksettings

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.InfiniteTransition
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.StartOffsetType
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.coroutines.ModuleDispatchers
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderAcquisitionLog
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderItem
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderUiState
import com.juren233.hyperlyricsenhanced.root.RootApplication
import com.juren233.hyperlyricsenhanced.ui.component.CircularQuestionGlyph
import com.juren233.hyperlyricsenhanced.ui.component.FloatingBlurCard
import com.juren233.hyperlyricsenhanced.ui.component.FloatingBlurCardTitle
import com.juren233.hyperlyricsenhanced.ui.component.HeroCard
import com.juren233.hyperlyricsenhanced.ui.component.HeroTone
import com.juren233.hyperlyricsenhanced.ui.component.SectionEnter
import com.juren233.hyperlyricsenhanced.ui.component.SectionExit
import com.juren233.hyperlyricsenhanced.ui.component.StatusGlyphDefaults
import com.juren233.hyperlyricsenhanced.ui.component.heroPalette
import com.juren233.hyperlyricsenhanced.ui.component.settingsCard
import com.juren233.hyperlyricsenhanced.ui.component.settingsHeroCard
import com.juren233.hyperlyricsenhanced.ui.page.main.OneTapRefreshCatalog
import com.juren233.hyperlyricsenhanced.ui.utils.LocaleUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.ProgressIndicatorDefaults
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SmallTitleDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Music
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.MiuixIndication

private val RowHorizontalPadding = 16.dp
private val RowVerticalPadding = 14.dp
private val RowItemHorizontalSpacing = 12.dp
private val RowBodyVerticalSpacing = 5.dp
private val RowIconSize = 44.dp
private val RowIconRadius = 10.dp
private val RowTitleFontSize = 16.sp
private val RowTitleLineHeight = 21.sp
private val RowTagHorizontalSpacing = 6.dp
private val RowTagVerticalSpacing = 4.dp
private val RowTagCornerRadius = 6.dp
private val RowTagHorizontalPadding = 7.dp
private val RowTagVerticalPadding = 2.dp
private val RowTagFontSize = 11.sp
private val RowTagLineHeight = 14.sp
private val RowDetailFontSize = 12.sp
private val RowDetailLineHeight = 16.sp
private val MinButtonTouchTarget = 44.dp
private val RowButtonShape = RoundedCornerShape(50)
private val RowButtonHorizontalPadding = 14.dp
private val RowButtonVerticalPadding = 7.dp
private val RowButtonLabelFontSize = 13.sp
private val RowButtonLabelLineHeight = 16.sp
private val RowButtonSkeletonWidth = 56.dp
private val RowSkeletonBarRadius = 6.dp
private val RowSkeletonSectionTitleWidth = 84.dp
private const val SkeletonThinBarScale = 0.85f

internal const val DOWNLOAD_SKELETON_SECTION_TAG = "download_skeleton_section"
internal const val DOWNLOAD_SKELETON_HEADER_TAG = "download_skeleton_header"
internal const val DOWNLOAD_SKELETON_CARD_TAG = "download_skeleton_card"

internal fun downloadSkeletonRowTag(index: Int): String = "download_skeleton_row_$index"

/** 骨架屏错峰呼吸动效参数（项目唯一循环动画，已获确认）。 */
internal object DownloadSkeletonMotionSpec {
    const val MinAlpha = 0.45f
    const val MaxAlpha = 1.0f
    const val CycleDurationMs = 1600
    const val HalfCycleDurationMs = CycleDurationMs / 2
    const val StaggerStepMs = 140
    val Easing = EaseInOut

    fun rowDelayMs(rowIndex: Int): Int = rowIndex.coerceAtLeast(0) * StaggerStepMs
}

internal data class DownloadSkeletonRowSpec(
    val titleWidthFraction: Float,
    val tagWidths: List<Dp>,
    val versionWidthFraction: Float,
)

internal val DownloadSkeletonRows: List<DownloadSkeletonRowSpec> = listOf(
    DownloadSkeletonRowSpec(
        titleWidthFraction = 0.46f,
        tagWidths = listOf(66.dp, 52.dp),
        versionWidthFraction = 0.34f,
    ),
    DownloadSkeletonRowSpec(
        titleWidthFraction = 0.62f,
        tagWidths = listOf(54.dp, 62.dp, 48.dp),
        versionWidthFraction = 0.42f,
    ),
    DownloadSkeletonRowSpec(
        titleWidthFraction = 0.38f,
        tagWidths = listOf(112.dp),
        versionWidthFraction = 0.32f,
    ),
    DownloadSkeletonRowSpec(
        titleWidthFraction = 0.50f,
        tagWidths = listOf(60.dp, 50.dp),
        versionWidthFraction = 0.30f,
    ),
)

internal suspend fun loadInstalledMusicAppLabels(context: Context): Map<String, String> =
    withContext(ModuleDispatchers.IO) {
        val pm = LocaleUtils.systemLanguageContext(context).packageManager
        OneTapRefreshCatalog.installedMusicApps(pm).associate { it.packageName to it.displayName }
    }

internal suspend fun readCurrentXposedScopes(): Set<String>? =
    withContext(ModuleDispatchers.IO) {
        val service = RootApplication.xposedService ?: return@withContext null
        runCatching { service.scope.toSet() }.getOrNull()
    }

internal fun openExternalUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }.onFailure {
        Toast.makeText(context, R.string.log_analysis_open_link_failed, Toast.LENGTH_SHORT).show()
    }
}

internal suspend fun refreshDownloadProviders(
    context: Context,
    stateFlow: MutableStateFlow<OfficialProviderUiState>,
    loadItems: suspend (Context) -> List<OfficialProviderItem>,
) {
    stateFlow.update { it.copy(isLoading = true, error = null) }
    runCatching {
        loadItems(context)
    }.onSuccess { items ->
        stateFlow.update { current ->
            current.copy(
                items = items,
                isLoading = false,
                error = null,
            )
        }
    }.onFailure { error ->
        OfficialProviderAcquisitionLog.error(
            "插件目录刷新失败: error=${OfficialProviderAcquisitionLog.describe(error)}",
        )
        stateFlow.update { current ->
            current.copy(
                isLoading = false,
                error = error.message ?: "",
            )
        }
    }
}

@Composable
internal fun DownloadHeroCard(
    heroState: DownloadHeroState,
    providerErrorTexts: ProviderErrorTexts,
    unknownText: String,
    isBatchAdding: Boolean,
    hasBusyPlugin: Boolean,
    onRetry: () -> Unit,
    onRequestAppListPermission: () -> Unit,
    onAddAllMatched: () -> Unit,
) {
    val (tone, icon) = downloadHeroAppearance(heroState.kind)
    val count = heroState.availableCount
    val overline = when (heroState.kind) {
        DownloadHeroKind.Loading -> stringResource(R.string.provider_download_hero_overline_loading)
        DownloadHeroKind.Error -> null
        DownloadHeroKind.AllAdded -> stringResource(R.string.provider_download_hero_overline_count, 0)
        DownloadHeroKind.DeviceDone,
        DownloadHeroKind.Matched,
        DownloadHeroKind.NoPermission,
        DownloadHeroKind.Neutral -> stringResource(R.string.provider_download_hero_overline_count, count)
    }
    val title = when (heroState.kind) {
        DownloadHeroKind.Loading -> stringResource(R.string.provider_catalog_loading)
        DownloadHeroKind.Error -> stringResource(R.string.provider_catalog_load_failed)
        DownloadHeroKind.AllAdded -> stringResource(R.string.provider_download_hero_all_added_title)
        DownloadHeroKind.DeviceDone -> stringResource(R.string.provider_download_hero_device_done_title)
        DownloadHeroKind.Matched -> pluralStringResource(
            R.plurals.provider_download_hero_matched_title,
            heroState.matchedCount,
            heroState.matchedCount,
        )
        DownloadHeroKind.NoPermission -> stringResource(R.string.provider_download_hero_no_permission_title)
        DownloadHeroKind.Neutral -> stringResource(R.string.provider_download_hero_neutral_title)
    }
    val subtitle = when (heroState.kind) {
        DownloadHeroKind.Loading -> null
        DownloadHeroKind.Error -> localizeProviderError(
            heroState.errorMessage,
            providerErrorTexts,
            unknownText,
        )
        DownloadHeroKind.AllAdded -> stringResource(R.string.provider_download_hero_all_added_summary)
        DownloadHeroKind.DeviceDone -> stringResource(
            if (heroState.hasPendingRestart) {
                R.string.provider_download_hero_device_done_summary
            } else {
                R.string.provider_download_hero_device_done_summary_applied
            },
        )
        DownloadHeroKind.Matched -> stringResource(R.string.provider_download_hero_matched_summary)
        DownloadHeroKind.NoPermission -> stringResource(R.string.provider_download_hero_no_permission_summary)
        DownloadHeroKind.Neutral -> stringResource(R.string.provider_download_hero_neutral_summary)
    }
    val notes = when (heroState.kind) {
        DownloadHeroKind.Error -> listOf(stringResource(R.string.provider_download_hero_retry_note))
        else -> emptyList()
    }
    val onClick = when (heroState.kind) {
        DownloadHeroKind.Error -> onRetry
        else -> null
    }
    val action: (@Composable () -> Unit)? = when {
        heroState.kind == DownloadHeroKind.Matched && heroState.showAddAllButton -> {
            {
                DownloadActionCapsuleButton(
                    label = if (isBatchAdding) {
                        stringResource(R.string.provider_download_action_adding)
                    } else {
                        stringResource(R.string.provider_download_action_add_all)
                    },
                    busy = isBatchAdding,
                    enabled = !isBatchAdding && !hasBusyPlugin,
                    emphasized = true,
                    onClick = onAddAllMatched,
                )
            }
        }
        heroState.kind == DownloadHeroKind.NoPermission -> {
            {
                DownloadActionCapsuleButton(
                    label = stringResource(R.string.provider_download_action_grant_permission),
                    busy = false,
                    enabled = true,
                    emphasized = true,
                    onClick = onRequestAppListPermission,
                )
            }
        }
        else -> null
    }

    HeroCard(
        overline = overline,
        title = title,
        subtitle = subtitle,
        tone = tone,
        decorationIcon = icon,
        notes = notes,
        onClick = onClick,
        action = action,
        modifier = Modifier.settingsHeroCard(),
    )
}

@Composable
private fun InfiniteTransition.rememberSkeletonBreathAlpha(delayMillis: Int): State<Float> =
    animateFloat(
        initialValue = DownloadSkeletonMotionSpec.MinAlpha,
        targetValue = DownloadSkeletonMotionSpec.MaxAlpha,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = DownloadSkeletonMotionSpec.HalfCycleDurationMs,
                easing = DownloadSkeletonMotionSpec.Easing,
            ),
            repeatMode = RepeatMode.Reverse,
            initialStartOffset = StartOffset(
                offsetMillis = delayMillis,
                offsetType = StartOffsetType.Delay,
            ),
        ),
        label = "skeletonBreath_$delayMillis",
    )

@Composable
internal fun DownloadLoadingPlaceholderSection() {
    val onSurface = MiuixTheme.colorScheme.onSurface
    val blockColor = onSurface.copy(alpha = 0.085f)
    val softBlockColor = onSurface.copy(alpha = 0.055f)
    val transition = rememberInfiniteTransition(label = "downloadSkeletonBreathe")
    val rowAlphas = DownloadSkeletonRows.indices.map { index ->
        transition.rememberSkeletonBreathAlpha(DownloadSkeletonMotionSpec.rowDelayMs(index))
    }
    val density = LocalDensity.current
    val subtitleStyle = MiuixTheme.textStyles.subtitle
    val textMeasurer = rememberTextMeasurer()
    val subtitleLineHeight = with(density) {
        remember(textMeasurer, subtitleStyle) {
            textMeasurer.measure(" ", style = subtitleStyle).size.height.toDp()
        }
    }
    val subtitleBarHeight = with(density) { subtitleStyle.fontSize.toDp() * SkeletonThinBarScale }

    Column(modifier = Modifier.testTag(DOWNLOAD_SKELETON_SECTION_TAG)) {
        Box(
            modifier = Modifier
                .padding(SmallTitleDefaults.InsideMargin)
                .height(subtitleLineHeight),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(
                modifier = Modifier
                    .testTag(DOWNLOAD_SKELETON_HEADER_TAG)
                    .graphicsLayer { alpha = rowAlphas.first().value }
                    .width(RowSkeletonSectionTitleWidth)
                    .height(subtitleBarHeight)
                    .clip(RoundedCornerShape(RowSkeletonBarRadius))
                    .background(blockColor),
            )
        }
        Card(
            modifier = Modifier
                .settingsCard()
                .testTag(DOWNLOAD_SKELETON_CARD_TAG),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                DownloadSkeletonRows.forEachIndexed { index, spec ->
                    DownloadLoadingPlaceholderRow(
                        spec = spec,
                        blockColor = blockColor,
                        softBlockColor = softBlockColor,
                        rowAlpha = { rowAlphas[index].value },
                        modifier = Modifier.testTag(downloadSkeletonRowTag(index)),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DownloadLoadingPlaceholderRow(
    spec: DownloadSkeletonRowSpec,
    blockColor: Color,
    softBlockColor: Color,
    rowAlpha: () -> Float,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val titleSlotHeight = with(density) { RowTitleLineHeight.toDp() }
    val titleBarHeight = with(density) { RowTitleFontSize.toDp() }
    val tagChipHeight = with(density) { RowTagLineHeight.toDp() } + RowTagVerticalPadding * 2
    val detailSlotHeight = with(density) { RowDetailLineHeight.toDp() }
    val detailBarHeight = with(density) { (RowDetailFontSize * SkeletonThinBarScale).toDp() }
    val buttonPillHeight =
        RowButtonVerticalPadding * 2 + with(density) { RowButtonLabelLineHeight.toDp() }
    val barShape = RoundedCornerShape(RowSkeletonBarRadius)
    val tagShape = RoundedCornerShape(RowTagCornerRadius)

    DownloadRowContainer(
        modifier = modifier,
        leading = {
            Box(
                modifier = Modifier
                    .graphicsLayer { alpha = rowAlpha() }
                    .size(RowIconSize)
                    .clip(RoundedCornerShape(RowIconRadius))
                    .background(blockColor),
            )
        },
        body = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = rowAlpha() },
                verticalArrangement = Arrangement.spacedBy(RowBodyVerticalSpacing),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(titleSlotHeight),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(spec.titleWidthFraction)
                            .height(titleBarHeight)
                            .clip(barShape)
                            .background(blockColor),
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(RowTagHorizontalSpacing),
                    verticalArrangement = Arrangement.spacedBy(RowTagVerticalSpacing),
                ) {
                    spec.tagWidths.forEach { tagWidth ->
                        Box(
                            modifier = Modifier
                                .width(tagWidth)
                                .height(tagChipHeight)
                                .clip(tagShape)
                                .background(softBlockColor),
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(detailSlotHeight),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(spec.versionWidthFraction)
                            .height(detailBarHeight)
                            .clip(barShape)
                            .background(softBlockColor),
                    )
                }
            }
        },
        trailing = {
            DownloadButtonTouchBox {
                Box(
                    modifier = Modifier
                        .graphicsLayer { alpha = rowAlpha() }
                        .width(RowButtonSkeletonWidth)
                        .height(buttonPillHeight)
                        .clip(RowButtonShape)
                        .background(blockColor),
                )
            }
        },
    )
}

@Composable
private fun DownloadRowContainer(
    modifier: Modifier = Modifier,
    leading: @Composable () -> Unit,
    body: @Composable ColumnScope.() -> Unit,
    trailing: @Composable () -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = RowHorizontalPadding, vertical = RowVerticalPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading()
        Spacer(modifier = Modifier.width(RowItemHorizontalSpacing))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(RowBodyVerticalSpacing),
            content = body,
        )
        Spacer(modifier = Modifier.width(RowItemHorizontalSpacing))
        trailing()
    }
}

@Composable
internal fun DownloadProviderGroupSection(
    title: String,
    items: List<OfficialProviderItem>,
    visible: Boolean,
    isMatchedGroup: Boolean,
    installedPackages: Set<String>?,
    busyPluginIds: Set<String>,
    isBatchAdding: Boolean,
    loadAppIcon: suspend (Context, String) -> Bitmap?,
    onAddClick: (OfficialProviderItem) -> Unit,
) {
    // 组整体收起动画期间保留最后一次的非空列表，避免卡片内容先清空再缩小。
    var renderedItems by remember { mutableStateOf(items) }
    if (visible && items.isNotEmpty()) {
        renderedItems = items
    }
    AnimatedVisibility(visible = visible, enter = SectionEnter, exit = SectionExit) {
        Column {
            SmallTitle(text = title)
            Card(modifier = Modifier.settingsCard()) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    renderedItems.forEach { item ->
                        key(item.catalog.id) {
                            AnimatedVisibility(
                                visible = !item.installed,
                                enter = SectionEnter,
                                exit = SectionExit,
                            ) {
                                DownloadProviderRow(
                                    item = item,
                                    isMatchedGroup = isMatchedGroup,
                                    installedPackages = installedPackages,
                                    busy = item.catalog.id in busyPluginIds,
                                    isBatchAdding = isBatchAdding,
                                    loadAppIcon = loadAppIcon,
                                    onAddClick = { onAddClick(item) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DownloadProviderRow(
    item: OfficialProviderItem,
    isMatchedGroup: Boolean,
    installedPackages: Set<String>?,
    busy: Boolean,
    isBatchAdding: Boolean,
    loadAppIcon: suspend (Context, String) -> Bitmap?,
    onAddClick: () -> Unit,
) {
    val downloadable = item.selectedRelease != null
    val iconPackageName = remember(item.catalog.id, installedPackages) {
        firstInstalledTargetPackage(item, installedPackages)
    }
    val tags = remember(item.catalog.id, item.catalog.targetPackages, installedPackages) {
        packageTagsFor(item, installedPackages)
    }
    val versionText = downloadVersionText(item)?.let { "v$it" }
    val hintTag: Pair<String, DownloadTagStyle>? = when (downloadRowHintFor(item)) {
        DownloadRowHint.SYSTEM_MEDIA_RUNTIME ->
            stringResource(R.string.provider_download_hint_system_media) to DownloadTagStyle.AccentHint
        DownloadRowHint.SALT_PLAYER_UPGRADE ->
            stringResource(R.string.provider_download_hint_salt_player) to DownloadTagStyle.WarningHint
        null -> null
    }
    val buttonLabel = when {
        busy -> stringResource(R.string.provider_download_action_adding)
        !downloadable -> stringResource(R.string.provider_status_unavailable)
        else -> stringResource(R.string.provider_download_action_add)
    }

    DownloadRowContainer(
        modifier = Modifier.testTag("download_provider_row_${item.catalog.id}"),
        leading = {
            DownloadPluginIcon(
                packageName = iconPackageName,
                loadAppIcon = loadAppIcon,
            )
        },
        body = {
            Text(
                text = item.catalog.displayName,
                fontSize = RowTitleFontSize,
                lineHeight = RowTitleLineHeight,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
            )
            if (tags.isNotEmpty() || hintTag != null) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(RowTagHorizontalSpacing),
                    verticalArrangement = Arrangement.spacedBy(RowTagVerticalSpacing),
                ) {
                    tags.forEach { tag ->
                        DownloadTagChip(
                            text = tag.label,
                            style = if (tag.installed) {
                                DownloadTagStyle.Installed
                            } else {
                                DownloadTagStyle.Default
                            },
                        )
                    }
                    if (hintTag != null) {
                        DownloadTagChip(text = hintTag.first, style = hintTag.second)
                    }
                }
            }
            if (versionText != null) {
                Text(
                    text = versionText,
                    fontSize = RowDetailFontSize,
                    lineHeight = RowDetailLineHeight,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        },
        trailing = {
            DownloadActionCapsuleButton(
                label = buttonLabel,
                busy = busy,
                enabled = downloadable && !busy && !isBatchAdding,
                emphasized = isMatchedGroup && downloadable,
                onClick = onAddClick,
            )
        },
    )
}

@Composable
private fun DownloadPluginIcon(
    packageName: String?,
    loadAppIcon: suspend (Context, String) -> Bitmap?,
) {
    val context = LocalContext.current
    var bitmap by remember(packageName) {
        mutableStateOf(packageName?.let(InstalledAppRepository::cachedIcon))
    }
    LaunchedEffect(packageName) {
        if (packageName != null && bitmap == null && !InstalledAppRepository.isIconMissing(packageName)) {
            bitmap = loadAppIcon(context, packageName)
        }
    }
    val shape = RoundedCornerShape(RowIconRadius)
    val loadedBitmap = bitmap
    Box(
        modifier = Modifier
            .size(RowIconSize)
            .clip(shape)
            .background(MiuixTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        if (loadedBitmap != null) {
            Image(
                bitmap = remember(loadedBitmap) { loadedBitmap.asImageBitmap() },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = MiuixIcons.Music,
                contentDescription = null,
                tint = MiuixTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

private enum class DownloadTagStyle {
    Default,
    Installed,
    AccentHint,
    WarningHint,
}

@Composable
private fun DownloadTagChip(
    text: String,
    style: DownloadTagStyle,
) {
    val (background, textColor, fontWeight) = when (style) {
        DownloadTagStyle.Default -> Triple(
            MiuixTheme.colorScheme.secondaryContainer,
            MiuixTheme.colorScheme.onSurfaceVariantSummary,
            FontWeight.Normal,
        )
        DownloadTagStyle.Installed -> {
            val palette = heroPalette(HeroTone.Success)
            Triple(palette.container, palette.content, FontWeight.Medium)
        }
        DownloadTagStyle.AccentHint -> {
            val palette = heroPalette(HeroTone.Accent)
            Triple(palette.container, palette.content, FontWeight.Medium)
        }
        DownloadTagStyle.WarningHint -> {
            val palette = heroPalette(HeroTone.Warning)
            Triple(palette.container, palette.content, FontWeight.Medium)
        }
    }
    Box(
        modifier = Modifier
            .background(background, RoundedCornerShape(RowTagCornerRadius))
            .padding(horizontal = RowTagHorizontalPadding, vertical = RowTagVerticalPadding),
    ) {
        Text(
            text = text,
            fontSize = RowTagFontSize,
            lineHeight = RowTagLineHeight,
            fontWeight = fontWeight,
            color = textColor,
        )
    }
}

@Composable
private fun DownloadButtonTouchBox(
    modifier: Modifier = Modifier,
    clickableModifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = MinButtonTouchTarget, minHeight = MinButtonTouchTarget)
            .clip(RowButtonShape)
            .then(clickableModifier),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

@Composable
internal fun DownloadActionCapsuleButton(
    label: String,
    busy: Boolean,
    enabled: Boolean,
    emphasized: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accentPalette = heroPalette(HeroTone.Accent)
    val colors = MiuixTheme.colorScheme
    val background: Color
    val foreground: Color
    when {
        busy -> {
            background = if (emphasized) {
                colors.primary.copy(alpha = 0.14f)
            } else {
                accentPalette.container
            }
            foreground = if (emphasized) colors.primary else accentPalette.content
        }
        emphasized && enabled -> {
            background = colors.primary
            foreground = colors.onPrimary
        }
        emphasized -> {
            background = colors.disabledPrimaryButton
            foreground = colors.disabledOnPrimaryButton
        }
        enabled -> {
            background = accentPalette.container
            foreground = accentPalette.content
        }
        else -> {
            background = colors.secondaryContainer
            foreground = colors.disabledOnSurface
        }
    }
    val interactionSource = remember { MutableInteractionSource() }
    DownloadButtonTouchBox(
        modifier = modifier,
        clickableModifier = Modifier.clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            role = Role.Button,
            onClick = onClick,
        ),
    ) {
        Row(
            modifier = Modifier
                .clip(RowButtonShape)
                .background(background)
                .indication(interactionSource, MiuixIndication())
                .padding(horizontal = RowButtonHorizontalPadding, vertical = RowButtonVerticalPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (busy) {
                CircularProgressIndicator(
                    size = 14.dp,
                    strokeWidth = 2.dp,
                    colors = ProgressIndicatorDefaults.progressIndicatorColors(foregroundColor = foreground),
                )
            }
            Text(
                text = label,
                fontSize = RowButtonLabelFontSize,
                lineHeight = RowButtonLabelLineHeight,
                fontWeight = FontWeight.Medium,
                color = foreground,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun DownloadFooterCard(
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(modifier = Modifier.settingsCard()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

@Composable
private fun DownloadFooterTitle(text: String) {
    Text(
        text = text,
        fontSize = 17.sp,
        fontWeight = FontWeight.SemiBold,
        color = MiuixTheme.colorScheme.onSurface,
    )
}

@Composable
private fun DownloadFooterBody(text: String) {
    Text(
        text = text,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    )
}

@Composable
internal fun MissingPluginFallbackCard(
    onEnableFallback: () -> Unit,
) {
    DownloadFooterCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularQuestionGlyph(tone = HeroTone.Accent)
            Spacer(modifier = Modifier.width(StatusGlyphDefaults.TitleSpacing))
            DownloadFooterTitle(text = stringResource(R.string.provider_download_missing_card_title))
        }
        DownloadFooterBody(text = stringResource(R.string.provider_download_missing_card_body))
        TextButton(
            text = stringResource(R.string.provider_download_action_go_enable),
            colors = ButtonDefaults.textButtonColorsPrimary(),
            onClick = onEnableFallback,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
        )
    }
}

@Composable
internal fun AllAddedFeedbackCard(
    onOpenOnlineSources: () -> Unit,
    onOpenGithub: () -> Unit,
    onOpenCoolapk: () -> Unit,
) {
    DownloadFooterCard {
        DownloadFooterTitle(text = stringResource(R.string.provider_download_all_added_card_title))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            DownloadFooterBody(text = stringResource(R.string.provider_download_all_added_card_body))
            DownloadFooterBody(text = stringResource(R.string.provider_download_all_added_card_online_body))
        }
        val githubText = stringResource(R.string.provider_download_action_github)
        val coolapkText = stringResource(R.string.provider_download_action_coolapk)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            verticalArrangement = Arrangement.spacedBy(ButtonPairSpacing),
        ) {
            TextButton(
                text = stringResource(R.string.provider_download_action_online_sources),
                colors = ButtonDefaults.textButtonColorsPrimary(),
                onClick = onOpenOnlineSources,
                modifier = Modifier.fillMaxWidth(),
            )
            AdaptiveButtonPair(
                spacing = ButtonPairSpacing,
                modifier = Modifier.fillMaxWidth(),
                first = { buttonModifier ->
                    TextButton(
                        text = githubText,
                        onClick = onOpenGithub,
                        modifier = buttonModifier,
                    )
                },
                second = { buttonModifier ->
                    TextButton(
                        text = coolapkText,
                        onClick = onOpenCoolapk,
                        modifier = buttonModifier,
                    )
                },
            )
        }
    }
}

private val ButtonPairSpacing = 12.dp

/**
 * 两枚按钮各占一半宽度时，只要有一枚的文字放不下一行，就改为上下排列、各占整行。
 * 中文文案短，通常并排；英文文案长，会换成上下排列，不再把按钮文字折成两行。
 */
internal fun shouldStackButtonPair(naturalWidths: List<Int>, availableWidth: Int, spacing: Int): Boolean {
    val halfWidth = (availableWidth - spacing) / 2
    return naturalWidths.any { it > halfWidth }
}

@Composable
private fun AdaptiveButtonPair(
    spacing: Dp,
    modifier: Modifier = Modifier,
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit,
) {
    SubcomposeLayout(modifier) { constraints ->
        val spacingPx = spacing.roundToPx()
        val availableWidth = constraints.maxWidth
        // 两枚按钮只组合一次：先量文字一行放下时需要的宽度，再按决定好的宽度约束测量，
        // 不另外组合一份「试量」用的按钮（否则界面和无障碍树里会多出两枚看不见的按钮）。
        val measurables = subcompose("buttons") {
            first(Modifier)
            second(Modifier)
        }
        val naturalWidths = measurables.map { it.maxIntrinsicWidth(constraints.maxHeight) }
        val stacked = shouldStackButtonPair(naturalWidths, availableWidth, spacingPx)
        if (stacked) {
            val childConstraints = constraints.copy(minWidth = availableWidth, maxWidth = availableWidth, minHeight = 0)
            val placeables = measurables.map { it.measure(childConstraints) }
            val height = placeables.sumOf { it.height } + spacingPx * (placeables.size - 1)
            layout(availableWidth, height) {
                var y = 0
                placeables.forEach { placeable ->
                    placeable.placeRelative(0, y)
                    y += placeable.height + spacingPx
                }
            }
        } else {
            val halfWidth = (availableWidth - spacingPx) / 2
            val childConstraints = constraints.copy(minWidth = halfWidth, maxWidth = halfWidth, minHeight = 0)
            val placeables = measurables.map { it.measure(childConstraints) }
            val height = placeables.maxOf { it.height }
            layout(availableWidth, height) {
                placeables[0].placeRelative(0, 0)
                placeables[1].placeRelative(availableWidth - halfWidth, 0)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PendingRestartFloatingCard(
    summary: PendingRestartSummary,
    onDismiss: () -> Unit,
    onOneTapRefresh: () -> Unit,
    onMeasuredHeight: (Dp) -> Unit,
    modifier: Modifier = Modifier,
    isRefreshing: Boolean = false,
    title: String = pluralStringResource(
        R.plurals.provider_download_pending_title,
        summary.addedCount,
        summary.addedCount,
    ),
) {
    FloatingBlurCard(
        onMeasuredHeight = onMeasuredHeight,
        modifier = modifier,
    ) {
        FloatingBlurCardTitle(text = title)
        if (summary.processTargets.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                summary.processTargets.forEach { target ->
                    Box(
                        modifier = Modifier
                            .background(
                                MiuixTheme.colorScheme.secondaryContainer,
                                RoundedCornerShape(8.dp),
                            )
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            text = target.label,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                            color = MiuixTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }
        }
        if (summary.missingScopeLabels.isNotEmpty()) {
            val missingText = summary.missingScopeLabels.joinToString(
                stringResource(R.string.lyricon_name_separator),
            )
            Text(
                text = stringResource(
                    R.string.provider_download_pending_scope_missing,
                    missingText,
                ),
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = heroPalette(HeroTone.Warning).content,
            )
        }
        val laterText = stringResource(R.string.provider_download_action_later)
        val refreshText = stringResource(R.string.title_one_tap_refresh)
        AdaptiveButtonPair(
            spacing = ButtonPairSpacing,
            modifier = Modifier.fillMaxWidth(),
            first = { buttonModifier ->
                TextButton(
                    text = laterText,
                    onClick = onDismiss,
                    modifier = buttonModifier,
                )
            },
            second = { buttonModifier ->
                TextButton(
                    text = refreshText,
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    enabled = !isRefreshing,
                    onClick = onOneTapRefresh,
                    modifier = buttonModifier,
                )
            },
        )
    }
}
