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
import android.app.KeyguardManager
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Rect
import android.media.MediaMetadata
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
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.lyric.CjkLyricWhitespacePolicy
import com.juren233.hyperlyricsenhanced.common.lyric.LyricMetadataKeys
import com.juren233.hyperlyricsenhanced.common.media.MediaMetadataHelper
import com.juren233.hyperlyricsenhanced.common.media.MediaSessionMetadataAdapter
import com.juren233.hyperlyricsenhanced.common.media.MediaSessionMetadataSanitizer
import com.juren233.hyperlyricsenhanced.common.media.SanitizedTrack
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
import com.juren233.hyperlyricsenhanced.lyric.view.SongPreprocessor
import com.juren233.hyperlyricsenhanced.lyric.view.hasLyricLineAdvanced
import com.juren233.hyperlyricsenhanced.root.ClassicAodFocusNotificationRecovery
import com.juren233.hyperlyricsenhanced.root.HookEntry
import com.juren233.hyperlyricsenhanced.root.LyriconDataBridge
import com.juren233.hyperlyricsenhanced.root.LyricsAvailability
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
import kotlin.math.abs
import kotlin.math.roundToInt

@SuppressLint("UseKtx")
internal fun NotificationMediaAodLyricHooker.applyState(controller: Any, state: ControllerState) {
    val diagnosticKey = "AOD_LOCK/${System.identityHashCode(controller)}"
    val api = NotificationMediaAodLyricHooker.resolveApi(controller.javaClass.classLoader) ?: run {
        DisplayDiagnosticLogger.log(
            "AOD_LOCK",
            "skipped",
            "hook_unavailable",
            dedupeKey = diagnosticKey,
        )
        return
    }
    val holder = state.holder ?: api.getHolder(controller) ?: run {
        DisplayDiagnosticLogger.log(
            "AOD_LOCK",
            "skipped",
            "holder_unavailable",
            dedupeKey = diagnosticKey,
        )
        return
    }
    state.holder = holder
    state.playing = NotificationMediaAodLyricHooker.resolvePlaying(
        api,
        controller,
        NotificationMediaAodLyricHooker.resolveLiveMediaData(api, controller, state),
    )
    synchronizeLyricPosition(api, controller)
    val player = api.getPlayer(holder)
    val interactive = player.context.getSystemService(PowerManager::class.java).isInteractive
    state.aodActive = AodMediaLyricPolicy.isLockScreenAodActive(
        fullAod = state.fullAod,
        interactive = interactive,
        playerShown = player.isShown
    )
    val textStyle = lockScreenAodTextStyle()
    if (textStyle.lockScreenStyle == RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY) {
        syncLockScreenCoverTap(
            controller = controller,
            state = state,
            api = api,
            holder = holder,
            enabled = NotificationMediaAodLyricHooker.isEnabled() && textStyle.standbyLockScreenCoverTap,
        )
        applyStandbyState(
            controller = controller,
            state = state,
            api = api,
            holder = holder,
            player = player,
            interactive = interactive,
            textStyle = textStyle,
            diagnosticKey = diagnosticKey,
        )
        return
    }
    state.manualLockScreenStandby = false
    state.pendingFullAodGraceUntilMs = 0L
    restoreLockScreenCoverTap(state)
    NotificationMediaAodLyricHooker.removeStandbyOverlay(state)
    NotificationMediaAodStandbySystemGuards.syncStandbySystemGuards()
    val lyricPackage = LyriconDataBridge.currentLyricPackageName
    val mediaPackage = api.packageName(
        NotificationMediaAodLyricHooker.resolveLiveMediaData(api, controller, state),
    )
    val activePlayerPackage = lyricPackage?.takeIf { it.isNotBlank() } ?: mediaPackage
    val content = appendNextSongPreview(
        content = currentContent(
            style = textStyle,
            playerPackageName = activePlayerPackage,
            context = player.context,
        ),
        style = textStyle,
        context = player.context,
        packageName = activePlayerPackage,
        surface = "card",
    )
    val packageMatches = lyricPackage.isNullOrBlank() ||
        mediaPackage.isNullOrBlank() || lyricPackage == mediaPackage
    val hasLyric = content.main.isNotBlank() || content.next.isNotBlank()
    val enabled = NotificationMediaAodLyricHooker.isEnabled()
    val show = AodMediaLyricPolicy.shouldShow(
        enabled = enabled,
        fullAod = state.fullAod,
        playing = state.playing,
        hasLyric = hasLyric,
        packageMatches = packageMatches,
        pauseStyle = textStyle.pauseStyle,
    )
    val decisionReason = if (show) {
        "policy_passed"
    } else {
        when {
            !enabled -> "feature_disabled"
            !state.fullAod && !interactive -> "waiting_full_aod"
            !state.aodActive && interactive -> "screen_interactive"
            !state.aodActive -> "player_hidden"
            !state.playing &&
                textStyle.pauseStyle != RootConstants.AOD_PAUSE_STYLE_KEEP_LYRICS ->
                "pause_policy"
            !hasLyric -> "no_lyrics"
            !packageMatches -> "package_mismatch"
            else -> "policy_rejected"
        }
    }
    AodEnvironmentDiagnostics.log(
        context = player.context,
        stage = "lockscreen_decision",
        modulePrefs = prefs,
        view = player,
        runtime = AodRuntimeDiagnosticState(
            surface = "lockscreen_media",
            fullAod = state.fullAod,
            playerShown = player.isShown,
            playing = state.playing,
            pauseStyle = textStyle.pauseStyle,
            pauseAllowed = state.playing ||
                textStyle.pauseStyle == RootConstants.AOD_PAUSE_STYLE_KEEP_LYRICS,
            hasContent = hasLyric,
            packageMatches = packageMatches,
            showDecision = show,
            decisionReason = decisionReason,
            overlayPresent = state.overlay != null,
            overlayShown = state.overlay?.root?.isShown,
        ),
        dedupeKey = diagnosticKey,
    )
    updatePositionPolling()

    if (!show) {
        val reason = decisionReason
        DisplayDiagnosticLogger.log(
            channel = "AOD_LOCK",
            result = "hidden",
            reason = reason,
            extra = "interactive=$interactive, playerShown=${player.isShown}, " +
                "fullAod=${state.fullAod}, aodActive=${state.aodActive}, " +
                "mediaPackage=${mediaPackage.orEmpty()}, overlay=${state.overlay != null}",
            dedupeKey = diagnosticKey,
        )
        restoreActions(state)
        state.overlay?.let { overlay ->
            AodLyricTransition.finish(overlay)
            overlay.root.visibility = View.GONE
            restorePlayerHeight(overlay, state.fullAod)
        }
        return
    }

    val actions = api.getActions(holder)
    if (state.actionVisibilities.isEmpty()) {
        actions.forEach { state.actionVisibilities[it] = it.visibility }
    }
    actions.forEach { action ->
        if (action.visibility == View.VISIBLE) action.visibility = View.INVISIBLE
    }

    val overlay = state.overlay ?: createOverlay(api, holder, actions).also {
        state.overlay = it
    }
    if (overlay == null) {
        DisplayDiagnosticLogger.log(
            channel = "AOD_LOCK",
            result = "skipped",
            reason = "overlay_unavailable",
            extra = "actions=${actions.size}",
            dedupeKey = diagnosticKey,
        )
        AodEnvironmentDiagnostics.log(
            context = player.context,
            stage = "lockscreen_overlay",
            modulePrefs = prefs,
            view = player,
            runtime = AodRuntimeDiagnosticState(
                surface = "lockscreen_media",
                fullAod = state.fullAod,
                playerShown = player.isShown,
                playing = state.playing,
                pauseStyle = textStyle.pauseStyle,
                hasContent = hasLyric,
                packageMatches = packageMatches,
                showDecision = false,
                decisionReason = "overlay_unavailable",
                overlayPresent = false,
                overlayShown = false,
            ),
            dedupeKey = diagnosticKey,
        )
        restoreActions(state)
        return
    }
    val currentLine = LyriconDataBridge.currentLyricLine
    val pendingTransition = AodLyricRowsApply.prepareTransition(
        rows = overlay,
        content = content,
        style = textStyle,
        currentLine = currentLine,
        nowInterlude = AodWordProgress.interludeRange() != null,
    )
    val contentChanged = overlay.main.text.toString() != content.main ||
        overlay.translation.text.toString() != content.translation ||
        overlay.backing.text.toString() != content.backing ||
        overlay.backingTranslation.text.toString() != content.backingTranslation ||
        overlay.overlappingMain.text.toString() != content.overlappingMain ||
        overlay.overlappingTranslation.text.toString() != content.overlappingTranslation ||
        overlay.overlappingBacking.text.toString() != content.overlappingBacking ||
        overlay.overlappingBackingTranslation.text.toString() !=
            content.overlappingBackingTranslation ||
        overlay.next.text.toString() != content.next
    val styleChanged = overlay.appliedTextStyle != textStyle
    val alignmentChanged = overlay.appliedMainAlignment != content.mainAlignment ||
        overlay.appliedBackingAlignment != content.backingAlignment ||
        overlay.appliedOverlappingAlignment != content.overlappingAlignment ||
        overlay.appliedOverlappingBackingAlignment != content.overlappingBackingAlignment ||
        overlay.appliedNextAlignment != content.nextAlignment
    if (contentChanged || styleChanged || alignmentChanged) {
        overlay.drawWakeLock.acquire(NotificationMediaAodLyricHooker.DRAW_WAKE_LOCK_TIMEOUT_MS)
    }
    overlay.main.text = content.main
    overlay.appliedLine = currentLine
    setOptionalText(overlay.translation, content.translation)
    setOptionalText(overlay.backing, content.backing)
    setOptionalText(overlay.backingTranslation, content.backingTranslation)
    setOptionalText(overlay.overlappingMain, content.overlappingMain)
    setOptionalText(overlay.overlappingTranslation, content.overlappingTranslation)
    setOptionalText(overlay.overlappingBacking, content.overlappingBacking)
    setOptionalText(
        overlay.overlappingBackingTranslation,
        content.overlappingBackingTranslation
    )
    setOptionalText(overlay.next, content.next)
    NotificationMediaAodLyricHooker.applyContentAlignment(overlay, content)
    NotificationMediaAodLyricHooker.applyLockScreenTextStyle(
        overlay = overlay,
        style = textStyle,
        mainTypefaceView = api.getTitleText(holder),
        translationTypefaceView = api.getArtistText(holder),
    )
    NotificationMediaAodLyricHooker.applyLyricRowOrder(overlay, textStyle.swapTranslation)
    NotificationMediaAodLyricHooker.updateLockScreenLineSpacing(overlay)
    applyLockScreenAodRowColors(overlay, api.getTitleText(holder).currentTextColor)
    val simplifyWords = NotificationMediaAodLyricHooker.isSimplifyTraditionalLyricsActive(
        lyricPackage?.takeIf { it.isNotBlank() } ?: mediaPackage
    )
    AodLyricRowsApply.bindWordSync(
        rows = overlay,
        content = content,
        words = AodLyricRowsApply.currentWords(
            style = textStyle,
            mainText = content.main,
            simplifyTraditional = simplifyWords,
            context = player.context,
        ),
        playing = state.playing && state.aodActive,
    )
    overlay.fullAodActive = state.fullAod
    if (overlay.root.visibility == View.GONE) {
        overlay.root.visibility = View.INVISIBLE
    }
    overlay.root.post {
        if (!overlay.lifetime.allowsUpdates || state.overlay !== overlay) return@post
        if (overlay.root.visibility == View.GONE) return@post
        if (overlay.root.visibility == View.INVISIBLE) {
            overlay.root.visibility = View.VISIBLE
            overlay.root.bringToFront()
            HookLogger.i(TAG, "锁屏 AOD 歌词已在原生控件隐藏完成后显示")
        }
        AodEnvironmentDiagnostics.log(
            context = player.context,
            stage = "lockscreen_overlay_visible",
            modulePrefs = prefs,
            view = overlay.root,
            runtime = AodRuntimeDiagnosticState(
                surface = "lockscreen_media",
                fullAod = state.fullAod,
                playerShown = player.isShown,
                playing = state.playing,
                pauseStyle = textStyle.pauseStyle,
                pauseAllowed = true,
                hasContent = hasLyric,
                packageMatches = packageMatches,
                showDecision = true,
                decisionReason = "overlay_visible",
                overlayPresent = true,
                overlayShown = overlay.root.isShown,
            ),
            dedupeKey = diagnosticKey,
        )
        updateLockScreenCardHeight(overlay)
        DisplayDiagnosticLogger.log(
            channel = "AOD_LOCK",
            result = "shown",
            reason = "overlay_visible",
            extra = "interactive=$interactive, playerShown=${player.isShown}, " +
                "fullAod=${state.fullAod}, mediaPackage=${mediaPackage.orEmpty()}, " +
                "contentChanged=$contentChanged, styleChanged=$styleChanged",
            dedupeKey = diagnosticKey,
        )
    }
    pendingTransition?.let { AodLyricTransition.begin(overlay, it, content.mainAlignment) }
    if (contentChanged || styleChanged) {
        overlay.root.invalidate()
        (overlay.root.parent as? View)?.invalidate()
        NotificationMediaAodLyricHooker.requestAodFrameRefresh(controller.javaClass.classLoader)
    }
}

internal data class StandbyAvailabilitySnapshot(
    val activePlayerPackage: String?,
    val mediaPackage: String?,
    val packageMatches: Boolean,
    val timeline: LyriconDataBridge.LyricTimelineSnapshot,
    val preparedLines: List<StandbyPreparedLine>,
    val activeIndex: Int,
    val title: String,
    val artist: String,
    val artworkIcon: android.graphics.drawable.Icon?,
    val albumDrawable: android.graphics.drawable.Drawable?,
    val hasContent: Boolean,
    val noLyricState: StandbyNoLyricState,
    val nextSongPreviewText: String,
    val playbackSnapshot: StandbyPlaybackSnapshot,
    val lyricMatchesCurrentTrack: Boolean,
    val isUntimedLyrics: Boolean,
)

internal fun NotificationMediaAodLyricHooker.resolveStandbyAvailability(
    controller: Any,
    state: ControllerState,
    api: NativeApi,
    holder: Any,
    player: ViewGroup,
    mediaData: Any?,
    textStyle: AodTextStyleConfig,
): StandbyAvailabilitySnapshot {
    val lyricPackage = LyriconDataBridge.currentLyricPackageName
    val mediaPackage = api.packageName(mediaData)
    val activePlayerPackage = lyricPackage?.takeIf { it.isNotBlank() } ?: mediaPackage
    val packageMatches = lyricPackage.isNullOrBlank() ||
        mediaPackage.isNullOrBlank() || lyricPackage == mediaPackage

    val mediaDataTitle = api.songTitle(mediaData)?.trim().takeUnless { it.isNullOrBlank() }
    val mediaDataArtist = api.artistName(mediaData)?.trim().takeUnless { it.isNullOrBlank() }
    val holderTitle = api.getTitleText(holder).text?.toString()?.trim().takeUnless { it.isNullOrBlank() }
    val holderArtist = api.getArtistText(holder).text?.toString()?.trim().takeUnless { it.isNullOrBlank() }
    val rawMediaTitle = mediaDataTitle ?: holderTitle
    val rawMediaArtist = mediaDataArtist ?: holderArtist
    val sessionMetadata = api.mediaMetadata(controller)
    val sessionPlaybackState = api.playbackState(controller)
    val sessionMediaId = sessionMetadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)
        ?.trim().takeUnless { it.isNullOrBlank() }
    val sessionAlbum = sessionMetadata?.getString(MediaMetadata.METADATA_KEY_ALBUM)
        ?.trim().takeUnless { it.isNullOrBlank() }
    val sessionDurationMs = sessionMetadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: -1L
    val sessionDisplayTitle = sessionMetadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        ?.trim().takeUnless { it.isNullOrBlank() }
    val sessionDisplaySubtitle = sessionMetadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
        ?.trim().takeUnless { it.isNullOrBlank() }
    val sessionTitle = sessionMetadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
        ?.trim().takeUnless { it.isNullOrBlank() }
        ?: sessionDisplayTitle
    val sessionArtist = sessionMetadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
        ?.trim().takeUnless { it.isNullOrBlank() }
        ?: sessionMetadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?.trim().takeUnless { it.isNullOrBlank() }
        ?: sessionDisplaySubtitle
    val sessionPackage = mediaPackage ?: activePlayerPackage
    val sanitizedTrack = if (sessionMetadata != null && !sessionPackage.isNullOrBlank()) {
        MediaSessionMetadataAdapter.processVerdict(sessionPackage, sessionMetadata, sessionPlaybackState)
    } else {
        null
    }
    val recoveredTitle = sanitizedTrack
        ?.takeIf { it.status == SanitizedTrack.Status.RECOVERED }
        ?.title?.trim().takeUnless { it.isNullOrBlank() }
    val recoveredArtist = sanitizedTrack
        ?.takeIf { it.status == SanitizedTrack.Status.RECOVERED }
        ?.artist?.trim().takeUnless { it.isNullOrBlank() }
    val sessionPolluted = sanitizedTrack?.isPolluted == true
    val effectiveMediaTitle = recoveredTitle
        ?: if (!sessionPolluted) sessionTitle ?: holderTitle ?: mediaDataTitle else rawMediaTitle
    val effectiveMediaArtist = recoveredArtist
        ?: if (!sessionPolluted) sessionArtist ?: holderArtist ?: mediaDataArtist else rawMediaArtist
    val lyricSong = LyriconDataBridge.currentSong
    val lyricMatchesCurrentTrack = if (lyricSong == null) {
        true
    } else {
        StandbyNoLyricPolicy.doesLyricMatchMediaTrack(
            mediaTitle = effectiveMediaTitle,
            mediaArtist = effectiveMediaArtist,
            lyricTitle = lyricSong.name,
            lyricArtist = lyricSong.artist,
            mediaId = sessionMediaId,
            lyricSongId = lyricSong.id,
            mediaAlbum = sessionAlbum,
            sessionPolluted = sessionPolluted,
            mediaDurationMs = sessionDurationMs,
            lyricDurationMs = lyricSong.duration,
        )
    }

    // 无论「进度条」小组件是否开启，均读取当前曲目真实播放快照，避免无词新歌开头误用上一首滞后位置。
    // 复用同轮已读取的 playbackState / duration，避免重复跨进程 Binder 调用。
    val playbackSnapshot = api.playbackSnapshot(
        controller = controller,
        fallbackDurationMs = if (lyricMatchesCurrentTrack) (lyricSong?.duration ?: -1L) else -1L,
        prefetchedPlaybackState = sessionPlaybackState,
        prefetchedMetadataDurationMs = sessionDurationMs,
        usePrefetched = true,
    )

    val timeline = LyriconDataBridge.timelineSnapshot()
    val actualLyrics = if (lyricMatchesCurrentTrack) currentActualLyrics() else emptyList()
    val pureMusicKeywords = prefs?.let(PureMusicKeywords::of).orEmpty()
    val pureMusicKeywordMatch = if (lyricMatchesCurrentTrack) {
        StandbyNoLyricPolicy.matchesPureMusicKeywords(
            candidateLineTexts = LyriconDataBridge.pureMusicCandidateTextsSnapshot().orEmpty(),
            normalizedKeywords = pureMusicKeywords,
        )
    } else {
        false
    }
    val lyricSongName = lyricSong?.name?.trim().takeUnless { it.isNullOrBlank() }
    val lyricSongArtist = lyricSong?.artist?.trim().takeUnless { it.isNullOrBlank() }
    val lyricSongId = lyricSong?.id?.trim().takeUnless { it.isNullOrBlank() }
    val mediaIdMatches = !sessionMediaId.isNullOrBlank() &&
        !lyricSongId.isNullOrBlank() &&
        sessionMediaId == lyricSongId
    val hasCarLyricsPollution = sessionPackage != OfficialProviderCatalog.APPLE_MUSIC_PACKAGE_NAME &&
        lyricMatchesCurrentTrack &&
        lyricSong != null && (
            sessionPolluted ||
                MediaSessionMetadataSanitizer.combinedExplains(rawMediaArtist, lyricSongName, lyricSongArtist) ||
                MediaSessionMetadataSanitizer.combinedExplains(sessionArtist, lyricSongName, lyricSongArtist) ||
                (!sessionAlbum.isNullOrBlank() && (
                    MediaSessionMetadataSanitizer.combinedExplains(rawMediaArtist, sessionAlbum, lyricSongArtist) ||
                        MediaSessionMetadataSanitizer.combinedExplains(sessionArtist, sessionAlbum, lyricSongArtist)
                    )) ||
                (mediaIdMatches && (
                    (!rawMediaTitle.isNullOrBlank() && rawMediaTitle != lyricSongName) ||
                        (!sessionTitle.isNullOrBlank() && sessionTitle != lyricSongName)
                    ))
            )
    val title = if (hasCarLyricsPollution) {
        recoveredTitle ?: lyricSongName ?: sessionDisplayTitle ?: effectiveMediaTitle.orEmpty()
    } else if (!sessionPolluted) {
        sessionTitle ?: holderTitle ?: mediaDataTitle ?: lyricSongName.orEmpty()
    } else {
        effectiveMediaTitle ?: lyricSongName.orEmpty()
    }
    val artist = if (hasCarLyricsPollution) {
        recoveredArtist ?: lyricSongArtist ?: sessionDisplaySubtitle ?: effectiveMediaArtist.orEmpty()
    } else if (!sessionPolluted) {
        sessionArtist ?: holderArtist ?: mediaDataArtist ?: lyricSongArtist.orEmpty()
    } else {
        effectiveMediaArtist ?: lyricSongArtist.orEmpty()
    }
    val hasTextModeLyric = lyricMatchesCurrentTrack &&
        timeline.isTextMode &&
        timeline.lines.isNotEmpty()
    val noLyricBody = lyricMatchesCurrentTrack &&
        actualLyrics.isEmpty() &&
        !hasTextModeLyric
    val pendingTrackKey = StandbyNoLyricPolicy.buildSuppressionKey(
        songVersion = timeline.songVersion,
        packageName = mediaPackage ?: activePlayerPackage,
        title = title,
        artist = artist,
    )
    val hasPendingThirdPartyProbe = LyricsAvailability.hasPendingThirdPartyProbes()
    var noLyricWaitMs = 0L
    if (noLyricBody) {
        val now = NotificationMediaAodLyricHooker.monotonicUptimeMs()
        if (state.noLyricPendingTrackKey != pendingTrackKey) {
            NotificationMediaAodLyricHooker.cancelNoLyricPendingTimeout(state)
            state.noLyricPendingTrackKey = pendingTrackKey
            state.noLyricPendingSinceUptimeMs = now
            state.noLyricPendingConfirmed = false
        } else if (hasPendingThirdPartyProbe) {
            // 同曲重新发起三方搜词：撤销确认态并重新建立安全等待基准。
            NotificationMediaAodLyricHooker.cancelNoLyricPendingTimeout(state)
            state.noLyricPendingConfirmed = false
            state.noLyricPendingSinceUptimeMs = now
        }
        noLyricWaitMs = (now - state.noLyricPendingSinceUptimeMs).coerceAtLeast(0L)
    } else {
        NotificationMediaAodLyricHooker.cancelNoLyricPendingTimeout(state)
        state.noLyricPendingTrackKey = null
        state.noLyricPendingSinceUptimeMs = 0L
        state.noLyricPendingConfirmed = false
    }
    val untimedMarkerWithoutBody = lyricMatchesCurrentTrack &&
        lyricSong?.metadata
            ?.getString(LyricMetadataKeys.APPLE_NATIVE_LYRICS_UNTIMED)
            ?.toBoolean() == true &&
        lyricSong.lyrics.orEmpty().none { line ->
            com.juren233.hyperlyricsenhanced.lyric.view.UntimedLyricPolicy.isRealLyricLine(line)
        }
    val noLyricState = StandbyNoLyricPolicy.evaluateNoLyricState(
        isTextMode = hasTextModeLyric,
        hasActualLyrics = actualLyrics.isNotEmpty(),
        pureMusicKeywordMatch = pureMusicKeywordMatch,
        finalUnavailable = lyricMatchesCurrentTrack && LyricsAvailability.finalUnavailable,
        untimedMarkerWithoutBody = untimedMarkerWithoutBody,
        hasPendingThirdPartyProbe = hasPendingThirdPartyProbe,
        noLyricWaitMs = noLyricWaitMs,
    )
    if (noLyricBody && noLyricState == StandbyNoLyricState.CONFIRMED_NO_LYRICS) {
        state.noLyricPendingConfirmed = true
        NotificationMediaAodLyricHooker.cancelNoLyricPendingTimeout(state)
    } else if (noLyricBody &&
        noLyricState == StandbyNoLyricState.LOADING_OR_PENDING &&
        !hasPendingThirdPartyProbe
    ) {
        val remainingMs = (StandbyNoLyricPolicy.NO_LYRIC_SAFE_WAIT_MS - noLyricWaitMs)
            .coerceAtLeast(1L)
        NotificationMediaAodLyricHooker.scheduleNoLyricPendingTimeout(
            controller = controller,
            state = state,
            delayMs = remainingMs,
        )
    } else {
        NotificationMediaAodLyricHooker.cancelNoLyricPendingTimeout(state)
    }
    val isUntimedLyrics = lyricMatchesCurrentTrack &&
        timeline.isUntimed &&
        !pureMusicKeywordMatch &&
        noLyricState == StandbyNoLyricState.HAS_LYRICS
    val suppressAllLyrics = !lyricMatchesCurrentTrack ||
        noLyricState == StandbyNoLyricState.CONFIRMED_NO_LYRICS ||
        (!hasTextModeLyric && actualLyrics.isEmpty())
    val (preparedLines, activeIndex) = buildStandbyPreparedLines(
        timeline = timeline,
        style = textStyle,
        playerPackageName = activePlayerPackage,
        context = player.context,
        ignoreLegacyPureMusicHide = true,
        suppressAllLyricsOverride = suppressAllLyrics,
        lyricMatchesCurrentTrack = lyricMatchesCurrentTrack,
        currentTrackPositionMs = playbackSnapshot.takeIf { it.hasPlaybackState }?.estimatedPositionMs(),
        currentTrackDurationMs = playbackSnapshot.durationMs,
    )
    val nextSongPreviewText = if (lyricMatchesCurrentTrack) {
        preparedLines.firstOrNull { it.isNextSongPreview }?.content?.next.orEmpty()
    } else {
        ""
    }
    val artworkIcon = api.artworkIcon(mediaData)
    val albumDrawable = api.getAlbumImageView(holder)?.drawable
        ?: (api.getAlbumView(holder) as? ImageView)?.drawable
    val hasContent = preparedLines.isNotEmpty() ||
        title.isNotBlank() ||
        artworkIcon != null ||
        albumDrawable != null
    return StandbyAvailabilitySnapshot(
        activePlayerPackage = activePlayerPackage,
        mediaPackage = mediaPackage,
        packageMatches = packageMatches,
        timeline = timeline,
        preparedLines = preparedLines,
        activeIndex = activeIndex,
        title = title,
        artist = artist,
        artworkIcon = artworkIcon,
        albumDrawable = albumDrawable,
        hasContent = hasContent,
        noLyricState = noLyricState,
        nextSongPreviewText = nextSongPreviewText,
        playbackSnapshot = playbackSnapshot,
        lyricMatchesCurrentTrack = lyricMatchesCurrentTrack,
        isUntimedLyrics = isUntimedLyrics,
    )
}

internal fun restoreLockScreenCoverTap(state: ControllerState) {
    val view = state.coverTapHookedViewRef?.get()
    val originalClickable = state.coverTapOriginalClickable
    state.coverTapHookedViewRef = null
    state.coverTapOriginalClickable = null
    if (view != null) {
        view.setOnClickListener(null)
        if (originalClickable != null) {
            view.isClickable = originalClickable
        }
    }
}

private fun NotificationMediaAodLyricHooker.syncLockScreenCoverTap(
    controller: Any,
    state: ControllerState,
    api: NativeApi,
    holder: Any,
    enabled: Boolean,
) {
    if (!enabled) {
        restoreLockScreenCoverTap(state)
        return
    }
    val targetView = resolveNativeAlbumView(api, holder)
    if (targetView == null) {
        restoreLockScreenCoverTap(state)
        return
    }
    val previousView = state.coverTapHookedViewRef?.get()
    if (previousView !== targetView) {
        restoreLockScreenCoverTap(state)
        state.coverTapOriginalClickable = targetView.isClickable
        state.coverTapHookedViewRef = WeakReference(targetView)
    }
    targetView.isClickable = true
    val controllerRef = WeakReference(controller)
    val stateRef = WeakReference(state)
    targetView.setOnClickListener {
        val currentController = controllerRef.get() ?: return@setOnClickListener
        val currentState = stateRef.get() ?: return@setOnClickListener
        handleLockScreenCoverTap(currentController, currentState)
    }
}

internal fun NotificationMediaAodLyricHooker.handleLockScreenCoverTap(
    controller: Any,
    state: ControllerState,
) {
    val api = resolveApi(controller.javaClass.classLoader) ?: return
    val holder = state.holder ?: api.getHolder(controller) ?: return
    val player = runCatching { api.getPlayer(holder) }.getOrNull() ?: return
    val textStyle = lockScreenAodTextStyle()
    val context = player.context
    val keyguardLocked = context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
    val interactive = context.getSystemService(PowerManager::class.java)?.isInteractive == true
    val mediaData = resolveLiveMediaData(api, controller, state)
    val availability = resolveStandbyAvailability(
        controller = controller,
        state = state,
        api = api,
        holder = holder,
        player = player,
        mediaData = mediaData,
        textStyle = textStyle,
    )
    val canEnter = NotificationMediaAodLyricHooker.isEnabled() &&
        textStyle.lockScreenStyle == RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY &&
        textStyle.standbyLockScreenCoverTap &&
        keyguardLocked &&
        !NotificationMediaAodLyricHooker.isKeyguardGoingAwayForStandby() &&
        interactive &&
        !state.fullAod &&
        player.isShown &&
        availability.hasContent &&
        availability.packageMatches
    if (!canEnter) {
        player.callOnClick()
        return
    }
    state.enteringFromDesktop = false
    state.pendingFullAodGraceUntilMs = 0L
    state.manualLockScreenStandby = true
    safeApply(controller, state)
    updatePositionPolling()
}

@SuppressLint("UseKtx")
internal fun NotificationMediaAodLyricHooker.applyStandbyState(
    controller: Any,
    state: ControllerState,
    api: NativeApi,
    holder: Any,
    player: ViewGroup,
    interactive: Boolean,
    textStyle: AodTextStyleConfig,
    diagnosticKey: String,
) {
    restoreActions(state)
    NotificationMediaAodLyricHooker.removeLockScreenCardOverlay(state)

    val mediaData = resolveLiveMediaData(api, controller, state)
    val availability = resolveStandbyAvailability(
        controller = controller,
        state = state,
        api = api,
        holder = holder,
        player = player,
        mediaData = mediaData,
        textStyle = textStyle,
    )
    val activePlayerPackage = availability.activePlayerPackage
    val mediaPackage = availability.mediaPackage
    val packageMatches = availability.packageMatches
    val timeline = availability.timeline
    val preparedLines = availability.preparedLines
    val activeIndex = availability.activeIndex
    val title = availability.title
    val artist = availability.artist
    val artworkIcon = availability.artworkIcon
    val albumDrawable = availability.albumDrawable
    val hasContent = availability.hasContent
    val noLyricState = availability.noLyricState
    val noLyricStyle = StandbyNoLyricPolicy.sanitizeStyle(textStyle.standbyNoLyricStyle)
    val suppressionKey = StandbyNoLyricPolicy.buildSuppressionKey(
        songVersion = timeline.songVersion,
        packageName = mediaPackage ?: activePlayerPackage,
        title = title,
        artist = artist,
    )
    if (noLyricStyle != RootConstants.STANDBY_NO_LYRIC_STYLE_EXIT ||
        noLyricState == StandbyNoLyricState.HAS_LYRICS ||
        (state.noLyricExitSuppressionKey != null && state.noLyricExitSuppressionKey != suppressionKey)
    ) {
        state.noLyricExitSuppressionKey = null
    }
    val exitForConfirmedNoLyrics = noLyricStyle == RootConstants.STANDBY_NO_LYRIC_STYLE_EXIT && (
        noLyricState == StandbyNoLyricState.CONFIRMED_NO_LYRICS ||
            (noLyricState == StandbyNoLyricState.LOADING_OR_PENDING &&
                state.noLyricExitSuppressionKey == suppressionKey)
        )
    if (exitForConfirmedNoLyrics) {
        state.noLyricExitSuppressionKey = suppressionKey
    }
    val keyguardLocked = player.context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked
    val keyguardGoingAway = NotificationMediaAodLyricHooker.isKeyguardGoingAwayForStandby()
    val enabled = NotificationMediaAodLyricHooker.isEnabled()
    if (!enabled ||
        keyguardLocked == false ||
        keyguardGoingAway
    ) {
        state.manualLockScreenStandby = false
        NotificationMediaAodLyricHooker.clearChargingWakeState(state)
    } else if (!textStyle.standbyLockScreenCoverTap) {
        state.manualLockScreenStandby = false
    }
    var show = !exitForConfirmedNoLyrics && AodMediaLyricPolicy.shouldShowStandby(
        enabled = enabled,
        fullAod = state.fullAod,
        playing = state.playing,
        hasContent = hasContent,
        packageMatches = packageMatches,
        pauseStyle = textStyle.pauseStyle,
        interactive = interactive,
        manualLockScreenStandby = state.manualLockScreenStandby,
        keyguardLocked = keyguardLocked,
        chargingWakeStandby = state.chargingWakeStandby,
    )
    if (!show &&
        !exitForConfirmedNoLyrics &&
        hasContent &&
        packageMatches &&
        (state.playing || textStyle.pauseStyle == RootConstants.AOD_PAUSE_STYLE_KEEP_LYRICS)
    ) {
        if (NotificationMediaAodLyricHooker.tryPromoteToChargingWakeStandby(controller, state, player.context)) {
            show = AodMediaLyricPolicy.shouldShowStandby(
                enabled = enabled,
                fullAod = state.fullAod,
                playing = state.playing,
                hasContent = hasContent,
                packageMatches = packageMatches,
                pauseStyle = textStyle.pauseStyle,
                interactive = interactive,
                manualLockScreenStandby = state.manualLockScreenStandby,
                keyguardLocked = keyguardLocked,
                chargingWakeStandby = state.chargingWakeStandby,
            )
        }
    }

    val decisionReason = if (show) {
        when {
            state.chargingWakeStandby -> "standby_charging_wake_policy_passed"
            state.manualLockScreenStandby -> "standby_manual_policy_passed"
            else -> "standby_policy_passed"
        }
    } else {
        when {
            exitForConfirmedNoLyrics -> "no_lyric_exit_standby"
            !enabled -> "feature_disabled"
            interactive -> "screen_interactive"
            !state.fullAod -> "waiting_full_aod"
            !state.playing &&
                textStyle.pauseStyle != RootConstants.AOD_PAUSE_STYLE_KEEP_LYRICS ->
                "pause_policy"
            !hasContent -> "no_content"
            !packageMatches -> "package_mismatch"
            else -> "policy_rejected"
        }
    }

    AodEnvironmentDiagnostics.log(
        context = player.context,
        stage = "lockscreen_standby_decision",
        modulePrefs = prefs,
        view = player,
        runtime = AodRuntimeDiagnosticState(
            surface = "lockscreen_standby",
            fullAod = state.fullAod,
            playerShown = player.isShown,
            playing = state.playing,
            pauseStyle = textStyle.pauseStyle,
            pauseAllowed = state.playing ||
                textStyle.pauseStyle == RootConstants.AOD_PAUSE_STYLE_KEEP_LYRICS,
            hasContent = hasContent,
            packageMatches = packageMatches,
            showDecision = show,
            decisionReason = decisionReason,
            overlayPresent = state.standbyOverlay != null,
            overlayShown = state.standbyOverlay?.root?.isShown,
        ),
        dedupeKey = diagnosticKey,
    )
    updatePositionPolling()

    if (!show) {
        val nowUptimeMs = NotificationMediaAodLyricHooker.monotonicUptimeMs()
        val graceActive = !exitForConfirmedNoLyrics &&
            state.standbyOverlay != null &&
            state.standbyOverlay?.isExiting != true &&
            state.pendingFullAodGraceUntilMs > 0L &&
            nowUptimeMs < state.pendingFullAodGraceUntilMs &&
            enabled &&
            hasContent &&
            packageMatches &&
            keyguardLocked != false &&
            !keyguardGoingAway &&
            (state.playing || textStyle.pauseStyle == RootConstants.AOD_PAUSE_STYLE_KEEP_LYRICS)
        if (graceActive) {
            state.standbyOverlay?.setHdrDisplayStateAllowed(false)
            state.standbyOverlay?.setManualLockScreenMode(
                touchExitEnabled = false,
                preventScreenOffEnabled = false,
                exitMode = textStyle.standbyManualExitMode,
                onManualExitRequested = null,
            )
            NotificationMediaAodStandbySystemGuards.syncStandbySystemGuards()
            return
        }
        state.manualLockScreenStandby = false
        NotificationMediaAodLyricHooker.clearChargingWakeState(state)
        state.pendingFullAodGraceUntilMs = 0L
        state.standbyOverlay?.setHdrDisplayStateAllowed(false)
        state.standbyOverlay?.setManualLockScreenMode(
            touchExitEnabled = false,
            preventScreenOffEnabled = false,
            exitMode = textStyle.standbyManualExitMode,
            onManualExitRequested = null,
        )
        val animateExit = shouldAnimateStandbyExit(player.context) &&
            (interactive || state.fullAod)
        val exitRoot = if (animateExit) {
            (player.rootView as? ViewGroup)?.takeIf { it !== player }
        } else {
            null
        }
        val exitAnchor = exitRoot?.let { rootContainer ->
            captureStandbyTransitionAnchor(
                rootContainer = rootContainer,
                api = api,
                holder = holder,
                player = player,
                fromDesktop = false,
            )
        }
        NotificationMediaAodLyricHooker.dismissStandbyOverlay(
            state = state,
            animate = animateExit,
            anchor = exitAnchor,
            nativeAlbumView = if (animateExit) resolveNativeAlbumView(api, holder) else null,
            liveAnchorProvider = exitRoot?.let { createStandbyLiveAnchorProvider(it, api, holder, player) },
        )
        NotificationMediaAodStandbySystemGuards.syncStandbySystemGuards()
        DisplayDiagnosticLogger.log(
            channel = "AOD_LOCK",
            result = "hidden",
            reason = decisionReason,
            extra = "style=standby, interactive=$interactive, fullAod=${state.fullAod}, mediaPackage=${mediaPackage.orEmpty()}",
            dedupeKey = diagnosticKey,
        )
        return
    }
    if (!state.manualLockScreenStandby && state.fullAod && !interactive) {
        state.pendingFullAodGraceUntilMs = 0L
    }

    val rootContainer = (player.rootView as? ViewGroup)?.takeIf { it !== player }
    if (rootContainer == null) {
        state.manualLockScreenStandby = false
        NotificationMediaAodLyricHooker.clearChargingWakeState(state)
        state.pendingFullAodGraceUntilMs = 0L
        NotificationMediaAodLyricHooker.removeStandbyOverlay(state)
        NotificationMediaAodStandbySystemGuards.syncStandbySystemGuards()
        DisplayDiagnosticLogger.log(
            channel = "AOD_LOCK",
            result = "skipped",
            reason = "standby_root_unavailable",
            extra = "player=${player.javaClass.name}",
            dedupeKey = diagnosticKey,
        )
        return
    }

    NotificationMediaAodLyricHooker.releaseOtherStandbyOverlaysForHost(state, rootContainer)

    val existing = state.standbyOverlay
    if (existing != null && existing.hostContainer !== rootContainer) {
        NotificationMediaAodLyricHooker.removeStandbyOverlay(state)
    }
    val reusedStandby = state.standbyOverlay
    val nativeAlbumView = resolveNativeAlbumView(api, holder)
    val liveAnchorProvider = createStandbyLiveAnchorProvider(rootContainer, api, holder, player)
    val needsEnterAnchor = reusedStandby == null || reusedStandby.isExiting
    val enterAnchor = if (needsEnterAnchor) {
        captureStandbyTransitionAnchor(
            rootContainer = rootContainer,
            api = api,
            holder = holder,
            player = player,
            fromDesktop = state.enteringFromDesktop,
        )
    } else {
        null
    }
    val standby = reusedStandby ?: createStandbyOverlay(rootContainer, player.context).also {
        state.standbyOverlay = it
    }
    val standbyActive = state.aodActive || state.manualLockScreenStandby || state.chargingWakeStandby
    val manualInteractive = state.manualLockScreenStandby && interactive && !state.fullAod
    val displayState = rootContainer.display?.state ?: player.display?.state
    val hdrDisplayAllowed = isStandbyHdrDisplayStateAllowed(
        manualLockScreenStandby = state.manualLockScreenStandby,
        interactive = interactive,
        fullAod = state.fullAod,
        aodActive = state.aodActive,
        chargingWakeStandby = state.chargingWakeStandby,
        keyguardLocked = keyguardLocked,
        keyguardGoingAway = keyguardGoingAway,
        displayState = displayState,
    )
    val frameRefresh = {
        if (!interactive || state.fullAod) {
            requestAodFrameRefresh(controller.javaClass.classLoader)
        }
    }
    val simplifyTraditional = NotificationMediaAodLyricHooker.isSimplifyTraditionalLyricsActive(
        activePlayerPackage
    )
    val removeCjkSpaces = prefs?.let {
        IslandRuntimePreferenceReader.getBoolean(
            it,
            RootConstants.KEY_HOOK_REMOVE_CJK_LYRIC_SPACES,
            RootConstants.DEFAULT_HOOK_REMOVE_CJK_LYRIC_SPACES,
        )
    } == true

    // 退场中途反向接续时必须先解除 isExiting，bind 才能写入新状态；
    // 首次新建则先 bind（同步就绪封面与流光），再启动从锁屏卡片变形展开的入场动画。
    if (reusedStandby != null && reusedStandby.isExiting) {
        reusedStandby.cancelExitAndAnimateEnter(
            anchor = enterAnchor,
            nativeAlbumView = nativeAlbumView,
            liveAnchorProvider = liveAnchorProvider,
            fromDesktop = state.enteringFromDesktop,
            requestFrameRefresh = frameRefresh,
        )
    } else if (reusedStandby != null) {
        reusedStandby.updateLiveAnchorContext(
            nativeAlbumView = nativeAlbumView,
            liveAnchorProvider = liveAnchorProvider,
        )
    }
    // 放在 cancelExitAndAnimateEnter 解除 isExiting 之后、setManualLockScreenMode 与 bind 之前，
    // 避免退场反向接续时正向准入被陈旧 isExiting 拒绝。
    standby.setHdrDisplayStateAllowed(hdrDisplayAllowed)
    val controllerRef = WeakReference(controller)
    val stateRef = WeakReference(state)
    standby.setManualLockScreenMode(
        touchExitEnabled = manualInteractive,
        preventScreenOffEnabled = manualInteractive && textStyle.standbyPreventScreenOff,
        exitMode = textStyle.standbyManualExitMode,
        onManualExitRequested = {
            val currentController = controllerRef.get() ?: return@setManualLockScreenMode
            val currentState = stateRef.get() ?: return@setManualLockScreenMode
            NotificationMediaAodLyricHooker.exitManualLockScreenStandby(currentController, currentState)
        },
        onSeekRequested = { posMs ->
            val currentController = controllerRef.get() ?: return@setManualLockScreenMode
            api.seekTo(currentController, posMs)
        },
        onSkipToNextRequested = {
            val currentController = controllerRef.get() ?: return@setManualLockScreenMode
            api.skipToNext(currentController)
        },
        onSkipToPreviousRequested = {
            val currentController = controllerRef.get() ?: return@setManualLockScreenMode
            api.skipToPrevious(currentController)
        },
        onTogglePlayPauseRequested = {
            val currentController = controllerRef.get() ?: return@setManualLockScreenMode
            api.togglePlayPause(currentController)
        },
    )
    val useMinimalMode = noLyricStyle == RootConstants.STANDBY_NO_LYRIC_STYLE_MINIMAL &&
        noLyricState == StandbyNoLyricState.CONFIRMED_NO_LYRICS
    val playbackSnapshot = if (useMinimalMode) {
        availability.playbackSnapshot
    } else {
        StandbyPlaybackSnapshot()
    }
    NotificationMediaAodStandbySystemGuards.syncStandbySystemGuards()
    standby.bind(
        title = title,
        artist = artist,
        packageName = mediaPackage ?: activePlayerPackage,
        artworkIcon = artworkIcon,
        fallbackAlbumDrawable = albumDrawable,
        timeline = timeline,
        preparedLines = preparedLines,
        activeIndex = activeIndex,
        style = textStyle,
        simplifyTraditional = simplifyTraditional,
        removeCjkSpaces = removeCjkSpaces,
        playing = state.playing,
        aodActive = standbyActive,
        mainTypeface = api.getTitleText(holder).typeface,
        secondaryTypeface = api.getArtistText(holder).typeface,
        minimalMode = useMinimalMode,
        playbackSnapshot = playbackSnapshot,
        nextSongPreviewText = availability.nextSongPreviewText,
        explicitNextSongPreview = true,
        prefsOverride = prefs,
        isUntimedLyrics = availability.isUntimedLyrics,
    )
    if (reusedStandby == null && standbyActive) {
        standby.animateEnter(
            anchor = enterAnchor,
            nativeAlbumView = nativeAlbumView,
            liveAnchorProvider = liveAnchorProvider,
            fromDesktop = state.enteringFromDesktop,
            requestFrameRefresh = frameRefresh,
        )
    }
    standby.root.bringToFront()
    val debugAnchorExtra = if (BuildConfig.DEBUG) {
        val anchorSnapshot = enterAnchor ?: standby.transitionAnchorSnapshot
        ", ${formatStandbyAnchorDebug(anchorSnapshot)}"
    } else {
        ""
    }
    DisplayDiagnosticLogger.log(
        channel = "AOD_LOCK",
        result = "shown",
        reason = "standby_visible",
        extra = "interactive=$interactive, fullAod=${state.fullAod}, manual=${state.manualLockScreenStandby}, fromDesktop=${state.enteringFromDesktop}, anchored=${enterAnchor != null}, lines=${preparedLines.size}, activeIndex=$activeIndex$debugAnchorExtra",
        dedupeKey = diagnosticKey,
    )
    if (!interactive || state.fullAod) {
        NotificationMediaAodLyricHooker.requestAodFrameRefresh(controller.javaClass.classLoader)
    }
}

internal fun resolveNativeAlbumView(api: NativeApi, holder: Any): View? =
    api.getAlbumView(holder) ?: api.getAlbumImageView(holder)

internal fun createStandbyLiveAnchorProvider(
    rootContainer: ViewGroup,
    api: NativeApi,
    holder: Any,
    player: ViewGroup,
): () -> StandbyTransitionAnchor? {
    val rootRef = WeakReference(rootContainer)
    val holderRef = WeakReference(holder)
    val playerRef = WeakReference(player)
    return {
        val currentRoot = rootRef.get()
        val currentHolder = holderRef.get()
        val currentPlayer = playerRef.get()
        if (currentRoot != null && currentHolder != null && currentPlayer != null &&
            currentRoot.isAttachedToWindow && currentPlayer.isAttachedToWindow
        ) {
            captureStandbyTransitionAnchor(
                rootContainer = currentRoot,
                api = api,
                holder = currentHolder,
                player = currentPlayer,
                fromDesktop = false,
            )
        } else {
            null
        }
    }
}

internal fun captureStandbyTransitionAnchor(
    rootContainer: ViewGroup,
    api: NativeApi,
    holder: Any,
    player: ViewGroup,
    fromDesktop: Boolean,
): StandbyTransitionAnchor? {
    if (fromDesktop) return null
    val cardView = api.getMediaBackground(holder)?.takeIf { it.isShown && it.width > 0 && it.height > 0 }
        ?: player.takeIf { it.isShown && it.width > 0 && it.height > 0 }
        ?: return null
    val cardRect = viewRectInContainer(cardView, rootContainer) ?: return null
    if (cardRect.right <= 0f || cardRect.bottom <= 0f ||
        cardRect.left >= rootContainer.width || cardRect.top >= rootContainer.height
    ) {
        return null
    }
    val albumCandidates = listOfNotNull(
        api.getAlbumImageView(holder),
        api.getAlbumView(holder),
    ).distinct()
    var capturedAlbumView: View? = null
    var albumRect: StandbyRect? = null
    for (candidate in albumCandidates) {
        if (!candidate.isShown || candidate.width <= 0 || candidate.height <= 0) continue
        val rect = viewRectInContainer(candidate, rootContainer)?.takeIf { it.isValid }
        if (rect != null) {
            capturedAlbumView = candidate
            albumRect = rect
            break
        }
    }
    val cornerRadiusPx = resolveStandbyCardCornerRadiusPx(player.context)
    val albumCornerRadiusPx = resolveLiveAlbumCornerRadiusPx(
        albumView = api.getAlbumView(holder),
        albumImageView = api.getAlbumImageView(holder),
        albumRect = albumRect,
        context = player.context,
    )
    return StandbyTransitionAnchor(
        cardRect = cardRect,
        albumRect = albumRect,
        cardCornerRadiusPx = cornerRadiusPx,
        albumCornerRadiusPx = albumCornerRadiusPx,
        albumScaleX = capturedAlbumView?.scaleX,
        albumRotationY = capturedAlbumView?.rotationY,
    )
}

internal fun viewRectInContainer(view: View, container: ViewGroup): StandbyRect? {
    if (view.width <= 0 || view.height <= 0 || container.width <= 0 || container.height <= 0) return null
    val w = view.width.toFloat()
    val h = view.height.toFloat()
    val pts = floatArrayOf(0f, 0f, w, 0f, 0f, h, w, h)
    var current: View? = view
    var isDescendant = false
    var hasNonZeroScaleChain = true
    var has3dRotation = false
    while (current != null) {
        if (current === container) {
            isDescendant = true
            break
        }
        if (abs(current.scaleX) <= 0.001f || abs(current.scaleY) <= 0.001f) {
            hasNonZeroScaleChain = false
        }
        if (abs(current.rotationX) > 0.01f || abs(current.rotationY) > 0.01f) {
            has3dRotation = true
        }
        val matrix = current.matrix
        if (!matrix.isIdentity) {
            matrix.mapPoints(pts)
        }
        val parent = current.parent as? View
        val offsetX = (current.left - (parent?.scrollX ?: 0)).toFloat()
        val offsetY = (current.top - (parent?.scrollY ?: 0)).toFloat()
        for (i in pts.indices step 2) {
            pts[i] += offsetX
            pts[i + 1] += offsetY
        }
        current = parent
    }
    if (!isDescendant) return null
    boundsRectFromPoints(pts)?.takeIf { it.isValid }?.let { return it }

    // 切歌 FlipAnimation 侧立瞬间（rotationY/rotationX 约 90°/270°）投影宽或高可能短暂 < 1px：
    // 若父链缩放均非零，退回忽略 3D 旋转、按 |scaleX|/|scaleY| + 2D rotation + translation 计算外包矩形。
    if (!hasNonZeroScaleChain || !has3dRotation) return null
    val fallbackMatrix = Matrix()
    val fallbackPts = floatArrayOf(0f, 0f, w, 0f, 0f, h, w, h)
    var node: View? = view
    while (node != null && node !== container) {
        val sx = abs(node.scaleX)
        val sy = abs(node.scaleY)
        val rot = node.rotation
        val tx = node.translationX
        val ty = node.translationY
        if (sx != 1f || sy != 1f || rot != 0f || tx != 0f || ty != 0f) {
            val pivotX = node.pivotX
            val pivotY = node.pivotY
            fallbackMatrix.reset()
            fallbackMatrix.postTranslate(-pivotX, -pivotY)
            fallbackMatrix.postScale(sx, sy)
            if (rot != 0f) fallbackMatrix.postRotate(rot)
            fallbackMatrix.postTranslate(pivotX + tx, pivotY + ty)
            fallbackMatrix.mapPoints(fallbackPts)
        }
        val parent = node.parent as? View
        val offsetX = (node.left - (parent?.scrollX ?: 0)).toFloat()
        val offsetY = (node.top - (parent?.scrollY ?: 0)).toFloat()
        for (i in fallbackPts.indices step 2) {
            fallbackPts[i] += offsetX
            fallbackPts[i + 1] += offsetY
        }
        node = parent
    }
    return boundsRectFromPoints(fallbackPts)?.takeIf { it.isValid }
}

private fun boundsRectFromPoints(pts: FloatArray): StandbyRect? {
    var minX = pts[0]
    var maxX = pts[0]
    var minY = pts[1]
    var maxY = pts[1]
    for (i in 2 until pts.size step 2) {
        val x = pts[i]
        val y = pts[i + 1]
        if (!x.isFinite() || !y.isFinite()) return null
        if (x < minX) minX = x
        if (x > maxX) maxX = x
        if (y < minY) minY = y
        if (y > maxY) maxY = y
    }
    return StandbyRect(minX, minY, maxX, maxY)
}

@SuppressLint("DiscouragedApi")
private fun resolveSystemUiDimenPx(
    context: Context,
    names: Array<String>,
    fallbackDp: Float,
): Float {
    val resources = context.resources
    for (name in names) {
        val id = runCatching {
            resources.getIdentifier(name, "dimen", context.packageName)
                .takeIf { it > 0 }
                ?: resources.getIdentifier(name, "dimen", "com.android.systemui")
        }.getOrDefault(0)
        if (id > 0) {
            val dimen = runCatching { resources.getDimension(id) }.getOrDefault(0f)
            if (dimen > 0f) return dimen
        }
    }
    return fallbackDp * resources.displayMetrics.density
}

private fun resolveStandbyCardCornerRadiusPx(context: Context): Float =
    resolveSystemUiDimenPx(
        context = context,
        names = arrayOf("notification_item_bg_radius"),
        fallbackDp = StandbyAodPolicy.DEFAULT_CARD_CORNER_RADIUS_DP,
    )

internal fun resolveLiveAlbumCornerRadiusPx(
    albumView: View?,
    albumImageView: ImageView?,
    albumRect: StandbyRect?,
    context: Context,
): Float {
    val maxCorner = if (albumRect != null && albumRect.isValid) {
        minOf(albumRect.width, albumRect.height) / 2f
    } else {
        Float.MAX_VALUE
    }
    for (view in listOfNotNull(albumImageView, albumView).distinct()) {
        val w = view.width
        val h = view.height
        if (!view.clipToOutline || w <= 0 || h <= 0) continue
        val provider = view.outlineProvider ?: continue
        val outline = Outline()
        val ok = runCatching {
            provider.getOutline(view, outline)
            true
        }.getOrDefault(false)
        if (!ok || outline.isEmpty) continue
        val rawRadius = outline.radius
        val viewCornerPx = when {
            rawRadius > 0.5f -> rawRadius
            rawRadius < 0f -> {
                val rect = Rect()
                val hasRect = outline.getRect(rect)
                if (hasRect && rect.width() > 0 && rect.height() > 0) {
                    minOf(rect.width(), rect.height()) / 2f
                } else {
                    minOf(w, h) / 2f
                }
            }
            else -> continue
        }
        val scale = if (albumRect != null && albumRect.isValid) {
            minOf(albumRect.width / w.toFloat(), albumRect.height / h.toFloat()).coerceAtLeast(0.01f)
        } else {
            1f
        }
        return (viewCornerPx * scale).coerceIn(0f, maxCorner)
    }
    return resolveStandbyAlbumCornerRadiusPx(context).coerceIn(0f, maxCorner)
}

internal fun resolveStandbyAlbumCornerRadiusPx(context: Context): Float =
    resolveSystemUiDimenPx(
        context = context,
        names = arrayOf(
            "album_art_bg_radius",
            "qs_media_album_radius",
            "media_album_radius",
            "notification_media_album_radius",
        ),
        fallbackDp = StandbyAodPolicy.DEFAULT_ALBUM_CORNER_RADIUS_DP,
    )

@SuppressLint("DiscouragedApi")
internal fun resolveStandbyExpandedCardHeightPx(context: Context): Float {
    val resources = context.resources
    val id = runCatching {
        resources.getIdentifier("qs_media_session_height_expanded", "dimen", context.packageName)
            .takeIf { it > 0 }
            ?: resources.getIdentifier("qs_media_session_height_expanded", "dimen", "com.android.systemui")
    }.getOrDefault(0)
    if (id <= 0) return 0f
    return runCatching { resources.getDimension(id) }.getOrDefault(0f).coerceAtLeast(0f)
}

/**
 * 锁屏 AOD 媒体卡片歌词配色：当前句原文（含伴唱/重叠原文）沿用卡片主标题色，
 * 翻译/发音与下一句歌词统一采用与当前句尚未演唱部分一致的透明度（[AodWordSyncTextView.DIM_ALPHA_FACTOR]）。
 */
internal fun applyLockScreenAodRowColors(overlay: LyricOverlay, titleColor: Int) {
    val unsungColor = AodWordSyncTextView.withDimAlpha(titleColor)
    overlay.main.setTextColor(titleColor)
    overlay.backing.setTextColor(titleColor)
    overlay.overlappingMain.setTextColor(titleColor)
    overlay.overlappingBacking.setTextColor(titleColor)
    overlay.translation.setTextColor(unsungColor)
    overlay.backingTranslation.setTextColor(unsungColor)
    overlay.overlappingTranslation.setTextColor(unsungColor)
    overlay.overlappingBackingTranslation.setTextColor(unsungColor)
    overlay.next.setTextColor(unsungColor)
}


