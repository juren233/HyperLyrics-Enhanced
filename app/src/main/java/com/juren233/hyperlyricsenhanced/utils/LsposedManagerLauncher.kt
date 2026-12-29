/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.utils

import android.content.Context
import android.content.Intent
import com.juren233.hyperlyricsenhanced.common.coroutines.ModuleDispatchers
import com.juren233.hyperlyricsenhanced.root.RootApplication
import com.juren233.hyperlyricsenhanced.root.utils.ShellUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** 可靠跳转至 LSPosed / Vector 管理器（独立 App 优先，寄生管理器走 Root 兜底）。 */
object LsposedManagerLauncher {
    internal const val LSPOSED_MANAGER_PACKAGE = "org.lsposed.manager"
    internal const val VECTOR_MANAGER_PACKAGE = "org.matrix.vector.manager"
    internal const val DEFAULT_INJECTED_PACKAGE = "com.android.shell"
    internal const val DEFAULT_INJECTED_ACTIVITY = ".BugreportWarningActivity"

    private const val ACTION_SCRIPT_BEGIN_MARKER = "__LSPOSED_ACTION_BEGIN__"
    private const val ACTION_SCRIPT_END_MARKER = "__LSPOSED_ACTION_END__"

    private val PACKAGE_NAME_REGEX = Regex("^[A-Za-z0-9._]+$")
    private val MANAGER_PACKAGE_REGEX = Regex(
        """\bMANAGER_PACKAGE_NAME\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s#;]+))""",
    )
    private val INJECTED_PACKAGE_REGEX = Regex(
        """\bINJECTED_PACKAGE_NAME\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s#;]+))""",
    )

    suspend fun open(context: Context): Boolean {
        val (frameworkName, launchIntents) = withContext(ModuleDispatchers.IO) {
            val fwName = runCatching { RootApplication.xposedService?.frameworkName }.getOrNull()
            val candidates = candidateManagerPackages(fwName)
            val intents = candidates.mapNotNull { pkg ->
                runCatching { context.packageManager.getLaunchIntentForPackage(pkg) }.getOrNull()
            }
            fwName to intents
        }

        // 1. 独立管理器 App 优先（无需 Root）。
        for (intent in launchIntents) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val launched = withContext(Dispatchers.Main.immediate) {
                runCatching {
                    context.startActivity(intent)
                    true
                }.getOrDefault(false)
            }
            if (launched) return true
        }

        // 2. 寄生管理器兜底（需要 Root）。
        return withContext(ModuleDispatchers.IO) {
            if (!ShellUtils.hasRootAccess()) return@withContext false

            val candidates = candidateManagerPackages(frameworkName)
            val scriptTargets = readParasiticTargetsFromActionScripts()
            val parasiticTargets = buildParasiticLaunchOrder(
                scriptTargets = scriptTargets,
                candidateManagers = candidates,
                hasBoundService = RootApplication.xposedService != null,
            )

            for ((managerPkg, injectedPkg) in parasiticTargets) {
                if (!PACKAGE_NAME_REGEX.matches(managerPkg) || !PACKAGE_NAME_REGEX.matches(injectedPkg)) {
                    continue
                }
                val cmd = "am start -a android.intent.action.MAIN " +
                    "-c \"${managerPkg}.LAUNCH_MANAGER\" " +
                    "-f 0x10000000 " +
                    "\"${injectedPkg}/${DEFAULT_INJECTED_ACTIVITY}\" 2>&1"
                val output = ShellUtils.execRootScriptLines("sh", cmd) ?: continue
                val failed = output.any { line ->
                    line.contains("Error:", ignoreCase = true) ||
                        line.contains("Exception") ||
                        line.contains("unable to resolve", ignoreCase = true)
                }
                if (!failed) return@withContext true
            }
            false
        }
    }

    internal fun candidateManagerPackages(frameworkName: String?): List<String> {
        return if (frameworkName?.contains("vector", ignoreCase = true) == true) {
            listOf(VECTOR_MANAGER_PACKAGE, LSPOSED_MANAGER_PACKAGE)
        } else {
            listOf(LSPOSED_MANAGER_PACKAGE, VECTOR_MANAGER_PACKAGE)
        }
    }

    /** 先按当前框架优先排序脚本解析目标，脚本目标全部失败时再兜底尝试默认寄生入口，统一去重。 */
    internal fun buildParasiticLaunchOrder(
        scriptTargets: List<Pair<String, String>>,
        candidateManagers: List<String>,
        hasBoundService: Boolean,
    ): List<Pair<String, String>> {
        val ordered = LinkedHashSet<Pair<String, String>>()
        val priorityIndex = candidateManagers.withIndex().associate { it.value to it.index }
        val sortedScript = scriptTargets.sortedBy { priorityIndex[it.first] ?: Int.MAX_VALUE }
        ordered += sortedScript
        if (hasBoundService || sortedScript.isEmpty()) {
            for (managerPkg in candidateManagers) {
                ordered += managerPkg to DEFAULT_INJECTED_PACKAGE
            }
        }
        return ordered.toList()
    }

    internal fun parseParasiticTargetFromActionScript(script: String): Pair<String, String>? {
        val activeLines = script.lineSequence()
            .map { line -> line.substringBefore('#').trim() }
            .filter(String::isNotEmpty)
            .joinToString("\n")
        val managerPkg = extractAssignedValue(MANAGER_PACKAGE_REGEX, activeLines) ?: return null
        val injectedPkg = extractAssignedValue(INJECTED_PACKAGE_REGEX, activeLines) ?: return null
        if (!PACKAGE_NAME_REGEX.matches(managerPkg) || !PACKAGE_NAME_REGEX.matches(injectedPkg)) {
            return null
        }
        return managerPkg to injectedPkg
    }

    private fun extractAssignedValue(regex: Regex, script: String): String? {
        val match = regex.find(script) ?: return null
        val value = (1..3).firstNotNullOfOrNull { idx ->
            match.groupValues[idx].takeIf { it.isNotEmpty() }
        } ?: return null
        return value.trim().takeIf { it.isNotEmpty() }
    }

    private suspend fun readParasiticTargetsFromActionScripts(): List<Pair<String, String>> {
        val script = buildString {
            appendLine("for f in /data/adb/modules/*/action.sh; do")
            appendLine("  [ -f \"\$f\" ] || continue")
            appendLine("  mod_dir=\"\${f%/action.sh}\"")
            appendLine("  [ -f \"\$mod_dir/disable\" ] || [ -f \"\$mod_dir/remove\" ] && continue")
            appendLine("  if grep -q 'LAUNCH_MANAGER' \"\$f\" 2>/dev/null; then")
            appendLine("    echo '$ACTION_SCRIPT_BEGIN_MARKER'")
            appendLine("    cat \"\$f\" 2>/dev/null")
            // 显式补换行，避免原脚本末尾无换行时结束标记与最后一行粘连。
            appendLine("    echo ''")
            appendLine("    echo '$ACTION_SCRIPT_END_MARKER'")
            appendLine("  fi")
            appendLine("done")
        }
        val lines = ShellUtils.execRootScriptLines("sh", script) ?: return emptyList()
        return extractParasiticTargetsFromOutput(lines)
    }

    internal fun extractParasiticTargetsFromOutput(lines: List<String>): List<Pair<String, String>> {
        val results = ArrayList<Pair<String, String>>()
        val buffer = StringBuilder()
        var inside = false
        for (line in lines) {
            when (line.trim()) {
                ACTION_SCRIPT_BEGIN_MARKER -> {
                    buffer.clear()
                    inside = true
                }
                ACTION_SCRIPT_END_MARKER -> {
                    if (inside) {
                        parseParasiticTargetFromActionScript(buffer.toString())?.let(results::add)
                    }
                    inside = false
                }
                else -> if (inside) buffer.appendLine(line)
            }
        }
        return results
    }
}
