/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.source

import com.juren233.hyperlyricsenhanced.common.MediaSessionOnlineFallbackPreferences
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.common.lyric.ApplePronunciationVisibilityPolicy
import com.juren233.hyperlyricsenhanced.common.lyric.LyricMetadataKeys
import com.juren233.hyperlyricsenhanced.lyric.model.Song as LocalSong
import com.juren233.hyperlyricsenhanced.online.OnlineTranslationSourcePreferences
import com.juren233.hyperlyricsenhanced.online.model.Source

internal fun LyriconSource.onPreferenceChanged(key: String?) {
    val packageName = activeProviderPackageName
    if (packageName != null && key == providerDelayKey(packageName)) {
        activeProviderDelayMs = readProviderDelay(packageName)
        return
    }
    if (key == RootConstants.KEY_HOOK_APPLE_MUSIC_MATCH_ONLINE_TRANSLATION ||
        key == RootConstants.KEY_HOOK_ONLINE_TRANSLATION_SALT_PREFER_ONLINE ||
        OnlineTranslationSourcePreferences.isSourcePreference(key) ||
        OnlineTranslationSourcePreferences.isAppPreference(key)
    ) {
        mainHandler.post { applyOnlineTranslationPreferenceChange(key.orEmpty()) }
    }
    if (key == MediaSessionOnlineFallbackPreferences.PACKAGES) {
        mainHandler.post { applyMoreAppsPreferenceChange() }
    }
    if (key == RootConstants.KEY_HOOK_APPLE_MUSIC_RESTORE_CJK_ORIGINAL_METADATA) {
        mainHandler.post { applyOriginalMetadataPreferenceChange() }
    }
    if (key == RootConstants.KEY_HOOK_APPLE_MUSIC_SIMPLIFY_TRADITIONAL_CONTENT) {
        mainHandler.post { applySimplifiedLyricsPreferenceChange() }
    }
    if (key == RootConstants.KEY_HOOK_APPLE_MUSIC_NATIVE_ONLINE_TRANSLATION) {
        mainHandler.post { applyNativeOnlineTranslationPreferenceChange() }
    }
    if (key == RootConstants.KEY_HOOK_APPLE_MUSIC_FILL_MISSING_LYRICS) {
        mainHandler.post { applyMissingLyricsPreferenceChange() }
    }
    if (key == RootConstants.KEY_HOOK_APPLE_MUSIC_HIDE_MANDARIN_PINYIN) {
        mainHandler.post { applyMandarinPinyinPreferenceChange() }
    }
    if (key == RootConstants.KEY_HOOK_APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE) {
        mainHandler.post { applyLineToWordLyricsPreferenceChange() }
    }
    if (key == UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC) {
        mainHandler.post {
            val enabled = isAppleMusicOptimizationEnabled()
            if (lastAppliedAppleMusicOptimizationEnabled == enabled) return@post
            lastAppliedAppleMusicOptimizationEnabled = enabled
            applySourceControlPreferenceChange()
            applyLineToWordLyricsPreferenceChange()
            applyNativeOnlineTranslationPreferenceChange()
            applyMissingLyricsPreferenceChange()
            applyMandarinPinyinPreferenceChange()
            applyOriginalMetadataPreferenceChange()
            applySimplifiedLyricsPreferenceChange()
        }
    }
    if (key == RootConstants.KEY_HOOK_APPLE_MUSIC_ALWAYS_SHOW_SOURCE_SWITCH ||
        key == RootConstants.KEY_HOOK_APPLE_MUSIC_SOURCE_SEARCH_TIMING
    ) {
        mainHandler.post { applySourceControlPreferenceChange() }
    }
}

/**
 * 「始终显示切换源按钮」或检索时机变化：关闭时撤销本曲的手动选择并回到自动开关决定的内容；
 * 开启或改为「开始播放时」则按需为当前歌曲检索。
 */
private fun LyriconSource.applySourceControlPreferenceChange() {
    // 应用内歌曲的手动选择同样随开关关闭而撤销。
    if (!isAlwaysShowSourceSwitchEnabled()) inAppApple.clearManualSelection()
    val nativeSong = currentAppleSong ?: return
    if (!isAlwaysShowSourceSwitchEnabled()) {
        if (!manualSourceRequests.hasSourceControlInterest(nativeSong.id)) return
        manualSourceRequests.clearForTrackChange()
        cancelOnlineTranslation(
            clearAttempt = true,
            clearMatched = true,
            reason = "source_control_disabled",
        )
        if (currentPublishedAppleSong != nativeSong && !fallbackSongActive) {
            publishAppleSong(nativeSong, restorePosition = true)
        }
        if (
            isAppleTranslationEnrichmentEnabled() &&
            !hasUntimedAppleNativeLyrics(nativeSong) &&
            !nativeSong.lyrics.isNullOrEmpty() &&
            needsOnlineEnrichment(nativeSong)
        ) {
            scheduleOnlineTranslation(nativeSong)
        }
        return
    }
    if (
        wantsSourceControlSearch(nativeSong) &&
        !hasUntimedAppleNativeLyrics(nativeSong) &&
        !nativeSong.lyrics.isNullOrEmpty()
    ) {
        scheduleOnlineTranslation(nativeSong)
    }
}

private fun LyriconSource.applyLineToWordLyricsPreferenceChange() {
    catalogRevokedSongId = null
    val nativeSong = currentAppleNativeSong ?: currentAppleSong ?: return
    cancelFallback(clearAppleSong = false, reason = "line_to_word_preference_changed")
    val lineToWordSource = enabledTtmlCatalogSources().firstOrNull()
    // 「所有来源」改成别的模式：原生歌词上由搜索源完成的逐字升级不再成立，先还原原生歌词。
    val currentSupplementSource = currentAppleSong?.metadata
        ?.getString(LyricMetadataKeys.APPLE_MISSING_LYRICS_SOURCE)
    val staleSearchUpgrade = !isLineToWordAllSources() &&
        isMissingLyricsSupplement(currentAppleSong) &&
        !currentSupplementSource.isNullOrBlank() &&
        Source.entries.any { it.name == currentSupplementSource && !it.isTtmlCatalog } &&
        hasAppleNativeLyrics(nativeSong) &&
        !isAlwaysShowSourceSwitchEnabled() &&
        confirmedLyricsSourceSelection?.let { selection ->
            selection.songId == nativeSong.id &&
                selection.source == currentSupplementSource &&
                selection.replacedUntimedNative == null
        } == true
    if (staleSearchUpgrade) {
        publication.revokeLyricsSelection(nativeSong.id)
        publication.acceptAppleInput(nativeSong, hasAppleNativeLyrics(nativeSong))
        publication.cancelAppleFallback(clearSong = false)
        stopMediaPositionPolling()
        publishAppleSong(nativeSong, restorePosition = true)
    }
    if (
        isLineToWordLyricsEnabled() &&
        hasLineToWordCandidates(nativeSong) &&
        !hasWordTimedAppleNativeLyrics(nativeSong)
    ) {
        if (hasUntimedAppleNativeLyrics(nativeSong)) {
            scheduleFallback(baseSong = nativeSong, delayMs = 0L)
        } else {
            scheduleFallback(
                baseSong = nativeSong,
                delayMs = 0L,
                preferredSourceOverride = lineToWordSource,
                strictSource = hasAppleNativeLyrics(nativeSong) || !isFillMissingLyricsEnabled(),
                lineToWordUpgrade = true,
            )
        }
        return
    }
    if (hasUntimedAppleNativeLyrics(nativeSong)) {
        scheduleFallback(baseSong = nativeSong, delayMs = 0L)
        return
    }
    if (currentAppleSong?.metadata
            ?.getString(LyricMetadataKeys.APPLE_MISSING_LYRICS_SOURCE)
            .let(Source::isTtmlCatalogName)
    ) {
        publication.acceptAppleInput(nativeSong, hasAppleNativeLyrics(nativeSong))
        publication.cancelAppleFallback(clearSong = false)
        stopMediaPositionPolling()
        publishAppleSong(nativeSong, restorePosition = true)
        if (!hasAppleNativeLyrics(nativeSong) && isFillMissingLyricsEnabled()) {
            scheduleFallback(baseSong = nativeSong, delayMs = 0L)
        }
    }
}

private fun LyriconSource.applyNativeOnlineTranslationPreferenceChange() {
    val nativeSong = currentAppleSong
    val publishedSong = currentPublishedAppleSong

    if (!isNativeOnlineTranslationEnabled()) {
        directBridge?.clearOnlineTranslation(publishedSong?.id ?: nativeSong?.id)
        if (!isOnlineTranslationEnabledFor(LyriconSource.APPLE_MUSIC_PACKAGE)) {
            cancelOnlineTranslation(
                clearAttempt = true,
                clearMatched = true,
                reason = "online_translation_fully_disabled",
            )
        }
        return
    }

    if (currentPublishedAppleOnlineTranslationMatched && publishedSong != null) {
        directBridge?.publishOnlineTranslation(
            ApplePronunciationVisibilityPolicy.filterSong(
                song = publishedSong,
                hideMandarinPinyin = isHideMandarinPinyinEnabled(),
    )
)

        return
    }

    if (
        nativeSong != null &&
        !nativeSong.lyrics.isNullOrEmpty() &&
        (needsOnlineEnrichment(nativeSong) || wantsSourceControlSearch(nativeSong))
    ) {
        scheduleOnlineTranslation(nativeSong)
    }
}

private fun LyriconSource.applyMissingLyricsPreferenceChange() {
    val nativeSong = currentAppleSong
    if (!isFillMissingLyricsEnabled()) {
        directBridge?.clearMissingLyricsSupplement(nativeSong?.id)
        restoreUntimedAppleNativeAfterReplacement(nativeSong)
        return
    }
    if (nativeSong == null || !needsMissingLyricsSourceRecovery(nativeSong)) return
    scheduleFallback(nativeSong, 0L)
}

/**
 * 「无歌词/无时间轴歌曲使用三方歌词」关闭：替换无时间轴原生的补充歌词随之撤回，Apple 输入与岛端回到被替换的
 * 原生歌曲；「启用App」开启时再按原生歌曲检索，在线歌词仍只上超级岛与 AOD。
 */
private fun LyriconSource.restoreUntimedAppleNativeAfterReplacement(currentSong: LocalSong?) {
    val selection = confirmedLyricsSourceSelection ?: return
    val replacedNative = selection.replacedUntimedNative ?: return
    if (currentSong == null || selection.songId != currentSong.id) return
    diagnostic("Apple Music 无时间轴原生歌词的补充替换已关闭，回到原生歌词: id=${selection.songId}")
    publication.revokeLyricsSelection(selection.songId)
    cancelFallback(clearAppleSong = false, reason = "untimed_native_replacement_disabled")
    cancelOnlineTranslation(
        clearAttempt = true,
        clearMatched = true,
        reason = "untimed_native_replacement_disabled",
    )
    publication.rememberNative(replacedNative)
    publication.acceptAppleInput(replacedNative, hasAppleNativeLyrics(replacedNative))
    publishAppleSong(replacedNative, restorePosition = true)
    if (
        allowsUntimedAppleOnlineFallback(
            appOnlineEnabled = isOnlineTranslationEnabledFor(LyriconSource.APPLE_MUSIC_PACKAGE),
            fillMissingLyricsEnabled = false,
            untimedNative = hasUntimedAppleNativeLyrics(replacedNative),
        )
    ) {
        scheduleFallback(replacedNative, 0L)
    }
}

private fun LyriconSource.applyMandarinPinyinPreferenceChange() {
    val nativeSong = currentAppleSong ?: return
    cancelOnlineTranslation(
        clearAttempt = true,
        clearMatched = true,
        reason = "mandarin_pinyin_preference_changed",
    )
    val displaySong = if (hasUntimedAppleNativeLyrics(nativeSong) && fallbackSongActive) {
        currentPublishedAppleSong ?: nativeSong
    } else {
        nativeSong
    }
    publishAppleSong(displaySong, restorePosition = true)
    if (
        !hasUntimedAppleNativeLyrics(nativeSong) &&
        !nativeSong.lyrics.isNullOrEmpty() &&
        (
            (isAppleTranslationEnrichmentEnabled() && needsOnlineEnrichment(nativeSong)) ||
                wantsSourceControlSearch(nativeSong)
            )
    ) {
        scheduleOnlineTranslation(nativeSong)
    }
}

private fun LyriconSource.applyOriginalMetadataPreferenceChange() {
    val nativeSong = currentAppleSong ?: return
    originalMetadataRequest.clear()
    cancelFallback(clearAppleSong = false, reason = "original_metadata_preference_changed")
    cancelOnlineTranslation(
        clearAttempt = true,
        clearMatched = true,
        reason = "original_metadata_preference_changed",
    )
    val originalMetadataPlan = AppleOnlineTranslationRequestPolicy.originalMetadataLookupPlan(
        shouldRequestOriginalMetadataForOnlineLookup(nativeSong)
    )
    if (originalMetadataPlan.requestOriginalMetadata) {
        requestOriginalMetadata(nativeSong, "preference_changed")
    }
    if (
        !originalMetadataPlan.waitForResult &&
        needsMissingLyricsSourceRecovery(nativeSong) &&
        (isOnlineTranslationEnabledFor(LyriconSource.APPLE_MUSIC_PACKAGE) ||
            hasUntimedAppleNativeLyrics(nativeSong))
    ) {
        scheduleFallback(nativeSong, 0L)
    } else if (
        !originalMetadataPlan.waitForResult &&
        !nativeSong.lyrics.isNullOrEmpty() &&
        (
            (needsOnlineEnrichment(nativeSong) && isAppleTranslationEnrichmentEnabled()) ||
                wantsSourceControlSearch(nativeSong)
            )
    ) {
        scheduleOnlineTranslation(nativeSong)
    }
}

/** 三方播放器当前歌曲按最新配置重新决定在线补全；返回 false 表示当前不是三方播放器。 */
private fun LyriconSource.reapplyThirdPartyOnlinePreference(): Boolean {
    if (activeCentralPlayerPackageName == null ||
        activeCentralPlayerPackageName == LyriconSource.APPLE_MUSIC_PACKAGE
    ) {
        return false
    }
    val song = currentThirdPartySong ?: return true
    cancelThirdPartyFallback(reason = "third_party_preference_changed")
    cancelOnlineTranslation(
        clearAttempt = true,
        clearMatched = true,
        reason = "third_party_preference_changed",
    )
    if (currentPublishedThirdPartySong != song) {
        publishThirdPartySong(song, restorePosition = true)
    }
    reevaluateThirdPartyOnlineMatching(song)
    return true
}

/** 「更多App」名单变化只影响没有自己开关的三方播放器（见 [OnlineEnrichmentAppGate]）。 */
private fun LyriconSource.applyMoreAppsPreferenceChange() {
    val playerPackage = activeCentralPlayerPackageName ?: return
    if (OnlineEnrichmentAppGate.hasOwnSwitch(playerPackage)) return
    reapplyThirdPartyOnlinePreference()
}

private fun LyriconSource.applyOnlineTranslationPreferenceChange(key: String) {
    if (reapplyThirdPartyOnlinePreference()) return

    val nativeSong = currentAppleSong ?: return
    val sourcePreferenceChanged = OnlineTranslationSourcePreferences.isSourcePreference(key)
    val overlayEnabled = isOnlineTranslationEnabledFor(LyriconSource.APPLE_MUSIC_PACKAGE)
    val nativeEnabled = isNativeOnlineTranslationEnabled()
    val untimedNativeFallback = hasUntimedAppleNativeLyrics(nativeSong)

    if (!overlayEnabled && !nativeEnabled && !isFillMissingLyricsEnabled() &&
        !untimedNativeFallback
    ) {
        val shouldRestoreNative = fallbackSongActive || onlineMatchedTranslationActive
        cancelFallback(clearAppleSong = false, reason = "online_translation_disabled")
        cancelOnlineTranslation(
            clearAttempt = true,
            clearMatched = true,
            reason = "online_translation_disabled",
        )
        if (shouldRestoreNative) {
            publishAppleSong(nativeSong, restorePosition = true)
        }
        return
    }

    if (needsMissingLyricsSourceRecovery(nativeSong)) {
        if (!overlayEnabled && !isFillMissingLyricsEnabled() && !untimedNativeFallback) return
        val delayMs = if (sourcePreferenceChanged && fallbackSongActive) {
            0L
        } else {
            LyriconSource.APPLE_LYRICS_GRACE_MS
        }
        scheduleFallback(nativeSong, delayMs)
        observeAppleMediaSession(force = true)
        return
    }

    if (!needsOnlineEnrichment(nativeSong) && !wantsSourceControlSearch(nativeSong)) return

    if (!overlayEnabled) {
        val shouldRestoreNative = fallbackSongActive || onlineMatchedTranslationActive
        cancelFallback(clearAppleSong = false, reason = "overlay_online_disabled")
        if (shouldRestoreNative) {
            publishAppleSong(nativeSong, restorePosition = true)
        }
    } else if (sourcePreferenceChanged && currentPublishedAppleSong != nativeSong) {
        publishAppleSong(nativeSong, restorePosition = true)
    }

    cancelOnlineTranslation(
        clearAttempt = true,
        clearMatched = false,
        reason = if (sourcePreferenceChanged) {
            "source_configuration_changed"
        } else {
            "online_translation_enabled"
        },
    )
    scheduleOnlineTranslation(nativeSong)
}

private fun LyriconSource.applySimplifiedLyricsPreferenceChange() {
    val song = currentPublishedAppleSong ?: return
    publishAppleSong(
        song = song,
        restorePosition = true,
        onlineTranslationMatched = currentPublishedAppleOnlineTranslationMatched
    )
}

internal fun LyriconSource.providerDelayKey(packageName: String): String {
    return RootConstants.KEY_HOOK_LYRICON_PROVIDER_DELAY_PREFIX + packageName
}

internal fun LyriconSource.readProviderDelay(packageName: String): Int {
    return prefs?.getInt(
        providerDelayKey(packageName),
        RootConstants.DEFAULT_HOOK_LYRICON_PROVIDER_DELAY
    )?.coerceIn(
        RootConstants.MIN_HOOK_LYRICON_PROVIDER_DELAY,
        RootConstants.MAX_HOOK_LYRICON_PROVIDER_DELAY
    ) ?: RootConstants.DEFAULT_HOOK_LYRICON_PROVIDER_DELAY
}
