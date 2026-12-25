/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

@file:Suppress("PrivateApi")

package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.view.animation.DecelerateInterpolator
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.common.ClassicAodSongInfoConfig
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.lyric.CjkLyricWhitespacePolicy
import com.juren233.hyperlyricsenhanced.common.lyric.LyricMetadataKeys
import com.juren233.hyperlyricsenhanced.common.media.MediaMetadataHelper
import com.juren233.hyperlyricsenhanced.lyric.model.interfaces.IRichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.view.SongPreprocessor
import com.juren233.hyperlyricsenhanced.root.ClassicAodFocusNotificationRecovery
import com.juren233.hyperlyricsenhanced.root.HookEntry
import com.juren233.hyperlyricsenhanced.root.LyriconDataBridge
import com.juren233.hyperlyricsenhanced.root.utils.DisplayDiagnosticLogger
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger
import com.juren233.hyperlyricsenhanced.root.utils.MediaCardDiagnosticLogger
import io.github.libxposed.api.XposedInterface.Chain
import io.github.libxposed.api.XposedInterface.HookHandle
import io.github.libxposed.api.XposedInterface.Hooker
import io.github.libxposed.api.XposedModule
import java.lang.ref.WeakReference
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Executable
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.roundToInt

internal data class ViewSizeSnapshot(
    val view: View,
    val originalLayoutHeight: Int,
    val originalMinimumHeight: Int,
    var baseHeight: Int
)

internal class BackgroundConstraints private constructor(
    private val view: View,
    private val originalTopMargin: Int,
    private val originalBottomMargin: Int,
    private val verticalBiasField: Field?,
    private val originalVerticalBias: Float?,
) {
    var isPinned: Boolean = false
        private set
    fun pinToParentTop(player: View): Boolean {
        if (isPinned) return true
        val params = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return false
        val parent = view.parent as? View ?: return false
        if (parent !== player) return false
        verticalBiasField?.setFloat(params, 0f)
        params.topMargin = 0
        params.bottomMargin = 0
        view.layoutParams = params
        isPinned = true
        if (BuildConfig.DEBUG) {
            HookLogger.i(
                NotificationMediaAodLyricHooker.TAG,
                "full AOD mediaBg 已锚定父容器顶部: " +
                    "backgroundTop=${view.top}, backgroundBottom=${view.bottom}, " +
                    "backgroundTransY=${view.translationY}",
            )
        }
        return true
    }

    fun restore() {
        if (!isPinned) return
        val params = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        verticalBiasField?.let { field ->
            originalVerticalBias?.let { value -> field.setFloat(params, value) }
        }
        params.topMargin = originalTopMargin
        params.bottomMargin = originalBottomMargin
        view.layoutParams = params
        isPinned = false
    }

    fun snapshot(): String = runCatching {
        val params = view.layoutParams as? ViewGroup.MarginLayoutParams
            ?: return@runCatching "bgConstraintsUnavailable"
        "bgPinned=$isPinned, " +
            "bgTopMargin=${params.topMargin}, bgBottomMargin=${params.bottomMargin}, " +
            "bgVerticalBias=${verticalBiasField?.getFloat(params)}"
    }.getOrDefault("bgConstraintsUnavailable")

    companion object {
        fun create(view: View): BackgroundConstraints? {
            if (view.parent == null) return null
            val params = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return null
            val biasField = runCatching {
                params.javaClass.getField("verticalBias").apply { isAccessible = true }
            }.getOrNull() ?: return null
            val bias = runCatching { biasField.getFloat(params) }.getOrNull() ?: return null
            return BackgroundConstraints(
                view = view,
                originalTopMargin = params.topMargin,
                originalBottomMargin = params.bottomMargin,
                verticalBiasField = biasField,
                originalVerticalBias = bias,
            )
        }
    }
}

/**
 * 一组息屏歌词行：锁屏 AOD（媒体卡片里）与自定义 AOD（时钟下方）各有一组，
 * 切句转场 [AodLyricTransition] 与逐字绑定只认这组行，两边共用同一套效果代码。
 */
internal interface AodLyricRows {
    val root: LinearLayout
    val main: AodWordSyncTextView
    val translation: TextView
    val backing: AodWordSyncTextView
    val backingTranslation: TextView
    val overlappingMain: AodWordSyncTextView
    val overlappingTranslation: TextView
    val overlappingBacking: AodWordSyncTextView
    val overlappingBackingTranslation: TextView
    val next: TextView
    val drawWakeLock: PowerManager.WakeLock

    /** 最近一次应用的显示设置；设置变化的那次直接替换，不做转场。 */
    var appliedTextStyle: AodTextStyleConfig?

    /** 最近一次真正应用到界面的歌词行，用来判断是否换句（供「歌词滚动」）。 */
    var appliedLine: IRichLyricLine?

    /** 正在进行的切换转场（「歌词滚动」与「灵动圆点」共用），见 [AodLyricTransition]。 */
    var transition: AodLyricTransition.Running?
    var transitionGeneration: Int

    /** 旧内容快照画在它的 overlay 上。 */
    val transitionHost: ViewGroup

    /** 覆盖层仍在使用中（未被拆除），可以开始转场。 */
    val transitionAllowed: Boolean

    /** 旧内容快照的上沿裁切线，相对 [root] 顶部：上浮退出的旧句到这里为止，不压到上方的内容。 */
    fun ghostClipTopInRoot(): Int = 0

    /** 转场开始：行会被平移到自身排版位置之外，宿主需要暂时放开裁切。 */
    fun onTransitionStart() = Unit

    /** 转场结束（含提前结束）：恢复 [onTransitionStart] 改过的状态。 */
    fun onTransitionFinish() = Unit
}

internal class LyricOverlay(
    override val root: LinearLayout,
    override val main: AodWordSyncTextView,
    override val translation: TextView,
    override val backing: AodWordSyncTextView,
    override val backingTranslation: TextView,
    override val overlappingMain: AodWordSyncTextView,
    override val overlappingTranslation: TextView,
    override val overlappingBacking: AodWordSyncTextView,
    override val overlappingBackingTranslation: TextView,
    override val next: TextView,
    val artist: View,
    val album: View,
    val player: ViewGroup,
    val playerSize: ViewSizeSnapshot,
    val backgroundSize: ViewSizeSnapshot,
    val backgroundConstraints: BackgroundConstraints?,
    val headerHeightController: MediaHeaderHeightController?,
    override val drawWakeLock: PowerManager.WakeLock,
    var appliedCardHeight: Int? = null,
    override var appliedTextStyle: AodTextStyleConfig? = null,
    var appliedMainAlignment: AodLyricAlignment? = null,
    var appliedBackingAlignment: AodLyricAlignment? = null,
    var appliedOverlappingAlignment: AodLyricAlignment? = null,
    var appliedOverlappingBackingAlignment: AodLyricAlignment? = null,
    var appliedNextAlignment: AodLyricAlignment? = null,
    var lastHeightDriftKey: String? = null,
    var fullAodActive: Boolean = false,
    var heightAnimator: ValueAnimator? = null,
    override var appliedLine: IRichLyricLine? = null,
    override var transition: AodLyricTransition.Running? = null,
    override var transitionGeneration: Int = 0,
) : AodLyricRows {
    val lifetime = AodOverlayLifetime()

    override val transitionHost: ViewGroup get() = player

    override val transitionAllowed: Boolean get() = lifetime.allowsUpdates
}

internal class MediaHeaderHeightController private constructor(
    val view: View,
    private val lockScreenHeightField: Field,
    private val setAnimateHeightMethod: Method,
    private val setActualHeightMethod: Method,
    val originalHeight: Int,
    private val originalMinimumHeight: Int
) {
    fun currentHeight(): Int = runCatching {
        view.height.takeIf { it > 0 }
            ?: lockScreenHeightField.getInt(view)
    }.getOrDefault(0)

    fun applyFinalHeight(height: Int) {
        if (height <= 0) return
        lockScreenHeightField.setInt(view, height)
        setActualHeightMethod.invoke(view, height, false)
        if (view.minimumHeight != height) {
            view.minimumHeight = height
        }
        view.requestLayout()
        (view.parent as? View)?.requestLayout()
    }

    fun restoreHeight() {
        lockScreenHeightField.setInt(view, originalHeight)
        setAnimateHeightMethod.invoke(view, 0)
        setActualHeightMethod.invoke(view, originalHeight, false)
        if (view.minimumHeight != originalMinimumHeight) {
            view.minimumHeight = originalMinimumHeight
        }
        view.requestLayout()
        (view.parent as? View)?.requestLayout()
    }

    fun actualHeightSnapshot(): String = runCatching {
        "headerH=${view.height}, headerM=${view.measuredHeight}, " +
            "headerField=${lockScreenHeightField.getInt(view)}, " +
            "headerLP=${view.layoutParams?.height}, headerMin=${view.minimumHeight}, " +
            "headerTop=${view.top}, headerTransY=${view.translationY}"
    }.getOrDefault("headerUnavailable")

    companion object {
        fun create(view: View?): MediaHeaderHeightController? {
            if (view?.javaClass?.name != NotificationMediaAodLyricHooker.MEDIA_HEADER_VIEW_CLASS) return null
            return runCatching {
                val viewClass = view.javaClass
                val lockScreenHeightField = viewClass
                    .getDeclaredField("mediaLockScreenHeight")
                    .apply { isAccessible = true }
                val setAnimateHeightMethod = viewClass
                    .getDeclaredMethod(
                        "setAnimateHeight",
                        Int::class.javaPrimitiveType
                    )
                    .apply { isAccessible = true }
                val setActualHeightMethod = viewClass
                    .getMethod(
                        "setActualHeight",
                        Int::class.javaPrimitiveType,
                        Boolean::class.javaPrimitiveType
                    )
                    .apply { isAccessible = true }
                MediaHeaderHeightController(
                    view = view,
                    lockScreenHeightField = lockScreenHeightField,
                    setAnimateHeightMethod = setAnimateHeightMethod,
                    setActualHeightMethod = setActualHeightMethod,
                    originalHeight = lockScreenHeightField.getInt(view),
                    originalMinimumHeight = view.minimumHeight
                )
            }.onFailure {
                HookLogger.e(NotificationMediaAodLyricHooker.TAG, "初始化锁屏媒体通知外层动态高度接口失败", it)
            }.getOrNull()
        }
    }
}

internal class AodPluginOverlay(
    override val root: LinearLayout,
    val songInfoRow: LinearLayout,
    val sourceIcon: ImageView,
    val songInfo: TextView,
    override val main: AodWordSyncTextView,
    override val translation: TextView,
    override val backing: AodWordSyncTextView,
    override val backingTranslation: TextView,
    override val overlappingMain: AodWordSyncTextView,
    override val overlappingTranslation: TextView,
    override val overlappingBacking: AodWordSyncTextView,
    override val overlappingBackingTranslation: TextView,
    override val next: TextView,
    val parent: FrameLayout,
    val aodRoot: FrameLayout,
    val anchor: View,
    // true = 锚点为 mTableModeContainer 兜底（mNotificationIcons 缺失，issue #70）：
    // 垂直优先"锚点下缘 + 间距"跟着时钟防烧屏漂移，越界时钳制贴底安全区。
    val anchorIsFallback: Boolean = false,
    override val drawWakeLock: PowerManager.WakeLock,
    var preDrawListener: ViewTreeObserver.OnPreDrawListener? = null,
    var appliedHeight: Int? = null,
    override var appliedTextStyle: AodTextStyleConfig? = null,
    var appliedSongInfoPackage: String? = null,
    var appliedSongInfoTextSize: Int? = null,
    var appliedSongInfoShowsIcon: Boolean? = null,
    var appliedMainAlignment: AodLyricAlignment? = null,
    var appliedBackingAlignment: AodLyricAlignment? = null,
    var appliedOverlappingAlignment: AodLyricAlignment? = null,
    var appliedOverlappingBackingAlignment: AodLyricAlignment? = null,
    var appliedNextAlignment: AodLyricAlignment? = null,
    override var appliedLine: IRichLyricLine? = null,
    override var transition: AodLyricTransition.Running? = null,
    override var transitionGeneration: Int = 0,
) : AodLyricRows {
    /** 覆盖层被拆除（[NotificationMediaAodLyricHooker] 移除 root）后不再开始新的转场。 */
    var detached: Boolean = false

    private var savedParentClipChildren: Boolean? = null

    override val transitionHost: ViewGroup get() = parent

    override val transitionAllowed: Boolean get() = !detached

    /** 嵌入式歌曲信息行在歌词上方时，旧句上浮到它下沿为止，不压住歌曲信息。 */
    override fun ghostClipTopInRoot(): Int =
        if (songInfoRow.visibility == View.VISIBLE) songInfoRow.bottom else 0

    /**
     * 歌词层高度随内容即时变化，从下方上浮进入的行在转场前半段会超出歌词层下沿；
     * 转场期间放开父容器（时钟容器）的裁切，结束后还原。
     */
    override fun onTransitionStart() {
        if (savedParentClipChildren == null) savedParentClipChildren = parent.clipChildren
        parent.clipChildren = false
    }

    override fun onTransitionFinish() {
        savedParentClipChildren?.let { parent.clipChildren = it }
        savedParentClipChildren = null
    }
}

internal data class AodPluginState(
    var attached: Boolean = false,
    var playing: Boolean = false,
    var overlay: AodPluginOverlay? = null,
    var initialRefreshGeneration: Int = 0
)

internal data class ControllerState(
    var holder: Any? = null,
    var mediaData: Any? = null,
    var fullAod: Boolean = false,
    var aodActive: Boolean = false,
    var playing: Boolean = false,
    var enteringFromDesktop: Boolean = false,
    var manualLockScreenStandby: Boolean = false,
    var chargingWakeStandby: Boolean = false,
    var chargingWakeForUnplug: Boolean = false,
    var chargingWakeDeadlineUptimeMs: Long = 0L,
    var chargingWakeSleepRunnable: Runnable? = null,
    var chargingWakeTimeoutRunnable: Runnable? = null,
    var pendingFullAodGraceUntilMs: Long = 0L,
    var noLyricExitSuppressionKey: String? = null,
    var noLyricPendingTrackKey: String? = null,
    var noLyricPendingSinceUptimeMs: Long = 0L,
    var noLyricPendingConfirmed: Boolean = false,
    var noLyricPendingTimeoutRunnable: Runnable? = null,
    var coverTapHookedViewRef: WeakReference<View>? = null,
    var coverTapOriginalClickable: Boolean? = null,
    var overlay: LyricOverlay? = null,
    var standbyOverlay: StandbyOverlay? = null,
    val actionVisibilities: MutableMap<View, Int> = LinkedHashMap()
)

internal class AodPluginApi private constructor(
    val hookMethods: List<Method>,
    val hookResolutionSummary: String,
    private val tableModeContainerField: Field,
    private val notificationIconsField: Field,
    private val isAodShownMethod: Method
) {
    /** id/icons 的资源数字 id（getIdentifier 首次解析后缓存；主线程调用）。 */
    private var iconsContainerId: Int = 0

    fun getTableModeContainer(aodView: Any): View? =
        tableModeContainerField.get(aodView) as? View

    fun getNotificationIcons(aodView: Any): View? =
        notificationIconsField.get(aodView) as? View

    /**
     * 通知位关闭时的锚点找回：官方 AODView 只是不给 mNotificationIcons 字段赋值，
     * 但时钟内容布局（aod_content* 系列）在 XML 里无条件 include aod_icons*，
     * id/icons 容器始终存在于视图树并参与布局。按资源名自查找回同一个 View，
     * 几何与通知位开启时一致。
     */
    fun findIconsContainerView(aodRoot: View): View? {
        if (iconsContainerId == 0) {
            iconsContainerId = runCatching {
                aodRoot.resources.getIdentifier(
                    "icons",
                    "id",
                    aodRoot.javaClass.`package`?.name,
                )
            }.getOrDefault(0)
        }
        if (iconsContainerId == 0) return null
        return aodRoot.findViewById<View>(iconsContainerId)
    }

    fun isAodShown(aodView: Any): Boolean =
        isAodShownMethod.invoke(aodView) == true

    companion object {
        fun create(classLoader: ClassLoader): AodPluginApi {
            val aodViewClass = classLoader.loadClass(NotificationMediaAodLyricHooker.AOD_PLUGIN_VIEW_CLASS)
            return create(aodViewClass)
        }

        fun create(aodViewClass: Class<*>): AodPluginApi {
            val methodProfile = AodPluginMethodProfile.resolve(aodViewClass)
            return AodPluginApi(
                hookMethods = methodProfile.hookMethods,
                hookResolutionSummary = methodProfile.diagnosticSummary,
                tableModeContainerField = aodViewClass
                    .getDeclaredField("mTableModeContainer")
                    .apply { isAccessible = true },
                notificationIconsField = aodViewClass
                    .getDeclaredField("mNotificationIcons")
                    .apply { isAccessible = true },
                isAodShownMethod = aodViewClass.getDeclaredMethod("isAodShown")
                    .apply { isAccessible = true }
            )
        }
    }
}

internal class NativeApi private constructor(
    val hookMethods: List<Method>,
    private val holderField: Field,
    private val mediaDataField: Field,
    private val playerField: Field,
    private val mediaBackgroundField: Field?,
    private val albumViewField: Field?,
    private val albumImageViewField: Field?,
    private val titleTextField: Field,
    private val artistTextField: Field,
    private val actionFields: List<Field>,
    private val mediaControllerField: Field,
    private val mediaDataIsPlayingField: Field,
    private val mediaDataPackageNameField: Field,
    private val mediaDataArtworkField: Field?,
    private val mediaDataSongField: Field?,
    private val mediaDataArtistField: Field?,
) {
    fun getHolder(controller: Any): Any? = holderField.get(controller)
    fun getMediaData(controller: Any): Any? = mediaDataField.get(controller)
    fun mediaSessionToken(controller: Any) =
        (mediaControllerField.get(controller) as? MediaController)?.sessionToken
    fun mediaMetadata(controller: Any): MediaMetadata? =
        runCatching { (mediaControllerField.get(controller) as? MediaController)?.metadata }.getOrNull()
    fun playbackState(controller: Any): PlaybackState? =
        runCatching { (mediaControllerField.get(controller) as? MediaController)?.playbackState }.getOrNull()
    fun getPlayer(holder: Any): ViewGroup = playerField.get(holder) as ViewGroup
    fun getMediaBackground(holder: Any): View? =
        runCatching { mediaBackgroundField?.get(holder) as? View }.getOrNull()
    fun getAlbumView(holder: Any): View? =
        runCatching { albumViewField?.get(holder) as? View }.getOrNull()
    fun getAlbumImageView(holder: Any): ImageView? =
        runCatching { albumImageViewField?.get(holder) as? ImageView }.getOrNull()
            ?: (getAlbumView(holder) as? ImageView)
    fun getTitleText(holder: Any): TextView = titleTextField.get(holder) as TextView
    fun getArtistText(holder: Any): TextView = artistTextField.get(holder) as TextView
    fun getActions(holder: Any): List<View> = actionFields.map { it.get(holder) as View }
    fun isPlaying(mediaData: Any?): Boolean =
        mediaData?.let { mediaDataIsPlayingField.get(it) == true } ?: false
    fun isControllerPlaying(controller: Any): Boolean? {
        val playbackState = (mediaControllerField.get(controller) as? MediaController)
            ?.playbackState ?: return null
        return playbackState.state == PlaybackState.STATE_PLAYING
    }
    fun seekTo(controller: Any, positionMs: Long): Boolean {
        val controls = (mediaControllerField.get(controller) as? MediaController)?.transportControls ?: return false
        controls.seekTo(positionMs.coerceAtLeast(0L))
        return true
    }
    fun skipToNext(controller: Any): Boolean {
        val controls = (mediaControllerField.get(controller) as? MediaController)?.transportControls ?: return false
        controls.skipToNext()
        return true
    }
    fun skipToPrevious(controller: Any): Boolean {
        val controls = (mediaControllerField.get(controller) as? MediaController)?.transportControls ?: return false
        controls.skipToPrevious()
        return true
    }
    fun togglePlayPause(controller: Any): Boolean {
        val mediaController = mediaControllerField.get(controller) as? MediaController ?: return false
        val controls = mediaController.transportControls
        val isPlayingNow = mediaController.playbackState?.state == PlaybackState.STATE_PLAYING
        if (isPlayingNow) {
            controls.pause()
        } else {
            controls.play()
        }
        return true
    }
    fun packageName(mediaData: Any?): String? =
        mediaData?.let { mediaDataPackageNameField.get(it) as? String }
    fun artworkIcon(mediaData: Any?): android.graphics.drawable.Icon? =
        runCatching { mediaData?.let { mediaDataArtworkField?.get(it) as? android.graphics.drawable.Icon } }
            .getOrNull()
    fun songTitle(mediaData: Any?): String? =
        runCatching { mediaData?.let { mediaDataSongField?.get(it)?.toString() } }
            .getOrNull()
    fun artistName(mediaData: Any?): String? =
        runCatching { mediaData?.let { mediaDataArtistField?.get(it)?.toString() } }
            .getOrNull()
    fun currentPlaybackPosition(controller: Any): Long? {
        val playbackState = (mediaControllerField.get(controller) as? MediaController)
            ?.playbackState ?: return null
        var position = playbackState.position.coerceAtLeast(0L)
        if (
            playbackState.state == PlaybackState.STATE_PLAYING &&
            playbackState.lastPositionUpdateTime > 0L
        ) {
            val elapsed = (SystemClock.elapsedRealtime() - playbackState.lastPositionUpdateTime)
                .coerceAtLeast(0L)
            position += (elapsed * playbackState.playbackSpeed).toLong()
        }
        return position.coerceAtLeast(0L)
    }

    fun playbackSnapshot(
        controller: Any,
        fallbackDurationMs: Long = -1L,
        prefetchedPlaybackState: PlaybackState? = null,
        prefetchedMetadataDurationMs: Long? = null,
        usePrefetched: Boolean = false,
    ): StandbyPlaybackSnapshot {
        val playbackState: PlaybackState?
        val metadataDuration: Long
        if (usePrefetched) {
            playbackState = prefetchedPlaybackState
            metadataDuration = prefetchedMetadataDurationMs ?: -1L
        } else {
            val mediaController = runCatching {
                mediaControllerField.get(controller) as? MediaController
            }.getOrNull()
            playbackState = mediaController?.playbackState
            metadataDuration = runCatching {
                mediaController?.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: -1L
            }.getOrDefault(-1L)
        }
        val durationMs = when {
            metadataDuration > 0L -> metadataDuration
            fallbackDurationMs > 0L -> fallbackDurationMs
            else -> -1L
        }
        if (playbackState == null) {
            return StandbyPlaybackSnapshot(
                positionMs = 0L,
                durationMs = durationMs,
                playing = false,
                playbackSpeed = 1f,
                lastUpdateTimeMs = 0L,
                hasPlaybackState = false,
            )
        }
        return StandbyPlaybackSnapshot(
            positionMs = playbackState.position.coerceAtLeast(0L),
            durationMs = durationMs,
            playing = playbackState.state == PlaybackState.STATE_PLAYING,
            playbackSpeed = playbackState.playbackSpeed.takeIf { it.isFinite() && it > 0f } ?: 1f,
            lastUpdateTimeMs = playbackState.lastPositionUpdateTime.coerceAtLeast(0L),
            hasPlaybackState = true,
        )
    }

    companion object {
        fun create(classLoader: ClassLoader): NativeApi {
            val controllerClass = classLoader.loadClass(NotificationMediaAodLyricHooker.VIEW_CONTROLLER_CLASS)
            val holderClass = classLoader.loadClass(NotificationMediaAodLyricHooker.HOLDER_CLASS)
            val mediaDataClass = classLoader.loadClass(NotificationMediaAodLyricHooker.MEDIA_DATA_CLASS)
            val attach = controllerClass.getDeclaredMethod("attach", holderClass).accessible()
            val bind = controllerClass.getDeclaredMethod("bindMediaData", mediaDataClass).accessible()
            val detach = controllerClass.getDeclaredMethod("detach").accessible()
            val fullAod = controllerClass.getDeclaredMethod(
                "onFullAodStateChanged",
                Boolean::class.javaPrimitiveType
            ).accessible()
            return NativeApi(
                hookMethods = listOf(attach, bind, detach, fullAod),
                holderField = controllerClass.getDeclaredField("holder").accessible(),
                mediaDataField = controllerClass.getDeclaredField("mediaData").accessible(),
                playerField = holderClass.getDeclaredField("player").accessible(),
                mediaBackgroundField = holderClass.declaredFields
                    .firstOrNull { it.name == "mediaBg" }
                    ?.accessible(),
                albumViewField = holderClass.declaredFields
                    .firstOrNull { it.name == "albumView" }
                    ?.accessible(),
                albumImageViewField = holderClass.declaredFields
                    .firstOrNull { it.name == "albumImageView" }
                    ?.accessible(),
                titleTextField = holderClass.getDeclaredField("titleText").accessible(),
                artistTextField = holderClass.getDeclaredField("artistText").accessible(),
                actionFields = (0..4).map { index ->
                    holderClass.getDeclaredField("action$index").accessible()
                },
                mediaControllerField = controllerClass.getDeclaredField(
                    "mediaController"
                ).accessible(),
                mediaDataIsPlayingField = mediaDataClass.getDeclaredField("isPlaying").accessible(),
                mediaDataPackageNameField = mediaDataClass.getDeclaredField("packageName").accessible(),
                mediaDataArtworkField = mediaDataClass.declaredFields
                    .firstOrNull { it.name == "artwork" }
                    ?.accessible(),
                mediaDataSongField = mediaDataClass.declaredFields
                    .firstOrNull { it.name == "song" }
                    ?.accessible(),
                mediaDataArtistField = mediaDataClass.declaredFields
                    .firstOrNull { it.name == "artist" }
                    ?.accessible(),
            )
        }

        internal fun createForTest(
            holderClass: Class<*>,
            controllerClass: Class<*>,
            mediaDataClass: Class<*>,
        ): NativeApi {
            return NativeApi(
                hookMethods = emptyList(),
                holderField = controllerClass.getDeclaredField("holder").accessible(),
                mediaDataField = controllerClass.getDeclaredField("mediaData").accessible(),
                playerField = holderClass.getDeclaredField("player").accessible(),
                mediaBackgroundField = holderClass.declaredFields
                    .firstOrNull { it.name == "mediaBg" }
                    ?.accessible(),
                albumViewField = holderClass.declaredFields
                    .firstOrNull { it.name == "albumView" }
                    ?.accessible(),
                albumImageViewField = holderClass.declaredFields
                    .firstOrNull { it.name == "albumImageView" }
                    ?.accessible(),
                titleTextField = holderClass.getDeclaredField("titleText").accessible(),
                artistTextField = holderClass.getDeclaredField("artistText").accessible(),
                actionFields = emptyList(),
                mediaControllerField = controllerClass.getDeclaredField("mediaController").accessible(),
                mediaDataIsPlayingField = mediaDataClass.getDeclaredField("isPlaying").accessible(),
                mediaDataPackageNameField = mediaDataClass.getDeclaredField("packageName").accessible(),
                mediaDataArtworkField = mediaDataClass.declaredFields
                    .firstOrNull { it.name == "artwork" }
                    ?.accessible(),
                mediaDataSongField = mediaDataClass.declaredFields
                    .firstOrNull { it.name == "song" }
                    ?.accessible(),
                mediaDataArtistField = mediaDataClass.declaredFields
                    .firstOrNull { it.name == "artist" }
                    ?.accessible(),
            )
        }

        private fun <T : java.lang.reflect.AccessibleObject> T.accessible(): T = apply {
            isAccessible = true
        }
    }
}

internal class DozeRefreshApi private constructor(
    val hostConstructors: List<Constructor<*>>,
    private val tickRunnableFactory: DozeTickRunnableFactory
) {
    private var hostReference = WeakReference<Any>(null)
    private var didLogFirstTick = false

    fun snapshotHost(): Any? = hostReference.get()

    fun captureHost(host: Any) {
        hostReference = WeakReference(host)
        HookLogger.i(NotificationMediaAodLyricHooker.TAG, "已捕获 DozeServiceHost，AOD 原生刷新可用")
    }

    fun requestTick() {
        val host = hostReference.get()
        if (host == null) {
            HookLogger.w(NotificationMediaAodLyricHooker.TAG, "跳过 AOD 原生帧刷新: reason=host_unavailable")
            return
        }
        runCatching {
            tickRunnableFactory.create(host).run()
        }
            .onSuccess {
                if (!didLogFirstTick) {
                    didLogFirstTick = true
                    HookLogger.i(NotificationMediaAodLyricHooker.TAG, "已通过 SystemUI dozeTimeTick 提交 AOD 帧")
                }
            }
            .onFailure { HookLogger.e(NotificationMediaAodLyricHooker.TAG, "SystemUI dozeTimeTick 执行失败", it) }
    }

    companion object {
        fun create(classLoader: ClassLoader): DozeRefreshApi {
            val hostClass = classLoader.loadClass(NotificationMediaAodLyricHooker.DOZE_SERVICE_HOST_CLASS)
            val tickRunnableClass = classLoader.loadClass(NotificationMediaAodLyricHooker.DOZE_TICK_RUNNABLE_CLASS)
            return DozeRefreshApi(
                hostConstructors = hostClass.declaredConstructors
                    .onEach { it.isAccessible = true }
                    .toList(),
                tickRunnableFactory = DozeTickRunnableFactory.resolve(
                    tickRunnableClass,
                    hostClass,
                )
            )
        }
    }
}
