package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.aod

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.ClassicAodSongInfoConfig
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.AodLyricAlignment
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.AodLyricRow
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.AodMediaLyricPolicy
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.NotificationMediaAodLyricHooker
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
internal const val AOD_APP_ICON_TEST_TAG = "aod_app_icon"
internal const val AOD_FOCUS_PILL_TEST_TAG = "aod_focus_pill"

/** 示例歌曲：原句、罗马音、下一句为日文，只有翻译随界面语言变化。 */
private const val SAMPLE_TITLE = "星降る夜"
private const val SAMPLE_ARTIST = "Hoshino"
private const val SAMPLE_MAIN = "星が降る夜に"
private const val SAMPLE_ROMA = "hoshi ga furu yoru ni"
private const val SAMPLE_NEXT = "君の名前を呼んだ"

/** 预览按 393dp 宽屏幕上的真实尺寸排版，再整体缩放进设置卡片（同媒体通知卡片预览）。 */
private val ScreenWidth = 393.dp
private val AodScreenColor = Color.Black
private val AodScreenCorner = 22.dp

/** 逐字效果的静态一帧：唱到一半，扫光边缘有一小段过渡，未唱部分按 AodWordSyncTextView.DIM_ALPHA_FACTOR 压暗。 */
private const val WORD_SYNC_PREVIEW_PROGRESS = 0.5f
private const val WORD_SYNC_PREVIEW_EDGE = 0.1f
private const val WORD_SYNC_DIM_ALPHA = 0.4f

/** 一组歌词行的字体与配色（真机上按 TextView 逐行设置）。 */
private class AodLyricLook(
    val mainFont: FontFamily,
    val mainColor: Color,
    val secondaryFont: FontFamily,
    val secondaryColor: Color,
    /** 相邻两行之间的距离；第一行顶上不留。 */
    val lineGap: Dp,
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
    val sampleTranslation = stringResource(R.string.sample_aod_translation)
    val sample = remember(sampleTranslation) {
        PreviewSong(
            title = SAMPLE_TITLE,
            artist = SAMPLE_ARTIST,
            lyric = SAMPLE_MAIN,
            translation = sampleTranslation,
            roma = SAMPLE_ROMA,
            nextLyric = SAMPLE_NEXT,
        )
    }
    // 有歌在播放时换成系统界面正在显示的歌词、歌名、封面和播放器图标，没在播放时用示例。
    val song = rememberPreviewSong(sample)
    Card(modifier = modifier) {
        BoxWithConstraints(modifier = Modifier.padding(16.dp).fillMaxWidth()) {
            val outer = LocalDensity.current
            val scale = constraints.maxWidth / (ScreenWidth.value * outer.density)
            CompositionLocalProvider(LocalDensity provides Density(outer.density * scale, outer.fontScale)) {
                Box(
                    modifier = Modifier
                        .requiredWidth(ScreenWidth)
                        .squircleClip(cornerRadius = AodScreenCorner)
                        .squircleBackground(color = AodScreenColor, cornerRadius = AodScreenCorner)
                        .testTag(AOD_PREVIEW_TEST_TAG),
                ) {
                    if (state.spec.hasSongInfo) ClassicAodScreen(state, song) else LockScreenAodScreen(state, song)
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
    val look = AodLyricLook(
        mainFont = TitleFont,
        mainColor = LockTitleColor,
        secondaryFont = ArtistFont,
        secondaryColor = LockArtistColor,
        lineGap = NotificationMediaAodLyricHooker.LOCK_SCREEN_AOD_LINE_GAP_DP.dp,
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
        mainAlignedRight = false,
        // 示例的下一句是对唱的另一位歌手，用来展示「对唱歌词」；当前播放不知道对唱方向，按单人排。
        nextAlignedRight = !song.isLive,
        duetLyrics = state.duetLyrics,
        centerNonDuetSong = false,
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
                    style = mainStyle(look, state.mainTextSize, state.wordSyncEffect),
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
                    // 下句歌词样式：「和声」用主句的字体与颜色、和声字号；「翻译」用翻译的字体、颜色与字号。
                    style = if (nextAsBacking) {
                        TextStyle(color = look.mainColor, fontFamily = look.mainFont, fontSize = state.backingTextSize.sp)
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

private fun mainStyle(look: AodLyricLook, textSize: Int, wordSync: Boolean): TextStyle {
    val base = TextStyle(fontSize = textSize.sp, fontFamily = look.mainFont)
    if (!wordSync) return base.copy(color = look.mainColor)
    val dim = look.mainColor.copy(alpha = look.mainColor.alpha * WORD_SYNC_DIM_ALPHA)
    return base.copy(
        brush = Brush.horizontalGradient(
            0f to look.mainColor,
            WORD_SYNC_PREVIEW_PROGRESS to look.mainColor,
            WORD_SYNC_PREVIEW_PROGRESS + WORD_SYNC_PREVIEW_EDGE to dim,
            1f to dim,
        ),
    )
}

/** 一行示例歌词：对齐方式变化时平滑移动，出现和消失走统一展开收起动画。 */
@Composable
private fun PreviewLine(text: String, visible: Boolean, bias: Float, topGap: Dp, style: TextStyle) {
    val animatedBias by animateFloatAsState(targetValue = bias, label = "aodPreviewLineBias")
    AnimatedVisibility(visible = visible, enter = SectionEnter, exit = SectionExit) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = topGap),
            contentAlignment = BiasAlignment(animatedBias, 0f),
        ) {
            Text(
                text = text,
                style = style,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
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
