/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * 后台按用户选的频率检查模块更新；打开 App 时到点也补一次（国产 ROM 常推迟后台任务）。
 */
object ModuleUpdateScheduler {
    private const val PERIODIC_WORK_NAME = "module_auto_update_periodic"
    private const val APP_OPEN_WORK_NAME = "module_auto_update_app_open"
    private const val BACKOFF_MINUTES = 30L

    /** 打开 App、改了通道或频率时调用。 */
    fun refresh(context: Context) {
        val prefs = ModuleUpdatePrefs(context)
        val workManager = WorkManager.getInstance(context)
        if (prefs.channel == ModuleUpdateChannel.OFF) {
            workManager.cancelUniqueWork(PERIODIC_WORK_NAME)
            workManager.cancelUniqueWork(APP_OPEN_WORK_NAME)
            return
        }
        val hours = prefs.intervalHours.toLong()
        val periodic = PeriodicWorkRequestBuilder<ModuleUpdateWorker>(hours, TimeUnit.HOURS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .setRequiresBatteryNotLow(true)
                    .build(),
            )
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_MINUTES, TimeUnit.MINUTES)
            .build()
        workManager.enqueueUniquePeriodicWork(PERIODIC_WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, periodic)
        if (prefs.shouldCheckNow()) {
            val oneTime = OneTimeWorkRequestBuilder<ModuleUpdateWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            workManager.enqueueUniqueWork(APP_OPEN_WORK_NAME, ExistingWorkPolicy.KEEP, oneTime)
        }
    }
}

/**
 * 到点检查：和关于页点版本号走同一个更新流程；开始下载后显示进度通知并转成前台服务，
 * 点通知回到 App 显示同一个进度弹窗。
 */
class ModuleUpdateWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val notifier = ModuleUpdateProgressNotifier(applicationContext) { id, notification ->
            setForegroundAsync(ModuleUpdateRunWorker.foregroundInfo(id, notification))
        }
        val outcome = ModuleUpdateSession.execute(applicationContext, 0L, ModuleUpdater.Request.Auto, notifier)
        ModuleUpdateLog.info("后台模块更新检查结束: $outcome")
        return Result.success()
    }
}
