/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.timeline

import android.app.Application
import android.os.Handler
import android.os.Looper
import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.model.Song
import com.juren233.hyperlyricsenhanced.lyric.source.LyricSink
import com.juren233.hyperlyricsenhanced.lyric.source.TimelineContent
import com.juren233.hyperlyricsenhanced.root.source.MediaSessionOnlineFallbackPolicy
import com.juren233.hyperlyricsenhanced.timeline.model.TrackIdentity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LocalTimelineDriverPendingStopTest {

    private class RecordingSink : LyricSink {
        val songs = mutableListOf<Song?>()
        override fun onSongChanged(song: Any?) {
            songs += song as? Song
        }
        override fun onLyricLine(line: Any?) = Unit
        override fun onPlainText(text: String?) = Unit
        override fun onStop() = Unit
        override fun onMetadata(title: String?, artist: String?, album: String?, publisher: String?) = Unit
        override fun onPlaybackStateChanged(isPlaying: Boolean) = Unit
        override fun onPositionChanged(position: Long) = Unit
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
    fun `onStop clears pending content belonging to active primary source before track arrives`() {
        val trackA = TrackIdentity("com.test.player", "m1", "SongA", "Artist", "Album", 100_000L)
        val trackB = TrackIdentity("com.test.player", "m2", "SongB", "Artist", "Album", 120_000L)
        val pendingB = TimelineContent(
            sourceId = "lyricinfo",
            track = trackB,
            song = Song(
                name = "SongB",
                artist = "Artist",
                lyrics = listOf(RichLyricLine(begin = 1000L, end = 4000L, text = "B line")),
            ),
            strictIdentity = true,
        )

        driver.onSourceSelected("lyricinfo")
        driver.onTrackChanged(trackA)
        shadowOf(Looper.getMainLooper()).idle()

        // B 的完整歌词早于锚点到达 -> 写入 pendingContent
        driver.onTimelineContent(pendingB)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(pendingB, readField("pendingContent"))

        // 主来源撤销 -> 清理归属自己的 pendingContent
        driver.onStop()
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(readField("pendingContent"))

        // 锚点切到 B 时不应把已撤销内容重新上屏
        sink.songs.clear()
        driver.onTrackChanged(trackB)
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(sink.songs.lastOrNull())
    }

    @Test
    fun `onStop does not clear pending content belonging to online fallback source`() {
        val trackB = TrackIdentity("com.test.player", "m2", "SongB", "Artist", "Album", 120_000L)
        val fallbackPending = TimelineContent(
            sourceId = MediaSessionOnlineFallbackPolicy.SOURCE_ID,
            track = trackB,
            song = Song(
                name = "SongB",
                artist = "Artist",
                lyrics = listOf(RichLyricLine(begin = 1000L, end = 4000L, text = "Fallback B")),
            ),
        )

        driver.onSourceSelected("lyricinfo")
        setField("pendingContent", fallbackPending)
        driver.onStop()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(fallbackPending, readField("pendingContent"))
    }

    private fun readField(name: String): Any? =
        LocalTimelineDriver::class.java.getDeclaredField(name).apply { isAccessible = true }.get(driver)

    private fun setField(name: String, value: Any?) {
        LocalTimelineDriver::class.java.getDeclaredField(name).apply { isAccessible = true }.set(driver, value)
    }
}
