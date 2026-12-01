/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

import android.content.res.Resources
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.utils.UpdateData

/** 更新进度弹窗和进度通知共用的标题、阶段文案和进度。 */
internal object ModuleUpdateProgressText {

    /** 弹窗标题：点版本号是「检查更新」，切换是对应那一行的文案。 */
    fun dialogTitle(resources: Resources, request: ModuleUpdater.Request): String = when (request) {
        ModuleUpdater.Request.Auto -> resources.getString(R.string.module_update_check_title)
        is ModuleUpdater.Request.SwitchVariant -> resources.getString(
            if (request.variant == ModuleBuildVariant.RELEASE) R.string.module_update_switch_to_release else R.string.module_update_switch_to_debug,
        )
        is ModuleUpdater.Request.SwitchChannel -> resources.getString(switchToChannelRes(request.channel))
    }

    /** 通知标题：自动更新写明正在更新到哪一版，切换和弹窗一样。 */
    fun notificationTitle(resources: Resources, request: ModuleUpdater.Request): String {
        val updating = UpdateData.updating.value
        return if (request == ModuleUpdater.Request.Auto && updating != null) {
            resources.getString(R.string.module_update_updating_version, updating.displayVersion)
        } else {
            dialogTitle(resources, request)
        }
    }

    /** [progress] 为空时还在检查。 */
    fun stage(resources: Resources, progress: ModuleUpdateProgress?): String = when (progress?.stage) {
        null -> resources.getString(R.string.module_update_progress_checking)
        ModuleUpdateProgress.Stage.DOWNLOAD_PATCH, ModuleUpdateProgress.Stage.DOWNLOAD_FULL ->
            resources.getString(
                R.string.module_update_progress_downloading,
                progress.downloaded / 1_048_576f,
                progress.total / 1_048_576f,
            )
        ModuleUpdateProgress.Stage.APPLY_PATCH -> resources.getString(R.string.module_update_progress_patching)
        ModuleUpdateProgress.Stage.VERIFY -> resources.getString(R.string.module_update_progress_installing)
    }

    /** 下载阶段的进度；检查、合成、安装时为空（不定进度）。 */
    fun fraction(progress: ModuleUpdateProgress?): Float? = progress
        ?.takeIf { it.total > 0 && it.stage != ModuleUpdateProgress.Stage.VERIFY && it.stage != ModuleUpdateProgress.Stage.APPLY_PATCH }
        ?.let { (it.downloaded.toFloat() / it.total).coerceIn(0f, 1f) }

    fun switchToChannelRes(channel: ModuleUpdateChannel): Int = when (channel) {
        ModuleUpdateChannel.BETA -> R.string.module_update_switch_to_beta_channel
        ModuleUpdateChannel.CANARY -> R.string.module_update_switch_to_canary_channel
        else -> R.string.module_update_switch_to_stable_channel
    }
}
