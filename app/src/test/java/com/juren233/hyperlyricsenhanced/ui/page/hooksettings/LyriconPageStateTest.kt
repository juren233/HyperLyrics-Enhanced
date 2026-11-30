/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.ui.page.hooksettings

import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderItem
import com.juren233.hyperlyricsenhanced.provider.ProviderCatalogEntry
import com.juren233.hyperlyricsenhanced.provider.ProviderCatalogRelease
import com.juren233.hyperlyricsenhanced.ui.component.HeroTone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.MoreCircle

/** Lyricon 配置页改版：头卡汇总的取值规则与标签页顺序。 */
class LyriconPageStateTest {

    private fun item(
        id: String,
        name: String = id,
        targets: List<String> = listOf("pkg.$id"),
        version: Int = 39,
        enabled: Boolean = true,
        update: Int? = null,
        needsRepair: Boolean = false,
        restartPending: Boolean = false,
        rolledBack: Boolean = false,
        disabledByBadVersion: Boolean = false,
    ) = OfficialProviderItem(
        catalog = ProviderCatalogEntry(id = id, displayName = name, targetPackages = targets, available = true),
        installedVersionCode = version,
        installedVersionName = "1.0.$version",
        enabled = enabled,
        needsRepair = needsRepair,
        selectedRelease = update?.let { ProviderCatalogRelease(it, "1.0.$it", "https://example.invalid/$id.hlp", "00") },
        restartPending = restartPending,
        rolledBack = rolledBack,
        disabledByBadVersion = disabledByBadVersion,
    )

    @Test
    fun `overview is empty without plugins`() {
        assertEquals(LyriconOverview(LyriconOverviewKind.Empty, 0, emptyList()), lyriconOverview(emptyList(), emptySet()))
    }

    @Test
    fun `overview puts repair first and names the broken plugins in list order`() {
        val items = listOf(
            item("a", "A", update = 40),
            item("b", "B", needsRepair = true),
            item("c", "C", restartPending = true),
            item("d", "D", disabledByBadVersion = true),
        )
        assertEquals(
            LyriconOverview(LyriconOverviewKind.NeedsRepair, 2, listOf("B", "D")),
            lyriconOverview(items, emptySet()),
        )
    }

    @Test
    fun `plugin being repaired no longer counts as needing repair`() {
        val items = listOf(item("a", "A"), item("b", "B", needsRepair = true))
        assertEquals(
            LyriconOverview(LyriconOverviewKind.Busy, 1, listOf("B")),
            lyriconOverview(items, setOf("b")),
        )
    }

    @Test
    fun `overview then reports restart, updates, ready and all disabled`() {
        assertEquals(
            LyriconOverview(LyriconOverviewKind.RestartPending, 2, listOf("A", "C")),
            lyriconOverview(
                listOf(item("a", "A", restartPending = true), item("b", "B", update = 40), item("c", "C", restartPending = true)),
                emptySet(),
            ),
        )
        assertEquals(
            LyriconOverview(LyriconOverviewKind.UpdatesAvailable, 1, listOf("B")),
            lyriconOverview(listOf(item("a", "A"), item("b", "B", update = 40)), emptySet()),
        )
        assertEquals(
            LyriconOverview(LyriconOverviewKind.Ready, 2, listOf("A", "C")),
            lyriconOverview(listOf(item("a", "A"), item("b", "B", enabled = false), item("c", "C")), emptySet()),
        )
        assertEquals(
            LyriconOverview(LyriconOverviewKind.AllDisabled, 2, listOf("A", "B")),
            lyriconOverview(listOf(item("a", "A", enabled = false), item("b", "B", enabled = false)), emptySet()),
        )
    }

    @Test
    fun `update to same or older version is not reported as an update`() {
        assertEquals(
            LyriconOverview(LyriconOverviewKind.Ready, 2, listOf("A", "B")),
            lyriconOverview(listOf(item("a", "A", update = 39), item("b", "B", update = 38)), emptySet()),
        )
    }

    @Test
    fun `tabs are plugins first then standalone providers`() {
        assertEquals(listOf(LyriconTab.Plugins, LyriconTab.Legacy), LyriconTab.entries.toList())
    }

    @Test
    fun `busy hero is gray with the more-circle icon`() {
        assertEquals(HeroTone.Neutral to MiuixIcons.MoreCircle, lyriconHeroAppearance(LyriconOverviewKind.Busy))
    }

    @Test
    fun `only the busy hero uses the gray tone`() {
        val gray = LyriconOverviewKind.entries.filter { lyriconHeroAppearance(it).first == HeroTone.Neutral }
        assertEquals(listOf(LyriconOverviewKind.Busy), gray)
    }

    @Test
    fun `ready hero shows the tap-for-more hint instead of plugin names`() {
        assertEquals(R.string.lyricon_hero_ready_summary, lyriconHeroSummaryRes(LyriconOverviewKind.Ready))
    }

    @Test
    fun `other hero states keep their summaries`() {
        assertEquals(R.string.lyricon_hero_empty_summary, lyriconHeroSummaryRes(LyriconOverviewKind.Empty))
        assertEquals(R.string.lyricon_hero_all_disabled_summary, lyriconHeroSummaryRes(LyriconOverviewKind.AllDisabled))
        listOf(
            LyriconOverviewKind.NeedsRepair,
            LyriconOverviewKind.Busy,
            LyriconOverviewKind.RestartPending,
            LyriconOverviewKind.UpdatesAvailable,
        ).forEach { assertNull("$it 应列出插件名", lyriconHeroSummaryRes(it)) }
    }
}
