/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.aod

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.LinearGradient as AndroidLinearGradient
import android.graphics.Paint as AndroidPaint
import android.graphics.Shader
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Looper
import android.view.View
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
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.lyric.AppleLyricsBlurPolicy
import com.juren233.hyperlyricsenhanced.root.mediacard.background.AppleLyricsFlowRenderer
import com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaFlowArtwork
import com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaFlowTone
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyAodPolicy
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyChargingCanvas
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyChargingPolicy
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyChargingTimeline
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyLandscapeCutoutInsets
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyNotificationCandidate
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyNotificationCanvas
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyNotificationPolicy
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.WindowScreenshot
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.media.ArtistFont
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.media.TitleFont
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import org.junit.After
import org.junit.Assert.assertEquals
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
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 竖屏全屏 Standby 最终真实布局本地渲染验证：
 * - 静态（1:1）：横屏布局坐标 90° 转置，居中圆角方封面上方避让挖孔，下方正立歌名/时钟与歌词；
 * - 动态（3:4 全宽 / 1:1 居中裁切）：顶部全出血 x=0, y=0, 宽 W 高 4W/3，无圆角无边框，画幅下部逐渐增大模糊并渐隐至流光背景；
 * - 覆盖层：MagSafe 充电环与通知 Stage 1 / Stage 2。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "zh-rCN-w1360dp-h1020dp-xhdpi")
class StandbyPortraitProposalsPreviewTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private var controller: org.robolectric.android.controller.ActivityController<ComponentActivity>? = null

    @After
    fun tearDown() {
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
    }

    @Test
    fun `render final portrait static dynamic full-bleed and overlay previews`() {
        val outDir = File("build/standby-portrait-previews").apply { mkdirs() }
        val squareCover = buildSquareCoverBitmap()
        val dynamic34Cover = buildDynamic34CoverBitmap()
        val cutoutTopDp = 42f

        val staticMetrics = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = PHONE_WIDTH_DP,
            canvasHeight = PHONE_HEIGHT_DP,
            cutoutLeft = 0f,
            cutoutRight = 0f,
            density = 1f,
            fullHeightFraction = 0f,
            coverAspectRatio = 1f,
            cutoutTop = cutoutTopDp,
            cutoutBottom = 0f,
        )
        assertTrue(staticMetrics.isPortraitLayout)
        assertEquals(cutoutTopDp, staticMetrics.coverTop, 0.01f)
        assertEquals(staticMetrics.coverWidth, staticMetrics.coverSide, 0.01f)
        assertEquals(PHONE_WIDTH_DP / 2f, staticMetrics.coverLeft + staticMetrics.coverWidth / 2f, 0.01f)
        assertTrue(staticMetrics.rightPanelTop > staticMetrics.coverTop + staticMetrics.coverSide)

        val dynamicMetrics = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = PHONE_WIDTH_DP,
            canvasHeight = PHONE_HEIGHT_DP,
            cutoutLeft = 0f,
            cutoutRight = 0f,
            density = 1f,
            fullHeightFraction = 1f,
            coverAspectRatio = 0.75f,
            cutoutTop = cutoutTopDp,
            cutoutBottom = 0f,
        )
        assertEquals(0f, dynamicMetrics.coverLeft, 0.001f)
        assertEquals(0f, dynamicMetrics.coverTop, 0.001f)
        assertEquals(PHONE_WIDTH_DP, dynamicMetrics.coverWidth, 0.001f)
        assertEquals(PHONE_WIDTH_DP * 4f / 3f, dynamicMetrics.coverCoreHeight, 0.01f)
        assertEquals(
            PHONE_WIDTH_DP * 4f / 3f * StandbyAodPolicy.PORTRAIT_DYNAMIC_BLEED_HEIGHT_MULTIPLIER,
            dynamicMetrics.coverSide,
            0.01f,
        )
        assertEquals(0f, StandbyAodPolicy.resolveCoverCornerRadiusPx(dynamicMetrics.coverSide, 1f), 0.001f)

        val finalBoardOut = renderBoardToPng(
            tag = "board_final_portrait",
            outFile = File(outDir, "portrait_final_static_and_dynamic.png"),
        ) {
            PortraitFinalLayoutBoard(
                squareCover = squareCover,
                dynamic34Cover = dynamic34Cover,
                cutoutTopDp = cutoutTopDp,
            )
        }
        val overlaysOut = renderBoardToPng(
            tag = "board_overlays",
            outFile = File(outDir, "portrait_overlays_charging_and_notifications.png"),
        ) {
            PortraitOverlaysBoard(
                dynamic34Cover = dynamic34Cover,
                cutoutTopDp = cutoutTopDp,
            )
        }

        assertTrue(finalBoardOut.exists() && finalBoardOut.length() > 10_000L)
        assertTrue(overlaysOut.exists() && overlaysOut.length() > 10_000L)
    }

    private fun renderBoardToPng(
        tag: String,
        outFile: File,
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
                        .background(Color(0xFF0E1014))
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
        FileOutputStream(outFile).use { fos ->
            cropped.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        return outFile
    }
}

private const val PHONE_WIDTH_DP = 393f
private const val PHONE_HEIGHT_DP = 852f

@Composable
private fun PortraitFinalLayoutBoard(
    squareCover: Bitmap,
    dynamic34Cover: Bitmap,
    cutoutTopDp: Float,
) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(
            text = "竖屏 Standby 最终布局：静态 90° 转置 vs 顶部全出血（W × 4W/3）动态画幅",
            color = Color.White,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "注：预览中手机外框/顶部挖孔圆点为模拟标定；Robolectric 无 GPU AGSL RuntimeShader，底部渐进模糊由双层 blur + resolveVerticalBottomFadeEffectiveAlphas 模拟硬件效果。",
            color = Color(0xB3FFFFFF),
            fontSize = 12.sp,
        )
        Spacer(modifier = Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "静态 1:1（90° 转置居中圆角 + 投影）",
                    color = Color(0xCCFFFFFF),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(modifier = Modifier.height(8.dp))
                StandbyPortraitPhoneMock(
                    coverBitmap = squareCover,
                    fullHeightFraction = 0f,
                    cutoutTopDp = cutoutTopDp,
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "动态 3:4 铺满（x=0 y=0 W×4W/3 全出血）",
                    color = Color(0xCCFFFFFF),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(modifier = Modifier.height(8.dp))
                StandbyPortraitPhoneMock(
                    coverBitmap = dynamic34Cover,
                    fullHeightFraction = 1f,
                    cutoutTopDp = cutoutTopDp,
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "动态 1:1（W×4W/3 等比居中裁切不拉伸）",
                    color = Color(0xCCFFFFFF),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(modifier = Modifier.height(8.dp))
                StandbyPortraitPhoneMock(
                    coverBitmap = squareCover,
                    fullHeightFraction = 1f,
                    cutoutTopDp = cutoutTopDp,
                )
            }
        }
    }
}

@Composable
private fun PortraitOverlaysBoard(
    dynamic34Cover: Bitmap,
    cutoutTopDp: Float,
) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(
            text = "竖屏 Standby 覆盖层场景：MagSafe 充电环 与 通知提醒 Stage 1 / Stage 2",
            color = Color.White,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "基于最终全出血背景的短边缩放与安全区排版（外框与挖孔圆点为辅助示意，覆盖层使用真实 Canvas View 渲染）。",
            color = Color(0xB3FFFFFF),
            fontSize = 12.sp,
        )
        Spacer(modifier = Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("MagSafe 充电环 (82%)", color = Color(0xCCFFFFFF), fontSize = 13.sp)
                Spacer(modifier = Modifier.height(8.dp))
                PortraitOverlayPhoneShell(
                    backgroundCover = dynamic34Cover,
                    cutoutTopDp = cutoutTopDp,
                    scrimAlpha = StandbyChargingPolicy.MAX_SCRIM_ALPHA,
                    underlayBlurDp = StandbyChargingPolicy.MAX_BLUR_RADIUS_DP,
                ) {
                    val payload = remember {
                        StandbyChargingPolicy.buildPayload(
                            levelPercent = 82,
                            status = BatteryManager.BATTERY_STATUS_CHARGING,
                            plugged = BatteryManager.BATTERY_PLUGGED_AC,
                            wireState = 11,
                            locale = Locale.SIMPLIFIED_CHINESE,
                        )
                    }
                    val timeline = remember { StandbyChargingTimeline() }
                    val frame = remember {
                        StandbyChargingPolicy.evaluateFrame(
                            elapsedMs = timeline.enterDurationMs + 220f,
                            levelPercent = payload.levelPercent,
                            timeline = timeline,
                            density = 1f,
                            isFull = false,
                        )
                    }
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            StandbyChargingCanvas(ctx).apply {
                                bindPayload(payload)
                                applyFrame(frame)
                            }
                        },
                    )
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("通知 Stage 1 (居中图标 + 标题)", color = Color(0xCCFFFFFF), fontSize = 13.sp)
                Spacer(modifier = Modifier.height(8.dp))
                PortraitNotificationOverlayPhone(
                    backgroundCover = dynamic34Cover,
                    cutoutTopDp = cutoutTopDp,
                    elapsedMs = StandbyNotificationPolicy.ENTER_DURATION_MS + 120f,
                )
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("通知 Stage 2 (展开横排卡片)", color = Color(0xCCFFFFFF), fontSize = 13.sp)
                Spacer(modifier = Modifier.height(8.dp))
                PortraitNotificationOverlayPhone(
                    backgroundCover = dynamic34Cover,
                    cutoutTopDp = cutoutTopDp,
                    elapsedMs = 0f,
                    useStageTwoHold = true,
                )
            }
        }
    }
}

@Composable
private fun PortraitNotificationOverlayPhone(
    backgroundCover: Bitmap,
    cutoutTopDp: Float,
    elapsedMs: Float,
    useStageTwoHold: Boolean = false,
) {
    val density = LocalDensity.current.density.coerceAtLeast(1f)
    val widthPx = PHONE_WIDTH_DP * density
    val heightPx = PHONE_HEIGHT_DP * density
    val cutoutTopPx = cutoutTopDp * density
    val payload = remember {
        StandbyNotificationPolicy.buildPayload(
            mode = RootConstants.STANDBY_NOTIFICATION_MODE_CONTENT,
            candidate = StandbyNotificationCandidate(
                key = "notif_portrait_preview",
                packageName = "com.tencent.mm",
                appName = "微信",
                title = "林深见鹿",
                text = "今晚八点一起听新专辑首播，顺便测试一下竖屏 Standby 通知卡片换行效果。",
                isMessagingStyle = true,
                hasAvatarIcon = true,
            ),
            locale = Locale.SIMPLIFIED_CHINESE,
        )
    }
    val timeline = remember(payload) { StandbyNotificationPolicy.buildTimeline(payload.supportsStageTwo) }
    val resolvedElapsed = if (useStageTwoHold) {
        timeline.stageTwoHoldStartMs + timeline.stageTwoHoldDurationMs * 0.4f
    } else {
        elapsedMs
    }
    val layout = remember(payload, widthPx, heightPx, density, cutoutTopPx) {
        StandbyNotificationPolicy.resolveLayout(
            canvasWidth = widthPx,
            canvasHeight = heightPx,
            cutoutLeft = 0f,
            cutoutRight = 0f,
            density = density,
            hasSubtitle = payload.shortSubtitle.isNotEmpty(),
            cutoutTop = cutoutTopPx,
            cutoutBottom = 0f,
        )
    }
    val frame = remember(resolvedElapsed, layout, density) {
        StandbyNotificationPolicy.evaluateFrame(
            elapsedMs = resolvedElapsed,
            timeline = timeline,
            layout = layout,
            density = density,
        )
    }
    PortraitOverlayPhoneShell(
        backgroundCover = backgroundCover,
        cutoutTopDp = cutoutTopDp,
        scrimAlpha = frame.scrimAlpha,
        underlayBlurDp = frame.blurRadiusDp,
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val avatar = GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    intArrayOf(0xFF47C86B.toInt(), 0xFF1A8E42.toInt()),
                ).apply { cornerRadius = 64f * density }
                val badge = ColorDrawable(0xFF28B446.toInt())
                StandbyNotificationCanvas(ctx).apply {
                    updateCutoutInsets(
                        StandbyLandscapeCutoutInsets(
                            left = 0,
                            top = cutoutTopPx.roundToInt(),
                            right = 0,
                            bottom = 0,
                        ),
                    )
                    bindPayload(payload, avatar, badge)
                    measure(
                        View.MeasureSpec.makeMeasureSpec(widthPx.roundToInt(), View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(heightPx.roundToInt(), View.MeasureSpec.EXACTLY),
                    )
                    layout(0, 0, widthPx.roundToInt(), heightPx.roundToInt())
                    applyFrame(frame)
                }
            },
            update = { view ->
                view.applyFrame(frame)
            },
        )
    }
}

@Composable
private fun PortraitOverlayPhoneShell(
    backgroundCover: Bitmap,
    cutoutTopDp: Float,
    scrimAlpha: Float,
    underlayBlurDp: Float,
    overlayContent: @Composable () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(PHONE_WIDTH_DP.dp, PHONE_HEIGHT_DP.dp)
            .clip(RoundedCornerShape(36.dp))
            .background(Color.Black)
            .border(1.5.dp, Color(0x38FFFFFF), RoundedCornerShape(36.dp)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .blur(underlayBlurDp.coerceAtLeast(1f).dp),
        ) {
            StandbyPortraitStandbyContent(
                coverBitmap = backgroundCover,
                fullHeightFraction = 1f,
                cutoutTopDp = cutoutTopDp,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = scrimAlpha.coerceIn(0f, 1f))),
        )
        overlayContent()
        CameraCutoutOverlayMarker(cutoutTopDp = cutoutTopDp)
    }
}

@Composable
private fun StandbyPortraitPhoneMock(
    coverBitmap: Bitmap,
    fullHeightFraction: Float,
    cutoutTopDp: Float,
) {
    Box(
        modifier = Modifier
            .size(PHONE_WIDTH_DP.dp, PHONE_HEIGHT_DP.dp)
            .clip(RoundedCornerShape(36.dp))
            .background(Color.Black)
            .border(1.5.dp, Color(0x38FFFFFF), RoundedCornerShape(36.dp)),
    ) {
        StandbyPortraitStandbyContent(
            coverBitmap = coverBitmap,
            fullHeightFraction = fullHeightFraction,
            cutoutTopDp = cutoutTopDp,
        )
        CameraCutoutOverlayMarker(cutoutTopDp = cutoutTopDp)
    }
}

@Composable
private fun CameraCutoutOverlayMarker(cutoutTopDp: Float) {
    val punchDiameter = 18.dp
    val topOffset = (cutoutTopDp - punchDiameter.value - 4f).coerceAtLeast(10f).dp
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = topOffset),
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(
            modifier = Modifier
                .size(punchDiameter)
                .clip(CircleShape)
                .background(Color(0xFF050507))
                .border(1.dp, Color(0x55FFFFFF), CircleShape),
        )
    }
}

@Composable
private fun StandbyPortraitStandbyContent(
    coverBitmap: Bitmap,
    fullHeightFraction: Float,
    cutoutTopDp: Float,
) {
    val context = LocalContext.current
    val coverImage = remember(coverBitmap) { coverBitmap.asImageBitmap() }
    val flowArtwork = remember(coverBitmap) { MediaFlowArtwork.prepare(coverBitmap, blur = false) }
    val flowRenderer = remember(flowArtwork) {
        flowArtwork?.let { AppleLyricsFlowRenderer(context, it) }
    }
    DisposableEffect(flowRenderer) {
        onDispose { flowRenderer?.release() }
    }

    val metrics = remember(fullHeightFraction, cutoutTopDp) {
        StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = PHONE_WIDTH_DP,
            canvasHeight = PHONE_HEIGHT_DP,
            cutoutLeft = 0f,
            cutoutRight = 0f,
            density = 1f,
            fullHeightFraction = fullHeightFraction,
            coverAspectRatio = 0.75f,
            cutoutTop = cutoutTopDp,
            cutoutBottom = 0f,
        )
    }
    val fadeFraction = StandbyAodPolicy.resolveCoverFadeFraction(fullHeightFraction)
    val coverCorner = StandbyAodPolicy.resolveCoverCornerRadiusPx(
        coverSidePx = minOf(metrics.coverCoreWidth, metrics.coverCoreHeight),
        fullHeightFraction = fullHeightFraction,
        isPortraitLayout = true,
    ).dp
    val coverShape = RoundedCornerShape(coverCorner)
    val coverElevation = (
        StandbyAodPolicy.COVER_SHADOW_ELEVATION_DP *
            StandbyAodPolicy.resolveCoverElevationFraction(fullHeightFraction)
        ).dp

    Box(modifier = Modifier.fillMaxSize()) {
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
                            seconds = 4.2f,
                            fraction = 1f,
                            tone = MediaFlowTone.DARK,
                        )
                    }
                },
        )

        val (positions, alphas) = remember(fadeFraction, metrics.coverSide, metrics.coverCoreHeight, metrics.isStaticFullHeightCover) {
            StandbyAodPolicy.resolveVerticalBottomFadeEffectiveAlphas(
                fadeFraction = fadeFraction,
                totalHeightPx = metrics.coverSide,
                coreHeightPx = metrics.coverCoreHeight,
                hasStaticOutwardBleed = metrics.isStaticFullHeightCover,
            )
        }
        val fadeStops = remember(positions, alphas) {
            Array(positions.size) { idx -> positions[idx] to Color.White.copy(alpha = alphas[idx]) }
        }
        val coverOuterModifier = Modifier
            .offset(x = metrics.coverLeft.dp, y = metrics.coverTop.dp)
            .size(width = metrics.coverWidth.dp, height = metrics.coverSide.dp)
            .let { base ->
                if (coverElevation > 0.1.dp) base.shadow(coverElevation, coverShape) else base
            }
            .let { base ->
                if (fadeFraction > 0.001f) {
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
                                brush = Brush.verticalGradient(
                                    colorStops = fadeStops,
                                    startY = 0f,
                                    endY = size.height,
                                ),
                                blendMode = BlendMode.DstIn,
                            )
                        }
                } else {
                    if (coverCorner > 0.25.dp) base.clip(coverShape) else base
                }
            }

        Box(modifier = coverOuterModifier) {
            if (fadeFraction > 0.001f) {
                Image(
                    bitmap = coverImage,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .blur(18.dp, BlurredEdgeTreatment.Rectangle),
                )
                Image(
                    bitmap = coverImage,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                        .drawWithContent {
                            drawContent()
                            drawRect(
                                brush = Brush.verticalGradient(
                                    0f to Color.Black,
                                    StandbyAodPolicy.PORTRAIT_BOTTOM_BLUR_START_CORE_FRACTION to Color.Black,
                                    0.86f to Color.Transparent,
                                    1f to Color.Transparent,
                                ),
                                blendMode = BlendMode.DstIn,
                            )
                        },
                )
            } else {
                Image(
                    bitmap = coverImage,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        Column(
            modifier = Modifier
                .offset(x = metrics.rightPanelLeft.dp, y = metrics.rightPanelTop.dp)
                .size(width = metrics.rightPanelWidth.dp, height = metrics.rightPanelHeight.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "晴天（夜航版）",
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
                Spacer(modifier = Modifier.width(StandbyAodPolicy.HEADER_SONG_TO_CLOCK_GAP_DP.dp))
                val annotatedTime = remember {
                    buildAnnotatedString {
                        append("20:42")
                    }
                }
                Text(
                    text = annotatedTime,
                    color = Color(StandbyAodPolicy.CLOCK_COLOR_ARGB),
                    fontSize = StandbyAodPolicy.CLOCK_TEXT_SIZE_SP.sp,
                    fontFamily = TitleFont,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    style = TextStyle(fontFeatureSettings = StandbyAodPolicy.CLOCK_FONT_FEATURE_SETTINGS),
                    modifier = Modifier.alignByBaseline(),
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = StandbyAodPolicy.TITLE_TO_ARTIST_GAP_DP.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "周杰伦",
                    color = Color(StandbyAodPolicy.ARTIST_COLOR_ARGB),
                    fontSize = StandbyAodPolicy.ARTIST_TEXT_SIZE_SP.sp,
                    fontFamily = ArtistFont,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .alignByBaseline(),
                )
                Spacer(modifier = Modifier.width(StandbyAodPolicy.HEADER_SONG_TO_CLOCK_GAP_DP.dp))
                Text(
                    text = "12月18日 周五",
                    color = Color(StandbyAodPolicy.CLOCK_EXTRA_COLOR_ARGB),
                    fontSize = StandbyAodPolicy.CLOCK_EXTRA_TEXT_SIZE_SP.sp,
                    fontFamily = ArtistFont,
                    maxLines = 1,
                    style = TextStyle(fontFeatureSettings = StandbyAodPolicy.CLOCK_FONT_FEATURE_SETTINGS),
                    modifier = Modifier.alignByBaseline(),
                )
            }

            val mainSp = StandbyAodPolicy.standbyMainTextSizeSp(20).sp
            val transSp = StandbyAodPolicy.standbyTranslationTextSizeSp(15).sp
            val blurRadius = AppleLyricsBlurPolicy.nativeBlurRadiusPx(
                rowDistance = 1,
                minRadiusDp = RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_NATIVE_BLUR_MIN_RADIUS_DP.toFloat(),
                maxRadiusDp = RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_NATIVE_BLUR_MAX_RADIUS_DP.toFloat(),
                density = 1f,
            ).dp
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(top = StandbyAodPolicy.HEADER_TO_LYRICS_GAP_DP.dp)
                    .clipToBounds()
                    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                    .drawWithContent {
                        drawContent()
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to Color.Transparent,
                                StandbyAodPolicy.LYRIC_TOP_FADE_FRACTION to Color.Black,
                                1f - StandbyAodPolicy.LYRIC_BOTTOM_FADE_FRACTION to Color.Black,
                                1f to Color.Transparent,
                            ),
                            blendMode = BlendMode.DstIn,
                        )
                    },
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(StandbyAodPolicy.LYRIC_ITEM_GAP_DP.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = StandbyAodPolicy.LYRIC_TOP_PADDING_DP.dp),
                ) {
                    PreviewStandbyLyricBlock(
                        main = "故事的小黄花，从出生那年就飘着",
                        translation = "",
                        mainSize = mainSp,
                        transSize = transSp,
                        active = false,
                        blurRadius = blurRadius,
                    )
                    PreviewStandbyLyricBlock(
                        main = "童年的荡秋千，随记忆一直晃到现在",
                        translation = "The swings of childhood keep swaying in memory",
                        mainSize = mainSp,
                        transSize = transSp,
                        active = true,
                        blurRadius = 0.dp,
                    )
                    PreviewStandbyLyricBlock(
                        main = "吹着前奏望着天空，我想起花瓣试着掉落",
                        translation = "Looking up to the sky with the intro, petals start to fall",
                        mainSize = mainSp,
                        transSize = transSp,
                        active = false,
                        blurRadius = blurRadius,
                    )
                    PreviewStandbyLyricBlock(
                        main = "为你翘课的那一天，花落的那一天",
                        translation = "That day I skipped class for you, the day petals fell",
                        mainSize = mainSp,
                        transSize = transSp,
                        active = false,
                        blurRadius = blurRadius,
                    )
                }
            }
        }
    }
}

@Composable
private fun PreviewStandbyLyricBlock(
    main: String,
    translation: String,
    mainSize: androidx.compose.ui.unit.TextUnit,
    transSize: androidx.compose.ui.unit.TextUnit,
    active: Boolean,
    blurRadius: androidx.compose.ui.unit.Dp,
) {
    val mainColor = if (active) Color.White else Color(StandbyAodPolicy.TRANSLATION_TEXT_COLOR_ARGB)
    val transColor = Color(StandbyAodPolicy.TRANSLATION_TEXT_COLOR_ARGB).let {
        if (active) it else it.copy(alpha = it.alpha * 0.72f)
    }
    val blockModifier = if (!active && blurRadius > 0.dp) {
        Modifier.fillMaxWidth().blur(blurRadius)
    } else {
        Modifier.fillMaxWidth()
    }
    Column(modifier = blockModifier) {
        Text(
            text = main,
            color = mainColor,
            fontSize = mainSize,
            fontFamily = TitleFont,
            fontWeight = FontWeight.Bold,
        )
        if (translation.isNotEmpty()) {
            Spacer(modifier = Modifier.height(StandbyAodPolicy.LYRIC_INNER_LINE_GAP_DP.dp))
            Text(
                text = translation,
                color = transColor,
                fontSize = transSize,
                fontFamily = ArtistFont,
            )
        }
    }
}

private fun buildSquareCoverBitmap(): Bitmap {
    val size = 360
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    val bgPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        shader = AndroidLinearGradient(
            0f,
            0f,
            size.toFloat(),
            size.toFloat(),
            intArrayOf(0xFF1F3B73.toInt(), 0xFFD95B43.toInt(), 0xFFF2C14E.toInt()),
            floatArrayOf(0f, 0.56f, 1f),
            Shader.TileMode.CLAMP,
        )
    }
    canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), bgPaint)
    val sunPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply { color = 0xEEFFF0C8.toInt() }
    canvas.drawCircle(size * 0.62f, size * 0.36f, size * 0.22f, sunPaint)
    val ridgePaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply { color = 0xAA171E36.toInt() }
    canvas.drawCircle(size * 0.35f, size * 1.05f, size * 0.55f, ridgePaint)
    canvas.drawCircle(size * 0.85f, size * 1.02f, size * 0.48f, ridgePaint)
    return bmp
}

private fun buildDynamic34CoverBitmap(): Bitmap {
    val w = 360
    val h = 480
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bmp)
    val bgPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        shader = AndroidLinearGradient(
            0f,
            0f,
            w.toFloat(),
            h.toFloat(),
            intArrayOf(0xFF16132E.toInt(), 0xFF6B2D5C.toInt(), 0xFFEA7A54.toInt(), 0xFF3E1C47.toInt()),
            floatArrayOf(0f, 0.35f, 0.68f, 1f),
            Shader.TileMode.CLAMP,
        )
    }
    canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)
    val haloPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply { color = 0xCCFFE59D.toInt() }
    canvas.drawCircle(w * 0.50f, h * 0.34f, w * 0.26f, haloPaint)
    val silhouette = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply { color = 0xD8211232.toInt() }
    canvas.drawCircle(w * 0.50f, h * 0.36f, w * 0.14f, silhouette)
    canvas.drawRoundRect(w * 0.24f, h * 0.52f, w * 0.76f, h * 0.96f, 44f, 44f, silhouette)
    val bandPaint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply { color = 0x99FFB677.toInt() }
    canvas.drawRoundRect(w * 0.10f, h * 0.08f, w * 0.90f, h * 0.13f, 12f, 12f, bandPaint)
    return bmp
}
