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
package com.juren233.hyperlyricsenhanced.common.media

import com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderControlProtocol
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StandbyAnimatedArtworkCacheTest {
    @Test
    fun `accepts official pack and built-in apple music pairs while rejecting unsupported providers`() {
        val appleProvider = OfficialProviderCatalog.OFFICIAL_PROVIDER_PACKAGE_PREFIX + "applemusic"
        assertTrue(
            StandbyAnimatedArtworkCache.isProviderAccepted(
                providerPackageName = appleProvider,
                playerPackageName = OfficialProviderCatalog.APPLE_MUSIC_PACKAGE_NAME,
            ),
        )
        assertTrue(
            StandbyAnimatedArtworkCache.isProviderAccepted(
                providerPackageName = OfficialProviderCatalog.CORE_PACKAGE_NAME,
                playerPackageName = OfficialProviderCatalog.APPLE_MUSIC_PACKAGE_NAME,
            ),
        )
        assertFalse(
            StandbyAnimatedArtworkCache.isProviderAccepted(
                providerPackageName = appleProvider,
                playerPackageName = OfficialProviderCatalog.APPLE_MUSIC_PACKAGE_NAME,
                officialProviderPreference = false,
            ),
        )
        assertFalse(
            StandbyAnimatedArtworkCache.isProviderAccepted(
                providerPackageName = "com.example.untrusted",
                playerPackageName = OfficialProviderCatalog.APPLE_MUSIC_PACKAGE_NAME,
            ),
        )
    }

    @Test
    fun `control protocol encodes decodes and isolates channels`() {
        val encoded = OfficialProviderControlProtocol.encodeAnimatedArtwork(
            currentId = "123456",
            currentTitle = "Song|Title",
            currentArtist = "Artist",
            albumId = "9988",
            videoUrl = "https://cdn.example.com/motion.m3u8?a=1&b=2",
            previewImageUrl = "https://cdn.example.com/preview.jpg",
            aspectRatio = 0.75f,
        )
        assertTrue(OfficialProviderControlProtocol.isReservedFrame(encoded))
        assertEquals(
            OfficialProviderControlProtocol.CHANNEL_ANIMATED_ARTWORK,
            OfficialProviderControlProtocol.frameChannelKey(encoded),
        )
        assertNull(OfficialProviderControlProtocol.decodeNextTrack(encoded))

        val decoded = OfficialProviderControlProtocol.decodeAnimatedArtwork(encoded)
        assertNotNull(decoded)
        assertFalse(decoded!!.clear)
        assertEquals("123456", decoded.currentId)
        assertEquals("Song|Title", decoded.currentTitle)
        assertEquals("9988", decoded.albumId)
        assertEquals("https://cdn.example.com/motion.m3u8?a=1&b=2", decoded.videoUrl)
        assertEquals("https://cdn.example.com/preview.jpg", decoded.previewImageUrl)
        assertEquals(0.75f, decoded.aspectRatio, 0.001f)

        val clearFrame = OfficialProviderControlProtocol.encodeAnimatedArtworkClear(
            currentId = "123456",
            currentTitle = "Song|Title",
            currentArtist = "Artist",
        )
        val decodedClear = OfficialProviderControlProtocol.decodeAnimatedArtwork(clearFrame)
        assertTrue(decodedClear?.clear == true)
        assertEquals("123456", decodedClear?.currentId)
    }

    @Test
    fun `store matches tracks, honors clear frames, expires TTL, and notifies listeners`() {
        var nowMs = 10_000L
        val store = StandbyAnimatedArtworkStore(
            nowMsProvider = { nowMs },
            ttlMs = 60_000L,
            maxEntriesPerPlayer = 2,
        )
        var notifications = 0
        store.addListener { notifications++ }

        val appleProvider = OfficialProviderCatalog.OFFICIAL_PROVIDER_PACKAGE_PREFIX + "applemusic"
        val applePkg = OfficialProviderCatalog.APPLE_MUSIC_PACKAGE_NAME

        val frame1 = OfficialProviderControlProtocol.decodeAnimatedArtwork(
            OfficialProviderControlProtocol.encodeAnimatedArtwork(
                currentId = "id-1",
                currentTitle = "First Song",
                currentArtist = "Artist A",
                albumId = "alb-1",
                videoUrl = "https://cdn.example.com/1.m3u8",
                aspectRatio = 1f,
            ),
        )!!
        assertEquals(
            StandbyAnimatedArtworkStore.ControlResult.UPDATED,
            store.accept(appleProvider, applePkg, frame1),
        )
        assertEquals(1, notifications)

        val keys1 = store.currentTrackKeys("id-1", "First Song", "Artist A")
        assertEquals("https://cdn.example.com/1.m3u8", store.find(applePkg, keys1)?.videoUrl)

        // Track switch with different id does not leak Song 1's artwork
        val keysOther = store.currentTrackKeys("id-other", "Second Song", "Artist B")
        assertNull(store.find(applePkg, keysOther))

        // Clear frame removes matching track and notifies listeners
        val clear1 = OfficialProviderControlProtocol.decodeAnimatedArtwork(
            OfficialProviderControlProtocol.encodeAnimatedArtworkClear(currentId = "id-1"),
        )!!
        assertEquals(
            StandbyAnimatedArtworkStore.ControlResult.CLEARED,
            store.accept(appleProvider, applePkg, clear1),
        )
        assertNull(store.find(applePkg, keys1))
        assertEquals(2, notifications)

        // Re-add and verify TTL expiration
        store.accept(appleProvider, applePkg, frame1)
        nowMs += 65_000L
        assertNull(store.find(applePkg, keys1))
    }
}
