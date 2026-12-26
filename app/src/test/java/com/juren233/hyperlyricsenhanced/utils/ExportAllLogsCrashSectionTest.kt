/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.utils

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.juren233.hyperlyricsenhanced.utils.loganalysis.CrashAttribution
import com.juren233.hyperlyricsenhanced.utils.loganalysis.CrashLogReadResult
import com.juren233.hyperlyricsenhanced.utils.loganalysis.RecentCrashRecord
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.StringWriter

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ExportAllLogsCrashSectionTest {
    private val labels = ExportAllLogsLabels(
        exportHeader = "HEADER",
        exportTimeFormat = "Time: %1\$s",
        exportEnvironmentTitle = "Env",
        exportModuleVersionFormat = "Version: %1\$s",
        exportEnabledPluginsTitle = "Plugins",
        exportEnabledPluginFormat = "  - %1\$s (%2\$s): %3\$s",
        exportNone = "None",
        exportDeviceModelFormat = "Model: %1\$s",
        exportSystemVersionFormat = "System: %1\$s",
        exportAndroidVersionFormat = "Android: %1\$s",
        exportCurrentMusicAppFormat = "Music: %1\$s",
        exportMusicAppVersionFormat = "MusicVer: %1\$s",
        exportMusicAppInstallSourceFormat = "Source: %1\$s",
        exportNotDetected = "N/A",
        exportUnknown = "Unknown",
        exportSettingsTitle = "Settings",
        exportSettingsNote = "Note",
        settingLabels = LogExportSettingLabels("set", "empty", "default", "%1\$s", "%1\$d", "custom"),
        systemUiDiagnosticsTitle = "SysUI",
        crashLogsTitle = "Recent Crash Logs",
        crashLogsNoRoot = "No root access",
        crashLogsFailedFormat = "Read failed: %1\$s",
        appLogsTitle = "App Logs",
        moduleLogsTitle = "Module Logs",
        noLogsFoundMsg = "Empty",
    )

    @Test
    fun exportAllLogs_writesCrashSectionForOkNoRootAndFailed() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sample = listOf(
            RecentCrashRecord(
                kind = RecentCrashRecord.Kind.JAVA,
                processName = "com.android.systemui",
                pid = 2345,
                timestampMillis = 100L,
                timestampText = "2026-12-26 12:15:03.456",
                summary = "boom",
                stackLines = listOf("at hle.dk.m(SourceFile:530)"),
                rawBlock = "2026-12-26 12:15:03.456  2345  2345 E AndroidRuntime: FATAL EXCEPTION: main",
                attribution = CrashAttribution.MODULE,
            ),
            RecentCrashRecord(
                kind = RecentCrashRecord.Kind.JAVA,
                processName = "com.android.systemui",
                pid = 2346,
                timestampMillis = 90L,
                timestampText = "2026-12-26 12:14:00.000",
                summary = "other",
                stackLines = listOf("at com.other.module.Hook.onDraw(Hook.kt:42)"),
                rawBlock = "2026-12-26 12:14:00.000  2346  2346 E AndroidRuntime: FATAL EXCEPTION: main",
                attribution = CrashAttribution.OTHER_MODULE_OR_APP,
                suspectPackage = "com.other.module",
            ),
        )

        val okWriter = StringWriter()
        exportAllLogsToWriter(
            context = context,
            writer = okWriter,
            labels = labels,
            pullSystemUiDiagnostics = { _, _ -> false },
            pullCrashLogs = { CrashLogReadResult.Ok(sample) },
            exportAppLogs = { _, _ -> 0 },
            exportModuleLogs = { _, _ -> 0 },
        )
        val okText = okWriter.toString()
        assertTrue(okText.contains("========== Recent Crash Logs =========="))
        assertTrue(okText.contains("confirmedModule=true"))
        assertTrue(okText.contains("confirmedModule=false"))
        assertTrue(okText.contains("suspect=com.other.module"))

        val emptyWriter = StringWriter()
        exportAllLogsToWriter(
            context = context,
            writer = emptyWriter,
            labels = labels,
            pullSystemUiDiagnostics = { _, _ -> false },
            pullCrashLogs = { CrashLogReadResult.Ok(emptyList()) },
            exportAppLogs = { _, _ -> 0 },
            exportModuleLogs = { _, _ -> 0 },
        )
        assertTrue(emptyWriter.toString().contains("========== Recent Crash Logs ==========\nNone"))

        val noRootWriter = StringWriter()
        exportAllLogsToWriter(
            context = context,
            writer = noRootWriter,
            labels = labels,
            pullSystemUiDiagnostics = { _, _ -> false },
            pullCrashLogs = { CrashLogReadResult.NoRoot },
            exportAppLogs = { _, _ -> 0 },
            exportModuleLogs = { _, _ -> 0 },
        )
        assertTrue(noRootWriter.toString().contains("No root access"))

        val failedWriter = StringWriter()
        exportAllLogsToWriter(
            context = context,
            writer = failedWriter,
            labels = labels,
            pullSystemUiDiagnostics = { _, _ -> false },
            pullCrashLogs = { CrashLogReadResult.Failed("timeout") },
            exportAppLogs = { _, _ -> 0 },
            exportModuleLogs = { _, _ -> 0 },
        )
        assertTrue(failedWriter.toString().contains("Read failed: timeout"))
    }
}
