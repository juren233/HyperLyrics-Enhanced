/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import com.juren233.hyperlyricsenhanced.lyric.model.LyricWord
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.AlphaComposite
import java.awt.Color
import java.awt.Font
import java.awt.LinearGradientPaint
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.awt.image.ConvolveOp
import java.awt.image.Kernel
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.exp

/**
 * 离线合成文本多帧渲染（Apple Music 统一 DST_IN 遮罩 + 严格强化条件版）：
 * 仅用纯 Kotlin 轨迹与合成排版，不依赖设备、不截屏。
 * 产物写入 build/reports/standby-word-motion/。
 */
class AodWordMotionVisualTest {

    private data class Geo(
        val lineOf: IntArray,
        val charLeft: FloatArray,
        val charRight: FloatArray,
        val lineLeft: FloatArray,
        val lineRight: FloatArray,
    )

    private fun buildGeometry(text: String, charWidths: FloatArray): Geo {
        val lineOf = IntArray(text.length)
        val charLeft = FloatArray(text.length)
        val charRight = FloatArray(text.length)
        var x = 0f
        for (index in text.indices) {
            lineOf[index] = 0
            charLeft[index] = x
            x += charWidths[index]
            charRight[index] = x
        }
        return Geo(lineOf, charLeft, charRight, floatArrayOf(0f), floatArrayOf(x))
    }

    private fun blur(source: BufferedImage, radius: Int): BufferedImage {
        val size = radius * 2 + 1
        val kernel = FloatArray(size * size)
        var sum = 0f
        val sigma = radius / 2f
        for (y in 0 until size) {
            for (x in 0 until size) {
                val dx = x - radius
                val dy = y - radius
                val value = exp(-(dx * dx + dy * dy) / (2f * sigma * sigma))
                kernel[y * size + x] = value
                sum += value
            }
        }
        for (index in kernel.indices) kernel[index] /= sum
        return ConvolveOp(Kernel(size, size, kernel), ConvolveOp.EDGE_NO_OP, null).filter(source, null)
    }

    private fun drawFrame(
        output: File,
        text: String,
        plan: AodWordMotion.AodWordMotionPlan,
        baseline: Float,
        font: Font,
        positionMs: Double,
        featherPx: Float,
        maskRight: Float,
        width: Int,
        height: Int,
        label: String,
    ) {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        val g = image.createGraphics()
        g.color = Color.BLACK
        g.fillRect(0, 0, width, height)

        val layer = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        val lg = layer.createGraphics()
        lg.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        lg.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        lg.font = font
        val glowLayer = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        val gg = glowLayer.createGraphics()
        gg.font = font

        val words = plan.wordsForLine(0)
        for (word in words) {
            val clusters = word.clusters
            if (!word.emphasized) {
                for (cluster in clusters) {
                    val lift = if (cluster.liftEnabled) AodWordMotion.liftAt(cluster.liftStartMs, positionMs, -2f) else 0f
                    lg.color = Color.WHITE
                    lg.drawString(text.substring(cluster.charStart, cluster.charEnd), cluster.left, baseline + lift)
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
                    val lift = if (c.liftEnabled) AodWordMotion.liftAt(c.liftStartMs, positionMs, -2f) else 0f
                    val glowAlpha = AodWordMotion.emphasisGlowAlpha(emp)
                    val old = lg.transform
                    lg.translate(dx[i].toDouble(), lift.toDouble())
                    if (scales[i] != 1f) {
                        lg.translate(c.centerX.toDouble(), baseline.toDouble())
                        lg.scale(scales[i].toDouble(), scales[i].toDouble())
                        lg.translate(-c.centerX.toDouble(), -baseline.toDouble())
                    }
                    lg.color = Color.WHITE
                    lg.drawString(text.substring(c.charStart, c.charEnd), c.left, baseline)
                    lg.transform = old
                    if (glowAlpha >= 1) {
                        val oldG = gg.transform
                        gg.translate(dx[i].toDouble(), lift.toDouble())
                        if (scales[i] != 1f) {
                            gg.translate(c.centerX.toDouble(), baseline.toDouble())
                            gg.scale(scales[i].toDouble(), scales[i].toDouble())
                            gg.translate(-c.centerX.toDouble(), -baseline.toDouble())
                        }
                        gg.color = Color(255, 255, 255, glowAlpha)
                        gg.drawString(text.substring(c.charStart, c.charEnd), c.left, baseline)
                        gg.transform = oldG
                    }
                }
            }
        }
        val blurred = blur(glowLayer, 5)
        lg.composite = AlphaComposite.getInstance(AlphaComposite.DST_OVER, 1f)
        lg.drawImage(blurred, 0, 0, null)

        val maskState = AodWordMotion.computeLineMaskState(words, 0f, maskRight, featherPx, isRtl = false, positionMs)
        val colors = IntArray(4)
        val positions = FloatArray(4)
        AodWordMotion.writeMaskStops(maskState, isBackground = false, colors, positions)
        val paintPositions = floatArrayOf(
            0f,
            positions[1].coerceIn(0.0002f, 0.9996f),
            positions[2].coerceIn(positions[1].coerceIn(0.0002f, 0.9996f) + 0.0002f, 0.9998f),
            1f,
        )
        val awtColors = colors.map { Color(255, 255, 255, (it ushr 24) and 0xFF) }.toTypedArray()
        lg.composite = AlphaComposite.DstIn
        lg.paint = LinearGradientPaint(0f, 0f, maskRight, 0f, paintPositions, awtColors)
        lg.fillRect(0, 0, width, height)
        lg.dispose()
        gg.dispose()

        g.drawImage(layer, 0, 0, null)
        g.color = Color(60, 60, 60)
        g.drawRect(0, 0, width - 1, height - 1)
        g.color = Color(200, 200, 200)
        g.font = font.deriveFont(16f)
        g.drawString(label, 16f, height - 16f)
        g.dispose()
        ImageIO.write(image, "png", output)
    }

    @Test
    fun `render synthetic standby apple music mask frames`() {
        System.setProperty("java.awt.headless", "true")
        val outputDir = File("build/reports/standby-word-motion")
        outputDir.mkdirs()
        val text = "Hi 我们的歌 love"
        val words = listOf(
            LyricWord(begin = 0, end = 500, text = "Hi "),
            LyricWord(begin = 500, end = 2_100, text = "我们的歌"),
            LyricWord(begin = 2_100, end = 4_100, text = " love"),
        )
        val font = Font("SansSerif", Font.BOLD, 44)
        val probe = BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics()
        probe.font = font
        val metrics = probe.fontMetrics
        val charWidths = FloatArray(text.length) { index ->
            metrics.charWidth(text[index]).coerceAtLeast(1).toFloat()
        }
        probe.dispose()
        val geo = buildGeometry(text, charWidths)
        val featherPx = 90f
        val plan = AodWordMotion.plan(
            text = text,
            words = words,
            lineOf = geo.lineOf,
            lineCount = 1,
            charLeft = geo.charLeft,
            charRight = geo.charRight,
            lineLeft = geo.lineLeft,
            lineRight = geo.lineRight,
            featherPx = featherPx,
            isBackground = false,
        )!!
        val baseline = metrics.ascent + 24f
        val width = (geo.lineRight[0] + 80f).toInt().coerceAtLeast(900)
        val height = 220
        val frames = listOf(0, 400, 1_100, 1_900, 2_700, 3_300, 4_200, 5_000)
        val files = ArrayList<File>()
        frames.forEachIndexed { index, time ->
            val file = File(outputDir, "frame_%02d_%04dms.png".format(index, time))
            drawFrame(file, text, plan, baseline, font, time.toDouble(), featherPx, geo.lineRight[0], width, height, "AM DST_IN t=${time}ms")
            files += file
        }
        val thumbW = width / 2
        val thumbH = height / 2
        val columns = 2
        val rows = (files.size + columns - 1) / columns
        val sheet = BufferedImage(thumbW * columns, thumbH * rows, BufferedImage.TYPE_INT_ARGB)
        val sg = sheet.createGraphics()
        sg.color = Color.BLACK
        sg.fillRect(0, 0, sheet.width, sheet.height)
        files.forEachIndexed { index, file ->
            sg.drawImage(ImageIO.read(file), (index % columns) * thumbW, (index / columns) * thumbH, thumbW, thumbH, null)
        }
        sg.dispose()
        val sheetFile = File(outputDir, "contact_sheet.png")
        ImageIO.write(sheet, "png", sheetFile)
        assertTrue(files.all { it.isFile && it.length() > 0L })
        assertTrue(sheetFile.isFile && sheetFile.length() > 0L)
    }
}
