/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.source

import com.hchen.superlyricapi.LyricView
import com.hchen.superlyricapi.model.Line
import com.hchen.superlyricapi.model.Lyric
import com.hchen.superlyricapi.model.Stop
import com.juren233.hyperlyricsenhanced.lyric.model.LyricWord
import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.model.Song
import com.juren233.hyperlyricsenhanced.lyric.source.LyricSink
import com.juren233.hyperlyricsenhanced.lyric.source.TimelineContent
import com.juren233.hyperlyricsenhanced.timeline.model.TrackIdentity

/**
 * SuperLyricApi 5.0 (V4/V5) content adapter.
 * All methods are owned by the source's main-thread callback queue.
 */
internal class SuperLyricV5ContentAdapter {
    private var activePublisher: String? = null
    private var activeLyricId: String? = null
    private var lastLyricRef: Lyric? = null
    private var lastPublished: TimelineContent? = null

    fun publish(view: LyricView, sink: LyricSink): Boolean {
        val lyric = view.lyric
        if (lyric.title.isBlank()) return false

        val publisher = view.publisher?.takeIf { it.isNotBlank() } ?: return false
        // Lyric/Line/Word 为不可变只读模型；切行/进度心跳复用同一实例时 O(1) 零分配短路。
        if (activePublisher == publisher && lastLyricRef === lyric) return false

        val duration = lyric.duration.coerceAtLeast(0L)
        val sourceLines = lyric.lines
        val lines = sourceLines.mapIndexed { idx, line ->
            val words = line.words?.takeIf { it.isNotEmpty() }?.map { word ->
                LyricWord(begin = word.start, end = word.end, text = word.text)
            }
            val maxWordEnd = words?.maxOfOrNull { it.end }
            val lineEnd = if (line.end > line.start) {
                maxOf(line.end, maxWordEnd ?: line.end)
            } else if (maxWordEnd != null && maxWordEnd > line.start) {
                maxWordEnd
            } else {
                resolveFallbackEnd(sourceLines, idx, line.start, duration)
            }
            if (line.end <= line.start && !words.isNullOrEmpty()) {
                val lastWord = words.last()
                if (lastWord.end < lineEnd && lineEnd >= lastWord.begin) {
                    lastWord.end = lineEnd
                    lastWord.duration = lineEnd - lastWord.begin
                }
            }
            RichLyricLine(
                begin = line.start,
                end = lineEnd,
                isAlignedRight = line.isDuet,
                text = line.text,
                words = words,
                translation = line.translation?.takeIf { it.isNotEmpty() },
                // 发音/罗马音只能写入 roma 槽位，绝不能写入不受翻译/发音开关控制的 secondary。
                roma = line.phonetic?.takeIf { it.isNotEmpty() },
            )
        }
        val song = Song(
            id = lyric.id.takeIf { it.isNotBlank() },
            name = lyric.title,
            artist = lyric.artist.takeIf { it.isNotBlank() },
            duration = duration,
            lyrics = lines,
        )
        val content = TimelineContent(
            sourceId = "superlyric",
            // lyric.id 是 SuperLyric 缓存指纹，不是播放器 MediaSession 的 mediaId。
            track = TrackIdentity(
                packageName = publisher,
                title = lyric.title,
                artist = lyric.artist,
                album = lyric.album,
                durationMs = duration,
            ),
            song = song,
        )
        if (activePublisher == publisher && content == lastPublished) {
            lastLyricRef = lyric
            return false
        }

        activePublisher = publisher
        activeLyricId = lyric.id.takeIf { it.isNotBlank() }
        lastLyricRef = lyric
        lastPublished = content
        // 下游渲染可能就地修改 Song，去重快照必须与发射副本隔离。
        sink.onTimelineContent(content.copy(song = song.deepCopy()))
        return true
    }

    /**
     * - 异包 Stop 一律拒绝；
     * - 双方都有非空 id 且不相等时拒绝（防止同包 A->B->迟到 Stop(A) 抹掉 B）；
     * - 同包且任一方缺 id 时允许包级兜底清屏；
     * - 缺 publisher 时仅在双方 id 非空且相等时清屏。
     * PlaybackState.PAUSED 不走此方法，不得触发 onStop。
     */
    fun onStop(stop: Stop): Boolean {
        val currentPublisher = activePublisher ?: return false
        val stopPublisher = stop.publisher
        val stopId = stop.id
        val hasStopPublisher = !stopPublisher.isNullOrBlank()
        val hasStopId = !stopId.isNullOrBlank()
        val hasActiveId = !activeLyricId.isNullOrBlank()
        val matches = if (hasStopPublisher) {
            if (stopPublisher != currentPublisher) {
                false
            } else {
                !hasStopId || !hasActiveId || stopId == activeLyricId
            }
        } else {
            hasStopId && hasActiveId && stopId == activeLyricId
        }
        if (!matches) return false
        clear()
        return true
    }

    fun clear() {
        activePublisher = null
        activeLyricId = null
        lastLyricRef = null
        lastPublished = null
    }

    private fun resolveFallbackEnd(
        lines: List<Line>,
        index: Int,
        start: Long,
        duration: Long,
    ): Long {
        for (j in (index + 1) until lines.size) {
            val candidate = lines[j].start
            if (candidate > start) return candidate
        }
        return duration.takeIf { it > start } ?: (start + FALLBACK_LINE_DURATION_MS)
    }

    private companion object {
        const val FALLBACK_LINE_DURATION_MS = 5000L
    }
}
