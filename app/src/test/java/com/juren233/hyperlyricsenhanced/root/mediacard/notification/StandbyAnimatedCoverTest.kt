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

import com.juren233.hyperlyricsenhanced.common.RootConstants
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class StandbyAnimatedCoverTest {
    @Test
    fun `standby plan C full-height layout covers left camera zone and extends blurred bleed rightward`() {
        val standard = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 760f,
            canvasHeight = 340f,
            cutoutLeft = 42f,
            cutoutRight = 0f,
            density = 1f,
            fullHeightCover = false,
        )
        val fullHeight = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 760f,
            canvasHeight = 340f,
            cutoutLeft = 42f,
            cutoutRight = 0f,
            density = 1f,
            fullHeightCover = true,
        )

        assertEquals(0f, fullHeight.coverLeft, 0.001f)
        assertEquals(0f, fullHeight.coverTop, 0.001f)
        assertEquals(340f, fullHeight.coverSide, 0.001f)
        assertEquals(0f, fullHeight.coverCoreLeftOffset, 0.001f)
        assertTrue("1:1 静态封面应标记为 isStaticFullHeightCover", fullHeight.isStaticFullHeightCover)
        val expectedRightPanel = 340f * StandbyAodPolicy.FULL_HEIGHT_RIGHT_PANEL_LEFT_HEIGHT_RATIO
        val maxSquareCoreWidth = maxOf(
            760f * StandbyAodPolicy.FULL_HEIGHT_COVER_MAX_CANVAS_FRACTION,
            340f * StandbyAodPolicy.FULL_HEIGHT_TALL_CORE_WIDTH_HEIGHT_RATIO,
        )
        val expectedCoreWidth = minOf(340f, maxSquareCoreWidth)
        assertEquals(340f, expectedCoreWidth, 0.001f)
        assertEquals(expectedCoreWidth, fullHeight.coverCoreWidth, 0.001f)
        assertEquals(
            minOf(340f * StandbyAodPolicy.FULL_HEIGHT_COVER_WIDTH_HEIGHT_RATIO, 760f * StandbyAodPolicy.FULL_HEIGHT_COVER_MAX_CANVAS_FRACTION),
            fullHeight.coverWidth,
            0.001f,
        )
        assertTrue(fullHeight.coverWidth > fullHeight.coverCoreLeftOffset + fullHeight.coverCoreWidth)
        assertEquals(0f, fullHeight.leftBlurWidth, 0.001f)
        assertEquals(standard.rightPanelTop, fullHeight.rightPanelTop, 0.001f)
        assertEquals(expectedRightPanel, fullHeight.rightPanelLeft, 0.001f)
        assertTrue(fullHeight.rightPanelWidth >= 300f)

        val tallFullHeight = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 760f,
            canvasHeight = 340f,
            cutoutLeft = 42f,
            cutoutRight = 0f,
            density = 1f,
            fullHeightCover = true,
            coverAspectRatio = 0.75f,
        )
        val expectedCoreOffset = minOf(
            42f * StandbyAodPolicy.FULL_HEIGHT_CORE_LEFT_OFFSET_CUTOUT_MULTIPLIER,
            340f * StandbyAodPolicy.FULL_HEIGHT_CORE_LEFT_OFFSET_MAX_HEIGHT_RATIO,
        )
        assertFalse("3:4 动态封面不得标记为静态", tallFullHeight.isStaticFullHeightCover)
        assertEquals(expectedCoreOffset, tallFullHeight.coverCoreLeftOffset, 0.001f)
        assertEquals(maxOf(standard.coverLeft * 1.45f, expectedCoreOffset + 340f * 0.10f), tallFullHeight.leftBlurWidth, 0.001f)
    }

    @Test
    fun `mode policy and center-crop scaling behave deterministically across all modes and aspect ratios`() {
        assertFalse(StandbyAodPolicy.shouldUseFullHeightFadeStyle(RootConstants.AOD_STANDBY_ANIMATED_COVER_OFF, true))
        assertFalse(StandbyAodPolicy.shouldUseFullHeightFadeStyle(RootConstants.AOD_STANDBY_ANIMATED_COVER_ON, false))
        assertTrue(StandbyAodPolicy.shouldUseFullHeightFadeStyle(RootConstants.AOD_STANDBY_ANIMATED_COVER_ON, true))
        assertTrue(StandbyAodPolicy.shouldUseFullHeightFadeStyle(RootConstants.AOD_STANDBY_ANIMATED_COVER_ALWAYS, false))
        assertFalse(StandbyAodPolicy.shouldUseFullHeightFadeStyleInPreview(RootConstants.AOD_STANDBY_ANIMATED_COVER_OFF))
        assertTrue(StandbyAodPolicy.shouldUseFullHeightFadeStyleInPreview(RootConstants.AOD_STANDBY_ANIMATED_COVER_ON))
        assertTrue(StandbyAodPolicy.shouldUseFullHeightFadeStyleInPreview(RootConstants.AOD_STANDBY_ANIMATED_COVER_ALWAYS))

        val (sqX, sqY, sqPivotY) = StandbyAodPolicy.computeCropTransformSpec(340f, 340f, 1080, 1080, 1f)
        assertEquals(1f, sqX, 0.001f)
        assertEquals(1f, sqY, 0.001f)
        assertEquals(0.5f, sqPivotY, 0.001f)

        // 3:4 tall video in 1:1 viewport fills width and shifts pivot slightly upward to preserve top titles
        val (tallX, tallY, tallPivotY) = StandbyAodPolicy.computeCropTransformSpec(340f, 340f, 810, 1080, 0.75f)
        assertEquals(1f, tallX, 0.001f)
        assertEquals(4f / 3f, tallY, 0.001f)
        assertEquals(StandbyAodPolicy.ANIMATED_COVER_TALL_PIVOT_Y_FRACTION, tallPivotY, 0.001f)
    }

    @Test
    fun `morph drops corner radius and shadow while applying fade in full-height style`() {
        val coverRect = StandbyRect(42f, 0f, 382f, 340f)
        val endState = StandbyAodPolicy.evaluateMorphState(
            progress = 1f,
            entering = true,
            containerWidth = 340,
            containerHeight = 760,
            density = 1f,
            anchor = null,
            coverRectInCanvas = coverRect,
            fullHeightCover = true,
        )
        assertEquals(0f, endState.coverCornerRadiusPx ?: -1f, 0.001f)
        assertEquals(0f, endState.coverElevationFraction, 0.001f)
        assertEquals(1f, endState.coverFadeFraction, 0.001f)
    }

    @Test
    fun `hls master and fmp4 byterange media parser select optimal variant and contiguous offsets`() {
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=600000,RESOLUTION=480x480,CODECS="avc1.64001f"
            480.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=1800000,RESOLUTION=1080x1080,CODECS="avc1.640028"
            1080_avc.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=1700000,RESOLUTION=1080x1080,CODECS="hvc1.1.6.L120"
            1080_hevc.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=6500000,RESOLUTION=2160x2160,CODECS="hvc1.1.6.L150"
            2160.m3u8
        """.trimIndent()
        val variants = StandbyHlsPlaylistParser.parseMasterPlaylist(master, "https://cdn.example.com/root/master.m3u8")
        assertEquals(4, variants.size)
        val selected = StandbyHlsPlaylistParser.selectBestVariant(variants, targetSidePx = 1080)
        assertNotNull(selected)
        assertEquals("https://cdn.example.com/root/1080_avc.m3u8", selected!!.url)

        val media = """
            #EXTM3U
            #EXT-X-MAP:URI="video.mp4",BYTERANGE="700@0"
            #EXTINF:3.0,
            #EXT-X-BYTERANGE:1000@700
            video.mp4
            #EXTINF:3.0,
            #EXT-X-BYTERANGE:2000
            video.mp4
        """.trimIndent()
        val playlist = StandbyHlsPlaylistParser.parseMediaPlaylist(media, "https://cdn.example.com/root/1080_avc.m3u8")
        assertTrue(playlist.canAssembleFmp4)
        assertEquals("https://cdn.example.com/root/video.mp4", playlist.initMapUrl)
        assertEquals(StandbyHlsByteRange(700L, 0L), playlist.initMapByteRange)
        assertEquals(2, playlist.segments.size)
        assertEquals(StandbyHlsByteRange(1000L, 700L), playlist.segments[0].byteRange)
        assertEquals(StandbyHlsByteRange(2000L, 1700L), playlist.segments[1].byteRange)
    }

    @Test
    fun `disk lru cache commits atomic files and evicts oldest entry beyond maxBytes`() {
        val dir = createTempDirectory("standby_video_cache_test").toFile()
        try {
            val cache = StandbyVideoDiskCache(
                cacheDir = dir,
                maxBytes = 100L,
                maxEntryBytes = 90L,
            )
            val key1 = cache.keyFor("https://cdn.example.com/v1.m3u8", 1080)
            val key2 = cache.keyFor("https://cdn.example.com/v2.m3u8", 1080)
            val t1 = cache.createTempFile(key1).apply { writeBytes(ByteArray(60) { 1 }) }
            assertNotNull(cache.commitTempFile(key1, t1, nowMs = 1_000L))
            val t2 = cache.createTempFile(key2).apply { writeBytes(ByteArray(60) { 2 }) }
            assertNotNull(cache.commitTempFile(key2, t2, nowMs = 2_000L))

            assertNull(cache.getIfValid(key1))
            val hit2 = cache.getIfValid(key2, nowMs = 3_000L)
            assertNotNull(hit2)
            assertTrue(File(hit2!!.parentFile, "${key2}.mp4").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `continuous fullHeightFraction interpolates layout geometry corner elevation and fade monotonically`() {
        val standard = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 760f,
            canvasHeight = 340f,
            cutoutLeft = 42f,
            cutoutRight = 0f,
            density = 1f,
            fullHeightFraction = 0f,
        )
        val half = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 760f,
            canvasHeight = 340f,
            cutoutLeft = 42f,
            cutoutRight = 0f,
            density = 1f,
            fullHeightFraction = 0.5f,
        )
        val full = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 760f,
            canvasHeight = 340f,
            cutoutLeft = 42f,
            cutoutRight = 0f,
            density = 1f,
            fullHeightFraction = 1f,
        )

        assertEquals((standard.coverLeft + full.coverLeft) / 2f, half.coverLeft, 0.01f)
        assertEquals((standard.coverTop + full.coverTop) / 2f, half.coverTop, 0.01f)
        assertEquals((standard.coverSide + full.coverSide) / 2f, half.coverSide, 0.01f)
        assertEquals((standard.coverWidth + full.coverWidth) / 2f, half.coverWidth, 0.01f)
        assertEquals((standard.coverCoreWidth + full.coverCoreWidth) / 2f, half.coverCoreWidth, 0.01f)
        assertEquals((standard.coverCoreLeftOffset + full.coverCoreLeftOffset) / 2f, half.coverCoreLeftOffset, 0.01f)
        assertEquals((standard.leftBlurWidth + full.leftBlurWidth) / 2f, half.leftBlurWidth, 0.01f)
        assertEquals((standard.rightPanelLeft + full.rightPanelLeft) / 2f, half.rightPanelLeft, 0.01f)
        assertEquals(standard.rightPanelTop, half.rightPanelTop, 0.001f)
        assertEquals(standard.rightPanelTop, full.rightPanelTop, 0.001f)

        val cornerHalf = StandbyAodPolicy.resolveCoverCornerRadiusPx(half.coverSide, 0.5f)
        assertEquals(half.coverSide * StandbyAodPolicy.COVER_CORNER_FRACTION * 0.5f, cornerHalf, 0.01f)
        assertEquals(0f, StandbyAodPolicy.resolveCoverCornerRadiusPx(full.coverSide, 1f), 0.001f)
        assertEquals(0.5f, StandbyAodPolicy.resolveCoverElevationFraction(0.5f), 0.001f)
        assertEquals(0f, StandbyAodPolicy.resolveCoverFadeFraction(0.5f, 0.5f), 0.001f)
        assertEquals(0f, StandbyAodPolicy.resolveCoverFadeFraction(1f, StandbyAodPolicy.FULL_HEIGHT_BLEED_START_PROGRESS), 0.001f)
        assertEquals(
            StandbyAodPolicy.lerp(1f, StandbyAodPolicy.smootherStep(0.5f), 0.5f),
            StandbyAodPolicy.resolveCoverCoreExpandFraction(0.5f, StandbyAodPolicy.FULL_HEIGHT_CORE_EXPAND_END_PROGRESS * 0.5f),
            0.001f,
        )
        assertEquals(
            1f,
            StandbyAodPolicy.resolveCoverCoreExpandFraction(0.5f, 1f),
            0.001f,
        )
        assertEquals(
            StandbyAodPolicy.smootherStep(0.5f) * 0.5f,
            StandbyAodPolicy.resolveCoverFadeFraction(
                0.5f,
                StandbyAodPolicy.FULL_HEIGHT_BLEED_START_PROGRESS +
                    (1f - StandbyAodPolicy.FULL_HEIGHT_BLEED_START_PROGRESS) * 0.5f,
            ),
            0.001f,
        )
        assertEquals(0.5f, StandbyAodPolicy.resolveCoverFadeFraction(0.5f), 0.001f)
    }

    @Test
    fun `plan C decoupled progressive blur and right-only alpha eliminate left bleed and premature clear band`() {
        val coreWidthPx = 1200f
        val totalWidthPx = 1368f
        val heightPx = 1200f
        val leftBlurWidthPx = 203f

        // 1. 左侧摄像头区始终保持完全不透明 (alpha == 1.0)，且从内向外纯渐进模糊
        val leftInner = StandbyAodPolicy.evaluateProgressiveBlurSample(
            xPx = leftBlurWidthPx,
            totalWidthPx = totalWidthPx,
            heightPx = heightPx,
            coreWidthPx = coreWidthPx,
            leftBlurWidthPx = leftBlurWidthPx,
            fadeFraction = 1f,
        )
        val leftMid = StandbyAodPolicy.evaluateProgressiveBlurSample(
            xPx = leftBlurWidthPx * 0.5f,
            totalWidthPx = totalWidthPx,
            heightPx = heightPx,
            coreWidthPx = coreWidthPx,
            leftBlurWidthPx = leftBlurWidthPx,
            fadeFraction = 1f,
        )
        val leftOuter = StandbyAodPolicy.evaluateProgressiveBlurSample(
            xPx = 0f,
            totalWidthPx = totalWidthPx,
            heightPx = heightPx,
            coreWidthPx = coreWidthPx,
            leftBlurWidthPx = leftBlurWidthPx,
            fadeFraction = 1f,
        )
        assertEquals(0f, leftInner.sigmaLeftPx, 0.0001f)
        assertEquals(1f, leftOuter.alpha, 0.0001f)
        assertEquals(1f, leftMid.alpha, 0.0001f)
        assertEquals(
            heightPx * StandbyAodPolicy.FULL_HEIGHT_LEFT_BLUR_MAX_SIGMA_FRACTION,
            leftOuter.sigmaLeftPx,
            0.001f,
        )
        assertTrue(leftOuter.sigmaLeftPx > leftMid.sigmaLeftPx && leftMid.sigmaLeftPx > 0f)

        // 2. 封面中心清晰区零模糊且全不透明
        for (centerX in listOf(leftBlurWidthPx, 450f, coreWidthPx * 0.71f)) {
            val sample = StandbyAodPolicy.evaluateProgressiveBlurSample(
                xPx = centerX,
                totalWidthPx = totalWidthPx,
                heightPx = heightPx,
                coreWidthPx = coreWidthPx,
                leftBlurWidthPx = leftBlurWidthPx,
                fadeFraction = 1f,
            )
            assertEquals(0f, sample.totalSigmaPx, 0.0001f)
            assertEquals(1f, sample.alpha, 0.0001f)
        }

        // 3. 右侧宽幅解耦曲线：模糊于 0.72*core 先起步，透明于 0.77*core 后起步（0.75*core 处已明显模糊但仍全不透明）
        val rightLead = StandbyAodPolicy.evaluateProgressiveBlurSample(
            xPx = coreWidthPx * 0.75f,
            totalWidthPx = totalWidthPx,
            heightPx = heightPx,
            coreWidthPx = coreWidthPx,
            leftBlurWidthPx = leftBlurWidthPx,
            fadeFraction = 1f,
        )
        assertTrue("模糊必须先于透明起跑: sigma=${rightLead.sigmaRightPx}", rightLead.sigmaRightPx > 0.5f)
        assertEquals(1f, rightLead.alpha, 0.0001f)

        val rightEnd = StandbyAodPolicy.evaluateProgressiveBlurSample(
            xPx = totalWidthPx,
            totalWidthPx = totalWidthPx,
            heightPx = heightPx,
            coreWidthPx = coreWidthPx,
            leftBlurWidthPx = leftBlurWidthPx,
            fadeFraction = 1f,
        )
        assertEquals(0f, rightEnd.alpha, 0.0001f)
        assertEquals(
            heightPx * StandbyAodPolicy.FULL_HEIGHT_RIGHT_BLUR_MAX_SIGMA_FRACTION *
                (1f + StandbyAodPolicy.FULL_HEIGHT_MIRROR_EDGE_SIGMA_BOOST_FRACTION),
            rightEnd.sigmaRightPx,
            0.001f,
        )

        // 4. 验证右侧透明起点与终点均为 C² 零斜率边界
        val eps = 2f
        val alphaStart = coreWidthPx * StandbyAodPolicy.FULL_HEIGHT_RIGHT_ALPHA_START_CORE_FRACTION
        val startSlope = abs(
            (StandbyAodPolicy.progressiveRightOnlyAlpha(alphaStart, totalWidthPx, coreWidthPx, 1f) -
                StandbyAodPolicy.progressiveRightOnlyAlpha(alphaStart + eps, totalWidthPx, coreWidthPx, 1f)) / eps,
        )
        val endSlope = abs(
            (StandbyAodPolicy.progressiveRightOnlyAlpha(totalWidthPx - eps, totalWidthPx, coreWidthPx, 1f) -
                StandbyAodPolicy.progressiveRightOnlyAlpha(totalWidthPx, totalWidthPx, coreWidthPx, 1f)) / eps,
        )
        assertTrue("右内边界斜率应趋近 0: $startSlope", startSlope < 0.001f)
        assertTrue("右外缘斜率应趋近 0: $endSlope", endSlope < 0.001f)

        // 5. 软件兜底停靠点仅对右侧渐隐，左侧保持 1.0，fade=0 全不透明
        val (fullPos, fullAlphas) = StandbyAodPolicy.resolveHorizontalFadeEffectiveAlphas(1f, totalWidthPx, coreWidthPx)
        assertEquals(0f, fullPos.first(), 0.0001f)
        assertEquals(1f, fullAlphas.first(), 0.0001f)
        assertEquals(1f, fullPos.last(), 0.0001f)
        assertEquals(0f, fullAlphas.last(), 0.0001f)

        val (_, zeroAlphas) = StandbyAodPolicy.resolveHorizontalFadeEffectiveAlphas(0f, totalWidthPx, coreWidthPx)
        assertEquals(1f, zeroAlphas.first(), 0.0001f)
        assertEquals(1f, zeroAlphas.last(), 0.0001f)
    }

    @Test
    fun `3to4 tall cover narrows core to 0_86H keeping total width and rightPanel invariant while notification underlay uses 1x clamp in full height`() {
        val square = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 2670f,
            canvasHeight = 1200f,
            cutoutLeft = 140f,
            cutoutRight = 0f,
            density = 3f,
            fullHeightCover = true,
            coverAspectRatio = 1f,
        )
        val tall = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 2670f,
            canvasHeight = 1200f,
            cutoutLeft = 140f,
            cutoutRight = 0f,
            density = 3f,
            fullHeightCover = true,
            coverAspectRatio = 0.75f,
        )

        assertEquals(0f, square.coverCoreLeftOffset, 0.001f)
        assertEquals(0f, square.leftBlurWidth, 0.001f)
        assertTrue(square.isStaticFullHeightCover)
        assertTrue(tall.coverCoreLeftOffset > 70f)
        assertFalse(tall.isStaticFullHeightCover)
        assertEquals(1200f, square.coverCoreWidth, 0.01f)
        assertEquals(1200f * StandbyAodPolicy.FULL_HEIGHT_TALL_CORE_WIDTH_HEIGHT_RATIO, tall.coverCoreWidth, 0.01f)
        assertEquals(
            "1:1 静态封面左移后应与右栏歌词左缘保留 0.115H 呼吸带",
            1200f * 0.115f,
            square.rightPanelLeft - (square.coverCoreLeftOffset + square.coverCoreWidth),
            0.5f,
        )
        assertEquals("切换 1:1 与 3:4 时总宽度必须恒定", square.coverWidth, tall.coverWidth, 0.001f)
        assertEquals("切换 1:1 与 3:4 时右栏歌词左缘必须恒定", square.rightPanelLeft, tall.rightPanelLeft, 0.001f)
        assertTrue(tall.leftBlurWidth >= 140f * 1.45f)

        val (sqScaleX, sqScaleY, _) = StandbyAodPolicy.computeCropTransformSpec(
            viewWidth = square.coverCoreWidth,
            viewHeight = square.coverSide,
            contentWidth = 1000,
            contentHeight = 1000,
            fallbackAspectRatio = 1f,
        )
        assertEquals("横屏 1:1 封面必须零裁切 (scaleX=1f)", 1f, sqScaleX, 0.001f)
        assertEquals("横屏 1:1 封面必须零裁切 (scaleY=1f)", 1f, sqScaleY, 0.001f)

        // 右移后的核心区配合 coreLeftPx，核心清晰区零模糊，右缘 0.72*coreW..0.77*coreW 仍满足模糊先于透明
        val shiftedLead = StandbyAodPolicy.evaluateProgressiveBlurSample(
            xPx = tall.coverCoreLeftOffset + tall.coverCoreWidth * 0.75f,
            totalWidthPx = tall.coverWidth,
            heightPx = tall.coverSide,
            coreWidthPx = tall.coverCoreWidth,
            leftBlurWidthPx = tall.leftBlurWidth,
            fadeFraction = 1f,
            coreLeftPx = tall.coverCoreLeftOffset,
        )
        assertTrue(shiftedLead.sigmaRightPx > 0.1f)
        assertEquals(1f, shiftedLead.alpha, 0.0001f)

        // 静态 1:1 封面采用 0.74/0.80/0.048/1.3/0.45 档位，3:4 动态保持 0.72/0.77/0.042/1.5/0.38。
        val maxStaticRightSigma = square.coverSide * StandbyAodPolicy.FULL_HEIGHT_STATIC_RIGHT_BLUR_MAX_SIGMA_FRACTION
        val maxDynamicRightSigma = tall.coverSide * StandbyAodPolicy.FULL_HEIGHT_RIGHT_BLUR_MAX_SIGMA_FRACTION
        val squareAtCoreRight = StandbyAodPolicy.evaluateProgressiveBlurSample(
            xPx = square.coverCoreLeftOffset + square.coverCoreWidth,
            totalWidthPx = square.coverWidth,
            heightPx = square.coverSide,
            coreWidthPx = square.coverCoreWidth,
            leftBlurWidthPx = square.leftBlurWidth,
            fadeFraction = 1f,
            coreLeftPx = square.coverCoreLeftOffset,
            isStaticCover = square.isStaticFullHeightCover,
        )
        assertTrue(
            "1:1 静态封面右缘内部模糊应保持柔和（<40% maxSigma）: ${squareAtCoreRight.sigmaRightPx}/$maxStaticRightSigma",
            squareAtCoreRight.sigmaRightPx < maxStaticRightSigma * 0.40f,
        )
        val tallAtCoreRight = StandbyAodPolicy.evaluateProgressiveBlurSample(
            xPx = tall.coverCoreLeftOffset + tall.coverCoreWidth,
            totalWidthPx = tall.coverWidth,
            heightPx = tall.coverSide,
            coreWidthPx = tall.coverCoreWidth,
            leftBlurWidthPx = tall.leftBlurWidth,
            fadeFraction = 1f,
            coreLeftPx = tall.coverCoreLeftOffset,
            isStaticCover = tall.isStaticFullHeightCover,
        )
        assertTrue(
            "3:4 动态封面右缘内部模糊应保持柔和（<30% maxSigma）: ${tallAtCoreRight.sigmaRightPx}/$maxDynamicRightSigma",
            tallAtCoreRight.sigmaRightPx < maxDynamicRightSigma * 0.30f,
        )
        val previewFull = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = StandbyAodPolicy.REFERENCE_LANDSCAPE_WIDTH_DP,
            canvasHeight = StandbyAodPolicy.REFERENCE_LANDSCAPE_HEIGHT_DP,
            cutoutLeft = 0f,
            cutoutRight = 0f,
            density = 1f,
            fullHeightCover = true,
        )
        assertEquals(
            minOf(
                StandbyAodPolicy.REFERENCE_LANDSCAPE_HEIGHT_DP * StandbyAodPolicy.FULL_HEIGHT_COVER_WIDTH_HEIGHT_RATIO,
                StandbyAodPolicy.REFERENCE_LANDSCAPE_WIDTH_DP * StandbyAodPolicy.FULL_HEIGHT_COVER_MAX_CANVAS_FRACTION,
            ),
            previewFull.coverWidth,
            0.01f,
        )

        val (scaleX, scaleY, pivotY) = StandbyAodPolicy.computeCropTransformSpec(
            viewWidth = tall.coverCoreWidth,
            viewHeight = tall.coverSide,
            contentWidth = 830,
            contentHeight = 1106,
            fallbackAspectRatio = 0.75f,
        )
        assertEquals(1f, scaleX, 0.001f)
        assertTrue("3:4 放入 0.86H 核心区时纵向放大倍率应大幅降到 ~1.147x: $scaleY", scaleY in 1.13f..1.16f)
        assertEquals(0.18f, pivotY, 0.001f)
        val totalTrimFraction = 1f - 1f / scaleY
        val topTrimFraction = totalTrimFraction * pivotY
        assertTrue("总裁切比例应低于 13%: $totalTrimFraction", totalTrimFraction < 0.13f)
        assertTrue("顶部裁切比例应低于 3%: $topTrimFraction", topTrimFraction < 0.03f)

        // 通知提醒全高贴边策略：标准态退远 + DECAL，全高态保持 1.0f + CLAMP
        assertEquals(0.94f, StandbyAodPolicy.resolveNotificationHeroScale(0.94f, 0f), 0.0001f)
        assertEquals(1.00f, StandbyAodPolicy.resolveNotificationHeroScale(0.94f, 1f), 0.0001f)
        assertFalse(StandbyAodPolicy.shouldUseClampNotificationHeroBlur(0f))
        assertTrue(StandbyAodPolicy.shouldUseClampNotificationHeroBlur(1f))
    }

    @Test
    fun `file channel media data source handles chunked random boundary EOF and closed reads cleanly`() {
        val dir = createTempDirectory("standby_fds_test").toFile()
        try {
            val file = File(dir, "sample.mp4")
            val expected = ByteArray(10_000) { idx -> (idx * 31 + 7).toByte() }
            file.writeBytes(expected)

            val dataSource = FileChannelMediaDataSource(file)
            assertEquals(10_000L, dataSource.size)

            // zero-size read returns 0 per MediaDataSource contract
            val buf = ByteArray(256)
            assertEquals(0, dataSource.readAt(0L, buf, 0, 0))

            // chunked sequential + non-zero offset reads
            val part1 = ByteArray(128)
            assertEquals(128, dataSource.readAt(0L, part1, 0, 128))
            assertTrue(expected.copyOfRange(0, 128).contentEquals(part1))

            // random seek read with buffer offset
            val offsetBuf = ByteArray(120)
            assertEquals(100, dataSource.readAt(4321L, offsetBuf, 10, 100))
            assertTrue(expected.copyOfRange(4321, 4421).contentEquals(offsetBuf.copyOfRange(10, 110)))

            // short read near EOF
            val tail = ByteArray(16)
            assertEquals(5, dataSource.readAt(9_995L, tail, 0, 16))
            assertTrue(expected.copyOfRange(9_995, 10_000).contentEquals(tail.copyOfRange(0, 5)))

            // exact EOF and beyond EOF return -1
            assertEquals(-1, dataSource.readAt(10_000L, tail, 0, 16))
            assertEquals(-1, dataSource.readAt(12_000L, tail, 0, 16))

            // after close() size and reads safely return -1 without throwing
            dataSource.close()
            assertEquals(-1L, dataSource.size)
            assertEquals(-1, dataSource.readAt(0L, part1, 0, 64))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `hls selector prefers sdr avc1 and hevc over dolby vision even when dv matches resolution closer`() {
        val masterWithDv = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=1200000,RESOLUTION=720x720,CODECS="avc1.64001f"
            720_avc.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2600000,RESOLUTION=1080x1080,CODECS="dvh1.05.01"
            1080_dv.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=3200000,RESOLUTION=1080x1080,CODECS="dvhe.05.01"
            1080_dvhe.m3u8
        """.trimIndent()
        val variantsDv = StandbyHlsPlaylistParser.parseMasterPlaylist(
            masterWithDv,
            "https://cdn.example.com/root/master.m3u8",
        )
        val selectedSdr = StandbyHlsPlaylistParser.selectBestVariant(variantsDv, targetSidePx = 1080)
        assertNotNull(selectedSdr)
        assertEquals("https://cdn.example.com/root/720_avc.m3u8", selectedSdr!!.url)

        val masterHevcVsDv = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=1500000,RESOLUTION=720x720,CODECS="hvc1.1.6.L120"
            720_hvc.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2600000,RESOLUTION=1080x1080,CODECS="dvh1.05.01"
            1080_dv.m3u8
        """.trimIndent()
        val variantsHevc = StandbyHlsPlaylistParser.parseMasterPlaylist(
            masterHevcVsDv,
            "https://cdn.example.com/root/master.m3u8",
        )
        val selectedHevc = StandbyHlsPlaylistParser.selectBestVariant(variantsHevc, targetSidePx = 1080)
        assertNotNull(selectedHevc)
        assertEquals("https://cdn.example.com/root/720_hvc.m3u8", selectedHevc!!.url)

        val masterDvOnly = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=2600000,RESOLUTION=1080x1080,CODECS="dvh1.05.01"
            1080_dv.m3u8
        """.trimIndent()
        val selectedDvFallback = StandbyHlsPlaylistParser.selectBestVariant(
            StandbyHlsPlaylistParser.parseMasterPlaylist(masterDvOnly, "https://cdn.example.com/root/master.m3u8"),
            targetSidePx = 1080,
        )
        assertEquals("https://cdn.example.com/root/1080_dv.m3u8", selectedDvFallback!!.url)
    }

    @Test
    fun `mirror edge sigma boost enhances overflow by 38 percent while preserving core clarity and boundary continuity`() {
        val totalW = 1584f
        val height = 1200f
        val coreLeft = 180f
        val coreWidth = 1032f // 3:4 dynamic cover shifted for cutout
        val coreRight = coreLeft + coreWidth // 1212f
        val leftBlur = coreLeft + 220f // 400f
        val baseLeftMax = height * StandbyAodPolicy.FULL_HEIGHT_LEFT_BLUR_MAX_SIGMA_FRACTION // 36.0f
        val baseRightMax = height * StandbyAodPolicy.FULL_HEIGHT_RIGHT_BLUR_MAX_SIGMA_FRACTION // 50.4f

        // 1. 中心清晰区保持零模糊、100% 不透明（不因全局抬高 sigma 而变糊）
        for (x in listOf(leftBlur, (coreLeft + coreRight) * 0.5f, coreLeft + coreWidth * 0.71f)) {
            val s = StandbyAodPolicy.evaluateProgressiveBlurSample(
                xPx = x,
                totalWidthPx = totalW,
                heightPx = height,
                coreWidthPx = coreWidth,
                leftBlurWidthPx = leftBlur,
                fadeFraction = 1f,
                coreLeftPx = coreLeft,
            )
            assertEquals(0f, s.totalSigmaPx, 0.0001f)
            assertEquals(1f, s.alpha, 0.0001f)
        }

        // 2. 真实画面内部渐进区（coreLeft <= x <= coreRight）与原公式完全一致（未加 38%）
        val innerLeft = StandbyAodPolicy.evaluateProgressiveBlurSample(
            xPx = coreLeft,
            totalWidthPx = totalW,
            heightPx = height,
            coreWidthPx = coreWidth,
            leftBlurWidthPx = leftBlur,
            fadeFraction = 1f,
            coreLeftPx = coreLeft,
        )
        val expectedDLeftAtBoundary = (leftBlur - coreLeft) / leftBlur
        val expectedBaseAtCoreLeft = baseLeftMax * expectedDLeftAtBoundary * kotlin.math.sqrt(expectedDLeftAtBoundary)
        assertEquals(expectedBaseAtCoreLeft, innerLeft.sigmaLeftPx, 0.001f)

        val innerRight = StandbyAodPolicy.evaluateProgressiveBlurSample(
            xPx = coreRight,
            totalWidthPx = totalW,
            heightPx = height,
            coreWidthPx = coreWidth,
            leftBlurWidthPx = leftBlur,
            fadeFraction = 1f,
            coreLeftPx = coreLeft,
        )
        val rightStart = coreLeft + coreWidth * StandbyAodPolicy.FULL_HEIGHT_RIGHT_BLUR_START_CORE_FRACTION
        val expectedDRightAtBoundary = (coreRight - rightStart) / (totalW - rightStart)
        val expectedBaseAtCoreRight = baseRightMax * expectedDRightAtBoundary * kotlin.math.sqrt(expectedDRightAtBoundary)
        assertEquals(expectedBaseAtCoreRight, innerRight.sigmaRightPx, 0.001f)

        // 3. 左右外扩边缘局部增强 38%（左侧 x=0 -> 36*1.38=49.68；右侧 x=1584 -> 50.4*1.38=69.552）
        val expectedBoostFactor = 1f + StandbyAodPolicy.FULL_HEIGHT_MIRROR_EDGE_SIGMA_BOOST_FRACTION
        val leftOuter = StandbyAodPolicy.evaluateProgressiveBlurSample(
            xPx = 0f,
            totalWidthPx = totalW,
            heightPx = height,
            coreWidthPx = coreWidth,
            leftBlurWidthPx = leftBlur,
            fadeFraction = 1f,
            coreLeftPx = coreLeft,
        )
        assertEquals(baseLeftMax * expectedBoostFactor, leftOuter.sigmaLeftPx, 0.001f)
        assertEquals(1f, leftOuter.alpha, 0.0001f)

        val rightOuter = StandbyAodPolicy.evaluateProgressiveBlurSample(
            xPx = totalW,
            totalWidthPx = totalW,
            heightPx = height,
            coreWidthPx = coreWidth,
            leftBlurWidthPx = leftBlur,
            fadeFraction = 1f,
            coreLeftPx = coreLeft,
        )
        assertEquals(baseRightMax * expectedBoostFactor, rightOuter.sigmaRightPx, 0.001f)
        assertEquals(0f, rightOuter.alpha, 0.0001f)

        // 4. 边界 C⁰ 连续 + 外扩方向严格单调递增（±0.5px 内无突变跳变）
        val justOutsideLeft = StandbyAodPolicy.evaluateProgressiveBlurSample(
            xPx = coreLeft - 0.5f,
            totalWidthPx = totalW,
            heightPx = height,
            coreWidthPx = coreWidth,
            leftBlurWidthPx = leftBlur,
            fadeFraction = 1f,
            coreLeftPx = coreLeft,
        )
        val justInsideLeft = StandbyAodPolicy.evaluateProgressiveBlurSample(
            xPx = coreLeft + 0.5f,
            totalWidthPx = totalW,
            heightPx = height,
            coreWidthPx = coreWidth,
            leftBlurWidthPx = leftBlur,
            fadeFraction = 1f,
            coreLeftPx = coreLeft,
        )
        assertTrue(abs(justOutsideLeft.sigmaLeftPx - innerLeft.sigmaLeftPx) < 0.25f)
        assertTrue(abs(innerLeft.sigmaLeftPx - justInsideLeft.sigmaLeftPx) < 0.25f)
        assertTrue(leftOuter.sigmaLeftPx > justOutsideLeft.sigmaLeftPx && justOutsideLeft.sigmaLeftPx > innerLeft.sigmaLeftPx)

        val justInsideRight = StandbyAodPolicy.evaluateProgressiveBlurSample(
            xPx = coreRight - 0.5f,
            totalWidthPx = totalW,
            heightPx = height,
            coreWidthPx = coreWidth,
            leftBlurWidthPx = leftBlur,
            fadeFraction = 1f,
            coreLeftPx = coreLeft,
        )
        val justOutsideRight = StandbyAodPolicy.evaluateProgressiveBlurSample(
            xPx = coreRight + 0.5f,
            totalWidthPx = totalW,
            heightPx = height,
            coreWidthPx = coreWidth,
            leftBlurWidthPx = leftBlur,
            fadeFraction = 1f,
            coreLeftPx = coreLeft,
        )
        assertTrue(abs(innerRight.sigmaRightPx - justInsideRight.sigmaRightPx) < 0.25f)
        assertTrue(abs(justOutsideRight.sigmaRightPx - innerRight.sigmaRightPx) < 0.25f)
        assertTrue(rightOuter.sigmaRightPx > justOutsideRight.sigmaRightPx && justOutsideRight.sigmaRightPx > innerRight.sigmaRightPx)

        // 5. AGSL 着色器源码与 CPU 公式同源包含渐近浅色带、0.38 早起势糊度增强、无额外 pass
        val agslSource = StandbyCoverFadeEffect.agslPassH1SourceForTest()
        val vertAgslSource = StandbyCoverFadeEffect.agslVertPassH1SourceForTest()
        assertTrue(agslSource.contains("${StandbyAodPolicy.FULL_HEIGHT_MIRROR_EDGE_SIGMA_BOOST_FRACTION}"))
        assertTrue(agslSource.contains("${StandbyAodPolicy.MIRROR_REACH_INITIAL_SLOPE}"))
        assertTrue(agslSource.contains("${StandbyAodPolicy.MIRROR_REACH_KNEE_PX}"))
        assertTrue(agslSource.contains("1.0 - invMLeft * invMLeft"))
        assertTrue(agslSource.contains("1.0 - invMRight * invMRight"))
        assertTrue(vertAgslSource.contains("${StandbyAodPolicy.MIRROR_REACH_INITIAL_SLOPE}"))
        assertTrue(vertAgslSource.contains("1.0 - invMBottom * invMBottom"))
        assertTrue(agslSource.contains("resolveBleedExpand"))
        assertTrue(agslSource.contains("bleedSigmaFactor"))
        assertTrue(vertAgslSource.contains("resolveBleedExpand"))
        assertTrue(vertAgslSource.contains("bleedSigmaFactor"))
        assertTrue(agslSource.contains("uBlurStartFrac"))
        assertTrue(agslSource.contains("uAlphaStartFrac"))
        assertTrue(agslSource.contains("uMirrorBoost"))
        assertTrue(agslSource.contains("uSigmaPower"))
        assertTrue(agslSource.contains("dRightBlur > 0.0 ? pow(dRightBlur, uSigmaPower) : 0.0"))
        assertTrue(vertAgslSource.contains("uBlurStartFrac"))
        assertTrue(vertAgslSource.contains("uAlphaStartFrac"))
        assertTrue(vertAgslSource.contains("uMirrorBoost"))
        assertTrue(vertAgslSource.contains("uSigmaPower"))
        assertTrue(vertAgslSource.contains("dBottom > 0.0 ? pow(dBottom, uSigmaPower) : 0.0"))
        assertTrue(agslSource.contains("boostLeft"))
        assertTrue(agslSource.contains("boostRight"))
    }

    @Test
    fun `disk cache cleans stale orphan tmp files while preserving active and fresh tmp files`() {
        val dir = createTempDirectory("standby_video_tmp_cleanup_test").toFile()
        try {
            val cache = StandbyVideoDiskCache(cacheDir = dir, maxBytes = 1024L, maxEntryBytes = 512L)
            val now = 1_000_000_000L
            val activeTemp = cache.createTempFile("active_key").apply {
                writeBytes(ByteArray(16) { 1 })
                setLastModified(now - StandbyVideoDiskCache.STALE_TEMP_AGE_MS - 60_000L)
            }
            val orphanStale = File(dir, "orphan_old.123.tmp").apply {
                writeBytes(ByteArray(16) { 2 })
                setLastModified(now - StandbyVideoDiskCache.STALE_TEMP_AGE_MS - 1_000L)
            }
            val orphanFresh = File(dir, "orphan_fresh.456.tmp").apply {
                writeBytes(ByteArray(16) { 3 })
                setLastModified(now - 5_000L)
            }

            // 首次查询触发孤立旧临时文件清理
            assertNull(cache.getIfValid("missing_key", nowMs = now))
            assertTrue("Active in-flight temp file must be preserved", activeTemp.exists())
            assertFalse("Stale orphan temp file must be cleaned", orphanStale.exists())
            assertTrue("Fresh orphan temp file must be preserved", orphanFresh.exists())

            // release 后不再受保护，下次 commit/trim 清理
            cache.releaseTempFile(activeTemp)
            val key = cache.keyFor("https://cdn.example.com/ok.m3u8", 720)
            val committedTemp = cache.createTempFile(key).apply { writeBytes(ByteArray(32) { 4 }) }
            assertNotNull(cache.commitTempFile(key, committedTemp, nowMs = now))
            assertFalse("Released stale temp file must be cleaned on trim", activeTemp.exists())
        } finally {
            dir.deleteRecursively()
        }
    }
}
