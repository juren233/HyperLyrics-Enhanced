/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.root.island.IslandRealRhythm
import com.juren233.hyperlyricsenhanced.root.island.IslandRealRhythmGeometry
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger
import kotlin.math.roundToInt

/** 媒体播放进度快照（来自 MediaController.playbackState 与 metadata/歌词时长）。 */
internal data class StandbyPlaybackSnapshot(
    val positionMs: Long = 0L,
    val durationMs: Long = -1L,
    val playing: Boolean = false,
    val playbackSpeed: Float = 1f,
    val lastUpdateTimeMs: Long = 0L,
    val hasPlaybackState: Boolean = false,
) {
    fun estimatedPositionMs(nowElapsedRealtimeMs: Long = SystemClock.elapsedRealtime()): Long {
        var pos = positionMs.coerceAtLeast(0L)
        if (playing && lastUpdateTimeMs > 0L) {
            val elapsed = (nowElapsedRealtimeMs - lastUpdateTimeMs).coerceAtLeast(0L)
            pos += (elapsed * playbackSpeed).toLong()
        }
        return if (durationMs > 0L) pos.coerceIn(0L, durationMs) else pos.coerceAtLeast(0L)
    }
}

/**
 * 极简 Standby 音频律动组件：
 * 复用 [IslandRealRhythm] 单例的 Visualizer 频谱输出（避免与超级岛创建双实例抢占控制权）
 * 与 [IslandRealRhythmGeometry] 几何定义；不伪造任何音频数据，暂停/隐藏/关闭时立即释放订阅。
 */
internal class StandbyMinimalRhythmView(
    context: Context,
    private val density: Float,
) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val barRect = RectF()
    private val shaderMatrix = Matrix()
    private val shader = LinearGradient(
        0f,
        0f,
        0f,
        1f,
        StandbyNoLyricPolicy.RHYTHM_BAR_COLOR_TOP_ARGB,
        StandbyNoLyricPolicy.RHYTHM_BAR_COLOR_BOTTOM_ARGB,
        Shader.TileMode.CLAMP,
    )
    private val levels = FloatArray(IslandRealRhythmGeometry.BAR_COUNT)
    private var subscribed = false
    private var wanted = false
    private var prefs: SharedPreferences? = null
    private var lastDiagLogMs = 0L
    private var diagFrameCount = 0
    private var diagPeakLevel = 0f
    private val mainHandler = Handler(Looper.getMainLooper())
    internal var onFrameDrawn: (() -> Unit)? = null
    private val consumer: (FloatArray) -> Unit = { incoming ->
        incoming.copyInto(levels, endIndex = minOf(incoming.size, levels.size))
        if (BuildConfig.DEBUG) {
            diagFrameCount++
            for (v in levels) if (v > diagPeakLevel) diagPeakLevel = v
            val now = SystemClock.elapsedRealtime()
            if (now - lastDiagLogMs >= 2_000L) {
                HookLogger.i(
                    "StandbyRhythmDiag",
                    "frames=$diagFrameCount peak=${"%.2f".format(diagPeakLevel)} shown=$isShown vis=$visibility attached=$isAttachedToWindow",
                )
                lastDiagLogMs = now
                diagFrameCount = 0
                diagPeakLevel = 0f
            }
        }
        invalidate()
        onFrameDrawn?.invoke()
    }
    private val pauseUnsubscribeRunnable = Runnable {
        if (!wanted) unsubscribeNow()
    }

    internal val isSubscribedForTest: Boolean
        get() = subscribed

    internal var externalRhythmOverrideForTest: ((Boolean) -> Unit)? = null

    fun setLevelsForPreview(previewLevels: FloatArray) {
        levels.fill(0f)
        previewLevels.copyInto(levels, endIndex = minOf(previewLevels.size, levels.size))
        invalidate()
    }

    fun updateActive(active: Boolean, playing: Boolean, sharedPrefs: SharedPreferences?) {
        prefs = sharedPrefs
        val shouldCapture = active && playing
        if (shouldCapture == wanted) {
            if (shouldCapture && !subscribed && isAttachedToWindow && visibility == VISIBLE) {
                subscribeNow()
            }
            return
        }
        wanted = shouldCapture
        mainHandler.removeCallbacks(pauseUnsubscribeRunnable)
        if (shouldCapture) {
            if (isAttachedToWindow && visibility == VISIBLE) {
                subscribeNow()
            }
        } else if (!active) {
            unsubscribeNow()
        } else {
            // 暂停播放后短暂保留衰减帧，随后释放订阅。
            mainHandler.postDelayed(pauseUnsubscribeRunnable, StandbyNoLyricPolicy.RHYTHM_PAUSE_SETTLE_MS)
        }
    }

    fun release() {
        wanted = false
        mainHandler.removeCallbacks(pauseUnsubscribeRunnable)
        unsubscribeNow()
    }

    fun syncSubscriptionForVisibility() {
        if (wanted && isAttachedToWindow && visibility == VISIBLE && isShown) {
            subscribeNow()
        } else if (!wanted || visibility != VISIBLE || !isShown || !isAttachedToWindow) {
            unsubscribeNow()
        }
    }

    private fun subscribeNow() {
        if (subscribed) return
        subscribed = true
        if (BuildConfig.DEBUG) {
            HookLogger.i(
                "StandbyRhythmDiag",
                "subscribe wanted=$wanted shown=$isShown vis=$visibility attached=$isAttachedToWindow",
            )
        }
        val override = externalRhythmOverrideForTest
        if (override != null) {
            override(true)
        } else {
            IslandRealRhythm.registerExternalConsumer(consumer, context, prefs)
        }
    }

    private fun unsubscribeNow() {
        if (!subscribed) return
        subscribed = false
        if (BuildConfig.DEBUG) {
            HookLogger.i(
                "StandbyRhythmDiag",
                "unsubscribe wanted=$wanted shown=$isShown vis=$visibility attached=$isAttachedToWindow",
            )
        }
        val override = externalRhythmOverrideForTest
        if (override != null) {
            override(false)
        } else {
            IslandRealRhythm.unregisterExternalConsumer(consumer)
        }
        levels.fill(0f)
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (wanted && visibility == VISIBLE) subscribeNow()
    }

    override fun onDetachedFromWindow() {
        mainHandler.removeCallbacks(pauseUnsubscribeRunnable)
        unsubscribeNow()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE && isShown && wanted && isAttachedToWindow) {
            subscribeNow()
        } else if (visibility != VISIBLE || !isShown) {
            unsubscribeNow()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = (StandbyNoLyricPolicy.RHYTHM_BAR_HEIGHT_DP * density).roundToInt().coerceAtLeast(1)
        val w = (h * 1.1f).roundToInt().coerceAtLeast(1)
        setMeasuredDimension(resolveSize(w, widthMeasureSpec), resolveSize(h, heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val side = minOf(width.toFloat(), height.toFloat())
        if (side <= 0f) return
        val scale = side / IslandRealRhythmGeometry.CANVAS_SIZE
        val offsetX = (width - side) / 2f
        val offsetY = (height - side) / 2f
        val halfWidth = IslandRealRhythmGeometry.BAR_WIDTH / 2f * scale
        paint.shader = shader
        for (i in 0 until IslandRealRhythmGeometry.BAR_COUNT) {
            val cx = offsetX + IslandRealRhythmGeometry.CENTER_X[i] * scale
            val cy = offsetY + IslandRealRhythmGeometry.CENTER_Y * scale
            val half = IslandRealRhythmGeometry.height(levels[i]) / 2f * scale
            barRect.set(cx - halfWidth, cy - half, cx + halfWidth, cy + half)
            val gradTop = barRect.top + halfWidth
            val span = (barRect.bottom - halfWidth - gradTop).coerceAtLeast(0.01f)
            shaderMatrix.setScale(1f, span)
            shaderMatrix.postTranslate(0f, gradTop)
            shader.setLocalMatrix(shaderMatrix)
            canvas.drawRoundRect(barRect, halfWidth, halfWidth, paint)
        }
    }
}

/** 极简 Standby 进度条轨道视图（无占位提示，支持未知时长）。 */
internal class StandbyMinimalTrackView(
    context: Context,
    private val density: Float,
) : View(context) {
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = StandbyNoLyricPolicy.PROGRESS_TRACK_COLOR_ARGB
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = StandbyNoLyricPolicy.PROGRESS_FILL_COLOR_ARGB
    }
    private val rect = RectF()
    internal var fraction: Float? = null
        private set
    private var lastDrawnFillRightPx: Float = Float.NaN
    private var lastDrawnHasFill: Boolean = false

    /**
     * 更新精确进度比例；仅在布局未就绪、边界态切换（null / 0f / 1f）或渲染宽度变化达到
     * [SUBPIXEL_STEP_PX] 时触发 `invalidate()` 并返回 `true`，在保留平滑推进的同时消除长曲无效重绘。
     */
    fun setProgressFraction(value: Float?): Boolean {
        val clamped = value?.coerceIn(0f, 1f)
        val prev = fraction
        if (clamped == prev) return false
        fraction = clamped
        val w = width.toFloat()
        val h = height.toFloat()
        val boundaryStateChanged = (prev == null) != (clamped == null) ||
            (prev == 0f) != (clamped == 0f) ||
            (prev == 1f) != (clamped == 1f)
        if (w <= 0f || h <= 0f || boundaryStateChanged || !lastDrawnFillRightPx.isFinite()) {
            invalidate()
            return true
        }
        val fillRight = StandbyNoLyricPolicy.resolveProgressFillWidthPx(w, h, clamped)
        val hasFill = fillRight > 0f
        if (hasFill != lastDrawnHasFill ||
            kotlin.math.abs(fillRight - lastDrawnFillRightPx) >= SUBPIXEL_STEP_PX
        ) {
            invalidate()
            return true
        }
        return false
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        lastDrawnFillRightPx = Float.NaN
        lastDrawnHasFill = false
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = (StandbyNoLyricPolicy.PROGRESS_BAR_HEIGHT_DP * density).roundToInt().coerceAtLeast(2)
        setMeasuredDimension(
            MeasureSpec.getSize(widthMeasureSpec).coerceAtLeast(1),
            resolveSize(h, heightMeasureSpec),
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val r = h / 2f
        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, r, r, trackPaint)
        val progress = fraction ?: run {
            lastDrawnFillRightPx = 0f
            lastDrawnHasFill = false
            return
        }
        val fillRight = StandbyNoLyricPolicy.resolveProgressFillWidthPx(w, h, progress)
        if (fillRight > 0f) {
            rect.set(0f, 0f, fillRight, h)
            canvas.drawRoundRect(rect, r, r, fillPaint)
            lastDrawnFillRightPx = fillRight
            lastDrawnHasFill = true
        } else {
            lastDrawnFillRightPx = 0f
            lastDrawnHasFill = false
        }
    }

    companion object {
        internal const val SUBPIXEL_STEP_PX = 0.25f
    }
}

/** 极简 Standby 进度条复合组件：真实位置/时长，支持暂停 seek 与未知时长；不可见/暂停时零轮询。 */
internal class StandbyMinimalProgressView(
    context: Context,
    private val density: Float,
) : LinearLayout(context) {
    val trackView = StandbyMinimalTrackView(context, density)
    val elapsedView = TextView(context).apply {
        includeFontPadding = false
        maxLines = 1
        fontFeatureSettings = StandbyAodPolicy.CLOCK_FONT_FEATURE_SETTINGS
        setTextSize(TypedValue.COMPLEX_UNIT_SP, StandbyNoLyricPolicy.PROGRESS_TIME_TEXT_SIZE_SP)
        setTextColor(StandbyNoLyricPolicy.PROGRESS_TIME_COLOR_ARGB)
    }
    val durationView = TextView(context).apply {
        includeFontPadding = false
        maxLines = 1
        gravity = Gravity.END
        fontFeatureSettings = StandbyAodPolicy.CLOCK_FONT_FEATURE_SETTINGS
        setTextSize(TypedValue.COMPLEX_UNIT_SP, StandbyNoLyricPolicy.PROGRESS_TIME_TEXT_SIZE_SP)
        setTextColor(StandbyNoLyricPolicy.PROGRESS_TIME_COLOR_ARGB)
    }

    val nextView = TextView(context).apply {
        includeFontPadding = false
        maxLines = 1
        gravity = Gravity.CENTER
        ellipsize = android.text.TextUtils.TruncateAt.END
        setTextSize(TypedValue.COMPLEX_UNIT_SP, StandbyNoLyricPolicy.PROGRESS_TIME_TEXT_SIZE_SP)
        setTextColor(StandbyNoLyricPolicy.NEXT_SONG_PREVIEW_COLOR_ARGB)
        visibility = GONE
    }
    internal var onFrameDrawn: (() -> Unit)? = null
    private var lastSecond = -1L
    private var snapshot = StandbyPlaybackSnapshot()
    private var active = false
    private var pollScheduled = false
    private val pollRunnable = object : Runnable {
        override fun run() {
            pollScheduled = false
            if (!shouldPoll()) return
            renderNow()
            schedulePoll()
        }
    }

    internal val isPollScheduledForTest: Boolean
        get() = pollScheduled

    internal var elapsedRealtimeProviderForTest: (() -> Long)? = null

    init {
        orientation = VERTICAL
        addView(
            trackView,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT),
        )
        val timeRow = object : FrameLayout(context) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
                if (nextView.visibility == GONE) return
                val side = maxOf(elapsedView.measuredWidth, if (durationView.visibility == GONE) 0 else durationView.measuredWidth)
                val room = (measuredWidth - 2 * (side + (8 * density).roundToInt())).coerceAtLeast(0)
                nextView.measure(MeasureSpec.makeMeasureSpec(room, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(measuredHeight, MeasureSpec.AT_MOST))
            }
        }.apply {
            addView(elapsedView, FrameLayout.LayoutParams(-2, -2, Gravity.START or Gravity.CENTER_VERTICAL))
            addView(durationView, FrameLayout.LayoutParams(-2, -2, Gravity.END or Gravity.CENTER_VERTICAL))
            addView(nextView, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        }
        addView(
            timeRow,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (StandbyNoLyricPolicy.PROGRESS_TIME_TOP_GAP_DP * density).roundToInt()
            },
        )
    }

    fun update(active: Boolean, playback: StandbyPlaybackSnapshot) {
        this.active = active
        this.snapshot = if (playback.playing && playback.lastUpdateTimeMs <= 0L) {
            if (snapshot.playing && snapshot.positionMs == playback.positionMs && snapshot.durationMs == playback.durationMs &&
                snapshot.playbackSpeed == playback.playbackSpeed
            ) snapshot else playback.copy(lastUpdateTimeMs = elapsedRealtimeProviderForTest?.invoke() ?: SystemClock.elapsedRealtime())
        } else playback
        if (!active) {
            cancelPoll()
            return
        }
        val end = if (playback.durationMs > 0L) StandbyNoLyricPolicy.formatTimeMs(playback.durationMs) else ""
        if (durationView.text.toString() != end) durationView.text = end
        durationView.visibility = if (end.isEmpty()) GONE else VISIBLE
        renderNow()
        if (shouldPoll()) schedulePoll() else cancelPoll()
    }

    fun release() {
        active = false
        cancelPoll()
    }

    private fun renderNow() {
        val now = elapsedRealtimeProviderForTest?.invoke() ?: SystemClock.elapsedRealtime()
        val pos = snapshot.estimatedPositionMs(now)
        val duration = snapshot.durationMs
        val fraction = StandbyNoLyricPolicy.progressFraction(pos, duration)
        val trackInvalidated = trackView.setProgressFraction(fraction)
        val second = pos / 1000L
        val changedSecond = lastSecond != second
        if (changedSecond) {
            lastSecond = second
            elapsedView.text = StandbyNoLyricPolicy.formatTimeMs(pos)
        }
        if (trackInvalidated || changedSecond) onFrameDrawn?.invoke()
    }


    private fun shouldPoll(): Boolean =
        active && snapshot.playing && isAttachedToWindow && visibility == VISIBLE && isShown &&
            (snapshot.durationMs <= 0L || trackView.fraction != 1f)

    private fun schedulePoll() {
        if (pollScheduled || !shouldPoll()) return
        pollScheduled = true
        if (snapshot.durationMs > 0L) {
            val now = elapsedRealtimeProviderForTest?.invoke() ?: SystemClock.elapsedRealtime()
            val delayMs = computeNextPollDelayMs(
                trackWidthPx = trackView.width.toFloat(),
                durationMs = snapshot.durationMs,
                positionMs = snapshot.estimatedPositionMs(now),
                speed = snapshot.playbackSpeed,
            )
            postOnAnimationDelayed(pollRunnable, delayMs)
        } else {
            postDelayed(pollRunnable, 500L)
        }
    }

    internal companion object {
        internal const val MIN_POLL_INTERVAL_MS = 24L
        internal const val MAX_POLL_INTERVAL_MS = 1000L

        /**
         * 计算下次唤醒延迟：取「推进 0.25px 所需毫秒数」与「距下一整秒变更毫秒数」的较小值，
         * 钳制在 `[24ms, 1000ms]`；长曲大幅降频，短曲保持平滑且秒数跳变零延迟。
         */
        internal fun computeNextPollDelayMs(
            trackWidthPx: Float,
            durationMs: Long,
            positionMs: Long,
            speed: Float,
        ): Long {
            if (durationMs <= 0L) return 500L
            val safeSpeed = if (speed.isFinite() && speed > 0f) speed else 1f
            val msToNextSecond = ((1000L - (positionMs.coerceAtLeast(0L) % 1000L)) / safeSpeed)
                .toLong()
                .coerceAtLeast(1L)
            if (trackWidthPx <= 0f) {
                return MIN_POLL_INTERVAL_MS
            }
            val msPerSubpixel = (StandbyMinimalTrackView.SUBPIXEL_STEP_PX / trackWidthPx) * (durationMs / safeSpeed)
            val subpixelDelay = if (msPerSubpixel.isFinite()) msPerSubpixel.toLong() else MIN_POLL_INTERVAL_MS
            return minOf(subpixelDelay, msToNextSecond).coerceIn(MIN_POLL_INTERVAL_MS, MAX_POLL_INTERVAL_MS)
        }
    }

    private fun cancelPoll() {
        if (!pollScheduled) return
        pollScheduled = false
        removeCallbacks(pollRunnable)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (shouldPoll()) {
            renderNow()
            schedulePoll()
        }
    }

    override fun onDetachedFromWindow() {
        cancelPoll()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (shouldPoll()) {
            renderNow()
            schedulePoll()
        } else {
            cancelPoll()
        }
    }
}

/** 极简 Standby 通知图标列：复用 SystemUI 活动通知实时源，遵守隐私设置，无通知自动隐藏不占位。 */
internal class StandbyMinimalNotificationIconsView(
    context: Context,
    private val density: Float,
) : LinearLayout(context) {
    private var active = false
    private var registered = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private val onChangedListener: () -> Unit = {
        mainHandler.post { if (active && isAttachedToWindow) refreshIcons() }
    }
    internal var hasAnyIcons: Boolean = false
        private set
    internal var onHasIconsChanged: ((Boolean) -> Unit)? = null
    internal var snapshotProviderForTest: (() -> StandbyNotificationHooker.LiveNotificationIconsSnapshot)? = null
    internal val isListenerRegisteredForTest: Boolean
        get() = registered

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    fun setActive(enabled: Boolean) {
        if (active == enabled) {
            if (enabled && isAttachedToWindow) refreshIcons()
            return
        }
        active = enabled
        if (enabled) {
            if (isAttachedToWindow) {
                registerListener()
                refreshIcons()
            }
        } else {
            unregisterListener()
            clearIcons()
        }
    }

    private var retryCount = 0
    private val retry = Runnable { if (active && isAttachedToWindow) refreshIcons() }

    fun refreshIcons() {
        if (!active) return
        val snapshot = snapshotProviderForTest?.invoke()
            ?: StandbyNotificationHooker.snapshotLockscreenNotificationIcons(context)
        if (!snapshot.sourceAvailable) {
            // 短暂读取失败时保留原图标，但不无限期展示过期信息。
            if (retryCount >= 3) clearIcons()
            else if (!mainHandler.hasCallbacks(retry)) {
                retryCount++
                mainHandler.postDelayed(retry, 120L)
            }
            return
        }
        mainHandler.removeCallbacks(retry)
        retryCount = 0
        val size = (StandbyNoLyricPolicy.NOTIFICATION_ICON_SIZE_DP * density).roundToInt().coerceAtLeast(1)
        val gap = (StandbyNoLyricPolicy.NOTIFICATION_ICON_GAP_DP * density).roundToInt()
        var index = 0
        fun place(view: View, widthPx: Int, heightPx: Int) {
            val margin = if (index == 0) 0 else gap
            if (getChildAt(index) !== view) {
                if (view.parent === this) removeView(view)
                addView(view, index, LayoutParams(widthPx, heightPx).apply { marginStart = margin })
            } else {
                val lp = view.layoutParams as LayoutParams
                if (lp.marginStart != margin) {
                    lp.marginStart = margin
                    view.layoutParams = lp
                }
            }
            index++
        }
        for (item in snapshot.icons) {
            val existing = findViewWithTag<ImageView>(item.packageName)
            if (existing == null && item.icon == null) continue
            val image = existing ?: ImageView(context).apply {
                tag = item.packageName
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            if (item.icon != null && image.drawable !== item.icon) image.setImageDrawable(item.icon)
            place(image, size, size)
        }
        if (snapshot.overflowCount > 0) {
            val overflow = (getChildAt(childCount - 1) as? TextView) ?: TextView(context).apply {
                includeFontPadding = false
                maxLines = 1
                fontFeatureSettings = StandbyAodPolicy.CLOCK_FONT_FEATURE_SETTINGS
                setTextSize(TypedValue.COMPLEX_UNIT_SP, StandbyNoLyricPolicy.PROGRESS_TIME_TEXT_SIZE_SP)
                setTextColor(StandbyNoLyricPolicy.PROGRESS_TIME_COLOR_ARGB)
            }
            val count = "+${snapshot.overflowCount}"
            if (overflow.text != count) overflow.text = count
            place(overflow, LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
        }
        while (childCount > index) removeViewAt(childCount - 1)
        val nextHasIcons = childCount > 0
        visibility = if (nextHasIcons) VISIBLE else GONE
        if (nextHasIcons != hasAnyIcons) {
            hasAnyIcons = nextHasIcons
            onHasIconsChanged?.invoke(nextHasIcons)
        }
    }

    fun release() {
        active = false
        unregisterListener()
        clearIcons()
    }

    private fun clearIcons() {
        mainHandler.removeCallbacks(retry)
        retryCount = 0
        removeAllViews()
        visibility = GONE
        if (hasAnyIcons) {
            hasAnyIcons = false
            onHasIconsChanged?.invoke(false)
        }
    }

    private fun registerListener() {
        if (registered || snapshotProviderForTest != null) return
        registered = true
        StandbyNotificationHooker.registerActiveIconsListener(onChangedListener)
    }

    private fun unregisterListener() {
        if (!registered) return
        registered = false
        StandbyNotificationHooker.unregisterActiveIconsListener(onChangedListener)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (active) {
            registerListener()
            refreshIcons()
        }
    }

    override fun onDetachedFromWindow() {
        unregisterListener()
        clearIcons()
        super.onDetachedFromWindow()
    }
}
