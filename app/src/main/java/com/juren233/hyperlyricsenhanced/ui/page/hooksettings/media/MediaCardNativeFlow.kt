package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.media

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 系统原生流光（「动态流光」「封面色流光」）在 CPU 上的逐像素移植，只给设置页预览用。
 *
 * 来源：MiuiSystemUI 的 com.mi.widget.view.MusicBgView → MusicBgShader，着色器是
 * res/raw/music_panel_bg.agsl。三个光球的基准位置取自 MusicBgShader.U_GRADIENT_COLOR_POSITIONS
 * = (0.9, -0.21), (0.1, -0.26), (0.5, -0.28)；uTime 是播放秒数；着色器只用到 setGradientColor 的
 * 第一个颜色（主色）。这里按播放中的稳定状态取透明度 1，画在系统卡片底色上。
 */
internal object MediaCardNativeFlow {
    private val positions = floatArrayOf(0.9f, -0.21f, 0.1f, -0.26f, 0.5f, -0.28f)

    /** 把一帧流光叠在 [background] 上，写进 [target]（不透明 ARGB，按行排列）。 */
    fun render(target: IntArray, width: Int, height: Int, mainColor: Int, background: Int, seconds: Float) {
        val noises = FloatArray(9)
        for (i in 0 until 3) {
            val base = 1f + i * 2f
            noises[i * 3] = noise(base, seconds * 0.3f)
            noises[i * 3 + 1] = noise(base + 1f, seconds * 2f)
            noises[i * 3 + 2] = noise(base + 0.5f, seconds * 1f)
        }
        val mainHsv = rgbToHsv(
            ((mainColor shr 16) and 0xFF) / 255f,
            ((mainColor shr 8) and 0xFF) / 255f,
            (mainColor and 0xFF) / 255f,
        )
        val bgR = ((background shr 16) and 0xFF) / 255f
        val bgG = ((background shr 8) and 0xFF) / 255f
        val bgB = (background and 0xFF) / 255f
        val aspect = height.toFloat() / width
        for (y in 0 until height) {
            val vy = 1f - (y + 0.5f) / height
            val uvY = (vy - 0.5f) * aspect + 0.5f
            val bottomGlow = smoothstep(0.8f, 0f, vy) * 0.2f
            val bottomLight = smoothstep(0.3f, 0f, vy) * 0.1f
            for (x in 0 until width) {
                val uvX = (x + 0.5f) / width
                var r = 0f
                var g = 0f
                var b = 0f
                var a = 0f
                for (i in 0 until 3) {
                    val ox = mix(-0.5f, 0.5f, noises[i * 3])
                    val oy = mix(0f, 0.03f, noises[i * 3 + 1])
                    val oa = mix(0.8f, 1f, noises[i * 3 + 2])
                    val dx = (positions[i * 2] + ox - uvX) * 1.2f
                    val dy = (positions[i * 2 + 1] + oy - uvY) * 1.2f
                    var factor = smoothstep(2f, 0f, sqrt(dx * dx + dy * dy))
                    factor = factor.pow(2.5f)
                    factor = smoothstep(0.1f, 1f, factor)
                    factor += bottomGlow
                    val s = factor * oa
                    val hue = mainHsv[0] + (i - 1) * 0.08f
                    val value = mainHsv[2] + factor * factor * 0.2f
                    val ball = hsvToRgb(hue, 0.8f, value)
                    val lift = factor * factor * 0.2f + bottomLight * oa
                    r += shade(ball[0], lift) * s
                    g += shade(ball[1], lift) * s
                    b += shade(ball[2], lift) * s
                    a += s
                }
                r = min(r, 1f)
                g = min(g, 1f)
                b = min(b, 1f)
                a = min(a, 1f)
                // 着色器输出按预乘颜色叠到底色上（SrcOver）。
                val outR = min(r + bgR * (1f - a), 1f)
                val outG = min(g + bgG * (1f - a), 1f)
                val outB = min(b + bgB * (1f - a), 1f)
                target[y * width + x] = (0xFF shl 24) or
                    ((outR * 255f + 0.5f).toInt() shl 16) or
                    ((outG * 255f + 0.5f).toInt() shl 8) or
                    (outB * 255f + 0.5f).toInt()
            }
        }
    }

    private fun shade(channel: Float, lift: Float): Float {
        val mixed = channel * 0.8f + lift
        return max(mixed, 0f).pow(1.5f)
    }

    private fun random(x: Float, y: Float): Float {
        val value = sin(x * 12.9898f + y * 78.233f) * 43758.5453123f
        return value - floor(value)
    }

    private fun noise(x: Float, y: Float): Float {
        val ix = floor(x)
        val iy = floor(y)
        val fx = x - ix
        val fy = y - iy
        val a = random(ix, iy)
        val b = random(ix + 1f, iy)
        val c = random(ix, iy + 1f)
        val d = random(ix + 1f, iy + 1f)
        val ux = fx * fx * (3f - 2f * fx)
        val uy = fy * fy * (3f - 2f * fy)
        return mix(a, b, ux) + (c - a) * uy * (1f - ux) + (d - b) * ux * uy
    }

    private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

    private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** 与着色器里的 rgb2hsv 逐步对应（包括它对负色相取绝对值的写法）。 */
    private fun rgbToHsv(r: Float, g: Float, b: Float): FloatArray {
        val gb = g >= b
        val px = if (gb) g else b
        val py = if (gb) b else g
        val pz = if (gb) 0f else -1f
        val pw = if (gb) -1f / 3f else 2f / 3f
        val rx = r >= px
        val qx = if (rx) r else px
        val qy = py
        val qz = if (rx) pz else pw
        val qw = if (rx) px else r
        val d = qx - min(qw, qy)
        val e = 1e-10f
        return floatArrayOf(abs(qz + (qw - qy) / (6f * d + e)), d / (qx + e), qx)
    }

    private fun hsvToRgb(h: Float, s: Float, v: Float): FloatArray {
        fun channel(offset: Float): Float {
            val k = h + offset
            val p = abs((k - floor(k)) * 6f - 3f)
            val clamped = (p - 1f).coerceIn(0f, 1f)
            return v * mix(1f, clamped, s)
        }
        return floatArrayOf(channel(1f), channel(2f / 3f), channel(1f / 3f))
    }
}
