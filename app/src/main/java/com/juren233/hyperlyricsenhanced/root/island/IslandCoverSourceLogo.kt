/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.island

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.graphics.drawable.InsetDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.ImageView
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.core.graphics.drawable.toDrawable
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.coroutines.ModuleDispatchers
import com.juren233.hyperlyricsenhanced.root.reload.SystemUiHookLifetime
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger
import com.juren233.hyperlyricsenhanced.root.utils.LyricStyleHelper
import io.github.libxposed.api.XposedInterface.Chain
import io.github.libxposed.api.XposedInterface.Hooker
import io.github.libxposed.api.XposedModule
import kotlinx.coroutines.asExecutor
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToInt

/**
 * 超级岛封面样式「应用 logo」：在封面位显示单色应用 logo，按岛上歌词主色染色。
 *
 * 取图顺序：
 * 1. 词幕提供方随注册带来的 logo（只认当前活动提供方，且其播放器包名与岛上的包名一致）；
 * 2. 该应用媒体通知的小图标（系统媒体数据里的 appIcon），只在它是单色剪影时用；
 * 3. 已知自带白色 logo 的应用（波点音乐、QQ 音乐简洁版）按资源名取它的白色 logo；
 * 4. 桌面图标的单色层（主题图标用的那一层）；
 * 5. 都没有时返回 null，调用方改为显示彩色应用图标、不染色。
 *
 * 提供方声明为彩色（colorful）的 logo 不染色，与词幕一致。
 * 2～4 取到的图会先裁掉透明留白，图形本身撑满 logo 框，看起来与提供方 logo 一样大；
 * 提供方 logo 按原图显示，不裁。
 */
internal object IslandCoverSourceLogo {
    private const val TAG = "IslandSourceLogo"
    private const val CONTROLLER_CLASS =
        "com.android.systemui.statusbar.notification.mediaisland.MiuiIslandMediaControllerImpl"

    /** logo 四周留白占槽位边长的比例：19dp 的图标槽位缩到约 14dp，与系统岛上单色小图标同尺寸。 */
    internal const val INSET_FRACTION = 0.13f

    enum class Source { PROVIDER, NOTIFICATION, WHITE_LOGO, LAUNCHER_MONOCHROME, NONE }

    data class Resolved(val drawable: Drawable, val colorful: Boolean, val source: Source)

    private data class ProviderLogoState(
        val playerPackageName: String,
        val bitmap: Bitmap,
        val colorful: Boolean,
    )

    @Volatile
    private var providerLogo: ProviderLogoState? = null

    private val notificationIcons = ConcurrentHashMap<String, Icon>()

    /** 按图标内容识别身份：`TYPE_RESOURCE` 比包名+资源 id，`TYPE_URI` 比 URI，其余类型退回对象引用。 */
    internal sealed interface IconIdentity {
        data class Resource(val resPackage: String?, val resId: Int) : IconIdentity

        data class ContentUri(val type: Int, val uri: Uri?) : IconIdentity

        class Reference(val icon: Icon?) : IconIdentity {
            override fun equals(other: Any?): Boolean = other is Reference && icon === other.icon

            override fun hashCode(): Int = System.identityHashCode(icon)
        }
    }

    /**
     * 按包名缓存的取图结果（已裁好留白）；同一内容身份的图标对象直接命中缓存。
     * bitmap 为 null 表示三种单色图都没有，调用方显示彩色应用图标。
     */
    private data class CachedLogo(val iconIdentity: IconIdentity, val bitmap: Bitmap?, val source: Source)

    private val cachedLogos = ConcurrentHashMap<String, CachedLogo>()

    private val cleanupGeneration = AtomicLong(0L)
    private val defaultBackgroundExecutor: Executor = ModuleDispatchers.IO.asExecutor()

    @Volatile
    internal var backgroundExecutor: Executor = defaultBackgroundExecutor

    /**
     * 通知小图标是彩色应用图标、但安装包里自带白色 logo 的应用 → 资源名。
     * 这些应用只在 ColorOS 上把白色 logo 设成通知小图标，其他系统用彩色图标。
     */
    private val KNOWN_WHITE_LOGOS = mapOf(
        "cn.wenyu.bodian" to "notification_white_logo",
        "com.tencent.freemusic" to "notification_white_logo",
    )

    /** 读取其他应用的图片资源；单测里替换成假数据。 */
    internal interface AppDrawables {
        /** 按资源名取该应用的 drawable，没有这个资源时返回 null。 */
        fun named(context: Context, packageName: String, name: String): Drawable?

        /** 该应用桌面图标的单色层，图标不是自适应图标或没有单色层时返回 null。 */
        fun launcherMonochrome(context: Context, packageName: String): Drawable?
    }

    private object PackageManagerDrawables : AppDrawables {
        /** 别的应用的资源没有 R 常量可用，只能按名字查。 */
        @SuppressLint("DiscouragedApi")
        override fun named(context: Context, packageName: String, name: String): Drawable? {
            val res = context.packageManager.getResourcesForApplication(packageName)
            val id = res.getIdentifier(name, "drawable", packageName)
            if (id == 0) return null
            return ResourcesCompat.getDrawable(res, id, null)
        }

        override fun launcherMonochrome(context: Context, packageName: String): Drawable? =
            (context.packageManager.getApplicationIcon(packageName) as? AdaptiveIconDrawable)?.monochrome
    }

    @Volatile
    internal var appDrawables: AppDrawables = PackageManagerDrawables

    /** 单色剪影：看得见的像素里，同一种颜色至少占这么多。 */
    private const val SILHOUETTE_DOMINANT_SHARE = 0.95f

    /** 剪影颜色统计前先缩放到此最大边长，避免大图逐像素扫描。 */
    private const val SILHOUETTE_SAMPLE_SIZE = 48

    /** 15 位 RGB555 桶总数（32 × 32 × 32）。 */
    private const val SILHOUETTE_BUCKET_COUNT = 1 shl 15

    /** 光栅化的目标长边尺寸（px）：小图放大、超大矢量或自适应图标同样限缩到此尺寸。 */
    private const val RASTER_SIZE = 192

    /**
     * 裁完的图长边不足这么多 px 时放大到这个尺寸：封面位按图的固有尺寸算四周留白并取整，
     * 图太小时取整误差会让 logo 忽大忽小。
     */
    private const val MIN_TRIMMED_SIZE = 96

    /** 不透明度过半才算看得见的图形，抗锯齿留下的淡边不算进外框。 */
    private const val VISIBLE_ALPHA = 0x80

    /** 当前岛上歌词的主色（渐变时多个）；跟随歌词样式（封面取色、莫奈、自定义、跟随状态栏）变化。 */
    @Volatile
    private var lyricColors: IntArray = intArrayOf(Color.WHITE)

    /** 「logo 着色」当前方式（ISLAND_APP_LOGO_TINT_*）。 */
    @Volatile
    internal var tintMode: Int = RootConstants.DEFAULT_HOOK_ISLAND_APP_LOGO_TINT_MODE
        private set

    /** 「logo 着色」选原始白色、莫奈、封面色、封面渐变色、自定义时算好的颜色。 */
    @Volatile
    private var ownColors: IntArray = intArrayOf(Color.WHITE)

    /** 「跟随状态栏颜色」时某个视图位置上的状态栏图标颜色；单测里替换。 */
    @Volatile
    internal var statusBarColorOf: (ImageView) -> Int = IslandStatusBarColorMonitor::colorFor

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
            HookLogger.w(TAG, "未找到媒体岛创建入口，应用 logo 只能用提供方 logo")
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

    internal fun record(mediaData: Any?) {
        mediaData ?: return
        val packageName = readField(mediaData, "packageName") as? String ?: return
        val icon = readField(mediaData, "appIcon") as? Icon
        if (icon == null) {
            notificationIcons.remove(packageName)
        } else {
            notificationIcons[packageName] = icon
        }
    }

    private fun readField(target: Any, name: String): Any? =
        IslandReflect.declaredField(target.javaClass, name)?.get(target)

    internal fun iconIdentityOf(icon: Icon?): IconIdentity {
        if (icon == null) return IconIdentity.Reference(null)
        return when (icon.type) {
            Icon.TYPE_RESOURCE -> runCatching {
                IconIdentity.Resource(icon.resPackage, icon.resId)
            }.getOrElse { IconIdentity.Reference(icon) }
            Icon.TYPE_URI, Icon.TYPE_URI_ADAPTIVE_BITMAP -> runCatching {
                IconIdentity.ContentUri(icon.type, icon.uri)
            }.getOrElse { IconIdentity.Reference(icon) }
            else -> IconIdentity.Reference(icon)
        }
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
            else -> packageName?.takeIf { it.isNotEmpty() }?.let { appLogo(context, it, icon) }
        }
    }

    /**
     * 异步取应用 logo：已缓存（或提供方自带 logo）时当场同步回调；未缓存时放到后台线程取图与裁边，
     * 完成后回主线程回调，避免阻塞 SystemUI 主线程。
     */
    fun resolveAsync(context: Context, packageName: String?, onResolved: (Resolved?) -> Unit) {
        if (packageName.isNullOrEmpty()) {
            onResolved(null)
            return
        }
        val provider = providerLogo
        val icon = notificationIcons[packageName]
        when (
            pickSource(
                packageName = packageName,
                providerPlayerPackageName = provider?.playerPackageName,
                providerHasLogo = provider != null,
                hasNotificationIcon = icon != null,
            )
        ) {
            Source.PROVIDER -> {
                onResolved(
                    Resolved(
                        provider!!.bitmap.toDrawable(context.resources),
                        provider.colorful,
                        Source.PROVIDER,
                    ),
                )
                return
            }
            else -> {
                val identity = iconIdentityOf(icon)
                val cached = cachedLogos[packageName]?.takeIf { it.iconIdentity == identity }
                if (cached != null) {
                    onResolved(cached.toResolved(context))
                    return
                }
            }
        }
        val appContext = context.applicationContext ?: context
        val generation = cleanupGeneration.get()
        backgroundExecutor.execute {
            if (SystemUiHookLifetime.retired || cleanupGeneration.get() != generation) return@execute
            val resolved = resolve(appContext, packageName)
            mainHandler.post {
                if (SystemUiHookLifetime.retired || cleanupGeneration.get() != generation) return@post
                onResolved(resolved)
            }
        }
    }

    private fun CachedLogo.toResolved(context: Context): Resolved? {
        val bmp = bitmap ?: return null
        return Resolved(bmp.toDrawable(context.resources), colorful = false, source = source)
    }

    /** 通知小图标（剪影）→ 已知白色 logo → 桌面图标单色层；都没有返回 null。 */
    private fun appLogo(context: Context, packageName: String, icon: Icon?): Resolved? {
        val identity = iconIdentityOf(icon)
        val cached = cachedLogos.compute(packageName) { _, existing ->
            if (existing != null && existing.iconIdentity == identity) {
                existing
            } else {
                findAppLogo(context, packageName, icon, identity)
            }
        }!!
        return cached.toResolved(context)
    }

    private fun findAppLogo(
        context: Context,
        packageName: String,
        icon: Icon?,
        identity: IconIdentity,
    ): CachedLogo {
        val candidates = sequenceOf(
            Source.NOTIFICATION to { icon?.loadDrawable(context) },
            Source.WHITE_LOGO to {
                KNOWN_WHITE_LOGOS[packageName]?.let { appDrawables.named(context, packageName, it) }
            },
            Source.LAUNCHER_MONOCHROME to { appDrawables.launcherMonochrome(context, packageName) },
        )
        for ((source, load) in candidates) {
            val drawable = runCatching { load() }
                .onFailure { HookLogger.w(TAG, "应用 logo 取图失败: pkg=$packageName, source=$source, $it") }
                .getOrNull() ?: continue
            val trimmed = runCatching { trimToVisible(drawable) }
                .onFailure { HookLogger.w(TAG, "应用 logo 裁边失败: pkg=$packageName, source=$source, $it") }
                .getOrNull() ?: continue
            if (!isSilhouette(trimmed)) {
                val externalBitmap = (drawable as? BitmapDrawable)?.bitmap
                if (trimmed !== externalBitmap) trimmed.recycle()
                HookLogger.dLazy(TAG) { "应用 logo 不是单色剪影，跳过: pkg=$packageName, source=$source" }
                continue
            }
            return CachedLogo(identity, trimmed, source)
        }
        return CachedLogo(identity, null, Source.NONE)
    }

    private fun isSilhouette(bitmap: Bitmap): Boolean {
        val sample = if (bitmap.width > SILHOUETTE_SAMPLE_SIZE || bitmap.height > SILHOUETTE_SAMPLE_SIZE) {
            val scale = SILHOUETTE_SAMPLE_SIZE.toFloat() / maxOf(bitmap.width, bitmap.height)
            val width = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
            val height = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
            bitmap.scale(width, height)
        } else {
            bitmap
        }
        return try {
            val pixels = IntArray(sample.width * sample.height)
            sample.getPixels(pixels, 0, sample.width, 0, 0, sample.width, sample.height)
            isSilhouette(pixels)
        } finally {
            if (sample !== bitmap) sample.recycle()
        }
    }

    /**
     * 纯逻辑：看得见的像素（不透明度过半）里，最多的那种颜色占比够高才算单色剪影；
     * 颜色按每通道 32 级分档，抗锯齿带来的细微色差算同一种。
     */
    internal fun isSilhouette(pixels: IntArray): Boolean {
        val counts = IntArray(SILHOUETTE_BUCKET_COUNT)
        var visible = 0
        var dominant = 0
        for (pixel in pixels) {
            if (pixel ushr 24 < VISIBLE_ALPHA) continue
            visible++
            val bucket = ((pixel shr 19) and 0x1F shl 10) or ((pixel shr 11) and 0x1F shl 5) or ((pixel shr 3) and 0x1F)
            val count = ++counts[bucket]
            if (count > dominant) dominant = count
        }
        if (visible == 0) return false
        return dominant >= visible * SILHOUETTE_DOMINANT_SHARE
    }

    /**
     * 把图标画成位图并裁到不透明像素的外框，去掉图标自带的四周留白。
     * 整张透明时返回 null，调用方按原图显示。
     */
    internal fun trimToVisible(drawable: Drawable): Bitmap? {
        val externalBitmap = (drawable as? BitmapDrawable)?.bitmap
        val raster = if (externalBitmap != null) {
            val readable = if (externalBitmap.config == Bitmap.Config.ARGB_8888) {
                externalBitmap
            } else {
                externalBitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return null
            }
            val longestRaw = maxOf(readable.width, readable.height)
            if (longestRaw > RASTER_SIZE) {
                val scale = RASTER_SIZE.toFloat() / longestRaw
                val scaledW = (readable.width * scale).roundToInt().coerceAtLeast(1)
                val scaledH = (readable.height * scale).roundToInt().coerceAtLeast(1)
                val scaled = readable.scale(scaledW, scaledH)
                if (readable !== externalBitmap && scaled !== readable) readable.recycle()
                scaled
            } else {
                readable
            }
        } else {
            rasterize(drawable)
        }
        val width = raster.width
        val height = raster.height
        val pixels = IntArray(width * height)
        raster.getPixels(pixels, 0, width, 0, 0, width, height)
        val bounds = visibleBounds(pixels, width, height)
        if (bounds == null) {
            if (raster !== externalBitmap) raster.recycle()
            return null
        }
        val trimmed = if (bounds.width() == width && bounds.height() == height) {
            raster
        } else {
            Bitmap.createBitmap(raster, bounds.left, bounds.top, bounds.width(), bounds.height()).also {
                if (raster !== externalBitmap) raster.recycle()
            }
        }
        val longest = maxOf(trimmed.width, trimmed.height)
        if (longest >= MIN_TRIMMED_SIZE) return trimmed
        val scale = MIN_TRIMMED_SIZE.toFloat() / longest
        val enlarged = trimmed.scale(
            maxOf(1, (trimmed.width * scale).roundToInt()),
            maxOf(1, (trimmed.height * scale).roundToInt()),
        )
        if (enlarged !== trimmed && trimmed !== externalBitmap) trimmed.recycle()
        return enlarged
    }

    private fun rasterize(drawable: Drawable): Bitmap {
        val intrinsicW = drawable.intrinsicWidth.takeIf { it > 0 } ?: RASTER_SIZE
        val intrinsicH = drawable.intrinsicHeight.takeIf { it > 0 } ?: RASTER_SIZE
        val scale = RASTER_SIZE.toFloat() / maxOf(intrinsicW, intrinsicH)
        val width = (intrinsicW * scale).roundToInt().coerceAtLeast(1)
        val height = (intrinsicH * scale).roundToInt().coerceAtLeast(1)
        val raster = createBitmap(width, height)
        val copy = drawable.constantState?.newDrawable()?.mutate() ?: drawable
        copy.setBounds(0, 0, width, height)
        copy.draw(Canvas(raster))
        return raster
    }

    /** 纯逻辑：看得见的像素（不透明度过半）的外框，right/bottom 不含；整张透明返回 null。 */
    internal fun visibleBounds(pixels: IntArray, width: Int, height: Int): Rect? {
        var left = width
        var top = height
        var right = -1
        var bottom = -1
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                if (pixels[row + x] ushr 24 < VISIBLE_ALPHA) continue
                if (x < left) left = x
                if (x > right) right = x
                if (y < top) top = y
                if (y > bottom) bottom = y
            }
        }
        if (right < 0) return null
        return Rect(left, top, right + 1, bottom + 1)
    }

    /** 把 logo 放进封面位视图并染色；视图被系统重新绑定时由样式钩子再次调用。 */
    fun show(view: ImageView, resolved: Resolved) {
        view.setImageDrawable(AppLogoDrawable(resolved.drawable.mutate()))
        synchronized(trackedViews) { trackedViews[view] = resolved.colorful }
        applyTint(view, resolved.colorful)
    }

    /** 视图离开「应用 logo」样式时调用，去掉染色并停止跟踪。 */
    fun release(view: ImageView?) {
        view ?: return
        val removed = synchronized(trackedViews) { trackedViews.remove(view) != null }
        if (!removed) return
        view.clearColorFilter()
        (view.drawable as? AppLogoDrawable)?.gradientColors = null
    }

    fun isShowing(view: ImageView?): Boolean =
        view != null && synchronized(trackedViews) { trackedViews.containsKey(view) }

    /** 歌词样式落到岛上后调用；「logo 着色」为「跟随歌词」时 logo 颜色跟着歌词主色走。 */
    fun onLyricPrimaryColors(colors: IntArray?) {
        val next = colors?.takeIf { it.isNotEmpty() } ?: intArrayOf(Color.WHITE)
        if (next.contentEquals(lyricColors)) return
        lyricColors = next
        if (tintMode == RootConstants.ISLAND_APP_LOGO_TINT_FOLLOW_LYRIC) retintAll()
    }

    /**
     * 岛上样式重建时调用：记下「logo 着色」方式，以及该方式自己算出的颜色
     * （「跟随歌词」「跟随状态栏颜色」不需要，传 null）。
     */
    fun onTintSettings(mode: Int, colors: IntArray?) {
        val nextColors = colors?.takeIf { it.isNotEmpty() } ?: ownColors
        if (mode == tintMode && nextColors.contentEquals(ownColors)) return
        tintMode = mode
        ownColors = nextColors
        retintAll()
    }

    /** 状态栏图标反色时调用；「logo 着色」为「跟随状态栏颜色」时同步换色。 */
    fun onStatusBarTintChanged() {
        if (tintMode == RootConstants.ISLAND_APP_LOGO_TINT_STATUS_BAR) retintAll()
    }

    /**
     * 「logo 着色」方式自己的颜色，算法与歌词「字体颜色」同名选项相同；
     * 「跟随歌词」「跟随状态栏颜色」随歌词或状态栏实时变化，这里返回 null。
     */
    internal fun ownColorsFor(
        mode: Int,
        res: Resources,
        albumBitmap: Bitmap?,
        mediaColorKey: String?,
        customColor: Int,
    ): IntArray? {
        val source = when (mode) {
            RootConstants.ISLAND_APP_LOGO_TINT_WHITE -> return intArrayOf(Color.WHITE)
            RootConstants.ISLAND_APP_LOGO_TINT_MONET -> LyricStyleHelper.TextColorSource.MONET
            RootConstants.ISLAND_APP_LOGO_TINT_COVER -> LyricStyleHelper.TextColorSource.COVER
            RootConstants.ISLAND_APP_LOGO_TINT_COVER_GRADIENT -> LyricStyleHelper.TextColorSource.COVER_GRADIENT
            RootConstants.ISLAND_APP_LOGO_TINT_CUSTOM -> LyricStyleHelper.TextColorSource.CUSTOM
            else -> return null
        }
        return LyricStyleHelper.resolveTextColors(
            source = source,
            res = res,
            albumBitmap = albumBitmap,
            mediaColorKey = mediaColorKey,
            customTextColor = customColor,
        ).primary
    }

    /** 纯逻辑：该视图此刻应染的颜色；多于一种颜色时按从左到右的渐变画。 */
    internal fun colorsFor(view: ImageView): IntArray = when (tintMode) {
        RootConstants.ISLAND_APP_LOGO_TINT_FOLLOW_LYRIC -> lyricColors
        RootConstants.ISLAND_APP_LOGO_TINT_STATUS_BAR ->
            intArrayOf(runCatching { statusBarColorOf(view) }.getOrDefault(Color.WHITE))
        else -> ownColors
    }

    private fun retintAll() {
        val views = synchronized(trackedViews) { trackedViews.toMap() }
        if (views.isEmpty()) return
        val retint = { views.forEach { (view, colorful) -> applyTint(view, colorful) } }
        if (Looper.myLooper() == Looper.getMainLooper()) retint() else mainHandler.post(retint)
    }

    private fun applyTint(view: ImageView, colorful: Boolean) {
        val logo = view.drawable as? AppLogoDrawable
        if (colorful) {
            view.clearColorFilter()
            logo?.gradientColors = null
            return
        }
        val colors = colorsFor(view).distinct()
        if (colors.size > 1 && logo != null) {
            view.clearColorFilter()
            logo.gradientColors = colors.toIntArray()
        } else {
            logo?.gradientColors = null
            view.setColorFilter(tintFor(colorful = false, primaryColors = colors.toIntArray())!!, PorterDuff.Mode.SRC_IN)
        }
    }

    /**
     * 封面位里的 logo：四周按 [INSET_FRACTION] 留白；有 [gradientColors] 时，
     * 只在 logo 的图形上画从左到右的渐变（与歌词渐变方向一致）。
     *
     * 按 [area] 与 [gradientColors] 缓存 [LinearGradient]，并把渐变合成结果预渲染到小尺寸离屏位图，
     * 使常规绘制阶段不再调用 `saveLayer` 也不在 `draw()` 中分配对象；仅在尺寸超过缓存上限时退回 `saveLayer`。
     */
    internal class AppLogoDrawable(logo: Drawable) : InsetDrawable(logo, INSET_FRACTION) {
        var gradientColors: IntArray? = null
            set(value) {
                if (field.contentEqualsNullable(value)) return
                field = value
                if (value == null || value.size < 2) {
                    clearGradientCache()
                } else {
                    invalidateCachedBitmap()
                }
                invalidateSelf()
            }

        private val gradientPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        }
        private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val saveLayerRect = RectF()
        private var cachedShader: LinearGradient? = null
        private var cachedShaderLeft = Int.MIN_VALUE
        private var cachedShaderRight = Int.MIN_VALUE
        private var cachedShaderColors: IntArray? = null
        private var cachedBitmap: Bitmap? = null
        private var cachedBitmapCanvas: Canvas? = null
        private var cachedBoundsLeft = Int.MIN_VALUE
        private var cachedBoundsTop = Int.MIN_VALUE
        private var cachedBoundsWidth = -1
        private var cachedBoundsHeight = -1
        private var cachedAreaLeft = Int.MIN_VALUE
        private var cachedAreaTop = Int.MIN_VALUE
        private var cachedAreaRight = Int.MIN_VALUE
        private var cachedAreaBottom = Int.MIN_VALUE
        private var cachedAlpha = -1

        internal var shaderBuildCount = 0
            private set
        internal var bitmapBuildCount = 0
            private set

        override fun onBoundsChange(bounds: Rect) {
            super.onBoundsChange(bounds)
            val colors = gradientColors ?: return
            if (colors.size < 2) return
            val area = drawable?.bounds ?: bounds
            ensureShader(area, colors)
        }

        override fun setAlpha(alpha: Int) {
            super.setAlpha(alpha)
            if (cachedAlpha != alpha) {
                invalidateCachedBitmap()
            }
        }

        override fun draw(canvas: Canvas) {
            val colors = gradientColors
            if (colors == null || colors.size < 2) {
                super.draw(canvas)
                return
            }
            val currentBounds = bounds
            val width = currentBounds.width()
            val height = currentBounds.height()
            if (width <= 0 || height <= 0) return

            val area = drawable?.bounds ?: currentBounds
            ensureShader(area, colors)
            if (width <= MAX_CACHED_BITMAP_SIZE && height <= MAX_CACHED_BITMAP_SIZE) {
                val bitmap = ensureGradientBitmap(currentBounds, area, width, height)
                canvas.drawBitmap(bitmap, currentBounds.left.toFloat(), currentBounds.top.toFloat(), bitmapPaint)
                return
            }

            // 极端大尺寸时跳过离屏位图缓存，复用预分配 RectF 与已缓存 LinearGradient 执行 saveLayer。
            saveLayerRect.set(
                currentBounds.left.toFloat(),
                currentBounds.top.toFloat(),
                currentBounds.right.toFloat(),
                currentBounds.bottom.toFloat(),
            )
            val layer = canvas.saveLayer(saveLayerRect, null)
            super.draw(canvas)
            canvas.drawRect(currentBounds, gradientPaint)
            canvas.restoreToCount(layer)
        }

        private fun ensureShader(area: Rect, colors: IntArray) {
            if (cachedShader != null &&
                cachedShaderLeft == area.left &&
                cachedShaderRight == area.right &&
                cachedShaderColors.contentEqualsNullable(colors)
            ) {
                return
            }
            val shader = LinearGradient(
                area.left.toFloat(),
                0f,
                area.right.toFloat(),
                0f,
                colors,
                null,
                Shader.TileMode.CLAMP,
            )
            cachedShader = shader
            gradientPaint.shader = shader
            cachedShaderLeft = area.left
            cachedShaderRight = area.right
            cachedShaderColors = colors.copyOf()
            shaderBuildCount++
            invalidateCachedBitmap()
        }

        private fun ensureGradientBitmap(bounds: Rect, area: Rect, width: Int, height: Int): Bitmap {
            val currentAlpha = alpha
            val existing = cachedBitmap
            if (existing != null &&
                !existing.isRecycled &&
                cachedBoundsLeft == bounds.left &&
                cachedBoundsTop == bounds.top &&
                cachedBoundsWidth == width &&
                cachedBoundsHeight == height &&
                cachedAreaLeft == area.left &&
                cachedAreaTop == area.top &&
                cachedAreaRight == area.right &&
                cachedAreaBottom == area.bottom &&
                cachedAlpha == currentAlpha
            ) {
                return existing
            }
            val bitmap = if (existing != null && !existing.isRecycled && existing.width == width && existing.height == height) {
                existing.eraseColor(Color.TRANSPARENT)
                existing
            } else {
                existing?.recycle()
                createBitmap(width, height).also {
                    cachedBitmap = it
                    cachedBitmapCanvas = Canvas(it)
                }
            }
            val offscreen = cachedBitmapCanvas ?: Canvas(bitmap).also { cachedBitmapCanvas = it }
            val saveCount = offscreen.save()
            offscreen.translate(-bounds.left.toFloat(), -bounds.top.toFloat())
            super.draw(offscreen)
            offscreen.drawRect(bounds, gradientPaint)
            offscreen.restoreToCount(saveCount)
            cachedBoundsLeft = bounds.left
            cachedBoundsTop = bounds.top
            cachedBoundsWidth = width
            cachedBoundsHeight = height
            cachedAreaLeft = area.left
            cachedAreaTop = area.top
            cachedAreaRight = area.right
            cachedAreaBottom = area.bottom
            cachedAlpha = currentAlpha
            bitmapBuildCount++
            return bitmap
        }

        private fun invalidateCachedBitmap() {
            cachedBoundsWidth = -1
            cachedBoundsHeight = -1
        }

        private fun clearGradientCache() {
            cachedShader = null
            gradientPaint.shader = null
            cachedShaderLeft = Int.MIN_VALUE
            cachedShaderRight = Int.MIN_VALUE
            cachedShaderColors = null
            cachedBitmap?.recycle()
            cachedBitmap = null
            cachedBitmapCanvas = null
            invalidateCachedBitmap()
        }

        private fun IntArray?.contentEqualsNullable(other: IntArray?): Boolean =
            if (this == null || other == null) this === other else contentEquals(other)

        private companion object {
            const val MAX_CACHED_BITMAP_SIZE = 512
        }
    }

    fun cleanup() {
        cleanupGeneration.incrementAndGet()
        mainHandler.removeCallbacksAndMessages(null)
        backgroundExecutor = defaultBackgroundExecutor
        val views = synchronized(trackedViews) {
            trackedViews.keys.toList().also { trackedViews.clear() }
        }
        views.forEach {
            it.clearColorFilter()
            (it.drawable as? AppLogoDrawable)?.gradientColors = null
        }
        notificationIcons.clear()
        cachedLogos.clear()
        providerLogo = null
        lyricColors = intArrayOf(Color.WHITE)
        tintMode = RootConstants.DEFAULT_HOOK_ISLAND_APP_LOGO_TINT_MODE
        ownColors = intArrayOf(Color.WHITE)
        statusBarColorOf = IslandStatusBarColorMonitor::colorFor
    }
}
