package com.juren233.hyperlyricsenhanced.root.utils

import android.graphics.Bitmap
import com.juren233.hyperlyricsenhanced.common.color.ColorExtractor
import com.juren233.hyperlyricsenhanced.common.color.PerceptualGradient
import java.lang.ref.WeakReference

object CoverColorHelper {

    private const val MIN_GRADIENT_ENDPOINT_DISTANCE = 0.08

    internal enum class PaletteSource {
        ARTWORK_ACTIVE_CACHE,
        ARTWORK_KEYED_CACHE,
        ARTWORK_SIGNATURE_CACHE,
        ARTWORK_EXTRACTED,
        ARTWORK_SAMPLED_FALLBACK,
        KEYED_CACHE,
        ACTIVE_CACHE
    }

    internal data class ResolvedPalette(
        val colors: Pair<IntArray, IntArray>,
        val source: PaletteSource,
        val requestedKey: String,
        val resolvedKey: String?,
        val artworkSignature: Int?
    )

    private data class ArtworkSignature(
        val width: Int,
        val height: Int,
        val sampledPixelHash: Int
    )

    private data class CacheEntry(
        val useGradient: Boolean,
        val artworkSignature: ArtworkSignature,
        val colors: Pair<IntArray, IntArray>
    )

    private val cacheLock = Any()
    private var activeMediaKey: String? = null
    private var cachedKey: String? = null
    private var cachedArtworkSignature: ArtworkSignature? = null
    private var cachedLightColors: IntArray? = null
    private var cachedDarkColors: IntArray? = null
    private val keyedCache = LinkedHashMap<String, CacheEntry>()
    private var artworkKeyBitmap: WeakReference<Bitmap>? = null
    private var artworkKeyGeneration = 0
    private var artworkKeyWidth = 0
    private var artworkKeyHeight = 0
    private var artworkKeyValue = 0

    fun updateMediaSession(
        packageName: String,
        title: String,
        artist: String,
        album: String,
        stableTitle: String? = null,
        stableArtist: String? = null,
        diagnosticSource: String = "unspecified"
    ): String {
        val mediaKey = buildMediaKey(
            packageName = packageName,
            title = title,
            artist = artist,
            album = album,
            stableTitle = stableTitle,
            stableArtist = stableArtist
        )
        synchronized(cacheLock) {
            if (activeMediaKey != mediaKey) {
                val previousMediaKey = activeMediaKey
                val previousCachedKey = cachedKey
                val hadActivePalette = cachedLightColors != null && cachedDarkColors != null
                activeMediaKey = mediaKey
                cachedKey = null
                cachedArtworkSignature = null
                cachedLightColors = null
                cachedDarkColors = null
                CoverColorDiagnostics.logMediaKeyChange(
                    source = diagnosticSource,
                    previousMediaKey = previousMediaKey,
                    mediaKey = mediaKey,
                    previousCachedKey = previousCachedKey,
                    hadActivePalette = hadActivePalette,
                    keyedCacheSize = keyedCache.size
                )
            }
        }
        return mediaKey
    }

    /**
     * Build the cache identity from track metadata, preferring the source-owned identity
     * when MediaSession temporarily publishes the current lyric line as its title.
     */
    internal fun buildMediaKey(
        packageName: String,
        title: String,
        artist: String,
        album: String,
        stableTitle: String? = null,
        stableArtist: String? = null
    ): String {
        val keyTitle = stableTitle?.trim()?.takeIf { it.isNotEmpty() } ?: title
        val keyArtist = stableArtist?.trim()?.takeIf { it.isNotEmpty() } ?: artist
        return listOf(packageName, keyTitle, keyArtist, album)
            .joinToString("\u001F") { it.trim() }
    }

    fun currentMediaKey(): String? = synchronized(cacheLock) { activeMediaKey }

    fun artworkContentKey(bitmap: Bitmap): Int {
        // 同一 Bitmap 对象逐次刷新时复用采样结果；generationId 变化说明像素被改写。
        val generationId = bitmap.generationId
        synchronized(cacheLock) {
            val sameBitmap = artworkKeyBitmap?.get() === bitmap &&
                artworkKeyGeneration == generationId &&
                artworkKeyWidth == bitmap.width &&
                artworkKeyHeight == bitmap.height
            if (sameBitmap) return artworkKeyValue
        }
        val key = bitmap.artworkSignature().hashCode()
        synchronized(cacheLock) {
            artworkKeyBitmap = WeakReference(bitmap)
            artworkKeyGeneration = generationId
            artworkKeyWidth = bitmap.width
            artworkKeyHeight = bitmap.height
            artworkKeyValue = key
        }
        return key
    }

    fun fallbackArtworkColor(bitmap: Bitmap): Int? = runCatching {
        sampledArtworkColor(bitmap.width, bitmap.height, bitmap::getPixel)
    }.getOrElse {
        val softwareCopy = bitmap.copy(Bitmap.Config.ARGB_8888, false)
        try {
            sampledArtworkColor(softwareCopy.width, softwareCopy.height, softwareCopy::getPixel)
        } finally {
            softwareCopy.recycle()
        }
    }

    fun extractColors(bitmap: Bitmap, useGradient: Boolean, songKey: String? = null): Pair<IntArray, IntArray> {
        return resolveArtworkColors(bitmap, useGradient, songKey).colors
    }

    internal fun resolveColors(
        bitmap: Bitmap?,
        useGradient: Boolean,
        songKey: String? = null
    ): ResolvedPalette? {
        if (bitmap != null) return resolveArtworkColors(bitmap, useGradient, songKey)

        val key = buildKey(useGradient, songKey)
        return synchronized(cacheLock) {
            keyedCache[key]?.let { entry ->
                return@synchronized ResolvedPalette(
                    colors = entry.colors,
                    source = PaletteSource.KEYED_CACHE,
                    requestedKey = key,
                    resolvedKey = key,
                    artworkSignature = entry.artworkSignature.hashCode()
                )
            }

            // Text and edge progress share this cache but choose modes independently.
            // Without artwork there is no signature proof for a different song key, and
            // a palette from the opposite mode must not become this request's fallback.
            if (cachedKey != key) return@synchronized null
            val light = cachedLightColors ?: return@synchronized null
            val dark = cachedDarkColors ?: return@synchronized null
            ResolvedPalette(
                colors = Pair(light, dark),
                source = PaletteSource.ACTIVE_CACHE,
                requestedKey = key,
                resolvedKey = cachedKey,
                artworkSignature = cachedArtworkSignature?.hashCode()
            )
        }
    }

    internal fun resolveTextColors(
        bitmap: Bitmap?,
        useGradient: Boolean,
        songKey: String? = null
    ): ResolvedPalette? {
        val resolved = resolveColors(bitmap, useGradient, songKey) ?: return null
        if (!useGradient) return resolved
        val indices = gradientEndpointIndices(resolved.colors.second)
        if (indices.size < 2) return resolved.copy(
            colors = Pair(
                indices.map(resolved.colors.first::get).toIntArray(),
                indices.map(resolved.colors.second::get).toIntArray(),
            )
        )
        val lightColors = PerceptualGradient.threeColorAnchors(
            resolved.colors.first[indices[0]],
            resolved.colors.first[indices[1]],
        )
        val darkColors = PerceptualGradient.threeColorAnchors(
            resolved.colors.second[indices[0]],
            resolved.colors.second[indices[1]],
        )
        return resolved.copy(colors = Pair(lightColors, darkColors))
    }

    private fun resolveArtworkColors(
        bitmap: Bitmap,
        useGradient: Boolean,
        songKey: String?
    ): ResolvedPalette {
        val key = buildKey(useGradient, songKey)
        val artworkSignature = bitmap.artworkSignature()

        synchronized(cacheLock) {
            if (key == cachedKey &&
                artworkSignature == cachedArtworkSignature &&
                cachedLightColors != null &&
                cachedDarkColors != null
            ) {
                return ResolvedPalette(
                    colors = Pair(cachedLightColors!!, cachedDarkColors!!),
                    source = PaletteSource.ARTWORK_ACTIVE_CACHE,
                    requestedKey = key,
                    resolvedKey = cachedKey,
                    artworkSignature = artworkSignature.hashCode()
                )
            }
            keyedCache[key]
                ?.takeIf { it.artworkSignature == artworkSignature }
                ?.let { entry ->
                    cachedKey = key
                    cachedArtworkSignature = artworkSignature
                    cachedLightColors = entry.colors.first
                    cachedDarkColors = entry.colors.second
                    return ResolvedPalette(
                        colors = entry.colors,
                        source = PaletteSource.ARTWORK_KEYED_CACHE,
                        requestedKey = key,
                        resolvedKey = key,
                        artworkSignature = artworkSignature.hashCode()
                    )
                }

            // MediaSession and Lyricon can identify the same artwork with slightly different
            // metadata keys. Reuse the artwork result before running the randomized extractor again.
            keyedCache.entries
                .firstOrNull { (_, entry) ->
                    entry.useGradient == useGradient && entry.artworkSignature == artworkSignature
                }
                ?.let { (_, entry) ->
                    cachedKey = key
                    cachedArtworkSignature = artworkSignature
                    cachedLightColors = entry.colors.first
                    cachedDarkColors = entry.colors.second
                    keyedCache[key] = CacheEntry(useGradient, artworkSignature, entry.colors)
                    trimCache()
                    return ResolvedPalette(
                        colors = entry.colors,
                        source = PaletteSource.ARTWORK_SIGNATURE_CACHE,
                        requestedKey = key,
                        resolvedKey = key,
                        artworkSignature = artworkSignature.hashCode()
                    )
                }
        }

        val result = ColorExtractor.extractThemePalette(bitmap, if (useGradient) 4 else 1)
        val lightColors = result.onWhiteBackground.toIntArray()
        val darkColors = result.onBlackBackground.toIntArray()
        val pair = Pair(lightColors, darkColors)

        synchronized(cacheLock) {
            cachedKey = key
            cachedArtworkSignature = artworkSignature
            cachedLightColors = lightColors
            cachedDarkColors = darkColors
            keyedCache[key] = CacheEntry(useGradient, artworkSignature, pair)
            trimCache()
        }
        return ResolvedPalette(
            colors = pair,
            source = PaletteSource.ARTWORK_EXTRACTED,
            requestedKey = key,
            resolvedKey = key,
            artworkSignature = artworkSignature.hashCode()
        )
    }

    /** Keeps the dominant endpoint and the first representative color with enough perceptual distance. */
    internal fun gradientEndpointIndices(colors: IntArray): IntArray {
        val candidates = ArrayList<Int>(colors.size)
        for (index in colors.indices) {
            if (candidates.none { colors[it] == colors[index] }) {
                candidates += index
            }
        }
        if (candidates.size <= 2) return candidates.toIntArray()
        val first = candidates.first()
        val second = candidates.drop(1).firstOrNull { candidate ->
            PerceptualGradient.oklabDistance(colors[first], colors[candidate]) >=
                MIN_GRADIENT_ENDPOINT_DISTANCE
        } ?: candidates.drop(1).maxBy { candidate ->
            PerceptualGradient.oklabDistance(colors[first], colors[candidate])
        }
        return intArrayOf(first, second)
    }

    /**
     * Resolves the two native gradient slot colors with the same endpoint policy as
     * resolveTextColors: perceptual endpoint selection plus the three-anchor path.
     * Renderers exposing only two gradient slots take the start and end anchors.
     */
    internal fun resolveNativeGradientColors(palette: IntArray): Pair<Int, Int>? {
        val indices = gradientEndpointIndices(palette)
        if (indices.size < 2) return null
        val anchors = PerceptualGradient.threeColorAnchors(
            palette[indices[0]],
            palette[indices[1]],
        )
        return anchors.first() to anchors.last()
    }

    fun getCachedColors(): Pair<IntArray, IntArray>? = synchronized(cacheLock) {
        val light = cachedLightColors ?: return@synchronized null
        val dark = cachedDarkColors ?: return@synchronized null
        Pair(light, dark)
    }

    fun getCachedColors(useGradient: Boolean, songKey: String? = null): Pair<IntArray, IntArray>? =
        synchronized(cacheLock) {
            keyedCache[buildKey(useGradient, songKey)]?.colors
        }

    fun clearCache() {
        synchronized(cacheLock) {
            activeMediaKey = null
            cachedKey = null
            cachedArtworkSignature = null
            cachedLightColors = null
            cachedDarkColors = null
            keyedCache.clear()
            artworkKeyBitmap = null
            artworkKeyGeneration = 0
            artworkKeyWidth = 0
            artworkKeyHeight = 0
            artworkKeyValue = 0
        }
    }

    private fun buildKey(useGradient: Boolean, songKey: String?): String {
        return "${songKey.orEmpty()}_$useGradient"
    }

    private fun Bitmap.artworkSignature(): ArtworkSignature {
        val sampledPixelHash = runCatching {
            sampledArtworkHash(width, height, ::getPixel)
        }.getOrElse {
            val softwareCopy = copy(Bitmap.Config.ARGB_8888, false)
            try {
                sampledArtworkHash(softwareCopy.width, softwareCopy.height, softwareCopy::getPixel)
            } finally {
                softwareCopy.recycle()
            }
        }
        return ArtworkSignature(
            width = width,
            height = height,
            sampledPixelHash = sampledPixelHash
        )
    }

    private fun trimCache() {
        while (keyedCache.size > 8) {
            val firstKey = keyedCache.keys.firstOrNull() ?: return
            keyedCache.remove(firstKey)
        }
    }

    internal fun sampledArtworkHash(
        width: Int,
        height: Int,
        pixelAt: (x: Int, y: Int) -> Int
    ): Int {
        if (width <= 0 || height <= 0) return 0
        val columns = minOf(width, 8)
        val rows = minOf(height, 8)
        var hash = 17
        for (row in 0 until rows) {
            val y = if (rows == 1) 0 else row * (height - 1) / (rows - 1)
            for (column in 0 until columns) {
                val x = if (columns == 1) 0 else column * (width - 1) / (columns - 1)
                hash = 31 * hash + pixelAt(x, y)
            }
        }
        return hash
    }

    internal fun sampledArtworkColor(
        width: Int,
        height: Int,
        pixelAt: (x: Int, y: Int) -> Int
    ): Int? {
        if (width <= 0 || height <= 0) return null
        val columns = minOf(width, 8)
        val rows = minOf(height, 8)
        var totalAlpha = 0L
        var red = 0L
        var green = 0L
        var blue = 0L
        for (row in 0 until rows) {
            val y = if (rows == 1) 0 else row * (height - 1) / (rows - 1)
            for (column in 0 until columns) {
                val x = if (columns == 1) 0 else column * (width - 1) / (columns - 1)
                val color = pixelAt(x, y)
                val alpha = (color ushr 24) and 0xFF
                if (alpha == 0) continue
                totalAlpha += alpha
                red += ((color ushr 16) and 0xFF) * alpha.toLong()
                green += ((color ushr 8) and 0xFF) * alpha.toLong()
                blue += (color and 0xFF) * alpha.toLong()
            }
        }
        if (totalAlpha == 0L) return null
        return (0xFF shl 24) or
            ((red / totalAlpha).toInt() shl 16) or
            ((green / totalAlpha).toInt() shl 8) or
            (blue / totalAlpha).toInt()
    }
}
