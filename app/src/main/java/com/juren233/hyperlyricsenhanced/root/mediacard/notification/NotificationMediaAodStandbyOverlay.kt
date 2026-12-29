/* Copyright 2026 juren233 */
@file:Suppress("PrivateApi")

package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.AnimatedVectorDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.VectorDrawable
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.format.DateFormat
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.OrientationEventListener
import android.view.RoundedCorner
import android.view.TextureView
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.OverScroller
import android.widget.TextView
import java.util.Locale
import java.util.TimeZone
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.coroutines.ModuleThreads
import com.juren233.hyperlyricsenhanced.common.lyric.AppleLyricsBlurPolicy
import com.juren233.hyperlyricsenhanced.common.lyric.LyricDisplayTextPolicy
import com.juren233.hyperlyricsenhanced.common.lyric.LyricMetadataKeys
import com.juren233.hyperlyricsenhanced.common.media.MediaMetadataHelper
import com.juren233.hyperlyricsenhanced.common.media.StandbyAnimatedArtwork
import com.juren233.hyperlyricsenhanced.common.media.StandbyAnimatedArtworkCache
import com.juren233.hyperlyricsenhanced.lyric.model.interfaces.IRichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.view.SongPreprocessor
import com.juren233.hyperlyricsenhanced.lyric.view.line.InterludeDotsAnchor
import com.juren233.hyperlyricsenhanced.lyric.view.line.InterludeDotsFrame
import com.juren233.hyperlyricsenhanced.lyric.view.line.drawInterludeDots
import com.juren233.hyperlyricsenhanced.lyric.view.line.interludeDotsWidth
import com.juren233.hyperlyricsenhanced.lyric.view.line.resolveInterludeDotsAnchor
import com.juren233.hyperlyricsenhanced.lyric.view.line.resolveInterludeDotsAnchorX
import com.juren233.hyperlyricsenhanced.lyric.view.line.resolveInterludeDotsStartX
import com.juren233.hyperlyricsenhanced.online.utils.ChineseUtils
import com.juren233.hyperlyricsenhanced.root.LyriconDataBridge
import com.juren233.hyperlyricsenhanced.root.island.IslandRuntimePreferenceReader
import com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaFlowArtwork
import com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaFlowBackgroundView
import com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaFlowTimeline
import com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaFlowTone
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicInteger
import java.util.Collections
import java.util.IdentityHashMap
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal data class StandbyLineIdentity(
    val main: String,
    val translation: String,
    val backing: String,
    val backingTranslation: String,
    val overlappingMain: String,
    val overlappingTranslation: String,
    val overlappingBacking: String,
    val overlappingBackingTranslation: String,
    val next: String,
    val isInterlude: Boolean,
    val isNextSongPreview: Boolean,
)

internal fun standbyIdentityOf(prepared: StandbyPreparedLine): StandbyLineIdentity {
    prepared.cachedIdentity?.let { return it }
    return StandbyLineIdentity(
        main = prepared.content.main,
        translation = prepared.content.translation,
        backing = prepared.content.backing,
        backingTranslation = prepared.content.backingTranslation,
        overlappingMain = prepared.content.overlappingMain,
        overlappingTranslation = prepared.content.overlappingTranslation,
        overlappingBacking = prepared.content.overlappingBacking,
        overlappingBackingTranslation = prepared.content.overlappingBackingTranslation,
        next = prepared.content.next,
        isInterlude = prepared.isInterlude,
        isNextSongPreview = prepared.isNextSongPreview,
    ).also { prepared.cachedIdentity = it }
}

internal data class StandbyPreparedLine(
    val sourceLine: IRichLyricLine?,
    val content: AodLyricContent,
    val isInterlude: Boolean,
    val isNextSongPreview: Boolean,
) {
    /** 缓存行签名，避免切句刷新时为整首每行重复构造 StandbyLineIdentity。 */
    var cachedIdentity: StandbyLineIdentity? = null
}

private data class StandbySeekLineKey(
    val identity: StandbyLineIdentity,
    val beginMs: Long,
    val endMs: Long,
)

private fun seekLineKeyOf(prepared: StandbyPreparedLine): StandbySeekLineKey =
    StandbySeekLineKey(
        identity = standbyIdentityOf(prepared),
        beginMs = prepared.sourceLine?.begin ?: Long.MIN_VALUE,
        endMs = prepared.sourceLine?.end ?: Long.MIN_VALUE,
    )

internal class StandbyOverlay(
    val root: StandbyRootView,
    val hostContainer: ViewGroup,
    val flowBackground: MediaFlowBackgroundView,
    val coverCard: View,
    val coverUnderlayView: ImageView,
    val coverImageView: ImageView,
    val coverTextureView: TextureView? = null,
    val staticCoverContainer: View = coverImageView,
    private val contentRowView: StandbyContentRow? = null,
    val contentUnderlayLayer: FrameLayout,
    val rightPanel: View,
    val titleRow: View,
    val artistRow: View,
    val titleView: TextView,
    val artistView: TextView,
    val clockTimeView: TextView,
    val clockExtraView: TextView,
    val lyricsViewport: StandbyLyricsViewport,
    val lyricsColumn: StandbyLyricsColumn,
    val drawWakeLock: PowerManager.WakeLock,
    val minimalContainer: LinearLayout? = null,
    val minimalClockRow: LinearLayout? = null,
    val minimalClockTimeView: TextView? = null,
    val minimalClockMetaColumn: LinearLayout? = null,
    val minimalDateView: TextView? = null,
    val minimalTrackRow: LinearLayout? = null,
    val minimalTitleView: TextView? = null,
    val minimalArtistView: TextView? = null,
    val minimalRhythmView: StandbyMinimalRhythmView? = null,
    val minimalProgressView: StandbyMinimalProgressView? = null,
    val minimalNotificationIconsView: StandbyMinimalNotificationIconsView? = null,
    val minimalNextSongView: TextView? = null,
    val lifetime: AodOverlayLifetime = AodOverlayLifetime(),
    private val mainHandler: Handler = Handler(Looper.getMainLooper()),
) {
    private val density = root.resources.displayMetrics.density
    private val blurController = StandbyBlurController()
    private val hdrHeadroomChangedCallback: () -> Unit = {
        if (!released && !isExiting && hdrDisplayStateAllowed && lifetime.allowsUpdates) {
            refreshHighlightHdrState()
        }
    }
    internal var hdrWindowController = StandbyHdrWindowController().also {
        it.onHeadroomChanged = hdrHeadroomChangedCallback
    }
        set(value) {
            if (field === value) return
            field.onHeadroomChanged = null
            field.release()
            field = value
            value.onHeadroomChanged = hdrHeadroomChangedCallback
        }
    private var hdrDisplayStateAllowed: Boolean = false
    private var hdrOverlayDirty: Boolean = false
    private var lastWordSyncPlaying: Boolean = false
    private var appliedTimelineHasWordSync: Boolean = false
    private var appliedTimelineWordSyncVersion: Int = -1
    private var appliedTimelineWordSyncSongVersion: Int = -1
    private var hdrReleaseGraceDeadlineUptimeMs: Long = 0L
    private var hdrReleaseGraceScheduled: Boolean = false
    private var hdrHeadroomRecheckStep: Int = 0
    private var hdrHeadroomRecheckScheduled: Boolean = false
    private val hdrReleaseGraceRunnable = Runnable {
        hdrReleaseGraceScheduled = false
        if (!released && !isExiting && lifetime.allowsUpdates) {
            refreshHighlightHdrState()
        }
    }
    private val hdrHeadroomRecheckRunnable = Runnable {
        hdrHeadroomRecheckScheduled = false
        if (!released && !isExiting && hdrDisplayStateAllowed && lifetime.allowsUpdates) {
            refreshHighlightHdrState()
        }
    }
    private val animatedCoverPlayer: StandbyAnimatedCoverPlayer? = coverTextureView?.let { textureView ->
        StandbyAnimatedCoverPlayer(
            context = root.context.applicationContext ?: root.context,
            textureView = textureView,
            staticCoverContainer = staticCoverContainer,
            mainHandler = mainHandler,
        )
    }
    private val itemViews = ArrayList<StandbyLyricItemView>()

    private var fullHeightCoverActive: Boolean = false
    private var fullHeightCoverFraction: Float = 0f
    private var fullHeightStyleTargetFraction: Float = 0f
    private var fullHeightStyleFromMetrics: StandbyLayoutMetrics? = null
    private var hasBoundCoverStyle: Boolean = false
    private var fullHeightStyleAnimator: ValueAnimator? = null
    private var portraitGeometryAnimator: ValueAnimator? = null
    private var portraitGeometryTargetAspectRatio: Float = 1f
    private var portraitGeometryTargetIsAnimated: Boolean? = null
    private var currentDisplayedLayoutMetrics: StandbyLayoutMetrics? = null
    private var lastBindTitle: String = ""
    private var lastBindArtist: String = ""
    private var lastBindPackageName: String? = null
    private var lastBindTrackKey: String? = null
    private var lastBindAnimatedCoverMode: Int =
        RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_ANIMATED_COVER
    private var appliedOrientationMode: Int =
        RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_ORIENTATION
    private var orientationEventListener: OrientationEventListener? = null
    private var orientationListenerEnabled: Boolean = false
    internal val isOrientationListenerEnabledForTest: Boolean
        get() = orientationListenerEnabled
    private var animatedArtworkCacheListenerRegistered: Boolean = false
    private val animatedArtworkCacheListener: () -> Unit = {
        mainHandler.post { refreshAnimatedArtworkFromCache() }
    }

    private var appliedLinesSignature: List<StandbyLineIdentity> = emptyList()
    private var appliedPreparedLines: List<StandbyPreparedLine> = emptyList()
    private var appliedStyle: AodTextStyleConfig? = null
    private var appliedSimplify: Boolean = false
    private var appliedRemoveSpaces: Boolean = false
    private var appliedTimelineVersion: Int = -1
    private var appliedSongVersion: Int = -1
    private var appliedCurrentIndex: Int = -1
    private var lastAppliedBlurRange: IntRange = IntRange.EMPTY
    private var lastAppliedBlurActiveIndex: Int = Int.MIN_VALUE
    private var lastAppliedBlurMode: Int = -1
    private val blurBleedYPx: Float = StandbyAodPolicy.LYRIC_BLUR_BLEED_Y_DP * density
    private val blurPrefetchYPx: Float = StandbyAodPolicy.BLUR_VIEWPORT_PREFETCH_DP * density
    private var appliedPlaying: Boolean = false
    private var minimalModeActive: Boolean = false
    private var appliedUntimedLyrics: Boolean = false
    private var untimedLyricsScrollY: Float = 0f
    private var timedReviewActive: Boolean = false
    private var timedReviewScrollY: Float = 0f
    private val timedReviewExitRunnable = Runnable { exitTimedLyricsReview(animate = true) }
    private var pendingSeekFromIndex: Int = -1
    private var pendingSeekTargetIndex: Int = -1
    private var pendingSeekFromKey: StandbySeekLineKey? = null
    private var pendingSeekTargetKey: StandbySeekLineKey? = null
    private var pendingSeekUntilUptimeMs: Long = 0L
    private var trackSwipeOffsetX: Float = 0f
    private var trackSwipeReboundAnimator: ValueAnimator? = null
    private var trackPressScaleAnimator: ValueAnimator? = null
    private var currentTrackPressScale: Float = 1f
    private val lyricsOverScroller = OverScroller(root.context)
    private var lyricsFlingRunning: Boolean = false
    private val minimumFlingVelocityPx: Int = ViewConfiguration.get(root.context).scaledMinimumFlingVelocity
    private val lyricsFlingFrameRunnable = object : Runnable {
        override fun run() {
            if (!lyricsFlingRunning || released || isExiting || minimalModeActive ||
                isTopOverlayBlocking() || !root.manualTouchExitEnabled
            ) {
                stopLyricsFling()
                return
            }
            val hasMore = lyricsOverScroller.computeScrollOffset()
            setActiveScrollY(lyricsOverScroller.currY.toFloat())
            if (hasMore && !lyricsOverScroller.isFinished) {
                lyricsViewport.postOnAnimation(this)
            } else {
                lyricsFlingRunning = false
                val (minY, maxY) = computeActiveScrollRange()
                val clamped = currentActiveScrollY().coerceIn(minY, maxY)
                if (abs(clamped - currentActiveScrollY()) > 0.01f) {
                    setActiveScrollY(clamped)
                }
                scheduleTimedReviewAutoExitIfActive()
            }
        }
    }
    private var onSeekRequestedCallback: ((Long) -> Unit)? = null
    private var onSkipToNextRequestedCallback: (() -> Unit)? = null
    private var onSkipToPreviousRequestedCallback: (() -> Unit)? = null
    private var onTogglePlayPauseRequestedCallback: (() -> Unit)? = null
    internal val isUntimedLyricsActiveForTest: Boolean get() = appliedUntimedLyrics
    internal val untimedLyricsScrollYForTest: Float get() = untimedLyricsScrollY
    internal val isTimedLyricsReviewActiveForTest: Boolean get() = timedReviewActive
    internal val timedReviewScrollYForTest: Float get() = timedReviewScrollY
    internal val appliedCurrentIndexForTest: Int get() = appliedCurrentIndex
    internal val trackSwipeOffsetXForTest: Float get() = trackSwipeOffsetX
    internal val trackPressScaleForTest: Float get() = currentTrackPressScale
    internal val isLyricsFlingActiveForTest: Boolean get() = lyricsFlingRunning
    internal val minimalExtrasTransitionYForTest: Float get() = minimalExtrasTransitionY
    internal val songShiftYForTest: Float get() = songShiftY
    /** 进退场变形写入 rightPanel 的面板透明度/缩放/位移，同步施加到无词极简层 minimalContainer。 */
    private var morphPanelAlpha: Float = 1f
    private var morphPanelScale: Float = 1f
    private var morphPanelTranslationY: Float = 0f
    /** 无词极简层自身的基础透明度（由有词↔无词过渡决定：0 或 1），最终透明度再乘以 morphPanelAlpha。 */
    private var minimalContainerBaseAlpha: Float = 1f
    private var hasAppliedMinimalMode: Boolean = false
    private var minimalTransitionProgress: Float = 0f
    private var minimalTransitionAnimator: ValueAnimator? = null
    private var lastMinimalFrameRefreshMs: Long = 0L
    private var lastMinimalPortraitLayout: Boolean? = null
    private var lastMinimalClockAnchorKey: String? = null
    private var cachedClockFromAnchor: SharedTextAnchor? = null
    private var cachedClockToAnchor: SharedTextAnchor? = null
    private var cachedDateFromAnchor: SharedTextAnchor? = null
    private var cachedDateToAnchor: SharedTextAnchor? = null
    private var cachedTitleFromAnchor: SharedTextAnchor? = null
    private var cachedTitleToAnchor: SharedTextAnchor? = null
    private var cachedArtistFromAnchor: SharedTextAnchor? = null
    private var cachedArtistToAnchor: SharedTextAnchor? = null
    private var minimalAnchorsDirty: Boolean = true
    internal val isMinimalModeActiveForTest: Boolean get() = minimalModeActive
    internal val minimalTransitionProgressForTest: Float get() = minimalTransitionProgress
    internal val isMinimalTransitionRunningForTest: Boolean
        get() = minimalTransitionAnimator?.isRunning == true

    internal data class SharedTextAnchor(
        val xInAncestor: Float,
        val yInAncestor: Float,
        val localPivotX: Float,
        val localPivotY: Float,
        val textSizePx: Float,
        val colorArgb: Int,
    )

    internal data class MinimalTransitionTelemetry(
        val progress: Float,
        val morphFactor: Float,
        val normalHeaderAlpha: Float,
        val lyricsAlpha: Float,
        val extrasAlpha: Float,
        val clockAlpha: Float,
        val clockVisibleTopInk: Float,
        val clockVisibleRightInk: Float,
        val clockScale: Float,
        val titleAlpha: Float,
        val titleVisibleLeft: Float,
        val titleVisibleBaseline: Float,
        val titleScale: Float,
        val artistAlpha: Float,
        val artistVisibleLeft: Float,
        val artistVisibleBaseline: Float,
        val artistScale: Float,
        val dateAlpha: Float,
        val dateVisibleRight: Float,
        val dateVisibleBaseline: Float,
        val lastVisibleBottomInContent: Float,
        val coverTopInContent: Float,
        val coverBottomInContent: Float,
        val safeTopInPanel: Float,
        val safeBottomInPanel: Float,
        val clockBottomInPanel: Float,
        val bottomGroupTopInPanel: Float,
        val isPortrait: Boolean,
    )
    private var hasInitializedFocus: Boolean = false
    private var scrollAnimator: ValueAnimator? = null
    private var waveGeneration: Long = 0L
    private var activeWaveInserts: Map<View, InsertedItemSpec> = emptyMap()
    private var pendingScrollIndex: Int? = null
    private var pendingStructuralPreDraw: ViewTreeObserver.OnPreDrawListener? = null
    private var pendingStructuralObserver: ViewTreeObserver? = null

    /** 增量插删后、布局完成前记录的存活行「变更前实时视觉 Y」，布局完成后用于 FLIP 残差。 */
    private var pendingOldVisuals: IdentityHashMap<View, Float>? = null

    /** 新插入动态行在布局完成后由 `startWave` 统一驱动淡入放大的目标状态。 */
    private var pendingInsertedSpecs: IdentityHashMap<View, InsertedItemSpec>? = null

    /** 提前移除的前奏/间奏幽灵退场列表（位于 `lyricsViewport.exitingLayer`）。 */
    private val exitingInterludeGhosts = ArrayList<ExitingInterludeGhost>()

    @Volatile
    private var lastArtworkToken: String? = null
    private var handoffFlowArtworkToken: String? = null
    private val artworkRequestSeq = AtomicInteger(0)
    @Volatile
    private var artworkInFlightToken: String? = null
    @Volatile
    private var artworkInFlightMediaArtFingerprint: StandbyMediaArtFingerprint? = null
    private var currentTokenLoadedMaxSide: Int = 0
    @Volatile
    private var currentTokenLoadedSource: StandbyCoverCandidateSource? = null
    @Volatile
    private var currentTokenLoadedMediaArtFingerprint: StandbyMediaArtFingerprint? = null
    private var lastTrackIconIdentity: Int = 0
    private var lastTrackFallbackIdentity: Int = 0
    private var previousTrackIconIdentity: Int = 0
    private var previousTrackFallbackIdentity: Int = 0
    private var artworkEmptyRetryCount: Int = 0
    private var waitingForNewTrackCover: Boolean = false
    private var showingStaticWhileAwaitingVideo: Boolean = false
    private var pendingTrackAnimatedArtwork: StandbyAnimatedArtwork? = null
    private var currentCoverMaxSide: Int = 0
    private var ownedCoverBitmap: Bitmap? = null
    private var underlayBitmap: Bitmap? = null
    private var coverFadeAnimator: ValueAnimator? = null
    @Volatile
    private var released: Boolean = false

    @Suppress("DEPRECATION")
    private val keepScreenOnWakeLock: PowerManager.WakeLock? by lazy(LazyThreadSafetyMode.NONE) {
        runCatching {
            root.context.getSystemService(PowerManager::class.java)?.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK,
                "${root.context.packageName}:HyperLyricsStandbyKeepScreenOn",
            )?.apply {
                setReferenceCounted(false)
            }
        }.getOrNull()
    }
    internal val isPreventScreenOffWakeLockHeldForTest: Boolean
        get() = runCatching { keepScreenOnWakeLock?.isHeld == true }.getOrDefault(false)
    internal var isPreventScreenOffActive: Boolean = false
        private set

    internal fun isReleased(): Boolean = released

    private var enterAnimator: ValueAnimator? = null
    private var exitAnimator: ValueAnimator? = null
    private var orientationAnimator: ValueAnimator? = null
    private var pendingOrientationFrom: OrientationSnapshotState? = null
    private var pendingOrientationTo: StandbyCanvasGeometry? = null
    private var orientationSnapshotView: ImageView? = null
    private var orientationSnapshotBitmap: Bitmap? = null
    private var pendingEnterPreDraw: ViewTreeObserver.OnPreDrawListener? = null
    private var pendingEnterObserver: ViewTreeObserver? = null
    private var pendingEnterFallback: Runnable? = null
    private var morphLayersActive: Boolean = false
    private var lastWakeLockAcquireMs: Long = 0L

    private var clockStyle: AodTextStyleConfig? = null
    private var lastClockDisplay: StandbyClockDisplay? = null
    private var clockReceiverRegistered: Boolean = false
    private var clockTickScheduled: Boolean = false
    private var clockReceiverContext: Context? = null

    internal var clockMillisProviderForTest: (() -> Long)? = null
    internal var is24HourFormatOverrideForTest: Boolean? = null
    internal var localeOverrideForTest: Locale? = null
    internal var timeZoneOverrideForTest: TimeZone? = null
    internal val isClockTickScheduledForTest: Boolean get() = clockTickScheduled
    internal val isClockBroadcastRegisteredForTest: Boolean get() = clockReceiverRegistered

    /** 进退息屏变形统一进度：`0` = 锁屏/收束，`1` = 全屏 Standby 稳态。 */
    private var transitionProgress: Float = 1f
    private var transitionAnchor: StandbyTransitionAnchor? = null
    private var liveAnchorProvider: (() -> StandbyTransitionAnchor?)? = null
    private var enteredFromDesktop: Boolean = false
    private var nativeAlbumViewRef: WeakReference<View>? = null
    private var hiddenNativeAlbumViewRef: WeakReference<View>? = null
    private var savedNativeAlbumAlpha: Float = 1f

    private var notificationAnimator: ValueAnimator? = null
    private var activeNotificationTimeline: StandbyNotificationTimeline? = null
    private var activeNotificationPayload: StandbyNotificationPayload? = null
    private var activeNotificationPortraitSingleStage: Boolean = false
    private var currentNotificationFrame: StandbyNotificationFrame = StandbyNotificationFrame.INACTIVE
    private var lastAppliedNotificationBlurPx: Float = 0f
    private var lastAppliedNotificationHeroClamp: Boolean = false
    private var notificationFrameRefresh: (() -> Unit)? = null
    private var currentCoverAspectRatio: Float = 1f
    private var currentStaticCoverAspectRatio: Float = 1f
    private var currentAnimatedCoverAspectRatio: Float = 0f
    private var currentIsAnimatedCoverSource: Boolean? = null

    private var chargingAnimator: ValueAnimator? = null
    private var pendingChargingPreDraw: ViewTreeObserver.OnPreDrawListener? = null
    private var pendingChargingObserver: ViewTreeObserver? = null
    private var activeChargingTimeline: StandbyChargingTimeline? = null
    private var activeChargingPayload: StandbyChargingPayload? = null
    private var currentChargingFrame: StandbyChargingFrame = StandbyChargingFrame.INACTIVE
    private var chargingFrameRefresh: (() -> Unit)? = null
    private var chargingTargetFrom: Float = 0f
    private var chargingTargetTo: Float = 0f
    private var chargingTargetAnimStartElapsedMs: Float = -1f
    private val chargingTriggerTracker = StandbyChargingTriggerTracker()
    private var batteryReceiverRegistered: Boolean = false
    private var batteryReceiverContext: Context? = null
    internal var onChargingPlaybackCompleted: (() -> Unit)? = null
    internal var onChargingCancelledByUnplug: (() -> Unit)? = null
    private var hasAnimatedArtwork = false
    private var portraitCoverLayout = false
    private var lastStaticCoverVisibleWidthPx: Float = 0f
    private var lastStaticCoverVisibleHeightPx: Float = 0f
    private var lastStaticCoverCoreExpandFraction: Float = 1f

    internal val isNotificationActiveForTest: Boolean get() = currentNotificationFrame.active
    internal val currentNotificationFrameForTest: StandbyNotificationFrame get() = currentNotificationFrame
    internal val currentNotificationPayloadForTest: StandbyNotificationPayload? get() = activeNotificationPayload
    internal val lastAppliedNotificationBlurPxForTest: Float get() = lastAppliedNotificationBlurPx
    internal val isChargingActiveForTest: Boolean get() = currentChargingFrame.active
    internal val isChargingPendingFirstFrameForTest: Boolean get() = pendingChargingPreDraw != null
    internal val currentChargingFrameForTest: StandbyChargingFrame get() = currentChargingFrame
    internal val currentChargingPayloadForTest: StandbyChargingPayload? get() = activeChargingPayload
    internal val isBatteryReceiverRegisteredForTest: Boolean get() = batteryReceiverRegistered
    internal var chargingMillisProviderForTest: (() -> Long)? = null
    internal var lightCardCustomFlowProviderForTest: (() -> Boolean)? = null
    internal var cardFlowSnapshotProviderForTest: (() -> NotificationMediaAmbientFlowHooker.ActiveCustomFlowSnapshot?)? = null
    internal var cardFlowSyncForTest: ((Float, MediaFlowArtwork?) -> Unit)? = null
    private var handoffCardTone: MediaFlowTone? = null
    private var handoffFrozenCardRef: WeakReference<MediaFlowBackgroundView>? = null
    private fun resolveCardFlowSnapshot(
        anchorView: View? = nativeAlbumViewRef?.get(),
        targetCardRect: StandbyRect? = transitionAnchor?.cardRect,
    ): NotificationMediaAmbientFlowHooker.ActiveCustomFlowSnapshot? =
        cardFlowSnapshotProviderForTest?.invoke()
            ?: NotificationMediaAmbientFlowHooker.activeCustomFlowSnapshot(
                anchorView = anchorView,
                targetCardRect = targetCardRect,
            )
    private fun lockHandoffCard(card: MediaFlowBackgroundView?) {
        val previous = handoffFrozenCardRef?.get()
        if (previous != null && previous !== card) {
            previous.setHandoffFrozen(false)
        }
        if (card != null) {
            card.setHandoffFrozen(true)
            handoffFrozenCardRef = WeakReference(card)
        } else {
            handoffFrozenCardRef = null
        }
    }
    private fun releaseHandoffCardFreeze() {
        val previous = handoffFrozenCardRef?.get()
        handoffFrozenCardRef = null
        previous?.setHandoffFrozen(false)
    }
    private fun syncCardFlowFromStandby(lockDuringMorph: Boolean = false) {
        if (enteredFromDesktop || transitionAnchor?.cardRect?.isValid != true) {
            if (!lockDuringMorph) releaseHandoffCardFreeze()
            return
        }
        val seconds = flowBackground.displayedSeconds
        val artwork = flowBackground.displayedArtwork
        cardFlowSyncForTest?.let {
            it.invoke(seconds, artwork)
            return
        }
        val targetCard = NotificationMediaAmbientFlowHooker.syncTargetCustomFlowPhase(
            anchorView = nativeAlbumViewRef?.get(),
            targetCardRect = transitionAnchor?.cardRect,
            seconds = seconds,
            artwork = artwork,
        )
        if (BuildConfig.DEBUG) {
            HookLogger.i(
                "StandbyFlowHandoff",
                "dir=exit_sync sec=${"%.3f".format(seconds)} lock=$lockDuringMorph " +
                    "matched=${targetCard != null} handoffGen=${flowBackground.appleRendererForTest?.handoffGenerationForTest ?: -1L}",
            )
        }
        if (lockDuringMorph) {
            lockHandoffCard(targetCard)
        } else {
            releaseHandoffCardFreeze()
        }
    }
    private fun isLightCardCustomFlowActive(): Boolean {
        lightCardCustomFlowProviderForTest?.let { return it.invoke() }
        handoffCardTone?.let { return it == MediaFlowTone.LIGHT }
        return NotificationMediaAmbientFlowHooker.isLightCustomFlowActive(root.context)
    }
    internal fun setCoverAspectRatioForTest(aspectRatio: Float, isAnimatedSource: Boolean? = null) {
        val safe = aspectRatio.takeIf { it.isFinite() && it >= 0.01f } ?: 1f
        if (isAnimatedSource == true) {
            currentAnimatedCoverAspectRatio = safe
        } else if (isAnimatedSource == false) {
            currentStaticCoverAspectRatio = safe
        }
        currentIsAnimatedCoverSource = isAnimatedSource
        currentCoverAspectRatio = safe
        root.heroCoverLayer.setCoverGeometry(safe, isAnimatedSource)
        contentRowView?.setCoverGeometry(safe, isAnimatedSource)
        applyFullHeightVisualState(fullHeightCoverFraction, requestRelayout = true)
    }

    private fun resolveEffectiveCoverAspectRatio(isAnimatedSource: Boolean): Float = if (isAnimatedSource) {
        currentAnimatedCoverAspectRatio.takeIf { it.isFinite() && it >= 0.01f }
            ?: currentStaticCoverAspectRatio.takeIf { it.isFinite() && it >= 0.01f }
            ?: 1f
    } else {
        currentStaticCoverAspectRatio.takeIf { it.isFinite() && it >= 0.01f } ?: 1f
    }
    internal var isMorphBlurAppliedForTest: Boolean = false
        private set
    internal var isHeroBlurAppliedForTest: Boolean = false
        private set
    internal var isHeroBlurClampForTest: Boolean = false
        private set
    internal val isCoverCardNotificationBlurAttachedForTest: Boolean
        get() = (coverCard as? StandbyCoverFadeFrameLayout)?.isNotificationBlurAttachedForTest == true
    internal var isHeroLayerRenderEffectNullForTest: Boolean = true
        private set
    internal val isRevealAllowedForTest: Boolean
        get() = animatedCoverPlayer?.isRevealAllowedForTest ?: true

    /** 正在退场（唤醒类退出）：忽略后续 [bind]，不再被视为活跃 AOD 覆盖层。 */
    var isExiting: Boolean = false
        private set

    internal val isOrientationAnimatingForTest: Boolean
        get() = orientationAnimator?.isRunning == true
    internal val hasOrientationSnapshotForTest: Boolean
        get() = orientationSnapshotView != null || orientationSnapshotBitmap != null
    internal val orientationSnapshotBitmapForTest: Bitmap?
        get() = orientationSnapshotBitmap
    internal val isEnterPendingLayoutForTest: Boolean get() = pendingEnterPreDraw != null
    internal val isFullHeightCoverActiveForTest: Boolean get() = fullHeightCoverActive
    internal val fullHeightCoverFractionForTest: Float get() = fullHeightCoverFraction
    internal val isFullHeightStyleAnimatingForTest: Boolean get() = fullHeightStyleAnimator?.isRunning == true
    internal val isPortraitGeometryAnimatingForTest: Boolean get() = portraitGeometryAnimator?.isRunning == true
    internal val currentDisplayedPanelTopForTest: Float
        get() = currentDisplayedLayoutMetrics?.rightPanelTop
            ?: contentRowView?.lastMetricsForTest?.rightPanelTop
            ?: Float.NaN
    internal val artworkRequestSeqForTest: Int get() = artworkRequestSeq.get()
    internal val artworkEmptyRetryCountForTest: Int get() = artworkEmptyRetryCount
    internal val animatedCoverPlayerForTest: StandbyAnimatedCoverPlayer? get() = animatedCoverPlayer
    internal val currentIsAnimatedCoverSourceForTest: Boolean? get() = currentIsAnimatedCoverSource
    internal val waitingForNewTrackCoverForTest: Boolean get() = waitingForNewTrackCover
    internal val showingStaticWhileAwaitingVideoForTest: Boolean get() = showingStaticWhileAwaitingVideo
    internal val isCoverCrossfadeRunningForTest: Boolean get() = coverFadeAnimator?.isRunning == true
    internal val staticCoverBackgroundColorForTest: Int?
        get() = (staticCoverContainer.background as? ColorDrawable)?.color
    internal val isProgressiveRenderEffectAttachedForTest: Boolean
        get() = (coverCard as? StandbyCoverFadeFrameLayout)?.isProgressiveRenderEffectAttachedForTest == true
    internal val staticCoverAlphaForTest: Float get() = staticCoverContainer.alpha
    internal val textureViewVisibilityForTest: Int get() = coverTextureView?.visibility ?: View.GONE
    internal val coverFadeFractionForTest: Float
        get() = (coverCard as? StandbyCoverFadeFrameLayout)?.horizontalFadeFraction ?: 0f

    private data class InsertedItemSpec(
        val targetAlpha: Float,
        val targetScale: Float,
    )

    private class ExitingInterludeGhost(
        val view: StandbyExitingInterludeView,
        val animator: ValueAnimator,
    )

    private val keepAliveRunnable = object : Runnable {
        override fun run() {
            if (released || isExiting || !lifetime.allowsUpdates || !appliedPlaying || !root.isShown) {
                releaseWakeLockIfHeld()
                return
            }
            acquireDrawWakeLock()
            mainHandler.postDelayed(this, KEEP_ALIVE_INTERVAL_MS)
        }
    }

    private var lastPixelShiftMinute: Long? = null
    private var lyricsShift = StandbyPixelShift.ZERO
    private var songShift = StandbyPixelShift.ZERO
    private var clockShift = StandbyPixelShift.ZERO
    private var pixelShiftAnimator: ValueAnimator? = null
    private var lyricsShiftY = 0f
    private var lyricsTransitionY = 0f
    private var songShiftX = 0f
    private var songShiftY = 0f
    private var minimalExtrasTransitionY = 0f

    // 首次开启只记录当前分钟。时钟回调、系统广播和歌词重绑共用同一个分钟标记。
    private fun updatePixelShifts(enabled: Boolean, nowMillis: Long): Boolean {
        val previous = lastPixelShiftMinute
        if (enabled) {
            val minute = StandbyPixelShift.minuteAt(nowMillis)
            lastPixelShiftMinute = minute
            if (previous == null || previous == minute || !root.isShown) return false
            lyricsShift = lyricsShift.next()
            songShift = songShift.next()
            clockShift = clockShift.next()
        } else {
            if (previous == null) return false
            lastPixelShiftMinute = null
            lyricsShift = StandbyPixelShift.ZERO
            songShift = StandbyPixelShift.ZERO
            clockShift = StandbyPixelShift.ZERO
        }
        animatePixelShifts(enabled)
        return true
    }

    private fun animatePixelShifts(animate: Boolean) {
        pixelShiftAnimator?.cancel()
        // 校时可能打断上一次位移，从当前画面继续，避免跳到旧目标。
        val lyricsX = lyricsViewport.translationX
        val lyricsY = lyricsShiftY
        val songX = songShiftX
        val songY = songShiftY
        val clockX = clockTimeView.translationX
        val clockY = clockTimeView.translationY

        fun applyFrame(progress: Float) {
            fun interpolate(start: Float, end: Float) = start + (end - start) * progress
            fun View.shift(x: Float, y: Float) {
                translationX = x
                translationY = y
            }

            // 歌词列负责滚动，视窗上的防烧屏位移与无歌词过渡独立叠加。
            lyricsShiftY = interpolate(lyricsY, lyricsShift.yPx(density))
            lyricsViewport.shift(
                interpolate(lyricsX, lyricsShift.xPx(density)),
                lyricsTransitionY + lyricsShiftY,
            )
            val sx = interpolate(songX, songShift.xPx(density))
            val sy = interpolate(songY, songShift.yPx(density))
            songShiftX = sx
            songShiftY = sy
            titleView.shift(sx + trackSwipeOffsetX, sy)
            artistView.shift(sx + trackSwipeOffsetX, sy)
            minimalTrackRow?.shift(sx + trackSwipeOffsetX, sy)
            minimalProgressView?.shift(sx, minimalExtrasTransitionY + sy)
            minimalNextSongView?.shift(sx, minimalExtrasTransitionY + sy)
            val cx = interpolate(clockX, clockShift.xPx(density))
            val cy = interpolate(clockY, clockShift.yPx(density))
            clockTimeView.shift(cx, cy)
            clockExtraView.shift(cx, cy)
            minimalClockRow?.shift(cx, cy)
        }

        if (!animate) {
            applyFrame(1f)
            return
        }
        val animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = StandbyPixelShift.DURATION_MS
            interpolator = LinearInterpolator()
            addUpdateListener { applyFrame(StandbyAodPolicy.smootherStep(it.animatedFraction)) }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (pixelShiftAnimator === animation) pixelShiftAnimator = null
                }
            })
        }
        pixelShiftAnimator = animator
        acquireDrawWakeLock()
        animator.start()
    }

    private val clockTickRunnable = Runnable {
        clockTickScheduled = false
        refreshClockAndPixelShifts()
    }

    private val clockBroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshClockAndPixelShifts()
        }
    }

    private fun refreshClockAndPixelShifts() {
        if (released || isExiting || !lifetime.allowsUpdates) return
        val style = clockStyle ?: return
        if (updateClockAndPixelShifts(style) && !appliedPlaying && root.isShown) {
            acquireDrawWakeLock()
        }
    }

    private val batteryBroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (released || isExiting || !lifetime.allowsUpdates) return
            if (intent?.action != Intent.ACTION_BATTERY_CHANGED) return
            handleBatteryBroadcastIntent(intent)
        }
    }

    init {
        root.coverHitTargetProvider = { coverCard }
        root.topOverlayBlockingProvider = { currentNotificationFrame.active || currentChargingFrame.active }
        root.notificationActiveProvider = { currentNotificationFrame.active }
        root.chargingActiveProvider = { currentChargingFrame.active }
        root.onNotificationTapDismiss = { dismissNotificationEarly() }
        root.untimedScrollCanStartProvider = { x, y -> canStartLyricsScroll(x, y) }
        root.onUntimedScrollDrag = { deltaY -> handleLyricsScrollDrag(deltaY) }
        root.onLyricsScrollRelease = { velocityY -> handleLyricsScrollRelease(velocityY) }
        root.isLyricsFlingActiveProvider = { lyricsFlingRunning }
        root.onLyricsFlingStop = { stopLyricsFling() }
        root.onLyricsFlingStopTapUp = { scheduleTimedReviewAutoExitIfActive() }
        root.onTimedLyricTap = { x, y -> handleTimedLyricLineTap(x, y) }
        root.trackInfoHitProvider = { x, y -> isPointInTrackInfoArea(x, y) }
        root.onTrackPressDown = { handleTrackPressDown() }
        root.onTrackPressRelease = { handleTrackPressRelease() }
        root.onTrackSwipeDrag = { offsetX -> applyTrackSwipeOffset(offsetX) }
        root.onTrackSwipeRelease = { dx -> handleTrackSwipeRelease(dx) }
        root.onTrackSwipeCancel = { animateTrackSwipeRebound() }
        root.onTrackDoubleTap = { handleTrackDoubleTap() }
        root.onAttachedToWindowCallback = {
            root.refreshDisplayRotationAndState()
            syncOrientationListener()
        }
        root.onBeforeOrientationStateChanged = { oldGeometry, newGeometry ->
            handleBeforeOrientationChange(oldGeometry, newGeometry)
        }
        root.onOrientationStateChanged = {
            handleRootOrientationStateChanged()
        }
        root.onDetachedFromWindowCallback = {
            hdrDisplayStateAllowed = false
            clearHighlightHdrImmediately()
            cancelOrientationTransition(resetTransforms = true)
            releaseHandoffCardFreeze()
            syncOrientationListener()
            setPreventScreenOffEnabled(false)
            stopChargingUpdates()
            NotificationMediaAodStandbySystemGuards.syncStandbySystemGuards()
        }
        // 方向由本轮画布决定。测量后再修改字号会让 TextView 用上轮行高绘制首帧。
        contentRowView?.beforePanelMeasure = { portrait ->
            if (!released && hasAppliedMinimalMode) applyMinimalOrientationMetrics(portrait)
        }
        contentRowView?.afterPanelsLayout = {
            // 信息块高度在内容行测量后才确定，封面层据此重新对齐方案 A 的垂直居中。
            if (!released) syncPortraitNoLyricPlanA()
            // 两个面板都已排好，才能在同一坐标系内取字形锚点。
            if (!released && hasAppliedMinimalMode && minimalTransitionProgress > 0f) {
                minimalAnchorsDirty = true
                applyMinimalTransitionFrame(minimalTransitionProgress)
            }
        }
        lyricsViewport.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            val width = right - left
            val oldWidth = oldRight - oldLeft
            val height = bottom - top
            val oldHeight = oldBottom - oldTop
            if (height <= 0 || released || !lifetime.allowsUpdates) return@addOnLayoutChangeListener
            if (pendingOldVisuals != null || pendingInsertedSpecs != null) {
                consumePendingStructural()
                return@addOnLayoutChangeListener
            }
            val sizeChanged = height != oldHeight || width != oldWidth
            val pending = pendingScrollIndex
            if (pending != null) {
                consumePendingScroll(if (appliedCurrentIndex >= 0) appliedCurrentIndex else pending)
            } else if (sizeChanged && hasInitializedFocus) {
                val portraitGeoOnlyHeightChange = portraitGeometryAnimator?.isRunning == true && width == oldWidth
                if (!portraitGeoOnlyHeightChange) {
                    if (scrollAnimator != null || orientationAnimator != null) {
                        invalidateActiveWaveForOrientationRelayout()
                    }
                    reanchorLyricsForCurrentLayout()
                }
            }
            if (sizeChanged && hasInitializedFocus && !minimalModeActive && !timedReviewActive && !appliedUntimedLyrics) {
                refreshBlurWindow(animate = false)
            }
        }
        lyricsColumn.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (released || !lifetime.allowsUpdates) return@addOnLayoutChangeListener
            if (pendingOldVisuals != null || pendingInsertedSpecs != null) {
                consumePendingStructural()
                return@addOnLayoutChangeListener
            }
            val pending = pendingScrollIndex
            if (pending != null) {
                consumePendingScroll(pending)
            } else if (hasInitializedFocus && !minimalModeActive && !timedReviewActive && !appliedUntimedLyrics) {
                refreshBlurWindow(animate = false)
            }
        }
        coverCard.addOnLayoutChangeListener { v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            val width = right - left
            val height = bottom - top
            if (width > 0 && height > 0) {
                val fadeLayout = v as? StandbyCoverFadeFrameLayout
                v.pivotX = fadeLayout?.let {
                    it.resolvedCoreLeftPx(width) + it.resolvedCoreWidthPx(width) / 2f
                } ?: (width / 2f)
                v.pivotY = fadeLayout?.let {
                    it.resolvedCoreHeightPx(height) / 2f
                } ?: (height / 2f)
                if (!released) {
                    if (enterAnimator != null || exitAnimator != null || transitionProgress < 0.999f) {
                        applyMorphFrame(transitionProgress, entering = !isExiting)
                    } else if (!isExiting &&
                        orientationAnimator == null &&
                        portraitGeometryAnimator == null &&
                        fullHeightStyleAnimator == null &&
                        (width != oldRight - oldLeft || height != oldBottom - oldTop)
                    ) {
                        applyFullHeightVisualState(fullHeightCoverFraction, requestRelayout = false)
                    }
                }
            }
        }
    }

    private fun shouldMonitorOrientationSensor(): Boolean =
        !released &&
            !isExiting &&
            lifetime.allowsUpdates &&
            appliedOrientationMode == RootConstants.AOD_STANDBY_ORIENTATION_AUTO &&
            root.isAttachedToWindow &&
            root.isShown &&
            root.windowVisibility == View.VISIBLE

    internal fun syncOrientationListener() {
        val wantEnabled = shouldMonitorOrientationSensor()
        if (wantEnabled) {
            val listener = orientationEventListener ?: object : OrientationEventListener(
                root.context,
                SensorManager.SENSOR_DELAY_NORMAL,
            ) {
                override fun onOrientationChanged(orientation: Int) {
                    if (released || isExiting || !orientationListenerEnabled) return
                    root.onSensorOrientationSample(orientation)
                }
            }.also { orientationEventListener = it }
            if (!orientationListenerEnabled) {
                orientationListenerEnabled = true
                runCatching { listener.enable() }
            }
        } else if (orientationListenerEnabled || released || isExiting) {
            orientationListenerEnabled = false
            runCatching { orientationEventListener?.disable() }
            if (released || isExiting) {
                orientationEventListener = null
            }
        }
    }

    private data class OrientationSnapshotState(
        val oldGeometry: StandbyCanvasGeometry,
        val screenCenterX: Float,
        val screenCenterY: Float,
        val screenRotationDegrees: Float,
        val visualWidth: Float,
        val visualHeight: Float,
        val cornerRadiusPx: Float,
        val fadeFraction: Float,
        val notificationScreenRotationDegrees: Float,
        val chargingScreenRotationDegrees: Float,
    )

    private fun handleBeforeOrientationChange(
        oldGeometry: StandbyCanvasGeometry,
        newGeometry: StandbyCanvasGeometry,
    ) {
        val shouldAnimate = !released &&
            !isExiting &&
            lifetime.allowsUpdates &&
            root.isAttachedToWindow &&
            root.isShown &&
            root.windowVisibility == View.VISIBLE &&
            transitionProgress >= 0.999f &&
            enterAnimator == null &&
            exitAnimator == null &&
            coverCard.width > 0 &&
            coverCard.height > 0 &&
            (oldGeometry.rotationDegrees != newGeometry.rotationDegrees ||
                oldGeometry.displayOrientation != newGeometry.displayOrientation)
        if (!shouldAnimate) {
            cancelOrientationTransition(resetTransforms = true)
            pendingOrientationFrom = null
            pendingOrientationTo = null
            if (oldGeometry.rotationDegrees != newGeometry.rotationDegrees ||
                oldGeometry.displayOrientation != newGeometry.displayOrientation
            ) {
                invalidateActiveWaveForOrientationRelayout()
            }
            return
        }

        val fadeLayout = coverCard as? StandbyCoverFadeFrameLayout
        val coreLeft = (fadeLayout?.resolvedCoreLeftPx(coverCard.width) ?: 0).toFloat()
        val coreW = (fadeLayout?.resolvedCoreWidthPx(coverCard.width) ?: coverCard.width).toFloat()
            .coerceAtLeast(1f)
        val coreH = (fadeLayout?.resolvedCoreHeightPx(coverCard.height) ?: coverCard.height).toFloat()
            .coerceAtLeast(1f)
        val localCenterX = coverCard.left + coreLeft + coreW / 2f + coverCard.translationX
        val localCenterY = coverCard.top + coreH / 2f + coverCard.translationY
        val screenCenter = StandbyAodPolicy.mapCanvasPointToContainer(oldGeometry, localCenterX, localCenterY)
        val oldCornerPx = (coverCard.outlineProvider as? StandbyCoverOutlineProvider)?.cornerRadiusPx
            ?: StandbyAodPolicy.resolveCoverCornerRadiusPx(
                coverSidePx = minOf(coreW, coreH),
                fullHeightFraction = fullHeightCoverFraction,
                isPortraitLayout = oldGeometry.displayOrientation == StandbyDisplayOrientation.PORTRAIT,
            )
        val oldFadeFraction = fadeLayout?.horizontalFadeFraction
            ?: StandbyAodPolicy.resolveCoverFadeFraction(fullHeightCoverFraction)

        val snapshotState = OrientationSnapshotState(
            oldGeometry = oldGeometry,
            screenCenterX = screenCenter.x,
            screenCenterY = screenCenter.y,
            screenRotationDegrees = oldGeometry.rotationDegrees + coverCard.rotation,
            visualWidth = coreW * coverCard.scaleX.coerceAtLeast(0.05f),
            visualHeight = coreH * coverCard.scaleY.coerceAtLeast(0.05f),
            cornerRadiusPx = oldCornerPx,
            fadeFraction = oldFadeFraction,
            notificationScreenRotationDegrees = oldGeometry.rotationDegrees + root.notificationLayer.rotation,
            chargingScreenRotationDegrees = oldGeometry.rotationDegrees + root.chargingLayer.rotation,
        )

        // 先截取当前视觉态内容快照（若中途折返则先回收上一张幽灵快照再截取最新帧）。
        val snapshotBitmap = captureContentSnapshot()
        cancelOrientationTransition(resetTransforms = false)
        if (snapshotBitmap != null) {
            orientationSnapshotBitmap = snapshotBitmap
            val snapView = ImageView(root.context).apply {
                scaleType = ImageView.ScaleType.FIT_XY
                isClickable = false
                isFocusable = false
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                setImageBitmap(snapshotBitmap)
                pivotX = root.width / 2f
                pivotY = root.height / 2f
                alpha = 1f
            }
            orientationSnapshotView = snapView
            val insertIndex = root.indexOfChild(root.heroCoverLayer).coerceAtLeast(0)
            root.addView(
                snapView,
                insertIndex,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                ),
            )
        }
        flowBackground.setRotationFrozen(true)
        pendingOrientationFrom = snapshotState
        pendingOrientationTo = newGeometry
    }

    private fun captureContentSnapshot(): Bitmap? {
        val target = root.contentMorphFrame
        val w = target.width
        val h = target.height
        if (w <= 0 || h <= 0) return null
        val maxDim = 720f
        val scale = (maxDim / maxOf(w, h).toFloat()).coerceAtMost(1f)
        val snapW = (w * scale).roundToInt().coerceAtLeast(1)
        val snapH = (h * scale).roundToInt().coerceAtLeast(1)
        return runCatching {
            val bitmap = Bitmap.createBitmap(snapW, snapH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.scale(scale, scale)
            // 中途折返时只拷贝当前可见的文字，不能让已淡出的内容突然全亮。
            fun drawLayer(view: View) {
                if (view.visibility != View.VISIBLE || view.alpha <= 0f) return
                if (view.alpha >= 1f) {
                    view.draw(canvas)
                    return
                }
                val count = canvas.saveLayerAlpha(0f, 0f, w.toFloat(), h.toFloat(), (255 * view.alpha).roundToInt())
                view.draw(canvas)
                canvas.restoreToCount(count)
            }
            orientationSnapshotView?.let(::drawLayer)
            drawLayer(target)
            bitmap
        }.getOrNull()
    }

    private fun startOrientationTransition(
        from: OrientationSnapshotState,
        toGeometry: StandbyCanvasGeometry,
    ) {
        val containerW = root.width.coerceAtLeast(1)
        val containerH = root.height.coerceAtLeast(1)
        val wSpec = View.MeasureSpec.makeMeasureSpec(containerW, View.MeasureSpec.EXACTLY)
        val hSpec = View.MeasureSpec.makeMeasureSpec(containerH, View.MeasureSpec.EXACTLY)
        // 先使在途波浪与旧方向待消费结构 FLIP 快照失效，避免同步 layout 回调触发旧终点写入。
        invalidateActiveWaveForOrientationRelayout()
        // 一次性完成目标方向布局，旋转动画期间不再每帧触发 requestLayout。
        root.heroCoverLayer.measure(wSpec, hSpec)
        root.heroCoverLayer.layout(
            root.heroCoverLayer.left,
            root.heroCoverLayer.top,
            root.heroCoverLayer.left + containerW,
            root.heroCoverLayer.top + containerH,
        )
        root.contentMorphFrame.measure(wSpec, hSpec)
        root.contentMorphFrame.layout(
            root.contentMorphFrame.left,
            root.contentMorphFrame.top,
            root.contentMorphFrame.left + containerW,
            root.contentMorphFrame.top + containerH,
        )
        // 目标方向测量布局完成后，在幽灵快照遮挡下按最新当前句与新视口直接重定位阅读锚点。
        reanchorLyricsForCurrentLayout()
        if (currentNotificationFrame.active) {
            syncActiveNotificationTimelineForOrientation(containerW, containerH)
            root.notificationLayer.measure(wSpec, hSpec)
            root.notificationLayer.layout(
                root.notificationLayer.left,
                root.notificationLayer.top,
                root.notificationLayer.left + containerW,
                root.notificationLayer.top + containerH,
            )
            root.notificationLayer.applyFrame(currentNotificationFrame)
        }
        if (currentChargingFrame.active) {
            root.chargingLayer.measure(wSpec, hSpec)
            root.chargingLayer.layout(
                root.chargingLayer.left,
                root.chargingLayer.top,
                root.chargingLayer.left + containerW,
                root.chargingLayer.top + containerH,
            )
            root.chargingLayer.applyFrame(currentChargingFrame)
        }
        animatedCoverPlayer?.refreshTransform()
        applyFullHeightVisualState(fullHeightCoverFraction, requestRelayout = false)

        val fadeLayout = coverCard as? StandbyCoverFadeFrameLayout
        val newCoreLeft = (fadeLayout?.resolvedCoreLeftPx(coverCard.width) ?: 0).toFloat()
        val newCoreW = (fadeLayout?.resolvedCoreWidthPx(coverCard.width) ?: coverCard.width).toFloat()
            .coerceAtLeast(1f)
        val newCoreH = (fadeLayout?.resolvedCoreHeightPx(coverCard.height) ?: coverCard.height).toFloat()
            .coerceAtLeast(1f)
        val newPivotX = newCoreLeft + newCoreW / 2f
        val newPivotY = newCoreH / 2f
        coverCard.pivotX = newPivotX
        coverCard.pivotY = newPivotY

        val newLocalCenterX = coverCard.left + newPivotX
        val newLocalCenterY = coverCard.top + newPivotY
        val fromLocalInNew = StandbyAodPolicy.mapContainerPointToCanvas(
            toGeometry,
            from.screenCenterX,
            from.screenCenterY,
        )
        val startTx = fromLocalInNew.x - newLocalCenterX
        val startTy = fromLocalInNew.y - newLocalCenterY
        val startRelRotation = StandbyAodPolicy.resolveShortestRotationDelta(
            fromDegrees = toGeometry.rotationDegrees,
            toDegrees = from.screenRotationDegrees,
        )
        // Android scaleX/scaleY 在 rotation 之前作用于本地坐标系，叠加 startRelRotation 后新本地轴直接对齐旧本地轴，不得互换宽高。
        val startScaleX = (from.visualWidth / newCoreW).coerceIn(0.05f, 4f)
        val startScaleY = (from.visualHeight / newCoreH).coerceIn(0.05f, 4f)

        val notifStartRel = if (currentNotificationFrame.active) {
            StandbyAodPolicy.resolveShortestRotationDelta(
                fromDegrees = toGeometry.rotationDegrees,
                toDegrees = from.notificationScreenRotationDegrees,
            )
        } else {
            0f
        }
        val chargeStartRel = if (currentChargingFrame.active) {
            StandbyAodPolicy.resolveShortestRotationDelta(
                fromDegrees = toGeometry.rotationDegrees,
                toDegrees = from.chargingScreenRotationDegrees,
            )
        } else {
            0f
        }

        val targetFade = StandbyAodPolicy.resolveCoverFadeFraction(fullHeightCoverFraction)
        val targetCornerPx = StandbyAodPolicy.resolveCoverCornerRadiusPx(
            coverSidePx = minOf(newCoreW, newCoreH),
            fullHeightFraction = fullHeightCoverFraction,
            isPortraitLayout = toGeometry.displayOrientation == StandbyDisplayOrientation.PORTRAIT,
        )
        val crossDirectionFade = fullHeightCoverFraction > 0.001f &&
            from.oldGeometry.displayOrientation != toGeometry.displayOrientation
        val coverOutlineProvider = coverCard.outlineProvider as? StandbyCoverOutlineProvider
        val snapView = orientationSnapshotView
        root.contentMorphFrame.pivotX = containerW / 2f
        root.contentMorphFrame.pivotY = containerH / 2f
        root.notificationLayer.pivotX = containerW / 2f
        root.notificationLayer.pivotY = containerH / 2f
        root.chargingLayer.pivotX = containerW / 2f
        root.chargingLayer.pivotY = containerH / 2f

        fun applyOrientationFrame(rawP: Float) {
            val p = rawP.coerceIn(0f, 1f)
            val eased = StandbyAodPolicy.easeOut(p)
            val inv = 1f - eased

            // 封面 FLIP 连续旋转飞跃变形。
            coverCard.translationX = startTx * inv
            coverCard.translationY = startTy * inv
            coverCard.scaleX = StandbyAodPolicy.lerp(startScaleX, 1f, eased)
            coverCard.scaleY = StandbyAodPolicy.lerp(startScaleY, 1f, eased)
            coverCard.rotation = startRelRotation * inv

            val frameCorner = StandbyAodPolicy.lerp(from.cornerRadiusPx, targetCornerPx, eased)
            if (crossDirectionFade) {
                val frameFade = if (p < 0.35f) {
                    StandbyAodPolicy.lerp(from.fadeFraction, 0f, (p / 0.35f).coerceIn(0f, 1f))
                } else {
                    StandbyAodPolicy.lerp(0f, targetFade, ((p - 0.35f) / 0.65f).coerceIn(0f, 1f))
                }
                val totalW = coverCard.width.toFloat().coerceAtLeast(1f)
                val totalH = coverCard.height.toFloat().coerceAtLeast(1f)
                val outlineBounds = StandbyAodPolicy.resolveDynamicCoverMorphOutlineBounds(
                    totalWidthPx = totalW,
                    totalHeightPx = totalH,
                    coreLeftPx = newCoreLeft,
                    coreWidthPx = newCoreW,
                    fullHeightFraction = fullHeightCoverFraction,
                    fadeFraction = frameFade,
                    albumAspectRatio = null,
                    coreExpandFraction = 1f,
                    coreHeightPx = newCoreH,
                )
                val outlineLeftPx = outlineBounds?.left
                val outlineTopPx = outlineBounds?.top
                val outlineWidthPx = outlineBounds?.width
                val outlineHeightPx = outlineBounds?.height
                val hasSubBoundsOutline = outlineBounds != null && (
                    outlineBounds.left > 0.5f ||
                        outlineBounds.top > 0.5f ||
                        outlineBounds.width < totalW - 0.5f ||
                        outlineBounds.height < totalH - 0.5f
                    )
                if (coverOutlineProvider != null) {
                    val cornerChanged = nullableFloatChanged(coverOutlineProvider.cornerRadiusPx, frameCorner)
                    val leftChanged = nullableFloatChanged(coverOutlineProvider.outlineLeftPx, outlineLeftPx)
                    val topChanged = nullableFloatChanged(coverOutlineProvider.outlineTopPx, outlineTopPx)
                    val widthChanged = nullableFloatChanged(coverOutlineProvider.outlineWidthPx, outlineWidthPx)
                    val heightChanged = nullableFloatChanged(coverOutlineProvider.outlineHeightPx, outlineHeightPx)
                    if (cornerChanged || leftChanged || topChanged || widthChanged || heightChanged) {
                        coverOutlineProvider.cornerRadiusPx = frameCorner
                        coverOutlineProvider.outlineLeftPx = outlineLeftPx
                        coverOutlineProvider.outlineTopPx = outlineTopPx
                        coverOutlineProvider.outlineWidthPx = outlineWidthPx
                        coverOutlineProvider.outlineHeightPx = outlineHeightPx
                        coverCard.invalidateOutline()
                    }
                }
                fadeLayout?.setFullHeightAppearance(
                    fullHeightFraction = fullHeightCoverFraction,
                    fadeFraction = frameFade,
                    morphCornerRadiusPx = frameCorner,
                    hasSubBoundsOutline = hasSubBoundsOutline,
                    outlineLeftPx = outlineLeftPx,
                    outlineTopPx = outlineTopPx,
                    outlineWidthPx = outlineWidthPx,
                    outlineHeightPx = outlineHeightPx,
                )
            } else if (coverOutlineProvider != null && nullableFloatChanged(coverOutlineProvider.cornerRadiusPx, frameCorner)) {
                coverOutlineProvider.cornerRadiusPx = frameCorner
                coverCard.invalidateOutline()
            }

            // 文字内容层双相旋转交叉过渡：幽灵快照 0..0.35 淡出，新内容 0.25..1.0 转正淡入。
            if (snapView != null) {
                if (p >= 0.35f) {
                    snapView.alpha = 0f
                    snapView.visibility = View.GONE
                } else {
                    val outEase = StandbyAodPolicy.easeOut((p / 0.35f).coerceIn(0f, 1f))
                    snapView.visibility = View.VISIBLE
                    snapView.alpha = 1f - outEase
                }
            }
            val inP = ((p - 0.25f) / 0.75f).coerceIn(0f, 1f)
            val inEase = StandbyAodPolicy.easeOut(inP)
            root.contentMorphFrame.alpha = inEase
            // 画布已经按新方向排版。额外绕屏幕中心旋转会把可见文字甩离面板。
            root.contentMorphFrame.rotation = 0f
            root.contentMorphFrame.scaleX = 1f
            root.contentMorphFrame.scaleY = 1f

            if (currentNotificationFrame.active) {
                root.notificationLayer.rotation = notifStartRel * inv
            }
            if (currentChargingFrame.active) {
                root.chargingLayer.rotation = chargeStartRel * inv
            }
        }

        // 先落位第 0 帧避免出现目标位置单帧闪跳。
        applyOrientationFrame(0f)

        val animator = ValueAnimator.ofFloat(0f, 1f)
        animator.duration = StandbyAodPolicy.ORIENTATION_TRANSITION_DURATION_MS
        animator.interpolator = android.view.animation.LinearInterpolator()
        animator.addUpdateListener { animation ->
            if (released || orientationAnimator !== animation) return@addUpdateListener
            applyOrientationFrame(animation.animatedValue as Float)
        }
        animator.addListener(object : AnimatorListenerAdapter() {
            private var cancelled = false

            override fun onAnimationCancel(animation: Animator) {
                cancelled = true
            }

            override fun onAnimationEnd(animation: Animator) {
                if (orientationAnimator !== animation) return
                orientationAnimator = null
                clearOrientationSnapshot()
                flowBackground.setRotationFrozen(false)
                if (!cancelled && !released) {
                    resetOrientationTransforms()
                    applyFullHeightVisualState(fullHeightCoverFraction, requestRelayout = false)
                    if (currentNotificationFrame.active || currentChargingFrame.active) {
                        applyStandbyOverlayUnderlayEffects()
                    }
                }
            }
        })
        orientationAnimator = animator
        acquireDrawWakeLock()
        animator.start()
    }

    private fun clearOrientationSnapshot() {
        orientationSnapshotView?.let { view ->
            view.setImageDrawable(null)
            (view.parent as? ViewGroup)?.removeView(view)
        }
        orientationSnapshotView = null
        orientationSnapshotBitmap?.let { bitmap ->
            if (!bitmap.isRecycled) bitmap.recycle()
        }
        orientationSnapshotBitmap = null
    }

    private fun resetOrientationTransforms() {
        coverCard.translationX = 0f
        coverCard.translationY = 0f
        coverCard.scaleX = 1f
        coverCard.scaleY = 1f
        coverCard.rotation = 0f
        root.contentMorphFrame.alpha = 1f
        root.contentMorphFrame.rotation = 0f
        root.contentMorphFrame.scaleX = 1f
        root.contentMorphFrame.scaleY = 1f
        root.notificationLayer.rotation = 0f
        root.chargingLayer.rotation = 0f
    }

    internal fun cancelOrientationTransition(resetTransforms: Boolean = true) {
        pendingOrientationFrom = null
        pendingOrientationTo = null
        cancelPortraitGeometryTransition(snapToTarget = false)
        val running = orientationAnimator
        orientationAnimator = null
        running?.cancel()
        clearOrientationSnapshot()
        flowBackground.setRotationFrozen(false)
        if (resetTransforms && transitionProgress >= 0.999f) {
            resetOrientationTransforms()
        }
    }

    private fun handleRootOrientationStateChanged() {
        if (released) return
        val pendingFrom = pendingOrientationFrom
        val pendingTo = pendingOrientationTo
        pendingOrientationFrom = null
        pendingOrientationTo = null
        if (pendingFrom != null && pendingTo != null &&
            !isExiting &&
            transitionProgress >= 0.999f &&
            enterAnimator == null &&
            exitAnimator == null
        ) {
            startOrientationTransition(pendingFrom, pendingTo)
            return
        }
        if (transitionProgress < 0.999f) {
            applyMorphFrame(transitionProgress, entering = !isExiting)
        } else {
            cancelPortraitGeometryTransition(snapToTarget = false)
            applyFullHeightVisualState(fullHeightCoverFraction, requestRelayout = false)
        }
        animatedCoverPlayer?.refreshTransform()
        if (currentNotificationFrame.active) {
            val (containerW, containerH) = resolveContainerDimensions()
            syncActiveNotificationTimelineForOrientation(containerW, containerH)
            root.notificationLayer.requestLayout()
            root.notificationLayer.applyFrame(currentNotificationFrame)
        }
        if (currentChargingFrame.active) {
            root.chargingLayer.requestLayout()
            root.chargingLayer.applyFrame(currentChargingFrame)
        }
        if (currentNotificationFrame.active || currentChargingFrame.active) {
            applyStandbyOverlayUnderlayEffects()
        }
        reanchorLyricsForCurrentLayout()
    }

    private fun consumePendingScroll(pending: Int) {
        if (lyricsViewport.height <= 0) return
        val resolvedIndex = if (appliedCurrentIndex >= 0) appliedCurrentIndex else pending
        val targetItem = if (resolvedIndex >= 0) {
            itemViews.getOrNull(resolvedIndex)
        } else {
            itemViews.firstOrNull()
        }
        if (targetItem != null && targetItem.height <= 0) return
        pendingScrollIndex = null
        scrollToActiveLine(resolvedIndex, animate = false)
    }

    /**
     * 增量插删后的布局完成回调：给存活行注入反向 FLIP 残差
     * （`oldVisualTop - (newColumnBaseY + newTop)`），并与新插入行的圆点中心缩放淡入一起由
     * 单一 [ValueAnimator] 驱动收敛。
     */
    private fun consumePendingStructural(): Boolean {
        val oldVisuals = pendingOldVisuals
        val insertedSpecs = pendingInsertedSpecs
        if (oldVisuals == null && insertedSpecs == null) return true
        if (lyricsViewport.height <= 0 || itemViews.any { it.height <= 0 }) {
            logInterludeDiag {
                "consumeStructuralDeferred viewportH=${lyricsViewport.height} zeroItems=${itemViews.count { it.height <= 0 }}"
            }
            return false
        }
        pendingOldVisuals = null
        pendingInsertedSpecs = null
        pendingScrollIndex = null
        clearPendingStructuralLayoutObserver()
        val animateWave = root.isShown && (hasInitializedFocus || !insertedSpecs.isNullOrEmpty())
        logInterludeDiag {
            "consumeStructuralReady activeIndex=$appliedCurrentIndex inserted=${insertedSpecs?.size ?: 0} animate=$animateWave"
        }
        startWave(
            activeIndex = appliedCurrentIndex,
            oldVisuals = oldVisuals,
            insertedSpecs = insertedSpecs,
            animate = animateWave,
        )
        return true
    }

    fun bind(
        title: String,
        artist: String,
        packageName: String?,
        artworkIcon: Icon?,
        fallbackAlbumDrawable: Drawable?,
        timeline: LyriconDataBridge.LyricTimelineSnapshot,
        preparedLines: List<StandbyPreparedLine>,
        activeIndex: Int,
        style: AodTextStyleConfig,
        simplifyTraditional: Boolean,
        removeCjkSpaces: Boolean,
        playing: Boolean,
        aodActive: Boolean,
        mainTypeface: Typeface?,
        secondaryTypeface: Typeface?,
        minimalMode: Boolean = false,
        playbackSnapshot: StandbyPlaybackSnapshot = StandbyPlaybackSnapshot(),
        nextSongPreviewText: String = "",
        explicitNextSongPreview: Boolean = false,
        prefsOverride: SharedPreferences? = null,
        isUntimedLyrics: Boolean = false,
    ) {
        if (released || isExiting || !lifetime.allowsUpdates) return
        val activePlayback = playing && aodActive
        appliedPlaying = activePlayback
        val targetOrientationMode = StandbyAodPolicy.sanitizeOrientationMode(style.standbyOrientationMode)
        appliedOrientationMode = targetOrientationMode
        root.updateOrientationMode(targetOrientationMode)
        syncOrientationListener()
        if (!StandbyNotificationPolicy.isEnabled(style.standbyNotificationMode) && currentNotificationFrame.active) {
            cancelNotification()
        }

        updateHeader(title, artist, mainTypeface, secondaryTypeface)
        val clockChanged = updateClockHeader(style, mainTypeface, secondaryTypeface)
        registerBatteryReceiverIfNeeded()
        val nextTrackKey = StandbyNoLyricPolicy.buildTrackIdentityKey(packageName, title, artist)
        val isTrackIdentityChanged = lastBindTrackKey != null &&
            nextTrackKey != null &&
            lastBindTrackKey != nextTrackKey
        val isSongVersionChanged = appliedSongVersion != -1 &&
            appliedSongVersion != timeline.songVersion
        val trackChanged = isTrackIdentityChanged || isSongVersionChanged
        val untimedMode = isUntimedLyrics && !minimalMode
        val untimedModeChanged = appliedUntimedLyrics != untimedMode
        if (trackChanged || isSongVersionChanged || (untimedModeChanged && untimedMode) || !untimedMode) {
            untimedLyricsScrollY = 0f
        }
        if (trackChanged || isSongVersionChanged || minimalMode || !root.manualTouchExitEnabled) {
            cancelTimedLyricsReview()
        }
        if (trackChanged || isSongVersionChanged || minimalMode || untimedMode) {
            clearPendingSeekGuard()
        }
        if (trackChanged || isSongVersionChanged || minimalMode) {
            stopLyricsFling()
        }
        appliedUntimedLyrics = untimedMode
        if (lyricsColumn.untimedLyricsMode != untimedMode) {
            lyricsColumn.untimedLyricsMode = untimedMode
            lyricsColumn.requestLayout()
        }

        lastBindTitle = title
        lastBindArtist = artist
        lastBindPackageName = packageName
        lastBindTrackKey = nextTrackKey
        lastBindAnimatedCoverMode = StandbyAodPolicy.sanitizeAnimatedCoverMode(style.standbyAnimatedCoverMode)
        ensureAnimatedArtworkListenerRegistered()
        if (isTrackIdentityChanged) {
            previousTrackIconIdentity = lastTrackIconIdentity
            previousTrackFallbackIdentity = lastTrackFallbackIdentity
            lastTrackIconIdentity = 0
            lastTrackFallbackIdentity = 0
            if (hasVisibleRealCover()) {
                waitingForNewTrackCover = true
                showingStaticWhileAwaitingVideo = false
            }
        }
        val nextAnimatedArtwork = resolveCurrentAnimatedArtwork(
            mode = lastBindAnimatedCoverMode,
            packageName = packageName,
            title = title,
            artist = artist,
        )
        pendingTrackAnimatedArtwork = nextAnimatedArtwork
        applyAnimatedCoverState(
            artwork = nextAnimatedArtwork,
            animatedMode = lastBindAnimatedCoverMode,
            playbackActive = activePlayback,
        )
        val artworkChanged = updateArtwork(
            title = title,
            artist = artist,
            packageName = packageName,
            artworkIcon = artworkIcon,
            fallbackAlbumDrawable = fallbackAlbumDrawable,
            playing = activePlayback,
        )

        val resolvedMinimalNextPreview = when {
            !minimalMode -> ""
            explicitNextSongPreview || trackChanged -> nextSongPreviewText
            else -> nextSongPreviewText.ifBlank {
                preparedLines.firstOrNull { it.isNextSongPreview }?.content?.next.orEmpty()
            }
        }
        val effectiveLines = if (minimalMode && (!hasAppliedMinimalMode || minimalTransitionProgress >= 0.999f)) {
            emptyList()
        } else if (minimalMode) {
            // 过渡期间保留上一帧可见普通歌词行供平滑淡出，但若已切歌则立即移除旧曲预告行防止误闪。
            if (trackChanged) {
                removeStaleNextSongPreviewRows()
            }
            null
        } else {
            preparedLines
        }
        val effectiveActiveIndex = if (minimalMode) {
            -1
        } else if (untimedMode) {
            0
        } else {
            val nowUptime = SystemClock.uptimeMillis()
            val activeKey = preparedLines.getOrNull(activeIndex)?.let(::seekLineKeyOf)
            val targetKey = pendingSeekTargetKey
            val fromKey = pendingSeekFromKey
            val reachedTarget = when {
                targetKey != null -> activeKey == targetKey
                pendingSeekTargetIndex >= 0 -> activeIndex == pendingSeekTargetIndex
                else -> false
            }
            val stillOnFrom = when {
                fromKey != null -> activeKey == fromKey
                pendingSeekFromIndex >= 0 -> activeIndex == pendingSeekFromIndex
                else -> false
            }
            when {
                pendingSeekTargetIndex >= 0 && reachedTarget -> {
                    clearPendingSeekGuard()
                    activeIndex
                }
                pendingSeekTargetIndex >= 0 &&
                    nowUptime < pendingSeekUntilUptimeMs &&
                    stillOnFrom -> {
                    val resolvedTarget = when {
                        targetKey == null -> pendingSeekTargetIndex.coerceIn(0, preparedLines.lastIndex.coerceAtLeast(0))
                        preparedLines.getOrNull(pendingSeekTargetIndex)?.let(::seekLineKeyOf) == targetKey ->
                            pendingSeekTargetIndex
                        else -> preparedLines.indexOfFirst { seekLineKeyOf(it) == targetKey }
                    }
                    if (resolvedTarget >= 0) {
                        resolvedTarget
                    } else {
                        clearPendingSeekGuard()
                        activeIndex
                    }
                }
                pendingSeekTargetIndex >= 0 -> {
                    clearPendingSeekGuard()
                    activeIndex
                }
                else -> activeIndex
            }
        }
        updateMinimalMode(
            active = minimalMode,
            widgets = style.standbyNoLyricWidgets,
            playing = activePlayback,
            playbackSnapshot = playbackSnapshot,
            nextSongPreviewText = resolvedMinimalNextPreview,
            secondaryTypeface = secondaryTypeface,
            prefsOverride = prefsOverride,
            animate = hasAppliedMinimalMode && root.isShown,
            trackChanged = trackChanged,
        )

        if (appliedTimelineWordSyncVersion != timeline.version ||
            appliedTimelineWordSyncSongVersion != timeline.songVersion
        ) {
            appliedTimelineHasWordSync = !timeline.isTextMode && timeline.lines.any { line ->
                AodWordProgress.hasRealWords(line.words) || AodWordProgress.hasRealWords(line.secondaryWords)
            }
            appliedTimelineWordSyncVersion = timeline.version
            appliedTimelineWordSyncSongVersion = timeline.songVersion
        }
        if (minimalMode) {
            clearHighlightHdrImmediately()
        }

        val updateLines = effectiveLines ?: return
        val styleChanged = appliedStyle != style ||
            appliedSimplify != simplifyTraditional ||
            appliedRemoveSpaces != removeCjkSpaces
        val isNewSong = appliedSongVersion != timeline.songVersion
        val linesMatchApplied = updateLines.size == appliedLinesSignature.size &&
            updateLines.indices.all { idx ->
                standbyIdentityOf(updateLines[idx]) == appliedLinesSignature[idx]
            }
        val newSignature = if (linesMatchApplied) {
            appliedLinesSignature
        } else {
            updateLines.map(::standbyIdentityOf)
        }
        var structureChanged = !linesMatchApplied || styleChanged || isNewSong ||
            untimedModeChanged
        var diff: StandbyLineDiff? = null
        if (structureChanged && !styleChanged && !isNewSong) {
            // 仅前奏/间奏/下一首预告动态行增删：原地增量处理，不重建其他歌词行。
            diff = StandbyAodPolicy.diffDynamicLines(appliedLinesSignature, newSignature) {
                it.isInterlude || it.isNextSongPreview
            }
            if (diff != null) structureChanged = false
        }

        var insertedViews: List<View> = emptyList()
        var liveSongSwitchIntroBloom = false
        var sameSongUpdated = false
        if (structureChanged) {
            val isSameSongUpdate = !isNewSong && !styleChanged && hasInitializedFocus
            if (isSameSongUpdate) {
                val isIsomorphic = updateLines.size == itemViews.size &&
                    updateLines.indices.all { idx ->
                        itemViews[idx].isInterludeRow == updateLines[idx].isInterlude &&
                            appliedLinesSignature.getOrNull(idx)?.isNextSongPreview == updateLines[idx].isNextSongPreview
                    }
                if (isIsomorphic) {
                    val oldVisuals = pendingOldVisuals
                        ?: IdentityHashMap<View, Float>().also { pendingOldVisuals = it }
                    itemViews.forEach { item ->
                        if (item.height > 0 && !oldVisuals.containsKey(item)) {
                            oldVisuals[item] = currentVisualTop(item)
                        }
                    }
                    scrollAnimator?.cancel()
                    scrollAnimator = null
                    pendingScrollIndex = null
                    val factory = itemFactory(style, mainTypeface, secondaryTypeface)
                    updateLines.forEachIndexed { idx, prepared ->
                        itemViews[idx].bindContent(
                            prepared = prepared,
                            swapTranslation = factory.swapTranslation,
                            mainSizeSp = factory.mainSp,
                            backingSizeSp = factory.backingSp,
                            translationSizeSp = factory.translationSp,
                            backingTranslationSizeSp = factory.backingTranslationSp,
                            mainTypeface = factory.boldMainTypeface,
                            secondaryTypeface = factory.regularSecondaryTypeface,
                        )
                    }
                    sameSongUpdated = true
                    logInterludeDiag {
                        "path=sameSongInPlace lines=${updateLines.size} activeIndex=$effectiveActiveIndex songVer=${timeline.songVersion}"
                    }
                } else {
                    val priorVisuals = pendingOldVisuals
                    val oldVisualsByKey = HashMap<Triple<String, Boolean, Boolean>, ArrayDeque<Float>>(itemViews.size)
                    itemViews.forEachIndexed { idx, oldItem ->
                        val sig = appliedLinesSignature.getOrNull(idx)
                        if (sig != null && oldItem.height > 0) {
                            val key = Triple(sig.main, sig.isInterlude, sig.isNextSongPreview)
                            val y = priorVisuals?.get(oldItem) ?: currentVisualTop(oldItem)
                            oldVisualsByKey.getOrPut(key) { ArrayDeque() }.addLast(y)
                        }
                    }
                    val oldActiveVisualTop = appliedCurrentIndex.takeIf { it in itemViews.indices }?.let { idx ->
                        val activeItem = itemViews[idx]
                        if (activeItem.height > 0) priorVisuals?.get(activeItem) ?: currentVisualTop(activeItem) else null
                    }
                    val hadOldInterlude = itemViews.any { it.isInterludeRow }
                    val newHasInterlude = updateLines.any { it.isInterlude }
                    if (hadOldInterlude && !newHasInterlude) {
                        itemViews.forEach { oldItem ->
                            if (!oldItem.isInterludeRow) return@forEach
                            val visualTop = priorVisuals?.get(oldItem) ?: currentVisualTop(oldItem)
                            val widthBefore = oldItem.width
                            val heightBefore = oldItem.height
                            val leftBefore = oldItem.left
                            val alphaBefore = oldItem.alpha
                            val scaleBefore = oldItem.scaleX
                            val frozenFrame = oldItem.freezeForExit()
                            val ok = frozenFrame != null &&
                                frozenFrame.groupAlpha > 4 &&
                                frozenFrame.groupScale > 0.02f &&
                                alphaBefore > 0.02f &&
                                widthBefore > 0 &&
                                heightBefore > 0 &&
                                root.isShown
                            if (ok) {
                                launchInterludeExitGhost(
                                    removed = oldItem,
                                    frame = requireNotNull(frozenFrame),
                                    left = leftBefore,
                                    visualTop = visualTop,
                                    width = widthBefore,
                                    height = heightBefore,
                                    startAlpha = alphaBefore,
                                    startScale = scaleBefore,
                                )
                            }
                            logInterludeDiag {
                                "sameSongRebuildExitGhost launched=$ok frozen=${frozenFrame != null} alpha=$alphaBefore size=${widthBefore}x$heightBefore"
                            }
                        }
                    }
                    scrollAnimator?.cancel()
                    scrollAnimator = null
                    clearPendingStructuralLayoutObserver()
                    pendingOldVisuals = null
                    pendingInsertedSpecs = null
                    pendingScrollIndex = null
                    rebuildLyricItems(
                        preparedLines = updateLines,
                        style = style,
                        mainTypeface = mainTypeface,
                        secondaryTypeface = secondaryTypeface,
                    )
                    val newOldVisuals = IdentityHashMap<View, Float>()
                    val inserted = ArrayList<View>(1)
                    updateLines.forEachIndexed { idx, prepared ->
                        val newItem = itemViews[idx]
                        val key = Triple(prepared.content.main, prepared.isInterlude, prepared.isNextSongPreview)
                        val matchedY = oldVisualsByKey[key]?.removeFirstOrNull()
                        if (matchedY != null) {
                            newOldVisuals[newItem] = matchedY
                        }
                        if (style.standbyInterludeDots && !hadOldInterlude && prepared.isInterlude) {
                            newItem.setVisualAlpha(StandbyAodPolicy.INSERT_START_ALPHA)
                            newItem.scaleX = StandbyAodPolicy.INSERT_START_SCALE
                            newItem.scaleY = StandbyAodPolicy.INSERT_START_SCALE
                            inserted += newItem
                        }
                    }
                    if (effectiveActiveIndex in itemViews.indices) {
                        val activeView = itemViews[effectiveActiveIndex]
                        if (!newOldVisuals.containsKey(activeView) &&
                            oldActiveVisualTop != null &&
                            !inserted.contains(activeView)
                        ) {
                            newOldVisuals[activeView] = oldActiveVisualTop
                        }
                    }
                    if (newOldVisuals.isNotEmpty()) {
                        pendingOldVisuals = newOldVisuals
                    }
                    insertedViews = inserted
                    sameSongUpdated = true
                    logInterludeDiag {
                        "path=sameSongRebuild oldLines=${appliedLinesSignature.size} newLines=${updateLines.size} matched=${newOldVisuals.size} activeIndex=$effectiveActiveIndex inserted=${inserted.size} songVer=${timeline.songVersion}"
                    }
                }
            } else {
                val wasPreviousSongShown = isNewSong && appliedSongVersion != -1 && root.isShown
                scrollAnimator?.cancel()
                scrollAnimator = null
                clearPendingStructuralLayoutObserver()
                pendingOldVisuals = null
                pendingInsertedSpecs = null
                pendingScrollIndex = null
                clearExitingInterludeGhosts()
                setLyricsTranslationY(0f)
                hasInitializedFocus = false
                rebuildLyricItems(
                    preparedLines = updateLines,
                    style = style,
                    mainTypeface = mainTypeface,
                    secondaryTypeface = secondaryTypeface,
                )
                if (wasPreviousSongShown && style.standbyInterludeDots &&
                    effectiveActiveIndex in updateLines.indices &&
                    updateLines[effectiveActiveIndex].isInterlude
                ) {
                    val introItem = itemViews[effectiveActiveIndex]
                    introItem.setVisualAlpha(StandbyAodPolicy.INSERT_START_ALPHA)
                    introItem.scaleX = StandbyAodPolicy.INSERT_START_SCALE
                    introItem.scaleY = StandbyAodPolicy.INSERT_START_SCALE
                    insertedViews = listOf(introItem)
                    liveSongSwitchIntroBloom = true
                }
                logInterludeDiag {
                    "path=newSongRebuild lines=${updateLines.size} activeIndex=$effectiveActiveIndex isNewSong=$isNewSong styleChanged=$styleChanged introBloom=$liveSongSwitchIntroBloom songVer=${timeline.songVersion}"
                }
            }
            appliedLinesSignature = newSignature
            appliedPreparedLines = updateLines
            appliedStyle = style
            appliedSimplify = simplifyTraditional
            appliedRemoveSpaces = removeCjkSpaces
            appliedTimelineVersion = timeline.version
            appliedSongVersion = timeline.songVersion
        } else if (diff != null) {
            insertedViews = applyIncrementalLineChanges(
                diff = diff,
                preparedLines = updateLines,
                style = style,
                mainTypeface = mainTypeface,
                secondaryTypeface = secondaryTypeface,
            )
            appliedLinesSignature = newSignature
            appliedPreparedLines = updateLines
            appliedTimelineVersion = timeline.version
            appliedSongVersion = timeline.songVersion
        } else if (appliedTimelineVersion != timeline.version || appliedSongVersion != timeline.songVersion) {
            appliedTimelineVersion = timeline.version
            appliedSongVersion = timeline.songVersion
        }
        val incrementalEdited = diff != null

        val indexChanged = structureChanged || incrementalEdited || appliedCurrentIndex != effectiveActiveIndex
        appliedCurrentIndex = effectiveActiveIndex

        if (minimalMode) {
            clearHighlightHdrImmediately()
            itemViews.forEach {
                it.unbindWordSync()
            }
            scrollAnimator?.cancel()
            scrollAnimator = null
            hasInitializedFocus = true
        } else if (untimedMode) {
            clearHighlightHdrImmediately()
            itemViews.forEach {
                it.unbindWordSync()
            }
            scrollAnimator?.cancel()
            scrollAnimator = null
            if (indexChanged || structureChanged || untimedModeChanged) {
                updateItemVisuals(
                    activeIndex = effectiveActiveIndex,
                    style = style,
                    animate = false,
                    insertedViews = emptyList(),
                )
            }
            resetItemTranslations()
            applyUntimedScrollTranslation()
            hasInitializedFocus = true
        } else {
            bindWordSyncForActiveLine(
                preparedLines = updateLines,
                activeIndex = effectiveActiveIndex,
                style = style,
                simplifyTraditional = simplifyTraditional,
                playing = activePlayback,
            )

            if (indexChanged && !timedReviewActive) {
                val animate = (hasInitializedFocus && (!structureChanged || sameSongUpdated)) || liveSongSwitchIntroBloom
                updateItemVisuals(
                    activeIndex = effectiveActiveIndex,
                    style = style,
                    animate = animate,
                    insertedViews = insertedViews,
                )
                if (incrementalEdited || pendingOldVisuals != null || pendingInsertedSpecs != null) {
                    // 滚动、FLIP 残差与新插入动态行缩放淡入在布局完成后由统一动画注入，保证帧 0 零跳变。
                    requestStructuralLayout()
                } else {
                    scrollToActiveLine(activeIndex = effectiveActiveIndex, animate = animate)
                }
                hasInitializedFocus = true
            } else if (indexChanged && timedReviewActive) {
                hasInitializedFocus = true
                if (structureChanged || incrementalEdited) applyTimedReviewVisuals()
            } else if (timedReviewActive && (structureChanged || incrementalEdited)) {
                applyTimedReviewVisuals()
            }
        }

        syncKeepAlive(
            playing = activePlayback,
            needsStaticFrame = structureChanged || indexChanged || artworkChanged || clockChanged ||
                untimedModeChanged,
        )
    }

    /**
     * 竖屏无词方案 A：把有词↔无词过渡进度与信息块高度同步到封面层与内容行，
     * 使静态封面与下方日期/时钟/曲目/进度条等宽对齐并整体垂直居中；动态封面保持顶部全出血。
     */
    private fun syncPortraitNoLyricPlanA() {
        val fraction = if (hasAppliedMinimalMode || minimalModeActive) {
            minimalTransitionProgress.coerceIn(0f, 1f)
        } else {
            0f
        }
        (contentRowView as? StandbyContentRow)?.setPortraitNoLyricFraction(fraction)
        val infoH = (minimalContainer as? StandbyMinimalContainerLayout)
            ?.takeIf { fraction > 0f }
            ?.portraitContentHeightPx()
            ?: 0f
        if (infoH <= 0f && fraction > 0f && root.heroCoverLayer.isLaidOut) {
            // 信息块尚未测量（组件暂时全部隐藏）时保留上一份高度，避免封面尺寸来回跳。
            root.heroCoverLayer.setPortraitNoLyricPlanA(fraction, lastPortraitNoLyricInfoHeightPx)
            return
        }
        if (infoH > 0f) lastPortraitNoLyricInfoHeightPx = infoH
        root.heroCoverLayer.setPortraitNoLyricPlanA(fraction, infoH)
    }

    private var lastPortraitNoLyricInfoHeightPx: Float = 0f

    private fun syncMinimalOrientationMetrics() {
        val (containerW, containerH) = resolveContainerDimensions()
        val geometry = root.resolveCanvasGeometryForContainer(containerW, containerH)
        val insets = root.landscapeCutoutInsets
        val isPortrait = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = geometry.canvasWidth.toFloat(),
            canvasHeight = geometry.canvasHeight.toFloat(),
            cutoutLeft = insets.left.toFloat(),
            cutoutRight = insets.right.toFloat(),
            density = density,
            fullHeightFraction = fullHeightCoverFraction,
            coverAspectRatio = currentCoverAspectRatio,
            cutoutTop = insets.top.toFloat(),
            cutoutBottom = insets.bottom.toFloat(),
            isAnimatedCoverSource = currentIsAnimatedCoverSource,
        ).isPortraitLayout
        applyMinimalOrientationMetrics(isPortrait)
    }

    private fun applyMinimalOrientationMetrics(isPortrait: Boolean) {
        if (lastMinimalPortraitLayout == isPortrait) return
        lastMinimalPortraitLayout = isPortrait
        minimalAnchorsDirty = true
        val m = StandbyNoLyricPolicy.resolveMinimalLayoutMetrics(isPortrait)
        minimalClockTimeView?.setTextSize(TypedValue.COMPLEX_UNIT_SP, m.bigClockTextSizeSp)
        minimalClockTimeView?.gravity = if (isPortrait) Gravity.START else Gravity.END
        minimalTitleView?.setTextSize(TypedValue.COMPLEX_UNIT_SP, m.titleTextSizeSp)
        minimalClockMetaColumn?.gravity = if (isPortrait) Gravity.START else Gravity.END
        minimalDateView?.gravity = if (isPortrait) Gravity.START else Gravity.END
        minimalNotificationIconsView?.let { icons ->
            val lp = icons.layoutParams as? LinearLayout.LayoutParams
            if (lp != null) {
                val targetGravity = if (isPortrait) Gravity.START else Gravity.END
                if (lp.gravity != targetGravity) {
                    lp.gravity = targetGravity
                    icons.layoutParams = lp
                }
            }
        }
        syncMinimalWidgetMargins()
    }

    internal fun syncMinimalWidgetMargins() {
        val container = minimalContainer ?: return
        val isPortrait = lastMinimalPortraitLayout ?: (root.height > root.width)
        val m = StandbyNoLyricPolicy.resolveMinimalLayoutMetrics(isPortrait)

        val hasClock = minimalClockTimeView?.visibility == View.VISIBLE
        val hasDate = minimalDateView?.visibility == View.VISIBLE
        val hasIcons = minimalNotificationIconsView?.visibility == View.VISIBLE
        // 竖屏方案 A：日期行水平排列，通知图标位于日期右侧并与日期垂直居中。
        minimalClockMetaColumn?.let { meta ->
            val targetOrientation = if (isPortrait) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            if (meta.orientation != targetOrientation) meta.orientation = targetOrientation
            val targetGravity = if (isPortrait) Gravity.CENTER_VERTICAL or Gravity.START else Gravity.END
            if (meta.gravity != targetGravity) meta.gravity = targetGravity
        }
        minimalNotificationIconsView?.let { icons ->
            val lp = icons.layoutParams as? LinearLayout.LayoutParams
            if (lp != null) {
                val gap = if (hasDate) {
                    (StandbyNoLyricPolicy.MINIMAL_DATE_TO_ICONS_GAP_DP * density).roundToInt()
                } else {
                    0
                }
                val targetTop = if (isPortrait) 0 else gap
                val targetStart = if (isPortrait && hasDate) {
                    (StandbyNoLyricPolicy.PORTRAIT_NO_LYRIC_DATE_TO_ICONS_GAP_DP * density).roundToInt()
                } else {
                    0
                }
                val targetGravity = if (isPortrait) Gravity.CENTER_VERTICAL else Gravity.END
                if (lp.topMargin != targetTop || lp.marginStart != targetStart || lp.gravity != targetGravity) {
                    lp.topMargin = targetTop
                    lp.marginStart = targetStart
                    lp.gravity = targetGravity
                    icons.layoutParams = lp
                }
            }
        }
        minimalClockMetaColumn?.let { meta ->
            // 横屏：日期始终占第一行。图标为空时补足第二行原有高度，分别取整以免出现 1px 跳动。
            // 竖屏方案 A：图标与日期同行，不再预留第二行高度。
            val reserved = if (!isPortrait && hasDate && !hasIcons) {
                (StandbyNoLyricPolicy.NOTIFICATION_ICON_SIZE_DP * density).roundToInt() +
                    (StandbyNoLyricPolicy.MINIMAL_DATE_TO_ICONS_GAP_DP * density).roundToInt()
            } else 0
            val bottom = if (isPortrait) 0 else (m.metaBottomPaddingDp * density).roundToInt() + reserved
            if (meta.paddingBottom != bottom) meta.setPadding(0, 0, 0, bottom)
            val metaVisible = hasDate || hasIcons
            meta.visibility = if (metaVisible) View.VISIBLE else View.GONE
            val lp = meta.layoutParams as? LinearLayout.LayoutParams
            if (lp != null) {
                val targetStart = if (hasClock && !isPortrait) {
                    (StandbyNoLyricPolicy.MINIMAL_CLOCK_TO_META_GAP_DP * density).roundToInt()
                } else {
                    0
                }
                if (lp.marginStart != targetStart) {
                    lp.marginStart = targetStart
                    meta.layoutParams = lp
                }
            }
        }
        val hasClockRow = hasClock || hasDate || hasIcons
        minimalClockRow?.visibility = if (hasClockRow) View.VISIBLE else View.GONE

        val hasTitle = minimalTitleView?.visibility == View.VISIBLE
        val hasArtist = minimalArtistView?.visibility == View.VISIBLE
        val hasRhythm = minimalRhythmView?.visibility == View.VISIBLE
        minimalRhythmView?.let { rhythm ->
            val lp = rhythm.layoutParams as? LinearLayout.LayoutParams
            if (lp != null) {
                val targetStart = if (hasTitle || hasArtist) {
                    (StandbyNoLyricPolicy.MINIMAL_TRACK_TO_RHYTHM_GAP_DP * density).roundToInt()
                } else {
                    0
                }
                if (lp.marginStart != targetStart) {
                    lp.marginStart = targetStart
                    rhythm.layoutParams = lp
                }
            }
        }
        val hasTrackRow = hasTitle || hasArtist || hasRhythm
        minimalTrackRow?.let { row ->
            row.visibility = if (hasTrackRow) View.VISIBLE else View.GONE
            val lp = row.layoutParams as? LinearLayout.LayoutParams
            if (lp != null) {
                val targetTop = if (isPortrait && hasClockRow) {
                    (m.clockToTrackGapDp * density).roundToInt()
                } else {
                    0
                }
                if (lp.topMargin != targetTop) {
                    lp.topMargin = targetTop
                    row.layoutParams = lp
                }
            }
        }
        (container as? StandbyMinimalContainerLayout)?.updateBottomGroupSpacing(
            isPortrait = isPortrait,
            hasClockRow = hasClockRow,
            hasTrackRow = hasTrackRow,
            hasProgress = minimalProgressView?.visibility == View.VISIBLE,
            hasNextSong = minimalNextSongView?.visibility == View.VISIBLE,
        )

        var hasAbove = hasClockRow || hasTrackRow
        minimalProgressView?.let { prog ->
            if (prog.visibility == View.VISIBLE) {
                val lp = prog.layoutParams as? LinearLayout.LayoutParams
                if (lp != null) {
                    val targetTop = if (if (isPortrait) hasAbove else hasTrackRow) {
                        (StandbyNoLyricPolicy.MINIMAL_TRACK_TO_PROGRESS_GAP_DP * density).roundToInt()
                    } else {
                        0
                    }
                    if (lp.topMargin != targetTop) {
                        lp.topMargin = targetTop
                        prog.layoutParams = lp
                    }
                }
                hasAbove = true
            }
        }
        minimalNextSongView?.let { previewView ->
            if (previewView.visibility == View.VISIBLE) {
                val lp = previewView.layoutParams as? LinearLayout.LayoutParams
                if (lp != null) {
                    val hasPrevInBottom = hasTrackRow || minimalProgressView?.visibility == View.VISIBLE
                    val targetTop = if (if (isPortrait) hasAbove else hasPrevInBottom) {
                        (StandbyNoLyricPolicy.NEXT_SONG_PREVIEW_TOP_GAP_DP * density).roundToInt()
                    } else {
                        0
                    }
                    if (lp.topMargin != targetTop) {
                        lp.topMargin = targetTop
                        previewView.layoutParams = lp
                    }
                }
                hasAbove = true
            }
        }
        minimalAnchorsDirty = true
        container.visibility = if (hasAbove && (minimalModeActive || minimalTransitionProgress > 0.001f)) {
            View.VISIBLE
        } else {
            View.GONE
        }
    }

    private fun layoutOriginInAncestor(view: View, ancestor: View): Pair<Float, Float>? {
        if (view.width <= 0 || view.height <= 0) return null
        var x = 0f
        var y = 0f
        var current: View? = view
        while (current != null && current !== ancestor) {
            x += current.left.toFloat()
            y += current.top.toFloat()
            current = current.parent as? View
        }
        return if (current === ancestor) x to y else null
    }

    private fun computeGlyphTopOffsetPx(textView: TextView, includeTitleCap: Boolean = true): Float {
        val sample = textView.text?.toString().orEmpty().ifEmpty { TITLE_CAP_SAMPLE }
        return computeStandbyGlyphTopInsetPx(
            paint = textView.paint,
            sampleText = sample,
            textSizePx = textView.textSize,
            includeTitleCap = includeTitleCap,
        )
    }

    private fun computeBaselineOffsetPx(textView: TextView): Float {
        val b = textView.baseline
        if (b > 0) return b.toFloat()
        return (-textView.paint.fontMetrics.ascent).coerceAtLeast(1f)
    }

    private fun computeInkRightOffsetPx(textView: TextView): Float {
        val w = textView.width.takeIf { it > 0 } ?: textView.measuredWidth.coerceAtLeast(1)
        val layout = textView.layout
        return if (layout != null && layout.lineCount > 0) {
            (textView.paddingLeft + layout.getLineRight(0)).coerceIn(0f, w.toFloat())
        } else {
            w.toFloat()
        }
    }

    private fun computeInkLeftOffsetPx(textView: TextView): Float {
        val layout = textView.layout
        return if (layout != null && layout.lineCount > 0) {
            (textView.paddingLeft + layout.getLineLeft(0)).coerceAtLeast(0f)
        } else {
            textView.paddingLeft.toFloat()
        }
    }

    private fun ensureMinimalBoundsReadyForMorph(container: View) {
        val row = contentRowView ?: return
        val w = rightPanel.width.takeIf { it > 0 } ?: rightPanel.measuredWidth
        val h = rightPanel.height.takeIf { it > 0 } ?: rightPanel.measuredHeight
        if (w <= 0 || h <= 0) return
        val needsMeasure = container.width <= 0 || container.height <= 0 ||
            container.measuredWidth != w || container.measuredHeight != h ||
            (minimalClockTimeView?.visibility == View.VISIBLE && (minimalClockTimeView.width <= 0 || minimalClockTimeView.height <= 0)) ||
            (minimalTitleView?.visibility == View.VISIBLE && (minimalTitleView.width <= 0 || minimalTitleView.height <= 0)) ||
            (minimalArtistView?.visibility == View.VISIBLE && (minimalArtistView.width <= 0 || minimalArtistView.height <= 0))
        if (!needsMeasure) return
        val l = rightPanel.left
        val t = rightPanel.top
        container.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
        )
        container.layout(l, t, l + w, t + h)
        if (row.isAttachedToWindow) {
            minimalAnchorsDirty = true
        }
    }

    private fun resolveSharedTextAnchor(
        view: TextView?,
        ancestor: View,
        isEndAligned: Boolean,
        alignTopInk: Boolean,
        defaultColor: Int,
        includeTitleCap: Boolean = true,
    ): SharedTextAnchor? {
        if (view == null || view.visibility != View.VISIBLE || view.text.isNullOrEmpty()) return null
        val origin = layoutOriginInAncestor(view, ancestor) ?: return null
        val localX = if (isEndAligned) computeInkRightOffsetPx(view) else computeInkLeftOffsetPx(view)
        val localY = if (alignTopInk) computeGlyphTopOffsetPx(view, includeTitleCap = includeTitleCap) else computeBaselineOffsetPx(view)
        return SharedTextAnchor(
            xInAncestor = origin.first + localX,
            yInAncestor = origin.second + localY,
            localPivotX = localX,
            localPivotY = localY,
            textSizePx = view.textSize.coerceAtLeast(1f),
            colorArgb = defaultColor,
        )
    }

    private fun refreshSharedElementAnchorsIfNeeded() {
        val ancestor = contentRowView ?: return
        val container = minimalContainer ?: return
        val isPortrait = lastMinimalPortraitLayout ?: (root.height > root.width)
        val key = buildString {
            append(isPortrait).append('|')
            append(rightPanel.width).append('x').append(rightPanel.height).append('|')
            append(container.left).append(',').append(container.top).append('|')
            append(clockTimeView.text).append('|').append(minimalClockTimeView?.text).append('|')
            append(clockExtraView.text).append('|').append(minimalDateView?.text).append('|')
            append(titleView.text).append('|').append(minimalTitleView?.text).append('|')
            append(artistView.text).append('|').append(minimalArtistView?.text).append('|')
            append(minimalNotificationIconsView?.visibility).append('|')
            append(minimalProgressView?.visibility).append('|')
            append(minimalNextSongView?.visibility).append('|')
            append(minimalRhythmView?.visibility)
        }
        if (!minimalAnchorsDirty && key == lastMinimalClockAnchorKey) return
        ensureMinimalBoundsReadyForMorph(container)
        lastMinimalClockAnchorKey = key
        minimalAnchorsDirty = false
        val clockEndAligned = !isPortrait
        cachedClockFromAnchor = resolveSharedTextAnchor(
            view = clockTimeView,
            ancestor = ancestor,
            isEndAligned = clockEndAligned,
            alignTopInk = true,
            defaultColor = StandbyAodPolicy.CLOCK_COLOR_ARGB,
            includeTitleCap = false,
        )
        cachedClockToAnchor = resolveSharedTextAnchor(
            view = minimalClockTimeView,
            ancestor = ancestor,
            isEndAligned = clockEndAligned,
            alignTopInk = true,
            defaultColor = StandbyAodPolicy.TITLE_COLOR_ARGB,
            includeTitleCap = false,
        )
        cachedDateFromAnchor = resolveSharedTextAnchor(
            view = clockExtraView,
            ancestor = ancestor,
            isEndAligned = !isPortrait,
            alignTopInk = false,
            defaultColor = StandbyAodPolicy.CLOCK_EXTRA_COLOR_ARGB,
        )
        cachedDateToAnchor = resolveSharedTextAnchor(
            view = minimalDateView,
            ancestor = ancestor,
            isEndAligned = !isPortrait,
            alignTopInk = false,
            defaultColor = StandbyNoLyricPolicy.MINIMAL_DATE_COLOR_ARGB,
        )
        cachedTitleFromAnchor = resolveSharedTextAnchor(
            view = titleView,
            ancestor = ancestor,
            isEndAligned = false,
            alignTopInk = false,
            defaultColor = StandbyAodPolicy.TITLE_COLOR_ARGB,
        )
        cachedTitleToAnchor = resolveSharedTextAnchor(
            view = minimalTitleView,
            ancestor = ancestor,
            isEndAligned = false,
            alignTopInk = false,
            defaultColor = StandbyNoLyricPolicy.MINIMAL_TITLE_COLOR_ARGB,
        )
        cachedArtistFromAnchor = resolveSharedTextAnchor(
            view = artistView,
            ancestor = ancestor,
            isEndAligned = false,
            alignTopInk = false,
            defaultColor = StandbyAodPolicy.ARTIST_COLOR_ARGB,
        )
        cachedArtistToAnchor = resolveSharedTextAnchor(
            view = minimalArtistView,
            ancestor = ancestor,
            isEndAligned = false,
            alignTopInk = false,
            defaultColor = StandbyNoLyricPolicy.MINIMAL_ARTIST_COLOR_ARGB,
        )
    }

    private fun applyHeroMorph(
        toView: TextView?,
        fromAnchor: SharedTextAnchor?,
        toAnchor: SharedTextAnchor?,
        morphFactorX: Float,
        morphFactorY: Float = morphFactorX,
        heroAlpha: Float,
        extraFitScale: Float = 1f,
    ) {
        val target = toView ?: return
        target.alpha = heroAlpha
        if (toAnchor == null || target.visibility != View.VISIBLE) {
            target.translationX = 0f
            target.translationY = 0f
            target.scaleX = extraFitScale
            target.scaleY = extraFitScale
            return
        }
        target.pivotX = toAnchor.localPivotX
        target.pivotY = toAnchor.localPivotY
        if (fromAnchor == null || (morphFactorX >= 0.999f && morphFactorY >= 0.999f)) {
            target.translationX = 0f
            target.translationY = 0f
            target.scaleX = extraFitScale
            target.scaleY = extraFitScale
            target.setTextColor(toAnchor.colorArgb)
            return
        }
        val startScale = (fromAnchor.textSizePx / toAnchor.textSizePx).coerceIn(0.25f, 2.5f)
        target.translationX = (fromAnchor.xInAncestor - toAnchor.xInAncestor) * (1f - morphFactorX)
        target.translationY = (fromAnchor.yInAncestor - toAnchor.yInAncestor) * (1f - morphFactorY)
        val scaleFactor = if (morphFactorX == morphFactorY) morphFactorX else morphFactorY
        val s = StandbyAodPolicy.lerp(startScale, extraFitScale, scaleFactor)
        target.scaleX = s
        target.scaleY = s
        target.setTextColor(
            StandbyNoLyricPolicy.interpolateColorArgb(
                fromAnchor.colorArgb,
                toAnchor.colorArgb,
                scaleFactor,
            ),
        )
    }

    internal fun applyMinimalTransitionFrame(progress: Float) {
        val clamped = progress.coerceIn(0f, 1f)
        minimalTransitionProgress = clamped
        syncPortraitNoLyricPlanA()
        val container = minimalContainer ?: return
        val frame = StandbyNoLyricPolicy.evaluateTransitionFrame(
            progress = clamped,
            density = density,
        )
        titleRow.alpha = frame.normalHeaderAlpha
        artistRow.alpha = frame.normalHeaderAlpha
        lyricsViewport.alpha = frame.lyricsAlpha
        lyricsTransitionY = frame.lyricsTranslationY
        lyricsViewport.translationY = lyricsTransitionY + lyricsShiftY
        minimalExtrasTransitionY = frame.extrasTranslationY

        if (clamped <= 0f) {
            container.visibility = if (minimalModeActive) View.VISIBLE else View.GONE
            minimalContainerBaseAlpha = 0f
            applyMorphPanelTransformToMinimalContainer()
            minimalClockTimeView?.apply {
                alpha = 0f; translationX = 0f; translationY = 0f; scaleX = 1f; scaleY = 1f
            }
            minimalDateView?.apply {
                alpha = 0f; translationX = 0f; translationY = 0f; scaleX = 1f; scaleY = 1f
            }
            minimalTitleView?.apply {
                alpha = 0f; translationX = 0f; translationY = 0f; scaleX = 1f; scaleY = 1f
            }
            minimalArtistView?.apply {
                alpha = 0f; translationX = 0f; translationY = 0f; scaleX = 1f; scaleY = 1f
            }
            minimalNotificationIconsView?.apply { alpha = 0f; translationY = minimalExtrasTransitionY }
            minimalRhythmView?.apply { alpha = 0f; translationY = minimalExtrasTransitionY }
            minimalProgressView?.apply { alpha = 0f; translationY = minimalExtrasTransitionY + songShiftY }
            minimalNextSongView?.apply { alpha = 0f; translationY = minimalExtrasTransitionY + songShiftY }
            return
        }
        container.visibility = View.VISIBLE
        minimalContainerBaseAlpha = 1f
        applyMorphPanelTransformToMinimalContainer()
        refreshSharedElementAnchorsIfNeeded()
        val clockFitScale = (container as? StandbyMinimalContainerLayout)?.lastClockFitScale ?: 1f
        val isPortrait = lastMinimalPortraitLayout ?: (root.height > root.width)
        val metaPlacedBelow = (minimalClockRow as? StandbyMinimalClockRowLayout)?.metaPlacedBelow == true
        // 横屏日期从大时钟下方滑向左侧时，水平先行让位、垂直稍后抬升（纯 p 对称函数，反向零跳变、全程零撞字）。
        val dateMorphX = if (!isPortrait && !metaPlacedBelow) {
            StandbyAodPolicy.smootherStep((clamped / 0.60f).coerceIn(0f, 1f))
        } else {
            frame.morphFactor
        }
        val dateMorphY = if (!isPortrait && !metaPlacedBelow) {
            StandbyAodPolicy.smootherStep(((clamped - 0.18f) / 0.82f).coerceIn(0f, 1f))
        } else {
            frame.morphFactor
        }
        applyHeroMorph(
            toView = minimalClockTimeView,
            fromAnchor = cachedClockFromAnchor,
            toAnchor = cachedClockToAnchor,
            morphFactorX = frame.morphFactor,
            heroAlpha = frame.heroAlpha,
            extraFitScale = clockFitScale,
        )
        applyHeroMorph(
            toView = minimalDateView,
            fromAnchor = cachedDateFromAnchor,
            toAnchor = cachedDateToAnchor,
            morphFactorX = dateMorphX,
            morphFactorY = dateMorphY,
            heroAlpha = frame.heroSecondaryAlpha,
        )
        applyHeroMorph(
            toView = minimalTitleView,
            fromAnchor = cachedTitleFromAnchor,
            toAnchor = cachedTitleToAnchor,
            morphFactorX = frame.trackFactor,
            heroAlpha = frame.heroSecondaryAlpha,
        )
        applyHeroMorph(
            toView = minimalArtistView,
            fromAnchor = cachedArtistFromAnchor,
            toAnchor = cachedArtistToAnchor,
            morphFactorX = frame.trackFactor,
            heroAlpha = frame.heroSecondaryAlpha,
        )

        minimalNotificationIconsView?.apply {
            alpha = frame.extrasAlpha
            translationY = minimalExtrasTransitionY
        }
        minimalRhythmView?.apply {
            alpha = frame.extrasAlpha
            translationY = minimalExtrasTransitionY
        }
        minimalProgressView?.apply {
            alpha = frame.extrasAlpha
            translationY = minimalExtrasTransitionY + songShiftY
        }
        minimalNextSongView?.apply {
            alpha = frame.extrasAlpha
            translationY = minimalExtrasTransitionY + songShiftY
        }
    }

    internal fun snapshotMinimalTransitionForTest(): MinimalTransitionTelemetry {
        val ancestor = contentRowView ?: rightPanel
        val container = minimalContainer as? StandbyMinimalContainerLayout
        val isPortrait = lastMinimalPortraitLayout ?: (root.height > root.width)
        val p = minimalTransitionProgress
        val frame = StandbyNoLyricPolicy.evaluateTransitionFrame(p, density = density)
        val useMinimal = frame.sharedElementOwnedByMinimal
        val activeClock = if (useMinimal) minimalClockTimeView else clockTimeView
        val activeTitle = if (useMinimal) minimalTitleView else titleView
        val activeArtist = if (useMinimal) minimalArtistView else artistView
        val activeDate = if (useMinimal) minimalDateView else clockExtraView

        fun visibleAnchor(tv: TextView?, end: Boolean, topInk: Boolean): Triple<Float, Float, Float> {
            if (tv == null || tv.visibility != View.VISIBLE || tv.alpha <= 0.001f) return Triple(Float.NaN, Float.NaN, 1f)
            val origin = layoutOriginInAncestor(tv, ancestor) ?: return Triple(Float.NaN, Float.NaN, tv.scaleX)
            val lx = if (end) computeInkRightOffsetPx(tv) else computeInkLeftOffsetPx(tv)
            val ly = if (topInk) computeGlyphTopOffsetPx(tv, includeTitleCap = false) else computeBaselineOffsetPx(tv)
            val vx = origin.first + tv.translationX + tv.pivotX + (lx - tv.pivotX) * tv.scaleX
            val vy = origin.second + tv.translationY + tv.pivotY + (ly - tv.pivotY) * tv.scaleY
            return Triple(vx, vy, tv.scaleX)
        }
        val (clockX, clockY, clockS) = visibleAnchor(activeClock, end = !isPortrait, topInk = true)
        val (titleX, titleY, titleS) = visibleAnchor(activeTitle, end = false, topInk = false)
        val (artistX, artistY, artistS) = visibleAnchor(activeArtist, end = false, topInk = false)
        val (dateX, dateY, _) = visibleAnchor(activeDate, end = !isPortrait, topInk = false)

        val bottomCandidate = listOfNotNull(
            minimalNextSongView?.takeIf { it.visibility == View.VISIBLE },
            minimalProgressView?.takeIf { it.visibility == View.VISIBLE },
            minimalTrackRow?.takeIf { it.visibility == View.VISIBLE },
        ).firstOrNull()
        val lastBottom = bottomCandidate?.let { v ->
            layoutOriginInAncestor(v, ancestor)?.let { it.second + v.height + v.translationY }
        } ?: Float.NaN
        val coverOrigin = layoutOriginInAncestor(coverCard, root)
        val rowOrigin = layoutOriginInAncestor(ancestor, root)
        val coverTopInContent = if (coverOrigin != null && rowOrigin != null) coverOrigin.second - rowOrigin.second else Float.NaN
        val coverBottomInContent = if (!coverTopInContent.isNaN()) coverTopInContent + coverCard.height else Float.NaN
        return MinimalTransitionTelemetry(
            progress = p,
            morphFactor = frame.morphFactor,
            normalHeaderAlpha = titleRow.alpha,
            lyricsAlpha = lyricsViewport.alpha,
            extrasAlpha = frame.extrasAlpha,
            clockAlpha = activeClock?.alpha ?: 0f,
            clockVisibleTopInk = clockY,
            clockVisibleRightInk = clockX,
            clockScale = clockS,
            titleAlpha = activeTitle?.alpha ?: 0f,
            titleVisibleLeft = titleX,
            titleVisibleBaseline = titleY,
            titleScale = titleS,
            artistAlpha = activeArtist?.alpha ?: 0f,
            artistVisibleLeft = artistX,
            artistVisibleBaseline = artistY,
            artistScale = artistS,
            dateAlpha = activeDate?.alpha ?: 0f,
            dateVisibleRight = dateX,
            dateVisibleBaseline = dateY,
            lastVisibleBottomInContent = lastBottom,
            coverTopInContent = coverTopInContent,
            coverBottomInContent = coverBottomInContent,
            safeTopInPanel = container?.lastSafeTopPx ?: 0f,
            safeBottomInPanel = container?.lastSafeBottomPx ?: rightPanel.height.toFloat(),
            clockBottomInPanel = container?.lastClockGroupBottomPx ?: 0f,
            bottomGroupTopInPanel = container?.lastBottomGroupTopPx ?: 0f,
            isPortrait = isPortrait,
        )
    }

    private fun refreshMinimalFrame() {
        val now = SystemClock.elapsedRealtime()
        if (!released && now - lastMinimalFrameRefreshMs >= 32L) {
            lastMinimalFrameRefreshMs = now
            acquireDrawWakeLock()
            NotificationMediaAodLyricHooker.requestAodFrameRefresh(null)
        }
    }

    private fun removeStaleNextSongPreviewRows() {
        var idx = itemViews.lastIndex
        var removedAny = false
        while (idx >= 0) {
            val view = itemViews[idx]
            if (view.isNextSongPreviewRow) {
                view.cancelVisualAnimation()
                view.unbindWordSync()
                lyricsColumn.removeView(view)
                itemViews.removeAt(idx)
                if (idx < appliedLinesSignature.size) {
                    appliedLinesSignature = appliedLinesSignature.toMutableList().also { it.removeAt(idx) }
                }
                if (idx < appliedPreparedLines.size) {
                    appliedPreparedLines = appliedPreparedLines.toMutableList().also { it.removeAt(idx) }
                }
                if (appliedCurrentIndex > idx) {
                    appliedCurrentIndex -= 1
                } else if (appliedCurrentIndex == idx) {
                    appliedCurrentIndex = -1
                }
                removedAny = true
            }
            idx--
        }
        if (removedAny && appliedCurrentIndex >= itemViews.size) {
            appliedCurrentIndex = itemViews.lastIndex
        }
    }

    private fun updateMinimalMode(
        active: Boolean,
        widgets: Int,
        playing: Boolean,
        playbackSnapshot: StandbyPlaybackSnapshot,
        nextSongPreviewText: String,
        secondaryTypeface: Typeface?,
        prefsOverride: SharedPreferences?,
        animate: Boolean,
        trackChanged: Boolean = false,
    ) {
        val container = minimalContainer ?: return
        val wasInitialized = hasAppliedMinimalMode
        val modeChanged = !wasInitialized || minimalModeActive != active
        hasAppliedMinimalMode = true
        minimalModeActive = active
        // 保持 rightPanel 顶部对齐，标题/歌手/时钟与组件通过 translationY 连续插值，绝不跳切 gravity。
        val rightLinear = rightPanel as? LinearLayout
        if (rightLinear != null && (rightLinear.gravity and Gravity.VERTICAL_GRAVITY_MASK) != Gravity.TOP) {
            rightLinear.gravity = (rightLinear.gravity and Gravity.HORIZONTAL_GRAVITY_MASK) or Gravity.TOP
        }

        val cleanWidgets = StandbyNoLyricPolicy.sanitizeWidgets(widgets)
        val rhythmEnabled = active && StandbyNoLyricPolicy.hasAudioRhythm(cleanWidgets)
        val progressEnabled = active && StandbyNoLyricPolicy.hasProgressBar(cleanWidgets)
        val iconsEnabled = active && StandbyNoLyricPolicy.hasNotificationIcons(cleanWidgets)

        // 若正处于「极简 → 有词」退场过渡中，先保留组件可见以淡出，待动画终点再隐藏并释放。
        val keepMinimalForExitTransition = !active && wasInitialized && modeChanged && animate && minimalTransitionProgress > 0.001f
        syncMinimalOrientationMetrics()
        if (keepMinimalForExitTransition && trackChanged) {
            // 极简→有词退场期间若已切歌，立即清空旧曲目的下一首预告，避免带入新曲开头。
            minimalProgressView?.nextView?.let { inline ->
                inline.text = ""
                inline.visibility = View.GONE
            }
            minimalNextSongView?.let { view ->
                view.text = ""
                view.visibility = View.GONE
            }
        }
        if (!keepMinimalForExitTransition) {
            minimalRhythmView?.let { view ->
                view.visibility = if (rhythmEnabled) View.VISIBLE else View.GONE
                view.updateActive(active = rhythmEnabled, playing = playing, sharedPrefs = prefsOverride)
                view.onFrameDrawn = if (rhythmEnabled) ::refreshMinimalFrame else null
            }
            minimalProgressView?.let { view ->
                view.onFrameDrawn = if (progressEnabled) ::refreshMinimalFrame else null
                view.visibility = if (progressEnabled) View.VISIBLE else View.GONE
                view.update(active = progressEnabled, playback = playbackSnapshot)
            }
            minimalNotificationIconsView?.let { view ->
                view.onHasIconsChanged = {
                    syncMinimalWidgetMargins()
                    applyMinimalTransitionFrame(minimalTransitionProgress)
                }
                if (iconsEnabled) {
                    view.setActive(true)
                    view.visibility = if (view.hasAnyIcons) View.VISIBLE else View.GONE
                } else {
                    view.setActive(false)
                    view.visibility = View.GONE
                }
            }
            val next = if (active) nextSongPreviewText.trim() else ""
            minimalProgressView?.nextView?.let { inline ->
                val text = if (progressEnabled) next else ""
                if (inline.text.toString() != text) inline.text = text
                inline.typeface = secondaryTypeface ?: Typeface.DEFAULT
                inline.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
            }
            minimalNextSongView?.let { view ->
                val text = if (progressEnabled) "" else next
                if (view.text.toString() != text) {
                    view.text = text
                }
                val resolvedTypeface = secondaryTypeface ?: Typeface.DEFAULT
                if (view.typeface != resolvedTypeface) {
                    view.typeface = resolvedTypeface
                }
                view.visibility = if (text.isNotEmpty()) View.VISIBLE else View.GONE
            }
            syncMinimalWidgetMargins()
            if (rhythmEnabled) minimalRhythmView?.syncSubscriptionForVisibility()
        }

        val target = if (active) 1f else 0f
        if (!modeChanged) {
            applyMinimalTransitionFrame(minimalTransitionProgress)
            return
        }

        minimalTransitionAnimator?.cancel()
        minimalTransitionAnimator = null
        if (!animate) {
            if (active) {
                lyricsViewport.visibility = View.GONE
                applyMinimalTransitionFrame(1f)
            } else {
                container.visibility = View.GONE
                lyricsViewport.visibility = View.VISIBLE
                applyMinimalTransitionFrame(0f)
            }
            return
        }

        // 双向过渡：保留退场方内容可见直至动画到达终点，从当前 progress 可逆插值。
        lyricsViewport.visibility = View.VISIBLE
        val start = minimalTransitionProgress.coerceIn(0f, 1f)
        val remaining = kotlin.math.abs(target - start)
        if (remaining <= 0.001f) {
            if (active) lyricsViewport.visibility = View.GONE else container.visibility = View.GONE
            applyMinimalTransitionFrame(target)
            return
        }
        val durationMs = (remaining * StandbyNoLyricPolicy.TRANSITION_DURATION_MS).toLong().coerceAtLeast(1L)
        if (active) {
            container.visibility = View.VISIBLE
            ensureMinimalBoundsReadyForMorph(container)
        }
        applyMinimalTransitionFrame(start)
        val animator = ValueAnimator.ofFloat(start, target).apply {
            duration = durationMs
            interpolator = LinearInterpolator()
            addUpdateListener { anim ->
                if (released) return@addUpdateListener
                applyMinimalTransitionFrame(anim.animatedValue as Float)
            }
            addListener(object : AnimatorListenerAdapter() {
                private var canceled = false
                override fun onAnimationCancel(animation: Animator) {
                    canceled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (minimalTransitionAnimator === this@apply) {
                        minimalTransitionAnimator = null
                    }
                    if (!canceled && !released) {
                        applyMinimalTransitionFrame(target)
                        if (active) {
                            lyricsViewport.visibility = View.GONE
                            itemViews.forEach { it.unbindWordSync() }
                        } else {
                            minimalRhythmView?.release()
                            minimalProgressView?.release()
                            minimalNotificationIconsView?.release()
                            container.visibility = View.GONE
                        }
                    }
                }
            })
        }
        minimalTransitionAnimator = animator
        acquireDrawWakeLock()
        animator.start()
    }

    internal fun setHyperOsBlurBackendForTest(backend: StandbyHyperOsBlurBackend) {
        blurController.backend = backend
    }

    internal fun setNativeBlurObserverForTest(observer: ((View, Float?) -> Unit)?) {
        blurController.nativeBlurObserver = observer
    }

    internal fun commitArtworkForTest(bitmap: Bitmap?, flowArtwork: MediaFlowArtwork?) {
        commitArtwork(bitmap, flowArtwork, crossfade = true)
    }

    internal val morphProgressForTest: Float get() = transitionProgress

    internal val transitionAnchorSnapshot: StandbyTransitionAnchor? get() = transitionAnchor

    internal val currentCoverBitmapForTest: Bitmap? get() = ownedCoverBitmap

    internal val exitingInterludeGhostCountForTest: Int get() = exitingInterludeGhosts.size

    internal val isScrollAnimatorRunningForTest: Boolean get() = scrollAnimator?.isRunning == true

    internal val hasPendingStructuralForTest: Boolean
        get() = pendingOldVisuals != null || pendingInsertedSpecs != null

    internal var visualAnimatorStartsForTest: Int = 0
        private set

    internal val blurAnimatorCreationsForTest: Int
        get() = blurController.animatorCreationsForTest

    internal val hasActiveBlurAnimatorForTest: Boolean
        get() = blurController.hasActiveSharedAnimatorForTest

    // ---- 进入 / 退出息屏切换动画（从锁屏媒体卡片/现有画面缩放变形）----

    /**
     * 进入息屏动画：当 [anchor] 存在时从锁屏媒体卡片与专辑封面实时坐标缩放、旋转 `0° → 90°` 并展开圆角裁剪至全屏；
     * 无锚点（如从桌面/应用熄屏）时走全屏圆角缩放落位。
     * 变形层起始 alpha 恒 ≥ 0.02（> 0.01），防止 `MediaFlowBackgroundView` 触发 250ms 隐藏探测降频。
     */
    fun animateEnter(
        anchor: StandbyTransitionAnchor? = null,
        nativeAlbumView: View? = null,
        liveAnchorProvider: (() -> StandbyTransitionAnchor?)? = null,
        fromDesktop: Boolean = false,
        requestFrameRefresh: () -> Unit = {},
    ) {
        if (released) return
        if (currentNotificationFrame.active) cancelNotification()
        if (currentChargingFrame.active) cancelCharging()
        enteredFromDesktop = fromDesktop
        transitionAnchor = if (fromDesktop) null else anchor
        if (!fromDesktop && anchor?.cardRect?.isValid == true) {
            val cardSnapshot = resolveCardFlowSnapshot(
                anchorView = nativeAlbumView,
                targetCardRect = anchor.cardRect,
            )
            handoffCardTone = cardSnapshot?.tone
            if (cardSnapshot != null) {
                handoffFlowArtworkToken = if (cardSnapshot.artwork != null) lastArtworkToken else null
                flowBackground.syncToHandoffFrame(
                    seconds = cardSnapshot.seconds,
                    tone = MediaFlowTone.DARK,
                    artwork = cardSnapshot.artwork,
                )
                val targetCard = NotificationMediaAmbientFlowHooker.findCustomFlowView(
                    anchorView = nativeAlbumView,
                    targetCardRect = anchor.cardRect,
                )
                lockHandoffCard(targetCard)
                if (BuildConfig.DEBUG) {
                    HookLogger.i(
                        "StandbyFlowHandoff",
                        "dir=enter sec=${"%.3f".format(cardSnapshot.seconds)} tone=${cardSnapshot.tone} " +
                            "matched=${targetCard != null} handoffGen=${flowBackground.appleRendererForTest?.handoffGenerationForTest ?: -1L}",
                    )
                }
            } else {
                handoffFlowArtworkToken = null
                releaseHandoffCardFreeze()
            }
        } else {
            handoffCardTone = null
            handoffFlowArtworkToken = null
            releaseHandoffCardFreeze()
        }
        setNativeAlbumView(nativeAlbumView)
        if (liveAnchorProvider != null) {
            this.liveAnchorProvider = liveAnchorProvider
        }
        startEnter(
            fromProgress = 0f,
            requestFrameRefresh = requestFrameRefresh,
        )
    }

    /** 退场中途再次熄屏：取消退场并从当前变形进度无缝反向接续入场；已有锁屏锚点时保留真实锁屏态坐标。 */
    fun cancelExitAndAnimateEnter(
        anchor: StandbyTransitionAnchor? = null,
        nativeAlbumView: View? = null,
        liveAnchorProvider: (() -> StandbyTransitionAnchor?)? = null,
        fromDesktop: Boolean = false,
        requestFrameRefresh: () -> Unit = {},
    ) {
        if (released || !isExiting) return
        cancelNotification()
        cancelCharging()
        if (!fromDesktop) {
            enteredFromDesktop = false
            if (transitionAnchor == null && anchor != null) {
                transitionAnchor = anchor
            }
        }
        setNativeAlbumView(nativeAlbumView)
        if (liveAnchorProvider != null) {
            this.liveAnchorProvider = liveAnchorProvider
        }
        startEnter(
            fromProgress = transitionProgress.coerceIn(0f, 1f),
            requestFrameRefresh = requestFrameRefresh,
        )
    }

    fun updateNativeAlbumView(nativeAlbumView: View?) {
        if (released) return
        setNativeAlbumView(nativeAlbumView)
    }

    fun updateLiveAnchorContext(
        nativeAlbumView: View?,
        liveAnchorProvider: (() -> StandbyTransitionAnchor?)?,
    ) {
        if (released) return
        setNativeAlbumView(nativeAlbumView)
        if (liveAnchorProvider != null) {
            this.liveAnchorProvider = liveAnchorProvider
        }
    }

    private fun setNativeAlbumView(view: View?) {
        if (view == null) return
        val currentlyHidden = hiddenNativeAlbumViewRef?.get()
        if (currentlyHidden != null && currentlyHidden !== view) {
            restoreNativeAlbumAlpha()
        }
        if (nativeAlbumViewRef?.get() !== view) {
            nativeAlbumViewRef = WeakReference(view)
        }
    }

    private fun syncNativeAlbumVisibility(shouldHide: Boolean) {
        if (shouldHide) {
            val target = nativeAlbumViewRef?.get() ?: return
            val currentlyHidden = hiddenNativeAlbumViewRef?.get()
            if (currentlyHidden === target) {
                if (target.alpha != 0f) target.alpha = 0f
                return
            }
            if (currentlyHidden != null) {
                restoreNativeAlbumAlpha()
            }
            savedNativeAlbumAlpha = target.alpha
            hiddenNativeAlbumViewRef = WeakReference(target)
            target.alpha = 0f
        } else {
            restoreNativeAlbumAlpha()
        }
    }

    private fun restoreNativeAlbumAlpha() {
        val target = hiddenNativeAlbumViewRef?.get()
        val restoreAlpha = savedNativeAlbumAlpha
        hiddenNativeAlbumViewRef = null
        savedNativeAlbumAlpha = 1f
        if (target != null) {
            target.alpha = restoreAlpha
        }
    }

    private fun clearPendingEnterStart() {
        val listener = pendingEnterPreDraw
        val observer = pendingEnterObserver
        pendingEnterPreDraw = null
        pendingEnterObserver = null
        if (listener != null) {
            if (observer != null && observer.isAlive) {
                observer.removeOnPreDrawListener(listener)
            }
            val currentObserver = root.viewTreeObserver
            if (currentObserver.isAlive) {
                currentObserver.removeOnPreDrawListener(listener)
            }
        }
        pendingEnterFallback?.let { mainHandler.removeCallbacks(it) }
        pendingEnterFallback = null
    }

    /**
     * 进退息屏变形期间冻结流光 CPU 高斯模糊并给封面卡片与歌词视口临时开启 GPU 硬件层，
     * 避免每帧重复模糊与 55 行歌词离屏合成造成掉帧；动画结束/取消/释放时立刻恢复。
     */
    private fun setMorphHardwareLayers(active: Boolean) {
        if (morphLayersActive == active) return
        morphLayersActive = active
        flowBackground.setMorphFrozen(active)
        // 不对 coverCard 设置 LAYER_TYPE_HARDWARE，避免压制其渐进模糊 RenderEffect 导致首末帧硬切；
        // coverCard 由 RenderEffect 自主管理 RenderNode 离屏层。
        val layerType = if (active) View.LAYER_TYPE_HARDWARE else View.LAYER_TYPE_NONE
        lyricsViewport.setLayerType(layerType, null)
    }

    private fun startEnter(
        fromProgress: Float,
        requestFrameRefresh: () -> Unit,
    ) {
        cancelOrientationTransition(resetTransforms = true)
        clearPendingEnterStart()
        animatedCoverPlayer?.cancelExitStaticFade()
        exitAnimator?.cancel()
        exitAnimator = null
        isExiting = false
        enterAnimator?.cancel()
        enterAnimator = null
        clockStyle?.let { updateClockAndPixelShifts(it) }
        registerBatteryReceiverIfNeeded()

        applyMorphFrame(fromProgress, entering = true)
        acquireDrawWakeLock()
        runCatching(requestFrameRefresh)
        val remaining = (1f - fromProgress).coerceIn(0f, 1f)
        if (remaining <= 0.001f) {
            applyMorphFrame(1f, entering = true)
            applyFullHeightVisualState(fullHeightCoverFraction, requestRelayout = false)
            animatedCoverPlayer?.setRevealAllowed(true)
            releaseHandoffCardFreeze()
            setMorphHardwareLayers(false)
            return
        }
        animatedCoverPlayer?.setRevealAllowed(false)
        setMorphHardwareLayers(true)
        val durationMs = (StandbyAodPolicy.ENTER_MORPH_DURATION_MS * remaining)
            .roundToInt()
            .toLong()
            .coerceAtLeast(MIN_REVERSAL_DURATION_MS)
        var frames = 0
        var startUptimeMs = 0L
        var lastFrameUptimeMs = 0L
        var maxGapMs = 0L
        val animator = ValueAnimator.ofFloat(fromProgress, 1f)
        animator.duration = durationMs
        animator.interpolator = ENTER_MORPH_INTERPOLATOR
        animator.addUpdateListener { animation ->
            if (released) return@addUpdateListener
            if (BuildConfig.DEBUG) {
                val now = SystemClock.uptimeMillis()
                frames++
                if (lastFrameUptimeMs > 0L) {
                    val gap = now - lastFrameUptimeMs
                    if (gap > maxGapMs) maxGapMs = gap
                }
                lastFrameUptimeMs = now
            }
            applyMorphFrame(animation.animatedValue as Float, entering = true)
        }
        animator.addListener(object : AnimatorListenerAdapter() {
            private var canceled = false

            override fun onAnimationCancel(animation: Animator) {
                canceled = true
            }

            override fun onAnimationEnd(animation: Animator) {
                if (enterAnimator === animation) enterAnimator = null
                if (BuildConfig.DEBUG) {
                    val elapsed = if (startUptimeMs > 0L) {
                        (SystemClock.uptimeMillis() - startUptimeMs).coerceAtLeast(0L)
                    } else {
                        0L
                    }
                    HookLogger.i(
                        "StandbyMorphPerf",
                        "dir=enter anchored=${transitionAnchor != null} canceled=$canceled " +
                            "frames=$frames elapsedMs=$elapsed maxGapMs=$maxGapMs durationMs=$durationMs " +
                            formatStandbyAnchorDebug(transitionAnchor),
                    )
                }
                if (!canceled && !released) {
                    applyMorphFrame(1f, entering = true)
                    applyFullHeightVisualState(fullHeightCoverFraction, requestRelayout = false)
                    releaseHandoffCardFreeze()
                    setMorphHardwareLayers(false)
                    animatedCoverPlayer?.setRevealAllowed(true)
                }
            }
        })
        enterAnimator = animator

        if (root.isLaidOut && root.width > 0 && root.height > 0) {
            startUptimeMs = SystemClock.uptimeMillis()
            lastFrameUptimeMs = startUptimeMs
            animator.start()
            return
        }

        val observer = root.viewTreeObserver
        if (!observer.isAlive) {
            startUptimeMs = SystemClock.uptimeMillis()
            lastFrameUptimeMs = startUptimeMs
            animator.start()
            return
        }

        // 首次挂载尚未完成 measure/layout：等到首帧布局完成后的 OnPreDraw 再起播 ValueAnimator，
        // 彻底避免首帧排版耗时从动画时长中被吞掉导致一帧跳过起跑段。
        fun launchPendingEnter() {
            clearPendingEnterStart()
            if (released || isExiting || enterAnimator !== animator || animator.isStarted) return
            applyMorphFrame(fromProgress, entering = true)
            acquireDrawWakeLock()
            runCatching(requestFrameRefresh)
            startUptimeMs = SystemClock.uptimeMillis()
            lastFrameUptimeMs = startUptimeMs
            animator.start()
        }

        val listener = ViewTreeObserver.OnPreDrawListener {
            launchPendingEnter()
            true
        }
        val fallback = Runnable { launchPendingEnter() }
        pendingEnterPreDraw = listener
        pendingEnterObserver = observer
        pendingEnterFallback = fallback
        observer.addOnPreDrawListener(listener)
        mainHandler.postDelayed(fallback, ENTER_PREDRAW_FALLBACK_MS)
    }

    fun setHdrDisplayStateAllowed(allowed: Boolean) {
        val effective = allowed && !released && !isExiting && lifetime.allowsUpdates
        if (!effective) {
            val hadState = hdrDisplayStateAllowed ||
                hdrOverlayDirty ||
                hdrWindowController.isWindowHdrRequested ||
                hdrWindowController.isHdrWindowActive ||
                hdrReleaseGraceDeadlineUptimeMs > 0L ||
                hdrReleaseGraceScheduled ||
                hdrHeadroomRecheckScheduled
            hdrDisplayStateAllowed = false
            if (hadState) {
                clearHighlightHdrImmediately()
            }
            return
        }
        val wasAllowed = hdrDisplayStateAllowed
        hdrDisplayStateAllowed = true
        if (!wasAllowed) {
            refreshHighlightHdrState()
        }
    }

    private fun cancelPendingHdrReleaseGrace() {
        if (hdrReleaseGraceScheduled) {
            mainHandler.removeCallbacks(hdrReleaseGraceRunnable)
            hdrReleaseGraceScheduled = false
        }
        hdrReleaseGraceDeadlineUptimeMs = 0L
    }

    private fun schedulePendingHdrReleaseGrace(delayMs: Long) {
        if (hdrReleaseGraceScheduled) return
        hdrReleaseGraceScheduled = true
        mainHandler.postDelayed(hdrReleaseGraceRunnable, delayMs.coerceAtLeast(1L))
    }

    private fun cancelHdrHeadroomRecheck() {
        if (hdrHeadroomRecheckScheduled) {
            mainHandler.removeCallbacks(hdrHeadroomRecheckRunnable)
            hdrHeadroomRecheckScheduled = false
        }
        hdrHeadroomRecheckStep = 0
    }

    private fun scheduleHdrHeadroomRecheckIfNeeded() {
        if (hdrHeadroomRecheckScheduled) return
        val step = hdrHeadroomRecheckStep
        if (step >= HDR_HEADROOM_RECHECK_DELAYS_MS.size) return
        hdrHeadroomRecheckStep = step + 1
        hdrHeadroomRecheckScheduled = true
        mainHandler.postDelayed(hdrHeadroomRecheckRunnable, HDR_HEADROOM_RECHECK_DELAYS_MS[step])
    }

    private fun clearHighlightHdrImmediately() {
        cancelPendingHdrReleaseGrace()
        cancelHdrHeadroomRecheck()
        hdrWindowController.release()
        itemViews.forEach { it.setStandbyWordHighlightHdr(false, 1f) }
        hdrOverlayDirty = false
    }

    private fun refreshHighlightHdrState() {
        val style = appliedStyle ?: return
        if (released || isExiting || minimalModeActive || appliedUntimedLyrics) {
            clearHighlightHdrImmediately()
            return
        }
        syncHighlightHdr(style = style, activeIndex = appliedCurrentIndex, playing = lastWordSyncPlaying)
    }

    private fun syncHighlightHdr(
        style: AodTextStyleConfig,
        activeIndex: Int,
        playing: Boolean,
    ) {
        val standbyMotion = style.standbyWordSyncEffect
        val mainHasRealWords = standbyMotion && AodWordProgress.mainWords() != null
        val overlappingHasRealWords = standbyMotion && AodWordProgress.overlappingMainWords() != null
        val currentLineHasRealWords = mainHasRealWords || overlappingHasRealWords
        val songHasWordSync = standbyMotion && (appliedTimelineHasWordSync || currentLineHasRealWords)
        val liveDisplayOn = root.display?.state == Display.STATE_ON
        val baseWindowAllowed = hdrDisplayStateAllowed &&
            liveDisplayOn &&
            standbyMotion &&
            style.standbyWordHighlightHdr &&
            !released &&
            !isExiting &&
            !minimalModeActive &&
            !appliedUntimedLyrics

        val nowUptimeMs = SystemClock.uptimeMillis()
        val windowHdrSteadyWanted = baseWindowAllowed && playing && songHasWordSync
        val windowHdrWanted = if (windowHdrSteadyWanted) {
            cancelPendingHdrReleaseGrace()
            true
        } else if (
            baseWindowAllowed &&
            (hdrWindowController.isWindowHdrRequested || hdrWindowController.isWindowHdrApplied) &&
            (!playing || !songHasWordSync)
        ) {
            // 切歌瞬间缓冲（BUFFERING）或新歌逐字时间轴到达前的极短空窗，保温窗口 COLOR_MODE_HDR
            // 以免反复拆装 BufferQueue 并重跑系统 HBM 亮度爬坡；超宽限未恢复则立即释放。
            val deadline = hdrReleaseGraceDeadlineUptimeMs.takeIf { it > 0L }
                ?: (nowUptimeMs + HDR_TRANSITION_RELEASE_GRACE_MS).also {
                    hdrReleaseGraceDeadlineUptimeMs = it
                }
            val remaining = deadline - nowUptimeMs
            if (remaining > 0L) {
                schedulePendingHdrReleaseGrace(remaining)
                true
            } else {
                cancelPendingHdrReleaseGrace()
                false
            }
        } else {
            cancelPendingHdrReleaseGrace()
            false
        }

        val rowHdrWanted = baseWindowAllowed && playing && currentLineHasRealWords
        val hdrRatio = hdrWindowController.update(root, shouldRequestHdr = windowHdrWanted)
        val hdrEnabledForViews = rowHdrWanted && hdrWindowController.isHdrWindowActive && hdrRatio > 1.01f
        if (windowHdrWanted && hdrWindowController.isWindowHdrApplied && !hdrWindowController.hasMeasuredHdrHeadroom) {
            scheduleHdrHeadroomRecheckIfNeeded()
        } else {
            cancelHdrHeadroomRecheck()
        }
        var anyEnabled = false
        itemViews.forEachIndexed { index, itemView ->
            val rowEnabled = hdrEnabledForViews && (index == activeIndex || itemView.isSettlingWordMotion)
            if (rowEnabled) anyEnabled = true
            itemView.setStandbyWordHighlightHdr(
                enabled = rowEnabled,
                ratio = if (rowEnabled) hdrRatio else 1f,
            )
        }
        hdrOverlayDirty = anyEnabled
    }

    fun setManualLockScreenMode(
        touchExitEnabled: Boolean,
        preventScreenOffEnabled: Boolean,
        exitMode: Int,
        onManualExitRequested: (() -> Unit)?,
        onSeekRequested: ((Long) -> Unit)? = null,
        onSkipToNextRequested: (() -> Unit)? = null,
        onSkipToPreviousRequested: (() -> Unit)? = null,
        onTogglePlayPauseRequested: (() -> Unit)? = null,
    ) {
        val active = !released && !isExiting && lifetime.allowsUpdates
        val interactive = active && touchExitEnabled
        onSeekRequestedCallback = if (interactive) onSeekRequested else null
        onSkipToNextRequestedCallback = if (interactive) onSkipToNextRequested else null
        onSkipToPreviousRequestedCallback = if (interactive) onSkipToPreviousRequested else null
        onTogglePlayPauseRequestedCallback = if (interactive) onTogglePlayPauseRequested else null
        if (!interactive) {
            // 仅作为息屏交接/退出交互态的额外否决（绝不作为开启依据），幂等撤销窗口请求与所有行 HDR。
            setHdrDisplayStateAllowed(false)
            cancelTimedLyricsReview()
            clearPendingSeekGuard()
            resetTrackSwipeOffsetImmediate()
            resetTrackPressScaleImmediate()
        }
        root.configureManualTouchExit(
            enabled = interactive,
            exitMode = StandbyAodPolicy.sanitizeManualExitMode(exitMode),
            onExitRequested = if (interactive) onManualExitRequested else null,
        )
        setPreventScreenOffEnabled(active && preventScreenOffEnabled)
    }

    fun setPreventScreenOffEnabled(enabled: Boolean) {
        val shouldEnable = enabled && !released && !isExiting && lifetime.allowsUpdates
        isPreventScreenOffActive = shouldEnable
        if (root.keepScreenOn != shouldEnable) {
            root.keepScreenOn = shouldEnable
        }
        if (shouldEnable) {
            runCatching {
                val wakeLock = keepScreenOnWakeLock ?: return@runCatching
                if (!wakeLock.isHeld) {
                    @SuppressLint("WakelockTimeout")
                    wakeLock.acquire()
                }
            }
        } else {
            releasePreventScreenOffWakeLockIfHeld()
        }
    }

    private fun releasePreventScreenOffWakeLockIfHeld() {
        runCatching {
            val wakeLock = keepScreenOnWakeLock ?: return@runCatching
            if (wakeLock.isHeld) {
                wakeLock.release()
            }
        }
    }

    /**
     * 退出息屏动画（约 640ms，对齐 HyperOS 唤醒亮屏节奏）：沿实时追踪的锁屏媒体卡片与专辑封面坐标
     * 反向缩回并平滑消隐阴影（无锚点时缩放淡出）；幂等，已在退场中时不重启。动画结束后回调 [onFinished]。
     * 退场期间冻结间奏三点帧（绝不回退字面 `"•••"`）并停止歌词/模糊动画循环，保持零阻塞触控。
     */
    fun animateExit(
        anchor: StandbyTransitionAnchor? = null,
        nativeAlbumView: View? = null,
        liveAnchorProvider: (() -> StandbyTransitionAnchor?)? = null,
        requestFrameRefresh: () -> Unit = {},
        onFinished: () -> Unit,
    ) {
        if (released || isExiting) return
        isExiting = true
        hdrDisplayStateAllowed = false
        clearHighlightHdrImmediately()
        syncOrientationListener()
        onChargingPlaybackCompleted = null
        onChargingCancelledByUnplug = null
        setManualLockScreenMode(
            touchExitEnabled = false,
            preventScreenOffEnabled = false,
            exitMode = RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_MANUAL_EXIT_MODE,
            onManualExitRequested = null,
        )
        unregisterAnimatedArtworkListener()
        fullHeightStyleAnimator?.cancel()
        fullHeightStyleAnimator = null
        fullHeightStyleFromMetrics = null
        cancelPortraitGeometryTransition(snapToTarget = false)
        cancelOrientationTransition(resetTransforms = true)
        cancelNotification()
        stopChargingUpdates()
        clearPendingEnterStart()
        enterAnimator?.cancel()
        enterAnimator = null
        stopClockUpdates()
        pixelShiftAnimator?.cancel()
        stopLyricAnimations()
        minimalTransitionAnimator?.cancel()
        minimalTransitionAnimator = null
        minimalRhythmView?.release()
        minimalProgressView?.release()
        minimalNotificationIconsView?.release()
        root.isClickable = false
        root.isFocusable = false
        if (nativeAlbumViewRef?.get() == null && nativeAlbumView != null) {
            setNativeAlbumView(nativeAlbumView)
        }
        if (liveAnchorProvider != null) {
            this.liveAnchorProvider = liveAnchorProvider
        }
        if (!root.isShown) {
            animatedCoverPlayer?.stopAndResetSurfaceState()
            restoreNativeAlbumAlpha()
            releaseHandoffCardFreeze()
            setMorphHardwareLayers(false)
            onFinished()
            return
        }
        // 优先保留入场时采集的真实锁屏卡片锚点；仅非桌面入场时补采兜底锚点。
        if (!enteredFromDesktop && transitionAnchor == null && anchor != null) {
            transitionAnchor = anchor
        }
        if (!enteredFromDesktop && transitionAnchor?.cardRect?.isValid == true) {
            resolveCardFlowSnapshot(
                anchorView = nativeAlbumViewRef?.get(),
                targetCardRect = transitionAnchor?.cardRect,
            )?.let { cardSnapshot ->
                handoffCardTone = cardSnapshot.tone
            }
        }
        val startProgress = transitionProgress.coerceIn(0f, 1f)
        if (startProgress <= 0.001f) {
            transitionAnchor?.let { currentAnchor ->
                val snapped = StandbyAodPolicy.resolveExitLiveAnchor(
                    currentAnchor = currentAnchor,
                    liveAnchor = this.liveAnchorProvider?.invoke(),
                    referenceCardHeightPx = currentAnchor.cardRect.height,
                    dtMs = 16f,
                    progress = 0f,
                )
                transitionAnchor = snapped
            }
            // 在露出底层卡片之前先行同步目标卡片至 Standby 当前帧并释放冻结。
            syncCardFlowFromStandby(lockDuringMorph = false)
            applyMorphFrame(0f, entering = false)
            animatedCoverPlayer?.stopAndResetSurfaceState()
            restoreNativeAlbumAlpha()
            setMorphHardwareLayers(false)
            onFinished()
            return
        }

        fun startExitMorph() {
            if (released || !isExiting) return
            setMorphHardwareLayers(true)
            // 在 p 开始缩小露出卡片（尤其 p<0.06 渐融窗口）之前先行同步并锁定目标卡片相位。
            syncCardFlowFromStandby(lockDuringMorph = true)
            acquireDrawWakeLock()
            runCatching(requestFrameRefresh)
            val durationMs = (StandbyAodPolicy.EXIT_MORPH_DURATION_MS * startProgress)
                .roundToInt()
                .toLong()
                .coerceAtLeast(MIN_REVERSAL_DURATION_MS)
            var frames = 0
            var liveUpdates = 0
            val initialExitAnchor = transitionAnchor
            val enterCardTop = initialExitAnchor?.cardRect?.top?.roundToInt() ?: -1
            val enterAlbumTop = initialExitAnchor?.albumRect?.top?.roundToInt() ?: -1
            var referenceCardHeightPx = maxOf(
                initialExitAnchor?.cardRect?.height ?: 0f,
                resolveStandbyExpandedCardHeightPx(root.context),
            )
            val startUptimeMs = SystemClock.uptimeMillis()
            var lastFrameUptimeMs = startUptimeMs
            var lastLiveUpdateUptimeMs = startUptimeMs
            var maxGapMs = 0L
            val animator = ValueAnimator.ofFloat(startProgress, 0f)
            animator.duration = durationMs
            animator.interpolator = EXIT_MORPH_INTERPOLATOR
            animator.addUpdateListener { animation ->
                if (released) return@addUpdateListener
                val now = SystemClock.uptimeMillis()
                val dtMs = (now - lastLiveUpdateUptimeMs).coerceAtLeast(1L).toFloat()
                lastLiveUpdateUptimeMs = now
                if (BuildConfig.DEBUG) {
                    frames++
                    if (lastFrameUptimeMs > 0L) {
                        val gap = now - lastFrameUptimeMs
                        if (gap > maxGapMs) maxGapMs = gap
                    }
                    lastFrameUptimeMs = now
                }
                val progress = animation.animatedValue as Float
                val currentAnchor = transitionAnchor
                if (currentAnchor != null) {
                    if (currentAnchor.cardRect.height > referenceCardHeightPx) {
                        referenceCardHeightPx = currentAnchor.cardRect.height
                    }
                    val liveAnchor = this.liveAnchorProvider?.invoke()
                    val nextAnchor = StandbyAodPolicy.resolveExitLiveAnchor(
                        currentAnchor = currentAnchor,
                        liveAnchor = liveAnchor,
                        referenceCardHeightPx = referenceCardHeightPx,
                        dtMs = dtMs,
                        progress = progress,
                    )
                    if (nextAnchor !== currentAnchor) {
                        transitionAnchor = nextAnchor
                        liveUpdates++
                    }
                }
                applyMorphFrame(progress, entering = false)
            }
            animator.addListener(object : AnimatorListenerAdapter() {
                private var canceled = false

                override fun onAnimationCancel(animation: Animator) {
                    canceled = true
                }

                override fun onAnimationEnd(animation: Animator) {
                    if (exitAnimator === animation) exitAnimator = null
                    if (!canceled && !released) {
                        val currentAnchor = transitionAnchor
                        if (currentAnchor != null) {
                            val liveAnchor = this@StandbyOverlay.liveAnchorProvider?.invoke()
                            val snapped = StandbyAodPolicy.resolveExitLiveAnchor(
                                currentAnchor = currentAnchor,
                                liveAnchor = liveAnchor,
                                referenceCardHeightPx = maxOf(referenceCardHeightPx, currentAnchor.cardRect.height),
                                dtMs = 16f,
                                progress = 0f,
                            )
                            if (snapped !== currentAnchor) {
                                transitionAnchor = snapped
                                liveUpdates++
                            }
                        }
                        applyMorphFrame(0f, entering = false)
                        releaseHandoffCardFreeze()
                        animatedCoverPlayer?.stopAndResetSurfaceState()
                        restoreNativeAlbumAlpha()
                        setMorphHardwareLayers(false)
                    }
                    if (BuildConfig.DEBUG) {
                        val elapsed = (SystemClock.uptimeMillis() - startUptimeMs).coerceAtLeast(0L)
                        val exitCardTop = transitionAnchor?.cardRect?.top?.roundToInt() ?: -1
                        val exitAlbumTop = transitionAnchor?.albumRect?.top?.roundToInt() ?: -1
                        HookLogger.i(
                            "StandbyMorphPerf",
                            "dir=exit anchored=${transitionAnchor != null} canceled=$canceled " +
                                "frames=$frames elapsedMs=$elapsed maxGapMs=$maxGapMs durationMs=$durationMs " +
                                "liveUpdates=$liveUpdates enterCardTop=$enterCardTop exitCardTop=$exitCardTop " +
                                "enterAlbumTop=$enterAlbumTop exitAlbumTop=$exitAlbumTop " +
                                formatStandbyAnchorDebug(transitionAnchor),
                        )
                    }
                    if (canceled || released) return
                    onFinished()
                }
            })
            exitAnimator = animator
            animator.start()
        }

        // 与进场对称：若当前正展示动态封面，先平滑从动态淡回静态封面并清理视频层，再启动退场变形。
        acquireDrawWakeLock()
        runCatching(requestFrameRefresh)
        val player = animatedCoverPlayer
        if (player != null) {
            player.fadeToStaticForExit {
                startExitMorph()
            }
        } else {
            startExitMorph()
        }
    }

    private fun resolveContainerDimensions(): Pair<Int, Int> {
        val w = root.width.takeIf { it > 0 }
            ?: hostContainer.width.takeIf { it > 0 }
            ?: root.resources.displayMetrics.widthPixels.coerceAtLeast(1)
        val h = root.height.takeIf { it > 0 }
            ?: hostContainer.height.takeIf { it > 0 }
            ?: root.resources.displayMetrics.heightPixels.coerceAtLeast(1)
        return w to h
    }

    private fun applyPortraitNoLyricPlanAToMetrics(
        metrics: StandbyLayoutMetrics,
        canvasHeight: Float,
    ): StandbyLayoutMetrics {
        val fraction = (contentRowView as? StandbyContentRow)?.portraitNoLyricFractionForTest ?: 0f
        val infoH = lastPortraitNoLyricInfoHeightPx
        val insets = root.landscapeCutoutInsets
        val plan = StandbyNoLyricPolicy.resolvePortraitNoLyricPlanA(
            metrics = metrics,
            canvasHeight = canvasHeight,
            density = density,
            fullHeightFraction = fullHeightCoverFraction,
            planFraction = fraction,
            infoHeightPx = infoH,
            cutoutTop = insets.top.toFloat(),
            cutoutBottom = insets.bottom.toFloat(),
        ) ?: return metrics
        return metrics.copy(
            coverLeft = plan.coverLeft,
            coverTop = plan.coverTop,
            coverWidth = plan.coverWidth,
            coverSide = plan.coverHeight,
            coverCoreWidth = plan.coverWidth,
            coverCoreHeight = plan.coverHeight,
        )
    }

    private fun resolveCoverMetrics(containerW: Int, containerH: Int): StandbyLayoutMetrics {
        val geometry = root.resolveCanvasGeometryForContainer(containerW, containerH)
        val insets = root.landscapeCutoutInsets
        return applyPortraitNoLyricPlanAToMetrics(StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = geometry.canvasWidth.toFloat(),
            canvasHeight = geometry.canvasHeight.toFloat(),
            cutoutLeft = insets.left.toFloat(),
            cutoutRight = insets.right.toFloat(),
            density = density,
            fullHeightFraction = fullHeightCoverFraction,
            coverAspectRatio = currentCoverAspectRatio,
            cutoutTop = insets.top.toFloat(),
            cutoutBottom = insets.bottom.toFloat(),
            isAnimatedCoverSource = currentIsAnimatedCoverSource,
        ), geometry.canvasHeight.toFloat())
    }

    private fun resolveCoverRectInCanvas(containerW: Int, containerH: Int): StandbyRect {
        val fadeLayout = coverCard as? StandbyCoverFadeFrameLayout
        if (coverCard.width > 0 && coverCard.height > 0) {
            val coreLeft = fadeLayout?.resolvedCoreLeftPx(coverCard.width)?.toFloat() ?: 0f
            val coreW = fadeLayout?.resolvedCoreWidthPx(coverCard.width)?.toFloat()
                ?: coverCard.width.toFloat()
            val left = coverCard.left.toFloat() + coreLeft
            return StandbyRect(
                left = left,
                top = coverCard.top.toFloat(),
                right = left + coreW,
                bottom = coverCard.bottom.toFloat(),
            )
        }
        val metrics = resolveCoverMetrics(containerW, containerH)
        val left = metrics.coverLeft + metrics.coverCoreLeftOffset
        return StandbyRect(
            left = left,
            top = metrics.coverTop,
            right = left + metrics.coverCoreWidth,
            bottom = metrics.coverTop + metrics.coverSide,
        )
    }

    internal fun applyMorphFrame(progress: Float, entering: Boolean) {
        val clamped = progress.coerceIn(0f, 1f)
        transitionProgress = clamped
        val (containerW, containerH) = resolveContainerDimensions()
        val geometry = root.resolveCanvasGeometryForContainer(containerW, containerH)
        val backgroundGeometry = root.resolveBackgroundCanvasGeometryForContainer(containerW, containerH)
        val coverRect = resolveCoverRectInCanvas(containerW, containerH)
        val fadeLayout = coverCard as? StandbyCoverFadeFrameLayout
        val metrics = resolveCoverMetrics(containerW, containerH)
        val totalW = if (coverCard.width > 0) {
            coverCard.width.toFloat()
        } else {
            metrics.coverWidth
        }
        val coreLeft = if (coverCard.width > 0) {
            fadeLayout?.resolvedCoreLeftPx(coverCard.width)?.toFloat() ?: 0f
        } else {
            metrics.coverCoreLeftOffset
        }
        val coreW = coverRect.width.coerceAtLeast(1f)
        val viewH = (coverCard.height.takeIf { it > 0 }?.toFloat() ?: coverRect.height).coerceAtLeast(1f)
        val resolvedCoreH = if (coverCard.height > 0) {
            fadeLayout?.resolvedCoreHeightPx(coverCard.height)?.toFloat() ?: viewH
        } else {
            metrics.coverCoreHeight.coerceIn(1f, viewH)
        }
        coverCard.pivotX = coreLeft + coreW / 2f
        coverCard.pivotY = resolvedCoreH / 2f
        val coverHasArtwork = ownedCoverBitmap != null || coverImageView.drawable != null
        val frame = StandbyAodPolicy.evaluateMorphState(
            progress = clamped,
            entering = entering,
            containerWidth = containerW,
            containerHeight = containerH,
            density = density,
            anchor = transitionAnchor,
            coverRectInCanvas = coverRect,
            coverHasArtwork = coverHasArtwork,
            screenCornerRadiusPx = root.screenCornerRadiusPx,
            fullHeightFraction = fullHeightCoverFraction,
            geometry = geometry,
            coverCoreHeightPx = resolvedCoreH,
            isPortraitLayout = metrics.isPortraitLayout,
            backgroundGeometry = backgroundGeometry,
        )
        root.alpha = 1f
        root.backdropScrim.alpha = frame.backdropAlpha
        root.morphFrame.alpha = frame.morphSurfaceAlpha
        root.morphFrame.scaleX = frame.morphSurfaceScale
        root.morphFrame.scaleY = frame.morphSurfaceScale
        root.morphFrame.updateMorphClip(frame.morphClipRect, frame.morphCornerRadiusPx)
        root.contentMorphFrame.alpha = frame.morphSurfaceAlpha
        root.contentMorphFrame.scaleX = frame.morphSurfaceScale
        root.contentMorphFrame.scaleY = frame.morphSurfaceScale
        root.contentMorphFrame.updateMorphClip(frame.morphClipRect, frame.morphCornerRadiusPx)

        if (flowBackground.width > 0 && flowBackground.height > 0) {
            flowBackground.pivotX = flowBackground.width / 2f
            flowBackground.pivotY = flowBackground.height / 2f
        } else {
            flowBackground.pivotX = backgroundGeometry.canvasWidth / 2f
            flowBackground.pivotY = backgroundGeometry.canvasHeight / 2f
        }
        flowBackground.translationX = frame.backgroundTransform.translationX
        flowBackground.translationY = frame.backgroundTransform.translationY
        flowBackground.scaleX = frame.backgroundTransform.scaleX
        flowBackground.scaleY = frame.backgroundTransform.scaleY
        val lightToneBlend = if (!enteredFromDesktop &&
            transitionAnchor?.cardRect?.isValid == true &&
            clamped < 0.999f &&
            isLightCardCustomFlowActive()
        ) {
            1f - StandbyAodPolicy.smootherStep(clamped)
        } else {
            0f
        }
        flowBackground.setMorphLightToneBlend(lightToneBlend)

        coverCard.alpha = frame.coverAlpha
        coverCard.translationX = frame.coverTransform.translationX
        coverCard.translationY = frame.coverTransform.translationY
        coverCard.scaleX = frame.coverTransform.scaleX
        coverCard.scaleY = frame.coverTransform.scaleY
        coverCard.rotation = frame.coverTransform.rotationDegrees
        val targetElevation = StandbyAodPolicy.COVER_SHADOW_ELEVATION_DP * density * frame.coverElevationFraction
        if ((targetElevation <= 0f && coverCard.elevation != 0f) ||
            abs(coverCard.elevation - targetElevation) > 0.25f
        ) {
            coverCard.elevation = targetElevation
        }

        val targetCorner = if (clamped >= 0.999f) {
            when {
                fullHeightCoverFraction >= 0.999f -> 0f
                fullHeightCoverFraction > 0.001f -> {
                    val sidePx = minOf(coreW, resolvedCoreH)
                    StandbyAodPolicy.resolveCoverCornerRadiusPx(
                        sidePx,
                        fullHeightCoverFraction,
                        isPortraitLayout = metrics.isPortraitLayout,
                    )
                }
                else -> null
            }
        } else {
            frame.coverCornerRadiusPx
        }
        val albumAspectRatio = transitionAnchor?.albumRect?.takeIf { it.isValid }?.let { rect ->
            rect.width / rect.height.coerceAtLeast(1f)
        }
        val outlineBounds = StandbyAodPolicy.resolveDynamicCoverMorphOutlineBounds(
            totalWidthPx = totalW,
            totalHeightPx = viewH,
            coreLeftPx = coreLeft,
            coreWidthPx = coreW,
            fullHeightFraction = fullHeightCoverFraction,
            fadeFraction = frame.coverFadeFraction,
            albumAspectRatio = albumAspectRatio,
            coreExpandFraction = frame.coverCoreExpandFraction,
            coreHeightPx = resolvedCoreH,
        )
        val (visibleCoreW, visibleCoreH) = StandbyAodPolicy.resolveDynamicCoverStaticVisibleSize(
            coreWidthPx = coreW,
            totalHeightPx = viewH,
            fullHeightFraction = fullHeightCoverFraction,
            coreExpandFraction = frame.coverCoreExpandFraction,
            albumAspectRatio = albumAspectRatio,
            coreHeightPx = resolvedCoreH,
        )
        if (portraitGeometryAnimator?.isRunning != true && fullHeightStyleAnimator?.isRunning != true) {
            currentDisplayedLayoutMetrics = metrics
        }
        portraitCoverLayout = metrics.isPortraitLayout
        animatedCoverPlayer?.setPortraitFitMode(metrics.isPortraitLayout)
        lastStaticCoverVisibleWidthPx = visibleCoreW
        lastStaticCoverVisibleHeightPx = visibleCoreH
        lastStaticCoverCoreExpandFraction = frame.coverCoreExpandFraction
        applyStaticCoverCropMatrix(coverImageView, visibleCoreW, visibleCoreH, frame.coverCoreExpandFraction)
        applyStaticCoverCropMatrix(coverUnderlayView, visibleCoreW, visibleCoreH, frame.coverCoreExpandFraction)
        val targetOutlineLeft = outlineBounds?.left
        val targetOutlineTop = outlineBounds?.top
        val targetOutlineWidth = outlineBounds?.width
        val targetOutlineHeight = outlineBounds?.height
        val hasSubBoundsOutline = outlineBounds != null && (
            outlineBounds.left > 0.5f ||
                outlineBounds.top > 0.5f ||
                outlineBounds.width < totalW - 0.5f ||
                outlineBounds.height < viewH - 0.5f
            )
        val coverOutlineProvider = coverCard.outlineProvider as? StandbyCoverOutlineProvider
        if (coverOutlineProvider != null) {
            val cornerChanged = nullableFloatChanged(coverOutlineProvider.cornerRadiusPx, targetCorner)
            val leftChanged = nullableFloatChanged(coverOutlineProvider.outlineLeftPx, targetOutlineLeft)
            val topChanged = nullableFloatChanged(coverOutlineProvider.outlineTopPx, targetOutlineTop)
            val widthChanged = nullableFloatChanged(coverOutlineProvider.outlineWidthPx, targetOutlineWidth)
            val heightChanged = nullableFloatChanged(coverOutlineProvider.outlineHeightPx, targetOutlineHeight)
            if (cornerChanged || leftChanged || topChanged || widthChanged || heightChanged) {
                coverOutlineProvider.cornerRadiusPx = targetCorner
                coverOutlineProvider.outlineLeftPx = targetOutlineLeft
                coverOutlineProvider.outlineTopPx = targetOutlineTop
                coverOutlineProvider.outlineWidthPx = targetOutlineWidth
                coverOutlineProvider.outlineHeightPx = targetOutlineHeight
                coverCard.invalidateOutline()
            }
        }
        fadeLayout?.setFullHeightAppearance(
            fullHeightFraction = fullHeightCoverFraction,
            fadeFraction = frame.coverFadeFraction,
            morphCornerRadiusPx = targetCorner,
            hasSubBoundsOutline = hasSubBoundsOutline,
            outlineLeftPx = targetOutlineLeft,
            outlineTopPx = targetOutlineTop,
            outlineWidthPx = targetOutlineWidth,
            outlineHeightPx = targetOutlineHeight,
        )

        val hasRealAlbumAnchor = transitionAnchor?.albumRect?.isValid == true
        val shouldHideNativeAlbum = !released && hasRealAlbumAnchor && coverHasArtwork && if (entering) {
            clamped > 0.005f
        } else {
            clamped > 0.001f
        }
        syncNativeAlbumVisibility(shouldHideNativeAlbum)

        rightPanel.alpha = frame.panelAlpha
        rightPanel.scaleX = frame.panelScale
        rightPanel.scaleY = frame.panelScale
        rightPanel.translationY = frame.panelTranslationY
        // 无词极简层是 rightPanel 的兄弟节点，必须跟随同一套面板进退场渐显渐隐/缩放/位移。
        morphPanelAlpha = frame.panelAlpha
        morphPanelScale = frame.panelScale
        morphPanelTranslationY = frame.panelTranslationY
        applyMorphPanelTransformToMinimalContainer()
    }

    private fun applyMorphPanelTransformToMinimalContainer() {
        minimalContainer?.apply {
            alpha = minimalContainerBaseAlpha * morphPanelAlpha
            scaleX = morphPanelScale
            scaleY = morphPanelScale
            translationY = morphPanelTranslationY
        }
    }

    private fun stopLyricAnimations() {
        mainHandler.removeCallbacks(keepAliveRunnable)
        waveGeneration++
        scrollAnimator?.cancel()
        scrollAnimator = null
        val inFlightInserts = activeWaveInserts
        activeWaveInserts = emptyMap()
        finalizeWaveInserts(inFlightInserts)
        flowBackground.setScrollFrozen(false)
        clearExitingInterludeGhosts()
        blurController.cancelAnimators()
        itemViews.forEach { item ->
            item.cancelVisualAnimation()
            if (item.isInterludeRow) {
                item.freezeForExit()
            } else {
                item.unbindWordSync()
            }
        }
    }

    private fun acquireDrawWakeLock() {
        val now = SystemClock.elapsedRealtime()
        if (drawWakeLock.isHeld && now - lastWakeLockAcquireMs < WAKE_LOCK_REACQUIRE_MIN_INTERVAL_MS) {
            return
        }
        runCatching {
            drawWakeLock.acquire(NotificationMediaAodLyricHooker.DRAW_WAKE_LOCK_TIMEOUT_MS)
            lastWakeLockAcquireMs = now
        }
    }

    fun showNotification(
        payload: StandbyNotificationPayload,
        mainIcon: Drawable?,
        badgeIcon: Drawable?,
        requestFrameRefresh: (() -> Unit)? = null,
    ) {
        if (released || isExiting || !lifetime.allowsUpdates || !root.isShown) return
        val initialBlurFraction = maxOf(
            if (currentNotificationFrame.active) currentNotificationFrame.blurFraction else 0f,
            if (currentChargingFrame.active) currentChargingFrame.blurFraction else 0f,
        )
        val initialScrimAlpha = maxOf(
            if (currentNotificationFrame.active) currentNotificationFrame.scrimAlpha else 0f,
            if (currentChargingFrame.active) currentChargingFrame.scrimAlpha else 0f,
        )
        val initialUnderlayScale = minOf(
            if (currentNotificationFrame.active) currentNotificationFrame.underlayScale else 1f,
            if (currentChargingFrame.active) currentChargingFrame.underlayScale else 1f,
        )

        if (currentChargingFrame.active) {
            cancelChargingInternal(preserveUnderlay = true)
        }
        notificationAnimator?.cancel()
        notificationAnimator = null

        val (containerW, containerH) = resolveContainerDimensions()
        val geometry = root.resolveCanvasGeometryForContainer(containerW, containerH)
        val portraitSingleStageDetails = StandbyNotificationPolicy.usesPortraitSingleStageDetails(
            isPortrait = geometry.displayOrientation == StandbyDisplayOrientation.PORTRAIT,
            mode = payload.mode,
        )
        activeNotificationPayload = payload
        activeNotificationPortraitSingleStage = portraitSingleStageDetails
        val timeline = StandbyNotificationPolicy.buildTimeline(
            supportsStageTwo = payload.supportsStageTwo,
            portraitSingleStageDetails = portraitSingleStageDetails,
        )
        activeNotificationTimeline = timeline
        if (requestFrameRefresh != null) {
            notificationFrameRefresh = requestFrameRefresh
        }

        root.notificationLayer.bindPayload(payload, mainIcon, badgeIcon)
        root.notificationLayer.visibility = View.VISIBLE
        root.notificationLayer.bringToFront()
        flowBackground.setNotificationFrozen(true)
        root.resetPendingTouchGestures()
        cancelTimedLyricsReview()
        resetTrackPressScaleImmediate()

        evaluateAndApplyNotificationFrame(
            elapsedMs = 0f,
            timeline = timeline,
            initialBlurFraction = initialBlurFraction,
            initialScrimAlpha = initialScrimAlpha,
            initialUnderlayScale = initialUnderlayScale,
        )
        acquireDrawWakeLock()
        runCatching { notificationFrameRefresh?.invoke() }

        val animator = ValueAnimator.ofFloat(0f, timeline.totalDurationMs.toFloat())
        animator.duration = timeline.totalDurationMs
        animator.interpolator = LinearInterpolator()
        var exitWakeLockAcquired = false
        animator.addUpdateListener { anim ->
            if (released || isExiting) return@addUpdateListener
            val elapsed = anim.animatedValue as Float
            val currentTimeline = activeNotificationTimeline ?: timeline
            val frame = evaluateAndApplyNotificationFrame(
                elapsedMs = elapsed,
                timeline = currentTimeline,
                initialBlurFraction = initialBlurFraction,
                initialScrimAlpha = initialScrimAlpha,
                initialUnderlayScale = initialUnderlayScale,
            )
            if (frame.phase != StandbyNotificationPhase.EXITING) {
                acquireDrawWakeLock()
            } else if (!exitWakeLockAcquired) {
                exitWakeLockAcquired = true
                acquireDrawWakeLock()
            }
        }
        animator.addListener(object : AnimatorListenerAdapter() {
            private var canceled = false

            override fun onAnimationCancel(animation: Animator) {
                canceled = true
            }

            override fun onAnimationEnd(animation: Animator) {
                if (notificationAnimator === animation) notificationAnimator = null
                if (!canceled && !released) {
                    finishNotificationPlayback()
                }
            }
        })
        notificationAnimator = animator
        animator.start()
    }

    fun cancelNotification() {
        cancelNotificationInternal(preserveUnderlay = false)
    }

    /** 点击通知提醒时提前无缝切入退场动画；若已处于退场中或无活跃通知则忽略。 */
    internal fun dismissNotificationEarly() {
        if (released || isExiting) return
        if (!currentNotificationFrame.active ||
            currentNotificationFrame.phase == StandbyNotificationPhase.EXITING
        ) {
            return
        }
        val fromFrame = currentNotificationFrame
        notificationAnimator?.cancel()
        notificationAnimator = null
        val animator = ValueAnimator.ofFloat(0f, 1f)
        animator.duration = StandbyNotificationPolicy.EXIT_DURATION_MS
        animator.interpolator = LinearInterpolator()
        acquireDrawWakeLock()
        animator.addUpdateListener { anim ->
            if (released || isExiting || notificationAnimator !== anim) return@addUpdateListener
            val progress = anim.animatedValue as Float
            val frame = StandbyNotificationPolicy.evaluateEarlyExitFrame(
                fromFrame = fromFrame,
                exitProgress = progress,
                density = density,
            )
            currentNotificationFrame = frame
            applyStandbyOverlayUnderlayEffects()
            root.notificationLayer.applyFrame(frame)
            runCatching { notificationFrameRefresh?.invoke() }
        }
        animator.addListener(object : AnimatorListenerAdapter() {
            private var canceled = false

            override fun onAnimationCancel(animation: Animator) {
                canceled = true
            }

            override fun onAnimationEnd(animation: Animator) {
                if (notificationAnimator === animation) notificationAnimator = null
                if (!canceled && !released) {
                    finishNotificationPlayback()
                }
            }
        })
        notificationAnimator = animator
        animator.start()
    }

    private fun cancelNotificationInternal(preserveUnderlay: Boolean) {
        notificationAnimator?.cancel()
        notificationAnimator = null
        finishNotificationPlayback(preserveUnderlay = preserveUnderlay)
    }

    private fun clearPendingChargingStart() {
        val listener = pendingChargingPreDraw
        val observer = pendingChargingObserver
        pendingChargingPreDraw = null
        pendingChargingObserver = null
        if (listener != null) {
            if (observer != null && observer.isAlive) {
                observer.removeOnPreDrawListener(listener)
            }
            val currentObserver = root.chargingLayer.viewTreeObserver
            if (currentObserver.isAlive) {
                currentObserver.removeOnPreDrawListener(listener)
            }
        }
    }

    private fun isChargingReadyForFirstFrame(animator: ValueAnimator): Boolean {
        if (released || isExiting || !lifetime.allowsUpdates) return false
        if (chargingAnimator !== animator || animator.isStarted) return false
        if (pendingEnterPreDraw != null) return false
        if (!root.isShown || !root.chargingLayer.isShown) return false
        val displayReady = runCatching { root.display?.state != Display.STATE_OFF }.getOrDefault(true)
        if (!displayReady) return false
        val ringView = root.chargingLayer.chargingCanvas.ringView
        return root.chargingLayer.width > 0 &&
            root.chargingLayer.height > 0 &&
            ringView.width > 0 &&
            ringView.height > 0
    }

    private fun resolveEffectiveChargingTarget(elapsedMs: Float): Float {
        if (chargingTargetAnimStartElapsedMs < 0f) return chargingTargetTo
        val dt = (elapsedMs - chargingTargetAnimStartElapsedMs).coerceAtLeast(0f)
        val fraction = (dt / StandbyChargingPolicy.PROGRESS_SMOOTH_DURATION_MS.toFloat()).coerceIn(0f, 1f)
        return StandbyChargingPolicy.interpolateTargetProgress(
            fromProgress = chargingTargetFrom,
            toProgress = chargingTargetTo,
            transitionFraction = fraction,
        )
    }

    fun showCharging(
        payload: StandbyChargingPayload,
        requestFrameRefresh: (() -> Unit)? = null,
    ) {
        if (released || isExiting || !lifetime.allowsUpdates || !root.isShown) return
        val initialBlurFraction = maxOf(
            if (currentChargingFrame.active) currentChargingFrame.blurFraction else 0f,
            if (currentNotificationFrame.active) currentNotificationFrame.blurFraction else 0f,
        )
        val initialScrimAlpha = maxOf(
            if (currentChargingFrame.active) currentChargingFrame.scrimAlpha else 0f,
            if (currentNotificationFrame.active) currentNotificationFrame.scrimAlpha else 0f,
        )
        val initialUnderlayScale = minOf(
            if (currentChargingFrame.active) currentChargingFrame.underlayScale else 1f,
            if (currentNotificationFrame.active) currentNotificationFrame.underlayScale else 1f,
        )

        if (currentNotificationFrame.active) {
            cancelNotificationInternal(preserveUnderlay = true)
        }
        clearPendingChargingStart()
        chargingAnimator?.cancel()
        chargingAnimator = null

        val initialTarget = StandbyChargingPolicy.resolveTargetProgress(payload)
        activeChargingPayload = payload
        val timeline = StandbyChargingTimeline()
        activeChargingTimeline = timeline
        chargingTargetFrom = initialTarget
        chargingTargetTo = initialTarget
        chargingTargetAnimStartElapsedMs = -1f
        if (requestFrameRefresh != null) {
            chargingFrameRefresh = requestFrameRefresh
        }

        root.chargingLayer.bindPayload(payload)
        root.chargingLayer.visibility = View.VISIBLE
        root.chargingLayer.bringToFront()
        root.chargingLayer.requestLayout()
        root.chargingLayer.invalidate()
        flowBackground.setNotificationFrozen(true)
        root.resetPendingTouchGestures()
        cancelTimedLyricsReview()
        resetTrackPressScaleImmediate()

        evaluateAndApplyChargingFrame(
            elapsedMs = 0f,
            timeline = timeline,
            payload = payload,
            initialBlurFraction = initialBlurFraction,
            initialScrimAlpha = initialScrimAlpha,
            initialUnderlayScale = initialUnderlayScale,
        )
        acquireDrawWakeLock()
        runCatching { chargingFrameRefresh?.invoke() }

        val animator = ValueAnimator.ofFloat(0f, timeline.totalDurationMs.toFloat())
        animator.duration = timeline.totalDurationMs
        animator.interpolator = LinearInterpolator()
        var exitWakeLockAcquired = false
        animator.addUpdateListener { anim ->
            if (released || isExiting) return@addUpdateListener
            val latestPayload = activeChargingPayload ?: return@addUpdateListener
            val elapsed = anim.animatedValue as Float
            val frame = evaluateAndApplyChargingFrame(
                elapsedMs = elapsed,
                timeline = timeline,
                payload = latestPayload,
                initialBlurFraction = initialBlurFraction,
                initialScrimAlpha = initialScrimAlpha,
                initialUnderlayScale = initialUnderlayScale,
            )
            if (frame.phase != StandbyChargingPhase.EXIT) {
                acquireDrawWakeLock()
            } else if (!exitWakeLockAcquired) {
                exitWakeLockAcquired = true
                acquireDrawWakeLock()
            }
        }
        animator.addListener(object : AnimatorListenerAdapter() {
            private var canceled = false

            override fun onAnimationCancel(animation: Animator) {
                canceled = true
            }

            override fun onAnimationEnd(animation: Animator) {
                if (chargingAnimator === animation) chargingAnimator = null
                if (!canceled && !released) {
                    finishChargingPlayback(fromNaturalCompletion = true)
                }
            }
        })
        chargingAnimator = animator

        val observer = root.chargingLayer.viewTreeObserver
        if (!observer.isAlive) {
            if (BuildConfig.DEBUG) {
                HookLogger.w(
                    "StandbyChargingDiag",
                    "[debug] chargingLayer ViewTreeObserver 不可用，保持首帧待绘制态",
                )
            }
            return
        }

        if (BuildConfig.DEBUG) {
            HookLogger.i(
                "StandbyChargingDiag",
                "充电动画已挂载并等待实际可见首帧 OnPreDraw: level=${payload.levelPercent}, full=${payload.isFull}, wireless=${payload.isWireless}",
            )
        }
        val listener = ViewTreeObserver.OnPreDrawListener {
            if (released || isExiting || !lifetime.allowsUpdates || chargingAnimator !== animator || animator.isStarted) {
                clearPendingChargingStart()
                return@OnPreDrawListener true
            }
            if (!isChargingReadyForFirstFrame(animator)) {
                return@OnPreDrawListener true
            }
            clearPendingChargingStart()
            val startPayload = activeChargingPayload ?: payload
            evaluateAndApplyChargingFrame(
                elapsedMs = 0f,
                timeline = timeline,
                payload = startPayload,
                initialBlurFraction = initialBlurFraction,
                initialScrimAlpha = initialScrimAlpha,
                initialUnderlayScale = initialUnderlayScale,
            )
            acquireDrawWakeLock()
            runCatching { chargingFrameRefresh?.invoke() }
            if (BuildConfig.DEBUG) {
                HookLogger.i(
                    "StandbyChargingDiag",
                    "充电动画首帧可见 OnPreDraw 起播: level=${startPayload.levelPercent}, full=${startPayload.isFull}, totalMs=${timeline.totalDurationMs}",
                )
            }
            animator.start()
            true
        }
        pendingChargingPreDraw = listener
        pendingChargingObserver = observer
        observer.addOnPreDrawListener(listener)
    }

    fun updateChargingProgress(payload: StandbyChargingPayload) {
        if (released || isExiting || !currentChargingFrame.active) return
        val timeline = activeChargingTimeline ?: return
        val newTarget = StandbyChargingPolicy.resolveTargetProgress(payload)
        val prevTarget = chargingTargetTo
        activeChargingPayload = payload
        root.chargingLayer.bindPayload(payload)
        if (abs(newTarget - prevTarget) < 0.0001f) {
            if (BuildConfig.DEBUG) {
                HookLogger.i(
                    "StandbyChargingDiag",
                    "同电量回调仅同步文案不重置进度: level=${payload.levelPercent}, full=${payload.isFull}, text=${payload.percentText}",
                )
            }
            return
        }
        val animStarted = chargingAnimator?.isStarted == true
        val elapsed = if (animStarted) {
            (chargingAnimator?.animatedValue as? Float) ?: 0f
        } else {
            0f
        }
        if (!animStarted || elapsed < StandbyChargingPolicy.PROGRESS_SWEEP_DELAY_MS.toFloat()) {
            chargingTargetFrom = newTarget
            chargingTargetTo = newTarget
            chargingTargetAnimStartElapsedMs = -1f
        } else {
            chargingTargetFrom = resolveEffectiveChargingTarget(elapsed)
            chargingTargetTo = newTarget
            chargingTargetAnimStartElapsedMs = elapsed
        }
        if (BuildConfig.DEBUG) {
            HookLogger.i(
                "StandbyChargingDiag",
                "真实电量变化平滑衔接: from=$chargingTargetFrom, to=$chargingTargetTo, elapsed=$elapsed, started=$animStarted",
            )
        }
        evaluateAndApplyChargingFrame(
            elapsedMs = elapsed,
            timeline = timeline,
            payload = payload,
            initialBlurFraction = currentChargingFrame.blurFraction,
            initialScrimAlpha = currentChargingFrame.scrimAlpha,
            initialUnderlayScale = currentChargingFrame.underlayScale,
        )
    }

    fun cancelCharging() {
        cancelChargingInternal(preserveUnderlay = false)
    }

    private fun cancelChargingInternal(preserveUnderlay: Boolean) {
        val wasPendingOrActive = pendingChargingPreDraw != null || chargingAnimator != null || currentChargingFrame.active
        onChargingPlaybackCompleted = null
        clearPendingChargingStart()
        chargingAnimator?.cancel()
        chargingAnimator = null
        finishChargingPlayback(preserveUnderlay = preserveUnderlay)
        if (BuildConfig.DEBUG && wasPendingOrActive) {
            HookLogger.i(
                "StandbyChargingDiag",
                "取消充电动画并清理残留: preserveUnderlay=$preserveUnderlay",
            )
        }
    }

    internal fun handleChargingEvent(
        levelPercent: Int,
        status: Int,
        plugged: Int,
        wireState: Int,
        fromControllerHook: Boolean,
        requestFrameRefresh: (() -> Unit)? = { NotificationMediaAodLyricHooker.requestAodFrameRefresh(null) },
    ) {
        if (released || isExiting || !lifetime.allowsUpdates) return
        val action = chargingTriggerTracker.onBatteryStateChanged(
            levelPercent = levelPercent,
            status = status,
            plugged = plugged,
            wireState = wireState,
            fromControllerHook = fromControllerHook,
            overlayCurrentlyShowing = currentChargingFrame.active,
            nowUptimeMs = chargingNowUptimeMs(),
            canPresent = root.isShown,
        )
        when (action) {
            StandbyChargingTriggerAction.TRIGGER -> {
                val payload = StandbyChargingPolicy.buildPayload(
                    levelPercent = levelPercent,
                    status = status,
                    plugged = plugged,
                    wireState = wireState,
                    locale = resolveStandbyLocale(),
                )
                showCharging(payload, requestFrameRefresh)
            }
            StandbyChargingTriggerAction.UPDATE -> {
                val payload = StandbyChargingPolicy.buildPayload(
                    levelPercent = levelPercent,
                    status = status,
                    plugged = plugged,
                    wireState = wireState,
                    locale = resolveStandbyLocale(),
                )
                updateChargingProgress(payload)
            }
            StandbyChargingTriggerAction.CANCEL -> {
                cancelCharging()
                onChargingCancelledByUnplug?.invoke()
            }
            StandbyChargingTriggerAction.NONE -> Unit
        }
    }

    private fun handleBatteryBroadcastIntent(intent: Intent, isInitialSticky: Boolean = false) {
        val rawLevel = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        if (rawLevel < 0) return
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).takeIf { it > 0 } ?: 100
        val levelPercent = ((rawLevel * 100f) / scale).roundToInt().coerceIn(0, 100)
        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val wireState = intent.getIntExtra("wire_state", 0)
        NotificationMediaAodStandbySystemGuards.recordBroadcastBatterySnapshot(
            levelPercent = levelPercent,
            status = status,
            plugged = plugged,
            wireState = wireState,
            isInitialSticky = isInitialSticky,
        )
        handleChargingEvent(
            levelPercent = levelPercent,
            status = status,
            plugged = plugged,
            wireState = wireState,
            fromControllerHook = false,
        )
    }

    private fun chargingNowUptimeMs(): Long = chargingMillisProviderForTest?.invoke() ?: try {
        SystemClock.uptimeMillis()
    } catch (_: RuntimeException) {
        System.nanoTime() / 1_000_000L
    }

    private fun resolveStandbyLocale(): Locale = localeOverrideForTest
        ?: root.resources.configuration.locales.takeIf { !it.isEmpty }?.get(0)
        ?: Locale.getDefault()

    private fun syncActiveNotificationTimelineForOrientation(containerW: Int, containerH: Int) {
        val payload = activeNotificationPayload ?: return
        val geometry = root.resolveCanvasGeometryForContainer(containerW, containerH)
        val isPortrait = geometry.displayOrientation == StandbyDisplayOrientation.PORTRAIT
        root.notificationLayer.notificationCanvas.setPortraitHint(isPortrait)
        val usePortraitSingleStage = StandbyNotificationPolicy.usesPortraitSingleStageDetails(
            isPortrait = isPortrait,
            mode = payload.mode,
        )
        if (usePortraitSingleStage != activeNotificationPortraitSingleStage) {
            activeNotificationPortraitSingleStage = usePortraitSingleStage
            activeNotificationTimeline = StandbyNotificationPolicy.buildTimeline(
                supportsStageTwo = payload.supportsStageTwo,
                portraitSingleStageDetails = usePortraitSingleStage,
            )
        }
    }

    private fun evaluateAndApplyNotificationFrame(
        elapsedMs: Float,
        timeline: StandbyNotificationTimeline,
        initialBlurFraction: Float,
        initialScrimAlpha: Float,
        initialUnderlayScale: Float,
    ): StandbyNotificationFrame {
        val (containerW, containerH) = resolveContainerDimensions()
        val effectiveTimeline = activeNotificationTimeline ?: timeline
        val layout = root.notificationLayer.resolveLayoutMetrics(containerW, containerH)
        val frame = StandbyNotificationPolicy.evaluateFrame(
            elapsedMs = elapsedMs,
            timeline = effectiveTimeline,
            layout = layout,
            density = density,
            initialBlurFraction = initialBlurFraction,
            initialScrimAlpha = initialScrimAlpha,
            initialUnderlayScale = initialUnderlayScale,
        )
        currentNotificationFrame = frame
        applyStandbyOverlayUnderlayEffects()
        root.notificationLayer.applyFrame(frame)
        return frame
    }

    private fun evaluateAndApplyChargingFrame(
        elapsedMs: Float,
        timeline: StandbyChargingTimeline,
        payload: StandbyChargingPayload,
        initialBlurFraction: Float,
        initialScrimAlpha: Float,
        initialUnderlayScale: Float,
    ): StandbyChargingFrame {
        val progressTransition = if (chargingTargetAnimStartElapsedMs >= 0f) {
            val dt = (elapsedMs - chargingTargetAnimStartElapsedMs).coerceAtLeast(0f)
            (dt / StandbyChargingPolicy.PROGRESS_SMOOTH_DURATION_MS.toFloat()).coerceIn(0f, 1f)
        } else {
            1f
        }
        val frame = StandbyChargingPolicy.evaluateFrame(
            elapsedMs = elapsedMs,
            levelPercent = payload.levelPercent,
            timeline = timeline,
            density = density,
            isFull = payload.isFull,
            fromProgress = if (chargingTargetAnimStartElapsedMs >= 0f) chargingTargetFrom else chargingTargetTo,
            progressTransitionFraction = progressTransition,
            initialBlurFraction = initialBlurFraction,
            initialScrimAlpha = initialScrimAlpha,
            initialUnderlayScale = initialUnderlayScale,
        )
        currentChargingFrame = frame
        applyStandbyOverlayUnderlayEffects()
        root.chargingLayer.applyFrame(frame)
        return frame
    }

    private fun applyStandbyOverlayUnderlayEffects() {
        val notifActive = currentNotificationFrame.active
        val chargingActive = currentChargingFrame.active
        val blurRadiusDp = maxOf(
            if (notifActive) currentNotificationFrame.blurRadiusDp else 0f,
            if (chargingActive) currentChargingFrame.blurRadiusDp else 0f,
        )
        val underlayScale = minOf(
            if (notifActive) currentNotificationFrame.underlayScale else 1f,
            if (chargingActive) currentChargingFrame.underlayScale else 1f,
        )
        applyNotificationUnderlayEffects(
            blurRadiusDp = blurRadiusDp,
            underlayScale = underlayScale,
        )
    }

    private fun applyNotificationUnderlayEffects(
        blurRadiusDp: Float,
        underlayScale: Float,
    ) {
        if (contentUnderlayLayer.width > 0 && contentUnderlayLayer.height > 0) {
            contentUnderlayLayer.pivotX = contentUnderlayLayer.width / 2f
            contentUnderlayLayer.pivotY = contentUnderlayLayer.height / 2f
        } else {
            val (containerW, containerH) = resolveContainerDimensions()
            val geometry = root.resolveCanvasGeometryForContainer(containerW, containerH)
            contentUnderlayLayer.pivotX = geometry.canvasWidth / 2f
            contentUnderlayLayer.pivotY = geometry.canvasHeight / 2f
        }
        contentUnderlayLayer.scaleX = underlayScale
        contentUnderlayLayer.scaleY = underlayScale

        if (root.heroCoverLayer.width > 0 && root.heroCoverLayer.height > 0) {
            root.heroCoverLayer.pivotX = root.heroCoverLayer.width / 2f
            root.heroCoverLayer.pivotY = root.heroCoverLayer.height / 2f
        } else {
            val (containerW, containerH) = resolveContainerDimensions()
            root.heroCoverLayer.pivotX = containerW / 2f
            root.heroCoverLayer.pivotY = containerH / 2f
        }
        val heroScale = StandbyAodPolicy.resolveNotificationHeroScale(
            underlayScale = underlayScale,
            fullHeightFraction = fullHeightCoverFraction,
        )
        root.heroCoverLayer.scaleX = heroScale
        root.heroCoverLayer.scaleY = heroScale

        val quantizedPx = StandbyNotificationPolicy.quantizeBlurRadiusPx(blurRadiusDp * density)
        val heroClamp = StandbyAodPolicy.shouldUseClampNotificationHeroBlur(fullHeightCoverFraction)
        val fadeCard = coverCard as? StandbyCoverFadeFrameLayout
        val blurChanged = quantizedPx != lastAppliedNotificationBlurPx
        if (blurChanged || (quantizedPx > 0f && heroClamp != lastAppliedNotificationHeroClamp)) {
            lastAppliedNotificationBlurPx = quantizedPx
            if (quantizedPx <= 0f) {
                lastAppliedNotificationHeroClamp = false
                if (blurChanged) {
                    runCatching {
                        root.morphFrame.setRenderEffect(null)
                        root.contentMorphFrame.setRenderEffect(null)
                        isMorphBlurAppliedForTest = false
                    }
                }
                fadeCard?.setNotificationBlurPx(0f)
                runCatching {
                    root.heroCoverLayer.setRenderEffect(null)
                    isHeroLayerRenderEffectNullForTest = true
                    isHeroBlurAppliedForTest = false
                    isHeroBlurClampForTest = false
                }
            } else {
                lastAppliedNotificationHeroClamp = heroClamp
                if (blurChanged) {
                    runCatching {
                        root.morphFrame.setRenderEffect(
                            RenderEffect.createBlurEffect(quantizedPx, quantizedPx, Shader.TileMode.CLAMP),
                        )
                        root.contentMorphFrame.setRenderEffect(
                            RenderEffect.createBlurEffect(quantizedPx, quantizedPx, Shader.TileMode.DECAL),
                        )
                        isMorphBlurAppliedForTest = true
                    }
                }
                if (heroClamp && fadeCard != null) {
                    // 全高态直接把 CLAMP 通知模糊链到 coverCard 单一 RenderEffect 末尾，
                    // 避免对已挂载 4-Pass AGSL 的 coverCard 再包第二层嵌套 FBO 引发 TextureView 右缘渗黑竖线。
                    runCatching {
                        root.heroCoverLayer.setRenderEffect(null)
                        isHeroLayerRenderEffectNullForTest = true
                    }
                    fadeCard.setNotificationBlurPx(quantizedPx)
                    isHeroBlurAppliedForTest = fadeCard.isNotificationBlurAttachedForTest
                    isHeroBlurClampForTest = fadeCard.isNotificationBlurAttachedForTest
                } else {
                    fadeCard?.setNotificationBlurPx(0f)
                    runCatching {
                        root.heroCoverLayer.setRenderEffect(
                            RenderEffect.createBlurEffect(quantizedPx, quantizedPx, Shader.TileMode.DECAL),
                        )
                        isHeroLayerRenderEffectNullForTest = false
                        isHeroBlurAppliedForTest = true
                        isHeroBlurClampForTest = false
                    }
                }
            }
        }
    }

    private fun finishNotificationPlayback(preserveUnderlay: Boolean = false) {
        currentNotificationFrame = StandbyNotificationFrame.INACTIVE
        activeNotificationTimeline = null
        activeNotificationPayload = null
        activeNotificationPortraitSingleStage = false
        if (!preserveUnderlay) {
            applyStandbyOverlayUnderlayEffects()
            if (!currentChargingFrame.active) {
                flowBackground.setNotificationFrozen(false)
            }
        }
        root.notificationLayer.resetAndHide()
    }

    private fun finishChargingPlayback(
        preserveUnderlay: Boolean = false,
        fromNaturalCompletion: Boolean = false,
    ) {
        clearPendingChargingStart()
        currentChargingFrame = StandbyChargingFrame.INACTIVE
        activeChargingTimeline = null
        activeChargingPayload = null
        chargingTargetFrom = 0f
        chargingTargetTo = 0f
        chargingTargetAnimStartElapsedMs = -1f
        if (!preserveUnderlay) {
            applyStandbyOverlayUnderlayEffects()
            if (!currentNotificationFrame.active) {
                flowBackground.setNotificationFrozen(false)
            }
        }
        root.chargingLayer.resetAndHide()
        if (BuildConfig.DEBUG && fromNaturalCompletion) {
            HookLogger.i("StandbyChargingDiag", "充电动画自然播完收口")
        }
        val completion = onChargingPlaybackCompleted
        onChargingPlaybackCompleted = null
        if (fromNaturalCompletion && !preserveUnderlay && !released && !isExiting) {
            completion?.invoke()
        }
    }

    private fun registerBatteryReceiverIfNeeded() {
        if (batteryReceiverRegistered || released || isExiting || !lifetime.allowsUpdates) return
        val registerContext = root.context.applicationContext ?: root.context
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        runCatching {
            val sticky = registerContext.registerReceiver(
                batteryBroadcastReceiver,
                filter,
                Context.RECEIVER_EXPORTED,
            )
            batteryReceiverContext = registerContext
            batteryReceiverRegistered = true
            if (sticky != null) {
                handleBatteryBroadcastIntent(sticky, isInitialSticky = true)
            }
        }
    }

    private fun unregisterBatteryReceiver() {
        if (!batteryReceiverRegistered) return
        val registerContext = batteryReceiverContext
        batteryReceiverRegistered = false
        batteryReceiverContext = null
        if (registerContext != null) {
            runCatching { registerContext.unregisterReceiver(batteryBroadcastReceiver) }
        }
    }

    private fun stopChargingUpdates() {
        unregisterBatteryReceiver()
        cancelCharging()
        chargingTriggerTracker.reset()
    }

    fun release() {
        if (released) return
        hdrDisplayStateAllowed = false
        hdrWindowController.onHeadroomChanged = null
        clearHighlightHdrImmediately()
        onChargingPlaybackCompleted = null
        onChargingCancelledByUnplug = null
        cancelNotification()
        stopChargingUpdates()
        released = true
        syncOrientationListener()
        root.onAttachedToWindowCallback = null
        contentRowView?.beforePanelMeasure = null
        contentRowView?.afterPanelsLayout = null
        root.onBeforeOrientationStateChanged = null
        root.onOrientationStateChanged = null
        cancelOrientationTransition(resetTransforms = true)
        root.configureManualTouchExit(
            enabled = false,
            exitMode = RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_MANUAL_EXIT_MODE,
            onExitRequested = null,
        )
        root.keepScreenOn = false
        isPreventScreenOffActive = false
        root.coverHitTargetProvider = null
        root.topOverlayBlockingProvider = null
        root.notificationActiveProvider = null
        root.chargingActiveProvider = null
        root.onNotificationTapDismiss = null
        root.untimedScrollCanStartProvider = null
        root.onUntimedScrollDrag = null
        root.onLyricsScrollRelease = null
        root.isLyricsFlingActiveProvider = null
        root.onLyricsFlingStop = null
        root.onLyricsFlingStopTapUp = null
        root.onTimedLyricTap = null
        root.trackInfoHitProvider = null
        root.onTrackPressDown = null
        root.onTrackPressRelease = null
        root.onTrackSwipeDrag = null
        root.onTrackSwipeRelease = null
        root.onTrackSwipeCancel = null
        root.onTrackDoubleTap = null
        root.onDetachedFromWindowCallback = null
        cancelTimedLyricsReview()
        clearPendingSeekGuard()
        resetTrackSwipeOffsetImmediate()
        resetTrackPressScaleImmediate()
        onSeekRequestedCallback = null
        onSkipToNextRequestedCallback = null
        onSkipToPreviousRequestedCallback = null
        onTogglePlayPauseRequestedCallback = null
        releasePreventScreenOffWakeLockIfHeld()
        unregisterAnimatedArtworkListener()
        fullHeightStyleAnimator?.cancel()
        fullHeightStyleAnimator = null
        fullHeightStyleFromMetrics = null
        cancelPortraitGeometryTransition(snapToTarget = false)
        minimalTransitionAnimator?.cancel()
        minimalTransitionAnimator = null
        minimalRhythmView?.release()
        minimalProgressView?.release()
        minimalNotificationIconsView?.release()
        root.onOverlayVisibilityChanged = null
        animatedCoverPlayer?.release()
        lifetime.dispose()
        handoffFlowArtworkToken = null
        mainHandler.removeCallbacks(keepAliveRunnable)
        stopClockUpdates()
        pixelShiftAnimator?.cancel()
        clearPendingEnterStart()
        waveGeneration++
        scrollAnimator?.cancel()
        scrollAnimator = null
        activeWaveInserts = emptyMap()
        flowBackground.setScrollFrozen(false)
        releaseHandoffCardFreeze()
        enterAnimator?.cancel()
        enterAnimator = null
        exitAnimator?.cancel()
        exitAnimator = null
        restoreNativeAlbumAlpha()
        nativeAlbumViewRef = null
        liveAnchorProvider = null
        enteredFromDesktop = false
        setMorphHardwareLayers(false)
        (coverCard.outlineProvider as? StandbyCoverOutlineProvider)?.apply {
            cornerRadiusPx = null
            outlineLeftPx = null
            outlineTopPx = null
            outlineWidthPx = null
            outlineHeightPx = null
        }
        clearPendingStructuralLayoutObserver()
        pendingOldVisuals = null
        pendingInsertedSpecs = null
        clearExitingInterludeGhosts()
        coverFadeAnimator?.cancel()
        coverFadeAnimator = null
        waitingForNewTrackCover = false
        showingStaticWhileAwaitingVideo = false
        pendingTrackAnimatedArtwork = null
        lastTrackIconIdentity = 0
        lastTrackFallbackIdentity = 0
        previousTrackIconIdentity = 0
        previousTrackFallbackIdentity = 0
        currentTokenLoadedSource = null
        currentTokenLoadedMediaArtFingerprint = null
        artworkInFlightMediaArtFingerprint = null
        blurController.clearAll(itemViews)
        itemViews.forEach { item ->
            item.cancelVisualAnimation()
            item.unbindWordSync()
        }
        itemViews.clear()
        releaseWakeLockIfHeld()
        handoffCardTone = null
        flowBackground.setMorphLightToneBlend(0f)
        flowBackground.release()
        coverImageView.setImageDrawable(null)
        coverUnderlayView.setImageDrawable(null)
        ownedCoverBitmap?.let { bitmap ->
            if (!bitmap.isRecycled) bitmap.recycle()
        }
        ownedCoverBitmap = null
        underlayBitmap?.let { bitmap ->
            if (!bitmap.isRecycled) bitmap.recycle()
        }
        underlayBitmap = null
        (root.parent as? ViewGroup)?.removeView(root)
    }

    private fun ensureAnimatedArtworkListenerRegistered() {
        if (animatedArtworkCacheListenerRegistered) return
        animatedArtworkCacheListenerRegistered = true
        StandbyAnimatedArtworkCache.addListener(animatedArtworkCacheListener)
    }

    private fun unregisterAnimatedArtworkListener() {
        if (!animatedArtworkCacheListenerRegistered) return
        animatedArtworkCacheListenerRegistered = false
        StandbyAnimatedArtworkCache.removeListener(animatedArtworkCacheListener)
    }

    private fun refreshAnimatedArtworkFromCache() {
        if (released || isExiting || !lifetime.allowsUpdates) return
        val mode = lastBindAnimatedCoverMode
        val resolved = resolveCurrentAnimatedArtwork(
            mode = mode,
            packageName = lastBindPackageName,
            title = lastBindTitle,
            artist = lastBindArtist,
        )
        applyAnimatedCoverState(
            artwork = resolved,
            animatedMode = mode,
            playbackActive = appliedPlaying,
        )
    }

    private fun resolveCurrentAnimatedArtwork(
        mode: Int,
        packageName: String?,
        title: String,
        artist: String,
    ): StandbyAnimatedArtwork? {
        if (StandbyAodPolicy.sanitizeAnimatedCoverMode(mode) == RootConstants.AOD_STANDBY_ANIMATED_COVER_OFF) {
            return null
        }
        val pkg = packageName?.takeIf { it.isNotBlank() } ?: return null
        val lyricSong = LyriconDataBridge.currentSong?.takeIf {
            LyriconDataBridge.currentLyricPackageName == pkg
        }
        val keys = StandbyAnimatedArtworkCache.currentTrackKeys(
            mediaId = lyricSong?.id,
            title = title,
            artist = artist,
            lyricTitle = lyricSong?.name,
            lyricArtist = lyricSong?.artist,
        )
        return StandbyAnimatedArtworkCache.find(pkg, keys)
    }

    private fun hasVisibleRealCover(): Boolean =
        ownedCoverBitmap != null ||
            coverImageView.drawable != null ||
            animatedCoverPlayer?.hasDisplayedVideoFrame() == true

    /**
     * 尝试把当前正在显示的动态视频末帧冻结到静态层，以便安全交出旧视频。
     * 返回 true 表示静态层已持有可展示画面（新截取末帧或已有静态后备）；
     * 返回 false 表示截取失败且无静态后备，调用方必须保持旧 TextureView 不得 reset。
     */
    private fun freezeDynamicFrameToStaticIfNeeded(): Boolean {
        val player = animatedCoverPlayer ?: return ownedCoverBitmap != null && coverImageView.drawable != null
        if (!player.hasDisplayedVideoFrame()) {
            return ownedCoverBitmap != null && coverImageView.drawable != null
        }
        val frozen = player.captureLastFrameBitmap()
        if (frozen != null && !frozen.isRecycled) {
            val previous = ownedCoverBitmap
            ownedCoverBitmap = frozen
            coverImageView.setImageBitmap(frozen)
            coverImageView.alpha = 1f
            staticCoverContainer.setBackgroundColor(0xFF1C1C1E.toInt())
            staticCoverContainer.alpha = 1f
            refreshStaticCoverCropMatrices()
            if (previous != null && previous !== frozen && !previous.isRecycled) {
                previous.recycle()
            }
            return true
        }
        if (ownedCoverBitmap != null && coverImageView.drawable != null) {
            staticCoverContainer.alpha = 1f
            return true
        }
        return false
    }

    private fun applyCoverGeometryOnly(
        targetAspectRatio: Float,
        targetIsAnimated: Boolean,
    ) {
        val prevIsAnimated = currentIsAnimatedCoverSource
        val prevAspect = currentCoverAspectRatio
        if (prevIsAnimated == targetIsAnimated && abs(prevAspect - targetAspectRatio) <= 0.001f) {
            return
        }
        val useFullHeight = StandbyAodPolicy.shouldUseFullHeightFadeStyle(
            mode = lastBindAnimatedCoverMode,
            hasAnimatedCover = targetIsAnimated,
        )
        val targetFraction = if (useFullHeight) 1f else 0f
        fullHeightCoverActive = useFullHeight
        if (isCurrentContainerPortrait() && fullHeightCoverFraction > 0.999f && abs(targetFraction - 1f) <= 0.001f) {
            startPortraitGeometryTransitionOrSnap(
                targetAspectRatio = targetAspectRatio,
                targetIsAnimated = targetIsAnimated,
            )
        } else {
            currentIsAnimatedCoverSource = targetIsAnimated
            currentCoverAspectRatio = targetAspectRatio
            root.heroCoverLayer.setCoverGeometry(targetAspectRatio, targetIsAnimated)
            contentRowView?.setCoverGeometry(targetAspectRatio, targetIsAnimated)
            applyFullHeightVisualState(targetFraction, requestRelayout = true)
        }
    }

    private fun applyAnimatedCoverState(
        artwork: StandbyAnimatedArtwork?,
        animatedMode: Int,
        playbackActive: Boolean,
    ) {
        pendingTrackAnimatedArtwork = artwork
        animatedCoverPlayer?.onFirstFrameReady = { readyArtwork ->
            if (!released &&
                !isExiting &&
                pendingTrackAnimatedArtwork?.videoUrl == readyArtwork.videoUrl
            ) {
                val wasHolding = waitingForNewTrackCover || showingStaticWhileAwaitingVideo
                waitingForNewTrackCover = false
                showingStaticWhileAwaitingVideo = false
                if (wasHolding) {
                    applyAnimatedCoverState(
                        artwork = readyArtwork,
                        animatedMode = lastBindAnimatedCoverMode,
                        playbackActive = appliedPlaying,
                    )
                }
            }
        }
        // 新曲动态首帧尚未就绪，但新曲真实静态图已先到：几何按可见静态图走，同时后台继续准备新视频。
        if (showingStaticWhileAwaitingVideo && artwork != null) {
            if (animatedCoverPlayer?.isDisplayingVideoUrl(artwork.videoUrl) == true) {
                showingStaticWhileAwaitingVideo = false
            } else {
                val canPlayNext = !released &&
                    !isExiting &&
                    lifetime.allowsUpdates &&
                    playbackActive &&
                    StandbyAodPolicy.sanitizeAnimatedCoverMode(animatedMode) !=
                        RootConstants.AOD_STANDBY_ANIMATED_COVER_OFF &&
                    (!coverCard.isAttachedToWindow || root.isShown)
                val targetSidePx = resolveAnimatedCoverTargetSidePx()
                animatedCoverPlayer?.update(
                    artwork = artwork,
                    playbackActive = canPlayNext,
                    targetSidePx = targetSidePx,
                )
                return
            }
        }
        // 切歌等待新封面期间：保持旧封面与原几何不变，旧动态视频仅暂停保留末帧、不继续播放。
        if (waitingForNewTrackCover && hasVisibleRealCover()) {
            if (artwork == null) {
                animatedCoverPlayer?.pauseForTrackHandoff()
                return
            }
            // 新歌若复用相同已显示视频 URL，update 同 URL 不会再触发首帧，直接确认可用并结束等待。
            if (animatedCoverPlayer?.isDisplayingVideoUrl(artwork.videoUrl) == true) {
                waitingForNewTrackCover = false
            } else {
                // 仅在静态层确实持有可用画面（成功抓帧或已有静态后备）时才允许切换到新视频 URL；
                // 否则暂停保留唯一旧视频帧，等待新曲静态图到达后再接管。
                val canSafelySwapOutOldVideo = freezeDynamicFrameToStaticIfNeeded()
                if (!canSafelySwapOutOldVideo) {
                    animatedCoverPlayer?.pauseForTrackHandoff()
                    return
                }
                val canPlayNext = !released &&
                    !isExiting &&
                    lifetime.allowsUpdates &&
                    playbackActive &&
                    StandbyAodPolicy.sanitizeAnimatedCoverMode(animatedMode) !=
                        RootConstants.AOD_STANDBY_ANIMATED_COVER_OFF &&
                    (!coverCard.isAttachedToWindow || root.isShown)
                val targetSidePx = resolveAnimatedCoverTargetSidePx()
                animatedCoverPlayer?.update(
                    artwork = artwork,
                    playbackActive = canPlayNext,
                    targetSidePx = targetSidePx,
                )
                return
            }
        }

        val useFullHeight = StandbyAodPolicy.shouldUseFullHeightFadeStyle(
            mode = animatedMode,
            hasAnimatedCover = artwork != null,
        )
        val targetFraction = if (useFullHeight) 1f else 0f
        val isAnimatedSource = useFullHeight && artwork != null
        currentAnimatedCoverAspectRatio = artwork?.aspectRatio?.takeIf {
            it.isFinite() && it >= 0.01f
        } ?: 0f
        val targetAspectRatio = if (useFullHeight) {
            resolveEffectiveCoverAspectRatio(isAnimatedSource)
        } else {
            currentStaticCoverAspectRatio.takeIf { it.isFinite() && it >= 0.01f } ?: 1f
        }
        val prevIsAnimatedSource = currentIsAnimatedCoverSource
        val prevAspectRatio = currentCoverAspectRatio
        val sourceChanged = prevIsAnimatedSource != isAnimatedSource
        val styleChanged = fullHeightCoverActive != useFullHeight || !hasBoundCoverStyle
        // 同比例的动态封面到达或消失时，也需要刷新静态占位图。
        val artworkChanged = hasAnimatedArtwork != (artwork != null)
        hasAnimatedArtwork = artwork != null
        val aspectChanged = abs(prevAspectRatio - targetAspectRatio) > 0.001f
        val isPortrait = isCurrentContainerPortrait()
        fullHeightCoverActive = useFullHeight

        val shouldSnapNow = !hasBoundCoverStyle || !root.isShown || !hasInitializedFocus
        if (shouldSnapNow) {
            hasBoundCoverStyle = true
            fullHeightStyleAnimator?.cancel()
            fullHeightStyleAnimator = null
            fullHeightStyleFromMetrics = null
            cancelPortraitGeometryTransition(snapToTarget = false)
            currentIsAnimatedCoverSource = isAnimatedSource
            currentCoverAspectRatio = targetAspectRatio
            root.heroCoverLayer.setCoverGeometry(targetAspectRatio, isAnimatedSource)
            contentRowView?.setCoverGeometry(targetAspectRatio, isAnimatedSource)
            if (styleChanged || sourceChanged || artworkChanged || aspectChanged || abs(fullHeightCoverFraction - targetFraction) > 0.001f) {
                applyFullHeightVisualState(targetFraction, requestRelayout = true)
            }
        } else if (styleChanged || abs(fullHeightCoverFraction - targetFraction) > 0.001f) {
            val fromMidFlightMetrics = if (
                isPortrait &&
                fullHeightCoverFraction > 0.001f &&
                (sourceChanged || aspectChanged)
            ) {
                resolveCurrentlyDisplayedMetrics()
            } else {
                null
            }
            cancelPortraitGeometryTransition(snapToTarget = false)
            currentIsAnimatedCoverSource = isAnimatedSource
            currentCoverAspectRatio = targetAspectRatio
            if (fromMidFlightMetrics == null) {
                root.heroCoverLayer.setCoverGeometry(targetAspectRatio, isAnimatedSource)
                contentRowView?.setCoverGeometry(targetAspectRatio, isAnimatedSource)
            }
            animateFullHeightStyleTo(targetFraction, fromPortraitMetrics = fromMidFlightMetrics)
        } else if (sourceChanged || aspectChanged) {
            if (isPortrait && fullHeightCoverFraction > 0.999f) {
                startPortraitGeometryTransitionOrSnap(
                    targetAspectRatio = targetAspectRatio,
                    targetIsAnimated = isAnimatedSource,
                )
            } else {
                cancelPortraitGeometryTransition(snapToTarget = false)
                currentIsAnimatedCoverSource = isAnimatedSource
                currentCoverAspectRatio = targetAspectRatio
                root.heroCoverLayer.setCoverGeometry(targetAspectRatio, isAnimatedSource)
                contentRowView?.setCoverGeometry(targetAspectRatio, isAnimatedSource)
                applyFullHeightVisualState(targetFraction, requestRelayout = true)
            }
        } else if (artworkChanged) {
            val targetMatchesRunning = portraitGeometryAnimator?.isRunning == true &&
                portraitGeometryTargetIsAnimated == isAnimatedSource &&
                abs(portraitGeometryTargetAspectRatio - targetAspectRatio) <= 0.001f
            if (!targetMatchesRunning) {
                applyFullHeightVisualState(targetFraction, requestRelayout = true)
            }
        }

        val canPlayVideo = !released &&
            !isExiting &&
            lifetime.allowsUpdates &&
            playbackActive &&
            StandbyAodPolicy.sanitizeAnimatedCoverMode(animatedMode) !=
                RootConstants.AOD_STANDBY_ANIMATED_COVER_OFF &&
            artwork != null &&
            (!coverCard.isAttachedToWindow || root.isShown)
        val targetSidePx = resolveAnimatedCoverTargetSidePx()
        val enterInProgress = !isExiting && (
            enterAnimator != null ||
                pendingEnterPreDraw != null ||
                transitionProgress < 0.999f
            )
        animatedCoverPlayer?.setRevealAllowed(!enterInProgress)
        if (artwork != null &&
            StandbyAodPolicy.sanitizeAnimatedCoverMode(animatedMode) !=
                RootConstants.AOD_STANDBY_ANIMATED_COVER_OFF
        ) {
            animatedCoverPlayer?.update(
                artwork = artwork,
                playbackActive = canPlayVideo,
                targetSidePx = targetSidePx,
            )
        } else {
            animatedCoverPlayer?.update(
                artwork = null,
                playbackActive = false,
                targetSidePx = targetSidePx,
            )
        }
    }

    private fun resolveAnimatedCoverTargetSidePx(): Int =
        (coverCard as? StandbyCoverFadeFrameLayout)?.resolvedCoreWidthPx(
            coverCard.width.coerceAtLeast(1),
        )?.takeIf { coverCard.width > 0 && coverCard.height > 0 }
            ?: coverCard.height.takeIf { it > 0 }
            ?: root.contentMorphFrame.landscapeCanvas.height.takeIf { it > 0 }
            ?: minOf(
                root.resources.displayMetrics.widthPixels,
                root.resources.displayMetrics.heightPixels,
            )

    private fun isCurrentContainerPortrait(): Boolean {
        val (containerW, containerH) = resolveContainerDimensions()
        val geometry = root.resolveCanvasGeometryForContainer(containerW, containerH)
        return geometry.canvasHeight > geometry.canvasWidth
    }

    private fun resolveCurrentlyDisplayedMetrics(): StandbyLayoutMetrics {
        currentDisplayedLayoutMetrics?.let { return it }
        val (containerW, containerH) = resolveContainerDimensions()
        val geometry = root.resolveCanvasGeometryForContainer(containerW, containerH)
        val insets = root.landscapeCutoutInsets
        return applyPortraitNoLyricPlanAToMetrics(
            StandbyAodPolicy.resolveLayoutMetrics(
                canvasWidth = geometry.canvasWidth.toFloat(),
                canvasHeight = geometry.canvasHeight.toFloat(),
                cutoutLeft = insets.left.toFloat(),
                cutoutRight = insets.right.toFloat(),
                density = density,
                fullHeightFraction = fullHeightCoverFraction,
                coverAspectRatio = currentCoverAspectRatio,
                cutoutTop = insets.top.toFloat(),
                cutoutBottom = insets.bottom.toFloat(),
                isAnimatedCoverSource = currentIsAnimatedCoverSource,
            ),
            geometry.canvasHeight.toFloat(),
        )
    }

    private fun resolveTargetLayoutMetrics(
        fraction: Float,
        aspectRatio: Float,
        isAnimatedSource: Boolean?,
    ): StandbyLayoutMetrics {
        val (containerW, containerH) = resolveContainerDimensions()
        val geometry = root.resolveCanvasGeometryForContainer(containerW, containerH)
        val insets = root.landscapeCutoutInsets
        return applyPortraitNoLyricPlanAToMetrics(
            StandbyAodPolicy.resolveLayoutMetrics(
                canvasWidth = geometry.canvasWidth.toFloat(),
                canvasHeight = geometry.canvasHeight.toFloat(),
                cutoutLeft = insets.left.toFloat(),
                cutoutRight = insets.right.toFloat(),
                density = density,
                fullHeightFraction = fraction,
                coverAspectRatio = aspectRatio,
                cutoutTop = insets.top.toFloat(),
                cutoutBottom = insets.bottom.toFloat(),
                isAnimatedCoverSource = isAnimatedSource,
            ),
            geometry.canvasHeight.toFloat(),
        )
    }

    private fun cancelPortraitGeometryTransition(snapToTarget: Boolean) {
        val running = portraitGeometryAnimator
        portraitGeometryAnimator = null
        running?.cancel()
        currentDisplayedLayoutMetrics = null
        root.heroCoverLayer.setLayoutMetricsOverride(null)
        contentRowView?.setLayoutMetricsOverride(null)
        if (snapToTarget && !released) {
            root.heroCoverLayer.setCoverGeometry(currentCoverAspectRatio, currentIsAnimatedCoverSource)
            contentRowView?.setCoverGeometry(currentCoverAspectRatio, currentIsAnimatedCoverSource)
            applyFullHeightVisualState(fullHeightCoverFraction, requestRelayout = true)
        }
    }

    private fun startPortraitGeometryTransitionOrSnap(
        targetAspectRatio: Float,
        targetIsAnimated: Boolean?,
    ) {
        val running = portraitGeometryAnimator
        if (running != null && running.isRunning &&
            portraitGeometryTargetIsAnimated == targetIsAnimated &&
            abs(portraitGeometryTargetAspectRatio - targetAspectRatio) <= 0.001f
        ) {
            return
        }
        val canAnimate = !released &&
            !isExiting &&
            root.isShown &&
            hasInitializedFocus &&
            transitionProgress >= 0.999f &&
            isCurrentContainerPortrait() &&
            fullHeightCoverFraction > 0.999f
        if (!canAnimate) {
            cancelPortraitGeometryTransition(snapToTarget = false)
            currentCoverAspectRatio = targetAspectRatio
            currentIsAnimatedCoverSource = targetIsAnimated
            root.heroCoverLayer.setCoverGeometry(targetAspectRatio, targetIsAnimated)
            contentRowView?.setCoverGeometry(targetAspectRatio, targetIsAnimated)
            applyFullHeightVisualState(fullHeightCoverFraction, requestRelayout = true)
            return
        }
        val fromMetrics = resolveCurrentlyDisplayedMetrics()
        val toMetrics = resolveTargetLayoutMetrics(
            fraction = fullHeightCoverFraction,
            aspectRatio = targetAspectRatio,
            isAnimatedSource = targetIsAnimated,
        )
        running?.cancel()
        portraitGeometryAnimator = null
        currentCoverAspectRatio = targetAspectRatio
        currentIsAnimatedCoverSource = targetIsAnimated
        portraitGeometryTargetAspectRatio = targetAspectRatio
        portraitGeometryTargetIsAnimated = targetIsAnimated

        // 先应用 p=0 的真实起始帧，杜绝首帧几何或模糊参数跳变。
        val startOverride = StandbyAodPolicy.lerpLayoutMetrics(
            from = fromMetrics,
            to = toMetrics,
            fraction = 0f,
            keepFromStaticFlag = true,
        )
        currentDisplayedLayoutMetrics = startOverride
        root.heroCoverLayer.setLayoutMetricsOverride(startOverride)
        contentRowView?.setLayoutMetricsOverride(startOverride)
        applyFullHeightVisualState(fullHeightCoverFraction, requestRelayout = true, metricsOverride = startOverride)

        val animator = ValueAnimator.ofFloat(0f, 1f)
        animator.duration = StandbyAodPolicy.FULL_HEIGHT_STYLE_TRANSITION_DURATION_MS
        animator.interpolator = LinearInterpolator()
        animator.addUpdateListener { anim ->
            if (released || isExiting) return@addUpdateListener
            val p = StandbyAodPolicy.easeOut(anim.animatedValue as Float)
            val stepMetrics = StandbyAodPolicy.lerpLayoutMetrics(
                from = fromMetrics,
                to = toMetrics,
                fraction = p,
                keepFromStaticFlag = true,
            )
            currentDisplayedLayoutMetrics = stepMetrics
            root.heroCoverLayer.setLayoutMetricsOverride(stepMetrics)
            contentRowView?.setLayoutMetricsOverride(stepMetrics)
            applyFullHeightVisualState(fullHeightCoverFraction, requestRelayout = true, metricsOverride = stepMetrics)
        }
        animator.addListener(object : AnimatorListenerAdapter() {
            private var canceled = false
            override fun onAnimationCancel(animation: Animator) {
                canceled = true
            }

            override fun onAnimationEnd(animation: Animator) {
                if (portraitGeometryAnimator === animator) {
                    portraitGeometryAnimator = null
                }
                if (!canceled && !released && !isExiting) {
                    currentDisplayedLayoutMetrics = null
                    root.heroCoverLayer.setLayoutMetricsOverride(null)
                    contentRowView?.setLayoutMetricsOverride(null)
                    root.heroCoverLayer.setCoverGeometry(targetAspectRatio, targetIsAnimated)
                    contentRowView?.setCoverGeometry(targetAspectRatio, targetIsAnimated)
                    applyFullHeightVisualState(fullHeightCoverFraction, requestRelayout = true)
                }
            }
        })
        portraitGeometryAnimator = animator
        acquireDrawWakeLock()
        animator.start()
    }

    private fun animateFullHeightStyleTo(
        targetFraction: Float,
        fromPortraitMetrics: StandbyLayoutMetrics? = null,
    ) {
        val clampedTarget = targetFraction.coerceIn(0f, 1f)
        val startFraction = fullHeightCoverFraction
        if (abs(startFraction - clampedTarget) <= 0.001f) {
            fullHeightStyleAnimator?.cancel()
            fullHeightStyleAnimator = null
            fullHeightStyleFromMetrics = null
            applyFullHeightVisualState(clampedTarget, requestRelayout = true)
            return
        }
        val running = fullHeightStyleAnimator
        if (running != null && running.isRunning &&
            abs(fullHeightStyleTargetFraction - clampedTarget) <= 0.001f &&
            fromPortraitMetrics == null
        ) {
            return
        }
        fullHeightStyleAnimator?.cancel()
        fullHeightStyleTargetFraction = clampedTarget
        fullHeightStyleFromMetrics = fromPortraitMetrics
        val targetMetrics = fromPortraitMetrics?.let {
            resolveTargetLayoutMetrics(
                fraction = clampedTarget,
                aspectRatio = currentCoverAspectRatio,
                isAnimatedSource = currentIsAnimatedCoverSource,
            )
        }
        val animator = ValueAnimator.ofFloat(0f, 1f)
        animator.duration = StandbyAodPolicy.FULL_HEIGHT_STYLE_TRANSITION_DURATION_MS
        animator.interpolator = LinearInterpolator()
        animator.addUpdateListener { anim ->
            if (released) return@addUpdateListener
            val p = StandbyAodPolicy.easeOut(anim.animatedValue as Float)
            val next = StandbyAodPolicy.lerp(startFraction, clampedTarget, p)
            if (fromPortraitMetrics != null && targetMetrics != null) {
                val step = StandbyAodPolicy.lerpLayoutMetrics(
                    from = fromPortraitMetrics,
                    to = targetMetrics,
                    fraction = p,
                    keepFromStaticFlag = true,
                )
                currentDisplayedLayoutMetrics = step
                root.heroCoverLayer.setLayoutMetricsOverride(step)
                contentRowView?.setLayoutMetricsOverride(step)
                applyFullHeightVisualState(next, requestRelayout = true, metricsOverride = step)
            } else {
                applyFullHeightVisualState(next, requestRelayout = true)
            }
        }
        animator.addListener(object : AnimatorListenerAdapter() {
            private var canceled = false
            override fun onAnimationCancel(animation: Animator) {
                canceled = true
            }

            override fun onAnimationEnd(animation: Animator) {
                if (fullHeightStyleAnimator === animator) {
                    fullHeightStyleAnimator = null
                    fullHeightStyleFromMetrics = null
                }
                if (!canceled && !released) {
                    currentDisplayedLayoutMetrics = null
                    root.heroCoverLayer.setLayoutMetricsOverride(null)
                    contentRowView?.setLayoutMetricsOverride(null)
                    root.heroCoverLayer.setCoverGeometry(currentCoverAspectRatio, currentIsAnimatedCoverSource)
                    contentRowView?.setCoverGeometry(currentCoverAspectRatio, currentIsAnimatedCoverSource)
                    applyFullHeightVisualState(clampedTarget, requestRelayout = true)
                }
            }
        })
        fullHeightStyleAnimator = animator
        acquireDrawWakeLock()
        animator.start()
    }

    private fun applyFullHeightVisualState(
        fraction: Float,
        requestRelayout: Boolean,
        metricsOverride: StandbyLayoutMetrics? = null,
    ) {
        val clamped = fraction.coerceIn(0f, 1f)
        fullHeightCoverFraction = clamped
        if (metricsOverride == null) {
            root.heroCoverLayer.setFullHeightFraction(clamped)
            contentRowView?.setFullHeightFraction(clamped)
        }

        if (transitionProgress < 0.999f) {
            applyMorphFrame(transitionProgress, entering = !isExiting)
        } else {
            val (containerW, containerH) = resolveContainerDimensions()
            val geometry = root.resolveCanvasGeometryForContainer(containerW, containerH)
            val insets = root.landscapeCutoutInsets
            val metrics = metricsOverride ?: applyPortraitNoLyricPlanAToMetrics(StandbyAodPolicy.resolveLayoutMetrics(
                canvasWidth = geometry.canvasWidth.toFloat(),
                canvasHeight = geometry.canvasHeight.toFloat(),
                cutoutLeft = insets.left.toFloat(),
                cutoutRight = insets.right.toFloat(),
                density = density,
                fullHeightFraction = clamped,
                coverAspectRatio = currentCoverAspectRatio,
                cutoutTop = insets.top.toFloat(),
                cutoutBottom = insets.bottom.toFloat(),
                isAnimatedCoverSource = currentIsAnimatedCoverSource,
            ), geometry.canvasHeight.toFloat())
            currentDisplayedLayoutMetrics = metrics
            val elevationFraction = StandbyAodPolicy.resolveCoverElevationFraction(clamped, 1f)
            coverCard.elevation = StandbyAodPolicy.COVER_SHADOW_ELEVATION_DP * density * elevationFraction
            val coreExpandFraction = StandbyAodPolicy.resolveCoverCoreExpandFraction(clamped, 1f)
            val fadeFraction = StandbyAodPolicy.resolveCoverFadeFraction(clamped, 1f)
            val resolvedCoreH = metrics.coverCoreHeight.coerceIn(1f, metrics.coverSide.coerceAtLeast(1f))
            val cornerPx = when {
                clamped <= 0.001f -> null
                clamped >= 0.999f -> 0f
                else -> StandbyAodPolicy.resolveCoverCornerRadiusPx(
                    minOf(metrics.coverCoreWidth, resolvedCoreH),
                    clamped,
                    isPortraitLayout = metrics.isPortraitLayout,
                )
            }
            val outlineBounds = StandbyAodPolicy.resolveDynamicCoverMorphOutlineBounds(
                totalWidthPx = metrics.coverWidth,
                totalHeightPx = metrics.coverSide,
                coreLeftPx = metrics.coverCoreLeftOffset,
                coreWidthPx = metrics.coverCoreWidth,
                fullHeightFraction = clamped,
                fadeFraction = fadeFraction,
                albumAspectRatio = null,
                coreExpandFraction = coreExpandFraction,
                coreHeightPx = resolvedCoreH,
            )
            val (visibleCoreW, visibleCoreH) = StandbyAodPolicy.resolveDynamicCoverStaticVisibleSize(
                coreWidthPx = metrics.coverCoreWidth,
                totalHeightPx = metrics.coverSide,
                fullHeightFraction = clamped,
                coreExpandFraction = coreExpandFraction,
                albumAspectRatio = null,
                coreHeightPx = resolvedCoreH,
            )
            portraitCoverLayout = metrics.isPortraitLayout
            animatedCoverPlayer?.setPortraitFitMode(metrics.isPortraitLayout)
            lastStaticCoverVisibleWidthPx = visibleCoreW
            lastStaticCoverVisibleHeightPx = visibleCoreH
            lastStaticCoverCoreExpandFraction = coreExpandFraction
            applyStaticCoverCropMatrix(coverImageView, visibleCoreW, visibleCoreH, coreExpandFraction)
            applyStaticCoverCropMatrix(coverUnderlayView, visibleCoreW, visibleCoreH, coreExpandFraction)
            val outlineLeftPx = outlineBounds?.left
            val outlineTopPx = outlineBounds?.top
            val outlineWidthPx = outlineBounds?.width
            val outlineHeightPx = outlineBounds?.height
            val hasSubBoundsOutline = outlineBounds != null && (
                outlineBounds.left > 0.5f ||
                    outlineBounds.top > 0.5f ||
                    outlineBounds.width < metrics.coverWidth - 0.5f ||
                    outlineBounds.height < metrics.coverSide - 0.5f
                )
            val outlineProvider = coverCard.outlineProvider as? StandbyCoverOutlineProvider
            if (outlineProvider != null) {
                val cornerChanged = nullableFloatChanged(outlineProvider.cornerRadiusPx, cornerPx)
                val leftChanged = nullableFloatChanged(outlineProvider.outlineLeftPx, outlineLeftPx)
                val topChanged = nullableFloatChanged(outlineProvider.outlineTopPx, outlineTopPx)
                val widthChanged = nullableFloatChanged(outlineProvider.outlineWidthPx, outlineWidthPx)
                val heightChanged = nullableFloatChanged(outlineProvider.outlineHeightPx, outlineHeightPx)
                if (cornerChanged || leftChanged || topChanged || widthChanged || heightChanged) {
                    outlineProvider.cornerRadiusPx = cornerPx
                    outlineProvider.outlineLeftPx = outlineLeftPx
                    outlineProvider.outlineTopPx = outlineTopPx
                    outlineProvider.outlineWidthPx = outlineWidthPx
                    outlineProvider.outlineHeightPx = outlineHeightPx
                    coverCard.invalidateOutline()
                }
            }
            (coverCard as? StandbyCoverFadeFrameLayout)?.apply {
                setCoreLayoutMetrics(
                    coreLeftOffsetPx = metrics.coverCoreLeftOffset,
                    coreWidthPx = metrics.coverCoreWidth,
                    leftBlurWidthPx = metrics.leftBlurWidth,
                    coreHeightPx = resolvedCoreH,
                    verticalFade = metrics.isPortraitLayout,
                    isStaticCover = metrics.isStaticFullHeightCover,
                )
                setFullHeightAppearance(
                    fullHeightFraction = clamped,
                    fadeFraction = fadeFraction,
                    morphCornerRadiusPx = cornerPx,
                    hasSubBoundsOutline = hasSubBoundsOutline,
                    outlineLeftPx = outlineLeftPx,
                    outlineTopPx = outlineTopPx,
                    outlineWidthPx = outlineWidthPx,
                    outlineHeightPx = outlineHeightPx,
                )
            }
        }
        if (currentNotificationFrame.active || currentChargingFrame.active) {
            applyStandbyOverlayUnderlayEffects()
        }
        if (requestRelayout && coverCard.isAttachedToWindow) {
            coverCard.requestLayout()
            root.heroCoverLayer.heroCanvas.requestLayout()
            contentRowView?.requestLayout()
        }
    }

    internal fun onHostVisibilityChanged(visible: Boolean) {
        if (released || isExiting) {
            syncOrientationListener()
            return
        }
        if (visible) {
            root.refreshDisplayRotationAndState()
        }
        syncOrientationListener()
        if (!visible) {
            cancelPortraitGeometryTransition(snapToTarget = false)
            animatedCoverPlayer?.stopAndResetSurfaceState()
        } else if (appliedPlaying) {
            refreshAnimatedArtworkFromCache()
        }
    }

    private fun updateHeader(
        title: String,
        artist: String,
        mainTypeface: Typeface?,
        secondaryTypeface: Typeface?,
    ) {
        val safeTitle = title.trim()
        val safeArtist = artist.trim()
        var titleVisualChanged = false
        if (titleView.text.toString() != safeTitle) {
            titleView.text = safeTitle
            titleVisualChanged = true
        }
        titleView.visibility = if (safeTitle.isNotEmpty()) View.VISIBLE else View.GONE
        val resolvedTitleTypeface = Typeface.create(mainTypeface ?: Typeface.DEFAULT, Typeface.BOLD)
        if (titleView.typeface != resolvedTitleTypeface) {
            titleView.typeface = resolvedTitleTypeface
            titleVisualChanged = true
        }
        if (safeTitle.isNotEmpty() && (titleVisualChanged || titleView.tag != HEADER_TOP_ALIGNED_TAG)) {
            syncTitleTopGlyphAlignment(safeTitle)
            titleView.tag = HEADER_TOP_ALIGNED_TAG
        }
        if (artistView.text.toString() != safeArtist) {
            artistView.text = safeArtist
        }
        artistView.visibility = if (safeArtist.isNotEmpty()) View.VISIBLE else View.GONE
        val resolvedArtistTypeface = secondaryTypeface ?: Typeface.DEFAULT
        if (artistView.typeface != resolvedArtistTypeface) {
            artistView.typeface = resolvedArtistTypeface
        }
        minimalTitleView?.let { mv ->
            if (mv.text.toString() != safeTitle) {
                mv.text = safeTitle
                minimalAnchorsDirty = true
            }
            mv.visibility = if (safeTitle.isNotEmpty()) View.VISIBLE else View.GONE
            if (mv.typeface != resolvedTitleTypeface) {
                mv.typeface = resolvedTitleTypeface
                minimalAnchorsDirty = true
            }
        }
        minimalArtistView?.let { mv ->
            if (mv.text.toString() != safeArtist) {
                mv.text = safeArtist
                minimalAnchorsDirty = true
            }
            mv.visibility = if (safeArtist.isNotEmpty()) View.VISIBLE else View.GONE
            if (mv.typeface != resolvedArtistTypeface) {
                mv.typeface = resolvedArtistTypeface
                minimalAnchorsDirty = true
            }
        }
        syncArtistRowVisibility()
        syncMinimalWidgetMargins()
    }

    private fun syncTitleTopGlyphAlignment(titleText: String) {
        val desiredTopMargin = computeTopGlyphMargin(
            paint = titleView.paint,
            sampleText = titleText,
            textSizePx = titleView.textSize,
        )
        applyTopMargin(titleView, desiredTopMargin)
        applyTopMargin(clockTimeView, desiredTopMargin)
    }

    private fun syncClockTopGlyphAlignment() {
        val desiredTopMargin = computeTopGlyphMargin(
            paint = clockTimeView.paint,
            sampleText = TITLE_CAP_SAMPLE,
            textSizePx = clockTimeView.textSize,
        )
        applyTopMargin(clockTimeView, desiredTopMargin)
    }

    private fun computeTopGlyphMargin(
        paint: Paint,
        sampleText: String,
        textSizePx: Float,
    ): Int = -computeStandbyGlyphTopInsetPx(
        paint = paint,
        sampleText = sampleText,
        textSizePx = textSizePx,
        includeTitleCap = true,
    ).roundToInt()

    private fun applyTopMargin(view: View, topMargin: Int) {
        val lp = view.layoutParams as? LinearLayout.LayoutParams ?: return
        if (lp.topMargin != topMargin) {
            lp.topMargin = topMargin
            view.layoutParams = lp
        }
    }

    private fun syncArtistRowVisibility() {
        artistRow.visibility = if (
            artistView.visibility == View.VISIBLE ||
            clockExtraView.visibility == View.VISIBLE
        ) {
            View.VISIBLE
        } else {
            View.GONE
        }
    }

    private fun updateClockHeader(
        style: AodTextStyleConfig,
        mainTypeface: Typeface?,
        secondaryTypeface: Typeface?,
    ): Boolean {
        clockStyle = style
        val resolvedPrimaryTypeface = Typeface.create(mainTypeface ?: Typeface.DEFAULT, Typeface.BOLD)
        val resolvedSecondaryTypeface = secondaryTypeface ?: Typeface.DEFAULT
        var clockTypefaceChanged = false
        if (clockTimeView.typeface != resolvedPrimaryTypeface) {
            clockTimeView.typeface = resolvedPrimaryTypeface
            clockTypefaceChanged = true
        }
        if (clockExtraView.typeface != resolvedSecondaryTypeface) {
            clockExtraView.typeface = resolvedSecondaryTypeface
        }
        minimalClockTimeView?.let { mv ->
            if (mv.typeface != resolvedPrimaryTypeface) mv.typeface = resolvedPrimaryTypeface
        }
        minimalDateView?.let { mv ->
            if (mv.typeface != resolvedSecondaryTypeface) mv.typeface = resolvedSecondaryTypeface
        }
        val changed = updateClockAndPixelShifts(style)
        if (!StandbyClockPolicy.isClockEnabled(style.standbyClockMode)) return changed
        if (titleView.visibility != View.VISIBLE && (changed || clockTypefaceChanged)) {
            syncClockTopGlyphAlignment()
        } else if (titleView.visibility == View.VISIBLE) {
            val titleTopMargin = (titleView.layoutParams as? LinearLayout.LayoutParams)?.topMargin
            if (titleTopMargin != null) {
                applyTopMargin(clockTimeView, titleTopMargin)
            }
        }
        return changed
    }

    private fun updateClockAndPixelShifts(style: AodTextStyleConfig): Boolean {
        val nowMillis = clockMillisProviderForTest?.invoke() ?: System.currentTimeMillis()
        val clockEnabled = StandbyClockPolicy.isClockEnabled(style.standbyClockMode)
        if (clockEnabled || style.standbyBurnInProtection) {
            registerClockReceiverIfNeeded()
            scheduleNextClockTick(
                nowMillis = nowMillis,
                showSeconds = clockEnabled && style.standbyClockShowSeconds,
                shiftEnabled = style.standbyBurnInProtection,
            )
        } else {
            stopClockUpdates()
        }
        val shifted = updatePixelShifts(style.standbyBurnInProtection, nowMillis)
        return applyClockDisplay(style, nowMillis) || shifted
    }

    private fun applyClockDisplay(style: AodTextStyleConfig, nowMillis: Long): Boolean {
        val is24Hour = is24HourFormatOverrideForTest ?: DateFormat.is24HourFormat(root.context)
        val locale = localeOverrideForTest
            ?: root.resources.configuration.locales.takeIf { !it.isEmpty }?.get(0)
            ?: Locale.getDefault()
        val timeZone = timeZoneOverrideForTest ?: TimeZone.getDefault()
        val display = StandbyClockPolicy.formatClockDisplay(
            timeMillis = nowMillis,
            clockMode = style.standbyClockMode,
            showSeconds = style.standbyClockShowSeconds,
            extraFlags = style.standbyClockExtraFlags,
            is24HourFormat = is24Hour,
            locale = locale,
            timeZone = timeZone,
        )
        val changed = lastClockDisplay != display
        if (!changed) return false
        lastClockDisplay = display
        minimalAnchorsDirty = true
        if (!display.visible) {
            clockTimeView.visibility = View.GONE
            clockTimeView.text = ""
            clockExtraView.visibility = View.GONE
            clockExtraView.text = ""
            minimalClockTimeView?.apply { visibility = View.GONE; text = "" }
            minimalDateView?.apply { visibility = View.GONE; text = "" }
            syncArtistRowVisibility()
            syncMinimalWidgetMargins()
            return true
        }
        val clockSeq = buildClockTimeCharSequence(display.time)
        clockTimeView.visibility = View.VISIBLE
        clockTimeView.text = clockSeq
        minimalClockTimeView?.apply {
            visibility = View.VISIBLE
            text = clockSeq
        }
        if (display.extraText.isEmpty()) {
            clockExtraView.visibility = View.GONE
            clockExtraView.text = ""
            minimalDateView?.apply { visibility = View.GONE; text = "" }
        } else {
            clockExtraView.text = display.extraText
            clockExtraView.visibility = View.VISIBLE
            minimalDateView?.apply {
                text = display.extraText
                visibility = View.VISIBLE
            }
        }
        syncArtistRowVisibility()
        syncMinimalWidgetMargins()
        return true
    }

    private fun buildClockTimeCharSequence(time: StandbyClockTimeText): CharSequence {
        if (time.amPmText.isEmpty()) return time.digitsText
        val full = time.fullText
        val builder = SpannableStringBuilder(full)
        val start = if (time.amPmBeforeDigits) 0 else time.digitsText.length + 1
        val end = (start + time.amPmText.length).coerceAtMost(full.length)
        if (start in 0 until end) {
            builder.setSpan(
                RelativeSizeSpan(StandbyAodPolicy.CLOCK_AM_PM_SIZE_RATIO),
                start,
                end,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
        }
        return builder
    }

    private fun scheduleNextClockTick(nowMillis: Long, showSeconds: Boolean, shiftEnabled: Boolean) {
        mainHandler.removeCallbacks(clockTickRunnable)
        clockTickScheduled = false
        if (released || isExiting || !lifetime.allowsUpdates) return
        val clockDelay = StandbyClockPolicy.delayUntilNextTickMillis(nowMillis, showSeconds)
        val delayMs = if (shiftEnabled) {
            minOf(clockDelay, StandbyPixelShift.delayUntilNextMinute(nowMillis))
        } else {
            clockDelay
        }
        clockTickScheduled = mainHandler.postDelayed(clockTickRunnable, delayMs)
    }

    private fun registerClockReceiverIfNeeded() {
        if (clockReceiverRegistered || released || isExiting || !lifetime.allowsUpdates) return
        val registerContext = root.context.applicationContext ?: root.context
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        runCatching {
            registerContext.registerReceiver(clockBroadcastReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            clockReceiverContext = registerContext
            clockReceiverRegistered = true
        }
    }

    private fun unregisterClockReceiver() {
        if (!clockReceiverRegistered) return
        val registerContext = clockReceiverContext
        clockReceiverRegistered = false
        clockReceiverContext = null
        if (registerContext != null) {
            runCatching { registerContext.unregisterReceiver(clockBroadcastReceiver) }
        }
    }

    private fun stopClockUpdates() {
        mainHandler.removeCallbacks(clockTickRunnable)
        clockTickScheduled = false
        unregisterClockReceiver()
    }

    private fun updateArtwork(
        title: String,
        artist: String,
        packageName: String?,
        artworkIcon: Icon?,
        fallbackAlbumDrawable: Drawable?,
        playing: Boolean,
    ): Boolean {
        val rawIconIdentity = artworkIcon?.let(System::identityHashCode) ?: 0
        val rawFallbackIdentity = fallbackAlbumDrawable?.let(System::identityHashCode) ?: 0
        val staleIconFromPrevTrack = rawIconIdentity != 0 && rawIconIdentity == previousTrackIconIdentity
        val staleFallbackFromPrevTrack = rawFallbackIdentity != 0 && rawFallbackIdentity == previousTrackFallbackIdentity
        val effectiveArtworkIcon = if (staleIconFromPrevTrack) null else artworkIcon
        val effectiveFallbackDrawable = if (staleFallbackFromPrevTrack) null else fallbackAlbumDrawable
        if (rawIconIdentity != 0 && !staleIconFromPrevTrack) {
            lastTrackIconIdentity = rawIconIdentity
        }
        if (rawFallbackIdentity != 0 && !staleFallbackFromPrevTrack) {
            lastTrackFallbackIdentity = rawFallbackIdentity
        }
        val iconIdentity = effectiveArtworkIcon?.let(System::identityHashCode) ?: 0
        val fallbackIdentity = effectiveFallbackDrawable?.let(System::identityHashCode) ?: 0
        val token = "${packageName.orEmpty()}:$title:$artist:$iconIdentity:$fallbackIdentity"
        val context = root.context.applicationContext ?: root.context
        val liveMediaArtEntry = findMatchingMediaArtwork(context, packageName, title)
        val liveMediaArtFp = liveMediaArtEntry?.second
        val liveMediaArtMaxSide = liveMediaArtEntry?.first?.let { maxOf(it.width, it.height) } ?: 0
        val shouldReloadForMediaMetadata = liveMediaArtFp != null && (
            currentTokenLoadedSource != StandbyCoverCandidateSource.MEDIA_METADATA ||
                currentTokenLoadedMediaArtFingerprint != liveMediaArtFp
            )

        val requestId: Int
        if (token == lastArtworkToken) {
            val cachedHit = StandbyArtworkCache.obtain(token)
            val cacheHasFreshMediaArt = cachedHit != null &&
                liveMediaArtFp != null &&
                cachedHit.source == StandbyCoverCandidateSource.MEDIA_METADATA &&
                cachedHit.mediaArtFingerprint == liveMediaArtFp
            val cacheIsHigherRes = cachedHit != null &&
                maxOf(cachedHit.cover.width, cachedHit.cover.height) > currentTokenLoadedMaxSide
            if (cachedHit != null && (cacheHasFreshMediaArt || (!shouldReloadForMediaMetadata && cacheIsHigherRes))) {
                artworkRequestSeq.incrementAndGet()
                artworkInFlightToken = null
                artworkInFlightMediaArtFingerprint = null
                commitArtworkWithSource(
                    loaded = cachedHit.cover,
                    flowArtwork = cachedHit.flow,
                    crossfade = true,
                    source = cachedHit.source,
                    mediaArtFingerprint = cachedHit.mediaArtFingerprint,
                )
                return true
            }
            val sameInFlight = artworkInFlightToken == token &&
                (!shouldReloadForMediaMetadata || artworkInFlightMediaArtFingerprint == liveMediaArtFp)
            val canUpgrade = currentTokenLoadedMaxSide in 1 until LOW_RES_UPGRADE_THRESHOLD_PX &&
                liveMediaArtMaxSide > currentTokenLoadedMaxSide
            val canRetryEmpty = currentTokenLoadedMaxSide == 0 &&
                artworkInFlightToken != token &&
                (artworkEmptyRetryCount < MAX_EMPTY_ARTWORK_RETRIES || liveMediaArtMaxSide > 0)
            val forceMediaReload = shouldReloadForMediaMetadata && !sameInFlight
            if (!forceMediaReload && !canUpgrade && !canRetryEmpty) {
                flowBackground.update(tone = MediaFlowTone.DARK, playing = playing)
                return false
            }
            if (canRetryEmpty && artworkEmptyRetryCount < MAX_EMPTY_ARTWORK_RETRIES) {
                artworkEmptyRetryCount++
            }
            requestId = artworkRequestSeq.incrementAndGet()
        } else {
            lastArtworkToken = token
            handoffFlowArtworkToken = null
            currentTokenLoadedMaxSide = 0
            currentTokenLoadedSource = null
            currentTokenLoadedMediaArtFingerprint = null
            artworkEmptyRetryCount = 0
            artworkInFlightToken = null
            artworkInFlightMediaArtFingerprint = null
            // token 变更立即递增序列号，包括命中缓存的场景也立即令上一曲在途请求失效。
            requestId = artworkRequestSeq.incrementAndGet()
            // 1 槽位最近曲目缓存命中：同步提交封面与流光，进场首帧不再黑闪；
            // 若命中为低分图或 MediaMetadataHelper 已有更新/匹配的新封面，仍放行一次热升级加载。
            val hit = StandbyArtworkCache.obtain(token)
            if (hit != null) {
                commitArtworkWithSource(
                    loaded = hit.cover,
                    flowArtwork = hit.flow,
                    crossfade = true,
                    source = hit.source,
                    mediaArtFingerprint = hit.mediaArtFingerprint,
                )
                val hitMaxSide = maxOf(hit.cover.width, hit.cover.height)
                val hitNeedsFreshMedia = liveMediaArtFp != null && (
                    hit.source != StandbyCoverCandidateSource.MEDIA_METADATA ||
                        hit.mediaArtFingerprint != liveMediaArtFp
                    )
                if (!hitNeedsFreshMedia &&
                    (hitMaxSide >= LOW_RES_UPGRADE_THRESHOLD_PX || liveMediaArtMaxSide <= hitMaxSide)
                ) {
                    return true
                }
            }
        }

        // 主线程仅做零成本快速校验（非位图占位 + 已缓存指纹），未确认的占位不可首帧直出，重活全部挪到后台。
        val instantFallbackBitmap = if (ownedCoverBitmap == null &&
            effectiveFallbackDrawable != null &&
            StandbyPlaceholderFingerprintCache.isConfirmedSafeForInstantDisplay(context, packageName, effectiveFallbackDrawable)
        ) {
            drawableToScaledBitmap(effectiveFallbackDrawable)
        } else {
            null
        }
        if (ownedCoverBitmap == null && instantFallbackBitmap != null && !instantFallbackBitmap.isRecycled) {
            val instant = runCatching { instantFallbackBitmap.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
            if (instant != null) {
                commitArtworkWithSource(
                    loaded = instant,
                    flowArtwork = MediaFlowArtwork.prepare(instant, blur = false),
                    crossfade = false,
                    source = StandbyCoverCandidateSource.FALLBACK_SNAPSHOT,
                    mediaArtFingerprint = null,
                )
            }
        }

        artworkInFlightToken = token
        artworkInFlightMediaArtFingerprint = liveMediaArtFp
        StandbyArtworkLoader.execute {
            if (released || !lifetime.allowsUpdates || artworkRequestSeq.get() != requestId || lastArtworkToken != token) {
                if (instantFallbackBitmap != null && !instantFallbackBitmap.isRecycled) instantFallbackBitmap.recycle()
                return@execute
            }
            val verifiedFallbackSnapshot = when {
                instantFallbackBitmap != null && !instantFallbackBitmap.isRecycled -> instantFallbackBitmap
                effectiveFallbackDrawable != null &&
                    !isStandbyFallbackPlaceholderDrawable(context, packageName, effectiveFallbackDrawable, snapshotBitmap = null)
                -> drawableToScaledBitmap(effectiveFallbackDrawable)?.takeUnless { bmp ->
                    val rejected = isStandbyFallbackPlaceholderDrawable(context, packageName, effectiveFallbackDrawable, snapshotBitmap = bmp)
                    if (rejected && !bmp.isRecycled) bmp.recycle()
                    rejected
                }
                else -> null
            }
            val loadedCover = loadCoverBitmap(
                context = context,
                title = title,
                artworkIcon = effectiveArtworkIcon,
                packageName = packageName,
                fallbackSnapshot = verifiedFallbackSnapshot,
            )
            val loaded = loadedCover?.bitmap
            if (released || !lifetime.allowsUpdates || artworkRequestSeq.get() != requestId || lastArtworkToken != token) {
                if (loaded != null && !loaded.isRecycled) loaded.recycle()
                mainHandler.post {
                    if (artworkInFlightToken == token && artworkRequestSeq.get() == requestId) {
                        artworkInFlightToken = null
                        artworkInFlightMediaArtFingerprint = null
                    }
                }
                return@execute
            }
            val flowArtwork = loaded?.let { MediaFlowArtwork.prepare(it, blur = false) }
            if (loaded != null && flowArtwork != null) {
                runCatching { loaded.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
                    ?.let { copy ->
                        StandbyArtworkCache.put(
                            token = token,
                            cover = copy,
                            flow = flowArtwork,
                            source = loadedCover.candidateSource,
                            mediaArtFingerprint = loadedCover.mediaArtFingerprint,
                        )
                    }
            }
            mainHandler.post {
                if (artworkInFlightToken == token && artworkRequestSeq.get() == requestId) {
                    artworkInFlightToken = null
                    artworkInFlightMediaArtFingerprint = null
                }
                if (released || !lifetime.allowsUpdates || artworkRequestSeq.get() != requestId || lastArtworkToken != token) {
                    if (loaded != null && !loaded.isRecycled) loaded.recycle()
                    return@post
                }
                commitArtworkWithSource(
                    loaded = loaded,
                    flowArtwork = flowArtwork,
                    crossfade = true,
                    source = loadedCover?.candidateSource,
                    mediaArtFingerprint = loadedCover?.mediaArtFingerprint,
                )
            }
        }
        return true
    }

    private fun findMatchingMediaArtwork(
        context: Context,
        packageName: String?,
        title: String,
    ): Pair<Bitmap, StandbyMediaArtFingerprint>? {
        if (packageName.isNullOrBlank()) return null
        val mediaInfo = runCatching {
            MediaMetadataHelper.getMediaInfo(context, packageName, HookLogger)
        }.getOrNull() ?: return null
        val art = mediaInfo.albumArt ?: return null
        if (art.isRecycled || art.width <= 0 || art.height <= 0) return null
        val titleMatches = title.isBlank() || mediaInfo.title.isBlank() ||
            MediaMetadataHelper.artworkTitlesMatch(mediaInfo.title, title)
        if (!titleMatches) return null
        return art to StandbyMediaArtFingerprint.of(art)
    }

    /**
     * 提交封面与流光：
     * - 新曲真实封面到达时与旧封面（或冻结的旧动态末帧）做交叉淡入并同步触发平滑布局过渡；
     * - 已有真实封面时遇到空结果/占位/超时，严格保持上一张可见封面与原几何不变，绝不提前淡出清空；
     * - 仅冷启动无真实旧封面时保持透明由流体背景承接。
     */
    private fun commitArtwork(loaded: Bitmap?, flowArtwork: MediaFlowArtwork?, crossfade: Boolean) {
        commitArtworkWithSource(loaded, flowArtwork, crossfade, source = null, mediaArtFingerprint = null)
    }

    private fun commitArtworkWithSource(
        loaded: Bitmap?,
        flowArtwork: MediaFlowArtwork?,
        crossfade: Boolean,
        source: StandbyCoverCandidateSource?,
        mediaArtFingerprint: StandbyMediaArtFingerprint?,
    ) {
        if (released) return
        if (loaded != null) {
            artworkEmptyRetryCount = 0
            val loadedMax = maxOf(loaded.width, loaded.height)
            currentCoverMaxSide = loadedMax
            currentTokenLoadedMaxSide = loadedMax
            currentTokenLoadedSource = source
            currentTokenLoadedMediaArtFingerprint = mediaArtFingerprint
            val wasWaitingForNewTrack = waitingForNewTrackCover
            val wasShowingDynamicFrame = animatedCoverPlayer?.hasDisplayedVideoFrame() == true
            val nextStaticRatio = if (!loaded.isRecycled && loaded.width > 0 && loaded.height > 0) {
                loaded.width.toFloat() / loaded.height.toFloat()
            } else {
                1f
            }
            val staticRatioChanged = abs(currentStaticCoverAspectRatio - nextStaticRatio) > 0.001f
            currentStaticCoverAspectRatio = nextStaticRatio

            // 稳定播放同曲动态视频期间到达的迟到高清静图：只更新隐藏后备并继续走共有尾部刷新流光，不读回 Texture、不改容器 alpha、不中断视频。
            if (!wasWaitingForNewTrack && wasShowingDynamicFrame) {
                val previous = ownedCoverBitmap
                ownedCoverBitmap = loaded
                finishCoverCrossfade()
                coverImageView.setImageBitmap(loaded)
                refreshStaticCoverCropMatrices()
                if (previous != null && previous !== loaded && !previous.isRecycled) {
                    previous.recycle()
                }
            } else {
                // 仅在真正需要交出旧动态视频时冻结末帧并停止旧视频播放。
                val handingOffOldDynamic = wasWaitingForNewTrack && wasShowingDynamicFrame
                if (handingOffOldDynamic) {
                    val pendingArt = pendingTrackAnimatedArtwork
                    val sameUrl = pendingArt != null && animatedCoverPlayer?.isDisplayingVideoUrl(pendingArt.videoUrl) == true
                    if (!sameUrl) {
                        freezeDynamicFrameToStaticIfNeeded()
                        animatedCoverPlayer?.stopAndResetSurfaceState()
                    }
                }

                staticCoverContainer.setBackgroundColor(0xFF1C1C1E.toInt())
                val previous = ownedCoverBitmap
                ownedCoverBitmap = loaded
                if (crossfade && previous != null && previous !== loaded &&
                    !previous.isRecycled && root.isShown && coverImageView.drawable != null
                ) {
                    startCoverCrossfade(previous, loaded)
                } else {
                    finishCoverCrossfade()
                    coverImageView.setImageBitmap(loaded)
                    refreshStaticCoverCropMatrices()
                    if (previous != null && previous !== loaded && !previous.isRecycled) {
                        previous.recycle()
                    }
                }
                if (wasWaitingForNewTrack) {
                    waitingForNewTrackCover = false
                    val pendingArt = pendingTrackAnimatedArtwork
                    if (pendingArt != null && animatedCoverPlayer?.isDisplayingVideoUrl(pendingArt.videoUrl) != true) {
                        // 新视频尚未首帧时新曲静图先到：几何按可见静态图走，并继续准备新视频待首帧再切动态。
                        showingStaticWhileAwaitingVideo = true
                        applyCoverGeometryOnly(
                            targetAspectRatio = nextStaticRatio,
                            targetIsAnimated = false,
                        )
                        applyAnimatedCoverState(
                            artwork = pendingArt,
                            animatedMode = lastBindAnimatedCoverMode,
                            playbackActive = appliedPlaying,
                        )
                    } else {
                        showingStaticWhileAwaitingVideo = false
                        applyAnimatedCoverState(
                            artwork = pendingArt,
                            animatedMode = lastBindAnimatedCoverMode,
                            playbackActive = appliedPlaying,
                        )
                    }
                } else if (staticRatioChanged && currentIsAnimatedCoverSource != true) {
                    val effectiveRatio = resolveEffectiveCoverAspectRatio(false)
                    if (isCurrentContainerPortrait() && fullHeightCoverFraction > 0.999f) {
                        startPortraitGeometryTransitionOrSnap(
                            targetAspectRatio = effectiveRatio,
                            targetIsAnimated = currentIsAnimatedCoverSource,
                        )
                    } else {
                        currentCoverAspectRatio = effectiveRatio
                        root.heroCoverLayer.setCoverGeometry(effectiveRatio, currentIsAnimatedCoverSource)
                        contentRowView?.setCoverGeometry(effectiveRatio, currentIsAnimatedCoverSource)
                        if (fullHeightCoverFraction > 0.001f) {
                            applyFullHeightVisualState(fullHeightCoverFraction, requestRelayout = true)
                        }
                    }
                }
            }
        } else {
            // 已有真实封面时遇到空结果/占位/超时：保持上一张可见封面与原几何不变，绝不提前清空/回收/淡出。
            if (hasVisibleRealCover()) {
                flowBackground.update(
                    artwork = null,
                    tone = MediaFlowTone.DARK,
                    playing = appliedPlaying,
                )
                return
            }
            currentCoverMaxSide = 0
            currentTokenLoadedMaxSide = 0
            currentTokenLoadedSource = null
            currentTokenLoadedMediaArtFingerprint = null
            val staticRatioChanged = abs(currentStaticCoverAspectRatio - 1f) > 0.001f
            currentStaticCoverAspectRatio = 1f
            if (staticRatioChanged && currentIsAnimatedCoverSource != true) {
                val effectiveRatio = resolveEffectiveCoverAspectRatio(false)
                if (isCurrentContainerPortrait() && fullHeightCoverFraction > 0.999f) {
                    startPortraitGeometryTransitionOrSnap(
                        targetAspectRatio = effectiveRatio,
                        targetIsAnimated = currentIsAnimatedCoverSource,
                    )
                } else {
                    currentCoverAspectRatio = effectiveRatio
                    root.heroCoverLayer.setCoverGeometry(effectiveRatio, currentIsAnimatedCoverSource)
                    contentRowView?.setCoverGeometry(effectiveRatio, currentIsAnimatedCoverSource)
                    if (fullHeightCoverFraction > 0.001f) {
                        applyFullHeightVisualState(fullHeightCoverFraction, requestRelayout = true)
                    }
                }
            }
            clearCoverImmediately()
        }
        val keepHandoffFlowArtwork = handoffFlowArtworkToken != null &&
            handoffFlowArtworkToken == lastArtworkToken &&
            flowBackground.displayedArtwork != null
        flowBackground.update(
            artwork = if (keepHandoffFlowArtwork) null else flowArtwork,
            tone = MediaFlowTone.DARK,
            playing = appliedPlaying,
        )
        if (!released && transitionAnchor?.albumRect?.isValid == true &&
            (enterAnimator != null || exitAnimator != null || transitionProgress > 0.005f)
        ) {
            applyMorphFrame(transitionProgress, entering = !isExiting)
        }
        if (!appliedPlaying && root.isShown) {
            acquireDrawWakeLock()
        }
    }

    private fun clearCoverImmediately() {
        finishCoverCrossfade()
        coverImageView.setImageDrawable(null)
        coverImageView.alpha = 1f
        staticCoverContainer.background = null
        refreshStaticCoverCropMatrices()
        ownedCoverBitmap?.let { previous ->
            if (!previous.isRecycled) previous.recycle()
        }
        ownedCoverBitmap = null
    }

    private fun startCoverCrossfade(previous: Bitmap, next: Bitmap) {
        finishCoverCrossfade()
        coverUnderlayView.setImageBitmap(previous)
        underlayBitmap = previous
        coverImageView.setImageBitmap(next)
        coverImageView.alpha = 0f
        refreshStaticCoverCropMatrices()
        val animator = ValueAnimator.ofFloat(0f, 1f)
        animator.duration = StandbyAodPolicy.ARTWORK_CROSSFADE_MS
        animator.addUpdateListener { animation ->
            if (!released) {
                coverImageView.alpha = StandbyAodPolicy.easeOut(animation.animatedValue as Float)
            }
        }
        animator.addListener(object : AnimatorListenerAdapter() {
            private var canceled = false

            override fun onAnimationCancel(animation: Animator) {
                canceled = true
            }

            override fun onAnimationEnd(animation: Animator) {
                if (coverFadeAnimator === animation) coverFadeAnimator = null
                if (!canceled && !released) finishCoverCrossfade()
            }
        })
        coverFadeAnimator = animator
        acquireDrawWakeLock()
        animator.start()
    }

    internal fun refreshStaticCoverCropMatrices() {
        val visibleW = lastStaticCoverVisibleWidthPx.takeIf { it > 0.5f }
            ?: coverImageView.width.toFloat().takeIf { it > 0f }
            ?: return
        val visibleH = lastStaticCoverVisibleHeightPx.takeIf { it > 0.5f }
            ?: coverImageView.height.toFloat().takeIf { it > 0f }
            ?: return
        applyStaticCoverCropMatrix(coverImageView, visibleW, visibleH, lastStaticCoverCoreExpandFraction)
        applyStaticCoverCropMatrix(coverUnderlayView, visibleW, visibleH, lastStaticCoverCoreExpandFraction)
    }

    /**
     * 竖屏满铺且没有动态素材时，完整显示原图并镜像补边。其余情况下：
     * 将静态封面图片按可见核心区 `(visibleCoreWidthPx, visibleCoreHeightPx)` 居中等比裁剪，消除退场回到媒体卡片时的 `1.163x` 跳缩放：
     * - 稳态（`coreExpandFraction >= 0.999f`）、非全高模式或可见区已撑满容器时，一律切回原生 `ScaleType.CENTER_CROP`，杜绝变动态封面之前出现黑边；
     * - 仅飞行收缩段使用 `ScaleType.MATRIX`，且必须传入新 `Matrix` 实例（绝不原地修改 `imageView.imageMatrix`，避免 Android `setImageMatrix` 判定同对象相等而跳过 `configureBounds()` + `invalidate()`）。
     */
    private fun applyStaticCoverCropMatrix(
        imageView: ImageView,
        visibleCoreWidthPx: Float,
        visibleCoreHeightPx: Float,
        coreExpandFraction: Float = lastStaticCoverCoreExpandFraction,
    ) {
        val drawable = imageView.drawable
        val viewW = imageView.width.toFloat()
        val viewH = imageView.height.toFloat()
        if (imageView is StandbyStaticCoverView) {
            val fitFraction = if (portraitCoverLayout && !hasAnimatedArtwork) {
                fullHeightCoverFraction * coreExpandFraction
            } else 0f
            if (imageView.updatePortraitFit(
                    fitFraction,
                    minOf(viewW, visibleCoreWidthPx + 2f),
                    minOf(viewH, visibleCoreHeightPx + 2f),
                )
            ) return
        }
        val dw = drawable?.intrinsicWidth?.toFloat() ?: 0f
        val dh = drawable?.intrinsicHeight?.toFloat() ?: 0f
        if (fullHeightCoverFraction <= 0.001f ||
            coreExpandFraction >= 0.999f ||
            drawable == null ||
            viewW <= 0f ||
            viewH <= 0f ||
            dw <= 0f ||
            dh <= 0f ||
            (visibleCoreWidthPx >= viewW - 0.5f && visibleCoreHeightPx >= viewH - 0.5f)
        ) {
            if (imageView.scaleType != ImageView.ScaleType.CENTER_CROP) {
                imageView.scaleType = ImageView.ScaleType.CENTER_CROP
                imageView.imageMatrix = Matrix()
            }
            return
        }
        // 加 2px 冗余覆盖 `Outline.setRoundRect` 整数舍入边界，防止飞行段上下缘出现 1px 暗缝。
        val targetW = (visibleCoreWidthPx + 2f).coerceIn(1f, viewW)
        val targetH = (visibleCoreHeightPx + 2f).coerceIn(1f, viewH)
        val scale = maxOf(targetW / dw, targetH / dh)
        val tx = (viewW - dw * scale) * 0.5f
        val ty = (viewH - dh * scale) * 0.5f
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate(tx, ty)
        }
        if (imageView.scaleType != ImageView.ScaleType.MATRIX) {
            imageView.scaleType = ImageView.ScaleType.MATRIX
        }
        imageView.imageMatrix = matrix
    }

    /** 立即收束进行中的封面交叉淡变：顶层封面不透明，底层旧封面释放。 */
    private fun finishCoverCrossfade() {
        coverFadeAnimator?.let { animator ->
            coverFadeAnimator = null
            animator.cancel()
        }
        coverImageView.alpha = 1f
        if (underlayBitmap != null) {
            coverUnderlayView.setImageDrawable(null)
            underlayBitmap?.let { bitmap ->
                if (!bitmap.isRecycled) bitmap.recycle()
            }
            underlayBitmap = null
        }
    }

    private class ItemFactory(
        val itemGapPx: Int,
        val density: Float,
        val mainSp: Float,
        val backingSp: Float,
        val translationSp: Float,
        val backingTranslationSp: Float,
        val boldMainTypeface: Typeface,
        val regularSecondaryTypeface: Typeface,
        val swapTranslation: Boolean,
    )

    private fun itemFactory(
        style: AodTextStyleConfig,
        mainTypeface: Typeface?,
        secondaryTypeface: Typeface?,
    ): ItemFactory {
        val itemGapPx = (StandbyAodPolicy.LYRIC_ITEM_GAP_DP * density).roundToInt()
        val blurBleedYPx = (StandbyAodPolicy.LYRIC_BLUR_BLEED_Y_DP * density).roundToInt()
        return ItemFactory(
            itemGapPx = (itemGapPx - 2 * blurBleedYPx).coerceAtLeast(0),
            density = density,
            mainSp = StandbyAodPolicy.standbyMainTextSizeSp(style.mainTextSize),
            backingSp = StandbyAodPolicy.standbyBackingTextSizeSp(style.backingTextSize, style.mainTextSize),
            translationSp = StandbyAodPolicy.standbyTranslationTextSizeSp(style.translationTextSize),
            backingTranslationSp = StandbyAodPolicy.standbyBackingTranslationTextSizeSp(
                cardTranslationSp = style.translationTextSize,
                cardMainSp = style.mainTextSize,
                cardBackingSp = style.backingTextSize,
            ),
            boldMainTypeface = Typeface.create(mainTypeface ?: Typeface.DEFAULT, Typeface.BOLD),
            regularSecondaryTypeface = secondaryTypeface ?: Typeface.DEFAULT,
            swapTranslation = style.swapTranslation,
        )
    }

    private fun createItemView(factory: ItemFactory, prepared: StandbyPreparedLine): StandbyLyricItemView =
        StandbyLyricItemView(root.context, factory.density).apply {
            bindContent(
                prepared = prepared,
                swapTranslation = factory.swapTranslation,
                mainSizeSp = factory.mainSp,
                backingSizeSp = factory.backingSp,
                translationSizeSp = factory.translationSp,
                backingTranslationSizeSp = factory.backingTranslationSp,
                mainTypeface = factory.boldMainTypeface,
                secondaryTypeface = factory.regularSecondaryTypeface,
            )
        }

    private fun layoutParamsFor(index: Int, factory: ItemFactory) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT,
    ).apply {
        topMargin = if (index == 0) 0 else factory.itemGapPx
    }

    private fun rebuildLyricItems(
        preparedLines: List<StandbyPreparedLine>,
        style: AodTextStyleConfig,
        mainTypeface: Typeface?,
        secondaryTypeface: Typeface?,
    ) {
        blurController.clearAll(itemViews)
        itemViews.forEach { item ->
            item.cancelVisualAnimation()
            item.unbindWordSync()
        }
        itemViews.clear()
        lyricsColumn.removeAllViews()

        val factory = itemFactory(style, mainTypeface, secondaryTypeface)
        preparedLines.forEachIndexed { index, prepared ->
            val itemView = createItemView(factory, prepared)
            lyricsColumn.addView(itemView, layoutParamsFor(index, factory))
            itemViews += itemView
        }
    }

    /**
     * 前奏/间奏/下一首预告的增量插删：只移除/创建目标行，其余存活行保留原视图及其
     * 当前 alpha/scale/模糊状态；变更前记录存活行实时视觉 Y，供布局后 FLIP 补位。
     * 若被移除的是仍可见的前奏/间奏三点，则在 `lyricsViewport.exitingLayer` 派生平滑缩隐幽灵，
     * 绝不出现一帧硬切消失。
     * @return 新插入的行视图（布局完成后由 `startWave` 统一驱动圆点中心绽放）。
     */
    private fun applyIncrementalLineChanges(
        diff: StandbyLineDiff,
        preparedLines: List<StandbyPreparedLine>,
        style: AodTextStyleConfig,
        mainTypeface: Typeface?,
        secondaryTypeface: Typeface?,
    ): List<View> {
        val oldVisuals = pendingOldVisuals ?: IdentityHashMap<View, Float>().also { pendingOldVisuals = it }
        pendingScrollIndex = null
        itemViews.forEach { item ->
            if (item.height > 0 && !oldVisuals.containsKey(item)) {
                oldVisuals[item] = currentVisualTop(item)
            }
        }
        // 保持存活行的当前实时位置：只取消动画驱动，不重置位移。
        waveGeneration++
        scrollAnimator?.cancel()
        scrollAnimator = null
        val inFlightInserts = activeWaveInserts
        activeWaveInserts = emptyMap()
        finalizeWaveInserts(inFlightInserts)

        diff.removedOld.forEach { oldIndex ->
            val removed = itemViews[oldIndex]
            val visualTop = currentVisualTop(removed)
            val widthBefore = removed.width
            val heightBefore = removed.height
            val leftBefore = removed.left
            val alphaBefore = removed.alpha
            val scaleBefore = removed.scaleX
            blurController.clear(removed)
            removed.cancelVisualAnimation()
            val frozenFrame = if (removed.isInterludeRow) removed.freezeForExit() else null
            if (!removed.isInterludeRow) removed.unbindWordSync()
            lyricsColumn.removeView(removed)
            oldVisuals.remove(removed)
            pendingInsertedSpecs?.remove(removed)
            if (removed.isInterludeRow) {
                val launchGhost = frozenFrame != null &&
                    frozenFrame.groupAlpha > 4 &&
                    frozenFrame.groupScale > 0.02f &&
                    alphaBefore > 0.02f &&
                    widthBefore > 0 &&
                    heightBefore > 0 &&
                    root.isShown
                if (launchGhost) {
                    launchInterludeExitGhost(
                        removed = removed,
                        frame = requireNotNull(frozenFrame),
                        left = leftBefore,
                        visualTop = visualTop,
                        width = widthBefore,
                        height = heightBefore,
                        startAlpha = alphaBefore,
                        startScale = scaleBefore,
                    )
                }
                logInterludeDiag {
                    val skipReason = when {
                        frozenFrame == null -> "frozenFrame=null"
                        frozenFrame.groupAlpha <= 4 -> "frozenAlpha=${frozenFrame.groupAlpha}"
                        frozenFrame.groupScale <= 0.02f -> "frozenScale=${frozenFrame.groupScale}"
                        alphaBefore <= 0.02f -> "viewAlpha=$alphaBefore"
                        widthBefore <= 0 || heightBefore <= 0 -> "size=${widthBefore}x$heightBefore"
                        !root.isShown -> "rootNotShown"
                        else -> "ok"
                    }
                    "incrementalExitGhost launched=$launchGhost reason=$skipReason oldIndex=$oldIndex"
                }
            }
        }

        val factory = itemFactory(style, mainTypeface, secondaryTypeface)
        val newItems = arrayOfNulls<StandbyLyricItemView>(preparedLines.size)
        diff.kept.forEach { (oldIndex, newIndex) -> newItems[newIndex] = itemViews[oldIndex] }
        val inserted = ArrayList<View>(diff.insertedNew.size)
        diff.insertedNew.forEach { newIndex ->
            val prepared = preparedLines[newIndex]
            val item = createItemView(factory, prepared)
            if (!prepared.isInterlude || style.standbyInterludeDots) {
                item.alpha = StandbyAodPolicy.INSERT_START_ALPHA
                item.scaleX = StandbyAodPolicy.INSERT_START_SCALE
                item.scaleY = StandbyAodPolicy.INSERT_START_SCALE
                inserted += item
            }
            newItems[newIndex] = item
            lyricsColumn.addView(item, newIndex, layoutParamsFor(newIndex, factory))
            if (prepared.isInterlude) {
                logInterludeDiag { "incrementalInsert mode=incremental newIndex=$newIndex activeIndex=$appliedCurrentIndex" }
            }
        }
        itemViews.clear()
        newItems.forEach { itemViews += requireNotNull(it) }
        itemViews.forEachIndexed { index, item ->
            val lp = item.layoutParams as? LinearLayout.LayoutParams ?: return@forEachIndexed
            val margin = if (index == 0) 0 else factory.itemGapPx
            if (lp.topMargin != margin) {
                lp.topMargin = margin
                item.layoutParams = lp
            }
        }
        return inserted
    }

    private fun launchInterludeExitGhost(
        removed: StandbyLyricItemView,
        frame: InterludeDotsFrame,
        left: Int,
        visualTop: Float,
        width: Int,
        height: Int,
        startAlpha: Float,
        startScale: Float,
    ) {
        val mainView = removed.main
        val textSize = mainView.paint.textSize
        val dotColor = mainView.currentTextColor
        val horizontalGravity = mainView.gravity and Gravity.HORIZONTAL_GRAVITY_MASK
        val layoutWidth = mainView.layout?.width?.toFloat()
            ?: (mainView.width - mainView.compoundPaddingLeft - mainView.compoundPaddingRight)
                .coerceAtLeast(0).toFloat()
        val totalWidth = interludeDotsWidth(textSize)
        val centerIfPossible = horizontalGravity == Gravity.CENTER_HORIZONTAL
        val alignRight = horizontalGravity == Gravity.RIGHT || horizontalGravity == Gravity.END
        val anchor = resolveInterludeDotsAnchor(
            isAlignedRight = false,
            centerIfPossible = centerIfPossible,
            alignRight = alignRight,
        )
        val startXInLayout = resolveInterludeDotsStartX(
            totalWidth = totalWidth,
            viewWidth = layoutWidth,
            isAlignedRight = false,
            centerIfPossible = centerIfPossible,
            alignRight = alignRight,
        )
        val startX = (mainView.left + mainView.compoundPaddingLeft + startXInLayout)
            .coerceAtLeast(0f)
        val centerY = (mainView.top + mainView.extendedPaddingTop +
            (mainView.layout?.height?.div(2f) ?: (mainView.height / 2f)))
            .takeIf { mainView.height > 0 } ?: (height / 2f)
        val ghostView = StandbyExitingInterludeView(
            context = root.context,
            frame = frame,
            dotTextSize = textSize,
            dotColor = dotColor,
            dotsStartX = startX,
            dotsCenterY = centerY,
            anchor = anchor,
        ).apply {
            alpha = startAlpha
            scaleX = startScale
            scaleY = startScale
            pivotX = resolveInterludeDotsAnchorX(startX, totalWidth, anchor)
            pivotY = centerY
            translationX = left.toFloat()
            translationY = visualTop
        }
        lyricsViewport.exitingLayer.addView(
            ghostView,
            FrameLayout.LayoutParams(width, height),
        )
        val driftPx = StandbyAodPolicy.INTERLUDE_EXIT_GHOST_DRIFT_DP * density
        val total = StandbyAodPolicy.INTERLUDE_EXIT_GHOST_MS
        val animator = ValueAnimator.ofFloat(0f, total.toFloat()).apply {
            duration = total
            interpolator = LinearInterpolator()
            addUpdateListener { animation ->
                if (released) return@addUpdateListener
                val p = StandbyAodPolicy.interludeExitGhostProgress(animation.animatedValue as Float)
                ghostView.alpha = StandbyAodPolicy.lerp(startAlpha, 0f, p)
                val s = StandbyAodPolicy.lerp(startScale, StandbyAodPolicy.INTERLUDE_EXIT_GHOST_END_SCALE, p)
                ghostView.scaleX = s
                ghostView.scaleY = s
                ghostView.translationY = visualTop + driftPx * p
            }
        }
        val ghost = ExitingInterludeGhost(ghostView, animator)
        animator.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                exitingInterludeGhosts.remove(ghost)
                (ghostView.parent as? ViewGroup)?.removeView(ghostView)
            }
        })
        exitingInterludeGhosts += ghost
        acquireDrawWakeLock()
        animator.start()
    }

    private fun clearExitingInterludeGhosts() {
        val snapshot = exitingInterludeGhosts.toList()
        exitingInterludeGhosts.clear()
        snapshot.forEach { ghost ->
            ghost.animator.cancel()
            (ghost.view.parent as? ViewGroup)?.removeView(ghost.view)
        }
    }

    private fun clearPendingStructuralLayoutObserver() {
        val observer = pendingStructuralObserver
        val preDraw = pendingStructuralPreDraw
        pendingStructuralObserver = null
        pendingStructuralPreDraw = null
        if (observer != null && preDraw != null && observer.isAlive) {
            observer.removeOnPreDrawListener(preDraw)
        }
    }

    private fun requestStructuralLayout() {
        lyricsColumn.requestLayout()
        if (pendingStructuralPreDraw != null) return
        val observer = lyricsColumn.viewTreeObserver
        if (!observer.isAlive) return
        val listener = object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                if (released || !lifetime.allowsUpdates) {
                    val current = lyricsColumn.viewTreeObserver
                    if (current.isAlive) current.removeOnPreDrawListener(this)
                    if (pendingStructuralPreDraw === this) {
                        pendingStructuralPreDraw = null
                        pendingStructuralObserver = null
                    }
                    return true
                }
                if (consumePendingStructural()) {
                    val current = lyricsColumn.viewTreeObserver
                    if (current.isAlive) current.removeOnPreDrawListener(this)
                    if (pendingStructuralPreDraw === this) {
                        pendingStructuralPreDraw = null
                        pendingStructuralObserver = null
                    }
                } else {
                    lyricsColumn.requestLayout()
                }
                return true
            }
        }
        pendingStructuralObserver = observer
        pendingStructuralPreDraw = listener
        observer.addOnPreDrawListener(listener)
    }

    private fun currentVisualTop(item: View): Float =
        lyricsColumn.translationY + item.top + item.translationY

    private fun bindWordSyncForActiveLine(
        preparedLines: List<StandbyPreparedLine>,
        activeIndex: Int,
        style: AodTextStyleConfig,
        simplifyTraditional: Boolean,
        playing: Boolean,
    ) {
        val keepAlive = {
            if (!released && !isExiting && lifetime.allowsUpdates) {
                acquireDrawWakeLock()
            }
        }
        val standbyMotion = style.standbyWordSyncEffect
        val mainHasRealWords = standbyMotion && AodWordProgress.mainWords() != null
        lastWordSyncPlaying = playing
        val standbyStyle = style.copy(
            wordSyncEffect = standbyMotion,
            interludeDots = style.standbyInterludeDots,
        )
        itemViews.forEachIndexed { index, itemView ->
            itemView.setStandbyWordMotion(standbyMotion)
            // 关闭动效时和歌词卡片一样绘制原文「•••」，不绑定逐字进度或间奏动画。
            val staticDots = itemView.isInterludeRow && !style.standbyInterludeDots
            itemView.main.interludePlaceholderMode = itemView.isInterludeRow && style.standbyInterludeDots
            if (index != activeIndex || staticDots) {
                itemView.unbindWordSync(
                    allowSettleBack = standbyMotion && !staticDots && !itemView.isInterludeRow && !released && !isExiting,
                )
                return@forEachIndexed
            }
            val prepared = preparedLines.getOrNull(index)
            if (prepared == null || prepared.isNextSongPreview) {
                itemView.unbindWordSync(allowSettleBack = false)
                return@forEachIndexed
            }
            val words = AodLyricRowsApply.currentWords(
                style = standbyStyle,
                mainText = prepared.content.main,
                simplifyTraditional = simplifyTraditional,
                context = root.context,
            )
            itemView.bindWordSync(
                content = prepared.content,
                words = words,
                playing = playing,
                keepAlive = keepAlive,
                mainMotionEligible = mainHasRealWords,
                wordMotionEnabled = standbyMotion,
            )
        }
        syncHighlightHdr(style = style, activeIndex = activeIndex, playing = playing)
    }

    private fun updateItemVisuals(
        activeIndex: Int,
        style: AodTextStyleConfig,
        animate: Boolean,
        insertedViews: List<View> = emptyList(),
    ) {
        val wakeLockForBlur = {
            if (!released && !isExiting && lifetime.allowsUpdates && root.isShown) {
                acquireDrawWakeLock()
            }
        }
        val animateBlur = animate && style.standbyBlurAnimation
        val currentColumnY = lyricsColumn.translationY
        val targetColumnY = if (!appliedUntimedLyrics && lyricsViewport.height > 0) {
            val anchor = if (activeIndex >= 0) itemViews.getOrNull(activeIndex) else itemViews.firstOrNull()
            if (anchor != null && anchor.height > 0) {
                StandbyAodPolicy.computeScrollTranslationY(
                    itemTop = anchor.top,
                    itemHeight = anchor.height,
                    viewportHeight = lyricsViewport.height,
                )
            } else {
                currentColumnY
            }
        } else {
            currentColumnY
        }
        val blurRange = computeBlurWindowRange(
            activeIndex = activeIndex,
            minColumnY = minOf(currentColumnY, targetColumnY),
            maxColumnY = maxOf(currentColumnY, targetColumnY),
        )
        itemViews.forEachIndexed { index, item ->
            val distance = StandbyAodPolicy.lineDistance(index = index, currentIndex = activeIndex)
            val inBlurWindow = index in blurRange
            if (appliedUntimedLyrics) {
                if (item.isNextSongPreviewRow) {
                    val targetAlpha = StandbyAodPolicy.alphaForDistance(distance)
                    val targetScale = StandbyAodPolicy.scaleForDistance(distance)
                    val targetRadiusPx = StandbyAodPolicy.blurRadiusPx(
                        distance = distance,
                        style = style,
                        density = density,
                        isNextSongPreview = true,
                        inViewportWindow = inBlurWindow,
                    )
                    blurController.apply(
                        view = item,
                        mode = style.standbyBlurEffect,
                        targetRadiusPx = targetRadiusPx,
                        animate = false,
                        isShown = root.isShown,
                        onAnimationStartWakeLock = wakeLockForBlur,
                    )
                    item.cancelVisualAnimation()
                    item.setVisualAlpha(targetAlpha)
                    item.scaleX = targetScale
                    item.scaleY = targetScale
                } else {
                    blurController.apply(
                        view = item,
                        mode = style.standbyBlurEffect,
                        targetRadiusPx = 0,
                        animate = false,
                        isShown = root.isShown,
                        onAnimationStartWakeLock = wakeLockForBlur,
                    )
                    item.cancelVisualAnimation()
                    item.setVisualAlpha(1.0f)
                    item.scaleX = 1.0f
                    item.scaleY = 1.0f
                }
                return@forEachIndexed
            }
            val targetAlpha = StandbyAodPolicy.alphaForDistance(distance)
            val targetScale = StandbyAodPolicy.scaleForDistance(distance)
            val targetRadiusPx = StandbyAodPolicy.blurRadiusPx(
                distance = distance,
                style = style,
                density = density,
                isNextSongPreview = item.isNextSongPreviewRow,
                inViewportWindow = inBlurWindow,
            )
            blurController.apply(
                view = item,
                mode = style.standbyBlurEffect,
                targetRadiusPx = targetRadiusPx,
                animate = animateBlur,
                isShown = root.isShown,
                onAnimationStartWakeLock = wakeLockForBlur,
            )
            if (animate && root.isShown) {
                val inserting = insertedViews.any { it === item } ||
                    pendingInsertedSpecs?.containsKey(item) == true
                if (inserting) {
                    // 新插入动态行尚未布局，延后到布局完成由 `startWave` 统一以真实圆点中心和 drawWakeLock 驱动。
                    item.cancelVisualAnimation()
                    item.setVisualAlpha(StandbyAodPolicy.INSERT_START_ALPHA)
                    item.scaleX = StandbyAodPolicy.INSERT_START_SCALE
                    item.scaleY = StandbyAodPolicy.INSERT_START_SCALE
                    val specs = pendingInsertedSpecs
                        ?: IdentityHashMap<View, InsertedItemSpec>().also { pendingInsertedSpecs = it }
                    specs[item] = InsertedItemSpec(targetAlpha = targetAlpha, targetScale = targetScale)
                    if (item.isInterludeRow) {
                        logInterludeDiag { "protectInsertedSpec index=$index targetAlpha=$targetAlpha" }
                    }
                } else {
                    val scaleAtTarget = abs(item.scaleX - targetScale) < 0.001f &&
                        abs(item.scaleY - targetScale) < 0.001f
                    // 刚切入当前句且已绑定逐字进度：未唱部分本身即为 DIM_ALPHA_FACTOR(0.4)，直接将容器升至 1.0，
                    // 避免容器动画途中与逐字未唱亮度二次相乘（0.4 × 0.4 = 0.16）导致切句瞬间发暗闪一下。
                    val snapActiveWordSync = distance == 0 && item.main.hasWordSync && scaleAtTarget
                    val alreadyAtTarget = abs(item.alpha - targetAlpha) < 0.001f && scaleAtTarget
                    if (alreadyAtTarget || snapActiveWordSync) {
                        if (item.animatingVisual || !alreadyAtTarget) {
                            item.cancelVisualAnimation()
                            item.setVisualAlpha(targetAlpha)
                            item.scaleX = targetScale
                            item.scaleY = targetScale
                        } else {
                            item.syncSecondaryRowAlpha(targetAlpha)
                        }
                    } else {
                        item.cancelVisualAnimation()
                        item.animatingVisual = true
                        visualAnimatorStartsForTest++
                        item.animate()
                            .alpha(targetAlpha)
                            .scaleX(targetScale)
                            .scaleY(targetScale)
                            .setDuration(StandbyAodPolicy.VISUAL_TRANSITION_DURATION_MS)
                            .setInterpolator(SCROLL_INTERPOLATOR)
                            .setUpdateListener { item.syncSecondaryRowAlpha(item.alpha) }
                            .withEndAction {
                                item.animatingVisual = false
                                item.animate().setUpdateListener(null)
                                item.syncSecondaryRowAlpha(item.alpha)
                            }
                            .start()
                    }
                }
            } else {
                item.cancelVisualAnimation()
                item.setVisualAlpha(targetAlpha)
                item.scaleX = targetScale
                item.scaleY = targetScale
            }
        }
        if (!appliedUntimedLyrics) {
            lastAppliedBlurRange = blurRange
            lastAppliedBlurActiveIndex = activeIndex
            lastAppliedBlurMode = style.standbyBlurEffect
        }
    }

    private fun computeBlurWindowRange(
        activeIndex: Int,
        minColumnY: Float,
        maxColumnY: Float,
    ): IntRange {
        val count = itemViews.size
        if (count == 0) return IntRange.EMPTY
        return StandbyAodPolicy.resolveVisibleBlurRange(
            itemCount = count,
            viewportHeight = lyricsViewport.height,
            minColumnY = minColumnY,
            maxColumnY = maxColumnY,
            bleedYPx = blurBleedYPx,
            prefetchPx = blurPrefetchYPx,
            itemTopAt = { itemViews[it].top },
            itemBottomAt = { itemViews[it].bottom },
        ) ?: StandbyAodPolicy.fallbackBlurRange(count, activeIndex)
    }

    private fun refreshBlurWindow(
        animate: Boolean,
        minColumnY: Float = lyricsColumn.translationY,
        maxColumnY: Float = lyricsColumn.translationY,
        force: Boolean = false,
    ) {
        val style = appliedStyle ?: return
        if (released || isExiting || minimalModeActive || timedReviewActive || appliedUntimedLyrics) return
        if (AppleLyricsBlurPolicy.normalizeMode(style.standbyBlurEffect) == AppleLyricsBlurPolicy.OFF) {
            if (lastAppliedBlurMode != AppleLyricsBlurPolicy.OFF) {
                blurController.clearAll(itemViews)
                lastAppliedBlurRange = IntRange.EMPTY
                lastAppliedBlurMode = AppleLyricsBlurPolicy.OFF
                lastAppliedBlurActiveIndex = appliedCurrentIndex
            }
            return
        }
        val range = computeBlurWindowRange(
            activeIndex = appliedCurrentIndex,
            minColumnY = minColumnY,
            maxColumnY = maxColumnY,
        )
        if (!force &&
            range == lastAppliedBlurRange &&
            appliedCurrentIndex == lastAppliedBlurActiveIndex &&
            style.standbyBlurEffect == lastAppliedBlurMode
        ) {
            return
        }
        val prevRange = lastAppliedBlurRange
        val modeChanged = style.standbyBlurEffect != lastAppliedBlurMode
        val activeChanged = appliedCurrentIndex != lastAppliedBlurActiveIndex
        val wakeLockForBlur = {
            if (!released && !isExiting && lifetime.allowsUpdates && root.isShown) {
                acquireDrawWakeLock()
            }
        }
        val animateBlur = animate && style.standbyBlurAnimation
        // 仅更新新旧范围并集（模式/当前句变更时覆盖可见范围），避免长歌词逐次全表扫描。
        val updateStart: Int
        val updateEnd: Int
        if (modeChanged || activeChanged || prevRange.isEmpty() || range.isEmpty()) {
            updateStart = 0
            updateEnd = itemViews.lastIndex
        } else {
            updateStart = minOf(prevRange.first, range.first).coerceAtLeast(0)
            updateEnd = maxOf(prevRange.last, range.last).coerceAtMost(itemViews.lastIndex)
        }
        for (index in updateStart..updateEnd) {
            val item = itemViews[index]
            val distance = StandbyAodPolicy.lineDistance(index = index, currentIndex = appliedCurrentIndex)
            val inWindow = index in range
            val targetRadiusPx = StandbyAodPolicy.blurRadiusPx(
                distance = distance,
                style = style,
                density = density,
                isNextSongPreview = item.isNextSongPreviewRow,
                inViewportWindow = inWindow,
            )
            blurController.apply(
                view = item,
                mode = style.standbyBlurEffect,
                targetRadiusPx = targetRadiusPx,
                animate = animateBlur && inWindow,
                isShown = root.isShown,
                onAnimationStartWakeLock = wakeLockForBlur,
            )
        }
        lastAppliedBlurRange = range
        lastAppliedBlurActiveIndex = appliedCurrentIndex
        lastAppliedBlurMode = style.standbyBlurEffect
    }

    private fun setLyricsTranslationY(translationY: Float) {
        lyricsColumn.translationY = translationY
        lyricsViewport.updateTopFadeForTranslation(translationY)
    }

    private fun computeUntimedMinScrollY(): Float {
        val viewportHeight = lyricsViewport.height
        val contentHeight = lyricsColumn.height
        if (viewportHeight <= 0 || contentHeight <= viewportHeight) return 0f
        return (viewportHeight - contentHeight).toFloat().coerceAtMost(0f)
    }

    private fun clampUntimedScrollY(): Float {
        val viewportHeight = lyricsViewport.height
        val contentHeight = lyricsColumn.height
        if (viewportHeight <= 0 || contentHeight <= 0) {
            return untimedLyricsScrollY.coerceAtMost(0f)
        }
        val minScrollY = computeUntimedMinScrollY()
        return untimedLyricsScrollY.coerceIn(minScrollY, 0f)
    }

    private fun applyUntimedScrollTranslation() {
        if (!appliedUntimedLyrics) return
        val clamped = clampUntimedScrollY()
        untimedLyricsScrollY = clamped
        setLyricsTranslationY(clamped)
    }

    private fun isTopOverlayBlocking(): Boolean =
        currentNotificationFrame.active || currentChargingFrame.active

    private fun isManualTimedInteractionAllowed(): Boolean =
        !released && !isExiting && root.manualTouchExitEnabled &&
            !appliedUntimedLyrics && !minimalModeActive && !isTopOverlayBlocking()

    private fun canStartLyricsScroll(x: Float, y: Float): Boolean {
        if (released || isExiting || !root.manualTouchExitEnabled || minimalModeActive) return false
        if (isTopOverlayBlocking()) return false
        if (lyricsViewport.visibility != View.VISIBLE || lyricsViewport.height <= 0) return false
        val rect = viewRectInContainer(lyricsViewport, root) ?: return false
        if (x < rect.left || x > rect.right || y < rect.top || y > rect.bottom) return false
        return if (appliedUntimedLyrics) {
            computeUntimedMinScrollY() < -0.5f
        } else {
            val (minY, maxY) = computeTimedScrollRange()
            maxY - minY >= 0.5f
        }
    }

    private fun computeTimedScrollRange(): Pair<Float, Float> {
        val viewportHeight = lyricsViewport.height
        val first = itemViews.firstOrNull()
        val last = itemViews.lastOrNull()
        if (viewportHeight <= 0 || first == null || last == null || last.height <= 0) return 0f to 0f
        val maxScrollY = StandbyAodPolicy.computeScrollTranslationY(
            itemTop = first.top,
            itemHeight = first.height,
            viewportHeight = viewportHeight,
        )
        val minScrollY = StandbyAodPolicy.computeScrollTranslationY(
            itemTop = last.top,
            itemHeight = last.height,
            viewportHeight = viewportHeight,
        ).coerceAtMost(maxScrollY)
        return minScrollY to maxScrollY
    }

    private fun applyTimedReviewVisuals() {
        val style = appliedStyle ?: return
        lastAppliedBlurRange = IntRange.EMPTY
        lastAppliedBlurActiveIndex = Int.MIN_VALUE
        val wakeLockForBlur = {
            if (!released && !isExiting && lifetime.allowsUpdates && root.isShown) {
                acquireDrawWakeLock()
            }
        }
        itemViews.forEach { item ->
            blurController.apply(
                view = item,
                mode = style.standbyBlurEffect,
                targetRadiusPx = 0,
                animate = false,
                isShown = root.isShown,
                onAnimationStartWakeLock = wakeLockForBlur,
            )
            item.cancelVisualAnimation()
            item.setVisualAlpha(if (item.isNextSongPreviewRow) StandbyAodPolicy.alphaForDistance(1) else 1.0f)
            item.scaleX = 1.0f
            item.scaleY = 1.0f
        }
    }

    private fun stopLyricsFling() {
        lyricsFlingRunning = false
        lyricsViewport.removeCallbacks(lyricsFlingFrameRunnable)
        lyricsOverScroller.abortAnimation()
    }

    private fun computeActiveScrollRange(): Pair<Float, Float> =
        if (appliedUntimedLyrics) computeUntimedMinScrollY() to 0f else computeTimedScrollRange()

    private fun currentActiveScrollY(): Float =
        if (appliedUntimedLyrics) untimedLyricsScrollY else timedReviewScrollY

    private fun setActiveScrollY(y: Float) {
        if (appliedUntimedLyrics) {
            untimedLyricsScrollY = y
        } else {
            timedReviewScrollY = y
        }
        setLyricsTranslationY(y)
    }

    private fun scheduleTimedReviewAutoExitIfActive() {
        if (!timedReviewActive || lyricsFlingRunning) return
        mainHandler.removeCallbacks(timedReviewExitRunnable)
        mainHandler.postDelayed(timedReviewExitRunnable, TIMED_REVIEW_AUTO_EXIT_MS)
    }

    private fun applyRubberBandDrag(
        current: Float,
        delta: Float,
        min: Float,
        max: Float,
    ): Float {
        val maxOverscroll = LYRICS_MAX_OVERSCROLL_DP * density
        val raw = current + delta
        val next = when {
            raw in min..max -> raw
            delta > 0f && current >= max -> current + delta * LYRICS_OVERSCROLL_DAMPING
            delta > 0f -> max + (raw - max) * LYRICS_OVERSCROLL_DAMPING
            delta < 0f && current <= min -> current + delta * LYRICS_OVERSCROLL_DAMPING
            else -> min + (raw - min) * LYRICS_OVERSCROLL_DAMPING
        }
        return next.coerceIn(min - maxOverscroll, max + maxOverscroll)
    }

    private fun handleLyricsScrollDrag(deltaY: Float) {
        if (minimalModeActive || isTopOverlayBlocking() || !root.manualTouchExitEnabled) return
        stopLyricsFling()
        if (appliedUntimedLyrics) {
            val (minY, maxY) = computeActiveScrollRange()
            val next = applyRubberBandDrag(untimedLyricsScrollY, deltaY, minY, maxY)
            if (abs(next - untimedLyricsScrollY) < 0.01f) return
            setActiveScrollY(next)
            return
        }
        mainHandler.removeCallbacks(timedReviewExitRunnable)
        if (!timedReviewActive) {
            timedReviewActive = true
            waveGeneration++
            scrollAnimator?.cancel()
            scrollAnimator = null
            val previousInserts = activeWaveInserts
            activeWaveInserts = emptyMap()
            finalizeWaveInserts(previousInserts)
            resetItemTranslations()
            flowBackground.setScrollFrozen(false)
            timedReviewScrollY = lyricsColumn.translationY
            applyTimedReviewVisuals()
        }
        val (minY, maxY) = computeActiveScrollRange()
        val next = applyRubberBandDrag(timedReviewScrollY, deltaY, minY, maxY)
        setActiveScrollY(next)
    }

    private fun handleLyricsScrollRelease(velocityY: Float) {
        stopLyricsFling()
        mainHandler.removeCallbacks(timedReviewExitRunnable)
        if (released || isExiting || minimalModeActive || isTopOverlayBlocking() || !root.manualTouchExitEnabled) {
            return
        }
        if (!appliedUntimedLyrics && !timedReviewActive) return
        val (minY, maxY) = computeActiveScrollRange()
        val minI = minY.roundToInt()
        val maxI = maxY.roundToInt()
        val startY = currentActiveScrollY().roundToInt()
        val started = when {
            startY < minI || startY > maxI -> {
                lyricsOverScroller.springBack(0, startY, 0, 0, minI, maxI)
            }
            abs(velocityY) >= minimumFlingVelocityPx -> {
                val overY = (LYRICS_FLING_OVER_SCROLL_DP * density).roundToInt()
                lyricsOverScroller.fling(
                    0,
                    startY,
                    0,
                    velocityY.roundToInt(),
                    0,
                    0,
                    minI,
                    maxI,
                    0,
                    overY,
                )
                !lyricsOverScroller.isFinished
            }
            else -> false
        }
        if (started) {
            lyricsFlingRunning = true
            lyricsViewport.postOnAnimation(lyricsFlingFrameRunnable)
        } else {
            scheduleTimedReviewAutoExitIfActive()
        }
    }

    private fun cancelTimedLyricsReview() {
        stopLyricsFling()
        mainHandler.removeCallbacks(timedReviewExitRunnable)
        timedReviewActive = false
    }

    private fun clearPendingSeekGuard() {
        pendingSeekFromIndex = -1
        pendingSeekTargetIndex = -1
        pendingSeekFromKey = null
        pendingSeekTargetKey = null
        pendingSeekUntilUptimeMs = 0L
    }

    private fun exitTimedLyricsReview(animate: Boolean) {
        mainHandler.removeCallbacks(timedReviewExitRunnable)
        if (!timedReviewActive) return
        timedReviewActive = false
        if (released || isExiting || minimalModeActive || appliedUntimedLyrics) return
        val style = appliedStyle
        if (style != null) {
            updateItemVisuals(
                activeIndex = appliedCurrentIndex,
                style = style,
                animate = animate && root.isShown,
            )
        }
        scrollToActiveLine(activeIndex = appliedCurrentIndex, animate = animate && root.isShown)
    }

    private fun handleTimedLyricLineTap(x: Float, y: Float): Boolean {
        if (!isManualTimedInteractionAllowed()) return false
        if (lyricsViewport.visibility != View.VISIBLE || lyricsViewport.height <= 0) return false
        val viewportRect = viewRectInContainer(lyricsViewport, root) ?: return false
        if (x < viewportRect.left || x > viewportRect.right || y < viewportRect.top || y > viewportRect.bottom) {
            return false
        }
        var hitIndex = -1
        for (i in itemViews.indices) {
            val item = itemViews[i]
            if (item.visibility != View.VISIBLE || item.height <= 0) continue
            val rect = viewRectInContainer(item, root) ?: continue
            if (x >= rect.left && x <= rect.right && y >= rect.top && y <= rect.bottom) {
                hitIndex = i
                break
            }
        }
        if (hitIndex < 0) return false
        val prepared = appliedPreparedLines.getOrNull(hitIndex) ?: return false
        if (prepared.isInterlude || prepared.isNextSongPreview) return false
        val sourceLine = prepared.sourceLine ?: return false
        if (sourceLine.metadata?.getBoolean(SongPreprocessor.KEY_TITLE_LINE) == true) return false
        if (sourceLine.begin < 0L) return false
        mainHandler.removeCallbacks(timedReviewExitRunnable)
        timedReviewActive = false
        val previousIndex = appliedCurrentIndex
        if (previousIndex != hitIndex) {
            pendingSeekFromIndex = previousIndex
            pendingSeekTargetIndex = hitIndex
            pendingSeekFromKey = appliedPreparedLines.getOrNull(previousIndex)?.let(::seekLineKeyOf)
            pendingSeekTargetKey = seekLineKeyOf(prepared)
            pendingSeekUntilUptimeMs = SystemClock.uptimeMillis() + SEEK_OPTIMISTIC_GUARD_MS
        } else {
            clearPendingSeekGuard()
        }
        appliedCurrentIndex = hitIndex
        appliedStyle?.let { style ->
            updateItemVisuals(activeIndex = hitIndex, style = style, animate = root.isShown)
        }
        scrollToActiveLine(activeIndex = hitIndex, animate = root.isShown)
        onSeekRequestedCallback?.invoke(sourceLine.begin)
        root.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        return true
    }

    private fun isPointInTrackInfoArea(x: Float, y: Float): Boolean {
        if (released || isExiting || !root.manualTouchExitEnabled || isTopOverlayBlocking()) return false
        if (minimalModeActive) {
            val row = minimalTrackRow?.takeIf { it.visibility == View.VISIBLE && it.width > 0 && it.height > 0 }
                ?: return false
            val rect = viewRectInContainer(row, root) ?: return false
            return x >= rect.left && x <= rect.right && y >= rect.top && y <= rect.bottom
        }
        // 排除右侧时钟区域防止误触
        for (clock in listOf(clockTimeView, clockExtraView)) {
            if (clock.visibility == View.VISIBLE && clock.width > 0 && clock.height > 0) {
                val r = viewRectInContainer(clock, root)
                if (r != null && x >= r.left && x <= r.right && y >= r.top && y <= r.bottom) {
                    return false
                }
            }
        }
        var hit = false
        for (v in listOf(titleView, artistView)) {
            if (v.visibility == View.VISIBLE && v.width > 0 && v.height > 0) {
                val r = viewRectInContainer(v, root)
                if (r != null && x >= r.left && x <= r.right && y >= r.top && y <= r.bottom) {
                    hit = true
                    break
                }
            }
        }
        return hit
    }

    private fun setTrackSwipeOffsetX(offsetX: Float) {
        trackSwipeOffsetX = offsetX
        val tx = songShiftX + offsetX
        titleView.translationX = tx
        artistView.translationX = tx
        minimalTrackRow?.translationX = tx
    }

    private fun resetTrackSwipeOffsetImmediate() {
        trackSwipeReboundAnimator?.cancel()
        trackSwipeReboundAnimator = null
        setTrackSwipeOffsetX(0f)
    }

    private fun applyTrackSwipeOffset(rawDx: Float) {
        if (isTopOverlayBlocking() || !root.manualTouchExitEnabled) return
        trackSwipeReboundAnimator?.cancel()
        trackSwipeReboundAnimator = null
        val maxDragPx = TRACK_SWIPE_MAX_DRAG_DP * density
        val damped = (rawDx * TRACK_SWIPE_DAMPING).coerceIn(-maxDragPx, maxDragPx)
        setTrackSwipeOffsetX(damped)
    }

    private fun handleTrackSwipeRelease(rawDx: Float) {
        val thresholdPx = TRACK_SWIPE_THRESHOLD_DP * density
        if (!isTopOverlayBlocking() && root.manualTouchExitEnabled) {
            if (rawDx < -thresholdPx) {
                onSkipToNextRequestedCallback?.invoke()
                root.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            } else if (rawDx > thresholdPx) {
                onSkipToPreviousRequestedCallback?.invoke()
                root.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
        }
        animateTrackSwipeRebound()
    }

    private fun animateTrackSwipeRebound() {
        trackSwipeReboundAnimator?.cancel()
        val start = trackSwipeOffsetX
        if (abs(start) < 0.5f) {
            setTrackSwipeOffsetX(0f)
            return
        }
        val anim = ValueAnimator.ofFloat(start, 0f).apply {
            duration = TRACK_SWIPE_REBOUND_MS
            interpolator = SCROLL_INTERPOLATOR
            addUpdateListener { setTrackSwipeOffsetX(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (trackSwipeReboundAnimator === animation) trackSwipeReboundAnimator = null
                }
            })
        }
        trackSwipeReboundAnimator = anim
        anim.start()
    }

    private fun applyTrackPressScale(scale: Float) {
        currentTrackPressScale = scale
        if (minimalModeActive) {
            minimalTrackRow?.let { row ->
                row.pivotX = row.width / 2f
                row.pivotY = row.height / 2f
                row.scaleX = scale
                row.scaleY = scale
            }
            return
        }
        val visibleViews = listOf(titleView, artistView).filter {
            it.visibility == View.VISIBLE && it.width > 0 && it.height > 0
        }
        if (visibleViews.isEmpty()) return
        val origins = visibleViews.mapNotNull { view ->
            layoutOriginInAncestor(view, rightPanel)?.let { origin -> view to origin }
        }
        if (origins.isEmpty()) return
        val minL = origins.minOf { (_, o) -> o.first }
        val minT = origins.minOf { (_, o) -> o.second }
        val maxR = origins.maxOf { (v, o) -> o.first + v.width }
        val maxB = origins.maxOf { (v, o) -> o.second + v.height }
        val cx = (minL + maxR) / 2f
        val cy = (minT + maxB) / 2f
        origins.forEach { (v, o) ->
            v.pivotX = cx - o.first
            v.pivotY = cy - o.second
            v.scaleX = scale
            v.scaleY = scale
        }
    }

    private fun resetTrackPressScaleImmediate() {
        trackPressScaleAnimator?.cancel()
        trackPressScaleAnimator = null
        currentTrackPressScale = 1f
        titleView.scaleX = 1f
        titleView.scaleY = 1f
        artistView.scaleX = 1f
        artistView.scaleY = 1f
        minimalTrackRow?.scaleX = 1f
        minimalTrackRow?.scaleY = 1f
    }

    private fun animateTrackPressScale(
        target: Float,
        durationMs: Long,
        interpolator: android.animation.TimeInterpolator,
        onCompleted: (() -> Unit)? = null,
    ) {
        trackPressScaleAnimator?.cancel()
        val anim = ValueAnimator.ofFloat(currentTrackPressScale, target).apply {
            duration = durationMs
            this.interpolator = interpolator
            addUpdateListener { applyTrackPressScale(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                private var canceled = false
                override fun onAnimationCancel(animation: Animator) {
                    canceled = true
                }
                override fun onAnimationEnd(animation: Animator) {
                    if (trackPressScaleAnimator === animation) trackPressScaleAnimator = null
                    if (!canceled && !released && !isExiting) onCompleted?.invoke()
                }
            })
        }
        trackPressScaleAnimator = anim
        anim.start()
    }

    private fun handleTrackPressDown() {
        if (isTopOverlayBlocking() || !root.manualTouchExitEnabled) return
        animateTrackPressScale(
            target = TRACK_PRESS_DOWN_SCALE,
            durationMs = TRACK_PRESS_DOWN_DURATION_MS,
            interpolator = DecelerateInterpolator(1.6f),
        )
    }

    private fun handleTrackPressRelease() {
        if (abs(currentTrackPressScale - 1f) < 0.001f && trackPressScaleAnimator == null) return
        animateTrackPressScale(
            target = 1f,
            durationMs = TRACK_PRESS_RELEASE_DURATION_MS,
            interpolator = OvershootInterpolator(1.06f),
        )
    }

    private fun handleTrackDoubleTap() {
        if (isTopOverlayBlocking() || !root.manualTouchExitEnabled) return
        onTogglePlayPauseRequestedCallback?.invoke()
        root.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        // 双击播放/暂停无论点击多快都播完一次完整的缩小 → 弹性复原脉冲。
        animateTrackPressScale(
            target = TRACK_DOUBLE_TAP_PULSE_SCALE,
            durationMs = TRACK_DOUBLE_TAP_DOWN_DURATION_MS,
            interpolator = DecelerateInterpolator(1.5f),
            onCompleted = {
                animateTrackPressScale(
                    target = 1f,
                    durationMs = TRACK_PRESS_RELEASE_DURATION_MS,
                    interpolator = OvershootInterpolator(1.08f),
                )
            },
        )
    }

    private fun resetItemTranslations() {
        itemViews.forEach { it.translationY = 0f }
    }

    private fun finalizeWaveInserts(inserts: Map<View, InsertedItemSpec>?) {
        if (inserts.isNullOrEmpty()) return
        inserts.forEach { (view, spec) ->
            (view as? StandbyLyricItemView)?.cancelVisualAnimation()
            (view as? StandbyLyricItemView)?.setVisualAlpha(spec.targetAlpha) ?: run {
                view.alpha = spec.targetAlpha
            }
            view.scaleX = spec.targetScale
            view.scaleY = spec.targetScale
        }
    }

    /**
     * 取消并使在途波浪滚动与旧方向待消费结构 FLIP 快照失效，防止旋转重排时
     * 旧动画回调或旧坐标系残差覆盖目标方向阅读锚点。
     */
    private fun invalidateActiveWaveForOrientationRelayout() {
        waveGeneration++
        scrollAnimator?.cancel()
        scrollAnimator = null
        val inFlightInserts = activeWaveInserts
        activeWaveInserts = emptyMap()
        finalizeWaveInserts(inFlightInserts)
        val pendingInserts = pendingInsertedSpecs
        pendingOldVisuals = null
        pendingInsertedSpecs = null
        pendingScrollIndex = null
        clearPendingStructuralLayoutObserver()
        finalizeWaveInserts(pendingInserts)
        resetItemTranslations()
        flowBackground.setScrollFrozen(false)
    }

    /**
     * 目标方向完成测量布局后，按最新 `appliedCurrentIndex`、新行位置与新视口高度
     * 复用 `StandbyAodPolicy.computeScrollTranslationY` 精确落位至阅读锚点。
     */
    private fun reanchorLyricsForCurrentLayout() {
        if (released || !lifetime.allowsUpdates) return
        if (itemViews.isEmpty()) {
            resetItemTranslations()
            setLyricsTranslationY(0f)
            return
        }
        if (!hasInitializedFocus) return
        val targetIndex = appliedCurrentIndex
        val targetItem = if (targetIndex >= 0) {
            itemViews.getOrNull(targetIndex)
        } else {
            itemViews.firstOrNull()
        }
        if (targetItem == null) {
            resetItemTranslations()
            setLyricsTranslationY(0f)
            return
        }
        if (minimalModeActive || timedReviewActive) return
        if (appliedUntimedLyrics) {
            resetItemTranslations()
            applyUntimedScrollTranslation()
            return
        }
        val viewportHeight = lyricsViewport.height
        if (viewportHeight <= 0 || targetItem.height <= 0) {
            pendingScrollIndex = targetIndex
            lyricsColumn.requestLayout()
            return
        }
        val targetY = StandbyAodPolicy.computeScrollTranslationY(
            itemTop = targetItem.top,
            itemHeight = targetItem.height,
            viewportHeight = viewportHeight,
        )
        resetItemTranslations()
        setLyricsTranslationY(targetY)
        refreshBlurWindow(animate = false, minColumnY = targetY, maxColumnY = targetY)
    }

    private fun scrollToActiveLine(activeIndex: Int, animate: Boolean) {
        startWave(activeIndex = activeIndex, oldVisuals = null, insertedSpecs = null, animate = animate)
    }

    /**
     * 统一波浪滚动：单个 [ValueAnimator] 驱动 [lyricsColumn] 与各行错峰位移，以及新插入动态行的
     * 圆点中心淡入绽放。每行实时视觉 Y = `列平移 + top + 行平移`；起点取当前实时视觉位置（打断时无缝继承，
     * 增量插删时存活行取变更前记录的视觉位置，新插入曲中间奏取前句与后句空隙中点避免叠字）。
     */
    private fun startWave(
        activeIndex: Int,
        oldVisuals: Map<View, Float>?,
        insertedSpecs: Map<View, InsertedItemSpec>?,
        animate: Boolean,
    ) {
        if (appliedUntimedLyrics) {
            waveGeneration++
            scrollAnimator?.cancel()
            scrollAnimator = null
            val previousInserts = activeWaveInserts
            activeWaveInserts = emptyMap()
            finalizeWaveInserts(previousInserts)
            resetItemTranslations()
            applyUntimedScrollTranslation()
            return
        }
        val targetItem = if (activeIndex >= 0) {
            itemViews.getOrNull(activeIndex)
        } else {
            itemViews.firstOrNull()
        }
        if (targetItem == null) {
            waveGeneration++
            scrollAnimator?.cancel()
            scrollAnimator = null
            val previousInserts = activeWaveInserts
            activeWaveInserts = emptyMap()
            finalizeWaveInserts(previousInserts)
            resetItemTranslations()
            setLyricsTranslationY(0f)
            return
        }
        if (minimalModeActive || timedReviewActive) return
        val viewportHeight = lyricsViewport.height
        if (viewportHeight <= 0 || targetItem.height <= 0) {
            pendingScrollIndex = activeIndex
            lyricsColumn.requestLayout()
            return
        }
        val targetY = StandbyAodPolicy.computeScrollTranslationY(
            itemTop = targetItem.top,
            itemHeight = targetItem.height,
            viewportHeight = viewportHeight,
        )
        val startColumnY = lyricsColumn.translationY
        val items = itemViews.toList()
        val count = items.size
        val startVisual = FloatArray(count)
        val endVisual = FloatArray(count)
        items.forEachIndexed { index, item ->
            endVisual[index] = targetY + item.top
            startVisual[index] = if (oldVisuals != null) {
                val surviving = oldVisuals[item]
                if (surviving != null) {
                    surviving
                } else {
                    val prevBottom = if (index > 0) {
                        val prev = items[index - 1]
                        oldVisuals[prev]?.plus(prev.height)
                    } else {
                        null
                    }
                    val nextTop = if (index + 1 < count) oldVisuals[items[index + 1]] else null
                    val raw = StandbyAodPolicy.computeInsertedStartVisualY(
                        itemHeight = item.height,
                        startColumnY = startColumnY,
                        itemTop = item.top,
                        prevBottomVisual = prevBottom,
                        nextTopVisual = nextTop,
                    )
                    if (prevBottom != null) maxOf(prevBottom, raw) else raw
                }
            } else {
                startColumnY + item.top + item.translationY
            }
        }
        val activeInserts = insertedSpecs
            ?.filterKeys { view -> items.any { it === view } }
            .orEmpty()
        val moves = abs(startColumnY - targetY) >= 0.5f ||
            (0 until count).any { abs(startVisual[it] - endVisual[it]) >= 0.5f }
        if (!animate || appliedStyle?.standbyLyricScroll == false || !root.isShown || (!moves && activeInserts.isEmpty())) {
            waveGeneration++
            scrollAnimator?.cancel()
            scrollAnimator = null
            val previousInserts = activeWaveInserts
            activeWaveInserts = emptyMap()
            finalizeWaveInserts(previousInserts)
            resetItemTranslations()
            setLyricsTranslationY(targetY)
            finalizeWaveInserts(activeInserts)
            refreshBlurWindow(animate = false, minColumnY = targetY, maxColumnY = targetY)
            return
        }
        // 波浪滚动前把起点与终点的视口并集都提前挂上模糊，避免新进视口行在动画中段闪清晰。
        refreshBlurWindow(
            animate = false,
            minColumnY = minOf(startColumnY, targetY),
            maxColumnY = maxOf(startColumnY, targetY),
        )
        val activeRef = activeIndex.coerceIn(0, count - 1)
        val insertedAtTopPushingDown = activeIndex == 0 &&
            count > 1 &&
            activeInserts.containsKey(items[0]) &&
            endVisual[1] > startVisual[1] + 0.5f
        val scrollingDown = if (insertedAtTopPushingDown) {
            false
        } else {
            StandbyAodPolicy.isScrollingDown(startVisual[activeRef], endVisual[activeRef])
        }
        val orders = IntArray(count) { idx ->
            if (insertedAtTopPushingDown) {
                // 前奏插在顶部：先让首句无延迟向下让出空间，后续行依次错峰跟进。
                if (idx == 0) 0 else (idx - 1).coerceAtMost(StandbyAodPolicy.WAVE_WINDOW_AFTER)
            } else {
                StandbyAodPolicy.waveStaggerOrder(idx, activeIndex, scrollingDown)
            }
        }
        // 仅记录错峰序号非 0 或存在 FLIP/打断残差的活动行下标，屏幕外行每帧零触碰。
        val activeWaveIndicesList = ArrayList<Int>(count)
        for (index in 0 until count) {
            val hasResidual = abs(startVisual[index] - (startColumnY + items[index].top)) >= 0.01f
            if (orders[index] != 0 || hasResidual) {
                activeWaveIndicesList.add(index)
            } else if (items[index].translationY != 0f) {
                items[index].translationY = 0f
            }
        }
        val activeWaveIndices = activeWaveIndicesList.toIntArray()
        val waveTotal = if (moves) StandbyAodPolicy.waveTotalDurationMs(orders.maxOrNull() ?: 0) else 0L
        val insertTotal = if (activeInserts.isNotEmpty()) StandbyAodPolicy.INSERT_TOTAL_DURATION_MS else 0L
        val total = maxOf(waveTotal, insertTotal)

        fun applyFrame(elapsed: Float) {
            if (moves) {
                val columnY = StandbyAodPolicy.waveInterpolate(startColumnY, targetY, elapsed, order = 0)
                setLyricsTranslationY(columnY)
                for (index in activeWaveIndices) {
                    val item = items[index]
                    val visual = StandbyAodPolicy.waveInterpolate(
                        startVisual[index],
                        endVisual[index],
                        elapsed,
                        orders[index],
                    )
                    item.translationY = visual - columnY - item.top
                }
            }
            activeInserts.forEach { (view, spec) ->
                val a = StandbyAodPolicy.insertAlpha(elapsed, spec.targetAlpha)
                (view as? StandbyLyricItemView)?.setVisualAlpha(a) ?: run {
                    view.alpha = a
                }
                val s = StandbyAodPolicy.insertScale(elapsed, spec.targetScale)
                view.scaleX = s
                view.scaleY = s
            }
        }

        val myGeneration = ++waveGeneration
        scrollAnimator?.cancel()
        scrollAnimator = null
        val previousInserts = activeWaveInserts
        activeWaveInserts = activeInserts
        finalizeWaveInserts(previousInserts.filterKeys { it !in activeInserts })
        applyFrame(0f)
        val blurRows = blurController.activeAnimationCount
        val animatedRows = activeWaveIndices.size + activeInserts.size
        var frames = 0
        val startUptimeMs = SystemClock.uptimeMillis()
        var lastFrameUptimeMs = startUptimeMs
        var maxGapMs = 0L
        val animator = ValueAnimator.ofFloat(0f, total.toFloat())
        animator.duration = total
        animator.interpolator = LinearInterpolator()
        animator.addUpdateListener { animation ->
            if (!released && lifetime.allowsUpdates && waveGeneration == myGeneration && scrollAnimator === animation) {
                if (BuildConfig.DEBUG) {
                    val now = SystemClock.uptimeMillis()
                    frames++
                    if (lastFrameUptimeMs > 0L) {
                        val gap = now - lastFrameUptimeMs
                        if (gap > maxGapMs) maxGapMs = gap
                    }
                    lastFrameUptimeMs = now
                }
                applyFrame(animation.animatedValue as Float)
            }
        }
        animator.addListener(object : AnimatorListenerAdapter() {
            private var canceled = false

            override fun onAnimationStart(animation: Animator) {
                if (!released && !isExiting && lifetime.allowsUpdates && root.isShown) {
                    acquireDrawWakeLock()
                }
            }

            override fun onAnimationCancel(animation: Animator) {
                canceled = true
            }

            override fun onAnimationEnd(animation: Animator) {
                if (scrollAnimator === animation) {
                    scrollAnimator = null
                }
                if (BuildConfig.DEBUG) {
                    val elapsed = (SystemClock.uptimeMillis() - startUptimeMs).coerceAtLeast(0L)
                    HookLogger.i(
                        "StandbyScrollPerf",
                        "canceled=$canceled frames=$frames elapsedMs=$elapsed maxGapMs=$maxGapMs " +
                            "animatedRows=$animatedRows blurRows=$blurRows",
                    )
                }
                if (!canceled && !released && lifetime.allowsUpdates && waveGeneration == myGeneration) {
                    activeWaveInserts = emptyMap()
                    resetItemTranslations()
                    setLyricsTranslationY(targetY)
                    finalizeWaveInserts(activeInserts)
                    refreshBlurWindow(animate = false, minColumnY = targetY, maxColumnY = targetY)
                }
            }
        })
        scrollAnimator = animator
        animator.start()
    }

    private fun syncKeepAlive(playing: Boolean, needsStaticFrame: Boolean) {
        mainHandler.removeCallbacks(keepAliveRunnable)
        if (released || isExiting || !lifetime.allowsUpdates || !root.isShown) {
            releaseWakeLockIfHeld()
            return
        }
        if (playing) {
            acquireDrawWakeLock()
            mainHandler.postDelayed(keepAliveRunnable, KEEP_ALIVE_INTERVAL_MS)
        } else if (needsStaticFrame ||
            enterAnimator != null ||
            scrollAnimator != null ||
            coverFadeAnimator != null ||
            chargingAnimator != null ||
            exitingInterludeGhosts.isNotEmpty()
        ) {
            acquireDrawWakeLock()
        } else {
            releaseWakeLockIfHeld()
        }
    }

    private fun releaseWakeLockIfHeld() {
        lastWakeLockAcquireMs = 0L
        runCatching {
            if (drawWakeLock.isHeld) drawWakeLock.release()
        }
    }

    companion object {
        private const val KEEP_ALIVE_INTERVAL_MS = 500L
        private const val WAKE_LOCK_REACQUIRE_MIN_INTERVAL_MS = 150L
        internal const val TIMED_REVIEW_AUTO_EXIT_MS = 4_000L
        internal const val SEEK_OPTIMISTIC_GUARD_MS = 500L
        internal const val TRACK_SWIPE_THRESHOLD_DP = 56f
        private const val TRACK_SWIPE_MAX_DRAG_DP = 28f
        private const val TRACK_SWIPE_DAMPING = 0.35f
        private const val TRACK_SWIPE_REBOUND_MS = 220L
        private const val TRACK_PRESS_DOWN_SCALE = 0.95f
        private const val TRACK_DOUBLE_TAP_PULSE_SCALE = 0.92f
        private const val TRACK_PRESS_DOWN_DURATION_MS = 90L
        private const val TRACK_DOUBLE_TAP_DOWN_DURATION_MS = 80L
        private const val TRACK_PRESS_RELEASE_DURATION_MS = 200L
        private const val LYRICS_OVERSCROLL_DAMPING = 0.32f
        internal const val LYRICS_MAX_OVERSCROLL_DP = 72f
        internal const val LYRICS_FLING_OVER_SCROLL_DP = 48f
        private const val MIN_REVERSAL_DURATION_MS = 120L
        private const val ENTER_PREDRAW_FALLBACK_MS = 120L
        internal const val HDR_TRANSITION_RELEASE_GRACE_MS = 1_200L
        private val HDR_HEADROOM_RECHECK_DELAYS_MS = longArrayOf(50L, 120L, 250L, 500L, 1_000L)
        private const val LOW_RES_UPGRADE_THRESHOLD_PX = 512
        private const val HEADER_TOP_ALIGNED_TAG = "standby_title_top_aligned"
        private const val TITLE_CAP_SAMPLE = "H国"

        private inline fun logInterludeDiag(message: () -> String) {
            if (BuildConfig.DEBUG) HookLogger.i("StandbyOverlay", "[StandbyInterludeDiag] ${message()}")
        }
        private val SCROLL_INTERPOLATOR = PathInterpolator(0.22f, 1f, 0.36f, 1f)
        private val ENTER_MORPH_INTERPOLATOR = PathInterpolator(0.38f, 0f, 0.20f, 1f)
        private val EXIT_MORPH_INTERPOLATOR = PathInterpolator(0.32f, 0.0f, 0.42f, 1.0f)
    }
}

/** 1 槽位最近曲目缓存：缓存当前曲目的缩放封面副本与已准备好的流光纹理，`releaseAll()` 时清理。 */
internal object StandbyArtworkCache {
    internal class Hit(
        val cover: Bitmap,
        val flow: MediaFlowArtwork,
        val source: StandbyCoverCandidateSource? = null,
        val mediaArtFingerprint: StandbyMediaArtFingerprint? = null,
    )

    private class Entry(
        val token: String,
        val cover: Bitmap,
        val flow: MediaFlowArtwork,
        val source: StandbyCoverCandidateSource?,
        val mediaArtFingerprint: StandbyMediaArtFingerprint?,
    )

    private var entry: Entry? = null

    @Synchronized
    fun put(
        token: String,
        cover: Bitmap,
        flow: MediaFlowArtwork,
        source: StandbyCoverCandidateSource? = null,
        mediaArtFingerprint: StandbyMediaArtFingerprint? = null,
    ): Boolean {
        if (cover.isRecycled || cover.width <= 0 || cover.height <= 0) return false
        val existing = entry
        if (existing != null && existing.token == token && !existing.cover.isRecycled) {
            val isMediaOverridingFallback = source == StandbyCoverCandidateSource.MEDIA_METADATA &&
                existing.source != StandbyCoverCandidateSource.MEDIA_METADATA
            val isMediaFingerprintUpdated = source == StandbyCoverCandidateSource.MEDIA_METADATA &&
                existing.source == StandbyCoverCandidateSource.MEDIA_METADATA &&
                mediaArtFingerprint != null &&
                mediaArtFingerprint != existing.mediaArtFingerprint
            if (!isMediaOverridingFallback && !isMediaFingerprintUpdated) {
                val existingMin = minOf(existing.cover.width, existing.cover.height)
                val existingArea = existing.cover.width.toLong() * existing.cover.height.toLong()
                val newMin = minOf(cover.width, cover.height)
                val newArea = cover.width.toLong() * cover.height.toLong()
                if (newMin < existingMin || (newMin == existingMin && newArea <= existingArea)) {
                    if (cover !== existing.cover) cover.recycle()
                    return false
                }
            }
        }
        existing?.cover?.let { if (it !== cover && !it.isRecycled) it.recycle() }
        entry = Entry(token, cover, flow, source, mediaArtFingerprint)
        return true
    }

    /** 命中时返回封面独立副本（调用方拥有并负责回收）。 */
    @Synchronized
    fun obtain(token: String): Hit? {
        val current = entry ?: return null
        if (current.token != token || current.cover.isRecycled) return null
        val copy = runCatching { current.cover.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
            ?: return null
        return Hit(copy, current.flow, current.source, current.mediaArtFingerprint)
    }

    @Synchronized
    fun clear() {
        entry?.cover?.let { if (!it.isRecycled) it.recycle() }
        entry = null
    }

    @Synchronized
    fun hasEntry(): Boolean = entry != null
}

internal interface StandbyHyperOsBlurBackend {
    fun apply(view: View, radiusPx: Int): Boolean
    fun clear(view: View)
}

internal class ReflectionStandbyHyperOsBlurBackend : StandbyHyperOsBlurBackend {
    private class Methods(
        val setSelfBlur: Method?,
        val setSelfBlurType: Method?,
    )

    private val methodCache = ConcurrentHashMap<Class<*>, Methods>()
    private val configuredTypeViews = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val emptyParams = ArrayList<Any>(0)

    private fun resolveMethods(view: View): Methods = methodCache.getOrPut(view.javaClass) {
        fun findPublicMethod(name: String, vararg parameterTypes: Class<*>): Method? =
            runCatching {
                view.javaClass.getMethod(name, *parameterTypes).apply {
                    isAccessible = true
                }
            }.getOrNull()
        Methods(
            setSelfBlur = findPublicMethod(
                "setMiSelfBlur",
                Int::class.javaPrimitiveType!!,
                ArrayList::class.java,
            ),
            setSelfBlurType = findPublicMethod(
                "setMiSelfBlurType",
                Int::class.javaPrimitiveType!!,
            ),
        )
    }

    override fun apply(view: View, radiusPx: Int): Boolean {
        val methods = resolveMethods(view)
        val setSelfBlur = methods.setSelfBlur ?: return false
        return runCatching {
            if (configuredTypeViews.add(view)) {
                methods.setSelfBlurType?.invoke(view, StandbyAodPolicy.HYPER_OS_SELF_BLUR_TYPE)
            }
            if (emptyParams.isNotEmpty()) emptyParams.clear()
            setSelfBlur.invoke(view, radiusPx.coerceAtLeast(0), emptyParams)
            true
        }.getOrDefault(false)
    }

    override fun clear(view: View) {
        val methods = resolveMethods(view)
        val setSelfBlur = methods.setSelfBlur ?: return
        runCatching {
            if (emptyParams.isNotEmpty()) emptyParams.clear()
            setSelfBlur.invoke(view, 0, emptyParams)
        }
    }
}

internal class StandbyBlurController(
    var backend: StandbyHyperOsBlurBackend = ReflectionStandbyHyperOsBlurBackend(),
    var nativeBlurObserver: ((View, Float?) -> Unit)? = null,
) {
    private class ItemState(
        var mode: Int? = null,
        var currentRadius: Float = 0f,
        var targetRadius: Float = 0f,
        var animStartRadius: Float = 0f,
        var animTargetRadius: Float = 0f,
        var animStartTimeMs: Long = 0L,
        var animating: Boolean = false,
        var hyperOsBlurred: Boolean = false,
        var appliedNativeHalfPx: Int = -1,
        var appliedAdvancedPx: Int = -1,
        var effectsCleared: Boolean = false,
    )

    private class ActiveBlurEntry(
        val viewRef: WeakReference<View>,
        val state: ItemState,
    )

    private val states = IdentityHashMap<View, ItemState>()
    private val activeAnimations = IdentityHashMap<View, ActiveBlurEntry>()
    private var sharedAnimator: ValueAnimator? = null
    private var sharedWakeLockCallback: (() -> Unit)? = null
    private val interpolator = AccelerateDecelerateInterpolator()

    internal val activeAnimationCount: Int get() = activeAnimations.size
    internal var animatorCreationsForTest: Int = 0
        private set
    internal val hasActiveSharedAnimatorForTest: Boolean
        get() = sharedAnimator?.isRunning == true

    fun apply(
        view: View,
        mode: Int,
        targetRadiusPx: Int,
        animate: Boolean,
        isShown: Boolean,
        onAnimationStartWakeLock: () -> Unit,
    ) {
        val normalizedMode = AppleLyricsBlurPolicy.normalizeMode(mode)
        if (normalizedMode == AppleLyricsBlurPolicy.OFF) {
            clear(view)
            return
        }
        val state = states.getOrPut(view) { ItemState() }
        if (state.mode != null && state.mode != normalizedMode) {
            cancelItemAnimation(view, state)
            clearEffects(view, state)
            state.currentRadius = 0f
            state.targetRadius = 0f
        }
        state.mode = normalizedMode
        val boundedTarget = targetRadiusPx.coerceAtLeast(0).toFloat()
        if (!animate || !isShown) {
            cancelItemAnimation(view, state)
            state.currentRadius = boundedTarget
            state.targetRadius = boundedTarget
            applyRadius(view, state, normalizedMode, boundedTarget)
            return
        }
        if (state.animating && state.targetRadius == boundedTarget) {
            return
        }
        val startRadius = state.currentRadius.coerceAtLeast(0f)
        state.targetRadius = boundedTarget
        if (startRadius == boundedTarget) {
            cancelItemAnimation(view, state)
            applyRadius(view, state, normalizedMode, boundedTarget)
            return
        }
        state.animStartRadius = startRadius
        state.animTargetRadius = boundedTarget
        state.animStartTimeMs = SystemClock.uptimeMillis()
        state.animating = true
        activeAnimations[view] = ActiveBlurEntry(WeakReference(view), state)
        ensureSharedAnimator(onAnimationStartWakeLock)
    }

    fun clear(view: View) {
        val state = states.remove(view)
        if (state != null) {
            cancelItemAnimation(view, state)
            state.mode = null
            state.currentRadius = 0f
            state.targetRadius = 0f
            clearEffects(view, state)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { view.setRenderEffect(null) }
        }
    }

    /** 取消所有进行中的模糊过渡动画（保留当前半径），用于退场期间停止动画循环。 */
    fun cancelAnimators() {
        activeAnimations.values.forEach { it.state.animating = false }
        activeAnimations.clear()
        stopSharedAnimator()
    }

    fun clearAll(views: Iterable<View>) {
        cancelAnimators()
        views.forEach(::clear)
        if (states.isNotEmpty()) {
            states.keys.toList().forEach(::clear)
            states.clear()
        }
    }

    private fun cancelItemAnimation(view: View, state: ItemState) {
        state.animating = false
        if (activeAnimations.remove(view) != null && activeAnimations.isEmpty()) {
            stopSharedAnimator()
        }
    }

    private fun ensureSharedAnimator(onAnimationStartWakeLock: () -> Unit) {
        sharedWakeLockCallback = onAnimationStartWakeLock
        if (sharedAnimator != null) return
        val animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1000L
            repeatCount = ValueAnimator.INFINITE
            interpolator = LinearInterpolator()
            addUpdateListener { animation ->
                if (sharedAnimator !== animation) return@addUpdateListener
                stepSharedAnimations()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationStart(animation: Animator) {
                    if (sharedAnimator === animation) {
                        sharedWakeLockCallback?.invoke()
                    }
                }
            })
        }
        animatorCreationsForTest++
        sharedAnimator = animator
        animator.start()
    }

    private fun stepSharedAnimations() {
        val now = SystemClock.uptimeMillis()
        val duration = StandbyAodPolicy.BLUR_ANIMATION_DURATION_MS.coerceAtLeast(1L).toFloat()
        val iterator = activeAnimations.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next().value
            val targetView = entry.viewRef.get()
            val state = entry.state
            val mode = state.mode
            if (targetView == null || !state.animating || mode == null) {
                state.animating = false
                iterator.remove()
                continue
            }
            val elapsed = (now - state.animStartTimeMs).coerceAtLeast(0L)
            val rawFraction = (elapsed / duration).coerceIn(0f, 1f)
            val radius = if (rawFraction >= 1f) {
                state.animTargetRadius
            } else {
                val eased = interpolator.getInterpolation(rawFraction)
                state.animStartRadius + (state.animTargetRadius - state.animStartRadius) * eased
            }
            state.currentRadius = radius
            applyRadius(targetView, state, mode, radius)
            if (rawFraction >= 1f) {
                state.animating = false
                state.currentRadius = state.animTargetRadius
                state.targetRadius = state.animTargetRadius
                iterator.remove()
            }
        }
        if (activeAnimations.isEmpty()) {
            stopSharedAnimator()
        }
    }

    private fun stopSharedAnimator() {
        val animator = sharedAnimator ?: return
        sharedAnimator = null
        animator.cancel()
    }

    private fun applyRadius(view: View, state: ItemState, mode: Int, radiusPx: Float) {
        val bounded = radiusPx.coerceAtLeast(0f)
        if (bounded <= 0f) {
            if (!state.effectsCleared) clearEffects(view, state)
            return
        }
        when (mode) {
            AppleLyricsBlurPolicy.NATIVE -> {
                if (state.hyperOsBlurred) {
                    backend.clear(view)
                    state.hyperOsBlurred = false
                    state.appliedAdvancedPx = -1
                }
                if (bounded <= 0.1f) {
                    if (!state.effectsCleared) clearEffects(view, state)
                } else {
                    val halfPxUnits = (bounded * 2f).roundToInt().coerceAtLeast(1)
                    if (state.appliedNativeHalfPx == halfPxUnits && !state.effectsCleared) {
                        return
                    }
                    val quantized = halfPxUnits * 0.5f
                    state.appliedNativeHalfPx = halfPxUnits
                    state.effectsCleared = false
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        runCatching {
                            view.setRenderEffect(
                                RenderEffect.createBlurEffect(quantized, quantized, Shader.TileMode.DECAL)
                            )
                        }
                    }
                    nativeBlurObserver?.invoke(view, quantized)
                }
            }
            AppleLyricsBlurPolicy.ADVANCED_MATERIAL -> {
                val roundedPx = bounded.roundToInt()
                if (roundedPx <= 0) {
                    if (!state.effectsCleared) clearEffects(view, state)
                    return
                }
                if (state.hyperOsBlurred && state.appliedAdvancedPx == roundedPx) {
                    return
                }
                if (state.appliedNativeHalfPx >= 0) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        runCatching { view.setRenderEffect(null) }
                    }
                    nativeBlurObserver?.invoke(view, null)
                    state.appliedNativeHalfPx = -1
                }
                val applied = backend.apply(view, roundedPx)
                if (applied) {
                    state.hyperOsBlurred = true
                    state.appliedAdvancedPx = roundedPx
                    state.effectsCleared = false
                } else {
                    clearEffects(view, state)
                }
            }
            else -> if (!state.effectsCleared) clearEffects(view, state)
        }
    }

    private fun clearEffects(view: View, state: ItemState) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching { view.setRenderEffect(null) }
        }
        nativeBlurObserver?.invoke(view, null)
        if (state.hyperOsBlurred) {
            backend.clear(view)
            state.hyperOsBlurred = false
        }
        state.appliedNativeHalfPx = -1
        state.appliedAdvancedPx = -1
        state.effectsCleared = true
    }
}

internal class StandbyMorphFrame(context: Context) : FrameLayout(context) {
    val landscapeCanvas = FrameLayout(context).apply {
        clipChildren = true
        clipToPadding = true
    }

    internal var resolveCanvasGeometry: ((Int, Int) -> StandbyCanvasGeometry)? = null

    private var clipRect: StandbyRect? = null
    private var clipCornerRadiusPx: Float = 0f

    internal val currentClipRectForTest: StandbyRect? get() = clipRect
    internal val currentCornerRadiusPxForTest: Float get() = clipCornerRadiusPx

    init {
        clipChildren = false
        clipToPadding = false
        isClickable = false
        isFocusable = false
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                val rect = clipRect
                if (rect != null && rect.isValid) {
                    val l = rect.left.roundToInt().coerceIn(0, view.width)
                    val t = rect.top.roundToInt().coerceIn(0, view.height)
                    val r = rect.right.roundToInt().coerceIn(l + 1, maxOf(l + 1, view.width))
                    val b = rect.bottom.roundToInt().coerceIn(t + 1, maxOf(t + 1, view.height))
                    outline.setRoundRect(l, t, r, b, clipCornerRadiusPx.coerceAtLeast(0f))
                } else {
                    outline.setRect(0, 0, view.width, view.height)
                }
            }
        }
        addView(landscapeCanvas, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    internal var ownRenderEffectAttachedForTest: Boolean = false
        private set

    override fun setRenderEffect(renderEffect: RenderEffect?) {
        super.setRenderEffect(renderEffect)
        ownRenderEffectAttachedForTest = renderEffect != null
    }

    fun updateMorphClip(rect: StandbyRect?, cornerRadiusPx: Float) {
        val normalizedRadius = cornerRadiusPx.coerceAtLeast(0f)
        val shouldClip = rect != null && rect.isValid
        if (clipRect == rect && clipCornerRadiusPx == normalizedRadius && clipToOutline == shouldClip) {
            return
        }
        clipRect = if (shouldClip) rect else null
        clipCornerRadiusPx = if (shouldClip) normalizedRadius else 0f
        clipToOutline = shouldClip
        invalidateOutline()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec).coerceAtLeast(1)
        val height = MeasureSpec.getSize(heightMeasureSpec).coerceAtLeast(1)
        val geometry = resolveCanvasGeometry?.invoke(width, height)
            ?: StandbyAodPolicy.resolveCanvasGeometry(width, height)
        landscapeCanvas.measure(
            MeasureSpec.makeMeasureSpec(geometry.canvasWidth, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(geometry.canvasHeight, MeasureSpec.EXACTLY),
        )
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val width = (right - left).coerceAtLeast(1)
        val height = (bottom - top).coerceAtLeast(1)
        val geometry = resolveCanvasGeometry?.invoke(width, height)
            ?: StandbyAodPolicy.resolveCanvasGeometry(width, height)
        val childLeft = (width - geometry.canvasWidth) / 2
        val childTop = (height - geometry.canvasHeight) / 2
        landscapeCanvas.layout(
            childLeft,
            childTop,
            childLeft + geometry.canvasWidth,
            childTop + geometry.canvasHeight,
        )
        landscapeCanvas.pivotX = geometry.pivotX
        landscapeCanvas.pivotY = geometry.pivotY
        landscapeCanvas.rotation = geometry.rotationDegrees
        pivotX = width / 2f
        pivotY = height / 2f
        if (clipToOutline) invalidateOutline()
    }
}

internal class StandbyHeroCanvas(context: Context) : ViewGroup(context) {
    private var cutoutInsets = StandbyLandscapeCutoutInsets(0, 0, 0, 0)
    /** 竖屏无词方案 A 生效进度（有词↔无词过渡进度）与信息块高度。 */
    private var portraitNoLyricFraction: Float = 0f
    private var portraitNoLyricInfoHeightPx: Float = 0f

    private var heroMeasureWidthSpec: Int = 0
    private var heroMeasureHeightSpec: Int = 0

    private var isRelayoutingPlanA: Boolean = false

    /**
     * 信息块高度在同一轮布局的内容行测量后才确定；此时本轮 hero 已按旧高度排好，
     * 同步使用上一轮测量规格完成封面重排，避免走 post 晚 1 帧滞后。
     */
    private fun relayoutForPortraitNoLyricPlanA() {
        requestLayout()
        if (isRelayoutingPlanA) return
        if (heroMeasureWidthSpec == 0 || heroMeasureHeightSpec == 0 || width <= 0 || height <= 0) return
        isRelayoutingPlanA = true
        try {
            measure(heroMeasureWidthSpec, heroMeasureHeightSpec)
            layout(left, top, right, bottom)
        } finally {
            isRelayoutingPlanA = false
        }
    }

    fun setPortraitNoLyricPlanA(fraction: Float, infoHeightPx: Float) {
        val f = fraction.coerceIn(0f, 1f)
        if (abs(f - portraitNoLyricFraction) <= 0.0005f &&
            abs(infoHeightPx - portraitNoLyricInfoHeightPx) <= 0.5f
        ) {
            return
        }
        portraitNoLyricFraction = f
        portraitNoLyricInfoHeightPx = infoHeightPx
        lastMetrics = null
        relayoutForPortraitNoLyricPlanA()
    }

    private fun applyPortraitNoLyricPlanA(
        metrics: StandbyLayoutMetrics,
        height: Int,
    ): StandbyLayoutMetrics {
        val plan = StandbyNoLyricPolicy.resolvePortraitNoLyricPlanA(
            metrics = metrics,
            canvasHeight = height.toFloat(),
            density = density,
            fullHeightFraction = fullHeightFraction,
            planFraction = portraitNoLyricFraction,
            infoHeightPx = portraitNoLyricInfoHeightPx,
            cutoutTop = cutoutInsets.top.toFloat(),
            cutoutBottom = cutoutInsets.bottom.toFloat(),
        ) ?: return metrics
        return metrics.copy(
            coverLeft = plan.coverLeft,
            coverTop = plan.coverTop,
            coverWidth = plan.coverWidth,
            coverSide = plan.coverHeight,
            coverCoreWidth = plan.coverWidth,
            coverCoreHeight = plan.coverHeight,
        )
    }
    private var coverCard: View? = null
    private var density: Float = context.resources.displayMetrics.density
    private var fullHeightFraction: Float = 0f
    private var coverAspectRatio: Float = 1f
    private var isAnimatedCoverSource: Boolean? = null
    private var layoutMetricsOverride: StandbyLayoutMetrics? = null
    private var lastMetrics: StandbyLayoutMetrics? = null

    fun setLayoutMetricsOverride(override: StandbyLayoutMetrics?) {
        layoutMetricsOverride = override
        lastMetrics = override
        requestLayout()
    }

    init {
        clipChildren = false
        clipToPadding = false
        isClickable = false
        isFocusable = false
    }

    fun attachCoverCard(card: View, density: Float) {
        this.density = density
        if (coverCard !== card) {
            coverCard?.let(::removeView)
            coverCard = card
            addView(card, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }
    }

    fun updateCutoutInsets(
        insets: StandbyLandscapeCutoutInsets,
        requestRelayout: Boolean = true,
    ) {
        if (cutoutInsets == insets) return
        cutoutInsets = insets
        lastMetrics = null
        if (requestRelayout) {
            requestLayout()
        }
    }

    fun setFullHeightCover(enabled: Boolean) {
        setFullHeightFraction(if (enabled) 1f else 0f)
    }

    fun setFullHeightFraction(fraction: Float) {
        val clamped = fraction.coerceIn(0f, 1f)
        if (clamped == fullHeightFraction ||
            (clamped > 0f && clamped < 1f && abs(fullHeightFraction - clamped) <= 0.001f)
        ) {
            return
        }
        fullHeightFraction = clamped
        lastMetrics = null
        requestLayout()
    }

    fun setCoverAspectRatio(aspectRatio: Float) {
        setCoverGeometry(aspectRatio, isAnimatedCoverSource)
    }

    fun setCoverGeometry(aspectRatio: Float, isAnimatedSource: Boolean?) {
        val safe = aspectRatio.takeIf { it.isFinite() && it >= 0.01f } ?: 1f
        if (abs(coverAspectRatio - safe) <= 0.001f && isAnimatedCoverSource == isAnimatedSource) {
            return
        }
        coverAspectRatio = safe
        isAnimatedCoverSource = isAnimatedSource
        lastMetrics = null
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        heroMeasureWidthSpec = widthMeasureSpec
        heroMeasureHeightSpec = heightMeasureSpec
        val width = MeasureSpec.getSize(widthMeasureSpec).coerceAtLeast(1)
        val height = MeasureSpec.getSize(heightMeasureSpec).coerceAtLeast(1)
        val card = coverCard
        if (card != null) {
            val metrics = layoutMetricsOverride ?: StandbyAodPolicy.resolveLayoutMetrics(
                canvasWidth = width.toFloat(),
                canvasHeight = height.toFloat(),
                cutoutLeft = cutoutInsets.left.toFloat(),
                cutoutRight = cutoutInsets.right.toFloat(),
                density = density,
                fullHeightFraction = fullHeightFraction,
                coverAspectRatio = coverAspectRatio,
                cutoutTop = cutoutInsets.top.toFloat(),
                cutoutBottom = cutoutInsets.bottom.toFloat(),
                isAnimatedCoverSource = isAnimatedCoverSource,
            )
            lastMetrics = applyPortraitNoLyricPlanA(metrics, height)
            val adjustedMetrics = lastMetrics!!
            (card as? StandbyCoverFadeFrameLayout)?.setCoreLayoutMetrics(
                coreLeftOffsetPx = adjustedMetrics.coverCoreLeftOffset,
                coreWidthPx = adjustedMetrics.coverCoreWidth,
                leftBlurWidthPx = adjustedMetrics.leftBlurWidth,
                coreHeightPx = adjustedMetrics.coverCoreHeight,
                verticalFade = adjustedMetrics.isPortraitLayout,
                isStaticCover = adjustedMetrics.isStaticFullHeightCover,
                requestRelayout = false,
            )
            val coverWidthPx = adjustedMetrics.coverWidth.roundToInt().coerceAtLeast(1)
            val coverHeightPx = adjustedMetrics.coverSide.roundToInt().coerceAtLeast(1)
            card.measure(
                MeasureSpec.makeMeasureSpec(coverWidthPx, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(coverHeightPx, MeasureSpec.EXACTLY),
            )
        }
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val card = coverCard ?: return
        val width = (r - l).coerceAtLeast(1)
        val height = (b - t).coerceAtLeast(1)
        val metrics = layoutMetricsOverride ?: lastMetrics ?: StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = width.toFloat(),
            canvasHeight = height.toFloat(),
            cutoutLeft = cutoutInsets.left.toFloat(),
            cutoutRight = cutoutInsets.right.toFloat(),
            density = density,
            fullHeightFraction = fullHeightFraction,
            coverAspectRatio = coverAspectRatio,
            cutoutTop = cutoutInsets.top.toFloat(),
            cutoutBottom = cutoutInsets.bottom.toFloat(),
            isAnimatedCoverSource = isAnimatedCoverSource,
        ).let { applyPortraitNoLyricPlanA(it, height) }.also { lastMetrics = it }
        (card as? StandbyCoverFadeFrameLayout)?.setCoreLayoutMetrics(
            coreLeftOffsetPx = metrics.coverCoreLeftOffset,
            coreWidthPx = metrics.coverCoreWidth,
            leftBlurWidthPx = metrics.leftBlurWidth,
            coreHeightPx = metrics.coverCoreHeight,
            verticalFade = metrics.isPortraitLayout,
            isStaticCover = metrics.isStaticFullHeightCover,
            requestRelayout = false,
        )
        val coverLeft = metrics.coverLeft.roundToInt()
        val coverTop = metrics.coverTop.roundToInt()
        val coverWidthPx = metrics.coverWidth.roundToInt().coerceAtLeast(1)
        val coverHeightPx = metrics.coverSide.roundToInt().coerceAtLeast(1)
        if (card.measuredWidth != coverWidthPx || card.measuredHeight != coverHeightPx) {
            card.measure(
                MeasureSpec.makeMeasureSpec(coverWidthPx, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(coverHeightPx, MeasureSpec.EXACTLY),
            )
        }
        card.layout(coverLeft, coverTop, coverLeft + coverWidthPx, coverTop + coverHeightPx)
    }
}

/**
 * 独立顶层无裁剪 Hero Cover 图层：位于 `morphFrame` 之上，不受 `morphFrame.alpha` 与
 * `morphFrame.clipToOutline` 约束，内部通过与 `landscapeCanvas` 完全同源的几何与挖孔度量定位封面。
 */
internal class StandbyHeroCoverLayer(context: Context) : FrameLayout(context) {
    val heroCanvas = StandbyHeroCanvas(context)
    internal var resolveCanvasGeometry: ((Int, Int) -> StandbyCanvasGeometry)? = null

    init {
        clipChildren = false
        clipToPadding = false
        isClickable = false
        isFocusable = false
        addView(heroCanvas, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun attachCoverCard(card: View, density: Float) {
        heroCanvas.attachCoverCard(card, density)
    }

    fun updateCutoutInsets(
        insets: StandbyLandscapeCutoutInsets,
        requestRelayout: Boolean = true,
    ) {
        heroCanvas.updateCutoutInsets(insets, requestRelayout = requestRelayout)
    }

    fun setFullHeightCover(enabled: Boolean) {
        heroCanvas.setFullHeightCover(enabled)
    }

    fun setFullHeightFraction(fraction: Float) {
        heroCanvas.setFullHeightFraction(fraction)
    }

    fun setCoverAspectRatio(aspectRatio: Float) {
        heroCanvas.setCoverAspectRatio(aspectRatio)
    }

    fun setCoverGeometry(aspectRatio: Float, isAnimatedSource: Boolean?) {
        heroCanvas.setCoverGeometry(aspectRatio, isAnimatedSource)
    }

    fun setLayoutMetricsOverride(override: StandbyLayoutMetrics?) {
        heroCanvas.setLayoutMetricsOverride(override)
    }

    fun setPortraitNoLyricPlanA(fraction: Float, infoHeightPx: Float) {
        heroCanvas.setPortraitNoLyricPlanA(fraction, infoHeightPx)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec).coerceAtLeast(1)
        val height = MeasureSpec.getSize(heightMeasureSpec).coerceAtLeast(1)
        val geometry = resolveCanvasGeometry?.invoke(width, height)
            ?: StandbyAodPolicy.resolveCanvasGeometry(width, height)
        heroCanvas.measure(
            MeasureSpec.makeMeasureSpec(geometry.canvasWidth, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(geometry.canvasHeight, MeasureSpec.EXACTLY),
        )
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val width = (right - left).coerceAtLeast(1)
        val height = (bottom - top).coerceAtLeast(1)
        val geometry = resolveCanvasGeometry?.invoke(width, height)
            ?: StandbyAodPolicy.resolveCanvasGeometry(width, height)
        val childLeft = (width - geometry.canvasWidth) / 2
        val childTop = (height - geometry.canvasHeight) / 2
        heroCanvas.layout(
            childLeft,
            childTop,
            childLeft + geometry.canvasWidth,
            childTop + geometry.canvasHeight,
        )
        heroCanvas.pivotX = geometry.pivotX
        heroCanvas.pivotY = geometry.pivotY
        heroCanvas.rotation = geometry.rotationDegrees
        pivotX = width / 2f
        pivotY = height / 2f
    }
}

internal class StandbyRootView(context: Context) : FrameLayout(context) {
    val backdropScrim = View(context).apply {
        setBackgroundColor(Color.BLACK)
        isClickable = false
        isFocusable = false
    }
    val morphFrame = StandbyMorphFrame(context)
    val heroCoverLayer = StandbyHeroCoverLayer(context)
    val contentMorphFrame = StandbyMorphFrame(context)
    val notificationLayer = StandbyNotificationLayer(context)
    val chargingLayer = StandbyChargingLayer(context)
    val landscapeCanvas: FrameLayout get() = morphFrame.landscapeCanvas
    var landscapeCutoutInsets = StandbyLandscapeCutoutInsets(0, 0, 0, 0)
        private set
    var screenCornerRadiusPx: Float? = null
        private set
    var onLandscapeCutoutInsetsChanged: ((StandbyLandscapeCutoutInsets, Boolean) -> Unit)? = null
    var onOverlayVisibilityChanged: ((Boolean) -> Unit)? = null
    var coverHitTargetProvider: (() -> View?)? = null
    var onAttachedToWindowCallback: (() -> Unit)? = null
    var onDetachedFromWindowCallback: (() -> Unit)? = null
    var onBeforeOrientationStateChanged: ((StandbyCanvasGeometry, StandbyCanvasGeometry) -> Unit)? = null
    var onOrientationStateChanged: (() -> Unit)? = null
    internal var displayRotationProviderForTest: (() -> Int)? = null
    internal var orientationMode: Int = RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_ORIENTATION
        private set
    internal var displayRotation: Int = StandbyAodPolicy.DISPLAY_ROTATION_0
        private set
    internal var lastValidSensorQuadrant: Int? = null
        private set
    private var rawInsetLeft: Int = 0
    private var rawInsetTop: Int = 0
    private var rawInsetRight: Int = 0
    private var rawInsetBottom: Int = 0
    private var lastAppliedWindowInsets: WindowInsets? = null
    private var lastResolvedGeometry: StandbyCanvasGeometry? = null
    internal var manualTouchExitEnabled: Boolean = false
        private set
    internal var topOverlayBlockingProvider: (() -> Boolean)? = null
    internal var notificationActiveProvider: (() -> Boolean)? = null
    internal var chargingActiveProvider: (() -> Boolean)? = null
    internal var onNotificationTapDismiss: (() -> Unit)? = null
    private var notificationTapCandidateActive: Boolean = false
    private var notificationDownX: Float = 0f
    private var notificationDownY: Float = 0f
    internal var untimedScrollCanStartProvider: ((Float, Float) -> Boolean)? = null
    internal var onUntimedScrollDrag: ((Float) -> Unit)? = null
    internal var onLyricsScrollRelease: ((Float) -> Unit)? = null
    internal var isLyricsFlingActiveProvider: (() -> Boolean)? = null
    internal var onLyricsFlingStop: (() -> Unit)? = null
    internal var onLyricsFlingStopTapUp: (() -> Unit)? = null
    internal var onTimedLyricTap: ((Float, Float) -> Boolean)? = null
    internal var trackInfoHitProvider: ((Float, Float) -> Boolean)? = null
    internal var onTrackPressDown: (() -> Unit)? = null
    internal var onTrackPressRelease: (() -> Unit)? = null
    internal var onTrackSwipeDrag: ((Float) -> Unit)? = null
    internal var onTrackSwipeRelease: ((Float) -> Unit)? = null
    internal var onTrackSwipeCancel: (() -> Unit)? = null
    internal var onTrackDoubleTap: (() -> Unit)? = null
    private var manualExitMode: Int = RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_MANUAL_EXIT_MODE
    private var onManualExitRequested: (() -> Unit)? = null
    private val touchSlopPx: Int by lazy(LazyThreadSafetyMode.NONE) {
        ViewConfiguration.get(context).scaledTouchSlop
    }
    private val doubleTapSlopPx: Int by lazy(LazyThreadSafetyMode.NONE) {
        ViewConfiguration.get(context).scaledDoubleTapSlop
    }
    private val doubleTapTimeoutMs: Long by lazy(LazyThreadSafetyMode.NONE) {
        ViewConfiguration.getDoubleTapTimeout().toLong()
    }
    private val maximumFlingVelocityPx: Int by lazy(LazyThreadSafetyMode.NONE) {
        ViewConfiguration.get(context).scaledMaximumFlingVelocity
    }
    private var velocityTracker: VelocityTracker? = null
    private var tapCandidateActive: Boolean = false
    private var scrollCandidateActive: Boolean = false
    private var scrollGestureActive: Boolean = false
    private var stopFlingOnDown: Boolean = false
    private var trackCandidateActive: Boolean = false
    private var trackSwipeActive: Boolean = false
    private var lastTouchY: Float = 0f
    private var downX: Float = 0f
    private var downY: Float = 0f
    private var downLocalX: Float = 0f
    private var downLocalY: Float = 0f
    private var lastLocalY: Float = 0f
    private var lastTapUpTimeMs: Long = -1L
    private var lastTapUpX: Float = 0f
    private var lastTapUpY: Float = 0f
    private var lastTrackTapUpTimeMs: Long = -1L
    private var lastTrackTapUpX: Float = 0f
    private var lastTrackTapUpY: Float = 0f

    private fun recycleVelocityTracker() {
        velocityTracker?.recycle()
        velocityTracker = null
    }

    internal fun resetPendingTouchGestures() {
        val wasSwiping = trackSwipeActive
        val wasTrackPressed = trackCandidateActive && !trackSwipeActive
        tapCandidateActive = false
        scrollCandidateActive = false
        scrollGestureActive = false
        stopFlingOnDown = false
        trackCandidateActive = false
        trackSwipeActive = false
        lastTapUpTimeMs = -1L
        lastTrackTapUpTimeMs = -1L
        recycleVelocityTracker()
        if (wasSwiping) onTrackSwipeCancel?.invoke()
        if (wasTrackPressed) onTrackPressRelease?.invoke()
    }

    fun configureManualTouchExit(
        enabled: Boolean,
        exitMode: Int,
        onExitRequested: (() -> Unit)?,
    ) {
        manualTouchExitEnabled = enabled
        manualExitMode = StandbyAodPolicy.sanitizeManualExitMode(exitMode)
        onManualExitRequested = if (enabled) onExitRequested else null
        if (!enabled) {
            resetPendingTouchGestures()
        }
    }

    init {
        setBackgroundColor(Color.TRANSPARENT)
        clipChildren = false
        clipToPadding = false
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        morphFrame.resolveCanvasGeometry = ::resolveBackgroundCanvasGeometryForContainer
        heroCoverLayer.resolveCanvasGeometry = ::resolveCanvasGeometryForContainer
        contentMorphFrame.resolveCanvasGeometry = ::resolveCanvasGeometryForContainer
        notificationLayer.resolveCanvasGeometry = ::resolveCanvasGeometryForContainer
        chargingLayer.resolveCanvasGeometry = ::resolveCanvasGeometryForContainer
        addView(backdropScrim, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(morphFrame, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(heroCoverLayer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(contentMorphFrame, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(notificationLayer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(chargingLayer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    internal fun resolveCanvasGeometryForContainer(
        containerW: Int,
        containerH: Int,
    ): StandbyCanvasGeometry = StandbyAodPolicy.resolveCanvasGeometry(
        containerWidth = containerW,
        containerHeight = containerH,
        orientationMode = orientationMode,
        displayRotation = displayRotation,
        sensorQuadrant = lastValidSensorQuadrant,
    )

    /**
     * 背景流光层（`morphFrame`）始终锁定为正立物理竖屏画布：
     * 竖屏宿主恒为 `0°` / `containerW × containerH`；横屏宿主按 `Display.rotation` 逆旋回 `PORTRAIT`。
     */
    internal fun resolveBackgroundCanvasGeometryForContainer(
        containerW: Int,
        containerH: Int,
    ): StandbyCanvasGeometry = StandbyAodPolicy.resolveCanvasGeometry(
        containerWidth = containerW,
        containerHeight = containerH,
        orientationMode = RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT,
        displayRotation = displayRotation,
        sensorQuadrant = null,
    )

    internal fun resolveCurrentCanvasGeometry(): StandbyCanvasGeometry {
        val containerW = width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels.coerceAtLeast(1)
        val containerH = height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels.coerceAtLeast(1)
        return resolveCanvasGeometryForContainer(containerW, containerH)
    }

    private fun readCurrentDisplayRotation(): Int {
        displayRotationProviderForTest?.let { return it.invoke() }
        return runCatching { display?.rotation }.getOrNull() ?: StandbyAodPolicy.DISPLAY_ROTATION_0
    }

    internal fun refreshDisplayRotationAndState() {
        val nextRotation = readCurrentDisplayRotation()
        if (nextRotation != displayRotation) {
            displayRotation = nextRotation
            refreshResolvedOrientationAndCutouts()
        }
    }

    internal fun updateOrientationMode(mode: Int) {
        val sanitized = StandbyAodPolicy.sanitizeOrientationMode(mode)
        val nextRotation = readCurrentDisplayRotation()
        val modeChanged = orientationMode != sanitized
        val rotationChanged = displayRotation != nextRotation
        orientationMode = sanitized
        displayRotation = nextRotation
        if (sanitized != RootConstants.AOD_STANDBY_ORIENTATION_AUTO) {
            lastValidSensorQuadrant = null
        }
        if (modeChanged || rotationChanged) {
            refreshResolvedOrientationAndCutouts()
        }
    }

    internal fun onSensorOrientationSample(orientationDegrees: Int) {
        val nextRotation = readCurrentDisplayRotation()
        val rotationChanged = nextRotation != displayRotation
        displayRotation = nextRotation
        val nextQuadrant = StandbyAodPolicy.updateSensorQuadrant(
            sensorAngleDegrees = orientationDegrees,
            previousQuadrant = lastValidSensorQuadrant,
        )
        val quadrantChanged = nextQuadrant != lastValidSensorQuadrant
        lastValidSensorQuadrant = nextQuadrant
        if (rotationChanged || quadrantChanged) {
            refreshResolvedOrientationAndCutouts()
        }
    }

    internal fun notifySensorOrientationForTest(orientationDegrees: Int) {
        onSensorOrientationSample(orientationDegrees)
    }

    private fun dispatchCutoutInsets(
        cutouts: StandbyLandscapeCutoutInsets,
        requestRelayout: Boolean,
    ) {
        landscapeCutoutInsets = cutouts
        heroCoverLayer.updateCutoutInsets(cutouts, requestRelayout = requestRelayout)
        notificationLayer.updateCutoutInsets(cutouts, requestRelayout = requestRelayout)
        chargingLayer.updateCutoutInsets(cutouts, requestRelayout = requestRelayout)
        onLandscapeCutoutInsetsChanged?.invoke(cutouts, requestRelayout)
    }

    private fun refreshResolvedOrientationAndCutouts(
        targetWidth: Int? = null,
        targetHeight: Int? = null,
        allowRequestLayout: Boolean = true,
    ) {
        val containerW = targetWidth?.takeIf { it > 0 }
            ?: width.takeIf { it > 0 }
            ?: resources.displayMetrics.widthPixels.coerceAtLeast(1)
        val containerH = targetHeight?.takeIf { it > 0 }
            ?: height.takeIf { it > 0 }
            ?: resources.displayMetrics.heightPixels.coerceAtLeast(1)
        val geometry = resolveCanvasGeometryForContainer(containerW, containerH)
        val cutouts = StandbyAodPolicy.resolveCutoutInsetsForRotation(
            rotationDegrees = geometry.rotationDegrees,
            insetLeft = rawInsetLeft,
            insetTop = rawInsetTop,
            insetRight = rawInsetRight,
            insetBottom = rawInsetBottom,
        )
        val previousGeometry = lastResolvedGeometry
        val geometryChanged = previousGeometry != geometry
        val cutoutsChanged = landscapeCutoutInsets != cutouts
        if (!geometryChanged && !cutoutsChanged) return
        if (allowRequestLayout && geometryChanged && previousGeometry != null) {
            onBeforeOrientationStateChanged?.invoke(previousGeometry, geometry)
        }
        lastResolvedGeometry = geometry
        if (cutoutsChanged) {
            dispatchCutoutInsets(cutouts, requestRelayout = allowRequestLayout)
        }
        if (allowRequestLayout) {
            morphFrame.requestLayout()
            heroCoverLayer.requestLayout()
            contentMorphFrame.requestLayout()
            notificationLayer.requestLayout()
            chargingLayer.requestLayout()
            onOrientationStateChanged?.invoke()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration?) {
        super.onConfigurationChanged(newConfig)
        refreshDisplayRotationAndState()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        displayRotation = readCurrentDisplayRotation()
        rootWindowInsets?.let(::applyInsetsFromWindowInsets)
        requestApplyInsets()
        refreshResolvedOrientationAndCutouts()
        onAttachedToWindowCallback?.invoke()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        recycleVelocityTracker()
        keepScreenOn = false
        onDetachedFromWindowCallback?.invoke()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!manualTouchExitEnabled) {
            notificationTapCandidateActive = false
            resetPendingTouchGestures()
            return false
        }
        val notificationActive = notificationActiveProvider?.invoke() == true
        val chargingActive = chargingActiveProvider?.invoke() == true
        val otherTopOverlayBlocking = notificationActiveProvider == null &&
            chargingActiveProvider == null &&
            topOverlayBlockingProvider?.invoke() == true
        if (chargingActive || otherTopOverlayBlocking) {
            notificationTapCandidateActive = false
            resetPendingTouchGestures()
            return true
        }
        if (notificationActive) {
            resetPendingTouchGestures()
            val slop = touchSlopPx.toFloat()
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    notificationTapCandidateActive = event.pointerCount == 1
                    notificationDownX = event.x
                    notificationDownY = event.y
                }
                MotionEvent.ACTION_POINTER_DOWN,
                MotionEvent.ACTION_CANCEL -> {
                    notificationTapCandidateActive = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (notificationTapCandidateActive) {
                        val dx = event.x - notificationDownX
                        val dy = event.y - notificationDownY
                        if (dx * dx + dy * dy > slop * slop) {
                            notificationTapCandidateActive = false
                        }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    val dx = event.x - notificationDownX
                    val dy = event.y - notificationDownY
                    val isCleanTap = notificationTapCandidateActive &&
                        dx * dx + dy * dy <= slop * slop
                    notificationTapCandidateActive = false
                    if (isCleanTap) {
                        onNotificationTapDismiss?.invoke()
                    }
                }
            }
            return true
        }
        notificationTapCandidateActive = false
        // 统一将物理窗口坐标与速度向量逆旋映射到当前视觉画布局部坐标，保证 0°/±90°/180° 手势与惯性严格一致。
        val geometry = resolveCurrentCanvasGeometry()
        val local = StandbyAodPolicy.mapContainerPointToCanvas(geometry, event.x, event.y)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                recycleVelocityTracker()
                velocityTracker = VelocityTracker.obtain().apply { addMovement(event) }
                stopFlingOnDown = isLyricsFlingActiveProvider?.invoke() == true
                if (stopFlingOnDown) {
                    onLyricsFlingStop?.invoke()
                }
                tapCandidateActive = event.pointerCount == 1 && !stopFlingOnDown
                downX = event.x
                downY = event.y
                lastTouchY = event.y
                downLocalX = local.x
                downLocalY = local.y
                lastLocalY = local.y
                scrollGestureActive = false
                trackSwipeActive = false
                trackCandidateActive = event.pointerCount == 1 &&
                    trackInfoHitProvider?.invoke(event.x, event.y) == true
                if (trackCandidateActive) {
                    onTrackPressDown?.invoke()
                }
                scrollCandidateActive = !trackCandidateActive &&
                    event.pointerCount == 1 &&
                    untimedScrollCanStartProvider?.invoke(event.x, event.y) == true
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                resetPendingTouchGestures()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(event)
                val localDx = local.x - downLocalX
                val localDy = local.y - downLocalY
                val slop = touchSlopPx.toFloat()
                if (tapCandidateActive && localDx * localDx + localDy * localDy > slop * slop) {
                    tapCandidateActive = false
                }
                if (trackCandidateActive) {
                    if (!trackSwipeActive && abs(localDx) > slop && abs(localDx) > abs(localDy)) {
                        trackSwipeActive = true
                        tapCandidateActive = false
                        lastTrackTapUpTimeMs = -1L
                        onTrackPressRelease?.invoke()
                    }
                    if (trackSwipeActive) {
                        onTrackSwipeDrag?.invoke(localDx)
                    }
                    return true
                }
                if (scrollCandidateActive) {
                    if (!scrollGestureActive) {
                        if (abs(localDy) > slop && abs(localDy) > abs(localDx)) {
                            scrollGestureActive = true
                            tapCandidateActive = false
                            lastLocalY = local.y
                        }
                    }
                    if (scrollGestureActive) {
                        val deltaY = local.y - lastLocalY
                        if (deltaY != 0f) {
                            onUntimedScrollDrag?.invoke(deltaY)
                        }
                        lastLocalY = local.y
                    }
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                resetPendingTouchGestures()
                return true
            }
            MotionEvent.ACTION_UP -> {
                val vt = velocityTracker
                val localVelocityY = if (vt != null && scrollGestureActive) {
                    vt.addMovement(event)
                    vt.computeCurrentVelocity(1000, maximumFlingVelocityPx.toFloat())
                    StandbyAodPolicy.mapContainerVectorToCanvas(geometry, vt.xVelocity, vt.yVelocity).y
                } else {
                    0f
                }
                recycleVelocityTracker()
                val wasTrackSwipe = trackSwipeActive
                val wasTrackCandidate = trackCandidateActive
                val wasScrollGesture = scrollGestureActive
                val wasStopFlingTap = stopFlingOnDown
                val localDx = local.x - downLocalX
                val localDy = local.y - downLocalY
                trackCandidateActive = false
                trackSwipeActive = false
                scrollCandidateActive = false
                scrollGestureActive = false
                stopFlingOnDown = false
                if (wasTrackSwipe) {
                    tapCandidateActive = false
                    lastTapUpTimeMs = -1L
                    lastTrackTapUpTimeMs = -1L
                    onTrackSwipeRelease?.invoke(localDx)
                    return true
                }
                if (wasScrollGesture) {
                    tapCandidateActive = false
                    lastTapUpTimeMs = -1L
                    onLyricsScrollRelease?.invoke(localVelocityY)
                    return true
                }
                if (wasStopFlingTap) {
                    tapCandidateActive = false
                    lastTapUpTimeMs = -1L
                    if (wasTrackCandidate) onTrackPressRelease?.invoke()
                    onLyricsFlingStopTapUp?.invoke()
                    return true
                }
                val wasEligible = tapCandidateActive
                tapCandidateActive = false
                if (!wasEligible) {
                    if (wasTrackCandidate) onTrackPressRelease?.invoke()
                    return true
                }
                val slop = touchSlopPx.toFloat()
                if (localDx * localDx + localDy * localDy > slop * slop) {
                    if (wasTrackCandidate) onTrackPressRelease?.invoke()
                    return true
                }
                if (wasTrackCandidate) {
                    // 歌曲信息区双击播放/暂停，并消费事件绝不误触发退出 Standby。
                    lastTapUpTimeMs = -1L
                    val elapsed = event.eventTime - lastTrackTapUpTimeMs
                    val tdx = event.x - lastTrackTapUpX
                    val tdy = event.y - lastTrackTapUpY
                    val doubleSlop = doubleTapSlopPx.toFloat()
                    if (lastTrackTapUpTimeMs >= 0L &&
                        elapsed in 0L..doubleTapTimeoutMs &&
                        tdx * tdx + tdy * tdy <= doubleSlop * doubleSlop
                    ) {
                        lastTrackTapUpTimeMs = -1L
                        onTrackDoubleTap?.invoke()
                    } else {
                        lastTrackTapUpTimeMs = event.eventTime
                        lastTrackTapUpX = event.x
                        lastTrackTapUpY = event.y
                        onTrackPressRelease?.invoke()
                    }
                    return true
                }
                if (onTimedLyricTap?.invoke(event.x, event.y) == true) {
                    // 点击有效歌词行跳转进度，消费该次点击且不误触发退出 Standby。
                    lastTapUpTimeMs = -1L
                    return true
                }
                handleManualTap(event.x, event.y, event.eventTime)
                return true
            }
        }
        return true
    }

    private fun handleManualTap(x: Float, y: Float, eventTimeMs: Long) {
        when (manualExitMode) {
            RootConstants.AOD_STANDBY_MANUAL_EXIT_ANY_TAP -> {
                lastTapUpTimeMs = -1L
                onManualExitRequested?.invoke()
            }
            RootConstants.AOD_STANDBY_MANUAL_EXIT_DOUBLE_TAP -> {
                val elapsed = eventTimeMs - lastTapUpTimeMs
                val dx = x - lastTapUpX
                val dy = y - lastTapUpY
                val doubleSlop = doubleTapSlopPx.toFloat()
                if (lastTapUpTimeMs >= 0L &&
                    elapsed in 0L..doubleTapTimeoutMs &&
                    dx * dx + dy * dy <= doubleSlop * doubleSlop
                ) {
                    lastTapUpTimeMs = -1L
                    onManualExitRequested?.invoke()
                } else {
                    lastTapUpTimeMs = eventTimeMs
                    lastTapUpX = x
                    lastTapUpY = y
                }
            }
            else -> {
                lastTapUpTimeMs = -1L
                val target = coverHitTargetProvider?.invoke()
                    ?.takeIf { it.visibility == VISIBLE && it.width > 0 && it.height > 0 && it.alpha > 0.001f }
                    ?: return
                val rect = viewRectInContainer(target, this) ?: return
                if (x >= rect.left && x <= rect.right && y >= rect.top && y <= rect.bottom) {
                    onManualExitRequested?.invoke()
                }
            }
        }
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        onOverlayVisibilityChanged?.invoke(isShown && windowVisibility == VISIBLE)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        onOverlayVisibilityChanged?.invoke(visibility == VISIBLE && isShown)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val targetW = MeasureSpec.getSize(widthMeasureSpec).coerceAtLeast(1)
        val targetH = MeasureSpec.getSize(heightMeasureSpec).coerceAtLeast(1)
        val insets = lastAppliedWindowInsets ?: rootWindowInsets
        if (insets != null) {
            applyInsetsFromWindowInsets(
                insets = insets,
                targetWidth = targetW,
                targetHeight = targetH,
                allowRequestLayout = false,
            )
        } else {
            refreshResolvedOrientationAndCutouts(
                targetWidth = targetW,
                targetHeight = targetH,
                allowRequestLayout = false,
            )
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        (lastAppliedWindowInsets ?: rootWindowInsets)?.let {
            applyInsetsFromWindowInsets(
                insets = it,
                targetWidth = w,
                targetHeight = h,
                allowRequestLayout = false,
            )
        }
    }

    override fun onApplyWindowInsets(insets: WindowInsets): WindowInsets {
        lastAppliedWindowInsets = insets
        applyInsetsFromWindowInsets(insets)
        return insets
    }

    private fun applyInsetsFromWindowInsets(
        insets: WindowInsets,
        targetWidth: Int? = null,
        targetHeight: Int? = null,
        allowRequestLayout: Boolean = true,
    ) {
        val containerW = targetWidth?.takeIf { it > 0 }
            ?: width.takeIf { it > 0 }
            ?: resources.displayMetrics.widthPixels.coerceAtLeast(1)
        val containerH = targetHeight?.takeIf { it > 0 }
            ?: height.takeIf { it > 0 }
            ?: resources.displayMetrics.heightPixels.coerceAtLeast(1)
        val cutout = insets.displayCutout
        val boundLeft = cutout?.boundingRectLeft
        val boundTop = cutout?.boundingRectTop
        val isPortrait = containerW < containerH
        val statusBarTop = insets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top
        val cutoutCenterY = if (isPortrait) readSystemUiDimenFloat("cut_out_center_y") else 0f
        val statusBarPaddingTop = if (isPortrait) readSystemUiDimenPx("status_bar_padding_top") else 0
        val statusBarPaddingBottom = if (isPortrait) readSystemUiDimenPx("status_bar_padding_bottom") else 0
        val rawLeft = StandbyAodPolicy.resolveSymmetricCutoutZone(
            safeInset = cutout?.safeInsetLeft ?: 0,
            boundingOuterGap = boundLeft?.left ?: 0,
            boundingInnerEdge = boundLeft?.right ?: 0,
        )
        var rawTop = StandbyAodPolicy.resolveSymmetricCutoutZone(
            safeInset = cutout?.safeInsetTop ?: 0,
            boundingOuterGap = boundTop?.top ?: 0,
            boundingInnerEdge = boundTop?.bottom ?: 0,
            statusBarFallback = if (isPortrait) statusBarTop else 0,
            cutoutCenterPx = cutoutCenterY,
            statusBarPaddingTop = statusBarPaddingTop,
            statusBarPaddingBottom = statusBarPaddingBottom,
        )
        val rawRight = cutout?.safeInsetRight ?: 0
        val rawBottom = cutout?.safeInsetBottom ?: 0
        if (isPortrait && rawTop <= 0) {
            rawTop = StandbyAodPolicy.resolveSymmetricCutoutZone(
                safeInset = readStatusBarHeightFallback(),
                boundingOuterGap = 0,
                boundingInnerEdge = 0,
                cutoutCenterPx = cutoutCenterY,
                statusBarPaddingTop = statusBarPaddingTop,
                statusBarPaddingBottom = statusBarPaddingBottom,
            )
        }
        rawInsetLeft = rawLeft
        rawInsetTop = rawTop
        rawInsetRight = rawRight
        rawInsetBottom = rawBottom
        displayRotation = readCurrentDisplayRotation()
        val geometry = resolveCanvasGeometryForContainer(containerW, containerH)
        lastResolvedGeometry = geometry
        val resolved = StandbyAodPolicy.resolveCutoutInsetsForRotation(
            rotationDegrees = geometry.rotationDegrees,
            insetLeft = rawLeft,
            insetTop = rawTop,
            insetRight = rawRight,
            insetBottom = rawBottom,
        )
        if (resolved != landscapeCutoutInsets) {
            dispatchCutoutInsets(resolved, requestRelayout = allowRequestLayout)
        }
        var maxCornerPx = 0
        for (pos in intArrayOf(
            RoundedCorner.POSITION_TOP_LEFT,
            RoundedCorner.POSITION_TOP_RIGHT,
            RoundedCorner.POSITION_BOTTOM_LEFT,
            RoundedCorner.POSITION_BOTTOM_RIGHT,
        )) {
            val radius = insets.getRoundedCorner(pos)?.radius ?: 0
            if (radius > maxCornerPx) maxCornerPx = radius
        }
        if (maxCornerPx > 0) {
            screenCornerRadiusPx = maxCornerPx.toFloat()
        }
    }

    @SuppressLint("DiscouragedApi")
    private fun readStatusBarHeightFallback(): Int {
        val resId = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (resId > 0) resources.getDimensionPixelSize(resId) else 0
    }

    @SuppressLint("DiscouragedApi")
    private fun findSystemUiDimenId(name: String): Int {
        val pkg = context.packageName
        if (!pkg.isNullOrBlank()) {
            val id = resources.getIdentifier(name, "dimen", pkg)
            if (id > 0) return id
        }
        return if (pkg != SYSTEMUI_PACKAGE) {
            resources.getIdentifier(name, "dimen", SYSTEMUI_PACKAGE)
        } else {
            0
        }
    }

    private fun readSystemUiDimenPx(name: String): Int = runCatching {
        val id = findSystemUiDimenId(name)
        if (id > 0) resources.getDimensionPixelSize(id) else 0
    }.getOrDefault(0)

    private fun readSystemUiDimenFloat(name: String): Float = runCatching {
        val id = findSystemUiDimenId(name)
        if (id > 0) resources.getDimension(id) else 0f
    }.getOrDefault(0f)

    companion object {
        private const val SYSTEMUI_PACKAGE = "com.android.systemui"
    }
}

/** 提前移除前奏/间奏时的纯三点幽灵视图：只按冻结帧绘制圆点，不依赖文本排版、绝不闪现 `"•••"` 字面文本。 */
internal class StandbyExitingInterludeView(
    context: Context,
    private val frame: InterludeDotsFrame,
    private val dotTextSize: Float,
    private val dotColor: Int,
    private val dotsStartX: Float,
    private val dotsCenterY: Float,
    private val anchor: InterludeDotsAnchor = InterludeDotsAnchor.CENTER,
) : View(context) {
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        if (frame.groupAlpha <= 0 || frame.groupScale <= 0.001f) return
        dotPaint.color = dotColor
        dotPaint.shader = null
        drawInterludeDots(canvas, dotPaint, frame, dotTextSize, dotsStartX, dotsCenterY, anchor = anchor)
    }
}

internal class StandbyLyricsViewport(context: Context) : FrameLayout(context) {
    val exitingLayer = FrameLayout(context).apply {
        clipChildren = false
        clipToPadding = false
        isClickable = false
        isFocusable = false
    }
    private val fadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }
    private var fadeHeight = -1
    private var lastShaderTopFadeProgress = -1f
    private var lastTranslationY = 0f

    var topFadeProgress: Float = 0f
        private set

    init {
        clipChildren = false
        clipToPadding = false
        addView(exitingLayer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun updateTopFadeForTranslation(translationY: Float) {
        lastTranslationY = translationY
        val newProgress = computeTopFadeProgress(translationY, height)
        if (abs(newProgress - topFadeProgress) > 0.005f) {
            topFadeProgress = newProgress
            invalidate()
        }
    }

    private fun computeTopFadeProgress(translationY: Float, viewportHeight: Int): Float {
        if (translationY >= -1f || viewportHeight <= 0) return 0f
        val topFadePx = (viewportHeight * StandbyAodPolicy.LYRIC_TOP_FADE_FRACTION).coerceAtLeast(1f)
        return (-translationY / topFadePx).coerceIn(0f, 1f)
    }

    override fun measureChild(
        child: View,
        parentWidthMeasureSpec: Int,
        parentHeightMeasureSpec: Int,
    ) {
        if (child !is StandbyLyricsColumn) {
            super.measureChild(child, parentWidthMeasureSpec, parentHeightMeasureSpec)
            return
        }
        val viewportH = MeasureSpec.getSize(parentHeightMeasureSpec).coerceAtLeast(0)
        val trailingFraction = if (child.untimedLyricsMode) {
            StandbyAodPolicy.UNTIMED_LYRICS_TRAILING_PADDING_FRACTION
        } else {
            1f - StandbyAodPolicy.GOLDEN_READING_Y_FRACTION
        }
        child.viewportTrailingPaddingPx =
            (viewportH * trailingFraction).roundToInt().coerceAtLeast(0)
        val lp = child.layoutParams
        val childWidthMeasureSpec = getChildMeasureSpec(
            parentWidthMeasureSpec,
            paddingLeft + paddingRight,
            lp.width,
        )
        val childHeightMeasureSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
        child.measure(childWidthMeasureSpec, childHeightMeasureSpec)
    }

    override fun measureChildWithMargins(
        child: View,
        parentWidthMeasureSpec: Int,
        widthUsed: Int,
        parentHeightMeasureSpec: Int,
        heightUsed: Int,
    ) {
        if (child !is StandbyLyricsColumn) {
            super.measureChildWithMargins(
                child,
                parentWidthMeasureSpec,
                widthUsed,
                parentHeightMeasureSpec,
                heightUsed,
            )
            return
        }
        val viewportH = (MeasureSpec.getSize(parentHeightMeasureSpec) - paddingTop - paddingBottom)
            .coerceAtLeast(0)
        val trailingFraction = if (child.untimedLyricsMode) {
            StandbyAodPolicy.UNTIMED_LYRICS_TRAILING_PADDING_FRACTION
        } else {
            1f - StandbyAodPolicy.GOLDEN_READING_Y_FRACTION
        }
        child.viewportTrailingPaddingPx =
            (viewportH * trailingFraction).roundToInt().coerceAtLeast(0)
        val lp = child.layoutParams as MarginLayoutParams
        val childWidthMeasureSpec = getChildMeasureSpec(
            parentWidthMeasureSpec,
            paddingLeft + paddingRight + lp.leftMargin + lp.rightMargin + widthUsed,
            lp.width,
        )
        val childHeightMeasureSpec = MeasureSpec.makeMeasureSpec(
            (lp.topMargin + lp.bottomMargin).coerceAtLeast(0),
            MeasureSpec.UNSPECIFIED,
        )
        child.measure(childWidthMeasureSpec, childHeightMeasureSpec)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        topFadeProgress = computeTopFadeProgress(lastTranslationY, h)
    }

    override fun dispatchDraw(canvas: Canvas) {
        val w = width
        val h = height
        if (w <= 0 || h <= 0) {
            super.dispatchDraw(canvas)
            return
        }
        topFadeProgress = computeTopFadeProgress(lastTranslationY, h)
        if (fadeHeight != h || abs(lastShaderTopFadeProgress - topFadeProgress) > 0.005f) {
            fadeHeight = h
            lastShaderTopFadeProgress = topFadeProgress
            val topFade = StandbyAodPolicy.LYRIC_TOP_FADE_FRACTION
            val bottomStart = (1f - StandbyAodPolicy.LYRIC_BOTTOM_FADE_FRACTION).coerceAtLeast(topFade)
            val topEdgeAlpha = ((1f - topFadeProgress) * 255f).roundToInt().coerceIn(0, 255) shl 24
            fadePaint.shader = LinearGradient(
                0f,
                0f,
                0f,
                h.toFloat(),
                intArrayOf(
                    topEdgeAlpha,
                    0xFF000000.toInt(),
                    0xFF000000.toInt(),
                    0x00000000,
                ),
                floatArrayOf(0f, topFade, bottomStart, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        val save = canvas.saveLayer(0f, 0f, w.toFloat(), h.toFloat(), null)
        canvas.clipRect(0f, 0f, w.toFloat(), h.toFloat())
        super.dispatchDraw(canvas)
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), fadePaint)
        canvas.restoreToCount(save)
    }
}

internal class StandbyLyricsColumn(
    context: Context,
) : LinearLayout(context) {
    internal var viewportTrailingPaddingPx: Int = 0
    internal var untimedLyricsMode: Boolean = false

    init {
        orientation = VERTICAL
        clipChildren = false
        clipToPadding = false
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        if (viewportTrailingPaddingPx > 0) {
            setMeasuredDimension(measuredWidth, measuredHeight + viewportTrailingPaddingPx)
        }
    }
}

/**
 * 亮屏锁屏 Standby 局部 HDR 唯一准入判定：
 * - 任一条件缺失、未知或为 false 时一律返回 false；
 * - 仅允许：锁屏已锁定、未解锁/未 goingAway、`interactive=true`、显示器 `STATE_ON`、
 *   非 `fullAod`、非 doze/息屏（`!aodActive`）、非充电非锁屏（`!chargingWakeStandby`）、且处于 `manualLockScreenStandby`。
 */
internal fun isStandbyHdrDisplayStateAllowed(
    manualLockScreenStandby: Boolean,
    interactive: Boolean,
    fullAod: Boolean,
    aodActive: Boolean,
    chargingWakeStandby: Boolean,
    keyguardLocked: Boolean?,
    keyguardGoingAway: Boolean,
    displayState: Int?,
): Boolean = manualLockScreenStandby &&
    interactive &&
    !fullAod &&
    !aodActive &&
    !chargingWakeStandby &&
    keyguardLocked == true &&
    !keyguardGoingAway &&
    displayState == Display.STATE_ON

internal fun computeStandbyGlyphTopInsetPx(
    paint: Paint,
    sampleText: String,
    textSizePx: Float,
    includeTitleCap: Boolean = true,
): Float {
    val safeSample = sampleText.ifEmpty { "H国" }
    val textBounds = Rect()
    paint.getTextBounds(safeSample, 0, safeSample.length, textBounds)
    val effectiveTop = if (includeTitleCap) {
        val capBounds = Rect()
        paint.getTextBounds("H国", 0, 2, capBounds)
        when {
            textBounds.top < 0 && capBounds.top < 0 -> minOf(capBounds.top, textBounds.top)
            textBounds.top < 0 -> textBounds.top
            else -> capBounds.top
        }
    } else {
        textBounds.top
    }
    return StandbyAodPolicy.computeGlyphTopInset(
        ascent = paint.fontMetrics.ascent,
        glyphBoundsTop = effectiveTop,
        textSizePx = textSizePx,
    ).toFloat()
}

internal class StandbyMinimalClockRowLayout(
    context: Context,
    private val density: Float,
    private val clockTimeView: TextView,
    private val metaColumn: LinearLayout,
) : LinearLayout(context) {
    internal var isPortraitLayout: Boolean = false
    internal var metaPlacedBelow: Boolean = false
        private set
    internal var clockTopInkInsetPx: Float = 0f
        private set
    internal var clockFitScale: Float = 1f

    init {
        orientation = HORIZONTAL
        gravity = Gravity.BOTTOM
        clipChildren = false
        clipToPadding = false
    }

    private fun computeClockTopInkInsetPx(): Float {
        if (clockTimeView.visibility != View.VISIBLE || clockTimeView.text.isNullOrEmpty()) return 0f
        return computeStandbyGlyphTopInsetPx(
            paint = clockTimeView.paint,
            sampleText = clockTimeView.text?.toString().orEmpty().ifEmpty { "00:00" },
            textSizePx = clockTimeView.textSize,
            includeTitleCap = false,
        )
    }

    internal fun measureNaturalClockWidthPx(): Float {
        if (clockTimeView.visibility == View.GONE) return 0f
        clockTimeView.measure(
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
        )
        return clockTimeView.measuredWidth.toFloat()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (isPortraitLayout) {
            // 竖屏方案 A：日期（及其右侧通知图标）位于大时钟正上方，整体左对齐。
            metaPlacedBelow = false
            clockTopInkInsetPx = 0f
            val width = MeasureSpec.getSize(widthMeasureSpec).coerceAtLeast(1)
            val hasClock = clockTimeView.visibility != View.GONE
            val hasMeta = metaColumn.visibility != View.GONE
            var clockH = 0
            if (hasClock) {
                // 窄屏缩放时按自然宽度测量，防止预先折行或裁切后再二次缩放。
                val clockWidthSpec = if (clockFitScale < 0.999f) {
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
                } else {
                    MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST)
                }
                clockTimeView.measure(
                    clockWidthSpec,
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
                )
                clockH = (clockTimeView.measuredHeight * clockFitScale).roundToInt()
            }
            var metaH = 0
            if (hasMeta) {
                metaColumn.measure(
                    MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
                )
                metaH = metaColumn.measuredHeight
            }
            val gap = if (hasClock && hasMeta) {
                (StandbyNoLyricPolicy.PORTRAIT_NO_LYRIC_DATE_TO_CLOCK_GAP_DP * density).roundToInt()
            } else 0
            setMeasuredDimension(width, metaH + gap + clockH)
            return
        }
        val width = MeasureSpec.getSize(widthMeasureSpec).coerceAtLeast(1)
        val hasClock = clockTimeView.visibility != View.GONE
        val hasMeta = metaColumn.visibility != View.GONE
        val gapPx = (StandbyNoLyricPolicy.MINIMAL_CLOCK_TO_META_GAP_DP * density).roundToInt()
        val minMetaW = (StandbyNoLyricPolicy.MINIMAL_LANDSCAPE_MIN_META_WIDTH_DP * density).roundToInt()
        val belowGapPx = (StandbyNoLyricPolicy.MINIMAL_LANDSCAPE_META_BELOW_GAP_DP * density).roundToInt()

        var clockW = 0
        var clockH = 0
        if (hasClock) {
            clockTimeView.measure(
                MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST),
                MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
            )
            clockW = clockTimeView.measuredWidth
            clockH = clockTimeView.measuredHeight
            clockTopInkInsetPx = computeClockTopInkInsetPx()
        } else {
            clockTopInkInsetPx = 0f
        }
        val scaledClockW = (clockW * clockFitScale).roundToInt()
        val scaledClockH = (clockH * clockFitScale).roundToInt()
        val visibleClockH = (scaledClockH - clockTopInkInsetPx * clockFitScale).roundToInt().coerceAtLeast(0)

        var metaH = 0
        if (hasMeta) {
            val leftRoom = (width - scaledClockW - if (hasClock) gapPx else 0).coerceAtLeast(0)
            if (hasClock && leftRoom < minMetaW) {
                metaPlacedBelow = true
                metaColumn.measure(
                    MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
                )
                metaH = metaColumn.measuredHeight
            } else {
                metaPlacedBelow = false
                val maxMetaW = if (hasClock) leftRoom else width
                metaColumn.measure(
                    MeasureSpec.makeMeasureSpec(maxMetaW, MeasureSpec.AT_MOST),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
                )
                metaH = metaColumn.measuredHeight
            }
        } else {
            metaPlacedBelow = false
        }

        val totalH = when {
            !hasClock && !hasMeta -> 0
            metaPlacedBelow -> visibleClockH + belowGapPx + metaH
            else -> maxOf(visibleClockH, metaH)
        }
        setMeasuredDimension(width, totalH)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        if (isPortraitLayout) {
            val hasClock = clockTimeView.visibility != View.GONE
            val hasMeta = metaColumn.visibility != View.GONE
            var y = 0
            if (hasMeta) {
                val mw = metaColumn.measuredWidth
                val mh = metaColumn.measuredHeight
                metaColumn.layout(0, 0, mw, mh)
                y = mh
                if (hasClock) {
                    y += (StandbyNoLyricPolicy.PORTRAIT_NO_LYRIC_DATE_TO_CLOCK_GAP_DP * density).roundToInt()
                }
            }
            if (hasClock) {
                val cw = clockTimeView.measuredWidth
                val ch = clockTimeView.measuredHeight
                clockTimeView.layout(0, y, cw, y + ch)
                clockTimeView.pivotX = 0f
                clockTimeView.pivotY = 0f
                clockTimeView.scaleX = clockFitScale
                clockTimeView.scaleY = clockFitScale
            }
            return
        }
        val width = (r - l).coerceAtLeast(1)
        val hasClock = clockTimeView.visibility != View.GONE
        val hasMeta = metaColumn.visibility != View.GONE
        val gapPx = (StandbyNoLyricPolicy.MINIMAL_CLOCK_TO_META_GAP_DP * density).roundToInt()
        val belowGapPx = (StandbyNoLyricPolicy.MINIMAL_LANDSCAPE_META_BELOW_GAP_DP * density).roundToInt()

        var clockLeft = width
        var clockVisualBottom = 0
        if (hasClock) {
            val cw = clockTimeView.measuredWidth
            val ch = clockTimeView.measuredHeight
            val topInset = clockTopInkInsetPx.roundToInt()
            // 布局顶边上移 topInset，使数字墨迹顶端严格落在容器 y=0（即静态封面顶边）。
            val ct = -topInset
            clockLeft = (width - cw).coerceAtLeast(0)
            clockTimeView.layout(clockLeft, ct, width, ct + ch)
            val scaledClockW = (cw * clockFitScale).roundToInt()
            val scaledClockH = ((ch - clockTopInkInsetPx) * clockFitScale).roundToInt().coerceAtLeast(0)
            clockLeft = (width - scaledClockW).coerceAtLeast(0)
            clockVisualBottom = scaledClockH
        }
        if (hasMeta) {
            val mw = metaColumn.measuredWidth
            val mh = metaColumn.measuredHeight
            if (metaPlacedBelow) {
                val mt = clockVisualBottom + belowGapPx
                metaColumn.layout((width - mw).coerceAtLeast(0), mt, width, mt + mh)
            } else {
                val mr = if (hasClock) (clockLeft - gapPx).coerceAtLeast(mw) else width
                val ml = (mr - mw).coerceAtLeast(0)
                // 用数字墨迹高度居中，避免字体下行留白把日期与图标推低。
                val ink = Rect()
                val text = clockTimeView.text.toString()
                clockTimeView.paint.getTextBounds(text, 0, text.length, ink)
                val inkHeight = if (hasClock && ink.height() > 0) ink.height() * clockFitScale else clockVisualBottom.toFloat()
                val date = metaColumn.getChildAt(0) as? TextView
                val dateInset = if (date != null && date.visibility == View.VISIBLE && date.baseline >= 0) {
                    date.paint.getTextBounds(date.text.toString(), 0, date.text.length, ink)
                    (date.baseline + ink.top).coerceAtLeast(0)
                } else 0
                val mt = if (hasClock) ((inkHeight - mh - dateInset) / 2f).roundToInt() else 0
                metaColumn.layout(ml, mt, mr, mt + mh)
            }
        }
    }
}

internal class StandbyMinimalContainerLayout(
    context: Context,
    private val density: Float,
    private val clockRow: StandbyMinimalClockRowLayout,
    private val bottomGroup: LinearLayout,
    private val trackRow: View,
    private val progressView: View,
    private val nextSongView: View,
) : LinearLayout(context) {
    private var isPortraitLayout: Boolean = false
    internal var lastSafeTopPx: Float = 0f
        private set
    internal var lastSafeBottomPx: Float = 0f
        private set
    internal var lastClockGroupBottomPx: Float = 0f
        private set
    internal var lastBottomGroupTopPx: Float = 0f
        private set
    internal var lastClockFitScale: Float = 1f
        private set
    private var hasTrackRow: Boolean = true
    private var hasProgress: Boolean = false
    private var hasNextSong: Boolean = false
    /** 竖屏方案 A：信息块内容顶端（contentRow 坐标），NaN 表示沿用原居中布局。 */
    internal var portraitPlanInfoTopInRow: Float = Float.NaN

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_VERTICAL
        clipChildren = false
        clipToPadding = false
    }

    fun updateLandscapeBounds(
        isPortrait: Boolean,
        safeTopPx: Float,
        safeBottomPx: Float,
    ) {
        isPortraitLayout = isPortrait
        clockRow.isPortraitLayout = isPortrait
        lastSafeTopPx = safeTopPx
        lastSafeBottomPx = safeBottomPx
    }

    fun updateBottomGroupSpacing(
        isPortrait: Boolean,
        hasClockRow: Boolean,
        hasTrackRow: Boolean,
        hasProgress: Boolean,
        hasNextSong: Boolean,
    ) {
        this.hasTrackRow = hasTrackRow
        this.hasProgress = hasProgress
        this.hasNextSong = hasNextSong
        val lp = bottomGroup.layoutParams as? LayoutParams
        if (lp != null) {
            val targetTop = if (isPortrait && hasClockRow) {
                (StandbyNoLyricPolicy.MINIMAL_CLOCK_TO_TRACK_GAP_PORTRAIT_DP * density).roundToInt()
            } else {
                0
            }
            if (lp.topMargin != targetTop) {
                lp.topMargin = targetTop
                bottomGroup.layoutParams = lp
            }
        }
    }

    private fun applyBottomGaps(scale: Float) {
        val minGapPx = (2f * density).roundToInt()
        val progTop = if (hasTrackRow && hasProgress) {
            ((StandbyNoLyricPolicy.MINIMAL_TRACK_TO_PROGRESS_GAP_DP * density) * scale)
                .roundToInt().coerceAtLeast(minGapPx)
        } else {
            0
        }
        val nextTop = if ((hasTrackRow || hasProgress) && hasNextSong) {
            ((StandbyNoLyricPolicy.NEXT_SONG_PREVIEW_TOP_GAP_DP * density) * scale)
                .roundToInt().coerceAtLeast(minGapPx)
        } else {
            0
        }
        (progressView.layoutParams as? LayoutParams)?.let { lp ->
            lp.topMargin = progTop
        }
        (nextSongView.layoutParams as? LayoutParams)?.let { lp ->
            lp.topMargin = nextTop
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec).coerceAtLeast(1)
        val height = MeasureSpec.getSize(heightMeasureSpec).coerceAtLeast(1)
        if (isPortraitLayout) {
            // 竖屏窄屏自适应防裁切：先按 scale=1 测量自然宽度，仅当超出可用宽度时缩小，绝不放大。
            val naturalClockW = if (clockRow.visibility != View.GONE) {
                clockRow.clockFitScale = 1f
                clockRow.measureNaturalClockWidthPx()
            } else {
                0f
            }
            val fit = if (naturalClockW > width && width > 0) {
                (width.toFloat() / naturalClockW).coerceIn(
                    StandbyNoLyricPolicy.MINIMAL_PORTRAIT_CLOCK_MIN_SCALE,
                    1f,
                )
            } else {
                1f
            }
            lastClockFitScale = fit
            clockRow.clockFitScale = fit
            applyBottomGaps(1f)
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            return
        }
        val safeTop = lastSafeTopPx.coerceIn(0f, height.toFloat())
        val safeBottom = lastSafeBottomPx.coerceIn(safeTop + 1f, height.toFloat())
        val availableH = (safeBottom - safeTop).coerceAtLeast(1f)
        val minGroupGapPx = (StandbyNoLyricPolicy.MINIMAL_LANDSCAPE_MIN_GROUP_GAP_DP * density)

        val wSpec = MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY)
        val hUnSpec = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)

        lastClockFitScale = 1f
        clockRow.clockFitScale = 1f
        if (clockRow.visibility != View.GONE) {
            clockRow.measure(wSpec, hUnSpec)
        }
        applyBottomGaps(1f)
        if (bottomGroup.visibility != View.GONE) {
            bottomGroup.measure(wSpec, hUnSpec)
        }
        var clockH = if (clockRow.visibility != View.GONE) clockRow.measuredHeight.toFloat() else 0f
        var bottomH = if (bottomGroup.visibility != View.GONE) bottomGroup.measuredHeight.toFloat() else 0f
        val needGap = clockH > 0f && bottomH > 0f

        if (needGap && clockH + minGroupGapPx + bottomH > availableH) {
            // 短屏第一档：先等比压缩底部组内部间距（最低 2dp），保留完整大时钟。
            val gapBudget = (availableH - clockH - minGroupGapPx).coerceAtLeast(1f)
            val gapRatio = (gapBudget / bottomH).coerceIn(0f, 1f)
            applyBottomGaps(gapRatio)
            bottomGroup.measure(wSpec, hUnSpec)
            bottomH = bottomGroup.measuredHeight.toFloat()
        }
        if (needGap && clockH + minGroupGapPx + bottomH > availableH) {
            // 短屏第二档：仍不足则按安全比例缩小大时钟，顶部墨迹保持与 safeTop 对齐，严禁重叠。
            val targetClockBudget = (availableH - bottomH - minGroupGapPx).coerceAtLeast(1f)
            val fit = (targetClockBudget / clockH).coerceIn(
                StandbyNoLyricPolicy.MINIMAL_LANDSCAPE_CLOCK_MIN_SCALE,
                1f,
            )
            lastClockFitScale = fit
            clockRow.clockFitScale = fit
            clockRow.measure(wSpec, hUnSpec)
            clockH = clockRow.measuredHeight.toFloat()
        }
        lastClockGroupBottomPx = safeTop + clockH
        lastBottomGroupTopPx = (safeBottom - bottomH).coerceAtLeast(
            if (needGap) lastClockGroupBottomPx + minGroupGapPx else safeTop,
        )
        setMeasuredDimension(width, height)
    }

    internal fun portraitContentHeightPx(): Float {
        var total = 0f
        if (clockRow.visibility != View.GONE) total += clockRow.measuredHeight
        if (bottomGroup.visibility != View.GONE) {
            total += bottomGroup.measuredHeight + ((bottomGroup.layoutParams as? LayoutParams)?.topMargin ?: 0)
        }
        return total
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        if (isPortraitLayout) {
            val infoTop = portraitPlanInfoTopInRow
            if (infoTop.isNaN()) {
                super.onLayout(changed, l, t, r, b)
                return
            }
            // 方案 A：信息块顶端对齐到计算出的 infoTop（容器本身仍与 rightPanel 同界，保持进退场缩放锚点一致）。
            val width = (r - l).coerceAtLeast(1)
            var y = (infoTop - t).roundToInt()
            if (clockRow.visibility != View.GONE) {
                val h = clockRow.measuredHeight
                clockRow.layout(0, y, width, y + h)
                y += h
            }
            lastClockGroupBottomPx = y.toFloat()
            if (bottomGroup.visibility != View.GONE) {
                y += (bottomGroup.layoutParams as? LayoutParams)?.topMargin ?: 0
                val h = bottomGroup.measuredHeight
                bottomGroup.layout(0, y, width, y + h)
                lastBottomGroupTopPx = y.toFloat()
            }
            return
        }
        val width = (r - l).coerceAtLeast(1)
        val height = (b - t).coerceAtLeast(1)
        val safeTop = lastSafeTopPx.coerceIn(0f, height.toFloat())
        val safeBottom = lastSafeBottomPx.coerceIn(safeTop + 1f, height.toFloat())
        val minGroupGapPx = (StandbyNoLyricPolicy.MINIMAL_LANDSCAPE_MIN_GROUP_GAP_DP * density)

        val clockH = if (clockRow.visibility != View.GONE) clockRow.measuredHeight else 0
        val clockTop = safeTop.roundToInt()
        if (clockRow.visibility != View.GONE) {
            clockRow.layout(0, clockTop, width, clockTop + clockH)
        }
        lastClockGroupBottomPx = (clockTop + clockH).toFloat()

        if (bottomGroup.visibility != View.GONE) {
            val bottomH = bottomGroup.measuredHeight
            val bottomEdge = safeBottom.roundToInt()
            val minTop = if (clockH > 0) (clockTop + clockH + minGroupGapPx).roundToInt() else safeTop.roundToInt()
            val bottomTop = (bottomEdge - bottomH).coerceAtLeast(minTop)
            bottomGroup.layout(0, bottomTop, width, bottomTop + bottomH)
            lastBottomGroupTopPx = bottomTop.toFloat()
        } else {
            lastBottomGroupTopPx = safeBottom
        }
    }
}

internal class StandbyContentRow(
    context: Context,
    private val rightPanel: LinearLayout,
    private val density: Float,
    private val minimalContainer: View? = null,
) : ViewGroup(context) {
    var beforePanelMeasure: ((Boolean) -> Unit)? = null
    var afterPanelsLayout: (() -> Unit)? = null
    private var cutoutInsets = StandbyLandscapeCutoutInsets(0, 0, 0, 0)
    private var fullHeightFraction: Float = 0f
    private var coverAspectRatio: Float = 1f
    private var isAnimatedCoverSource: Boolean? = null
    private var layoutMetricsOverride: StandbyLayoutMetrics? = null
    private var lastMetrics: StandbyLayoutMetrics? = null
    internal val lastMetricsForTest: StandbyLayoutMetrics? get() = lastMetrics
    private var portraitNoLyricFraction: Float = 0f

    fun setLayoutMetricsOverride(override: StandbyLayoutMetrics?) {
        layoutMetricsOverride = override
        lastMetrics = override
        requestLayout()
    }

    fun setPortraitNoLyricFraction(fraction: Float) {
        val f = fraction.coerceIn(0f, 1f)
        if (abs(f - portraitNoLyricFraction) <= 0.0005f) return
        portraitNoLyricFraction = f
        requestLayout()
    }

    internal val portraitNoLyricFractionForTest: Float get() = portraitNoLyricFraction

    private fun resolvePortraitNoLyricInfoTop(metrics: StandbyLayoutMetrics, height: Int): Float {
        val mc = minimalContainer as? StandbyMinimalContainerLayout ?: return Float.NaN
        val plan = StandbyNoLyricPolicy.resolvePortraitNoLyricPlanA(
            metrics = metrics,
            canvasHeight = height.toFloat(),
            density = density,
            fullHeightFraction = fullHeightFraction,
            planFraction = portraitNoLyricFraction,
            infoHeightPx = mc.portraitContentHeightPx(),
            cutoutTop = cutoutInsets.top.toFloat(),
            cutoutBottom = cutoutInsets.bottom.toFloat(),
        )
        val infoTop = plan?.infoTop ?: Float.NaN
        mc.portraitPlanInfoTopInRow = infoTop
        return infoTop
    }

    init {
        clipChildren = false
        clipToPadding = false
        addView(rightPanel, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        if (minimalContainer != null) {
            addView(minimalContainer, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }
    }

    fun updateCutoutInsets(
        insets: StandbyLandscapeCutoutInsets,
        requestRelayout: Boolean = true,
    ) {
        if (cutoutInsets == insets) return
        cutoutInsets = insets
        lastMetrics = null
        if (requestRelayout) {
            requestLayout()
        }
    }

    fun setFullHeightCover(enabled: Boolean) {
        setFullHeightFraction(if (enabled) 1f else 0f)
    }

    fun setFullHeightFraction(fraction: Float) {
        val clamped = fraction.coerceIn(0f, 1f)
        if (clamped == fullHeightFraction ||
            (clamped > 0f && clamped < 1f && abs(fullHeightFraction - clamped) <= 0.001f)
        ) {
            return
        }
        fullHeightFraction = clamped
        lastMetrics = null
        requestLayout()
    }

    fun setCoverAspectRatio(aspectRatio: Float) {
        setCoverGeometry(aspectRatio, isAnimatedCoverSource)
    }

    fun setCoverGeometry(aspectRatio: Float, isAnimatedSource: Boolean?) {
        val safe = aspectRatio.takeIf { it.isFinite() && it >= 0.01f } ?: 1f
        if (abs(coverAspectRatio - safe) <= 0.001f && isAnimatedCoverSource == isAnimatedSource) return
        coverAspectRatio = safe
        isAnimatedCoverSource = isAnimatedSource
        lastMetrics = null
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec).coerceAtLeast(1)
        val height = MeasureSpec.getSize(heightMeasureSpec).coerceAtLeast(1)
        val metrics = layoutMetricsOverride ?: StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = width.toFloat(),
            canvasHeight = height.toFloat(),
            cutoutLeft = cutoutInsets.left.toFloat(),
            cutoutRight = cutoutInsets.right.toFloat(),
            density = density,
            fullHeightFraction = fullHeightFraction,
            coverAspectRatio = coverAspectRatio,
            cutoutTop = cutoutInsets.top.toFloat(),
            cutoutBottom = cutoutInsets.bottom.toFloat(),
            isAnimatedCoverSource = isAnimatedCoverSource,
        )
        lastMetrics = metrics
        beforePanelMeasure?.invoke(metrics.isPortraitLayout)
        val rightLeft = metrics.rightPanelLeft.roundToInt()
        val rightTop = metrics.rightPanelTop.roundToInt()
        val rightRight = metrics.rightPanelRight.roundToInt().coerceAtLeast(rightLeft + 1)
        val rightBottom = metrics.rightPanelBottom.roundToInt().coerceAtLeast(rightTop + 1)
        rightPanel.measure(
            MeasureSpec.makeMeasureSpec(rightRight - rightLeft, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(rightBottom - rightTop, MeasureSpec.EXACTLY),
        )
        minimalContainer?.let { mc ->
            if (mc is StandbyMinimalContainerLayout) {
                val bounds = StandbyNoLyricPolicy.resolveLandscapeMinimalSafeBounds(metrics, fullHeightFraction)
                mc.updateLandscapeBounds(
                    isPortrait = metrics.isPortraitLayout,
                    safeTopPx = bounds.topOffsetPx,
                    safeBottomPx = bounds.bottomOffsetPx,
                )
            }
            mc.measure(
                MeasureSpec.makeMeasureSpec(rightRight - rightLeft, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(rightBottom - rightTop, MeasureSpec.EXACTLY),
            )
            resolvePortraitNoLyricInfoTop(metrics, height)
        }
        setMeasuredDimension(width, height)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val width = (r - l).coerceAtLeast(1)
        val height = (b - t).coerceAtLeast(1)
        val metrics = layoutMetricsOverride ?: lastMetrics ?: StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = width.toFloat(),
            canvasHeight = height.toFloat(),
            cutoutLeft = cutoutInsets.left.toFloat(),
            cutoutRight = cutoutInsets.right.toFloat(),
            density = density,
            fullHeightFraction = fullHeightFraction,
            coverAspectRatio = coverAspectRatio,
            cutoutTop = cutoutInsets.top.toFloat(),
            cutoutBottom = cutoutInsets.bottom.toFloat(),
            isAnimatedCoverSource = isAnimatedCoverSource,
        ).also { lastMetrics = it }
        val rightLeft = metrics.rightPanelLeft.roundToInt()
        val rightTop = metrics.rightPanelTop.roundToInt()
        val rightRight = metrics.rightPanelRight.roundToInt().coerceAtLeast(rightLeft + 1)
        val rightBottom = metrics.rightPanelBottom.roundToInt().coerceAtLeast(rightTop + 1)
        val panelW = rightRight - rightLeft
        val panelH = rightBottom - rightTop
        if (rightPanel.measuredWidth != panelW || rightPanel.measuredHeight != panelH) {
            rightPanel.measure(
                MeasureSpec.makeMeasureSpec(panelW, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(panelH, MeasureSpec.EXACTLY),
            )
        }
        minimalContainer?.let { mc ->
            if (mc is StandbyMinimalContainerLayout) {
                val bounds = StandbyNoLyricPolicy.resolveLandscapeMinimalSafeBounds(metrics, fullHeightFraction)
                mc.updateLandscapeBounds(
                    isPortrait = metrics.isPortraitLayout,
                    safeTopPx = bounds.topOffsetPx,
                    safeBottomPx = bounds.bottomOffsetPx,
                )
            }
            if (mc.measuredWidth != panelW || mc.measuredHeight != panelH) {
                mc.measure(
                    MeasureSpec.makeMeasureSpec(panelW, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(panelH, MeasureSpec.EXACTLY),
                )
            }
            resolvePortraitNoLyricInfoTop(metrics, height)
        }
        rightPanel.layout(rightLeft, rightTop, rightRight, rightBottom)
        minimalContainer?.layout(rightLeft, rightTop, rightRight, rightBottom)
        afterPanelsLayout?.invoke()
    }
}

private class StandbyLyricItemView(
    context: Context,
    private val density: Float,
) : LinearLayout(context) {

    var animatingVisual: Boolean = false

    fun cancelVisualAnimation() {
        if (animatingVisual) {
            animatingVisual = false
            animate().setUpdateListener(null).cancel()
        }
    }

    /** 设置行容器透明度并同步翻译/发音子行的补偿透明度，保证最终渲染透明度稳定为未唱亮度。 */
    fun setVisualAlpha(newAlpha: Float) {
        alpha = newAlpha
        syncSecondaryRowAlpha(newAlpha)
    }

    fun syncSecondaryRowAlpha(itemAlpha: Float = alpha) {
        val childAlpha = StandbyAodPolicy.translationChildAlpha(itemAlpha)
        translation?.alpha = childAlpha
        overlappingTranslation?.alpha = childAlpha
        backingTranslation?.alpha = childAlpha
        overlappingBackingTranslation?.alpha = childAlpha
    }

    val main = AodWordSyncTextView(context).apply {
        includeFontPadding = false
        standbyWordMotion = true
        standbyBackgroundRow = false
    }
    private var translation: TextView? = null
    private var backing: AodWordSyncTextView? = null
    private var backingTranslation: TextView? = null
    private var overlappingMain: AodWordSyncTextView? = null
    private var overlappingTranslation: TextView? = null
    private var overlappingBacking: AodWordSyncTextView? = null
    private var overlappingBackingTranslation: TextView? = null

    /** 缩放锚点所在的对齐边：LEFT → pivotX=0，RIGHT → width，CENTER → width/2；间奏行按对齐方式锚定对应边界或中心。 */
    var scaleAnchorAlignment: AodLyricAlignment = AodLyricAlignment.LEFT
        private set

    var isInterludeRow: Boolean = false
        private set

    var isNextSongPreviewRow: Boolean = false
        private set

    init {
        orientation = VERTICAL
        clipChildren = false
        clipToPadding = false
        val bleedX = (StandbyAodPolicy.LYRIC_BLUR_BLEED_X_DP * density).roundToInt()
        val bleedY = (StandbyAodPolicy.LYRIC_BLUR_BLEED_Y_DP * density).roundToInt()
        setPadding(bleedX, bleedY, bleedX, bleedY)
    }

    private fun createPlainTextView(): TextView = TextView(context).apply { includeFontPadding = false }

    private fun createWordSyncTextView(isBackground: Boolean): AodWordSyncTextView =
        AodWordSyncTextView(context).apply {
            includeFontPadding = false
            standbyWordMotion = true
            standbyBackgroundRow = isBackground
        }

    private fun bindLazyRow(
        current: TextView?,
        create: () -> TextView,
        assign: (TextView) -> Unit,
        text: String,
        alignment: AodLyricAlignment,
        sizeSp: Float,
        typeface: Typeface,
        color: Int,
    ) {
        if (text.isBlank()) {
            if (current != null) {
                current.visibility = GONE
                if (current.text.isNotEmpty()) current.text = ""
            }
            return
        }
        val view = current ?: create().also(assign)
        setOptionalRow(view, text, alignment, sizeSp, typeface, color)
    }

    @SuppressLint("RtlHardcoded")
    fun bindContent(
        prepared: StandbyPreparedLine,
        swapTranslation: Boolean,
        mainSizeSp: Float,
        backingSizeSp: Float,
        translationSizeSp: Float,
        backingTranslationSizeSp: Float,
        mainTypeface: Typeface,
        secondaryTypeface: Typeface,
    ) {
        val content = prepared.content
        isInterludeRow = prepared.isInterlude
        isNextSongPreviewRow = prepared.isNextSongPreview
        scaleAnchorAlignment = if (prepared.isNextSongPreview) content.nextAlignment else content.mainAlignment
        updateScalePivot()
        setOptionalRow(main, content.main, content.mainAlignment, mainSizeSp, mainTypeface, 0xFFFFFFFF.toInt())
        val translationText = if (prepared.isNextSongPreview) content.next else content.translation
        val translationAlignment = if (prepared.isNextSongPreview) content.nextAlignment else content.mainAlignment
        bindLazyRow(
            current = translation,
            create = ::createPlainTextView,
            assign = { translation = it },
            text = translationText,
            alignment = translationAlignment,
            sizeSp = translationSizeSp,
            typeface = secondaryTypeface,
            color = 0xFFFFFFFF.toInt(),
        )
        bindLazyRow(
            current = backing,
            create = { createWordSyncTextView(isBackground = true) },
            assign = { backing = it as AodWordSyncTextView },
            text = content.backing,
            alignment = content.backingAlignment,
            sizeSp = backingSizeSp,
            typeface = mainTypeface,
            color = StandbyAodPolicy.BACKING_TEXT_COLOR_ARGB,
        )
        bindLazyRow(
            current = backingTranslation,
            create = ::createPlainTextView,
            assign = { backingTranslation = it },
            text = content.backingTranslation,
            alignment = content.backingAlignment,
            sizeSp = backingTranslationSizeSp,
            typeface = secondaryTypeface,
            color = StandbyAodPolicy.BACKING_TEXT_COLOR_ARGB,
        )
        bindLazyRow(
            current = overlappingMain,
            create = { createWordSyncTextView(isBackground = false) },
            assign = { overlappingMain = it as AodWordSyncTextView },
            text = content.overlappingMain,
            alignment = content.overlappingAlignment,
            sizeSp = mainSizeSp,
            typeface = mainTypeface,
            color = 0xFFFFFFFF.toInt(),
        )
        bindLazyRow(
            current = overlappingTranslation,
            create = ::createPlainTextView,
            assign = { overlappingTranslation = it },
            text = content.overlappingTranslation,
            alignment = content.overlappingAlignment,
            sizeSp = translationSizeSp,
            typeface = secondaryTypeface,
            color = 0xFFFFFFFF.toInt(),
        )
        bindLazyRow(
            current = overlappingBacking,
            create = { createWordSyncTextView(isBackground = true) },
            assign = { overlappingBacking = it as AodWordSyncTextView },
            text = content.overlappingBacking,
            alignment = content.overlappingBackingAlignment,
            sizeSp = backingSizeSp,
            typeface = mainTypeface,
            color = StandbyAodPolicy.BACKING_TEXT_COLOR_ARGB,
        )
        bindLazyRow(
            current = overlappingBackingTranslation,
            create = ::createPlainTextView,
            assign = { overlappingBackingTranslation = it },
            text = content.overlappingBackingTranslation,
            alignment = content.overlappingBackingAlignment,
            sizeSp = backingTranslationSizeSp,
            typeface = secondaryTypeface,
            color = StandbyAodPolicy.BACKING_TEXT_COLOR_ARGB,
        )
        syncSecondaryRowAlpha(alpha)

        val desiredViews = ArrayList<TextView>(4)
        AodMediaLyricPolicy.orderedLyricRows(swapTranslation).forEach { row ->
            val view = viewForRow(row)
            if (view != null && view.visibility == VISIBLE) {
                desiredViews += view
            }
        }
        val lineGap = (StandbyAodPolicy.LYRIC_INNER_LINE_GAP_DP * density).roundToInt()
        val groupGap = (StandbyAodPolicy.LYRIC_GROUP_GAP_DP * density).roundToInt()
        val firstVisible = desiredViews.firstOrNull()
        val firstBacking = desiredViews.firstOrNull { it === backing || it === backingTranslation }
        val primaryVisible = (if (main.visibility == VISIBLE) 1 else 0) +
            (if (translation?.visibility == VISIBLE) 1 else 0)
        val needsSync = childCount != desiredViews.size ||
            (0 until childCount).any { getChildAt(it) !== desiredViews[it] }
        if (needsSync) {
            if (childCount > 0) removeAllViews()
            desiredViews.forEach { view ->
                val lp = (view.layoutParams as? LayoutParams)
                    ?: LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                lp.topMargin = when {
                    view === firstVisible -> 0
                    view === firstBacking && primaryVisible > 1 -> groupGap
                    else -> lineGap
                }
                addView(view, lp)
            }
        } else {
            desiredViews.forEach { view ->
                val lp = view.layoutParams as? LayoutParams ?: return@forEach
                val margin = when {
                    view === firstVisible -> 0
                    view === firstBacking && primaryVisible > 1 -> groupGap
                    else -> lineGap
                }
                if (lp.topMargin != margin) {
                    lp.topMargin = margin
                    view.layoutParams = lp
                }
            }
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        super.onLayout(changed, l, t, r, b)
        updateScalePivot()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateScalePivot()
    }

    private fun updateScalePivot() {
        pivotX = if (isInterludeRow) {
            (main.left + main.resolveInterludeDotsAnchorX()).coerceIn(0f, width.toFloat().coerceAtLeast(0f))
        } else {
            StandbyAodPolicy.scalePivotX(scaleAnchorAlignment, width)
        }
        pivotY = if (isInterludeRow && main.height > 0) {
            main.top + main.extendedPaddingTop + (main.layout?.height?.div(2f) ?: (main.height / 2f))
        } else {
            height / 2f
        }
    }

    /** 冻结间奏三点用于退场/提前移除（绝不回落为字面文本 `"•••"`），返回冻结时的三点帧。 */
    fun freezeForExit(): InterludeDotsFrame? {
        val frame = main.freezeInterludeForExit()
        backing?.let { it.bindWordSync("standby_backing", it.text.toString(), null, null, false) {} }
        overlappingMain?.let {
            it.bindWordSync("standby_overlapping_main", it.text.toString(), null, null, false) {}
        }
        overlappingBacking?.let {
            it.bindWordSync("standby_overlapping_backing", it.text.toString(), null, null, false) {}
        }
        return frame
    }

    val isSettlingWordMotion: Boolean
        get() = main.isSettlingMotion || overlappingMain?.isSettlingMotion == true

    fun setStandbyWordMotion(enabled: Boolean) {
        main.standbyWordMotion = enabled
        backing?.standbyWordMotion = enabled
        overlappingMain?.standbyWordMotion = enabled
        overlappingBacking?.standbyWordMotion = enabled
    }

    fun setStandbyWordHighlightHdr(enabled: Boolean, ratio: Float) {
        main.standbyWordHighlightHdr = enabled
        main.standbyWordHighlightHdrRatio = if (enabled) ratio else 1f
        overlappingMain?.standbyWordHighlightHdr = enabled
        overlappingMain?.standbyWordHighlightHdrRatio = if (enabled) ratio else 1f
        backing?.standbyWordHighlightHdr = false
        backing?.standbyWordHighlightHdrRatio = 1f
        overlappingBacking?.standbyWordHighlightHdr = false
        overlappingBacking?.standbyWordHighlightHdrRatio = 1f
    }

    fun bindWordSync(
        content: AodLyricContent,
        words: AodRowWords,
        playing: Boolean,
        keepAlive: () -> Unit,
        mainMotionEligible: Boolean = main.standbyWordMotion,
        wordMotionEnabled: Boolean = main.standbyWordMotion,
    ) {
        main.bindWordSync(
            row = "standby_main",
            text = content.main,
            words = words.main,
            interlude = words.interlude,
            playing = playing,
            keepAlive = keepAlive,
            wordMotionEligible = mainMotionEligible,
        )
        backing?.bindWordSync(
            row = "standby_backing",
            text = content.backing,
            words = words.backing,
            playing = playing,
            keepAlive = keepAlive,
            wordMotionEligible = wordMotionEnabled,
        )
        overlappingMain?.bindWordSync(
            row = "standby_overlapping_main",
            text = content.overlappingMain,
            words = words.overlappingMain,
            playing = playing,
            keepAlive = keepAlive,
            wordMotionEligible = wordMotionEnabled,
        )
        overlappingBacking?.bindWordSync(
            row = "standby_overlapping_backing",
            text = content.overlappingBacking,
            words = words.overlappingBacking,
            playing = playing,
            keepAlive = keepAlive,
            wordMotionEligible = wordMotionEnabled,
        )
    }

    fun unbindWordSync(allowSettleBack: Boolean = false) {
        main.bindWordSync(
            row = "standby_main",
            text = main.text.toString(),
            words = null,
            interlude = null,
            playing = false,
            keepAlive = {},
            wordMotionEligible = false,
            allowSettleBack = allowSettleBack,
        )
        backing?.let {
            it.bindWordSync(
                row = "standby_backing",
                text = it.text.toString(),
                words = null,
                interlude = null,
                playing = false,
                keepAlive = {},
                wordMotionEligible = false,
                allowSettleBack = allowSettleBack,
            )
        }
        overlappingMain?.let {
            it.bindWordSync(
                row = "standby_overlapping_main",
                text = it.text.toString(),
                words = null,
                interlude = null,
                playing = false,
                keepAlive = {},
                wordMotionEligible = false,
                allowSettleBack = allowSettleBack,
            )
        }
        overlappingBacking?.let {
            it.bindWordSync(
                row = "standby_overlapping_backing",
                text = it.text.toString(),
                words = null,
                interlude = null,
                playing = false,
                keepAlive = {},
                wordMotionEligible = false,
                allowSettleBack = allowSettleBack,
            )
        }
    }

    private fun viewForRow(row: AodLyricRow): TextView? = when (row) {
        AodLyricRow.MAIN -> main
        AodLyricRow.TRANSLATION -> translation
        AodLyricRow.BACKING -> backing
        AodLyricRow.BACKING_TRANSLATION -> backingTranslation
        AodLyricRow.OVERLAPPING_MAIN -> overlappingMain
        AodLyricRow.OVERLAPPING_TRANSLATION -> overlappingTranslation
        AodLyricRow.OVERLAPPING_BACKING -> overlappingBacking
        AodLyricRow.OVERLAPPING_BACKING_TRANSLATION -> overlappingBackingTranslation
        AodLyricRow.NEXT -> null
    }

    @SuppressLint("RtlHardcoded")
    private fun setOptionalRow(
        view: TextView,
        text: String,
        alignment: AodLyricAlignment,
        sizeSp: Float,
        typeface: Typeface,
        color: Int,
    ) {
        if (text.isBlank()) {
            view.visibility = GONE
            if (view.text.isNotEmpty()) view.text = ""
            return
        }
        view.visibility = VISIBLE
        if (view.text.toString() != text) {
            view.text = text
        }
        val targetGravity = when (alignment) {
            AodLyricAlignment.LEFT -> Gravity.LEFT
            AodLyricAlignment.CENTER -> Gravity.CENTER_HORIZONTAL
            AodLyricAlignment.RIGHT -> Gravity.RIGHT
        }
        if (view.gravity != targetGravity) {
            view.gravity = targetGravity
        }
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        if (view.typeface != typeface) {
            view.typeface = typeface
        }
        if (view.currentTextColor != color) {
            view.setTextColor(color)
        }
    }
}

private object StandbyArtworkLoader {
    @Volatile
    private var executor: ExecutorService = newExecutor()

    private fun newExecutor(): ExecutorService = Executors.newSingleThreadExecutor { task ->
        ModuleThreads.newThread("HyperLyrics-StandbyArt", task = task)
    }

    fun execute(task: () -> Unit) {
        var current = executor
        if (current.isShutdown) {
            current = newExecutor().also { executor = it }
        }
        current.execute(task)
    }
}

internal const val MAX_COVER_BITMAP_SIDE = 1024
internal const val TRUSTED_MEDIA_METADATA_MIN_SIDE_PX = 256

internal data class StandbyMediaArtFingerprint(
    val identityHash: Int,
    val generationId: Int,
    val width: Int,
    val height: Int,
) {
    companion object {
        fun of(bitmap: Bitmap): StandbyMediaArtFingerprint = StandbyMediaArtFingerprint(
            identityHash = System.identityHashCode(bitmap),
            generationId = bitmap.generationId,
            width = bitmap.width,
            height = bitmap.height,
        )
    }
}

internal enum class StandbyCoverCandidateSource(val priority: Int, val label: String) {
    MEDIA_METADATA(3, "mediaMetadata"),
    ARTWORK_ICON(2, "artworkIcon"),
    FALLBACK_SNAPSHOT(1, "fallbackSnapshot"),
}

internal data class StandbyCoverCandidate(
    val source: StandbyCoverCandidateSource,
    val bitmap: Bitmap,
)

internal data class StandbyLoadedCover(
    val bitmap: Bitmap,
    val source: String,
    val candidateSource: StandbyCoverCandidateSource? = null,
    val mediaArtFingerprint: StandbyMediaArtFingerprint? = null,
)

internal fun selectBestStandbyCoverCandidate(
    candidates: List<StandbyCoverCandidate>,
): StandbyCoverCandidate? {
    val valid = candidates
        .asSequence()
        .filter { !it.bitmap.isRecycled && it.bitmap.width > 0 && it.bitmap.height > 0 }
        .toList()
    if (valid.isEmpty()) return null
    val trustedMedia = valid
        .filter {
            it.source == StandbyCoverCandidateSource.MEDIA_METADATA &&
                minOf(it.bitmap.width, it.bitmap.height) >= TRUSTED_MEDIA_METADATA_MIN_SIDE_PX
        }
        .maxWithOrNull(
            compareBy<StandbyCoverCandidate>(
                { minOf(it.bitmap.width, it.bitmap.height) },
                { it.bitmap.width.toLong() * it.bitmap.height.toLong() },
            ),
        )
    if (trustedMedia != null) return trustedMedia
    return valid.maxWithOrNull(
        compareBy<StandbyCoverCandidate>(
            { minOf(it.bitmap.width, it.bitmap.height) },
            { it.bitmap.width.toLong() * it.bitmap.height.toLong() },
            { it.source.priority },
        ),
    )
}

internal fun selectStandbyCoverBitmap(
    mediaArt: Bitmap?,
    iconBitmap: Bitmap?,
    fallbackSnapshot: Bitmap?,
): StandbyLoadedCover? {
    val mediaArtFingerprint = mediaArt?.takeIf { !it.isRecycled && it.width > 0 && it.height > 0 }
        ?.let(StandbyMediaArtFingerprint::of)
    val candidates = ArrayList<StandbyCoverCandidate>(3)
    if (mediaArt != null && !mediaArt.isRecycled && mediaArt.width > 0 && mediaArt.height > 0) {
        candidates += StandbyCoverCandidate(StandbyCoverCandidateSource.MEDIA_METADATA, mediaArt)
    }
    if (iconBitmap != null && !iconBitmap.isRecycled && iconBitmap.width > 0 && iconBitmap.height > 0) {
        candidates += StandbyCoverCandidate(StandbyCoverCandidateSource.ARTWORK_ICON, iconBitmap)
    }
    if (fallbackSnapshot != null && !fallbackSnapshot.isRecycled && fallbackSnapshot.width > 0 && fallbackSnapshot.height > 0) {
        candidates += StandbyCoverCandidate(StandbyCoverCandidateSource.FALLBACK_SNAPSHOT, fallbackSnapshot)
    }

    var result: StandbyLoadedCover? = null
    while (candidates.isNotEmpty()) {
        val chosen = selectBestStandbyCoverCandidate(candidates) ?: break
        candidates.remove(chosen)
        val ownedBitmap = when (chosen.source) {
            StandbyCoverCandidateSource.MEDIA_METADATA -> scaleBitmapCopy(chosen.bitmap)
            StandbyCoverCandidateSource.ARTWORK_ICON,
            StandbyCoverCandidateSource.FALLBACK_SNAPSHOT -> chosen.bitmap
        }
        if (ownedBitmap != null && !ownedBitmap.isRecycled) {
            result = StandbyLoadedCover(
                bitmap = ownedBitmap,
                source = chosen.source.label,
                candidateSource = chosen.source,
                mediaArtFingerprint = if (chosen.source == StandbyCoverCandidateSource.MEDIA_METADATA) {
                    mediaArtFingerprint
                } else {
                    null
                },
            )
            break
        }
    }

    val chosenBitmap = result?.bitmap
    if (iconBitmap != null && iconBitmap !== chosenBitmap && !iconBitmap.isRecycled) {
        iconBitmap.recycle()
    }
    if (fallbackSnapshot != null && fallbackSnapshot !== chosenBitmap && !fallbackSnapshot.isRecycled) {
        fallbackSnapshot.recycle()
    }
    return result
}

private fun loadCoverBitmap(
    context: Context,
    title: String,
    artworkIcon: Icon?,
    packageName: String?,
    fallbackSnapshot: Bitmap?,
): StandbyLoadedCover? {
    val mediaArt = if (!packageName.isNullOrBlank()) {
        runCatching {
            val mediaInfo = MediaMetadataHelper.getMediaInfo(context, packageName, HookLogger)
            val infoTitle = mediaInfo.title
            val titleMatches = title.isBlank() || infoTitle.isBlank() ||
                MediaMetadataHelper.artworkTitlesMatch(infoTitle, title)
            if (titleMatches) mediaInfo.albumArt else null
        }.getOrNull()
    } else {
        null
    }
    val iconBitmap = runCatching {
        val loadedDrawable = artworkIcon?.loadDrawable(context) ?: return@runCatching null
        val scaled = drawableToScaledBitmap(loadedDrawable) ?: return@runCatching null
        if (isStandbyConfirmedPlaceholderDrawable(context, packageName, loadedDrawable, snapshotBitmap = scaled)) {
            if (!scaled.isRecycled) scaled.recycle()
            null
        } else {
            scaled
        }
    }.getOrNull()

    val selected = selectStandbyCoverBitmap(
        mediaArt = mediaArt,
        iconBitmap = iconBitmap,
        fallbackSnapshot = fallbackSnapshot,
    )
    if (selected != null) {
        if (BuildConfig.DEBUG) {
            HookLogger.i(
                "StandbyArtwork",
                "source=${selected.source} size=${selected.bitmap.width}x${selected.bitmap.height} pkg=${packageName.orEmpty()}",
            )
        }
        return selected
    }
    return null
}

private const val MAX_EMPTY_ARTWORK_RETRIES = 3
private const val PLACEHOLDER_COMPARE_SIDE = 16
private val KNOWN_PLACEHOLDER_DRAWABLE_NAMES = arrayOf(
    "media_album_default",
    "default_album_art",
    "ic_music_note",
    "ic_media_album_default",
    "ic_media_default_album",
    "album_art_default",
    "ic_audio_notification",
    "notification_media_default_artwork",
)

private fun isNonBitmapPlaceholderDrawable(drawable: Drawable): Boolean {
    return when (drawable) {
        is AdaptiveIconDrawable,
        is VectorDrawable,
        is AnimatedVectorDrawable,
        is ShapeDrawable,
        is ColorDrawable,
        is GradientDrawable,
        -> true
        is LayerDrawable -> {
            val count = drawable.numberOfLayers
            if (count <= 0) return true
            for (i in 0 until count) {
                val layer = drawable.getDrawable(i) ?: continue
                if (!isNonBitmapPlaceholderDrawable(layer)) return false
            }
            true
        }
        else -> false
    }
}

private fun sampleDrawableGrid16(drawable: Drawable): IntArray? {
    val bmp = runCatching {
        Bitmap.createBitmap(PLACEHOLDER_COMPARE_SIDE, PLACEHOLDER_COMPARE_SIDE, Bitmap.Config.ARGB_8888)
    }.getOrNull() ?: return null
    val oldBounds = Rect(drawable.bounds)
    return try {
        drawable.setBounds(0, 0, PLACEHOLDER_COMPARE_SIDE, PLACEHOLDER_COMPARE_SIDE)
        drawable.draw(Canvas(bmp))
        IntArray(PLACEHOLDER_COMPARE_SIDE * PLACEHOLDER_COMPARE_SIDE).also { out ->
            bmp.getPixels(out, 0, PLACEHOLDER_COMPARE_SIDE, 0, 0, PLACEHOLDER_COMPARE_SIDE, PLACEHOLDER_COMPARE_SIDE)
        }
    } catch (_: Throwable) {
        null
    } finally {
        drawable.bounds = oldBounds
        bmp.recycle()
    }
}

private fun sampleBitmapGrid16(bitmap: Bitmap): IntArray? {
    if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null
    val scaled = if (bitmap.width == PLACEHOLDER_COMPARE_SIDE && bitmap.height == PLACEHOLDER_COMPARE_SIDE) {
        bitmap
    } else {
        runCatching {
            Bitmap.createScaledBitmap(bitmap, PLACEHOLDER_COMPARE_SIDE, PLACEHOLDER_COMPARE_SIDE, true)
        }.getOrNull() ?: return null
    }
    return try {
        IntArray(PLACEHOLDER_COMPARE_SIDE * PLACEHOLDER_COMPARE_SIDE).also { out ->
            scaled.getPixels(out, 0, PLACEHOLDER_COMPARE_SIDE, 0, 0, PLACEHOLDER_COMPARE_SIDE, PLACEHOLDER_COMPARE_SIDE)
        }
    } catch (_: Throwable) {
        null
    } finally {
        if (scaled !== bitmap && !scaled.isRecycled) scaled.recycle()
    }
}

private fun gridsMatchClosely(a: IntArray, b: IntArray): Boolean {
    if (a.size != b.size || a.isEmpty()) return false
    var totalDiff = 0L
    var closePixels = 0
    for (i in a.indices) {
        val pa = a[i]
        val pb = b[i]
        val da = abs(Color.alpha(pa) - Color.alpha(pb))
        val dr = abs(Color.red(pa) - Color.red(pb))
        val dg = abs(Color.green(pa) - Color.green(pb))
        val db = abs(Color.blue(pa) - Color.blue(pb))
        totalDiff += da + dr + dg + db
        if (maxOf(da, dr, dg, db) <= 24) closePixels++
    }
    val meanChannelDiff = totalDiff.toDouble() / (a.size * 4.0)
    return meanChannelDiff <= 8.0 && closePixels >= (a.size * 0.92).roundToInt()
}

private fun matchesReferenceDrawable(
    candidate: Drawable,
    candidateGrid: IntArray?,
    reference: Drawable,
): Boolean {
    val cState = candidate.constantState
    val rState = reference.constantState
    if (cState != null && rState != null && cState == rState) return true
    if (candidateGrid == null) return false
    val refGrid = sampleDrawableGrid16(reference) ?: return false
    return gridsMatchClosely(candidateGrid, refGrid)
}

/** 有界参考指纹缓存：按 `(包名/配置)` 缓存桌面图标与已知默认占位的 `ConstantState` 和 `16×16` 网格，避免主线程重复扫资源与重渲染图标。 */
internal object StandbyPlaceholderFingerprintCache {
    private const val MAX_ENTRIES = 16

    internal class ReferenceFingerprint(
        val constantState: Drawable.ConstantState?,
        val grid16: IntArray?,
    )

    private class SystemPlaceholders(
        val entries: List<ReferenceFingerprint>,
    )

    private val appIconCache = object : LinkedHashMap<String, ReferenceFingerprint>(MAX_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ReferenceFingerprint>?): Boolean =
            size > MAX_ENTRIES
    }
    private val systemPlaceholderCache = object : LinkedHashMap<String, SystemPlaceholders>(4, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, SystemPlaceholders>?): Boolean =
            size > 4
    }

    private fun configKey(context: Context): String {
        val cfg = context.resources.configuration
        return "${cfg.densityDpi}:${cfg.uiMode}"
    }

    @Synchronized
    internal fun clearForTest() {
        appIconCache.clear()
        systemPlaceholderCache.clear()
    }

    /** 预热指定包与系统占位指纹（仅供后台线程或测试使用）。 */
    fun ensurePackageFingerprint(context: Context, packageName: String?): ReferenceFingerprint? {
        if (packageName.isNullOrBlank()) return null
        val key = "$packageName|${configKey(context)}"
        synchronized(this) {
            appIconCache[key]?.let { return it }
        }
        val icon = runCatching { context.packageManager.getApplicationIcon(packageName) }.getOrNull()
        val fp = if (icon != null) {
            ReferenceFingerprint(icon.constantState, sampleDrawableGrid16(icon))
        } else {
            ReferenceFingerprint(null, null)
        }
        synchronized(this) {
            appIconCache[key] = fp
        }
        return fp
    }

    private fun ensureSystemPlaceholders(context: Context): List<ReferenceFingerprint> {
        val key = "${context.packageName}|${configKey(context)}"
        synchronized(this) {
            systemPlaceholderCache[key]?.let { return it.entries }
        }
        val pkgs = listOfNotNull(
            context.packageName.takeIf { it.isNotBlank() },
            "com.android.systemui",
            "android",
        ).distinct()
        val res = context.resources
        val collected = ArrayList<ReferenceFingerprint>()
        for (pkg in pkgs) {
            for (name in KNOWN_PLACEHOLDER_DRAWABLE_NAMES) {
                val resId = runCatching { res.getIdentifier(name, "drawable", pkg) }.getOrDefault(0)
                if (resId == 0) continue
                val ref = runCatching { context.getDrawable(resId) }.getOrNull() ?: continue
                collected += ReferenceFingerprint(ref.constantState, sampleDrawableGrid16(ref))
            }
        }
        synchronized(this) {
            systemPlaceholderCache[key] = SystemPlaceholders(collected)
        }
        return collected
    }

    /** 主线程 O(1) 快速核验：未缓存指纹时视为未确认，禁止首帧直出。 */
    fun isConfirmedSafeForInstantDisplay(
        context: Context,
        packageName: String?,
        drawable: Drawable,
    ): Boolean {
        if (isNonBitmapPlaceholderDrawable(drawable)) return false
        val cfg = configKey(context)
        val appFp: ReferenceFingerprint?
        val sysEntries: List<ReferenceFingerprint>?
        synchronized(this) {
            appFp = if (!packageName.isNullOrBlank()) appIconCache["$packageName|$cfg"] else null
            sysEntries = systemPlaceholderCache["${context.packageName}|$cfg"]?.entries
        }
        if (sysEntries == null || (!packageName.isNullOrBlank() && appFp == null)) {
            return false
        }
        val cState = drawable.constantState
        if (cState != null) {
            if (appFp?.constantState != null && cState == appFp.constantState) return false
            if (sysEntries.any { it.constantState != null && cState == it.constantState }) return false
        }
        val bmp = (drawable as? BitmapDrawable)?.bitmap
        val grid = bmp?.let(::sampleBitmapGrid16) ?: return true
        if (appFp?.grid16 != null && gridsMatchClosely(grid, appFp.grid16)) return false
        if (sysEntries.any { it.grid16 != null && gridsMatchClosely(grid, it.grid16) }) return false
        return true
    }

    fun prewarmForContext(context: Context, packageName: String?) {
        ensurePackageFingerprint(context, packageName)
        ensureSystemPlaceholders(context)
    }

    fun matchesConfirmedPlaceholder(
        context: Context,
        packageName: String?,
        drawable: Drawable,
        snapshotBitmap: Bitmap?,
    ): Boolean {
        val appFp = ensurePackageFingerprint(context, packageName)
        val sysEntries = ensureSystemPlaceholders(context)
        val cState = drawable.constantState
        if (cState != null) {
            if (appFp?.constantState != null && cState == appFp.constantState) return true
            if (sysEntries.any { it.constantState != null && cState == it.constantState }) return true
        }
        val candidateGrid = snapshotBitmap?.let(::sampleBitmapGrid16) ?: return false
        if (appFp?.grid16 != null && gridsMatchClosely(candidateGrid, appFp.grid16)) return true
        if (sysEntries.any { it.grid16 != null && gridsMatchClosely(candidateGrid, it.grid16) }) return true
        return false
    }
}

/** 仅供 artworkIcon 入口：仅过滤可证实匹配应用图标或已知占位的资源/位图，不泛杀矢量或小图。 */
internal fun isStandbyConfirmedPlaceholderDrawable(
    context: Context,
    packageName: String?,
    drawable: Drawable,
    snapshotBitmap: Bitmap? = null,
): Boolean = StandbyPlaceholderFingerprintCache.matchesConfirmedPlaceholder(
    context = context,
    packageName = packageName,
    drawable = drawable,
    snapshotBitmap = snapshotBitmap,
)

/** 仅供 SystemUI fallbackAlbumDrawable 入口：除确认占位外同时过滤非位图占位类型。 */
internal fun isStandbyFallbackPlaceholderDrawable(
    context: Context,
    packageName: String?,
    drawable: Drawable,
    snapshotBitmap: Bitmap? = null,
): Boolean {
    if (isNonBitmapPlaceholderDrawable(drawable)) return true
    return StandbyPlaceholderFingerprintCache.matchesConfirmedPlaceholder(
        context = context,
        packageName = packageName,
        drawable = drawable,
        snapshotBitmap = snapshotBitmap,
    )
}

private fun drawableToScaledBitmap(drawable: Drawable): Bitmap? {
    if (drawable is BitmapDrawable) {
        val bmp = drawable.bitmap
        if (bmp != null && !bmp.isRecycled) return scaleBitmapCopy(bmp)
    }
    val w = drawable.intrinsicWidth.takeIf { it > 0 } ?: MAX_COVER_BITMAP_SIDE
    val h = drawable.intrinsicHeight.takeIf { it > 0 } ?: MAX_COVER_BITMAP_SIDE
    val scale = min(1.0, MAX_COVER_BITMAP_SIDE.toDouble() / maxOf(w, h))
    val dstW = (w * scale).roundToInt().coerceAtLeast(1)
    val dstH = (h * scale).roundToInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888)
    val oldBounds = Rect(drawable.bounds)
    return try {
        drawable.setBounds(0, 0, dstW, dstH)
        drawable.draw(Canvas(bitmap))
        bitmap
    } catch (_: Throwable) {
        bitmap.recycle()
        null
    } finally {
        drawable.bounds = oldBounds
    }
}

internal fun scaleBitmapCopy(source: Bitmap): Bitmap? {
    if (source.isRecycled || source.width <= 0 || source.height <= 0) return null
    val maxSide = maxOf(source.width, source.height)
    if (maxSide <= MAX_COVER_BITMAP_SIDE) {
        return runCatching { source.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
    }
    val scale = sqrt((MAX_COVER_BITMAP_SIDE.toDouble() * MAX_COVER_BITMAP_SIDE) / (source.width.toDouble() * source.height))
        .coerceAtMost(MAX_COVER_BITMAP_SIDE.toDouble() / maxSide)
    val dstW = (source.width * scale).roundToInt().coerceAtLeast(1)
    val dstH = (source.height * scale).roundToInt().coerceAtLeast(1)
    val scaled = runCatching { Bitmap.createScaledBitmap(source, dstW, dstH, true) }.getOrNull()
        ?: return null
    if (scaled.config == Bitmap.Config.ARGB_8888) return scaled
    return runCatching { scaled.copy(Bitmap.Config.ARGB_8888, false) }
        .also { if (scaled !== source) scaled.recycle() }
        .getOrNull()
}

internal fun NotificationMediaAodLyricHooker.createStandbyOverlay(
    hostContainer: ViewGroup,
    context: Context,
): StandbyOverlay {
    val density = context.resources.displayMetrics.density
    val root = StandbyRootView(context).apply {
        id = View.generateViewId()
        tag = STANDBY_OVERLAY_TAG
    }
    val flowBackground = MediaFlowBackgroundView(
        context,
        timeline = MediaFlowTimeline.sharedPhase(),
        appleMusicStyle = true,
        targetFps = 60,
    )
    root.landscapeCanvas.addView(
        flowBackground,
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        ),
    )

    val coverImageView = StandbyStaticCoverView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
    }
    val coverUnderlayView = StandbyStaticCoverView(context).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
    }
    val staticCoverContainer = FrameLayout(context).apply {
        background = null
        addView(
            coverUnderlayView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        addView(
            coverImageView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
    }
    val coverTextureView = TextureView(context).apply {
        isOpaque = false
        alpha = 1f
        visibility = View.GONE
    }
    val coverCard = StandbyCoverFadeFrameLayout(context).apply {
        setBackgroundColor(Color.TRANSPARENT)
        clipToOutline = true
        elevation = StandbyAodPolicy.COVER_SHADOW_ELEVATION_DP * density
        outlineProvider = StandbyCoverOutlineProvider()
        addView(
            coverTextureView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        addView(
            staticCoverContainer,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
    }

    val titleView = TextView(context).apply {
        includeFontPadding = false
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setTextSize(TypedValue.COMPLEX_UNIT_SP, StandbyAodPolicy.TITLE_TEXT_SIZE_SP)
        setTextColor(StandbyAodPolicy.TITLE_COLOR_ARGB)
    }
    val artistView = TextView(context).apply {
        includeFontPadding = false
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setTextSize(TypedValue.COMPLEX_UNIT_SP, StandbyAodPolicy.ARTIST_TEXT_SIZE_SP)
        setTextColor(StandbyAodPolicy.ARTIST_COLOR_ARGB)
    }
    val clockTimeView = TextView(context).apply {
        includeFontPadding = false
        maxLines = 1
        gravity = Gravity.END
        fontFeatureSettings = StandbyAodPolicy.CLOCK_FONT_FEATURE_SETTINGS
        setTextSize(TypedValue.COMPLEX_UNIT_SP, StandbyAodPolicy.CLOCK_TEXT_SIZE_SP)
        setTextColor(StandbyAodPolicy.CLOCK_COLOR_ARGB)
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        visibility = View.GONE
    }
    val clockExtraView = TextView(context).apply {
        includeFontPadding = false
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.END
        fontFeatureSettings = StandbyAodPolicy.CLOCK_FONT_FEATURE_SETTINGS
        setTextSize(TypedValue.COMPLEX_UNIT_SP, StandbyAodPolicy.CLOCK_EXTRA_TEXT_SIZE_SP)
        setTextColor(StandbyAodPolicy.CLOCK_EXTRA_COLOR_ARGB)
        visibility = View.GONE
    }
    val songToClockGapPx = (StandbyAodPolicy.HEADER_SONG_TO_CLOCK_GAP_DP * density).roundToInt()
    val titleRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.END
        isBaselineAligned = true
        clipChildren = false
        clipToPadding = false
        addView(
            titleView,
            LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f,
            ),
        )
        addView(
            clockTimeView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginStart = songToClockGapPx
            },
        )
    }
    val artistRow = LinearLayout(context).apply {
        clipChildren = false
        clipToPadding = false
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.END
        isBaselineAligned = true
        addView(
            artistView,
            LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f,
            ),
        )
        addView(
            clockExtraView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginStart = songToClockGapPx
            },
        )
    }
    val blurBleedXPx = (StandbyAodPolicy.LYRIC_BLUR_BLEED_X_DP * density).roundToInt()
    val blurBleedYPx = (StandbyAodPolicy.LYRIC_BLUR_BLEED_Y_DP * density).roundToInt()
    val columnTopPad = (StandbyAodPolicy.LYRIC_TOP_PADDING_DP * density - blurBleedYPx)
        .roundToInt()
        .coerceAtLeast(0)
    val lyricsColumn = StandbyLyricsColumn(context).apply {
        setPadding(0, columnTopPad, 0, columnTopPad)
    }
    val lyricsViewport = StandbyLyricsViewport(context).apply {
        addView(
            lyricsColumn,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    // 方案 B（大时钟主角式）极简无词覆盖层：与 rightPanel 同 bounds 叠加于 StandbyContentRow，零破坏正常歌词布局。
    val minimalClockTimeView = TextView(context).apply {
        visibility = View.GONE
        includeFontPadding = false
        maxLines = 1
        letterSpacing = StandbyNoLyricPolicy.MINIMAL_BIG_CLOCK_LETTER_SPACING_EM
        fontFeatureSettings = StandbyAodPolicy.CLOCK_FONT_FEATURE_SETTINGS
        setTextSize(TypedValue.COMPLEX_UNIT_SP, StandbyNoLyricPolicy.MINIMAL_BIG_CLOCK_TEXT_SIZE_LANDSCAPE_SP)
        setTextColor(StandbyAodPolicy.TITLE_COLOR_ARGB)
        setTypeface(null, Typeface.BOLD)
    }
    val minimalDateView = TextView(context).apply {
        visibility = View.GONE
        includeFontPadding = false
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        fontFeatureSettings = StandbyAodPolicy.CLOCK_FONT_FEATURE_SETTINGS
        setTextSize(TypedValue.COMPLEX_UNIT_SP, StandbyNoLyricPolicy.MINIMAL_DATE_TEXT_SIZE_SP)
        setTextColor(StandbyNoLyricPolicy.MINIMAL_DATE_COLOR_ARGB)
    }
    val minimalNotificationIconsView = StandbyMinimalNotificationIconsView(context, density).apply {
        visibility = View.GONE
    }
    // 日期与通知共用靠近时钟的一侧，横屏靠右、竖屏靠左。
    val minimalClockMetaColumn = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.START
        clipChildren = false
        clipToPadding = false
        setPadding(0, 0, 0, (StandbyNoLyricPolicy.MINIMAL_META_BOTTOM_PAD_LANDSCAPE_DP * density).roundToInt())
        addView(
            minimalDateView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        addView(
            minimalNotificationIconsView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                (StandbyNoLyricPolicy.NOTIFICATION_ICON_SIZE_DP * density).roundToInt(),
            ).apply {
                topMargin = (StandbyNoLyricPolicy.MINIMAL_DATE_TO_ICONS_GAP_DP * density).roundToInt()
            },
        )
    }
    val minimalClockRow = StandbyMinimalClockRowLayout(
        context = context,
        density = density,
        clockTimeView = minimalClockTimeView,
        metaColumn = minimalClockMetaColumn,
    ).apply {
        addView(
            minimalClockTimeView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        addView(
            minimalClockMetaColumn,
            LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f,
            ).apply {
                marginStart = (StandbyNoLyricPolicy.MINIMAL_CLOCK_TO_META_GAP_DP * density).roundToInt()
            },
        )
    }
    val minimalTitleView = TextView(context).apply {
        visibility = View.GONE
        includeFontPadding = false
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setTextSize(TypedValue.COMPLEX_UNIT_SP, StandbyNoLyricPolicy.MINIMAL_TITLE_TEXT_SIZE_LANDSCAPE_SP)
        setTextColor(StandbyNoLyricPolicy.MINIMAL_TITLE_COLOR_ARGB)
        setTypeface(null, Typeface.BOLD)
    }
    val minimalArtistView = TextView(context).apply {
        visibility = View.GONE
        includeFontPadding = false
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setTextSize(TypedValue.COMPLEX_UNIT_SP, StandbyNoLyricPolicy.MINIMAL_ARTIST_TEXT_SIZE_SP)
        setTextColor(StandbyNoLyricPolicy.MINIMAL_ARTIST_COLOR_ARGB)
    }
    val minimalTrackTextColumn = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        clipToPadding = false
        addView(
            minimalTitleView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        addView(
            minimalArtistView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = (StandbyNoLyricPolicy.MINIMAL_TITLE_TO_ARTIST_GAP_DP * density).roundToInt()
            },
        )
    }
    val minimalRhythmView = StandbyMinimalRhythmView(context, density).apply {
        visibility = View.GONE
    }
    val minimalTrackRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        clipChildren = false
        clipToPadding = false
        addView(
            minimalTrackTextColumn,
            LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f,
            ),
        )
        addView(
            minimalRhythmView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                marginStart = (StandbyNoLyricPolicy.MINIMAL_TRACK_TO_RHYTHM_GAP_DP * density).roundToInt()
            },
        )
    }
    val minimalProgressView = StandbyMinimalProgressView(context, density).apply {
        visibility = View.GONE
    }
    val minimalNextSongView = TextView(context).apply {
        visibility = View.GONE
        includeFontPadding = false
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setTextSize(TypedValue.COMPLEX_UNIT_SP, StandbyNoLyricPolicy.NEXT_SONG_PREVIEW_TEXT_SIZE_SP)
        setTextColor(StandbyNoLyricPolicy.NEXT_SONG_PREVIEW_COLOR_ARGB)
    }
    val minimalBottomGroup = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        clipToPadding = false
        addView(
            minimalTrackRow,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        addView(
            minimalProgressView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = (StandbyNoLyricPolicy.MINIMAL_TRACK_TO_PROGRESS_GAP_DP * density).roundToInt()
            },
        )
        addView(
            minimalNextSongView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = (StandbyNoLyricPolicy.NEXT_SONG_PREVIEW_TOP_GAP_DP * density).roundToInt()
            },
        )
    }
    val minimalContainer = StandbyMinimalContainerLayout(
        context = context,
        density = density,
        clockRow = minimalClockRow,
        bottomGroup = minimalBottomGroup,
        trackRow = minimalTrackRow,
        progressView = minimalProgressView,
        nextSongView = minimalNextSongView,
    ).apply {
        visibility = View.GONE
        addView(
            minimalClockRow,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        addView(
            minimalBottomGroup,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
    }

    val rightPanel = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        clipChildren = false
        clipToPadding = false
        addView(
            titleRow,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        addView(
            artistRow,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = (StandbyAodPolicy.TITLE_TO_ARTIST_GAP_DP * density).roundToInt()
            },
        )
        addView(
            lyricsViewport,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f,
            ).apply {
                topMargin = (StandbyAodPolicy.HEADER_TO_LYRICS_GAP_DP * density).roundToInt()
                leftMargin = -blurBleedXPx
                rightMargin = -blurBleedXPx
            },
        )
    }

    root.heroCoverLayer.attachCoverCard(coverCard, density)
    root.heroCoverLayer.updateCutoutInsets(root.landscapeCutoutInsets)
    root.notificationLayer.updateCutoutInsets(root.landscapeCutoutInsets)

    val contentUnderlayLayer = object : FrameLayout(context) {
        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            pivotX = (right - left) / 2f
            pivotY = (bottom - top) / 2f
        }
    }.apply {
        clipChildren = false
        clipToPadding = false
        isClickable = false
        isFocusable = false
    }
    val contentRow = StandbyContentRow(context, rightPanel, density, minimalContainer)
    contentRow.updateCutoutInsets(root.landscapeCutoutInsets, requestRelayout = false)
    root.onLandscapeCutoutInsetsChanged = { insets, requestRelayout ->
        contentRow.updateCutoutInsets(insets, requestRelayout = requestRelayout)
    }
    contentUnderlayLayer.addView(
        contentRow,
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        ),
    )
    root.contentMorphFrame.landscapeCanvas.addView(
        contentUnderlayLayer,
        FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        ),
    )

    for (i in hostContainer.childCount - 1 downTo 0) {
        if (hostContainer.getChildAt(i).tag == STANDBY_OVERLAY_TAG) {
            hostContainer.removeViewAt(i)
        }
    }
    hostContainer.addView(
        root,
        ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
        ),
    )
    root.bringToFront()

    val powerManager = context.getSystemService(PowerManager::class.java)
    val drawWakeLock = powerManager.newWakeLock(
        DRAW_WAKE_LOCK_LEVEL,
        "${context.packageName}:HyperLyricsStandbyDraw",
    ).apply {
        setReferenceCounted(false)
    }

    return StandbyOverlay(
        root = root,
        hostContainer = hostContainer,
        flowBackground = flowBackground,
        coverCard = coverCard,
        coverUnderlayView = coverUnderlayView,
        coverImageView = coverImageView,
        coverTextureView = coverTextureView,
        staticCoverContainer = staticCoverContainer,
        contentRowView = contentRow,
        contentUnderlayLayer = contentUnderlayLayer,
        rightPanel = rightPanel,
        titleRow = titleRow,
        artistRow = artistRow,
        titleView = titleView,
        artistView = artistView,
        clockTimeView = clockTimeView,
        clockExtraView = clockExtraView,
        lyricsViewport = lyricsViewport,
        lyricsColumn = lyricsColumn,
        drawWakeLock = drawWakeLock,
        minimalContainer = minimalContainer,
        minimalClockRow = minimalClockRow,
        minimalClockTimeView = minimalClockTimeView,
        minimalClockMetaColumn = minimalClockMetaColumn,
        minimalDateView = minimalDateView,
        minimalTrackRow = minimalTrackRow,
        minimalTitleView = minimalTitleView,
        minimalArtistView = minimalArtistView,
        minimalRhythmView = minimalRhythmView,
        minimalProgressView = minimalProgressView,
        minimalNotificationIconsView = minimalNotificationIconsView,
        minimalNextSongView = minimalNextSongView,
        mainHandler = mainHandler,
    ).also { created ->
        root.onOverlayVisibilityChanged = created::onHostVisibilityChanged
        val coverLayoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            created.refreshStaticCoverCropMatrices()
        }
        coverImageView.addOnLayoutChangeListener(coverLayoutListener)
        coverUnderlayView.addOnLayoutChangeListener(coverLayoutListener)
    }
}

private data class StandbyBaseLinesCacheKey(
    val songVersion: Int,
    val timelineVersion: Int,
    val isTextMode: Boolean,
    val suppressAllLyrics: Boolean,
    val removeCjkSpaces: Boolean,
    val simplifyTraditional: Boolean,
    val duetLyrics: Boolean,
    val centerGroupVocals: Boolean,
    val translationDisplayMode: Int,
    val translationFallback: Boolean,
)

private class StandbyBaseLinesCacheEntry(
    val key: StandbyBaseLinesCacheKey,
    val sourceLines: Array<IRichLyricLine>,
    val preparedLines: List<StandbyPreparedLine>,
    val indexBySourceIndex: IntArray,
)

@Volatile
private var cachedStandbyBaseLines: StandbyBaseLinesCacheEntry? = null

internal fun clearStandbyPreparedLinesCache() {
    cachedStandbyBaseLines = null
}

internal fun clearStandbyPreparedLinesCacheForTest() {
    clearStandbyPreparedLinesCache()
}

internal fun NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
    timeline: LyriconDataBridge.LyricTimelineSnapshot,
    style: AodTextStyleConfig,
    playerPackageName: String?,
    context: Context,
    prefsOverride: SharedPreferences? = prefs,
    ignoreLegacyPureMusicHide: Boolean = false,
    suppressAllLyricsOverride: Boolean? = null,
    lyricMatchesCurrentTrack: Boolean = true,
    currentTrackPositionMs: Long? = null,
    currentTrackDurationMs: Long = -1L,
): Pair<List<StandbyPreparedLine>, Int> {
    val removeCjkSpaces = prefsOverride?.let {
        IslandRuntimePreferenceReader.getBoolean(
            it,
            RootConstants.KEY_HOOK_REMOVE_CJK_LYRIC_SPACES,
            RootConstants.DEFAULT_HOOK_REMOVE_CJK_LYRIC_SPACES,
        )
    } == true
    val simplifyTraditional = isSimplifyTraditionalLyricsActive(playerPackageName, prefsOverride)
    fun displayText(text: String?, isTitleLine: Boolean): String? =
        LyricDisplayTextPolicy.transformText(
            text = text,
            simplifyTraditional = simplifyTraditional && !isTitleLine,
            removeCjkSpaces = removeCjkSpaces && !isTitleLine,
            simplify = { value -> ChineseUtils.toSimplified(context, value) },
        )

    val actualLyrics = currentActualLyrics()
    val suppressAllLyrics = suppressAllLyricsOverride ?: (
        AodMediaLyricPolicy.shouldSuppressNoLyricPlaceholder(
            isTextMode = timeline.isTextMode,
            hasActualLyrics = actualLyrics.isNotEmpty(),
        ) || (!ignoreLegacyPureMusicHide && hidesPureMusicPlaceholder(style, prefsOverride))
    )

    val baseCacheKey = StandbyBaseLinesCacheKey(
        songVersion = timeline.songVersion,
        timelineVersion = timeline.version,
        isTextMode = timeline.isTextMode,
        suppressAllLyrics = suppressAllLyrics,
        removeCjkSpaces = removeCjkSpaces,
        simplifyTraditional = simplifyTraditional,
        duetLyrics = style.duetLyrics,
        centerGroupVocals = style.centerGroupVocals,
        translationDisplayMode = style.translationDisplayMode,
        translationFallback = style.translationFallback,
    )
    val cachedBase = cachedStandbyBaseLines?.takeIf { entry ->
        if (entry.key != baseCacheKey) return@takeIf false
        val src = entry.sourceLines
        val lines = timeline.lines
        if (suppressAllLyrics) return@takeIf true
        if (src.size != lines.size) return@takeIf false
        for (i in src.indices) {
            if (src[i] !== lines[i]) return@takeIf false
        }
        true
    }

    val baseEntry: StandbyBaseLinesCacheEntry = cachedBase ?: run {
        val baseLines = if (suppressAllLyrics) {
            emptyList()
        } else {
            ArrayList<StandbyPreparedLine>(timeline.lines.size)
        }
        val sourceLines = if (suppressAllLyrics || timeline.lines.isEmpty()) {
            emptyArray()
        } else {
            Array(timeline.lines.size) { timeline.lines[it] }
        }
        val indexMap = if (suppressAllLyrics || timeline.lines.isEmpty()) {
            IntArray(0)
        } else {
            IntArray(timeline.lines.size) { -1 }
        }

        if (!suppressAllLyrics && baseLines is ArrayList<StandbyPreparedLine>) {
            timeline.lines.forEachIndexed { index, line ->
                val metadata = line.metadata
                val isTitle = metadata?.getBoolean(SongPreprocessor.KEY_TITLE_LINE) == true
                val isInterlude = metadata?.getBoolean(LyricMetadataKeys.INSTRUMENTAL) == true ||
                    LyriconDataBridge.isInterludeIndicatorText(line.text)
                val isOverlapping = metadata?.getBoolean(LyricMetadataKeys.OVERLAPPING_LYRICS_GROUP) == true
                val mainText = line.text?.trim().orEmpty()
                val mainAlignedRight = line.isAlignedRight
                val backingAlignedRight = metadata?.getBoolean(
                    LyricMetadataKeys.CONCURRENT_SECONDARY_ALIGNED_RIGHT,
                    mainAlignedRight,
                ) ?: mainAlignedRight
                val primaryBacking = if (isOverlapping) {
                    metadata.getString(LyricMetadataKeys.OVERLAPPING_PRIMARY_BACKING)
                } else {
                    line.secondary
                }
                val primaryBackingTranslation = if (isOverlapping) {
                    metadata.getString(LyricMetadataKeys.OVERLAPPING_PRIMARY_BACKING_TRANSLATION)
                } else {
                    metadata?.getString(LyricMetadataKeys.BACKGROUND_VOCALS_TRANSLATION)
                }
                val overlappingMain = if (isOverlapping) line.secondary else null
                val overlappingTranslation = if (isOverlapping) {
                    metadata.getString(LyricMetadataKeys.OVERLAPPING_SECONDARY_TRANSLATION)
                } else {
                    null
                }
                val overlappingBacking = if (isOverlapping) {
                    metadata.getString(LyricMetadataKeys.OVERLAPPING_SECONDARY_BACKING)
                } else {
                    null
                }
                val overlappingBackingTranslation = if (isOverlapping) {
                    metadata.getString(LyricMetadataKeys.OVERLAPPING_SECONDARY_BACKING_TRANSLATION)
                } else {
                    null
                }
                val content = AodMediaLyricPolicy.assembleContent(
                    main = displayText(mainText, isTitle),
                    translation = displayText(line.translation, isTitle),
                    backing = displayText(primaryBacking, isTitle),
                    backingTranslation = displayText(primaryBackingTranslation, isTitle),
                    roma = line.roma,
                    overlappingMain = displayText(overlappingMain, isTitle),
                    overlappingTranslation = displayText(overlappingTranslation, isTitle),
                    overlappingBacking = displayText(overlappingBacking, isTitle),
                    overlappingBackingTranslation = displayText(overlappingBackingTranslation, isTitle),
                    next = null,
                    showNext = false,
                    mainAlignedRight = mainAlignedRight,
                    backingAlignedRight = mainAlignedRight,
                    overlappingAlignedRight = backingAlignedRight,
                    overlappingBackingAlignedRight = backingAlignedRight,
                    mainGroupVocals = metadata?.getBoolean(LyricMetadataKeys.GROUP_VOCALS) == true,
                    duetLyrics = style.duetLyrics,
                    centerNonDuetSong = false,
                    centerGroupVocals = style.centerGroupVocals,
                    translationDisplayMode = style.translationDisplayMode,
                    translationFallback = style.translationFallback,
                    defaultNonDuetAlignment = AodLyricAlignment.LEFT,
                )
                if (content.main.isNotBlank()) {
                    indexMap[index] = baseLines.size
                    val prepared = StandbyPreparedLine(
                        sourceLine = line,
                        content = content,
                        isInterlude = isInterlude,
                        isNextSongPreview = false,
                    )
                    standbyIdentityOf(prepared)
                    baseLines += prepared
                }
            }
        }
        StandbyBaseLinesCacheEntry(
            key = baseCacheKey,
            sourceLines = sourceLines,
            preparedLines = baseLines,
            indexBySourceIndex = indexMap,
        ).also { cachedStandbyBaseLines = it }
    }

    val mappedCurrentIndex = if (timeline.currentIndex in baseEntry.indexBySourceIndex.indices) {
        baseEntry.indexBySourceIndex[timeline.currentIndex]
    } else {
        -1
    }

    var previewLine: StandbyPreparedLine? = null
    if (style.nextSongPreview && !playerPackageName.isNullOrBlank()) {
        syncObservedNextMediaRevision()
        val hasRealLyrics = !suppressAllLyrics && actualLyrics.isNotEmpty()
        val mediaInfo = MediaMetadataHelper.getMediaInfo(context, playerPackageName, HookLogger)
        val shouldPreview = when {
            !lyricMatchesCurrentTrack -> false
            hasRealLyrics -> true
            else -> {
                val duration = AodMediaLyricPolicy.resolveTrackDurationMs(
                    mediaDurationMs = currentTrackDurationMs.takeIf { it > 0L } ?: mediaInfo.duration,
                    lyricDurationMs = LyriconDataBridge.currentSong?.duration ?: -1L,
                )
                val position = currentTrackPositionMs
                    ?: LyriconDataBridge.estimatedPosition()
                    ?: LyriconDataBridge.currentPosition
                AodMediaLyricPolicy.shouldShowNextSongPreview(
                    enabled = true,
                    positionMs = position,
                    durationMs = duration,
                    hasActualLyrics = false,
                    lastLyricStartMs = -1L,
                )
            }
        }
        if (shouldPreview) {
            val nextSong = lookupNextSongPreview(
                context = context,
                packageName = playerPackageName,
                mediaInfo = mediaInfo,
                surface = "standby",
            ).mediaInfo
            val preview = AodMediaLyricPolicy.formatNextSongPreview(
                title = nextSong.title,
                artist = nextSong.artist,
            )
            if (preview.isNotBlank()) {
                val previewContent = AodLyricContent(
                    main = "",
                    translation = "",
                    backing = "",
                    backingTranslation = "",
                    overlappingMain = "",
                    overlappingTranslation = "",
                    overlappingBacking = "",
                    overlappingBackingTranslation = "",
                    next = preview,
                    mainAlignment = AodLyricAlignment.LEFT,
                    backingAlignment = AodLyricAlignment.LEFT,
                    overlappingAlignment = AodLyricAlignment.LEFT,
                    overlappingBackingAlignment = AodLyricAlignment.LEFT,
                    nextAlignment = AodMediaLyricPolicy.nextSongPreviewAlignment(
                        style.nextSongPreviewPosition
                    ),
                )
                previewLine = StandbyPreparedLine(
                    sourceLine = null,
                    content = previewContent,
                    isInterlude = false,
                    isNextSongPreview = true,
                ).also(::standbyIdentityOf)
            }
        }
    }

    val result = if (previewLine == null) {
        baseEntry.preparedLines
    } else {
        ArrayList<StandbyPreparedLine>(baseEntry.preparedLines.size + 1).apply {
            addAll(baseEntry.preparedLines)
            add(previewLine)
        }
    }
    return result to mappedCurrentIndex
}

internal fun formatStandbyAnchorDebug(anchor: StandbyTransitionAnchor?): String {
    if (!BuildConfig.DEBUG) return ""
    if (anchor == null) return "cardRect=null albumRect=null syntheticAlbum=false"
    val c = anchor.cardRect
    val rawAlbum = anchor.albumRect?.takeIf { it.isValid }
    val effectiveAlbum = StandbyAodPolicy.resolveAnchoredAlbumRect(anchor)
    return buildString {
        append("cardRect=[")
        append(c.left.roundToInt()).append(',').append(c.top.roundToInt()).append(',')
        append(c.right.roundToInt()).append(',').append(c.bottom.roundToInt())
        append("](").append(c.width.roundToInt()).append('x').append(c.height.roundToInt()).append(')')
        append(" albumRect=[")
        append(effectiveAlbum.left.roundToInt()).append(',').append(effectiveAlbum.top.roundToInt()).append(',')
        append(effectiveAlbum.right.roundToInt()).append(',').append(effectiveAlbum.bottom.roundToInt())
        append("](").append(effectiveAlbum.width.roundToInt()).append('x').append(effectiveAlbum.height.roundToInt()).append(')')
        append(" syntheticAlbum=").append(rawAlbum == null)
        append(" albumCorner=").append(anchor.albumCornerRadiusPx.roundToInt())
        anchor.albumScaleX?.let { append(" albumScaleX=").append(it) }
        anchor.albumRotationY?.let { append(" albumRotY=").append(it) }
    }
}

internal class StandbyCoverOutlineProvider : ViewOutlineProvider() {
    var cornerRadiusPx: Float? = null
    var outlineLeftPx: Float? = null
    var outlineTopPx: Float? = null
    var outlineWidthPx: Float? = null
    var outlineHeightPx: Float? = null

    override fun getOutline(view: View, outline: Outline) {
        val viewW = view.width.coerceAtLeast(1)
        val viewH = view.height.coerceAtLeast(1)
        val left = outlineLeftPx?.roundToInt()?.coerceIn(0, (viewW - 1).coerceAtLeast(0)) ?: 0
        val top = outlineTopPx?.roundToInt()?.coerceIn(0, (viewH - 1).coerceAtLeast(0)) ?: 0
        val width = outlineWidthPx?.takeIf { it > 0f }
            ?.roundToInt()
            ?.coerceIn(1, (viewW - left).coerceAtLeast(1))
            ?: (viewW - left).coerceAtLeast(1)
        val height = outlineHeightPx?.takeIf { it > 0f }
            ?.roundToInt()
            ?.coerceIn(1, (viewH - top).coerceAtLeast(1))
            ?: (viewH - top).coerceAtLeast(1)
        val fallback = minOf(width, height) * StandbyAodPolicy.COVER_CORNER_FRACTION
        val radius = cornerRadiusPx?.takeIf { it >= 0f }
            ?.coerceAtMost(minOf(width, height) / 2f)
            ?: fallback
        outline.setRoundRect(left, top, left + width, top + height, radius)
    }
}

private fun nullableFloatChanged(previous: Float?, next: Float?): Boolean = when {
    previous == null && next == null -> false
    previous == null || next == null -> true
    else -> abs(next - previous) > 0.5f
}

internal class StandbyCoverFadeFrameLayout(context: Context) : FrameLayout(context) {
    private inner class EffectHostFrameLayout(context: Context) : FrameLayout(context) {
        init {
            clipChildren = false
            clipToPadding = false
            clipToOutline = false
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val totalW = MeasureSpec.getSize(widthMeasureSpec).coerceAtLeast(1)
            val totalH = MeasureSpec.getSize(heightMeasureSpec).coerceAtLeast(1)
            val childCoreW = resolvedCoreWidthPx(totalW)
            val childCoreH = resolvedCoreHeightPx(totalH)
            val childWSpec = MeasureSpec.makeMeasureSpec(childCoreW, MeasureSpec.EXACTLY)
            val childHSpec = MeasureSpec.makeMeasureSpec(childCoreH, MeasureSpec.EXACTLY)
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                if (child.visibility != View.GONE) {
                    child.measure(childWSpec, childHSpec)
                }
            }
            setMeasuredDimension(totalW, totalH)
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            val totalW = (right - left).coerceAtLeast(1)
            val totalH = (bottom - top).coerceAtLeast(1)
            val childCoreLeft = resolvedCoreLeftPx(totalW)
            val childCoreW = resolvedCoreWidthPx(totalW)
            val childCoreH = resolvedCoreHeightPx(totalH)
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                if (child.visibility != View.GONE) {
                    child.layout(childCoreLeft, 0, childCoreLeft + childCoreW, childCoreH)
                }
            }
        }

        override fun dispatchDraw(canvas: Canvas) {
            val fade = horizontalFadeFraction
            val w = width
            val h = height
            if (fade <= 0.001f || w <= 0 || h <= 0) {
                super.dispatchDraw(canvas)
                return
            }
            if (!shouldDrawSoftwareFadeMask(canvas.isHardwareAccelerated)) {
                super.dispatchDraw(canvas)
                return
            }
            val childCoreLeft = resolvedCoreLeftPx(w)
            val childCoreW = resolvedCoreWidthPx(w)
            val childCoreH = resolvedCoreHeightPx(h)
            if (cachedWidth != w ||
                cachedHeight != h ||
                cachedCoreLeft != childCoreLeft ||
                cachedCoreWidth != childCoreW ||
                cachedCoreHeight != childCoreH ||
                cachedVerticalFade != verticalFade ||
                cachedIsStaticCover != isStaticCover ||
                abs(cachedFadeFraction - fade) > 0.002f
            ) {
                val (positions, alphas) = if (verticalFade) {
                    StandbyAodPolicy.resolveVerticalBottomFadeEffectiveAlphas(
                        fadeFraction = fade,
                        totalHeightPx = h.toFloat(),
                        coreHeightPx = childCoreH.toFloat(),
                        hasStaticOutwardBleed = isStaticCover,
                    )
                } else {
                    StandbyAodPolicy.resolveHorizontalFadeEffectiveAlphas(
                        fadeFraction = fade,
                        totalWidthPx = w.toFloat(),
                        coreWidthPx = childCoreW.toFloat(),
                        coreLeftPx = childCoreLeft.toFloat(),
                        isStaticCover = isStaticCover,
                    )
                }
                val colors = IntArray(alphas.size) { index ->
                    val alphaByte = (alphas[index] * 255f).roundToInt().coerceIn(0, 255)
                    alphaByte shl 24 or 0x00FFFFFF
                }
                maskPaint.shader = if (verticalFade) {
                    LinearGradient(
                        0f,
                        0f,
                        0f,
                        h.toFloat(),
                        colors,
                        positions,
                        Shader.TileMode.CLAMP,
                    )
                } else {
                    LinearGradient(
                        0f,
                        0f,
                        w.toFloat(),
                        0f,
                        colors,
                        positions,
                        Shader.TileMode.CLAMP,
                    )
                }
                cachedWidth = w
                cachedHeight = h
                cachedCoreLeft = childCoreLeft
                cachedCoreWidth = childCoreW
                cachedCoreHeight = childCoreH
                cachedVerticalFade = verticalFade
                cachedIsStaticCover = isStaticCover
                cachedFadeFraction = fade
            }
            val saveCount = canvas.saveLayer(0f, 0f, w.toFloat(), h.toFloat(), null)
            super.dispatchDraw(canvas)
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), maskPaint)
            canvas.restoreToCount(saveCount)
        }
    }

    private val effectHost = EffectHostFrameLayout(context)
    private val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }
    private var cachedWidth: Int = -1
    private var cachedHeight: Int = -1
    private var cachedCoreLeft: Int = -1
    private var cachedCoreWidth: Int = -1
    private var cachedCoreHeight: Int = -1
    private var cachedVerticalFade: Boolean = false
    private var cachedIsStaticCover: Boolean = false
    private var cachedFadeFraction: Float = -1f
    private var cachedEffectWidth: Int = -1
    private var cachedEffectHeight: Int = -1
    private var cachedEffectCoreLeft: Int = -1
    private var cachedEffectCoreWidth: Int = -1
    private var cachedEffectCoreHeight: Int = -1
    private var cachedEffectVerticalFade: Boolean = false
    private var cachedEffectIsStaticCover: Boolean = false
    private var cachedEffectLeftBlur: Float = -1f
    private var cachedEffectFade: Float = -1f
    private var cachedEffectNotificationBlur: Float = -1f
    private var cachedEffectClipLeft: Float = -1f
    private var cachedEffectClipTop: Float = -1f
    private var cachedEffectClipRight: Float = -1f
    private var cachedEffectClipBottom: Float = -1f
    private var cachedEffectClipCorner: Float = -1f
    private var coreLeftOffsetPx: Float = 0f
    private var coreWidthPx: Float = 0f
    private var leftBlurWidthPx: Float = 0f
    private var coreHeightPx: Float = 0f
    private var verticalFade: Boolean = false
    private var isStaticCover: Boolean = false
    private var notificationBlurPx: Float = 0f
    private var fullHeightFraction: Float = 0f
    private var targetOutlineLeftPx: Float? = null
    private var targetOutlineTopPx: Float? = null
    private var targetOutlineWidthPx: Float? = null
    private var targetOutlineHeightPx: Float? = null
    private var targetMorphCornerRadiusPx: Float? = null
    private var progressiveRenderEffectAttached: Boolean = false
    private var notificationBlurAttached: Boolean = false
    private var progressiveCacheNode: RenderNode? = null
    private var progressiveCacheWidth: Int = -1
    private var progressiveCacheHeight: Int = -1
    private var progressiveCacheDirty: Boolean = true
    private var expandingDescendantInvalidate: Boolean = false

    var horizontalFadeFraction: Float = 0f
        private set

    internal val isProgressiveRenderEffectAttachedForTest: Boolean
        get() = progressiveRenderEffectAttached
    internal val isNotificationBlurAttachedForTest: Boolean
        get() = notificationBlurAttached
    internal val effectHostForTest: FrameLayout
        get() = effectHost
    internal var ownRenderEffectAttachedForTest: Boolean = false
        private set
    internal val isProgressiveCacheDirtyForTest: Boolean
        get() = progressiveCacheDirty
    internal val hasProgressiveCacheNodeForTest: Boolean
        get() = progressiveCacheNode != null
    internal var progressiveDescendantInvalidateCountForTest: Int = 0
        private set

    override fun setRenderEffect(renderEffect: RenderEffect?) {
        super.setRenderEffect(renderEffect)
        ownRenderEffectAttachedForTest = renderEffect != null
    }

    init {
        setWillNotDraw(false)
        super.addView(
            effectHost,
            -1,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )
    }

    override fun onDescendantInvalidated(child: View, target: View) {
        super.onDescendantInvalidated(child, target)
        if (isStaticCover && progressiveRenderEffectAttached && !expandingDescendantInvalidate) {
            progressiveCacheDirty = true
            progressiveDescendantInvalidateCountForTest++
            expandingDescendantInvalidate = true
            try {
                invalidate()
            } finally {
                expandingDescendantInvalidate = false
            }
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        val w = width
        val h = height
        if (!isStaticCover ||
            !progressiveRenderEffectAttached ||
            !canvas.isHardwareAccelerated ||
            w <= 0 ||
            h <= 0 ||
            w > MAX_PROGRESSIVE_CACHE_SIDE_PX ||
            h > MAX_PROGRESSIVE_CACHE_SIDE_PX
        ) {
            releaseProgressiveCacheNode()
            super.dispatchDraw(canvas)
            return
        }
        val node = ensureProgressiveCacheNode(w, h)
        if (node == null) {
            super.dispatchDraw(canvas)
            return
        }
        if (progressiveCacheDirty || !node.hasDisplayList()) {
            val recording = runCatching { node.beginRecording(w, h) }.getOrNull()
            if (recording == null) {
                releaseProgressiveCacheNode()
                super.dispatchDraw(canvas)
                return
            }
            try {
                super.dispatchDraw(recording)
            } finally {
                node.endRecording()
            }
            progressiveCacheDirty = false
        }
        canvas.drawRenderNode(node)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        releaseProgressiveCacheNode()
    }

    private fun ensureProgressiveCacheNode(w: Int, h: Int): RenderNode? {
        val existing = progressiveCacheNode
        if (existing != null && progressiveCacheWidth == w && progressiveCacheHeight == h) {
            return existing
        }
        val node = existing ?: runCatching { RenderNode("StandbyCoverProgressiveCache") }.getOrNull()
            ?: return null
        node.setPosition(0, 0, w, h)
        node.clipToBounds = true
        node.setUseCompositingLayer(true, null)
        progressiveCacheNode = node
        progressiveCacheWidth = w
        progressiveCacheHeight = h
        progressiveCacheDirty = true
        return node
    }

    private fun releaseProgressiveCacheNode() {
        val node = progressiveCacheNode ?: return
        runCatching {
            node.setUseCompositingLayer(false, null)
            node.discardDisplayList()
        }
        progressiveCacheNode = null
        progressiveCacheWidth = -1
        progressiveCacheHeight = -1
        progressiveCacheDirty = true
    }

    companion object {
        private const val MAX_PROGRESSIVE_CACHE_SIDE_PX = 4096
    }

    override fun addView(child: View?, index: Int, params: ViewGroup.LayoutParams?) {
        if (child == null) return
        if (child === effectHost) {
            super.addView(child, index, params)
        } else {
            effectHost.addView(child, index, params)
        }
    }

    internal fun resolvedCoreLeftPx(totalWidthPx: Int): Int {
        val safeTotal = totalWidthPx.coerceAtLeast(1)
        return (coreLeftOffsetPx.takeIf { it > 0.5f }?.roundToInt() ?: 0)
            .coerceIn(0, (safeTotal - 1).coerceAtLeast(0))
    }

    internal fun resolvedCoreWidthPx(totalWidthPx: Int): Int {
        val safeTotal = totalWidthPx.coerceAtLeast(1)
        val left = resolvedCoreLeftPx(safeTotal)
        val maxW = (safeTotal - left).coerceAtLeast(1)
        return if (coreWidthPx > 0.5f) {
            coreWidthPx.roundToInt().coerceIn(1, maxW)
        } else {
            maxW
        }
    }

    internal fun resolvedCoreHeightPx(totalHeightPx: Int): Int {
        val safeTotal = totalHeightPx.coerceAtLeast(1)
        return if (verticalFade && coreHeightPx > 0.5f) {
            coreHeightPx.roundToInt().coerceIn(1, safeTotal)
        } else {
            safeTotal
        }
    }

    internal fun setCoreLayoutMetrics(
        coreLeftOffsetPx: Float = 0f,
        coreWidthPx: Float,
        leftBlurWidthPx: Float,
        coreHeightPx: Float = 0f,
        verticalFade: Boolean = false,
        isStaticCover: Boolean = false,
        requestRelayout: Boolean = true,
    ) {
        val safeCoreLeft = coreLeftOffsetPx.coerceAtLeast(0f)
        val safeCore = coreWidthPx.coerceAtLeast(0f)
        val safeLeftBlur = leftBlurWidthPx.coerceAtLeast(0f)
        val safeCoreHeight = coreHeightPx.coerceAtLeast(0f)
        val coreLeftChanged = abs(this.coreLeftOffsetPx - safeCoreLeft) > 0.5f
        val coreChanged = abs(this.coreWidthPx - safeCore) > 0.5f
        val leftChanged = abs(this.leftBlurWidthPx - safeLeftBlur) > 0.5f
        val coreHeightChanged = abs(this.coreHeightPx - safeCoreHeight) > 0.5f
        val verticalChanged = this.verticalFade != verticalFade
        val staticChanged = this.isStaticCover != isStaticCover
        if (!coreLeftChanged && !coreChanged && !leftChanged && !coreHeightChanged && !verticalChanged && !staticChanged) return
        this.coreLeftOffsetPx = safeCoreLeft
        this.coreWidthPx = safeCore
        this.leftBlurWidthPx = safeLeftBlur
        this.coreHeightPx = safeCoreHeight
        this.verticalFade = verticalFade
        this.isStaticCover = isStaticCover
        if (coreLeftChanged || coreChanged || coreHeightChanged || verticalChanged || staticChanged) {
            cachedWidth = -1
            progressiveCacheDirty = true
            if (requestRelayout) {
                effectHost.requestLayout()
                requestLayout()
            }
        }
        updateRenderEffectChain()
    }

    internal fun setNotificationBlurPx(blurPx: Float) {
        val quantized = StandbyNotificationPolicy.quantizeBlurRadiusPx(blurPx.coerceAtLeast(0f))
        if (abs(notificationBlurPx - quantized) <= 0.01f &&
            (quantized <= 0f) == (!notificationBlurAttached)
        ) {
            return
        }
        notificationBlurPx = quantized
        updateRenderEffectChain()
    }

    internal fun shouldDrawSoftwareFadeMask(isHardwareAccelerated: Boolean): Boolean =
        horizontalFadeFraction > 0.001f && !(progressiveRenderEffectAttached && isHardwareAccelerated)

    fun setFullHeightAppearance(
        fullHeightFraction: Float,
        fadeFraction: Float,
        morphCornerRadiusPx: Float? = null,
        hasSubBoundsOutline: Boolean = false,
        outlineLeftPx: Float? = null,
        outlineTopPx: Float? = null,
        outlineWidthPx: Float? = null,
        outlineHeightPx: Float? = null,
    ) {
        val clampedStyle = fullHeightFraction.coerceIn(0f, 1f)
        val clampedFade = if (clampedStyle > 0.001f) fadeFraction.coerceIn(0f, 1f) else 0f
        this.fullHeightFraction = clampedStyle
        this.targetMorphCornerRadiusPx = morphCornerRadiusPx
        this.targetOutlineLeftPx = outlineLeftPx
        this.targetOutlineTopPx = outlineTopPx
        this.targetOutlineWidthPx = outlineWidthPx
        this.targetOutlineHeightPx = outlineHeightPx
        val shouldClipOutline = clampedStyle <= 0.001f ||
            (morphCornerRadiusPx != null && morphCornerRadiusPx > 0.5f) ||
            hasSubBoundsOutline
        if (clipToOutline != shouldClipOutline) {
            clipToOutline = shouldClipOutline
        }
        val fadeChanged = horizontalFadeFraction != clampedFade && (
            clampedFade == 0f ||
                clampedFade == 1f ||
                abs(horizontalFadeFraction - clampedFade) > 0.002f
            )
        if (fadeChanged) {
            horizontalFadeFraction = clampedFade
            cachedFadeFraction = -1f
            updateRenderEffectChain()
            effectHost.invalidate()
            invalidate()
        } else {
            updateRenderEffectChain()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val totalW = MeasureSpec.getSize(widthMeasureSpec).coerceAtLeast(1)
        val totalH = MeasureSpec.getSize(heightMeasureSpec).coerceAtLeast(1)
        val hostWSpec = MeasureSpec.makeMeasureSpec(totalW, MeasureSpec.EXACTLY)
        val hostHSpec = MeasureSpec.makeMeasureSpec(totalH, MeasureSpec.EXACTLY)
        effectHost.measure(hostWSpec, hostHSpec)
        setMeasuredDimension(totalW, totalH)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val totalW = (right - left).coerceAtLeast(1)
        val totalH = (bottom - top).coerceAtLeast(1)
        effectHost.layout(0, 0, totalW, totalH)
        progressiveCacheDirty = true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w != oldw || h != oldh) {
            cachedWidth = -1
            progressiveCacheDirty = true
            updateRenderEffectChain()
        }
    }

    private fun updateRenderEffectChain() {
        val w = width
        val h = height
        val quantizedFade = StandbyCoverFadeEffect.quantizeFadeFraction(horizontalFadeFraction)
        val childCoreLeft = resolvedCoreLeftPx(w.coerceAtLeast(1))
        val childCoreW = resolvedCoreWidthPx(w.coerceAtLeast(1))
        val childCoreH = resolvedCoreHeightPx(h.coerceAtLeast(1))
        val leftBlur = leftBlurWidthPx.coerceIn(0f, w.coerceAtLeast(1).toFloat())
        val wantProgressive = quantizedFade > 0.001f && w > 1 && h > 1
        val wantNotifBlur = notificationBlurPx > 0.1f && w > 0 && h > 0
        if (!wantProgressive && !wantNotifBlur) {
            if (progressiveRenderEffectAttached ||
                notificationBlurAttached ||
                cachedEffectWidth != -1 ||
                cachedEffectHeight != -1 ||
                cachedEffectNotificationBlur > 0f
            ) {
                runCatching { effectHost.setRenderEffect(null) }
                progressiveRenderEffectAttached = false
                notificationBlurAttached = false
                releaseProgressiveCacheNode()
                cachedEffectWidth = -1
                cachedEffectHeight = -1
                cachedEffectCoreLeft = -1
                cachedEffectCoreWidth = -1
                cachedEffectCoreHeight = -1
                cachedEffectVerticalFade = false
                cachedEffectLeftBlur = -1f
                cachedEffectFade = -1f
                cachedEffectNotificationBlur = -1f
                cachedEffectClipLeft = -1f
                cachedEffectClipTop = -1f
                cachedEffectClipRight = -1f
                cachedEffectClipBottom = -1f
                cachedEffectClipCorner = -1f
            }
            return
        }
        val clipLeft = targetOutlineLeftPx?.coerceIn(0f, (w - 1).coerceAtLeast(0).toFloat()) ?: 0f
        val clipTop = targetOutlineTopPx?.coerceIn(0f, (h - 1).coerceAtLeast(0).toFloat()) ?: 0f
        val clipRight = targetOutlineWidthPx?.takeIf { it > 0f }
            ?.let { (clipLeft + it).coerceIn(clipLeft + 1f, w.coerceAtLeast(1).toFloat()) }
            ?: w.coerceAtLeast(1).toFloat()
        val clipBottom = targetOutlineHeightPx?.takeIf { it > 0f }
            ?.let { (clipTop + it).coerceIn(clipTop + 1f, h.coerceAtLeast(1).toFloat()) }
            ?: h.coerceAtLeast(1).toFloat()
        val clipCorner = (targetMorphCornerRadiusPx ?: 0f).coerceAtLeast(0f)
        if (cachedEffectWidth == w &&
            cachedEffectHeight == h &&
            cachedEffectCoreLeft == childCoreLeft &&
            cachedEffectCoreWidth == childCoreW &&
            cachedEffectCoreHeight == childCoreH &&
            cachedEffectVerticalFade == verticalFade &&
            cachedEffectIsStaticCover == isStaticCover &&
            abs(cachedEffectLeftBlur - leftBlur) <= 0.5f &&
            cachedEffectFade == quantizedFade &&
            abs(cachedEffectNotificationBlur - notificationBlurPx) <= 0.01f &&
            abs(cachedEffectClipLeft - clipLeft) <= 0.5f &&
            abs(cachedEffectClipTop - clipTop) <= 0.5f &&
            abs(cachedEffectClipRight - clipRight) <= 0.5f &&
            abs(cachedEffectClipBottom - clipBottom) <= 0.5f &&
            abs(cachedEffectClipCorner - clipCorner) <= 0.5f
        ) {
            return
        }
        val progressiveEffect = if (wantProgressive) {
            StandbyCoverFadeEffect.buildHardwareProgressiveFadeEffect(
                widthPx = w.toFloat(),
                heightPx = h.toFloat(),
                coreLeftPx = childCoreLeft.toFloat(),
                coreWidthPx = childCoreW.toFloat(),
                leftBlurWidthPx = leftBlur,
                fadeFraction = quantizedFade,
                clipLeftPx = clipLeft,
                clipTopPx = clipTop,
                clipRightPx = clipRight,
                clipBottomPx = clipBottom,
                clipCornerRadiusPx = clipCorner,
                verticalFade = verticalFade,
                coreBottomPx = childCoreH.toFloat(),
                isStaticCover = isStaticCover,
            )
        } else {
            null
        }
        val notifBlurEffect = if (wantNotifBlur) {
            runCatching {
                RenderEffect.createBlurEffect(
                    notificationBlurPx,
                    notificationBlurPx,
                    Shader.TileMode.CLAMP,
                )
            }.getOrNull()
        } else {
            null
        }
        val combinedEffect = when {
            progressiveEffect != null && notifBlurEffect != null ->
                runCatching { RenderEffect.createChainEffect(notifBlurEffect, progressiveEffect) }
                    .getOrNull() ?: notifBlurEffect
            progressiveEffect != null -> progressiveEffect
            else -> notifBlurEffect
        }
        val attached = if (combinedEffect != null) {
            runCatching {
                effectHost.setRenderEffect(combinedEffect)
                true
            }.getOrDefault(false)
        } else {
            runCatching { effectHost.setRenderEffect(null) }
            false
        }
        progressiveRenderEffectAttached = attached && progressiveEffect != null
        notificationBlurAttached = attached && notifBlurEffect != null
        if (isStaticCover && progressiveRenderEffectAttached) {
            progressiveCacheDirty = true
            invalidate()
        } else {
            releaseProgressiveCacheNode()
        }
        cachedEffectWidth = w
        cachedEffectHeight = h
        cachedEffectCoreLeft = childCoreLeft
        cachedEffectCoreWidth = childCoreW
        cachedEffectCoreHeight = childCoreH
        cachedEffectVerticalFade = verticalFade
        cachedEffectIsStaticCover = isStaticCover
        cachedEffectLeftBlur = leftBlur
        cachedEffectFade = quantizedFade
        cachedEffectNotificationBlur = notificationBlurPx
        cachedEffectClipLeft = clipLeft
        cachedEffectClipTop = clipTop
        cachedEffectClipRight = clipRight
        cachedEffectClipBottom = clipBottom
        cachedEffectClipCorner = clipCorner
    }
}
