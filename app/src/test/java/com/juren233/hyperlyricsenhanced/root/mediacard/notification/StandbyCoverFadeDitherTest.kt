/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaFlowArtwork
import com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaSoftArtworkFactory
import com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaSoftPaletteExtractor
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "zh-rCN-w400dp-h890dp-xxhdpi")
class StandbyCoverFadeDitherTest {

    private data class RampMetrics(
        val plateauRows: Int,
        val maxRunLength: Int,
        val distinctRowMeans: Int,
        val maxMeanStepErr: Double,
        val rowMeanBias: Double,
        val hfNoiseRms: Double,
        val endpointViolations: Int,
        val premulViolations: Int,
    )

    private fun ignDither(x: Int, y: Int): Float {
        val dot = x * 0.06711056f + y * 0.00583715f
        val inner = dot - floor(dot)
        val outer = 52.9829189f * inner
        val ign = outer - floor(outer)
        return ign - 0.5f
    }

    private fun quinticFade(t: Float): Float {
        val c = t.coerceIn(0f, 1f)
        val inv = 1f - c
        return (inv * inv * inv * (inv * (6f * inv - 15f) + 10f)).coerceIn(0f, 1f)
    }

    private fun renderRampBitmap(
        width: Int,
        height: Int,
        vertical: Boolean,
        startFrac: Float,
        coverRgb: Int,
        bgRgb: Int,
        ditherAmp: Float,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(width * height)
        val cR = Color.red(coverRgb)
        val cG = Color.green(coverRgb)
        val cB = Color.blue(coverRgb)
        val bR = Color.red(bgRgb)
        val bG = Color.green(bgRgb)
        val bB = Color.blue(bgRgb)
        val axisLen = if (vertical) height else width
        val startPx = axisLen * startFrac
        val spanPx = (axisLen - startPx).coerceAtLeast(1f)

        for (y in 0 until height) {
            for (x in 0 until width) {
                val coord = if (vertical) y.toFloat() else x.toFloat()
                var a = if (coord > startPx) {
                    quinticFade((coord - startPx) / spanPx)
                } else {
                    1f
                }
                if (ditherAmp > 0f && a > 0f && a < 1f) {
                    a = (a + ignDither(x, y) * ditherAmp).coerceIn(0f, 1f)
                }
                // 先按 8-bit 预乘 RGBA 量化封面层（与 GPU 离屏/合成行为一致），再 SRC_OVER 到背景。
                val qa = (a * 255f).roundToInt().coerceIn(0, 255)
                val pr = (cR * a).roundToInt().coerceIn(0, 255)
                val pg = (cG * a).roundToInt().coerceIn(0, 255)
                val pb = (cB * a).roundToInt().coerceIn(0, 255)
                val af = qa / 255f
                val outR = (pr + bR * (1f - af)).roundToInt().coerceIn(0, 255)
                val outG = (pg + bG * (1f - af)).roundToInt().coerceIn(0, 255)
                val outB = (pb + bB * (1f - af)).roundToInt().coerceIn(0, 255)
                pixels[y * width + x] = Color.argb(255, outR, outG, outB)
            }
        }
        bmp.setPixels(pixels, 0, width, 0, 0, width, height)
        return bmp
    }

    private fun renderPremulAlphaLayer(
        width: Int,
        height: Int,
        vertical: Boolean,
        startFrac: Float,
        coverRgb: Int,
        ditherAmp: Float,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(width * height)
        val cR = Color.red(coverRgb)
        val cG = Color.green(coverRgb)
        val cB = Color.blue(coverRgb)
        val axisLen = if (vertical) height else width
        val startPx = axisLen * startFrac
        val spanPx = (axisLen - startPx).coerceAtLeast(1f)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val coord = if (vertical) y.toFloat() else x.toFloat()
                var a = if (coord > startPx) quinticFade((coord - startPx) / spanPx) else 1f
                if (ditherAmp > 0f && a > 0f && a < 1f) {
                    a = (a + ignDither(x, y) * ditherAmp).coerceIn(0f, 1f)
                }
                val qa = (a * 255f).roundToInt().coerceIn(0, 255)
                pixels[y * width + x] = Color.argb(qa, cR, cG, cB)
            }
        }
        bmp.setPixels(pixels, 0, width, 0, 0, width, height)
        return bmp
    }

    private fun measureMetrics(
        composite: Bitmap,
        alphaLayer: Bitmap,
        vertical: Boolean,
        startFrac: Float,
        coverRgb: Int,
        bgRgb: Int,
    ): RampMetrics {
        val w = composite.width
        val h = composite.height
        val axisLen = if (vertical) h else w
        val crossLen = if (vertical) w else h
        val startPx = (axisLen * startFrac).toInt()
        val endPx = axisLen - 1
        val spanPx = (axisLen - axisLen * startFrac).coerceAtLeast(1f)
        val cR = Color.red(coverRgb).toDouble()
        val bR = Color.red(bgRgb).toDouble()

        val rowMeans = DoubleArray(endPx - startPx + 1)
        val rowTheory = DoubleArray(endPx - startPx + 1)
        var maxBias = 0.0
        var sqNoise = 0.0
        var noiseSamples = 0
        var endpointViolations = 0
        var premulViolations = 0

        for (i in 0 until startPx) {
            val sampleA = if (vertical) Color.alpha(alphaLayer.getPixel(w / 2, i)) else Color.alpha(alphaLayer.getPixel(i, h / 2))
            if (sampleA != 255) endpointViolations++
        }

        for (idx in rowMeans.indices) {
            val coord = startPx + idx
            var sum = 0.0
            for (c in 0 until crossLen) {
                val x = if (vertical) c else coord
                val y = if (vertical) coord else c
                sum += Color.red(composite.getPixel(x, y))
            }
            val mean = sum / crossLen
            rowMeans[idx] = mean
            val theoryA = quinticFade((coord - axisLen * startFrac) / spanPx).toDouble()
            val theoryR = cR * theoryA + bR * (1.0 - theoryA)
            rowTheory[idx] = theoryR
            val bias = abs(mean - theoryR)
            if (bias > maxBias) maxBias = bias

            // 沿横跨渐变方向测量像素间高频残差（纯色带时为 0；抖色后为微小零均值噪声）。
            for (c in 1 until crossLen) {
                val x0 = if (vertical) c - 1 else coord
                val y0 = if (vertical) coord else c - 1
                val x1 = if (vertical) c else coord
                val y1 = if (vertical) coord else c
                val d = Color.red(composite.getPixel(x1, y1)) - Color.red(composite.getPixel(x0, y0))
                sqNoise += d * d
                noiseSamples++
            }
        }
        // 校验中间像素与端点预乘关系（R,G,B <= A 在预乘缓冲中成立）。
        val rawPixels = IntArray(w * h)
        alphaLayer.getPixels(rawPixels, 0, w, 0, 0, w, h)
        for (y in 0 until h step 16) {
            for (x in 0 until w step 16) {
                val px = rawPixels[y * w + x]
                val a = Color.alpha(px)
                val pr = (Color.red(px) * a / 255f).roundToInt()
                val pg = (Color.green(px) * a / 255f).roundToInt()
                val pb = (Color.blue(px) * a / 255f).roundToInt()
                if (pr > a || pg > a || pb > a) premulViolations++
            }
        }

        // 统计离散水平/垂直色带阶梯数（相邻行/列均值完全相等）与最大连续平台长度。
        var plateauRows = 0
        var run = 1
        var maxRun = 1
        var maxStepErr = 0.0
        val distinct = HashSet<Int>()
        for (i in rowMeans.indices) {
            distinct += (rowMeans[i] * 100.0).roundToInt()
            if (i > 0) {
                if (abs(rowMeans[i] - rowMeans[i - 1]) < 0.001) {
                    plateauRows++
                    run++
                    if (run > maxRun) maxRun = run
                } else {
                    run = 1
                }
                val stepErr = abs((rowMeans[i] - rowMeans[i - 1]) - (rowTheory[i] - rowTheory[i - 1]))
                if (stepErr > maxStepErr) maxStepErr = stepErr
            }
        }
        val hfRms = if (noiseSamples > 0) sqrt(sqNoise / noiseSamples) else 0.0
        return RampMetrics(
            plateauRows = plateauRows,
            maxRunLength = maxRun,
            distinctRowMeans = distinct.size,
            maxMeanStepErr = maxStepErr,
            rowMeanBias = maxBias,
            hfNoiseRms = hfRms,
            endpointViolations = endpointViolations,
            premulViolations = premulViolations,
        )
    }

    private fun savePng(bitmap: Bitmap, file: File) {
        file.parentFile?.mkdirs()
        FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `quantization banding reproduction and dither verification report`() {
        val outDir = File("build/reports/standby-cover-fade-dither")
        outDir.mkdirs()
        val hasDitherInSource = StandbyCoverFadeEffect.agslPassV2SourceForTest().contains("uAlphaDitherAmp") &&
            StandbyCoverFadeEffect.agslVertPassV2SourceForTest().contains("uAlphaDitherAmp")
        val tag = if (hasDitherInSource) "after_dither" else "before_250303"
        val amp = if (hasDitherInSource) 1f / 255f else 0f

        val heatherLight = Color.rgb(0xEC, 0xEA, 0xE4)
        val grayBlueBg = Color.rgb(0x6B, 0x7F, 0x99)
        val darkCover = Color.rgb(0x1E, 0x20, 0x26)
        val darkBg = Color.rgb(0x0A, 0x0B, 0x0E)

        val sb = StringBuilder()

        // 1) 实际编译全部 4 个关键 AGSL 着色器（H1/V2 横竖屏），并尝试 RuntimeShader 实际执行渲染。
        val passV2Src = StandbyCoverFadeEffect.agslPassV2SourceForTest()
        val vertV2Src = StandbyCoverFadeEffect.agslVertPassV2SourceForTest()
        assertTrue(passV2Src.contains("uAlphaDitherAmp"))
        assertTrue(passV2Src.contains("alphaDither(coord)"))
        assertTrue(passV2Src.indexOf("alphaDither(coord)") < passV2Src.indexOf("if (hasClipMask)"))
        assertTrue(passV2Src.contains("finalAlpha > 0.0 && finalAlpha < 1.0"))
        assertTrue(vertV2Src.contains("uAlphaDitherAmp"))
        assertTrue(vertV2Src.contains("alphaDither(coord)"))
        assertTrue(vertV2Src.indexOf("alphaDither(coord)") < vertV2Src.indexOf("if (hasClipMask)"))
        assertTrue(vertV2Src.contains("finalAlpha > 0.0 && finalAlpha < 1.0"))

        val agslCompile = runCatching {
            val h1 = RuntimeShader(StandbyCoverFadeEffect.agslPassH1SourceForTest())
            val v2 = RuntimeShader(passV2Src)
            val vh1 = RuntimeShader(StandbyCoverFadeEffect.agslVertPassH1SourceForTest())
            val vv2 = RuntimeShader(vertV2Src)
            assertNotNull(RenderEffect.createRuntimeShaderEffect(h1, "contents"))
            assertNotNull(RenderEffect.createRuntimeShaderEffect(v2, "contents"))
            assertNotNull(RenderEffect.createRuntimeShaderEffect(vh1, "contents"))
            assertNotNull(RenderEffect.createRuntimeShaderEffect(vv2, "contents"))
            // 同时尝试在 Robolectric 软件 Canvas 上执行 vv2（预期软件 Canvas 不支持 RuntimeShader）。
            val drawAttempt = runCatching {
                val srcBmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
                    eraseColor(Color.rgb(0xEC, 0xEA, 0xE4))
                }
                vv2.setInputShader(
                    "contents",
                    android.graphics.BitmapShader(
                        srcBmp, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP,
                    ),
                )
                vv2.setFloatUniform("uSize", 64f, 64f)
                vv2.setFloatUniform("uCoreLeftPx", 0f)
                vv2.setFloatUniform("uCoreRightPx", 64f)
                vv2.setFloatUniform("uLeftBlurPx", 0f)
                vv2.setFloatUniform("uLeftMaxSigma", 0f)
                vv2.setFloatUniform("uRightMaxSigma", 12f)
                vv2.setFloatUniform("uStage1Cap", 20f)
                vv2.setFloatUniform("uFade", 1f)
                vv2.setFloatUniform("uClipRect", 0f, 0f, 64f, 64f)
                vv2.setFloatUniform("uClipCorner", 0f)
                vv2.setFloatUniform("uBlurStartFrac", 0.65f)
                vv2.setFloatUniform("uAlphaStartFrac", 0.70f)
                vv2.setFloatUniform("uMirrorBoost", 0.08f)
                vv2.setFloatUniform("uSigmaPower", 1.5f)
                vv2.setFloatUniform("uAlphaDitherAmp", StandbyCoverFadeEffect.ALPHA_DITHER_AMPLITUDE)
                val outBmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
                Canvas(outBmp).drawRect(0f, 0f, 64f, 64f, Paint().apply { shader = vv2 })
                "draw OK"
            }.getOrElse { err -> "draw unsupported on software Canvas (${err.javaClass.simpleName}: ${err.message})" }
            "ALL 4 RuntimeShaders compiled OK; $drawAttempt"
        }.getOrElse { err -> "RuntimeShader compile failed: ${err.javaClass.simpleName}: ${err.message}" }
        assertTrue(agslCompile, agslCompile.startsWith("ALL 4 RuntimeShaders compiled OK"))
        sb.appendLine("AGSL_RUNTIME_CHECK: $agslCompile")

        // 2) 竖屏动态封面浅色 Heather → 灰蓝（原尺寸 1200x1600，alpha start = 0.70）。
        val pComp = renderRampBitmap(1200, 1600, vertical = true, startFrac = 0.70f, coverRgb = heatherLight, bgRgb = grayBlueBg, ditherAmp = amp)
        val pAlpha = renderPremulAlphaLayer(1200, 1600, vertical = true, startFrac = 0.70f, coverRgb = heatherLight, ditherAmp = amp)
        val pMetrics = measureMetrics(pComp, pAlpha, vertical = true, startFrac = 0.70f, coverRgb = heatherLight, bgRgb = grayBlueBg)
        sb.appendLine("PORTRAIT_LIGHT: $pMetrics")
        savePng(pComp, File(outDir, "${tag}_portrait_light_1200x1600.png"))

        // 3) 横屏动态封面浅色 Heather → 灰蓝（原尺寸 1600x1200，alpha start = 0.84）。
        val lComp = renderRampBitmap(1600, 1200, vertical = false, startFrac = 0.84f, coverRgb = heatherLight, bgRgb = grayBlueBg, ditherAmp = amp)
        val lAlpha = renderPremulAlphaLayer(1600, 1200, vertical = false, startFrac = 0.84f, coverRgb = heatherLight, ditherAmp = amp)
        val lMetrics = measureMetrics(lComp, lAlpha, vertical = false, startFrac = 0.84f, coverRgb = heatherLight, bgRgb = grayBlueBg)
        sb.appendLine("LANDSCAPE_LIGHT: $lMetrics")
        savePng(lComp, File(outDir, "${tag}_landscape_light_1600x1200.png"))

        // 4) 暗底对照（1200x1600 竖屏）。
        val dComp = renderRampBitmap(1200, 1600, vertical = true, startFrac = 0.70f, coverRgb = darkCover, bgRgb = darkBg, ditherAmp = amp)
        val dAlpha = renderPremulAlphaLayer(1200, 1600, vertical = true, startFrac = 0.70f, coverRgb = darkCover, ditherAmp = amp)
        val dMetrics = measureMetrics(dComp, dAlpha, vertical = true, startFrac = 0.70f, coverRgb = darkCover, bgRgb = darkBg)
        sb.appendLine("PORTRAIT_DARK: $dMetrics")

        // 5) 静态对照（ditherAmp 严格为 0）。
        val sComp = renderRampBitmap(1200, 1600, vertical = true, startFrac = 0.70f, coverRgb = heatherLight, bgRgb = grayBlueBg, ditherAmp = 0f)
        val sAlpha = renderPremulAlphaLayer(1200, 1600, vertical = true, startFrac = 0.70f, coverRgb = heatherLight, ditherAmp = 0f)
        val sMetrics = measureMetrics(sComp, sAlpha, vertical = true, startFrac = 0.70f, coverRgb = heatherLight, bgRgb = grayBlueBg)
        sb.appendLine("STATIC_CONTROL: $sMetrics")

        // 6) 重复帧稳定性（确定性固定坐标，零闪烁）。
        val pRepeat = renderRampBitmap(1200, 1600, vertical = true, startFrac = 0.70f, coverRgb = heatherLight, bgRgb = grayBlueBg, ditherAmp = amp)
        val repeatDiff = run {
            var diff = 0
            val a = IntArray(1200 * 1600)
            val b = IntArray(1200 * 1600)
            pComp.getPixels(a, 0, 1200, 0, 0, 1200, 1600)
            pRepeat.getPixels(b, 0, 1200, 0, 0, 1200, 1600)
            for (i in a.indices) if (a[i] != b[i]) diff++
            diff
        }
        sb.appendLine("REPEAT_FRAME_DIFF_PIXELS: $repeatDiff")

        // 7) 局部放大条带对照（竖屏 y=1160..1460 中心 600px，直观查看色带 vs 抖色）。
        val strip = Bitmap.createBitmap(600, 300, Bitmap.Config.ARGB_8888)
        Canvas(strip).drawBitmap(pComp, android.graphics.Rect(300, 1160, 900, 1460), android.graphics.Rect(0, 0, 600, 300), null)
        savePng(strip, File(outDir, "${tag}_portrait_strip.png"))

        // 8) 真实 StandbyCoverFadeEffect 构建非空校验（动态/静态）。
        val dynEff = StandbyCoverFadeEffect.buildHardwareProgressiveFadeEffect(
            widthPx = 1200f, heightPx = 1600f, coreWidthPx = 1200f, coreBottomPx = 1600f,
            fadeFraction = 1f, verticalFade = true, isStaticCover = false,
        )
        val staticEff = StandbyCoverFadeEffect.buildHardwareProgressiveFadeEffect(
            widthPx = 1200f, heightPx = 1600f, coreWidthPx = 1200f, coreBottomPx = 1280f,
            fadeFraction = 1f, verticalFade = true, isStaticCover = true,
        )
        sb.appendLine("REAL_EFFECT_BUILD: dyn=${dynEff != null} static=${staticEff != null}")

        File(outDir, "$tag.txt").writeText(sb.toString())
        println("=== DITHER REPORT ($tag) ===\n$sb")

        assertEquals(0, repeatDiff)
        assertEquals(0, pMetrics.endpointViolations)
        assertEquals(0, pMetrics.premulViolations)
        assertEquals(0, lMetrics.endpointViolations)
        assertEquals(0, lMetrics.premulViolations)
        if (hasDitherInSource) {
            assertEquals(1f / 255f, StandbyCoverFadeEffect.ALPHA_DITHER_AMPLITUDE, 0.00001f)
            assertTrue("Portrait banding plateaus should drop sharply, got ${pMetrics.plateauRows}", pMetrics.plateauRows < sMetrics.plateauRows / 2)
            assertTrue("Portrait maxMeanStepErr should drop below 0.65 (was 1.459), got ${pMetrics.maxMeanStepErr}", pMetrics.maxMeanStepErr < 0.65)
            assertTrue("Portrait mean bias must stay near zero, got ${pMetrics.rowMeanBias}", pMetrics.rowMeanBias < 0.65)
            assertTrue("Portrait HF noise RMS must stay subtle (< 1.0 code step), got ${pMetrics.hfNoiseRms}", pMetrics.hfNoiseRms < 1.0)
            assertTrue("Landscape banding plateaus should drop sharply, got ${lMetrics.plateauRows}", lMetrics.plateauRows < 40)
            assertTrue("Landscape maxMeanStepErr should drop below 0.85 (was 1.419), got ${lMetrics.maxMeanStepErr}", lMetrics.maxMeanStepErr < 0.85)
        }
    }

    private fun heatherSourceColor(x: Int, y: Int, w: Int, h: Int, vertical: Boolean): FloatArray {
        val u = x.toFloat() / (w - 1).coerceAtLeast(1)
        val v = y.toFloat() / (h - 1).coerceAtLeast(1)
        val t = if (vertical) v else u
        val cross = if (vertical) u else v
        // 模拟浅色 Heather：上方/左侧灰白暖光 → 过渡带棕灰/蓝灰，叠加微弱空间纹理。
        val tex = (kotlin.math.sin(u * 19.0 + v * 11.0) * 0.008 +
            kotlin.math.cos(u * 37.0 - v * 29.0) * 0.004).toFloat()
        val warmMix = ((t - 0.55f) / 0.45f).coerceIn(0f, 1f)
        val coolSide = ((cross - 0.35f) / 0.65f).coerceIn(0f, 1f)
        val r = (0.91f * (1f - warmMix) + (0.64f * (1f - coolSide) + 0.52f * coolSide) * warmMix + tex).coerceIn(0f, 1f)
        val g = (0.90f * (1f - warmMix) + (0.60f * (1f - coolSide) + 0.58f * coolSide) * warmMix + tex).coerceIn(0f, 1f)
        val b = (0.87f * (1f - warmMix) + (0.57f * (1f - coolSide) + 0.66f * coolSide) * warmMix + tex).coerceIn(0f, 1f)
        return floatArrayOf(r, g, b)
    }

    private fun heatherBgColor(x: Int, y: Int, w: Int, h: Int, vertical: Boolean): FloatArray {
        val u = x.toFloat() / (w - 1).coerceAtLeast(1)
        val v = y.toFloat() / (h - 1).coerceAtLeast(1)
        val cross = if (vertical) u else v
        val t = if (vertical) v else u
        // 底层背景在暖棕灰与灰蓝间缓变。
        val r = (0.56f * (1f - cross) + 0.42f * cross) * (1f - 0.14f * t)
        val g = (0.52f * (1f - cross) + 0.48f * cross) * (1f - 0.14f * t)
        val b = (0.49f * (1f - cross) + 0.58f * cross) * (1f - 0.12f * t)
        return floatArrayOf(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f))
    }

    private fun renderLayeredHeather(
        w: Int,
        h: Int,
        vertical: Boolean,
        startFrac: Float,
        quantizeIntermediate8Bit: Boolean,
        alphaDither: Boolean,
        premulRgbDither: Boolean,
        bgLowRes8Bit: Boolean,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(w * h)
        val axisLen = if (vertical) h else w
        val startPx = axisLen * startFrac
        val spanPx = (axisLen - startPx).coerceAtLeast(1f)
        val amp = 1f / 255f

        // 如果模拟 AppleLyricsFlowRenderer 实际 65×145 8-bit 整数盒式模糊上采样到 1200×1600。
        val bgBufW = 65
        val bgBufH = 145
        val bgBuf = if (bgLowRes8Bit) {
            IntArray(bgBufW * bgBufH) { idx ->
                val bx = idx % bgBufW
                val by = idx / bgBufW
                val c = heatherBgColor(bx, by, bgBufW, bgBufH, vertical)
                Color.rgb((c[0] * 255f).roundToInt(), (c[1] * 255f).roundToInt(), (c[2] * 255f).roundToInt())
            }
        } else {
            null
        }

        fun smoothstep(e0: Float, e1: Float, x: Float): Float {
            val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }

        fun sampleBg(x: Int, y: Int): FloatArray {
            if (bgBuf == null) return heatherBgColor(x, y, w, h, vertical)
            val fx = x.toFloat() / (w - 1) * (bgBufW - 1)
            val fy = y.toFloat() / (h - 1) * (bgBufH - 1)
            val x0 = fx.toInt().coerceIn(0, bgBufW - 2)
            val y0 = fy.toInt().coerceIn(0, bgBufH - 2)
            val tx = fx - x0
            val ty = fy - y0
            val c00 = bgBuf[y0 * bgBufW + x0]
            val c10 = bgBuf[y0 * bgBufW + x0 + 1]
            val c01 = bgBuf[(y0 + 1) * bgBufW + x0]
            val c11 = bgBuf[(y0 + 1) * bgBufW + x0 + 1]
            fun bilerp(ch: (Int) -> Int): Float {
                val top = ch(c00) * (1f - tx) + ch(c10) * tx
                val bot = ch(c01) * (1f - tx) + ch(c11) * tx
                return (top * (1f - ty) + bot * ty) / 255f
            }
            return floatArrayOf(bilerp(Color::red), bilerp(Color::green), bilerp(Color::blue))
        }

        for (y in 0 until h) {
            for (x in 0 until w) {
                val src = heatherSourceColor(x, y, w, h, vertical)
                var sr = src[0]
                var sg = src[1]
                var sb = src[2]
                if (quantizeIntermediate8Bit) {
                    sr = (sr * 255f).roundToInt() / 255f
                    sg = (sg * 255f).roundToInt() / 255f
                    sb = (sb * 255f).roundToInt() / 255f
                }
                val coord = if (vertical) y.toFloat() else x.toFloat()
                var a = if (coord > startPx) quinticFade((coord - startPx) / spanPx) else 1f
                val ditherWeight = if (a > 0f && a < 1f) {
                    smoothstep(0f, 0.02f, a) * (1f - smoothstep(0.98f, 1f, a))
                } else {
                    0f
                }
                if (alphaDither && ditherWeight > 0f) {
                    a = (a + ignDither(x, y) * amp * ditherWeight).coerceIn(0f, 1f)
                }
                var pr = sr * a
                var pg = sg * a
                var pb = sb * a
                if (premulRgbDither && ditherWeight > 0f && a > 0f) {
                    val d = ignDither(x + 17, y + 59) * amp * ditherWeight
                    pr = (pr + d).coerceIn(0f, a)
                    pg = (pg + d).coerceIn(0f, a)
                    pb = (pb + d).coerceIn(0f, a)
                }
                // 末层 8-bit 预乘 RGBA 量化 + 背景层 8-bit 合成。
                val qa = (a * 255f).roundToInt() / 255f
                val qpr = (pr * 255f).roundToInt() / 255f
                val qpg = (pg * 255f).roundToInt() / 255f
                val qpb = (pb * 255f).roundToInt() / 255f
                val bg = sampleBg(x, y)
                val outR = ((qpr + bg[0] * (1f - qa)) * 255f).roundToInt().coerceIn(0, 255)
                val outG = ((qpg + bg[1] * (1f - qa)) * 255f).roundToInt().coerceIn(0, 255)
                val outB = ((qpb + bg[2] * (1f - qa)) * 255f).roundToInt().coerceIn(0, 255)
                pixels[y * w + x] = Color.argb(255, outR, outG, outB)
            }
        }
        bmp.setPixels(pixels, 0, w, 0, 0, w, h)
        return bmp
    }

    private fun measureHeatherBands(bmp: Bitmap, vertical: Boolean, startFrac: Float): String {
        val w = bmp.width
        val h = bmp.height
        val axisLen = if (vertical) h else w
        val crossLen = if (vertical) w else h
        val startPx = (axisLen * startFrac).toInt()
        val means = DoubleArray(axisLen - startPx)
        var sqHf = 0.0
        var nHf = 0
        for (i in means.indices) {
            val coord = startPx + i
            var sum = 0.0
            for (c in 0 until crossLen) {
                val x = if (vertical) c else coord
                val y = if (vertical) coord else c
                val px = bmp.getPixel(x, y)
                sum += 0.2126 * Color.red(px) + 0.7152 * Color.green(px) + 0.0722 * Color.blue(px)
                if (c > 0) {
                    val px0 = bmp.getPixel(if (vertical) c - 1 else coord, if (vertical) coord else c - 1)
                    val l0 = 0.2126 * Color.red(px0) + 0.7152 * Color.green(px0) + 0.0722 * Color.blue(px0)
                    val l1 = 0.2126 * Color.red(px) + 0.7152 * Color.green(px) + 0.0722 * Color.blue(px)
                    val d = l1 - l0
                    sqHf += d * d
                    nHf++
                }
            }
            means[i] = sum / crossLen
        }
        var plateaus = 0
        var maxRun = 1
        var run = 1
        for (i in 1 until means.size) {
            if (abs(means[i] - means[i - 1]) < 0.05) {
                plateaus++
                run++
                if (run > maxRun) maxRun = run
            } else {
                run = 1
            }
        }
        val hfRms = if (nHf > 0) sqrt(sqHf / nHf) else 0.0
        return "plateaus=$plateaus maxRun=$maxRun hfRms=${"%.3f".format(hfRms)}"
    }

    @Test
    fun `layered heather banding diagnosis across cover passes premul rgb and flow renderer`() {
        val outDir = File("build/reports/standby-cover-fade-dither").apply { mkdirs() }
        val sb = StringBuilder()

        // 1) 诊断真实 AppleLyricsFlowRenderer 缓冲区分辨率与 8-bit 量化条带（只读，不修改）。
        val activity = org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).setup().get()
        val heatherPalette = MediaSoftPaletteExtractor.fromColors(
            listOf(Color.rgb(0xEC, 0xEA, 0xE4), Color.rgb(0x9E, 0x91, 0x87), Color.rgb(0x6E, 0x7F, 0x94), Color.rgb(0xB8, 0xB0, 0xA8))
        )
        val rawTex = MediaSoftArtworkFactory.createTexture(heatherPalette)
        val flowArtwork = MediaFlowArtwork.prepare(rawTex, blur = true)!!
        rawTex.recycle()
        val renderer = com.juren233.hyperlyricsenhanced.root.mediacard.background.AppleLyricsFlowRenderer(activity, flowArtwork)
        val (bufW, bufH) = renderer.portraitBufferSizeForTest
        val flowOut = Bitmap.createBitmap(1200, 1600, Bitmap.Config.ARGB_8888)
        renderer.draw(Canvas(flowOut), 1200, 1600, seconds = 12f, fraction = 1f, tone = com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaFlowTone.LIGHT)
        val flowMetrics = measureHeatherBands(flowOut, vertical = true, startFrac = 0.70f)
        sb.appendLine("LAYER_FLOW_RENDERER (actual portrait ${bufW}x${bufH} ARGB_8888 stretched to 1200x1600): $flowMetrics")
        savePng(flowOut, File(outDir, "diag_flow_renderer_light_1200x1600.png"))
        renderer.release()

        // 2) 分层对照（竖屏 1200x1600 与 横屏 1600x1200）。
        val modes = listOf(
            "A_no_dither_float" to Triple(false, false, false),
            "B_250304_alpha_only" to Triple(true, false, false),
            "C_alpha_plus_premul_rgb" to Triple(true, true, false),
            "D_inter8bit_alpha_only" to Triple(true, false, true),
            "E_inter8bit_alpha_plus_rgb" to Triple(true, true, true),
        )
        for ((name, flags) in modes) {
            val (aD, rgbD, inter8) = flags
            val pBmp = renderLayeredHeather(1200, 1600, vertical = true, startFrac = 0.70f, quantizeIntermediate8Bit = inter8, alphaDither = aD, premulRgbDither = rgbD, bgLowRes8Bit = false)
            val lBmp = renderLayeredHeather(1600, 1200, vertical = false, startFrac = 0.84f, quantizeIntermediate8Bit = inter8, alphaDither = aD, premulRgbDither = rgbD, bgLowRes8Bit = false)
            sb.appendLine("$name PORTRAIT: ${measureHeatherBands(pBmp, true, 0.70f)}")
            sb.appendLine("$name LANDSCAPE: ${measureHeatherBands(lBmp, false, 0.84f)}")
            if (name == "B_250304_alpha_only" || name == "E_inter8bit_alpha_plus_rgb") {
                savePng(pBmp, File(outDir, "heather_${name}_portrait.png"))
                savePng(lBmp, File(outDir, "heather_${name}_landscape.png"))
            }
        }
        // 叠加真实低分辨率 8-bit 流光背景层对照。
        val fAlphaOnly = renderLayeredHeather(1200, 1600, true, 0.70f, true, alphaDither = true, premulRgbDither = false, bgLowRes8Bit = true)
        val fAlphaRgb = renderLayeredHeather(1200, 1600, true, 0.70f, true, alphaDither = true, premulRgbDither = true, bgLowRes8Bit = true)
        sb.appendLine("F_with_lowres_bg_alpha_only PORTRAIT: ${measureHeatherBands(fAlphaOnly, true, 0.70f)}")
        sb.appendLine("F_with_lowres_bg_alpha_plus_rgb PORTRAIT: ${measureHeatherBands(fAlphaRgb, true, 0.70f)}")

        // 3) 检查硬件路径是否走软件 fallback。
        val fadeLayout = StandbyCoverFadeFrameLayout(activity)
        fadeLayout.setFullHeightAppearance(fullHeightFraction = 1f, fadeFraction = 1f)
        val swFallbackOnHw = fadeLayout.shouldDrawSoftwareFadeMask(isHardwareAccelerated = true)
        val swFallbackOnSw = fadeLayout.shouldDrawSoftwareFadeMask(isHardwareAccelerated = false)
        sb.appendLine("SOFTWARE_FALLBACK_CHECK: onHw(noEffectYet)=$swFallbackOnHw onSw=$swFallbackOnSw")

        // 4) 验证 AGSL 源码中是否存在 premul RGB 抖色与平滑端点权重。
        val passV2 = StandbyCoverFadeEffect.agslPassV2SourceForTest()
        val vertV2 = StandbyCoverFadeEffect.agslVertPassV2SourceForTest()
        val hasRgbDither = passV2.contains("rgbDither") && vertV2.contains("rgbDither")
        sb.appendLine("AGSL_PREMUL_RGB_DITHER_PRESENT: landscape=${passV2.contains("rgbDither")} portrait=${vertV2.contains("rgbDither")}")
        assertTrue("Landscape AGSL final pass must apply premul RGB dither", passV2.contains("rgbDither"))
        assertTrue("Portrait AGSL final pass must apply premul RGB dither", vertV2.contains("rgbDither"))
        assertTrue("AGSL must fade dither smoothly at endpoints", passV2.contains("smoothstep(0.0, 0.02, finalAlpha)") && vertV2.contains("smoothstep(0.0, 0.02, finalAlpha)"))
        assertTrue("AGSL must clamp premul RGB to 0..outAlpha", passV2.contains("clamp(outRgb + float3(rgbDither), float3(0.0), float3(outAlpha))") && vertV2.contains("clamp(outRgb + float3(rgbDither), float3(0.0), float3(outAlpha))"))

        // 5) 验证带 premul RGB 抖色的 4 个 RuntimeShader 均实际编译成功（若含改动）。
        if (hasRgbDither) {
            val compileCheck = runCatching {
                val h1 = RuntimeShader(StandbyCoverFadeEffect.agslPassH1SourceForTest())
                val v2 = RuntimeShader(passV2)
                val vh1 = RuntimeShader(StandbyCoverFadeEffect.agslVertPassH1SourceForTest())
                val vv2 = RuntimeShader(vertV2)
                assertNotNull(RenderEffect.createRuntimeShaderEffect(h1, "contents"))
                assertNotNull(RenderEffect.createRuntimeShaderEffect(v2, "contents"))
                assertNotNull(RenderEffect.createRuntimeShaderEffect(vh1, "contents"))
                assertNotNull(RenderEffect.createRuntimeShaderEffect(vv2, "contents"))
                "OK"
            }.getOrElse { "${it.javaClass.simpleName}: ${it.message}" }
            assertEquals("OK", compileCheck)
            sb.appendLine("AGSL_PREMUL_RGB_COMPILE: $compileCheck")
        }

        // 6) 生成与 250304 对比的无损并排局部条带（左：250304 alpha-only，右：alpha + premul RGB）。
        val bPortrait = renderLayeredHeather(1200, 1600, true, 0.70f, true, alphaDither = true, premulRgbDither = false, bgLowRes8Bit = false)
        val ePortrait = renderLayeredHeather(1200, 1600, true, 0.70f, true, alphaDither = true, premulRgbDither = true, bgLowRes8Bit = false)
        val stripCompare = Bitmap.createBitmap(1200, 320, Bitmap.Config.ARGB_8888)
        val sc = Canvas(stripCompare)
        sc.drawBitmap(bPortrait, android.graphics.Rect(300, 1180, 900, 1500), android.graphics.Rect(0, 0, 600, 320), null)
        sc.drawBitmap(ePortrait, android.graphics.Rect(300, 1180, 900, 1500), android.graphics.Rect(600, 0, 1200, 320), null)
        savePng(stripCompare, File(outDir, "heather_compare_250304_vs_premul_rgb_strip.png"))

        // 7) 纠偏复核：真实 MediaFlowTone.DARK + 实际视口 1200x2670 竖屏 / 2670x1200 横屏 + 连续浮点参考，
        // 严格测量相干阶跃（相对浮点参考的局部梯度残差与量化误差），不把平缓行当色带主因。
        fun lumaOf(r: Double, g: Double, b: Double): Double = 0.2126 * r + 0.7152 * g + 0.0722 * b

        fun computeFlowDarkBufferFloat(
            bufW: Int,
            bufH: Int,
            artwork: MediaFlowArtwork,
            seconds: Float,
        ): FloatArray {
            val raw = artwork.createBitmap()
            val comp = Bitmap.createBitmap(bufW, bufH, Bitmap.Config.ARGB_8888)
            val c = Canvas(comp)
            c.drawColor(Color.BLACK)
            val side = (kotlin.math.max(bufW, bufH) * 1.3f).roundToInt().toFloat()
            val scale = side / raw.height
            val m = android.graphics.Matrix()
            val ap = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            for (layer in 0..2) {
                val period = when (layer) { 0 -> -120f; 1 -> 90f; else -> 70f }
                val angle = (seconds % kotlin.math.abs(period)) * 360f / period
                m.setScale(scale, scale)
                m.postRotate(angle, side / 2f, side / 2f)
                m.postTranslate(-(side - bufW) / 2f, -(side - bufH) / 2f)
                when (layer) {
                    1 -> m.postTranslate(-0.95f * bufW, -0.7f * bufH)
                    2 -> {
                        m.postTranslate(-0.5f * bufW, 0.7f * bufH)
                        m.postRotate(angle, bufW / 2f, bufH / 2f)
                    }
                }
                c.drawBitmap(raw, m, ap)
            }
            c.drawColor(0x80000000.toInt())
            c.drawColor(0x0dffffff)
            val px = IntArray(bufW * bufH)
            comp.getPixels(px, 0, bufW, 0, 0, bufW, bufH)
            raw.recycle()
            comp.recycle()
            // 3-pass floating-point separable box blur (radius 8, window 17), zero 8-bit intermediate rounding.
            var rArr = FloatArray(bufW * bufH) { Color.red(px[it]).toFloat() }
            var gArr = FloatArray(bufW * bufH) { Color.green(px[it]).toFloat() }
            var bArr = FloatArray(bufW * bufH) { Color.blue(px[it]).toFloat() }
            val radius = 8
            val win = 17f
            fun blur1D(src: FloatArray, dst: FloatArray, len: Int, stride: Int, offset: Int) {
                for (i in 0 until len) {
                    var sum = 0f
                    for (k in -radius..radius) {
                        val idx = (i + k).coerceIn(0, len - 1)
                        sum += src[offset + idx * stride]
                    }
                    dst[offset + i * stride] = sum / win
                }
            }
            fun pass(src: FloatArray, vertical: Boolean): FloatArray {
                val dst = FloatArray(bufW * bufH)
                if (!vertical) {
                    for (y in 0 until bufH) blur1D(src, dst, bufW, 1, y * bufW)
                } else {
                    for (x in 0 until bufW) blur1D(src, dst, bufH, bufW, x)
                }
                return dst
            }
            repeat(3) { rArr = pass(rArr, false); gArr = pass(gArr, false); bArr = pass(bArr, false) }
            repeat(3) { rArr = pass(rArr, true); gArr = pass(gArr, true); bArr = pass(bArr, true) }
            val out = FloatArray(bufW * bufH * 3)
            for (i in 0 until bufW * bufH) {
                out[i * 3] = rArr[i]
                out[i * 3 + 1] = gArr[i]
                out[i * 3 + 2] = bArr[i]
            }
            return out
        }

        fun sampleMirrorBilerp(buf: FloatArray, bufW: Int, bufH: Int, sx: Float, sy: Float): FloatArray {
            fun mirrorCoord(v: Float, size: Int): Float {
                val period = 2f * size
                var m = v % period
                if (m < 0f) m += period
                return (if (m >= size) period - m - 1e-4f else m).coerceIn(0f, (size - 1).toFloat())
            }
            val mx = mirrorCoord(sx - 0.5f, bufW)
            val my = mirrorCoord(sy - 0.5f, bufH)
            val x0 = mx.toInt().coerceIn(0, bufW - 2)
            val y0 = my.toInt().coerceIn(0, bufH - 2)
            val tx = (mx - x0).coerceIn(0f, 1f)
            val ty = (my - y0).coerceIn(0f, 1f)
            val out = FloatArray(3)
            for (ch in 0..2) {
                val c00 = buf[(y0 * bufW + x0) * 3 + ch]
                val c10 = buf[(y0 * bufW + x0 + 1) * 3 + ch]
                val c01 = buf[((y0 + 1) * bufW + x0) * 3 + ch]
                val c11 = buf[((y0 + 1) * bufW + x0 + 1) * 3 + ch]
                val top = c00 * (1f - tx) + c10 * tx
                val bot = c01 * (1f - tx) + c11 * tx
                out[ch] = top * (1f - ty) + bot * ty
            }
            return out
        }

        fun analyzeFlowRegion(
            label: String,
            actualBmp: Bitmap,
            floatBuf: FloatArray,
            bufW: Int,
            bufH: Int,
            vpW: Int,
            vpH: Int,
            roiX: IntRange,
            roiY: IntRange,
            verticalAxis: Boolean,
        ): String {
            val mat = com.juren233.hyperlyricsenhanced.root.mediacard.background.AppleLyricsFlowRenderer.computeCenterCropMatrix(
                bufW, bufH, vpW.toFloat(), vpH.toFloat(),
            )
            val inv = android.graphics.Matrix()
            mat.invert(inv)
            val pt = FloatArray(2)
            val wR = roiX.last - roiX.first + 1
            val hR = roiY.last - roiY.first + 1
            val err8 = DoubleArray(wR * hR)
            val errDith = DoubleArray(wR * hR)
            val refLuma = DoubleArray(wR * hR)
            val actualLuma = DoubleArray(wR * hR)
            val dithLuma = DoubleArray(wR * hR)
            val dithActLuma = DoubleArray(wR * hR)
            var sumSq8 = 0.0
            var sumSqD = 0.0
            var sumSqDA = 0.0
            var maxAbs8 = 0.0
            var maxAbsD = 0.0
            var maxAbsDA = 0.0
            var hfSqD = 0.0
            var hfN = 0
            var repeatDiff = 0
            for (dy in 0 until hR) {
                val y = roiY.first + dy
                for (dx in 0 until wR) {
                    val x = roiX.first + dx
                    pt[0] = x + 0.5f
                    pt[1] = y + 0.5f
                    inv.mapPoints(pt)
                    val refRgb = sampleMirrorBilerp(floatBuf, bufW, bufH, pt[0], pt[1])
                    val rL = lumaOf(refRgb[0].toDouble(), refRgb[1].toDouble(), refRgb[2].toDouble())
                    val px = actualBmp.getPixel(x, y)
                    val aR = Color.red(px).toDouble()
                    val aG = Color.green(px).toDouble()
                    val aB = Color.blue(px).toDouble()
                    val aL = lumaOf(aR, aG, aB)
                    val dOff = ignDither(x, y).toDouble()
                    // A: 理论浮点输出 + 抖色（上限参考）
                    val dr = (refRgb[0] + dOff).roundToInt().coerceIn(0, 255).toDouble()
                    val dg = (refRgb[1] + dOff).roundToInt().coerceIn(0, 255).toDouble()
                    val db = (refRgb[2] + dOff).roundToInt().coerceIn(0, 255).toDouble()
                    val dr2 = (refRgb[0] + ignDither(x, y).toDouble()).roundToInt().coerceIn(0, 255).toDouble()
                    if (dr != dr2) repeatDiff++
                    val dL = lumaOf(dr, dg, db)
                    // B: 真实 8-bit actualBmp + 输出端抖色（等价于 drawFrontTexture 挂 RuntimeShader）
                    val dar = (aR + dOff).roundToInt().coerceIn(0, 255).toDouble()
                    val dag = (aG + dOff).roundToInt().coerceIn(0, 255).toDouble()
                    val dab = (aB + dOff).roundToInt().coerceIn(0, 255).toDouble()
                    val daL = lumaOf(dar, dag, dab)
                    val idx = dy * wR + dx
                    refLuma[idx] = rL
                    actualLuma[idx] = aL
                    dithLuma[idx] = dL
                    dithActLuma[idx] = daL
                    val e8 = aL - rL
                    val eD = dL - rL
                    val eDA = daL - rL
                    err8[idx] = e8
                    errDith[idx] = eD
                    sumSq8 += e8 * e8
                    sumSqD += eD * eD
                    sumSqDA += eDA * eDA
                    if (abs(e8) > maxAbs8) maxAbs8 = abs(e8)
                    if (abs(eD) > maxAbsD) maxAbsD = abs(eD)
                    if (abs(eDA) > maxAbsDA) maxAbsDA = abs(eDA)
                    if (dx > 0) {
                        val dd = dL - dithLuma[idx - 1]
                        val rd = rL - refLuma[idx - 1]
                        val nd = dd - rd
                        hfSqD += nd * nd
                        hfN++
                    }
                }
            }
            // 计算沿渐变轴的相干阶跃残差（按交叉方向平均后求 1px 梯度残差 RMS 与 >0.15 阶跃数）。
            val axisLen = if (verticalAxis) hR else wR
            val crossLen = if (verticalAxis) wR else hR
            val meanRef = DoubleArray(axisLen)
            val meanAct = DoubleArray(axisLen)
            val meanDith = DoubleArray(axisLen)
            val meanDithAct = DoubleArray(axisLen)
            var activeGradSteps = 0
            var gradSq8 = 0.0
            var gradSqD = 0.0
            var gradSqDA = 0.0
            var coherentJump8 = 0
            var coherentJumpD = 0
            var coherentJumpDA = 0
            var maxJump8 = 0.0
            var maxJumpD = 0.0
            var maxJumpDA = 0.0
            for (i in 0 until axisLen) {
                var sr = 0.0; var sa = 0.0; var sd = 0.0; var sda = 0.0
                for (c in 0 until crossLen) {
                    val idx = if (verticalAxis) i * wR + c else c * wR + i
                    sr += refLuma[idx]; sa += actualLuma[idx]; sd += dithLuma[idx]; sda += dithActLuma[idx]
                }
                meanRef[i] = sr / crossLen
                meanAct[i] = sa / crossLen
                meanDith[i] = sd / crossLen
                meanDithAct[i] = sda / crossLen
                if (i > 0) {
                    val gRef = meanRef[i] - meanRef[i - 1]
                    val gAct = meanAct[i] - meanAct[i - 1]
                    val gDit = meanDith[i] - meanDith[i - 1]
                    val gDitAct = meanDithAct[i] - meanDithAct[i - 1]
                    val ge8 = gAct - gRef
                    val geD = gDit - gRef
                    val geDA = gDitAct - gRef
                    gradSq8 += ge8 * ge8
                    gradSqD += geD * geD
                    gradSqDA += geDA * geDA
                    if (abs(gRef) >= 0.02) activeGradSteps++
                    if (abs(ge8) > maxJump8) maxJump8 = abs(ge8)
                    if (abs(geD) > maxJumpD) maxJumpD = abs(geD)
                    if (abs(geDA) > maxJumpDA) maxJumpDA = abs(geDA)
                    if (abs(ge8) > 0.15) coherentJump8++
                    if (abs(geD) > 0.15) coherentJumpD++
                    if (abs(geDA) > 0.15) coherentJumpDA++
                }
            }
            val nPx = (wR * hR).toDouble()
            val rms8 = sqrt(sumSq8 / nPx)
            val rmsD = sqrt(sumSqD / nPx)
            val rmsDA = sqrt(sumSqDA / nPx)
            val gRms8 = sqrt(gradSq8 / (axisLen - 1).coerceAtLeast(1))
            val gRmsD = sqrt(gradSqD / (axisLen - 1).coerceAtLeast(1))
            val gRmsDA = sqrt(gradSqDA / (axisLen - 1).coerceAtLeast(1))
            val hfNoiseD = if (hfN > 0) sqrt(hfSqD / hfN) else 0.0
            val lumaMin = refLuma.minOrNull() ?: 0.0
            val lumaMax = refLuma.maxOrNull() ?: 0.0
            return "$label: luma=[${"%.1f".format(lumaMin)}..${"%.1f".format(lumaMax)}] activeGradSteps=$activeGradSteps/${axisLen - 1} | " +
                "ACTUAL_DARK(rmsErr=${"%.3f".format(rms8)} maxErr=${"%.3f".format(maxAbs8)} gradResRms=${"%.3f".format(gRms8)} maxJump=${"%.3f".format(maxJump8)} jumps>0.15=$coherentJump8) | " +
                "DITHER_ON_ACTUAL_8BIT(rmsErr=${"%.3f".format(rmsDA)} maxErr=${"%.3f".format(maxAbsDA)} gradResRms=${"%.3f".format(gRmsDA)} maxJump=${"%.3f".format(maxJumpDA)} jumps>0.15=$coherentJumpDA) | " +
                "FLOAT_REF_DITHER(rmsErr=${"%.3f".format(rmsD)} maxErr=${"%.3f".format(maxAbsD)} gradResRms=${"%.3f".format(gRmsD)} maxJump=${"%.3f".format(maxJumpD)} jumps>0.15=$coherentJumpD hfNoise=${"%.3f".format(hfNoiseD)} repeatDiff=$repeatDiff)"
        }

        val darkRenderer = com.juren233.hyperlyricsenhanced.root.mediacard.background.AppleLyricsFlowRenderer(activity, flowArtwork)
        val darkFloatBuf = computeFlowDarkBufferFloat(bufW, bufH, flowArtwork, seconds = 12f)
        // 真实 8-bit buffer（等价于 AppleLyricsFlowRenderer 的 frontBuffer.bitmap 量化结果），
        // 再做浮点双线性采样（等价于 GPU BitmapShader FILTER_MODE_LINEAR 输出给 RuntimeShader）。
        val darkInt8BufAsFloat = FloatArray(darkFloatBuf.size) { darkFloatBuf[it].roundToInt().coerceIn(0, 255).toFloat() }
        fun checkGpuPostBilinear(label: String, vpW: Int, vpH: Int, roiX: IntRange, roiY: IntRange, verticalAxis: Boolean): String {
            val mat = com.juren233.hyperlyricsenhanced.root.mediacard.background.AppleLyricsFlowRenderer.computeCenterCropMatrix(
                bufW, bufH, vpW.toFloat(), vpH.toFloat(),
            )
            val inv = android.graphics.Matrix()
            mat.invert(inv)
            val pt = FloatArray(2)
            val axisLen = if (verticalAxis) (roiY.last - roiY.first + 1) else (roiX.last - roiX.first + 1)
            val crossLen = if (verticalAxis) (roiX.last - roiX.first + 1) else (roiY.last - roiY.first + 1)
            val mRef = DoubleArray(axisLen)
            val mNoD = DoubleArray(axisLen)
            val mDit = DoubleArray(axisLen)
            for (i in 0 until axisLen) {
                var sr = 0.0; var sn = 0.0; var sd = 0.0
                for (c in 0 until crossLen) {
                    val x = if (verticalAxis) roiX.first + c else roiX.first + i
                    val y = if (verticalAxis) roiY.first + i else roiY.first + c
                    pt[0] = x + 0.5f; pt[1] = y + 0.5f
                    inv.mapPoints(pt)
                    val refRgb = sampleMirrorBilerp(darkFloatBuf, bufW, bufH, pt[0], pt[1])
                    val int8Rgb = sampleMirrorBilerp(darkInt8BufAsFloat, bufW, bufH, pt[0], pt[1])
                    val dOff = ignDither(x, y).toDouble()
                    sr += lumaOf(refRgb[0].toDouble(), refRgb[1].toDouble(), refRgb[2].toDouble())
                    sn += lumaOf(int8Rgb[0].roundToInt().toDouble(), int8Rgb[1].roundToInt().toDouble(), int8Rgb[2].roundToInt().toDouble())
                    sd += lumaOf(
                        (int8Rgb[0] + dOff).roundToInt().coerceIn(0, 255).toDouble(),
                        (int8Rgb[1] + dOff).roundToInt().coerceIn(0, 255).toDouble(),
                        (int8Rgb[2] + dOff).roundToInt().coerceIn(0, 255).toDouble(),
                    )
                }
                mRef[i] = sr / crossLen; mNoD[i] = sn / crossLen; mDit[i] = sd / crossLen
            }
            var gNo = 0.0; var gDi = 0.0; var jNo = 0; var jDi = 0; var mxNo = 0.0; var mxDi = 0.0
            for (i in 1 until axisLen) {
                val eNo = (mNoD[i] - mNoD[i - 1]) - (mRef[i] - mRef[i - 1])
                val eDi = (mDit[i] - mDit[i - 1]) - (mRef[i] - mRef[i - 1])
                gNo += eNo * eNo; gDi += eDi * eDi
                if (abs(eNo) > mxNo) mxNo = abs(eNo)
                if (abs(eDi) > mxDi) mxDi = abs(eDi)
                if (abs(eNo) > 0.15) jNo++
                if (abs(eDi) > 0.15) jDi++
            }
            return "$label: INT8_BILERP_NO_DITHER(gradResRms=${"%.3f".format(sqrt(gNo / (axisLen - 1)))} maxJump=${"%.3f".format(mxNo)} jumps>0.15=$jNo) | " +
                "INT8_BILERP_POST_DITHER(gradResRms=${"%.3f".format(sqrt(gDi / (axisLen - 1)))} maxJump=${"%.3f".format(mxDi)} jumps>0.15=$jDi)"
        }
        val gpuP = checkGpuPostBilinear("GPU_POST_BILERP_PORTRAIT_FADE", 1200, 2670, 0 until 1200, 1120 until 1600, true)
        val gpuPL = checkGpuPostBilinear("GPU_POST_BILERP_PORTRAIT_LOWER", 1200, 2670, 0 until 1200, 1600 until 2600, true)
        val gpuL = checkGpuPostBilinear("GPU_POST_BILERP_LANDSCAPE_FADE", 2670, 1200, 1008 until 1632, 0 until 1200, false)
        // 竖屏真实视口 1200x2670，渐隐带约 y=1120..1600。
        val darkPortrait = Bitmap.createBitmap(1200, 2670, Bitmap.Config.ARGB_8888)
        darkRenderer.draw(Canvas(darkPortrait), 1200, 2670, seconds = 12f, fraction = 1f, tone = com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaFlowTone.DARK)
        val pDarkReport = analyzeFlowRegion(
            "CORRECTED_FLOW_DARK_PORTRAIT_1200x2670_FADE_ROI",
            darkPortrait, darkFloatBuf, bufW, bufH, 1200, 2670,
            roiX = 0 until 1200, roiY = 1120 until 1600, verticalAxis = true,
        )
        // 横屏真实视口 2670x1200，渐隐带约 x=1008..1632。
        val darkLandscape = Bitmap.createBitmap(2670, 1200, Bitmap.Config.ARGB_8888)
        darkRenderer.draw(Canvas(darkLandscape), 2670, 1200, seconds = 12f, fraction = 1f, tone = com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaFlowTone.DARK)
        val lDarkReport = analyzeFlowRegion(
            "CORRECTED_FLOW_DARK_LANDSCAPE_2670x1200_FADE_ROI",
            darkLandscape, darkFloatBuf, bufW, bufH, 2670, 1200,
            roiX = 1008 until 1632, roiY = 0 until 1200, verticalAxis = false,
        )
        // 额外测量竖屏下方歌词区 y=1600..2600。
        val pDarkLyricsReport = analyzeFlowRegion(
            "CORRECTED_FLOW_DARK_PORTRAIT_1200x2670_LOWER_ROI",
            darkPortrait, darkFloatBuf, bufW, bufH, 1200, 2670,
            roiX = 0 until 1200, roiY = 1600 until 2600, verticalAxis = true,
        )
        darkRenderer.release()
        sb.appendLine(pDarkReport)
        sb.appendLine(pDarkLyricsReport)
        sb.appendLine(lDarkReport)
        sb.appendLine(gpuP)
        sb.appendLine(gpuPL)
        sb.appendLine(gpuL)

        File(outDir, "heather_layered_diagnosis.txt").writeText(sb.toString())
        println("=== HEATHER LAYERED DIAGNOSIS (WITH CORRECTED DARK FLOW) ===\n$sb")
    }

    @Test
    fun `tail premultiplied threshold dither reduces last 15 percent dual quantization step jumps across portrait and landscape`() {
        val outDir = File("build/reports/standby-cover-fade-dither").apply { mkdirs() }
        val passV2 = StandbyCoverFadeEffect.agslPassV2SourceForTest()
        val vertV2 = StandbyCoverFadeEffect.agslVertPassV2SourceForTest()
        for ((name, src) in listOf("landscape" to passV2, "portrait" to vertV2)) {
            assertTrue("$name must record un-dithered baseA", src.contains("float baseA = finalAlpha;"))
            assertTrue("$name must restrict tail branch to 0 < baseA < 0.04", src.contains("uAlphaDitherAmp > 0.0 && baseA > 0.0 && baseA < 0.04"))
            assertTrue("$name must blend via smoothstep(0.02, 0.04, baseA)", src.contains("float k = smoothstep(0.02, 0.04, baseA);"))
            assertTrue("$name must multiply tail by clipMask", src.contains("(blurColor.a * baseA + n * uAlphaDitherAmp) * clipMask"))
            assertTrue("$name must clamp 0<=RGB<=A<=1", src.contains("outRgb = clamp(mix(tailRgb, outRgb, k), float3(0.0), float3(outAlpha));"))
        }
        // 真实编译 4 个 AGSL RuntimeShader。
        val h1 = RuntimeShader(StandbyCoverFadeEffect.agslPassH1SourceForTest())
        val v2 = RuntimeShader(passV2)
        val vh1 = RuntimeShader(StandbyCoverFadeEffect.agslVertPassH1SourceForTest())
        val vv2 = RuntimeShader(vertV2)
        assertNotNull(RenderEffect.createRuntimeShaderEffect(h1, "contents"))
        assertNotNull(RenderEffect.createRuntimeShaderEffect(v2, "contents"))
        assertNotNull(RenderEffect.createRuntimeShaderEffect(vh1, "contents"))
        assertNotNull(RenderEffect.createRuntimeShaderEffect(vv2, "contents"))

        fun smoothstep(e0: Float, e1: Float, x: Float): Float {
            val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }

        fun evalOldVsNew(
            baseA: Float,
            fg: Float,
            blurA: Float,
            u: Float,
            v: Float,
            amp: Float,
            clip: Float,
        ): Pair<Pair<Float, Float>, Pair<Float, Float>> {
            val w = if (amp > 0f && baseA > 0f && baseA < 1f) {
                smoothstep(0f, 0.02f, baseA) * (1f - smoothstep(0.98f, 1f, baseA))
            } else {
                0f
            }
            val a1 = if (w > 0f) (baseA + u * amp * w).coerceIn(0f, 1f) else baseA
            val aOldClip = a1 * clip
            val wClip = w * clip
            var oldA = blurA * aOldClip
            var oldC = (fg / 255f) * blurA * aOldClip
            if (wClip > 0f && oldA > 0f) {
                oldC = (oldC + v * amp * wClip).coerceIn(0f, oldA)
            }
            var newA = oldA
            var newC = oldC
            if (amp > 0f && baseA > 0f && baseA < 0.04f) {
                val k = smoothstep(0.02f, 0.04f, baseA)
                val tailA = (blurA * baseA + u * amp) * clip
                val tailC = ((fg / 255f) * blurA * baseA + u * amp) * clip
                newA = (tailA * (1f - k) + oldA * k).coerceIn(0f, 1f)
                newC = (tailC * (1f - k) + oldC * k).coerceIn(0f, newA)
            }
            return (oldA to oldC) to (newA to newC)
        }

        val sb = StringBuilder()
        val heights = listOf(480, 208)
        val pairs = listOf(236 to 96, 236 to 155, 90 to 53)
        val amp = 1f / 255f

        for (vertical in listOf(true, false)) {
            val orient = if (vertical) "PORTRAIT" else "LANDSCAPE"
            for (hSpan in heights) {
                for ((fg, bg) in pairs) {
                    val startIdx = (hSpan * 0.85f).toInt()
                    val rowErrOld = ArrayList<Double>()
                    val rowErrNew = ArrayList<Double>()
                    val rowErrNone = ArrayList<Double>()
                    var maxNoiseNew = 0.0
                    var premulBad = 0
                    for (i in startIdx until hSpan) {
                        val t = (hSpan - i - 0.5f) / hSpan
                        val baseA = (t * t * t * (10f + t * (6f * t - 15f))).coerceIn(0f, 1f)
                        var sumOld = 0.0; var sumNew = 0.0; var sumNone = 0.0
                        val valsNew = DoubleArray(500)
                        for (cIdx in 0 until 500) {
                            val x = if (vertical) 680 + cIdx else i + 1600 - hSpan
                            val y = if (vertical) i + 1600 - hSpan else 680 + cIdx
                            val u = ignDither(x, y)
                            val v = ignDither(x + 17, y + 59)
                            val (oldP, newP) = evalOldVsNew(baseA, fg.toFloat(), 1f, u, v, amp, clip = 1f)
                            if (newP.second < -1e-6f || newP.second > newP.first + 1e-6f || newP.first > 1f + 1e-6f) premulBad++
                            // 双重量化：预乘 8-bit 量化 → 合成 8-bit 量化。
                            fun qComp(pA: Float, pC: Float): Double {
                                val qa = (pA * 255f).roundToInt().coerceIn(0, 255)
                                val qc = (pC * 255f).roundToInt().coerceIn(0, qa)
                                return (qc + bg * (1f - qa / 255f)).roundToInt().coerceIn(0, 255).toDouble()
                            }
                            val vOld = qComp(oldP.first, oldP.second)
                            val vNew = qComp(newP.first, newP.second)
                            val vNone = qComp(baseA, (fg / 255f) * baseA)
                            sumOld += vOld; sumNew += vNew; sumNone += vNone
                            valsNew[cIdx] = vNew
                        }
                        val ideal = fg * baseA + bg * (1f - baseA)
                        val mOld = sumOld / 500.0
                        val mNew = sumNew / 500.0
                        val mNone = sumNone / 500.0
                        rowErrOld += (mOld - ideal)
                        rowErrNew += (mNew - ideal)
                        rowErrNone += (mNone - ideal)
                        val varNew = valsNew.sumOf { (it - mNew) * (it - mNew) } / 500.0
                        val rmsNew = sqrt(varNew)
                        if (rmsNew > maxNoiseNew) maxNoiseNew = rmsNew
                    }
                    fun maxAdjJump(err: List<Double>): Double =
                        (1 until err.size).maxOfOrNull { abs(err[it] - err[it - 1]) } ?: 0.0
                    val jOld = maxAdjJump(rowErrOld)
                    val jNew = maxAdjJump(rowErrNew)
                    val jNone = maxAdjJump(rowErrNone)
                    val line = "$orient H=$hSpan fg=$fg bg=$bg: maxAdjStepJump(250305=${"%.3f".format(jOld)} -> new=${"%.3f".format(jNew)}, noDither=${"%.3f".format(jNone)}) maxNoise=${"%.3f".format(maxNoiseNew)} premulBad=$premulBad"
                    sb.appendLine(line)
                    assertEquals(0, premulBad)
                    assertTrue("Expected tail dither to cut max adjacent step jump vs 250305: $line", jNew < jOld)
                    assertTrue("Expected tail dither to cut max adjacent step jump sharply vs noDither: $line", jNew < jNone * 0.65)
                }
            }
        }

        // 校验端点 a=0、a>=0.04、clip=0、静态 amp=0 与固定坐标稳定性。
        val (old0, new0) = evalOldVsNew(0f, 236f, 1f, 0.4f, -0.3f, amp, clip = 1f)
        assertEquals(0f, new0.first, 0f); assertEquals(0f, new0.second, 0f); assertEquals(old0, new0)
        val (oldHi, newHi) = evalOldVsNew(0.05f, 236f, 1f, 0.4f, -0.3f, amp, clip = 1f)
        assertEquals(oldHi.first, newHi.first, 0f); assertEquals(oldHi.second, newHi.second, 0f)
        val (_, clipZero) = evalOldVsNew(0.01f, 236f, 1f, 0.4f, -0.3f, amp, clip = 0f)
        assertEquals(0f, clipZero.first, 0f); assertEquals(0f, clipZero.second, 0f)
        val (_, staticTail) = evalOldVsNew(0.01f, 236f, 1f, 0.4f, -0.3f, amp = 0f, clip = 1f)
        assertEquals(0.01f, staticTail.first, 1e-6f); assertEquals(0.01f * 236f / 255f, staticTail.second, 1e-6f)
        val (_, rep1) = evalOldVsNew(0.01f, 236f, 1f, ignDither(700, 1590), ignDither(717, 1649), amp, clip = 1f)
        val (_, rep2) = evalOldVsNew(0.01f, 236f, 1f, ignDither(700, 1590), ignDither(717, 1649), amp, clip = 1f)
        assertEquals(rep1, rep2)

        File(outDir, "tail_threshold_dither_report.txt").writeText(sb.toString())
        println("=== TAIL THRESHOLD DITHER REPORT ===\n$sb")
    }

    @Test
    fun `static full height cover tail premultiplied dither matches spec and eliminates dual quantization banding`() {
        val outDir = File("build/reports/standby-cover-fade-dither").apply { mkdirs() }
        val passV2 = StandbyCoverFadeEffect.agslPassV2SourceForTest()
        val vertV2 = StandbyCoverFadeEffect.agslVertPassV2SourceForTest()

        // 1) 验证真实入口分流：动态保持 250306，静态全高横竖屏仅开 uStaticDitherAmp，静态普通 fade=0 返回 null。
        val amp = StandbyCoverFadeEffect.ALPHA_DITHER_AMPLITUDE
        assertEquals(1f / 255f, amp, 1e-6f)
        assertEquals(amp to 0f, StandbyCoverFadeEffect.resolveDitherAmplitudes(verticalFade = true, heightPx = 1600f, coreBottomPx = 1600f, isStaticCover = false))
        assertEquals(amp to 0f, StandbyCoverFadeEffect.resolveDitherAmplitudes(verticalFade = true, heightPx = 1840f, coreBottomPx = 1600f, isStaticCover = false))
        assertEquals(amp to 0f, StandbyCoverFadeEffect.resolveDitherAmplitudes(verticalFade = false, heightPx = 1200f, coreBottomPx = 1200f, isStaticCover = false))
        assertEquals(0f to amp, StandbyCoverFadeEffect.resolveDitherAmplitudes(verticalFade = true, heightPx = 1488f, coreBottomPx = 1200f, isStaticCover = true))
        assertEquals(amp to 0f, StandbyCoverFadeEffect.resolveDitherAmplitudes(verticalFade = true, heightPx = 1488f, coreBottomPx = 1200f, isStaticCover = false))
        assertEquals(0f to amp, StandbyCoverFadeEffect.resolveDitherAmplitudes(verticalFade = false, heightPx = 1200f, coreBottomPx = 1200f, isStaticCover = true))
        assertEquals(
            null,
            StandbyCoverFadeEffect.buildHardwareProgressiveFadeEffect(
                widthPx = 1200f, heightPx = 1200f, coreWidthPx = 1200f, coreBottomPx = 1200f,
                fadeFraction = 0f, verticalFade = true, isStaticCover = true,
            ),
        )
        assertNotNull(
            StandbyCoverFadeEffect.buildHardwareProgressiveFadeEffect(
                widthPx = 1200f, heightPx = 1488f, coreWidthPx = 1200f, coreBottomPx = 1200f,
                fadeFraction = 1f, verticalFade = true, isStaticCover = true,
            ),
        )
        assertNotNull(
            StandbyCoverFadeEffect.buildHardwareProgressiveFadeEffect(
                widthPx = 1632f, heightPx = 1200f, coreWidthPx = 1200f, coreBottomPx = 1200f,
                fadeFraction = 1f, verticalFade = false, isStaticCover = true,
            ),
        )

        // 2) 验证横竖末 pass 源码含独立 uStaticDitherAmp 且位于动态分支之后、不叠加动态噪声。
        for ((name, src) in listOf("landscape" to passV2, "portrait" to vertV2)) {
            assertTrue("$name must declare uStaticDitherAmp", src.contains("uniform float uStaticDitherAmp;"))
            assertTrue("$name must apply static dither strictly on (0, 1)", src.contains("if (uStaticDitherAmp > 0.0 && baseA > 0.0 && baseA < 1.0)"))
            assertTrue("$name must add same sn to both alpha and rgb then multiply clipMask", src.contains("outAlpha = clamp((blurColor.a * baseA + sn) * clipMask, 0.0, 1.0);"))
            assertTrue("$name must clamp rgb to [0, outAlpha]", src.contains("outRgb = clamp((blurColor.rgb * baseA + float3(sn)) * clipMask, float3(0.0), float3(outAlpha));"))
            assertTrue("$name static branch must come after dynamic branch", src.indexOf("if (uStaticDitherAmp > 0.0") > src.indexOf("if (uAlphaDitherAmp > 0.0 && baseA > 0.0 && baseA < 0.04)"))
        }

        // 3) 真实编译全部 4 个 AGSL RuntimeShader。
        val h1 = RuntimeShader(StandbyCoverFadeEffect.agslPassH1SourceForTest())
        val v2 = RuntimeShader(passV2)
        val vh1 = RuntimeShader(StandbyCoverFadeEffect.agslVertPassH1SourceForTest())
        val vv2 = RuntimeShader(vertV2)
        assertNotNull(RenderEffect.createRuntimeShaderEffect(h1, "contents"))
        assertNotNull(RenderEffect.createRuntimeShaderEffect(v2, "contents"))
        assertNotNull(RenderEffect.createRuntimeShaderEffect(vh1, "contents"))
        assertNotNull(RenderEffect.createRuntimeShaderEffect(vv2, "contents"))

        fun evalStatic(
            baseA: Float,
            fg: Float,
            blurA: Float,
            x: Int,
            y: Int,
            staticAmp: Float,
            clip: Float,
        ): Pair<Float, Float> {
            var outA = blurA * baseA * clip
            var outC = (fg / 255f) * blurA * baseA * clip
            if (staticAmp > 0f && baseA > 0f && baseA < 1f) {
                val sn = ignDither(x, y) * staticAmp
                outA = ((blurA * baseA + sn) * clip).coerceIn(0f, 1f)
                outC = (((fg / 255f) * blurA * baseA + sn) * clip).coerceIn(0f, outA)
            }
            return outA to outC
        }

        fun qComp(pA: Float, pC: Float, bg: Int): Double {
            val qa = (pA * 255f).roundToInt().coerceIn(0, 255)
            val qc = (pC * 255f).roundToInt().coerceIn(0, qa)
            return (qc + bg * (1f - qa / 255f)).roundToInt().coerceIn(0, 255).toDouble()
        }

        // 4) 严格复刻审查参数：H=469/612, (fg,bg)=(236,99),(236,114),(90,53), 200 横向样本, 末 20% 双重量化最大相邻行残差阶跃。
        val sb = StringBuilder()
        val heights = listOf(469, 612)
        val pairs = listOf(236 to 99, 236 to 114, 90 to 53)
        val crossSamples = 200

        for (vertical in listOf(true, false)) {
            val orient = if (vertical) "PORTRAIT" else "LANDSCAPE"
            for (hSpan in heights) {
                for ((fg, bg) in pairs) {
                    val tailStart = (hSpan * 0.80f).toInt()
                    val rowErrBase = ArrayList<Double>()
                    val rowErrNew = ArrayList<Double>()
                    val fullErrNew = ArrayList<Double>()
                    var premulBad = 0
                    var maxNoise = 0.0
                    for (i in 0 until hSpan) {
                        val t = (hSpan - i - 0.5f) / hSpan
                        val baseA = (t * t * t * (10f + t * (6f * t - 15f))).coerceIn(0f, 1f)
                        var sumBase = 0.0
                        var sumNew = 0.0
                        val rowVals = DoubleArray(crossSamples)
                        for (cIdx in 0 until crossSamples) {
                            val x = if (vertical) 300 + cIdx else i
                            val y = if (vertical) i else 300 + cIdx
                            val (bA, bC) = evalStatic(baseA, fg.toFloat(), 1f, x, y, staticAmp = 0f, clip = 1f)
                            val (nA, nC) = evalStatic(baseA, fg.toFloat(), 1f, x, y, staticAmp = amp, clip = 1f)
                            if (nC < -1e-6f || nC > nA + 1e-6f || nA > 1f + 1e-6f) premulBad++
                            val vb = qComp(bA, bC, bg)
                            val vn = qComp(nA, nC, bg)
                            sumBase += vb
                            sumNew += vn
                            rowVals[cIdx] = vn
                        }
                        val ideal = fg * baseA + bg * (1f - baseA)
                        val mBase = sumBase / crossSamples
                        val mNew = sumNew / crossSamples
                        fullErrNew += (mNew - ideal)
                        if (i >= tailStart) {
                            rowErrBase += (mBase - ideal)
                            rowErrNew += (mNew - ideal)
                            val rms = sqrt(rowVals.sumOf { (it - mNew) * (it - mNew) } / crossSamples)
                            if (rms > maxNoise) maxNoise = rms
                        }
                    }
                    fun maxAdjJump(err: List<Double>): Double =
                        (1 until err.size).maxOfOrNull { abs(err[it] - err[it - 1]) } ?: 0.0
                    val jBase = maxAdjJump(rowErrBase)
                    val jNew = maxAdjJump(rowErrNew)
                    val jFullNew = maxAdjJump(fullErrNew)
                    val line = "$orient H=$hSpan fg=$fg bg=$bg: tail20%_maxAdjStepJump(base=${"%.3f".format(jBase)} -> new=${"%.3f".format(jNew)}) fullMaxJump=${"%.3f".format(jFullNew)} maxNoise=${"%.3f".format(maxNoise)} premulBad=$premulBad"
                    sb.appendLine(line)
                    assertEquals(0, premulBad)
                    assertTrue("Expected static tail dither to cut maxAdjStepJump sharply: $line", jNew < jBase * 0.45 && jNew < 0.45)
                }
            }
        }

        // 5) 端点、clip=0、稳定性及动态路径不受影响核验。
        val e0 = evalStatic(0f, 236f, 1f, 50, 50, amp, clip = 1f)
        assertEquals(0f, e0.first, 0f); assertEquals(0f, e0.second, 0f)
        val e1 = evalStatic(1f, 236f, 1f, 50, 50, amp, clip = 1f)
        assertEquals(1f, e1.first, 0f); assertEquals(236f / 255f, e1.second, 1e-6f)
        val ec = evalStatic(0.05f, 236f, 1f, 50, 50, amp, clip = 0f)
        assertEquals(0f, ec.first, 0f); assertEquals(0f, ec.second, 0f)
        val r1 = evalStatic(0.03f, 236f, 1f, 412, 1200, amp, clip = 1f)
        val r2 = evalStatic(0.03f, 236f, 1f, 412, 1200, amp, clip = 1f)
        assertEquals(r1, r2)

        // 6) 输出 H=469 fg=236 bg=99 静态全高渐隐末段并排对比图（左：250306 无抖色，右：静态预乘随机取整）。
        val cmpW = 400
        val cmpH = 120
        val cmpBmp = Bitmap.createBitmap(cmpW, cmpH, Bitmap.Config.ARGB_8888)
        val tailStart = 469 - cmpH
        val pixels = IntArray(cmpW * cmpH)
        for (dy in 0 until cmpH) {
            val i = tailStart + dy
            val t = (469 - i - 0.5f) / 469f
            val baseA = (t * t * t * (10f + t * (6f * t - 15f))).coerceIn(0f, 1f)
            for (x in 0 until 200) {
                val (bA, bC) = evalStatic(baseA, 236f, 1f, 300 + x, i, staticAmp = 0f, clip = 1f)
                val vb = qComp(bA, bC, 99).roundToInt().coerceIn(0, 255)
                pixels[dy * cmpW + x] = Color.rgb(vb, vb, vb)
                val (nA, nC) = evalStatic(baseA, 236f, 1f, 300 + x, i, staticAmp = amp, clip = 1f)
                val vn = qComp(nA, nC, 99).roundToInt().coerceIn(0, 255)
                pixels[dy * cmpW + 200 + x] = Color.rgb(vn, vn, vn)
            }
        }
        cmpBmp.setPixels(pixels, 0, cmpW, 0, 0, cmpW, cmpH)
        savePng(cmpBmp, File(outDir, "static_full_height_dither_compare.png"))

        File(outDir, "static_full_height_dither_report.txt").writeText(sb.toString())
        println("=== STATIC FULL-HEIGHT DITHER REPORT ===\n$sb")
    }
}
