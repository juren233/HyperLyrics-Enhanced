package com.juren233.hyperlyricsenhanced.ui.page.hooksettings

import com.juren233.hyperlyricsenhanced.common.coroutines.ModuleDispatchers
import com.juren233.hyperlyricsenhanced.ui.component.SectionEnter
import com.juren233.hyperlyricsenhanced.ui.component.SectionExit
import com.juren233.hyperlyricsenhanced.common.FloatPreferences
import android.content.SharedPreferences
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.FeatureEntryConfig
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderRepository
import com.juren233.hyperlyricsenhanced.ui.component.AdaptiveHeightHorizontalPager
import com.juren233.hyperlyricsenhanced.ui.component.AppSettingsIconButton
import com.juren233.hyperlyricsenhanced.ui.component.CustomFontColorPreview
import com.juren233.hyperlyricsenhanced.ui.component.FloatRangeInputDialog
import com.juren233.hyperlyricsenhanced.ui.component.HeroCard
import com.juren233.hyperlyricsenhanced.ui.component.HeroTone
import com.juren233.hyperlyricsenhanced.ui.component.NumberRangeInputDialog
import com.juren233.hyperlyricsenhanced.ui.component.StatusGlyphs
import com.juren233.hyperlyricsenhanced.ui.component.SuperSwitchPreference
import com.juren233.hyperlyricsenhanced.ui.component.SwipeableSegmentedTabs
import com.juren233.hyperlyricsenhanced.ui.component.WarningStatusGlyph
import com.juren233.hyperlyricsenhanced.ui.component.pinnedHeader
import com.juren233.hyperlyricsenhanced.ui.search.PullDownSearchHost
import com.juren233.hyperlyricsenhanced.ui.component.rememberPinnedHeaderContentMinHeight
import com.juren233.hyperlyricsenhanced.ui.component.rememberPinnedHeaderState
import com.juren233.hyperlyricsenhanced.ui.component.settingsCard
import com.juren233.hyperlyricsenhanced.ui.component.settingsHeroCard
import com.juren233.hyperlyricsenhanced.ui.navigation.LocalNavigator
import com.juren233.hyperlyricsenhanced.ui.navigation.Route
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.common.XposedLyricSettingPage
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.common.rememberHookConfigSaver
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.common.rememberHookPrefs
import com.juren233.hyperlyricsenhanced.ui.search.SettingsTabLocateEffect
import com.juren233.hyperlyricsenhanced.ui.utils.pageScrollModifiers
import com.juren233.hyperlyricsenhanced.utils.AmPlusPlusConflictStore
import com.juren233.hyperlyricsenhanced.utils.LsposedManagerLauncher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.icon.extended.Refresh
import top.yukonga.miuix.kmp.icon.extended.Music
import com.juren233.hyperlyricsenhanced.ui.component.preference.ArrowPreference
import com.juren233.hyperlyricsenhanced.ui.component.preference.LyricsBlurRangeValue
import com.juren233.hyperlyricsenhanced.ui.component.preference.OverlayDropdownPreference
import com.juren233.hyperlyricsenhanced.ui.component.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

private enum class AppleMusicPluginGate { Loading, Missing, Disabled, Ready }

/** 本页设置的分类标签，顺序即标签与分页的顺序。 */
internal enum class AppleMusicSettingsTab(@param:StringRes val label: Int) {
    Lyrics(R.string.tab_apple_music_lyrics),
    Language(R.string.tab_apple_music_language),
    Playback(R.string.tab_apple_music_playback),
    Features(R.string.tab_apple_music_features),
}

@Composable
fun AppleMusicOptimizationPage(
    outerPadding: PaddingValues = PaddingValues(),
    showNavigationIcon: Boolean = true,
    embeddedInMainPage: Boolean = false,
    collapseTitleToAppName: Boolean = false,
    showRefreshAction: Boolean = false,
    onRefreshClick: () -> Unit = {},
    onAppSettingsClick: () -> Unit = {},
    pullDownSearch: PullDownSearchHost? = null,
) {
    val context = LocalContext.current
    val navigator = LocalNavigator.current
    val coroutineScope = rememberCoroutineScope()
    val amPlusPlusConflict = AmPlusPlusConflictStore.state.active
    val isXiaomiDevice = remember { FeatureEntryConfig.isXiaomiOrRedmiDevice() }
    LifecycleResumeEffect(Unit) {
        AmPlusPlusConflictStore.refresh(context, force = true)
        onPauseOrDispose { }
    }
    if (amPlusPlusConflict) {
        val hasTopActions = embeddedInMainPage || showNavigationIcon || showRefreshAction
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                if (hasTopActions) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        when {
                            embeddedInMainPage -> AppSettingsIconButton(onClick = onAppSettingsClick)
                            showNavigationIcon -> IconButton(onClick = { navigator.pop() }) {
                                Icon(
                                    imageVector = MiuixIcons.Back,
                                    contentDescription = stringResource(id = R.string.back),
                                )
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        if (showRefreshAction) {
                            IconButton(onClick = onRefreshClick) {
                                Icon(
                                    imageVector = MiuixIcons.Refresh,
                                    contentDescription = stringResource(R.string.title_one_tap_refresh),
                                    modifier = Modifier.size(26.dp),
                                )
                            }
                        }
                    }
                }
            },
        ) { innerPadding ->
            val topPadding = if (hasTopActions) {
                innerPadding.calculateTopPadding() + 12.dp
            } else {
                innerPadding.calculateTopPadding() + 36.dp
            }
            val bottomPadding = innerPadding.calculateBottomPadding() +
                outerPadding.calculateBottomPadding() + 24.dp
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .pageScrollModifiers(
                        enableScrollEndHaptic = true,
                        showTopAppBar = false,
                        topAppBarScrollBehavior = MiuixScrollBehavior(),
                    ),
                contentPadding = PaddingValues(top = topPadding, bottom = bottomPadding),
            ) {
                item(key = "apple_music_am_plus_plus_warning") {
                    AppleMusicAmPlusPlusWarningContent(
                        isXiaomiDevice = isXiaomiDevice,
                        onOpenLsposedClick = {
                            coroutineScope.launch {
                                if (!LsposedManagerLauncher.open(context)) {
                                    Toast.makeText(
                                        context,
                                        R.string.toast_open_lsposed_manager_failed,
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            }
                        },
                    )
                }
            }
        }
        return
    }
    val prefs = rememberHookPrefs()
    val saveConfig = rememberHookConfigSaver(prefs)
    var lyricSource by remember {
        mutableStateOf(
            prefs.getString(
                RootConstants.KEY_HOOK_LYRIC_SOURCE,
                RootConstants.DEFAULT_HOOK_LYRIC_SOURCE,
            ) ?: RootConstants.DEFAULT_HOOK_LYRIC_SOURCE
        )
    }
    var pluginGate by remember { mutableStateOf(AppleMusicPluginGate.Loading) }
    var pluginVersionName by remember { mutableStateOf<String?>(null) }
    // 插件目录里比已装版本新的兼容版本名，与 Lyricon 配置页的更新按钮同一判断（OfficialProviderItem.updateAvailable）。
    // 有可用更新时非空；目录未给版本名时 versionName 为空，显示时再取「未知」，随配置变化正确解析。
    var pluginUpdate by remember { mutableStateOf<AppleMusicPluginUpdate?>(null) }
    val refreshPluginGate: () -> Unit = {
        coroutineScope.launch {
            val item = withContext(ModuleDispatchers.IO) {
                OfficialProviderRepository.loadInstalledItems(context)
                    .firstOrNull {
                        it.catalog.id == OfficialProviderCatalog.APPLE_MUSIC_PLUGIN_ID
                    }
            }
            pluginVersionName = item?.displayVersionName
            pluginGate = when {
                item == null -> AppleMusicPluginGate.Missing
                !item.enabled -> AppleMusicPluginGate.Disabled
                else -> AppleMusicPluginGate.Ready
            }
            if (item == null) {
                pluginUpdate = null
                return@launch
            }
            // 读插件目录（联网，失败时回退本地缓存）；不读目标进程状态，避免触发 root 授权。
            val catalogItem = withContext(ModuleDispatchers.IO) {
                runCatching {
                    OfficialProviderRepository.loadItems(context, includeTargetState = false)
                        .firstOrNull { it.catalog.id == OfficialProviderCatalog.APPLE_MUSIC_PLUGIN_ID }
                }.getOrNull()
            }
            pluginUpdate = catalogItem
                ?.takeIf { it.updateAvailable }
                ?.let { AppleMusicPluginUpdate(versionName = it.updateVersionName) }
        }
    }
    LaunchedEffect(Unit) { refreshPluginGate() }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                RootConstants.KEY_HOOK_LYRIC_SOURCE -> {
                    lyricSource = prefs.getString(
                        RootConstants.KEY_HOOK_LYRIC_SOURCE,
                        RootConstants.DEFAULT_HOOK_LYRIC_SOURCE,
                    ) ?: RootConstants.DEFAULT_HOOK_LYRIC_SOURCE
                }
                OfficialProviderCatalog.installedVersionKey(
                    OfficialProviderCatalog.APPLE_MUSIC_PLUGIN_ID,
                ),
                OfficialProviderCatalog.enabledKey(
                    OfficialProviderCatalog.APPLE_MUSIC_PLUGIN_ID,
                ),
                OfficialProviderCatalog.removedKey(
                    OfficialProviderCatalog.APPLE_MUSIC_PLUGIN_ID,
                ) -> refreshPluginGate()
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val lyricSourceReady = lyricSource == "lyricon"
    val featuresEnabled = pluginGate == AppleMusicPluginGate.Ready && lyricSourceReady
    val requirementNotice = when {
        !lyricSourceReady -> R.string.apple_music_optimization_notice_lyric_source
        pluginGate == AppleMusicPluginGate.Missing ->
            R.string.apple_music_optimization_notice_add_provider
        pluginGate == AppleMusicPluginGate.Disabled ->
            R.string.apple_music_optimization_notice_enable_provider
        else -> null
    }
    val listState = rememberLazyListState()
    val noticeVisible = requirementNotice != null
    LaunchedEffect(noticeVisible) {
        if (noticeVisible) listState.animateScrollToItem(0)
    }
    var forceCellularDataEntry by remember {
        mutableStateOf(
            prefs.getBoolean(
                RootConstants.KEY_HOOK_APPLE_MUSIC_FORCE_CELLULAR_DATA_ENTRY,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_FORCE_CELLULAR_DATA_ENTRY,
            )
        )
    }
    var contentUiLanguage by remember {
        mutableIntStateOf(
            prefs.getInt(
                RootConstants.KEY_HOOK_APPLE_MUSIC_CONTENT_UI_LANGUAGE,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_CONTENT_UI_LANGUAGE,
            ).coerceIn(
                RootConstants.APPLE_MUSIC_CONTENT_UI_LANGUAGE_NONE,
                RootConstants.APPLE_MUSIC_CONTENT_UI_LANGUAGE_JA_JP,
            )
        )
    }
    var overrideAccountLanguage by remember {
        mutableStateOf(
            prefs.getBoolean(
                RootConstants.KEY_HOOK_APPLE_MUSIC_OVERRIDE_ACCOUNT_LANGUAGE,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_OVERRIDE_ACCOUNT_LANGUAGE,
            )
        )
    }
    var localizedMetadataCache by remember {
        mutableStateOf(
            prefs.getBoolean(
                RootConstants.KEY_HOOK_APPLE_MUSIC_LOCALIZED_METADATA_CACHE,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_LOCALIZED_METADATA_CACHE,
            )
        )
    }
    var restoreCjkOriginalMetadata by remember {
        mutableStateOf(
            prefs.getBoolean(
                RootConstants.KEY_HOOK_APPLE_MUSIC_RESTORE_CJK_ORIGINAL_METADATA,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_RESTORE_CJK_ORIGINAL_METADATA,
            )
        )
    }
    var notificationOpenFullPlayer by remember {
        mutableStateOf(
            prefs.getBoolean(
                RootConstants.KEY_HOOK_APPLE_MUSIC_NOTIFICATION_OPEN_FULL_PLAYER,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_NOTIFICATION_OPEN_FULL_PLAYER,
            )
        )
    }
    var lyricsImageExport by remember {
        mutableStateOf(
            prefs.getBoolean(
                RootConstants.KEY_HOOK_APPLE_MUSIC_LYRICS_IMAGE_EXPORT,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_LYRICS_IMAGE_EXPORT,
            )
        )
    }
    var lyricsImageBackground by remember {
        mutableIntStateOf(
            prefs.getInt(
                RootConstants.KEY_HOOK_APPLE_MUSIC_LYRICS_IMAGE_BACKGROUND,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_LYRICS_IMAGE_BACKGROUND,
            )
        )
    }
    var lyricsImageBackgroundColor by remember {
        mutableIntStateOf(
            prefs.getInt(
                RootConstants.KEY_HOOK_APPLE_MUSIC_LYRICS_IMAGE_BACKGROUND_COLOR,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_LYRICS_IMAGE_BACKGROUND_COLOR,
            )
        )
    }
    var lyricsImageQrCode by remember {
        mutableStateOf(
            prefs.getBoolean(
                RootConstants.KEY_HOOK_APPLE_MUSIC_LYRICS_IMAGE_QR_CODE,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_LYRICS_IMAGE_QR_CODE,
            )
        )
    }
    // Edited on its own page; keeps the swatch here current when coming back.
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == RootConstants.KEY_HOOK_APPLE_MUSIC_LYRICS_IMAGE_BACKGROUND_COLOR) {
                lyricsImageBackgroundColor = prefs.getInt(
                    RootConstants.KEY_HOOK_APPLE_MUSIC_LYRICS_IMAGE_BACKGROUND_COLOR,
                    RootConstants.DEFAULT_HOOK_APPLE_MUSIC_LYRICS_IMAGE_BACKGROUND_COLOR,
                )
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    var volumeBalance by remember {
        mutableStateOf(
            prefs.getBoolean(
                RootConstants.KEY_HOOK_APPLE_MUSIC_VOLUME_BALANCE,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_VOLUME_BALANCE,
            )
        )
    }
    var preventNetworkAutoSkip by remember {
        mutableStateOf(
            prefs.getBoolean(
                RootConstants.KEY_HOOK_APPLE_MUSIC_PREVENT_NETWORK_AUTO_SKIP,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_PREVENT_NETWORK_AUTO_SKIP,
            )
        )
    }
    var simplifyTraditionalLyrics by remember {
        mutableStateOf(
            prefs.getBoolean(
                RootConstants.KEY_HOOK_APPLE_MUSIC_SIMPLIFY_TRADITIONAL_CONTENT,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_SIMPLIFY_TRADITIONAL_CONTENT,
            )
        )
    }
    var nativeOnlineTranslation by remember {
        mutableStateOf(
            prefs.getBoolean(
                RootConstants.KEY_HOOK_APPLE_MUSIC_NATIVE_ONLINE_TRANSLATION,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_NATIVE_ONLINE_TRANSLATION,
            )
        )
    }
    var fillMissingLyrics by remember {
        mutableStateOf(
            prefs.getBoolean(
                RootConstants.KEY_HOOK_APPLE_MUSIC_FILL_MISSING_LYRICS,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_FILL_MISSING_LYRICS,
            )
        )
    }
    var hideMandarinPinyin by remember {
        mutableStateOf(
            prefs.getBoolean(
                RootConstants.KEY_HOOK_APPLE_MUSIC_HIDE_MANDARIN_PINYIN,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_HIDE_MANDARIN_PINYIN,
            )
        )
    }
    var alwaysShowSourceSwitch by remember {
        mutableStateOf(
            prefs.getBoolean(
                RootConstants.KEY_HOOK_APPLE_MUSIC_ALWAYS_SHOW_SOURCE_SWITCH,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_ALWAYS_SHOW_SOURCE_SWITCH,
            )
        )
    }
    var sourceSearchTiming by remember {
        mutableIntStateOf(
            prefs.getInt(
                RootConstants.KEY_HOOK_APPLE_MUSIC_SOURCE_SEARCH_TIMING,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_SOURCE_SEARCH_TIMING,
            ).coerceIn(
                RootConstants.APPLE_MUSIC_SOURCE_SEARCH_TIMING_ON_DIALOG_OPEN,
                RootConstants.APPLE_MUSIC_SOURCE_SEARCH_TIMING_ON_PLAYBACK_START,
            )
        )
    }
    var lineToWordSourceMode by remember {
        mutableIntStateOf(
            prefs.getInt(
                RootConstants.KEY_HOOK_APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE,
            ).coerceIn(
                RootConstants.APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE_OFF,
                RootConstants.APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE_ALL,
            )
        )
    }
    var lyricsBlurEffect by remember {
        mutableIntStateOf(
            prefs.getInt(
                RootConstants.KEY_HOOK_APPLE_MUSIC_LYRICS_BLUR_EFFECT,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_LYRICS_BLUR_EFFECT,
            ).coerceIn(
                RootConstants.APPLE_MUSIC_LYRICS_BLUR_EFFECT_OFF,
                RootConstants.APPLE_MUSIC_LYRICS_BLUR_EFFECT_ADVANCED_MATERIAL,
            )
        )
    }
    var lyricsBlurAnimation by remember {
        mutableStateOf(
            prefs.getBoolean(
                RootConstants.KEY_HOOK_APPLE_MUSIC_LYRICS_BLUR_ANIMATION,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_LYRICS_BLUR_ANIMATION,
            )
        )
    }
    var completeCjkLyricsHighlight by remember {
        mutableStateOf(
            prefs.getBoolean(
                RootConstants.KEY_HOOK_APPLE_MUSIC_COMPLETE_CJK_LYRICS_HIGHLIGHT,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_COMPLETE_CJK_LYRICS_HIGHLIGHT,
            )
        )
    }
    var lyricsHighlightHdr by remember {
        mutableStateOf(
            prefs.getBoolean(
                RootConstants.KEY_HOOK_APPLE_MUSIC_LYRICS_HIGHLIGHT_HDR,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_LYRICS_HIGHLIGHT_HDR,
            )
        )
    }
    val initialNativeLyricsBlurRadiusRange = remember(prefs) {
        val configuredMin = FloatPreferences.read(prefs, 
            RootConstants.KEY_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_MIN_RADIUS_DP,
            RootConstants.DEFAULT_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_MIN_RADIUS_DP,
        ).coerceIn(
            RootConstants.MIN_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_RADIUS_DP,
            RootConstants.MAX_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_RADIUS_DP,
        )
        val configuredMax = FloatPreferences.read(prefs, 
            RootConstants.KEY_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_MAX_RADIUS_DP,
            RootConstants.DEFAULT_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_MAX_RADIUS_DP,
        ).coerceIn(
            RootConstants.MIN_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_RADIUS_DP,
            RootConstants.MAX_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_RADIUS_DP,
        )
        minOf(configuredMin, configuredMax) to maxOf(configuredMin, configuredMax)
    }
    var nativeLyricsBlurMinRadiusDp by remember {
        mutableFloatStateOf(initialNativeLyricsBlurRadiusRange.first)
    }
    var nativeLyricsBlurMaxRadiusDp by remember {
        mutableFloatStateOf(initialNativeLyricsBlurRadiusRange.second)
    }
    val initialAdvancedLyricsBlurRadiusRange = remember(prefs) {
        val configuredMin = prefs.getInt(
            RootConstants.KEY_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_MIN_RADIUS_PX,
            RootConstants.DEFAULT_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_MIN_RADIUS_PX,
        ).coerceIn(
            RootConstants.MIN_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_RADIUS_PX,
            RootConstants.MAX_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_RADIUS_PX,
        )
        val configuredMax = prefs.getInt(
            RootConstants.KEY_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_MAX_RADIUS_PX,
            RootConstants.DEFAULT_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_MAX_RADIUS_PX,
        ).coerceIn(
            RootConstants.MIN_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_RADIUS_PX,
            RootConstants.MAX_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_RADIUS_PX,
        )
        minOf(configuredMin, configuredMax) to maxOf(configuredMin, configuredMax)
    }
    var advancedLyricsBlurMinRadiusPx by remember {
        mutableIntStateOf(initialAdvancedLyricsBlurRadiusRange.first)
    }
    var advancedLyricsBlurMaxRadiusPx by remember {
        mutableIntStateOf(initialAdvancedLyricsBlurRadiusRange.second)
    }
    var showLyricsBlurValuesDialog by remember { mutableStateOf(false) }
    var followSystemFont by remember {
        mutableStateOf(
            prefs.getBoolean(
                RootConstants.KEY_HOOK_APPLE_MUSIC_FOLLOW_SYSTEM_FONT,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_FOLLOW_SYSTEM_FONT,
            )
        )
    }
    var followSystemFontWeight by remember {
        mutableStateOf(
            prefs.getBoolean(
                RootConstants.KEY_HOOK_APPLE_MUSIC_FOLLOW_SYSTEM_FONT_WEIGHT,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_FOLLOW_SYSTEM_FONT_WEIGHT,
            )
        )
    }
    val languageOptions = listOf(
        stringResource(R.string.option_apple_music_content_ui_language_none),
        stringResource(R.string.option_apple_music_content_ui_language_zh_hans_cn),
        stringResource(R.string.option_apple_music_content_ui_language_zh_hans_us),
        stringResource(R.string.option_apple_music_content_ui_language_zh_hant_hk),
        stringResource(R.string.option_apple_music_content_ui_language_zh_hant_tw),
        stringResource(R.string.option_apple_music_content_ui_language_ko_kr),
        stringResource(R.string.option_apple_music_content_ui_language_ja_jp),
    )
    val regionReplacementEnabled =
        contentUiLanguage != RootConstants.APPLE_MUSIC_CONTENT_UI_LANGUAGE_NONE &&
            overrideAccountLanguage
    val metadataLookupEnabled = regionReplacementEnabled || restoreCjkOriginalMetadata
    val sourceSearchTimingOptions = listOf(
        stringResource(R.string.option_apple_music_source_search_timing_on_dialog_open),
        stringResource(R.string.option_apple_music_source_search_timing_on_playback_start),
    )
    val lineToWordSourceModeOptions = listOf(
        stringResource(R.string.option_apple_music_line_to_word_source_mode_off),
        stringResource(R.string.option_apple_music_line_to_word_source_mode_ttml_only),
        stringResource(R.string.option_apple_music_line_to_word_source_mode_all),
    )
    val lyricsBlurEffectOptions = listOf(
        stringResource(R.string.option_apple_music_lyrics_blur_effect_off),
        stringResource(R.string.option_apple_music_lyrics_blur_effect_native),
        stringResource(R.string.option_apple_music_lyrics_blur_effect_advanced_material),
    )

    FloatRangeInputDialog(
        show = showLyricsBlurValuesDialog &&
            lyricsBlurEffect == RootConstants.APPLE_MUSIC_LYRICS_BLUR_EFFECT_NATIVE,
        title = stringResource(R.string.title_apple_music_lyrics_blur_custom_values),
        minLabel = stringResource(
            R.string.label_apple_music_lyrics_blur_min_value,
            "dp",
            RootConstants.DEFAULT_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_MIN_RADIUS_DP,
            RootConstants.MIN_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_RADIUS_DP,
            RootConstants.MAX_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_RADIUS_DP,
        ),
        maxLabel = stringResource(
            R.string.label_apple_music_lyrics_blur_max_value,
            "dp",
            RootConstants.DEFAULT_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_MAX_RADIUS_DP,
            RootConstants.MIN_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_RADIUS_DP,
            RootConstants.MAX_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_RADIUS_DP,
        ),
        initialMinValue = nativeLyricsBlurMinRadiusDp,
        initialMaxValue = nativeLyricsBlurMaxRadiusDp,
        allowedMin = RootConstants.MIN_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_RADIUS_DP,
        allowedMax = RootConstants.MAX_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_RADIUS_DP,
        onDismiss = { showLyricsBlurValuesDialog = false },
        onConfirm = { minRadiusDp, maxRadiusDp ->
            nativeLyricsBlurMinRadiusDp = minRadiusDp
            nativeLyricsBlurMaxRadiusDp = maxRadiusDp
            saveConfig(
                RootConstants.KEY_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_MIN_RADIUS_DP,
                minRadiusDp,
            )
            saveConfig(
                RootConstants.KEY_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_MAX_RADIUS_DP,
                maxRadiusDp,
            )
        },
    )
    NumberRangeInputDialog(
        show = showLyricsBlurValuesDialog &&
            lyricsBlurEffect ==
                RootConstants.APPLE_MUSIC_LYRICS_BLUR_EFFECT_ADVANCED_MATERIAL,
        title = stringResource(R.string.title_apple_music_lyrics_blur_custom_values),
        minLabel = stringResource(
            R.string.label_apple_music_lyrics_blur_min_value,
            "px",
            RootConstants.DEFAULT_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_MIN_RADIUS_PX,
            RootConstants.MIN_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_RADIUS_PX,
            RootConstants.MAX_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_RADIUS_PX,
        ),
        maxLabel = stringResource(
            R.string.label_apple_music_lyrics_blur_max_value,
            "px",
            RootConstants.DEFAULT_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_MAX_RADIUS_PX,
            RootConstants.MIN_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_RADIUS_PX,
            RootConstants.MAX_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_RADIUS_PX,
        ),
        initialMinValue = advancedLyricsBlurMinRadiusPx,
        initialMaxValue = advancedLyricsBlurMaxRadiusPx,
        allowedMin = RootConstants.MIN_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_RADIUS_PX,
        allowedMax = RootConstants.MAX_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_RADIUS_PX,
        onDismiss = { showLyricsBlurValuesDialog = false },
        onConfirm = { minRadiusPx, maxRadiusPx ->
            advancedLyricsBlurMinRadiusPx = minRadiusPx
            advancedLyricsBlurMaxRadiusPx = maxRadiusPx
            saveConfig(
                RootConstants.KEY_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_MIN_RADIUS_PX,
                minRadiusPx,
            )
            saveConfig(
                RootConstants.KEY_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_MAX_RADIUS_PX,
                maxRadiusPx,
            )
        },
    )

    val lyricsImageBackgroundOptions = listOf(
        stringResource(R.string.option_apple_music_lyrics_image_background_cover_blur),
        stringResource(R.string.option_apple_music_lyrics_image_background_cover_color),
        stringResource(R.string.option_apple_music_lyrics_image_background_custom_color),
        stringResource(R.string.option_apple_music_lyrics_image_background_custom_image),
    )

    val tabPagerState = rememberPagerState { AppleMusicSettingsTab.entries.size }
    SettingsTabLocateEffect(tabPagerState)
    val tabsHeader = rememberPinnedHeaderState(key = "apple_music_tabs")
    // 分页至少填满标签栏以下的区域：标签栏停住时切到较短的分类，列表不会被拉回、标签栏不会被顶开。
    val tabPagesMinHeight = rememberPinnedHeaderContentMinHeight(tabsHeader, listState)

    XposedLyricSettingPage(
        title = stringResource(R.string.title_apple_music_optimization_page),
        subtitle = stringResource(R.string.summary_apple_music_optimization_page),
        outerPadding = outerPadding,
        showNavigationIcon = showNavigationIcon,
        listState = listState,
        pinnedHeader = tabsHeader,
        // 仅当本页作为主页面首页（主页被隐藏）时，标题收回顶栏后显示应用名；
        // 其余情况收回顶栏后显示短标题。
        collapsedTitle = if (collapseTitleToAppName) {
            stringResource(R.string.app_name)
        } else {
            stringResource(R.string.title_apple_music_collapsed)
        },
        pullDownSearch = if (embeddedInMainPage) pullDownSearch else null,
        // 内嵌在主页面且本页即首页（主页被隐藏）时，左上角提供应用设置入口；
        // 主页仍在时设置入口由主页提供，这里不重复显示。
        leadingContent = if (embeddedInMainPage) {
            { AppSettingsIconButton(onClick = onAppSettingsClick) }
        } else {
            null
        },
        // 主页隐藏时本页即首页，顶栏右侧同样提供一键刷新入口。
        trailingContent = if (showRefreshAction) {
            {
                IconButton(onClick = onRefreshClick) {
                    Icon(
                        imageVector = MiuixIcons.Refresh,
                        contentDescription = stringResource(R.string.title_one_tap_refresh),
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
        } else {
            null
        },
    ) {
        item(key = "apple_music_hero") {
            val ready = requirementNotice == null
            val updateVersion = pluginUpdate?.takeIf { ready }?.let {
                it.versionName ?: stringResource(R.string.unknown)
            }
            HeroCard(
                overline = "Apple Music",
                title = stringResource(
                    when {
                        !ready -> R.string.apple_music_hero_unavailable
                        updateVersion != null -> R.string.apple_music_hero_update_available
                        else -> R.string.apple_music_hero_ready
                    }
                ),
                subtitle = requirementNotice?.let { stringResource(it) }
                    ?: updateVersion?.let { stringResource(R.string.apple_music_hero_new_version, it) },
                // 插件版本放在头卡左下角。
                notes = listOfNotNull(
                    pluginVersionName?.let { stringResource(R.string.apple_music_hero_plugin_version, it) },
                ),
                // 就绪为绿色音符；插件未添加为红色错误；未选 Lyricon 歌词源或插件未开启为琥珀色警告。
                tone = when {
                    ready -> HeroTone.Success
                    lyricSourceReady && pluginGate == AppleMusicPluginGate.Missing -> HeroTone.Error
                    else -> HeroTone.Warning
                },
                decorationIcon = when {
                    ready -> MiuixIcons.Music
                    lyricSourceReady && pluginGate == AppleMusicPluginGate.Missing -> StatusGlyphs.Error
                    else -> StatusGlyphs.Warning
                },
                onClick = {
                    navigator.navigate(
                        if (lyricSourceReady) Route.LyricProvider else Route.LyricSettings
                    )
                },
                modifier = Modifier.settingsHeroCard(),
            )
        }
        // 分类标签滚动时固定在顶栏下方。
        pinnedHeader(tabsHeader, listState) {
            // 分类标签的滑块跟随下方分页实时移动，也可直接拖动或点按切换分类。
            SwipeableSegmentedTabs(
                labels = AppleMusicSettingsTab.entries.map { stringResource(it.label) },
                pagerState = tabPagerState,
                modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 12.dp),
            )
        }
        item(key = "apple_music_tab_pages") {
            AdaptiveHeightHorizontalPager(
                state = tabPagerState,
                modifier = Modifier.fillMaxWidth(),
                minHeight = tabPagesMinHeight,
            ) { page ->
                when (AppleMusicSettingsTab.entries[page]) {
                    AppleMusicSettingsTab.Lyrics -> Column {
                            SmallTitle(text = stringResource(R.string.title_apple_music_group_lyrics_content))
                            Card(modifier = Modifier.settingsCard()) {
                                // 开关只在开关处切换；点按该项其余位置进入「三方在线源配置」设置来源。
                                SuperSwitchPreference(
                                    enabled = featuresEnabled,
                                    title = stringResource(R.string.title_apple_music_fill_missing_lyrics),
                                    summary = stringResource(R.string.summary_apple_music_fill_missing_lyrics),
                                    checked = fillMissingLyrics,
                                    onCheckedChange = { enabled ->
                                        fillMissingLyrics = enabled
                                        saveConfig(RootConstants.KEY_HOOK_APPLE_MUSIC_FILL_MISSING_LYRICS, enabled)
                                    },
                                    onClick = { navigator.navigate(Route.OnlineTranslationSources) },
                                )
                                SwitchPreference(
                                    enabled = featuresEnabled,
                                    title = stringResource(R.string.title_apple_music_native_online_translation),
                                    summary = stringResource(R.string.summary_apple_music_native_online_translation),
                                    checked = nativeOnlineTranslation,
                                    onCheckedChange = { enabled ->
                                        nativeOnlineTranslation = enabled
                                        saveConfig(RootConstants.KEY_HOOK_APPLE_MUSIC_NATIVE_ONLINE_TRANSLATION, enabled)
                                    },
                                )
                                SwitchPreference(
                                    enabled = featuresEnabled,
                                    title = stringResource(
                                        R.string.title_apple_music_hide_mandarin_pinyin
                                    ),
                                    checked = hideMandarinPinyin,
                                    onCheckedChange = { enabled ->
                                        hideMandarinPinyin = enabled
                                        saveConfig(
                                            RootConstants.KEY_HOOK_APPLE_MUSIC_HIDE_MANDARIN_PINYIN,
                                            enabled,
                                        )
                                    },
                                )
                                OverlayDropdownPreference(
                                    enabled = featuresEnabled,
                                    title = stringResource(R.string.title_apple_music_line_to_word_lyrics),
                                    items = lineToWordSourceModeOptions,
                                    selectedIndex = lineToWordSourceMode,
                                    onSelectedIndexChange = { selected ->
                                        val value = selected.coerceIn(
                                            RootConstants.APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE_OFF,
                                            RootConstants.APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE_ALL,
                                        )
                                        lineToWordSourceMode = value
                                        saveConfig(
                                            RootConstants.KEY_HOOK_APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE,
                                            value,
                                        )
                                    },
                                )
                                SwitchPreference(
                                    enabled = featuresEnabled,
                                    title = stringResource(
                                        R.string.title_apple_music_always_show_source_switch
                                    ),
                                    checked = alwaysShowSourceSwitch,
                                    onCheckedChange = { enabled ->
                                        alwaysShowSourceSwitch = enabled
                                        saveConfig(
                                            RootConstants.KEY_HOOK_APPLE_MUSIC_ALWAYS_SHOW_SOURCE_SWITCH,
                                            enabled,
                                        )
                                    },
                                )
                                AnimatedVisibility(
                                    visible = alwaysShowSourceSwitch,
                                    enter = SectionEnter,
                                    exit = SectionExit,
                                ) {
                                    OverlayDropdownPreference(
                                        enabled = featuresEnabled,
                                        title = stringResource(R.string.title_apple_music_source_search_timing),
                                        items = sourceSearchTimingOptions,
                                        selectedIndex = sourceSearchTiming,
                                        onSelectedIndexChange = { selected ->
                                            val value = selected.coerceIn(
                                                RootConstants.APPLE_MUSIC_SOURCE_SEARCH_TIMING_ON_DIALOG_OPEN,
                                                RootConstants.APPLE_MUSIC_SOURCE_SEARCH_TIMING_ON_PLAYBACK_START,
                                            )
                                            sourceSearchTiming = value
                                            saveConfig(
                                                RootConstants.KEY_HOOK_APPLE_MUSIC_SOURCE_SEARCH_TIMING,
                                                value,
                                            )
                                        },
                                    )
                                }
                            }
                            SmallTitle(text = stringResource(R.string.title_apple_music_group_lyrics_display))
                            Card(modifier = Modifier.settingsCard()) {
                                OverlayDropdownPreference(
                                    enabled = featuresEnabled,
                                    title = stringResource(R.string.title_apple_music_lyrics_blur_effect),
                                    items = lyricsBlurEffectOptions,
                                    selectedIndex = lyricsBlurEffect,
                                    onSelectedIndexChange = { selected ->
                                        val value = selected.coerceIn(
                                            RootConstants.APPLE_MUSIC_LYRICS_BLUR_EFFECT_OFF,
                                            RootConstants.APPLE_MUSIC_LYRICS_BLUR_EFFECT_ADVANCED_MATERIAL,
                                        )
                                        lyricsBlurEffect = value
                                        saveConfig(
                                            RootConstants.KEY_HOOK_APPLE_MUSIC_LYRICS_BLUR_EFFECT,
                                            value,
                                        )
                                    },
                                )
                                AnimatedVisibility(
                                    visible = lyricsBlurEffect !=
                                        RootConstants.APPLE_MUSIC_LYRICS_BLUR_EFFECT_OFF,
                                    enter = SectionEnter,
                                    exit = SectionExit,
                                ) {
                                    ArrowPreference(
                                        enabled = featuresEnabled,
                                        title = stringResource(
                                            R.string.title_apple_music_lyrics_blur_custom_values
                                        ),
                                        endActions = {
                                            if (
                                                lyricsBlurEffect ==
                                                RootConstants.APPLE_MUSIC_LYRICS_BLUR_EFFECT_NATIVE
                                            ) {
                                                LyricsBlurRangeValue(
                                                    minRadius = nativeLyricsBlurMinRadiusDp,
                                                    maxRadius = nativeLyricsBlurMaxRadiusDp,
                                                    unit = "dp",
                                                )
                                            } else {
                                                LyricsBlurRangeValue(
                                                    minRadius = advancedLyricsBlurMinRadiusPx.toFloat(),
                                                    maxRadius = advancedLyricsBlurMaxRadiusPx.toFloat(),
                                                    unit = "px",
                                                )
                                            }
                                        },
                                        onClick = { showLyricsBlurValuesDialog = true },
                                    )
                                }
                                AnimatedVisibility(
                                    visible = lyricsBlurEffect !=
                                        RootConstants.APPLE_MUSIC_LYRICS_BLUR_EFFECT_OFF,
                                    enter = SectionEnter,
                                    exit = SectionExit,
                                ) {
                                    SwitchPreference(
                                        enabled = featuresEnabled,
                                        title = stringResource(
                                            R.string.title_apple_music_lyrics_blur_animation
                                        ),
                                        summary = stringResource(
                                            R.string.summary_apple_music_lyrics_blur_animation
                                        ),
                                        checked = lyricsBlurAnimation,
                                        onCheckedChange = { enabled ->
                                            lyricsBlurAnimation = enabled
                                            saveConfig(
                                                RootConstants.KEY_HOOK_APPLE_MUSIC_LYRICS_BLUR_ANIMATION,
                                                enabled,
                                            )
                                        },
                                    )
                                }
                                SwitchPreference(
                                    enabled = featuresEnabled,
                                    title = stringResource(
                                        R.string.title_apple_music_complete_cjk_lyrics_highlight
                                    ),
                                    summary = stringResource(
                                        R.string.summary_apple_music_complete_cjk_lyrics_highlight
                                    ),
                                    checked = completeCjkLyricsHighlight,
                                    onCheckedChange = { enabled ->
                                        completeCjkLyricsHighlight = enabled
                                        saveConfig(
                                            RootConstants.KEY_HOOK_APPLE_MUSIC_COMPLETE_CJK_LYRICS_HIGHLIGHT,
                                            enabled,
                                        )
                                    },
                                )
                                SwitchPreference(
                                    enabled = featuresEnabled,
                                    title = stringResource(
                                        R.string.title_apple_music_lyrics_highlight_hdr
                                    ),
                                    summary = stringResource(
                                        R.string.summary_aod_standby_word_highlight_hdr
                                    ),
                                    checked = lyricsHighlightHdr,
                                    onCheckedChange = { enabled ->
                                        lyricsHighlightHdr = enabled
                                        saveConfig(
                                            RootConstants.KEY_HOOK_APPLE_MUSIC_LYRICS_HIGHLIGHT_HDR,
                                            enabled,
                                        )
                                    },
                                )
                                SwitchPreference(
                                    enabled = featuresEnabled,
                                    title = stringResource(
                                        R.string.title_apple_music_follow_system_font
                                    ),
                                    summary = stringResource(
                                        R.string.summary_apple_music_follow_system_font
                                    ),
                                    checked = followSystemFont,
                                    onCheckedChange = { enabled ->
                                        followSystemFont = enabled
                                        saveConfig(
                                            RootConstants.KEY_HOOK_APPLE_MUSIC_FOLLOW_SYSTEM_FONT,
                                            enabled,
                                        )
                                    },
                                )
                                AnimatedVisibility(
                                    visible = !followSystemFont,
                                    enter = SectionEnter,
                                    exit = SectionExit,
                                ) {
                                    SwitchPreference(
                                        enabled = featuresEnabled,
                                        title = stringResource(
                                            R.string.title_apple_music_follow_system_font_weight
                                        ),
                                        summary = stringResource(
                                            R.string.summary_apple_music_follow_system_font_weight
                                        ),
                                        checked = followSystemFontWeight,
                                        onCheckedChange = { enabled ->
                                            followSystemFontWeight = enabled
                                            saveConfig(
                                                RootConstants.KEY_HOOK_APPLE_MUSIC_FOLLOW_SYSTEM_FONT_WEIGHT,
                                                enabled,
                                            )
                                        },
                                    )
                                }
                            }
                    }
                    AppleMusicSettingsTab.Language -> Column {
                            Card(modifier = Modifier.settingsCard()) {
                                OverlayDropdownPreference(
                                    enabled = featuresEnabled,
                                    title = stringResource(R.string.title_apple_music_content_ui_language),
                                    summary = stringResource(R.string.summary_apple_music_content_ui_language),
                                    items = languageOptions,
                                    selectedIndex = contentUiLanguage,
                                    onSelectedIndexChange = { selected ->
                                        val value = selected.coerceIn(
                                            RootConstants.APPLE_MUSIC_CONTENT_UI_LANGUAGE_NONE,
                                            RootConstants.APPLE_MUSIC_CONTENT_UI_LANGUAGE_JA_JP,
                                        )
                                        contentUiLanguage = value
                                        saveConfig(RootConstants.KEY_HOOK_APPLE_MUSIC_CONTENT_UI_LANGUAGE, value)
                                    },
                                )
                                AnimatedVisibility(
                                    visible = contentUiLanguage != RootConstants.APPLE_MUSIC_CONTENT_UI_LANGUAGE_NONE,
                                    enter = SectionEnter,
                                    exit = SectionExit,
                                ) {
                                    SwitchPreference(
                                        enabled = featuresEnabled,
                                        title = stringResource(
                                            R.string.title_apple_music_override_account_language
                                        ),
                                        checked = overrideAccountLanguage,
                                        onCheckedChange = { enabled ->
                                            overrideAccountLanguage = enabled
                                            saveConfig(
                                                RootConstants.KEY_HOOK_APPLE_MUSIC_OVERRIDE_ACCOUNT_LANGUAGE,
                                                enabled,
                                            )
                                        },
                                    )
                                }
                                SwitchPreference(
                                    enabled = featuresEnabled,
                                    title = stringResource(
                                        R.string.title_apple_music_restore_cjk_original_metadata
                                    ),
                                    checked = restoreCjkOriginalMetadata,
                                    onCheckedChange = { enabled ->
                                        restoreCjkOriginalMetadata = enabled
                                        saveConfig(
                                            RootConstants.KEY_HOOK_APPLE_MUSIC_RESTORE_CJK_ORIGINAL_METADATA,
                                            enabled,
                                        )
                                    },
                                )
                                AnimatedVisibility(
                                    visible = metadataLookupEnabled,
                                    enter = SectionEnter,
                                    exit = SectionExit,
                                ) {
                                    SwitchPreference(
                                        enabled = featuresEnabled,
                                        title = stringResource(
                                            R.string.title_apple_music_localized_metadata_cache
                                        ),
                                        summary = stringResource(
                                            R.string.summary_apple_music_localized_metadata_cache
                                        ),
                                        checked = localizedMetadataCache,
                                        onCheckedChange = { enabled ->
                                            localizedMetadataCache = enabled
                                            saveConfig(
                                                RootConstants.KEY_HOOK_APPLE_MUSIC_LOCALIZED_METADATA_CACHE,
                                                enabled,
                                            )
                                        },
                                    )
                                }
                            }
                            Card(modifier = Modifier.settingsCard()) {
                                SwitchPreference(
                                    enabled = featuresEnabled,
                                    title = stringResource(R.string.title_apple_music_simplify_traditional_content),
                                    checked = simplifyTraditionalLyrics,
                                    onCheckedChange = { enabled ->
                                        simplifyTraditionalLyrics = enabled
                                        saveConfig(RootConstants.KEY_HOOK_APPLE_MUSIC_SIMPLIFY_TRADITIONAL_CONTENT, enabled)
                                    },
                                )
                            }
                    }
                    AppleMusicSettingsTab.Playback -> Column {
                            Card(modifier = Modifier.settingsCard()) {
                                SwitchPreference(
                                    enabled = featuresEnabled,
                                    title = stringResource(R.string.title_apple_music_prevent_network_auto_skip),
                                    summary = stringResource(R.string.summary_apple_music_prevent_network_auto_skip),
                                    checked = preventNetworkAutoSkip,
                                    onCheckedChange = { enabled ->
                                        preventNetworkAutoSkip = enabled
                                        saveConfig(RootConstants.KEY_HOOK_APPLE_MUSIC_PREVENT_NETWORK_AUTO_SKIP, enabled)
                                    },
                                )
                                SwitchPreference(
                                    enabled = featuresEnabled,
                                    title = stringResource(R.string.title_apple_music_volume_balance),
                                    summary = stringResource(R.string.summary_apple_music_volume_balance),
                                    checked = volumeBalance,
                                    onCheckedChange = { enabled ->
                                        volumeBalance = enabled
                                        saveConfig(
                                            RootConstants.KEY_HOOK_APPLE_MUSIC_VOLUME_BALANCE,
                                            enabled,
                                        )
                                    },
                                )
                            }
                    }
                    AppleMusicSettingsTab.Features -> Column {
                            Card(modifier = Modifier.settingsCard()) {
                                SwitchPreference(
                                    enabled = featuresEnabled,
                                    title = stringResource(
                                        R.string.title_apple_music_notification_open_full_player
                                    ),
                                    checked = notificationOpenFullPlayer,
                                    onCheckedChange = { enabled ->
                                        notificationOpenFullPlayer = enabled
                                        saveConfig(
                                            RootConstants.KEY_HOOK_APPLE_MUSIC_NOTIFICATION_OPEN_FULL_PLAYER,
                                            enabled,
                                        )
                                    },
                                )
                                SwitchPreference(
                                    enabled = featuresEnabled,
                                    title = stringResource(R.string.title_apple_music_force_cellular_data_entry),
                                    checked = forceCellularDataEntry,
                                    onCheckedChange = { enabled ->
                                        forceCellularDataEntry = enabled
                                        saveConfig(
                                            RootConstants.KEY_HOOK_APPLE_MUSIC_FORCE_CELLULAR_DATA_ENTRY,
                                            enabled,
                                        )
                                    },
                                )
                            }
                            Card(modifier = Modifier.settingsCard()) {
                                SwitchPreference(
                                    enabled = featuresEnabled,
                                    title = stringResource(R.string.title_apple_music_lyrics_image_export),
                                    summary = stringResource(R.string.summary_apple_music_lyrics_image_export),
                                    checked = lyricsImageExport,
                                    onCheckedChange = { enabled ->
                                        lyricsImageExport = enabled
                                        saveConfig(
                                            RootConstants.KEY_HOOK_APPLE_MUSIC_LYRICS_IMAGE_EXPORT,
                                            enabled,
                                        )
                                    },
                                )
                                AnimatedVisibility(
                                    visible = lyricsImageExport,
                                    enter = SectionEnter,
                                    exit = SectionExit,
                                ) {
                                    Column {
                                        OverlayDropdownPreference(
                                            enabled = featuresEnabled,
                                            title = stringResource(R.string.title_apple_music_lyrics_image_background),
                                            items = lyricsImageBackgroundOptions,
                                            selectedIndex = lyricsImageBackground,
                                            onSelectedIndexChange = { selected ->
                                                val value = selected.coerceIn(
                                                    RootConstants.APPLE_MUSIC_LYRICS_IMAGE_BACKGROUND_COVER_BLUR,
                                                    RootConstants.APPLE_MUSIC_LYRICS_IMAGE_BACKGROUND_CUSTOM_IMAGE,
                                                )
                                                lyricsImageBackground = value
                                                saveConfig(
                                                    RootConstants.KEY_HOOK_APPLE_MUSIC_LYRICS_IMAGE_BACKGROUND,
                                                    value,
                                                )
                                            },
                                        )
                                        AnimatedVisibility(
                                            visible = lyricsImageBackground ==
                                                RootConstants.APPLE_MUSIC_LYRICS_IMAGE_BACKGROUND_CUSTOM_COLOR,
                                            enter = SectionEnter,
                                            exit = SectionExit,
                                        ) {
                                            ArrowPreference(
                                                enabled = featuresEnabled,
                                                title = stringResource(
                                                    R.string.title_apple_music_lyrics_image_background_color
                                                ),
                                                endActions = {
                                                    CustomFontColorPreview(color = lyricsImageBackgroundColor)
                                                },
                                                onClick = {
                                                    navigator.navigate(Route.AppleLyricsImageBackgroundColor)
                                                },
                                            )
                                        }
                                        AnimatedVisibility(
                                            visible = lyricsImageBackground ==
                                                RootConstants.APPLE_MUSIC_LYRICS_IMAGE_BACKGROUND_CUSTOM_IMAGE,
                                            enter = SectionEnter,
                                            exit = SectionExit,
                                        ) {
                                            ArrowPreference(
                                                enabled = featuresEnabled,
                                                title = stringResource(
                                                    R.string.title_apple_music_lyrics_image_background_image
                                                ),
                                                onClick = {
                                                    navigator.navigate(Route.AppleLyricsImageBackground)
                                                },
                                            )
                                        }
                                        SwitchPreference(
                                            enabled = featuresEnabled,
                                            title = stringResource(R.string.title_apple_music_lyrics_image_qr_code),
                                            checked = lyricsImageQrCode,
                                            onCheckedChange = { enabled ->
                                                lyricsImageQrCode = enabled
                                                saveConfig(
                                                    RootConstants.KEY_HOOK_APPLE_MUSIC_LYRICS_IMAGE_QR_CODE,
                                                    enabled,
                                                )
                                            },
                                        )
                                    }
                                }
                            }
                    }
                }
            }
        }
    }
}

/** AM++ 共存启用时 Apple Music 体验优化页的纯警告内容（左对齐大标题 + 无卡片大字正文）。 */
@Composable
internal fun AppleMusicAmPlusPlusWarningContent(
    isXiaomiDevice: Boolean,
    onOpenLsposedClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.Start,
    ) {
        WarningStatusGlyph(size = 56.dp)
        Spacer(Modifier.height(18.dp))
        Text(
            text = stringResource(R.string.apple_music_am_plus_plus_warning_title),
            fontSize = 30.sp,
            lineHeight = 38.sp,
            fontWeight = FontWeight.Bold,
            color = MiuixTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(28.dp))
        Text(
            text = stringResource(R.string.apple_music_am_plus_plus_what_happened_title),
            fontSize = 21.sp,
            lineHeight = 28.sp,
            fontWeight = FontWeight.Bold,
            color = MiuixTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(R.string.apple_music_am_plus_plus_what_happened_body),
            fontSize = 16.sp,
            lineHeight = 26.sp,
            color = MiuixTheme.colorScheme.onSurfaceSecondary,
        )
        Spacer(Modifier.height(26.dp))
        Text(
            text = stringResource(R.string.apple_music_am_plus_plus_what_to_do_title),
            fontSize = 21.sp,
            lineHeight = 28.sp,
            fontWeight = FontWeight.Bold,
            color = MiuixTheme.colorScheme.onSurface,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = stringResource(
                if (isXiaomiDevice) {
                    R.string.apple_music_am_plus_plus_what_to_do_body_xiaomi
                } else {
                    R.string.apple_music_am_plus_plus_what_to_do_body_non_xiaomi
                },
            ),
            fontSize = 16.sp,
            lineHeight = 26.sp,
            color = MiuixTheme.colorScheme.onSurfaceSecondary,
        )
        Spacer(Modifier.height(32.dp))
        Button(
            onClick = onOpenLsposedClick,
            colors = ButtonDefaults.buttonColorsPrimary(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = stringResource(R.string.action_open_lsposed_manager),
                style = MiuixTheme.textStyles.button.copy(fontSize = 16.sp),
            )
        }
    }
}

/** Apple Music 插件有可用更新；[versionName] 为目录给出的新版本名，可能为空。 */
private data class AppleMusicPluginUpdate(val versionName: String?)
