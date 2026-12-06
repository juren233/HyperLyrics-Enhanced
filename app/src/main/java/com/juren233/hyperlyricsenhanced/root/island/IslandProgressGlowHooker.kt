package com.juren233.hyperlyricsenhanced.root.island

import com.juren233.hyperlyricsenhanced.root.reload.SystemUiHookLifetime
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import com.juren233.hyperlyricsenhanced.common.IslandSystemColors
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.root.SystemUiEnhancementGate
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger
import io.github.libxposed.api.XposedInterface.Chain
import io.github.libxposed.api.XposedInterface.Hooker
import io.github.libxposed.api.XposedModule
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.roundToInt

internal object IslandProgressGlowHooker {
    private const val TAG = "IslandProgressGlowHooker"
    private const val BACKGROUND_VIEW_CLASS =
        "miui.systemui.dynamicisland.DynamicIslandBackgroundView"

    private val stateByBackgroundView = WeakHashMap<View, ProgressState>()
    private val hookedClassLoaders = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<ClassLoader, Boolean>())
    )

    @Volatile
    private var module: XposedModule? = null

    @Volatile
    private var loggedFirstDraw = false

    fun initialize(module: XposedModule) {
        this.module = module
    }

    fun hook(module: XposedModule, classLoader: ClassLoader) {
        initialize(module)
        if (!hookedClassLoaders.add(classLoader)) return

        try {
            val backgroundClass = classLoader.loadClass(BACKGROUND_VIEW_CLASS)
            val onDrawMethod = backgroundClass.declaredMethods.firstOrNull {
                it.name == "onDraw" &&
                    it.parameterTypes.contentEquals(arrayOf(Canvas::class.java))
            } ?: throw NoSuchMethodException("$BACKGROUND_VIEW_CLASS.onDraw")
            onDrawMethod.isAccessible = true
            module.deoptimize(onDrawMethod)
            module.hook(onDrawMethod).intercept(BackgroundDrawHook())
            HookLogger.i(TAG, "边缘光效进度条 Hook 已初始化")
        } catch (e: Throwable) {
            hookedClassLoaders.remove(classLoader)
            throw e
        }
    }

    fun adoptBackgroundHook(backgroundClass: Class<*>) {
        backgroundClass.classLoader?.let { hookedClassLoaders.add(it) }
    }

    fun setMediaProgress(
        backgroundView: View,
        fraction: Float,
        progressColors: IntArray,
        trackColor: Int,
        progressStyle: Int
    ) {
        val state = synchronized(stateByBackgroundView) {
            stateByBackgroundView[backgroundView] ?: ProgressState(backgroundView).also {
                stateByBackgroundView[backgroundView] = it
            }
        }
        if (state.update(fraction, progressColors, trackColor, progressStyle)) {
            backgroundView.invalidate()
        }
    }

    fun clearMediaProgress(backgroundView: View) {
        val removed = synchronized(stateByBackgroundView) {
            stateByBackgroundView.remove(backgroundView) != null
        }
        if (removed) backgroundView.invalidate()
    }

    fun clearAllMediaProgress() {
        val views = synchronized(stateByBackgroundView) {
            stateByBackgroundView.keys.toList().also { stateByBackgroundView.clear() }
        }
        views.forEach(View::invalidate)
    }

    class BackgroundDrawHook : Hooker {
        override fun intercept(chain: Chain): Any? {
            if (SystemUiHookLifetime.retired) return chain.proceed()
            val result = chain.proceed()
            if (!SystemUiEnhancementGate.isEnabled()) return result
            val backgroundView = chain.thisObject as? View ?: return result
            val canvas = chain.args.firstOrNull() as? Canvas ?: return result
            val state = synchronized(stateByBackgroundView) {
                stateByBackgroundView[backgroundView]
            } ?: return result

            state.draw(canvas)
            if (!loggedFirstDraw) {
                synchronized(IslandProgressGlowHooker) {
                    if (!loggedFirstDraw) {
                        loggedFirstDraw = true
                        HookLogger.d(
                            TAG,
                            "首次绘制边缘光效进度: progress=${state.fraction}, " +
                                "view=${backgroundView.javaClass.name}"
                        )
                    }
                }
            }
            return result
        }
    }

    private class ProgressState(backgroundView: View) {
        private val backgroundViewRef = WeakReference(backgroundView)
        private val actualLeft = findGetter(backgroundView, "getActualLeft")
        private val actualTop = findGetter(backgroundView, "getActualTop")
        private val actualRight = findGetter(backgroundView, "getActualWidth")
        private val actualBottom = findGetter(backgroundView, "getActualHeight")
        private val strokeWidth = findGetter(backgroundView, "getStokeWidth")

        private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val trackPath = Path()
        private val progressPath = Path()
        private val topRightArc = RectF()
        private val bottomRightArc = RectF()
        private val bottomLeftArc = RectF()
        private val topLeftArc = RectF()
        private val pathMeasure = PathMeasure()
        private val islandRadius = resolveIslandRadius(backgroundView)
        private var trackLeft = Float.NaN
        private var trackTop = Float.NaN
        private var trackRight = Float.NaN
        private var trackBottom = Float.NaN
        private var trackRadius = Float.NaN
        private var trackLength = 0f
        private var trackVersion = 0
        private var progressPathTrackVersion = -1
        private var progressPathFraction = Float.NaN
        private var progressPathStyle = Int.MIN_VALUE

        var initialized: Boolean = false

        @Volatile
        var fraction: Float = 0f

        @Volatile
        var progressColors: IntArray = intArrayOf(DEFAULT_PROGRESS_COLOR)

        @Volatile
        var trackColor: Int = DEFAULT_TRACK_COLOR

        @Volatile
        var progressStyle: Int = RootConstants.DEFAULT_HOOK_ISLAND_PROGRESS_STYLE

        private var progressShader: LinearGradient? = null
        private var shaderLeft = Float.NaN
        private var shaderRight = Float.NaN
        private var shaderSourceColors: IntArray? = null

        fun update(
            fraction: Float,
            progressColors: IntArray,
            trackColor: Int,
            progressStyle: Int,
        ): Boolean {
            val normalized = fraction.coerceIn(0f, 1f)
            synchronized(this) {
                val quantized = quantizeFraction(normalized)
                val sourceColors = progressColors.takeIf { it.isNotEmpty() }
                val colorsChanged = if (sourceColors == null) {
                    this.progressColors.size != 1 || this.progressColors[0] != DEFAULT_PROGRESS_COLOR
                } else {
                    !this.progressColors.contentEquals(sourceColors)
                }
                if (
                    initialized &&
                    this.fraction == quantized &&
                    !colorsChanged &&
                    this.trackColor == trackColor &&
                    this.progressStyle == progressStyle
                ) {
                    return false
                }
                initialized = true
                this.fraction = quantized
                if (colorsChanged) {
                    this.progressColors = sourceColors?.copyOf() ?: intArrayOf(DEFAULT_PROGRESS_COLOR)
                }
                this.trackColor = trackColor
                this.progressStyle = progressStyle
                return true
            }
        }

        private fun quantizeFraction(fraction: Float): Float {
            val length = trackLength
            if (length <= 0f) return fraction
            val pixels = (fraction * length).roundToInt().coerceAtMost(length.toInt())
            return pixels.toFloat() / length
        }

        fun draw(canvas: Canvas) {
            val nativeStroke = (strokeWidth.invokeInt() ?: return).toFloat()
            val left = (actualLeft.invokeInt() ?: return).toFloat()
            val top = (actualTop.invokeInt() ?: return).toFloat()
            val right = (actualRight.invokeInt() ?: return).toFloat()
            val bottom = (actualBottom.invokeInt() ?: return).toFloat()
            if (right <= left || bottom <= top || nativeStroke <= 0f) return

            val drawStroke = (nativeStroke * STROKE_WIDTH_RATIO).coerceAtLeast(1f)
            val halfStroke = drawStroke / 2f
            val pathLeft = left - halfStroke + EDGE_OVERLAP_PX
            val pathTop = top - halfStroke + EDGE_OVERLAP_PX
            val pathRight = right + halfStroke - EDGE_OVERLAP_PX
            val pathBottom = bottom + halfStroke - EDGE_OVERLAP_PX
            val radius = (islandRadius + halfStroke - EDGE_OVERLAP_PX).coerceAtMost(
                minOf(pathRight - pathLeft, pathBottom - pathTop) / 2f
            )
            updateTrackPath(pathLeft, pathTop, pathRight, pathBottom, radius)

            trackPaint.strokeWidth = drawStroke
            trackPaint.color = trackColor
            progressPaint.strokeWidth = drawStroke
            updateProgressPaint(pathLeft, pathRight)
            progressPaint.alpha = PROGRESS_ALPHA

            canvas.drawPath(trackPath, trackPaint)
            val currentFraction = fraction
            if (currentFraction <= 0f) return
            if (currentFraction >= 1f) {
                canvas.drawPath(trackPath, progressPaint)
                return
            }

            updateProgressPath(currentFraction, progressStyle)
            canvas.drawPath(progressPath, progressPaint)
        }

        private fun updateTrackPath(
            left: Float,
            top: Float,
            right: Float,
            bottom: Float,
            radius: Float
        ) {
            if (
                trackLeft == left && trackTop == top && trackRight == right &&
                trackBottom == bottom && trackRadius == radius
            ) {
                return
            }
            trackLeft = left
            trackTop = top
            trackRight = right
            trackBottom = bottom
            trackRadius = radius

            val centerX = (left + right) / 2f
            trackPath.reset()
            trackPath.moveTo(centerX, top)
            trackPath.lineTo(right - radius, top)
            topRightArc.set(right - radius * 2f, top, right, top + radius * 2f)
            trackPath.arcTo(topRightArc, -90f, 90f, false)
            trackPath.lineTo(right, bottom - radius)
            bottomRightArc.set(
                right - radius * 2f,
                bottom - radius * 2f,
                right,
                bottom
            )
            trackPath.arcTo(bottomRightArc, 0f, 90f, false)
            trackPath.lineTo(left + radius, bottom)
            bottomLeftArc.set(left, bottom - radius * 2f, left + radius * 2f, bottom)
            trackPath.arcTo(bottomLeftArc, 90f, 90f, false)
            trackPath.lineTo(left, top + radius)
            topLeftArc.set(left, top, left + radius * 2f, top + radius * 2f)
            trackPath.arcTo(topLeftArc, 180f, 90f, false)
            trackPath.close()
            pathMeasure.setPath(trackPath, false)
            trackLength = pathMeasure.length
            trackVersion++
        }

        private fun updateProgressPath(fraction: Float, style: Int) {
            if (
                progressPathTrackVersion == trackVersion &&
                progressPathFraction == fraction &&
                progressPathStyle == style
            ) {
                return
            }
            progressPathTrackVersion = trackVersion
            progressPathFraction = fraction
            progressPathStyle = style
            progressPath.reset()
            when (style) {
                RootConstants.ISLAND_PROGRESS_STYLE_LEFT_BIDIRECTIONAL -> {
                    appendBidirectionalSegment(LEFT_START_FRACTION, fraction)
                }
                RootConstants.ISLAND_PROGRESS_STYLE_TOP_BIDIRECTIONAL -> {
                    appendBidirectionalSegment(TOP_START_FRACTION, fraction)
                }
                RootConstants.ISLAND_PROGRESS_STYLE_BOTTOM_BIDIRECTIONAL -> {
                    appendBidirectionalSegment(BOTTOM_START_FRACTION, fraction)
                }
                RootConstants.ISLAND_PROGRESS_STYLE_RIGHT_BIDIRECTIONAL -> {
                    appendBidirectionalSegment(RIGHT_START_FRACTION, fraction)
                }
                else -> {
                    appendWrappedSegment(
                        startDistance = trackLength * startFraction(style),
                        segmentLength = trackLength * fraction
                    )
                }
            }
        }

        private fun appendBidirectionalSegment(startFraction: Float, fraction: Float) {
            val branchLength = trackLength * 0.5f * fraction
            appendWrappedSegment(
                startDistance = trackLength * startFraction - branchLength,
                segmentLength = branchLength * 2f
            )
        }

        private fun updateProgressPaint(pathLeft: Float, pathRight: Float) {
            val sourceColors = progressColors
            if (sourceColors.size <= 1) {
                progressPaint.shader = null
                progressPaint.color = sourceColors.firstOrNull() ?: DEFAULT_PROGRESS_COLOR
                shaderSourceColors = sourceColors
                return
            }

            if (
                progressShader == null ||
                shaderLeft != pathLeft ||
                shaderRight != pathRight ||
                shaderSourceColors !== sourceColors
            ) {
                val positions = FloatArray(sourceColors.size) { index ->
                    index.toFloat() / (sourceColors.size - 1)
                }
                progressShader = LinearGradient(
                    pathLeft,
                    0f,
                    pathRight,
                    0f,
                    sourceColors,
                    positions,
                    Shader.TileMode.CLAMP
                )
                shaderLeft = pathLeft
                shaderRight = pathRight
                shaderSourceColors = sourceColors
            }
            progressPaint.color = Color.WHITE
            progressPaint.shader = progressShader
        }

        private fun Method.invokeInt(): Int? {
            val backgroundView = backgroundViewRef.get() ?: return null
            return runCatching { invoke(backgroundView) as? Int }.getOrNull()
        }

        private fun findGetter(view: View, name: String): Method {
            return IslandReflect.noArgMethod(view.javaClass, name)
                ?: throw NoSuchMethodException("${view.javaClass.name}.$name")
        }

        private fun resolveIslandRadius(view: View): Float {
            val resourceId = runCatching {
                view.javaClass.classLoader
                    ?.loadClass(ISLAND_DIMEN_CLASS)
                    ?.getDeclaredField(ISLAND_RADIUS_FIELD)
                    ?.getInt(null)
            }.getOrNull()
            return resourceId
                ?.takeIf { it != 0 }
                ?.let { view.resources.getDimension(it) }
                ?: DEFAULT_ISLAND_RADIUS_DP * view.resources.displayMetrics.density
        }

        private fun appendWrappedSegment(startDistance: Float, segmentLength: Float) {
            val pathLength = pathMeasure.length
            if (pathLength <= 0f || segmentLength <= 0f) return

            val normalizedStart = ((startDistance % pathLength) + pathLength) % pathLength
            val clampedLength = segmentLength.coerceAtMost(pathLength)
            val endDistance = normalizedStart + clampedLength
            if (endDistance <= pathLength) {
                pathMeasure.getSegment(
                    normalizedStart,
                    endDistance,
                    progressPath,
                    true
                )
                return
            }

            val hasFirstSegment = pathMeasure.getSegment(
                normalizedStart,
                pathLength,
                progressPath,
                true
            )
            pathMeasure.getSegment(
                0f,
                endDistance - pathLength,
                progressPath,
                !hasFirstSegment
            )
        }

        private fun startFraction(style: Int): Float {
            return when (style) {
                RootConstants.ISLAND_PROGRESS_STYLE_RIGHT_CLOCKWISE -> RIGHT_START_FRACTION
                RootConstants.ISLAND_PROGRESS_STYLE_BOTTOM_CLOCKWISE -> 0.5f
                RootConstants.ISLAND_PROGRESS_STYLE_LEFT_CLOCKWISE -> LEFT_START_FRACTION
                else -> 0f
            }
        }
    }

    private const val DEFAULT_PROGRESS_COLOR = IslandSystemColors.PROGRESS_BLUE
    private const val DEFAULT_TRACK_COLOR = 0x66757575
    private const val PROGRESS_ALPHA = 255
    private const val STROKE_WIDTH_RATIO = 1f
    private const val TOP_START_FRACTION = 0f
    private const val RIGHT_START_FRACTION = 0.25f
    private const val BOTTOM_START_FRACTION = 0.5f
    private const val LEFT_START_FRACTION = 0.75f
    private const val EDGE_OVERLAP_PX = 0.5f
    private const val ISLAND_DIMEN_CLASS = "miui.systemui.dynamicisland.R\$dimen"
    private const val ISLAND_RADIUS_FIELD = "island_radius"
    private const val DEFAULT_ISLAND_RADIUS_DP = 30f
}
