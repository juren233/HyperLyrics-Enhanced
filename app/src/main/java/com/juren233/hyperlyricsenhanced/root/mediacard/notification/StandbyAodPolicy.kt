/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.lyric.AppleLyricsBlurPolicy
import com.juren233.hyperlyricsenhanced.lyric.view.line.INTERLUDE_EXIT_DURATION_MS
import com.juren233.hyperlyricsenhanced.lyric.view.line.InterludeDotsFrame
import com.juren233.hyperlyricsenhanced.lyric.view.line.resolveInterludeDotsFrame
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 横屏画布在竖屏根容器中的几何参数：
 * 手机逆时针横放 90°（听筒在左、充电口在右）时，竖屏容器中画布宽高互换并居中施加顺时针 90° 旋转。
 */
internal data class StandbyCanvasGeometry(
    val canvasWidth: Int,
    val canvasHeight: Int,
    val offsetX: Float,
    val offsetY: Float,
    val pivotX: Float,
    val pivotY: Float,
    val rotationDegrees: Float,
)

/** 二维点坐标（用于旋转几何验证）。 */
internal data class StandbyPoint(
    val x: Float,
    val y: Float,
)

/** 根容器（竖屏）或画布（横屏）坐标系下的矩形。 */
internal data class StandbyRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
    val isValid: Boolean get() = width >= 1f && height >= 1f
}

/** 锁屏媒体卡片与专辑封面的实时屏幕锚点（位于 `StandbyRootView` 同窗口坐标系）。 */
internal data class StandbyTransitionAnchor(
    val cardRect: StandbyRect,
    val albumRect: StandbyRect?,
    val cardCornerRadiusPx: Float,
    val albumCornerRadiusPx: Float = -1f,
    val albumScaleX: Float? = null,
    val albumRotationY: Float? = null,
)

/** 进退息屏变形中，专辑封面卡片在 `landscapeCanvas` 局部坐标系下的变换参数。 */
internal data class StandbyCoverMorphTransform(
    val translationX: Float,
    val translationY: Float,
    val scaleX: Float,
    val scaleY: Float,
    val rotationDegrees: Float,
)

/** 进退息屏变形中，流光背景在 `landscapeCanvas` 局部坐标系下的真实卡片缩放与位移参数。 */
internal data class StandbyBackgroundMorphTransform(
    val translationX: Float = 0f,
    val translationY: Float = 0f,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
) {
    companion object {
        val IDENTITY = StandbyBackgroundMorphTransform()
    }
}

/** 单个 `transitionProgress ∈ [0, 1]` 对应的完整进退息屏变形帧状态（0=锁屏/收束，1=全屏 Standby）。 */
internal data class StandbyMorphFrameState(
    val backdropAlpha: Float,
    val morphSurfaceAlpha: Float,
    val morphClipRect: StandbyRect?,
    val morphCornerRadiusPx: Float,
    val morphSurfaceScale: Float,
    val coverAlpha: Float,
    val coverTransform: StandbyCoverMorphTransform,
    val coverCornerRadiusPx: Float? = null,
    val coverElevationFraction: Float = 1f,
    val coverFadeFraction: Float = 0f,
    val coverCoreExpandFraction: Float = 0f,
    val backgroundTransform: StandbyBackgroundMorphTransform = StandbyBackgroundMorphTransform.IDENTITY,
    val panelAlpha: Float,
    val panelScale: Float,
    val panelTranslationY: Float,
)

/** 旋转到横屏画布坐标系后的系统挖孔安全内边距（px）。 */
internal data class StandbyLandscapeCutoutInsets(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)

/** 横屏 Standby 左右分栏与专辑封面的单一来源布局度量（dp 或 px，由调用方传入的 density 决定）。 */
internal data class StandbyLayoutMetrics(
    val coverLeft: Float,
    val coverTop: Float,
    val coverSide: Float,
    val rightPanelLeft: Float,
    val rightPanelTop: Float,
    val rightPanelRight: Float,
    val rightPanelBottom: Float,
    val coverWidth: Float = coverSide,
    val coverCoreWidth: Float = coverSide,
    val leftBlurWidth: Float = 0f,
    val coverCoreLeftOffset: Float = 0f,
) {
    val rightPanelWidth: Float get() = (rightPanelRight - rightPanelLeft).coerceAtLeast(1f)
    val rightPanelHeight: Float get() = (rightPanelBottom - rightPanelTop).coerceAtLeast(1f)
}

/** 非当前行按距当前句距离计算的默认不透明度与模糊半径查询结果。 */
internal data class StandbyLineVisual(
    val alpha: Float,
    val blurRadiusPx: Int,
)

/** 全高动态封面进退场时的实时轮廓矩形（位于 `coverCard` 局部坐标系）。 */
internal data class StandbyCoverOutlineBounds(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
)

/** 全高渐隐封面的水平透明渐变采样点（position ∈ [0, 1]，alpha ∈ [0, 1]）。 */
internal data class StandbyFadeStop(
    val position: Float,
    val alpha: Float,
)

/**
 * 全屏 Standby 的单一来源视觉与排版策略：运行时视图与设置页预览共享。
 */
internal object StandbyAodPolicy {

    /** 手机逆时针横放（听筒在左、充电口在右）时，在竖屏画布中施加顺时针 90° 旋转。 */
    const val PORTRAIT_TO_LANDSCAPE_ROTATION_DEGREES = 90f

    /** 无 displayCutout 与状态栏高度可用时（如设置页预览），横屏左侧摄像头区域的默认参考宽度（dp）。 */
    const val DEFAULT_CAMERA_ZONE_DP = 42f

    /** 扣除左右边距与分栏间距后，专辑封面最大占用可用宽度的比例（防止近方形屏幕挤压右侧歌词）。 */
    const val COVER_MAX_USABLE_WIDTH_FRACTION = 0.48f

    /** 封面圆角占封面边长的比例。 */
    const val COVER_CORNER_FRACTION = 0.08f

    /** 封面阴影高度。 */
    const val COVER_SHADOW_ELEVATION_DP = 18f

    /** 全高动态封面样式下左右边缘渐隐与模糊区间比例。 */
    const val FULL_HEIGHT_FADE_LEFT_FRACTION = 0.12f
    const val FULL_HEIGHT_FADE_RIGHT_FRACTION = 0.22f

    /** 方案 C：全高态封面左齐 0 覆盖摄像头区并向右侧宽幅外扩模糊出血，核心画面适度右移避让挖孔。 */
    const val FULL_HEIGHT_COVER_WIDTH_HEIGHT_RATIO = 1.32f
    const val FULL_HEIGHT_TALL_CORE_WIDTH_HEIGHT_RATIO = 0.86f
    const val FULL_HEIGHT_COVER_MAX_CANVAS_FRACTION = 0.65f
    const val FULL_HEIGHT_RIGHT_PANEL_LEFT_HEIGHT_RATIO = 1.07f
    const val FULL_HEIGHT_CORE_LEFT_OFFSET_CUTOUT_MULTIPLIER = 0.95f
    const val FULL_HEIGHT_CORE_LEFT_OFFSET_MAX_HEIGHT_RATIO = 0.115f
    const val FULL_HEIGHT_LEFT_BLUR_CUTOUT_MULTIPLIER = 1.45f
    const val FULL_HEIGHT_LEFT_BLUR_MIN_CORE_FRACTION = 0.16f
    const val FULL_HEIGHT_LEFT_BLUR_MAX_CORE_FRACTION = 0.25f

    /** 右侧信息区与封面右缘渐隐尾段的衔接重叠比例与最大重叠宽度（dp）。 */
    const val FULL_HEIGHT_PANEL_FADE_OVERLAP_FRACTION = 0.04f
    const val MAX_FULL_HEIGHT_PANEL_OVERLAP_DP = 14f

    /** 首帧就绪后从静态占位平滑淡入动态视频的时长（ms）。 */
    const val ANIMATED_COVER_CROSSFADE_DURATION_MS = 280L

    /** 3:4 等竖屏动态封面在 `0.86H × 1.00H` 核心区中的偏上安全区裁剪锚点（顶部仅裁 ~2.3%，总上下裁切 ~12.8%）。 */
    const val ANIMATED_COVER_TALL_THRESHOLD_RATIO = 0.92f
    const val ANIMATED_COVER_TALL_PIVOT_Y_FRACTION = 0.18f

    /** 动态封面核心区展开终点与边缘 AGSL 出血渐隐起点（核心区须严格早于出血起点撑满全高，且进退场空中全过程保留圆角）。 */
    const val FULL_HEIGHT_BLEED_START_PROGRESS = 0.72f
    const val FULL_HEIGHT_CORE_EXPAND_END_PROGRESS = 0.60f

    /** 非动态封面与全高动态封面样式之间平滑过渡的时长与三阶缓动参数（真机与设置页预览共用）。 */
    const val FULL_HEIGHT_STYLE_TRANSITION_DURATION_MS = 420L
    const val FULL_HEIGHT_STYLE_EASE_X1 = 0.22f
    const val FULL_HEIGHT_STYLE_EASE_Y1 = 1.0f
    const val FULL_HEIGHT_STYLE_EASE_X2 = 0.36f
    const val FULL_HEIGHT_STYLE_EASE_Y2 = 1.0f

    /**
     * 解耦渐进高斯模糊与两级联可分离采样参数（相对于画布高度比例）：
     * - 左侧摄像头区仅做纯渐进模糊、保持不透明（`maxSigma = height * 0.030`，1200px 约 36px）；
     * - 右侧稳态模糊起点为 `0.80 * coreWidth`、透明溶解起点为 `0.84 * coreWidth`，右缘终点外扩至 `1.32H`（上限 `0.65W`），
     *   在保留清晰主体的同时拉宽渐进模糊过渡带以减弱封面内部模糊强度，并在右侧出血尾段平缓达到满半径并完全溶解
     *   （`maxSigma = height * 0.042` 约 50.4px，Stage 1 上限 `height * 0.011`）。
     */
    const val FULL_HEIGHT_LEFT_BLUR_MAX_SIGMA_FRACTION = 0.030f
    const val FULL_HEIGHT_RIGHT_BLUR_MAX_SIGMA_FRACTION = 0.042f
    const val FULL_HEIGHT_PROGRESSIVE_BLUR_MAX_SIGMA_FRACTION = FULL_HEIGHT_RIGHT_BLUR_MAX_SIGMA_FRACTION
    const val FULL_HEIGHT_MIRROR_EDGE_SIGMA_BOOST_FRACTION = 0.08f
    const val FULL_HEIGHT_PROGRESSIVE_BLUR_STAGE1_CAP_FRACTION = 0.011f
    const val FULL_HEIGHT_RIGHT_BLUR_START_CORE_FRACTION = 0.80f
    const val FULL_HEIGHT_RIGHT_ALPHA_START_CORE_FRACTION = 0.84f
    private const val HORIZONTAL_FADE_EDGE_SAMPLES = 12

    /** 全高封面水平渐隐单一来源采样点（方案 C 仅右侧做 C² 透明渐隐，左侧保持全不透明 1.0）。 */
    val FULL_HEIGHT_HORIZONTAL_FADE_STOPS: List<StandbyFadeStop> = buildList {
        add(StandbyFadeStop(0.00f, 1.00f))
        val rightStart = FULL_HEIGHT_RIGHT_ALPHA_START_CORE_FRACTION
        val rightSpan = 1f - rightStart
        for (i in 0..HORIZONTAL_FADE_EDGE_SAMPLES) {
            val pos = rightStart + rightSpan * (i.toFloat() / HORIZONTAL_FADE_EDGE_SAMPLES)
            add(
                StandbyFadeStop(
                    pos,
                    progressiveRightOnlyAlpha(
                        xPx = pos,
                        totalWidthPx = 1f,
                        coreWidthPx = 1f,
                        fadeFraction = 1f,
                    ),
                ),
            )
        }
    }

    fun sanitizeAnimatedCoverMode(value: Int): Int = when (value) {
        RootConstants.AOD_STANDBY_ANIMATED_COVER_OFF,
        RootConstants.AOD_STANDBY_ANIMATED_COVER_ON,
        RootConstants.AOD_STANDBY_ANIMATED_COVER_ALWAYS,
        -> value
        else -> RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_ANIMATED_COVER
    }

    fun sanitizeManualExitMode(value: Int): Int = when (value) {
        RootConstants.AOD_STANDBY_MANUAL_EXIT_COVER_TAP,
        RootConstants.AOD_STANDBY_MANUAL_EXIT_ANY_TAP,
        RootConstants.AOD_STANDBY_MANUAL_EXIT_DOUBLE_TAP,
        -> value
        else -> RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_MANUAL_EXIT_MODE
    }

    fun shouldUseFullHeightFadeStyle(mode: Int, hasAnimatedCover: Boolean): Boolean =
        when (sanitizeAnimatedCoverMode(mode)) {
            RootConstants.AOD_STANDBY_ANIMATED_COVER_ALWAYS -> true
            RootConstants.AOD_STANDBY_ANIMATED_COVER_ON -> hasAnimatedCover
            else -> false
        }

    fun shouldUseFullHeightFadeStyleInPreview(mode: Int): Boolean =
        sanitizeAnimatedCoverMode(mode) != RootConstants.AOD_STANDBY_ANIMATED_COVER_OFF

    fun resolveCoverCornerRadiusPx(coverSidePx: Float, fullHeightFraction: Float): Float {
        val standard = coverSidePx.coerceAtLeast(0f) * COVER_CORNER_FRACTION
        return lerp(standard, 0f, fullHeightFraction.coerceIn(0f, 1f))
    }

    fun resolveCoverElevationFraction(
        fullHeightFraction: Float,
        morphProgress: Float = 1f,
    ): Float = (1f - fullHeightFraction.coerceIn(0f, 1f)) * morphProgress.coerceIn(0f, 1f)

    fun resolveCoverCoreExpandFraction(
        fullHeightFraction: Float,
        morphProgress: Float = 1f,
    ): Float = lerp(
        1f,
        smootherStep((morphProgress.coerceIn(0f, 1f) / FULL_HEIGHT_CORE_EXPAND_END_PROGRESS).coerceIn(0f, 1f)),
        fullHeightFraction.coerceIn(0f, 1f),
    )

    fun resolveCoverFadeFraction(
        fullHeightFraction: Float,
        morphProgress: Float = 1f,
    ): Float = fullHeightFraction.coerceIn(0f, 1f) * smootherStep(
        ((morphProgress.coerceIn(0f, 1f) - FULL_HEIGHT_BLEED_START_PROGRESS) /
            (1f - FULL_HEIGHT_BLEED_START_PROGRESS)).coerceIn(0f, 1f),
    )

    /**
     * 通知提醒显现/收起时的底层封面缩放与模糊边界策略：
     * - 全高贴边态（`fullHeightFraction > 0`）保持 `1.0f` 原尺寸不内缩并用 `CLAMP` 封边，防止与底层未缩放流光撕出接缝；
     * - 标准圆角卡（`fullHeightFraction == 0`）保留 `underlayScale` 景深退远与 `DECAL` 边界。
     */
    fun resolveNotificationHeroScale(
        underlayScale: Float,
        fullHeightFraction: Float,
    ): Float = lerp(underlayScale, 1f, fullHeightFraction.coerceIn(0f, 1f))

    fun shouldUseClampNotificationHeroBlur(fullHeightFraction: Float): Boolean =
        fullHeightFraction > 0.001f

    internal data class ProgressiveBlurSample(
        val sigmaLeftPx: Float,
        val sigmaRightPx: Float,
        val totalSigmaPx: Float,
        val alpha: Float,
    )

    fun evaluateProgressiveBlurSample(
        xPx: Float,
        totalWidthPx: Float,
        heightPx: Float,
        coreWidthPx: Float,
        leftBlurWidthPx: Float,
        fadeFraction: Float,
        coreLeftPx: Float = 0f,
    ): ProgressiveBlurSample {
        val fade = fadeFraction.coerceIn(0f, 1f)
        val safeW = totalWidthPx.coerceAtLeast(1f)
        val safeH = heightPx.coerceAtLeast(1f)
        val safeCoreLeft = coreLeftPx.coerceIn(0f, (safeW - 1f).coerceAtLeast(0f))
        val safeCore = coreWidthPx.coerceIn(1f, (safeW - safeCoreLeft).coerceAtLeast(1f))
        val coreRight = safeCoreLeft + safeCore
        val x = xPx.coerceIn(0f, safeW)

        val dLeft = if (leftBlurWidthPx > 0.5f) {
            ((leftBlurWidthPx - x) / leftBlurWidthPx).coerceIn(0f, 1f)
        } else {
            0f
        }
        val leftMirrorSpan = if (safeCoreLeft > 0.5f) safeCoreLeft else 0f
        val leftMirrorProgress = if (leftMirrorSpan > 0f) {
            ((safeCoreLeft - x) / leftMirrorSpan).coerceIn(0f, 1f)
        } else {
            0f
        }
        val leftMirrorBoost = 1f + FULL_HEIGHT_MIRROR_EDGE_SIGMA_BOOST_FRACTION * smootherStep(leftMirrorProgress)
        val sigmaLeft = safeH * FULL_HEIGHT_LEFT_BLUR_MAX_SIGMA_FRACTION * fade *
            dLeft * kotlin.math.sqrt(dLeft) * leftMirrorBoost

        val rightBlurStartSteady = safeCoreLeft + safeCore * FULL_HEIGHT_RIGHT_BLUR_START_CORE_FRACTION
        val blurStartX = lerp(coreRight - 1f, rightBlurStartSteady, fade)
        val blurEndX = lerp(coreRight, safeW, fade)
        val dRightBlur = ((x - blurStartX) / (blurEndX - blurStartX).coerceAtLeast(1f))
            .coerceIn(0f, 1f)
        val rightMirrorSpan = blurEndX - coreRight
        val rightMirrorProgress = if (rightMirrorSpan > 0.5f) {
            ((x - coreRight) / rightMirrorSpan).coerceIn(0f, 1f)
        } else {
            0f
        }
        val rightMirrorBoost = 1f + FULL_HEIGHT_MIRROR_EDGE_SIGMA_BOOST_FRACTION * smootherStep(rightMirrorProgress)
        val sigmaRight = safeH * FULL_HEIGHT_RIGHT_BLUR_MAX_SIGMA_FRACTION * fade *
            dRightBlur * kotlin.math.sqrt(dRightBlur) * rightMirrorBoost

        val alpha = progressiveRightOnlyAlpha(
            xPx = x,
            totalWidthPx = safeW,
            coreWidthPx = safeCore,
            fadeFraction = fade,
            coreLeftPx = safeCoreLeft,
        )
        return ProgressiveBlurSample(
            sigmaLeftPx = sigmaLeft,
            sigmaRightPx = sigmaRight,
            totalSigmaPx = max(sigmaLeft, sigmaRight),
            alpha = alpha,
        )
    }

    fun progressiveRightOnlyAlpha(
        xPx: Float,
        totalWidthPx: Float,
        coreWidthPx: Float,
        fadeFraction: Float = 1f,
        coreLeftPx: Float = 0f,
    ): Float {
        val fade = fadeFraction.coerceIn(0f, 1f)
        if (fade <= 0.001f) return 1f
        val safeW = totalWidthPx.coerceAtLeast(1f)
        val safeCoreLeft = coreLeftPx.coerceIn(0f, (safeW - 1f).coerceAtLeast(0f))
        val safeCore = coreWidthPx.coerceIn(1f, (safeW - safeCoreLeft).coerceAtLeast(1f))
        val coreRight = safeCoreLeft + safeCore
        val x = xPx.coerceIn(0f, safeW)
        val rightAlphaStartSteady = safeCoreLeft + safeCore * FULL_HEIGHT_RIGHT_ALPHA_START_CORE_FRACTION
        val alphaStartX = lerp(coreRight - 1f, rightAlphaStartSteady, fade)
        val alphaEndX = lerp(coreRight, safeW, fade)
        val dRightAlpha = ((x - alphaStartX) / (alphaEndX - alphaStartX).coerceAtLeast(1f))
            .coerceIn(0f, 1f)
        return smootherStep(1f - dRightAlpha).coerceIn(0f, 1f)
    }

    internal fun resolveHorizontalFadeEffectiveAlphas(
        fadeFraction: Float,
        totalWidthPx: Float = 1f,
        coreWidthPx: Float = totalWidthPx,
        coreLeftPx: Float = 0f,
    ): Pair<FloatArray, FloatArray> {
        val fade = fadeFraction.coerceIn(0f, 1f)
        val safeW = totalWidthPx.coerceAtLeast(1f)
        val safeCoreLeft = coreLeftPx.coerceIn(0f, (safeW - 1f).coerceAtLeast(0f))
        val safeCore = coreWidthPx.coerceIn(1f, (safeW - safeCoreLeft).coerceAtLeast(1f))
        val coreRight = safeCoreLeft + safeCore
        val alphaStartNorm = (
            lerp(
                coreRight - 1f,
                safeCoreLeft + safeCore * FULL_HEIGHT_RIGHT_ALPHA_START_CORE_FRACTION,
                fade,
            ) / safeW
            ).coerceIn(0f, 1f)
        val alphaEndNorm = (lerp(coreRight, safeW, fade) / safeW).coerceIn(alphaStartNorm, 1f)
        val span = (alphaEndNorm - alphaStartNorm).coerceAtLeast(0f)

        val posList = ArrayList<Float>(HORIZONTAL_FADE_EDGE_SAMPLES + 3)
        val alphaList = ArrayList<Float>(HORIZONTAL_FADE_EDGE_SAMPLES + 3)
        posList.add(0f)
        alphaList.add(1f)
        if (span > 0.0005f) {
            for (i in 0..HORIZONTAL_FADE_EDGE_SAMPLES) {
                val p = (alphaStartNorm + span * (i.toFloat() / HORIZONTAL_FADE_EDGE_SAMPLES)).coerceIn(0f, 1f)
                val a = progressiveRightOnlyAlpha(p * safeW, safeW, safeCore, fade, safeCoreLeft)
                if (posList.last() < p - 1e-5f) {
                    posList.add(p)
                    alphaList.add(a)
                }
            }
        }
        if (posList.last() < 0.9999f) {
            posList.add(1f)
            alphaList.add(if (fade <= 0.001f) 1f else 0f)
        }
        return posList.toFloatArray() to alphaList.toFloatArray()
    }

    fun computeCropTransformSpec(
        viewWidth: Float,
        viewHeight: Float,
        contentWidth: Int,
        contentHeight: Int,
        fallbackAspectRatio: Float = 1f,
    ): Triple<Float, Float, Float> {
        val safeW = viewWidth.coerceAtLeast(1f)
        val safeH = viewHeight.coerceAtLeast(1f)
        val viewRatio = safeW / safeH
        val contentRatio = when {
            contentWidth > 0 && contentHeight > 0 ->
                contentWidth.toFloat() / contentHeight.toFloat()
            fallbackAspectRatio.isFinite() && fallbackAspectRatio > 0f -> fallbackAspectRatio
            else -> viewRatio
        }
        val (scaleX, scaleY) = if (contentRatio > viewRatio) {
            (contentRatio / viewRatio).coerceAtLeast(1f) to 1f
        } else if (contentRatio < viewRatio) {
            1f to (viewRatio / contentRatio).coerceAtLeast(1f)
        } else {
            1f to 1f
        }
        val pivotYFraction = if (contentRatio < viewRatio * ANIMATED_COVER_TALL_THRESHOLD_RATIO) {
            ANIMATED_COVER_TALL_PIVOT_Y_FRACTION
        } else {
            0.5f
        }
        return Triple(scaleX, scaleY, pivotYFraction)
    }

    fun computeCenterCropScale(
        viewWidth: Float,
        viewHeight: Float,
        contentWidth: Int,
        contentHeight: Int,
        fallbackAspectRatio: Float = 1f,
    ): Pair<Float, Float> {
        val (scaleX, scaleY, _) = computeCropTransformSpec(
            viewWidth = viewWidth,
            viewHeight = viewHeight,
            contentWidth = contentWidth,
            contentHeight = contentHeight,
            fallbackAspectRatio = fallbackAspectRatio,
        )
        return scaleX to scaleY
    }

    /** 封面右缘到右侧歌词区左缘之间的水平间距（dp）。 */
    const val PANEL_GAP_DP = 36f

    /** 右侧内容区靠屏幕外缘的默认水平呼吸边距（dp）。 */
    const val RIGHT_EDGE_PADDING_DP = 36f

    /** 右侧存在异形屏/圆角安全区时额外追加的内边距（dp）。 */
    const val RIGHT_CUTOUT_EXTRA_DP = 16f

    /** 右侧歌词视口距屏幕底部的边距（dp）。 */
    const val RIGHT_BOTTOM_PADDING_DP = 16f

    /** 右侧歌曲信息到歌词区的垂直间距（dp）。 */
    const val HEADER_TO_LYRICS_GAP_DP = 14f

    /** 歌词区顶部内边距（避免首行直接贴边）。 */
    const val LYRIC_TOP_PADDING_DP = 10f

    /** 歌词条目之间的净垂直间距（dp）。 */
    const val LYRIC_ITEM_GAP_DP = 22f

    /** 每行歌词围绕模糊光晕外溢预留的水平/垂直留白（dp）。 */
    const val LYRIC_BLUR_BLEED_X_DP = 8f
    const val LYRIC_BLUR_BLEED_Y_DP = 4f

    /** 同一歌词条目内部（主行、翻译、伴唱）的行间距。 */
    const val LYRIC_INNER_LINE_GAP_DP = 4f

    /** 伴唱组与主句之间的组间距。 */
    const val LYRIC_GROUP_GAP_DP = 8f

    /** 歌曲信息标题与歌手字号（sp）。 */
    const val TITLE_TEXT_SIZE_SP = 19f
    const val ARTIST_TEXT_SIZE_SP = 14f
    const val TITLE_TO_ARTIST_GAP_DP = 2f

    /** 歌曲信息文字颜色。 */
    const val TITLE_COLOR_ARGB = 0xF5FFFFFF.toInt()
    const val ARTIST_COLOR_ARGB = 0xA6FFFFFF.toInt()

    /** 右上角时钟与额外显示（与左侧歌名/歌手严格镜像对称）。 */
    const val HEADER_SONG_TO_CLOCK_GAP_DP = 12f
    const val CLOCK_TEXT_SIZE_SP = TITLE_TEXT_SIZE_SP
    const val CLOCK_AM_PM_SIZE_RATIO = 0.82f
    const val CLOCK_EXTRA_TEXT_SIZE_SP = ARTIST_TEXT_SIZE_SP
    const val CLOCK_COLOR_ARGB = TITLE_COLOR_ARGB
    const val CLOCK_EXTRA_COLOR_ARGB = ARTIST_COLOR_ARGB
    const val CLOCK_FONT_FEATURE_SETTINGS = "tnum"

    /** 歌词区黄金阅读位：当前句第一行顶边落于歌词视口偏上约 20% 处（避开顶部 10% 渐隐区，多行合并歌词不向上裁切）。 */
    const val GOLDEN_READING_Y_FRACTION = 0.20f

    /** 歌词视口上下边缘羽化渐隐区占视口高度的比例。 */
    const val LYRIC_TOP_FADE_FRACTION = 0.10f
    const val LYRIC_BOTTOM_FADE_FRACTION = 0.20f

    /** 模糊/透明度过渡时长（ms，与 Apple Music 一致）；换句滚动时长见 [SCROLL_DURATION_MS]。 */
    const val VISUAL_TRANSITION_DURATION_MS = 320L
    const val BLUR_ANIMATION_DURATION_MS = 300L
    const val HYPER_OS_SELF_BLUR_TYPE = 0

    /** 锁屏竖屏字号到横屏全屏字号的统一缩放倍率与边界（保持与字号设置联动）。 */
    const val TEXT_SIZE_SCALE = 1.3f
    const val BACKING_TEXT_SIZE_SCALE = 0.97f
    const val MAX_BACKING_TO_MAIN_RATIO = 0.72f
    const val BACKING_TRANSLATION_SCALE = 0.80f
    const val MAX_BACKING_TRANSLATION_TO_BACKING_RATIO = 0.90f
    const val MIN_MAIN_TEXT_SIZE_SP = 14f
    const val MAX_MAIN_TEXT_SIZE_SP = 44f
    const val MIN_BACKING_TEXT_SIZE_SP = 10f
    const val MAX_BACKING_TEXT_SIZE_SP = 30f
    const val MIN_TRANSLATION_TEXT_SIZE_SP = 12f
    const val MAX_TRANSLATION_TEXT_SIZE_SP = 32f
    const val MIN_BACKING_TRANSLATION_TEXT_SIZE_SP = 10f
    /** 主句翻译/发音稳态参考色（与当前句未唱亮度一致：0x66FFFFFF）。 */
    val TRANSLATION_TEXT_COLOR_ARGB: Int = AodWordSyncTextView.withDimAlpha(0xFFFFFFFF.toInt())
    const val BACKING_TEXT_COLOR_ARGB = 0xBFFFFFFF.toInt()
    /** 伴唱翻译/发音稳态参考色（与伴唱未唱亮度一致：0x4CFFFFFF）。 */
    val BACKING_TRANSLATION_COLOR_ARGB: Int = AodWordSyncTextView.withDimAlpha(BACKING_TEXT_COLOR_ARGB)

    /** 仅对距当前句此行距以内的非当前行施加模糊（视野外无需反复创建/渲染模糊）。 */
    const val MAX_BLUR_WINDOW_DISTANCE = 6

    /** 标准 393dp 短边参考高度（供预览与几何换算共享）。 */
    const val REFERENCE_LANDSCAPE_HEIGHT_DP = 393f
    const val REFERENCE_LANDSCAPE_WIDTH_DP = 800f

    // ---- Apple Music 风格波浪弹性滚动（错峰换句）----

    /** 相邻行的波浪错峰步长、最大错峰上限与单行过渡时长。 */
    const val WAVE_STAGGER_STEP_MS = 34L
    const val WAVE_MAX_STAGGER_MS = 210L
    const val WAVE_ROW_DURATION_MS = 500L

    /** 换句滚动时长（ms）：等于波浪单行过渡时长。 */
    const val SCROLL_DURATION_MS = WAVE_ROW_DURATION_MS

    /** 参与错峰的可见窗口：当前句之前/之后各取的行数。 */
    const val WAVE_WINDOW_BEFORE = 5
    const val WAVE_WINDOW_AFTER = 8

    /** 非当前行与当前行的缩放比（统一保持 1.0x 原比例，不做 5% 缩小）。 */
    const val NON_CURRENT_LINE_SCALE = 1.0f
    const val CURRENT_LINE_SCALE = 1.0f

    /** 前奏/间奏/下一首预告行增量插入时的淡入放大参数（待空隙展开后按圆点视觉中心柔缓绽放）。 */
    const val INSERT_DELAY_MS = 70L
    const val INSERT_DURATION_MS = 450L
    const val INSERT_TOTAL_DURATION_MS = INSERT_DELAY_MS + INSERT_DURATION_MS
    const val INSERT_START_ALPHA = 0f
    const val INSERT_START_SCALE = 0.25f

    /** Standby 专属间奏尾段平滑收束与提前移除时的幽灵退场参数。 */
    const val INTERLUDE_FINAL_DOT_COMPLETION_MS = 750L
    const val INTERLUDE_SMOOTH_GROW_MS = 580L
    const val INTERLUDE_SMOOTH_COLLAPSE_MS = 420L
    const val INTERLUDE_SMOOTH_PEAK_SCALE = 1.35f
    const val INTERLUDE_EXIT_GHOST_MS = 300L
    const val INTERLUDE_EXIT_GHOST_END_SCALE = 0.12f
    const val INTERLUDE_EXIT_GHOST_DRIFT_DP = -12f

    /** 切歌时封面柔和交叉淡变时长。 */
    const val ARTWORK_CROSSFADE_MS = 380L

    // ---- 进入 / 退出息屏切换动画（与 HyperOS 全屏息屏联动缩放变形）----

    /**
     * 入场根变形层起始 alpha 必须大于 0.01：`MediaFlowBackgroundView.isEffectivelyVisible()`
     * 会在任一祖先 alpha ≤ 0.01 时把帧调度降到 250ms 隐藏探测间隔。
     */
    const val ENTER_ROOT_START_ALPHA = 0.02f
    const val ENTER_MORPH_DURATION_MS = 780L
    const val EXIT_MORPH_DURATION_MS = 640L
    const val ENTER_TOTAL_DURATION_MS = ENTER_MORPH_DURATION_MS
    const val EXIT_DURATION_MS = EXIT_MORPH_DURATION_MS
    const val DEFAULT_CARD_CORNER_RADIUS_DP = 28f
    const val DEFAULT_ALBUM_CORNER_RADIUS_DP = 10f
    const val DEFAULT_SCREEN_CORNER_RADIUS_DP = 38f
    const val FALLBACK_SURFACE_START_SCALE = 0.90f
    const val FALLBACK_SURFACE_START_CORNER_DP = 36f
    const val ENTER_COVER_START_SCALE = 0.86f
    const val ENTER_COVER_TRANSLATION_DP = 14f
    const val ENTER_COVER_FALLBACK_ROTATION_DEG = -12f
    const val ENTER_PANEL_TRANSLATION_DP = 20f
    const val EXIT_CONTENT_SCALE = 0.92f
    const val EXIT_CONTENT_TRANSLATION_DP = 14f

    /** `BiometricUnlockController` 直进桌面解锁模式（跳过锁屏界面，禁止播放 Standby 退场动画）。 */
    private const val BIOMETRIC_MODE_WAKE_AND_UNLOCK = 1
    private const val BIOMETRIC_MODE_WAKE_AND_UNLOCK_PULSING = 2
    const val BIOMETRIC_MODE_UNLOCK_COLLAPSING = 5
    private const val BIOMETRIC_MODE_WAKE_AND_UNLOCK_FROM_DREAM = 6

    /**
     * 判断 SystemUI `BiometricUnlockController#startWakeAndUnlock(mode, ...)` 的模式是否直接解锁进入桌面：
     * - `1` (`MODE_WAKE_AND_UNLOCK`): 息屏指纹/生物直进桌面
     * - `2` (`MODE_WAKE_AND_UNLOCK_PULSING`): AOD 脉冲态直进桌面
     * - `5` (`MODE_UNLOCK_COLLAPSING`): 亮屏下生物识别直进收起锁屏
     * - `6` (`MODE_WAKE_AND_UNLOCK_FROM_DREAM`): Dream 态直进桌面
     */
    fun isDirectBiometricUnlockMode(mode: Int): Boolean =
        mode == BIOMETRIC_MODE_WAKE_AND_UNLOCK ||
            mode == BIOMETRIC_MODE_WAKE_AND_UNLOCK_PULSING ||
            mode == BIOMETRIC_MODE_UNLOCK_COLLAPSING ||
            mode == BIOMETRIC_MODE_WAKE_AND_UNLOCK_FROM_DREAM

    /**
     * 决定唤醒退出 Standby 时是否播放缩回锁屏卡片的退场动画：
     * 普通亮屏回锁屏界面（未触发直进解锁且锁屏处于锁定态）播放完整退场动画；
     * 指纹/生物直进解锁或锁屏已解除时直接硬撤除，避免在进入桌面过程中闪出半截退场画面。
     */
    fun shouldAnimateStandbyExit(
        directUnlockActive: Boolean,
        keyguardLocked: Boolean?,
    ): Boolean = !directUnlockActive && keyguardLocked != false

    fun resolveCanvasGeometry(containerWidth: Int, containerHeight: Int): StandbyCanvasGeometry {
        val safeW = containerWidth.coerceAtLeast(1)
        val safeH = containerHeight.coerceAtLeast(1)
        if (safeW >= safeH) {
            return StandbyCanvasGeometry(
                canvasWidth = safeW,
                canvasHeight = safeH,
                offsetX = 0f,
                offsetY = 0f,
                pivotX = safeW / 2f,
                pivotY = safeH / 2f,
                rotationDegrees = 0f,
            )
        }
        val canvasWidth = safeH
        val canvasHeight = safeW
        return StandbyCanvasGeometry(
            canvasWidth = canvasWidth,
            canvasHeight = canvasHeight,
            offsetX = (safeW - canvasWidth) / 2f,
            offsetY = (safeH - canvasHeight) / 2f,
            pivotX = canvasWidth / 2f,
            pivotY = canvasHeight / 2f,
            rotationDegrees = PORTRAIT_TO_LANDSCAPE_ROTATION_DEGREES,
        )
    }

    /** 将横屏画布局部坐标 [localX], [localY] 映射到竖屏父容器坐标（用于旋转几何验证）。 */
    fun mapCanvasPointToContainer(
        geometry: StandbyCanvasGeometry,
        localX: Float,
        localY: Float,
    ): StandbyPoint {
        val dx = localX - geometry.pivotX
        val dy = localY - geometry.pivotY
        val radians = Math.toRadians(geometry.rotationDegrees.toDouble())
        val cosA = kotlin.math.cos(radians).toFloat()
        val sinA = kotlin.math.sin(radians).toFloat()
        val rotatedDx = dx * cosA - dy * sinA
        val rotatedDy = dx * sinA + dy * cosA
        return StandbyPoint(
            x = geometry.offsetX + geometry.pivotX + rotatedDx,
            y = geometry.offsetY + geometry.pivotY + rotatedDy,
        )
    }

    /** 将竖屏根容器坐标 [containerX], [containerY] 逆映射到横屏画布局部坐标（[mapCanvasPointToContainer] 精确逆变换）。 */
    fun mapContainerPointToCanvas(
        geometry: StandbyCanvasGeometry,
        containerX: Float,
        containerY: Float,
    ): StandbyPoint {
        val rx = containerX - (geometry.offsetX + geometry.pivotX)
        val ry = containerY - (geometry.offsetY + geometry.pivotY)
        val radians = Math.toRadians(geometry.rotationDegrees.toDouble())
        val cosA = kotlin.math.cos(radians).toFloat()
        val sinA = kotlin.math.sin(radians).toFloat()
        return StandbyPoint(
            x = geometry.pivotX + rx * cosA + ry * sinA,
            y = geometry.pivotY - rx * sinA + ry * cosA,
        )
    }

    fun resolveLandscapeCutoutInsets(
        containerWidth: Int,
        containerHeight: Int,
        insetLeft: Int,
        insetTop: Int,
        insetRight: Int,
        insetBottom: Int,
    ): StandbyLandscapeCutoutInsets {
        val safeL = insetLeft.coerceAtLeast(0)
        val safeT = insetTop.coerceAtLeast(0)
        val safeR = insetRight.coerceAtLeast(0)
        val safeB = insetBottom.coerceAtLeast(0)
        if (containerWidth >= containerHeight) {
            return StandbyLandscapeCutoutInsets(
                left = safeL,
                top = safeT,
                right = safeR,
                bottom = safeB,
            )
        }
        return StandbyLandscapeCutoutInsets(
            left = safeT,
            top = safeR,
            right = safeB,
            bottom = safeL,
        )
    }

    /**
     * 计算单侧边缘上使摄像头左右间距对称的整条摄像头区域宽度（px）：
     * - 若系统提供贴合挖孔的矩形（[boundingOuterGap] > 0，即屏幕外缘到摄像头外缘的距离），
     *   在摄像头内侧补齐等宽留白，整宽为 `boundingInnerEdge + boundingOuterGap`；
     * - 若 SystemUI 提供设备级 `cut_out_center_y`（[cutoutCenterPx] > 0），以 `2 * cutoutCenterPx` 作为对称整宽；
     * - 若 SystemUI 提供非对称 `status_bar_padding_top` / `status_bar_padding_bottom`（如 HyperOS 小米 15
     *   状态栏 `140px` 内 `top=26px / bottom=20px`，内容中心下移 `+3px`），则补齐 `top - bottom` 的对称差值；
     * - 最终取各有效依据与 `safeInset` / `statusBarFallback` 的最大值。
     */
    fun resolveSymmetricCutoutZone(
        safeInset: Int,
        boundingOuterGap: Int,
        boundingInnerEdge: Int,
        statusBarFallback: Int = 0,
        cutoutCenterPx: Float = 0f,
        statusBarPaddingTop: Int = 0,
        statusBarPaddingBottom: Int = 0,
    ): Int {
        val safe = safeInset.coerceAtLeast(0)
        val fallback = statusBarFallback.coerceAtLeast(0)
        val symmetricFromBounds = if (boundingOuterGap > 0 && boundingInnerEdge > boundingOuterGap) {
            boundingInnerEdge + boundingOuterGap
        } else {
            0
        }
        val symmetricFromCenter = if (cutoutCenterPx > 0f) {
            (cutoutCenterPx * 2f).roundToInt()
        } else {
            0
        }
        val statusBarBase = maxOf(safe, fallback)
        val symmetricFromStatusBarPadding = if (
            statusBarBase > 0 &&
            statusBarPaddingTop > statusBarPaddingBottom
        ) {
            statusBarBase + (statusBarPaddingTop - statusBarPaddingBottom)
        } else {
            0
        }
        return maxOf(
            safe,
            symmetricFromBounds,
            symmetricFromCenter,
            symmetricFromStatusBarPadding,
            fallback,
        )
    }

    /**
     * 计算单行标题文字（`includeFontPadding = false`）从视图顶边（font ascent）到字形实际墨迹顶缘的空隙（px），
     * 用于负向补偿 `titleView.topMargin`，使歌名可见笔画上沿与封面上顶边像素齐平。
     */
    fun computeGlyphTopInset(
        ascent: Float,
        glyphBoundsTop: Int,
        textSizePx: Float,
    ): Int {
        if (textSizePx <= 0f || glyphBoundsTop >= 0) return 0
        val rawInset = (glyphBoundsTop.toFloat() - ascent).roundToInt()
        return rawInset.coerceIn(0, (textSizePx * 0.35f).roundToInt())
    }

    fun resolveLayoutMetrics(
        canvasWidth: Float,
        canvasHeight: Float,
        cutoutLeft: Float,
        cutoutRight: Float,
        density: Float,
        fullHeightCover: Boolean = false,
        coverAspectRatio: Float = 1f,
    ): StandbyLayoutMetrics = resolveLayoutMetrics(
        canvasWidth = canvasWidth,
        canvasHeight = canvasHeight,
        cutoutLeft = cutoutLeft,
        cutoutRight = cutoutRight,
        density = density,
        fullHeightFraction = if (fullHeightCover) 1f else 0f,
        coverAspectRatio = coverAspectRatio,
    )

    fun resolveLayoutMetrics(
        canvasWidth: Float,
        canvasHeight: Float,
        cutoutLeft: Float,
        cutoutRight: Float,
        density: Float,
        fullHeightFraction: Float,
        coverAspectRatio: Float = 1f,
    ): StandbyLayoutMetrics {
        val t = fullHeightFraction.coerceIn(0f, 1f)
        val safeW = canvasWidth.coerceAtLeast(1f)
        val safeH = canvasHeight.coerceAtLeast(1f)
        val safeDensity = density.coerceAtLeast(0.01f)
        // 标准态：以横屏左侧摄像头区域整宽作为统一基准边距（左右留白对称）。
        val coverMargin = if (cutoutLeft > 0f) cutoutLeft else DEFAULT_CAMERA_ZONE_DP * safeDensity
        val rightEdgePadding = max(
            cutoutRight.coerceAtLeast(0f) + RIGHT_CUTOUT_EXTRA_DP * safeDensity,
            RIGHT_EDGE_PADDING_DP * safeDensity,
        )
        val panelGap = PANEL_GAP_DP * safeDensity
        val usableWidth = (safeW - coverMargin - panelGap - rightEdgePadding).coerceAtLeast(1f)
        val verticalCoverSide = (safeH - 2f * coverMargin).coerceAtLeast(1f)
        val standardCoverSide = min(
            verticalCoverSide,
            usableWidth * COVER_MAX_USABLE_WIDTH_FRACTION,
        ).coerceAtLeast(1f)
        val standardCoverTop = ((safeH - standardCoverSide) / 2f).coerceAtLeast(0f)
        val standardRightPanelLeft = (coverMargin + standardCoverSide + panelGap).coerceAtMost(safeW - 1f)

        // 方案 C 全高态：封面左齐 0 覆盖摄像头区（不露流光）、高度=画布高度、总宽与右栏横坐标严格恒定；
        // 核心画面右移完整避让左侧摄像头区（+0.95*cutoutLeft, 上限 0.115H），扩大左侧渐进模糊镜像并缩减右侧镜像尾段；
        // 3:4 核心宽 0.86H，1:1 右缘预留缓冲不遮歌词。
        val isTallCover = coverAspectRatio.isFinite() &&
            coverAspectRatio >= 0.01f &&
            coverAspectRatio < ANIMATED_COVER_TALL_THRESHOLD_RATIO
        val fullRightPanelLeft = (safeH * FULL_HEIGHT_RIGHT_PANEL_LEFT_HEIGHT_RATIO).coerceAtMost(safeW - 1f)
        val fullCoverCoreLeftOffset = min(
            coverMargin * FULL_HEIGHT_CORE_LEFT_OFFSET_CUTOUT_MULTIPLIER,
            safeH * FULL_HEIGHT_CORE_LEFT_OFFSET_MAX_HEIGHT_RATIO,
        )
        val fullCoverCoreWidth = if (isTallCover) {
            safeH * FULL_HEIGHT_TALL_CORE_WIDTH_HEIGHT_RATIO
        } else {
            min(
                safeH,
                (fullRightPanelLeft - safeH * 0.04f - fullCoverCoreLeftOffset)
                    .coerceAtLeast(safeH * FULL_HEIGHT_TALL_CORE_WIDTH_HEIGHT_RATIO),
            )
        }
        val fullCoverWidth = min(
            safeH * FULL_HEIGHT_COVER_WIDTH_HEIGHT_RATIO,
            safeW * FULL_HEIGHT_COVER_MAX_CANVAS_FRACTION,
        ).coerceAtLeast(fullCoverCoreLeftOffset + fullCoverCoreWidth)
        val fullLeftBlurWidth = max(
            coverMargin * FULL_HEIGHT_LEFT_BLUR_CUTOUT_MULTIPLIER,
            fullCoverCoreLeftOffset + safeH * 0.10f,
        ).coerceAtMost(fullCoverCoreLeftOffset + fullCoverCoreWidth * FULL_HEIGHT_LEFT_BLUR_MAX_CORE_FRACTION)

        val coverLeft = lerp(coverMargin, 0f, t)
        val coverTop = lerp(standardCoverTop, 0f, t)
        val coverSide = lerp(standardCoverSide, safeH, t)
        val coverCoreLeftOffset = lerp(0f, fullCoverCoreLeftOffset, t)
        val coverCoreWidth = lerp(standardCoverSide, fullCoverCoreWidth, t)
        val coverWidth = lerp(standardCoverSide, fullCoverWidth, t)
        val leftBlurWidth = lerp(0f, fullLeftBlurWidth, t)
        val rightPanelLeft = lerp(standardRightPanelLeft, fullRightPanelLeft, t).coerceAtMost(safeW - 1f)
        val rightPanelRight = (safeW - rightEdgePadding).coerceAtLeast(rightPanelLeft + 1f)
        val rightPanelTop = standardCoverTop
        val rightPanelBottom = (safeH - RIGHT_BOTTOM_PADDING_DP * safeDensity).coerceAtLeast(rightPanelTop + 1f)
        return StandbyLayoutMetrics(
            coverLeft = coverLeft,
            coverTop = coverTop,
            coverSide = coverSide,
            rightPanelLeft = rightPanelLeft,
            rightPanelTop = rightPanelTop,
            rightPanelRight = rightPanelRight,
            rightPanelBottom = rightPanelBottom,
            coverWidth = coverWidth,
            coverCoreWidth = coverCoreWidth,
            leftBlurWidth = leftBlurWidth,
            coverCoreLeftOffset = coverCoreLeftOffset,
        )
    }

    fun standbyMainTextSizeSp(cardMainSp: Int): Float =
        (cardMainSp.coerceIn(
            RootConstants.MIN_HOOK_AOD_MAIN_TEXT_SIZE,
            RootConstants.MAX_HOOK_AOD_MAIN_TEXT_SIZE,
        ) * TEXT_SIZE_SCALE).coerceIn(MIN_MAIN_TEXT_SIZE_SP, MAX_MAIN_TEXT_SIZE_SP)

    fun standbyBackingTextSizeSp(
        cardBackingSp: Int,
        cardMainSp: Int = RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_MAIN_TEXT_SIZE,
    ): Float {
        val mainSp = standbyMainTextSizeSp(cardMainSp)
        val raw = (cardBackingSp.coerceIn(
            RootConstants.MIN_HOOK_AOD_BACKING_TEXT_SIZE,
            RootConstants.MAX_HOOK_AOD_BACKING_TEXT_SIZE,
        ) * BACKING_TEXT_SIZE_SCALE).coerceIn(MIN_BACKING_TEXT_SIZE_SP, MAX_BACKING_TEXT_SIZE_SP)
        return min(raw, mainSp * MAX_BACKING_TO_MAIN_RATIO).coerceAtLeast(MIN_BACKING_TEXT_SIZE_SP)
    }

    fun standbyTranslationTextSizeSp(cardTranslationSp: Int): Float =
        (cardTranslationSp.coerceIn(
            RootConstants.MIN_HOOK_AOD_TRANSLATION_TEXT_SIZE,
            RootConstants.MAX_HOOK_AOD_TRANSLATION_TEXT_SIZE,
        ) * TEXT_SIZE_SCALE).coerceIn(MIN_TRANSLATION_TEXT_SIZE_SP, MAX_TRANSLATION_TEXT_SIZE_SP)

    fun standbyBackingTranslationTextSizeSp(
        cardTranslationSp: Int,
        cardMainSp: Int = RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_MAIN_TEXT_SIZE,
        cardBackingSp: Int = RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_BACKING_TEXT_SIZE,
    ): Float {
        val backingSp = standbyBackingTextSizeSp(cardBackingSp, cardMainSp)
        val raw = (cardTranslationSp.coerceIn(
            RootConstants.MIN_HOOK_AOD_TRANSLATION_TEXT_SIZE,
            RootConstants.MAX_HOOK_AOD_TRANSLATION_TEXT_SIZE,
        ) * TEXT_SIZE_SCALE * BACKING_TRANSLATION_SCALE)
            .coerceIn(MIN_BACKING_TRANSLATION_TEXT_SIZE_SP, MAX_TRANSLATION_TEXT_SIZE_SP)
        return min(raw, backingSp * MAX_BACKING_TRANSLATION_TO_BACKING_RATIO)
            .coerceAtLeast(MIN_BACKING_TRANSLATION_TEXT_SIZE_SP)
    }

    fun lineDistance(index: Int, currentIndex: Int): Int = when {
        currentIndex < 0 -> (index + 1).coerceAtLeast(1)
        else -> abs(index - currentIndex)
    }

    /** 当前句保持 1.0，所有非当前句统一为当前句未唱亮度（[AodWordSyncTextView.DIM_ALPHA_FACTOR]）。 */
    fun alphaForDistance(distance: Int): Float =
        if (distance <= 0) 1.0f else AodWordSyncTextView.DIM_ALPHA_FACTOR

    /**
     * 翻译/发音子行在容器透明度 [itemAlpha] 下的补偿透明度，使最终渲染透明度恒等于对应原文未唱亮度：
     * - 当前行（`itemAlpha = 1.0`）时子行取 `0.4`，与当前句未唱部分一致；
     * - 非当前行（`itemAlpha = 0.4`）时子行取 `1.0`，避免二次相乘压暗成 `0.16`；
     * - 过渡动画中途保持 `itemAlpha * childAlpha == 0.4`，杜绝翻句时翻译亮度跳变。
     */
    fun translationChildAlpha(itemAlpha: Float): Float {
        if (itemAlpha <= 0.001f) return 1f
        return (AodWordSyncTextView.DIM_ALPHA_FACTOR / itemAlpha).coerceIn(0f, 1f)
    }

    fun blurRadiusPx(
        distance: Int,
        mode: Int,
        nativeMinRadiusDp: Float,
        nativeMaxRadiusDp: Float,
        advancedMinRadiusPx: Int,
        advancedMaxRadiusPx: Int,
        density: Float,
        isNextSongPreview: Boolean = false,
    ): Int {
        val normalizedMode = AppleLyricsBlurPolicy.normalizeMode(mode)
        // 下首预告行在未唱到最后一句（distance >= 2）时遵循歌词模糊设置；
        // 唱到最后一句（distance == 1）或无词独显（distance == 1）时清晰显示不受模糊影响。
        if ((isNextSongPreview && distance <= 1) ||
            normalizedMode == AppleLyricsBlurPolicy.OFF ||
            distance <= 0 ||
            distance > MAX_BLUR_WINDOW_DISTANCE
        ) {
            return 0
        }
        val (minRadius, maxRadius) = when (normalizedMode) {
            AppleLyricsBlurPolicy.NATIVE -> nativeMinRadiusDp to nativeMaxRadiusDp
            AppleLyricsBlurPolicy.ADVANCED_MATERIAL ->
                advancedMinRadiusPx.toFloat() to advancedMaxRadiusPx.toFloat()
            else -> return 0
        }
        return AppleLyricsBlurPolicy.blurRadiusPx(
            mode = normalizedMode,
            rowDistance = distance,
            minRadius = minRadius,
            maxRadius = maxRadius,
            density = density,
        ).coerceAtLeast(0)
    }

    fun blurRadiusPx(
        distance: Int,
        style: AodTextStyleConfig,
        density: Float,
        isNextSongPreview: Boolean = false,
    ): Int = blurRadiusPx(
        distance = distance,
        mode = style.standbyBlurEffect,
        nativeMinRadiusDp = style.standbyNativeBlurMinRadiusDp,
        nativeMaxRadiusDp = style.standbyNativeBlurMaxRadiusDp,
        advancedMinRadiusPx = style.standbyAdvancedBlurMinRadiusPx,
        advancedMaxRadiusPx = style.standbyAdvancedBlurMaxRadiusPx,
        density = density,
        isNextSongPreview = isNextSongPreview,
    )

    fun visualForDistance(
        distance: Int,
        style: AodTextStyleConfig,
        density: Float,
        isNextSongPreview: Boolean = false,
    ): StandbyLineVisual = StandbyLineVisual(
        alpha = alphaForDistance(distance),
        blurRadiusPx = blurRadiusPx(
            distance = distance,
            style = style,
            density = density,
            isNextSongPreview = isNextSongPreview,
        ),
    )

    /**
     * 以当前句顶边（即第一行）作为阅读基准对齐到视口偏上 [GOLDEN_READING_Y_FRACTION] 处：
     * 无论当前句为单行、双行还是含伴唱/重叠的多行合并条目，第一行都稳落在同一阅读基线上，
     * 避免多行条目按整体中点对齐时把首行顶入顶部渐隐区或裁出视口。
     */
    fun computeScrollTranslationY(
        itemTop: Int,
        itemHeight: Int,
        viewportHeight: Int,
    ): Float {
        if (viewportHeight <= 0 || itemHeight <= 0) return 0f
        val anchorTopY = viewportHeight * GOLDEN_READING_Y_FRACTION
        return (anchorTopY - itemTop).coerceAtMost(0f)
    }

    /** 当前行与其余行统一保持 1.0 原比例。 */
    fun scaleForDistance(distance: Int): Float =
        if (distance <= 0) CURRENT_LINE_SCALE else NON_CURRENT_LINE_SCALE

    /** 缩放锚点 X：LEFT → 0，RIGHT → width，CENTER → width / 2（左对齐文本缩放时左缘不抖动）。 */
    fun scalePivotX(alignment: AodLyricAlignment, width: Int): Float = when (alignment) {
        AodLyricAlignment.LEFT -> 0f
        AodLyricAlignment.RIGHT -> width.toFloat()
        AodLyricAlignment.CENTER -> width / 2f
    }

    /**
     * 波浪错峰序号：向下滚动（内容上移）时以上一句为先导、其后各行依次靠后；向上回滚时反向。
     * 可见窗口之外的行序号为 0（随先导同步，不参与错峰）。
     */
    fun waveStaggerOrder(index: Int, activeIndex: Int, scrollingDown: Boolean): Int {
        if (index < activeIndex - WAVE_WINDOW_BEFORE || index > activeIndex + WAVE_WINDOW_AFTER) return 0
        return if (scrollingDown) {
            max(0, index - (activeIndex - 1))
        } else {
            max(0, (activeIndex + 1) - index)
        }
    }

    fun waveDelayMs(order: Int): Long =
        min(max(order, 0) * WAVE_STAGGER_STEP_MS, WAVE_MAX_STAGGER_MS)

    /** 整个波浪动画时长：单行过渡时长 + 最大错峰延迟。 */
    fun waveTotalDurationMs(maxOrder: Int): Long = WAVE_ROW_DURATION_MS + waveDelayMs(maxOrder)

    fun waveRowFraction(elapsedMs: Float, delayMs: Long): Float =
        phaseFraction(elapsedMs, delayMs, WAVE_ROW_DURATION_MS)

    /** 柔和自然的阻尼缓动：cubic-bezier(0.22, 1, 0.36, 1)，与既有换句滚动曲线一致。 */
    fun easeOut(fraction: Float): Float = cubicBezierEase(0.22f, 1f, 0.36f, 1f, fraction)

    fun waveInterpolate(start: Float, end: Float, elapsedMs: Float, order: Int): Float =
        lerp(start, end, easeOut(waveRowFraction(elapsedMs, waveDelayMs(order))))

    /** 内容向上移动（或不动）视为向下滚动。 */
    fun isScrollingDown(startVisualY: Float, endVisualY: Float): Boolean = endVisualY <= startVisualY

    fun lerp(start: Float, end: Float, fraction: Float): Float = start + (end - start) * fraction

    fun phaseFraction(elapsedMs: Float, delayMs: Long, durationMs: Long): Float {
        if (durationMs <= 0L) return 1f
        return ((elapsedMs - delayMs) / durationMs).coerceIn(0f, 1f)
    }

    fun cubicBezierEase(x1: Float, y1: Float, x2: Float, y2: Float, t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        if (x <= 0f) return 0f
        if (x >= 1f) return 1f
        fun bezier(a: Float, b: Float, s: Float): Float {
            val inv = 1f - s
            return 3f * inv * inv * s * a + 3f * inv * s * s * b + s * s * s
        }
        var low = 0f
        var high = 1f
        var s = x
        repeat(24) {
            s = (low + high) / 2f
            if (bezier(x1, x2, s) < x) low = s else high = s
        }
        return bezier(y1, y2, s)
    }

    /**
     * 仅「前奏/间奏/下一首预告」动态行发生增删时的增量差异：
     * 返回保留行配对与需移除/需插入的下标；若有非动态行增删或内容变化则返回 null（需整体重建）。
     */
    fun <T> diffDynamicLines(
        old: List<T>,
        new: List<T>,
        isDynamic: (T) -> Boolean,
    ): StandbyLineDiff? {
        val kept = ArrayList<Pair<Int, Int>>()
        val removed = ArrayList<Int>()
        val inserted = ArrayList<Int>()
        var i = 0
        var j = 0
        while (i < old.size && j < new.size) {
            when {
                old[i] == new[j] -> {
                    kept += i to j
                    i++
                    j++
                }
                isDynamic(old[i]) -> removed += i++
                isDynamic(new[j]) -> inserted += j++
                else -> return null
            }
        }
        while (i < old.size) {
            if (!isDynamic(old[i])) return null
            removed += i++
        }
        while (j < new.size) {
            if (!isDynamic(new[j])) return null
            inserted += j++
        }
        return StandbyLineDiff(kept, removed, inserted)
    }

    /** 入场动画某一层的进度（0..1，已含缓动）。 */
    fun enterLayerProgress(elapsedMs: Float, delayMs: Long, durationMs: Long): Float =
        easeOut(phaseFraction(elapsedMs, delayMs, durationMs))

    fun exitProgress(elapsedMs: Float): Float =
        easeOut(phaseFraction(elapsedMs, 0L, EXIT_DURATION_MS))

    /** 五次平滑步进曲线（首尾导数为 0，用于透明度与间奏柔缓收束，避免突兀起步/硬收）。 */
    fun smootherStep(fraction: Float): Float {
        val t = fraction.coerceIn(0f, 1f)
        return t * t * t * (t * (t * 6f - 15f) + 10f)
    }

    /** 增量插入动态行（前奏/间奏/下一首预告）的透明度：先等待空隙展开再柔缓显现。 */
    fun insertAlpha(elapsedMs: Float, targetAlpha: Float): Float {
        val p = smootherStep(phaseFraction(elapsedMs, INSERT_DELAY_MS, INSERT_DURATION_MS))
        return lerp(INSERT_START_ALPHA, targetAlpha, p)
    }

    /** 增量插入动态行的缩放：从圆点中心轻盈绽放至目标倍率。 */
    fun insertScale(elapsedMs: Float, targetScale: Float): Float {
        val p = easeOut(phaseFraction(elapsedMs, INSERT_DELAY_MS, INSERT_DURATION_MS))
        return lerp(INSERT_START_SCALE, targetScale, p)
    }

    /** 被提前移除的间奏幽灵退场进度（0..1）。 */
    fun interludeExitGhostProgress(elapsedMs: Float): Float =
        easeOut(phaseFraction(elapsedMs, 0L, INTERLUDE_EXIT_GHOST_MS))

    /**
     * 计算新插入动态行的帧 0 视觉顶边 Y：
     * - 曲中间奏（既有前句也有后句）：定位于前句底边与后句顶边的空隙中点，绝不叠在下一句正文之上；
     * - 前奏（index 0）或尾行追加：从插入前滚动位对应的逻辑槽位起步。
     */
    fun computeInsertedStartVisualY(
        itemHeight: Int,
        startColumnY: Float,
        itemTop: Int,
        prevBottomVisual: Float?,
        nextTopVisual: Float?,
    ): Float {
        if (prevBottomVisual != null && nextTopVisual != null) {
            val gapMid = (prevBottomVisual + nextTopVisual) / 2f
            return gapMid - itemHeight / 2f
        }
        return startColumnY + itemTop
    }

    /**
     * Standby 专属前奏/间奏三点帧：
     * 活跃呼吸与第 3 点补亮完全沿用 [resolveInterludeDotsFrame]，仅把尾段收束由
     * 250ms `easeInCubic`（最低停在 0.5x）替换为最后 420ms 五次平滑步进收束至 0x/0 alpha，
     * 消除自然结束前的突兀消失感；不影响超级岛与锁屏卡片 AOD。
     */
    fun resolveSmoothInterludeDotsFrame(
        positionMs: Long,
        beginMs: Long,
        endMs: Long,
    ): InterludeDotsFrame {
        val durationMs = maxOf(1L, endMs - beginMs)
        val elapsedMs = (positionMs - beginMs).coerceIn(0L, durationMs)
        val exitStartMs = maxOf(1L, durationMs - INTERLUDE_EXIT_DURATION_MS)
        if (elapsedMs < exitStartMs) {
            return resolveInterludeDotsFrame(positionMs, beginMs, endMs)
        }
        val exitElapsed = (elapsedMs - exitStartMs).coerceIn(0L, INTERLUDE_EXIT_DURATION_MS)
        if (exitElapsed < INTERLUDE_FINAL_DOT_COMPLETION_MS) {
            return resolveInterludeDotsFrame(positionMs, beginMs, endMs)
        }
        val startFrame = resolveInterludeDotsFrame(beginMs + exitStartMs - 1L, beginMs, endMs)
        val growEnd = INTERLUDE_FINAL_DOT_COMPLETION_MS + INTERLUDE_SMOOTH_GROW_MS
        if (exitElapsed < growEnd) {
            val p = smootherStep(
                (exitElapsed - INTERLUDE_FINAL_DOT_COMPLETION_MS).toFloat() / INTERLUDE_SMOOTH_GROW_MS,
            )
            return InterludeDotsFrame(
                dotAlphas = List(3) { 255 },
                groupScale = lerp(startFrame.groupScale, INTERLUDE_SMOOTH_PEAK_SCALE, p),
                groupAlpha = 255,
            )
        }
        val p = smootherStep((exitElapsed - growEnd).toFloat() / INTERLUDE_SMOOTH_COLLAPSE_MS)
        return InterludeDotsFrame(
            dotAlphas = List(3) { 255 },
            groupScale = lerp(INTERLUDE_SMOOTH_PEAK_SCALE, 0f, p),
            groupAlpha = lerp(255f, 0f, p).roundToInt().coerceIn(0, 255),
        )
    }

    /** 矩形线性插值。 */
    fun lerpRect(start: StandbyRect, end: StandbyRect, fraction: Float): StandbyRect = StandbyRect(
        left = lerp(start.left, end.left, fraction),
        top = lerp(start.top, end.top, fraction),
        right = lerp(start.right, end.right, fraction),
        bottom = lerp(start.bottom, end.bottom, fraction),
    )

    /**
     * 解析锚定到锁屏媒体卡片的起始封面矩形（竖屏窗口坐标）：
     * - 优先直接采用真实捕获的 `albumRect`；
     * - 若 `albumRect` 缺失（如隐藏通知卡片封面），按媒体卡片左内边距垂直居中合成默认封面起飞/落位矩形，
     *   边长约 `min(cardRect.height * 0.55f, cardRect.width * 0.25f)`，确保始终从媒体卡片飞跃与缩回。
     */
    fun resolveAnchoredAlbumRect(anchor: StandbyTransitionAnchor): StandbyRect {
        anchor.albumRect?.takeIf { it.isValid }?.let { return it }
        val card = anchor.cardRect
        val side = min(card.height * 0.55f, card.width * 0.25f).coerceAtLeast(1f)
        val leftPad = min(card.width * 0.05f, (card.height - side) / 2f).coerceAtLeast(0f)
        val left = card.left + leftPad
        val top = card.centerY - side / 2f
        return StandbyRect(
            left = left,
            top = top,
            right = left + side,
            bottom = top + side,
        )
    }

    /**
     * 在 `coverCard` 核心区域 `[coreLeftPx, 0, coreLeftPx + coreWidthPx, totalHeightPx]` 内，
     * 居中计算匹配 [targetAspectRatio]（宽高比）的最大内接矩形。
     */
    internal fun resolveInscribedRectInCore(
        coreLeftPx: Float,
        coreWidthPx: Float,
        totalHeightPx: Float,
        targetAspectRatio: Float?,
    ): StandbyCoverOutlineBounds {
        val safeCoreLeft = coreLeftPx.coerceAtLeast(0f)
        val safeCoreW = coreWidthPx.coerceAtLeast(1f)
        val safeTotalH = totalHeightPx.coerceAtLeast(1f)
        val coreRatio = safeCoreW / safeTotalH
        val ratio = targetAspectRatio?.takeIf { it.isFinite() && it >= 0.01f } ?: coreRatio
        val width: Float
        val height: Float
        if (ratio >= coreRatio) {
            width = safeCoreW
            height = (safeCoreW / ratio).coerceIn(1f, safeTotalH)
        } else {
            height = safeTotalH
            width = (safeTotalH * ratio).coerceIn(1f, safeCoreW)
        }
        val left = safeCoreLeft + (safeCoreW - width) / 2f
        val top = (safeTotalH - height) / 2f
        return StandbyCoverOutlineBounds(
            left = left,
            top = top,
            width = width,
            height = height,
        )
    }

    /**
     * 计算全高动态封面在当前进退场时刻静态封面层 (`coverImageView` / `coverUnderlayView`) 应匹配的可见核心区宽高：
     * - `coreExpandFraction = 0`（`p = 0`）与 `albumRect` 同宽高比内接，消除 `3:4` 容器内 `CENTER_CROP` 造成的 `1.163x` 跳缩放；
     * - `coreExpandFraction -> 1`（`p -> 0.60`，严格早于 `0.62` 出血起点）平滑放大至核心区满尺寸 `(coreWidthPx, totalHeightPx)`，与动态视频无缝交接。
     */
    fun resolveDynamicCoverStaticVisibleSize(
        coreWidthPx: Float,
        totalHeightPx: Float,
        fullHeightFraction: Float,
        coreExpandFraction: Float,
        albumAspectRatio: Float? = null,
    ): Pair<Float, Float> {
        val safeCoreW = coreWidthPx.coerceAtLeast(1f)
        val safeTotalH = totalHeightPx.coerceAtLeast(1f)
        if (fullHeightFraction <= 0.001f) {
            return safeCoreW to safeTotalH
        }
        val startBounds = resolveInscribedRectInCore(
            coreLeftPx = 0f,
            coreWidthPx = safeCoreW,
            totalHeightPx = safeTotalH,
            targetAspectRatio = albumAspectRatio,
        )
        val expand = coreExpandFraction.coerceIn(0f, 1f)
        return lerp(startBounds.width, safeCoreW, expand).coerceAtLeast(1f) to
            lerp(startBounds.height, safeTotalH, expand).coerceAtLeast(1f)
    }

    /**
     * 计算全高动态封面在进退息屏与样式切换过程中的实时 `Outline` 边界：
     * - 先按 [coreExpandFraction]（`p = 0..0.60`）从等比例内接矩形平滑展开至核心区 `(safeCoreLeft..safeCoreLeft+safeCoreW, 0..safeTotalH)`；
     * - 再按 [fadeFraction]（仅在 `p > 0.62` 贴边段起效）从核心区平滑外扩至 `(0, 0, totalWidthPx, totalHeightPx)` 全出血区域。
     */
    fun resolveDynamicCoverMorphOutlineBounds(
        totalWidthPx: Float,
        totalHeightPx: Float,
        coreLeftPx: Float,
        coreWidthPx: Float,
        fullHeightFraction: Float,
        fadeFraction: Float,
        albumAspectRatio: Float? = null,
        coreExpandFraction: Float = fadeFraction,
    ): StandbyCoverOutlineBounds? {
        if (fullHeightFraction <= 0.001f) return null
        val safeTotalW = totalWidthPx.coerceAtLeast(1f)
        val safeTotalH = totalHeightPx.coerceAtLeast(1f)
        val safeCoreLeft = coreLeftPx.coerceIn(0f, (safeTotalW - 1f).coerceAtLeast(0f))
        val safeCoreW = coreWidthPx.coerceIn(1f, (safeTotalW - safeCoreLeft).coerceAtLeast(1f))
        val startBounds = resolveInscribedRectInCore(
            coreLeftPx = safeCoreLeft,
            coreWidthPx = safeCoreW,
            totalHeightPx = safeTotalH,
            targetAspectRatio = albumAspectRatio,
        )
        val coreExpand = coreExpandFraction.coerceIn(0f, 1f)
        val coreLeft = lerp(startBounds.left, safeCoreLeft, coreExpand)
        val coreTop = lerp(startBounds.top, 0f, coreExpand)
        val coreRight = lerp(startBounds.left + startBounds.width, safeCoreLeft + safeCoreW, coreExpand)
        val coreBottom = lerp(startBounds.top + startBounds.height, safeTotalH, coreExpand)
        val fade = fadeFraction.coerceIn(0f, 1f)
        val left = lerp(coreLeft, 0f, fade)
        val top = lerp(coreTop, 0f, fade)
        val right = lerp(coreRight, safeTotalW, fade)
        val bottom = lerp(coreBottom, safeTotalH, fade)
        return StandbyCoverOutlineBounds(
            left = left,
            top = top,
            width = (right - left).coerceAtLeast(1f),
            height = (bottom - top).coerceAtLeast(1f),
        )
    }

    /**
     * 计算锁屏专辑封面 (`albumRect`，竖屏窗口坐标) 映射到横屏画布中 `coverCard` 的起始变换：
     * 叠加 `landscapeCanvas` 的 `+90°` 后总屏幕旋转恰好为 `0°`（正立竖屏），中心与边长像素对齐。
     * 全高动态封面模式按核心区内 `albumRect` 等比例内接矩形推算 `startScale`，保证宽/高双轴与缩略图严格 1:1 贴合。
     */
    fun computeAnchoredCoverStartTransform(
        geometry: StandbyCanvasGeometry,
        albumRect: StandbyRect,
        coverRectInCanvas: StandbyRect,
        fullHeightFraction: Float = 0f,
    ): StandbyCoverMorphTransform {
        val startLocal = mapContainerPointToCanvas(geometry, albumRect.centerX, albumRect.centerY)
        val startScale = if (fullHeightFraction > 0.001f) {
            val albumRatio = (albumRect.width / albumRect.height.coerceAtLeast(1f)).coerceAtLeast(0.01f)
            val inscribed = resolveInscribedRectInCore(
                coreLeftPx = 0f,
                coreWidthPx = coverRectInCanvas.width,
                totalHeightPx = coverRectInCanvas.height,
                targetAspectRatio = albumRatio,
            )
            min(
                albumRect.width / inscribed.width.coerceAtLeast(1f),
                albumRect.height / inscribed.height.coerceAtLeast(1f),
            ).coerceIn(0.08f, 1.5f)
        } else {
            val targetSide = coverRectInCanvas.width.coerceAtLeast(1f)
            val albumSide = min(albumRect.width, albumRect.height).coerceAtLeast(1f)
            (albumSide / targetSide).coerceIn(0.08f, 1.5f)
        }
        return StandbyCoverMorphTransform(
            translationX = startLocal.x - coverRectInCanvas.centerX,
            translationY = startLocal.y - coverRectInCanvas.centerY,
            scaleX = startScale,
            scaleY = startScale,
            rotationDegrees = -geometry.rotationDegrees,
        )
    }

    /**
     * 退场逐帧实时锚点修正：
     * - 过滤 Full AOD 压缩高度（`< 0.88 * referenceCardHeightPx`）或无效实时锚点；
     * - `progress <= 0.04f` 末段精确锁死真实 [liveAnchor]（0px 误差），吸收末段卡片微小回正；
     * - `progress > 0.04f` 使用帧时间无关指数平滑追随，消除入场旧锚点漂移同时绝不单帧硬跳。
     */
    fun resolveExitLiveAnchor(
        currentAnchor: StandbyTransitionAnchor,
        liveAnchor: StandbyTransitionAnchor?,
        referenceCardHeightPx: Float,
        dtMs: Float,
        progress: Float,
    ): StandbyTransitionAnchor {
        if (liveAnchor == null ||
            !liveAnchor.cardRect.isValid ||
            liveAnchor.albumRect?.isValid != true ||
            (referenceCardHeightPx > 0f && liveAnchor.cardRect.height < referenceCardHeightPx * 0.88f)
        ) {
            return currentAnchor
        }
        if (progress <= 0.04f) {
            return liveAnchor
        }
        val tauMs = if (progress > 0.20f) 38f else 14f
        val safeDtMs = dtMs.coerceIn(1f, 64f)
        val blend = (1f - exp(-safeDtMs / tauMs)).coerceIn(0f, 1f)
        val blendedCard = lerpRect(currentAnchor.cardRect, liveAnchor.cardRect, blend)
        val currentAlbum = currentAnchor.albumRect?.takeIf { it.isValid }
            ?: resolveAnchoredAlbumRect(currentAnchor)
        val blendedAlbum = lerpRect(currentAlbum, liveAnchor.albumRect, blend)
        val blendedCardCorner = lerp(currentAnchor.cardCornerRadiusPx, liveAnchor.cardCornerRadiusPx, blend)
        val blendedAlbumCorner = if (currentAnchor.albumCornerRadiusPx >= 0f && liveAnchor.albumCornerRadiusPx >= 0f) {
            lerp(currentAnchor.albumCornerRadiusPx, liveAnchor.albumCornerRadiusPx, blend)
        } else {
            liveAnchor.albumCornerRadiusPx
        }
        return liveAnchor.copy(
            cardRect = blendedCard,
            albumRect = blendedAlbum,
            cardCornerRadiusPx = blendedCardCorner,
            albumCornerRadiusPx = blendedAlbumCorner,
        )
    }

    /**
     * 按单一连续变量 [progress]（`0` = 锁屏/收束，`1` = 全屏 Standby 稳态）求值进退息屏变形帧：
     * - 当 [anchor] 非空（锁屏媒体卡片可见）时，形态容器圆角裁剪由卡片矩形展开至全屏，专辑封面沿
     *   `0° → +90°` 从锁屏缩略图（或由卡片左侧合成的默认封面区）缩放旋转至 Standby 大封面，唤醒时反向精确缩回卡片；
     * - 当 [anchor] 为空（从桌面/应用熄屏或无有效卡片坐标）时，执行全屏圆角缩放落位与封面微旋转落位；
     * - 进退场共用同一状态映射，中途反向接续（息屏→立刻唤醒 或 唤醒→立刻息屏）严格连续零跳变。
     */
    fun evaluateMorphState(
        progress: Float,
        entering: Boolean,
        containerWidth: Int,
        containerHeight: Int,
        density: Float,
        anchor: StandbyTransitionAnchor?,
        coverRectInCanvas: StandbyRect?,
        coverHasArtwork: Boolean = true,
        screenCornerRadiusPx: Float? = null,
        fullHeightCover: Boolean = false,
    ): StandbyMorphFrameState = evaluateMorphState(
        progress = progress,
        entering = entering,
        containerWidth = containerWidth,
        containerHeight = containerHeight,
        density = density,
        anchor = anchor,
        coverRectInCanvas = coverRectInCanvas,
        coverHasArtwork = coverHasArtwork,
        screenCornerRadiusPx = screenCornerRadiusPx,
        fullHeightFraction = if (fullHeightCover) 1f else 0f,
    )

    fun evaluateMorphState(
        progress: Float,
        entering: Boolean,
        containerWidth: Int,
        containerHeight: Int,
        density: Float,
        anchor: StandbyTransitionAnchor?,
        coverRectInCanvas: StandbyRect?,
        coverHasArtwork: Boolean = true,
        screenCornerRadiusPx: Float? = null,
        fullHeightFraction: Float,
    ): StandbyMorphFrameState {
        val fullT = fullHeightFraction.coerceIn(0f, 1f)
        val p = progress.coerceIn(0f, 1f)
        val safeW = containerWidth.coerceAtLeast(1).toFloat()
        val safeH = containerHeight.coerceAtLeast(1).toFloat()
        val safeDensity = density.coerceAtLeast(0.01f)
        val fullRect = StandbyRect(0f, 0f, safeW, safeH)
        val backdropAlpha = smootherStep(p)
        val validAnchor = anchor?.takeIf { it.cardRect.isValid }
        val resolvedScreenCorner = screenCornerRadiusPx?.takeIf { it > 0f }
            ?: (DEFAULT_SCREEN_CORNER_RADIUS_DP * safeDensity)

        if (validAnchor != null) {
            // 1:1 与 progress 联动裁剪扩张/收缩，并让背景随卡片同步缩放铺满/缩回。
            val clipP = p
            val currentRect = lerpRect(validAnchor.cardRect, fullRect, clipP)
            val morphClipRect = if (p >= 0.999f) null else currentRect
            val morphCornerRadius = lerp(
                validAnchor.cardCornerRadiusPx.coerceAtLeast(0f),
                resolvedScreenCorner,
                clipP,
            )
            val morphSurfaceAlpha = if (entering) {
                lerp(ENTER_ROOT_START_ALPHA, 1f, smootherStep((p / 0.16f).coerceIn(0f, 1f)))
            } else {
                // 退场前 94%（p: 1.0 → 0.06）保持实心缩回，仅最后贴合卡片的 6% 平滑融回锁屏卡片。
                smootherStep((p / 0.06f).coerceIn(0f, 1f))
            }
            val geometry = resolveCanvasGeometry(containerWidth, containerHeight)
            val backgroundTransform = if (p >= 0.999f) {
                StandbyBackgroundMorphTransform.IDENTITY
            } else {
                val localCenter = mapContainerPointToCanvas(geometry, currentRect.centerX, currentRect.centerY)
                val bgTx = localCenter.x - geometry.canvasWidth / 2f
                val bgTy = localCenter.y - geometry.canvasHeight / 2f
                val (bgScaleX, bgScaleY) = if (geometry.rotationDegrees != 0f) {
                    (currentRect.height / geometry.canvasWidth.toFloat()).coerceAtLeast(0.01f) to
                        (currentRect.width / geometry.canvasHeight.toFloat()).coerceAtLeast(0.01f)
                } else {
                    (currentRect.width / geometry.canvasWidth.toFloat()).coerceAtLeast(0.01f) to
                        (currentRect.height / geometry.canvasHeight.toFloat()).coerceAtLeast(0.01f)
                }
                StandbyBackgroundMorphTransform(
                    translationX = bgTx,
                    translationY = bgTy,
                    scaleX = bgScaleX,
                    scaleY = bgScaleY,
                )
            }
            val effectiveAlbum = resolveAnchoredAlbumRect(validAnchor)
            val startCover = if (coverRectInCanvas != null && coverRectInCanvas.isValid) {
                computeAnchoredCoverStartTransform(
                    geometry = geometry,
                    albumRect = effectiveAlbum,
                    coverRectInCanvas = coverRectInCanvas,
                    fullHeightFraction = fullT,
                )
            } else {
                StandbyCoverMorphTransform(
                    translationX = 0f,
                    translationY = ENTER_COVER_TRANSLATION_DP * safeDensity,
                    scaleX = ENTER_COVER_START_SCALE,
                    scaleY = ENTER_COVER_START_SCALE,
                    rotationDegrees = ENTER_COVER_FALLBACK_ROTATION_DEG,
                )
            }
            val coverTransform = StandbyCoverMorphTransform(
                translationX = lerp(startCover.translationX, 0f, p),
                translationY = lerp(startCover.translationY, 0f, p),
                scaleX = lerp(startCover.scaleX, 1f, p),
                scaleY = lerp(startCover.scaleY, 1f, p),
                rotationDegrees = lerp(startCover.rotationDegrees, 0f, p),
            )
            // 有封面图与真实 albumRect 时：入场及退场飞行全程（p > 0.001f）保持实心 1.0f，仅末帧归零同帧交还；
            // 若为合成兜底矩形（albumRect == null），退场末段 12% 柔和融隐。
            val hasRealAlbum = validAnchor.albumRect?.isValid == true
            val coverAlpha = when {
                coverHasArtwork && hasRealAlbum -> if (entering || p > 0.001f) 1f else 0f
                coverHasArtwork -> if (entering) 1f else smootherStep((p / 0.12f).coerceIn(0f, 1f))
                else -> smootherStep((p / 0.35f).coerceIn(0f, 1f))
            }
            val coreExpandFraction = resolveCoverCoreExpandFraction(fullT, p)
            val fadeFraction = resolveCoverFadeFraction(fullT, p)
            val validCoverRect = coverRectInCanvas?.takeIf { it.isValid }
            val coverCornerRadiusPx = if (validAnchor.albumRect?.isValid == true && validCoverRect != null) {
                val coverSide = min(validCoverRect.width, validCoverRect.height).coerceAtLeast(1f)
                val rawAlbumCorner = if (validAnchor.albumCornerRadiusPx >= 0f) {
                    validAnchor.albumCornerRadiusPx
                } else {
                    DEFAULT_ALBUM_CORNER_RADIUS_DP * safeDensity
                }
                val clampedAlbumCorner = rawAlbumCorner.coerceIn(
                    0f,
                    min(effectiveAlbum.width, effectiveAlbum.height) / 2f,
                )
                val albumAspect = effectiveAlbum.width / effectiveAlbum.height.coerceAtLeast(1f)
                val startBoxSide = if (fullT > 0.001f) {
                    val inscribed = resolveInscribedRectInCore(
                        coreLeftPx = 0f,
                        coreWidthPx = validCoverRect.width,
                        totalHeightPx = validCoverRect.height,
                        targetAspectRatio = albumAspect,
                    )
                    min(inscribed.width, inscribed.height).coerceAtLeast(1f)
                } else {
                    coverSide
                }
                val activeOutlineSide = if (fullT > 0.001f) {
                    val activeBounds = resolveDynamicCoverMorphOutlineBounds(
                        totalWidthPx = validCoverRect.width,
                        totalHeightPx = validCoverRect.height,
                        coreLeftPx = 0f,
                        coreWidthPx = validCoverRect.width,
                        fullHeightFraction = fullT,
                        fadeFraction = fadeFraction,
                        albumAspectRatio = albumAspect,
                        coreExpandFraction = coreExpandFraction,
                    )!!
                    min(activeBounds.width, activeBounds.height).coerceAtLeast(1f)
                } else {
                    coverSide
                }
                val startLocalCorner = (clampedAlbumCorner / startCover.scaleX.coerceAtLeast(0.01f))
                    .coerceIn(0f, startBoxSide / 2f)
                val flightTargetLocalCorner = min(validCoverRect.width, validCoverRect.height) * COVER_CORNER_FRACTION
                if (p >= 0.999f && fullT >= 0.999f) {
                    0f
                } else if (p >= 0.999f) {
                    resolveCoverCornerRadiusPx(coverSide, fullT)
                } else {
                    lerp(startLocalCorner, flightTargetLocalCorner, p).coerceIn(0f, activeOutlineSide / 2f)
                }
            } else {
                if (p >= 0.999f && fullT >= 0.999f) {
                    0f
                } else {
                    validCoverRect?.let {
                        val side = min(it.width, it.height)
                        if (p >= 0.999f) resolveCoverCornerRadiusPx(side, fullT) else resolveCoverCornerRadiusPx(side, 0f)
                    }
                }
            }
            val panelP = if (entering) {
                ((p - 0.25f) / 0.75f).coerceIn(0f, 1f)
            } else {
                ((p - 0.52f) / 0.48f).coerceIn(0f, 1f)
            }
            return StandbyMorphFrameState(
                backdropAlpha = backdropAlpha,
                morphSurfaceAlpha = morphSurfaceAlpha,
                morphClipRect = morphClipRect,
                morphCornerRadiusPx = morphCornerRadius,
                morphSurfaceScale = 1f,
                coverAlpha = coverAlpha,
                coverTransform = coverTransform,
                coverCornerRadiusPx = coverCornerRadiusPx,
                coverElevationFraction = resolveCoverElevationFraction(fullT, p),
                coverFadeFraction = fadeFraction,
                coverCoreExpandFraction = coreExpandFraction,
                backgroundTransform = backgroundTransform,
                panelAlpha = smootherStep(panelP),
                panelScale = lerp(EXIT_CONTENT_SCALE, 1f, panelP),
                panelTranslationY = lerp(ENTER_PANEL_TRANSLATION_DP * safeDensity, 0f, panelP),
            )
        }

        // 桌面/App 熄屏或无锁屏卡片锚点：全屏缩放 + 圆角展开 + 封面轻旋转落位。
        val surfaceAlphaRaw = (p / if (entering) 0.30f else 0.35f).coerceIn(0f, 1f)
        val morphSurfaceAlpha = if (entering) {
            lerp(ENTER_ROOT_START_ALPHA, 1f, smootherStep(surfaceAlphaRaw))
        } else {
            smootherStep(surfaceAlphaRaw)
        }
        val morphClipRect = if (p >= 0.999f) null else fullRect
        val morphCornerRadius = lerp(FALLBACK_SURFACE_START_CORNER_DP * safeDensity, resolvedScreenCorner, p)
        val morphSurfaceScale = lerp(FALLBACK_SURFACE_START_SCALE, 1f, p)
        val coverTransform = StandbyCoverMorphTransform(
            translationX = 0f,
            translationY = lerp(ENTER_COVER_TRANSLATION_DP * safeDensity, 0f, p),
            scaleX = lerp(ENTER_COVER_START_SCALE, 1f, p),
            scaleY = lerp(ENTER_COVER_START_SCALE, 1f, p),
            rotationDegrees = lerp(ENTER_COVER_FALLBACK_ROTATION_DEG, 0f, p),
        )
        val coverAlpha = smootherStep((p / 0.55f).coerceIn(0f, 1f))
        val coverCornerRadiusPx = if (p >= 0.999f && fullT >= 0.999f) {
            0f
        } else {
            coverRectInCanvas?.takeIf { it.isValid }?.let {
                val side = min(it.width, it.height)
                if (p >= 0.999f) resolveCoverCornerRadiusPx(side, fullT) else resolveCoverCornerRadiusPx(side, 0f)
            }
        }
        val panelP = ((p - 0.18f) / 0.82f).coerceIn(0f, 1f)
        return StandbyMorphFrameState(
            backdropAlpha = backdropAlpha,
            morphSurfaceAlpha = morphSurfaceAlpha,
            morphClipRect = morphClipRect,
            morphCornerRadiusPx = morphCornerRadius,
            morphSurfaceScale = morphSurfaceScale,
            coverAlpha = coverAlpha,
            coverTransform = coverTransform,
            coverCornerRadiusPx = coverCornerRadiusPx,
            coverElevationFraction = resolveCoverElevationFraction(fullT, p),
            coverFadeFraction = resolveCoverFadeFraction(fullT, p),
            coverCoreExpandFraction = resolveCoverCoreExpandFraction(fullT, p),
            backgroundTransform = StandbyBackgroundMorphTransform.IDENTITY,
            panelAlpha = smootherStep(panelP),
            panelScale = lerp(EXIT_CONTENT_SCALE, 1f, panelP),
            panelTranslationY = lerp(ENTER_PANEL_TRANSLATION_DP * safeDensity, 0f, panelP),
        )
    }
}

/** 增量行差异：[kept] 为（旧下标，新下标）配对。 */
internal data class StandbyLineDiff(
    val kept: List<Pair<Int, Int>>,
    val removedOld: List<Int>,
    val insertedNew: List<Int>,
)
