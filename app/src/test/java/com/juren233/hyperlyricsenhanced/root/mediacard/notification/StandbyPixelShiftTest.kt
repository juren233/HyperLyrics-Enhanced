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
    fun minuteShiftsAlwaysMoveWithoutAccumulatingDrift() {
        assertEquals(60_000L, StandbyPixelShift.INTERVAL_MS)
        val random = Random(850)
        var current = StandbyPixelShift.ZERO
        repeat(10_000) {
            val next = current.next(random)
            assertNotEquals(current, next)
            assertNotEquals(StandbyPixelShift.ZERO, next)
            assertTrue(next.x in -3..3 && next.y in -3..3)
            current = next
        }
    }
}
