/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.search

import androidx.annotation.StringRes
import androidx.compose.runtime.staticCompositionLocalOf
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.ui.navigation.Route
import com.juren233.hyperlyricsenhanced.ui.page.main.MainTab
import top.yukonga.miuix.kmp.nav.core.NavKey

/**
 * 设置搜索能到达的页面。
 *
 * @param title 位置路径里显示的名字。
 * @param route 打开这一页的路由；[mainTab] 不为空且该标签在主页面上时改为切到那个标签。
 * @param parent 上级页面，以及入口所在的标签（[parentTab]），用来拼位置路径；为空表示入口在主页面。
 * @param entryTitle 这一页的入口名，搜到后直接打开这一页；默认与 [title] 相同，null 表示入口本身不作为结果。
 * @param entrySummary 入口的副标题。
 * @param requiredHomeTile 这一页依赖的主页功能入口磁贴；对应入口关闭时搜索也不展示它与它的子页面。
 */
enum class SettingsPage(
    @param:StringRes val title: Int,
    val route: Route,
    val mainTab: MainTab? = null,
    val parent: SettingsPage? = null,
    @param:StringRes val parentTab: Int? = null,
    @param:StringRes val entryTitle: Int? = title,
    @param:StringRes val entrySummary: Int? = null,
    val requiredHomeTile: HomeTile? = null,
) {
    Home(R.string.home, Route.Main, mainTab = MainTab.Home, entryTitle = null),
    AppleMusic(
        R.string.title_apple_music_optimization_page,
        Route.AppleMusicOptimization,
        mainTab = MainTab.AppleMusic,
        entrySummary = R.string.summary_apple_music_optimization_page,
    ),
    About(R.string.about, Route.Main, mainTab = MainTab.About, entryTitle = null),
    AppSettings(R.string.title_settings_page, Route.Settings()),
    HyperIsland(
        R.string.title_hyper_island_lyrics,
        Route.HookSettings,
        entryTitle = R.string.title_hyper_island_lyrics_config,
        requiredHomeTile = HomeTile.HyperIsland,
    ),
    HyperIslandTouch(
        R.string.title_island_touch_config,
        Route.HyperIslandTouchSettings,
        requiredHomeTile = HomeTile.HyperIsland,
    ),
    MediaCards(R.string.title_media_cards, Route.MediaCardSettings, requiredHomeTile = HomeTile.HyperIsland),
    LockScreenAod(R.string.title_lock_screen_aod, Route.LockScreenAodSettings, requiredHomeTile = HomeTile.AodLyrics),
    ClassicAod(R.string.title_classic_aod, Route.ClassicAodSettings, requiredHomeTile = HomeTile.AodLyrics),
    NotificationIsland(
        R.string.title_dynamic_island_lyrics,
        Route.DynamicIslandNotification,
        entryTitle = R.string.title_dynamic_island_config,
        requiredHomeTile = HomeTile.NotificationIsland,
    ),
    LyricSettings(R.string.title_lyric_settings, Route.LyricSettings),

    // 应用设置的子页
    MoreSettings(
        R.string.title_more_settings,
        Route.MoreSettings,
        parent = AppSettings,
        entrySummary = R.string.summary_more_settings,
    ),
    LogAnalysis(R.string.log_analysis_title, Route.LogAnalysis, parent = AppSettings),
    Logs(R.string.title_view_logs, Route.Log, parent = AppSettings),

    // 锁屏 AOD 的子页
    StandbyNotificationWhitelist(
        R.string.title_aod_standby_notification_whitelist,
        Route.StandbyNotificationWhitelist,
        parent = LockScreenAod,
        parentTab = R.string.title_aod_dynamic_effects,
    ),

    // 超级岛歌词的子页
    CoverWhitelist(
        R.string.title_island_album_cover_app_whitelist,
        Route.HyperIslandAlbumCoverWhitelist,
        parent = HyperIsland,
        parentTab = R.string.tab_island_components,
    ),
    RealRhythm(
        R.string.title_real_rhythm_custom,
        Route.HyperIslandRealRhythmCustom,
        parent = HyperIsland,
        parentTab = R.string.tab_island_components,
    ),
    LyricDisplay(R.string.title_text, Route.LyricDisplay, parent = HyperIsland, parentTab = R.string.tab_island_lyrics),
    LyricTranslation(
        R.string.title_translation_and_pronunciation,
        Route.LyricTranslation,
        parent = HyperIsland,
        parentTab = R.string.tab_island_lyrics,
    ),
    VerbatimLyric(R.string.title_verbatim_lyric, Route.VerbatimLyric, parent = HyperIsland, parentTab = R.string.tab_island_lyrics),
    LyricScroll(R.string.title_marquee, Route.LyricScroll, parent = HyperIsland, parentTab = R.string.tab_island_lyrics),
    LyricAnimation(R.string.title_lyric_anim, Route.LyricAnimation, parent = HyperIsland, parentTab = R.string.tab_island_lyrics),

    // Apple Music 体验优化的子页
    LyricsImageBackgroundColor(
        R.string.title_apple_music_lyrics_image_background_color,
        Route.AppleLyricsImageBackgroundColor,
        parent = AppleMusic,
        parentTab = R.string.tab_apple_music_features,
    ),
    LyricsImageBackground(
        R.string.title_apple_music_lyrics_image_background_image,
        Route.AppleLyricsImageBackground,
        parent = AppleMusic,
        parentTab = R.string.tab_apple_music_features,
    ),

    // 歌词设置的子页
    Lyricon(R.string.title_lyric_provider, Route.LyricProvider, parent = LyricSettings),
    PluginDownloads(R.string.title_provider_downloads, Route.LyricProviderDownloads, parent = Lyricon),
    OnlineSources(
        R.string.title_online_translation_sources,
        Route.OnlineTranslationSources,
        parent = LyricSettings,
        entrySummary = R.string.summary_online_translation_sources,
    ),
    OnlineLyricCache(R.string.title_online_lyric_cache, Route.OnlineLyricCache, parent = OnlineSources),
    MoreApps(R.string.media_session_fallback_more_apps, Route.MediaSessionOnlineFallbackPlayers(), parent = OnlineSources),
    PureMusicKeywords(
        R.string.title_island_pure_music_keywords,
        Route.HyperIslandPureMusicKeywords,
        parent = LyricSettings,
        entrySummary = R.string.summary_island_pure_music_keywords,
    ),

    // 关于的子页
    Help(R.string.title_help, Route.Help, parent = About),
    Changelog(R.string.title_changelog, Route.Changelog, parent = About),
    Contributors(R.string.title_contributors, Route.Contributors, parent = About),
    Licenses(R.string.title_licenses, Route.Licenses, parent = About),
    ;

    /** 到这一页为止的位置路径（含这一页）。 */
    val path: List<Int> get() = parentPath + title

    /** 这一页入口所在的位置路径；入口在主页面的就是主页。 */
    val entryPath: List<Int> get() = if (parent == null) listOf(Home.title) else parentPath

    /** 这一页入口所在的位置路径；[homeVisible] 为 false 时按迁移后的真实所在页返回。 */
    fun entryPath(homeVisible: Boolean): List<Int> = when {
        homeVisible -> entryPath
        this == LyricSettings -> listOf(AppSettings.title)
        parent == null -> listOf(title)
        else -> parentPath
    }

    /** 在主页面当前的 [layout] 下是否能到达这一页（自身与上级页面对应的功能入口都未关闭）。 */
    fun isReachableIn(layout: MainPageLayout): Boolean =
        (mainTab == null || mainTab in layout.tabs) &&
            (requiredHomeTile == null || (layout.homeVisible && requiredHomeTile in layout.homeTiles)) &&
            (parent == null || parent.isReachableIn(layout))

    private val parentPath: List<Int> get() = parent?.path.orEmpty() + listOfNotNull(parentTab)

    companion object {
        /** 路由对应的页面；主页面的几个标签由主页面自己标明，见 [ofMainTab]。 */
        fun ofRoute(route: NavKey): SettingsPage? = when (route) {
            Route.Main -> null
            Route.HyperIslandSettings -> HyperIsland
            else -> entries.firstOrNull { it.route::class == route::class }
        }

        fun ofMainTab(tab: MainTab): SettingsPage? = entries.firstOrNull { it.mainTab == tab }
    }
}

/** 当前内容属于哪个设置页。 */
val LocalSettingsPage = staticCompositionLocalOf<SettingsPage?> { null }

/** 当前内容属于页面里的第几个标签；不在标签里时为 null。 */
val LocalSettingsTab = staticCompositionLocalOf<Int?> { null }

/** 同一页、同一标签里有同名设置项时，用所在分组的标题区分；平时为 null。 */
val LocalSettingsSection = staticCompositionLocalOf<Int?> { null }
