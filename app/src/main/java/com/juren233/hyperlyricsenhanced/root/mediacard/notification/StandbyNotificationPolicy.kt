/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import com.juren233.hyperlyricsenhanced.common.RootConstants
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** SystemUI 通知提取后的纯 Kotlin 候选模型，供过滤、去重与展示载荷构造使用。 */
internal data class StandbyNotificationCandidate(
    val key: String,
    val packageName: String,
    val appName: String,
    val title: String,
    val text: String,
    val isMessagingStyle: Boolean = false,
    val hasAvatarIcon: Boolean = false,
    val hasMediaSession: Boolean = false,
    val isOngoing: Boolean = false,
    val isForegroundService: Boolean = false,
    val isGroupSummary: Boolean = false,
    val isOnlyAlertOnce: Boolean = false,
    val importance: Int = StandbyNotificationPolicy.IMPORTANCE_DEFAULT,
    val isAmbient: Boolean = false,
    val matchesInterruptionFilter: Boolean = true,
    val postTimeMs: Long = 0L,
)

/** 按当前通知模式清洗并剥离隐私后的最终展示载荷。 */
internal data class StandbyNotificationPayload(
    val mode: Int,
    val key: String,
    val packageName: String,
    val appName: String,
    val primaryTitle: String,
    val shortSubtitle: String,
    val metaText: String,
    val bodyText: String,
    val useCircularAvatar: Boolean,
    val hasAppBadge: Boolean,
    val supportsStageTwo: Boolean,
)

/** 通知动效三阶段枚举。 */
internal enum class StandbyNotificationPhase {
    IDLE,
    STAGE_ONE_ENTER,
    STAGE_ONE_HOLD,
    EXPANDING,
    STAGE_TWO_HOLD,
    EXITING,
}

/** 一次通知展示的时间轴边界（ms）。 */
internal data class StandbyNotificationTimeline(
    val supportsStageTwo: Boolean,
    val enterDurationMs: Long,
    val stageOneHoldDurationMs: Long,
    val expandStartMs: Long,
    val expandDurationMs: Long,
    val stageTwoHoldStartMs: Long,
    val stageTwoHoldDurationMs: Long,
    val exitStartMs: Long,
    val exitDurationMs: Long,
    val totalDurationMs: Long,
)

/** 横屏 Standby 画布下通知覆盖层的单一来源几何度量（px 或 dp，由调用方 density 决定）。 */
internal data class StandbyNotificationLayout(
    val stageOneIconSide: Float,
    val stageTwoIconSide: Float,
    val stageOneIconCenterX: Float,
    val stageOneIconCenterY: Float,
    val stageOneTextTop: Float,
    val stageOneTextWidth: Float,
    val stageTwoIconCenterX: Float,
    val stageTwoIconCenterY: Float,
    val stageTwoTextLeft: Float,
    val stageTwoTextWidth: Float,
    val stageOneTitleSizeSp: Float,
    val stageOneSubtitleSizeSp: Float,
    val stageTwoMetaSizeSp: Float,
    val stageTwoHeadlineSizeSp: Float,
    val stageTwoBodySizeSp: Float,
)

/** 单个时间点 `elapsedMs` 对应的完整 Standby 通知动画帧状态。 */
internal data class StandbyNotificationFrame(
    val active: Boolean,
    val phase: StandbyNotificationPhase,
    val blurFraction: Float,
    val blurRadiusDp: Float,
    val scrimAlpha: Float,
    val underlayScale: Float,
    val iconAlpha: Float,
    val iconCenterX: Float,
    val iconCenterY: Float,
    val iconScale: Float,
    val iconBlurRadiusDp: Float = 0f,
    val appBadgeScale: Float = 1f,
    val appBadgeAlpha: Float = 1f,
    val stageOneTextAlpha: Float,
    val stageOneTextTranslationY: Float,
    val stageOneTextScale: Float,
    val stageOneTextBlurRadiusDp: Float = 0f,
    val stageOneSubtitleAlpha: Float = stageOneTextAlpha,
    val stageOneSubtitleTranslationY: Float = stageOneTextTranslationY,
    val stageOneSubtitleScale: Float = stageOneTextScale,
    val stageTwoContentAlpha: Float,
    val stageTwoContentTranslationY: Float,
    val stageTwoContentScale: Float,
    val stageTwoContentBlurRadiusDp: Float = 0f,
    val stageTwoMetaAlpha: Float = stageTwoContentAlpha,
    val stageTwoMetaTranslationX: Float = 0f,
    val stageTwoMetaTranslationY: Float = stageTwoContentTranslationY,
    val stageTwoMetaScale: Float = stageTwoContentScale,
    val stageTwoHeadlineAlpha: Float = stageTwoContentAlpha,
    val stageTwoHeadlineTranslationX: Float = 0f,
    val stageTwoHeadlineTranslationY: Float = stageTwoContentTranslationY,
    val stageTwoHeadlineScale: Float = stageTwoContentScale,
    val stageTwoBodyAlpha: Float = stageTwoContentAlpha,
    val stageTwoBodyTranslationX: Float = 0f,
    val stageTwoBodyTranslationY: Float = stageTwoContentTranslationY,
    val stageTwoBodyScale: Float = stageTwoContentScale,
) {
    companion object {
        val INACTIVE = StandbyNotificationFrame(
            active = false,
            phase = StandbyNotificationPhase.IDLE,
            blurFraction = 0f,
            blurRadiusDp = 0f,
            scrimAlpha = 0f,
            underlayScale = 1f,
            iconAlpha = 0f,
            iconCenterX = 0f,
            iconCenterY = 0f,
            iconScale = 1f,
            iconBlurRadiusDp = 0f,
            appBadgeScale = 0f,
            appBadgeAlpha = 0f,
            stageOneTextAlpha = 0f,
            stageOneTextTranslationY = 0f,
            stageOneTextScale = 1f,
            stageOneTextBlurRadiusDp = 0f,
            stageOneSubtitleAlpha = 0f,
            stageOneSubtitleTranslationY = 0f,
            stageOneSubtitleScale = 1f,
            stageTwoContentAlpha = 0f,
            stageTwoContentTranslationY = 0f,
            stageTwoContentScale = 1f,
            stageTwoContentBlurRadiusDp = 0f,
            stageTwoMetaAlpha = 0f,
            stageTwoMetaTranslationX = 0f,
            stageTwoMetaTranslationY = 0f,
            stageTwoMetaScale = 1f,
            stageTwoHeadlineAlpha = 0f,
            stageTwoHeadlineTranslationX = 0f,
            stageTwoHeadlineTranslationY = 0f,
            stageTwoHeadlineScale = 1f,
            stageTwoBodyAlpha = 0f,
            stageTwoBodyTranslationX = 0f,
            stageTwoBodyTranslationY = 0f,
            stageTwoBodyScale = 1f,
        )
    }
}

/** 同 `(sbn.key, title, text)` 静默刷新 / 短窗口去重追踪器。 */
internal class StandbyNotificationDedupeTracker(
    private val dedupeWindowMs: Long = StandbyNotificationPolicy.DEDUPE_WINDOW_MS,
    private val maxEntries: Int = StandbyNotificationPolicy.MAX_DEDUPE_ENTRIES,
) {
    private data class Record(
        val title: String,
        val text: String,
        val shownAtUptimeMs: Long,
    )

    private val records = LinkedHashMap<String, Record>()

    @Synchronized
    fun shouldSuppress(candidate: StandbyNotificationCandidate, nowUptimeMs: Long): Boolean {
        val key = candidate.key.trim()
        if (key.isEmpty()) return false
        val previous = records[key] ?: return false
        val sameContent = previous.title == candidate.title.trim() &&
            previous.text == candidate.text.trim()
        if (!sameContent) return false
        if (candidate.isOnlyAlertOnce) return true
        val elapsed = nowUptimeMs - previous.shownAtUptimeMs
        return elapsed in 0L until dedupeWindowMs
    }

    @Synchronized
    fun recordShown(candidate: StandbyNotificationCandidate, nowUptimeMs: Long) {
        val key = candidate.key.trim()
        if (key.isEmpty()) return
        records.remove(key)
        records[key] = Record(
            title = candidate.title.trim(),
            text = candidate.text.trim(),
            shownAtUptimeMs = nowUptimeMs,
        )
        while (records.size > maxEntries) {
            val eldestKey = records.entries.firstOrNull()?.key ?: break
            records.remove(eldestKey)
        }
    }

    @Synchronized
    fun clear() {
        records.clear()
    }
}

/**
 * 全屏 Standby 通知提醒的单一来源策略：
 * - 模式清洗与严格白名单过滤（空集合 = 拦截所有应用）
 * - 隐私模式正文/头像剥离
 * - 三段式时间轴、阻尼物理弹簧曲线、移焦呼吸（Rack Focus）、全屏渐糊与共享元素坐标计算
 */
internal object StandbyNotificationPolicy {
    const val MODULE_PACKAGE_NAME = "com.juren233.hyperlyricsenhanced"
    const val IMPORTANCE_DEFAULT = 3
    const val DEDUPE_WINDOW_MS = 15_000L
    const val MAX_DEDUPE_ENTRIES = 64

    // ---- 背景毛玻璃与景深缩放 ----
    const val MAX_BLUR_RADIUS_DP = 30f
    const val BLUR_QUANTIZE_STEP_PX = 1f
    const val ENTER_BLUR_DURATION_MS = 760L
    const val STAGE_ONE_SCRIM_ALPHA = 0.42f
    const val STAGE_TWO_SCRIM_ALPHA = 0.58f
    const val UNDERLAY_MIN_SCALE = 0.935f

    // ---- 阶段一：Short Look 舒缓且灵动富弹性的物理弹簧跃出（带极柔微缓冲落定，告别发僵） ----
    const val ICON_ENTER_DELAY_MS = 65L
    const val ICON_Y_ENTER_DURATION_MS = 840L
    const val ICON_SCALE_ENTER_DELAY_MS = 40L
    const val ICON_SCALE_ENTER_DURATION_MS = 800L
    const val ICON_ALPHA_ENTER_WINDOW = 0.45f
    const val ICON_Y_SPRING_DAMPING = 0.58f
    const val ICON_Y_SPRING_OMEGA = 9.0f
    const val ICON_SCALE_SPRING_DAMPING = 0.56f
    const val ICON_SCALE_SPRING_OMEGA = 9.4f

    const val APP_BADGE_ENTER_DELAY_MS = 165L
    const val APP_BADGE_ENTER_DURATION_MS = 680L
    const val APP_BADGE_SPRING_DAMPING = 0.53f
    const val APP_BADGE_SPRING_OMEGA = 10.0f
    const val APP_BADGE_START_SCALE = 0.36f

    const val TEXT_ENTER_DELAY_MS = 170L
    const val TEXT_ENTER_DURATION_MS = 720L
    const val SUBTITLE_ENTER_DELAY_MS = 235L
    const val SUBTITLE_ENTER_DURATION_MS = 660L
    const val TEXT_SPRING_DAMPING = 0.65f
    const val TEXT_SPRING_OMEGA = 8.6f

    const val ENTER_DURATION_MS = 920L
    const val SINGLE_STAGE_HOLD_DURATION_MS = 2800L
    const val TWO_STAGE_SHORT_HOLD_DURATION_MS = 900L
    const val STAGE_ONE_START_OFFSET_Y_DP = 82f
    const val STAGE_ONE_START_SCALE = 0.50f
    const val STAGE_ONE_TEXT_START_OFFSET_Y_DP = 34f
    const val STAGE_ONE_TEXT_START_SCALE = 0.88f
    const val STAGE_ONE_SUBTITLE_START_OFFSET_Y_DP = 26f
    const val STAGE_ONE_SUBTITLE_START_SCALE = 0.92f
    const val STAGE_ONE_ICON_HEIGHT_FRACTION = 0.38f
    const val ICON_CORNER_FRACTION = 0.22f
    const val APP_BADGE_SIZE_FRACTION = 0.32f
    const val ICON_ELEVATION_DP = 14f
    const val APP_BADGE_ELEVATION_DP = 18f

    // ---- 前景移焦呼吸（Rack Focus） ----
    const val ICON_ENTER_RACK_FOCUS_MAX_DP = 6f
    const val ICON_ENTER_RACK_FOCUS_WINDOW = 0.45f
    const val TEXT_ENTER_RACK_FOCUS_MAX_DP = 4f
    const val TEXT_ENTER_RACK_FOCUS_WINDOW = 0.48f
    const val STAGE_ONE_EXIT_RACK_FOCUS_MAX_DP = 4f
    const val EXIT_ICON_BLUR_MAX_DP = 6f
    const val EXIT_TEXT_BLUR_MAX_DP = 5f

    // ---- 阶段二：Long Look 两拍编排（先让图标落位左侧，紧接顺次渐显详情，杜绝重叠也不拖沓） ----
    const val EXPAND_ICON_DURATION_MS = 520L
    const val STAGE_ONE_EXIT_DURATION_MS = 320L
    const val EXPAND_DURATION_MS = 840L
    const val STAGE_TWO_HOLD_DURATION_MS = 3800L
    const val STAGE_TWO_ICON_HEIGHT_FRACTION = 0.22f
    const val STAGE_TWO_LEFT_EXTRA_DP = 8f
    const val STAGE_TWO_ICON_TEXT_GAP_DP = 24f
    const val EXPAND_ICON_SPRING_DAMPING = 0.80f
    const val EXPAND_ICON_SPRING_OMEGA = 7.6f
    const val EXPAND_ICON_ARC_LIFT_DP = 4.5f
    const val STAGE_ONE_EXIT_DRIFT_Y_DP = -12f
    const val STAGE_ONE_EXIT_END_SCALE = 0.94f

    const val STAGE_TWO_LINE_SPRING_DAMPING = 0.78f
    const val STAGE_TWO_LINE_SPRING_OMEGA = 7.8f
    const val STAGE_TWO_LINE_START_OFFSET_X_DP = 12f
    const val STAGE_TWO_TEXT_START_OFFSET_Y_DP = 16f
    const val STAGE_TWO_LINE_START_SCALE = 0.95f
    const val STAGE_TWO_META_DELAY_MS = 400L
    const val STAGE_TWO_META_DURATION_MS = 340L
    const val STAGE_TWO_HEADLINE_DELAY_MS = 450L
    const val STAGE_TWO_HEADLINE_DURATION_MS = 340L
    const val STAGE_TWO_BODY_DELAY_MS = 500L
    const val STAGE_TWO_BODY_DURATION_MS = 340L

    // ---- 停留期极克制 C1 呼吸（sin² 包络，零位移抖动） ----
    const val HOLD_BREATH_SCALE_AMPLITUDE = 0.005f
    const val HOLD_BREATH_OFFSET_Y_DP = 0f

    // ---- 阶段三：两段错峰优雅退场（smootherStep 零初速度顿挫） ----
    const val EXIT_DURATION_MS = 920L
    const val EXIT_FG_END_FRACTION = 0.62f
    const val EXIT_BG_START_FRACTION = 0.22f
    const val EXIT_END_SCALE = 0.90f
    const val EXIT_END_OFFSET_Y_DP = 16f

    // ---- 排版字号与颜色 ----
    const val STAGE_ONE_TITLE_SIZE_SP = 26f
    const val STAGE_ONE_SUBTITLE_SIZE_SP = 16f
    const val STAGE_ONE_SUBTITLE_TOP_GAP_DP = 6f
    const val STAGE_TWO_META_SIZE_SP = 14f
    const val STAGE_TWO_HEADLINE_SIZE_SP = 24f
    const val STAGE_TWO_BODY_SIZE_SP = 24f
    const val STAGE_TWO_BODY_TOP_GAP_DP = 8f
    const val STAGE_TWO_BODY_MAX_LINES = 3
    const val STAGE_TWO_BODY_LINE_MULTIPLIER = 1.2f
    const val SAFE_VERTICAL_MARGIN_DP = 12f

    const val COLOR_TITLE_PRIMARY_ARGB = 0xFAFFFFFF.toInt()
    const val COLOR_BODY_SOFT_ARGB = 0xB8FFFFFF.toInt()
    const val COLOR_META_SECONDARY_ARGB = 0x8CFFFFFF.toInt()

    fun sanitizeMode(value: Int): Int = when (value) {
        RootConstants.STANDBY_NOTIFICATION_MODE_OFF,
        RootConstants.STANDBY_NOTIFICATION_MODE_ICON_AND_APP,
        RootConstants.STANDBY_NOTIFICATION_MODE_CONTENT -> value
        else -> RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_NOTIFICATION_MODE
    }

    fun isEnabled(mode: Int): Boolean =
        sanitizeMode(mode) != RootConstants.STANDBY_NOTIFICATION_MODE_OFF

    fun normalizeWhitelist(packages: Collection<String>?): Set<String> =
        packages.orEmpty()
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()

    /** 严格白名单：空集合拦截一切应用，只有明确勾选的包名才放行。 */
    fun isPackageWhitelisted(packageName: String?, whitelist: Set<String>): Boolean {
        if (whitelist.isEmpty()) return false
        val pkg = packageName?.trim().orEmpty()
        return pkg.isNotEmpty() && pkg in whitelist
    }

    fun evaluateSuppressionReason(
        mode: Int,
        whitelist: Set<String>,
        candidate: StandbyNotificationCandidate,
        dedupeTracker: StandbyNotificationDedupeTracker? = null,
        nowUptimeMs: Long = 0L,
        ownPackageName: String = MODULE_PACKAGE_NAME,
    ): String? {
        val safeMode = sanitizeMode(mode)
        if (safeMode == RootConstants.STANDBY_NOTIFICATION_MODE_OFF) return "mode_off"
        val pkg = candidate.packageName.trim()
        if (pkg.isEmpty() || pkg == ownPackageName) return "own_or_empty_package"
        if (!isPackageWhitelisted(pkg, whitelist)) return "not_whitelisted"
        if (candidate.hasMediaSession) return "media_session"
        if (candidate.isOngoing || candidate.isForegroundService) return "ongoing_or_fgs"
        if (candidate.isGroupSummary) return "group_summary"
        if (candidate.importance < IMPORTANCE_DEFAULT) return "low_importance"
        if (candidate.isAmbient || !candidate.matchesInterruptionFilter) return "ambient_or_dnd"
        val hasUsableText = when (safeMode) {
            RootConstants.STANDBY_NOTIFICATION_MODE_ICON_AND_APP ->
                candidate.appName.isNotBlank() || pkg.isNotBlank()
            else ->
                candidate.title.isNotBlank() || candidate.text.isNotBlank() || candidate.appName.isNotBlank()
        }
        if (!hasUsableText) return "blank_text"
        if (dedupeTracker != null && dedupeTracker.shouldSuppress(candidate, nowUptimeMs)) {
            return "deduped"
        }
        return null
    }

    fun shouldDisplay(
        mode: Int,
        whitelist: Set<String>,
        candidate: StandbyNotificationCandidate,
        dedupeTracker: StandbyNotificationDedupeTracker? = null,
        nowUptimeMs: Long = 0L,
        ownPackageName: String = MODULE_PACKAGE_NAME,
    ): Boolean = evaluateSuppressionReason(
        mode = mode,
        whitelist = whitelist,
        candidate = candidate,
        dedupeTracker = dedupeTracker,
        nowUptimeMs = nowUptimeMs,
        ownPackageName = ownPackageName,
    ) == null

    fun shouldEnterStageTwo(
        mode: Int,
        title: String,
        appName: String,
        body: String,
    ): Boolean {
        if (sanitizeMode(mode) != RootConstants.STANDBY_NOTIFICATION_MODE_CONTENT) return false
        val cleanBody = body.trim()
        if (cleanBody.isNotEmpty()) return true
        val cleanTitle = title.trim()
        val cleanApp = appName.trim()
        return cleanTitle.isNotEmpty() && cleanTitle != cleanApp
    }

    fun formatMetaLine(appName: String, locale: Locale): String {
        val cleanApp = appName.trim()
        val nowLabel = if (StandbyClockPolicy.isChineseLocale(locale)) "刚刚" else "now"
        return if (cleanApp.isEmpty()) nowLabel else "$cleanApp · $nowLabel"
    }

    /**
     * 构造与当前模式一致的展示载荷：
     * - `ICON_AND_APP` 隐私模式下直接丢弃标题、正文与联系人头像，彻底防止隐私泄漏。
     */
    fun buildPayload(
        mode: Int,
        candidate: StandbyNotificationCandidate,
        locale: Locale,
    ): StandbyNotificationPayload {
        val safeMode = sanitizeMode(mode)
        val safeAppName = candidate.appName.trim().ifEmpty { candidate.packageName.trim() }
        if (safeMode != RootConstants.STANDBY_NOTIFICATION_MODE_CONTENT) {
            return StandbyNotificationPayload(
                mode = safeMode,
                key = candidate.key,
                packageName = candidate.packageName.trim(),
                appName = safeAppName,
                primaryTitle = safeAppName,
                shortSubtitle = "",
                metaText = "",
                bodyText = "",
                useCircularAvatar = false,
                hasAppBadge = false,
                supportsStageTwo = false,
            )
        }
        val safeTitle = candidate.title.trim()
        val safeBody = candidate.text.trim()
        val primaryTitle = safeTitle.ifEmpty { safeAppName }
        val useCircularAvatar = candidate.hasAvatarIcon
        return StandbyNotificationPayload(
            mode = safeMode,
            key = candidate.key,
            packageName = candidate.packageName.trim(),
            appName = safeAppName,
            primaryTitle = primaryTitle,
            shortSubtitle = safeBody,
            metaText = formatMetaLine(safeAppName, locale),
            bodyText = safeBody,
            useCircularAvatar = useCircularAvatar,
            hasAppBadge = useCircularAvatar,
            supportsStageTwo = shouldEnterStageTwo(
                mode = safeMode,
                title = primaryTitle,
                appName = safeAppName,
                body = safeBody,
            ),
        )
    }

    /**
     * 仅在实际 Standby 画布为竖屏且通知模式为 `CONTENT` 时启用单阶段详情展示：
     * 独立于 `payload.supportsStageTwo`，避免短正文或纯标题通知漏掉统一的字号与排版规则。
     */
    fun usesPortraitSingleStageDetails(isPortrait: Boolean, mode: Int): Boolean =
        isPortrait && sanitizeMode(mode) == RootConstants.STANDBY_NOTIFICATION_MODE_CONTENT

    fun buildTimeline(
        supportsStageTwo: Boolean,
        portraitSingleStageDetails: Boolean = false,
    ): StandbyNotificationTimeline {
        if (portraitSingleStageDetails) {
            // 竖屏详情态不做二阶段缩移/切换，仅用一阶段停留；原有二阶段的通知保留其总阅读时长。
            val holdDurationMs = if (supportsStageTwo) {
                TWO_STAGE_SHORT_HOLD_DURATION_MS + EXPAND_DURATION_MS + STAGE_TWO_HOLD_DURATION_MS
            } else {
                SINGLE_STAGE_HOLD_DURATION_MS
            }
            val exitStart = ENTER_DURATION_MS + holdDurationMs
            return StandbyNotificationTimeline(
                supportsStageTwo = false,
                enterDurationMs = ENTER_DURATION_MS,
                stageOneHoldDurationMs = holdDurationMs,
                expandStartMs = exitStart,
                expandDurationMs = 0L,
                stageTwoHoldStartMs = exitStart,
                stageTwoHoldDurationMs = 0L,
                exitStartMs = exitStart,
                exitDurationMs = EXIT_DURATION_MS,
                totalDurationMs = exitStart + EXIT_DURATION_MS,
            )
        }
        return if (supportsStageTwo) {
            val expandStart = ENTER_DURATION_MS + TWO_STAGE_SHORT_HOLD_DURATION_MS
            val stageTwoStart = expandStart + EXPAND_DURATION_MS
            val exitStart = stageTwoStart + STAGE_TWO_HOLD_DURATION_MS
            StandbyNotificationTimeline(
                supportsStageTwo = true,
                enterDurationMs = ENTER_DURATION_MS,
                stageOneHoldDurationMs = TWO_STAGE_SHORT_HOLD_DURATION_MS,
                expandStartMs = expandStart,
                expandDurationMs = EXPAND_DURATION_MS,
                stageTwoHoldStartMs = stageTwoStart,
                stageTwoHoldDurationMs = STAGE_TWO_HOLD_DURATION_MS,
                exitStartMs = exitStart,
                exitDurationMs = EXIT_DURATION_MS,
                totalDurationMs = exitStart + EXIT_DURATION_MS,
            )
        } else {
            val exitStart = ENTER_DURATION_MS + SINGLE_STAGE_HOLD_DURATION_MS
            StandbyNotificationTimeline(
                supportsStageTwo = false,
                enterDurationMs = ENTER_DURATION_MS,
                stageOneHoldDurationMs = SINGLE_STAGE_HOLD_DURATION_MS,
                expandStartMs = exitStart,
                expandDurationMs = 0L,
                stageTwoHoldStartMs = exitStart,
                stageTwoHoldDurationMs = 0L,
                exitStartMs = exitStart,
                exitDurationMs = EXIT_DURATION_MS,
                totalDurationMs = exitStart + EXIT_DURATION_MS,
            )
        }
    }

    /**
     * 按真实测量后的文字高度将竖屏单阶段详情整体居中，并约束在上下挖孔安全区内，
     * 返回需同步叠加到头像与文字组的纵向偏移（单位与输入坐标一致）。
     */
    fun resolvePortraitSingleStageVerticalShift(
        canvasHeight: Float,
        stageOneIconCenterY: Float,
        stageOneIconSide: Float,
        stageOneTextTop: Float,
        measuredTextHeight: Float,
        cutoutTop: Float,
        cutoutBottom: Float,
        density: Float,
    ): Float {
        val safeH = canvasHeight.coerceAtLeast(1f)
        val safeDensity = density.coerceAtLeast(0.01f)
        val topClearance = max(
            SAFE_VERTICAL_MARGIN_DP * safeDensity,
            cutoutTop.coerceAtLeast(0f) + SAFE_VERTICAL_MARGIN_DP * safeDensity,
        )
        val bottomClearance = max(
            SAFE_VERTICAL_MARGIN_DP * safeDensity,
            cutoutBottom.coerceAtLeast(0f) + SAFE_VERTICAL_MARGIN_DP * safeDensity,
        )
        val safeTextH = measuredTextHeight.coerceAtLeast(0f)
        val stackTop = stageOneIconCenterY - stageOneIconSide / 2f
        val stackBottom = stageOneTextTop + safeTextH
        val stackHeight = (stackBottom - stackTop).coerceAtLeast(0f)
        val maxStackTop = (safeH - bottomClearance - stackHeight).coerceAtLeast(topClearance)
        val desiredTop = ((safeH - stackHeight) / 2f).coerceIn(topClearance, maxStackTop)
        return desiredTop - stackTop
    }

    private const val PORTRAIT_STAGE_TWO_ICON_WIDTH_FRACTION = 0.20f
    private const val PORTRAIT_STAGE_TWO_ICON_TEXT_GAP_DP = 16f

    fun resolveLayout(
        canvasWidth: Float,
        canvasHeight: Float,
        cutoutLeft: Float,
        cutoutRight: Float,
        density: Float,
        hasSubtitle: Boolean,
        cutoutTop: Float = 0f,
        cutoutBottom: Float = 0f,
        portraitSingleStageDetails: Boolean = false,
    ): StandbyNotificationLayout {
        val safeW = canvasWidth.coerceAtLeast(1f)
        val safeH = canvasHeight.coerceAtLeast(1f)
        val safeDensity = density.coerceAtLeast(0.01f)
        val isPortrait = safeH > safeW
        val useSingleStageDetails = isPortrait && portraitSingleStageDetails
        val shortSidePx = minOf(safeW, safeH)
        val shortSideDp = shortSidePx / safeDensity
        val heightScale = (shortSideDp / StandbyAodPolicy.REFERENCE_LANDSCAPE_HEIGHT_DP).coerceIn(0.85f, 1.35f)
        val standbyMetrics = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = safeW,
            canvasHeight = safeH,
            cutoutLeft = cutoutLeft,
            cutoutRight = cutoutRight,
            density = safeDensity,
            fullHeightFraction = 0f,
            coverAspectRatio = 1f,
            cutoutTop = cutoutTop,
            cutoutBottom = cutoutBottom,
        )

        val stageOneIconSide = (shortSidePx * STAGE_ONE_ICON_HEIGHT_FRACTION).coerceAtLeast(1f)
        val stageTwoIconSide = if (isPortrait) {
            (shortSidePx * PORTRAIT_STAGE_TWO_ICON_WIDTH_FRACTION).coerceAtLeast(1f)
        } else {
            (safeH * STAGE_TWO_ICON_HEIGHT_FRACTION).coerceAtLeast(1f)
        }
        val iconToTextGap = 16f * heightScale * safeDensity
        val estimatedTitleHeight = if (useSingleStageDetails) {
            STAGE_TWO_HEADLINE_SIZE_SP * 1.25f * heightScale * safeDensity
        } else {
            34f * heightScale * safeDensity
        }
        val estimatedSubtitleHeight = if (hasSubtitle) {
            if (useSingleStageDetails) {
                (STAGE_TWO_BODY_TOP_GAP_DP + STAGE_TWO_BODY_SIZE_SP * STAGE_TWO_BODY_LINE_MULTIPLIER * heightScale) * safeDensity
            } else {
                34f * heightScale * safeDensity
            }
        } else {
            0f
        }
        val stackHeight = stageOneIconSide + iconToTextGap + estimatedTitleHeight + estimatedSubtitleHeight
        val minTopClearance = if (isPortrait) {
            max(
                SAFE_VERTICAL_MARGIN_DP * safeDensity,
                cutoutTop.coerceAtLeast(0f) + SAFE_VERTICAL_MARGIN_DP * safeDensity,
            )
        } else {
            SAFE_VERTICAL_MARGIN_DP * safeDensity
        }
        val minBottomClearance = if (isPortrait) {
            max(
                SAFE_VERTICAL_MARGIN_DP * safeDensity,
                cutoutBottom.coerceAtLeast(0f) + SAFE_VERTICAL_MARGIN_DP * safeDensity,
            )
        } else {
            SAFE_VERTICAL_MARGIN_DP * safeDensity
        }
        val stackTop = if (useSingleStageDetails) {
            val maxStackTop = (safeH - minBottomClearance - stackHeight).coerceAtLeast(minTopClearance)
            ((safeH - stackHeight) / 2f).coerceIn(minTopClearance, maxStackTop)
        } else {
            ((safeH - stackHeight) / 2f).coerceAtLeast(minTopClearance)
        }

        val stageOneIconCenterX = safeW / 2f
        val stageOneIconCenterY = stackTop + stageOneIconSide / 2f
        val stageOneTextTop = stackTop + stageOneIconSide + iconToTextGap
        val stageOneLeftEdge = if (isPortrait) standbyMetrics.rightPanelLeft else standbyMetrics.coverLeft
        val stageOneTextWidth = (standbyMetrics.rightPanelRight - stageOneLeftEdge)
            .coerceAtLeast(safeW * 0.5f)

        val stageTwoIconLeft: Float
        val stageTwoIconCenterX: Float
        val stageTwoIconCenterY: Float
        val stageTwoTextLeft: Float
        val stageTwoTextWidth: Float
        if (isPortrait) {
            stageTwoIconLeft = standbyMetrics.rightPanelLeft
            stageTwoIconCenterX = stageTwoIconLeft + stageTwoIconSide / 2f
            stageTwoIconCenterY = (safeH / 2f).coerceAtLeast(
                minTopClearance + stageTwoIconSide / 2f,
            )
            stageTwoTextLeft = stageTwoIconLeft + stageTwoIconSide +
                PORTRAIT_STAGE_TWO_ICON_TEXT_GAP_DP * heightScale * safeDensity
            stageTwoTextWidth = (standbyMetrics.rightPanelRight - stageTwoTextLeft)
                .coerceAtLeast(safeW * 0.35f)
        } else {
            val safeCutoutLeftZone = max(
                cutoutLeft.coerceAtLeast(0f),
                StandbyAodPolicy.DEFAULT_CAMERA_ZONE_DP * safeDensity,
            )
            stageTwoIconLeft = safeCutoutLeftZone + STAGE_TWO_LEFT_EXTRA_DP * safeDensity
            stageTwoIconCenterX = stageTwoIconLeft + stageTwoIconSide / 2f
            stageTwoIconCenterY = safeH / 2f
            stageTwoTextLeft = stageTwoIconLeft + stageTwoIconSide +
                STAGE_TWO_ICON_TEXT_GAP_DP * heightScale * safeDensity
            stageTwoTextWidth = (standbyMetrics.rightPanelRight - stageTwoTextLeft)
                .coerceAtLeast(safeW * 0.25f)
        }

        val resolvedStageOneTitleSizeSp = if (useSingleStageDetails) {
            STAGE_TWO_HEADLINE_SIZE_SP * heightScale
        } else {
            STAGE_ONE_TITLE_SIZE_SP * heightScale
        }
        val resolvedStageOneSubtitleSizeSp = if (useSingleStageDetails) {
            STAGE_TWO_BODY_SIZE_SP * heightScale
        } else {
            STAGE_ONE_SUBTITLE_SIZE_SP * heightScale
        }

        return StandbyNotificationLayout(
            stageOneIconSide = stageOneIconSide,
            stageTwoIconSide = stageTwoIconSide,
            stageOneIconCenterX = stageOneIconCenterX,
            stageOneIconCenterY = stageOneIconCenterY,
            stageOneTextTop = stageOneTextTop,
            stageOneTextWidth = stageOneTextWidth,
            stageTwoIconCenterX = stageTwoIconCenterX,
            stageTwoIconCenterY = stageTwoIconCenterY,
            stageTwoTextLeft = stageTwoTextLeft,
            stageTwoTextWidth = stageTwoTextWidth,
            stageOneTitleSizeSp = resolvedStageOneTitleSizeSp,
            stageOneSubtitleSizeSp = resolvedStageOneSubtitleSizeSp,
            stageTwoMetaSizeSp = STAGE_TWO_META_SIZE_SP * heightScale,
            stageTwoHeadlineSizeSp = STAGE_TWO_HEADLINE_SIZE_SP * heightScale,
            stageTwoBodySizeSp = STAGE_TWO_BODY_SIZE_SP * heightScale,
        )
    }

    /** 量化模糊半径（默认 1px 步进），避免动画每帧重建过多的 `RenderEffect`。 */
    fun quantizeBlurRadiusPx(rawPx: Float, stepPx: Float = BLUR_QUANTIZE_STEP_PX): Float {
        if (rawPx <= 0.1f) return 0f
        val safeStep = stepPx.coerceAtLeast(0.5f)
        return (rawPx / safeStep).roundToInt() * safeStep
    }

    /**
     * 通用解析欠阻尼谐振物理弹簧函数，采用 Hermite 末端平滑修正：
     * 起点导数为 0、终点精确收敛至 1.0 且收尾零跳变。
     */
    fun dampedSpring(t: Float, dampingRatio: Float, naturalFrequency: Float): Float {
        val x = t.coerceIn(0f, 1f)
        if (x <= 0f) return 0f
        if (x >= 1f) return 1f
        val zeta = dampingRatio.coerceIn(0.05f, 0.99f)
        val omega = naturalFrequency.coerceAtLeast(0.1f)
        val sqrtTerm = sqrt(1f - zeta * zeta)
        val omegaD = omega * sqrtTerm
        fun raw(u: Float): Float {
            val decay = exp((-zeta * omega * u).toDouble()).toFloat()
            val angle = (omegaD * u).toDouble()
            return 1f - decay * (cos(angle).toFloat() + (zeta / sqrtTerm) * sin(angle).toFloat())
        }
        val endGap = 1f - raw(1f)
        return raw(x) + endGap * x * x * (3f - 2f * x)
    }

    /** 默认主图标缩放弹簧包装（`dampingRatio = 0.60f, omega = 11.4f`）。 */
    fun springBounceEase(t: Float): Float =
        dampedSpring(t, ICON_SCALE_SPRING_DAMPING, ICON_SCALE_SPRING_OMEGA)

    private data class StageTwoLineTransform(
        val alpha: Float,
        val translationX: Float,
        val translationY: Float,
        val scale: Float,
    )

    private fun evalStageTwoCascadeLine(
        expandElapsedMs: Float,
        delayMs: Long,
        durationMs: Long,
        safeDensity: Float,
    ): StageTwoLineTransform {
        val p = StandbyAodPolicy.phaseFraction(expandElapsedMs, delayMs, durationMs)
        if (p <= 0f) {
            return StageTwoLineTransform(
                alpha = 0f,
                translationX = STAGE_TWO_LINE_START_OFFSET_X_DP * safeDensity,
                translationY = STAGE_TWO_TEXT_START_OFFSET_Y_DP * safeDensity,
                scale = STAGE_TWO_LINE_START_SCALE,
            )
        }
        val spring = dampedSpring(p, STAGE_TWO_LINE_SPRING_DAMPING, STAGE_TWO_LINE_SPRING_OMEGA)
        val alpha = StandbyAodPolicy.smootherStep((p / 0.45f).coerceIn(0f, 1f))
        return StageTwoLineTransform(
            alpha = alpha,
            translationX = StandbyAodPolicy.lerp(STAGE_TWO_LINE_START_OFFSET_X_DP * safeDensity, 0f, spring),
            translationY = StandbyAodPolicy.lerp(STAGE_TWO_TEXT_START_OFFSET_Y_DP * safeDensity, 0f, spring),
            scale = StandbyAodPolicy.lerp(STAGE_TWO_LINE_START_SCALE, 1f, spring),
        )
    }

    fun evaluateFrame(
        elapsedMs: Float,
        timeline: StandbyNotificationTimeline,
        layout: StandbyNotificationLayout,
        density: Float,
        initialBlurFraction: Float = 0f,
        initialScrimAlpha: Float = 0f,
        initialUnderlayScale: Float = 1f,
    ): StandbyNotificationFrame {
        if (elapsedMs < 0f || elapsedMs >= timeline.totalDurationMs.toFloat()) {
            return StandbyNotificationFrame.INACTIVE
        }
        val safeDensity = density.coerceAtLeast(0.01f)
        val stageTwoTargetScale = (layout.stageTwoIconSide / layout.stageOneIconSide).coerceIn(0.1f, 1f)

        if (elapsedMs < timeline.enterDurationMs.toFloat()) {
            val blurEnterP = StandbyAodPolicy.smootherStep(
                StandbyAodPolicy.phaseFraction(elapsedMs, 0L, ENTER_BLUR_DURATION_MS),
            )
            val iconYP = StandbyAodPolicy.phaseFraction(elapsedMs, ICON_ENTER_DELAY_MS, ICON_Y_ENTER_DURATION_MS)
            val iconScaleP = StandbyAodPolicy.phaseFraction(
                elapsedMs,
                ICON_SCALE_ENTER_DELAY_MS,
                ICON_SCALE_ENTER_DURATION_MS,
            )
            val badgeP = StandbyAodPolicy.phaseFraction(
                elapsedMs,
                APP_BADGE_ENTER_DELAY_MS,
                APP_BADGE_ENTER_DURATION_MS,
            )
            val titleP = StandbyAodPolicy.phaseFraction(elapsedMs, TEXT_ENTER_DELAY_MS, TEXT_ENTER_DURATION_MS)
            val subtitleP = StandbyAodPolicy.phaseFraction(
                elapsedMs,
                SUBTITLE_ENTER_DELAY_MS,
                SUBTITLE_ENTER_DURATION_MS,
            )

            val iconYSpring = dampedSpring(iconYP, ICON_Y_SPRING_DAMPING, ICON_Y_SPRING_OMEGA)
            val iconScaleSpring = dampedSpring(iconScaleP, ICON_SCALE_SPRING_DAMPING, ICON_SCALE_SPRING_OMEGA)
            val iconAlpha = StandbyAodPolicy.smootherStep((iconScaleP / ICON_ALPHA_ENTER_WINDOW).coerceIn(0f, 1f))
            val iconFocusP = StandbyAodPolicy.smootherStep((iconScaleP / ICON_ENTER_RACK_FOCUS_WINDOW).coerceIn(0f, 1f))
            val iconBlurDp = ICON_ENTER_RACK_FOCUS_MAX_DP * (1f - iconFocusP)

            val badgeSpring = dampedSpring(badgeP, APP_BADGE_SPRING_DAMPING, APP_BADGE_SPRING_OMEGA)
            val badgeAlpha = StandbyAodPolicy.smootherStep((badgeP / 0.50f).coerceIn(0f, 1f))
            val badgeScale = StandbyAodPolicy.lerp(APP_BADGE_START_SCALE, 1f, badgeSpring)

            val titleSpring = dampedSpring(titleP, TEXT_SPRING_DAMPING, TEXT_SPRING_OMEGA)
            val titleAlpha = StandbyAodPolicy.smootherStep((titleP / 0.50f).coerceIn(0f, 1f))
            val textFocusP = StandbyAodPolicy.smootherStep((titleP / TEXT_ENTER_RACK_FOCUS_WINDOW).coerceIn(0f, 1f))
            val stageOneTextBlurDp = TEXT_ENTER_RACK_FOCUS_MAX_DP * (1f - textFocusP)

            val subtitleSpring = dampedSpring(subtitleP, TEXT_SPRING_DAMPING, TEXT_SPRING_OMEGA)
            val subtitleAlpha = StandbyAodPolicy.smootherStep((subtitleP / 0.50f).coerceIn(0f, 1f))

            val blurFraction = StandbyAodPolicy.lerp(initialBlurFraction.coerceIn(0f, 1f), 1f, blurEnterP)
            return StandbyNotificationFrame(
                active = true,
                phase = StandbyNotificationPhase.STAGE_ONE_ENTER,
                blurFraction = blurFraction,
                blurRadiusDp = MAX_BLUR_RADIUS_DP * blurFraction,
                scrimAlpha = StandbyAodPolicy.lerp(
                    initialScrimAlpha.coerceIn(0f, 1f),
                    STAGE_ONE_SCRIM_ALPHA,
                    blurEnterP,
                ),
                underlayScale = StandbyAodPolicy.lerp(
                    initialUnderlayScale.coerceIn(0.8f, 1f),
                    UNDERLAY_MIN_SCALE,
                    blurEnterP,
                ),
                iconAlpha = iconAlpha,
                iconCenterX = layout.stageOneIconCenterX,
                iconCenterY = layout.stageOneIconCenterY +
                    StandbyAodPolicy.lerp(STAGE_ONE_START_OFFSET_Y_DP * safeDensity, 0f, iconYSpring),
                iconScale = StandbyAodPolicy.lerp(STAGE_ONE_START_SCALE, 1f, iconScaleSpring),
                iconBlurRadiusDp = iconBlurDp,
                appBadgeScale = badgeScale,
                appBadgeAlpha = badgeAlpha,
                stageOneTextAlpha = titleAlpha,
                stageOneTextTranslationY = StandbyAodPolicy.lerp(
                    STAGE_ONE_TEXT_START_OFFSET_Y_DP * safeDensity,
                    0f,
                    titleSpring,
                ),
                stageOneTextScale = StandbyAodPolicy.lerp(STAGE_ONE_TEXT_START_SCALE, 1f, titleSpring),
                stageOneTextBlurRadiusDp = stageOneTextBlurDp,
                stageOneSubtitleAlpha = subtitleAlpha,
                stageOneSubtitleTranslationY = StandbyAodPolicy.lerp(
                    STAGE_ONE_SUBTITLE_START_OFFSET_Y_DP * safeDensity,
                    0f,
                    subtitleSpring,
                ),
                stageOneSubtitleScale = StandbyAodPolicy.lerp(
                    STAGE_ONE_SUBTITLE_START_SCALE,
                    1f,
                    subtitleSpring,
                ),
                stageTwoContentAlpha = 0f,
                stageTwoContentTranslationY = 0f,
                stageTwoContentScale = 1f,
                stageTwoContentBlurRadiusDp = 0f,
                stageTwoMetaAlpha = 0f,
                stageTwoMetaTranslationX = STAGE_TWO_LINE_START_OFFSET_X_DP * safeDensity,
                stageTwoMetaTranslationY = STAGE_TWO_TEXT_START_OFFSET_Y_DP * safeDensity,
                stageTwoMetaScale = STAGE_TWO_LINE_START_SCALE,
                stageTwoHeadlineAlpha = 0f,
                stageTwoHeadlineTranslationX = STAGE_TWO_LINE_START_OFFSET_X_DP * safeDensity,
                stageTwoHeadlineTranslationY = STAGE_TWO_TEXT_START_OFFSET_Y_DP * safeDensity,
                stageTwoHeadlineScale = STAGE_TWO_LINE_START_SCALE,
                stageTwoBodyAlpha = 0f,
                stageTwoBodyTranslationX = STAGE_TWO_LINE_START_OFFSET_X_DP * safeDensity,
                stageTwoBodyTranslationY = STAGE_TWO_TEXT_START_OFFSET_Y_DP * safeDensity,
                stageTwoBodyScale = STAGE_TWO_LINE_START_SCALE,
            )
        }

        if (elapsedMs < timeline.expandStartMs.toFloat()) {
            val holdFraction = StandbyAodPolicy.phaseFraction(
                elapsedMs,
                timeline.enterDurationMs,
                timeline.stageOneHoldDurationMs,
            )
            val holdSin = sin(PI.toFloat() * holdFraction)
            val envelope = holdSin * holdSin
            return StandbyNotificationFrame(
                active = true,
                phase = StandbyNotificationPhase.STAGE_ONE_HOLD,
                blurFraction = 1f,
                blurRadiusDp = MAX_BLUR_RADIUS_DP,
                scrimAlpha = STAGE_ONE_SCRIM_ALPHA,
                underlayScale = UNDERLAY_MIN_SCALE,
                iconAlpha = 1f,
                iconCenterX = layout.stageOneIconCenterX,
                iconCenterY = layout.stageOneIconCenterY - HOLD_BREATH_OFFSET_Y_DP * safeDensity * envelope,
                iconScale = 1f + HOLD_BREATH_SCALE_AMPLITUDE * envelope,
                iconBlurRadiusDp = 0f,
                appBadgeScale = 1f,
                appBadgeAlpha = 1f,
                stageOneTextAlpha = 1f,
                stageOneTextTranslationY = 0f,
                stageOneTextScale = 1f,
                stageOneTextBlurRadiusDp = 0f,
                stageOneSubtitleAlpha = 1f,
                stageOneSubtitleTranslationY = 0f,
                stageOneSubtitleScale = 1f,
                stageTwoContentAlpha = 0f,
                stageTwoContentTranslationY = 0f,
                stageTwoContentScale = 1f,
                stageTwoContentBlurRadiusDp = 0f,
                stageTwoMetaAlpha = 0f,
                stageTwoHeadlineAlpha = 0f,
                stageTwoBodyAlpha = 0f,
            )
        }

        if (timeline.supportsStageTwo && elapsedMs < timeline.stageTwoHoldStartMs.toFloat()) {
            val expandElapsedMs = elapsedMs - timeline.expandStartMs.toFloat()
            val expandP = StandbyAodPolicy.phaseFraction(elapsedMs, timeline.expandStartMs, timeline.expandDurationMs)
            val expandEase = StandbyAodPolicy.smootherStep(expandP)
            val iconMoveP = StandbyAodPolicy.phaseFraction(expandElapsedMs, 0L, EXPAND_ICON_DURATION_MS)
            val iconMoveSpring = dampedSpring(iconMoveP, EXPAND_ICON_SPRING_DAMPING, EXPAND_ICON_SPRING_OMEGA)
            val expandSin = sin(PI.toFloat() * iconMoveP)
            val arcLiftY = -EXPAND_ICON_ARC_LIFT_DP * safeDensity * (expandSin * expandSin)

            val outP = StandbyAodPolicy.phaseFraction(expandElapsedMs, 0L, STAGE_ONE_EXIT_DURATION_MS)
            val outEase = StandbyAodPolicy.smootherStep(outP)
            val stageOneAlpha = 1f - outEase
            val stageOneDriftY = StandbyAodPolicy.lerp(0f, STAGE_ONE_EXIT_DRIFT_Y_DP * safeDensity, outEase)
            val stageOneScale = StandbyAodPolicy.lerp(1f, STAGE_ONE_EXIT_END_SCALE, outEase)
            val stageOneBlurDp = STAGE_ONE_EXIT_RACK_FOCUS_MAX_DP * outEase

            val meta = evalStageTwoCascadeLine(
                expandElapsedMs = expandElapsedMs,
                delayMs = STAGE_TWO_META_DELAY_MS,
                durationMs = STAGE_TWO_META_DURATION_MS,
                safeDensity = safeDensity,
            )
            val headline = evalStageTwoCascadeLine(
                expandElapsedMs = expandElapsedMs,
                delayMs = STAGE_TWO_HEADLINE_DELAY_MS,
                durationMs = STAGE_TWO_HEADLINE_DURATION_MS,
                safeDensity = safeDensity,
            )
            val body = evalStageTwoCascadeLine(
                expandElapsedMs = expandElapsedMs,
                delayMs = STAGE_TWO_BODY_DELAY_MS,
                durationMs = STAGE_TWO_BODY_DURATION_MS,
                safeDensity = safeDensity,
            )
            val stageTwoMaxAlpha = maxOf(meta.alpha, headline.alpha, body.alpha)

            return StandbyNotificationFrame(
                active = true,
                phase = StandbyNotificationPhase.EXPANDING,
                blurFraction = 1f,
                blurRadiusDp = MAX_BLUR_RADIUS_DP,
                scrimAlpha = StandbyAodPolicy.lerp(STAGE_ONE_SCRIM_ALPHA, STAGE_TWO_SCRIM_ALPHA, expandEase),
                underlayScale = UNDERLAY_MIN_SCALE,
                iconAlpha = 1f,
                iconCenterX = StandbyAodPolicy.lerp(layout.stageOneIconCenterX, layout.stageTwoIconCenterX, iconMoveSpring),
                iconCenterY = StandbyAodPolicy.lerp(layout.stageOneIconCenterY, layout.stageTwoIconCenterY, iconMoveSpring) + arcLiftY,
                iconScale = StandbyAodPolicy.lerp(1f, stageTwoTargetScale, iconMoveSpring),
                iconBlurRadiusDp = 0f,
                appBadgeScale = 1f,
                appBadgeAlpha = 1f,
                stageOneTextAlpha = stageOneAlpha,
                stageOneTextTranslationY = stageOneDriftY,
                stageOneTextScale = stageOneScale,
                stageOneTextBlurRadiusDp = stageOneBlurDp,
                stageOneSubtitleAlpha = stageOneAlpha,
                stageOneSubtitleTranslationY = stageOneDriftY,
                stageOneSubtitleScale = stageOneScale,
                stageTwoContentAlpha = stageTwoMaxAlpha,
                stageTwoContentTranslationY = 0f,
                stageTwoContentScale = 1f,
                stageTwoContentBlurRadiusDp = 0f,
                stageTwoMetaAlpha = meta.alpha,
                stageTwoMetaTranslationX = meta.translationX,
                stageTwoMetaTranslationY = meta.translationY,
                stageTwoMetaScale = meta.scale,
                stageTwoHeadlineAlpha = headline.alpha,
                stageTwoHeadlineTranslationX = headline.translationX,
                stageTwoHeadlineTranslationY = headline.translationY,
                stageTwoHeadlineScale = headline.scale,
                stageTwoBodyAlpha = body.alpha,
                stageTwoBodyTranslationX = body.translationX,
                stageTwoBodyTranslationY = body.translationY,
                stageTwoBodyScale = body.scale,
            )
        }

        if (timeline.supportsStageTwo && elapsedMs < timeline.exitStartMs.toFloat()) {
            val holdFraction = StandbyAodPolicy.phaseFraction(
                elapsedMs,
                timeline.stageTwoHoldStartMs,
                timeline.stageTwoHoldDurationMs,
            )
            val holdSin = sin(PI.toFloat() * holdFraction)
            val envelope = holdSin * holdSin
            return StandbyNotificationFrame(
                active = true,
                phase = StandbyNotificationPhase.STAGE_TWO_HOLD,
                blurFraction = 1f,
                blurRadiusDp = MAX_BLUR_RADIUS_DP,
                scrimAlpha = STAGE_TWO_SCRIM_ALPHA,
                underlayScale = UNDERLAY_MIN_SCALE,
                iconAlpha = 1f,
                iconCenterX = layout.stageTwoIconCenterX,
                iconCenterY = layout.stageTwoIconCenterY - HOLD_BREATH_OFFSET_Y_DP * safeDensity * envelope,
                iconScale = stageTwoTargetScale * (1f + HOLD_BREATH_SCALE_AMPLITUDE * envelope),
                iconBlurRadiusDp = 0f,
                appBadgeScale = 1f,
                appBadgeAlpha = 1f,
                stageOneTextAlpha = 0f,
                stageOneTextTranslationY = 0f,
                stageOneTextScale = 1f,
                stageOneTextBlurRadiusDp = 0f,
                stageOneSubtitleAlpha = 0f,
                stageOneSubtitleTranslationY = 0f,
                stageOneSubtitleScale = 1f,
                stageTwoContentAlpha = 1f,
                stageTwoContentTranslationY = 0f,
                stageTwoContentScale = 1f,
                stageTwoContentBlurRadiusDp = 0f,
                stageTwoMetaAlpha = 1f,
                stageTwoHeadlineAlpha = 1f,
                stageTwoBodyAlpha = 1f,
            )
        }

        val exitP = StandbyAodPolicy.phaseFraction(elapsedMs, timeline.exitStartMs, timeline.exitDurationMs)
        val fgP = (exitP / EXIT_FG_END_FRACTION).coerceIn(0f, 1f)
        val fgEase = StandbyAodPolicy.smootherStep(fgP)
        val fgAlpha = 1f - fgEase
        val fgScale = StandbyAodPolicy.lerp(1f, EXIT_END_SCALE, fgEase)
        val fgOffsetY = StandbyAodPolicy.lerp(0f, EXIT_END_OFFSET_Y_DP * safeDensity, fgEase)
        val fgIconBlurDp = EXIT_ICON_BLUR_MAX_DP * fgEase
        val fgTextBlurDp = EXIT_TEXT_BLUR_MAX_DP * fgEase

        val bgP = ((exitP - EXIT_BG_START_FRACTION) / (1f - EXIT_BG_START_FRACTION)).coerceIn(0f, 1f)
        val bgEase = StandbyAodPolicy.smootherStep(bgP)
        val blurFraction = 1f - bgEase
        val startScrim = if (timeline.supportsStageTwo) STAGE_TWO_SCRIM_ALPHA else STAGE_ONE_SCRIM_ALPHA
        val baseIconScale = if (timeline.supportsStageTwo) stageTwoTargetScale else 1f
        val baseIconCenterX = if (timeline.supportsStageTwo) layout.stageTwoIconCenterX else layout.stageOneIconCenterX
        val baseIconCenterY = if (timeline.supportsStageTwo) layout.stageTwoIconCenterY else layout.stageOneIconCenterY

        return StandbyNotificationFrame(
            active = true,
            phase = StandbyNotificationPhase.EXITING,
            blurFraction = blurFraction,
            blurRadiusDp = MAX_BLUR_RADIUS_DP * blurFraction,
            scrimAlpha = StandbyAodPolicy.lerp(startScrim, 0f, bgEase),
            underlayScale = StandbyAodPolicy.lerp(UNDERLAY_MIN_SCALE, 1f, bgEase),
            iconAlpha = fgAlpha,
            iconCenterX = baseIconCenterX,
            iconCenterY = baseIconCenterY + fgOffsetY,
            iconScale = baseIconScale * fgScale,
            iconBlurRadiusDp = fgIconBlurDp,
            appBadgeScale = 1f,
            appBadgeAlpha = 1f,
            stageOneTextAlpha = if (timeline.supportsStageTwo) 0f else fgAlpha,
            stageOneTextTranslationY = if (timeline.supportsStageTwo) 0f else fgOffsetY,
            stageOneTextScale = fgScale,
            stageOneTextBlurRadiusDp = if (timeline.supportsStageTwo) 0f else fgTextBlurDp,
            stageOneSubtitleAlpha = if (timeline.supportsStageTwo) 0f else fgAlpha,
            stageOneSubtitleTranslationY = if (timeline.supportsStageTwo) 0f else fgOffsetY,
            stageOneSubtitleScale = fgScale,
            stageTwoContentAlpha = if (timeline.supportsStageTwo) fgAlpha else 0f,
            stageTwoContentTranslationY = if (timeline.supportsStageTwo) fgOffsetY else 0f,
            stageTwoContentScale = fgScale,
            stageTwoContentBlurRadiusDp = if (timeline.supportsStageTwo) fgTextBlurDp else 0f,
            stageTwoMetaAlpha = 1f,
            stageTwoHeadlineAlpha = 1f,
            stageTwoBodyAlpha = 1f,
        )
    }

    /**
     * 用户在阶段一、展开中途或阶段二点击通知提醒时，从当前精确帧 [fromFrame] 无缝切入原生退场曲线：
     * 复用 [EXIT_FG_END_FRACTION]、[EXIT_BG_START_FRACTION]、[EXIT_END_SCALE]、[EXIT_END_OFFSET_Y_DP]
     * 与 `smootherStep`，确保任意时刻打断均零跳变。
     */
    fun evaluateEarlyExitFrame(
        fromFrame: StandbyNotificationFrame,
        exitProgress: Float,
        density: Float,
    ): StandbyNotificationFrame {
        val safeDensity = density.coerceAtLeast(1f)
        val exitP = exitProgress.coerceIn(0f, 1f)
        val fgP = (exitP / EXIT_FG_END_FRACTION).coerceIn(0f, 1f)
        val fgEase = StandbyAodPolicy.smootherStep(fgP)
        val fgAlphaFactor = 1f - fgEase
        val fgScaleFactor = StandbyAodPolicy.lerp(1f, EXIT_END_SCALE, fgEase)
        val fgOffsetY = StandbyAodPolicy.lerp(0f, EXIT_END_OFFSET_Y_DP * safeDensity, fgEase)
        val fgIconBlurDp = EXIT_ICON_BLUR_MAX_DP * fgEase
        val fgTextBlurDp = EXIT_TEXT_BLUR_MAX_DP * fgEase

        val bgP = ((exitP - EXIT_BG_START_FRACTION) / (1f - EXIT_BG_START_FRACTION)).coerceIn(0f, 1f)
        val bgEase = StandbyAodPolicy.smootherStep(bgP)
        val bgFactor = 1f - bgEase
        val blurFraction = fromFrame.blurFraction * bgFactor

        return fromFrame.copy(
            active = true,
            phase = StandbyNotificationPhase.EXITING,
            blurFraction = blurFraction,
            blurRadiusDp = fromFrame.blurRadiusDp * bgFactor,
            scrimAlpha = fromFrame.scrimAlpha * bgFactor,
            underlayScale = StandbyAodPolicy.lerp(fromFrame.underlayScale, 1f, bgEase),
            iconAlpha = fromFrame.iconAlpha * fgAlphaFactor,
            iconCenterY = fromFrame.iconCenterY + fgOffsetY,
            iconScale = fromFrame.iconScale * fgScaleFactor,
            iconBlurRadiusDp = max(fromFrame.iconBlurRadiusDp, fgIconBlurDp),
            stageOneTextAlpha = fromFrame.stageOneTextAlpha * fgAlphaFactor,
            stageOneTextTranslationY = fromFrame.stageOneTextTranslationY + fgOffsetY,
            stageOneTextScale = fromFrame.stageOneTextScale * fgScaleFactor,
            stageOneTextBlurRadiusDp = max(fromFrame.stageOneTextBlurRadiusDp, fgTextBlurDp),
            stageOneSubtitleAlpha = fromFrame.stageOneSubtitleAlpha * fgAlphaFactor,
            stageOneSubtitleTranslationY = fromFrame.stageOneSubtitleTranslationY + fgOffsetY,
            stageOneSubtitleScale = fromFrame.stageOneSubtitleScale * fgScaleFactor,
            stageTwoContentAlpha = fromFrame.stageTwoContentAlpha * fgAlphaFactor,
            stageTwoContentTranslationY = fromFrame.stageTwoContentTranslationY + fgOffsetY,
            stageTwoContentScale = fromFrame.stageTwoContentScale * fgScaleFactor,
            stageTwoContentBlurRadiusDp = max(fromFrame.stageTwoContentBlurRadiusDp, fgTextBlurDp),
        )
    }
}
