/*
 * Copyright 2026 juren233
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

/**
 * 全屏 StandBy 方案 C 左右边缘解耦 AGSL 渐进模糊构造器：
 * - 左侧摄像头区（`0..uLeftBlurPx`）：纯渐进模糊且保持完全不透明（`alpha ≡ 1.0`，绝不透出背景流光）；
 * - 右侧外扩出血区（`uCoreRightPx..widthPx`）：Pass H1 对超核心区横坐标做镜像钳位采样生成真实色彩外扩，
 *   并通过 `rightBlurStartSteady = 0.80 * coreWidth` 领先 `rightAlphaStartSteady = 0.84 * coreWidth`
 *   形成模糊先行、后段 `smootherStep` C² 溶解的大气云雾效果；
 * - 使用 `ThreadLocal` 缓存预编译 4 个 `RuntimeShader`（H1/V1/H2/V2），避免进退场 60fps 逐帧重编译 SkSL。
 */
internal object StandbyCoverFadeEffect {

    private const val FADE_QUANTIZE_STEPS = 256f
    /** 动态封面最终 alpha 溶解区的逐像素零均值高频抖色幅度（约 1 个 8-bit 色阶峰峰值：±0.5/255）。 */
    internal const val ALPHA_DITHER_AMPLITUDE = 1f / 255f
    private val AGSL_ALPHA_DITHER_HELPER = """
        float alphaDither(float2 pixelCoord) {
            float2 p = floor(pixelCoord);
            float ign = fract(52.9829189 * fract(dot(p, float2(0.06711056, 0.00583715))));
            return ign - 0.5;
        }
    """.trimIndent()
    private val loggedInitialBuild = AtomicBoolean(false)

    private val AGSL_PASS_H1 = buildPassAgsl(stage = 1, vertical = false, applyFinalAlpha = false)

    internal fun agslPassH1SourceForTest(): String = AGSL_PASS_H1
    internal fun agslPassV2SourceForTest(): String = AGSL_PASS_V2
    internal fun agslVertPassH1SourceForTest(): String = AGSL_VERT_PASS_H1
    internal fun agslVertPassV2SourceForTest(): String = AGSL_VERT_PASS_V2
    private val AGSL_PASS_V1 = buildPassAgsl(stage = 1, vertical = true, applyFinalAlpha = false)
    private val AGSL_PASS_H2 = buildPassAgsl(stage = 2, vertical = false, applyFinalAlpha = false)
    private val AGSL_PASS_V2 = buildPassAgsl(stage = 2, vertical = true, applyFinalAlpha = true)

    private val AGSL_VERT_PASS_H1 = buildVerticalFadePassAgsl(stage = 1, vertical = false, applyFinalAlpha = false)
    private val AGSL_VERT_PASS_V1 = buildVerticalFadePassAgsl(stage = 1, vertical = true, applyFinalAlpha = false)
    private val AGSL_VERT_PASS_H2 = buildVerticalFadePassAgsl(stage = 2, vertical = false, applyFinalAlpha = false)
    private val AGSL_VERT_PASS_V2 = buildVerticalFadePassAgsl(stage = 2, vertical = true, applyFinalAlpha = true)

    private class ShaderBundle(
        val h1: RuntimeShader,
        val v1: RuntimeShader,
        val h2: RuntimeShader,
        val v2: RuntimeShader,
        val vh1: RuntimeShader,
        val vv1: RuntimeShader,
        val vh2: RuntimeShader,
        val vv2: RuntimeShader,
    )

    private val shaderCache = ThreadLocal<ShaderBundle>()

    fun quantizeFadeFraction(fadeFraction: Float): Float {
        val clamped = fadeFraction.coerceIn(0f, 1f)
        if (clamped <= 0.001f) return 0f
        if (clamped >= 0.999f) return 1f
        return (clamped * FADE_QUANTIZE_STEPS).roundToInt() / FADE_QUANTIZE_STEPS
    }

    internal fun resolveDitherAmplitudes(
        verticalFade: Boolean,
        heightPx: Float,
        coreBottomPx: Float,
        isStaticCover: Boolean,
    ): Pair<Float, Float> {
        val safeCoreRight = if (verticalFade) coreBottomPx.coerceIn(1f, heightPx.coerceAtLeast(1f)) else heightPx
        val hasStaticVerticalBleed = verticalFade && heightPx > safeCoreRight + 0.5f
        val useStaticDither = isStaticCover || hasStaticVerticalBleed
        return if (useStaticDither) {
            0f to ALPHA_DITHER_AMPLITUDE
        } else {
            ALPHA_DITHER_AMPLITUDE to 0f
        }
    }

    fun buildHardwareProgressiveFadeEffect(
        widthPx: Float,
        heightPx: Float,
        coreLeftPx: Float = 0f,
        coreWidthPx: Float = widthPx,
        leftBlurWidthPx: Float = 0f,
        fadeFraction: Float,
        clipLeftPx: Float = 0f,
        clipTopPx: Float = 0f,
        clipRightPx: Float = widthPx,
        clipBottomPx: Float = heightPx,
        clipCornerRadiusPx: Float = 0f,
        verticalFade: Boolean = false,
        coreBottomPx: Float = heightPx,
        isStaticCover: Boolean = false,
    ): RenderEffect? {
        if (!widthPx.isFinite() || widthPx <= 1f || !heightPx.isFinite() || heightPx <= 1f) {
            return null
        }
        val clampedFade = fadeFraction.coerceIn(0f, 1f)
        if (clampedFade <= 0.001f) return null

        val safeCoreLeft = coreLeftPx.coerceIn(0f, (widthPx - 1f).coerceAtLeast(0f))
        val safeCoreWidth = coreWidthPx.coerceIn(1f, (widthPx - safeCoreLeft).coerceAtLeast(1f))
        val safeCoreRight = if (verticalFade) {
            coreBottomPx.coerceIn(1f, heightPx)
        } else {
            (safeCoreLeft + safeCoreWidth).coerceIn(safeCoreLeft + 1f, widthPx)
        }
        val safeLeftBlur = if (verticalFade) 0f else leftBlurWidthPx.coerceIn(0f, widthPx)
        val safeClipLeft = clipLeftPx.coerceIn(0f, (widthPx - 1f).coerceAtLeast(0f))
        val safeClipTop = clipTopPx.coerceIn(0f, (heightPx - 1f).coerceAtLeast(0f))
        val safeClipRight = clipRightPx.coerceIn(safeClipLeft + 1f, widthPx)
        val safeClipBottom = clipBottomPx.coerceIn(safeClipTop + 1f, heightPx)
        val safeClipCorner = clipCornerRadiusPx.coerceAtLeast(0f)
        val hasStaticVerticalBleed = verticalFade && heightPx > safeCoreRight + 0.5f
        val profile = if (verticalFade) {
            StandbyAodPolicy.resolvePortraitBottomBlurProfile(
                hasStaticOutwardBleed = hasStaticVerticalBleed || isStaticCover,
            )
        } else {
            StandbyAodPolicy.resolveLandscapeRightBlurProfile(isStaticCover)
        }
        val useStaticDither = isStaticCover || hasStaticVerticalBleed
        val alphaDitherAmp = if (useStaticDither) 0f else ALPHA_DITHER_AMPLITUDE
        val staticDitherAmp = if (useStaticDither) ALPHA_DITHER_AMPLITUDE else 0f
        val leftMaxSigma = if (verticalFade) {
            0f
        } else {
            heightPx * StandbyAodPolicy.FULL_HEIGHT_LEFT_BLUR_MAX_SIGMA_FRACTION
        }
        val rightMaxSigma = (if (verticalFade) widthPx else heightPx) * profile.maxSigmaFrac
        val stage1Cap = (if (verticalFade) widthPx else heightPx) *
            StandbyAodPolicy.FULL_HEIGHT_PROGRESSIVE_BLUR_STAGE1_CAP_FRACTION

        val outcome = runCatching {
            val bundle = shaderCache.get() ?: ShaderBundle(
                h1 = RuntimeShader(AGSL_PASS_H1),
                v1 = RuntimeShader(AGSL_PASS_V1),
                h2 = RuntimeShader(AGSL_PASS_H2),
                v2 = RuntimeShader(AGSL_PASS_V2),
                vh1 = RuntimeShader(AGSL_VERT_PASS_H1),
                vv1 = RuntimeShader(AGSL_VERT_PASS_V1),
                vh2 = RuntimeShader(AGSL_VERT_PASS_H2),
                vv2 = RuntimeShader(AGSL_VERT_PASS_V2),
            ).also { shaderCache.set(it) }

            val h1Shader = if (verticalFade) bundle.vh1 else bundle.h1
            val v1Shader = if (verticalFade) bundle.vv1 else bundle.v1
            val h2Shader = if (verticalFade) bundle.vh2 else bundle.h2
            val v2Shader = if (verticalFade) bundle.vv2 else bundle.v2

            val h1 = configurePassEffect(
                shader = h1Shader,
                widthPx = widthPx,
                heightPx = heightPx,
                coreLeftPx = safeCoreLeft,
                coreRightPx = safeCoreRight,
                leftBlurPx = safeLeftBlur,
                leftMaxSigma = leftMaxSigma,
                rightMaxSigma = rightMaxSigma,
                stage1Cap = stage1Cap,
                fadeFraction = clampedFade,
                clipLeftPx = safeClipLeft,
                clipTopPx = safeClipTop,
                clipRightPx = safeClipRight,
                clipBottomPx = safeClipBottom,
                clipCornerRadiusPx = safeClipCorner,
                profile = profile,
                alphaDitherAmp = 0f,
                staticDitherAmp = 0f,
            )
            val v1 = configurePassEffect(
                shader = v1Shader,
                widthPx = widthPx,
                heightPx = heightPx,
                coreLeftPx = safeCoreLeft,
                coreRightPx = safeCoreRight,
                leftBlurPx = safeLeftBlur,
                leftMaxSigma = leftMaxSigma,
                rightMaxSigma = rightMaxSigma,
                stage1Cap = stage1Cap,
                fadeFraction = clampedFade,
                clipLeftPx = safeClipLeft,
                clipTopPx = safeClipTop,
                clipRightPx = safeClipRight,
                clipBottomPx = safeClipBottom,
                clipCornerRadiusPx = safeClipCorner,
                profile = profile,
                alphaDitherAmp = 0f,
                staticDitherAmp = 0f,
            )
            val h2 = configurePassEffect(
                shader = h2Shader,
                widthPx = widthPx,
                heightPx = heightPx,
                coreLeftPx = safeCoreLeft,
                coreRightPx = safeCoreRight,
                leftBlurPx = safeLeftBlur,
                leftMaxSigma = leftMaxSigma,
                rightMaxSigma = rightMaxSigma,
                stage1Cap = stage1Cap,
                fadeFraction = clampedFade,
                clipLeftPx = safeClipLeft,
                clipTopPx = safeClipTop,
                clipRightPx = safeClipRight,
                clipBottomPx = safeClipBottom,
                clipCornerRadiusPx = safeClipCorner,
                profile = profile,
                alphaDitherAmp = 0f,
                staticDitherAmp = 0f,
            )
            val v2 = configurePassEffect(
                shader = v2Shader,
                widthPx = widthPx,
                heightPx = heightPx,
                coreLeftPx = safeCoreLeft,
                coreRightPx = safeCoreRight,
                leftBlurPx = safeLeftBlur,
                leftMaxSigma = leftMaxSigma,
                rightMaxSigma = rightMaxSigma,
                stage1Cap = stage1Cap,
                fadeFraction = clampedFade,
                clipLeftPx = safeClipLeft,
                clipTopPx = safeClipTop,
                clipRightPx = safeClipRight,
                clipBottomPx = safeClipBottom,
                clipCornerRadiusPx = safeClipCorner,
                profile = profile,
                alphaDitherAmp = alphaDitherAmp,
                staticDitherAmp = staticDitherAmp,
            )

            val chainV1 = RenderEffect.createChainEffect(v1, h1)
            val chainH2 = RenderEffect.createChainEffect(h2, chainV1)
            RenderEffect.createChainEffect(v2, chainH2)
        }
        if (BuildConfig.DEBUG && loggedInitialBuild.compareAndSet(false, true)) {
            outcome.onSuccess {
                HookLogger.i(
                    "StandbyAnimatedCover",
                    "AGSL 4-Pass 方案 C 渐进模糊构建成功: ${widthPx.toInt()}x${heightPx.toInt()}, core=[${safeCoreLeft.toInt()}..${safeCoreRight.toInt()}], leftBlur=${safeLeftBlur.toInt()}, leftSigma=$leftMaxSigma, rightSigma=$rightMaxSigma, mirrorBoost=${profile.mirrorBoost}, power=${profile.sigmaPower}, static=$isStaticCover",
                )
            }.onFailure { err ->
                HookLogger.i(
                    "StandbyAnimatedCover",
                    "AGSL 渐进模糊不可用，回退软件 C² 渐隐: ${err.javaClass.simpleName}: ${err.message}",
                )
            }
        }
        return outcome.getOrNull()
    }

    private fun configurePassEffect(
        shader: RuntimeShader,
        widthPx: Float,
        heightPx: Float,
        coreLeftPx: Float,
        coreRightPx: Float,
        leftBlurPx: Float,
        leftMaxSigma: Float,
        rightMaxSigma: Float,
        stage1Cap: Float,
        fadeFraction: Float,
        clipLeftPx: Float,
        clipTopPx: Float,
        clipRightPx: Float,
        clipBottomPx: Float,
        clipCornerRadiusPx: Float,
        profile: StandbyAodPolicy.ProgressiveBlurProfile,
        alphaDitherAmp: Float,
        staticDitherAmp: Float,
    ): RenderEffect {
        shader.setFloatUniform("uSize", widthPx, heightPx)
        shader.setFloatUniform("uCoreLeftPx", coreLeftPx)
        shader.setFloatUniform("uCoreRightPx", coreRightPx)
        shader.setFloatUniform("uLeftBlurPx", leftBlurPx)
        shader.setFloatUniform("uLeftMaxSigma", leftMaxSigma)
        shader.setFloatUniform("uRightMaxSigma", rightMaxSigma)
        shader.setFloatUniform("uStage1Cap", stage1Cap)
        shader.setFloatUniform("uFade", fadeFraction)
        shader.setFloatUniform("uClipRect", clipLeftPx, clipTopPx, clipRightPx, clipBottomPx)
        shader.setFloatUniform("uClipCorner", clipCornerRadiusPx)
        shader.setFloatUniform("uBlurStartFrac", profile.blurStartFrac)
        shader.setFloatUniform("uAlphaStartFrac", profile.alphaStartFrac)
        shader.setFloatUniform("uMirrorBoost", profile.mirrorBoost)
        shader.setFloatUniform("uSigmaPower", profile.sigmaPower)
        shader.setFloatUniform("uAlphaDitherAmp", alphaDitherAmp)
        shader.setFloatUniform("uStaticDitherAmp", staticDitherAmp)
        return RenderEffect.createRuntimeShaderEffect(shader, "contents")
    }

    private fun buildPassAgsl(
        stage: Int,
        vertical: Boolean,
        applyFinalAlpha: Boolean,
    ): String {
        val sampleExpr = when {
            stage == 1 && !vertical -> """
                float2 samplePos = float2(mirrorX(coord.x + offset, cMin, cMax), clamp(coord.y, 0.5, yMax));
            """.trimIndent()
            vertical -> "float2 samplePos = float2(clamp(coord.x, 0.5, xMax), clamp(coord.y + offset, 0.5, yMax));"
            else -> "float2 samplePos = float2(clamp(coord.x + offset, 0.5, xMax), clamp(coord.y, 0.5, yMax));"
        }

        val blurLoop = """
            float stepPx = max(0.5, (2.0 * s) / 8.0);
            float invTwoSigmaSq = 1.0 / max(2.0 * s * s, 0.0001);
            float4 accum = float4(0.0, 0.0, 0.0, 0.0);
            float wSum = 0.0;
            for (int i = -8; i <= 8; i++) {
                float offset = float(i) * stepPx;
                float w = exp(-(offset * offset) * invTwoSigmaSq);
                $sampleExpr
                accum += float4(contents.eval(samplePos)) * w;
                wSum += w;
            }
        """.trimIndent()

        val boundsSetup = """
            float coreWidth = max(1.0, uCoreRightPx - uCoreLeftPx);
            float bleedExpand = resolveBleedExpand(uFade);
            float blurStartX = mix(uCoreRightPx - 1.0, uCoreLeftPx + coreWidth * uBlurStartFrac, uFade);
            float blurEndX = mix(uCoreRightPx, uSize.x, bleedExpand);
        """.trimIndent()

        val body = when {
            stage == 1 && !vertical -> """
                float x = coord.x;
                float xMax = max(0.5, uSize.x - 0.5);
                float cMin = min(uCoreLeftPx + 2.5, xMax);
                float cMax = max(cMin, uCoreRightPx - 2.5);
                float yMax = max(0.5, uSize.y - 0.5);
                $boundsSetup
                float targetSigma = computeSigma(x, blurStartX, blurEndX);
                if (targetSigma < 0.12 && x >= uLeftBlurPx && x >= cMin && x <= cMax) {
                    return contents.eval(coord);
                }
                float s = min(targetSigma, uStage1Cap);
                if (s < 0.12) {
                    return contents.eval(float2(mirrorX(x, cMin, cMax), clamp(coord.y, 0.5, yMax)));
                }
                $blurLoop
                return half4(accum / max(wSum, 0.0001));
            """.trimIndent()
            stage == 1 && vertical -> """
                float x = coord.x;
                float xMax = max(0.5, uSize.x - 0.5);
                float yMax = max(0.5, uSize.y - 0.5);
                $boundsSetup
                float targetSigma = computeSigma(x, blurStartX, blurEndX);
                if (targetSigma < 0.12) {
                    return contents.eval(coord);
                }
                float s = min(targetSigma, uStage1Cap);
                if (s < 0.12) {
                    return contents.eval(coord);
                }
                $blurLoop
                return half4(accum / max(wSum, 0.0001));
            """.trimIndent()
            applyFinalAlpha -> """
                float x = coord.x;
                float xMax = max(0.5, uSize.x - 0.5);
                float yMax = max(0.5, uSize.y - 0.5);
                $boundsSetup
                float alphaStartX = mix(uCoreRightPx - 1.0, uCoreLeftPx + coreWidth * uAlphaStartFrac, uFade);
                float alphaEndX = mix(uCoreRightPx, uSize.x, bleedExpand);
                float targetSigma = computeSigma(x, blurStartX, blurEndX);
                bool hasClipMask = uClipCorner > 0.5 ||
                    uClipRect.x > 0.5 ||
                    uClipRect.y > 0.5 ||
                    uClipRect.z < uSize.x - 0.5 ||
                    uClipRect.w < uSize.y - 0.5;
                if (!hasClipMask && targetSigma <= uStage1Cap + 0.05 && x <= alphaStartX) {
                    return contents.eval(coord);
                }
                float4 blurColor;
                if (targetSigma <= uStage1Cap + 0.05) {
                    blurColor = float4(contents.eval(coord));
                } else {
                    float s = sqrt(max(0.0, targetSigma * targetSigma - uStage1Cap * uStage1Cap));
                    if (s < 0.12) {
                        blurColor = float4(contents.eval(coord));
                    } else {
                        $blurLoop
                        blurColor = accum / max(wSum, 0.0001);
                    }
                }
                float finalAlpha = 1.0;
                if (x > alphaStartX) {
                    float dRightAlpha = clamp((x - alphaStartX) / max(alphaEndX - alphaStartX, 1.0), 0.0, 1.0);
                    float invD = 1.0 - dRightAlpha;
                    finalAlpha = clamp(invD * invD * invD * (invD * (6.0 * invD - 15.0) + 10.0), 0.0, 1.0);
                }
                float baseA = finalAlpha;
                float n = 0.0;
                float ditherWeight = 0.0;
                if (uAlphaDitherAmp > 0.0 && finalAlpha > 0.0 && finalAlpha < 1.0) {
                    n = alphaDither(coord);
                    ditherWeight = smoothstep(0.0, 0.02, finalAlpha) * (1.0 - smoothstep(0.98, 1.0, finalAlpha));
                    finalAlpha = clamp(finalAlpha + n * uAlphaDitherAmp * ditherWeight, 0.0, 1.0);
                }
                float clipMask = 1.0;
                if (hasClipMask) {
                    float2 halfSize = max(float2(1.0), (uClipRect.zw - uClipRect.xy) * 0.5);
                    float2 center = (uClipRect.xy + uClipRect.zw) * 0.5;
                    float r = uClipCorner > 0.5 ? min(uClipCorner, min(halfSize.x, halfSize.y)) : 0.0;
                    float2 q = abs(coord - center) - (halfSize - float2(r));
                    float sdf = length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
                    clipMask = 1.0 - smoothstep(-0.75, 0.75, sdf);
                    finalAlpha *= clipMask;
                    ditherWeight *= clipMask;
                }
                float outAlpha = blurColor.a * finalAlpha;
                float3 outRgb = blurColor.rgb * finalAlpha;
                if (ditherWeight > 0.0 && outAlpha > 0.0) {
                    float rgbDither = alphaDither(coord + float2(17.0, 59.0)) * uAlphaDitherAmp * ditherWeight;
                    outRgb = clamp(outRgb + float3(rgbDither), float3(0.0), float3(outAlpha));
                }
                if (uAlphaDitherAmp > 0.0 && baseA > 0.0 && baseA < 0.04) {
                    float k = smoothstep(0.02, 0.04, baseA);
                    float tailA = (blurColor.a * baseA + n * uAlphaDitherAmp) * clipMask;
                    float3 tailRgb = (blurColor.rgb * baseA + float3(n * uAlphaDitherAmp)) * clipMask;
                    outAlpha = clamp(mix(tailA, outAlpha, k), 0.0, 1.0);
                    outRgb = clamp(mix(tailRgb, outRgb, k), float3(0.0), float3(outAlpha));
                }
                if (uStaticDitherAmp > 0.0 && baseA > 0.0 && baseA < 1.0) {
                    float sn = alphaDither(coord) * uStaticDitherAmp;
                    outAlpha = clamp((blurColor.a * baseA + sn) * clipMask, 0.0, 1.0);
                    outRgb = clamp((blurColor.rgb * baseA + float3(sn)) * clipMask, float3(0.0), float3(outAlpha));
                }
                return half4(half3(outRgb), half(outAlpha));
            """.trimIndent()
            else -> """
                float x = coord.x;
                float xMax = max(0.5, uSize.x - 0.5);
                float yMax = max(0.5, uSize.y - 0.5);
                $boundsSetup
                float targetSigma = computeSigma(x, blurStartX, blurEndX);
                if (targetSigma <= uStage1Cap + 0.05) {
                    return contents.eval(coord);
                }
                float s = sqrt(max(0.0, targetSigma * targetSigma - uStage1Cap * uStage1Cap));
                if (s < 0.12) {
                    return contents.eval(coord);
                }
                $blurLoop
                return half4(accum / max(wSum, 0.0001));
            """.trimIndent()
        }

        return """
            uniform shader contents;
            uniform float2 uSize;
            uniform float uCoreLeftPx;
            uniform float uCoreRightPx;
            uniform float uLeftBlurPx;
            uniform float uLeftMaxSigma;
            uniform float uRightMaxSigma;
            uniform float uStage1Cap;
            uniform float uFade;
            uniform float4 uClipRect;
            uniform float uClipCorner;
            uniform float uBlurStartFrac;
            uniform float uAlphaStartFrac;
            uniform float uMirrorBoost;
            uniform float uSigmaPower;
            uniform float uAlphaDitherAmp;
            uniform float uStaticDitherAmp;

            $AGSL_ALPHA_DITHER_HELPER

            float mirrorX(float rawX, float cMin, float cMax) {
                float mx = rawX;
                if (mx < cMin) {
                    float excess = cMin - mx;
                    float reach = (excess * ${StandbyAodPolicy.MIRROR_REACH_INITIAL_SLOPE}) / (1.0 + excess / ${StandbyAodPolicy.MIRROR_REACH_KNEE_PX});
                    mx = cMin + reach;
                } else if (mx > cMax) {
                    float excess = mx - cMax;
                    float reach = (excess * ${StandbyAodPolicy.MIRROR_REACH_INITIAL_SLOPE}) / (1.0 + excess / ${StandbyAodPolicy.MIRROR_REACH_KNEE_PX});
                    mx = cMax - reach;
                }
                return clamp(mx, cMin, cMax);
            }

            float resolveBleedExpand(float fade) {
                float t = clamp((fade - ${StandbyAodPolicy.BLEED_EXPAND_START_FADE_FRACTION}) / ${1f - StandbyAodPolicy.BLEED_EXPAND_START_FADE_FRACTION}, 0.0, 1.0);
                return t * t * t * (t * (6.0 * t - 15.0) + 10.0);
            }

            float computeSigma(float xPx, float blurStartX, float blurEndX) {
                float mirrorBoostFraction = ${StandbyAodPolicy.FULL_HEIGHT_MIRROR_EDGE_SIGMA_BOOST_FRACTION};
                float bleedExpand = resolveBleedExpand(uFade);
                float bleedSigmaFactor = bleedExpand > 0.001
                    ? max(uFade, mix(${StandbyAodPolicy.BLEED_SIGMA_MIN_FACTOR}, 1.0, bleedExpand))
                    : uFade;
                float dLeft = uLeftBlurPx > 0.5
                    ? clamp((uLeftBlurPx - xPx) / max(uLeftBlurPx, 1.0), 0.0, 1.0)
                    : 0.0;
                float mLeft = uCoreLeftPx > 0.5
                    ? clamp((uCoreLeftPx - xPx) / max(uCoreLeftPx, 1.0), 0.0, 1.0)
                    : 0.0;
                float invMLeft = 1.0 - mLeft;
                float boostLeft = 1.0 + mirrorBoostFraction * (1.0 - invMLeft * invMLeft);
                float leftFadeFactor = xPx < uCoreLeftPx ? bleedSigmaFactor : uFade;
                float sigmaLeft = uLeftMaxSigma * leftFadeFactor * (dLeft * sqrt(max(dLeft, 0.0))) * boostLeft;

                float dRightBlur = clamp((xPx - blurStartX) / max(blurEndX - blurStartX, 1.0), 0.0, 1.0);
                float rightMirrorSpan = blurEndX - uCoreRightPx;
                float mRight = rightMirrorSpan > 0.5
                    ? clamp((xPx - uCoreRightPx) / max(rightMirrorSpan, 1.0), 0.0, 1.0)
                    : 0.0;
                float invMRight = 1.0 - mRight;
                float boostRight = 1.0 + uMirrorBoost * (1.0 - invMRight * invMRight);
                float rightFadeFactor = xPx > uCoreRightPx ? bleedSigmaFactor : uFade;
                float rightCurve = dRightBlur > 0.0 ? pow(dRightBlur, uSigmaPower) : 0.0;
                float sigmaRight = uRightMaxSigma * rightFadeFactor * rightCurve * boostRight;
                return max(sigmaLeft, sigmaRight);
            }

            half4 main(float2 coord) {
                $body
            }
        """.trimIndent()
    }

    /** 竖屏动态封面底部向歌词区渐隐糊化的 4-Pass AGSL（`uCoreRightPx` 承载 `coreBottomPx`）。 */
    private fun buildVerticalFadePassAgsl(
        stage: Int,
        vertical: Boolean,
        applyFinalAlpha: Boolean,
    ): String {
        val sampleExpr = when {
            stage == 1 && !vertical -> """
                float2 samplePos = float2(clamp(coord.x + offset, 0.5, xMax), mirrorBottomY(coord.y, cMaxY));
            """.trimIndent()
            vertical -> "float2 samplePos = float2(clamp(coord.x, 0.5, xMax), clamp(coord.y + offset, 0.5, yMax));"
            else -> "float2 samplePos = float2(clamp(coord.x + offset, 0.5, xMax), clamp(coord.y, 0.5, yMax));"
        }

        val blurLoop = """
            float stepPx = max(0.5, (2.0 * s) / 8.0);
            float invTwoSigmaSq = 1.0 / max(2.0 * s * s, 0.0001);
            float4 accum = float4(0.0, 0.0, 0.0, 0.0);
            float wSum = 0.0;
            for (int i = -8; i <= 8; i++) {
                float offset = float(i) * stepPx;
                float w = exp(-(offset * offset) * invTwoSigmaSq);
                $sampleExpr
                accum += float4(contents.eval(samplePos)) * w;
                wSum += w;
            }
        """.trimIndent()

        val boundsSetup = """
            float coreHeight = max(1.0, uCoreRightPx);
            float bleedExpand = resolveBleedExpand(uFade);
            float blurStartY = mix(coreHeight - 1.0, coreHeight * uBlurStartFrac, uFade);
            float blurEndY = mix(coreHeight, uSize.y, bleedExpand);
        """.trimIndent()

        val body = when {
            stage == 1 && !vertical -> """
                float y = coord.y;
                float xMax = max(0.5, uSize.x - 0.5);
                float yMax = max(0.5, uSize.y - 0.5);
                float cMaxY = max(0.5, uCoreRightPx - 2.5);
                $boundsSetup
                float targetSigma = computeVerticalSigma(y, blurStartY, blurEndY);
                if (targetSigma < 0.12 && y <= cMaxY) {
                    return contents.eval(coord);
                }
                float s = min(targetSigma, uStage1Cap);
                if (s < 0.12) {
                    return contents.eval(float2(clamp(coord.x, 0.5, xMax), mirrorBottomY(y, cMaxY)));
                }
                $blurLoop
                return half4(accum / max(wSum, 0.0001));
            """.trimIndent()
            stage == 1 && vertical -> """
                float y = coord.y;
                float xMax = max(0.5, uSize.x - 0.5);
                float yMax = max(0.5, uSize.y - 0.5);
                $boundsSetup
                float targetSigma = computeVerticalSigma(y, blurStartY, blurEndY);
                if (targetSigma < 0.12) {
                    return contents.eval(coord);
                }
                float s = min(targetSigma, uStage1Cap);
                if (s < 0.12) {
                    return contents.eval(coord);
                }
                $blurLoop
                return half4(accum / max(wSum, 0.0001));
            """.trimIndent()
            applyFinalAlpha -> """
                float y = coord.y;
                float xMax = max(0.5, uSize.x - 0.5);
                float yMax = max(0.5, uSize.y - 0.5);
                $boundsSetup
                float alphaStartY = mix(coreHeight - 1.0, coreHeight * uAlphaStartFrac, uFade);
                float alphaEndY = mix(coreHeight, uSize.y, bleedExpand);
                float targetSigma = computeVerticalSigma(y, blurStartY, blurEndY);
                bool hasClipMask = uClipCorner > 0.5 ||
                    uClipRect.x > 0.5 ||
                    uClipRect.y > 0.5 ||
                    uClipRect.z < uSize.x - 0.5 ||
                    uClipRect.w < uSize.y - 0.5;
                if (!hasClipMask && targetSigma <= uStage1Cap + 0.05 && y <= alphaStartY) {
                    return contents.eval(coord);
                }
                float4 blurColor;
                if (targetSigma <= uStage1Cap + 0.05) {
                    blurColor = float4(contents.eval(coord));
                } else {
                    float s = sqrt(max(0.0, targetSigma * targetSigma - uStage1Cap * uStage1Cap));
                    if (s < 0.12) {
                        blurColor = float4(contents.eval(coord));
                    } else {
                        $blurLoop
                        blurColor = accum / max(wSum, 0.0001);
                    }
                }
                float finalAlpha = 1.0;
                if (y > alphaStartY) {
                    float dBottomAlpha = clamp((y - alphaStartY) / max(alphaEndY - alphaStartY, 1.0), 0.0, 1.0);
                    float invD = 1.0 - dBottomAlpha;
                    finalAlpha = clamp(invD * invD * invD * (invD * (6.0 * invD - 15.0) + 10.0), 0.0, 1.0);
                }
                float baseA = finalAlpha;
                float n = 0.0;
                float ditherWeight = 0.0;
                if (uAlphaDitherAmp > 0.0 && finalAlpha > 0.0 && finalAlpha < 1.0) {
                    n = alphaDither(coord);
                    ditherWeight = smoothstep(0.0, 0.02, finalAlpha) * (1.0 - smoothstep(0.98, 1.0, finalAlpha));
                    finalAlpha = clamp(finalAlpha + n * uAlphaDitherAmp * ditherWeight, 0.0, 1.0);
                }
                float clipMask = 1.0;
                if (hasClipMask) {
                    float2 halfSize = max(float2(1.0), (uClipRect.zw - uClipRect.xy) * 0.5);
                    float2 center = (uClipRect.xy + uClipRect.zw) * 0.5;
                    float r = uClipCorner > 0.5 ? min(uClipCorner, min(halfSize.x, halfSize.y)) : 0.0;
                    float2 q = abs(coord - center) - (halfSize - float2(r));
                    float sdf = length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
                    clipMask = 1.0 - smoothstep(-0.75, 0.75, sdf);
                    finalAlpha *= clipMask;
                    ditherWeight *= clipMask;
                }
                float outAlpha = blurColor.a * finalAlpha;
                float3 outRgb = blurColor.rgb * finalAlpha;
                if (ditherWeight > 0.0 && outAlpha > 0.0) {
                    float rgbDither = alphaDither(coord + float2(17.0, 59.0)) * uAlphaDitherAmp * ditherWeight;
                    outRgb = clamp(outRgb + float3(rgbDither), float3(0.0), float3(outAlpha));
                }
                if (uAlphaDitherAmp > 0.0 && baseA > 0.0 && baseA < 0.04) {
                    float k = smoothstep(0.02, 0.04, baseA);
                    float tailA = (blurColor.a * baseA + n * uAlphaDitherAmp) * clipMask;
                    float3 tailRgb = (blurColor.rgb * baseA + float3(n * uAlphaDitherAmp)) * clipMask;
                    outAlpha = clamp(mix(tailA, outAlpha, k), 0.0, 1.0);
                    outRgb = clamp(mix(tailRgb, outRgb, k), float3(0.0), float3(outAlpha));
                }
                if (uStaticDitherAmp > 0.0 && baseA > 0.0 && baseA < 1.0) {
                    float sn = alphaDither(coord) * uStaticDitherAmp;
                    outAlpha = clamp((blurColor.a * baseA + sn) * clipMask, 0.0, 1.0);
                    outRgb = clamp((blurColor.rgb * baseA + float3(sn)) * clipMask, float3(0.0), float3(outAlpha));
                }
                return half4(half3(outRgb), half(outAlpha));
            """.trimIndent()
            else -> """
                float y = coord.y;
                float xMax = max(0.5, uSize.x - 0.5);
                float yMax = max(0.5, uSize.y - 0.5);
                $boundsSetup
                float targetSigma = computeVerticalSigma(y, blurStartY, blurEndY);
                if (targetSigma <= uStage1Cap + 0.05) {
                    return contents.eval(coord);
                }
                float s = sqrt(max(0.0, targetSigma * targetSigma - uStage1Cap * uStage1Cap));
                if (s < 0.12) {
                    return contents.eval(coord);
                }
                $blurLoop
                return half4(accum / max(wSum, 0.0001));
            """.trimIndent()
        }

        return """
            uniform shader contents;
            uniform float2 uSize;
            uniform float uCoreLeftPx;
            uniform float uCoreRightPx;
            uniform float uLeftBlurPx;
            uniform float uLeftMaxSigma;
            uniform float uRightMaxSigma;
            uniform float uStage1Cap;
            uniform float uFade;
            uniform float4 uClipRect;
            uniform float uClipCorner;
            uniform float uBlurStartFrac;
            uniform float uAlphaStartFrac;
            uniform float uMirrorBoost;
            uniform float uSigmaPower;
            uniform float uAlphaDitherAmp;
            uniform float uStaticDitherAmp;

            $AGSL_ALPHA_DITHER_HELPER

            float mirrorBottomY(float rawY, float cMaxY) {
                float my = rawY;
                if (my > cMaxY) {
                    float excess = my - cMaxY;
                    float reach = (excess * ${StandbyAodPolicy.MIRROR_REACH_INITIAL_SLOPE}) / (1.0 + excess / ${StandbyAodPolicy.MIRROR_REACH_KNEE_PX});
                    my = cMaxY - reach;
                }
                return clamp(my, 0.5, cMaxY);
            }

            float resolveBleedExpand(float fade) {
                float t = clamp((fade - ${StandbyAodPolicy.BLEED_EXPAND_START_FADE_FRACTION}) / ${1f - StandbyAodPolicy.BLEED_EXPAND_START_FADE_FRACTION}, 0.0, 1.0);
                return t * t * t * (t * (6.0 * t - 15.0) + 10.0);
            }

            float computeVerticalSigma(float yPx, float blurStartY, float blurEndY) {
                float bleedExpand = resolveBleedExpand(uFade);
                float bleedSigmaFactor = bleedExpand > 0.001
                    ? max(uFade, mix(${StandbyAodPolicy.BLEED_SIGMA_MIN_FACTOR}, 1.0, bleedExpand))
                    : uFade;
                float dBottom = clamp((yPx - blurStartY) / max(blurEndY - blurStartY, 1.0), 0.0, 1.0);
                float mirrorSpan = blurEndY - uCoreRightPx;
                float mBottom = mirrorSpan > 0.5
                    ? clamp((yPx - uCoreRightPx) / max(mirrorSpan, 1.0), 0.0, 1.0)
                    : 0.0;
                float invMBottom = 1.0 - mBottom;
                float boostBottom = 1.0 + uMirrorBoost * (1.0 - invMBottom * invMBottom);
                float bottomFadeFactor = yPx > uCoreRightPx ? bleedSigmaFactor : uFade;
                float bottomCurve = dBottom > 0.0 ? pow(dBottom, uSigmaPower) : 0.0;
                return uRightMaxSigma * bottomFadeFactor * bottomCurve * boostBottom;
            }

            half4 main(float2 coord) {
                $body
            }
        """.trimIndent()
    }
}
