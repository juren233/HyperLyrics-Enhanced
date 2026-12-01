/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

import android.app.Notification
import android.content.Context
import android.content.pm.ServiceInfo
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters

/**
 * 用户点出来的那次模块更新（关于页点版本号、设置页立即切换）在这里跑：
 * 不跟着页面走，开始后转成前台服务并显示进度通知，App 切到后台也不会被冻结、下不动。
 */
class ModuleUpdateRunWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val request = decode(inputData)
        if (request == null) {
            ModuleUpdateLog.warn("模块更新任务参数不完整：$inputData")
            return Result.success()
        }
        val id = inputData.getLong(KEY_ID, 0L)
        val notifier = ModuleUpdateProgressNotifier(applicationContext, promote = ::promote)
        ModuleUpdateSession.execute(applicationContext, id, request, notifier)
        return Result.success()
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val request = decode(inputData) ?: ModuleUpdater.Request.Auto
        return foregroundInfo(
            ModuleUpdateProgressNotifier.PROGRESS_ID,
            ModuleUpdateProgressNotifier(applicationContext).build(request, null),
        )
    }

    private fun promote(id: Int, notification: Notification) {
        setForegroundAsync(foregroundInfo(id, notification))
    }

    companion object {
        private const val WORK_NAME = "module_update_run"
        private const val KEY_ID = "id"
        private const val KEY_KIND = "kind"
        private const val KEY_VARIANT = "variant"
        private const val KEY_CHANNEL = "channel"
        private const val KIND_AUTO = "auto"
        private const val KIND_SWITCH_VARIANT = "switch_variant"
        private const val KIND_SWITCH_CHANNEL = "switch_channel"

        fun enqueue(context: Context, id: Long, request: ModuleUpdater.Request) {
            val work = OneTimeWorkRequestBuilder<ModuleUpdateRunWorker>()
                .setInputData(encode(id, request))
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, work)
            ModuleUpdateLog.info("模块更新已交给后台任务: $request")
        }

        internal fun encode(id: Long, request: ModuleUpdater.Request): Data {
            val builder = Data.Builder().putLong(KEY_ID, id)
            when (request) {
                ModuleUpdater.Request.Auto -> builder.putString(KEY_KIND, KIND_AUTO)
                is ModuleUpdater.Request.SwitchVariant -> builder
                    .putString(KEY_KIND, KIND_SWITCH_VARIANT)
                    .putString(KEY_VARIANT, request.variant.key)
                is ModuleUpdater.Request.SwitchChannel -> builder
                    .putString(KEY_KIND, KIND_SWITCH_CHANNEL)
                    .putString(KEY_VARIANT, request.variant.key)
                    .putInt(KEY_CHANNEL, request.channel.prefValue)
            }
            return builder.build()
        }

        internal fun decode(data: Data): ModuleUpdater.Request? {
            val variant = ModuleBuildVariant.entries.firstOrNull { it.key == data.getString(KEY_VARIANT) }
            return when (data.getString(KEY_KIND)) {
                KIND_AUTO -> ModuleUpdater.Request.Auto
                KIND_SWITCH_VARIANT -> variant?.let { ModuleUpdater.Request.SwitchVariant(it) }
                KIND_SWITCH_CHANNEL -> variant?.let {
                    ModuleUpdater.Request.SwitchChannel(ModuleUpdateChannel.fromPref(data.getInt(KEY_CHANNEL, 0)), it)
                }
                else -> null
            }
        }

        internal fun foregroundInfo(id: Int, notification: Notification): ForegroundInfo =
            ForegroundInfo(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }
}
