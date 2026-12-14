/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying

import android.content.Context
import android.graphics.Bitmap
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.ResultReceiver
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.juren233.hyperlyricsenhanced.common.coroutines.ModuleDispatchers
import com.juren233.hyperlyricsenhanced.common.media.NowPlayingLyricLine
import com.juren233.hyperlyricsenhanced.common.media.NowPlayingSnapshot
import com.juren233.hyperlyricsenhanced.common.media.NowPlayingSnapshotIpc
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.InstalledAppRepository
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.media.SampleAppIcon
import com.juren233.hyperlyricsenhanced.utils.LogManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 预览里显示的一首歌。[packageName] 为 null 表示示例内容（示例应用图标、示例封面）；
 * 真实内容的 [cover] 为 null 时预览仍画示例封面。
 * [logo] 是超级岛「应用 logo」此刻会用的单色 logo（[logoColorful] 时不染色）；真实内容的 [hasLogo] 为 false 时岛上显示彩色应用图标。
 */
@Immutable
data class PreviewSong(
    val title: String,
    val artist: String,
    val lyric: String,
    val translation: String = "",
    val roma: String = "",
    val nextLyric: String = "",
    val packageName: String? = null,
    val cover: Bitmap? = null,
    val coverKey: String? = null,
    val hasLogo: Boolean = false,
    val logoColorful: Boolean = false,
    val logo: Bitmap? = null,
    val nextSongTitle: String = "",
    val nextSongArtist: String = "",
    val isDuetSong: Boolean = false,
    val lyricAlignedRight: Boolean = false,
    val lyricGroupVocals: Boolean = false,
    val nextLyricAlignedRight: Boolean = false,
    val nextLyricGroupVocals: Boolean = false,
    val prevLyrics: List<NowPlayingLyricLine> = emptyList(),
    val nextLyrics: List<NowPlayingLyricLine> = emptyList(),
) {
    val isLive: Boolean get() = packageName != null
}

/** 有歌在播放时用系统界面的当前快照，没在播放、系统界面没回应时用各页自己的示例。 */
object PreviewSongResolver {
    fun resolve(snapshot: NowPlayingSnapshot?, sample: PreviewSong): PreviewSong {
        if (snapshot == null || !snapshot.isPlaying) return sample
        if (snapshot.title.isBlank() && snapshot.lyric.isBlank()) return sample
        val resolvedNextLyrics = when {
            snapshot.nextLyrics.isNotEmpty() -> snapshot.nextLyrics
            snapshot.nextLyric.isNotBlank() -> listOf(
                NowPlayingLyricLine(
                    text = snapshot.nextLyric,
                    alignedRight = snapshot.nextLyricAlignedRight,
                    groupVocals = snapshot.nextLyricGroupVocals,
                )
            )
            else -> emptyList()
        }
        return PreviewSong(
            title = snapshot.title.ifBlank { snapshot.lyric },
            artist = snapshot.artist,
            // 没有歌词时 AOD 与超级岛显示歌名，预览也一样。
            lyric = snapshot.lyric.ifBlank { snapshot.title },
            translation = snapshot.translation,
            roma = snapshot.roma,
            nextLyric = snapshot.nextLyric,
            packageName = snapshot.packageName,
            cover = snapshot.cover,
            coverKey = snapshot.coverKey,
            hasLogo = snapshot.hasLogo && snapshot.logo != null,
            logoColorful = snapshot.logoColorful,
            logo = snapshot.logo,
            nextSongTitle = snapshot.nextSongTitle,
            nextSongArtist = snapshot.nextSongArtist,
            isDuetSong = snapshot.isDuetSong,
            lyricAlignedRight = snapshot.lyricAlignedRight,
            lyricGroupVocals = snapshot.lyricGroupVocals,
            nextLyricAlignedRight = snapshot.nextLyricAlignedRight,
            nextLyricGroupVocals = snapshot.nextLyricGroupVocals,
            prevLyrics = snapshot.prevLyrics,
            nextLyrics = resolvedNextLyrics,
        )
    }
}

/**
 * 测试与截图用：给定时直接拿这里的快照，不向系统界面请求。
 * 值为 null 的 [NowPlayingOverride] 表示「没在播放」。
 */
@Immutable
class NowPlayingOverride(val snapshot: NowPlayingSnapshot?)

val LocalNowPlayingOverride = staticCompositionLocalOf<NowPlayingOverride?> { null }

/** 测试用可变预览流：避免改变 staticCompositionLocalOf 触发整棵测试树重组，精确复现真实推送链路。 */
internal val LocalNowPlayingFlowOverride = staticCompositionLocalOf<StateFlow<NowPlayingSnapshot?>?> { null }

/**
 * 进程内唯一的订阅：有预览在前台（页面至少 STARTED）时向系统界面订阅一次，系统界面只在显示内容变了时推过来；
 * 最后一个预览离开前台立刻退订。可见期间每 [NowPlayingSnapshotIpc.RENEW_INTERVAL_MS] 续订一次，
 * 系统界面重启（推送里带的令牌死掉）时马上回到示例内容并重新订阅。
 * 封面、应用 logo 只在换了时随推送传来，这里按 [NowPlayingSnapshot.coverKey]、[NowPlayingSnapshot.logoKey] 记住上一张。
 */
internal object NowPlayingPreviewRepository {
    private val scope = CoroutineScope(SupervisorJob() + ModuleDispatchers.IO)
    @Volatile private var shared: StateFlow<NowPlayingSnapshot?>? = null

    fun snapshots(context: Context): StateFlow<NowPlayingSnapshot?> =
        shared ?: synchronized(this) {
            shared ?: subscription(context.applicationContext)
                .stateIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 0L), null)
                .also { shared = it }
        }

    private fun subscription(context: Context): Flow<NowPlayingSnapshot?> = callbackFlow {
        val token = Binder()
        val hostDied = Channel<Unit>(Channel.CONFLATED)
        val tracker = PushTracker(
            onSnapshot = { trySend(it) },
            onHostDied = {
                trySend(null)
                hostDied.trySend(Unit)
            },
        )
        // 推送在 binder 线程上直接处理；同一个接收者的单向调用按顺序到达。
        val receiver = object : ResultReceiver(null) {
            override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                if (resultCode == NowPlayingSnapshotIpc.RESULT_SNAPSHOT && resultData != null) tracker.accept(resultData)
            }
        }
        val renewal = launch {
            while (true) {
                NowPlayingSnapshotIpc.subscribe(context, token, receiver, tracker.coverKey, tracker.logoKey)
                LogManager.d(TAG, "向系统界面订阅当前播放")
                withTimeoutOrNull(NowPlayingSnapshotIpc.RENEW_INTERVAL_MS) { hostDied.receive() }
                    ?.let { delay(RESUBSCRIBE_AFTER_HOST_DEATH_MS) }
            }
        }
        awaitClose {
            renewal.cancel()
            NowPlayingSnapshotIpc.unsubscribe(context, token)
            LogManager.d(TAG, "退订当前播放")
            tracker.release()
        }
    }

    private const val TAG = "NowPlayingPreview"

    /** 系统界面重启后要等它重新注册接收器。 */
    private const val RESUBSCRIBE_AFTER_HOST_DEATH_MS = 3_000L
}

/** 把推送解成快照，补上之前收到的封面，并盯住系统界面的令牌。 */
internal class PushTracker(
    private val onSnapshot: (NowPlayingSnapshot?) -> Unit,
    private val onHostDied: () -> Unit,
) {
    @Volatile var coverKey: String? = null
        private set
    private var cover: Bitmap? = null
    @Volatile var logoKey: String? = null
        private set
    private var logo: Bitmap? = null
    private var host: IBinder? = null
    private val deathRecipient = IBinder.DeathRecipient {
        synchronized(this) { host = null }
        onHostDied()
    }

    fun accept(bundle: Bundle) {
        val snapshot = NowPlayingSnapshotIpc.decode(bundle)
        val resolved = synchronized(this) {
            val newHost = NowPlayingSnapshotIpc.hostToken(bundle)
            if (newHost != null && newHost !== host) {
                host?.let { runCatching { it.unlinkToDeath(deathRecipient, 0) } }
                host = newHost
                runCatching { newHost.linkToDeath(deathRecipient, 0) }
            }
            if (snapshot != null && snapshot.cover != null) {
                coverKey = snapshot.coverKey
                cover = snapshot.cover
            }
            if (snapshot != null && snapshot.logo != null) {
                logoKey = snapshot.logoKey
                logo = snapshot.logo
            }
            snapshot?.copy(
                cover = cover.takeIf { snapshot.coverKey == coverKey },
                logo = logo.takeIf { snapshot.hasLogo && snapshot.logoKey == logoKey },
            )
        }
        LogManager.d(
            TAG,
            "收到当前播放推送: pkg=${resolved?.packageName}, playing=${resolved?.isPlaying}, " +
                "lyric=${resolved?.lyric?.take(LOG_TEXT_LIMIT)}, cover=${resolved?.cover != null}, logo=${resolved?.logo != null}",
        )
        onSnapshot(resolved)
    }

    fun release() = synchronized(this) {
        host?.let { runCatching { it.unlinkToDeath(deathRecipient, 0) } }
        host = null
    }

    private companion object {
        const val TAG = "NowPlayingPreview"
        const val LOG_TEXT_LIMIT = 24
    }
}

/** 页面在前台时跟着当前播放走；[sample] 是这一页的示例内容。 */
@Composable
fun rememberPreviewSong(sample: PreviewSong): PreviewSong {
    val override = LocalNowPlayingOverride.current
    val flowOverride = LocalNowPlayingFlowOverride.current
    val snapshot = if (override != null) {
        override.snapshot
    } else {
        val context = LocalContext.current
        val flow = flowOverride ?: remember { NowPlayingPreviewRepository.snapshots(context) }
        val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
        val active = lifecycleState.isAtLeast(Lifecycle.State.STARTED)
        val latest by produceState<NowPlayingSnapshot?>(null, active, flow) {
            if (active) flow.collect { value = it }
        }
        latest
    }
    return remember(snapshot, sample) { PreviewSongResolver.resolve(snapshot, sample) }
}

/** 当前这首歌的封面；示例内容或真实封面缺失时用 [fallback]。 */
@Composable
fun rememberPreviewCover(song: PreviewSong, fallback: () -> Bitmap): ImageBitmap {
    val bitmap = song.cover
    return remember(bitmap) { (bitmap ?: fallback()).asImageBitmap() }
}

/** 播放器图标：真实内容读已安装应用的图标，示例内容或读不到时画示例应用图标（[cornerRadius] 只用于示例图标）。 */
@Composable
fun PreviewAppIcon(
    packageName: String?,
    size: Dp,
    cornerRadius: Dp,
    modifier: Modifier = Modifier,
) {
    val icon = rememberAppIcon(packageName)
    val image = icon.value
    if (image == null) {
        SampleAppIcon(size = size, cornerRadius = cornerRadius, modifier = modifier)
    } else {
        Image(
            bitmap = image,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            // 系统给的应用图标已经是裁好形状的，和注入端一样原样画出。
            modifier = modifier.size(size),
        )
    }
}

@Composable
internal fun rememberAppIcon(packageName: String?): State<ImageBitmap?> {
    val context = LocalContext.current
    return produceState(
        initialValue = packageName?.let(InstalledAppRepository::cachedIcon)?.asImageBitmap(),
        packageName,
    ) {
        value = packageName?.let { InstalledAppRepository.loadIcon(context, it) }?.asImageBitmap()
    }
}
