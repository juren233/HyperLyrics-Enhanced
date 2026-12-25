/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.timeline

import android.app.Application
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.juren233.hyperlyricsenhanced.lyric.source.LyricSink
import com.juren233.hyperlyricsenhanced.timeline.model.TrackIdentity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LocalTimelineDriverScreenSuspensionTest {

    private class RecordingSink : LyricSink {
        var playing = false
        var positionCalls = 0
        var lastPosition = -1L
        override fun onSongChanged(song: Any?) = Unit
        override fun onLyricLine(line: Any?) = Unit
        override fun onPlainText(text: String?) = Unit
        override fun onStop() {
            playing = false
        }
        override fun onMetadata(title: String?, artist: String?, album: String?, publisher: String?) = Unit
        override fun onPlaybackStateChanged(isPlaying: Boolean) {
            playing = isPlaying
        }
        override fun currentPlaybackState(): Boolean = playing
        override fun onPositionChanged(position: Long) {
            positionCalls++
            lastPosition = position
        }
        override fun onSeekTo(position: Long) {
            positionCalls++
            lastPosition = position
        }
    }

    private lateinit var driver: LocalTimelineDriver
    private lateinit var sink: RecordingSink
    private lateinit var anchor: SystemMediaPlaybackAnchor

    @Before
    fun setUp() {
        val app = RuntimeEnvironment.getApplication() as Application
        anchor = SystemMediaPlaybackAnchor(app)
        sink = RecordingSink()
        driver = LocalTimelineDriver(
            anchor = anchor,
            renderSink = sink,
            mainHandler = Handler(Looper.getMainLooper()),
        )
    }

    @After
    fun tearDown() {
        driver.stop()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `setScreenSuspended pauses position loop while retaining state and immediately dispatches on wake`() {
        val track = TrackIdentity(
            packageName = "com.example.music",
            title = "Track",
            artist = "Artist",
            album = "Album",
            mediaId = "m1",
            durationMs = 180_000L,
        )
        val now = SystemClock.elapsedRealtime()
        val anchorSnapshot = SystemMediaPlaybackAnchor.Anchor(
            positionMs = 12_345L,
            elapsedRealtimeMs = now,
            speed = 1f,
            isPlaying = true,
            stateUpdatedAtMs = now,
        )
        SystemMediaPlaybackAnchor::class.java.getDeclaredField("currentTrack").apply {
            isAccessible = true
            set(anchor, track)
        }
        SystemMediaPlaybackAnchor::class.java.getDeclaredField("currentAnchor").apply {
            isAccessible = true
            set(anchor, anchorSnapshot)
        }

        val cls = LocalTimelineDriver::class.java
        cls.getDeclaredField("appliedTrackKey").apply {
            isAccessible = true
            set(driver, track.normalizedKey())
        }
        cls.getDeclaredField("appliedPackageName").apply {
            isAccessible = true
            set(driver, track.packageName)
        }
        cls.getDeclaredField("renderedPlaying").apply {
            isAccessible = true
            set(driver, true)
        }
        cls.getDeclaredField("anchorPlaying").apply {
            isAccessible = true
            setBoolean(driver, true)
        }
        sink.playing = true

        // 亮屏播放态启动位置循环
        cls.getDeclaredMethod("startPositionLoop").apply {
            isAccessible = true
            invoke(driver)
        }
        assertTrue("Expected position loop active while interactive and playing", driver.isPositionLoopActiveForTest)

        // 息屏无 AOD：挂起位置循环，但保留曲目与播放状态
        driver.setScreenSuspended(true)
        assertTrue(driver.isScreenSuspendedForTest)
        assertFalse("Expected position loop stopped while screen suspended", driver.isPositionLoopActiveForTest)
        assertEquals(track.normalizedKey(), LocalTimelineDriver.appliedTrackKeyForDiag)
        assertTrue(driver.currentPlaybackState())

        // 重复 suspend 幂等
        driver.setScreenSuspended(true)
        assertFalse(driver.isPositionLoopActiveForTest)

        // 亮屏或进入 AOD：立即同步一次最新位置并重启位置循环
        val callsBeforeWake = sink.positionCalls
        driver.setScreenSuspended(false)
        assertFalse(driver.isScreenSuspendedForTest)
        assertTrue("Expected immediate position dispatch on wake", sink.positionCalls > callsBeforeWake)
        assertTrue("Expected woken position >= anchor position", sink.lastPosition >= 12_345L)
        assertTrue("Expected position loop resumed on wake", driver.isPositionLoopActiveForTest)
    }
}
