/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.search

import android.content.res.Resources
import androidx.compose.runtime.Immutable

/**
 * 在当前语言环境下解析好文案的一条可搜索设置项。
 *
 * 标题和副标题全部从 [SettingsSearchEntry] 指向的原字符串资源现场读取，保证与设置页本身严格同源；
 * 搜索时同时匹配标题与副标题，结果展示标题、副标题和位置路径（如「超级岛歌词 › 组件」）。
 */
@Immutable
data class ResolvedSettingsSearchItem(
    val entry: SettingsSearchEntry,
    val title: String,
    val summaries: List<String>,
    val locationPath: String,
    val locateRequest: SettingsLocateRequest?,
) {
    val summaryText: String? = summaries.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

/** 全局设置搜索的资源解析与关键词匹配。 */
object SettingsSearchIndex {

    private const val PATH_SEPARATOR = " › "

    fun resolve(
        catalogEntries: List<SettingsSearchEntry>,
        resources: Resources,
    ): List<ResolvedSettingsSearchItem> = catalogEntries.map { entry ->
        val title = resources.getString(entry.title)
        val summaries = entry.summaries
            .map { resources.getString(it).trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        val locationPath = entry.path.joinToString(separator = PATH_SEPARATOR) { resources.getString(it) }
        val locateRequest = if (entry.opensPage) {
            null
        } else {
            val anchorKeys = (listOf(entry) + entry.parents).map { anchor ->
                SettingsAnchorKey(
                    title = resources.getString(anchor.title),
                    section = anchor.section,
                )
            }
            SettingsLocateRequest(
                page = entry.page,
                tab = entry.tab,
                keys = anchorKeys,
            )
        }
        ResolvedSettingsSearchItem(
            entry = entry,
            title = title,
            summaries = summaries,
            locationPath = locationPath,
            locateRequest = locateRequest,
        )
    }

    /** 按空白拆词后对标题与副标题做大小写不敏感匹配，标题命中排在副标题之前。 */
    fun search(
        items: List<ResolvedSettingsSearchItem>,
        query: String,
    ): List<ResolvedSettingsSearchItem> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        val tokens = trimmed.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return emptyList()

        return items.mapNotNull { item ->
            val score = matchRank(item, trimmed, tokens) ?: return@mapNotNull null
            item to score
        }
            .sortedWith(compareBy<Pair<ResolvedSettingsSearchItem, Int>> { it.second }.thenBy { it.first.title })
            .map { it.first }
    }

    private fun matchRank(
        item: ResolvedSettingsSearchItem,
        fullQuery: String,
        tokens: List<String>,
    ): Int? {
        val combinedText = if (item.summaries.isEmpty()) {
            item.title
        } else {
            buildString {
                append(item.title)
                item.summaries.forEach { summary ->
                    append('\n')
                    append(summary)
                }
            }
        }
        val allMatched = tokens.all { token -> combinedText.contains(token, ignoreCase = true) }
        if (!allMatched) return null

        val allInTitle = tokens.all { token -> item.title.contains(token, ignoreCase = true) }
        val fullInSummary = item.summaries.any { it.contains(fullQuery, ignoreCase = true) }
        return when {
            item.title.equals(fullQuery, ignoreCase = true) -> 0
            item.title.startsWith(fullQuery, ignoreCase = true) -> 1
            item.title.contains(fullQuery, ignoreCase = true) -> 2
            allInTitle -> 3
            fullInSummary -> 4
            else -> 5
        }
    }
}
