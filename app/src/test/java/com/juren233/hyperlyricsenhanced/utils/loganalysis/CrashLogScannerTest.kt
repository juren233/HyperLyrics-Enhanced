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
import java.io.ByteArrayInputStream
import java.time.LocalDateTime
import java.time.ZoneId

class CrashLogScannerTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val nowMillis = LocalDateTime.of(2026, 12, 26, 12, 30, 0)
        .atZone(zone).toInstant().toEpochMilli()

    @Test
    fun parse_releaseRepackagedHleFrame_attributedToModule() {
        val log = """
            --------- beginning of crash
            2026-12-26 12:15:03.456  2345  2345 E AndroidRuntime: FATAL EXCEPTION: main
            2026-12-26 12:15:03.456  2345  2345 E AndroidRuntime: Process: com.android.systemui, PID: 2345
            2026-12-26 12:15:03.456  2345  2345 E AndroidRuntime: java.lang.NullPointerException: boom
            2026-12-26 12:15:03.456  2345  2345 E AndroidRuntime: 	at hle.dk.m(SourceFile:530)
            2026-12-26 12:15:03.456  2345  2345 E AndroidRuntime: 	at android.view.View.draw(View.java:100)
        """.trimIndent()

        val records = CrashLogScanner.parse(log, nowMillis = nowMillis, zoneId = zone)
        assertEquals(1, records.size)
        val record = records.single()
        assertEquals(RecentCrashRecord.Kind.JAVA, record.kind)
        assertEquals("com.android.systemui", record.processName)
        assertEquals(2345, record.pid)
        assertEquals(CrashAttribution.MODULE, record.attribution)
        assertTrue(record.confirmedModule)
        assertEquals("java.lang.NullPointerException: boom", record.summary)
        assertEquals("2026-12-26 12:15:03.456", record.timestampText)
        assertTrue(record.stackLines.any { it.contains("hle.dk.m") })
    }

    @Test
    fun parse_debugPackageProviderAndLyricon_attributedToModule() {
        val markers = listOf(
            "at com.juren233.hyperlyricsenhanced.root.island.Foo.bar(Foo.kt:12)",
            "at com.juren233.hle.providers.applemusic.Hook.install(Hook.kt:88)",
            "at io.github.proify.lyricon.subscriber.LyriconSubscriberImpl.init(SourceFile:40)",
        )
        markers.forEachIndexed { idx, frame ->
            val log = """
                2026-12-26 12:0$idx:00.000  3000  3000 E AndroidRuntime: FATAL EXCEPTION: main
                2026-12-26 12:0$idx:00.000  3000  3000 E AndroidRuntime: Process: com.apple.android.music, PID: 3000
                2026-12-26 12:0$idx:00.000  3000  3000 E AndroidRuntime: java.lang.IllegalStateException: fail
                2026-12-26 12:0$idx:00.000  3000  3000 E AndroidRuntime: 	$frame
            """.trimIndent()
            val record = CrashLogScanner.parse(log, nowMillis = nowMillis, zoneId = zone).single()
            assertEquals("marker=$frame", CrashAttribution.MODULE, record.attribution)
            assertTrue(record.confirmedModule)
        }
    }

    @Test
    fun parse_moduleOwnSubprocess_attributedToModule() {
        val log = """
            2026-12-26 12:10:00.000  4001  4001 E AndroidRuntime: FATAL EXCEPTION: main
            2026-12-26 12:10:00.000  4001  4001 E AndroidRuntime: Process: com.juren233.hyperlyricsenhanced:worker, PID: 4001
            2026-12-26 12:10:00.000  4001  4001 E AndroidRuntime: java.lang.RuntimeException: own crash
            2026-12-26 12:10:00.000  4001  4001 E AndroidRuntime: 	at android.app.Activity.onCreate(Activity.java:1)
        """.trimIndent()
        val record = CrashLogScanner.parse(log, nowMillis = nowMillis, zoneId = zone).single()
        assertEquals(CrashAttribution.MODULE, record.attribution)
        assertTrue(record.confirmedModule)
    }

    @Test
    fun parse_thirdPartyModuleInSystemUi_extractsSuspectAndNotModule() {
        val log = """
            2026-12-26 12:12:00.000  2000  2000 E AndroidRuntime: FATAL EXCEPTION: main
            2026-12-26 12:12:00.000  2000  2000 E AndroidRuntime: Process: com.android.systemui, PID: 2000
            2026-12-26 12:12:00.000  2000  2000 E AndroidRuntime: java.lang.IllegalStateException: bad hook
            2026-12-26 12:12:00.000  2000  2000 E AndroidRuntime: 	at LSPHooker_.draw(Unknown Source)
            2026-12-26 12:12:00.000  2000  2000 E AndroidRuntime: 	at com.other.module.Hook.onDraw(Hook.kt:42)
            2026-12-26 12:12:00.000  2000  2000 E AndroidRuntime: 	at com.android.systemui.statusbar.View.draw(View.java:10)
        """.trimIndent()
        val record = CrashLogScanner.parse(log, nowMillis = nowMillis, zoneId = zone).single()
        assertEquals(CrashAttribution.OTHER_MODULE_OR_APP, record.attribution)
        assertFalse(record.confirmedModule)
        assertEquals("com.other.module", record.suspectPackage)
        assertNull(record.suspectLabel)
        assertEquals("com.other.module", record.suspectDisplayName)

        val resolved = CrashLogScanner.resolveSuspectLabels(listOf(record)) { pkg ->
            if (pkg == "com.other.module") "Other Module" else null
        }.single()
        assertEquals("Other Module", resolved.suspectLabel)
        assertEquals("Other Module", resolved.suspectDisplayName)
    }

    @Test
    fun parse_unknownObfuscatedClassInSystemUi_suspectIsNull() {
        val log = """
            2026-12-26 12:14:00.000  2000  2000 E AndroidRuntime: FATAL EXCEPTION: main
            2026-12-26 12:14:00.000  2000  2000 E AndroidRuntime: Process: com.android.systemui, PID: 2000
            2026-12-26 12:14:00.000  2000  2000 E AndroidRuntime: java.lang.NullPointerException: unknown
            2026-12-26 12:14:00.000  2000  2000 E AndroidRuntime: 	at xyz.a(SourceFile:10)
            2026-12-26 12:14:00.000  2000  2000 E AndroidRuntime: 	at com.miui.systemui.statusbar.Bar.run(Bar.java:20)
        """.trimIndent()
        val record = CrashLogScanner.parse(log, nowMillis = nowMillis, zoneId = zone).single()
        assertEquals(CrashAttribution.OTHER_MODULE_OR_APP, record.attribution)
        assertFalse(record.confirmedModule)
        assertNull(record.suspectPackage)
        assertNull(record.suspectDisplayName)
    }

    @Test
    fun parse_miuiStackWithWhileWord_notAttributedToModule() {
        val log = """
            2026-12-26 12:16:00.000  2000  2000 E AndroidRuntime: FATAL EXCEPTION: main
            2026-12-26 12:16:00.000  2000  2000 E AndroidRuntime: Process: com.android.systemui, PID: 2000
            2026-12-26 12:16:00.000  2000  2000 E AndroidRuntime: java.lang.IllegalArgumentException: failed while.running
            2026-12-26 12:16:00.000  2000  2000 E AndroidRuntime: 	at com.miui.systemui.foo.Bar.baz(Bar.java:10)
            2026-12-26 12:16:00.000  2000  2000 E AndroidRuntime: 	at com.android.systemui.Main.run(Main.java:5)
        """.trimIndent()
        val record = CrashLogScanner.parse(log, nowMillis = nowMillis, zoneId = zone).single()
        assertEquals(CrashAttribution.OTHER_MODULE_OR_APP, record.attribution)
        assertFalse(record.confirmedModule)
        assertNull(record.suspectPackage)
    }

    @Test
    fun parse_musicAppSelfCrash_suspectIsMusicApp() {
        val log = """
            2026-12-26 12:18:00.000  5000  5000 E AndroidRuntime: FATAL EXCEPTION: main
            2026-12-26 12:18:00.000  5000  5000 E AndroidRuntime: Process: com.apple.android.music, PID: 5000
            2026-12-26 12:18:00.000  5000  5000 E AndroidRuntime: java.lang.IllegalStateException: playback error
            2026-12-26 12:18:00.000  5000  5000 E AndroidRuntime: 	at com.apple.android.music.player.Player.play(Player.java:123)
            2026-12-26 12:18:00.000  5000  5000 E AndroidRuntime: 	at android.os.Handler.dispatchMessage(Handler.java:106)
        """.trimIndent()
        val record = CrashLogScanner.parse(log, nowMillis = nowMillis, zoneId = zone).single()
        assertEquals(CrashAttribution.OTHER_MODULE_OR_APP, record.attribution)
        assertEquals("com.apple.android.music", record.suspectPackage)
    }

    @Test
    fun parse_miuiPlayerSelfCrash_suspectIsMiuiPlayer() {
        val log = """
            2026-12-26 12:18:30.000  5100  5100 E AndroidRuntime: FATAL EXCEPTION: main
            2026-12-26 12:18:30.000  5100  5100 E AndroidRuntime: Process: com.miui.player:remote, PID: 5100
            2026-12-26 12:18:30.000  5100  5100 E AndroidRuntime: java.lang.RuntimeException: boom
            2026-12-26 12:18:30.000  5100  5100 E AndroidRuntime: 	at com.miui.player.service.PlayService.run(PlayService.java:12)
        """.trimIndent()
        val record = CrashLogScanner.parse(log, nowMillis = nowMillis, zoneId = zone).single()
        assertEquals(CrashAttribution.OTHER_MODULE_OR_APP, record.attribution)
        assertEquals("com.miui.player", record.suspectPackage)
    }

    @Test
    fun parse_nativeTombstone_moduleAndOther() {
        val log = """
            2026-12-26 12:20:00.123  6000  6000 F DEBUG   : *** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***
            2026-12-26 12:20:00.123  6000  6000 F DEBUG   : pid: 2100, tid: 2150, name: RenderThread  >>> com.android.systemui <<<
            2026-12-26 12:20:00.123  6000  6000 F DEBUG   : signal 11 (SIGSEGV), code 1 (SEGV_MAPERR), fault addr 0x0
            2026-12-26 12:20:00.123  6000  6000 F DEBUG   :       #00 pc 0000000000123456  /data/app/~~abc==/com.juren233.hyperlyricsenhanced-xyz==/lib/arm64/libdexkit.so
            2026-12-26 12:21:00.456  6001  6001 F DEBUG   : *** *** *** *** *** *** *** *** *** *** *** *** *** *** *** ***
            2026-12-26 12:21:00.456  6001  6001 F DEBUG   : pid: 2200, tid: 2250, name: main  >>> com.android.systemui <<<
            2026-12-26 12:21:00.456  6001  6001 F DEBUG   : signal 6 (SIGABRT), code -1 (SI_QUEUE), fault addr --------
            2026-12-26 12:21:00.456  6001  6001 F DEBUG   : Abort message: 'bad pointer'
            2026-12-26 12:21:00.456  6001  6001 F DEBUG   :       #00 pc 0000000000012345  /data/app/~~def==/com.sevtinge.hyperceiler-uvw==/lib/arm64/libhook.so
        """.trimIndent()

        val records = CrashLogScanner.parse(log, nowMillis = nowMillis, zoneId = zone)
        assertEquals(2, records.size)
        assertEquals(RecentCrashRecord.Kind.NATIVE, records[0].kind)
        assertEquals(CrashAttribution.MODULE, records[0].attribution)
        assertEquals(2100, records[0].pid)

        assertEquals(RecentCrashRecord.Kind.NATIVE, records[1].kind)
        assertEquals(CrashAttribution.OTHER_MODULE_OR_APP, records[1].attribution)
        assertEquals("com.sevtinge.hyperceiler", records[1].suspectPackage)
        assertTrue(records[1].summary.contains("SIGABRT"))
    }

    @Test
    fun parse_unrelatedAppFilteredOutByWhitelist() {
        val log = """
            2026-12-26 12:22:00.000  7000  7000 E AndroidRuntime: FATAL EXCEPTION: main
            2026-12-26 12:22:00.000  7000  7000 E AndroidRuntime: Process: com.tencent.mm, PID: 7000
            2026-12-26 12:22:00.000  7000  7000 E AndroidRuntime: java.lang.RuntimeException: private
            2026-12-26 12:22:00.000  7000  7000 E AndroidRuntime: 	at com.tencent.mm.ui.Main.onCreate(Main.java:1)
        """.trimIndent()
        val allowed = CrashLogScanner.buildAllowedPackages(setOf("com.md3music.md3music", "com.android.settings", "android", "com.miui.aod"))
        assertTrue("com.md3music.md3music" in allowed)
        assertFalse("com.android.settings" in allowed)
        assertFalse("android" in allowed)
        assertFalse("com.miui.aod" in allowed)
        assertTrue(CrashLogScanner.parse(log, allowedPackages = allowed, nowMillis = nowMillis, zoneId = zone).isEmpty())
    }

    @Test
    fun read_fallsBackToThreadtimeAndRollsBackFutureYear() {
        val jan1 = LocalDateTime.of(2027, 1, 1, 0, 10, 0).atZone(zone).toInstant().toEpochMilli()
        val noYearLog = """
            12-31 23:55:00.000  2345  2345 E AndroidRuntime: FATAL EXCEPTION: main
            12-31 23:55:00.000  2345  2345 E AndroidRuntime: Process: com.android.systemui, PID: 2345
            12-31 23:55:00.000  2345  2345 E AndroidRuntime: java.lang.RuntimeException: eve crash
            12-31 23:55:00.000  2345  2345 E AndroidRuntime: 	at hle.a.b(SourceFile:1)
        """.trimIndent()
        val calls = mutableListOf<String>()
        val result = CrashLogScanner.read(
            nowMillis = jan1,
            zoneId = zone,
            commandRunner = { cmd ->
                calls += cmd
                if (cmd == CrashLogScanner.CMD_YEAR_THREADTIME) {
                    CrashShellResult(exitCode = 1, stdout = ByteArray(0), truncated = false)
                } else {
                    CrashShellResult(exitCode = 0, stdout = noYearLog.toByteArray(Charsets.UTF_8), truncated = false)
                }
            },
        )
        assertEquals(listOf(CrashLogScanner.CMD_YEAR_THREADTIME, CrashLogScanner.CMD_THREADTIME), calls)
        val record = (result as CrashLogReadResult.Ok).records.single()
        assertEquals("2026-12-31 23:55:00.000", record.timestampText)
        assertEquals(CrashAttribution.MODULE, record.attribution)
    }

    @Test
    fun tailBytesAndExportFormat_keepNewestEntriesWithinCap() {
        val input = "line-1\nline-2\nline-3\nline-4\n".toByteArray(Charsets.UTF_8)
        val (tail, truncated) = CrashLogScanner.readTailBytes(ByteArrayInputStream(input), maxBytes = 16)
        assertTrue(truncated)
        val decoded = CrashLogScanner.decodeTailText(tail, truncated)
        assertTrue(decoded.endsWith("line-4\n"))
        assertFalse(decoded.contains("line-1"))

        val older = RecentCrashRecord(
            kind = RecentCrashRecord.Kind.JAVA,
            processName = "com.android.systemui",
            pid = 1,
            timestampMillis = nowMillis - 10_000L,
            timestampText = "2026-12-26 12:29:50.000",
            summary = "old",
            stackLines = emptyList(),
            rawBlock = "OLD_BLOCK_" + "x".repeat(200),
            attribution = CrashAttribution.OTHER_MODULE_OR_APP,
            suspectPackage = "com.other.old",
        )
        val newer = RecentCrashRecord(
            kind = RecentCrashRecord.Kind.JAVA,
            processName = "com.android.systemui",
            pid = 2,
            timestampMillis = nowMillis - 1_000L,
            timestampText = "2026-12-26 12:29:59.000",
            summary = "new",
            stackLines = emptyList(),
            rawBlock = "NEW_BLOCK",
            attribution = CrashAttribution.MODULE,
        )
        val exported = CrashLogScanner.formatForExport(listOf(older, newer), maxChars = 220)
        assertTrue(exported.contains("NEW_BLOCK"))
        assertTrue(exported.contains("confirmedModule=true"))
        assertFalse(exported.contains("OLD_BLOCK_"))
    }
}
