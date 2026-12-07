/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.common

import android.content.SharedPreferences

object IslandAlbumCoverWhitelist {
    /**
     * 引入「已见目录」记录之前保存的白名单按这份目录推算：白名单上线时的音乐 App 目录。
     * 不在这份清单里的目录 App（小米音乐、波点音乐，以及 QQ音乐简洁版等之后适配的）不在旧白名单中时按新适配处理、默认启用；
     * 这份清单里的包不在旧白名单中按用户关掉处理、保持关闭。
     */
    internal val LEGACY_SEEN_CATALOG_PACKAGES: Set<String> = setOf(
        "com.apple.android.music",
        "com.netease.cloudmusic",
        "com.hihonor.cloudmusic",
        "com.tencent.qqmusic",
        "com.tencent.qqmusicpad",
        "com.kugou.android",
        "com.kugou.android.lite",
        "cn.kuwo.player",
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

    fun readEnabledPackages(prefs: SharedPreferences): Set<String> =
        effectiveEnabledPackages(
            stored = StringSetPreferences.read(prefs, RootConstants.KEY_HOOK_ISLAND_ALBUM_COVER_STYLE_APP_WHITELIST, null),
            seenCatalog = StringSetPreferences.read(
                prefs,
                RootConstants.KEY_HOOK_ISLAND_ALBUM_COVER_STYLE_APP_WHITELIST_SEEN_CATALOG,
                null,
            ),
        )

    /**
     * 生效的白名单。未保存过时按目录全部启用；保存过时是用户的显式集合（可含目录外的 App），
     * 再并入保存之后才适配进目录的包：保存时没见过它们，不在集合里不代表用户关掉了。
     *
     * @param seenCatalog 保存白名单时的目录；null 表示旧版本保存的，按 [LEGACY_SEEN_CATALOG_PACKAGES] 推算。
     */
    fun effectiveEnabledPackages(
        stored: Set<String>?,
        seenCatalog: Set<String>?,
        supportedPackages: Set<String> = IslandMusicAppCatalog.packageNames,
    ): Set<String> {
        stored ?: return supportedPackages
        val seen = seenCatalog ?: LEGACY_SEEN_CATALOG_PACKAGES
        return stored + supportedPackages.filter { it !in seen }
    }

    fun isEnabled(
        enabledPackages: Set<String>?,
        seenCatalog: Set<String>?,
        packageName: String?,
        supportedPackages: Set<String> = IslandMusicAppCatalog.packageNames,
    ): Boolean {
        val targetPackage = packageName ?: return false
        enabledPackages ?: return targetPackage in supportedPackages
        if (targetPackage in enabledPackages) return true
        val seen = seenCatalog ?: LEGACY_SEEN_CATALOG_PACKAGES
        return targetPackage in supportedPackages && targetPackage !in seen
    }

    /** 切换一个 App 后要写回的白名单；同时把 [supportedPackages] 记为已见目录一并保存。 */
    fun updateEnabledPackages(
        current: Set<String>?,
        seenCatalog: Set<String>?,
        packageName: String,
        enabled: Boolean,
        supportedPackages: Set<String> = IslandMusicAppCatalog.packageNames,
    ): Set<String> {
        val updated = effectiveEnabledPackages(current, seenCatalog, supportedPackages).toMutableSet()
        if (enabled) {
            updated += packageName
        } else {
            updated -= packageName
        }
        return updated
    }

    /**
     * 恢复备份时补写的已见目录：备份带白名单却没带已见目录（旧版本备份），按旧版推算补上，
     * 不能沿用设备上现有的记录——那份是按设备当时的白名单记的，会把备份之后才适配的 App 误判为用户关闭。
     * 显式写值而不是删键，全量同步才会把它推到 SystemUI。
     */
    fun seenCatalogBackfillForRestore(restoredKeys: Set<String>): Set<String>? =
        LEGACY_SEEN_CATALOG_PACKAGES.takeIf {
            RootConstants.KEY_HOOK_ISLAND_ALBUM_COVER_STYLE_APP_WHITELIST in restoredKeys &&
                RootConstants.KEY_HOOK_ISLAND_ALBUM_COVER_STYLE_APP_WHITELIST_SEEN_CATALOG !in restoredKeys
        }
}
