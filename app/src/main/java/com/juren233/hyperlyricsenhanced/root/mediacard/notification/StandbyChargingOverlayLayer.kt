/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 横屏 Standby 正统 Apple MagSafe 纯净绿环自绘视图（方案 A）：
 * 零黑盘底衬、零廉价外圈荧光雾、零中心灯管白线，纯硬件加速且 `onDraw` 零分配。
 */
internal class StandbyChargingRingView(context: Context) : View(context) {

    private val ringBounds = RectF()
    private val boltPath = Path()

    private var frame: StandbyChargingFrame = StandbyChargingFrame.INACTIVE
    private var ringDiameterPx: Float = 0f
    private var backdropDiameterPx: Float = 0f
    private var ringStrokePx: Float = 0f
    private var boltSizePx: Float = 0f

    private var cachedShaderWidth: Int = -1
    private var cachedShaderHeight: Int = -1
    private var cachedRingDiameter: Float = -1f
    private var cachedRingStroke: Float = -1f
    private var cachedBoltSize: Float = -1f

    internal val backdropPaintForTest: Paint
        get() = backdropPaint
    internal val progressPaintForTest: Paint
        get() = progressPaint
    internal val boltPaintForTest: Paint
        get() = boltPaint
    internal val backdropDiameterPxForTest: Float
        get() = backdropDiameterPx

    private val backdropPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = StandbyChargingPolicy.COLOR_RING_BACKDROP_ARGB
    }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = StandbyChargingPolicy.COLOR_RING_TRACK_ARGB
    }
    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val boltPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = StandbyChargingPolicy.COLOR_BOLT_ARGB
    }

    fun updateGeometry(
        ringDiameterPx: Float,
        ringStrokePx: Float,
        boltSizePx: Float,
        backdropDiameterPx: Float = ringDiameterPx * StandbyChargingPolicy.RING_BACKDROP_DIAMETER_FRACTION,
    ) {
        val safeRing = ringDiameterPx.coerceAtLeast(1f)
        val safeBackdrop = backdropDiameterPx.coerceAtLeast(safeRing)
        val safeStroke = ringStrokePx.coerceAtLeast(1f)
        val safeBolt = boltSizePx.coerceAtLeast(1f)
        if (this.ringDiameterPx == safeRing &&
            this.backdropDiameterPx == safeBackdrop &&
            this.ringStrokePx == safeStroke &&
            this.boltSizePx == safeBolt
        ) {
            return
        }
        this.ringDiameterPx = safeRing
        this.backdropDiameterPx = safeBackdrop
        this.ringStrokePx = safeStroke
        this.boltSizePx = safeBolt
        invalidate()
    }

    fun applyFrame(frame: StandbyChargingFrame) {
        this.frame = frame
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!frame.active || width <= 0 || height <= 0) return

        val safeRing = ringDiameterPx.coerceAtLeast(minOf(width, height) * 0.5f)
        val backdropDiameter = backdropDiameterPx
            .takeIf { it > 0f }
            ?.coerceAtLeast(safeRing)
            ?: (safeRing * StandbyChargingPolicy.RING_BACKDROP_DIAMETER_FRACTION)
        val stroke = ringStrokePx.coerceAtLeast(safeRing * StandbyChargingPolicy.RING_STROKE_DIAMETER_FRACTION)
        val boltSize = boltSizePx.coerceAtLeast((safeRing - stroke * 2f) * StandbyChargingPolicy.BOLT_INNER_DIAMETER_FRACTION)

        val cx = width * 0.5f
        val cy = height * 0.5f
        val ringRadius = (safeRing - stroke) * 0.5f
        if (ringRadius <= 0.5f) return

        ensureShadersAndPaths(cx, cy, safeRing, ringRadius, stroke, boltSize)

        val ringAlpha = frame.ringAlpha.coerceIn(0f, 1f)
        if (ringAlpha <= 0.003f) return

        canvas.save()
        canvas.scale(frame.ringScale, frame.ringScale, cx, cy)

        // 1. 最底层：无阴影淡白色圆形遮罩
        backdropPaint.alpha = (Color.alpha(StandbyChargingPolicy.COLOR_RING_BACKDROP_ARGB) * ringAlpha)
            .roundToInt()
            .coerceIn(0, 255)
        canvas.drawCircle(cx, cy, backdropDiameter * 0.5f, backdropPaint)

        // 2. 中底层：清透纯净翡翠绿轨道底环
        trackPaint.strokeWidth = stroke
        trackPaint.alpha = (Color.alpha(StandbyChargingPolicy.COLOR_RING_TRACK_ARGB) * ringAlpha)
            .roundToInt()
            .coerceIn(0, 255)
        canvas.drawCircle(cx, cy, ringRadius, trackPaint)

        // 3. 中上层：纯净饱满 Apple 绿进度弧（零阴影，0% 前不画短桩，确保从 12 点位清晰扫起）
        val progress = frame.displayedProgress.coerceIn(0f, 1f)
        if (progress > 0.0005f) {
            val sweepAngle = (progress * 360f).coerceIn(0f, 360f)
            ringBounds.set(cx - ringRadius, cy - ringRadius, cx + ringRadius, cy + ringRadius)
            progressPaint.alpha = (255f * ringAlpha).roundToInt().coerceIn(0, 255)
            canvas.drawArc(ringBounds, -90f, sweepAngle, false, progressPaint)
        }

        // 4. 最顶层：零阴影正统流畅三阶贝塞尔 SF Symbols bolt.fill 闪电
        val bAlpha = frame.boltAlpha.coerceIn(0f, 1f)
        if (bAlpha > 0.003f) {
            canvas.save()
            canvas.scale(frame.boltScale, frame.boltScale, cx, cy)
            boltPaint.alpha = (255f * bAlpha).roundToInt().coerceIn(0, 255)
            canvas.drawPath(boltPath, boltPaint)
            canvas.restore()
        }

        canvas.restore()
    }

    private fun ensureShadersAndPaths(
        cx: Float,
        cy: Float,
        safeRing: Float,
        ringRadius: Float,
        stroke: Float,
        boltSize: Float,
    ) {
        val sizeChanged = cachedShaderWidth != width || cachedShaderHeight != height
        if (sizeChanged || cachedRingDiameter != safeRing || cachedRingStroke != stroke) {
            cachedShaderWidth = width
            cachedShaderHeight = height
            cachedRingDiameter = safeRing
            cachedRingStroke = stroke

            progressPaint.strokeWidth = stroke
            progressPaint.shader = LinearGradient(
                cx,
                cy - ringRadius,
                cx,
                cy + ringRadius,
                intArrayOf(
                    StandbyChargingPolicy.COLOR_RING_GRADIENT_TOP_ARGB,
                    StandbyChargingPolicy.COLOR_RING_GRADIENT_BOTTOM_ARGB,
                ),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP,
            )
        }

        if (sizeChanged || cachedBoltSize != boltSize || boltPath.isEmpty) {
            cachedBoltSize = boltSize
            rebuildAppleBoltPath(cx, cy, boltSize)
        }
    }

    /**
     * 严格还原方案 A 的 Apple SF Symbols `bolt.fill` 曲线轮廓（viewBox 100 × 140，居中于 `(50, 70)`），
     * 使用原生三阶贝塞尔圆润顶点，无尖角折线与额外 PathEffect 开销。
     */
    private fun rebuildAppleBoltPath(cx: Float, cy: Float, heightPx: Float) {
        val scale = heightPx / 140f
        fun sx(x: Float): Float = cx + (x - 50f) * scale
        fun sy(y: Float): Float = cy + (y - 70f) * scale

        boltPath.reset()
        boltPath.moveTo(sx(59.5f), sy(4.2f))
        boltPath.cubicTo(sx(62.6f), sy(0.4f), sx(68.4f), sy(3.1f), sx(67.2f), sy(7.8f))
        boltPath.lineTo(sx(54.4f), sy(55.0f))
        boltPath.lineTo(sx(88.2f), sy(55.0f))
        boltPath.cubicTo(sx(93.4f), sy(55.0f), sx(96.3f), sy(61.1f), sx(92.8f), sy(65.1f))
        boltPath.lineTo(sx(39.8f), sy(135.5f))
        boltPath.cubicTo(sx(36.7f), sy(139.4f), sx(30.8f), sy(136.6f), sx(32.1f), sy(131.9f))
        boltPath.lineTo(sx(45.2f), sy(84.8f))
        boltPath.lineTo(sx(11.8f), sy(84.8f))
        boltPath.cubicTo(sx(6.6f), sy(84.8f), sx(3.7f), sy(78.7f), sx(7.2f), sy(74.7f))
        boltPath.close()
    }
}

/**
 * 横屏 Standby 充电提醒画布（容纳物理全屏居中的纯净 MagSafe 绿环与下方双层 Apple 排版文案）。
 */
internal class StandbyChargingCanvas(context: Context) : ViewGroup(context) {

    private var lastLayout: StandbyChargingLayout? = null
    private var lastFrame: StandbyChargingFrame? = null

    val ringView = StandbyChargingRingView(context)
    val percentTextView = TextView(context).apply {
        typeface = runCatching {
            Typeface.create(Typeface.SANS_SERIF, 600, false)
        }.getOrElse {
            Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        fontFeatureSettings = "tnum"
        letterSpacing = -0.015f
        setTextColor(StandbyChargingPolicy.COLOR_PERCENT_TEXT_ARGB)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, StandbyChargingPolicy.PERCENT_TEXT_SIZE_SP)
        includeFontPadding = false
        maxLines = 1
        gravity = Gravity.CENTER
        val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
        setShadowLayer(
            5f * density,
            0f,
            1f * density,
            StandbyChargingPolicy.COLOR_STATUS_SHADOW_ARGB,
        )
    }
    val labelTextView = TextView(context).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        letterSpacing = 0.04f
        setTextColor(StandbyChargingPolicy.COLOR_LABEL_TEXT_ARGB)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, StandbyChargingPolicy.LABEL_TEXT_SIZE_SP)
        includeFontPadding = false
        maxLines = 1
        gravity = Gravity.CENTER
        val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
        setShadowLayer(
            3f * density,
            0f,
            0.8f * density,
            StandbyChargingPolicy.COLOR_STATUS_SHADOW_ARGB,
        )
    }

    /** 兼容既有测试属性引用：指向主百分比文本视图。 */
    val statusTextView: TextView
        get() = percentTextView

    private var cutoutInsets = StandbyLandscapeCutoutInsets(0, 0, 0, 0)

    init {
        clipChildren = false
        clipToPadding = false
        addView(ringView)
        addView(percentTextView)
        addView(labelTextView)
    }

    fun updateCutoutInsets(
        insets: StandbyLandscapeCutoutInsets,
        @Suppress("UNUSED_PARAMETER") requestRelayout: Boolean = true,
    ) {
        if (cutoutInsets == insets) return
        cutoutInsets = insets
        // 充电动画按物理整屏（含状态栏）居中，不因 cutoutInsets 偏移，但保留状态同步。
    }

    fun bindPayload(payload: StandbyChargingPayload) {
        if (percentTextView.text.toString() != payload.percentText) {
            percentTextView.text = payload.percentText
        }
        if (labelTextView.text.toString() != payload.labelText) {
            labelTextView.text = payload.labelText
        }
    }

    fun resolveLayoutMetrics(canvasWidth: Int, canvasHeight: Int): StandbyChargingLayout {
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val previewLayout = StandbyChargingPolicy.resolveLayout(
            canvasWidthPx = canvasWidth,
            canvasHeightPx = canvasHeight,
            density = density,
            cutoutInsets = cutoutInsets,
        )
        val measuredTextH = if (percentTextView.measuredHeight > 0 || labelTextView.measuredHeight > 0) {
            percentTextView.measuredHeight.toFloat() +
                previewLayout.labelGapPx +
                labelTextView.measuredHeight.toFloat()
        } else {
            null
        }
        return StandbyChargingPolicy.resolveLayout(
            canvasWidthPx = canvasWidth,
            canvasHeightPx = canvasHeight,
            density = density,
            cutoutInsets = cutoutInsets,
            estimatedTextHeightPx = measuredTextH,
        )
    }

    fun applyFrame(frame: StandbyChargingFrame) {
        lastFrame = frame
        if (!frame.active) {
            visibility = View.GONE
            return
        }
        if (visibility != View.VISIBLE) {
            visibility = View.VISIBLE
        }
        ringView.applyFrame(frame)
        applyTextTransform(percentTextView, frame)
        applyTextTransform(labelTextView, frame)
    }

    private fun applyTextTransform(view: TextView, frame: StandbyChargingFrame) {
        view.alpha = frame.textAlpha
        view.scaleX = frame.textScale
        view.scaleY = frame.textScale
        view.translationY = frame.textTranslationYPx
    }

    fun clearContent() {
        lastFrame = null
        percentTextView.text = ""
        labelTextView.text = ""
        ringView.applyFrame(StandbyChargingFrame.INACTIVE)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val totalW = MeasureSpec.getSize(widthMeasureSpec).coerceAtLeast(1)
        val totalH = MeasureSpec.getSize(heightMeasureSpec).coerceAtLeast(1)
        val density = resources.displayMetrics.density.coerceAtLeast(1f)
        val layout = StandbyChargingPolicy.resolveLayout(
            canvasWidthPx = totalW,
            canvasHeightPx = totalH,
            density = density,
            cutoutInsets = cutoutInsets,
        )
        percentTextView.setTextSize(TypedValue.COMPLEX_UNIT_SP, layout.percentTextSizeSp)
        percentTextView.measure(
            MeasureSpec.makeMeasureSpec(totalW, MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(totalH, MeasureSpec.AT_MOST),
        )
        labelTextView.setTextSize(TypedValue.COMPLEX_UNIT_SP, layout.labelTextSizeSp)
        labelTextView.measure(
            MeasureSpec.makeMeasureSpec(totalW, MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(totalH, MeasureSpec.AT_MOST),
        )
        val exactLayout = resolveLayoutMetrics(totalW, totalH)
        lastLayout = exactLayout
        ringView.updateGeometry(
            ringDiameterPx = exactLayout.ringDiameterPx,
            ringStrokePx = exactLayout.ringStrokePx,
            boltSizePx = exactLayout.boltSizePx,
            backdropDiameterPx = exactLayout.backdropDiameterPx,
        )
        val ringCanvasPx = ceil(exactLayout.backdropDiameterPx * 1.25f).toInt().coerceAtLeast(1)
        ringView.measure(
            MeasureSpec.makeMeasureSpec(ringCanvasPx, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(ringCanvasPx, MeasureSpec.EXACTLY),
        )
        setMeasuredDimension(totalW, totalH)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val totalW = (r - l).coerceAtLeast(1)
        val totalH = (b - t).coerceAtLeast(1)
        val layout = lastLayout ?: resolveLayoutMetrics(totalW, totalH).also { lastLayout = it }

        val ringCanvasHalf = ringView.measuredWidth / 2
        val cx = layout.ringCenterX.roundToInt()
        val cy = layout.ringCenterY.roundToInt()
        ringView.layout(
            cx - ringCanvasHalf,
            cy - ringCanvasHalf,
            cx + ringCanvasHalf,
            cy + ringCanvasHalf,
        )

        val percentW = percentTextView.measuredWidth.coerceAtLeast(0)
        val percentH = percentTextView.measuredHeight.coerceAtLeast(0)
        val percentLeft = (layout.ringCenterX - percentW * 0.5f).roundToInt()
        val percentTop = layout.textTopY.roundToInt()
        percentTextView.layout(percentLeft, percentTop, percentLeft + percentW, percentTop + percentH)
        percentTextView.pivotX = percentW * 0.5f
        percentTextView.pivotY = percentH * 0.5f

        val labelW = labelTextView.measuredWidth.coerceAtLeast(0)
        val labelH = labelTextView.measuredHeight.coerceAtLeast(0)
        val labelLeft = (layout.ringCenterX - labelW * 0.5f).roundToInt()
        val labelTop = (layout.textTopY + percentH + layout.labelGapPx).roundToInt()
        labelTextView.layout(labelLeft, labelTop, labelLeft + labelW, labelTop + labelH)
        labelTextView.pivotX = labelW * 0.5f
        labelTextView.pivotY = labelH * 0.5f
    }
}

/**
 * 竖屏根容器内旋转 90° 的 Standby MagSafe 充电覆盖层。
 */
internal class StandbyChargingLayer(context: Context) : FrameLayout(context) {

    private var lastFrame: StandbyChargingFrame = StandbyChargingFrame.INACTIVE

    val chargingCanvas = StandbyChargingCanvas(context)

    init {
        visibility = View.GONE
        clipChildren = false
        clipToPadding = false
        isClickable = false
        isFocusable = false
        addView(chargingCanvas, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun updateCutoutInsets(
        insets: StandbyLandscapeCutoutInsets,
        requestRelayout: Boolean = true,
    ) {
        chargingCanvas.updateCutoutInsets(insets, requestRelayout = requestRelayout)
    }

    fun bindPayload(payload: StandbyChargingPayload) {
        chargingCanvas.bindPayload(payload)
    }

    fun applyFrame(frame: StandbyChargingFrame) {
        lastFrame = frame
        chargingCanvas.applyFrame(frame)
        visibility = if (frame.active) View.VISIBLE else View.GONE
    }

    internal var resolveCanvasGeometry: ((Int, Int) -> StandbyCanvasGeometry)? = null

    fun resetAndHide() {
        lastFrame = StandbyChargingFrame.INACTIVE
        chargingCanvas.clearContent()
        visibility = View.GONE
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec).coerceAtLeast(1)
        val h = MeasureSpec.getSize(heightMeasureSpec).coerceAtLeast(1)
        val geometry = resolveCanvasGeometry?.invoke(w, h)
            ?: StandbyAodPolicy.resolveCanvasGeometry(w, h)
        chargingCanvas.measure(
            MeasureSpec.makeMeasureSpec(max(geometry.canvasWidth, 1), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(max(geometry.canvasHeight, 1), MeasureSpec.EXACTLY),
        )
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val w = (right - left).coerceAtLeast(1)
        val h = (bottom - top).coerceAtLeast(1)
        val geometry = resolveCanvasGeometry?.invoke(w, h)
            ?: StandbyAodPolicy.resolveCanvasGeometry(w, h)
        val ox = geometry.offsetX.roundToInt()
        val oy = geometry.offsetY.roundToInt()
        chargingCanvas.layout(
            ox,
            oy,
            ox + geometry.canvasWidth,
            oy + geometry.canvasHeight,
        )
        chargingCanvas.pivotX = geometry.pivotX
        chargingCanvas.pivotY = geometry.pivotY
        chargingCanvas.rotation = geometry.rotationDegrees
    }
}
