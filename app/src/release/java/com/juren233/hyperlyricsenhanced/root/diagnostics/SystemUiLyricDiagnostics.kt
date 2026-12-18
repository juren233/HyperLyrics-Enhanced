/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

@file:Suppress("UNUSED_PARAMETER")

package com.juren233.hyperlyricsenhanced.root.diagnostics

import android.app.Application

/**
 * Release 构建空实现：不注册诊断 IPC、不采集事件、不分配环形缓冲、不构造任何诊断负载。
 */
internal object SystemUiLyricDiagnostics {
    const val enabled: Boolean = false

    fun nextSetSongSequence(): Long = 0L
    fun setRuntimeEpoch(epoch: Long) = Unit
    fun registerIpc(app: Application, isAlive: () -> Boolean) = Unit
    fun unregisterAndRelease(app: Application?) = Unit

    fun resolveTrackRef(
        packageName: String?,
        title: String?,
        artist: String?,
        songId: String?,
        mediaId: String? = null,
        trackToken: String? = null,
    ): String = "none"

    inline fun record(
        stage: String,
        event: String,
        reason: String = "",
        playerPkg: String = "",
        providerPkg: String = "",
        trackRef: String = "",
        lines: Int? = null,
        nonBlankLines: Int? = null,
        durationMs: Long? = null,
        playing: Boolean? = null,
        extra: () -> Map<String, String> = { emptyMap() },
    ) = Unit

    fun recordNow(
        stage: String,
        event: String,
        reason: String = "",
        playerPkg: String = "",
        providerPkg: String = "",
        trackRef: String = "",
        lines: Int? = null,
        nonBlankLines: Int? = null,
        durationMs: Long? = null,
        playing: Boolean? = null,
        extra: Map<String, String> = emptyMap(),
    ) = Unit

    inline fun recordIfChanged(
        dedupeKey: String,
        signature: String,
        stage: String,
        event: String,
        reason: String = "",
        playerPkg: String = "",
        providerPkg: String = "",
        trackRef: String = "",
        lines: Int? = null,
        nonBlankLines: Int? = null,
        durationMs: Long? = null,
        playing: Boolean? = null,
        extra: () -> Map<String, String> = { emptyMap() },
    ) = Unit

    fun markChanged(dedupeKey: String, signature: String): Boolean = false

    fun clearDedupe(prefix: String? = null) = Unit

    fun updateCentralState(
        prepared: Boolean? = null,
        active: Boolean? = null,
        mode: String? = null,
        subscriberConnected: Boolean? = null,
        activeProviderPackage: String? = null,
        activePlayerPackage: String? = null,
    ) = Unit

    fun noteSetSongReceived(trackRef: String, lines: Int, durationMs: Long): Pair<Int?, Long?> =
        null to null

    fun noteDirectSongReceived() = Unit

    fun updateAudioState(conflict: Boolean?, reason: String, playerPkg: String?, suppressed: Boolean? = null) = Unit

    fun updateAnchorState(pkg: String?, trackRef: String, durationMs: Long, usable: Boolean, playing: Boolean) = Unit

    fun updateGateState(blocked: Boolean, reason: String) = Unit

    fun updateSaltFallbackState(state: String, reason: String = "", trackRef: String = "none", lines: Int = 0) = Unit

    fun updateTimelineState(
        activeSource: String? = null,
        decision: String? = null,
        reason: String? = null,
        appliedTrackRef: String? = null,
        pendingTrackRef: String? = null,
        deferredSameTrack: Boolean? = null,
        renderedPlaying: Boolean? = null,
    ) = Unit

    fun clearTimelineRenderedPlaying() = Unit

    fun updateBridgeState(
        hasSong: Boolean,
        pkg: String?,
        trackRef: String,
        lines: Int,
        nonBlankLines: Int,
        durationMs: Long,
        playing: Boolean?,
        textMode: Boolean,
        interlude: Boolean,
        interludeType: String,
        songVersion: Int,
        version: Int,
    ) = Unit

    fun updateIslandState(
        enabled: Boolean? = null,
        runtimeMode: String? = null,
        lyricMode: Int? = null,
        playbackActive: Boolean? = null,
        pureMusicMode: String? = null,
        pureMusicActive: Boolean? = null,
        lastState: String? = null,
        lastReason: String? = null,
        attachedViews: Int? = null,
        injectedViews: Int? = null,
        firstPartyReported: Boolean? = null,
        finalUnavailable: Boolean? = null,
    ) = Unit
}
