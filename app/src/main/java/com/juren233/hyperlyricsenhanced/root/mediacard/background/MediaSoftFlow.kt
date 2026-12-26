package com.juren233.hyperlyricsenhanced.root.mediacard.background

import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.graphics.Rect
import android.graphics.Shader
import android.os.SystemClock
import android.view.Choreographer
import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import com.juren233.hyperlyricsenhanced.common.color.ColorExtractor
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

internal enum class MediaFlowTone { LIGHT, DARK }

internal data class MediaSoftPalette(
    val primary: Int,
    val secondary: Int,
    val accent: Int,
    val tertiary: Int,
    val dominance: List<Float>
) {
    fun asList(): List<Int> = listOf(primary, secondary, accent, tertiary)
}

internal object MediaSoftPaletteExtractor {
    private val fallbackColors = listOf(0xffe60012.toInt(), 0xffff7a3d.toInt(), 0xff4d68ff.toInt(), 0xffd64d9d.toInt())

    fun extract(bitmap: Bitmap): MediaSoftPalette? {
        if (bitmap.isRecycled) return null
        val colors = expandedNormalizedColors(
            ColorExtractor.extractThemePalette(bitmap, 4).rawColors
        )
        val dominance = estimateDominance(bitmap, colors)
        val order = colors.indices.sortedByDescending { dominance[it] }
        return createPalette(
            colors = order.map(colors::get),
            dominance = order.map(dominance::get)
        )
    }

    fun fromColors(rawColors: List<Int>): MediaSoftPalette {
        return createPalette(
            colors = expandedNormalizedColors(rawColors),
            dominance = DEFAULT_DOMINANCE
        )
    }

    private fun expandedNormalizedColors(rawColors: List<Int>): List<Int> =
        expandColors(rawColors.ifEmpty { fallbackColors }.take(4)).map(::normalizeForArtwork)

    private fun createPalette(colors: List<Int>, dominance: List<Float>): MediaSoftPalette {
        val total = dominance.sum().takeIf { it > 0f } ?: 1f
        return MediaSoftPalette(
            primary = colors[0],
            secondary = colors[1],
            accent = colors[2],
            tertiary = colors[3],
            dominance = dominance.map { it / total }
        )
    }

    private fun estimateDominance(bitmap: Bitmap, colors: List<Int>): List<Float> {
        val maxSide = max(bitmap.width, bitmap.height).coerceAtLeast(1)
        val scale = (DOMINANCE_SAMPLE_SIZE / maxSide.toFloat()).coerceAtMost(1f)
        val sample = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                bitmap,
                (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else {
            bitmap
        }
        val pixels = IntArray(sample.width * sample.height)
        sample.getPixels(pixels, 0, sample.width, 0, 0, sample.width, sample.height)
        if (sample !== bitmap) sample.recycle()

        val colorLabs = colors.map { color ->
            DoubleArray(3).also { ColorUtils.colorToLAB(color, it) }
        }
        val counts = FloatArray(colors.size)
        val pixelLab = DoubleArray(3)
        pixels.forEach { pixel ->
            if (Color.alpha(pixel) < 0x40) return@forEach
            ColorUtils.colorToLAB(pixel, pixelLab)
            var nearest = 0
            var nearestDistance = Double.MAX_VALUE
            colorLabs.forEachIndexed { index, lab ->
                val dl = pixelLab[0] - lab[0]
                val da = pixelLab[1] - lab[1]
                val db = pixelLab[2] - lab[2]
                val distance = dl * dl + da * da + db * db
                if (distance < nearestDistance) {
                    nearest = index
                    nearestDistance = distance
                }
            }
            counts[nearest] += 1f
        }
        val total = counts.sum()
        if (total <= 0f) return DEFAULT_DOMINANCE
        val smoothed = counts.map { count -> (count / total).coerceAtLeast(MIN_DOMINANCE) }
        val smoothedTotal = smoothed.sum()
        return smoothed.map { it / smoothedTotal }
    }

    private fun expandColors(colors: List<Int>): List<Int> = when (colors.size) {
        0 -> fallbackColors
        1 -> {
            val base = colors[0]
            val hsl = base.toHsl()
            if (hsl[1] < 0.12f) {
                listOf(
                    base.adjustHsl(lightnessDelta = -0.16f),
                    base.adjustHsl(lightnessDelta = -0.05f),
                    base.adjustHsl(lightnessDelta = 0.08f),
                    base.adjustHsl(lightnessDelta = 0.18f)
                )
            } else {
                listOf(
                    base.adjustHsl(hueDelta = -24f, lightnessDelta = -0.07f),
                    base.adjustHsl(hueDelta = -7f, lightnessDelta = 0.03f),
                    base.adjustHsl(hueDelta = 13f, lightnessDelta = -0.02f),
                    base.adjustHsl(hueDelta = 32f, lightnessDelta = 0.08f)
                )
            }
        }
        2 -> listOf(
            colors[0],
            colors[0].adjustHsl(hueDelta = 12f, lightnessDelta = 0.05f),
            colors[1].adjustHsl(hueDelta = -12f, lightnessDelta = -0.04f),
            colors[1]
        )
        3 -> listOf(
            colors[0],
            colors[1],
            colors[2],
            colors[0].adjustHsl(hueDelta = 18f, lightnessDelta = 0.07f)
        )
        else -> colors.take(4)
    }

    private fun normalizeForArtwork(color: Int): Int {
        val hsl = color.toHsl()
        if (hsl[1] >= 0.12f) hsl[1] = (hsl[1] * 1.12f).coerceIn(0.46f, 0.92f)
        hsl[2] = hsl[2].coerceIn(0.22f, 0.78f)
        return ColorUtils.HSLToColor(hsl)
    }

    private fun Int.toHsl(): FloatArray = FloatArray(3).also { ColorUtils.colorToHSL(this, it) }

    private fun Int.adjustHsl(
        hueDelta: Float = 0f,
        lightnessDelta: Float = 0f
    ): Int {
        val hsl = toHsl()
        hsl[0] = ((hsl[0] + hueDelta) % 360f + 360f) % 360f
        hsl[2] = (hsl[2] + lightnessDelta).coerceIn(0f, 1f)
        return ColorUtils.HSLToColor(hsl)
    }

    private const val DOMINANCE_SAMPLE_SIZE = 48
    private const val MIN_DOMINANCE = 0.06f
    private val DEFAULT_DOMINANCE = listOf(0.46f, 0.24f, 0.18f, 0.12f)
}

internal object MediaSoftArtworkFactory {
    const val TEXTURE_SIZE = 72

    private val anchorX = floatArrayOf(0.12f, 0.88f, 0.20f, 0.82f)
    private val anchorY = floatArrayOf(0.14f, 0.22f, 0.86f, 0.78f)

    fun createTexture(palette: MediaSoftPalette): Bitmap {
        val colors = palette.asList().map(::toOklab)
        val dominance = palette.dominance
        val pixels = IntArray(TEXTURE_SIZE * TEXTURE_SIZE)
        val denominator = (TEXTURE_SIZE - 1).toFloat()
        for (y in 0 until TEXTURE_SIZE) {
            val normalizedY = y / denominator
            for (x in 0 until TEXTURE_SIZE) {
                val normalizedX = x / denominator
                val warpedX = normalizedX + sin(normalizedY * PI * 2.0).toFloat() * 0.075f +
                    sin((normalizedX + normalizedY) * PI).toFloat() * 0.035f
                val warpedY = normalizedY + cos(normalizedX * PI * 2.0).toFloat() * 0.065f -
                    sin((normalizedX - normalizedY) * PI).toFloat() * 0.030f
                var totalWeight = 0f
                var lightness = 0f
                var greenRed = 0f
                var blueYellow = 0f
                colors.indices.forEach { index ->
                    val dx = warpedX - anchorX[index]
                    val dy = warpedY - anchorY[index]
                    val areaWeight = dominance[index]
                    val weight =
                        exp((-(dx * dx + dy * dy) * 5.2f).toDouble()).toFloat() *
                            (0.55f + areaWeight * 2.6f) +
                            0.006f + areaWeight * 0.11f
                    totalWeight += weight
                    lightness += colors[index].l * weight
                    greenRed += colors[index].a * weight
                    blueYellow += colors[index].b * weight
                }
                pixels[y * TEXTURE_SIZE + x] = fromOklab(
                    Oklab(lightness / totalWeight, greenRed / totalWeight, blueYellow / totalWeight)
                )
            }
        }
        return Bitmap.createBitmap(
            pixels,
            TEXTURE_SIZE,
            TEXTURE_SIZE,
            Bitmap.Config.ARGB_8888
        )
    }

    fun renderStatic(
        palette: MediaSoftPalette,
        tone: MediaFlowTone,
        width: Int,
        height: Int
    ): Bitmap {
        val texture = createTexture(palette)
        val flow = createBitmap(width, height)
        val canvas = Canvas(flow)
        drawLayer(canvas, texture, width, height, angle = 0f, zoom = 1.34f, alpha = 255)
        drawLayer(canvas, texture, width, height, angle = 97f, zoom = 1.48f, offsetX = -0.08f, offsetY = -0.06f, alpha = 82)
        drawLayer(canvas, texture, width, height, angle = 218f, zoom = 1.58f, offsetX = 0.07f, offsetY = 0.08f, alpha = 62)

        val appearance = appearance(tone)
        val result = createBitmap(width, height)
        val saturationMatrix = ColorMatrix().apply { setSaturation(appearance.saturation) }
        Canvas(result).apply {
            drawBitmap(flow, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                isFilterBitmap = true
                colorFilter = ColorMatrixColorFilter(saturationMatrix)
            })
            drawColor(appearance.surface.withAlpha((appearance.surfaceBlend * 255f).toInt()))
        }
        texture.recycle()
        flow.recycle()
        return result
    }

    fun appearance(tone: MediaFlowTone): MediaFlowAppearance = when (tone) {
        MediaFlowTone.DARK -> MediaFlowAppearance(
            surface = 0xff121316.toInt(),
            surfaceBlend = 0.39f,
            saturation = 1.18f
        )
        MediaFlowTone.LIGHT -> MediaFlowAppearance(
            surface = 0xfff3f3f5.toInt(),
            surfaceBlend = 0.65f,
            saturation = 1.30f
        )
    }

    private fun drawLayer(
        canvas: Canvas,
        texture: Bitmap,
        width: Int,
        height: Int,
        angle: Float,
        zoom: Float,
        offsetX: Float = 0f,
        offsetY: Float = 0f,
        alpha: Int
    ) {
        val shader = BitmapShader(texture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
        }
        val scale = max(width, height) / TEXTURE_SIZE.toFloat() * zoom
        val matrix = Matrix().apply {
            setTranslate(-TEXTURE_SIZE / 2f, -TEXTURE_SIZE / 2f)
            postRotate(angle)
            postScale(scale, scale)
            postTranslate(width / 2f + width * offsetX, height / 2f + height * offsetY)
        }
        shader.setLocalMatrix(matrix)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.shader = shader
            this.alpha = alpha
        })
    }

    private data class Oklab(val l: Float, val a: Float, val b: Float)

    private fun toOklab(color: Int): Oklab {
        val r = srgbToLinear(Color.red(color) / 255f)
        val g = srgbToLinear(Color.green(color) / 255f)
        val b = srgbToLinear(Color.blue(color) / 255f)
        val l = cubeRoot(0.41222147f * r + 0.53633255f * g + 0.05144599f * b)
        val m = cubeRoot(0.2119035f * r + 0.6806995f * g + 0.107397f * b)
        val s = cubeRoot(0.08830246f * r + 0.28171884f * g + 0.6299787f * b)
        return Oklab(
            0.21045426f * l + 0.7936178f * m - 0.00407205f * s,
            1.9779985f * l - 2.4285922f * m + 0.4505937f * s,
            0.02590404f * l + 0.78277177f * m - 0.80867577f * s
        )
    }

    private fun fromOklab(color: Oklab): Int {
        val l = color.l + 0.39633778f * color.a + 0.21580376f * color.b
        val m = color.l - 0.10556135f * color.a - 0.06385417f * color.b
        val s = color.l - 0.08948418f * color.a - 1.2914855f * color.b
        val l3 = l * l * l
        val m3 = m * m * m
        val s3 = s * s * s
        val r = linearToSrgb(4.0767417f * l3 - 3.3077116f * m3 + 0.23096994f * s3)
        val g = linearToSrgb(-1.268438f * l3 + 2.6097574f * m3 - 0.3413194f * s3)
        val b = linearToSrgb(-0.00419609f * l3 - 0.7034186f * m3 + 1.7076147f * s3)
        return Color.rgb((r * 255f).toInt(), (g * 255f).toInt(), (b * 255f).toInt())
    }

    private fun srgbToLinear(value: Float): Float = if (value <= 0.04045f) {
        value / 12.92f
    } else {
        ((value + 0.055f) / 1.055f).toDouble().pow(2.4).toFloat()
    }

    private fun linearToSrgb(value: Float): Float {
        val clamped = value.coerceIn(0f, 1f)
        return if (clamped <= 0.0031308f) {
            clamped * 12.92f
        } else {
            (1.055 * clamped.toDouble().pow(1.0 / 2.4) - 0.055).toFloat()
        }.coerceIn(0f, 1f)
    }

    private fun cubeRoot(value: Float): Float = Math.cbrt(value.toDouble()).toFloat()

    private fun Int.withAlpha(alpha: Int): Int =
        this and 0x00ffffff or (alpha.coerceIn(0, 255) shl 24)
}

internal data class MediaFlowAppearance(
    val surface: Int,
    val surfaceBlend: Float,
    val saturation: Float
)

internal class MediaFlowArtwork private constructor(
    private val pixels: IntArray,
    private val signature: Int
) {
    fun createBitmap(): Bitmap = Bitmap.createBitmap(
        pixels,
        TEXTURE_SIZE,
        TEXTURE_SIZE,
        Bitmap.Config.ARGB_8888
    )

    override fun equals(other: Any?): Boolean =
        other is MediaFlowArtwork &&
            signature == other.signature &&
            pixels.contentEquals(other.pixels)

    override fun hashCode(): Int = signature

    companion object {
        const val TEXTURE_SIZE = 96

        fun prepare(bitmap: Bitmap, blur: Boolean = true): MediaFlowArtwork? {
            if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null
            val side = min(bitmap.width, bitmap.height)
            val source = Rect(
                (bitmap.width - side) / 2,
                (bitmap.height - side) / 2,
                (bitmap.width + side) / 2,
                (bitmap.height + side) / 2
            )
            val texture = createBitmap(TEXTURE_SIZE, TEXTURE_SIZE)
            return try {
                Canvas(texture).drawBitmap(
                    bitmap,
                    source,
                    Rect(0, 0, TEXTURE_SIZE, TEXTURE_SIZE),
                    Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                )
                val pixels = IntArray(TEXTURE_SIZE * TEXTURE_SIZE)
                texture.getPixels(
                    pixels,
                    0,
                    TEXTURE_SIZE,
                    0,
                    0,
                    TEXTURE_SIZE,
                    TEXTURE_SIZE
                )
                val blurred = if (blur) boxBlur(pixels, TEXTURE_SIZE, TEXTURE_SIZE, BLUR_RADIUS) else pixels
                MediaFlowArtwork(blurred, blurred.contentHashCode())
            } finally {
                texture.recycle()
            }
        }

        private fun boxBlur(
            source: IntArray,
            width: Int,
            height: Int,
            radius: Int
        ): IntArray {
            if (radius <= 0) return source
            val horizontal = IntArray(source.size)
            val result = IntArray(source.size)
            val window = radius * 2 + 1

            for (y in 0 until height) {
                var alpha = 0L
                var red = 0L
                var green = 0L
                var blue = 0L
                for (offset in -radius..radius) {
                    val color = source[y * width + offset.coerceIn(0, width - 1)]
                    alpha += Color.alpha(color)
                    red += Color.red(color)
                    green += Color.green(color)
                    blue += Color.blue(color)
                }
                for (x in 0 until width) {
                    horizontal[y * width + x] = Color.argb(
                        (alpha / window).toInt(),
                        (red / window).toInt(),
                        (green / window).toInt(),
                        (blue / window).toInt()
                    )
                    val removed = source[y * width + (x - radius).coerceIn(0, width - 1)]
                    val added = source[y * width + (x + radius + 1).coerceIn(0, width - 1)]
                    alpha += Color.alpha(added) - Color.alpha(removed)
                    red += Color.red(added) - Color.red(removed)
                    green += Color.green(added) - Color.green(removed)
                    blue += Color.blue(added) - Color.blue(removed)
                }
            }

            for (x in 0 until width) {
                var alpha = 0L
                var red = 0L
                var green = 0L
                var blue = 0L
                for (offset in -radius..radius) {
                    val color = horizontal[offset.coerceIn(0, height - 1) * width + x]
                    alpha += Color.alpha(color)
                    red += Color.red(color)
                    green += Color.green(color)
                    blue += Color.blue(color)
                }
                for (y in 0 until height) {
                    result[y * width + x] = Color.argb(
                        (alpha / window).toInt(),
                        (red / window).toInt(),
                        (green / window).toInt(),
                        (blue / window).toInt()
                    )
                    val removed = horizontal[(y - radius).coerceIn(0, height - 1) * width + x]
                    val added = horizontal[(y + radius + 1).coerceIn(0, height - 1) * width + x]
                    alpha += Color.alpha(added) - Color.alpha(removed)
                    red += Color.red(added) - Color.red(removed)
                    green += Color.green(added) - Color.green(removed)
                    blue += Color.blue(added) - Color.blue(removed)
                }
            }
            return result
        }

        private const val BLUR_RADIUS = 5
    }
}

/**
 * 进程内共享的只读流光相位基准：让 SystemUI 内媒体通知卡片、超级岛展开态与全屏 Standby
 * 的 `AppleLyricsFlowRenderer` 保持同一时间相位，各视图仍拥有独立的冻结快照。
 */
internal object SharedAmbientFlowClock {
    @Volatile
    private var originNanos: Long = SystemClock.elapsedRealtimeNanos()

    fun currentSeconds(nowNanos: Long = SystemClock.elapsedRealtimeNanos()): Float =
        ((nowNanos - originNanos).coerceAtLeast(0L)) / 1_000_000_000f

    internal fun resetForTest(nowNanos: Long = SystemClock.elapsedRealtimeNanos()) {
        originNanos = nowNanos
    }
}

internal class MediaFlowTimeline(
    private val useSharedPhase: Boolean = false,
) {
    private var accumulatedSeconds = 0f
    private var startedAtNanos = 0L
    private var hasAnchoredPhase = false
    private var savedSeconds = 0f
    private var phaseOffsetSeconds = 0f
    private var playing = false
    private var frozen = false

    fun setPlaying(playing: Boolean) {
        if (this.playing == playing) return
        val now = SystemClock.elapsedRealtimeNanos()
        if (useSharedPhase) {
            if (!playing) {
                if (!frozen) {
                    savedSeconds = currentRunningSharedSeconds(now)
                    hasAnchoredPhase = true
                }
            } else {
                val base = SharedAmbientFlowClock.currentSeconds(now)
                if (!hasAnchoredPhase) {
                    savedSeconds = base
                    phaseOffsetSeconds = 0f
                    hasAnchoredPhase = true
                } else if (!frozen) {
                    // 从暂停恢复播放：固定相位偏移，后续严格以 1x 推进，不做指数追赶。
                    phaseOffsetSeconds = savedSeconds - base
                }
            }
            this.playing = playing
            return
        }
        if (this.playing && !frozen && startedAtNanos != 0L) {
            accumulatedSeconds += (now - startedAtNanos) / 1_000_000_000f
        }
        this.playing = playing
        startedAtNanos = if (playing && !frozen) now else 0L
    }

    fun setFrozen(frozen: Boolean) {
        if (this.frozen == frozen) return
        val now = SystemClock.elapsedRealtimeNanos()
        if (useSharedPhase) {
            if (frozen) {
                if (playing) {
                    savedSeconds = currentRunningSharedSeconds(now)
                    hasAnchoredPhase = true
                } else if (!hasAnchoredPhase) {
                    savedSeconds = SharedAmbientFlowClock.currentSeconds(now)
                    hasAnchoredPhase = true
                }
            } else if (playing) {
                val base = SharedAmbientFlowClock.currentSeconds(now)
                // 解冻时从保存的展示相位以固定偏移恢复，严格保持 1x 匀速。
                if (!hasAnchoredPhase) {
                    savedSeconds = base
                    phaseOffsetSeconds = 0f
                    hasAnchoredPhase = true
                } else {
                    phaseOffsetSeconds = savedSeconds - base
                }
            }
            this.frozen = frozen
            return
        }
        if (this.frozen) {
            startedAtNanos = if (playing) now else 0L
        } else {
            if (playing && startedAtNanos != 0L) {
                accumulatedSeconds += (now - startedAtNanos) / 1_000_000_000f
            }
            startedAtNanos = 0L
        }
        this.frozen = frozen
    }

    /** 跨视图交接时精确对齐到来源视图当前展示秒数，后续播放以固定偏移严格 1x 推进。 */
    fun syncPhaseSeconds(targetSeconds: Float) {
        val now = SystemClock.elapsedRealtimeNanos()
        savedSeconds = targetSeconds
        hasAnchoredPhase = true
        if (useSharedPhase) {
            phaseOffsetSeconds = targetSeconds - SharedAmbientFlowClock.currentSeconds(now)
        } else {
            accumulatedSeconds = targetSeconds
            startedAtNanos = if (playing && !frozen) now else 0L
        }
    }

    private fun currentRunningSharedSeconds(nowNanos: Long): Float =
        SharedAmbientFlowClock.currentSeconds(nowNanos) + phaseOffsetSeconds

    fun currentTimeSeconds(): Float {
        if (useSharedPhase) {
            val now = SystemClock.elapsedRealtimeNanos()
            return if (frozen || !playing) {
                if (hasAnchoredPhase) savedSeconds else SharedAmbientFlowClock.currentSeconds(now)
            } else {
                currentRunningSharedSeconds(now)
            }
        }
        if (!playing || frozen || startedAtNanos == 0L) return accumulatedSeconds
        return accumulatedSeconds +
            (SystemClock.elapsedRealtimeNanos() - startedAtNanos) / 1_000_000_000f
    }

    companion object {
        fun sharedPhase(): MediaFlowTimeline = MediaFlowTimeline(useSharedPhase = true)
    }
}

internal class MediaFlowBackgroundView(
    context: Context,
    private val timeline: MediaFlowTimeline = MediaFlowTimeline(),
    appleMusicStyle: Boolean = false,
    targetFps: Int = DEFAULT_TARGET_FPS,
) : View(context), Choreographer.FrameCallback {
    private val minFrameIntervalNanos: Long = when {
        targetFps >= 60 -> FRAME_INTERVAL_60FPS_NANOS
        targetFps >= 30 -> FRAME_INTERVAL_30FPS_NANOS
        else -> (1_000_000_000L / targetFps.coerceAtLeast(1)) - 1_600_000L
    }.coerceAtLeast(0L)

    internal var doFrameInvalidatesForTest: Int = 0
        private set
    internal var onFrameReadyInvalidatesForTest: Int = 0
        private set
    internal var lastScheduledDelayMsForTest: Long = -1L
        private set

    private val appleRenderer: AppleLyricsFlowRenderer? =
        if (appleMusicStyle) {
            AppleLyricsFlowRenderer(context, DEFAULT_ARTWORK) {
                if (!released && (!isFlowFrozen || hasPendingAppleSwap())) {
                    onFrameReadyInvalidatesForTest++
                    invalidate()
                }
            }
        } else {
            null
        }

    internal val appleRendererForTest: AppleLyricsFlowRenderer? get() = appleRenderer

    private fun hasPendingAppleSwap(): Boolean = appleRenderer?.hasPendingSwap == true
    private val runtimeShader = if (appleMusicStyle) null else RuntimeShader(FLOW_SHADER)
    private val paint = if (appleMusicStyle) null else Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = runtimeShader }
    private var fromTexture = if (appleMusicStyle) null else createTexture(DEFAULT_ARTWORK)
    private var targetTexture = fromTexture
    private val crossfade = MediaArtworkCrossfade<MediaFlowArtwork>()
    private var artworkFraction = 1f
    private var diagnosticFirstDraw = false
    private var animationTime = timeline.currentTimeSeconds()
    private var frameScheduled = false
    private var lastFrameNanos = 0L
    private var playing = false
    private var morphFrozen = false
    private var scrollFrozen = false
    private var notificationFrozen = false
    private var rotationFrozen = false
    private var handoffFrozen = false
    internal val isMorphFrozenForTest: Boolean get() = morphFrozen
    internal val isScrollFrozenForTest: Boolean get() = scrollFrozen
    internal val isNotificationFrozenForTest: Boolean get() = notificationFrozen
    internal val isRotationFrozenForTest: Boolean get() = rotationFrozen
    internal val isHandoffFrozenForTest: Boolean get() = handoffFrozen
    internal val isFrozenForTest: Boolean get() = isFlowFrozen
    internal val isCrossfadeActiveForTest: Boolean get() = crossfade.active
    internal val isFrameScheduledForTest: Boolean get() = frameScheduled
    private val isFlowFrozen: Boolean
        get() = morphFrozen || scrollFrozen || notificationFrozen || rotationFrozen || handoffFrozen
    private var tone = MediaFlowTone.DARK
    private var currentArtworkRef: MediaFlowArtwork? = null
    private var morphLightToneBlend = 0f
    internal val morphLightToneBlendForTest: Float get() = morphLightToneBlend
    internal val displayedSeconds: Float
        get() = appleRenderer?.takeIf { it.hasRenderedFrameForTest && it.lastRenderedSecondsForTest.isFinite() }
            ?.lastRenderedSecondsForTest
            ?: animationTime
    internal val displayedTone: MediaFlowTone
        get() = appleRenderer?.lastRenderedToneForTest ?: tone
    internal val isCurrentlyPlaying: Boolean get() = playing
    internal val displayedArtwork: MediaFlowArtwork?
        get() = currentArtworkRef
    private var transitionViewport: Rect? = null
    private val visibleRect = Rect()
    private var released = false

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        setWillNotDraw(false)
        updateShaderArtwork()
    }

    /** 进退息屏变形窗口内暂时冻结流光重绘循环与 CPU 高斯模糊，结束后立即无缝恢复流动。 */
    fun setMorphFrozen(frozen: Boolean) {
        if (released || morphFrozen == frozen) return
        morphFrozen = frozen
        updateFrozenState()
    }

    /** 歌词波浪滚动窗口内独立冻结流光更新，不覆盖进退变形冻结状态。 */
    fun setScrollFrozen(frozen: Boolean) {
        if (released || scrollFrozen == frozen) return
        scrollFrozen = frozen
        updateFrozenState()
    }

    /** Standby 通知提醒活跃期间独立冻结底层流光更新，退场或中断后自动解冻。 */
    fun setNotificationFrozen(frozen: Boolean) {
        if (released || notificationFrozen == frozen) return
        notificationFrozen = frozen
        updateFrozenState()
    }

    /** Standby 横竖屏旋转动画期间独立冻结底层流光 CPU 模糊重算，结束/取消/释放后自动解冻。 */
    fun setRotationFrozen(frozen: Boolean) {
        if (released || rotationFrozen == frozen) return
        rotationFrozen = frozen
        updateFrozenState()
    }

    /** 跨视图进退场交接重叠窗口内独立冻结被接管卡片的流光，结束后无缝以 1x 恢复流动。 */
    fun setHandoffFrozen(frozen: Boolean) {
        if (released || handoffFrozen == frozen) return
        handoffFrozen = frozen
        updateFrozenState()
    }

    /** 进退息屏 Morph 期间在 GPU 绘制层平滑混合浅色模式卡片亮度（0=稳态当前 tone，1=浅色卡片）。 */
    fun setMorphLightToneBlend(blend: Float) {
        if (released) return
        val clamped = blend.coerceIn(0f, 1f)
        if (kotlin.math.abs(morphLightToneBlend - clamped) <= 0.0005f) return
        morphLightToneBlend = clamped
        invalidate()
    }

    private fun updateFrozenState() {
        val frozen = isFlowFrozen
        timeline.setFrozen(frozen)
        appleRenderer?.frozen = frozen
        animationTime = timeline.currentTimeSeconds()
        if (frozen) {
            if (frameScheduled) {
                Choreographer.getInstance().removeFrameCallback(this)
                frameScheduled = false
            }
            lastFrameNanos = 0L
        } else {
            lastFrameNanos = 0L
            if (shouldScheduleFrames()) scheduleFrame()
            invalidate()
        }
    }

    fun update(
        artwork: MediaFlowArtwork? = null,
        tone: MediaFlowTone,
        playing: Boolean
    ) {
        if (released) return
        if (BuildConfig.DEBUG && this.playing != playing) {
            HookLogger.i("MediaFlowCrossfade", "event=playback view=${System.identityHashCode(this)} " +
                "previous=${this.playing} next=$playing transition=${crossfade.active} fraction=$artworkFraction shown=$isShown")
        }
        this.tone = tone
        this.playing = playing
        timeline.setPlaying(playing)
        animationTime = timeline.currentTimeSeconds()
        if (artwork != null && crossfade.offer(artwork)) updateArtwork(artwork)
        if (shouldScheduleFrames()) scheduleFrame() else stopFrames()
        invalidate()
    }

    fun setTransitionViewport(viewport: Rect?) {
        val next = viewport?.let(::Rect)
        if (transitionViewport == next) return
        transitionViewport = next
        invalidate()
    }

    /**
     * 跨视图无缝交接：精确同步相位、封面与强制失效陈旧 frontBuffer，保证即便处于冻结态
     * 首帧也能渲染出与来源卡片同帧同构图的画面。
     */
    fun syncToHandoffFrame(
        seconds: Float,
        tone: MediaFlowTone = this.tone,
        artwork: MediaFlowArtwork? = null,
    ) {
        if (released) return
        timeline.syncPhaseSeconds(seconds)
        animationTime = seconds
        this.tone = tone
        if (artwork != null) {
            val wasCrossfading = crossfade.active
            val artworkChanged = artwork !== currentArtworkRef
            val rendererChanged = appleRenderer?.currentArtworkForTest !== artwork
            crossfade.snapTo(artwork)
            currentArtworkRef = artwork
            artworkFraction = 1f
            if (wasCrossfading || artworkChanged || rendererChanged) {
                appleRenderer?.updateArtwork(artwork, playing = false)
                if (runtimeShader != null) {
                    val nextTexture = createTexture(artwork)
                    fromTexture = nextTexture
                    targetTexture = nextTexture
                    updateShaderArtwork()
                }
            }
            if (wasCrossfading && !shouldScheduleFrames()) {
                stopFrames()
            }
        }
        appleRenderer?.markFrameStale()
        invalidate()
    }

    private fun updateArtwork(artwork: MediaFlowArtwork) {
        currentArtworkRef = artwork
        appleRenderer?.updateArtwork(artwork, crossfade.active)
        if (runtimeShader != null) {
            val nextTexture = createTexture(artwork)
            if (!crossfade.active) {
                fromTexture = nextTexture
                targetTexture = nextTexture
                artworkFraction = 1f
            } else {
                fromTexture = targetTexture
                targetTexture = nextTexture
                artworkFraction = 0f
            }
            updateShaderArtwork()
        } else {
            artworkFraction = if (crossfade.active) 0f else 1f
        }
        if (BuildConfig.DEBUG) {
            diagnosticFirstDraw = true
            HookLogger.i("MediaFlowCrossfade", "event=artwork_commit view=${System.identityHashCode(this)} " +
                "artwork=${System.identityHashCode(artwork)} transition=${crossfade.active} playing=$playing shown=$isShown")
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        scheduleFrame()
    }

    override fun onDetachedFromWindow() {
        stopFrames()
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        if (visibility == VISIBLE) scheduleFrame() else stopFrames()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) scheduleFrame() else stopFrames()
    }

    override fun doFrame(frameTimeNanos: Long) {
        frameScheduled = false
        if (!shouldScheduleFrames()) return
        val visible = isEffectivelyVisible()
        if (!visible) {
            crossfade.suspendDrawing()
            lastFrameNanos = 0L
            lastScheduledDelayMsForTest = HIDDEN_PROBE_INTERVAL_MS
            Choreographer.getInstance().postFrameCallbackDelayed(this, HIDDEN_PROBE_INTERVAL_MS)
            frameScheduled = true
            return
        }
        val effectiveIntervalNanos = effectiveMinFrameIntervalNanos()
        if (lastFrameNanos != 0L && frameTimeNanos >= lastFrameNanos &&
            frameTimeNanos - lastFrameNanos < effectiveIntervalNanos
        ) {
            val remainingNanos = effectiveIntervalNanos - (frameTimeNanos - lastFrameNanos)
            postNextFrameDelayed(remainingNanos)
            return
        }
        lastFrameNanos = frameTimeNanos
        animationTime = timeline.currentTimeSeconds()
        val renderer = appleRenderer
        if (renderer != null && renderer.hasReadyFrontFrame(width, height)) {
            artworkFraction = crossfade.draw(SystemClock.uptimeMillis())
            val queued = renderer.requestAsyncFrame(width, height, animationTime, transitionFraction(), tone)
            if (!queued && renderer.hasPendingSwap) {
                doFrameInvalidatesForTest++
                invalidate()
            }
            finishTransitionIfNeeded()
        } else {
            doFrameInvalidatesForTest++
            invalidate()
        }
        if (shouldScheduleFrames()) {
            postNextFrameDelayed()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (released || width <= 0 || height <= 0) return
        artworkFraction = crossfade.draw(SystemClock.uptimeMillis())
        if (BuildConfig.DEBUG && diagnosticFirstDraw) {
            diagnosticFirstDraw = false
            HookLogger.i("MediaFlowCrossfade", "event=first_draw view=${System.identityHashCode(this)} " +
                "transition=${crossfade.active} fraction=$artworkFraction shown=$isShown playing=$playing")
        }
        val viewport = transitionViewport
        val shaderWidth = viewport?.width()?.coerceAtLeast(1) ?: width
        val shaderHeight = viewport?.height()?.coerceAtLeast(1) ?: height
        if (appleRenderer != null) {
            if (viewport == null) {
                appleRenderer.draw(
                    canvas, width, height, animationTime, transitionFraction(), tone,
                    lightToneBlend = morphLightToneBlend,
                )
            } else {
                val extensionHeight = (height - viewport.top).coerceAtLeast(shaderHeight)
                val checkpoint = canvas.save()
                canvas.translate(viewport.left.toFloat(), viewport.top.toFloat())
                canvas.clipRect(0f, 0f, shaderWidth.toFloat(), extensionHeight.toFloat())
                appleRenderer.draw(
                    canvas, shaderWidth, shaderHeight, animationTime, transitionFraction(), tone,
                    drawHeight = extensionHeight,
                    lightToneBlend = morphLightToneBlend,
                )
                canvas.restoreToCount(checkpoint)
            }
            finishTransitionIfNeeded()
            return
        }
        val shader = runtimeShader ?: return
        val shaderPaint = paint ?: return
        val appearance = MediaSoftArtworkFactory.appearance(tone)
        shader.setFloatUniform(
            "uResolution",
            shaderWidth.toFloat(),
            shaderHeight.toFloat()
        )
        shader.setFloatUniform("uTextureSize", MediaFlowArtwork.TEXTURE_SIZE.toFloat())
        shader.setFloatUniform("uTime", animationTime)
        shader.setFloatUniform("uTransition", transitionFraction())
        shader.setFloatUniform("uSurfaceBlend", appearance.surfaceBlend)
        shader.setFloatUniform("uSaturation", FLOW_SATURATION)
        shader.setFloatUniform(
            "uSurface",
            Color.red(appearance.surface) / 255f,
            Color.green(appearance.surface) / 255f,
            Color.blue(appearance.surface) / 255f,
            1f
        )
        if (viewport == null) {
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), shaderPaint)
        } else {
            val extensionHeight = (height - viewport.top).coerceAtLeast(shaderHeight)
            val checkpoint = canvas.save()
            canvas.translate(viewport.left.toFloat(), viewport.top.toFloat())
            canvas.clipRect(0f, 0f, shaderWidth.toFloat(), extensionHeight.toFloat())
            canvas.drawRect(0f, 0f, shaderWidth.toFloat(), extensionHeight.toFloat(), shaderPaint)
            canvas.restoreToCount(checkpoint)
        }
        finishTransitionIfNeeded()
    }

    private fun createTexture(artwork: MediaFlowArtwork): BitmapShader {
        return BitmapShader(
            artwork.createBitmap(),
            Shader.TileMode.CLAMP,
            Shader.TileMode.CLAMP
        ).apply { setFilterMode(BitmapShader.FILTER_MODE_LINEAR) }
    }

    private fun updateShaderArtwork() {
        val shader = runtimeShader ?: return
        val from = fromTexture ?: return
        val to = targetTexture ?: return
        shader.setInputShader("uArtworkFrom", from)
        shader.setInputShader("uArtworkTo", to)
    }

    private fun transitionFraction(): Float = artworkFraction

    private fun finishTransitionIfNeeded() {
        val wasActive = crossfade.active
        val next = crossfade.completeFrame()
        if (next != null) {
            updateArtwork(next)
        } else if (wasActive && !crossfade.active) {
            fromTexture = targetTexture
            updateShaderArtwork()
        }
        if (BuildConfig.DEBUG && wasActive && (next != null || !crossfade.active)) {
            HookLogger.i("MediaFlowCrossfade", "event=transition_complete view=${System.identityHashCode(this)} queued=${next != null}")
        }
        if (!shouldScheduleFrames()) stopFrames()
    }

    private fun shouldScheduleFrames(): Boolean =
        !released && !isFlowFrozen && (playing || crossfade.active) && isAttachedToWindow && windowVisibility == VISIBLE

    private fun isEffectivelyVisible(): Boolean {
        if (!isShown || !getGlobalVisibleRect(visibleRect) || visibleRect.isEmpty) return false
        var current: View? = this
        while (current != null) {
            if (current.visibility != VISIBLE || current.alpha <= 0.01f) return false
            current = current.parent as? View
        }
        return true
    }

    internal fun effectiveMinFrameIntervalNanos(): Long =
        if (crossfade.active) minOf(minFrameIntervalNanos, FRAME_INTERVAL_60FPS_NANOS) else minFrameIntervalNanos

    internal fun computeNextFrameDelayMs(intervalNanos: Long): Long =
        ((intervalNanos / 1_000_000L) - FRAME_SCHEDULE_LEAD_MS).coerceAtLeast(0L)

    private fun postNextFrameDelayed(intervalNanos: Long = effectiveMinFrameIntervalNanos()) {
        val delayMs = computeNextFrameDelayMs(intervalNanos)
        lastScheduledDelayMsForTest = delayMs
        Choreographer.getInstance().postFrameCallbackDelayed(this, delayMs)
        frameScheduled = true
    }

    private fun scheduleFrame() {
        if (!shouldScheduleFrames() || frameScheduled) return
        lastScheduledDelayMsForTest = 0L
        Choreographer.getInstance().postFrameCallback(this)
        frameScheduled = true
    }

    private fun stopFrames() {
        crossfade.suspendDrawing()
        if (frameScheduled) Choreographer.getInstance().removeFrameCallback(this)
        frameScheduled = false
        lastFrameNanos = 0L
    }

    fun release() {
        if (released) return
        released = true
        stopFrames()
        appleRenderer?.release()
        paint?.shader = null
    }

    companion object {
        private const val DEFAULT_TARGET_FPS = 30
        private const val FRAME_INTERVAL_60FPS_NANOS = 15_000_000L
        private const val FRAME_INTERVAL_30FPS_NANOS = 31_000_000L
        private const val FRAME_SCHEDULE_LEAD_MS = 4L
        private const val HIDDEN_PROBE_INTERVAL_MS = 250L
        private const val FLOW_SATURATION = 2.5f
        private val DEFAULT_ARTWORK = createDefaultArtwork()

        private fun createDefaultArtwork(): MediaFlowArtwork {
            val bitmap = MediaSoftArtworkFactory.createTexture(
                MediaSoftPaletteExtractor.fromColors(emptyList())
            )
            return try {
                requireNotNull(MediaFlowArtwork.prepare(bitmap))
            } finally {
                bitmap.recycle()
            }
        }

        private const val FLOW_SHADER = """
            uniform shader uArtworkFrom;
            uniform shader uArtworkTo;
            uniform float2 uResolution;
            uniform float uTextureSize;
            uniform float uTime;
            uniform float uTransition;
            uniform float uSurfaceBlend;
            uniform float uSaturation;
            uniform float4 uSurface;

            float hash(float2 point) {
                return fract(sin(dot(point, float2(127.1, 311.7))) * 43758.5453);
            }

            float2 rotatePoint(float2 point, float angle) {
                float sine = sin(angle);
                float cosine = cos(angle);
                return float2(point.x * cosine - point.y * sine, point.x * sine + point.y * cosine);
            }

            float3 sampleArtwork(float2 uv) {
                float2 point = clamp(uv, float2(0.002), float2(0.998)) * (uTextureSize - 1.0);
                return mix(float3(uArtworkFrom.eval(point).rgb), float3(uArtworkTo.eval(point).rgb), uTransition);
            }

            float2 layerUv(float2 uv, float angle, float zoom, float2 offset) {
                return rotatePoint(uv - 0.5, angle) / zoom + 0.5 + offset;
            }

            half4 main(float2 fragCoord) {
                float2 uv = fragCoord / uResolution;
                float aspect = uResolution.x / max(uResolution.y, 1.0);
                float2 coverUv = uv;
                if (aspect > 1.0) coverUv.y = (coverUv.y - 0.5) / aspect + 0.5;
                else coverUv.x = (coverUv.x - 0.5) * aspect + 0.5;

                float fullTurn = 6.2831853;
                float3 layer0 = sampleArtwork(layerUv(coverUv, uTime * fullTurn / 100.0, 1.34, float2(0.0)));
                float3 layer1 = sampleArtwork(layerUv(coverUv, -uTime * fullTurn / 70.0 + 1.7, 1.48, float2(-0.08, -0.06)));
                float3 layer2 = sampleArtwork(layerUv(coverUv, -uTime * fullTurn / 40.0 + 3.8, 1.58, float2(0.07, 0.08)));
                float blend1 = 0.24 + 0.13 * (0.5 + 0.5 * sin(dot(uv, float2(2.1, 1.3)) * 3.14159 + uTime * 0.035));
                float blend2 = 0.16 + 0.11 * (0.5 + 0.5 * cos(dot(uv, float2(-1.2, 2.4)) * 3.14159 - uTime * 0.029));
                float3 color = mix(mix(layer0, layer1, blend1), layer2, blend2);
                float luminance = dot(color, float3(0.2126, 0.7152, 0.0722));
                color = mix(float3(luminance), color, uSaturation);
                color = mix(color, uSurface.rgb, uSurfaceBlend);
                color += sin(dot(uv, float2(1.5, 2.0)) * 3.14159 + uTime * 0.041) * 0.006;
                color += (hash(fragCoord) - 0.5) * 0.005;
                return half4(clamp(color, 0.0, 1.0), 1.0);
            }
        """
    }
}

internal object MediaFlowOverlayLayout {
    fun createConstraintFill(source: ViewGroup.LayoutParams): ViewGroup.LayoutParams? {
        val sourceClass = source.javaClass
        return runCatching {
            val intType = Int::class.javaPrimitiveType ?: error("No primitive int type")
            val params = sourceClass.getDeclaredConstructor(intType, intType)
                .apply { isAccessible = true }
                .newInstance(0, 0) as ViewGroup.LayoutParams
            listOf("leftToLeft", "topToTop", "rightToRight", "bottomToBottom")
                .forEach { fieldName ->
                    sourceClass.getDeclaredField(fieldName).apply {
                        isAccessible = true
                        setInt(params, 0)
                    }
                }
            params
        }.getOrNull()
    }

    fun copyForOverlay(source: ViewGroup.LayoutParams): ViewGroup.LayoutParams? {
        val sourceClass = source.javaClass
        return runCatching {
            sourceClass.getDeclaredConstructor(sourceClass).apply { isAccessible = true }
                .newInstance(source) as ViewGroup.LayoutParams
        }.recoverCatching {
            sourceClass.getDeclaredConstructor(ViewGroup.LayoutParams::class.java)
                .apply { isAccessible = true }
                .newInstance(source) as ViewGroup.LayoutParams
        }.recoverCatching {
            val intType = Int::class.javaPrimitiveType ?: error("No primitive int type")
            sourceClass.getDeclaredConstructor(intType, intType).apply { isAccessible = true }
                .newInstance(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                as ViewGroup.LayoutParams
        }.getOrNull()
    }
}
