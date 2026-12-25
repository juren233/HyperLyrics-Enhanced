/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.aod

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.LinearGradient as AndroidLinearGradient
import android.graphics.Paint as AndroidPaint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import top.yukonga.miuix.kmp.basic.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.juren233.hyperlyricsenhanced.root.island.IslandRealRhythmGeometry
import com.juren233.hyperlyricsenhanced.root.mediacard.background.AppleLyricsFlowRenderer
import com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaFlowArtwork
import com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaFlowTone
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyAodPolicy
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyNoLyricPolicy
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.WindowScreenshot
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.media.ArtistFont
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.media.TitleFont
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToInt

/**
 * 全屏 Standby 极简无词模式两套实际尺寸重做方案（A / B）与双向过渡关键帧渲染：
 * - A：歌名旁紧凑音频律动，日期时间对应另一侧，进度条横贯下方，通知图标与下一首共用底部左右位；
 * - B：大时钟为主，通知图标靠时间分组，曲目信息与律动共行，进度线作底边；
 * - 每张 PNG 输出真实屏幕比例高清晰度独立图（横屏 852×393dp / 竖屏 393×852dp），避免小拼图失真。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "zh-rCN-w1020dp-h1950dp-xhdpi")
class StandbyNoLyricProposalsRenderTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private var controller: org.robolectric.android.controller.ActivityController<ComponentActivity>? = null

    @After
    fun tearDown() {
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
    }

    @Test
    fun `render full size proposals A and B and transition keyframes`() {
        val outDir = File("build/standby-no-lyric-proposals").apply { mkdirs() }
        val cover = buildArtworkBitmap()

        val fullState = ProposalSample(
            title = "Gymnopédie No. 1",
            artist = "Erik Satie",
            time = "06:13",
            date = "12月20日 周日",
            showRhythm = true,
            showProgress = true,
            showIcons = true,
            nextSong = "下一首：Moonlight Sonata",
            iconCount = 3,
            overflow = 1,
        )
        val minimalOff = fullState.copy(
            showRhythm = false,
            showProgress = false,
            showIcons = false,
            nextSong = "",
        )
        val longTitleNoNext = fullState.copy(
            title = "Clair de Lune (Suite Bergamasque, L. 75 - III. Andante très expressif)",
            artist = "Claude Debussy · Orchestre Symphonique",
            nextSong = "",
            iconCount = 4,
            overflow = 2,
        )
        val singleProgressOnly = fullState.copy(
            showRhythm = false,
            showProgress = true,
            showIcons = false,
            nextSong = "",
            durationMs = -1L,
        )

        val generated = listOf(
            // 方案 A — 横屏 / 竖屏（全开）
            renderPng(outDir, "proposal_A_landscape_full.png", "a_land_full") {
                LabeledScreen("方案 A（紧凑信息平衡式）· 横屏 · 全部开启", 852.dp, 393.dp) {
                    StandbyProposalScreen(true, cover, fullState, ProposalVariant.A)
                }
            },
            renderPng(outDir, "proposal_A_portrait_full.png", "a_port_full") {
                LabeledScreen("方案 A（紧凑信息平衡式）· 竖屏 · 全部开启", 393.dp, 852.dp) {
                    StandbyProposalScreen(false, cover, fullState, ProposalVariant.A)
                }
            },
            // 方案 A — 精简对比（长标题无下一首 + 全关）
            renderPng(outDir, "proposal_A_landscape_edge.png", "a_land_edge") {
                Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    LabeledScreen("方案 A · 横屏 · 长标题 + 无下一首（图标不挤压）", 852.dp, 393.dp) {
                        StandbyProposalScreen(true, cover, longTitleNoNext, ProposalVariant.A)
                    }
                    LabeledScreen("方案 A · 横屏 · 全部关闭（空间完全回收）", 852.dp, 393.dp) {
                        StandbyProposalScreen(true, cover, minimalOff, ProposalVariant.A)
                    }
                }
            },
            renderPng(outDir, "proposal_A_portrait_edge.png", "a_port_edge") {
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    LabeledScreen("方案 A · 竖屏 · 仅进度条（未知时长）", 393.dp, 852.dp) {
                        StandbyProposalScreen(false, cover, singleProgressOnly, ProposalVariant.A)
                    }
                    LabeledScreen("方案 A · 竖屏 · 全部关闭", 393.dp, 852.dp) {
                        StandbyProposalScreen(false, cover, minimalOff, ProposalVariant.A)
                    }
                }
            },
            // 方案 B — 横屏 / 竖屏（全开）
            renderPng(outDir, "proposal_B_landscape_full.png", "b_land_full") {
                LabeledScreen("方案 B（大时钟主角式）· 横屏 · 全部开启", 852.dp, 393.dp) {
                    StandbyProposalScreen(true, cover, fullState, ProposalVariant.B)
                }
            },
            renderPng(outDir, "proposal_B_portrait_full.png", "b_port_full") {
                LabeledScreen("方案 B（大时钟主角式）· 竖屏 · 全部开启", 393.dp, 852.dp) {
                    StandbyProposalScreen(false, cover, fullState, ProposalVariant.B)
                }
            },
            // 方案 B — 精简对比（长标题无下一首 + 全关）
            renderPng(outDir, "proposal_B_landscape_edge.png", "b_land_edge") {
                Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    LabeledScreen("方案 B · 横屏 · 长标题 + 无下一首（律动不被挤掉）", 852.dp, 393.dp) {
                        StandbyProposalScreen(true, cover, longTitleNoNext, ProposalVariant.B)
                    }
                    LabeledScreen("方案 B · 横屏 · 全部关闭（大时钟紧凑居中）", 852.dp, 393.dp) {
                        StandbyProposalScreen(true, cover, minimalOff, ProposalVariant.B)
                    }
                }
            },
            renderPng(outDir, "proposal_B_portrait_edge.png", "b_port_edge") {
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    LabeledScreen("方案 B · 竖屏 · 仅进度条（未知时长）", 393.dp, 852.dp) {
                        StandbyProposalScreen(false, cover, singleProgressOnly, ProposalVariant.B)
                    }
                    LabeledScreen("方案 B · 竖屏 · 全部关闭", 393.dp, 852.dp) {
                        StandbyProposalScreen(false, cover, minimalOff, ProposalVariant.B)
                    }
                }
            },
            // 双向过渡关键帧（有词 ↔ 无词，基于真实 StandbyNoLyricPolicy.evaluateTransitionFrame，原生分辨率无裁切）
            renderPng(outDir, "transition_keyframes_landscape.png", "trans_land") {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text(
                        text = "有词 ↔ 极简无词 双向过渡关键帧（歌词跟随标题下移并先行淡出，零重叠）",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    listOf(0f, 0.30f, 0.65f, 1.0f).forEach { p ->
                        LabeledScreen("p = ${"%.2f".format(p)}", 852.dp, 393.dp) {
                            StandbyTransitionKeyframeScreen(cover, fullState, p)
                        }
                    }
                }
            },
        )
        generated.forEach { assertTrue("${it.name} missing or empty", it.exists() && it.length() > 10_000L) }
    }

    private fun renderPng(
        outDir: File,
        filename: String,
        tag: String,
        content: @Composable () -> Unit,
    ): File {
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
        val built = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller = built
        val activity = built.get()
        activity.setContent {
            ThemeUtils.MiuixThemeWrapper {
                Box(
                    modifier = Modifier
                        .background(Color(0xFF0A0B0F))
                        .padding(18.dp)
                        .testTag(tag),
                ) {
                    content()
                }
            }
        }
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
        }
        val bounds = compose.onNodeWithTag(tag, useUnmergedTree = true)
            .fetchSemanticsNode()
            .boundsInWindow
        val full = WindowScreenshot.capture(activity)
        val l = bounds.left.roundToInt().coerceIn(0, full.width - 1)
        val t = bounds.top.roundToInt().coerceIn(0, full.height - 1)
        val w = bounds.width.roundToInt().coerceIn(1, full.width - l)
        val h = bounds.height.roundToInt().coerceIn(1, full.height - t)
        val cropped = Bitmap.createBitmap(full, l, t, w, h)
        val out = File(outDir, filename)
        FileOutputStream(out).use { fos -> cropped.compress(Bitmap.CompressFormat.PNG, 100, fos) }
        return out
    }
}

private enum class ProposalVariant { A, B }

private data class ProposalSample(
    val title: String,
    val artist: String,
    val time: String,
    val date: String,
    val showRhythm: Boolean,
    val showProgress: Boolean,
    val showIcons: Boolean,
    val nextSong: String,
    val iconCount: Int,
    val overflow: Int,
    val positionMs: Long = 83_000L,
    val durationMs: Long = 225_000L,
    val rhythmLevels: FloatArray = floatArrayOf(0.28f, 0.78f, 0.96f, 0.58f, 0.36f),
)

@Composable
private fun LabeledScreen(
    label: String,
    width: Dp,
    height: Dp,
    content: @Composable () -> Unit,
) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(
            text = label,
            color = Color(0xCCFFFFFF),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .size(width, height)
                .clip(RoundedCornerShape(22.dp))
                .background(Color.Black),
        ) {
            content()
        }
    }
}

@Composable
private fun StandbyBackdrop(cover: Bitmap, widthDp: Float, heightDp: Float, isLandscape: Boolean) {
    val context = LocalContext.current
    val flowArtwork = remember(cover) { MediaFlowArtwork.prepare(cover, blur = false) }
    val flowRenderer = remember(flowArtwork) {
        flowArtwork?.let { AppleLyricsFlowRenderer(context, it) }
    }
    DisposableEffect(flowRenderer) {
        onDispose { flowRenderer?.release() }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(Color.Black)
                val renderer = flowRenderer ?: return@drawBehind
                drawIntoCanvas { canvas ->
                    renderer.draw(
                        canvas = canvas.nativeCanvas,
                        width = size.width.roundToInt().coerceAtLeast(1),
                        height = size.height.roundToInt().coerceAtLeast(1),
                        seconds = 3.5f,
                        fraction = 1f,
                        tone = MediaFlowTone.DARK,
                    )
                }
            },
    )
    val metrics = StandbyAodPolicy.resolveLayoutMetrics(
        canvasWidth = widthDp,
        canvasHeight = heightDp,
        cutoutLeft = if (isLandscape) 38f else 0f,
        cutoutRight = 0f,
        density = 1f,
        fullHeightFraction = 0f,
        coverAspectRatio = 1f,
        cutoutTop = if (isLandscape) 0f else 42f,
        cutoutBottom = 0f,
    )
    val coverCorner = (metrics.coverSide * StandbyAodPolicy.COVER_CORNER_FRACTION).dp
    Image(
        bitmap = cover.asImageBitmap(),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .offset(x = metrics.coverLeft.dp, y = metrics.coverTop.dp)
            .size(metrics.coverWidth.dp, metrics.coverSide.dp)
            .shadow(18.dp, RoundedCornerShape(coverCorner))
            .clip(RoundedCornerShape(coverCorner)),
    )
}

@Composable
private fun StandbyProposalScreen(
    isLandscape: Boolean,
    cover: Bitmap,
    sample: ProposalSample,
    variant: ProposalVariant,
) {
    val w = if (isLandscape) 852f else 393f
    val h = if (isLandscape) 393f else 852f
    val metrics = StandbyAodPolicy.resolveLayoutMetrics(
        canvasWidth = w,
        canvasHeight = h,
        cutoutLeft = if (isLandscape) 38f else 0f,
        cutoutRight = 0f,
        density = 1f,
        fullHeightFraction = 0f,
        coverAspectRatio = 1f,
        cutoutTop = if (isLandscape) 0f else 42f,
        cutoutBottom = 0f,
    )
    Box(modifier = Modifier.fillMaxSize()) {
        StandbyBackdrop(cover, w, h, isLandscape)
        Box(
            modifier = Modifier
                .offset(x = metrics.rightPanelLeft.dp, y = metrics.rightPanelTop.dp)
                .size(metrics.rightPanelWidth.dp, metrics.rightPanelHeight.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            when (variant) {
                ProposalVariant.A -> ProposalAContent(sample, isLandscape)
                ProposalVariant.B -> ProposalBContent(sample, isLandscape)
            }
        }
    }
}

/** 方案 A：歌名旁紧凑音频律动，日期时间对应另一侧，进度条横贯下方，通知图标与下一首共用底部左右位。 */
@Composable
private fun ProposalAContent(sample: ProposalSample, isLandscape: Boolean) {
    val titleSize = if (isLandscape) 21.sp else 20.sp
    val clockSize = if (isLandscape) 22.sp else 21.sp
    Column(modifier = Modifier.fillMaxWidth()) {
        // 第 1 行：歌名 + 紧凑律动（左） | 时间（右）
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = sample.title,
                    color = Color.White,
                    fontSize = titleSize,
                    fontFamily = TitleFont,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (sample.showRhythm) {
                    Spacer(modifier = Modifier.width(10.dp))
                    RhythmGlyph(levels = sample.rhythmLevels, heightDp = 18.dp)
                }
            }
            Spacer(modifier = Modifier.width(14.dp))
            Text(
                text = sample.time,
                color = Color(0xF5FFFFFF),
                fontSize = clockSize,
                fontFamily = TitleFont,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                style = TextStyle(fontFeatureSettings = StandbyAodPolicy.CLOCK_FONT_FEATURE_SETTINGS),
            )
        }
        // 第 2 行：歌手（左） | 日期星期（右）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = sample.artist,
                color = Color(0xB3FFFFFF),
                fontSize = 14.sp,
                fontFamily = ArtistFont,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(14.dp))
            Text(
                text = sample.date,
                color = Color(0x99FFFFFF),
                fontSize = 13.sp,
                fontFamily = ArtistFont,
                maxLines = 1,
                style = TextStyle(fontFeatureSettings = StandbyAodPolicy.CLOCK_FONT_FEATURE_SETTINGS),
            )
        }
        // 中部：横贯宽度的极细进度条
        if (sample.showProgress) {
            Spacer(modifier = Modifier.height(if (isLandscape) 20.dp else 22.dp))
            MinimalProgressBar(sample.positionMs, sample.durationMs, heightDp = 3.5.dp, showLabels = true)
        }
        // 底部：通知图标（左）与下一首（右）共用同一行，任一缺失自动回收
        val hasIcons = sample.showIcons && sample.iconCount > 0
        val hasNext = sample.nextSong.isNotBlank()
        if (hasIcons || hasNext) {
            Spacer(modifier = Modifier.height(if (isLandscape) 16.dp else 18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (hasIcons) {
                    NotificationIconStrip(count = sample.iconCount, overflow = sample.overflow, iconSize = 20.dp)
                }
                if (hasIcons && hasNext) {
                    Spacer(modifier = Modifier.width(16.dp))
                }
                if (hasNext) {
                    Text(
                        text = sample.nextSong,
                        color = Color(0x8CFFFFFF),
                        fontSize = 12.5.sp,
                        fontFamily = ArtistFont,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = if (hasIcons) androidx.compose.ui.text.style.TextAlign.End else androidx.compose.ui.text.style.TextAlign.Start,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

/** 方案 B：大时钟为主，通知图标靠时间分组，曲目信息与律动共行，进度线作底边。 */
@Composable
private fun ProposalBContent(sample: ProposalSample, isLandscape: Boolean) {
    val bigClockSize = if (isLandscape) 56.sp else 50.sp
    Column(modifier = Modifier.fillMaxWidth()) {
        // 顶部主角：大时钟 + 日期/星期 + 通知图标分组
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                text = sample.time,
                color = Color.White,
                fontSize = bigClockSize,
                fontFamily = TitleFont,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                style = TextStyle(
                    fontFeatureSettings = StandbyAodPolicy.CLOCK_FONT_FEATURE_SETTINGS,
                    letterSpacing = (-1.2).sp,
                ),
            )
            Spacer(modifier = Modifier.width(14.dp))
            Column(
                modifier = Modifier.padding(bottom = if (isLandscape) 9.dp else 7.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = sample.date,
                    color = Color(0xB3FFFFFF),
                    fontSize = 13.5.sp,
                    fontFamily = ArtistFont,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    style = TextStyle(fontFeatureSettings = StandbyAodPolicy.CLOCK_FONT_FEATURE_SETTINGS),
                )
                if (sample.showIcons && sample.iconCount > 0) {
                    NotificationIconStrip(count = sample.iconCount, overflow = sample.overflow, iconSize = 18.dp)
                }
            }
        }
        Spacer(modifier = Modifier.height(if (isLandscape) 20.dp else 24.dp))
        // 曲目信息行：歌名 / 歌手（左） + 音频律动（右）
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = sample.title,
                    color = Color(0xF5FFFFFF),
                    fontSize = if (isLandscape) 18.sp else 17.5.sp,
                    fontFamily = TitleFont,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = sample.artist,
                    color = Color(0xA6FFFFFF),
                    fontSize = 13.sp,
                    fontFamily = ArtistFont,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            if (sample.showRhythm) {
                Spacer(modifier = Modifier.width(14.dp))
                RhythmGlyph(levels = sample.rhythmLevels, heightDp = 22.dp)
            }
        }
        // 底边进度线
        if (sample.showProgress) {
            Spacer(modifier = Modifier.height(14.dp))
            MinimalProgressBar(sample.positionMs, sample.durationMs, heightDp = 2.5.dp, showLabels = true)
        }
        // 弱层级下一首（贴底，无则完全回收）
        if (sample.nextSong.isNotBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = sample.nextSong,
                color = Color(0x73FFFFFF),
                fontSize = 12.sp,
                fontFamily = ArtistFont,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun StandbyTransitionKeyframeScreen(
    cover: Bitmap,
    sample: ProposalSample,
    progress: Float,
) {
    val metrics = StandbyAodPolicy.resolveLayoutMetrics(
        canvasWidth = 852f,
        canvasHeight = 393f,
        cutoutLeft = 38f,
        cutoutRight = 0f,
        density = 1f,
        fullHeightFraction = 0f,
        coverAspectRatio = 1f,
        cutoutTop = 0f,
        cutoutBottom = 0f,
    )
    val frame = StandbyNoLyricPolicy.evaluateTransitionFrame(
        progress = progress,
        headerHeightPx = 56f,
        minimalExtrasHeightPx = 92f,
        panelHeightPx = metrics.rightPanelHeight,
        density = 1f,
    )
    Box(modifier = Modifier.fillMaxSize()) {
        StandbyBackdrop(cover, 852f, 393f, true)
        Box(
            modifier = Modifier
                .offset(x = metrics.rightPanelLeft.dp, y = metrics.rightPanelTop.dp)
                .size(metrics.rightPanelWidth.dp, metrics.rightPanelHeight.dp),
        ) {
            // 标题 + 时间连续位移
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { translationY = frame.headerTranslationY.dp.toPx() },
            ) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = sample.title,
                        color = Color.White,
                        fontSize = 21.sp,
                        fontFamily = TitleFont,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = sample.time,
                        color = Color(0xF5FFFFFF),
                        fontSize = 22.sp,
                        fontFamily = TitleFont,
                        fontWeight = FontWeight.Bold,
                        style = TextStyle(fontFeatureSettings = StandbyAodPolicy.CLOCK_FONT_FEATURE_SETTINGS),
                    )
                }
                Row(modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    Text(text = sample.artist, color = Color(0xB3FFFFFF), fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Text(text = sample.date, color = Color(0x99FFFFFF), fontSize = 13.sp)
                }
            }
            // 歌词区淡出 + 短距离上移
            if (frame.lyricsAlpha > 0.001f) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .offset(y = 74.dp)
                        .graphicsLayer {
                            alpha = frame.lyricsAlpha
                            translationY = frame.lyricsTranslationY.dp.toPx()
                        },
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("静かな夜に", color = Color(0x66FFFFFF), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text("星が降る森の中で", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                    Text("在群星坠落的森林里", color = Color(0xB3FFFFFF), fontSize = 15.sp)
                    Text("そっと目を閉じて", color = Color(0x55FFFFFF), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
            }
            // 极简组件区短距离上浮淡入（以方案 A 骨架为例）
            if (frame.minimalAlpha > 0.001f) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .offset(y = 74.dp)
                        .graphicsLayer {
                            alpha = frame.minimalAlpha
                            translationY = frame.minimalTranslationY.dp.toPx()
                        },
                ) {
                    MinimalProgressBar(sample.positionMs, sample.durationMs, heightDp = 3.5.dp, showLabels = true)
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        NotificationIconStrip(count = sample.iconCount, overflow = sample.overflow, iconSize = 20.dp)
                        Spacer(modifier = Modifier.width(16.dp))
                        Text(
                            text = sample.nextSong,
                            color = Color(0x8CFFFFFF),
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = androidx.compose.ui.text.style.TextAlign.End,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RhythmGlyph(levels: FloatArray, heightDp: Dp) {
    val wDp = heightDp * 1.15f
    Box(
        modifier = Modifier
            .size(wDp, heightDp)
            .drawBehind {
                val side = minOf(size.width, size.height)
                if (side <= 0f) return@drawBehind
                val scale = side / IslandRealRhythmGeometry.CANVAS_SIZE
                val ox = (size.width - side) / 2f
                val oy = (size.height - side) / 2f
                val barW = IslandRealRhythmGeometry.BAR_WIDTH * scale
                val corner = CornerRadius(barW / 2f, barW / 2f)
                for (i in 0 until IslandRealRhythmGeometry.BAR_COUNT) {
                    val lv = levels.getOrElse(i) { 0f }
                    val barH = IslandRealRhythmGeometry.height(lv) * scale
                    val cx = ox + IslandRealRhythmGeometry.CENTER_X[i] * scale
                    val cy = oy + IslandRealRhythmGeometry.CENTER_Y * scale
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color(0xF5FFFFFF), Color(0xB3FFFFFF)),
                            startY = cy - barH / 2f,
                            endY = cy + barH / 2f,
                        ),
                        topLeft = Offset(cx - barW / 2f, cy - barH / 2f),
                        size = Size(barW, barH),
                        cornerRadius = corner,
                    )
                }
            },
    )
}

@Composable
private fun MinimalProgressBar(
    positionMs: Long,
    durationMs: Long,
    heightDp: Dp,
    showLabels: Boolean,
) {
    val fraction = StandbyNoLyricPolicy.progressFraction(positionMs, durationMs)
    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(heightDp)
                .background(Color(0x3DFFFFFF), RoundedCornerShape(50)),
        ) {
            if (fraction != null && fraction > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .height(heightDp)
                        .background(Color(0xE6FFFFFF), RoundedCornerShape(50)),
                )
            }
        }
        if (showLabels) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 5.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = StandbyNoLyricPolicy.formatTimeMs(positionMs),
                    color = Color(0xA6FFFFFF),
                    fontSize = 11.sp,
                    fontFamily = ArtistFont,
                    style = TextStyle(fontFeatureSettings = StandbyAodPolicy.CLOCK_FONT_FEATURE_SETTINGS),
                )
                if (durationMs > 0L) {
                    Text(
                        text = StandbyNoLyricPolicy.formatTimeMs(durationMs),
                        color = Color(0xA6FFFFFF),
                        fontSize = 11.sp,
                        fontFamily = ArtistFont,
                        style = TextStyle(fontFeatureSettings = StandbyAodPolicy.CLOCK_FONT_FEATURE_SETTINGS),
                    )
                }
            }
        }
    }
}

@Composable
private fun NotificationIconStrip(count: Int, overflow: Int, iconSize: Dp) {
    val tints = listOf(Color(0xE6FFFFFF), Color(0xD9FFFFFF), Color(0xCCFFFFFF), Color(0xBFFFFFFF), Color(0xB3FFFFFF))
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        repeat(count.coerceAtMost(5)) { idx ->
            Box(
                modifier = Modifier
                    .size(iconSize)
                    .background(Color.White.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
                    .border(0.5.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(6.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(iconSize * 0.42f)
                        .background(tints[idx % tints.size], if (idx % 2 == 0) CircleShape else RoundedCornerShape(2.dp)),
                )
            }
        }
        if (overflow > 0) {
            Text(
                text = "+$overflow",
                color = Color(0xA6FFFFFF),
                fontSize = 11.sp,
                fontFamily = ArtistFont,
                style = TextStyle(fontFeatureSettings = StandbyAodPolicy.CLOCK_FONT_FEATURE_SETTINGS),
            )
        }
    }
}

private fun buildArtworkBitmap(): Bitmap {
    val size = 512
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    val bgPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        shader = AndroidLinearGradient(
            0f,
            0f,
            size.toFloat(),
            size.toFloat(),
            intArrayOf(0xFF1A2952.toInt(), 0xFF3E4E88.toInt(), 0xFF7B6AA6.toInt(), 0xFFD99A8E.toInt()),
            floatArrayOf(0f, 0.35f, 0.68f, 1f),
            Shader.TileMode.CLAMP,
        )
    }
    canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), bgPaint)
    val moonPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        shader = AndroidLinearGradient(
            size * 0.3f,
            size * 0.18f,
            size * 0.7f,
            size * 0.62f,
            0xFFFDF3DF.toInt(),
            0xFFE9C3B0.toInt(),
            Shader.TileMode.CLAMP,
        )
    }
    canvas.drawCircle(size * 0.5f, size * 0.42f, size * 0.2f, moonPaint)
    val wavePaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        color = 0x55182240
    }
    canvas.drawRoundRect(RectF(0f, size * 0.66f, size.toFloat(), size.toFloat()), 0f, 0f, wavePaint)
    val glint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        color = 0x88FDF3DF.toInt()
    }
    canvas.drawRoundRect(RectF(size * 0.36f, size * 0.74f, size * 0.64f, size * 0.765f), 8f, 8f, glint)
    canvas.drawRoundRect(RectF(size * 0.42f, size * 0.805f, size * 0.58f, size * 0.825f), 8f, 8f, glint)
    return bmp
}
