/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.utils

import android.content.Context
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.common.IslandAlbumCoverWhitelist
import com.juren233.hyperlyricsenhanced.common.IslandMusicAppCatalog
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.UIConstants
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 恢复备份走真实的 BackupRestoreManager：白名单的已见目录要跟着备份走，不能沿用设备上现有的记录。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class BackupRestoreCoverWhitelistTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val prefs = context.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE)
    private val catalog = IslandMusicAppCatalog.packageNames

    @Test
    fun `restoring an old backup applies new catalog apps to its whitelist`() {
        // 设备上：新版里关过 QQ音乐简洁版，已见目录是当前目录
        prefs.edit {
            putStringSet(RootConstants.KEY_HOOK_ISLAND_ALBUM_COVER_STYLE_APP_WHITELIST, catalog - FREE_MUSIC)
            putStringSet(RootConstants.KEY_HOOK_ISLAND_ALBUM_COVER_STYLE_APP_WHITELIST_SEEN_CATALOG, catalog)
        }
        // 旧版备份：关了 Spotify，那时目录里还没有 QQ音乐简洁版，备份里没有已见目录
        val oldWhitelist = IslandAlbumCoverWhitelist.LEGACY_SEEN_CATALOG_PACKAGES - SPOTIFY
        assertTrue(runBlocking { BackupRestoreManager.restoreFromJson(context, backup(oldWhitelist, seen = null)) })

        val enabled = IslandAlbumCoverWhitelist.readEnabledPackages(prefs)
        assertTrue("备份之后才适配的 App 应默认启用", FREE_MUSIC in enabled)
        assertFalse("备份里关掉的 App 保持关闭", SPOTIFY in enabled)
        assertEquals(
            IslandAlbumCoverWhitelist.LEGACY_SEEN_CATALOG_PACKAGES,
            prefs.getStringSet(RootConstants.KEY_HOOK_ISLAND_ALBUM_COVER_STYLE_APP_WHITELIST_SEEN_CATALOG, null),
        )
    }

    @Test
    fun `backup made by this version round trips the seen catalog`() {
        prefs.edit {
            putStringSet(RootConstants.KEY_HOOK_ISLAND_ALBUM_COVER_STYLE_APP_WHITELIST, catalog - FREE_MUSIC)
            putStringSet(RootConstants.KEY_HOOK_ISLAND_ALBUM_COVER_STYLE_APP_WHITELIST_SEEN_CATALOG, catalog)
        }
        val json = runBlocking { BackupRestoreManager.buildBackupJson(context) }
        prefs.edit { clear() }

        assertTrue(runBlocking { BackupRestoreManager.restoreFromJson(context, json) })

        assertFalse("备份前关掉的新 App 恢复后仍关闭", FREE_MUSIC in IslandAlbumCoverWhitelist.readEnabledPackages(prefs))
        assertEquals(
            catalog,
            prefs.getStringSet(RootConstants.KEY_HOOK_ISLAND_ALBUM_COVER_STYLE_APP_WHITELIST_SEEN_CATALOG, null),
        )
    }

    @Test
    fun `restoring a backup made before Xiaomi Music and Bodian were adapted enables both`() {
        // 9/4～9/15 之间导出的备份：白名单是当时目录的完整快照，没有小米音乐、波点音乐，也没有已见目录
        val septemberWhitelist = IslandAlbumCoverWhitelist.LEGACY_SEEN_CATALOG_PACKAGES
        assertTrue(runBlocking { BackupRestoreManager.restoreFromJson(context, backup(septemberWhitelist, seen = null)) })

        val enabled = IslandAlbumCoverWhitelist.readEnabledPackages(prefs)
        assertTrue("小米音乐应默认启用", MIUI_PLAYER in enabled)
        assertTrue("波点音乐应默认启用", BODIAN in enabled)
    }

    private fun backup(whitelist: Set<String>, seen: Set<String>?): String {
        val config = JSONObject().put(
            RootConstants.KEY_HOOK_ISLAND_ALBUM_COVER_STYLE_APP_WHITELIST,
            whitelist.joinToString(","),
        )
        if (seen != null) {
            config.put(RootConstants.KEY_HOOK_ISLAND_ALBUM_COVER_STYLE_APP_WHITELIST_SEEN_CATALOG, seen.joinToString(","))
        }
        return JSONObject().put("version", 1).put("config", config).toString()
    }

    private companion object {
        const val FREE_MUSIC = "com.tencent.freemusic"
        const val MIUI_PLAYER = "com.miui.player"
        const val BODIAN = "cn.wenyu.bodian"
        const val SPOTIFY = "com.spotify.music"
    }
}
