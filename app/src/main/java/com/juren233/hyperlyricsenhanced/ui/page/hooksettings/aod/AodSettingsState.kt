/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.aod

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.ClassicAodSongInfoConfig
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.AodMediaLyricPolicy
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyAodPolicy
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyClockPolicy
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyNoLyricPolicy
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyNotificationPolicy
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.readStandbyAdvancedBlurRange
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.readStandbyAnimatedCoverMode
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.readStandbyBlurEffect
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.readStandbyClockExtraFlags
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.readStandbyClockMode
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.readStandbyNativeBlurRange
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.readStandbyNoLyricStyle
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.readStandbyNoLyricWidgets
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.readStandbyNotificationMode
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.readStandbyNotificationWhitelist
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.readStandbyOrientationMode

/** 锁屏 AOD 与自定义 AOD 两页各自的存储键与默认字号；歌曲信息五项只有自定义 AOD 有。 */
internal data class AodSettingsSpec(
    val titleRes: Int,
    val mainTextSizeKey: String,
    val backingTextSizeKey: String,
    val translationTextSizeKey: String,
    val showNextLyricKey: String,
    val nextLyricStyleKey: String,
    val duetLyricsKey: String,
    val centerNonDuetSongKey: String,
    val centerGroupVocalsKey: String,
    val pauseStyleKey: String,
    val translationDisplayKey: String,
    val translationFallbackKey: String,
    val swapTranslationKey: String,
    val nextSongPreviewKey: String,
    val nextSongPreviewPositionKey: String,
    val hidePureMusicPlaceholderKey: String,
    val songInfoDisplayStyleKey: String? = null,
    val songInfoFormatKey: String? = null,
    val songInfoTextSizeKey: String? = null,
    val songInfoPositionKey: String? = null,
    val songInfoShowIconKey: String? = null,
    val wordSyncEffectKey: String? = null,
    val interludeDotsKey: String? = null,
    val lyricScrollKey: String? = null,
    val styleKey: String? = null,
    val standbyBlurEffectKey: String? = null,
    val standbyBlurAnimationKey: String? = null,
    val standbyNativeBlurMinRadiusDpKey: String? = null,
    val standbyNativeBlurMaxRadiusDpKey: String? = null,
    val standbyAdvancedBlurMinRadiusPxKey: String? = null,
    val standbyAdvancedBlurMaxRadiusPxKey: String? = null,
    val standbyClockModeKey: String? = null,
    val standbyClockShowSecondsKey: String? = null,
    val standbyClockExtraFlagsKey: String? = null,
    val standbyOrientationKey: String? = null,
    val standbyAnimatedCoverKey: String? = null,
    val standbyLockScreenCoverTapKey: String? = null,
    val standbyPreventScreenOffKey: String? = null,
    val standbyWordSyncEffectKey: String? = null,
    val standbyWordHighlightHdrKey: String? = null,
    val standbyInterludeDotsKey: String? = null,
    val standbyLyricScrollKey: String? = null,
    val standbyBurnInProtectionKey: String? = null,
    val standbyManualExitModeKey: String? = null,
    val standbyNotificationModeKey: String? = null,
    val standbyNotificationWhitelistKey: String? = null,
    val standbyNoLyricStyleKey: String? = null,
    val standbyNoLyricWidgetsKey: String? = null,
    val defaultMainTextSize: Int,
    val defaultBackingTextSize: Int,
    val defaultTranslationTextSize: Int,
) {
    /** 自定义 AOD 才有「歌曲信息」一组；锁屏 AOD 的歌名歌手由系统媒体卡片自己显示。 */
    val hasSongInfo: Boolean get() = songInfoDisplayStyleKey != null
    val hasStyleSelector: Boolean get() = styleKey != null
    val hasDynamicEffects: Boolean
        get() = wordSyncEffectKey != null || interludeDotsKey != null || lyricScrollKey != null || styleKey != null

    companion object {
        val LockScreen = AodSettingsSpec(
            titleRes = R.string.title_lock_screen_aod,
            mainTextSizeKey = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_MAIN_TEXT_SIZE,
            backingTextSizeKey = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_BACKING_TEXT_SIZE,
            translationTextSizeKey = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_TRANSLATION_TEXT_SIZE,
            showNextLyricKey = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_SHOW_NEXT_LYRIC,
            nextLyricStyleKey = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_NEXT_LYRIC_STYLE,
            duetLyricsKey = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_DUET_LYRICS,
            centerNonDuetSongKey = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_CENTER_NON_DUET_SONG,
            centerGroupVocalsKey = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_CENTER_GROUP_VOCALS,
            pauseStyleKey = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_PAUSE_STYLE,
            translationDisplayKey = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_TRANSLATION_DISPLAY,
            translationFallbackKey = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_TRANSLATION_FALLBACK,
            swapTranslationKey = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_SWAP_TRANSLATION,
            nextSongPreviewKey = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_NEXT_SONG_PREVIEW,
            nextSongPreviewPositionKey = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_NEXT_SONG_PREVIEW_POSITION,
            hidePureMusicPlaceholderKey = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_HIDE_PURE_MUSIC_PLACEHOLDER,
            wordSyncEffectKey = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_WORD_SYNC_EFFECT,
            interludeDotsKey = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_INTERLUDE_DOTS,
            lyricScrollKey = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_LYRIC_SCROLL,
            styleKey = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STYLE,
            standbyBlurEffectKey = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_BLUR_EFFECT,
            standbyBlurAnimationKey = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_BLUR_ANIMATION,
            standbyNativeBlurMinRadiusDpKey =
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NATIVE_BLUR_MIN_RADIUS_DP,
            standbyNativeBlurMaxRadiusDpKey =
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NATIVE_BLUR_MAX_RADIUS_DP,
            standbyAdvancedBlurMinRadiusPxKey =
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ADVANCED_BLUR_MIN_RADIUS_PX,
            standbyAdvancedBlurMaxRadiusPxKey =
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ADVANCED_BLUR_MAX_RADIUS_PX,
            standbyClockModeKey =
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_MODE,
            standbyClockShowSecondsKey =
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_SHOW_SECONDS,
            standbyClockExtraFlagsKey =
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_EXTRA_FLAGS,
            standbyOrientationKey =
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ORIENTATION,
            standbyAnimatedCoverKey =
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ANIMATED_COVER,
            standbyLockScreenCoverTapKey =
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_LOCK_SCREEN_COVER_TAP,
            standbyPreventScreenOffKey =
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_PREVENT_SCREEN_OFF,
            standbyWordSyncEffectKey =
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_WORD_SYNC_EFFECT,
            standbyWordHighlightHdrKey =
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_WORD_HIGHLIGHT_HDR,
            standbyInterludeDotsKey =
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_INTERLUDE_DOTS,
            standbyLyricScrollKey =
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_LYRIC_SCROLL,
            standbyBurnInProtectionKey =
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_BURN_IN_PROTECTION,
            standbyManualExitModeKey =
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_MANUAL_EXIT_MODE,
            standbyNotificationModeKey =
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NOTIFICATION_MODE,
            standbyNotificationWhitelistKey =
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NOTIFICATION_APP_WHITELIST,
            standbyNoLyricStyleKey =
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_STYLE,
            standbyNoLyricWidgetsKey =
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_WIDGETS,
            defaultMainTextSize = RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_MAIN_TEXT_SIZE,
            defaultBackingTextSize = RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_BACKING_TEXT_SIZE,
            defaultTranslationTextSize = RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_TRANSLATION_TEXT_SIZE,
        )

        val Classic = AodSettingsSpec(
            titleRes = R.string.title_classic_aod,
            mainTextSizeKey = RootConstants.KEY_HOOK_CLASSIC_AOD_MAIN_TEXT_SIZE,
            backingTextSizeKey = RootConstants.KEY_HOOK_CLASSIC_AOD_BACKING_TEXT_SIZE,
            translationTextSizeKey = RootConstants.KEY_HOOK_CLASSIC_AOD_TRANSLATION_TEXT_SIZE,
            showNextLyricKey = RootConstants.KEY_HOOK_CLASSIC_AOD_SHOW_NEXT_LYRIC,
            nextLyricStyleKey = RootConstants.KEY_HOOK_CLASSIC_AOD_NEXT_LYRIC_STYLE,
            duetLyricsKey = RootConstants.KEY_HOOK_CLASSIC_AOD_DUET_LYRICS,
            centerNonDuetSongKey = RootConstants.KEY_HOOK_CLASSIC_AOD_CENTER_NON_DUET_SONG,
            centerGroupVocalsKey = RootConstants.KEY_HOOK_CLASSIC_AOD_CENTER_GROUP_VOCALS,
            pauseStyleKey = RootConstants.KEY_HOOK_CLASSIC_AOD_PAUSE_STYLE,
            translationDisplayKey = RootConstants.KEY_HOOK_CLASSIC_AOD_TRANSLATION_DISPLAY,
            translationFallbackKey = RootConstants.KEY_HOOK_CLASSIC_AOD_TRANSLATION_FALLBACK,
            swapTranslationKey = RootConstants.KEY_HOOK_CLASSIC_AOD_SWAP_TRANSLATION,
            nextSongPreviewKey = RootConstants.KEY_HOOK_CLASSIC_AOD_NEXT_SONG_PREVIEW,
            nextSongPreviewPositionKey = RootConstants.KEY_HOOK_CLASSIC_AOD_NEXT_SONG_PREVIEW_POSITION,
            hidePureMusicPlaceholderKey = RootConstants.KEY_HOOK_CLASSIC_AOD_HIDE_PURE_MUSIC_PLACEHOLDER,
            songInfoDisplayStyleKey = RootConstants.KEY_HOOK_CLASSIC_AOD_SONG_INFO_DISPLAY_STYLE,
            songInfoFormatKey = RootConstants.KEY_HOOK_CLASSIC_AOD_SONG_INFO_FORMAT,
            songInfoTextSizeKey = RootConstants.KEY_HOOK_CLASSIC_AOD_SONG_INFO_TEXT_SIZE,
            songInfoPositionKey = RootConstants.KEY_HOOK_CLASSIC_AOD_SONG_INFO_POSITION,
            songInfoShowIconKey = RootConstants.KEY_HOOK_CLASSIC_AOD_SONG_INFO_SHOW_ICON,
            wordSyncEffectKey = RootConstants.KEY_HOOK_CLASSIC_AOD_WORD_SYNC_EFFECT,
            interludeDotsKey = RootConstants.KEY_HOOK_CLASSIC_AOD_INTERLUDE_DOTS,
            lyricScrollKey = RootConstants.KEY_HOOK_CLASSIC_AOD_LYRIC_SCROLL,
            defaultMainTextSize = RootConstants.DEFAULT_HOOK_CLASSIC_AOD_MAIN_TEXT_SIZE,
            defaultBackingTextSize = RootConstants.DEFAULT_HOOK_CLASSIC_AOD_BACKING_TEXT_SIZE,
            defaultTranslationTextSize = RootConstants.DEFAULT_HOOK_CLASSIC_AOD_TRANSLATION_TEXT_SIZE,
        )
    }
}

/**
 * AOD 设置页的全部取值：读取（键、默认值、取值范围）和改版前的页面逐项一致，
 * 每个 update 方法先改界面状态再写入同一个键，[save] 即页面原来的 rememberHookConfigSaver。
 */
internal class AodSettingsState(
    val spec: AodSettingsSpec,
    prefs: SharedPreferences,
    private val save: (String, Any) -> Unit,
) {
    var mainTextSize by mutableIntStateOf(
        prefs.getInt(spec.mainTextSizeKey, spec.defaultMainTextSize).coerceIn(
            RootConstants.MIN_HOOK_AOD_MAIN_TEXT_SIZE,
            RootConstants.MAX_HOOK_AOD_MAIN_TEXT_SIZE,
        )
    )
        private set
    var backingTextSize by mutableIntStateOf(
        prefs.getInt(spec.backingTextSizeKey, spec.defaultBackingTextSize).coerceIn(
            RootConstants.MIN_HOOK_AOD_BACKING_TEXT_SIZE,
            RootConstants.MAX_HOOK_AOD_BACKING_TEXT_SIZE,
        )
    )
        private set
    var translationTextSize by mutableIntStateOf(
        prefs.getInt(spec.translationTextSizeKey, spec.defaultTranslationTextSize).coerceIn(
            RootConstants.MIN_HOOK_AOD_TRANSLATION_TEXT_SIZE,
            RootConstants.MAX_HOOK_AOD_TRANSLATION_TEXT_SIZE,
        )
    )
        private set
    var showNextLyric by mutableStateOf(
        prefs.getBoolean(spec.showNextLyricKey, RootConstants.DEFAULT_HOOK_AOD_SHOW_NEXT_LYRIC)
    )
        private set
    var nextLyricStyle by mutableIntStateOf(
        prefs.getInt(spec.nextLyricStyleKey, RootConstants.DEFAULT_HOOK_AOD_NEXT_LYRIC_STYLE).coerceIn(
            RootConstants.AOD_NEXT_LYRIC_STYLE_BACKING,
            RootConstants.AOD_NEXT_LYRIC_STYLE_TRANSLATION,
        )
    )
        private set
    var duetLyrics by mutableStateOf(
        prefs.getBoolean(spec.duetLyricsKey, RootConstants.DEFAULT_HOOK_AOD_DUET_LYRICS)
    )
        private set
    var centerGroupVocals by mutableStateOf(
        prefs.getBoolean(spec.centerGroupVocalsKey, RootConstants.DEFAULT_HOOK_AOD_CENTER_GROUP_VOCALS)
    )
        private set
    var centerNonDuetSong by mutableStateOf(
        prefs.getBoolean(spec.centerNonDuetSongKey, RootConstants.DEFAULT_HOOK_AOD_CENTER_NON_DUET_SONG)
    )
        private set
    var pauseStyle by mutableIntStateOf(
        prefs.getInt(spec.pauseStyleKey, RootConstants.DEFAULT_HOOK_AOD_PAUSE_STYLE).coerceIn(
            RootConstants.AOD_PAUSE_STYLE_RESTORE,
            RootConstants.AOD_PAUSE_STYLE_KEEP_LYRICS,
        )
    )
        private set
    var translationDisplayMode by mutableIntStateOf(
        AodMediaLyricPolicy.readTranslationPronunciationMode(
            prefs = prefs,
            key = spec.translationDisplayKey,
            defaultValue = RootConstants.DEFAULT_HOOK_AOD_TRANSLATION_DISPLAY_MODE,
        )
    )
        private set
    var translationFallback by mutableStateOf(
        prefs.getBoolean(spec.translationFallbackKey, RootConstants.DEFAULT_HOOK_AOD_TRANSLATION_FALLBACK)
    )
        private set
    var swapTranslation by mutableStateOf(
        prefs.getBoolean(spec.swapTranslationKey, RootConstants.DEFAULT_HOOK_AOD_SWAP_TRANSLATION)
    )
        private set
    var nextSongPreview by mutableStateOf(
        prefs.getBoolean(spec.nextSongPreviewKey, RootConstants.DEFAULT_HOOK_AOD_NEXT_SONG_PREVIEW)
    )
        private set
    var hidePureMusicPlaceholder by mutableStateOf(
        prefs.getBoolean(
            spec.hidePureMusicPlaceholderKey,
            RootConstants.DEFAULT_HOOK_AOD_HIDE_PURE_MUSIC_PLACEHOLDER,
        )
    )
        private set
    var wordSyncEffect by mutableStateOf(
        spec.wordSyncEffectKey?.let {
            prefs.getBoolean(it, RootConstants.DEFAULT_HOOK_AOD_WORD_SYNC_EFFECT)
        } ?: RootConstants.DEFAULT_HOOK_AOD_WORD_SYNC_EFFECT
    )
        private set
    var interludeDots by mutableStateOf(
        spec.interludeDotsKey?.let {
            prefs.getBoolean(it, RootConstants.DEFAULT_HOOK_AOD_INTERLUDE_DOTS)
        } ?: RootConstants.DEFAULT_HOOK_AOD_INTERLUDE_DOTS
    )
        private set
    var lyricScroll by mutableStateOf(
        spec.lyricScrollKey?.let {
            prefs.getBoolean(it, RootConstants.DEFAULT_HOOK_AOD_LYRIC_SCROLL)
        } ?: RootConstants.DEFAULT_HOOK_AOD_LYRIC_SCROLL
    )
        private set
    var aodStyle by mutableIntStateOf(
        spec.styleKey?.let {
            AodMediaLyricPolicy.sanitizeLockScreenStyle(
                prefs.getInt(it, RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STYLE)
            )
        } ?: RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STYLE
    )
        private set
    var standbyBlurEffect by mutableIntStateOf(
        spec.standbyBlurEffectKey?.let { prefs.readStandbyBlurEffect(it) }
            ?: RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_BLUR_EFFECT
    )
        private set
    var standbyBlurAnimation by mutableStateOf(
        spec.standbyBlurAnimationKey?.let {
            prefs.getBoolean(it, RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_BLUR_ANIMATION)
        } ?: RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_BLUR_ANIMATION
    )
        private set
    private val initialStandbyNativeBlurRange =
        if (spec.standbyNativeBlurMinRadiusDpKey != null && spec.standbyNativeBlurMaxRadiusDpKey != null) {
            prefs.readStandbyNativeBlurRange(
                minKey = spec.standbyNativeBlurMinRadiusDpKey,
                maxKey = spec.standbyNativeBlurMaxRadiusDpKey,
            )
        } else {
            RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_NATIVE_BLUR_MIN_RADIUS_DP to
                RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_NATIVE_BLUR_MAX_RADIUS_DP
        }
    var standbyNativeBlurMinRadiusDp by mutableFloatStateOf(initialStandbyNativeBlurRange.first)
        private set
    var standbyNativeBlurMaxRadiusDp by mutableFloatStateOf(initialStandbyNativeBlurRange.second)
        private set
    private val initialStandbyAdvancedBlurRange =
        if (spec.standbyAdvancedBlurMinRadiusPxKey != null && spec.standbyAdvancedBlurMaxRadiusPxKey != null) {
            prefs.readStandbyAdvancedBlurRange(
                minKey = spec.standbyAdvancedBlurMinRadiusPxKey,
                maxKey = spec.standbyAdvancedBlurMaxRadiusPxKey,
            )
        } else {
            RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_ADVANCED_BLUR_MIN_RADIUS_PX to
                RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_ADVANCED_BLUR_MAX_RADIUS_PX
        }
    var standbyAdvancedBlurMinRadiusPx by mutableIntStateOf(initialStandbyAdvancedBlurRange.first)
        private set
    var standbyAdvancedBlurMaxRadiusPx by mutableIntStateOf(initialStandbyAdvancedBlurRange.second)
        private set
    var standbyClockMode by mutableIntStateOf(
        spec.standbyClockModeKey?.let { prefs.readStandbyClockMode(it) }
            ?: RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_MODE
    )
        private set
    var standbyClockShowSeconds by mutableStateOf(
        spec.standbyClockShowSecondsKey?.let {
            prefs.getBoolean(it, RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_SHOW_SECONDS)
        } ?: RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_SHOW_SECONDS
    )
        private set
    var standbyClockExtraFlags by mutableIntStateOf(
        spec.standbyClockExtraFlagsKey?.let { prefs.readStandbyClockExtraFlags(it) }
            ?: RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_EXTRA_FLAGS
    )
        private set
    var standbyOrientationMode by mutableIntStateOf(
        spec.standbyOrientationKey?.let { prefs.readStandbyOrientationMode(it) }
            ?: RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_ORIENTATION
    )
        private set
    var standbyAnimatedCoverMode by mutableIntStateOf(
        spec.standbyAnimatedCoverKey?.let { prefs.readStandbyAnimatedCoverMode(it) }
            ?: RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_ANIMATED_COVER
    )
        private set
    var standbyLockScreenCoverTap by mutableStateOf(
        spec.standbyLockScreenCoverTapKey?.let {
            prefs.getBoolean(it, RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_LOCK_SCREEN_COVER_TAP)
        } ?: RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_LOCK_SCREEN_COVER_TAP
    )
        private set
    var standbyPreventScreenOff by mutableStateOf(
        spec.standbyPreventScreenOffKey?.let {
            prefs.getBoolean(it, RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_PREVENT_SCREEN_OFF)
        } ?: RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_PREVENT_SCREEN_OFF
    )
        private set
    var standbyWordSyncEffect by mutableStateOf(
        spec.standbyWordSyncEffectKey?.let {
            prefs.getBoolean(it, RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_WORD_SYNC_EFFECT)
        } ?: RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_WORD_SYNC_EFFECT
    )
        private set
    var standbyWordHighlightHdr by mutableStateOf(
        spec.standbyWordHighlightHdrKey?.let {
            prefs.getBoolean(it, RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_WORD_HIGHLIGHT_HDR)
        } ?: RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_WORD_HIGHLIGHT_HDR
    )
        private set
    var standbyInterludeDots by mutableStateOf(
        spec.standbyInterludeDotsKey?.let {
            prefs.getBoolean(it, RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_INTERLUDE_DOTS)
        } ?: RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_INTERLUDE_DOTS
    )
        private set
    var standbyLyricScroll by mutableStateOf(
        spec.standbyLyricScrollKey?.let {
            prefs.getBoolean(it, RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_LYRIC_SCROLL)
        } ?: RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_LYRIC_SCROLL
    )
        private set
    var standbyBurnInProtection by mutableStateOf(
        spec.standbyBurnInProtectionKey?.let {
            prefs.getBoolean(it, RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_BURN_IN_PROTECTION)
        } ?: RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_BURN_IN_PROTECTION
    )
        private set
    var standbyManualExitMode by mutableIntStateOf(
        spec.standbyManualExitModeKey?.let {
            StandbyAodPolicy.sanitizeManualExitMode(
                prefs.getInt(it, RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_MANUAL_EXIT_MODE)
            )
        } ?: RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_MANUAL_EXIT_MODE
    )
        private set
    var standbyNotificationMode by mutableIntStateOf(
        spec.standbyNotificationModeKey?.let { prefs.readStandbyNotificationMode(it) }
            ?: RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_NOTIFICATION_MODE
    )
        private set
    var standbyNotificationWhitelist by mutableStateOf(
        spec.standbyNotificationWhitelistKey?.let { prefs.readStandbyNotificationWhitelist(it) }
            ?: emptySet()
    )
        private set
    var standbyNoLyricStyle by mutableIntStateOf(
        spec.standbyNoLyricStyleKey?.let { prefs.readStandbyNoLyricStyle(it) }
            ?: RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_STYLE
    )
        private set
    var standbyNoLyricWidgets by mutableIntStateOf(
        spec.standbyNoLyricWidgetsKey?.let { prefs.readStandbyNoLyricWidgets(it) }
            ?: RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_WIDGETS
    )
        private set
    var standbyNotificationPreviewGeneration by mutableIntStateOf(0)
        private set
    var isStandbyNotificationPreviewPlaying by mutableStateOf(false)
        private set
    var nextSongPreviewPosition by mutableIntStateOf(
        prefs.getInt(
            spec.nextSongPreviewPositionKey,
            RootConstants.DEFAULT_HOOK_AOD_NEXT_SONG_PREVIEW_POSITION,
        ).coerceIn(
            RootConstants.AOD_NEXT_SONG_PREVIEW_POSITION_LEFT,
            RootConstants.AOD_NEXT_SONG_PREVIEW_POSITION_RIGHT,
        )
    )
        private set
    var songInfoDisplayStyle by mutableIntStateOf(
        spec.songInfoDisplayStyleKey?.let { ClassicAodSongInfoConfig.displayStyle(prefs) }
            ?: RootConstants.AOD_SONG_INFO_DISPLAY_STYLE_NONE
    )
        private set
    var songInfoFormat by mutableIntStateOf(
        spec.songInfoFormatKey?.let { ClassicAodSongInfoConfig.format(prefs) }
            ?: RootConstants.DEFAULT_HOOK_CLASSIC_AOD_SONG_INFO_FORMAT
    )
        private set
    var songInfoPosition by mutableIntStateOf(
        spec.songInfoPositionKey?.let { ClassicAodSongInfoConfig.embeddedPosition(prefs) }
            ?: RootConstants.DEFAULT_HOOK_CLASSIC_AOD_SONG_INFO_POSITION
    )
        private set
    var songInfoTextSize by mutableIntStateOf(
        spec.songInfoTextSizeKey?.let { ClassicAodSongInfoConfig.embeddedTextSize(prefs) }
            ?: RootConstants.DEFAULT_HOOK_CLASSIC_AOD_SONG_INFO_TEXT_SIZE
    )
        private set
    var showSongInfoIcon by mutableStateOf(
        spec.songInfoShowIconKey?.let { ClassicAodSongInfoConfig.showsEmbeddedIcon(prefs) }
            ?: RootConstants.DEFAULT_HOOK_CLASSIC_AOD_SONG_INFO_SHOW_ICON
    )
        private set

    val translationDisplayed: Boolean
        get() = translationDisplayMode != RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_OFF
    val isStandbyStyle: Boolean
        get() = spec.hasStyleSelector && aodStyle == RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY

    fun updateMainTextSize(value: Int) { mainTextSize = value; save(spec.mainTextSizeKey, value) }
    fun updateBackingTextSize(value: Int) { backingTextSize = value; save(spec.backingTextSizeKey, value) }
    fun updateTranslationTextSize(value: Int) {
        translationTextSize = value
        save(spec.translationTextSizeKey, value)
    }
    fun updateShowNextLyric(value: Boolean) { showNextLyric = value; save(spec.showNextLyricKey, value) }
    fun updateNextLyricStyle(value: Int) { nextLyricStyle = value; save(spec.nextLyricStyleKey, value) }
    fun updateDuetLyrics(value: Boolean) { duetLyrics = value; save(spec.duetLyricsKey, value) }
    fun updateCenterNonDuetSong(value: Boolean) {
        centerNonDuetSong = value
        save(spec.centerNonDuetSongKey, value)
    }
    fun updateCenterGroupVocals(value: Boolean) {
        centerGroupVocals = value
        save(spec.centerGroupVocalsKey, value)
    }
    fun updatePauseStyle(value: Int) { pauseStyle = value; save(spec.pauseStyleKey, value) }
    fun updateTranslationDisplayMode(value: Int) {
        translationDisplayMode = value
        save(spec.translationDisplayKey, value)
    }
    fun updateTranslationFallback(value: Boolean) {
        translationFallback = value
        save(spec.translationFallbackKey, value)
    }
    fun updateSwapTranslation(value: Boolean) { swapTranslation = value; save(spec.swapTranslationKey, value) }
    fun updateNextSongPreview(value: Boolean) { nextSongPreview = value; save(spec.nextSongPreviewKey, value) }
    fun updateNextSongPreviewPosition(value: Int) {
        nextSongPreviewPosition = value
        save(spec.nextSongPreviewPositionKey, value)
    }
    fun updateHidePureMusicPlaceholder(value: Boolean) {
        hidePureMusicPlaceholder = value
        save(spec.hidePureMusicPlaceholderKey, value)
    }
    fun updateWordSyncEffect(value: Boolean) {
        val key = spec.wordSyncEffectKey ?: return
        wordSyncEffect = value
        save(key, value)
    }
    fun updateInterludeDots(value: Boolean) {
        val key = spec.interludeDotsKey ?: return
        interludeDots = value
        save(key, value)
    }
    fun updateLyricScroll(value: Boolean) {
        val key = spec.lyricScrollKey ?: return
        lyricScroll = value
        save(key, value)
    }
    fun updateAodStyle(value: Int) {
        val key = spec.styleKey ?: return
        val sanitized = AodMediaLyricPolicy.sanitizeLockScreenStyle(value)
        aodStyle = sanitized
        save(key, sanitized)
        if (sanitized != RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY) {
            stopStandbyNotificationPreview()
        }
    }
    fun updateStandbyBlurEffect(value: Int) {
        val key = spec.standbyBlurEffectKey ?: return
        val sanitized = AodMediaLyricPolicy.sanitizeStandbyBlurEffect(value)
        standbyBlurEffect = sanitized
        save(key, sanitized)
    }
    fun updateStandbyBlurAnimation(value: Boolean) {
        val key = spec.standbyBlurAnimationKey ?: return
        standbyBlurAnimation = value
        save(key, value)
    }
    fun updateStandbyNativeBlurRadiusRange(minDp: Float, maxDp: Float) {
        val minKey = spec.standbyNativeBlurMinRadiusDpKey ?: return
        val maxKey = spec.standbyNativeBlurMaxRadiusDpKey ?: return
        val (safeMin, safeMax) = AodMediaLyricPolicy.sanitizeStandbyNativeBlurRange(minDp, maxDp)
        standbyNativeBlurMinRadiusDp = safeMin
        standbyNativeBlurMaxRadiusDp = safeMax
        save(minKey, safeMin)
        save(maxKey, safeMax)
    }
    fun updateStandbyAdvancedBlurRadiusRange(minPx: Int, maxPx: Int) {
        val minKey = spec.standbyAdvancedBlurMinRadiusPxKey ?: return
        val maxKey = spec.standbyAdvancedBlurMaxRadiusPxKey ?: return
        val (safeMin, safeMax) = AodMediaLyricPolicy.sanitizeStandbyAdvancedBlurRange(minPx, maxPx)
        standbyAdvancedBlurMinRadiusPx = safeMin
        standbyAdvancedBlurMaxRadiusPx = safeMax
        save(minKey, safeMin)
        save(maxKey, safeMax)
    }
    fun updateStandbyClockMode(value: Int) {
        val key = spec.standbyClockModeKey ?: return
        val sanitized = StandbyClockPolicy.sanitizeClockMode(value)
        standbyClockMode = sanitized
        save(key, sanitized)
    }
    fun updateStandbyClockShowSeconds(value: Boolean) {
        val key = spec.standbyClockShowSecondsKey ?: return
        standbyClockShowSeconds = value
        save(key, value)
    }
    fun toggleStandbyClockExtraFlag(flag: Int) {
        val key = spec.standbyClockExtraFlagsKey ?: return
        val updated = StandbyClockPolicy.toggleExtraFlag(standbyClockExtraFlags, flag)
        standbyClockExtraFlags = updated
        save(key, updated)
    }
    fun updateStandbyOrientationMode(value: Int) {
        val key = spec.standbyOrientationKey ?: return
        val sanitized = StandbyAodPolicy.sanitizeOrientationMode(value)
        standbyOrientationMode = sanitized
        save(key, sanitized)
    }
    fun updateStandbyAnimatedCoverMode(value: Int) {
        val key = spec.standbyAnimatedCoverKey ?: return
        val sanitized = StandbyAodPolicy.sanitizeAnimatedCoverMode(value)
        standbyAnimatedCoverMode = sanitized
        save(key, sanitized)
    }
    fun updateStandbyLockScreenCoverTap(value: Boolean) {
        val key = spec.standbyLockScreenCoverTapKey ?: return
        standbyLockScreenCoverTap = value
        save(key, value)
    }
    fun updateStandbyPreventScreenOff(value: Boolean) {
        val key = spec.standbyPreventScreenOffKey ?: return
        standbyPreventScreenOff = value
        save(key, value)
    }
    fun updateStandbyWordSyncEffect(value: Boolean) {
        val key = spec.standbyWordSyncEffectKey ?: return
        standbyWordSyncEffect = value
        save(key, value)
    }
    fun updateStandbyWordHighlightHdr(value: Boolean) {
        val key = spec.standbyWordHighlightHdrKey ?: return
        standbyWordHighlightHdr = value
        save(key, value)
    }
    fun updateStandbyInterludeDots(value: Boolean) {
        val key = spec.standbyInterludeDotsKey ?: return
        standbyInterludeDots = value
        save(key, value)
    }
    fun updateStandbyLyricScroll(value: Boolean) {
        val key = spec.standbyLyricScrollKey ?: return
        standbyLyricScroll = value
        save(key, value)
    }
    fun updateStandbyBurnInProtection(value: Boolean) {
        val key = spec.standbyBurnInProtectionKey ?: return
        standbyBurnInProtection = value
        save(key, value)
    }
    fun updateStandbyManualExitMode(value: Int) {
        val key = spec.standbyManualExitModeKey ?: return
        val sanitized = StandbyAodPolicy.sanitizeManualExitMode(value)
        standbyManualExitMode = sanitized
        save(key, sanitized)
    }
    fun updateStandbyNotificationMode(value: Int) {
        val key = spec.standbyNotificationModeKey ?: return
        val sanitized = StandbyNotificationPolicy.sanitizeMode(value)
        standbyNotificationMode = sanitized
        save(key, sanitized)
        if (!StandbyNotificationPolicy.isEnabled(sanitized)) {
            stopStandbyNotificationPreview()
        }
    }
    fun refreshStandbyNotificationWhitelist(prefs: SharedPreferences) {
        val key = spec.standbyNotificationWhitelistKey ?: return
        standbyNotificationWhitelist = prefs.readStandbyNotificationWhitelist(key)
    }
    fun triggerStandbyNotificationPreview() {
        if (!isStandbyStyle || !StandbyNotificationPolicy.isEnabled(standbyNotificationMode)) return
        standbyNotificationPreviewGeneration++
        isStandbyNotificationPreviewPlaying = true
    }
    fun stopStandbyNotificationPreview() {
        isStandbyNotificationPreviewPlaying = false
    }
    fun updateStandbyNoLyricStyle(value: Int) {
        val key = spec.standbyNoLyricStyleKey ?: return
        val sanitized = StandbyNoLyricPolicy.sanitizeStyle(value)
        standbyNoLyricStyle = sanitized
        save(key, sanitized)
    }
    fun toggleStandbyNoLyricWidgetFlag(flag: Int) {
        val key = spec.standbyNoLyricWidgetsKey ?: return
        val updated = StandbyNoLyricPolicy.toggleWidgetFlag(standbyNoLyricWidgets, flag)
        standbyNoLyricWidgets = updated
        save(key, updated)
    }
    fun updateSongInfoDisplayStyle(value: Int) {
        val key = spec.songInfoDisplayStyleKey ?: return
        songInfoDisplayStyle = value
        save(key, value)
    }
    /** [value] 是存储值（AOD_SONG_INFO_FORMAT_TITLE 起），不是下拉序号。 */
    fun updateSongInfoFormat(value: Int) {
        val key = spec.songInfoFormatKey ?: return
        songInfoFormat = value
        save(key, value)
    }
    fun updateSongInfoPosition(value: Int) {
        val key = spec.songInfoPositionKey ?: return
        songInfoPosition = value
        save(key, value)
    }
    fun updateSongInfoTextSize(value: Int) {
        val key = spec.songInfoTextSizeKey ?: return
        songInfoTextSize = value
        save(key, value)
    }
    fun updateShowSongInfoIcon(value: Boolean) {
        val key = spec.songInfoShowIconKey ?: return
        showSongInfoIcon = value
        save(key, value)
    }
}
