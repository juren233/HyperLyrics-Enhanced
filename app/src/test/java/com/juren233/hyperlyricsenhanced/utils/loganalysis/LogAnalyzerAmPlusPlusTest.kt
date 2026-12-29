/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.utils.loganalysis

import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.utils.AmPlusPlusConflictSource
import com.juren233.hyperlyricsenhanced.utils.AmPlusPlusLogParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 日志分析 AM++ 共存检测规则与一键关闭偏好测试。 */
class LogAnalyzerAmPlusPlusTest {
    private val amPkg = "dev.amenhancer.module"
    private val amDebugPkg = "dev.amenhancer.module.debug"

    private val loadedLine =
        "[ 2026-12-29T21:43:50.161     10361: 11382: 11382 I/LSPosedFramework ] " +
            "(com.apple.android.music)[dev.amenhancer.module,AppleMusicEnhancer,2c76-1a2c20afe0e-2-2,0,1] " +
            "loaded in com.apple.android.music; framework=LSPosed API=102"

    private val standaloneLine =
        "[ 2026-12-29T21:43:54.830     10361: 11382: 11382 I/LSPosedFramework ] " +
            "(com.apple.android.music)[dev.amenhancer.module,AppleMusicEnhancer,2c76-1a2c20afe0e-2-30,0,1] " +
            "standalone_player: ACTIVE - 独立播放器已就绪 [7.1.0 (1635)]"

    private val debugLoadedLine =
        "[ 2026-12-29T21:45:00.000     10361: 22000: 22000 I/LSPosedFramework ] " +
            "(com.apple.android.music)[dev.amenhancer.module.debug,AME,abc-1,0,1] " +
            "loaded in com.apple.android.music"

    private val ownAppleMusicLine =
        "[ 2026-12-29T21:46:00.000     10361: 33000: 33000 I/LSPosedFramework ] " +
            "(com.apple.android.music)[com.juren233.hyperlyricsenhanced,null,653a-1,0,1] " +
            "[HookEntry] 模块加载完成，当前应用版本8.5.2-252003"

    private fun baseEnv(
        logSource: ModuleLogSourceStatus = ModuleLogSourceStatus.Ok,
        appleMusicEntryEnabled: Boolean = true,
        installedAmPlusPlusPackages: List<String> = listOf(amPkg),
        amPlusPlusEnabledInConfigDb: List<String>? = null,
        isXiaomiDevice: Boolean = true,
        runningTargets: List<RunningHookTarget>? = null,
        pidsOfProcess: (String) -> Set<Int>? = { null },
    ) = LogAnalysisEnvironment(
        installedVersionCode = 252003,
        logSource = logSource,
        moduleServiceBound = true,
        scope = setOf(LogAnalyzer.SYSTEM_UI, AmPlusPlusLogParser.APPLE_MUSIC_PACKAGE),
        pluginScopeTargets = setOf(AmPlusPlusLogParser.APPLE_MUSIC_PACKAGE),
        runningTargets = runningTargets,
        pidsOfProcess = pidsOfProcess,
        activePlayerPackage = AmPlusPlusLogParser.APPLE_MUSIC_PACKAGE,
        installedPluginIds = setOf("applemusic"),
        enabledPluginIds = setOf("applemusic"),
        dynamicIslandEnabled = false,
        aodFocusNotificationEnabled = false,
        hasPostNotificationPermission = true,
        hasNotificationListenerAccess = true,
        appleMusicEntryEnabled = appleMusicEntryEnabled,
        installedAmPlusPlusPackages = installedAmPlusPlusPackages,
        amPlusPlusEnabledInConfigDb = amPlusPlusEnabledInConfigDb,
        isXiaomiDevice = isXiaomiDevice,
    )

    @Test
    fun moduleLogScan_recordsAmPlusPlusLoadedAndStandaloneAndLatestPid() {
        val scan = ModuleLogScan()
        scan.acceptLine(loadedLine)
        scan.acceptLine(standaloneLine)
        scan.acceptLine(debugLoadedLine)

        assertEquals(0, scan.recordCount)
        assertEquals(22000, scan.latestAppleMusicPid())

        val bucket = scan.amPlusPlusRecordsInPid(11382)
        assertNotNull(bucket)
        assertEquals(setOf(amPkg), bucket!!.packages)
        assertEquals(standaloneLine, bucket.latest.raw)
        assertEquals(standaloneLine, bucket.latestStandalone?.raw)

        val debugBucket = scan.amPlusPlusRecordsInPid(22000)
        assertNotNull(debugBucket)
        assertEquals(setOf(amDebugPkg), debugBucket!!.packages)
        assertNull(debugBucket.latestStandalone)

        // 本模块在 Apple Music 进程的新日志也会更新最新 PID。
        scan.acceptLine(ownAppleMusicLine)
        assertEquals(1, scan.recordCount)
        assertEquals(33000, scan.latestAppleMusicPid())
    }

    @Test
    fun dbEnabled_reportsWarningInFeatures_withDeviceSpecificActions() {
        val scan = ModuleLogScan().apply {
            acceptLine(loadedLine)
            acceptLine(standaloneLine)
        }
        val xiaomiEnv = baseEnv(
            amPlusPlusEnabledInConfigDb = listOf(amPkg),
            isXiaomiDevice = true,
            pidsOfProcess = { if (it == AmPlusPlusLogParser.APPLE_MUSIC_PACKAGE) setOf(11382) else null },
        )
        val xiaomiReport = LogAnalyzer.report(scan, xiaomiEnv)
        assertEquals(LogCheckStatus.WARNING, xiaomiReport[LogCheck.FEATURES].status)
        val xiaomiFinding = xiaomiReport[LogCheck.FEATURES].findings
            .filterIsInstance<LogFinding.AmPlusPlusConflict>()
            .single()
        assertEquals(LogFindingSeverity.WARNING, xiaomiFinding.severity)
        assertEquals(listOf(amPkg), xiaomiFinding.packages)
        assertTrue(xiaomiFinding.standalonePlayerDetected)
        assertTrue(xiaomiFinding.isXiaomiDevice)
        assertEquals(
            listOf(LogFixAction.OpenLsposedManager, LogFixAction.TurnOffAppleMusicOptimization),
            xiaomiFinding.actions,
        )
        assertEquals(
            listOf<LogEvidence>(LogEvidence.AmPlusPlusEnabled(listOf(amPkg)), LogEvidence.Line(standaloneLine)),
            xiaomiFinding.evidence,
        )

        val nonXiaomiEnv = xiaomiEnv.copy(isXiaomiDevice = false)
        val nonXiaomiFinding = LogAnalyzer.analyze(scan, nonXiaomiEnv)
            .filterIsInstance<LogFinding.AmPlusPlusConflict>()
            .single()
        assertFalse(nonXiaomiFinding.isXiaomiDevice)
        assertEquals(listOf<LogFixAction>(LogFixAction.OpenLsposedManager), nonXiaomiFinding.actions)
    }

    @Test
    fun dbEnabled_withoutReadableLogs_stillReportsConflictInFeatures() {
        val scan = ModuleLogScan()
        val env = baseEnv(
            logSource = ModuleLogSourceStatus.ReadFailed("io error"),
            amPlusPlusEnabledInConfigDb = listOf(amPkg),
            isXiaomiDevice = true,
        )
        val report = LogAnalyzer.report(scan, env)
        assertEquals(LogCheckStatus.WARNING, report[LogCheck.FEATURES].status)
        val finding = report[LogCheck.FEATURES].findings
            .filterIsInstance<LogFinding.AmPlusPlusConflict>()
            .single()
        assertEquals(listOf<LogEvidence>(LogEvidence.AmPlusPlusEnabled(listOf(amPkg))), finding.evidence)
        assertFalse(finding.standalonePlayerDetected)
    }

    @Test
    fun dbEmpty_evenWithStaleAmPlusPlusLogs_doesNotReport() {
        val scan = ModuleLogScan().apply {
            acceptLine(loadedLine)
            acceptLine(standaloneLine)
        }
        val env = baseEnv(
            amPlusPlusEnabledInConfigDb = emptyList(),
            pidsOfProcess = { if (it == AmPlusPlusLogParser.APPLE_MUSIC_PACKAGE) setOf(11382) else null },
        )
        assertTrue(LogAnalyzer.analyze(scan, env).none { it is LogFinding.AmPlusPlusConflict })
        assertFalse(LogAnalyzer.resolveAmPlusPlusState(scan, env).active)
    }

    @Test
    fun dbUnreadable_fallsBackToCurrentOrLatestAppleMusicPidLogs() {
        val scan = ModuleLogScan().apply {
            acceptLine(loadedLine)
            acceptLine(standaloneLine)
        }
        // runningTargets 和 pidsOfProcess 均为空时，回退到 scan.latestAppleMusicPid()
        val fallbackEnv = baseEnv(amPlusPlusEnabledInConfigDb = null, isXiaomiDevice = true)
        val finding = LogAnalyzer.analyze(scan, fallbackEnv)
            .filterIsInstance<LogFinding.AmPlusPlusConflict>()
            .single()
        assertEquals(listOf(amPkg), finding.packages)
        assertTrue(finding.standalonePlayerDetected)
        assertEquals(listOf<LogEvidence>(LogEvidence.Line(standaloneLine)), finding.evidence)

        val state = LogAnalyzer.resolveAmPlusPlusState(scan, fallbackEnv)
        assertTrue(state.active)
        assertEquals(AmPlusPlusConflictSource.LSPOSED_MODULE_LOG, state.source)

        // 当前运行 PID 已经是不含 AM++ 的新进程，不误报旧 PID 的日志
        val restartedEnv = baseEnv(
            amPlusPlusEnabledInConfigDb = null,
            runningTargets = listOf(
                RunningHookTarget(
                    processName = AmPlusPlusLogParser.APPLE_MUSIC_PACKAGE,
                    pid = 33000,
                    loadedVersionCode = 252003,
                    state = RunningHookTarget.State.UP_TO_DATE,
                ),
            ),
        )
        assertTrue(LogAnalyzer.analyze(scan, restartedEnv).none { it is LogFinding.AmPlusPlusConflict })
    }

    @Test
    fun entryDisabled_suppressesFinding_butStoreStateStillReflectsObservedConflict() {
        val scan = ModuleLogScan().apply { acceptLine(loadedLine) }
        val env = baseEnv(
            appleMusicEntryEnabled = false,
            amPlusPlusEnabledInConfigDb = listOf(amPkg),
        )
        assertTrue(LogAnalyzer.analyze(scan, env).none { it is LogFinding.AmPlusPlusConflict })
        val observed = LogAnalyzer.resolveAmPlusPlusState(scan, env)
        assertTrue(observed.active)
        assertEquals(AmPlusPlusConflictSource.LSPOSED_CONFIG_DB, observed.source)
    }

    @Test
    fun dbEnabled_onlyAttachesEvidenceForIntersectionPackagesAndCurrentUser() {
        val otherUserStandalone =
            "[ 2026-12-29T21:50:00.000   99910361: 11382: 11382 I/LSPosedFramework ] " +
                "(com.apple.android.music)[dev.amenhancer.module,AppleMusicEnhancer,2c76-9,0,1] " +
                "standalone_player: ACTIVE - 独立播放器已就绪 [7.1.0 (1635)]"
        val debugStandalone =
            "[ 2026-12-29T21:49:00.000     10361: 11382: 11382 I/LSPosedFramework ] " +
                "(com.apple.android.music)[dev.amenhancer.module.debug,AME,abc-2,0,1] " +
                "standalone_player: ACTIVE - 独立播放器已就绪 [7.1.0 (1635)]"
        val scan = ModuleLogScan().apply {
            acceptLine(loadedLine)
            acceptLine(debugStandalone)
            acceptLine(otherUserStandalone)
        }
        val env = baseEnv(
            installedAmPlusPlusPackages = listOf(amPkg, amDebugPkg),
            amPlusPlusEnabledInConfigDb = listOf(amPkg),
            pidsOfProcess = { if (it == AmPlusPlusLogParser.APPLE_MUSIC_PACKAGE) setOf(11382) else null },
        )
        val state = LogAnalyzer.resolveAmPlusPlusState(scan, env)
        assertTrue(state.active)
        assertEquals(listOf(amPkg), state.matchedPackages)
        // 只应附 release 的 loadedLine，不能把 debug 的 standalone 或 999 用户的日志串到 release 上。
        assertEquals(loadedLine, state.evidenceLine)
        assertFalse(state.standalonePlayerDetected)
    }

    @Test
    fun dbUnreadable_withoutOwnAppleMusicLogInTail_resolvesToUnknownNotDisabled() {
        val scan = ModuleLogScan()
        val env = baseEnv(amPlusPlusEnabledInConfigDb = null)
        val state = LogAnalyzer.resolveAmPlusPlusState(scan, env)
        assertFalse(state.active)
        assertFalse(state.isKnown)

        // 仅当存活 Apple Music 进程在日志尾段中有本模块记录且无 AM++ 记录时，才判为已停用。
        val seenScan = ModuleLogScan().apply { acceptLine(ownAppleMusicLine) }
        val seenEnv = baseEnv(
            amPlusPlusEnabledInConfigDb = null,
            pidsOfProcess = { if (it == AmPlusPlusLogParser.APPLE_MUSIC_PACKAGE) setOf(33000) else null },
        )
        val seenState = LogAnalyzer.resolveAmPlusPlusState(seenScan, seenEnv)
        assertFalse(seenState.active)
        assertTrue(seenState.isKnown)
    }

    @Test
    fun turnOffAppleMusicOptimization_writesFeatureEntryFalse() {
        assertEquals(
            listOf<PrefWrite>(PrefWrite.BoolValue(UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC, false)),
            LogFixPreferences.writesFor(LogFixAction.TurnOffAppleMusicOptimization),
        )
        assertTrue(LogFixPreferences.writesFor(LogFixAction.OpenLsposedManager).isEmpty())
    }
}
