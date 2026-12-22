package com.juren233.hyperlyricsenhanced.ui.navigation

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import top.yukonga.miuix.kmp.nav.core.NavKey

/** Android 17 更新时只传递轻量路由，不跨版本恢复 Compose 对象或更新弹窗。 */
internal object PersistentRoutes {
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(stack: List<NavKey>): String? {
        if (stack.firstOrNull() != Route.Main) return null
        return runCatching {
            json.encodeToString(stack.map { it as Route }).takeIf { it.length <= 16_384 }
        }.getOrNull()
    }

    fun restore(encoded: String?, start: Route): List<Route> {
        if (encoded == null || start != Route.Main) return listOf(start)
        return runCatching { json.decodeFromString<List<Route>>(encoded) }
            .getOrNull()?.takeIf { it.firstOrNull() == start } ?: listOf(start)
    }
}
