package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Binder
import com.juren233.hyperlyricsenhanced.common.media.NowPlayingSnapshot
import com.juren233.hyperlyricsenhanced.common.media.NowPlayingSnapshotIpc
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 设置页收推送：封面只随换封面那次推送传来，之后的推送沿用上一张；换了封面就不再沿用。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PushTrackerTest {
    private val received = mutableListOf<NowPlayingSnapshot?>()
    private val tracker = PushTracker(onSnapshot = { received += it }, onHostDied = {})
    private val host = Binder()

    private fun snapshot(lyric: String, coverKey: String) = NowPlayingSnapshot(
        packageName = "com.example.player",
        isPlaying = true,
        title = "测试歌名",
        artist = "测试歌手",
        lyric = lyric,
        translation = "",
        roma = "",
        nextLyric = "",
        coverKey = coverKey,
    )

    private fun jpeg() = NowPlayingSnapshotIpc.compressCover(
        Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) },
    )

    @Test
    fun coverIsKeptAcrossLaterPushesOfTheSameCover() {
        tracker.accept(NowPlayingSnapshotIpc.encode(snapshot("第一句", "a"), jpeg(), host))
        tracker.accept(NowPlayingSnapshotIpc.encode(snapshot("第二句", "a"), null, host))

        val first = received[0]!!.cover
        assertNotNull(first)
        assertSame(first, received[1]!!.cover)
        assertEquals("第二句", received[1]!!.lyric)
        assertEquals("a", tracker.coverKey)
    }

    @Test
    fun newCoverWithoutImageDoesNotReuseTheOldOne() {
        tracker.accept(NowPlayingSnapshotIpc.encode(snapshot("第一句", "a"), jpeg(), host))
        tracker.accept(NowPlayingSnapshotIpc.encode(snapshot("第一句", "b"), null, host))

        assertNull(received[1]!!.cover)
    }

    @Test
    fun emptyPushMeansNothingPlaying() {
        tracker.accept(NowPlayingSnapshotIpc.encode(null, null, host))

        assertEquals(listOf<NowPlayingSnapshot?>(null), received)
    }
}
