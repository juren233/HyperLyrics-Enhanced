/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.utils

import android.content.Context
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import android.os.Process
import com.juren233.hyperlyricsenhanced.common.coroutines.ModuleDispatchers
import com.juren233.hyperlyricsenhanced.root.utils.ShellUtils
import com.juren233.hyperlyricsenhanced.utils.loganalysis.ModuleLogLineParser
import com.juren233.hyperlyricsenhanced.utils.loganalysis.ModuleLogSourceStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import java.io.DataOutputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

enum class AmPlusPlusConflictSource {
    NONE,
    LSPOSED_CONFIG_DB,
    LSPOSED_MODULE_LOG,
}

enum class AmPlusPlusConflictStatus {
    UNKNOWN,
    DISABLED,
    ENABLED,
}

data class AmPlusPlusConflictState(
    val status: AmPlusPlusConflictStatus = AmPlusPlusConflictStatus.UNKNOWN,
    val matchedPackages: List<String> = emptyList(),
    val source: AmPlusPlusConflictSource = AmPlusPlusConflictSource.NONE,
    val evidenceLine: String? = null,
    val standalonePlayerDetected: Boolean = false,
) {
    val active: Boolean get() = status == AmPlusPlusConflictStatus.ENABLED
    val isKnown: Boolean get() = status != AmPlusPlusConflictStatus.UNKNOWN

    companion object {
        fun unknown(): AmPlusPlusConflictState =
            AmPlusPlusConflictState(status = AmPlusPlusConflictStatus.UNKNOWN)

        fun disabled(
            source: AmPlusPlusConflictSource = AmPlusPlusConflictSource.NONE,
        ): AmPlusPlusConflictState = AmPlusPlusConflictState(
            status = AmPlusPlusConflictStatus.DISABLED,
            source = source,
        )

        fun enabled(
            matchedPackages: List<String> = emptyList(),
            source: AmPlusPlusConflictSource = AmPlusPlusConflictSource.NONE,
            evidenceLine: String? = null,
            standalonePlayerDetected: Boolean = false,
        ): AmPlusPlusConflictState = AmPlusPlusConflictState(
            status = AmPlusPlusConflictStatus.ENABLED,
            matchedPackages = matchedPackages,
            source = source,
            evidenceLine = evidenceLine,
            standalonePlayerDetected = standalonePlayerDetected,
        )
    }
}

/** 单一来源：解析 LSPosed modules*.log 中 AM++ 作用于 Apple Music 的日志行。 */
data class AmPlusPlusLogRecord(
    val time: String,
    val uid: Int,
    val pid: Int,
    val process: String,
    val modulePackage: String,
    val message: String,
    val raw: String,
    val isStandalonePlayerActive: Boolean,
) {
    val userId: Int get() = if (uid >= 0) uid / AmPlusPlusLogParser.USER_ID_RANGE else 0
}

object AmPlusPlusLogParser {
    internal const val USER_ID_RANGE = 100_000
    internal const val AM_PLUS_PLUS_PACKAGE_PREFIX = "dev.amenhancer.module"
    val AM_PLUS_PLUS_PACKAGES: Set<String> = setOf(
        AM_PLUS_PLUS_PACKAGE_PREFIX,
        "$AM_PLUS_PLUS_PACKAGE_PREFIX.debug",
    )
    const val APPLE_MUSIC_PACKAGE = "com.apple.android.music"

    private const val STANDALONE_PLAYER_ACTIVE_MARKER = "standalone_player: ACTIVE"

    // AM++ 日志正文紧跟 `]` 后，没有 `[Tag]`，不能复用 ModuleLogLineParser 的 `[tag]` 要求。
    private val HEADER = Regex(
        """^\[\s*(\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3})\s+(\d+):\s*(\d+):\s*\d+\s+[VDIWEC]/\S*\s*]\s*""" +
            """\(([^)]*)\)\[([^\]\s,]+)([^\]]*)]\s?(.*)$""",
    )
    private val CHUNK_SUFFIX = Regex(""",(\d+),\d+$""")

    fun parse(line: String): AmPlusPlusLogRecord? {
        if (!line.startsWith("[")) return null
        // 先按同源包名前缀和宿主包名快筛，避免对数万行非 AM++ 日志跑复杂正则。
        if (!line.contains(AM_PLUS_PLUS_PACKAGE_PREFIX) || !line.contains(APPLE_MUSIC_PACKAGE)) {
            return null
        }
        val match = HEADER.find(line) ?: return null
        val bracketTail = match.groupValues[6]
        val chunk = CHUNK_SUFFIX.find(bracketTail)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        if (chunk > 0) return null
        val process = match.groupValues[4].trim()
        if (process.substringBefore(':') != APPLE_MUSIC_PACKAGE) return null
        val modulePackage = match.groupValues[5].trim()
        if (modulePackage !in AM_PLUS_PLUS_PACKAGES) return null
        val uid = match.groupValues[2].toIntOrNull() ?: return null
        val pid = match.groupValues[3].toIntOrNull() ?: return null
        val message = match.groupValues[7].trim()
        return AmPlusPlusLogRecord(
            time = match.groupValues[1],
            uid = uid,
            pid = pid,
            process = process,
            modulePackage = modulePackage,
            message = message,
            raw = line.trim(),
            isStandalonePlayerActive = message.contains(STANDALONE_PLAYER_ACTIVE_MARKER),
        )
    }
}

internal sealed interface InstalledPackageProbe {
    data class Resolved(val packages: List<String>) : InstalledPackageProbe
    data object Unknown : InstalledPackageProbe
}

object AmPlusPlusConflictDetector {
    private const val CONFIG_DB_PATH = "/data/adb/lspd/config/modules_config.db"
    private const val CONFIG_DB_WAL_PATH = "/data/adb/lspd/config/modules_config.db-wal"

    private const val DB_MISSING_MARKER = "__AM_CONFLICT_DB_MISSING__"
    private const val SNAPSHOT_OK_PREFIX = "__AM_CONFLICT_SNAPSHOT_OK__:"
    private const val SNAPSHOT_INCONSISTENT_MARKER = "__AM_CONFLICT_SNAPSHOT_INCONSISTENT__"

    private const val ROOT_COMMAND_TIMEOUT_MS = 8_000L
    private const val PID_COMMAND_TIMEOUT_MS = 5_000L

    internal fun probeInstalledPackages(context: Context): InstalledPackageProbe {
        when (probeSinglePackage(context, AmPlusPlusLogParser.APPLE_MUSIC_PACKAGE)) {
            PackagePresence.ABSENT -> return InstalledPackageProbe.Resolved(emptyList())
            PackagePresence.UNKNOWN -> return InstalledPackageProbe.Unknown
            PackagePresence.PRESENT -> Unit
        }
        val found = ArrayList<String>(AmPlusPlusLogParser.AM_PLUS_PLUS_PACKAGES.size)
        var anyUnknown = false
        for (pkg in AmPlusPlusLogParser.AM_PLUS_PLUS_PACKAGES) {
            when (probeSinglePackage(context, pkg)) {
                PackagePresence.PRESENT -> found += pkg
                PackagePresence.UNKNOWN -> anyUnknown = true
                PackagePresence.ABSENT -> Unit
            }
        }
        return when {
            found.isNotEmpty() -> InstalledPackageProbe.Resolved(found)
            anyUnknown -> InstalledPackageProbe.Unknown
            else -> InstalledPackageProbe.Resolved(emptyList())
        }
    }

    fun installedPackages(context: Context): List<String> = when (val probe = probeInstalledPackages(context)) {
        is InstalledPackageProbe.Resolved -> probe.packages
        InstalledPackageProbe.Unknown -> emptyList()
    }

    suspend fun detect(context: Context): AmPlusPlusConflictState = withContext(ModuleDispatchers.IO) {
        val installed = when (val probe = probeInstalledPackages(context)) {
            InstalledPackageProbe.Unknown -> return@withContext AmPlusPlusConflictState.unknown()
            is InstalledPackageProbe.Resolved -> {
                if (probe.packages.isEmpty()) return@withContext AmPlusPlusConflictState.disabled()
                probe.packages
            }
        }
        if (!ShellUtils.hasRootAccess()) return@withContext AmPlusPlusConflictState.unknown()

        val enabledInDb = queryEnabledInConfigDbAssumingRoot(context, installed)
        if (enabledInDb != null) {
            return@withContext if (enabledInDb.isNotEmpty()) {
                AmPlusPlusConflictState.enabled(
                    matchedPackages = enabledInDb,
                    source = AmPlusPlusConflictSource.LSPOSED_CONFIG_DB,
                )
            } else {
                // DB 为权威来源：空列表表示已停用或未勾选 Apple Music，不回退日志避免误报。
                AmPlusPlusConflictState.disabled(source = AmPlusPlusConflictSource.LSPOSED_CONFIG_DB)
            }
        }

        detectFromModuleLogs(installed)
    }

    internal suspend fun queryEnabledInConfigDb(
        context: Context,
        candidatePackages: Collection<String>,
    ): List<String>? = withContext(ModuleDispatchers.IO) {
        val normalized = normalizeCandidates(candidatePackages)
        if (normalized.isEmpty()) return@withContext emptyList()
        if (!ShellUtils.hasRootAccess()) return@withContext null
        queryEnabledInConfigDbAssumingRoot(context, normalized)
    }

    private suspend fun queryEnabledInConfigDbAssumingRoot(
        context: Context,
        candidatePackages: Collection<String>,
    ): List<String>? {
        val normalized = normalizeCandidates(candidatePackages)
        if (normalized.isEmpty()) return emptyList()

        val probeDir = File(context.cacheDir, "am_conflict_probe/${UUID.randomUUID()}")
        return try {
            if (!probeDir.mkdirs() && !probeDir.isDirectory) return null
            val dbFile = File(probeDir, "modules_config.db")
            val walFile = File(probeDir, "modules_config.db-wal")
            // 由应用自身预建目标文件，root 仅做内容重定向覆盖，保留应用 UID 与 SELinux 标签，避免 base64 多份拷贝。
            if (!dbFile.createNewFile() || !walFile.createNewFile()) return null

            val dbDstPath = dbFile.absolutePath
            val walDstPath = walFile.absolutePath
            if ('\n' in dbDstPath || '\r' in dbDstPath || '\n' in walDstPath || '\r' in walDstPath) {
                return null
            }

            val script = buildSnapshotCopyScript(
                dbSrc = CONFIG_DB_PATH,
                walSrc = CONFIG_DB_WAL_PATH,
                dbDst = dbDstPath,
                walDst = walDstPath,
            )
            val lines = runRootScriptLinesWithTimeout(script, ROOT_COMMAND_TIMEOUT_MS) ?: return null
            if (lines.any { it.trim() == DB_MISSING_MARKER || it.trim() == SNAPSHOT_INCONSISTENT_MARKER }) {
                return null
            }
            val okLine = lines.lastOrNull { it.trim().startsWith(SNAPSHOT_OK_PREFIX) }?.trim()
                ?: return null
            val hasWal = okLine.removePrefix(SNAPSHOT_OK_PREFIX) == "1"
            if (!hasWal) {
                walFile.delete()
            }
            queryEnabledInDatabase(
                dbFile = dbFile,
                candidatePackages = normalized,
                targetPackage = AmPlusPlusLogParser.APPLE_MUSIC_PACKAGE,
                userId = currentUserId(),
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        } finally {
            runCatching { probeDir.deleteRecursively() }
        }
    }

    internal fun buildSnapshotCopyScript(
        dbSrc: String,
        walSrc: String,
        dbDst: String,
        walDst: String,
    ): String {
        val qDbSrc = singleQuote(dbSrc)
        val qWalSrc = singleQuote(walSrc)
        val qDbDst = singleQuote(dbDst)
        val qWalDst = singleQuote(walDst)
        return buildString {
            appendLine("SRC=$qDbSrc")
            appendLine("WAL=$qWalSrc")
            appendLine("DB_DST=$qDbDst")
            appendLine("WAL_DST=$qWalDst")
            appendLine("if [ ! -f \"\$SRC\" ]; then")
            appendLine("  echo '$DB_MISSING_MARKER'")
            appendLine("  exit 0")
            appendLine("fi")
            appendLine("fp() {")
            appendLine("  if [ -f \"\$1\" ]; then")
            appendLine("    stat -c '%s:%Y' \"\$1\" 2>/dev/null || wc -c < \"\$1\" 2>/dev/null || echo 'err'")
            appendLine("  else")
            appendLine("    echo 'absent'")
            appendLine("  fi")
            appendLine("}")
            // 拷贝前后核对 DB 与 WAL 体积/时间戳，避免恰逢 checkpoint 或截断产生错配快照。
            appendLine("for attempt in 1 2; do")
            appendLine("  b_db=\$(fp \"\$SRC\")")
            appendLine("  b_wal=\$(fp \"\$WAL\")")
            appendLine("  cat \"\$SRC\" > \"\$DB_DST\" 2>/dev/null || exit 1")
            appendLine("  if [ -f \"\$WAL\" ]; then")
            appendLine("    cat \"\$WAL\" > \"\$WAL_DST\" 2>/dev/null || exit 1")
            appendLine("    has_wal=1")
            appendLine("  else")
            appendLine("    has_wal=0")
            appendLine("  fi")
            appendLine("  a_db=\$(fp \"\$SRC\")")
            appendLine("  a_wal=\$(fp \"\$WAL\")")
            appendLine("  if [ \"\$b_db\" = \"\$a_db\" ] && [ \"\$b_wal\" = \"\$a_wal\" ] && [ \"\$b_db\" != 'err' ]; then")
            appendLine("    echo '${SNAPSHOT_OK_PREFIX}'\"\$has_wal\"")
            appendLine("    exit 0")
            appendLine("  fi")
            appendLine("done")
            appendLine("echo '$SNAPSHOT_INCONSISTENT_MARKER'")
            appendLine("exit 0")
        }
    }

    internal fun queryEnabledInDatabase(
        dbFile: File,
        candidatePackages: Collection<String>,
        targetPackage: String = AmPlusPlusLogParser.APPLE_MUSIC_PACKAGE,
        userId: Int = currentUserId(),
    ): List<String>? {
        val normalized = normalizeCandidates(candidatePackages)
        if (normalized.isEmpty()) return emptyList()
        if (!dbFile.isFile) return null

        return try {
            // 临时副本以 OPEN_READWRITE 打开，允许 SQLite 自动 replay 同目录下的 -wal。
            SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
                val hasModulesTable = tableExists(db, "modules")
                val hasModulesStateTable = tableExists(db, "modules_state")
                if (!hasModulesTable && !hasModulesStateTable) return null

                val hasScopeTable = tableExists(db, "scope")
                val hasAutoIncludeTable = tableExists(db, "auto_include")
                if (!hasScopeTable && !hasAutoIncludeTable) return null

                val moduleColumns = if (hasModulesTable) tableColumns(db, "modules") else emptySet()
                val stateColumns = if (hasModulesStateTable) tableColumns(db, "modules_state") else emptySet()
                val scopeColumns = if (hasScopeTable) tableColumns(db, "scope") else emptySet()
                val autoIncludeColumns = if (hasAutoIncludeTable) tableColumns(db, "auto_include") else emptySet()

                val scopeByPkg = "module_pkg_name" in scopeColumns && "app_pkg_name" in scopeColumns
                val scopeByMid = !scopeByPkg && "mid" in scopeColumns && "app_pkg_name" in scopeColumns
                if (hasScopeTable && !scopeByPkg && !scopeByMid) return null

                val autoIncludeByPkg = "module_pkg_name" in autoIncludeColumns
                val autoIncludeByMid = !autoIncludeByPkg && "mid" in autoIncludeColumns
                // 存在 auto_include 表但结构不可识别时不当作权威空列表，交由上层判未知/回退。
                if (hasAutoIncludeTable && !autoIncludeByPkg && !autoIncludeByMid) return null

                val enabledModules = queryEnabledModules(
                    db = db,
                    candidates = normalized,
                    hasModulesTable = hasModulesTable,
                    moduleColumns = moduleColumns,
                    hasModulesStateTable = hasModulesStateTable,
                    stateColumns = stateColumns,
                    userId = userId,
                ) ?: return null

                if (enabledModules.isEmpty()) return emptyList()

                val scopeHasUserId = "user_id" in scopeColumns
                val autoIncludeHasUserId = "user_id" in autoIncludeColumns
                val autoIncludeHasAppPkg = "app_pkg_name" in autoIncludeColumns

                val matched = LinkedHashSet<String>()
                for (row in enabledModules) {
                    val inScope = when {
                        scopeByPkg -> matchesScopeByPackage(
                            db = db,
                            modulePackage = row.packageName,
                            targetPackage = targetPackage,
                            userId = userId,
                            scopeHasUserId = scopeHasUserId,
                        )
                        scopeByMid -> {
                            val mid = row.mid ?: return null
                            matchesScopeByMid(
                                db = db,
                                mid = mid,
                                targetPackage = targetPackage,
                                userId = userId,
                                scopeHasUserId = scopeHasUserId,
                            )
                        }
                        else -> false
                    }
                    val inAutoInclude = when {
                        autoIncludeByPkg -> matchesAutoIncludeByPackage(
                            db = db,
                            modulePackage = row.packageName,
                            targetPackage = targetPackage,
                            userId = userId,
                            autoIncludeHasUserId = autoIncludeHasUserId,
                            autoIncludeHasAppPkg = autoIncludeHasAppPkg,
                        )
                        autoIncludeByMid -> {
                            val mid = row.mid ?: return null
                            matchesAutoIncludeByMid(
                                db = db,
                                mid = mid,
                                targetPackage = targetPackage,
                                userId = userId,
                                autoIncludeHasUserId = autoIncludeHasUserId,
                                autoIncludeHasAppPkg = autoIncludeHasAppPkg,
                            )
                        }
                        else -> row.autoInclude == 1
                    }
                    if (inScope || inAutoInclude) {
                        matched += row.packageName
                    }
                }
                matched.toList()
            }
        } catch (_: Exception) {
            null
        }
    }

    private data class EnabledModuleRow(
        val mid: Long?,
        val packageName: String,
        val autoInclude: Int,
    )

    private fun queryEnabledModules(
        db: SQLiteDatabase,
        candidates: List<String>,
        hasModulesTable: Boolean,
        moduleColumns: Set<String>,
        hasModulesStateTable: Boolean,
        stateColumns: Set<String>,
        userId: Int,
    ): List<EnabledModuleRow>? {
        val placeholders = candidates.joinToString(",") { "?" }
        val args = ArrayList<String>(candidates.size + 1).apply { addAll(candidates) }
        val useModulesState =
            hasModulesStateTable && "module_pkg_name" in stateColumns && "enabled" in stateColumns
        val useModulesEnabled =
            hasModulesTable && "module_pkg_name" in moduleColumns && "enabled" in moduleColumns
        val sql = when {
            useModulesState -> {
                val userFilter = if ("user_id" in stateColumns) {
                    args += userId.toString()
                    " AND s.user_id = ?"
                } else {
                    ""
                }
                val needsModulesJoin = hasModulesTable &&
                    "module_pkg_name" in moduleColumns &&
                    ("mid" in moduleColumns || ("auto_include" in moduleColumns && "auto_include" !in stateColumns))
                if (needsModulesJoin) {
                    val midCol = if ("mid" in moduleColumns) "m.mid" else "NULL"
                    val autoCol = when {
                        "auto_include" in stateColumns -> "s.auto_include"
                        "auto_include" in moduleColumns -> "m.auto_include"
                        else -> "0"
                    }
                    "SELECT $midCol, s.module_pkg_name, $autoCol FROM modules_state s " +
                        "LEFT JOIN modules m ON m.module_pkg_name = s.module_pkg_name " +
                        "WHERE s.module_pkg_name IN ($placeholders) AND s.enabled != 0$userFilter"
                } else {
                    val autoCol = if ("auto_include" in stateColumns) "s.auto_include" else "0"
                    "SELECT NULL, s.module_pkg_name, $autoCol FROM modules_state s " +
                        "WHERE s.module_pkg_name IN ($placeholders) AND s.enabled != 0$userFilter"
                }
            }
            useModulesEnabled -> {
                val midCol = if ("mid" in moduleColumns) "mid" else "NULL"
                val autoCol = if ("auto_include" in moduleColumns) "auto_include" else "0"
                "SELECT $midCol, module_pkg_name, $autoCol FROM modules " +
                    "WHERE module_pkg_name IN ($placeholders) AND enabled != 0"
            }
            else -> return null
        }

        val rows = ArrayList<EnabledModuleRow>()
        db.rawQuery(sql, args.toTypedArray()).use { cursor ->
            while (cursor.moveToNext()) {
                val mid = if (cursor.isNull(0)) null else cursor.getLong(0)
                val pkg = cursor.getString(1) ?: continue
                val autoInclude = if (cursor.isNull(2)) 0 else cursor.getInt(2)
                rows += EnabledModuleRow(mid, pkg, autoInclude)
            }
        }
        return rows
    }

    private fun matchesScopeByPackage(
        db: SQLiteDatabase,
        modulePackage: String,
        targetPackage: String,
        userId: Int,
        scopeHasUserId: Boolean,
    ): Boolean {
        val sql = if (scopeHasUserId) {
            "SELECT 1 FROM scope WHERE module_pkg_name = ? AND app_pkg_name = ? AND user_id = ? LIMIT 1"
        } else {
            "SELECT 1 FROM scope WHERE module_pkg_name = ? AND app_pkg_name = ? LIMIT 1"
        }
        val args = if (scopeHasUserId) {
            arrayOf(modulePackage, targetPackage, userId.toString())
        } else {
            arrayOf(modulePackage, targetPackage)
        }
        return db.rawQuery(sql, args).use { cursor -> cursor.moveToFirst() }
    }

    private fun matchesScopeByMid(
        db: SQLiteDatabase,
        mid: Long,
        targetPackage: String,
        userId: Int,
        scopeHasUserId: Boolean,
    ): Boolean {
        val sql = if (scopeHasUserId) {
            "SELECT 1 FROM scope WHERE mid = ? AND app_pkg_name = ? AND user_id = ? LIMIT 1"
        } else {
            "SELECT 1 FROM scope WHERE mid = ? AND app_pkg_name = ? LIMIT 1"
        }
        val args = if (scopeHasUserId) {
            arrayOf(mid.toString(), targetPackage, userId.toString())
        } else {
            arrayOf(mid.toString(), targetPackage)
        }
        return db.rawQuery(sql, args).use { cursor -> cursor.moveToFirst() }
    }

    private fun matchesAutoIncludeByPackage(
        db: SQLiteDatabase,
        modulePackage: String,
        targetPackage: String,
        userId: Int,
        autoIncludeHasUserId: Boolean,
        autoIncludeHasAppPkg: Boolean,
    ): Boolean {
        val conditions = ArrayList<String>(3).apply { add("module_pkg_name = ?") }
        val args = ArrayList<String>(3).apply { add(modulePackage) }
        if (autoIncludeHasAppPkg) {
            conditions += "app_pkg_name = ?"
            args += targetPackage
        }
        if (autoIncludeHasUserId) {
            conditions += "user_id = ?"
            args += userId.toString()
        }
        val sql = "SELECT 1 FROM auto_include WHERE ${conditions.joinToString(" AND ")} LIMIT 1"
        return db.rawQuery(sql, args.toTypedArray()).use { cursor -> cursor.moveToFirst() }
    }

    private fun matchesAutoIncludeByMid(
        db: SQLiteDatabase,
        mid: Long,
        targetPackage: String,
        userId: Int,
        autoIncludeHasUserId: Boolean,
        autoIncludeHasAppPkg: Boolean,
    ): Boolean {
        val conditions = ArrayList<String>(3).apply { add("mid = ?") }
        val args = ArrayList<String>(3).apply { add(mid.toString()) }
        if (autoIncludeHasAppPkg) {
            conditions += "app_pkg_name = ?"
            args += targetPackage
        }
        if (autoIncludeHasUserId) {
            conditions += "user_id = ?"
            args += userId.toString()
        }
        val sql = "SELECT 1 FROM auto_include WHERE ${conditions.joinToString(" AND ")} LIMIT 1"
        return db.rawQuery(sql, args.toTypedArray()).use { cursor -> cursor.moveToFirst() }
    }

    private fun tableExists(db: SQLiteDatabase, tableName: String): Boolean {
        return db.rawQuery(
            "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ? LIMIT 1",
            arrayOf(tableName),
        ).use { cursor -> cursor.moveToFirst() }
    }

    private fun tableColumns(db: SQLiteDatabase, tableName: String): Set<String> {
        val columns = HashSet<String>()
        db.rawQuery("PRAGMA table_info($tableName)", null).use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(1)
                if (!name.isNullOrBlank()) columns += name
            }
        }
        return columns
    }

    private suspend fun detectFromModuleLogs(installed: List<String>): AmPlusPlusConflictState {
        val installedSet = installed.toSet()
        val userId = currentUserId()
        val livePids = readLiveAppleMusicPids(userId)

        val recordsByPid = HashMap<Int, PidAmRecords>()
        val ownAppleMusicPids = HashSet<Int>()
        val latestActivityByPid = HashMap<Int, String>()

        val status = LogManager.streamModuleLogLines { line ->
            val amRecord = AmPlusPlusLogParser.parse(line)
            if (amRecord != null) {
                if (amRecord.userId != userId) return@streamModuleLogLines
                keepLatestTime(latestActivityByPid, amRecord.pid, amRecord.time)
                if (amRecord.modulePackage in installedSet) {
                    val bucket = recordsByPid.getOrPut(amRecord.pid) { PidAmRecords() }
                    bucket.accept(amRecord)
                }
                return@streamModuleLogLines
            }
            val ownRecord = ModuleLogLineParser.parse(line)
            if (ownRecord != null &&
                ownRecord.packageName == AmPlusPlusLogParser.APPLE_MUSIC_PACKAGE &&
                ownRecord.uid / AmPlusPlusLogParser.USER_ID_RANGE == userId
            ) {
                ownAppleMusicPids += ownRecord.pid
                keepLatestTime(latestActivityByPid, ownRecord.pid, ownRecord.time)
            }
        }
        if (status !is ModuleLogSourceStatus.Ok) {
            return AmPlusPlusConflictState.unknown()
        }

        val targetPids: Set<Int> = if (livePids.isNotEmpty()) {
            livePids
        } else {
            val latestPid = latestActivityByPid.maxByOrNull { it.value }?.key
            if (latestPid != null) setOf(latestPid) else emptySet()
        }
        if (targetPids.isEmpty()) return AmPlusPlusConflictState.unknown()

        val matchedBuckets = targetPids.mapNotNull { recordsByPid[it] }
        if (matchedBuckets.isEmpty()) {
            // 仅当当前存活的 Apple Music 进程在日志尾段中有本模块记录且无 AM++ 记录时，才视为可确认停用；否则判未知。
            return if (livePids.isNotEmpty() && livePids.any { it in ownAppleMusicPids }) {
                AmPlusPlusConflictState.disabled(source = AmPlusPlusConflictSource.LSPOSED_MODULE_LOG)
            } else {
                AmPlusPlusConflictState.unknown()
            }
        }

        val matchedPackages = matchedBuckets
            .flatMap { it.packages }
            .distinct()
            .sorted()
        val latestStandalone = matchedBuckets
            .mapNotNull { it.latestStandalone }
            .maxByOrNull { it.time }
        val latestRecord = matchedBuckets
            .mapNotNull { it.latest }
            .maxByOrNull { it.time }
        val evidence = latestStandalone?.raw ?: latestRecord?.raw

        return AmPlusPlusConflictState.enabled(
            matchedPackages = matchedPackages,
            source = AmPlusPlusConflictSource.LSPOSED_MODULE_LOG,
            evidenceLine = evidence,
            standalonePlayerDetected = latestStandalone != null,
        )
    }

    private class PidAmRecords {
        val packages = LinkedHashSet<String>()
        var latest: AmPlusPlusLogRecord? = null
        var latestStandalone: AmPlusPlusLogRecord? = null

        fun accept(record: AmPlusPlusLogRecord) {
            packages += record.modulePackage
            if (latest == null || latest!!.time <= record.time) {
                latest = record
            }
            if (record.isStandalonePlayerActive &&
                (latestStandalone == null || latestStandalone!!.time <= record.time)
            ) {
                latestStandalone = record
            }
        }
    }

    private fun keepLatestTime(map: MutableMap<Int, String>, pid: Int, time: String) {
        val previous = map[pid]
        if (previous == null || previous <= time) {
            map[pid] = time
        }
    }

    private suspend fun readLiveAppleMusicPids(userId: Int): Set<Int> {
        // 统一覆盖主进程与子进程，并按当前 Android 用户过滤，避免多用户串 PID。
        val lines = runRootScriptLinesWithTimeout(
            "ps -A -o UID,PID,NAME 2>/dev/null || true",
            PID_COMMAND_TIMEOUT_MS,
        )
        if (!lines.isNullOrEmpty()) {
            val matched = parseLiveAppleMusicPidsFromPs(lines, userId)
            if (matched.isNotEmpty()) return matched
        }
        val pidofLines = runRootScriptLinesWithTimeout(
            "pidof '${AmPlusPlusLogParser.APPLE_MUSIC_PACKAGE}' 2>/dev/null || true",
            PID_COMMAND_TIMEOUT_MS,
        ) ?: return emptySet()
        val pids = HashSet<Int>()
        for (line in pidofLines) {
            for (token in line.trim().split(Regex("\\s+"))) {
                val pid = token.toIntOrNull()
                if (pid != null && pid > 0) pids += pid
            }
        }
        return pids
    }

    internal fun parseLiveAppleMusicPidsFromPs(lines: List<String>, userId: Int): Set<Int> {
        val pids = HashSet<Int>()
        val target = AmPlusPlusLogParser.APPLE_MUSIC_PACKAGE
        val prefix = "$target:"
        for (raw in lines) {
            val parts = raw.trim().split(Regex("\\s+"))
            if (parts.size < 3) continue
            val uid = parts[0].toIntOrNull() ?: continue
            val pid = parts[1].toIntOrNull() ?: continue
            val name = parts[2]
            if (pid <= 0 || uid / AmPlusPlusLogParser.USER_ID_RANGE != userId) continue
            if (name == target || name.startsWith(prefix)) {
                pids += pid
            }
        }
        return pids
    }

    private suspend fun runRootScriptLinesWithTimeout(
        script: String,
        timeoutMs: Long,
    ): List<String>? = withContext(ModuleDispatchers.IO) {
        var process: java.lang.Process? = null
        var readerThread: Thread? = null
        try {
            process = ProcessBuilder("su", "-c", "sh")
                .redirectErrorStream(false)
                .start()
            val proc = process
            // 排空 stderr，防止缓冲区写满造成子进程阻塞。
            val stderrDrain = Thread {
                runCatching { proc.errorStream.use { it.readBytes() } }
            }.apply {
                isDaemon = true
                start()
            }
            val lines = ArrayList<String>()
            readerThread = Thread {
                runCatching {
                    proc.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                        reader.forEachLine { lines += it }
                    }
                }
            }.apply {
                isDaemon = true
                start()
            }
            DataOutputStream(proc.outputStream).use { os ->
                os.write(script.toByteArray(Charsets.UTF_8))
                os.writeBytes("\nexit\n")
                os.flush()
            }
            val finished = proc.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            if (!finished) {
                proc.destroyForcibly()
                return@withContext null
            }
            readerThread.join(1_000L)
            stderrDrain.join(500L)
            if (proc.exitValue() == 0) lines else null
        } catch (ce: CancellationException) {
            process?.destroyForcibly()
            throw ce
        } catch (_: Exception) {
            null
        } finally {
            process?.destroyForcibly()
            readerThread?.interrupt()
        }
    }

    private enum class PackagePresence { PRESENT, ABSENT, UNKNOWN }

    private fun probeSinglePackage(context: Context, packageName: String): PackagePresence {
        return try {
            context.packageManager.getPackageInfo(
                packageName,
                PackageManager.PackageInfoFlags.of(0L),
            )
            PackagePresence.PRESENT
        } catch (_: PackageManager.NameNotFoundException) {
            PackagePresence.ABSENT
        } catch (_: Exception) {
            PackagePresence.UNKNOWN
        }
    }

    private fun singleQuote(value: String): String = "'${value.replace("'", "'\"'\"'")}'"

    private fun normalizeCandidates(candidatePackages: Collection<String>): List<String> =
        candidatePackages.map(String::trim).filter(String::isNotEmpty).distinct()

    internal fun currentUserId(): Int = Process.myUid() / AmPlusPlusLogParser.USER_ID_RANGE
}
