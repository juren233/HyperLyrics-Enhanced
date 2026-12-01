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
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.provider.auto.ProviderAutoUpdateScheduler
import com.juren233.hyperlyricsenhanced.ui.MainActivity
import com.juren233.hyperlyricsenhanced.ui.page.main.OneTapRefreshRequest

/**
 * 模块包被替换后（MY_PACKAGE_REPLACED，新版本进程里）的收尾：
 * - 不论是自动更新还是手动装的，都强制检查一次插件更新，不受插件自动更新开关影响；
 * - 是这里发起的更新，就发「模块已更新」通知，点按打开一键刷新，默认勾选系统界面和所有 App。
 */
object ModuleUpdateCompletion {
    private const val CHANNEL_ID = "module_auto_update"
    private const val NOTIFICATION_ID = 0x4D55

    fun onPackageReplaced(context: Context) {
        ProviderAutoUpdateScheduler.checkAfterModuleUpdate(context)
        val prefs = ModuleUpdatePrefs(context)
        val pending = prefs.pendingVersionCode
        if (pending == 0L) return
        prefs.pendingVersionCode = 0L
        context.cacheDir.resolve("module-update").deleteRecursively()
        if (pending == BuildConfig.VERSION_CODE.toLong()) {
            ModuleUpdateLog.info("模块已更新到 ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
            notifyUpdated(context)
        }
    }

    private fun notifyUpdated(context: Context) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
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
        // 空数组：一键刷新面板用默认勾选（系统界面 + 所有 App）。
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra(OneTapRefreshRequest.EXTRA_PACKAGES, emptyArray<String>())
        val contentIntent = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.lyrictile)
            .setContentTitle(context.getString(R.string.module_update_notification_title))
            .setContentText(context.getString(R.string.module_update_notification_text))
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
        } catch (e: SecurityException) {
            ModuleUpdateLog.warn("模块更新通知发送失败", e)
        }
    }
}
