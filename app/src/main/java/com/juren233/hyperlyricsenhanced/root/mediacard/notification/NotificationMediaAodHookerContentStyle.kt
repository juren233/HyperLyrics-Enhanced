/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

@file:Suppress("PrivateApi")

package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.view.animation.DecelerateInterpolator
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.common.ClassicAodSongInfoConfig
import com.juren233.hyperlyricsenhanced.common.FloatPreferences
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.lyric.LyricDisplayTextPolicy
import com.juren233.hyperlyricsenhanced.common.lyric.LyricMetadataKeys
import com.juren233.hyperlyricsenhanced.common.media.MediaMetadataHelper
import com.juren233.hyperlyricsenhanced.common.media.NextTrackMetadataCache
import com.juren233.hyperlyricsenhanced.lyric.model.interfaces.IRichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.view.SongPreprocessor
import com.juren233.hyperlyricsenhanced.online.utils.ChineseUtils
import com.juren233.hyperlyricsenhanced.root.ClassicAodFocusNotificationRecovery
import com.juren233.hyperlyricsenhanced.root.LyriconDataBridge
import com.juren233.hyperlyricsenhanced.root.PureMusicKeywords
import com.juren233.hyperlyricsenhanced.root.island.IslandRuntimePreferenceReader
import com.juren233.hyperlyricsenhanced.root.utils.DisplayDiagnosticLogger
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger
import com.juren233.hyperlyricsenhanced.root.utils.MediaCardDiagnosticLogger
import io.github.libxposed.api.XposedInterface.Chain
import io.github.libxposed.api.XposedInterface.HookHandle
import io.github.libxposed.api.XposedInterface.Hooker
import io.github.libxposed.api.XposedModule
import java.lang.ref.WeakReference
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Executable
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.roundToInt

internal fun NotificationMediaAodLyricHooker.isSimplifyTraditionalLyricsActive(
    playerPackageName: String?,
    prefsOverride: SharedPreferences? = prefs,
): Boolean {
    val currentLine = LyriconDataBridge.currentLyricLine ?: return false
    if (currentLine.metadata?.getBoolean(SongPreprocessor.KEY_TITLE_LINE) == true) return false
    val enabled = prefsOverride?.let {
        IslandRuntimePreferenceReader.getBoolean(
            it,
            RootConstants.KEY_HOOK_SIMPLIFY_TRADITIONAL_LYRICS,
            RootConstants.DEFAULT_HOOK_SIMPLIFY_TRADITIONAL_LYRICS,
        )
    } == true
    return LyricDisplayTextPolicy.shouldSimplifyTraditionalLyrics(enabled, playerPackageName)
}

internal fun NotificationMediaAodLyricHooker.currentContent(
    style: AodTextStyleConfig,
    playerPackageName: String? = LyriconDataBridge.currentLyricPackageName
        ?: LyriconDataBridge.activePackageName,
    context: Context? = null,
    prefsOverride: SharedPreferences? = prefs,
): AodLyricContent {
    val currentLine = LyriconDataBridge.currentLyricLine
    val isLyricLine = currentLine != null && currentLine.metadata?.getBoolean(
        SongPreprocessor.KEY_TITLE_LINE
    ) != true
    val removeCjkLyricSpaces = isLyricLine && prefsOverride?.let {
        IslandRuntimePreferenceReader.getBoolean(
            it,
            RootConstants.KEY_HOOK_REMOVE_CJK_LYRIC_SPACES,
            RootConstants.DEFAULT_HOOK_REMOVE_CJK_LYRIC_SPACES,
        )
    } == true
    val simplifyTraditionalLyrics = isSimplifyTraditionalLyricsActive(playerPackageName, prefsOverride)
    /** 只处理 AOD 展示文本，发音 roma 不进入此处理。 */
    fun displayText(text: String?): String? = LyricDisplayTextPolicy.transformText(
        text = text,
        simplifyTraditional = simplifyTraditionalLyrics,
        removeCjkSpaces = removeCjkLyricSpaces,
        simplify = { value ->
            if (context != null) {
                ChineseUtils.toSimplified(context, value)
            } else {
                ChineseUtils.toSimplified(value)
            }
        },
    )
    val suppressNoLyricPlaceholder =
        AodMediaLyricPolicy.shouldSuppressNoLyricPlaceholder(
            isTextMode = LyriconDataBridge.isTextMode,
            hasActualLyrics = currentActualLyrics().isNotEmpty(),
        ) || hidesPureMusicPlaceholder(style)
    val line = LyriconDataBridge.currentLyricLine.takeUnless {
        suppressNoLyricPlaceholder
    }
    val nextLine = LyriconDataBridge.currentNextLyricLine.takeUnless {
        suppressNoLyricPlaceholder
    }
    val metadata = line?.metadata
    val isOverlappingGroup = metadata?.getBoolean(
        LyricMetadataKeys.OVERLAPPING_LYRICS_GROUP
    ) == true
    val main = if (suppressNoLyricPlaceholder) {
        ""
    } else {
        line?.text?.trim().orEmpty().ifBlank {
            LyriconDataBridge.currentLyric?.trim().orEmpty()
        }
    }
    val mainAlignedRight = line?.isAlignedRight == true
    val backingAlignedRight = metadata?.getBoolean(
        LyricMetadataKeys.CONCURRENT_SECONDARY_ALIGNED_RIGHT,
        mainAlignedRight
    ) ?: mainAlignedRight
    val primaryBacking = if (isOverlappingGroup) {
        metadata.getString(LyricMetadataKeys.OVERLAPPING_PRIMARY_BACKING)
    } else {
        line?.secondary
    }
    val primaryBackingTranslation = if (isOverlappingGroup) {
        metadata.getString(
            LyricMetadataKeys.OVERLAPPING_PRIMARY_BACKING_TRANSLATION
        )
    } else {
        metadata?.getString(LyricMetadataKeys.BACKGROUND_VOCALS_TRANSLATION)
    }
    val overlappingMain = if (isOverlappingGroup) line.secondary else null
    val overlappingTranslation = if (isOverlappingGroup) {
        metadata.getString(LyricMetadataKeys.OVERLAPPING_SECONDARY_TRANSLATION)
    } else {
        null
    }
    val overlappingBacking = if (isOverlappingGroup) {
        metadata.getString(LyricMetadataKeys.OVERLAPPING_SECONDARY_BACKING)
    } else {
        null
    }
    val overlappingBackingTranslation = if (isOverlappingGroup) {
        metadata.getString(
            LyricMetadataKeys.OVERLAPPING_SECONDARY_BACKING_TRANSLATION
        )
    } else {
        null
    }
    return AodMediaLyricPolicy.assembleContent(
        main = displayText(main),
        translation = displayText(line?.translation),
        backing = displayText(primaryBacking),
        backingTranslation = displayText(primaryBackingTranslation),
        roma = line?.roma,
        overlappingMain = displayText(overlappingMain),
        overlappingTranslation = displayText(overlappingTranslation),
        overlappingBacking = displayText(overlappingBacking),
        overlappingBackingTranslation = displayText(overlappingBackingTranslation),
        next = displayText(nextLine?.text),
        showNext = style.showNextLyric,
        mainAlignedRight = mainAlignedRight,
        backingAlignedRight = mainAlignedRight,
        overlappingAlignedRight = backingAlignedRight,
        overlappingBackingAlignedRight = backingAlignedRight,
        mainGroupVocals =
            line?.metadata?.getBoolean(LyricMetadataKeys.GROUP_VOCALS) == true,
        nextAlignedRight = nextLine?.isAlignedRight == true,
        nextGroupVocals =
            nextLine?.metadata?.getBoolean(LyricMetadataKeys.GROUP_VOCALS) == true,
        duetLyrics = style.duetLyrics,
        centerNonDuetSong = style.centerNonDuetSong &&
            LyriconDataBridge.currentSong?.lyrics.orEmpty().none { it.isAlignedRight },
        centerGroupVocals = style.centerGroupVocals,
        translationDisplayMode = style.translationDisplayMode,
        translationFallback = style.translationFallback,
    )
}

internal data class AodNextSongPreviewTiming(
    val hasActualLyrics: Boolean,
    val lastLyricStartMs: Long,
    val onFinalActualLyric: Boolean,
    val durationMs: Long,
    val previewStartMs: Long,
)

internal fun isRealAodLyricLine(line: IRichLyricLine): Boolean {
    val metadata = line.metadata
    if (metadata?.getBoolean(SongPreprocessor.KEY_TITLE_LINE) == true) return false
    if (metadata?.getBoolean(LyricMetadataKeys.INSTRUMENTAL) == true) return false
    if (LyriconDataBridge.isInterludeIndicatorText(line.text)) return false
    if (line.text.isNullOrBlank() && line.secondary.isNullOrBlank()) return false
    return true
}

internal fun NotificationMediaAodLyricHooker.resolveNextSongPreviewTiming(
    style: AodTextStyleConfig,
    mediaDurationMs: Long,
    timeline: LyriconDataBridge.LyricTimelineSnapshot = LyriconDataBridge.timelineSnapshot(),
    actualLyrics: List<IRichLyricLine> = currentActualLyrics(),
): AodNextSongPreviewTiming {
    val hasActualLyrics = actualLyrics.isNotEmpty() && !hidesPureMusicPlaceholder(style)
    val durationMs = AodMediaLyricPolicy.resolveTrackDurationMs(
        mediaDurationMs = mediaDurationMs,
        lyricDurationMs = LyriconDataBridge.currentSong?.duration ?: -1L,
    )
    if (!hasActualLyrics) {
        return AodNextSongPreviewTiming(
            hasActualLyrics = false,
            lastLyricStartMs = -1L,
            onFinalActualLyric = false,
            durationMs = durationMs,
            previewStartMs = AodMediaLyricPolicy.nextSongPreviewStartMs(
                durationMs = durationMs,
                hasActualLyrics = false,
                lastLyricStartMs = -1L,
            ),
        )
    }
    val lastRealIndex = if (timeline.isTextMode) {
        -1
    } else {
        timeline.lines.indexOfLast(::isRealAodLyricLine)
    }
    val lastRealLine = if (lastRealIndex >= 0) timeline.lines[lastRealIndex] else null
    val onFinalActualLyric = !timeline.isTextMode &&
        lastRealIndex >= 0 &&
        timeline.currentIndex >= lastRealIndex
    val lastLyricStartMs = lastRealLine?.begin
        ?: actualLyrics.maxOfOrNull { it.begin }
        ?: -1L
    return AodNextSongPreviewTiming(
        hasActualLyrics = true,
        lastLyricStartMs = lastLyricStartMs,
        onFinalActualLyric = onFinalActualLyric,
        durationMs = durationMs,
        previewStartMs = AodMediaLyricPolicy.nextSongPreviewStartMs(
            durationMs = durationMs,
            hasActualLyrics = true,
            lastLyricStartMs = lastLyricStartMs,
        ),
    )
}

internal fun NotificationMediaAodLyricHooker.lookupNextSongPreview(
    context: Context,
    packageName: String,
    mediaInfo: MediaMetadataHelper.MediaInfo,
    surface: String,
): MediaMetadataHelper.NextMediaLookup {
    val lyricSong = LyriconDataBridge.currentSong?.takeIf {
        LyriconDataBridge.currentLyricPackageName == packageName
    }
    val lookup = MediaMetadataHelper.getNextMediaLookup(
        context = context,
        packageName = packageName,
        current = mediaInfo,
        lyricTitle = lyricSong?.name,
        lyricArtist = lyricSong?.artist,
    )
    recordNextSongPreviewLookupResult(lookup.mediaInfo.title.isNotBlank())
    if (BuildConfig.DEBUG) {
        val channel = if (surface == "classic") "AOD_CLASSIC" else "AOD_LOCK"
        DisplayDiagnosticLogger.logLazy(
            channel = channel,
            result = if (lookup.mediaInfo.title.isNotBlank()) "next_preview_hit" else "next_preview_miss",
            reason = lookup.reason,
            dedupeKey = "AOD_NEXT_PREVIEW/$surface/$packageName",
        ) {
            "pkg=$packageName, nextTitle=${lookup.mediaInfo.title}, source=${lookup.source}, " +
                "lyricMatched=${lyricSong != null}, mediaDur=${mediaInfo.duration}, " +
                "songDur=${LyriconDataBridge.currentSong?.duration ?: -1L}"
        }
    }
    return lookup
}

internal fun NotificationMediaAodLyricHooker.appendNextSongPreview(
    content: AodLyricContent,
    style: AodTextStyleConfig,
    context: Context,
    packageName: String?,
    surface: String = "card",
): AodLyricContent {
    if (!style.nextSongPreview || packageName.isNullOrBlank()) return content
    syncObservedNextMediaRevision()
    val mediaInfo = MediaMetadataHelper.getMediaInfo(context, packageName, HookLogger)
    val timing = resolveNextSongPreviewTiming(
        style = style,
        mediaDurationMs = mediaInfo.duration,
    )
    val position = LyriconDataBridge.estimatedPosition()
        ?: LyriconDataBridge.currentPosition
    val shouldShow = AodMediaLyricPolicy.shouldShowNextSongPreview(
        enabled = true,
        positionMs = position,
        durationMs = timing.durationMs,
        // 占位歌词已隐藏时按无歌词处理，只在结尾前预告，不从占位行开始一直显示。
        hasActualLyrics = timing.hasActualLyrics,
        lastLyricStartMs = timing.lastLyricStartMs,
        onFinalActualLyric = timing.onFinalActualLyric,
    )
    if (!shouldShow) {
        if (BuildConfig.DEBUG && timing.onFinalActualLyric) {
            DisplayDiagnosticLogger.logLazy(
                channel = if (surface == "classic") "AOD_CLASSIC" else "AOD_LOCK",
                result = "next_preview_suppressed",
                reason = "policy_rejected",
                dedupeKey = "AOD_NEXT_PREVIEW/$surface/$packageName",
            ) {
                "pkg=$packageName, pos=$position, dur=${timing.durationMs}, " +
                    "lastStart=${timing.lastLyricStartMs}, onFinal=${timing.onFinalActualLyric}"
            }
        }
        return content
    }
    val nextSong = lookupNextSongPreview(
        context = context,
        packageName = packageName,
        mediaInfo = mediaInfo,
        surface = surface,
    ).mediaInfo
    val preview = AodMediaLyricPolicy.formatNextSongPreview(
        title = nextSong.title,
        artist = nextSong.artist,
    )
    return if (preview.isBlank()) {
        content
    } else {
        content.copy(
            next = preview,
            nextAlignment = AodMediaLyricPolicy.nextSongPreviewAlignment(
                style.nextSongPreviewPosition
            ),
        )
    }
}

/** 开启「纯音乐隐藏占位歌词」且当前歌曲按「纯音乐判定关键词」判为纯音乐：占位歌词不显示。 */
internal fun NotificationMediaAodLyricHooker.hidesPureMusicPlaceholder(
    style: AodTextStyleConfig,
    prefsOverride: SharedPreferences? = prefs,
): Boolean {
    if (!style.hidePureMusicPlaceholder) return false
    val currentPrefs = prefsOverride ?: return false
    return LyriconDataBridge.isPureMusic(PureMusicKeywords.of(currentPrefs))
}

internal fun NotificationMediaAodLyricHooker.currentActualLyrics() =
    LyriconDataBridge.currentSong?.lyrics.orEmpty().filter(::isRealAodLyricLine)

internal fun NotificationMediaAodLyricHooker.lockScreenAodTextStyle(): AodTextStyleConfig =
    lockScreenAodTextStyle(prefs)

/** 锁屏 AOD 的显示设置；[prefs] 为空时全部取默认值。 */
internal fun lockScreenAodTextStyle(prefs: SharedPreferences?): AodTextStyleConfig = with(prefs) {
    val nativeBlurRange = prefs.readStandbyNativeBlurRange()
    val advancedBlurRange = prefs.readStandbyAdvancedBlurRange()
    AodTextStyleConfig(
    mainTextSize = readAodTextSize(
        key = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_MAIN_TEXT_SIZE,
        defaultValue = RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_MAIN_TEXT_SIZE,
        min = RootConstants.MIN_HOOK_AOD_MAIN_TEXT_SIZE,
        max = RootConstants.MAX_HOOK_AOD_MAIN_TEXT_SIZE,
    ),
    backingTextSize = readAodTextSize(
        key = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_BACKING_TEXT_SIZE,
        defaultValue = RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_BACKING_TEXT_SIZE,
        min = RootConstants.MIN_HOOK_AOD_BACKING_TEXT_SIZE,
        max = RootConstants.MAX_HOOK_AOD_BACKING_TEXT_SIZE,
    ),
    translationTextSize = readAodTextSize(
        key = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_TRANSLATION_TEXT_SIZE,
        defaultValue = RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_TRANSLATION_TEXT_SIZE,
        min = RootConstants.MIN_HOOK_AOD_TRANSLATION_TEXT_SIZE,
        max = RootConstants.MAX_HOOK_AOD_TRANSLATION_TEXT_SIZE,
    ),
    showNextLyric = prefs?.getBoolean(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_SHOW_NEXT_LYRIC,
        RootConstants.DEFAULT_HOOK_AOD_SHOW_NEXT_LYRIC,
    ) ?: RootConstants.DEFAULT_HOOK_AOD_SHOW_NEXT_LYRIC,
    nextLyricStyle = readAodNextLyricStyle(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_NEXT_LYRIC_STYLE
    ),
    duetLyrics = prefs?.getBoolean(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_DUET_LYRICS,
        RootConstants.DEFAULT_HOOK_AOD_DUET_LYRICS,
    ) ?: RootConstants.DEFAULT_HOOK_AOD_DUET_LYRICS,
    centerNonDuetSong = prefs?.getBoolean(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_CENTER_NON_DUET_SONG,
        RootConstants.DEFAULT_HOOK_AOD_CENTER_NON_DUET_SONG,
    ) ?: RootConstants.DEFAULT_HOOK_AOD_CENTER_NON_DUET_SONG,
    centerGroupVocals = prefs?.getBoolean(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_CENTER_GROUP_VOCALS,
        RootConstants.DEFAULT_HOOK_AOD_CENTER_GROUP_VOCALS,
    ) ?: RootConstants.DEFAULT_HOOK_AOD_CENTER_GROUP_VOCALS,
    pauseStyle = readAodPauseStyle(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_PAUSE_STYLE
    ),
    translationDisplayMode = AodMediaLyricPolicy.readTranslationPronunciationMode(
        prefs = prefs,
        key = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_TRANSLATION_DISPLAY,
        defaultValue = RootConstants.DEFAULT_HOOK_AOD_TRANSLATION_DISPLAY_MODE,
    ),
    translationFallback = prefs?.getBoolean(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_TRANSLATION_FALLBACK,
        RootConstants.DEFAULT_HOOK_AOD_TRANSLATION_FALLBACK,
    ) ?: RootConstants.DEFAULT_HOOK_AOD_TRANSLATION_FALLBACK,
    swapTranslation = prefs?.getBoolean(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_SWAP_TRANSLATION,
        RootConstants.DEFAULT_HOOK_AOD_SWAP_TRANSLATION,
    ) ?: RootConstants.DEFAULT_HOOK_AOD_SWAP_TRANSLATION,
    nextSongPreview = prefs?.getBoolean(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_NEXT_SONG_PREVIEW,
        RootConstants.DEFAULT_HOOK_AOD_NEXT_SONG_PREVIEW,
    ) ?: RootConstants.DEFAULT_HOOK_AOD_NEXT_SONG_PREVIEW,
    nextSongPreviewPosition = readAodNextSongPreviewPosition(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_NEXT_SONG_PREVIEW_POSITION
    ),
    hidePureMusicPlaceholder = prefs?.getBoolean(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_HIDE_PURE_MUSIC_PLACEHOLDER,
        RootConstants.DEFAULT_HOOK_AOD_HIDE_PURE_MUSIC_PLACEHOLDER,
    ) ?: RootConstants.DEFAULT_HOOK_AOD_HIDE_PURE_MUSIC_PLACEHOLDER,
    wordSyncEffect = prefs?.getBoolean(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_WORD_SYNC_EFFECT,
        RootConstants.DEFAULT_HOOK_AOD_WORD_SYNC_EFFECT,
    ) ?: RootConstants.DEFAULT_HOOK_AOD_WORD_SYNC_EFFECT,
    interludeDots = prefs?.getBoolean(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_INTERLUDE_DOTS,
        RootConstants.DEFAULT_HOOK_AOD_INTERLUDE_DOTS,
    ) ?: RootConstants.DEFAULT_HOOK_AOD_INTERLUDE_DOTS,
    lyricScroll = prefs?.getBoolean(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_LYRIC_SCROLL,
        RootConstants.DEFAULT_HOOK_AOD_LYRIC_SCROLL,
    ) ?: RootConstants.DEFAULT_HOOK_AOD_LYRIC_SCROLL,
    lockScreenStyle = readLockScreenAodStyle(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STYLE
    ),
    standbyBlurEffect = readStandbyBlurEffect(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_BLUR_EFFECT
    ),
    standbyBlurAnimation = prefs?.getBoolean(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_BLUR_ANIMATION,
        RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_BLUR_ANIMATION,
    ) ?: RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_BLUR_ANIMATION,
    standbyNativeBlurMinRadiusDp = nativeBlurRange.first,
    standbyNativeBlurMaxRadiusDp = nativeBlurRange.second,
    standbyAdvancedBlurMinRadiusPx = advancedBlurRange.first,
    standbyAdvancedBlurMaxRadiusPx = advancedBlurRange.second,
    standbyClockMode = readStandbyClockMode(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_MODE
    ),
    standbyClockShowSeconds = prefs?.getBoolean(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_SHOW_SECONDS,
        RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_SHOW_SECONDS,
    ) ?: RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_SHOW_SECONDS,
    standbyClockExtraFlags = readStandbyClockExtraFlags(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_EXTRA_FLAGS
    ),
    standbyOrientationMode = readStandbyOrientationMode(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ORIENTATION
    ),
    standbyAnimatedCoverMode = readStandbyAnimatedCoverMode(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ANIMATED_COVER
    ),
    standbyNotificationMode = readStandbyNotificationMode(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NOTIFICATION_MODE
    ),
    standbyLockScreenCoverTap = readStandbyLockScreenCoverTap(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_LOCK_SCREEN_COVER_TAP
    ),
    standbyPreventScreenOff = readStandbyPreventScreenOff(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_PREVENT_SCREEN_OFF
    ),
    standbyWordSyncEffect = prefs?.getBoolean(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_WORD_SYNC_EFFECT,
        RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_WORD_SYNC_EFFECT,
    ) ?: RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_WORD_SYNC_EFFECT,
    standbyWordHighlightHdr = prefs?.getBoolean(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_WORD_HIGHLIGHT_HDR,
        RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_WORD_HIGHLIGHT_HDR,
    ) ?: RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_WORD_HIGHLIGHT_HDR,
    standbyInterludeDots = prefs?.getBoolean(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_INTERLUDE_DOTS,
        RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_INTERLUDE_DOTS,
    ) ?: RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_INTERLUDE_DOTS,
    standbyLyricScroll = prefs?.getBoolean(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_LYRIC_SCROLL,
        RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_LYRIC_SCROLL,
    ) ?: RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_LYRIC_SCROLL,
    standbyBurnInProtection = prefs?.getBoolean(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_BURN_IN_PROTECTION,
        RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_BURN_IN_PROTECTION,
    ) ?: RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_BURN_IN_PROTECTION,
    standbyManualExitMode = readStandbyManualExitMode(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_MANUAL_EXIT_MODE
    ),
    standbyNoLyricStyle = readStandbyNoLyricStyle(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_STYLE
    ),
    standbyNoLyricWidgets = readStandbyNoLyricWidgets(
        RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_WIDGETS
    ),
) }

internal fun NotificationMediaAodLyricHooker.classicAodTextStyle(): AodTextStyleConfig =
    classicAodTextStyle(prefs)

/** 自定义 AOD 的显示设置；[prefs] 为空时全部取默认值。 */
internal fun classicAodTextStyle(prefs: SharedPreferences?): AodTextStyleConfig = with(prefs) { AodTextStyleConfig(
    mainTextSize = readAodTextSize(
        key = RootConstants.KEY_HOOK_CLASSIC_AOD_MAIN_TEXT_SIZE,
        defaultValue = RootConstants.DEFAULT_HOOK_CLASSIC_AOD_MAIN_TEXT_SIZE,
        min = RootConstants.MIN_HOOK_AOD_MAIN_TEXT_SIZE,
        max = RootConstants.MAX_HOOK_AOD_MAIN_TEXT_SIZE,
    ),
    backingTextSize = readAodTextSize(
        key = RootConstants.KEY_HOOK_CLASSIC_AOD_BACKING_TEXT_SIZE,
        defaultValue = RootConstants.DEFAULT_HOOK_CLASSIC_AOD_BACKING_TEXT_SIZE,
        min = RootConstants.MIN_HOOK_AOD_BACKING_TEXT_SIZE,
        max = RootConstants.MAX_HOOK_AOD_BACKING_TEXT_SIZE,
    ),
    translationTextSize = readAodTextSize(
        key = RootConstants.KEY_HOOK_CLASSIC_AOD_TRANSLATION_TEXT_SIZE,
        defaultValue = RootConstants.DEFAULT_HOOK_CLASSIC_AOD_TRANSLATION_TEXT_SIZE,
        min = RootConstants.MIN_HOOK_AOD_TRANSLATION_TEXT_SIZE,
        max = RootConstants.MAX_HOOK_AOD_TRANSLATION_TEXT_SIZE,
    ),
    showNextLyric = prefs?.getBoolean(
        RootConstants.KEY_HOOK_CLASSIC_AOD_SHOW_NEXT_LYRIC,
        RootConstants.DEFAULT_HOOK_AOD_SHOW_NEXT_LYRIC,
    ) ?: RootConstants.DEFAULT_HOOK_AOD_SHOW_NEXT_LYRIC,
    nextLyricStyle = readAodNextLyricStyle(
        RootConstants.KEY_HOOK_CLASSIC_AOD_NEXT_LYRIC_STYLE
    ),
    duetLyrics = prefs?.getBoolean(
        RootConstants.KEY_HOOK_CLASSIC_AOD_DUET_LYRICS,
        RootConstants.DEFAULT_HOOK_AOD_DUET_LYRICS,
    ) ?: RootConstants.DEFAULT_HOOK_AOD_DUET_LYRICS,
    centerNonDuetSong = prefs?.getBoolean(
        RootConstants.KEY_HOOK_CLASSIC_AOD_CENTER_NON_DUET_SONG,
        RootConstants.DEFAULT_HOOK_AOD_CENTER_NON_DUET_SONG,
    ) ?: RootConstants.DEFAULT_HOOK_AOD_CENTER_NON_DUET_SONG,
    centerGroupVocals = prefs?.getBoolean(
        RootConstants.KEY_HOOK_CLASSIC_AOD_CENTER_GROUP_VOCALS,
        RootConstants.DEFAULT_HOOK_AOD_CENTER_GROUP_VOCALS,
    ) ?: RootConstants.DEFAULT_HOOK_AOD_CENTER_GROUP_VOCALS,
    pauseStyle = readAodPauseStyle(
        RootConstants.KEY_HOOK_CLASSIC_AOD_PAUSE_STYLE
    ),
    translationDisplayMode = AodMediaLyricPolicy.readTranslationPronunciationMode(
        prefs = prefs,
        key = RootConstants.KEY_HOOK_CLASSIC_AOD_TRANSLATION_DISPLAY,
        defaultValue = RootConstants.DEFAULT_HOOK_AOD_TRANSLATION_DISPLAY_MODE,
    ),
    translationFallback = prefs?.getBoolean(
        RootConstants.KEY_HOOK_CLASSIC_AOD_TRANSLATION_FALLBACK,
        RootConstants.DEFAULT_HOOK_AOD_TRANSLATION_FALLBACK,
    ) ?: RootConstants.DEFAULT_HOOK_AOD_TRANSLATION_FALLBACK,
    swapTranslation = prefs?.getBoolean(
        RootConstants.KEY_HOOK_CLASSIC_AOD_SWAP_TRANSLATION,
        RootConstants.DEFAULT_HOOK_AOD_SWAP_TRANSLATION,
    ) ?: RootConstants.DEFAULT_HOOK_AOD_SWAP_TRANSLATION,
    nextSongPreview = prefs?.getBoolean(
        RootConstants.KEY_HOOK_CLASSIC_AOD_NEXT_SONG_PREVIEW,
        RootConstants.DEFAULT_HOOK_AOD_NEXT_SONG_PREVIEW,
    ) ?: RootConstants.DEFAULT_HOOK_AOD_NEXT_SONG_PREVIEW,
    nextSongPreviewPosition = readAodNextSongPreviewPosition(
        RootConstants.KEY_HOOK_CLASSIC_AOD_NEXT_SONG_PREVIEW_POSITION
    ),
    hidePureMusicPlaceholder = prefs?.getBoolean(
        RootConstants.KEY_HOOK_CLASSIC_AOD_HIDE_PURE_MUSIC_PLACEHOLDER,
        RootConstants.DEFAULT_HOOK_AOD_HIDE_PURE_MUSIC_PLACEHOLDER,
    ) ?: RootConstants.DEFAULT_HOOK_AOD_HIDE_PURE_MUSIC_PLACEHOLDER,
    wordSyncEffect = prefs?.getBoolean(
        RootConstants.KEY_HOOK_CLASSIC_AOD_WORD_SYNC_EFFECT,
        RootConstants.DEFAULT_HOOK_AOD_WORD_SYNC_EFFECT,
    ) ?: RootConstants.DEFAULT_HOOK_AOD_WORD_SYNC_EFFECT,
    interludeDots = prefs?.getBoolean(
        RootConstants.KEY_HOOK_CLASSIC_AOD_INTERLUDE_DOTS,
        RootConstants.DEFAULT_HOOK_AOD_INTERLUDE_DOTS,
    ) ?: RootConstants.DEFAULT_HOOK_AOD_INTERLUDE_DOTS,
    lyricScroll = prefs?.getBoolean(
        RootConstants.KEY_HOOK_CLASSIC_AOD_LYRIC_SCROLL,
        RootConstants.DEFAULT_HOOK_AOD_LYRIC_SCROLL,
    ) ?: RootConstants.DEFAULT_HOOK_AOD_LYRIC_SCROLL,
) }

internal fun SharedPreferences?.readAodTextSize(
    key: String,
    defaultValue: Int,
    min: Int,
    max: Int,
): Int = AodMediaLyricPolicy.sanitizeTextSize(
    value = this?.getInt(key, defaultValue) ?: defaultValue,
    defaultValue = defaultValue,
    min = min,
    max = max,
)

internal fun SharedPreferences?.readAodNextLyricStyle(key: String): Int =
    AodMediaLyricPolicy.sanitizeNextLyricStyle(
        this?.getInt(
            key,
            RootConstants.DEFAULT_HOOK_AOD_NEXT_LYRIC_STYLE,
        ) ?: RootConstants.DEFAULT_HOOK_AOD_NEXT_LYRIC_STYLE
    )

internal fun SharedPreferences?.readAodNextSongPreviewPosition(key: String): Int =
    AodMediaLyricPolicy.sanitizeNextSongPreviewPosition(
        this?.getInt(
            key,
            RootConstants.DEFAULT_HOOK_AOD_NEXT_SONG_PREVIEW_POSITION,
        ) ?: RootConstants.DEFAULT_HOOK_AOD_NEXT_SONG_PREVIEW_POSITION
    )

internal fun SharedPreferences?.readAodPauseStyle(key: String): Int =
    (this?.getInt(
        key,
        RootConstants.DEFAULT_HOOK_AOD_PAUSE_STYLE,
    ) ?: RootConstants.DEFAULT_HOOK_AOD_PAUSE_STYLE).coerceIn(
        RootConstants.AOD_PAUSE_STYLE_RESTORE,
        RootConstants.AOD_PAUSE_STYLE_KEEP_LYRICS,
    )

internal fun SharedPreferences?.readLockScreenAodStyle(key: String): Int =
    AodMediaLyricPolicy.sanitizeLockScreenStyle(
        this?.getInt(
            key,
            RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STYLE,
        ) ?: RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STYLE
    )

internal fun SharedPreferences?.readStandbyBlurEffect(key: String): Int =
    AodMediaLyricPolicy.sanitizeStandbyBlurEffect(
        this?.getInt(
            key,
            RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_BLUR_EFFECT,
        ) ?: RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_BLUR_EFFECT
    )

internal fun SharedPreferences?.readStandbyNativeBlurRange(
    minKey: String = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NATIVE_BLUR_MIN_RADIUS_DP,
    maxKey: String = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NATIVE_BLUR_MAX_RADIUS_DP,
): Pair<Float, Float> {
    val configuredMin = if (this != null) {
        FloatPreferences.read(
            this,
            minKey,
            RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_NATIVE_BLUR_MIN_RADIUS_DP,
        )
    } else {
        RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_NATIVE_BLUR_MIN_RADIUS_DP
    }
    val configuredMax = if (this != null) {
        FloatPreferences.read(
            this,
            maxKey,
            RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_NATIVE_BLUR_MAX_RADIUS_DP,
        )
    } else {
        RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_NATIVE_BLUR_MAX_RADIUS_DP
    }
    return AodMediaLyricPolicy.sanitizeStandbyNativeBlurRange(configuredMin, configuredMax)
}

internal fun SharedPreferences?.readStandbyAdvancedBlurRange(
    minKey: String = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ADVANCED_BLUR_MIN_RADIUS_PX,
    maxKey: String = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ADVANCED_BLUR_MAX_RADIUS_PX,
): Pair<Int, Int> {
    val configuredMin = this?.getInt(
        minKey,
        RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_ADVANCED_BLUR_MIN_RADIUS_PX,
    ) ?: RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_ADVANCED_BLUR_MIN_RADIUS_PX
    val configuredMax = this?.getInt(
        maxKey,
        RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_ADVANCED_BLUR_MAX_RADIUS_PX,
    ) ?: RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_ADVANCED_BLUR_MAX_RADIUS_PX
    return AodMediaLyricPolicy.sanitizeStandbyAdvancedBlurRange(configuredMin, configuredMax)
}

internal fun SharedPreferences?.readStandbyClockMode(key: String): Int =
    StandbyClockPolicy.sanitizeClockMode(
        this?.getInt(
            key,
            RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_MODE,
        ) ?: RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_MODE
    )

internal fun SharedPreferences?.readStandbyClockExtraFlags(key: String): Int =
    StandbyClockPolicy.sanitizeExtraFlags(
        this?.getInt(
            key,
            RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_EXTRA_FLAGS,
        ) ?: RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_EXTRA_FLAGS
    )

internal fun SharedPreferences?.readStandbyOrientationMode(
    key: String = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ORIENTATION,
): Int {
    val raw = if (this != null) {
        IslandRuntimePreferenceReader.getInt(
            this,
            key,
            RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_ORIENTATION,
        )
    } else {
        RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_ORIENTATION
    }
    return StandbyAodPolicy.sanitizeOrientationMode(raw)
}

internal fun SharedPreferences?.readStandbyAnimatedCoverMode(
    key: String = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ANIMATED_COVER,
): Int {
    val raw = if (this != null) {
        IslandRuntimePreferenceReader.getInt(
            this,
            key,
            RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_ANIMATED_COVER,
        )
    } else {
        RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_ANIMATED_COVER
    }
    return StandbyAodPolicy.sanitizeAnimatedCoverMode(raw)
}

internal fun SharedPreferences?.readStandbyNotificationMode(
    key: String = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NOTIFICATION_MODE,
): Int {
    val raw = if (this != null) {
        IslandRuntimePreferenceReader.getInt(
            this,
            key,
            RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_NOTIFICATION_MODE,
        )
    } else {
        RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_NOTIFICATION_MODE
    }
    return StandbyNotificationPolicy.sanitizeMode(raw)
}

internal fun SharedPreferences?.readStandbyNotificationWhitelist(
    key: String = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NOTIFICATION_APP_WHITELIST,
): Set<String> {
    val raw = if (this != null) {
        IslandRuntimePreferenceReader.getStringSet(this, key, emptySet())
    } else {
        emptySet()
    }
    return StandbyNotificationPolicy.normalizeWhitelist(raw)
}

internal fun SharedPreferences?.readStandbyLockScreenCoverTap(
    key: String = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_LOCK_SCREEN_COVER_TAP,
): Boolean = if (this != null) {
    IslandRuntimePreferenceReader.getBoolean(
        this,
        key,
        RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_LOCK_SCREEN_COVER_TAP,
    )
} else {
    RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_LOCK_SCREEN_COVER_TAP
}

internal fun SharedPreferences?.readStandbyPreventScreenOff(
    key: String = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_PREVENT_SCREEN_OFF,
): Boolean = if (this != null) {
    IslandRuntimePreferenceReader.getBoolean(
        this,
        key,
        RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_PREVENT_SCREEN_OFF,
    )
} else {
    RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_PREVENT_SCREEN_OFF
}

internal fun SharedPreferences?.readStandbyManualExitMode(
    key: String = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_MANUAL_EXIT_MODE,
): Int {
    val raw = if (this != null) {
        IslandRuntimePreferenceReader.getInt(
            this,
            key,
            RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_MANUAL_EXIT_MODE,
        )
    } else {
        RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_MANUAL_EXIT_MODE
    }
    return StandbyAodPolicy.sanitizeManualExitMode(raw)
}

internal fun SharedPreferences?.readStandbyNoLyricStyle(
    key: String = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_STYLE,
): Int {
    val raw = if (this != null) {
        IslandRuntimePreferenceReader.getInt(
            this,
            key,
            RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_STYLE,
        )
    } else {
        RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_STYLE
    }
    return StandbyNoLyricPolicy.sanitizeStyle(raw)
}

internal fun SharedPreferences?.readStandbyNoLyricWidgets(
    key: String = RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_WIDGETS,
): Int {
    val raw = if (this != null) {
        IslandRuntimePreferenceReader.getInt(
            this,
            key,
            RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_WIDGETS,
        )
    } else {
        RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_WIDGETS
    }
    return StandbyNoLyricPolicy.sanitizeWidgets(raw)
}

