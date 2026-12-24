/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import kotlin.random.Random

/** 始终相对布局原点按 dp 取值，避免长时间显示后偏移累积。 */
internal data class StandbyPixelShift(val x: Int = 0, val y: Int = 0) {
    fun xPx(density: Float): Float = x * density

    fun yPx(density: Float): Float = y * density

    fun next(random: Random = Random.Default): StandbyPixelShift {
        var target: StandbyPixelShift
        do {
            target = StandbyPixelShift(
                random.nextInt(-MAX_OFFSET_DP, MAX_OFFSET_DP + 1),
                random.nextInt(-MAX_OFFSET_DP, MAX_OFFSET_DP + 1),
            )
        } while (target == this || target == ZERO)
        return target
    }

    companion object {
        val ZERO = StandbyPixelShift()
        const val MAX_OFFSET_DP = 2
        const val DURATION_MS = 800L
        private const val INTERVAL_MS = 60_000L

        fun minuteAt(nowMillis: Long): Long = Math.floorDiv(nowMillis, INTERVAL_MS)

        fun delayUntilNextMinute(nowMillis: Long): Long =
            INTERVAL_MS - Math.floorMod(nowMillis, INTERVAL_MS)
    }
}
