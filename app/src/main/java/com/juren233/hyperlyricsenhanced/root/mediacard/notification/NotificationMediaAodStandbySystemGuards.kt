/* Copyright 2026 juren233 */
@file:Suppress("PrivateApi")

package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.os.Handler
import android.os.Looper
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
    internal const val BIOMETRIC_ACTION_UPDATE = 2

    private const val SNAPSHOT_TAG_KEYGUARD_UPDATE_MONITOR = "kum"
    private const val SNAPSHOT_TAG_GXZW_MANAGER = "gxzw"

    private class TouchInterceptStream(
        val targetRootRef: WeakReference<StandbyRootView>,
        var activeStandbyAvailable: Boolean = true,
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val touchStreams = WeakHashMap<View, TouchInterceptStream>()

    @Volatile
    private var appliedFingerprintBlocked: Boolean = false
    private var hostClassLoaderRef: WeakReference<ClassLoader>? = null
    private var keyguardUpdateMonitorRef: WeakReference<Any>? = null
    private var gxzwManagerRef: WeakReference<Any>? = null

    private var updateFingerprintListeningOwner: Class<*>? = null
    private var updateFingerprintListeningMethod: Method? = null
    private var gxzwMethodOwner: Class<*>? = null
    private var updateGxzwStateMethod: Method? = null
    private var getKeyguardAuthenMethod: Method? = null

    internal val isAppliedFingerprintBlockedForTest: Boolean
        get() = appliedFingerprintBlocked

    internal val activeTouchStreamCountForTest: Int
        get() = touchStreams.size

    internal fun isManualStandbyFingerprintBlocked(): Boolean =
        !SystemUiHookLifetime.retired && appliedFingerprintBlocked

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

        return shadeTouchHookCount to fingerprintHookCount
    }

    internal fun findActiveManualStandbyForHost(
        windowView: View,
        states: List<ControllerState>,
    ): StandbyOverlay? {
        for (state in states) {
            val standby = state.standbyOverlay ?: continue
            if (state.manualLockScreenStandby &&
                !standby.isReleased() &&
                !standby.isExiting &&
                standby.root.manualTouchExitEnabled &&
                standby.hostContainer === windowView
            ) {
                return standby
            }
        }
        return null
    }

    /**
     * 处理 `NotificationShadeWindowView.dispatchTouchEvent`：
     * 返回非空布尔值表示本次事件已由手动亮屏 Standby 拦截消费，调用方不得继续调用 `chain.proceed()`；
     * 返回 `null` 表示透传给系统原生锁屏处理。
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
            val standby = findActiveManualStandbyForHost(windowView, statesProvider())
                ?: return null
            val targetRoot = standby.root
            touchStreams[windowView] = TouchInterceptStream(
                targetRootRef = WeakReference(targetRoot),
                activeStandbyAvailable = true,
            )
            dispatchTransformedToStandby(windowView, targetRoot, event)
            return true
        }

        val stream = touchStreams[windowView] ?: return null
        val targetRoot = stream.targetRootRef.get()
        val currentStandby = findActiveManualStandbyForHost(windowView, statesProvider())
        val stillValid = targetRoot != null &&
            currentStandby != null &&
            currentStandby.root === targetRoot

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
                standby != null &&
                !standby.isReleased() &&
                !standby.isExiting &&
                standby.isPreventScreenOffActive
        }

    internal fun syncStandbySystemGuards(
        forceRelease: Boolean = false,
        statesProvider: () -> List<ControllerState> = {
            synchronized(NotificationMediaAodLyricHooker.states) {
                NotificationMediaAodLyricHooker.states.values.toList()
            }
        },
    ) {
        val desiredFingerprintBlocked = !forceRelease &&
            computeDesiredFingerprintBlocked(statesProvider())
        val shouldRefresh = desiredFingerprintBlocked != appliedFingerprintBlocked ||
            (forceRelease && appliedFingerprintBlocked)
        appliedFingerprintBlocked = desiredFingerprintBlocked
        if (forceRelease) {
            touchStreams.clear()
        }
        if (!shouldRefresh) return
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

    internal fun releaseAll() {
        syncStandbySystemGuards(forceRelease = true)
        appliedFingerprintBlocked = false
        touchStreams.clear()
        hostClassLoaderRef = null
        keyguardUpdateMonitorRef = null
        gxzwManagerRef = null
        updateFingerprintListeningOwner = null
        updateFingerprintListeningMethod = null
        gxzwMethodOwner = null
        updateGxzwStateMethod = null
        getKeyguardAuthenMethod = null
    }

    internal fun setHostInstancesForTest(
        keyguardUpdateMonitor: Any? = null,
        gxzwManager: Any? = null,
        classLoader: ClassLoader? = null,
    ) {
        keyguardUpdateMonitorRef = keyguardUpdateMonitor?.let(::WeakReference)
        gxzwManagerRef = gxzwManager?.let(::WeakReference)
        hostClassLoaderRef = classLoader?.let(::WeakReference)
        updateFingerprintListeningOwner = null
        updateFingerprintListeningMethod = null
        gxzwMethodOwner = null
        updateGxzwStateMethod = null
        getKeyguardAuthenMethod = null
    }

    internal fun snapshotForReload(): Array<Any> {
        val items = ArrayList<Any>(2)
        keyguardUpdateMonitorRef?.get()?.let { items.add(arrayOf(SNAPSHOT_TAG_KEYGUARD_UPDATE_MONITOR, it)) }
        gxzwManagerRef?.get()?.let { items.add(arrayOf(SNAPSHOT_TAG_GXZW_MANAGER, it)) }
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
            }
        }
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

    private class GxzwIconOnTouchDownHook : Hooker {
        override fun intercept(chain: Chain): Any? {
            if (SystemUiHookLifetime.retired) return chain.proceed()
            if (shouldBlockGxzwTouchDown()) {
                return null
            }
            return chain.proceed()
        }
    }
}
