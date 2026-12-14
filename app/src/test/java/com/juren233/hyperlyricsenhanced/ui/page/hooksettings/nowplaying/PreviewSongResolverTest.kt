package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying

import com.juren233.hyperlyricsenhanced.common.media.NowPlayingLyricLine
import com.juren233.hyperlyricsenhanced.common.media.NowPlayingSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 设置页预览：有歌在播放用系统界面的当前快照，否则用这一页的示例。 */
class PreviewSongResolverTest {
    private val sample = PreviewSong(
        title = "星降る夜",
        artist = "示例歌手",
        lyric = "君の名前を呼んだ",
        translation = "我呼唤了你的名字",
        nextLyric = "下一句示例",
    )

    private fun snapshot(
        isPlaying: Boolean = true,
        title: String = "测试歌名",
        lyric: String = "测试歌词",
    ) = NowPlayingSnapshot(
        packageName = "com.example.player",
        isPlaying = isPlaying,
        title = title,
        artist = "测试歌手",
        lyric = lyric,
        translation = "测试翻译",
        roma = "tesuto",
        nextLyric = "测试下一句",
        coverKey = "key-1",
    )

    @Test
    fun playingSnapshotReplacesEverySampleField() {
        val song = PreviewSongResolver.resolve(snapshot(), sample)

        assertTrue(song.isLive)
        assertEquals("com.example.player", song.packageName)
        assertEquals("测试歌名", song.title)
        assertEquals("测试歌手", song.artist)
        assertEquals("测试歌词", song.lyric)
        assertEquals("测试翻译", song.translation)
        assertEquals("tesuto", song.roma)
        assertEquals("测试下一句", song.nextLyric)
        assertEquals("key-1", song.coverKey)
    }

    @Test
    fun pausedSnapshotFallsBackToSample() {
        val song = PreviewSongResolver.resolve(snapshot(isPlaying = false), sample)

        assertSame(sample, song)
        assertFalse(song.isLive)
    }

    @Test
    fun noReplyFromSystemUiFallsBackToSample() {
        assertSame(sample, PreviewSongResolver.resolve(null, sample))
    }

    @Test
    fun playingWithNeitherTitleNorLyricFallsBackToSample() {
        assertSame(sample, PreviewSongResolver.resolve(snapshot(title = " ", lyric = ""), sample))
    }

    @Test
    fun songWithoutLyricShowsTitleOnTheLyricLine() {
        val song = PreviewSongResolver.resolve(snapshot(lyric = ""), sample)

        assertEquals("测试歌名", song.lyric)
        assertEquals("测试歌名", song.title)
    }

    @Test
    fun songWithoutTitleUsesLyricAsTitle() {
        val song = PreviewSongResolver.resolve(snapshot(title = ""), sample)

        assertEquals("测试歌词", song.title)
        assertEquals("测试歌词", song.lyric)
    }

    @Test
    fun resolvesDuetMetadataAndContextLinesWithLegacyNextLyricFallback() {
        val legacyNextOnly = PreviewSongResolver.resolve(snapshot(), sample)
        assertEquals(listOf("测试下一句"), legacyNextOnly.nextLyrics.map { it.text })

        val richSnapshot = snapshot().copy(
            isDuetSong = true,
            lyricAlignedRight = true,
            lyricGroupVocals = false,
            nextLyricAlignedRight = false,
            nextLyricGroupVocals = true,
            prevLyrics = listOf(NowPlayingLyricLine("测试上一句", alignedRight = false)),
            nextLyrics = listOf(
                NowPlayingLyricLine("测试下一句", groupVocals = true),
                NowPlayingLyricLine("测试第三句", alignedRight = true),
            ),
        )
        val resolved = PreviewSongResolver.resolve(richSnapshot, sample)
        assertTrue(resolved.isDuetSong)
        assertTrue(resolved.lyricAlignedRight)
        assertTrue(resolved.nextLyricGroupVocals)
        assertEquals(listOf("测试上一句"), resolved.prevLyrics.map { it.text })
        assertEquals(listOf("测试下一句", "测试第三句"), resolved.nextLyrics.map { it.text })
    }
}
