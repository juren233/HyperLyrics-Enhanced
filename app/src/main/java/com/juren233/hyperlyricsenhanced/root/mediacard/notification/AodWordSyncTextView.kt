/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposeShader
import android.graphics.Gainmap
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.SystemClock
import android.text.Layout
import android.text.TextPaint
import android.view.Choreographer
import android.view.Gravity
import android.widget.TextView
import kotlin.math.roundToInt
import com.juren233.hyperlyricsenhanced.lyric.model.LyricWord
import com.juren233.hyperlyricsenhanced.lyric.view.line.InterludeDotsAnchor
import com.juren233.hyperlyricsenhanced.lyric.view.line.InterludeDotsFrame
import com.juren233.hyperlyricsenhanced.lyric.view.line.drawInterludeDots
import com.juren233.hyperlyricsenhanced.lyric.view.line.interludeDotsWidth
import com.juren233.hyperlyricsenhanced.lyric.view.line.resolveInterludeDotsAnchor
import com.juren233.hyperlyricsenhanced.lyric.view.line.resolveInterludeDotsAnchorX
import com.juren233.hyperlyricsenhanced.lyric.view.line.resolveInterludeDotsFrame
import com.juren233.hyperlyricsenhanced.lyric.view.line.resolveInterludeDotsStartX

/**
 * AOD 的逐字扫过效果与前奏/间奏动态圆点，由「动态效果」类的两个开关分别控制（默认关闭）。
 *
 * 仍是 [TextView]：测量、自动换行、对齐、字号字体都沿用原生行为，因此长句换成多行后
 * 逐字高亮按行依次扫过：唱的时候是一条固定宽度的柔和渐变边缘从左扫到右，停顿、句尾处
 * 柔边在一小段时间内整体往右滑出、补满已唱部分，换行处尾巴随进度继续补亮，不会一帧跳白（见 [AodWordFill]）。
 * 没有逐字数据或文本对不上时完全走 [TextView] 原有绘制。前奏/间奏指示行改画与超级岛
 * 共用的三点指示器（帧与绘制函数同源，见 InterludeDotsRenderer.kt）。
 *
 * 播放期间由自己的 [Choreographer] 帧循环逐帧重绘，并按 [KEEP_ALIVE_INTERVAL_MS] 续
 * 绘制唤醒锁，与流光息屏保活是同一种出帧方式（息屏下无人持锁时不合成帧）。
 */
// AppCompatCustomView 的前提是控件由 AppCompatActivity 在 AppCompat 主题下从 XML 加载、
// 内置控件会被替换为 AppCompat 版本；本类在 SystemUI 进程内以代码创建，宿主没有这套机制，
// 规则不适用。改继承 AppCompatTextView 反而会用模块的资源 ID 去读 SystemUI 主题。
@SuppressLint("AppCompatCustomView")
internal class AodWordSyncTextView(context: Context) : TextView(context) {

    private var syncText = ""
    private var syncRow = ""
    private var syncWords: List<LyricWord>? = null
    /** 这一行预计被换走的时刻，补满要赶在这之前完成。 */
    private var syncLeaveMs: Long? = null
    private var interlude: LongRange? = null
    private var playing = false
    private var keepAlive: (() -> Unit)? = null
    private var loopRunning = false
    private var lastKeepAliveMs = 0L

    /** 仅全屏 Standby 开启：在原扫光上叠加逐词上浮、柔光与长音放大，其他 AOD 调用保持原样。 */
    var standbyWordMotion: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (!value) {
                clearMotionState()
                invalidate()
            } else {
                motionPlanBuilt = false
                invalidate()
            }
        }

    /** 仅全屏 Standby 伴唱/重叠伴唱行置 true：统一遮罩使用背景透明度（89→46）且禁用长词柔光/缩放强化。 */
    var standbyBackgroundRow: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            motionPlanBuilt = false
            invalidate()
        }

    /** 仅全屏 Standby 前景高光局部 HDR：复用固定字形缓存附加 Gainmap，并在 saveLayer/DST_IN 外直绘至 HDR 窗口。 */
    var standbyWordHighlightHdr: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (!value) clearGlyphCache()
            invalidate()
        }

    /** 当前窗口允许的局部 HDR/SDR 峰值增益比（<= 1f 表示仅 SDR）。 */
    var standbyWordHighlightHdrRatio: Float = 1f
        set(value) {
            val safe = StandbyHdrWindowController.resolveTargetHdrRatioValue(value)
            if (field == safe) return
            field = safe
            invalidateHdrGlyphsForRatioChange(safe)
            invalidate()
        }

    /** 标记本行属于前奏/间奏占位行：冻结退场或未绑定时绝不回落绘制字面文本 `"•••"`。 */
    var interludePlaceholderMode: Boolean = false
    private var frozenInterludeFrame: InterludeDotsFrame? = null
    private var lastDrawnInterludeFrame: InterludeDotsFrame? = null

    /** 当前绑定的是前奏/间奏指示行。 */
    val isInterludeIndicator: Boolean get() = interlude != null || frozenInterludeFrame != null

    /** 当前行绑定了可用的逐字数据（逐字扫过生效）。 */
    val hasWordSync: Boolean get() = syncWords != null

    /** 当前行是否处于切句回落动效期（用于旧行保留局部 HDR 平滑扫出）。 */
    val isSettlingMotion: Boolean get() = settling

    private val dimPaint = TextPaint()
    private val brightPaint = TextPaint()
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var fill: AodWordFill? = null
    private var fillText: String? = null
    private var fillWords: List<LyricWord>? = null
    private var fillLayout: Layout? = null
    private var fillLayoutWidth = -1
    private var fillLayoutLineCount = -1
    private var fillTextSize = 0f
    private var fillLeaveMs: Long? = null
    private var charLeft = FloatArray(0)
    private var charRight = FloatArray(0)
    private var profileBuffer = DoubleArray(0)
    private var charLine = IntArray(0)
    private var lineLefts = FloatArray(0)
    private var lineRights = FloatArray(0)
    private var lineIsRtl = BooleanArray(0)
    private var motionPlan: AodWordMotion.AodWordMotionPlan? = null
    private var motionPlanBuilt = false
    private var motionLeaveMs: Long? = null
    private var motionEligibleForBinding = false
    private var lastDrawnPositionMs = Double.NaN
    private var settling = false
    private var settleStartMs = 0L
    private var settleFromPositionMs = Double.NaN
    private val maskPaint = Paint().apply {
        xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
    }
    private val maskColors = IntArray(4)
    private val maskPositions = FloatArray(4)
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val glowBitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val hdrBitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val hdrShaderPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        color = Color.WHITE
    }
    private val hdrMaskColors = IntArray(HDR_GRADIENT_STOPS)
    private val hdrMaskPositions = FloatArray(HDR_GRADIENT_STOPS) { idx ->
        idx.toFloat() / (HDR_GRADIENT_STOPS - 1)
    }
    private val gainmapBlitPaint = Paint().apply {
        colorFilter = PorterDuffColorFilter(Color.WHITE, PorterDuff.Mode.SRC_IN)
    }
    /** 仅用于测试核对每帧 HDR 直绘调用次数预算。 */
    internal var lastHdrDrawCallsForTest: Int = 0
        private set
    /** 仅用于测试核对单帧字形哈希表查询次数（稳态应为 0）。 */
    internal var lastFrameGlyphMapLookupsForTest: Int = 0
        private set
    /** 仅用于测试核对单帧 `drawAppleMusicMotion` 开启 `saveLayer` 的行数（纯暗未唱/伴唱满行应跳过）。 */
    internal var lastLineSaveLayerCountForTest: Int = 0
        private set
    private val rasterPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG or Paint.LINEAR_TEXT_FLAG)
    private val glyphDstRect = RectF()
    private val glowDstRect = RectF()
    private val tmpBounds = Rect()
    private var cachedTintRgb = 0xFFFFFF
    private var cachedTintFilter: PorterDuffColorFilter? = null
    private var glyphCacheVersion = 0
    private var liftGlyphCacheVersion = 0
    private val glyphCache = object : LinkedHashMap<GlyphCacheKey, CachedGlyph>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<GlyphCacheKey, CachedGlyph>?): Boolean {
            if (size > MAX_CACHED_GLYPHS) {
                return true
            }
            return false
        }
    }
    /** 普通上浮字形专用有界缓存（1.0x 原生光栅，不建柔光或 HDR 图，不挤占长音缓存槽位）。 */
    private val liftGlyphCache = object : LinkedHashMap<GlyphCacheKey, CachedLiftGlyph>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<GlyphCacheKey, CachedLiftGlyph>?): Boolean =
            size > MAX_CACHED_LIFT_GLYPHS
    }
    private var cachedSlotPlan: AodWordMotion.AodWordMotionPlan? = null
    private var cachedSlotText: CharSequence? = null
    private var cachedSlotLineCount = 0
    private var cachedSlotTextSizeBits = 0
    private var cachedSlotTypefaceHash = 0
    private var cachedSlotFakeBold = false
    private var cachedSlotSkewXBits = 0
    private var cachedSlotLetterSpacingBits = 0
    private var cachedSlotFontFeatureSettings: String? = null
    private var cachedSlotPaintFlags = 0
    private var cachedSlotHdrRatio = 1f
    private var cachedSlotGlyphVersion = -1
    private var cachedSlotLiftVersion = -1
    private var clusterSlices: Array<Array<Array<String>>> = emptyArray()
    private var clusterKeys: Array<Array<Array<GlyphCacheKey?>>> = emptyArray()
    private var clusterGlyphs: Array<Array<Array<CachedGlyph?>>> = emptyArray()
    private var clusterGlyphResolved: Array<Array<BooleanArray>> = emptyArray()
    private var clusterLiftGlyphs: Array<Array<Array<CachedLiftGlyph?>>> = emptyArray()
    private var clusterLiftResolved: Array<Array<BooleanArray>> = emptyArray()
    private var clusterScaleBuf = FloatArray(8)
    private var clusterDxBuf = FloatArray(8)
    private var lineLeftExpBuf = FloatArray(8)
    private var lineRightExpBuf = FloatArray(8)
    private var lineShiftBuf = FloatArray(8)
    private var lineScaleDampBuf = FloatArray(8)
    private var lineOrderBuf = IntArray(8)
    private var lineEffLeftExpBuf = FloatArray(8)
    private var lineEffRightExpBuf = FloatArray(8)
    private var linePackShiftBuf = FloatArray(8)
    private var shiftedCharLeft = FloatArray(0)
    private var shiftedCharRight = FloatArray(0)
    private val sweepColorsPool = arrayOfNulls<IntArray>(MAX_CACHED_STOPS + 1)
    private val sweepPositionsPool = arrayOfNulls<FloatArray>(MAX_CACHED_STOPS + 1)
    private val density = context.resources.displayMetrics.density
    /** 上浮目标偏移（像素）：向上为负，对应 -2dp。 */
    private val targetLiftPx = -AodWordMotion.LIFT_DP * density
    private val glowRadiusPx = AodWordMotion.GLOW_RADIUS_DP * density
    private val featherPx = AodWordMotion.GRADIENT_FEATHER_DP * density

    private data class GlyphCacheKey(
        val text: String,
        val textSizeBits: Int,
        val typefaceHash: Int,
        val fakeBold: Boolean,
        val skewXBits: Int,
        val letterSpacingBits: Int,
        val fontFeatureSettings: String?,
        val paintFlags: Int,
    )

    private class CachedGlyph(
        val glyphBitmap: Bitmap,
        val glyphOffsetLeft: Float,
        val glyphOffsetTop: Float,
        val glyphLogicalWidth: Float,
        val glyphLogicalHeight: Float,
        val glowBitmap: Bitmap?,
        val glowOffsetLeft: Float,
        val glowOffsetTop: Float,
        val glowLogicalWidth: Float,
        val glowLogicalHeight: Float,
        val hdrGlyphBitmap: Bitmap? = null,
        val hdrRatio: Float = 1f,
        val hdrAttemptedRatio: Float = 1f,
    ) {
        /** 绑定含 Gainmap 的字形位图着色器（内部由 HWUI 自动构建 DeferredGainmapShader，按字形缓存一次）。 */
        val hdrGlyphShader: BitmapShader? = createHdrGlyphShader(hdrGlyphBitmap)
    }

    private class CachedLiftGlyph(
        val glyphBitmap: Bitmap,
        val offsetLeftFromClusterLeft: Float,
        val offsetTopFromBaseline: Float,
        val logicalWidth: Float,
        val logicalHeight: Float,
    )

    private val frameCallback = Choreographer.FrameCallback {
        loopRunning = false
        if (!shouldRun()) return@FrameCallback
        if (settling) {
            val elapsed = SystemClock.uptimeMillis() - settleStartMs
            invalidate()
            if (elapsed < SETTLE_BACK_DURATION_MS) {
                startLoop()
            } else {
                clearMotionState()
            }
            return@FrameCallback
        }
        AodWordProgress.recordLoopFrame()
        val now = SystemClock.elapsedRealtime()
        if (now - lastKeepAliveMs >= KEEP_ALIVE_INTERVAL_MS) {
            lastKeepAliveMs = now
            keepAlive?.invoke()
        }
        invalidate()
        if (AodWordProgress.currentPositionMs() < animationEnd()) startLoop()
    }

    /**
     * 绑定当前行的逐字数据（[row] 仅用于诊断日志）。[words] 为空、或与 [text] 对不上时清除
     * 逐字状态，恢复原生绘制；[interlude] 非空表示本行是前奏/间奏指示行。
     * [wordMotionEligible] 区分真实逐词时间轴与合成整行进度（[AodWordProgress.lineSpanWords]），
     * [allowSettleBack] 仅在播放中正常切行时为 true，开关关闭/退出/暂停/清场时传 false。
     */
    fun bindWordSync(
        row: String,
        text: String,
        words: List<LyricWord>?,
        interlude: LongRange? = null,
        playing: Boolean,
        wordMotionEligible: Boolean = standbyWordMotion,
        allowSettleBack: Boolean = false,
        keepAlive: () -> Unit,
    ) {
        val usable = words?.takeIf { text.isNotEmpty() }?.takeIf {
            (AodWordProgress.progressChars(text, it, 0L) != null).also { matched ->
                if (!matched) AodWordProgress.logMismatch(row, text, it)
            }
        }
        val effectiveMotion = standbyWordMotion && wordMotionEligible
        val prevPlan = motionPlan
        val prevText = syncText
        val prevPos = lastDrawnPositionMs
        val wasPlaying = this.playing
        val wasInterlude = this.interlude != null
        val changed = syncText != text || syncWords !== usable ||
            this.interlude != interlude || this.playing != playing || frozenInterludeFrame != null ||
            motionEligibleForBinding != effectiveMotion
        val contentChanged = syncText != text || syncWords !== usable || this.interlude != interlude ||
            frozenInterludeFrame != null || motionEligibleForBinding != effectiveMotion
        if (usable != null && usable !== syncWords) AodWordProgress.logBoundWords(row, text, usable)
        syncLeaveMs = if (usable != null) AodWordProgress.displayLeaveMs() else null
        syncRow = row
        syncText = text
        syncWords = usable
        motionEligibleForBinding = effectiveMotion
        val interludeChanged = this.interlude != interlude
        this.interlude = interlude
        if (interlude != null) {
            frozenInterludeFrame = null
            if (interludeChanged || lastDrawnInterludeFrame == null) {
                val position = AodWordProgress.currentPositionMs().coerceIn(interlude.first, interlude.last)
                lastDrawnInterludeFrame = resolveInterludeDotsFrame(position, interlude.first, interlude.last)
            }
        } else if (!interludePlaceholderMode) {
            lastDrawnInterludeFrame = null
        }
        this.playing = playing
        this.keepAlive = keepAlive
        if (usable == null && interlude == null) {
            if (settling && allowSettleBack && standbyWordMotion && !wasInterlude && text == prevText) {
                if (shouldRun()) startLoop()
                return
            }
            val canSettle = allowSettleBack &&
                standbyWordMotion &&
                !wasInterlude &&
                wasPlaying &&
                isAttachedToWindow &&
                isShown &&
                text == prevText &&
                fill != null &&
                prevPlan != null &&
                prevPlan.hasAnimatable &&
                !prevPos.isNaN() &&
                prevPos >= prevPlan.firstStartMs
            if (canSettle) {
                settling = true
                settleStartMs = SystemClock.uptimeMillis()
                settleFromPositionMs = prevPos
                motionPlan = prevPlan
                motionPlanBuilt = true
                invalidate()
                startLoop()
                return
            }
            clearMotionState()
        } else if (usable == null || interlude != null || !effectiveMotion || contentChanged) {
            clearMotionState()
        } else if (settling) {
            settling = false
        }
        if (changed) invalidate()
        if (shouldRun()) startLoop()
    }

    /** 读取最近一次绘制/绑定时的前奏/间奏三点帧（用于退场幽灵准确接续屏幕当前可见帧，避免跳变到新位置被钳至 0）。 */
    fun currentInterludeFrame(): InterludeDotsFrame? {
        frozenInterludeFrame?.let { return it }
        lastDrawnInterludeFrame?.let { return it }
        val range = interlude ?: return null
        val position = AodWordProgress.currentPositionMs().coerceIn(range.first, range.last)
        return resolveInterludeDotsFrame(position, range.first, range.last)
    }

    /**
     * 冻结当前三点状态并停止帧循环，供 Standby 退场或提前移除幽灵动画使用：
     * 保留最后一帧三点（不再推演），绝不回落为字面文本 `"•••"`。
     */
    fun freezeInterludeForExit(): InterludeDotsFrame? {
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        loopRunning = false
        playing = false
        val captured = currentInterludeFrame()
        if (interlude != null || interludePlaceholderMode || frozenInterludeFrame != null) {
            interludePlaceholderMode = true
            frozenInterludeFrame = captured
            interlude = null
            syncWords = null
            clearMotionState()
            invalidate()
        } else {
            syncWords = null
            clearMotionState()
        }
        return captured
    }

    /** 返回三点指示器在当前视图水平 gravity 对应的缩放锚点。 */
    fun resolveInterludeDotsAnchorForView(): InterludeDotsAnchor {
        val horizontal = gravity and Gravity.HORIZONTAL_GRAVITY_MASK
        return resolveInterludeDotsAnchor(
            isAlignedRight = false,
            centerIfPossible = horizontal == Gravity.CENTER_HORIZONTAL,
            alignRight = horizontal == Gravity.RIGHT || horizontal == Gravity.END,
        )
    }

    /** 返回三点指示器在当前视图坐标系下的水平缩放锚点 X（左对齐锚左缘、右对齐锚右缘、居中锚中心）。 */
    fun resolveInterludeDotsAnchorX(): Float {
        val textSize = paint.textSize
        val totalWidth = interludeDotsWidth(textSize)
        val horizontal = gravity and Gravity.HORIZONTAL_GRAVITY_MASK
        val centerIfPossible = horizontal == Gravity.CENTER_HORIZONTAL
        val alignRight = horizontal == Gravity.RIGHT || horizontal == Gravity.END
        val layoutWidth = layout?.width?.toFloat()
            ?: (width - compoundPaddingLeft - compoundPaddingRight).coerceAtLeast(0).toFloat()
        val startX = resolveInterludeDotsStartX(
            totalWidth = totalWidth,
            viewWidth = layoutWidth,
            isAlignedRight = false,
            centerIfPossible = centerIfPossible,
            alignRight = alignRight,
        )
        val anchor = resolveInterludeDotsAnchor(
            isAlignedRight = false,
            centerIfPossible = centerIfPossible,
            alignRight = alignRight,
        )
        return compoundPaddingLeft + resolveInterludeDotsAnchorX(startX, totalWidth, anchor)
    }

    /** 最后一个字唱完后还要留出补亮时间，帧循环跑到补满为止。 */
    private fun animationEnd(): Long {
        val base = maxOf(
            syncWords?.maxOfOrNull { AodWordProgress.effectiveEnd(it) + AodWordFill.SETTLE_MS.toLong() }
                ?: Long.MIN_VALUE,
            interlude?.last ?: Long.MIN_VALUE,
        )
        val motion = motionPlan
            ?.takeIf { standbyWordMotion && motionEligibleForBinding && it.hasAnimatable }
            ?.motionEndMs
            ?.toLong()
            ?: Long.MIN_VALUE
        return maxOf(base, motion)
    }

    private fun shouldRun(): Boolean =
        ((playing && (syncWords != null || interlude != null)) || settling) && isAttachedToWindow && isShown

    private fun startLoop() {
        if (loopRunning) return
        loopRunning = true
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (shouldRun()) startLoop()
    }

    override fun onDetachedFromWindow() {
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        loopRunning = false
        if (settling) clearMotionState()
        clearGlyphCache()
        clearLiftGlyphCache()
        invalidateMotionGlyphSlots()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        if (isVisible && shouldRun()) startLoop()
    }

    override fun onDraw(canvas: Canvas) {
        val layout = layout
        val range = interlude
        if (range != null && layout != null && text.toString() == syncText) {
            AodWordProgress.recordDraw()
            canvas.save()
            canvas.translate((compoundPaddingLeft + scrollX).toFloat(), extendedPaddingTop.toFloat())
            drawInterlude(canvas, layout, range)
            canvas.restore()
            return
        }
        val frozen = frozenInterludeFrame
        if (frozen != null && layout != null) {
            if (frozen.groupAlpha > 0 && frozen.groupScale > 0.001f) {
                canvas.save()
                canvas.translate((compoundPaddingLeft + scrollX).toFloat(), extendedPaddingTop.toFloat())
                drawInterludeFrame(canvas, layout, frozen)
                canvas.restore()
            }
            return
        }
        if (interludePlaceholderMode) {
            return
        }
        if (settling && layout != null && text.toString() == syncText) {
            val elapsed = (SystemClock.uptimeMillis() - settleStartMs).coerceAtLeast(0L)
            if (elapsed < SETTLE_BACK_DURATION_MS) {
                val settleWords = fillWords
                val settleFill = if (settleWords != null) {
                    fillFor(
                        layout = layout,
                        words = settleWords,
                        useMotionPlan = standbyWordMotion,
                        leaveMs = fillLeaveMs,
                    )
                } else {
                    null
                }
                val settlePlan = motionPlan
                if (settleFill != null && settlePlan != null && settlePlan.lineCount == layout.lineCount) {
                    val factor = AodWordMotion.settleFactor(elapsed.toFloat(), SETTLE_BACK_DURATION_MS.toFloat())
                    val glowFactor = AodWordMotion.settleGlowTailFactor(elapsed.toFloat(), SETTLE_BACK_DURATION_MS.toFloat())
                    val evalPositionMs = settleFromPositionMs + elapsed.toDouble()
                    canvas.save()
                    canvas.translate(
                        (compoundPaddingLeft + scrollX).toFloat(),
                        extendedPaddingTop.toFloat(),
                    )
                    drawProgress(
                        canvas = canvas,
                        layout = layout,
                        fill = settleFill,
                        positionMs = evalPositionMs,
                        motionFactor = factor,
                        glowMotionFactor = glowFactor,
                    )
                    canvas.restore()
                    return
                }
            }
            clearMotionState()
        }
        val words = syncWords
        val position = AodWordProgress.currentPositionMs()
        val chars = if (words != null && layout != null && text.toString() == syncText) {
            AodWordProgress.progressChars(syncText, words, position)?.also {
                AodWordProgress.logProgressSample(syncRow, position, it, syncText.length)
            }
        } else {
            null
        }
        val fill = if (chars != null && words != null && layout != null) fillFor(layout, words) else null
        if (fill == null || layout == null) {
            super.onDraw(canvas)
            return
        }
        lastDrawnPositionMs = position.toDouble()
        AodWordProgress.recordDraw()
        canvas.save()
        canvas.translate(
            (compoundPaddingLeft + scrollX).toFloat(),
            extendedPaddingTop.toFloat(),
        )
        drawProgress(canvas, layout, fill, position.toDouble(), motionFactor = 1f)
        canvas.restore()
    }

    private fun drawInterlude(canvas: Canvas, layout: Layout, range: LongRange) {
        val position = AodWordProgress.currentPositionMs().coerceIn(range.first, range.last)
        val frame = resolveInterludeDotsFrame(position, range.first, range.last)
        lastDrawnInterludeFrame = frame
        drawInterludeFrame(canvas, layout, frame)
    }

    private fun drawInterludeFrame(canvas: Canvas, layout: Layout, frame: InterludeDotsFrame) {
        val textSize = paint.textSize
        val horizontal = gravity and Gravity.HORIZONTAL_GRAVITY_MASK
        val centerIfPossible = horizontal == Gravity.CENTER_HORIZONTAL
        val alignRight = horizontal == Gravity.RIGHT || horizontal == Gravity.END
        val anchor = resolveInterludeDotsAnchor(
            isAlignedRight = false,
            centerIfPossible = centerIfPossible,
            alignRight = alignRight,
        )
        val startX = resolveInterludeDotsStartX(
            totalWidth = interludeDotsWidth(textSize),
            viewWidth = layout.width.toFloat(),
            isAlignedRight = false,
            centerIfPossible = centerIfPossible,
            alignRight = alignRight,
        )
        dotPaint.color = currentTextColor
        dotPaint.shader = null
        drawInterludeDots(canvas, dotPaint, frame, textSize, startX, layout.height / 2f, anchor = anchor)
    }

    /** 按当前排版量出每个字符的左右横坐标（与旧版 progressX 同一口径），再建补亮模型；排版不变时复用。 */
    private fun fillFor(
        layout: Layout,
        words: List<LyricWord>,
        useMotionPlan: Boolean = standbyWordMotion && motionEligibleForBinding,
        leaveMs: Long? = syncLeaveMs,
    ): AodWordFill? {
        val textSize = paint.textSize
        val text = layout.text
        val layoutWidth = layout.width
        val layoutLineCount = layout.lineCount
        if (text.length != syncText.length || layoutLineCount <= 0) {
            clearMotionState()
            return null
        }
        val fillCacheHit = fillText == syncText &&
            fillWords === words &&
            fillLayout === layout &&
            fillLayoutWidth == layoutWidth &&
            fillLayoutLineCount == layoutLineCount &&
            fillTextSize == textSize &&
            fillLeaveMs == leaveMs
        val motionCacheHit = !useMotionPlan || (
            motionPlanBuilt &&
                motionLeaveMs == leaveMs &&
                motionPlan?.lineCount == layoutLineCount
            )
        if (fillCacheHit && motionCacheHit) {
            return fill
        }
        if (!fillCacheHit) {
            val length = text.length
            if (charLeft.size != length) {
                charLeft = FloatArray(length)
                charRight = FloatArray(length)
                charLine = IntArray(length)
            }
            if (lineLefts.size < layoutLineCount) {
                lineLefts = FloatArray(layoutLineCount)
                lineRights = FloatArray(layoutLineCount)
                lineIsRtl = BooleanArray(layoutLineCount)
            }
            for (line in 0 until layoutLineCount) {
                val start = layout.getLineStart(line)
                val end = layout.getLineEnd(line).coerceAtMost(length)
                val lineLeft = layout.getLineLeft(line)
                val lineRight = layout.getLineRight(line)
                lineLefts[line] = lineLeft
                lineRights[line] = lineRight
                lineIsRtl[line] = layout.getParagraphDirection(line) == Layout.DIR_RIGHT_TO_LEFT
                for (index in start until end) {
                    val x0 = if (index <= start) lineLeft else layout.getPrimaryHorizontal(index)
                    val x1 = if (index + 1 >= end) lineRight else layout.getPrimaryHorizontal(index + 1)
                    charLeft[index] = minOf(x0, x1).coerceIn(lineLeft, lineRight)
                    charRight[index] = maxOf(x0, x1).coerceIn(charLeft[index], maxOf(lineRight, charLeft[index]))
                    charLine[index] = line
                }
            }
            if (profileBuffer.size < length * 12) profileBuffer = DoubleArray(length * 12)
            fill = AodWordFill.build(
                text = syncText,
                words = words,
                charWidth = { (charRight[it] - charLeft[it]).toDouble() },
                edgePx = (textSize * EDGE_WIDTH_FACTOR).toDouble(),
                leaveMs = leaveMs?.toDouble(),
            )
            fillLeaveMs = leaveMs
            fillText = syncText
            fillWords = words
            fillLayout = layout
            fillLayoutWidth = layoutWidth
            fillLayoutLineCount = layoutLineCount
            fillTextSize = textSize
        }
        if (useMotionPlan) {
            rebuildMotionPlan(layout, words, leaveMs)
        } else {
            clearMotionPlan()
        }
        return fill
    }

    private fun rebuildMotionPlan(layout: Layout, words: List<LyricWord>, leaveMs: Long? = syncLeaveMs) {
        motionPlanBuilt = true
        motionLeaveMs = leaveMs
        motionPlan = AodWordMotion.plan(
            text = syncText,
            words = words,
            lineOf = charLine,
            lineCount = layout.lineCount,
            charLeft = charLeft,
            charRight = charRight,
            lineLeft = lineLefts,
            lineRight = lineRights,
            lineIsRtl = lineIsRtl,
            featherPx = featherPx,
            isBackground = standbyBackgroundRow,
            leaveMs = leaveMs?.toFloat(),
        )
    }

    private fun clearGlyphCache() {
        glyphCache.clear()
        glyphCacheVersion++
        resetResolvedGlyphSlots()
    }

    /** HDR 增益比变化时仅使 HDR Gainmap 失效，保留 SDR glyphBitmap 与 glowBitmap 供复用。 */
    private fun invalidateHdrGlyphsForRatioChange(newRatio: Float) {
        if (newRatio <= StandbyHdrWindowController.HEADROOM_EPSILON && glyphCache.isNotEmpty()) {
            for ((key, entry) in glyphCache.entries.toList()) {
                val oldHdr = entry.hdrGlyphBitmap
                if (oldHdr != null || entry.hdrRatio != 1f || entry.hdrAttemptedRatio != 1f) {
                    // 仅移除缓存引用而不调用 recycle()：上一帧 HWUI DisplayList 可能仍在 RenderThread 中引用旧位图，交由 GC 安全回收。
                    glyphCache[key] = CachedGlyph(
                        glyphBitmap = entry.glyphBitmap,
                        glyphOffsetLeft = entry.glyphOffsetLeft,
                        glyphOffsetTop = entry.glyphOffsetTop,
                        glyphLogicalWidth = entry.glyphLogicalWidth,
                        glyphLogicalHeight = entry.glyphLogicalHeight,
                        glowBitmap = entry.glowBitmap,
                        glowOffsetLeft = entry.glowOffsetLeft,
                        glowOffsetTop = entry.glowOffsetTop,
                        glowLogicalWidth = entry.glowLogicalWidth,
                        glowLogicalHeight = entry.glowLogicalHeight,
                        hdrGlyphBitmap = null,
                        hdrRatio = 1f,
                        hdrAttemptedRatio = 1f,
                    )
                }
            }
        }
        glyphCacheVersion++
        resetResolvedGlyphSlots()
    }

    private fun clearLiftGlyphCache() {
        liftGlyphCache.clear()
        liftGlyphCacheVersion++
        resetResolvedLiftSlots()
    }

    private fun resetClusterKeySlots() {
        for (lineKeys in clusterKeys) {
            for (wordKeys in lineKeys) {
                wordKeys.fill(null)
            }
        }
    }

    private fun resetResolvedGlyphSlots() {
        for (lineIdx in clusterGlyphs.indices) {
            val wordGlyphs = clusterGlyphs[lineIdx]
            val wordResolved = clusterGlyphResolved[lineIdx]
            for (wi in wordGlyphs.indices) {
                wordGlyphs[wi].fill(null)
                wordResolved[wi].fill(false)
            }
        }
    }

    private fun resetResolvedLiftSlots() {
        for (lineIdx in clusterLiftGlyphs.indices) {
            val wordGlyphs = clusterLiftGlyphs[lineIdx]
            val wordResolved = clusterLiftResolved[lineIdx]
            for (wi in wordGlyphs.indices) {
                wordGlyphs[wi].fill(null)
                wordResolved[wi].fill(false)
            }
        }
    }

    private fun invalidateMotionGlyphSlots() {
        cachedSlotPlan = null
        cachedSlotText = null
        cachedSlotLineCount = 0
        clusterSlices = emptyArray()
        clusterKeys = emptyArray()
        clusterGlyphs = emptyArray()
        clusterGlyphResolved = emptyArray()
        clusterLiftGlyphs = emptyArray()
        clusterLiftResolved = emptyArray()
    }

    private fun ensureMotionGlyphSlots(
        plan: AodWordMotion.AodWordMotionPlan,
        text: CharSequence,
        lineCount: Int,
        hdrRatio: Float,
    ) {
        val textSizeBits = paint.textSize.toRawBits()
        val typefaceHash = System.identityHashCode(paint.typeface)
        val fakeBold = paint.isFakeBoldText
        val skewXBits = paint.textSkewX.toRawBits()
        val letterSpacingBits = paint.letterSpacing.toRawBits()
        val fontFeatureSettings = paint.fontFeatureSettings
        val paintFlags = paint.flags

        if (cachedSlotPlan !== plan || cachedSlotText !== text || cachedSlotLineCount != lineCount) {
            val textLen = text.length
            clusterSlices = Array(lineCount) { line ->
                val words = plan.wordsForLine(line)
                Array(words.size) { wi ->
                    val clusters = words[wi].clusters
                    Array(clusters.size) { ci ->
                        val c = clusters[ci]
                        val s = c.charStart.coerceIn(0, textLen)
                        val e = c.charEnd.coerceIn(s, textLen)
                        if (e > s) text.subSequence(s, e).toString() else ""
                    }
                }
            }
            clusterKeys = Array(lineCount) { line ->
                val words = plan.wordsForLine(line)
                Array(words.size) { wi -> arrayOfNulls<GlyphCacheKey>(words[wi].clusters.size) }
            }
            clusterGlyphs = Array(lineCount) { line ->
                val words = plan.wordsForLine(line)
                Array(words.size) { wi -> arrayOfNulls<CachedGlyph>(words[wi].clusters.size) }
            }
            clusterGlyphResolved = Array(lineCount) { line ->
                val words = plan.wordsForLine(line)
                Array(words.size) { wi -> BooleanArray(words[wi].clusters.size) }
            }
            clusterLiftGlyphs = Array(lineCount) { line ->
                val words = plan.wordsForLine(line)
                Array(words.size) { wi -> arrayOfNulls<CachedLiftGlyph>(words[wi].clusters.size) }
            }
            clusterLiftResolved = Array(lineCount) { line ->
                val words = plan.wordsForLine(line)
                Array(words.size) { wi -> BooleanArray(words[wi].clusters.size) }
            }
            cachedSlotPlan = plan
            cachedSlotText = text
            cachedSlotLineCount = lineCount
            cachedSlotTextSizeBits = textSizeBits
            cachedSlotTypefaceHash = typefaceHash
            cachedSlotFakeBold = fakeBold
            cachedSlotSkewXBits = skewXBits
            cachedSlotLetterSpacingBits = letterSpacingBits
            cachedSlotFontFeatureSettings = fontFeatureSettings
            cachedSlotPaintFlags = paintFlags
            cachedSlotHdrRatio = hdrRatio
            cachedSlotGlyphVersion = glyphCacheVersion
            cachedSlotLiftVersion = liftGlyphCacheVersion
            return
        }

        val paintChanged = cachedSlotTextSizeBits != textSizeBits ||
            cachedSlotTypefaceHash != typefaceHash ||
            cachedSlotFakeBold != fakeBold ||
            cachedSlotSkewXBits != skewXBits ||
            cachedSlotLetterSpacingBits != letterSpacingBits ||
            cachedSlotFontFeatureSettings != fontFeatureSettings ||
            cachedSlotPaintFlags != paintFlags
        if (paintChanged) {
            cachedSlotTextSizeBits = textSizeBits
            cachedSlotTypefaceHash = typefaceHash
            cachedSlotFakeBold = fakeBold
            cachedSlotSkewXBits = skewXBits
            cachedSlotLetterSpacingBits = letterSpacingBits
            cachedSlotFontFeatureSettings = fontFeatureSettings
            cachedSlotPaintFlags = paintFlags
            cachedSlotHdrRatio = hdrRatio
            cachedSlotGlyphVersion = glyphCacheVersion
            cachedSlotLiftVersion = liftGlyphCacheVersion
            resetClusterKeySlots()
            resetResolvedGlyphSlots()
            resetResolvedLiftSlots()
            return
        }

        if (cachedSlotHdrRatio != hdrRatio || cachedSlotGlyphVersion != glyphCacheVersion) {
            cachedSlotHdrRatio = hdrRatio
            cachedSlotGlyphVersion = glyphCacheVersion
            resetResolvedGlyphSlots()
        }
        if (cachedSlotLiftVersion != liftGlyphCacheVersion) {
            cachedSlotLiftVersion = liftGlyphCacheVersion
            resetResolvedLiftSlots()
        }
    }

    private fun clusterKeyFor(line: Int, wordIndex: Int, clusterIndex: Int): GlyphCacheKey? {
        val slice = clusterSlices[line][wordIndex][clusterIndex]
        if (slice.isEmpty()) return null
        val existing = clusterKeys[line][wordIndex][clusterIndex]
        if (existing != null) return existing
        return GlyphCacheKey(
            text = slice,
            textSizeBits = cachedSlotTextSizeBits,
            typefaceHash = cachedSlotTypefaceHash,
            fakeBold = cachedSlotFakeBold,
            skewXBits = cachedSlotSkewXBits,
            letterSpacingBits = cachedSlotLetterSpacingBits,
            fontFeatureSettings = cachedSlotFontFeatureSettings,
            paintFlags = cachedSlotPaintFlags,
        ).also { clusterKeys[line][wordIndex][clusterIndex] = it }
    }

    private fun resolveClusterGlyph(
        line: Int,
        wordIndex: Int,
        clusterIndex: Int,
        cluster: AodWordMotion.MotionCluster,
        baselineOffsetFromPivotY: Float,
        wantHdrRatio: Float,
    ): CachedGlyph? {
        val resolvedArr = clusterGlyphResolved[line][wordIndex]
        val glyphArr = clusterGlyphs[line][wordIndex]
        if (resolvedArr[clusterIndex]) return glyphArr[clusterIndex]
        val key = clusterKeyFor(line, wordIndex, clusterIndex) ?: run {
            resolvedArr[clusterIndex] = true
            glyphArr[clusterIndex] = null
            return null
        }
        lastFrameGlyphMapLookupsForTest++
        val result = getOrRasterizeGlyph(
            slice = key.text,
            key = key,
            clusterCenterOffsetFromLeft = cluster.centerX - cluster.left,
            baselineOffsetFromPivotY = baselineOffsetFromPivotY,
            wantHdrRatio = wantHdrRatio,
        )
        glyphArr[clusterIndex] = result
        resolvedArr[clusterIndex] = true
        return result
    }

    private fun resolveClusterLiftGlyph(
        line: Int,
        wordIndex: Int,
        clusterIndex: Int,
    ): CachedLiftGlyph? {
        val resolvedArr = clusterLiftResolved[line][wordIndex]
        val glyphArr = clusterLiftGlyphs[line][wordIndex]
        if (resolvedArr[clusterIndex]) return glyphArr[clusterIndex]
        val key = clusterKeyFor(line, wordIndex, clusterIndex) ?: run {
            resolvedArr[clusterIndex] = true
            glyphArr[clusterIndex] = null
            return null
        }
        lastFrameGlyphMapLookupsForTest++
        val result = getOrRasterizeLiftGlyph(slice = key.text, key = key)
        glyphArr[clusterIndex] = result
        resolvedArr[clusterIndex] = true
        return result
    }

    private fun clearMotionPlan() {
        motionPlan = null
        motionPlanBuilt = false
        invalidateMotionGlyphSlots()
    }

    private fun clearMotionState() {
        val wasSettling = settling
        settling = false
        settleFromPositionMs = Double.NaN
        lastDrawnPositionMs = Double.NaN
        clearMotionPlan()
        if (wasSettling && syncWords == null && standbyWordHighlightHdr) {
            standbyWordHighlightHdr = false
        } else if (!standbyWordMotion || !standbyWordHighlightHdr) {
            clearGlyphCache()
        }
    }

    private fun buildHdrGlyphBitmap(glyphBitmap: Bitmap, hdrRatio: Float): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || hdrRatio <= 1.01f) {
            return null
        }
        var baseCopy: Bitmap? = null
        var gainmapBitmap: Bitmap? = null
        return try {
            val w = glyphBitmap.width
            val h = glyphBitmap.height
            baseCopy = glyphBitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return null
            gainmapBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            // 仅对字形主体不透明像素施加 HDR 增益；透明区保持 0（1.0x SDR）。
            // 经 SRC_IN 纯白滤色后 SRC_OVER 到纯黑底，与逐像素拷贝 alpha 到 RGB 位级等价且零 IntArray 分配。
            val gainCanvas = Canvas(gainmapBitmap)
            gainCanvas.drawColor(Color.BLACK)
            gainCanvas.drawBitmap(baseCopy, 0f, 0f, gainmapBlitPaint)
            val gainmap = Gainmap(gainmapBitmap).apply {
                setRatioMin(1f, 1f, 1f)
                setRatioMax(hdrRatio, hdrRatio, hdrRatio)
                setGamma(1f, 1f, 1f)
                setEpsilonSdr(0f, 0f, 0f)
                setEpsilonHdr(0f, 0f, 0f)
                setMinDisplayRatioForHdrTransition(1f)
                setDisplayRatioForFullHdr(hdrRatio)
            }
            baseCopy.gainmap = gainmap
            baseCopy
        } catch (_: Throwable) {
            baseCopy?.recycle()
            gainmapBitmap?.recycle()
            null
        }
    }

    private fun tintFilterFor(opaqueRgb: Int): PorterDuffColorFilter? {
        val rgb = opaqueRgb and 0x00FFFFFF
        if (rgb == 0x00FFFFFF) return null
        if (cachedTintRgb != rgb || cachedTintFilter == null) {
            cachedTintRgb = rgb
            cachedTintFilter = PorterDuffColorFilter(opaqueRgb, PorterDuff.Mode.SRC_IN)
        }
        return cachedTintFilter
    }

    private fun getOrRasterizeGlyph(
        text: CharSequence,
        start: Int,
        end: Int,
        clusterCenterOffsetFromLeft: Float,
        baselineOffsetFromPivotY: Float,
        wantHdrRatio: Float,
    ): CachedGlyph? {
        val slice = text.subSequence(start, end).toString()
        if (slice.isEmpty()) return null
        val key = GlyphCacheKey(
            text = slice,
            textSizeBits = paint.textSize.toRawBits(),
            typefaceHash = System.identityHashCode(paint.typeface),
            fakeBold = paint.isFakeBoldText,
            skewXBits = paint.textSkewX.toRawBits(),
            letterSpacingBits = paint.letterSpacing.toRawBits(),
            fontFeatureSettings = paint.fontFeatureSettings,
            paintFlags = paint.flags,
        )
        return getOrRasterizeGlyph(
            slice = slice,
            key = key,
            clusterCenterOffsetFromLeft = clusterCenterOffsetFromLeft,
            baselineOffsetFromPivotY = baselineOffsetFromPivotY,
            wantHdrRatio = wantHdrRatio,
        )
    }

    private fun getOrRasterizeGlyph(
        slice: String,
        key: GlyphCacheKey,
        clusterCenterOffsetFromLeft: Float,
        baselineOffsetFromPivotY: Float,
        wantHdrRatio: Float,
    ): CachedGlyph? {
        if (slice.isEmpty()) return null
        val existing = glyphCache[key]
        if (existing != null) {
            // 已尝试过同一 wantHdrRatio（含构造 Gainmap 失败返回 null 的情况）时直接命中缓存，避免逐帧重建位图。
            if (wantHdrRatio <= 1.01f || existing.hdrAttemptedRatio == wantHdrRatio) {
                return existing
            }
            val hdrBmp = buildHdrGlyphBitmap(existing.glyphBitmap, wantHdrRatio)
            // 不对 existing.hdrGlyphBitmap 同步 recycle()，避免上一帧硬件 DisplayList 尚未同步完成时踩到已回收位图。
            val updated = CachedGlyph(
                glyphBitmap = existing.glyphBitmap,
                glyphOffsetLeft = existing.glyphOffsetLeft,
                glyphOffsetTop = existing.glyphOffsetTop,
                glyphLogicalWidth = existing.glyphLogicalWidth,
                glyphLogicalHeight = existing.glyphLogicalHeight,
                glowBitmap = existing.glowBitmap,
                glowOffsetLeft = existing.glowOffsetLeft,
                glowOffsetTop = existing.glowOffsetTop,
                glowLogicalWidth = existing.glowLogicalWidth,
                glowLogicalHeight = existing.glowLogicalHeight,
                hdrGlyphBitmap = hdrBmp,
                hdrRatio = if (hdrBmp != null) wantHdrRatio else 1f,
                hdrAttemptedRatio = wantHdrRatio,
            )
            glyphCache[key] = updated
            return updated
        }
        return try {
            rasterPaint.set(paint)
            rasterPaint.clearShadowLayer()
            rasterPaint.shader = null
            rasterPaint.color = Color.WHITE
            rasterPaint.isAntiAlias = true
            rasterPaint.isSubpixelText = true
            rasterPaint.isLinearText = true
            rasterPaint.textSize = paint.textSize * GLYPH_CACHE_OVERSAMPLE
            rasterPaint.getTextBounds(slice, 0, slice.length, tmpBounds)
            val advancePx = rasterPaint.measureText(slice)
            val leftPx = minOf(0f, tmpBounds.left.toFloat()) - GLYPH_PAD_PX
            val rightPx = maxOf(advancePx, tmpBounds.right.toFloat()) + GLYPH_PAD_PX
            val topPx = tmpBounds.top.toFloat() - GLYPH_PAD_PX
            val bottomPx = tmpBounds.bottom.toFloat() + GLYPH_PAD_PX
            val bmpW = kotlin.math.ceil((rightPx - leftPx).toDouble()).toInt().coerceAtLeast(1)
            val bmpH = kotlin.math.ceil((bottomPx - topPx).toDouble()).toInt().coerceAtLeast(1)
            if (bmpW > MAX_GLYPH_DIM_PX || bmpH > MAX_GLYPH_DIM_PX) return null

            val glyphBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
            val glyphCanvas = Canvas(glyphBmp)
            glyphCanvas.drawText(slice, -leftPx, -topPx, rasterPaint)

            val glowPad = kotlin.math.ceil((glowRadiusPx * GLYPH_CACHE_OVERSAMPLE * 2.5f).toDouble()).toFloat()
            val glowW = kotlin.math.ceil((bmpW + glowPad * 2f).toDouble()).toInt().coerceAtLeast(1)
            val glowH = kotlin.math.ceil((bmpH + glowPad * 2f).toDouble()).toInt().coerceAtLeast(1)
            val glowBmp = if (glowW <= MAX_GLYPH_DIM_PX && glowH <= MAX_GLYPH_DIM_PX) {
                val bmp = Bitmap.createBitmap(glowW, glowH, Bitmap.Config.ARGB_8888)
                val c = Canvas(bmp)
                rasterPaint.maskFilter = BlurMaskFilter(
                    glowRadiusPx * GLYPH_CACHE_OVERSAMPLE,
                    BlurMaskFilter.Blur.NORMAL,
                )
                c.drawText(slice, glowPad - leftPx, glowPad - topPx, rasterPaint)
                rasterPaint.maskFilter = null
                bmp
            } else {
                null
            }
            val hdrBmp = if (wantHdrRatio > 1.01f) buildHdrGlyphBitmap(glyphBmp, wantHdrRatio) else null

            val invScale = 1f / GLYPH_CACHE_OVERSAMPLE
            val glyphOffsetLeft = leftPx * invScale - clusterCenterOffsetFromLeft
            val glyphOffsetTop = topPx * invScale + baselineOffsetFromPivotY
            val entry = CachedGlyph(
                glyphBitmap = glyphBmp,
                glyphOffsetLeft = glyphOffsetLeft,
                glyphOffsetTop = glyphOffsetTop,
                glyphLogicalWidth = bmpW * invScale,
                glyphLogicalHeight = bmpH * invScale,
                glowBitmap = glowBmp,
                glowOffsetLeft = (leftPx - glowPad) * invScale - clusterCenterOffsetFromLeft,
                glowOffsetTop = (topPx - glowPad) * invScale + baselineOffsetFromPivotY,
                glowLogicalWidth = glowW * invScale,
                glowLogicalHeight = glowH * invScale,
                hdrGlyphBitmap = hdrBmp,
                hdrRatio = if (hdrBmp != null) wantHdrRatio else 1f,
                hdrAttemptedRatio = if (wantHdrRatio > 1.01f) wantHdrRatio else 1f,
            )
            glyphCache[key] = entry
            entry
        } catch (_: OutOfMemoryError) {
            clearGlyphCache()
            null
        }
    }

    /** 仅光栅化普通上浮字形本体（1.0x 固定栅格，无柔光/HDR），配合浮点 `RectF` 双线性实现亚像素位移。 */
    private fun getOrRasterizeLiftGlyph(
        slice: String,
        key: GlyphCacheKey,
    ): CachedLiftGlyph? {
        if (slice.isEmpty()) return null
        liftGlyphCache[key]?.let { return it }
        return try {
            rasterPaint.set(paint)
            rasterPaint.clearShadowLayer()
            rasterPaint.shader = null
            rasterPaint.color = Color.WHITE
            rasterPaint.isAntiAlias = true
            rasterPaint.isSubpixelText = true
            rasterPaint.isLinearText = true
            rasterPaint.maskFilter = null
            rasterPaint.getTextBounds(slice, 0, slice.length, tmpBounds)
            val advancePx = rasterPaint.measureText(slice)
            val leftPx = kotlin.math.floor((minOf(0f, tmpBounds.left.toFloat()) - GLYPH_PAD_PX).toDouble()).toFloat()
            val rightPx = kotlin.math.ceil((maxOf(advancePx, tmpBounds.right.toFloat()) + GLYPH_PAD_PX).toDouble()).toFloat()
            val topPx = kotlin.math.floor((tmpBounds.top.toFloat() - GLYPH_PAD_PX).toDouble()).toFloat()
            val bottomPx = kotlin.math.ceil((tmpBounds.bottom.toFloat() + GLYPH_PAD_PX).toDouble()).toFloat()
            val bmpW = (rightPx - leftPx).toInt().coerceAtLeast(1)
            val bmpH = (bottomPx - topPx).toInt().coerceAtLeast(1)
            if (bmpW > MAX_GLYPH_DIM_PX || bmpH > MAX_GLYPH_DIM_PX) return null

            val glyphBmp = Bitmap.createBitmap(bmpW, bmpH, Bitmap.Config.ARGB_8888)
            val glyphCanvas = Canvas(glyphBmp)
            glyphCanvas.drawText(slice, -leftPx, -topPx, rasterPaint)
            val entry = CachedLiftGlyph(
                glyphBitmap = glyphBmp,
                offsetLeftFromClusterLeft = leftPx,
                offsetTopFromBaseline = topPx,
                logicalWidth = bmpW.toFloat(),
                logicalHeight = bmpH.toFloat(),
            )
            liftGlyphCache[key] = entry
            entry
        } catch (_: OutOfMemoryError) {
            clearLiftGlyphCache()
            null
        }
    }

    private fun sweepColorsArray(stops: Int): IntArray =
        if (stops in 1..MAX_CACHED_STOPS) {
            sweepColorsPool[stops] ?: IntArray(stops).also { sweepColorsPool[stops] = it }
        } else {
            IntArray(stops)
        }

    private fun sweepPositionsArray(stops: Int): FloatArray =
        if (stops in 1..MAX_CACHED_STOPS) {
            sweepPositionsPool[stops] ?: FloatArray(stops).also { sweepPositionsPool[stops] = it }
        } else {
            FloatArray(stops)
        }

    private fun drawProgress(
        canvas: Canvas,
        layout: Layout,
        fill: AodWordFill,
        positionMs: Double,
        motionFactor: Float,
        glowMotionFactor: Float = motionFactor,
    ) {
        val bright = currentTextColor
        dimPaint.set(paint)
        dimPaint.clearShadowLayer()
        dimPaint.color = withDimAlpha(bright)
        brightPaint.set(paint)
        brightPaint.clearShadowLayer()
        brightPaint.color = bright
        brightPaint.shader = null

        val text = layout.text
        val length = minOf(text.length, fill.length)
        val buffer = profileBuffer
        lastHdrDrawCallsForTest = 0
        val plan = motionPlan
        val motionAllowed = standbyWordMotion && (motionEligibleForBinding || settling)
        val useMotion = AodWordMotion.shouldUseMotion(motionAllowed, plan) &&
            plan != null &&
            plan.lineCount == layout.lineCount
        if (!useMotion) {
            for (line in 0 until layout.lineCount) {
                drawLineSweep(canvas, layout, fill, positionMs, line, text, length, buffer, bright, dimPaint, brightPaint)
            }
            return
        }
        drawAppleMusicMotion(canvas, layout, fill, plan, text, positionMs, bright, motionFactor, glowMotionFactor)
    }

    /**
     * 在每视觉行的含出血图层内以不透明 RGB 一次性绘制动效字形（-2dp 上浮、长音 5dp 柔光与 1.14x 放大），
     * 亮度与停顿/句尾/提前切行补满严格复用 [AodWordFill.profile] 作为唯一来源：
     * - 未唱沿用 `withDimAlpha(bright)`（40%），与邻近非当前行一致；
     * - 主唱已唱/补满达到 255；伴唱保持原色透明度及 `SRC_OVER` 等价透明度（已唱≈210、未唱≈76）；
     * - 仅通过单次 `DST_IN` 合成，不引入第二套 30dp 遮罩时序或扫描亮线；
     * - 局部 HDR `Gainmap` 同步采样 `fill.brightnessAt`，不超前于 SDR 亮度。
     */
    private fun drawAppleMusicMotion(
        canvas: Canvas,
        layout: Layout,
        fill: AodWordFill,
        plan: AodWordMotion.AodWordMotionPlan,
        text: CharSequence,
        positionMs: Double,
        bright: Int,
        motionFactor: Float,
        glowMotionFactor: Float = motionFactor,
    ) {
        val dimColor = withDimAlpha(bright)
        val opaqueRgb = (bright and 0x00FFFFFF) or 0xFF000000.toInt()
        brightPaint.set(paint)
        brightPaint.clearShadowLayer()
        brightPaint.shader = null
        brightPaint.color = opaqueRgb

        val textSize = brightPaint.textSize
        val fm = brightPaint.fontMetrics
        val pivotOffsetFromBaseline = (fm.ascent + fm.descent) * 0.5f
        val bleedH = glowRadiusPx * 2f + textSize * (AodWordMotion.SCALE_MAX - 1f) + 4f * density
        val bleedTop = glowRadiusPx * 2f + kotlin.math.abs(targetLiftPx) +
            kotlin.math.abs(fm.ascent) * (AodWordMotion.SCALE_MAX - 1f)
        val bleedBottom = glowRadiusPx * 2f +
            kotlin.math.abs(fm.descent) * (AodWordMotion.SCALE_MAX - 1f) + 4f * density
        val layoutWidth = layout.width.toFloat().coerceAtLeast(1f)
        val length = minOf(text.length, fill.length)
        val buffer = profileBuffer
        lastHdrDrawCallsForTest = 0
        lastFrameGlyphMapLookupsForTest = 0
        lastLineSaveLayerCountForTest = 0

        val hdrRatio = if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            standbyWordHighlightHdr &&
            !plan.isBackground &&
            canvas.isHardwareAccelerated &&
            standbyWordHighlightHdrRatio > 1.01f
        ) {
            standbyWordHighlightHdrRatio
        } else {
            1f
        }
        ensureMotionGlyphSlots(plan, text, layout.lineCount, hdrRatio)

        for (line in 0 until layout.lineCount) {
            val words = plan.wordsForLine(line)
            val lineStart = layout.getLineStart(line)
            val lineEnd = layout.getLineEnd(line)
            val lineLeft = layout.getLineLeft(line)
            val lineRight = layout.getLineRight(line)
            val lineTop = layout.getLineTop(line).toFloat()
            val lineBottom = layout.getLineBottom(line).toFloat()
            val baseline = layout.getLineBaseline(line).toFloat()

            val maskLeft = minOf(0f, lineLeft)
            val maskRight = maxOf(layoutWidth, lineRight)
            val layerLeft = maskLeft - bleedH
            val layerRight = maskRight + bleedH
            val layerTop = lineTop - bleedTop
            val layerBottom = lineBottom + bleedBottom

            val profileCount = fill.profile(lineStart, lineEnd.coerceAtMost(length), positionMs, buffer)
            var lit = false
            var full = profileCount > 0
            var idx = 1
            while (idx < profileCount) {
                if (buffer[idx] > 0.0) lit = true
                if (buffer[idx] < 1.0) full = false
                idx += 2
            }
            val fullMaskColor = AodWordMotion.compositeAlphaColor(bright, dimColor, 1.0)
            val unsungMaskColor = AodWordMotion.compositeAlphaColor(bright, dimColor, 0.0)
            val directFullOpaque = full && fullMaskColor == 0xFFFFFFFF.toInt()
            val wordCount = words.size
            val lineAlignment = resolveLineHorizontalAlignment(layout, line)
            val lineRtl = plan.isLineRtl(line)
            if (wordCount > lineShiftBuf.size) {
                lineLeftExpBuf = FloatArray(wordCount)
                lineRightExpBuf = FloatArray(wordCount)
                lineShiftBuf = FloatArray(wordCount)
                lineScaleDampBuf = FloatArray(wordCount)
                lineOrderBuf = IntArray(wordCount)
                lineEffLeftExpBuf = FloatArray(wordCount)
                lineEffRightExpBuf = FloatArray(wordCount)
                linePackShiftBuf = FloatArray(wordCount)
            }
            var hasHorizontalMotion = false
            if (wordCount > 0) {
                for (wi in 0 until wordCount) {
                    val w = words[wi]
                    if (!w.emphasized) {
                        lineLeftExpBuf[wi] = 0f
                        lineRightExpBuf[wi] = 0f
                    } else {
                        var scaledWidth = 0f
                        val cs = w.clusters
                        for (ci in cs.indices) {
                            val c = cs[ci]
                            val emp = AodWordMotion.emphasisAt(c.riseStartMs, c.fallStartMs, c.phaseDurationMs, positionMs) * motionFactor
                            scaledWidth += c.width * (1f + (w.peakScale - 1f) * emp)
                        }
                        val exp = ((scaledWidth - w.width) * 0.5f).coerceAtLeast(0f)
                        lineLeftExpBuf[wi] = exp
                        lineRightExpBuf[wi] = exp
                        if (exp > 0.01f) hasHorizontalMotion = true
                    }
                }
                AodWordMotion.computeLineWordHorizontalShifts(
                    words = words,
                    leftExpansions = lineLeftExpBuf,
                    rightExpansions = lineRightExpBuf,
                    lineLeft = lineLeft,
                    lineRight = lineRight,
                    availableLeft = maskLeft,
                    availableRight = maskRight,
                    alignment = lineAlignment,
                    outShifts = lineShiftBuf,
                    outScaleFactors = lineScaleDampBuf,
                    scratchOrder = lineOrderBuf,
                    scratchEffLeftExp = lineEffLeftExpBuf,
                    scratchEffRightExp = lineEffRightExpBuf,
                    scratchPackShift = linePackShiftBuf,
                )
                if (!hasHorizontalMotion) {
                    for (wi in 0 until wordCount) {
                        if (kotlin.math.abs(lineShiftBuf[wi]) > 0.01f) {
                            hasHorizontalMotion = true
                            break
                        }
                    }
                }
            }
            val canTryDirectFlatLine = !directFullOpaque &&
                !hasHorizontalMotion &&
                (!lit || (plan.isBackground && full))
            val uniformDirectLiftY = if (canTryDirectFlatLine) {
                if (wordCount == 0) {
                    0f
                } else {
                    resolveUniformDirectLineLiftY(
                        words = words,
                        requireZeroLift = !lit,
                        positionMs = positionMs,
                        isRtl = lineRtl,
                        motionFactor = motionFactor,
                        glowMotionFactor = glowMotionFactor,
                    )
                }
            } else {
                Float.NaN
            }
            if (!uniformDirectLiftY.isNaN()) {
                val targetMaskColor = if (!lit) unsungMaskColor else fullMaskColor
                val prevColor = brightPaint.color
                brightPaint.color = (targetMaskColor and 0xFF000000.toInt()) or (bright and 0x00FFFFFF)
                canvas.drawText(text, lineStart, lineEnd, lineLeft, baseline + uniformDirectLiftY, brightPaint)
                brightPaint.color = prevColor
                continue
            }

            val saveCount = if (directFullOpaque) -1 else {
                lastLineSaveLayerCountForTest++
                canvas.saveLayer(layerLeft, layerTop, layerRight, layerBottom, null)
            }
            val needShiftedMask = !directFullOpaque && lit && !full && wordCount > 0 && hasHorizontalMotion
            val maskCharLeft: FloatArray
            val maskCharRight: FloatArray
            if (needShiftedMask) {
                if (shiftedCharLeft.size < length) {
                    shiftedCharLeft = FloatArray(length)
                    shiftedCharRight = FloatArray(length)
                }
                val copyEnd = lineEnd.coerceAtMost(length)
                for (c in lineStart.coerceAtLeast(0) until copyEnd) {
                    shiftedCharLeft[c] = charLeft[c]
                    shiftedCharRight[c] = charRight[c]
                }
                maskCharLeft = shiftedCharLeft
                maskCharRight = shiftedCharRight
            } else {
                maskCharLeft = charLeft
                maskCharRight = charRight
            }
            if (words.isEmpty()) {
                canvas.drawText(text, lineStart, lineEnd, lineLeft, baseline, brightPaint)
            } else {
                for (wi in 0 until wordCount) {
                    drawMotionWordOpaque(
                        canvas = canvas,
                        text = text,
                        fill = fill,
                        positionMs = positionMs,
                        lineIndex = line,
                        wordIndex = wi,
                        word = words[wi],
                        isRtl = lineRtl,
                        baseline = baseline,
                        pivotOffsetFromBaseline = pivotOffsetFromBaseline,
                        opaqueRgb = opaqueRgb,
                        motionFactor = motionFactor,
                        glowMotionFactor = glowMotionFactor,
                        hdrRatio = hdrRatio,
                        wordShiftX = lineShiftBuf[wi],
                        scaleDamping = lineScaleDampBuf[wi],
                        outShiftedCharLeft = if (needShiftedMask) shiftedCharLeft else null,
                        outShiftedCharRight = if (needShiftedMask) shiftedCharRight else null,
                    )
                }
                if (needShiftedMask) {
                    for (wi in 1 until wordCount) {
                        val prevWord = words[wi - 1]
                        val nextWord = words[wi]
                        val gapStart = prevWord.charEnd
                        val gapEnd = nextWord.charStart.coerceAtMost(length)
                        if (gapStart in 1 until gapEnd && nextWord.charStart < length) {
                            val gapCount = gapEnd - gapStart
                            if (!lineRtl) {
                                val gapL = shiftedCharRight[gapStart - 1]
                                val gapR = maxOf(gapL, shiftedCharLeft[nextWord.charStart])
                                val step = (gapR - gapL) / gapCount
                                for (g in 0 until gapCount) {
                                    shiftedCharLeft[gapStart + g] = gapL + step * g
                                    shiftedCharRight[gapStart + g] = gapL + step * (g + 1)
                                }
                            } else {
                                val gapR = shiftedCharLeft[gapStart - 1]
                                val gapL = minOf(gapR, shiftedCharRight[nextWord.charStart])
                                val step = (gapR - gapL) / gapCount
                                for (g in 0 until gapCount) {
                                    shiftedCharRight[gapStart + g] = gapR - step * g
                                    shiftedCharLeft[gapStart + g] = gapR - step * (g + 1)
                                }
                            }
                        }
                    }
                }
            }
            if (!directFullOpaque) {
                when {
                    !lit -> {
                        maskPaint.shader = null
                        maskPaint.color = unsungMaskColor
                    }
                    full -> {
                        maskPaint.shader = null
                        maskPaint.color = fullMaskColor
                    }
                    else -> {
                        val stops = profileCount / 2
                        val colors = sweepColorsArray(stops)
                        val positions = sweepPositionsArray(stops)
                        val written = AodWordMotion.writeProfileMaskStops(
                            profileBuffer = buffer,
                            profileCount = profileCount,
                            lineStart = lineStart,
                            lineEnd = lineEnd,
                            textLength = length,
                            charLeft = maskCharLeft,
                            charRight = maskCharRight,
                            maskLeft = maskLeft,
                            maskRight = maskRight,
                            isRtl = lineRtl,
                            brightColor = bright,
                            dimColor = dimColor,
                            outColors = colors,
                            outPositions = positions,
                        )
                        if (written >= 2 && maskRight > maskLeft) {
                            maskPaint.color = Color.WHITE
                            maskPaint.shader = LinearGradient(
                                maskLeft,
                                0f,
                                maskRight,
                                0f,
                                colors,
                                positions,
                                Shader.TileMode.CLAMP,
                            )
                        } else {
                            maskPaint.shader = null
                            maskPaint.color = if (written == 1) colors[0] else unsungMaskColor
                        }
                    }
                }
                canvas.drawRect(layerLeft, layerTop, layerRight, layerBottom, maskPaint)
                maskPaint.shader = null
                maskPaint.color = Color.WHITE
                canvas.restoreToCount(saveCount)
            }

            // 在 saveLayer/DST_IN 之外直绘 Gainmap 局部 HDR 高光层，进度严格对齐同一 AodWordFill。
            if (hdrRatio > 1.01f && lit && words.isNotEmpty()) {
                for (wi in 0 until wordCount) {
                    val word = words[wi]
                    if (!word.emphasized && !word.hasClusterGlow) continue
                    drawEmphasizedHdrOverlay(
                        canvas = canvas,
                        fill = fill,
                        positionMs = positionMs,
                        lineIndex = line,
                        wordIndex = wi,
                        word = word,
                        isRtl = plan.isLineRtl(line),
                        baseline = baseline,
                        pivotOffsetFromBaseline = pivotOffsetFromBaseline,
                        motionFactor = motionFactor,
                        glowMotionFactor = glowMotionFactor,
                        hdrRatio = hdrRatio,
                        wordShiftX = lineShiftBuf[wi],
                        scaleDamping = lineScaleDampBuf[wi],
                    )
                }
            }
        }
    }

    /**
     * 判断该行是否可跳过离屏 `saveLayer + DST_IN` 直绘单次 `drawText`：
     * - `!lit`（整行未唱，`requireZeroLift = true`）：要求无缩放、无柔光且全部字形簇上浮偏移为 0；
     * - `isBackground && full`（伴唱满行）：要求无缩放、无柔光且全部字形簇共享同一垂直偏移（如均已稳态停在 `-2dp`）。
     * 若存在缩放、柔光或词间偏移不一致（过渡中或混排），返回 `Float.NaN` 以保留原 `saveLayer + DST_IN` 路径。
     */
    private fun resolveUniformDirectLineLiftY(
        words: List<AodWordMotion.MotionWord>,
        requireZeroLift: Boolean,
        positionMs: Double,
        isRtl: Boolean,
        motionFactor: Float,
        glowMotionFactor: Float,
    ): Float {
        var uniformLift = Float.NaN
        for (wi in words.indices) {
            val w = words[wi]
            val cs = w.clusters
            if (w.emphasized) {
                for (ci in cs.indices) {
                    val c = cs[ci]
                    if (AodWordMotion.emphasisAt(c.riseStartMs, c.fallStartMs, c.phaseDurationMs, positionMs) * motionFactor > 0.001f) {
                        return Float.NaN
                    }
                }
            }
            if (glowMotionFactor > 0.004f && w.glowRuns.isNotEmpty()) {
                for (run in w.glowRuns) {
                    val r0 = AodWordMotion.highlightSpatialFactor(run.beginMs, run.endMs, 0f, positionMs, isRtl, run.fadeStartMs, run.fadeEndMs)
                    val r25 = AodWordMotion.highlightSpatialFactor(run.beginMs, run.endMs, 0.25f, positionMs, isRtl, run.fadeStartMs, run.fadeEndMs)
                    val rMid = AodWordMotion.highlightSpatialFactor(run.beginMs, run.endMs, 0.5f, positionMs, isRtl, run.fadeStartMs, run.fadeEndMs)
                    val r75 = AodWordMotion.highlightSpatialFactor(run.beginMs, run.endMs, 0.75f, positionMs, isRtl, run.fadeStartMs, run.fadeEndMs)
                    val r1 = AodWordMotion.highlightSpatialFactor(run.beginMs, run.endMs, 1f, positionMs, isRtl, run.fadeStartMs, run.fadeEndMs)
                    if (maxOf(r0, r25, rMid, r75, r1) * glowMotionFactor > 0.004f) {
                        return Float.NaN
                    }
                }
            }
            for (ci in cs.indices) {
                val c = cs[ci]
                val lift = if (c.liftEnabled) {
                    AodWordMotion.liftAt(c.liftStartMs, positionMs, targetLiftPx) * motionFactor
                } else {
                    0f
                }
                if (requireZeroLift && kotlin.math.abs(lift) > 0.01f) {
                    return Float.NaN
                }
                if (uniformLift.isNaN()) {
                    uniformLift = lift
                } else if (kotlin.math.abs(lift - uniformLift) > 0.01f) {
                    return Float.NaN
                }
            }
        }
        return if (uniformLift.isNaN()) 0f else uniformLift
    }

    private fun resolveLineHorizontalAlignment(layout: Layout, line: Int): Int {
        val paraAlign = layout.getParagraphAlignment(line)
        val isRtl = layout.getParagraphDirection(line) == Layout.DIR_RIGHT_TO_LEFT
        return when (paraAlign) {
            Layout.Alignment.ALIGN_CENTER -> 0
            Layout.Alignment.ALIGN_OPPOSITE -> if (isRtl) -1 else 1
            else -> when (gravity and Gravity.HORIZONTAL_GRAVITY_MASK) {
                Gravity.CENTER_HORIZONTAL -> 0
                Gravity.RIGHT, Gravity.END -> 1
                else -> -1
            }
        }
    }

    /**
     * 在硬件窗口 `Canvas` 上直接按整词空间连续羽化进度与共用退光包络绘制 `Gainmap` 位图：
     * - 全未唱或退光结束：0 次绘制；
     * - 平坦区（全亮或整字几乎同亮度）：1 次 `drawBitmap` 零着色器分配快路径；
     * - 羽化或退光跨越字形内部：通过 `ComposeShader(BitmapShader(hdrBmp), LinearGradient, DST_IN)`
     *   在 GPU 单次 `drawRect` 内按逐物理像素连续调制 `DeferredGainmapShader` 扩展范围 HDR 输出
     *   （无 `saveLayer`、无离散竖条阶梯）；仅在着色器不可用时兜底退回不重叠切片。
     */
    private fun drawHdrBitmapWithSpatialSweep(
        canvas: Canvas,
        hdrBmp: Bitmap,
        hdrShader: BitmapShader?,
        fill: AodWordFill,
        positionMs: Double,
        charStart: Int,
        charEnd: Int,
        clusterDstLeft: Float,
        clusterDstRight: Float,
        runBeginMs: Float,
        runEndMs: Float,
        runFadeStartMs: Float,
        runFadeEndMs: Float,
        runDstLeft: Float,
        runDstRight: Float,
        isFirstInRun: Boolean,
        isLastInRun: Boolean,
        isRtl: Boolean,
        motionFactor: Float,
    ) {
        val advanceW = clusterDstRight - clusterDstLeft
        val span = (charEnd - charStart).toDouble()
        val runWidth = (runDstRight - runDstLeft).coerceAtLeast(0.5f)
        if (advanceW <= 0.5f || span <= 0.0 || motionFactor <= 0.004f) return

        fun alphaAtX(x: Float): Int {
            val clampedT = ((x - clusterDstLeft) / advanceW).coerceIn(0f, 1f).toDouble()
            val coord = if (isRtl) charEnd - clampedT * span else charStart + clampedT * span
            val b = fill.brightnessAt(coord, positionMs).toFloat().coerceIn(0f, 1f)
            val normInRun = ((x - runDstLeft) / runWidth).coerceIn(0f, 1f)
            val env = AodWordMotion.highlightSpatialFactor(
                beginMs = runBeginMs,
                endMs = runEndMs,
                normX = normInRun,
                positionMs = positionMs,
                isRtl = isRtl,
                fadeStartMs = runFadeStartMs,
                fadeEndMs = runFadeEndMs,
            ) * motionFactor
            return (255f * b * env).roundToInt().coerceIn(0, 255)
        }

        val clipMinX = if (isFirstInRun) minOf(glyphDstRect.left, clusterDstLeft) else clusterDstLeft
        val clipMaxX = if (isLastInRun) maxOf(glyphDstRect.right, clusterDstRight) else clusterDstRight
        val a0 = alphaAtX(clusterDstLeft)
        val a25 = alphaAtX(clusterDstLeft + advanceW * 0.25f)
        val aMid = alphaAtX(clusterDstLeft + advanceW * 0.5f)
        val a75 = alphaAtX(clusterDstLeft + advanceW * 0.75f)
        val a1 = alphaAtX(clusterDstRight)
        val aMin = minOf(a0, a25, aMid, a75, a1)
        val aMax = maxOf(a0, a25, aMid, a75, a1)
        if (aMax - aMin <= 1) {
            if (aMid <= 1) return
            hdrBitmapPaint.alpha = aMid
            if (isFirstInRun && isLastInRun) {
                canvas.drawBitmap(hdrBmp, null, glyphDstRect, hdrBitmapPaint)
            } else {
                canvas.save()
                canvas.clipRect(clipMinX, glyphDstRect.top, clipMaxX, glyphDstRect.bottom)
                canvas.drawBitmap(hdrBmp, null, glyphDstRect, hdrBitmapPaint)
                canvas.restore()
            }
            lastHdrDrawCallsForTest++
            return
        }

        val bw = hdrBmp.width.toFloat()
        val bh = hdrBmp.height.toFloat()
        if (
            hdrShader != null &&
            bw > 0f &&
            bh > 0f &&
            glyphDstRect.width() > 0.5f &&
            glyphDstRect.height() > 0.5f
        ) {
            var maxStopAlpha = 0
            for (i in 0 until HDR_GRADIENT_STOPS) {
                val x = clusterDstLeft + advanceW * hdrMaskPositions[i]
                val a = alphaAtX(x)
                if (a > maxStopAlpha) maxStopAlpha = a
                hdrMaskColors[i] = (a shl 24) or 0x00FFFFFF
            }
            if (maxStopAlpha <= 1) return
            val sx = glyphDstRect.width() / bw
            val sy = glyphDstRect.height() / bh
            val localGradLeft = (clusterDstLeft - glyphDstRect.left) / sx
            val localGradRight = (clusterDstRight - glyphDstRect.left) / sx
            if (localGradRight > localGradLeft + 0.001f) {
                val maskGradient = LinearGradient(
                    localGradLeft,
                    0f,
                    localGradRight,
                    0f,
                    hdrMaskColors,
                    hdrMaskPositions,
                    Shader.TileMode.CLAMP,
                )
                hdrShaderPaint.shader = ComposeShader(hdrShader, maskGradient, PorterDuff.Mode.DST_IN)
                canvas.save()
                if (!isFirstInRun || !isLastInRun) {
                    canvas.clipRect(clipMinX, glyphDstRect.top, clipMaxX, glyphDstRect.bottom)
                }
                canvas.translate(glyphDstRect.left, glyphDstRect.top)
                canvas.scale(sx, sy)
                canvas.drawRect(0f, 0f, bw, bh, hdrShaderPaint)
                hdrShaderPaint.shader = null
                canvas.restore()
                lastHdrDrawCallsForTest++
                return
            }
        }

        val sliceCount = resolveHdrFeatherSliceCount(
            advanceW = advanceW,
            density = density,
            a0 = a0,
            a25 = a25,
            aMid = aMid,
            a75 = a75,
            a1 = a1,
        )
        val step = advanceW / sliceCount
        val top = glyphDstRect.top
        val bottom = glyphDstRect.bottom

        var runLeft = clipMinX
        var runRight = clipMinX
        var runAlpha = -1
        var prevEdge = clipMinX

        fun flushRun() {
            if (runAlpha > 1 && runRight > runLeft + 0.01f) {
                canvas.save()
                canvas.clipRect(runLeft, top, runRight, bottom)
                hdrBitmapPaint.alpha = runAlpha
                canvas.drawBitmap(hdrBmp, null, glyphDstRect, hdrBitmapPaint)
                canvas.restore()
                lastHdrDrawCallsForTest++
            }
        }

        for (s in 0 until sliceCount) {
            val sLeft = if (s == 0) clipMinX else prevEdge
            val sRight = if (s == sliceCount - 1) {
                clipMaxX
            } else {
                kotlin.math.round((clusterDstLeft + (s + 1) * step).toDouble()).toFloat().coerceIn(sLeft, clipMaxX)
            }
            prevEdge = sRight
            if (sRight <= sLeft + 0.01f) continue
            val xMid = clusterDstLeft + (s + 0.5f) * step
            val a = alphaAtX(xMid)
            val sameRun = a == runAlpha ||
                (a in 2..254 && runAlpha in 2..254 && kotlin.math.abs(a - runAlpha) <= 1)
            if (sameRun) {
                runRight = sRight
            } else {
                flushRun()
                runLeft = sLeft
                runRight = sRight
                runAlpha = a
            }
        }
        flushRun()
    }

    private fun drawEmphasizedHdrOverlay(
        canvas: Canvas,
        fill: AodWordFill,
        positionMs: Double,
        lineIndex: Int,
        wordIndex: Int,
        word: AodWordMotion.MotionWord,
        isRtl: Boolean,
        baseline: Float,
        pivotOffsetFromBaseline: Float,
        motionFactor: Float,
        glowMotionFactor: Float = motionFactor,
        hdrRatio: Float,
        wordShiftX: Float = 0f,
        scaleDamping: Float = 1f,
    ) {
        val runs = word.glowRuns
        if (runs.isEmpty() || glowMotionFactor <= 0.004f) return
        val clusters = word.clusters
        val count = clusters.size
        val pivotY = baseline + pivotOffsetFromBaseline
        val baselineOffsetFromPivotY = -pivotOffsetFromBaseline

        if (!word.emphasized) {
            // 汉字长音柔光 HDR：沿每个 GlowRun 连续空间羽化扫入与左向右退光，不缩放、不平移居中。
            for (run in runs) {
                val r0 = AodWordMotion.highlightSpatialFactor(run.beginMs, run.endMs, 0f, positionMs, isRtl, run.fadeStartMs, run.fadeEndMs)
                val r25 = AodWordMotion.highlightSpatialFactor(run.beginMs, run.endMs, 0.25f, positionMs, isRtl, run.fadeStartMs, run.fadeEndMs)
                val rMid = AodWordMotion.highlightSpatialFactor(run.beginMs, run.endMs, 0.5f, positionMs, isRtl, run.fadeStartMs, run.fadeEndMs)
                val r75 = AodWordMotion.highlightSpatialFactor(run.beginMs, run.endMs, 0.75f, positionMs, isRtl, run.fadeStartMs, run.fadeEndMs)
                val r1 = AodWordMotion.highlightSpatialFactor(run.beginMs, run.endMs, 1f, positionMs, isRtl, run.fadeStartMs, run.fadeEndMs)
                if (maxOf(r0, r25, rMid, r75, r1) <= 0.004f) continue
                for (i in run.firstCluster..run.lastCluster) {
                    val cluster = clusters[i]
                    if (!cluster.glowEnabled) continue
                    val cached = resolveClusterGlyph(
                        line = lineIndex,
                        wordIndex = wordIndex,
                        clusterIndex = i,
                        cluster = cluster,
                        baselineOffsetFromPivotY = baselineOffsetFromPivotY,
                        wantHdrRatio = hdrRatio,
                    ) ?: continue
                    val hdrBmp = cached.hdrGlyphBitmap ?: continue
                    val lift = if (cluster.liftEnabled) {
                        AodWordMotion.liftAt(cluster.liftStartMs, positionMs, targetLiftPx) * motionFactor
                    } else {
                        0f
                    }
                    val dstCenterX = cluster.centerX + wordShiftX
                    val dstCenterY = pivotY + lift
                    val glyphLeft = dstCenterX + cached.glyphOffsetLeft
                    val glyphTop = dstCenterY + cached.glyphOffsetTop
                    glyphDstRect.set(
                        glyphLeft,
                        glyphTop,
                        glyphLeft + cached.glyphLogicalWidth,
                        glyphTop + cached.glyphLogicalHeight,
                    )
                    drawHdrBitmapWithSpatialSweep(
                        canvas = canvas,
                        hdrBmp = hdrBmp,
                        hdrShader = cached.hdrGlyphShader,
                        fill = fill,
                        positionMs = positionMs,
                        charStart = cluster.charStart,
                        charEnd = cluster.charEnd,
                        clusterDstLeft = cluster.left + wordShiftX,
                        clusterDstRight = cluster.right + wordShiftX,
                        runBeginMs = run.beginMs,
                        runEndMs = run.endMs,
                        runFadeStartMs = run.fadeStartMs,
                        runFadeEndMs = run.fadeEndMs,
                        runDstLeft = run.left + wordShiftX,
                        runDstRight = run.right + wordShiftX,
                        isFirstInRun = i == run.firstCluster,
                        isLastInRun = i == run.lastCluster,
                        isRtl = isRtl,
                        motionFactor = glowMotionFactor,
                    )
                }
            }
            return
        }

        if (clusterScaleBuf.size < count) {
            clusterScaleBuf = FloatArray(count)
            clusterDxBuf = FloatArray(count)
        }
        val scales = clusterScaleBuf
        val dx = clusterDxBuf
        for (i in 0 until count) {
            val c = clusters[i]
            val emphasis = AodWordMotion.emphasisAt(c.riseStartMs, c.fallStartMs, c.phaseDurationMs, positionMs) * motionFactor
            scales[i] = 1f + (word.peakScale - 1f) * emphasis * scaleDamping
        }
        AodWordMotion.computeCenteredOffsets(clusters, scales, word.centerX, dx)
        for (run in runs) {
            val r0 = AodWordMotion.highlightSpatialFactor(run.beginMs, run.endMs, 0f, positionMs, isRtl, run.fadeStartMs, run.fadeEndMs)
            val r25 = AodWordMotion.highlightSpatialFactor(run.beginMs, run.endMs, 0.25f, positionMs, isRtl, run.fadeStartMs, run.fadeEndMs)
            val rMid = AodWordMotion.highlightSpatialFactor(run.beginMs, run.endMs, 0.5f, positionMs, isRtl, run.fadeStartMs, run.fadeEndMs)
            val r75 = AodWordMotion.highlightSpatialFactor(run.beginMs, run.endMs, 0.75f, positionMs, isRtl, run.fadeStartMs, run.fadeEndMs)
            val r1 = AodWordMotion.highlightSpatialFactor(run.beginMs, run.endMs, 1f, positionMs, isRtl, run.fadeStartMs, run.fadeEndMs)
            if (maxOf(r0, r25, rMid, r75, r1) <= 0.004f) continue
            var runDstLeft = Float.POSITIVE_INFINITY
            var runDstRight = Float.NEGATIVE_INFINITY
            for (i in run.firstCluster..run.lastCluster) {
                val c = clusters[i]
                val cx = c.centerX + dx[i] + wordShiftX
                val hw = c.width * 0.5f * scales[i]
                if (cx - hw < runDstLeft) runDstLeft = cx - hw
                if (cx + hw > runDstRight) runDstRight = cx + hw
            }
            for (i in run.firstCluster..run.lastCluster) {
                val cluster = clusters[i]
                val cached = resolveClusterGlyph(
                    line = lineIndex,
                    wordIndex = wordIndex,
                    clusterIndex = i,
                    cluster = cluster,
                    baselineOffsetFromPivotY = baselineOffsetFromPivotY,
                    wantHdrRatio = hdrRatio,
                ) ?: continue
                val hdrBmp = cached.hdrGlyphBitmap ?: continue
                val scale = scales[i]
                val lift = if (cluster.liftEnabled) {
                    AodWordMotion.liftAt(cluster.liftStartMs, positionMs, targetLiftPx) * motionFactor
                } else {
                    0f
                }
                val dstCenterX = cluster.centerX + dx[i] + wordShiftX
                val dstCenterY = pivotY + lift
                val glyphLeft = dstCenterX + cached.glyphOffsetLeft * scale
                val glyphTop = dstCenterY + cached.glyphOffsetTop * scale
                glyphDstRect.set(
                    glyphLeft,
                    glyphTop,
                    glyphLeft + cached.glyphLogicalWidth * scale,
                    glyphTop + cached.glyphLogicalHeight * scale,
                )
                val halfScaledW = cluster.width * 0.5f * scale
                drawHdrBitmapWithSpatialSweep(
                    canvas = canvas,
                    hdrBmp = hdrBmp,
                    hdrShader = cached.hdrGlyphShader,
                    fill = fill,
                    positionMs = positionMs,
                    charStart = cluster.charStart,
                    charEnd = cluster.charEnd,
                    clusterDstLeft = dstCenterX - halfScaledW,
                    clusterDstRight = dstCenterX + halfScaledW,
                    runBeginMs = run.beginMs,
                    runEndMs = run.endMs,
                    runFadeStartMs = run.fadeStartMs,
                    runFadeEndMs = run.fadeEndMs,
                    runDstLeft = runDstLeft,
                    runDstRight = runDstRight,
                    isFirstInRun = i == run.firstCluster,
                    isLastInRun = i == run.lastCluster,
                    isRtl = isRtl,
                    motionFactor = glowMotionFactor,
                )
            }
        }
    }

    /**
     * 绘制词内某 [AodWordMotion.GlowRun] 的额外 SDR 柔光层（位于字形主体下方）：
     * - 平坦区（全亮或完全未亮）零 `saveLayer` 直绘；
     * - 入光/退光空间渐变区（含单汉字与宽 `'W'` 内部）在仅包裹该 run 柔光边界的小型 `saveLayer`
     *   上单次 `DST_IN` 连续梯度合成，无竖条切缝、无逐帧分配位图，且不影响已唱字形主体 `255` 亮度。
     */
    private fun drawRunSdrGlow(
        canvas: Canvas,
        fill: AodWordFill,
        positionMs: Double,
        lineIndex: Int,
        wordIndex: Int,
        run: AodWordMotion.GlowRun,
        clusters: Array<AodWordMotion.MotionCluster>,
        scales: FloatArray?,
        dx: FloatArray?,
        isRtl: Boolean,
        pivotY: Float,
        baselineOffsetFromPivotY: Float,
        liftMotionFactor: Float,
        glowMotionFactor: Float,
        hdrRatio: Float,
        wordShiftX: Float = 0f,
    ) {
        if (glowMotionFactor <= 0.004f) return
        val span = (run.charEnd - run.charStart).toDouble()
        fun sampleGlow(frac: Float): Float {
            val env = AodWordMotion.highlightSpatialFactor(
                run.beginMs,
                run.endMs,
                frac,
                positionMs,
                isRtl,
                run.fadeStartMs,
                run.fadeEndMs,
            ) * glowMotionFactor
            if (env <= 0.004f) return 0f
            val coord = if (isRtl) run.charEnd - frac * span else run.charStart + frac * span
            val b = fill.brightnessAt(coord, positionMs).toFloat().coerceIn(0f, 1f)
            return env * b
        }
        val g0 = sampleGlow(0f)
        val g25 = sampleGlow(0.25f)
        val gMid = sampleGlow(0.5f)
        val g75 = sampleGlow(0.75f)
        val g1 = sampleGlow(1f)
        val gMax = maxOf(g0, g25, gMid, g75, g1)
        if (gMax <= 0.004f) return
        val gMin = minOf(g0, g25, gMid, g75, g1)

        val isFlat = (gMax - gMin) <= 0.01f
        val flatAlpha = AodWordMotion.emphasisGlowAlpha(gMid, motionFactor = 1f)
        if (isFlat && flatAlpha < 1) return

        var runDstLeft = Float.POSITIVE_INFINITY
        var runDstRight = Float.NEGATIVE_INFINITY
        var glowBoundsLeft = Float.POSITIVE_INFINITY
        var glowBoundsTop = Float.POSITIVE_INFINITY
        var glowBoundsRight = Float.NEGATIVE_INFINITY
        var glowBoundsBottom = Float.NEGATIVE_INFINITY
        var anyGlow = false

        for (i in run.firstCluster..run.lastCluster) {
            val cluster = clusters[i]
            val scale = scales?.get(i) ?: 1f
            val offsetX = (dx?.get(i) ?: 0f) + wordShiftX
            val dstCenterX = cluster.centerX + offsetX
            val hw = cluster.width * 0.5f * scale
            if (dstCenterX - hw < runDstLeft) runDstLeft = dstCenterX - hw
            if (dstCenterX + hw > runDstRight) runDstRight = dstCenterX + hw
            val cached = resolveClusterGlyph(
                line = lineIndex,
                wordIndex = wordIndex,
                clusterIndex = i,
                cluster = cluster,
                baselineOffsetFromPivotY = baselineOffsetFromPivotY,
                wantHdrRatio = hdrRatio,
            ) ?: continue
            val glowBmp = cached.glowBitmap ?: continue
            val lift = if (cluster.liftEnabled) {
                AodWordMotion.liftAt(cluster.liftStartMs, positionMs, targetLiftPx) * liftMotionFactor
            } else {
                0f
            }
            val dstCenterY = pivotY + lift
            val gL = dstCenterX + cached.glowOffsetLeft * scale
            val gT = dstCenterY + cached.glowOffsetTop * scale
            val gR = gL + cached.glowLogicalWidth * scale
            val gB = gT + cached.glowLogicalHeight * scale
            if (gL < glowBoundsLeft) glowBoundsLeft = gL
            if (gT < glowBoundsTop) glowBoundsTop = gT
            if (gR > glowBoundsRight) glowBoundsRight = gR
            if (gB > glowBoundsBottom) glowBoundsBottom = gB
            anyGlow = true
        }
        if (!anyGlow || glowBoundsRight <= glowBoundsLeft || glowBoundsBottom <= glowBoundsTop) return

        val saveCount = if (isFlat) -1 else {
            canvas.saveLayer(glowBoundsLeft, glowBoundsTop, glowBoundsRight, glowBoundsBottom, null)
        }
        glowBitmapPaint.alpha = if (isFlat) flatAlpha else AodWordMotion.GLOW_PEAK_ALPHA.toInt()
        for (i in run.firstCluster..run.lastCluster) {
            val cluster = clusters[i]
            val cached = resolveClusterGlyph(
                line = lineIndex,
                wordIndex = wordIndex,
                clusterIndex = i,
                cluster = cluster,
                baselineOffsetFromPivotY = baselineOffsetFromPivotY,
                wantHdrRatio = hdrRatio,
            ) ?: continue
            val glowBmp = cached.glowBitmap ?: continue
            val scale = scales?.get(i) ?: 1f
            val offsetX = (dx?.get(i) ?: 0f) + wordShiftX
            val lift = if (cluster.liftEnabled) {
                AodWordMotion.liftAt(cluster.liftStartMs, positionMs, targetLiftPx) * liftMotionFactor
            } else {
                0f
            }
            val dstCenterX = cluster.centerX + offsetX
            val dstCenterY = pivotY + lift
            val gL = dstCenterX + cached.glowOffsetLeft * scale
            val gT = dstCenterY + cached.glowOffsetTop * scale
            glowDstRect.set(
                gL,
                gT,
                gL + cached.glowLogicalWidth * scale,
                gT + cached.glowLogicalHeight * scale,
            )
            canvas.drawBitmap(glowBmp, null, glowDstRect, glowBitmapPaint)
        }
        if (!isFlat) {
            val runW = (runDstRight - runDstLeft).coerceAtLeast(1f)
            val stops = GLOW_TRAIL_MASK_STOPS
            val colors = sweepColorsArray(stops)
            val positions = sweepPositionsArray(stops)
            for (s in 0 until stops) {
                val frac = s.toFloat() / (stops - 1)
                val alphaByte = (255f * sampleGlow(frac)).roundToInt().coerceIn(0, 255)
                colors[s] = (alphaByte shl 24) or 0x00FFFFFF
                positions[s] = frac
            }
            maskPaint.color = Color.WHITE
            maskPaint.shader = LinearGradient(
                runDstLeft,
                0f,
                runDstLeft + runW,
                0f,
                colors,
                positions,
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(glowBoundsLeft, glowBoundsTop, glowBoundsRight, glowBoundsBottom, maskPaint)
            maskPaint.shader = null
            maskPaint.color = Color.WHITE
            canvas.restoreToCount(saveCount)
        }
    }

    private fun drawMotionWordOpaque(
        canvas: Canvas,
        text: CharSequence,
        fill: AodWordFill,
        positionMs: Double,
        lineIndex: Int,
        wordIndex: Int,
        word: AodWordMotion.MotionWord,
        isRtl: Boolean,
        baseline: Float,
        pivotOffsetFromBaseline: Float,
        opaqueRgb: Int,
        motionFactor: Float,
        glowMotionFactor: Float = motionFactor,
        hdrRatio: Float,
        wordShiftX: Float = 0f,
        scaleDamping: Float = 1f,
        outShiftedCharLeft: FloatArray? = null,
        outShiftedCharRight: FloatArray? = null,
    ) {
        val clusters = word.clusters
        val count = clusters.size
        if (!word.emphasized) {
            if (outShiftedCharLeft != null && outShiftedCharRight != null && wordShiftX != 0f) {
                val end = word.charEnd.coerceAtMost(outShiftedCharLeft.size)
                for (c in word.charStart.coerceAtLeast(0) until end) {
                    outShiftedCharLeft[c] = charLeft[c] + wordShiftX
                    outShiftedCharRight[c] = charRight[c] + wordShiftX
                }
            }
            val pivotY = baseline + pivotOffsetFromBaseline
            val baselineOffsetFromPivotY = -pivotOffsetFromBaseline
            val colorFilter = tintFilterFor(opaqueRgb)
            bitmapPaint.colorFilter = colorFilter
            bitmapPaint.alpha = 255
            glowBitmapPaint.colorFilter = colorFilter
            // 先绘制所有连续长音字形簇的共用空间退光柔光层（位于字形主体下方）。
            for (run in word.glowRuns) {
                drawRunSdrGlow(
                    canvas = canvas,
                    fill = fill,
                    positionMs = positionMs,
                    lineIndex = lineIndex,
                    wordIndex = wordIndex,
                    run = run,
                    clusters = clusters,
                    scales = null,
                    dx = null,
                    isRtl = isRtl,
                    pivotY = pivotY,
                    baselineOffsetFromPivotY = baselineOffsetFromPivotY,
                    liftMotionFactor = motionFactor,
                    glowMotionFactor = glowMotionFactor,
                    hdrRatio = hdrRatio,
                    wordShiftX = wordShiftX,
                )
            }
            for (i in 0 until count) {
                val cluster = clusters[i]
                if (!cluster.liftEnabled && !cluster.glowEnabled) {
                    canvas.drawText(text, cluster.charStart, cluster.charEnd, cluster.left + wordShiftX, baseline, brightPaint)
                    continue
                }
                val lift = if (cluster.liftEnabled) {
                    AodWordMotion.liftAt(cluster.liftStartMs, positionMs, targetLiftPx) * motionFactor
                } else {
                    0f
                }
                if (cluster.glowEnabled) {
                    val cached = resolveClusterGlyph(
                        line = lineIndex,
                        wordIndex = wordIndex,
                        clusterIndex = i,
                        cluster = cluster,
                        baselineOffsetFromPivotY = baselineOffsetFromPivotY,
                        wantHdrRatio = hdrRatio,
                    )
                    if (cached != null) {
                        val dstCenterX = cluster.centerX + wordShiftX
                        val dstCenterY = pivotY + lift
                        val glyphLeft = dstCenterX + cached.glyphOffsetLeft
                        val glyphTop = dstCenterY + cached.glyphOffsetTop
                        glyphDstRect.set(
                            glyphLeft,
                            glyphTop,
                            glyphLeft + cached.glyphLogicalWidth,
                            glyphTop + cached.glyphLogicalHeight,
                        )
                        canvas.drawBitmap(cached.glyphBitmap, null, glyphDstRect, bitmapPaint)
                        continue
                    }
                    // 异常/超尺寸兜底。
                    val glowIntensity = AodWordMotion.glowIntensityAt(cluster, positionMs) * glowMotionFactor
                    val glowAlpha = AodWordMotion.emphasisGlowAlpha(glowIntensity, motionFactor = 1f)
                    canvas.save()
                    canvas.translate(wordShiftX, lift)
                    brightPaint.color = opaqueRgb
                    if (glowAlpha >= 1) {
                        brightPaint.setShadowLayer(
                            glowRadiusPx,
                            0f,
                            0f,
                            Color.argb(glowAlpha, 255, 255, 255),
                        )
                    }
                    canvas.drawText(text, cluster.charStart, cluster.charEnd, cluster.left, baseline, brightPaint)
                    if (glowAlpha >= 1) brightPaint.clearShadowLayer()
                    canvas.restore()
                    continue
                }
                // 普通上浮字形：1.0x 固定光栅 + 浮点 RectF 双线性，消除整数像素阶梯，且不分配柔光/HDR 图。
                val liftCached = resolveClusterLiftGlyph(
                    line = lineIndex,
                    wordIndex = wordIndex,
                    clusterIndex = i,
                )
                if (liftCached != null) {
                    val left = cluster.left + wordShiftX + liftCached.offsetLeftFromClusterLeft
                    val top = baseline + liftCached.offsetTopFromBaseline + lift
                    glyphDstRect.set(
                        left,
                        top,
                        left + liftCached.logicalWidth,
                        top + liftCached.logicalHeight,
                    )
                    canvas.drawBitmap(liftCached.glyphBitmap, null, glyphDstRect, bitmapPaint)
                } else {
                    canvas.save()
                    canvas.translate(wordShiftX, lift)
                    canvas.drawText(text, cluster.charStart, cluster.charEnd, cluster.left, baseline, brightPaint)
                    canvas.restore()
                }
            }
            return
        }
        if (clusterScaleBuf.size < count) {
            clusterScaleBuf = FloatArray(count)
            clusterDxBuf = FloatArray(count)
        }
        val scales = clusterScaleBuf
        val dx = clusterDxBuf
        for (i in 0 until count) {
            val cluster = clusters[i]
            val emphasis = AodWordMotion.emphasisAt(
                riseStartMs = cluster.riseStartMs,
                fallStartMs = cluster.fallStartMs,
                phaseDurationMs = cluster.phaseDurationMs,
                positionMs = positionMs,
            ) * motionFactor
            scales[i] = 1f + (word.peakScale - 1f) * emphasis * scaleDamping
        }
        AodWordMotion.computeCenteredOffsets(clusters, scales, word.centerX, dx)
        if (outShiftedCharLeft != null && outShiftedCharRight != null) {
            val limit = outShiftedCharLeft.size
            for (i in 0 until count) {
                val cluster = clusters[i]
                val cStart = cluster.charStart.coerceAtLeast(0)
                val cEnd = cluster.charEnd.coerceAtMost(limit)
                val span = cEnd - cStart
                if (span <= 0) continue
                val dstCenterX = cluster.centerX + dx[i] + wordShiftX
                val halfW = cluster.width * 0.5f * scales[i]
                val cLeft = dstCenterX - halfW
                val cRight = dstCenterX + halfW
                if (span == 1) {
                    outShiftedCharLeft[cStart] = cLeft
                    outShiftedCharRight[cStart] = cRight
                } else {
                    val step = (cRight - cLeft) / span
                    for (c in cStart until cEnd) {
                        val offset = if (isRtl) cEnd - 1 - c else c - cStart
                        outShiftedCharLeft[c] = cLeft + step * offset
                        outShiftedCharRight[c] = cLeft + step * (offset + 1)
                    }
                }
            }
        }
        val pivotY = baseline + pivotOffsetFromBaseline
        val baselineOffsetFromPivotY = -pivotOffsetFromBaseline
        val colorFilter = tintFilterFor(opaqueRgb)
        bitmapPaint.colorFilter = colorFilter
        bitmapPaint.alpha = 255
        glowBitmapPaint.colorFilter = colorFilter

        // 英文强化词与中文方案 A 词/成语同样使用共用空间退光柔光层。
        for (run in word.glowRuns) {
            drawRunSdrGlow(
                canvas = canvas,
                fill = fill,
                positionMs = positionMs,
                lineIndex = lineIndex,
                wordIndex = wordIndex,
                run = run,
                clusters = clusters,
                scales = scales,
                dx = dx,
                isRtl = isRtl,
                pivotY = pivotY,
                baselineOffsetFromPivotY = baselineOffsetFromPivotY,
                liftMotionFactor = motionFactor,
                glowMotionFactor = glowMotionFactor,
                hdrRatio = hdrRatio,
                wordShiftX = wordShiftX,
            )
        }

        for (i in 0 until count) {
            val cluster = clusters[i]
            val scale = scales[i]
            val lift = if (cluster.liftEnabled) {
                AodWordMotion.liftAt(cluster.liftStartMs, positionMs, targetLiftPx) * motionFactor
            } else {
                0f
            }
            val cached = resolveClusterGlyph(
                line = lineIndex,
                wordIndex = wordIndex,
                clusterIndex = i,
                cluster = cluster,
                baselineOffsetFromPivotY = baselineOffsetFromPivotY,
                wantHdrRatio = hdrRatio,
            )
            if (cached != null) {
                val dstCenterX = cluster.centerX + dx[i] + wordShiftX
                val dstCenterY = pivotY + lift
                val glyphLeft = dstCenterX + cached.glyphOffsetLeft * scale
                val glyphTop = dstCenterY + cached.glyphOffsetTop * scale
                glyphDstRect.set(
                    glyphLeft,
                    glyphTop,
                    glyphLeft + cached.glyphLogicalWidth * scale,
                    glyphTop + cached.glyphLogicalHeight * scale,
                )
                canvas.drawBitmap(cached.glyphBitmap, null, glyphDstRect, bitmapPaint)
            } else {
                // 异常/超尺寸兜底：回退至稳态垂直轴心 drawText。
                val glowIntensity = AodWordMotion.glowIntensityAt(cluster, positionMs) * glowMotionFactor
                val glowAlpha = AodWordMotion.emphasisGlowAlpha(glowIntensity, motionFactor = 1f)
                canvas.save()
                canvas.translate(dx[i] + wordShiftX, lift)
                if (scale != 1f) canvas.scale(scale, scale, cluster.centerX, pivotY)
                brightPaint.color = opaqueRgb
                if (glowAlpha >= 1) {
                    brightPaint.setShadowLayer(
                        glowRadiusPx,
                        0f,
                        0f,
                        Color.argb(glowAlpha, 255, 255, 255),
                    )
                }
                canvas.drawText(text, cluster.charStart, cluster.charEnd, cluster.left, baseline, brightPaint)
                if (glowAlpha >= 1) brightPaint.clearShadowLayer()
                canvas.restore()
            }
        }
    }

    private fun drawLineSweep(
        canvas: Canvas,
        layout: Layout,
        fill: AodWordFill,
        positionMs: Double,
        line: Int,
        text: CharSequence,
        length: Int,
        buffer: DoubleArray,
        bright: Int,
        dimPaint: TextPaint,
        brightPaint: TextPaint,
    ) {
        val start = layout.getLineStart(line)
        val end = layout.getLineEnd(line)
        val left = layout.getLineLeft(line)
        val baseline = layout.getLineBaseline(line).toFloat()
        canvas.drawText(text, start, end, left, baseline, dimPaint)
        val count = fill.profile(start, end.coerceAtMost(length), positionMs, buffer)
        if (count == 0) return
        var lit = false
        var full = true
        var i = 1
        while (i < count) {
            if (buffer[i] > 0.0) lit = true
            if (buffer[i] < 1.0) full = false
            i += 2
        }
        when {
            !lit -> Unit
            full -> canvas.drawText(text, start, end, left, baseline, brightPaint)
            else -> {
                val lineLeft = left
                val lineRight = layout.getLineRight(line)
                val width = lineRight - lineLeft
                if (width <= 0f) return
                val stops = count / 2
                val colors = sweepColorsArray(stops)
                val positions = sweepPositionsArray(stops)
                var previous = 0f
                for (stop in 0 until stops) {
                    val coord = buffer[stop * 2]
                    val index = coord.toInt().coerceIn(start, (end - 1).coerceAtLeast(start)).coerceAtMost(length - 1)
                    val fraction = (coord - index).coerceIn(0.0, 1.0).toFloat()
                    val x = charLeft[index] + (charRight[index] - charLeft[index]) * fraction
                    val position = ((x - lineLeft) / width).coerceIn(previous, 1f)
                    positions[stop] = position
                    previous = position
                    colors[stop] = AodWordFill.stopColor(bright, buffer[stop * 2 + 1])
                }
                brightPaint.color = AodWordFill.gradientPaintColor(bright)
                brightPaint.shader = LinearGradient(
                    lineLeft, 0f, lineRight, 0f, colors, positions, Shader.TileMode.CLAMP,
                )
                canvas.drawText(text, start, end, left, baseline, brightPaint)
                brightPaint.shader = null
                brightPaint.color = bright
            }
        }
    }

    internal companion object {
        /** 未唱部分相对已唱部分的亮度（锁屏 AOD 非当前句、翻译/发音与逐字未唱共用单一来源）。 */
        const val DIM_ALPHA_FACTOR = 0.4f

        /** 按未唱亮度比例缩放给定 ARGB 颜色的 alpha 通道。 */
        fun withDimAlpha(color: Int): Int {
            val alpha = ((color ushr 24) * DIM_ALPHA_FACTOR).toInt().coerceIn(0, 255)
            return (alpha shl 24) or (color and 0x00FFFFFF)
        }

        /** 柔边宽度，相对字号。 */
        private const val EDGE_WIDTH_FACTOR = 0.6f

        /** 切行回落时长复用 Standby 行切换过渡时长（单一来源）。 */
        private const val SETTLE_BACK_DURATION_MS = StandbyAodPolicy.VISUAL_TRANSITION_DURATION_MS

        /** 渐变停靠点复用数组池上限，覆盖常见局部扫光段且避免帧内分配。 */
        private const val MAX_CACHED_STOPS = 32

        /** 强化字形固定光栅缓存：按 1.25x 轻微超采样一次生成，避免缩放期逐帧重栅格化抖动。 */
        private const val GLYPH_CACHE_OVERSAMPLE = 1.25f
        private const val GLYPH_PAD_PX = 2f
        private const val MAX_CACHED_GLYPHS = 24
        private const val MAX_CACHED_LIFT_GLYPHS = 64
        private const val MAX_GLYPH_DIM_PX = 512

        /** 局部 HDR 连续 GPU 渐变遮罩采样停靠点数（17 点覆盖线性扫光拐点与五次退光曲线，误差 < 0.7/255）。 */
        internal const val HDR_GRADIENT_STOPS = 17

        /** 为含 Gainmap 的字形位图构造双线性过滤 BitmapShader（API 34+ 自动走 DeferredGainmapShader）。 */
        private fun createHdrGlyphShader(hdrBmp: Bitmap?): BitmapShader? {
            if (hdrBmp == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null
            return try {
                BitmapShader(hdrBmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                    filterMode = BitmapShader.FILTER_MODE_LINEAR
                }
            } catch (_: Throwable) {
                null
            }
        }

        /** 局部 HDR 兜底切片参数（仅当 BitmapShader 不可用时启用）。 */
        private const val HDR_FEATHER_SLICE_WIDTH_PX = 2f
        private const val HDR_FEATHER_SLICE_WIDTH_DP = 1.5f
        private const val MAX_HDR_FEATHER_SLICES = 36
        private const val HDR_SLICE_MIN_ALPHA_STEP = 2

        /**
         * 结合物理像素密度与单簇内 5 点亮度变化幅度确定 HDR 切片数：
         * - 避免 32–44sp 宽字在高 DPI 下被固定 16 片压成 8–10px 阶梯带；
         * - 同时在平缓退光/小变化区间按步长 ≤2（<0.8%）收敛切片数，避免无谓增加绘制调用。
         */
        internal fun resolveHdrFeatherSliceCount(
            advanceW: Float,
            density: Float,
            a0: Int,
            a25: Int,
            aMid: Int,
            a75: Int,
            a1: Int,
        ): Int {
            val safeDensity = if (density.isFinite() && density > 0f) density else 1f
            val targetSliceWidthPx = maxOf(
                HDR_FEATHER_SLICE_WIDTH_PX,
                safeDensity * HDR_FEATHER_SLICE_WIDTH_DP,
            )
            val spatialSlices = kotlin.math.ceil((advanceW / targetSliceWidthPx).toDouble()).toInt()
            val d0 = kotlin.math.abs(a25 - a0)
            val d1 = kotlin.math.abs(aMid - a25)
            val d2 = kotlin.math.abs(a75 - aMid)
            val d3 = kotlin.math.abs(a1 - a75)
            val totalVariation = d0 + d1 + d2 + d3
            val maxQuarterDelta = maxOf(d0, d1, d2, d3)
            val effectiveVariation = maxOf(totalVariation, maxQuarterDelta * 4)
            val alphaSlices = kotlin.math.ceil(effectiveVariation / HDR_SLICE_MIN_ALPHA_STEP.toDouble()).toInt()
            return minOf(spatialSlices, alphaSlices).coerceIn(2, MAX_HDR_FEATHER_SLICES)
        }
        /** SDR 额外柔光空间退光遮罩采样停靠点数（连续五次曲线，零竖条接缝）。 */
        private const val GLOW_TRAIL_MASK_STOPS = 9

        /** 小于 DRAW_WAKE_LOCK_TIMEOUT_MS（1s），保证播放期间锁不断档。 */
        private const val KEEP_ALIVE_INTERVAL_MS = 500L
    }
}
