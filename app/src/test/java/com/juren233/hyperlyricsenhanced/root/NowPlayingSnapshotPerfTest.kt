/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ResultReceiver
import com.juren233.hyperlyricsenhanced.common.media.MediaMetadataHelper
import com.juren233.hyperlyricsenhanced.common.media.NowPlayingSnapshotIpc
import com.juren233.hyperlyricsenhanced.lyric.model.Song
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NowPlayingSnapshotPerfTest {

    private var session: MediaSession? = null

    @After
    fun tearDown() {
        session?.release()
        session = null
        NowPlayingSnapshotCapture.clearCache()
        LyriconDataBridge.clearState()
        MediaMetadataHelper.clearArtworkResolution()
    }

    @Test
    fun stopListeningClearsLastFingerprintSourceReference() {
        val app = RuntimeEnvironment.getApplication()
        val cover = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val metadata = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, "测试歌")
            .putString(MediaMetadata.METADATA_KEY_ARTIST, "测试歌手")
            .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, cover)
            .build()
        val playbackState = PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 0L, 1f).build()
        val mediaSession = MediaSession(app, "SnapshotPerfSession").also { session = it }
        mediaSession.setMetadata(metadata)
        mediaSession.setPlaybackState(playbackState)
        val controllerShadow = shadowOf(mediaSession.controller)
        controllerShadow.setPackageName(app.packageName)
        controllerShadow.setMetadata(metadata)
        controllerShadow.setPlaybackState(playbackState)
        val manager = app.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        shadowOf(manager).addController(mediaSession.controller)

        LyriconDataBridge.activePackageName = app.packageName
        LyriconDataBridge.updateSong(Song(name = "测试歌", artist = "测试歌手"))

        val publisher = NowPlayingSnapshotPublisher(
            isAlive = { true },
            capture = { ctx -> NowPlayingSnapshotCapture.capture(ctx) },
            now = { 1_000L },
            workerFactory = { Handler(Looper.getMainLooper()) },
        )
        val token = Binder()
        val receiver = ResultReceiver(null)
        publisher.handle(
            app,
            NowPlayingSnapshotIpc.Request.Subscribe(token, receiver, null),
            android.os.Process.myUid(),
        )
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))

        assertTrue(publisher.isListening)
        assertSame(
            "订阅期间 capture 后应缓存封面指纹源对象",
            cover,
            NowPlayingSnapshotCapture.currentFingerprintSourceForTest(),
        )

        publisher.handle(
            app,
            NowPlayingSnapshotIpc.Request.Unsubscribe(token),
            android.os.Process.myUid(),
        )
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
        assertFalse(publisher.isListening)
        assertNull(
            "退订 stopListening() 必须清空 lastFingerprintSource",
            NowPlayingSnapshotCapture.currentFingerprintSourceForTest(),
        )
        cover.recycle()
    }

    @Test
    fun publisherCachesExpectedUidAcrossRepeatedSubscribeAndUnsubscribe() {
        val baseApp = RuntimeEnvironment.getApplication()
        val uidLookups = AtomicInteger(0)
        val myUid = android.os.Process.myUid()
        val publisher = NowPlayingSnapshotPublisher(
            isAlive = { true },
            capture = { null },
            now = { 1_000L },
            lookupExpectedUid = {
                uidLookups.incrementAndGet()
                myUid
            },
            workerFactory = { Handler(Looper.getMainLooper()) },
        )
        val token = Binder()
        val receiver = object : ResultReceiver(null) {
            override fun onReceiveResult(resultCode: Int, resultData: Bundle?) = Unit
        }

        repeat(3) {
            publisher.handle(
                baseApp,
                NowPlayingSnapshotIpc.Request.Subscribe(token, receiver, null),
                myUid,
            )
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
        }
        publisher.handle(
            baseApp,
            NowPlayingSnapshotIpc.Request.Unsubscribe(token),
            myUid,
        )
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))

        assertEquals("expectedUid 应该在首次解析后被缓存复用", 1, uidLookups.get())
    }
}
