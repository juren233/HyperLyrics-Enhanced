/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.ui.MainActivity

/**
 * 「模块更新」通知渠道，以及首次开启自动更新时的「自动更新已开启」通知。
 * 这条通知只在第一次从「不开启」切到任一通道时发一次；之后换通道、关了再开都不再发。
 */
internal object ModuleUpdateNotifications {
    const val CHANNEL_ID = "module_auto_update"
    private const val ENABLED_NOTIFICATION_ID = 0x4D56

    enum class EnabledNotice {
        /** 不需要发（不是首次开启，或已经发过）。 */
        NONE,

        /** 已发出。 */
        POSTED,

        /** 该发，但还没有通知权限：由设置页去申请，结果交给 [onNotificationPermissionResult]。 */
        REQUEST_PERMISSION,
    }

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.channel_name_module_update),
                    NotificationManager.IMPORTANCE_DEFAULT,
                ),
            )
        }
    }

    /** 设置页改了「模块自动更新」通道后调用。 */
    fun onChannelChanged(
        context: Context,
        prefs: ModuleUpdatePrefs,
        previous: ModuleUpdateChannel,
        target: ModuleUpdateChannel,
    ): EnabledNotice {
        if (previous != ModuleUpdateChannel.OFF || target == ModuleUpdateChannel.OFF) return EnabledNotice.NONE
        if (prefs.enabledNoticeShown) return EnabledNotice.NONE
        if (!hasPermission(context)) return EnabledNotice.REQUEST_PERMISSION
        return if (postEnabled(context, prefs)) EnabledNotice.POSTED else EnabledNotice.NONE
    }

    /** 申请通知权限的结果：给了就补发；没给就不发，记一条日志。 */
    fun onNotificationPermissionResult(context: Context, prefs: ModuleUpdatePrefs, granted: Boolean) {
        if (prefs.enabledNoticeShown) return
        if (granted && hasPermission(context)) {
            postEnabled(context, prefs)
        } else {
            ModuleUpdateLog.warn("没有通知权限，不发「自动更新已开启」通知")
        }
    }

    private fun postEnabled(context: Context, prefs: ModuleUpdatePrefs): Boolean {
        ensureChannel(context)
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val contentIntent = PendingIntent.getActivity(
            context,
            ENABLED_NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.lyrictile)
            .setContentTitle(context.getString(R.string.module_update_enabled_notification_title))
            .setContentText(context.getString(R.string.module_update_enabled_notification_text))
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .build()
        return try {
            NotificationManagerCompat.from(context).notify(ENABLED_NOTIFICATION_ID, notification)
            prefs.enabledNoticeShown = true
            ModuleUpdateLog.info("已发「自动更新已开启」通知")
            true
        } catch (e: SecurityException) {
            ModuleUpdateLog.warn("「自动更新已开启」通知发送失败", e)
            false
        }
    }
}
