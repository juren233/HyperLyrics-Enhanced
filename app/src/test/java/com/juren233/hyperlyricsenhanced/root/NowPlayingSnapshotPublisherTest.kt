package com.juren233.hyperlyricsenhanced.root

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ResultReceiver
import com.juren233.hyperlyricsenhanced.common.media.NowPlayingSnapshot
import com.juren233.hyperlyricsenhanced.common.media.NowPlayingSnapshotIpc
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/**
 * 系统界面一侧的当前播放推送：没人订阅时不挂监听；订阅后立刻推一次，之后只在内容变了时推，
 * 连续变化合并成一次；封面只传一次；续订不重推；退订或租期过了就摘掉监听。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NowPlayingSnapshotPublisherTest {
    private var clock = 1_000L
    private var current: NowPlayingSnapshot? = snapshot("第一句")
    private val cover = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
    /** 透明底上一块白色：岛上「应用 logo」用的单色剪影。 */
    private val logo = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply {
        eraseColor(Color.TRANSPARENT)
        for (x in 8 until 24) for (y in 8 until 24) setPixel(x, y, Color.WHITE)
    }
    private var captures = 0
    private var alive = true

    private val publisher = NowPlayingSnapshotPublisher(
        isAlive = { alive },
        capture = { captures++; current?.let { NowPlayingCapture(it, cover, logo) } },
        now = { clock },
        workerFactory = { Handler(Looper.getMainLooper()) },
    )
    private val context = RuntimeEnvironment.getApplication()
    private val pushes = mutableListOf<Bundle>()
    private val receiver = object : ResultReceiver(null) {
        override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
            if (resultCode == NowPlayingSnapshotIpc.RESULT_SNAPSHOT && resultData != null) pushes += resultData
        }
    }
    private val token = Binder()

    @After
    fun tearDown() {
        publisher.handle(context, NowPlayingSnapshotIpc.Request.Unsubscribe(token), -1)
        LyriconDataBridge.clearState()
    }

    private fun snapshot(lyric: String, playing: Boolean = true) = NowPlayingSnapshot(
        packageName = "com.example.player",
        isPlaying = playing,
        title = "测试歌名",
        artist = "测试歌手",
        lyric = lyric,
        translation = "",
        roma = "",
        nextLyric = "",
        coverKey = "com.example.player#cover",
        logoKey = "com.example.player#logo",
        hasLogo = true,
    )

    private fun subscribe() =
        publisher.handle(context, NowPlayingSnapshotIpc.Request.Subscribe(token, receiver, null), -1)

    /** 模拟系统界面里的一次显示变化，走真实的 [LyriconDataBridge] 通知路径。 */
    private fun displayChanged() = LyriconDataBridge.updatePlaybackState(true)

    private fun settle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(NowPlayingSnapshotPublisher.COALESCE_MS + 10))

    @Test
    fun nothingIsWatchedOrReadUntilSomeoneSubscribes() {
        displayChanged()
        settle()

        assertFalse(publisher.isListening)
        assertEquals(0, captures)
        assertTrue(pushes.isEmpty())
    }

    @Test
    fun subscribingPushesTheCurrentSongWithItsCoverOnce() {
        subscribe()

        assertTrue(publisher.isListening)
        assertEquals(1, pushes.size)
        val first = NowPlayingSnapshotIpc.decode(pushes.single())!!
        assertEquals("第一句", first.lyric)
        assertNotNull(first.cover)
        assertNotNull(NowPlayingSnapshotIpc.hostToken(pushes.single()))
    }

    @Test
    fun theIslandAppLogoIsPushedOnceWithItsTransparency() {
        subscribe()

        val first = NowPlayingSnapshotIpc.decode(pushes.single())!!
        assertTrue(first.hasLogo)
        assertNotNull(first.logo)
        val pushedLogo = first.logo!!
        assertEquals(Color.TRANSPARENT, pushedLogo.getPixel(0, 0))
        assertEquals(Color.WHITE, pushedLogo.getPixel(pushedLogo.width / 2, pushedLogo.height / 2))

        current = snapshot("第二句")
        displayChanged()
        settle()

        val second = NowPlayingSnapshotIpc.decode(pushes.last())!!
        assertEquals("第二句", second.lyric)
        assertNull(second.logo)
        assertTrue(second.hasLogo)
    }

    @Test
    fun onlyChangedContentIsPushedAndBurstsAreMerged() {
        subscribe()

        // 内容没变：读一次，不推。
        displayChanged()
        settle()
        assertEquals(1, pushes.size)

        // 一串变化合并成一次读取、一次推送；同一张封面不再传。
        current = snapshot("第二句")
        repeat(5) { displayChanged() }
        val capturesBefore = captures
        settle()
        assertEquals(capturesBefore + 1, captures)
        assertEquals(2, pushes.size)
        val second = NowPlayingSnapshotIpc.decode(pushes.last())!!
        assertEquals("第二句", second.lyric)
        assertNull(second.cover)

        // 暂停也算变化。
        current = snapshot("第二句", playing = false)
        displayChanged()
        settle()
        assertEquals(3, pushes.size)
        assertFalse(NowPlayingSnapshotIpc.decode(pushes.last())!!.isPlaying)

        // 播放器没了：推一个空快照，预览回到示例。
        current = null
        displayChanged()
        settle()
        assertEquals(4, pushes.size)
        assertNull(NowPlayingSnapshotIpc.decode(pushes.last()))
    }

    @Test
    fun renewingDoesNotPushAgain() {
        subscribe()
        subscribe()
        settle()

        assertEquals(1, pushes.size)
        assertEquals(1, publisher.subscriberCount)
    }

    @Test
    fun unsubscribingStopsWatching() {
        subscribe()
        publisher.handle(context, NowPlayingSnapshotIpc.Request.Unsubscribe(token), -1)

        current = snapshot("第二句")
        displayChanged()
        settle()
        assertFalse(publisher.isListening)
        assertEquals(0, publisher.subscriberCount)
        assertEquals(1, pushes.size)
    }

    @Test
    fun expiredLeaseIsDroppedWithoutRenewal() {
        subscribe()

        clock += NowPlayingSnapshotIpc.LEASE_MS + 1
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(NowPlayingSnapshotIpc.LEASE_MS + 2))

        assertEquals(0, publisher.subscriberCount)
        assertFalse(publisher.isListening)
    }

    @Test
    fun retiredHookIgnoresSubscriptions() {
        alive = false
        subscribe()

        assertEquals(0, publisher.subscriberCount)
        assertTrue(pushes.isEmpty())
    }
}
