/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.source

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.common.lyric.LyricInfoDiagnosis
import com.juren233.hyperlyricsenhanced.common.lyric.LyricInfoParseResult
import com.juren233.hyperlyricsenhanced.common.lyric.LyricInfoParser
import com.juren233.hyperlyricsenhanced.lyric.source.LyricSink
import com.juren233.hyperlyricsenhanced.lyric.source.LyricSource
import com.juren233.hyperlyricsenhanced.lyric.source.TimelineContent
import com.juren233.hyperlyricsenhanced.root.timeline.SystemMediaPlaybackAnchor
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger
import com.juren233.hyperlyricsenhanced.root.utils.RuntimeResourceCleanup
import com.juren233.hyperlyricsenhanced.root.utils.RuntimeResourceCleanupException
import com.juren233.hyperlyricsenhanced.timeline.model.TrackIdentity
import java.util.concurrent.ConcurrentHashMap

/** 从 MediaMetadata 的 lyricInfo 字段生产完整歌词内容，不参与播放时钟与逐行滚动。 */
class LyricInfoSource(private val context: Context) : LyricSource {

    override val id = "lyricinfo"
    override val displayName = "LyricInfo"

    private val manager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
    private val trackedControllers = ConcurrentHashMap<MediaController, MediaController.Callback>()
    @Volatile
    private var sink: LyricSink? = null
    @Volatile
    private var generation = 0L
    private var starting = false
    private var cleanupFailure: RuntimeResourceCleanupException? = null
    private var activeController: MediaController? = null
    private val publisherState = LyricInfoPublisherState(id)

    private var sessionListener: MediaSessionManager.OnActiveSessionsChangedListener? = null

    override fun isAvailable() = true

    override fun start(sink: LyricSink) {
        cleanupFailure?.let { throw it }
        if (this.sink != null || sessionListener != null) stop()
        this.sink = sink
        val currentGeneration = ++generation
        val sessions = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            if (generation == currentGeneration && this.sink != null) onActiveSessionsChanged(controllers)
        }
        sessionListener = sessions
        starting = true
        try {
            manager.addOnActiveSessionsChangedListener(sessions, null)
            onActiveSessionsChanged(manager.getActiveSessions(null))
            HookLogger.i(TAG, "数据源已启动")
        } catch (error: Throwable) {
            HookLogger.e(TAG, "数据源启动失败", error)
            throw error
        } finally {
            starting = false
        }
    }

    override fun stop() {
        val previousSink = sink
        val previousSessions = sessionListener
        val previousControllers = trackedControllers.toMap()
        generation++
        sink = null
        sessionListener = null
        trackedControllers.clear()
        clearSelection()
        val cleanup = RuntimeResourceCleanup()
        cleanup.attempt("previous lyricInfo cleanup") { cleanupFailure?.let { throw it } }
        cleanup.attempt("lyricInfo session listener") {
            previousSessions?.let(manager::removeOnActiveSessionsChangedListener)
        }
        previousControllers.forEach { (controller, callback) ->
            cleanup.attempt("lyricInfo controller callback") { controller.unregisterCallback(callback) }
        }
        cleanup.attempt("lyricInfo sink") { previousSink?.onStop() }
        cleanupFailure = cleanup.failureOrNull()
        cleanupFailure?.let { throw it }
    }

    private fun onActiveSessionsChanged(controllers: List<MediaController>?) {
        if (sink == null) return
        val currentGeneration = generation
        controllers ?: return
        val currentSessions = controllers.toSet()
        trackedControllers.keys.filter { it !in currentSessions }.forEach { dead ->
            trackedControllers[dead]?.let { callback ->
                runCatching { dead.unregisterCallback(callback) }
                    .onSuccess { trackedControllers.remove(dead, callback) }
            }
        }
        val activeToken = activeController?.sessionToken
        if (activeToken != null && controllers.none { it.sessionToken == activeToken }) {
            sink?.onStop()
            clearSelection()
        }
        controllers.forEach { controller ->
            if (trackedControllers.containsKey(controller)) return@forEach
            val callback = object : MediaController.Callback() {
                private fun isCurrent() = generation == currentGeneration &&
                    sink != null && trackedControllers[controller] === this

                override fun onMetadataChanged(metadata: MediaMetadata?) {
                    if (isCurrent()) publish(controller, metadata)
                }
                override fun onSessionDestroyed() {
                    if (isCurrent()) onActiveSessionsChanged(manager.getActiveSessions(null))
                }
            }
            trackedControllers[controller] = callback
            runCatching {
                controller.registerCallback(callback)
                publish(controller, controller.metadata)
            }.onFailure {
                if (starting) throw it
                HookLogger.w(TAG, "媒体会话回调注册失败", it)
            }
        }
    }

    private fun publish(controller: MediaController, metadata: MediaMetadata?) {
        val currentSink = sink ?: return
        metadata ?: return
        val packageName = controller.packageName ?: return
        val raw = LyricInfoParser.extractRaw(metadata)
        val outcome = publisherState.publish(
            sessionKey = controller.sessionToken,
            raw = raw,
            sink = currentSink,
            includePreview = BuildConfig.DEBUG,
            trackProvider = {
                SystemMediaPlaybackAnchor.buildTrackIdentity(
                    packageName,
                    metadata,
                    runCatching { controller.playbackState }.getOrNull(),
                )
            },
            onDiagnosis = { if (BuildConfig.DEBUG) logDiagnosis(it) },
        )
        when (outcome) {
            is LyricInfoPublishOutcome.Published -> {
                activeController = controller
                HookLogger.d(TAG, "完整歌词已提交: song=${outcome.track.title}, lines=${outcome.lineCount}")
            }
            LyricInfoPublishOutcome.Stopped -> {
                activeController = null
                HookLogger.d(TAG, "歌词已清除: package=$packageName")
            }
            LyricInfoPublishOutcome.Unchanged,
            LyricInfoPublishOutcome.Ignored -> Unit
        }
    }

    private fun clearSelection() {
        publisherState.clear()
        activeController = null
    }

    private fun logDiagnosis(diagnosis: LyricInfoDiagnosis) {
        HookLogger.d(
            TAG,
            "songName=${diagnosis.songName} | artist=${diagnosis.artist} | album=${diagnosis.album} | " +
                "songId=${diagnosis.songId} | songMid=${diagnosis.songMid} | format=${diagnosis.format} | " +
                "lyric=${diagnosis.lyricLength} | rawLyric=${diagnosis.rawLyricLength} | " +
                "translation=${diagnosis.translationLength} | roma=${diagnosis.romaLength}"
        )
    }

    private companion object {
        const val TAG = "LyricInfoSource"
    }
}

internal sealed interface LyricInfoPublishOutcome {
    data class Published(val track: TrackIdentity, val lineCount: Int) : LyricInfoPublishOutcome
    data object Stopped : LyricInfoPublishOutcome
    data object Unchanged : LyricInfoPublishOutcome
    data object Ignored : LyricInfoPublishOutcome
}

/**
 * 纯 JVM 可测的 LyricInfo 发布状态机：
 * - 以 sessionKey（MediaSession.Token）隔离同包多会话；
 * - 区分 Missing / PendingPlaceholder / MalformedOrUnsupported / Valid，避免损坏 JSON 误清屏；
 * - 基于 (sessionKey, track.normalizedKey(), raw) 精确去重，不依赖 32 位 hashCode()。
 */
internal class LyricInfoPublisherState(
    private val sourceId: String = "lyricinfo",
) {
    private var activeSessionKey: Any? = null
    private var activeTrackKey: String? = null
    private var lastPublishedRaw: String? = null

    private var pendingSessionKey: Any? = null
    private var pendingTrackKey: String? = null
    private var pendingRaw: String? = null

    fun publish(
        sessionKey: Any,
        raw: String?,
        sink: LyricSink,
        trackProvider: () -> TrackIdentity,
        includePreview: Boolean = false,
        onDiagnosis: (LyricInfoDiagnosis) -> Unit = {},
        resultParser: (json: String, fallbackTitle: String, fallbackArtist: String, includePreview: Boolean) -> LyricInfoParseResult =
            LyricInfoParser::parseResult,
    ): LyricInfoPublishOutcome {
        if (raw.isNullOrBlank()) {
            return if (sessionKey == activeSessionKey) {
                sink.onStop()
                clear()
                LyricInfoPublishOutcome.Stopped
            } else {
                LyricInfoPublishOutcome.Ignored
            }
        }

        val track = trackProvider()
        val stableTrackKey = track.normalizedKey()

        if (sessionKey == activeSessionKey &&
            stableTrackKey == activeTrackKey &&
            raw == lastPublishedRaw
        ) {
            return LyricInfoPublishOutcome.Unchanged
        }
        // 同包另一会话镜像同一曲目相同原文时，不得抢夺活跃会话归属权。
        if (activeSessionKey != null &&
            sessionKey != activeSessionKey &&
            stableTrackKey == activeTrackKey &&
            raw == lastPublishedRaw
        ) {
            return LyricInfoPublishOutcome.Ignored
        }
        if (activeSessionKey == null &&
            sessionKey == pendingSessionKey &&
            stableTrackKey == pendingTrackKey &&
            raw == pendingRaw
        ) {
            return LyricInfoPublishOutcome.Ignored
        }

        val parsed = resultParser(raw, track.displayTitle, track.displayArtist, includePreview)
        return when (parsed) {
            is LyricInfoParseResult.PendingPlaceholder -> {
                onDiagnosis(parsed.diagnosis)
                if (sessionKey == activeSessionKey) {
                    sink.onStop()
                    clear()
                    pendingSessionKey = sessionKey
                    pendingTrackKey = stableTrackKey
                    pendingRaw = raw
                    LyricInfoPublishOutcome.Stopped
                } else {
                    if (activeSessionKey == null) {
                        pendingSessionKey = sessionKey
                        pendingTrackKey = stableTrackKey
                        pendingRaw = raw
                    }
                    LyricInfoPublishOutcome.Ignored
                }
            }
            is LyricInfoParseResult.MalformedOrUnsupported -> {
                parsed.diagnosis?.let(onDiagnosis)
                // 非法/截断 JSON 或无法解析任何有效歌词行时，静默忽略，不清屏。
                LyricInfoPublishOutcome.Ignored
            }
            is LyricInfoParseResult.Valid -> {
                onDiagnosis(parsed.diagnosis)
                activeSessionKey = sessionKey
                activeTrackKey = stableTrackKey
                lastPublishedRaw = raw
                pendingSessionKey = null
                pendingTrackKey = null
                pendingRaw = null
                sink.onTimelineContent(
                    TimelineContent(
                        sourceId = sourceId,
                        track = track,
                        song = parsed.song,
                        strictIdentity = true,
                    )
                )
                LyricInfoPublishOutcome.Published(
                    track = track,
                    lineCount = parsed.song.lyrics!!.size,
                )
            }
        }
    }

    fun clear() {
        activeSessionKey = null
        activeTrackKey = null
        lastPublishedRaw = null
        pendingSessionKey = null
        pendingTrackKey = null
        pendingRaw = null
    }
}
