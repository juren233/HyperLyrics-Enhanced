/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

import com.juren233.hyperlyricsenhanced.utils.LogManager

/** 模块自动更新的诊断日志，出现在「日志 → 应用日志」里。 */
internal object ModuleUpdateLog {
    private const val TAG = "ModuleUpdate"

    fun info(message: String) {
        runCatching { LogManager.i(TAG, message) }
    }

    fun warn(message: String, error: Throwable? = null) {
        runCatching { LogManager.w(TAG, message, error) }
    }
}
