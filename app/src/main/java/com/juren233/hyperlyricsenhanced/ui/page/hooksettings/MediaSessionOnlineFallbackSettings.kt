package com.juren233.hyperlyricsenhanced.ui.page.hooksettings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.MediaSessionOnlineFallbackPreferences
import com.juren233.hyperlyricsenhanced.common.PrefsBridge
import com.juren233.hyperlyricsenhanced.ui.component.FloatingBlurCard
import com.juren233.hyperlyricsenhanced.ui.component.FloatingBlurCardTitle
import com.juren233.hyperlyricsenhanced.ui.component.SectionEnter
import com.juren233.hyperlyricsenhanced.ui.component.SectionExit
import com.juren233.hyperlyricsenhanced.ui.navigation.LocalNavigator
import com.juren233.hyperlyricsenhanced.ui.navigation.Route
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.common.rememberHookPrefs
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import com.juren233.hyperlyricsenhanced.ui.component.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** 「启用App」卡片末尾的入口；应用名单即开关，没有另设总开关。 */
@Composable
internal fun MediaSessionOnlineFallbackEntry() {
    val prefs = rememberHookPrefs()
    val navigator = LocalNavigator.current
    var packages by remember { mutableStateOf(MediaSessionOnlineFallbackPreferences.read(prefs).packages) }
    DisposableEffect(prefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (MediaSessionOnlineFallbackPreferences.isPreference(key)) {
                packages = MediaSessionOnlineFallbackPreferences.read(prefs).packages
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    ArrowPreference(
        title = stringResource(R.string.media_session_fallback_more_apps),
        summary = (packages - ENABLED_APP_PACKAGES).takeIf { it.isNotEmpty() }?.let {
            pluralStringResource(R.plurals.media_session_fallback_players_count, it.size, it.size)
        },
        onClick = { navigator.navigate(Route.MediaSessionOnlineFallbackPlayers()) },
    )
}

@Composable
internal fun MediaSessionOnlineFallbackPlayersPage(showGuide: Boolean = false) {
    val prefs = rememberHookPrefs()
    var packages by remember { mutableStateOf(MediaSessionOnlineFallbackPreferences.read(prefs).packages) }
    var guideVisible by rememberSaveable(showGuide) { mutableStateOf(showGuide) }
    var guideCardHeight by remember { mutableStateOf(0.dp) }
    InstalledAppSelectionPage(
        title = stringResource(R.string.media_session_fallback_more_apps),
        enabledPackages = packages,
        includeNonLauncherApps = true,
        excludedPackages = ENABLED_APP_PACKAGES,
        bottomOverlayHeight = if (guideVisible) guideCardHeight else 0.dp,
        bottomOverlay = {
            AnimatedVisibility(
                visible = guideVisible,
                enter = SectionEnter,
                exit = SectionExit,
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                MediaSessionOnlineFallbackGuideCard(
                    onAcknowledge = { guideVisible = false },
                    onMeasuredHeight = { height -> guideCardHeight = height },
                )
            }
        },
        onCheckedChange = { packageName, checked ->
            packages = if (checked) packages + packageName else packages - packageName
            prefs.edit { putStringSet(MediaSessionOnlineFallbackPreferences.PACKAGES, packages) }
            PrefsBridge.putStringSet(MediaSessionOnlineFallbackPreferences.PACKAGES, packages)
        },
    )
}

@Composable
private fun MediaSessionOnlineFallbackGuideCard(
    onAcknowledge: () -> Unit,
    onMeasuredHeight: (Dp) -> Unit,
) {
    FloatingBlurCard(onMeasuredHeight = onMeasuredHeight) {
        FloatingBlurCardTitle(text = stringResource(R.string.media_session_fallback_guide_title))
        Text(
            text = stringResource(R.string.media_session_fallback_guide_body),
            fontSize = 14.sp,
            lineHeight = 20.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
        TextButton(
            text = stringResource(R.string.media_session_fallback_guide_action_acknowledge),
            colors = ButtonDefaults.textButtonColorsPrimary(),
            onClick = onAcknowledge,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
