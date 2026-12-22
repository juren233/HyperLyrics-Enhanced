/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.IslandFontWeightMode
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.media.NowPlayingSnapshot
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.WindowScreenshot
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.display.FONT_COLOR_MODE_COVER
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.display.LyricDisplayPreview
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.display.PreviewTypefaceCache
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.LocalNowPlayingFlowOverride
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.LocalNowPlayingOverride
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.NowPlayingOverride
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

@Stable
private class RecompositionProbe {
    var count: Int = 0
    var coverColorApplied = false
    var lastText: String? = null
    var bounds: Rect = Rect.Zero
}

@Composable
private fun NonLyricTrackProbeCard(probe: RecompositionProbe) {
    val track = LocalIslandLiveTrackInfo.current
    SideEffect {
        probe.lastText = track?.title
        probe.coverColorApplied = track?.coverColor != null
        probe.count++
    }
}

@Composable
private fun LyricProbeCard(probe: RecompositionProbe) {
    val lyrics = LocalIslandLiveLyrics.current
    probe.lastText = lyrics?.lyric
    SideEffect { probe.count++ }
}

@Composable
private fun WorkspaceProbeBody(
    trackProbe: RecompositionProbe,
    lyricProbe: RecompositionProbe,
) {
    Column {
        NonLyricTrackProbeCard(trackProbe)
        LyricProbeCard(lyricProbe)
    }
}

@Composable
private fun NonLyricSchematicsProbeCard(
    trackProbe: RecompositionProbe,
    pureProbe: RecompositionProbe,
) {
    val track = LocalIslandLiveTrackInfo.current
    SideEffect {
        trackProbe.coverColorApplied = track?.coverColor != null
        trackProbe.count++
    }
    Column {
        CoverStyleGlyph(RootConstants.ISLAND_ALBUM_COVER_STYLE_DEFAULT)
        GlowColorSwatchDot(RootConstants.ISLAND_PROGRESS_COLOR_MODE_COVER)
        PureMusicModeSchematic(
            RootConstants.ISLAND_PURE_MUSIC_MODE_KEEP,
            Modifier.width(120.dp).onGloballyPositioned { pureProbe.bounds = it.boundsInWindow() },
        )
    }
}

@Composable
private fun FullNextSongProbeCard(probe: RecompositionProbe) {
    LocalIslandLiveTrackInfo.current
    SideEffect { probe.count++ }
    NextSongPreviewSchematic(
        RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_FULL,
        Modifier.width(120.dp),
    )
}

@Composable
private fun LyricSchematicsProbeCard(lyricProbe: RecompositionProbe) {
    LocalIslandLiveLyrics.current
    SideEffect { lyricProbe.count++ }
    Box(Modifier.background(androidx.compose.ui.graphics.Color.Black)) {
        LyricModeSchematic(
            RootConstants.HOOK_LYRIC_MODE_SEPARATED,
            Modifier.width(140.dp).onGloballyPositioned { lyricProbe.bounds = it.boundsInWindow() },
        )
    }
}

@Composable
private fun RealSchematicsProbeBody(
    trackProbe: RecompositionProbe,
    pureProbe: RecompositionProbe,
    fullNextSongProbe: RecompositionProbe,
    lyricProbe: RecompositionProbe,
) {
    Column {
        NonLyricSchematicsProbeCard(trackProbe, pureProbe)
        FullNextSongProbeCard(fullNextSongProbe)
        LyricSchematicsProbeCard(lyricProbe)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HyperIslandWorkspacePerfTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private var controller: ActivityController<ComponentActivity>? = null

    @Before
    fun setUp() {
        IslandLiveCoverColors.clearCacheForTest()
        PreviewTypefaceCache.clearForTest()
    }

    @After
    fun tearDown() {
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
        IslandLiveCoverColors.clearCacheForTest()
        PreviewTypefaceCache.clearForTest()
    }

    private fun referenceHeadFittingCut(
        text: String,
        maxWidth: Float,
        measurePrefixWidth: (Int) -> Float,
    ): Int {
        val breaks = if (' ' in text) text.indices.filter { text[it] == ' ' } else (1 until text.length).toList()
        return breaks.lastOrNull { measurePrefixWidth(it) <= maxWidth } ?: 1
    }

    @Test
    fun findHeadFittingCutMatchesLinearReferenceAndCacheHitsAvoidRemeasurement() {
        val samples = listOf(
            "这是一首很长的中文歌词测试文本用于在超级岛宽度下截断",
            "A long English lyric line separated by spaces for head fitting",
            "混合 English 与 中文 的一句超级长歌词测试截断行为是否完全一致",
            "短句",
            "A",
            "WordA WordB WordC",
            "Leading space check ",
        )
        val fakeWidthOf: (Int) -> Float = { len -> len * 10f }
        for (text in samples) {
            for (maxW in floatArrayOf(5f, 10f, 35f, 90f, 200f, 2000f)) {
                assertEquals(
                    "text='$text' maxW=$maxW",
                    referenceHeadFittingCut(text, maxW, fakeWidthOf),
                    findHeadFittingCut(text, maxW, fakeWidthOf),
                )
            }
        }

        val cache = HeadFittingCache(maxSize = 4)
        var measureCount = 0
        fun query(text: String, maxW: Float, unit: Float = 2f): String {
            val key = HeadFittingKey(
                text = text,
                maxWidthBits = maxW.toRawBits(),
                sizeBits = 9f.toRawBits(),
                unitBits = unit.toRawBits(),
                densityBits = 3f.toRawBits(),
                fontScaleBits = 1f.toRawBits(),
            )
            return cache.getOrCompute(key) {
                val cut = findHeadFittingCut(text, maxW) { len ->
                    measureCount++
                    len * 10f
                }
                text.substring(0, cut)
            }
        }

        val first = query("一二三四五六七八九十", 45f)
        assertEquals("一二三四", first)
        val firstMeasures = measureCount
        assertTrue(firstMeasures > 0)

        repeat(5) {
            assertEquals(first, query("一二三四五六七八九十", 45f))
        }
        assertEquals(5, cache.hits)
        assertEquals(1, cache.misses)
        assertEquals(firstMeasures, measureCount)

        val second = query("一二三四五六七八九十", 45f, unit = 3f)
        assertEquals("一二三四", second)
        assertEquals(2, cache.misses)
        assertTrue(measureCount > firstMeasures)
    }

    // 后台缓存写入早于 produceState 回到主线程。以歌曲卡实际提交取色结果为计数起点。
    private fun awaitCoverColorApplied(probe: RecompositionProbe, timeoutMs: Long = 2_000L) {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000L
        while (!probe.coverColorApplied && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            compose.waitForIdle()
            if (!probe.coverColorApplied) Thread.sleep(10)
        }
        assertTrue("等待歌曲卡应用封面颜色超时", probe.coverColorApplied)
    }

    @Test
    fun lyricLineChangesDoNotRecomposeNonLyricConsumersInProvideIslandLivePreview() {
        val cover = createBitmap(32, 32).apply { eraseColor(Color.BLUE) }
        fun snapshot(lyric: String, nextLyric: String) = NowPlayingSnapshot(
            packageName = "com.example.player",
            isPlaying = true,
            title = "不变歌名",
            artist = "不变歌手",
            lyric = lyric,
            translation = "",
            roma = "",
            nextLyric = nextLyric,
            coverKey = "k-1",
            cover = cover,
        )

        val snapshotFlow = MutableStateFlow<NowPlayingSnapshot?>(snapshot("第一句歌词", "第二句歌词"))
        val hostProbe = RecompositionProbe()
        val trackProbe = RecompositionProbe()
        val lyricProbe = RecompositionProbe()

        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(LocalNowPlayingFlowOverride provides snapshotFlow) {
                    SideEffect { hostProbe.count++ }
                    ProvideIslandLivePreview {
                        WorkspaceProbeBody(trackProbe, lyricProbe)
                    }
                }
            }
        }
        awaitCoverColorApplied(trackProbe)
        val initialHost = hostProbe.count
        val initialTrack = trackProbe.count
        val initialLyric = lyricProbe.count
        assertEquals("不变歌名", trackProbe.lastText)
        assertEquals("第一句歌词", lyricProbe.lastText)

        for (line in listOf("第二句", "第三句", "第四句")) {
            snapshotFlow.value = snapshot(line, "下一句-$line")
            repeat(3) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
                compose.waitForIdle()
            }
        }

        assertEquals("第四句", lyricProbe.lastText)
        assertEquals("外层宿主页不应因换句重组", initialHost, hostProbe.count)
        assertEquals("只读歌曲信息的卡片不应因换句重组", initialTrack, trackProbe.count)
        assertEquals("读取歌词的卡片应准确随 3 次换句重组", initialLyric + 3, lyricProbe.count)
        assertNotNull(IslandLiveCoverColors.cached(cover, "k-1"))
        cover.recycle()
    }

    @Test
    fun realSchematicsSkipRecompositionWhenOnlyLyricsChange() {
        val context = RuntimeEnvironment.getApplication()
        assumeTrue(runCatching { context.getString(R.string.sample_island_song_title) }.isSuccess)
        val cover = createBitmap(32, 32).apply { eraseColor(Color.RED) }
        fun snapshot(lyric: String) = NowPlayingSnapshot(
            packageName = "com.example.player",
            isPlaying = true,
            title = "不变歌名",
            artist = "不变歌手",
            lyric = lyric,
            translation = "",
            roma = "",
            nextLyric = "固定下一句",
            coverKey = "k-real",
            cover = cover,
        )

        val snapshotFlow = MutableStateFlow<NowPlayingSnapshot?>(snapshot("AAAAAA"))
        val trackProbe = RecompositionProbe()
        val pureProbe = RecompositionProbe()
        val fullNextSongProbe = RecompositionProbe()
        val lyricProbe = RecompositionProbe()

        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(LocalNowPlayingFlowOverride provides snapshotFlow) {
                    ProvideIslandLivePreview {
                        RealSchematicsProbeBody(trackProbe, pureProbe, fullNextSongProbe, lyricProbe)
                    }
                }
            }
        }
        awaitCoverColorApplied(trackProbe)
        assertNotNull(IslandLiveCoverColors.cached(cover, "k-real"))
        val baseTrackCompositions = trackProbe.count
        val baseFullNextSongCompositions = fullNextSongProbe.count
        val baseLyricCompositions = lyricProbe.count
        val shotBefore = WindowScreenshot.capture(controller!!.get())

        snapshotFlow.value = snapshot("WWWWWWWWWWWWWWWW")
        repeat(4) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(30))
            compose.waitForIdle()
        }
        val shotAfter = WindowScreenshot.capture(controller!!.get())

        assertEquals(baseTrackCompositions, trackProbe.count)
        assertEquals(baseFullNextSongCompositions, fullNextSongProbe.count)
        assertEquals(baseLyricCompositions + 1, lyricProbe.count)

        assertFalse(regionDiffers(shotBefore, shotAfter, pureProbe.bounds))
        assertTrue("歌词卡画面应随换句更新", regionDiffers(shotBefore, shotAfter, lyricProbe.bounds))

        shotBefore.recycle()
        shotAfter.recycle()
        cover.recycle()
    }

    private fun regionDiffers(a: Bitmap, b: Bitmap, rect: Rect): Boolean {
        val left = rect.left.toInt().coerceIn(0, a.width - 1)
        val top = rect.top.toInt().coerceIn(0, a.height - 1)
        val right = rect.right.toInt().coerceIn(left + 1, a.width)
        val bottom = rect.bottom.toInt().coerceIn(top + 1, a.height)
        for (y in top until bottom step 2) {
            for (x in left until right step 2) {
                if (a.getPixel(x, y) != b.getPixel(x, y)) return true
            }
        }
        return false
    }

    @Test
    fun lyricDisplayPreviewCachesTypefaceOnWeightDragAndResolvesCoverColorsInBackground() {
        val context = RuntimeEnvironment.getApplication()
        assumeTrue(runCatching { context.getString(R.string.sample_lyric_display_primary) }.isSuccess)
        val cover = createBitmap(48, 48).apply { eraseColor(Color.rgb(40, 120, 210)) }
        val snap = NowPlayingSnapshot(
            packageName = "com.example.player",
            isPlaying = true,
            title = "测试",
            artist = "歌手",
            lyric = "测试歌词",
            translation = "",
            roma = "",
            nextLyric = "",
            coverKey = "k-disp",
            cover = cover,
        )

        var weightState by mutableIntStateOf(400)
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(LocalNowPlayingOverride provides NowPlayingOverride(snap)) {
                    LyricDisplayPreview(
                        textSize = 15,
                        textSizeRatio = 0.8f,
                        fontColorMode = FONT_COLOR_MODE_COVER,
                        customFontColor = Color.WHITE,
                        customFontPath = "",
                        fontWeight = weightState,
                        fontWeightMode = IslandFontWeightMode.CUSTOM,
                        fontItalic = false,
                        narrowLatinFont = false,
                    )
                }
            }
        }
        repeat(6) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(30))
            compose.waitForIdle()
            Thread.sleep(10)
        }
        assertEquals(1, PreviewTypefaceCache.builds)

        for (w in listOf(500, 600)) {
            weightState = w
            repeat(5) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
                compose.waitForIdle()
                Thread.sleep(10)
            }
        }
        assertEquals(3, PreviewTypefaceCache.builds)
        val hitsBeforeDragBack = PreviewTypefaceCache.cacheHits

        for (w in listOf(500, 400)) {
            weightState = w
            compose.waitForIdle()
        }
        assertEquals("拖回已有字重不应再新建 Typeface", 3, PreviewTypefaceCache.builds)
        assertTrue("拖回已有字重应命中 Typeface 缓存", PreviewTypefaceCache.cacheHits > hitsBeforeDragBack)
        cover.recycle()
    }
}
