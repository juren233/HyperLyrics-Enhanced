/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying

import android.app.Application
import com.juren233.hyperlyricsenhanced.common.media.NowPlayingSnapshotIpc
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NowPlayingPreviewRepositoryPerfTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        shadowOf(app).clearBroadcastIntents()
    }

    private fun countSubscribes(): Int =
        shadowOf(app).broadcastIntents.count {
            it.action == NowPlayingSnapshotIpc.ACTION &&
                NowPlayingSnapshotIpc.parseRequest(it) is NowPlayingSnapshotIpc.Request.Subscribe
        }

    private fun countUnsubscribes(): Int =
        shadowOf(app).broadcastIntents.count {
            it.action == NowPlayingSnapshotIpc.ACTION &&
                NowPlayingSnapshotIpc.parseRequest(it) is NowPlayingSnapshotIpc.Request.Unsubscribe
        }

    private fun waitForCondition(timeoutMs: Long = 3_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
        }
    }

    @Test
    fun concurrentCollectorsShareSingleSystemUiSubscription() = runBlocking {
        val flow = NowPlayingPreviewRepository.snapshots(app)

        val collector1 = launch(start = CoroutineStart.UNDISPATCHED) {
            flow.collect { }
        }
        waitForCondition { countSubscribes() >= 1 }
        assertEquals(1, countSubscribes())

        val collector2 = launch(start = CoroutineStart.UNDISPATCHED) {
            flow.collect { }
        }
        Thread.sleep(60)
        assertEquals(
            "多个预览并存时只应向 SystemUI 发送一份订阅",
            1,
            countSubscribes(),
        )
        assertEquals(0, countUnsubscribes())

        collector1.cancelAndJoin()
        Thread.sleep(60)
        assertEquals(
            "还有预览在收集时不应退订",
            0,
            countUnsubscribes(),
        )

        collector2.cancelAndJoin()
        waitForCondition { countUnsubscribes() >= 1 }
        assertEquals(1, countUnsubscribes())
    }
}
