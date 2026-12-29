@file:Suppress("PrivateApi")

package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import com.juren233.hyperlyricsenhanced.root.reload.SystemUiHookLifetime
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Context
import android.content.SharedPreferences
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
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
import com.juren233.hyperlyricsenhanced.lyric.view.SongPreprocessor
import com.juren233.hyperlyricsenhanced.root.ClassicAodFocusNotificationRecovery
import com.juren233.hyperlyricsenhanced.root.HookEntry
import com.juren233.hyperlyricsenhanced.root.LyriconDataBridge
import com.juren233.hyperlyricsenhanced.root.LyricsAvailability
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

object NotificationMediaAodLyricHooker {
    internal const val TAG = "NotificationMediaAodLyricHooker"
    internal const val VIEW_CONTROLLER_CLASS =
        "com.android.systemui.statusbar.notification.mediacontrol.MiuiMediaViewControllerImpl"
    internal const val HOLDER_CLASS =
        "com.android.systemui.statusbar.notification.mediacontrol.MiuiMediaViewHolder"
    internal const val MEDIA_HEADER_VIEW_CLASS =
        "com.android.systemui.statusbar.notification.mediacontrol.MiuiMediaHeaderView"
    internal const val NOTIFI_FULL_AOD_CONTROLLER_CLASS =
        "com.android.systemui.statusbar.notification.fullaod.NotifiFullAodController"
    internal const val NOTIFI_FULL_AOD_TRANSITION_LISTENER_CLASS =
        "com.android.systemui.statusbar.notification.fullaod.NotifiFullAodController\$FullAodTransitionListener"
    internal const val MIUI_BIOMETRIC_UNLOCK_CONTROLLER_CLASS =
        "com.miui.keyguard.biometrics.MiuiBiometricUnlockController"
    internal const val BIOMETRIC_UNLOCK_CONTROLLER_CLASS =
        "com.android.systemui.statusbar.phone.BiometricUnlockController"
    internal const val KEYGUARD_STATE_CONTROLLER_IMPL_CLASS =
        "com.android.systemui.statusbar.policy.KeyguardStateControllerImpl"
    internal const val DIRECT_UNLOCK_SUPPRESS_WINDOW_MS = 1_200L
    internal const val STANDBY_SCREEN_OFF_HANDOFF_GRACE_MS = 600L
    internal const val MEDIA_DATA_CLASS =
        "com.android.systemui.media.controls.shared.model.MediaData"
    internal const val DOZE_SERVICE_HOST_CLASS =
        "com.android.systemui.statusbar.phone.DozeServiceHost"
    // 原始 DEX 锁定的双 $ 脱糖类名（DozeUi$$ExternalSyntheticLambda0）；
    // 单 $ 的 jadx 风格别名是错误标识，回归测试锁定全名。
    internal const val DOZE_TICK_RUNNABLE_CLASS =
        "com.android.systemui.doze.DozeUi\$\$ExternalSyntheticLambda0"
    internal const val AOD_PLUGIN_VIEW_CLASS = "com.miui.aod.AODView"
    internal const val OVERLAY_TAG = "hyperlyrics_aod_media_lyrics"
    internal const val STANDBY_OVERLAY_TAG = "hyperlyrics_aod_standby_overlay"
    internal const val AOD_PLUGIN_OVERLAY_TAG = "hyperlyrics_aod_notification_lyrics"
    internal const val POSITION_POLL_INTERVAL_MS = 100L
    internal const val NO_LYRIC_PREVIEW_REFRESH_INTERVAL_MS = 500L
    internal const val DRAW_WAKE_LOCK_TIMEOUT_MS = 1_000L
    internal const val AOD_PLUGIN_GAP_DP = 14f
    internal const val AOD_PLUGIN_SIDE_MARGIN_DP = 24f
    internal const val AOD_PLUGIN_MAX_WIDTH_DP = 360f
    internal const val AOD_PLUGIN_BOTTOM_SAFE_DP = 24f
    internal const val AOD_PLUGIN_SINGLE_LINE_LYRIC_GAP_DP = 2f
    internal const val AOD_PLUGIN_MULTI_LINE_LYRIC_GAP_DP = 10f
    internal const val AOD_PLUGIN_SONG_INFO_ICON_DP = 18f
    internal const val AOD_PLUGIN_SONG_INFO_ICON_GAP_DP = 6f
    internal val AOD_PLUGIN_INITIAL_REFRESH_DELAYS_MS = longArrayOf(0L, 100L, 300L, 700L, 1_500L)
    internal const val LOCK_SCREEN_AOD_LINE_GAP_DP = 4f
    private const val LOCK_SCREEN_AOD_GROUP_GAP_DP = 8f
    internal const val LOCK_SCREEN_AOD_TOP_GAP_DP = 17f
    internal const val LOCK_SCREEN_AOD_BOTTOM_GAP_DP = 21f
    internal const val LOCK_SCREEN_AOD_SIDE_MARGIN_EXTRA_DP = 1f
    // 与歌词切换转场同时长、同曲线，卡片高度和歌词一起落地。
    internal const val LOCK_SCREEN_AOD_HEIGHT_ANIMATION_MS = AodLyricTransitionPolicy.MOVE_DURATION_MS
    // Hidden PowerManager level that permits frame submission while the display is dozing.
    internal const val DRAW_WAKE_LOCK_LEVEL = 0x80
    internal const val CHARGING_WAKE_POST_COMPLETE_SLEEP_DELAY_MS = 350L
    internal const val CHARGING_WAKE_HARD_TIMEOUT_MS =
        StandbyChargingPolicy.TOTAL_DURATION_MS + CHARGING_WAKE_POST_COMPLETE_SLEEP_DELAY_MS + 1_300L
    internal const val UNPLUG_WAKE_RETURN_SLEEP_DELAY_MS = 250L
    internal const val UNPLUG_WAKE_HARD_TIMEOUT_MS = 1_500L

    internal val mainHandler = Handler(Looper.getMainLooper())
    private val hookedClassLoaders = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<ClassLoader, Boolean>())
    )
    private val hookedAodPluginClassLoaders = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<ClassLoader, Boolean>())
    )
    private val firstAodPluginCallbackClasses = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Class<*>, Boolean>())
    )
    internal val states = Collections.synchronizedMap(WeakHashMap<Any, ControllerState>())
    internal val aodPluginStates = Collections.synchronizedMap(
        WeakHashMap<Any, AodPluginState>()
    )
    internal val nativeApis = Collections.synchronizedMap(WeakHashMap<ClassLoader, NativeApi>())
    private val aodPluginApis = Collections.synchronizedMap(
        WeakHashMap<ClassLoader, AodPluginApi>()
    )
    private val dozeRefreshApis = Collections.synchronizedMap(
        WeakHashMap<ClassLoader, DozeRefreshApi>()
    )
    internal var positionPollScheduled = false
    internal var lastNoLyricPreviewRefreshAt = 0L
    internal var lastNextPreviewSongVersion = -1
    internal var lastNextPreviewWindowEntered = false
    internal var lastNextPreviewMediaRevision = -1L
    internal var lastNextPreviewProviderRevision = -1L
    internal var lastNextSongPreviewResolved = false
    @Volatile
    private var keyguardGoingAway: Boolean = false
    @Volatile
    private var directUnlockSuppressUntilMs: Long = 0L
    private val standbyNotificationDedupe = StandbyNotificationDedupeTracker()
    internal val positionPollRunnable = object : Runnable {
        override fun run() {
            positionPollScheduled = false
            val controllerEntries = synchronized(states) { states.entries.toList() }
            val keepPolling = controllerEntries.any { shouldPollPosition(it.value) } ||
                hasActiveAodPluginState()
            if (keepPolling) {
                val mediaPosition = controllerEntries.firstNotNullOfOrNull { (controller, state) ->
                    if (!state.playing) return@firstNotNullOfOrNull null
                    resolveApi(controller.javaClass.classLoader)
                        ?.currentPlaybackPosition(controller)
                }
                val position = LyriconDataBridge.estimatedPosition() ?: mediaPosition
                val lyricChanged = if (position != null) {
                    LyriconDataBridge.updateEstimatedPosition(position)
                } else {
                    false
                }
                val refreshNextSongPreview = shouldRefreshNextSongPreview(
                    position = position ?: LyriconDataBridge.currentPosition,
                    controllerEntries = controllerEntries,
                )
                val refreshStandbyNoLyric = controllerEntries.any { (_, state) ->
                    !state.noLyricPendingConfirmed &&
                        state.noLyricPendingSinceUptimeMs > 0L &&
                        (state.fullAod || state.manualLockScreenStandby || state.chargingWakeStandby)
                }
                if (lyricChanged || refreshNextSongPreview || refreshStandbyNoLyric) {
                    controllerEntries.forEach { (controller, state) ->
                        if (state.fullAod || state.manualLockScreenStandby || state.chargingWakeStandby) {
                            safeApply(controller, state)
                        }
                    }
                    refreshAodPluginStates()
                }
                // 到期唤醒：AOD 是整行显示，行间睡到下一个切换点或下首预告起点之前，doze 唤醒从
                // 10 次/秒降到约 1 次/秒；切句与跨入预告窗口瞬间精度不损失（唤醒点 = 边界 - 保护量）。
                schedulePositionPoll(
                    AodLyricPollCadencePolicy.nextIntervalMs(
                        positionMs = position ?: 0L,
                        nextBoundaryMs = nextPollBoundaryMs(position, controllerEntries),
                        hasLyrics = currentActualLyrics().isNotEmpty(),
                    )
                )
            }
        }
    }

    @Volatile
    private var module: XposedModule? = null

    private var lyricsAvailabilityListenerRegistered = false
    private val lyricsAvailabilityListener: () -> Unit = {
        onLyricChanged()
    }

    @Volatile
    internal var prefsOverrideForTest: SharedPreferences? = null

    @Volatile
    internal var safeApplyForTest: ((Any, ControllerState) -> Boolean)? = null

    internal val prefs: SharedPreferences?
        get() = prefsOverrideForTest ?: (module as? HookEntry)?.prefs

    fun initialize(xposedModule: XposedModule) {
        module = xposedModule
    }

    fun hook(xposedModule: XposedModule, classLoader: ClassLoader) {
        initialize(xposedModule)
        if (!lyricsAvailabilityListenerRegistered) {
            lyricsAvailabilityListenerRegistered = true
            LyricsAvailability.addListener(lyricsAvailabilityListener)
        }
        if (!hookedClassLoaders.add(classLoader)) return

        val api = resolveApi(classLoader) ?: run {
            hookedClassLoaders.remove(classLoader)
            HookLogger.w(TAG, "跳过息屏歌词 Hook: reason=native_api_unavailable")
            return
        }
        val handles = mutableListOf<HookHandle>()
        var controllerHookCount = 0
        api.hookMethods.forEach { method ->
            runCatching {
                xposedModule.deoptimize(method)
                val hooker = hookerFor(method)
                    ?: error("No hooker for ${method.declaringClass.name}.${method.name}")
                handles += xposedModule.hook(method).intercept(hooker)
                controllerHookCount++
            }.onFailure {
                HookLogger.e(TAG, "安装息屏歌词 Hook 失败: method=${method.name}", it)
            }
        }
        var dozeConstructorHookCount = 0
        val dozeRefreshApi = runCatching { DozeRefreshApi.create(classLoader) }
            .onFailure { HookLogger.e(TAG, "初始化 AOD 原生刷新接口失败", it) }
            .getOrNull()
        dozeRefreshApi?.let { refreshApi ->
            refreshApi.hostConstructors.forEach { constructor ->
                runCatching {
                    xposedModule.deoptimize(constructor)
                    handles += xposedModule.hook(constructor)
                        .intercept(DozeHostConstructorHook(refreshApi))
                    dozeConstructorHookCount++
                }.onFailure {
                    HookLogger.e(TAG, "安装 DozeServiceHost 捕获 Hook 失败", it)
                }
            }
            dozeRefreshApis[classLoader] = refreshApi
        }
        var headerVisibilityHookCount = 0
        runCatching { classLoader.loadClass(MEDIA_HEADER_VIEW_CLASS) }
            .onSuccess { headerClass ->
                runCatching {
                    val setVisibility = headerClass.getDeclaredMethod(
                        "setVisibility",
                        Int::class.javaPrimitiveType,
                    ).apply { isAccessible = true }
                    xposedModule.deoptimize(setVisibility)
                    handles += xposedModule.hook(setVisibility)
                        .intercept(HeaderVisibilityHook())
                    headerVisibilityHookCount++
                }.onFailure {
                    HookLogger.w(TAG, "安装锁屏媒体头可见性 Hook 失败", it)
                }
            }
        var fullAodTransitionHookCount = 0
        var directUnlockHookCount = 0
        runCatching { classLoader.loadClass(NOTIFI_FULL_AOD_CONTROLLER_CLASS) }
            .onSuccess { fullAodClass ->
                runCatching {
                    val resetRowFullAodStyle = fullAodClass.getDeclaredMethod("resetRowFullAodStyle")
                        .apply { isAccessible = true }
                    xposedModule.deoptimize(resetRowFullAodStyle)
                    handles += xposedModule.hook(resetRowFullAodStyle)
                        .intercept(ResetRowFullAodStyleHook())
                    directUnlockHookCount++
                }.onFailure {
                    HookLogger.w(TAG, "安装 resetRowFullAodStyle 直进解锁 Hook 失败（可忽略）", it)
                }
                val enableField = runCatching {
                    fullAodClass.getDeclaredField("mEnableFullAod").apply { isAccessible = true }
                }.getOrNull()
                val fromDesktopField = runCatching {
                    fullAodClass.getDeclaredField("mFromDesktop").apply { isAccessible = true }
                }.getOrNull()
                if (enableField != null) {
                    runCatching {
                        val applyBgColor = fullAodClass.getDeclaredMethod("applyBgColor")
                            .apply { isAccessible = true }
                        xposedModule.deoptimize(applyBgColor)
                        handles += xposedModule.hook(applyBgColor)
                            .intercept(FullAodApplyBgColorHook(enableField, fromDesktopField))
                        fullAodTransitionHookCount++
                    }.onFailure {
                        HookLogger.w(TAG, "安装全屏息屏过渡起点 Hook 失败（将回退至 onFullAodStateChanged）", it)
                    }
                    runCatching { classLoader.loadClass(NOTIFI_FULL_AOD_TRANSITION_LISTENER_CLASS) }
                        .onSuccess { listenerClass ->
                            runCatching {
                                val onCancel = listenerClass.getDeclaredMethod("onCancel", Any::class.java)
                                    .apply { isAccessible = true }
                                xposedModule.deoptimize(onCancel)
                                handles += xposedModule.hook(onCancel)
                                    .intercept(FullAodTransitionCancelHook(enableField))
                                fullAodTransitionHookCount++
                            }.onFailure {
                                HookLogger.w(TAG, "安装全屏息屏过渡取消 Hook 失败（可忽略）", it)
                            }
                        }
                }
            }
        runCatching { classLoader.loadClass(MIUI_BIOMETRIC_UNLOCK_CONTROLLER_CLASS) }
            .onSuccess { miuiBioClass ->
                runCatching {
                    val biometricUnlock = miuiBioClass.getDeclaredMethod("biometricUnlock")
                        .apply { isAccessible = true }
                    xposedModule.deoptimize(biometricUnlock)
                    handles += xposedModule.hook(biometricUnlock)
                        .intercept(MiuiBiometricUnlockHook())
                    directUnlockHookCount++
                }.onFailure {
                    HookLogger.w(TAG, "安装 MiuiBiometricUnlockController.biometricUnlock Hook 失败（可忽略）", it)
                }
            }
        runCatching { classLoader.loadClass(BIOMETRIC_UNLOCK_CONTROLLER_CLASS) }
            .onSuccess { bioClass ->
                runCatching {
                    val startMethods = bioClass.declaredMethods.filter { method ->
                        method.name == "startWakeAndUnlock" &&
                            method.parameterCount >= 1 &&
                            method.parameterTypes[0] == Int::class.javaPrimitiveType
                    }
                    startMethods.forEach { method ->
                        method.isAccessible = true
                        xposedModule.deoptimize(method)
                        handles += xposedModule.hook(method)
                            .intercept(BiometricStartWakeAndUnlockHook())
                        directUnlockHookCount++
                    }
                }.onFailure {
                    HookLogger.w(TAG, "安装 BiometricUnlockController.startWakeAndUnlock Hook 失败（可忽略）", it)
                }
            }
        runCatching { classLoader.loadClass(KEYGUARD_STATE_CONTROLLER_IMPL_CLASS) }
            .onSuccess { keyguardStateClass ->
                runCatching {
                    val notifyGoingAway = keyguardStateClass.getDeclaredMethod(
                        "notifyKeyguardGoingAway",
                        Boolean::class.javaPrimitiveType,
                    ).apply { isAccessible = true }
                    xposedModule.deoptimize(notifyGoingAway)
                    handles += xposedModule.hook(notifyGoingAway)
                        .intercept(KeyguardGoingAwayHook())
                    directUnlockHookCount++
                }.onFailure {
                    HookLogger.w(TAG, "安装 KeyguardStateControllerImpl.notifyKeyguardGoingAway Hook 失败（可忽略）", it)
                }
            }
        val (standbyTouchGuardHooks, standbyFingerprintGuardHooks) =
            NotificationMediaAodStandbySystemGuards.installHooks(xposedModule, classLoader, handles)
        if (controllerHookCount != api.hookMethods.size) {
            handles.forEach(HookHandle::unhook)
            hookedClassLoaders.remove(classLoader)
            dozeRefreshApis.remove(classLoader)
            HookLogger.w(TAG, "息屏歌词 Hook 安装不完整")
        } else {
            HookLogger.i(
                TAG,
                "息屏歌词 Hook 已初始化: methods=$controllerHookCount, " +
                    "dozeConstructors=$dozeConstructorHookCount, " +
                    "headerVisibility=$headerVisibilityHookCount, " +
                    "fullAodTransition=$fullAodTransitionHookCount, " +
                    "directUnlockHooks=$directUnlockHookCount, " +
                    "standbyTouchGuard=$standbyTouchGuardHooks, " +
                    "standbyFingerprintGuard=$standbyFingerprintGuardHooks"
            )
        }
    }

    fun hookAodPlugin(xposedModule: XposedModule, classLoader: ClassLoader) {
        initialize(xposedModule)
        val aodViewClass = try {
            classLoader.loadClass(AOD_PLUGIN_VIEW_CLASS)
        } catch (_: ClassNotFoundException) {
            return
        } catch (error: Throwable) {
            HookLogger.w(TAG, "加载通知图标式息屏歌词宿主失败: reason=${error.message}")
            return
        }
        val api = runCatching { AodPluginApi.create(aodViewClass) }
            .onFailure {
                HookLogger.w(TAG, "通知图标式息屏歌词契约不兼容: reason=${it.message}")
            }
            .getOrNull() ?: return
        if (!hookedAodPluginClassLoaders.add(classLoader)) return

        var installedCount = 0
        api.hookMethods.forEach { method ->
            runCatching {
                xposedModule.deoptimize(method)
                val hooker = hookerFor(method)
                    ?: error("No AOD plugin hooker for ${method.name}")
                xposedModule.hook(method).intercept(hooker)
                installedCount++
            }.onFailure {
                HookLogger.e(TAG, "安装通知图标式息屏歌词 Hook 失败: method=${method.name}", it)
            }
        }
        if (installedCount == api.hookMethods.size) {
            aodPluginApis[classLoader] = api
            HookLogger.i(
                TAG,
                "通知图标式息屏歌词 Hook 已初始化: methods=$installedCount, " +
                    api.hookResolutionSummary,
            )
        } else {
            hookedAodPluginClassLoaders.remove(classLoader)
            HookLogger.w(TAG, "通知图标式息屏歌词 Hook 安装不完整")
        }
    }

    fun refresh() = runOnMain {
        MediaCardDiagnosticLogger.log(
            stage = "aod",
            event = "refresh_begin",
            details = "controllers=${synchronized(states) { states.size }},aodViews=${synchronized(aodPluginStates) { aodPluginStates.size }}",
        )
        synchronized(states) { states.entries.toList() }.forEach { (controller, state) ->
            runCatching { applyState(controller, state) }
                .onFailure { HookLogger.e(TAG, "刷新息屏歌词失败", it) }
        }
        refreshAodPluginStates()
        updatePositionPolling()
        MediaCardDiagnosticLogger.log(
            stage = "aod",
            event = "refresh_complete",
        )
    }

    fun onLyricChanged() {
        MediaCardDiagnosticLogger.log(
            stage = "aod",
            event = "lyric_changed_refresh_requested",
            details = "controllers=${synchronized(states) { states.size }},aodViews=${synchronized(aodPluginStates) { aodPluginStates.size }}",
        )
        refresh()
    }

    fun isTargetMethod(method: Method): Boolean {
        return when (method.declaringClass.name) {
            VIEW_CONTROLLER_CLASS -> when (method.name) {
                "attach", "bindMediaData" -> method.parameterCount == 1
                "detach" -> method.parameterCount == 0
                "onFullAodStateChanged" -> method.parameterCount == 1
                else -> false
            }
            AOD_PLUGIN_VIEW_CLASS -> AodPluginMethodProfile.isSupportedHook(method)
            else -> false
        }
    }

    fun hookerFor(executable: Executable): Hooker? {
        val method = executable as? Method ?: return null
        if (!isTargetMethod(method)) return null
        return when (method.declaringClass.name) {
            VIEW_CONTROLLER_CLASS -> ControllerHook(method.name)
            AOD_PLUGIN_VIEW_CLASS -> AodPluginHook(method)
            else -> null
        }
    }

    internal fun resolveLiveMediaData(
        api: NativeApi,
        controller: Any,
        state: ControllerState,
    ): Any? {
        val live = api.getMediaData(controller)
        if (live != null) {
            state.mediaData = live
            return live
        }
        return state.mediaData
    }

    internal fun shouldRefreshForMediaInfoChange(packageName: String): Boolean {
        if (packageName.isBlank()) return false
        if (packageName == LyriconDataBridge.currentLyricPackageName) return true
        return synchronized(states) { states.entries.toList() }.any { (controller, state) ->
            val api = resolveApi(controller.javaClass.classLoader) ?: return@any false
            val mediaData = runCatching { resolveLiveMediaData(api, controller, state) }.getOrNull()
                ?: state.mediaData
            api.packageName(mediaData) == packageName
        }
    }

    private val sessionMetadataRefreshRunnable = Runnable { refresh() }

    /**
     * 同 mediaId 下媒体标题/歌手被覆盖校正（如 Apple Music 原版元数据改写）或延迟到达新封面位图时，
     * MediaMetadataHelper 仅触发 sessionChanged 而非 mediaInfoChanged；仅在 Standby 活跃上下文中合并投递刷新。
     */
    internal fun shouldRefreshStandbyForSessionChange(packageName: String): Boolean {
        if (packageName.isBlank()) return false
        val hasStandbyContext = synchronized(states) {
            states.values.any { state ->
                state.standbyOverlay != null || state.fullAod || state.manualLockScreenStandby
            }
        }
        if (!hasStandbyContext) return false
        return shouldRefreshForMediaInfoChange(packageName)
    }

    internal fun onMediaSessionChanged(packageName: String?) {
        val pkg = packageName?.takeIf { it.isNotBlank() } ?: return
        if (!shouldRefreshStandbyForSessionChange(pkg)) return
        mainHandler.removeCallbacks(sessionMetadataRefreshRunnable)
        mainHandler.post(sessionMetadataRefreshRunnable)
    }

    fun onPlaybackStateChanged(isPlaying: Boolean) = runOnMain {
        MediaCardDiagnosticLogger.log(
            stage = "aod",
            event = "playback_state_refresh_begin",
            details = "isPlaying=$isPlaying,controllers=${synchronized(states) { states.size }},aodViews=${synchronized(aodPluginStates) { aodPluginStates.size }}",
        )
        val lyricPackage = LyriconDataBridge.currentLyricPackageName
        synchronized(states) { states.entries.toList() }.forEach { (controller, state) ->
            val api = resolveApi(controller.javaClass.classLoader) ?: return@forEach
            val mediaPackage = api.packageName(resolveLiveMediaData(api, controller, state))
            if (lyricPackage.isNullOrBlank() || mediaPackage.isNullOrBlank() || mediaPackage == lyricPackage) {
                state.playing = isPlaying
                safeApply(controller, state)
            }
        }
        synchronized(aodPluginStates) { aodPluginStates.entries.toList() }
            .forEach { (aodView, state) ->
                state.playing = isPlaying
                safeApplyAodPlugin(aodView, state)
            }
        updatePositionPolling()
        MediaCardDiagnosticLogger.log(
            stage = "aod",
            event = "playback_state_refresh_complete",
            details = "isPlaying=$isPlaying",
        )
    }

    internal fun snapshotForReload(): Array<Any> = arrayOf(
        synchronized(states) { states.map { (controller, state) ->
            arrayOf(controller, state.fullAod, state.aodActive, state.manualLockScreenStandby)
        }.toTypedArray() },
        synchronized(aodPluginStates) { aodPluginStates.keys.toTypedArray() },
        synchronized(hookedAodPluginClassLoaders) { hookedAodPluginClassLoaders.toTypedArray() },
        synchronized(dozeRefreshApis) { dozeRefreshApis.mapNotNull { (loader, api) ->
            api.snapshotHost()?.let { arrayOf(loader, it) }
        }.toTypedArray() },
        NotificationMediaAodStandbySystemGuards.snapshotForReload(),
    )

    internal fun restoreAfterReload(values: List<Any>) {
        NotificationMediaAodStandbySystemGuards.restoreAfterReload(values.getOrNull(4))
        (values.getOrNull(0) as? Array<*>)?.filterIsInstance<Array<*>>()?.forEach { row ->
            val controller = row.getOrNull(0) ?: return@forEach
            val api = resolveApi(controller.javaClass.classLoader) ?: return@forEach
            runCatching {
                val data = api.getMediaData(controller)
                states[controller] = ControllerState(
                    holder = api.getHolder(controller), mediaData = data,
                    fullAod = row.getOrNull(1) == true, aodActive = row.getOrNull(2) == true,
                    playing = resolvePlaying(api, controller, data),
                    manualLockScreenStandby = row.getOrNull(3) == true,
                )
            }.onFailure { HookLogger.e(TAG, "热重载后恢复锁屏歌词宿主失败", it) }
        }
        (values.getOrNull(1) as? Array<*>)?.filterIsInstance<View>()?.forEach { view ->
            if (view.isAttachedToWindow) aodPluginStates[view] = AodPluginState(
                attached = true, playing = LyriconDataBridge.currentPlaybackState == true,
            )
        }
        (values.getOrNull(3) as? Array<*>)?.filterIsInstance<Array<*>>()?.forEach { row ->
            val loader = row.getOrNull(0) as? ClassLoader ?: return@forEach
            row.getOrNull(1)?.let { dozeRefreshApis[loader]?.captureHost(it) }
        }
        refresh()
    }

    fun releaseAll() = runOnMain {
        synchronized(states) { states.entries.toList() }.forEach { (_, state) ->
            restoreActions(state)
            restoreLockScreenCoverTap(state)
            clearChargingWakeState(state)
            state.manualLockScreenStandby = false
            state.pendingFullAodGraceUntilMs = 0L
            removeOverlay(state)
            removeStandbyOverlay(state)
            state.noLyricExitSuppressionKey = null
            cancelNoLyricPendingTimeout(state)
            state.noLyricPendingTrackKey = null
            state.noLyricPendingSinceUptimeMs = 0L
            state.noLyricPendingConfirmed = false
        }
        states.clear()
        if (lyricsAvailabilityListenerRegistered) {
            lyricsAvailabilityListenerRegistered = false
            LyricsAvailability.removeListener(lyricsAvailabilityListener)
        }
        synchronized(aodPluginStates) { aodPluginStates.values.toList() }.forEach {
            removeAodPluginOverlay(it)
        }
        aodPluginStates.clear()
        nativeApis.clear()
        aodPluginApis.clear()
        dozeRefreshApis.clear()
        firstAodPluginCallbackClasses.clear()
        mainHandler.removeCallbacks(positionPollRunnable)
        mainHandler.removeCallbacks(sessionMetadataRefreshRunnable)
        positionPollScheduled = false
        resetNextSongPreviewRefreshState()
        keyguardGoingAway = false
        directUnlockSuppressUntilMs = 0L
        prefsOverrideForTest = null
        safeApplyForTest = null
        standbyNotificationDedupe.clear()
        clearStandbyPreparedLinesCache()
        StandbyArtworkCache.clear()
        NotificationMediaAodStandbySystemGuards.releaseAll()
    }

    /** 检测到指纹/生物直进解锁或直接进入桌面时，同步硬撤除 Standby 并在短期窗口内抑制退场动画。 */
    internal fun onDirectUnlockDetected(reason: String) {
        StandbyNotificationHooker.onLockSessionEnded()
        val until = SystemClock.uptimeMillis() + DIRECT_UNLOCK_SUPPRESS_WINDOW_MS
        if (reason == "keyguard_going_away") {
            keyguardGoingAway = true
        }
        directUnlockSuppressUntilMs = maxOf(directUnlockSuppressUntilMs, until)
        runOnMain {
            var removedCount = 0
            synchronized(states) { states.entries.toList() }.forEach { (_, state) ->
                clearChargingWakeState(state)
                state.fullAod = false
                state.enteringFromDesktop = false
                state.manualLockScreenStandby = false
                state.pendingFullAodGraceUntilMs = 0L
                if (state.standbyOverlay != null) {
                    removeStandbyOverlay(state)
                    removedCount++
                }
            }
            updatePositionPolling()
            NotificationMediaAodStandbySystemGuards.syncStandbySystemGuards()
            if (BuildConfig.DEBUG) {
                HookLogger.i(TAG, "直进解锁屏蔽 Standby 退场动画: reason=$reason, removed=$removedCount")
            }
        }
    }

    internal fun isKeyguardGoingAwayForStandby(): Boolean = keyguardGoingAway

    internal fun monotonicUptimeMs(): Long = try {
        SystemClock.uptimeMillis()
    } catch (_: RuntimeException) {
        System.nanoTime() / 1_000_000L
    }

    internal fun cancelNoLyricPendingTimeout(state: ControllerState) {
        state.noLyricPendingTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        state.noLyricPendingTimeoutRunnable = null
    }

    internal fun scheduleNoLyricPendingTimeout(
        controller: Any,
        state: ControllerState,
        delayMs: Long,
    ) {
        cancelNoLyricPendingTimeout(state)
        val controllerRef = WeakReference(controller)
        val stateRef = WeakReference(state)
        val runnable = object : Runnable {
            override fun run() {
                val currentController = controllerRef.get() ?: return
                val currentState = stateRef.get() ?: return
                if (currentState.noLyricPendingTimeoutRunnable !== this) return
                currentState.noLyricPendingTimeoutRunnable = null
                if (currentState.noLyricPendingConfirmed) return
                val tracked = synchronized(states) { states[currentController] === currentState }
                if (!tracked) return
                safeApply(currentController, currentState)
            }
        }
        state.noLyricPendingTimeoutRunnable = runnable
        mainHandler.postDelayed(runnable, delayMs.coerceAtLeast(1L))
    }

    /** 息屏复位直进解锁抑制态，并将亮屏手动 Standby 无缝移交给即将到来的息屏 AOD。 */
    internal fun onScreenOffForStandby() {
        keyguardGoingAway = false
        directUnlockSuppressUntilMs = 0L
        val anyContext = synchronized(states) {
            states.values.firstNotNullOfOrNull { it.standbyOverlay?.root?.context }
        }
        StandbyNotificationHooker.onLockSessionStarted(anyContext)
        runOnMain {
            val deadline = monotonicUptimeMs() + STANDBY_SCREEN_OFF_HANDOFF_GRACE_MS
            synchronized(states) { states.entries.toList() }.forEach { (controller, state) ->
                val wasManual = state.manualLockScreenStandby
                val wasChargingWake = state.chargingWakeStandby
                state.manualLockScreenStandby = false
                clearChargingWakeState(state)
                val standby = state.standbyOverlay
                if (standby != null) {
                    standby.setManualLockScreenMode(
                        touchExitEnabled = false,
                        preventScreenOffEnabled = false,
                        exitMode = RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_MANUAL_EXIT_MODE,
                        onManualExitRequested = null,
                    )
                }
                if ((wasManual || wasChargingWake) && standby != null && !standby.isExiting) {
                    state.pendingFullAodGraceUntilMs = deadline
                    scheduleManualStandbyScreenOffCleanup(controller, state)
                }
            }
            NotificationMediaAodStandbySystemGuards.syncStandbySystemGuards()
            updatePositionPolling()
        }
    }

    private fun scheduleManualStandbyScreenOffCleanup(controller: Any, state: ControllerState) {
        val controllerRef = WeakReference(controller)
        val stateRef = WeakReference(state)
        mainHandler.postDelayed(
            {
                val currentController = controllerRef.get() ?: return@postDelayed
                val currentState = stateRef.get() ?: return@postDelayed
                val isTracked = synchronized(states) { states[currentController] === currentState }
                if (!isTracked || currentState.pendingFullAodGraceUntilMs <= 0L) return@postDelayed
                if (currentState.manualLockScreenStandby || currentState.chargingWakeStandby) {
                    currentState.pendingFullAodGraceUntilMs = 0L
                    return@postDelayed
                }
                if (!currentState.fullAod) {
                    currentState.pendingFullAodGraceUntilMs = 0L
                }
                if (currentState.standbyOverlay != null) {
                    safeApply(currentController, currentState)
                } else {
                    currentState.pendingFullAodGraceUntilMs = 0L
                }
            },
            STANDBY_SCREEN_OFF_HANDOFF_GRACE_MS,
        )
    }

    internal fun cancelChargingWakeTimers(state: ControllerState) {
        state.chargingWakeSleepRunnable?.let { mainHandler.removeCallbacks(it) }
        state.chargingWakeSleepRunnable = null
        state.chargingWakeTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        state.chargingWakeTimeoutRunnable = null
    }

    internal fun clearChargingWakeState(state: ControllerState) {
        cancelChargingWakeTimers(state)
        state.chargingWakeStandby = false
        state.chargingWakeForUnplug = false
        state.chargingWakeDeadlineUptimeMs = 0L
        state.standbyOverlay?.onChargingPlaybackCompleted = null
        state.standbyOverlay?.onChargingCancelledByUnplug = null
    }

    private fun scheduleUnplugWakeReturnSleep(
        controller: Any,
        state: ControllerState,
        standby: StandbyOverlay,
    ) {
        val now = monotonicUptimeMs()
        cancelChargingWakeTimers(state)
        state.chargingWakeStandby = true
        state.chargingWakeForUnplug = true
        state.pendingFullAodGraceUntilMs = 0L
        state.chargingWakeDeadlineUptimeMs = now + UNPLUG_WAKE_HARD_TIMEOUT_MS
        standby.onChargingPlaybackCompleted = null
        standby.onChargingCancelledByUnplug = null
        standby.cancelCharging()
        val controllerRef = WeakReference(controller)
        val stateRef = WeakReference(state)
        val sleepRunnable = Runnable {
            val c = controllerRef.get() ?: return@Runnable
            val s = stateRef.get() ?: return@Runnable
            finishChargingWakeAndReturnToSleep(c, s)
        }
        state.chargingWakeSleepRunnable = sleepRunnable
        mainHandler.postDelayed(sleepRunnable, UNPLUG_WAKE_RETURN_SLEEP_DELAY_MS)
        val timeoutRunnable = Runnable {
            val c = controllerRef.get() ?: return@Runnable
            val s = stateRef.get() ?: return@Runnable
            finishChargingWakeAndReturnToSleep(c, s)
        }
        state.chargingWakeTimeoutRunnable = timeoutRunnable
        mainHandler.postDelayed(timeoutRunnable, UNPLUG_WAKE_HARD_TIMEOUT_MS)
        NotificationMediaAodStandbySystemGuards.syncStandbySystemGuards()
        updatePositionPolling()
    }

    internal fun transitionPlugChargingWakeToUnplugReturnSleep(
        controller: Any,
        state: ControllerState,
    ) {
        if (!state.chargingWakeStandby || state.manualLockScreenStandby || state.chargingWakeForUnplug) {
            return
        }
        val standby = state.standbyOverlay ?: run {
            exitChargingWakeStandbyToLockScreen(controller, state, "unplug_no_overlay")
            return
        }
        if (standby.isReleased() || standby.isExiting) {
            clearChargingWakeState(state)
            NotificationMediaAodStandbySystemGuards.syncStandbySystemGuards()
            return
        }
        scheduleUnplugWakeReturnSleep(controller, state, standby)
        if (BuildConfig.DEBUG) {
            HookLogger.i(TAG, "插电留守播放充电中途拔线：取消充电动画并转入 250ms 自动回落息屏衔接 Full AOD")
        }
    }

    private fun activatePluggedChargingWakeStandby(
        controller: Any,
        state: ControllerState,
        standby: StandbyOverlay,
        resolveContext: Context?,
        now: Long,
        wakeReason: Int?,
        plugEdgeAge: Long?,
        recoveryReason: String? = null,
    ) {
        cancelChargingWakeTimers(state)
        state.chargingWakeStandby = true
        state.chargingWakeForUnplug = false
        state.pendingFullAodGraceUntilMs = 0L
        state.chargingWakeDeadlineUptimeMs = now + CHARGING_WAKE_HARD_TIMEOUT_MS
        val controllerRef = WeakReference(controller)
        val stateRef = WeakReference(state)
        val sleepRunnable = Runnable {
            val c = controllerRef.get() ?: return@Runnable
            val s = stateRef.get() ?: return@Runnable
            finishChargingWakeAndReturnToSleep(c, s)
        }
        state.chargingWakeSleepRunnable = sleepRunnable
        standby.onChargingPlaybackCompleted = {
            val c = controllerRef.get()
            val s = stateRef.get()
            if (c != null &&
                s != null &&
                s.chargingWakeStandby &&
                !s.chargingWakeForUnplug &&
                !s.manualLockScreenStandby &&
                !standby.isReleased() &&
                !standby.isExiting
            ) {
                mainHandler.removeCallbacks(sleepRunnable)
                mainHandler.postDelayed(sleepRunnable, CHARGING_WAKE_POST_COMPLETE_SLEEP_DELAY_MS)
            }
        }
        standby.onChargingCancelledByUnplug = {
            val c = controllerRef.get()
            val s = stateRef.get()
            if (c != null && s != null && s.chargingWakeStandby && !s.manualLockScreenStandby) {
                transitionPlugChargingWakeToUnplugReturnSleep(c, s)
            }
        }
        val timeoutRunnable = Runnable {
            val c = controllerRef.get() ?: return@Runnable
            val s = stateRef.get() ?: return@Runnable
            finishChargingWakeAndReturnToSleep(c, s)
        }
        state.chargingWakeTimeoutRunnable = timeoutRunnable
        mainHandler.postDelayed(timeoutRunnable, CHARGING_WAKE_HARD_TIMEOUT_MS)

        NotificationMediaAodStandbySystemGuards.syncStandbySystemGuards()
        updatePositionPolling()
        if (!standby.isChargingActiveForTest) {
            val snap = NotificationMediaAodStandbySystemGuards.resolveCurrentBatterySnapshot(resolveContext)
            if (snap != null && StandbyChargingPolicy.isPluggedCharging(snap.plugged, snap.wireState, snap.status)) {
                standby.handleChargingEvent(
                    levelPercent = snap.level,
                    status = snap.status,
                    plugged = snap.plugged,
                    wireState = snap.wireState,
                    fromControllerHook = true,
                )
            }
        }
        if (BuildConfig.DEBUG) {
            val prefix = if (recoveryReason != null) {
                "新插电接管原拔电回落任务 ($recoveryReason)"
            } else {
                "息屏插电唤醒：保留 Standby 进入 chargingWakeStandby"
            }
            HookLogger.i(
                TAG,
                "$prefix (reason=$wakeReason, plugAgeMs=$plugEdgeAge, ${NotificationMediaAodStandbySystemGuards.describeBatteryEvidenceForDiag(resolveContext, now)})",
            )
        }
    }

    internal fun tryPromoteToChargingWakeStandby(
        controller: Any,
        state: ControllerState,
        context: Context? = null,
    ): Boolean {
        if (!isEnabled()) return false
        val now = monotonicUptimeMs()
        if (keyguardGoingAway || now < directUnlockSuppressUntilMs) return false
        val resolveContext = context ?: state.standbyOverlay?.root?.context
        val keyguardLocked = resolveContext?.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked
        if (keyguardLocked == false) return false
        if (state.manualLockScreenStandby) return false
        val standby = state.standbyOverlay ?: return false
        if (standby.isReleased() || standby.isExiting) return false

        val pluggedNow = NotificationMediaAodStandbySystemGuards.isDeviceCurrentlyPlugged(resolveContext)
        val wakeReason = NotificationMediaAodStandbySystemGuards.resolveRecentWakeReason(now)
        val plugEdgeAge = NotificationMediaAodStandbySystemGuards.recentPlugInEdgeElapsedMs(now)

        if (state.chargingWakeStandby) {
            if (state.chargingWakeForUnplug && pluggedNow) {
                activatePluggedChargingWakeStandby(
                    controller = controller,
                    state = state,
                    standby = standby,
                    resolveContext = resolveContext,
                    now = now,
                    wakeReason = wakeReason,
                    plugEdgeAge = plugEdgeAge,
                    recoveryReason = "tryPromote_unplug_to_plug",
                )
            }
            return true
        }

        if (!pluggedNow) {
            val unplugEdgeAge = NotificationMediaAodStandbySystemGuards.recentUnplugEdgeElapsedMs(now)
            val reasonEligible = wakeReason == NotificationMediaAodStandbySystemGuards.WAKE_REASON_PLUGGED_IN ||
                wakeReason == null ||
                wakeReason == NotificationMediaAodStandbySystemGuards.WAKE_REASON_UNKNOWN
            val latestEdgeIsUnplug = NotificationMediaAodStandbySystemGuards.isLatestBatteryEdgeUnplug(now)
            if (!reasonEligible || !latestEdgeIsUnplug) {
                if (BuildConfig.DEBUG && wakeReason == NotificationMediaAodStandbySystemGuards.WAKE_REASON_PLUGGED_IN) {
                    HookLogger.i(
                        TAG,
                        "拒绝将陈旧拔电判为 chargingWakeForUnplug (reason=$wakeReason, unplugAgeMs=$unplugEdgeAge, latestEdgeIsUnplug=$latestEdgeIsUnplug, ${NotificationMediaAodStandbySystemGuards.describeBatteryEvidenceForDiag(resolveContext, now)})",
                    )
                }
                return false
            }
            scheduleUnplugWakeReturnSleep(controller, state, standby)
            if (BuildConfig.DEBUG) {
                HookLogger.i(
                    TAG,
                    "息屏拔电唤醒：保留 Standby 进入 chargingWakeForUnplug (reason=$wakeReason, unplugAgeMs=$unplugEdgeAge, ${NotificationMediaAodStandbySystemGuards.describeBatteryEvidenceForDiag(resolveContext, now)})",
                )
            }
            return true
        }
        val wakeMatched = wakeReason == NotificationMediaAodStandbySystemGuards.WAKE_REASON_PLUGGED_IN ||
            ((wakeReason == null || wakeReason == NotificationMediaAodStandbySystemGuards.WAKE_REASON_UNKNOWN) &&
                plugEdgeAge != null &&
                plugEdgeAge in 0L..NotificationMediaAodStandbySystemGuards.PLUG_EDGE_CORRELATION_WINDOW_MS)
        if (!wakeMatched) return false

        activatePluggedChargingWakeStandby(
            controller = controller,
            state = state,
            standby = standby,
            resolveContext = resolveContext,
            now = now,
            wakeReason = wakeReason,
            plugEdgeAge = plugEdgeAge,
        )
        return true
    }

    internal fun finishChargingWakeAndReturnToSleep(controller: Any, state: ControllerState) {
        if (!state.chargingWakeStandby) return
        val standby = state.standbyOverlay
        val context = standby?.root?.context
        val now = monotonicUptimeMs()
        val keyguardLocked = context?.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked
        val pluggedNow = NotificationMediaAodStandbySystemGuards.isDeviceCurrentlyPlugged(context)
        if (!isEnabled() ||
            keyguardGoingAway ||
            now < directUnlockSuppressUntilMs ||
            keyguardLocked == false ||
            standby == null ||
            standby.isReleased() ||
            standby.isExiting ||
            (!state.chargingWakeForUnplug && !pluggedNow)
        ) {
            exitChargingWakeStandbyToLockScreen(controller, state, "finish_invalid")
            return
        }
        if (state.chargingWakeForUnplug && pluggedNow) {
            activatePluggedChargingWakeStandby(
                controller = controller,
                state = state,
                standby = standby,
                resolveContext = context,
                now = now,
                wakeReason = NotificationMediaAodStandbySystemGuards.resolveRecentWakeReason(now),
                plugEdgeAge = NotificationMediaAodStandbySystemGuards.recentPlugInEdgeElapsedMs(now),
                recoveryReason = "finish_unplug_preempted_by_replug",
            )
            return
        }
        clearChargingWakeState(state)
        state.pendingFullAodGraceUntilMs = now + STANDBY_SCREEN_OFF_HANDOFF_GRACE_MS
        NotificationMediaAodStandbySystemGuards.syncStandbySystemGuards()
        val slept = context?.let { NotificationMediaAodStandbySystemGuards.requestGoToSleep(it) } == true
        if (BuildConfig.DEBUG) {
            HookLogger.i(TAG, "Standby 充电唤醒动画结束，自动请求回落息屏: slept=$slept")
        }
        if (slept) {
            scheduleManualStandbyScreenOffCleanup(controller, state)
        } else {
            state.pendingFullAodGraceUntilMs = 0L
            val animateExit = shouldAnimateStandbyExit(context)
            dismissStandbyOverlay(
                state = state,
                animate = animateExit,
                anchor = if (animateExit) captureExitAnchorForState(controller, state) else null,
                nativeAlbumView = if (animateExit) resolveNativeAlbumViewForState(controller, state) else null,
                liveAnchorProvider = if (animateExit) createLiveAnchorProviderForState(controller, state) else null,
            )
            NotificationMediaAodStandbySystemGuards.syncStandbySystemGuards()
        }
    }

    internal fun exitChargingWakeStandbyToLockScreen(
        controller: Any,
        state: ControllerState,
        reason: String,
    ) {
        if (!state.chargingWakeStandby) return
        val standby = state.standbyOverlay
        clearChargingWakeState(state)
        state.pendingFullAodGraceUntilMs = 0L
        if (reason.startsWith("unplug")) {
            standby?.cancelCharging()
        }
        NotificationMediaAodStandbySystemGuards.syncStandbySystemGuards()
        updatePositionPolling()
        if (BuildConfig.DEBUG) {
            HookLogger.i(TAG, "退出 Standby chargingWakeStandby 返回锁屏: reason=$reason")
        }
        if (standby != null && !standby.isReleased() && !standby.isExiting && !state.fullAod && !state.manualLockScreenStandby) {
            val context = standby.root.context
            val animateExit = shouldAnimateStandbyExit(context)
            dismissStandbyOverlay(
                state = state,
                animate = animateExit,
                anchor = if (animateExit) captureExitAnchorForState(controller, state) else null,
                nativeAlbumView = if (animateExit) resolveNativeAlbumViewForState(controller, state) else null,
                liveAnchorProvider = if (animateExit) createLiveAnchorProviderForState(controller, state) else null,
            )
            NotificationMediaAodStandbySystemGuards.syncStandbySystemGuards()
        }
    }

    internal fun exitChargingWakeStandbyForOverlay(standby: StandbyOverlay, reason: String) {
        val match = synchronized(states) {
            states.entries.firstOrNull { it.value.standbyOverlay === standby }
                ?.let { it.key to it.value }
        } ?: return
        exitChargingWakeStandbyToLockScreen(match.first, match.second, reason)
    }

    internal fun onWakeReasonObserved(reason: Int) {
        if (reason != NotificationMediaAodStandbySystemGuards.WAKE_REASON_PLUGGED_IN) return
        val snapshot = synchronized(states) { states.entries.toList() }
        snapshot.forEach { (controller, state) ->
            val standby = state.standbyOverlay
            if (standby != null && !standby.isReleased() && !standby.isExiting && !state.manualLockScreenStandby) {
                tryPromoteToChargingWakeStandby(controller, state, standby.root.context)
            }
        }
    }

    internal fun onUserExplicitWakeObserved(reason: Int) {
        val snapshot = synchronized(states) { states.entries.toList() }
        snapshot.forEach { (controller, state) ->
            if (state.chargingWakeStandby) {
                exitChargingWakeStandbyToLockScreen(controller, state, "user_wake_$reason")
            }
        }
    }

    internal fun exitManualLockScreenStandby(controller: Any, state: ControllerState) = runOnMain {
        if (!state.manualLockScreenStandby) return@runOnMain
        state.manualLockScreenStandby = false
        state.pendingFullAodGraceUntilMs = 0L
        state.enteringFromDesktop = false
        state.standbyOverlay?.setManualLockScreenMode(
            touchExitEnabled = false,
            preventScreenOffEnabled = false,
            exitMode = RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_MANUAL_EXIT_MODE,
            onManualExitRequested = null,
        )
        val context = state.standbyOverlay?.root?.context ?: (state.holder as? View)?.context
        val animateExit = shouldAnimateStandbyExit(context)
        dismissStandbyOverlay(
            state = state,
            animate = animateExit,
            anchor = if (animateExit) captureExitAnchorForState(controller, state) else null,
            nativeAlbumView = if (animateExit) resolveNativeAlbumViewForState(controller, state) else null,
            liveAnchorProvider = if (animateExit) createLiveAnchorProviderForState(controller, state) else null,
        )
        NotificationMediaAodStandbySystemGuards.syncStandbySystemGuards()
        updatePositionPolling()
    }

    internal fun shouldAnimateStandbyExit(context: Context?): Boolean {
        val directUnlockActive = keyguardGoingAway ||
            SystemClock.uptimeMillis() < directUnlockSuppressUntilMs
        val keyguardLocked = context?.let {
            runCatching { it.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked }.getOrNull()
        }
        return StandbyAodPolicy.shouldAnimateStandbyExit(
            directUnlockActive = directUnlockActive,
            keyguardLocked = keyguardLocked,
        )
    }

    fun hideLockScreenOverlays() = runOnMain {
        synchronized(states) { states.entries.toList() }.forEach { (controller, state) ->
            state.overlay?.let { overlay ->
                if (overlay.root.isShown) {
                    overlay.root.visibility = View.GONE
                    HookLogger.i(TAG, "亮屏事件已隐藏锁屏 AOD 歌词覆盖层")
                }
            }
            if (state.standbyOverlay != null &&
                !state.manualLockScreenStandby &&
                !tryPromoteToChargingWakeStandby(controller, state, state.standbyOverlay?.root?.context)
            ) {
                state.enteringFromDesktop = false
                state.pendingFullAodGraceUntilMs = 0L
                val context = state.standbyOverlay?.root?.context ?: (state.holder as? View)?.context
                val animateExit = shouldAnimateStandbyExit(context)
                dismissStandbyOverlay(
                    state = state,
                    animate = animateExit,
                    anchor = if (animateExit) captureExitAnchorForState(controller, state) else null,
                    nativeAlbumView = if (animateExit) resolveNativeAlbumViewForState(controller, state) else null,
                    liveAnchorProvider = if (animateExit) createLiveAnchorProviderForState(controller, state) else null,
                )
                HookLogger.i(TAG, "亮屏事件已触发全屏 Standby AOD 退场(animate=$animateExit)")
            }
        }
        NotificationMediaAodStandbySystemGuards.syncStandbySystemGuards()
        updatePositionPolling()
    }

    /**
     * 响应 HyperOS `NotifiFullAodController` 在息屏/亮屏 `t=0ms` 发起的全屏息屏过渡，
     * 仅对「全屏 Standby」生效（卡片模式须等系统高度动画结束后由 `onFullAodStateChanged` 挂载）。
     */
    internal fun onFullAodTransitionStarted(entering: Boolean, fromDesktop: Boolean) = runOnMain {
        val textStyle = lockScreenAodTextStyle()
        if (textStyle.lockScreenStyle != RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY) return@runOnMain
        if (entering) {
            onScreenOffForStandby()
        }
        val entries = synchronized(states) { states.entries.toList() }
        if (BuildConfig.DEBUG) {
            HookLogger.i(
                TAG,
                "Standby 全屏息屏过渡起点: entering=$entering, fromDesktop=$fromDesktop, controllers=${entries.size}",
            )
        }
        entries.forEach { (controller, state) ->
            if (entering) {
                state.fullAod = true
                state.enteringFromDesktop = fromDesktop
                safeApply(controller, state)
                if (state.fullAod && (state.standbyOverlay == null || state.pendingFullAodGraceUntilMs > 0L)) {
                    // 若 PowerManager.isInteractive 在去休眠首帧尚有短暂延迟（真机实测可达 50–120ms），
                    // 按 32/80/150ms 多档轻量重检抢在 Full AOD 缩放位移前挂出 Standby（仍严格遵守 !interactive）。
                    for (delayMs in longArrayOf(32L, 80L, 150L)) {
                        mainHandler.postDelayed(
                            {
                                if (state.fullAod && (state.standbyOverlay == null || state.pendingFullAodGraceUntilMs > 0L)) {
                                    safeApply(controller, state)
                                }
                            },
                            delayMs,
                        )
                    }
                }
            } else {
                state.fullAod = false
                state.enteringFromDesktop = false
                if (!state.manualLockScreenStandby &&
                    state.standbyOverlay != null &&
                    !tryPromoteToChargingWakeStandby(controller, state, state.standbyOverlay?.root?.context)
                ) {
                    state.pendingFullAodGraceUntilMs = 0L
                    val context = state.standbyOverlay?.root?.context ?: (state.holder as? View)?.context
                    val animateExit = shouldAnimateStandbyExit(context)
                    dismissStandbyOverlay(
                        state = state,
                        animate = animateExit,
                        anchor = if (animateExit) captureExitAnchorForState(controller, state) else null,
                        nativeAlbumView = if (animateExit) resolveNativeAlbumViewForState(controller, state) else null,
                        liveAnchorProvider = if (animateExit) createLiveAnchorProviderForState(controller, state) else null,
                    )
                }
            }
        }
        NotificationMediaAodStandbySystemGuards.syncStandbySystemGuards()
        updatePositionPolling()
    }

    private fun resolveNativeAlbumViewForState(controller: Any, state: ControllerState): View? {
        val api = resolveApi(controller.javaClass.classLoader) ?: return null
        val holder = state.holder ?: api.getHolder(controller) ?: return null
        return resolveNativeAlbumView(api, holder)
    }

    private fun createLiveAnchorProviderForState(
        controller: Any,
        state: ControllerState,
    ): (() -> StandbyTransitionAnchor?)? {
        val api = resolveApi(controller.javaClass.classLoader) ?: return null
        val holder = state.holder ?: api.getHolder(controller) ?: return null
        val player = runCatching { api.getPlayer(holder) }.getOrNull() ?: return null
        val rootContainer = (player.rootView as? ViewGroup)?.takeIf { it !== player } ?: return null
        return createStandbyLiveAnchorProvider(rootContainer, api, holder, player)
    }

    private fun captureExitAnchorForState(controller: Any, state: ControllerState): StandbyTransitionAnchor? {
        val api = resolveApi(controller.javaClass.classLoader) ?: return null
        val holder = state.holder ?: api.getHolder(controller) ?: return null
        val player = runCatching { api.getPlayer(holder) }.getOrNull() ?: return null
        val rootContainer = (player.rootView as? ViewGroup)?.takeIf { it !== player } ?: return null
        return captureStandbyTransitionAnchor(
            rootContainer = rootContainer,
            api = api,
            holder = holder,
            player = player,
            fromDesktop = false,
        )
    }

    private class ControllerHook(private val methodName: String) : Hooker {
        override fun intercept(chain: Chain): Any? {
            if (SystemUiHookLifetime.retired) return chain.proceed()
            val controller = chain.thisObject ?: return chain.proceed()
            val api = resolveApi(controller.javaClass.classLoader) ?: return chain.proceed()
            val state = states.getOrPut(controller) { ControllerState() }
            MediaCardDiagnosticLogger.log(
                stage = "aod_media_controller",
                event = "callback_begin",
                details = "method=$methodName,controller=${MediaCardDiagnosticLogger.identity(controller)},state=${MediaCardDiagnosticLogger.identity(state)},arg0=${MediaCardDiagnosticLogger.identity(chain.args.firstOrNull())},fullAod=${state.fullAod},playing=${state.playing}",
            )

            if (methodName == "bindMediaData" || methodName == "detach") {
                restoreActions(state)
                if (methodName == "detach") {
                    restoreLockScreenCoverTap(state)
                    clearChargingWakeState(state)
                    state.manualLockScreenStandby = false
                    state.pendingFullAodGraceUntilMs = 0L
                    removeOverlay(state)
                    removeStandbyOverlay(state)
                }
            }

            val result = chain.proceed()
            when (methodName) {
                "attach" -> {
                    state.holder = chain.args.firstOrNull() ?: api.getHolder(controller)
                    state.mediaData = api.getMediaData(controller)
                    state.playing = resolvePlaying(api, controller, state.mediaData)
                    safeApply(controller, state)
                }
                "bindMediaData" -> {
                    state.holder = api.getHolder(controller)
                    state.mediaData = chain.args.firstOrNull() ?: api.getMediaData(controller)
                    state.playing = resolvePlaying(api, controller, state.mediaData)
                    safeApply(controller, state)
                    if (state.fullAod) {
                        (state.holder as? View)?.context?.let {
                            ClassicAodFocusNotificationRecovery.requestAppRefresh(
                                it,
                                "media_data_bound",
                            )
                        }
                    }
                }
                "onFullAodStateChanged" -> {
                    state.fullAod = chain.args.firstOrNull() == true
                    if (!state.fullAod) {
                        state.enteringFromDesktop = false
                    }
                    state.holder = api.getHolder(controller)
                    state.mediaData = api.getMediaData(controller)
                    state.playing = resolvePlaying(api, controller, state.mediaData)
                    HookLogger.i(
                        TAG,
                        "全屏息屏状态: active=${state.fullAod}, playing=${state.playing}, " +
                            "modulePlaying=${LyriconDataBridge.currentPlaybackState}"
                    )
                    safeApply(controller, state)
                    if (state.fullAod) {
                        (state.holder as? View)?.context?.let {
                            ClassicAodFocusNotificationRecovery.requestAppRefresh(
                                it,
                                "full_aod_started",
                            )
                        }
                    }
                }
                "detach" -> {
                    states.remove(controller)
                    DisplayDiagnosticLogger.clear("AOD_LOCK")
                    NotificationMediaAodStandbySystemGuards.syncStandbySystemGuards()
                }
            }
            updatePositionPolling()
            return result
        }
    }

    private class HeaderVisibilityHook : Hooker {
        override fun intercept(chain: Chain): Any? {
            if (SystemUiHookLifetime.retired) return chain.proceed()
            val header = chain.thisObject as? View ?: return chain.proceed()
            val newVisibility = (chain.args.firstOrNull() as? Int) ?: View.GONE
            val result = chain.proceed()
            runOnMain {
                handleMediaHeaderVisibilityChanged(header, newVisibility)
            }
            return result
        }
    }

    internal fun handleMediaHeaderVisibilityChanged(header: View, newVisibility: Int) {
        val becomesVisible = newVisibility == View.VISIBLE
        var hiddenCount = 0
        synchronized(states) { states.entries.toList() }.forEach { (controller, state) ->
            val overlay = state.overlay
            if (BuildConfig.DEBUG && overlay != null) {
                HookLogger.i(
                    TAG,
                    "AOD_HEADER_VIS header=0x" +
                        System.identityHashCode(header).toString(16) +
                        ", new=$newVisibility, shown=${overlay.root.isShown}, " +
                        "matched=${
                            overlay.headerHeightController?.view === header
                        }, overlayHeader=0x${
                            overlay.headerHeightController?.view
                                ?.let { System.identityHashCode(it).toString(16) }
                                ?: "null"
                        }"
                )
            }
            if (becomesVisible) {
                val context = state.standbyOverlay?.root?.context
                    ?: state.overlay?.root?.context
                    ?: header.context
                val interactive = runCatching {
                    context.getSystemService(PowerManager::class.java)?.isInteractive
                }.getOrNull() != false
                val inNonInteractiveFullAod = !interactive && (
                    state.fullAod ||
                        (state.pendingFullAodGraceUntilMs > 0L && monotonicUptimeMs() < state.pendingFullAodGraceUntilMs)
                )
                if (inNonInteractiveFullAod) {
                    if (BuildConfig.DEBUG) {
                        HookLogger.i(
                            TAG,
                            "AOD_HEADER_VIS_IGNORED header=0x" +
                                System.identityHashCode(header).toString(16) +
                                ", fullAod=${state.fullAod}, " +
                                "graceRemainingMs=${(state.pendingFullAodGraceUntilMs - monotonicUptimeMs()).coerceAtLeast(0L)}",
                        )
                    }
                    return@forEach
                }
                if (overlay != null && overlay.root.isShown) {
                    overlay.root.visibility = View.GONE
                    hiddenCount++
                }
                if (state.standbyOverlay != null &&
                    !state.manualLockScreenStandby &&
                    !tryPromoteToChargingWakeStandby(controller, state, state.standbyOverlay?.root?.context)
                ) {
                    state.enteringFromDesktop = false
                    state.pendingFullAodGraceUntilMs = 0L
                    val animateExit = shouldAnimateStandbyExit(context)
                    dismissStandbyOverlay(
                        state = state,
                        animate = animateExit,
                        anchor = if (animateExit) captureExitAnchorForState(controller, state) else null,
                        nativeAlbumView = if (animateExit) resolveNativeAlbumViewForState(controller, state) else null,
                        liveAnchorProvider = if (animateExit) createLiveAnchorProviderForState(controller, state) else null,
                    )
                    hiddenCount++
                }
            }
        }
        if (becomesVisible && hiddenCount > 0) {
            HookLogger.i(
                TAG,
                "锁屏媒体头恢复可见，已立即隐藏 $hiddenCount 个 AOD 歌词覆盖层",
            )
        }
    }

    private class AodPluginHook(private val method: Method) : Hooker {
        override fun intercept(chain: Chain): Any? {
            if (SystemUiHookLifetime.retired) return chain.proceed()
            val aodView = chain.thisObject ?: return chain.proceed()
            val methodName = method.name
            if (BuildConfig.DEBUG && firstAodPluginCallbackClasses.add(aodView.javaClass)) {
                HookLogger.i(
                    TAG,
                    "通知图标式息屏歌词首次回调: " +
                        AodPluginMethodProfile.descriptor(method),
                )
            }
            if (methodName == "onDetachedFromWindow") {
                aodPluginStates.remove(aodView)?.let(::removeAodPluginOverlay)
                DisplayDiagnosticLogger.clear("AOD_CLASSIC")
                updatePositionPolling()
                return chain.proceed()
            }

            val result = chain.proceed()
            val state = aodPluginStates.getOrPut(aodView) { AodPluginState() }
            when (methodName) {
                "makeNormalPanel", "onAttachedToWindow" -> {
                    state.attached = (aodView as? View)?.isAttachedToWindow == true
                    state.playing = LyriconDataBridge.currentPlaybackState == true
                    safeApplyAodPlugin(aodView, state)
                    scheduleAodPluginInitialRefresh(aodView, state)
                    (aodView as? View)?.context?.let {
                        ClassicAodFocusNotificationRecovery.requestAppRefresh(
                            it,
                            "aod_view_attached",
                        )
                    }
                }
                "onAodContentLayoutChange", "onUpdatePositionTimer" -> {
                    state.overlay?.let(::positionAodPluginOverlay)
                    safeApplyAodPlugin(aodView, state)
                }
            }
            updatePositionPolling()
            return result
        }
    }

    private class FullAodApplyBgColorHook(
        private val enableFullAodField: Field,
        private val fromDesktopField: Field?,
    ) : Hooker {
        override fun intercept(chain: Chain): Any? {
            if (SystemUiHookLifetime.retired) return chain.proceed()
            val result = chain.proceed()
            val controller = chain.thisObject
            val entering = runCatching { enableFullAodField.getBoolean(null) }.getOrNull() ?: return result
            val fromDesktop = runCatching {
                if (controller != null) fromDesktopField?.getBoolean(controller) == true else false
            }.getOrDefault(false)
            onFullAodTransitionStarted(entering = entering, fromDesktop = fromDesktop)
            return result
        }
    }

    private class FullAodTransitionCancelHook(
        private val enableFullAodField: Field,
    ) : Hooker {
        override fun intercept(chain: Chain): Any? {
            if (SystemUiHookLifetime.retired) return chain.proceed()
            val result = chain.proceed()
            val entering = runCatching { enableFullAodField.getBoolean(null) }.getOrDefault(false)
            if (!entering) {
                onFullAodTransitionStarted(entering = false, fromDesktop = false)
            }
            return result
        }
    }

    private class DozeHostConstructorHook(
        private val refreshApi: DozeRefreshApi
    ) : Hooker {
        override fun intercept(chain: Chain): Any? {
            if (SystemUiHookLifetime.retired) return chain.proceed()
            val result = chain.proceed()
            chain.thisObject?.let(refreshApi::captureHost)
            return result
        }
    }

    private class ResetRowFullAodStyleHook : Hooker {
        override fun intercept(chain: Chain): Any? {
            if (SystemUiHookLifetime.retired) return chain.proceed()
            // 先于内部 applyBgColor() 同步撤除并置抑制标志，避免生物解锁回退链走 animate=true。
            onDirectUnlockDetected("reset_row_full_aod")
            return chain.proceed()
        }
    }

    private class MiuiBiometricUnlockHook : Hooker {
        override fun intercept(chain: Chain): Any? {
            if (SystemUiHookLifetime.retired) return chain.proceed()
            onDirectUnlockDetected("miui_biometric_unlock")
            return chain.proceed()
        }
    }

    internal fun handleBiometricStartWakeAndUnlock(
        mode: Int?,
        biometricUnlockController: Any? = null,
    ): Boolean {
        if (mode == null || !StandbyAodPolicy.isDirectBiometricUnlockMode(mode)) return false
        if (mode == StandbyAodPolicy.BIOMETRIC_MODE_UNLOCK_COLLAPSING &&
            NotificationMediaAodStandbySystemGuards.isFaceUnlockStayScreenWithoutDismiss(
                biometricUnlockController,
            )
        ) {
            if (BuildConfig.DEBUG) {
                HookLogger.i(TAG, "检测到人脸解锁停留锁屏态 (mode=$mode)，跳过 Standby 误撤")
            }
            return false
        }
        onDirectUnlockDetected("biometric_mode_$mode")
        return true
    }

    private class BiometricStartWakeAndUnlockHook : Hooker {
        override fun intercept(chain: Chain): Any? {
            if (SystemUiHookLifetime.retired) return chain.proceed()
            val mode = chain.args.firstOrNull() as? Int
            handleBiometricStartWakeAndUnlock(mode, chain.thisObject)
            return chain.proceed()
        }
    }

    private class KeyguardGoingAwayHook : Hooker {
        override fun intercept(chain: Chain): Any? {
            if (SystemUiHookLifetime.retired) return chain.proceed()
            val goingAway = chain.args.firstOrNull() as? Boolean ?: false
            if (goingAway) {
                onDirectUnlockDetected("keyguard_going_away")
            } else {
                keyguardGoingAway = false
            }
            return chain.proceed()
        }
    }

    internal fun removeLockScreenCardOverlay(state: ControllerState) {
        removeOverlay(state)
    }

    /** 硬销毁：同步立即释放并摘除（detach / releaseAll / 切换样式 / 宿主变更）。 */
    internal fun removeStandbyOverlay(state: ControllerState) {
        clearChargingWakeState(state)
        cancelNoLyricPendingTimeout(state)
        state.noLyricPendingTrackKey = null
        state.noLyricPendingSinceUptimeMs = 0L
        state.noLyricPendingConfirmed = false
        state.manualLockScreenStandby = false
        val standby = state.standbyOverlay ?: return
        state.standbyOverlay = null
        standby.release()
        NotificationMediaAodStandbySystemGuards.syncStandbySystemGuards()
        updatePositionPolling()
    }

    /**
     * 唤醒类退出：[animate] 为 true 时沿 [anchor] 反向缩回锁屏媒体卡片并退场，结束后自动释放并置空；
     * 幂等（已在退场中时不重启、不提前硬删）。[animate] 为 false 等同 [removeStandbyOverlay]。
     */
    internal fun dismissStandbyOverlay(
        state: ControllerState,
        animate: Boolean = true,
        anchor: StandbyTransitionAnchor? = null,
        nativeAlbumView: View? = null,
        liveAnchorProvider: (() -> StandbyTransitionAnchor?)? = null,
    ) {
        val standby = state.standbyOverlay ?: return
        if (!animate) {
            removeStandbyOverlay(state)
            return
        }
        if (standby.isExiting) return
        standby.animateExit(
            anchor = anchor,
            nativeAlbumView = nativeAlbumView,
            liveAnchorProvider = liveAnchorProvider,
            requestFrameRefresh = { requestAodFrameRefresh(null) },
            onFinished = {
                if (state.standbyOverlay === standby) state.standbyOverlay = null
                standby.release()
                NotificationMediaAodStandbySystemGuards.syncStandbySystemGuards()
            },
        )
        NotificationMediaAodStandbySystemGuards.syncStandbySystemGuards()
        updatePositionPolling()
    }

    internal fun releaseOtherStandbyOverlaysForHost(
        currentState: ControllerState,
        hostContainer: ViewGroup,
    ) {
        val snapshot = synchronized(states) { states.values.toList() }
        snapshot.forEach { otherState ->
            if (otherState !== currentState &&
                otherState.standbyOverlay?.hostContainer === hostContainer
            ) {
                removeStandbyOverlay(otherState)
            }
        }
    }

    internal fun isAnyLockScreenAodActive(
        controllerStates: Iterable<ControllerState>,
    ): Boolean = controllerStates.any { controllerState ->
        (controllerState.aodActive || controllerState.manualLockScreenStandby || controllerState.chargingWakeStandby) &&
            (controllerState.overlay?.root?.isShown == true ||
                controllerState.standbyOverlay?.let { it.root.isShown && !it.isExiting } == true)
    }

    /**
     * 供时间轴驱动判定息屏期间是否仍有需要推进位置的 AOD / Standby / 自定义 AOD 展示面。
     * 采用保守口径：只要任意锁屏 AOD/Standby 处于激活或未退场态，或任意自定义 AOD 插件视图已附着，即视为需要保持轮询。
     */
    internal fun hasAnyActiveAodSurfaceForTimeline(): Boolean {
        if (SystemUiHookLifetime.retired || !isEnabled()) return false
        val lockScreenActive = synchronized(states) {
            states.values.any { state ->
                state.fullAod ||
                    state.aodActive ||
                    state.manualLockScreenStandby ||
                    state.chargingWakeStandby ||
                    state.overlay?.root?.isShown == true ||
                    state.standbyOverlay?.let { !it.isExiting } == true
            }
        }
        if (lockScreenActive) return true
        return synchronized(aodPluginStates) {
            aodPluginStates.values.any { it.attached }
        }
    }

    /** 纳秒级快路径：仅当存在可见且未退场的 StandbyOverlay 且通知提醒非关闭时返回 true。 */
    internal fun isStandbyNotificationReady(): Boolean {
        if (SystemUiHookLifetime.retired || !isEnabled()) return false
        val hasVisibleStandby = synchronized(states) {
            states.values.any { state ->
                (state.aodActive || state.manualLockScreenStandby || state.chargingWakeStandby) &&
                    state.standbyOverlay?.let { it.root.isShown && !it.isExiting } == true
            }
        }
        if (!hasVisibleStandby) return false
        return StandbyNotificationPolicy.isEnabled(prefs.readStandbyNotificationMode())
    }

    internal fun standbyNotificationContext(): Context? = synchronized(states) {
        states.values.firstNotNullOfOrNull { state ->
            state.standbyOverlay?.root?.context ?: (state.holder as? View)?.context
        }
    }

    internal fun dispatchStandbyNotification(
        sbn: StatusBarNotification,
        rankingMap: NotificationListenerService.RankingMap? = null,
        ranking: NotificationListenerService.Ranking? = null,
    ) = runOnMain {
        if (SystemUiHookLifetime.retired || !isEnabled()) return@runOnMain
        val activeStandbys = synchronized(states) {
            states.values.mapNotNull { state ->
                if (!state.aodActive && !state.manualLockScreenStandby && !state.chargingWakeStandby) null
                else state.standbyOverlay?.takeIf { it.root.isShown && !it.isExiting }
            }
        }
        if (activeStandbys.isEmpty()) {
            if (BuildConfig.DEBUG) {
                HookLogger.d(TAG, "跳过 Standby 白名单通知: pkg=${sbn.packageName}, reason=no_active_standby")
            }
            return@runOnMain
        }

        val mode = prefs.readStandbyNotificationMode()
        if (!StandbyNotificationPolicy.isEnabled(mode)) return@runOnMain
        val whitelist = prefs.readStandbyNotificationWhitelist()
        val hostContext = activeStandbys.first().root.context
        val extracted = StandbyNotificationHooker.extractNotification(
            sbn = sbn,
            rankingMap = rankingMap,
            ranking = ranking,
            appNameResolver = { pkg -> StandbyNotificationHooker.resolveAppName(hostContext, pkg) },
        ) ?: return@runOnMain

        val nowUptimeMs = SystemClock.uptimeMillis()
        val suppressionReason = StandbyNotificationPolicy.evaluateSuppressionReason(
            mode = mode,
            whitelist = whitelist,
            candidate = extracted.candidate,
            dedupeTracker = standbyNotificationDedupe,
            nowUptimeMs = nowUptimeMs,
            ownPackageName = StandbyNotificationPolicy.MODULE_PACKAGE_NAME,
        )
        if (suppressionReason != null) {
            if (BuildConfig.DEBUG &&
                StandbyNotificationPolicy.isPackageWhitelisted(extracted.candidate.packageName, whitelist)
            ) {
                HookLogger.d(
                    TAG,
                    "跳过 Standby 白名单通知: pkg=${extracted.candidate.packageName}, " +
                        "reason=$suppressionReason, importance=${extracted.candidate.importance}, " +
                        "groupSummary=${extracted.candidate.isGroupSummary}, " +
                        "ongoing=${extracted.candidate.isOngoing}, " +
                        "ambient=${extracted.candidate.isAmbient}, " +
                        "dndMatch=${extracted.candidate.matchesInterruptionFilter}",
                )
            }
            return@runOnMain
        }
        standbyNotificationDedupe.recordShown(extracted.candidate, nowUptimeMs)

        val locale = StandbyClockPolicy.resolveLocale(
            hostContext.resources.configuration.locales.takeIf { !it.isEmpty }?.get(0),
        )
        var payload = StandbyNotificationPolicy.buildPayload(
            mode = mode,
            candidate = extracted.candidate,
            locale = locale,
        )
        val appIcon = StandbyNotificationHooker.resolveAppIcon(
            context = hostContext,
            packageName = payload.packageName,
            fallbackSmallIcon = extracted.smallIcon,
        )
        val mainIcon: android.graphics.drawable.Drawable?
        val badgeIcon: android.graphics.drawable.Drawable?
        if (payload.useCircularAvatar) {
            val avatar = StandbyNotificationHooker.resolveAvatarDrawable(hostContext, extracted)
            if (avatar != null) {
                mainIcon = avatar
                badgeIcon = appIcon
                if (badgeIcon == null) {
                    payload = payload.copy(hasAppBadge = false)
                }
            } else {
                payload = payload.copy(useCircularAvatar = false, hasAppBadge = false)
                mainIcon = appIcon
                badgeIcon = null
            }
        } else {
            mainIcon = appIcon
            badgeIcon = null
        }

        activeStandbys.forEach { standby ->
            standby.showNotification(
                payload = payload,
                mainIcon = mainIcon,
                badgeIcon = badgeIcon,
                requestFrameRefresh = { requestAodFrameRefresh(null) },
            )
        }
        if (BuildConfig.DEBUG) {
            HookLogger.i(
                TAG,
                "全屏 Standby 通知提醒已展示: pkg=${payload.packageName}, mode=${payload.mode}, stageTwo=${payload.supportsStageTwo}",
            )
        }
    }

    internal fun dispatchStandbyChargingEvent(
        levelPercent: Int,
        status: Int,
        plugged: Int,
        wireState: Int,
        fromControllerHook: Boolean,
    ) = runOnMain {
        if (SystemUiHookLifetime.retired || !isEnabled()) return@runOnMain
        val snapshot = synchronized(states) { states.entries.toList() }
        val pluggedActive = StandbyChargingPolicy.isPluggedCharging(plugged, wireState, status)
        if (!pluggedActive) {
            snapshot.forEach { (controller, state) ->
                if (state.chargingWakeStandby && !state.manualLockScreenStandby && !state.chargingWakeForUnplug) {
                    transitionPlugChargingWakeToUnplugReturnSleep(controller, state)
                }
            }
        } else {
            snapshot.forEach { (controller, state) ->
                if (state.chargingWakeStandby && state.chargingWakeForUnplug && !state.manualLockScreenStandby) {
                    val standby = state.standbyOverlay
                    if (standby != null && !standby.isReleased() && !standby.isExiting) {
                        val now = monotonicUptimeMs()
                        activatePluggedChargingWakeStandby(
                            controller = controller,
                            state = state,
                            standby = standby,
                            resolveContext = standby.root.context,
                            now = now,
                            wakeReason = NotificationMediaAodStandbySystemGuards.resolveRecentWakeReason(now),
                            plugEdgeAge = NotificationMediaAodStandbySystemGuards.recentPlugInEdgeElapsedMs(now),
                            recoveryReason = "dispatch_replug_event",
                        )
                    }
                }
            }
        }
        val activeStandbys = snapshot.mapNotNull { (_, state) ->
            if (!state.aodActive &&
                !state.manualLockScreenStandby &&
                !(state.chargingWakeStandby && (!state.chargingWakeForUnplug || pluggedActive))
            ) null
            else state.standbyOverlay?.takeIf { !it.isReleased() && !it.isExiting && it.root.isShown }
        }
        if (activeStandbys.isEmpty()) return@runOnMain
        activeStandbys.forEach { standby ->
            standby.handleChargingEvent(
                levelPercent = levelPercent,
                status = status,
                plugged = plugged,
                wireState = wireState,
                fromControllerHook = fromControllerHook,
                requestFrameRefresh = { requestAodFrameRefresh(null) },
            )
        }
    }

    private fun removeOverlay(state: ControllerState) {
        val overlay = state.overlay ?: return
        runCatching { AodLyricTransition.finish(overlay) }
        overlay.lifetime.dispose()
        // 宿主销毁即释放息屏绘制窗口；正常路径由 1s 超时兜底，这里消除残留窗口。
        if (overlay.drawWakeLock.isHeld) overlay.drawWakeLock.release()
        restorePlayerHeight(overlay, state.fullAod)
        (overlay.root.parent as? ViewGroup)?.removeView(overlay.root)
        state.overlay = null
    }

    private fun removeAodPluginOverlay(state: AodPluginState) {
        val overlay = state.overlay ?: return
        runCatching { AodLyricTransition.finish(overlay) }
        overlay.detached = true
        overlay.preDrawListener?.let { listener ->
            if (overlay.aodRoot.viewTreeObserver.isAlive) {
                overlay.aodRoot.viewTreeObserver.removeOnPreDrawListener(listener)
            }
        }
        if (overlay.drawWakeLock.isHeld) overlay.drawWakeLock.release()
        (overlay.root.parent as? ViewGroup)?.removeView(overlay.root)
        state.overlay = null
    }

    internal fun applyContentAlignment(
        overlay: LyricOverlay,
        content: AodLyricContent,
    ) {
        applyAlignment(
            views = listOf(overlay.main, overlay.translation),
            alignment = content.mainAlignment,
        )
        applyAlignment(
            views = listOf(overlay.backing, overlay.backingTranslation),
            alignment = content.backingAlignment,
        )
        applyAlignment(
            views = listOf(overlay.overlappingMain, overlay.overlappingTranslation),
            alignment = content.overlappingAlignment,
        )
        applyAlignment(
            views = listOf(
                overlay.overlappingBacking,
                overlay.overlappingBackingTranslation
            ),
            alignment = content.overlappingBackingAlignment,
        )
        applyAlignment(listOf(overlay.next), content.nextAlignment)
        overlay.appliedMainAlignment = content.mainAlignment
        overlay.appliedBackingAlignment = content.backingAlignment
        overlay.appliedOverlappingAlignment = content.overlappingAlignment
        overlay.appliedOverlappingBackingAlignment = content.overlappingBackingAlignment
        overlay.appliedNextAlignment = content.nextAlignment
    }

    internal fun applyContentAlignment(
        overlay: AodPluginOverlay,
        content: AodLyricContent,
    ) {
        applyAlignment(
            views = listOf(overlay.main, overlay.translation),
            alignment = content.mainAlignment,
        )
        val songInfoGravity = AodMediaLyricPolicy.embeddedSongInfoGravity(
            prefs?.let(ClassicAodSongInfoConfig::embeddedPosition)
                ?: RootConstants.DEFAULT_HOOK_CLASSIC_AOD_SONG_INFO_POSITION
        )
        overlay.songInfoRow.gravity = songInfoGravity
        overlay.songInfo.gravity = songInfoGravity
        applyAlignment(
            views = listOf(overlay.backing, overlay.backingTranslation),
            alignment = content.backingAlignment,
        )
        applyAlignment(
            views = listOf(overlay.overlappingMain, overlay.overlappingTranslation),
            alignment = content.overlappingAlignment,
        )
        applyAlignment(
            views = listOf(
                overlay.overlappingBacking,
                overlay.overlappingBackingTranslation
            ),
            alignment = content.overlappingBackingAlignment,
        )
        applyAlignment(listOf(overlay.next), content.nextAlignment)
        overlay.appliedMainAlignment = content.mainAlignment
        overlay.appliedBackingAlignment = content.backingAlignment
        overlay.appliedOverlappingAlignment = content.overlappingAlignment
        overlay.appliedOverlappingBackingAlignment = content.overlappingBackingAlignment
        overlay.appliedNextAlignment = content.nextAlignment
    }

    private fun applyAlignment(
        views: List<TextView>,
        alignment: AodLyricAlignment,
    ) {
        val gravity = when (alignment) {
            AodLyricAlignment.LEFT -> Gravity.LEFT
            AodLyricAlignment.CENTER -> Gravity.CENTER_HORIZONTAL
            AodLyricAlignment.RIGHT -> Gravity.RIGHT
        }
        views.forEach { view ->
            if (view.gravity != gravity) {
                view.gravity = gravity
            }
        }
    }

    internal fun applyLockScreenTextStyle(
        overlay: LyricOverlay,
        style: AodTextStyleConfig,
        mainTypefaceView: TextView,
        translationTypefaceView: TextView,
    ) {
        overlay.main.typeface = mainTypefaceView.typeface
        overlay.backing.typeface = mainTypefaceView.typeface
        overlay.overlappingMain.typeface = mainTypefaceView.typeface
        overlay.overlappingBacking.typeface = mainTypefaceView.typeface
        overlay.translation.typeface = translationTypefaceView.typeface
        overlay.backingTranslation.typeface = translationTypefaceView.typeface
        overlay.overlappingTranslation.typeface = translationTypefaceView.typeface
        overlay.overlappingBackingTranslation.typeface = translationTypefaceView.typeface
        overlay.main.setTextSize(TypedValue.COMPLEX_UNIT_SP, style.mainTextSize.toFloat())
        overlay.backing.setTextSize(TypedValue.COMPLEX_UNIT_SP, style.backingTextSize.toFloat())
        overlay.overlappingMain.setTextSize(
            TypedValue.COMPLEX_UNIT_SP,
            style.mainTextSize.toFloat(),
        )
        overlay.overlappingBacking.setTextSize(
            TypedValue.COMPLEX_UNIT_SP,
            style.backingTextSize.toFloat(),
        )
        overlay.translation.setTextSize(
            TypedValue.COMPLEX_UNIT_SP,
            style.translationTextSize.toFloat(),
        )
        overlay.backingTranslation.setTextSize(
            TypedValue.COMPLEX_UNIT_SP,
            style.translationTextSize.toFloat(),
        )
        overlay.overlappingTranslation.setTextSize(
            TypedValue.COMPLEX_UNIT_SP,
            style.translationTextSize.toFloat(),
        )
        overlay.overlappingBackingTranslation.setTextSize(
            TypedValue.COMPLEX_UNIT_SP,
            style.translationTextSize.toFloat(),
        )
        val nextUsesBackingStyle =
            style.nextLyricStyle == RootConstants.AOD_NEXT_LYRIC_STYLE_BACKING
        overlay.next.typeface = if (nextUsesBackingStyle) {
            mainTypefaceView.typeface
        } else {
            translationTypefaceView.typeface
        }
        overlay.next.setTextSize(
            TypedValue.COMPLEX_UNIT_SP,
            if (nextUsesBackingStyle) {
                style.backingTextSize.toFloat()
            } else {
                style.translationTextSize.toFloat()
            },
        )
        overlay.appliedTextStyle = style
    }

    internal fun applyClassicTextStyle(
        overlay: AodPluginOverlay,
        style: AodTextStyleConfig,
    ) {
        overlay.songInfo.typeface = overlay.translation.typeface
        overlay.songInfo.setTextColor(0xCCFFFFFF.toInt())
        overlay.songInfo.setTextSize(
            TypedValue.COMPLEX_UNIT_SP,
            style.translationTextSize.toFloat(),
        )
        overlay.main.setTextSize(TypedValue.COMPLEX_UNIT_SP, style.mainTextSize.toFloat())
        overlay.backing.setTextSize(TypedValue.COMPLEX_UNIT_SP, style.backingTextSize.toFloat())
        overlay.overlappingMain.setTextSize(
            TypedValue.COMPLEX_UNIT_SP,
            style.mainTextSize.toFloat(),
        )
        overlay.overlappingBacking.setTextSize(
            TypedValue.COMPLEX_UNIT_SP,
            style.backingTextSize.toFloat(),
        )
        overlay.translation.setTextSize(
            TypedValue.COMPLEX_UNIT_SP,
            style.translationTextSize.toFloat(),
        )
        overlay.backingTranslation.setTextSize(
            TypedValue.COMPLEX_UNIT_SP,
            style.translationTextSize.toFloat(),
        )
        overlay.overlappingTranslation.setTextSize(
            TypedValue.COMPLEX_UNIT_SP,
            style.translationTextSize.toFloat(),
        )
        overlay.overlappingBackingTranslation.setTextSize(
            TypedValue.COMPLEX_UNIT_SP,
            style.translationTextSize.toFloat(),
        )
        val nextUsesBackingStyle =
            style.nextLyricStyle == RootConstants.AOD_NEXT_LYRIC_STYLE_BACKING
        overlay.next.typeface = if (nextUsesBackingStyle) {
            overlay.main.typeface
        } else {
            overlay.translation.typeface
        }
        overlay.next.setTextColor(
            if (nextUsesBackingStyle) 0xFFFFFFFF.toInt() else 0xCCFFFFFF.toInt()
        )
        overlay.next.setTextSize(
            TypedValue.COMPLEX_UNIT_SP,
            if (nextUsesBackingStyle) {
                style.backingTextSize.toFloat()
            } else {
                style.translationTextSize.toFloat()
            },
        )
        overlay.appliedTextStyle = style
    }

    internal fun resolvePlaying(api: NativeApi, controller: Any, mediaData: Any?): Boolean {
        return LyriconDataBridge.currentPlaybackState
            ?: api.isControllerPlaying(controller)
            ?: api.isPlaying(mediaData)
    }

    internal fun isEnabled(): Boolean = prefs?.getBoolean(
        RootConstants.KEY_HOOK_ENABLE_AOD_LYRICS,
        RootConstants.DEFAULT_HOOK_ENABLE_AOD_LYRICS
    ) ?: RootConstants.DEFAULT_HOOK_ENABLE_AOD_LYRICS

    internal fun resolveApi(classLoader: ClassLoader?): NativeApi? {
        classLoader ?: return null
        nativeApis[classLoader]?.let { return it }
        return runCatching { NativeApi.create(classLoader) }
            .onSuccess { nativeApis[classLoader] = it }
            .onFailure { HookLogger.w(TAG, "息屏歌词接口不可用: reason=${it.message}") }
            .getOrNull()
    }

    internal fun resolveAodPluginApi(classLoader: ClassLoader?): AodPluginApi? {
        classLoader ?: return null
        aodPluginApis[classLoader]?.let { return it }
        return runCatching { AodPluginApi.create(classLoader) }
            .onSuccess { aodPluginApis[classLoader] = it }
            .onFailure {
                HookLogger.w(TAG, "通知图标式息屏歌词接口不可用: reason=${it.message}")
            }
            .getOrNull()
    }

    internal fun requestAodFrameRefresh(classLoader: ClassLoader?) {
        val refreshApi = classLoader?.let(dozeRefreshApis::get)
            ?: synchronized(dozeRefreshApis) { dozeRefreshApis.values.firstOrNull() }
        if (refreshApi == null) {
            MediaCardDiagnosticLogger.log(
                stage = "aod_refresh",
                event = "native_frame_refresh_skipped",
                reason = "api_unavailable",
                details = "classLoader=${MediaCardDiagnosticLogger.identity(classLoader)}",
            )
            HookLogger.w(TAG, "跳过 AOD 原生帧刷新: reason=api_unavailable")
            return
        }
        try {
            refreshApi.requestTick()
            MediaCardDiagnosticLogger.log(
                stage = "aod_refresh",
                event = "native_frame_refresh_requested",
                details = "api=${MediaCardDiagnosticLogger.identity(refreshApi)},classLoader=${MediaCardDiagnosticLogger.identity(classLoader)}",
            )
        } catch (error: Throwable) {
            MediaCardDiagnosticLogger.log(
                stage = "aod_refresh",
                event = "native_frame_refresh_failed",
                reason = "exception",
                details = "error=${MediaCardDiagnosticLogger.sanitize(error.message)}",
            )
            HookLogger.e(TAG, "请求 AOD 原生帧刷新失败", error)
            throw error
        }
    }

    private inline fun runOnMain(crossinline action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) action()
        else mainHandler.post { action() }
    }


    internal fun updateLockScreenLineSpacing(overlay: LyricOverlay) {
        val density = overlay.root.resources.displayMetrics.density
        val normalMargin = (LOCK_SCREEN_AOD_LINE_GAP_DP * density).toInt()
        val groupMargin = (LOCK_SCREEN_AOD_GROUP_GAP_DP * density).toInt()
        val views = orderedLyricViews(
            overlay,
            overlay.appliedTextStyle?.swapTranslation == true,
        )
        val firstVisible = views.firstOrNull { it.visibility == View.VISIBLE }
        val firstBackingRow = views
            .filter { it === overlay.backing || it === overlay.backingTranslation }
            .firstOrNull { it.visibility == View.VISIBLE }
        val primaryVisibleCount = listOf(overlay.main, overlay.translation)
            .count { it.visibility == View.VISIBLE }
        views.forEach { view ->
            val params = view.layoutParams as? LinearLayout.LayoutParams ?: return@forEach
            val targetMargin = when {
                view === firstVisible -> 0
                view === firstBackingRow && primaryVisibleCount > 1 -> groupMargin
                else -> normalMargin
            }
            if (params.topMargin != targetMargin) {
                params.topMargin = targetMargin
                view.layoutParams = params
            }
        }
    }

    internal fun applyLyricRowOrder(
        overlay: LyricOverlay,
        swapTranslation: Boolean,
    ) {
        reorderLyricViews(
            root = overlay.root,
            orderedViews = orderedLyricViews(overlay, swapTranslation),
        )
    }

    internal fun applyLyricRowOrder(
        overlay: AodPluginOverlay,
        swapTranslation: Boolean,
    ) {
        reorderLyricViews(
            root = overlay.root,
            orderedViews = orderedLyricViews(overlay, swapTranslation),
        )
    }

    internal fun orderedLyricViews(
        overlay: LyricOverlay,
        swapTranslation: Boolean,
    ): List<TextView> = AodMediaLyricPolicy.orderedLyricRows(swapTranslation).map { row ->
        when (row) {
            AodLyricRow.MAIN -> overlay.main
            AodLyricRow.TRANSLATION -> overlay.translation
            AodLyricRow.BACKING -> overlay.backing
            AodLyricRow.BACKING_TRANSLATION -> overlay.backingTranslation
            AodLyricRow.OVERLAPPING_MAIN -> overlay.overlappingMain
            AodLyricRow.OVERLAPPING_TRANSLATION -> overlay.overlappingTranslation
            AodLyricRow.OVERLAPPING_BACKING -> overlay.overlappingBacking
            AodLyricRow.OVERLAPPING_BACKING_TRANSLATION ->
                overlay.overlappingBackingTranslation
            AodLyricRow.NEXT -> overlay.next
        }
    }

    internal fun orderedLyricViews(
        overlay: AodPluginOverlay,
        swapTranslation: Boolean,
    ): List<TextView> = AodMediaLyricPolicy.orderedLyricRows(swapTranslation).map { row ->
        when (row) {
            AodLyricRow.MAIN -> overlay.main
            AodLyricRow.TRANSLATION -> overlay.translation
            AodLyricRow.BACKING -> overlay.backing
            AodLyricRow.BACKING_TRANSLATION -> overlay.backingTranslation
            AodLyricRow.OVERLAPPING_MAIN -> overlay.overlappingMain
            AodLyricRow.OVERLAPPING_TRANSLATION -> overlay.overlappingTranslation
            AodLyricRow.OVERLAPPING_BACKING -> overlay.overlappingBacking
            AodLyricRow.OVERLAPPING_BACKING_TRANSLATION ->
                overlay.overlappingBackingTranslation
            AodLyricRow.NEXT -> overlay.next
        }
    }

    private fun reorderLyricViews(
        root: LinearLayout,
        orderedViews: List<TextView>,
    ) {
        val currentOrder = (0 until root.childCount)
            .map(root::getChildAt)
            .filter { it in orderedViews }
        if (currentOrder == orderedViews) return
        val firstLyricIndex = orderedViews
            .map(root::indexOfChild)
            .filter { it >= 0 }
            .minOrNull()
            ?: return
        orderedViews.forEach(root::removeView)
        orderedViews.forEachIndexed { index, view ->
            root.addView(view, firstLyricIndex + index)
        }
    }

}
