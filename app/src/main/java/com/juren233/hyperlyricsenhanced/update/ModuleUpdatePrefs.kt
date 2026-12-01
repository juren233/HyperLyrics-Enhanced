/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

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
        get() = prefs.getInt(KEY_INTERVAL_HOURS, DEFAULT_INTERVAL_HOURS).takeIf { it in INTERVAL_CHOICES }
            ?: DEFAULT_INTERVAL_HOURS
        set(value) {
            require(value in INTERVAL_CHOICES) { "不支持的更新频率: $value" }
            prefs.edit { putInt(KEY_INTERVAL_HOURS, value) }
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

    fun shouldCheckNow(nowMs: Long = System.currentTimeMillis()): Boolean =
        channel != ModuleUpdateChannel.OFF && nowMs - lastCheckMs >= intervalHours * 3_600_000L

    companion object {
        const val PREF_NAME = "module_update"
        private const val KEY_CHANNEL = "channel"
        private const val KEY_INTERVAL_HOURS = "interval_hours"
        private const val KEY_DEBUG = "debug_variant"
        private const val KEY_LAST_CHECK = "last_check_ms"
        private const val KEY_PENDING_VERSION = "pending_version_code"

        val INTERVAL_CHOICES = listOf(1, 2, 6, 12, 24)
        const val DEFAULT_INTERVAL_HOURS = 12
    }
}
