/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import com.juren233.hyperlyricsenhanced.common.IslandPureMusicPolicy
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.media.MediaSessionMetadataSanitizer
import kotlin.math.abs

/** 全屏 Standby 当前曲目的无词判定结果。 */
internal enum class StandbyNoLyricState {
    /** 存在实际歌词（含前奏、间奏、临时断词或纯文本模式）且未命中纯音乐关键词。 */
    HAS_LYRICS,
    /** 切歌加载、找词或等待首句期间，尚未确认无词。 */
    LOADING_OR_PENDING,
    /** 确认无词（所有来源均确认缺失，或命中纯音乐关键词占位歌词）。 */
    CONFIRMED_NO_LYRICS,
}

/**
 * 全屏 Standby「无词状态显示样式」与「小组件展示」的单一来源策略。
 * 设置 UI、设置预览与运行时均复用此对象。
 */
internal object StandbyNoLyricPolicy {
    const val ALL_WIDGET_FLAGS: Int =
        RootConstants.STANDBY_NO_LYRIC_WIDGET_AUDIO_RHYTHM or
            RootConstants.STANDBY_NO_LYRIC_WIDGET_PROGRESS_BAR or
            RootConstants.STANDBY_NO_LYRIC_WIDGET_NOTIFICATION_ICONS

    /** 方案 B（大时钟主角式）单一来源视觉尺寸与间距（dp/sp），运行时与预览共享。 */
    const val MINIMAL_BIG_CLOCK_TEXT_SIZE_LANDSCAPE_SP = 56f
    const val MINIMAL_BIG_CLOCK_TEXT_SIZE_PORTRAIT_SP = 46f
    const val MINIMAL_BIG_CLOCK_LETTER_SPACING_EM = -0.021f
    const val MINIMAL_CLOCK_TO_META_GAP_DP = 12f
    const val MINIMAL_META_BOTTOM_PAD_LANDSCAPE_DP = 0f
    const val MINIMAL_META_BOTTOM_PAD_PORTRAIT_DP = 6f
    const val MINIMAL_DATE_TEXT_SIZE_SP = 13f
    const val MINIMAL_DATE_COLOR_ARGB = 0xB3FFFFFF.toInt()
    const val MINIMAL_DATE_TO_ICONS_GAP_DP = 6f
    const val MINIMAL_CLOCK_TO_TRACK_GAP_LANDSCAPE_DP = 20f
    const val MINIMAL_CLOCK_TO_TRACK_GAP_PORTRAIT_DP = 24f
    const val MINIMAL_TITLE_TEXT_SIZE_LANDSCAPE_SP = 18f
    const val MINIMAL_TITLE_TEXT_SIZE_PORTRAIT_SP = 17.5f
    const val MINIMAL_TITLE_COLOR_ARGB = 0xF5FFFFFF.toInt()
    const val MINIMAL_ARTIST_TEXT_SIZE_SP = 13f
    const val MINIMAL_ARTIST_COLOR_ARGB = 0xA6FFFFFF.toInt()
    const val MINIMAL_TITLE_TO_ARTIST_GAP_DP = 2f
    const val MINIMAL_TRACK_TO_RHYTHM_GAP_DP = 14f
    const val MINIMAL_TRACK_TO_PROGRESS_GAP_DP = 14f

    const val PROGRESS_BAR_HEIGHT_DP = 6f
    const val PROGRESS_TIME_TOP_GAP_DP = 6f
    const val PROGRESS_TIME_TEXT_SIZE_SP = 11f
    const val PROGRESS_TRACK_COLOR_ARGB = 0x3DFFFFFF
    const val PROGRESS_FILL_COLOR_ARGB = 0xE6FFFFFF.toInt()
    const val PROGRESS_TIME_COLOR_ARGB = 0xA6FFFFFF.toInt()
    const val RHYTHM_BAR_HEIGHT_DP = 22f
    const val RHYTHM_BAR_COLOR_TOP_ARGB = 0xF5FFFFFF.toInt()
    const val RHYTHM_BAR_COLOR_BOTTOM_ARGB = 0xB3FFFFFF.toInt()
    const val NOTIFICATION_ICON_SIZE_DP = 18f
    const val NOTIFICATION_ICON_GAP_DP = 8f
    const val MAX_VISIBLE_NOTIFICATION_ICONS = 5
    const val NEXT_SONG_PREVIEW_TOP_GAP_DP = 10f
    const val NEXT_SONG_PREVIEW_TEXT_SIZE_SP = 12f
    const val NEXT_SONG_PREVIEW_COLOR_ARGB = 0x73FFFFFF

    /** 横屏方案 B 顶/底分组最小安全间距与元数据折行阈值（dp），运行时与预览单一来源。 */
    const val MINIMAL_LANDSCAPE_MIN_GROUP_GAP_DP = 8f
    const val MINIMAL_LANDSCAPE_MIN_META_WIDTH_DP = 64f
    const val MINIMAL_LANDSCAPE_META_BELOW_GAP_DP = 4f
    const val MINIMAL_LANDSCAPE_CLOCK_MIN_SCALE = 0.72f
    const val MINIMAL_PORTRAIT_CLOCK_MIN_SCALE = 0.50f

    /** 兼容旧引用的间距别名（运行时与预览已统一走方案 B）。 */
    const val HEADER_TO_MINIMAL_GAP_DP = MINIMAL_CLOCK_TO_TRACK_GAP_LANDSCAPE_DP
    const val WIDGET_ROW_GAP_DP = MINIMAL_TRACK_TO_PROGRESS_GAP_DP

    /** 确认无词进入/退出极简显示的过渡时长（ms），采用对称 C² smootherStep。 */
    const val TRANSITION_DURATION_MS = 420L

    /** 过渡期歌词/小组件短距离错位位移（dp）。 */
    const val TRANSITION_DRIFT_DP = 10f

    /** 横屏极简无词态相对 rightPanel 的安全垂直边界（px）。 */
    data class LandscapeMinimalBounds(
        val topOffsetPx: Float,
        val bottomOffsetPx: Float,
    ) {
        val heightPx: Float get() = (bottomOffsetPx - topOffsetPx).coerceAtLeast(1f)
    }

    /**
     * 解析横屏极简无词布局在 rightPanel / minimalContainer 本地坐标中的垂直安全区：
     * - 静态封面（`fullHeightFraction = 0`）：严格对齐真实封面 `[coverTop, coverTop + coverSide]`；
     * - 动态满铺封面（`fullHeightFraction = 1`）：沿用有词安全区 `[rightPanelTop, rightPanelBottom]`。
     */
    fun resolveLandscapeMinimalSafeBounds(
        metrics: StandbyLayoutMetrics,
        fullHeightFraction: Float,
    ): LandscapeMinimalBounds {
        val fullT = fullHeightFraction.coerceIn(0f, 1f)
        val staticTop = metrics.coverTop
        val staticBottom = metrics.coverTop + metrics.coverSide
        val dynamicTop = metrics.rightPanelTop
        val dynamicBottom = metrics.rightPanelBottom
        val safeTop = StandbyAodPolicy.lerp(staticTop, dynamicTop, fullT) - metrics.rightPanelTop
        val safeBottom = StandbyAodPolicy.lerp(staticBottom, dynamicBottom, fullT) - metrics.rightPanelTop
        return LandscapeMinimalBounds(
            topOffsetPx = safeTop,
            bottomOffsetPx = safeBottom.coerceAtLeast(safeTop + 1f),
        )
    }

    /** 竖屏无词方案 A（左对齐极简）：封面到日期/时钟信息块的收紧间距（dp）。 */
    const val PORTRAIT_NO_LYRIC_COVER_TO_INFO_GAP_DP = 36f
    /** 竖屏无词方案 A：日期行与大时钟之间的间距（dp）。 */
    const val PORTRAIT_NO_LYRIC_DATE_TO_CLOCK_GAP_DP = 6f
    /** 竖屏无词方案 A：日期右侧通知图标与日期之间的水平间距（dp）。 */
    const val PORTRAIT_NO_LYRIC_DATE_TO_ICONS_GAP_DP = 10f
    /** 竖屏无词方案 A：整组垂直居中时上下至少保留的安全边距（dp）。 */
    const val PORTRAIT_NO_LYRIC_MIN_EDGE_DP = 24f

    /**
     * 竖屏无词方案 A 的封面与信息块几何（画布坐标）。
     * [weight] 为实际生效权重：有词↔无词过渡进度 × (1 - 动态封面进度)，动态全出血封面保持原样。
     */
    data class PortraitNoLyricPlanALayout(
        val weight: Float,
        val coverLeft: Float,
        val coverTop: Float,
        val coverWidth: Float,
        val coverHeight: Float,
        /** 信息块（日期行或大时钟）内容顶端。 */
        val infoTop: Float,
    )

    /**
     * 竖屏无词方案 A：
     * - 静态封面放大为与下方信息块（rightPanel 左右边）完全等宽的居中方形；
     * - 封面 + 间距 + 信息块整体在竖屏内垂直居中，上下留白均衡；空间不足时先压缩间距再等比缩小封面；
     * - 动态封面（fullHeightFraction → 1）逐渐回到原有顶部全出血布局。
     */
    fun resolvePortraitNoLyricPlanA(
        metrics: StandbyLayoutMetrics,
        canvasHeight: Float,
        density: Float,
        fullHeightFraction: Float,
        planFraction: Float,
        infoHeightPx: Float,
        cutoutTop: Float = 0f,
        cutoutBottom: Float = 0f,
    ): PortraitNoLyricPlanALayout? {
        if (!metrics.isPortraitLayout) return null
        val fullT = fullHeightFraction.coerceIn(0f, 1f)
        val weight = (planFraction.coerceIn(0f, 1f) * (1f - fullT)).coerceIn(0f, 1f)
        if (weight <= 0.0005f) return null
        val d = density.coerceAtLeast(0.01f)
        val safeH = canvasHeight.coerceAtLeast(1f)
        val contentWidth = (metrics.rightPanelRight - metrics.rightPanelLeft).coerceAtLeast(1f)
        val infoH = infoHeightPx.coerceAtLeast(0f)
        val minTop = maxOf(cutoutTop.coerceAtLeast(0f), PORTRAIT_NO_LYRIC_MIN_EDGE_DP * d)
        val minBottom = maxOf(cutoutBottom.coerceAtLeast(0f), PORTRAIT_NO_LYRIC_MIN_EDGE_DP * d)
        val available = (safeH - minTop - minBottom).coerceAtLeast(1f)
        var gap = PORTRAIT_NO_LYRIC_COVER_TO_INFO_GAP_DP * d
        var coverSide = contentWidth
        if (coverSide + gap + infoH > available) {
            gap = (available - coverSide - infoH).coerceIn(PORTRAIT_NO_LYRIC_COVER_TO_INFO_GAP_DP * d * 0.4f, gap)
        }
        if (coverSide + gap + infoH > available) {
            coverSide = (available - gap - infoH).coerceAtLeast(contentWidth * 0.5f).coerceAtMost(contentWidth)
        }
        val stackH = coverSide + gap + infoH
        var top = (safeH - stackH) / 2f
        if (top < minTop) top = minTop
        if (top + stackH > safeH - minBottom) top = (safeH - minBottom - stackH).coerceAtLeast(0f)
        val targetCoverLeft = metrics.rightPanelLeft + (contentWidth - coverSide) / 2f
        val targetCoverTop = top
        val targetInfoTop = top + coverSide + gap
        // 原布局中信息块在 rightPanel 内垂直居中。
        val baseInfoTop = metrics.rightPanelTop +
            ((metrics.rightPanelBottom - metrics.rightPanelTop) - infoH).coerceAtLeast(0f) / 2f
        return PortraitNoLyricPlanALayout(
            weight = weight,
            coverLeft = StandbyAodPolicy.lerp(metrics.coverLeft, targetCoverLeft, weight),
            coverTop = StandbyAodPolicy.lerp(metrics.coverTop, targetCoverTop, weight),
            coverWidth = StandbyAodPolicy.lerp(metrics.coverWidth, coverSide, weight),
            coverHeight = StandbyAodPolicy.lerp(metrics.coverSide, coverSide, weight),
            infoTop = StandbyAodPolicy.lerp(baseInfoTop, targetInfoTop, weight),
        )
    }

    /** 短进度保持圆形端帽、满进度严格不越界（运行时与预览共用）。 */
    fun resolveProgressFillWidthPx(
        trackWidthPx: Float,
        trackHeightPx: Float,
        fraction: Float?,
    ): Float {
        if (trackWidthPx <= 0f || trackHeightPx <= 0f || fraction == null || fraction <= 0f) return 0f
        val clamped = fraction.coerceIn(0f, 1f)
        return (trackWidthPx * clamped).coerceIn(trackHeightPx.coerceAtMost(trackWidthPx), trackWidthPx)
    }

    /** ARGB 线性插值，保证共享元素交接帧无色差跳变。 */
    fun interpolateColorArgb(startColor: Int, endColor: Int, fraction: Float): Int {
        val t = fraction.coerceIn(0f, 1f)
        val sA = (startColor ushr 24) and 0xFF
        val sR = (startColor ushr 16) and 0xFF
        val sG = (startColor ushr 8) and 0xFF
        val sB = startColor and 0xFF
        val eA = (endColor ushr 24) and 0xFF
        val eR = (endColor ushr 16) and 0xFF
        val eG = (endColor ushr 8) and 0xFF
        val eB = endColor and 0xFF
        val a = (sA + (eA - sA) * t).toInt().coerceIn(0, 255)
        val r = (sR + (eR - sR) * t).toInt().coerceIn(0, 255)
        val g = (sG + (eG - sG) * t).toInt().coerceIn(0, 255)
        val b = (sB + (eB - sB) * t).toInt().coerceIn(0, 255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    /** 方案 B 按横竖屏解析的布局参数（运行时与预览单一来源）。 */
    data class MinimalLayoutMetrics(
        val bigClockTextSizeSp: Float,
        val metaBottomPaddingDp: Float,
        val clockToTrackGapDp: Float,
        val titleTextSizeSp: Float,
    )

    fun resolveMinimalLayoutMetrics(isPortrait: Boolean): MinimalLayoutMetrics = MinimalLayoutMetrics(
        bigClockTextSizeSp = if (isPortrait) {
            MINIMAL_BIG_CLOCK_TEXT_SIZE_PORTRAIT_SP
        } else {
            MINIMAL_BIG_CLOCK_TEXT_SIZE_LANDSCAPE_SP
        },
        metaBottomPaddingDp = if (isPortrait) {
            MINIMAL_META_BOTTOM_PAD_PORTRAIT_DP
        } else {
            MINIMAL_META_BOTTOM_PAD_LANDSCAPE_DP
        },
        clockToTrackGapDp = if (isPortrait) {
            MINIMAL_CLOCK_TO_TRACK_GAP_PORTRAIT_DP
        } else {
            MINIMAL_CLOCK_TO_TRACK_GAP_LANDSCAPE_DP
        },
        titleTextSizeSp = if (isPortrait) {
            MINIMAL_TITLE_TEXT_SIZE_PORTRAIT_SP
        } else {
            MINIMAL_TITLE_TEXT_SIZE_LANDSCAPE_SP
        },
    )

    /**
     * 方案 B 有词 ↔ 无词双向连续过渡帧状态（progress: 0f = 有词稳态，1f = 方案 B 极简稳态）：
     * - 共享元素（时钟、日期、歌名、歌手）：全程单一可见绘制实例（无分段淡入淡出、无双影、无空档），
     *   `progress == 0f` 由正常顶栏绘制，`progress > 0f` 由变形层以 `alpha = 1f` 接管并以对称 C²
     *   `smootherStep` 平滑插值位置、缩放与颜色；
     * - 非共享元素（歌词、律动、进度条、通知图标、下一首预告）：仅它们错峰淡出/淡入避让。
     */
    data class TransitionFrame(
        val progress: Float,
        /** 0 → 1 对称 C² smootherStep 位置与缩放插值进度。 */
        val morphFactor: Float,
        /** 正常歌词顶栏共享元素透明度（`progress <= 0f` 为 `1f`，否则 `0f`，零双影）。 */
        val normalHeaderAlpha: Float,
        /** 正常歌词区透明度（[0, 0.36] 错峰淡出避让）。 */
        val lyricsAlpha: Float,
        val lyricsTranslationY: Float,
        /** 极简层大时钟透明度（`progress > 0f` 全程 `1f`，零消失空档）。 */
        val heroAlpha: Float,
        /** 极简层日期、歌名、歌手透明度（`progress > 0f` 全程 `1f`，零消失空档）。 */
        val heroSecondaryAlpha: Float,
        /** 非共享可选小组件与下一首预告透明度（[0.38, 1.0] 错峰淡入）。 */
        val extrasAlpha: Float,
        val extrasTranslationY: Float,
        // 兼容旧测试字段
        val headerTranslationY: Float = 0f,
        val minimalAlpha: Float = extrasAlpha,
        val minimalTranslationY: Float = extrasTranslationY,
    ) {
        // 曲目跨越整个面板，使用峰值速度更低的三次曲线，起止速度均为零。
        val trackFactor: Float get() = progress * progress * (3f - 2f * progress)
        val sharedElementOwnedByMinimal: Boolean get() = progress > 0f
    }

    fun evaluateTransitionFrame(
        progress: Float,
        headerHeightPx: Float = 0f,
        minimalExtrasHeightPx: Float = 0f,
        panelHeightPx: Float = 0f,
        density: Float = 1f,
    ): TransitionFrame {
        val p = progress.coerceIn(0f, 1f)
        val morphFactor = StandbyAodPolicy.smootherStep(p)
        val driftPx = TRANSITION_DRIFT_DP * density

        val ownsMinimal = p > 0f
        val normalHeaderAlpha = if (ownsMinimal) 0f else 1f
        val heroAlpha = if (ownsMinimal) 1f else 0f
        val heroSecondaryAlpha = if (ownsMinimal) 1f else 0f

        val lyricsOutT = (p / 0.36f).coerceIn(0f, 1f)
        val lyricsOutEased = StandbyAodPolicy.smootherStep(lyricsOutT)
        val lyricsAlpha = (1f - lyricsOutEased).coerceIn(0f, 1f)
        val groupHeight = (headerHeightPx + minimalExtrasHeightPx).coerceAtLeast(0f)
        val targetHeaderOffset = ((panelHeightPx - groupHeight) / 2f).coerceAtLeast(0f)
        val headerTy = targetHeaderOffset * morphFactor
        val lyricsTy = headerTy + driftPx * lyricsOutEased

        val extrasInT = ((p - 0.38f) / 0.62f).coerceIn(0f, 1f)
        val extrasInEased = StandbyAodPolicy.smootherStep(extrasInT)
        val extrasAlpha = extrasInEased.coerceIn(0f, 1f)
        val extrasTy = driftPx * (1f - extrasInEased)

        return TransitionFrame(
            progress = p,
            morphFactor = morphFactor,
            normalHeaderAlpha = normalHeaderAlpha,
            lyricsAlpha = lyricsAlpha,
            lyricsTranslationY = lyricsTy,
            heroAlpha = heroAlpha,
            heroSecondaryAlpha = heroSecondaryAlpha,
            extrasAlpha = extrasAlpha,
            extrasTranslationY = extrasTy,
            headerTranslationY = headerTy,
            minimalAlpha = extrasAlpha,
            minimalTranslationY = extrasTy,
        )
    }

    /** 律动采集在暂停后保留的收尾衰减时长（ms）。 */
    const val RHYTHM_PAUSE_SETTLE_MS = 350L

    fun sanitizeStyle(value: Int): Int = when (value) {
        RootConstants.STANDBY_NO_LYRIC_STYLE_MINIMAL,
        RootConstants.STANDBY_NO_LYRIC_STYLE_EXIT,
        -> value
        else -> RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_STYLE
    }

    fun sanitizeWidgets(flags: Int): Int = flags and ALL_WIDGET_FLAGS

    /**
     * 多选互斥逻辑：
     * - 选中「不展示」→ 清空全部其他项（返回 [RootConstants.STANDBY_NO_LYRIC_WIDGET_NONE]）；
     * - 选中/取消其他项 → 切换对应位，自动排除「不展示」；最后一项被取消时结果自然回到「不展示」。
     */
    fun toggleWidgetFlag(currentFlags: Int, toggledFlag: Int): Int {
        if (toggledFlag == RootConstants.STANDBY_NO_LYRIC_WIDGET_NONE) {
            return RootConstants.STANDBY_NO_LYRIC_WIDGET_NONE
        }
        val cleanCurrent = sanitizeWidgets(currentFlags)
        val cleanToggle = sanitizeWidgets(toggledFlag)
        if (cleanToggle == 0) return cleanCurrent
        return (cleanCurrent xor cleanToggle) and ALL_WIDGET_FLAGS
    }

    fun isWidgetNone(flags: Int): Boolean =
        sanitizeWidgets(flags) == RootConstants.STANDBY_NO_LYRIC_WIDGET_NONE

    fun hasAudioRhythm(flags: Int): Boolean =
        (sanitizeWidgets(flags) and RootConstants.STANDBY_NO_LYRIC_WIDGET_AUDIO_RHYTHM) != 0

    fun hasProgressBar(flags: Int): Boolean =
        (sanitizeWidgets(flags) and RootConstants.STANDBY_NO_LYRIC_WIDGET_PROGRESS_BAR) != 0

    fun hasNotificationIcons(flags: Int): Boolean =
        (sanitizeWidgets(flags) and RootConstants.STANDBY_NO_LYRIC_WIDGET_NOTIFICATION_ICONS) != 0

    /**
     * 区分纯音乐关键词命中与「歌词尚为空」。
     * 与 [IslandPureMusicPolicy.isPureMusic] 的关键差异：空列表不直接判为纯音乐，避免切歌加载时误触发。
     */
    fun matchesPureMusicKeywords(
        candidateLineTexts: List<String?>,
        normalizedKeywords: Set<String>,
    ): Boolean {
        if (normalizedKeywords.isEmpty()) return false
        val visible = candidateLineTexts.map(IslandPureMusicPolicy::normalize).filter { it.isNotEmpty() }
        if (visible.isEmpty() || visible.size > IslandPureMusicPolicy.MAX_PURE_MUSIC_LINES) return false
        return visible.any { line -> normalizedKeywords.any { it in line } }
    }

    /**
     * 判定全屏 Standby 当前曲目的无词状态。
     * 完全独立于旧开关「纯音乐隐藏占位歌词」（全屏模式下该开关已隐藏且不生效）。
     */
    /** 全屏 Standby 无正文时防止切歌加载期误闪入极简/误退出的安全等待门限（ms）。 */
    const val NO_LYRIC_SAFE_WAIT_MS = 3_000L

    fun evaluateNoLyricState(
        isTextMode: Boolean,
        hasActualLyrics: Boolean,
        pureMusicKeywordMatch: Boolean,
        finalUnavailable: Boolean,
        untimedMarkerWithoutBody: Boolean = false,
        hasPendingThirdPartyProbe: Boolean = false,
        noLyricWaitMs: Long = 0L,
        safeWaitMs: Long = NO_LYRIC_SAFE_WAIT_MS,
    ): StandbyNoLyricState = when {
        isTextMode -> StandbyNoLyricState.HAS_LYRICS
        pureMusicKeywordMatch -> StandbyNoLyricState.CONFIRMED_NO_LYRICS
        hasActualLyrics -> StandbyNoLyricState.HAS_LYRICS
        finalUnavailable -> StandbyNoLyricState.CONFIRMED_NO_LYRICS
        untimedMarkerWithoutBody && !hasPendingThirdPartyProbe ->
            StandbyNoLyricState.CONFIRMED_NO_LYRICS
        !hasPendingThirdPartyProbe && noLyricWaitMs >= safeWaitMs ->
            StandbyNoLyricState.CONFIRMED_NO_LYRICS
        else -> StandbyNoLyricState.LOADING_OR_PENDING
    }

    /** 构造「退出Standby」防重入键：同一曲目已自动退出后不重复进入。 */
    fun buildSuppressionKey(
        songVersion: Int,
        packageName: String?,
        title: String,
        artist: String,
    ): String = "$songVersion|${packageName.orEmpty().trim()}|${title.trim()}|${artist.trim()}"

    /** 构造标准化曲目身份键，用于在异步歌词/进度抵达前隔离上一首的预告与转场残留。 */
    fun buildTrackIdentityKey(
        packageName: String?,
        title: String?,
        artist: String?,
    ): String? {
        val cleanTitle = title?.trim()?.lowercase().orEmpty()
        if (cleanTitle.isEmpty()) return null
        val cleanPkg = packageName?.trim().orEmpty()
        val cleanArtist = artist?.trim()?.lowercase().orEmpty()
        return "$cleanPkg|$cleanTitle|$cleanArtist"
    }

    private const val POLLUTED_DURATION_TOLERANCE_MS = 5_000L

    /**
     * 判断当前歌词桥接的曲目信息是否与媒体元数据属于同一首歌。
     * - 两侧 `mediaId` 非空且相等时直接放行（不等时不直接拒绝，避免跨命名空间 ID 误杀）；
     * - 媒体标题缺失时不拦截（避免播放器短暂空元数据误杀有效歌词）；
     * - 复用 [MediaSessionMetadataSanitizer] 兼容车载/蓝牙歌词污染（`combinedExplains` 组合歌手串、
     *   已确认污染 + 干净歌手 + 时长容差 5s）与通知 `"歌手 - 专辑"` 副标题；
     * - 切歌旧歌词与同名不同歌手仍严格返回 `false`。
     */
    fun doesLyricMatchMediaTrack(
        mediaTitle: String?,
        mediaArtist: String?,
        lyricTitle: String?,
        lyricArtist: String?,
        mediaId: String? = null,
        lyricSongId: String? = null,
        mediaAlbum: String? = null,
        sessionPolluted: Boolean = false,
        mediaDurationMs: Long = -1L,
        lyricDurationMs: Long = -1L,
    ): Boolean {
        val mId = mediaId?.trim().orEmpty()
        val lId = lyricSongId?.trim().orEmpty()
        if (mId.isNotEmpty() && lId.isNotEmpty() && mId == lId) return true

        val mTitle = mediaTitle?.trim().orEmpty()
        if (mTitle.isEmpty()) return true
        val lTitle = lyricTitle?.trim().orEmpty()
        if (lTitle.isEmpty()) return false

        if (MediaSessionMetadataSanitizer.combinedExplains(mediaArtist, lTitle, lyricArtist)) {
            return true
        }

        if (sessionPolluted) {
            val mArtistNorm = MediaSessionMetadataSanitizer.normalizeForMatch(mediaArtist)
            val lArtistNorm = MediaSessionMetadataSanitizer.normalizeForMatch(lyricArtist)
            if (mArtistNorm.isNotEmpty() &&
                mArtistNorm == lArtistNorm &&
                mediaDurationMs > 0L &&
                lyricDurationMs > 0L &&
                abs(mediaDurationMs - lyricDurationMs) <= POLLUTED_DURATION_TOLERANCE_MS
            ) {
                return true
            }
        }

        if (mTitle.lowercase() != lTitle.lowercase()) return false

        val mArtist = mediaArtist?.trim()?.lowercase().orEmpty()
        val lArtist = lyricArtist?.trim()?.lowercase().orEmpty()
        if (mArtist.isNotEmpty() && lArtist.isNotEmpty() && mArtist != lArtist) {
            if (!mediaAlbum.isNullOrBlank() &&
                MediaSessionMetadataSanitizer.combinedExplains(mediaArtist, mediaAlbum, lyricArtist)
            ) {
                return true
            }
            return false
        }
        return true
    }

    fun progressFraction(positionMs: Long, durationMs: Long): Float? {
        if (durationMs <= 0L) return null
        return (positionMs.coerceAtLeast(0L).toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    }

    fun formatTimeMs(ms: Long): String {
        val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            "%d:%02d:%02d".format(hours, minutes, seconds)
        } else {
            "%d:%02d".format(minutes, seconds)
        }
    }
}
