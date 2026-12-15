/* Copyright 2026 juren233 */
@file:Suppress("PrivateApi")

package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.app.Notification
import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.os.Parcelable
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.root.reload.SystemUiHookLifetime
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger
import io.github.libxposed.api.XposedInterface.Chain
import io.github.libxposed.api.XposedInterface.Hooker
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Executable
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap

/**
 * SystemUI 通知监听 Hook：仅在全屏 Standby 活跃且通知提醒开启时提取通知并在 Standby 覆盖层展示。
 * 非全屏 Standby 态下入口在纳秒级快路径直接返回，零额外对象分配。
 */
internal object StandbyNotificationHooker {
    private const val TAG = "StandbyNotificationHooker"
    internal const val MIUI_NOTIFICATION_LISTENER_CLASS =
        "com.android.systemui.statusbar.notification.MiuiNotificationListener"
    internal const val NOTIFICATION_LISTENER_CLASS =
        "com.android.systemui.statusbar.NotificationListener"
    internal const val NOTIF_COLLECTION_CLASS =
        "com.android.systemui.statusbar.notification.collection.NotifCollection"
    private const val METHOD_ON_NOTIFICATION_POSTED = "onNotificationPosted"
    private const val METHOD_POST_NOTIFICATION = "postNotification"

    private val hookedClassLoaders = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<ClassLoader, Boolean>()),
    )

    fun hook(xposedModule: XposedModule, classLoader: ClassLoader) {
        if (!hookedClassLoaders.add(classLoader)) return
        val targetMethod = resolveOnNotificationPostedMethod(classLoader)
        if (targetMethod == null) {
            hookedClassLoaders.remove(classLoader)
            val probeSummary = listOf(
                MIUI_NOTIFICATION_LISTENER_CLASS,
                NOTIFICATION_LISTENER_CLASS,
                NOTIF_COLLECTION_CLASS,
            ).joinToString(",") { name ->
                val loaded = runCatching { classLoader.loadClass(name) }.isSuccess
                "${name.substringAfterLast('.')}=$loaded"
            }
            HookLogger.w(TAG, "跳过 Standby 通知提醒 Hook: reason=target_not_found, probe=[$probeSummary]")
            return
        }
        runCatching {
            xposedModule.deoptimize(targetMethod)
            xposedModule.hook(targetMethod).intercept(NotificationPostedHook())
            val sig = targetMethod.parameterTypes.joinToString(",") { it.simpleName }
            HookLogger.i(
                TAG,
                "Standby 通知提醒 Hook 已初始化: target=${targetMethod.declaringClass.name}.${targetMethod.name}($sig)",
            )
        }.onFailure { failure ->
            hookedClassLoaders.remove(classLoader)
            HookLogger.e(TAG, "安装 Standby 通知提醒 Hook 失败", failure)
        }
    }

    fun releaseAll() {
        hookedClassLoaders.clear()
    }

    fun isTargetMethod(executable: Executable): Boolean {
        val method = executable as? Method ?: return false
        val owner = method.declaringClass.name
        val params = method.parameterTypes
        if (params.size != 2) return false
        if (method.name == METHOD_ON_NOTIFICATION_POSTED &&
            (owner == MIUI_NOTIFICATION_LISTENER_CLASS ||
                owner == NOTIFICATION_LISTENER_CLASS ||
                owner == NOTIF_COLLECTION_CLASS)
        ) {
            return params[0] == StatusBarNotification::class.java &&
                params[1] == NotificationListenerService.RankingMap::class.java
        }
        if (owner == NOTIF_COLLECTION_CLASS && method.name == METHOD_POST_NOTIFICATION) {
            return params[0] == NotificationListenerService.Ranking::class.java &&
                params[1] == StatusBarNotification::class.java
        }
        return false
    }

    fun hookerFor(executable: Executable): Hooker? =
        if (isTargetMethod(executable)) NotificationPostedHook() else null

    /**
     * HyperOS OS4 上 R8 会将 `NotificationListener` 垂直合并入 `MiuiNotificationListener`，
     * 同时 `NotifCollection` 自身仅声明 `postNotification(Ranking, StatusBarNotification)`（`onNotificationPosted` 在匿名内部类）。
     * 因此优先 Hook 覆盖框架公共 API、永不被 R8 重命名的 `MiuiNotificationListener#onNotificationPosted`，
     * 再依次回退 AOSP `NotificationListener` 与 `NotifCollection`。
     */
    internal fun resolveOnNotificationPostedMethod(classLoader: ClassLoader): Method? {
        return findMethod(
            classLoader,
            MIUI_NOTIFICATION_LISTENER_CLASS,
            METHOD_ON_NOTIFICATION_POSTED,
            StatusBarNotification::class.java,
            NotificationListenerService.RankingMap::class.java,
        ) ?: findMethod(
            classLoader,
            NOTIFICATION_LISTENER_CLASS,
            METHOD_ON_NOTIFICATION_POSTED,
            StatusBarNotification::class.java,
            NotificationListenerService.RankingMap::class.java,
        ) ?: findMethod(
            classLoader,
            NOTIF_COLLECTION_CLASS,
            METHOD_ON_NOTIFICATION_POSTED,
            StatusBarNotification::class.java,
            NotificationListenerService.RankingMap::class.java,
        ) ?: findMethod(
            classLoader,
            NOTIF_COLLECTION_CLASS,
            METHOD_POST_NOTIFICATION,
            NotificationListenerService.Ranking::class.java,
            StatusBarNotification::class.java,
        )
    }

    private fun findMethod(
        classLoader: ClassLoader,
        className: String,
        methodName: String,
        vararg paramTypes: Class<*>,
    ): Method? {
        val clazz = runCatching { classLoader.loadClass(className) }.getOrNull() ?: return null
        return runCatching {
            clazz.getDeclaredMethod(methodName, *paramTypes).apply { isAccessible = true }
        }.getOrNull()
    }

    internal data class ExtractedNotification(
        val candidate: StandbyNotificationCandidate,
        val avatarIcon: Icon?,
        val largeIcon: Icon?,
        val smallIcon: Icon?,
    )

    internal fun extractNotification(
        sbn: StatusBarNotification,
        rankingMap: NotificationListenerService.RankingMap? = null,
        ranking: NotificationListenerService.Ranking? = null,
        appNameResolver: (String) -> String,
    ): ExtractedNotification? {
        val notification = sbn.notification ?: return null
        val packageName = sbn.packageName?.trim().orEmpty()
        if (packageName.isEmpty()) return null
        val extras = notification.extras
        val flags = notification.flags

        var importance = StandbyNotificationPolicy.IMPORTANCE_DEFAULT
        var isAmbient = false
        var matchesInterruptionFilter = true
        val key = sbn.key.orEmpty()
        if (ranking != null) {
            importance = ranking.importance
            isAmbient = ranking.isAmbient
            matchesInterruptionFilter = ranking.matchesInterruptionFilter()
        } else if (rankingMap != null && key.isNotEmpty()) {
            val resolved = NotificationListenerService.Ranking()
            if (rankingMap.getRanking(key, resolved)) {
                importance = resolved.importance
                isAmbient = resolved.isAmbient
                matchesInterruptionFilter = resolved.matchesInterruptionFilter()
            }
        }

        val template = extras?.getString(Notification.EXTRA_TEMPLATE)
        val isMessagingStyle = template == Notification.MessagingStyle::class.java.name
        var messagingSenderName = ""
        var messagingText = ""
        var avatarIcon: Icon? = null
        if (isMessagingStyle) {
            val rawMessages = runCatching {
                extras.getParcelableArray(Notification.EXTRA_MESSAGES, Parcelable::class.java)
            }.getOrNull()
            val lastMessage = rawMessages?.let {
                runCatching { Notification.MessagingStyle.Message.getMessagesFromBundleArray(it) }
                    .getOrNull()
                    ?.lastOrNull()
            }
            val senderPerson = lastMessage?.senderPerson
            avatarIcon = senderPerson?.icon
            messagingSenderName = senderPerson?.name?.toString()?.trim().orEmpty()
            messagingText = lastMessage?.text?.toString()?.trim().orEmpty()
        }

        val largeIcon = notification.getLargeIcon()
        val extraTitle = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val extraConversationTitle =
            extras?.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim().orEmpty()
        val title = extraTitle
            .ifEmpty { extraConversationTitle }
            .ifEmpty { messagingSenderName }

        val extraBigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val extraText = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val text = extraBigText
            .ifEmpty { extraText }
            .ifEmpty { messagingText }

        val appName = appNameResolver(packageName).trim().ifEmpty { packageName }
        val candidate = StandbyNotificationCandidate(
            key = key,
            packageName = packageName,
            appName = appName,
            title = title,
            text = text,
            isMessagingStyle = isMessagingStyle,
            hasAvatarIcon = avatarIcon != null || largeIcon != null,
            hasMediaSession = extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true,
            isOngoing = (flags and Notification.FLAG_ONGOING_EVENT) != 0,
            isForegroundService = (flags and Notification.FLAG_FOREGROUND_SERVICE) != 0,
            isGroupSummary = (flags and Notification.FLAG_GROUP_SUMMARY) != 0,
            isOnlyAlertOnce = (flags and Notification.FLAG_ONLY_ALERT_ONCE) != 0,
            importance = importance,
            isAmbient = isAmbient,
            matchesInterruptionFilter = matchesInterruptionFilter,
            postTimeMs = sbn.postTime,
        )
        return ExtractedNotification(
            candidate = candidate,
            avatarIcon = avatarIcon,
            largeIcon = largeIcon,
            smallIcon = notification.smallIcon,
        )
    }

    internal fun resolveAppName(context: Context, packageName: String): String =
        runCatching {
            val pm = context.packageManager
            val appInfo = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(appInfo).toString()
        }.getOrDefault(packageName)

    internal fun resolveAppIcon(context: Context, packageName: String, fallbackSmallIcon: Icon?): Drawable? =
        runCatching { context.packageManager.getApplicationIcon(packageName) }.getOrNull()
            ?: runCatching { fallbackSmallIcon?.loadDrawable(context) }.getOrNull()

    internal fun resolveAvatarDrawable(context: Context, extracted: ExtractedNotification): Drawable? =
        runCatching { extracted.avatarIcon?.loadDrawable(context) }.getOrNull()
            ?: runCatching { extracted.largeIcon?.loadDrawable(context) }.getOrNull()

    private class NotificationPostedHook : Hooker {
        override fun intercept(chain: Chain): Any? {
            if (SystemUiHookLifetime.retired || !NotificationMediaAodLyricHooker.isStandbyNotificationReady()) {
                return chain.proceed()
            }
            val result = chain.proceed()
            val arg0 = chain.args.getOrNull(0)
            val arg1 = chain.args.getOrNull(1)
            val sbn: StatusBarNotification
            val rankingMap: NotificationListenerService.RankingMap?
            val ranking: NotificationListenerService.Ranking?
            when {
                arg0 is StatusBarNotification -> {
                    sbn = arg0
                    rankingMap = arg1 as? NotificationListenerService.RankingMap
                    ranking = null
                }
                arg1 is StatusBarNotification -> {
                    sbn = arg1
                    rankingMap = null
                    ranking = arg0 as? NotificationListenerService.Ranking
                }
                else -> return result
            }
            val pkg = sbn.packageName?.trim().orEmpty()
            val prefs = NotificationMediaAodLyricHooker.prefs
            val whitelist = prefs.readStandbyNotificationWhitelist()
            if (!StandbyNotificationPolicy.isPackageWhitelisted(pkg, whitelist)) {
                return result
            }
            NotificationMediaAodLyricHooker.dispatchStandbyNotification(
                sbn = sbn,
                rankingMap = rankingMap,
                ranking = ranking,
            )
            if (BuildConfig.DEBUG) {
                HookLogger.d(TAG, "捕获 Standby 白名单通知: pkg=$pkg, key=${sbn.key}")
            }
            return result
        }
    }
}
