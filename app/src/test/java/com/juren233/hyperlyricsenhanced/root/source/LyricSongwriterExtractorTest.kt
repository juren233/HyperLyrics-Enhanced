/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.source

import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import com.juren233.hyperlyricsenhanced.online.source.ttml.TtmlLyricsParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricSongwriterExtractorTest {

    @Test
    fun `extracts songwriters from multilingual credit lines and deduplicates`() {
        val lines = listOf(
            RichLyricLine(begin = 0L, end = 1_000L, text = "作词 : 方文山"),
            RichLyricLine(begin = 1_000L, end = 2_000L, text = "作曲：周杰伦 / 方文山"),
            RichLyricLine(begin = 2_000L, end = 3_000L, text = "Written by: Max Martin & Shellback"),
            RichLyricLine(begin = 3_000L, end = 4_000L, text = "Pencipta Lagu: Ahmad Dhani"),
            RichLyricLine(begin = 5_000L, end = 8_000L, text = "Normal lyric verse"),
        )

        val songwriters = LyricSongwriterExtractor.extract(lines)

        assertEquals(
            listOf("方文山", "周杰伦", "Max Martin", "Shellback", "Ahmad Dhani"),
            songwriters,
        )
    }

    @Test
    fun `ignores non-songwriter metadata like amll contributor login`() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml"
                xmlns:amll="http://www.example.com/ns/amll"
                xmlns:itunes="http://music.apple.com/lyric-ttml-internal"
                itunes:timing="Word">
              <head><metadata>
                <amll:meta key="ttmlAuthorGithubLogin" value="some-github-user"/>
                <amll:meta key="songwriter" value="Yonezu Kenshi"/>
              </metadata></head>
              <body><div><p begin="1.000" end="2.000"><span begin="1.000" end="1.500">Hello </span><span begin="1.500" end="2.000">world</span></p></div></body>
            </tt>
        """.trimIndent()

        val songwriters = LyricSongwriterExtractor.extract(emptyList(), ttml)

        assertEquals(listOf("Yonezu Kenshi"), songwriters)
    }

    @Test
    fun `injects native Apple Music songwriters into TTML and keeps valid XML`() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml"
                xmlns:itunes="http://music.apple.com/lyric-ttml-internal"
                xmlns:amll="http://www.example.com/ns/amll"
                itunes:timing="Word">
              <head><metadata><amll:meta key="songwriter" value="A &amp; B"/></metadata></head>
              <body><div>
                <p begin="1.000" end="2.000"><span begin="1.000" end="1.500">Hello </span><span begin="1.500" end="2.000">world</span></p>
              </div></body>
            </tt>
        """.trimIndent()

        val enriched = LyricSongwriterExtractor.injectSongwritersIntoTtml(ttml, listOf("A", "B & C"))

        assertTrue(
            enriched.contains(
                "<iTunesMetadata xmlns=\"http://music.apple.com/lyric-ttml-internal\">" +
                    "<songwriters><songwriter>A</songwriter><songwriter>B &amp; C</songwriter></songwriters>" +
                    "</iTunesMetadata>"
            )
        )
        assertTrue(TtmlLyricsParser.isTtmlDocument(enriched.toByteArray()))
    }

    @Test
    fun `keeps TTML untouched when native songwriters already exist`() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml"
                xmlns:itunes="http://music.apple.com/lyric-ttml-internal"
                itunes:timing="Word">
              <head><metadata>
                <iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal">
                  <songwriters><songwriter>Original Writer</songwriter></songwriters>
                </iTunesMetadata>
              </metadata></head>
              <body><div><p begin="1.000" end="2.000"><span begin="1.000" end="1.500">Hi </span><span begin="1.500" end="2.000">there</span></p></div></body>
            </tt>
        """.trimIndent()

        assertEquals(ttml, LyricSongwriterExtractor.injectSongwritersIntoTtml(ttml, listOf("Other")))
        assertEquals(listOf("Original Writer"), LyricSongwriterExtractor.extract(emptyList(), ttml))
    }

    @Test
    fun `injects songwriters into existing iTunesMetadata with translations`() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml"
                xmlns:itunes="http://music.apple.com/lyric-ttml-internal"
                itunes:timing="Word">
              <head><metadata>
                <iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal">
                  <translations><translation type="subtitle" xml:lang="zh-Hans"><text for="L1">你好</text></translation></translations>
                </iTunesMetadata>
              </metadata></head>
              <body><div><p begin="1.000" end="2.000" itunes:key="L1"><span begin="1.000" end="1.500">Hi </span><span begin="1.500" end="2.000">there</span></p></div></body>
            </tt>
        """.trimIndent()

        val enriched = LyricSongwriterExtractor.injectSongwritersIntoTtml(ttml, listOf("Taylor Swift"))

        assertTrue(enriched.contains("<songwriters><songwriter>Taylor Swift</songwriter></songwriters></iTunesMetadata>"))
        assertTrue(TtmlLyricsParser.isTtmlDocument(enriched.toByteArray()))
    }

    @Test
    fun `falls back to AMLL artists meta then baseSong artist when explicit credits are absent`() {
        val amllWithArtists = """
            <tt xmlns="http://www.w3.org/ns/ttml"
                xmlns:amll="http://www.example.com/ns/amll">
              <head><metadata>
                <amll:meta key="artists" value="YOASOBI"/>
                <amll:meta key="ttmlAuthorGithubLogin" value="uploader-123"/>
              </metadata></head>
              <body><div><p begin="1.000" end="2.000"><span begin="1.000" end="1.500">Hi </span><span begin="1.500" end="2.000">there</span></p></div></body>
            </tt>
        """.trimIndent()

        assertEquals(
            listOf("YOASOBI"),
            LyricSongwriterExtractor.extract(emptyList(), amllWithArtists, fallbackArtist = "Fallback Artist"),
        )
        assertEquals(
            listOf("Fallback Artist"),
            LyricSongwriterExtractor.extract(emptyList(), rawTtml = null, fallbackArtist = "Fallback Artist"),
        )
    }

    @Test
    fun `preserves namespace prefix when injecting into prefixed iTunesMetadata`() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml"
                xmlns:itunes="http://music.apple.com/lyric-ttml-internal"
                itunes:timing="Word">
              <head><metadata><itunes:iTunesMetadata/></metadata></head>
              <body><div><p begin="1.000" end="2.000"><span begin="1.000" end="1.500">Hi </span><span begin="1.500" end="2.000">there</span></p></div></body>
            </tt>
        """.trimIndent()

        val enriched = LyricSongwriterExtractor.injectSongwritersIntoTtml(ttml, listOf("Artist"))

        assertTrue(enriched.contains("<itunes:iTunesMetadata><itunes:songwriters><itunes:songwriter>Artist</itunes:songwriter></itunes:songwriters></itunes:iTunesMetadata>"))
        assertTrue(TtmlLyricsParser.isTtmlDocument(enriched.toByteArray()))
    }
}
