package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.media

import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.createBitmap
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.PreviewAppIcon
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.PreviewSong
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.rememberPreviewSong
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.coroutines.ModuleDispatchers
import com.juren233.hyperlyricsenhanced.root.mediacard.background.AppleLyricsFlowRenderer
import com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaFlowArtwork
import com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaFlowTone
import com.juren233.hyperlyricsenhanced.root.mediacard.island.background.IslandExpandedMediaBackgroundViewport
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.background.NotificationMediaColorConfig
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.background.RenderedNotificationMediaBackground
import com.juren233.hyperlyricsenhanced.ui.component.SectionEnter
import com.juren233.hyperlyricsenhanced.ui.component.SectionExit
import com.juren233.hyperlyricsenhanced.ui.component.settingsCard
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleClip
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** 通知中心与超级岛展开态两张预览卡共享的当前歌曲、系统代码与后台提取的封面配色。 */
internal class MediaCardPreviewResources(
    val song: PreviewSong,
    val cover: android.graphics.Bitmap,
    val coverImage: ImageBitmap,
    val systemCode: MediaCardSystemCode?,
    val artPalette: MediaCardPreviewArt.Palette?,
    val dynamicFlowColor: Int?,
    val flowArtwork: MediaFlowArtwork?,
)

@Composable
internal fun rememberMediaCardPreviewResources(needCoverFlow: Boolean): MediaCardPreviewResources {
    val context = LocalContext.current
    val sampleTitle = stringResource(R.string.media_card_preview_title)
    val sampleArtist = stringResource(R.string.media_card_preview_artist)
    val sample = remember(sampleTitle, sampleArtist) {
        PreviewSong(title = sampleTitle, artist = sampleArtist, lyric = "")
    }
    // 有歌在播放时换成当前播放的歌名、歌手、封面和播放器图标，没在播放时用示例。
    val song = rememberPreviewSong(sample)
    val fallbackCover = remember { lazy(LazyThreadSafetyMode.NONE) { MediaCardPreviewArt.sampleCover() } }
    val cover = remember(song.cover) { song.cover ?: fallbackCover.value }
    val coverImage = remember(cover) { cover.asImageBitmap() }

    // 系统界面的代码（背景渲染器的 Monet 配色、动态流光取主色）：手机上从系统界面加载，第一次较慢，放后台。
    val injectedCode = LocalMediaCardSystemCode.current
    val systemCode by produceState(injectedCode, injectedCode) {
        value = injectedCode ?: withContext(ModuleDispatchers.IO) { MediaCardSystemCodeLoader.get(context) }
    }
    val workContext = injectedCode?.renderContext ?: ModuleDispatchers.Default

    val artPalette by produceState<MediaCardPreviewArt.Palette?>(null, cover, workContext) {
        value = withContext(workContext) {
            MediaCardPreviewArt.extractPalette(cover)
        }
    }
    // 动态流光的主色：系统界面的 MiPalette.getMainColorHCT；拿不到时用封面占比最高的颜色。
    val dynamicFlowColor by produceState<Int?>(null, systemCode, cover, artPalette, workContext) {
        val mainColor = systemCode?.mainColor
        value = if (mainColor != null) {
            withContext(workContext) {
                runCatching { mainColor(BitmapDrawable(context.resources, cover)) }
                    .onFailure { MediaCardPreviewLog.warn("预览取动态流光主色失败", it) }
                    .getOrNull()
            } ?: artPalette?.rawColors?.firstOrNull()
        } else {
            artPalette?.rawColors?.firstOrNull()
        }
    }
    val flowArtwork by produceState<MediaFlowArtwork?>(null, needCoverFlow, cover, workContext) {
        value = if (!needCoverFlow) {
            null
        } else {
            withContext(workContext) {
                MediaFlowArtwork.prepare(cover)
            }
        }
    }
    return remember(song, cover, coverImage, systemCode, artPalette, dynamicFlowColor, flowArtwork) {
        MediaCardPreviewResources(
            song = song,
            cover = cover,
            coverImage = coverImage,
            systemCode = systemCode,
            artPalette = artPalette,
            dynamicFlowColor = dynamicFlowColor,
            flowArtwork = flowArtwork,
        )
    }
}

/**
 * 页面顶部、标签栏下方的卡片预览：用示例封面按系统界面的真实布局画一张媒体卡片，跟着背景样式、明暗、流光、
 * 封面样式和两个隐藏开关实时变化。[frozenTimeMillis] 不为空时动效停在这一刻（截图用）。
 *
 * 尺寸取自 MiuiSystemUI 的 layout/miui_media_session.xml 与 xml/miui_media_session_normal.xml
 * （超级岛展开态的 *_island* 两份文件约束相同）：卡片按 393dp 宽屏幕上的真实大小
 * [CardWidth] × [CardHeight] 排版，再整体缩放到设置卡片里。
 */
@Composable
internal fun MediaCardPreview(
    state: MediaCardSurfaceState,
    frozenTimeMillis: Long?,
    modifier: Modifier = Modifier,
    visible: Boolean = true,
    sharedResources: MediaCardPreviewResources? = null,
) {
    val context = LocalContext.current
    val appDark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val surface = state.surface
    val island = surface == MediaCardSurface.IslandExpanded
    val style = state.backgroundStyle
    val systemBackground = style == MediaCardSurface.BACKGROUND_SYSTEM
    val cardTone = when (state.cardTheme) {
        RootConstants.MEDIA_CARD_THEME_ALWAYS_LIGHT -> MediaFlowTone.LIGHT
        RootConstants.MEDIA_CARD_THEME_ALWAYS_DARK -> MediaFlowTone.DARK
        else -> if (appDark) MediaFlowTone.DARK else MediaFlowTone.LIGHT
    }
    val dark = cardTone == MediaFlowTone.DARK
    val flow = if (systemBackground) {
        PreviewFlow.entries[surface.flowModeValues.indexOf(state.flowMode).coerceAtLeast(0)]
    } else {
        PreviewFlow.Off
    }

    val resources = sharedResources ?: rememberMediaCardPreviewResources(needCoverFlow = flow == PreviewFlow.Cover)
    val song = resources.song
    val cover = resources.cover
    val coverImage = resources.coverImage
    val systemCode = resources.systemCode

    val density = LocalDensity.current
    val baseConfiguration = LocalConfiguration.current
    // 按卡片在手机上的真实像素尺寸渲染，和系统界面里那张背景同样大。
    val renderWidth = with(density) { CardWidth.roundToPx() }
    val renderHeight = with(density) { CardHeight.roundToPx() }
    // 自定义背景：直接调用模块注入系统界面时用的 NotificationMediaBackgroundRenderer，参数和注入端一致；
    // 超级岛展开态同注入端，先按 IslandExpandedMediaBackgroundViewport.renderHeight 的高度渲染，显示时居中裁到卡片。
    val rendered by produceState<RenderedNotificationMediaBackground?>(
        null, systemCode, cover, style, state.blur, state.autoInvert, state.softCoverTone, appDark, island, renderWidth, renderHeight, baseConfiguration,
    ) {
        val code = systemCode
        val renderer = code?.renderer
        if (systemBackground || renderer == null) {
            value = null
            return@produceState
        }
        value = withContext(code.renderContext) {
            val configuration = Configuration(baseConfiguration).apply {
                uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                    if (appDark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            }
            val renderContext = context.createConfigurationContext(configuration)
            val height = if (island) {
                IslandExpandedMediaBackgroundViewport.renderHeight(style, renderWidth, renderHeight)
            } else {
                renderHeight
            }
            runCatching {
                renderer.renderDrawable(
                    renderContext,
                    BitmapDrawable(renderContext.resources, cover),
                    context.packageName,
                    style,
                    state.blur,
                    state.autoInvert,
                    state.softCoverTone,
                    renderWidth,
                    height,
                )
            }.onFailure { MediaCardPreviewLog.warn("预览渲染自定义背景失败", it) }
                .onSuccess { result ->
                    if (result == null) {
                        MediaCardPreviewLog.warnOnce(
                            "empty-$style",
                            "背景渲染器没有画出背景样式 $style，预览改用系统默认底色",
                            null,
                        )
                    }
                }
                .getOrNull()
        }
    }
    val customColors = rendered?.colors
    val palette = when {
        customColors != null -> CardPalette.custom(customColors, island)
        flow == PreviewFlow.Cover || dark -> CardPalette.Dark
        else -> CardPalette.Light
    }
    val dynamicFlowColor = resources.dynamicFlowColor
    val coverFlowColor = resources.artPalette?.coverFlowColor
    // 系统默认底色：通知卡片 notification_media_item_bg（media_notification_bg_color）；
    // 超级岛 island_background_default_color 为纯黑，浅色主题时模块换成 dynamic_island_liveupdate_background。
    val systemSurface = when {
        island && !dark -> Color.White
        island -> Color.Black
        dark -> NotificationDarkSurface
        else -> Color.White
    }
    val coverStyle = state.coverStyle
    val animating = visible && (flow != PreviewFlow.Off || coverStyle == COVER_ROTATING)
    val clock = rememberPreviewClock(frozenTimeMillis, animating, surface)
    val coverFlowActive = flow == PreviewFlow.Cover
    val flowArtwork = if (coverFlowActive) resources.flowArtwork else null
    val flowRenderer = remember(coverFlowActive, flowArtwork) {
        if (coverFlowActive && flowArtwork != null) AppleLyricsFlowRenderer(context, flowArtwork) else null
    }
    DisposableEffect(flowRenderer) {
        onDispose { flowRenderer?.release() }
    }
    // 通知卡片圆角 notification_item_bg_radius；超级岛外形 dynamic_island_radius（插件 island_radius）。
    val corner = if (island) 30.dp else 24.dp
    val hairline = if (appDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.08f)

    Card(modifier = modifier.settingsCard()) {
        BoxWithConstraints(
            modifier = Modifier
                .padding(16.dp)
                .fillMaxWidth()
                .aspectRatio(CardWidth / CardHeight),
        ) {
            val outer = LocalDensity.current
            val scale = constraints.maxWidth / (CardWidth.value * outer.density)
            CompositionLocalProvider(LocalDensity provides Density(outer.density * scale, outer.fontScale)) {
                Box(
                    modifier = Modifier
                        .requiredSize(CardWidth, CardHeight)
                        .squircleClip(cornerRadius = corner)
                        // 细描边只为把卡片从设置页的同色卡片里分出来，系统里没有这条线。
                        .squircleBorder(width = 0.5.dp, color = hairline, cornerRadius = corner)
                        .drawWithCache {
                            val background = rendered?.bitmap
                            val backgroundImage = background?.asImageBitmap()
                            // 超级岛：同注入端 FixedViewportBitmapDrawable，按卡片比例居中裁出一块铺满。
                            val source = background?.let {
                                if (island) {
                                    IslandExpandedMediaBackgroundViewport.centerCropSourceRect(
                                        it.width, it.height, renderWidth, renderHeight,
                                    )
                                } else {
                                    android.graphics.Rect(0, 0, it.width, it.height)
                                }
                            }
                            val nativeColor = when (flow) {
                                PreviewFlow.Dynamic -> dynamicFlowColor
                                PreviewFlow.CoverColor -> coverFlowColor
                                else -> null
                            }
                            val flowWidth = NATIVE_FLOW_WIDTH
                            val flowHeight = (NATIVE_FLOW_WIDTH * size.height / size.width).roundToInt().coerceAtLeast(1)
                            val flowPixels = nativeColor?.let { IntArray(flowWidth * flowHeight) }
                            val flowBitmap = nativeColor?.let { createBitmap(flowWidth, flowHeight) }
                            val flowImage = flowBitmap?.asImageBitmap()
                            val dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt())
                            onDrawBehind {
                                if (backgroundImage != null && source != null) {
                                    drawImage(
                                        backgroundImage,
                                        srcOffset = IntOffset(source.left, source.top),
                                        srcSize = IntSize(source.width(), source.height()),
                                        dstSize = dstSize,
                                    )
                                    return@onDrawBehind
                                }
                                drawRect(systemSurface)
                                val seconds = clock.value / 1000f
                                if (nativeColor != null && flowPixels != null && flowBitmap != null && flowImage != null) {
                                    MediaCardNativeFlow.render(
                                        flowPixels, flowWidth, flowHeight, nativeColor, systemSurface.toArgb(), seconds,
                                    )
                                    flowBitmap.setPixels(flowPixels, 0, flowWidth, 0, 0, flowWidth, flowHeight)
                                    drawImage(
                                        flowImage,
                                        srcOffset = IntOffset.Zero,
                                        srcSize = IntSize(flowWidth, flowHeight),
                                        dstSize = dstSize,
                                        filterQuality = FilterQuality.Low,
                                    )
                                } else if (flow == PreviewFlow.Cover) {
                                    drawIntoCanvas { canvas ->
                                        flowRenderer?.draw(
                                            canvas.nativeCanvas, dstSize.width, dstSize.height, seconds, 1f, cardTone,
                                        )
                                    }
                                }
                            }
                        },
                ) {
                    PreviewCardContent(
                        state = state,
                        song = song,
                        cover = { modifier ->
                            val circle = coverStyle == COVER_CIRCLE || coverStyle == COVER_ROTATING
                            Box(
                                modifier = modifier
                                    .graphicsLayer {
                                        if (coverStyle == COVER_ROTATING) {
                                            rotationZ = (clock.value % COVER_TURN_MILLIS) * 360f / COVER_TURN_MILLIS
                                        }
                                    }
                                    .clip(if (circle) CircleShape else RoundedCornerShape(CoverRadius)),
                            ) {
                                Image(bitmap = coverImage, contentDescription = null, modifier = Modifier.size(CoverSize))
                                // 封面描边：album_art_border_width 1dp，media_album_art_foreground_color #1AFFFFFF。
                                Canvas(modifier = Modifier.size(CoverSize)) {
                                    val stroke = 1.dp.toPx()
                                    if (circle) {
                                        drawCircle(CoverBorder, radius = (size.minDimension - stroke) / 2f, style = Stroke(stroke))
                                    } else {
                                        drawRoundRect(
                                            CoverBorder,
                                            topLeft = Offset(stroke / 2f, stroke / 2f),
                                            size = Size(size.width - stroke, size.height - stroke),
                                            cornerRadius = CornerRadius(CoverRadius.toPx() - stroke / 2f),
                                            style = Stroke(stroke),
                                        )
                                    }
                                }
                            }
                        },
                        palette = palette,
                    )
                }
            }
        }
    }
}

/** 卡片里各元素的颜色层级，取自系统的 media_* 颜色资源。 */
private class CardPalette(
    val title: Color,
    val artist: Color,
    val time: Color,
    val action: Color,
    val deviceSwitch: Color,
    val progress: Color,
    val track: Color,
) {
    companion object {
        /** 浅色：media_primary_text #E5000000、media_secondary_text #80000000 等。 */
        val Light = CardPalette(
            title = Color(0xE5000000),
            artist = Color(0x80000000),
            time = Color(0x66000000),
            action = Color(0xE6000000),
            deviceSwitch = Color.Black,
            progress = Color.Black.copy(alpha = 0.6f),
            track = Color(0x1A000000),
        )

        /** 深色：各资源的 night 值，进度条前景按 HyperProgressSeekBar 深色样式（白，透明度 128）。 */
        val Dark = CardPalette(
            title = Color(0xE5FFFFFF),
            artist = Color(0x80FFFFFF),
            time = Color(0x66FFFFFF),
            action = Color(0xE6FFFFFF),
            deviceSwitch = Color.White,
            progress = Color.White.copy(alpha = 0.5f),
            track = Color(0x1AFFFFFF),
        )

        /**
         * 自定义背景：颜色取自渲染器给的配色，涂法同注入端 applyForeground——歌名、按钮、设备切换用主色，
         * 歌手用次色；时间在通知卡片用主色、在超级岛用次色；进度条前景用主色，底轨用主色配 0x33 透明度。
         */
        fun custom(colors: NotificationMediaColorConfig, island: Boolean) = CardPalette(
            title = Color(colors.textPrimary),
            artist = Color(colors.textSecondary),
            time = Color(if (island) colors.textSecondary else colors.textPrimary),
            action = Color(colors.textPrimary),
            deviceSwitch = Color(colors.textPrimary),
            progress = Color(colors.textPrimary),
            track = Color(colors.textPrimary and 0x00ffffff or (0x33 shl 24)),
        )
    }
}

@Composable
private fun PreviewCardContent(
    state: MediaCardSurfaceState,
    song: PreviewSong,
    cover: @Composable (Modifier) -> Unit,
    palette: CardPalette,
) {
    val coverHidden = state.coverStyle == COVER_HIDDEN
    // 隐藏封面时模块把歌名、歌手的 goneMarginStart 设为 26dp，按钮行的 goneMarginTop 设为 78.5dp；
    // 隐藏设备切换时歌名、歌手的 goneMarginEnd 设为 26dp。
    val textStart by animateDpAsState(if (coverHidden) 26.dp else TextStart, label = "textStart")
    val textEnd by animateDpAsState(
        if (state.hideDeviceSwitch) 26.dp else CardWidth - SwitchStart + 6.dp,
        label = "textEnd",
    )
    val actionsTop by animateDpAsState(if (coverHidden) 78.5.dp else 79.5.dp, label = "actionsTop")
    Box(modifier = Modifier.requiredSize(CardWidth, CardHeight)) {
        AnimatedVisibility(
            visible = !coverHidden,
            enter = SectionEnter,
            exit = SectionExit,
            modifier = Modifier.offset(16.dp, 16.dp),
        ) {
            Box(modifier = Modifier.size(CoverSize)) {
                cover(Modifier.size(CoverSize))
                AppBadge(
                    visible = !state.hideCoverSource,
                    packageName = song.packageName,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 4.dp, bottom = 4.dp),
                )
            }
        }
        Text(
            text = song.title,
            color = palette.title,
            fontSize = 18.sp,
            fontFamily = TitleFont,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.offset(textStart, 21.dp).width(CardWidth - textStart - textEnd),
        )
        Text(
            text = song.artist,
            color = palette.artist,
            fontSize = 12.sp,
            fontFamily = ArtistFont,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .offset(textStart, ArtistTop)
                .width(CardWidth - textStart - textEnd)
                .graphicsLayer { alpha = 0.8f },
        )
        AnimatedVisibility(
            visible = !state.hideDeviceSwitch,
            enter = SectionEnter,
            exit = SectionExit,
            modifier = Modifier.offset(SwitchStart, 23.dp),
        ) {
            DeviceSwitchGlyph(palette.deviceSwitch, Modifier.size(34.dp))
        }
        // 按钮：5 个 60×50dp 的槽位组成 packed 链，示例应用只给上一首、暂停、下一首，其余槽位不显示。
        val actionsStart = (CardWidth - ActionWidth * 3) / 2
        ControlKind.entries.forEachIndexed { index, kind ->
            ControlGlyph(
                kind,
                palette.action,
                Modifier
                    .offset(actionsStart + ActionWidth * index, actionsTop)
                    .size(ActionWidth, 50.dp)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
        // 进度行贴底：时间 52dp 宽、12sp；进度条高 38dp（上下内边距 16dp），距底 16dp。
        val rowTop = CardHeight - 16.dp - 38.dp
        TimeText(PREVIEW_ELAPSED, palette.time, Modifier.offset(16.dp, rowTop))
        TimeText(PREVIEW_TOTAL, palette.time, Modifier.offset(CardWidth - 16.dp - TimeWidth, rowTop))
        ProgressBar(
            palette,
            Modifier
                .offset(16.dp + TimeWidth + 2.dp, rowTop)
                .size(CardWidth - (16.dp + TimeWidth + 2.dp) * 2, 38.dp)
                .padding(vertical = 16.dp),
        )
    }
}

@Composable
private fun TimeText(text: String, color: Color, modifier: Modifier) {
    Box(modifier = modifier.size(TimeWidth, 38.dp), contentAlignment = Alignment.Center) {
        Text(text = text, color = color, fontSize = 12.sp, fontFamily = TimeFont, textAlign = TextAlign.Center, maxLines = 1)
    }
}

/** 封面右下角的来源应用图标：media_app_icon_width 16dp，圆角 media_app_icon_bg_radius 5dp；有歌在播放时是播放器的图标。 */
@Composable
internal fun AppBadge(visible: Boolean, packageName: String?, modifier: Modifier) {
    AnimatedVisibility(visible = visible, enter = SectionEnter, exit = SectionExit, modifier = modifier) {
        PreviewAppIcon(packageName = packageName, size = 16.dp, cornerRadius = 5.dp)
    }
}

/** 预览里「示例音乐应用」的图标：粉色渐变圆角方块加白色音符。AOD 预览里的应用图标也用它。 */
@Composable
internal fun SampleAppIcon(size: Dp, cornerRadius: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.size(size)) {
        val side = this.size.minDimension
        drawRoundRect(
            brush = Brush.linearGradient(listOf(Color(0xFFFF5A7A), Color(0xFFFF2D55))),
            cornerRadius = CornerRadius(cornerRadius.toPx()),
        )
        drawSampleAppNote(Color.White, side)
    }
}

/** 示例应用图标里的音符：符头加符杆，按边长 [side] 等比画。 */
internal fun DrawScope.drawSampleAppNote(color: Color, side: Float) {
    drawCircle(color, side * 0.14f, Offset(side * 0.4f, side * 0.66f))
    drawLine(
        color,
        Offset(side * 0.53f, side * 0.66f),
        Offset(side * 0.53f, side * 0.24f),
        strokeWidth = side * 0.1f,
        cap = StrokeCap.Round,
    )
    drawLine(
        color,
        Offset(side * 0.53f, side * 0.24f),
        Offset(side * 0.72f, side * 0.32f),
        strokeWidth = side * 0.1f,
        cap = StrokeCap.Round,
    )
}

/** 设备切换按钮：系统图标 ic_media_seamless（32 视口，填充透明度 0.6），在 34dp 的位置里等比放大。 */
@Composable
internal fun DeviceSwitchGlyph(color: Color, modifier: Modifier) {
    val path = remember {
        PathParser().parsePathString(SEAMLESS_PATH).toPath().apply { fillType = PathFillType.EvenOdd }
    }
    Canvas(modifier = modifier) {
        val unit = size.minDimension / 32f
        withTransform({ scale(unit, unit, pivot = Offset.Zero) }) {
            drawPath(path, color.copy(alpha = color.alpha * 0.6f))
        }
    }
}

@Composable
private fun ProgressBar(palette: CardPalette, modifier: Modifier) {
    Canvas(modifier = modifier) {
        val radius = CornerRadius(size.height / 2f)
        drawRoundRect(palette.track, cornerRadius = radius)
        drawRoundRect(palette.progress, size = Size(size.width * PROGRESS, size.height), cornerRadius = radius)
    }
}

private enum class ControlKind { Previous, Pause, Next }

/** 系统按钮图标：ic_media_prev / ic_media_next（40dp，120 视口）与 ic_media_pause_button（24 视口）的静止帧。 */
@Composable
private fun ControlGlyph(kind: ControlKind, color: Color, modifier: Modifier) {
    val parts = remember(kind) { controlParts(kind) }
    Canvas(modifier = modifier) {
        val unit = size.minDimension / parts.viewport
        val left = (size.width - size.minDimension) / 2f
        val top = (size.height - size.minDimension) / 2f
        parts.layers.forEach { layer ->
            withTransform({
                translate(left, top)
                scale(unit, unit, pivot = Offset.Zero)
                translate(layer.translateX, layer.translateY)
                scale(layer.scale, layer.scale, pivot = Offset.Zero)
                translate(layer.innerX, 0f)
            }) {
                drawPath(layer.path, color)
            }
        }
    }
}

private class GlyphLayer(
    val path: Path,
    val translateX: Float,
    val translateY: Float,
    val scale: Float,
    val innerX: Float = 0f,
)

private class GlyphParts(val viewport: Float, val layers: List<GlyphLayer>)

private fun controlParts(kind: ControlKind): GlyphParts {
    fun path(data: String) = PathParser().parsePathString(data).toPath()
    return when (kind) {
        ControlKind.Previous -> GlyphParts(
            120f,
            listOf(
                GlyphLayer(path(PREV_BAR_PATH), 40.83f, 60.001f, 3f),
                GlyphLayer(path(PREV_TRIANGLE_PATH), 62.291f, 60f, 3f),
            ),
        )
        ControlKind.Next -> GlyphParts(
            120f,
            listOf(
                GlyphLayer(path(NEXT_BAR_PATH), 76.17f, 60.001f, 3f),
                GlyphLayer(path(NEXT_TRIANGLE_PATH), 54.709f, 60f, 3f),
            ),
        )
        // 左竖条组 pivotX=-12.031、scale 0.333、translate(19.524, 12.084)，等价于先右移 12.031 再缩放平移到 (7.493, 12.084)；
        // 右竖条组 scale 0.333、translate(15.485, 12.084)，子组再右移 12.031。
        ControlKind.Pause -> GlyphParts(
            24f,
            listOf(
                GlyphLayer(path(PAUSE_BAR_PATH), 19.524f - 12.031f, 12.084f, 0.333f, innerX = 12.031f),
                GlyphLayer(path(PAUSE_BAR_PATH_2), 15.485f, 12.084f, 0.333f, innerX = 12.031f),
            ),
        )
    }
}

@Volatile
internal var onPreviewClockFrameForTest: ((MediaCardSurface) -> Unit)? = null

/** 统一的时钟：[frozenTimeMillis] 给定时停在这一刻；否则只在需要动效时按帧走。 */
@Composable
private fun rememberPreviewClock(
    frozenTimeMillis: Long?,
    animating: Boolean,
    surface: MediaCardSurface? = null,
): State<Long> {
    val time = remember { mutableLongStateOf(frozenTimeMillis ?: 0L) }
    LaunchedEffect(frozenTimeMillis, animating, surface) {
        if (frozenTimeMillis != null) {
            time.longValue = frozenTimeMillis
            return@LaunchedEffect
        }
        if (!animating) return@LaunchedEffect
        val base = time.longValue
        val start = withFrameMillis { it }
        while (true) {
            withFrameMillis { frame ->
                time.longValue = base + frame - start
                if (surface != null) onPreviewClockFrameForTest?.invoke(surface)
            }
        }
    }
    return time
}

private enum class PreviewFlow { Off, Dynamic, CoverColor, Cover }

/** 393dp 宽屏幕上的通知卡片宽度（两侧 notification_shade_content_margin_horizontal 16dp）。 */
private val CardWidth = 361.dp

/** qs_media_session_height_expanded。 */
private val CardHeight = 185.dp

/** album_art_width。 */
internal val CoverSize = 52.5.dp

/** album_art_bg_radius。 */
internal val CoverRadius = 10.dp

/** media_margin_left 16dp + 封面 52.5dp + album_art_margin_right 12dp。 */
private val TextStart = 80.5.dp

/** 歌名顶距 21dp + 18sp 单行高度 + header_artist_margin_top 4dp。 */
private val ArtistTop = 49.dp

/** 设备切换按钮左缘：卡片宽 − seamless_margin_right 25dp − media_control_seamless 34dp。 */
private val SwitchStart = CardWidth - 25.dp - 34.dp

private val ActionWidth = 60.dp
private val TimeWidth = 52.dp
internal val CoverBorder = Color(0x1AFFFFFF)

/**
 * 字体直接用手机系统里的字体族，和 TextView 解析 android:fontFamily 的做法一样：
 * Typeface.create(族名, NORMAL) 再按 textStyle 取粗细。族名取自系统布局：
 * 歌名 mipro-demibold + bold，歌手 MiSans + bold，时间 Regular。手机上没有这个族名时系统自己回落到默认字体。
 */
private fun systemFont(family: String, style: Int): FontFamily =
    FontFamily(Typeface.create(Typeface.create(family, Typeface.NORMAL), style))

internal val TitleFont = systemFont("mipro-demibold", Typeface.BOLD)
internal val ArtistFont = systemFont("MiSans", Typeface.BOLD)
private val TimeFont = systemFont("Regular", Typeface.NORMAL)
private val NotificationDarkSurface = Color(0xFF1A1A1A)

private const val NATIVE_FLOW_WIDTH = 96
private const val PROGRESS = 0.38f
private const val PREVIEW_ELAPSED = "1:23"
private const val PREVIEW_TOTAL = "3:38"
private const val COVER_CIRCLE = 1
private const val COVER_ROTATING = 2
private const val COVER_HIDDEN = 3
private const val COVER_TURN_MILLIS = 20_000L

private const val SEAMLESS_PATH =
    "M5.344,12.085C5.482,12.143 5.653,12.143 5.997,12.143H6.503C6.833,12.143 7.101,11.875 7.101,11.545" +
        "C7.101,10.717 7.101,10.304 7.262,9.988C7.404,9.71 7.63,9.484 7.908,9.343C8.224,9.182 8.637,9.182 9.465,9.182" +
        "H22.535C23.362,9.182 23.776,9.182 24.092,9.343C24.37,9.484 24.596,9.71 24.737,9.988" +
        "C24.898,10.304 24.898,10.717 24.898,11.545V20.455C24.898,21.282 24.898,21.696 24.737,22.012" +
        "C24.596,22.29 24.37,22.516 24.092,22.657C23.776,22.819 23.362,22.819 22.535,22.819H18.98" +
        "C18.637,22.819 18.465,22.819 18.329,22.875C18.148,22.949 18.004,23.094 17.929,23.275" +
        "C17.873,23.41 17.873,23.582 17.873,23.926C17.873,24.27 17.873,24.441 17.929,24.577" +
        "C18.004,24.758 18.148,24.902 18.329,24.977C18.465,25.033 18.637,25.033 18.98,25.033H21.205" +
        "C23.273,25.033 24.307,25.033 25.097,24.631C25.792,24.277 26.356,23.712 26.71,23.017" +
        "C27.113,22.227 27.113,21.193 27.113,19.125V12.875C27.113,10.807 27.113,9.773 26.71,8.983" +
        "C26.356,8.288 25.792,7.723 25.097,7.369C24.307,6.967 23.273,6.967 21.205,6.967H10.795" +
        "C8.727,6.967 7.693,6.967 6.903,7.369C6.208,7.723 5.643,8.288 5.289,8.983" +
        "C5.029,9.493 4.937,10.106 4.905,11.034C4.893,11.363 4.887,11.528 4.94,11.667" +
        "C5.011,11.852 5.162,12.009 5.344,12.085Z" +
        "M15.918,24.31C15.936,24.712 15.605,25.033 15.204,25.033L14.466,25.033" +
        "C14.05,25.033 13.72,24.689 13.694,24.274C13.571,22.267 12.743,20.295 11.209,18.762" +
        "C9.664,17.216 7.673,16.387 5.65,16.274C5.233,16.251 4.887,15.92 4.887,15.502L4.887,14.765" +
        "C4.887,14.365 5.206,14.035 5.606,14.051C8.213,14.155 10.788,15.203 12.778,17.193" +
        "C14.754,19.169 15.801,21.722 15.918,24.31Z" +
        "M11.43,24.322C11.46,24.718 11.129,25.033 10.732,25.033L10.005,25.033" +
        "C9.58,25.033 9.249,24.673 9.193,24.253C9.078,23.403 8.694,22.583 8.041,21.929" +
        "C7.377,21.266 6.541,20.88 5.677,20.772C5.253,20.719 4.887,20.387 4.887,19.959L4.887,19.235" +
        "C4.887,18.84 5.199,18.51 5.593,18.536C7.056,18.634 8.491,19.242 9.61,20.361" +
        "C10.714,21.465 11.321,22.878 11.43,24.322Z"

private const val PREV_BAR_PATH =
    "M-0.8 -7.86 C-0.63,-7.92 -0.42,-7.92 0,-7.92 C0.42,-7.92 0.63,-7.92 0.8,-7.86 " +
        "C1.09,-7.76 1.31,-7.53 1.42,-7.24 C1.48,-7.07 1.48,-6.86 1.48,-6.44 C1.48,-6.44 1.48,6.44 1.48,6.44 " +
        "C1.48,6.86 1.48,7.07 1.42,7.24 C1.31,7.53 1.09,7.76 0.8,7.86 C0.63,7.92 0.42,7.92 0,7.92 " +
        "C-0.42,7.92 -0.63,7.92 -0.8,7.86 C-1.09,7.76 -1.31,7.53 -1.42,7.24 C-1.48,7.07 -1.48,6.86 -1.48,6.44 " +
        "C-1.48,6.44 -1.48,-6.44 -1.48,-6.44 C-1.48,-6.86 -1.48,-7.07 -1.42,-7.24 " +
        "C-1.31,-7.53 -1.09,-7.76 -0.8,-7.86c "

private const val PREV_TRIANGLE_PATH =
    "M-6.18 -0.47 C-6.03,-0.81 -5.6,-1.08 -4.73,-1.61 C-4.73,-1.61 3.39,-6.61 3.39,-6.61 " +
        "C4.33,-7.19 4.8,-7.48 5.19,-7.45 C5.53,-7.42 5.84,-7.25 6.04,-6.97 C6.28,-6.66 6.28,-6.1 6.28,-5 " +
        "C6.28,-5 6.28,5 6.28,5 C6.28,6.11 6.28,6.66 6.04,6.97 C5.84,7.25 5.53,7.42 5.19,7.45 " +
        "C4.8,7.48 4.33,7.19 3.39,6.61 C3.39,6.61 -4.73,1.61 -4.73,1.61 C-5.6,1.08 -6.03,0.81 -6.18,0.47 " +
        "C-6.31,0.17 -6.31,-0.17 -6.18,-0.47c "

private const val NEXT_BAR_PATH =
    "M0.8 -7.86 C0.63,-7.92 0.42,-7.92 0,-7.92 C-0.42,-7.92 -0.63,-7.92 -0.8,-7.86 " +
        "C-1.09,-7.76 -1.31,-7.53 -1.42,-7.24 C-1.48,-7.07 -1.48,-6.86 -1.48,-6.44 C-1.48,-6.44 -1.48,6.44 -1.48,6.44 " +
        "C-1.48,6.86 -1.48,7.07 -1.42,7.24 C-1.31,7.53 -1.09,7.76 -0.8,7.86 C-0.63,7.92 -0.42,7.92 0,7.92 " +
        "C0.42,7.92 0.63,7.92 0.8,7.86 C1.09,7.76 1.31,7.53 1.42,7.24 C1.48,7.07 1.48,6.86 1.48,6.44 " +
        "C1.48,6.44 1.48,-6.44 1.48,-6.44 C1.48,-6.86 1.48,-7.07 1.42,-7.24 C1.31,-7.53 1.09,-7.76 0.8,-7.86c "

private const val NEXT_TRIANGLE_PATH =
    "M6.18 -0.47 C6.03,-0.81 5.6,-1.08 4.73,-1.61 C4.73,-1.61 -3.39,-6.61 -3.39,-6.61 " +
        "C-4.33,-7.19 -4.8,-7.48 -5.19,-7.45 C-5.53,-7.42 -5.84,-7.25 -6.04,-6.97 C-6.28,-6.66 -6.28,-6.1 -6.28,-5 " +
        "C-6.28,-5 -6.28,5 -6.28,5 C-6.28,6.11 -6.28,6.66 -6.04,6.97 C-5.84,7.25 -5.53,7.42 -5.19,7.45 " +
        "C-4.8,7.48 -4.33,7.19 -3.39,6.61 C-3.39,6.61 4.73,1.61 4.73,1.61 C5.6,1.08 6.03,0.81 6.18,0.47 " +
        "C6.31,0.17 6.31,-0.17 6.18,-0.47c "

private const val PAUSE_BAR_PATH =
    "M-5.06 -18 C-5.06,-18 -5.06,-1.24 -5.06,-1.24 C-5.06,-1.24 -5.06,17.7 -5.06,17.7 " +
        "C-5.06,19.36 -6.41,20.7 -8.06,20.7 C-8.06,20.7 -16,20.7 -16,20.7 C-17.66,20.7 -19,19.36 -19,17.7 " +
        "C-19,17.7 -19,-18 -19,-18 C-19,-19.66 -17.66,-21 -16,-21 C-16,-21 -8.06,-21 -8.06,-21 " +
        "C-6.41,-21 -5.06,-19.66 -5.06,-18c "

private const val PAUSE_BAR_PATH_2 =
    "M-5.06 -18 C-5.06,-18 -5.06,-0.75 -5.06,-0.75 C-5.06,-0.75 -5.06,17.7 -5.06,17.7 " +
        "C-5.06,19.36 -6.41,20.7 -8.06,20.7 C-8.06,20.7 -16,20.7 -16,20.7 C-17.66,20.7 -19,19.36 -19,17.7 " +
        "C-19,17.7 -19,-18 -19,-18 C-19,-19.66 -17.66,-21 -16,-21 C-16,-21 -8.06,-21 -8.06,-21 " +
        "C-6.41,-21 -5.06,-19.66 -5.06,-18c "
