/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.island

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.graphics.drawable.InsetDrawable
import android.os.Handler
import android.os.Looper
import android.widget.ImageView
import androidx.core.graphics.drawable.toDrawable
import com.juren233.hyperlyricsenhanced.root.reload.SystemUiHookLifetime
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger
import io.github.libxposed.api.XposedInterface.Chain
import io.github.libxposed.api.XposedInterface.Hooker
import io.github.libxposed.api.XposedModule
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * 超级岛封面样式「来源标识」：在封面位显示单色来源 logo，按岛上歌词主色染色。
 *
 * 取图顺序：
 * 1. 词幕提供方随注册带来的 logo（只认当前活动提供方，且其播放器包名与岛上的包名一致）；
 * 2. 该应用媒体通知的小图标（系统媒体数据里的 appIcon，状态栏同款单色图标）；
 * 3. 都没有时返回 null，调用方保留原生封面。
 *
 * 提供方声明为彩色（colorful）的 logo 不染色，与词幕一致。
 */
internal object IslandCoverSourceLogo {
    private const val TAG = "IslandSourceLogo"
    private const val CONTROLLER_CLASS =
        "com.android.systemui.statusbar.notification.mediaisland.MiuiIslandMediaControllerImpl"

    /** logo 四周留白占槽位边长的比例：19dp 的图标槽位缩到约 14dp，与系统岛上单色小图标同尺寸。 */
    internal const val INSET_FRACTION = 0.13f

    enum class Source { PROVIDER, NOTIFICATION, NONE }

    data class Resolved(val drawable: Drawable, val colorful: Boolean, val source: Source)

    private data class ProviderLogoState(
        val playerPackageName: String,
        val bitmap: Bitmap,
        val colorful: Boolean,
    )

    @Volatile
    private var providerLogo: ProviderLogoState? = null

    private val notificationIcons = ConcurrentHashMap<String, Icon>()

    /** 当前岛上歌词的主色；跟随歌词样式（封面取色、莫奈、自定义、跟随状态栏）变化。 */
    @Volatile
    internal var tintColor: Int = Color.WHITE
        private set

    /** 正在显示 logo 的封面视图 → 是否彩色 logo（彩色不参与重新染色）。 */
    private val trackedViews = WeakHashMap<ImageView, Boolean>()

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    /** 纯逻辑：根据现有材料决定用哪一种来源。 */
    internal fun pickSource(
        packageName: String?,
        providerPlayerPackageName: String?,
        providerHasLogo: Boolean,
        hasNotificationIcon: Boolean,
    ): Source = when {
        packageName.isNullOrEmpty() -> Source.NONE
        providerHasLogo && providerPlayerPackageName == packageName -> Source.PROVIDER
        hasNotificationIcon -> Source.NOTIFICATION
        else -> Source.NONE
    }

    /** 纯逻辑：彩色 logo 不染色（null），否则取歌词主色的第一段颜色，没有就用白色。 */
    internal fun tintFor(colorful: Boolean, primaryColors: IntArray?): Int? {
        if (colorful) return null
        return primaryColors?.firstOrNull() ?: Color.WHITE
    }

    /** 词幕活动提供方变化时调用（与 LyriconSource 的回调同步）。 */
    fun onActiveProviderChanged(
        playerPackageName: String?,
        logo: io.github.proify.lyricon.subscriber.ProviderLogo?,
    ) {
        val bitmap = logo?.takeIf {
            it.type == io.github.proify.lyricon.subscriber.ProviderLogo.TYPE_BITMAP
        }?.let { runCatching { it.toBitmap() }.getOrNull() }
        providerLogo = if (playerPackageName.isNullOrEmpty() || bitmap == null) {
            null
        } else {
            ProviderLogoState(playerPackageName, bitmap, logo.colorful)
        }
    }

    /** 记录媒体岛创建时系统媒体数据里的通知小图标，按包名缓存。 */
    fun hook(module: XposedModule, classLoader: ClassLoader) {
        val controllerClass = classLoader.loadClass(CONTROLLER_CLASS)
        val methods = controllerClass.declaredMethods
            .filter { it.name == "addDynamicIslandView" && it.parameterTypes.size == 3 }
        methods.forEach { method ->
            method.isAccessible = true
            module.hook(method).intercept(RecordNotificationIconHook())
        }
        if (methods.isEmpty()) {
            HookLogger.w(TAG, "未找到媒体岛创建入口，来源标识只能用提供方 logo")
        }
    }

    private class RecordNotificationIconHook : Hooker {
        override fun intercept(chain: Chain): Any? {
            if (!SystemUiHookLifetime.retired) {
                runCatching { record(chain.args.getOrNull(2)) }
            }
            return chain.proceed()
        }
    }

    private fun record(mediaData: Any?) {
        mediaData ?: return
        val packageName = readField(mediaData, "packageName") as? String ?: return
        val icon = readField(mediaData, "appIcon") as? Icon
        if (icon == null) {
            notificationIcons.remove(packageName)
        } else {
            notificationIcons[packageName] = icon
        }
    }

    private fun readField(target: Any, name: String): Any? {
        var type: Class<*>? = target.javaClass
        while (type != null) {
            val field = runCatching { type.getDeclaredField(name) }.getOrNull()
            if (field != null) {
                field.isAccessible = true
                return field.get(target)
            }
            type = type.superclass
        }
        return null
    }

    fun resolve(context: Context, packageName: String?): Resolved? {
        val provider = providerLogo
        val icon = packageName?.let { notificationIcons[it] }
        return when (
            pickSource(
                packageName = packageName,
                providerPlayerPackageName = provider?.playerPackageName,
                providerHasLogo = provider != null,
                hasNotificationIcon = icon != null,
            )
        ) {
            Source.PROVIDER -> Resolved(
                provider!!.bitmap.toDrawable(context.resources),
                provider.colorful,
                Source.PROVIDER,
            )
            Source.NOTIFICATION -> icon!!.loadDrawable(context)?.let {
                Resolved(it, colorful = false, source = Source.NOTIFICATION)
            }
            Source.NONE -> null
        }
    }

    /** 把 logo 放进封面位视图并染色；视图被系统重新绑定时由样式钩子再次调用。 */
    fun show(view: ImageView, resolved: Resolved) {
        val inset = InsetDrawable(resolved.drawable.mutate(), INSET_FRACTION)
        view.setImageDrawable(inset)
        val tint = tintFor(resolved.colorful, intArrayOf(tintColor))
        if (tint == null) view.clearColorFilter() else view.setColorFilter(tint, PorterDuff.Mode.SRC_IN)
        synchronized(trackedViews) { trackedViews[view] = resolved.colorful }
    }

    /** 视图离开「来源标识」样式时调用，去掉染色并停止跟踪。 */
    fun release(view: ImageView?) {
        view ?: return
        val removed = synchronized(trackedViews) { trackedViews.remove(view) != null }
        if (removed) view.clearColorFilter()
    }

    fun isShowing(view: ImageView?): Boolean =
        view != null && synchronized(trackedViews) { trackedViews.containsKey(view) }

    /** 歌词样式落到岛上后调用，logo 颜色跟着歌词主色走。 */
    fun onLyricPrimaryColors(colors: IntArray?) {
        val next = tintFor(colorful = false, primaryColors = colors) ?: return
        if (next == tintColor) return
        tintColor = next
        val views = synchronized(trackedViews) { trackedViews.filterValues { colorful -> !colorful }.keys.toList() }
        if (views.isEmpty()) return
        val retint = { views.forEach { it.setColorFilter(next, PorterDuff.Mode.SRC_IN) } }
        if (Looper.myLooper() == Looper.getMainLooper()) retint() else mainHandler.post(retint)
    }

    fun cleanup() {
        val views = synchronized(trackedViews) {
            trackedViews.keys.toList().also { trackedViews.clear() }
        }
        views.forEach { it.clearColorFilter() }
        notificationIcons.clear()
        providerLogo = null
        tintColor = Color.WHITE
    }
}
