/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

@file:Suppress("UNUSED_PARAMETER")

package com.juren233.hyperlyricsenhanced.utils

import android.content.Context

/**
 * Release 构建空实现：不发起 SystemUI 诊断拉取，不构造诊断请求。
 */
internal object SystemUiDiagnosticsExportClient {
    const val enabled: Boolean = false

    suspend fun pullSectionLines(
        context: Context,
        timeoutMs: Long = 0L,
    ): List<String> = emptyList()
}
