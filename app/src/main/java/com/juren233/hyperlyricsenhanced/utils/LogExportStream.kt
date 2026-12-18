package com.juren233.hyperlyricsenhanced.utils

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.Writer
import java.util.regex.Pattern

internal const val LOG_EXPORT_LEVEL_DEBUG = "DEBUG"

internal data class XposedExportStats(
    val totalLines: Int,
    val totalBlocks: Int,
    val unparsedLeadingLines: Int,
    val excludedVerboseBlocks: Int,
    val excludedLevelBlocks: Int,
    val unmatchedModuleBlocks: Int,
    val matchedBlocks: Int,
)

internal data class XposedExportResult(
    val exportedEntries: Int,
    val stats: XposedExportStats,
)

internal object LogExportStream {
    private const val MAX_PREFIX_MEMORY_CHARS = 128 * 1024
    private const val MODULE_IDENTIFIER = "hyperlyricsenhanced"
    private val DEBUG_EXPORT_LEVELS = setOf("D", "I", "W", "E", "C")
    private val appHeaderRegex = Regex(
        """^(\d{2}-\d{2} \d{2}:\d{2}:\d{2}\.\d{3}) ([DIWEC])/(\S+): (.*)$"""
    )
    private val xposedTimeRegex = Pattern.compile(
        "^(?:\\[\\s*)?(\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3})"
    )
    private val xposedLevelRegex = Pattern.compile("\\s+([VDIWEC])/")

    fun copyAppLogs(reader: BufferedReader, selectedLevel: String, writer: Writer): Int {
        var includeCurrentEntry = false
        var exportedEntries = 0
        reader.lineSequence().forEach { line ->
            val match = appHeaderRegex.find(line)
            if (match != null) {
                val level = match.groupValues[2]
                includeCurrentEntry = includesLevel(selectedLevel, level)
                if (includeCurrentEntry) exportedEntries++
            }
            if (includeCurrentEntry) writer.appendLine(line)
        }
        return exportedEntries
    }

    fun copyXposedLogs(
        reader: BufferedReader,
        selectedLevel: String,
        cacheDir: File,
        writer: Writer
    ): Int = copyXposedLogsWithStats(reader, selectedLevel, cacheDir, writer).exportedEntries

    fun copyXposedLogsWithStats(
        reader: BufferedReader,
        selectedLevel: String,
        cacheDir: File,
        writer: Writer,
    ): XposedExportResult {
        var pendingBlock: PendingBlock? = null
        var blockStarted = false
        var blockEligible = false
        var writingMatchedBlock = false
        var exportedEntries = 0
        var totalLines = 0
        var totalBlocks = 0
        var unparsedLeadingLines = 0
        var excludedVerboseBlocks = 0
        var excludedLevelBlocks = 0
        var unmatchedModuleBlocks = 0

        fun finishBlock() {
            if (writingMatchedBlock) {
                writer.appendLine()
                exportedEntries++
            } else if (blockEligible) {
                unmatchedModuleBlocks++
            }
            pendingBlock?.discard()
            pendingBlock = null
            blockStarted = false
            blockEligible = false
            writingMatchedBlock = false
        }

        fun startBlock(firstLine: String) {
            blockStarted = true
            totalBlocks++
            val levelMatcher = xposedLevelRegex.matcher(firstLine)
            val level = if (levelMatcher.find()) levelMatcher.group(1) ?: "I" else "I"
            when {
                level == "V" -> {
                    blockEligible = false
                    excludedVerboseBlocks++
                }
                !includesLevel(selectedLevel, level) -> {
                    blockEligible = false
                    excludedLevelBlocks++
                }
                else -> {
                    blockEligible = true
                    pendingBlock = PendingBlock(cacheDir)
                }
            }
        }

        fun consumeLine(line: String) {
            if (!blockEligible) return
            if (writingMatchedBlock) {
                writer.appendLine(line)
                return
            }
            val pending = requireNotNull(pendingBlock)
            pending.appendLine(line)
            if (line.contains(MODULE_IDENTIFIER, ignoreCase = true)) {
                pending.writeTo(writer)
                pendingBlock = null
                writingMatchedBlock = true
            }
        }

        try {
            reader.lineSequence().forEach { line ->
                totalLines++
                val isHeader = xposedTimeRegex.matcher(line).find()
                if (isHeader && blockStarted) finishBlock()
                if (!blockStarted) {
                    if (!isHeader) unparsedLeadingLines++
                    startBlock(line)
                }
                consumeLine(line)
            }
            if (blockStarted) finishBlock()
        } finally {
            pendingBlock?.discard()
        }
        return XposedExportResult(
            exportedEntries = exportedEntries,
            stats = XposedExportStats(
                totalLines = totalLines,
                totalBlocks = totalBlocks,
                unparsedLeadingLines = unparsedLeadingLines,
                excludedVerboseBlocks = excludedVerboseBlocks,
                excludedLevelBlocks = excludedLevelBlocks,
                unmatchedModuleBlocks = unmatchedModuleBlocks,
                matchedBlocks = exportedEntries,
            ),
        )
    }

    fun formatZeroMatchStats(stats: XposedExportStats, filesScanned: Int? = null): String = buildString {
        append("[ModuleLogFilterStats] ")
        filesScanned?.let { append("filesScanned=").append(it).append(", ") }
        append("totalLines=").append(stats.totalLines)
        append(", totalBlocks=").append(stats.totalBlocks)
        append(", unparsedLeadingLines=").append(stats.unparsedLeadingLines)
        append(", excludedVerbose=").append(stats.excludedVerboseBlocks)
        append(", excludedLevel=").append(stats.excludedLevelBlocks)
        append(", unmatchedModule=").append(stats.unmatchedModuleBlocks)
        append(", matched=").append(stats.matchedBlocks)
    }

    private fun includesLevel(selectedLevel: String, entryLevel: String): Boolean =
        when (selectedLevel) {
            "ALL" -> true
            LOG_EXPORT_LEVEL_DEBUG -> entryLevel in DEBUG_EXPORT_LEVELS
            else -> selectedLevel == entryLevel
        }

    private class PendingBlock(cacheDir: File) {
        private val memory = StringBuilder()
        private val cacheDir = cacheDir
        private var spillFile: File? = null
        private var spillWriter: BufferedWriter? = null

        fun appendLine(line: String) {
            if (spillWriter == null && memory.length + line.length + 1 <= MAX_PREFIX_MEMORY_CHARS) {
                memory.appendLine(line)
                return
            }
            ensureSpillWriter().appendLine(line)
        }

        fun writeTo(destination: Writer) {
            try {
                spillWriter?.close()
                spillWriter = null
                val file = spillFile
                if (file != null) {
                    file.bufferedReader(Charsets.UTF_8).use { it.copyTo(destination) }
                } else {
                    destination.append(memory)
                }
            } finally {
                memory.clear()
                spillFile?.delete()
                spillFile = null
            }
        }

        fun discard() {
            runCatching { spillWriter?.close() }
            spillWriter = null
            memory.clear()
            spillFile?.delete()
            spillFile = null
        }

        private fun ensureSpillWriter(): BufferedWriter {
            spillWriter?.let { return it }
            val file = File.createTempFile("hyperlyrics-log-export-", ".tmp", cacheDir)
            spillFile = file
            val writer = file.outputStream().bufferedWriter(Charsets.UTF_8)
            try {
                writer.append(memory)
                memory.clear()
                spillWriter = writer
                return writer
            } catch (e: Exception) {
                runCatching { writer.close() }
                file.delete()
                spillFile = null
                throw e
            }
        }
    }
}
