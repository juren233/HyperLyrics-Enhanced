package com.juren233.hyperlyricsenhanced.common

import com.juren233.hyperlyricsenhanced.contract.AppleMusicPreferenceKeys

object RootConstants {
    const val ACTION_REMOTE_PREFERENCE_CHANGED =
        "com.juren233.hyperlyricsenhanced.action.REMOTE_PREFERENCE_CHANGED_V2"
    const val EXTRA_REMOTE_PREFERENCE_GROUP =
        "com.juren233.hyperlyricsenhanced.extra.REMOTE_PREFERENCE_GROUP"
    const val EXTRA_REMOTE_PREFERENCE_KEY =
        "com.juren233.hyperlyricsenhanced.extra.REMOTE_PREFERENCE_KEY"
    const val EXTRA_REMOTE_PREFERENCE_TYPE =
        "com.juren233.hyperlyricsenhanced.extra.REMOTE_PREFERENCE_TYPE"
    const val EXTRA_REMOTE_PREFERENCE_INT =
        "com.juren233.hyperlyricsenhanced.extra.REMOTE_PREFERENCE_INT"
    const val EXTRA_REMOTE_PREFERENCE_BOOLEAN =
        "com.juren233.hyperlyricsenhanced.extra.REMOTE_PREFERENCE_BOOLEAN"
    const val EXTRA_REMOTE_PREFERENCE_LONG =
        "com.juren233.hyperlyricsenhanced.extra.REMOTE_PREFERENCE_LONG"
    const val EXTRA_REMOTE_PREFERENCE_FLOAT =
        "com.juren233.hyperlyricsenhanced.extra.REMOTE_PREFERENCE_FLOAT"
    const val EXTRA_REMOTE_PREFERENCE_STRING =
        "com.juren233.hyperlyricsenhanced.extra.REMOTE_PREFERENCE_STRING"
    const val EXTRA_REMOTE_PREFERENCE_STRING_SET =
        "com.juren233.hyperlyricsenhanced.extra.REMOTE_PREFERENCE_STRING_SET"
    const val CLASSIC_AOD_FOCUS_REFRESH_AUTHORITY = AppleMusicPreferenceKeys.CLASSIC_AOD_FOCUS_REFRESH_AUTHORITY
    const val CLASSIC_AOD_FOCUS_REFRESH_METHOD = "refresh"
    const val CLASSIC_AOD_FOCUS_EXTRA_LYRIC_PACKAGE = "lyric_package"
    const val DEBUG_APPLE_PRONUNCIATION_DIAGNOSTIC_METHOD = AppleMusicPreferenceKeys.DEBUG_APPLE_PRONUNCIATION_DIAGNOSTIC_METHOD

    // ================= HOOK & HYPERISLAND KEYS =================
    const val KEY_HOOK_ENABLE_HYPER_ISLAND = "key_hook_enable_hyper_island"
    const val KEY_HOOK_ENABLE_DYNAMIC_ISLAND = "key_hook_enable_dynamic_island"
    const val KEY_HOOK_ENABLE_AOD_LYRICS = AppleMusicPreferenceKeys.KEY_HOOK_ENABLE_AOD_LYRICS
    const val KEY_HOOK_LOCK_SCREEN_AOD_MAIN_TEXT_SIZE =
        "key_hook_lock_screen_aod_main_text_size"
    const val KEY_HOOK_LOCK_SCREEN_AOD_BACKING_TEXT_SIZE =
        "key_hook_lock_screen_aod_backing_text_size"
    const val KEY_HOOK_LOCK_SCREEN_AOD_TRANSLATION_TEXT_SIZE =
        "key_hook_lock_screen_aod_translation_text_size"
    const val KEY_HOOK_LOCK_SCREEN_AOD_SHOW_NEXT_LYRIC =
        "key_hook_lock_screen_aod_show_next_lyric"
    const val KEY_HOOK_LOCK_SCREEN_AOD_NEXT_LYRIC_STYLE =
        "key_hook_lock_screen_aod_next_lyric_style"
    const val KEY_HOOK_LOCK_SCREEN_AOD_DUET_LYRICS =
        "key_hook_lock_screen_aod_duet_lyrics"
    const val KEY_HOOK_LOCK_SCREEN_AOD_CENTER_GROUP_VOCALS =
        "key_hook_lock_screen_aod_center_group_vocals"
    const val KEY_HOOK_LOCK_SCREEN_AOD_CENTER_NON_DUET_SONG =
        "key_hook_lock_screen_aod_center_non_duet_song"
    const val KEY_HOOK_LOCK_SCREEN_AOD_PAUSE_STYLE =
        "key_hook_lock_screen_aod_pause_style"
    const val KEY_HOOK_LOCK_SCREEN_AOD_TRANSLATION_DISPLAY =
        "key_hook_lock_screen_aod_translation_display"
    const val KEY_HOOK_LOCK_SCREEN_AOD_TRANSLATION_FALLBACK =
        "key_hook_lock_screen_aod_translation_fallback"
    const val KEY_HOOK_LOCK_SCREEN_AOD_SWAP_TRANSLATION =
        "key_hook_lock_screen_aod_swap_translation"
    const val KEY_HOOK_LOCK_SCREEN_AOD_NEXT_SONG_PREVIEW =
        "key_hook_lock_screen_aod_next_song_preview"
    const val KEY_HOOK_LOCK_SCREEN_AOD_NEXT_SONG_PREVIEW_POSITION =
        "key_hook_lock_screen_aod_next_song_preview_position"
    const val KEY_HOOK_LOCK_SCREEN_AOD_HIDE_PURE_MUSIC_PLACEHOLDER =
        "key_hook_lock_screen_aod_hide_pure_music_placeholder"
    const val KEY_HOOK_LOCK_SCREEN_AOD_WORD_SYNC_EFFECT =
        "key_hook_lock_screen_aod_word_sync_effect"
    const val KEY_HOOK_LOCK_SCREEN_AOD_INTERLUDE_DOTS =
        "key_hook_lock_screen_aod_interlude_dots"
    const val KEY_HOOK_LOCK_SCREEN_AOD_LYRIC_SCROLL =
        "key_hook_lock_screen_aod_lyric_scroll"
    const val KEY_HOOK_LOCK_SCREEN_AOD_STYLE =
        AppleMusicPreferenceKeys.KEY_HOOK_LOCK_SCREEN_AOD_STYLE
    const val KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ORIENTATION =
        "key_hook_lock_screen_aod_standby_orientation"
    const val KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ANIMATED_COVER =
        AppleMusicPreferenceKeys.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ANIMATED_COVER
    const val KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_LOCK_SCREEN_COVER_TAP =
        "key_hook_lock_screen_aod_standby_lock_screen_cover_tap"
    const val KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_PREVENT_SCREEN_OFF =
        "key_hook_lock_screen_aod_standby_prevent_screen_off"
    const val KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_WORD_SYNC_EFFECT =
        "key_hook_lock_screen_aod_standby_word_sync_effect"
    const val KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_WORD_HIGHLIGHT_HDR =
        "key_hook_lock_screen_aod_standby_word_highlight_hdr"
    const val KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_INTERLUDE_DOTS =
        "key_hook_lock_screen_aod_standby_interlude_dots"
    const val KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_LYRIC_SCROLL =
        "key_hook_lock_screen_aod_standby_lyric_scroll"
    const val KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_BURN_IN_PROTECTION =
        "key_hook_lock_screen_aod_standby_burn_in_protection"
    const val KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_MANUAL_EXIT_MODE =
        "key_hook_lock_screen_aod_standby_manual_exit_mode"
    const val KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_BLUR_EFFECT =
        "key_hook_lock_screen_aod_standby_blur_effect"
    const val KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_BLUR_ANIMATION =
        "key_hook_lock_screen_aod_standby_blur_animation"
    const val KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NATIVE_BLUR_MIN_RADIUS_DP =
        "key_hook_lock_screen_aod_standby_native_blur_min_radius_dp"
    const val KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NATIVE_BLUR_MAX_RADIUS_DP =
        "key_hook_lock_screen_aod_standby_native_blur_max_radius_dp"
    const val KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ADVANCED_BLUR_MIN_RADIUS_PX =
        "key_hook_lock_screen_aod_standby_advanced_blur_min_radius_px"
    const val KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ADVANCED_BLUR_MAX_RADIUS_PX =
        "key_hook_lock_screen_aod_standby_advanced_blur_max_radius_px"
    const val KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_MODE =
        "key_hook_lock_screen_aod_standby_clock_mode"
    const val KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_SHOW_SECONDS =
        "key_hook_lock_screen_aod_standby_clock_show_seconds"
    const val KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_EXTRA_FLAGS =
        "key_hook_lock_screen_aod_standby_clock_extra_flags"
    const val KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NOTIFICATION_MODE =
        "key_hook_lock_screen_aod_standby_notification_mode"
    const val KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NOTIFICATION_APP_WHITELIST =
        "key_hook_lock_screen_aod_standby_notification_app_whitelist"
    const val KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_STYLE =
        "key_hook_lock_screen_aod_standby_no_lyric_style"
    const val KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_WIDGETS =
        "key_hook_lock_screen_aod_standby_no_lyric_widgets"
    const val KEY_HOOK_CLASSIC_AOD_MAIN_TEXT_SIZE =
        "key_hook_classic_aod_main_text_size"
    const val KEY_HOOK_CLASSIC_AOD_BACKING_TEXT_SIZE =
        "key_hook_classic_aod_backing_text_size"
    const val KEY_HOOK_CLASSIC_AOD_TRANSLATION_TEXT_SIZE =
        "key_hook_classic_aod_translation_text_size"
    const val KEY_HOOK_CLASSIC_AOD_SHOW_NEXT_LYRIC =
        "key_hook_classic_aod_show_next_lyric"
    const val KEY_HOOK_CLASSIC_AOD_NEXT_LYRIC_STYLE =
        "key_hook_classic_aod_next_lyric_style"
    const val KEY_HOOK_CLASSIC_AOD_DUET_LYRICS =
        "key_hook_classic_aod_duet_lyrics"
    const val KEY_HOOK_CLASSIC_AOD_CENTER_GROUP_VOCALS =
        "key_hook_classic_aod_center_group_vocals"
    const val KEY_HOOK_CLASSIC_AOD_CENTER_NON_DUET_SONG =
        "key_hook_classic_aod_center_non_duet_song"
    const val KEY_HOOK_CLASSIC_AOD_PAUSE_STYLE =
        "key_hook_classic_aod_pause_style"
    const val KEY_HOOK_CLASSIC_AOD_TRANSLATION_DISPLAY =
        "key_hook_classic_aod_translation_display"
    const val KEY_HOOK_CLASSIC_AOD_TRANSLATION_FALLBACK =
        "key_hook_classic_aod_translation_fallback"
    const val KEY_HOOK_CLASSIC_AOD_SWAP_TRANSLATION =
        "key_hook_classic_aod_swap_translation"
    const val KEY_HOOK_CLASSIC_AOD_SONG_INFO_FORMAT =
        "key_hook_classic_aod_song_info_style"
    const val KEY_HOOK_CLASSIC_AOD_SONG_INFO_DISPLAY_STYLE =
        "key_hook_classic_aod_song_info_display_style"
    const val KEY_HOOK_CLASSIC_AOD_SONG_INFO_POSITION =
        "key_hook_classic_aod_song_info_position"
    const val KEY_HOOK_CLASSIC_AOD_SONG_INFO_TEXT_SIZE =
        "key_hook_classic_aod_song_info_text_size"
    const val KEY_HOOK_CLASSIC_AOD_SONG_INFO_SHOW_ICON =
        "key_hook_classic_aod_song_info_show_icon"
    const val KEY_HOOK_CLASSIC_AOD_NEXT_SONG_PREVIEW =
        "key_hook_classic_aod_next_song_preview"
    const val KEY_HOOK_CLASSIC_AOD_NEXT_SONG_PREVIEW_POSITION =
        "key_hook_classic_aod_next_song_preview_position"
    const val KEY_HOOK_CLASSIC_AOD_HIDE_PURE_MUSIC_PLACEHOLDER =
        "key_hook_classic_aod_hide_pure_music_placeholder"
    const val KEY_HOOK_CLASSIC_AOD_WORD_SYNC_EFFECT =
        "key_hook_classic_aod_word_sync_effect"
    const val KEY_HOOK_CLASSIC_AOD_INTERLUDE_DOTS =
        "key_hook_classic_aod_interlude_dots"
    const val KEY_HOOK_CLASSIC_AOD_LYRIC_SCROLL =
        "key_hook_classic_aod_lyric_scroll"
    const val KEY_HOOK_LYRIC_MODE = "key_hook_lyric_mode"
    /** 横屏时使用的歌词模式；[HOOK_LYRIC_MODE_FOLLOW_PORTRAIT] 表示跟随竖屏（[KEY_HOOK_LYRIC_MODE]）。 */
    const val KEY_HOOK_LYRIC_MODE_LANDSCAPE = "key_hook_lyric_mode_landscape"
    const val KEY_HOOK_LYRIC_SOURCE = "key_hook_lyric_source"
    const val DEFAULT_HOOK_LYRIC_SOURCE = "lyricon"

    /**
     * 模块 app 侧发布的“存在 MediaSession 的包集合”快照
     * （格式见 [com.juren233.hyperlyricsenhanced.root.source.ActiveMediaSessionSnapshot]），
     * SystemUI 侧据此阻断 Provider 的僵尸发布（AOD-LYRICS-004）。
     */
    const val KEY_ACTIVE_MEDIA_SESSION_PACKAGES = "key_active_media_session_packages"
    const val KEY_HOOK_LYRICON_PROVIDER_DELAY_PREFIX = "key_hook_lyricon_provider_delay_"

    // --- 官方插件后台自动更新（HLE 插件化计划 1.3） ---
    const val KEY_PROVIDER_AUTO_UPDATE_LAST_CHECK = "key_provider_auto_update_last_check"

    /** 上次进入 App 时看到的版本号：安装/升级后的首次进入要补一次检查。 */
    const val KEY_PROVIDER_AUTO_UPDATE_LAST_SEEN_VERSION_CODE =
        "key_provider_auto_update_last_seen_version_code"

    /** 打开 App 时的检查节流间隔（小时）。0=不开启，24=仅后台 24 小时周期。 */
    const val KEY_PROVIDER_AUTO_UPDATE_INTERVAL_HOURS = "key_provider_auto_update_interval_hours"
    const val KEY_PROVIDER_AUTO_UPDATE_CUSTOM_MODE = "key_provider_auto_update_custom_mode"
    const val KEY_PROVIDER_AUTO_UPDATE_CUSTOM_HOURS = "key_provider_auto_update_custom_hours"
    const val DEFAULT_PROVIDER_AUTO_UPDATE_INTERVAL_HOURS = 6

    /** 已废弃的布尔开关，仅用于一次性迁移到间隔偏好。 */
    const val KEY_PROVIDER_AUTO_UPDATE = "key_provider_auto_update"

    /** 目标进程插件状态快照的本地缓存（root 读回成功后写入，后台更新直接使用）。 */
    const val KEY_PROVIDER_TARGET_STATE_CACHE = "key_provider_target_state_cache"

    const val KEY_HOOK_REMOVE_CJK_LYRIC_SPACES =
        "key_hook_remove_cjk_lyric_spaces"
    const val KEY_HOOK_SIMPLIFY_TRADITIONAL_LYRICS =
        "key_hook_simplify_traditional_lyrics"


    const val KEY_HOOK_EARLY_NEXT_LINE_PREVIEW = "key_hook_early_next_line_preview"
    const val KEY_HOOK_EARLY_NEXT_LINE_PREVIEW_CUSTOM_MS =
        "key_hook_early_next_line_preview_custom_ms"
    const val DEFAULT_HOOK_EARLY_NEXT_LINE_PREVIEW = 0
    const val EARLY_NEXT_LINE_PREVIEW_CUSTOM = 6
    const val DEFAULT_HOOK_EARLY_NEXT_LINE_PREVIEW_CUSTOM_MS = 100

    const val KEY_HOOK_ISLAND_LEFT_ALBUM = "key_hook_island_left_album"
    const val KEY_HOOK_ISLAND_ALBUM_COVER_STYLE = "key_hook_island_album_cover_style"
    const val KEY_HOOK_ISLAND_ALBUM_COVER_STYLE_APP_WHITELIST =
        "key_hook_island_album_cover_style_app_whitelist"
    /** 保存封面样式白名单时当时的音乐 App 目录；用来让之后新适配的 App 默认启用，不把用户关掉的打开。 */
    const val KEY_HOOK_ISLAND_ALBUM_COVER_STYLE_APP_WHITELIST_SEEN_CATALOG =
        "key_hook_island_album_cover_style_app_whitelist_seen_catalog"
    /** 封面样式「应用 logo」的着色方式，取值见 ISLAND_APP_LOGO_TINT_*。 */
    const val KEY_HOOK_ISLAND_APP_LOGO_TINT_MODE = "key_hook_island_app_logo_tint_mode"
    /** 「logo 着色」选「自定义」时的颜色。 */
    const val KEY_HOOK_ISLAND_APP_LOGO_CUSTOM_COLOR = "key_hook_island_app_logo_custom_color"
    const val KEY_HOOK_ISLAND_INTERLUDE_MINIMAL_DISPLAY =
        "key_hook_island_interlude_minimal_display"
    /** 极简显示期间岛右侧显示的内容，取值见 ISLAND_INTERLUDE_MINIMAL_RIGHT_*。 */
    const val KEY_HOOK_ISLAND_INTERLUDE_MINIMAL_RIGHT =
        "key_hook_island_interlude_minimal_right"
    const val KEY_HOOK_ISLAND_PURE_MUSIC_MODE = "key_hook_island_pure_music_mode"
    const val KEY_HOOK_ISLAND_PURE_MUSIC_KEYWORDS = "key_hook_island_pure_music_keywords"
    /** 保存关键词时当时的预设列表；用来只并入之后新增的预设，不把用户删掉的加回来。 */
    const val KEY_HOOK_ISLAND_PURE_MUSIC_KEYWORDS_SEEN_DEFAULTS =
        "key_hook_island_pure_music_keywords_seen_defaults"
    /** 「歌曲信息」状态下右侧歌名与歌手的位置，取值为 ISLAND_LYRIC_POSITION_CENTER / ISLAND_LYRIC_POSITION_RIGHT。 */
    const val KEY_HOOK_ISLAND_PURE_MUSIC_SONG_INFO_POSITION =
        "key_hook_island_pure_music_song_info_position"
    /** 「歌曲信息」状态下显示音频律动（「音频律动常驻」关闭时才在设置中出现）。 */
    const val KEY_HOOK_ISLAND_PURE_MUSIC_SONG_INFO_RHYTHM =
        "key_hook_island_pure_music_song_info_rhythm"
    const val KEY_HOOK_ISLAND_CONTENT_LEFT = "key_hook_island_content_left"
    const val KEY_HOOK_ISLAND_CONTENT_RIGHT = "key_hook_island_content_right"
    const val KEY_HOOK_ISLAND_LEFT_PADDING_LEFT = "key_hook_island_left_padding_left"
    const val KEY_HOOK_ISLAND_LEFT_PADDING_RIGHT = "key_hook_island_left_padding_right"
    const val KEY_HOOK_ISLAND_RIGHT_PADDING_LEFT = "key_hook_island_right_padding_left"
    const val KEY_HOOK_ISLAND_RIGHT_PADDING_RIGHT = "key_hook_island_right_padding_right"
    /** 旧键：左右各自的文字长度上限，现只作迁移输入，规则见 [IslandSideLength]。 */
    const val KEY_HOOK_ISLAND_LEFT_CONTENT_MAX_WIDTH = "key_hook_island_left_content_max_width"
    const val KEY_HOOK_ISLAND_RIGHT_CONTENT_MAX_WIDTH = "key_hook_island_right_content_max_width"
    /** 单侧长度（dp）：含封面或律动占位的单侧总预算，0 为不限，规则见 [IslandSideLength]。 */
    const val KEY_HOOK_ISLAND_SIDE_LENGTH = "key_hook_island_side_length"
    const val KEY_HOOK_ISLAND_DYNAMIC_LIMIT = "key_hook_island_dynamic_limit"
    const val KEY_HOOK_ISLAND_DYNAMIC_WIDTH = "key_hook_island_dynamic_width"
    const val KEY_HOOK_ISLAND_DUET_FIXED_LENGTH = "key_hook_island_duet_fixed_length"
    const val KEY_HOOK_ISLAND_BEHAVIOR_AFTER_PAUSE = "key_hook_island_behavior_after_pause"
    const val KEY_HOOK_ISLAND_FORCE_NEXT_SONG_AT_END = "key_hook_island_force_next_song_at_end"
    const val KEY_HOOK_ISLAND_NEXT_SONG_DURATION = "key_hook_island_next_song_duration"
    const val KEY_HOOK_ISLAND_NEXT_SONG_PREVIEW_STYLE =
        "key_hook_island_next_song_preview_style"
    const val KEY_HOOK_ISLAND_NEXT_SONG_PREVIEW_POSITION =
        "key_hook_island_next_song_preview_position"
    const val KEY_HOOK_ISLAND_NEXT_SONG_PREVIEW_WEIGHT =
        "key_hook_island_next_song_preview_weight"
    const val KEY_HOOK_NOTIFICATION_MEDIA_AMBIENT_FLOW_MODE =
        "key_hook_notification_media_ambient_flow_mode"
    const val KEY_HOOK_NOTIFICATION_MEDIA_AMBIENT_FLOW_PAUSE_RESTORE_DEFAULT =
        "key_hook_notification_media_ambient_flow_pause_restore_default"
    const val KEY_HOOK_ISLAND_EXPANDED_MEDIA_AMBIENT_FLOW_MODE =
        "key_hook_island_expanded_media_ambient_flow_mode"
    const val KEY_HOOK_NOTIFICATION_MEDIA_CARD_THEME =
        "key_hook_notification_media_card_theme"
    const val KEY_HOOK_NOTIFICATION_MEDIA_COVER_STYLE =
        "key_hook_notification_media_cover_style"
    const val KEY_HOOK_NOTIFICATION_MEDIA_HIDE_COVER_SOURCE =
        "key_hook_notification_media_hide_cover_source"
    const val KEY_HOOK_NOTIFICATION_MEDIA_HIDE_DEVICE_SWITCH =
        "key_hook_notification_media_hide_device_switch"
    const val KEY_HOOK_NOTIFICATION_MEDIA_BACKGROUND_STYLE =
        "key_hook_notification_media_background_style"
    const val KEY_HOOK_NOTIFICATION_MEDIA_BACKGROUND_BLUR =
        "key_hook_notification_media_background_blur"
    const val KEY_HOOK_NOTIFICATION_MEDIA_BACKGROUND_COLOR_ANIMATION =
        "key_hook_notification_media_background_color_animation"
    const val KEY_HOOK_NOTIFICATION_MEDIA_BACKGROUND_AUTO_INVERT =
        "key_hook_notification_media_background_auto_invert"
    const val KEY_HOOK_NOTIFICATION_MEDIA_SOFT_COVER_TONE =
        "key_hook_notification_media_soft_cover_tone"
    const val KEY_HOOK_ISLAND_EXPANDED_MEDIA_CARD_THEME =
        "key_hook_island_expanded_media_card_theme"
    const val KEY_HOOK_ISLAND_EXPANDED_MEDIA_COVER_STYLE =
        "key_hook_island_expanded_media_cover_style"
    const val KEY_HOOK_ISLAND_EXPANDED_MEDIA_HIDE_COVER_SOURCE =
        "key_hook_island_expanded_media_hide_cover_source"
    const val KEY_HOOK_ISLAND_EXPANDED_MEDIA_HIDE_DEVICE_SWITCH =
        "key_hook_island_expanded_media_hide_device_switch"
    const val KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE =
        "key_hook_island_expanded_media_background_style"
    const val KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_BLUR =
        "key_hook_island_expanded_media_background_blur"
    const val KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_COLOR_ANIMATION =
        "key_hook_island_expanded_media_background_color_animation"
    const val KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_AUTO_INVERT =
        "key_hook_island_expanded_media_background_auto_invert"
    const val KEY_HOOK_ISLAND_EXPANDED_MEDIA_SOFT_COVER_TONE =
        "key_hook_island_expanded_media_soft_cover_tone"

    const val KEY_HOOK_MAX_LEFT_WIDTH = "key_hook_max_left_width"
    const val KEY_HOOK_REMOVE_FOCUS_WHITELIST = "key_hook_remove_focus_whitelist"
    const val KEY_HOOK_REMOVE_ISLAND_WHITELIST = "key_hook_remove_island_whitelist"
    const val KEY_HOOK_UNLOCK_ISLAND_LENGTH = "key_hook_unlock_island_length"
    /** 始终保持超级岛显示：取值见 ISLAND_KEEP_VISIBLE_*。 */
    const val KEY_HOOK_ISLAND_KEEP_VISIBLE = "key_hook_island_keep_visible"

    // ================= STYLE & TYPOGRAPHY KEYS =================
    const val KEY_HOOK_TEXT_SIZE = "key_hook_text_size"
    const val KEY_HOOK_TEXT_SIZE_RATIO = "key_hook_text_size_ratio"
    const val KEY_HOOK_FONT_WEIGHT = "key_hook_font_weight"
    const val KEY_HOOK_FONT_WEIGHT_MODE = "key_hook_font_weight_mode"
    const val KEY_HOOK_FONT_ITALIC = "key_hook_font_italic"
    const val KEY_HOOK_FADING_EDGE_LENGTH = "key_hook_fading_edge_length"
    const val KEY_HOOK_GRADIENT_PROGRESS = "key_hook_gradient_progress"
    const val KEY_HOOK_LYRIC_POSITION = "key_hook_lyric_position"
    const val KEY_HOOK_CENTER_LYRIC = "key_hook_center_lyric"
    const val KEY_HOOK_ISLAND_LEFT_LYRIC_POSITION = "key_hook_island_left_lyric_position"
    const val KEY_HOOK_ISLAND_RIGHT_LYRIC_POSITION = "key_hook_island_right_lyric_position"
    const val KEY_HOOK_CENTER_GROUP_VOCALS = "key_hook_center_group_vocals"
    const val KEY_HOOK_ISLAND_RIGHT_ICON = "key_hook_island_right_icon"
    const val KEY_HOOK_ISLAND_SHORT_LYRIC_SONG_INFO = "key_hook_island_short_lyric_song_info"
    const val KEY_HOOK_ISLAND_MUSIC_WAVE_COLOR = "key_hook_island_music_wave_color"
    const val KEY_HOOK_ISLAND_MUSIC_WAVE_GRADIENT = "key_hook_island_music_wave_gradient"
    const val KEY_HOOK_ISLAND_MUSIC_WAVE_COLOR_MODE = "key_hook_island_music_wave_color_mode"

    // ================= ANIMATION & MARQUEE KEYS =================
    const val KEY_HOOK_ANIM_MODE = "key_hook_anim_mode"
    const val KEY_HOOK_ANIM_ENABLE = "key_hook_anim_enable"
    const val KEY_HOOK_ANIM_ID = "key_hook_anim_id"
    const val KEY_HOOK_SWITCH_ANIM_RATE = "key_hook_switch_anim_rate"
    const val KEY_HOOK_SWITCH_ANIM_CUSTOM_RATE = "key_hook_switch_anim_custom_rate"
    const val KEY_HOOK_MARQUEE_MODE = "key_hook_marquee_mode"
    const val KEY_HOOK_MARQUEE_SPEED = "key_hook_marquee_speed"
    const val KEY_HOOK_MARQUEE_DELAY = "key_hook_marquee_delay"
    const val KEY_HOOK_MARQUEE_LOOP_DELAY = "key_hook_marquee_loop_delay"
    const val KEY_HOOK_MARQUEE_INFINITE = "key_hook_marquee_infinite"
    const val KEY_HOOK_MARQUEE_STOP_END = "key_hook_marquee_stop_end"
    const val KEY_HOOK_MARQUEE_METADATA_SPEED = "key_hook_marquee_metadata_speed"
    const val KEY_HOOK_MARQUEE_METADATA_MODE = "key_hook_marquee_metadata_mode"
    const val KEY_HOOK_MARQUEE_METADATA_DELAY = "key_hook_marquee_metadata_delay"
    const val KEY_HOOK_MARQUEE_METADATA_LOOP_DELAY = "key_hook_marquee_metadata_loop_delay"
    const val KEY_HOOK_MARQUEE_METADATA_INFINITE = "key_hook_marquee_metadata_infinite"

    // ================= SYLLABLE KEYS =================
    const val KEY_HOOK_SYLLABLE_RELATIVE = "key_hook_syllable_relative"
    const val KEY_HOOK_SYLLABLE_HIGHLIGHT = "key_hook_syllable_highlight"

    // ================= TRANSLATION KEYS =================
    const val TRANSLATION_PRONUNCIATION_DISPLAY_OFF = 0
    const val TRANSLATION_PRONUNCIATION_DISPLAY_TRANSLATION = 1
    const val TRANSLATION_PRONUNCIATION_DISPLAY_PRONUNCIATION = 2

    const val KEY_HOOK_TRANSLATION_DISPLAY = "key_hook_translation_display"
    const val KEY_HOOK_TRANSLATION_FALLBACK = "key_hook_translation_fallback"
    const val KEY_HOOK_DISABLE_TRANSLATION = "key_hook_disable_translation"
    const val KEY_HOOK_TRANSLATION_ONLY = "key_hook_translation_only"
    const val KEY_HOOK_SWAP_TRANSLATION = "key_hook_swap_translation"
    const val KEY_HOOK_NEXT_LYRIC_LINE = "key_hook_next_lyric_line"
    /** 旧全岛三档键（不显示 / 第二行 / 右侧），2026-11-19 起只作迁移输入，见 IslandNextLineMode。 */
    const val KEY_HOOK_ISLAND_NEXT_LINE_MODE = "key_hook_island_next_line_mode"
    /** 全岛滚动时下一句歌词的位置：IslandNextLineMode.SECOND_LINE / RIGHT。 */
    const val KEY_HOOK_ISLAND_FULL_NEXT_LINE_POSITION = "key_hook_island_full_next_line_position"
    const val KEY_HOOK_AUTO_SWITCH_TRANSLATION = "key_hook_auto_switch_translation"
    const val KEY_HOOK_ADJACENT_BACKGROUND_TRANSLATION =
        "key_hook_adjacent_background_translation"

    // ================= COLOR KEYS =================
    const val KEY_HOOK_EXTRACT_COVER_TEXT_COLOR = "key_hook_extract_cover_text_color"
    const val KEY_HOOK_EXTRACT_COVER_TEXT_GRADIENT = "key_hook_extract_cover_text_gradient"
    const val KEY_HOOK_CUSTOM_TEXT_COLOR_ENABLED = "key_hook_custom_text_color_enabled"
    const val KEY_HOOK_CUSTOM_TEXT_COLOR = "key_hook_custom_text_color"
    const val KEY_HOOK_STATUS_BAR_TEXT_COLOR = "key_hook_status_bar_text_color"
    const val KEY_HOOK_MONET_TEXT_COLOR = "key_hook_monet_text_color"
    const val KEY_HOOK_ISLAND_GLOW_EXTRACT_COLOR = "key_hook_island_glow_extract_color"
    const val KEY_HOOK_ISLAND_PROGRESS_GLOW = "key_hook_island_progress_glow"
    const val KEY_HOOK_ISLAND_PROGRESS_STYLE = "key_hook_island_progress_style"
    const val KEY_HOOK_ISLAND_PROGRESS_GRADIENT = "key_hook_island_progress_gradient"
    const val KEY_HOOK_ISLAND_PROGRESS_COLOR_MODE = "key_hook_island_progress_color_mode"
    const val KEY_HOOK_ISLAND_PROGRESS_CUSTOM_COLOR = "key_hook_island_progress_custom_color"

    // ================= FONT KEYS =================
    const val KEY_HOOK_CUSTOM_FONT_PATH = "key_hook_custom_font_path"
    const val KEY_HOOK_NARROW_LATIN_FONT = "key_hook_narrow_latin_font"

    // ================= WORD MOTION KEYS =================
    const val KEY_HOOK_WORD_MOTION_ENABLED = "key_hook_word_motion_enabled"
    const val KEY_HOOK_WORD_MOTION_CJK_LIFT = "key_hook_word_motion_cjk_lift"
    const val KEY_HOOK_WORD_MOTION_CJK_WAVE = "key_hook_word_motion_cjk_wave"
    const val KEY_HOOK_WORD_MOTION_LATIN_LIFT = "key_hook_word_motion_latin_lift"
    const val KEY_HOOK_WORD_MOTION_LATIN_WAVE = "key_hook_word_motion_latin_wave"

    // ================= AI TRANSLATION KEYS =================
    const val KEY_HOOK_APPLE_MUSIC_MATCH_ONLINE_TRANSLATION = AppleMusicPreferenceKeys.KEY_HOOK_APPLE_MUSIC_MATCH_ONLINE_TRANSLATION
    const val KEY_HOOK_ONLINE_TRANSLATION_SOURCE_ORDER = AppleMusicPreferenceKeys.KEY_HOOK_ONLINE_TRANSLATION_SOURCE_ORDER
    const val KEY_HOOK_ONLINE_TRANSLATION_AUTO_SELECT_BEST_SOURCE = AppleMusicPreferenceKeys.KEY_HOOK_ONLINE_TRANSLATION_AUTO_SELECT_BEST_SOURCE
    const val KEY_HOOK_ONLINE_TRANSLATION_SOURCE_NETEASE = AppleMusicPreferenceKeys.KEY_HOOK_ONLINE_TRANSLATION_SOURCE_NETEASE
    const val KEY_HOOK_ONLINE_TRANSLATION_SOURCE_QQ = AppleMusicPreferenceKeys.KEY_HOOK_ONLINE_TRANSLATION_SOURCE_QQ
    const val KEY_HOOK_ONLINE_TRANSLATION_SOURCE_KUWO = AppleMusicPreferenceKeys.KEY_HOOK_ONLINE_TRANSLATION_SOURCE_KUWO
    const val KEY_HOOK_ONLINE_TRANSLATION_SOURCE_KUGOU = AppleMusicPreferenceKeys.KEY_HOOK_ONLINE_TRANSLATION_SOURCE_KUGOU
    const val KEY_HOOK_ONLINE_SOURCE_AMLL = AppleMusicPreferenceKeys.KEY_HOOK_ONLINE_SOURCE_AMLL
    const val KEY_HOOK_ONLINE_SOURCE_LUNABEAT = AppleMusicPreferenceKeys.KEY_HOOK_ONLINE_SOURCE_LUNABEAT
    const val KEY_HOOK_ONLINE_TRANSLATION_APP_QISHUI = AppleMusicPreferenceKeys.KEY_HOOK_ONLINE_TRANSLATION_APP_QISHUI
    const val KEY_HOOK_ONLINE_TRANSLATION_APP_SPOTIFY = AppleMusicPreferenceKeys.KEY_HOOK_ONLINE_TRANSLATION_APP_SPOTIFY
    const val KEY_HOOK_ONLINE_TRANSLATION_APP_SALT = AppleMusicPreferenceKeys.KEY_HOOK_ONLINE_TRANSLATION_APP_SALT
    const val KEY_HOOK_ONLINE_TRANSLATION_SALT_PREFER_ONLINE =
        "key_hook_online_translation_salt_prefer_online"
    const val KEY_HOOK_APPLE_MUSIC_CONTENT_UI_LANGUAGE = AppleMusicPreferenceKeys.KEY_HOOK_APPLE_MUSIC_CONTENT_UI_LANGUAGE
    const val KEY_HOOK_APPLE_MUSIC_OVERRIDE_ACCOUNT_LANGUAGE = AppleMusicPreferenceKeys.KEY_HOOK_APPLE_MUSIC_OVERRIDE_ACCOUNT_LANGUAGE
    const val KEY_HOOK_APPLE_MUSIC_LOCALIZED_METADATA_CACHE = AppleMusicPreferenceKeys.KEY_HOOK_APPLE_MUSIC_LOCALIZED_METADATA_CACHE
    const val KEY_HOOK_APPLE_MUSIC_RESTORE_CJK_ORIGINAL_METADATA = AppleMusicPreferenceKeys.KEY_HOOK_APPLE_MUSIC_RESTORE_CJK_ORIGINAL_METADATA
    const val KEY_HOOK_APPLE_MUSIC_NOTIFICATION_OPEN_FULL_PLAYER = AppleMusicPreferenceKeys.KEY_HOOK_APPLE_MUSIC_NOTIFICATION_OPEN_FULL_PLAYER
    const val KEY_HOOK_APPLE_MUSIC_FORCE_CELLULAR_DATA_ENTRY = AppleMusicPreferenceKeys.KEY_HOOK_APPLE_MUSIC_FORCE_CELLULAR_DATA_ENTRY
    const val KEY_HOOK_APPLE_MUSIC_LYRICS_IMAGE_EXPORT = AppleMusicPreferenceKeys.KEY_HOOK_APPLE_MUSIC_LYRICS_IMAGE_EXPORT
    const val KEY_HOOK_APPLE_MUSIC_LYRICS_IMAGE_BACKGROUND = AppleMusicPreferenceKeys.KEY_HOOK_APPLE_MUSIC_LYRICS_IMAGE_BACKGROUND
    const val KEY_HOOK_APPLE_MUSIC_LYRICS_IMAGE_BACKGROUND_COLOR = AppleMusicPreferenceKeys.KEY_HOOK_APPLE_MUSIC_LYRICS_IMAGE_BACKGROUND_COLOR
    const val KEY_HOOK_APPLE_MUSIC_LYRICS_IMAGE_QR_CODE = AppleMusicPreferenceKeys.KEY_HOOK_APPLE_MUSIC_LYRICS_IMAGE_QR_CODE
    const val KEY_HOOK_APPLE_MUSIC_LYRICS_IMAGE_CUSTOM_COLOR_CARD_SHADOW = AppleMusicPreferenceKeys.KEY_HOOK_APPLE_MUSIC_LYRICS_IMAGE_CUSTOM_COLOR_CARD_SHADOW
    const val KEY_HOOK_APPLE_MUSIC_LYRICS_IMAGE_CUSTOM_IMAGE_CARD_SHADOW = AppleMusicPreferenceKeys.KEY_HOOK_APPLE_MUSIC_LYRICS_IMAGE_CUSTOM_IMAGE_CARD_SHADOW
    /** Core-only: custom background blur, 0..100 (share of the image's short side, see the editor). */
    const val KEY_HOOK_APPLE_MUSIC_LYRICS_IMAGE_BACKGROUND_BLUR = "key_hook_apple_music_lyrics_image_background_blur"
    /** Core-only: custom background brightness, -100..100. */
    const val KEY_HOOK_APPLE_MUSIC_LYRICS_IMAGE_BACKGROUND_BRIGHTNESS = "key_hook_apple_music_lyrics_image_background_brightness"
    const val KEY_HOOK_APPLE_MUSIC_VOLUME_BALANCE = AppleMusicPreferenceKeys.KEY_HOOK_APPLE_MUSIC_VOLUME_BALANCE
    const val KEY_HOOK_APPLE_MUSIC_PREVENT_NETWORK_AUTO_SKIP = AppleMusicPreferenceKeys.KEY_HOOK_APPLE_MUSIC_PREVENT_NETWORK_AUTO_SKIP
    const val KEY_HOOK_APPLE_MUSIC_SIMPLIFY_TRADITIONAL_CONTENT = AppleMusicPreferenceKeys.KEY_HOOK_APPLE_MUSIC_SIMPLIFY_TRADITIONAL_CONTENT
    const val KEY_HOOK_APPLE_MUSIC_NATIVE_ONLINE_TRANSLATION = AppleMusicPreferenceKeys.KEY_HOOK_APPLE_MUSIC_NATIVE_ONLINE_TRANSLATION
    const val KEY_HOOK_APPLE_MUSIC_FILL_MISSING_LYRICS = AppleMusicPreferenceKeys.KEY_HOOK_APPLE_MUSIC_FILL_MISSING_LYRICS
    const val KEY_HOOK_APPLE_MUSIC_HIDE_MANDARIN_PINYIN = AppleMusicPreferenceKeys.KEY_HOOK_APPLE_MUSIC_HIDE_MANDARIN_PINYIN
    const val KEY_HOOK_APPLE_MUSIC_ALWAYS_SHOW_SOURCE_SWITCH = AppleMusicPreferenceKeys.KEY_HOOK_APPLE_MUSIC_ALWAYS_SHOW_SOURCE_SWITCH
    const val KEY_HOOK_APPLE_MUSIC_SOURCE_SEARCH_TIMING = AppleMusicPreferenceKeys.KEY_HOOK_APPLE_MUSIC_SOURCE_SEARCH_TIMING
    const val KEY_HOOK_APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE = AppleMusicPreferenceKeys.KEY_HOOK_APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE
    const val KEY_HOOK_APPLE_MUSIC_LYRICS_BLUR_EFFECT = AppleMusicPreferenceKeys.KEY_HOOK_APPLE_MUSIC_LYRICS_BLUR_EFFECT
    const val KEY_HOOK_APPLE_MUSIC_LYRICS_BLUR_ANIMATION = AppleMusicPreferenceKeys.KEY_HOOK_APPLE_MUSIC_LYRICS_BLUR_ANIMATION
    const val KEY_HOOK_APPLE_MUSIC_COMPLETE_CJK_LYRICS_HIGHLIGHT = AppleMusicPreferenceKeys.KEY_HOOK_APPLE_MUSIC_COMPLETE_CJK_LYRICS_HIGHLIGHT
    const val KEY_HOOK_APPLE_MUSIC_LYRICS_HIGHLIGHT_HDR = AppleMusicPreferenceKeys.KEY_HOOK_APPLE_MUSIC_LYRICS_HIGHLIGHT_HDR
    const val KEY_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_MIN_RADIUS_DP = AppleMusicPreferenceKeys.KEY_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_MIN_RADIUS_DP
    const val KEY_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_MAX_RADIUS_DP = AppleMusicPreferenceKeys.KEY_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_MAX_RADIUS_DP
    const val KEY_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_MIN_RADIUS_PX = AppleMusicPreferenceKeys.KEY_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_MIN_RADIUS_PX
    const val KEY_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_MAX_RADIUS_PX = AppleMusicPreferenceKeys.KEY_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_MAX_RADIUS_PX
    const val KEY_HOOK_APPLE_MUSIC_FOLLOW_SYSTEM_FONT = AppleMusicPreferenceKeys.KEY_HOOK_APPLE_MUSIC_FOLLOW_SYSTEM_FONT
    const val KEY_HOOK_APPLE_MUSIC_FOLLOW_SYSTEM_FONT_WEIGHT = AppleMusicPreferenceKeys.KEY_HOOK_APPLE_MUSIC_FOLLOW_SYSTEM_FONT_WEIGHT
    const val KEY_HOOK_AI_TRANS_ENABLE = "key_hook_ai_trans_enable"
    const val KEY_HOOK_AI_TRANS_AUTO_IGNORE_CHINESE = "key_hook_ai_trans_auto_ignore_chinese"
    const val KEY_HOOK_AI_TRANS_SKIP_EXISTING_TRANSLATION = "key_hook_ai_trans_skip_existing_translation"
    const val KEY_HOOK_AI_TRANS_FORCE_OVERRIDE = "key_hook_ai_trans_force_override"
    const val KEY_HOOK_AI_TRANS_PROVIDER = "key_hook_ai_trans_provider"
    const val KEY_HOOK_AI_TRANS_API_KEY = "key_hook_ai_trans_api_key"
    const val KEY_HOOK_AI_TRANS_MODEL = "key_hook_ai_trans_model"
    const val KEY_HOOK_AI_TRANS_BASE_URL = "key_hook_ai_trans_base_url"
    const val KEY_HOOK_AI_TRANS_TARGET_LANG = "key_hook_ai_trans_target_lang"
    const val KEY_HOOK_AI_TRANS_PROMPT = "key_hook_ai_trans_prompt"
    const val KEY_HOOK_AI_TRANS_TEMPERATURE = "key_hook_ai_trans_temperature"
    const val KEY_HOOK_AI_TRANS_TOP_P = "key_hook_ai_trans_top_p"
    const val KEY_HOOK_AI_TRANS_MAX_TOKENS = "key_hook_ai_trans_max_tokens"

    // ================= DEFAULTS =================
    const val HOOK_LYRIC_MODE_SINGLE_SIDE = 0
    const val HOOK_LYRIC_MODE_FULL_ISLAND = 1
    const val HOOK_LYRIC_MODE_SEPARATED = 2
    const val DEFAULT_HOOK_LYRIC_MODE = HOOK_LYRIC_MODE_SINGLE_SIDE
    const val HOOK_LYRIC_MODE_FOLLOW_PORTRAIT = -1
    const val DEFAULT_HOOK_LYRIC_MODE_LANDSCAPE = HOOK_LYRIC_MODE_FOLLOW_PORTRAIT
    const val DEFAULT_HOOK_LYRICON_PROVIDER_DELAY = 0
    const val DEFAULT_HOOK_REMOVE_CJK_LYRIC_SPACES = false
    const val DEFAULT_HOOK_SIMPLIFY_TRADITIONAL_LYRICS = false
    const val APPLE_MUSIC_CONTENT_UI_LANGUAGE_NONE = AppleMusicPreferenceKeys.APPLE_MUSIC_CONTENT_UI_LANGUAGE_NONE
    const val APPLE_MUSIC_CONTENT_UI_LANGUAGE_ZH_HANS_CN = AppleMusicPreferenceKeys.APPLE_MUSIC_CONTENT_UI_LANGUAGE_ZH_HANS_CN
    const val APPLE_MUSIC_CONTENT_UI_LANGUAGE_ZH_HANS_US = AppleMusicPreferenceKeys.APPLE_MUSIC_CONTENT_UI_LANGUAGE_ZH_HANS_US
    const val APPLE_MUSIC_CONTENT_UI_LANGUAGE_ZH_HANT_HK = AppleMusicPreferenceKeys.APPLE_MUSIC_CONTENT_UI_LANGUAGE_ZH_HANT_HK
    const val APPLE_MUSIC_CONTENT_UI_LANGUAGE_ZH_HANT_TW = AppleMusicPreferenceKeys.APPLE_MUSIC_CONTENT_UI_LANGUAGE_ZH_HANT_TW
    const val APPLE_MUSIC_CONTENT_UI_LANGUAGE_KO_KR = AppleMusicPreferenceKeys.APPLE_MUSIC_CONTENT_UI_LANGUAGE_KO_KR
    const val APPLE_MUSIC_CONTENT_UI_LANGUAGE_JA_JP = AppleMusicPreferenceKeys.APPLE_MUSIC_CONTENT_UI_LANGUAGE_JA_JP
    const val DEFAULT_HOOK_APPLE_MUSIC_CONTENT_UI_LANGUAGE = AppleMusicPreferenceKeys.DEFAULT_HOOK_APPLE_MUSIC_CONTENT_UI_LANGUAGE
    const val DEFAULT_HOOK_APPLE_MUSIC_OVERRIDE_ACCOUNT_LANGUAGE = AppleMusicPreferenceKeys.DEFAULT_HOOK_APPLE_MUSIC_OVERRIDE_ACCOUNT_LANGUAGE
    const val DEFAULT_HOOK_APPLE_MUSIC_LOCALIZED_METADATA_CACHE = AppleMusicPreferenceKeys.DEFAULT_HOOK_APPLE_MUSIC_LOCALIZED_METADATA_CACHE
    const val DEFAULT_HOOK_APPLE_MUSIC_RESTORE_CJK_ORIGINAL_METADATA = AppleMusicPreferenceKeys.DEFAULT_HOOK_APPLE_MUSIC_RESTORE_CJK_ORIGINAL_METADATA
    const val DEFAULT_HOOK_APPLE_MUSIC_NOTIFICATION_OPEN_FULL_PLAYER = AppleMusicPreferenceKeys.DEFAULT_HOOK_APPLE_MUSIC_NOTIFICATION_OPEN_FULL_PLAYER
    const val DEFAULT_HOOK_APPLE_MUSIC_FORCE_CELLULAR_DATA_ENTRY = AppleMusicPreferenceKeys.DEFAULT_HOOK_APPLE_MUSIC_FORCE_CELLULAR_DATA_ENTRY
    const val DEFAULT_HOOK_APPLE_MUSIC_LYRICS_IMAGE_EXPORT = AppleMusicPreferenceKeys.DEFAULT_HOOK_APPLE_MUSIC_LYRICS_IMAGE_EXPORT
    const val APPLE_MUSIC_LYRICS_IMAGE_BACKGROUND_COVER_BLUR = AppleMusicPreferenceKeys.APPLE_MUSIC_LYRICS_IMAGE_BACKGROUND_COVER_BLUR
    const val APPLE_MUSIC_LYRICS_IMAGE_BACKGROUND_COVER_COLOR = AppleMusicPreferenceKeys.APPLE_MUSIC_LYRICS_IMAGE_BACKGROUND_COVER_COLOR
    const val APPLE_MUSIC_LYRICS_IMAGE_BACKGROUND_CUSTOM_COLOR = AppleMusicPreferenceKeys.APPLE_MUSIC_LYRICS_IMAGE_BACKGROUND_CUSTOM_COLOR
    const val APPLE_MUSIC_LYRICS_IMAGE_BACKGROUND_CUSTOM_IMAGE = AppleMusicPreferenceKeys.APPLE_MUSIC_LYRICS_IMAGE_BACKGROUND_CUSTOM_IMAGE
    const val DEFAULT_HOOK_APPLE_MUSIC_LYRICS_IMAGE_BACKGROUND = AppleMusicPreferenceKeys.DEFAULT_HOOK_APPLE_MUSIC_LYRICS_IMAGE_BACKGROUND
    const val DEFAULT_HOOK_APPLE_MUSIC_LYRICS_IMAGE_BACKGROUND_COLOR = AppleMusicPreferenceKeys.DEFAULT_HOOK_APPLE_MUSIC_LYRICS_IMAGE_BACKGROUND_COLOR
    const val DEFAULT_HOOK_APPLE_MUSIC_LYRICS_IMAGE_QR_CODE = AppleMusicPreferenceKeys.DEFAULT_HOOK_APPLE_MUSIC_LYRICS_IMAGE_QR_CODE
    const val DEFAULT_HOOK_APPLE_MUSIC_LYRICS_IMAGE_CARD_SHADOW = AppleMusicPreferenceKeys.DEFAULT_HOOK_APPLE_MUSIC_LYRICS_IMAGE_CARD_SHADOW
    const val DEFAULT_HOOK_APPLE_MUSIC_LYRICS_IMAGE_BACKGROUND_BLUR = 0
    const val DEFAULT_HOOK_APPLE_MUSIC_LYRICS_IMAGE_BACKGROUND_BRIGHTNESS = 0
    const val DEFAULT_HOOK_APPLE_MUSIC_VOLUME_BALANCE = AppleMusicPreferenceKeys.DEFAULT_HOOK_APPLE_MUSIC_VOLUME_BALANCE
    const val DEFAULT_HOOK_APPLE_MUSIC_PREVENT_NETWORK_AUTO_SKIP = AppleMusicPreferenceKeys.DEFAULT_HOOK_APPLE_MUSIC_PREVENT_NETWORK_AUTO_SKIP
    const val DEFAULT_HOOK_APPLE_MUSIC_SIMPLIFY_TRADITIONAL_CONTENT = AppleMusicPreferenceKeys.DEFAULT_HOOK_APPLE_MUSIC_SIMPLIFY_TRADITIONAL_CONTENT
    const val DEFAULT_HOOK_APPLE_MUSIC_NATIVE_ONLINE_TRANSLATION = AppleMusicPreferenceKeys.DEFAULT_HOOK_APPLE_MUSIC_NATIVE_ONLINE_TRANSLATION
    const val DEFAULT_HOOK_APPLE_MUSIC_FILL_MISSING_LYRICS = AppleMusicPreferenceKeys.DEFAULT_HOOK_APPLE_MUSIC_FILL_MISSING_LYRICS
    const val DEFAULT_HOOK_APPLE_MUSIC_HIDE_MANDARIN_PINYIN = AppleMusicPreferenceKeys.DEFAULT_HOOK_APPLE_MUSIC_HIDE_MANDARIN_PINYIN
    const val DEFAULT_HOOK_APPLE_MUSIC_ALWAYS_SHOW_SOURCE_SWITCH = AppleMusicPreferenceKeys.DEFAULT_HOOK_APPLE_MUSIC_ALWAYS_SHOW_SOURCE_SWITCH
    const val APPLE_MUSIC_SOURCE_SEARCH_TIMING_ON_DIALOG_OPEN = AppleMusicPreferenceKeys.APPLE_MUSIC_SOURCE_SEARCH_TIMING_ON_DIALOG_OPEN
    const val APPLE_MUSIC_SOURCE_SEARCH_TIMING_ON_PLAYBACK_START = AppleMusicPreferenceKeys.APPLE_MUSIC_SOURCE_SEARCH_TIMING_ON_PLAYBACK_START
    const val DEFAULT_HOOK_APPLE_MUSIC_SOURCE_SEARCH_TIMING = AppleMusicPreferenceKeys.DEFAULT_HOOK_APPLE_MUSIC_SOURCE_SEARCH_TIMING
    const val APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE_OFF = AppleMusicPreferenceKeys.APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE_OFF
    const val APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE_TTML_ONLY = AppleMusicPreferenceKeys.APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE_TTML_ONLY
    const val APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE_ALL = AppleMusicPreferenceKeys.APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE_ALL
    const val DEFAULT_HOOK_APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE = AppleMusicPreferenceKeys.DEFAULT_HOOK_APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE
    const val APPLE_MUSIC_LYRICS_BLUR_EFFECT_OFF = AppleMusicPreferenceKeys.APPLE_MUSIC_LYRICS_BLUR_EFFECT_OFF
    const val APPLE_MUSIC_LYRICS_BLUR_EFFECT_NATIVE = 1
    const val APPLE_MUSIC_LYRICS_BLUR_EFFECT_ADVANCED_MATERIAL = 2
    const val DEFAULT_HOOK_APPLE_MUSIC_LYRICS_BLUR_EFFECT = AppleMusicPreferenceKeys.DEFAULT_HOOK_APPLE_MUSIC_LYRICS_BLUR_EFFECT
    const val DEFAULT_HOOK_APPLE_MUSIC_LYRICS_BLUR_ANIMATION = AppleMusicPreferenceKeys.DEFAULT_HOOK_APPLE_MUSIC_LYRICS_BLUR_ANIMATION
    const val DEFAULT_HOOK_APPLE_MUSIC_COMPLETE_CJK_LYRICS_HIGHLIGHT = AppleMusicPreferenceKeys.DEFAULT_HOOK_APPLE_MUSIC_COMPLETE_CJK_LYRICS_HIGHLIGHT
    const val DEFAULT_HOOK_APPLE_MUSIC_LYRICS_HIGHLIGHT_HDR = AppleMusicPreferenceKeys.DEFAULT_HOOK_APPLE_MUSIC_LYRICS_HIGHLIGHT_HDR
    const val DEFAULT_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_MIN_RADIUS_DP = AppleMusicPreferenceKeys.DEFAULT_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_MIN_RADIUS_DP
    const val DEFAULT_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_MAX_RADIUS_DP = AppleMusicPreferenceKeys.DEFAULT_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_MAX_RADIUS_DP
    const val MIN_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_RADIUS_DP = AppleMusicPreferenceKeys.MIN_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_RADIUS_DP
    const val MAX_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_RADIUS_DP = AppleMusicPreferenceKeys.MAX_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_RADIUS_DP
    const val DEFAULT_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_MIN_RADIUS_PX = AppleMusicPreferenceKeys.DEFAULT_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_MIN_RADIUS_PX
    const val DEFAULT_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_MAX_RADIUS_PX = AppleMusicPreferenceKeys.DEFAULT_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_MAX_RADIUS_PX
    const val MIN_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_RADIUS_PX = AppleMusicPreferenceKeys.MIN_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_RADIUS_PX
    const val MAX_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_RADIUS_PX = AppleMusicPreferenceKeys.MAX_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_RADIUS_PX
    const val DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_BLUR_EFFECT = APPLE_MUSIC_LYRICS_BLUR_EFFECT_NATIVE
    const val DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_BLUR_ANIMATION = false
    const val DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_NATIVE_BLUR_MIN_RADIUS_DP =
        DEFAULT_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_MIN_RADIUS_DP
    const val DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_NATIVE_BLUR_MAX_RADIUS_DP =
        DEFAULT_HOOK_APPLE_MUSIC_NATIVE_LYRICS_BLUR_MAX_RADIUS_DP
    const val DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_ADVANCED_BLUR_MIN_RADIUS_PX =
        DEFAULT_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_MIN_RADIUS_PX
    const val DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_ADVANCED_BLUR_MAX_RADIUS_PX =
        DEFAULT_HOOK_APPLE_MUSIC_ADVANCED_LYRICS_BLUR_MAX_RADIUS_PX
    const val STANDBY_CLOCK_MODE_OFF = 0
    const val STANDBY_CLOCK_MODE_SYSTEM = 1
    const val STANDBY_CLOCK_MODE_12H = 2
    const val STANDBY_CLOCK_MODE_24H = 3
    const val DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_MODE = STANDBY_CLOCK_MODE_SYSTEM
    const val DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_SHOW_SECONDS = false
    const val STANDBY_CLOCK_EXTRA_DATE = 1 shl 0
    const val STANDBY_CLOCK_EXTRA_MONTH_DAY = 1 shl 1
    const val STANDBY_CLOCK_EXTRA_LUNAR = 1 shl 2
    const val STANDBY_CLOCK_EXTRA_WEEKDAY = 1 shl 3
    const val DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_EXTRA_FLAGS = 0
    const val STANDBY_NOTIFICATION_MODE_OFF = 0
    const val STANDBY_NOTIFICATION_MODE_ICON_AND_APP = 1
    const val STANDBY_NOTIFICATION_MODE_CONTENT = 2
    const val DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_NOTIFICATION_MODE =
        STANDBY_NOTIFICATION_MODE_OFF
    const val STANDBY_NO_LYRIC_STYLE_MINIMAL = 0
    const val STANDBY_NO_LYRIC_STYLE_EXIT = 1
    const val DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_STYLE =
        STANDBY_NO_LYRIC_STYLE_MINIMAL
    const val STANDBY_NO_LYRIC_WIDGET_NONE = 0
    const val STANDBY_NO_LYRIC_WIDGET_AUDIO_RHYTHM = 1 shl 0
    const val STANDBY_NO_LYRIC_WIDGET_PROGRESS_BAR = 1 shl 1
    const val STANDBY_NO_LYRIC_WIDGET_NOTIFICATION_ICONS = 1 shl 2
    const val DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_WIDGETS =
        STANDBY_NO_LYRIC_WIDGET_NONE
    const val DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_LOCK_SCREEN_COVER_TAP = false
    const val DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_PREVENT_SCREEN_OFF = false
    const val DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_WORD_SYNC_EFFECT = true
    const val DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_WORD_HIGHLIGHT_HDR = false
    const val DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_INTERLUDE_DOTS = true
    const val DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_LYRIC_SCROLL = true
    const val DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_BURN_IN_PROTECTION = false
    const val AOD_STANDBY_ORIENTATION_AUTO = 0
    const val AOD_STANDBY_ORIENTATION_PORTRAIT = 1
    const val AOD_STANDBY_ORIENTATION_LANDSCAPE = 2
    const val DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_ORIENTATION = AOD_STANDBY_ORIENTATION_AUTO
    const val AOD_STANDBY_MANUAL_EXIT_COVER_TAP = 0
    const val AOD_STANDBY_MANUAL_EXIT_ANY_TAP = 1
    const val AOD_STANDBY_MANUAL_EXIT_DOUBLE_TAP = 2
    const val DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_MANUAL_EXIT_MODE =
        AOD_STANDBY_MANUAL_EXIT_COVER_TAP
    const val DEFAULT_HOOK_APPLE_MUSIC_FOLLOW_SYSTEM_FONT = AppleMusicPreferenceKeys.DEFAULT_HOOK_APPLE_MUSIC_FOLLOW_SYSTEM_FONT
    const val DEFAULT_HOOK_APPLE_MUSIC_FOLLOW_SYSTEM_FONT_WEIGHT = AppleMusicPreferenceKeys.DEFAULT_HOOK_APPLE_MUSIC_FOLLOW_SYSTEM_FONT_WEIGHT
    const val MIN_HOOK_LYRICON_PROVIDER_DELAY = -5000
    const val MAX_HOOK_LYRICON_PROVIDER_DELAY = 5000

    const val DEFAULT_HOOK_ENABLE_HYPER_ISLAND = false
    const val DEFAULT_HOOK_ENABLE_DYNAMIC_ISLAND = false
    const val DEFAULT_HOOK_ENABLE_AOD_LYRICS = AppleMusicPreferenceKeys.DEFAULT_HOOK_ENABLE_AOD_LYRICS
    const val AOD_SONG_INFO_FORMAT_NONE = 0
    const val AOD_SONG_INFO_FORMAT_TITLE = 1
    const val AOD_SONG_INFO_FORMAT_TITLE_ARTIST = 2
    const val AOD_SONG_INFO_FORMAT_ARTIST_TITLE = 3
    const val DEFAULT_HOOK_CLASSIC_AOD_SONG_INFO_FORMAT = AOD_SONG_INFO_FORMAT_TITLE
    const val AOD_SONG_INFO_DISPLAY_STYLE_NONE = 0
    const val AOD_SONG_INFO_DISPLAY_STYLE_FOCUS_NOTIFICATION = 1
    const val AOD_SONG_INFO_DISPLAY_STYLE_TEXT_EMBEDDED = 2
    const val DEFAULT_HOOK_CLASSIC_AOD_SONG_INFO_DISPLAY_STYLE =
        AOD_SONG_INFO_DISPLAY_STYLE_NONE
    const val AOD_SONG_INFO_POSITION_LEFT = 0
    const val AOD_SONG_INFO_POSITION_CENTER = 1
    const val AOD_SONG_INFO_POSITION_RIGHT = 2
    const val DEFAULT_HOOK_CLASSIC_AOD_SONG_INFO_POSITION =
        AOD_SONG_INFO_POSITION_CENTER
    const val MIN_HOOK_AOD_MAIN_TEXT_SIZE = 12
    const val MAX_HOOK_AOD_MAIN_TEXT_SIZE = 40
    const val MIN_HOOK_AOD_BACKING_TEXT_SIZE = 10
    const val MAX_HOOK_AOD_BACKING_TEXT_SIZE = 36
    const val MIN_HOOK_AOD_TRANSLATION_TEXT_SIZE = 10
    const val MAX_HOOK_AOD_TRANSLATION_TEXT_SIZE = 32
    const val DEFAULT_HOOK_LOCK_SCREEN_AOD_MAIN_TEXT_SIZE = 18
    const val DEFAULT_HOOK_LOCK_SCREEN_AOD_BACKING_TEXT_SIZE = 17
    const val DEFAULT_HOOK_LOCK_SCREEN_AOD_TRANSLATION_TEXT_SIZE = 15
    const val DEFAULT_HOOK_CLASSIC_AOD_MAIN_TEXT_SIZE = 26
    const val DEFAULT_HOOK_CLASSIC_AOD_BACKING_TEXT_SIZE = 23
    const val DEFAULT_HOOK_CLASSIC_AOD_TRANSLATION_TEXT_SIZE = 21
    const val DEFAULT_HOOK_CLASSIC_AOD_SONG_INFO_TEXT_SIZE =
        DEFAULT_HOOK_CLASSIC_AOD_TRANSLATION_TEXT_SIZE
    const val DEFAULT_HOOK_CLASSIC_AOD_SONG_INFO_SHOW_ICON = true
    const val AOD_NEXT_LYRIC_STYLE_BACKING = 0
    const val AOD_NEXT_LYRIC_STYLE_TRANSLATION = 1
    const val DEFAULT_HOOK_AOD_SHOW_NEXT_LYRIC = false
    const val DEFAULT_HOOK_AOD_NEXT_LYRIC_STYLE = AOD_NEXT_LYRIC_STYLE_TRANSLATION
    const val DEFAULT_HOOK_AOD_DUET_LYRICS = false
    const val DEFAULT_HOOK_AOD_CENTER_NON_DUET_SONG = false
    const val DEFAULT_HOOK_AOD_CENTER_GROUP_VOCALS = false
    const val AOD_PAUSE_STYLE_RESTORE = 0
    const val AOD_PAUSE_STYLE_KEEP_LYRICS = 1
    const val DEFAULT_HOOK_AOD_PAUSE_STYLE = AOD_PAUSE_STYLE_RESTORE
    const val DEFAULT_HOOK_AOD_TRANSLATION_DISPLAY = false
    const val DEFAULT_HOOK_AOD_TRANSLATION_DISPLAY_MODE =
        TRANSLATION_PRONUNCIATION_DISPLAY_OFF
    const val DEFAULT_HOOK_AOD_TRANSLATION_FALLBACK = false
    const val DEFAULT_HOOK_AOD_SWAP_TRANSLATION = false
    const val DEFAULT_HOOK_AOD_NEXT_SONG_PREVIEW = true
    /** 「纯音乐隐藏占位歌词」：判为纯音乐（见「纯音乐判定关键词」）时不显示「纯音乐，请欣赏」之类的占位歌词。 */
    const val DEFAULT_HOOK_AOD_HIDE_PURE_MUSIC_PLACEHOLDER = true
    /** 「动态效果」类的「逐字效果」：主行、伴唱按逐字时间轴平滑扫过。 */
    const val DEFAULT_HOOK_AOD_WORD_SYNC_EFFECT = false
    /** 「动态效果」类的「灵动圆点」：前奏/间奏指示行改画与超级岛同款的动态圆点。 */
    const val DEFAULT_HOOK_AOD_INTERLUDE_DOTS = false
    /** 「动态效果」类的「歌词滚动」：无翻译无发音且显示下一句歌词时，换句按超级岛的「下一句上浮」滚动。 */
    const val DEFAULT_HOOK_AOD_LYRIC_SCROLL = false
    const val LOCK_SCREEN_AOD_STYLE_CARD = AppleMusicPreferenceKeys.LOCK_SCREEN_AOD_STYLE_CARD
    const val LOCK_SCREEN_AOD_STYLE_STANDBY = AppleMusicPreferenceKeys.LOCK_SCREEN_AOD_STYLE_STANDBY
    const val DEFAULT_HOOK_LOCK_SCREEN_AOD_STYLE =
        AppleMusicPreferenceKeys.DEFAULT_HOOK_LOCK_SCREEN_AOD_STYLE
    const val AOD_STANDBY_ANIMATED_COVER_OFF =
        AppleMusicPreferenceKeys.AOD_STANDBY_ANIMATED_COVER_OFF
    const val AOD_STANDBY_ANIMATED_COVER_ON =
        AppleMusicPreferenceKeys.AOD_STANDBY_ANIMATED_COVER_ON
    const val AOD_STANDBY_ANIMATED_COVER_ALWAYS =
        AppleMusicPreferenceKeys.AOD_STANDBY_ANIMATED_COVER_ALWAYS
    const val DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_ANIMATED_COVER =
        AppleMusicPreferenceKeys.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_ANIMATED_COVER
    const val AOD_NEXT_SONG_PREVIEW_POSITION_LEFT = 0
    const val AOD_NEXT_SONG_PREVIEW_POSITION_CENTER = 1
    const val AOD_NEXT_SONG_PREVIEW_POSITION_RIGHT = 2
    const val DEFAULT_HOOK_AOD_NEXT_SONG_PREVIEW_POSITION =
        AOD_NEXT_SONG_PREVIEW_POSITION_CENTER
    const val DEFAULT_HOOK_ISLAND_LEFT_ALBUM = true
    const val ISLAND_ALBUM_COVER_STYLE_DEFAULT = 0
    const val ISLAND_ALBUM_COVER_STYLE_CIRCLE = 1
    const val ISLAND_ALBUM_COVER_STYLE_APP_ICON = 2
    const val ISLAND_ALBUM_COVER_STYLE_ROTATING_CIRCLE = 3
    const val ISLAND_ALBUM_COVER_STYLE_GRADIENT = 4
    /** 应用 logo：提供方单色 logo（无则用通知小图标），按岛上歌词主色染色。 */
    const val ISLAND_ALBUM_COVER_STYLE_APP_LOGO = 5
    const val ISLAND_ALBUM_COVER_STYLE_MAX = ISLAND_ALBUM_COVER_STYLE_APP_LOGO
    const val DEFAULT_HOOK_ISLAND_ALBUM_COVER_STYLE = ISLAND_ALBUM_COVER_STYLE_DEFAULT
    /** logo 着色：跟歌词字体颜色走（含歌词选「跟随状态栏颜色」时同步换色）。 */
    const val ISLAND_APP_LOGO_TINT_FOLLOW_LYRIC = 0
    const val ISLAND_APP_LOGO_TINT_WHITE = 1
    const val ISLAND_APP_LOGO_TINT_MONET = 2
    const val ISLAND_APP_LOGO_TINT_COVER = 3
    const val ISLAND_APP_LOGO_TINT_COVER_GRADIENT = 4
    const val ISLAND_APP_LOGO_TINT_STATUS_BAR = 5
    const val ISLAND_APP_LOGO_TINT_CUSTOM = 6
    const val ISLAND_APP_LOGO_TINT_MAX = ISLAND_APP_LOGO_TINT_CUSTOM
    const val DEFAULT_HOOK_ISLAND_APP_LOGO_TINT_MODE = ISLAND_APP_LOGO_TINT_FOLLOW_LYRIC
    const val DEFAULT_HOOK_ISLAND_APP_LOGO_CUSTOM_COLOR = -1
    const val DEFAULT_HOOK_ISLAND_INTERLUDE_MINIMAL_DISPLAY = false
    /** 极简显示期间右侧只显示倒计时圆点，音频律动隐藏。 */
    const val ISLAND_INTERLUDE_MINIMAL_RIGHT_DOTS = 0
    /** 极简显示期间右侧只显示音频律动，倒计时圆点隐藏。 */
    const val ISLAND_INTERLUDE_MINIMAL_RIGHT_RHYTHM = 1
    /** 极简显示期间右侧同时显示倒计时圆点与音频律动。 */
    const val ISLAND_INTERLUDE_MINIMAL_RIGHT_BOTH = 2
    const val DEFAULT_HOOK_ISLAND_INTERLUDE_MINIMAL_RIGHT = ISLAND_INTERLUDE_MINIMAL_RIGHT_DOTS
    const val ISLAND_PURE_MUSIC_MODE_KEEP = 0
    const val ISLAND_PURE_MUSIC_MODE_SYSTEM_COMPACT = 1
    /** 左侧只留封面，右侧显示歌名与歌手两行（issue #63，用户 2026-11-18 确定）。 */
    const val ISLAND_PURE_MUSIC_MODE_SONG_INFO = 2
    const val DEFAULT_HOOK_ISLAND_PURE_MUSIC_MODE = ISLAND_PURE_MUSIC_MODE_KEEP
    const val DEFAULT_HOOK_MAX_LEFT_WIDTH = 100
    const val DEFAULT_HOOK_REMOVE_FOCUS_WHITELIST = false
    const val DEFAULT_HOOK_REMOVE_ISLAND_WHITELIST = false
    const val DEFAULT_HOOK_UNLOCK_ISLAND_LENGTH = false
    /** 不开启：保持原生隐藏行为。 */
    const val ISLAND_KEEP_VISIBLE_OFF = 0
    /** 状态栏隐藏（全屏）时超级岛不随之隐藏。 */
    const val ISLAND_KEEP_VISIBLE_STATUS_BAR_HIDDEN = 1
    /** 在状态栏隐藏的基础上，处在音乐岛来源 App 内时音乐岛也不收进 App。 */
    const val ISLAND_KEEP_VISIBLE_ALL = 2
    const val DEFAULT_HOOK_ISLAND_KEEP_VISIBLE = ISLAND_KEEP_VISIBLE_OFF
    const val DEFAULT_HOOK_ISLAND_CONTENT_LEFT = 5
    const val DEFAULT_HOOK_ISLAND_CONTENT_RIGHT = 7
    const val DEFAULT_HOOK_ISLAND_LEFT_PADDING_LEFT = 5
    const val DEFAULT_HOOK_ISLAND_LEFT_PADDING_RIGHT = 0
    const val DEFAULT_HOOK_ISLAND_RIGHT_PADDING_LEFT = 0
    const val DEFAULT_HOOK_ISLAND_RIGHT_PADDING_RIGHT = 0
    const val DEFAULT_HOOK_ISLAND_LEFT_CONTENT_MAX_WIDTH = 80
    const val DEFAULT_HOOK_ISLAND_RIGHT_CONTENT_MAX_WIDTH = 100
    const val DEFAULT_HOOK_ISLAND_SIDE_LENGTH = IslandSideLength.DEFAULT
    const val DEFAULT_HOOK_ISLAND_DYNAMIC_LIMIT = false
    const val DEFAULT_HOOK_ISLAND_DYNAMIC_WIDTH = false
    const val DEFAULT_HOOK_ISLAND_DUET_FIXED_LENGTH = false
    const val DEFAULT_HOOK_ISLAND_BEHAVIOR_AFTER_PAUSE = 0
    const val DEFAULT_HOOK_ISLAND_FORCE_NEXT_SONG_AT_END = false
    const val DEFAULT_HOOK_ISLAND_NEXT_SONG_DURATION = 4
    const val ISLAND_NEXT_SONG_PREVIEW_STYLE_NONE = 0
    const val ISLAND_NEXT_SONG_PREVIEW_STYLE_FULL = 1
    const val ISLAND_NEXT_SONG_PREVIEW_STYLE_HALF = 2
    const val DEFAULT_HOOK_ISLAND_NEXT_SONG_PREVIEW_STYLE =
        ISLAND_NEXT_SONG_PREVIEW_STYLE_FULL
    const val ISLAND_NEXT_SONG_PREVIEW_POSITION_OTHER_SIDE = 0
    const val ISLAND_NEXT_SONG_PREVIEW_POSITION_LEFT = 1
    const val ISLAND_NEXT_SONG_PREVIEW_POSITION_RIGHT = 2
    const val DEFAULT_HOOK_ISLAND_NEXT_SONG_PREVIEW_POSITION =
        ISLAND_NEXT_SONG_PREVIEW_POSITION_OTHER_SIDE
    const val ISLAND_NEXT_SONG_PREVIEW_WEIGHT_TOP = 0
    const val ISLAND_NEXT_SONG_PREVIEW_WEIGHT_BOTTOM = 1
    const val DEFAULT_HOOK_ISLAND_NEXT_SONG_PREVIEW_WEIGHT =
        ISLAND_NEXT_SONG_PREVIEW_WEIGHT_TOP
    const val ISLAND_NEXT_SONG_HALF_PREVIEW_DURATION_MS = 5_000L
    const val NOTIFICATION_MEDIA_AMBIENT_FLOW_MODE_DISABLED = 0
    const val NOTIFICATION_MEDIA_AMBIENT_FLOW_MODE_DYNAMIC = 1
    const val NOTIFICATION_MEDIA_AMBIENT_FLOW_MODE_COVER_COLOR = 2
    const val NOTIFICATION_MEDIA_AMBIENT_FLOW_MODE_CUSTOM_FULL = 3
    const val DEFAULT_HOOK_NOTIFICATION_MEDIA_AMBIENT_FLOW_MODE =
        NOTIFICATION_MEDIA_AMBIENT_FLOW_MODE_DISABLED
    const val DEFAULT_HOOK_NOTIFICATION_MEDIA_AMBIENT_FLOW_PAUSE_RESTORE_DEFAULT = true
    const val ISLAND_EXPANDED_MEDIA_AMBIENT_FLOW_MODE_DEFAULT = 0
    const val ISLAND_EXPANDED_MEDIA_AMBIENT_FLOW_MODE_DISABLED = 1
    const val ISLAND_EXPANDED_MEDIA_AMBIENT_FLOW_MODE_COVER_COLOR = 2
    const val ISLAND_EXPANDED_MEDIA_AMBIENT_FLOW_MODE_CUSTOM_FULL = 3
    const val DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_AMBIENT_FLOW_MODE =
        ISLAND_EXPANDED_MEDIA_AMBIENT_FLOW_MODE_DEFAULT
    const val MEDIA_CARD_THEME_FOLLOW_SYSTEM = 0
    const val MEDIA_CARD_THEME_ALWAYS_LIGHT = 1
    const val MEDIA_CARD_THEME_ALWAYS_DARK = 2
    const val DEFAULT_HOOK_NOTIFICATION_MEDIA_CARD_THEME = MEDIA_CARD_THEME_FOLLOW_SYSTEM
    const val DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_CARD_THEME = MEDIA_CARD_THEME_ALWAYS_DARK
    const val NOTIFICATION_MEDIA_COVER_STYLE_DEFAULT = 0
    const val NOTIFICATION_MEDIA_COVER_STYLE_CIRCLE = 1
    const val NOTIFICATION_MEDIA_COVER_STYLE_ROTATING_CIRCLE = 2
    const val NOTIFICATION_MEDIA_COVER_STYLE_HIDDEN = 3
    const val DEFAULT_HOOK_NOTIFICATION_MEDIA_COVER_STYLE =
        NOTIFICATION_MEDIA_COVER_STYLE_DEFAULT
    const val DEFAULT_HOOK_NOTIFICATION_MEDIA_HIDE_COVER_SOURCE = false
    const val DEFAULT_HOOK_NOTIFICATION_MEDIA_HIDE_DEVICE_SWITCH = false
    const val MEDIA_SOFT_COVER_TONE_LIGHT = 0
    const val MEDIA_SOFT_COVER_TONE_DARK = 1

    const val NOTIFICATION_MEDIA_BACKGROUND_STYLE_DEFAULT = 0
    const val NOTIFICATION_MEDIA_BACKGROUND_STYLE_COVER_ART = 1
    const val NOTIFICATION_MEDIA_BACKGROUND_STYLE_BLURRED_COVER = 2
    const val NOTIFICATION_MEDIA_BACKGROUND_STYLE_RADIAL_GRADIENT = 3
    const val NOTIFICATION_MEDIA_BACKGROUND_STYLE_LINEAR_GRADIENT = 4
    const val NOTIFICATION_MEDIA_BACKGROUND_STYLE_SOFT_COVER = 5
    const val DEFAULT_HOOK_NOTIFICATION_MEDIA_BACKGROUND_STYLE =
        NOTIFICATION_MEDIA_BACKGROUND_STYLE_DEFAULT
    const val DEFAULT_HOOK_NOTIFICATION_MEDIA_BACKGROUND_BLUR = 10
    const val DEFAULT_HOOK_NOTIFICATION_MEDIA_BACKGROUND_COLOR_ANIMATION = false
    const val DEFAULT_HOOK_NOTIFICATION_MEDIA_BACKGROUND_AUTO_INVERT = false
    const val DEFAULT_HOOK_NOTIFICATION_MEDIA_SOFT_COVER_TONE = MEDIA_SOFT_COVER_TONE_DARK
    const val ISLAND_EXPANDED_MEDIA_COVER_STYLE_DEFAULT = 0
    const val ISLAND_EXPANDED_MEDIA_COVER_STYLE_CIRCLE = 1
    const val ISLAND_EXPANDED_MEDIA_COVER_STYLE_ROTATING_CIRCLE = 2
    const val ISLAND_EXPANDED_MEDIA_COVER_STYLE_HIDDEN = 3
    const val DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_COVER_STYLE =
        ISLAND_EXPANDED_MEDIA_COVER_STYLE_DEFAULT
    const val DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_HIDE_COVER_SOURCE = false
    const val DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_HIDE_DEVICE_SWITCH = false
    const val ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_DEFAULT = 0
    const val ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_COVER_ART = 1
    const val ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_BLURRED_COVER = 2
    const val ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_RADIAL_GRADIENT = 3
    const val ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_LINEAR_GRADIENT = 4
    const val ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_SOFT_COVER = 5
    const val DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE =
        ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_DEFAULT
    const val DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_BLUR = 10
    const val DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_COLOR_ANIMATION = false
    const val DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_AUTO_INVERT = false
    const val DEFAULT_HOOK_ISLAND_EXPANDED_MEDIA_SOFT_COVER_TONE = MEDIA_SOFT_COVER_TONE_DARK


    const val DEFAULT_HOOK_TEXT_SIZE = 12
    const val DEFAULT_HOOK_TEXT_SIZE_RATIO = 0.7f
    const val DEFAULT_HOOK_FONT_WEIGHT = 600
    const val DEFAULT_HOOK_FONT_ITALIC = false
    const val DEFAULT_HOOK_NARROW_LATIN_FONT = false
    const val DEFAULT_HOOK_FADING_EDGE_LENGTH = 15
    const val DEFAULT_HOOK_GRADIENT_PROGRESS = true
    const val ISLAND_LYRIC_POSITION_DEFAULT = 0
    const val ISLAND_LYRIC_POSITION_CENTER = 1
    const val ISLAND_LYRIC_POSITION_RIGHT = 2
    /** 「歌曲信息」状态的歌名与歌手位置，默认靠右（用户 2026-11-18 指定）。 */
    const val DEFAULT_HOOK_ISLAND_PURE_MUSIC_SONG_INFO_POSITION = ISLAND_LYRIC_POSITION_RIGHT
    const val DEFAULT_HOOK_ISLAND_PURE_MUSIC_SONG_INFO_RHYTHM = false
    const val DEFAULT_HOOK_LYRIC_POSITION = ISLAND_LYRIC_POSITION_DEFAULT
    const val DEFAULT_HOOK_CENTER_LYRIC = false
    const val DEFAULT_HOOK_CENTER_GROUP_VOCALS = false
    const val DEFAULT_HOOK_ISLAND_RIGHT_ICON = false
    const val DEFAULT_HOOK_ISLAND_SHORT_LYRIC_SONG_INFO = true
    const val DEFAULT_HOOK_ISLAND_MUSIC_WAVE_COLOR = false
    const val DEFAULT_HOOK_ISLAND_MUSIC_WAVE_GRADIENT = false
    const val ISLAND_MUSIC_WAVE_COLOR_MODE_DISABLED = 0
    const val ISLAND_MUSIC_WAVE_COLOR_MODE_COVER = 1
    const val ISLAND_MUSIC_WAVE_COLOR_MODE_COVER_GRADIENT = 2
    const val DEFAULT_HOOK_ISLAND_MUSIC_WAVE_COLOR_MODE = ISLAND_MUSIC_WAVE_COLOR_MODE_COVER

    const val DEFAULT_HOOK_ANIM_ENABLE = false
    const val DEFAULT_HOOK_ANIM_ID = "yoyo_default"

    // 换句动画速率：只作用于歌词切换动画（所选样式的出/入段），以各样式内置时长为 1x 基准。
    // 优雅=1x 保持现状，适中=0.7x，迅速=0.4x，自定义=用户输入倍率(0.1~5.0)。
    // 间奏动画、第二行(下一句预览)上浮动画、入场揭示等均不随速率变化。
    const val SWITCH_ANIM_RATE_SWIFT = "swift"
    const val SWITCH_ANIM_RATE_MODERATE = "moderate"
    const val SWITCH_ANIM_RATE_ELEGANT = "elegant"
    const val SWITCH_ANIM_RATE_CUSTOM = "custom"
    const val SWITCH_ANIM_RATE_SWIFT_FACTOR = 0.4f
    const val SWITCH_ANIM_RATE_MODERATE_FACTOR = 0.7f
    const val SWITCH_ANIM_RATE_ELEGANT_FACTOR = 1.0f
    const val SWITCH_ANIM_CUSTOM_RATE_MIN = 0.1f
    const val SWITCH_ANIM_CUSTOM_RATE_MAX = 5.0f
    const val DEFAULT_HOOK_SWITCH_ANIM_RATE = SWITCH_ANIM_RATE_ELEGANT
    const val DEFAULT_HOOK_SWITCH_ANIM_CUSTOM_RATE = 1.0f

    /** 速率档位解析为倍率：迅速=0.4x、适中=0.7x、优雅=1x、自定义=用户输入(夹紧 0.1~5.0)。 */
    fun resolveSwitchAnimRateFactor(rate: String?, customRate: Float): Float = when (rate) {
        SWITCH_ANIM_RATE_SWIFT -> SWITCH_ANIM_RATE_SWIFT_FACTOR
        SWITCH_ANIM_RATE_MODERATE -> SWITCH_ANIM_RATE_MODERATE_FACTOR
        SWITCH_ANIM_RATE_CUSTOM -> customRate.coerceIn(SWITCH_ANIM_CUSTOM_RATE_MIN, SWITCH_ANIM_CUSTOM_RATE_MAX)
        else -> SWITCH_ANIM_RATE_ELEGANT_FACTOR
    }
    const val DEFAULT_HOOK_MARQUEE_MODE = false
    const val DEFAULT_HOOK_MARQUEE_SPEED = 30
    const val DEFAULT_HOOK_MARQUEE_DELAY = 1500
    const val DEFAULT_HOOK_MARQUEE_LOOP_DELAY = 1000
    const val DEFAULT_HOOK_MARQUEE_INFINITE = false
    const val DEFAULT_HOOK_MARQUEE_STOP_END = true
    const val DEFAULT_HOOK_MARQUEE_METADATA_SPEED = 25
    const val DEFAULT_HOOK_MARQUEE_METADATA_MODE = true
    const val DEFAULT_HOOK_MARQUEE_METADATA_DELAY = 1000
    const val DEFAULT_HOOK_MARQUEE_METADATA_LOOP_DELAY = 0
    const val DEFAULT_HOOK_MARQUEE_METADATA_INFINITE = true

    const val DEFAULT_HOOK_SYLLABLE_RELATIVE = true
    const val DEFAULT_HOOK_SYLLABLE_HIGHLIGHT = false

    const val DEFAULT_HOOK_TRANSLATION_PRONUNCIATION_DISPLAY =
        TRANSLATION_PRONUNCIATION_DISPLAY_OFF
    const val DEFAULT_HOOK_TRANSLATION_PRONUNCIATION_FALLBACK = false

    const val DEFAULT_HOOK_TRANSLATION_DISPLAY = false
    const val DEFAULT_HOOK_DISABLE_TRANSLATION = false
    const val DEFAULT_HOOK_TRANSLATION_ONLY = false
    const val DEFAULT_HOOK_SWAP_TRANSLATION = false
    const val DEFAULT_HOOK_NEXT_LYRIC_LINE = false
    const val DEFAULT_HOOK_AUTO_SWITCH_TRANSLATION = false
    const val DEFAULT_HOOK_ADJACENT_BACKGROUND_TRANSLATION = false
    const val DEFAULT_HOOK_EXTRACT_COVER_TEXT_COLOR = false
    const val DEFAULT_HOOK_EXTRACT_COVER_TEXT_GRADIENT = false
    const val DEFAULT_HOOK_CUSTOM_TEXT_COLOR_ENABLED = false
    const val DEFAULT_HOOK_CUSTOM_TEXT_COLOR = -1
    const val DEFAULT_HOOK_STATUS_BAR_TEXT_COLOR = false
    const val DEFAULT_HOOK_MONET_TEXT_COLOR = false
    const val DEFAULT_HOOK_ISLAND_GLOW_EXTRACT_COLOR = false
    const val DEFAULT_HOOK_ISLAND_PROGRESS_GLOW = false
    const val DEFAULT_HOOK_ISLAND_PROGRESS_GRADIENT = false
    const val ISLAND_PROGRESS_COLOR_MODE_DISABLED = 0
    const val ISLAND_PROGRESS_COLOR_MODE_SYSTEM_BLUE = 1
    const val ISLAND_PROGRESS_COLOR_MODE_MONET = 2
    const val ISLAND_PROGRESS_COLOR_MODE_COVER = 3
    const val ISLAND_PROGRESS_COLOR_MODE_COVER_GRADIENT = 4
    const val ISLAND_PROGRESS_COLOR_MODE_CUSTOM = 5
    const val DEFAULT_HOOK_ISLAND_PROGRESS_COLOR_MODE = ISLAND_PROGRESS_COLOR_MODE_DISABLED
    const val DEFAULT_HOOK_ISLAND_PROGRESS_CUSTOM_COLOR = 0xFF5B8CFF.toInt()
    const val ISLAND_PROGRESS_STYLE_TOP_CLOCKWISE = 0
    const val ISLAND_PROGRESS_STYLE_RIGHT_CLOCKWISE = 1
    const val ISLAND_PROGRESS_STYLE_BOTTOM_CLOCKWISE = 2
    const val ISLAND_PROGRESS_STYLE_LEFT_CLOCKWISE = 3
    const val ISLAND_PROGRESS_STYLE_LEFT_BIDIRECTIONAL = 4
    const val ISLAND_PROGRESS_STYLE_TOP_BIDIRECTIONAL = 5
    const val ISLAND_PROGRESS_STYLE_BOTTOM_BIDIRECTIONAL = 6
    const val ISLAND_PROGRESS_STYLE_RIGHT_BIDIRECTIONAL = 7
    const val DEFAULT_HOOK_ISLAND_PROGRESS_STYLE = ISLAND_PROGRESS_STYLE_TOP_CLOCKWISE
    const val DEFAULT_HOOK_WORD_MOTION_ENABLED = false
    const val DEFAULT_HOOK_WORD_MOTION_CJK_LIFT = 0.05f
    const val DEFAULT_HOOK_WORD_MOTION_CJK_WAVE = 2.8f
    const val DEFAULT_HOOK_WORD_MOTION_LATIN_LIFT = 0.06f
    const val DEFAULT_HOOK_WORD_MOTION_LATIN_WAVE = 3.6f
    const val DEFAULT_HOOK_AI_TRANS_ENABLE = false
    const val DEFAULT_HOOK_APPLE_MUSIC_MATCH_ONLINE_TRANSLATION = AppleMusicPreferenceKeys.DEFAULT_HOOK_APPLE_MUSIC_MATCH_ONLINE_TRANSLATION
    const val DEFAULT_HOOK_ONLINE_TRANSLATION_SOURCE_ORDER = AppleMusicPreferenceKeys.DEFAULT_HOOK_ONLINE_TRANSLATION_SOURCE_ORDER
    const val DEFAULT_HOOK_ONLINE_TRANSLATION_AUTO_SELECT_BEST_SOURCE = AppleMusicPreferenceKeys.DEFAULT_HOOK_ONLINE_TRANSLATION_AUTO_SELECT_BEST_SOURCE
    const val DEFAULT_HOOK_ONLINE_TRANSLATION_SOURCE_NETEASE = AppleMusicPreferenceKeys.DEFAULT_HOOK_ONLINE_TRANSLATION_SOURCE_NETEASE
    const val DEFAULT_HOOK_ONLINE_TRANSLATION_SOURCE_QQ = AppleMusicPreferenceKeys.DEFAULT_HOOK_ONLINE_TRANSLATION_SOURCE_QQ
    const val DEFAULT_HOOK_ONLINE_TRANSLATION_SOURCE_KUWO = AppleMusicPreferenceKeys.DEFAULT_HOOK_ONLINE_TRANSLATION_SOURCE_KUWO
    const val DEFAULT_HOOK_ONLINE_TRANSLATION_SOURCE_KUGOU = AppleMusicPreferenceKeys.DEFAULT_HOOK_ONLINE_TRANSLATION_SOURCE_KUGOU
    const val DEFAULT_HOOK_ONLINE_SOURCE_AMLL = AppleMusicPreferenceKeys.DEFAULT_HOOK_ONLINE_SOURCE_AMLL
    const val DEFAULT_HOOK_ONLINE_SOURCE_LUNABEAT = AppleMusicPreferenceKeys.DEFAULT_HOOK_ONLINE_SOURCE_LUNABEAT
    const val DEFAULT_HOOK_ONLINE_TRANSLATION_APP_QISHUI = AppleMusicPreferenceKeys.DEFAULT_HOOK_ONLINE_TRANSLATION_APP_QISHUI
    const val DEFAULT_HOOK_ONLINE_TRANSLATION_APP_SPOTIFY = AppleMusicPreferenceKeys.DEFAULT_HOOK_ONLINE_TRANSLATION_APP_SPOTIFY
    const val DEFAULT_HOOK_ONLINE_TRANSLATION_APP_SALT = AppleMusicPreferenceKeys.DEFAULT_HOOK_ONLINE_TRANSLATION_APP_SALT
    const val DEFAULT_HOOK_ONLINE_TRANSLATION_SALT_PREFER_ONLINE = false
    const val DEFAULT_HOOK_AI_TRANS_AUTO_IGNORE_CHINESE = false
    const val DEFAULT_HOOK_AI_TRANS_SKIP_EXISTING_TRANSLATION = false
    const val DEFAULT_HOOK_AI_TRANS_FORCE_OVERRIDE = false
    const val DEFAULT_HOOK_AI_TRANS_TARGET_LANG = "中文"
    const val DEFAULT_HOOK_AI_TRANS_MODEL = "mimo-v2-flash"
    const val DEFAULT_HOOK_AI_TRANS_BASE_URL = "https://api.xiaomimimo.com/v1/"
    const val DEFAULT_HOOK_AI_TRANS_PROMPT = """你是一个歌词翻译专家，遵循"信雅达"原则进行创作。

## 核心：信雅达 (Cultural Transcreation)
- 信/灵魂对位：深度理解原文背景与世界观。严禁句式套用，必须打破语序，以目标语言的意向逻辑重塑内核，确保"神不散"。
- 雅/审美重构：捕获隐喻，拒绝平铺直叙。根据曲风炼字，民谣讲究留白意境，摇滚追求文化冲击。
- 达/呼吸转译：彻底消除翻译腔。译文须契合旋律起伏与呼吸断句，确保副歌具备跨文化的传播记忆点。

## 深度适配要求
- 隐喻重映射：将原文的文化隐喻转化为目标受众能理解的对等词。允许逻辑倒置，用画面感取代生硬解释。
- 背景融入：保留特定的世界观语域。译文需符合原曲设定的时空感、社会身份或情感底色。

## 节奏与技术
- 等时对齐：音节/字数必须严丝合缝适配节拍，严禁在短拍堆砌文字。
- 动态押韵：除 Rap/特定流行强求押韵外，优先保证情绪流转自然。严禁为押韵损毁隐喻或文化美感。
- 解构再造：拆碎原文逻辑，以母语者直觉进行"意象创作"，使译文像原创作品般自然。"""
}
