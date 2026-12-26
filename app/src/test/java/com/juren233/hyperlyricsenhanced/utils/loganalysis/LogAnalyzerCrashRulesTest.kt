/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.utils.loganalysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LogAnalyzerCrashRulesTest {
    private val now = 1_766_723_400_000L // arbitrary fixed timestamp
    private val hour = 60L * 60L * 1000L

    private fun env(
        crashes: List<RecentCrashRecord>,
        installedAt: Long? = now - 2 * hour,
        debugBuild: Boolean = true,
    ) = LogAnalysisEnvironment(
        installedVersionCode = 250328,
        logSource = ModuleLogSourceStatus.Ok,
        moduleServiceBound = true,
        scope = setOf("com.android.systemui", "miui.systemui.plugin", "com.apple.android.music"),
        pluginScopeTargets = setOf("com.apple.android.music"),
        runningTargets = null,
        pidsOfProcess = { null },
        activePlayerPackage = null,
        installedPluginIds = emptySet(),
        enabledPluginIds = emptySet(),
        dynamicIslandEnabled = false,
        aodFocusNotificationEnabled = false,
        hasPostNotificationPermission = true,
        hasNotificationListenerAccess = true,
        debugBuild = debugBuild,
        recentCrashes = crashes,
        installedAtMillis = installedAt,
        nowMillis = now,
    )

    private fun crash(
        process: String = "com.android.systemui",
        ts: Long = now - 10 * 60_000L,
        attribution: CrashAttribution = CrashAttribution.MODULE,
        suspectPkg: String? = null,
        suspectLabel: String? = null,
        summary: String = "java.lang.NullPointerException: boom",
    ) = RecentCrashRecord(
        kind = RecentCrashRecord.Kind.JAVA,
        processName = process,
        pid = 1234,
        timestampMillis = ts,
        timestampText = "2026-12-26 12:20:00.000",
        summary = summary,
        stackLines = listOf("at hle.dk.m(SourceFile:530)"),
        rawBlock = "raw",
        attribution = attribution,
        suspectPackage = suspectPkg,
        suspectLabel = suspectLabel,
    )

    @Test
    fun moduleCrash_recentAfterInstall_isErrorWithFeedbackAction() {
        val c1 = crash(ts = now - 30 * 60_000L, summary = "older")
        val c2 = crash(ts = now - 5 * 60_000L, summary = "newer")
        val report = LogAnalyzer.report(ModuleLogScan(), env(listOf(c1, c2), debugBuild = true))
        assertEquals(LogCheckStatus.ERROR, report[LogCheck.RUNTIME].status)
        val finding = report[LogCheck.RUNTIME].findings.filterIsInstance<LogFinding.RecentModuleCrash>().single()
        assertEquals(LogFindingSeverity.ERROR, finding.severity)
        assertEquals(listOf<LogFixAction>(LogFixAction.OpenIssuePage), finding.actions)
        assertEquals(2, finding.groups.single().count)
        assertEquals("newer", finding.groups.single().latestSummary)

        val releaseFinding = LogAnalyzer.analyze(ModuleLogScan(), env(listOf(c2), debugBuild = false))
            .filterIsInstance<LogFinding.RecentModuleCrash>().single()
        assertEquals(listOf<LogFixAction>(LogFixAction.SwitchToDebugBuild), releaseFinding.actions)
    }

    @Test
    fun crash_beforeInstallOrOlderThan24Hours_ignored() {
        val beforeInstall = crash(ts = now - 3 * hour)
        val olderThanDay = crash(ts = now - 25 * hour)
        val otherBeforeInstall = crash(
            ts = now - 3 * hour,
            attribution = CrashAttribution.OTHER_MODULE_OR_APP,
            suspectPkg = "com.other.module",
        )
        val report = LogAnalyzer.report(
            ModuleLogScan(),
            env(listOf(beforeInstall, olderThanDay, otherBeforeInstall), installedAt = now - 2 * hour),
        )
        assertEquals(LogCheckStatus.PASS, report[LogCheck.RUNTIME].status)
        assertTrue(report[LogCheck.RUNTIME].findings.isEmpty())
    }

    @Test
    fun otherModuleCrash_namedAndUnknown_warningWithoutFeedbackActions() {
        val named = crash(
            process = "com.android.systemui",
            ts = now - 5 * 60_000L,
            attribution = CrashAttribution.OTHER_MODULE_OR_APP,
            suspectPkg = "com.other.module",
            suspectLabel = "Other Module",
            summary = "bad hook",
        )
        val unknown = crash(
            process = "miui.systemui.plugin",
            ts = now - 15 * 60_000L,
            attribution = CrashAttribution.OTHER_MODULE_OR_APP,
            suspectPkg = null,
            suspectLabel = null,
            summary = "unknown obfuscated",
        )
        val report = LogAnalyzer.report(ModuleLogScan(), env(listOf(named, unknown), debugBuild = true))
        assertEquals(LogCheckStatus.WARNING, report[LogCheck.RUNTIME].status)
        assertTrue(report[LogCheck.RUNTIME].findings.none { it is LogFinding.RecentModuleCrash })
        val others = report[LogCheck.RUNTIME].findings.filterIsInstance<LogFinding.RecentOtherCrash>()
        assertEquals(2, others.size)
        assertEquals("Other Module", others[0].suspectName)
        assertNull(others[1].suspectName)
        others.forEach { finding ->
            assertEquals(LogFindingSeverity.WARNING, finding.severity)
            assertTrue("非本模块崩溃绝不能显示反馈按钮", finding.actions.isEmpty())
            assertFalse(finding.evidence.isEmpty())
        }
    }

    @Test
    fun musicAppSelfCrash_noModuleFrame_reportedAsOtherWithNoActions() {
        val self = crash(
            process = "com.apple.android.music",
            ts = now - 10 * 60_000L,
            attribution = CrashAttribution.OTHER_MODULE_OR_APP,
            suspectPkg = "com.apple.android.music",
            suspectLabel = "Apple Music",
        )
        val findings = LogAnalyzer.analyze(ModuleLogScan(), env(listOf(self)))
        assertTrue(findings.none { it is LogFinding.RecentModuleCrash })
        val other = findings.filterIsInstance<LogFinding.RecentOtherCrash>().single()
        assertEquals("Apple Music", other.suspectName)
        assertTrue(other.actions.isEmpty())
    }
}
