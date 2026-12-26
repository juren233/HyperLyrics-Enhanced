/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.utils.loganalysis

import com.juren233.hyperlyricsenhanced.common.coroutines.ModuleThreads
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** 近期崩溃的归因分类。 */
internal enum class CrashAttribution {
    /** 确属本模块（进程为本模块，或堆栈命中本模块/官方插件/Lyricon/hle./libdexkit.so 特征）。 */
    MODULE,

    /** 白名单内宿主/音乐 App 崩溃，但堆栈未命中任何本模块特征。 */
    OTHER_MODULE_OR_APP,
}

/** 一条从 `logcat -b crash` 解析出的白名单进程崩溃记录。 */
internal data class RecentCrashRecord(
    val kind: Kind,
    val processName: String,
    val pid: Int?,
    val timestampMillis: Long?,
    val timestampText: String,
    val summary: String,
    val stackLines: List<String>,
    val rawBlock: String,
    val attribution: CrashAttribution,
    val suspectPackage: String? = null,
    val suspectLabel: String? = null,
    val suspectCandidates: List<String> = emptyList(),
) {
    val packageName: String get() = processName.substringBefore(':')
    val confirmedModule: Boolean get() = attribution == CrashAttribution.MODULE

    /** 展示给用户的可疑模块/应用名；优先已解析的应用名，其次识别到的包名前缀。 */
    val suspectDisplayName: String? get() = suspectLabel?.takeIf(String::isNotBlank) ?: suspectPackage?.takeIf(String::isNotBlank)

    enum class Kind { JAVA, NATIVE }
}

/** 按需读取系统崩溃缓冲的结果。 */
internal sealed interface CrashLogReadResult {
    data class Ok(val records: List<RecentCrashRecord>) : CrashLogReadResult
    data object NoRoot : CrashLogReadResult
    data class Failed(val reason: String) : CrashLogReadResult
}

internal data class CrashShellResult(
    val exitCode: Int,
    val stdout: ByteArray,
    val truncated: Boolean,
)

/**
 * 仅在 App 侧用户触发「日志分析」或「导出全部日志」时按需执行一次带超时与字节上限的
 * `logcat -b crash` 读取，不在宿主进程增加任何常驻 Hook、线程或异常处理器。
 */
internal object CrashLogScanner {
    const val MAX_READ_BYTES = 512 * 1024
    const val MAX_EXPORT_CHARS = 128 * 1024
    const val COMMAND_TIMEOUT_SECONDS = 5L
    const val CMD_YEAR_THREADTIME = "logcat -b crash -v year,threadtime -d"
    const val CMD_THREADTIME = "logcat -b crash -v threadtime -d"

    private const val SYSTEM_UI_PACKAGE = "com.android.systemui"
    private const val MIUI_SYSTEM_UI_PLUGIN_PACKAGE = "miui.systemui.plugin"
    private const val FUTURE_ROLLBACK_TOLERANCE_MILLIS = 24L * 60L * 60L * 1000L
    private const val TRUNCATED_HEADER = "... [earlier crash logs truncated to keep newest entries]\n"

    /** 作用域里可能包含的非音乐系统包，不纳入隐私白名单。 */
    private val NON_MUSIC_SYSTEM_PACKAGES = setOf(
        "android",
        "system_server",
        "com.android.settings",
        "com.miui.aod",
        "com.android.phone",
        "com.android.providers.settings",
        "com.miui.home",
    )

    private val SYSTEM_HOST_PACKAGES = setOf(
        SYSTEM_UI_PACKAGE,
        MIUI_SYSTEM_UI_PLUGIN_PACKAGE,
    )

    /** 识别第三方模块或 App 时跳过的系统、语言、UI 与 Xposed 框架前缀。 */
    private val NON_SUSPECT_PREFIXES = listOf(
        "java.",
        "javax.",
        "kotlin.",
        "kotlinx.",
        "android.",
        "androidx.",
        "dalvik.",
        "sun.",
        "libcore.",
        "org.json.",
        "com.android.",
        "com.miui.",
        "miui.",
        "miuix.",
        "com.xiaomi.",
        "io.github.libxposed.",
        "de.robv.android.xposed.",
        "org.lsposed.",
        "org.matrix.vector.",
        "LSPHooker_",
    )

    private val LOGCAT_LINE = Regex(
        """^(?:(\d{4})-)?(\d{2})-(\d{2})\s+(\d{2}):(\d{2}):(\d{2})\.(\d{3})\s+(\d+)\s+(\d+)\s+([VDIWEFA])\s+([^:]+?)\s*:\s?(.*)$""",
    )
    private val JAVA_PROCESS_LINE = Regex("""^Process:\s*([^\s,]+)(?:,\s*PID:\s*(\d+))?""")
    private val NATIVE_PID_LINE = Regex("""^pid:\s*(\d+),\s*tid:\s*\d+,\s*name:.*?>>>\s*([^\s<]+)\s*<<<""")
    private val NATIVE_FRAME_LINE = Regex("""^#\d{2}\s+pc\s+""")
    private val NATIVE_DATA_APP_PACKAGE = Regex(
        """/data/app/(?:~~[^/]+/)?([A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z0-9_]+)+)(?:-[A-Za-z0-9_=-]+)?(?:/|$)""",
    )
    private val JAVA_AT_FRAME = Regex("""^at\s+([A-Za-z0-9_.$]+)\s*\(""")
    private val JAVA_TYPE_TOKEN = Regex("""\b([a-z][a-z0-9_]*(?:\.[a-z][a-z0-9_]*)+)\.[A-Z][A-Za-z0-9_$]*""")

    /** 精确边界匹配 `-repackageclasses 'hle'` 产生的 `hle.` 类帧，避免误命中普通英文单词（如 `while.`）。 */
    private val HLE_CLASS_FRAME = Regex(
        """(?:^|[^A-Za-z0-9_.$])hle\.[A-Za-z_$][A-Za-z0-9_$]*(?:[.$][A-Za-z0-9_$]+)*(?:[:(\s]|$)""",
    )

    private val JAVA_MODULE_MARKERS = listOf(
        "com.juren233.hyperlyricsenhanced.",
        "com.juren233.hle.providers.",
        "io.github.proify.lyricon.",
    )

    /** 构造隐私白名单：系统界面、插件、模块自身、内置音乐 App 清单及作用域中勾选的音乐 App。 */
    fun buildAllowedPackages(scopePackages: Set<String>? = null): Set<String> = buildSet {
        add(SYSTEM_UI_PACKAGE)
        add(MIUI_SYSTEM_UI_PLUGIN_PACKAGE)
        add(OfficialProviderCatalog.CORE_PACKAGE_NAME)
        OfficialProviderCatalog.definitions.forEach { addAll(it.targetPackages) }
        scopePackages?.forEach { raw ->
            val pkg = raw.substringBefore(':').trim()
            if (pkg.isNotEmpty() && pkg !in NON_MUSIC_SYSTEM_PACKAGES) {
                add(pkg)
            }
        }
    }

    /**
     * 读取并解析近期崩溃日志。优先使用 `-v year,threadtime`，若返回非 0 或存在日志行却无合法年份行，
     * 自动回退到 `-v threadtime` 并按当前年份推断。
     */
    fun read(
        allowedPackages: Set<String> = buildAllowedPackages(),
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        maxBytes: Int = MAX_READ_BYTES,
        commandRunner: (String) -> CrashShellResult? = { cmd -> runRootCommand(cmd, maxBytes) },
    ): CrashLogReadResult {
        val primary = commandRunner(CMD_YEAR_THREADTIME)
        val selected = if (primary != null && primary.exitCode == 0) {
            val primaryText = decodeTailText(primary.stdout, primary.truncated)
            if (!needsThreadtimeFallback(primaryText)) {
                return CrashLogReadResult.Ok(
                    parse(
                        output = primaryText,
                        allowedPackages = allowedPackages,
                        nowMillis = nowMillis,
                        zoneId = zoneId,
                    ),
                )
            }
            commandRunner(CMD_THREADTIME) ?: primary
        } else {
            commandRunner(CMD_THREADTIME) ?: return CrashLogReadResult.Failed(
                if (primary == null) "command_timeout_or_error" else "exit=${primary.exitCode}",
            )
        }
        if (selected.exitCode != 0) {
            return CrashLogReadResult.Failed("exit=${selected.exitCode}")
        }
        val text = decodeTailText(selected.stdout, selected.truncated)
        return CrashLogReadResult.Ok(
            parse(
                output = text,
                allowedPackages = allowedPackages,
                nowMillis = nowMillis,
                zoneId = zoneId,
            ),
        )
    }

    /** 解析 `logcat -b crash` 文本（兼容带年份与不带年份的 threadtime 格式）。 */
    fun parse(
        output: String,
        allowedPackages: Set<String> = buildAllowedPackages(),
        nowMillis: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): List<RecentCrashRecord> {
        val results = mutableListOf<RecentCrashRecord>()
        val activeJavaByPid = LinkedHashMap<Int, CrashBlockBuilder>()
        val activeNativeByPid = LinkedHashMap<Int, CrashBlockBuilder>()

        fun flush(builder: CrashBlockBuilder?) {
            if (builder == null) return
            builder.build(allowedPackages)?.let(results::add)
        }

        for (rawLine in output.lineSequence()) {
            val line = rawLine.trimEnd('\r')
            if (line.isBlank() || line.startsWith("--------- beginning of")) continue
            val parsed = parseLogcatLine(line, nowMillis, zoneId) ?: continue
            val tag = parsed.tag
            when {
                tag == "AndroidRuntime" -> {
                    if (parsed.message.startsWith("FATAL EXCEPTION:")) {
                        flush(activeJavaByPid.remove(parsed.logPid))
                        activeJavaByPid[parsed.logPid] = CrashBlockBuilder(
                            kind = RecentCrashRecord.Kind.JAVA,
                            timestampMillis = parsed.timestampMillis,
                            timestampText = parsed.timestampText,
                            fallbackPid = parsed.logPid,
                        ).also { it.add(line, parsed.message) }
                    } else {
                        val current = activeJavaByPid[parsed.logPid] ?: continue
                        current.add(line, parsed.message)
                    }
                }
                tag == "DEBUG" -> {
                    val isSeparator = parsed.message.startsWith("*** *** ***")
                    val nativePidMatch = NATIVE_PID_LINE.find(parsed.message)
                    when {
                        isSeparator -> {
                            flush(activeNativeByPid.remove(parsed.logPid))
                            activeNativeByPid[parsed.logPid] = CrashBlockBuilder(
                                kind = RecentCrashRecord.Kind.NATIVE,
                                timestampMillis = parsed.timestampMillis,
                                timestampText = parsed.timestampText,
                                fallbackPid = parsed.logPid,
                            ).also { it.add(line, parsed.message) }
                        }
                        nativePidMatch != null -> {
                            val existing = activeNativeByPid[parsed.logPid]
                            val builder = if (existing == null || existing.processName != null) {
                                flush(activeNativeByPid.remove(parsed.logPid))
                                CrashBlockBuilder(
                                    kind = RecentCrashRecord.Kind.NATIVE,
                                    timestampMillis = parsed.timestampMillis,
                                    timestampText = parsed.timestampText,
                                    fallbackPid = parsed.logPid,
                                ).also { activeNativeByPid[parsed.logPid] = it }
                            } else {
                                existing.apply { updateTimestamp(parsed.timestampMillis, parsed.timestampText) }
                            }
                            builder.add(line, parsed.message)
                        }
                        else -> {
                            val current = activeNativeByPid[parsed.logPid] ?: continue
                            current.add(line, parsed.message)
                        }
                    }
                }
            }
        }
        activeJavaByPid.values.forEach(::flush)
        activeNativeByPid.values.forEach(::flush)
        return results
    }

    /** 判定单条崩溃是否可归因到本模块或内置 Lyricon/Provider/DexKit 代码。 */
    internal fun isConfirmedModuleCrash(
        kind: RecentCrashRecord.Kind,
        processName: String,
        bodyLines: List<String>,
    ): Boolean {
        val pkg = processName.substringBefore(':')
        if (pkg == OfficialProviderCatalog.CORE_PACKAGE_NAME) return true
        return bodyLines.any { line ->
            JAVA_MODULE_MARKERS.any { it in line } ||
                HLE_CLASS_FRAME.containsMatchIn(line) ||
                (kind == RecentCrashRecord.Kind.NATIVE &&
                    (OfficialProviderCatalog.CORE_PACKAGE_NAME in line || "libdexkit.so" in line))
        }
    }

    internal data class SuspectExtraction(
        val fallbackPackage: String?,
        val candidates: List<String>,
    )

    /**
     * 对非本模块崩溃提取可疑第三方模块或 App 包名候选（纯静态解析，零 IO）。
     * 顺序：Native `/data/app/` 路径 > Java 堆栈外部第三方包名 > 被 Hook 音乐 App 自身类。
     */
    internal fun extractSuspect(
        kind: RecentCrashRecord.Kind,
        processName: String,
        bodyLines: List<String>,
    ): SuspectExtraction {
        val hostPkg = processName.substringBefore(':')
        if (kind == RecentCrashRecord.Kind.NATIVE) {
            for (line in bodyLines) {
                val match = NATIVE_DATA_APP_PACKAGE.find(line) ?: continue
                val pkg = match.groupValues[1]
                if (pkg == OfficialProviderCatalog.CORE_PACKAGE_NAME) continue
                return SuspectExtraction(pkg, listOf(pkg))
            }
        }

        val externalCandidates = LinkedHashSet<String>()
        var externalFallback: String? = null
        var hostSelfMatched = false

        fun considerPackagePath(pkgPath: String) {
            val segments = pkgPath.split('.').filter(String::isNotEmpty)
            if (segments.size < 2) return
            if (segments.all { it.length <= 2 }) return
            val fullPkg = segments.joinToString(".")
            if (hostPkg !in SYSTEM_HOST_PACKAGES &&
                hostPkg != OfficialProviderCatalog.CORE_PACKAGE_NAME &&
                (fullPkg == hostPkg || fullPkg.startsWith("$hostPkg."))
            ) {
                hostSelfMatched = true
                return
            }
            val probe = "$fullPkg."
            if (NON_SUSPECT_PREFIXES.any { probe.startsWith(it) }) return
            val prefixes = buildList {
                if (segments.size >= 4) add(segments.take(4).joinToString("."))
                if (segments.size >= 3) add(segments.take(3).joinToString("."))
                add(segments.take(2).joinToString("."))
            }
            if (externalFallback == null) {
                externalFallback = if (segments.size >= 3) {
                    segments.take(3).joinToString(".")
                } else {
                    segments.take(2).joinToString(".")
                }
            }
            externalCandidates.addAll(prefixes)
        }

        for (rawLine in bodyLines) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) continue
            val atMatch = JAVA_AT_FRAME.find(trimmed)
            if (atMatch != null) {
                val symbol = atMatch.groupValues[1]
                val isHostSelf = hostPkg !in SYSTEM_HOST_PACKAGES &&
                    hostPkg != OfficialProviderCatalog.CORE_PACKAGE_NAME &&
                    symbol.startsWith("$hostPkg.")
                if (isHostSelf) {
                    hostSelfMatched = true
                    continue
                }
                if (NON_SUSPECT_PREFIXES.any { symbol.startsWith(it) }) continue
                val parts = symbol.split('.')
                // at <package...>.<Class>.<method>
                if (parts.size >= 4) {
                    val pkgPath = parts.dropLast(2).joinToString(".")
                    considerPackagePath(pkgPath)
                }
                continue
            }
            for (match in JAVA_TYPE_TOKEN.findAll(trimmed)) {
                val pkgPath = match.groupValues[1]
                considerPackagePath(pkgPath)
            }
        }

        if (externalCandidates.isNotEmpty()) {
            return SuspectExtraction(
                fallbackPackage = externalFallback,
                candidates = externalCandidates.toList(),
            )
        }
        if (hostSelfMatched && hostPkg !in SYSTEM_HOST_PACKAGES && hostPkg != OfficialProviderCatalog.CORE_PACKAGE_NAME) {
            return SuspectExtraction(hostPkg, listOf(hostPkg))
        }
        return SuspectExtraction(null, emptyList())
    }

    /**
     * 按需将候选包名反查为已安装应用名（不扫描全量应用列表，仅查询存在候选的精确包名）。
     * 匹配不到时保留 `suspectPackage` 供界面回退显示包名前缀。
     */
    fun resolveSuspectLabels(
        records: List<RecentCrashRecord>,
        labelLookup: (String) -> String?,
    ): List<RecentCrashRecord> {
        val cache = HashMap<String, String?>()
        return records.map { record ->
            if (record.attribution != CrashAttribution.OTHER_MODULE_OR_APP || record.suspectCandidates.isEmpty()) {
                return@map record
            }
            var matchedPkg: String? = null
            var matchedLabel: String? = null
            for (candidate in record.suspectCandidates) {
                val label = cache.getOrPut(candidate) { labelLookup(candidate) }
                if (!label.isNullOrBlank()) {
                    matchedPkg = candidate
                    matchedLabel = label
                    break
                }
            }
            if (matchedPkg != null) {
                record.copy(suspectPackage = matchedPkg, suspectLabel = matchedLabel)
            } else {
                record
            }
        }
    }

    /** 将白名单崩溃记录格式化为导出段落，保留最新块并限制总字符数在 [maxChars] 内。 */
    fun formatForExport(
        records: List<RecentCrashRecord>,
        maxChars: Int = MAX_EXPORT_CHARS,
    ): String {
        if (records.isEmpty() || maxChars <= 0) return ""
        val newestFirst = records.sortedByDescending { it.timestampMillis ?: Long.MIN_VALUE }
        val selected = mutableListOf<String>()
        var used = 0
        var truncated = false
        for (record in newestFirst) {
            val pidText = record.pid?.toString() ?: "unknown"
            val suspectSuffix = record.suspectDisplayName?.let { ", suspect=$it" }.orEmpty()
            val header = "--- [${record.timestampText}] ${record.processName} " +
                "(pid=$pidText, type=${record.kind.name}, confirmedModule=${record.confirmedModule}, " +
                "attribution=${record.attribution.name}$suspectSuffix) ---"
            val block = "$header\n${record.rawBlock.trimEnd()}"
            val cost = block.length + if (selected.isEmpty()) 0 else 2
            if (used + cost <= maxChars) {
                selected += block
                used += cost
            } else if (selected.isEmpty()) {
                val allowed = (maxChars - TRUNCATED_HEADER.length).coerceAtLeast(0)
                selected += block.take(allowed)
                truncated = true
                break
            } else {
                truncated = true
                break
            }
        }
        return buildString {
            if (truncated) append(TRUNCATED_HEADER)
            selected.forEachIndexed { index, block ->
                if (index > 0) append("\n\n")
                append(block)
            }
        }
    }

    /** 读取字节流并仅保留末尾 [maxBytes] 字节，避免大缓冲 OOM 或阻塞。 */
    internal fun readTailBytes(input: InputStream, maxBytes: Int): Pair<ByteArray, Boolean> {
        require(maxBytes > 0) { "maxBytes must be positive" }
        val ring = ByteArray(maxBytes)
        var writePos = 0
        var totalRead = 0L
        val chunk = ByteArray(minOf(8192, maxBytes))
        while (true) {
            val read = input.read(chunk)
            if (read <= 0) break
            totalRead += read
            if (read >= maxBytes) {
                System.arraycopy(chunk, read - maxBytes, ring, 0, maxBytes)
                writePos = 0
            } else {
                val firstPart = minOf(read, maxBytes - writePos)
                System.arraycopy(chunk, 0, ring, writePos, firstPart)
                val remaining = read - firstPart
                if (remaining > 0) {
                    System.arraycopy(chunk, firstPart, ring, 0, remaining)
                }
                writePos = (writePos + read) % maxBytes
            }
        }
        val truncated = totalRead > maxBytes
        if (!truncated) {
            val result = ByteArray(totalRead.toInt())
            System.arraycopy(ring, 0, result, 0, result.size)
            return result to false
        }
        val out = ByteArrayOutputStream(maxBytes)
        out.write(ring, writePos, maxBytes - writePos)
        out.write(ring, 0, writePos)
        return out.toByteArray() to true
    }

    internal fun decodeTailText(bytes: ByteArray, truncated: Boolean): String {
        val text = bytes.toString(Charsets.UTF_8)
        if (!truncated) return text
        val firstNewline = text.indexOf('\n')
        return if (firstNewline >= 0) text.substring(firstNewline + 1) else text
    }

    private fun needsThreadtimeFallback(output: String): Boolean {
        var hasLogLines = false
        for (rawLine in output.lineSequence()) {
            val line = rawLine.trimEnd('\r')
            if (line.isBlank() || line.startsWith("--------- beginning of")) continue
            val match = LOGCAT_LINE.find(line) ?: continue
            hasLogLines = true
            if (match.groupValues[1].isNotEmpty()) return false
        }
        return hasLogLines
    }

    private data class ParsedLogcatLine(
        val timestampMillis: Long?,
        val timestampText: String,
        val logPid: Int,
        val tag: String,
        val message: String,
    )

    private fun parseLogcatLine(
        line: String,
        nowMillis: Long,
        zoneId: ZoneId,
    ): ParsedLogcatLine? {
        val match = LOGCAT_LINE.find(line) ?: return null
        val yearGroup = match.groupValues[1]
        val month = match.groupValues[2].toIntOrNull() ?: return null
        val day = match.groupValues[3].toIntOrNull() ?: return null
        val hour = match.groupValues[4].toIntOrNull() ?: return null
        val minute = match.groupValues[5].toIntOrNull() ?: return null
        val second = match.groupValues[6].toIntOrNull() ?: return null
        val millis = match.groupValues[7].toIntOrNull() ?: return null
        val logPid = match.groupValues[8].toIntOrNull() ?: return null
        val tag = match.groupValues[11].trim()
        val message = match.groupValues[12]

        val (tsMillis, tsText) = if (yearGroup.isNotEmpty()) {
            val year = yearGroup.toIntOrNull() ?: return null
            val dt = runCatching {
                LocalDateTime.of(year, month, day, hour, minute, second, millis * 1_000_000)
            }.getOrNull()
            val epoch = dt?.atZone(zoneId)?.toInstant()?.toEpochMilli()
            epoch to "%04d-%02d-%02d %02d:%02d:%02d.%03d".format(year, month, day, hour, minute, second, millis)
        } else {
            inferTimestampMillis(month, day, hour, minute, second, millis, nowMillis, zoneId)
        }

        return ParsedLogcatLine(
            timestampMillis = tsMillis,
            timestampText = tsText,
            logPid = logPid,
            tag = tag,
            message = message,
        )
    }

    /** 无年份的 threadtime 行按当前年份推断；跨年边界时若明显落在未来则回拨一年。 */
    private fun inferTimestampMillis(
        month: Int,
        day: Int,
        hour: Int,
        minute: Int,
        second: Int,
        millis: Int,
        nowMillis: Long,
        zoneId: ZoneId,
    ): Pair<Long?, String> {
        val currentYear = Instant.ofEpochMilli(nowMillis).atZone(zoneId).year
        val time = runCatching { LocalTime.of(hour, minute, second, millis * 1_000_000) }.getOrNull()
            ?: return null to "%02d-%02d %02d:%02d:%02d.%03d".format(month, day, hour, minute, second, millis)

        var candidateYear = currentYear
        var candidateDate = runCatching { LocalDate.of(candidateYear, month, day) }.getOrNull()
        if (candidateDate == null && month == 2 && day == 29) {
            for (offset in 1..4) {
                candidateDate = runCatching { LocalDate.of(currentYear - offset, month, day) }.getOrNull()
                if (candidateDate != null) {
                    candidateYear = currentYear - offset
                    break
                }
            }
        }
        val date = candidateDate
            ?: return null to "%02d-%02d %02d:%02d:%02d.%03d".format(month, day, hour, minute, second, millis)

        var epoch = LocalDateTime.of(date, time).atZone(zoneId).toInstant().toEpochMilli()
        if (epoch > nowMillis + FUTURE_ROLLBACK_TOLERANCE_MILLIS) {
            val prevDate = runCatching { LocalDate.of(candidateYear - 1, month, day) }.getOrNull()
            if (prevDate != null) {
                candidateYear -= 1
                epoch = LocalDateTime.of(prevDate, time).atZone(zoneId).toInstant().toEpochMilli()
            }
        }
        val text = "%04d-%02d-%02d %02d:%02d:%02d.%03d".format(candidateYear, month, day, hour, minute, second, millis)
        return epoch to text
    }

    private class CrashBlockBuilder(
        private val kind: RecentCrashRecord.Kind,
        private var timestampMillis: Long?,
        private var timestampText: String,
        private val fallbackPid: Int,
    ) {
        var processName: String? = null
            private set
        private var targetPid: Int? = null
        private var summary: String? = null
        private var abortMessage: String? = null
        private val rawLines = mutableListOf<String>()
        private val bodyLines = mutableListOf<String>()
        private val stackLines = mutableListOf<String>()
        private var seenProcessLine = false

        fun updateTimestamp(tsMillis: Long?, tsText: String) {
            timestampMillis = tsMillis
            timestampText = tsText
        }

        fun add(rawLine: String, message: String) {
            rawLines += rawLine
            val trimmed = message.trim()
            when (kind) {
                RecentCrashRecord.Kind.JAVA -> {
                    val processMatch = JAVA_PROCESS_LINE.find(trimmed)
                    if (processMatch != null) {
                        processName = processMatch.groupValues[1].trim()
                        targetPid = processMatch.groupValues[2].toIntOrNull()
                        seenProcessLine = true
                        return
                    }
                    if (!trimmed.startsWith("FATAL EXCEPTION:")) {
                        bodyLines += message
                        if (seenProcessLine && summary == null && trimmed.isNotEmpty()) {
                            summary = trimmed
                        }
                        if (isJavaStackLine(trimmed)) {
                            stackLines += trimmed
                        }
                    }
                }
                RecentCrashRecord.Kind.NATIVE -> {
                    val pidMatch = NATIVE_PID_LINE.find(trimmed)
                    if (pidMatch != null) {
                        targetPid = pidMatch.groupValues[1].toIntOrNull()
                        processName = pidMatch.groupValues[2].trim()
                        return
                    }
                    if (!trimmed.startsWith("*** *** ***")) {
                        bodyLines += message
                    }
                    when {
                        trimmed.startsWith("signal ") -> if (summary == null) summary = trimmed
                        trimmed.startsWith("Abort message:") -> {
                            if (abortMessage == null) abortMessage = trimmed
                            stackLines += trimmed
                        }
                        NATIVE_FRAME_LINE.containsMatchIn(trimmed) -> stackLines += trimmed
                    }
                }
            }
        }

        fun build(allowedPackages: Set<String>): RecentCrashRecord? {
            val process = processName?.takeIf(String::isNotEmpty) ?: return null
            val pkg = process.substringBefore(':')
            if (pkg !in allowedPackages) return null
            val finalSummary = when (kind) {
                RecentCrashRecord.Kind.JAVA -> summary ?: "Java crash"
                RecentCrashRecord.Kind.NATIVE -> listOfNotNull(summary, abortMessage).joinToString(" | ").ifBlank { "Native crash" }
            }
            val attribution = if (isConfirmedModuleCrash(kind, process, bodyLines)) {
                CrashAttribution.MODULE
            } else {
                CrashAttribution.OTHER_MODULE_OR_APP
            }
            val suspect = if (attribution == CrashAttribution.OTHER_MODULE_OR_APP) {
                extractSuspect(kind, process, bodyLines)
            } else {
                null
            }
            return RecentCrashRecord(
                kind = kind,
                processName = process,
                pid = targetPid ?: fallbackPid,
                timestampMillis = timestampMillis,
                timestampText = timestampText,
                summary = finalSummary,
                stackLines = stackLines,
                rawBlock = rawLines.joinToString("\n"),
                attribution = attribution,
                suspectPackage = suspect?.fallbackPackage,
                suspectCandidates = suspect?.candidates.orEmpty(),
            )
        }

        private fun isJavaStackLine(trimmed: String): Boolean =
            trimmed.startsWith("at ") ||
                trimmed.startsWith("Caused by:") ||
                trimmed.startsWith("Suppressed:") ||
                trimmed.startsWith("... ")
    }

    private fun runRootCommand(command: String, maxBytes: Int): CrashShellResult? = runCatching {
        val process = ProcessBuilder("su", "-c", command)
            .redirectErrorStream(true)
            .start()
        val outputRef = AtomicReference<Pair<ByteArray, Boolean>?>(null)
        val readerThread = ModuleThreads.newThread("hle-crash-logcat") {
            val tail = runCatching {
                process.inputStream.use { readTailBytes(it, maxBytes) }
            }.getOrNull()
            outputRef.set(tail)
        }.apply {
            start()
        }
        try {
            if (!process.waitFor(COMMAND_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                readerThread.join(500L)
                return null
            }
            readerThread.join(1_000L)
            val tail = outputRef.get() ?: return null
            CrashShellResult(
                exitCode = process.exitValue(),
                stdout = tail.first,
                truncated = tail.second,
            )
        } finally {
            process.destroy()
        }
    }.getOrNull()
}
