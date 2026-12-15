package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.aod

import android.Manifest
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.lyric.AppleLyricsBlurPolicy
import com.juren233.hyperlyricsenhanced.service.LiveLyricService
import com.juren233.hyperlyricsenhanced.ui.component.FloatRangeInputDialog
import com.juren233.hyperlyricsenhanced.ui.component.NumberInputDialog
import com.juren233.hyperlyricsenhanced.ui.component.NumberRangeInputDialog
import com.juren233.hyperlyricsenhanced.ui.component.SimpleDialog
import com.juren233.hyperlyricsenhanced.ui.component.SwipeableSegmentedTabs
import com.juren233.hyperlyricsenhanced.ui.component.TopBarTabsContentSpacing
import com.juren233.hyperlyricsenhanced.ui.component.topBarBottomContent
import com.juren233.hyperlyricsenhanced.ui.navigation.LocalNavigator
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.common.rememberHookConfigSaver
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.common.rememberHookPrefs
import com.juren233.hyperlyricsenhanced.ui.search.SettingsLocateEffect
import com.juren233.hyperlyricsenhanced.ui.search.SettingsTab
import com.juren233.hyperlyricsenhanced.ui.search.SettingsTabLocateEffect
import com.juren233.hyperlyricsenhanced.ui.utils.BlurredBar
import com.juren233.hyperlyricsenhanced.ui.utils.LocalPageBlurBackdrop
import com.juren233.hyperlyricsenhanced.ui.utils.pageScrollModifiers
import com.juren233.hyperlyricsenhanced.ui.utils.rememberBlurBackdrop
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.theme.MiuixTheme

private data class FocusNotificationPrerequisites(
    val missingPostNotificationPermission: Boolean,
    val missingNotificationListenerPermission: Boolean,
    val showWhitelistReminder: Boolean,
) {
    val hasMissingItems: Boolean
        get() = missingPostNotificationPermission ||
            missingNotificationListenerPermission
}

/** 各标签页列表的测试标签。 */
internal fun aodTabListTestTag(tab: AodSettingsTab): String = "aod_tab_${tab.name}"

@Composable
fun LockScreenAodSettingsPage(initialTab: Int = 0) {
    AodSettingsPage(spec = AodSettingsSpec.LockScreen, initialTab = initialTab)
}

@Composable
fun ClassicAodSettingsPage(initialTab: Int = 0) {
    AodSettingsPage(spec = AodSettingsSpec.Classic, initialTab = initialTab)
}

/**
 * 锁屏 AOD / 自定义 AOD 共用的设置页：标签栏和实时预览固定在顶栏下方，下面按标签
 * 「动态效果 → 歌词 → 歌曲信息（仅自定义 AOD）→ 播放」分页且各自记住滚动位置。[initialTab] 只给预览渲染用。
 */
@Composable
private fun AodSettingsPage(spec: AodSettingsSpec, initialTab: Int = 0) {
    val context = LocalContext.current
    val prefs = rememberHookPrefs()
    val saveConfig = rememberHookConfigSaver(prefs)
    val state = remember(spec, prefs) { AodSettingsState(spec, prefs, saveConfig) }
    DisposableEffect(prefs, state) {
        state.refreshStandbyNotificationWhitelist(prefs)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { sharedPrefs, key ->
            if (key == spec.standbyNotificationWhitelistKey) {
                state.refreshStandbyNotificationWhitelist(sharedPrefs)
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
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
    var showStandbyBlurValuesDialog by remember { mutableStateOf(false) }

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
    FloatRangeInputDialog(
        show = showStandbyBlurValuesDialog &&
            state.spec.hasStyleSelector &&
            state.standbyBlurEffect == AppleLyricsBlurPolicy.NATIVE,
        title = stringResource(R.string.title_apple_music_lyrics_blur_custom_values),
        minLabel = stringResource(
            R.string.label_apple_music_lyrics_blur_min_value,
            "dp",
            RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_NATIVE_BLUR_MIN_RADIUS_DP,
            RootConstants.MIN_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_RADIUS_DP,
            RootConstants.MAX_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_RADIUS_DP,
        ),
        maxLabel = stringResource(
            R.string.label_apple_music_lyrics_blur_max_value,
            "dp",
            RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_NATIVE_BLUR_MAX_RADIUS_DP,
            RootConstants.MIN_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_RADIUS_DP,
            RootConstants.MAX_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_RADIUS_DP,
        ),
        initialMinValue = state.standbyNativeBlurMinRadiusDp,
        initialMaxValue = state.standbyNativeBlurMaxRadiusDp,
        allowedMin = RootConstants.MIN_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_RADIUS_DP,
        allowedMax = RootConstants.MAX_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_RADIUS_DP,
        onDismiss = { showStandbyBlurValuesDialog = false },
        onConfirm = state::updateStandbyNativeBlurRadiusRange,
    )
    NumberRangeInputDialog(
        show = showStandbyBlurValuesDialog &&
            state.spec.hasStyleSelector &&
            state.standbyBlurEffect == AppleLyricsBlurPolicy.ADVANCED_MATERIAL,
        title = stringResource(R.string.title_apple_music_lyrics_blur_custom_values),
        minLabel = stringResource(
            R.string.label_apple_music_lyrics_blur_min_value,
            "px",
            RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_ADVANCED_BLUR_MIN_RADIUS_PX,
            RootConstants.MIN_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_RADIUS_PX,
            RootConstants.MAX_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_RADIUS_PX,
        ),
        maxLabel = stringResource(
            R.string.label_apple_music_lyrics_blur_max_value,
            "px",
            RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_ADVANCED_BLUR_MAX_RADIUS_PX,
            RootConstants.MIN_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_RADIUS_PX,
            RootConstants.MAX_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_RADIUS_PX,
        ),
        initialMinValue = state.standbyAdvancedBlurMinRadiusPx,
        initialMaxValue = state.standbyAdvancedBlurMaxRadiusPx,
        allowedMin = RootConstants.MIN_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_RADIUS_PX,
        allowedMax = RootConstants.MAX_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_RADIUS_PX,
        onDismiss = { showStandbyBlurValuesDialog = false },
        onConfirm = state::updateStandbyAdvancedBlurRadiusRange,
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

    val navigator = LocalNavigator.current
    val backdrop = rememberBlurBackdrop()
    val blurActive = backdrop != null
    val barColor = if (blurActive) Color.Transparent else MiuixTheme.colorScheme.surface
    val topAppBarScrollBehavior = MiuixScrollBehavior()
    val tabs = spec.tabs
    val pagerState = rememberPagerState(initialPage = initialTab.coerceIn(0, tabs.lastIndex)) { tabs.size }
    SettingsTabLocateEffect(pagerState)
    // 每个标签各自记住滚动位置。
    val listStates = tabs.map { tab -> key(tab) { rememberLazyListState() } }
    val textSizeActions = AodTextSizeActions(
        onMainClick = { showMainTextSizeDialog = true },
        onBackingClick = { showBackingTextSizeDialog = true },
        onTranslationClick = { showTranslationTextSizeDialog = true },
        onSongInfoClick = { showSongInfoTextSizeDialog = true },
    )

    // 标签栏和实时预览固定在顶栏 bottomContent 里，各标签页拥有独立 LazyColumn，避免横向切页时互相拉回顶部。
    Scaffold(
        topBar = {
            BlurredBar(backdrop, blurActive) {
                TopAppBar(
                    color = barColor,
                    title = stringResource(spec.titleRes),
                    scrollBehavior = topAppBarScrollBehavior,
                    navigationIcon = {
                        IconButton(onClick = { navigator.pop() }) {
                            Icon(
                                imageVector = MiuixIcons.Back,
                                contentDescription = stringResource(R.string.back),
                            )
                        }
                    },
                    bottomContent = {
                        Column(modifier = Modifier.topBarBottomContent()) {
                            SwipeableSegmentedTabs(
                                labels = tabs.map { stringResource(it.label) },
                                pagerState = pagerState,
                                modifier = Modifier.padding(bottom = 12.dp),
                            )
                            AodPreview(state = state, modifier = Modifier.fillMaxWidth())
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        val top = innerPadding.calculateTopPadding()
        val bottom = innerPadding.calculateBottomPadding()
        val contentPadding = remember(top, bottom) {
            PaddingValues(top = top + TopBarTabsContentSpacing, bottom = bottom + 16.dp)
        }
        CompositionLocalProvider(LocalPageBlurBackdrop provides backdrop) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier),
            ) {
                HorizontalPager(
                    state = pagerState,
                    verticalAlignment = Alignment.Top,
                    modifier = Modifier.fillMaxSize(),
                ) { page ->
                    val tab = tabs[page]
                    SettingsTab(page) {
                        SettingsLocateEffect(listStates[page])
                        LazyColumn(
                            state = listStates[page],
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag(aodTabListTestTag(tab))
                                .pageScrollModifiers(
                                    enableScrollEndHaptic = true,
                                    showTopAppBar = true,
                                    topAppBarScrollBehavior = topAppBarScrollBehavior,
                                ),
                            contentPadding = contentPadding,
                        ) {
                            aodSettingsTabContent(
                                tab = tab,
                                state = state,
                                textSizeActions = textSizeActions,
                                onSongInfoDisplayStyleSelected = { style ->
                                    if (style == RootConstants.AOD_SONG_INFO_DISPLAY_STYLE_FOCUS_NOTIFICATION) {
                                        inspectFocusNotificationPrerequisites(true)
                                    }
                                },
                                onStandbyBlurValuesClick = { showStandbyBlurValuesDialog = true },
                            )
                        }
                    }
                }
            }
        }
    }
}
