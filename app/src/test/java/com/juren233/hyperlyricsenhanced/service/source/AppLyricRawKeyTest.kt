/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.service.source

import com.juren233.hyperlyricsenhanced.common.ServiceConstants
import com.juren233.hyperlyricsenhanced.lyric.LrcLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLyricRawKeyTest {

    @Test
    fun `auto mode tracks both lyricInfoRaw and lyricRaw so pending placeholder never hides late LRC`() {
        val pending = """{"songName":"Song","lyric":""}"""
        val initialKey = AppLyricRawKey.forSource(ServiceConstants.LYRIC_SOURCE_AUTO, pending, null)
        val lateLrcKey = AppLyricRawKey.forSource(ServiceConstants.LYRIC_SOURCE_AUTO, pending, "[00:01.00]Hello")

        // 相同占位包不重复拉取
        assertFalse(
            AppLyricRawKey.shouldRefetch(
                cachedLines = emptyList<LrcLine>(),
                fetchInFlight = false,
                cachedKey = initialKey,
                currentKey = initialKey,
            )
        )
        // 占位包不变但迟到的 android.media.metadata.LYRIC 到达 -> 必须重新拉取
        assertTrue(
            AppLyricRawKey.shouldRefetch(
                cachedLines = emptyList<LrcLine>(),
                fetchInFlight = false,
                cachedKey = initialKey,
                currentKey = lateLrcKey,
            )
        )
    }

    @Test
    fun `single source modes ignore unrelated metadata fields`() {
        val key1 = AppLyricRawKey.forSource(ServiceConstants.LYRIC_SOURCE_LYRIC_INFO, "A", null)
        val key2 = AppLyricRawKey.forSource(ServiceConstants.LYRIC_SOURCE_LYRIC_INFO, "A", "[00:01.00]Ignored")
        assertEquals(key1, key2)
    }
}
