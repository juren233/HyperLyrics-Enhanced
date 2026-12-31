package com.juren233.hyperlyricsenhanced.service.source

import com.juren233.hyperlyricsenhanced.common.coroutines.ModuleDispatchers
import android.content.Context
import androidx.core.app.NotificationManagerCompat
import androidx.core.graphics.toColorInt
import com.juren233.hyperlyricsenhanced.common.image.AlbumImageHelper
import com.juren233.hyperlyricsenhanced.lyric.ConfigRepository
import com.juren233.hyperlyricsenhanced.lyric.DynamicLyricData
import com.juren233.hyperlyricsenhanced.lyric.LrcLine
import com.juren233.hyperlyricsenhanced.service.NotificationPresenter
import com.juren233.hyperlyricsenhanced.service.scheduler.LyricScheduler
import com.juren233.hyperlyricsenhanced.service.scheduler.LyricSchedulerListener
import com.juren233.hyperlyricsenhanced.utils.LogManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.ClassicAodSongInfoConfig
import com.juren233.hyperlyricsenhanced.common.ServiceConstants
import com.juren233.hyperlyricsenhanced.common.UIConstants

class AppLyricSink(
    private val context: Context,
    private val scope: CoroutineScope,
    private val notificationPresenter: NotificationPresenter
) : LyricSchedulerListener {
    @Volatile
    private var currentSongIdentifier = ""
    private var cachedNotificationEnabled = false
    private var lastPermissionCheckTime = 0L
    private val permissionCheckInterval = 30_000L

    @Volatile
    private var cachedLyricLines: List<LrcLine>? = null
    @Volatile
    private var cachedLyricKey: AppLyricRawKey? = null

    private val sourceManager = ServiceSourceManager(context)
    private val lyricScheduler = LyricScheduler(context, scope, this)

    private var collectJob: Job? = null
    private var fetchJob: Job? = null
    @Volatile
    private var isCurrentlyPlaying: Boolean = false
    @Volatile
    private var lastDispatchedLrc: String = ""
    @Volatile
    private var lastDispatchedTargetText: String? = null
    @Volatile
    private var lastDispatchedHasScrollLyrics: Boolean = false
    @Volatile
    private var currentSyncData: SyncData? = null

    /**
     * 取词代次。新 fetch 启动、切歌、停止、清空状态时自增；
     * getLyrics 路径无挂起点，被 cancel 的旧 fetch 仍会跑完，必须凭代次拒绝回写，
     * 否则新旧两个 fetch 完成回调并发重启调度器（Issue #34 孤儿 ticker 的源头）。
     */
    private val fetchGeneration = AtomicLong(0L)

    fun startCollecting(lyricUpdateFlow: Flow<SyncData>, newSongFlow: Flow<Unit>) {
        collectJob = scope.launch(ModuleDispatchers.Default) {
            lyricUpdateFlow.conflate().collectLatest { data -> processSyncData(data) }
        }
        scope.launch {
            newSongFlow.collect {
                fetchJob?.cancel()
                fetchJob = null
                fetchGeneration.incrementAndGet()
                lyricScheduler.stop()
            }
        }
    }

    fun stop() {
        collectJob?.cancel()
        collectJob = null
        fetchJob?.cancel()
        fetchJob = null
        fetchGeneration.incrementAndGet()
        lyricScheduler.stop()
    }

    fun clearState() {
        fetchJob?.cancel()
        fetchJob = null
        fetchGeneration.incrementAndGet()
        currentSongIdentifier = ""
        isCurrentlyPlaying = false
        cachedLyricLines = null
        cachedLyricKey = null
        lastDispatchedLrc = ""
        lastDispatchedTargetText = null
        lastDispatchedHasScrollLyrics = false
        lyricScheduler.stop()
        DynamicLyricData.updateLoadingAlbumArt(false)
        DynamicLyricData.updateFetchingLyrics(false)
        DynamicLyricData.updateAnchor(0L, false)
        DynamicLyricData.updateTrackInfo("", "", "")
        DynamicLyricData.updateRightTitles(" ", " ", " ", " ", 0L, false, "")
        notificationPresenter.clearNotifications()
    }

    private suspend fun processSyncData(data: SyncData) {
        if (data.currentPackageName.isEmpty()) {
            clearState()
            return
        }

        val sp = context.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE)
        val enableDynamicIsland = sp.getBoolean(RootConstants.KEY_HOOK_ENABLE_DYNAMIC_ISLAND, RootConstants.DEFAULT_HOOK_ENABLE_DYNAMIC_ISLAND)
        val classicAodSongInfoEnabled = sp.getBoolean(
            RootConstants.KEY_HOOK_ENABLE_AOD_LYRICS,
            RootConstants.DEFAULT_HOOK_ENABLE_AOD_LYRICS,
        ) && ClassicAodSongInfoConfig.displayStyle(sp) ==
            RootConstants.AOD_SONG_INFO_DISPLAY_STYLE_FOCUS_NOTIFICATION
        val pauseListening = !enableDynamicIsland && !classicAodSongInfoEnabled
        val isWhitelisted = ConfigRepository.whitelistState.value.contains(data.currentPackageName)
        LogManager.d(
            "AppLyricSink",
            "processSyncData: 超级岛开关=$enableDynamicIsland, 自定义AOD歌曲信息=$classicAodSongInfoEnabled, " +
                "白名单通过=$isWhitelisted, pkg=${data.currentPackageName}"
        )

        if (pauseListening || (!isWhitelisted && !classicAodSongInfoEnabled)) {
            isCurrentlyPlaying = false
            DynamicLyricData.updateAnchor(data.position, false)
            DynamicLyricData.updateRightTitles(
                islandText = " ",
                notificationText = " ",
                newSongLyric = " ",
                newSongInfo = " ",
                newDuration = 0L,
                newIsPlaying = false,
                newPackageName = data.currentPackageName
            )
            return
        }

        val now = System.currentTimeMillis()
        if (now - lastPermissionCheckTime > permissionCheckInterval) {
            cachedNotificationEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
            lastPermissionCheckTime = now
        }
        if (!cachedNotificationEnabled) {
            LogManager.w("AppLyricSink", "通知权限未授予，跳过处理")
            return
        }

        DynamicLyricData.updateAnchor(data.position, data.isPlaying)

        val isSongChanged = data.isNewSong || currentSongIdentifier != data.identifier

        if (isSongChanged) {
            val progressColorEnabled = sp.getBoolean(ServiceConstants.KEY_NOTIFICATION_PROGRESS_COLOR, ServiceConstants.DEFAULT_NOTIFICATION_PROGRESS_COLOR)
            val highlightColorEnabled = sp.getBoolean(ServiceConstants.KEY_NOTIFICATION_HIGHLIGHT_COLOR, ServiceConstants.DEFAULT_NOTIFICATION_HIGHLIGHT_COLOR)
            val songInfoHighlightColorEnabled = sp.getBoolean(ServiceConstants.KEY_NOTIFICATION_SONG_INFO_HIGHLIGHT_COLOR, ServiceConstants.DEFAULT_NOTIFICATION_SONG_INFO_HIGHLIGHT_COLOR)

            val shouldExtract = progressColorEnabled || highlightColorEnabled || songInfoHighlightColorEnabled

            val colors = if (shouldExtract) {
                AlbumImageHelper.extractColors(data.albumBitmap)
            } else {
                val default = "#E0E0E0".toColorInt()
                AlbumImageHelper.ExtractedColors(default, default)
            }
            LogManager.d("AppLyricSink", "正在提取封面取色: 主色=${String.format("#%06X", 0xFFFFFF and colors.main)}, 次色=${String.format("#%06X", 0xFFFFFF and colors.secondary)}")
            DynamicLyricData.updateColor(colors.main, colors.secondary)
        }

        // 1. 新歌初始化与缓存清空
        if (isSongChanged) {
            fetchJob?.cancel()
            fetchJob = null
            cachedLyricLines = null
            cachedLyricKey = null
            currentSongIdentifier = data.identifier
            lyricScheduler.stop()

            // 一切歌，就发送 艺术家 - 标题 的通知，当作占位符
            val placeholder = if (data.identityArtist.isNotBlank()) {
                "${data.identityArtist} - ${data.identityTitle}"
            } else {
                data.identityTitle
            }
            lastDispatchedLrc = placeholder
            dispatchPresenterLyricContent(placeholder, data, false)
            notificationPresenter.updateState(DynamicLyricData.currentState, force = true)
        }

        val playStateChanged = data.isPlaying != isCurrentlyPlaying
        isCurrentlyPlaying = data.isPlaying
        currentSyncData = data

        val lyricSource = sp.getInt(ServiceConstants.KEY_SERVICE_LYRIC_SOURCE, ServiceConstants.DEFAULT_SERVICE_LYRIC_SOURCE)

        // 2. 本地元数据与在线歌词获取和解析（如果在歌曲生命周期中延迟到达或需要重新解析）
        val source = sourceManager.getSource(lyricSource)
        val currentRawKey = AppLyricRawKey.forSource(lyricSource, data.lyricInfoRaw, data.lyricRaw)

        val needFetchLyrics = AppLyricRawKey.shouldRefetch(
            cachedLines = cachedLyricLines,
            fetchInFlight = fetchJob != null,
            cachedKey = cachedLyricKey,
            currentKey = currentRawKey,
        )

        if (needFetchLyrics && lyricSource != ServiceConstants.LYRIC_SOURCE_TITLE) {
            fetchJob?.cancel()
            val generation = fetchGeneration.incrementAndGet()
            fetchJob = scope.launch(ModuleDispatchers.IO) {
                val isOnline = lyricSource == ServiceConstants.LYRIC_SOURCE_ONLINE
                if (isOnline) {
                    DynamicLyricData.updateFetchingLyrics(true)
                }

                val rawLines = source.getLyrics(data)

                if (isOnline) {
                    DynamicLyricData.updateFetchingLyrics(false)
                }

                // getLyrics 无挂起点，被更新的取词取代后仍会跑到这里：凭代次拒绝回写，
                // 防止新旧 fetch 双完成并发重启调度器。
                if (currentSongIdentifier == data.identifier && fetchGeneration.get() == generation) {
                    if (!rawLines.isNullOrEmpty()) {
                        cachedLyricLines = rawLines
                        cachedLyricKey = currentRawKey
                        lastDispatchedLrc = ""
                        lyricScheduler.updateLyrics(rawLines, isSongChanged)
                        lyricScheduler.updateSyncData(data)
                        lyricScheduler.startSchedulers(isSongChanged, playStateChanged)
                        notificationPresenter.updateState(DynamicLyricData.currentState, force = true)
                    } else {
                        // 歌词拉取完成但为空，代表“歌词源无数据”静态状态
                        cachedLyricLines = emptyList()
                        cachedLyricKey = currentRawKey
                        lyricScheduler.updateLyrics(null, isSongChanged)

                        val noLyricText = context.getString(com.juren233.hyperlyricsenhanced.R.string.no_lyric_data)
                        lastDispatchedLrc = noLyricText
                        dispatchPresenterLyricContent(noLyricText, data, false)
                        notificationPresenter.updateState(DynamicLyricData.currentState, force = true)
                    }
                }
            }
        } else if (lyricSource == ServiceConstants.LYRIC_SOURCE_TITLE && cachedLyricLines == null) {
            // 如果是 Title 模式本身，切歌后立刻标记 cachedLyricLines 为 emptyList 以终止“获取中”挂起态，走静态标题通道
            cachedLyricLines = emptyList()
        }

        // 3. 通知分发与调度器控制
        val linesCache = cachedLyricLines
        if (linesCache != null) {
            if (linesCache.isNotEmpty()) {
                // 有有效的滚动歌词：更新调度状态
                lyricScheduler.updateSyncData(data)
                lyricScheduler.startSchedulers(isSongChanged, playStateChanged)
            } else {
                // 静态无歌词状态，或者 Title 模式
                if (lyricSource == ServiceConstants.LYRIC_SOURCE_TITLE) {
                    val titleChanged = data.dynamicTitle != lastDispatchedLrc
                    if (isSongChanged || playStateChanged || titleChanged) {
                        lastDispatchedLrc = data.dynamicTitle
                        dispatchPresenterLyricContent(data.dynamicTitle, data, false)
                        notificationPresenter.updateState(DynamicLyricData.currentState, force = isSongChanged || playStateChanged)
                    }
                } else {
                    // “歌词源无数据”静态通知：仅在状态改变或歌曲切换时发送，不跑 Ticker 调度器
                    val noLyricText = context.getString(com.juren233.hyperlyricsenhanced.R.string.no_lyric_data)
                    val textChanged = noLyricText != lastDispatchedLrc
                    if (isSongChanged || playStateChanged || textChanged) {
                        lastDispatchedLrc = noLyricText
                        dispatchPresenterLyricContent(noLyricText, data, false)
                        notificationPresenter.updateState(DynamicLyricData.currentState, force = isSongChanged || playStateChanged)
                    }
                }

                // 进度条依然可以在后台运行（若有配置开启），但歌词 ticker 不会启动
                if (isSongChanged || playStateChanged) {
                    lyricScheduler.updateSyncData(data)
                    lyricScheduler.startSchedulers(isSongChanged, playStateChanged)
                }
            }
        }
    }

    override fun onLyricTick(lyricText: String, data: SyncData) {
        dispatchPresenterLyricContent(lyricText, data, true)
        notificationPresenter.updateState(DynamicLyricData.currentState, force = true)
    }

    fun refreshDisplayedLyric() {
        val data = currentSyncData ?: return
        val targetText = lastDispatchedTargetText ?: return
        if (!lastDispatchedHasScrollLyrics) return
        notificationPresenter.dispatchLyricContent(targetText, data, true)
        notificationPresenter.updateState(DynamicLyricData.currentState, force = true)
    }

    private fun dispatchPresenterLyricContent(
        targetText: String,
        data: SyncData,
        hasScrollLyrics: Boolean,
    ) {
        lastDispatchedTargetText = targetText
        lastDispatchedHasScrollLyrics = hasScrollLyrics
        notificationPresenter.dispatchLyricContent(targetText, data, hasScrollLyrics)
    }

    override fun onProgressTick(progressPercent: Float) {
        DynamicLyricData.emitProgress(progressPercent)
    }
}

internal data class AppLyricRawKey(
    val lyricInfoRaw: String?,
    val lyricRaw: String?,
) {
    val hasAnyContent: Boolean
        get() = !lyricInfoRaw.isNullOrBlank() || !lyricRaw.isNullOrBlank()

    companion object {
        fun forSource(lyricSource: Int, lyricInfoRaw: String?, lyricRaw: String?): AppLyricRawKey = when (lyricSource) {
            ServiceConstants.LYRIC_SOURCE_AUTO -> AppLyricRawKey(lyricInfoRaw, lyricRaw)
            ServiceConstants.LYRIC_SOURCE_LYRIC_INFO -> AppLyricRawKey(lyricInfoRaw, null)
            ServiceConstants.LYRIC_SOURCE_LRC -> AppLyricRawKey(null, lyricRaw)
            else -> AppLyricRawKey(null, null)
        }

        fun shouldRefetch(
            cachedLines: List<LrcLine>?,
            fetchInFlight: Boolean,
            cachedKey: AppLyricRawKey?,
            currentKey: AppLyricRawKey,
        ): Boolean = (cachedLines == null && !fetchInFlight) ||
            (currentKey.hasAnyContent && currentKey != cachedKey)
    }
}
