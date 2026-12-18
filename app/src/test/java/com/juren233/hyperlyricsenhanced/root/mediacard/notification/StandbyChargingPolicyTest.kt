/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.os.BatteryManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class StandbyChargingPolicyTest {

    @Test
    fun `buildPayload resolves wired wireless and full labels for Chinese and English locales`() {
        val zhWired = StandbyChargingPolicy.buildPayload(
            levelPercent = 64,
            status = BatteryManager.BATTERY_STATUS_CHARGING,
            plugged = BatteryManager.BATTERY_PLUGGED_AC,
            wireState = 0,
            locale = Locale.SIMPLIFIED_CHINESE,
        )
        assertEquals(64, zhWired.levelPercent)
        assertEquals("已充电 64%", zhWired.statusText)
        assertEquals("64%", zhWired.percentText)
        assertEquals("已充电", zhWired.labelText)
        assertFalse(zhWired.isWireless)
        assertFalse(zhWired.isFull)

        val zhWireless = StandbyChargingPolicy.buildPayload(
            levelPercent = 72,
            status = BatteryManager.BATTERY_STATUS_CHARGING,
            plugged = BatteryManager.BATTERY_PLUGGED_WIRELESS,
            wireState = StandbyChargingPolicy.MIUI_WIRE_STATE_WIRELESS,
            locale = Locale.SIMPLIFIED_CHINESE,
        )
        assertEquals("已充电 72%", zhWireless.statusText)
        assertTrue(zhWireless.isWireless)
        assertFalse(zhWireless.isFull)

        val zhFull = StandbyChargingPolicy.buildPayload(
            levelPercent = 100,
            status = BatteryManager.BATTERY_STATUS_FULL,
            plugged = BatteryManager.BATTERY_PLUGGED_USB,
            wireState = 0,
            locale = Locale.SIMPLIFIED_CHINESE,
        )
        assertEquals("已充满 100%", zhFull.statusText)
        assertEquals("100%", zhFull.percentText)
        assertEquals("已充满", zhFull.labelText)
        assertTrue(zhFull.isFull)

        val enWireless = StandbyChargingPolicy.buildPayload(
            levelPercent = 85,
            status = BatteryManager.BATTERY_STATUS_CHARGING,
            plugged = 0,
            wireState = StandbyChargingPolicy.MIUI_WIRE_STATE_WIRELESS,
            locale = Locale.US,
        )
        assertEquals("85% Charged", enWireless.statusText)
        assertEquals("85%", enWireless.percentText)
        assertEquals("Charged", enWireless.labelText)
        assertTrue(enWireless.isWireless)

        val enFullByStatus = StandbyChargingPolicy.buildPayload(
            levelPercent = 99,
            status = BatteryManager.BATTERY_STATUS_FULL,
            plugged = BatteryManager.BATTERY_PLUGGED_AC,
            wireState = 0,
            locale = Locale.US,
        )
        assertEquals("100% Charged", enFullByStatus.statusText)
        assertTrue(enFullByStatus.isFull)

        val enWired = StandbyChargingPolicy.buildPayload(
            levelPercent = 120,
            status = BatteryManager.BATTERY_STATUS_CHARGING,
            plugged = BatteryManager.BATTERY_PLUGGED_AC,
            wireState = 0,
            locale = Locale.US,
        )
        assertEquals(100, enWired.levelPercent)
        assertEquals("100% Charged", enWired.statusText)
    }

    @Test
    fun `trigger tracker skips sticky broadcast triggers on plug and mode switch dedupes controller updates and cancels on unplug`() {
        val tracker = StandbyChargingTriggerTracker(dedupeWindowMs = 1_500L)

        // 1. 首次粘性广播（已处于有线充电中）静默建基线，不触发弹窗。
        assertEquals(
            StandbyChargingTriggerAction.NONE,
            tracker.onBatteryStateChanged(
                levelPercent = 50,
                status = BatteryManager.BATTERY_STATUS_CHARGING,
                plugged = BatteryManager.BATTERY_PLUGGED_AC,
                wireState = 0,
                fromControllerHook = false,
                overlayCurrentlyShowing = false,
                nowUptimeMs = 100L,
            ),
        )

        // 2. 拔电 -> 未展示时不取消、仅重置状态。
        assertEquals(
            StandbyChargingTriggerAction.NONE,
            tracker.onBatteryStateChanged(
                levelPercent = 50,
                status = BatteryManager.BATTERY_STATUS_DISCHARGING,
                plugged = 0,
                wireState = 0,
                fromControllerHook = false,
                overlayCurrentlyShowing = false,
                nowUptimeMs = 500L,
            ),
        )

        // 3. 未插电 -> 广播首次接电（fromControllerHook = false）：必须边沿触发，不得被粘性保护误吃。
        assertEquals(
            StandbyChargingTriggerAction.TRIGGER,
            tracker.onBatteryStateChanged(
                levelPercent = 51,
                status = BatteryManager.BATTERY_STATUS_CHARGING,
                plugged = BatteryManager.BATTERY_PLUGGED_AC,
                wireState = 0,
                fromControllerHook = false,
                overlayCurrentlyShowing = false,
                nowUptimeMs = 1_000L,
            ),
        )

        // 4. 50ms 后来自广播的同次插电通知（弹窗已显示）：走 UPDATE 而非重播动画。
        assertEquals(
            StandbyChargingTriggerAction.UPDATE,
            tracker.onBatteryStateChanged(
                levelPercent = 51,
                status = BatteryManager.BATTERY_STATUS_CHARGING,
                plugged = BatteryManager.BATTERY_PLUGGED_AC,
                wireState = 0,
                fromControllerHook = false,
                overlayCurrentlyShowing = true,
                nowUptimeMs = 1_050L,
            ),
        )

        // 5. 防抖窗口内外重复控制器回调（展示中且未切换模式）：均只返回 UPDATE，绝不重置重播。
        assertEquals(
            StandbyChargingTriggerAction.UPDATE,
            tracker.onBatteryStateChanged(
                levelPercent = 52,
                status = BatteryManager.BATTERY_STATUS_CHARGING,
                plugged = BatteryManager.BATTERY_PLUGGED_AC,
                wireState = 0,
                fromControllerHook = true,
                overlayCurrentlyShowing = true,
                nowUptimeMs = 1_500L,
            ),
        )
        assertEquals(
            StandbyChargingTriggerAction.UPDATE,
            tracker.onBatteryStateChanged(
                levelPercent = 52,
                status = BatteryManager.BATTERY_STATUS_CHARGING,
                plugged = BatteryManager.BATTERY_PLUGGED_AC,
                wireState = 0,
                fromControllerHook = true,
                overlayCurrentlyShowing = true,
                nowUptimeMs = 3_200L,
            ),
        )

        // 5b. 不可见（canPresent = false）时未展示态不得吞掉 TRIGGER 边沿，但需记录粘性基线。
        val hiddenTracker = StandbyChargingTriggerTracker(dedupeWindowMs = 1_500L)
        assertEquals(
            StandbyChargingTriggerAction.NONE,
            hiddenTracker.onBatteryStateChanged(
                levelPercent = 60,
                status = BatteryManager.BATTERY_STATUS_DISCHARGING,
                plugged = 0,
                wireState = 0,
                fromControllerHook = false,
                overlayCurrentlyShowing = false,
                nowUptimeMs = 100L,
                canPresent = false,
            ),
        )
        assertEquals(
            StandbyChargingTriggerAction.NONE,
            hiddenTracker.onBatteryStateChanged(
                levelPercent = 60,
                status = BatteryManager.BATTERY_STATUS_CHARGING,
                plugged = BatteryManager.BATTERY_PLUGGED_AC,
                wireState = 0,
                fromControllerHook = true,
                overlayCurrentlyShowing = false,
                nowUptimeMs = 200L,
                canPresent = false,
            ),
        )
        assertEquals(
            StandbyChargingTriggerAction.TRIGGER,
            hiddenTracker.onBatteryStateChanged(
                levelPercent = 60,
                status = BatteryManager.BATTERY_STATUS_CHARGING,
                plugged = BatteryManager.BATTERY_PLUGGED_AC,
                wireState = 0,
                fromControllerHook = true,
                overlayCurrentlyShowing = false,
                nowUptimeMs = 250L,
                canPresent = true,
            ),
        )

        // 6. 有线切换无线（wireState=10）：不受 1500ms 去重屏蔽，立即重新触发。
        assertEquals(
            StandbyChargingTriggerAction.TRIGGER,
            tracker.onBatteryStateChanged(
                levelPercent = 52,
                status = BatteryManager.BATTERY_STATUS_CHARGING,
                plugged = BatteryManager.BATTERY_PLUGGED_WIRELESS,
                wireState = StandbyChargingPolicy.MIUI_WIRE_STATE_WIRELESS,
                fromControllerHook = false,
                overlayCurrentlyShowing = true,
                nowUptimeMs = 1_700L,
            ),
        )

        // 7. 无线断连（wireState = -1）且弹窗显示中：返回 CANCEL。
        assertEquals(
            StandbyChargingTriggerAction.CANCEL,
            tracker.onBatteryStateChanged(
                levelPercent = 52,
                status = BatteryManager.BATTERY_STATUS_CHARGING,
                plugged = BatteryManager.BATTERY_PLUGGED_WIRELESS,
                wireState = StandbyChargingPolicy.MIUI_WIRE_STATE_DISCONNECTED,
                fromControllerHook = false,
                overlayCurrentlyShowing = true,
                nowUptimeMs = 2_000L,
            ),
        )
    }

    @Test
    fun `evaluateFrame sweeps ring blur scrim and underlay across enter hold exit and preserves handoff continuity`() {
        val timeline = StandbyChargingTimeline()
        assertEquals(1_700L, timeline.enterDurationMs)
        assertEquals(1_640L, timeline.holdDurationMs)
        assertEquals(560L, timeline.exitDurationMs)
        assertEquals(3_900L, timeline.totalDurationMs)

        // 统一进度来源：status=FULL 且电量 99 时，percentText 为 100% 且进度目标同步为 1.0f。
        assertEquals(1.0f, StandbyChargingPolicy.resolveTargetProgress(levelPercent = 99, isFull = true), 0.0001f)
        assertEquals(0.80f, StandbyChargingPolicy.resolveTargetProgress(levelPercent = 80, isFull = false), 0.0001f)

        val enterStart = StandbyChargingPolicy.evaluateFrame(
            elapsedMs = 0f,
            levelPercent = 80,
            timeline = timeline,
            density = 3f,
        )
        assertTrue(enterStart.active)
        assertEquals(StandbyChargingPhase.ENTER, enterStart.phase)
        assertEquals(0.45f, enterStart.ringScale, 0.001f)
        assertEquals(0f, enterStart.ringAlpha, 0.001f)
        assertEquals(0f, enterStart.boltAlpha, 0.001f)
        assertEquals(0f, enterStart.displayedProgress, 0.001f)
        assertEquals(1f, enterStart.underlayScale, 0.001f)

        // 传入非零左侧状态栏/挖孔 cutoutInsets 时，仍必须按完整物理画布（含状态栏）绝对居中，绝不向右偏；
        // 淡白色圆形遮罩大于圆环外径，且百分比文字以白圆底边向下留白 18dp 物理居中。
        val layoutWithCutout = StandbyChargingPolicy.resolveLayout(
            canvasWidthPx = 2670,
            canvasHeightPx = 1200,
            density = 3f,
            cutoutInsets = StandbyLandscapeCutoutInsets(left = 140, top = 0, right = 0, bottom = 0),
        )
        assertEquals(1200f * StandbyChargingPolicy.RING_DIAMETER_HEIGHT_FRACTION, layoutWithCutout.ringDiameterPx, 0.1f)
        assertEquals(
            layoutWithCutout.ringDiameterPx * StandbyChargingPolicy.RING_BACKDROP_DIAMETER_FRACTION,
            layoutWithCutout.backdropDiameterPx,
            0.1f,
        )
        assertTrue(layoutWithCutout.backdropDiameterPx > layoutWithCutout.ringDiameterPx)
        assertEquals(layoutWithCutout.ringDiameterPx * StandbyChargingPolicy.RING_STROKE_DIAMETER_FRACTION, layoutWithCutout.ringStrokePx, 0.1f)
        assertEquals(1335f, layoutWithCutout.ringCenterX, 0.5f)
        assertTrue(layoutWithCutout.textTopY > layoutWithCutout.ringCenterY + layoutWithCutout.backdropDiameterPx * 0.5f)

        val fixedTextLayout = StandbyChargingPolicy.resolveLayout(
            canvasWidthPx = 2670,
            canvasHeightPx = 1200,
            density = 3f,
            cutoutInsets = StandbyLandscapeCutoutInsets(left = 140, top = 80, right = 0, bottom = 0),
            estimatedTextHeightPx = 120f,
        )
        val expectedGapPx = StandbyChargingPolicy.STATUS_TOP_GAP_DP * 3f *
            (1200f / (StandbyAodPolicy.REFERENCE_LANDSCAPE_HEIGHT_DP * 3f)).coerceIn(0.72f, 1.35f)
        val expectedBlockHeight = fixedTextLayout.backdropDiameterPx + expectedGapPx + 120f
        val expectedBlockTop = (1200f - expectedBlockHeight) * 0.5f
        assertEquals(1335f, fixedTextLayout.ringCenterX, 0.1f)
        assertEquals(expectedBlockTop + fixedTextLayout.backdropDiameterPx * 0.5f, fixedTextLayout.ringCenterY, 0.1f)
        assertEquals(expectedBlockTop + fixedTextLayout.backdropDiameterPx + expectedGapPx, fixedTextLayout.textTopY, 0.1f)

        // 40ms~140ms：圆环随快速透明显形继续放大，闪电尚在延迟窗口内保持不可见（稍后跟进）
        val earlyFrame = StandbyChargingPolicy.evaluateFrame(
            elapsedMs = 40f,
            levelPercent = 80,
            timeline = timeline,
            density = 3f,
        )
        assertTrue("40ms 透明度需 >= 0.50 以看清放大", earlyFrame.ringAlpha >= 0.50f)
        assertTrue(earlyFrame.ringScale in 0.48f..0.60f)
        assertEquals(0f, earlyFrame.boltAlpha, 0.001f)
        assertEquals(0f, earlyFrame.displayedProgress, 0.001f)

        val beforeBolt = StandbyChargingPolicy.evaluateFrame(
            elapsedMs = 140f,
            levelPercent = 80,
            timeline = timeline,
            density = 3f,
        )
        assertEquals(0f, beforeBolt.boltAlpha, 0.001f)
        assertTrue(beforeBolt.ringAlpha > 0.95f)

        // 320ms 轻回弹峰值（约 1.04），400ms 仍在扫弧起点前、圆环已基本展开
        val reboundPeak = StandbyChargingPolicy.evaluateFrame(
            elapsedMs = 320f,
            levelPercent = 80,
            timeline = timeline,
            density = 3f,
        )
        assertTrue("320ms 应有轻微弹簧回弹 (>1.01)", reboundPeak.ringScale > 1.01f && reboundPeak.ringScale <= 1.06f)
        assertTrue("闪电在 320ms 已跟进显形", reboundPeak.boltAlpha > 0.5f)
        assertEquals(0f, reboundPeak.displayedProgress, 0.001f)

        val beforeSweep = StandbyChargingPolicy.evaluateFrame(
            elapsedMs = 400f,
            levelPercent = 80,
            timeline = timeline,
            density = 3f,
        )
        assertEquals(1f, beforeSweep.ringAlpha, 0.001f)
        assertTrue(beforeSweep.ringScale >= 1f)
        assertEquals(0f, beforeSweep.displayedProgress, 0.001f)
        assertEquals(0f, beforeSweep.glowAlpha, 0.001f)
        assertEquals(0f, beforeSweep.splashAlpha, 0.001f)
        assertEquals(0f, beforeSweep.boltFlashFraction, 0.001f)

        // 520ms 圆环与淡白底精确收束至 1.00
        val ringSettled = StandbyChargingPolicy.evaluateFrame(
            elapsedMs = 520f,
            levelPercent = 80,
            timeline = timeline,
            density = 3f,
        )
        assertEquals(1f, ringSettled.ringScale, 0.001f)

        // 1300ms 充盈中点（400 + 650 = 1050ms）：smootherStep(0.5) = 0.5 -> 精准走到目标 80% 的一半（40%）
        val sweepMid = StandbyChargingPolicy.evaluateFrame(
            elapsedMs = 1_050f,
            levelPercent = 80,
            timeline = timeline,
            density = 3f,
        )
        assertEquals(StandbyChargingPhase.ENTER, sweepMid.phase)
        assertEquals(0.40f, sweepMid.displayedProgress, 0.01f)

        // ENTER -> HOLD 边界前后帧（1699ms vs 1700ms）无回退/突跳
        val enterEndBefore = StandbyChargingPolicy.evaluateFrame(
            elapsedMs = 1_699f,
            levelPercent = 80,
            timeline = timeline,
            density = 3f,
        )
        val holdBoundary = StandbyChargingPolicy.evaluateFrame(
            elapsedMs = 1_700f,
            levelPercent = 80,
            timeline = timeline,
            density = 3f,
        )
        assertEquals(StandbyChargingPhase.HOLD, holdBoundary.phase)
        assertTrue(holdBoundary.displayedProgress >= enterEndBefore.displayedProgress)
        assertEquals(0.80f, holdBoundary.displayedProgress, 0.001f)

        val holdMid = StandbyChargingPolicy.evaluateFrame(
            elapsedMs = timeline.enterDurationMs + 200f,
            levelPercent = 80,
            timeline = timeline,
            density = 3f,
        )
        assertEquals(StandbyChargingPhase.HOLD, holdMid.phase)
        assertEquals(0.80f, holdMid.displayedProgress, 0.001f)
        assertEquals(StandbyChargingPolicy.MAX_BLUR_RADIUS_DP, holdMid.blurRadiusDp, 0.01f)
        assertEquals(StandbyChargingPolicy.MAX_SCRIM_ALPHA, holdMid.scrimAlpha, 0.001f)
        assertEquals(StandbyChargingPolicy.UNDERLAY_MIN_SCALE, holdMid.underlayScale, 0.001f)
        assertEquals(1f, holdMid.ringAlpha, 0.001f)
        assertEquals(1f, holdMid.textAlpha, 0.001f)
        assertEquals(0f, holdMid.boltFlashFraction, 0.001f)
        assertEquals(0f, holdMid.glowAlpha, 0.001f)

        // HOLD -> EXIT 边界（3340ms）进度与前景连续无突跳
        val holdEnd = StandbyChargingPolicy.evaluateFrame(
            elapsedMs = 3_339f,
            levelPercent = 80,
            timeline = timeline,
            density = 3f,
        )
        val exitStart = StandbyChargingPolicy.evaluateFrame(
            elapsedMs = 3_340f,
            levelPercent = 80,
            timeline = timeline,
            density = 3f,
        )
        assertEquals(StandbyChargingPhase.EXIT, exitStart.phase)
        assertEquals(holdEnd.displayedProgress, exitStart.displayedProgress, 0.001f)

        val exitMid = StandbyChargingPolicy.evaluateFrame(
            elapsedMs = (timeline.enterDurationMs + timeline.holdDurationMs + timeline.exitDurationMs * 0.7f),
            levelPercent = 80,
            timeline = timeline,
            density = 3f,
        )
        assertEquals(StandbyChargingPhase.EXIT, exitMid.phase)
        assertTrue(exitMid.ringAlpha < 0.2f)
        assertTrue("退场前景收起后背景仍平滑过渡不陡断", exitMid.scrimAlpha > 0f && exitMid.scrimAlpha < StandbyChargingPolicy.MAX_SCRIM_ALPHA)

        val finished = StandbyChargingPolicy.evaluateFrame(
            elapsedMs = timeline.totalDurationMs.toFloat(),
            levelPercent = 80,
            timeline = timeline,
            density = 3f,
        )
        assertFalse(finished.active)
        assertEquals(StandbyChargingPhase.IDLE, finished.phase)

        // 从通知态移交时保持初始压暗与模糊不归零跳变
        val handoffStart = StandbyChargingPolicy.evaluateFrame(
            elapsedMs = 0f,
            levelPercent = 80,
            timeline = timeline,
            density = 3f,
            initialBlurFraction = 1f,
            initialScrimAlpha = 0.58f,
            initialUnderlayScale = 0.935f,
        )
        assertEquals(1f, handoffStart.blurFraction, 0.001f)
        assertEquals(0.58f, handoffStart.scrimAlpha, 0.001f)
        assertEquals(0.935f, handoffStart.underlayScale, 0.001f)
    }

    @Test
    fun `portrait charging layout uses short side scale and remains centered without exceeding width`() {
        val portraitLayout = StandbyChargingPolicy.resolveLayout(
            canvasWidthPx = 1080,
            canvasHeightPx = 2400,
            density = 3f,
        )
        assertEquals(540f, portraitLayout.ringCenterX, 0.01f)
        assertTrue(portraitLayout.ringCenterY in 950f..1250f)
        assertTrue(portraitLayout.backdropDiameterPx < 1080f)
        assertTrue(portraitLayout.ringDiameterPx in 300f..550f)
    }
}
