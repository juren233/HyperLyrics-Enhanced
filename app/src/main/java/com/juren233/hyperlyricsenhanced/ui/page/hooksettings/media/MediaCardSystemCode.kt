package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.media

import android.content.Context
import android.graphics.drawable.Drawable
import androidx.compose.runtime.staticCompositionLocalOf
import com.juren233.hyperlyricsenhanced.common.coroutines.ModuleDispatchers
import com.juren233.hyperlyricsenhanced.root.mediacard.SystemMainColorApi
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.background.NotificationMediaBackgroundRenderer
import com.juren233.hyperlyricsenhanced.utils.LogManager
import kotlin.coroutines.CoroutineContext
import org.lsposed.hiddenapibypass.HiddenApiBypass

/**
 * 媒体卡片预览借用的系统界面代码，和模块注入系统界面时调用的是同一份：
 * - [renderer]：五种自定义背景的渲染器，Monet 配色走系统界面的 com.android.systemui.monet.ColorScheme；
 * - [mainColor]：「动态流光」取主色，走系统界面的 DrawableUtils.drawable2Bitmap + MiPalette.getMainColorHCT。
 * 某一项在这台手机上拿不到时为 null，预览退回系统默认底色或封面占比最高的颜色，并在应用日志里记一条。
 */
internal class MediaCardSystemCode(
    val renderer: NotificationMediaBackgroundRenderer?,
    val mainColor: ((Drawable) -> Int)?,
    /** 渲染背景用的线程；预览默认放到后台，截图测试传空上下文在主线程里同步画完。 */
    val renderContext: CoroutineContext = ModuleDispatchers.Default,
)

/** 截图测试用来换掉系统界面代码；为 null 时预览自己从手机上的系统界面加载。 */
internal val LocalMediaCardSystemCode = staticCompositionLocalOf<MediaCardSystemCode?> { null }

/** 系统界面 ColorScheme 用到的 WallpaperColors 隐藏方法所在类，给隐藏 API 豁免用的签名前缀。 */
internal const val WALLPAPER_COLORS_HIDDEN_API = "Landroid/app/WallpaperColors;"

internal object MediaCardSystemCodeLoader {
    private const val SYSTEM_UI_PACKAGE = "com.android.systemui"

    @Volatile
    private var cached: MediaCardSystemCode? = null

    /** 第一次调用会加载系统界面的代码，比较慢，放在后台线程里调。 */
    fun get(context: Context): MediaCardSystemCode {
        cached?.let { return it }
        return synchronized(this) {
            cached ?: load(context.applicationContext).also { cached = it }
        }
    }

    private fun load(context: Context): MediaCardSystemCode {
        val classLoader = runCatching {
            context.createPackageContext(
                SYSTEM_UI_PACKAGE,
                Context.CONTEXT_INCLUDE_CODE or Context.CONTEXT_IGNORE_SECURITY,
            ).classLoader
        }.onFailure { warn("加载系统界面代码失败，预览不画自定义背景", it) }.getOrNull()
            ?: return MediaCardSystemCode(renderer = null, mainColor = null)
        return create(classLoader) { signaturePrefix ->
            HiddenApiBypass.addHiddenApiExemptions(signaturePrefix)
        }
    }

    /**
     * 用系统界面的类加载器搭出预览要用的两份代码。
     *
     * 系统界面的 ColorScheme 取种子色时调用 WallpaperColors.getAllColors()（还会用到 getMainColors()），
     * 两个都是隐藏 API：在系统界面进程里放行，在本 App 进程里调用会抛 NoSuchMethodError。
     * 所以先给 WallpaperColors 加隐藏 API 豁免，再创建渲染器。
     */
    internal fun create(
        classLoader: ClassLoader,
        exemptHiddenApi: (signaturePrefix: String) -> Boolean,
    ): MediaCardSystemCode {
        val exempted = runCatching { exemptHiddenApi(WALLPAPER_COLORS_HIDDEN_API) }
            .onFailure { warn("给 WallpaperColors 加隐藏 API 豁免失败，系统 Monet 配色可能不可用", it) }
            .getOrDefault(false)
        if (!exempted) {
            MediaCardPreviewLog.warn("WallpaperColors 隐藏 API 豁免未生效，系统 Monet 配色可能不可用", null)
        }
        val renderer = runCatching {
            NotificationMediaBackgroundRenderer(classLoader) { error ->
                MediaCardPreviewLog.warnOnce(
                    "monet",
                    "系统界面的 Monet 配色算不出来，预览不画自定义背景",
                    error,
                )
            }
        }.onFailure { warn("系统界面的 Monet 配色不可用，预览不画自定义背景", it) }.getOrNull()
        val mainColor = runCatching { SystemMainColorApi.create(classLoader) }
            .onFailure { warn("系统界面的 MiPalette 取主色不可用，动态流光预览改用封面占比最高的颜色", it) }
            .getOrNull()
        return MediaCardSystemCode(renderer, mainColor?.let { api -> { drawable: Drawable -> api.mainColor(drawable) } })
    }

    private fun warn(message: String, error: Throwable) = MediaCardPreviewLog.warn(message, error)
}

/** 预览的诊断日志，出现在「日志 → 应用日志」里，标签 MediaCardPreview。 */
internal object MediaCardPreviewLog {
    private const val TAG = "MediaCardPreview"

    private val warnedKeys = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun warn(message: String, error: Throwable?) {
        runCatching { LogManager.w(TAG, message, error) }
    }

    /** 同一个 [key] 只记第一次，免得每次重画都刷一条。 */
    fun warnOnce(key: String, message: String, error: Throwable?) {
        if (warnedKeys.add(key)) warn(message, error)
    }
}
