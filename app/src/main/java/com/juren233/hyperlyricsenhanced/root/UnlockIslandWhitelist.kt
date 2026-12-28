package com.juren233.hyperlyricsenhanced.root

import android.content.SharedPreferences
import android.os.Bundle
import android.view.View
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.root.island.MediaFreeformPendingIntentFallback
import com.juren233.hyperlyricsenhanced.root.reload.SystemUiHookLifetime
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger
import io.github.libxposed.api.XposedInterface.Chain
import io.github.libxposed.api.XposedInterface.HookHandle
import io.github.libxposed.api.XposedInterface.Hooker
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

object UnlockIslandWhitelist {
    private const val TARGET_CLASS = "miui.systemui.notification.NotificationSettingsManager"
    private const val TARGET_METHOD = "mediaIslandSupportMiniWindow"
    private const val BASE_CONTENT_CLASS =
        "miui.systemui.dynamicisland.window.content.DynamicIslandBaseContentView"
    private const val CAN_EXPANDED_VIEW_SLIDE_METHOD = "canExpandedViewSlide"
    private const val UPDATE_MINI_BAR_METHOD = "updateMiniBar"
    private const val GET_CURRENT_ISLAND_DATA_METHOD = "getCurrentIslandData"
    private const val ISLAND_DATA_CLASS =
        "com.android.systemui.plugins.miui.dynamicisland.DynamicIslandData"
    private const val GET_EXTRAS_METHOD = "getExtras"
    private const val COORDINATOR_CLASS =
        "miui.systemui.dynamicisland.event.DynamicIslandEventCoordinator"
    private const val OPEN_FREEFORM_METHOD = "openFreeForm"

    internal lateinit var module: XposedModule
    private val hookedClassLoaders = java.util.Collections.synchronizedSet(
        java.util.Collections.newSetFromMap(java.util.WeakHashMap<ClassLoader, Boolean>())
    )
    private val hookHandles = ConcurrentHashMap<Method, HookHandle>()
    private val targetLoaders = DefiningClassLoaderTracker(TARGET_CLASS)
    private val baseContentLoaders = DefiningClassLoaderTracker(BASE_CONTENT_CLASS)
    private val coordinatorLoaders = DefiningClassLoaderTracker(COORDINATOR_CLASS)
    private var registeredPrefs: SharedPreferences? = null
    private var prefsListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private val loggedFirstHit = java.util.concurrent.atomic.AtomicBoolean(false)
    private val loggedFirstFallbackSlide = java.util.concurrent.atomic.AtomicBoolean(false)
    private val loggedFirstFallbackOpen = java.util.concurrent.atomic.AtomicBoolean(false)

    fun hook(xposedModule: XposedModule, defaultClassLoader: ClassLoader) {
        module = xposedModule
        val prefs = (module as HookEntry).prefs
        val prefKey = RootConstants.KEY_HOOK_REMOVE_ISLAND_WHITELIST

        unregisterPreferenceListener()
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == prefKey) {
                val enabled = prefs.getBoolean(prefKey, RootConstants.DEFAULT_HOOK_REMOVE_ISLAND_WHITELIST)
                if (enabled) {
                    hookAllKnownClassLoaders()
                } else {
                    unhookAll()
                }
            }
        }
        prefsListener = listener
        registeredPrefs = prefs
        prefs.registerOnSharedPreferenceChangeListener(listener)

        doHookInClassLoader(defaultClassLoader)
    }

    fun doHookInClassLoader(cl: ClassLoader?) {
        if (cl == null || !hookedClassLoaders.add(cl)) return
        // 开关关闭时也要记下定义目标类的 loader，重新开启时才能给它补装。
        val targetClass = runCatching { targetLoaders.resolve(cl) }
            .onFailure { e -> HookLogger.e("UnlockIslandWhitelist", "媒体超级岛下拉小窗白名单注入失败", e) }
            .getOrNull()
        val baseContentClass = runCatching { baseContentLoaders.resolve(cl) }.getOrNull()
        val coordinatorClass = runCatching { coordinatorLoaders.resolve(cl) }.getOrNull()
        if (targetClass == null && baseContentClass == null && coordinatorClass == null) return

        val prefs = (module as? HookEntry)?.prefs ?: return
        val enabled = prefs.getBoolean(
            RootConstants.KEY_HOOK_REMOVE_ISLAND_WHITELIST,
            RootConstants.DEFAULT_HOOK_REMOVE_ISLAND_WHITELIST,
        )
        if (!enabled) return

        targetClass?.let(::installHook)
        baseContentClass?.let(::installSlideFallbackHook)
        coordinatorClass?.let(::installOpenFreeformFallbackHook)
    }

    private fun installHook(targetClass: Class<*>) {
        runCatching {
            val method = targetClass.declaredMethods.find { it.name == TARGET_METHOD }

            if (method != null && !hookHandles.containsKey(method)) {
                module.deoptimize(method)
                val handle = module.hook(method).intercept(ReturnTrueHooker())
                // 并发补装时只保留一份 Hook。
                if (hookHandles.putIfAbsent(method, handle) != null) {
                    handle.unhook()
                    return@runCatching
                }
                HookLogger.i(
                    "UnlockIslandWhitelist",
                    "超级岛下拉小窗白名单 Hook 已安装: method=$TARGET_METHOD"
                )
            } else if (method == null) {
                HookLogger.d(
                    "UnlockIslandWhitelist",
                    "$TARGET_CLASS 存在但未找到方法 $TARGET_METHOD"
                )
            }
        }.onFailure { e ->
            HookLogger.e("UnlockIslandWhitelist", "媒体超级岛下拉小窗白名单注入失败", e)
        }
    }

    private fun installSlideFallbackHook(baseContentClass: Class<*>) {
        runCatching {
            val method = baseContentClass.declaredMethods.firstOrNull {
                it.name == CAN_EXPANDED_VIEW_SLIDE_METHOD && it.parameterCount == 1
            } ?: return@runCatching
            if (hookHandles.containsKey(method)) return@runCatching
            val getData = baseContentClass.getDeclaredMethod(GET_CURRENT_ISLAND_DATA_METHOD).apply {
                isAccessible = true
            }
            val dataClass = baseContentClass.classLoader?.loadClass(ISLAND_DATA_CLASS) ?: return@runCatching
            val getExtras = dataClass.getDeclaredMethod(GET_EXTRAS_METHOD).apply {
                isAccessible = true
            }
            // canExpandedViewSlide 为 private final，同步 deoptimize 调用方 updateMiniBar 防 ART 内联绕过。
            baseContentClass.declaredMethods.firstOrNull {
                it.name == UPDATE_MINI_BAR_METHOD && it.parameterCount == 1
            }?.let { module.deoptimize(it) }
            module.deoptimize(method)
            val handle = module.hook(method).intercept(CanExpandedViewSlideFallbackHooker(getData, getExtras))
            if (hookHandles.putIfAbsent(method, handle) != null) {
                handle.unhook()
                return@runCatching
            }
            HookLogger.i(
                "UnlockIslandWhitelist",
                "媒体超级岛非 Activity 下拉小窗兜底 Hook 已安装: method=$CAN_EXPANDED_VIEW_SLIDE_METHOD"
            )
        }.onFailure { e ->
            HookLogger.w(
                "UnlockIslandWhitelist",
                "安装下拉小窗兜底 Hook 失败（不影响原生白名单解锁）: ${e.javaClass.simpleName}"
            )
        }
    }

    private fun installOpenFreeformFallbackHook(coordinatorClass: Class<*>) {
        runCatching {
            val method = coordinatorClass.getDeclaredMethod(OPEN_FREEFORM_METHOD, Bundle::class.java)
            if (hookHandles.containsKey(method)) return@runCatching
            module.deoptimize(method)
            val handle = module.hook(method).intercept(OpenFreeFormFallbackHooker())
            if (hookHandles.putIfAbsent(method, handle) != null) {
                handle.unhook()
                return@runCatching
            }
            HookLogger.i(
                "UnlockIslandWhitelist",
                "媒体超级岛非 Activity 小窗启动兜底 Hook 已安装: method=$OPEN_FREEFORM_METHOD"
            )
        }.onFailure { e ->
            HookLogger.w(
                "UnlockIslandWhitelist",
                "安装小窗启动兜底 Hook 失败（不影响原生白名单解锁）: ${e.javaClass.simpleName}"
            )
        }
    }

    private fun hookAllKnownClassLoaders() {
        targetLoaders.knownClasses().forEach(::installHook)
        baseContentLoaders.knownClasses().forEach(::installSlideFallbackHook)
        coordinatorLoaders.knownClasses().forEach(::installOpenFreeformFallbackHook)
    }

    private fun unhookAll() {
        hookHandles.values.forEach { it.unhook() }
        hookHandles.clear()
        HookLogger.i("UnlockIslandWhitelist", "超级岛下拉小窗白名单 Hook 已移除")
    }

    private fun unregisterPreferenceListener() {
        val listener = prefsListener
        val prefs = registeredPrefs
        prefsListener = null
        registeredPrefs = null
        if (listener != null) prefs?.unregisterOnSharedPreferenceChangeListener(listener)
    }

    /**
     * 旧模块代退出时释放偏好监听和全部 loader/Hook 记录。
     * 不在这里 unhook：旧一代的 Hook 由框架交给新一代统一移除，旧一代在交接时调用
     * unhook 会与框架持有的模块锁互等（见 docs/knowledge-base/systemui-hot-reload.md）。
     */
    internal fun releaseForReload() {
        unregisterPreferenceListener()
        hookHandles.clear()
        hookedClassLoaders.clear()
        targetLoaders.clear()
        baseContentLoaders.clear()
        coordinatorLoaders.clear()
    }

    class ReturnTrueHooker : Hooker {
        override fun intercept(chain: Chain): Any? {
            if (SystemUiHookLifetime.retired) return chain.proceed()
            // hook 存在即代表功能开启，无需读取偏好
            if (UnlockIslandWhitelist.loggedFirstHit.compareAndSet(false, true)) {
                HookLogger.i("UnlockIslandWhitelist", "下拉小窗白名单 Hook 首次命中")
            }
            return true
        }
    }

    private class CanExpandedViewSlideFallbackHooker(
        private val getData: Method,
        private val getExtras: Method,
    ) : Hooker {
        override fun intercept(chain: Chain): Any? {
            if (SystemUiHookLifetime.retired) return chain.proceed()
            val thisView = chain.thisObject as? View
            val argView = chain.args.firstOrNull() ?: return chain.proceed()
            val targetExtras = extractExtras(argView) ?: return chain.proceed()
            val selfExtras = thisView?.let(::extractExtras)
            val target = MediaFreeformPendingIntentFallback.resolveTargetFromBundles(
                intentBundle = targetExtras,
                metadataBundle = selfExtras,
            ) ?: return chain.proceed()
            val original = MediaFreeformPendingIntentFallback.readPendingIntent(targetExtras)
                ?: return chain.proceed()
            val hostContext = HookEntry.instance?.systemUiContext ?: thisView?.context ?: return chain.proceed()
            val fallback = MediaFreeformPendingIntentFallback.buildLauncherPendingIntent(
                hostContext,
                target.packageName,
                target.userId,
            ) ?: return chain.proceed()

            targetExtras.putParcelable(MediaFreeformPendingIntentFallback.KEY_PENDING_INTENT, fallback)
            return try {
                val allowed = chain.proceed()
                if (allowed == true && loggedFirstFallbackSlide.compareAndSet(false, true)) {
                    HookLogger.i(
                        "UnlockIslandWhitelist",
                        "非 Activity 媒体通知下拉小窗兜底首次放行: pkg=${target.packageName}, userId=${target.userId}"
                    )
                }
                allowed
            } finally {
                targetExtras.putParcelable(MediaFreeformPendingIntentFallback.KEY_PENDING_INTENT, original)
            }
        }

        private fun extractExtras(view: Any): Bundle? = runCatching {
            val data = getData.invoke(view) ?: return null
            getExtras.invoke(data) as? Bundle
        }.getOrNull()
    }

    private class OpenFreeFormFallbackHooker : Hooker {
        override fun intercept(chain: Chain): Any? {
            if (SystemUiHookLifetime.retired) return chain.proceed()
            val source = chain.args.firstOrNull() as? Bundle ?: return chain.proceed()
            val hostContext = HookEntry.instance?.systemUiContext ?: return chain.proceed()
            val patched = MediaFreeformPendingIntentFallback.createPatchedFreeformBundle(hostContext, source)
                ?: return chain.proceed()
            if (loggedFirstFallbackOpen.compareAndSet(false, true)) {
                val pkg = patched.getString(MediaFreeformPendingIntentFallback.KEY_PACKAGE_NAME)
                val userId = patched.getInt(MediaFreeformPendingIntentFallback.KEY_USER_ID, 0)
                HookLogger.i(
                    "UnlockIslandWhitelist",
                    "非 Activity 媒体通知小窗启动兜底首次命中: pkg=$pkg, userId=$userId"
                )
            }
            return chain.proceed(arrayOf(patched))
        }
    }
}
