/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.common.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Looper
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderNextTrackFrame
import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MediaMetadataHelperNextLookupCacheTest {

    private lateinit var context: Context
    private lateinit var mediaSession: MediaSession
    private lateinit var sessionManager: MediaSessionManager
    private val playerPkg = OfficialProviderCatalog.SALT_PLAYER_PACKAGE_NAME

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        NextTrackMetadataCache.clearPlayers(setOf(playerPkg))
        MediaMetadataHelper.clearArtworkResolution()
        mediaSession = MediaSession(context, "NextLookupCacheTest").apply { isActive = true }
        shadowOf(mediaSession.controller).setPackageName(playerPkg)
        publishSessionState(currentTitle = "第一首", activeQueueId = 1L)
        sessionManager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        shadowOf(sessionManager).addController(mediaSession.controller)
        // 触发一次会话注册，让 ControllerCallback 挂载到当前会话并保持存活。
        MediaMetadataHelper.getMediaInfo(context, playerPkg)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
    }

    @After
    fun tearDown() {
        mediaSession.release()
        NextTrackMetadataCache.clearPlayers(setOf(playerPkg))
        MediaMetadataHelper.clearArtworkResolution()
    }

    private fun publishSessionState(currentTitle: String, activeQueueId: Long) {
        val metadata = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, "id-$currentTitle")
            .putString(MediaMetadata.METADATA_KEY_TITLE, currentTitle)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, "歌手A")
            .build()
        val playbackState = PlaybackState.Builder()
            .setState(PlaybackState.STATE_PLAYING, 1_000L, 1f)
            .setActiveQueueItemId(activeQueueId)
            .build()
        mediaSession.setMetadata(metadata)
        mediaSession.setPlaybackState(playbackState)
        val cs = shadowOf(mediaSession.controller)
        cs.setMetadata(metadata)
        cs.setPlaybackState(playbackState)
    }

    @Test
    fun cachesHitsWithinTtlAndInvalidatesOnTrackProviderRevisionActiveItemAndSessionChanges() {
        val trackA = MediaMetadataHelper.MediaInfo(title = "第一首", artist = "歌手A", duration = 200_000L)
        NextTrackMetadataCache.accept(
            providerPackageName = OfficialProviderCatalog.CORE_PACKAGE_NAME,
            playerPackageName = playerPkg,
            frame = OfficialProviderNextTrackFrame(
                clear = false,
                currentId = "id-第一首",
                currentTitle = "第一首",
                currentArtist = "歌手A",
                nextId = "n1",
                nextTitle = "Provider下一首V1",
                nextArtist = "歌手P",
                nextAlbum = "",
                nextDurationMs = 180_000L,
            ),
        )

        // 1. 首次查询：执行 1 次真实 lookupNextMedia 并写入缓存
        val first = MediaMetadataHelper.getNextMediaLookup(context, playerPkg, trackA)
        assertEquals("provider_cache_hit", first.reason)
        assertEquals("Provider下一首V1", first.mediaInfo.title)
        assertEquals(1, MediaMetadataHelper.nextLookupQueriesForTest)

        // 2. 连续重复查询（包括只变进度位置、activeQueueItemId 未变的播放态 tick）：命中缓存，不再重查
        repeat(5) {
            val cached = MediaMetadataHelper.getNextMediaLookup(context, playerPkg, trackA)
            assertEquals("Provider下一首V1", cached.mediaInfo.title)
        }
        val tickState = PlaybackState.Builder()
            .setState(PlaybackState.STATE_PLAYING, 3_500L, 1f)
            .setActiveQueueItemId(1L)
            .build()
        shadowOf(mediaSession.controller).executeOnPlaybackStateChanged(tickState)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
        assertEquals("Provider下一首V1", MediaMetadataHelper.getNextMediaLookup(context, playerPkg, trackA).mediaInfo.title)
        assertEquals("同一曲目且未变更队列/版本时不应再次执行 lookupNextMedia", 1, MediaMetadataHelper.nextLookupQueriesForTest)

        // 3. 换曲（不同 MediaInfo 身份）-> 立刻重查一次；随后切回 trackA 进行后续同曲失效测试
        publishSessionState(currentTitle = "第二首", activeQueueId = 2L)
        val trackB = MediaMetadataHelper.MediaInfo(title = "第二首", artist = "歌手B", duration = 190_000L)
        val switchedTrack = MediaMetadataHelper.getNextMediaLookup(context, playerPkg, trackB)
        assertEquals("provider_miss_queue_empty", switchedTrack.reason)
        assertEquals(2, MediaMetadataHelper.nextLookupQueriesForTest)
        publishSessionState(currentTitle = "第一首", activeQueueId = 1L)

        // 4. 同曲目 trackA 期间收到 NextTrackMetadataCache.accept 新帧 -> revision 变化立刻失效重查并得到 V2
        NextTrackMetadataCache.accept(
            providerPackageName = OfficialProviderCatalog.CORE_PACKAGE_NAME,
            playerPackageName = playerPkg,
            frame = OfficialProviderNextTrackFrame(
                clear = false,
                currentId = "id-第一首",
                currentTitle = "第一首",
                currentArtist = "歌手A",
                nextId = "n2",
                nextTitle = "Provider下一首V2",
                nextArtist = "歌手P",
                nextAlbum = "",
                nextDurationMs = 180_000L,
            ),
        )
        val afterRevision = MediaMetadataHelper.getNextMediaLookup(context, playerPkg, trackA)
        assertEquals("Provider下一首V2", afterRevision.mediaInfo.title)
        assertEquals(3, MediaMetadataHelper.nextLookupQueriesForTest)

        // 5. activeQueueItemId 发生变化 -> 回调失效并在下一次查询重查，同时原子递增 nextMediaRevision
        val revBeforeQueueItem = MediaMetadataHelper.nextMediaRevision
        val changedQueueState = PlaybackState.Builder()
            .setState(PlaybackState.STATE_PLAYING, 4_000L, 1f)
            .setActiveQueueItemId(99L)
            .build()
        shadowOf(mediaSession.controller).executeOnPlaybackStateChanged(changedQueueState)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
        assertEquals(revBeforeQueueItem + 1, MediaMetadataHelper.nextMediaRevision)
        assertEquals("Provider下一首V2", MediaMetadataHelper.getNextMediaLookup(context, playerPkg, trackA).mediaInfo.title)
        assertEquals(4, MediaMetadataHelper.nextLookupQueriesForTest)

        // 5b. invalidateNextMediaLookup 与 onMetadataChanged 同样原子递增 nextMediaRevision
        val revBeforeInvalidate = MediaMetadataHelper.nextMediaRevision
        MediaMetadataHelper.invalidateNextMediaLookup(playerPkg)
        assertEquals(revBeforeInvalidate + 1, MediaMetadataHelper.nextMediaRevision)
        val revBeforeMetaChanged = MediaMetadataHelper.nextMediaRevision
        shadowOf(mediaSession.controller).executeOnMetadataChanged(mediaSession.controller.metadata)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
        assertEquals(revBeforeMetaChanged + 1, MediaMetadataHelper.nextMediaRevision)

        // 6. NextTrackMetadataCache.clearPlayers -> revision 变化立刻失效并回到队列检查
        NextTrackMetadataCache.clearPlayers(setOf(playerPkg))
        val afterClear = MediaMetadataHelper.getNextMediaLookup(context, playerPkg, trackA)
        assertEquals("provider_miss_queue_empty", afterClear.reason)
        assertEquals(5, MediaMetadataHelper.nextLookupQueriesForTest)

        // 7. 失败结果也有短缓存 (1s)，连续调不重查；推进超过 TTL 后失效重查
        assertEquals("provider_miss_queue_empty", MediaMetadataHelper.getNextMediaLookup(context, playerPkg, trackA).reason)
        assertEquals(5, MediaMetadataHelper.nextLookupQueriesForTest)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        MediaMetadataHelper.getNextMediaLookup(context, playerPkg, trackA)
        assertEquals(6, MediaMetadataHelper.nextLookupQueriesForTest)

        // 8. 清控制器触发 OnActiveSessionsChanged -> 立刻失效重查得到 controller_missing
        shadowOf(sessionManager).clearControllers()
        val afterDisconnect = MediaMetadataHelper.getNextMediaLookup(context, playerPkg, trackA)
        assertEquals("controller_missing", afterDisconnect.reason)
        assertEquals(7, MediaMetadataHelper.nextLookupQueriesForTest)
    }

    @Test
    fun cachedArtworkUriIsNotRedownloadedAfterMediaInfoCacheExpires() {
        val sampleBitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.MAGENTA)
        }
        val pngBytes = ByteArrayOutputStream().use { out ->
            sampleBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }
        sampleBitmap.recycle()

        val httpHits = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/cover/512x512bb.png") { exchange ->
            httpHits.incrementAndGet()
            exchange.sendResponseHeaders(200, pngBytes.size.toLong())
            exchange.responseBody.use { it.write(pngBytes) }
        }
        server.start()
        try {
            val uri = "http://127.0.0.1:${server.address.port}/cover/512x512bb.png"
            val metadata = MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, "uri-cache-song")
                .putString(MediaMetadata.METADATA_KEY_TITLE, "URI Cache Song")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "Artist")
                .putString(MediaMetadata.METADATA_KEY_ALBUM_ART_URI, uri)
                .build()
            mediaSession.setMetadata(metadata)
            shadowOf(mediaSession.controller).setMetadata(metadata)

            val resolvedLatch = CountDownLatch(1)
            MediaMetadataHelper.setArtworkResolvedListener { resolvedLatch.countDown() }
            MediaMetadataHelper.clearMediaInfoCache()
            MediaMetadataHelper.getMediaInfo(context, playerPkg)

            val deadline = System.currentTimeMillis() + 3_000L
            while (resolvedLatch.count > 0 && System.currentTimeMillis() < deadline) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
                if (resolvedLatch.count > 0) Thread.sleep(15)
            }
            assertEquals("首次加载必须解析完成", 0L, resolvedLatch.count)
            assertEquals(1, MediaMetadataHelper.artworkUriLoadSchedulesForTest)
            assertEquals(1, httpHits.get())

            // 模拟 30 秒 MEDIA_INFO_CACHE_TTL_MS 过期后再次查询：同一 URI 已缓存，绝不再调度重复下载。
            MediaMetadataHelper.clearMediaInfoCache()
            val secondInfo = MediaMetadataHelper.getMediaInfo(context, playerPkg)
            assertNotNull(secondInfo.albumArt)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            assertEquals("已缓存 URI 不应重复调度下载", 1, MediaMetadataHelper.artworkUriLoadSchedulesForTest)
            assertEquals("HTTP 服务端不应收到第 2 次请求", 1, httpHits.get())

            // clearArtworkResolution 清空缓存后再次查询：应当重新调度加载。
            val secondLatch = CountDownLatch(1)
            MediaMetadataHelper.clearArtworkResolution()
            MediaMetadataHelper.setArtworkResolvedListener { secondLatch.countDown() }
            MediaMetadataHelper.getMediaInfo(context, playerPkg)
            val secondDeadline = System.currentTimeMillis() + 3_000L
            while (secondLatch.count > 0 && System.currentTimeMillis() < secondDeadline) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
                if (secondLatch.count > 0) Thread.sleep(15)
            }
            assertEquals(0L, secondLatch.count)
            assertEquals(1, MediaMetadataHelper.artworkUriLoadSchedulesForTest)
            assertEquals(2, httpHits.get())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun dumpMetadataKeysHandlesNullKeysAndThrowingReadersWithoutInterruptingGetMediaInfo() {
        val throwingIterable = Iterable<String?> {
            throw IllegalStateException("corrupted keySet")
        }
        assertEquals(
            "",
            MediaMetadataHelper.formatMetadataDumpEntries(
                keys = throwingIterable,
                readString = { null },
                readLong = { null },
            ),
        )

        val formatted = MediaMetadataHelper.formatMetadataDumpEntries(
            keys = listOf("zeta.num", null, "alpha.text", "broken.key", "zero.num"),
            readString = { key ->
                when (key) {
                    "alpha.text" -> "Line1\nLine2"
                    "broken.key" -> throw IllegalArgumentException("bad string")
                    else -> null
                }
            },
            readLong = { key ->
                when (key) {
                    "zeta.num" -> 42L
                    "zero.num" -> 0L
                    "broken.key" -> throw IllegalArgumentException("bad long")
                    else -> null
                }
            },
        )
        assertEquals(
            "alpha.text=\"Line1 Line2\"; broken.key=<non-text>; zero.num=<non-text>; zeta.num=42",
            formatted,
        )

        val metadata = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, "qq-null-key-id")
            .putString(MediaMetadata.METADATA_KEY_TITLE, "QQ Null Key Song")
            .putString(MediaMetadata.METADATA_KEY_ARTIST, "QQ Artist")
            .build()
        val bundleField = MediaMetadata::class.java.getDeclaredField("mBundle").apply { isAccessible = true }
        val bundle = bundleField.get(metadata) as android.os.Bundle
        val mapField = android.os.BaseBundle::class.java.getDeclaredField("mMap").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val backingMap = mapField.get(bundle) as MutableMap<String?, Any?>
        backingMap[null] = "malformed-null-key"

        mediaSession.setMetadata(metadata)
        shadowOf(mediaSession.controller).setMetadata(metadata)
        MediaMetadataHelper.clearMediaInfoCache()

        val result = MediaMetadataHelper.getMediaInfo(context, playerPkg)
        assertEquals("QQ Null Key Song", result.title)
        assertEquals("QQ Artist", result.artist)
    }
}
