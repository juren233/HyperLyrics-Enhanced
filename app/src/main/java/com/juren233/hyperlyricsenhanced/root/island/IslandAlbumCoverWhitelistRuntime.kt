/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.island

import android.content.SharedPreferences
import com.juren233.hyperlyricsenhanced.common.IslandAlbumCoverWhitelist
import com.juren233.hyperlyricsenhanced.common.RootConstants

/** SystemUI 侧判断某个 App 是否套用封面样式：白名单与已见目录都走运行时覆盖值，和设置页同一套推算。 */
internal object IslandAlbumCoverWhitelistRuntime {
    fun isEnabled(prefs: SharedPreferences, packageName: String?): Boolean =
        IslandAlbumCoverWhitelist.isEnabled(
            enabledPackages = IslandRuntimePreferenceReader.getStringSet(
                prefs,
                RootConstants.KEY_HOOK_ISLAND_ALBUM_COVER_STYLE_APP_WHITELIST,
                null,
            ),
            seenCatalog = IslandRuntimePreferenceReader.getStringSet(
                prefs,
                RootConstants.KEY_HOOK_ISLAND_ALBUM_COVER_STYLE_APP_WHITELIST_SEEN_CATALOG,
                null,
            ),
            packageName = packageName,
        )
}
