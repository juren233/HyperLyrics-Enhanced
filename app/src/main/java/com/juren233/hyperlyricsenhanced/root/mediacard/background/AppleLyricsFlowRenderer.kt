package com.juren233.hyperlyricsenhanced.root.mediacard.background

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.ColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import androidx.core.graphics.createBitmap
import com.juren233.hyperlyricsenhanced.common.coroutines.ModuleDispatchers
import com.juren233.hyperlyricsenhanced.common.coroutines.ModuleThreads
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyAodPolicy
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Media-card adaptation of the layer geometry in Apple Music 1586's original
 * classes2.dex, LyricsBackgroundLayerView.onDraw: -120s/+90s/+70s, 1.3 overscan,
 * offset layers, saturation before composition, then scrims and blur (radius 20 here; original radius 25).
 * Resource scrims were verified with aapt2 against that APK. No Apple runtime lookup.
 * The separable Gaussian uses RenderScript's radius-to-sigma mapping; buffers are
 * reused at the original reduced resolution instead of blurring a full-size card.
 */
internal class AppleLyricsFlowRenderer(
    context: Context,
    artwork: MediaFlowArtwork,
    private val onFrameReady: (() -> Unit)? = null,
) {
    private class BlurredBuffer(
        val bitmap: Bitmap,
        val shader: BitmapShader,
        val w: Int,
        val h: Int,
    )

    private data class RenderRequest(
        val w: Int,
        val h: Int,
        val seconds: Float,
        val fraction: Float,
        val tone: MediaFlowTone,
        val generation: Int,
        val handoffGeneration: Long,
        val previousArtwork: MediaFlowArtwork,
        val currentArtwork: MediaFlowArtwork,
    ) {
        fun sameFrameAs(other: RenderRequest): Boolean =
            w == other.w &&
                h == other.h &&
                seconds == other.seconds &&
                fraction == other.fraction &&
                tone == other.tone &&
                generation == other.generation &&
                handoffGeneration == other.handoffGeneration
    }

    @Volatile
    private var released = false
    internal val isReleasedForTest: Boolean get() = released

    /** 进退息屏或歌词滚动期间冻结 CPU 高斯模糊重算，直接复用已缓存的 GPU 纹理帧以稳住 120fps。 */
    @Volatile
    var frozen: Boolean = false

    /** 跨视图交接（如锁屏媒体卡片 <-> Standby）要求下一帧强制同步重绘指定相位，避免复用陈旧 frontBuffer。 */
    @Volatile
    private var forceSyncRefresh: Boolean = false

    /** 交接代次屏障：每次跨视图同步递增，在排队/发布/消费三处拒绝过期异步帧，杜绝迟到帧倒灌。 */
    @Volatile
    private var handoffGeneration: Long = 0L

    @Volatile
    internal var droppedStaleHandoffFramesForTest: Int = 0
        private set

    internal val handoffGenerationForTest: Long
        get() = handoffGeneration

    private val mainHandler = Handler(Looper.getMainLooper())
    private val downsample = if (context.resources.configuration.densityDpi >= 420) 24f else 16f
    private val portraitRefSize: Pair<Int, Int> = resolvePortraitReferenceSize(
        widthPx = context.resources.displayMetrics?.widthPixels ?: 0,
        heightPx = context.resources.displayMetrics?.heightPixels ?: 0,
    )
    private val portraitBufW: Int = (portraitRefSize.first * 1.3f / downsample).roundToInt().coerceAtLeast(1)
    private val portraitBufH: Int = (portraitRefSize.second * 1.3f / downsample).roundToInt()
        .coerceAtLeast(portraitBufW + 1)

    internal val portraitBufferSizeForTest: Pair<Int, Int>
        get() = portraitBufW to portraitBufH

    private var previousArtwork: MediaFlowArtwork = artwork
    private var currentArtwork: MediaFlowArtwork = artwork
    private var currentGeneration: Int = 0
    private var renderedGeneration: Int = -1
    private var cachedWidth: Int = 0
    private var cachedHeight: Int = 0
    private var renderedSeconds: Float = Float.NaN
    private var renderedFraction: Float = Float.NaN
    private var cachedTone: MediaFlowTone? = null
    private var hasRenderedFrame: Boolean = false

    // 仅首帧冷绘制（或分辨率变更无缓存前）在主线程同步产出第 0 帧保证无黑屏。
    private var syncPrevArtwork: MediaFlowArtwork? = null
    private var syncCurrArtwork: MediaFlowArtwork? = null
    private var syncPrevBitmap: Bitmap? = null
    private var syncCurrBitmap: Bitmap? = null
    private var syncComposite: Bitmap? = null
    private var syncIncoming: Bitmap? = null
    private var syncCompositeCanvas = Canvas()
    private var syncIncomingCanvas = Canvas()
    private var syncPixels = IntArray(0)
    private var syncHorizontal = IntArray(0)
    private var frontBuffer: BlurredBuffer? = null

    // 主线程与后台单线程间的双缓冲交接状态（仅持有引用交换锁，模糊计算全程无锁）。
    private val readyLock = Any()
    private var readyBuffer: BlurredBuffer? = null
    private var readyTone: MediaFlowTone? = null
    private var readyGeneration: Int = -1
    private var readyHandoffGeneration: Long = -1L
    private var readySeconds: Float = Float.NaN
    private var readyFraction: Float = Float.NaN
    private var recycledToWorker: BlurredBuffer? = null

    // 后台渲染调度状态：仅保留最新请求并按帧参数去重，绝不堆积过时帧或自激循环。
    private val requestLock = Any()
    private var usedSharedExecutor: Boolean = false
    private var latestRequest: RenderRequest? = null
    private var inFlightRequest: RenderRequest? = null
    private var workerRunning: Boolean = false
    private val frameNotifyPending = AtomicBoolean(false)
    private val notifyFrameReadyRunnable = Runnable {
        frameNotifyPending.set(false)
        if (!released) {
            onFrameReady?.invoke()
        }
    }

    // 后台线程独享的工作缓冲与输入图（仅在后台单线程访问或于清理任务回收）。
    private var workerPrevArtwork: MediaFlowArtwork? = null
    private var workerCurrArtwork: MediaFlowArtwork? = null
    private var workerPrevBitmap: Bitmap? = null
    private var workerCurrBitmap: Bitmap? = null
    private var workerComposite: Bitmap? = null
    private var workerIncoming: Bitmap? = null
    private var workerCompositeCanvas = Canvas()
    private var workerIncomingCanvas = Canvas()
    private var workerPixels = IntArray(0)
    private var workerHorizontal = IntArray(0)
    private var workerBackBuffer: BlurredBuffer? = null
    private val workerMatrix = Matrix()
    private val workerArtworkPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(2.5f) })
    }
    private val workerBlendPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    private val syncMatrix = Matrix()
    private val outputMatrix = Matrix()
    private val syncArtworkPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(2.5f) })
    }
    private val syncBlendPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val outputPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var lastAppliedLightToneBlend: Float = 0f

    internal val outputColorFilterForTest: ColorFilter? get() = outputPaint.colorFilter
    internal val lastRenderedSecondsForTest: Float get() = renderedSeconds
    internal val lastRenderedToneForTest: MediaFlowTone? get() = cachedTone
    internal val currentArtworkForTest: MediaFlowArtwork get() = currentArtwork
    internal val hasRenderedFrameForTest: Boolean get() = hasRenderedFrame

    fun markFrameStale() {
        val nextHandoffGen: Long
        synchronized(requestLock) {
            nextHandoffGen = ++handoffGeneration
            val queued = latestRequest
            if (queued != null && queued.handoffGeneration != nextHandoffGen) {
                latestRequest = null
                droppedStaleHandoffFramesForTest++
            }
        }
        synchronized(readyLock) {
            val staleReady = readyBuffer
            if (staleReady != null && readyHandoffGeneration != nextHandoffGen) {
                readyBuffer = null
                readyHandoffGeneration = -1L
                staleReady.bitmap.recycle()
                droppedStaleHandoffFramesForTest++
            }
        }
        forceSyncRefresh = true
        renderedSeconds = Float.NaN
    }

    internal val hasPendingSwap: Boolean
        get() = synchronized(readyLock) { readyBuffer != null }

    internal val isFrameNotifyPendingForTest: Boolean
        get() = frameNotifyPending.get()

    internal val isWorkerActiveForTest: Boolean
        get() = synchronized(requestLock) { workerRunning || latestRequest != null || inFlightRequest != null }

    @Volatile
    internal var lastWorkerErrorForTest: Throwable? = null
        private set

    @Volatile
    internal var beforeWorkerPublishForTest: ((Float) -> Unit)? = null

    init {
        onLifecycleForTest?.invoke(this, true)
    }

    fun updateArtwork(artwork: MediaFlowArtwork, playing: Boolean) {
        if (released) return
        previousArtwork = if (playing) currentArtwork else artwork
        currentArtwork = artwork
        currentGeneration++
    }

    fun hasReadyFrontFrame(width: Int, height: Int): Boolean {
        if (released || width <= 0 || height <= 0) return false
        val currentFront = frontBuffer ?: return false
        return hasRenderedFrame &&
            currentFront.w == portraitBufW &&
            currentFront.h == portraitBufH &&
            outputPaint.shader != null
    }

    fun requestAsyncFrame(
        width: Int,
        height: Int,
        seconds: Float,
        fraction: Float,
        tone: MediaFlowTone,
    ): Boolean {
        if (released || width <= 0 || height <= 0) return false
        val w = portraitBufW
        val h = portraitBufH
        val currentFront = frontBuffer
        if (!hasRenderedFrame || currentFront == null || currentFront.w != w || currentFront.h != h) {
            return false
        }
        val needsGenerationRefresh = renderedGeneration != currentGeneration || cachedTone != tone
        if (frozen && !needsGenerationRefresh) return false
        if (matchesFrontFrame(w, h, seconds, fraction, tone)) return false
        enqueueAsyncRender(
            RenderRequest(
                w = w,
                h = h,
                seconds = seconds,
                fraction = fraction,
                tone = tone,
                generation = currentGeneration,
                handoffGeneration = handoffGeneration,
                previousArtwork = previousArtwork,
                currentArtwork = currentArtwork,
            )
        )
        return true
    }

    fun draw(
        canvas: Canvas, width: Int, height: Int, seconds: Float, fraction: Float,
        tone: MediaFlowTone, drawHeight: Int = height, lightToneBlend: Float = 0f
    ) {
        if (released) return
        val w = portraitBufW
        val h = portraitBufH
        val effectiveLightBlend = if (tone == MediaFlowTone.DARK) lightToneBlend.coerceIn(0f, 1f) else 0f

        swapReadyBufferIfAvailable(w, h)

        val currentFront = frontBuffer
        val needsGenerationRefresh =
            renderedGeneration != currentGeneration || cachedTone != tone || forceSyncRefresh
        if (frozen && !forceSyncRefresh && hasRenderedFrame && currentFront != null &&
            currentFront.w == w && currentFront.h == h &&
            !needsGenerationRefresh && outputPaint.shader != null
        ) {
            drawFrontTexture(canvas, width, height, drawHeight, currentFront, effectiveLightBlend)
            return
        }

        if (forceSyncRefresh || !hasRenderedFrame || currentFront == null || currentFront.w != w || currentFront.h != h) {
            forceSyncRefresh = false
            // 首次冷绘制、尺寸变化或跨视图交接强制同步：立即产出精确帧，确保无黑屏、无陈旧 frontBuffer。
            val syncTarget = renderSyncFrame(
                w = w,
                h = h,
                seconds = seconds,
                fraction = fraction,
                tone = tone,
                existing = currentFront,
            )
            frontBuffer = syncTarget
            cachedWidth = w
            cachedHeight = h
            renderedSeconds = seconds
            renderedFraction = fraction
            cachedTone = tone
            renderedGeneration = currentGeneration
            hasRenderedFrame = true
            outputPaint.shader = syncTarget.shader
            drawFrontTexture(canvas, width, height, drawHeight, syncTarget, effectiveLightBlend)
            return
        }

        // 稳态及后续每一帧：主线程只执行轻量 GPU 纹理绘制，仅当帧参数与 frontBuffer 不同时才入队后台模糊。
        drawFrontTexture(canvas, width, height, drawHeight, currentFront, effectiveLightBlend)
        if (!matchesFrontFrame(w, h, seconds, fraction, tone) && (!frozen || needsGenerationRefresh)) {
            enqueueAsyncRender(
                RenderRequest(
                    w = w,
                    h = h,
                    seconds = seconds,
                    fraction = fraction,
                    tone = tone,
                    generation = currentGeneration,
                    handoffGeneration = handoffGeneration,
                    previousArtwork = previousArtwork,
                    currentArtwork = currentArtwork,
                )
            )
        }
    }

    private fun matchesFrontFrame(
        w: Int,
        h: Int,
        seconds: Float,
        fraction: Float,
        tone: MediaFlowTone,
    ): Boolean =
        hasRenderedFrame &&
            cachedWidth == w &&
            cachedHeight == h &&
            renderedSeconds == seconds &&
            renderedFraction == fraction &&
            cachedTone == tone &&
            renderedGeneration == currentGeneration

    private fun swapReadyBufferIfAvailable(expectedW: Int, expectedH: Int) {
        synchronized(readyLock) {
            val ready = readyBuffer ?: return
            readyBuffer = null
            val matchesHandoff = readyHandoffGeneration == handoffGeneration
            if (ready.w == expectedW && ready.h == expectedH && matchesHandoff) {
                val oldFront = frontBuffer
                frontBuffer = ready
                if (oldFront != null) {
                    if (recycledToWorker != null && recycledToWorker !== oldFront) {
                        recycledToWorker?.bitmap?.recycle()
                    }
                    recycledToWorker = oldFront
                }
                cachedWidth = ready.w
                cachedHeight = ready.h
                renderedSeconds = readySeconds
                renderedFraction = readyFraction
                cachedTone = readyTone
                renderedGeneration = readyGeneration
                hasRenderedFrame = true
                outputPaint.shader = ready.shader
            } else {
                if (!matchesHandoff) {
                    droppedStaleHandoffFramesForTest++
                }
                ready.bitmap.recycle()
            }
            readyHandoffGeneration = -1L
        }
    }

    private fun drawFrontTexture(
        canvas: Canvas,
        width: Int,
        height: Int,
        drawHeight: Int,
        buffer: BlurredBuffer,
        lightToneBlend: Float = 0f,
    ) {
        if (outputPaint.shader !== buffer.shader) {
            outputPaint.shader = buffer.shader
        }
        applyLightToneColorFilter(lightToneBlend)
        // Always center-crop the portrait buffer's 1.3-overscan content region uniformly
        // using target height (not drawHeight) so transition-layer mirror extension keeps its origin.
        computeCenterCropMatrix(
            bufferW = buffer.w,
            bufferH = buffer.h,
            targetWidth = width.toFloat(),
            targetHeight = height.toFloat(),
            outMatrix = outputMatrix,
        )
        outputPaint.shader?.setLocalMatrix(outputMatrix)
        // The transition layer may extend below its content viewport. Mirror the
        // blurred texture there, retaining the content's scale and origin.
        canvas.drawRect(0f, 0f, width.toFloat(), drawHeight.toFloat(), outputPaint)
    }

    private fun applyLightToneColorFilter(blend: Float) {
        val clamped = blend.coerceIn(0f, 1f)
        if (clamped <= 0.001f) {
            if (outputPaint.colorFilter != null || lastAppliedLightToneBlend != 0f) {
                outputPaint.colorFilter = null
                lastAppliedLightToneBlend = 0f
            }
            return
        }
        if (kotlin.math.abs(clamped - lastAppliedLightToneBlend) <= 0.002f && outputPaint.colorFilter != null) {
            return
        }
        val scale = 1f + (DARK_TO_LIGHT_SCALE - 1f) * clamped
        val offset = DARK_TO_LIGHT_OFFSET * clamped
        outputPaint.colorFilter = ColorMatrixColorFilter(
            ColorMatrix(
                floatArrayOf(
                    scale, 0f, 0f, 0f, offset,
                    0f, scale, 0f, 0f, offset,
                    0f, 0f, scale, 0f, offset,
                    0f, 0f, 0f, 1f, 0f,
                ),
            ),
        )
        lastAppliedLightToneBlend = clamped
    }

    private data class ResolvedArtworkBitmaps(
        val prevBitmap: Bitmap,
        val currBitmap: Bitmap,
    )

    private fun resolveArtworkBitmaps(
        targetPrev: MediaFlowArtwork,
        targetCurr: MediaFlowArtwork,
        cachedPrevArtwork: MediaFlowArtwork?,
        cachedCurrArtwork: MediaFlowArtwork?,
        cachedPrevBitmap: Bitmap?,
        cachedCurrBitmap: Bitmap?,
    ): ResolvedArtworkBitmaps {
        fun usable(bitmap: Bitmap?): Bitmap? = bitmap?.takeIf { !it.isRecycled }
        val nextPrev = when {
            cachedPrevArtwork === targetPrev && usable(cachedPrevBitmap) != null -> requireNotNull(cachedPrevBitmap)
            cachedCurrArtwork === targetPrev && usable(cachedCurrBitmap) != null -> requireNotNull(cachedCurrBitmap)
            else -> targetPrev.createBitmap()
        }
        val nextCurr = when {
            targetCurr === targetPrev -> nextPrev
            cachedCurrArtwork === targetCurr && usable(cachedCurrBitmap) != null -> requireNotNull(cachedCurrBitmap)
            cachedPrevArtwork === targetCurr && usable(cachedPrevBitmap) != null -> requireNotNull(cachedPrevBitmap)
            else -> targetCurr.createBitmap()
        }
        if (cachedPrevBitmap != null && cachedPrevBitmap !== nextPrev && cachedPrevBitmap !== nextCurr &&
            !cachedPrevBitmap.isRecycled
        ) {
            cachedPrevBitmap.recycle()
        }
        if (cachedCurrBitmap != null && cachedCurrBitmap !== cachedPrevBitmap &&
            cachedCurrBitmap !== nextPrev && cachedCurrBitmap !== nextCurr &&
            !cachedCurrBitmap.isRecycled
        ) {
            cachedCurrBitmap.recycle()
        }
        return ResolvedArtworkBitmaps(prevBitmap = nextPrev, currBitmap = nextCurr)
    }

    private fun renderSyncFrame(
        w: Int,
        h: Int,
        seconds: Float,
        fraction: Float,
        tone: MediaFlowTone,
        existing: BlurredBuffer?,
    ): BlurredBuffer {
        val resolved = resolveArtworkBitmaps(
            targetPrev = previousArtwork,
            targetCurr = currentArtwork,
            cachedPrevArtwork = syncPrevArtwork,
            cachedCurrArtwork = syncCurrArtwork,
            cachedPrevBitmap = syncPrevBitmap,
            cachedCurrBitmap = syncCurrBitmap,
        )
        syncPrevArtwork = previousArtwork
        syncCurrArtwork = currentArtwork
        syncPrevBitmap = resolved.prevBitmap
        syncCurrBitmap = resolved.currBitmap
        if (syncComposite?.width != w || syncComposite?.height != h) {
            syncComposite?.recycle()
            syncIncoming?.recycle()
            syncComposite = createBitmap(w, h)
            syncIncoming = createBitmap(w, h)
            syncCompositeCanvas = Canvas(requireNotNull(syncComposite))
            syncIncomingCanvas = Canvas(requireNotNull(syncIncoming))
            syncPixels = IntArray(w * h)
            syncHorizontal = IntArray(w * h)
        }
        val recycledFromWorker = synchronized(readyLock) {
            recycledToWorker?.also { recycledToWorker = null }
        }
        val target = if (recycledFromWorker != null &&
            recycledFromWorker.w == w &&
            recycledFromWorker.h == h &&
            !recycledFromWorker.bitmap.isRecycled
        ) {
            recycledFromWorker
        } else {
            recycledFromWorker?.bitmap?.recycle()
            createBlurredBuffer(w, h)
        }
        renderCompositeAndBlur(
            w = w,
            h = h,
            seconds = seconds,
            fraction = fraction,
            tone = tone,
            prevBitmap = resolved.prevBitmap,
            currBitmap = resolved.currBitmap,
            composite = requireNotNull(syncComposite),
            incoming = requireNotNull(syncIncoming),
            compositeCanvas = syncCompositeCanvas,
            incomingCanvas = syncIncomingCanvas,
            pixels = syncPixels,
            horizontal = syncHorizontal,
            matrix = syncMatrix,
            artworkPaint = syncArtworkPaint,
            blendPaint = syncBlendPaint,
            targetBitmap = target.bitmap,
        )
        if (existing != null && existing !== target) {
            synchronized(readyLock) {
                val displaced = recycledToWorker
                if (displaced != null && displaced !== existing && displaced !== target) {
                    displaced.bitmap.recycle()
                }
                recycledToWorker = existing
            }
        }
        return target
    }

    private fun enqueueAsyncRender(request: RenderRequest) {
        if (released) return
        synchronized(requestLock) {
            if (released) return
            if (request.handoffGeneration != handoffGeneration) {
                droppedStaleHandoffFramesForTest++
                return
            }
            if (latestRequest?.sameFrameAs(request) == true) return
            if (latestRequest == null && inFlightRequest?.sameFrameAs(request) == true) return
            latestRequest = request
            if (workerRunning) return
            workerRunning = true
            usedSharedExecutor = true
        }
        runCatching {
            sharedFlowBlurExecutor.execute { runWorkerStep() }
        }.onFailure {
            synchronized(requestLock) {
                workerRunning = false
                latestRequest = null
            }
        }
    }

    private fun runWorkerStep() {
        val request = synchronized(requestLock) {
            val next = latestRequest
            latestRequest = null
            if (released || next == null) {
                inFlightRequest = null
                workerRunning = false
                null
            } else {
                inFlightRequest = next
                next
            }
        }
        if (request == null) {
            if (released) recycleWorkerResources()
            return
        }
        var shouldReschedule = false
        try {
            if (!released) {
                processWorkerRequest(request)
            }
        } catch (t: Throwable) {
            lastWorkerErrorForTest = t
        } finally {
            synchronized(requestLock) {
                inFlightRequest = null
                if (!released && latestRequest != null) {
                    workerRunning = true
                    shouldReschedule = true
                } else {
                    workerRunning = false
                }
            }
            if (released) {
                recycleWorkerResources()
            } else if (shouldReschedule) {
                // 单帧完成后重新入队，让并存实例（如锁屏卡与 Standby 交接）公平轮转共享线程。
                runCatching {
                    sharedFlowBlurExecutor.execute { runWorkerStep() }
                }.onFailure {
                    synchronized(requestLock) {
                        workerRunning = false
                        latestRequest = null
                    }
                }
            }
        }
    }

    private fun processWorkerRequest(request: RenderRequest) {
        val w = request.w
        val h = request.h
        val resolved = resolveArtworkBitmaps(
            targetPrev = request.previousArtwork,
            targetCurr = request.currentArtwork,
            cachedPrevArtwork = workerPrevArtwork,
            cachedCurrArtwork = workerCurrArtwork,
            cachedPrevBitmap = workerPrevBitmap,
            cachedCurrBitmap = workerCurrBitmap,
        )
        workerPrevArtwork = request.previousArtwork
        workerCurrArtwork = request.currentArtwork
        workerPrevBitmap = resolved.prevBitmap
        workerCurrBitmap = resolved.currBitmap
        if (workerComposite?.width != w || workerComposite?.height != h) {
            workerComposite?.recycle()
            workerIncoming?.recycle()
            workerComposite = createBitmap(w, h)
            workerIncoming = createBitmap(w, h)
            workerCompositeCanvas = Canvas(requireNotNull(workerComposite))
            workerIncomingCanvas = Canvas(requireNotNull(workerIncoming))
            workerPixels = IntArray(w * h)
            workerHorizontal = IntArray(w * h)
        }
        val reusedFromMain = synchronized(readyLock) {
            recycledToWorker?.also { recycledToWorker = null }
        }
        val back = when {
            reusedFromMain != null && reusedFromMain.w == w && reusedFromMain.h == h && !reusedFromMain.bitmap.isRecycled -> {
                if (workerBackBuffer != null && workerBackBuffer !== reusedFromMain) {
                    workerBackBuffer?.bitmap?.recycle()
                }
                workerBackBuffer = null
                reusedFromMain
            }
            workerBackBuffer != null && workerBackBuffer?.w == w && workerBackBuffer?.h == h &&
                workerBackBuffer?.bitmap?.isRecycled == false -> {
                reusedFromMain?.bitmap?.recycle()
                requireNotNull(workerBackBuffer).also { workerBackBuffer = null }
            }
            else -> {
                reusedFromMain?.bitmap?.recycle()
                workerBackBuffer?.bitmap?.recycle()
                workerBackBuffer = null
                createBlurredBuffer(w, h)
            }
        }

        renderCompositeAndBlur(
            w = w,
            h = h,
            seconds = request.seconds,
            fraction = request.fraction,
            tone = request.tone,
            prevBitmap = requireNotNull(workerPrevBitmap),
            currBitmap = requireNotNull(workerCurrBitmap),
            composite = requireNotNull(workerComposite),
            incoming = requireNotNull(workerIncoming),
            compositeCanvas = workerCompositeCanvas,
            incomingCanvas = workerIncomingCanvas,
            pixels = workerPixels,
            horizontal = workerHorizontal,
            matrix = workerMatrix,
            artworkPaint = workerArtworkPaint,
            blendPaint = workerBlendPaint,
            targetBitmap = back.bitmap,
        )

        if (released) {
            back.bitmap.recycle()
            return
        }
        beforeWorkerPublishForTest?.invoke(request.seconds)

        synchronized(readyLock) {
            if (released) {
                back.bitmap.recycle()
                return
            }
            if (request.handoffGeneration != handoffGeneration) {
                // 交接前在途的旧异步帧迟到：安全回收（或留在 workerBackBuffer 复用），绝不发布倒灌。
                droppedStaleHandoffFramesForTest++
                if (workerBackBuffer != null && workerBackBuffer !== back) {
                    workerBackBuffer?.bitmap?.recycle()
                }
                workerBackBuffer = if (back.w == w && back.h == h && !back.bitmap.isRecycled) back else {
                    back.bitmap.recycle()
                    null
                }
                return
            }
            val oldReady = readyBuffer
            if (oldReady != null && oldReady !== back) {
                if (oldReady.w == w && oldReady.h == h && !oldReady.bitmap.isRecycled) {
                    workerBackBuffer = oldReady
                } else {
                    oldReady.bitmap.recycle()
                }
            }
            readyBuffer = back
            readyTone = request.tone
            readyGeneration = request.generation
            readyHandoffGeneration = request.handoffGeneration
            readySeconds = request.seconds
            readyFraction = request.fraction
        }

        if (onFrameReady != null && frameNotifyPending.compareAndSet(false, true)) {
            mainHandler.post(notifyFrameReadyRunnable)
        }
    }

    private fun renderCompositeAndBlur(
        w: Int,
        h: Int,
        seconds: Float,
        fraction: Float,
        tone: MediaFlowTone,
        prevBitmap: Bitmap,
        currBitmap: Bitmap,
        composite: Bitmap,
        incoming: Bitmap,
        compositeCanvas: Canvas,
        incomingCanvas: Canvas,
        pixels: IntArray,
        horizontal: IntArray,
        matrix: Matrix,
        artworkPaint: Paint,
        blendPaint: Paint,
        targetBitmap: Bitmap,
    ) {
        if (fraction < 1f && prevBitmap !== currBitmap) {
            drawLayers(compositeCanvas, prevBitmap, w, h, seconds, matrix, artworkPaint)
            drawLayers(incomingCanvas, currBitmap, w, h, seconds, matrix, artworkPaint)
            blendPaint.alpha = (fraction * 255f).roundToInt().coerceIn(0, 255)
            compositeCanvas.drawBitmap(incoming, 0f, 0f, blendPaint)
        } else {
            drawLayers(compositeCanvas, currBitmap, w, h, seconds, matrix, artworkPaint)
        }
        compositeCanvas.drawColor(if (tone == MediaFlowTone.DARK) 0x80000000.toInt() else 0x4d000000)
        compositeCanvas.drawColor(if (tone == MediaFlowTone.DARK) 0x0dffffff else 0x1affffff)
        composite.getPixels(pixels, 0, w, 0, 0, w, h)
        AppleLyricsFlowBlur.apply(pixels, horizontal, w, h, vertical = false)
        AppleLyricsFlowBlur.apply(horizontal, pixels, w, h, vertical = true)
        targetBitmap.setPixels(pixels, 0, w, 0, 0, w, h)
    }

    private fun createBlurredBuffer(w: Int, h: Int): BlurredBuffer {
        val bmp = createBitmap(w, h)
        val shader = BitmapShader(bmp, Shader.TileMode.MIRROR, Shader.TileMode.MIRROR).apply {
            setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
        }
        return BlurredBuffer(bmp, shader, w, h)
    }

    private fun drawLayers(
        canvas: Canvas,
        artwork: Bitmap,
        w: Int,
        h: Int,
        seconds: Float,
        matrix: Matrix,
        artworkPaint: Paint,
    ) {
        canvas.drawColor(Color.BLACK)
        val side = (max(w, h) * 1.3f).roundToInt().toFloat()
        val scale = side / artwork.height
        for (layer in 0..2) {
            val period = when (layer) { 0 -> -120f; 1 -> 90f; else -> 70f }
            val angle = (seconds % kotlin.math.abs(period)) * 360f / period
            matrix.setScale(scale, scale)
            matrix.postRotate(angle, side / 2f, side / 2f)
            matrix.postTranslate(-(side - w) / 2f, -(side - h) / 2f)
            when (layer) {
                1 -> matrix.postTranslate(-0.95f * w, -0.7f * h)
                2 -> {
                    matrix.postTranslate(-0.5f * w, 0.7f * h)
                    matrix.postRotate(angle, w / 2f, h / 2f)
                }
            }
            canvas.drawBitmap(artwork, matrix, artworkPaint)
        }
    }

    private fun recycleWorkerResources() {
        if (workerPrevBitmap !== workerCurrBitmap) workerPrevBitmap?.recycle()
        workerCurrBitmap?.recycle()
        workerPrevBitmap = null
        workerCurrBitmap = null
        workerPrevArtwork = null
        workerCurrArtwork = null
        workerComposite?.recycle()
        workerComposite = null
        workerIncoming?.recycle()
        workerIncoming = null
        workerBackBuffer?.bitmap?.recycle()
        workerBackBuffer = null
        workerPixels = IntArray(0)
        workerHorizontal = IntArray(0)
    }

    fun release() {
        if (released) return
        released = true
        onLifecycleForTest?.invoke(this, false)
        mainHandler.removeCallbacks(notifyFrameReadyRunnable)
        frameNotifyPending.set(false)
        val needsWorkerRecycle: Boolean
        synchronized(requestLock) {
            latestRequest = null
            needsWorkerRecycle = usedSharedExecutor
        }
        if (needsWorkerRecycle) {
            runCatching {
                sharedFlowBlurExecutor.execute { recycleWorkerResources() }
            }
        } else {
            recycleWorkerResources()
        }
        synchronized(readyLock) {
            readyBuffer?.bitmap?.recycle()
            readyBuffer = null
            recycledToWorker?.bitmap?.recycle()
            recycledToWorker = null
        }
        outputPaint.shader = null
        frontBuffer?.bitmap?.recycle()
        frontBuffer = null
        if (syncPrevBitmap !== syncCurrBitmap) syncPrevBitmap?.recycle()
        syncCurrBitmap?.recycle()
        syncPrevBitmap = null
        syncCurrBitmap = null
        syncPrevArtwork = null
        syncCurrArtwork = null
        syncComposite?.recycle()
        syncComposite = null
        syncIncoming?.recycle()
        syncIncoming = null
        syncPixels = IntArray(0)
        syncHorizontal = IntArray(0)
    }

    internal companion object {
        // DARK: 0x80000000 (127/255) + 0x0dffffff (242/255, +13)
        // LIGHT: 0x4d000000 (178/255) + 0x1affffff (229/255, +26)
        internal const val DARK_TO_LIGHT_SCALE = (178f * 229f) / (127f * 242f)
        internal const val DARK_TO_LIGHT_OFFSET = 26f - 13f * DARK_TO_LIGHT_SCALE

        internal val sharedFlowBlurExecutor: ThreadPoolExecutor by lazy {
            // 直建单线程 ThreadPoolExecutor 并允许核心线程空闲 60s 退出：既避免 Executors.newSingleThreadExecutor
            // 的 libcore Cleaner 常驻引用，也确保 SystemUI 热重载后退役代可被 GC 回收且不拒收在飞渲染。
            ThreadPoolExecutor(
                1,
                1,
                ModuleDispatchers.IDLE_THREAD_KEEP_ALIVE_SECONDS,
                TimeUnit.SECONDS,
                LinkedBlockingQueue(),
            ) { task ->
                ModuleThreads.newThread("HyperLyrics-FlowBlur", daemon = true, task = task)
            }.apply {
                allowCoreThreadTimeOut(true)
            }
        }

        @Volatile
        var onLifecycleForTest: ((AppleLyricsFlowRenderer, created: Boolean) -> Unit)? = null

        internal fun resolvePortraitReferenceSize(widthPx: Int, heightPx: Int): Pair<Int, Int> {
            val minDim = minOf(widthPx, heightPx)
            val maxDim = maxOf(widthPx, heightPx)
            if (minDim > 0 && maxDim > minDim) {
                return minDim to maxDim
            }
            val fallbackRatio = StandbyAodPolicy.REFERENCE_LANDSCAPE_HEIGHT_DP /
                StandbyAodPolicy.REFERENCE_LANDSCAPE_WIDTH_DP
            val baseH = if (maxDim > 1) maxDim else 2400
            val baseW = (baseH * fallbackRatio).roundToInt().coerceIn(1, (baseH - 1).coerceAtLeast(1))
            return baseW to baseH
        }

        internal fun computeCenterCropMatrix(
            bufferW: Int,
            bufferH: Int,
            targetWidth: Float,
            targetHeight: Float,
            outMatrix: Matrix = Matrix(),
        ): Matrix {
            val contentW = (bufferW / 1.3f).coerceAtLeast(1e-3f)
            val contentH = (bufferH / 1.3f).coerceAtLeast(1e-3f)
            val scale = max(targetWidth / contentW, targetHeight / contentH)
            outMatrix.setTranslate(-bufferW / 2f, -bufferH / 2f)
            outMatrix.postScale(scale, scale)
            outMatrix.postTranslate(targetWidth / 2f, targetHeight / 2f)
            return outMatrix
        }
    }
}

// 3-pass symmetric sliding-window box blur (radius 8, window 17 -> sigma = sqrt(3*(17^2-1)/12) ≈ 8.49,
// matching the visual softness of the original RenderScript radius 20 Gaussian sigma=8.60 in O(1) per pixel).
internal object AppleLyricsFlowBlur {
    private const val RADIUS = 8
    private const val WINDOW = RADIUS * 2 + 1
    private const val HALF_WINDOW = RADIUS

    private class LineScratch {
        var bufA = IntArray(0)
        var bufB = IntArray(0)

        fun ensure(len: Int) {
            if (bufA.size < len) {
                bufA = IntArray(len)
                bufB = IntArray(len)
            }
        }
    }

    private val threadScratch = ThreadLocal.withInitial { LineScratch() }

    fun apply(source: IntArray, target: IntArray, w: Int, h: Int, vertical: Boolean) {
        if (w <= 0 || h <= 0) return
        val len = if (vertical) h else w
        val lines = if (vertical) w else h
        val scratch = requireNotNull(threadScratch.get())
        scratch.ensure(len)
        val bufA = scratch.bufA
        val bufB = scratch.bufB

        if (!vertical) {
            for (y in 0 until lines) {
                val rowStart = y * w
                System.arraycopy(source, rowStart, bufA, 0, len)
                boxBlur1D(bufA, bufB, len)
                boxBlur1D(bufB, bufA, len)
                boxBlur1D(bufA, bufB, len)
                System.arraycopy(bufB, 0, target, rowStart, len)
            }
        } else {
            for (x in 0 until lines) {
                var idx = x
                for (i in 0 until len) {
                    bufA[i] = source[idx]
                    idx += w
                }
                boxBlur1D(bufA, bufB, len)
                boxBlur1D(bufB, bufA, len)
                boxBlur1D(bufA, bufB, len)
                idx = x
                for (i in 0 until len) {
                    target[idx] = bufB[i]
                    idx += w
                }
            }
        }
    }

    private fun boxBlur1D(src: IntArray, dst: IntArray, len: Int) {
        val last = len - 1
        val c0 = src[0]
        var sumR = ((c0 ushr 16) and 255) * (RADIUS + 1)
        var sumG = ((c0 ushr 8) and 255) * (RADIUS + 1)
        var sumB = (c0 and 255) * (RADIUS + 1)
        for (k in 1..RADIUS) {
            val idx = if (k < len) k else last
            val c = src[idx]
            sumR += (c ushr 16) and 255
            sumG += (c ushr 8) and 255
            sumB += c and 255
        }
        for (x in 0 until len) {
            val r = (sumR + HALF_WINDOW) / WINDOW
            val g = (sumG + HALF_WINDOW) / WINDOW
            val b = (sumB + HALF_WINDOW) / WINDOW
            dst[x] = (0xff shl 24) or (r shl 16) or (g shl 8) or b
            if (x + 1 < len) {
                val outRaw = x - RADIUS
                val outIdx = if (outRaw < 0) 0 else if (outRaw > last) last else outRaw
                val inRaw = x + 1 + RADIUS
                val inIdx = if (inRaw < 0) 0 else if (inRaw > last) last else inRaw
                val cOut = src[outIdx]
                val cIn = src[inIdx]
                sumR += ((cIn ushr 16) and 255) - ((cOut ushr 16) and 255)
                sumG += ((cIn ushr 8) and 255) - ((cOut ushr 8) and 255)
                sumB += (cIn and 255) - (cOut and 255)
            }
        }
    }
}
