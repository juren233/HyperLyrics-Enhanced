/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.common.media

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.ResultReceiver
import com.juren233.hyperlyricsenhanced.common.bridge.forIpc
import com.juren233.hyperlyricsenhanced.common.bridge.sendBroadcastSharingIdentity
import com.juren233.hyperlyricsenhanced.online.cache.OnlineLyricCacheIpc
import com.juren233.hyperlyricsenhanced.utils.LogManager
import java.io.ByteArrayOutputStream

/**
 * 预览歌词上下文单行：用于全屏 Standby 预览展示当前句上下的真实歌词及其对唱/合唱对齐信息。
 */
data class NowPlayingLyricLine(
    val text: String,
    val translation: String = "",
    val roma: String = "",
    val alignedRight: Boolean = false,
    val groupVocals: Boolean = false,
)

/**
 * 系统界面此刻正在显示的那首歌：AOD 与超级岛实际用的歌词行、歌名、歌手和播放器，加上系统媒体会话里的封面，
 * 以及超级岛「应用 logo」样式此刻会用的那张 logo。
 * 设置页的预览拿它代替示例内容；[cover] 只在封面换了（[coverKey] 变了）时随推送传过来，[logo] 同理按 [logoKey]。
 * [logoKey] 不为空而系统界面取不到单色 logo 时，岛上改显示彩色应用图标（[hasLogo] 为 false）。
 */
data class NowPlayingSnapshot(
    val packageName: String,
    val isPlaying: Boolean,
    val title: String,
    val artist: String,
    val lyric: String,
    val translation: String,
    val roma: String,
    val nextLyric: String,
    val coverKey: String,
    val cover: Bitmap? = null,
    val logoKey: String = "",
    val hasLogo: Boolean = false,
    val logoColorful: Boolean = false,
    val logo: Bitmap? = null,
    /** 下一首的歌名、歌手：与岛上「下首歌曲信息预览」同一个查询；播放器不支持或查不到时为空。 */
    val nextSongTitle: String = "",
    val nextSongArtist: String = "",
    val isDuetSong: Boolean = false,
    val lyricAlignedRight: Boolean = false,
    val lyricGroupVocals: Boolean = false,
    val nextLyricAlignedRight: Boolean = false,
    val nextLyricGroupVocals: Boolean = false,
    val prevLyrics: List<NowPlayingLyricLine> = emptyList(),
    val nextLyrics: List<NowPlayingLyricLine> = emptyList(),
)

/**
 * 设置页订阅系统界面的 [NowPlayingSnapshot]。广播只有本应用能发（与「歌词缓存管理」共用的签名级权限
 * [PERMISSION]，API 34 起系统界面再核对发送方 UID）。
 *
 * - 订阅：带上本页的 [IBinder] 令牌和一个 [ResultReceiver]。系统界面立即推一次当前快照，之后只在显示内容变了时推。
 *   令牌所在进程死掉时系统界面收到死亡通知即删掉订阅；另有 [LEASE_MS] 租期兜底，设置页可见期间每 [RENEW_INTERVAL_MS] 续一次。
 * - 退订：同一令牌，系统界面删掉订阅。
 * - 每次推送带系统界面自己的令牌，设置页据此发现系统界面重启并重新订阅。
 * - 封面只在 [NowPlayingSnapshot.coverKey] 变了时推一次不超过 [COVER_MAX_SIDE] 像素的 JPEG；
 *   「应用 logo」只在 [NowPlayingSnapshot.logoKey] 变了时推一次不超过 [LOGO_MAX_SIDE] 像素的 PNG（要保留透明）。
 */
object NowPlayingSnapshotIpc {
    const val ACTION = "com.juren233.hyperlyricsenhanced.action.NOW_PLAYING_SNAPSHOT"
    /** 与歌词缓存请求共用的签名级权限：只有 HyperLyrics 本身持有。 */
    const val PERMISSION = OnlineLyricCacheIpc.PERMISSION
    const val APP_PACKAGE = "com.juren233.hyperlyricsenhanced"
    private const val SYSTEM_UI_PACKAGE = OnlineLyricCacheIpc.SYSTEM_UI_PACKAGE

    /** 系统界面那边一份订阅最长保留多久；设置页可见期间按 [RENEW_INTERVAL_MS] 续。 */
    const val LEASE_MS = 150_000L
    const val RENEW_INTERVAL_MS = 60_000L

    private const val EXTRA_OP = "op"
    private const val EXTRA_TOKEN = "token"
    private const val EXTRA_RECEIVER = "receiver"
    private const val EXTRA_KNOWN_COVER_KEY = "known_cover_key"
    private const val EXTRA_KNOWN_LOGO_KEY = "known_logo_key"
    private const val OP_SUBSCRIBE = "subscribe"
    private const val OP_UNSUBSCRIBE = "unsubscribe"
    private const val KEY_BINDER = "binder"

    private const val KEY_HOST = "host"
    private const val KEY_PACKAGE = "package"
    private const val KEY_PLAYING = "playing"
    private const val KEY_TITLE = "title"
    private const val KEY_ARTIST = "artist"
    private const val KEY_LYRIC = "lyric"
    private const val KEY_TRANSLATION = "translation"
    private const val KEY_ROMA = "roma"
    private const val KEY_NEXT = "next"
    private const val KEY_COVER_KEY = "cover_key"
    private const val KEY_COVER_JPEG = "cover_jpeg"
    private const val KEY_LOGO_KEY = "logo_key"
    private const val KEY_HAS_LOGO = "has_logo"
    private const val KEY_LOGO_COLORFUL = "logo_colorful"
    private const val KEY_LOGO_PNG = "logo_png"
    private const val KEY_NEXT_SONG_TITLE = "next_song_title"
    private const val KEY_NEXT_SONG_ARTIST = "next_song_artist"
    private const val KEY_IS_DUET_SONG = "is_duet_song"
    private const val KEY_LYRIC_ALIGNED_RIGHT = "lyric_aligned_right"
    private const val KEY_LYRIC_GROUP_VOCALS = "lyric_group_vocals"
    private const val KEY_NEXT_LYRIC_ALIGNED_RIGHT = "next_lyric_aligned_right"
    private const val KEY_NEXT_LYRIC_GROUP_VOCALS = "next_lyric_group_vocals"
    private const val KEY_PREV_TEXTS = "prev_texts"
    private const val KEY_PREV_TRANSLATIONS = "prev_translations"
    private const val KEY_PREV_ROMAS = "prev_romas"
    private const val KEY_PREV_ALIGNED_RIGHT = "prev_aligned_right"
    private const val KEY_PREV_GROUP_VOCALS = "prev_group_vocals"
    private const val KEY_NEXT_TEXTS = "next_texts"
    private const val KEY_NEXT_TRANSLATIONS = "next_translations"
    private const val KEY_NEXT_ROMAS = "next_romas"
    private const val KEY_NEXT_ALIGNED_RIGHT = "next_aligned_right"
    private const val KEY_NEXT_GROUP_VOCALS = "next_group_vocals"
    const val RESULT_SNAPSHOT = 1
    private const val COVER_JPEG_QUALITY = 90
    internal const val COVER_MAX_SIDE = 256
    internal const val LOGO_MAX_SIDE = 96
    private const val FINGERPRINT_SIDE = 16
    private const val TAG = "NowPlayingSnapshotIpc"

    /** 一次订阅或退订请求。 */
    sealed interface Request {
        val token: IBinder

        data class Subscribe(
            override val token: IBinder,
            val receiver: ResultReceiver,
            val knownCoverKey: String?,
            val knownLogoKey: String? = null,
        ) : Request

        data class Unsubscribe(override val token: IBinder) : Request
    }

    // ---- 设置页一侧 ----

    fun subscribe(
        context: Context,
        token: IBinder,
        receiver: ResultReceiver,
        knownCoverKey: String?,
        knownLogoKey: String? = null,
    ) {
        send(context, subscribeIntent(token, receiver.forIpc(), knownCoverKey, knownLogoKey))
    }

    fun unsubscribe(context: Context, token: IBinder) {
        send(context, unsubscribeIntent(token))
    }

    internal fun subscribeIntent(
        token: IBinder,
        receiver: ResultReceiver,
        knownCoverKey: String?,
        knownLogoKey: String? = null,
    ): Intent =
        Intent(ACTION)
            .putExtra(EXTRA_OP, OP_SUBSCRIBE)
            .putExtra(EXTRA_TOKEN, binderBundle(token))
            .putExtra(EXTRA_RECEIVER, receiver)
            .putExtra(EXTRA_KNOWN_COVER_KEY, knownCoverKey)
            .putExtra(EXTRA_KNOWN_LOGO_KEY, knownLogoKey)

    internal fun unsubscribeIntent(token: IBinder): Intent =
        Intent(ACTION)
            .putExtra(EXTRA_OP, OP_UNSUBSCRIBE)
            .putExtra(EXTRA_TOKEN, binderBundle(token))

    private fun send(context: Context, intent: Intent) {
        runCatching { context.sendBroadcastSharingIdentity(intent.setPackage(SYSTEM_UI_PACKAGE)) }
            .onFailure { LogManager.w(TAG, "当前播放订阅广播发送失败", it) }
    }

    private fun binderBundle(binder: IBinder) = Bundle().apply { putBinder(KEY_BINDER, binder) }

    /** 推送里系统界面的令牌；系统界面重启后会换一个。 */
    fun hostToken(bundle: Bundle): IBinder? = bundle.getBinder(KEY_HOST)

    // ---- 系统界面一侧 ----

    fun parseRequest(intent: Intent): Request? {
        if (intent.action != ACTION) return null
        val token = intent.getBundleExtra(EXTRA_TOKEN)?.getBinder(KEY_BINDER) ?: return null
        return when (intent.getStringExtra(EXTRA_OP)) {
            OP_SUBSCRIBE -> {
                @Suppress("DEPRECATION")
                val receiver = intent.getParcelableExtra<ResultReceiver>(EXTRA_RECEIVER) ?: return null
                Request.Subscribe(
                    token,
                    receiver,
                    intent.getStringExtra(EXTRA_KNOWN_COVER_KEY),
                    intent.getStringExtra(EXTRA_KNOWN_LOGO_KEY),
                )
            }
            OP_UNSUBSCRIBE -> Request.Unsubscribe(token)
            else -> null
        }
    }

    /** [snapshot] 为 null 表示没有播放器，只带系统界面令牌。 */
    internal fun encode(
        snapshot: NowPlayingSnapshot?,
        coverJpeg: ByteArray?,
        host: IBinder?,
        logoPng: ByteArray? = null,
    ): Bundle = Bundle().apply {
        if (host != null) putBinder(KEY_HOST, host)
        if (snapshot == null) return@apply
        putString(KEY_PACKAGE, snapshot.packageName)
        putBoolean(KEY_PLAYING, snapshot.isPlaying)
        putString(KEY_TITLE, snapshot.title)
        putString(KEY_ARTIST, snapshot.artist)
        putString(KEY_LYRIC, snapshot.lyric)
        putString(KEY_TRANSLATION, snapshot.translation)
        putString(KEY_ROMA, snapshot.roma)
        putString(KEY_NEXT, snapshot.nextLyric)
        putString(KEY_COVER_KEY, snapshot.coverKey)
        if (coverJpeg != null) putByteArray(KEY_COVER_JPEG, coverJpeg)
        putString(KEY_LOGO_KEY, snapshot.logoKey)
        putBoolean(KEY_HAS_LOGO, snapshot.hasLogo)
        putBoolean(KEY_LOGO_COLORFUL, snapshot.logoColorful)
        if (logoPng != null) putByteArray(KEY_LOGO_PNG, logoPng)
        putString(KEY_NEXT_SONG_TITLE, snapshot.nextSongTitle)
        putString(KEY_NEXT_SONG_ARTIST, snapshot.nextSongArtist)
        putBoolean(KEY_IS_DUET_SONG, snapshot.isDuetSong)
        putBoolean(KEY_LYRIC_ALIGNED_RIGHT, snapshot.lyricAlignedRight)
        putBoolean(KEY_LYRIC_GROUP_VOCALS, snapshot.lyricGroupVocals)
        putBoolean(KEY_NEXT_LYRIC_ALIGNED_RIGHT, snapshot.nextLyricAlignedRight)
        putBoolean(KEY_NEXT_LYRIC_GROUP_VOCALS, snapshot.nextLyricGroupVocals)
        putLyricLines(
            lines = snapshot.prevLyrics,
            textsKey = KEY_PREV_TEXTS,
            translationsKey = KEY_PREV_TRANSLATIONS,
            romasKey = KEY_PREV_ROMAS,
            alignedRightKey = KEY_PREV_ALIGNED_RIGHT,
            groupVocalsKey = KEY_PREV_GROUP_VOCALS,
        )
        putLyricLines(
            lines = snapshot.nextLyrics,
            textsKey = KEY_NEXT_TEXTS,
            translationsKey = KEY_NEXT_TRANSLATIONS,
            romasKey = KEY_NEXT_ROMAS,
            alignedRightKey = KEY_NEXT_ALIGNED_RIGHT,
            groupVocalsKey = KEY_NEXT_GROUP_VOCALS,
        )
    }

    /** 没有播放器时为 null；封面、logo 没随这次推送传来时 [NowPlayingSnapshot.cover]、[NowPlayingSnapshot.logo] 为 null。 */
    internal fun decode(bundle: Bundle): NowPlayingSnapshot? {
        val packageName = bundle.getString(KEY_PACKAGE)?.takeIf { it.isNotBlank() } ?: return null
        val cover = bundle.getByteArray(KEY_COVER_JPEG)?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
        }
        val logo = bundle.getByteArray(KEY_LOGO_PNG)?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
        }
        return NowPlayingSnapshot(
            packageName = packageName,
            isPlaying = bundle.getBoolean(KEY_PLAYING),
            title = bundle.getString(KEY_TITLE).orEmpty(),
            artist = bundle.getString(KEY_ARTIST).orEmpty(),
            lyric = bundle.getString(KEY_LYRIC).orEmpty(),
            translation = bundle.getString(KEY_TRANSLATION).orEmpty(),
            roma = bundle.getString(KEY_ROMA).orEmpty(),
            nextLyric = bundle.getString(KEY_NEXT).orEmpty(),
            coverKey = bundle.getString(KEY_COVER_KEY).orEmpty(),
            cover = cover,
            logoKey = bundle.getString(KEY_LOGO_KEY).orEmpty(),
            hasLogo = bundle.getBoolean(KEY_HAS_LOGO),
            logoColorful = bundle.getBoolean(KEY_LOGO_COLORFUL),
            logo = logo,
            nextSongTitle = bundle.getString(KEY_NEXT_SONG_TITLE).orEmpty(),
            nextSongArtist = bundle.getString(KEY_NEXT_SONG_ARTIST).orEmpty(),
            isDuetSong = bundle.getBoolean(KEY_IS_DUET_SONG),
            lyricAlignedRight = bundle.getBoolean(KEY_LYRIC_ALIGNED_RIGHT),
            lyricGroupVocals = bundle.getBoolean(KEY_LYRIC_GROUP_VOCALS),
            nextLyricAlignedRight = bundle.getBoolean(KEY_NEXT_LYRIC_ALIGNED_RIGHT),
            nextLyricGroupVocals = bundle.getBoolean(KEY_NEXT_LYRIC_GROUP_VOCALS),
            prevLyrics = readLyricLines(
                bundle = bundle,
                textsKey = KEY_PREV_TEXTS,
                translationsKey = KEY_PREV_TRANSLATIONS,
                romasKey = KEY_PREV_ROMAS,
                alignedRightKey = KEY_PREV_ALIGNED_RIGHT,
                groupVocalsKey = KEY_PREV_GROUP_VOCALS,
            ),
            nextLyrics = readLyricLines(
                bundle = bundle,
                textsKey = KEY_NEXT_TEXTS,
                translationsKey = KEY_NEXT_TRANSLATIONS,
                romasKey = KEY_NEXT_ROMAS,
                alignedRightKey = KEY_NEXT_ALIGNED_RIGHT,
                groupVocalsKey = KEY_NEXT_GROUP_VOCALS,
            ),
        )
    }

    private fun Bundle.putLyricLines(
        lines: List<NowPlayingLyricLine>,
        textsKey: String,
        translationsKey: String,
        romasKey: String,
        alignedRightKey: String,
        groupVocalsKey: String,
    ) {
        if (lines.isEmpty()) return
        putStringArray(textsKey, Array(lines.size) { lines[it].text })
        putStringArray(translationsKey, Array(lines.size) { lines[it].translation })
        putStringArray(romasKey, Array(lines.size) { lines[it].roma })
        putBooleanArray(alignedRightKey, BooleanArray(lines.size) { lines[it].alignedRight })
        putBooleanArray(groupVocalsKey, BooleanArray(lines.size) { lines[it].groupVocals })
    }

    private fun readLyricLines(
        bundle: Bundle,
        textsKey: String,
        translationsKey: String,
        romasKey: String,
        alignedRightKey: String,
        groupVocalsKey: String,
    ): List<NowPlayingLyricLine> {
        val texts = bundle.getStringArray(textsKey) ?: return emptyList()
        val translations = bundle.getStringArray(translationsKey)
        val romas = bundle.getStringArray(romasKey)
        val alignedRight = bundle.getBooleanArray(alignedRightKey)
        val groupVocals = bundle.getBooleanArray(groupVocalsKey)
        return List(texts.size) { index ->
            NowPlayingLyricLine(
                text = texts[index].orEmpty(),
                translation = translations?.getOrNull(index).orEmpty(),
                roma = romas?.getOrNull(index).orEmpty(),
                alignedRight = alignedRight?.getOrNull(index) == true,
                groupVocals = groupVocals?.getOrNull(index) == true,
            )
        }
    }

    /** 封面缩到 [COVER_MAX_SIDE] 以内再压成 JPEG。 */
    internal fun compressCover(bitmap: Bitmap): ByteArray? = runCatching {
        withScaledSoftware(bitmap, COVER_MAX_SIDE, exact = false) { scaled ->
            ByteArrayOutputStream().use { out ->
                scaled.compress(Bitmap.CompressFormat.JPEG, COVER_JPEG_QUALITY, out)
                out.toByteArray()
            }
        }
    }.getOrNull()

    /** logo 缩到 [LOGO_MAX_SIDE] 以内再压成 PNG，保留透明背景。 */
    internal fun compressLogo(bitmap: Bitmap): ByteArray? = runCatching {
        withScaledSoftware(bitmap, LOGO_MAX_SIDE, exact = false) { scaled ->
            ByteArrayOutputStream().use { out ->
                scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
                out.toByteArray()
            }
        }
    }.getOrNull()

    /**
     * 封面内容的指纹：缩成 16×16 后对像素取哈希。同一张封面每次从媒体会话取出来可能是新的位图对象，
     * 按内容比对才不会换一句歌词就重传一次封面。
     */
    internal fun coverFingerprint(bitmap: Bitmap): String? = runCatching {
        val pixels = IntArray(FINGERPRINT_SIDE * FINGERPRINT_SIDE)
        withScaledSoftware(bitmap, FINGERPRINT_SIDE, exact = true) { scaled ->
            scaled.getPixels(pixels, 0, FINGERPRINT_SIDE, 0, 0, FINGERPRINT_SIDE, FINGERPRINT_SIDE)
        }
        "${bitmap.width}x${bitmap.height}#${Integer.toHexString(pixels.contentHashCode())}"
    }.getOrNull()

    private inline fun <T> withScaledSoftware(bitmap: Bitmap, side: Int, exact: Boolean, block: (Bitmap) -> T): T {
        val software = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && bitmap.config == Bitmap.Config.HARDWARE) {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            bitmap
        }
        val longest = maxOf(software.width, software.height)
        val scaled = when {
            exact -> Bitmap.createScaledBitmap(software, side, side, true)
            longest > side -> {
                val factor = side.toFloat() / longest
                Bitmap.createScaledBitmap(
                    software,
                    (software.width * factor).toInt().coerceAtLeast(1),
                    (software.height * factor).toInt().coerceAtLeast(1),
                    true,
                )
            }
            else -> software
        }
        return try {
            block(scaled)
        } finally {
            if (scaled !== software && scaled !== bitmap) scaled.recycle()
            if (software !== bitmap) software.recycle()
        }
    }
}
