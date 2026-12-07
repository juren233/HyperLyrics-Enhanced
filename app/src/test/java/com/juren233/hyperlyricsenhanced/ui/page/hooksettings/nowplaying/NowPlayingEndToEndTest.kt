package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying

import android.content.Context
import android.content.IntentFilter
import android.os.Looper
import com.juren233.hyperlyricsenhanced.common.media.NowPlayingSnapshot
import com.juren233.hyperlyricsenhanced.common.media.NowPlayingSnapshotIpc
import com.juren233.hyperlyricsenhanced.root.LyriconDataBridge
import com.juren233.hyperlyricsenhanced.root.NowPlayingSnapshotPublisher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration
import android.os.Bundle
import android.os.ResultReceiver
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.RealObject
import org.robolectric.util.ReflectionHelpers

/**
 * Robolectric 自带的 ResultReceiver 影子把 send() 直接转给收到的那个对象自己的 onReceiveResult，
 * 跨进程拷贝出来的接收者因此收不到。这里按系统源码的行为转发：本地对象直接回调，拷贝转给原接收者。
 */
@Implements(ResultReceiver::class)
class ForwardingResultReceiverShadow {
    @RealObject
    private lateinit var real: ResultReceiver

    @Implementation
    protected fun send(resultCode: Int, resultData: Bundle?) {
        if (ReflectionHelpers.getField<Boolean>(real, "mLocal")) {
            ReflectionHelpers.callInstanceMethod<Any>(
                real,
                "onReceiveResult",
                ReflectionHelpers.ClassParameter.from(Int::class.javaPrimitiveType, resultCode),
                ReflectionHelpers.ClassParameter.from(Bundle::class.java, resultData),
            )
        } else {
            val remote = ReflectionHelpers.getField<Any?>(real, "mReceiver") ?: return
            remote.javaClass.getMethod("send", Int::class.javaPrimitiveType, Bundle::class.java).invoke(remote, resultCode, resultData)
        }
    }
}

/** 整条链路：设置页订阅 → 广播到系统界面的接收器 → 读真实的 LyriconDataBridge → 推回设置页。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], shadows = [ForwardingResultReceiverShadow::class])
class NowPlayingEndToEndTest {
    private val app = RuntimeEnvironment.getApplication()
    private val publisher = NowPlayingSnapshotPublisher(isAlive = { true })
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    @After
    fun tearDown() {
        scope.cancel()
        app.unregisterReceiver(publisher.receiver)
        publisher.release()
        LyriconDataBridge.clearState()
    }

    @Test
    fun settingsPageReceivesWhatSystemUiIsShowing() {
        app.registerReceiver(
            publisher.receiver,
            IntentFilter(NowPlayingSnapshotIpc.ACTION),
            NowPlayingSnapshotIpc.PERMISSION,
            null,
            Context.RECEIVER_EXPORTED,
        )
        shadowOf(app).grantPermissions(NowPlayingSnapshotIpc.PERMISSION)
        LyriconDataBridge.updateLyricPackage("com.example.player")
        LyriconDataBridge.updatePlaybackState(true)
        LyriconDataBridge.updateLyric("正在唱的这一句")

        val received = mutableListOf<NowPlayingSnapshot?>()
        scope.launch { NowPlayingPreviewRepository.snapshots(app).collect { received += it } }
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            Thread.sleep(50)
        }
        assertEquals("正在唱的这一句", received.lastOrNull()?.lyric)

        LyriconDataBridge.updateLyric("下一句来了")
        repeat(20) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            Thread.sleep(50)
        }
        assertEquals("下一句来了", received.lastOrNull()?.lyric)
    }
}
