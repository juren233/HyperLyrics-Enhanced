/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.common

import android.content.SharedPreferences
import com.juren233.hyperlyricsenhanced.root.island.IslandAlbumCoverWhitelistRuntime
import com.juren233.hyperlyricsenhanced.root.island.IslandRuntimePreferenceOverrides
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 复现：旧目录下保存过封面样式白名单（切过任意一个开关），之后目录新适配了 App（QQ音乐简洁版），
 * 新 App 不会自动进白名单。用真实目录 [IslandMusicAppCatalog] 和设置页读取入口 [IslandAlbumCoverWhitelist.readEnabledPackages]。
 */
class IslandAlbumCoverWhitelistCatalogSyncTest {
    /** 8.4.1 时切掉小米音乐、手动加了一个目录外 App 后落盘的白名单，没有「已见目录」记录。 */
    private val legacySaved: Set<String> = OLD_CATALOG - MIUI_PLAYER + NON_CATALOG_APP

    @Test
    fun `app adapted after the whitelist was saved is enabled by default`() {
        // 前提：QQ音乐简洁版确实是 8.4.1 之后才进目录的
        assertTrue(FREE_MUSIC in IslandMusicAppCatalog.packageNames)
        assertFalse(FREE_MUSIC in OLD_CATALOG)

        val enabled = IslandAlbumCoverWhitelist.readEnabledPackages(prefs(legacySaved))

        assertTrue("新适配的 App 应默认启用", FREE_MUSIC in enabled)
    }

    @Test
    fun `migrating a legacy whitelist keeps user choices`() {
        val enabled = IslandAlbumCoverWhitelist.readEnabledPackages(prefs(legacySaved))

        assertFalse("用户关掉的 App 不能被打开", MIUI_PLAYER in enabled)
        assertTrue("手动加的目录外 App 要保留", NON_CATALOG_APP in enabled)
        assertTrue((OLD_CATALOG - MIUI_PLAYER).all { it in enabled })
    }

    @After
    fun clearOverrides() {
        IslandRuntimePreferenceOverrides.clear()
    }

    @Test
    fun `SystemUI applies the cover style to the newly adapted app`() {
        // 超级岛实际判断走的是 SystemUI 侧读取（含运行时广播覆盖值），和设置页同一份推算
        val prefs = prefs(legacySaved)

        assertTrue(IslandAlbumCoverWhitelistRuntime.isEnabled(prefs, FREE_MUSIC))
        assertFalse(IslandAlbumCoverWhitelistRuntime.isEnabled(prefs, MIUI_PLAYER))
        assertTrue(IslandAlbumCoverWhitelistRuntime.isEnabled(prefs, NON_CATALOG_APP))
    }

    @Test
    fun `toggling after the fix records the catalog and keeps later additions enabled`() {
        val catalog = IslandMusicAppCatalog.packageNames
        // 用户在新版里把 QQ音乐简洁版关掉：写回的白名单与已见目录
        val saved = IslandAlbumCoverWhitelist.updateEnabledPackages(
            current = legacySaved,
            seenCatalog = null,
            packageName = FREE_MUSIC,
            enabled = false,
        )
        assertEquals(legacySaved, saved)
        assertFalse(FREE_MUSIC in IslandAlbumCoverWhitelist.readEnabledPackages(prefs(saved, seen = catalog)))

        // 之后目录又适配了新 App：新 App 默认启用，刚关掉的 QQ音乐简洁版仍关闭
        val futureCatalog = catalog + FUTURE_APP
        val enabled = IslandAlbumCoverWhitelist.effectiveEnabledPackages(saved, catalog, futureCatalog)
        assertTrue(FUTURE_APP in enabled)
        assertFalse(FREE_MUSIC in enabled)
        assertFalse(MIUI_PLAYER in enabled)
        assertTrue(NON_CATALOG_APP in enabled)
    }

    @Test
    fun `live broadcast of the seen catalog is honoured in SystemUI`() {
        val catalog = IslandMusicAppCatalog.packageNames
        val prefs = prefs(legacySaved)
        // 设置页关掉 QQ音乐简洁版后依次广播已见目录与白名单，SystemUI 只拿到覆盖值、远端文件还是旧的
        IslandRuntimePreferenceOverrides.put(
            RootConstants.KEY_HOOK_ISLAND_ALBUM_COVER_STYLE_APP_WHITELIST_SEEN_CATALOG,
            catalog,
        )
        IslandRuntimePreferenceOverrides.put(
            RootConstants.KEY_HOOK_ISLAND_ALBUM_COVER_STYLE_APP_WHITELIST,
            legacySaved,
        )

        assertFalse(IslandAlbumCoverWhitelistRuntime.isEnabled(prefs, FREE_MUSIC))
    }

    private fun prefs(whitelist: Set<String>, seen: Set<String>? = null): SharedPreferences = MapPreferences(
        buildMap {
            put(RootConstants.KEY_HOOK_ISLAND_ALBUM_COVER_STYLE_APP_WHITELIST, whitelist.toMutableSet())
            if (seen != null) {
                put(RootConstants.KEY_HOOK_ISLAND_ALBUM_COVER_STYLE_APP_WHITELIST_SEEN_CATALOG, seen.toMutableSet())
            }
        },
    )

    private class MapPreferences(private val values: Map<String, Any?>) : SharedPreferences {
        override fun getAll(): MutableMap<String, *> = values.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? = (values[key] as? String) ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            @Suppress("UNCHECKED_CAST") (values[key] as? MutableSet<String>) ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = (values[key] as? Number)?.toInt() ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (values[key] as? Number)?.toLong() ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (values[key] as? Number)?.toFloat() ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = (values[key] as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = values.containsKey(key)
        override fun edit(): SharedPreferences.Editor = throw UnsupportedOperationException()
        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit
    }

    private companion object {
        const val FREE_MUSIC = "com.tencent.freemusic"
        const val MIUI_PLAYER = "com.miui.player"
        const val NON_CATALOG_APP = "com.example.podcast"
        const val FUTURE_APP = "com.example.future.music"

        /** v8.4.1 的 IslandMusicAppCatalog.packageNames（git show v8.4.1 逐项核对）。 */
        val OLD_CATALOG: Set<String> = setOf(
            "com.apple.android.music",
            "com.netease.cloudmusic",
            "com.hihonor.cloudmusic",
            "com.tencent.qqmusic",
            "com.tencent.qqmusicpad",
            "com.miui.player",
            "com.kugou.android",
            "com.kugou.android.lite",
            "cn.kuwo.player",
            "cn.wenyu.bodian",
            "com.spotify.music",
            "cn.toside.music.mobile",
            "com.ikunshare.music.mobile",
            "com.lxnetease.music.mobile",
            "com.maxmpz.audioplayer",
            "com.salt.music",
            "com.luna.music",
            "fun.upup.musicfree",
            "org.akanework.gramophone",
            "app.symfonik.music.player",
        )
    }
}
