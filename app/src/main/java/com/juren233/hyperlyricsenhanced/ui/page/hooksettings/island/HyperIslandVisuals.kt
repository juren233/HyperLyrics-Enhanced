/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.createBitmap
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.IslandNextLineMode
import com.juren233.hyperlyricsenhanced.common.IslandSystemColors
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.color.PerceptualGradient
import com.juren233.hyperlyricsenhanced.root.island.IslandCoverEdgeDiffusion
import com.juren233.hyperlyricsenhanced.root.island.NextSongPreviewPolicy
import com.juren233.hyperlyricsenhanced.ui.component.HeroTone
import com.juren233.hyperlyricsenhanced.ui.component.StatusGlyphDefaults
import com.juren233.hyperlyricsenhanced.ui.component.animateToggleWeights
import com.juren233.hyperlyricsenhanced.ui.component.heroPalette
import com.juren233.hyperlyricsenhanced.ui.component.settingsCard
import com.juren233.hyperlyricsenhanced.ui.component.toggleColor
import com.juren233.hyperlyricsenhanced.ui.component.topBarBottomContent
import com.juren233.hyperlyricsenhanced.ui.search.settingsAnchor
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.addSquircleRect
import top.yukonga.miuix.kmp.squircle.squircleBackground
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleClip
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 卡片内视觉选项块的基础配色，与 [heroPalette] 保持同一设计体系，
 * 在浅色、深色与莫奈取色主题下均可清晰分辨。
 */
@Composable
internal fun islandOptionWellColor(): Color {
    val colors = MiuixTheme.colorScheme
    val dark = colors.surfaceContainer.luminance() < 0.5f
    return colors.onSurface
        .copy(alpha = if (dark) 0.075f else 0.045f)
        .compositeOver(colors.surfaceContainer)
}

/** 工作台各标签页的卡片：外边距与全 App 设置卡一致。 */
@Composable
internal fun WorkspaceCard(content: @Composable ColumnScope.() -> Unit) {
    Card(modifier = Modifier.settingsCard()) {
        Column(content = content)
    }
}

/**
 * 卡片内的可视化选项区块容器（标题 + 现有副标题 + 选项宫格 / 分段控件）；左右内边距与设置项一致。
 * 标题已写在卡片上方、这里不重复显示时，用 [searchTitle] 告诉设置搜索这一块叫什么。
 */
@Composable
internal fun CardOptionBlock(
    title: String? = null,
    summary: String? = null,
    searchTitle: String? = title,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .settingsAnchor(searchTitle)
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        if (title != null) {
            Text(
                text = title,
                fontSize = MiuixTheme.textStyles.headline1.fontSize,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurface,
            )
        }
        if (!summary.isNullOrEmpty()) {
            Text(
                text = summary,
                fontSize = MiuixTheme.textStyles.body2.fontSize,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (title != null) Spacer(modifier = Modifier.height(10.dp))
        content()
    }
}

/** 可视化选项宫格的统一尺寸：模式、封面形状、光效色板、光效轨道、场景小岛共用。 */
private val OptionTileSpacing = 6.dp
private val OptionTileCornerRadius = 12.dp
private val OptionTileVerticalPadding = 9.dp
private val OptionTileHorizontalPadding = 2.dp
private val OptionTileLabelSize = 11.sp

/** 横排格子名称下方说明文字的最多行数：多留一行，给各家手机字体字宽差异留余量，格子随之自动长高。 */
internal const val OPTION_TILE_SUMMARY_MAX_LINES = 3
/** 横排选项块（左图右字）的内边距与图文间距；文字用正文次级字号 body2。 */
private val RowTileHorizontalPadding = 12.dp
private val RowTileVerticalPadding = 10.dp
private val RowTileSpacing = 10.dp

/**
 * 可视化单选宫格：每行 [columns] 格等宽，同一行按最高的一格对齐；末行不足的位置留空。
 * [values] 是存储值（按显示顺序），[onSelect] 回传被点中的存储值。
 * [horizontal] 时每格左图右字，否则上图下字；格子的底色、圆角与选中态两种排法相同。
 * [summaries] 是横排时名称下方的一行小字说明，没有说明的格子给 null。
 */
@Composable
internal fun VisualOptionGrid(
    values: List<Int>,
    labels: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    columns: Int = values.size,
    contentDescriptions: List<String>? = null,
    horizontal: Boolean = false,
    summaries: List<String?>? = null,
    visual: @Composable (Int) -> Unit,
) {
    require(values.size == labels.size) { "values 与 labels 数量不一致" }
    Column(verticalArrangement = Arrangement.spacedBy(OptionTileSpacing)) {
        values.indices.chunked(columns).forEach { rowIndices ->
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(OptionTileSpacing),
            ) {
                rowIndices.forEach { index ->
                    VisualOptionTile(
                        label = labels[index],
                        selected = values[index] == selected,
                        onClick = { onSelect(values[index]) },
                        contentDescription = contentDescriptions?.getOrNull(index),
                        horizontal = horizontal,
                        summary = summaries?.getOrNull(index),
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                    ) {
                        visual(values[index])
                    }
                }
                repeat(columns - rowIndices.size) { Spacer(modifier = Modifier.weight(1f)) }
            }
        }
    }
}

/** 可视化单选卡片。选中态采用主题强调色浅底 + 强调色描边，切换主题时与页面同步更新无延迟。 */
@Composable
private fun VisualOptionTile(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    horizontal: Boolean = false,
    summary: String? = null,
    visual: @Composable () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val accent = heroPalette(HeroTone.Accent)
    val well = islandOptionWellColor()
    val weights = animateToggleWeights(selected, label = "visualOptionTile")
    val background = toggleColor(well, accent.container, weights)
    val borderColor = toggleColor(Color.Transparent, colors.primary, weights)
    val titleColor = toggleColor(colors.onSurface, accent.content, weights)

    val tile = modifier
        .squircleClip(OptionTileCornerRadius)
        .squircleBackground(color = background, cornerRadius = OptionTileCornerRadius)
        .squircleBorder(width = 1.5.dp, color = borderColor, cornerRadius = OptionTileCornerRadius)
        .clickable(onClick = onClick)
        .semantics(mergeDescendants = true) {
            role = Role.RadioButton
            this.selected = selected
            if (contentDescription != null) this.contentDescription = contentDescription
        }
    val text: @Composable (TextUnit, TextAlign) -> Unit = { fontSize, align ->
        Text(
            text = label,
            fontSize = fontSize,
            lineHeight = fontSize * 1.2f,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = titleColor,
            textAlign = align,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
    if (horizontal) {
        Row(
            modifier = tile.padding(horizontal = RowTileHorizontalPadding, vertical = RowTileVerticalPadding),
            horizontalArrangement = Arrangement.spacedBy(RowTileSpacing),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            visual()
            if (summary.isNullOrEmpty()) {
                text(MiuixTheme.textStyles.body2.fontSize, TextAlign.Start)
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    text(MiuixTheme.textStyles.body2.fontSize, TextAlign.Start)
                    Text(
                        text = summary,
                        fontSize = OptionTileLabelSize,
                        lineHeight = OptionTileLabelSize * 1.2f,
                        color = colors.onSurfaceVariantSummary,
                        maxLines = OPTION_TILE_SUMMARY_MAX_LINES,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    } else {
        Column(
            modifier = tile.padding(horizontal = OptionTileHorizontalPadding, vertical = OptionTileVerticalPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            visual()
            Spacer(modifier = Modifier.height(6.dp))
            text(OptionTileLabelSize, TextAlign.Center)
        }
    }
}

/** 胶囊形筛选项：选中为主题色实底。 */
@Composable
internal fun OptionChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    val weights = animateToggleWeights(selected, label = "optionChip")
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(toggleColor(colors.surfaceContainer, colors.primary, weights))
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) {
                role = Role.RadioButton
                this.selected = selected
            }
            .padding(horizontal = 14.dp, vertical = 7.dp),
    ) {
        Text(
            text = label,
            fontSize = MiuixTheme.textStyles.body2.fontSize,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = toggleColor(colors.onSurfaceVariantSummary, colors.onPrimary, weights),
        )
    }
}

/**
 * 子页固定在顶栏里（TopAppBar 的 bottomContent）的预览卡：黑色胶囊舞台（文字样式字样预览与歌词动画试播共用）。
 * 给了 [onClick] 时整张卡可点；[hint] 是胶囊正下方的一行小字提示。
 */
@Composable
internal fun IslandPreviewCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    hint: String? = null,
    content: @Composable RowScope.() -> Unit,
) {
    Card(modifier = Modifier.topBarBottomContent()) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                .padding(horizontal = 16.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clip(IslandCapsuleShape)
                    .background(IslandCapsuleColor)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                content = content,
            )
            if (hint != null) {
                Text(
                    text = hint,
                    fontSize = MiuixTheme.textStyles.footnote1.fontSize,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

// ============================================================================
// 超级岛胶囊与示例内容（真机样式）：各处示意图共用，尺寸按岛内单位给出，1 单位约等于 1dp
// ============================================================================

/** 超级岛胶囊本体：纯黑、不描边，靠所在底色分辨。小岛示意图、进度轨道与子页预览胶囊共用。 */
internal val IslandCapsuleColor = Color.Black

/** 超级岛胶囊的形状，只在这里定义：Miuix squircle（平滑曲率），圆角取岛高的一半，两端比正半圆略方。 */
private fun Path.addIslandCapsule(size: Size) = addSquircleRect(size.width, size.height, size.height / 2f)

internal val IslandCapsuleShape: Shape = GenericShape { size, _ -> addIslandCapsule(size) }

private fun islandCapsulePath(bounds: Rect): Path =
    Path().apply { addIslandCapsule(bounds.size) }.also { it.translate(bounds.topLeft) }

/** 示例封面「海上日落」的配色：小岛里的封面、「封面色 / 封面渐变色」色板与轨道、文字样式预览共用。 */
internal object IslandSampleCover {
    /** 天空顶色，也是单一「封面色」。 */
    val Primary = Color(0xFFFF8A5B)
    /** 海面底色。 */
    val Secondary = Color(0xFF2C6CB8)
    /**
     * 「封面渐变色」锚点：复用真实取色通道的 [PerceptualGradient.threeColorAnchors]，
     * 在橙、蓝两端之间生成保持彩度的 OKLCH 中点，避免 sRGB 直接插值发灰发脏。
     */
    val Colors: List<Color> = PerceptualGradient
        .threeColorAnchors(Primary.toArgb(), Secondary.toArgb())
        .map(::Color)

    val SkyHorizon = Color(0xFFFFC27A)
    val Sun = Color(0xFFFFF1C9)
    val SeaHorizon = Color(0xFF3E9BD6)
    val Reflection = Color(0xFFFFE2A8)

    fun brush(bounds: Rect): Brush = Brush.linearGradient(
        Colors,
        start = bounds.bottomLeft,
        end = bounds.topRight,
    )
}

/** 示例封面的圆角与画面分界，按封面边长的比例给出。 */
private const val COVER_CORNER = 0.24f
private const val COVER_HORIZON = 0.62f
private const val COVER_SUN_RADIUS = 0.2f

/** 示例封面图：橙色天空、海平线上半落的太阳、蓝色海面和两道倒影；[circle] 为 true 时裁成圆形。 */
private fun DrawScope.drawSampleCover(
    bounds: Rect,
    circle: Boolean = false,
) {
    val side = bounds.width
    val shape = Path().apply {
        if (circle) {
            addOval(Rect(Offset.Zero, Size(side, side)))
        } else {
            addSquircleRect(side, side, side * COVER_CORNER)
        }
    }
    translate(bounds.left, bounds.top) {
        clipPath(shape) {
            drawSampleCoverContent(side)
        }
    }
}

/** 小岛封面：有当前播放的封面时画它（居中裁成正方形），否则画示例封面。 */
private fun DrawScope.drawIslandCover(
    bounds: Rect,
    image: ImageBitmap?,
    circle: Boolean = false,
) {
    if (image == null) {
        drawSampleCover(bounds, circle)
        return
    }
    val side = bounds.width
    val shape = Path().apply {
        if (circle) {
            addOval(Rect(Offset.Zero, Size(side, side)))
        } else {
            addSquircleRect(side, side, side * COVER_CORNER)
        }
    }
    translate(bounds.left, bounds.top) {
        clipPath(shape) {
            drawLiveCoverContent(image, side)
        }
    }
}

/** 当前播放的封面铺满边长为 [side] 的正方形，长边居中裁掉。 */
private fun DrawScope.drawLiveCoverContent(image: ImageBitmap, side: Float) {
    val crop = minOf(image.width, image.height).coerceAtLeast(1)
    val px = side.roundToInt().coerceAtLeast(1)
    drawImage(
        image = image,
        srcOffset = IntOffset((image.width - crop) / 2, (image.height - crop) / 2),
        srcSize = IntSize(crop, crop),
        dstSize = IntSize(px, px),
        filterQuality = FilterQuality.Medium,
    )
}

internal fun DrawScope.drawSampleCoverContent(side: Float) {
    val horizon = side * COVER_HORIZON
    drawRect(
        brush = Brush.verticalGradient(
            listOf(IslandSampleCover.Primary, IslandSampleCover.SkyHorizon),
            startY = 0f,
            endY = horizon,
        ),
        size = Size(side, horizon),
    )
    drawCircle(IslandSampleCover.Sun, side * COVER_SUN_RADIUS, Offset(side * 0.5f, horizon))
    drawRect(
        brush = Brush.verticalGradient(
            listOf(IslandSampleCover.SeaHorizon, IslandSampleCover.Secondary),
            startY = horizon,
            endY = side,
        ),
        topLeft = Offset(0f, horizon),
        size = Size(side, side - horizon),
    )
    drawReflection(side, left = 0.38f, top = 0.70f, width = 0.24f, height = 0.035f, alpha = 0.75f)
    drawReflection(side, left = 0.42f, top = 0.80f, width = 0.16f, height = 0.03f, alpha = 0.5f)
}

private fun DrawScope.drawReflection(side: Float, left: Float, top: Float, width: Float, height: Float, alpha: Float) {
    drawRoundRect(
        color = IslandSampleCover.Reflection.copy(alpha = alpha),
        topLeft = Offset(side * left, side * top),
        size = Size(side * width, side * height),
        cornerRadius = CornerRadius(side * height / 2f),
    )
}

internal const val ISLAND_WIDTH = 100f
/** 「下一句位置」两格：从原 120f 收窄，按左右较长侧加对称边距得出。 */
internal const val NEXT_LINE_ISLAND_WIDTH = 104f
internal const val ISLAND_HEIGHT = 26f
/** 系统短岛、前奏与间奏前两格、无歌词「歌曲信息」共用同一短岛长度。 */
internal const val COMPACT_ISLAND_WIDTH = 70f
private const val ISLAND_COVER_SIZE = 14f
/** 封面与胶囊左端同心：左边距等于上下边距；右侧文本与组件的终点也用同一边距保持对称。 */
private const val ISLAND_COVER_LEFT = (ISLAND_HEIGHT - ISLAND_COVER_SIZE) / 2f
private const val TEXT_EDGE_INSET = ISLAND_COVER_LEFT
private const val COVER_TEXT_GAP = 2.5f
private const val PUNCH_HOLE_RADIUS = ISLAND_HEIGHT * 0.2f
private val PunchHoleColor = Color(0xFF1B1B1B)
/** 封面右侧文字起点、右端终点留白，以及文字与挖孔的最小间距。 */
private const val TEXT_START_AFTER_COVER = ISLAND_COVER_LEFT + ISLAND_COVER_SIZE + COVER_TEXT_GAP
private const val TEXT_HOLE_GAP = 0.8f
/** 挖孔右侧文字与挖孔的间距；全岛长句在挖孔左侧收尾时用同样的间距，两边对称。 */
private const val TEXT_AFTER_HOLE_GAP = 2.4f
private const val LYRIC_TEXT_SIZE = 6.4f
/** 单行文字与两行文字的基线（岛内单位）。 */
private const val SINGLE_BASELINE = 15.4f
private const val UPPER_BASELINE = 11.5f
private const val LOWER_BASELINE = 19.5f
private const val DIMMED_ALPHA = 0.6f
/** 当前句里还没唱到的部分。 */
private const val UNSUNG_ALPHA = 0.45f
/** 全岛长句：进度停在挖孔右边这么远处；右端这么宽的一段渐隐。 */
private const val FULL_ISLAND_PROGRESS_AFTER_HOLE = 8f
private const val FULL_ISLAND_FADE_WIDTH = 12f
/** 对半分离的两半：外侧裁断处这么宽的一段渐隐；右半句往左多移一点，做出正在滚出挖孔的样子。 */
private const val SPLIT_FADE_WIDTH = 9f
/**
 * 歌词放不下时：字号不变，在裁断那一端渐隐。真机歌词是定字号的滚动文字（LyricLineView 横向渐隐边），
 * 静止时就是裁断加渐隐；宽度与对半分离一致。
 */
private const val TEXT_CUT_FADE_WIDTH = SPLIT_FADE_WIDTH
/** 「右侧」下一句跟在当前句后面的间距：与真机 SpaceGateRightPreviewGeometry 同一算法（字号的 0.65 倍，最多右半边的 15%）。 */
private const val RIGHT_PREVIEW_GAP_PER_SIZE = 0.65f
private const val RIGHT_PREVIEW_GAP_MAX_FRACTION = 0.15f
/** 「右侧」长句滚到末尾时，句末停在左槽的这个位置（真机 SpaceGateRightPreviewGeometry.anchor）。 */
private const val RIGHT_PREVIEW_ANCHOR_FRACTION = 0.85f
private const val SPLIT_RIGHT_SCROLL_OFFSET = 8f
private const val WORD_SYNC_MID_FRACTION = 0.5f
private const val DOT_RADIUS = 2f
private const val DOT_PITCH = 6f
private val CountdownDotAlphas = floatArrayOf(1f, 0.55f, 0.28f)
private val DOTS_TOTAL_WIDTH = (CountdownDotAlphas.size - 1) * DOT_PITCH + DOT_RADIUS * 2f
private const val INTERLUDE_ITEMS_GAP = 4f
private val RhythmBarHeights = floatArrayOf(5f, 9f, 6f, 11f, 7f)
private const val RHYTHM_BAR_WIDTH = 1.8f
private const val RHYTHM_BAR_PITCH = 3f
private val RHYTHM_TOTAL_WIDTH = (RhythmBarHeights.size - 1) * RHYTHM_BAR_PITCH + RHYTHM_BAR_WIDTH

/** 各组小岛示意图胶囊长度常量（以挖孔为中心左右对称，右侧内容末端留出 [TEXT_EDGE_INSET]）。 */
internal const val LYRIC_MODE_ISLAND_WIDTH = ISLAND_WIDTH
internal val INTERLUDE_BOTH_ISLAND_WIDTH =
    (PUNCH_HOLE_RADIUS + TEXT_AFTER_HOLE_GAP + DOTS_TOTAL_WIDTH + INTERLUDE_ITEMS_GAP + RHYTHM_TOTAL_WIDTH + TEXT_EDGE_INSET) * 2f
internal const val PURE_MUSIC_WIDE_ISLAND_WIDTH = ISLAND_WIDTH
internal const val NEXT_SONG_ISLAND_WIDTH = ISLAND_WIDTH

internal data class HeadFittingKey(
    val text: String,
    val maxWidthBits: Int,
    val sizeBits: Int,
    val unitBits: Int,
    val densityBits: Int,
    val fontScaleBits: Int,
)

internal class HeadFittingCache(maxSize: Int = 32) {
    private val cache = LruCache<HeadFittingKey, String>(maxSize)
    var hits: Int = 0
        private set
    var misses: Int = 0
        private set

    fun getOrCompute(key: HeadFittingKey, compute: () -> String): String {
        cache.get(key)?.let {
            hits++
            return it
        }
        misses++
        val result = compute()
        cache.put(key, result)
        return result
    }
}

/** 二分查找 [text] 在词间或字间能放进 [maxWidth] 的最长前缀结束下标，至少返回 1（空串返回 0）。 */
internal fun findHeadFittingCut(
    text: String,
    maxWidth: Float,
    measurePrefixWidth: (Int) -> Float,
): Int {
    if (text.isEmpty()) return 0
    var spaceCount = 0
    for (i in 0 until text.length) {
        if (text[i] == ' ') spaceCount++
    }
    if (spaceCount > 0) {
        val breaks = IntArray(spaceCount)
        var k = 0
        for (i in 0 until text.length) {
            if (text[i] == ' ') breaks[k++] = i
        }
        var low = 0
        var high = spaceCount - 1
        var best = -1
        while (low <= high) {
            val mid = (low + high) ushr 1
            val cut = breaks[mid]
            if (measurePrefixWidth(cut) <= maxWidth) {
                best = cut
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return if (best >= 0) best else 1
    }
    if (text.length <= 1) return 1
    var low = 1
    var high = text.length - 1
    var best = -1
    while (low <= high) {
        val mid = (low + high) ushr 1
        if (measurePrefixWidth(mid) <= maxWidth) {
            best = mid
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    return if (best >= 0) best else 1
}

/** 一座小岛的绘制范围；坐标与尺寸都用岛内单位。 */
private class MiniIsland(
    private val scope: DrawScope,
    private val measurer: TextMeasurer,
    val width: Float,
    private val liveCover: ImageBitmap?,
    secondLineRatio: Float,
    private val headFittingCache: HeadFittingCache? = null,
) {
    /** 第二行文字字号：与真机相同，是主句字号乘「多行模式下文字大小比例」。 */
    val secondSize = LYRIC_TEXT_SIZE * secondLineRatio
    private val unit = scope.size.height / ISLAND_HEIGHT
    private var left = 0f
    private var shownWidth = width

    val center: Float get() = width / 2f
    private val holeLeft: Float get() = center - PUNCH_HOLE_RADIUS - TEXT_HOLE_GAP
    private val holeRight: Float get() = center + PUNCH_HOLE_RADIUS
    private val capsuleRight: Float get() = left + shownWidth
    /** 挖孔右侧文字起点。 */
    val rightStart: Float get() = holeRight + TEXT_AFTER_HOLE_GAP
    val rightEnd: Float get() = capsuleRight - TEXT_EDGE_INSET

    /** 纯黑胶囊与挖孔；[capsuleWidth] 小于画布时居中。 */
    fun capsule(capsuleWidth: Float = width) {
        shownWidth = capsuleWidth
        left = (width - capsuleWidth) / 2f
        scope.drawPath(
            islandCapsulePath(Rect(Offset(left * unit, 0f), Size(capsuleWidth * unit, ISLAND_HEIGHT * unit))),
            IslandCapsuleColor,
        )
        scope.drawCircle(PunchHoleColor, PUNCH_HOLE_RADIUS * unit, Offset(center * unit, ISLAND_HEIGHT / 2f * unit))
    }

    /** 封面位：有当前播放的封面时画它，否则画示例封面。 */
    fun cover() {
        scope.drawIslandCover(
            Rect(
                Offset((left + ISLAND_COVER_LEFT) * unit, ISLAND_COVER_LEFT * unit),
                Size(ISLAND_COVER_SIZE * unit, ISLAND_COVER_SIZE * unit),
            ),
            liveCover,
        )
    }

    /** 挖孔左侧、封面右边的文字；[againstHole] 时贴着挖孔排，用于一句跨过挖孔。 */
    fun leftText(
        text: String,
        baseline: Float = SINGLE_BASELINE,
        size: Float = LYRIC_TEXT_SIZE,
        alpha: Float = 1f,
        weight: FontWeight = FontWeight.Medium,
        againstHole: Boolean = false,
        fixedSize: Boolean = false,
    ) {
        val start = left + TEXT_START_AFTER_COVER
        text(text, start, holeLeft - start, baseline, size, alpha, weight, alignEnd = againstHole, fixedSize = fixedSize)
    }

    fun rightText(
        text: String,
        baseline: Float = SINGLE_BASELINE,
        size: Float = LYRIC_TEXT_SIZE,
        alpha: Float = 1f,
        weight: FontWeight = FontWeight.Medium,
        progressFraction: Float? = null,
        fixedSize: Boolean = false,
    ) = text(
        text, rightStart, rightEnd - rightStart, baseline, size, alpha, weight,
        alignEnd = false, progressFraction = progressFraction, fixedSize = fixedSize,
    )

    /**
     * 放得下时完整显示。放不下时：[fixedSize]（正在播放的歌词、歌名、歌手）与真机一样字号不变，
     * 裁在 [start]..[start]+[maxWidth] 里，裁断那一端渐隐（靠挖孔排的裁左端，其余裁右端）；
     * 示例文字本就写成放得下的短句，仍按比例缩小字号放下。
     */
    private fun text(
        text: String,
        start: Float,
        maxWidth: Float,
        baseline: Float,
        size: Float,
        alpha: Float,
        weight: FontWeight,
        alignEnd: Boolean,
        progressFraction: Float? = null,
        fixedSize: Boolean = false,
    ) {
        val fitted = if (fixedSize) size else fittingSize(text, maxWidth, size, weight)
        val layout = measureLine(text, fitted, alpha, weight)
        val textWidth = layout.size.width / unit
        val end = start + maxWidth
        val x = if (alignEnd) end - textWidth else start
        val draw: DrawScope.() -> Unit = {
            if (progressFraction != null) {
                val shownLeft = maxOf(x, start)
                val shownRight = minOf(x + textWidth, end)
                drawWordSynced(text, x, baseline, shownLeft + (shownRight - shownLeft) * progressFraction, fitted, weight)
            } else {
                drawLine(layout, x, baseline)
            }
        }
        if (textWidth <= maxWidth || !fixedSize) {
            scope.draw()
        } else {
            fadedAt(
                start,
                end,
                leftFade = if (alignEnd) TEXT_CUT_FADE_WIDTH else 0f,
                rightFade = if (alignEnd) 0f else TEXT_CUT_FADE_WIDTH,
                draw = draw,
            )
        }
    }

    /**
     * 一行连续的文字带，排法与全岛滚动相同、字号固定：放得进挖孔左侧时靠左排完；放不下时前半段贴着挖孔收尾，
     * 其余绕过挖孔接着排，超出右端时裁断并渐隐。
     */
    fun stripLine(
        text: String,
        baseline: Float,
        size: Float = LYRIC_TEXT_SIZE,
        alpha: Float = 1f,
    ) = with(scope) {
        val start = left + TEXT_START_AFTER_COVER
        val headEnd = this@MiniIsland.center - PUNCH_HOLE_RADIUS - TEXT_AFTER_HOLE_GAP
        val (head, tail) = if (widthOf(text, size) <= headEnd - start) {
            text to ""
        } else {
            headFitting(text, headEnd - start, size).let { it to text.substring(it.length).trimStart() }
        }
        val headLayout = measureLine(head, size, alpha)
        val headWidth = headLayout.size.width / unit
        // 整句在挖孔左侧放得下时靠左排；跨过挖孔时前半段贴着挖孔收尾，和右侧连成一条文字带。
        drawLine(headLayout, if (tail.isEmpty()) start else headEnd - headWidth, baseline)
        if (tail.isEmpty()) return@with
        val tailOverflows = rightStart + widthOf(tail, size) > rightEnd
        fadedAt(rightStart, rightEnd, rightFade = if (tailOverflows) TEXT_CUT_FADE_WIDTH else 0f) {
            drawLine(measureLine(tail, size, alpha), rightStart, baseline)
        }
    }

    /**
     * 「右侧」：下一句跟在当前句后面，与真机 SpaceGateRightPreviewGeometry 一致。当前句在挖孔左侧放得下时靠左排，
     * 下一句起点取「当前句末端 + 间距」与「挖孔右侧 + 间距」中较靠右的一个；放不下时当前句会滚到末尾停在左侧
     * 85% 处（真机 anchor），这里冻结在这一帧：当前句末尾停在那里、开头在封面一侧裁断渐隐，下一句从挖孔右侧开始。
     * 下一句超出右端时裁断并渐隐。字号都固定。
     */
    fun currentWithNextOnRight(current: String, next: String) = with(scope) {
        val start = left + TEXT_START_AFTER_COVER
        val slot = holeLeft - start
        val currentLayout = measureLine(current, LYRIC_TEXT_SIZE, 1f)
        val currentWidth = currentLayout.size.width / unit
        val gap = minOf(LYRIC_TEXT_SIZE * RIGHT_PREVIEW_GAP_PER_SIZE, (rightEnd - holeRight) * RIGHT_PREVIEW_GAP_MAX_FRACTION)
        val nextStart = if (currentWidth <= slot) {
            drawLine(currentLayout, start, SINGLE_BASELINE)
            maxOf(start + currentWidth + gap, holeRight + gap)
        } else {
            val anchor = start + slot * RIGHT_PREVIEW_ANCHOR_FRACTION
            fadedAt(start, holeLeft, leftFade = TEXT_CUT_FADE_WIDTH) {
                drawLine(currentLayout, anchor - currentWidth, SINGLE_BASELINE)
            }
            holeRight + gap
        }
        val nextOverflows = nextStart + widthOf(next, LYRIC_TEXT_SIZE) > rightEnd
        fadedAt(holeRight, rightEnd, rightFade = if (nextOverflows) TEXT_CUT_FADE_WIDTH else 0f) {
            drawLine(measureLine(next, LYRIC_TEXT_SIZE, DIMMED_ALPHA), nextStart, SINGLE_BASELINE)
        }
    }

    /**
     * 全岛滚动：整句是一条连续的文字带，从封面右边开始，绕过挖孔接着排到右端，在右端裁断并渐隐
     * （还在往后滚）；已唱到挖孔右边一点。
     */
    fun continuousLyric(text: String) = with(scope) {
        val start = left + TEXT_START_AFTER_COVER
        // with(scope) 里的 center 是画布中心点，这里要的是挖孔的横坐标。
        val headEnd = this@MiniIsland.center - PUNCH_HOLE_RADIUS - TEXT_AFTER_HOLE_GAP
        val head = headFitting(text, headEnd - start)
        val tail = text.substring(head.length).trimStart()
        // 前半段贴着挖孔收尾，让这条文字带在挖孔两侧连得上。
        val headLayout = measureLine(head, LYRIC_TEXT_SIZE, 1f)
        drawLine(headLayout, headEnd - headLayout.size.width / unit, SINGLE_BASELINE)
        val progress = rightStart + FULL_ISLAND_PROGRESS_AFTER_HOLE
        fadedAt(rightStart, rightEnd, rightFade = FULL_ISLAND_FADE_WIDTH) {
            drawWordSynced(tail, rightStart, SINGLE_BASELINE, progress)
        }
    }

    /**
     * 对半分离：当前句拆成两半，各自独立显示在挖孔两侧。左半句靠右贴着挖孔收尾，放不下时从左边裁掉并渐隐，
     * 不碰封面；右半句放不下时整体向左偏移以表现滚动状态，开头在挖孔右侧被裁掉并渐隐，结尾在右端裁掉并渐隐；
     * 放得下的一半完整显示。已唱进度停在右半句中间。
     */
    fun separatedLyric(first: String, second: String) {
        val start = left + TEXT_START_AFTER_COVER
        val tailStart = holeRight + TEXT_HOLE_GAP
        // 放得下的一半（正在播放的短句）完整显示，不裁不渐隐、不偏移。
        val firstOverflows = widthOf(first, LYRIC_TEXT_SIZE) > holeLeft - start
        val secondOverflows = widthOf(second, LYRIC_TEXT_SIZE) > rightEnd - tailStart
        fadedAt(start, holeLeft, leftFade = if (firstOverflows) SPLIT_FADE_WIDTH else 0f) {
            val layout = measureLine(first, LYRIC_TEXT_SIZE, 1f)
            drawLine(layout, holeLeft - layout.size.width / unit, SINGLE_BASELINE)
        }
        val tailFade = if (secondOverflows) SPLIT_FADE_WIDTH else 0f
        fadedAt(tailStart, rightEnd, leftFade = tailFade, rightFade = tailFade) {
            drawWordSynced(
                text = second,
                start = tailStart - if (secondOverflows) SPLIT_RIGHT_SCROLL_OFFSET else 0f,
                baseline = SINGLE_BASELINE,
                progressX = (tailStart + rightEnd) * WORD_SYNC_MID_FRACTION,
            )
        }
    }

    /** 逐字进度：已唱 [progressX] 之前全白，之后用与全岛滚动一致的 [UNSUNG_ALPHA]。 */
    private fun DrawScope.drawWordSynced(
        text: String,
        start: Float,
        baseline: Float,
        progressX: Float,
        size: Float = LYRIC_TEXT_SIZE,
        weight: FontWeight = FontWeight.Medium,
    ) {
        val boundary = progressX * unit
        clipRect(right = boundary) {
            drawLine(measureLine(text, size, 1f, weight), start, baseline)
        }
        clipRect(left = boundary) {
            drawLine(measureLine(text, size, UNSUNG_ALPHA, weight), start, baseline)
        }
    }

    /** 把 [draw] 限制在 [from]..[to] 里，按需在左端 [leftFade] 和右端 [rightFade] 渐隐。 */
    private fun fadedAt(
        from: Float,
        to: Float,
        leftFade: Float = 0f,
        rightFade: Float = 0f,
        draw: DrawScope.() -> Unit,
    ) = with(scope) {
        val span = to - from
        val area = Rect(from * unit, 0f, to * unit, ISLAND_HEIGHT * unit)
        val stops = buildList {
            if (leftFade > 0f) {
                add(0f to Color.Transparent)
                add((leftFade / span).coerceIn(0f, 1f) to Color.Black)
            } else {
                add(0f to Color.Black)
            }
            if (rightFade > 0f) {
                add((1f - rightFade / span).coerceIn(0f, 1f) to Color.Black)
                add(1f to Color.Transparent)
            } else {
                add(1f to Color.Black)
            }
        }
        drawIntoCanvas { canvas ->
            canvas.saveLayer(area, Paint())
            clipRect(left = area.left, right = area.right) { draw() }
            drawRect(
                brush = Brush.horizontalGradient(
                    *stops.toTypedArray(),
                    startX = area.left,
                    endX = area.right,
                ),
                topLeft = area.topLeft,
                size = area.size,
                blendMode = BlendMode.DstIn,
            )
            canvas.restore()
        }
    }

    /** [text] 开头在 [maxWidth] 里放得下的最长一段，按文本与绘制尺寸缓存避免重绘重复测量。 */
    private fun headFitting(text: String, maxWidth: Float, size: Float = LYRIC_TEXT_SIZE): String {
        if (text.isEmpty()) return ""
        val compute = {
            val cut = findHeadFittingCut(text, maxWidth) { prefixLength ->
                widthOf(text.substring(0, prefixLength), size)
            }
            text.substring(0, cut)
        }
        val cache = headFittingCache ?: return compute()
        val key = HeadFittingKey(
            text = text,
            maxWidthBits = maxWidth.toRawBits(),
            sizeBits = size.toRawBits(),
            unitBits = unit.toRawBits(),
            densityBits = scope.density.toRawBits(),
            fontScaleBits = scope.fontScale.toRawBits(),
        )
        return cache.getOrCompute(key, compute)
    }

    private fun measureLine(
        text: String,
        size: Float,
        alpha: Float,
        weight: FontWeight = FontWeight.Medium,
    ): TextLayoutResult = with(scope) {
        measurer.measure(
            text = text,
            style = TextStyle(color = Color.White.copy(alpha = alpha), fontSize = (size * unit).toSp(), fontWeight = weight),
            maxLines = 1,
            softWrap = false,
        )
    }

    /** [text] 以 [size] 排出来的宽度（岛内单位）。 */
    private fun widthOf(text: String, size: Float, weight: FontWeight = FontWeight.Medium): Float =
        measureLine(text, size, 1f, weight).size.width / unit

    /** 放得进 [maxWidth] 的字号，最大 [size]。 */
    private fun fittingSize(text: String, maxWidth: Float, size: Float, weight: FontWeight = FontWeight.Medium): Float {
        val width = widthOf(text, size, weight)
        return if (width > maxWidth) size * maxWidth / width * 0.98f else size
    }

    private fun DrawScope.drawLine(layout: TextLayoutResult, start: Float, baseline: Float) {
        drawText(layout, topLeft = Offset(start * unit, baseline * unit - layout.firstBaseline))
    }

    /** 白色细竖条律动，从 [start] 起。 */
    fun rhythm(start: Float) {
        RhythmBarHeights.forEachIndexed { index, height ->
            scope.drawRoundRect(
                color = Color.White,
                topLeft = Offset((start + index * RHYTHM_BAR_PITCH) * unit, (ISLAND_HEIGHT - height) / 2f * unit),
                size = Size(RHYTHM_BAR_WIDTH * unit, height * unit),
                cornerRadius = CornerRadius(RHYTHM_BAR_WIDTH / 2f * unit),
            )
        }
    }

    /** 挖孔右侧到胶囊右端之间居中放置长度为 [contentWidth] 的组件时的起点横坐标。 */
    private fun centeredRightStart(contentWidth: Float): Float =
        (holeRight + capsuleRight - contentWidth) / 2f

    /** 把律动条放在挖孔右侧到胶囊右端的正中间。 */
    fun rhythmCentered() {
        rhythm(centeredRightStart(RHYTHM_TOTAL_WIDTH))
    }

    /** 倒计时三圆点，从 [start] 起。 */
    fun countdownDots(start: Float) {
        CountdownDotAlphas.forEachIndexed { index, alpha ->
            scope.drawCircle(
                Color.White.copy(alpha = alpha),
                DOT_RADIUS * unit,
                Offset((start + DOT_RADIUS + index * DOT_PITCH) * unit, ISLAND_HEIGHT / 2f * unit),
            )
        }
    }

    /** 把倒计时三圆点放在挖孔右侧到胶囊右端的正中间。 */
    fun countdownDotsCentered() {
        countdownDots(centeredRightStart(DOTS_TOTAL_WIDTH))
    }
}

/** 小岛示意图画布：随选项块宽度缩放，最宽不超过 [width] dp。 */
@Composable
private fun MiniIslandCanvas(
    modifier: Modifier,
    width: Float = ISLAND_WIDTH,
    draw: MiniIsland.() -> Unit,
) {
    val measurer = rememberTextMeasurer()
    val headFittingCache = remember(measurer) { HeadFittingCache() }
    val liveCover = LocalIslandLiveTrackInfo.current?.cover
    val secondLineRatio = LocalIslandSecondLineRatio.current
    Canvas(
        modifier = modifier
            .padding(horizontal = 2.dp)
            .widthIn(max = width.dp)
            .fillMaxWidth()
            .aspectRatio(width / ISLAND_HEIGHT),
    ) {
        MiniIsland(this, measurer, width, liveCover, secondLineRatio, headFittingCache).draw()
    }
}

// ============================================================================
// 「布局」：3 种歌词模式
// ============================================================================

@Composable
internal fun LyricModeSchematic(
    mode: Int,
    modifier: Modifier = Modifier,
) {
    val liveLyrics = LocalIslandLiveLyrics.current
    val track = if (mode == RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE) LocalIslandLiveTrackInfo.current else null
    val title = track?.title ?: stringResource(R.string.sample_island_song_title)
    val artist = track?.artist ?: stringResource(R.string.sample_island_song_artist)
    val lyric = liveLyrics?.lyric ?: stringResource(R.string.sample_island_lyric)
    // 示例：全岛用长句画出一条连续的文字带；对半分离的两半都放不下，画出各自裁断渐隐。
    // 正在播放时全岛画当前这句，对半分离把当前这句在挖孔两侧分开。
    val longLyric = liveLyrics?.lyric ?: stringResource(R.string.sample_island_long_lyric)
    val liveSplit = remember(liveLyrics?.lyric) { liveLyrics?.lyric?.let(::splitAcrossHole) }
    val splitLeft = liveSplit?.first ?: stringResource(R.string.sample_island_split_left)
    val splitRight = liveSplit?.second ?: stringResource(R.string.sample_island_split_right)
    MiniIslandCanvas(modifier, LYRIC_MODE_ISLAND_WIDTH) {
        capsule(LYRIC_MODE_ISLAND_WIDTH)
        cover()
        when (mode) {
            RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE -> {
                leftText(title, UPPER_BASELINE, weight = FontWeight.SemiBold, fixedSize = track != null)
                leftText(artist, LOWER_BASELINE, secondSize, DIMMED_ALPHA, fixedSize = track != null)
                rightText(lyric, progressFraction = WORD_SYNC_MID_FRACTION, fixedSize = liveLyrics != null)
            }
            RootConstants.HOOK_LYRIC_MODE_FULL_ISLAND -> continuousLyric(longLyric)
            else -> separatedLyric(splitLeft, splitRight)
        }
    }
}

// ============================================================================
// 「组件」：音频封面 5 格形状小图
// ============================================================================

/** 封面样式图形的绘制尺寸；图形坐标按 24 单位格子给出，旋转与真机同为 20 秒一圈。 */
private val CoverStyleGlyphSize = 38.dp
private val GradientCoverGlyphWidth = 44.dp
private val GradientCoverHeight = 24.dp
private const val SHAPE_INSET = 4.4f
private const val SHAPE_SIDE = 15.2f
private const val ROTATING_COVER_DURATION_MS = 20_000

/**
 * 封面样式图形：默认/圆形/旋转圆形用小岛同款封面，渐变封面还原真机左圆角贴边并向右扩散透明渐隐（无黑底）。
 * 正在播放时：封面画当前这首的封面，应用图标画当前播放器的图标，应用 logo 画岛上此刻会用的 logo
 *（取不到单色 logo 时岛上显示彩色应用图标，这里也一样）。
 * 没在播放时：封面画示例封面，应用图标画主题色浅底圆角方块加实心音符，应用 logo 只画不带底的单色音符。
 */
@Composable
internal fun CoverStyleGlyph(
    style: Int,
    modifier: Modifier = Modifier,
) {
    val color = MiuixTheme.colorScheme.primary
    val note = remember { PathParser().parsePathString(MUSIC_NOTE_PATH).toPath() }
    val live = LocalIslandLiveTrackInfo.current
    val liveCover = live?.cover
    if (style == RootConstants.ISLAND_ALBUM_COVER_STYLE_ROTATING_CIRCLE) {
        val transition = rememberInfiniteTransition(label = "coverStyleRotation")
        val rotationDegrees = transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = ROTATING_COVER_DURATION_MS, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "coverStyleRotationDegrees",
        )
        // 在 graphicsLayer 阶段读动画值，静态圆形只录制一次、每帧只更新图层旋转矩阵，零重组零重绘。
        Canvas(
            modifier = modifier
                .size(CoverStyleGlyphSize)
                .graphicsLayer { rotationZ = rotationDegrees.value },
        ) {
            val u = size.minDimension / 24f
            val squareBounds = Rect(Offset(SHAPE_INSET * u, SHAPE_INSET * u), Size(SHAPE_SIDE * u, SHAPE_SIDE * u))
            drawIslandCover(squareBounds, liveCover, circle = true)
        }
        return
    }
    if (style == RootConstants.ISLAND_ALBUM_COVER_STYLE_GRADIENT) {
        val density = LocalDensity.current
        val widthPx = with(density) { GradientCoverGlyphWidth.roundToPx() }.coerceAtLeast(1)
        val heightPx = with(density) { GradientCoverHeight.roundToPx() }.coerceAtLeast(1)
        val extensionBitmap = remember(widthPx, heightPx, live?.cover) {
            val edgeColumn = live?.cover?.let { live.coverEdgeColumn(heightPx) } ?: sampleCoverEdgeColumn(heightPx)
            buildGradientCoverExtensionBitmap(widthPx, heightPx, edgeColumn)
        }
        Canvas(modifier = modifier.size(width = GradientCoverGlyphWidth, height = CoverStyleGlyphSize)) {
            val coverHeight = GradientCoverHeight.toPx()
            val coverTop = (size.height - coverHeight) / 2f
            drawGradientIslandCover(
                bounds = Rect(Offset(0f, coverTop), Size(size.width, coverHeight)),
                extensionBitmap = extensionBitmap,
                liveCover = liveCover,
            )
        }
        return
    }
    Canvas(modifier = modifier.size(CoverStyleGlyphSize)) {
        val u = size.minDimension / 24f
        val squareBounds = Rect(Offset(SHAPE_INSET * u, SHAPE_INSET * u), Size(SHAPE_SIDE * u, SHAPE_SIDE * u))
        val appIcon = live?.appIcon
        when (style) {
            RootConstants.ISLAND_ALBUM_COVER_STYLE_CIRCLE -> drawIslandCover(squareBounds, liveCover, circle = true)
            RootConstants.ISLAND_ALBUM_COVER_STYLE_APP_ICON -> when {
                appIcon != null -> drawFitted(appIcon, squareBounds, tint = null)
                else -> drawAppIcon(color, note, u)
            }
            RootConstants.ISLAND_ALBUM_COVER_STYLE_APP_LOGO -> when {
                live?.logo != null -> drawFitted(live.logo, squareBounds, tint = color.takeUnless { live.logoColorful })
                appIcon != null -> drawFitted(appIcon, squareBounds, tint = null)
                else -> drawAppLogo(color, note, u)
            }
            else -> drawIslandCover(squareBounds, liveCover)
        }
    }
}

/** 横排选项块里的封面样式小图：各样式占同宽的位，名称因此左对齐；小图本身大小不变，只压低占位高度。 */
@Composable
internal fun CoverStyleRowGlyph(style: Int) {
    Box(
        modifier = Modifier.size(width = GradientCoverGlyphWidth, height = CoverStyleRowSlotHeight),
        contentAlignment = Alignment.Center,
    ) {
        CoverStyleGlyph(style, Modifier.wrapContentSize(unbounded = true))
    }
}

/** 横排时小图的占位高度：图形实际画在 38dp 画布中间约 24dp 的区域，上下留白不占行高。 */
private val CoverStyleRowSlotHeight = 28.dp

/**
 * 渐变封面的真机缩略图（无黑底）：示例封面左端对齐胶囊圆角、上下平直，
 * 右缘色彩向外垂直扩散并经平滑曲线直接渐隐为透明。
 */
private fun DrawScope.drawGradientIslandCover(
    bounds: Rect,
    extensionBitmap: ImageBitmap,
    liveCover: ImageBitmap?,
) {
    val side = bounds.height
    val leftRoundedShape = islandCapsulePath(
        Rect(bounds.topLeft, Size(bounds.width + side, side)),
    )
    clipRect(bounds.left, bounds.top, bounds.right, bounds.bottom) {
        clipPath(leftRoundedShape) {
            drawImage(
                image = extensionBitmap,
                dstOffset = IntOffset(bounds.left.roundToInt(), bounds.top.roundToInt()),
                dstSize = IntSize(bounds.width.roundToInt(), bounds.height.roundToInt()),
            )
            val coverFadeStart = bounds.left + side * 0.78f
            val coverRight = bounds.left + side
            val coverBounds = Rect(bounds.topLeft, Size(side, side))
            val layerBounds = coverBounds.inflate(1f)
            drawIntoCanvas { canvas ->
                canvas.saveLayer(layerBounds, Paint())
                translate(bounds.left, bounds.top) {
                    if (liveCover != null) drawLiveCoverContent(liveCover, side) else drawSampleCoverContent(side)
                }
                drawRect(
                    brush = Brush.horizontalGradient(
                        listOf(Color.Black, Color.Transparent),
                        startX = coverFadeStart,
                        endX = coverRight,
                    ),
                    topLeft = layerBounds.topLeft,
                    size = layerBounds.size,
                    blendMode = BlendMode.DstIn,
                )
                canvas.restore()
            }
        }
    }
}

/**
 * 预生成「渐变封面」的边缘扩散过渡位图：复用真实大岛封面的高斯扩散 [IslandCoverEdgeDiffusion]
 *（最大扩散半径按高度 0.26 比例，与 `IslandGradientCoverLayout` 一致）与 `smootherStep` 溶解曲线。
 */
/** 示例封面最右一列的颜色：天空与海面两段竖直渐变。 */
private fun sampleCoverEdgeColumn(heightPx: Int): IntArray {
    val side = heightPx.toFloat()
    val horizon = side * COVER_HORIZON
    return IntArray(heightPx) { py ->
        val y = py + 0.5f
        val color = if (y < horizon) {
            lerp(IslandSampleCover.Primary, IslandSampleCover.SkyHorizon, (y / horizon).coerceIn(0f, 1f))
        } else {
            val seaSpan = (side - horizon).coerceAtLeast(1f)
            lerp(IslandSampleCover.SeaHorizon, IslandSampleCover.Secondary, ((y - horizon) / seaSpan).coerceIn(0f, 1f))
        }
        color.toArgb()
    }
}

private fun buildGradientCoverExtensionBitmap(widthPx: Int, heightPx: Int, edgeColumn: IntArray): ImageBitmap {
    val side = heightPx.toFloat()
    val edgeDiffusion = IslandCoverEdgeDiffusion(edgeColumn)
    val pixels = IntArray(widthPx * heightPx)
    val overlapStart = side * 0.76f
    val fadeEnd = widthPx.toFloat().coerceAtLeast(side + 1f)
    val startPx = overlapStart.toInt().coerceIn(0, widthPx)
    val endPx = kotlin.math.ceil(fadeEnd).toInt().coerceIn(startPx, widthPx)
    for (px in startPx until endPx) {
        val x = px + 0.5f
        val (radius, alpha) = if (x <= side) {
            val t = ((x - overlapStart) / (side - overlapStart).coerceAtLeast(1f)).coerceIn(0f, 1f)
            gradientSmootherStep(t) * side * 0.08f to 1f
        } else {
            val progress = ((x - side) / (fadeEnd - side).coerceAtLeast(1f)).coerceIn(0f, 1f)
            val smooth = gradientSmootherStep(progress)
            side * (0.08f + 0.18f * smooth) to (1f - smooth)
        }
        val alphaByte = (255f * alpha).roundToInt().coerceIn(0, 255)
        if (alphaByte == 0) continue
        edgeDiffusion.prepareRadius(radius)
        for (py in 0 until heightPx) {
            val diffused = edgeDiffusion.colorAt(py)
            pixels[py * widthPx + px] = (diffused and 0x00FFFFFF) or (alphaByte shl 24)
        }
    }
    return createBitmap(widthPx, heightPx).apply {
        setPixels(pixels, 0, widthPx, 0, 0, widthPx, heightPx)
    }.asImageBitmap()
}

private fun gradientSmootherStep(progress: Float): Float {
    val t = progress.coerceIn(0f, 1f)
    return t * t * t * (t * (t * 6f - 15f) + 10f)
}

/**
 * Material Symbols 圆角实心「music_note」（Google，Apache License 2.0），视口 0 -960 960 960。
 * 图形本身以 (480, -480) 为中心、高 720。
 */
private const val MUSIC_NOTE_PATH =
    "M393-120q-63 0-106.5-43.5T243-270q0-63 43.5-106.5T393-420q28 0 50.5 8t39.5 22v-420q0-13 8.5-21.5T513-840" +
        "h174q13 0 21.5 8.5T717-810v75q0 13-8.5 21.5T687-705H543v435q0 63-43.5 106.5T393-120Z"
private const val MUSIC_NOTE_CENTER = 480f
private const val MUSIC_NOTE_HEIGHT = 720f
/** 音符在 24 单位格子里的高度。 */
private const val APP_ICON_NOTE_SIZE = 13f
/** 应用 logo 的音符与示例封面同高（15.2 单位），不带底时看起来与其他样式一样大。 */
private const val APP_LOGO_NOTE_SIZE = 15.2f

/** 当前播放器的图标或 logo：按比例放进 [bounds] 居中；[tint] 不为 null 时整张染成这个颜色（单色 logo）。 */
private fun DrawScope.drawFitted(image: ImageBitmap, bounds: Rect, tint: Color?) {
    val scale = minOf(bounds.width / image.width, bounds.height / image.height)
    val width = (image.width * scale).roundToInt().coerceAtLeast(1)
    val height = (image.height * scale).roundToInt().coerceAtLeast(1)
    drawImage(
        image = image,
        dstOffset = IntOffset(
            (bounds.center.x - width / 2f).roundToInt(),
            (bounds.center.y - height / 2f).roundToInt(),
        ),
        dstSize = IntSize(width, height),
        filterQuality = FilterQuality.Medium,
        colorFilter = tint?.let { ColorFilter.tint(it) },
    )
}

/** 「应用图标」：状态图标家族的双色画法，浅底与实色都取自同一个主题色。 */
private fun DrawScope.drawAppIcon(color: Color, note: Path, u: Float) {
    drawRoundRect(
        color = color.copy(alpha = StatusGlyphDefaults.SoftFillAlpha),
        topLeft = Offset(2.4f * u, 2.4f * u),
        size = Size(19.2f * u, 19.2f * u),
        cornerRadius = CornerRadius(6f * u),
    )
    val scale = APP_ICON_NOTE_SIZE / MUSIC_NOTE_HEIGHT * u
    withTransform({
        translate(12f * u, 12f * u)
        scale(scale, scale, pivot = Offset.Zero)
        translate(-MUSIC_NOTE_CENTER, MUSIC_NOTE_CENTER)
    }) {
        drawPath(note, color)
    }
}

/** 「应用 logo」：去掉应用图标的浅底方块，只留单色音符，对应岛上按歌词颜色染色的提供方 logo。 */
private fun DrawScope.drawAppLogo(color: Color, note: Path, u: Float) {
    val scale = APP_LOGO_NOTE_SIZE / MUSIC_NOTE_HEIGHT * u
    withTransform({
        translate(12f * u, 12f * u)
        scale(scale, scale, pivot = Offset.Zero)
        translate(-MUSIC_NOTE_CENTER, MUSIC_NOTE_CENTER)
    }) {
        drawPath(note, color)
    }
}

// ============================================================================
// 「组件」：边缘光效 6 色板 + 7 种进度轨道胶囊
// ============================================================================

/** 色板绘制尺寸；坐标按 26 单位格子给出，实心色点直径即 26。 */
private val GlowSwatchSize = 26.dp
private const val SWATCH_RADIUS = 13f
/** 「不开启」空心圆的半径。 */
private const val SWATCH_OFF_RADIUS = 12f
/** 「自定义」色板的环形彩色渐变，首尾相接。 */
private val CustomSwatchColors = listOf(
    Color(0xFFFF6B7A), Color(0xFFFFA94D), Color(0xFFFFD43B), Color(0xFF69DB7C),
    Color(0xFF4DABF7), Color(0xFF748FFC), Color(0xFFB197FC), Color(0xFFF783AC), Color(0xFFFF6B7A),
)
/** 环形渐变起点：设计稿按顶部顺时针 200°，Canvas 从右侧起算，故减 90°。 */
private const val CUSTOM_SWATCH_START_DEGREES = 200f - 90f

/**
 * 某一光效颜色模式画出来的颜色，色板与进度轨道示意共用。「封面渐变色」是两端两个颜色，其余是单色；
 * 「自定义」是当前自定义颜色（色板本身另画环形彩色渐变）。「不开启」没有颜色可画，按系统蓝处理。
 */
@Composable
internal fun glowColors(mode: Int, customColor: Int): List<Color> {
    val blue = Color(IslandSystemColors.PROGRESS_BLUE)
    // 正在播放时用岛上光效从当前封面取出的颜色。
    val live = LocalIslandLiveTrackInfo.current
    return when (mode) {
        RootConstants.ISLAND_PROGRESS_COLOR_MODE_MONET -> listOf(systemMonetAccent(fallback = blue))
        RootConstants.ISLAND_PROGRESS_COLOR_MODE_COVER -> listOf(live?.coverColor ?: IslandSampleCover.Primary)
        RootConstants.ISLAND_PROGRESS_COLOR_MODE_COVER_GRADIENT -> live?.coverGradient ?: IslandSampleCover.Colors
        RootConstants.ISLAND_PROGRESS_COLOR_MODE_CUSTOM -> listOf(Color(customColor))
        else -> listOf(blue)
    }
}

/**
 * 进度轨道发光线的画笔：渐变与 SystemUI 的画法一致（IslandProgressGlowHooker 按岛的左右方向做水平渐变），
 * 与轨道走向无关。
 */
private fun glowTrackBrush(colors: List<Color>, left: Float, right: Float): Brush =
    if (colors.size == 1) SolidColor(colors.single()) else Brush.horizontalGradient(colors, startX = left, endX = right)

/** 光效颜色色板，一律不描边；「不开启」是空心圆加斜线图形。 */
@Composable
internal fun GlowColorSwatchDot(
    mode: Int,
    modifier: Modifier = Modifier,
) {
    val offInk = MiuixTheme.colorScheme.onSurfaceVariantSummary
    // 「自定义」色板不显示所选颜色，这里的 customColor 用不到。
    val colors = glowColors(mode, customColor = 0)
    Canvas(modifier = modifier.size(GlowSwatchSize)) {
        val u = size.minDimension / 26f
        val center = Offset(13f * u, 13f * u)
        val radius = SWATCH_RADIUS * u
        when (mode) {
            RootConstants.ISLAND_PROGRESS_COLOR_MODE_DISABLED -> {
                val offRadius = SWATCH_OFF_RADIUS * u
                drawCircle(offInk.copy(alpha = 0.55f), offRadius, center, style = Stroke(1.4.dp.toPx()))
                val d = offRadius * 0.62f
                drawLine(
                    color = offInk.copy(alpha = 0.72f),
                    start = Offset(center.x - d, center.y + d),
                    end = Offset(center.x + d, center.y - d),
                    strokeWidth = 1.4.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
            RootConstants.ISLAND_PROGRESS_COLOR_MODE_COVER_GRADIENT -> {
                val bounds = Rect(center, radius)
                val brush = if (colors.size > 1) {
                    Brush.linearGradient(colors, start = bounds.bottomLeft, end = bounds.topRight)
                } else {
                    // 示例与真实封面取出多色时都走渐变；只取出一个颜色时画实心。
                    SolidColor(colors.first())
                }
                drawCircle(brush, radius, center)
            }
            RootConstants.ISLAND_PROGRESS_COLOR_MODE_CUSTOM -> rotate(CUSTOM_SWATCH_START_DEGREES, center) {
                drawCircle(Brush.sweepGradient(CustomSwatchColors, center), radius, center)
            }
            else -> drawCircle(colors.single(), radius, center)
        }
    }
}

/** 「莫奈取色」实际用的系统强调色，与 SystemUI 同一来源。 */
@Composable
internal fun systemMonetAccent(fallback: Color): Color =
    Color(IslandSystemColors.monetAccent(LocalResources.current, fallback.toArgb()))

@Composable
internal fun GlowTrackSchematic(
    style: Int,
    colors: List<Color>,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(width = 58.dp, height = 20.dp)) {
        val sx = size.width / 58f
        val sy = size.height / 20f
        val xLeft = 3f * sx
        val yTop = 3f * sy
        val w = 52f * sx
        val h = 14f * sy
        val r = h / 2f
        val xRight = xLeft + w
        val yBottom = yTop + h
        val xMid = xLeft + w / 2f
        val yMid = yTop + r
        val glowStroke = Stroke(width = 2.1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val arrowStroke = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val trackGlow = glowTrackBrush(colors, xLeft, xRight)

        val capsule = islandCapsulePath(Rect(Offset(xLeft, yTop), Size(w, h)))
        drawPath(capsule, IslandCapsuleColor)

        // 发光线是胶囊轮廓上的一段。轮廓从上边直段左端起顺时针：上边、右端、下边、左端。
        val measure = PathMeasure().apply { setPath(capsule, false) }
        val straight = w - 2f * r
        val end = (measure.length - 2f * straight) / 2f
        fun topAt(x: Float) = x - (xLeft + r)
        fun bottomAt(x: Float) = straight + end + (xRight - r - x)
        val rightMiddle = straight + end / 2f
        val leftMiddle = 2f * straight + end * 1.5f

        /** 画轮廓上从 [from] 顺时针到 [to] 的一段。 */
        fun drawGlow(from: Float, to: Float) {
            val segment = Path()
            if (from <= to) {
                measure.getSegment(from, to, segment, true)
            } else {
                measure.getSegment(from, measure.length, segment, true)
                measure.getSegment(0f, to, segment, false)
            }
            drawPath(segment, brush = trackGlow, style = glowStroke)
        }

        fun drawArrowHead(tipX: Float, tipY: Float, pointingRight: Boolean) {
            val dir = if (pointingRight) -1f else 1f
            val p = Path().apply {
                moveTo(tipX + dir * 3f * sx, tipY - 1.9f * sy)
                lineTo(tipX, tipY)
                lineTo(tipX + dir * 3f * sx, tipY + 1.9f * sy)
            }
            drawPath(p, brush = trackGlow, style = arrowStroke)
        }

        val startDot: Offset
        when (style) {
            RootConstants.ISLAND_PROGRESS_STYLE_TOP_CLOCKWISE -> {
                drawGlow(topAt(xMid), bottomAt(xMid + 6f * sx))
                drawArrowHead(xMid + 5f * sx, yBottom, pointingRight = false)
                startDot = Offset(xMid, yTop)
            }
            RootConstants.ISLAND_PROGRESS_STYLE_RIGHT_CLOCKWISE -> {
                drawGlow(rightMiddle, bottomAt(xLeft + 12f * sx))
                drawArrowHead(xLeft + 11.5f * sx, yBottom, pointingRight = false)
                startDot = Offset(xRight, yMid)
            }
            RootConstants.ISLAND_PROGRESS_STYLE_BOTTOM_CLOCKWISE -> {
                drawGlow(bottomAt(xMid), topAt(xMid - 6f * sx))
                drawArrowHead(xMid - 5f * sx, yTop, pointingRight = true)
                startDot = Offset(xMid, yBottom)
            }
            RootConstants.ISLAND_PROGRESS_STYLE_LEFT_CLOCKWISE -> {
                drawGlow(leftMiddle, topAt(xRight - 12f * sx))
                drawArrowHead(xRight - 11.5f * sx, yTop, pointingRight = true)
                startDot = Offset(xLeft, yMid)
            }
            RootConstants.ISLAND_PROGRESS_STYLE_LEFT_BIDIRECTIONAL -> {
                drawGlow(bottomAt(xMid + 6f * sx), topAt(xMid + 6f * sx))
                startDot = Offset(xLeft, yMid)
            }
            RootConstants.ISLAND_PROGRESS_STYLE_TOP_BIDIRECTIONAL -> {
                drawGlow(leftMiddle, rightMiddle)
                startDot = Offset(xMid, yTop)
            }
            RootConstants.ISLAND_PROGRESS_STYLE_RIGHT_BIDIRECTIONAL -> {
                drawGlow(topAt(xMid - 6f * sx), bottomAt(xMid - 6f * sx))
                startDot = Offset(xRight, yMid)
            }
            else -> {
                // BOTTOM_BIDIRECTIONAL
                drawGlow(rightMiddle, leftMiddle)
                startDot = Offset(xMid, yBottom)
            }
        }
        drawCircle(color = Color.White, radius = 2.2.dp.toPx(), center = startDot)
    }
}

// ============================================================================
// 「场景」：4 处场景选项的小岛示意图
// ============================================================================

@Composable
internal fun NextLyricPositionSchematic(
    position: Int,
    modifier: Modifier = Modifier,
) {
    // 正在播放且有下一句时画当前这句和下一句：字号固定，放不下的裁断并渐隐；「第二行」两行都按全岛的连续文字带排，
    // 「右侧」下一句跟在当前句后面。没有下一句时两种位置看不出区别，仍画示例（专门写成放得下的短句）。
    val live = LocalIslandLiveLyrics.current?.takeIf { it.lyric.isNotBlank() && it.nextLyric.isNotBlank() }
    val start = stringResource(R.string.sample_island_next_line_second_upper_left)
    val end = stringResource(R.string.sample_island_next_line_second_upper_right)
    val nextStart = stringResource(R.string.sample_island_next_line_second_lower_left)
    val nextEnd = stringResource(R.string.sample_island_next_line_second_lower_right)
    val rightCur = stringResource(R.string.sample_island_next_line_right_cur)
    val rightNext = stringResource(R.string.sample_island_next_line_right_next)
    MiniIslandCanvas(modifier, NEXT_LINE_ISLAND_WIDTH) {
        capsule(NEXT_LINE_ISLAND_WIDTH)
        cover()
        when {
            live != null && position == IslandNextLineMode.SECOND_LINE -> {
                stripLine(live.lyric, UPPER_BASELINE)
                stripLine(live.nextLyric, LOWER_BASELINE, secondSize, DIMMED_ALPHA)
            }
            live != null -> currentWithNextOnRight(live.lyric, live.nextLyric)
            position == IslandNextLineMode.SECOND_LINE -> {
                leftText(start, UPPER_BASELINE, againstHole = true)
                rightText(end, UPPER_BASELINE)
                leftText(nextStart, LOWER_BASELINE, secondSize, DIMMED_ALPHA, againstHole = true)
                rightText(nextEnd, LOWER_BASELINE, secondSize, DIMMED_ALPHA)
            }
            else -> {
                leftText(rightCur)
                rightText(rightNext, alpha = DIMMED_ALPHA)
            }
        }
    }
}

@Composable
internal fun InterludeRightSchematic(
    mode: Int,
    modifier: Modifier = Modifier,
) {
    MiniIslandCanvas(modifier) {
        when (mode) {
            RootConstants.ISLAND_INTERLUDE_MINIMAL_RIGHT_DOTS -> {
                capsule(COMPACT_ISLAND_WIDTH)
                cover()
                countdownDotsCentered()
            }
            RootConstants.ISLAND_INTERLUDE_MINIMAL_RIGHT_RHYTHM -> {
                capsule(COMPACT_ISLAND_WIDTH)
                cover()
                rhythmCentered()
            }
            else -> {
                capsule(INTERLUDE_BOTH_ISLAND_WIDTH)
                cover()
                countdownDots(rightStart)
                rhythm(rightStart + DOTS_TOTAL_WIDTH + INTERLUDE_ITEMS_GAP)
            }
        }
    }
}

@Composable
internal fun PureMusicModeSchematic(
    mode: Int,
    modifier: Modifier = Modifier,
) {
    val live = LocalIslandLiveTrackInfo.current
    val title = live?.title ?: stringResource(R.string.sample_island_song_title)
    val artist = live?.artist ?: stringResource(R.string.sample_island_song_artist)
    val placeholder = stringResource(R.string.sample_island_pure_music)
    MiniIslandCanvas(modifier) {
        when (mode) {
            RootConstants.ISLAND_PURE_MUSIC_MODE_KEEP -> {
                capsule(PURE_MUSIC_WIDE_ISLAND_WIDTH)
                cover()
                leftText(title, UPPER_BASELINE, weight = FontWeight.SemiBold, fixedSize = live != null)
                leftText(artist, LOWER_BASELINE, secondSize, DIMMED_ALPHA, fixedSize = live != null)
                rightText(placeholder)
            }
            RootConstants.ISLAND_PURE_MUSIC_MODE_SYSTEM_COMPACT -> {
                capsule(COMPACT_ISLAND_WIDTH)
                cover()
                rhythmCentered()
            }
            else -> {
                capsule(COMPACT_ISLAND_WIDTH)
                cover()
                rightText(title, UPPER_BASELINE, weight = FontWeight.SemiBold, fixedSize = live != null)
                rightText(artist, LOWER_BASELINE, secondSize, DIMMED_ALPHA, fixedSize = live != null)
            }
        }
    }
}

@Composable
internal fun NextSongPreviewSchematic(
    style: Int,
    modifier: Modifier = Modifier,
) {
    // 当前这句、封面跟着当前播放走；下一首歌名、歌手用岛上同一个查询拿到的真实下一首，
    // 播放器不支持或查不到时画示例。
    val live = LocalIslandLiveTrackInfo.current
    val liveNext = live?.takeIf { it.nextSongTitle.isNotBlank() || it.nextSongArtist.isNotBlank() }
    val liveLyrics = if (style == RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_FULL) {
        null
    } else {
        LocalIslandLiveLyrics.current
    }
    val lyric = liveLyrics?.lyric ?: stringResource(R.string.sample_island_lyric)
    val liveStart = remember(liveLyrics?.lyric) { liveLyrics?.lyric?.let { splitAcrossHole(it).first } }
    val lyricStart = liveStart ?: stringResource(R.string.sample_island_lyric_start)
    val label = stringResource(R.string.sample_island_next_song_label)
    val nextTitle = liveNext?.nextSongTitle ?: stringResource(R.string.sample_island_next_song_title)
    val nextArtist = liveNext?.nextSongArtist ?: stringResource(R.string.sample_island_next_song_artist)
    // 与真机共用单一格式化逻辑：歌名或歌手缺一个时只写有的那个，不留孤零零的「 - 」。
    val nextSongInfo = NextSongPreviewPolicy.formatSongInfo(nextTitle, nextArtist)
    MiniIslandCanvas(modifier, NEXT_SONG_ISLAND_WIDTH) {
        capsule(NEXT_SONG_ISLAND_WIDTH)
        cover()
        when (style) {
            RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_NONE -> rightText(lyric, fixedSize = liveLyrics != null)
            RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_FULL -> {
                leftText(label)
                rightText(nextTitle, UPPER_BASELINE, weight = FontWeight.SemiBold, fixedSize = liveNext != null)
                rightText(nextArtist, LOWER_BASELINE, secondSize, DIMMED_ALPHA, fixedSize = liveNext != null)
            }
            else -> {
                // 默认权重：「歌名 - 歌手」在上，「下一首」在下。
                leftText(lyricStart, fixedSize = liveLyrics != null)
                rightText(nextSongInfo, UPPER_BASELINE, fixedSize = liveNext != null)
                rightText(label, LOWER_BASELINE, secondSize, DIMMED_ALPHA)
            }
        }
    }
}
