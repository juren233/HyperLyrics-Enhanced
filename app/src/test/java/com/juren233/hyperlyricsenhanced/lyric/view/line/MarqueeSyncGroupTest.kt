/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.lyric.view.line

import android.content.Context
import android.graphics.Paint
import android.widget.FrameLayout
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.view.METADATA_STATIC_CONTENT
import com.juren233.hyperlyricsenhanced.lyric.view.RichLyricLineView
import com.juren233.hyperlyricsenhanced.lyric.view.SpaceGateRichLyricLineView
import com.juren233.hyperlyricsenhanced.lyric.view.line.model.LyricModel
import com.juren233.hyperlyricsenhanced.lyric.model.lyricMetadataOf
import com.juren233.hyperlyricsenhanced.root.island.IslandMetadataMarqueeSync
import com.juren233.hyperlyricsenhanced.root.island.IslandProbeUtils
import com.juren233.hyperlyricsenhanced.root.island.IslandSlotRuntimeConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
class MarqueeSyncGroupTest {

    private fun plainModel(text: String, widthPx: Float): LyricModel =
        LyricModel(text = text, words = emptyList()).apply {
            updateSizes(Paint(), preparedTextWidth = widthPx)
        }

    private fun configureRenderer(
        renderer: ScrollTextRenderer,
        ghostSpacingPx: Float = 120f,
        speedDpPerSec: Float = 40f,
        initialDelayMs: Int = 400,
        loopDelayMs: Int = 800,
        repeatCount: Int = -1,
        stopAtEnd: Boolean = true,
    ) {
        renderer.ghostSpacing = ghostSpacingPx
        renderer.scrollSpeed = speedDpPerSec
        renderer.initialDelayMs = initialDelayMs
        renderer.loopDelayMs = loopDelayMs
        renderer.repeatCount = repeatCount
        renderer.stopAtEnd = stopAtEnd
    }

    private fun configureSpaceGateRenderer(
        renderer: SpaceGateScrollTextRenderer,
        ghostSpacingPx: Float = 120f,
        speedDpPerSec: Float = 40f,
        initialDelayMs: Int = 400,
        loopDelayMs: Int = 800,
        repeatCount: Int = -1,
        stopAtEnd: Boolean = true,
    ) {
        renderer.ghostSpacing = ghostSpacingPx
        renderer.scrollSpeed = speedDpPerSec
        renderer.initialDelayMs = initialDelayMs
        renderer.loopDelayMs = loopDelayMs
        renderer.repeatCount = repeatCount
        renderer.stopAtEnd = stopAtEnd
    }

    @Test
    fun `infinite loop keeps title and artist strictly phase-locked across 5 wraps`() {
        val viewWidth = 180
        val titleModel = plainModel("Song Title Overflow", 420f) // unit = 540
        val artistModel = plainModel("Artist Overflow", 240f) // unit = 360

        val group = MarqueeSyncGroup()
        val title = ScrollTextRenderer()
        val artist = ScrollTextRenderer()
        configureRenderer(title, ghostSpacingPx = 120f, speedDpPerSec = 40f, initialDelayMs = 400, loopDelayMs = 800, repeatCount = -1, stopAtEnd = true)
        configureRenderer(artist, ghostSpacingPx = 120f, speedDpPerSec = 40f, initialDelayMs = 400, loopDelayMs = 800, repeatCount = -1, stopAtEnd = true)
        group.configure(
            baseSpeedPxPerMs = title.scrollSpeed,
            initialDelayMs = 400,
            loopDelayMs = 800,
            repeatCount = -1,
            stopAtEnd = true,
        )
        title.syncGroup = group
        artist.syncGroup = group

        val titleState = LineState()
        val artistState = LineState()
        title.update(titleModel, titleState, 0L, viewWidth, 40)
        artist.update(artistModel, artistState, 0L, viewWidth, 40)

        assertEquals(MarqueeSyncGroup.Phase.INITIAL_DELAY, group.phase)
        assertEquals(0f, titleState.scrollOffset, 0f)
        assertEquals(0f, artistState.scrollOffset, 0f)

        // 20ms per frame => 50 fps, clean exact math at density=1.0 (0.8px/frame on master)
        val deltaMs = 20L
        val deltaNanos = deltaMs * 1_000_000L
        var frameTimeNanos = 1_000_000_000L

        val wrapFrames = mutableListOf<Int>()
        val resumeFrames = mutableListOf<Int>()
        var prevPhase = group.phase
        var prevTitleOffset = 0f

        var maxRatioDrift = 0f
        var frame = 0
        var lastRepeatObserved = 0
        val traceLines = mutableListOf<String>()

        while (group.currentRepeat < 5 || (group.currentRepeat == 5 && group.phase != MarqueeSyncGroup.Phase.SCROLLING)) {
            frame++
            frameTimeNanos += deltaNanos

            val tChanged = title.step(deltaNanos, titleModel, titleState, viewWidth, frameTimeNanos)
            val aChanged = artist.step(deltaNanos, artistModel, artistState, viewWidth, frameTimeNanos)

            val ratioDrift = abs((artistState.scrollOffset / 360f) - (titleState.scrollOffset / 540f))
            if (ratioDrift > maxRatioDrift) maxRatioDrift = ratioDrift
            assertEquals("frame=$frame phase=${group.phase}", 0f, ratioDrift, 1e-5f)
            assertEquals(
                "frame=$frame redraw mismatch t=$tChanged a=$aChanged",
                tChanged,
                aChanged,
            )

            if (group.phase == MarqueeSyncGroup.Phase.INITIAL_DELAY) {
                assertEquals(0f, titleState.scrollOffset, 0f)
                assertEquals(0f, artistState.scrollOffset, 0f)
                assertFalse(tChanged)
            }

            if (prevPhase == MarqueeSyncGroup.Phase.SCROLLING && group.phase == MarqueeSyncGroup.Phase.LOOP_DELAY) {
                wrapFrames += frame
                assertEquals(0f, titleState.scrollOffset, 0f)
                assertEquals(0f, artistState.scrollOffset, 0f)
                assertTrue("wrap frame must trigger redraw", tChanged)
                assertTrue("repeat must advance on wrap frame", group.currentRepeat > lastRepeatObserved)
                lastRepeatObserved = group.currentRepeat
                traceLines += "WRAP #${group.currentRepeat} frame=$frame timeMs=${frame * deltaMs} title=${titleState.scrollOffset} artist=${artistState.scrollOffset} phase=${group.phase} redraw=$tChanged/$aChanged"
            }

            if (prevPhase == MarqueeSyncGroup.Phase.LOOP_DELAY && group.phase == MarqueeSyncGroup.Phase.SCROLLING) {
                resumeFrames += frame
                assertEquals(0f, titleState.scrollOffset, 0f)
                assertEquals(0f, artistState.scrollOffset, 0f)
                traceLines += "RESUME #${group.currentRepeat} frame=$frame timeMs=${frame * deltaMs} phase=${group.phase}"
            }

            // Capture representative frames around initial start and first wrap
            if (frame in listOf(1, 19, 20, 21, 22, 350, 695, 696, 735, 736, 737)) {
                traceLines += "TRACE frame=$frame timeMs=${frame * deltaMs} phase=${group.phase} rep=${group.currentRepeat} prog=${"%.4f".format(group.progress)} title=${"%.2f".format(titleState.scrollOffset)} artist=${"%.2f".format(artistState.scrollOffset)} redraw=$tChanged"
            }

            if (prevPhase == MarqueeSyncGroup.Phase.INITIAL_DELAY && group.phase == MarqueeSyncGroup.Phase.SCROLLING) {
                traceLines += "START frame=$frame timeMs=${frame * deltaMs} phase=${group.phase}"
            }

            if (group.phase == MarqueeSyncGroup.Phase.SCROLLING && prevTitleOffset < titleState.scrollOffset) {
                // Only valid to jump back to 0 on wrap frames
                assertEquals(0f, titleState.scrollOffset, 0f)
            }
            prevPhase = group.phase
            prevTitleOffset = titleState.scrollOffset

            // Safety cap
            assertTrue("loop took too many frames: $frame", frame < 5000)
        }

        assertEquals(5, wrapFrames.size)
        assertEquals(5, resumeFrames.size)
        assertEquals(0f, maxRatioDrift, 1e-5f)
        // Loop delay is exactly 800ms => 40 frames at 20ms/frame
        for (i in wrapFrames.indices) {
            assertEquals(40, resumeFrames[i] - wrapFrames[i])
        }
        println("=== INFINITE LOOP TRACE (540/360, vw=180, 40dp/s, init=400ms, loop=800ms, 20ms/frame) ===")
        traceLines.forEach(::println)
        println("wrapFrames=$wrapFrames resumeFrames=$resumeFrames maxRatioDrift=$maxRatioDrift")
    }

    @Test
    fun `single pass stopAtEnd lands both rows at right edges on the same frame`() {
        val viewWidth = 180
        val titleModel = plainModel("Long Song Title", 420f) // overflow = 240
        val artistModel = plainModel("Short Overflow", 240f) // overflow = 60

        val group = MarqueeSyncGroup()
        val title = ScrollTextRenderer()
        val artist = ScrollTextRenderer()
        configureRenderer(title, ghostSpacingPx = 120f, speedDpPerSec = 40f, initialDelayMs = 400, loopDelayMs = 800, repeatCount = 1, stopAtEnd = true)
        configureRenderer(artist, ghostSpacingPx = 120f, speedDpPerSec = 40f, initialDelayMs = 400, loopDelayMs = 800, repeatCount = 1, stopAtEnd = true)
        group.configure(
            baseSpeedPxPerMs = title.scrollSpeed,
            initialDelayMs = 400,
            loopDelayMs = 800,
            repeatCount = 1,
            stopAtEnd = true,
        )
        title.syncGroup = group
        artist.syncGroup = group

        val titleState = LineState()
        val artistState = LineState()
        title.update(titleModel, titleState, 0L, viewWidth, 40)
        artist.update(artistModel, artistState, 0L, viewWidth, 40)

        val deltaMs = 20L
        val deltaNanos = deltaMs * 1_000_000L
        var frameTimeNanos = 2_000_000_000L
        var frame = 0
        var finishFrame = -1
        val traceLines = mutableListOf<String>()

        while (!title.isFinished || !artist.isFinished) {
            frame++
            frameTimeNanos += deltaNanos
            val tChanged = title.step(deltaNanos, titleModel, titleState, viewWidth, frameTimeNanos)
            val aChanged = artist.step(deltaNanos, artistModel, artistState, viewWidth, frameTimeNanos)

            assertEquals(tChanged, aChanged)
            assertEquals(title.isFinished, artist.isFinished)
            assertEquals(titleState.isScrollFinished, artistState.isScrollFinished)

            if (group.phase == MarqueeSyncGroup.Phase.SCROLLING || title.isFinished) {
                // Short line moves strictly at 0.25x of long line (60 / 240)
                assertEquals(titleState.scrollOffset * 0.25f, artistState.scrollOffset, 1e-4f)
            }

            if (frame in listOf(1, 20, 21, 170, 319, 320)) {
                traceLines += "STOP_TRACE frame=$frame timeMs=${frame * deltaMs} phase=${group.phase} prog=${"%.4f".format(group.progress)} title=${"%.2f".format(titleState.scrollOffset)} artist=${"%.2f".format(artistState.scrollOffset)} fin=${title.isFinished}/${artist.isFinished} redraw=$tChanged"
            }

            if (title.isFinished) {
                finishFrame = frame
                assertEquals(-240f, titleState.scrollOffset, 1e-4f)
                assertEquals(-60f, artistState.scrollOffset, 1e-4f)
                assertTrue(tChanged && aChanged)
                break
            }
            assertTrue("did not finish in time", frame < 1000)
        }

        // Subsequent frame after finish must return false without moving
        frameTimeNanos += deltaNanos
        assertFalse(title.step(deltaNanos, titleModel, titleState, viewWidth, frameTimeNanos))
        assertFalse(artist.step(deltaNanos, artistModel, artistState, viewWidth, frameTimeNanos))
        assertEquals(-240f, titleState.scrollOffset, 1e-4f)
        assertEquals(-60f, artistState.scrollOffset, 1e-4f)
        assertTrue(finishFrame > 0)

        println("=== SINGLE-PASS STOP-AT-END TRACE (overflow 240/60, vw=180, 40dp/s, init=400ms, 20ms/frame) ===")
        traceLines.forEach(::println)
    }

    @Test
    fun `same frameTimeNanos only advances once and long pause delta is clamped to 100ms`() {
        val viewWidth = 180
        val titleModel = plainModel("Song Title", 420f) // overflow 240
        val artistModel = plainModel("Artist", 240f) // overflow 60

        val group = MarqueeSyncGroup()
        val title = ScrollTextRenderer()
        val artist = ScrollTextRenderer()
        configureRenderer(title, initialDelayMs = 0, loopDelayMs = 0, repeatCount = 1, stopAtEnd = true)
        configureRenderer(artist, initialDelayMs = 0, loopDelayMs = 0, repeatCount = 1, stopAtEnd = true)
        group.configure(title.scrollSpeed, initialDelayMs = 0, loopDelayMs = 0, repeatCount = 1, stopAtEnd = true)
        title.syncGroup = group
        artist.syncGroup = group

        val ts = LineState()
        val asState = LineState()
        title.update(titleModel, ts, 0L, viewWidth, 40)
        artist.update(artistModel, asState, 0L, viewWidth, 40)

        // Calling 3 times with identical frameTimeNanos advances only once (50ms)
        val sameFrame = 5_000_000_000L
        assertTrue(title.step(50_000_000L, titleModel, ts, viewWidth, sameFrame))
        assertTrue(artist.step(50_000_000L, artistModel, asState, viewWidth, sameFrame))
        val expectedAfter50ms = -(title.scrollSpeed * 50f)
        assertEquals(expectedAfter50ms, ts.scrollOffset, 1e-4f)
        assertEquals(expectedAfter50ms * 0.25f, asState.scrollOffset, 1e-4f)
        // Third call on the exact same frame must not advance again
        title.step(50_000_000L, titleModel, ts, viewWidth, sameFrame)
        assertEquals(expectedAfter50ms, ts.scrollOffset, 1e-4f)

        // Simulate 5-second pause resume: clamped to 100ms
        val afterPauseFrame = 10_000_000_000L
        title.step(5_000_000_000L, titleModel, ts, viewWidth, afterPauseFrame)
        artist.step(5_000_000_000L, artistModel, asState, viewWidth, afterPauseFrame)
        val expectedAfterClamp = -(title.scrollSpeed * 150f)
        assertEquals(expectedAfterClamp, ts.scrollOffset, 1e-4f)
        assertEquals(expectedAfterClamp * 0.25f, asState.scrollOffset, 1e-4f)
    }

    @Test
    fun `frameTimeNanos zero dedups via lead overflowing member`() {
        val viewWidth = 180
        val titleModel = plainModel("Song Title", 420f)
        val artistModel = plainModel("Artist", 240f)

        val group = MarqueeSyncGroup()
        val title = ScrollTextRenderer()
        val artist = ScrollTextRenderer()
        configureRenderer(title, initialDelayMs = 0, loopDelayMs = 0, repeatCount = 1, stopAtEnd = true)
        configureRenderer(artist, initialDelayMs = 0, loopDelayMs = 0, repeatCount = 1, stopAtEnd = true)
        group.configure(title.scrollSpeed, initialDelayMs = 0, loopDelayMs = 0, repeatCount = 1, stopAtEnd = true)
        title.syncGroup = group
        artist.syncGroup = group

        val ts = LineState()
        val asState = LineState()
        title.update(titleModel, ts, 0L, viewWidth, 40)
        artist.update(artistModel, asState, 0L, viewWidth, 40)

        assertTrue(title.step(50_000_000L, titleModel, ts, viewWidth))
        assertTrue(artist.step(50_000_000L, artistModel, asState, viewWidth))
        val expected = -(title.scrollSpeed * 50f)
        assertEquals(expected, ts.scrollOffset, 1e-4f)
        assertEquals(expected * 0.25f, asState.scrollOffset, 1e-4f)
    }

    @Test
    fun `single overflowing line matches standalone renderer speed exactly`() {
        val viewWidth = 180
        val longModel = plainModel("Long Title", 420f) // overflow 240
        val shortModel = plainModel("Short", 100f) // fits!

        val standalone = ScrollTextRenderer()
        configureRenderer(standalone, ghostSpacingPx = 120f, speedDpPerSec = 40f, initialDelayMs = 0, loopDelayMs = 800, repeatCount = -1, stopAtEnd = true)
        val standaloneState = LineState()
        standalone.update(longModel, standaloneState, 0L, viewWidth, 40)

        val group = MarqueeSyncGroup()
        val syncedLong = ScrollTextRenderer()
        val syncedShort = ScrollTextRenderer()
        configureRenderer(syncedLong, ghostSpacingPx = 120f, speedDpPerSec = 40f, initialDelayMs = 0, loopDelayMs = 800, repeatCount = -1, stopAtEnd = true)
        configureRenderer(syncedShort, ghostSpacingPx = 120f, speedDpPerSec = 40f, initialDelayMs = 0, loopDelayMs = 800, repeatCount = -1, stopAtEnd = true)
        group.configure(syncedLong.scrollSpeed, initialDelayMs = 0, loopDelayMs = 800, repeatCount = -1, stopAtEnd = true)
        syncedLong.syncGroup = group
        syncedShort.syncGroup = group

        val longState = LineState()
        val shortState = LineState()
        syncedLong.update(longModel, longState, 0L, viewWidth, 40)
        syncedShort.update(shortModel, shortState, 0L, viewWidth, 40)

        var frameTime = 1_000_000_000L
        for (i in 1..20) {
            frameTime += 25_000_000L
            standalone.step(25_000_000L, longModel, standaloneState, viewWidth, frameTime)
            // Call non-overflowing member FIRST to ensure it does not consume frameTimeNanos
            assertFalse(syncedShort.step(25_000_000L, shortModel, shortState, viewWidth, frameTime))
            assertTrue(syncedLong.step(25_000_000L, longModel, longState, viewWidth, frameTime))
            assertEquals(0f, shortState.scrollOffset, 0f)
            assertTrue(shortState.isScrollFinished)
            assertFalse(syncedShort.isPlaying)
            assertEquals("step=$i", standaloneState.scrollOffset, longState.scrollOffset, 1e-4f)
        }
    }

    @Test
    fun `space gate renderer syncs with group and bypasses when hasRightPreview is true`() {
        val viewWidth = 180
        val titleModel = plainModel("Long SpaceGate Title", 420f) // overflow 240
        val artistModel = plainModel("SpaceGate Artist", 240f) // overflow 60
        val previewModel = plainModel("Next Preview Line", 260f) // overflow 80

        val group = MarqueeSyncGroup()
        val title = SpaceGateScrollTextRenderer()
        val artist = SpaceGateScrollTextRenderer()
        val withPreview = SpaceGateScrollTextRenderer().apply {
            nextLineOnRight = true
            seamX = 90f
        }
        configureSpaceGateRenderer(title, initialDelayMs = 0, loopDelayMs = 0, repeatCount = 1, stopAtEnd = true)
        configureSpaceGateRenderer(artist, initialDelayMs = 0, loopDelayMs = 0, repeatCount = 1, stopAtEnd = true)
        configureSpaceGateRenderer(withPreview, initialDelayMs = 0, loopDelayMs = 0, repeatCount = 1, stopAtEnd = true)
        group.configure(title.scrollSpeed, initialDelayMs = 0, loopDelayMs = 0, repeatCount = 1, stopAtEnd = true)
        title.syncGroup = group
        artist.syncGroup = group
        withPreview.syncGroup = group

        val ts = LineState()
        val asState = LineState()
        val ps = LineState()
        title.update(titleModel, ts, 0L, viewWidth, 40)
        artist.update(artistModel, asState, 0L, viewWidth, 40)
        withPreview.update(previewModel, ps, 0L, viewWidth, 40)

        // withPreview must have started its own independent clock, untouched by group
        val frameTime = 3_000_000_000L
        assertTrue(title.step(100_000_000L, titleModel, ts, viewWidth, frameTime))
        assertTrue(artist.step(100_000_000L, artistModel, asState, viewWidth, frameTime))
        assertTrue(withPreview.step(100_000_000L, previewModel, ps, viewWidth, frameTime))

        val fullSpeedDelta = title.scrollSpeed * 100f
        assertEquals(-fullSpeedDelta, ts.scrollOffset, 1e-4f)
        // Synced artist scales down to 0.25x
        assertEquals(-fullSpeedDelta * 0.25f, asState.scrollOffset, 1e-4f)
        // Right preview bypasses syncGroup and advances at its own unscaled speed
        assertEquals(-fullSpeedDelta, ps.scrollOffset, 1e-4f)
    }

    @Test
    fun `cross slot shared group syncs left and right metadata renderers and lyric clear unbinds`() {
        val context = RuntimeEnvironment.getApplication()
        val leftView = RichLyricLineView(context)
        val rightView = RichLyricLineView(context)
        val sgView = SpaceGateRichLyricLineView(context)

        val metaLine = RichLyricLine(
            metadata = lyricMetadataOf(METADATA_STATIC_CONTENT to "true"),
            text = "Very Long Song Title Here",
            words = emptyList(),
            secondary = "Artist Name",
            secondaryWords = emptyList(),
        )
        leftView.line = metaLine
        rightView.line = metaLine
        sgView.line = metaLine

        val sharedGroup = MarqueeSyncGroup()
        leftView.setExternalMetadataMarqueeSyncGroup(sharedGroup)
        rightView.setExternalMetadataMarqueeSyncGroup(sharedGroup)
        leftView.setMetadataMarqueeConfig(40f, 0, 800, -1, true)
        rightView.setMetadataMarqueeConfig(40f, 0, 800, -1, true)

        // Setting metadata config with external group must not throw or override external binding
        assertEquals(MarqueeSyncGroup.Phase.IDLE, sharedGroup.phase)
        sharedGroup.configure(leftView.main.marqueeSpeedPxPerMs, 0, 800, -1, true)
        sharedGroup.restart()
        assertEquals(MarqueeSyncGroup.Phase.SCROLLING, sharedGroup.phase)

        // Clearing external group restores internal group while still in metadata mode
        leftView.setExternalMetadataMarqueeSyncGroup(null)
        assertEquals(MarqueeSyncGroup.Phase.SCROLLING, leftView.internalMetadataSyncGroup.phase)

        // Switching to lyric clears metadata sync completely
        leftView.clearMetadataMarqueeSync()
        assertEquals(MarqueeSyncGroup.Phase.IDLE, leftView.internalMetadataSyncGroup.phase)

        // SpaceGateRichLyricLineView also binds and clears cleanly
        sgView.setMetadataMarqueeConfig(40f, 400, 800, -1, true)
        assertEquals(MarqueeSyncGroup.Phase.INITIAL_DELAY, sgView.internalMetadataSyncGroup.phase)
        sgView.clearMetadataMarqueeSync()
        assertEquals(MarqueeSyncGroup.Phase.IDLE, sgView.internalMetadataSyncGroup.phase)

        // Confirm standalone cross-slot ScrollTextRenderer pair (leftMode=1 + rightMode=2)
        val crossGroup = MarqueeSyncGroup()
        val leftSlot = ScrollTextRenderer()
        val rightSlot = ScrollTextRenderer()
        configureRenderer(leftSlot, ghostSpacingPx = 120f, initialDelayMs = 0, loopDelayMs = 800, repeatCount = -1, stopAtEnd = true)
        configureRenderer(rightSlot, ghostSpacingPx = 120f, initialDelayMs = 0, loopDelayMs = 800, repeatCount = -1, stopAtEnd = true)
        crossGroup.configure(leftSlot.scrollSpeed, 0, 800, -1, true)
        leftSlot.syncGroup = crossGroup
        rightSlot.syncGroup = crossGroup

        val leftModel = plainModel("Left Title", 420f) // unit = 540
        val rightModel = plainModel("Right Artist", 240f) // unit = 360
        val ls = LineState()
        val rs = LineState()
        leftSlot.update(leftModel, ls, 0L, 180, 40)
        rightSlot.update(rightModel, rs, 0L, 180, 40)

        leftSlot.step(100_000_000L, leftModel, ls, 180, 9_000_000_000L)
        rightSlot.step(100_000_000L, rightModel, rs, 180, 9_000_000_000L)
        assertEquals(ls.scrollOffset * (360f / 540f), rs.scrollOffset, 1e-4f)

        // Unbinding returns renderer to independent standalone mode
        rightSlot.syncGroup = null
        assertNull(rightSlot.syncGroup)
        assertSame(crossGroup, leftSlot.syncGroup)
        assertNotNull(leftSlot.syncGroup)
    }

    @Test
    fun `resolveOffsetPx clamps cleanly within travel range`() {
        assertEquals(0f, MarqueeSyncGroup.resolveOffsetPx(0.5f, 0f), 0f)
        assertEquals(0f, MarqueeSyncGroup.resolveOffsetPx(-0.1f, 200f), 0f)
        assertEquals(100f, MarqueeSyncGroup.resolveOffsetPx(0.5f, 200f), 0f)
        assertEquals(200f, MarqueeSyncGroup.resolveOffsetPx(1.5f, 200f), 0f)
    }

    @Test
    fun `ensureStarted does not reset an already running sibling group`() {
        val group = MarqueeSyncGroup()
        val title = ScrollTextRenderer()
        val artist = ScrollTextRenderer()
        configureRenderer(title, initialDelayMs = 0, loopDelayMs = 0, repeatCount = 1, stopAtEnd = true)
        configureRenderer(artist, initialDelayMs = 0, loopDelayMs = 0, repeatCount = 1, stopAtEnd = true)
        group.configure(title.scrollSpeed, initialDelayMs = 0, loopDelayMs = 0, repeatCount = 1, stopAtEnd = true)
        title.syncGroup = group
        artist.syncGroup = group

        val tm = plainModel("Long Title", 420f)
        val am = plainModel("Artist", 240f)
        val ts = LineState()
        val asState = LineState()

        title.update(tm, ts, 0L, 180, 40)
        title.step(100_000_000L, tm, ts, 180, 1_000_000_000L)
        val progressBeforeLateSibling = group.progress
        assertTrue(progressBeforeLateSibling > 0f)

        // Late sibling joining must inherit current progress instead of resetting to 0
        artist.update(am, asState, 0L, 180, 40)
        assertEquals(progressBeforeLateSibling, group.progress, 0f)
        assertEquals(-(progressBeforeLateSibling * 60f), asState.scrollOffset, 1e-4f)
    }

    @Test
    fun `restarting group mid-scroll triggers reset redraw and shrinking clears stale offset`() {
        val viewWidth = 180
        val titleModel = plainModel("Long Song Title", 420f)
        val fitModel = plainModel("Short", 100f)

        val group = MarqueeSyncGroup()
        val title = ScrollTextRenderer()
        configureRenderer(title, initialDelayMs = 400, loopDelayMs = 800, repeatCount = -1, stopAtEnd = true)
        group.configure(title.scrollSpeed, initialDelayMs = 400, loopDelayMs = 800, repeatCount = -1, stopAtEnd = true)
        title.syncGroup = group

        val state = LineState()
        title.update(titleModel, state, 0L, viewWidth, 40)

        // Advance past INITIAL_DELAY (400ms) and scroll forward
        var t = 1_000_000_000L
        for (i in 1..6) {
            t += 100_000_000L
            title.step(100_000_000L, titleModel, state, viewWidth, t)
        }
        assertTrue("expected non-zero scrollOffset before restart", state.scrollOffset < -1f)

        // Restart group while mid-scroll -> phase is INITIAL_DELAY, offset jumps back to 0f
        group.restart()
        assertEquals(MarqueeSyncGroup.Phase.INITIAL_DELAY, group.phase)
        t += 20_000_000L
        assertTrue(
            "first step after mid-scroll restart must redraw offset back to 0",
            title.step(20_000_000L, titleModel, state, viewWidth, t),
        )
        assertEquals(0f, state.scrollOffset, 0f)

        // Next frame still in INITIAL_DELAY with offset already 0f must not redraw
        t += 20_000_000L
        assertFalse(title.step(20_000_000L, titleModel, state, viewWidth, t))

        // Scroll again, then shrink text so it no longer overflows -> one redraw back to 0f, then false
        for (i in 1..6) {
            t += 100_000_000L
            title.step(100_000_000L, titleModel, state, viewWidth, t)
        }
        assertTrue(state.scrollOffset < -1f)
        t += 20_000_000L
        assertTrue(
            "shrinking to fit must redraw once to clear stale scrollOffset",
            title.step(20_000_000L, fitModel, state, viewWidth, t),
        )
        assertEquals(0f, state.scrollOffset, 0f)
        t += 20_000_000L
        assertFalse(title.step(20_000_000L, fitModel, state, viewWidth, t))
    }

    @Test
    fun `deferred cross-slot metadata landing rebinds and restarts shared sync group`() {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("marquee_sync_test", Context.MODE_PRIVATE)
        prefs.edit().clear()
            .putInt(RootConstants.KEY_HOOK_LYRIC_MODE, RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE)
            .putInt(RootConstants.KEY_HOOK_ISLAND_CONTENT_LEFT, 1)
            .putInt(RootConstants.KEY_HOOK_ISLAND_CONTENT_RIGHT, 2)
            .putBoolean(RootConstants.KEY_HOOK_MARQUEE_METADATA_MODE, true)
            .putInt(RootConstants.KEY_HOOK_MARQUEE_METADATA_SPEED, 40)
            .putInt(RootConstants.KEY_HOOK_MARQUEE_METADATA_DELAY, 400)
            .putInt(RootConstants.KEY_HOOK_MARQUEE_METADATA_LOOP_DELAY, 800)
            .putBoolean(RootConstants.KEY_HOOK_MARQUEE_METADATA_INFINITE, false)
            .commit()
        val config = IslandSlotRuntimeConfig.from(prefs)
        assertTrue(IslandMetadataMarqueeSync.shouldSyncCrossSlot(config, interludeMinimalActive = false))

        val root = FrameLayout(context)
        val left = RichLyricLineView(context).apply { tag = IslandProbeUtils.LEFT_TEST_VIEW_TAG }
        val right = RichLyricLineView(context).apply { tag = IslandProbeUtils.RIGHT_TEST_VIEW_TAG }
        root.addView(left)
        root.addView(right)

        val rightMeta = RichLyricLine(
            metadata = lyricMetadataOf(METADATA_STATIC_CONTENT to "true"),
            text = "Unchanged Artist Name",
            words = emptyList(),
        )
        right.line = rightMeta
        right.setMetadataMarqueeConfig(40f, 400, 800, 1, true)
        right.main.setScrollStartedForTest(true)

        try {
            // Before deferred animation lands on left, left has no metadata line yet
            assertFalse(IslandMetadataMarqueeSync.syncCrossSlotMetadataMarquee(root, config, restart = true))

            // Simulate deferred animatedUpdate landing on left
            left.line = RichLyricLine(
                metadata = lyricMetadataOf(METADATA_STATIC_CONTENT to "true"),
                text = "Very Long Newly Landed Song Title",
                words = emptyList(),
            )
            left.setMetadataMarqueeConfig(40f, 400, 800, 1, true)

            assertTrue(IslandMetadataMarqueeSync.onDeferredSlotContentApplied(left, config))
            val shared = left.main.scrollRendererSyncGroupForTest()
            assertNotNull(shared)
            assertSame(shared, right.main.scrollRendererSyncGroupForTest())
            assertEquals(MarqueeSyncGroup.Phase.INITIAL_DELAY, shared?.phase)
            // Unchanged right slot must have its scrollStarted latch cleared so repeatCount=1 can restart
            assertFalse(right.main.getScrollStartedForTest())
        } finally {
            IslandMetadataMarqueeSync.clearAll()
        }
    }

    @Test
    fun `advance fast path ignores unregistered and non-overflowing members without mutating clock`() {
        val group = MarqueeSyncGroup()
        group.configure(baseSpeedPxPerMs = 0.1f, initialDelayMs = 0, loopDelayMs = 0, repeatCount = -1, stopAtEnd = false)
        group.restart()

        val overflowing = object : MarqueeSyncMember {
            override fun currentTravelPx(isFinalStopPass: Boolean): Float = 100f
            override val isSyncOverflowing: Boolean = true
            override val syncBaseSpeedPxPerMs: Float = 0.1f
            override val syncInitialDelayMs: Int = 0
            override val syncLoopDelayMs: Int = 0
            override val syncRepeatCount: Int = -1
            override val syncStopAtEnd: Boolean = false
        }
        val nonOverflowing = object : MarqueeSyncMember {
            override fun currentTravelPx(isFinalStopPass: Boolean): Float = 0f
            override val isSyncOverflowing: Boolean = false
            override val syncBaseSpeedPxPerMs: Float = 0.1f
            override val syncInitialDelayMs: Int = 0
            override val syncLoopDelayMs: Int = 0
            override val syncRepeatCount: Int = -1
            override val syncStopAtEnd: Boolean = false
        }
        val unregistered = object : MarqueeSyncMember {
            override fun currentTravelPx(isFinalStopPass: Boolean): Float = 100f
            override val isSyncOverflowing: Boolean = true
            override val syncBaseSpeedPxPerMs: Float = 0.1f
            override val syncInitialDelayMs: Int = 0
            override val syncLoopDelayMs: Int = 0
            override val syncRepeatCount: Int = -1
            override val syncStopAtEnd: Boolean = false
        }

        group.register(overflowing)
        group.register(nonOverflowing)

        val s1 = group.advance(nonOverflowing, deltaNanos = 50_000_000L, frameTimeNanos = 1_000L)
        assertEquals(0f, s1.progress, 0f)
        val s2 = group.advance(unregistered, deltaNanos = 50_000_000L, frameTimeNanos = 1_000L)
        assertEquals(0f, s2.progress, 0f)
        val s3 = group.advance(overflowing, deltaNanos = 50_000_000L, frameTimeNanos = 1_000L)
        assertEquals(0.05f, s3.progress, 1e-5f)
        // 同帧重复调用直接去重，不二次推进
        val s4 = group.advance(overflowing, deltaNanos = 50_000_000L, frameTimeNanos = 1_000L)
        assertEquals(0.05f, s4.progress, 1e-5f)
    }
}

private fun LyricLineView.scrollRendererSyncGroupForTest(): MarqueeSyncGroup? {
    val field = LyricLineView::class.java.getDeclaredField("scrollRenderer").apply { isAccessible = true }
    val renderer = field.get(this) as ScrollTextRenderer
    return renderer.syncGroup
}

private fun LyricLineView.setScrollStartedForTest(value: Boolean) {
    val field = LyricLineView::class.java.getDeclaredField("scrollStarted").apply { isAccessible = true }
    field.setBoolean(this, value)
}

private fun LyricLineView.getScrollStartedForTest(): Boolean {
    val field = LyricLineView::class.java.getDeclaredField("scrollStarted").apply { isAccessible = true }
    return field.getBoolean(this)
}
