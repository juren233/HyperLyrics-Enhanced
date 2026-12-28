/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.island

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.UserHandle
import android.service.notification.StatusBarNotification
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger

/**
 * 为使用非 Activity PendingIntent（如汽水音乐的 `startService`）的媒体超级岛提供小窗启动兜底。
 *
 * 仅作用于不携带 `miui.sbn`、且原有 `miui.pending.intent` 非 Activity 的媒体岛，
 * 合成指向目标包主启动 Activity 的 PendingIntent，供 HyperOS 原生小窗判定与启动链路使用；
 * 不改写原有媒体通知，也不影响普通点击跳转行为。
 */
internal object MediaFreeformPendingIntentFallback {
    private const val TAG = "MediaFreeformFallback"

    const val KEY_PACKAGE_NAME = "miui.pkg.name"
    const val KEY_USER_ID = "miui.user.id"
    const val KEY_SBN = "miui.sbn"
    const val KEY_PENDING_INTENT = "miui.pending.intent"

    internal data class Target(
        val packageName: String,
        val userId: Int,
    )

    internal fun resolveTarget(
        hasSbn: Boolean,
        packageName: String?,
        userId: Int,
        existingPendingIntentPresent: Boolean,
        existingPendingIntentIsActivity: Boolean,
    ): Target? {
        if (hasSbn) return null
        val pkg = packageName?.takeIf { it.isNotBlank() } ?: return null
        // 必须存在原 PendingIntent（区分真正媒体岛与无点击意图的系统岛），且原意图不是 Activity。
        if (!existingPendingIntentPresent || existingPendingIntentIsActivity) return null
        return Target(pkg, userId.coerceAtLeast(0))
    }

    internal fun requestCodeFor(packageName: String, userId: Int): Int =
        "hle_media_freeform|$userId|$packageName".hashCode()

    internal fun hasSbn(bundle: Bundle): Boolean =
        runCatching { bundle.getParcelable(KEY_SBN, StatusBarNotification::class.java) }.getOrNull() != null

    internal fun readPendingIntent(bundle: Bundle): PendingIntent? =
        runCatching { bundle.getParcelable(KEY_PENDING_INTENT, PendingIntent::class.java) }.getOrNull()

    internal fun resolveTargetFromBundles(
        intentBundle: Bundle,
        metadataBundle: Bundle? = null,
    ): Target? {
        val hasSbn = hasSbn(intentBundle) || (metadataBundle != null && hasSbn(metadataBundle))
        val existing = readPendingIntent(intentBundle)
        val pkg = intentBundle.getString(KEY_PACKAGE_NAME) ?: metadataBundle?.getString(KEY_PACKAGE_NAME)
        val userId = when {
            metadataBundle != null && metadataBundle.containsKey(KEY_USER_ID) ->
                metadataBundle.getInt(KEY_USER_ID, 0)
            else -> intentBundle.getInt(KEY_USER_ID, 0)
        }
        return resolveTarget(
            hasSbn = hasSbn,
            packageName = pkg,
            userId = userId,
            existingPendingIntentPresent = existing != null,
            existingPendingIntentIsActivity = existing?.isActivity == true,
        )
    }

    internal fun createPatchedFreeformBundle(
        context: Context,
        source: Bundle?,
    ): Bundle? {
        if (source == null) return null
        val target = resolveTargetFromBundles(source) ?: return null
        val fallback = buildLauncherPendingIntent(context, target.packageName, target.userId) ?: return null
        return Bundle(source).apply {
            putParcelable(KEY_PENDING_INTENT, fallback)
        }
    }

    internal fun buildLauncherPendingIntent(
        context: Context,
        packageName: String,
        userId: Int,
    ): PendingIntent? {
        val launchIntent = runCatching {
            context.packageManager?.getLaunchIntentForPackage(packageName)
        }.onFailure { e ->
            HookLogger.w(TAG, "解析启动 Activity 失败: pkg=$packageName, err=${e.javaClass.simpleName}")
        }.getOrNull() ?: return null
        if (launchIntent.component == null) return null
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        val requestCode = requestCodeFor(packageName, userId)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val pendingIntent = createActivityPendingIntent(context, requestCode, launchIntent, flags, userId)
        return pendingIntent?.takeIf { it.isActivity }
    }

    private fun createActivityPendingIntent(
        context: Context,
        requestCode: Int,
        intent: Intent,
        flags: Int,
        userId: Int,
    ): PendingIntent? {
        if (userId > 0) {
            val asUser = runCatching {
                val userHandle = UserHandle::class.java
                    .getMethod("of", Int::class.javaPrimitiveType)
                    .invoke(null, userId) as? UserHandle ?: return@runCatching null
                val method = PendingIntent::class.java.getMethod(
                    "getActivityAsUser",
                    Context::class.java,
                    Int::class.javaPrimitiveType,
                    Intent::class.java,
                    Int::class.javaPrimitiveType,
                    Bundle::class.java,
                    UserHandle::class.java,
                )
                method.invoke(null, context, requestCode, intent, flags, null, userHandle) as? PendingIntent
            }.onFailure { e ->
                HookLogger.w(TAG, "跨用户 PendingIntent 创建失败，回退默认用户: userId=$userId, err=${e.javaClass.simpleName}")
            }.getOrNull()
            if (asUser != null) return asUser
        }
        return runCatching {
            PendingIntent.getActivity(context, requestCode, intent, flags)
        }.onFailure { e ->
            HookLogger.w(TAG, "创建小窗兜底 PendingIntent 失败: err=${e.javaClass.simpleName}")
        }.getOrNull()
    }
}
