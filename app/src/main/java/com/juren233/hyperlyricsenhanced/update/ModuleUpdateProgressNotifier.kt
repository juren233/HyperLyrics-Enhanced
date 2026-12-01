/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.ui.MainActivity

/**
 * 模块更新的进度通知（「模块更新」渠道）：开始下载后显示进度条，点它回到 App 显示进度弹窗；
 * 结束时收起，在后台失败了另发一条失败通知。
 *
 * [promote] 把这条通知交给后台任务做前台服务通知，进程在后台也不会被冻结；第一次有进度时调用一次。
 */
class ModuleUpdateProgressNotifier(
    context: Context,
    private val promote: ((id: Int, notification: Notification) -> Unit)? = null,
) {
    private val context = context.applicationContext ?: context
    private var shown = false
    private var lastStage: ModuleUpdateProgress.Stage? = null
    private var lastPercent = -1

    /** 检查阶段（还没有进度）也要占住前台时用：先显示「正在检查更新」。 */
    fun onStarted(request: ModuleUpdater.Request) {
        post(request, null)
    }

    fun onProgress(request: ModuleUpdater.Request, progress: ModuleUpdateProgress) {
        // 同一阶段只在百分比变了时刷新，免得每收到 64 KB 就发一次通知。
        val percent = ModuleUpdateProgressText.fraction(progress)?.let { (it * 100).toInt() } ?: -1
        if (shown && progress.stage == lastStage && percent == lastPercent) return
        lastStage = progress.stage
        lastPercent = percent
        post(request, progress)
    }

    /** 更新结束：收起进度通知；进度弹窗没显示（在后台）时失败了另发一条失败通知。 */
    fun onFinished(outcome: ModuleUpdater.Outcome, dialogVisible: Boolean) {
        val hadProgress = shown
        cancel()
        if (!hadProgress || dialogVisible) return
        val text = when (outcome) {
            is ModuleUpdater.Outcome.Failed -> outcome.reason
            is ModuleUpdater.Outcome.InstallFailed -> context.getString(R.string.module_update_install_failed)
            ModuleUpdater.Outcome.NoRoot -> context.getString(R.string.module_update_no_root_title)
            else -> return
        }
        val notification = NotificationCompat.Builder(context, ModuleUpdateNotifications.CHANNEL_ID)
            .setSmallIcon(R.drawable.lyrictile)
            .setContentTitle(context.getString(R.string.module_update_failed_notification_title))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp(FAILED_ID, null))
            .setAutoCancel(true)
            .build()
        notify(FAILED_ID, notification)
    }

    fun cancel() {
        shown = false
        lastStage = null
        lastPercent = -1
        runCatching { NotificationManagerCompat.from(context).cancel(PROGRESS_ID) }
    }

    /** 前台服务需要的通知，[progress] 为空时显示「正在检查更新」。 */
    fun build(request: ModuleUpdater.Request, progress: ModuleUpdateProgress?): Notification {
        ModuleUpdateNotifications.ensureChannel(context)
        val resources = context.resources
        val fraction = ModuleUpdateProgressText.fraction(progress)
        val builder = NotificationCompat.Builder(context, ModuleUpdateNotifications.CHANNEL_ID)
            .setSmallIcon(R.drawable.lyrictile)
            .setContentTitle(ModuleUpdateProgressText.notificationTitle(resources, request))
            .setContentText(ModuleUpdateProgressText.stage(resources, progress))
            .setContentIntent(openApp(PROGRESS_ID, ModuleUpdateSession.ACTION_SHOW_PROGRESS))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (fraction != null && progress != null) {
            // 进度按 KB 算，几十 MB 的包也放得进 Int。
            builder.setProgress((progress.total / 1024).toInt(), (progress.downloaded / 1024).toInt(), false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    private fun post(request: ModuleUpdater.Request, progress: ModuleUpdateProgress?) {
        val notification = build(request, progress)
        if (!shown && promote != null) {
            runCatching { promote?.invoke(PROGRESS_ID, notification) }
                .onFailure { ModuleUpdateLog.warn("更新进度转前台失败，改发普通通知", it) }
        }
        shown = true
        notify(PROGRESS_ID, notification)
    }

    private fun notify(id: Int, notification: Notification) {
        if (!ModuleUpdateNotifications.hasPermission(context)) return
        try {
            NotificationManagerCompat.from(context).notify(id, notification)
        } catch (e: SecurityException) {
            ModuleUpdateLog.warn("模块更新通知发送失败", e)
        }
    }

    private fun openApp(requestCode: Int, action: String?): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .setAction(action ?: Intent.ACTION_MAIN)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    companion object {
        const val PROGRESS_ID = 0x4D57
        const val FAILED_ID = 0x4D58

        /** App 打开时没有更新在跑：收起上次进程被杀时留下的进度通知。 */
        fun clearStale(context: Context) {
            if (ModuleUpdateSession.running.value == null) {
                runCatching { NotificationManagerCompat.from(context).cancel(PROGRESS_ID) }
            }
        }
    }
}
