/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.source

import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/**
 * Extracts songwriter / lyricist / composer credits from third-party lyrics and injects them into
 * Apple Music TTML's native `<iTunesMetadata><songwriters><songwriter>...</songwriter></songwriters></iTunesMetadata>`
 * block so Apple Music renders the footer at the end of the Lyric View in its exact native style.
 */
internal object LyricSongwriterExtractor {
    private const val ITUNES_METADATA_NS = "http://music.apple.com/lyric-ttml-internal"
    private const val HEAD_CREDIT_SCAN_LIMIT = 12
    private const val TAIL_CREDIT_SCAN_LIMIT = 5
    private const val MAX_CREDIT_LINE_LENGTH = 120
    private const val MAX_SONGWRITERS = 16

    private val TTML_SONGWRITER_META_KEYS = setOf(
        "songwriter",
        "songwriters",
        "lyricist",
        "lyricists",
        "composer",
        "composers",
        "writer",
        "writers",
    )

    private val TTML_ARTIST_META_KEYS = setOf(
        "artists",
        "artist",
    )

    private val COLON_CREDIT_REGEX = Regex(
        pattern = "^\\s*(?:" +
            "作词\\s*[/／·・、&＆]?\\s*作曲|" +
            "作詞\\s*[/／·・、&＆]?\\s*作曲|" +
            "词\\s*[/／·・、&＆]?\\s*曲|" +
            "詞\\s*[/／·・、&＆]?\\s*曲|" +
            "作词|作詞|填词|填詞|词|詞|作曲|曲|" +
            "작사\\s*[/／·・、&＆]?\\s*작곡|작사|작곡|" +
            "written\\s+by|songwriters?|lyrics?\\s+by|lyricists?|" +
            "words\\s*(?:&|and)?\\s*music\\s+by|music\\s*(?:&|and)?\\s*lyrics?\\s+by|" +
            "words\\s+by|music\\s+by|composed\\s+by|composers?|" +
            "lirik\\s+oleh|pencipta(?:\\s+lagu)?|penulis\\s+lagu" +
            ")\\s*[:：]\\s*(.+?)\\s*$",
        option = RegexOption.IGNORE_CASE,
    )

    private val SPACE_BY_CREDIT_REGEX = Regex(
        pattern = "^\\s*(?:" +
            "written\\s+by|lyrics?\\s+by|words\\s*(?:&|and)?\\s*music\\s+by|" +
            "music\\s*(?:&|and)?\\s*lyrics?\\s+by|composed\\s+by|lirik\\s+oleh" +
            ")\\s+(.+?)\\s*$",
        option = RegexOption.IGNORE_CASE,
    )

    private val NAME_SEPARATORS = Regex("\\s*[/／、,，&＆;；·・]\\s*|\\s+and\\s+", RegexOption.IGNORE_CASE)

    private val IGNORED_PLACEHOLDERS = setOf(
        "-", "--", "—", "无", "無", "n/a", "none", "unknown", "未知", "纯音乐", "instrumental",
    )

    private val EXISTING_SONGWRITERS_REGEX = Regex(
        "<(?:[A-Za-z0-9_.-]+:)?songwriter\\b[^>]*>\\s*[^<\\s][^<]*</(?:[A-Za-z0-9_.-]+:)?songwriter>",
        RegexOption.IGNORE_CASE,
    )

    private val SELF_CLOSING_ITUNES_META_REGEX = Regex(
        "<((?:[A-Za-z0-9_.-]+:)?iTunesMetadata)\\b([^>]*?)/>",
        RegexOption.IGNORE_CASE,
    )

    private val CLOSING_ITUNES_META_REGEX = Regex(
        "</((?:[A-Za-z0-9_.-]+:)?iTunesMetadata)\\s*>",
        RegexOption.IGNORE_CASE,
    )

    private val CLOSING_METADATA_REGEX = Regex(
        "</(?:[A-Za-z0-9_.-]+:)?metadata\\s*>",
        RegexOption.IGNORE_CASE,
    )

    private val SELF_CLOSING_METADATA_REGEX = Regex(
        "<((?:[A-Za-z0-9_.-]+:)?metadata)\\b([^>]*?)/>",
        RegexOption.IGNORE_CASE,
    )

    private val CLOSING_HEAD_REGEX = Regex(
        "</(?:[A-Za-z0-9_.-]+:)?head\\s*>",
        RegexOption.IGNORE_CASE,
    )

    private val OPENING_BODY_REGEX = Regex(
        "<(?:[A-Za-z0-9_.-]+:)?body\\b",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Extracts deduplicated songwriter names from TTML metadata (if provided) and lyric credit lines,
     * falling back to TTML `<amll:meta key="artists">` or [fallbackArtist] when explicit credits are absent.
     */
    fun extract(
        lines: List<RichLyricLine>,
        rawTtml: String? = null,
        fallbackArtist: String? = null,
    ): List<String> {
        val collected = LinkedHashMap<String, String>()
        fun addNames(raw: String?) {
            parseNames(raw).forEach { name ->
                if (collected.size < MAX_SONGWRITERS) {
                    collected.putIfAbsent(name.lowercase(), name)
                }
            }
        }

        val ttmlCredits = if (!rawTtml.isNullOrBlank()) extractFromTtmlXml(rawTtml) else null
        ttmlCredits?.songwriters?.forEach(::addNames)
        if (collected.isEmpty()) {
            extractFromCreditLines(lines).forEach(::addNames)
        }
        if (collected.isEmpty()) {
            ttmlCredits?.artists?.forEach(::addNames)
        }
        if (collected.isEmpty()) {
            addNames(fallbackArtist)
        }
        return collected.values.toList()
    }

    /**
     * Injects Apple Music's native `<songwriters><songwriter>...</songwriter></songwriters>` block
     * into [rawTtml] if no non-empty `<songwriter>` already exists. Returns [rawTtml] unchanged when
     * [songwriters] is empty, when `<songwriter>` is already present, or when no valid anchor exists.
     */
    fun injectSongwritersIntoTtml(
        rawTtml: String,
        songwriters: List<String>,
    ): String {
        val cleanNames = songwriters.map(String::trim).filter(String::isNotEmpty)
        if (cleanNames.isEmpty() || EXISTING_SONGWRITERS_REGEX.containsMatchIn(rawTtml)) {
            return rawTtml
        }
        fun buildSongwritersXml(prefix: String = ""): String = buildString {
            append("<${prefix}songwriters>")
            cleanNames.forEach { name ->
                append("<${prefix}songwriter>")
                append(escapeXml(name))
                append("</${prefix}songwriter>")
            }
            append("</${prefix}songwriters>")
        }
        val songwritersXml = buildSongwritersXml()
        val iTunesMetadataXml =
            "<iTunesMetadata xmlns=\"$ITUNES_METADATA_NS\">$songwritersXml</iTunesMetadata>"

        SELF_CLOSING_ITUNES_META_REGEX.find(rawTtml)?.let { match ->
            val tagName = match.groupValues[1]
            val attrs = match.groupValues[2]
            val prefix = tagName.substringBefore(':', "").let { if (it.isEmpty()) "" else "$it:" }
            return rawTtml.replaceRange(match.range, "<$tagName$attrs>${buildSongwritersXml(prefix)}</$tagName>")
        }
        CLOSING_ITUNES_META_REGEX.find(rawTtml)?.let { match ->
            val tagName = match.groupValues[1]
            val prefix = tagName.substringBefore(':', "").let { if (it.isEmpty()) "" else "$it:" }
            return rawTtml.substring(0, match.range.first) +
                buildSongwritersXml(prefix) +
                rawTtml.substring(match.range.first)
        }
        CLOSING_METADATA_REGEX.find(rawTtml)?.let { match ->
            return rawTtml.substring(0, match.range.first) + iTunesMetadataXml + rawTtml.substring(match.range.first)
        }
        SELF_CLOSING_METADATA_REGEX.find(rawTtml)?.let { match ->
            val tagName = match.groupValues[1]
            val attrs = match.groupValues[2]
            return rawTtml.replaceRange(match.range, "<$tagName$attrs>$iTunesMetadataXml</$tagName>")
        }
        CLOSING_HEAD_REGEX.find(rawTtml)?.let { match ->
            val metadataXml = "<metadata>$iTunesMetadataXml</metadata>"
            return rawTtml.substring(0, match.range.first) + metadataXml + rawTtml.substring(match.range.first)
        }
        OPENING_BODY_REGEX.find(rawTtml)?.let { match ->
            val headXml = "<head><metadata>$iTunesMetadataXml</metadata></head>"
            return rawTtml.substring(0, match.range.first) + headXml + rawTtml.substring(match.range.first)
        }
        return rawTtml
    }

    fun encodeMetadata(songwriters: List<String>): String? = songwriters
        .map { it.replace('\n', ' ').replace('\r', ' ').trim() }
        .filter(String::isNotEmpty)
        .takeIf(List<String>::isNotEmpty)
        ?.joinToString("\n")

    fun decodeMetadata(encoded: String?): List<String> = encoded
        ?.lineSequence()
        ?.map(String::trim)
        ?.filter(String::isNotEmpty)
        ?.toList()
        .orEmpty()

    private data class TtmlCredits(
        val songwriters: List<String>,
        val artists: List<String>,
    )

    private fun extractFromTtmlXml(rawTtml: String): TtmlCredits {
        val bytes = rawTtml.toByteArray(Charsets.UTF_8)
        val prefix = rawTtml.take(4_096).lowercase()
        if ("<!doctype" in prefix || "<!entity" in prefix) return TtmlCredits(emptyList(), emptyList())
        val document = runCatching {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                runCatching { isXIncludeAware = false }
                runCatching { isExpandEntityReferences = false }
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
                runCatching { setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
            }
            factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
        }.getOrNull() ?: return TtmlCredits(emptyList(), emptyList())

        val existing = mutableListOf<String>()
        val songwriterNodes = document.getElementsByTagNameNS("*", "songwriter")
        for (i in 0 until songwriterNodes.length) {
            val text = songwriterNodes.item(i)?.textContent?.trim().orEmpty()
            if (text.isNotEmpty()) existing += text
        }
        if (existing.isNotEmpty()) return TtmlCredits(existing, emptyList())

        val metaAuthors = mutableListOf<String>()
        val metaArtists = mutableListOf<String>()
        val metaNodes = document.getElementsByTagNameNS("*", "meta")
        for (i in 0 until metaNodes.length) {
            val element = metaNodes.item(i) as? Element ?: continue
            val key = element.getAttribute("key").trim().lowercase()
            val value = element.getAttribute("value").trim()
            if (value.isEmpty()) continue
            when (key) {
                in TTML_SONGWRITER_META_KEYS -> metaAuthors += value
                in TTML_ARTIST_META_KEYS -> metaArtists += value
            }
        }
        return TtmlCredits(metaAuthors, metaArtists)
    }

    private fun extractFromCreditLines(lines: List<RichLyricLine>): List<String> {
        if (lines.isEmpty()) return emptyList()
        val candidateIndices = LinkedHashSet<Int>()
        for (i in 0 until minOf(HEAD_CREDIT_SCAN_LIMIT, lines.size)) candidateIndices += i
        for (i in maxOf(0, lines.size - TAIL_CREDIT_SCAN_LIMIT) until lines.size) candidateIndices += i

        val extracted = mutableListOf<String>()
        for (index in candidateIndices) {
            val text = lines[index].text?.trim().orEmpty()
            if (text.isEmpty() || text.length > MAX_CREDIT_LINE_LENGTH) continue
            val payload = COLON_CREDIT_REGEX.matchEntire(text)?.groupValues?.getOrNull(1)
                ?: SPACE_BY_CREDIT_REGEX.matchEntire(text)?.groupValues?.getOrNull(1)
                ?: continue
            extracted += payload
        }
        return extracted
    }

    private fun parseNames(raw: String?): List<String> {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return emptyList()
        return NAME_SEPARATORS.split(text)
            .map { token -> token.trim().trim('(', ')', '（', '）', '[', ']', '【', '】', '.', '。') }
            .filter { token ->
                token.isNotEmpty() && token.lowercase() !in IGNORED_PLACEHOLDERS
            }
    }

    private fun escapeXml(value: String): String = buildString(value.length) {
        for (ch in value) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&apos;")
                else -> append(ch)
            }
        }
    }
}
