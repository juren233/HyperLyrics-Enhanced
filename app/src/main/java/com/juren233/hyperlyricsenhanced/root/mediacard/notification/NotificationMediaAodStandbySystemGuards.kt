/* Copyright 2026 juren233 */
@file:Suppress("PrivateApi")

package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.animation.Animator
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.os.PowerManager
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.root.reload.SystemUiHookLifetime
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger
import io.github.libxposed.api.XposedInterface.Chain
import io.github.libxposed.api.XposedInterface.HookHandle
import io.github.libxposed.api.XposedInterface.Hooker
import io.github.libxposed.api.XposedModule
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.WeakHashMap

/**
 * 手动亮屏全屏 Standby 期间的系统级隔离守卫：
 * 1. 通过 Hook `NotificationShadeWindowView.dispatchTouchEvent` 拦截全部锁屏功能手势与点击，
 *    仅转发给当前活跃的手动亮屏 Standby 覆盖层执行既定退出方式；
 * 2. 当开启「阻止锁屏状态下Standby息屏」时，双层暂停屏下/硬件指纹识别与 GXZW 图标展示，
 *    在退出、息屏进入 fullAod、解锁、关开关、detach 或热重载时立即同步恢复。
 */
internal object NotificationMediaAodStandbySystemGuards {
    internal const val NOTIFICATION_SHADE_WINDOW_VIEW_CLASS =
        "com.android.systemui.shade.NotificationShadeWindowView"
    internal const val KEYGUARD_UPDATE_MONITOR_CLASS =
        "com.android.keyguard.KeyguardUpdateMonitor"
    internal const val MIUI_GXZW_MANAGER_CLASS =
        "com.miui.keyguard.biometrics.fod.MiuiGxzwManager"
    internal const val MIUI_GXZW_ICON_VIEW_CLASS =
        "com.miui.keyguard.biometrics.fod.MiuiGxzwIconView"
    internal const val MIUI_FINGERPRINT_FACTORY_CLASS =
        "com.miui.keyguard.biometrics.fod.MiuiFingerPrintFactory"
    internal const val MIUI_CHARGE_CONTROLLER_CLASS =
        "com.miui.charge.MiuiChargeController"
    internal const val DEVICE_NOTIFICATION_LISTENER_CLASS =
        "com.android.systemui.devicenotification.listener.DeviceNotificationListenerImpl"
    internal const val INTERFACES_IMPL_MANAGER_CLASS =
        "com.miui.systemui.interfacesmanager.InterfacesImplManager"
    internal const val KEYGUARD_LIFECYCLE_HANDLER_CLASS =
        "com.android.systemui.keyguard.KeyguardLifecyclesDispatcher\$KeyguardLifecycleHandler"
    internal const val WAKEFULNESS_LIFECYCLE_DELEGATE_CLASS =
        "com.miui.keyguard.WakefulnessLifecycleDelegate"
    internal const val DEVICE_ENTRY_FACE_AUTH_REPOSITORY_CLASS =
        "com.android.systemui.deviceentry.data.repository.DeviceEntryFaceAuthRepositoryImpl"
    internal const val MIUI_FACE_UNLOCK_MANAGER_INTERFACE_CLASS =
        "com.miui.interfaces.keyguard.IMiuiFaceUnlockManager"
    internal const val MIUI_KUM_INJECTOR_STUB_CLASS =
        "com.android.keyguard.stub.MiuiKeyguardUpdateMonitorInjectorStub"
    internal const val MSG_STARTED_WAKING_UP = 4
    internal const val WAKE_REASON_UNKNOWN = 0
    internal const val WAKE_REASON_POWER_BUTTON = 1
    internal const val WAKE_REASON_PLUGGED_IN = 3
    internal const val WAKE_REASON_WINDOW_MS = 2_000L
    internal const val PLUG_EDGE_CORRELATION_WINDOW_MS = 1_500L

    internal const val BIOMETRIC_ACTION_UPDATE = 2
    internal const val CHARGE_DISMISS_REASON_OCCLUDED = "isOccluded"
    internal const val CHARGE_NOTIFY_ID = "charge"

    private const val SNAPSHOT_TAG_KEYGUARD_UPDATE_MONITOR = "kum"
    private const val SNAPSHOT_TAG_GXZW_MANAGER = "gxzw"
    private const val SNAPSHOT_TAG_MIUI_CHARGE_CONTROLLER = "mcc"
    private const val SNAPSHOT_TAG_DEVICE_NOTIFICATION_LISTENER = "dnl"
    private const val SNAPSHOT_TAG_WAKEFULNESS_LIFECYCLE = "wfl"
    private const val SNAPSHOT_TAG_FACE_AUTH_REPOSITORY = "far"

    internal data class BatteryStatusSnapshot(
        val level: Int,
        val status: Int,
        val plugged: Int,
        val wireState: Int,
    )

    private class TouchInterceptStream(
        val targetRootRef: WeakReference<StandbyRootView>,
        var activeStandbyAvailable: Boolean = true,
        val chargingWakeExitOnly: Boolean = false,
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val touchStreams = WeakHashMap<View, TouchInterceptStream>()

    @Volatile
    private var appliedFingerprintBlocked: Boolean = false
    @Volatile
    private var appliedFaceAuthBlocked: Boolean = false
    @Volatile
    private var appliedChargeOverlaySuppressed: Boolean = false
    private var hostClassLoaderRef: WeakReference<ClassLoader>? = null
    private var keyguardUpdateMonitorRef: WeakReference<Any>? = null
    private var gxzwManagerRef: WeakReference<Any>? = null
    private var miuiChargeControllerRef: WeakReference<Any>? = null
    private var deviceNotificationListenerRef: WeakReference<Any>? = null
    private var wakefulnessLifecycleRef: WeakReference<Any>? = null
    private var faceAuthRepositoryRef: WeakReference<Any>? = null

    @Volatile
    private var lastWakeReason: Int? = null
    @Volatile
    private var lastWakeReasonUptimeMs: Long = 0L
    @Volatile
    private var lastPlugInEdgeUptimeMs: Long = 0L
    @Volatile
    private var lastUnplugEdgeUptimeMs: Long = 0L
    @Volatile
    private var lastObservedPluggedActive: Boolean? = null
    @Volatile
    private var lastBatteryStatusSnapshot: BatteryStatusSnapshot? = null
    private val batterySnapshotLock = Any()
    private var batterySnapshotSeq: Long = 0L
    private var batteryEdgeSeq: Long = 0L
    @Volatile
    private var lastPlugInEdgeSeq: Long = 0L
    @Volatile
    private var lastUnplugEdgeSeq: Long = 0L
    @Volatile
    private var lastObservedSnapshotSeq: Long = 0L
    @Volatile
    private var lastObservedSnapshotSource: String? = null
    @Volatile
    private var lastControllerSnapshot: BatteryStatusSnapshot? = null
    @Volatile
    private var lastControllerSnapshotSeq: Long = 0L
    @Volatile
    private var lastStickySnapshot: BatteryStatusSnapshot? = null
    @Volatile
    private var lastStickySnapshotSeq: Long = 0L
    @Volatile
    private var sleepRequesterOverrideForTest: ((Context) -> Boolean)? = null
    @Volatile
    private var recentWakeReasonOverrideForTest: Int? = null
    private var faceUnlockManagerOverrideForTest: Any? = null
    private var kumInjectorStubOverrideForTest: Any? = null

    private var updateFingerprintListeningOwner: Class<*>? = null
    private var updateFingerprintListeningMethod: Method? = null
    private var gxzwMethodOwner: Class<*>? = null
    private var updateGxzwStateMethod: Method? = null
    private var getKeyguardAuthenMethod: Method? = null
    private var miuiChargeOwner: Class<*>? = null
    private var dismissChargeAnimationMethod: Method? = null
    private var showMissedTipMethod: Method? = null
    private var chargeShowingField: Field? = null
    private var wirelessSlowlyViewField: Field? = null
    private var miuiChargeBatteryStatusField: Field? = null
    private var deviceNotifOwner: Class<*>? = null
    private var chargeIslandShowingField: Field? = null
    private var chargeValueAnimatorField: Field? = null
    private var deviceNotifHandlerField: Field? = null
    private var wakeHandlerLifecycleField: Field? = null
    private var wakeHandlerLifecycleSearched: Boolean = false
    private var wakefulnessLastReasonField: Field? = null
    private var wakefulnessLastReasonSearched: Boolean = false
    private var powerGoToSleepMethod: Method? = null
    private var powerGoToSleepSearched: Boolean = false

    internal val isAppliedFingerprintBlockedForTest: Boolean
        get() = appliedFingerprintBlocked

    internal val isAppliedFaceAuthBlockedForTest: Boolean
        get() = appliedFaceAuthBlocked

    internal val isAppliedChargeOverlaySuppressedForTest: Boolean
        get() = appliedChargeOverlaySuppressed

    internal val activeTouchStreamCountForTest: Int
        get() = touchStreams.size

    internal fun isManualStandbyFingerprintBlocked(): Boolean =
        !SystemUiHookLifetime.retired && appliedFingerprintBlocked

    internal fun isStandbyFaceAuthBlocked(): Boolean =
        !SystemUiHookLifetime.retired && appliedFaceAuthBlocked

    internal fun isStandbyChargeOverlaySuppressed(): Boolean =
        !SystemUiHookLifetime.retired && appliedChargeOverlaySuppressed

    internal fun installHooks(
        xposedModule: XposedModule,
        classLoader: ClassLoader,
        handles: MutableList<HookHandle>,
    ): Pair<Int, Int> {
        hostClassLoaderRef = WeakReference(classLoader)
        var shadeTouchHookCount = 0
        var fingerprintHookCount = 0

        runCatching { classLoader.loadClass(NOTIFICATION_SHADE_WINDOW_VIEW_CLASS) }
            .onSuccess { shadeWindowClass ->
                runCatching {
                    val dispatchTouch = shadeWindowClass.getDeclaredMethod(
                        "dispatchTouchEvent",
                        MotionEvent::class.java,
                    ).apply { isAccessible = true }
                    xposedModule.deoptimize(dispatchTouch)
                    handles += xposedModule.hook(dispatchTouch)
                        .intercept(ShadeWindowDispatchTouchHook())
                    shadeTouchHookCount++
                }.onFailure {
                    HookLogger.w(
                        NotificationMediaAodLyricHooker.TAG,
                        "安装锁屏 Standby 触控拦截 Hook 失败（可忽略）",
                        it,
                    )
                }
            }

        runCatching { classLoader.loadClass(KEYGUARD_UPDATE_MONITOR_CLASS) }
            .onSuccess { kumClass ->
                runCatching {
                    val shouldListen = kumClass.getDeclaredMethod(
                        "shouldListenForFingerprint",
                        Boolean::class.javaPrimitiveType,
                    ).apply { isAccessible = true }
                    val updateListening = kumClass.getDeclaredMethod(
                        "updateFingerprintListeningState",
                        Int::class.javaPrimitiveType,
                    ).apply { isAccessible = true }
                    xposedModule.deoptimize(updateListening)
                    xposedModule.deoptimize(shouldListen)
                    handles += xposedModule.hook(shouldListen)
                        .intercept(ShouldListenForFingerprintHook())
                    fingerprintHookCount++
                }.onFailure {
                    HookLogger.w(
                        NotificationMediaAodLyricHooker.TAG,
                        "安装 Standby 指纹监听门控 Hook 失败（可忽略）",
                        it,
                    )
                }
            }

        runCatching { classLoader.loadClass(MIUI_GXZW_MANAGER_CLASS) }
            .onSuccess { gxzwClass ->
                runCatching {
                    val dismissIcon = gxzwClass.getDeclaredMethod(
                        "dismissGxzwIconView",
                        Boolean::class.javaPrimitiveType,
                    ).apply { isAccessible = true }
                    xposedModule.deoptimize(dismissIcon)
                    handles += xposedModule.hook(dismissIcon)
                        .intercept(DismissGxzwIconHook())
                    fingerprintHookCount++
                }.onFailure {
                    HookLogger.w(
                        NotificationMediaAodLyricHooker.TAG,
                        "安装 Standby GXZW 图标隐藏 Hook 失败（可忽略）",
                        it,
                    )
                }
            }

        runCatching { classLoader.loadClass(MIUI_GXZW_ICON_VIEW_CLASS) }
            .onSuccess { iconViewClass ->
                runCatching {
                    val onTouchDown = iconViewClass.getDeclaredMethod("onTouchDown")
                        .apply { isAccessible = true }
                    xposedModule.deoptimize(onTouchDown)
                    handles += xposedModule.hook(onTouchDown)
                        .intercept(GxzwIconOnTouchDownHook())
                    fingerprintHookCount++
                }.onFailure {
                    HookLogger.w(
                        NotificationMediaAodLyricHooker.TAG,
                        "安装 Standby GXZW 按压屏蔽 Hook 失败（可忽略）",
                        it,
                    )
                }
            }

        var chargeGuardHookCount = 0
        runCatching { classLoader.loadClass(MIUI_CHARGE_CONTROLLER_CLASS) }
            .onSuccess { chargeClass ->
                runCatching {
                    val showAnim = chargeClass.getDeclaredMethod(
                        "showChargeAnimation",
                        Int::class.javaPrimitiveType,
                    ).apply { isAccessible = true }
                    xposedModule.deoptimize(showAnim)
                    handles += xposedModule.hook(showAnim)
                        .intercept(ShowChargeAnimationHook())
                    chargeGuardHookCount++
                }.onFailure {
                    HookLogger.w(
                        NotificationMediaAodLyricHooker.TAG,
                        "安装 Standby showChargeAnimation 抑制 Hook 失败（可忽略）",
                        it,
                    )
                }
                runCatching {
                    val prepareAnim = chargeClass.getDeclaredMethod("prepareChargeAnimation")
                        .apply { isAccessible = true }
                    xposedModule.deoptimize(prepareAnim)
                    handles += xposedModule.hook(prepareAnim)
                        .intercept(PrepareChargeAnimationHook())
                    chargeGuardHookCount++
                }.onFailure {
                    HookLogger.w(
                        NotificationMediaAodLyricHooker.TAG,
                        "安装 Standby prepareChargeAnimation 抑制 Hook 失败（可忽略）",
                        it,
                    )
                }
                runCatching {
                    val showMissedTip = chargeClass.getDeclaredMethod(
                        "showMissedTip",
                        Boolean::class.javaPrimitiveType,
                    ).apply { isAccessible = true }
                    xposedModule.deoptimize(showMissedTip)
                    handles += xposedModule.hook(showMissedTip)
                        .intercept(ShowMissedTipHook())
                    chargeGuardHookCount++
                }.onFailure {
                    HookLogger.w(
                        NotificationMediaAodLyricHooker.TAG,
                        "安装 Standby showMissedTip 抑制 Hook 失败（可忽略）",
                        it,
                    )
                }
                runCatching {
                    val checkMethods = chargeClass.declaredMethods.filter { method ->
                        method.name == "checkBatteryStatus" &&
                            method.parameterCount == 2 &&
                            method.parameterTypes[1] == Boolean::class.javaPrimitiveType
                    }
                    checkMethods.forEach { method ->
                        method.isAccessible = true
                        xposedModule.deoptimize(method)
                        handles += xposedModule.hook(method)
                            .intercept(CheckBatteryStatusHook())
                        chargeGuardHookCount++
                    }
                }.onFailure {
                    HookLogger.w(
                        NotificationMediaAodLyricHooker.TAG,
                        "安装 Standby checkBatteryStatus 同步 Hook 失败（可忽略）",
                        it,
                    )
                }
            }

        runCatching { classLoader.loadClass(DEVICE_NOTIFICATION_LISTENER_CLASS) }
            .onSuccess { listenerClass ->
                runCatching {
                    val handleMethods = listenerClass.declaredMethods.filter { method ->
                        method.name == "handleDeviceNotification" &&
                            method.parameterCount == 2 &&
                            method.parameterTypes[0] == Bundle::class.java
                    }
                    handleMethods.forEach { method ->
                        method.isAccessible = true
                        xposedModule.deoptimize(method)
                        handles += xposedModule.hook(method)
                            .intercept(HandleDeviceNotificationHook())
                        chargeGuardHookCount++
                    }
                }.onFailure {
                    HookLogger.w(
                        NotificationMediaAodLyricHooker.TAG,
                        "安装 Standby handleDeviceNotification 抑制 Hook 失败（可忽略）",
                        it,
                    )
                }
                runCatching {
                    val chargeAnimMethods = listenerClass.declaredMethods.filter { method ->
                        method.name == "startAnimationForChargeNumber" &&
                            method.parameterCount == 4 &&
                            method.parameterTypes[0] == Float::class.javaPrimitiveType &&
                            method.parameterTypes[1] == Float::class.javaPrimitiveType &&
                            method.parameterTypes[3] == Boolean::class.javaPrimitiveType
                    }
                    chargeAnimMethods.forEach { method ->
                        method.isAccessible = true
                        xposedModule.deoptimize(method)
                        handles += xposedModule.hook(method)
                            .intercept(StartAnimationForChargeNumberHook())
                        chargeGuardHookCount++
                    }
                }.onFailure {
                    HookLogger.w(
                        NotificationMediaAodLyricHooker.TAG,
                        "安装 Standby startAnimationForChargeNumber 抑制 Hook 失败（可忽略）",
                        it,
                    )
                }
            }

        var wakeHookCount = 0
        runCatching {
            val handlerClass = classLoader.loadClass(KEYGUARD_LIFECYCLE_HANDLER_CLASS)
            val handleMessageMethod = findMethod(handlerClass, "handleMessage", Message::class.java)
            if (handleMessageMethod != null) {
                xposedModule.deoptimize(handleMessageMethod)
                handles += xposedModule.hook(handleMessageMethod)
                    .intercept(KeyguardLifecycleHandleMessageHook())
                wakeHookCount++
            }
        }.onFailure {
            if (BuildConfig.DEBUG) {
                HookLogger.w(
                    NotificationMediaAodLyricHooker.TAG,
                    "[debug] 安装 Standby KeyguardLifecycleHandler.handleMessage 唤醒监控 Hook 失败（可忽略）",
                    it,
                )
            }
        }

        var faceAuthHookCount = 0
        runCatching { classLoader.loadClass(DEVICE_ENTRY_FACE_AUTH_REPOSITORY_CLASS) }
            .onSuccess { faceRepoClass ->
                runCatching {
                    val requestAuthMethods = faceRepoClass.declaredMethods.filter { method ->
                        method.name == "requestAuthenticate" &&
                            method.parameterCount == 2 &&
                            method.parameterTypes[1] == Boolean::class.javaPrimitiveType
                    }
                    requestAuthMethods.forEach { method ->
                        method.isAccessible = true
                        xposedModule.deoptimize(method)
                        handles += xposedModule.hook(method)
                            .intercept(RequestFaceAuthenticateHook())
                        faceAuthHookCount++
                    }
                }.onFailure {
                    if (BuildConfig.DEBUG) {
                        HookLogger.w(
                            NotificationMediaAodLyricHooker.TAG,
                            "[debug] 安装 Standby DeviceEntryFaceAuthRepositoryImpl.requestAuthenticate 人脸屏蔽 Hook 失败（可忽略）",
                            it,
                        )
                    }
                }
            }

        if (BuildConfig.DEBUG && (chargeGuardHookCount > 0 || faceAuthHookCount > 0)) {
            HookLogger.i(
                NotificationMediaAodLyricHooker.TAG,
                "Standby 系统屏蔽/充电隔离 Hook 已安装: faceAuthCount=$faceAuthHookCount, chargeCount=$chargeGuardHookCount, wakeCount=$wakeHookCount",
            )
        }
        return shadeTouchHookCount to (fingerprintHookCount + faceAuthHookCount + chargeGuardHookCount + wakeHookCount)
    }

    internal fun findActiveManualStandbyForHost(
        windowView: View,
        states: List<ControllerState>,
    ): StandbyOverlay? {
        for (state in states) {
            val standby = state.standbyOverlay ?: continue
            if ((state.manualLockScreenStandby || state.chargingWakeStandby) &&
                !standby.isReleased() &&
                !standby.isExiting &&
                standby.hostContainer === windowView &&
                (state.chargingWakeStandby || standby.root.manualTouchExitEnabled)
            ) {
                return standby
            }
        }
        return null
    }

    private fun findActiveTouchStateForHost(
        windowView: View,
        states: List<ControllerState>,
    ): Pair<ControllerState, StandbyOverlay>? {
        for (state in states) {
            val standby = state.standbyOverlay ?: continue
            if (!standby.isReleased() &&
                !standby.isExiting &&
                standby.hostContainer === windowView &&
                (state.chargingWakeStandby ||
                    (state.manualLockScreenStandby && standby.root.manualTouchExitEnabled))
            ) {
                return state to standby
            }
        }
        return null
    }

    /**
     * 处理 `NotificationShadeWindowView.dispatchTouchEvent`：
     * - 手动亮屏 Standby 下将触控转发至 `StandbyRootView` 执行用户配置的退出手势；
     * - 插电唤醒 `chargingWakeStandby` 下拦截触控流，在 `ACTION_DOWN` 取消自动回落息屏并平滑退出到锁屏；
     * - 返回 `null` 表示透传给系统原生锁屏处理。
     */
    internal fun handleShadeWindowDispatchTouchEvent(
        windowView: View,
        event: MotionEvent,
        statesProvider: () -> List<ControllerState> = {
            synchronized(NotificationMediaAodLyricHooker.states) {
                NotificationMediaAodLyricHooker.states.values.toList()
            }
        },
    ): Boolean? {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            touchStreams.remove(windowView)
            val (state, standby) = findActiveTouchStateForHost(windowView, statesProvider())
                ?: return null
            val targetRoot = standby.root
            if (state.chargingWakeStandby) {
                touchStreams[windowView] = TouchInterceptStream(
                    targetRootRef = WeakReference(targetRoot),
                    activeStandbyAvailable = false,
                    chargingWakeExitOnly = true,
                )
                NotificationMediaAodLyricHooker.exitChargingWakeStandbyForOverlay(standby, "user_touch")
                return true
            }
            touchStreams[windowView] = TouchInterceptStream(
                targetRootRef = WeakReference(targetRoot),
                activeStandbyAvailable = true,
                chargingWakeExitOnly = false,
            )
            dispatchTransformedToStandby(windowView, targetRoot, event)
            return true
        }

        val stream = touchStreams[windowView] ?: return null
        if (stream.chargingWakeExitOnly) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                touchStreams.remove(windowView)
            }
            return true
        }
        val targetRoot = stream.targetRootRef.get()
        val currentMatch = findActiveTouchStateForHost(windowView, statesProvider())
        val stillValid = targetRoot != null &&
            currentMatch != null &&
            !currentMatch.first.chargingWakeStandby &&
            currentMatch.second.root === targetRoot

        if (stream.activeStandbyAvailable) {
            if (stillValid) {
                dispatchTransformedToStandby(windowView, targetRoot, event)
            } else {
                if (targetRoot != null && action != MotionEvent.ACTION_CANCEL) {
                    val cancelEvent = MotionEvent.obtain(event)
                    try {
                        cancelEvent.action = MotionEvent.ACTION_CANCEL
                        dispatchTransformedToStandby(windowView, targetRoot, cancelEvent)
                    } finally {
                        cancelEvent.recycle()
                    }
                }
                stream.activeStandbyAvailable = false
            }
        }

        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            touchStreams.remove(windowView)
        }
        return true
    }

    private fun dispatchTransformedToStandby(
        windowView: View,
        standbyRoot: StandbyRootView,
        event: MotionEvent,
    ) {
        val transformed = MotionEvent.obtain(event)
        try {
            transformed.offsetLocation(
                (windowView.scrollX - standbyRoot.left).toFloat(),
                (windowView.scrollY - standbyRoot.top).toFloat(),
            )
            standbyRoot.dispatchTouchEvent(transformed)
        } finally {
            transformed.recycle()
        }
    }

    internal fun computeDesiredFingerprintBlocked(states: Iterable<ControllerState>): Boolean =
        states.any { state ->
            val standby = state.standbyOverlay
            state.manualLockScreenStandby &&
                !state.chargingWakeStandby &&
                standby != null &&
                !standby.isReleased() &&
                !standby.isExiting &&
                standby.isPreventScreenOffActive
        }

    internal fun computeDesiredFaceAuthBlocked(states: Iterable<ControllerState>): Boolean =
        states.any { state ->
            val standby = state.standbyOverlay
            (state.manualLockScreenStandby || state.chargingWakeStandby) &&
                standby != null &&
                !standby.isReleased() &&
                !standby.isExiting
        }

    internal fun computeDesiredChargeOverlaySuppressed(states: Iterable<ControllerState>): Boolean =
        states.any { state ->
            val standby = state.standbyOverlay
            standby != null &&
                !standby.isReleased() &&
                !standby.isExiting
        }

    internal fun syncStandbySystemGuards(
        forceRelease: Boolean = false,
        statesProvider: () -> List<ControllerState> = {
            synchronized(NotificationMediaAodLyricHooker.states) {
                NotificationMediaAodLyricHooker.states.values.toList()
            }
        },
    ) {
        val statesSnapshot = statesProvider()
        val desiredFingerprintBlocked = !forceRelease &&
            computeDesiredFingerprintBlocked(statesSnapshot)
        val shouldRefreshFingerprint = desiredFingerprintBlocked != appliedFingerprintBlocked ||
            (forceRelease && appliedFingerprintBlocked)
        appliedFingerprintBlocked = desiredFingerprintBlocked

        val desiredFaceAuthBlocked = !forceRelease &&
            computeDesiredFaceAuthBlocked(statesSnapshot)
        val faceAuthActivated = desiredFaceAuthBlocked && !appliedFaceAuthBlocked
        val faceAuthChanged = desiredFaceAuthBlocked != appliedFaceAuthBlocked ||
            (forceRelease && appliedFaceAuthBlocked)
        appliedFaceAuthBlocked = desiredFaceAuthBlocked

        val desiredChargeSuppressed = !forceRelease &&
            computeDesiredChargeOverlaySuppressed(statesSnapshot)
        val chargeSuppressedActivated = desiredChargeSuppressed && !appliedChargeOverlaySuppressed
        appliedChargeOverlaySuppressed = desiredChargeSuppressed
        if (desiredChargeSuppressed && lastObservedPluggedActive == null) {
            seedInitialControllerBaselineIfUnset()
        }

        if (forceRelease) {
            touchStreams.clear()
        }
        if (shouldRefreshFingerprint) {
            if (BuildConfig.DEBUG) {
                HookLogger.i(
                    NotificationMediaAodLyricHooker.TAG,
                    "同步 Standby 指纹屏蔽状态: blocked=$desiredFingerprintBlocked, forceRelease=$forceRelease",
                )
            }
            runOnMain {
                dispatchSystemFingerprintRefresh()
            }
        }
        if (faceAuthChanged && BuildConfig.DEBUG) {
            HookLogger.i(
                NotificationMediaAodLyricHooker.TAG,
                "同步 Standby 人脸屏蔽状态: blocked=$desiredFaceAuthBlocked, activated=$faceAuthActivated, forceRelease=$forceRelease",
            )
        }
        if (faceAuthActivated) {
            runOnMain {
                cancelActiveFaceAuth()
            }
        }
        if (chargeSuppressedActivated) {
            runOnMain {
                dismissActiveSystemChargingOverlays()
            }
        }
    }

    internal fun releaseAll() {
        syncStandbySystemGuards(forceRelease = true)
        appliedFingerprintBlocked = false
        appliedFaceAuthBlocked = false
        appliedChargeOverlaySuppressed = false
        touchStreams.clear()
        hostClassLoaderRef = null
        keyguardUpdateMonitorRef = null
        gxzwManagerRef = null
        miuiChargeControllerRef = null
        deviceNotificationListenerRef = null
        wakefulnessLifecycleRef = null
        faceAuthRepositoryRef = null
        lastWakeReason = null
        synchronized(batterySnapshotLock) {
            lastWakeReason = null
            lastWakeReasonUptimeMs = 0L
            lastPlugInEdgeUptimeMs = 0L
            lastUnplugEdgeUptimeMs = 0L
            lastObservedPluggedActive = null
            lastBatteryStatusSnapshot = null
            batterySnapshotSeq = 0L
            batteryEdgeSeq = 0L
            lastPlugInEdgeSeq = 0L
            lastUnplugEdgeSeq = 0L
            lastObservedSnapshotSeq = 0L
            lastObservedSnapshotSource = null
            lastControllerSnapshot = null
            lastControllerSnapshotSeq = 0L
            lastStickySnapshot = null
            lastStickySnapshotSeq = 0L
        }
        sleepRequesterOverrideForTest = null
        recentWakeReasonOverrideForTest = null
        faceUnlockManagerOverrideForTest = null
        kumInjectorStubOverrideForTest = null
        updateFingerprintListeningOwner = null
        updateFingerprintListeningMethod = null
        gxzwMethodOwner = null
        updateGxzwStateMethod = null
        getKeyguardAuthenMethod = null
        miuiChargeOwner = null
        dismissChargeAnimationMethod = null
        showMissedTipMethod = null
        chargeShowingField = null
        wirelessSlowlyViewField = null
        miuiChargeBatteryStatusField = null
        deviceNotifOwner = null
        chargeIslandShowingField = null
        chargeValueAnimatorField = null
        deviceNotifHandlerField = null
        wakeHandlerLifecycleField = null
        wakeHandlerLifecycleSearched = false
        wakefulnessLastReasonField = null
        wakefulnessLastReasonSearched = false
        powerGoToSleepMethod = null
        powerGoToSleepSearched = false
    }

    internal fun setHostInstancesForTest(
        keyguardUpdateMonitor: Any? = null,
        gxzwManager: Any? = null,
        classLoader: ClassLoader? = null,
        miuiChargeController: Any? = null,
        deviceNotificationListener: Any? = null,
        wakefulnessLifecycle: Any? = null,
        faceAuthRepository: Any? = null,
    ) {
        keyguardUpdateMonitorRef = keyguardUpdateMonitor?.let(::WeakReference)
        gxzwManagerRef = gxzwManager?.let(::WeakReference)
        hostClassLoaderRef = classLoader?.let(::WeakReference)
        miuiChargeControllerRef = miuiChargeController?.let(::WeakReference)
        deviceNotificationListenerRef = deviceNotificationListener?.let(::WeakReference)
        wakefulnessLifecycleRef = wakefulnessLifecycle?.let(::WeakReference)
        faceAuthRepositoryRef = faceAuthRepository?.let(::WeakReference)
        synchronized(batterySnapshotLock) {
            lastControllerSnapshot = null
            lastControllerSnapshotSeq = 0L
        }
        updateFingerprintListeningOwner = null
        updateFingerprintListeningMethod = null
        gxzwMethodOwner = null
        updateGxzwStateMethod = null
        getKeyguardAuthenMethod = null
        miuiChargeOwner = null
        dismissChargeAnimationMethod = null
        showMissedTipMethod = null
        chargeShowingField = null
        wirelessSlowlyViewField = null
        miuiChargeBatteryStatusField = null
        deviceNotifOwner = null
        chargeIslandShowingField = null
        chargeValueAnimatorField = null
        deviceNotifHandlerField = null
        wakeHandlerLifecycleField = null
        wakeHandlerLifecycleSearched = false
        wakefulnessLastReasonField = null
        wakefulnessLastReasonSearched = false
        powerGoToSleepMethod = null
        powerGoToSleepSearched = false
    }

    internal fun setWakeTestOverrides(
        recentWakeReason: Int? = null,
        recentWakeReasonUptimeMs: Long? = null,
        lastPlugInEdgeMs: Long? = null,
        lastUnplugEdgeMs: Long? = null,
        lastPluggedActive: Boolean? = null,
        sleepRequester: ((Context) -> Boolean)? = null,
    ) {
        recentWakeReasonOverrideForTest = recentWakeReason
        synchronized(batterySnapshotLock) {
            if (recentWakeReason != null && recentWakeReasonUptimeMs != null) {
                lastWakeReason = recentWakeReason
                lastWakeReasonUptimeMs = recentWakeReasonUptimeMs
            }
            if (lastPlugInEdgeMs != null && lastUnplugEdgeMs != null && lastPlugInEdgeMs == lastUnplugEdgeMs) {
                if (lastPluggedActive == true) {
                    lastUnplugEdgeUptimeMs = lastUnplugEdgeMs
                    lastUnplugEdgeSeq = ++batteryEdgeSeq
                    lastPlugInEdgeUptimeMs = lastPlugInEdgeMs
                    lastPlugInEdgeSeq = ++batteryEdgeSeq
                } else {
                    lastPlugInEdgeUptimeMs = lastPlugInEdgeMs
                    lastPlugInEdgeSeq = ++batteryEdgeSeq
                    lastUnplugEdgeUptimeMs = lastUnplugEdgeMs
                    lastUnplugEdgeSeq = ++batteryEdgeSeq
                }
            } else {
                if (lastPlugInEdgeMs != null) {
                    lastPlugInEdgeUptimeMs = lastPlugInEdgeMs
                    lastPlugInEdgeSeq = ++batteryEdgeSeq
                }
                if (lastUnplugEdgeMs != null) {
                    lastUnplugEdgeUptimeMs = lastUnplugEdgeMs
                    lastUnplugEdgeSeq = ++batteryEdgeSeq
                }
            }
            if (lastPluggedActive != null) {
                lastObservedPluggedActive = lastPluggedActive
            }
        }
        sleepRequesterOverrideForTest = sleepRequester
    }

    internal fun setFaceUnlockDecisionOverridesForTest(
        faceUnlockManager: Any? = null,
        kumInjectorStub: Any? = null,
    ) {
        faceUnlockManagerOverrideForTest = faceUnlockManager
        kumInjectorStubOverrideForTest = kumInjectorStub
    }

    internal fun snapshotForReload(): Array<Any> {
        val items = ArrayList<Any>(6)
        keyguardUpdateMonitorRef?.get()?.let { items.add(arrayOf(SNAPSHOT_TAG_KEYGUARD_UPDATE_MONITOR, it)) }
        gxzwManagerRef?.get()?.let { items.add(arrayOf(SNAPSHOT_TAG_GXZW_MANAGER, it)) }
        miuiChargeControllerRef?.get()?.let { items.add(arrayOf(SNAPSHOT_TAG_MIUI_CHARGE_CONTROLLER, it)) }
        deviceNotificationListenerRef?.get()?.let { items.add(arrayOf(SNAPSHOT_TAG_DEVICE_NOTIFICATION_LISTENER, it)) }
        wakefulnessLifecycleRef?.get()?.let { items.add(arrayOf(SNAPSHOT_TAG_WAKEFULNESS_LIFECYCLE, it)) }
        faceAuthRepositoryRef?.get()?.let { items.add(arrayOf(SNAPSHOT_TAG_FACE_AUTH_REPOSITORY, it)) }
        return items.toTypedArray()
    }

    internal fun restoreAfterReload(rawSnapshot: Any?) {
        val rows = (rawSnapshot as? Array<*>)?.filterIsInstance<Array<*>>() ?: return
        rows.forEach { row ->
            val tag = row.getOrNull(0) as? String ?: return@forEach
            val instance = row.getOrNull(1) ?: return@forEach
            when (tag) {
                SNAPSHOT_TAG_KEYGUARD_UPDATE_MONITOR ->
                    keyguardUpdateMonitorRef = WeakReference(instance)
                SNAPSHOT_TAG_GXZW_MANAGER ->
                    gxzwManagerRef = WeakReference(instance)
                SNAPSHOT_TAG_MIUI_CHARGE_CONTROLLER ->
                    miuiChargeControllerRef = WeakReference(instance)
                SNAPSHOT_TAG_DEVICE_NOTIFICATION_LISTENER ->
                    deviceNotificationListenerRef = WeakReference(instance)
                SNAPSHOT_TAG_WAKEFULNESS_LIFECYCLE ->
                    wakefulnessLifecycleRef = WeakReference(instance)
                SNAPSHOT_TAG_FACE_AUTH_REPOSITORY ->
                    faceAuthRepositoryRef = WeakReference(instance)
            }
        }
    }

    internal fun handleShowChargeAnimation(chargeController: Any?): Boolean {
        if (chargeController != null) {
            miuiChargeControllerRef = WeakReference(chargeController)
        }
        val snapshot = chargeController?.let(::extractBatteryStatusFromController)
        if (snapshot != null) {
            recordObservedBatterySnapshot(
                snapshot = snapshot,
                source = "show_charge_anim",
                updateControllerBaseline = true,
            )
        }
        if (!isStandbyChargeOverlaySuppressed()) return false
        if (snapshot != null) {
            NotificationMediaAodLyricHooker.dispatchStandbyChargingEvent(
                levelPercent = snapshot.level,
                status = snapshot.status,
                plugged = snapshot.plugged,
                wireState = snapshot.wireState,
                fromControllerHook = true,
            )
        }
        return true
    }

    internal fun handlePrepareChargeAnimation(chargeController: Any?): Boolean {
        if (chargeController != null) {
            miuiChargeControllerRef = WeakReference(chargeController)
        }
        return isStandbyChargeOverlaySuppressed()
    }

    internal fun handleShowMissedTip(chargeController: Any?, show: Boolean): Boolean {
        if (chargeController != null) {
            miuiChargeControllerRef = WeakReference(chargeController)
        }
        return show && isStandbyChargeOverlaySuppressed()
    }

    internal fun handleCheckBatteryStatus(chargeController: Any?, batteryStatus: Any?) {
        if (chargeController != null) {
            miuiChargeControllerRef = WeakReference(chargeController)
        }
        val snapshot = batteryStatus?.let(::extractBatteryStatusSnapshot) ?: return
        val controllerSnap = chargeController?.let(::extractBatteryStatusFromController) ?: snapshot
        recordObservedBatterySnapshot(
            snapshot = snapshot,
            source = "check_battery_status",
            updateControllerBaseline = true,
            controllerBaseline = controllerSnap,
        )
        if (!isStandbyChargeOverlaySuppressed()) return
        NotificationMediaAodLyricHooker.dispatchStandbyChargingEvent(
            levelPercent = snapshot.level,
            status = snapshot.status,
            plugged = snapshot.plugged,
            wireState = snapshot.wireState,
            fromControllerHook = false,
        )
    }

    internal fun recordBroadcastBatterySnapshot(
        levelPercent: Int,
        status: Int,
        plugged: Int,
        wireState: Int,
        isInitialSticky: Boolean = false,
    ) {
        val snapshot = BatteryStatusSnapshot(
            level = levelPercent.coerceIn(0, 100),
            status = status,
            plugged = plugged,
            wireState = wireState,
        )
        synchronized(batterySnapshotLock) {
            val now = NotificationMediaAodLyricHooker.monotonicUptimeMs()
            val pluggedActive = isSnapshotPluggedActive(snapshot)
            val previous = lastObservedPluggedActive
            val hasPriorEvidence = lastObservedSnapshotSeq > 0L || lastControllerSnapshotSeq > 0L || previous != null
            if (!isInitialSticky || !hasPriorEvidence) {
                val seq = ++batterySnapshotSeq
                lastBatteryStatusSnapshot = snapshot
                lastObservedSnapshotSeq = seq
                lastObservedSnapshotSource = if (isInitialSticky) "broadcast_sticky_mount" else "broadcast_receive"
                lastStickySnapshot = snapshot
                lastStickySnapshotSeq = seq
                recordEdgeLocked(
                    snapshot = snapshot,
                    nowUptimeMs = now,
                    source = lastObservedSnapshotSource ?: "broadcast",
                    allowInitialPlugInEdge = !isInitialSticky,
                )
            } else {
                // 首次挂载收到粘性广播时仅同步 sticky 基线，不覆盖更新的钩子状态、不伪造插电边沿
                if (lastStickySnapshot == null) {
                    lastStickySnapshot = snapshot
                }
            }
            if (BuildConfig.DEBUG && (previous != pluggedActive || !isInitialSticky)) {
                HookLogger.i(
                    NotificationMediaAodLyricHooker.TAG,
                    "[StandbyBatteryDiag] 广播快照记录: initSticky=$isInitialSticky, status=$status, plugged=$plugged, wire=$wireState, level=${snapshot.level}, active=$previous->$lastObservedPluggedActive, plugSeq=$lastPlugInEdgeSeq, unplugSeq=$lastUnplugEdgeSeq",
                )
            }
        }
    }

    private fun recordObservedBatterySnapshot(
        snapshot: BatteryStatusSnapshot,
        source: String = "observed",
        updateControllerBaseline: Boolean = false,
        controllerBaseline: BatteryStatusSnapshot = snapshot,
    ) {
        synchronized(batterySnapshotLock) {
            val now = NotificationMediaAodLyricHooker.monotonicUptimeMs()
            val seq = ++batterySnapshotSeq
            lastBatteryStatusSnapshot = snapshot
            lastObservedSnapshotSeq = seq
            lastObservedSnapshotSource = source
            if (updateControllerBaseline) {
                lastControllerSnapshot = controllerBaseline
                lastControllerSnapshotSeq = seq
            }
            recordEdgeLocked(snapshot = snapshot, nowUptimeMs = now, source = source, allowInitialPlugInEdge = true)
        }
    }

    private fun seedInitialControllerBaselineIfUnset() {
        val controllerSnap = resolveMiuiChargeController()?.let(::extractBatteryStatusFromController) ?: return
        synchronized(batterySnapshotLock) {
            if (lastObservedPluggedActive != null || lastObservedSnapshotSeq > 0L || lastControllerSnapshotSeq > 0L) {
                return
            }
            val seq = ++batterySnapshotSeq
            lastControllerSnapshot = controllerSnap
            lastControllerSnapshotSeq = seq
            lastObservedPluggedActive = isSnapshotPluggedActive(controllerSnap)
        }
    }

    private fun isSnapshotPluggedActive(snapshot: BatteryStatusSnapshot): Boolean =
        StandbyChargingPolicy.isPluggedCharging(
            plugged = snapshot.plugged,
            wireState = snapshot.wireState,
            status = snapshot.status,
        )

    private fun isBroadcastSnapshotEquivalent(
        a: BatteryStatusSnapshot,
        b: BatteryStatusSnapshot,
    ): Boolean = a.level == b.level &&
        a.status == b.status &&
        a.plugged == b.plugged &&
        StandbyChargingPolicy.isWirelessCharging(a.plugged, a.wireState) ==
        StandbyChargingPolicy.isWirelessCharging(b.plugged, b.wireState) &&
        isSnapshotPluggedActive(a) == isSnapshotPluggedActive(b)

    private fun recordEdgeLocked(
        snapshot: BatteryStatusSnapshot,
        nowUptimeMs: Long,
        source: String,
        allowInitialPlugInEdge: Boolean,
    ) {
        val pluggedActive = isSnapshotPluggedActive(snapshot)
        val previous = lastObservedPluggedActive
        if (pluggedActive && (previous == false || (previous == null && allowInitialPlugInEdge))) {
            lastPlugInEdgeUptimeMs = nowUptimeMs
            lastPlugInEdgeSeq = ++batteryEdgeSeq
        } else if (!pluggedActive && previous == true) {
            lastUnplugEdgeUptimeMs = nowUptimeMs
            lastUnplugEdgeSeq = ++batteryEdgeSeq
        }
        if (BuildConfig.DEBUG && previous != pluggedActive) {
            HookLogger.i(
                NotificationMediaAodLyricHooker.TAG,
                "[StandbyBatteryDiag] 充放电边沿切换: source=$source, active=$previous->$pluggedActive, status=${snapshot.status}, plugged=${snapshot.plugged}, wire=${snapshot.wireState}, level=${snapshot.level}, plugSeq=$lastPlugInEdgeSeq, unplugSeq=$lastUnplugEdgeSeq",
            )
        }
        lastObservedPluggedActive = pluggedActive
    }

    internal fun handleKeyguardLifecycleMessage(handlerInstance: Any?, what: Int, arg1: Int) {
        if (SystemUiHookLifetime.retired) return
        if (handlerInstance != null && wakefulnessLifecycleRef?.get() == null) {
            captureWakefulnessLifecycle(handlerInstance)
        }
        if (what != MSG_STARTED_WAKING_UP) return
        val now = NotificationMediaAodLyricHooker.monotonicUptimeMs()
        lastWakeReason = arg1
        lastWakeReasonUptimeMs = now
        if (arg1 == WAKE_REASON_PLUGGED_IN) {
            runOnMain {
                NotificationMediaAodLyricHooker.onWakeReasonObserved(arg1)
            }
        } else if (arg1 != WAKE_REASON_UNKNOWN) {
            runOnMain {
                NotificationMediaAodLyricHooker.onUserExplicitWakeObserved(arg1)
            }
        }
    }

    internal fun resolveRecentWakeReason(
        nowUptimeMs: Long = NotificationMediaAodLyricHooker.monotonicUptimeMs(),
        windowMs: Long = WAKE_REASON_WINDOW_MS,
    ): Int? {
        recentWakeReasonOverrideForTest?.let { return it }
        val recorded = lastWakeReason
        if (recorded != null && (nowUptimeMs - lastWakeReasonUptimeMs) in 0L..windowMs) {
            return recorded
        }
        val lifecycle = resolveWakefulnessLifecycle() ?: return recorded
        val field = if (wakefulnessLastReasonSearched) {
            wakefulnessLastReasonField
        } else {
            wakefulnessLastReasonSearched = true
            findField(lifecycle.javaClass, "mLastWakeReason").also {
                wakefulnessLastReasonField = it
            }
        } ?: return recorded
        return runCatching { (field.get(lifecycle) as? Int) ?: recorded }.getOrDefault(recorded)
    }

    internal fun recentPlugInEdgeElapsedMs(
        nowUptimeMs: Long = NotificationMediaAodLyricHooker.monotonicUptimeMs(),
    ): Long? {
        val ts = lastPlugInEdgeUptimeMs
        if (ts <= 0L) return null
        val elapsed = nowUptimeMs - ts
        return if (elapsed >= 0L) elapsed else null
    }

    internal fun recentUnplugEdgeElapsedMs(
        nowUptimeMs: Long = NotificationMediaAodLyricHooker.monotonicUptimeMs(),
    ): Long? {
        val ts = lastUnplugEdgeUptimeMs
        if (ts <= 0L) return null
        val elapsed = nowUptimeMs - ts
        return if (elapsed >= 0L) elapsed else null
    }

    internal fun resolveCurrentBatterySnapshot(context: Context? = null): BatteryStatusSnapshot? =
        resolveBestBatterySnapshotWithSource(context)?.first

    internal fun isDeviceCurrentlyPlugged(context: Context? = null): Boolean {
        val best = resolveBestBatterySnapshotWithSource(context)
        if (best != null) {
            return isSnapshotPluggedActive(best.first)
        }
        return lastObservedPluggedActive == true
    }

    internal fun isLatestBatteryEdgeUnplug(
        nowUptimeMs: Long = NotificationMediaAodLyricHooker.monotonicUptimeMs(),
    ): Boolean = synchronized(batterySnapshotLock) {
        val unplugTs = lastUnplugEdgeUptimeMs
        if (unplugTs <= 0L || (nowUptimeMs - unplugTs) !in 0L..PLUG_EDGE_CORRELATION_WINDOW_MS) {
            return@synchronized false
        }
        val plugTs = lastPlugInEdgeUptimeMs
        if (plugTs <= 0L) return@synchronized true
        if (unplugTs != plugTs) return@synchronized unplugTs > plugTs
        if (lastPlugInEdgeSeq == 0L) return@synchronized true
        lastUnplugEdgeSeq > lastPlugInEdgeSeq
    }

    internal fun describeBatteryEvidenceForDiag(
        context: Context? = null,
        nowUptimeMs: Long = NotificationMediaAodLyricHooker.monotonicUptimeMs(),
    ): String {
        val best = resolveBestBatterySnapshotWithSource(context)
        val mccSnap = resolveMiuiChargeController()?.let(::extractBatteryStatusFromController)
        val stickySnap = context?.let(::readStickyBatterySnapshot)
        return synchronized(batterySnapshotLock) {
            val bestDesc = best?.let { "${it.second}(st=${it.first.status},plug=${it.first.plugged},wire=${it.first.wireState})" } ?: "null"
            val mccDesc = mccSnap?.let { "st=${it.status},plug=${it.plugged},wire=${it.wireState}" } ?: "null"
            val stickyDesc = stickySnap?.let { "st=${it.status},plug=${it.plugged},wire=${it.wireState}" } ?: "null"
            val plugAge = recentPlugInEdgeElapsedMs(nowUptimeMs)
            val unplugAge = recentUnplugEdgeElapsedMs(nowUptimeMs)
            "winner=$bestDesc, mcc=[$mccDesc], sticky=[$stickyDesc], obsActive=$lastObservedPluggedActive, plugAge=$plugAge(seq=$lastPlugInEdgeSeq), unplugAge=$unplugAge(seq=$lastUnplugEdgeSeq)"
        }
    }

    private fun resolveBestBatterySnapshotWithSource(context: Context?): Pair<BatteryStatusSnapshot, String>? {
        val controllerSnap = resolveMiuiChargeController()?.let(::extractBatteryStatusFromController)
        val stickySnap = context?.let(::readStickyBatterySnapshot)
        val now = NotificationMediaAodLyricHooker.monotonicUptimeMs()
        return synchronized(batterySnapshotLock) {
            if (controllerSnap != null && controllerSnap != lastControllerSnapshot) {
                val seq = ++batterySnapshotSeq
                lastControllerSnapshot = controllerSnap
                lastControllerSnapshotSeq = seq
                if (seq >= lastObservedSnapshotSeq && seq >= lastStickySnapshotSeq) {
                    recordEdgeLocked(controllerSnap, now, "mcc_poll", allowInitialPlugInEdge = true)
                }
            }
            if (stickySnap != null) {
                val prevSticky = lastStickySnapshot
                if (prevSticky == null) {
                    lastStickySnapshot = stickySnap
                    if (lastObservedSnapshotSeq == 0L && lastControllerSnapshotSeq == 0L) {
                        val seq = ++batterySnapshotSeq
                        lastStickySnapshotSeq = seq
                        recordEdgeLocked(stickySnap, now, "sticky_initial", allowInitialPlugInEdge = true)
                    }
                } else if (!isBroadcastSnapshotEquivalent(stickySnap, prevSticky)) {
                    val seq = ++batterySnapshotSeq
                    lastStickySnapshot = stickySnap
                    lastStickySnapshotSeq = seq
                    recordEdgeLocked(stickySnap, now, "sticky_changed", allowInitialPlugInEdge = true)
                }
            }

            var best: Pair<BatteryStatusSnapshot, String>? = null
            var bestSeq = -1L
            lastBatteryStatusSnapshot?.let { obs ->
                if (lastObservedSnapshotSeq > bestSeq) {
                    best = obs to (lastObservedSnapshotSource ?: "observed")
                    bestSeq = lastObservedSnapshotSeq
                }
            }
            if (controllerSnap != null && lastControllerSnapshotSeq >= bestSeq && lastControllerSnapshotSeq > 0L) {
                best = controllerSnap to "mcc"
                bestSeq = lastControllerSnapshotSeq
            }
            if (stickySnap != null && lastStickySnapshotSeq > bestSeq && lastStickySnapshotSeq > 0L) {
                best = stickySnap to "sticky"
                bestSeq = lastStickySnapshotSeq
            }
            if (best == null) {
                best = controllerSnap?.let { it to "mcc_fallback" }
                    ?: stickySnap?.let { it to "sticky_fallback" }
                    ?: lastBatteryStatusSnapshot?.let { it to "observed_fallback" }
            }
            best
        }
    }

    internal fun requestGoToSleep(context: Context): Boolean {
        sleepRequesterOverrideForTest?.let { override ->
            return runCatching { override(context) }.getOrDefault(false)
        }
        val powerManager = context.getSystemService(PowerManager::class.java) ?: return false
        return runCatching {
            val method = if (powerGoToSleepSearched) {
                powerGoToSleepMethod
            } else {
                powerGoToSleepSearched = true
                findMethod(PowerManager::class.java, "goToSleep", Long::class.javaPrimitiveType!!).also {
                    powerGoToSleepMethod = it
                }
            } ?: return@runCatching false
            method.invoke(powerManager, SystemClock.uptimeMillis())
            true
        }.onFailure { err ->
            if (BuildConfig.DEBUG) {
                HookLogger.w(NotificationMediaAodLyricHooker.TAG, "Standby 充电播完请求息屏失败", err)
            }
        }.getOrDefault(false)
    }

    private fun readStickyBatterySnapshot(context: Context): BatteryStatusSnapshot? = runCatching {
        val appContext = context.applicationContext ?: context
        val sticky = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return@runCatching null
        val rawLevel = sticky.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = sticky.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val levelPercent = if (rawLevel >= 0) ((rawLevel * 100f) / scale).toInt().coerceIn(0, 100) else 0
        val status = sticky.getIntExtra(BatteryManager.EXTRA_STATUS, 0)
        val plugged = sticky.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val wireState = when {
            (plugged and BatteryManager.BATTERY_PLUGGED_WIRELESS) != 0 ->
                StandbyChargingPolicy.MIUI_WIRE_STATE_WIRELESS
            plugged > 0 -> 11
            else -> StandbyChargingPolicy.MIUI_WIRE_STATE_DISCONNECTED
        }
        BatteryStatusSnapshot(
            level = levelPercent,
            status = status,
            plugged = plugged,
            wireState = wireState,
        )
    }.getOrNull()

    private fun captureWakefulnessLifecycle(handlerInstance: Any) {
        val field = if (wakeHandlerLifecycleSearched) {
            wakeHandlerLifecycleField
        } else {
            wakeHandlerLifecycleSearched = true
            findField(handlerInstance.javaClass, "mWakefulnessLifecycle").also {
                wakeHandlerLifecycleField = it
            }
        } ?: return
        runCatching {
            field.get(handlerInstance)?.let { wakefulnessLifecycleRef = WeakReference(it) }
        }
    }

    private fun resolveWakefulnessLifecycle(): Any? {
        wakefulnessLifecycleRef?.get()?.let { return it }
        val classLoader = hostClassLoaderRef?.get() ?: return null
        val resolved = runCatching {
            val interfacesClass = classLoader.loadClass(INTERFACES_IMPL_MANAGER_CLASS)
            val delegateClass = classLoader.loadClass(WAKEFULNESS_LIFECYCLE_DELEGATE_CLASS)
            val getImpl = interfacesClass.methods.firstOrNull {
                it.name == "getImpl" && it.parameterTypes.size == 1
            } ?: return@runCatching null
            val delegate = getImpl.invoke(null, delegateClass) ?: return@runCatching null
            val directField = findField(delegate.javaClass, "wakefulnessLifecycle")
                ?: findField(delegate.javaClass, "mWakefulnessLifecycle")
            val lifecycle = directField?.get(delegate)
                ?: runCatching { delegate.javaClass.getMethod("getWakefulnessLifecycle").invoke(delegate) }.getOrNull()
                ?: delegate
            lifecycle
        }.getOrNull()
        if (resolved != null) {
            wakefulnessLifecycleRef = WeakReference(resolved)
        }
        return resolved
    }

    internal fun handleDeviceNotification(listener: Any?, bundle: Bundle?): Boolean {
        if (listener != null) {
            deviceNotificationListenerRef = WeakReference(listener)
        }
        return isStandbyChargeOverlaySuppressed() &&
            bundle?.getString("notifyId") == CHARGE_NOTIFY_ID
    }

    internal fun handleStartAnimationForChargeNumber(listener: Any?): Boolean {
        if (listener != null) {
            deviceNotificationListenerRef = WeakReference(listener)
        }
        return isStandbyChargeOverlaySuppressed()
    }

    internal fun resolveMiuiChargeController(): Any? {
        miuiChargeControllerRef?.get()?.let { return it }
        val classLoader = hostClassLoaderRef?.get() ?: return null
        val resolved = runCatching {
            val chargeClass = Class.forName(MIUI_CHARGE_CONTROLLER_CLASS, false, classLoader)
            val implManagerClass = Class.forName(INTERFACES_IMPL_MANAGER_CLASS, false, classLoader)
            val getImpl = implManagerClass.getMethod("getImpl", Class::class.java)
                .apply { isAccessible = true }
            getImpl.invoke(null, chargeClass)
        }.getOrNull() ?: return null
        miuiChargeControllerRef = WeakReference(resolved)
        return resolved
    }

    private fun dismissActiveSystemChargingOverlays() {
        val mcc = resolveMiuiChargeController()
        if (mcc != null) {
            runCatching {
                ensureMiuiChargeMembers(mcc.javaClass)
                val showing = chargeShowingField?.getBoolean(mcc) == true
                if (showing) {
                    dismissChargeAnimationMethod?.invoke(mcc, CHARGE_DISMISS_REASON_OCCLUDED)
                }
                val wirelessSlowView = wirelessSlowlyViewField?.get(mcc)
                if (wirelessSlowView != null) {
                    showMissedTipMethod?.invoke(mcc, false)
                }
            }.onFailure {
                HookLogger.w(
                    NotificationMediaAodLyricHooker.TAG,
                    "主动关闭系统充电屏幕失败",
                    it,
                )
            }
        }
        val listener = deviceNotificationListenerRef?.get()
        if (listener != null) {
            runCatching {
                ensureDeviceNotifMembers(listener.javaClass)
                val islandShowing = chargeIslandShowingField?.getBoolean(listener) == true
                if (islandShowing) {
                    (chargeValueAnimatorField?.get(listener) as? Animator)?.cancel()
                    val handler = deviceNotifHandlerField?.get(listener)
                    val controller = handler?.let { h ->
                        findField(h.javaClass, "controller")?.get(h)
                    }
                    if (controller != null) {
                        val removeMethod = findMethod(
                            controller.javaClass,
                            "removeDynamicIslandView",
                            String::class.java,
                            Boolean::class.javaPrimitiveType!!,
                        )
                        removeMethod?.invoke(controller, CHARGE_NOTIFY_ID, false)
                    }
                }
            }.onFailure {
                HookLogger.w(
                    NotificationMediaAodLyricHooker.TAG,
                    "主动移除 HyperIsland 充电胶囊失败",
                    it,
                )
            }
        }
    }

    private fun extractBatteryStatusFromController(controller: Any): BatteryStatusSnapshot? {
        ensureMiuiChargeMembers(controller.javaClass)
        val batteryStatus = runCatching { miuiChargeBatteryStatusField?.get(controller) }.getOrNull()
            ?: return null
        return extractBatteryStatusSnapshot(batteryStatus)
    }

    internal fun extractBatteryStatusSnapshot(batteryStatus: Any): BatteryStatusSnapshot? = runCatching {
        val cls = batteryStatus.javaClass
        val level = (findField(cls, "level")?.get(batteryStatus) as? Number)?.toInt() ?: return@runCatching null
        val status = (findField(cls, "status")?.get(batteryStatus) as? Number)?.toInt() ?: 0
        val plugged = (findField(cls, "plugged")?.get(batteryStatus) as? Number)?.toInt() ?: 0
        val wireState = (findField(cls, "wireState")?.get(batteryStatus) as? Number)?.toInt() ?: 0
        BatteryStatusSnapshot(
            level = level,
            status = status,
            plugged = plugged,
            wireState = wireState,
        )
    }.getOrNull()

    private fun ensureMiuiChargeMembers(clazz: Class<*>) {
        if (miuiChargeOwner === clazz) return
        dismissChargeAnimationMethod = findMethod(
            clazz,
            "dismissChargeAnimationAndCancelScreenOff",
            String::class.java,
        )
        showMissedTipMethod = findMethod(
            clazz,
            "showMissedTip",
            Boolean::class.javaPrimitiveType!!,
        )
        chargeShowingField = findField(clazz, "mChargeAnimationShowing")
        wirelessSlowlyViewField = findField(clazz, "mMiuiWirelessChargeSlowlyView")
        miuiChargeBatteryStatusField = findField(clazz, "mBatteryStatus")
        miuiChargeOwner = clazz
    }

    private fun ensureDeviceNotifMembers(clazz: Class<*>) {
        if (deviceNotifOwner === clazz) return
        chargeIslandShowingField = findField(clazz, "chargeIslandShowing")
        chargeValueAnimatorField = findField(clazz, "valueAnimator")
        deviceNotifHandlerField = findField(clazz, "deviceNotificationHandler")
        deviceNotifOwner = clazz
    }

    private fun findField(clazz: Class<*>, name: String): Field? =
        generateSequence<Class<*>>(clazz) { it.superclass }
            .firstNotNullOfOrNull { cls ->
                runCatching {
                    cls.getDeclaredField(name).apply { isAccessible = true }
                }.getOrNull()
            }

    private fun findMethod(clazz: Class<*>, name: String, vararg parameterTypes: Class<*>): Method? =
        generateSequence<Class<*>>(clazz) { it.superclass }
            .firstNotNullOfOrNull { cls ->
                runCatching {
                    cls.getDeclaredMethod(name, *parameterTypes).apply { isAccessible = true }
                }.getOrNull()
            }

    internal fun shouldBlockShouldListenForFingerprint(kumInstance: Any?): Boolean {
        if (kumInstance != null) {
            keyguardUpdateMonitorRef = WeakReference(kumInstance)
        }
        return isManualStandbyFingerprintBlocked()
    }

    internal fun resolveDismissGxzwOverride(gxzwInstance: Any?): Boolean? {
        if (gxzwInstance != null) {
            gxzwManagerRef = WeakReference(gxzwInstance)
        }
        if (!isManualStandbyFingerprintBlocked() || gxzwInstance == null) return null
        return if (isKeyguardAuthen(gxzwInstance)) true else null
    }

    internal fun shouldBlockGxzwTouchDown(): Boolean = isManualStandbyFingerprintBlocked()

    internal fun handleRequestFaceAuthenticate(repoInstance: Any?): Boolean {
        if (repoInstance != null) {
            faceAuthRepositoryRef = WeakReference(repoInstance)
        }
        return isStandbyFaceAuthBlocked()
    }

    internal fun resolveFaceAuthRepository(): Any? {
        faceAuthRepositoryRef?.get()?.let { return it }
        val kum = resolveKeyguardUpdateMonitor() ?: return null
        val resolved = runCatching {
            val interactor = findField(kum.javaClass, "mFaceAuthInteractor")?.get(kum)
                ?: return@runCatching null
            findField(interactor.javaClass, "repository")?.get(interactor)
        }.getOrNull() ?: return null
        faceAuthRepositoryRef = WeakReference(resolved)
        return resolved
    }

    internal fun cancelActiveFaceAuth() {
        val repo = resolveFaceAuthRepository() ?: return
        runCatching {
            val pendingFlow = findField(repo.javaClass, "pendingAuthenticateRequest")?.get(repo)
            if (pendingFlow != null) {
                val setValueMethod = generateSequence<Class<*>>(pendingFlow.javaClass) { it.superclass }
                    .firstNotNullOfOrNull { cls ->
                        cls.declaredMethods.firstOrNull { method ->
                            method.name == "setValue" && method.parameterCount == 1
                        }?.apply { isAccessible = true }
                    }
                setValueMethod?.invoke(pendingFlow, null)
            }
            findMethod(repo.javaClass, "cancel")?.invoke(repo)
        }.onFailure { err ->
            if (BuildConfig.DEBUG) {
                HookLogger.w(
                    NotificationMediaAodLyricHooker.TAG,
                    "主动取消待执行/在途人脸认证失败",
                    err,
                )
            }
        }
    }

    /**
     * 判别 `BiometricUnlockController.startWakeAndUnlock(5, null)` 是否处于系统「人脸解锁成功后停留锁屏」路径。
     * 任意反射探测缺失或异常均安全回退为 `false`，确保绝不阻断正常指纹或直接进桌面的人脸解锁退场。
     */
    internal fun isFaceUnlockStayScreenWithoutDismiss(biometricUnlockController: Any?): Boolean = runCatching {
        val faceUnlockManager = faceUnlockManagerOverrideForTest
            ?: resolveInterfacesImpl(MIUI_FACE_UNLOCK_MANAGER_INTERFACE_CLASS)
            ?: return@runCatching false
        val stayScreenMethod = findMethod(faceUnlockManager.javaClass, "isFaceUnlockSuccessAndStayScreen")
            ?: return@runCatching false
        if (stayScreenMethod.invoke(faceUnlockManager) != true) {
            return@runCatching false
        }

        val kumStub = kumInjectorStubOverrideForTest
            ?: resolveInterfacesImpl(MIUI_KUM_INJECTOR_STUB_CLASS)
            ?: return@runCatching false
        val isFpUnlockMethod = findMethod(kumStub.javaClass, "isFingerprintUnlock")
            ?: return@runCatching false
        if (isFpUnlockMethod.invoke(kumStub) == true) {
            return@runCatching false
        }

        if (biometricUnlockController != null) {
            val kvController = findField(biometricUnlockController.javaClass, "mKeyguardViewController")
                ?.get(biometricUnlockController)
            if (kvController != null) {
                val bouncerShowingMethod = findMethod(
                    kvController.javaClass,
                    "primaryBouncerIsOrWillBeShowing",
                ) ?: return@runCatching false
                if (bouncerShowingMethod.invoke(kvController) == true) {
                    return@runCatching false
                }
            }
        }
        true
    }.getOrDefault(false)

    private fun resolveInterfacesImpl(interfaceClassName: String): Any? {
        val classLoader = hostClassLoaderRef?.get() ?: return null
        return runCatching {
            val targetClass = Class.forName(interfaceClassName, false, classLoader)
            val implManagerClass = Class.forName(INTERFACES_IMPL_MANAGER_CLASS, false, classLoader)
            val getImpl = implManagerClass.methods.firstOrNull {
                it.name == "getImpl" && it.parameterCount == 1
            }?.apply { isAccessible = true } ?: return@runCatching null
            getImpl.invoke(null, targetClass)
        }.getOrNull()
    }

    private fun dispatchSystemFingerprintRefresh() {
        val kum = resolveKeyguardUpdateMonitor()
        if (kum != null) {
            runCatching {
                val method = resolveUpdateFingerprintListeningMethod(kum.javaClass)
                method?.invoke(kum, BIOMETRIC_ACTION_UPDATE)
            }.onFailure {
                HookLogger.w(
                    NotificationMediaAodLyricHooker.TAG,
                    "刷新 KeyguardUpdateMonitor 指纹监听态失败",
                    it,
                )
            }
        }
        val gxzw = resolveGxzwManager()
        if (gxzw != null) {
            runCatching {
                val method = resolveUpdateGxzwStateMethod(gxzw.javaClass)
                method?.invoke(gxzw)
            }.onFailure {
                HookLogger.w(
                    NotificationMediaAodLyricHooker.TAG,
                    "刷新 MiuiGxzwManager 图标状态失败",
                    it,
                )
            }
        }
    }

    internal fun resolveGxzwManager(): Any? {
        gxzwManagerRef?.get()?.let { return it }
        val classLoader = hostClassLoaderRef?.get() ?: return null
        val resolved = runCatching {
            val factoryClass = Class.forName(MIUI_FINGERPRINT_FACTORY_CLASS, false, classLoader)
            val getManager = factoryClass.getDeclaredMethod("getFingerPrintManager")
                .apply { isAccessible = true }
            val manager = getManager.invoke(null) ?: return@runCatching null
            val gxzwClass = Class.forName(MIUI_GXZW_MANAGER_CLASS, false, classLoader)
            if (gxzwClass.isInstance(manager)) manager else null
        }.getOrNull() ?: return null
        gxzwManagerRef = WeakReference(resolved)
        return resolved
    }

    internal fun resolveKeyguardUpdateMonitor(): Any? {
        keyguardUpdateMonitorRef?.get()?.let { return it }
        val gxzw = resolveGxzwManager() ?: return null
        val resolved = runCatching {
            val stubField = generateSequence<Class<*>>(gxzw.javaClass) { it.superclass }
                .firstNotNullOfOrNull { cls ->
                    cls.declaredFields.firstOrNull { it.name == "mKeyguardUpdateMonitor" }
                }
                ?.apply { isAccessible = true }
                ?: return@runCatching null
            val stub = stubField.get(gxzw) ?: return@runCatching null
            val lazyField = generateSequence<Class<*>>(stub.javaClass) { it.superclass }
                .firstNotNullOfOrNull { cls ->
                    cls.declaredFields.firstOrNull { it.name == "keyguardUpdateMonitor" }
                }
                ?.apply { isAccessible = true }
                ?: return@runCatching null
            val lazy = lazyField.get(stub) ?: return@runCatching null
            val getMethod = lazy.javaClass.getMethod("get").apply { isAccessible = true }
            getMethod.invoke(lazy)
        }.getOrNull() ?: return null
        keyguardUpdateMonitorRef = WeakReference(resolved)
        return resolved
    }

    private fun resolveUpdateFingerprintListeningMethod(clazz: Class<*>): Method? {
        if (updateFingerprintListeningOwner === clazz && updateFingerprintListeningMethod != null) {
            return updateFingerprintListeningMethod
        }
        val method = generateSequence<Class<*>>(clazz) { it.superclass }
            .firstNotNullOfOrNull { cls ->
                runCatching {
                    cls.getDeclaredMethod(
                        "updateFingerprintListeningState",
                        Int::class.javaPrimitiveType,
                    ).apply { isAccessible = true }
                }.getOrNull()
            }
        updateFingerprintListeningOwner = clazz
        updateFingerprintListeningMethod = method
        return method
    }

    private fun resolveUpdateGxzwStateMethod(clazz: Class<*>): Method? {
        ensureGxzwMethods(clazz)
        return updateGxzwStateMethod
    }

    private fun isKeyguardAuthen(gxzw: Any): Boolean = runCatching {
        ensureGxzwMethods(gxzw.javaClass)
        getKeyguardAuthenMethod?.invoke(gxzw) == true
    }.getOrDefault(false)

    private fun ensureGxzwMethods(clazz: Class<*>) {
        if (gxzwMethodOwner === clazz &&
            updateGxzwStateMethod != null &&
            getKeyguardAuthenMethod != null
        ) {
            return
        }
        updateGxzwStateMethod = generateSequence<Class<*>>(clazz) { it.superclass }
            .firstNotNullOfOrNull { cls ->
                runCatching {
                    cls.getDeclaredMethod("updateGxzwState").apply { isAccessible = true }
                }.getOrNull()
            }
        getKeyguardAuthenMethod = generateSequence<Class<*>>(clazz) { it.superclass }
            .firstNotNullOfOrNull { cls ->
                runCatching {
                    cls.getDeclaredMethod("getKeyguardAuthen").apply { isAccessible = true }
                }.getOrNull()
            }
        gxzwMethodOwner = clazz
    }

    private inline fun runOnMain(crossinline action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) action()
        else mainHandler.post { action() }
    }

    private class ShadeWindowDispatchTouchHook : Hooker {
        override fun intercept(chain: Chain): Any? {
            if (SystemUiHookLifetime.retired) return chain.proceed()
            val windowView = chain.thisObject as? View ?: return chain.proceed()
            val event = chain.args.firstOrNull() as? MotionEvent ?: return chain.proceed()
            val intercepted = handleShadeWindowDispatchTouchEvent(windowView, event)
            return intercepted ?: chain.proceed()
        }
    }

    private class ShouldListenForFingerprintHook : Hooker {
        override fun intercept(chain: Chain): Any? {
            if (SystemUiHookLifetime.retired) return chain.proceed()
            if (shouldBlockShouldListenForFingerprint(chain.thisObject)) {
                return false
            }
            return chain.proceed()
        }
    }

    private class DismissGxzwIconHook : Hooker {
        override fun intercept(chain: Chain): Any? {
            if (SystemUiHookLifetime.retired) return chain.proceed()
            val forcedDismiss = resolveDismissGxzwOverride(chain.thisObject)
            return if (forcedDismiss != null) {
                chain.proceed(arrayOf(forcedDismiss))
            } else {
                chain.proceed()
            }
        }
    }

    private class RequestFaceAuthenticateHook : Hooker {
        override fun intercept(chain: Chain): Any? {
            if (SystemUiHookLifetime.retired) return chain.proceed()
            if (handleRequestFaceAuthenticate(chain.thisObject)) {
                return null
            }
            return chain.proceed()
        }
    }

    private class GxzwIconOnTouchDownHook : Hooker {
        override fun intercept(chain: Chain): Any? {
            if (SystemUiHookLifetime.retired) return chain.proceed()
            if (shouldBlockGxzwTouchDown()) {
                return null
            }
            return chain.proceed()
        }
    }

    private class ShowChargeAnimationHook : Hooker {
        override fun intercept(chain: Chain): Any? {
            if (SystemUiHookLifetime.retired) return chain.proceed()
            if (handleShowChargeAnimation(chain.thisObject)) {
                return null
            }
            return chain.proceed()
        }
    }

    private class PrepareChargeAnimationHook : Hooker {
        override fun intercept(chain: Chain): Any? {
            if (SystemUiHookLifetime.retired) return chain.proceed()
            if (handlePrepareChargeAnimation(chain.thisObject)) {
                return null
            }
            return chain.proceed()
        }
    }

    private class ShowMissedTipHook : Hooker {
        override fun intercept(chain: Chain): Any? {
            if (SystemUiHookLifetime.retired) return chain.proceed()
            val show = chain.args.firstOrNull() == true
            if (handleShowMissedTip(chain.thisObject, show)) {
                return null
            }
            return chain.proceed()
        }
    }

    private class CheckBatteryStatusHook : Hooker {
        override fun intercept(chain: Chain): Any? {
            if (SystemUiHookLifetime.retired) return chain.proceed()
            val result = chain.proceed()
            handleCheckBatteryStatus(chain.thisObject, chain.args.firstOrNull())
            return result
        }
    }

    private class HandleDeviceNotificationHook : Hooker {
        override fun intercept(chain: Chain): Any? {
            if (SystemUiHookLifetime.retired) return chain.proceed()
            val bundle = chain.args.firstOrNull() as? Bundle
            if (handleDeviceNotification(chain.thisObject, bundle)) {
                return null
            }
            return chain.proceed()
        }
    }

    private class StartAnimationForChargeNumberHook : Hooker {
        override fun intercept(chain: Chain): Any? {
            if (SystemUiHookLifetime.retired) return chain.proceed()
            if (handleStartAnimationForChargeNumber(chain.thisObject)) {
                return null
            }
            return chain.proceed()
        }
    }

    private class KeyguardLifecycleHandleMessageHook : Hooker {
        override fun intercept(chain: Chain): Any? {
            if (SystemUiHookLifetime.retired) return chain.proceed()
            val msg = chain.args.firstOrNull() as? Message
            if (msg != null) {
                handleKeyguardLifecycleMessage(chain.thisObject, msg.what, msg.arg1)
            }
            return chain.proceed()
        }
    }
}
