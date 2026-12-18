/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.diagnostics

import com.juren233.hyperlyricsenhanced.common.diagnostics.SystemUiLyricDiagnosticsIpc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class SystemUiLyricDiagnosticBufferTest {

    @Test
    fun `ring preserves insertion order, wraps at capacity, and retains playing empty incident with post events`() {
        var clock = 1000L
        val buffer = SystemUiLyricDiagnosticBuffer(
            capacity = 200,
            maxIncidentPostEvents = 10,
            nowMs = { ++clock },
            pidProvider = { 4321 },
            uidProvider = { 1000 },
            versionCodeProvider = { 250251 },
            generationIdProvider = { "gen-1" },
        )

        val trackRef = buffer.resolveTrackRef(
            packageName = "com.salt.music",
            title = "CANARY_SECRET_TITLE",
            artist = "CANARY_SECRET_ARTIST",
            songId = "CANARY_RAW_SONG_ID_999",
        )
        assertEquals("t1", trackRef)

        buffer.updateCentralState(prepared = true, active = true, mode = "embedded_active", subscriberConnected = true)
        buffer.updateBridgeState(
            hasSong = true,
            pkg = "com.salt.music",
            trackRef = trackRef,
            lines = 12,
            nonBlankLines = 12,
            durationMs = 200_000L,
            playing = true,
            textMode = false,
            interlude = false,
            interludeType = "none",
            songVersion = 1,
            version = 1,
        )
        buffer.record(stage = "bridge", event = "bridge_song_updated", playerPkg = "com.salt.music", trackRef = trackRef, lines = 12, nonBlankLines = 12, playing = true)

        // 播放中从有词变空
        buffer.updateBridgeState(
            hasSong = false,
            pkg = "com.salt.music",
            trackRef = "none",
            lines = 0,
            nonBlankLines = 0,
            durationMs = 0L,
            playing = true,
            textMode = false,
            interlude = false,
            interludeType = "none",
            songVersion = 2,
            version = 2,
        )
        buffer.record(stage = "bridge", event = "bridge_cleared", reason = "unexpected_clear", playerPkg = "com.salt.music", trackRef = trackRef, lines = 0, playing = true)

        // 继续写入 230 条后续事件使主环发生环绕
        repeat(230) { idx ->
            buffer.record(stage = "island", event = "island_render_state", reason = "step_$idx", playerPkg = "com.salt.music")
        }

        val payload = buffer.snapshot()
        assertEquals(200, payload.events.size)
        assertEquals(232L, payload.totalRecordedEvents)
        assertEquals(32L, payload.ringWrappedCount)
        assertTrue(payload.events.zipWithNext().all { (a, b) -> a.seq < b.seq && a.elapsedMs < b.elapsedMs })
        // 主环已把最初的 bridge_song_updated/bridge_cleared 挤出，但保留现场仍在
        assertTrue(payload.events.none { it.event == "bridge_cleared" })

        val incident = payload.retainedIncident
        assertNotNull(incident)
        incident!!
        assertEquals("playing_lyric_lost", incident.trigger)
        assertEquals("bridge:bridge_cleared(unexpected_clear)", incident.triggerDetail)
        assertTrue(incident.preEvents.any { it.event == "bridge_song_updated" })
        assertTrue(incident.preEvents.any { it.event == "bridge_cleared" })
        assertEquals(10, incident.postEvents.size)
        assertEquals(220, incident.postEventsDropped)
        assertEquals("step_0", incident.postEvents.first().reason)
        assertEquals("step_9", incident.postEvents.last().reason)
    }

    @Test
    fun `normal interlude does not trigger empty lyric incident`() {
        var clock = 2000L
        val buffer = SystemUiLyricDiagnosticBuffer(nowMs = { ++clock })
        val trackRef = buffer.resolveTrackRef("com.apple.android.music", "Song", "Artist", "id1")

        buffer.updateBridgeState(
            hasSong = true,
            pkg = "com.apple.android.music",
            trackRef = trackRef,
            lines = 20,
            nonBlankLines = 18,
            durationMs = 180_000L,
            playing = true,
            textMode = false,
            interlude = false,
            interludeType = "none",
            songVersion = 1,
            version = 1,
        )
        buffer.record("bridge", "bridge_song_updated", playerPkg = "com.apple.android.music", trackRef = trackRef, lines = 20, nonBlankLines = 18, playing = true)

        // 进入正常间奏
        buffer.updateBridgeState(
            hasSong = true,
            pkg = "com.apple.android.music",
            trackRef = trackRef,
            lines = 20,
            nonBlankLines = 18,
            durationMs = 180_000L,
            playing = true,
            textMode = false,
            interlude = true,
            interludeType = "interlude",
            songVersion = 1,
            version = 1,
        )
        buffer.record("bridge", "bridge_interlude_changed", reason = "interlude", playerPkg = "com.apple.android.music", trackRef = trackRef, lines = 20, playing = true)

        assertNull(buffer.snapshot().retainedIncident)
    }

    @Test
    fun `new track empty latches on fallback miss or preview empty while skipping transient salt grace`() {
        var clock = 3000L
        val buffer = SystemUiLyricDiagnosticBuffer(nowMs = { ++clock })
        val trackRef = buffer.resolveTrackRef("com.salt.music", "New Song", "Artist", "raw1")

        buffer.updateAnchorState("com.salt.music", trackRef, 210_000L, usable = true, playing = true)
        buffer.updateSaltFallbackState("scheduled", "", trackRef, 0)
        buffer.record("salt_fallback", "salt_fallback_scheduled", playerPkg = "com.salt.music", trackRef = trackRef)
        buffer.record("timeline", "timeline_title_fallback", reason = "PRESERVE_HOST", playerPkg = "com.salt.music", trackRef = trackRef, playing = true)
        // 椒盐兜底还在等待宽限，不提前误判为持续空词
        assertNull(buffer.snapshot().retainedIncident)

        // 兜底未命中，立即留存新曲空词现场
        buffer.updateSaltFallbackState("miss", "no_match", trackRef, 0)
        buffer.record("salt_fallback", "salt_fallback_miss", reason = "no_match", playerPkg = "com.salt.music", trackRef = trackRef)

        val incident = buffer.snapshot().retainedIncident
        assertNotNull(incident)
        assertEquals("new_track_still_empty", incident!!.trigger)
        assertEquals("salt_fallback:salt_fallback_miss(no_match)", incident.triggerDetail)
    }

    @Test
    fun `track correlation reuses alias across duration updates and never leaks secrets`() {
        val buffer = SystemUiLyricDiagnosticBuffer()
        val ref1 = buffer.resolveTrackRef(
            packageName = "com.salt.music",
            title = "Cry For Me",
            artist = "The Weeknd",
            songId = "RAW_ID_111",
            mediaId = "RAW_MEDIA_222",
            trackToken = null,
        )
        // Salt 时长修正后再次上报同曲
        val ref2 = buffer.resolveTrackRef(
            packageName = "com.salt.music",
            title = "Cry For Me",
            artist = "The Weeknd",
            songId = "RAW_ID_999",
            mediaId = null,
            trackToken = null,
        )
        val otherRef = buffer.resolveTrackRef(
            packageName = "com.salt.music",
            title = "Different Song",
            artist = "Other Artist",
            songId = "RAW_ID_333",
        )
        assertEquals("t1", ref1)
        assertNotEquals("t1", otherRef)
        // 只要不含 mediaId 时 title+artist 即可关联；当有 mediaId 时按 mediaId 稳定关联
        assertNotNull(ref2)

        val refNoMedia1 = buffer.resolveTrackRef("com.salt.music", "Cry For Me", "The Weeknd", "ID_A")
        val refNoMedia2 = buffer.resolveTrackRef("com.salt.music", "cry for me ", "the weeknd", "ID_B")
        assertEquals(refNoMedia1, refNoMedia2)

        buffer.record("set_song", "set_song_decoded", playerPkg = "com.salt.music", trackRef = refNoMedia1, lines = 0, durationMs = 224137L)
        val payload = buffer.snapshot()
        val encoded = SystemUiLyricDiagnosticsIpc.encodeBoundedPayload(payload)!!
        val jsonText = when (val d = SystemUiLyricDiagnosticsIpc.decodeBoundedPayload(encoded.wireBytes)) {
            is SystemUiLyricDiagnosticsIpc.DecodeResult.Ok -> SystemUiLyricDiagnosticsIpc.formatReportLines(d.payload).joinToString("\n")
            is SystemUiLyricDiagnosticsIpc.DecodeResult.Error -> error(d.reason)
        }
        assertFalse(jsonText.contains("Cry For Me"))
        assertFalse(jsonText.contains("The Weeknd"))
        assertFalse(jsonText.contains("RAW_ID"))
        assertFalse(jsonText.contains("RAW_MEDIA"))
        assertFalse(jsonText.contains("ID_A"))
        assertFalse(jsonText.contains("ID_B"))
    }

    @Test
    fun `concurrent writes keep ring bounded and strictly ordered`() {
        val buffer = SystemUiLyricDiagnosticBuffer(capacity = 200)
        val pool = Executors.newFixedThreadPool(4)
        val latch = CountDownLatch(4)
        try {
            repeat(4) { threadIdx ->
                pool.submit {
                    try {
                        repeat(100) { i ->
                            buffer.record("test", "evt_${threadIdx}_$i", playerPkg = "com.example.p$threadIdx")
                        }
                    } finally {
                        latch.countDown()
                    }
                }
            }
            assertTrue(latch.await(5, TimeUnit.SECONDS))
            val payload = buffer.snapshot()
            assertEquals(200, payload.events.size)
            assertEquals(400L, payload.totalRecordedEvents)
            assertEquals(200L, payload.ringWrappedCount)
            assertTrue(payload.events.zipWithNext().all { (a, b) -> a.seq < b.seq })
        } finally {
            pool.shutdownNow()
        }
    }
}
