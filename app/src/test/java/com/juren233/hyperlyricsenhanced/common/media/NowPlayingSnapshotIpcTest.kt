package com.juren233.hyperlyricsenhanced.common.media

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Binder
import android.os.Bundle
import android.os.ResultReceiver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 设置页与系统界面之间的当前播放订阅：请求与快照原样往返，封面缩小后再传，按内容认封面。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NowPlayingSnapshotIpcTest {
    private val snapshot = NowPlayingSnapshot(
        packageName = "com.example.player",
        isPlaying = true,
        title = "测试歌名",
        artist = "测试歌手",
        lyric = "测试歌词",
        translation = "测试翻译",
        roma = "tesuto",
        nextLyric = "测试下一句",
        coverKey = "key-1",
        nextSongTitle = "测试下一首歌名",
        nextSongArtist = "测试下一首歌手",
        isDuetSong = true,
        lyricAlignedRight = false,
        lyricGroupVocals = true,
        nextLyricAlignedRight = true,
        nextLyricGroupVocals = false,
        prevLyrics = listOf(
            NowPlayingLyricLine(
                text = "测试上一句",
                translation = "prev translation",
                roma = "prev roma",
                alignedRight = true,
                groupVocals = false,
            ),
        ),
        nextLyrics = listOf(
            NowPlayingLyricLine(
                text = "测试下一句",
                translation = "next translation",
                roma = "next roma",
                alignedRight = true,
                groupVocals = false,
            ),
            NowPlayingLyricLine(
                text = "测试下下句",
                translation = "next 2 translation",
                roma = "next 2 roma",
                alignedRight = false,
                groupVocals = true,
            ),
        ),
    )

    @Test
    fun legacyBundleWithoutDuetOrContextKeysDecodesSafelyWithDefaults() {
        val legacyBundle = Bundle().apply {
            putString("package", "com.example.player")
            putBoolean("playing", true)
            putString("title", "旧歌名")
            putString("lyric", "旧歌词")
        }
        val decoded = NowPlayingSnapshotIpc.decode(legacyBundle)!!
        assertEquals(false, decoded.isDuetSong)
        assertEquals(false, decoded.lyricAlignedRight)
        assertEquals(false, decoded.lyricGroupVocals)
        assertEquals(false, decoded.nextLyricAlignedRight)
        assertEquals(false, decoded.nextLyricGroupVocals)
        assertTrue(decoded.prevLyrics.isEmpty())
        assertTrue(decoded.nextLyrics.isEmpty())
    }

    private fun cover(width: Int, height: Int, color: Int = Color.RED) =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }

    @Test
    fun encodeDecodeKeepsEveryFieldAndTheHostToken() {
        val host = Binder()
        val bundle = NowPlayingSnapshotIpc.encode(snapshot, null, host)

        assertEquals(snapshot, NowPlayingSnapshotIpc.decode(bundle))
        assertSame(host, NowPlayingSnapshotIpc.hostToken(bundle))
    }

    @Test
    fun pushWithoutPlayerDecodesToNull() {
        assertNull(NowPlayingSnapshotIpc.decode(NowPlayingSnapshotIpc.encode(null, null, Binder())))
        assertNull(NowPlayingSnapshotIpc.decode(Bundle()))
    }

    @Test
    fun coverIsShrunkToAtMost256PixelsAndDecodes() {
        val jpeg = NowPlayingSnapshotIpc.compressCover(cover(1024, 512))
        assertNotNull(jpeg)
        val decoded = NowPlayingSnapshotIpc.decode(NowPlayingSnapshotIpc.encode(snapshot, jpeg, null))!!.cover!!

        assertEquals(NowPlayingSnapshotIpc.COVER_MAX_SIDE, decoded.width)
        assertEquals(NowPlayingSnapshotIpc.COVER_MAX_SIDE / 2, decoded.height)
    }

    @Test
    fun sameCoverPixelsInANewBitmapKeepTheSameFingerprint() {
        val first = NowPlayingSnapshotIpc.coverFingerprint(cover(300, 300))
        val again = NowPlayingSnapshotIpc.coverFingerprint(cover(300, 300))
        val other = NowPlayingSnapshotIpc.coverFingerprint(cover(300, 300, Color.BLUE))

        assertNotNull(first)
        assertEquals(first, again)
        assertNotEquals(first, other)
    }

    @Test
    fun subscribeAndUnsubscribeRequestsRoundTrip() {
        val token = Binder()
        val receiver = ResultReceiver(null)

        val subscribe = NowPlayingSnapshotIpc.parseRequest(NowPlayingSnapshotIpc.subscribeIntent(token, receiver, "key-1"))
        assertTrue(subscribe is NowPlayingSnapshotIpc.Request.Subscribe)
        subscribe as NowPlayingSnapshotIpc.Request.Subscribe
        assertSame(token, subscribe.token)
        assertEquals("key-1", subscribe.knownCoverKey)

        val unsubscribe = NowPlayingSnapshotIpc.parseRequest(NowPlayingSnapshotIpc.unsubscribeIntent(token))
        assertEquals(NowPlayingSnapshotIpc.Request.Unsubscribe(token), unsubscribe)
    }
}
