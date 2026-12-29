/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.diagnostics

import android.app.Application
import android.content.Context
import android.content.IntentFilter
import android.os.Process
import android.os.SystemClock
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.common.diagnostics.SystemUiLyricDiagnosticsIpc
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger
import com.juren233.hyperlyricsenhanced.root.utils.LyricRuntimeDiagnostics
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Debug 构建专用 SystemUI 诊断入口（对应 `src/release` 同名空实现）。
 */
internal object SystemUiLyricDiagnostics {
    const val enabled: Boolean = true
    private const val TAG = "SystemUiLyricDiag"

    internal val buffer = SystemUiLyricDiagnosticBuffer(
        nowMs = ::monotonicNowMs,
        pidProvider = ::safePid,
        uidProvider = ::safeUid,
        versionCodeProvider = { BuildConfig.VERSION_CODE },
        generationIdProvider = { LyricRuntimeDiagnostics.generationId },
    )

    private val lock = Any()
    private val dedupedSignatures = ConcurrentHashMap<String, String>()
    private val setSongSeq = AtomicLong(0L)
    private var publisher: SystemUiLyricDiagnosticsPublisher? = null
    private var registeredApp: Application? = null

    fun nextSetSongSequence(): Long = setSongSeq.incrementAndGet()

    fun setRuntimeEpoch(epoch: Long) {
        runCatching { buffer.setRuntimeEpoch(epoch) }
    }

    fun registerIpc(app: Application, isAlive: () -> Boolean) {
        runCatching {
            val previous = synchronized(lock) {
                val old = publisher
                val oldApp = registeredApp
                publisher = null
                registeredApp = null
                old to oldApp
            }
            previous.first?.let { oldPub ->
                runCatching { previous.second?.unregisterReceiver(oldPub.receiver) }
                oldPub.release()
            }
            val next = SystemUiLyricDiagnosticsPublisher(
                isAlive = isAlive,
                snapshotProvider = buffer::snapshot,
            )
            app.registerReceiver(
                next.receiver,
                IntentFilter(SystemUiLyricDiagnosticsIpc.ACTION),
                SystemUiLyricDiagnosticsIpc.PERMISSION,
                null,
                Context.RECEIVER_EXPORTED,
            )
            synchronized(lock) {
                publisher = next
                registeredApp = app
            }
        }.onFailure { error ->
            runCatching { HookLogger.w(TAG, "[debug] 注册 SystemUI 诊断 IPC 失败", error) }
        }
    }

    fun unregisterAndRelease(app: Application?) {
        runCatching {
            val (oldPub, oldApp) = synchronized(lock) {
                val p = publisher
                val a = registeredApp ?: app
                publisher = null
                registeredApp = null
                p to a
            }
            if (oldPub != null) {
                runCatching { oldApp?.unregisterReceiver(oldPub.receiver) }
                oldPub.release()
            }
            dedupedSignatures.clear()
        }
    }

    fun resolveTrackRef(
        packageName: String?,
        title: String?,
        artist: String?,
        songId: String?,
        mediaId: String? = null,
        trackToken: String? = null,
    ): String = runCatching {
        buffer.resolveTrackRef(
            packageName = packageName,
            title = title,
            artist = artist,
            songId = songId,
            mediaId = mediaId,
            trackToken = trackToken,
        )
    }.getOrDefault(SystemUiLyricDiagnosticBuffer.NONE)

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
    ) {
        recordNow(
            stage = stage,
            event = event,
            reason = reason,
            playerPkg = playerPkg,
            providerPkg = providerPkg,
            trackRef = trackRef,
            lines = lines,
            nonBlankLines = nonBlankLines,
            durationMs = durationMs,
            playing = playing,
            extra = extra(),
        )
    }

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
    ) {
        runCatching {
            buffer.record(
                stage = stage,
                event = event,
                reason = reason,
                playerPkg = playerPkg,
                providerPkg = providerPkg,
                trackRef = trackRef,
                lines = lines,
                nonBlankLines = nonBlankLines,
                durationMs = durationMs,
                playing = playing,
                extra = extra,
            )
        }
    }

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
    ) {
        if (!markChanged(dedupeKey, signature)) return
        recordNow(
            stage = stage,
            event = event,
            reason = reason,
            playerPkg = playerPkg,
            providerPkg = providerPkg,
            trackRef = trackRef,
            lines = lines,
            nonBlankLines = nonBlankLines,
            durationMs = durationMs,
            playing = playing,
            extra = extra(),
        )
    }

    fun markChanged(dedupeKey: String, signature: String): Boolean {
        val previous = dedupedSignatures.put(dedupeKey, signature)
        if (dedupedSignatures.size > MAX_DEDUPE_KEYS) {
            dedupedSignatures.clear()
            dedupedSignatures[dedupeKey] = signature
        }
        return previous != signature
    }

    fun clearDedupe(prefix: String? = null) {
        if (prefix == null) dedupedSignatures.clear()
        else dedupedSignatures.keys.removeAll { it.startsWith(prefix) }
    }

    fun updateCentralState(
        prepared: Boolean? = null,
        active: Boolean? = null,
        mode: String? = null,
        subscriberConnected: Boolean? = null,
        activeProviderPackage: String? = null,
        activePlayerPackage: String? = null,
    ) {
        runCatching {
            buffer.updateCentralState(
                prepared = prepared,
                active = active,
                mode = mode,
                subscriberConnected = subscriberConnected,
                activeProviderPackage = activeProviderPackage,
                activePlayerPackage = activePlayerPackage,
            )
        }
    }

    fun noteSetSongReceived(trackRef: String, lines: Int, durationMs: Long): Pair<Int?, Long?> =
        runCatching { buffer.noteSetSongReceived(trackRef, lines, durationMs) }.getOrDefault(null to null)

    fun noteDirectSongReceived() {
        runCatching { buffer.noteDirectSongReceived() }
    }

    fun updateAudioState(conflict: Boolean?, reason: String, playerPkg: String?, suppressed: Boolean? = null) {
        runCatching { buffer.updateAudioState(conflict, reason, playerPkg, suppressed) }
    }

    fun updateAnchorState(pkg: String?, trackRef: String, durationMs: Long, usable: Boolean, playing: Boolean) {
        runCatching { buffer.updateAnchorState(pkg, trackRef, durationMs, usable, playing) }
    }

    fun updateGateState(blocked: Boolean, reason: String) {
        runCatching { buffer.updateGateState(blocked, reason) }
    }

    fun updateSaltFallbackState(state: String, reason: String = "", trackRef: String = SystemUiLyricDiagnosticBuffer.NONE, lines: Int = 0) {
        runCatching { buffer.updateSaltFallbackState(state, reason, trackRef, lines) }
    }

    fun updateTimelineState(
        activeSource: String? = null,
        decision: String? = null,
        reason: String? = null,
        appliedTrackRef: String? = null,
        pendingTrackRef: String? = null,
        deferredSameTrack: Boolean? = null,
        renderedPlaying: Boolean? = null,
    ) {
        runCatching {
            buffer.updateTimelineState(
                activeSource = activeSource,
                decision = decision,
                reason = reason,
                appliedTrackRef = appliedTrackRef,
                pendingTrackRef = pendingTrackRef,
                deferredSameTrack = deferredSameTrack,
                renderedPlaying = renderedPlaying,
            )
        }
    }

    fun clearTimelineRenderedPlaying() {
        runCatching { buffer.clearTimelineRenderedPlaying() }
    }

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
    ) {
        runCatching {
            buffer.updateBridgeState(
                hasSong = hasSong,
                pkg = pkg,
                trackRef = trackRef,
                lines = lines,
                nonBlankLines = nonBlankLines,
                durationMs = durationMs,
                playing = playing,
                textMode = textMode,
                interlude = interlude,
                interludeType = interludeType,
                songVersion = songVersion,
                version = version,
            )
        }
    }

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
    ) {
        runCatching {
            buffer.updateIslandState(
                enabled = enabled,
                runtimeMode = runtimeMode,
                lyricMode = lyricMode,
                playbackActive = playbackActive,
                pureMusicMode = pureMusicMode,
                pureMusicActive = pureMusicActive,
                lastState = lastState,
                lastReason = lastReason,
                attachedViews = attachedViews,
                injectedViews = injectedViews,
                firstPartyReported = firstPartyReported,
                finalUnavailable = finalUnavailable,
            )
        }
    }

    internal fun resetForTest() {
        dedupedSignatures.clear()
        setSongSeq.set(0L)
        buffer.reset()
    }

    private fun monotonicNowMs(): Long = runCatching {
        SystemClock.elapsedRealtime()
    }.getOrElse {
        System.nanoTime() / 1_000_000L
    }

    private fun safePid(): Int = runCatching { Process.myPid() }.getOrDefault(0)
    private fun safeUid(): Int = runCatching { Process.myUid() }.getOrDefault(0)

    private const val MAX_DEDUPE_KEYS = 64
}
