package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.aod

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.app.NotificationManagerCompat
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.service.LiveLyricService
import com.juren233.hyperlyricsenhanced.ui.component.AdaptiveHeightHorizontalPager
import com.juren233.hyperlyricsenhanced.ui.component.NumberInputDialog
import com.juren233.hyperlyricsenhanced.ui.component.SimpleDialog
import com.juren233.hyperlyricsenhanced.ui.component.SwipeableSegmentedTabs
import com.juren233.hyperlyricsenhanced.ui.component.pinnedHeader
import com.juren233.hyperlyricsenhanced.ui.component.rememberPinnedHeaderContentMinHeight
import com.juren233.hyperlyricsenhanced.ui.component.rememberPinnedHeaderState
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.common.XposedLyricSettingPage
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.common.rememberHookConfigSaver
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.common.rememberHookPrefs

private data class FocusNotificationPrerequisites(
    val missingPostNotificationPermission: Boolean,
    val missingNotificationListenerPermission: Boolean,
    val showWhitelistReminder: Boolean,
) {
    val hasMissingItems: Boolean
        get() = missingPostNotificationPermission ||
            missingNotificationListenerPermission
}

@Composable
fun LockScreenAodSettingsPage(initialTab: Int = 0) {
    AodSettingsPage(spec = AodSettingsSpec.LockScreen, initialTab = initialTab)
}

@Composable
fun ClassicAodSettingsPage(initialTab: Int = 0) {
    AodSettingsPage(spec = AodSettingsSpec.Classic, initialTab = initialTab)
}

/**
 * 锁屏 AOD / 自定义 AOD 共用的设置页：标签栏和实时预览一起吸顶，下面按标签
 * 「动态效果 → 歌词 → 歌曲信息（仅自定义 AOD）→ 播放」分页。[initialTab] 只给预览渲染用。
 */
@Composable
private fun AodSettingsPage(spec: AodSettingsSpec, initialTab: Int = 0) {
    val context = LocalContext.current
    val prefs = rememberHookPrefs()
    val saveConfig = rememberHookConfigSaver(prefs)
    val state = remember(spec, prefs) { AodSettingsState(spec, prefs, saveConfig) }
    var focusNotificationPrerequisites by remember {
        mutableStateOf<FocusNotificationPrerequisites?>(null)
    }
    var requestNotificationListenerAfterPostPermission by remember {
        mutableStateOf(false)
    }
    val inspectFocusNotificationPrerequisites: (Boolean) -> Unit = { showWhitelistToast ->
        val showWhitelistReminder = !prefs.getBoolean(
            RootConstants.KEY_HOOK_REMOVE_FOCUS_WHITELIST,
            RootConstants.DEFAULT_HOOK_REMOVE_FOCUS_WHITELIST,
        )
        val prerequisites = FocusNotificationPrerequisites(
            missingPostNotificationPermission =
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) != PackageManager.PERMISSION_GRANTED,
            missingNotificationListenerPermission =
                !NotificationManagerCompat.getEnabledListenerPackages(context)
                    .contains(context.packageName),
            showWhitelistReminder = showWhitelistReminder,
        )
        if (prerequisites.hasMissingItems) {
            focusNotificationPrerequisites = prerequisites
        } else {
            focusNotificationPrerequisites = null
            LiveLyricService.ensureListenerBound(context)
            if (showWhitelistToast && showWhitelistReminder) {
                Toast.makeText(
                    context,
                    R.string.toast_aod_focus_check_whitelist,
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }
    val notificationListenerSettingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        inspectFocusNotificationPrerequisites(false)
    }
    val appNotificationSettingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        val notificationPermissionGranted =
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        if (
            notificationPermissionGranted &&
            requestNotificationListenerAfterPostPermission
        ) {
            requestNotificationListenerAfterPostPermission = false
            notificationListenerSettingsLauncher.launch(
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            )
        } else {
            requestNotificationListenerAfterPostPermission = false
            inspectFocusNotificationPrerequisites(false)
        }
    }

    var showMainTextSizeDialog by remember { mutableStateOf(false) }
    var showBackingTextSizeDialog by remember { mutableStateOf(false) }
    var showTranslationTextSizeDialog by remember { mutableStateOf(false) }
    var showSongInfoTextSizeDialog by remember { mutableStateOf(false) }

    NumberInputDialog(
        show = showMainTextSizeDialog,
        title = stringResource(R.string.title_aod_main_text_size),
        label = stringResource(
            R.string.format_aod_text_size_placeholder,
            spec.defaultMainTextSize,
            RootConstants.MIN_HOOK_AOD_MAIN_TEXT_SIZE,
            RootConstants.MAX_HOOK_AOD_MAIN_TEXT_SIZE,
        ),
        initialValue = state.mainTextSize,
        min = RootConstants.MIN_HOOK_AOD_MAIN_TEXT_SIZE,
        max = RootConstants.MAX_HOOK_AOD_MAIN_TEXT_SIZE,
        onDismiss = { showMainTextSizeDialog = false },
        onConfirm = state::updateMainTextSize,
    )
    NumberInputDialog(
        show = showBackingTextSizeDialog,
        title = stringResource(R.string.title_aod_backing_text_size),
        label = stringResource(
            R.string.format_aod_text_size_placeholder,
            spec.defaultBackingTextSize,
            RootConstants.MIN_HOOK_AOD_BACKING_TEXT_SIZE,
            RootConstants.MAX_HOOK_AOD_BACKING_TEXT_SIZE,
        ),
        initialValue = state.backingTextSize,
        min = RootConstants.MIN_HOOK_AOD_BACKING_TEXT_SIZE,
        max = RootConstants.MAX_HOOK_AOD_BACKING_TEXT_SIZE,
        onDismiss = { showBackingTextSizeDialog = false },
        onConfirm = state::updateBackingTextSize,
    )
    NumberInputDialog(
        show = showTranslationTextSizeDialog,
        title = stringResource(R.string.title_aod_translation_text_size),
        label = stringResource(
            R.string.format_aod_text_size_placeholder,
            spec.defaultTranslationTextSize,
            RootConstants.MIN_HOOK_AOD_TRANSLATION_TEXT_SIZE,
            RootConstants.MAX_HOOK_AOD_TRANSLATION_TEXT_SIZE,
        ),
        initialValue = state.translationTextSize,
        min = RootConstants.MIN_HOOK_AOD_TRANSLATION_TEXT_SIZE,
        max = RootConstants.MAX_HOOK_AOD_TRANSLATION_TEXT_SIZE,
        onDismiss = { showTranslationTextSizeDialog = false },
        onConfirm = state::updateTranslationTextSize,
    )
    NumberInputDialog(
        show = showSongInfoTextSizeDialog,
        title = stringResource(R.string.title_aod_song_info_text_size),
        label = stringResource(
            R.string.format_aod_text_size_placeholder,
            RootConstants.DEFAULT_HOOK_CLASSIC_AOD_SONG_INFO_TEXT_SIZE,
            RootConstants.MIN_HOOK_AOD_TRANSLATION_TEXT_SIZE,
            RootConstants.MAX_HOOK_AOD_TRANSLATION_TEXT_SIZE,
        ),
        initialValue = state.songInfoTextSize,
        min = RootConstants.MIN_HOOK_AOD_TRANSLATION_TEXT_SIZE,
        max = RootConstants.MAX_HOOK_AOD_TRANSLATION_TEXT_SIZE,
        onDismiss = { showSongInfoTextSizeDialog = false },
        onConfirm = state::updateSongInfoTextSize,
    )
    val missingPostNotificationText =
        stringResource(R.string.dialog_aod_focus_missing_post_notification)
    val missingNotificationListenerText =
        stringResource(R.string.dialog_aod_focus_missing_notification_listener)
    val focusWhitelistReminderText =
        stringResource(R.string.dialog_aod_focus_whitelist_reminder)
    val focusNotificationDialogSummary = focusNotificationPrerequisites?.let { prerequisites ->
        buildList {
            if (prerequisites.missingPostNotificationPermission) {
                add(missingPostNotificationText)
            }
            if (prerequisites.missingNotificationListenerPermission) {
                add(missingNotificationListenerText)
            }
            if (prerequisites.showWhitelistReminder) {
                add(focusWhitelistReminderText)
            }
        }.joinToString(separator = "\n")
    }
    SimpleDialog(
        show = focusNotificationPrerequisites != null,
        title = stringResource(R.string.dialog_aod_focus_prerequisites_title),
        summary = focusNotificationDialogSummary,
        confirmText = stringResource(R.string.action_go_to_authorize),
        onDismiss = { focusNotificationPrerequisites = null },
        onConfirm = {
            val prerequisites = focusNotificationPrerequisites ?: return@SimpleDialog
            when {
                prerequisites.missingPostNotificationPermission -> {
                    requestNotificationListenerAfterPostPermission =
                        prerequisites.missingNotificationListenerPermission
                    appNotificationSettingsLauncher.launch(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    )
                }
                prerequisites.missingNotificationListenerPermission -> {
                    notificationListenerSettingsLauncher.launch(
                        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                    )
                }
                else -> inspectFocusNotificationPrerequisites(false)
            }
        },
    )

    val tabs = spec.tabs
    val listState = rememberLazyListState()
    val pagerState = rememberPagerState(initialPage = initialTab.coerceIn(0, tabs.lastIndex)) { tabs.size }
    val tabsHeader = rememberPinnedHeaderState(key = "aod_tabs")
    // 分页至少填满吸顶头以下的区域：头停住时切到较短的一页，列表不会被拉回。
    val pagesMinHeight = rememberPinnedHeaderContentMinHeight(tabsHeader, listState)
    val textSizeActions = AodTextSizeActions(
        onMainClick = { showMainTextSizeDialog = true },
        onBackingClick = { showBackingTextSizeDialog = true },
        onTranslationClick = { showTranslationTextSizeDialog = true },
        onSongInfoClick = { showSongInfoTextSizeDialog = true },
    )

    // 标签栏和预览是同一个吸顶头，滚动时一起停在顶栏下方（与媒体通知卡片一致）。
    XposedLyricSettingPage(
        title = stringResource(spec.titleRes),
        listState = listState,
        pinnedHeader = tabsHeader,
    ) {
        pinnedHeader(tabsHeader, listState) {
            Column {
                SwipeableSegmentedTabs(
                    labels = tabs.map { stringResource(it.label) },
                    pagerState = pagerState,
                    modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp),
                )
                AodPreview(state)
            }
        }
        item(key = "aod_pages") {
            AdaptiveHeightHorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxWidth(),
                minHeight = pagesMinHeight,
            ) { page ->
                AodSettingsTabContent(
                    tab = tabs[page],
                    state = state,
                    textSizeActions = textSizeActions,
                    onSongInfoDisplayStyleSelected = { style ->
                        if (style == RootConstants.AOD_SONG_INFO_DISPLAY_STYLE_FOCUS_NOTIFICATION) {
                            inspectFocusNotificationPrerequisites(true)
                        }
                    },
                )
            }
        }
    }
}
