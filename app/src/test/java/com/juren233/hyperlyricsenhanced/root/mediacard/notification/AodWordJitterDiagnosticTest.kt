/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import com.juren233.hyperlyricsenhanced.lyric.model.LyricWord
import com.juren233.hyperlyricsenhanced.root.LyriconDataBridge
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowSystemClock
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 真实 AodWordSyncTextView + Robolectric Native Skia 连续帧抖动量化与对照验收测试。
 * - 使用连续权重质心（threshold=1）消除阈值跳变噪声；
 * - 对比 250297（baseline pivot + 逐帧 drawText 缩放重栅格化）与优化后（1.25x 固定光栅缓存 +
 *   浮点 RectF 双线性变换 + 字体度量垂直中心轴心 + 独立柔光缓存）在上升、取消转回落、
 *   尾端 1.0x 及切行回落各阶段的残差与帧间二阶差分。
 * - 输出帧序列与关键帧对照图至 `build/reports/standby-word-jitter/compare/`。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
class AodWordJitterDiagnosticTest {

    private lateinit var activity: Activity
    private lateinit var host: FrameLayout
    private lateinit var view: AodWordSyncTextView

    private val width = 1080
    private val height = 220

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        host = FrameLayout(activity)
        activity.setContentView(host)
        view = AodWordSyncTextView(activity).apply {
            includeFontPadding = false
            setTextColor(Color.WHITE)
            textSize = 28f
            standbyWordMotion = true
            standbyBackgroundRow = false
        }
        host.addView(view, FrameLayout.LayoutParams(width, height))
        shadowOf(Looper.getMainLooper()).idle()
    }

    @After
    fun tearDown() {
        LyriconDataBridge.currentLyricLine = null
        LyriconDataBridge.currentPosition = 0L
    }

    private data class ContinuousMetrics(
        val tMs: Long,
        val cx: Double,
        val cy: Double,
        val top: Int,
        val bottom: Int,
        val left: Int,
        val right: Int,
        val mass: Double,
    )

    private fun renderView(target: AodWordSyncTextView): Bitmap {
        target.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        target.layout(0, 0, width, height)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)
        target.draw(canvas)
        return bitmap
    }

    /** 严格按 250297 改前实现渲染同一布局与同一时间轴，仅用于同跑期像素对照（不影响生产代码）。 */
    private fun renderLegacy250297(
        target: AodWordSyncTextView,
        plan: AodWordMotion.AodWordMotionPlan,
        positionMs: Double,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)
        val layout = target.layout
        val density = target.resources.displayMetrics.density
        val glowRadiusPx = AodWordMotion.GLOW_RADIUS_DP * density
        val liftPx = -AodWordMotion.LIFT_DP * density
        val featherPx = AodWordMotion.GRADIENT_FEATHER_DP * density
        val textPaint = Paint(target.paint).apply {
            clearShadowLayer()
            shader = null
            color = Color.WHITE
        }
        val maskPaint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
        val colors = IntArray(4)
        val pos = FloatArray(4)

        canvas.save()
        canvas.translate((target.compoundPaddingLeft + target.scrollX).toFloat(), target.extendedPaddingTop.toFloat())
        val line = 0
        val words = plan.wordsForLine(line)
        val baseline = layout.getLineBaseline(line).toFloat()
        val maskLeft = minOf(0f, layout.getLineLeft(line))
        val maskRight = maxOf(layout.width.toFloat(), layout.getLineRight(line))
        val save = canvas.saveLayer(maskLeft - 80f, layout.getLineTop(line) - 80f, maskRight + 80f, layout.getLineBottom(line) + 80f, null)
        for (word in words) {
            val clusters = word.clusters
            if (!word.emphasized) {
                for (c in clusters) {
                    val lift = if (c.liftEnabled) AodWordMotion.liftAt(c.liftStartMs, positionMs, liftPx) else 0f
                    canvas.save()
                    canvas.translate(0f, lift)
                    canvas.drawText(target.text, c.charStart, c.charEnd, c.left, baseline, textPaint)
                    canvas.restore()
                }
            } else {
                val scales = FloatArray(clusters.size) { i ->
                    val c = clusters[i]
                    val emp = AodWordMotion.emphasisAt(c.riseStartMs, c.fallStartMs, c.phaseDurationMs, positionMs)
                    1f + (word.peakScale - 1f) * emp
                }
                val dx = FloatArray(clusters.size)
                AodWordMotion.computeCenteredOffsets(clusters, scales, word.centerX, dx)
                for (i in clusters.indices) {
                    val c = clusters[i]
                    val emp = AodWordMotion.emphasisAt(c.riseStartMs, c.fallStartMs, c.phaseDurationMs, positionMs)
                    val lift = if (c.liftEnabled) AodWordMotion.liftAt(c.liftStartMs, positionMs, liftPx) else 0f
                    val glowAlpha = AodWordMotion.emphasisGlowAlpha(emp)
                    canvas.save()
                    canvas.translate(dx[i], lift)
                    if (scales[i] != 1f) canvas.scale(scales[i], scales[i], c.centerX, baseline)
                    if (glowAlpha >= 1) textPaint.setShadowLayer(glowRadiusPx, 0f, 0f, Color.argb(glowAlpha, 255, 255, 255))
                    canvas.drawText(target.text, c.charStart, c.charEnd, c.left, baseline, textPaint)
                    if (glowAlpha >= 1) textPaint.clearShadowLayer()
                    canvas.restore()
                }
            }
        }
        val state = AodWordMotion.computeLineMaskState(words, maskLeft, maskRight, featherPx, isRtl = false, positionMs)
        AodWordMotion.writeMaskStops(state, isBackground = false, colors, pos)
        maskPaint.shader = LinearGradient(maskLeft, 0f, maskRight, 0f, colors, pos, Shader.TileMode.CLAMP)
        canvas.drawRect(maskLeft - 80f, layout.getLineTop(line) - 80f, maskRight + 80f, layout.getLineBottom(line) + 80f, maskPaint)
        canvas.restoreToCount(save)
        canvas.restore()
        return bitmap
    }

    private fun measureContinuous(bitmap: Bitmap, xStart: Int, xEnd: Int, tMs: Long): ContinuousMetrics {
        var sumW = 0.0
        var sumX = 0.0
        var sumY = 0.0
        var minX = bitmap.width
        var minY = bitmap.height
        var maxX = -1
        var maxY = -1
        val xs = xStart.coerceIn(0, bitmap.width - 1)
        val xe = xEnd.coerceIn(xs + 1, bitmap.width)
        for (y in 0 until bitmap.height) {
            for (x in xs until xe) {
                val r = Color.red(bitmap.getPixel(x, y))
                if (r >= 1) {
                    val w = r.toDouble()
                    sumW += w
                    sumX += x * w
                    sumY += y * w
                }
                if (r >= 120) {
                    if (x < minX) minX = x
                    if (y < minY) minY = y
                    if (x > maxX) maxX = x
                    if (y > maxY) maxY = y
                }
            }
        }
        return ContinuousMetrics(
            tMs = tMs,
            cx = if (sumW > 0) sumX / sumW else -1.0,
            cy = if (sumW > 0) sumY / sumW else -1.0,
            top = if (maxY >= 0) minY else -1,
            bottom = maxY,
            left = if (maxX >= 0) minX else -1,
            right = maxX,
            mass = sumW,
        )
    }

    private fun stats(label: String, list: List<ContinuousMetrics>): String {
        val valid = list.filter { it.mass > 0 }
        if (valid.size < 3) return "$label: insufficient (${valid.size})"
        var maxDx = 0.0
        var maxDy = 0.0
        var sumD2x = 0.0
        var maxD2x = 0.0
        var sumD2y = 0.0
        var maxD2y = 0.0
        var revX = 0
        var revY = 0
        var prevVx = 0.0
        var prevVy = 0.0
        var maxTopJump = 0
        var maxBotJump = 0
        var topMin = Int.MAX_VALUE
        var topMax = Int.MIN_VALUE
        var botMin = Int.MAX_VALUE
        var botMax = Int.MIN_VALUE
        for (i in 1 until valid.size) {
            val a = valid[i - 1]
            val b = valid[i]
            val vx = b.cx - a.cx
            val vy = b.cy - a.cy
            maxDx = max(maxDx, abs(vx))
            maxDy = max(maxDy, abs(vy))
            if (a.top >= 0 && b.top >= 0) {
                maxTopJump = max(maxTopJump, abs(b.top - a.top))
                maxBotJump = max(maxBotJump, abs(b.bottom - a.bottom))
                topMin = minOf(topMin, b.top)
                topMax = maxOf(topMax, b.top)
                botMin = minOf(botMin, b.bottom)
                botMax = maxOf(botMax, b.bottom)
            }
            if (i >= 2) {
                val ax = vx - prevVx
                val ay = vy - prevVy
                sumD2x += abs(ax)
                maxD2x = max(maxD2x, abs(ax))
                sumD2y += abs(ay)
                maxD2y = max(maxD2y, abs(ay))
                if (abs(prevVx) > 0.01 && abs(vx) > 0.01 && prevVx * vx < 0) revX++
                if (abs(prevVy) > 0.01 && abs(vy) > 0.01 && prevVy * vy < 0) revY++
            }
            prevVx = vx
            prevVy = vy
        }
        val n2 = valid.size - 2
        return "%s | n=%d | max|dx|=%.4f max|dy|=%.4f | avg|d2x|=%.4f max|d2x|=%.4f avg|d2y|=%.4f max|d2y|=%.4f | rev=(%d,%d) | edgeJump=(T:%d B:%d) | top=[%d..%d](%d) bot=[%d..%d](%d)".format(
            label, valid.size, maxDx, maxDy, sumD2x / n2, maxD2x, sumD2y / n2, maxD2y,
            revX, revY, maxTopJump, maxBotJump, topMin, topMax, topMax - topMin, botMin, botMax, botMax - botMin,
        )
    }

    private fun savePng(bitmap: Bitmap, file: File) {
        file.parentFile?.mkdirs()
        FileOutputStream(file).use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
    }

    @Test
    fun `compare legacy 250297 vs fixed raster cache on real view skia across full cycle`() {
        val outDir = File("build/reports/standby-word-jitter/compare")
        val framesDir = File(outDir, "frames")
        framesDir.mkdirs()

        val text = "Hi willing"
        val words = listOf(
            LyricWord(begin = 0L, end = 400L, text = "Hi "),
            LyricWord(begin = 400L, end = 2_400L, text = "willing"),
        )
        view.text = text
        LyriconDataBridge.currentPosition = 0L
        view.bindWordSync("standby_main", text, words, playing = true, wordMotionEligible = true) {}
        renderView(view)

        val field = AodWordSyncTextView::class.java.getDeclaredField("motionPlan")
        field.isAccessible = true
        val plan = field.get(view) as AodWordMotion.AodWordMotionPlan
        val emp = plan.allWords[1]
        val xs = (emp.left - 50f).roundToInt().coerceAtLeast(0)
        val xe = (emp.right + 50f).roundToInt().coerceAtMost(width)
        val cropW = (xe + 40).coerceAtMost(width)
        val cropH = 120
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.LTGRAY
            textSize = 18f
        }

        val oldAll = ArrayList<ContinuousMetrics>()
        val newAll = ArrayList<ContinuousMetrics>()
        val oldPostMask = ArrayList<ContinuousMetrics>()
        val newPostMask = ArrayList<ContinuousMetrics>()
        val old120 = ArrayList<ContinuousMetrics>()
        val new120 = ArrayList<ContinuousMetrics>()

        val empEnd = emp.clusters.last().let { it.fallStartMs + it.phaseDurationMs }.roundToInt().toLong()
        val endT = empEnd + 160L
        val firstFall = emp.clusters.first().fallStartMs.toLong()
        var idx = 0
        var t = 400L
        val keyStrip = Bitmap.createBitmap(cropW * 2, cropH * 6, Bitmap.Config.ARGB_8888)
        val keyCanvas = Canvas(keyStrip)
        keyCanvas.drawColor(Color.BLACK)
        val keyTimes = listOf(1_000L, 1_500L, 2_000L, 2_500L, 2_900L, 3_600L)
        var keyRow = 0

        while (t <= endT) {
            LyriconDataBridge.currentPosition = t
            val newBmp = renderView(view)
            val oldBmp = renderLegacy250297(view, plan, t.toDouble())
            val mOld = measureContinuous(oldBmp, xs, xe, t)
            val mNew = measureContinuous(newBmp, xs, xe, t)
            oldAll += mOld
            newAll += mNew
            if (t >= 2_400L) {
                oldPostMask += mOld
                newPostMask += mNew
            }

            // 并排合成慢放视频帧（250297 改前在左，优化后在右，画统一基准线方便观察抖动）。
            val frame = Bitmap.createBitmap(cropW * 2, cropH, Bitmap.Config.ARGB_8888)
            val fc = Canvas(frame)
            fc.drawColor(Color.BLACK)
            fc.drawBitmap(Bitmap.createBitmap(oldBmp, 0, 0, cropW, cropH), 0f, 0f, null)
            fc.drawBitmap(Bitmap.createBitmap(newBmp, 0, 0, cropW, cropH), cropW.toFloat(), 0f, null)
            val guidePaint = Paint().apply { color = Color.argb(90, 0, 255, 140) }
            val midY = view.layout.getLineBaseline(0) + (view.paint.fontMetrics.ascent + view.paint.fontMetrics.descent) * 0.5f
            fc.drawLine(0f, midY, frame.width.toFloat(), midY, guidePaint)
            fc.drawText("BEFORE 250297 (drawText + baseline pivot)  t=${t}ms", 8f, cropH - 10f, labelPaint)
            fc.drawText("AFTER (1.25x raster cache + metric center pivot)  t=${t}ms", cropW + 8f, cropH - 10f, labelPaint)
            savePng(frame, File(framesDir, "f_%04d.png".format(idx)))

            if (keyRow < keyTimes.size && t >= keyTimes[keyRow]) {
                keyCanvas.drawBitmap(frame, 0f, (keyRow * cropH).toFloat(), null)
                keyRow++
            }
            idx++
            t += 16L
        }
        savePng(keyStrip, File(outDir, "keyframe_compare.png"))

        // 120Hz (8ms) 峰值取消段复核。
        var t120 = (firstFall - 160L).coerceAtLeast(400L)
        while (t120 <= firstFall + 400L) {
            LyriconDataBridge.currentPosition = t120
            new120 += measureContinuous(renderView(view), xs, xe, t120)
            old120 += measureContinuous(renderLegacy250297(view, plan, t120.toDouble()), xs, xe, t120)
            t120 += 8L
        }

        // 重绑/关闭/暂停/seek 回归断言：清理缓存后无残影、无崩溃。
        val cacheField = AodWordSyncTextView::class.java.getDeclaredField("glyphCache")
        cacheField.isAccessible = true
        val cache = cacheField.get(view) as Map<*, *>
        assertTrue("Glyph cache should be populated after emphasized draw", cache.isNotEmpty())
        assertTrue("Glyph cache must stay bounded", cache.size <= 24)
        view.standbyWordMotion = false
        assertEquals("Turning switch off must clear glyph cache", 0, cache.size)

        // 切回开启，验证暂停与 seek 前后一致。
        view.standbyWordMotion = true
        view.bindWordSync("standby_main", text, words, playing = false, wordMotionEligible = true) {}
        LyriconDataBridge.currentPosition = 2_600L
        val a = renderView(view)
        LyriconDataBridge.currentPosition = 400L
        renderView(view)
        LyriconDataBridge.currentPosition = 2_600L
        val b = renderView(view)
        assertEquals("Same position seek must render identical pixels", 0, diffPixels(a, b))

        // 验证切行平滑回落。
        ShadowSystemClock.advanceBy(Duration.ofMillis(100))
        view.bindWordSync("standby_main", text, words, playing = true, wordMotionEligible = true) {}
        LyriconDataBridge.currentPosition = 2_000L
        renderView(view)
        view.bindWordSync("standby_main", text, null, playing = false, wordMotionEligible = false, allowSettleBack = true) {}
        renderView(view)
        ShadowSystemClock.advanceBy(Duration.ofMillis(StandbyAodPolicy.VISUAL_TRANSITION_DURATION_MS))
        renderView(view)

        val report = buildString {
            appendLine("=== Continuous Center-of-Mass Jitter Comparison (threshold=1, edge=120) ===")
            appendLine("OLD_ALL_60Hz      : " + stats("OLD", oldAll))
            appendLine("NEW_ALL_60Hz      : " + stats("NEW", newAll))
            appendLine("OLD_POST_MASK     : " + stats("OLD", oldPostMask))
            appendLine("NEW_POST_MASK     : " + stats("NEW", newPostMask))
            appendLine("OLD_120Hz_CANCEL  : " + stats("OLD", old120))
            appendLine("NEW_120Hz_CANCEL  : " + stats("NEW", new120))
            appendLine("frames=$idx keyStrip=${File(outDir, "keyframe_compare.png").absolutePath}")
        }
        File(outDir, "compare_report.txt").writeText(report)
        println(report)
        assertTrue(File(outDir, "keyframe_compare.png").isFile)
    }

    private fun diffPixels(a: Bitmap, b: Bitmap): Int {
        var count = 0
        for (y in 0 until a.height) {
            for (x in 0 until a.width) {
                if (a.getPixel(x, y) != b.getPixel(x, y)) count++
            }
        }
        return count
    }
}
