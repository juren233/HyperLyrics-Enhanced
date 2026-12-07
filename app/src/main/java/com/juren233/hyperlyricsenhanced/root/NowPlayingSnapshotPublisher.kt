/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.ResultReceiver
import android.os.SystemClock
import com.juren233.hyperlyricsenhanced.common.coroutines.ModuleThreads
import com.juren233.hyperlyricsenhanced.common.media.MediaMetadataHelper
import com.juren233.hyperlyricsenhanced.common.media.NowPlayingSnapshot
import com.juren233.hyperlyricsenhanced.common.media.NowPlayingSnapshotIpc
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger

/**
 * 系统界面一侧：设置页预览订阅当前播放时，内容变了才推一份 [NowPlayingSnapshot]。
 *
 * - 没有订阅者时不挂任何监听、不跑任何任务；工作线程在第一次有人订阅时才建，之后空闲挂着（不占 CPU），热重载时退出。
 * - 广播接收器只做「把请求丢给工作线程」，读快照、比对、压封面、回推全在工作线程上做，不占系统界面主线程。
 * - 变化来源：[LyriconDataBridge] 的显示变化（换歌、换句、播放/暂停、换播放器、清空）和
 *   [MediaMetadataHelper] 的会话变化（元数据、播放态翻转、会话结束、封面解析完）。连续变化 [COALESCE_MS] 内合并成一次读取，
 *   读出来和上次推给这位订阅者的一样就不推。
 * - 订阅令牌所在进程死掉立即删订阅；另按 [NowPlayingSnapshotIpc.LEASE_MS] 过期兜底。
 */
internal class NowPlayingSnapshotPublisher(
    private val isAlive: () -> Boolean,
    private val capture: (Context) -> NowPlayingCapture? = NowPlayingSnapshotCapture::capture,
    private val now: () -> Long = SystemClock::uptimeMillis,
    private val onStopListening: () -> Unit = NowPlayingSnapshotCapture::clearCache,
    private val lookupExpectedUid: (Context) -> Int = { ctx ->
        runCatching { ctx.packageManager.getApplicationInfo(NowPlayingSnapshotIpc.APP_PACKAGE, 0).uid }.getOrDefault(-1)
    },
    workerFactory: () -> Handler = ::defaultWorker,
) {
    private class Subscriber(
        val token: IBinder,
        var receiver: ResultReceiver,
        var knownCoverKey: String?,
        var knownLogoKey: String?,
        var leaseUntil: Long,
        val deathRecipient: IBinder.DeathRecipient,
    ) {
        var pushed = false
        var lastPushed: NowPlayingSnapshot? = null
    }

    private val workerLazy = lazy(workerFactory)
    private val worker: Handler by workerLazy

    /** 只在工作线程上读写。 */
    private val subscribers = LinkedHashMap<IBinder, Subscriber>()
    private var appContext: Context? = null
    private var listening = false
    @Volatile
    private var cachedExpectedUid: Int = -1

    /** 推送里附带的系统界面令牌：设置页据它发现系统界面重启。 */
    private val host = Binder()

    private val pushTask = Runnable { pushChanges() }
    private val leaseTask = Runnable { expireLeases() }
    private val displayListener: () -> Unit = { schedulePush() }
    private val sessionListener: (String?) -> Unit = { schedulePush() }

    val receiver: BroadcastReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!isAlive()) return
            val request = NowPlayingSnapshotIpc.parseRequest(intent) ?: return
            val senderUid = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) sentFromUid else -1
            val app = context.applicationContext ?: context
            worker.post { handle(app, request, senderUid) }
        }
    }

    /** 热重载或停用：删光订阅、摘掉监听、退出工作线程。 */
    fun release() {
        if (!workerLazy.isInitialized()) return
        worker.post {
            subscribers.values.toList().forEach(::drop)
            stopListening()
            worker.removeCallbacksAndMessages(null)
            worker.looper.quitSafely()
        }
    }

    internal fun handle(context: Context, request: NowPlayingSnapshotIpc.Request, senderUid: Int) {
        if (!isAlive()) return
        if (senderUid >= 0) {
            val expectedUid = resolveExpectedUid(context)
            if (expectedUid >= 0 && senderUid != expectedUid) {
                HookLogger.w(TAG, "拒绝非 HyperLyrics 的当前播放订阅: senderUid=$senderUid")
                return
            }
        }
        appContext = context
        when (request) {
            is NowPlayingSnapshotIpc.Request.Subscribe -> subscribe(request)
            is NowPlayingSnapshotIpc.Request.Unsubscribe -> subscribers[request.token]?.let(::drop)
        }
        if (subscribers.isEmpty()) stopListening()
    }

    private fun subscribe(request: NowPlayingSnapshotIpc.Request.Subscribe) {
        val leaseUntil = now() + NowPlayingSnapshotIpc.LEASE_MS
        val existing = subscribers[request.token]
        if (existing != null) {
            // 续订：只延长租期，内容没变就不推。
            existing.receiver = request.receiver
            existing.leaseUntil = leaseUntil
            scheduleLeaseCheck()
            return
        }
        val token = request.token
        val deathRecipient = IBinder.DeathRecipient { worker.post { subscribers[token]?.let(::drop); if (subscribers.isEmpty()) stopListening() } }
        if (runCatching { token.linkToDeath(deathRecipient, 0) }.isFailure) return
        val subscriber = Subscriber(
            token,
            request.receiver,
            request.knownCoverKey,
            request.knownLogoKey,
            leaseUntil,
            deathRecipient,
        )
        subscribers[token] = subscriber
        HookLogger.i(TAG, "设置页开始订阅当前播放: subscribers=${subscribers.size}")
        startListening()
        scheduleLeaseCheck()
        // 新订阅者立刻拿到当前内容。
        worker.removeCallbacks(pushTask)
        pushChanges()
    }

    private fun drop(subscriber: Subscriber) {
        if (subscribers.remove(subscriber.token) != null) {
            HookLogger.i(TAG, "设置页结束订阅当前播放: subscribers=${subscribers.size}")
        }
        runCatching { subscriber.token.unlinkToDeath(subscriber.deathRecipient, 0) }
    }

    private fun startListening() {
        if (listening) return
        listening = true
        LyriconDataBridge.addDisplayChangedListener(displayListener)
        MediaMetadataHelper.addSessionChangedListener(sessionListener)
    }

    private fun resolveExpectedUid(context: Context): Int {
        val cached = cachedExpectedUid
        if (cached >= 0) return cached
        val resolved = lookupExpectedUid(context)
        if (resolved >= 0) cachedExpectedUid = resolved
        return resolved
    }

    private fun stopListening() {
        if (!listening) return
        listening = false
        LyriconDataBridge.removeDisplayChangedListener(displayListener)
        MediaMetadataHelper.removeSessionChangedListener(sessionListener)
        worker.removeCallbacks(pushTask)
        worker.removeCallbacks(leaseTask)
        onStopListening()
    }

    /** 任意线程调用：合并 [COALESCE_MS] 内的连续变化。 */
    private fun schedulePush() {
        worker.removeCallbacks(pushTask)
        worker.postDelayed(pushTask, COALESCE_MS)
    }

    private fun pushChanges() {
        val context = appContext ?: return
        if (subscribers.isEmpty() || !isAlive()) return
        val captured = runCatching { capture(context) }
            .onFailure { HookLogger.w(TAG, "当前播放快照读取失败", it) }
            .getOrNull()
        val snapshot = captured?.snapshot
        val cover = captured?.cover
        val logo = captured?.logo
        var coverJpeg: ByteArray? = null
        var coverCompressed = false
        var logoPng: ByteArray? = null
        var logoCompressed = false
        subscribers.values.toList().forEach { subscriber ->
            if (subscriber.pushed && subscriber.lastPushed == snapshot) return@forEach
            val needsCover = snapshot != null && cover != null && snapshot.coverKey != subscriber.knownCoverKey
            if (needsCover && !coverCompressed) {
                coverJpeg = NowPlayingSnapshotIpc.compressCover(cover)
                coverCompressed = true
            }
            val needsLogo = snapshot != null && logo != null && snapshot.logoKey != subscriber.knownLogoKey
            if (needsLogo && !logoCompressed) {
                logoPng = NowPlayingSnapshotIpc.compressLogo(logo)
                logoCompressed = true
            }
            val jpeg = if (needsCover) coverJpeg else null
            val png = if (needsLogo) logoPng else null
            subscriber.receiver.send(
                NowPlayingSnapshotIpc.RESULT_SNAPSHOT,
                NowPlayingSnapshotIpc.encode(snapshot, jpeg, host, png),
            )
            HookLogger.dLazy(TAG) {
                "推送当前播放: pkg=${snapshot?.packageName}, playing=${snapshot?.isPlaying}, " +
                    "lyric=${snapshot?.lyric?.take(LOG_TEXT_LIMIT)}, cover=${jpeg != null}, logo=${png != null}, " +
                    "subscribers=${subscribers.size}"
            }
            subscriber.pushed = true
            subscriber.lastPushed = snapshot
            if (jpeg != null) subscriber.knownCoverKey = snapshot?.coverKey
            if (png != null) subscriber.knownLogoKey = snapshot?.logoKey
        }
    }

    private fun scheduleLeaseCheck() {
        worker.removeCallbacks(leaseTask)
        val earliest = subscribers.values.minOfOrNull { it.leaseUntil } ?: return
        worker.postDelayed(leaseTask, (earliest - now()).coerceAtLeast(0L) + 1L)
    }

    private fun expireLeases() {
        val current = now()
        subscribers.values.filter { it.leaseUntil <= current }.forEach(::drop)
        if (subscribers.isEmpty()) stopListening() else scheduleLeaseCheck()
    }

    internal val subscriberCount: Int get() = subscribers.size
    internal val isListening: Boolean get() = listening

    companion object {
        private const val TAG = "NowPlayingPublisher"
        internal const val COALESCE_MS = 120L
        private const val LOG_TEXT_LIMIT = 24

        private fun defaultWorker(): Handler {
            val thread: HandlerThread = ModuleThreads.handlerThread("HyperLyrics-NowPlaying").apply { start() }
            return Handler(thread.looper)
        }
    }
}
