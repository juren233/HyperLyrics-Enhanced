/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Font
import java.awt.GradientPaint
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.roundToInt

/**
 * 离线合成竖屏全出血动态封面模糊下移前后对比图，不依赖设备、不截屏。
 * 产物写入 build/reports/standby-portrait-blur-shift/before_after.png。
 */
class StandbyPortraitBlurShiftVisualTest {

    private fun drawPanel(
        image: BufferedImage,
        offsetX: Int,
        panelW: Int,
        panelH: Int,
        title: String,
        blurStartFrac: Float,
        alphaStartFrac: Float,
        panelTopFrac: Float,
        scale: Float,
        canvasH: Float,
    ) {
        val g = image.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.translate(offsetX, 0)
        g.color = Color(12, 12, 16)
        g.fillRect(0, 0, panelW, panelH)

        val coreH = 1600f * scale
        val blurStartY = blurStartFrac * coreH
        val alphaStartY = alphaStartFrac * coreH
        val panelTopY = panelTopFrac * coreH
        val panelBottomY = (canvasH - StandbyAodPolicy.RIGHT_BOTTOM_PADDING_DP * 3f) * scale

        val cover = BufferedImage(panelW, coreH.roundToInt(), BufferedImage.TYPE_INT_ARGB)
        val cg = cover.createGraphics()
        cg.paint = GradientPaint(0f, 0f, Color(72, 128, 224), panelW.toFloat(), coreH, Color(214, 92, 146))
        cg.fillRect(0, 0, cover.width, cover.height)
        cg.color = Color(255, 255, 255, 70)
        for (y in 80 until cover.height step 90) {
            cg.drawLine(40, y, cover.width - 40, y)
        }
        for (y in alphaStartY.roundToInt().coerceAtLeast(0) until cover.height) {
            val t = ((y - alphaStartY) / (coreH - alphaStartY).coerceAtLeast(1f)).coerceIn(0f, 1f)
            val fadeAlpha = (t * t * 255f).roundToInt().coerceIn(0, 255)
            cg.color = Color(12, 12, 16, fadeAlpha)
            cg.fillRect(0, y, cover.width, 1)
        }
        cg.dispose()
        g.drawImage(cover, 0, 0, null)

        g.color = Color(255, 230, 120, 45)
        g.fillRect(0, blurStartY.roundToInt(), panelW, (coreH - blurStartY).roundToInt())

        val dashed = BasicStroke(2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, floatArrayOf(8f, 6f), 0f)
        g.stroke = dashed
        g.font = Font("SansSerif", Font.BOLD, 16)

        g.color = Color(255, 214, 70)
        g.drawLine(0, blurStartY.roundToInt(), panelW, blurStartY.roundToInt())
        g.drawString("blurStart ${"%.2f".format(blurStartFrac)} (${(blurStartFrac * 1600).roundToInt()}px)", 12, blurStartY.roundToInt() - 6)

        g.color = Color(110, 220, 255)
        g.drawLine(0, alphaStartY.roundToInt(), panelW, alphaStartY.roundToInt())
        g.drawString("alphaStart ${"%.2f".format(alphaStartFrac)} (${(alphaStartFrac * 1600).roundToInt()}px)", 12, alphaStartY.roundToInt() - 6)

        g.stroke = BasicStroke(2.5f)
        g.color = Color(120, 255, 160)
        g.drawLine(0, panelTopY.roundToInt(), panelW, panelTopY.roundToInt())
        g.drawString("panelTop ${"%.3f".format(panelTopFrac)} (${(panelTopFrac * 1600).roundToInt()}px)", 12, panelTopY.roundToInt() - 8)

        val infoTop = panelTopY.roundToInt() + 10
        g.color = Color.WHITE
        g.font = Font("SansSerif", Font.BOLD, 24)
        g.drawString("Song Title", 28, infoTop + 26)
        g.font = Font("SansSerif", Font.PLAIN, 16)
        g.color = Color(220, 220, 225)
        g.drawString("Artist", 28, infoTop + 48)
        g.font = Font("SansSerif", Font.BOLD, 24)
        g.color = Color.WHITE
        g.drawString("22:58", panelW - 100, infoTop + 28)

        val lyricsTop = infoTop + 72
        val lyricsH = (panelBottomY.roundToInt() - lyricsTop).coerceAtLeast(1)
        g.color = Color(255, 255, 255, 24)
        g.fillRect(24, lyricsTop, panelW - 48, lyricsH)
        g.color = Color(255, 255, 255, 190)
        g.font = Font("SansSerif", Font.PLAIN, 18)
        g.drawString("Lyrics area height = ${(lyricsH / scale).roundToInt()}px (logical)", 36, lyricsTop + 34)
        g.color = Color(180, 180, 190)
        g.drawString("Panel bottom fixed (${(panelBottomY / scale).roundToInt()}px)", 36, panelBottomY.roundToInt() - 16)

        g.color = Color(0, 0, 0, 150)
        g.fillRect(0, 0, panelW, 44)
        g.color = Color.WHITE
        g.font = Font("SansSerif", Font.BOLD, 20)
        g.drawString(title, 16, 29)
        g.color = Color(90, 90, 100)
        g.stroke = BasicStroke(2f)
        g.drawRect(0, 0, panelW - 1, panelH - 1)
        g.dispose()
    }

    @Test
    fun `render synthetic before after portrait blur shift comparison`() {
        System.setProperty("java.awt.headless", "true")
        val canvasW = 1200f
        val canvasH = 2670f
        val scale = 0.4f
        val panelW = (canvasW * scale).roundToInt()
        val panelH = (canvasH * scale).roundToInt()
        val gap = 24
        val image = BufferedImage(panelW * 2 + gap, panelH, BufferedImage.TYPE_INT_ARGB)
        val bg = image.createGraphics()
        bg.color = Color.BLACK
        bg.fillRect(0, 0, image.width, image.height)
        bg.dispose()

        val afterMetrics = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = canvasW,
            canvasHeight = canvasH,
            cutoutLeft = 0f,
            cutoutRight = 0f,
            density = 3f,
            fullHeightFraction = 1f,
            coverAspectRatio = 0.75f,
            cutoutTop = 140f,
            cutoutBottom = 0f,
        )
        val afterPanelFrac = afterMetrics.rightPanelTop / afterMetrics.coverCoreHeight

        drawPanel(
            image = image,
            offsetX = 0,
            panelW = panelW,
            panelH = panelH,
            title = "BEFORE 250305 (0.65 / 0.70 / 0.783)",
            blurStartFrac = 0.65f,
            alphaStartFrac = 0.70f,
            panelTopFrac = 0.783f,
            scale = scale,
            canvasH = canvasH,
        )
        drawPanel(
            image = image,
            offsetX = panelW + gap,
            panelW = panelW,
            panelH = panelH,
            title = "AFTER (0.80 / 0.85 / ${"%.3f".format(afterPanelFrac)})",
            blurStartFrac = StandbyAodPolicy.PORTRAIT_BOTTOM_BLUR_START_CORE_FRACTION,
            alphaStartFrac = StandbyAodPolicy.PORTRAIT_BOTTOM_ALPHA_START_CORE_FRACTION,
            panelTopFrac = afterPanelFrac,
            scale = scale,
            canvasH = canvasH,
        )

        val outDir = File("build/reports/standby-portrait-blur-shift")
        outDir.mkdirs()
        val outFile = File(outDir, "before_after.png")
        ImageIO.write(image, "png", outFile)
        assertTrue(outFile.isFile && outFile.length() > 0L)
    }
}
