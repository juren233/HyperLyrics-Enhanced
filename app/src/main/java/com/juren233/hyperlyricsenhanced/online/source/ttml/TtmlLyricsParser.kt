/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.online.source.ttml

import com.juren233.hyperlyricsenhanced.lyric.LrcLine
import com.juren233.hyperlyricsenhanced.online.model.LyricsLine
import com.juren233.hyperlyricsenhanced.online.model.LyricsWord
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

internal data class TtmlParsedLyrics(
    val wordLines: List<LyricsLine>,
    val lrcLines: List<LrcLine>,
)

/** Parses the Apple-compatible TTML subset published by TTML lyric catalogs (LunaBeat TTML Hub, AMLL TTML DB). */
internal object TtmlLyricsParser {
    private const val ITUNES_NAMESPACE = "http://music.apple.com/lyric-ttml-internal"
    private const val MAX_LINES = 2_000
    private const val MAX_WORDS = 30_000

    private data class ParsedParagraph(
        val begin: Long,
        val end: Long,
        val key: String,
        val text: String,
        val words: List<LyricsWord>,
        val secondaryWords: List<LyricsWord>,
        val vocals: TtmlVocalParser.Vocals,
    )

    private const val TTML_NAMESPACE = "http://www.w3.org/ns/ttml"

    /**
     * Whether [bytes] are one whole TTML document: they parse, with the same secure settings as
     * [parseWordTimed], into well-formed XML whose root is `tt` in the TTML namespace. A file cut
     * short is not well-formed (its root element is never closed), so it fails here; a complete
     * TTML file without word timing passes. Every AMLL TTML DB file sampled on 2026-11-23 (60, 15
     * per platform folder) had this root.
     */
    fun isTtmlDocument(bytes: ByteArray): Boolean {
        val root = parseDocument(bytes)?.documentElement ?: return false
        return root.localName == "tt" && root.namespaceURI == TTML_NAMESPACE
    }

    /** Well-formed XML without a DOCTYPE or external entities, else null. */
    private fun parseDocument(bytes: ByteArray): Document? {
        if (bytes.isEmpty()) return null
        val prefix = bytes.decodeToString(0, minOf(bytes.size, 4_096)).lowercase()
        if ("<!doctype" in prefix || "<!entity" in prefix) return null
        return runCatching {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                runCatching { isXIncludeAware = false }
                runCatching { isExpandEntityReferences = false }
                setSecureFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                setSecureFeature("http://xml.org/sax/features/external-general-entities", false)
                setSecureFeature("http://xml.org/sax/features/external-parameter-entities", false)
                setSecureFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
            }
            factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
        }.getOrNull()
    }

    /** @param preferredLocale picks the translation language when a line carries several. */
    fun parseWordTimed(bytes: ByteArray, preferredLocale: Locale = Locale.getDefault()): TtmlParsedLyrics? {
        val document = parseDocument(bytes) ?: return null

        val root = document.documentElement ?: return null
        val timing = root.getAttributeNS(ITUNES_NAMESPACE, "timing")
            .ifBlank { root.getAttribute("itunes:timing") }
        // Catalogs such as AMLL TTML DB omit itunes:timing; real word timing is then decided
        // by the content gate below. An explicit non-Word declaration is still rejected.
        if (timing.isNotBlank() && !timing.equals("Word", ignoreCase = true)) return null

        val translations = metadataTranslationsByLineKey(document)
        val transliterations = metadataTextByLineKey(document, "transliteration")
        val paragraphs = document.getElementsByTagNameNS("*", "p")
        if (paragraphs.length == 0 || paragraphs.length > MAX_LINES) return null

        val parsedParagraphs = ArrayList<ParsedParagraph>(paragraphs.length)
        var totalWords = 0
        var hasRealWordTiming = false
        for (index in 0 until paragraphs.length) {
            val paragraph = paragraphs.item(index) as? Element ?: continue
            if (!hasAncestor(paragraph, "body")) continue
            val begin = parseTimeMs(paragraph.getAttribute("begin")) ?: continue
            val end = parseTimeMs(paragraph.getAttribute("end"))
                ?.takeIf { it > begin }
                ?: continue
            val key = paragraph.getAttributeNS(ITUNES_NAMESPACE, "key")
                .ifBlank { paragraph.getAttribute("itunes:key") }
            val vocals = TtmlVocalParser.parse(paragraph, begin, end)
            // A standalone background-only paragraph still has visible content.
            val words = vocals.primary.ifEmpty { vocals.secondary }
            val secondaryWords = if (vocals.primary.isEmpty()) emptyList() else vocals.secondary
            totalWords += words.size + secondaryWords.size
            if (totalWords > MAX_WORDS) return null
            if (vocals.hasWordTiming) hasRealWordTiming = true
            if (words.isEmpty()) continue
            val text = words.joinToString("") { it.text }
                .ifBlank { paragraph.textContent.orEmpty().trim() }
            if (text.isBlank()) continue
            parsedParagraphs += ParsedParagraph(begin, end, key, text, words, secondaryWords, vocals)
        }
        if (!hasRealWordTiming || parsedParagraphs.isEmpty()) return null

        // Head (Apple-style) candidates come before inline ones, as before.
        fun candidatesOf(paragraph: ParsedParagraph): List<TtmlTranslation> =
            translations[paragraph.key].orEmpty() + paragraph.vocals.translations
        val translationPlan = TtmlTranslationLanguage.plan(
            preferredLocale,
            parsedParagraphs.flatMap(::candidatesOf).map(TtmlTranslation::languageTag),
        )
        val wordLines = ArrayList<LyricsLine>(parsedParagraphs.size)
        val lrcLines = ArrayList<LrcLine>(parsedParagraphs.size)
        for (paragraph in parsedParagraphs) {
            wordLines += LyricsLine(
                start = paragraph.begin,
                end = paragraph.end,
                words = paragraph.words,
                secondaryWords = paragraph.secondaryWords,
            )
            lrcLines += LrcLine(
                startTimeMs = paragraph.begin,
                content = paragraph.text,
                translation = translationPlan
                    .select(candidatesOf(paragraph))
                    ?.takeIf(String::isNotBlank),
                romanization = (transliterations[paragraph.key] ?: paragraph.vocals.romanization)
                    ?.takeIf(String::isNotBlank),
                endTimeMs = paragraph.end,
            )
        }
        return TtmlParsedLyrics(
            wordLines = wordLines.sortedBy(LyricsLine::start),
            lrcLines = lrcLines.sortedBy(LrcLine::startTimeMs),
        )
    }

    /** Apple-style `<translation xml:lang>` containers; each language is a separate candidate. */
    private fun metadataTranslationsByLineKey(
        document: org.w3c.dom.Document,
    ): Map<String, List<TtmlTranslation>> {
        val result = linkedMapOf<String, MutableList<TtmlTranslation>>()
        val containers = document.getElementsByTagNameNS("*", "translation")
        for (containerIndex in 0 until containers.length) {
            val container = containers.item(containerIndex) as? Element ?: continue
            val language = TtmlVocalParser.languageOf(container)
            val textNodes = container.getElementsByTagNameNS("*", "text")
            for (index in 0 until textNodes.length) {
                val text = textNodes.item(index) as? Element ?: continue
                val lineKey = text.getAttribute("for").trim()
                val value = text.textContent.orEmpty().replace(Regex("\\s+"), " ").trim()
                if (lineKey.isNotEmpty() && value.isNotEmpty()) {
                    result.getOrPut(lineKey) { mutableListOf() } += TtmlTranslation(value, language)
                }
            }
        }
        return result
    }

    private fun metadataTextByLineKey(
        document: org.w3c.dom.Document,
        containerName: String,
    ): Map<String, String> {
        val result = linkedMapOf<String, String>()
        val containers = document.getElementsByTagNameNS("*", containerName)
        for (containerIndex in 0 until containers.length) {
            val container = containers.item(containerIndex) as? Element ?: continue
            val textNodes = container.getElementsByTagNameNS("*", "text")
            for (index in 0 until textNodes.length) {
                val text = textNodes.item(index) as? Element ?: continue
                val lineKey = text.getAttribute("for").trim()
                val value = text.textContent.orEmpty().replace(Regex("\\s+"), " ").trim()
                if (lineKey.isNotEmpty() && value.isNotEmpty()) result[lineKey] = value
            }
        }
        return result
    }

    private fun hasAncestor(node: Node, localName: String): Boolean {
        var current = node.parentNode
        while (current != null) {
            if (current.localName == localName || current.nodeName == localName) return true
            current = current.parentNode
        }
        return false
    }

    internal fun parseTimeMs(raw: String?): Long? {
        val value = raw?.trim()?.takeIf(String::isNotEmpty) ?: return null
        val parts = value.split(':')
        val seconds = when (parts.size) {
            1 -> parts[0].toDoubleOrNull()
            2 -> parts[0].toLongOrNull()?.times(60.0)
                ?.plus(parts[1].toDoubleOrNull() ?: return null)
            3 -> parts[0].toLongOrNull()?.times(3_600.0)
                ?.plus((parts[1].toLongOrNull() ?: return null) * 60.0)
                ?.plus(parts[2].toDoubleOrNull() ?: return null)
            else -> null
        } ?: return null
        if (!seconds.isFinite() || seconds < 0.0) return null
        return (seconds * 1_000.0).toLong()
    }

    private fun DocumentBuilderFactory.setSecureFeature(name: String, value: Boolean) {
        runCatching { setFeature(name, value) }
    }
}
