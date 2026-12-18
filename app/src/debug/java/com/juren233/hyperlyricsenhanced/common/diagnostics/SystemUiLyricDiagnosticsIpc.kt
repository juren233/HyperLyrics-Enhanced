/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.common.diagnostics

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.IBinder
import android.os.ResultReceiver
import com.juren233.hyperlyricsenhanced.common.bridge.forIpc
import com.juren233.hyperlyricsenhanced.online.cache.OnlineLyricCacheIpc
import com.juren233.hyperlyricsenhanced.root.diagnostics.SystemUiLyricDiagnosticBuffer
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * 仅 Debug 使用的 SystemUI 诊断按需拉取 IPC 协议与限载编解码器。
 *
 * 独立于 [com.juren233.hyperlyricsenhanced.common.media.NowPlayingSnapshotIpc] 预览订阅，
 * 也独立于 logcat / LSPosed `modules*.log`。
 */
internal object SystemUiLyricDiagnosticsIpc {
    const val ACTION = "com.juren233.hyperlyricsenhanced.action.SYSTEM_UI_LYRIC_DIAGNOSTICS"
    const val PERMISSION = OnlineLyricCacheIpc.PERMISSION
    const val SYSTEM_UI_PACKAGE = OnlineLyricCacheIpc.SYSTEM_UI_PACKAGE
    const val APP_PACKAGE = "com.juren233.hyperlyricsenhanced"

    const val EXTRA_REQUEST_ID = "request_id"
    const val EXTRA_RECEIVER = "receiver"

    const val KEY_REQUEST_ID = "request_id"
    const val KEY_HOST = "host"
    const val KEY_PAYLOAD_BYTES = "payload_bytes"
    const val KEY_PAYLOAD_RAW_SIZE = "payload_raw_size"
    const val KEY_TRUNCATED = "truncated"
    const val KEY_ERROR_REASON = "error_reason"

    const val RESULT_OK = 1
    const val RESULT_ERROR = 2

    const val DEFAULT_TIMEOUT_MS = 2_500L
    const val MAX_WIRE_BYTES = 128 * 1024
    const val MAX_RAW_PAYLOAD_BYTES = 256 * 1024

    private val random = SecureRandom()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val requestIdRegex = Regex("^[0-9a-zA-Z_-]{16,128}$")

    data class Request(
        val requestId: String,
        val receiver: ResultReceiver,
    )

    data class EncodedPayload(
        val wireBytes: ByteArray,
        val rawSize: Int,
        val truncated: Boolean,
    )

    sealed interface DecodeResult {
        data class Ok(val payload: SystemUiLyricDiagnosticBuffer.DiagnosticsPayload) : DecodeResult
        data class Error(val reason: String) : DecodeResult
    }

    fun newRequestId(): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun isValidRequestId(value: String?): Boolean =
        value != null && requestIdRegex.matches(value)

    fun createRequestIntent(requestId: String, receiver: ResultReceiver): Intent =
        Intent(ACTION)
            .setPackage(SYSTEM_UI_PACKAGE)
            .putExtra(EXTRA_REQUEST_ID, requestId)
            .putExtra(EXTRA_RECEIVER, receiver.forIpc())

    fun parseRequest(intent: Intent?): Request? {
        if (intent == null || intent.action != ACTION) return null
        val requestId = intent.getStringExtra(EXTRA_REQUEST_ID) ?: return null
        if (!isValidRequestId(requestId)) return null
        @Suppress("DEPRECATION")
        val receiver = intent.getParcelableExtra<ResultReceiver>(EXTRA_RECEIVER) ?: return null
        return Request(requestId = requestId, receiver = receiver)
    }

    fun hostToken(bundle: Bundle): IBinder? = bundle.getBinder(KEY_HOST)

    fun encodeOkBundle(
        requestId: String,
        host: IBinder,
        encoded: EncodedPayload,
    ): Bundle = Bundle().apply {
        putString(KEY_REQUEST_ID, requestId)
        putBinder(KEY_HOST, host)
        putByteArray(KEY_PAYLOAD_BYTES, encoded.wireBytes)
        putInt(KEY_PAYLOAD_RAW_SIZE, encoded.rawSize)
        putBoolean(KEY_TRUNCATED, encoded.truncated)
    }

    fun encodeErrorBundle(
        requestId: String,
        host: IBinder?,
        reason: String,
    ): Bundle = Bundle().apply {
        putString(KEY_REQUEST_ID, requestId)
        if (host != null) putBinder(KEY_HOST, host)
        putString(KEY_ERROR_REASON, reason.take(128))
    }

    fun encodeBoundedPayload(
        payload: SystemUiLyricDiagnosticBuffer.DiagnosticsPayload,
        maxWireBytes: Int = MAX_WIRE_BYTES,
        maxRawBytes: Int = MAX_RAW_PAYLOAD_BYTES,
    ): EncodedPayload? {
        var current = payload
        var truncated = payload.truncated

        fun tryEncode(candidate: SystemUiLyricDiagnosticBuffer.DiagnosticsPayload): EncodedPayload? {
            val raw = json.encodeToString(
                SystemUiLyricDiagnosticBuffer.DiagnosticsPayload.serializer(),
                candidate,
            ).encodeToByteArray()
            if (raw.size > maxRawBytes) return null
            val compressed = gzip(raw)
            if (compressed.size > maxWireBytes) return null
            return EncodedPayload(
                wireBytes = compressed,
                rawSize = raw.size,
                truncated = candidate.truncated,
            )
        }

        tryEncode(current)?.let { return it }

        var events = current.events
        var incident = current.retainedIncident
        while (events.isNotEmpty()) {
            val dropCount = maxOf(1, events.size / 4)
            events = events.drop(dropCount)
            truncated = true
            current = current.copy(events = events, truncated = truncated)
            tryEncode(current)?.let { return it }
        }

        while (incident != null && (incident.preEvents.isNotEmpty() || incident.postEvents.isNotEmpty())) {
            incident = if (incident.preEvents.isNotEmpty()) {
                val dropCount = maxOf(1, incident.preEvents.size / 4)
                incident.copy(preEvents = incident.preEvents.drop(dropCount))
            } else {
                val dropCount = maxOf(1, incident.postEvents.size / 4)
                incident.copy(postEvents = incident.postEvents.drop(dropCount))
            }
            truncated = true
            current = current.copy(retainedIncident = incident, truncated = truncated)
            tryEncode(current)?.let { return it }
        }

        if (incident != null) {
            truncated = true
            current = current.copy(retainedIncident = null, truncated = true)
            tryEncode(current)?.let { return it }
        }

        return null
    }

    fun decodeBoundedPayload(
        wireBytes: ByteArray,
        maxWireBytes: Int = MAX_WIRE_BYTES,
        maxRawBytes: Int = MAX_RAW_PAYLOAD_BYTES,
    ): DecodeResult {
        if (wireBytes.isEmpty()) return DecodeResult.Error("empty_payload")
        if (wireBytes.size > maxWireBytes) {
            return DecodeResult.Error("wire_payload_too_large(${wireBytes.size}>$maxWireBytes)")
        }
        val rawBytes = runCatching { gunzipBounded(wireBytes, maxRawBytes) }
            .getOrElse { error ->
                val message = error.message
                return if (message == "raw_payload_too_large") {
                    DecodeResult.Error("raw_payload_too_large(>$maxRawBytes)")
                } else {
                    DecodeResult.Error("decompress_failed:${error.javaClass.simpleName}")
                }
            }
        val payload = runCatching {
            json.decodeFromString(
                SystemUiLyricDiagnosticBuffer.DiagnosticsPayload.serializer(),
                rawBytes.decodeToString(),
            )
        }.getOrElse { error ->
            return DecodeResult.Error("decode_failed:${error.javaClass.simpleName}")
        }
        if (payload.schemaVersion != SystemUiLyricDiagnosticBuffer.SCHEMA_VERSION) {
            return DecodeResult.Error("unsupported_schema:${payload.schemaVersion}")
        }
        return DecodeResult.Ok(payload)
    }

    fun formatReportLines(payload: SystemUiLyricDiagnosticBuffer.DiagnosticsPayload): List<String> {
        val lines = ArrayList<String>(payload.events.size + 32)
        val snap = payload.snapshot
        lines += "[Meta] schema=${payload.schemaVersion}, pid=${snap.pid}, uid=${snap.uid}, " +
            "versionCode=${snap.versionCode}, gen=${snap.generationId}, epoch=${snap.runtimeEpoch}, " +
            "capturedAtMs=${snap.capturedAtElapsedMs}, ring=${payload.events.size}/${payload.ringCapacity}, " +
            "totalRecorded=${payload.totalRecordedEvents}, wrapped=${payload.ringWrappedCount}, " +
            "truncated=${payload.truncated}"
        lines += "[State/Central] prepared=${snap.centralPrepared}, active=${snap.centralActive}, " +
            "mode=${snap.centralMode}, subscriberConnected=${snap.subscriberConnected}, " +
            "providerPkg=${snap.activeProviderPackage}, playerPkg=${snap.activePlayerPackage}, " +
            "setSongCount=${snap.setSongReceivedCount}, lastSetSongAtMs=${snap.lastSetSongAtElapsedMs ?: "not_received"}, " +
            "directSongCount=${snap.directSongReceivedCount}, lastDirectSongAtMs=${snap.lastDirectSongAtElapsedMs ?: "not_received"}"
        lines += "[State/Audio] conflict=${snap.audioConflict}, reason=${snap.audioConflictReason}, " +
            "suppressed=${snap.audioSuppressed}, suppressedPlayers=${snap.audioSuppressedPlayers}"
        lines += "[State/AnchorGate] anchorPkg=${snap.anchorPackage}, trackRef=${snap.anchorTrackRef}, " +
            "durationMs=${snap.anchorDurationMs}, usable=${snap.anchorUsable}, playing=${snap.anchorPlaying}, " +
            "gateBlocked=${snap.gateBlocked}, gateReason=${snap.gateReason}"
        lines += "[State/SaltFallback] sourceId=${snap.sourceId}, state=${snap.saltFallbackState}, " +
            "reason=${snap.saltFallbackReason.ifBlank { "none" }}, trackRef=${snap.saltFallbackTrackRef}, " +
            "lines=${snap.saltFallbackLines}"
        lines += "[State/Timeline] activeSource=${snap.timelineActiveSource}, " +
            "lastDecision=${snap.timelineLastDecision}, lastReason=${snap.timelineLastReason.ifBlank { "none" }}, " +
            "appliedTrackRef=${snap.timelineAppliedTrackRef}, pendingTrackRef=${snap.timelinePendingTrackRef}, " +
            "deferredSameTrack=${snap.timelineDeferredSameTrack}, renderedPlaying=${snap.timelineRenderedPlaying}"
        lines += "[State/Bridge] hasSong=${snap.bridgeHasSong}, pkg=${snap.bridgePackage}, " +
            "trackRef=${snap.bridgeTrackRef}, lines=${snap.bridgeLines}, nonBlank=${snap.bridgeNonBlankLines}, " +
            "durationMs=${snap.bridgeDurationMs}, playing=${snap.bridgePlaying}, textMode=${snap.bridgeTextMode}, " +
            "interlude=${snap.bridgeInterlude}, interludeType=${snap.bridgeInterludeType}, " +
            "songVersion=${snap.bridgeSongVersion}, version=${snap.bridgeVersion}"
        lines += "[State/Island] enabled=${snap.islandEnabled}, runtimeMode=${snap.lyricRuntimeMode}, " +
            "lyricMode=${snap.lyricMode}, playbackActive=${snap.islandPlaybackActive}, " +
            "pureMusicMode=${snap.islandPureMusicMode}, pureMusicActive=${snap.islandPureMusicActive}, " +
            "lastState=${snap.islandLastState}, lastReason=${snap.islandLastReason.ifBlank { "none" }}, " +
            "attachedViews=${snap.islandAttachedViews}, injectedViews=${snap.islandInjectedViews}, " +
            "firstPartyUnavailable=${snap.lyricsAvailabilityFirstPartyReported}, " +
            "finalUnavailable=${snap.lyricsAvailabilityFinalUnavailable}"

        val incident = payload.retainedIncident
        if (incident == null) {
            lines += "[RetainedEmptyIncident] none"
        } else {
            lines += "[RetainedEmptyIncident] trigger=${incident.trigger}, detail=${incident.triggerDetail}, " +
                "atMs=${incident.triggeredAtElapsedMs}, trackRef=${incident.trackRef}, playerPkg=${incident.playerPkg}, " +
                "preCount=${incident.preEvents.size}, postCount=${incident.postEvents.size}, " +
                "postDropped=${incident.postEventsDropped}"
            val trig = incident.snapshotAtTrigger
            lines += "[IncidentSnapshot] centralActive=${trig.centralActive}, setSongCount=${trig.setSongReceivedCount}, " +
                "audioConflict=${trig.audioConflict}, audioSuppressed=${trig.audioSuppressed}, " +
                "anchorTrackRef=${trig.anchorTrackRef}, anchorPlaying=${trig.anchorPlaying}, " +
                "gateBlocked=${trig.gateBlocked}, timelineDecision=${trig.timelineLastDecision}, " +
                "bridgeHasSong=${trig.bridgeHasSong}, bridgeLines=${trig.bridgeLines}, " +
                "bridgeNonBlank=${trig.bridgeNonBlankLines}, bridgePlaying=${trig.bridgePlaying}, " +
                "bridgeInterlude=${trig.bridgeInterlude}, islandPlayback=${trig.islandPlaybackActive}, " +
                "pureMusicActive=${trig.islandPureMusicActive}"
            incident.preEvents.forEach { lines += formatEventLine("IncidentPre", it) }
            incident.postEvents.forEach { lines += formatEventLine("IncidentPost", it) }
        }

        if (payload.events.isEmpty()) {
            lines += "[EventRing] empty"
        } else {
            lines += "[EventRing] count=${payload.events.size}"
            payload.events.forEach { lines += formatEventLine("Event", it) }
        }
        return lines
    }

    private fun formatEventLine(prefix: String, event: SystemUiLyricDiagnosticBuffer.DiagnosticEvent): String =
        buildString {
            append('[').append(prefix).append("] ")
            append("seq=").append(event.seq)
            append(" t=").append(event.elapsedMs)
            append(" ep=").append(event.epoch)
            append(" ").append(event.stage).append('/').append(event.event)
            if (event.reason.isNotBlank()) append(" reason=").append(event.reason)
            if (event.playerPkg.isNotBlank()) append(" player=").append(event.playerPkg)
            if (event.providerPkg.isNotBlank()) append(" provider=").append(event.providerPkg)
            if (event.trackRef.isNotBlank()) append(" track=").append(event.trackRef)
            event.lines?.let { append(" lines=").append(it) }
            event.nonBlankLines?.let { append(" nonBlank=").append(it) }
            event.durationMs?.let { append(" durMs=").append(it) }
            event.playing?.let { append(" playing=").append(it) }
            if (event.extra.isNotEmpty()) {
                event.extra.forEach { (k, v) ->
                    append(' ').append(k).append('=').append(v)
                }
            }
        }

    fun resolvePackageUid(context: Context, packageName: String): Int =
        runCatching { context.packageManager.getApplicationInfo(packageName, 0).uid }.getOrDefault(-1)

    private fun gzip(raw: ByteArray): ByteArray = ByteArrayOutputStream().use { out ->
        GZIPOutputStream(out).use { gz -> gz.write(raw) }
        out.toByteArray()
    }

    private fun gunzipBounded(compressed: ByteArray, maxRawBytes: Int): ByteArray {
        val buffer = ByteArray(4096)
        val out = ByteArrayOutputStream()
        GZIPInputStream(compressed.inputStream()).use { gz ->
            var total = 0
            while (true) {
                val read = gz.read(buffer)
                if (read < 0) break
                total += read
                if (total > maxRawBytes) {
                    throw IllegalStateException("raw_payload_too_large")
                }
                out.write(buffer, 0, read)
            }
        }
        return out.toByteArray()
    }
}
