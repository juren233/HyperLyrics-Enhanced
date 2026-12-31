/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.common.lyric

import android.media.MediaMetadata
import com.juren233.hyperlyricsenhanced.lyric.model.LyricWord
import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.model.Song
import org.json.JSONObject
import java.util.ArrayDeque
import java.util.regex.Pattern

sealed interface LyricInfoParseResult {
    data class Valid(val song: Song, val diagnosis: LyricInfoDiagnosis) : LyricInfoParseResult
    data class PendingPlaceholder(val diagnosis: LyricInfoDiagnosis) : LyricInfoParseResult
    data class MalformedOrUnsupported(val diagnosis: LyricInfoDiagnosis? = null) : LyricInfoParseResult
}

object LyricInfoParser {

    private val LEGACY_TIME_RE = Pattern.compile("\\[(\\d{2}):(\\d{2})\\.(\\d{2,3})]")
    private val FLEX_LINE_TIME_RE = Pattern.compile("\\[(\\d{1,3}):(\\d{2})(?:\\.(\\d{1,3}))?]\\s*(.*)")
    private val FLEX_WORD_RE = Pattern.compile("<(\\d{1,3}):(\\d{2})(?:\\.(\\d{1,3}))?>([^<]*)")
    private val FLEX_WORD_TAG_RE = Pattern.compile("<\\d{1,3}:\\d{2}(?:\\.\\d{1,3})?>")
    private val METADATA_LINE_RE = Pattern.compile("^\\s*\\[[a-zA-Z]+:.*]\\s*$")
    private val PROTOCOL_KEYS = arrayOf("lyric", "songName", "artist", "songId")
    private const val LANE_MATCH_TOLERANCE_MS = 50L
    private const val LAST_LINE_MIN_DURATION_MS = 5000L
    private const val LAST_WORD_FALLBACK_DURATION_MS = 500L

    fun isLegacyFormatDeclaration(value: String): Boolean =
        value.equals("lrc", ignoreCase = true) || value.equals("elrc", ignoreCase = true)

    /** 统一提取第一个非空白 lyricInfo 载荷，避免高优先级键为空白串时遮挡后续有效值。 */
    fun extractRaw(metadata: MediaMetadata): String? = runCatching {
        val extras = metadata.description.extras
        sequenceOf(
            runCatching { metadata.getString("lyricInfo") }.getOrNull(),
            runCatching { extras?.getString("lyricInfo") }.getOrNull(),
            runCatching { metadata.getString("lyricinfo") }.getOrNull(),
            runCatching { extras?.getString("lyricinfo") }.getOrNull(),
        ).firstOrNull { !it.isNullOrBlank() }
    }.getOrNull()

    fun parse(json: String, songName: String, artist: String): Song? =
        (parseResult(json, songName, artist, includePreview = false) as? LyricInfoParseResult.Valid)?.song

    /** 单次解析 JSON，避免 diagnose() 与 parse() 重复构造 JSONObject，并明确区分占位与损坏。 */
    fun parseResult(
        json: String,
        songName: String,
        artist: String,
        includePreview: Boolean = true,
    ): LyricInfoParseResult {
        return try {
            val obj = JSONObject(json)
            val lyricRaw = optNonNullString(obj, "lyric")
            val rawLyricRaw = optNonNullString(obj, "rawLyric")
            val translationRaw = optNonNullString(obj, "translation")
            val romaRaw = optNonNullString(obj, "roma")
            val formatRaw = optNonNullString(obj, "format")
            val diagnosis = buildDiagnosis(
                obj = obj,
                lyric = lyricRaw,
                rawLyric = rawLyricRaw,
                translation = translationRaw,
                roma = romaRaw,
                format = formatRaw,
                includePreview = includePreview,
            )

            val format = formatRaw.trim()
            val rawLyric = rawLyricRaw.trim()
            val lyric = lyricRaw.trim()
            val translation = translationRaw.trim()
            val roma = romaRaw.trim()

            if (rawLyric.isBlank() && lyric.isBlank()) {
                val hasProtocolKey = PROTOCOL_KEYS.any { obj.has(it) && !obj.isNull(it) }
                return if (hasProtocolKey) {
                    LyricInfoParseResult.PendingPlaceholder(diagnosis)
                } else {
                    LyricInfoParseResult.MalformedOrUnsupported(diagnosis)
                }
            }

            val resolvedSongName = diagnosis.songName.takeIf(String::isNotBlank) ?: songName
            val resolvedArtist = diagnosis.artist.takeIf(String::isNotBlank) ?: artist

            val hasNewLane = rawLyric.isNotBlank() ||
                roma.isNotBlank() ||
                (translation.isNotBlank() && !isLegacyFormatDeclaration(translation))
            val useNewSchema = when {
                hasNewLane -> true
                isLegacyFormatDeclaration(translation) || format.isNotBlank() -> false
                else -> true
            }

            val song = if (useNewSchema) {
                parseNewSchema(rawLyric, lyric, translation, roma, format, resolvedSongName, resolvedArtist)
            } else {
                parseLegacySchema(lyric, format, translation, resolvedSongName, resolvedArtist)
            }

            if (song?.lyrics.isNullOrEmpty()) {
                LyricInfoParseResult.MalformedOrUnsupported(diagnosis)
            } else {
                LyricInfoParseResult.Valid(song, diagnosis)
            }
        } catch (_: Exception) {
            LyricInfoParseResult.MalformedOrUnsupported(null)
        }
    }

    private fun parseNewSchema(
        rawLyric: String,
        lyric: String,
        translationRaw: String,
        romaRaw: String,
        format: String,
        songName: String,
        artist: String,
    ): Song? {
        val entries = when {
            rawLyric.isNotBlank() -> {
                parseNewMainLines(rawLyric, preferElrc = true)
                    .ifEmpty {
                        if (lyric.isNotBlank()) {
                            parseNewMainLines(lyric, preferElrc = shouldPreferElrc(lyric, format))
                        } else {
                            emptyList()
                        }
                    }
            }
            lyric.isNotBlank() -> parseNewMainLines(lyric, preferElrc = shouldPreferElrc(lyric, format))
            else -> emptyList()
        }
        if (entries.isEmpty()) return null

        finalizeNewEntries(entries)

        if (translationRaw.isNotBlank() && !isLegacyFormatDeclaration(translationRaw)) {
            val translationLane = parseLaneLines(translationRaw)
            if (translationLane.isNotEmpty()) {
                matchLane(entries, translationLane) { entry, text ->
                    entry.line.translation = text
                }
            }
        }
        if (romaRaw.isNotBlank() && !isLegacyFormatDeclaration(romaRaw)) {
            val romaLane = parseLaneLines(romaRaw)
            if (romaLane.isNotEmpty()) {
                matchLane(entries, romaLane) { entry, text ->
                    // 发音/罗马音只能写入 roma 槽位，绝不能写入不受翻译/发音开关控制的 secondary。
                    entry.line.roma = text
                }
            }
        }

        return Song(name = songName, artist = artist, lyrics = entries.map { it.line })
    }

    private fun shouldPreferElrc(content: String, format: String): Boolean =
        format.equals("elrc", ignoreCase = true) || FLEX_WORD_TAG_RE.matcher(content).find()

    private fun parseNewMainLines(content: String, preferElrc: Boolean): MutableList<NewParsedEntry> {
        val result = mutableListOf<NewParsedEntry>()
        for (rawLine in content.lineSequence()) {
            val trimmed = rawLine.trim()
            if (trimmed.isBlank() || METADATA_LINE_RE.matcher(trimmed).matches()) continue

            val lm = FLEX_LINE_TIME_RE.matcher(trimmed)
            if (!lm.matches()) continue

            val lineTagMs = toTimeMs(lm.group(1), lm.group(2), lm.group(3))
            val body = lm.group(4).orEmpty()
            if (body.isBlank()) {
                // 纯时间戳空行作为前一行间奏结束标记。
                applyGapMarker(result, lineTagMs)
                continue
            }

            val parsed = if (preferElrc && FLEX_WORD_TAG_RE.matcher(body).find()) {
                parseFlexElrcEntry(lineTagMs, body)
            } else {
                val plainText = FLEX_WORD_TAG_RE.matcher(body).replaceAll("").trim()
                if (plainText.isBlank()) {
                    applyGapMarker(result, lineTagMs)
                    null
                } else {
                    NewParsedEntry(
                        lineTagMs = lineTagMs,
                        line = RichLyricLine(begin = lineTagMs, text = plainText),
                        hasExplicitEnd = false,
                    )
                }
            }
            if (parsed != null) result.add(parsed)
        }
        return result
    }

    private fun applyGapMarker(entries: MutableList<NewParsedEntry>, gapMs: Long) {
        val previous = entries.lastOrNull() ?: return
        if (previous.hasExplicitEnd) return
        val line = previous.line
        val lastWordBegin = line.words?.lastOrNull()?.begin
        if (gapMs <= line.begin || (lastWordBegin != null && gapMs <= lastWordBegin)) return
        line.end = gapMs
        line.duration = gapMs - line.begin
        line.words?.lastOrNull()?.let { lastWord ->
            lastWord.end = gapMs
            lastWord.duration = gapMs - lastWord.begin
        }
        previous.hasExplicitEnd = true
    }

    private fun parseFlexElrcEntry(lineTagMs: Long, wordPart: String): NewParsedEntry? {
        val wm = FLEX_WORD_RE.matcher(wordPart)
        val tokens = mutableListOf<Pair<Long, String>>()
        var firstTagStart = -1
        while (wm.find()) {
            if (firstTagStart < 0) firstTagStart = wm.start()
            val wordBegin = toTimeMs(wm.group(1), wm.group(2), wm.group(3))
            val wordText = wm.group(4).orEmpty()
            tokens.add(wordBegin to wordText)
        }

        val prefixText = if (firstTagStart > 0) wordPart.substring(0, firstTagStart) else ""
        val hasPrefix = prefixText.isNotBlank()
        val lastNonBlankIdx = tokens.indexOfLast { it.second.isNotBlank() }

        if (lastNonBlankIdx < 0) {
            val fallbackText = FLEX_WORD_TAG_RE.matcher(wordPart).replaceAll("").trim()
            if (fallbackText.isBlank()) return null
            return NewParsedEntry(
                lineTagMs = lineTagMs,
                line = RichLyricLine(begin = lineTagMs, text = fallbackText),
                hasExplicitEnd = false,
            )
        }

        // 若词级时间戳出现倒序，降级为纯行 LRC 保全正文，避免生成负 duration。
        var prevCheck = if (hasPrefix) lineTagMs else Long.MIN_VALUE
        var hasReversedTimestamps = false
        for (k in 0..lastNonBlankIdx) {
            val t = tokens[k].first
            if (t < prevCheck) {
                hasReversedTimestamps = true
                break
            }
            prevCheck = t
        }
        if (hasReversedTimestamps) {
            val fallbackText = FLEX_WORD_TAG_RE.matcher(wordPart).replaceAll("").trim()
            if (fallbackText.isBlank()) return null
            return NewParsedEntry(
                lineTagMs = lineTagMs,
                line = RichLyricLine(begin = lineTagMs, text = fallbackText),
                hasExplicitEnd = false,
            )
        }

        val words = mutableListOf<LyricWord>()
        if (hasPrefix) {
            words.add(
                LyricWord(
                    begin = lineTagMs,
                    end = lineTagMs + LAST_WORD_FALLBACK_DURATION_MS,
                    duration = LAST_WORD_FALLBACK_DURATION_MS,
                    text = prefixText,
                )
            )
        }
        for (k in 0..lastNonBlankIdx) {
            val (wordBegin, wordText) = tokens[k]
            if (wordText.isBlank()) {
                // 词间独立空白（如英文空格）拼到前一词尾部，不丢失分词空格。
                if (words.isNotEmpty()) {
                    words.last().text = words.last().text.orEmpty() + wordText
                }
                continue
            }
            words.add(
                LyricWord(
                    begin = wordBegin,
                    end = wordBegin + LAST_WORD_FALLBACK_DURATION_MS,
                    duration = LAST_WORD_FALLBACK_DURATION_MS,
                    text = wordText,
                )
            )
        }

        // 仅当末尾空白标签位于最后一个非空白词之后且时间更晚时，视为显式尾标签。
        val trailingEndMs = if (lastNonBlankIdx < tokens.lastIndex) {
            tokens.last().first.takeIf { it > words.last().begin }
        } else {
            null
        }

        for (i in 0 until words.size - 1) {
            val endMs = maxOf(words[i].begin, words[i + 1].begin)
            words[i].end = endMs
            words[i].duration = endMs - words[i].begin
        }
        val hasExplicitEnd = trailingEndMs != null
        val lastWordEnd = trailingEndMs ?: (words.last().begin + LAST_WORD_FALLBACK_DURATION_MS)
        words.last().end = lastWordEnd
        words.last().duration = lastWordEnd - words.last().begin

        val lineBegin = words.first().begin
        val lineEnd = words.last().end
        val lineText = words.joinToString("") { it.text.orEmpty() }
        return NewParsedEntry(
            lineTagMs = lineTagMs,
            line = RichLyricLine(
                begin = lineBegin,
                end = lineEnd,
                duration = lineEnd - lineBegin,
                text = lineText,
                words = words,
            ),
            hasExplicitEnd = hasExplicitEnd,
        )
    }

    private fun finalizeNewEntries(entries: List<NewParsedEntry>) {
        for (idx in entries.indices) {
            val entry = entries[idx]
            val cur = entry.line
            if (entry.hasExplicitEnd && cur.end > cur.begin) continue

            val lastWordBegin = cur.words?.lastOrNull()?.begin
            val nextBegin = findNextBeginAfter(entries, idx, cur.begin, lastWordBegin)
            val fallbackEnd = maxOf(
                (lastWordBegin ?: cur.begin) + LAST_WORD_FALLBACK_DURATION_MS,
                cur.begin + LAST_LINE_MIN_DURATION_MS,
            )
            val resolvedEnd = if (nextBegin != null) {
                nextBegin.takeIf { it > cur.begin && (lastWordBegin == null || it > lastWordBegin) }
                    ?: cur.end.takeIf { it > cur.begin && (lastWordBegin == null || it > lastWordBegin) }
                    ?: fallbackEnd
            } else {
                maxOf(cur.end, fallbackEnd)
            }
            cur.end = resolvedEnd
            cur.duration = cur.end - cur.begin
            cur.words?.lastOrNull()?.let { lastWord ->
                if (cur.end >= lastWord.begin) {
                    lastWord.end = cur.end
                    lastWord.duration = lastWord.end - lastWord.begin
                }
            }
        }
    }

    private fun findNextBeginAfter(
        entries: List<NewParsedEntry>,
        fromIndex: Int,
        curBegin: Long,
        lastWordBegin: Long?,
    ): Long? {
        var firstStrictlyAfter: Long? = null
        for (j in (fromIndex + 1) until entries.size) {
            val candidate = entries[j].line.begin
            if (candidate <= curBegin) continue
            if (firstStrictlyAfter == null) firstStrictlyAfter = candidate
            if (lastWordBegin == null || candidate > lastWordBegin) return candidate
        }
        return firstStrictlyAfter
    }

    private fun parseLaneLines(content: String): List<LaneEntry> {
        val lane = mutableListOf<LaneEntry>()
        for (rawLine in content.lineSequence()) {
            val trimmed = rawLine.trim()
            if (trimmed.isBlank() || METADATA_LINE_RE.matcher(trimmed).matches()) continue
            val m = FLEX_LINE_TIME_RE.matcher(trimmed)
            if (!m.matches()) continue
            val timeMs = toTimeMs(m.group(1), m.group(2), m.group(3))
            val text = FLEX_WORD_TAG_RE.matcher(m.group(4).orEmpty()).replaceAll("").trim()
            // 保留空文本占位，避免同时间戳第一行为空时第二行被误移到第一行。
            lane.add(LaneEntry(timeMs = timeMs, text = text.takeIf(String::isNotBlank)))
        }
        return lane
    }

    private fun matchLane(
        entries: List<NewParsedEntry>,
        lane: List<LaneEntry>,
        assign: (NewParsedEntry, String) -> Unit,
    ) {
        val exactBuckets = HashMap<Long, ArrayDeque<Int>>()
        for (j in lane.indices) {
            exactBuckets.getOrPut(lane[j].timeMs) { ArrayDeque() }.addLast(j)
        }
        val consumed = BooleanArray(lane.size)
        val matched = BooleanArray(entries.size)

        // 先按行首时间戳精确 O(N) 一对一消费，空文本占位也占用槽位以防错位。
        for (i in entries.indices) {
            val queue = exactBuckets[entries[i].lineTagMs] ?: continue
            if (queue.isEmpty()) continue
            val laneIdx = queue.removeFirst()
            consumed[laneIdx] = true
            matched[i] = true
            lane[laneIdx].text?.let { assign(entries[i], it) }
        }

        // 未命中余项在 ±50ms 容差内按有序双指针匹配，避免首行抢占次行最近译文。
        val remainingEntries = ArrayList<Int>()
        for (i in entries.indices) {
            if (!matched[i]) remainingEntries.add(i)
        }
        if (remainingEntries.isEmpty()) return
        remainingEntries.sortBy { entries[it].lineTagMs }

        val remainingLane = ArrayList<Int>()
        for (j in lane.indices) {
            if (!consumed[j] && lane[j].text != null) remainingLane.add(j)
        }
        if (remainingLane.isEmpty()) return
        remainingLane.sortBy { lane[it].timeMs }

        var ei = 0
        var li = 0
        while (ei < remainingEntries.size && li < remainingLane.size) {
            val entryIdx = remainingEntries[ei]
            val laneIdx = remainingLane[li]
            val diff = lane[laneIdx].timeMs - entries[entryIdx].lineTagMs
            when {
                diff < -LANE_MATCH_TOLERANCE_MS -> li++
                diff > LANE_MATCH_TOLERANCE_MS -> ei++
                else -> {
                    assign(entries[entryIdx], lane[laneIdx].text!!)
                    ei++
                    li++
                }
            }
        }
    }

    private fun parseLegacySchema(
        lyricRaw: String,
        format: String,
        translationFormat: String,
        songName: String,
        artist: String,
    ): Song? {
        if (lyricRaw.isBlank()) return null

        val hasTranslation = translationFormat.isNotBlank()
        val allLines = lyricRaw.lines().filter { it.isNotBlank() }

        val parsedLines = allLines.map { line ->
            val timeMs = extractTimeMs(line)
            ParsedLine(timeMs, line)
        }

        val resultLines = mutableListOf<RichLyricLine>()
        var i = 0
        while (i < parsedLines.size) {
            val current = parsedLines[i]
            val next = parsedLines.getOrNull(i + 1)

            val isNextTranslation = hasTranslation
                && next != null
                && next.timeMs == current.timeMs
                && current.timeMs >= 0

            val mainLine = parseLine(current.raw, format)
            if (mainLine != null) {
                if (isNextTranslation) {
                    val transText = extractText(next.raw, translationFormat)
                    if (!transText.isNullOrBlank()) {
                        resultLines.add(mainLine.copy(translation = transText))
                    } else {
                        resultLines.add(mainLine)
                    }
                    i += 2
                } else {
                    resultLines.add(mainLine)
                    i += 1
                }
            } else {
                if (current.timeMs >= 0) {
                    resultLines.lastOrNull()?.let { previous ->
                        if (previous.end <= previous.begin && current.timeMs > previous.begin) {
                            previous.end = current.timeMs
                            previous.duration = previous.end - previous.begin
                        }
                    }
                }
                i += 1
            }
        }

        for (idx in resultLines.indices) {
            val cur = resultLines[idx]
            val nextBegin = resultLines.getOrNull(idx + 1)?.begin
            if (cur.end <= cur.begin) {
                cur.end = nextBegin ?: (cur.begin + LAST_LINE_MIN_DURATION_MS)
                cur.duration = cur.end - cur.begin
            }
            cur.words?.lastOrNull()?.let { lastWord ->
                if (lastWord.end < cur.end) {
                    lastWord.end = cur.end
                    lastWord.duration = lastWord.end - lastWord.begin
                }
            }
        }

        if (resultLines.isEmpty()) return null
        return Song(name = songName, artist = artist, lyrics = resultLines)
    }

    private fun parseLine(raw: String, format: String): RichLyricLine? =
        if (format.equals("elrc", ignoreCase = true)) parseElrcLine(raw) else parseLrcLine(raw)

    private fun extractText(raw: String, format: String): String? =
        if (format.equals("elrc", ignoreCase = true)) {
            val lineRe = Pattern.compile("\\[\\d{2}:\\d{2}\\.\\d{2,3}]\\s*(.*)")
            val lm = lineRe.matcher(raw.trim())
            if (!lm.matches()) return null
            val wordPart = lm.group(1) ?: ""
            val wordRe = Pattern.compile("<\\d{2}:\\d{2}\\.\\d{2,3}>")
            wordRe.matcher(wordPart).replaceAll("").trim().takeIf { it.isNotBlank() }
        } else {
            parseLrcLine(raw)?.text
        }

    private fun extractTimeMs(raw: String): Long {
        val m = LEGACY_TIME_RE.matcher(raw)
        if (!m.find()) return -1
        return toTimeMs(m.group(1), m.group(2), m.group(3))
    }

    private fun parseElrcLine(raw: String): RichLyricLine? {
        val lineRe = Pattern.compile("\\[(\\d{2}):(\\d{2})\\.(\\d{2,3})]\\s*(.*)")
        val wordRe = Pattern.compile("<(\\d{2}):(\\d{2})\\.(\\d{2,3})>([^<]*)")
        val trimmed = raw.trim()
        if (trimmed.isBlank()) return null

        val lm = lineRe.matcher(trimmed)
        if (!lm.matches()) return null

        val wordPart = lm.group(4) ?: ""
        val wm = wordRe.matcher(wordPart)
        val words = mutableListOf<LyricWord>()
        var trailingEndMs: Long? = null
        while (wm.find()) {
            val wordBegin = toTimeMs(wm.group(1), wm.group(2), wm.group(3))
            val wordText = wm.group(4) ?: ""
            if (wordText.isBlank()) {
                if (words.isNotEmpty() && wordBegin > words.last().begin) {
                    trailingEndMs = wordBegin
                }
                continue
            }
            trailingEndMs = null
            words.add(
                LyricWord(
                    begin = wordBegin,
                    end = wordBegin + LAST_WORD_FALLBACK_DURATION_MS,
                    duration = LAST_WORD_FALLBACK_DURATION_MS,
                    text = wordText,
                )
            )
        }

        if (words.isEmpty()) return null

        for (i in 0 until words.size - 1) {
            words[i].end = words[i + 1].begin
            words[i].duration = words[i].end - words[i].begin
        }
        val lastWordEnd = trailingEndMs?.takeIf { it > words.last().begin }
            ?: (words.last().begin + LAST_WORD_FALLBACK_DURATION_MS)
        words.last().end = lastWordEnd
        words.last().duration = lastWordEnd - words.last().begin

        val lineBegin = words.first().begin
        val lineEnd = words.last().end
        val lineText = words.joinToString("") { it.text.orEmpty() }
        return RichLyricLine(
            begin = lineBegin,
            end = lineEnd,
            duration = lineEnd - lineBegin,
            text = lineText,
            words = words,
        )
    }

    private fun parseLrcLine(raw: String): RichLyricLine? {
        val re = Pattern.compile("\\[(\\d{2}):(\\d{2})\\.(\\d{2,3})](.*)")
        val m = re.matcher(raw.trim())
        if (!m.matches()) return null
        val ms = toTimeMs(m.group(1), m.group(2), m.group(3))
        val text = m.group(4)!!.trim()
        if (text.isBlank()) return null
        return RichLyricLine(begin = ms, text = text)
    }

    private fun toTimeMs(minutes: String?, seconds: String?, fraction: String?): Long {
        val min = minutes?.toLongOrNull() ?: 0L
        val sec = seconds?.toLongOrNull() ?: 0L
        val fracMs = when (fraction?.length ?: 0) {
            1 -> fraction!!.toLong() * 100L
            2 -> fraction!!.toLong() * 10L
            3 -> fraction!!.toLong()
            else -> 0L
        }
        return min * 60_000L + sec * 1_000L + fracMs
    }

    private fun optNonNullString(obj: JSONObject, key: String): String {
        if (!obj.has(key) || obj.isNull(key)) return ""
        return obj.optString(key, "")
    }

    private fun buildDiagnosis(
        obj: JSONObject,
        lyric: String,
        rawLyric: String,
        translation: String,
        roma: String,
        format: String,
        includePreview: Boolean,
    ): LyricInfoDiagnosis {
        val preview = if (includePreview) {
            lyric.ifBlank { rawLyric }.lines().filter { it.isNotBlank() }.drop(3).take(10)
        } else {
            emptyList()
        }
        return LyricInfoDiagnosis(
            songName = optNonNullString(obj, "songName"),
            artist = optNonNullString(obj, "artist"),
            songId = optNonNullString(obj, "songId"),
            format = format,
            translationFormat = translation,
            lyricLength = lyric.length,
            lyricPreview = preview,
            album = optNonNullString(obj, "album"),
            songMid = optNonNullString(obj, "songMid"),
            rawLyricLength = rawLyric.length,
            translationLength = translation.length,
            romaLength = roma.length,
        )
    }

    fun diagnose(json: String): LyricInfoDiagnosis? {
        return try {
            val obj = JSONObject(json)
            buildDiagnosis(
                obj = obj,
                lyric = optNonNullString(obj, "lyric"),
                rawLyric = optNonNullString(obj, "rawLyric"),
                translation = optNonNullString(obj, "translation"),
                roma = optNonNullString(obj, "roma"),
                format = optNonNullString(obj, "format"),
                includePreview = true,
            )
        } catch (_: Exception) {
            null
        }
    }
}

private data class ParsedLine(val timeMs: Long, val raw: String)

private data class NewParsedEntry(
    val lineTagMs: Long,
    val line: RichLyricLine,
    var hasExplicitEnd: Boolean,
)

private data class LaneEntry(val timeMs: Long, val text: String?)

data class LyricInfoDiagnosis(
    val songName: String,
    val artist: String,
    val songId: String,
    val format: String,
    val translationFormat: String,
    val lyricLength: Int,
    val lyricPreview: List<String>,
    val album: String = "",
    val songMid: String = "",
    val rawLyricLength: Int = 0,
    val translationLength: Int = 0,
    val romaLength: Int = 0,
)
