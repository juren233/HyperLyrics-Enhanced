/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import com.juren233.hyperlyricsenhanced.common.RootConstants
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StandbyPixelShiftTest {
    @Test
    fun defaultsPreserveMotionAndKeepPixelShiftOff() {
        assertTrue(RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_WORD_SYNC_EFFECT)
        assertTrue(RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_INTERLUDE_DOTS)
        assertTrue(RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_LYRIC_SCROLL)
        assertFalse(RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_BURN_IN_PROTECTION)
    }

    @Test
    fun shiftsAlignToWallClockMinutesEvenAfterALateCallback() {
        assertEquals(15_000L, StandbyPixelShift.delayUntilNextMinute(45_000L))
        assertEquals(1L, StandbyPixelShift.delayUntilNextMinute(59_999L))
        assertEquals(60_000L, StandbyPixelShift.delayUntilNextMinute(60_000L))
        assertEquals(59_970L, StandbyPixelShift.delayUntilNextMinute(60_030L))
        assertEquals(1L, StandbyPixelShift.minuteAt(60_030L))
    }

    @Test
    fun minuteShiftsAlwaysMoveWithoutAccumulatingDrift() {
        val random = Random(850)
        var current = StandbyPixelShift.ZERO
        repeat(10_000) {
            val next = current.next(random)
            assertNotEquals(current, next)
            assertNotEquals(StandbyPixelShift.ZERO, next)
            assertTrue(
                next.x in -StandbyPixelShift.MAX_OFFSET_DP..StandbyPixelShift.MAX_OFFSET_DP &&
                    next.y in -StandbyPixelShift.MAX_OFFSET_DP..StandbyPixelShift.MAX_OFFSET_DP,
            )
            current = next
        }
    }

    @Test
    fun dpOffsetsConvertByDisplayDensity() {
        val shift = StandbyPixelShift(x = 2, y = -1)
        assertEquals(6.5f, shift.xPx(3.25f), 0.001f)
        assertEquals(-3.25f, shift.yPx(3.25f), 0.001f)
        assertEquals(2f, shift.xPx(1f), 0.001f)
        assertEquals(-1f, shift.yPx(1f), 0.001f)
    }
}
