/*
 * Copyright 2026 Proify, Tomakino, juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.lyric.view.line

import android.graphics.Canvas
import android.graphics.Typeface
import android.text.TextPaint
import android.view.animation.LinearInterpolator
import androidx.core.graphics.withTranslation
import com.juren233.hyperlyricsenhanced.lyric.view.dp
import com.juren233.hyperlyricsenhanced.lyric.view.line.model.LyricModel

internal class ScrollTextRenderer : LineRenderer, MarqueeSyncMember {

    companion object {
        private const val DEFAULT_SPEED_DP = 40f
    }

    private val interpolator = LinearInterpolator()

    var ghostSpacing: Float = 40f.dp
    var scrollSpeed: Float = marqueeDpPerSecToPxPerMs(DEFAULT_SPEED_DP)
        set(value) { field = marqueeDpPerSecToPxPerMs(value) }
    var initialDelayMs: Int = 400
    var loopDelayMs: Int = 800
    var repeatCount: Int = -1
    var stopAtEnd: Boolean = false

    var syncGroup: MarqueeSyncGroup? = null
        set(value) {
            if (field === value) return
            field?.unregister(this)
            field = value
            value?.register(this)
        }

    override val isSyncOverflowing: Boolean
        get() = lastViewWidth > 0 && lastLyricWidth > lastViewWidth.toFloat()

    override val syncBaseSpeedPxPerMs: Float get() = scrollSpeed
    override val syncInitialDelayMs: Int get() = initialDelayMs
    override val syncLoopDelayMs: Int get() = loopDelayMs
    override val syncRepeatCount: Int get() = repeatCount
    override val syncStopAtEnd: Boolean get() = stopAtEnd

    override fun currentTravelPx(isFinalStopPass: Boolean): Float {
        if (!isSyncOverflowing) return 0f
        return if (isFinalStopPass) {
            (lastLyricWidth - lastViewWidth.toFloat()).coerceAtLeast(0f)
        } else {
            lastLyricWidth + ghostSpacing
        }
    }

    internal fun refreshSyncGeometry(modelWidth: Float, viewWidth: Int) {
        lastLyricWidth = modelWidth
        lastViewWidth = viewWidth
    }

    override val isPlaying: Boolean
        get() = syncGroup?.let { group ->
            if (isSyncOverflowing) group.isPlaying else false
        } ?: (isRunning || isPendingDelay)

    override val isFinished: Boolean
        get() = syncGroup?.let { group ->
            if (isSyncOverflowing) group.isFinished else true
        } ?: finished

    override val isStarted get() = true
    override var centerIfPossible = false
    override var alignRight = false

    var typefaceSelector: ((Char) -> Typeface)? = null

    val scrollProgress get() = currentUnitOffset

    private var isRunning = false
    private var isPendingDelay = false
    private var finished = false
    private var currentRepeat = 0
    private var delayRemainingNanos = 0L
    private var currentUnitOffset = 0f
    private var lastViewWidth = 0
    private var lastLyricWidth = 0f
    private var cachedBaseline = 0f
    private var cachedViewHeight = -1

    override fun step(
        deltaNanos: Long,
        model: LyricModel,
        state: LineState,
        viewWidth: Int
    ): Boolean = step(deltaNanos, model, state, viewWidth, frameTimeNanos = 0L)

    override fun step(
        deltaNanos: Long,
        model: LyricModel,
        state: LineState,
        viewWidth: Int,
        frameTimeNanos: Long
    ): Boolean {
        lastViewWidth = viewWidth
        lastLyricWidth = model.width

        val group = syncGroup
        if (group != null) {
            if (!isSyncOverflowing) {
                val offsetChanged = state.scrollOffset != 0f
                currentUnitOffset = 0f
                state.scrollOffset = 0f
                state.isScrollFinished = true
                return offsetChanged
            }
            val snapshot = group.advance(this, deltaNanos, frameTimeNanos)
            val travel = currentTravelPx(snapshot.isFinalStopPass)
            val offset = MarqueeSyncGroup.resolveOffsetPx(snapshot.progress, travel)
            val prevOffset = state.scrollOffset
            currentUnitOffset = offset
            state.scrollOffset = -offset
            state.isScrollFinished = snapshot.phase == MarqueeSyncGroup.Phase.FINISHED
            return snapshot.didAdvanceScrolling ||
                snapshot.didResetToZero ||
                snapshot.didFinish ||
                state.scrollOffset != prevOffset
        }

        if (finished) return false

        val vw = viewWidth.toFloat()
        if (model.width <= vw) {
            state.scrollOffset = 0f
            state.isScrollFinished = true
            markFinished(state)
            return false
        }

        if (isPendingDelay) {
            delayRemainingNanos -= deltaNanos
            if (delayRemainingNanos <= 0) {
                isPendingDelay = false
                isRunning = true
                return false
            } else {
                return false
            }
        }

        if (!isRunning) return false

        val unit = model.width + ghostSpacing
        val deltaPx = scrollSpeed * (deltaNanos / 1_000_000f)
        currentUnitOffset += deltaPx

        val isLastRepeat = repeatCount > 0 && (currentRepeat + 1) >= repeatCount

        if (stopAtEnd && isLastRepeat) {
            val targetStopOffset = model.width - vw
            if (currentUnitOffset >= targetStopOffset) {
                currentUnitOffset = targetStopOffset
                state.scrollOffset = -targetStopOffset
                state.isScrollFinished = true
                markFinished(state)
                return true
            }
        }

        if (currentUnitOffset >= unit) {
            currentUnitOffset -= unit
            currentRepeat++
            if (repeatCount < 0 || currentRepeat < repeatCount) {
                scheduleDelay(loopDelayMs.toLong())
                state.scrollOffset = 0f
                state.isScrollFinished = false
            } else {
                state.scrollOffset = 0f
                state.isScrollFinished = true
                markFinished(state)
            }
            return true
        }

        val progress = (currentUnitOffset / unit).coerceIn(0f, 1f)
        val easedOffset = -interpolator.getInterpolation(progress) * unit
        state.scrollOffset = easedOffset
        state.isScrollFinished = false
        return true
    }

    override fun draw(
        canvas: Canvas,
        model: LyricModel,
        paint: TextPaint,
        state: LineState,
        viewWidth: Int,
        viewHeight: Int
    ) {
        val vw = viewWidth.toFloat()
        val offset = resolvePlainTextOffset(
            model.width,
            vw,
            state.scrollOffset,
            model.isAlignedRight,
            centerIfPossible,
            alignRight
        )

        if (cachedViewHeight != viewHeight) {
            val fm = paint.fontMetrics
            cachedBaseline = (viewHeight - (fm.descent - fm.ascent)) / 2f - fm.ascent
            cachedViewHeight = viewHeight
        }

        val selector = typefaceSelector
        if (offset < vw && offset + model.width > 0) {
            canvas.withTranslation(x = offset) {
                if (selector != null) {
                    MixedTypefaceText.drawText(canvas, model.text, 0f, cachedBaseline, paint, selector)
                } else {
                    drawText(model.text, 0f, cachedBaseline, paint)
                }
            }
        }

        if (model.width > vw) {
            val rightEdge = offset + model.width
            if (rightEdge < vw) {
                val ghostX = rightEdge + ghostSpacing
                if (ghostX < vw) {
                    canvas.withTranslation(x = ghostX) {
                        if (selector != null) {
                            MixedTypefaceText.drawText(canvas, model.text, 0f, cachedBaseline, paint, selector)
                        } else {
                            drawText(model.text, 0f, cachedBaseline, paint)
                        }
                    }
                }
            }
        }
    }

    override fun seek(
        model: LyricModel,
        state: LineState,
        posMs: Long,
        viewWidth: Int,
        viewHeight: Int
    ) {
        lastViewWidth = viewWidth
        lastLyricWidth = model.width
        startOrJoinSyncGroup(state)
    }

    override fun update(
        model: LyricModel,
        state: LineState,
        posMs: Long,
        viewWidth: Int,
        viewHeight: Int
    ) {
        lastViewWidth = viewWidth
        lastLyricWidth = model.width
        startOrJoinSyncGroup(state)
    }

    private fun startOrJoinSyncGroup(state: LineState) {
        val group = syncGroup
        if (group != null) {
            state.reset()
            group.ensureStarted()
            if (!isSyncOverflowing) {
                currentUnitOffset = 0f
                state.scrollOffset = 0f
                state.isScrollFinished = true
            } else {
                val offset = MarqueeSyncGroup.resolveOffsetPx(
                    group.progress,
                    currentTravelPx(group.isFinalStopPass),
                )
                currentUnitOffset = offset
                state.scrollOffset = -offset
                state.isScrollFinished = group.isFinished
            }
            return
        }
        startFromBeginning(state)
    }

    private fun startFromBeginning(state: LineState) {
        resetInternal()
        state.reset()

        if (repeatCount == 0) {
            markFinished(state)
            return
        }
        scheduleDelay(initialDelayMs.toLong())
    }

    override fun reset(state: LineState) {
        resetInternal()
        lastLyricWidth = 0f
        state.reset()
    }

    private fun resetInternal() {
        isRunning = false
        isPendingDelay = false
        finished = false
        currentRepeat = 0
        currentUnitOffset = 0f
        delayRemainingNanos = 0L
    }

    private fun scheduleDelay(delayMs: Long) {
        if (delayMs <= 0L) {
            isRunning = true
            isPendingDelay = false
        } else {
            delayRemainingNanos = delayMs * 1_000_000L
            isPendingDelay = true
            isRunning = false
        }
    }

    private fun markFinished(state: LineState) {
        isRunning = false
        isPendingDelay = false
        finished = true
        state.isScrollFinished = true
    }
}
