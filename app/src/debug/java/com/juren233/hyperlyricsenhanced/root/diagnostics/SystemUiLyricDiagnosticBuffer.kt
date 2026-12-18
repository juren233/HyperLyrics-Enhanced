/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.diagnostics

import kotlinx.serialization.Serializable

/**
 * 仅 Debug 使用的 SystemUI 歌词诊断有界事件环、状态快照与空词现场保留器。
 *
 * 严格脱敏：只保留匿名曲目关联编号（如 `t1`）、包名、阶段/事件/原因码、数值计数与布尔状态，
 * 绝不保存歌词正文、歌名、歌手、专辑、原始 ID、图片或敏感配置。
 */
internal class SystemUiLyricDiagnosticBuffer(
    private val capacity: Int = DEFAULT_CAPACITY,
    private val maxIncidentPostEvents: Int = DEFAULT_MAX_INCIDENT_POST_EVENTS,
    private val maxTrackAliases: Int = DEFAULT_MAX_TRACK_ALIASES,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
    private val pidProvider: () -> Int = { 0 },
    private val uidProvider: () -> Int = { 0 },
    private val versionCodeProvider: () -> Int = { 0 },
    private val generationIdProvider: () -> String = { "unknown" },
) {
    init {
        require(capacity > 0) { "capacity must be positive" }
        require(maxIncidentPostEvents >= 0) { "maxIncidentPostEvents must be non-negative" }
        require(maxTrackAliases > 0) { "maxTrackAliases must be positive" }
    }

    @Serializable
    data class DiagnosticEvent(
        val seq: Long,
        val elapsedMs: Long,
        val epoch: Long,
        val stage: String,
        val event: String,
        val reason: String = "",
        val playerPkg: String = "",
        val providerPkg: String = "",
        val trackRef: String = "",
        val lines: Int? = null,
        val nonBlankLines: Int? = null,
        val durationMs: Long? = null,
        val playing: Boolean? = null,
        val extra: Map<String, String> = emptyMap(),
    )

    @Serializable
    data class StateSnapshot(
        val pid: Int,
        val uid: Int,
        val versionCode: Int,
        val generationId: String,
        val runtimeEpoch: Long,
        val capturedAtElapsedMs: Long,
        val centralPrepared: Boolean = false,
        val centralActive: Boolean = false,
        val centralMode: String = NOT_RECEIVED,
        val subscriberConnected: Boolean = false,
        val activeProviderPackage: String = NOT_RECEIVED,
        val activePlayerPackage: String = NOT_RECEIVED,
        val setSongReceivedCount: Long = 0L,
        val lastSetSongAtElapsedMs: Long? = null,
        val directSongReceivedCount: Long = 0L,
        val lastDirectSongAtElapsedMs: Long? = null,
        val audioConflict: Boolean? = null,
        val audioConflictReason: String = NOT_EVALUATED,
        val audioSuppressed: Boolean = false,
        val audioSuppressedPlayers: List<String> = emptyList(),
        val anchorPackage: String = NOT_RECEIVED,
        val anchorTrackRef: String = NONE,
        val anchorDurationMs: Long = 0L,
        val anchorUsable: Boolean = false,
        val anchorPlaying: Boolean = false,
        val gateBlocked: Boolean = false,
        val gateReason: String = NOT_EVALUATED,
        val sourceId: String = NOT_RECEIVED,
        val saltFallbackState: String = "idle",
        val saltFallbackReason: String = "",
        val saltFallbackTrackRef: String = NONE,
        val saltFallbackLines: Int = 0,
        val timelineActiveSource: String = NOT_RECEIVED,
        val timelineLastDecision: String = NOT_RECEIVED,
        val timelineLastReason: String = "",
        val timelineAppliedTrackRef: String = NONE,
        val timelinePendingTrackRef: String = NONE,
        val timelineDeferredSameTrack: Boolean = false,
        val timelineRenderedPlaying: Boolean? = null,
        val bridgeHasSong: Boolean = false,
        val bridgePackage: String = NOT_RECEIVED,
        val bridgeTrackRef: String = NONE,
        val bridgeLines: Int = 0,
        val bridgeNonBlankLines: Int = 0,
        val bridgeDurationMs: Long = 0L,
        val bridgePlaying: Boolean? = null,
        val bridgeTextMode: Boolean = false,
        val bridgeInterlude: Boolean = false,
        val bridgeInterludeType: String = NONE,
        val bridgeSongVersion: Int = 0,
        val bridgeVersion: Int = 0,
        val islandEnabled: Boolean? = null,
        val lyricRuntimeMode: String = NOT_RECEIVED,
        val lyricMode: Int = 0,
        val islandPlaybackActive: Boolean? = null,
        val islandPureMusicMode: String = NOT_EVALUATED,
        val islandPureMusicActive: Boolean = false,
        val islandLastState: String = NOT_RECEIVED,
        val islandLastReason: String = "",
        val islandAttachedViews: Int = 0,
        val islandInjectedViews: Int = 0,
        val lyricsAvailabilityFirstPartyReported: Boolean = false,
        val lyricsAvailabilityFinalUnavailable: Boolean = false,
    )

    @Serializable
    data class EmptyLyricIncident(
        val trigger: String,
        val triggerDetail: String,
        val triggeredAtElapsedMs: Long,
        val trackRef: String,
        val playerPkg: String,
        val snapshotAtTrigger: StateSnapshot,
        val preEvents: List<DiagnosticEvent>,
        val postEvents: List<DiagnosticEvent>,
        val postEventsDropped: Int = 0,
    )

    @Serializable
    data class DiagnosticsPayload(
        val schemaVersion: Int = SCHEMA_VERSION,
        val ringCapacity: Int,
        val totalRecordedEvents: Long,
        val ringWrappedCount: Long,
        val truncated: Boolean = false,
        val snapshot: StateSnapshot,
        val retainedIncident: EmptyLyricIncident? = null,
        val events: List<DiagnosticEvent>,
    )

    private val lock = Any()
    private val ring = ArrayDeque<DiagnosticEvent>(capacity)
    private val trackAliases = object : LinkedHashMap<String, String>(maxTrackAliases, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
            size > maxTrackAliases
    }

    private var nextSeq = 0L
    private var totalRecordedEvents = 0L
    private var ringWrappedCount = 0L
    private var nextTrackAliasId = 0L
    private var runtimeEpoch = 0L

    private var centralPrepared = false
    private var centralActive = false
    private var centralMode = NOT_RECEIVED
    private var subscriberConnected = false
    private var activeProviderPackage = NOT_RECEIVED
    private var activePlayerPackage = NOT_RECEIVED
    private var setSongReceivedCount = 0L
    private var lastSetSongAtElapsedMs: Long? = null
    private var directSongReceivedCount = 0L
    private var lastDirectSongAtElapsedMs: Long? = null
    private var lastSetSongLines: Int? = null
    private var lastSetSongDurationMs: Long? = null
    private var lastSetSongTrackRef: String = NONE

    private var audioConflict: Boolean? = null
    private var audioConflictReason = NOT_EVALUATED
    private var audioSuppressed = false
    private val audioSuppressedPlayers = LinkedHashSet<String>()

    private var anchorPackage = NOT_RECEIVED
    private var anchorTrackRef = NONE
    private var anchorDurationMs = 0L
    private var anchorUsable = false
    private var anchorPlaying = false
    private var gateBlocked = false
    private var gateReason = NOT_EVALUATED

    private var sourceId = NOT_RECEIVED
    private var saltFallbackState = "idle"
    private var saltFallbackReason = ""
    private var saltFallbackTrackRef = NONE
    private var saltFallbackLines = 0

    private var timelineActiveSource = NOT_RECEIVED
    private var timelineLastDecision = NOT_RECEIVED
    private var timelineLastReason = ""
    private var timelineAppliedTrackRef = NONE
    private var timelinePendingTrackRef = NONE
    private var timelineDeferredSameTrack = false
    private var timelineRenderedPlaying: Boolean? = null

    private var bridgeHasSong = false
    private var bridgePackage = NOT_RECEIVED
    private var bridgeTrackRef = NONE
    private var bridgeLines = 0
    private var bridgeNonBlankLines = 0
    private var bridgeDurationMs = 0L
    private var bridgePlaying: Boolean? = null
    private var bridgeTextMode = false
    private var bridgeInterlude = false
    private var bridgeInterludeType = NONE
    private var bridgeSongVersion = 0
    private var bridgeVersion = 0

    private var islandEnabled: Boolean? = null
    private var lyricRuntimeMode = NOT_RECEIVED
    private var lyricMode = 0
    private var islandPlaybackActive: Boolean? = null
    private var islandPureMusicMode = NOT_EVALUATED
    private var islandPureMusicActive = false
    private var islandLastState = NOT_RECEIVED
    private var islandLastReason = ""
    private var islandAttachedViews = 0
    private var islandInjectedViews = 0
    private var lyricsAvailabilityFirstPartyReported = false
    private var lyricsAvailabilityFinalUnavailable = false

    // 空词现场状态机（无业务时间阈值，仅依状态变化与正常间奏区分）
    private var hadLyricsWhilePlaying = false
    private var activePlayingTrackRef = NONE
    private var currentTrackPendingEmpty = false
    private var currentTrackPendingEmptyPkg = ""
    private var currentTrackPendingEmptyRef = NONE
    private var retainedIncident: MutableIncident? = null

    private class MutableIncident(
        val trigger: String,
        val triggerDetail: String,
        val triggeredAtElapsedMs: Long,
        val trackRef: String,
        val playerPkg: String,
        val snapshotAtTrigger: StateSnapshot,
        val preEvents: List<DiagnosticEvent>,
    ) {
        val postEvents = ArrayList<DiagnosticEvent>()
        var postEventsDropped = 0

        fun toImmutable(): EmptyLyricIncident = EmptyLyricIncident(
            trigger = trigger,
            triggerDetail = triggerDetail,
            triggeredAtElapsedMs = triggeredAtElapsedMs,
            trackRef = trackRef,
            playerPkg = playerPkg,
            snapshotAtTrigger = snapshotAtTrigger,
            preEvents = preEvents,
            postEvents = postEvents.toList(),
            postEventsDropped = postEventsDropped,
        )
    }

    /** 仅在内存生成不可逆匿名曲目关联编号（例如 `t1`、`t2`），外部绝不接触原始歌名/ID。 */
    fun resolveTrackRef(
        packageName: String?,
        title: String?,
        artist: String?,
        songId: String?,
        mediaId: String? = null,
        trackToken: String? = null,
    ): String {
        val pkg = packageName?.trim().orEmpty()
        val rawKey = when {
            !trackToken.isNullOrBlank() -> "$pkg|tok:${trackToken.trim()}"
            !mediaId.isNullOrBlank() -> "$pkg|mid:${mediaId.trim()}"
            !title.isNullOrBlank() || !artist.isNullOrBlank() ->
                "$pkg|ta:${title.orEmpty().trim().lowercase()}|${artist.orEmpty().trim().lowercase()}"
            !songId.isNullOrBlank() -> "$pkg|sid:${songId.trim()}"
            else -> return NONE
        }
        synchronized(lock) {
            return trackAliases.getOrPut(rawKey) { "t${++nextTrackAliasId}" }
        }
    }

    fun setRuntimeEpoch(epoch: Long) {
        synchronized(lock) {
            runtimeEpoch = epoch
        }
    }

    fun updateCentralState(
        prepared: Boolean? = null,
        active: Boolean? = null,
        mode: String? = null,
        subscriberConnected: Boolean? = null,
        activeProviderPackage: String? = null,
        activePlayerPackage: String? = null,
    ) {
        synchronized(lock) {
            prepared?.let { centralPrepared = it }
            active?.let { centralActive = it }
            mode?.let { centralMode = cleanToken(it, MAX_REASON_CHARS) }
            subscriberConnected?.let { this.subscriberConnected = it }
            if (activeProviderPackage != null) {
                this.activeProviderPackage = activeProviderPackage.ifBlank { NOT_RECEIVED }.let { cleanToken(it, MAX_PKG_CHARS) }
            }
            if (activePlayerPackage != null) {
                this.activePlayerPackage = activePlayerPackage.ifBlank { NOT_RECEIVED }.let { cleanToken(it, MAX_PKG_CHARS) }
            }
        }
    }

    fun noteSetSongReceived(
        trackRef: String,
        lines: Int,
        durationMs: Long,
    ): Pair<Int?, Long?> {
        synchronized(lock) {
            setSongReceivedCount++
            lastSetSongAtElapsedMs = nowMs()
            val deltaLines = if (lastSetSongTrackRef == trackRef && lastSetSongLines != null) {
                lines - lastSetSongLines!!
            } else {
                null
            }
            val deltaDuration = if (lastSetSongTrackRef == trackRef && lastSetSongDurationMs != null) {
                durationMs - lastSetSongDurationMs!!
            } else {
                null
            }
            lastSetSongTrackRef = trackRef
            lastSetSongLines = lines
            lastSetSongDurationMs = durationMs
            return deltaLines to deltaDuration
        }
    }

    fun noteDirectSongReceived() {
        synchronized(lock) {
            directSongReceivedCount++
            lastDirectSongAtElapsedMs = nowMs()
        }
    }

    fun updateAudioState(
        conflict: Boolean?,
        reason: String,
        playerPkg: String?,
        suppressed: Boolean? = null,
    ) {
        synchronized(lock) {
            audioConflict = conflict
            audioConflictReason = cleanToken(reason, MAX_REASON_CHARS)
            if (suppressed != null) {
                audioSuppressed = suppressed
                val cleanPkg = playerPkg?.takeIf { it.isNotBlank() }?.let { cleanToken(it, MAX_PKG_CHARS) }
                if (cleanPkg != null) {
                    if (suppressed) audioSuppressedPlayers += cleanPkg else audioSuppressedPlayers -= cleanPkg
                }
            }
        }
    }

    fun updateAnchorState(
        pkg: String?,
        trackRef: String,
        durationMs: Long,
        usable: Boolean,
        playing: Boolean,
    ) {
        synchronized(lock) {
            anchorPackage = pkg?.takeIf { it.isNotBlank() }?.let { cleanToken(it, MAX_PKG_CHARS) } ?: NOT_RECEIVED
            anchorTrackRef = trackRef.ifBlank { NONE }
            anchorDurationMs = durationMs
            anchorUsable = usable
            anchorPlaying = playing
        }
    }

    fun updateGateState(blocked: Boolean, reason: String) {
        synchronized(lock) {
            gateBlocked = blocked
            gateReason = cleanToken(reason, MAX_REASON_CHARS)
        }
    }

    fun updateSaltFallbackState(
        state: String,
        reason: String = "",
        trackRef: String = NONE,
        lines: Int = 0,
    ) {
        synchronized(lock) {
            saltFallbackState = cleanToken(state, MAX_REASON_CHARS)
            saltFallbackReason = cleanToken(reason, MAX_REASON_CHARS)
            saltFallbackTrackRef = cleanToken(trackRef.ifBlank { NONE }, MAX_TOKEN_CHARS)
            saltFallbackLines = lines
        }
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
        synchronized(lock) {
            activeSource?.let {
                timelineActiveSource = cleanToken(it.ifBlank { NOT_RECEIVED }, MAX_TOKEN_CHARS)
                sourceId = timelineActiveSource
            }
            decision?.let { timelineLastDecision = cleanToken(it, MAX_REASON_CHARS) }
            reason?.let { timelineLastReason = cleanToken(it, MAX_REASON_CHARS) }
            appliedTrackRef?.let { timelineAppliedTrackRef = cleanToken(it.ifBlank { NONE }, MAX_TOKEN_CHARS) }
            pendingTrackRef?.let { timelinePendingTrackRef = cleanToken(it.ifBlank { NONE }, MAX_TOKEN_CHARS) }
            deferredSameTrack?.let { timelineDeferredSameTrack = it }
            if (renderedPlaying != null) timelineRenderedPlaying = renderedPlaying
        }
    }

    fun clearTimelineRenderedPlaying() {
        synchronized(lock) {
            timelineRenderedPlaying = null
        }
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
        synchronized(lock) {
            bridgeHasSong = hasSong
            bridgePackage = pkg?.takeIf { it.isNotBlank() }?.let { cleanToken(it, MAX_PKG_CHARS) } ?: NOT_RECEIVED
            bridgeTrackRef = trackRef.ifBlank { NONE }
            bridgeLines = lines
            bridgeNonBlankLines = nonBlankLines
            bridgeDurationMs = durationMs
            bridgePlaying = playing
            bridgeTextMode = textMode
            bridgeInterlude = interlude
            bridgeInterludeType = cleanToken(interludeType.ifBlank { NONE }, MAX_TOKEN_CHARS)
            bridgeSongVersion = songVersion
            bridgeVersion = version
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
        synchronized(lock) {
            if (enabled != null) islandEnabled = enabled
            runtimeMode?.let { lyricRuntimeMode = cleanToken(it, MAX_TOKEN_CHARS) }
            if (lyricMode != null) this.lyricMode = lyricMode
            if (playbackActive != null) islandPlaybackActive = playbackActive
            pureMusicMode?.let { islandPureMusicMode = cleanToken(it, MAX_TOKEN_CHARS) }
            if (pureMusicActive != null) islandPureMusicActive = pureMusicActive
            lastState?.let { islandLastState = cleanToken(it, MAX_TOKEN_CHARS) }
            lastReason?.let { islandLastReason = cleanToken(it, MAX_REASON_CHARS) }
            if (attachedViews != null) islandAttachedViews = attachedViews
            if (injectedViews != null) islandInjectedViews = injectedViews
            if (firstPartyReported != null) lyricsAvailabilityFirstPartyReported = firstPartyReported
            if (finalUnavailable != null) lyricsAvailabilityFinalUnavailable = finalUnavailable
        }
    }

    fun record(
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
    ): DiagnosticEvent {
        synchronized(lock) {
            val elapsed = nowMs()
            val sanitizedExtra = if (extra.isEmpty()) {
                emptyMap()
            } else {
                val bounded = LinkedHashMap<String, String>(minOf(extra.size, MAX_EXTRA_ENTRIES))
                extra.entries.take(MAX_EXTRA_ENTRIES).forEach { (k, v) ->
                    val key = cleanToken(k, MAX_TOKEN_CHARS)
                    if (key.isNotEmpty()) bounded[key] = cleanToken(v, MAX_EXTRA_VALUE_CHARS)
                }
                bounded
            }
            val entry = DiagnosticEvent(
                seq = ++nextSeq,
                elapsedMs = elapsed,
                epoch = runtimeEpoch,
                stage = cleanToken(stage, MAX_TOKEN_CHARS),
                event = cleanToken(event, MAX_TOKEN_CHARS),
                reason = cleanToken(reason, MAX_REASON_CHARS),
                playerPkg = cleanToken(playerPkg, MAX_PKG_CHARS),
                providerPkg = cleanToken(providerPkg, MAX_PKG_CHARS),
                trackRef = cleanToken(trackRef, MAX_TOKEN_CHARS),
                lines = lines,
                nonBlankLines = nonBlankLines,
                durationMs = durationMs,
                playing = playing,
                extra = sanitizedExtra,
            )

            if (ring.size >= capacity) {
                ring.removeFirst()
                ringWrappedCount++
            }
            ring.addLast(entry)
            totalRecordedEvents++

            evaluateEmptyLyricIncidentLocked(entry, elapsed)
            return entry
        }
    }

    private fun evaluateEmptyLyricIncidentLocked(entry: DiagnosticEvent, elapsed: Long) {
        val effectivePlaying = bridgePlaying == true ||
            islandPlaybackActive == true ||
            timelineRenderedPlaying == true ||
            anchorPlaying
        val isNormalInterlude = bridgeInterlude && bridgeLines > 0
        val hasRenderableLyrics = (bridgeHasSong && bridgeNonBlankLines > 0) ||
            (bridgeTextMode && entry.stage == "bridge" && (entry.nonBlankLines ?: 0) > 0)
        val currentTrack = resolveCurrentTrackLocked(entry)
        val currentPkg = resolveCurrentPlayerLocked(entry)

        // 若新曲切入时上一首还在 pending-empty 且一直在播，先抓一次离场现场
        if (currentTrackPendingEmpty &&
            currentTrack != NONE &&
            currentTrackPendingEmptyRef != NONE &&
            currentTrack != currentTrackPendingEmptyRef &&
            effectivePlaying
        ) {
            latchIncidentLocked(
                trigger = "new_track_still_empty",
                detail = "track_switched_while_empty",
                elapsed = elapsed,
                trackRef = currentTrackPendingEmptyRef,
                playerPkg = currentTrackPendingEmptyPkg,
            )
            currentTrackPendingEmpty = false
        }

        if (isNormalInterlude) {
            // 正常间奏期间不计为空词异常
            retainedIncident?.let { appendPostEventLocked(it, entry) }
            return
        }

        // 先按既有现场追加后续事件（若本事件自身触发新现场，下面会替换）
        var newlyLatched = false

        if (effectivePlaying && hasRenderableLyrics) {
            hadLyricsWhilePlaying = true
            activePlayingTrackRef = currentTrack
            currentTrackPendingEmpty = false
        } else if (effectivePlaying && !hasRenderableLyrics) {
            val lostLyrics = hadLyricsWhilePlaying &&
                (activePlayingTrackRef == NONE || currentTrack == NONE || activePlayingTrackRef == currentTrack) &&
                isEmptyObservationOrLossEvent(entry)
            if (lostLyrics) {
                latchIncidentLocked(
                    trigger = "playing_lyric_lost",
                    detail = "${entry.stage}:${entry.event}${entry.reason.takeIf { it.isNotBlank() }?.let { "($it)" }.orEmpty()}",
                    elapsed = elapsed,
                    trackRef = currentTrack.ifBlank { activePlayingTrackRef },
                    playerPkg = currentPkg,
                )
                hadLyricsWhilePlaying = false
                newlyLatched = true
            } else {
                if (currentTrack != NONE) {
                    currentTrackPendingEmpty = true
                    currentTrackPendingEmptyRef = currentTrack
                    currentTrackPendingEmptyPkg = currentPkg
                }
                if (shouldLatchNewTrackEmptyLocked(entry)) {
                    latchIncidentLocked(
                        trigger = "new_track_still_empty",
                        detail = "${entry.stage}:${entry.event}${entry.reason.takeIf { it.isNotBlank() }?.let { "($it)" }.orEmpty()}",
                        elapsed = elapsed,
                        trackRef = currentTrack.ifBlank { currentTrackPendingEmptyRef },
                        playerPkg = currentPkg.ifBlank { currentTrackPendingEmptyPkg },
                    )
                    currentTrackPendingEmpty = false
                    newlyLatched = true
                }
            }
        } else if (!effectivePlaying) {
            if (entry.stage == "bridge" && entry.event == "bridge_cleared") {
                hadLyricsWhilePlaying = false
            }
        }

        if (!newlyLatched) {
            retainedIncident?.let { appendPostEventLocked(it, entry) }
        }
    }

    private fun isEmptyObservationOrLossEvent(entry: DiagnosticEvent): Boolean =
        when (entry.stage) {
            "bridge" -> entry.event == "bridge_cleared" ||
                (entry.event == "bridge_song_updated" && (entry.nonBlankLines ?: 0) == 0) ||
                (entry.event == "bridge_line_empty" && entry.reason != "interlude")
            "timeline" -> entry.event == "timeline_cleared" || entry.event == "timeline_title_fallback"
            "gate" -> entry.event == "gate_blocked" || entry.event == "gate_stop_applied"
            "island" -> entry.event == "island_empty_while_playing" ||
                entry.event == "island_pure_music_fallback" ||
                entry.event == "island_views_cleared"
            "preview" -> entry.event == "preview_empty_while_playing"
            else -> false
        }

    private fun shouldLatchNewTrackEmptyLocked(entry: DiagnosticEvent): Boolean {
        val saltInFlight = saltFallbackState == "scheduled" || saltFallbackState == "running"
        return when (entry.stage) {
            "preview" -> entry.event == "preview_empty_while_playing"
            "island" -> entry.event == "island_empty_while_playing" ||
                (entry.event == "island_pure_music_fallback" && lyricsAvailabilityFinalUnavailable)
            "salt_fallback" -> entry.event in setOf(
                "salt_fallback_miss",
                "salt_fallback_failed",
                "salt_fallback_expired",
                "salt_fallback_skipped",
            )
            "media_fallback" -> entry.event == "media_fallback_miss" || entry.event == "media_fallback_skipped"
            "availability" -> entry.event == "first_party_unavailable" && !saltInFlight
            "timeline" -> (entry.event == "timeline_title_fallback" || entry.event == "timeline_cleared") && !saltInFlight
            else -> false
        }
    }

    private fun latchIncidentLocked(
        trigger: String,
        detail: String,
        elapsed: Long,
        trackRef: String,
        playerPkg: String,
    ) {
        retainedIncident = MutableIncident(
            trigger = trigger,
            triggerDetail = cleanToken(detail, MAX_REASON_CHARS),
            triggeredAtElapsedMs = elapsed,
            trackRef = trackRef.ifBlank { NONE },
            playerPkg = cleanToken(playerPkg.ifBlank { NOT_RECEIVED }, MAX_PKG_CHARS),
            snapshotAtTrigger = snapshotLocked(elapsed),
            preEvents = ring.toList(),
        )
    }

    private fun appendPostEventLocked(incident: MutableIncident, entry: DiagnosticEvent) {
        if (incident.postEvents.size < maxIncidentPostEvents) {
            incident.postEvents += entry
        } else {
            incident.postEventsDropped++
        }
    }

    private fun resolveCurrentTrackLocked(entry: DiagnosticEvent): String =
        entry.trackRef.takeIf { it.isNotBlank() && it != NONE }
            ?: bridgeTrackRef.takeIf { it != NONE }
            ?: timelineAppliedTrackRef.takeIf { it != NONE }
            ?: anchorTrackRef

    private fun resolveCurrentPlayerLocked(entry: DiagnosticEvent): String =
        entry.playerPkg.takeIf { it.isNotBlank() }
            ?: bridgePackage.takeIf { it != NOT_RECEIVED }
            ?: activePlayerPackage.takeIf { it != NOT_RECEIVED }
            ?: anchorPackage

    fun snapshot(): DiagnosticsPayload {
        synchronized(lock) {
            val elapsed = nowMs()
            return DiagnosticsPayload(
                ringCapacity = capacity,
                totalRecordedEvents = totalRecordedEvents,
                ringWrappedCount = ringWrappedCount,
                snapshot = snapshotLocked(elapsed),
                retainedIncident = retainedIncident?.toImmutable(),
                events = ring.toList(),
            )
        }
    }

    private fun snapshotLocked(elapsed: Long): StateSnapshot = StateSnapshot(
        pid = pidProvider(),
        uid = uidProvider(),
        versionCode = versionCodeProvider(),
        generationId = generationIdProvider(),
        runtimeEpoch = runtimeEpoch,
        capturedAtElapsedMs = elapsed,
        centralPrepared = centralPrepared,
        centralActive = centralActive,
        centralMode = centralMode,
        subscriberConnected = subscriberConnected,
        activeProviderPackage = activeProviderPackage,
        activePlayerPackage = activePlayerPackage,
        setSongReceivedCount = setSongReceivedCount,
        lastSetSongAtElapsedMs = lastSetSongAtElapsedMs,
        directSongReceivedCount = directSongReceivedCount,
        lastDirectSongAtElapsedMs = lastDirectSongAtElapsedMs,
        audioConflict = audioConflict,
        audioConflictReason = audioConflictReason,
        audioSuppressed = audioSuppressed,
        audioSuppressedPlayers = audioSuppressedPlayers.toList().sorted(),
        anchorPackage = anchorPackage,
        anchorTrackRef = anchorTrackRef,
        anchorDurationMs = anchorDurationMs,
        anchorUsable = anchorUsable,
        anchorPlaying = anchorPlaying,
        gateBlocked = gateBlocked,
        gateReason = gateReason,
        sourceId = sourceId,
        saltFallbackState = saltFallbackState,
        saltFallbackReason = saltFallbackReason,
        saltFallbackTrackRef = saltFallbackTrackRef,
        saltFallbackLines = saltFallbackLines,
        timelineActiveSource = timelineActiveSource,
        timelineLastDecision = timelineLastDecision,
        timelineLastReason = timelineLastReason,
        timelineAppliedTrackRef = timelineAppliedTrackRef,
        timelinePendingTrackRef = timelinePendingTrackRef,
        timelineDeferredSameTrack = timelineDeferredSameTrack,
        timelineRenderedPlaying = timelineRenderedPlaying,
        bridgeHasSong = bridgeHasSong,
        bridgePackage = bridgePackage,
        bridgeTrackRef = bridgeTrackRef,
        bridgeLines = bridgeLines,
        bridgeNonBlankLines = bridgeNonBlankLines,
        bridgeDurationMs = bridgeDurationMs,
        bridgePlaying = bridgePlaying,
        bridgeTextMode = bridgeTextMode,
        bridgeInterlude = bridgeInterlude,
        bridgeInterludeType = bridgeInterludeType,
        bridgeSongVersion = bridgeSongVersion,
        bridgeVersion = bridgeVersion,
        islandEnabled = islandEnabled,
        lyricRuntimeMode = lyricRuntimeMode,
        lyricMode = lyricMode,
        islandPlaybackActive = islandPlaybackActive,
        islandPureMusicMode = islandPureMusicMode,
        islandPureMusicActive = islandPureMusicActive,
        islandLastState = islandLastState,
        islandLastReason = islandLastReason,
        islandAttachedViews = islandAttachedViews,
        islandInjectedViews = islandInjectedViews,
        lyricsAvailabilityFirstPartyReported = lyricsAvailabilityFirstPartyReported,
        lyricsAvailabilityFinalUnavailable = lyricsAvailabilityFinalUnavailable,
    )

    fun reset() {
        synchronized(lock) {
            ring.clear()
            trackAliases.clear()
            nextSeq = 0L
            totalRecordedEvents = 0L
            ringWrappedCount = 0L
            nextTrackAliasId = 0L
            runtimeEpoch = 0L
            centralPrepared = false
            centralActive = false
            centralMode = NOT_RECEIVED
            subscriberConnected = false
            activeProviderPackage = NOT_RECEIVED
            activePlayerPackage = NOT_RECEIVED
            setSongReceivedCount = 0L
            lastSetSongAtElapsedMs = null
            directSongReceivedCount = 0L
            lastDirectSongAtElapsedMs = null
            lastSetSongLines = null
            lastSetSongDurationMs = null
            lastSetSongTrackRef = NONE
            audioConflict = null
            audioConflictReason = NOT_EVALUATED
            audioSuppressed = false
            audioSuppressedPlayers.clear()
            anchorPackage = NOT_RECEIVED
            anchorTrackRef = NONE
            anchorDurationMs = 0L
            anchorUsable = false
            anchorPlaying = false
            gateBlocked = false
            gateReason = NOT_EVALUATED
            sourceId = NOT_RECEIVED
            saltFallbackState = "idle"
            saltFallbackReason = ""
            saltFallbackTrackRef = NONE
            saltFallbackLines = 0
            timelineActiveSource = NOT_RECEIVED
            timelineLastDecision = NOT_RECEIVED
            timelineLastReason = ""
            timelineAppliedTrackRef = NONE
            timelinePendingTrackRef = NONE
            timelineDeferredSameTrack = false
            timelineRenderedPlaying = null
            bridgeHasSong = false
            bridgePackage = NOT_RECEIVED
            bridgeTrackRef = NONE
            bridgeLines = 0
            bridgeNonBlankLines = 0
            bridgeDurationMs = 0L
            bridgePlaying = null
            bridgeTextMode = false
            bridgeInterlude = false
            bridgeInterludeType = NONE
            bridgeSongVersion = 0
            bridgeVersion = 0
            islandEnabled = null
            lyricRuntimeMode = NOT_RECEIVED
            lyricMode = 0
            islandPlaybackActive = null
            islandPureMusicMode = NOT_EVALUATED
            islandPureMusicActive = false
            islandLastState = NOT_RECEIVED
            islandLastReason = ""
            islandAttachedViews = 0
            islandInjectedViews = 0
            lyricsAvailabilityFirstPartyReported = false
            lyricsAvailabilityFinalUnavailable = false
            hadLyricsWhilePlaying = false
            activePlayingTrackRef = NONE
            currentTrackPendingEmpty = false
            currentTrackPendingEmptyPkg = ""
            currentTrackPendingEmptyRef = NONE
            retainedIncident = null
        }
    }

    private fun cleanToken(value: String, limit: Int): String = value
        .replace('\n', ' ')
        .replace('\r', ' ')
        .trim()
        .take(limit)

    companion object {
        const val SCHEMA_VERSION = 1
        const val DEFAULT_CAPACITY = 200
        const val DEFAULT_MAX_INCIDENT_POST_EVENTS = 64
        private const val DEFAULT_MAX_TRACK_ALIASES = 64
        private const val MAX_PKG_CHARS = 128
        private const val MAX_REASON_CHARS = 96
        private const val MAX_TOKEN_CHARS = 64
        private const val MAX_EXTRA_ENTRIES = 12
        private const val MAX_EXTRA_VALUE_CHARS = 80
        const val NOT_RECEIVED = "not_received"
        const val NOT_EVALUATED = "not_evaluated"
        const val NONE = "none"
    }
}
