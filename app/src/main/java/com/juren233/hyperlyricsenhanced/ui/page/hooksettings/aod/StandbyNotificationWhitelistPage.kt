/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.aod

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.PrefsBridge
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.StringSetPreferences
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyNotificationPolicy
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.InstalledAppSelectionPage
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.common.rememberHookPrefs

@Composable
fun StandbyNotificationWhitelistPage() {
    val prefs = rememberHookPrefs()
    var enabledPackages by remember(prefs) {
        mutableStateOf(
            StandbyNotificationPolicy.normalizeWhitelist(
                StringSetPreferences.read(
                    prefs,
                    RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NOTIFICATION_APP_WHITELIST,
                    null,
                ),
            ),
        )
    }

    fun updateAppEnabled(packageName: String, enabled: Boolean) {
        val updated = if (enabled) enabledPackages + packageName else enabledPackages - packageName
        enabledPackages = updated
        prefs.edit {
            putStringSet(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NOTIFICATION_APP_WHITELIST, updated)
        }
        PrefsBridge.putStringSet(
            RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NOTIFICATION_APP_WHITELIST,
            updated,
        )
    }

    InstalledAppSelectionPage(
        title = stringResource(R.string.title_aod_standby_notification_whitelist),
        enabledPackages = enabledPackages,
        onCheckedChange = ::updateAppEnabled,
    )
}
