/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.common.lyric

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** Apple 原生歌词的一行：正文、开始时间、译文与发音。 */
@Serializable
data class AppleNativeCompanionLine(
    @SerialName("b") val begin: Long,
    @SerialName("t") val text: String,
    @SerialName("tr") val translation: String? = null,
    @SerialName("r") val roma: String? = null,
)

/**
 * [LyricMetadataKeys.APPLE_NATIVE_COMPANION] 的编码。整首没有译文也没有发音时不编码，解码结果同样为空。
 * 插件与核心各有一份同样的实现，两边必须保持一致。
 */
object AppleNativeCompanionCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }
    private val serializer = ListSerializer(AppleNativeCompanionLine.serializer())

    fun encode(lines: List<AppleNativeCompanionLine>): String? {
        if (!lines.hasContent()) return null
        return runCatching { json.encodeToString(serializer, lines) }.getOrNull()
    }

    fun decode(encoded: String?): List<AppleNativeCompanionLine>? {
        if (encoded.isNullOrBlank()) return null
        return runCatching { json.decodeFromString(serializer, encoded) }
            .getOrNull()
            ?.takeIf { it.hasContent() }
    }

    private fun List<AppleNativeCompanionLine>.hasContent(): Boolean =
        any { !it.translation.isNullOrBlank() || !it.roma.isNullOrBlank() }
}
