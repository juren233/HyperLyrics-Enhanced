/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LogExportEnvironmentTest {
    @Test
    fun `installing package takes precedence as the install source`() {
        assertEquals(
            "installer",
            selectInstallSourcePackage(
                installingPackageName = "installer",
                initiatingPackageName = "initiator",
                originatingPackageName = "originator",
            ),
        )
    }

    @Test
    fun `install source falls back through initiating and originating packages`() {
        assertEquals(
            "initiator",
            selectInstallSourcePackage(null, "initiator", "originator"),
        )
        assertEquals(
            "originator",
            selectInstallSourcePackage(null, " ", "originator"),
        )
        assertEquals(null, selectInstallSourcePackage(null, null, null))
    }

    @Test
    fun `plugin version shows name with code and falls back to code`() {
        assertEquals("1.0.14 (15)", formatPluginVersion("1.0.14", 15))
        assertEquals("15", formatPluginVersion(null, 15))
        assertEquals("15", formatPluginVersion("  ", 15))
    }

    private fun session(
        packageName: String,
        active: Boolean,
        state: String,
    ): String = buildString {
        appendLine("    Session $packageName (userId=0)")
        appendLine("      ownerPid=100, ownerUid=101, userId=0")
        appendLine("      package=$packageName")
        appendLine("      launchIntent=null")
        appendLine("      active=$active")
        appendLine("      state=$state")
    }

    private fun dump(
        sessions: List<String>,
        includeGlobalPriority: Boolean = true,
    ): String = buildString {
        appendLine("MEDIA SESSION SERVICE (dumpsys media_session)")
        appendLine()
        if (includeGlobalPriority) {
            appendLine("Global priority session is com.android.server.telecom/HeadsetMediaButton/1 (userId=0)")
            appendLine("  HeadsetMediaButton com.android.server.telecom/HeadsetMediaButton/1 (userId=0)")
            appendLine("    package=com.android.server.telecom")
            appendLine("    active=false")
            appendLine("    state=null")
        }
        appendLine("User Records:")
        appendLine("Record for full_user=0, profile_user=999")
        appendLine("  Media button session is com.apple.android.music/52 (userId=0)")
        appendLine("  Sessions Stack - have ${sessions.size} sessions:")
        sessions.forEach(::appendLine)
        appendLine("Audio playback (lastly played comes first)")
        appendLine("  uid=10361 packages=com.apple.android.music ")
        appendLine("Media session config:")
        appendLine("  media_session_temp_user_engaged_duration_ms: [cur: 600000, def: 600000]")
    }

    @Test
    fun `parse media session ignores global priority and returns playing session package`() {
        val output = dump(
            listOf(
                session("com.openai.chatgpt", active = false, state = "PlaybackState {state=STOPPED(1), position=0}"),
                session("com.apple.android.music", active = true, state = "PlaybackState {state=PLAYING(3), position=0}"),
            ),
        )
        assertEquals("com.apple.android.music", parseActiveMediaSessionPackage(output))
    }

    @Test
    fun `parse media session prefers playing over paused and buffering`() {
        val output = dump(
            listOf(
                session("com.netease.cloudmusic", active = true, state = "PlaybackState {state=PAUSED(2), position=10}"),
                session("com.tencent.qqmusic", active = true, state = "PlaybackState {state=BUFFERING(6), position=0}"),
                session("com.apple.android.music", active = true, state = "PlaybackState {state=PLAYING(3), position=20}"),
            ),
        )
        assertEquals("com.apple.android.music", parseActiveMediaSessionPackage(output))
    }

    @Test
    fun `parse media session falls back to buffering or paused when nothing is playing`() {
        val buffering = dump(
            listOf(
                session("com.netease.cloudmusic", active = true, state = "PlaybackState {state=PAUSED(2), position=10}"),
                session("com.apple.android.music", active = true, state = "PlaybackState {state=BUFFERING(6), position=0}"),
            ),
        )
        assertEquals("com.netease.cloudmusic", parseActiveMediaSessionPackage(buffering))

        val pausedOnly = dump(
            listOf(
                session("com.netease.cloudmusic", active = true, state = "PlaybackState {state=PAUSED(2), position=10}"),
            ),
        )
        assertEquals("com.netease.cloudmusic", parseActiveMediaSessionPackage(pausedOnly))
    }

    @Test
    fun `parse media session ignores active stopped or none sessions`() {
        val stopped = dump(
            listOf(
                session("com.ss.android.ugc.aweme", active = true, state = "PlaybackState {state=STOPPED(1), position=0}"),
                session("com.example.none", active = true, state = "PlaybackState {state=NONE(0), position=0}"),
                session("com.example.null", active = true, state = "null"),
            ),
        )
        assertNull(parseActiveMediaSessionPackage(stopped))
    }

    @Test
    fun `parse media session ignores inactive sessions and sections after sessions stack`() {
        val output = buildString {
            append(
                dump(
                    listOf(
                        session("com.apple.android.music", active = false, state = "PlaybackState {state=PLAYING(3), position=0}"),
                    ),
                ),
            )
            appendLine("  fake package=com.after.section")
            appendLine("  active=true")
            appendLine("  state=PlaybackState {state=PLAYING(3), position=0}")
        }
        assertNull(parseActiveMediaSessionPackage(output))
    }

    @Test
    fun `parse media session returns null for empty malformed or missing stack`() {
        assertNull(parseActiveMediaSessionPackage(""))
        assertNull(parseActiveMediaSessionPackage("MEDIA SESSION SERVICE (dumpsys media_session)\nGlobal priority session"))
        assertNull(parseActiveMediaSessionPackage("Sessions Stack - have 0 sessions:\nAudio playback"))
        assertNull(parseActiveMediaSessionPackage("Sessions Stack - have 1 sessions:\n    package=\n      active=true\n      state=PlaybackState {state=PLAYING(3)}"))
    }

    @Test
    fun `parse media session scans later user record sessions stacks`() {
        val output = buildString {
            appendLine("MEDIA SESSION SERVICE (dumpsys media_session)")
            appendLine("User Records:")
            appendLine("Record for full_user=0")
            appendLine("  Sessions Stack - have 0 sessions:")
            appendLine("Record for full_user=999")
            appendLine("  Sessions Stack - have 1 sessions:")
            append(session("com.luna.music", active = true, state = "PlaybackState {state=PLAYING(3), position=42}"))
            appendLine("Audio playback (lastly played comes first)")
        }
        assertEquals("com.luna.music", parseActiveMediaSessionPackage(output))
    }
}
