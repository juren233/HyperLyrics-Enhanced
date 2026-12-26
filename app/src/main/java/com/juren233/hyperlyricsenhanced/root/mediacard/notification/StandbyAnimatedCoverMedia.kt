/*
 * Copyright 2026 juren233
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.TextureView
import android.view.View
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.common.coroutines.ModuleThreads
import com.juren233.hyperlyricsenhanced.common.media.StandbyAnimatedArtwork
import com.juren233.hyperlyricsenhanced.common.net.buildOwned
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToLong

/**
 * StandBy 动态封面磁盘 LRU 缓存：
 * 以 URL + 目标清晰度分桶哈希为键缓存本地拼装后的 fMP4 `.mp4` 文件，并按最后访问时间淘汰。
 */
internal class StandbyVideoDiskCache(
    private val cacheDir: File,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val maxEntryBytes: Long = DEFAULT_MAX_ENTRY_BYTES,
) {
    private val lock = Any()
    private val activeTempFiles = HashSet<String>()
    private var staleTempCleaned = false

    fun keyFor(videoUrl: String, targetSidePx: Int): String {
        val bucket = StandbyHlsPlaylistParser.resolutionBucket(targetSidePx)
        val input = "${videoUrl.trim()}|bucket=$bucket"
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return buildString(digest.size * 2) {
            for (byte in digest) {
                val value = byte.toInt() and 0xFF
                append(HEX_CHARS[value ushr 4])
                append(HEX_CHARS[value and 0x0F])
            }
        }
    }

    fun getIfValid(key: String, nowMs: Long = System.currentTimeMillis()): File? = synchronized(lock) {
        if (!staleTempCleaned) {
            staleTempCleaned = true
            cleanupStaleTempFilesLocked(nowMs)
        }
        val file = targetFile(key)
        if (!file.isFile || file.length() <= 0L) return null
        file.setLastModified(nowMs)
        return file
    }

    fun commitTempFile(key: String, tempFile: File, nowMs: Long = System.currentTimeMillis()): File? =
        synchronized(lock) {
            activeTempFiles.remove(tempFile.name)
            if (!tempFile.isFile) return null
            val size = tempFile.length()
            if (size <= 0L || size > maxEntryBytes) {
                tempFile.delete()
                return null
            }
            if (!cacheDir.exists() && !cacheDir.mkdirs()) {
                tempFile.delete()
                return null
            }
            val destination = targetFile(key)
            if (destination.exists()) {
                destination.delete()
            }
            val moved = if (tempFile.renameTo(destination)) {
                true
            } else {
                runCatching {
                    tempFile.copyTo(destination, overwrite = true)
                    tempFile.delete()
                    true
                }.getOrDefault(false)
            }
            if (!moved || !destination.isFile || destination.length() <= 0L) {
                destination.delete()
                tempFile.delete()
                return null
            }
            destination.setLastModified(nowMs)
            trimLocked(protectedFile = destination, nowMs = nowMs)
            return destination
        }

    fun invalidate(key: String) = synchronized(lock) {
        targetFile(key).delete()
    }

    fun createTempFile(key: String): File = synchronized(lock) {
        if (!cacheDir.exists()) cacheDir.mkdirs()
        val file = File(cacheDir, "$key.${System.nanoTime()}.tmp")
        activeTempFiles.add(file.name)
        file
    }

    fun releaseTempFile(tempFile: File) = synchronized(lock) {
        activeTempFiles.remove(tempFile.name)
    }

    private fun targetFile(key: String): File = File(cacheDir, "$key.mp4")

    private fun cleanupStaleTempFilesLocked(nowMs: Long) {
        val tempFiles = cacheDir.listFiles { file ->
            file.isFile && file.name.endsWith(".tmp")
        } ?: return
        for (file in tempFiles) {
            if (file.name in activeTempFiles) continue
            if (nowMs - file.lastModified() >= STALE_TEMP_AGE_MS) {
                file.delete()
            }
        }
    }

    private fun trimLocked(protectedFile: File?, nowMs: Long = System.currentTimeMillis()) {
        cleanupStaleTempFilesLocked(nowMs)
        val files = cacheDir.listFiles { file ->
            file.isFile && file.name.endsWith(".mp4")
        } ?: return

        var totalBytes = 0L
        for (file in files) {
            totalBytes += file.length()
        }
        if (totalBytes <= maxBytes) return

        val sorted = files.sortedBy { it.lastModified() }
        for (candidate in sorted) {
            if (totalBytes <= maxBytes) break
            if (protectedFile != null && candidate == protectedFile) continue
            val len = candidate.length()
            if (candidate.delete()) {
                totalBytes -= len
            }
        }
    }

    companion object {
        const val DEFAULT_MAX_BYTES: Long = 90L * 1024L * 1024L
        const val DEFAULT_MAX_ENTRY_BYTES: Long = 24L * 1024L * 1024L
        internal const val STALE_TEMP_AGE_MS: Long = 10L * 60L * 1000L
        private const val HEX_CHARS = "0123456789abcdef"
    }
}

internal object StandbyAnimatedCoverRepository {
    sealed class VideoSource {
        data class LocalFile(val file: File, val fallbackStreamUrl: String) : VideoSource()
        data class RemoteUrl(val url: String) : VideoSource()
    }

    private data class ByteFetchChunk(
        val url: String,
        val byteRange: StandbyHlsByteRange?,
    )

    @Volatile
    private var diskCache: StandbyVideoDiskCache? = null

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .buildOwned()
    }

    private val executor = Executors.newSingleThreadExecutor { runnable ->
        ModuleThreads.newThread("StandbyAnimatedCoverLoader", task = runnable)
    }

    private fun ensureCache(context: Context): StandbyVideoDiskCache {
        diskCache?.let { return it }
        synchronized(this) {
            diskCache?.let { return it }
            val appCtx = context.applicationContext ?: context
            val baseDir = appCtx.cacheDir ?: appCtx.noBackupFilesDir ?: appCtx.filesDir
            return StandbyVideoDiskCache(File(baseDir, "hle_standby_animated_covers")).also {
                diskCache = it
            }
        }
    }

    fun resolveVideoSourceAsync(
        context: Context,
        videoUrl: String,
        targetSidePx: Int,
        cancelled: AtomicBoolean,
        activeCalls: MutableList<Call>,
        onReady: (VideoSource?) -> Unit,
    ) {
        val cleanUrl = videoUrl.trim()
        if (cleanUrl.isEmpty()) {
            onReady(null)
            return
        }

        executor.execute {
            if (cancelled.get()) {
                onReady(null)
                return@execute
            }
            val cache = ensureCache(context)
            val cacheKey = cache.keyFor(cleanUrl, targetSidePx)
            cache.getIfValid(cacheKey)?.let { cachedFile ->
                if (cancelled.get()) {
                    onReady(null)
                    return@execute
                }
                debugLog { "命中本地动态封面缓存: key=$cacheKey, size=${cachedFile.length()}" }
                onReady(VideoSource.LocalFile(cachedFile, cleanUrl))
                return@execute
            }
            val result = runCatching {
                resolveAndCache(
                    cache = cache,
                    cacheKey = cacheKey,
                    rootUrl = cleanUrl,
                    targetSidePx = targetSidePx,
                    cancelled = cancelled,
                    activeCalls = activeCalls,
                )
            }.onFailure { err ->
                debugLog { "动态封面拉流或拼装失败，回退静态或直链: ${err.message}" }
            }.getOrNull()
            if (cancelled.get()) {
                onReady(null)
            } else {
                onReady(result ?: VideoSource.RemoteUrl(cleanUrl))
            }
        }
    }

    fun invalidateCachedFile(context: Context, videoUrl: String, targetSidePx: Int) {
        val cache = ensureCache(context)
        cache.invalidate(cache.keyFor(videoUrl, targetSidePx))
    }

    internal fun seedCachedFileForTest(
        context: Context,
        videoUrl: String,
        targetSidePx: Int,
        payload: ByteArray,
    ): File? {
        val cache = ensureCache(context)
        val key = cache.keyFor(videoUrl, targetSidePx)
        val temp = cache.createTempFile(key)
        temp.writeBytes(payload)
        return cache.commitTempFile(key, temp)
    }

    internal fun awaitIdleForTest(timeoutMs: Long = 10_000L): Boolean {
        val latch = CountDownLatch(1)
        executor.execute { latch.countDown() }
        return latch.await(timeoutMs, TimeUnit.MILLISECONDS)
    }

    internal fun resetDiskCacheForTest() {
        synchronized(this) {
            diskCache = null
        }
    }

    private fun resolveAndCache(
        cache: StandbyVideoDiskCache,
        cacheKey: String,
        rootUrl: String,
        targetSidePx: Int,
        cancelled: AtomicBoolean,
        activeCalls: MutableList<Call>,
    ): VideoSource? {
        cache.getIfValid(cacheKey)?.let { cachedFile ->
            return VideoSource.LocalFile(cachedFile, rootUrl)
        }

        val rootManifest = fetchText(rootUrl, cancelled, activeCalls) ?: return null
        val streamUrl: String
        val mediaManifest: String
        if (StandbyHlsPlaylistParser.isMasterPlaylist(rootManifest)) {
            val variants = StandbyHlsPlaylistParser.parseMasterPlaylist(rootManifest, rootUrl)
            val chosen = StandbyHlsPlaylistParser.selectBestVariant(variants, targetSidePx)
                ?: return null
            debugLog {
                "选定 HLS 档位: ${chosen.width}x${chosen.height}, bw=${chosen.bandwidth}, codecs=${chosen.codecs}"
            }
            streamUrl = chosen.url
            if (cancelled.get()) return null
            mediaManifest = fetchText(streamUrl, cancelled, activeCalls)
                ?: return VideoSource.RemoteUrl(streamUrl)
        } else {
            streamUrl = rootUrl
            mediaManifest = rootManifest
        }

        val playlist = StandbyHlsPlaylistParser.parseMediaPlaylist(mediaManifest, streamUrl)
        if (!playlist.canAssembleFmp4) {
            return VideoSource.RemoteUrl(streamUrl)
        }

        val tempFile = cache.createTempFile(cacheKey)
        var committed: File? = null
        try {
            val chunks = coalesceChunks(playlist)
            var totalWritten = 0L
            FileOutputStream(tempFile).use { out ->
                for (chunk in chunks) {
                    if (cancelled.get()) {
                        return null
                    }
                    totalWritten += streamChunkToFile(
                        url = chunk.url,
                        byteRange = chunk.byteRange,
                        maxRemainingBytes = StandbyVideoDiskCache.DEFAULT_MAX_ENTRY_BYTES - totalWritten,
                        cancelled = cancelled,
                        activeCalls = activeCalls,
                        out = out,
                    )
                }
            }
            if (!cancelled.get() && totalWritten > 0L) {
                committed = cache.commitTempFile(cacheKey, tempFile)
            }
            if (committed != null) {
                debugLog { "动态封面已落盘缓存: key=$cacheKey, bytes=$totalWritten" }
                return VideoSource.LocalFile(committed, streamUrl)
            }
        } catch (err: Exception) {
            debugLog { "拼装 fMP4 失败，回退 HLS 直链: ${err.message}" }
        } finally {
            cache.releaseTempFile(tempFile)
            if (committed == null) {
                tempFile.delete()
            }
        }
        return VideoSource.RemoteUrl(streamUrl)
    }

    private fun coalesceChunks(playlist: StandbyHlsMediaPlaylist): List<ByteFetchChunk> {
        val raw = ArrayList<ByteFetchChunk>(1 + playlist.segments.size)
        val initUrl = playlist.initMapUrl
        if (initUrl != null) {
            raw.add(ByteFetchChunk(initUrl, playlist.initMapByteRange))
        }
        for (segment in playlist.segments) {
            raw.add(ByteFetchChunk(segment.url, segment.byteRange))
        }
        if (raw.size <= 1) return raw

        val merged = ArrayList<ByteFetchChunk>(raw.size)
        for (item in raw) {
            val prev = merged.lastOrNull()
            if (prev != null &&
                prev.url == item.url &&
                prev.byteRange != null &&
                item.byteRange != null &&
                prev.byteRange.offset + prev.byteRange.length == item.byteRange.offset
            ) {
                merged[merged.lastIndex] = ByteFetchChunk(
                    url = prev.url,
                    byteRange = StandbyHlsByteRange(
                        length = prev.byteRange.length + item.byteRange.length,
                        offset = prev.byteRange.offset,
                    ),
                )
            } else {
                merged.add(item)
            }
        }
        return merged
    }

    private fun fetchText(
        url: String,
        cancelled: AtomicBoolean,
        activeCalls: MutableList<Call>,
    ): String? {
        if (cancelled.get()) return null
        val request = Request.Builder().url(url).get().build()
        val call = client.newCall(request)
        synchronized(activeCalls) {
            if (cancelled.get()) return null
            activeCalls.add(call)
        }
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) return null
                return response.body?.string()
            }
        } finally {
            synchronized(activeCalls) { activeCalls.remove(call) }
        }
    }

    private fun streamChunkToFile(
        url: String,
        byteRange: StandbyHlsByteRange?,
        maxRemainingBytes: Long,
        cancelled: AtomicBoolean,
        activeCalls: MutableList<Call>,
        out: FileOutputStream,
    ): Long {
        if (maxRemainingBytes <= 0L) throw IOException("Entry exceeded max size limit")
        val builder = Request.Builder().url(url).get()
        if (byteRange != null) {
            val end = byteRange.offset + byteRange.length - 1L
            builder.header("Range", "bytes=${byteRange.offset}-$end")
        }
        val call = client.newCall(builder.build())
        synchronized(activeCalls) {
            if (cancelled.get()) return 0L
            activeCalls.add(call)
        }
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("HTTP ${response.code} for $url")
                }
                val body = response.body ?: throw IOException("Empty body for $url")
                val input = body.byteStream()
                val buffer = ByteArray(16 * 1024)
                var written = 0L
                while (true) {
                    if (cancelled.get()) return written
                    val read = input.read(buffer)
                    if (read <= 0) break
                    written += read
                    if (written > maxRemainingBytes) {
                        throw IOException("Segment stream exceeds cache budget")
                    }
                    out.write(buffer, 0, read)
                }
                return written
            }
        } finally {
            synchronized(activeCalls) { activeCalls.remove(call) }
        }
    }

    private inline fun debugLog(message: () -> String) {
        if (BuildConfig.DEBUG) {
            HookLogger.i("StandbyAnimatedCover", message())
        }
    }
}

/**
 * StandBy 动态封面 `TextureView` + 原生静音循环 `MediaPlayer` 生命周期控制器。
 *
 * 严格约束：
 * - 静态封面先占位，收到首帧真实渲染信号后平滑淡入 `TextureView`；
 * - 切歌、音频暂停、StandBy 隐藏/退场/释放、视图 detach 时立即取消下载并 pause/stop/release 解码器。
 */
/**
 * 基于 `FileChannel` 定位读的进程内 `MediaDataSource`：
 * 由 `com.android.systemui` 自身进程读取缓存目录 `.mp4`，经 Binder `IDataSource` 向 `mediaserver` 供数，
 * 完全避免跨进程传递 `system_app_data_file` FD 触发 SELinux enforcing `avc: denied { read }`。
 */
internal class FileChannelMediaDataSource(
    private val file: File,
) : MediaDataSource() {
    private val lock = Any()
    private var closed = false
    private var raf: RandomAccessFile? = null
    private var channel: FileChannel? = null
    private var cachedSize: Long = -1L

    private fun ensureOpenLocked(): FileChannel? {
        if (closed || !file.isFile) return null
        channel?.let { return it }
        return runCatching {
            val openedRaf = RandomAccessFile(file, "r")
            val openedChannel = openedRaf.channel
            raf = openedRaf
            channel = openedChannel
            cachedSize = openedRaf.length()
            openedChannel
        }.getOrNull()
    }

    override fun getSize(): Long = synchronized(lock) {
        if (closed) return -1L
        if (cachedSize < 0L) {
            ensureOpenLocked()
        }
        if (closed) -1L else cachedSize
    }

    override fun readAt(
        position: Long,
        buffer: ByteArray,
        offset: Int,
        size: Int,
    ): Int {
        if (size == 0) return 0
        if (position < 0L || offset < 0 || size < 0 || offset + size > buffer.size) {
            return -1
        }
        val activeChannel: FileChannel
        val totalLength: Long
        synchronized(lock) {
            if (closed) return -1
            activeChannel = ensureOpenLocked() ?: return -1
            totalLength = cachedSize
            if (totalLength >= 0L && position >= totalLength) return -1
        }
        val toRead = if (totalLength >= 0L) {
            minOf(size.toLong(), totalLength - position).toInt()
        } else {
            size
        }
        if (toRead <= 0) return -1
        val wrapped = ByteBuffer.wrap(buffer, offset, toRead)
        var totalRead = 0
        var curPos = position
        return runCatching {
            while (wrapped.hasRemaining()) {
                synchronized(lock) {
                    if (closed) return -1
                }
                val read = activeChannel.read(wrapped, curPos)
                if (read <= 0) break
                totalRead += read
                curPos += read
            }
            if (totalRead == 0) -1 else totalRead
        }.getOrDefault(-1)
    }

    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            runCatching { channel?.close() }
            runCatching { raf?.close() }
            channel = null
            raf = null
        }
    }
}

internal interface StandbyVideoPlayerHandle {
    val videoWidth: Int
    val videoHeight: Int
    val isPlaying: Boolean
    fun setDataSource(dataSource: MediaDataSource)
    fun setDataSource(path: String)
    fun setSurface(surface: Surface?)
    fun setLooping(looping: Boolean)
    fun setVolume(left: Float, right: Float)
    fun setOnVideoSizeChangedListener(listener: (width: Int, height: Int) -> Unit)
    fun setOnInfoListener(listener: (what: Int) -> Boolean)
    fun setOnCompletionListener(listener: () -> Unit)
    fun setOnPreparedListener(listener: () -> Unit)
    fun setOnErrorListener(listener: (what: Int, extra: Int) -> Boolean)
    fun prepareAsync()
    fun start()
    fun pause()
    fun seekToStart()
    fun reset()
    fun release()
}

private class AndroidStandbyVideoPlayer : StandbyVideoPlayerHandle {
    private val player = MediaPlayer()

    override val videoWidth: Int get() = player.videoWidth
    override val videoHeight: Int get() = player.videoHeight
    override val isPlaying: Boolean get() = player.isPlaying

    override fun setDataSource(dataSource: MediaDataSource) {
        player.setDataSource(dataSource)
    }

    override fun setDataSource(path: String) {
        player.setDataSource(path)
    }

    override fun setSurface(surface: Surface?) {
        player.setSurface(surface)
    }

    override fun setLooping(looping: Boolean) {
        player.isLooping = looping
    }

    override fun setVolume(left: Float, right: Float) {
        player.setVolume(left, right)
    }

    override fun setOnVideoSizeChangedListener(listener: (width: Int, height: Int) -> Unit) {
        player.setOnVideoSizeChangedListener { _, width, height -> listener(width, height) }
    }

    override fun setOnInfoListener(listener: (what: Int) -> Boolean) {
        player.setOnInfoListener { _, what, _ -> listener(what) }
    }

    override fun setOnCompletionListener(listener: () -> Unit) {
        player.setOnCompletionListener { listener() }
    }

    override fun setOnPreparedListener(listener: () -> Unit) {
        player.setOnPreparedListener { listener() }
    }

    override fun setOnErrorListener(listener: (what: Int, extra: Int) -> Boolean) {
        player.setOnErrorListener { _, what, extra -> listener(what, extra) }
    }

    override fun prepareAsync() {
        player.prepareAsync()
    }

    override fun start() {
        player.start()
    }

    override fun pause() {
        player.pause()
    }

    override fun seekToStart() {
        player.seekTo(0)
    }

    override fun reset() {
        player.reset()
    }

    override fun release() {
        player.release()
    }
}

internal class StandbyAnimatedCoverPlayer(
    private val context: Context,
    private val textureView: TextureView,
    private val staticCoverContainer: View,
    private val mainHandler: Handler = Handler(Looper.getMainLooper()),
    private val playerFactory: () -> StandbyVideoPlayerHandle = { AndroidStandbyVideoPlayer() },
) {
    private var released = false
    private var playbackAllowed = false
    private var revealAllowed = true
    private var boundArtwork: StandbyAnimatedArtwork? = null
    private var activeSource: StandbyAnimatedCoverRepository.VideoSource? = null
    private var failedTrackUrl: String? = null
    private var triedRemoteFallback = false

    private enum class StaticOverlayAnim {
        NONE,
        FADING_OUT_TO_VIDEO,
        FADING_IN_TO_STATIC,
    }

    private var requestToken = AtomicLong(0L)
    private var currentCancelFlag: AtomicBoolean? = null
    private val activeHttpCalls = ArrayList<Call>()
    private var restoreStaticGeneration = 0L
    private var staticOverlayAnim: StaticOverlayAnim = StaticOverlayAnim.NONE

    private var mediaPlayer: StandbyVideoPlayerHandle? = null
    private var activeMediaDataSource: MediaDataSource? = null
    private var playerPrepared = false
    private var playerStarted = false
    private var firstFrameShown = false
    private var videoWidth = 0
    private var videoHeight = 0

    private var surface: Surface? = null
    private var surfaceWidth = 0
    private var surfaceHeight = 0

    internal val isFirstFrameShownForTest: Boolean get() = firstFrameShown
    internal val isRevealAllowedForTest: Boolean get() = revealAllowed
    internal val hasActiveRequestForTest: Boolean get() = currentCancelFlag != null
    internal val hasActiveSourceForTest: Boolean get() = activeSource != null
    internal val failedTrackUrlForTest: String? get() = failedTrackUrl

    private val surfaceListener = object : TextureView.SurfaceTextureListener {
        override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
            debugLog { "onSurfaceTextureAvailable: ${width}x$height, playbackAllowed=$playbackAllowed" }
            surfaceWidth = width
            surfaceHeight = height
            surface?.release()
            surface = Surface(st)
            updateVideoTransform()
            maybeStartOrResumePlayer()
        }

        override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
            surfaceWidth = width
            surfaceHeight = height
            updateVideoTransform()
        }

        override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
            debugLog { "onSurfaceTextureDestroyed" }
            releasePlayerOnly()
            surface?.release()
            surface = null
            restoreStaticCoverImmediate()
            hideTextureViewImmediate()
            return true
        }

        override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
            if (!released && playbackAllowed && revealAllowed && playerPrepared && playerStarted && !firstFrameShown) {
                revealFirstFrame("onSurfaceTextureUpdated")
            }
        }
    }

    private val attachStateListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = Unit

        override fun onViewDetachedFromWindow(v: View) {
            stopAndResetSurfaceState()
        }
    }

    init {
        textureView.isOpaque = false
        textureView.alpha = 1f
        textureView.visibility = View.GONE
        staticCoverContainer.alpha = 1f
        textureView.surfaceTextureListener = surfaceListener
        textureView.addOnAttachStateChangeListener(attachStateListener)
    }

    fun update(
        artwork: StandbyAnimatedArtwork?,
        playbackActive: Boolean,
        targetSidePx: Int,
    ) {
        if (released) return
        playbackAllowed = playbackActive

        if (artwork == null || artwork.videoUrl.isBlank()) {
            debugLog { "update: cleared artwork, restoring static cover" }
            resetTrackState(immediately = false)
            return
        }

        val previousUrl = boundArtwork?.videoUrl
        val urlChanged = previousUrl != artwork.videoUrl
        debugLog {
            "update: playbackActive=$playbackActive, urlChanged=$urlChanged, hasSurface=${surface != null}, hasSource=${activeSource != null}, inFlight=${currentCancelFlag != null}"
        }
        boundArtwork = artwork

        if (!urlChanged) {
            updateVideoTransform()
            if (playbackActive) {
                if (failedTrackUrl == artwork.videoUrl) {
                    return
                }
                cancelStaticRestoreAnimation()
                val existingSource = activeSource
                if (existingSource is StandbyAnimatedCoverRepository.VideoSource.LocalFile &&
                    !existingSource.file.exists()
                ) {
                    activeSource = null
                }
                ensureTextureViewVisible()
                if (activeSource == null && currentCancelFlag == null) {
                    debugLog { "update: 同曲目无可用源且无在途下载，重新拉流" }
                    startResolveVideoSource(artwork, targetSidePx)
                } else {
                    maybeStartOrResumePlayer()
                }
            } else {
                pausePlayer()
            }
            return
        }

        resetPlayerAndRequestsOnly()
        restoreStaticCoverImmediate()
        hideTextureViewImmediate()
        activeSource = null
        failedTrackUrl = null
        triedRemoteFallback = false

        if (playbackActive) {
            ensureTextureViewVisible()
            startResolveVideoSource(artwork, targetSidePx)
        }
    }

    private fun startResolveVideoSource(
        artwork: StandbyAnimatedArtwork,
        targetSidePx: Int,
    ) {
        val token = requestToken.incrementAndGet()
        val cancelFlag = AtomicBoolean(false)
        currentCancelFlag = cancelFlag
        StandbyAnimatedCoverRepository.resolveVideoSourceAsync(
            context = context,
            videoUrl = artwork.videoUrl,
            targetSidePx = targetSidePx,
            cancelled = cancelFlag,
            activeCalls = activeHttpCalls,
        ) { resolved ->
            mainHandler.post {
                if (currentCancelFlag === cancelFlag) {
                    currentCancelFlag = null
                }
                if (released || requestToken.get() != token || boundArtwork?.videoUrl != artwork.videoUrl) {
                    return@post
                }
                debugLog {
                    when (resolved) {
                        is StandbyAnimatedCoverRepository.VideoSource.LocalFile ->
                            "resolveVideoSource 就绪: LocalFile bytes=${resolved.file.length()}"
                        is StandbyAnimatedCoverRepository.VideoSource.RemoteUrl ->
                            "resolveVideoSource 就绪: RemoteUrl=${resolved.url}"
                        null -> "resolveVideoSource 返回 null"
                    }
                }
                if (resolved == null) {
                    failedTrackUrl = artwork.videoUrl
                    restoreStaticCoverSmoothly(immediately = false, tearDownWhenHidden = true)
                    return@post
                }
                activeSource = resolved
                if (playbackAllowed) {
                    maybeStartOrResumePlayer()
                }
            }
        }
    }

    /** 进场动画未落位期间仅静默准备、不起播且不淡出静态封面；落位后传入 true 立即起播并平滑渐入。 */
    fun setRevealAllowed(allowed: Boolean) {
        if (released || revealAllowed == allowed) return
        revealAllowed = allowed
        debugLog {
            "setRevealAllowed: allowed=$allowed, playbackAllowed=$playbackAllowed, prepared=$playerPrepared, started=$playerStarted, firstFrame=$firstFrameShown"
        }
        if (!allowed) {
            if (!firstFrameShown) {
                restoreStaticCoverImmediate()
            }
            return
        }
        if (playbackAllowed) {
            maybeStartOrResumePlayer()
        }
    }

    fun pause() {
        playbackAllowed = false
        pausePlayer()
    }

    /**
     * 退场前置阶段：若当前正展示动态封面（或处于淡入动态中途），先按与入场对称的
     * [StandbyAodPolicy.ANIMATED_COVER_CROSSFADE_DURATION_MS] 将静态封面平滑淡回不透明（`alpha -> 1f`），
     * 完成后立即释放播放器并隐藏 `TextureView`，再回调 [onStaticReady] 启动退场变形；
     * 若当前已处于纯静态态则同步清理并立即回调 [onStaticReady]，不引入额外延迟。
     */
    fun fadeToStaticForExit(onStaticReady: () -> Unit) {
        playbackAllowed = false
        revealAllowed = false
        cancelInFlightDownloads()
        firstFrameShown = false
        val currentAlpha = staticCoverContainer.alpha.coerceIn(0f, 1f)
        if (released || currentAlpha >= 0.99f) {
            restoreStaticCoverImmediate()
            releasePlayerOnly()
            hideTextureViewImmediate()
            onStaticReady()
            return
        }
        val gen = ++restoreStaticGeneration
        staticOverlayAnim = StaticOverlayAnim.FADING_IN_TO_STATIC
        val durationMs = (StandbyAodPolicy.ANIMATED_COVER_CROSSFADE_DURATION_MS * (1f - currentAlpha))
            .roundToLong()
            .coerceAtLeast(1L)
        debugLog { "退场前置：从动态平滑淡回静态封面 (alpha=$currentAlpha -> 1f, durationMs=$durationMs)" }
        staticCoverContainer.animate().setListener(null).cancel()
        staticCoverContainer.animate()
            .alpha(1f)
            .setDuration(durationMs)
            .setListener(object : android.animation.AnimatorListenerAdapter() {
                private var canceled = false
                override fun onAnimationCancel(animation: android.animation.Animator) {
                    canceled = true
                    if (restoreStaticGeneration == gen &&
                        staticOverlayAnim == StaticOverlayAnim.FADING_IN_TO_STATIC
                    ) {
                        staticOverlayAnim = StaticOverlayAnim.NONE
                    }
                }

                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (canceled || released || restoreStaticGeneration != gen) return
                    staticOverlayAnim = StaticOverlayAnim.NONE
                    staticCoverContainer.animate().setListener(null)
                    staticCoverContainer.alpha = 1f
                    releasePlayerOnly()
                    hideTextureViewImmediate()
                    onStaticReady()
                }
            })
            .start()
    }

    /** 退场前置淡回静态中途被反向取消（如退场中途再次息屏）：取消淡回并保留播放器状态供重新入场衔接。 */
    fun cancelExitStaticFade() {
        if (staticOverlayAnim != StaticOverlayAnim.FADING_IN_TO_STATIC) return
        restoreStaticGeneration++
        staticOverlayAnim = StaticOverlayAnim.NONE
        staticCoverContainer.animate().setListener(null).cancel()
    }

    fun stopAndResetSurfaceState() {
        playbackAllowed = false
        cancelInFlightDownloads()
        restoreStaticCoverImmediate()
        releasePlayerOnly()
        hideTextureViewImmediate()
    }

    fun release() {
        if (released) return
        released = true
        playbackAllowed = false
        resetTrackState(immediately = true)
        textureView.removeOnAttachStateChangeListener(attachStateListener)
        textureView.surfaceTextureListener = null
        surface?.release()
        surface = null
    }

    private fun resetTrackState(immediately: Boolean) {
        boundArtwork = null
        activeSource = null
        failedTrackUrl = null
        triedRemoteFallback = false
        cancelInFlightDownloads()
        if (immediately || !staticCoverContainer.isShown || staticCoverContainer.alpha >= 0.99f) {
            restoreStaticCoverImmediate()
            releasePlayerOnly()
            hideTextureViewImmediate()
        } else {
            restoreStaticCoverSmoothly(immediately = false, tearDownWhenHidden = true)
        }
    }

    private fun resetPlayerAndRequestsOnly() {
        cancelInFlightDownloads()
        releasePlayerOnly()
    }

    private fun cancelInFlightDownloads() {
        requestToken.incrementAndGet()
        currentCancelFlag?.set(true)
        currentCancelFlag = null
        val snapshot = synchronized(activeHttpCalls) {
            ArrayList(activeHttpCalls).also { activeHttpCalls.clear() }
        }
        for (call in snapshot) {
            runCatching { call.cancel() }
        }
    }

    private fun ensureTextureViewVisible() {
        if (textureView.alpha != 1f) {
            textureView.alpha = 1f
        }
        if (textureView.visibility != View.VISIBLE) {
            textureView.visibility = View.VISIBLE
        }
    }

    private fun maybeStartOrResumePlayer() {
        if (released || !playbackAllowed) return
        val currentArtwork = boundArtwork
        if (currentArtwork != null && failedTrackUrl == currentArtwork.videoUrl) return
        ensureTextureViewVisible()
        val currentSurface = surface ?: run {
            val st = textureView.surfaceTexture
            if (st != null && textureView.width > 0 && textureView.height > 0) {
                surfaceWidth = textureView.width
                surfaceHeight = textureView.height
                Surface(st).also { surface = it }
            } else {
                debugLog {
                    "等待 onSurfaceTextureAvailable: vis=${textureView.visibility}, alpha=${textureView.alpha}, size=${textureView.width}x${textureView.height}"
                }
                return
            }
        }

        val existing = mediaPlayer
        if (existing != null) {
            if (playerPrepared && revealAllowed) {
                if (!playerStarted) {
                    runCatching {
                        playerStarted = true
                        existing.start()
                        debugLog { "MediaPlayer 恢复播放" }
                    }.onFailure { err ->
                        playerStarted = false
                        val current = activeSource
                        if (current != null) {
                            handlePlaybackFailure(current, "resume start 失败: ${err.message}")
                        } else {
                            releasePlayerOnly()
                            restoreStaticCoverSmoothly(immediately = false, tearDownWhenHidden = true)
                        }
                    }
                } else if (!firstFrameShown) {
                    revealFirstFrame("resumeAfterCancelledExit")
                }
            }
            return
        }

        val source = activeSource ?: return
        if (source is StandbyAnimatedCoverRepository.VideoSource.LocalFile && !source.file.exists()) {
            activeSource = null
            boundArtwork?.let { art ->
                if (currentCancelFlag == null) {
                    startResolveVideoSource(art, maxOf(surfaceWidth, surfaceHeight, 720))
                }
            }
            return
        }

        val expectedToken = requestToken.get()
        val player = playerFactory()
        mediaPlayer = player
        playerPrepared = false
        playerStarted = false
        firstFrameShown = false
        videoWidth = 0
        videoHeight = 0

        val sourceLabel = sourceLabelOf(source)

        runCatching {
            // 严格遵守 MediaPlayer 状态机顺序：先 setDataSource (Idle -> Initialized)，再 setSurface / 参数 / prepareAsync
            when (source) {
                is StandbyAnimatedCoverRepository.VideoSource.LocalFile -> {
                    val dataSource = FileChannelMediaDataSource(source.file)
                    activeMediaDataSource = dataSource
                    player.setDataSource(dataSource)
                }
                is StandbyAnimatedCoverRepository.VideoSource.RemoteUrl -> {
                    activeMediaDataSource = null
                    player.setDataSource(source.url)
                }
            }
            player.setSurface(currentSurface)
            player.setLooping(true)
            player.setVolume(0f, 0f)
            player.setOnVideoSizeChangedListener { width, height ->
                if (released || mediaPlayer !== player) return@setOnVideoSizeChangedListener
                videoWidth = width
                videoHeight = height
                updateVideoTransform()
            }
            player.setOnInfoListener { what ->
                if (!released && mediaPlayer === player &&
                    what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START &&
                    playbackAllowed && revealAllowed && playerStarted && !firstFrameShown
                ) {
                    revealFirstFrame("MEDIA_INFO_VIDEO_RENDERING_START")
                }
                false
            }
            player.setOnCompletionListener {
                if (!released && playbackAllowed && mediaPlayer === player) {
                    debugLog { "MediaPlayer onCompletion 兜底循环重播" }
                    runCatching {
                        player.seekToStart()
                        player.start()
                        playerStarted = true
                    }
                }
            }
            player.setOnPreparedListener {
                if (released || mediaPlayer !== player || requestToken.get() != expectedToken) {
                    runCatching { player.release() }
                    return@setOnPreparedListener
                }
                playerPrepared = true
                player.setLooping(true)
                player.setVolume(0f, 0f)
                videoWidth = player.videoWidth
                videoHeight = player.videoHeight
                debugLog { "MediaPlayer onPrepared: ${videoWidth}x$videoHeight, source=$sourceLabel" }
                updateVideoTransform()
                if (playbackAllowed && revealAllowed) {
                    runCatching {
                        playerStarted = true
                        player.start()
                        debugLog { "MediaPlayer start 已调用" }
                    }.onFailure { err ->
                        playerStarted = false
                        handlePlaybackFailure(source, "start 失败: ${err.message}")
                    }
                }
            }
            player.setOnErrorListener { what, extra ->
                if (mediaPlayer !== player) return@setOnErrorListener true
                handlePlaybackFailure(source, "onError(what=$what, extra=$extra)")
                true
            }
            debugLog { "MediaPlayer prepareAsync: source=$sourceLabel" }
            player.prepareAsync()
        }.onFailure { err ->
            handlePlaybackFailure(source, "prepareAsync/初始化同步异常: ${err.message}")
        }
    }

    private fun handlePlaybackFailure(
        failedSource: StandbyAnimatedCoverRepository.VideoSource,
        reason: String,
    ) {
        debugLog { "MediaPlayer 失败: $reason, source=${sourceLabelOf(failedSource)}" }
        releasePlayerOnly()
        if (!released && playbackAllowed &&
            failedSource is StandbyAnimatedCoverRepository.VideoSource.LocalFile &&
            !triedRemoteFallback &&
            failedSource.fallbackStreamUrl.isNotBlank()
        ) {
            triedRemoteFallback = true
            boundArtwork?.let { art ->
                StandbyAnimatedCoverRepository.invalidateCachedFile(
                    context = context,
                    videoUrl = art.videoUrl,
                    targetSidePx = maxOf(surfaceWidth, surfaceHeight, 720),
                )
            }
            debugLog { "LocalFile 异常，清理缓存并回退 RemoteUrl=${failedSource.fallbackStreamUrl}" }
            activeSource = StandbyAnimatedCoverRepository.VideoSource.RemoteUrl(failedSource.fallbackStreamUrl)
            maybeStartOrResumePlayer()
        } else {
            failedTrackUrl = boundArtwork?.videoUrl
            debugLog { "无可用兜底视频源，回退静态封面并锁定 failedTrackUrl=$failedTrackUrl" }
            restoreStaticCoverSmoothly(immediately = false, tearDownWhenHidden = true)
        }
    }

    private fun sourceLabelOf(source: StandbyAnimatedCoverRepository.VideoSource): String = when (source) {
        is StandbyAnimatedCoverRepository.VideoSource.LocalFile ->
            "MediaDataSource(FileChannel, ${source.file.name}, bytes=${source.file.length()})"
        is StandbyAnimatedCoverRepository.VideoSource.RemoteUrl ->
            "RemoteUrl(${source.url})"
    }

    private fun pausePlayer() {
        val player = mediaPlayer ?: return
        if (playerPrepared && playerStarted) {
            runCatching {
                if (player.isPlaying) {
                    player.pause()
                }
                playerStarted = false
                debugLog { "MediaPlayer 暂停" }
            }
        }
    }

    private fun releasePlayerOnly() {
        val player = mediaPlayer
        val dataSource = activeMediaDataSource
        mediaPlayer = null
        activeMediaDataSource = null
        playerPrepared = false
        playerStarted = false
        firstFrameShown = false
        videoWidth = 0
        videoHeight = 0
        if (player != null) {
            runCatching {
                player.setSurface(null)
                player.reset()
                player.release()
            }
        }
        if (dataSource != null) {
            runCatching { dataSource.close() }
        }
    }

    private fun cancelStaticRestoreAnimation() {
        // 严禁在动态首帧 280ms 淡出静态封面期间取消动画：同曲目歌词/播放态刷新会频繁触发 update()，
        // 否则会把 staticCoverContainer.alpha 永久冻结在半透明状态导致静态与动态封面叠加。
        when (staticOverlayAnim) {
            StaticOverlayAnim.FADING_OUT_TO_VIDEO -> return
            StaticOverlayAnim.FADING_IN_TO_STATIC -> {
                restoreStaticGeneration++
                staticOverlayAnim = StaticOverlayAnim.NONE
                staticCoverContainer.animate().setListener(null).cancel()
            }
            StaticOverlayAnim.NONE -> Unit
        }
        val preserveMidFade = mediaPlayer != null && playerPrepared && revealAllowed
        if (firstFrameShown) {
            if (staticCoverContainer.alpha > 0.001f) {
                staticCoverContainer.alpha = 0f
            }
        } else if (!preserveMidFade && staticCoverContainer.alpha != 1f) {
            staticCoverContainer.alpha = 1f
        }
    }

    private fun revealFirstFrame(trigger: String) {
        if (firstFrameShown || released) return
        firstFrameShown = true
        val gen = ++restoreStaticGeneration
        staticOverlayAnim = StaticOverlayAnim.FADING_OUT_TO_VIDEO
        val currentAlpha = staticCoverContainer.alpha.coerceIn(0f, 1f)
        val durationMs = (StandbyAodPolicy.ANIMATED_COVER_CROSSFADE_DURATION_MS * currentAlpha)
            .roundToLong()
            .coerceAtLeast(1L)
        debugLog { "首帧就绪($trigger)，淡出 staticCoverContainer (alpha=$currentAlpha -> 0f, durationMs=$durationMs)" }
        boundArtwork?.let { readyArtwork -> onFirstFrameReady?.invoke(readyArtwork) }
        staticCoverContainer.animate().setListener(null).cancel()
        staticCoverContainer.animate()
            .alpha(0f)
            .setDuration(durationMs)
            .setListener(object : android.animation.AnimatorListenerAdapter() {
                private var canceled = false
                override fun onAnimationCancel(animation: android.animation.Animator) {
                    canceled = true
                    if (restoreStaticGeneration == gen &&
                        staticOverlayAnim == StaticOverlayAnim.FADING_OUT_TO_VIDEO
                    ) {
                        staticOverlayAnim = StaticOverlayAnim.NONE
                    }
                }

                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (canceled || released || restoreStaticGeneration != gen) return
                    staticOverlayAnim = StaticOverlayAnim.NONE
                    staticCoverContainer.animate().setListener(null)
                    if (firstFrameShown) {
                        staticCoverContainer.alpha = 0f
                    }
                }
            })
            .start()
    }

    private fun restoreStaticCoverImmediate() {
        restoreStaticGeneration++
        staticOverlayAnim = StaticOverlayAnim.NONE
        staticCoverContainer.animate().setListener(null).cancel()
        staticCoverContainer.alpha = 1f
    }

    private fun restoreStaticCoverSmoothly(immediately: Boolean, tearDownWhenHidden: Boolean) {
        firstFrameShown = false
        if (immediately || !staticCoverContainer.isShown || staticCoverContainer.alpha >= 0.99f) {
            restoreStaticCoverImmediate()
            if (tearDownWhenHidden) {
                releasePlayerOnly()
                hideTextureViewImmediate()
            }
            return
        }
        val gen = ++restoreStaticGeneration
        staticOverlayAnim = StaticOverlayAnim.FADING_IN_TO_STATIC
        debugLog { "平滑恢复 staticCoverContainer 遮盖" }
        staticCoverContainer.animate().setListener(null).cancel()
        staticCoverContainer.animate()
            .alpha(1f)
            .setDuration(StandbyAodPolicy.ANIMATED_COVER_CROSSFADE_DURATION_MS)
            .setListener(object : android.animation.AnimatorListenerAdapter() {
                private var canceled = false
                override fun onAnimationCancel(animation: android.animation.Animator) {
                    canceled = true
                    if (restoreStaticGeneration == gen &&
                        staticOverlayAnim == StaticOverlayAnim.FADING_IN_TO_STATIC
                    ) {
                        staticOverlayAnim = StaticOverlayAnim.NONE
                    }
                }

                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (canceled || released || restoreStaticGeneration != gen) return
                    staticOverlayAnim = StaticOverlayAnim.NONE
                    staticCoverContainer.animate().setListener(null)
                    staticCoverContainer.alpha = 1f
                    if (tearDownWhenHidden && (!playbackAllowed || boundArtwork == null)) {
                        releasePlayerOnly()
                        hideTextureViewImmediate()
                    }
                }
            })
            .start()
    }

    private fun hideTextureViewImmediate() {
        firstFrameShown = false
        textureView.animate().cancel()
        textureView.alpha = 1f
        textureView.visibility = View.GONE
    }

    private var portraitFitMode: Boolean = false
    internal var onFirstFrameReady: ((StandbyAnimatedArtwork) -> Unit)? = null
    internal val isPortraitFitModeForTest: Boolean get() = portraitFitMode
    internal val hasDisplayedVideoFrameForTest: Boolean get() = firstFrameShown && textureView.visibility == View.VISIBLE

    internal fun hasDisplayedVideoFrame(): Boolean = firstFrameShown && textureView.visibility == View.VISIBLE

    internal fun isDisplayingVideoUrl(url: String?): Boolean =
        !url.isNullOrBlank() && firstFrameShown && textureView.visibility == View.VISIBLE && boundArtwork?.videoUrl == url

    internal fun captureLastFrameBitmap(): Bitmap? {
        if (!firstFrameShown || !textureView.isAvailable || textureView.width <= 0 || textureView.height <= 0) {
            return null
        }
        return runCatching { textureView.bitmap }.getOrNull()
    }

    /** 切歌等待新封面期间仅暂停旧视频与在途下载，避免重复取消并保留最后一帧画面不回退不闪空。 */
    internal fun pauseForTrackHandoff() {
        val hadWork = playbackAllowed || currentCancelFlag != null || playerStarted
        playbackAllowed = false
        if (!hadWork) return
        if (currentCancelFlag != null) {
            cancelInFlightDownloads()
        }
        pausePlayer()
    }

    /** 竖屏 3:4 全出血动态封面下，非标准比例视频源改用等比 fit 居中以避免裁切主体。 */
    fun setPortraitFitMode(enabled: Boolean) {
        if (portraitFitMode == enabled) return
        portraitFitMode = enabled
        updateVideoTransform()
    }

    /** 方向切换或容器尺寸变化时就地刷新视频裁剪变换，不重建或重启 MediaPlayer。 */
    fun refreshTransform() {
        updateVideoTransform()
    }

    private fun updateVideoTransform() {
        val viewW = (if (surfaceWidth > 0) surfaceWidth else textureView.width).toFloat()
        val viewH = (if (surfaceHeight > 0) surfaceHeight else textureView.height).toFloat()
        if (viewW <= 1f || viewH <= 1f) return
        val fallbackAspect = boundArtwork?.aspectRatio ?: 1f
        val contentRatio = when {
            videoWidth > 0 && videoHeight > 0 -> videoWidth.toFloat() / videoHeight.toFloat()
            fallbackAspect.isFinite() && fallbackAspect > 0f -> fallbackAspect
            else -> viewW / viewH
        }
        val viewRatio = viewW / viewH
        val fitInside = portraitFitMode && kotlin.math.abs(contentRatio - viewRatio) > 0.03f
        val (scaleX, scaleY, pivotYFraction) = StandbyAodPolicy.computeCropTransformSpec(
            viewWidth = viewW,
            viewHeight = viewH,
            contentWidth = videoWidth,
            contentHeight = videoHeight,
            fallbackAspectRatio = fallbackAspect,
            fitInside = fitInside,
        )
        val matrix = Matrix()
        matrix.setScale(scaleX, scaleY, viewW / 2f, viewH * pivotYFraction)
        textureView.setTransform(matrix)
    }

    private inline fun debugLog(message: () -> String) {
        if (BuildConfig.DEBUG) {
            HookLogger.i("StandbyAnimatedCover", message())
        }
    }
}
