/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.common.lyric

import android.content.Context
import android.os.Looper
import android.os.SystemClock
import com.juren233.hyperlyricsenhanced.common.coroutines.ModuleDispatchers
import com.juren233.hyperlyricsenhanced.online.utils.ChineseUtils
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger
import org.tukaani.xz.XZInputStream
import java.io.ByteArrayInputStream
import java.io.EOFException
import java.io.InputStream
import java.io.SequenceInputStream
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.EmptyCoroutineContext

/**
 * 统一 CJK（中文 / 日文 / 韩文）离线歌词分词引擎。
 *
 * 离线资产来源（`assets/dictionary/`）：
 * - `zh_lyric_words.xz`：1–5 字纯汉字词与成语标志，按上游 MIT `jieba` 词性定向清洗（保留全部单字、
 *   成语、`<NO_JIEBA>` 自定义歌词补充词及现代歌词白名单，剔除低价值机构/人名/学术化工/政务/长章回噪声），
 *   以 `HLD1` 列式前缀编码二进制格式 + `xz -9e` 存储（由 `scripts/build_zh_lyric_dictionary.py` 生成）；
 *   加载器同时保留旧版 TSV 回退以兼容测试或旧输入。
 * - `zh_hmm.xz`：量化 BMES 发射概率（MIT `jieba` finalseg HMM）
 * - `budoux_zh_hans.xz` / `budoux_zh_hant.xz` / `budoux_ja.xz`：纯 TSV 边界模型（Apache 2.0 Google `BudouX`）
 *
 * 线程与冷启动策略：
 * - 主线程遇到资产未就绪时绝不阻塞 I/O，立即触发后台预热并返回 BreakIterator 兜底（不写入缓存）。
 * - 预热完成后记录一条简洁日志，并在后续行中启用完整模型。
 */
internal object CjkLyricWordSegmenter {
    enum class CjkLanguage {
        CHINESE,
        JAPANESE,
        KOREAN,
    }

    private const val LOG_TAG = "CjkLyricWordSegmenter"
    private const val DICTIONARY_ASSET_PATH = "dictionary/zh_lyric_words.xz"
    private const val HMM_ASSET_PATH = "dictionary/zh_hmm.xz"
    private const val CACHE_MAX_SIZE = 512
    private val HLD1_MAGIC = byteArrayOf('H'.code.toByte(), 'L'.code.toByte(), 'D'.code.toByte(), '1'.code.toByte())

    // 中文 1–5 字 DAG 整数评分参数
    const val MAX_WORD_LENGTH = 5
    const val MAX_ZH_WORD_LENGTH = 5
    const val MAX_JA_WORD_LENGTH = 7
    const val MAX_KO_WORD_LENGTH = 7

    const val LOG_TOTAL = 107
    const val DEFAULT_1C = 4
    const val IDIOM_4_BONUS = 21
    const val IDIOM_5_BONUS = 27

    private const val BUDOUX_ZH_THRESHOLD = 300
    private const val BUDOUX_ZH_PENALTY_DIV = 58
    private const val BUDOUX_ZH_PENALTY_CAP = 36
    private const val SOFT_BREAK_PENALTY_IDIOM = 10
    private const val SOFT_BREAK_PENALTY_NORMAL = 24

    // 日文合并与回退参数
    private const val BUDOUX_JA_MERGE_MAX_SCORE = 150
    private const val BUDOUX_JA_FALLBACK_KANJI_THRESHOLD = 800

    // HMM BMES 状态索引
    private const val STATE_B = 0
    private const val STATE_M = 1
    private const val STATE_E = 2
    private const val STATE_S = 3
    private const val HMM_MISSING = -32000
    private const val HMM_IMPOSSIBLE = -1_000_000

    private val HMM_START = intArrayOf(-26, HMM_IMPOSSIBLE, HMM_IMPOSSIBLE, -147)
    private val HMM_TRANS = arrayOf(
        intArrayOf(HMM_IMPOSSIBLE, -92, -51, HMM_IMPOSSIBLE), // B -> M / E
        intArrayOf(HMM_IMPOSSIBLE, -126, -33, HMM_IMPOSSIBLE), // M -> M / E
        intArrayOf(-59, HMM_IMPOSSIBLE, HMM_IMPOSSIBLE, -81), // E -> B / S
        intArrayOf(-72, HMM_IMPOSSIBLE, HMM_IMPOSSIBLE, -67), // S -> B / S
    )

    private const val FUNC_CHARS =
        "我你他她它咱的了着过在是才就都也又还不把被给对为从向到跟和与或让叫令使呢吗吧啊呀哦嗯哪谁什怎这那每各很更最挺太真好能会要可想说看听做去来"

    private val FUNC_CHAR_SET: Set<Char> = FUNC_CHARS.toHashSet()

    /** 日文严禁合并的格助词与常见代词/指示词。 */
    private val JA_CASE_PARTICLES: Set<String> = hashSetOf(
        "は", "が", "を", "に", "の", "で", "と", "へ", "も", "や", "か", "ね", "よ", "さ",
    )

    private val JA_FORBIDDEN_MERGE: Set<String> = JA_CASE_PARTICLES + hashSetOf(
        "あの", "この", "その", "どの", "君", "僕", "私", "きっと", "また",
    )

    /** 日文歌唱活用 / 助动词后缀白名单（仅纯平假名，不含格助词）。 */
    private val JA_CONJUGATION_SUFFIXES: Set<String> = hashSetOf(
        "ない", "ないで", "なくて", "なかった",
        "て", "てる", "ている", "てた", "ていた",
        "して", "してる", "している", "してた", "していた",
        "えて", "えた", "えない", "えないで",
        "わない", "わないで", "わなかった",
        "た", "だ", "たい", "たく", "たくて",
        "れる", "られる", "せる", "させる",
        "よう", "ように", "なら", "ながら",
        "ちゃう", "じゃう", "しまう", "すぎる",
        "かった", "くて", "く", "ずに", "ぬ", "ん",
        "ます", "ました", "ません", "でした", "でしょう",
        "まで", "までも", "つつ", "そう", "そうだ",
    )

    private class WordBucket(
        val length: Int,
        val keys: CharArray,
        val packedWeights: ByteArray, // bit 0..6 = weight (1..127), bit 7 = idiom flag
        val size: Int,
    ) {
        fun lookupPacked(text: String, start: Int): Int {
            if (size == 0 || start < 0 || start + length > text.length) return -1
            val k = length
            var lo = 0
            var hi = size - 1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val base = mid * k
                var cmp = 0
                for (offset in 0 until k) {
                    val diff = keys[base + offset].code - text[start + offset].code
                    if (diff != 0) {
                        cmp = diff
                        break
                    }
                }
                when {
                    cmp < 0 -> lo = mid + 1
                    cmp > 0 -> hi = mid - 1
                    else -> return packedWeights[mid].toInt() and 0xFF
                }
            }
            return -1
        }
    }

    private class Dictionary(
        val buckets: Array<WordBucket?>, // index == length (1..5)
        val totalEntries: Int,
    ) {
        fun lookupPacked(text: String, start: Int, length: Int): Int {
            if (length !in 1..MAX_ZH_WORD_LENGTH) return -1
            return buckets[length]?.lookupPacked(text, start) ?: -1
        }
    }

    private class HmmModel(
        val chars: CharArray,
        val emissions: ShortArray, // size * 4 (B, M, E, S)
        val size: Int,
    ) {
        fun emissionAt(ch: Char, state: Int): Int {
            if (size == 0) return HMM_MISSING
            var lo = 0
            var hi = size - 1
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val diff = chars[mid].code - ch.code
                when {
                    diff < 0 -> lo = mid + 1
                    diff > 0 -> hi = mid - 1
                    else -> return emissions[mid * 4 + state].toInt()
                }
            }
            return HMM_MISSING
        }
    }

    private class Bundle(
        val dictionary: Dictionary?,
        val hmm: HmmModel?,
        val budouxZhHans: CjkBudouxModel?,
        val budouxZhHant: CjkBudouxModel?,
        val budouxJa: CjkBudouxModel?,
    ) {
        val budouxCount: Int
            get() = (if (budouxZhHans != null) 1 else 0) +
                (if (budouxZhHant != null) 1 else 0) +
                (if (budouxJa != null) 1 else 0)
    }

    @Volatile
    private var bundle: Bundle? = null

    @Volatile
    private var testDictionary: Dictionary? = null

    @Volatile
    private var loadFailed: Boolean = false

    @Volatile
    private var moduleApkPath: String? = null

    @Volatile
    private var runtimeContext: Context? = null

    private val asyncWarmUpInFlight = AtomicBoolean(false)

    private val cacheLock = Any()
    private val segmentCache = object : LinkedHashMap<String, List<IntRange>>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<IntRange>>?): Boolean =
            size > CACHE_MAX_SIZE
    }

    val isLoaded: Boolean get() = testDictionary != null || bundle?.dictionary != null

    val isBudouxJaLoaded: Boolean get() = bundle?.budouxJa != null

    fun setRuntimeContext(context: Context?) {
        val next = context?.applicationContext ?: context
        if (next != null && runtimeContext !== next) {
            loadFailed = false
        }
        runtimeContext = next
    }

    fun setModuleApkPath(path: String?) {
        if (path.isNullOrBlank()) return
        synchronized(this) {
            if (moduleApkPath == path && bundle?.dictionary != null) return
            moduleApkPath = path
            bundle = null
            loadFailed = false
        }
        clearCache()
    }

    /** 在后台线程预热全部离线 CJK 分词资产与繁简转换表。 */
    fun warmUp(context: Context) {
        setRuntimeContext(context)
        runCatching { ChineseUtils.warmUp(context) }
        ensureBundleLoaded(context)
    }

    /** 供核心类加载器内的官方 Provider Pack 通过 [CjkLyricsHighlightPolicy] 跨包复用离线分词预热。 */
    @JvmStatic
    fun warmUpFromHostBridge(context: Context, apkPath: String?) {
        setModuleApkPath(apkPath)
        warmUp(context)
    }

    /** 供 [CjkLyricsHighlightPolicy] 跨包复用核心完整 jieba + HMM + BudouX 分词，返回 `[start, endInclusive, ...]`。 */
    @JvmStatic
    fun segmentRangesBridge(
        text: String,
        languageOrdinal: Int,
        softBreakAfter: BooleanArray?,
    ): IntArray {
        val language = when (languageOrdinal) {
            CjkLyricsHighlightPolicy.LANGUAGE_JAPANESE -> CjkLanguage.JAPANESE
            CjkLyricsHighlightPolicy.LANGUAGE_KOREAN -> CjkLanguage.KOREAN
            else -> CjkLanguage.CHINESE
        }
        val ranges = segmentRanges(
            text = text,
            language = language,
            softBreakAfter = softBreakAfter,
        )
        val out = IntArray(ranges.size * 2)
        for (i in ranges.indices) {
            out[i * 2] = ranges[i].first
            out[i * 2 + 1] = ranges[i].last
        }
        return out
    }

    internal fun setTestDictionary(entries: Map<String, Int>, idioms: Set<String> = emptySet()) {
        val compiled = compileDictionary(
            entries.entries.asSequence().map { (word, weight) ->
                Triple(word, weight, word in idioms)
            },
        )
        synchronized(this) {
            testDictionary = compiled
        }
        clearCache()
    }

    internal fun clearTestDictionary() {
        synchronized(this) {
            testDictionary = null
            loadFailed = false
        }
        clearCache()
    }

    internal fun hasDictionaryWordForTest(word: String): Boolean {
        val dict = testDictionary ?: bundle?.dictionary ?: return false
        return dict.lookupPacked(word, 0, word.length) >= 0
    }

    internal fun dictionaryWordCountForTest(): Int =
        (testDictionary ?: bundle?.dictionary)?.totalEntries ?: 0

    internal fun resetForTest() {
        synchronized(this) {
            bundle = null
            testDictionary = null
            loadFailed = false
            moduleApkPath = null
            runtimeContext = null
        }
        asyncWarmUpInFlight.set(false)
        clearCache()
    }

    private fun clearCache() {
        synchronized(cacheLock) {
            segmentCache.clear()
        }
    }

    private fun currentTimeMs(): Long = runCatching {
        SystemClock.elapsedRealtime()
    }.getOrElse {
        System.currentTimeMillis()
    }

    private fun isMainThread(): Boolean = runCatching {
        val main = Looper.getMainLooper() ?: return false
        Looper.myLooper() === main
    }.getOrDefault(false)

    private fun scheduleAsyncWarmUp(context: Context) {
        if (!asyncWarmUpInFlight.compareAndSet(false, true)) return
        runCatching {
            ModuleDispatchers.IO.dispatch(EmptyCoroutineContext) {
                try {
                    runCatching { ChineseUtils.warmUp(context) }
                    ensureBundleLoaded(context)
                } finally {
                    asyncWarmUpInFlight.set(false)
                }
            }
        }.onFailure {
            asyncWarmUpInFlight.set(false)
        }
    }

    private fun ensureBundleLoaded(context: Context?): Bundle? {
        bundle?.let { return it }
        if (loadFailed) return null
        synchronized(this) {
            bundle?.let { return it }
            if (loadFailed) return null
            val startMs = currentTimeMs()
            val apkPath = moduleApkPath
            val dict = runCatching {
                CjkBudouxModel.openAssetStream(DICTIONARY_ASSET_PATH, context, apkPath)?.use { raw ->
                    XZInputStream(raw.buffered(), CjkBudouxModel.XZ_MEMORY_LIMIT_KIB).buffered().use(::loadDictionary)
                }
            }.getOrNull()
            val hmm = runCatching {
                CjkBudouxModel.openAssetStream(HMM_ASSET_PATH, context, apkPath)?.use { raw ->
                    XZInputStream(raw.buffered(), CjkBudouxModel.XZ_MEMORY_LIMIT_KIB).bufferedReader(Charsets.UTF_8).use { reader ->
                        compileHmm(reader.lineSequence().mapNotNull(::parseHmmLine))
                    }
                }
            }.getOrNull()
            val budouxZhHans = CjkBudouxModel.load(CjkBudouxModel.ZH_HANS_ASSET_PATH, context, apkPath)
            val budouxZhHant = CjkBudouxModel.load(CjkBudouxModel.ZH_HANT_ASSET_PATH, context, apkPath)
            val budouxJa = CjkBudouxModel.load(CjkBudouxModel.JA_ASSET_PATH, context, apkPath)

            if (dict != null || budouxJa != null) {
                val loaded = Bundle(
                    dictionary = dict,
                    hmm = hmm,
                    budouxZhHans = budouxZhHans,
                    budouxZhHant = budouxZhHant,
                    budouxJa = budouxJa,
                )
                bundle = loaded
                clearCache()
                val costMs = (currentTimeMs() - startMs).coerceAtLeast(0L)
                runCatching {
                    HookLogger.i(
                        LOG_TAG,
                        "离线分词资源已加载: words=${dict?.totalEntries ?: 0}, hmm=${hmm?.size ?: 0}, budoux=${loaded.budouxCount}, cost=${costMs}ms",
                    )
                }
                return loaded
            }
            loadFailed = true
            runCatching {
                HookLogger.w(LOG_TAG, "离线分词资源加载失败，将回退系统 BreakIterator")
            }
            return null
        }
    }

    private fun loadDictionary(input: InputStream): Dictionary {
        val header = ByteArray(HLD1_MAGIC.size)
        var headerLen = 0
        while (headerLen < header.size) {
            val n = input.read(header, headerLen, header.size - headerLen)
            if (n < 0) break
            headerLen += n
        }
        val isHld1 = headerLen == HLD1_MAGIC.size &&
            header[0] == HLD1_MAGIC[0] &&
            header[1] == HLD1_MAGIC[1] &&
            header[2] == HLD1_MAGIC[2] &&
            header[3] == HLD1_MAGIC[3]
        if (isHld1) {
            return decodeHld1Dictionary(input)
        }
        val combined = SequenceInputStream(ByteArrayInputStream(header, 0, headerLen), input)
        return combined.bufferedReader(Charsets.UTF_8).use { reader ->
            compileDictionary(reader.lineSequence().mapNotNull(::parseDictLine))
        }
    }

    /**
     * 直接从 `HLD1` 流式解码填充已排序的 `WordBucket`，避免临时 String / Triple 分配和运行时排序。
     */
    private fun decodeHld1Dictionary(input: InputStream): Dictionary {
        val maxWordLen = readByte(input)
        require(maxWordLen in 1..MAX_ZH_WORD_LENGTH) { "Invalid HLD1 maxWordLen=$maxWordLen" }
        val buckets = arrayOfNulls<WordBucket>(MAX_ZH_WORD_LENGTH + 1)
        var total = 0
        for (len in 1..maxWordLen) {
            val count = readIntLe(input)
            require(count >= 0) { "Invalid HLD1 bucket count=$count for len=$len" }
            if (count == 0) continue
            val keys = CharArray(count * len)
            // 列 1：前缀编码的 UTF-8 词表（仅含 BMP 字符）
            for (i in 0 until count) {
                val shared = readByte(input)
                require(shared in 0 until len && (i > 0 || shared == 0)) {
                    "Invalid HLD1 sharedPrefixLen=$shared for len=$len index=$i"
                }
                val base = i * len
                if (shared > 0) {
                    val prevBase = base - len
                    for (c in 0 until shared) {
                        keys[base + c] = keys[prevBase + c]
                    }
                }
                for (c in shared until len) {
                    keys[base + c] = readUtf8BmpChar(input)
                }
            }
            // 列 2：打包权重（bit 0..6 = weight 1..127，bit 7 = idiom flag）
            val packed = ByteArray(count)
            readFully(input, packed)
            buckets[len] = WordBucket(len, keys, packed, count)
            total += count
        }
        return Dictionary(buckets, total)
    }

    private fun readByte(input: InputStream): Int {
        val value = input.read()
        if (value < 0) throw EOFException("Unexpected end of HLD1 stream")
        return value
    }

    private fun readIntLe(input: InputStream): Int {
        val b0 = readByte(input)
        val b1 = readByte(input)
        val b2 = readByte(input)
        val b3 = readByte(input)
        return b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
    }

    private fun readFully(input: InputStream, dest: ByteArray) {
        var offset = 0
        while (offset < dest.size) {
            val n = input.read(dest, offset, dest.size - offset)
            if (n < 0) throw EOFException("Unexpected end of HLD1 weight column at $offset/${dest.size}")
            offset += n
        }
    }

    private fun readUtf8BmpChar(input: InputStream): Char {
        val b0 = readByte(input)
        return when {
            (b0 and 0x80) == 0 -> b0.toChar()
            (b0 and 0xE0) == 0xC0 -> {
                val b1 = readByte(input)
                require((b1 and 0xC0) == 0x80) { "Invalid UTF-8 continuation byte in HLD1" }
                (((b0 and 0x1F) shl 6) or (b1 and 0x3F)).toChar()
            }
            (b0 and 0xF0) == 0xE0 -> {
                val b1 = readByte(input)
                val b2 = readByte(input)
                require((b1 and 0xC0) == 0x80 && (b2 and 0xC0) == 0x80) {
                    "Invalid UTF-8 continuation byte in HLD1"
                }
                (((b0 and 0x0F) shl 12) or ((b1 and 0x3F) shl 6) or (b2 and 0x3F)).toChar()
            }
            else -> throw IllegalArgumentException("Unexpected non-BMP UTF-8 lead byte in HLD1: 0x${b0.toString(16)}")
        }
    }

    private fun parseDictLine(line: String): Triple<String, Int, Boolean>? {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return null
        val t1 = trimmed.indexOf('\t')
        if (t1 <= 0 || t1 >= trimmed.lastIndex) return null
        val word = trimmed.substring(0, t1)
        if (word.length !in 1..MAX_ZH_WORD_LENGTH) return null
        val t2 = trimmed.indexOf('\t', t1 + 1)
        val weightStr = if (t2 > t1) trimmed.substring(t1 + 1, t2) else trimmed.substring(t1 + 1)
        val weight = weightStr.trim().toIntOrNull() ?: return null
        val isIdiom = t2 > t1 && trimmed.substring(t2 + 1).trim() == "1"
        return Triple(word, weight, isIdiom)
    }

    private fun compileDictionary(entries: Sequence<Triple<String, Int, Boolean>>): Dictionary {
        val grouped = Array(MAX_ZH_WORD_LENGTH + 1) { ArrayList<Triple<String, Int, Boolean>>() }
        for (entry in entries) {
            val (word, weight, _) = entry
            if (word.length in 1..MAX_ZH_WORD_LENGTH && weight > 0) {
                grouped[word.length].add(entry)
            }
        }
        val buckets = arrayOfNulls<WordBucket>(MAX_ZH_WORD_LENGTH + 1)
        var total = 0
        for (len in 1..MAX_ZH_WORD_LENGTH) {
            val list = grouped[len]
            if (list.isEmpty()) continue
            list.sortWith { a, b -> compareUtf16(a.first, b.first) }
            var uniqueCount = 0
            for (i in list.indices) {
                val cur = list[i]
                if (uniqueCount > 0 && list[uniqueCount - 1].first == cur.first) {
                    val prev = list[uniqueCount - 1]
                    list[uniqueCount - 1] = Triple(
                        prev.first,
                        maxOf(prev.second, cur.second),
                        prev.third || cur.third,
                    )
                } else {
                    list[uniqueCount++] = cur
                }
            }
            val keys = CharArray(uniqueCount * len)
            val packed = ByteArray(uniqueCount)
            for (i in 0 until uniqueCount) {
                val entry = list[i]
                val base = i * len
                for (c in 0 until len) {
                    keys[base + c] = entry.first[c]
                }
                val w = entry.second.coerceIn(1, 127)
                packed[i] = (w or (if (entry.third) 0x80 else 0)).toByte()
            }
            buckets[len] = WordBucket(len, keys, packed, uniqueCount)
            total += uniqueCount
            list.clear()
        }
        return Dictionary(buckets, total)
    }

    private data class HmmEntry(val ch: Char, val b: Short, val m: Short, val e: Short, val s: Short)

    private fun parseHmmLine(line: String): HmmEntry? {
        if (line.isEmpty()) return null
        val parts = line.split('\t')
        if (parts.size < 5 || parts[0].length != 1) return null
        fun parseShort(raw: String): Short {
            val t = raw.trim()
            if (t.isEmpty()) return HMM_MISSING.toShort()
            return (t.toIntOrNull() ?: HMM_MISSING).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return HmmEntry(
            ch = parts[0][0],
            b = parseShort(parts[1]),
            m = parseShort(parts[2]),
            e = parseShort(parts[3]),
            s = parseShort(parts[4]),
        )
    }

    private fun compileHmm(entries: Sequence<HmmEntry>): HmmModel {
        val list = entries.toMutableList()
        list.sortBy { it.ch.code }
        var uniqueCount = 0
        for (i in list.indices) {
            val cur = list[i]
            if (uniqueCount > 0 && list[uniqueCount - 1].ch == cur.ch) {
                list[uniqueCount - 1] = cur
            } else {
                list[uniqueCount++] = cur
            }
        }
        val chars = CharArray(uniqueCount)
        val emissions = ShortArray(uniqueCount * 4)
        for (i in 0 until uniqueCount) {
            val entry = list[i]
            chars[i] = entry.ch
            val base = i * 4
            emissions[base + STATE_B] = entry.b
            emissions[base + STATE_M] = entry.m
            emissions[base + STATE_E] = entry.e
            emissions[base + STATE_S] = entry.s
        }
        return HmmModel(chars, emissions, uniqueCount)
    }

    private fun compareUtf16(a: String, b: String): Int {
        val n = minOf(a.length, b.length)
        for (i in 0 until n) {
            val diff = a[i].code - b[i].code
            if (diff != 0) return diff
        }
        return a.length - b.length
    }

    // ==================== 语种与字符判定 ====================

    fun isHanCodePoint(cp: Int): Boolean =
        Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN

    fun isJapaneseKanaOrLong(cp: Int): Boolean =
        cp in 0x3040..0x309F || // Hiragana
            cp in 0x30A0..0x30FF || // Katakana
            cp in 0x31F0..0x31FF || // Katakana Phonetic Extensions
            cp == 0x30FC // 長音符 ー

    fun isJapaneseScriptCodePoint(cp: Int): Boolean =
        isHanCodePoint(cp) || isJapaneseKanaOrLong(cp) || cp == 0x3005 // 々

    fun isHangulCodePoint(cp: Int): Boolean =
        cp in 0xAC00..0xD7AF || // Hangul Syllables
            cp in 0x1100..0x11FF || // Hangul Jamo
            cp in 0x3130..0x318F // Hangul Compatibility Jamo

    /** 行级 CJK 语种判定：日文假名/长音 > 韩文谚文 > 中文汉字 > null。 */
    fun detectLineCjkLanguage(text: String): CjkLanguage? {
        var hasHangul = false
        var hasHan = false
        var i = 0
        while (i < text.length) {
            val cp = Character.codePointAt(text, i)
            if (isJapaneseKanaOrLong(cp)) return CjkLanguage.JAPANESE
            if (isHangulCodePoint(cp)) {
                hasHangul = true
            } else if (isHanCodePoint(cp)) {
                hasHan = true
            }
            i += Character.charCount(cp)
        }
        return when {
            hasHangul -> CjkLanguage.KOREAN
            hasHan -> CjkLanguage.CHINESE
            else -> null
        }
    }

    private fun containsHan(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val cp = Character.codePointAt(text, i)
            if (isHanCodePoint(cp)) return true
            i += Character.charCount(cp)
        }
        return false
    }

    private fun isJapaneseNoBreakStartChar(ch: Char): Boolean =
        ch == 'ー' || ch == '々' ||
            ch == 'っ' || ch == 'ゃ' || ch == 'ゅ' || ch == 'ょ' ||
            ch == 'ぁ' || ch == 'ぃ' || ch == 'ぅ' || ch == 'ぇ' || ch == 'ぉ' ||
            ch == 'ッ' || ch == 'ャ' || ch == 'ュ' || ch == 'ョ' ||
            ch == 'ァ' || ch == 'ィ' || ch == 'ゥ' || ch == 'ェ' || ch == 'ォ'

    // ==================== 对外分词入口 ====================

    private val defaultSimplifier: (String) -> String = ChineseUtils::toSimplified

    fun segment(
        text: String,
        language: CjkLanguage? = detectLineCjkLanguage(text),
        softBreakAfter: BooleanArray? = null,
    ): List<String> {
        if (text.isEmpty()) return emptyList()
        val ranges = segmentRanges(text, language = language, softBreakAfter = softBreakAfter)
        return ranges.map { range -> text.substring(range.first, range.last + 1) }
    }

    fun segmentRanges(
        text: String,
        language: CjkLanguage? = detectLineCjkLanguage(text),
        softBreakAfter: BooleanArray? = null,
        simplify: (String) -> String = defaultSimplifier,
    ): List<IntRange> {
        if (text.isEmpty()) return emptyList()
        val effectiveLang = language ?: detectLineCjkLanguage(text)
            ?: return fallbackSegmentRanges(text, Locale.SIMPLIFIED_CHINESE)

        val useDefaultCache = simplify === defaultSimplifier &&
            testDictionary == null
        val cacheKey = if (useDefaultCache) {
            buildSegmentCacheKey(effectiveLang, text, softBreakAfter)
        } else {
            null
        }
        if (cacheKey != null) {
            synchronized(cacheLock) {
                segmentCache[cacheKey]?.let { return it }
            }
        }

        val currentTestDict = testDictionary
        val loadedBundle = if (currentTestDict != null) {
            bundle
        } else {
            bundle ?: run {
                val ctx = runtimeContext
                if (isMainThread()) {
                    if (ctx != null && !loadFailed) {
                        scheduleAsyncWarmUp(ctx)
                    }
                    return fallbackByLanguage(text, effectiveLang)
                }
                ensureBundleLoaded(ctx)
            }
        }

        val result = when (effectiveLang) {
            CjkLanguage.CHINESE -> {
                val dict = currentTestDict ?: loadedBundle?.dictionary
                    ?: return fallbackByLanguage(text, CjkLanguage.CHINESE)
                val hmm = if (currentTestDict != null) null else loadedBundle?.hmm
                segmentChinese(text, dict, hmm, loadedBundle, softBreakAfter, simplify)
            }
            CjkLanguage.JAPANESE -> {
                segmentJapanese(text, loadedBundle?.budouxJa, softBreakAfter)
            }
            CjkLanguage.KOREAN -> {
                segmentKorean(text)
            }
        }

        if (cacheKey != null && (currentTestDict == null)) {
            synchronized(cacheLock) {
                segmentCache[cacheKey] = result
            }
        }
        return result
    }

    /**
     * 构造分词缓存键：无软断句（或全 `false`）归一化为 `"<lang>:<text>"`；
     * 存在软断句时以 `"S<lang>:<true 下标 CSV>:<text>"` 前缀隔离，确保与普通键零碰撞。
     */
    private fun buildSegmentCacheKey(
        language: CjkLanguage,
        text: String,
        softBreakAfter: BooleanArray?,
    ): String {
        if (softBreakAfter != null && softBreakAfter.isNotEmpty()) {
            val limit = minOf(softBreakAfter.size, text.length)
            var firstTrue = -1
            for (i in 0 until limit) {
                if (softBreakAfter[i]) {
                    firstTrue = i
                    break
                }
            }
            if (firstTrue >= 0) {
                return buildString(text.length + 16) {
                    append('S')
                    append(language.ordinal)
                    append(':')
                    append(firstTrue)
                    for (i in firstTrue + 1 until limit) {
                        if (softBreakAfter[i]) {
                            append(',')
                            append(i)
                        }
                    }
                    append(':')
                    append(text)
                }
            }
        }
        return "${language.ordinal}:$text"
    }

    private fun fallbackByLanguage(text: String, language: CjkLanguage): List<IntRange> = when (language) {
        CjkLanguage.CHINESE -> fallbackSegmentRanges(text, Locale.SIMPLIFIED_CHINESE)
        CjkLanguage.JAPANESE -> fallbackSegmentRanges(text, Locale.JAPANESE)
        CjkLanguage.KOREAN -> segmentKorean(text)
    }

    // ==================== 中文引擎（简/繁 + 成语 + HMM + BudouX + 软断句） ====================

    private fun segmentChinese(
        originalText: String,
        dict: Dictionary,
        hmm: HmmModel?,
        loadedBundle: Bundle?,
        softBreakAfter: BooleanArray?,
        simplify: (String) -> String,
    ): List<IntRange> {
        val hasHan = containsHan(originalText)
        val simplified = if (hasHan) {
            runCatching { simplify(originalText) }.getOrNull()
                ?.takeIf { it.length == originalText.length }
        } else {
            null
        }
        val workText = simplified ?: originalText
        val isTraditional = simplified != null && simplified != originalText
        val budouxModel = if (hasHan && loadedBundle != null) {
            if (isTraditional) loadedBundle.budouxZhHant ?: loadedBundle.budouxZhHans
            else loadedBundle.budouxZhHans
        } else {
            null
        }
        val bscores = budouxModel?.boundaryScores(originalText)

        val out = ArrayList<IntRange>()
        val n = workText.length
        var i = 0
        while (i < n) {
            val cp = Character.codePointAt(workText, i)
            if (!isHanCodePoint(cp)) {
                val start = i
                i += Character.charCount(cp)
                while (i < n) {
                    val nextCp = Character.codePointAt(workText, i)
                    if (isHanCodePoint(nextCp)) break
                    i += Character.charCount(nextCp)
                }
                out += start until i
                continue
            }
            val spanStart = i
            var hasSurrogate = Character.charCount(cp) > 1
            i += Character.charCount(cp)
            while (i < n) {
                val nextCp = Character.codePointAt(workText, i)
                if (!isHanCodePoint(nextCp)) break
                val cc = Character.charCount(nextCp)
                if (cc > 1) hasSurrogate = true
                i += cc
            }
            val spanEnd = i
            if (!hasSurrogate) {
                segmentHanBmpSpan(dict, hmm, workText, bscores, softBreakAfter, spanStart, spanEnd, out)
            } else {
                segmentHanMixedCodePointSpan(dict, hmm, workText, bscores, softBreakAfter, spanStart, spanEnd, out)
            }
        }
        return out
    }

    private fun segmentHanBmpSpan(
        dict: Dictionary,
        hmm: HmmModel?,
        text: String,
        bscores: IntArray?,
        softBreakAfter: BooleanArray?,
        start: Int,
        end: Int,
        out: MutableList<IntRange>,
    ) {
        val len = end - start
        if (len <= 0) return
        if (len == 1) {
            out += start until end
            return
        }
        val dp = IntArray(len + 1)
        val next = IntArray(len)
        dp[len] = 0
        for (i in len - 1 downTo 0) {
            val absStart = start + i
            val packed1 = dict.lookupPacked(text, absStart, 1)
            val w1 = if (packed1 >= 0) packed1 and 0x7F else DEFAULT_1C
            var bestScore = (w1 - LOG_TOTAL) + dp[i + 1]
            var bestNext = i + 1

            val maxK = minOf(MAX_ZH_WORD_LENGTH, len - i)
            for (k in 2..maxK) {
                val packed = dict.lookupPacked(text, absStart, k)
                if (packed < 0) continue
                val wk = packed and 0x7F
                val isIdiom = (packed and 0x80) != 0
                val bonus = when {
                    isIdiom && k == 4 -> IDIOM_4_BONUS
                    isIdiom && k == 5 -> IDIOM_5_BONUS
                    else -> 0
                }
                var penalty = 0
                if (!isIdiom && bscores != null) {
                    var maxInner = Int.MIN_VALUE
                    for (j in absStart + 1 until absStart + k) {
                        val s = bscores[j]
                        if (s > maxInner) maxInner = s
                    }
                    if (maxInner > BUDOUX_ZH_THRESHOLD) {
                        penalty += minOf(
                            BUDOUX_ZH_PENALTY_CAP,
                            (maxInner - BUDOUX_ZH_THRESHOLD) / BUDOUX_ZH_PENALTY_DIV,
                        )
                    }
                }
                if (softBreakAfter != null) {
                    for (j in absStart until absStart + k - 1) {
                        if (j in softBreakAfter.indices && softBreakAfter[j]) {
                            penalty += if (isIdiom) SOFT_BREAK_PENALTY_IDIOM else SOFT_BREAK_PENALTY_NORMAL
                            break
                        }
                    }
                }
                val candidate = (wk + bonus - penalty - LOG_TOTAL) + dp[i + k]
                if (candidate > bestScore) {
                    bestScore = candidate
                    bestNext = i + k
                }
            }
            dp[i] = bestScore
            next[i] = bestNext
        }

        // 收集 DAG 路径并把连续单字（不跨 softBreakAfter）送入量化 HMM Viterbi。
        var cur = 0
        var bufStart = -1
        var bufLen = 0
        while (cur < len) {
            val nxt = next[cur]
            if (nxt - cur == 1) {
                if (bufLen == 0) bufStart = start + cur
                bufLen++
                val absCur = start + cur
                if (softBreakAfter != null && absCur in softBreakAfter.indices && softBreakAfter[absCur]) {
                    flushSingleCharBuffer(hmm, text, bufStart, bufLen, out)
                    bufLen = 0
                }
            } else {
                if (bufLen > 0) {
                    flushSingleCharBuffer(hmm, text, bufStart, bufLen, out)
                    bufLen = 0
                }
                out += (start + cur) until (start + nxt)
            }
            cur = nxt
        }
        if (bufLen > 0) {
            flushSingleCharBuffer(hmm, text, bufStart, bufLen, out)
        }
    }

    private fun flushSingleCharBuffer(
        hmm: HmmModel?,
        text: String,
        start: Int,
        length: Int,
        out: MutableList<IntRange>,
    ) {
        if (length <= 0) return
        if (length == 1 || hmm == null) {
            for (i in 0 until length) {
                val p = start + i
                out += p..p
            }
            return
        }
        viterbiHmm(hmm, text, start, length, out)
    }

    private fun viterbiHmm(
        hmm: HmmModel,
        text: String,
        start: Int,
        length: Int,
        out: MutableList<IntRange>,
    ) {
        val prevDp = IntArray(4)
        val curDp = IntArray(4)
        val path = Array(length) { IntArray(4) }

        val ch0 = text[start]
        for (s in 0 until 4) {
            prevDp[s] = HMM_START[s] + hmm.emissionAt(ch0, s)
        }
        for (t in 1 until length) {
            val ch = text[start + t]
            for (s in 0 until 4) {
                val em = hmm.emissionAt(ch, s)
                var bestScore = Int.MIN_VALUE / 2
                var bestPrev = STATE_S
                for (ps in 0 until 4) {
                    val tr = HMM_TRANS[ps][s]
                    if (tr <= HMM_IMPOSSIBLE) continue
                    val cand = prevDp[ps] + tr + em
                    if (cand > bestScore) {
                        bestScore = cand
                        bestPrev = ps
                    }
                }
                curDp[s] = bestScore
                path[t][s] = bestPrev
            }
            System.arraycopy(curDp, 0, prevDp, 0, 4)
        }

        // 合法终止态仅为 E 或 S。
        val lastState = if (prevDp[STATE_E] >= prevDp[STATE_S]) STATE_E else STATE_S
        val states = IntArray(length)
        states[length - 1] = lastState
        for (t in length - 1 downTo 1) {
            states[t - 1] = path[t][states[t]]
        }

        var wordStart = -1
        for (i in 0 until length) {
            when (states[i]) {
                STATE_B -> wordStart = i
                STATE_E -> {
                    val ws = if (wordStart >= 0) wordStart else i
                    emitHmmWordWithGuards(text, start + ws, start + i + 1, out)
                    wordStart = -1
                }
                STATE_S -> {
                    if (wordStart >= 0) {
                        emitHmmWordWithGuards(text, start + wordStart, start + i, out)
                        wordStart = -1
                    }
                    val p = start + i
                    out += p..p
                }
                STATE_M -> if (wordStart < 0) wordStart = i
            }
        }
        if (wordStart >= 0) {
            emitHmmWordWithGuards(text, start + wordStart, start + length, out)
        }
    }

    /** HMM 输出双保护：① 2 字词含虚词拆回单字；② >= 3 字全同字拆回单字。 */
    private fun emitHmmWordWithGuards(
        text: String,
        absStart: Int,
        absEnd: Int,
        out: MutableList<IntRange>,
    ) {
        val wordLen = absEnd - absStart
        if (wordLen == 2) {
            if (text[absStart] in FUNC_CHAR_SET || text[absEnd - 1] in FUNC_CHAR_SET) {
                out += absStart..absStart
                out += (absStart + 1)..(absStart + 1)
                return
            }
        } else if (wordLen >= 3) {
            val first = text[absStart]
            var allSame = true
            for (i in absStart + 1 until absEnd) {
                if (text[i] != first) {
                    allSame = false
                    break
                }
            }
            if (allSame) {
                for (i in absStart until absEnd) {
                    out += i..i
                }
                return
            }
        }
        out += absStart until absEnd
    }

    private fun segmentHanMixedCodePointSpan(
        dict: Dictionary,
        hmm: HmmModel?,
        text: String,
        bscores: IntArray?,
        softBreakAfter: BooleanArray?,
        start: Int,
        end: Int,
        out: MutableList<IntRange>,
    ) {
        var i = start
        while (i < end) {
            val cp = Character.codePointAt(text, i)
            if (Character.charCount(cp) > 1) {
                out += i until (i + 2)
                i += 2
            } else {
                val bmpStart = i
                i++
                while (i < end) {
                    val nextCp = Character.codePointAt(text, i)
                    if (Character.charCount(nextCp) > 1) break
                    i++
                }
                segmentHanBmpSpan(dict, hmm, text, bscores, softBreakAfter, bmpStart, i, out)
            }
        }
    }

    // ==================== 日文引擎（ICU ja_JP + BudouX-ja + 活用合并 + 助词保护） ====================

    private fun segmentJapanese(
        text: String,
        budouxJa: CjkBudouxModel?,
        softBreakAfter: BooleanArray?,
    ): List<IntRange> {
        val bscores = budouxJa?.boundaryScores(text)
        val baseRanges = tryIcuBreakRanges(text, Locale.JAPANESE)
            ?: segmentJapaneseWithBudouxFallback(text, bscores, softBreakAfter)
        val protectedRanges = attachJapaneseNoBreakLeadingChars(text, baseRanges)
        return mergeJapaneseConjugations(text, protectedRanges, bscores, softBreakAfter)
    }

    private fun segmentJapaneseWithBudouxFallback(
        text: String,
        bscores: IntArray?,
        softBreakAfter: BooleanArray?,
    ): List<IntRange> {
        if (bscores == null || text.length <= 1) {
            return if (text.isEmpty()) emptyList() else listOf(0 until text.length)
        }
        val raw = ArrayList<IntRange>()
        var start = 0
        for (i in 1 until text.length) {
            val prev = text[i - 1]
            val curr = text[i]
            if (isJapaneseNoBreakStartChar(curr)) continue
            val isSoftBreak = softBreakAfter != null && (i - 1) in softBreakAfter.indices && softBreakAfter[i - 1]
            val prevIsKanji = isHanCodePoint(prev.code)
            val currIsKanji = isHanCodePoint(curr.code)
            val threshold = if (prevIsKanji && currIsKanji) BUDOUX_JA_FALLBACK_KANJI_THRESHOLD else 0
            val shouldBreak = isSoftBreak ||
                prev.isWhitespace() != curr.isWhitespace() ||
                bscores[i] > threshold
            if (shouldBreak && i > start) {
                raw += start until i
                start = i
            }
        }
        if (start < text.length) {
            raw += start until text.length
        }

        // 剥离内容词尾部单个格助词（如 `笑顔が` -> `笑顔 | が`）。
        val out = ArrayList<IntRange>(raw.size)
        for (range in raw) {
            val len = range.last - range.first + 1
            if (len > 1) {
                val lastChar = text[range.last].toString()
                if (lastChar in JA_CASE_PARTICLES) {
                    out += range.first until range.last
                    out += range.last..range.last
                    continue
                }
            }
            out += range
        }
        return out
    }

    private fun attachJapaneseNoBreakLeadingChars(
        text: String,
        ranges: List<IntRange>,
    ): List<IntRange> {
        if (ranges.size <= 1) return ranges
        val out = ArrayList<IntRange>(ranges.size)
        for (range in ranges) {
            if (out.isNotEmpty() &&
                out.last().last + 1 == range.first &&
                isJapaneseNoBreakStartChar(text[range.first])
            ) {
                val prev = out.removeAt(out.lastIndex)
                out += prev.first..range.last
            } else {
                out += range
            }
        }
        return out
    }

    private fun mergeJapaneseConjugations(
        text: String,
        ranges: List<IntRange>,
        bscores: IntArray?,
        softBreakAfter: BooleanArray?,
    ): List<IntRange> {
        if (ranges.size <= 1) return ranges
        var current = ranges
        repeat(4) {
            val merged = mergeJapaneseConjugationsPass(text, current, bscores, softBreakAfter)
            if (merged.size == current.size) return merged
            current = merged
        }
        return current
    }

    private fun mergeJapaneseConjugationsPass(
        text: String,
        ranges: List<IntRange>,
        bscores: IntArray?,
        softBreakAfter: BooleanArray?,
    ): List<IntRange> {
        if (ranges.size <= 1) return ranges
        val out = ArrayList<IntRange>(ranges.size)
        for (range in ranges) {
            if (out.isEmpty()) {
                out += range
                continue
            }
            val prev = out.last()
            val prevEnd = prev.last + 1
            val adjacent = prevEnd == range.first
            val blockedBySoftBreak = softBreakAfter != null &&
                (prevEnd - 1) in softBreakAfter.indices &&
                softBreakAfter[prevEnd - 1]
            val budouxOk = bscores == null || prevEnd >= bscores.size || bscores[prevEnd] <= BUDOUX_JA_MERGE_MAX_SCORE
            val mergedLen = range.last - prev.first + 1
            val prevText = text.substring(prev.first, prev.last + 1)
            val nextText = text.substring(range.first, range.last + 1)

            val prevEndsWithForbidden = prevText in JA_FORBIDDEN_MERGE
            val isNegativeDe = prevText.endsWith("ない") && nextText == "で"
            val isYoKatta = prevText == "よ" && nextText == "かった"
            val canMerge = adjacent &&
                !blockedBySoftBreak &&
                budouxOk &&
                mergedLen <= MAX_JA_WORD_LENGTH &&
                (
                    isNegativeDe ||
                        isYoKatta ||
                        (
                            !prevEndsWithForbidden &&
                                nextText !in JA_FORBIDDEN_MERGE &&
                                isAllHiragana(nextText) &&
                                nextText in JA_CONJUGATION_SUFFIXES
                            )
                    )

            if (canMerge) {
                out[out.lastIndex] = prev.first..range.last
            } else {
                out += range
            }
        }
        return out
    }

    private fun isAllHiragana(text: String): Boolean {
        if (text.isEmpty()) return false
        for (ch in text) {
            if (ch.code !in 0x3040..0x309F) return false
        }
        return true
    }

    // ==================== 韩文引擎（自然词节 + >7 音节 ICU 兜底） ====================

    private fun segmentKorean(text: String): List<IntRange> {
        val out = ArrayList<IntRange>()
        val n = text.length
        var i = 0
        while (i < n) {
            val cp = Character.codePointAt(text, i)
            if (!isHangulCodePoint(cp)) {
                val start = i
                i += Character.charCount(cp)
                while (i < n) {
                    val nextCp = Character.codePointAt(text, i)
                    if (isHangulCodePoint(nextCp)) break
                    i += Character.charCount(nextCp)
                }
                out += start until i
                continue
            }
            val start = i
            var count = 1
            i += Character.charCount(cp)
            while (i < n) {
                val nextCp = Character.codePointAt(text, i)
                if (!isHangulCodePoint(nextCp)) break
                count++
                i += Character.charCount(nextCp)
            }
            val end = i
            if (count <= MAX_KO_WORD_LENGTH) {
                out += start until end
            } else {
                val subText = text.substring(start, end)
                val icuRanges = tryIcuBreakRanges(subText, Locale.KOREAN)
                if (icuRanges != null && icuRanges.size > 1) {
                    for (r in icuRanges) {
                        val absStart = start + r.first
                        val absEnd = start + r.last + 1
                        appendKoreanSafeChunks(absStart, absEnd, out)
                    }
                } else {
                    appendKoreanSafeChunks(start, end, out)
                }
            }
        }
        return out
    }

    private fun appendKoreanSafeChunks(start: Int, end: Int, out: MutableList<IntRange>) {
        var cur = start
        while (cur < end) {
            val len = end - cur
            if (len <= MAX_KO_WORD_LENGTH) {
                out += cur until end
                break
            }
            val chunk = minOf(4, len)
            out += cur until (cur + chunk)
            cur += chunk
        }
    }

    // ==================== BreakIterator 工具 ====================

    private fun tryIcuBreakRanges(text: String, locale: Locale): List<IntRange>? = runCatching {
        val iterator = android.icu.text.BreakIterator.getWordInstance(locale)
        iterator.setText(text)
        val result = ArrayList<IntRange>()
        var start = iterator.first()
        var end = iterator.next()
        while (end != android.icu.text.BreakIterator.DONE) {
            if (end > start) result += start until end
            start = end
            end = iterator.next()
        }
        result.takeIf { it.isNotEmpty() }
    }.getOrNull()

    private fun fallbackSegmentRanges(text: String, locale: Locale): List<IntRange> {
        tryIcuBreakRanges(text, locale)?.let { return it }
        runCatching {
            val iterator = java.text.BreakIterator.getWordInstance(locale)
            iterator.setText(text)
            val result = ArrayList<IntRange>()
            var start = iterator.first()
            var end = iterator.next()
            while (end != java.text.BreakIterator.DONE) {
                if (end > start) result += start until end
                start = end
                end = iterator.next()
            }
            if (result.isNotEmpty()) return result
        }
        val result = ArrayList<IntRange>()
        var i = 0
        while (i < text.length) {
            val cc = Character.charCount(Character.codePointAt(text, i))
            result += i until (i + cc)
            i += cc
        }
        return result
    }
}
