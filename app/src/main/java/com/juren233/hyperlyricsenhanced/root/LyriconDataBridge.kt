package com.juren233.hyperlyricsenhanced.root

import android.os.SystemClock
import com.juren233.hyperlyricsenhanced.common.IslandPureMusicPolicy
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.lyric.LyricMetadataKeys
import com.juren233.hyperlyricsenhanced.common.lyric.PlainLyricTextFallback
import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.model.Song
import com.juren233.hyperlyricsenhanced.lyric.model.extensions.TimingNavigator
import com.juren233.hyperlyricsenhanced.lyric.model.interfaces.IRichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.model.lyricMetadataOf
import com.juren233.hyperlyricsenhanced.lyric.source.StateResetter
import com.juren233.hyperlyricsenhanced.lyric.view.InterludeTracker
import com.juren233.hyperlyricsenhanced.lyric.view.SongPreprocessor
import com.juren233.hyperlyricsenhanced.lyric.view.TimedLine
import com.juren233.hyperlyricsenhanced.lyric.view.TitleSlot
import com.juren233.hyperlyricsenhanced.lyric.view.UntimedLyricPolicy
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
import com.juren233.hyperlyricsenhanced.root.diagnostics.SystemUiLyricDiagnostics
import com.juren233.hyperlyricsenhanced.root.utils.DisplayDiagnosticLogger
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger
import com.juren233.hyperlyricsenhanced.root.utils.MediaCardDiagnosticLogger

object LyriconDataBridge : StateResetter {

    private val playbackPositionEstimator = PlaybackPositionEstimator()

    val versionCounter = java.util.concurrent.atomic.AtomicInteger(0)

    /** 仅真实换歌与状态清空递增；同曲内容刷新与翻译叠加保持不变，避免 Standby 误判为换歌重置。 */
    val songVersionCounter = java.util.concurrent.atomic.AtomicInteger(0)

    @Volatile
    var currentSong: Song? = null

    @Volatile
    var currentSongName: String? = null

    @Volatile
    var currentLyric: String? = null

    @Volatile
    var currentLyricLine: IRichLyricLine? = null

    @Volatile
    var currentNextLyricLine: IRichLyricLine? = null

    @Volatile
    private var currentUnmergedLyricLine: IRichLyricLine? = null

    @Volatile
    internal var currentInterludeType: InterludeTracker.Type? = null
        private set

    @Volatile
    var currentPosition: Long = 0L

    @Volatile
    var currentPlaybackState: Boolean? = null
        private set

    @Volatile
    var activePackageName: String? = null

    @Volatile
    var currentLyricPackageName: String? = null

    /** 是否处于纯文本模式（部分 Provider 通过 onSendText 推送） */
    @Volatile
    var isTextMode: Boolean = false

    /** AI 翻译完成后的回调，由 LyriconSource 设置 */
    var onAiTranslationComplete: (() -> Unit)? = null

    private val songChangedListeners =
        java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    fun addSongChangedListener(listener: () -> Unit) {
        songChangedListeners.add(listener)
    }

    fun removeSongChangedListener(listener: () -> Unit) {
        songChangedListeners.remove(listener)
    }

    /**
     * 显示内容可能变了（换歌、换句、播放/暂停、换播放器、清空）时通知；只有设置页预览订阅当前播放时才有监听者。
     * 回调在更新发生的线程上同步调用，监听者只能做投递这类轻量操作。
     */
    private val displayChangedListeners =
        java.util.concurrent.CopyOnWriteArrayList<() -> Unit>()

    fun addDisplayChangedListener(listener: () -> Unit) {
        displayChangedListeners.addIfAbsent(listener)
    }

    fun removeDisplayChangedListener(listener: () -> Unit) {
        displayChangedListeners.remove(listener)
    }

    private fun notifyDisplayChanged() {
        if (displayChangedListeners.isEmpty()) return
        displayChangedListeners.forEach { listener -> runCatching(listener) }
    }

    fun updateLyricPackage(packageName: String?) {
        val previousPackage = currentLyricPackageName
        MediaCardDiagnosticLogger.log(
            stage = "bridge",
            event = "package_update_begin",
            details = "incomingPackage=${MediaCardDiagnosticLogger.sanitize(packageName)}",
        )
        activePackageName = packageName
        currentLyricPackageName = packageName
        if (SystemUiLyricDiagnostics.enabled && previousPackage != packageName) {
            syncDiagnosticBridgeState()
            SystemUiLyricDiagnostics.record(
                stage = "bridge",
                event = "bridge_package_updated",
                playerPkg = packageName.orEmpty(),
            )
        }
        DisplayDiagnosticLogger.log(
            channel = "BRIDGE",
            result = if (packageName.isNullOrBlank()) "skipped" else "accepted",
            reason = if (packageName.isNullOrBlank()) "package_missing" else "package_updated",
        )
        MediaCardDiagnosticLogger.log(
            stage = "bridge",
            event = "package_update_complete",
            details = "package=${MediaCardDiagnosticLogger.sanitize(packageName)}",
        )
        notifyDisplayChanged()
    }

    @Volatile
    private var earlyNextLinePreviewMs: Long? = null

    fun configureEarlyNextLinePreview(mode: Int, customMs: Int) {
        earlyNextLinePreviewMs = when (mode) {
            1 -> 0L
            2 -> 100L
            3 -> 200L
            4 -> 300L
            5 -> 400L
            RootConstants.EARLY_NEXT_LINE_PREVIEW_CUSTOM -> customMs.coerceAtLeast(0).toLong()
            else -> null
        }
    }

    /** Select only the immediate successor; keep its original word and translation timing. */
    private fun earlyNextLinePreview(line: TimedLine?, position: Long): TimedLine? {
        val advanceMs = earlyNextLinePreviewMs ?: return null
        line ?: return null
        if (line.metadata?.getBoolean(SongPreprocessor.KEY_TITLE_LINE) == true ||
            line.metadata?.getBoolean(LyricMetadataKeys.INSTRUMENTAL) == true ||
            line.end <= line.begin
        ) return null
        val next = line.next ?: return null
        if (next.begin <= line.begin || next.text.isNullOrBlank() ||
            next.metadata?.getBoolean(SongPreprocessor.KEY_TITLE_LINE) == true ||
            next.metadata?.getBoolean(LyricMetadataKeys.INSTRUMENTAL) == true
        ) return null
        val previewStart = (line.end - advanceMs).coerceAtLeast(line.begin)
        return next.takeIf { position >= previewStart && position < next.begin }
    }

    internal data class PreviewLyricLines(
        val current: IRichLyricLine?,
        val next: IRichLyricLine?,
        val previousLines: List<IRichLyricLine> = emptyList(),
        val nextLines: List<IRichLyricLine> = emptyList(),
    )

    private const val MAX_PREVIEW_PREV_LINES = 1
    private const val MAX_PREVIEW_NEXT_LINES = 4

    internal data class LyricTimelineSnapshot(
        val lines: List<IRichLyricLine>,
        val currentIndex: Int,
        val isTextMode: Boolean,
        val version: Int,
        val songVersion: Int = version,
        val isUntimed: Boolean = false,
    )

    private const val INTERLUDE_INDICATOR_TEXT = "•••"

    @Volatile
    private var isUntimedSong: Boolean = false

    /** 断点 C：多行纯文本回调保留完整正文（>=3 个有效正文行），供 timelineSnapshot 输出完整多行无时间轴歌词。 */
    @Volatile
    private var plainTextUntimedLines: List<IRichLyricLine> = emptyList()

    @Volatile
    private var timingNavigator: TimingNavigator<TimedLine> = TimingNavigator(emptyArray())
    @Volatile
    private var preparedTimelineLines: List<TimedLine> = emptyList()
    private var unmergedTimingNavigator: TimingNavigator<TimedLine> = TimingNavigator(emptyArray())
    private var interludeTracker = InterludeTracker()
    private var currentInterlude: InterludeTracker.Interlude? = null
    private var currentInterludeLine: IRichLyricLine? = null
    @Volatile
    private var lastPreviewLyricLine: IRichLyricLine? = null

    fun updateSong(song: Song?) {
        MediaCardDiagnosticLogger.log(
            stage = "bridge",
            event = "song_update_begin",
            details = "incomingId=${MediaCardDiagnosticLogger.sanitize(song?.id)},incomingTitle=${MediaCardDiagnosticLogger.sanitize(song?.name)},incomingLines=${song?.lyrics.orEmpty().size}",
        )
        HookLogger.d("LyriconDataBridge", "歌曲变更: ${song?.name}")
        LyricsAvailability.reset()
        isTextMode = false
        isUntimedSong = false
        plainTextUntimedLines = emptyList()
        currentSong = song
        currentSongName = song?.name
        currentLyric = null
        currentLyricLine = null
        currentNextLyricLine = null
        currentUnmergedLyricLine = null
        currentPosition = 0L
        playbackPositionEstimator.reset()
        currentInterludeType = null
        currentInterlude = null
        currentInterludeLine = null
        lastPreviewLyricLine = null

        versionCounter.incrementAndGet()
        songVersionCounter.incrementAndGet()

        if (song != null) {
            prepareSong(song)
        } else {
            pureMusicCandidateTexts = null
            isUntimedSong = false
            timingNavigator = TimingNavigator(emptyArray())
            preparedTimelineLines = emptyList()
            unmergedTimingNavigator = TimingNavigator(emptyArray())
            interludeTracker = InterludeTracker()
        }
        DisplayDiagnosticLogger.log(
            channel = "BRIDGE",
            result = if (song == null) "cleared" else "accepted",
            reason = if (song == null) "song_cleared" else if (song.lyrics.isNullOrEmpty()) {
                "song_without_lyrics"
            } else {
                "song_updated"
            },
        )
        MediaCardDiagnosticLogger.log(
            stage = "bridge",
            event = "song_update_complete",
            reason = if (song == null) "cleared" else "prepared",
            details = "incomingId=${MediaCardDiagnosticLogger.sanitize(song?.id)},version=${versionCounter.get()}",
        )
        if (song != null) {
            songChangedListeners.forEach { listener -> listener() }
        }
        if (SystemUiLyricDiagnostics.enabled) {
            syncDiagnosticBridgeState()
            val lines = song?.lyrics.orEmpty()
            SystemUiLyricDiagnostics.record(
                stage = "bridge",
                event = "bridge_song_updated",
                reason = if (song == null) "cleared" else if (lines.isEmpty()) "empty_lyrics" else "has_lyrics",
                playerPkg = (currentLyricPackageName ?: activePackageName).orEmpty(),
                trackRef = currentTrackRef(),
                lines = lines.size,
                nonBlankLines = lines.count { !it.text.isNullOrBlank() },
                durationMs = song?.duration,
                playing = currentPlaybackState,
                extra = {
                    mapOf(
                        "hasSong" to (song != null).toString(),
                        "songVer" to songVersionCounter.get().toString(),
                        "ver" to versionCounter.get().toString(),
                    )
                },
            )
        }
        notifyDisplayChanged()
    }

    fun replaceSameSongContent(song: Song): Boolean {
        val previousSong = currentSong ?: return false
        if (!isSameSong(previousSong, song)) return false

        HookLogger.d("LyriconDataBridge", "同曲内容更新: ${song.name}")
        LyricsAvailability.reset()
        isTextMode = false
        isUntimedSong = false
        plainTextUntimedLines = emptyList()
        currentSong = song
        currentSongName = song.name
        currentInterludeType = null
        currentInterlude = null
        currentInterludeLine = null
        lastPreviewLyricLine = null
        prepareSong(song)
        versionCounter.incrementAndGet()
        if (SystemUiLyricDiagnostics.enabled) {
            syncDiagnosticBridgeState()
            val lines = song.lyrics.orEmpty()
            SystemUiLyricDiagnostics.record(
                stage = "bridge",
                event = "bridge_same_song_replaced",
                playerPkg = (currentLyricPackageName ?: activePackageName).orEmpty(),
                trackRef = currentTrackRef(),
                lines = lines.size,
                nonBlankLines = lines.count { !it.text.isNullOrBlank() },
                durationMs = song.duration,
                playing = currentPlaybackState,
                extra = {
                    mapOf(
                        "songVer" to songVersionCounter.get().toString(),
                        "ver" to versionCounter.get().toString(),
                    )
                },
            )
        }
        DisplayDiagnosticLogger.log(
            channel = "BRIDGE",
            result = "accepted",
            reason = "same_song_content_replaced",
        )
        notifyDisplayChanged()
        return true
    }

    fun applyTranslation(translatedSong: Song) {
        currentSong = translatedSong
        currentInterludeType = null
        currentInterlude = null
        currentInterludeLine = null
        lastPreviewLyricLine = null
        prepareSong(translatedSong)
        applyPosition(currentPosition)
        if (SystemUiLyricDiagnostics.enabled) {
            syncDiagnosticBridgeState()
            val lines = translatedSong.lyrics.orEmpty()
            SystemUiLyricDiagnostics.record(
                stage = "bridge",
                event = "bridge_translation_applied",
                playerPkg = (currentLyricPackageName ?: activePackageName).orEmpty(),
                trackRef = currentTrackRef(),
                lines = lines.size,
                nonBlankLines = lines.count { !it.text.isNullOrBlank() },
                extra = { mapOf("ver" to versionCounter.get().toString()) },
            )
        }
        notifyDisplayChanged()
    }

    /** 去掉占位标题行后的歌词行文本；null 表示当前没有歌曲，不参与纯音乐判定。 */
    @Volatile
    private var pureMusicCandidateTexts: List<String?>? = null

    /** 只读快照，供全屏 Standby 区分「加载中空列表」与「关键词命中的纯音乐」。 */
    fun pureMusicCandidateTextsSnapshot(): List<String?>? = pureMusicCandidateTexts

    /** 当前歌曲是否为纯音乐；没有歌曲、纯文本模式一律返回 false。 */
    fun isPureMusic(normalizedKeywords: Set<String>): Boolean {
        if (isTextMode) return false
        val texts = pureMusicCandidateTexts ?: return false
        // 「歌曲信息」状态由槽位配置在热路径上判定；文本列表随歌曲整体替换、关键词集合按原始串缓存，
        // 两者引用都没变时结果不变。
        pureMusicMemo?.takeIf { it.texts === texts && it.keywords === normalizedKeywords }
            ?.let { return it.result }
        return IslandPureMusicPolicy.isPureMusic(texts, normalizedKeywords).also {
            pureMusicMemo = PureMusicMemo(texts, normalizedKeywords, it)
        }
    }

    private class PureMusicMemo(
        val texts: List<String?>,
        val keywords: Set<String>,
        val result: Boolean,
    )

    @Volatile
    private var pureMusicMemo: PureMusicMemo? = null

    /** 仅 debug 诊断：当前纯音乐候选文本的摘要。 */
    fun pureMusicDiagnostic(): String {
        val texts = pureMusicCandidateTexts ?: return "texts=null,textMode=$isTextMode"
        val visible = texts.filter { !IslandPureMusicPolicy.normalize(it).isEmpty() }
        return "textMode=$isTextMode,lines=${texts.size},visible=${visible.size}," +
            "first=${visible.take(3).map { (it ?: "").take(20) }}"
    }

    private fun prepareSong(song: Song) {
        val rawLyrics = song.lyrics.orEmpty()
        val appleNativeUntimed = song.metadata
            ?.getString(LyricMetadataKeys.APPLE_NATIVE_LYRICS_UNTIMED)
            ?.toBoolean() == true
        isUntimedSong = UntimedLyricPolicy.isUntimedLyrics(
            lines = rawLyrics,
            appleNativeUntimed = appleNativeUntimed,
        )
        pureMusicCandidateTexts = rawLyrics
            .filter { it.metadata?.getBoolean(SongPreprocessor.KEY_TITLE_LINE) != true }
            .map { it.text }
        val mergeOverlappingLyrics =
            currentLyricPackageName == OfficialProviderCatalog.APPLE_MUSIC_PACKAGE_NAME
        val lines = SongPreprocessor(
            placeholder = TitleSlot.NAME_ARTIST,
            mergeOverlappingLyrics = mergeOverlappingLyrics,
        ).prepare(song)
        val unmergedLines = if (mergeOverlappingLyrics) {
            SongPreprocessor(
                placeholder = TitleSlot.NAME_ARTIST,
                mergeOverlappingLyrics = false,
            ).prepare(song)
        } else {
            lines
        }
        timingNavigator = TimingNavigator(lines.toTypedArray())
        preparedTimelineLines = java.util.Collections.unmodifiableList(
            lines.filter { line ->
                line.metadata?.getBoolean(SongPreprocessor.KEY_TITLE_LINE) != true &&
                    !(line.text.isNullOrBlank() && line.secondary.isNullOrBlank())
            }
        )
        unmergedTimingNavigator = TimingNavigator(unmergedLines.toTypedArray())
        interludeTracker = InterludeTracker(lines)
    }

    fun updatePosition(position: Long): Boolean {
        playbackPositionEstimator.update(position, monotonicTimeMs())
        val changed = applyPosition(position)
        MediaCardDiagnosticLogger.logLazy(
            stage = "bridge",
            event = "position_applied",
            positionSample = true,
        ) { "position=$position,lyricChanged=$changed" }
        return changed
    }

    fun updateEstimatedPosition(position: Long): Boolean = applyPosition(position)

    fun estimatedPosition(): Long? =
        playbackPositionEstimator.estimate(monotonicTimeMs())

    /**
     * 预计显示行下一次可能变化的最早时刻（歌词时间轴毫秒），供位置轮询「到期唤醒」。
     * 行进、提前预览、间奏的切换点全部落在「当前行结束、下一行起点」及其预览提前量
     * 附近；这里保守取四者的最小值——宁可早醒一次空转再重排，不可晚醒漏切句。
     * 无歌词/纯文本模式返回 null，由调用方退回各自的慢档节拍。
     */
    fun nextDisplayChangeMs(position: Long): Long? {
        if (isTextMode || isUntimedSong) return null
        if (timingNavigator.size == 0) return null
        val found = timingNavigator.lineAtOrPrevious(position)
        val advanceMs = earlyNextLinePreviewMs ?: 0L
        var best: Long? = null
        fun consider(candidateMs: Long) {
            if (candidateMs > position && (best == null || candidateMs < best!!)) {
                best = candidateMs
            }
        }
        if (found == null) {
            val first = timingNavigator.source.firstOrNull() ?: return null
            consider(first.begin)
            if (advanceMs > 0) consider(first.begin - advanceMs)
        } else {
            consider(found.end)
            if (advanceMs > 0) consider(found.end - advanceMs)
            val next = found.next ?: return best
            consider(next.begin)
            if (advanceMs > 0) consider(next.begin - advanceMs)
        }
        return best
    }

    /**
     * 当前显示行预计被换掉的时刻（歌词时间轴毫秒）：下一句开始、提前预览或间奏指示接手的那一刻。
     * 纯文本模式、间奏指示行、或当前行不在时间轴里时返回 null。
     */
    fun displayLeaveMs(): Long? {
        if (isTextMode || isUntimedSong || timingNavigator.size == 0) return null
        val shown = currentLyricLine as? TimedLine ?: return null
        val advanceMs = earlyNextLinePreviewMs
        // 显示行只会在这几个时刻变化（与 nextDisplayChangeMs 同一组候选），逐个按 applyPosition 的规则推演。
        val candidates = sortedSetOf<Long>()
        fun consider(candidateMs: Long) {
            if (candidateMs > currentPosition) candidates += candidateMs
        }
        consider(shown.end + 1L)
        shown.next?.let { consider(it.begin) }
        if (advanceMs != null) {
            consider(shown.end - advanceMs)
            shown.next?.let { consider(it.begin - advanceMs) }
        }
        for (candidate in candidates) {
            val found = timingNavigator.lineAtOrPrevious(candidate)
            if (interludeTracker.evaluate(candidate, found, null, advanceMs) != null) return candidate
            val display = earlyNextLinePreview(found, candidate) ?: found
            if (!sameLineContent(display, shown)) return candidate
        }
        return null
    }

    fun updatePlaybackState(isPlaying: Boolean) {
        val previousPlayback = currentPlaybackState
        MediaCardDiagnosticLogger.log(
            stage = "bridge",
            event = "playback_state_update",
            details = "isPlaying=$isPlaying,previous=$previousPlayback",
        )
        currentPlaybackState = isPlaying
        playbackPositionEstimator.setPlaying(isPlaying, monotonicTimeMs())
        if (SystemUiLyricDiagnostics.enabled && previousPlayback != isPlaying) {
            syncDiagnosticBridgeState()
            SystemUiLyricDiagnostics.record(
                stage = "bridge",
                event = "bridge_playback_state",
                playerPkg = (currentLyricPackageName ?: activePackageName).orEmpty(),
                trackRef = currentTrackRef(),
                playing = isPlaying,
            )
        }
        DisplayDiagnosticLogger.log(
            channel = "BRIDGE",
            result = "accepted",
            reason = "playback_state_updated",
        )
        notifyDisplayChanged()
    }

    private fun monotonicTimeMs(): Long = try {
        SystemClock.elapsedRealtime()
    } catch (_: RuntimeException) {
        // Local JVM tests use android.jar stubs; Android uses the suspend-aware clock above.
        System.nanoTime() / 1_000_000L
    }

    /** 同一对象，或内容相同的行（时间轴包装 [TimedLine] 比较其包住的原始行）。 */
    private fun sameLineContent(a: IRichLyricLine?, b: IRichLyricLine?): Boolean = when {
        a === b -> true
        a == null || b == null -> false
        a is TimedLine && b is TimedLine -> a.line == b.line
        else -> a == b
    }

    /** 只读预判 [position] 是否会引起当前显示行/间奏切换，用于时间轴驱动避免先切句后被同曲更新打断。 */
    internal fun wouldPositionChangeDisplayLine(position: Long): Boolean {
        if (isTextMode || isUntimedSong) return false
        val song = currentSong ?: return false
        val lyrics = song.lyrics
        if (lyrics.isNullOrEmpty()) return false

        val foundLine = timingNavigator.lineAtOrPrevious(position)
        val previousLine = currentLyricLine
        val previousInterlude = currentInterlude
        val previousLyricText = currentLyric
        val interlude = interludeTracker.evaluate(
            position,
            foundLine,
            previousInterlude,
            earlyNextLinePreviewMs,
        )
        val previewLine = if (interlude == null) earlyNextLinePreview(foundLine, position) else null
        val displayLine = if (interlude != null) {
            if (interlude == previousInterlude) {
                currentInterludeLine
            } else {
                RichLyricLine(
                    begin = interlude.start,
                    end = interlude.end - 1L,
                    duration = interlude.duration,
                    metadata = lyricMetadataOf(
                        LyricMetadataKeys.INSTRUMENTAL to "true",
                        LyricMetadataKeys.INSTRUMENTAL_TYPE to interlude.type.name.lowercase()
                    ),
                    text = INTERLUDE_INDICATOR_TEXT,
                    words = emptyList(),
                )
            }
        } else {
            previewLine ?: foundLine
        }
        val newText = displayLine?.text ?: currentLyric ?: ""
        return !sameLineContent(displayLine, previousLine) || newText != currentLyric
    }

    private fun applyPosition(position: Long): Boolean {
        currentPosition = position
        if (isTextMode) {
            DisplayDiagnosticLogger.log("BRIDGE", "skipped", "text_mode")
            return false
        }
        val song = currentSong ?: run {
            DisplayDiagnosticLogger.log("BRIDGE", "skipped", "no_song")
            return false
        }
        val lyrics = song.lyrics
        if (lyrics.isNullOrEmpty()) {
            DisplayDiagnosticLogger.log("BRIDGE", "skipped", "no_lyrics")
            return false
        }
        if (isUntimedSong) {
            // 无时间轴歌词稳定锚定首行，不伪造播放进度、不产生间奏，也不因全曲共享 begin 跳到末行。
            currentUnmergedLyricLine = null
            val previousLine = currentLyricLine
            val displayLine = preparedTimelineLines.firstOrNull()
            currentInterlude = null
            currentInterludeType = null
            currentInterludeLine = null
            currentLyricLine = displayLine
            currentNextLyricLine = preparedTimelineLines.getOrNull(1)
            val newText = displayLine?.text ?: ""
            val changed = !sameLineContent(displayLine, previousLine) || newText != currentLyric
            currentLyric = newText
            if (changed) {
                DisplayDiagnosticLogger.log(
                    channel = "BRIDGE",
                    result = if (displayLine == null) "skipped" else "accepted",
                    reason = if (displayLine == null) "no_line_for_position" else "untimed_first_line",
                )
                notifyDisplayChanged()
            }
            return changed
        }

        val foundLine = timingNavigator.lineAtOrPrevious(position)
        currentUnmergedLyricLine = unmergedTimingNavigator.lineAtOrPrevious(position)

        val previousLine = currentLyricLine
        val previousInterlude = currentInterlude
        val previousLyricText = currentLyric
        val interlude = interludeTracker.evaluate(
            position,
            foundLine,
            previousInterlude,
            earlyNextLinePreviewMs,
        )
        // 长间奏（>=7s）整段归间奏指示器；提前预览只在间奏之外生效——
        // 短间隙直接预览，间奏尾部按提前量提前切到下一句。
        val previewLine = if (interlude == null) earlyNextLinePreview(foundLine, position) else null
        currentInterlude = interlude
        currentInterludeType = interlude?.type

        val displayLine = if (interlude != null) {
            if (interlude == previousInterlude) {
                currentInterludeLine
            } else {
                RichLyricLine(
                    begin = interlude.start,
                    end = interlude.end - 1L,
                    duration = interlude.duration,
                    metadata = lyricMetadataOf(
                        LyricMetadataKeys.INSTRUMENTAL to "true",
                        LyricMetadataKeys.INSTRUMENTAL_TYPE to interlude.type.name.lowercase()
                    ),
                    text = INTERLUDE_INDICATOR_TEXT,
                    words = emptyList()
                ).also { currentInterludeLine = it }
            }
        } else {
            currentInterludeLine = null
            previewLine ?: foundLine
        }

        if (displayLine != null && !isNonPreviewLyricLine(displayLine)) {
            lastPreviewLyricLine = displayLine
        }

        currentLyricLine = displayLine
        currentNextLyricLine = interlude?.next ?: (previewLine ?: foundLine)?.next
        val newText = displayLine?.text ?: currentLyric ?: ""
        // 同曲内容替换（重发同一份歌词、只改了别的行）后行对象会换新，但内容没变：按值比较，
        // 不当作换句，避免岛/息屏把当前句重新绑定、进度与跑马灯从头开始。
        val changed = !sameLineContent(displayLine, previousLine) || newText != currentLyric

        currentLyric = newText
        if (changed) {
            if (SystemUiLyricDiagnostics.enabled) {
                val interludeNow = interlude != null
                val interludeBefore = previousInterlude != null
                val wasEmpty = previousLine == null || previousLyricText.isNullOrBlank()
                val nowEmpty = displayLine == null || newText.isBlank()
                if (interludeNow != interludeBefore || interlude?.type != previousInterlude?.type) {
                    syncDiagnosticBridgeState()
                    SystemUiLyricDiagnostics.record(
                        stage = "bridge",
                        event = "bridge_interlude_changed",
                        reason = if (interlude != null) interlude.type.name.lowercase() else "exited",
                        playerPkg = (currentLyricPackageName ?: activePackageName).orEmpty(),
                        trackRef = currentTrackRef(),
                        lines = lyrics.size,
                        playing = currentPlaybackState,
                        extra = { mapOf("interlude" to interludeNow.toString()) },
                    )
                } else if (nowEmpty != wasEmpty && !interludeNow) {
                    syncDiagnosticBridgeState()
                    SystemUiLyricDiagnostics.record(
                        stage = "bridge",
                        event = if (nowEmpty) "bridge_line_empty" else "bridge_line_recovered",
                        reason = if (nowEmpty) "no_line_for_position" else "line_present",
                        playerPkg = (currentLyricPackageName ?: activePackageName).orEmpty(),
                        trackRef = currentTrackRef(),
                        lines = lyrics.size,
                        playing = currentPlaybackState,
                    )
                }
            }
            DisplayDiagnosticLogger.log(
                channel = "BRIDGE",
                result = if (displayLine == null) "skipped" else "accepted",
                reason = if (displayLine == null) "no_line_for_position" else "line_changed",
            )
            notifyDisplayChanged()
        }
        return changed
    }

    fun updateLyric(text: String?) {
        MediaCardDiagnosticLogger.log(
            stage = "bridge",
            event = "plain_text_update",
            details = "textLen=${text?.length ?: 0}",
        )
        isTextMode = true
        isUntimedSong = false
        plainTextUntimedLines = emptyList()
        currentInterlude = null
        currentInterludeLine = null
        currentInterludeType = null
        val cleanedLines = PlainLyricTextFallback.parseBodyLines(text, filterPureMusic = false)
        pureMusicCandidateTexts = cleanedLines.takeIf { it.isNotEmpty() }
        if (text.isNullOrBlank() || cleanedLines.isEmpty()) {
            plainTextUntimedLines = emptyList()
            currentLyric = null
            currentLyricLine = null
        } else if (cleanedLines.size >= 3) {
            val pureMusicKeywordSet = com.juren233.hyperlyricsenhanced.common.IslandPureMusicPolicy
                .DEFAULT_KEYWORDS
                .map(com.juren233.hyperlyricsenhanced.common.IslandPureMusicPolicy::normalize)
                .filter(String::isNotEmpty)
                .toSet()
            val pureMusicDeclaration = com.juren233.hyperlyricsenhanced.common.IslandPureMusicPolicy
                .isPureMusic(cleanedLines, pureMusicKeywordSet)
            if (pureMusicDeclaration) {
                // 3~5 行纯音乐声明不建多行无时间轴正文，交给 pureMusicKeywordMatch / 无词兜底。
                plainTextUntimedLines = emptyList()
                currentLyric = null
                currentLyricLine = null
            } else {
                // 断点 C：>=3 个有效正文行时保留完整多行，不被「正文 + 译文」两行协议截断。
                plainTextUntimedLines = cleanedLines.map { line ->
                    RichLyricLine(begin = 0L, end = 0L, text = line)
                }
                currentLyric = cleanedLines.first()
                currentLyricLine = RichLyricLine(text = cleanedLines.first())
            }
        } else {
            plainTextUntimedLines = emptyList()
            currentLyric = cleanedLines[0]
            currentLyricLine = RichLyricLine(
                text = cleanedLines[0],
                translation = cleanedLines.getOrNull(1),
            )
        }
        currentUnmergedLyricLine = currentLyricLine
        currentNextLyricLine = null
        currentLyricLine?.takeUnless(::isNonPreviewLyricLine)?.let { lastPreviewLyricLine = it }
        notifyDisplayChanged()
    }

    fun updateLyricLine(line: IRichLyricLine) {
        MediaCardDiagnosticLogger.log(
            stage = "bridge",
            event = "lyric_line_update_begin",
            details = "line=${MediaCardDiagnosticLogger.identity(line)},begin=${line.begin},end=${line.end},textLen=${line.text?.length ?: 0}",
        )
        val preparedLine = findPreparedLine(line)
        val expectedLine = timingNavigator.findPreviousEntry(currentPosition)
        val callbackLine = preparedLine ?: line
        if (expectedLine != null && callbackLine.begin < expectedLine.begin) {
            DisplayDiagnosticLogger.log(
                "BRIDGE",
                "skipped",
                "stale_callback_line",
                extra = "callbackBegin=${callbackLine.begin}, expectedBegin=${expectedLine.begin}",
            )
            MediaCardDiagnosticLogger.log(
                stage = "bridge",
                event = "lyric_line_update_dropped",
                reason = "stale_callback_line",
                details = "callbackBegin=${callbackLine.begin},expectedBegin=${expectedLine.begin}",
            )
            return
        }
        if (preparedLine != null && currentPosition >= preparedLine.end) {
            DisplayDiagnosticLogger.log(
                "BRIDGE",
                "skipped",
                "expired_callback_line",
                extra = "callbackEnd=${preparedLine.end}",
            )
            MediaCardDiagnosticLogger.log(
                stage = "bridge",
                event = "lyric_line_update_dropped",
                reason = "expired_callback_line",
                details = "callbackEnd=${preparedLine.end},currentPosition=$currentPosition",
            )
            return
        }

        // 丢弃旧句/过期回调后再重置纯文本态与活跃间奏，防止被拒回调提前破坏正在显示的间奏。
        isTextMode = false
        currentInterlude = null
        currentInterludeLine = null
        currentInterludeType = null
        currentLyricLine = preparedLine ?: line
        currentUnmergedLyricLine = line
        currentNextLyricLine = preparedLine?.next
        currentLyric = currentLyricLine?.text
        currentLyricLine?.takeUnless(::isNonPreviewLyricLine)?.let { lastPreviewLyricLine = it }
        // Provider callbacks can repeat the still-singing line after the preview boundary.
        // Resolve from the playback position again so a callback cannot undo the preview.
        if (earlyNextLinePreviewMs != null && preparedLine != null) {
            applyPosition(currentPosition)
        }
        DisplayDiagnosticLogger.log(
            channel = "BRIDGE",
            result = "accepted",
            reason = if (preparedLine == null) "callback_line_unmatched" else "callback_line_matched",
        )
        MediaCardDiagnosticLogger.log(
            stage = "bridge",
            event = "lyric_line_update_complete",
            reason = if (preparedLine == null) "callback_line_unmatched" else "callback_line_matched",
            details = "currentBegin=${currentLyricLine?.begin},currentEnd=${currentLyricLine?.end}",
        )
        notifyDisplayChanged()
    }

    override fun clearState() {
        val prevSong = currentSong
        val prevPkg = currentLyricPackageName ?: activePackageName
        val prevPlaying = currentPlaybackState
        val prevTrackRef = if (SystemUiLyricDiagnostics.enabled) currentTrackRef() else "none"
        MediaCardDiagnosticLogger.log(
            stage = "bridge",
            event = "clear_begin",
            details = "oldSongId=${MediaCardDiagnosticLogger.sanitize(currentSong?.id)},oldPosition=$currentPosition,oldPlaying=$currentPlaybackState",
        )
        LyricsAvailability.reset()
        currentSong = null
        pureMusicCandidateTexts = null
        isUntimedSong = false
        plainTextUntimedLines = emptyList()
        currentSongName = null
        currentLyric = null
        currentLyricLine = null
        currentNextLyricLine = null
        currentUnmergedLyricLine = null
        currentInterludeType = null
        currentInterlude = null
        currentInterludeLine = null
        lastPreviewLyricLine = null
        currentPosition = 0L
        currentPlaybackState = null
        activePackageName = null
        currentLyricPackageName = null
        isTextMode = false
        timingNavigator = TimingNavigator(emptyArray())
        preparedTimelineLines = emptyList()
        unmergedTimingNavigator = TimingNavigator(emptyArray())
        interludeTracker = InterludeTracker()
        playbackPositionEstimator.reset()
        DisplayDiagnosticLogger.clear("BRIDGE")

        versionCounter.incrementAndGet()
        songVersionCounter.incrementAndGet()
        if (SystemUiLyricDiagnostics.enabled) {
            syncDiagnosticBridgeState()
            SystemUiLyricDiagnostics.record(
                stage = "bridge",
                event = "bridge_cleared",
                playerPkg = prevPkg.orEmpty(),
                trackRef = prevTrackRef,
                lines = prevSong?.lyrics?.size ?: 0,
                playing = prevPlaying,
                extra = {
                    mapOf(
                        "hadSong" to (prevSong != null).toString(),
                        "songVer" to songVersionCounter.get().toString(),
                        "ver" to versionCounter.get().toString(),
                    )
                },
            )
        }
        MediaCardDiagnosticLogger.log(
            stage = "bridge",
            event = "clear_complete",
            details = "version=${versionCounter.get()}",
        )
        notifyDisplayChanged()
    }

    private fun findPreparedLine(line: IRichLyricLine): TimedLine? {
        var matched: TimedLine? = null
        timingNavigator.forEachAt(line.begin) { candidate ->
            if (
                candidate.text == line.text ||
                    candidate.secondary == line.text
            ) {
                matched = candidate
            }
        }
        return matched
    }

    /**
     * Returns the current display group for the Island.
     *
     * The next-line preference controls only the optional preview rendered by
     * IslandSlotContentAssembler. It must not replace an Apple Music merged
     * current group with the unmerged line, otherwise concurrent vocals and
     * overlapping lines disappear when the preference is disabled.
     */
    fun currentLyricLineForIsland(nextLyricLineEnabled: Boolean): IRichLyricLine? =
        currentLyricLine

    internal fun isInterludeIndicatorText(text: String?): Boolean =
        text?.trim() == INTERLUDE_INDICATOR_TEXT

    private fun isInterludeLine(line: IRichLyricLine?): Boolean =
        line != null && (
            line.metadata?.getBoolean(LyricMetadataKeys.INSTRUMENTAL) == true ||
                isInterludeIndicatorText(line.text)
            )

    private fun isNonPreviewLyricLine(line: IRichLyricLine?): Boolean =
        line == null ||
            isInterludeLine(line) ||
            line.metadata?.getBoolean(SongPreprocessor.KEY_TITLE_LINE) == true ||
            line.text.isNullOrBlank()

    private fun TimedLine.previousRealLyric(): TimedLine? {
        var candidate: TimedLine? = previous
        while (candidate != null && isNonPreviewLyricLine(candidate)) candidate = candidate.previous
        return candidate
    }

    private fun TimedLine.previousRealLyricOrSelf(): TimedLine? {
        var candidate: TimedLine? = this
        while (candidate != null && isNonPreviewLyricLine(candidate)) candidate = candidate.previous
        return candidate
    }

    private fun TimedLine.nextRealLyric(): TimedLine? {
        var candidate: TimedLine? = next
        while (candidate != null && isNonPreviewLyricLine(candidate)) candidate = candidate.next
        return candidate
    }

    private fun TimedLine.collectPreviousRealLyrics(limit: Int): List<IRichLyricLine> {
        if (limit <= 0) return emptyList()
        val reversed = ArrayList<IRichLyricLine>(limit)
        var cursor = previousRealLyric()
        while (cursor != null && reversed.size < limit) {
            reversed.add(cursor)
            cursor = cursor.previousRealLyric()
        }
        return reversed.asReversed()
    }

    private fun TimedLine.collectNextRealLyrics(limit: Int): List<IRichLyricLine> {
        if (limit <= 0) return emptyList()
        val result = ArrayList<IRichLyricLine>(limit)
        var cursor = nextRealLyric()
        while (cursor != null && result.size < limit) {
            result.add(cursor)
            cursor = cursor.nextRealLyric()
        }
        return result
    }

    private fun resolvePreviewNextLines(
        preferredNext: IRichLyricLine?,
        anchor: IRichLyricLine?,
        fallbackToAnchorChain: Boolean,
    ): List<IRichLyricLine> {
        val validPreferred = preferredNext?.takeUnless(::isNonPreviewLyricLine)
        if (validPreferred != null) {
            return if (validPreferred is TimedLine) {
                listOf(validPreferred) + validPreferred.collectNextRealLyrics(MAX_PREVIEW_NEXT_LINES - 1)
            } else {
                listOf(validPreferred)
            }
        }
        if (fallbackToAnchorChain && anchor is TimedLine) {
            return anchor.collectNextRealLyrics(MAX_PREVIEW_NEXT_LINES)
        }
        return emptyList()
    }

    /**
     * 设置页实时预览（超级岛、文字样式、AOD）使用的歌词行：
     * 过滤间奏指示器（`•••` / `INSTRUMENTAL`），间奏或尾奏期间保持最近一句真实歌词，
     * 前奏尚未唱到第一句时展示第一句真实歌词，避免预览跳成间奏圆点。
     */
    internal fun currentPreviewLyricLines(): PreviewLyricLines {
        val activeLine = currentLyricLine
        val activeNext = currentNextLyricLine
        if (activeLine != null && !isInterludeLine(activeLine)) {
            val nextLines = resolvePreviewNextLines(
                preferredNext = activeNext,
                anchor = activeLine,
                fallbackToAnchorChain = activeLine is TimedLine,
            )
            val previousLines = (activeLine as? TimedLine)?.collectPreviousRealLyrics(MAX_PREVIEW_PREV_LINES).orEmpty()
            return PreviewLyricLines(
                current = activeLine,
                next = nextLines.firstOrNull(),
                previousLines = previousLines,
                nextLines = nextLines,
            )
        }

        val navigator = timingNavigator
        val position = currentPosition
        val previousReal = if (!isTextMode && navigator.size > 0) {
            navigator.lineAtOrPrevious(position)?.previousRealLyricOrSelf()
        } else {
            null
        }
        if (previousReal != null) {
            val nextLines = resolvePreviewNextLines(
                preferredNext = activeNext,
                anchor = previousReal,
                fallbackToAnchorChain = true,
            )
            return PreviewLyricLines(
                current = previousReal,
                next = nextLines.firstOrNull(),
                previousLines = previousReal.collectPreviousRealLyrics(MAX_PREVIEW_PREV_LINES),
                nextLines = nextLines,
            )
        }

        val retained = lastPreviewLyricLine?.takeUnless(::isNonPreviewLyricLine)
        if (retained != null) {
            val nextLines = resolvePreviewNextLines(
                preferredNext = activeNext,
                anchor = retained,
                fallbackToAnchorChain = false,
            )
            return PreviewLyricLines(
                current = retained,
                next = nextLines.firstOrNull(),
                previousLines = (retained as? TimedLine)?.collectPreviousRealLyrics(MAX_PREVIEW_PREV_LINES).orEmpty(),
                nextLines = nextLines,
            )
        }

        val firstUpcoming = when {
            activeNext != null && !isNonPreviewLyricLine(activeNext) -> activeNext
            !isTextMode && navigator.size > 0 -> navigator.source.firstOrNull { !isNonPreviewLyricLine(it) }
            else -> null
        }
        if (firstUpcoming != null) {
            val nextLines = (firstUpcoming as? TimedLine)?.collectNextRealLyrics(MAX_PREVIEW_NEXT_LINES).orEmpty()
            return PreviewLyricLines(
                current = firstUpcoming,
                next = nextLines.firstOrNull(),
                previousLines = emptyList(),
                nextLines = nextLines,
            )
        }

        return PreviewLyricLines(null, null)
    }

    /**
     * 预处理后的全曲时间轴只读快照与当前行索引，供全屏 Standby 多行歌词视图消费。
     * 纯文本模式或无完整时间轴时平滑降级为单行快照，不破坏既有调用方。
     */
    internal fun timelineSnapshot(): LyricTimelineSnapshot {
        val version = versionCounter.get()
        val songVersion = songVersionCounter.get()
        val textMode = isTextMode
        val baseLines = preparedTimelineLines
        val activeLine = currentLyricLine
        val interlude = currentInterlude
        val interludeLine = currentInterludeLine
        val plainLyric = currentLyric

        if (textMode && plainTextUntimedLines.size >= 3) {
            return LyricTimelineSnapshot(
                lines = java.util.Collections.unmodifiableList(plainTextUntimedLines),
                currentIndex = 0,
                isTextMode = true,
                version = version,
                songVersion = songVersion,
                isUntimed = true,
            )
        }
        if (textMode || baseLines.isEmpty()) {
            val single = activeLine?.takeUnless {
                it.metadata?.getBoolean(SongPreprocessor.KEY_TITLE_LINE) == true
            } ?: plainLyric?.takeIf { it.isNotBlank() }?.let { RichLyricLine(text = it) }
            return if (single != null) {
                LyricTimelineSnapshot(
                    lines = java.util.Collections.singletonList(single),
                    currentIndex = 0,
                    isTextMode = textMode,
                    version = version,
                    songVersion = songVersion,
                )
            } else {
                LyricTimelineSnapshot(
                    lines = emptyList(),
                    currentIndex = -1,
                    isTextMode = textMode,
                    version = version,
                    songVersion = songVersion,
                )
            }
        }
        if (isUntimedSong) {
            return LyricTimelineSnapshot(
                lines = baseLines,
                currentIndex = 0,
                isTextMode = false,
                version = version,
                songVersion = songVersion,
                isUntimed = true,
            )
        }

        if (interlude != null && interludeLine != null) {
            var insertIndex = baseLines.indexOfFirst { it === interlude.next }
            if (insertIndex < 0) {
                insertIndex = baseLines.indexOfFirst { it.begin >= interlude.end }
                    .let { if (it < 0) baseLines.size else it }
            }
            val merged = ArrayList<IRichLyricLine>(baseLines.size + 1).apply {
                addAll(baseLines.subList(0, insertIndex))
                add(interludeLine)
                addAll(baseLines.subList(insertIndex, baseLines.size))
            }
            return LyricTimelineSnapshot(
                lines = java.util.Collections.unmodifiableList(merged),
                currentIndex = insertIndex,
                isTextMode = false,
                version = version,
                songVersion = songVersion,
            )
        }

        if (activeLine == null ||
            activeLine.metadata?.getBoolean(SongPreprocessor.KEY_TITLE_LINE) == true
        ) {
            return LyricTimelineSnapshot(
                lines = baseLines,
                currentIndex = -1,
                isTextMode = false,
                version = version,
                songVersion = songVersion,
            )
        }

        if (activeLine.text.isNullOrBlank() && activeLine.secondary.isNullOrBlank()) {
            val fallbackIndex = baseLines.indexOfLast {
                it.begin <= activeLine.begin && !(it.text.isNullOrBlank() && it.secondary.isNullOrBlank())
            }
            return LyricTimelineSnapshot(
                lines = baseLines,
                currentIndex = fallbackIndex,
                isTextMode = false,
                version = version,
                songVersion = songVersion,
            )
        }

        val activeIndex = baseLines.indexOfFirst { it === activeLine }
            .takeIf { it >= 0 }
            ?: baseLines.indexOfFirst {
                it.begin == activeLine.begin && it.text == activeLine.text
            }
        return if (activeIndex >= 0) {
            LyricTimelineSnapshot(
                lines = baseLines,
                currentIndex = activeIndex,
                isTextMode = false,
                version = version,
                songVersion = songVersion,
            )
        } else {
            LyricTimelineSnapshot(
                lines = java.util.Collections.singletonList(activeLine),
                currentIndex = 0,
                isTextMode = false,
                version = version,
                songVersion = songVersion,
            )
        }
    }

    private fun TimingNavigator<TimedLine>.lineAtOrPrevious(position: Long): TimedLine? =
        findPreviousEntry(position)

    private fun currentTrackRef(): String {
        val song = currentSong ?: return "none"
        val pkg = currentLyricPackageName ?: activePackageName
        return SystemUiLyricDiagnostics.resolveTrackRef(
            packageName = pkg,
            title = song.name,
            artist = song.artist,
            songId = song.id,
        )
    }

    private fun syncDiagnosticBridgeState() {
        val song = currentSong
        val lyrics = song?.lyrics.orEmpty()
        val nonBlank = lyrics.count { !it.text.isNullOrBlank() }
        val interlude = currentInterlude != null
        val interludeType = currentInterludeType?.name?.lowercase() ?: "none"
        SystemUiLyricDiagnostics.updateBridgeState(
            hasSong = song != null,
            pkg = currentLyricPackageName ?: activePackageName,
            trackRef = currentTrackRef(),
            lines = lyrics.size,
            nonBlankLines = nonBlank,
            durationMs = song?.duration ?: 0L,
            playing = currentPlaybackState,
            textMode = isTextMode,
            interlude = interlude,
            interludeType = interludeType,
            songVersion = songVersionCounter.get(),
            version = versionCounter.get(),
        )
    }

    private fun isSameSong(first: Song, second: Song): Boolean {
        val firstId = first.id?.takeIf { it.isNotBlank() }
        val secondId = second.id?.takeIf { it.isNotBlank() }
        if (firstId != null || secondId != null) {
            return firstId != null && secondId != null && firstId == secondId
        }
        return first.name?.trim()?.equals(second.name?.trim(), ignoreCase = true) == true &&
            first.artist?.trim()?.equals(second.artist?.trim(), ignoreCase = true) == true
    }

}
