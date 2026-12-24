package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.aod

import android.content.res.Configuration
import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.ClassicAodSongInfoConfig
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.media.NowPlayingLyricLine
import com.juren233.hyperlyricsenhanced.root.mediacard.background.AppleLyricsFlowRenderer
import com.juren233.hyperlyricsenhanced.root.island.IslandRealRhythmGeometry
import com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaFlowArtwork
import com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaFlowTone
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.AodLyricAlignment
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.AodLyricContent
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.AodLyricRow
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.AodMediaLyricPolicy
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.AodWordSyncTextView
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.NotificationMediaAodLyricHooker
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyAodPolicy
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyClockDisplay
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyClockPolicy
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyCoverFadeEffect
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyClockTimeText
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyNoLyricPolicy
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.portraitCoverFit
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyNotificationCandidate
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyNotificationFrame
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyNotificationLayout
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyNotificationPayload
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyNotificationPhase
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyNotificationPolicy
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.delay
import com.juren233.hyperlyricsenhanced.ui.component.SectionEnter
import com.juren233.hyperlyricsenhanced.ui.component.SectionExit
import com.juren233.hyperlyricsenhanced.ui.component.settingsCard
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.media.AppBadge
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.media.ArtistFont
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.media.CoverBorder
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.media.CoverRadius
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.media.CoverSize
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.media.DeviceSwitchGlyph
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.media.MediaCardPreviewArt
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.media.TitleFont
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.PreviewAppIcon
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.PreviewSong
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.rememberAppIcon
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.rememberPreviewCover
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.rememberPreviewSong
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleBackground
import top.yukonga.miuix.kmp.squircle.squircleClip
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal const val AOD_PREVIEW_TEST_TAG = "aod_preview"
internal const val AOD_STANDBY_PREVIEW_TEST_TAG = "aod_standby_preview"
internal const val AOD_STANDBY_NOTIFICATION_PREVIEW_TEST_TAG = "aod_standby_notification_preview"
internal const val AOD_APP_ICON_TEST_TAG = "aod_app_icon"
internal const val AOD_FOCUS_PILL_TEST_TAG = "aod_focus_pill"
internal const val AOD_STANDBY_ACTIVE_MAIN_TEST_TAG = "aod_standby_active_main"
internal const val AOD_PREVIEW_MAIN_LINE_TEST_TAG = "aod_preview_main_line"

/** 预览右上角时钟的时间来源（测试可注入固定时间戳消除跨分钟抖动）。 */
internal val LocalStandbyPreviewClockMillis = compositionLocalOf<(() -> Long)?> { null }
internal val LocalStandbyPreviewIs24Hour = compositionLocalOf<Boolean?> { null }
internal val LocalStandbyNotificationPreviewElapsedMs = compositionLocalOf<Float?> { null }

internal data class StandbyNoLyricPreviewSample(
    val enabled: Boolean = true,
    val positionMs: Long = 83_000L,
    val durationMs: Long = 225_000L,
    val rhythmLevels: FloatArray = floatArrayOf(0.28f, 0.72f, 0.94f, 0.52f, 0.34f),
    val notificationCount: Int = 3,
    val overflowCount: Int = 0,
    val nextSongPreviewText: String = "",
    /** null = 稳态（enabled=true→1f, false→0f）；0f..1f 用于渲染过渡关键帧。 */
    val transitionProgress: Float? = null,
)

internal val LocalStandbyNoLyricPreviewSample = compositionLocalOf<StandbyNoLyricPreviewSample?> { null }

/** 示例歌曲：原句、罗马音、下一句为日文，只有翻译随界面语言变化。 */
private const val SAMPLE_TITLE = "星降る夜"
private const val SAMPLE_ARTIST = "Hoshino"
private const val SAMPLE_PREV_MAIN = "風が吹く街角"
private const val SAMPLE_PREV_ROMA = "kaze ga fuku machikado"
private const val SAMPLE_MAIN = "星が降る夜に"
private const val SAMPLE_ROMA = "hoshi ga furu yoru ni"
private const val SAMPLE_NEXT = "君の名前を呼んだ"
private const val SAMPLE_NEXT_ROMA = "kimi no namae wo yonda"
private const val SAMPLE_NEXT_2 = "消えない光を抱いて"
private const val SAMPLE_NEXT_2_ROMA = "kienai hikari wo daite"
private const val SAMPLE_NEXT_3 = "夢の続きを歩こう"
private const val SAMPLE_NEXT_3_ROMA = "yume no tsuzuki wo arukou"
private const val STANDBY_PREVIEW_FLOW_SECONDS = 3.5f

/** 预览按 393dp 宽屏幕上的真实尺寸排版，再整体缩放进设置卡片（同媒体通知卡片预览）。 */
private val ScreenWidth = 393.dp
private val AodScreenColor = Color.Black
private val AodScreenCorner = 22.dp

/** 逐字效果的静态一帧：唱到一半，扫光边缘有一小段过渡，未唱部分按 AodWordSyncTextView.DIM_ALPHA_FACTOR 压暗。 */
private const val WORD_SYNC_PREVIEW_PROGRESS = 0.5f
private const val WORD_SYNC_PREVIEW_EDGE = 0.1f
private const val WORD_SYNC_DIM_ALPHA = AodWordSyncTextView.DIM_ALPHA_FACTOR

/** 一组歌词行的字体与配色（真机上按 TextView 逐行设置）。 */
private class AodLyricLook(
    val mainFont: FontFamily,
    val mainColor: Color,
    val secondaryFont: FontFamily,
    val secondaryColor: Color,
    /** 相邻两行之间的距离；第一行顶上不留。 */
    val lineGap: Dp,
    /** 「下句歌词样式 = 和声」时的文字颜色；默认沿用 [mainColor]（自定义 AOD 保持原行为）。 */
    val nextBackingColor: Color = mainColor,
)

/**
 * 锁屏 AOD / 自定义 AOD 设置页里固定在顶栏下方的实时预览：在黑色息屏画面上按真机的布局、字体、配色排出歌词，
 * 有歌在播放时用当前播放的歌词、歌名、封面和播放器图标，没在播放时用示例歌曲；
 * 行的增减走全 App 统一的展开收起动画；逐字效果只画一帧静态进度，不放无限动画。
 * 行内容由 [AodMediaLyricPolicy.assembleContent] 算出，和真机同一套取舍（显示翻译时不显示下一句等）。
 */
@Composable
internal fun AodPreview(
    state: AodSettingsState,
    modifier: Modifier = Modifier.settingsCard(),
) {
    val samplePrevTranslation = stringResource(R.string.sample_aod_prev_translation)
    val sampleTranslation = stringResource(R.string.sample_aod_translation)
    val sampleNextTranslation = stringResource(R.string.sample_aod_next_translation)
    val sampleNext2Translation = stringResource(R.string.sample_aod_next_2_translation)
    val sampleNext3Translation = stringResource(R.string.sample_aod_next_3_translation)
    val sample = remember(
        samplePrevTranslation,
        sampleTranslation,
        sampleNextTranslation,
        sampleNext2Translation,
        sampleNext3Translation,
    ) {
        PreviewSong(
            title = SAMPLE_TITLE,
            artist = SAMPLE_ARTIST,
            lyric = SAMPLE_MAIN,
            translation = sampleTranslation,
            roma = SAMPLE_ROMA,
            nextLyric = SAMPLE_NEXT,
            nextLyricAlignedRight = true,
            prevLyrics = listOf(
                NowPlayingLyricLine(
                    text = SAMPLE_PREV_MAIN,
                    translation = samplePrevTranslation,
                    roma = SAMPLE_PREV_ROMA,
                ),
            ),
            nextLyrics = listOf(
                NowPlayingLyricLine(
                    text = SAMPLE_NEXT,
                    translation = sampleNextTranslation,
                    roma = SAMPLE_NEXT_ROMA,
                    alignedRight = true,
                ),
                NowPlayingLyricLine(
                    text = SAMPLE_NEXT_2,
                    translation = sampleNext2Translation,
                    roma = SAMPLE_NEXT_2_ROMA,
                ),
                NowPlayingLyricLine(
                    text = SAMPLE_NEXT_3,
                    translation = sampleNext3Translation,
                    roma = SAMPLE_NEXT_3_ROMA,
                ),
            ),
        )
    }
    // 有歌在播放时换成系统界面正在显示的歌词、歌名、封面和播放器图标，没在播放时用示例。
    val song = rememberPreviewSong(sample)
    Card(modifier = modifier) {
        BoxWithConstraints(modifier = Modifier.padding(16.dp).fillMaxWidth()) {
            val outer = LocalDensity.current
            val isStandbyStyle = state.isStandbyStyle && !state.spec.hasSongInfo
            val configOrientation = LocalConfiguration.current.orientation
            val isStandbyPortrait = isStandbyStyle && when (StandbyAodPolicy.sanitizeOrientationMode(state.standbyOrientationMode)) {
                RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT -> true
                RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE -> false
                else -> configOrientation == Configuration.ORIENTATION_PORTRAIT
            }
            val orientationFraction by animateFloatAsState(
                targetValue = if (isStandbyPortrait) 1f else 0f,
                animationSpec = tween(
                    durationMillis = StandbyAodPolicy.ORIENTATION_TRANSITION_DURATION_MS.toInt(),
                    easing = CubicBezierEasing(
                        StandbyAodPolicy.FULL_HEIGHT_STYLE_EASE_X1,
                        StandbyAodPolicy.FULL_HEIGHT_STYLE_EASE_Y1,
                        StandbyAodPolicy.FULL_HEIGHT_STYLE_EASE_X2,
                        StandbyAodPolicy.FULL_HEIGHT_STYLE_EASE_Y2,
                    ),
                ),
                label = "standby_preview_orientation",
            )
            val landscapeW = StandbyAodPolicy.REFERENCE_LANDSCAPE_WIDTH_DP
            val landscapeH = StandbyAodPolicy.REFERENCE_LANDSCAPE_HEIGHT_DP
            val portraitW = StandbyAodPolicy.REFERENCE_LANDSCAPE_HEIGHT_DP
            val portraitH = StandbyAodPolicy.REFERENCE_LANDSCAPE_WIDTH_DP
            val landscapeCorner = AodScreenCorner.value * (landscapeW / ScreenWidth.value)
            val maxPortraitPreviewHeight = maxWidth * (landscapeH / landscapeW) * 1.25f
            val targetWidth = if (isStandbyStyle) {
                StandbyAodPolicy.lerp(landscapeW, portraitW, orientationFraction).dp
            } else {
                ScreenWidth
            }
            val targetHeight = if (isStandbyStyle) {
                StandbyAodPolicy.lerp(landscapeH, portraitH, orientationFraction).dp
            } else {
                null
            }
            val screenCorner = if (isStandbyStyle) {
                StandbyAodPolicy.lerp(landscapeCorner, AodScreenCorner.value, orientationFraction).dp
            } else {
                AodScreenCorner
            }
            val scale = if (isStandbyStyle) {
                val landscapeScale = constraints.maxWidth / (landscapeW * outer.density)
                val portraitScale = minOf(
                    constraints.maxWidth / (portraitW * outer.density),
                    maxPortraitPreviewHeight.value / portraitH,
                )
                StandbyAodPolicy.lerp(landscapeScale, portraitScale, orientationFraction)
            } else {
                constraints.maxWidth / (ScreenWidth.value * outer.density)
            }
            Box(
                modifier = if (isStandbyStyle && targetHeight != null) {
                    Modifier.fillMaxWidth().height(targetHeight * scale)
                } else {
                    Modifier.fillMaxWidth()
                },
                contentAlignment = Alignment.Center,
            ) {
                CompositionLocalProvider(LocalDensity provides Density(outer.density * scale, outer.fontScale)) {
                    Box(
                        modifier = Modifier
                            .requiredWidth(targetWidth)
                            .squircleClip(cornerRadius = screenCorner)
                            .squircleBackground(color = AodScreenColor, cornerRadius = screenCorner)
                            .testTag(AOD_PREVIEW_TEST_TAG),
                    ) {
                        when {
                            state.spec.hasSongInfo -> ClassicAodScreen(state, song)
                            state.isStandbyStyle -> LockScreenStandbyScreen(
                                state = state,
                                song = song,
                                isPortrait = isStandbyPortrait,
                                portraitFraction = orientationFraction,
                            )
                            else -> LockScreenAodScreen(state, song)
                        }
                    }
                }
            }
        }
    }
}

// ============================================================================
// 锁屏 AOD：歌词插在系统锁屏媒体卡片里，排在封面、歌名、歌手下方
// 尺寸取自 MiuiSystemUI 的 layout/miui_media_session.xml、xml/miui_media_session_normal.xml；
// 息屏时卡片高 qs_media_session_height_expanded_fullAod 138dp，进度行隐藏，按钮被模块设为 INVISIBLE。
// 息屏时系统界面用强制深色的上下文取色（NotifiFullAodController.mFullAodContext），
// 歌名 media_primary_text #E5FFFFFF、歌手 media_secondary_text #80FFFFFF。
// ============================================================================

private val LockCardMargin = 16.dp
private val LockCardWidth = ScreenWidth - LockCardMargin * 2
private val LockCardCorner = 24.dp
private val LockCardMinHeight = 138.dp
private val LockTitleColor = Color(0xE5FFFFFF)
private val LockArtistColor = Color(0x80FFFFFF)
/** 液态玻璃材质叠在纯黑息屏上的近似色：系统用 MiGlass 混色渲染，这里取不到，只能估一个深灰。 */
private val LockCardEstimatedColor = Color(0xFF1F1F1F)
private val LockTextStart = 80.5.dp
private val LockTextEnd = 65.dp
private val LockSwitchSize = 34.dp

@Composable
private fun LockScreenAodScreen(state: AodSettingsState, song: PreviewSong) {
    val unsungColor = LockTitleColor.copy(alpha = LockTitleColor.alpha * WORD_SYNC_DIM_ALPHA)
    val look = AodLyricLook(
        mainFont = TitleFont,
        mainColor = LockTitleColor,
        secondaryFont = ArtistFont,
        secondaryColor = unsungColor,
        lineGap = NotificationMediaAodLyricHooker.LOCK_SCREEN_AOD_LINE_GAP_DP.dp,
        nextBackingColor = unsungColor,
    )
    val cover = rememberPreviewCover(song, MediaCardPreviewArt::sampleCover)
    Box(modifier = Modifier.fillMaxWidth().padding(horizontal = LockCardMargin, vertical = 28.dp)) {
        Box(
            modifier = Modifier
                .width(LockCardWidth)
                .heightIn(min = LockCardMinHeight)
                .squircleClip(cornerRadius = LockCardCorner)
                .squircleBackground(color = LockCardEstimatedColor, cornerRadius = LockCardCorner),
        ) {
            Box(modifier = Modifier.offset(16.dp, 16.dp).size(CoverSize)) {
                Image(
                    bitmap = cover,
                    contentDescription = null,
                    modifier = Modifier
                        .size(CoverSize)
                        .clip(RoundedCornerShape(CoverRadius))
                        .border(1.dp, CoverBorder, RoundedCornerShape(CoverRadius)),
                )
                AppBadge(
                    visible = true,
                    packageName = song.packageName,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 4.dp, bottom = 4.dp),
                )
            }
            Column(modifier = Modifier.offset(LockTextStart, 21.dp).width(LockCardWidth - LockTextStart - LockTextEnd)) {
                Text(
                    text = song.title,
                    color = LockTitleColor,
                    fontSize = 18.sp,
                    fontFamily = TitleFont,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = song.artist,
                    color = LockArtistColor.copy(alpha = LockArtistColor.alpha * 0.8f),
                    fontSize = 12.sp,
                    fontFamily = ArtistFont,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            DeviceSwitchGlyph(
                color = Color.White,
                modifier = Modifier.offset(LockCardWidth - 25.dp - LockSwitchSize, 23.dp).size(LockSwitchSize),
            )
            // 歌词顶 = 封面底（16 + 52.5）+ LOCK_SCREEN_AOD_TOP_GAP_DP；左右与封面对齐再往里 1dp；
            // 卡片高 = max(138dp, 歌词底 + LOCK_SCREEN_AOD_BOTTOM_GAP_DP)。
            val sideInset = 16.dp + NotificationMediaAodLyricHooker.LOCK_SCREEN_AOD_SIDE_MARGIN_EXTRA_DP.dp
            Box(
                modifier = Modifier.padding(
                    top = 16.dp + CoverSize + NotificationMediaAodLyricHooker.LOCK_SCREEN_AOD_TOP_GAP_DP.dp,
                    start = sideInset,
                    end = sideInset,
                    bottom = NotificationMediaAodLyricHooker.LOCK_SCREEN_AOD_BOTTOM_GAP_DP.dp,
                ),
            ) {
                AodLyricRows(state, look, song)
            }
        }
    }
}

// ============================================================================
// 全屏 Standby：与运行时共享 StandbyAodPolicy 的画布比例、圆角、字号缩放、逐级模糊与透明度
// ============================================================================

@Composable
private fun LockScreenStandbyScreen(
    state: AodSettingsState,
    song: PreviewSong,
    isPortrait: Boolean = false,
    portraitFraction: Float = if (isPortrait) 1f else 0f,
) {
    val context = LocalContext.current
    val coverBitmap = remember(song.cover) { song.cover ?: MediaCardPreviewArt.sampleCover() }
    val coverImage = remember(coverBitmap) { coverBitmap.asImageBitmap() }
    val flowArtwork = remember(coverBitmap) { MediaFlowArtwork.prepare(coverBitmap, blur = false) }
    val flowRenderer = remember(flowArtwork) {
        flowArtwork?.let { AppleLyricsFlowRenderer(context, it) }
    }
    DisposableEffect(flowRenderer) {
        onDispose { flowRenderer?.release() }
    }

    val p = portraitFraction.coerceIn(0f, 1f)
    val landscapeW = StandbyAodPolicy.REFERENCE_LANDSCAPE_WIDTH_DP
    val landscapeH = StandbyAodPolicy.REFERENCE_LANDSCAPE_HEIGHT_DP
    val canvasWidth = StandbyAodPolicy.lerp(landscapeW, landscapeH, p).dp
    val canvasHeight = StandbyAodPolicy.lerp(landscapeH, landscapeW, p).dp
    val targetFullHeightCover = StandbyAodPolicy.shouldUseFullHeightFadeStyleInPreview(state.standbyAnimatedCoverMode)
    val fullHeightFraction by animateFloatAsState(
        targetValue = if (targetFullHeightCover) 1f else 0f,
        animationSpec = tween(
            durationMillis = StandbyAodPolicy.FULL_HEIGHT_STYLE_TRANSITION_DURATION_MS.toInt(),
            easing = CubicBezierEasing(
                StandbyAodPolicy.FULL_HEIGHT_STYLE_EASE_X1,
                StandbyAodPolicy.FULL_HEIGHT_STYLE_EASE_Y1,
                StandbyAodPolicy.FULL_HEIGHT_STYLE_EASE_X2,
                StandbyAodPolicy.FULL_HEIGHT_STYLE_EASE_Y2,
            ),
        ),
        label = "standby_preview_full_height",
    )
    val previewCoverAspectRatio = if (
        !coverBitmap.isRecycled && coverBitmap.width > 0 && coverBitmap.height > 0
    ) {
        coverBitmap.width.toFloat() / coverBitmap.height.toFloat()
    } else {
        1f
    }
    val previewIsAnimatedSource = state.standbyAnimatedCoverMode ==
        RootConstants.AOD_STANDBY_ANIMATED_COVER_ON
    val landscapeMetrics = StandbyAodPolicy.resolveLayoutMetrics(
        canvasWidth = landscapeW,
        canvasHeight = landscapeH,
        cutoutLeft = 0f,
        cutoutRight = 0f,
        density = 1f,
        fullHeightFraction = fullHeightFraction,
        coverAspectRatio = previewCoverAspectRatio,
        isAnimatedCoverSource = previewIsAnimatedSource,
    )
    val portraitMetrics = StandbyAodPolicy.resolveLayoutMetrics(
        canvasWidth = landscapeH,
        canvasHeight = landscapeW,
        cutoutLeft = 0f,
        cutoutRight = 0f,
        density = 1f,
        fullHeightFraction = fullHeightFraction,
        coverAspectRatio = previewCoverAspectRatio,
        isAnimatedCoverSource = previewIsAnimatedSource,
    )
    val metrics = when {
        p <= 0.0001f -> landscapeMetrics
        p >= 0.9999f -> portraitMetrics
        else -> com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyLayoutMetrics(
            coverLeft = StandbyAodPolicy.lerp(landscapeMetrics.coverLeft, portraitMetrics.coverLeft, p),
            coverTop = StandbyAodPolicy.lerp(landscapeMetrics.coverTop, portraitMetrics.coverTop, p),
            coverSide = StandbyAodPolicy.lerp(landscapeMetrics.coverSide, portraitMetrics.coverSide, p),
            rightPanelLeft = StandbyAodPolicy.lerp(landscapeMetrics.rightPanelLeft, portraitMetrics.rightPanelLeft, p),
            rightPanelTop = StandbyAodPolicy.lerp(landscapeMetrics.rightPanelTop, portraitMetrics.rightPanelTop, p),
            rightPanelRight = StandbyAodPolicy.lerp(landscapeMetrics.rightPanelRight, portraitMetrics.rightPanelRight, p),
            rightPanelBottom = StandbyAodPolicy.lerp(landscapeMetrics.rightPanelBottom, portraitMetrics.rightPanelBottom, p),
            coverWidth = StandbyAodPolicy.lerp(landscapeMetrics.coverWidth, portraitMetrics.coverWidth, p),
            coverCoreWidth = StandbyAodPolicy.lerp(landscapeMetrics.coverCoreWidth, portraitMetrics.coverCoreWidth, p),
            leftBlurWidth = StandbyAodPolicy.lerp(landscapeMetrics.leftBlurWidth, portraitMetrics.leftBlurWidth, p),
            coverCoreLeftOffset = StandbyAodPolicy.lerp(landscapeMetrics.coverCoreLeftOffset, portraitMetrics.coverCoreLeftOffset, p),
            coverCoreHeight = StandbyAodPolicy.lerp(landscapeMetrics.coverCoreHeight, portraitMetrics.coverCoreHeight, p),
            bottomBlurHeight = StandbyAodPolicy.lerp(landscapeMetrics.bottomBlurHeight, portraitMetrics.bottomBlurHeight, p),
            isPortraitLayout = p >= 0.5f,
            isStaticFullHeightCover = if (p >= 0.5f) {
                portraitMetrics.isStaticFullHeightCover
            } else {
                landscapeMetrics.isStaticFullHeightCover
            },
        )
    }
    val noLyricSample = LocalStandbyNoLyricPreviewSample.current
    val isMinimalTarget = noLyricSample?.enabled == true &&
        StandbyNoLyricPolicy.sanitizeStyle(state.standbyNoLyricStyle) ==
        RootConstants.STANDBY_NO_LYRIC_STYLE_MINIMAL
    val transitionP = when {
        noLyricSample?.transitionProgress != null -> noLyricSample.transitionProgress.coerceIn(0f, 1f)
        isMinimalTarget -> 1f
        else -> 0f
    }
    val transitionFrame = StandbyNoLyricPolicy.evaluateTransitionFrame(
        progress = transitionP,
        density = 1f,
    )
    var portraitMinimalInfoHeightDp by remember { mutableFloatStateOf(0f) }
    val portraitNoLyricPlan = if (noLyricSample != null && transitionFrame.progress > 0f) {
        val estimatedInfoH = if (portraitMinimalInfoHeightDp > 0f) {
            portraitMinimalInfoHeightDp
        } else {
            estimatePortraitPlanAInfoHeightDp(
                clockEnabled = StandbyClockPolicy.isClockEnabled(state.standbyClockMode),
                hasDate = state.standbyClockExtraFlags != 0,
                widgets = state.standbyNoLyricWidgets,
                hasIcons = noLyricSample.notificationCount > 0,
                hasNextPreview = noLyricSample.nextSongPreviewText.isNotBlank(),
            )
        }
        StandbyNoLyricPolicy.resolvePortraitNoLyricPlanA(
            metrics = metrics,
            canvasHeight = canvasHeight.value,
            density = 1f,
            fullHeightFraction = fullHeightFraction,
            planFraction = transitionFrame.progress,
            infoHeightPx = estimatedInfoH,
        )
    } else {
        null
    }
    val coverLeftDp = portraitNoLyricPlan?.coverLeft ?: metrics.coverLeft
    val coverTopDp = portraitNoLyricPlan?.coverTop ?: metrics.coverTop
    val coverWidthDp = portraitNoLyricPlan?.coverWidth ?: metrics.coverWidth
    val coverSideDp = portraitNoLyricPlan?.coverHeight ?: metrics.coverSide
    val coverCoreWidthDp = portraitNoLyricPlan?.coverWidth ?: metrics.coverCoreWidth
    val coverCoreHeightDp = portraitNoLyricPlan?.coverHeight ?: metrics.coverCoreHeight
    val coverCoreLeftOffsetDp = if (portraitNoLyricPlan != null) 0f else metrics.coverCoreLeftOffset
    val coverSide = coverSideDp.dp
    val coverCoreHeight = coverCoreHeightDp.coerceIn(1f, coverSideDp).dp
    val landscapeCornerPx = StandbyAodPolicy.resolveCoverCornerRadiusPx(
        coverSidePx = minOf(landscapeMetrics.coverCoreWidth, landscapeMetrics.coverCoreHeight),
        fullHeightFraction = fullHeightFraction,
        isPortraitLayout = false,
    )
    val portraitCornerPx = StandbyAodPolicy.resolveCoverCornerRadiusPx(
        coverSidePx = minOf(coverCoreWidthDp, coverCoreHeightDp),
        fullHeightFraction = fullHeightFraction,
        isPortraitLayout = true,
    )
    val coverCorner = StandbyAodPolicy.lerp(landscapeCornerPx, portraitCornerPx, p).dp
    val coverElevation = (
        StandbyAodPolicy.COVER_SHADOW_ELEVATION_DP *
            StandbyAodPolicy.resolveCoverElevationFraction(fullHeightFraction)
    ).dp
    val orientationFadeEnvelope = when {
        p <= 0.001f || p >= 0.999f -> 1f
        p < 0.5f -> (1f - p / 0.5f).coerceIn(0f, 1f)
        else -> ((p - 0.5f) / 0.5f).coerceIn(0f, 1f)
    }
    val fadeFraction = StandbyAodPolicy.resolveCoverFadeFraction(fullHeightFraction) * orientationFadeEnvelope
    val orientationContentPulse = sin(p * PI).toFloat().coerceIn(0f, 1f)
    val orientationContentAlpha = 1f - 0.65f * orientationContentPulse
    val orientationContentScale = 1f - 0.04f * orientationContentPulse
    val density = LocalDensity.current
    val coverWidthPx = with(density) { coverWidthDp.dp.toPx() }
    val coverHeightPx = with(density) { coverSideDp.dp.toPx() }
    val coverCoreLeftPx = with(density) { coverCoreLeftOffsetDp.dp.toPx() }
    val coverCoreWidthPx = with(density) { coverCoreWidthDp.dp.toPx() }
    val coverCoreHeightPx = with(density) { coverCoreHeightDp.dp.toPx() }
    val coverCornerPx = with(density) { coverCorner.toPx() }
    val leftBlurWidthPx = with(density) { metrics.leftBlurWidth.dp.toPx() }
    val quantizedFade = StandbyCoverFadeEffect.quantizeFadeFraction(fadeFraction)
    val progressiveRenderEffect = remember(
        coverWidthPx,
        coverHeightPx,
        coverCoreLeftPx,
        coverCoreWidthPx,
        coverCoreHeightPx,
        coverCornerPx,
        leftBlurWidthPx,
        quantizedFade,
        metrics.isPortraitLayout,
        metrics.isStaticFullHeightCover,
    ) {
        StandbyCoverFadeEffect.buildHardwareProgressiveFadeEffect(
            widthPx = coverWidthPx,
            heightPx = coverHeightPx,
            coreLeftPx = coverCoreLeftPx,
            coreWidthPx = coverCoreWidthPx,
            leftBlurWidthPx = leftBlurWidthPx,
            fadeFraction = quantizedFade,
            clipCornerRadiusPx = coverCornerPx,
            verticalFade = metrics.isPortraitLayout,
            coreBottomPx = coverCoreHeightPx,
            isStaticCover = metrics.isStaticFullHeightCover,
        )?.asComposeRenderEffect()
    }

    fun assembleStandbyContent(
        text: String,
        translation: String,
        roma: String,
        alignedRight: Boolean,
        groupVocals: Boolean,
    ): AodLyricContent = AodMediaLyricPolicy.assembleContent(
        main = text,
        translation = translation,
        backing = null,
        backingTranslation = null,
        roma = roma,
        next = null,
        showNext = false,
        mainAlignedRight = alignedRight,
        mainGroupVocals = groupVocals,
        duetLyrics = state.duetLyrics,
        centerNonDuetSong = false,
        centerGroupVocals = state.centerGroupVocals,
        translationDisplayMode = state.translationDisplayMode,
        translationFallback = state.translationFallback,
        defaultNonDuetAlignment = AodLyricAlignment.LEFT,
    )
    val prevContents = song.prevLyrics
        .map { assembleStandbyContent(it.text, it.translation, it.roma, it.alignedRight, it.groupVocals) }
        .filter { it.main.isNotBlank() }
    val content = assembleStandbyContent(
        text = song.lyric,
        translation = song.translation,
        roma = song.roma,
        alignedRight = song.lyricAlignedRight,
        groupVocals = song.lyricGroupVocals,
    )
    val nextContents = song.nextLyrics
        .map { assembleStandbyContent(it.text, it.translation, it.roma, it.alignedRight, it.groupVocals) }
        .filter { it.main.isNotBlank() }
    val hasPrevLines = prevContents.isNotEmpty()
    val mainSp = StandbyAodPolicy.standbyMainTextSizeSp(state.mainTextSize).sp
    val translationSp = StandbyAodPolicy.standbyTranslationTextSizeSp(state.translationTextSize).sp
    val activeLook = AodLyricLook(
        mainFont = TitleFont,
        mainColor = Color.White,
        secondaryFont = ArtistFont,
        secondaryColor = Color(StandbyAodPolicy.TRANSLATION_TEXT_COLOR_ARGB),
        lineGap = StandbyAodPolicy.LYRIC_INNER_LINE_GAP_DP.dp,
    )
    val clockOverride = LocalStandbyPreviewClockMillis.current
    var previewTimeMillis by remember(clockOverride) {
        mutableLongStateOf(clockOverride?.invoke() ?: System.currentTimeMillis())
    }
    val clockEnabled = StandbyClockPolicy.isClockEnabled(state.standbyClockMode)
    LaunchedEffect(clockOverride, clockEnabled, state.standbyClockShowSeconds) {
        if (!clockEnabled) return@LaunchedEffect
        if (clockOverride != null) {
            previewTimeMillis = clockOverride()
            return@LaunchedEffect
        }
        while (true) {
            val now = System.currentTimeMillis()
            previewTimeMillis = now
            delay(StandbyClockPolicy.delayUntilNextTickMillis(now, state.standbyClockShowSeconds))
        }
    }
    val activeLocale = StandbyClockPolicy.resolveLocale(
        LocalConfiguration.current.locales.takeIf { !it.isEmpty }?.get(0),
    )
    val is24HourFormat = LocalStandbyPreviewIs24Hour.current ?: DateFormat.is24HourFormat(context)
    val clockDisplay = StandbyClockPolicy.formatClockDisplay(
        timeMillis = previewTimeMillis,
        clockMode = state.standbyClockMode,
        showSeconds = state.standbyClockShowSeconds,
        extraFlags = state.standbyClockExtraFlags,
        is24HourFormat = is24HourFormat,
        locale = activeLocale,
    )

    val sampleAppName = stringResource(R.string.sample_aod_standby_notification_app)
    val sampleNotificationTitle = stringResource(R.string.sample_aod_standby_notification_title)
    val sampleNotificationBody = stringResource(R.string.sample_aod_standby_notification_body)
    val previewCandidate = remember(sampleAppName, sampleNotificationTitle, sampleNotificationBody) {
        StandbyNotificationCandidate(
            key = "standby_notification_preview",
            packageName = context.packageName,
            appName = sampleAppName,
            title = sampleNotificationTitle,
            text = sampleNotificationBody,
            isMessagingStyle = true,
            hasAvatarIcon = true,
        )
    }
    val previewNotificationPlaying = state.isStandbyNotificationPreviewPlaying &&
        StandbyNotificationPolicy.isEnabled(state.standbyNotificationMode)
    val previewPayload = remember(
        state.standbyNotificationMode,
        previewCandidate,
        activeLocale,
    ) {
        StandbyNotificationPolicy.buildPayload(
            mode = state.standbyNotificationMode,
            candidate = previewCandidate,
            locale = activeLocale,
        )
    }
    val portraitSingleStageDetails = StandbyNotificationPolicy.usesPortraitSingleStageDetails(
        isPortrait = canvasHeight.value > canvasWidth.value,
        mode = previewPayload.mode,
    )
    val previewTimeline = remember(previewPayload.supportsStageTwo, portraitSingleStageDetails) {
        StandbyNotificationPolicy.buildTimeline(
            supportsStageTwo = previewPayload.supportsStageTwo,
            portraitSingleStageDetails = portraitSingleStageDetails,
        )
    }
    var previewNotificationElapsedMs by remember { mutableFloatStateOf(0f) }
    val notificationElapsedOverride = LocalStandbyNotificationPreviewElapsedMs.current
    LaunchedEffect(
        previewNotificationPlaying,
        state.standbyNotificationPreviewGeneration,
        previewTimeline.totalDurationMs,
        notificationElapsedOverride,
    ) {
        if (!previewNotificationPlaying) {
            previewNotificationElapsedMs = 0f
            return@LaunchedEffect
        }
        if (notificationElapsedOverride != null) {
            previewNotificationElapsedMs = notificationElapsedOverride.coerceIn(
                0f,
                previewTimeline.totalDurationMs.toFloat(),
            )
            return@LaunchedEffect
        }
        previewNotificationElapsedMs = 0f
        val startNanos = withFrameNanos { it }
        while (true) {
            val nowNanos = withFrameNanos { it }
            val elapsed = (nowNanos - startNanos) / 1_000_000f
            if (elapsed >= previewTimeline.totalDurationMs.toFloat()) {
                previewNotificationElapsedMs = 0f
                state.stopStandbyNotificationPreview()
                break
            }
            previewNotificationElapsedMs = elapsed
        }
    }
    val notificationLayout = remember(
        canvasWidth.value,
        canvasHeight.value,
        previewPayload.shortSubtitle.isNotEmpty(),
        portraitSingleStageDetails,
    ) {
        StandbyNotificationPolicy.resolveLayout(
            canvasWidth = canvasWidth.value,
            canvasHeight = canvasHeight.value,
            cutoutLeft = 0f,
            cutoutRight = 0f,
            density = 1f,
            hasSubtitle = previewPayload.shortSubtitle.isNotEmpty(),
            portraitSingleStageDetails = portraitSingleStageDetails,
        )
    }
    val notificationFrame = if (previewNotificationPlaying) {
        StandbyNotificationPolicy.evaluateFrame(
            elapsedMs = previewNotificationElapsedMs,
            timeline = previewTimeline,
            layout = notificationLayout,
            density = 1f,
        )
    } else {
        StandbyNotificationFrame.INACTIVE
    }
    val isBlurActive = notificationFrame.active && notificationFrame.blurRadiusDp > 0.1f
    val backgroundBlurModifier = if (isBlurActive) {
        Modifier.blur(notificationFrame.blurRadiusDp.dp, BlurredEdgeTreatment.Rectangle)
    } else {
        Modifier
    }
    val foregroundBlurModifier = if (isBlurActive) {
        Modifier.blur(notificationFrame.blurRadiusDp.dp, BlurredEdgeTreatment.Unbounded)
    } else {
        Modifier
    }
    val heroNotificationScale = StandbyAodPolicy.resolveNotificationHeroScale(
        underlayScale = notificationFrame.underlayScale,
        fullHeightFraction = fullHeightFraction,
    )
    val heroClampBlur = StandbyAodPolicy.shouldUseClampNotificationHeroBlur(fullHeightFraction)
    val heroBlurModifier = if (isBlurActive) {
        Modifier.blur(
            notificationFrame.blurRadiusDp.dp,
            if (heroClampBlur) BlurredEdgeTreatment.Rectangle else BlurredEdgeTreatment.Unbounded,
        )
    } else {
        Modifier
    }

    Box(
        modifier = Modifier
            .size(canvasWidth, canvasHeight)
            .background(Color.Black)
            .testTag(AOD_STANDBY_PREVIEW_TEST_TAG),
    ) {
        // 流光背景层：保持 1.0f 原尺寸不缩放，仅就地应用 Clamp 模糊，避免缩进露出四周黑边
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(backgroundBlurModifier)
                .drawBehind {
                    drawRect(Color.Black)
                    val renderer = flowRenderer ?: return@drawBehind
                    drawIntoCanvas { canvas ->
                        renderer.draw(
                            canvas = canvas.nativeCanvas,
                            width = size.width.roundToInt().coerceAtLeast(1),
                            height = size.height.roundToInt().coerceAtLeast(1),
                            seconds = STANDBY_PREVIEW_FLOW_SECONDS,
                            fraction = 1f,
                            tone = MediaFlowTone.DARK,
                        )
                    }
                },
        )
        // 专辑封面层：全高贴边态保持 1.0f 与 Rectangle(Clamp) 模糊不内缩撕边，标准圆角卡随景深退远
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (notificationFrame.active && heroNotificationScale != 1f) {
                        Modifier.graphicsLayer {
                            scaleX = heroNotificationScale
                            scaleY = heroNotificationScale
                        }
                    } else {
                        Modifier
                    },
                )
                .then(heroBlurModifier),
        ) {
            val coverShape = RoundedCornerShape(coverCorner)
            val coverOuterModifier = Modifier
                .offset(x = coverLeftDp.dp, y = coverTopDp.dp)
                .size(width = coverWidthDp.dp, height = coverSide)
                .let { base ->
                    if (coverElevation > 0.1.dp) {
                        base.shadow(coverElevation, coverShape)
                    } else {
                        base
                    }
                }
                .let { base ->
                    when {
                        progressiveRenderEffect != null -> {
                            base.graphicsLayer {
                                if (coverCorner > 0.25.dp) {
                                    clip = true
                                    shape = coverShape
                                }
                                renderEffect = progressiveRenderEffect
                            }
                        }
                        fadeFraction > 0.001f -> {
                            val (positions, alphas) = if (metrics.isPortraitLayout) {
                                StandbyAodPolicy.resolveVerticalBottomFadeEffectiveAlphas(
                                    fadeFraction = fadeFraction,
                                    totalHeightPx = coverHeightPx,
                                    coreHeightPx = coverCoreHeightPx,
                                    hasStaticOutwardBleed = coverHeightPx > coverCoreHeightPx + 0.5f ||
                                        metrics.isStaticFullHeightCover,
                                )
                            } else {
                                StandbyAodPolicy.resolveHorizontalFadeEffectiveAlphas(
                                    fadeFraction = fadeFraction,
                                    totalWidthPx = coverWidthPx,
                                    coreWidthPx = coverCoreWidthPx,
                                    coreLeftPx = coverCoreLeftPx,
                                    isStaticCover = metrics.isStaticFullHeightCover,
                                )
                            }
                            val fallbackStops = Array(positions.size) { index ->
                                positions[index] to Color.White.copy(alpha = alphas[index])
                            }
                            base
                                .graphicsLayer {
                                    if (coverCorner > 0.25.dp) {
                                        clip = true
                                        shape = coverShape
                                    }
                                    compositingStrategy = CompositingStrategy.Offscreen
                                }
                                .drawWithContent {
                                    drawContent()
                                    drawRect(
                                        brush = if (metrics.isPortraitLayout) {
                                            Brush.verticalGradient(
                                                colorStops = fallbackStops,
                                                startY = 0f,
                                                endY = size.height,
                                            )
                                        } else {
                                            Brush.horizontalGradient(
                                                colorStops = fallbackStops,
                                                startX = 0f,
                                                endX = size.width,
                                            )
                                        },
                                        blendMode = BlendMode.DstIn,
                                    )
                                }
                        }
                        coverCorner > 0.25.dp -> base.clip(coverShape)
                        else -> base
                    }
                }
            Box(modifier = coverOuterModifier) {
                val usePortraitMirror = metrics.isPortraitLayout &&
                    fullHeightFraction > 0.001f &&
                    !coverBitmap.isRecycled &&
                    coverBitmap.width > 0 &&
                    coverBitmap.height > 0
                if (usePortraitMirror) {
                    val mirrorPaint = remember(coverBitmap) {
                        android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
                    }
                    val mirrorShader = remember(coverBitmap) {
                        android.graphics.BitmapShader(
                            coverBitmap,
                            android.graphics.Shader.TileMode.CLAMP,
                            android.graphics.Shader.TileMode.CLAMP,
                        )
                    }
                    val mirrorMatrix = remember { android.graphics.Matrix() }
                    val fitFraction = fullHeightFraction *
                        StandbyAodPolicy.resolveCoverCoreExpandFraction(1f, fullHeightFraction)
                    val drawMirroredCover: DrawScope.() -> Unit = {
                        val fit = portraitCoverFit(
                            width = size.width,
                            height = size.height,
                            bitmapWidth = coverBitmap.width.toFloat(),
                            bitmapHeight = coverBitmap.height.toFloat(),
                            visibleWidth = coverCoreWidthPx.coerceAtMost(size.width),
                            visibleHeight = coverCoreHeightPx.coerceAtMost(size.height),
                            fraction = fitFraction,
                        )
                        mirrorMatrix.setScale(fit.scale, fit.scale)
                        mirrorMatrix.postTranslate(fit.left, fit.top)
                        mirrorShader.setLocalMatrix(mirrorMatrix)
                        mirrorPaint.shader = mirrorShader
                        drawIntoCanvas { canvas ->
                            canvas.nativeCanvas.drawRect(0f, 0f, size.width, size.height, mirrorPaint)
                        }
                    }
                    if (progressiveRenderEffect == null && fadeFraction > 0.001f) {
                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .blur(18.dp, BlurredEdgeTreatment.Rectangle),
                            onDraw = drawMirroredCover,
                        )
                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                                .drawWithContent {
                                    drawContent()
                                    val (positions, alphas) = StandbyAodPolicy.resolveVerticalBottomFadeEffectiveAlphas(
                                        fadeFraction = fadeFraction,
                                        totalHeightPx = size.height,
                                        coreHeightPx = coverCoreHeightPx.coerceAtMost(size.height),
                                        hasStaticOutwardBleed = size.height > coverCoreHeightPx + 0.5f ||
                                            metrics.isStaticFullHeightCover,
                                    )
                                    val stops = Array(positions.size) { index ->
                                        positions[index] to Color.Black.copy(alpha = alphas[index])
                                    }
                                    drawRect(
                                        brush = Brush.verticalGradient(*stops),
                                        blendMode = BlendMode.DstIn,
                                    )
                                },
                            onDraw = drawMirroredCover,
                        )
                    } else {
                        Canvas(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .offset(x = coverCoreLeftOffsetDp.dp)
                                .size(width = coverCoreWidthDp.dp, height = coverCoreHeight),
                            onDraw = drawMirroredCover,
                        )
                    }
                } else {
                    Image(
                        bitmap = coverImage,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .offset(x = coverCoreLeftOffsetDp.dp)
                            .size(width = coverCoreWidthDp.dp, height = coverCoreHeight),
                    )
                }
            }
        }
        // 右侧信息区前景层：通知激活时围绕画布中心做景深退远并应用无边界模糊
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (notificationFrame.active) {
                        Modifier.graphicsLayer {
                            scaleX = notificationFrame.underlayScale
                            scaleY = notificationFrame.underlayScale
                        }
                    } else {
                        Modifier
                    },
                )
                .then(foregroundBlurModifier),
        ) {
            Column(
                verticalArrangement = Arrangement.Top,
                modifier = Modifier
                    .offset(x = metrics.rightPanelLeft.dp, y = metrics.rightPanelTop.dp)
                    .size(metrics.rightPanelWidth.dp, metrics.rightPanelHeight.dp)
                    .then(
                        if (orientationContentPulse > 0.001f) {
                            Modifier.graphicsLayer {
                                alpha = orientationContentAlpha
                                scaleX = orientationContentScale
                                scaleY = orientationContentScale
                            }
                        } else {
                            Modifier
                        },
                    ),
            ) {
            if (transitionFrame.normalHeaderAlpha > 0.001f) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = transitionFrame.normalHeaderAlpha },
            ) {
                Text(
                    text = song.title,
                    color = Color(StandbyAodPolicy.TITLE_COLOR_ARGB),
                    fontSize = StandbyAodPolicy.TITLE_TEXT_SIZE_SP.sp,
                    fontFamily = TitleFont,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .alignByBaseline(),
                )
                if (clockDisplay.visible) {
                    Spacer(modifier = Modifier.width(StandbyAodPolicy.HEADER_SONG_TO_CLOCK_GAP_DP.dp))
                    val annotatedTime = remember(clockDisplay.time) {
                        buildStandbyClockAnnotatedString(clockDisplay.time)
                    }
                    Text(
                        text = annotatedTime,
                        color = Color(StandbyAodPolicy.CLOCK_COLOR_ARGB),
                        fontSize = StandbyAodPolicy.CLOCK_TEXT_SIZE_SP.sp,
                        fontFamily = TitleFont,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        style = TextStyle(
                            fontFeatureSettings = StandbyAodPolicy.CLOCK_FONT_FEATURE_SETTINGS,
                        ),
                        modifier = Modifier.alignByBaseline(),
                    )
                }
            }
            val hasArtist = song.artist.isNotEmpty()
            val hasExtra = clockDisplay.visible && clockDisplay.extraText.isNotEmpty()
            if (hasArtist || hasExtra) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = StandbyAodPolicy.TITLE_TO_ARTIST_GAP_DP.dp)
                        .graphicsLayer { alpha = transitionFrame.normalHeaderAlpha },
                    horizontalArrangement = Arrangement.End,
                ) {
                    if (hasArtist) {
                        Text(
                            text = song.artist,
                            color = Color(StandbyAodPolicy.ARTIST_COLOR_ARGB),
                            fontSize = StandbyAodPolicy.ARTIST_TEXT_SIZE_SP.sp,
                            fontFamily = ArtistFont,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .alignByBaseline(),
                        )
                    }
                    if (hasExtra) {
                        if (hasArtist) {
                            Spacer(modifier = Modifier.width(StandbyAodPolicy.HEADER_SONG_TO_CLOCK_GAP_DP.dp))
                        }
                        Text(
                            text = clockDisplay.extraText,
                            color = Color(StandbyAodPolicy.CLOCK_EXTRA_COLOR_ARGB),
                            fontSize = StandbyAodPolicy.CLOCK_EXTRA_TEXT_SIZE_SP.sp,
                            fontFamily = ArtistFont,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(
                                fontFeatureSettings = StandbyAodPolicy.CLOCK_FONT_FEATURE_SETTINGS,
                            ),
                            modifier = Modifier.alignByBaseline(),
                        )
                    }
                }
            }
            }
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (transitionFrame.lyricsAlpha > 0.001f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(top = StandbyAodPolicy.HEADER_TO_LYRICS_GAP_DP.dp)
                            .graphicsLayer {
                                alpha = transitionFrame.lyricsAlpha
                                translationY = transitionFrame.lyricsTranslationY.dp.toPx()
                            }
                            .clipToBounds()
                            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                            .drawWithContent {
                        drawContent()
                        val topStartColor = if (hasPrevLines) Color.Transparent else Color.Black
                        val topFade = StandbyAodPolicy.LYRIC_TOP_FADE_FRACTION
                        val bottomStart = (1f - StandbyAodPolicy.LYRIC_BOTTOM_FADE_FRACTION)
                            .coerceAtLeast(topFade)
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to topStartColor,
                                topFade to Color.Black,
                                bottomStart to Color.Black,
                                1f to Color.Transparent,
                            ),
                            blendMode = BlendMode.DstIn,
                        )
                    },
            ) {
                StandbyLyricsColumnLayout(currentItemIndex = prevContents.size) {
                    prevContents.forEachIndexed { index, prevContent ->
                        val distance = prevContents.size - index
                        StandbyPreviewLine(
                            text = prevContent.main,
                            translationText = prevContent.translation,
                            swapTranslation = state.swapTranslation,
                            distance = distance,
                            state = state,
                            alignment = prevContent.mainAlignment,
                            style = TextStyle(
                                color = Color.White,
                                fontFamily = TitleFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = mainSp,
                            ),
                            translationStyle = TextStyle(
                                color = Color.White,
                                fontFamily = activeLook.secondaryFont,
                                fontSize = translationSp,
                            ),
                        )
                    }
                    StandbyActivePreviewEntry(
                        wordSync = state.standbyWordSyncEffect,
                        mainText = content.main.ifEmpty { song.lyric },
                        translationText = content.translation,
                        swapTranslation = state.swapTranslation,
                        alignment = content.mainAlignment,
                        mainStyle = mainStyle(activeLook, mainSp.value.roundToInt())
                            .copy(fontSize = mainSp, fontWeight = FontWeight.Bold),
                        translationStyle = TextStyle(
                            color = activeLook.secondaryColor,
                            fontFamily = activeLook.secondaryFont,
                            fontSize = translationSp,
                        ),
                    )
                    nextContents.forEachIndexed { index, nextContent ->
                        val distance = index + 1
                        StandbyPreviewLine(
                            text = nextContent.main,
                            translationText = nextContent.translation,
                            swapTranslation = state.swapTranslation,
                            distance = distance,
                            state = state,
                            alignment = nextContent.mainAlignment,
                            style = TextStyle(
                                color = Color.White,
                                fontFamily = TitleFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = mainSp,
                            ),
                            translationStyle = TextStyle(
                                color = Color.White,
                                fontFamily = activeLook.secondaryFont,
                                fontSize = translationSp,
                            ),
                        )
                    }
                }
            }
                }
            }
        }
            if (noLyricSample != null && transitionFrame.progress > 0f) {
                val safeBounds = StandbyNoLyricPolicy.resolveLandscapeMinimalSafeBounds(
                    metrics = metrics,
                    fullHeightFraction = fullHeightFraction,
                )
                Box(
                    modifier = Modifier
                        .offset(x = metrics.rightPanelLeft.dp, y = metrics.rightPanelTop.dp)
                        .size(metrics.rightPanelWidth.dp, metrics.rightPanelHeight.dp)
                        .then(
                            if (orientationContentPulse > 0.001f) {
                                Modifier.graphicsLayer {
                                    alpha = orientationContentAlpha
                                    scaleX = orientationContentScale
                                    scaleY = orientationContentScale
                                }
                            } else {
                                Modifier
                            },
                        ),
                    contentAlignment = when {
                        portraitNoLyricPlan != null -> Alignment.TopStart
                        metrics.isPortraitLayout -> Alignment.CenterStart
                        else -> Alignment.TopStart
                    },
                ) {
                    val infoTopOffsetDp = portraitNoLyricPlan?.let {
                        (it.infoTop - metrics.rightPanelTop).dp
                    } ?: 0.dp
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (portraitNoLyricPlan != null) {
                                    Modifier.offset(y = infoTopOffsetDp)
                                } else {
                                    Modifier
                                },
                            )
                            .onSizeChanged { size ->
                                if (metrics.isPortraitLayout && size.height > 0 && density.density > 0f) {
                                    portraitMinimalInfoHeightDp = size.height / density.density
                                }
                            },
                    ) {
                        StandbyMinimalProposalBPreview(
                            isPortrait = metrics.isPortraitLayout,
                            title = song.title,
                            artist = song.artist,
                            clockDisplay = clockDisplay,
                            widgets = state.standbyNoLyricWidgets,
                            sample = noLyricSample,
                            transitionFrame = transitionFrame,
                            panelHeightDp = metrics.rightPanelHeight,
                            safeTopDp = safeBounds.topOffsetPx,
                            safeBottomDp = safeBounds.bottomOffsetPx,
                        )
                    }
                }
            }
        }
        if (notificationFrame.active) {
            StandbyNotificationPreviewOverlay(
                canvasWidth = canvasWidth,
                payload = previewPayload,
                layout = notificationLayout,
                frame = notificationFrame,
                portraitSingleStageDetails = portraitSingleStageDetails,
            )
        }
    }
}

@Composable
private fun StandbyMinimalProposalBPreview(
    isPortrait: Boolean,
    title: String,
    artist: String,
    clockDisplay: StandbyClockDisplay,
    widgets: Int,
    sample: StandbyNoLyricPreviewSample,
    transitionFrame: StandbyNoLyricPolicy.TransitionFrame,
    panelHeightDp: Float = 0f,
    safeTopDp: Float = 0f,
    safeBottomDp: Float = panelHeightDp,
) {
    val m = StandbyNoLyricPolicy.resolveMinimalLayoutMetrics(isPortrait)
    val clean = StandbyNoLyricPolicy.sanitizeWidgets(widgets)
    val showRhythm = StandbyNoLyricPolicy.hasAudioRhythm(clean)
    val showProgress = StandbyNoLyricPolicy.hasProgressBar(clean)
    val showIcons = StandbyNoLyricPolicy.hasNotificationIcons(clean) && sample.notificationCount > 0
    val nextPreview = sample.nextSongPreviewText.trim()
    val hasDate = clockDisplay.visible && clockDisplay.extraText.isNotEmpty()
    val hasClockRow = clockDisplay.visible || showIcons
    val hasTrackRow = title.isNotEmpty() || artist.isNotEmpty() || showRhythm
    val heroScaleStart = (StandbyAodPolicy.CLOCK_TEXT_SIZE_SP / m.bigClockTextSizeSp).coerceIn(0.25f, 1f)
    val heroScale = StandbyAodPolicy.lerp(heroScaleStart, 1f, transitionFrame.morphFactor)
    val heroOffsetYDp = if (isPortrait) (1f - transitionFrame.morphFactor) * -14f else 0f
    val clockColor = Color(
        StandbyNoLyricPolicy.interpolateColorArgb(
            StandbyAodPolicy.CLOCK_COLOR_ARGB,
            StandbyAodPolicy.TITLE_COLOR_ARGB,
            transitionFrame.morphFactor,
        ),
    )
    val dateColor = Color(
        StandbyNoLyricPolicy.interpolateColorArgb(
            StandbyAodPolicy.CLOCK_EXTRA_COLOR_ARGB,
            StandbyNoLyricPolicy.MINIMAL_DATE_COLOR_ARGB,
            transitionFrame.morphFactor,
        ),
    )
    val titleColor = Color(
        StandbyNoLyricPolicy.interpolateColorArgb(
            StandbyAodPolicy.TITLE_COLOR_ARGB,
            StandbyNoLyricPolicy.MINIMAL_TITLE_COLOR_ARGB,
            transitionFrame.morphFactor,
        ),
    )
    val artistColor = Color(
        StandbyNoLyricPolicy.interpolateColorArgb(
            StandbyAodPolicy.ARTIST_COLOR_ARGB,
            StandbyNoLyricPolicy.MINIMAL_ARTIST_COLOR_ARGB,
            transitionFrame.morphFactor,
        ),
    )

    val iconsRowContent: @Composable () -> Unit = {
        Row(
            modifier = Modifier.height(StandbyNoLyricPolicy.NOTIFICATION_ICON_SIZE_DP.dp).graphicsLayer {
                alpha = transitionFrame.extrasAlpha
                translationY = transitionFrame.extrasTranslationY.dp.toPx()
            },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(StandbyNoLyricPolicy.NOTIFICATION_ICON_GAP_DP.dp),
        ) {
            val count = sample.notificationCount.coerceAtMost(StandbyNoLyricPolicy.MAX_VISIBLE_NOTIFICATION_ICONS)
            val samples = remember { intArrayOf(R.drawable.lyrictile, R.drawable.ic_github, R.drawable.translate_24px) }
            repeat(count) { idx ->
                Image(
                    painter = painterResource(samples[idx % samples.size]),
                    contentDescription = null,
                    modifier = Modifier.size(StandbyNoLyricPolicy.NOTIFICATION_ICON_SIZE_DP.dp),
                    colorFilter = ColorFilter.tint(Color.White),
                )
            }
            if (sample.overflowCount > 0) {
                Text(
                    text = "+${sample.overflowCount}",
                    color = Color(StandbyNoLyricPolicy.PROGRESS_TIME_COLOR_ARGB),
                    fontSize = StandbyNoLyricPolicy.PROGRESS_TIME_TEXT_SIZE_SP.sp,
                    fontFamily = ArtistFont,
                    maxLines = 1,
                    style = TextStyle(
                        fontFeatureSettings = StandbyAodPolicy.CLOCK_FONT_FEATURE_SETTINGS,
                    ),
                )
            }
        }
    }

    val trackAndWidgetsContent: @Composable () -> Unit = {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (hasTrackRow) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .graphicsLayer {
                                alpha = transitionFrame.heroSecondaryAlpha
                                translationY = heroOffsetYDp.dp.toPx()
                            },
                    ) {
                        if (title.isNotEmpty()) {
                            Text(
                                text = title,
                                color = titleColor,
                                fontSize = m.titleTextSizeSp.sp,
                                fontFamily = TitleFont,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (artist.isNotEmpty()) {
                            Text(
                                text = artist,
                                color = artistColor,
                                fontSize = StandbyNoLyricPolicy.MINIMAL_ARTIST_TEXT_SIZE_SP.sp,
                                fontFamily = ArtistFont,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = StandbyNoLyricPolicy.MINIMAL_TITLE_TO_ARTIST_GAP_DP.dp),
                            )
                        }
                    }
                    if (showRhythm) {
                        Spacer(modifier = Modifier.width(StandbyNoLyricPolicy.MINIMAL_TRACK_TO_RHYTHM_GAP_DP.dp))
                        val hDp = StandbyNoLyricPolicy.RHYTHM_BAR_HEIGHT_DP.dp
                        val wDp = (StandbyNoLyricPolicy.RHYTHM_BAR_HEIGHT_DP * 1.15f).dp
                        Box(
                            modifier = Modifier
                                .size(wDp, hDp)
                                .graphicsLayer {
                                    alpha = transitionFrame.extrasAlpha
                                    translationY = transitionFrame.extrasTranslationY.dp.toPx()
                                }
                                .drawBehind {
                                    val side = minOf(size.width, size.height)
                                    if (side <= 0f) return@drawBehind
                                    val scale = side / IslandRealRhythmGeometry.CANVAS_SIZE
                                    val ox = (size.width - side) / 2f
                                    val oy = (size.height - side) / 2f
                                    val barW = IslandRealRhythmGeometry.BAR_WIDTH * scale
                                    val corner = androidx.compose.ui.geometry.CornerRadius(barW / 2f, barW / 2f)
                                    for (i in 0 until IslandRealRhythmGeometry.BAR_COUNT) {
                                        val level = sample.rhythmLevels.getOrElse(i) { 0f }
                                        val barH = IslandRealRhythmGeometry.height(level) * scale
                                        val cx = ox + IslandRealRhythmGeometry.CENTER_X[i] * scale
                                        val cy = oy + IslandRealRhythmGeometry.CENTER_Y * scale
                                        drawRoundRect(
                                            brush = Brush.verticalGradient(
                                                colors = listOf(
                                                    Color(StandbyNoLyricPolicy.RHYTHM_BAR_COLOR_TOP_ARGB),
                                                    Color(StandbyNoLyricPolicy.RHYTHM_BAR_COLOR_BOTTOM_ARGB),
                                                ),
                                                startY = cy - barH / 2f,
                                                endY = cy + barH / 2f,
                                            ),
                                            topLeft = androidx.compose.ui.geometry.Offset(cx - barW / 2f, cy - barH / 2f),
                                            size = androidx.compose.ui.geometry.Size(barW, barH),
                                            cornerRadius = corner,
                                        )
                                    }
                                },
                        )
                    }
                }
            }
            if (showProgress) {
                val fraction = StandbyNoLyricPolicy.progressFraction(sample.positionMs, sample.durationMs)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = if (hasTrackRow) StandbyNoLyricPolicy.MINIMAL_TRACK_TO_PROGRESS_GAP_DP.dp else 0.dp)
                        .graphicsLayer {
                            alpha = transitionFrame.extrasAlpha
                            translationY = transitionFrame.extrasTranslationY.dp.toPx()
                        },
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(StandbyNoLyricPolicy.PROGRESS_BAR_HEIGHT_DP.dp)
                            .drawBehind {
                                val r = size.height / 2f
                                val corner = androidx.compose.ui.geometry.CornerRadius(r, r)
                                drawRoundRect(
                                    color = Color(StandbyNoLyricPolicy.PROGRESS_TRACK_COLOR_ARGB),
                                    cornerRadius = corner,
                                )
                                val fillW = StandbyNoLyricPolicy.resolveProgressFillWidthPx(
                                    trackWidthPx = size.width,
                                    trackHeightPx = size.height,
                                    fraction = fraction,
                                )
                                if (fillW > 0f) {
                                    drawRoundRect(
                                        color = Color(StandbyNoLyricPolicy.PROGRESS_FILL_COLOR_ARGB),
                                        size = androidx.compose.ui.geometry.Size(fillW, size.height),
                                        cornerRadius = corner,
                                    )
                                }
                            },
                    )
                    Layout(
                        modifier = Modifier.fillMaxWidth().padding(top = StandbyNoLyricPolicy.PROGRESS_TIME_TOP_GAP_DP.dp),
                        content = {
                            for (label in listOf(
                                StandbyNoLyricPolicy.formatTimeMs(sample.positionMs),
                                if (sample.durationMs > 0L) StandbyNoLyricPolicy.formatTimeMs(sample.durationMs) else "",
                                nextPreview,
                            )) {
                                Text(
                                    text = label,
                                    color = Color(StandbyNoLyricPolicy.PROGRESS_TIME_COLOR_ARGB),
                                    fontSize = StandbyNoLyricPolicy.PROGRESS_TIME_TEXT_SIZE_SP.sp,
                                    fontFamily = ArtistFont,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = TextStyle(fontFeatureSettings = StandbyAodPolicy.CLOCK_FONT_FEATURE_SETTINGS),
                                )
                            }
                        },
                    ) { children, constraints ->
                        val loose = constraints.copy(minWidth = 0)
                        val start = children[0].measure(loose)
                        val end = children[1].measure(loose)
                        val w = constraints.maxWidth
                        val space = (w - 2 * (maxOf(start.width, end.width) + 8.dp.roundToPx())).coerceAtLeast(0)
                        val middle = children[2].measure(loose.copy(maxWidth = space))
                        val h = maxOf(start.height, end.height, middle.height)
                        layout(w, h) {
                            start.placeRelative(0, (h - start.height) / 2)
                            middle.placeRelative((w - middle.width) / 2, (h - middle.height) / 2)
                            end.placeRelative(w - end.width, (h - end.height) / 2)
                        }
                    }
                }
            }
            if (!showProgress && nextPreview.isNotEmpty()) {
                Text(
                    text = nextPreview,
                    color = Color(StandbyNoLyricPolicy.NEXT_SONG_PREVIEW_COLOR_ARGB),
                    fontSize = StandbyNoLyricPolicy.NEXT_SONG_PREVIEW_TEXT_SIZE_SP.sp,
                    fontFamily = ArtistFont,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(
                            top = if (hasTrackRow || showProgress) {
                                StandbyNoLyricPolicy.NEXT_SONG_PREVIEW_TOP_GAP_DP.dp
                            } else {
                                0.dp
                            },
                        )
                        .graphicsLayer {
                            alpha = transitionFrame.extrasAlpha
                            translationY = transitionFrame.extrasTranslationY.dp.toPx()
                        },
                )
            }
        }
    }

    if (!isPortrait) {
        val topPad = safeTopDp.coerceAtLeast(0f)
        val bottomPad = (panelHeightDp - safeBottomDp).coerceAtLeast(0f)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = topPad.dp, bottom = bottomPad.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            if (hasClockRow) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (hasDate || showIcons) {
                        Column(
                            modifier = Modifier
                                .weight(1f, fill = false)
                                .padding(bottom = m.metaBottomPaddingDp.dp),
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(StandbyNoLyricPolicy.MINIMAL_DATE_TO_ICONS_GAP_DP.dp),
                        ) {
                            if (hasDate) {
                                Text(
                                    text = clockDisplay.extraText,
                                    color = dateColor,
                                    fontSize = StandbyNoLyricPolicy.MINIMAL_DATE_TEXT_SIZE_SP.sp,
                                    fontFamily = ArtistFont,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = TextStyle(
                                        fontFeatureSettings = StandbyAodPolicy.CLOCK_FONT_FEATURE_SETTINGS,
                                    ),
                                    modifier = Modifier.graphicsLayer {
                                        alpha = transitionFrame.heroSecondaryAlpha
                                    },
                                )
                            }
                            if (showIcons) {
                                iconsRowContent()
                            } else if (hasDate) {
                                Spacer(Modifier.height(StandbyNoLyricPolicy.NOTIFICATION_ICON_SIZE_DP.dp))
                            }
                        }
                        if (clockDisplay.visible) {
                            Spacer(modifier = Modifier.width(StandbyNoLyricPolicy.MINIMAL_CLOCK_TO_META_GAP_DP.dp))
                        }
                    }
                    if (clockDisplay.visible) {
                        val annotatedTime = remember(clockDisplay.time) {
                            buildStandbyClockAnnotatedString(clockDisplay.time)
                        }
                        Text(
                            text = annotatedTime,
                            color = clockColor,
                            fontSize = m.bigClockTextSizeSp.sp,
                            fontFamily = TitleFont,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            style = TextStyle(
                                fontFeatureSettings = StandbyAodPolicy.CLOCK_FONT_FEATURE_SETTINGS,
                                letterSpacing = (m.bigClockTextSizeSp * StandbyNoLyricPolicy.MINIMAL_BIG_CLOCK_LETTER_SPACING_EM).sp,
                            ),
                            modifier = Modifier.graphicsLayer {
                                alpha = transitionFrame.heroAlpha
                                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(1f, 0f)
                                scaleX = heroScale
                                scaleY = heroScale
                            },
                        )
                    }
                }
            } else {
                Spacer(modifier = Modifier.height(0.dp))
            }
            if (hasTrackRow || showProgress || nextPreview.isNotEmpty()) {
                trackAndWidgetsContent()
            }
        }
        return
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.Start,
    ) {
        if (hasClockRow) {
            // 竖屏方案 A：日期（及其右侧通知图标）位于大时钟正上方，整体左对齐。
            if (hasDate || showIcons) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(
                        StandbyNoLyricPolicy.PORTRAIT_NO_LYRIC_DATE_TO_ICONS_GAP_DP.dp,
                    ),
                    modifier = Modifier.graphicsLayer {
                        translationY = heroOffsetYDp.dp.toPx()
                    },
                ) {
                    if (hasDate) {
                        Text(
                            text = clockDisplay.extraText,
                            color = dateColor,
                            fontSize = StandbyNoLyricPolicy.MINIMAL_DATE_TEXT_SIZE_SP.sp,
                            fontFamily = ArtistFont,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(
                                fontFeatureSettings = StandbyAodPolicy.CLOCK_FONT_FEATURE_SETTINGS,
                            ),
                            modifier = Modifier.graphicsLayer {
                                alpha = transitionFrame.heroSecondaryAlpha
                            },
                        )
                    }
                    if (showIcons) {
                        iconsRowContent()
                    }
                }
                if (clockDisplay.visible) {
                    Spacer(
                        modifier = Modifier.height(
                            StandbyNoLyricPolicy.PORTRAIT_NO_LYRIC_DATE_TO_CLOCK_GAP_DP.dp,
                        ),
                    )
                }
            }
            if (clockDisplay.visible) {
                val annotatedTime = remember(clockDisplay.time) {
                    buildStandbyClockAnnotatedString(clockDisplay.time)
                }
                Text(
                    text = annotatedTime,
                    color = clockColor,
                    fontSize = m.bigClockTextSizeSp.sp,
                    fontFamily = TitleFont,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    style = TextStyle(
                        fontFeatureSettings = StandbyAodPolicy.CLOCK_FONT_FEATURE_SETTINGS,
                        letterSpacing = (m.bigClockTextSizeSp * StandbyNoLyricPolicy.MINIMAL_BIG_CLOCK_LETTER_SPACING_EM).sp,
                    ),
                    modifier = Modifier.graphicsLayer {
                        alpha = transitionFrame.heroAlpha
                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
                        scaleX = heroScale
                        scaleY = heroScale
                        translationY = heroOffsetYDp.dp.toPx()
                    },
                )
            }
        }
        if (hasTrackRow || showProgress || nextPreview.isNotEmpty()) {
            if (hasClockRow) {
                Spacer(modifier = Modifier.height(m.clockToTrackGapDp.dp))
            }
            trackAndWidgetsContent()
        }
    }
}

private fun estimatePortraitPlanAInfoHeightDp(
    clockEnabled: Boolean,
    hasDate: Boolean,
    widgets: Int,
    hasIcons: Boolean,
    hasNextPreview: Boolean,
): Float {
    val clean = StandbyNoLyricPolicy.sanitizeWidgets(widgets)
    val showIcons = StandbyNoLyricPolicy.hasNotificationIcons(clean) && hasIcons
    val showProgress = StandbyNoLyricPolicy.hasProgressBar(clean)
    val hasClockRow = clockEnabled || hasDate || showIcons
    var total = 0f
    if (hasDate || showIcons) {
        total += maxOf(
            if (hasDate) StandbyNoLyricPolicy.MINIMAL_DATE_TEXT_SIZE_SP * 1.25f else 0f,
            if (showIcons) StandbyNoLyricPolicy.NOTIFICATION_ICON_SIZE_DP else 0f,
        )
        if (clockEnabled) total += StandbyNoLyricPolicy.PORTRAIT_NO_LYRIC_DATE_TO_CLOCK_GAP_DP
    }
    if (clockEnabled) {
        total += StandbyNoLyricPolicy.MINIMAL_BIG_CLOCK_TEXT_SIZE_PORTRAIT_SP * 1.15f
    }
    if (hasClockRow) total += StandbyNoLyricPolicy.MINIMAL_CLOCK_TO_TRACK_GAP_PORTRAIT_DP
    // 歌名 + 歌手行
    total += StandbyNoLyricPolicy.MINIMAL_TITLE_TEXT_SIZE_PORTRAIT_SP * 1.25f +
        StandbyNoLyricPolicy.MINIMAL_TITLE_TO_ARTIST_GAP_DP +
        StandbyNoLyricPolicy.MINIMAL_ARTIST_TEXT_SIZE_SP * 1.25f
    if (showProgress) {
        total += StandbyNoLyricPolicy.MINIMAL_TRACK_TO_PROGRESS_GAP_DP +
            StandbyNoLyricPolicy.PROGRESS_BAR_HEIGHT_DP +
            StandbyNoLyricPolicy.PROGRESS_TIME_TOP_GAP_DP +
            StandbyNoLyricPolicy.PROGRESS_TIME_TEXT_SIZE_SP * 1.3f
    } else if (hasNextPreview) {
        total += StandbyNoLyricPolicy.NEXT_SONG_PREVIEW_TOP_GAP_DP +
            StandbyNoLyricPolicy.NEXT_SONG_PREVIEW_TEXT_SIZE_SP * 1.3f
    }
    return total
}

@Composable
private fun StandbyNotificationPreviewOverlay(
    canvasWidth: Dp,
    payload: StandbyNotificationPayload,
    layout: StandbyNotificationLayout,
    frame: StandbyNotificationFrame,
    portraitSingleStageDetails: Boolean = false,
) {
    val densityPx = LocalDensity.current.density
    val iconSideDp = layout.stageOneIconSide.dp
    val iconHalfPx = layout.stageOneIconSide * 0.5f * densityPx
    val iconBlurModifier = if (frame.iconBlurRadiusDp > 0.1f) {
        Modifier.blur(frame.iconBlurRadiusDp.dp, BlurredEdgeTreatment.Unbounded)
    } else {
        Modifier
    }
    val stageOneBlurModifier = if (frame.stageOneTextBlurRadiusDp > 0.1f) {
        Modifier.blur(frame.stageOneTextBlurRadiusDp.dp, BlurredEdgeTreatment.Unbounded)
    } else {
        Modifier
    }
    val stageTwoBlurModifier = if (frame.stageTwoContentBlurRadiusDp > 0.1f) {
        Modifier.blur(frame.stageTwoContentBlurRadiusDp.dp, BlurredEdgeTreatment.Unbounded)
    } else {
        Modifier
    }
    if (portraitSingleStageDetails) {
        val iconSidePx = (layout.stageOneIconSide * densityPx).roundToInt().coerceAtLeast(1)
        val stageOneWidthPx = (layout.stageOneTextWidth * densityPx).roundToInt().coerceAtLeast(1)
        val iconToTextGapPx = (
            (layout.stageOneTextTop - (layout.stageOneIconCenterY + layout.stageOneIconSide / 2f))
                .coerceAtLeast(0f) * densityPx
            )
        val verticalMarginPx = StandbyNotificationPolicy.SAFE_VERTICAL_MARGIN_DP * densityPx
        Layout(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = frame.scrimAlpha))
                .testTag(AOD_STANDBY_NOTIFICATION_PREVIEW_TEST_TAG),
            content = {
                Box(
                    modifier = Modifier
                        .size(iconSideDp)
                        .graphicsLayer {
                            translationX = frame.iconCenterX * densityPx - iconHalfPx
                            translationY = frame.iconCenterY * densityPx - iconHalfPx
                            scaleX = frame.iconScale
                            scaleY = frame.iconScale
                            alpha = frame.iconAlpha
                        }
                        .then(iconBlurModifier),
                ) {
                    if (payload.useCircularAvatar) {
                        StandbyPreviewContactAvatar(
                            shadowElevation = StandbyNotificationPolicy.ICON_ELEVATION_DP.dp,
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (payload.hasAppBadge) {
                            val badgeSide = (layout.stageOneIconSide * StandbyNotificationPolicy.APP_BADGE_SIZE_FRACTION).dp
                            StandbyPreviewMessagesBadge(
                                cornerRadius = badgeSide * StandbyNotificationPolicy.ICON_CORNER_FRACTION,
                                shadowElevation = StandbyNotificationPolicy.APP_BADGE_ELEVATION_DP.dp,
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(badgeSide)
                                    .graphicsLayer {
                                        scaleX = frame.appBadgeScale
                                        scaleY = frame.appBadgeScale
                                        alpha = frame.appBadgeAlpha
                                    },
                            )
                        }
                    } else {
                        StandbyPreviewMessagesBadge(
                            cornerRadius = iconSideDp * StandbyNotificationPolicy.ICON_CORNER_FRACTION,
                            shadowElevation = StandbyNotificationPolicy.ICON_ELEVATION_DP.dp,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .width(layout.stageOneTextWidth.dp)
                        .then(stageOneBlurModifier),
                ) {
                    Text(
                        text = payload.primaryTitle,
                        color = Color(StandbyNotificationPolicy.COLOR_TITLE_PRIMARY_ARGB),
                        fontSize = layout.stageOneTitleSizeSp.sp,
                        fontFamily = TitleFont,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.graphicsLayer {
                            alpha = frame.stageOneTextAlpha
                            translationY = frame.stageOneTextTranslationY * densityPx
                            scaleX = frame.stageOneTextScale
                            scaleY = frame.stageOneTextScale
                        },
                    )
                    if (payload.shortSubtitle.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(StandbyNotificationPolicy.STAGE_TWO_BODY_TOP_GAP_DP.dp))
                        Text(
                            text = payload.shortSubtitle,
                            color = Color(StandbyNotificationPolicy.COLOR_BODY_SOFT_ARGB),
                            fontSize = layout.stageOneSubtitleSizeSp.sp,
                            fontFamily = ArtistFont,
                            lineHeight = (layout.stageOneSubtitleSizeSp * StandbyNotificationPolicy.STAGE_TWO_BODY_LINE_MULTIPLIER).sp,
                            textAlign = TextAlign.Center,
                            maxLines = StandbyNotificationPolicy.STAGE_TWO_BODY_MAX_LINES,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.graphicsLayer {
                                alpha = frame.stageOneSubtitleAlpha
                                translationY = frame.stageOneSubtitleTranslationY * densityPx
                                scaleX = frame.stageOneSubtitleScale
                                scaleY = frame.stageOneSubtitleScale
                            },
                        )
                    }
                }
            },
        ) { measurables, constraints ->
            val maxW = constraints.maxWidth.coerceAtLeast(1)
            val maxH = constraints.maxHeight.coerceAtLeast(1)
            val iconPlaceable = measurables[0].measure(
                Constraints.fixed(iconSidePx, iconSidePx),
            )
            val maxTextH = (maxH - verticalMarginPx * 2f - iconSidePx - iconToTextGapPx)
                .roundToInt()
                .coerceAtLeast(1)
            val textPlaceable = measurables[1].measure(
                Constraints(
                    minWidth = stageOneWidthPx,
                    maxWidth = stageOneWidthPx,
                    minHeight = 0,
                    maxHeight = maxTextH,
                ),
            )
            val verticalShiftPx = StandbyNotificationPolicy.resolvePortraitSingleStageVerticalShift(
                canvasHeight = maxH.toFloat(),
                stageOneIconCenterY = layout.stageOneIconCenterY * densityPx,
                stageOneIconSide = layout.stageOneIconSide * densityPx,
                stageOneTextTop = layout.stageOneTextTop * densityPx,
                measuredTextHeight = textPlaceable.height.toFloat(),
                cutoutTop = 0f,
                cutoutBottom = 0f,
                density = densityPx,
            )
            val textLeft = ((maxW - textPlaceable.width) / 2f).roundToInt()
            val textTop = (layout.stageOneTextTop * densityPx + verticalShiftPx).roundToInt()
            layout(maxW, maxH) {
                iconPlaceable.placeRelative(0, verticalShiftPx.roundToInt())
                textPlaceable.placeRelative(textLeft, textTop)
            }
        }
        return
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = frame.scrimAlpha))
            .testTag(AOD_STANDBY_NOTIFICATION_PREVIEW_TEST_TAG),
    ) {
        Box(
            modifier = Modifier
                .size(iconSideDp)
                .graphicsLayer {
                    translationX = frame.iconCenterX * densityPx - iconHalfPx
                    translationY = frame.iconCenterY * densityPx - iconHalfPx
                    scaleX = frame.iconScale
                    scaleY = frame.iconScale
                    alpha = frame.iconAlpha
                }
                .then(iconBlurModifier),
        ) {
            if (payload.useCircularAvatar) {
                StandbyPreviewContactAvatar(
                    shadowElevation = StandbyNotificationPolicy.ICON_ELEVATION_DP.dp,
                    modifier = Modifier.fillMaxSize(),
                )
                if (payload.hasAppBadge) {
                    val badgeSide = (layout.stageOneIconSide * StandbyNotificationPolicy.APP_BADGE_SIZE_FRACTION).dp
                    StandbyPreviewMessagesBadge(
                        cornerRadius = badgeSide * StandbyNotificationPolicy.ICON_CORNER_FRACTION,
                        shadowElevation = StandbyNotificationPolicy.APP_BADGE_ELEVATION_DP.dp,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .size(badgeSide)
                            .graphicsLayer {
                                scaleX = frame.appBadgeScale
                                scaleY = frame.appBadgeScale
                                alpha = frame.appBadgeAlpha
                            },
                    )
                }
            } else {
                StandbyPreviewMessagesBadge(
                    cornerRadius = iconSideDp * StandbyNotificationPolicy.ICON_CORNER_FRACTION,
                    shadowElevation = StandbyNotificationPolicy.ICON_ELEVATION_DP.dp,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        if (frame.stageOneTextAlpha > 0.001f || frame.stageOneSubtitleAlpha > 0.001f) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .offset(
                        x = ((canvasWidth.value - layout.stageOneTextWidth) / 2f).dp,
                        y = layout.stageOneTextTop.dp,
                    )
                    .width(layout.stageOneTextWidth.dp)
                    .then(stageOneBlurModifier),
            ) {
                Text(
                    text = payload.primaryTitle,
                    color = Color(StandbyNotificationPolicy.COLOR_TITLE_PRIMARY_ARGB),
                    fontSize = layout.stageOneTitleSizeSp.sp,
                    fontFamily = TitleFont,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.graphicsLayer {
                        alpha = frame.stageOneTextAlpha
                        translationY = frame.stageOneTextTranslationY * densityPx
                        scaleX = frame.stageOneTextScale
                        scaleY = frame.stageOneTextScale
                    },
                )
                if (payload.shortSubtitle.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = payload.shortSubtitle,
                        color = Color(StandbyNotificationPolicy.COLOR_BODY_SOFT_ARGB),
                        fontSize = layout.stageOneSubtitleSizeSp.sp,
                        fontFamily = ArtistFont,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.graphicsLayer {
                            alpha = frame.stageOneSubtitleAlpha
                            translationY = frame.stageOneSubtitleTranslationY * densityPx
                            scaleX = frame.stageOneSubtitleScale
                            scaleY = frame.stageOneSubtitleScale
                        },
                    )
                }
            }
        }

        if (payload.supportsStageTwo && frame.stageTwoContentAlpha > 0.001f) {
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier
                    .fillMaxHeight()
                    .offset(x = layout.stageTwoTextLeft.dp)
                    .width(layout.stageTwoTextWidth.dp)
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(0f, 0.5f)
                        alpha = if (frame.phase == StandbyNotificationPhase.EXITING) {
                            frame.stageTwoContentAlpha
                        } else {
                            1f
                        }
                        translationY = frame.stageTwoContentTranslationY * densityPx
                        scaleX = frame.stageTwoContentScale
                        scaleY = frame.stageTwoContentScale
                    }
                    .then(stageTwoBlurModifier),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = payload.metaText,
                        color = Color(StandbyNotificationPolicy.COLOR_META_SECONDARY_ARGB),
                        fontSize = layout.stageTwoMetaSizeSp.sp,
                        fontFamily = ArtistFont,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.graphicsLayer {
                            transformOrigin = TransformOrigin(0f, 0.5f)
                            alpha = frame.stageTwoMetaAlpha
                            translationX = frame.stageTwoMetaTranslationX * densityPx
                            translationY = frame.stageTwoMetaTranslationY * densityPx
                            scaleX = frame.stageTwoMetaScale
                            scaleY = frame.stageTwoMetaScale
                        },
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = payload.primaryTitle,
                        color = Color(StandbyNotificationPolicy.COLOR_TITLE_PRIMARY_ARGB),
                        fontSize = layout.stageTwoHeadlineSizeSp.sp,
                        fontFamily = TitleFont,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.graphicsLayer {
                            transformOrigin = TransformOrigin(0f, 0.5f)
                            alpha = frame.stageTwoHeadlineAlpha
                            translationX = frame.stageTwoHeadlineTranslationX * densityPx
                            translationY = frame.stageTwoHeadlineTranslationY * densityPx
                            scaleX = frame.stageTwoHeadlineScale
                            scaleY = frame.stageTwoHeadlineScale
                        },
                    )
                    if (payload.bodyText.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = payload.bodyText,
                            color = Color(StandbyNotificationPolicy.COLOR_BODY_SOFT_ARGB),
                            fontSize = layout.stageTwoBodySizeSp.sp,
                            fontFamily = ArtistFont,
                            lineHeight = (layout.stageTwoBodySizeSp * StandbyNotificationPolicy.STAGE_TWO_BODY_LINE_MULTIPLIER).sp,
                            maxLines = StandbyNotificationPolicy.STAGE_TWO_BODY_MAX_LINES,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.graphicsLayer {
                                transformOrigin = TransformOrigin(0f, 0.5f)
                                alpha = frame.stageTwoBodyAlpha
                                translationX = frame.stageTwoBodyTranslationX * densityPx
                                translationY = frame.stageTwoBodyTranslationY * densityPx
                                scaleX = frame.stageTwoBodyScale
                                scaleY = frame.stageTwoBodyScale
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StandbyPreviewMessagesBadge(
    cornerRadius: Dp,
    shadowElevation: Dp,
    modifier: Modifier = Modifier,
) {
    Canvas(
        modifier = modifier
            .shadow(shadowElevation, RoundedCornerShape(cornerRadius))
            .clip(RoundedCornerShape(cornerRadius)),
    ) {
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(Color(0xFF66F27A), Color(0xFF1EC442)),
            ),
        )
        val w = size.width
        val h = size.height
        drawOval(
            color = Color.White,
            topLeft = Offset(w * 0.19f, h * 0.22f),
            size = Size(w * 0.62f, h * 0.48f),
        )
        val tail = Path().apply {
            moveTo(w * 0.34f, h * 0.64f)
            lineTo(w * 0.24f, h * 0.78f)
            lineTo(w * 0.46f, h * 0.67f)
            close()
        }
        drawPath(tail, color = Color.White)
    }
}

@Composable
private fun StandbyPreviewContactAvatar(
    shadowElevation: Dp,
    modifier: Modifier = Modifier,
) {
    Canvas(
        modifier = modifier
            .shadow(shadowElevation, CircleShape)
            .clip(CircleShape),
    ) {
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF72B5FF), Color(0xFF4267E6)),
            ),
        )
        val w = size.width
        val h = size.height
        drawCircle(
            color = Color.White.copy(alpha = 0.92f),
            radius = w * 0.17f,
            center = Offset(w * 0.5f, h * 0.36f),
        )
        drawOval(
            color = Color.White.copy(alpha = 0.92f),
            topLeft = Offset(w * 0.20f, h * 0.57f),
            size = Size(w * 0.60f, h * 0.42f),
        )
    }
}

private fun buildStandbyClockAnnotatedString(time: StandbyClockTimeText) = buildAnnotatedString {
    if (time.amPmText.isEmpty()) {
        append(time.digitsText)
        return@buildAnnotatedString
    }
    val amPmStyle = SpanStyle(
        fontSize = (StandbyAodPolicy.CLOCK_TEXT_SIZE_SP * StandbyAodPolicy.CLOCK_AM_PM_SIZE_RATIO).sp,
    )
    if (time.amPmBeforeDigits) {
        withStyle(amPmStyle) { append(time.amPmText) }
        append(' ')
        append(time.digitsText)
    } else {
        append(time.digitsText)
        append(' ')
        withStyle(amPmStyle) { append(time.amPmText) }
    }
}

@Composable
private fun StandbyLyricsColumnLayout(
    currentItemIndex: Int,
    content: @Composable () -> Unit,
) {
    val topPaddingDp = StandbyAodPolicy.LYRIC_TOP_PADDING_DP.dp
    val itemGapDp = StandbyAodPolicy.LYRIC_ITEM_GAP_DP.dp
    Layout(content = content, modifier = Modifier.fillMaxSize()) { measurables, constraints ->
        val topPaddingPx = topPaddingDp.roundToPx()
        val itemGapPx = itemGapDp.roundToPx()
        val childConstraints = constraints.copy(
            minWidth = constraints.maxWidth,
            minHeight = 0,
            maxHeight = Constraints.Infinity,
        )
        val placeables = measurables.map { it.measure(childConstraints) }
        val tops = IntArray(placeables.size)
        var y = topPaddingPx
        placeables.forEachIndexed { index, placeable ->
            tops[index] = y
            y += placeable.height + itemGapPx
        }
        val currentPlaceable = placeables.getOrNull(currentItemIndex)
        val scrollOffsetY = if (currentPlaceable != null) {
            StandbyAodPolicy.computeScrollTranslationY(
                itemTop = tops[currentItemIndex],
                itemHeight = currentPlaceable.height,
                viewportHeight = constraints.maxHeight,
            ).roundToInt()
        } else {
            0
        }
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeables.forEachIndexed { index, placeable ->
                placeable.placeRelative(0, tops[index] + scrollOffsetY)
            }
        }
    }
}

@Composable
private fun StandbyActivePreviewEntry(
    wordSync: Boolean,
    mainText: String,
    translationText: String,
    swapTranslation: Boolean,
    alignment: AodLyricAlignment,
    mainStyle: TextStyle,
    translationStyle: TextStyle,
) {
    val bias by animateFloatAsState(targetValue = alignmentBias(alignment), label = "standbyActiveBias")
    StandbyLineRows(
        mainText = mainText,
        translationText = translationText,
        swapTranslation = swapTranslation,
        bias = bias,
        mainStyle = mainStyle,
        translationStyle = translationStyle,
        wordSync = wordSync,
        mainTestTag = AOD_STANDBY_ACTIVE_MAIN_TEST_TAG,
    )
}

@Composable
private fun StandbyPreviewLine(
    text: String,
    translationText: String,
    swapTranslation: Boolean,
    distance: Int,
    state: AodSettingsState,
    alignment: AodLyricAlignment,
    style: TextStyle,
    translationStyle: TextStyle,
) {
    val density = LocalDensity.current.density.coerceAtLeast(0.01f)
    val lineAlpha = StandbyAodPolicy.alphaForDistance(distance)
    val childAlpha = StandbyAodPolicy.translationChildAlpha(lineAlpha)
    val blurRadiusPx = StandbyAodPolicy.blurRadiusPx(
        distance = distance,
        mode = state.standbyBlurEffect,
        nativeMinRadiusDp = state.standbyNativeBlurMinRadiusDp,
        nativeMaxRadiusDp = state.standbyNativeBlurMaxRadiusDp,
        advancedMinRadiusPx = state.standbyAdvancedBlurMinRadiusPx,
        advancedMaxRadiusPx = state.standbyAdvancedBlurMaxRadiusPx,
        density = density,
    )
    val blurModifier = if (blurRadiusPx > 0) {
        Modifier.blur((blurRadiusPx / density).dp, BlurredEdgeTreatment.Unbounded)
    } else {
        Modifier
    }
    val bias by animateFloatAsState(targetValue = alignmentBias(alignment), label = "standbyLineBias")
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(lineAlpha)
            .then(blurModifier),
    ) {
        StandbyLineRows(
            mainText = text,
            translationText = translationText,
            swapTranslation = swapTranslation,
            bias = bias,
            mainStyle = style,
            translationStyle = translationStyle.copy(color = Color.White.copy(alpha = childAlpha)),
            maxLines = 2,
        )
    }
}

@Composable
private fun StandbyLineRows(
    mainText: String,
    translationText: String,
    swapTranslation: Boolean,
    bias: Float,
    mainStyle: TextStyle,
    translationStyle: TextStyle,
    maxLines: Int = Int.MAX_VALUE,
    wordSync: Boolean = false,
    mainTestTag: String? = null,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(StandbyAodPolicy.LYRIC_INNER_LINE_GAP_DP.dp),
    ) {
        AodMediaLyricPolicy.orderedLyricRows(swapTranslation).forEach { row ->
            when (row) {
                AodLyricRow.MAIN -> Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = BiasAlignment(bias, 0f),
                ) {
                    WordSyncPreviewText(
                        text = mainText,
                        style = mainStyle,
                        wordSync = wordSync,
                        maxLines = maxLines,
                        overflow = TextOverflow.Ellipsis,
                        modifier = if (mainTestTag != null) Modifier.testTag(mainTestTag) else Modifier,
                    )
                }
                AodLyricRow.TRANSLATION -> if (translationText.isNotEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = BiasAlignment(bias, 0f),
                    ) {
                        Text(
                            text = translationText,
                            style = translationStyle,
                            maxLines = maxLines,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                else -> Unit
            }
        }
    }
}

// ============================================================================
// 自定义 AOD：歌词挂在 AOD 时钟下方的通知图标行（MIUIAod layout/aod_icons.xml 的 id/icons）下面
// 图标行容器内边距 icon_container_margin_start 10dp、图标 icon_size 26dp；焦点通知胶囊在同一容器的
// fn_container 里，排在图标行上方，每条焦点通知带 focus_notification_gap 8dp 的下边距
//（DiffDispatch.initLayoutParams）。时钟随主题样式变化，预览不画。
// ============================================================================

private val ClassicIconContainerPadding = 10.dp
private val ClassicIconSize = 26.dp
private val ClassicFocusNotificationGap = 8.dp
/** 自适应图标的可见区：108dp 画布里中间的 72dp。 */
private const val ADAPTIVE_ICON_VISIBLE_FRACTION = 72f / 108f
/** 读不到已安装图标时自己拼的启动图标圆角，取 MIUI 图标常见的约 23% 边长。 */
private const val LAUNCHER_ICON_CORNER_FRACTION = 0.23f
private val ClassicOverlayWidth = minOf(
    NotificationMediaAodLyricHooker.AOD_PLUGIN_MAX_WIDTH_DP.dp,
    ScreenWidth - NotificationMediaAodLyricHooker.AOD_PLUGIN_SIDE_MARGIN_DP.dp * 2,
)
/** 覆盖层主句、翻译、下一句、歌曲信息的颜色（NotificationMediaAodPluginOverlay）。 */
private val ClassicMainColor = Color(0xFFFFFFFF)
private val ClassicSecondaryColor = Color(0xCCFFFFFF)

@Composable
private fun ClassicAodScreen(state: AodSettingsState, song: PreviewSong) {
    val look = AodLyricLook(
        mainFont = FontFamily.Default,
        mainColor = ClassicMainColor,
        secondaryFont = FontFamily.Default,
        secondaryColor = ClassicSecondaryColor,
        // 主句单行时第二行贴近（AOD_PLUGIN_SINGLE_LINE_LYRIC_GAP_DP），预览每行都是单行。
        lineGap = NotificationMediaAodLyricHooker.AOD_PLUGIN_SINGLE_LINE_LYRIC_GAP_DP.dp,
    )
    val songInfo = ClassicAodSongInfoConfig.formatSongInfo(song.title, song.artist, state.songInfoFormat)
    val shownSongInfo = remember { mutableListOf(songInfo) }
    if (songInfo.isNotEmpty()) shownSongInfo[0] = songInfo
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier.padding(ClassicIconContainerPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AnimatedVisibility(
                visible = state.songInfoDisplayStyle == RootConstants.AOD_SONG_INFO_DISPLAY_STYLE_FOCUS_NOTIFICATION,
                enter = SectionEnter,
                exit = SectionExit,
            ) {
                FocusNotificationPill(
                    text = shownSongInfo[0],
                    packageName = song.packageName,
                    modifier = Modifier.padding(bottom = ClassicFocusNotificationGap),
                )
            }
            // 通知图标行：放 HyperLyrics 的 App 图标。息屏图标行用的是彩色应用图标
            //（MIUIAod NotificationUtils.getAppIconByPackageName），26dp、fitCenter。
            HyperLyricsAppIcon(modifier = Modifier.size(ClassicIconSize).testTag(AOD_APP_ICON_TEST_TAG))
        }
        Spacer(modifier = Modifier.height(NotificationMediaAodLyricHooker.AOD_PLUGIN_GAP_DP.dp - ClassicIconContainerPadding))
        Column(modifier = Modifier.width(ClassicOverlayWidth).padding(horizontal = 8.dp)) {
            EmbeddedSongInfo(state, shownSongInfo[0], song.packageName)
            AodLyricRows(state, look, song)
        }
    }
}

/**
 * 焦点通知在自定义 AOD 上的样子（MIUISystemUIPlugin layout/focus_notification_template_aod_v2.xml）：
 * 透明底、1.4dp #33FFFFFF 描边、圆角 15dp；左侧 24dp 图标（模块发的是来源应用图标），
 * 右侧标题 16dp 白字（FocusNotifyAODTitleStyleV2，单行，最多 8 个字宽）。
 */
@Composable
private fun FocusNotificationPill(text: String, packageName: String?, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(15.dp)
    val titleSize = with(LocalDensity.current) { 16.dp.toSp() }
    Row(
        modifier = modifier.testTag(AOD_FOCUS_PILL_TEST_TAG).border(1.4.dp, Color(0x33FFFFFF), shape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PreviewAppIcon(
            packageName = packageName,
            size = 24.dp,
            cornerRadius = 7.dp,
            modifier = Modifier.padding(start = 10.dp, top = 10.dp, bottom = 10.dp),
        )
        Text(
            text = text,
            color = Color.White,
            fontSize = titleSize,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(start = 8.dp, end = 12.dp)
                .padding(vertical = 5.5.dp)
                .widthIn(max = 16.dp * 8),
        )
    }
}

/**
 * HyperLyrics 自己的彩色应用图标：优先用系统给的已安装图标（和息屏一样已裁好形状），
 * 还没读到时用启动图标的背景层和前景层拼出来，自适应图标 108dp 里只露出中间 72dp。
 */
@Composable
private fun HyperLyricsAppIcon(modifier: Modifier = Modifier) {
    val installed = rememberAppIcon(LocalContext.current.packageName).value
    if (installed != null) {
        Image(bitmap = installed, contentDescription = null, contentScale = ContentScale.Fit, modifier = modifier)
        return
    }
    BoxWithConstraints(modifier = modifier, contentAlignment = Alignment.Center) {
        val side = maxWidth
        Box(
            modifier = Modifier
                .size(side)
                .squircleClip(cornerRadius = side * LAUNCHER_ICON_CORNER_FRACTION)
                .background(colorResource(R.color.ic_launcher_background)),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier.requiredSize(side / ADAPTIVE_ICON_VISIBLE_FRACTION),
            )
        }
    }
}

/** 文本嵌入：歌词上方一行「图标 + 歌曲信息」，图标与间距随字号等比缩放，按位置靠左、居中或靠右。 */
@Composable
private fun EmbeddedSongInfo(state: AodSettingsState, text: String, packageName: String?) {
    val visible = state.songInfoDisplayStyle == RootConstants.AOD_SONG_INFO_DISPLAY_STYLE_TEXT_EMBEDDED && text.isNotEmpty()
    val positionBias = when (state.songInfoPosition) {
        RootConstants.AOD_SONG_INFO_POSITION_LEFT -> -1f
        RootConstants.AOD_SONG_INFO_POSITION_RIGHT -> 1f
        else -> 0f
    }
    val animatedBias by animateFloatAsState(targetValue = positionBias, label = "aodPreviewSongInfoBias")
    val scale = state.songInfoTextSize.toFloat() / RootConstants.DEFAULT_HOOK_CLASSIC_AOD_SONG_INFO_TEXT_SIZE
    AnimatedVisibility(visible = visible, enter = SectionEnter, exit = SectionExit) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = NotificationMediaAodLyricHooker.AOD_PLUGIN_SINGLE_LINE_LYRIC_GAP_DP.dp),
            contentAlignment = BiasAlignment(animatedBias, 0f),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AnimatedVisibility(visible = state.showSongInfoIcon, enter = SectionEnter, exit = SectionExit) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PreviewAppIcon(
                            packageName = packageName,
                            size = NotificationMediaAodLyricHooker.AOD_PLUGIN_SONG_INFO_ICON_DP.dp * scale,
                            cornerRadius = 5.dp * scale,
                        )
                        Spacer(modifier = Modifier.width(NotificationMediaAodLyricHooker.AOD_PLUGIN_SONG_INFO_ICON_GAP_DP.dp * scale))
                    }
                }
                Text(
                    text = text,
                    color = ClassicSecondaryColor,
                    fontSize = state.songInfoTextSize.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

// ============================================================================
// 歌词行：两个页面共用，只有字体、配色和行距不同
// ============================================================================

@Composable
private fun AodLyricRows(state: AodSettingsState, look: AodLyricLook, song: PreviewSong) {
    val content = AodMediaLyricPolicy.assembleContent(
        main = song.lyric,
        translation = song.translation,
        backing = null,
        backingTranslation = null,
        roma = song.roma,
        next = song.nextLyric,
        showNext = state.showNextLyric,
        mainAlignedRight = if (song.isLive) song.lyricAlignedRight else false,
        mainGroupVocals = if (song.isLive) song.lyricGroupVocals else false,
        // 示例的下一句是对唱的另一位歌手，用来展示「对唱歌词」；实时歌曲消费真实对唱与合唱元数据。
        nextAlignedRight = if (song.isLive) song.nextLyricAlignedRight else true,
        nextGroupVocals = if (song.isLive) song.nextLyricGroupVocals else false,
        duetLyrics = state.duetLyrics,
        centerNonDuetSong = if (song.isLive) {
            state.centerNonDuetSong && !song.isDuetSong
        } else {
            state.centerNonDuetSong
        },
        centerGroupVocals = state.centerGroupVocals,
        translationDisplayMode = state.translationDisplayMode,
        translationFallback = state.translationFallback,
    )
    // 隐藏时文字保留上一次的值，收起动画里不闪空行。
    val shownTranslation = remember { mutableListOf(song.translation) }
    if (content.translation.isNotEmpty()) shownTranslation[0] = content.translation
    val nextAsBacking = state.nextLyricStyle == RootConstants.AOD_NEXT_LYRIC_STYLE_BACKING
    val mainBias = alignmentBias(content.mainAlignment)
    val nextBias = alignmentBias(content.nextAlignment)
    val rows = AodMediaLyricPolicy.orderedLyricRows(state.swapTranslation)
    val visible = rows.associateWith { row ->
        when (row) {
            AodLyricRow.MAIN -> true
            AodLyricRow.TRANSLATION -> content.translation.isNotEmpty()
            AodLyricRow.NEXT -> content.next.isNotEmpty()
            else -> false
        }
    }
    val firstVisible = rows.firstOrNull { visible[it] == true }
    Column(modifier = Modifier.fillMaxWidth()) {
        rows.forEach { row ->
            val topGap = if (row == firstVisible) 0.dp else look.lineGap
            when (row) {
                AodLyricRow.MAIN -> PreviewLine(
                    text = content.main.ifEmpty { song.lyric },
                    visible = true,
                    bias = mainBias,
                    topGap = topGap,
                    style = mainStyle(look, state.mainTextSize),
                    wordSync = state.wordSyncEffect,
                    testTag = AOD_PREVIEW_MAIN_LINE_TEST_TAG,
                )
                AodLyricRow.TRANSLATION -> PreviewLine(
                    text = shownTranslation[0],
                    visible = visible[row] == true,
                    bias = mainBias,
                    topGap = topGap,
                    style = TextStyle(
                        color = look.secondaryColor,
                        fontFamily = look.secondaryFont,
                        fontSize = state.translationTextSize.sp,
                    ),
                )
                AodLyricRow.NEXT -> PreviewLine(
                    text = content.next.ifEmpty { song.nextLyric },
                    visible = visible[row] == true,
                    bias = nextBias,
                    topGap = topGap,
                    // 下句歌词样式：「和声」用主句字体与和声字号；「翻译」用翻译字体与字号；颜色由 look 决定。
                    style = if (nextAsBacking) {
                        TextStyle(color = look.nextBackingColor, fontFamily = look.mainFont, fontSize = state.backingTextSize.sp)
                    } else {
                        TextStyle(
                            color = look.secondaryColor,
                            fontFamily = look.secondaryFont,
                            fontSize = state.translationTextSize.sp,
                        )
                    },
                )
                else -> Unit
            }
        }
    }
}

private fun alignmentBias(alignment: AodLyricAlignment): Float = when (alignment) {
    AodLyricAlignment.LEFT -> -1f
    AodLyricAlignment.CENTER -> 0f
    AodLyricAlignment.RIGHT -> 1f
}

private fun mainStyle(look: AodLyricLook, textSize: Int): TextStyle =
    TextStyle(color = look.mainColor, fontSize = textSize.sp, fontFamily = look.mainFont)

internal data class WordSyncLineGeometry(
    val left: Float,
    val right: Float,
    val top: Float,
    val bottom: Float,
    val isRtl: Boolean = false,
)

internal enum class WordSyncLineFill {
    FULL_BRIGHT,
    FULL_DIM,
    GRADIENT,
}

internal data class WordSyncLineSegment(
    val top: Float,
    val bottom: Float,
    val fill: WordSyncLineFill,
    val gradientStartX: Float = 0f,
    val gradientEndX: Float = 0f,
    val startAlpha: Float = 1f,
    val endAlpha: Float = 1f,
)

/**
 * 将多行换行歌词的各行按阅读顺序（LTR/RTL）拼接为累计长度，计算统一逐字扫光下每一行对应的 DstIn 遮罩段。
 */
internal fun computeWordSyncLineSegments(
    lines: List<WordSyncLineGeometry>,
    containerWidth: Float,
    progress: Float = WORD_SYNC_PREVIEW_PROGRESS,
    edge: Float = WORD_SYNC_PREVIEW_EDGE,
    dimAlpha: Float = WORD_SYNC_DIM_ALPHA,
): List<WordSyncLineSegment> {
    if (lines.isEmpty() || containerWidth <= 0f) return emptyList()
    var totalWidth = 0f
    for (line in lines) {
        totalWidth += (line.right - line.left).coerceAtLeast(0f)
    }
    if (totalWidth <= 0f) return emptyList()

    val safeProgress = progress.coerceIn(0f, 1f)
    val safeDim = dimAlpha.coerceIn(0f, 1f)
    val sweepEnd = totalWidth * safeProgress
    val edgePx = (totalWidth * edge.coerceAtLeast(0f)).coerceAtLeast(1f)
    val fadeEnd = sweepEnd + edgePx

    val segments = ArrayList<WordSyncLineSegment>(lines.size)
    var lineStartD = 0f
    for (line in lines) {
        val lineWidth = (line.right - line.left).coerceAtLeast(0f)
        val lineEndD = lineStartD + lineWidth
        val top = line.top
        val bottom = line.bottom.coerceAtLeast(top)
        when {
            lineWidth <= 0f -> {
                val fill = if (lineStartD <= sweepEnd) WordSyncLineFill.FULL_BRIGHT else WordSyncLineFill.FULL_DIM
                segments.add(WordSyncLineSegment(top = top, bottom = bottom, fill = fill))
            }
            lineEndD <= sweepEnd -> {
                segments.add(WordSyncLineSegment(top = top, bottom = bottom, fill = WordSyncLineFill.FULL_BRIGHT))
            }
            lineStartD >= fadeEnd -> {
                segments.add(WordSyncLineSegment(top = top, bottom = bottom, fill = WordSyncLineFill.FULL_DIM))
            }
            else -> {
                val tStart = ((lineStartD - sweepEnd) / edgePx).coerceIn(0f, 1f)
                val tEnd = ((lineEndD - sweepEnd) / edgePx).coerceIn(0f, 1f)
                val alphaAtLineStart = 1f + (safeDim - 1f) * tStart
                val alphaAtLineEnd = 1f + (safeDim - 1f) * tEnd
                val clampedLineLeft = line.left.coerceIn(0f, containerWidth)
                val clampedLineRight = line.right.coerceIn(clampedLineLeft, containerWidth)
                val startOffset = (sweepEnd - lineStartD).coerceIn(0f, lineWidth)
                val endOffset = (fadeEnd - lineStartD).coerceIn(0f, lineWidth)

                val rawStartX: Float
                val rawEndX: Float
                val startAlpha: Float
                val endAlpha: Float
                if (line.isRtl) {
                    rawStartX = (clampedLineRight - endOffset).coerceIn(0f, containerWidth)
                    rawEndX = (clampedLineRight - startOffset).coerceIn(0f, containerWidth)
                    startAlpha = alphaAtLineEnd
                    endAlpha = alphaAtLineStart
                } else {
                    rawStartX = (clampedLineLeft + startOffset).coerceIn(0f, containerWidth)
                    rawEndX = (clampedLineLeft + endOffset).coerceIn(0f, containerWidth)
                    startAlpha = alphaAtLineStart
                    endAlpha = alphaAtLineEnd
                }
                if (rawEndX - rawStartX < 0.5f) {
                    val midAlpha = (startAlpha + endAlpha) * 0.5f
                    val fill = if (midAlpha >= (1f + safeDim) * 0.5f) {
                        WordSyncLineFill.FULL_BRIGHT
                    } else {
                        WordSyncLineFill.FULL_DIM
                    }
                    segments.add(WordSyncLineSegment(top = top, bottom = bottom, fill = fill))
                } else {
                    segments.add(
                        WordSyncLineSegment(
                            top = top,
                            bottom = bottom,
                            fill = WordSyncLineFill.GRADIENT,
                            gradientStartX = rawStartX,
                            gradientEndX = rawEndX,
                            startAlpha = startAlpha,
                            endAlpha = endAlpha,
                        ),
                    )
                }
            }
        }
        lineStartD = lineEndD
    }
    return segments
}

private class WordSyncLayoutResultHolder {
    var result: TextLayoutResult? = null
}

/** 预览逐字扫光文本：按文本所有行总宽累计推进，确保换行后第一行扫完才进入第二行。 */
@Composable
private fun WordSyncPreviewText(
    text: String,
    style: TextStyle,
    wordSync: Boolean,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
) {
    if (!wordSync) {
        Text(
            text = text,
            style = style,
            maxLines = maxLines,
            overflow = overflow,
            modifier = modifier,
        )
        return
    }
    val layoutHolder = remember { WordSyncLayoutResultHolder() }
    Text(
        text = text,
        style = style,
        maxLines = maxLines,
        overflow = overflow,
        onTextLayout = { layoutHolder.result = it },
        modifier = modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val layout = layoutHolder.result ?: return@drawWithContent
                val lineCount = layout.lineCount
                if (lineCount <= 0 || size.width <= 0f || size.height <= 0f) return@drawWithContent
                val lines = ArrayList<WordSyncLineGeometry>(lineCount)
                for (i in 0 until lineCount) {
                    val top = if (i == 0) 0f else layout.getLineTop(i)
                    val bottom = if (i == lineCount - 1) size.height else layout.getLineBottom(i)
                    val startOffset = layout.getLineStart(i)
                    val isRtl = startOffset < text.length &&
                        layout.getParagraphDirection(i) == ResolvedTextDirection.Rtl
                    lines.add(
                        WordSyncLineGeometry(
                            left = layout.getLineLeft(i),
                            right = layout.getLineRight(i),
                            top = top,
                            bottom = bottom,
                            isRtl = isRtl,
                        ),
                    )
                }
                val segments = computeWordSyncLineSegments(
                    lines = lines,
                    containerWidth = size.width,
                )
                for (segment in segments) {
                    val bandHeight = (segment.bottom - segment.top).coerceAtLeast(0f)
                    if (bandHeight <= 0f) continue
                    when (segment.fill) {
                        WordSyncLineFill.FULL_BRIGHT -> drawRect(
                            color = Color.White,
                            topLeft = Offset(0f, segment.top),
                            size = Size(size.width, bandHeight),
                            blendMode = BlendMode.DstIn,
                        )
                        WordSyncLineFill.FULL_DIM -> drawRect(
                            color = Color.White.copy(alpha = WORD_SYNC_DIM_ALPHA),
                            topLeft = Offset(0f, segment.top),
                            size = Size(size.width, bandHeight),
                            blendMode = BlendMode.DstIn,
                        )
                        WordSyncLineFill.GRADIENT -> drawRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = segment.startAlpha),
                                    Color.White.copy(alpha = segment.endAlpha),
                                ),
                                startX = segment.gradientStartX,
                                endX = segment.gradientEndX,
                                tileMode = TileMode.Clamp,
                            ),
                            topLeft = Offset(0f, segment.top),
                            size = Size(size.width, bandHeight),
                            blendMode = BlendMode.DstIn,
                        )
                    }
                }
            },
    )
}

/** 一行示例歌词：对齐方式变化时平滑移动，出现和消失走统一展开收起动画。 */
@Composable
private fun PreviewLine(
    text: String,
    visible: Boolean,
    bias: Float,
    topGap: Dp,
    style: TextStyle,
    wordSync: Boolean = false,
    testTag: String? = null,
) {
    val animatedBias by animateFloatAsState(targetValue = bias, label = "aodPreviewLineBias")
    AnimatedVisibility(visible = visible, enter = SectionEnter, exit = SectionExit) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = topGap),
            contentAlignment = BiasAlignment(animatedBias, 0f),
        ) {
            WordSyncPreviewText(
                text = text,
                style = style,
                wordSync = wordSync,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (testTag != null) Modifier.testTag(testTag) else Modifier,
            )
        }
    }
}

// ============================================================================
// 选项格里的小示意图：黑色息屏小屏 + 两道歌词条
// ============================================================================

private val GlyphWidth = 60.dp
private val GlyphHeight = 36.dp
private val GlyphLyricColor = Color(0xD9FFFFFF)
private val GlyphLyricDimColor = Color(0x73FFFFFF)

private fun DrawScope.drawGlyphScreen() {
    drawRoundRect(AodScreenColor, size = size, cornerRadius = CornerRadius(size.height * 0.22f))
}

/** 居中的两道歌词条，[top] 是第一道的纵向位置（占高度的比例）。 */
private fun DrawScope.drawGlyphLyrics(top: Float) {
    val barHeight = size.height * 0.1f
    val mainWidth = size.width * 0.56f
    val secondWidth = size.width * 0.38f
    drawRoundRect(
        GlyphLyricColor,
        topLeft = Offset((size.width - mainWidth) / 2f, size.height * top),
        size = Size(mainWidth, barHeight),
        cornerRadius = CornerRadius(barHeight / 2f),
    )
    drawRoundRect(
        GlyphLyricDimColor,
        topLeft = Offset((size.width - secondWidth) / 2f, size.height * (top + 0.2f)),
        size = Size(secondWidth, barHeight * 0.85f),
        cornerRadius = CornerRadius(barHeight / 2f),
    )
}

/** 「歌曲信息 → 显示方式」三格的示意图：不显示 / 焦点通知胶囊 / 歌词上方一行小字。 */
@Composable
internal fun AodSongInfoStyleGlyph(style: Int) {
    Canvas(modifier = Modifier.size(width = GlyphWidth, height = GlyphHeight)) {
        drawGlyphScreen()
        when (style) {
            RootConstants.AOD_SONG_INFO_DISPLAY_STYLE_FOCUS_NOTIFICATION -> {
                val pillWidth = size.width * 0.5f
                val pillHeight = size.height * 0.2f
                val pillLeft = (size.width - pillWidth) / 2f
                val pillTop = size.height * 0.14f
                drawRoundRect(
                    Color(0xFF3A3A3A),
                    topLeft = Offset(pillLeft, pillTop),
                    size = Size(pillWidth, pillHeight),
                    cornerRadius = CornerRadius(pillHeight / 2f),
                )
                val inner = pillHeight * 0.3f
                drawRoundRect(
                    GlyphLyricColor,
                    topLeft = Offset(pillLeft + pillHeight * 0.6f, pillTop + (pillHeight - inner) / 2f),
                    size = Size(pillWidth - pillHeight * 1.2f, inner),
                    cornerRadius = CornerRadius(inner / 2f),
                )
                drawGlyphLyrics(top = 0.5f)
            }
            RootConstants.AOD_SONG_INFO_DISPLAY_STYLE_TEXT_EMBEDDED -> {
                drawGlyphSongInfoBar(bias = 0f, top = 0.2f, withIcon = true)
                drawGlyphLyrics(top = 0.46f)
            }
            else -> drawGlyphLyrics(top = 0.36f)
        }
    }
}

/** 歌曲信息 / 下首预览那一行的小条（[bias] -1 靠左、0 居中、1 靠右；位置示意图里用主题强调色）。 */
private fun DrawScope.drawGlyphSongInfoBar(
    bias: Float,
    top: Float,
    color: Color = GlyphLyricDimColor,
    withIcon: Boolean = false,
) {
    val barHeight = size.height * 0.08f
    val barWidth = size.width * 0.3f
    val inset = size.width * 0.12f
    val free = size.width - inset * 2f - barWidth
    val left = inset + free * (bias + 1f) / 2f
    if (withIcon) {
        // 歌名前的小音符：一个圆点，示意「音乐图标显示」。
        drawCircle(color, barHeight * 0.9f, Offset(left - barHeight * 1.6f, size.height * top + barHeight / 2f))
    }
    drawRoundRect(
        color,
        topLeft = Offset(left, size.height * top),
        size = Size(barWidth, barHeight),
        cornerRadius = CornerRadius(barHeight / 2f),
    )
}

/** 位置三格的示意图：主题色短条标出歌曲信息（在歌词上方）或下首歌曲预览（在歌词下方）的对齐。 */
@Composable
internal fun AodAlignmentGlyph(position: Int, songInfo: Boolean) {
    val accent = MiuixTheme.colorScheme.primary
    val bias = when (position) {
        RootConstants.AOD_SONG_INFO_POSITION_LEFT -> -1f
        RootConstants.AOD_SONG_INFO_POSITION_RIGHT -> 1f
        else -> 0f
    }
    Canvas(modifier = Modifier.size(width = GlyphWidth, height = GlyphHeight)) {
        drawGlyphScreen()
        if (songInfo) {
            drawGlyphSongInfoBar(bias = bias, top = 0.2f, color = accent)
            drawGlyphLyrics(top = 0.46f)
        } else {
            drawGlyphLyrics(top = 0.2f)
            drawGlyphSongInfoBar(bias = bias, top = 0.72f, color = accent)
        }
    }
}

/** 锁屏 AOD 显示样式两格示意图：歌词卡片 / 全屏Standby。 */
@Composable
internal fun AodLockScreenStyleGlyph(style: Int) {
    val accent = MiuixTheme.colorScheme.primary
    Canvas(modifier = Modifier.size(width = GlyphWidth, height = GlyphHeight)) {
        drawGlyphScreen()
        if (style == RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY) {
            val coverSide = size.height * 0.64f
            val coverLeft = size.width * 0.10f
            val coverTop = (size.height - coverSide) / 2f
            drawRoundRect(
                color = accent.copy(alpha = 0.90f),
                topLeft = Offset(coverLeft, coverTop),
                size = Size(coverSide, coverSide),
                cornerRadius = CornerRadius(coverSide * 0.16f),
            )
            val rightLeft = coverLeft + coverSide + size.width * 0.08f
            val rightWidth = size.width * 0.88f - rightLeft
            val titleH = size.height * 0.08f
            drawRoundRect(
                color = GlyphLyricDimColor,
                topLeft = Offset(rightLeft, coverTop + size.height * 0.04f),
                size = Size(rightWidth * 0.55f, titleH),
                cornerRadius = CornerRadius(titleH / 2f),
            )
            val lyricH = size.height * 0.11f
            drawRoundRect(
                color = GlyphLyricColor,
                topLeft = Offset(rightLeft, coverTop + size.height * 0.28f),
                size = Size(rightWidth, lyricH),
                cornerRadius = CornerRadius(lyricH / 2f),
            )
            drawRoundRect(
                color = GlyphLyricDimColor,
                topLeft = Offset(rightLeft, coverTop + size.height * 0.48f),
                size = Size(rightWidth * 0.78f, lyricH * 0.85f),
                cornerRadius = CornerRadius(lyricH / 2f),
            )
        } else {
            val cardW = size.width * 0.68f
            val cardH = size.height * 0.70f
            val cardLeft = (size.width - cardW) / 2f
            val cardTop = (size.height - cardH) / 2f
            drawRoundRect(
                color = Color(0xFF28282B),
                topLeft = Offset(cardLeft, cardTop),
                size = Size(cardW, cardH),
                cornerRadius = CornerRadius(size.height * 0.14f),
            )
            val miniCover = cardH * 0.32f
            drawRoundRect(
                color = accent.copy(alpha = 0.85f),
                topLeft = Offset(cardLeft + cardW * 0.10f, cardTop + cardH * 0.16f),
                size = Size(miniCover, miniCover),
                cornerRadius = CornerRadius(miniCover * 0.25f),
            )
            val lineH = cardH * 0.12f
            drawRoundRect(
                color = GlyphLyricColor,
                topLeft = Offset(cardLeft + cardW * 0.16f, cardTop + cardH * 0.62f),
                size = Size(cardW * 0.68f, lineH),
                cornerRadius = CornerRadius(lineH / 2f),
            )
        }
    }
}
