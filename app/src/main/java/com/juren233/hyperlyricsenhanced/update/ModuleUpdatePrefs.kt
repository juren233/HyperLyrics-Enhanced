/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.common.CustomUpdateInterval

/**
 * 模块自动更新的设置，只存在主程序私有目录，不同步给目标进程。
 */
class ModuleUpdatePrefs(private val prefs: SharedPreferences) {

    constructor(context: Context) : this(
        (context.applicationContext ?: context).getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE),
    )

    var channel: ModuleUpdateChannel
        get() = ModuleUpdateChannel.fromPref(prefs.getInt(KEY_CHANNEL, ModuleUpdateChannel.OFF.prefValue))
        set(value) = prefs.edit { putInt(KEY_CHANNEL, value.prefValue) }

    var intervalHours: Int
        get() = prefs.getInt(KEY_INTERVAL_HOURS, DEFAULT_INTERVAL_HOURS).takeIf(CustomUpdateInterval::isValid)
            ?: DEFAULT_INTERVAL_HOURS
        set(value) {
            require(CustomUpdateInterval.isValid(value)) { "不支持的更新频率: $value" }
            prefs.edit { putInt(KEY_INTERVAL_HOURS, value) }
        }

    /** 是否选中下拉末尾的「自定义」；未存过该键时按当前间隔是否不在预设里推导（兼容老版本升级）。 */
    var customIntervalMode: Boolean
        get() = if (prefs.contains(KEY_CUSTOM_INTERVAL_MODE)) {
            prefs.getBoolean(KEY_CUSTOM_INTERVAL_MODE, false)
        } else {
            intervalHours !in INTERVAL_CHOICES
        }
        set(value) = prefs.edit { putBoolean(KEY_CUSTOM_INTERVAL_MODE, value) }

    /** 记住上次保存的自定义间隔小时数（1–720），切回预设再切回「自定义」时直接复用。 */
    var customIntervalHours: Int
        get() = prefs.getInt(KEY_CUSTOM_INTERVAL_HOURS, 0)
            .takeIf(CustomUpdateInterval::isValid)
            ?: intervalHours.takeIf { it !in INTERVAL_CHOICES }
            ?: DEFAULT_INTERVAL_HOURS
        set(value) {
            require(CustomUpdateInterval.isValid(value)) { "不支持的更新频率: $value" }
            prefs.edit { putInt(KEY_CUSTOM_INTERVAL_HOURS, value) }
        }

    /** 用户的「Debug 调试包」开关；Canary 通道不看它，固定是 Debug。 */
    var debugPreferred: Boolean
        get() = prefs.getBoolean(KEY_DEBUG, false)
        set(value) = prefs.edit { putBoolean(KEY_DEBUG, value) }

    val wantedVariant: ModuleBuildVariant
        get() = ModuleBuildVariant.wanted(channel, debugPreferred)

    var lastCheckMs: Long
        get() = prefs.getLong(KEY_LAST_CHECK, 0L)
        set(value) = prefs.edit { putLong(KEY_LAST_CHECK, value) }

    /** 交给 pm 之前写下要装的构建号；新版本启动后据此发「模块已更新」通知。 */
    var pendingVersionCode: Long
        get() = prefs.getLong(KEY_PENDING_VERSION, 0L)
        set(value) = prefs.edit(commit = true) { putLong(KEY_PENDING_VERSION, value) }

    /** 前台发起自更新安装时写入待重拉标记与编码后的导航栈，新进程启动后消费一次。 */
    var pendingRelaunch: Boolean
        get() = prefs.getBoolean(KEY_PENDING_RELAUNCH, false)
        set(value) = prefs.edit(commit = true) { putBoolean(KEY_PENDING_RELAUNCH, value) }

    var pendingRelaunchRoutes: String?
        get() = prefs.getString(KEY_PENDING_RELAUNCH_ROUTES, null)
        set(value) = prefs.edit(commit = true) {
            if (value == null) remove(KEY_PENDING_RELAUNCH_ROUTES) else putString(KEY_PENDING_RELAUNCH_ROUTES, value)
        }

    fun savePendingRelaunch(routes: String?) {
        prefs.edit(commit = true) {
            putBoolean(KEY_PENDING_RELAUNCH, true)
            if (routes == null) remove(KEY_PENDING_RELAUNCH_ROUTES) else putString(KEY_PENDING_RELAUNCH_ROUTES, routes)
        }
    }

    fun consumePendingRelaunchRoutes(): String? {
        if (!prefs.getBoolean(KEY_PENDING_RELAUNCH, false)) return null
        val routes = prefs.getString(KEY_PENDING_RELAUNCH_ROUTES, null)
        clearPendingRelaunch()
        return routes
    }

    fun clearPendingRelaunch() {
        prefs.edit(commit = true) {
            remove(KEY_PENDING_RELAUNCH)
            remove(KEY_PENDING_RELAUNCH_ROUTES)
        }
    }

    /** 「自动更新已开启」通知发过没有；只在首次开启时发一次。 */
    var enabledNoticeShown: Boolean
        get() = prefs.getBoolean(KEY_ENABLED_NOTICE_SHOWN, false)
        set(value) = prefs.edit { putBoolean(KEY_ENABLED_NOTICE_SHOWN, value) }

    fun shouldCheckNow(nowMs: Long = System.currentTimeMillis()): Boolean =
        channel != ModuleUpdateChannel.OFF && nowMs - lastCheckMs >= intervalHours * 3_600_000L

    companion object {
        const val PREF_NAME = "module_update"
        private const val KEY_CHANNEL = "channel"
        private const val KEY_INTERVAL_HOURS = "interval_hours"
        private const val KEY_CUSTOM_INTERVAL_MODE = "custom_interval_mode"
        private const val KEY_CUSTOM_INTERVAL_HOURS = "custom_interval_hours"
        private const val KEY_DEBUG = "debug_variant"
        private const val KEY_LAST_CHECK = "last_check_ms"
        private const val KEY_PENDING_VERSION = "pending_version_code"
        private const val KEY_PENDING_RELAUNCH = "pending_relaunch"
        private const val KEY_PENDING_RELAUNCH_ROUTES = "pending_relaunch_routes"
        private const val KEY_ENABLED_NOTICE_SHOWN = "enabled_notice_shown"

        /** 下拉里的预设选项；不在其中的值（含升级前选的 2、6 小时）显示为「自定义」。 */
        val INTERVAL_CHOICES = listOf(1, 12, 24, 48, 72, 168)
        const val DEFAULT_INTERVAL_HOURS = 12
    }
}
