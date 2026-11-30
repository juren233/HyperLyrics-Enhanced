/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 插件卡片上的支持包名在目录刷新后不能变少：线上目录 qqmusic 的顶层字段停在
 * 1.0.30（照顾旧版 App），targetPackages 没有 QQ 音乐简洁版 com.tencent.freemusic。
 */
class OfficialProviderCatalogEntryTest {

    private val qqMusic = requireNotNull(OfficialProviderCatalog.definitionForId("qqmusic"))

    // 线上 catalog.json（HLE-Providers main，2026-11-30）中 qqmusic 的顶层字段，发行版从略。
    private val onlineQqMusicTopLevel = ProviderCatalogEntry(
        id = "qqmusic",
        displayName = "QQ音乐",
        targetPackages = listOf("com.tencent.qqmusic", "com.tencent.qqmusicpad", "com.miui.player"),
        available = true,
        versionName = "1.0.30",
        versionCode = 31,
        assetUrl = "https://github.com/juren233/HLE-Providers/releases/download/qqmusic-v1.0.30/qqmusic-1.0.30.hlp",
        sha256 = "060ea08067672d58460c1173a8af901fe1f18df6fb12c66c315b32a6e7e22e21",
    )

    @Test
    fun `online catalog keeps QQ Music lite in the plugin's target packages`() {
        val entry = OfficialProviderRepository.catalogEntryFor(qqMusic, onlineQqMusicTopLevel)

        assertTrue("com.tencent.freemusic" in entry.targetPackages)
        // 刷新前（本机安装记录）显示的列表与刷新后一致，包名不再一闪而过。
        assertEquals(qqMusic.targetPackages.toList(), entry.targetPackages)
    }

    @Test
    fun `catalog fields other than names and packages are kept`() {
        val entry = OfficialProviderRepository.catalogEntryFor(qqMusic, onlineQqMusicTopLevel)

        assertEquals("QQ音乐 & 小米音乐", entry.displayName)
        assertTrue(entry.available)
        assertEquals(31, entry.versionCode)
        assertEquals(onlineQqMusicTopLevel.assetUrl, entry.assetUrl)
        assertEquals(onlineQqMusicTopLevel.sha256, entry.sha256)
    }

    @Test
    fun `plugin missing from the catalog falls back to the built-in definition`() {
        val entry = OfficialProviderRepository.catalogEntryFor(qqMusic, null)

        assertEquals(qqMusic.targetPackages.toList(), entry.targetPackages)
        assertFalse(entry.available)
    }
}
