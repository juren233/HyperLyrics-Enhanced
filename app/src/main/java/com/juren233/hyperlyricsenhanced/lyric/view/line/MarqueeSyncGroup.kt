/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.lyric.view.line

import android.content.res.Resources
import java.util.WeakHashMap

internal fun marqueeDpPerSecToPxPerMs(dpPerSec: Float): Float =
    (dpPerSec * Resources.getSystem().displayMetrics.density) / 1000f

internal data class MetadataMarqueeConfig(
    val speedDpPerSec: Float,
    val initialDelay: Int,
    val loopDelay: Int,
    val repeatCount: Int,
    val stopAtEnd: Boolean,
)

internal interface MarqueeSyncMember {
    /**
     * 当前轮次滚动行程（px）。未溢出或不可参与同步时返回 0f。
     */
    fun currentTravelPx(isFinalStopPass: Boolean): Float

    val isSyncOverflowing: Boolean
    val syncBaseSpeedPxPerMs: Float
    val syncInitialDelayMs: Int
    val syncLoopDelayMs: Int
    val syncRepeatCount: Int
    val syncStopAtEnd: Boolean
}

/**
 * 跑马灯主从等比锁相时钟：
 * - 以组内当前行程最长成员为基准（按用户设定线速度推进）；
 * - 较短成员按自身行程与最长行程之比同步降速，共享同一归一化进度 `progress in 0f..1f`；
 * - 同一 vsync 帧（`frameTimeNanos != 0L`）内多个成员只推进一次时钟；
 * - 单测无 Choreographer（`frameTimeNanos == 0L`）时仅首个活跃溢出成员推进时钟。
 */
internal class MarqueeSyncGroup {

    companion object {
        const val MAX_DELTA_NANOS = 100_000_000L

        fun resolveOffsetPx(groupProgress: Float, travelPx: Float): Float =
            if (travelPx <= 0f) 0f else (groupProgress * travelPx).coerceIn(0f, travelPx)
    }

    enum class Phase {
        IDLE,
        INITIAL_DELAY,
        SCROLLING,
        LOOP_DELAY,
        FINISHED,
    }

    data class Snapshot(
        val phase: Phase,
        val progress: Float,
        val currentRepeat: Int,
        val isFinalStopPass: Boolean,
        val didAdvanceScrolling: Boolean,
        val didResetToZero: Boolean,
        val didFinish: Boolean,
        val maxTravelPx: Float,
    )

    private val members = WeakHashMap<MarqueeSyncMember, Long>()
    private var nextRegistrationSeq = 0L
    private val activeOverflowingBuffer = ArrayList<MarqueeSyncMember>(4)
    private val activeSeqBuffer = ArrayList<Long>(4)

    var baseSpeedPxPerMs: Float = 0f
        private set
    var initialDelayMs: Int = 400
        private set
    var loopDelayMs: Int = 800
        private set
    var repeatCount: Int = -1
        private set
    var stopAtEnd: Boolean = false
        private set

    var phase: Phase = Phase.IDLE
        private set
    var progress: Float = 0f
        private set
    var currentRepeat: Int = 0
        private set

    private var delayRemainingNanos: Long = 0L
    private var lastDedupFrameNanos: Long = 0L
    private var lastDidAdvanceScrolling: Boolean = false
    private var lastDidResetToZero: Boolean = false
    private var lastDidFinish: Boolean = false
    private var lastMaxTravelPx: Float = 0f
    private var lastSnapshotIsFinalStopPass: Boolean = false

    val isPlaying: Boolean
        get() = phase == Phase.INITIAL_DELAY ||
            phase == Phase.SCROLLING ||
            phase == Phase.LOOP_DELAY

    val isFinished: Boolean
        get() = phase == Phase.FINISHED

    val isFinalStopPass: Boolean
        get() = computeIsFinalStopPass()

    fun register(member: MarqueeSyncMember) {
        if (!members.containsKey(member)) {
            members[member] = nextRegistrationSeq++
        }
    }

    fun unregister(member: MarqueeSyncMember) {
        members.remove(member)
    }

    fun configure(
        baseSpeedPxPerMs: Float,
        initialDelayMs: Int,
        loopDelayMs: Int,
        repeatCount: Int,
        stopAtEnd: Boolean,
    ) {
        this.baseSpeedPxPerMs = baseSpeedPxPerMs.coerceAtLeast(0f)
        this.initialDelayMs = initialDelayMs.coerceAtLeast(0)
        this.loopDelayMs = loopDelayMs.coerceAtLeast(0)
        this.repeatCount = repeatCount
        this.stopAtEnd = stopAtEnd
    }

    fun restart() {
        progress = 0f
        currentRepeat = 0
        lastDedupFrameNanos = 0L
        clearFrameFlags()
        lastSnapshotIsFinalStopPass = computeIsFinalStopPass()
        when {
            repeatCount == 0 -> {
                delayRemainingNanos = 0L
                phase = Phase.FINISHED
            }
            initialDelayMs <= 0 -> {
                delayRemainingNanos = 0L
                phase = Phase.SCROLLING
            }
            else -> {
                delayRemainingNanos = initialDelayMs * 1_000_000L
                phase = Phase.INITIAL_DELAY
            }
        }
    }

    fun ensureStarted() {
        if (phase == Phase.IDLE) {
            restart()
        }
    }

    fun reset() {
        phase = Phase.IDLE
        progress = 0f
        currentRepeat = 0
        delayRemainingNanos = 0L
        lastDedupFrameNanos = 0L
        lastMaxTravelPx = 0f
        lastSnapshotIsFinalStopPass = false
        clearFrameFlags()
    }

    fun advance(
        member: MarqueeSyncMember,
        deltaNanos: Long,
        frameTimeNanos: Long,
    ): Snapshot {
        val passIsFinalStop = computeIsFinalStopPass()
        if (!members.containsKey(member) ||
            !member.isSyncOverflowing ||
            member.currentTravelPx(passIsFinalStop) <= 0f
        ) {
            return currentSnapshot(passIsFinalStop)
        }

        if (frameTimeNanos != 0L) {
            if (frameTimeNanos == lastDedupFrameNanos) {
                return currentSnapshot(lastSnapshotIsFinalStopPass)
            }
            lastDedupFrameNanos = frameTimeNanos
        }

        var maxTravelPx = 0f
        val isLead: Boolean
        activeOverflowingBuffer.clear()
        activeSeqBuffer.clear()
        try {
            for ((candidate, seq) in members.entries) {
                if (!candidate.isSyncOverflowing) continue
                val travel = candidate.currentTravelPx(passIsFinalStop)
                if (travel <= 0f) continue
                if (travel > maxTravelPx) maxTravelPx = travel
                var insertAt = activeOverflowingBuffer.size
                while (insertAt > 0 && activeSeqBuffer[insertAt - 1] > seq) {
                    insertAt--
                }
                activeOverflowingBuffer.add(insertAt, candidate)
                activeSeqBuffer.add(insertAt, seq)
            }
            if (activeOverflowingBuffer.isEmpty()) {
                return currentSnapshot(passIsFinalStop)
            }
            isLead = activeOverflowingBuffer[0] === member
        } finally {
            activeOverflowingBuffer.clear()
            activeSeqBuffer.clear()
        }

        if (frameTimeNanos == 0L && !isLead) {
            return currentSnapshot(lastSnapshotIsFinalStopPass)
        }

        clearFrameFlags()
        lastSnapshotIsFinalStopPass = passIsFinalStop

        val clampedDeltaNanos = deltaNanos.coerceIn(0L, MAX_DELTA_NANOS)
        lastMaxTravelPx = maxTravelPx
        if (maxTravelPx <= 0f) {
            return currentSnapshot(passIsFinalStop)
        }

        when (phase) {
            Phase.IDLE, Phase.FINISHED -> Unit

            Phase.INITIAL_DELAY -> {
                delayRemainingNanos -= clampedDeltaNanos
                if (delayRemainingNanos <= 0L) {
                    delayRemainingNanos = 0L
                    phase = Phase.SCROLLING
                    progress = 0f
                }
            }

            Phase.LOOP_DELAY -> {
                delayRemainingNanos -= clampedDeltaNanos
                if (delayRemainingNanos <= 0L) {
                    delayRemainingNanos = 0L
                    phase = Phase.SCROLLING
                    progress = 0f
                }
            }

            Phase.SCROLLING -> {
                if (baseSpeedPxPerMs > 0f && clampedDeltaNanos > 0L) {
                    val deltaProgress =
                        (baseSpeedPxPerMs * (clampedDeltaNanos / 1_000_000f)) / maxTravelPx
                    progress += deltaProgress

                    if (passIsFinalStop) {
                        if (progress >= 1f) {
                            progress = 1f
                            phase = Phase.FINISHED
                            lastDidFinish = true
                        } else {
                            lastDidAdvanceScrolling = true
                        }
                    } else if (progress >= 1f) {
                        currentRepeat++
                        progress = 0f
                        lastDidResetToZero = true
                        if (repeatCount < 0 || currentRepeat < repeatCount) {
                            if (loopDelayMs <= 0) {
                                delayRemainingNanos = 0L
                                phase = Phase.SCROLLING
                            } else {
                                delayRemainingNanos = loopDelayMs * 1_000_000L
                                phase = Phase.LOOP_DELAY
                            }
                        } else {
                            phase = Phase.FINISHED
                            lastDidFinish = true
                        }
                    } else {
                        lastDidAdvanceScrolling = true
                    }
                }
            }
        }

        return currentSnapshot(passIsFinalStop)
    }

    private fun computeIsFinalStopPass(): Boolean =
        stopAtEnd && repeatCount > 0 && (currentRepeat + 1) >= repeatCount

    private fun clearFrameFlags() {
        lastDidAdvanceScrolling = false
        lastDidResetToZero = false
        lastDidFinish = false
    }

    private fun currentSnapshot(passIsFinalStop: Boolean): Snapshot = Snapshot(
        phase = phase,
        progress = progress,
        currentRepeat = currentRepeat,
        isFinalStopPass = passIsFinalStop,
        didAdvanceScrolling = lastDidAdvanceScrolling,
        didResetToZero = lastDidResetToZero,
        didFinish = lastDidFinish,
        maxTravelPx = lastMaxTravelPx,
    )
}
