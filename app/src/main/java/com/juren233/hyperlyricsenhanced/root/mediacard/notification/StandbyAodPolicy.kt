/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.lyric.AppleLyricsBlurPolicy
import kotlin.math.abs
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
) {
    val rightPanelWidth: Float get() = (rightPanelRight - rightPanelLeft).coerceAtLeast(1f)
    val rightPanelHeight: Float get() = (rightPanelBottom - rightPanelTop).coerceAtLeast(1f)
}

/** 非当前行按距当前句距离计算的默认不透明度与模糊半径查询结果。 */
internal data class StandbyLineVisual(
    val alpha: Float,
    val blurRadiusPx: Int,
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

    /** 歌词区黄金阅读位：当前句居中于歌词视口偏上约 30% 处。 */
    const val GOLDEN_READING_Y_FRACTION = 0.30f

    /** 歌词视口上下边缘羽化渐隐区占视口高度的比例。 */
    const val LYRIC_TOP_FADE_FRACTION = 0.10f
    const val LYRIC_BOTTOM_FADE_FRACTION = 0.20f

    /** 换句滚动时长（ms）与模糊/透明度过渡时长（ms，与 Apple Music 一致）。 */
    const val SCROLL_DURATION_MS = 480L
    const val VISUAL_TRANSITION_DURATION_MS = 320L
    const val BLUR_ANIMATION_DURATION_MS = 300L
    const val HYPER_OS_SELF_BLUR_TYPE = 0

    /** 锁屏竖屏字号到横屏全屏字号的统一缩放倍率与边界（保持与字号设置联动）。 */
    const val TEXT_SIZE_SCALE = 1.55f
    const val MIN_MAIN_TEXT_SIZE_SP = 18f
    const val MAX_MAIN_TEXT_SIZE_SP = 44f
    const val MIN_BACKING_TEXT_SIZE_SP = 15f
    const val MAX_BACKING_TEXT_SIZE_SP = 38f
    const val MIN_TRANSLATION_TEXT_SIZE_SP = 14f
    const val MAX_TRANSLATION_TEXT_SIZE_SP = 32f

    /** 仅对距当前句此行距以内的非当前行施加模糊（视野外无需反复创建/渲染模糊）。 */
    const val MAX_BLUR_WINDOW_DISTANCE = 6

    /** 标准 393dp 短边参考高度（供预览与几何换算共享）。 */
    const val REFERENCE_LANDSCAPE_HEIGHT_DP = 393f
    const val REFERENCE_LANDSCAPE_WIDTH_DP = 800f

    private val DISTANCE_ALPHA = floatArrayOf(1.0f, 0.55f, 0.38f, 0.24f)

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
    ): StandbyLayoutMetrics {
        val safeW = canvasWidth.coerceAtLeast(1f)
        val safeH = canvasHeight.coerceAtLeast(1f)
        val safeDensity = density.coerceAtLeast(0.01f)
        // 以横屏左侧摄像头区域整宽作为统一基准边距：封面左、上、下三边等距，确保摄像头左右间距对称。
        val coverMargin = if (cutoutLeft > 0f) cutoutLeft else DEFAULT_CAMERA_ZONE_DP * safeDensity
        val coverLeft = coverMargin
        val rightEdgePadding = max(
            cutoutRight.coerceAtLeast(0f) + RIGHT_CUTOUT_EXTRA_DP * safeDensity,
            RIGHT_EDGE_PADDING_DP * safeDensity,
        )
        val panelGap = PANEL_GAP_DP * safeDensity
        val usableWidth = (safeW - coverLeft - panelGap - rightEdgePadding).coerceAtLeast(1f)
        val verticalCoverSide = (safeH - 2f * coverMargin).coerceAtLeast(1f)
        val coverSide = min(
            verticalCoverSide,
            usableWidth * COVER_MAX_USABLE_WIDTH_FRACTION,
        ).coerceAtLeast(1f)
        val coverTop = ((safeH - coverSide) / 2f).coerceAtLeast(0f)
        val rightPanelLeft = (coverLeft + coverSide + panelGap).coerceAtMost(safeW - 1f)
        val rightPanelRight = (safeW - rightEdgePadding).coerceAtLeast(rightPanelLeft + 1f)
        val rightPanelTop = coverTop
        val rightPanelBottom = (safeH - RIGHT_BOTTOM_PADDING_DP * safeDensity).coerceAtLeast(rightPanelTop + 1f)
        return StandbyLayoutMetrics(
            coverLeft = coverLeft,
            coverTop = coverTop,
            coverSide = coverSide,
            rightPanelLeft = rightPanelLeft,
            rightPanelTop = rightPanelTop,
            rightPanelRight = rightPanelRight,
            rightPanelBottom = rightPanelBottom,
        )
    }

    fun standbyMainTextSizeSp(cardMainSp: Int): Float =
        (cardMainSp.coerceIn(
            RootConstants.MIN_HOOK_AOD_MAIN_TEXT_SIZE,
            RootConstants.MAX_HOOK_AOD_MAIN_TEXT_SIZE,
        ) * TEXT_SIZE_SCALE).coerceIn(MIN_MAIN_TEXT_SIZE_SP, MAX_MAIN_TEXT_SIZE_SP)

    fun standbyBackingTextSizeSp(cardBackingSp: Int): Float =
        (cardBackingSp.coerceIn(
            RootConstants.MIN_HOOK_AOD_BACKING_TEXT_SIZE,
            RootConstants.MAX_HOOK_AOD_BACKING_TEXT_SIZE,
        ) * TEXT_SIZE_SCALE).coerceIn(MIN_BACKING_TEXT_SIZE_SP, MAX_BACKING_TEXT_SIZE_SP)

    fun standbyTranslationTextSizeSp(cardTranslationSp: Int): Float =
        (cardTranslationSp.coerceIn(
            RootConstants.MIN_HOOK_AOD_TRANSLATION_TEXT_SIZE,
            RootConstants.MAX_HOOK_AOD_TRANSLATION_TEXT_SIZE,
        ) * TEXT_SIZE_SCALE).coerceIn(MIN_TRANSLATION_TEXT_SIZE_SP, MAX_TRANSLATION_TEXT_SIZE_SP)

    fun lineDistance(index: Int, currentIndex: Int): Int = when {
        currentIndex < 0 -> (index + 1).coerceAtLeast(1)
        else -> abs(index - currentIndex)
    }

    fun alphaForDistance(distance: Int): Float =
        DISTANCE_ALPHA[distance.coerceIn(0, DISTANCE_ALPHA.lastIndex)]

    fun blurRadiusPx(
        distance: Int,
        mode: Int,
        nativeMinRadiusDp: Float,
        nativeMaxRadiusDp: Float,
        advancedMinRadiusPx: Int,
        advancedMaxRadiusPx: Int,
        density: Float,
    ): Int {
        val normalizedMode = AppleLyricsBlurPolicy.normalizeMode(mode)
        if (normalizedMode == AppleLyricsBlurPolicy.OFF ||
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
    ): Int = blurRadiusPx(
        distance = distance,
        mode = style.standbyBlurEffect,
        nativeMinRadiusDp = style.standbyNativeBlurMinRadiusDp,
        nativeMaxRadiusDp = style.standbyNativeBlurMaxRadiusDp,
        advancedMinRadiusPx = style.standbyAdvancedBlurMinRadiusPx,
        advancedMaxRadiusPx = style.standbyAdvancedBlurMaxRadiusPx,
        density = density,
    )

    fun visualForDistance(
        distance: Int,
        style: AodTextStyleConfig,
        density: Float,
    ): StandbyLineVisual = StandbyLineVisual(
        alpha = alphaForDistance(distance),
        blurRadiusPx = blurRadiusPx(distance = distance, style = style, density = density),
    )

    fun computeScrollTranslationY(
        itemTop: Int,
        itemHeight: Int,
        viewportHeight: Int,
    ): Float {
        if (viewportHeight <= 0 || itemHeight <= 0) return 0f
        val goldenCenterY = viewportHeight * GOLDEN_READING_Y_FRACTION
        val itemCenterY = itemTop + itemHeight / 2f
        return (goldenCenterY - itemCenterY).coerceAtMost(0f)
    }
}
