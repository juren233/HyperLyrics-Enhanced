/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.timeline

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.common.IslandMusicAppCatalog
import com.juren233.hyperlyricsenhanced.common.media.MediaMetadataHelper
import com.juren233.hyperlyricsenhanced.common.media.MediaSessionMetadataAdapter
import com.juren233.hyperlyricsenhanced.common.media.MediaSessionMetadataSanitizer
import com.juren233.hyperlyricsenhanced.common.media.SanitizedTrack
import com.juren233.hyperlyricsenhanced.root.diagnostics.SystemUiLyricDiagnostics
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger
import com.juren233.hyperlyricsenhanced.root.utils.RuntimeResourceCleanup
import com.juren233.hyperlyricsenhanced.root.utils.RuntimeCallbackGate
import com.juren233.hyperlyricsenhanced.root.utils.RuntimeResourceCleanupException
import com.juren233.hyperlyricsenhanced.timeline.model.TrackIdentity
import com.juren233.hyperlyricsenhanced.contract.PlaybackStateActivityPolicy
import java.util.concurrent.ConcurrentHashMap

/**
 * SystemUI 进程的播放锚点权威（实施计划 5.2）。
 *
 * - 位置真值只来自公开 [MediaController.PlaybackState]（lastPositionUpdateTime 外推复用
 *   [MediaMetadataHelper.estimatePlaybackPosition]）；不把 MediaData.isPlaying 当位置真值。
 * - 媒体身份规范化与应用进程 MetadataSource 完全一致（title 取首个非空行 + trim，
 *   组合键规则同 MediaSongIdentity），保证快照 track 与锚点 track 可严格比对。
 * - 会话选择：优先 STATE_PLAYING；同 token 不抖动切换；轮询兜底覆盖 MIUI 回调丢失。
 * - session 切换或身份变化 → [Listener.onTrackChanged]，消费方据此清除旧快照资格。
 */
class SystemMediaPlaybackAnchor(
    context: Context,
    private val mainHandler: Handler = Handler(Looper.getMainLooper()),
) {

    data class Anchor(
        val positionMs: Long,
        val elapsedRealtimeMs: Long,
        val speed: Float,
        val isPlaying: Boolean,
        val stateUpdatedAtMs: Long,
    )

    interface Listener {
        /** 媒体身份变化（含会话清空为 null）。 */
        fun onTrackChanged(track: TrackIdentity?)

        /** 播放/暂停状态翻转。 */
        fun onPlaybackStateChanged(isPlaying: Boolean)

        /**
         * 同一曲目的展示信息刷新（normalizedKey 不变，title/artist 等变化）。
         * 典型场景：Apple Music 原名恢复后重新发布元数据。消费方只更新展示文本，
         * 不得清空已应用的时间轴。
         */
        fun onTrackMetadataRefreshed(track: TrackIdentity) {}

        /** 与是否推进时钟分开：暂停仍是有效会话，停止/错误/消失则作废。 */
        fun onSessionValidityChanged(usable: Boolean) {}
    }

    @Volatile
    var currentTrack: TrackIdentity? = null
        private set

    @Volatile
    private var currentAnchor: Anchor? = null

    @Volatile
    var sessionUsable: Boolean = false
        private set

    @Volatile
    private var playbackActive: Boolean = false

    @Volatile
    private var timelineAdvancing: Boolean = false

    /** 当前是否处于播放态（供渲染面调度参考）。 */
    val playing: Boolean
        get() = timelineAdvancing

    private val appContext = context.applicationContext
    private val manager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager

    /** 真实发声跟踪（播放器事件流，与 AOSP 按键仲裁器同源）；选择策略另行分层。 */
    private val audioTracker = AudioPlaybackActivityTracker(mainHandler)

    /** 包名 → uid 缓存，把会话与逐 uid 发声簿记对齐。 */
    private val sessionUids = ConcurrentHashMap<String, Int>()
    private val trackedControllers = ConcurrentHashMap<MediaController, MediaController.Callback>()
    @Volatile
    private var activeController: MediaController? = null

    /**
     * 每个会话最近一次转入播放的时刻（识别"新近起播"的让位信号）。
     * 锚点只在主线程刷新会话，轮询与回调都会更新这两个表。
     */
    private val playStartedAtMs = ConcurrentHashMap<MediaSession.Token, Long>()

    /** 每个会话上次观测到的状态；轮询也能识别起播翻转（MIUI 回调丢失的兜底）。 */
    private val lastObservedState = ConcurrentHashMap<MediaSession.Token, Int>()

    private val listeners =
        java.util.concurrent.CopyOnWriteArrayList<Listener>()

    fun addListener(listener: Listener) {
        listeners.addIfAbsent(listener)
    }

    fun removeListener(listener: Listener) {
        listeners.remove(listener)
    }

    private val callbackGate = RuntimeCallbackGate()
    private val running get() = callbackGate.active
    private var generation: Any? = null
    private val callbackToken = Any()
    private var pollRunnable: Runnable? = null
    private var sessionListener: MediaSessionManager.OnActiveSessionsChangedListener? = null
    private var audioListener: AudioPlaybackActivityTracker.Listener? = null
    private var cleanupFailure: RuntimeResourceCleanupException? = null

    private fun isCurrent(expectedGeneration: Any?): Boolean = callbackGate.isCurrent(expectedGeneration)

    private fun postCurrent(expectedGeneration: Any?, action: () -> Unit) {
        if (!isCurrent(expectedGeneration)) return
        mainHandler.postAtTime(
            callbackGate.guard(expectedGeneration, action),
            callbackToken,
            SystemClock.uptimeMillis(),
        )
    }

    fun start(listener: Listener) {
        cleanupFailure?.let { throw it }
        addListener(listener)
        if (running) return
        val currentGeneration = callbackGate.begin()
        generation = currentGeneration
        val sessions = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            postCurrent(currentGeneration) { refreshControllers(controllers, currentGeneration) }
        }
        sessionListener = sessions
        // Registration failures must reach the startup transaction, which owns rollback.
        manager.addOnActiveSessionsChangedListener(sessions, null)
        val audio = object : AudioPlaybackActivityTracker.Listener {
            override fun onAudibleUidsChanged() {
                postCurrent(currentGeneration) { refreshControllers(expectedGeneration = currentGeneration) }
            }
        }
        audioListener = audio
        audioTracker.addListener(audio)
        audioTracker.start(appContext)
        refreshControllers(expectedGeneration = currentGeneration)
        val poll = object : Runnable {
            override fun run() {
                if (!isCurrent(currentGeneration)) return
                refreshControllers(expectedGeneration = currentGeneration)
                if (isCurrent(currentGeneration)) mainHandler.postDelayed(this, POLL_INTERVAL_MS)
            }
        }
        pollRunnable = poll
        mainHandler.postDelayed(poll, POLL_INTERVAL_MS)
    }

    fun stop() {
        callbackGate.invalidate()
        generation = null
        val previousPoll = pollRunnable
        val previousSessions = sessionListener
        val previousAudio = audioListener
        val previousControllers = trackedControllers.toMap()
        pollRunnable = null
        sessionListener = null
        audioListener = null
        trackedControllers.clear()
        listeners.clear()
        val cleanup = RuntimeResourceCleanup()
        cleanup.attempt("previous anchor cleanup") { cleanupFailure?.let { throw it } }
        cleanup.attempt("anchor queued callbacks") { mainHandler.removeCallbacksAndMessages(callbackToken) }
        cleanup.attempt("anchor poll") { previousPoll?.let(mainHandler::removeCallbacks) }
        cleanup.attempt("anchor session listener") {
            previousSessions?.let(manager::removeOnActiveSessionsChangedListener)
        }
        previousControllers.forEach { (controller, callback) ->
            cleanup.attempt("anchor controller callback") { controller.unregisterCallback(callback) }
        }
        cleanup.attempt("anchor audio listener") { previousAudio?.let(audioTracker::removeListener) }
        cleanup.attempt("audio tracker") { audioTracker.stop() }
        sessionUids.clear()
        activeController = null
        currentAnchor = null
        sessionUsable = false
        currentTrack = null
        playbackActive = false
        timelineAdvancing = false
        playStartedAtMs.clear()
        lastObservedState.clear()
        MediaSessionMetadataAdapter.resetProcessState()
        cleanupFailure = cleanup.failureOrNull()
        cleanupFailure?.let { throw it }
    }

    /** 当前锚点（回调/轮询最近一次采样）。 */
    fun anchor(): Anchor? = currentAnchor

    /** 按单调时钟外推当前位置；无锚点返回 null。 */
    fun estimatedPosition(nowElapsedMs: Long = SystemClock.elapsedRealtime()): Long? {
        val anchor = currentAnchor ?: return null
        if (!anchor.isPlaying) return anchor.positionMs
        val elapsed = (nowElapsedMs - anchor.elapsedRealtimeMs).coerceAtLeast(0L)
        return (anchor.positionMs + elapsed * anchor.speed).toLong()
    }

    private fun refreshControllers(
        explicit: List<MediaController>? = null,
        expectedGeneration: Any? = generation,
    ) {
        if (!isCurrent(expectedGeneration)) return
        val controllers = explicit ?: runCatching { manager.getActiveSessions(null) }.getOrNull() ?: return
        synchronized(this) {
            if (!isCurrent(expectedGeneration)) return
            // 清理消失的会话。
            val current = controllers.toSet()
            trackedControllers.keys.filter { it !in current }.forEach { dead ->
                trackedControllers[dead]?.let { cb ->
                    runCatching { dead.unregisterCallback(cb) }.onSuccess { trackedControllers.remove(dead, cb) }
                }
            }
            // 注册新会话回调。
            for (controller in controllers) {
                if (!trackedControllers.containsKey(controller)) {
                    val callback = object : MediaController.Callback() {
                        override fun onPlaybackStateChanged(state: PlaybackState?) {
                            val callback = this
                            postCurrent(expectedGeneration) {
                                if (trackedControllers[controller] !== callback) return@postCurrent
                                if (controller.sessionToken == activeController?.sessionToken) {
                                    sampleController(controller)
                                } else if (state?.state == PlaybackState.STATE_PLAYING) {
                                    // 其他会话起播：立即重新评估，换 app 播放即时切换。
                                    refreshControllers(expectedGeneration = expectedGeneration)
                                }
                            }
                        }

                        override fun onMetadataChanged(metadata: MediaMetadata?) {
                            val callback = this
                            postCurrent(expectedGeneration) {
                                if (trackedControllers[controller] === callback &&
                                    controller.sessionToken == activeController?.sessionToken
                                ) sampleController(controller)
                            }
                        }
                    }
                    trackedControllers[controller] = callback
                    runCatching { controller.registerCallback(callback) }
                }
            }

            // 起播跟踪：转入播放（或首次观测到就在播放）记为现在；一直播着的会话
            // 保持原始起播时刻，随时间推移自然过期为"非新近"。
            val now = SystemClock.elapsedRealtime()
            val aliveTokens = HashSet<MediaSession.Token>()
            for (controller in controllers) {
                val token = controller.sessionToken
                aliveTokens.add(token)
                val state = runCatching { controller.playbackState?.state }.getOrNull()
                if (state != null) {
                    if (state == PlaybackState.STATE_PLAYING &&
                        lastObservedState[token] != PlaybackState.STATE_PLAYING
                    ) {
                        playStartedAtMs[token] = now
                    }
                    lastObservedState[token] = state
                }
            }
            playStartedAtMs.keys.retainAll(aliveTokens)
            lastObservedState.keys.retainAll(aliveTokens)

            // 会话选择：音频真值策略（发声排序×音乐目录×静默超时）先行；音频层裁决不了
            // （跟踪不可用/目录内无人发声）时回退纯会话规则：持有且播放中→保持；持有但
            // 非播放→仅当其他会话新近起播才让位；无持有→优先播放中再退回首会话。
            val preferred = selectController(controllers, now)
            if (preferred?.sessionToken != activeController?.sessionToken) {
                activeController = preferred
                if (BuildConfig.DEBUG) {
                    HookLogger.d(TAG, "活动会话切换: pkg=${preferred?.packageName}")
                }
                SystemUiLyricDiagnostics.record(
                    stage = "anchor",
                    event = "anchor_session_selected",
                    playerPkg = preferred?.packageName.orEmpty(),
                    extra = { mapOf("sessions" to controllers.size.toString()) },
                )
                sampleController(preferred)
            } else {
                // 保持同一会话也要低频补采样（MIUI 息屏后可能不派发回调）。
                sampleController(preferred)
            }
        }
    }

    private fun sampleController(controller: MediaController?) {
        if (!running) return
        controller ?: run {
            // 会话全空：清除身份与锚点。
            if (currentTrack != null) {
                currentTrack = null
                currentAnchor = null
                SystemUiLyricDiagnostics.updateAnchorState(
                    pkg = null,
                    trackRef = "none",
                    durationMs = 0L,
                    usable = false,
                    playing = false,
                )
                SystemUiLyricDiagnostics.record("anchor", "anchor_cleared")
                listeners.forEach { it.onTrackChanged(null) }
            }
            timelineAdvancing = false
            publishSessionValidity(false)
            publishPlaybackActivity(false)
            return
        }
        val metadata = runCatching { controller.metadata }.getOrNull()
        val state = runCatching { controller.playbackState }.getOrNull()

        val track = metadata?.let { buildTrackIdentity(controller.packageName ?: "", it, state) }
        if (track?.normalizedKey() != currentTrack?.normalizedKey()) {
            currentTrack = track
            // 新会话/新曲目未采到自己的位置前，旧锚点绝不得被新内容沿用。
            currentAnchor = null
            HookLogger.i(TAG, "媒体身份变化: pkg=${track?.packageName}, title=${track?.title}")
            if (SystemUiLyricDiagnostics.enabled) {
                val trackRef = if (track == null) "none" else SystemUiLyricDiagnostics.resolveTrackRef(
                    packageName = track.packageName,
                    title = track.title,
                    artist = track.artist,
                    songId = null,
                    mediaId = track.mediaId,
                    trackToken = track.trackToken,
                )
                SystemUiLyricDiagnostics.updateAnchorState(
                    pkg = track?.packageName,
                    trackRef = trackRef,
                    durationMs = track?.durationMs ?: 0L,
                    usable = sessionUsable,
                    playing = playbackActive,
                )
                SystemUiLyricDiagnostics.record(
                    stage = "anchor",
                    event = "anchor_track_changed",
                    playerPkg = track?.packageName.orEmpty(),
                    trackRef = trackRef,
                    durationMs = track?.durationMs,
                    extra = { mapOf("polluted" to (track?.polluted == true).toString()) },
                )
            }
            listeners.forEach { it.onTrackChanged(track) }
        } else if (track != null && track != currentTrack) {
            // 同一曲（键不变）展示信息变化：如 Apple Music 原名恢复后重发元数据。
            // 键相同时 currentTrack 此前从未刷新，展示层会一直拿到旧标题。
            currentTrack = track
            if (BuildConfig.DEBUG) {
                HookLogger.d(
                    TAG,
                    "媒体展示信息刷新: pkg=${track.packageName}, title=${track.title}",
                )
            }
            listeners.forEach { it.onTrackMetadataRefreshed(track) }
        }

        val stateCode = state?.state
        val advancing = stateCode == PlaybackState.STATE_PLAYING
        timelineAdvancing = advancing
        val position = MediaMetadataHelper.estimatePlaybackPosition(state)
        if (position >= 0L) {
            currentAnchor = Anchor(
                positionMs = position,
                elapsedRealtimeMs = SystemClock.elapsedRealtime(),
                speed = state?.playbackSpeed ?: 1.0f,
                isPlaying = advancing,
                stateUpdatedAtMs = state?.lastPositionUpdateTime ?: 0L,
            )
        }
        // 播放面活动与时间轴推进必须分开：BUFFERING 保留歌词面，但
        // Anchor.isPlaying=false 使位置冻结。位置暂时不可用时也不得吞掉播放态。
        publishPlaybackActivity(PlaybackStateActivityPolicy.keepsSessionActive(stateCode))
        publishSessionValidity(
            track != null && (stateCode == PlaybackState.STATE_PLAYING ||
                stateCode == PlaybackState.STATE_PAUSED || stateCode == PlaybackState.STATE_BUFFERING)
        )
    }

    private fun publishSessionValidity(usable: Boolean) {
        if (sessionUsable == usable) return
        sessionUsable = usable
        if (SystemUiLyricDiagnostics.enabled) {
            val track = currentTrack
            val trackRef = if (track == null) "none" else SystemUiLyricDiagnostics.resolveTrackRef(
                packageName = track.packageName,
                title = track.title,
                artist = track.artist,
                songId = null,
                mediaId = track.mediaId,
                trackToken = track.trackToken,
            )
            SystemUiLyricDiagnostics.updateAnchorState(
                pkg = track?.packageName,
                trackRef = trackRef,
                durationMs = track?.durationMs ?: 0L,
                usable = usable,
                playing = playbackActive,
            )
            SystemUiLyricDiagnostics.record(
                stage = "anchor",
                event = "anchor_validity_changed",
                playerPkg = track?.packageName.orEmpty(),
                trackRef = trackRef,
                extra = { mapOf("usable" to usable.toString()) },
            )
        }
        listeners.forEach { it.onSessionValidityChanged(usable) }
    }

    private fun publishPlaybackActivity(active: Boolean) {
        if (!running) return
        if (active == playbackActive) return
        playbackActive = active
        if (SystemUiLyricDiagnostics.enabled) {
            val track = currentTrack
            val trackRef = if (track == null) "none" else SystemUiLyricDiagnostics.resolveTrackRef(
                packageName = track.packageName,
                title = track.title,
                artist = track.artist,
                songId = null,
                mediaId = track.mediaId,
                trackToken = track.trackToken,
            )
            SystemUiLyricDiagnostics.updateAnchorState(
                pkg = track?.packageName,
                trackRef = trackRef,
                durationMs = track?.durationMs ?: 0L,
                usable = sessionUsable,
                playing = active,
            )
            SystemUiLyricDiagnostics.record(
                stage = "anchor",
                event = "anchor_playback_changed",
                playerPkg = track?.packageName.orEmpty(),
                trackRef = trackRef,
                playing = active,
            )
        }
        listeners.forEach { it.onPlaybackStateChanged(active) }
    }

    /**
     * 会话选择入口：音频真值策略先行（发声排序×音乐目录×静默超时），其返回 null
     * （跟踪不可用/目录内无人发声）时回退既有纯会话规则，行为与升级前一致。
     */
    private fun selectController(controllers: List<MediaController>, nowMs: Long): MediaController? {
        val audibleSelection = if (audioTracker.available) {
            AudibleSessionSelectionPolicy.select(
                sessions = controllers,
                keyOf = { it.sessionToken },
                heldKey = activeController?.sessionToken,
                inMusicCatalog = { IslandMusicAppCatalog.isSupported(it.packageName) },
                audioAvailable = true,
                isAudible = { controller ->
                    uidOf(controller.packageName)?.let(audioTracker::isAudible) == true
                },
                lastAudibleAtMs = { controller ->
                    uidOf(controller.packageName)?.let(audioTracker::lastAudibleAt)
                },
                audioStartedAtMs = { controller ->
                    uidOf(controller.packageName)?.let(audioTracker::startedAt)
                },
                nowMs = nowMs,
                silentHoldYieldMs = SILENT_HOLD_YIELD_MS,
                freshStartWindowMs = PLAY_START_WINDOW_MS,
            )
        } else {
            null
        }
        audibleSelection?.let { return it.selected }
        return MediaSessionSelectionPolicy.select(
            sessions = controllers,
            keyOf = { it.sessionToken },
            heldKey = activeController?.sessionToken,
            isPlaying = { it.playbackState?.state == PlaybackState.STATE_PLAYING },
            playStartedAtMs = { controller -> playStartedAtMs[controller.sessionToken] },
            nowMs = nowMs,
            playStartWindowMs = PLAY_START_WINDOW_MS,
        ).selected
    }

    /** 包名 → uid 解析（含缓存）；不可解析的会话按「无音频信息」处理，不参与发声判定。 */
    private fun uidOf(packageName: String?): Int? {
        if (packageName == null) return null
        sessionUids[packageName]?.let { return it }
        val uid = runCatching {
            appContext.packageManager.getApplicationInfo(packageName, 0).uid
        }.getOrNull() ?: return null
        sessionUids[packageName] = uid
        return uid
    }

    companion object {
        private const val TAG = "SystemMediaAnchor"

        /** 轮询兜底：两次回调之间补采样（MIUI 息屏回调丢失的教训）。 */
        private const val POLL_INTERVAL_MS = 2_000L

        /**
         * "新近起播"窗口：其他会话转入播放后此时长内才构成让位信号。窗口只需覆盖
         * 轮询间隔(2s)与回调丢失的余量；长期在放的会话（投屏/后台视频）起播时刻
         * 远超窗口，持有会话缓冲期上报暂停时不会被它们挤走。
         */
        private const val PLAY_START_WINDOW_MS = 8_000L

        /**
         * 持有者连续不发声多久后让位给目录内仍在发声的会话。取宽以覆盖换曲间隙与
         * 缓冲误报暂停（2026-09-20 计时宽限否决教训）；音频真值下这只影响盲区交接的
         * 解锁延迟，正常 A→B 切换由「最近发声者胜」即时完成，不被此阈值拖慢。
         */
        private const val SILENT_HOLD_YIELD_MS = 15_000L

        /**
         * 与应用进程 MetadataSource.syncToGlobalData 完全一致的规范化：
         * title 取首个非空行并 trim（缺省 "Playing~"），artist/album 原样。
         * 两键不一致会导致快照身份匹配失败，禁止单侧调整。
         *
         * 例外：车载歌词污染证据成立时改用净化结果（见 [MediaSessionMetadataSanitizer]）；
         * 无证据的曲目与上述规则逐字段一致。
         */
        fun buildTrackIdentity(
            packageName: String,
            metadata: MediaMetadata,
            playbackState: PlaybackState? = null,
        ): TrackIdentity {
            val title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE)
                ?.lines()
                ?.firstOrNull { it.isNotBlank() }
                ?.trim()
                ?: "Playing~"
            val raw = TrackIdentity(
                packageName = packageName,
                mediaId = runCatching {
                    metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)
                }.getOrNull(),
                title = title,
                artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: "",
                album = metadata.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: "",
                durationMs = metadata.getLong(MediaMetadata.METADATA_KEY_DURATION),
            )
            // 车载歌词会把会话标题改成逐句漂移的歌词行、歌手改成「歌名-歌手」，酷狗还会在曲首补全
            // 专辑、取整时长。身份键因此只认净化器的曲目编号（见 TrackIdentity.trackToken）。
            // Apple Music 与净化器失败没有编号，沿用原有身份规则（见 processVerdict）。
            val verdict = MediaSessionMetadataAdapter.processVerdict(packageName, metadata, playbackState)
                ?: return raw
            val tracked = raw.copy(trackToken = verdict.trackToken)
            return when (verdict.status) {
                SanitizedTrack.Status.CLEAN -> tracked
                // 恢复发生在单曲中途：展示用的歌手变了，键由编号决定，不受影响。
                SanitizedTrack.Status.RECOVERED -> tracked.copy(
                    title = verdict.titleOr(raw.title),
                    artist = verdict.artistOr(raw.artist),
                )
                // 真实标题无法确定：身份保留单曲内稳定的原始歌手串，标题留空，展示交给已匹配的歌词内容。
                SanitizedTrack.Status.UNRESOLVED -> tracked.copy(
                    title = "",
                    artist = verdict.identityArtist,
                    polluted = true,
                )
            }
        }
    }
}
