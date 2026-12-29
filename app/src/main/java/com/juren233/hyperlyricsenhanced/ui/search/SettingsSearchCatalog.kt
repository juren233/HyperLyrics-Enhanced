/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.search

import androidx.annotation.StringRes
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.AppleMusicSettingsTab
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.LyriconTab
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.aod.AodSettingsSpec
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.aod.AodSettingsTab
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.aod.tabs
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.HyperIslandWorkspaceTab
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.media.MediaCardSurface
import com.juren233.hyperlyricsenhanced.ui.page.lyricnotification.NOTIFICATION_ISLAND_TAB_CONFIG
import com.juren233.hyperlyricsenhanced.ui.page.lyricnotification.NOTIFICATION_ISLAND_TAB_WHITELIST
import com.juren233.hyperlyricsenhanced.ui.page.main.MainTab

/**
 * 能搜到的一项设置，文案只引用页面自己用的字符串资源。
 *
 * @param title 与页面上这一项的标题是同一个资源，定位时按它找。
 * @param summaries 副标题；有多段时依次列出。
 * @param section 同一页里有同名设置项时，它所在的 [SettingsSection]。
 * @param parents 它的上级设置项，由近到远；上级关着、这一项没显示出来时改为定位到上级。
 * @param opensPage 这一项是某一页的入口：直接打开 [page]，不再定位。
 * @param mainTile 主页上的显示位置磁贴，只有主页显示它时才能搜到。
 */
data class SettingsSearchEntry(
    val page: SettingsPage,
    val tab: Int?,
    @param:StringRes val tabLabel: Int?,
    @param:StringRes val title: Int,
    val summaries: List<Int>,
    val section: Int? = null,
    val parents: List<SettingsSearchEntry> = emptyList(),
    val opensPage: Boolean = false,
    val mainTile: HomeTile? = null,
    val pathOverride: List<Int>? = null,
) {
    /** 位置路径：页面（含上级页面）、标签，入口则是它所在的页面。 */
    val path: List<Int>
        get() = pathOverride ?: if (opensPage) page.entryPath else page.path + listOfNotNull(tabLabel)
}

/** 主页上的显示位置磁贴，对应「功能入口」里的开关。 */
enum class HomeTile { HyperIsland, AodLyrics, NotificationIsland }

/** 主页面当前显示哪些标签、哪些磁贴。 */
data class MainPageLayout(
    val tabs: List<MainTab>,
    val homeTiles: Set<HomeTile>,
    val appleMusicConflictActive: Boolean = false,
) {
    val homeVisible: Boolean get() = MainTab.Home in tabs
}

/**
 * 设置搜索的登记表，全部设置项都在这里登记，按页面排列。
 *
 * 新增设置项：在对应页面下加一行 `setting(标题, 副标题)`，受某一项开关控制的写进它后面的大括号里。
 * 漏登记、副标题对不上时 `SettingsSearchCatalogTest` 会报出来。新增页面：先在 [SettingsPage] 里加一项。
 */
object SettingsSearchCatalog {

    val entries: List<SettingsSearchEntry> = buildList {
        SettingsPage.entries.forEach { page ->
            page.entryTitle?.let { title ->
                add(
                    SettingsSearchEntry(
                        page = page,
                        tab = null,
                        tabLabel = null,
                        title = title,
                        summaries = listOfNotNull(page.entrySummary),
                        opensPage = true,
                    ),
                )
            }
            addAll(SettingsCatalogScope(page).apply { register(page) }.entries)
        }
    }

    /** 按主页面当前的样子能到达的设置项。对应功能入口关闭的页面与磁贴不纳入；主页隐藏时，主页上的特殊功能在应用设置里，入口路径也不再显示主页。 */
    fun entriesFor(layout: MainPageLayout): List<SettingsSearchEntry> = entries.mapNotNull { entry ->
        when {
            entry.mainTile != null -> entry.takeIf { layout.homeVisible && it.mainTile in layout.homeTiles }
            entry.page == SettingsPage.Home && !layout.homeVisible -> entry.copy(page = SettingsPage.AppSettings)
            !entry.page.isReachableIn(layout) -> null
            layout.appleMusicConflictActive && (
                (entry.page == SettingsPage.AppleMusic && !entry.opensPage) ||
                    entry.page == SettingsPage.LyricsImageBackground ||
                    entry.page == SettingsPage.LyricsImageBackgroundColor
                ) -> null
            entry.opensPage && !layout.homeVisible && entry.page.parent == null ->
                entry.copy(pathOverride = entry.page.entryPath(homeVisible = false))
            else -> entry
        }
    }

    private fun SettingsCatalogScope.register(page: SettingsPage): Unit = when (page) {
        SettingsPage.Home -> home()
        SettingsPage.AppleMusic -> appleMusic()
        SettingsPage.About -> setting(R.string.title_project)
        SettingsPage.AppSettings -> appSettings()
        SettingsPage.MoreSettings -> moreSettings()
        SettingsPage.HyperIsland -> hyperIsland()
        SettingsPage.HyperIslandTouch -> hyperIslandTouch()
        SettingsPage.RealRhythm -> realRhythm()
        SettingsPage.LyricDisplay -> lyricDisplay()
        SettingsPage.LyricTranslation -> lyricTranslation()
        SettingsPage.VerbatimLyric -> verbatimLyric()
        SettingsPage.LyricScroll -> lyricScroll()
        SettingsPage.LyricAnimation -> setting(R.string.title_switch_anim_rate) {
            setting(R.string.title_switch_anim_custom_rate)
        }
        SettingsPage.MediaCards -> mediaCards()
        SettingsPage.LockScreenAod -> aod(AodSettingsSpec.LockScreen)
        SettingsPage.ClassicAod -> aod(AodSettingsSpec.Classic)
        SettingsPage.NotificationIsland -> notificationIsland()
        SettingsPage.LyricSettings -> lyricSettings()
        SettingsPage.Lyricon -> lyricon()
        SettingsPage.OnlineSources -> onlineSources()
        SettingsPage.OnlineLyricCache -> setting(R.string.title_online_lyric_cache_limit) {
            setting(R.string.title_online_lyric_cache_limit_custom)
        }
        SettingsPage.LyricsImageBackgroundColor -> setting(R.string.title_apple_music_lyrics_image_card_shadow)
        SettingsPage.LyricsImageBackground -> {
            setting(R.string.action_apple_music_lyrics_image_pick_background)
            setting(R.string.title_apple_music_lyrics_image_background_blur)
            setting(R.string.title_apple_music_lyrics_image_background_brightness)
            setting(R.string.title_apple_music_lyrics_image_card_shadow)
        }
        // 这几页是名单、日志与说明，没有固定的设置项，只搜得到入口。
        SettingsPage.StandbyNotificationWhitelist,
        SettingsPage.CoverWhitelist, SettingsPage.MoreApps, SettingsPage.PureMusicKeywords, SettingsPage.PluginDownloads,
        SettingsPage.Logs, SettingsPage.LogAnalysis,
        SettingsPage.Help, SettingsPage.Changelog, SettingsPage.Contributors, SettingsPage.Licenses,
        -> Unit
    }

    private fun SettingsCatalogScope.home() {
        setting(R.string.title_miui_systemui_enhancement, mainTile = HomeTile.HyperIsland)
        setting(R.string.title_aod_lyrics, mainTile = HomeTile.AodLyrics)
        setting(R.string.title_dynamic_island_lyrics, mainTile = HomeTile.NotificationIsland)
        setting(R.string.title_island_keep_visible)
        setting(R.string.title_unlock_island_length)
        setting(R.string.title_remove_focus_whitelist)
        setting(R.string.title_remove_island_whitelist)
    }

    private fun SettingsCatalogScope.appleMusic() {
        tab(AppleMusicSettingsTab.Lyrics.ordinal, AppleMusicSettingsTab.Lyrics.label) {
            setting(R.string.title_apple_music_fill_missing_lyrics, R.string.summary_apple_music_fill_missing_lyrics)
            setting(R.string.title_apple_music_native_online_translation, R.string.summary_apple_music_native_online_translation)
            setting(R.string.title_apple_music_hide_mandarin_pinyin)
            setting(R.string.title_apple_music_line_to_word_lyrics)
            setting(R.string.title_apple_music_always_show_source_switch) {
                setting(R.string.title_apple_music_source_search_timing)
            }
            setting(R.string.title_apple_music_lyrics_blur_effect) {
                setting(R.string.title_apple_music_lyrics_blur_custom_values)
                setting(R.string.title_apple_music_lyrics_blur_animation, R.string.summary_apple_music_lyrics_blur_animation)
            }
            setting(
                R.string.title_apple_music_complete_cjk_lyrics_highlight,
                R.string.summary_apple_music_complete_cjk_lyrics_highlight,
            )
            setting(R.string.title_apple_music_lyrics_highlight_hdr, R.string.summary_aod_standby_word_highlight_hdr)
            setting(R.string.title_apple_music_follow_system_font, R.string.summary_apple_music_follow_system_font) {
                setting(R.string.title_apple_music_follow_system_font_weight, R.string.summary_apple_music_follow_system_font_weight)
            }
        }
        tab(AppleMusicSettingsTab.Language.ordinal, AppleMusicSettingsTab.Language.label) {
            setting(R.string.title_apple_music_content_ui_language, R.string.summary_apple_music_content_ui_language) {
                setting(R.string.title_apple_music_override_account_language)
            }
            setting(R.string.title_apple_music_restore_cjk_original_metadata) {
                setting(R.string.title_apple_music_localized_metadata_cache, R.string.summary_apple_music_localized_metadata_cache)
            }
            setting(R.string.title_apple_music_simplify_traditional_content)
        }
        tab(AppleMusicSettingsTab.Playback.ordinal, AppleMusicSettingsTab.Playback.label) {
            setting(R.string.title_apple_music_prevent_network_auto_skip, R.string.summary_apple_music_prevent_network_auto_skip)
            setting(R.string.title_apple_music_volume_balance, R.string.summary_apple_music_volume_balance)
        }
        tab(AppleMusicSettingsTab.Features.ordinal, AppleMusicSettingsTab.Features.label) {
            setting(R.string.title_apple_music_notification_open_full_player)
            setting(R.string.title_apple_music_force_cellular_data_entry)
            setting(R.string.title_apple_music_lyrics_image_export, R.string.summary_apple_music_lyrics_image_export) {
                setting(R.string.title_apple_music_lyrics_image_background)
                setting(R.string.title_apple_music_lyrics_image_qr_code)
            }
        }
    }

    private fun SettingsCatalogScope.appSettings() {
        // 深浅模式没有单独的标题，用分组标题；三个选项当作副标题。
        setting(R.string.title_appearance, R.string.theme_system, R.string.theme_light, R.string.theme_dark)
        setting(R.string.title_theme_monet) {
            setting(R.string.title_monet)
        }
        setting(R.string.title_app_language)
        // 「功能入口」磁贴。
        setting(R.string.title_miui_systemui_enhancement)
        setting(R.string.title_aod_lyrics)
        setting(R.string.title_dynamic_island_lyrics)
        setting(R.string.title_apple_music_optimization_page)
        setting(R.string.title_backup)
        setting(R.string.title_restore)
        setting(R.string.title_log_level)
        setting(R.string.export_all_logs)
        setting(R.string.module_update_title) {
            setting(R.string.module_update_interval_title) {
                setting(R.string.update_interval_custom_title)
            }
            setting(R.string.module_update_debug_title, R.string.module_update_debug_canary_summary) {
                setting(R.string.module_update_switch_to_debug)
                setting(R.string.module_update_switch_to_release)
            }
            setting(R.string.module_update_switch_to_stable_channel)
            setting(R.string.module_update_switch_to_beta_channel)
            setting(R.string.module_update_switch_to_canary_channel)
        }
        setting(R.string.title_review_setup)
    }

    private fun SettingsCatalogScope.moreSettings() {
        setting(R.string.title_swipe_back_gesture)
        setting(R.string.title_predictive_back)
        setting(R.string.title_parallel_window_ui)
        setting(R.string.title_floating_nav)
        setting(R.string.title_top_bar_progressive_blur)
        setting(R.string.title_exclude_from_recents)
        setting(R.string.title_hide_app_icon) {
            setting(R.string.title_show_settings_entry, R.string.summary_show_settings_entry)
        }
    }

    private fun SettingsCatalogScope.hyperIsland() {
        tab(HyperIslandWorkspaceTab.Layout.ordinal, HyperIslandWorkspaceTab.Layout.labelRes) {
            setting(R.string.title_island_display_mode) {
                setting(R.string.title_hyper_island_left_content)
                setting(R.string.title_hyper_island_right_content)
            }
            setting(R.string.title_lyric_mode_landscape)
            setting(R.string.title_island_dynamic_width, R.string.summary_island_dynamic_width) {
                setting(R.string.title_island_duet_fixed_length, R.string.summary_island_duet_fixed_length)
            }
            setting(R.string.title_island_side_length_limit) {
                setting(R.string.title_island_side_length, R.string.summary_island_side_length)
            }
            setting(R.string.title_island_content_padding)
        }
        tab(HyperIslandWorkspaceTab.Components.ordinal, HyperIslandWorkspaceTab.Components.labelRes) {
            setting(R.string.title_audio_cover)
            setting(R.string.title_audio_cover_style, R.string.summary_audio_cover_style_app_logo) {
                setting(R.string.title_app_logo_tint) {
                    setting(R.string.title_custom_font_color, section = R.string.title_app_logo_tint)
                }
            }
            setting(R.string.title_audio_rhythm_always)
            setting(R.string.title_audio_rhythm_real_rhythm, R.string.summary_audio_rhythm_real_rhythm)
            setting(R.string.title_audio_rhythm_cover_color)
            setting(R.string.title_island_progress_color) {
                setting(R.string.title_custom_font_color, section = R.string.title_island_progress_color)
                setting(R.string.title_island_progress_style)
            }
        }
        tab(HyperIslandWorkspaceTab.Scenes.ordinal, HyperIslandWorkspaceTab.Scenes.labelRes) {
            setting(R.string.title_next_lyric_line, R.string.summary_next_lyric_line) {
                setting(R.string.title_island_next_line_position_short)
                setting(R.string.title_island_short_lyric_song_info, R.string.summary_island_short_lyric_song_info)
            }
            setting(R.string.title_island_interlude_minimal_display, R.string.summary_island_interlude_minimal_display) {
                setting(R.string.title_island_interlude_minimal_right)
            }
            setting(R.string.title_island_pure_music_state_short) {
                setting(R.string.title_island_pure_music_song_info_position)
                setting(R.string.title_audio_rhythm)
            }
            setting(R.string.title_island_next_song_preview, R.string.summary_island_next_song_preview) {
                setting(R.string.title_next_song_duration_short, R.string.summary_next_song_at_end)
                setting(R.string.title_force_next_song_at_end, R.string.summary_force_next_song_at_end)
                setting(R.string.title_island_next_song_preview_position)
                setting(R.string.title_island_next_song_preview_weight)
            }
            setting(R.string.title_behavior_after_pause)
        }
    }

    private fun SettingsCatalogScope.hyperIslandTouch() {
        setting(R.string.island_touch_enable, R.string.island_touch_description) {
            setting(R.string.island_touch_unified_sides, R.string.island_touch_unified_sides_description)
            setting(R.string.island_touch_haptic, R.string.island_touch_haptic_description)
            setting(R.string.island_touch_double_interval)
            setting(R.string.island_touch_long_press_time)
            setting(R.string.island_touch_tap)
            setting(R.string.island_touch_double_tap)
            setting(R.string.island_touch_long_press)
            setting(R.string.island_touch_swipe_left)
            setting(R.string.island_touch_swipe_right)
            setting(R.string.island_touch_swipe_up)
            setting(R.string.island_touch_swipe_down)
        }
    }

    private fun SettingsCatalogScope.realRhythm() {
        setting(R.string.title_real_rhythm_envelope)
        setting(R.string.title_real_rhythm_hold)
        setting(R.string.title_real_rhythm_up)
        setting(R.string.title_real_rhythm_down)
        setting(R.string.title_real_rhythm_stats_window)
        setting(R.string.title_real_rhythm_deviations)
        setting(R.string.title_real_rhythm_weak_band)
    }

    private fun SettingsCatalogScope.lyricDisplay() {
        setting(R.string.title_size)
        setting(R.string.title_text_size_ratio)
        setting(R.string.title_fading_edge)
        setting(R.string.title_left_lyric_position, R.string.summary_lyric_position_non_scrolling)
        setting(R.string.title_right_lyric_position, R.string.summary_lyric_position_non_scrolling)
        setting(R.string.title_center_group_vocals)
        setting(R.string.title_font_color) {
            setting(R.string.title_custom_font_color)
        }
        setting(R.string.title_narrow_latin_font)
        setting(R.string.title_custom_font)
        setting(R.string.title_font_weight) {
            setting(R.string.title_custom_font_weight)
        }
        setting(R.string.title_italic)
    }

    private fun SettingsCatalogScope.lyricTranslation() {
        setting(R.string.title_translation_pronunciation_display) {
            setting(R.string.title_translation_pronunciation_fallback)
            setting(R.string.title_translation_only)
            setting(R.string.title_swap_translation)
            setting(R.string.title_adjacent_background_translation, R.string.summary_adjacent_background_translation)
        }
    }

    private fun SettingsCatalogScope.verbatimLyric() {
        setting(R.string.title_gradient_progress)
        setting(R.string.title_syllable_relative, R.string.summary_syllable_relative) {
            setting(R.string.title_syllable_highlight)
        }
        setting(R.string.title_word_motion) {
            setting(R.string.title_word_motion_cjk_lift, R.string.label_word_motion_lift_range)
            setting(R.string.title_word_motion_cjk_wave, R.string.label_word_motion_wave_range)
            setting(R.string.title_word_motion_latin_lift, R.string.label_word_motion_lift_range)
            setting(R.string.title_word_motion_latin_wave, R.string.label_word_motion_wave_range)
        }
    }

    private fun SettingsCatalogScope.lyricScroll() {
        setting(R.string.title_lyric_marquee, R.string.summary_lyric_marquee) {
            setting(R.string.title_marquee_speed)
            setting(R.string.title_marquee_delay)
            setting(R.string.title_infinite_loop) {
                setting(R.string.title_marquee_loop)
            }
            setting(R.string.title_stop_at_end)
        }
        val songInfo = R.string.title_scroll_single_side_song_info
        setting(R.string.title_marquee_metadata_mode, R.string.summary_marquee_metadata_mode, section = songInfo) {
            setting(R.string.title_marquee_metadata_speed, section = songInfo)
            setting(R.string.title_marquee_metadata_delay, section = songInfo)
            setting(R.string.title_marquee_metadata_infinite, section = songInfo) {
                setting(R.string.title_marquee_metadata_loop, section = songInfo)
            }
        }
    }

    private fun SettingsCatalogScope.mediaCards() {
        MediaCardSurface.entries.forEach { surface ->
            tab(surface.ordinal, surface.label) {
                setting(R.string.media_card_background_style) {
                    setting(R.string.media_card_background_tone)
                    setting(R.string.media_card_flow) {
                        if (surface.flowPauseRestoreKey != null) {
                            setting(R.string.media_card_flow_stop_on_pause, R.string.media_card_flow_stop_on_pause_summary)
                        }
                    }
                    setting(R.string.media_card_blur)
                    setting(R.string.media_card_light_cover_invert, R.string.media_card_light_cover_invert_summary)
                    setting(R.string.media_card_background_crossfade)
                }
                setting(R.string.media_card_cover_style)
                setting(R.string.media_card_hide_cover_app_icon)
                setting(R.string.title_hide_media_device_switch)
            }
        }
    }

    private fun SettingsCatalogScope.aod(spec: AodSettingsSpec) {
        spec.tabs.forEachIndexed { index, tab ->
            tab(index, tab.label) {
                when (tab) {
                    AodSettingsTab.EFFECTS -> {
                        if (spec.hasStyleSelector) {
                            setting(R.string.title_lock_screen_aod_style)
                            setting(R.string.title_aod_standby_orientation)
                            setting(R.string.title_aod_standby_animated_cover, R.string.summary_aod_standby_animated_cover)
                            setting(R.string.title_aod_standby_lock_screen_cover_tap) {
                                setting(R.string.title_aod_standby_prevent_screen_off)
                                setting(R.string.title_aod_standby_manual_exit_mode)
                            }
                            setting(R.string.title_aod_standby_clock_mode) {
                                setting(R.string.title_aod_standby_clock_show_seconds)
                                setting(R.string.title_aod_standby_clock_extra_display)
                            }
                            setting(R.string.title_aod_standby_notification_mode) {
                                setting(R.string.title_aod_standby_notification_preview)
                            }
                        }
                        setting(R.string.title_aod_word_sync_effect, R.string.summary_aod_word_sync_effect)
                        if (spec.hasStyleSelector) {
                            setting(R.string.title_aod_standby_word_highlight_hdr, R.string.summary_aod_standby_word_highlight_hdr)
                        }
                        setting(R.string.title_aod_interlude_dots, R.string.summary_aod_interlude_dots)
                        setting(R.string.title_aod_lyric_scroll, R.string.summary_aod_lyric_scroll)
                        if (spec.hasStyleSelector) {
                            setting(R.string.title_aod_standby_burn_in_protection, R.string.summary_aod_standby_burn_in_protection)
                        }
                    }
                    AodSettingsTab.LYRICS -> {
                        setting(R.string.title_translation_pronunciation_display) {
                            setting(R.string.title_translation_pronunciation_fallback)
                            setting(R.string.title_swap_translation)
                        }
                        setting(R.string.title_next_lyric_line, R.string.summary_aod_show_next_lyric) {
                            setting(R.string.title_aod_next_lyric_style)
                        }
                        setting(R.string.title_aod_hide_pure_music_placeholder)
                        if (spec.hasStyleSelector) {
                            setting(R.string.title_aod_standby_no_lyric_style) {
                                setting(R.string.title_aod_standby_no_lyric_widgets)
                            }
                        }
                        setting(R.string.title_aod_main_text_size)
                        setting(R.string.title_aod_backing_text_size)
                        setting(R.string.title_aod_translation_text_size)
                        if (spec.hasStyleSelector) {
                            setting(R.string.title_apple_music_lyrics_blur_effect) {
                                setting(R.string.title_apple_music_lyrics_blur_custom_values)
                                setting(R.string.title_apple_music_lyrics_blur_animation)
                            }
                        }
                        setting(R.string.title_aod_duet_lyrics, R.string.summary_aod_duet_lyrics) {
                            setting(R.string.title_aod_center_non_duet_song)
                            setting(R.string.title_center_group_vocals)
                        }
                    }
                    AodSettingsTab.SONG_INFO -> setting(
                        R.string.title_aod_song_info_display_style,
                        R.string.summary_aod_song_info_focus_notification,
                    ) {
                        setting(R.string.title_aod_song_info_format)
                        setting(R.string.title_aod_song_info_text_size)
                        setting(R.string.title_aod_song_info_icon)
                        setting(R.string.title_aod_song_info_position)
                    }
                    AodSettingsTab.PLAYBACK -> {
                        setting(R.string.title_aod_pause_style)
                        setting(R.string.title_aod_next_song_preview, R.string.summary_island_next_song_preview) {
                            setting(R.string.title_aod_next_song_preview_position)
                        }
                    }
                }
            }
        }
    }

    private fun SettingsCatalogScope.notificationIsland() {
        tab(NOTIFICATION_ISLAND_TAB_CONFIG, R.string.title_custom_config) {
            setting(R.string.title_service_lyric_source)
            setting(R.string.title_notification_type) {
                setting(R.string.title_disable_lyric_split)
                setting(R.string.title_lyric_highlight_color)
                setting(R.string.title_focus_show_notification, R.string.summary_focus_show_notification)
                setting(R.string.title_focus_style)
                setting(R.string.title_song_info_highlight_color)
                setting(R.string.title_bypass_focus_limit, R.string.summary_bypass_focus_limit)
            }
            setting(R.string.title_island_left_icon)
            setting(R.string.title_limit_width, R.string.summary_experimental) {
                setting(R.string.title_limit_width_desc, R.string.summary_limit_width)
            }
            setting(R.string.title_notification_click)
            setting(R.string.title_show_progress, R.string.summary_show_progress) {
                setting(R.string.title_progress_color, R.string.summary_progress_color)
            }
            setting(R.string.title_show_album_art)
            setting(R.string.title_song_info)
            setting(R.string.title_autostart)
            setting(R.string.title_battery_optimization)
        }
        tab(NOTIFICATION_ISLAND_TAB_WHITELIST, R.string.title_lyric_whitelist) {
            setting(R.string.title_add_whitelist)
        }
    }

    private fun SettingsCatalogScope.lyricSettings() {
        setting(R.string.title_lyric_source, R.string.summary_lyric_source_apple_music_builtin)
        setting(R.string.title_remove_cjk_lyric_spaces, R.string.summary_remove_cjk_lyric_spaces)
        setting(R.string.title_simplify_traditional_lyrics, R.string.summary_simplify_traditional_lyrics)
        setting(R.string.title_early_next_line_preview) {
            setting(R.string.title_early_next_line_preview_time)
        }
        setting(R.string.title_ai_translation) {
            setting(R.string.title_ai_trans_auto_ignore_chinese)
            setting(R.string.title_ai_trans_skip_existing)
            setting(R.string.title_ai_trans_force_override, R.string.summary_ai_trans_force_override)
            setting(R.string.label_ai_trans_target_lang)
            setting(R.string.label_ai_trans_api_key)
            setting(R.string.label_ai_trans_model)
            setting(R.string.label_ai_trans_base_url)
            setting(R.string.title_custom_prompt)
        }
    }

    private fun SettingsCatalogScope.lyricon() {
        tab(LyriconTab.Plugins.ordinal, LyriconTab.Plugins.label) {
            setting(R.string.lyricon_tile_auto_update)
            setting(R.string.lyricon_tile_add_plugin, R.string.lyricon_tile_add_plugin_summary)
            setting(R.string.title_lyric_delay, R.string.summary_lyric_delay)
        }
        tab(LyriconTab.Legacy.ordinal, LyriconTab.Legacy.label) {
            setting(R.string.title_legacy_provider_repository, R.string.summary_legacy_provider_repository)
        }
    }

    private fun SettingsCatalogScope.onlineSources() {
        setting(R.string.title_online_translation_platform_sources)
        setting(
            R.string.title_online_translation_auto_select_best_source,
            R.string.summary_online_translation_auto_select_best_source,
        )
        setting(R.string.title_online_translation_enabled_apps)
        setting(R.string.title_music_app_line_to_word_lyrics) {
            setting(R.string.title_online_translation_salt_prefer_online, R.string.summary_online_translation_salt_prefer_online)
        }
    }
}

/** 在某一页（或其中一个标签）里逐项登记。 */
internal class SettingsCatalogScope(
    private val page: SettingsPage,
    private val tab: Int? = null,
    private val tabLabel: Int? = null,
    private val parents: List<SettingsSearchEntry> = emptyList(),
    val entries: MutableList<SettingsSearchEntry> = mutableListOf(),
) {
    fun tab(index: Int, @StringRes label: Int, block: SettingsCatalogScope.() -> Unit) {
        SettingsCatalogScope(page, index, label, entries = entries).block()
    }

    fun setting(
        @StringRes title: Int,
        vararg summaries: Int,
        section: Int? = null,
        mainTile: HomeTile? = null,
        children: SettingsCatalogScope.() -> Unit = {},
    ) {
        val entry = SettingsSearchEntry(
            page = page,
            tab = tab,
            tabLabel = tabLabel,
            title = title,
            summaries = summaries.toList(),
            section = section,
            parents = parents,
            mainTile = mainTile,
        )
        entries += entry
        SettingsCatalogScope(page, tab, tabLabel, listOf(entry) + parents, entries).children()
    }
}
