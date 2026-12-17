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

import java.net.URI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

internal data class StandbyHlsVariant(
    val url: String,
    val bandwidth: Int,
    val width: Int,
    val height: Int,
    val codecs: String?,
)

internal data class StandbyHlsByteRange(
    val length: Long,
    val offset: Long,
)

internal data class StandbyHlsSegment(
    val url: String,
    val byteRange: StandbyHlsByteRange?,
)

internal data class StandbyHlsMediaPlaylist(
    val initMapUrl: String?,
    val initMapByteRange: StandbyHlsByteRange?,
    val segments: List<StandbyHlsSegment>,
    val encrypted: Boolean,
) {
    val canAssembleFmp4: Boolean
        get() = !encrypted && initMapUrl != null && segments.isNotEmpty()
}

/**
 * 轻量级 HLS `.m3u8` Master / Media 列表解析器与清晰度选档策略。
 * 保持纯 Kotlin 实现，便于单测验证选档与 BYTERANGE 拼装逻辑。
 */
internal object StandbyHlsPlaylistParser {
    private val ATTR_REGEX = Regex("""([A-Z0-9-]+)=("([^"]*)"|([^,]*))""")
    private const val MAX_PREFERRED_LONG_EDGE_PX = 1440
    private const val MIN_PREFERRED_SHORT_EDGE_PX = 720
    private const val MAX_SAFE_SHORT_EDGE_PX = 1080

    fun isMasterPlaylist(manifestText: String): Boolean =
        manifestText.lineSequence().any { it.trimStart().startsWith("#EXT-X-STREAM-INF:") }

    fun parseMasterPlaylist(manifestText: String, baseUrl: String): List<StandbyHlsVariant> {
        val lines = manifestText.lines()
        val variants = ArrayList<StandbyHlsVariant>()
        var pendingStreamInf: String? = null

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXT-X-STREAM-INF:")) {
                pendingStreamInf = line.removePrefix("#EXT-X-STREAM-INF:")
                continue
            }
            if (line.startsWith("#")) continue
            val attrs = pendingStreamInf
            pendingStreamInf = null
            if (attrs == null) continue

            val attrMap = parseAttributes(attrs)
            val resolvedUrl = resolveUrl(baseUrl, line) ?: continue
            val bandwidth = attrMap["BANDWIDTH"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0
            val (width, height) = parseResolution(attrMap["RESOLUTION"])
            val codecs = attrMap["CODECS"]?.takeIf { it.isNotBlank() }
            variants.add(
                StandbyHlsVariant(
                    url = resolvedUrl,
                    bandwidth = bandwidth,
                    width = width,
                    height = height,
                    codecs = codecs,
                ),
            )
        }
        return variants
    }

    fun selectBestVariant(
        variants: List<StandbyHlsVariant>,
        targetSidePx: Int,
    ): StandbyHlsVariant? {
        if (variants.isEmpty()) return null
        if (variants.size == 1) return variants[0]

        val clampedTarget = targetSidePx
            .takeIf { it > 0 }
            ?.coerceIn(MIN_PREFERRED_SHORT_EDGE_PX, MAX_SAFE_SHORT_EDGE_PX)
            ?: MAX_SAFE_SHORT_EDGE_PX

        // 优先在常规 SDR 编解码中选档（avc1 > hvc1/hev1），避免被分辨率排序先筛进 Dolby Vision (dvh1/dvhe)。
        val nonDolbyVision = variants.filterNot { isDolbyVisionCodec(it.codecs) }.ifEmpty { variants }
        val codecPool = nonDolbyVision
            .filter { codecPreferenceScore(it.codecs) >= 3 && hasReasonableResolution(it) }
            .ifEmpty {
                nonDolbyVision.filter { codecPreferenceScore(it.codecs) >= 2 && hasReasonableResolution(it) }
            }
            .ifEmpty { nonDolbyVision }

        val withResolution = codecPool.filter { it.width > 0 && it.height > 0 }
        val candidates = withResolution.ifEmpty { codecPool }
        val non4k = candidates.filter { max(it.width, it.height) <= MAX_PREFERRED_LONG_EDGE_PX }
        val pool = non4k.ifEmpty {
            // 全都是高于 1440 的档位时，挑尺寸最小的那一档避免 4K 功耗尖刺
            val minEdge = candidates.minOf { max(it.width, it.height) }
            candidates.filter { max(it.width, it.height) == minEdge }
        }

        val adequate = pool.filter { min(it.width, it.height) >= (clampedTarget * 0.72f) }
        val chosenResolutionPool = if (adequate.isNotEmpty()) {
            val bestMinEdge = adequate.minOf { max(it.width, it.height) }
            adequate.filter { max(it.width, it.height) == bestMinEdge }
        } else if (withResolution.isNotEmpty()) {
            val maxAvailableEdge = pool.maxOf { min(it.width, it.height) }
            pool.filter { min(it.width, it.height) == maxAvailableEdge }
        } else {
            pool
        }

        return chosenResolutionPool.maxWithOrNull(
            compareBy<StandbyHlsVariant>(
                { codecPreferenceScore(it.codecs) },
                { -abs(min(it.width, it.height) - clampedTarget) },
                { it.bandwidth },
            ),
        )
    }

    private fun hasReasonableResolution(variant: StandbyHlsVariant): Boolean =
        variant.width <= 0 || variant.height <= 0 || min(variant.width, variant.height) >= 400

    private fun isDolbyVisionCodec(codecs: String?): Boolean {
        if (codecs.isNullOrBlank()) return false
        val lower = codecs.lowercase()
        return lower.contains("dvh1") || lower.contains("dvhe")
    }

    fun parseMediaPlaylist(manifestText: String, baseUrl: String): StandbyHlsMediaPlaylist {
        val lines = manifestText.lines()
        var initMapUrl: String? = null
        var initMapByteRange: StandbyHlsByteRange? = null
        val segments = ArrayList<StandbyHlsSegment>()
        var encrypted = false

        var pendingByteRange: StandbyHlsByteRange? = null
        var expectSegmentUri = false
        val nextOffsetByUrl = HashMap<String, Long>()

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            when {
                line.startsWith("#EXT-X-KEY:") -> {
                    val attrs = parseAttributes(line.removePrefix("#EXT-X-KEY:"))
                    val method = attrs["METHOD"]?.uppercase()
                    if (method != null && method != "NONE") {
                        encrypted = true
                    }
                }
                line.startsWith("#EXT-X-MAP:") -> {
                    if (initMapUrl == null) {
                        val attrs = parseAttributes(line.removePrefix("#EXT-X-MAP:"))
                        val rawUri = attrs["URI"]
                        if (!rawUri.isNullOrBlank()) {
                            initMapUrl = resolveUrl(baseUrl, rawUri)
                            initMapByteRange = parseByteRange(attrs["BYTERANGE"], fallbackOffset = 0L)
                            if (initMapUrl != null && initMapByteRange != null) {
                                nextOffsetByUrl[initMapUrl] =
                                    initMapByteRange.offset + initMapByteRange.length
                            }
                        }
                    }
                }
                line.startsWith("#EXT-X-BYTERANGE:") -> {
                    val spec = line.removePrefix("#EXT-X-BYTERANGE:").trim()
                    val parsed = parseByteRange(spec, fallbackOffset = -1L)
                    if (parsed != null) {
                        pendingByteRange = parsed
                    }
                }
                line.startsWith("#EXTINF:") -> {
                    expectSegmentUri = true
                }
                line.startsWith("#") -> Unit
                expectSegmentUri -> {
                    expectSegmentUri = false
                    val resolvedUrl = resolveUrl(baseUrl, line)
                    val byteRangeSpec = pendingByteRange
                    pendingByteRange = null
                    if (resolvedUrl != null) {
                        val resolvedByteRange = if (byteRangeSpec != null) {
                            val actualOffset = if (byteRangeSpec.offset >= 0L) {
                                byteRangeSpec.offset
                            } else {
                                nextOffsetByUrl[resolvedUrl] ?: 0L
                            }
                            nextOffsetByUrl[resolvedUrl] = actualOffset + byteRangeSpec.length
                            StandbyHlsByteRange(byteRangeSpec.length, actualOffset)
                        } else {
                            null
                        }
                        segments.add(
                            StandbyHlsSegment(
                                url = resolvedUrl,
                                byteRange = resolvedByteRange,
                            ),
                        )
                    }
                }
            }
        }

        return StandbyHlsMediaPlaylist(
            initMapUrl = initMapUrl,
            initMapByteRange = initMapByteRange,
            segments = segments,
            encrypted = encrypted,
        )
    }

    internal fun resolutionBucket(targetSidePx: Int): Int =
        if (targetSidePx > 860) MAX_SAFE_SHORT_EDGE_PX else MIN_PREFERRED_SHORT_EDGE_PX

    private fun codecPreferenceScore(codecs: String?): Int {
        if (codecs.isNullOrBlank()) return 1
        if (isDolbyVisionCodec(codecs)) return 0
        val lower = codecs.lowercase()
        return when {
            lower.contains("avc1") -> 3
            lower.contains("hvc1") || lower.contains("hev1") -> 2
            else -> 1
        }
    }

    private fun parseAttributes(raw: String): Map<String, String> {
        val result = HashMap<String, String>()
        for (match in ATTR_REGEX.findAll(raw)) {
            val key = match.groupValues[1]
            val quoted = match.groupValues[3]
            val unquoted = match.groupValues[4]
            result[key] = quoted.ifEmpty { unquoted }.trim()
        }
        return result
    }

    private fun parseResolution(raw: String?): Pair<Int, Int> {
        if (raw.isNullOrBlank()) return 0 to 0
        val parts = raw.lowercase().split('x')
        if (parts.size != 2) return 0 to 0
        val width = parts[0].trim().toIntOrNull()?.takeIf { it > 0 } ?: return 0 to 0
        val height = parts[1].trim().toIntOrNull()?.takeIf { it > 0 } ?: return 0 to 0
        return width to height
    }

    private fun parseByteRange(raw: String?, fallbackOffset: Long): StandbyHlsByteRange? {
        if (raw.isNullOrBlank()) return null
        val parts = raw.trim().split('@')
        val length = parts[0].trim().toLongOrNull()?.takeIf { it > 0L } ?: return null
        val offset = if (parts.size >= 2) {
            parts[1].trim().toLongOrNull()?.takeIf { it >= 0L } ?: return null
        } else {
            fallbackOffset
        }
        return StandbyHlsByteRange(length = length, offset = offset)
    }

    private fun resolveUrl(baseUrl: String, relativeOrAbsolute: String): String? {
        val clean = relativeOrAbsolute.trim()
        if (clean.isEmpty()) return null
        return runCatching { URI(baseUrl).resolve(clean).toString() }.getOrNull()
    }
}
