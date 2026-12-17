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

import com.juren233.hyperlyricsenhanced.provider.OfficialProviderAnimatedArtworkFrame
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicLong

internal data class StandbyAnimatedArtwork(
    val currentId: String,
    val currentTitle: String,
    val currentArtist: String,
    val albumId: String,
    val videoUrl: String,
    val previewImageUrl: String,
    val aspectRatio: Float,
)

internal class StandbyAnimatedArtworkStore(
    private val nowMsProvider: () -> Long = { System.currentTimeMillis() },
    private val ttlMs: Long = DEFAULT_TTL_MS,
    private val maxEntriesPerPlayer: Int = DEFAULT_MAX_ENTRIES_PER_PLAYER,
) {
    enum class ControlResult {
        UPDATED,
        CLEARED,
        REJECTED_UNSUPPORTED_PROVIDER,
        REJECTED_FRAME,
    }

    data class TrackKey(
        val mediaId: String,
        val normalizedTitle: String,
        val normalizedArtist: String,
    )

    private data class StoredEntry(
        val artwork: StandbyAnimatedArtwork,
        val normalizedTitle: String,
        val normalizedArtist: String,
        val updatedAtMs: Long,
    )

    private val lock = Any()
    private val entriesByPlayer = LinkedHashMap<String, ArrayList<StoredEntry>>()
    private val revisionCounter = AtomicLong(0L)
    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    val revision: Long
        get() = revisionCounter.get()

    fun addListener(listener: () -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    fun accept(
        providerPackageName: String,
        playerPackageName: String,
        frame: OfficialProviderAnimatedArtworkFrame,
        officialProviderPreference: Boolean? = null,
    ): ControlResult {
        if (!isProviderAccepted(providerPackageName, playerPackageName, officialProviderPreference)) {
            return ControlResult.REJECTED_UNSUPPORTED_PROVIDER
        }

        val normalizedTitle = normalizeText(frame.currentTitle)
        val normalizedArtist = normalizeText(frame.currentArtist)
        val normalizedId = frame.currentId.trim()

        if (frame.clear) {
            var changed = false
            synchronized(lock) {
                val playerEntries = entriesByPlayer[playerPackageName]
                if (playerEntries != null) {
                    if (normalizedId.isEmpty() && normalizedTitle.isEmpty()) {
                        changed = playerEntries.isNotEmpty()
                        entriesByPlayer.remove(playerPackageName)
                    } else {
                        val iter = playerEntries.iterator()
                        while (iter.hasNext()) {
                            if (matchesIdentity(iter.next(), normalizedId, normalizedTitle, normalizedArtist)) {
                                iter.remove()
                                changed = true
                            }
                        }
                        if (playerEntries.isEmpty()) {
                            entriesByPlayer.remove(playerPackageName)
                        }
                    }
                }
            }
            if (changed) {
                revisionCounter.incrementAndGet()
                notifyListeners()
            }
            return ControlResult.CLEARED
        }

        val videoUrl = frame.videoUrl.trim()
        if (videoUrl.isEmpty() || (normalizedId.isEmpty() && normalizedTitle.isEmpty())) {
            return ControlResult.REJECTED_FRAME
        }

        val artwork = StandbyAnimatedArtwork(
            currentId = normalizedId,
            currentTitle = frame.currentTitle.trim(),
            currentArtist = frame.currentArtist.trim(),
            albumId = frame.albumId.trim(),
            videoUrl = videoUrl,
            previewImageUrl = frame.previewImageUrl.trim(),
            aspectRatio = frame.aspectRatio.takeIf { it.isFinite() && it > 0f } ?: 1f,
        )
        val entry = StoredEntry(
            artwork = artwork,
            normalizedTitle = normalizedTitle,
            normalizedArtist = normalizedArtist,
            updatedAtMs = nowMsProvider(),
        )

        synchronized(lock) {
            val playerEntries = entriesByPlayer.getOrPut(playerPackageName) { ArrayList() }
            purgeExpiredLocked(playerEntries, entry.updatedAtMs)
            val iter = playerEntries.iterator()
            while (iter.hasNext()) {
                if (matchesIdentity(iter.next(), normalizedId, normalizedTitle, normalizedArtist)) {
                    iter.remove()
                }
            }
            playerEntries.add(entry)
            while (playerEntries.size > maxEntriesPerPlayer) {
                playerEntries.removeAt(0)
            }
        }
        revisionCounter.incrementAndGet()
        notifyListeners()
        return ControlResult.UPDATED
    }

    fun find(
        playerPackageName: String,
        currentTracks: Collection<TrackKey>,
    ): StandbyAnimatedArtwork? {
        if (playerPackageName.isBlank() || currentTracks.isEmpty()) return null
        val nowMs = nowMsProvider()
        synchronized(lock) {
            val playerEntries = entriesByPlayer[playerPackageName] ?: return null
            purgeExpiredLocked(playerEntries, nowMs)
            if (playerEntries.isEmpty()) {
                entriesByPlayer.remove(playerPackageName)
                return null
            }

            // Pass 1: exact mediaId match (strongest track identity).
            for (track in currentTracks) {
                if (track.mediaId.isBlank()) continue
                for (i in playerEntries.lastIndex downTo 0) {
                    val entry = playerEntries[i]
                    if (entry.artwork.currentId.isNotEmpty() && entry.artwork.currentId == track.mediaId) {
                        touchLruLocked(playerEntries, i)
                        return entry.artwork
                    }
                }
            }

            // Pass 2: normalized title + artist match.
            for (track in currentTracks) {
                if (track.normalizedTitle.isBlank()) continue
                for (i in playerEntries.lastIndex downTo 0) {
                    val entry = playerEntries[i]
                    if (entry.normalizedTitle != track.normalizedTitle) continue
                    val artistMatches = entry.normalizedArtist.isEmpty() ||
                        track.normalizedArtist.isEmpty() ||
                        entry.normalizedArtist == track.normalizedArtist
                    if (artistMatches) {
                        touchLruLocked(playerEntries, i)
                        return entry.artwork
                    }
                }
            }
            return null
        }
    }

    fun clearPlayers(playerPackages: Collection<String>) {
        if (playerPackages.isEmpty()) return
        var changed = false
        synchronized(lock) {
            for (pkg in playerPackages) {
                if (entriesByPlayer.remove(pkg) != null) {
                    changed = true
                }
            }
        }
        if (changed) {
            revisionCounter.incrementAndGet()
            notifyListeners()
        }
    }

    fun currentTrackKeys(
        mediaId: String?,
        title: String?,
        artist: String?,
        lyricTitle: String? = null,
        lyricArtist: String? = null,
    ): List<TrackKey> {
        val result = ArrayList<TrackKey>(2)
        val cleanId = mediaId?.trim().orEmpty()
        val normTitle = normalizeText(title)
        val normArtist = normalizeText(artist)
        if (cleanId.isNotEmpty() || normTitle.isNotEmpty()) {
            result.add(TrackKey(cleanId, normTitle, normArtist))
        }
        val normLyricTitle = normalizeText(lyricTitle)
        val normLyricArtist = normalizeText(lyricArtist ?: artist)
        if (normLyricTitle.isNotEmpty() &&
            (normLyricTitle != normTitle || normLyricArtist != normArtist)
        ) {
            result.add(TrackKey(cleanId, normLyricTitle, normLyricArtist))
        }
        return result
    }

    internal fun isProviderAccepted(
        providerPackageName: String,
        playerPackageName: String,
        officialProviderPreference: Boolean? = null,
    ): Boolean {
        if (OfficialProviderCatalog.isOfficialProviderPair(providerPackageName, playerPackageName) &&
            officialProviderPreference != false
        ) {
            return true
        }
        if (providerPackageName == OfficialProviderCatalog.CORE_PACKAGE_NAME &&
            playerPackageName == OfficialProviderCatalog.SALT_PLAYER_PACKAGE_NAME
        ) {
            return true
        }
        if (providerPackageName == OfficialProviderCatalog.CORE_PACKAGE_NAME &&
            playerPackageName == OfficialProviderCatalog.APPLE_MUSIC_PACKAGE_NAME &&
            officialProviderPreference != false
        ) {
            return true
        }
        return false
    }

    private fun purgeExpiredLocked(entries: MutableList<StoredEntry>, nowMs: Long) {
        val iter = entries.iterator()
        while (iter.hasNext()) {
            val age = nowMs - iter.next().updatedAtMs
            if (age < 0L || age > ttlMs) {
                iter.remove()
            }
        }
    }

    private fun touchLruLocked(entries: ArrayList<StoredEntry>, index: Int) {
        if (index != entries.lastIndex) {
            val item = entries.removeAt(index)
            entries.add(item)
        }
    }

    private fun matchesIdentity(
        entry: StoredEntry,
        normalizedId: String,
        normalizedTitle: String,
        normalizedArtist: String,
    ): Boolean {
        if (normalizedId.isNotEmpty() && entry.artwork.currentId.isNotEmpty()) {
            return entry.artwork.currentId == normalizedId
        }
        if (normalizedTitle.isEmpty() || entry.normalizedTitle != normalizedTitle) {
            return false
        }
        return normalizedArtist.isEmpty() ||
            entry.normalizedArtist.isEmpty() ||
            entry.normalizedArtist == normalizedArtist
    }

    private fun notifyListeners() {
        for (listener in listeners) {
            listener.invoke()
        }
    }

    private fun normalizeText(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return ""
        return Normalizer.normalize(trimmed, Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT)
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }

    companion object {
        const val DEFAULT_TTL_MS: Long = 2L * 60L * 60L * 1000L
        const val DEFAULT_MAX_ENTRIES_PER_PLAYER: Int = 16
        private val WHITESPACE_REGEX = Regex("\\s+")
    }
}

internal object StandbyAnimatedArtworkCache {
    private val store = StandbyAnimatedArtworkStore()

    val revision: Long
        get() = store.revision

    fun addListener(listener: () -> Unit) = store.addListener(listener)

    fun removeListener(listener: () -> Unit) = store.removeListener(listener)

    fun accept(
        providerPackageName: String,
        playerPackageName: String,
        frame: OfficialProviderAnimatedArtworkFrame,
        officialProviderPreference: Boolean? = null,
    ): StandbyAnimatedArtworkStore.ControlResult =
        store.accept(providerPackageName, playerPackageName, frame, officialProviderPreference)

    fun find(
        playerPackageName: String,
        currentTracks: Collection<StandbyAnimatedArtworkStore.TrackKey>,
    ): StandbyAnimatedArtwork? = store.find(playerPackageName, currentTracks)

    fun clearPlayers(playerPackages: Collection<String>) = store.clearPlayers(playerPackages)

    fun currentTrackKeys(
        mediaId: String?,
        title: String?,
        artist: String?,
        lyricTitle: String? = null,
        lyricArtist: String? = null,
    ): List<StandbyAnimatedArtworkStore.TrackKey> =
        store.currentTrackKeys(mediaId, title, artist, lyricTitle, lyricArtist)

    internal fun isProviderAccepted(
        providerPackageName: String,
        playerPackageName: String,
        officialProviderPreference: Boolean? = null,
    ): Boolean = store.isProviderAccepted(providerPackageName, playerPackageName, officialProviderPreference)
}
