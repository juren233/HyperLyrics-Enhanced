/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.mediacard.background

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MediaFlowTimelineSpeedTest {

    @Before
    fun setUp() {
        SharedAmbientFlowClock.resetForTest()
    }

    private fun measureAndAssertConstant1x(
        label: String,
        timeline: MediaFlowTimeline,
        startSeconds: Float,
        segmentsMs: List<Long> = listOf(16L, 50L, 100L, 250L, 500L, 1000L, 2000L),
    ) {
        val first = timeline.currentTimeSeconds()
        val firstJump = first - startSeconds
        val report = StringBuilder("$label start=${"%.4f".format(startSeconds)} first=${"%.4f".format(first)} (jump=${"%.4f".format(firstJump)}s)")
        var prev = first
        var maxRatio = 1f
        for (dtMs in segmentsMs) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(dtMs))
            val cur = timeline.currentTimeSeconds()
            val actualDelta = cur - prev
            val expectedDelta = dtMs / 1000f
            val ratio = actualDelta / expectedDelta
            if (ratio > maxRatio) maxRatio = ratio
            report.append(" | +${dtMs}ms->Δ=${"%.4f".format(actualDelta)}s(${"%.3f".format(ratio)}x)")
            prev = cur
        }
        println(report.toString())
        assertEquals("$label 恢复瞬间不得跳帧", 0f, firstJump, 0.005f)
        assertTrue(
            "$label 实际推进速度必须恒为 1x (maxRatio=${"%.3f".format(maxRatio)}x, $report)",
            abs(maxRatio - 1f) <= 0.01f,
        )
        assertEquals(
            "$label 总增量必须等于 1x (实际=$report)",
            segmentsMs.sum() / 1000f,
            prev - first,
            0.01f,
        )
    }

    @Test
    fun `freeze resume keeps strictly 1x speed for 0_2s 4s and 30s without catchup`() {
        for (freezeMs in listOf(200L, 4_000L, 30_000L)) {
            val timeline = MediaFlowTimeline.sharedPhase()
            val sibling = MediaFlowTimeline.sharedPhase()
            timeline.setPlaying(true)
            sibling.setPlaying(true)
            ShadowSystemClock.advanceBy(Duration.ofMillis(500L))

            val siblingBeforeFreeze = sibling.currentTimeSeconds()
            timeline.setFrozen(true)
            val frozenAt = timeline.currentTimeSeconds()
            ShadowSystemClock.advanceBy(Duration.ofMillis(freezeMs))

            // 冻结期间自身不动，未冻结兄弟视图保持 1x 推进。
            assertEquals(frozenAt, timeline.currentTimeSeconds(), 0.001f)
            assertEquals(freezeMs / 1000f, sibling.currentTimeSeconds() - siblingBeforeFreeze, 0.01f)

            timeline.setFrozen(false)
            measureAndAssertConstant1x("freeze_${freezeMs}ms", timeline, frozenAt)
        }
    }

    @Test
    fun `long pause resume keeps strictly 1x speed and first play aligns to shared clock`() {
        val reference = MediaFlowTimeline.sharedPhase()
        reference.setPlaying(true)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(12L))

        // 首次播放无历史快照时对齐共享时钟。
        val fresh = MediaFlowTimeline.sharedPhase()
        fresh.setPlaying(true)
        assertEquals(reference.currentTimeSeconds(), fresh.currentTimeSeconds(), 0.005f)

        ShadowSystemClock.advanceBy(Duration.ofSeconds(2L))
        fresh.setPlaying(false)
        val pausedAt = fresh.currentTimeSeconds()
        ShadowSystemClock.advanceBy(Duration.ofSeconds(30L))
        assertEquals(pausedAt, fresh.currentTimeSeconds(), 0.001f)

        fresh.setPlaying(true)
        measureAndAssertConstant1x("pause_30s", fresh, pausedAt)
    }

    @Test
    fun `repeated scroll notification rotation and nested freezes keep strictly 1x speed and isolate sibling`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val mainTimeline = MediaFlowTimeline.sharedPhase()
        val siblingTimeline = MediaFlowTimeline.sharedPhase()
        val mainView = MediaFlowBackgroundView(activity, mainTimeline, appleMusicStyle = true)
        val siblingView = MediaFlowBackgroundView(activity, siblingTimeline, appleMusicStyle = true)
        val bmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.MAGENTA) }
        val artwork = requireNotNull(MediaFlowArtwork.prepare(bmp))
        try {
            mainView.update(artwork, MediaFlowTone.DARK, playing = true)
            siblingView.update(artwork, MediaFlowTone.DARK, playing = true)
            ShadowSystemClock.advanceBy(Duration.ofSeconds(1L))

            // 反复滚动冻结
            repeat(3) { idx ->
                val siblingStart = siblingTimeline.currentTimeSeconds()
                mainView.setScrollFrozen(true)
                val frozenAt = mainTimeline.currentTimeSeconds()
                ShadowSystemClock.advanceBy(Duration.ofMillis(1_500L))
                assertEquals(frozenAt, mainTimeline.currentTimeSeconds(), 0.001f)
                assertEquals(1.5f, siblingTimeline.currentTimeSeconds() - siblingStart, 0.01f)
                mainView.setScrollFrozen(false)
                measureAndAssertConstant1x("scroll_repeat_$idx", mainTimeline, frozenAt, listOf(16L, 100L, 400L))
            }

            // 通知冻结 5s
            mainView.setNotificationFrozen(true)
            val notifFrozenAt = mainTimeline.currentTimeSeconds()
            ShadowSystemClock.advanceBy(Duration.ofSeconds(5L))
            assertEquals(notifFrozenAt, mainTimeline.currentTimeSeconds(), 0.001f)
            mainView.setNotificationFrozen(false)
            measureAndAssertConstant1x("notification_5s", mainTimeline, notifFrozenAt, listOf(16L, 100L, 500L))

            // 旋转冻结 2s
            mainView.setRotationFrozen(true)
            val rotFrozenAt = mainTimeline.currentTimeSeconds()
            ShadowSystemClock.advanceBy(Duration.ofSeconds(2L))
            assertEquals(rotFrozenAt, mainTimeline.currentTimeSeconds(), 0.001f)
            mainView.setRotationFrozen(false)
            measureAndAssertConstant1x("rotation_2s", mainTimeline, rotFrozenAt, listOf(16L, 100L, 500L))

            // 嵌套冻结：morph + scroll + notification + rotation
            mainView.setMorphFrozen(true)
            val nestedFrozenAt = mainTimeline.currentTimeSeconds()
            ShadowSystemClock.advanceBy(Duration.ofSeconds(2L))
            mainView.setScrollFrozen(true)
            mainView.setNotificationFrozen(true)
            mainView.setRotationFrozen(true)
            ShadowSystemClock.advanceBy(Duration.ofSeconds(4L))
            mainView.setMorphFrozen(false)
            assertTrue(mainView.isFrozenForTest)
            mainView.setScrollFrozen(false)
            assertTrue(mainView.isFrozenForTest)
            mainView.setNotificationFrozen(false)
            assertTrue(mainView.isFrozenForTest)
            assertEquals(nestedFrozenAt, mainTimeline.currentTimeSeconds(), 0.001f)
            mainView.setRotationFrozen(false)
            assertFalse(mainView.isFrozenForTest)
            measureAndAssertConstant1x("nested_6s", mainTimeline, nestedFrozenAt, listOf(16L, 50L, 200L, 1000L))
        } finally {
            mainView.release()
            siblingView.release()
            bmp.recycle()
        }
    }

    @Test
    fun `explicit handoff aligns target frame immediately and advances strictly at 1x`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val sourceTimeline = MediaFlowTimeline.sharedPhase()
        val targetTimeline = MediaFlowTimeline.sharedPhase()
        val source = MediaFlowBackgroundView(activity, sourceTimeline, appleMusicStyle = true)
        val target = MediaFlowBackgroundView(activity, targetTimeline, appleMusicStyle = true)
        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(40, 120, 220)) }
        val artwork = requireNotNull(MediaFlowArtwork.prepare(bmp))
        val surface = Bitmap.createBitmap(120, 200, Bitmap.Config.ARGB_8888)
        try {
            source.layout(0, 0, 120, 200)
            target.layout(0, 0, 120, 200)
            source.update(artwork, MediaFlowTone.LIGHT, playing = true)
            ShadowSystemClock.advanceBy(Duration.ofSeconds(3L))
            // 人为让 source 暂停滞后 10s，验证显式交接能精确对齐且解冻后以 1x 推进。
            source.update(artwork, MediaFlowTone.LIGHT, playing = false)
            val sourceFrozenSeconds = source.displayedSeconds
            ShadowSystemClock.advanceBy(Duration.ofSeconds(10L))
            assertTrue(abs(SharedAmbientFlowClock.currentSeconds() - sourceFrozenSeconds) > 5f)

            target.syncToHandoffFrame(sourceFrozenSeconds, MediaFlowTone.DARK, artwork)
            target.update(artwork, MediaFlowTone.DARK, playing = true)
            target.setMorphFrozen(true)
            target.draw(Canvas(surface))
            assertEquals(
                sourceFrozenSeconds,
                requireNotNull(target.appleRendererForTest).lastRenderedSecondsForTest,
                0.005f,
            )
            ShadowSystemClock.advanceBy(Duration.ofMillis(450L))
            target.setMorphFrozen(false)
            measureAndAssertConstant1x("handoff_10s_lag", targetTimeline, sourceFrozenSeconds, listOf(16L, 100L, 500L, 1500L))
        } finally {
            source.release()
            target.release()
            surface.recycle()
            bmp.recycle()
        }
    }
}
