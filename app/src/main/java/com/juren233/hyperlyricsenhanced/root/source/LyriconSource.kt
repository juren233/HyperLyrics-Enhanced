package com.juren233.hyperlyricsenhanced.root.source

import com.juren233.hyperlyricsenhanced.common.coroutines.ModuleDispatchers
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.root.diagnostics.SystemUiLyricDiagnostics
import com.juren233.hyperlyricsenhanced.root.utils.AppleMetadataFlowDiagnostics
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.root.island.IslandRuntimePreferenceReader
import com.juren233.hyperlyricsenhanced.common.lyric.AppleOriginalMetadataPolicy
import com.juren233.hyperlyricsenhanced.common.lyric.AppleMissingLyricsSourceInfo
import com.juren233.hyperlyricsenhanced.common.lyric.AppleMissingLyricsSourceMetadata
import com.juren233.hyperlyricsenhanced.common.lyric.AppleMissingLyricsSourceStatus
import com.juren233.hyperlyricsenhanced.common.lyric.ApplePronunciationVisibilityPolicy
import com.juren233.hyperlyricsenhanced.common.lyric.ChineseLyricsPolicy
import com.juren233.hyperlyricsenhanced.common.lyric.LyricMetadataKeys
import com.juren233.hyperlyricsenhanced.common.lyric.OnlineTranslationContentPolicy
import com.juren233.hyperlyricsenhanced.common.lyric.TraditionalLyricsSimplifier
import com.juren233.hyperlyricsenhanced.common.media.MediaMetadataHelper
import com.juren233.hyperlyricsenhanced.common.media.NextTrackMetadataCache
import com.juren233.hyperlyricsenhanced.common.media.StandbyAnimatedArtworkCache
import com.juren233.hyperlyricsenhanced.lyric.LrcLine
import com.juren233.hyperlyricsenhanced.lyric.model.Song as LocalSong
import com.juren233.hyperlyricsenhanced.lyric.model.lyricMetadataOf
import com.juren233.hyperlyricsenhanced.lyric.source.LyricSink
import com.juren233.hyperlyricsenhanced.lyric.source.LyricSource
import com.juren233.hyperlyricsenhanced.lyric.source.TimelineContent
import com.juren233.hyperlyricsenhanced.online.OnlineLyricTargeter
import com.juren233.hyperlyricsenhanced.online.OnlineTranslationSourcePreferences
import com.juren233.hyperlyricsenhanced.online.cache.OnlineLyricCacheUsage
import com.juren233.hyperlyricsenhanced.online.model.Source
import com.juren233.hyperlyricsenhanced.online.utils.ChineseUtils
import com.juren233.hyperlyricsenhanced.root.LyriconDataBridge
import com.juren233.hyperlyricsenhanced.root.island.renderer.BaseIslandRenderer
import com.juren233.hyperlyricsenhanced.root.utils.RuntimeCallbackDispatcher
import com.juren233.hyperlyricsenhanced.root.utils.RuntimeResourceCleanup
import com.juren233.hyperlyricsenhanced.root.utils.RuntimeResourceCleanupException
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger
import com.juren233.hyperlyricsenhanced.root.utils.MediaCardDiagnosticLogger
import com.juren233.hyperlyricsenhanced.timeline.model.TrackIdentity
import io.github.proify.lyricon.central.CentralRuntime
import com.juren233.hyperlyricsenhanced.contract.AppleDirectBridgeContract
import io.github.proify.lyricon.lyric.model.Song as LyriconSong
import io.github.proify.lyricon.subscriber.ActivePlayerListener
import io.github.proify.lyricon.subscriber.ConnectionListener
import io.github.proify.lyricon.subscriber.LyriconFactory
import io.github.proify.lyricon.subscriber.LyriconSubscriber
import io.github.proify.lyricon.subscriber.ProviderInfo
import com.juren233.hyperlyricsenhanced.root.island.IslandCoverSourceLogo
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

class LyriconSource : LyricSource {

    companion object {
        internal const val TAG = "LyriconSource"
        internal const val APPLE_MUSIC_PACKAGE = "com.apple.android.music"
        internal const val BUILT_IN_PROVIDER_PACKAGE = "com.juren233.hyperlyricsenhanced"
        internal const val APPLE_LYRICS_GRACE_MS = 5_000L
        private const val SALT_LOCAL_LYRICS_GRACE_MS = 3_000L
        private const val APPLE_MEDIA_MONITOR_INTERVAL_MS = 1_000L
        private const val SAME_TRACK_DURATION_TOLERANCE_MS = 2_000L
        internal const val TIMING_DIAGNOSTIC_INTERVAL_MS = 5_000L
        internal const val SOURCE_SWITCH_DIAGNOSTIC_WINDOW_MS = 20_000L
        internal const val APPLE_NATIVE_LYRICS_SOURCE = "APPLE"
        private const val PRONUNCIATION_DIAGNOSTIC_TAG = "ApplePronunciationDiag"
        private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    }

    internal fun LyriconSong.toLocalSong(): LocalSong {
        val jsonString = json.encodeToString(this)
        return json.decodeFromString(jsonString)
    }

    override val id = "lyricon"
    override val providesLyricClock = true
    override val displayName = "Lyricon"

    @Volatile
    internal var sink: LyricSink? = null
    internal var app: Application? = null
    @Volatile
    internal var subscriber: LyriconSubscriber? = null

    internal var centralSubscriptionEnabled = true
        private set

    internal fun configureCentralSubscription(enabled: Boolean) {
        check(subscriber == null && directBridge == null) { "Stop the lyric source before changing its connection mode" }
        centralSubscriptionEnabled = enabled
    }

    @Volatile
    private var centralCallbackGeneration = 0L

    private val acceptsCentralCallbacks: Boolean
        get() = centralSubscriptionEnabled && subscriber != null && sink != null

    internal var activeProviderPackageName: String? = null
    @Volatile
    internal var activeCentralPlayerPackageName: String? = null
    internal var activeProviderDelayMs: Int = RootConstants.DEFAULT_HOOK_LYRICON_PROVIDER_DELAY
    internal var prefs: android.content.SharedPreferences? = null
    internal var onCentralConnected: (() -> Unit)? = null
    internal var onCentralConnectTimeout: (() -> Unit)? = null
    internal var directBridge: AppleMusicDirectBridge? = null
    private var cleanupFailure: RuntimeResourceCleanupException? = null
    internal val loggedPlayerVersionSnapshots = ConcurrentHashMap.newKeySet<String>()
    internal val mainHandler = Handler(Looper.getMainLooper())
    internal val fallbackScope = CoroutineScope(SupervisorJob() + ModuleDispatchers.IO)
    internal val fallbackRequestMutex = Mutex()
    internal val publication = LyriconPublication()
    internal val currentAppleSong get() = publication.currentAppleSong
    internal val currentAppleNativeSong get() = publication.currentAppleNativeSong
    internal val currentAppleHasNativeLyrics get() = publication.currentAppleHasNativeLyrics
    internal val currentPublishedAppleSong get() = publication.currentPublishedAppleSong
    internal val currentPublishedAppleOnlineTranslationMatched get() = publication.currentPublishedAppleOnlineTranslationMatched
    internal val currentThirdPartySong get() = publication.currentThirdPartySong
    internal val currentPublishedThirdPartySong get() = publication.currentPublishedThirdPartySong
    internal val fallbackSongActive get() = publication.fallbackSongActive
    internal val thirdPartyFallbackSongActive get() = publication.thirdPartyFallbackSongActive
    internal val onlineMatchedTranslationActive get() = publication.onlineMatchedTranslationActive
    internal val confirmedLyricsSourceSelection get() = publication.confirmedLyricsSourceSelection
    internal val onlineTranslationRequest = OnlineTranslationRequest<PendingOnlineTranslationCommit>()
    internal val fallbackIslandSwitch = AppleFallbackIslandSwitch()
    internal val onlineTranslationPreparation = OnlineTranslationPreparationQueue()
    internal val onlineTranslationGeneration get() = onlineTranslationRequest.snapshot().generation
    internal val onlineTranslationAttemptKey get() = onlineTranslationRequest.snapshot().attempt
    internal val onlineTranslationRunning get() = onlineTranslationRequest.snapshot().running
    internal val onlineTranslationResultReady get() = onlineTranslationRequest.snapshot().resultReady
    internal val onlineRaceFirstPublishedGeneration get() = onlineTranslationRequest.snapshot().firstPublished
    internal val onlineRaceFirstAcceptedGeneration get() = onlineTranslationRequest.snapshot().firstAccepted

    internal val mediaPositionScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    internal val appleFallbackRequest = AppleFallbackRequest()
    internal var mediaPositionJob: Job? = null
    /** 椒盐在线兜底查询所用的歌曲数据；等待期间可被同一首歌的新上报替换，查询在后台线程读取。 */
    @Volatile
    internal var thirdPartyFallbackQuerySong: LocalSong? = null
    internal val thirdPartyFallbackRequest = DelayedFallbackRequest<LocalSong?>(
        scope = fallbackScope,
        post = { task, delayMs -> mainHandler.postDelayed(task, delayMs) },
        remove = { task -> mainHandler.removeCallbacks(task) },
    )
    internal val originalMetadataRequest = AppleOriginalMetadataRequestKey()
    internal val manualSourceRequests = AppleManualSourceRequestState()
    internal val onlineTranslationFetchCache =
        OnlineTranslationFetchCache(clockMs = android.os.SystemClock::elapsedRealtime)
    /** 活动播放者是 Apple Music 时的检索对象（正式的手动选择状态与检索任务槽位）。 */
    internal val activeOnlineTranslationTarget = OnlineTranslationTarget(
        inAppOnly = false,
        manual = manualSourceRequests,
        request = onlineTranslationRequest,
        fallback = appleFallbackRequest,
        fetchCache = onlineTranslationFetchCache,
    )
    /** Apple Music 歌词页显示的歌曲但 Apple Music 不是活动播放者时，仅供应用内来源弹窗使用。 */
    internal val inAppApple = AppleInAppSong(clockMs = android.os.SystemClock::elapsedRealtime)
    @Volatile
    internal var latestSourceSwitchTraceRequest: OnlineSourceSwitchRequest? = null
    internal val applePositionState = ApplePlaybackPositionState()

    /** 兜底歌词期间的中心进度去重（见 [AppleFallbackCentralClock]）；只在中心回调线程读写。 */
    private val appleFallbackCentralClock = AppleFallbackCentralClock()
    internal val lastAdjustedPosition get() = applePositionState.lastAdjustedPosition
    internal val centralPlaybackPositionWitness = CentralPlaybackPositionWitness()
    internal val localMediaSessionState = AppleLocalMediaSessionState()
    internal val activeMediaSessionGate = ActiveMediaSessionGate(
        nowElapsedMs = SystemClock::elapsedRealtime,
        nowWallClockMs = System::currentTimeMillis,
        isMusicActive = { isAnyMusicActive() },
    )
    internal val mediaSessionGateRecovery = MediaSessionGateRecoveryTracker()

    internal var lastTimingDiagnosticAtMs = 0L
    internal var lastTimingDiagnosticPosition = -1L
    internal var lastTimingDiagnosticState: String? = null

    /** Song whose TTML catalog supplement the Pack withdrew; automatic line-to-word must not refetch it. */
    internal var catalogRevokedSongId: String? = null
    internal var lastCentralPositionDiagnosticAtMs = 0L

    internal enum class OnlineTranslationPublicationStage {
        SINGLE,
        RACE_FIRST,
        RACE_FINAL,
        RACE_FINAL_COMMIT,
        /** 来源弹窗的渐进版：只发布已答来源的菜单状态，内容与切换请求仍由最终版处理。 */
        SOURCE_STATUS_PROGRESS,
    }

    internal data class PendingOnlineTranslationCommit(
        val generation: Int,
        val baseSong: LocalSong,
        val selection: OnlineTranslationSelection,
        val targetPosition: Long,
    )

    internal val appleMediaMonitor = object : Runnable {
        override fun run() {
            if (sink == null) return
            observeAppleMediaSession()
            mainHandler.postDelayed(this, APPLE_MEDIA_MONITOR_INTERVAL_MS)
        }
    }

    @Volatile
    internal var centralAppleProviderActive = false
    @Volatile
    internal var centralAppleSongAvailable = false
    @Volatile
    internal var lastAppliedAppleMusicOptimizationEnabled: Boolean? = null


    override fun isAvailable(): Boolean = true

    override fun start(sink: LyricSink) {
        cleanupFailure?.let { throw it }
        lastAppliedAppleMusicOptimizationEnabled = null
        diagnostic(
            "stage=source_start_requested, appPresent=${app != null}, " +
                "prefsPresent=${prefs != null}, subscriberPresent=${subscriber != null}, " +
                "directBridgePresent=${directBridge != null}",
        )
        if (this.subscriber != null || directBridge != null) {
            HookLogger.d(TAG, "跳过重复启动: reason=already_running")
            diagnostic(
                "stage=source_start_skipped, reason=already_running, " +
                    "subscriberType=${subscriber?.javaClass?.name}",
            )
            return
        }
        centralCallbackGeneration++
        activePlayerListener = createActivePlayerListener(centralCallbackGeneration)
        this.sink = sink
        val application = checkNotNull(app) { "Lyric source application is unavailable" }
        registerLocalMediaSessionTracker()
        diagnostic("stage=direct_bridge_starting")
        directBridge = AppleMusicDirectBridge(application, this)
        directBridge?.start()
        diagnostic("stage=direct_bridge_started")
        if (centralSubscriptionEnabled) {
            try {
                initializeSubscriber(application)
            } catch (failure: Throwable) {
                diagnostic(
                    "stage=subscriber_initialize_failed, error=${failure.javaClass.name}:${failure.message}",
                )
                throw failure
            }
        } else {
            diagnostic("stage=subscriber_skipped, reason=apple_direct_only")
        }
        startAppleMediaMonitor()
        HookLogger.i(TAG, "数据源已启动")
        diagnostic(
            "stage=source_start_completed, subscriberType=${subscriber?.javaClass?.name}, " +
                "directBridgePresent=${directBridge != null}",
        )
    }

    override fun stop() {
        // Revoke callback ownership before invoking any external cleanup code.
        centralCallbackGeneration++
        lastAppliedAppleMusicOptimizationEnabled = null
        val previousSubscriber = subscriber
        val previousBridge = directBridge
        val previousSink = sink
        subscriber = null
        directBridge = null
        sink = null
        val cleanup = RuntimeResourceCleanup()
        cleanup.attempt("previous source cleanup") { cleanupFailure?.let { throw it } }
        cleanup.attempt("Apple media monitor") { stopAppleMediaMonitor() }
        cleanup.attempt("local media-session tracker") { unregisterLocalMediaSessionTracker() }
        cleanup.attempt("Apple fallback") { cancelFallback(clearAppleSong = true, reason = "source_stopped") }
        cleanup.attempt("in-app Apple song") { inAppApple.clear() }
        cleanup.attempt("third-party fallback") { cancelThirdPartyFallback(reason = "source_stopped") }
        cleanup.attempt("online translation") {
            cancelOnlineTranslation(clearAttempt = true, clearMatched = true, reason = "source_stopped")
        }
        cleanup.attempt("Apple direct bridge") { previousBridge?.stop() }
        cleanup.attempt("active player subscription") {
            previousSubscriber?.unsubscribeActivePlayer(activePlayerListener)
        }
        cleanup.attempt("subscriber registration") { previousSubscriber?.unregister() }
        cleanup.attempt("subscriber instance") { previousSubscriber?.destroy() }
        centralAppleProviderActive = false
        centralAppleSongAvailable = false
        activeCentralPlayerPackageName = null
        activeProviderPackageName = null
        cleanup.attempt("publication") { publication.reset() }
        cleanup.attempt("Apple position state") { applePositionState.clearReferences() }
        cleanup.attempt("media-session gate") { activeMediaSessionGate.updateLocal(null) }
        cleanup.attempt("central position witness") { centralPlaybackPositionWitness.reset() }
        cleanup.attempt("source sink") { previousSink?.onStop() }
        cleanupFailure = cleanup.failureOrNull()
        cleanupFailure?.let { throw it }
        HookLogger.i(TAG, "数据源已停止")
    }

    fun initialize(
        app: Application,
        prefs: android.content.SharedPreferences?,
        onCentralConnected: (() -> Unit)? = null,
        onCentralConnectTimeout: (() -> Unit)? = null,
    ) {
        this.app = app
        this.prefs = prefs
        registerLocalMediaSessionTracker()
        onActiveMediaSessionSnapshotChanged(
            prefs?.getString(RootConstants.KEY_ACTIVE_MEDIA_SESSION_PACKAGES, null),
            reason = "source_initialized",
        )
        this.onCentralConnected = onCentralConnected
        this.onCentralConnectTimeout = onCentralConnectTimeout
        diagnostic(
            "stage=source_initialized, appPackage=${app.packageName}, " +
                "prefsPresent=${prefs != null}",
        )

        LyriconDataBridge.onAiTranslationComplete = {
            BaseIslandRenderer.refreshActiveIsland()
        }
    }

    internal fun isMissingLyricsSupplement(song: LocalSong?): Boolean = song?.metadata
        ?.getString(LyricMetadataKeys.APPLE_MISSING_LYRICS_SUPPLEMENT)
        .toBoolean()

    internal fun hasAppleNativeLyrics(song: LocalSong?): Boolean =
        !song?.lyrics.isNullOrEmpty() && !isMissingLyricsSupplement(song)

    /**
     * A cache migrated from a pre-source-selection build has no selected source. Re-query it
     * once so the Apple process receives a truthful source list instead of inventing a label.
     */
    internal fun needsMissingLyricsSourceRecovery(song: LocalSong?): Boolean =
        song != null && (
            song.lyrics.isNullOrEmpty() ||
                hasUntimedAppleNativeLyrics(song) ||
                (
                    isMissingLyricsSupplement(song) &&
                        song.metadata
                            ?.getString(LyricMetadataKeys.APPLE_MISSING_LYRICS_SOURCE)
                            .isNullOrBlank()
                    )
            )

    internal fun handleThirdPartySong(song: LocalSong?) {
        val previousSong = currentThirdPartySong
        val sameTrack = previousSong != null && song != null && isSameTrack(previousSong, song)
        val sameContent = sameTrack && previousSong == song
        val preferOnline = isSaltPreferOnlineEnabled()
        val request = thirdPartyFallbackRequest.snapshot()
        val trackRef = if (SystemUiLyricDiagnostics.enabled && song != null) {
            SystemUiLyricDiagnostics.resolveTrackRef(
                packageName = activeCentralPlayerPackageName,
                title = song.name,
                artist = song.artist,
                songId = song.id,
            )
        } else {
            "none"
        }
        val incomingLines = song?.lyrics?.size ?: 0
        val incomingNonBlank = song?.lyrics?.count { !it.text.isNullOrBlank() } ?: 0
        if (ThirdPartySongUpdatePolicy.preserveOnline(
                sameTrack = sameTrack,
                sameContent = sameContent,
                enrichmentRunningOrMatched = onlineTranslationRunning ||
                    onlineTranslationResultReady ||
                    onlineMatchedTranslationActive,
                fallbackRunning = request.running,
                fallbackPending = request.pending,
                fallbackSelected = thirdPartyFallbackSongActive,
                preferOnline = preferOnline,
                incomingHasLyrics = !song?.lyrics.isNullOrEmpty(),
            )
        ) {
            publication.acceptThirdPartyInput(song)
            if (song != null && ThirdPartySongUpdatePolicy.refreshPendingFallbackQuery(
                    sameTrack = sameTrack,
                    sameContent = sameContent,
                    fallbackDelayed = request.delayed,
                )
            ) {
                thirdPartyFallbackQuerySong = song
                SystemUiLyricDiagnostics.record(
                    stage = "source",
                    event = "same_track_overwrite",
                    reason = "refresh_pending_fallback_query",
                    playerPkg = activeCentralPlayerPackageName.orEmpty(),
                    trackRef = trackRef,
                    lines = incomingLines,
                    nonBlankLines = incomingNonBlank,
                    durationMs = song.duration,
                )
                debug("更新等待中的椒盐在线兜底查询数据: title=${song.name}, duration=${song.duration}")
                return
            }
            SystemUiLyricDiagnostics.record(
                stage = "source",
                event = "same_track_overwrite",
                reason = "preserve_online_ignored",
                playerPkg = activeCentralPlayerPackageName.orEmpty(),
                trackRef = trackRef,
                lines = incomingLines,
                nonBlankLines = incomingNonBlank,
                durationMs = song?.duration,
            )
            debug("忽略同一首歌的三方回调（保留在线结果）: title=${song?.name}")
            return
        }
        cancelThirdPartyFallback(reason = "third_party_song_updated")
        cancelOnlineTranslation(
            clearAttempt = true,
            clearMatched = true,
            reason = "third_party_song_updated",
        )
        publication.acceptThirdPartyInput(song)
        SystemUiLyricDiagnostics.record(
            stage = "source",
            event = "third_party_song_accepted",
            reason = if (sameTrack) "same_track_replace" else "new_or_cleared_track",
            playerPkg = activeCentralPlayerPackageName.orEmpty(),
            trackRef = trackRef,
            lines = incomingLines,
            nonBlankLines = incomingNonBlank,
            durationMs = song?.duration,
            extra = { mapOf("preferOnline" to preferOnline.toString(), "sameTrack" to sameTrack.toString()) },
        )
        publishThirdPartySong(song, restorePosition = sameTrack, origin = LyricPublicationOrigin.NATIVE)
        if (song == null) return
        val playerPackage = activeCentralPlayerPackageName
        if (!isOnlineTranslationEnabledFor(playerPackage)) {
            if (playerPackage == OnlineTranslationSourcePreferences.SALT_PACKAGE) {
                SystemUiLyricDiagnostics.updateSaltFallbackState("skipped", "online_disabled", trackRef, incomingLines)
                SystemUiLyricDiagnostics.record(
                    stage = "salt_fallback",
                    event = "salt_fallback_skipped",
                    reason = "online_disabled",
                    playerPkg = playerPackage,
                    trackRef = trackRef,
                    lines = incomingLines,
                )
            }
            return
        }
        if (playerPackage == OnlineTranslationSourcePreferences.SALT_PACKAGE &&
            (preferOnline || song.lyrics.isNullOrEmpty())
        ) {
            // 椒盐音乐：本地无歌词时在线兜底；“优先使用在线源”时立即在线取词。
            // 未开启优先在线源时先等本地歌词的宽限期，避免无谓的在线请求。
            val graceNeeded = !preferOnline && song.lyrics.isNullOrEmpty()
            scheduleThirdPartyFallback(
                baseSong = song,
                delayMs = if (graceNeeded) SALT_LOCAL_LYRICS_GRACE_MS else 0L,
            )
        } else {
            if (playerPackage == OnlineTranslationSourcePreferences.SALT_PACKAGE) {
                SystemUiLyricDiagnostics.updateSaltFallbackState("skipped", "has_lyrics_not_prefer_online", trackRef, incomingLines)
                SystemUiLyricDiagnostics.record(
                    stage = "salt_fallback",
                    event = "salt_fallback_skipped",
                    reason = "has_lyrics_not_prefer_online",
                    playerPkg = playerPackage,
                    trackRef = trackRef,
                    lines = incomingLines,
                )
            }
            if (needsOnlineEnrichment(song)) {
                scheduleOnlineTranslation(song)
            }
        }
    }

    internal fun publishAppleSong(
        song: LocalSong?,
        restorePosition: Boolean,
        onlineTranslationMatched: Boolean = false,
        publishToSink: Boolean = true,
        origin: LyricPublicationOrigin = if (onlineTranslationMatched || isMissingLyricsSupplement(song))
            LyricPublicationOrigin.AUTOMATIC else LyricPublicationOrigin.NATIVE,
    ) {
        if (BuildConfig.DEBUG) AppleMetadataFlowDiagnostics.record("source_publish_request") {
            "toSink=$publishToSink origin=$origin matched=$onlineTranslationMatched " +
                "incoming=${AppleMetadataFlowDiagnostics.local(song)} " +
                "current=${AppleMetadataFlowDiagnostics.local(currentAppleSong)}"
        }
        if (!publishToSink) return
        if (BuildConfig.DEBUG) {
            HookLogger.i(
                TAG,
                "[debug] Timing publish: songId=${song?.id}, restorePosition=$restorePosition, " +
                    "title=${song?.name}, artist=${song?.artist}, origin=$origin, " +
                    "currentInputTitle=${currentAppleSong?.name}, " +
                    "lastAdjustedPosition=$lastAdjustedPosition, " +
                    "onlineTranslationMatched=$onlineTranslationMatched, " +
                    "centralPlayer=$activeCentralPlayerPackageName, fallback=$fallbackSongActive"
            )
        }
        publication.publishApple(
            LyricPublicationEvent(song, origin, onlineTranslationMatched),
        ) { selected, matched ->
            dispatchAppleSong(selected, restorePosition, matched)
        }
    }

    internal fun refreshRetainedAppleMetadata(incoming: LocalSong?) {
        val updatedInput = AppleSongUpdatePolicy.refreshDisplayMetadata(currentAppleSong, incoming)
        if (updatedInput != null) {
            publication.acceptAppleInput(updatedInput, currentAppleHasNativeLyrics)
        }
        val refreshed = publication.refreshAppleDisplayMetadata(incoming) { selected, matched ->
            dispatchAppleSong(selected, restorePosition = true, onlineTranslationMatched = matched)
        }
        if (BuildConfig.DEBUG) AppleMetadataFlowDiagnostics.record("source_retained_refresh") {
            "refreshed=$refreshed incoming=${AppleMetadataFlowDiagnostics.local(incoming)} " +
                "published=${AppleMetadataFlowDiagnostics.local(currentPublishedAppleSong)}"
        }
        diagnostic(
            "stage=retained_metadata_refresh, incomingId=${incoming?.id}, " +
                "incomingTitle=${incoming?.name}, publishedId=${currentPublishedAppleSong?.id}, " +
                "publishedTitle=${currentPublishedAppleSong?.name}, refreshed=$refreshed",
        )
    }

    private fun dispatchAppleSong(
        song: LocalSong?,
        restorePosition: Boolean,
        onlineTranslationMatched: Boolean,
    ) {
        publishSong(
            song = AppleSongDisplayPolicy.copyForDisplay(song)
                ?.let(::filterApplePronunciationForDisplay)
                ?.let(::simplifyAppleSongForDisplay),
            restorePosition = restorePosition,
            onlineTranslationMatched = onlineTranslationMatched,
        )
    }

    internal fun publishThirdPartySong(
        song: LocalSong?,
        restorePosition: Boolean,
        onlineTranslationMatched: Boolean = false,
        origin: LyricPublicationOrigin = LyricPublicationOrigin.AUTOMATIC,
    ) {
        publication.publishThirdParty(LyricPublicationEvent(song, origin, onlineTranslationMatched)) { selected, matched ->
            publishSong(selected, restorePosition, matched)
        }
    }

    private fun publishSong(
        song: LocalSong?,
        restorePosition: Boolean,
        onlineTranslationMatched: Boolean = false
    ) {
        if (song == null) {
            sink?.onStop()
            return
        }
        val targetSink = sink
        val track = timelineTrack(song)
        targetSink?.onTimelineContent(
            TimelineContent(
                sourceId = id,
                track = track,
                // 只给交给时间轴的这份标上缓存归档，时间轴应用时据此记下「上次使用」的来源；不进 Apple Music 桥。
                song = OnlineLyricCacheUsage.filedUnder(
                    song,
                    tag = app?.takeIf {
                        track.packageName.isNotBlank() && OnlineLyricCacheUsage.showsOnlineContent(song)
                    }?.let { onlineCacheTag(it, song, track.packageName) },
                ),
                onlineTranslationMatched = onlineTranslationMatched,
            )
        )
        if (BuildConfig.DEBUG) AppleMetadataFlowDiagnostics.record("bridge_publish_submitted") {
            "sinkPresent=${targetSink != null} restoreRequested=$restorePosition " +
                "requested=${AppleMetadataFlowDiagnostics.local(song)} " +
                "submitted=${AppleMetadataFlowDiagnostics.local(song)}"
        }
    }

    private fun timelineTrack(song: LocalSong): TrackIdentity = TrackIdentity(
        packageName = activeCentralPlayerPackageName
            ?: if (currentAppleSong != null) APPLE_MUSIC_PACKAGE else "",
        // Lyricon 的 Song.id 属于歌词提供器命名空间，不等同于 MediaSession mediaId。
        // 不能把两者当作同一个运行时标识；本地来源按包名/标题/歌手做确定性匹配。
        // 例外：Provider 通过元数据显式携带会话 mediaId（小米音乐车载歌词会持续
        // 污染标题/歌手，mediaId 是唯一逐曲稳定身份），此时两侧都有 mediaId，
        // 匹配按 包名+mediaId 严格判定，污染不再影响身份判定。
        mediaId = song.metadata
            ?.getString(LyricMetadataKeys.SESSION_MEDIA_ID)
            ?.takeIf(String::isNotBlank),
        title = song.name.orEmpty(),
        artist = song.artist.orEmpty(),
        durationMs = song.duration,
    )

    private fun simplifyAppleSongForDisplay(song: LocalSong): LocalSong {
        if (!isSimplifyTraditionalLyricsEnabled()) return song
        val application = app ?: return song
        return TraditionalLyricsSimplifier.simplify(song) { text ->
            ChineseUtils.toSimplified(application, text)
        }
    }

    private fun filterApplePronunciationForDisplay(song: LocalSong): LocalSong =
        ApplePronunciationVisibilityPolicy.filterSong(
            song = song,
            hideMandarinPinyin = isHideMandarinPinyinEnabled(),
        )

    internal fun simplifyAppleTextForDisplay(text: String?): String? {
        text ?: return null
        if (!isSimplifyTraditionalLyricsEnabled()) return text
        val application = app ?: return text
        return ChineseUtils.toSimplified(application, text)
    }

    internal fun isSaltPreferOnlineEnabled(): Boolean = prefs?.getBoolean(
        RootConstants.KEY_HOOK_ONLINE_TRANSLATION_SALT_PREFER_ONLINE,
        RootConstants.DEFAULT_HOOK_ONLINE_TRANSLATION_SALT_PREFER_ONLINE
    ) ?: RootConstants.DEFAULT_HOOK_ONLINE_TRANSLATION_SALT_PREFER_ONLINE

    internal fun configuredOnlineSources(): List<Source> =
        OnlineTranslationSourcePreferences.orderedSources(prefs)

    /**
     * 在线翻译/发音的候选来源：搜索源，加上 Apple Music 请求时的已启用 TTML 目录源
     * （按 Apple ID 直取，文件自带翻译与音译）。其他播放器的歌曲 ID 未经验证，不参与目录源。
     */
    internal fun configuredTranslationSources(playerPackage: String): List<Source> =
        configuredOnlineSources().filter { !it.isTtmlCatalog || playerPackage == APPLE_MUSIC_PACKAGE }

    /** 已启用的 TTML 目录源，按用户配置的优先级排列。 */
    internal fun enabledTtmlCatalogSources(): List<Source> =
        configuredOnlineSources().filter(Source::isTtmlCatalog)

    internal fun isOnlineTranslationEnabledFor(packageName: String?): Boolean =
        OnlineEnrichmentAppGate.isEnabled(
            prefs,
            packageName ?: APPLE_MUSIC_PACKAGE,
        ) &&
            configuredOnlineSources().isNotEmpty()

    internal fun isAppleTranslationEnrichmentEnabled(): Boolean =
        isOnlineTranslationEnabledFor(APPLE_MUSIC_PACKAGE) || isNativeOnlineTranslationEnabled()

    internal fun isAppleMusicOptimizationEnabled(): Boolean = prefs?.let {
        IslandRuntimePreferenceReader.getBoolean(
            it,
            UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC,
            true,
        )
    } ?: true

    internal fun isNativeOnlineTranslationEnabled(): Boolean =
        isAppleMusicOptimizationEnabled() && (
            prefs?.getBoolean(
                RootConstants.KEY_HOOK_APPLE_MUSIC_NATIVE_ONLINE_TRANSLATION,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_NATIVE_ONLINE_TRANSLATION
            ) ?: RootConstants.DEFAULT_HOOK_APPLE_MUSIC_NATIVE_ONLINE_TRANSLATION
            )

    internal fun isFillMissingLyricsEnabled(): Boolean =
        isAppleMusicOptimizationEnabled() && (
            prefs?.getBoolean(
                RootConstants.KEY_HOOK_APPLE_MUSIC_FILL_MISSING_LYRICS,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_FILL_MISSING_LYRICS
            ) ?: RootConstants.DEFAULT_HOOK_APPLE_MUSIC_FILL_MISSING_LYRICS
            )

    /** 「始终显示切换源按钮」：来源弹窗对每首歌都可用，手动选择不受各自动开关限制。 */
    internal fun isAlwaysShowSourceSwitchEnabled(): Boolean =
        isAppleMusicOptimizationEnabled() && (
            prefs?.getBoolean(
                RootConstants.KEY_HOOK_APPLE_MUSIC_ALWAYS_SHOW_SOURCE_SWITCH,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_ALWAYS_SHOW_SOURCE_SWITCH,
            ) ?: RootConstants.DEFAULT_HOOK_APPLE_MUSIC_ALWAYS_SHOW_SOURCE_SWITCH
            )

    internal fun isSourceSearchOnPlaybackStartEnabled(): Boolean =
        isAlwaysShowSourceSwitchEnabled() && prefs?.getInt(
            RootConstants.KEY_HOOK_APPLE_MUSIC_SOURCE_SEARCH_TIMING,
            RootConstants.DEFAULT_HOOK_APPLE_MUSIC_SOURCE_SEARCH_TIMING,
        ) == RootConstants.APPLE_MUSIC_SOURCE_SEARCH_TIMING_ON_PLAYBACK_START

    /**
     * 来源弹窗是否需要这首歌的三方检索结果：检索时机设为「开始播放时」，或本曲已经
     * 打开过弹窗、做过手动选择。与「补全翻译与发音」开关以及原生内容是否齐全无关。
     */
    internal fun wantsSourceControlSearch(
        song: LocalSong?,
        target: OnlineTranslationTarget = activeOnlineTranslationTarget,
    ): Boolean {
        song ?: return false
        if (!isAlwaysShowSourceSwitchEnabled()) return false
        // 应用内歌曲只在来源弹窗明确请求（状态请求或手动选择）后检索；
        // 「开始播放时」的提前检索只属于正在播放的歌曲。
        if (target.inAppOnly) return target.manual.hasSourceControlInterest(song.id)
        return isSourceSearchOnPlaybackStartEnabled() ||
            target.manual.hasSourceControlInterest(song.id)
    }

    /**
     * Apple 歌曲更新（歌词到达、重发）后，是否应（重新）调度翻译/发音检索。正式路径与应用内路径
     * 共用这一处定义：有可用歌词基准、不是纯文本无时间轴歌词，且自动补全需要或来源弹窗关注。
     * 应用内模式没有自动补全。
     */
    internal fun wantsOnlineSearchAfterSongUpdate(
        song: LocalSong,
        target: OnlineTranslationTarget = activeOnlineTranslationTarget,
    ): Boolean = hasAppleLyricsForOnlineEnrichment(
        song = song,
        confirmedNativeLyrics = hasAppleNativeLyrics(song),
    ) &&
        !hasUntimedAppleNativeLyrics(song) &&
        (
            (!target.inAppOnly && needsOnlineEnrichment(song) && isAppleTranslationEnrichmentEnabled()) ||
                wantsSourceControlSearch(song, target)
            )

    internal fun lineToWordSourceMode(): Int =
        if (!isAppleMusicOptimizationEnabled()) {
            RootConstants.APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE_OFF
        } else {
            prefs?.getInt(
                RootConstants.KEY_HOOK_APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE,
            ) ?: RootConstants.DEFAULT_HOOK_APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE
        }

    internal fun isLineToWordLyricsEnabled(): Boolean =
        lineToWordSourceMode() != RootConstants.APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE_OFF

    /**
     * 逐行转逐字能否为 [song] 选用 [source]：目录源始终可以；搜索源只在「所有来源」下、且本曲已有 Apple
     * 原生歌词时可以（见 [allowsLineToWordSearchSources]）。
     */
    internal fun isLineToWordUpgradeSource(source: Source?, song: LocalSong?): Boolean =
        source != null && isLineToWordLyricsEnabled() &&
            (source.isTtmlCatalog || isLineToWordSearchAllowedFor(song))

    /** 逐行转逐字对 [song] 有没有可用来源：已启用的目录源，或允许搜索源时任一已启用搜索源。 */
    internal fun hasLineToWordCandidates(song: LocalSong?): Boolean =
        enabledTtmlCatalogSources().isNotEmpty() ||
            (isLineToWordSearchAllowedFor(song) && configuredOnlineSources().any { !it.isTtmlCatalog })

    /** 逐行转逐字能否为 [song] 使用搜索源。 */
    internal fun isLineToWordSearchAllowedFor(song: LocalSong?): Boolean =
        allowsLineToWordSearchSources(
            allSourcesMode = isLineToWordAllSources(),
            hasNativeLyrics = hasAppleNativeLyrics(song),
        )

    /** 「所有来源」：除 TTML 目录源外，已启用的搜索源也可提供逐字歌词。 */
    internal fun isLineToWordAllSources(): Boolean =
        lineToWordSourceMode() == RootConstants.APPLE_MUSIC_LINE_TO_WORD_SOURCE_MODE_ALL

    internal fun isHideMandarinPinyinEnabled(): Boolean =
        isAppleMusicOptimizationEnabled() && (
            prefs?.getBoolean(
                RootConstants.KEY_HOOK_APPLE_MUSIC_HIDE_MANDARIN_PINYIN,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_HIDE_MANDARIN_PINYIN,
            ) ?: RootConstants.DEFAULT_HOOK_APPLE_MUSIC_HIDE_MANDARIN_PINYIN
            )

    internal fun shouldPreferAppleOriginalMetadata(): Boolean =
        isAppleMusicOptimizationEnabled() && (
            prefs?.getBoolean(
                RootConstants.KEY_HOOK_APPLE_MUSIC_RESTORE_CJK_ORIGINAL_METADATA,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_RESTORE_CJK_ORIGINAL_METADATA,
            ) ?: RootConstants.DEFAULT_HOOK_APPLE_MUSIC_RESTORE_CJK_ORIGINAL_METADATA
            )

    internal fun isSimplifyTraditionalLyricsEnabled(): Boolean =
        isAppleMusicOptimizationEnabled() && (
            prefs?.getBoolean(
                RootConstants.KEY_HOOK_APPLE_MUSIC_SIMPLIFY_TRADITIONAL_CONTENT,
                RootConstants.DEFAULT_HOOK_APPLE_MUSIC_SIMPLIFY_TRADITIONAL_CONTENT,
            ) ?: RootConstants.DEFAULT_HOOK_APPLE_MUSIC_SIMPLIFY_TRADITIONAL_CONTENT
            )

    internal fun hasTranslation(song: LocalSong?): Boolean = song?.lyrics?.any {
        OnlineTranslationContentPolicy.isMeaningful(it.translation)
    } == true

    internal fun needsOnlineEnrichment(song: LocalSong?): Boolean {
        song ?: return false
        val completeOnlinePronunciation =
            ApplePronunciationVisibilityPolicy.allowsOnlineSupplementation(
                song = song,
                hideMandarinPinyin = isHideMandarinPinyinEnabled(),
            )
        // 全中文歌词不需要在线翻译：语气词（whoa/oh/ayy 等，含符号连接）不改变判定，
        // 避免「所有行都缺翻译」的中文歌被当成外文歌触发在线抓取。
        val fullyChinese = ChineseLyricsPolicy.isFullyChinese(song)
        return song.lyrics?.any {
            !it.text.isNullOrBlank() &&
                (
                    (!fullyChinese && !OnlineTranslationContentPolicy.isMeaningful(it.translation)) ||
                        (completeOnlinePronunciation && it.roma.isNullOrBlank())
                    )
        } == true
    }

    internal fun translationIdentity(song: LocalSong): String =
        AppleOnlineTranslationRequestPolicy.attemptKey(song)

    internal fun hasActiveCentralPlayer(): Boolean = activeCentralPlayerPackageName != null

    internal fun isSameTrack(first: LocalSong, second: LocalSong): Boolean =
        SourceTrackIdentity.of(first).matches(SourceTrackIdentity.of(second))

    internal fun songIdentity(song: LocalSong): String = SourceTrackIdentity.of(song).legacyKey()

    internal fun debug(message: String) {
        if (BuildConfig.DEBUG) HookLogger.d(TAG, message)
    }

    internal fun diagnostic(message: String) {
        if (BuildConfig.DEBUG) HookLogger.w(TAG, "[debug] $message")
    }

    internal fun pronunciationDiagnostic(message: String) {
        if (BuildConfig.DEBUG) Log.i(PRONUNCIATION_DIAGNOSTIC_TAG, message)
    }

    internal fun debugError(message: String, error: Throwable) {
        if (BuildConfig.DEBUG) HookLogger.e(TAG, message, error)
    }


private val centralCallbackDispatcher = RuntimeCallbackDispatcher(
    isOnOwnerThread = { Looper.myLooper() == mainHandler.looper },
    post = { mainHandler.post(it); Unit },
)

private fun dispatchCentralCallback(
    generation: Long,
    peer: LyriconSubscriber? = null,
    action: () -> Unit,
) {
    centralCallbackDispatcher.dispatch(
        isCurrent = {
            acceptsCentralCallbacks && centralCallbackGeneration == generation &&
                (peer == null || subscriber === peer)
        },
        action = {
            runCatching(action).onFailure { error ->
                // A malformed callback must not escape onto SystemUI's main Looper or log lyrics.
                HookLogger.e(TAG, "Central 回调处理失败: error=${error.javaClass.name}")
            }
        },
    )
}

internal val connectionListener = object : ConnectionListener {
    override fun onConnected(subscriber: LyriconSubscriber) = dispatchCentralCallback(centralCallbackGeneration, subscriber) {
        MediaCardDiagnosticLogger.log(
            stage = "subscriber",
            event = "connected",
            details = "subscriber=${MediaCardDiagnosticLogger.identity(subscriber)}",
        )
        SystemUiLyricDiagnostics.updateCentralState(subscriberConnected = true)
        SystemUiLyricDiagnostics.record("central", "subscriber_connected")
        HookLogger.i(TAG, "订阅连接已建立")
        diagnostic("stage=subscriber_connected")
        mainHandler.post {
            if (acceptsCentralCallbacks && this@LyriconSource.subscriber === subscriber) {
                onCentralConnected?.invoke()
            }
        }
    }

    override fun onReconnected(subscriber: LyriconSubscriber) = dispatchCentralCallback(centralCallbackGeneration, subscriber) {
        MediaCardDiagnosticLogger.log(
            stage = "subscriber",
            event = "reconnected",
            details = "subscriber=${MediaCardDiagnosticLogger.identity(subscriber)}",
        )
        SystemUiLyricDiagnostics.updateCentralState(subscriberConnected = true)
        SystemUiLyricDiagnostics.record("central", "subscriber_reconnected")
        HookLogger.i(TAG, "订阅连接已恢复")
        diagnostic("stage=subscriber_reconnected")
        mainHandler.post {
            if (acceptsCentralCallbacks && this@LyriconSource.subscriber === subscriber) {
                onCentralConnected?.invoke()
            }
        }
    }

    override fun onDisconnected(subscriber: LyriconSubscriber) = dispatchCentralCallback(centralCallbackGeneration, subscriber) {
        MediaCardDiagnosticLogger.log(
            stage = "subscriber",
            event = "disconnected",
            details = "subscriber=${MediaCardDiagnosticLogger.identity(subscriber)},activePlayer=${MediaCardDiagnosticLogger.sanitize(activeCentralPlayerPackageName)}",
        )
        SystemUiLyricDiagnostics.updateCentralState(subscriberConnected = false, activeProviderPackage = "", activePlayerPackage = "")
        SystemUiLyricDiagnostics.record(
            stage = "central",
            event = "subscriber_disconnected",
            playerPkg = activeCentralPlayerPackageName.orEmpty(),
        )
        centralAppleProviderActive = false
        centralAppleSongAvailable = false
        activeCentralPlayerPackageName = null
        activeProviderPackageName = null
        cancelThirdPartyFallback(reason = "subscriber_disconnected")
        HookLogger.w(TAG, "订阅连接已断开")
        diagnostic("stage=subscriber_disconnected")
    }

    override fun onConnectTimeout(subscriber: LyriconSubscriber) = dispatchCentralCallback(centralCallbackGeneration, subscriber) {
        MediaCardDiagnosticLogger.log(
            stage = "subscriber",
            event = "connect_timeout",
            details = "subscriber=${MediaCardDiagnosticLogger.identity(subscriber)}",
        )
        SystemUiLyricDiagnostics.updateCentralState(subscriberConnected = false, activeProviderPackage = "", activePlayerPackage = "")
        SystemUiLyricDiagnostics.record("central", "subscriber_connect_timeout")
        centralAppleProviderActive = false
        centralAppleSongAvailable = false
        activeCentralPlayerPackageName = null
        activeProviderPackageName = null
        cancelThirdPartyFallback(reason = "subscriber_connect_timeout")
        HookLogger.w(TAG, "订阅连接超时")
        diagnostic("stage=subscriber_connect_timeout")
        mainHandler.post {
            if (!acceptsCentralCallbacks || this@LyriconSource.subscriber !== subscriber) return@post
            onCentralConnectTimeout?.invoke()
            diagnostic("stage=subscriber_retry_requested")
            subscriber.register()
            diagnostic("stage=subscriber_retry_returned")
        }
    }
}
internal var activePlayerListener: ActivePlayerListener = createActivePlayerListener(centralCallbackGeneration)
    private set

private fun createActivePlayerListener(generation: Long): ActivePlayerListener = object : ActivePlayerListener {
    override fun onActiveProviderChanged(providerInfo: ProviderInfo?) = dispatchCentralCallback(generation) {
        val playerPackageName = providerInfo?.playerPackageName
        MediaCardDiagnosticLogger.log(
            stage = "central",
            event = "active_provider_changed_begin",
            details = "provider=${MediaCardDiagnosticLogger.sanitize(providerInfo?.providerPackageName)},player=${MediaCardDiagnosticLogger.sanitize(playerPackageName)},process=${MediaCardDiagnosticLogger.sanitize(providerInfo?.processName)}",
        )
        diagnostic(
            "stage=central_active_provider_callback, " +
                "provider=${providerInfo?.providerPackageName}, " +
                "player=$playerPackageName, process=${providerInfo?.processName}",
        )
        logPlayerVersionSnapshot(
            playerPackageName = playerPackageName,
            providerPackageName = providerInfo?.providerPackageName,
            processName = providerInfo?.processName,
            source = "central_provider",
        )
        activeCentralPlayerPackageName = playerPackageName
        centralAppleSongAvailable = false
        SystemUiLyricDiagnostics.updateCentralState(
            activeProviderPackage = providerInfo?.providerPackageName.orEmpty(),
            activePlayerPackage = playerPackageName.orEmpty(),
        )
        SystemUiLyricDiagnostics.record(
            stage = "central",
            event = "central_active_provider",
            playerPkg = playerPackageName.orEmpty(),
            providerPkg = providerInfo?.providerPackageName.orEmpty(),
        )
        evaluateActiveMediaSessionGate()
        if (playerPackageName == null && currentAppleSong != null) {
            centralAppleProviderActive = false
            diagnostic(
                "忽略 Central 空提供者状态: directTitle=${currentAppleSong?.name}"
            )
            MediaCardDiagnosticLogger.log(
                stage = "central",
                event = "active_provider_dropped",
                reason = "empty_player_preserved_direct_song",
                details = "directTitle=${MediaCardDiagnosticLogger.sanitize(currentAppleSong?.name)}",
            )
            return@dispatchCentralCallback
        }

        val preserveDirectAppleSong =
            playerPackageName == LyriconSource.APPLE_MUSIC_PACKAGE &&
                providerInfo.providerPackageName == BUILT_IN_PROVIDER_PACKAGE &&
                currentAppleSong != null
        // 活动播放者换成别的 App：Apple 歌曲不再属于岛端，但歌词页仍在显示它，转入应用内槽位。
        if (!preserveDirectAppleSong && playerPackageName != null &&
            playerPackageName != LyriconSource.APPLE_MUSIC_PACKAGE
        ) {
            retireAppleSongToInApp(reason = "central_provider_changed")
        }
        cancelFallback(
            clearAppleSong = !preserveDirectAppleSong,
            reason = "central_provider_changed",
        )
        cancelThirdPartyFallback(reason = "central_provider_changed")
        cancelOnlineTranslation(
            clearAttempt = true,
            clearMatched = true,
            reason = "central_provider_changed"
        )
        applePositionState.lastAdjustedPosition = 0L
        centralPlaybackPositionWitness.onSinkStopped()
        sink?.onStop()
        centralAppleProviderActive =
            playerPackageName == LyriconSource.APPLE_MUSIC_PACKAGE
        if (!centralAppleProviderActive) {
            publication.resetPublishedApple()
        }
        publication.resetThirdParty()
        activeProviderPackageName = providerInfo?.providerPackageName
        IslandCoverSourceLogo.onActiveProviderChanged(providerInfo?.playerPackageName, providerInfo?.logo)
        activeProviderDelayMs = providerInfo?.providerPackageName
            ?.let(::readProviderDelay)
            ?: RootConstants.DEFAULT_HOOK_LYRICON_PROVIDER_DELAY
        MediaCardDiagnosticLogger.log(
            stage = "central",
            event = "active_provider_changed_complete",
            details = "provider=${MediaCardDiagnosticLogger.sanitize(activeProviderPackageName)},player=${MediaCardDiagnosticLogger.sanitize(activeCentralPlayerPackageName)},apple=$centralAppleProviderActive,delayMs=$activeProviderDelayMs,preserveDirectAppleSong=$preserveDirectAppleSong",
        )
        if (preserveDirectAppleSong) {
            currentAppleSong?.let { directSong ->
                diagnostic(
                    "stage=direct_song_preserved_until_central_snapshot, " +
                        "id=${directSong.id}, title=${directSong.name}"
                )
                publishAppleSong(directSong, restorePosition = true)
            }
        }
    }


    override fun onSongChanged(song: LyriconSong?) = dispatchCentralCallback(generation) {
        val localSong = song?.toLocalSong()
        if (BuildConfig.DEBUG) AppleMetadataFlowDiagnostics.record("central_received") {
            "player=$activeCentralPlayerPackageName provider=$activeProviderPackageName " +
                "apple=$centralAppleProviderActive incoming=${AppleMetadataFlowDiagnostics.local(localSong)}"
        }
        MediaCardDiagnosticLogger.log(
            stage = "central",
            event = "song_callback_begin",
            details = "incomingId=${MediaCardDiagnosticLogger.sanitize(localSong?.id)},incomingTitle=${MediaCardDiagnosticLogger.sanitize(localSong?.name)},incomingLines=${localSong?.lyrics.orEmpty().size},activePlayer=${MediaCardDiagnosticLogger.sanitize(activeCentralPlayerPackageName)},provider=${MediaCardDiagnosticLogger.sanitize(activeProviderPackageName)}",
        )
        diagnostic(
            "stage=central_song_callback, id=${localSong?.id}, title=${localSong?.name}, " +
                "duration=${localSong?.duration}, lyrics=${localSong?.lyrics.orEmpty().size}, " +
                "translated=${localSong?.lyrics.orEmpty().count { !it.translation.isNullOrBlank() }}, " +
                "activePlayer=$activeCentralPlayerPackageName, " +
                "centralAppleProviderActive=$centralAppleProviderActive",
        )
        val blockedByGate = isCentralPlayerBlockedByMediaSession()
        if (SystemUiLyricDiagnostics.enabled) {
            val trackRef = if (localSong == null) "none" else SystemUiLyricDiagnostics.resolveTrackRef(
                packageName = activeCentralPlayerPackageName,
                title = localSong.name,
                artist = localSong.artist,
                songId = localSong.id,
            )
            val lines = localSong?.lyrics?.size ?: 0
            val nonBlank = localSong?.lyrics?.count { !it.text.isNullOrBlank() } ?: 0
            SystemUiLyricDiagnostics.record(
                stage = "source",
                event = "central_song_callback",
                reason = when {
                    blockedByGate -> "blocked_by_gate"
                    centralAppleProviderActive -> "apple_central"
                    activeCentralPlayerPackageName == null -> "no_active_player"
                    else -> "third_party_central"
                },
                playerPkg = activeCentralPlayerPackageName.orEmpty(),
                providerPkg = activeProviderPackageName.orEmpty(),
                trackRef = trackRef,
                lines = lines,
                nonBlankLines = nonBlank,
                durationMs = localSong?.duration,
            )
        }
        if (blockedByGate) {
            if (BuildConfig.DEBUG) AppleMetadataFlowDiagnostics.record("central_dropped") {
                "reason=no_active_media_session incoming=${AppleMetadataFlowDiagnostics.local(localSong)}"
            }
            diagnostic(
                "stage=central_song_dropped, reason=no_active_media_session, " +
                    "title=${localSong?.name}",
            )
            MediaCardDiagnosticLogger.log(
                stage = "central",
                event = "song_callback_dropped",
                reason = "no_active_media_session",
                details = "incomingId=${MediaCardDiagnosticLogger.sanitize(localSong?.id)},incomingTitle=${MediaCardDiagnosticLogger.sanitize(localSong?.name)}",
            )
            return@dispatchCentralCallback
        }
        if (centralAppleProviderActive) {
            centralAppleSongAvailable = !localSong?.lyrics.isNullOrEmpty()
            cancelThirdPartyFallback(reason = "central_apple_song")
            handleAppleSong(localSong)
        } else {
            if (activeCentralPlayerPackageName == null) {
                diagnostic(
                    "忽略无活动提供者的 Central 歌曲回调: " +
                        "title=${localSong?.name}, directTitle=${currentAppleSong?.name}"
                )
                return@dispatchCentralCallback
            }
            retireAppleSongToInApp(reason = "central_non_apple_song")
            cancelFallback(clearAppleSong = true, reason = "central_non_apple_song")
            cancelOnlineTranslation(
                clearAttempt = true,
                clearMatched = true,
                reason = "central_non_apple_song"
            )
            handleThirdPartySong(localSong)
        }
        MediaCardDiagnosticLogger.log(
            stage = "central",
            event = "song_callback_complete",
            details = "incomingId=${MediaCardDiagnosticLogger.sanitize(localSong?.id)},publishedId=${MediaCardDiagnosticLogger.sanitize(localSong?.id)},apple=$centralAppleProviderActive,sink=${sink != null}",
        )
    }

    override fun onPlaybackStateChanged(isPlaying: Boolean) = dispatchCentralCallback(generation) {
        val blocked = isCentralPlayerBlockedByMediaSession()
        MediaCardDiagnosticLogger.log(
            stage = "central",
            event = "playback_state_callback",
            details = "isPlaying=$isPlaying,blocked=$blocked,activePlayer=${MediaCardDiagnosticLogger.sanitize(activeCentralPlayerPackageName)},provider=${MediaCardDiagnosticLogger.sanitize(activeProviderPackageName)},sink=${sink != null}",
        )
        // 无条件转发给统一时间轴作播放态提示：部分 app 缓冲期向 MediaSession 上报
        // 暂停态，app 进程内仍是播放中；提示与门禁无关，由驱动器按包名门控使用。
        sink?.onSourcePlaybackHint(isPlaying, activeCentralPlayerPackageName)
        if (blocked) {
            MediaCardDiagnosticLogger.log(
                stage = "central",
                event = "playback_state_dropped",
                reason = "no_active_media_session",
                details = "isPlaying=$isPlaying",
            )
            return@dispatchCentralCallback
        }
        val shouldForward = shouldForwardCentralPlaybackState(
            hasActiveCentralPlayer = hasActiveCentralPlayer(),
            centralAppleProviderActive = centralAppleProviderActive,
            fallbackSongActive = fallbackSongActive,
        )
        if (!shouldForward) {
            MediaCardDiagnosticLogger.log(
                stage = "central",
                event = "playback_state_dropped",
                reason = "forward_policy_rejected",
                details = "isPlaying=$isPlaying,activePlayer=${MediaCardDiagnosticLogger.sanitize(activeCentralPlayerPackageName)},apple=$centralAppleProviderActive,fallback=$fallbackSongActive",
            )
            return@dispatchCentralCallback
        }
        centralPlaybackPositionWitness.onSinkPlaybackState(isPlaying)
        MediaCardDiagnosticLogger.log(
            stage = "central",
            event = "playback_state_observed",
            details = "isPlaying=$isPlaying",
        )
    }

    override fun onPositionChanged(position: Long) = dispatchCentralCallback(generation) {
        if (!hasActiveCentralPlayer()) {
            logCentralPositionDiagnostic(position, null, "dropped_no_active_player")
            MediaCardDiagnosticLogger.logLazy(
                stage = "central",
                event = "position_dropped",
                reason = "no_active_player",
                positionSample = true,
            ) { "rawPosition=$position" }
            return@dispatchCentralCallback
        }
        val blocked = isCentralPlayerBlockedByMediaSession()
        if (blocked) {
            logCentralPositionDiagnostic(position, null, "dropped_no_active_media_session")
            MediaCardDiagnosticLogger.logLazy(
                stage = "central",
                event = "position_dropped",
                reason = "no_active_media_session",
                positionSample = true,
            ) {
                "rawPosition=$position,activePlayer=${MediaCardDiagnosticLogger.sanitize(activeCentralPlayerPackageName)}"
            }
            return@dispatchCentralCallback
        }
        if (isBuiltInAppleCentralProviderActive() && !fallbackSongActive) {
            val currentSink = sink
            if (currentSink != null) synchronized(currentSink) {
                // Share RootLyricSink's state lock so a real pause cannot complete between
                // the authority check and this recovery callback, then be overwritten by it.
                val actualPlayback = currentSink.currentPlaybackState()
                val upstreamPlayback = CentralRuntime.activePlayers.playbackStateFor(
                    activeProviderPackageName,
                    activeCentralPlayerPackageName,
                )
                if (centralPlaybackPositionWitness.observeActivePosition(
                        observedAtMs = SystemClock.elapsedRealtime(),
                        actualSinkPlaybackActive = actualPlayback,
                        upstreamPlaybackActive = upstreamPlayback,
                    )
                ) {
                    diagnostic(
                        "stage=central_playback_recovered_from_position_witness, " +
                            "position=$position, player=$activeCentralPlayerPackageName, " +
                            "provider=$activeProviderPackageName, actualSinkPlaying=$actualPlayback, " +
                            "upstreamPlaying=$upstreamPlayback",
                    )
                }
            }
        }
        if (centralAppleProviderActive && fallbackSongActive) {
            // 兜底歌词：直连参考已冻结、MediaSession 外推可能超前，不走 resolve，
            // 只把新读到的中心原始进度交给时间轴（见 AppleFallbackCentralClock）。
            val forwarded = appleFallbackCentralClock.accept(position, activeProviderDelayMs)
            if (forwarded == null) {
                logCentralPositionDiagnostic(position, null, "dropped_apple_fallback_repeat")
                return@dispatchCentralCallback
            }
            maybeCommitPendingOnlineTranslation(forwarded)
            sink?.onPositionChanged(forwarded)
            logCentralPositionDiagnostic(position, forwarded, "forwarded_apple_fallback")
            MediaCardDiagnosticLogger.logLazy(
                stage = "central",
                event = "position_forwarded",
                positionSample = true,
            ) { "rawPosition=$position,forwardedPosition=$forwarded,apple=true,fallback=true,sink=${sink != null}" }
            return@dispatchCentralCallback
        }
        appleFallbackCentralClock.reset()
        val adjustedPosition = (position - activeProviderDelayMs).coerceAtLeast(0L)
        if (centralAppleProviderActive) {
            val resolution = resolveApplePosition(adjustedPosition, explicitSeek = false)
            applePositionState.applyRestorablePosition(resolution)
            logAppleTimingDiagnostic(
                path = "central",
                rawPosition = position,
                adjustedPosition = adjustedPosition,
                resolution = resolution,
            )
            val resolvedPosition = resolution.position
            if (resolvedPosition == null) {
                logCentralPositionDiagnostic(position, null, "dropped_apple_resolution")
                MediaCardDiagnosticLogger.logLazy(
                    stage = "central",
                    event = "position_dropped",
                    reason = "apple_resolution_null",
                    positionSample = true,
                ) { "rawPosition=$position,adjustedPosition=$adjustedPosition" }
                return@dispatchCentralCallback
            }
            maybeCommitPendingOnlineTranslation(resolvedPosition)
            sink?.onPositionChanged(resolvedPosition)
            logCentralPositionDiagnostic(position, resolvedPosition, "forwarded_apple")
            MediaCardDiagnosticLogger.logLazy(
                stage = "central",
                event = "position_forwarded",
                positionSample = true,
            ) { "rawPosition=$position,forwardedPosition=$resolvedPosition,apple=true,sink=${sink != null}" }
            return@dispatchCentralCallback
        }
        maybeCommitPendingOnlineTranslation(adjustedPosition)
        sink?.onPositionChanged(adjustedPosition)
        logCentralPositionDiagnostic(position, adjustedPosition, "forwarded_non_apple")
        MediaCardDiagnosticLogger.logLazy(
            stage = "central",
            event = "position_forwarded",
            positionSample = true,
        ) { "rawPosition=$position,forwardedPosition=$adjustedPosition,apple=false,sink=${sink != null}" }
    }


    override fun onSeekTo(position: Long) = dispatchCentralCallback(generation) {
        val blocked = isCentralPlayerBlockedByMediaSession()
        MediaCardDiagnosticLogger.log(
            stage = "central",
            event = "seek_callback",
            details = "rawPosition=$position,activePlayer=${MediaCardDiagnosticLogger.sanitize(activeCentralPlayerPackageName)},blocked=$blocked,apple=$centralAppleProviderActive,sink=${sink != null}",
            positionSample = true,
        )
        if (!hasActiveCentralPlayer()) return@dispatchCentralCallback
        if (blocked) return@dispatchCentralCallback
        if (centralAppleProviderActive && fallbackSongActive) return@dispatchCentralCallback
        val adjustedPosition = (position - activeProviderDelayMs).coerceAtLeast(0L)
        if (centralAppleProviderActive) {
            val resolution = resolveApplePosition(adjustedPosition, explicitSeek = true)
            applePositionState.applyRestorablePosition(resolution)
            logAppleTimingDiagnostic(
                path = "central_seek",
                rawPosition = position,
                adjustedPosition = adjustedPosition,
                resolution = resolution,
                force = true,
            )
            val resolvedPosition = resolution.position ?: run {
                MediaCardDiagnosticLogger.log(
                    stage = "central",
                    event = "seek_dropped",
                    reason = "apple_resolution_null",
                    details = "rawPosition=$position,adjustedPosition=$adjustedPosition",
                    positionSample = true,
                )
                return@dispatchCentralCallback
            }
            maybeCommitPendingOnlineTranslation(resolvedPosition)
            sink?.onSeekTo(resolvedPosition)
            MediaCardDiagnosticLogger.log(
                stage = "central",
                event = "seek_forwarded",
                details = "rawPosition=$position,forwardedPosition=$resolvedPosition,apple=true,sink=${sink != null}",
                positionSample = true,
            )
            return@dispatchCentralCallback
        }
        maybeCommitPendingOnlineTranslation(adjustedPosition)
        sink?.onSeekTo(adjustedPosition)
        MediaCardDiagnosticLogger.log(
            stage = "central",
            event = "seek_forwarded",
            details = "rawPosition=$position,forwardedPosition=$adjustedPosition,apple=false",
            positionSample = true,
        )
    }

    override fun onReceiveText(text: String?) = dispatchCentralCallback(generation) {
        val controlFrame = OfficialProviderSubscriberControlFrame.inspect(text)
        if (controlFrame.consumed) {
            val providerPackage = activeProviderPackageName
            val playerPackage = activeCentralPlayerPackageName
            val result = if (
                controlFrame.animatedArtworkFrame != null &&
                !providerPackage.isNullOrBlank() &&
                !playerPackage.isNullOrBlank()
            ) {
                StandbyAnimatedArtworkCache.accept(
                    providerPackageName = providerPackage,
                    playerPackageName = playerPackage,
                    frame = controlFrame.animatedArtworkFrame,
                ).name
            } else if (
                controlFrame.frame != null &&
                !providerPackage.isNullOrBlank() &&
                !playerPackage.isNullOrBlank()
            ) {
                NextTrackMetadataCache.accept(
                    providerPackageName = providerPackage,
                    playerPackageName = playerPackage,
                    frame = controlFrame.frame,
                ).name
            } else {
                "FILTERED_WITHOUT_CACHE"
            }
            if (BuildConfig.DEBUG) {
                HookLogger.i(
                    TAG,
                    "外置 Central 控制帧已消费: result=$result, " +
                        "provider=$providerPackage, player=$playerPackage",
                )
            }
            return@dispatchCentralCallback
        }
        if (!hasActiveCentralPlayer()) return@dispatchCentralCallback
        if (centralAppleProviderActive && fallbackSongActive) return@dispatchCentralCallback
        diagnostic("忽略来源侧纯文本帧；统一时间轴只接受完整 Song")
    }

    // 提供器只负责提供歌词内容；翻译和罗马音是否显示由 HyperLyrics Enhanced 显示端配置决定。
    override fun onDisplayTranslationChanged(isDisplayTranslation: Boolean) = Unit

    override fun onDisplayRomaChanged(isDisplayRoma: Boolean) = Unit
}

}
