/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.diagnostics

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SystemUiLyricDiagnosticsReleaseIsolationTest {

    private fun appRoot(): File =
        listOf(File("src"), File("app/src")).first { File(it, "release/java").isDirectory }

    @Test
    fun `release stubs register no ipc, collect no events, and construct no payload`() {
        val root = appRoot()
        val releaseDiag = File(root, "release/java/com/juren233/hyperlyricsenhanced/root/diagnostics/SystemUiLyricDiagnostics.kt").readText()
        val releaseClient = File(root, "release/java/com/juren233/hyperlyricsenhanced/utils/SystemUiDiagnosticsExportClient.kt").readText()

        assertTrue(releaseDiag.contains("const val enabled: Boolean = false"))
        assertTrue(releaseClient.contains("const val enabled: Boolean = false"))

        val forbiddenInRelease = listOf(
            "BroadcastReceiver",
            "IntentFilter",
            "ResultReceiver",
            "registerReceiver",
            "sendBroadcast",
            "SharedMemory",
            "SystemUiLyricDiagnosticBuffer",
            "SystemUiLyricDiagnosticsIpc",
            "SystemUiLyricDiagnosticsPublisher",
            "ArrayDeque",
            "HandlerThread",
        )
        forbiddenInRelease.forEach { symbol ->
            assertFalse("Release diagnostics must not reference $symbol", symbol in releaseDiag)
            assertFalse("Release export client must not reference $symbol", symbol in releaseClient)
        }
    }

    @Test
    fun `debug and release SystemUiLyricDiagnostics expose matching entrypoints`() {
        val root = appRoot()
        val debugText = File(root, "debug/java/com/juren233/hyperlyricsenhanced/root/diagnostics/SystemUiLyricDiagnostics.kt").readText()
        val releaseText = File(root, "release/java/com/juren233/hyperlyricsenhanced/root/diagnostics/SystemUiLyricDiagnostics.kt").readText()

        val expectedFunctions = listOf(
            "nextSetSongSequence",
            "setRuntimeEpoch",
            "registerIpc",
            "unregisterAndRelease",
            "resolveTrackRef",
            "record",
            "recordNow",
            "recordIfChanged",
            "clearDedupe",
            "updateCentralState",
            "noteSetSongReceived",
            "noteDirectSongReceived",
            "updateAudioState",
            "updateAnchorState",
            "updateGateState",
            "updateSaltFallbackState",
            "updateTimelineState",
            "clearTimelineRenderedPlaying",
            "updateBridgeState",
            "updateIslandState",
        )
        expectedFunctions.forEach { fn ->
            assertTrue("Missing $fn in debug stub", "fun $fn(" in debugText)
            assertTrue("Missing $fn in release stub", "fun $fn(" in releaseText)
        }
    }
}
