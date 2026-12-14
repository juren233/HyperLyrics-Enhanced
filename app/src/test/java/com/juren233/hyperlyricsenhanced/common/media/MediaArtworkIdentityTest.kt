package com.juren233.hyperlyricsenhanced.common.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaArtworkIdentityTest {
    @Test
    fun cachedArtworkTitleMatchingIsStrictButWhitespaceAndCaseInsensitive() {
        assertEquals(
            true,
            MediaMetadataHelper.artworkTitlesMatch("  Firework ", "firework"),
        )
        assertEquals(
            false,
            MediaMetadataHelper.artworkTitlesMatch("Firework", "Teenage Dream"),
        )
        assertEquals(
            false,
            MediaMetadataHelper.artworkTitlesMatch("", "Firework"),
        )
    }


    @Test
    fun `media id is authoritative across metadata localization changes`() {
        val first = MediaMetadataHelper.buildArtworkCacheKey(
            packageName = "com.example.player",
            mediaId = "song-42",
            title = "Original title",
            artist = "Original artist",
            album = "Original album",
            duration = 180_000L,
        )
        val localized = MediaMetadataHelper.buildArtworkCacheKey(
            packageName = "com.example.player",
            mediaId = "song-42",
            title = "本地化标题",
            artist = "本地化歌手",
            album = "本地化专辑",
            duration = 180_000L,
        )

        assertEquals(first, localized)
    }

    @Test
    fun `stable album identity tolerates temporary title replacement`() {
        val track = MediaMetadataHelper.buildArtworkCacheKey(
            packageName = "com.example.player",
            mediaId = "",
            title = "Song title",
            artist = "Artist",
            album = "Album",
            duration = 201_234L,
        )
        val lyricLineTitle = MediaMetadataHelper.buildArtworkCacheKey(
            packageName = "com.example.player",
            mediaId = "",
            title = "Current lyric sentence",
            artist = "Artist",
            album = "Album",
            duration = 201_234L,
        )

        assertEquals(track, lyricLineTitle)
    }

    @Test
    fun `different packages and durations remain isolated`() {
        val first = MediaMetadataHelper.buildArtworkCacheKey(
            packageName = "com.example.player.one",
            mediaId = "",
            title = "Song",
            artist = "Artist",
            album = "Album",
            duration = 180_000L,
        )
        val otherPackage = MediaMetadataHelper.buildArtworkCacheKey(
            packageName = "com.example.player.two",
            mediaId = "",
            title = "Song",
            artist = "Artist",
            album = "Album",
            duration = 180_000L,
        )
        val otherDuration = MediaMetadataHelper.buildArtworkCacheKey(
            packageName = "com.example.player.one",
            mediaId = "",
            title = "Song",
            artist = "Artist",
            album = "Album",
            duration = 181_000L,
        )

        assertNotEquals(first, otherPackage)
        assertNotEquals(first, otherDuration)
    }

    @Test
    fun `missing identity does not create a reusable artwork key`() {
        assertNull(
            MediaMetadataHelper.buildArtworkCacheKey(
                packageName = "com.example.player",
                mediaId = "",
                title = "",
                artist = "",
                album = "Album only",
                duration = 180_000L,
            )
        )
    }

    @Test
    fun `lyric line title rewrites keep the track identity stable`() {
        fun signature(title: String, mediaId: String = "song-42") =
            MediaMetadataHelper.trackIdentitySignature(
                packageName = "com.example.player",
                mediaId = mediaId,
                title = title,
                artist = "Artist",
                album = "Album",
                duration = 180_000L,
                hasDirectArtwork = false,
            )
        val first = signature("First lyric line")
        assertEquals(first, signature("Second lyric line"))
        assertNotEquals(first, signature("First lyric line", mediaId = "song-43"))

        val albumIdentity = MediaMetadataHelper.trackIdentitySignature(
            packageName = "com.example.player",
            mediaId = "",
            title = "First lyric line",
            artist = "Artist",
            album = "Album",
            duration = 180_000L,
            hasDirectArtwork = false,
        )
        assertEquals(
            albumIdentity,
            MediaMetadataHelper.trackIdentitySignature(
                packageName = "com.example.player",
                mediaId = "",
                title = "Second lyric line",
                artist = "Artist",
                album = "Album",
                duration = 180_000L,
                hasDirectArtwork = false,
            ),
        )
    }

    @Test
    fun `track identity changes when artist duration or artwork arrives`() {
        fun signature(
            artist: String = "Artist",
            album: String = "Album",
            duration: Long = 180_000L,
            hasDirectArtwork: Boolean = false,
        ) = MediaMetadataHelper.trackIdentitySignature(
            packageName = "com.example.player",
            mediaId = "",
            title = "Song",
            artist = artist,
            album = album,
            duration = duration,
            hasDirectArtwork = hasDirectArtwork,
        )
        val base = signature()
        assertNotEquals(base, signature(artist = "Another artist"))
        assertNotEquals(base, signature(duration = 181_000L))
        assertNotEquals(base, signature(hasDirectArtwork = true))
        assertEquals(base, signature(album = "Another album"))
    }

    @Test
    fun `track identity ignores title without album or media id`() {
        fun signature(title: String, duration: Long = 180_000L) =
            MediaMetadataHelper.trackIdentitySignature(
                packageName = "com.example.player",
                mediaId = "",
                title = title,
                artist = "Artist",
                album = "",
                duration = duration,
                hasDirectArtwork = false,
            )
        assertEquals(signature("First lyric line"), signature("Second lyric line"))
        // 没有时长只能退回标题规则，这种情况无法避免逐句变化。
        assertNotEquals(
            signature("First lyric line", duration = 0L),
            signature("Second lyric line", duration = 0L),
        )
    }

    @Test
    fun `missing media identity yields no signature`() {
        assertNull(
            MediaMetadataHelper.trackIdentitySignature(
                packageName = "com.example.player",
                mediaId = "",
                title = "",
                artist = "",
                album = "Album only",
                duration = 180_000L,
                hasDirectArtwork = true,
            )
        )
    }

    @Test
    fun `mzstatic artwork uri upgrades below 1024 and leaves non-mzstatic or high-res untouched`() {
        assertEquals(
            "https://is1-ssl.mzstatic.com/image/thumb/Music126/v4/aa/bb/cc/1200x1200bb.jpg",
            MediaMetadataHelper.upgradeArtworkUriForHighRes(
                "https://is1-ssl.mzstatic.com/image/thumb/Music126/v4/aa/bb/cc/512x512bb.jpg"
            ),
        )
        assertEquals(
            "https://is2-ssl.mzstatic.com/image/thumb/Music/1200x1200bb.webp?w=1#frag",
            MediaMetadataHelper.upgradeArtworkUriForHighRes(
                "  https://is2-ssl.mzstatic.com/image/thumb/Music/600x600bb.webp?w=1#frag "
            ),
        )
        assertNull(
            MediaMetadataHelper.upgradeArtworkUriForHighRes(
                "https://is1-ssl.mzstatic.com/image/thumb/Music/1024x1024bb.jpg"
            )
        )
        assertNull(
            MediaMetadataHelper.upgradeArtworkUriForHighRes(
                "https://is1-ssl.mzstatic.com/image/thumb/Music/1200x1200bb.jpg"
            )
        )
        assertNull(
            MediaMetadataHelper.upgradeArtworkUriForHighRes(
                "https://evil-mzstatic.com/image/thumb/Music/512x512bb.jpg"
            )
        )
        assertNull(
            MediaMetadataHelper.upgradeArtworkUriForHighRes(
                "https://example.com/512x512bb.jpg"
            )
        )
        assertNull(
            MediaMetadataHelper.upgradeArtworkUriForHighRes(
                "content://media/external/audio/albumart/512x512bb.jpg"
            )
        )
    }
}
