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
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import com.juren233.hyperlyricsenhanced.lyric.model.LyricWord
import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import com.juren233.hyperlyricsenhanced.root.LyriconDataBridge
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
class AodWordSyncTextViewMotionTest {

    private lateinit var activity: Activity
    private lateinit var host: FrameLayout
    private lateinit var view: AodWordSyncTextView

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        host = FrameLayout(activity)
        activity.setContentView(host)
        view = AodWordSyncTextView(activity).apply {
            includeFontPadding = false
            setTextColor(Color.WHITE)
            textSize = 24f
        }
        host.addView(view, FrameLayout.LayoutParams(900, 180))
        shadowOf(Looper.getMainLooper()).idle()
    }

    @After
    fun tearDown() {
        LyriconDataBridge.currentLyricLine = null
        LyriconDataBridge.currentPosition = 0L
    }

    private fun layoutAndDraw(
        target: AodWordSyncTextView,
        width: Int = 900,
        height: Int = 180,
    ): Bitmap {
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

    private fun readPrivateBoolean(name: String): Boolean {
        val field = AodWordSyncTextView::class.java.getDeclaredField(name)
        field.isAccessible = true
        return field.getBoolean(view)
    }

    private fun readPrivateAny(name: String): Any? {
        val field = AodWordSyncTextView::class.java.getDeclaredField(name)
        field.isAccessible = true
        return field.get(view)
    }

    private fun pixelsDiffer(a: Bitmap, b: Bitmap): Int {
        var count = 0
        for (y in 0 until a.height) {
            for (x in 0 until a.width) {
                if (a.getPixel(x, y) != b.getPixel(x, y)) count++
            }
        }
        return count
    }

    private fun maxChannel(bitmap: Bitmap, xRange: IntRange = 0 until bitmap.width): Int {
        var max = 0
        for (y in 0 until bitmap.height) {
            for (x in xRange) {
                val r = Color.red(bitmap.getPixel(x, y))
                if (r > max) max = r
            }
        }
        return max
    }

    private fun topLitY(bitmap: Bitmap, minRed: Int = 180): Int {
        for (y in 0 until bitmap.height) {
            for (x in 0 until bitmap.width) {
                if (Color.red(bitmap.getPixel(x, y)) > minRed) return y
            }
        }
        return -1
    }

    private fun savePng(bitmap: Bitmap, file: File) {
        file.parentFile?.mkdirs()
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    @Test
    fun `apple music dst_in mask produces exact foreground and backing alphas and lifts cleanly`() {
        val text = "Hello 我们的歌 long"
        val words = listOf(
            LyricWord(begin = 0L, end = 600L, text = "Hello "),
            LyricWord(begin = 600L, end = 2_600L, text = "我们的歌"),
            LyricWord(begin = 2_600L, end = 4_600L, text = " long"),
        )
        view.text = text
        LyriconDataBridge.currentPosition = 3_600L

        view.standbyWordMotion = false
        view.standbyBackgroundRow = false
        view.bindWordSync("main", text, words, playing = false, wordMotionEligible = false) {}
        val sweepOnly = layoutAndDraw(view)

        view.standbyWordMotion = true
        view.standbyBackgroundRow = false
        view.bindWordSync("main", text, words, playing = false, wordMotionEligible = true) {}
        val fgMotion = layoutAndDraw(view)

        val plan = readPrivateAny("motionPlan") as AodWordMotion.AodWordMotionPlan
        val helloWord = plan.allWords.first { text.substring(it.charStart, it.charEnd).trim() == "Hello" }
        val longWord = plan.allWords.first { text.substring(it.charStart, it.charEnd).trim() == "long" }
        val chineseWords = plan.allWords.filter { it.charStart >= 6 && it.charEnd <= 10 }
        assertFalse("Short English must not be emphasized", helloWord.emphasized)
        assertTrue("Chinese phrase must segment into sub-words", chineseWords.isNotEmpty())
        assertTrue("Short segmented Chinese sub-words must not be emphasized", chineseWords.none { it.emphasized })
        assertTrue("Long short-length English foreground must be emphasized", longWord.emphasized)

        assertTrue(pixelsDiffer(sweepOnly, fgMotion) > 200)
        assertTrue(
            "Expected lifted/scaled pixels higher than sweep baseline: motion=${topLitY(fgMotion)}, sweep=${topLitY(sweepOnly)}",
            topLitY(fgMotion) < topLitY(sweepOnly),
        )
        // 前景已唱像素严格对齐原 AodWordFill（255/255），无二次压暗。
        assertTrue("Foreground sung luminance should reach 255", maxChannel(fgMotion) >= 253)

        // 伴唱行保留原色透明度（0xBFFFFFFF）及原 drawLineSweep 的 SRC_OVER 等价透明度（≈210/255）。
        view.setTextColor(StandbyAodPolicy.BACKING_TEXT_COLOR_ARGB)
        view.standbyBackgroundRow = true
        view.bindWordSync("backing", text, words, playing = false, wordMotionEligible = true) {}
        val bgMotion = layoutAndDraw(view)
        val bgPlan = readPrivateAny("motionPlan") as AodWordMotion.AodWordMotionPlan
        assertTrue("Backing row must never emphasize", bgPlan.allWords.none { it.emphasized })
        val bgMax = maxChannel(bgMotion)
        assertTrue("Backing sung luminance should match original SRC_OVER (~210/255), got $bgMax", bgMax in 204..216)
    }

    @Test
    fun `render real robolectric skia keyframes across chinese short english long note and backing`() {
        val outDir = File("build/reports/standby-word-motion-am")
        outDir.mkdirs()

        val text = "Hi 我们的歌 love"
        val words = listOf(
            LyricWord(begin = 0L, end = 500L, text = "Hi "),
            LyricWord(begin = 500L, end = 2_100L, text = "我们的歌"),
            LyricWord(begin = 2_100L, end = 4_100L, text = " love"),
        )
        val times = listOf(0L, 400L, 1_100L, 1_900L, 2_700L, 3_300L, 4_200L)
        val rowW = 900
        val rowH = 140
        val sheet = Bitmap.createBitmap(rowW * 2, rowH * (times.size + 1), Bitmap.Config.ARGB_8888)
        val sheetCanvas = Canvas(sheet)
        sheetCanvas.drawColor(Color.BLACK)
        val labelPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.LTGRAY
            textSize = 24f
        }
        sheetCanvas.drawText("LEFT: Old sweep-only (no AM DST_IN) | RIGHT: New Apple Music DST_IN + strict emphasis", 16f, 44f, labelPaint)

        times.forEachIndexed { idx, t ->
            LyriconDataBridge.currentPosition = t
            view.text = text
            view.setTextColor(Color.WHITE)
            view.standbyBackgroundRow = false
            view.standbyWordMotion = false
            view.bindWordSync("main", text, words, playing = false, wordMotionEligible = false) {}
            val leftBmp = layoutAndDraw(view, rowW, rowH)

            view.standbyWordMotion = true
            view.bindWordSync("main", text, words, playing = false, wordMotionEligible = true) {}
            val rightBmp = layoutAndDraw(view, rowW, rowH)

            val y = (idx + 1) * rowH.toFloat()
            sheetCanvas.drawBitmap(leftBmp, 0f, y, null)
            sheetCanvas.drawBitmap(rightBmp, rowW.toFloat(), y, null)
            sheetCanvas.drawText("t=${t}ms (FG)", 16f, y + rowH - 16f, labelPaint)
            if (t == 1_900L || t == 3_300L) {
                savePng(rightBmp, File(outDir, "am_fg_${t}ms.png"))
            }
        }
        savePng(sheet, File(outDir, "comparison_sheet.png"))

        // 额外输出伴唱行帧（89/255 → 46/255，无放大/无发光）。
        LyriconDataBridge.currentPosition = 3_300L
        view.setTextColor(StandbyAodPolicy.BACKING_TEXT_COLOR_ARGB)
        view.standbyBackgroundRow = true
        view.standbyWordMotion = true
        view.bindWordSync("backing", text, words, playing = false, wordMotionEligible = true) {}
        val backingBmp = layoutAndDraw(view, rowW, rowH)
        savePng(backingBmp, File(outDir, "am_backing_3300ms.png"))

        assertTrue(File(outDir, "comparison_sheet.png").isFile)
        assertTrue(File(outDir, "am_fg_1900ms.png").isFile)
        assertTrue(File(outDir, "am_fg_3300ms.png").isFile)
        assertTrue(File(outDir, "am_backing_3300ms.png").isFile)
    }

    @Test
    fun `line span words do not trigger word motion even when standby motion is enabled`() {
        val text = "这是一整行歌词"
        val line = RichLyricLine(text = text, begin = 0L, end = 3_000L, duration = 3_000L)
        val spanWords = AodWordProgress.lineSpanWordsFor(line, text)!!
        view.text = text
        view.standbyWordMotion = true
        LyriconDataBridge.currentPosition = 1_500L

        view.bindWordSync(
            row = "standby_main",
            text = text,
            words = spanWords,
            playing = false,
            wordMotionEligible = false,
        ) {}
        layoutAndDraw(view)
        assertNull("lineSpanWords must not create a motion plan", readPrivateAny("motionPlan"))
    }

    @Test
    fun `hot toggle off immediately clears motion plan and settling`() {
        val text = "Hello world"
        val words = listOf(
            LyricWord(begin = 0L, end = 1_500L, text = "Hello "),
            LyricWord(begin = 1_500L, end = 3_000L, text = "world"),
        )
        view.text = text
        view.standbyWordMotion = true
        LyriconDataBridge.currentPosition = 1_200L
        view.bindWordSync("standby_main", text, words, playing = true, wordMotionEligible = true) {}
        layoutAndDraw(view)
        assertNotNull(readPrivateAny("motionPlan"))

        view.standbyWordMotion = false
        assertNull(readPrivateAny("motionPlan"))
        assertFalse(readPrivateBoolean("settling"))
    }

    @Test
    fun `line switch settles smoothly across repeated unbind ticks and clears after transition`() {
        val text = "Hello world"
        val words = listOf(
            LyricWord(begin = 0L, end = 1_500L, text = "Hello "),
            LyricWord(begin = 1_500L, end = 3_000L, text = "world"),
        )
        view.text = text
        view.standbyWordMotion = true
        LyriconDataBridge.currentPosition = 1_400L
        view.bindWordSync("standby_main", text, words, playing = true, wordMotionEligible = true) {}
        layoutAndDraw(view)
        assertNotNull(readPrivateAny("motionPlan"))

        view.bindWordSync(
            row = "standby_main",
            text = text,
            words = null,
            playing = false,
            wordMotionEligible = false,
            allowSettleBack = true,
        ) {}
        assertTrue("Expected smooth settle-back on normal line switch", readPrivateBoolean("settling"))

        ShadowSystemClock.advanceBy(Duration.ofMillis(100))
        view.bindWordSync(
            row = "standby_main",
            text = text,
            words = null,
            playing = false,
            wordMotionEligible = false,
            allowSettleBack = true,
        ) {}
        assertTrue("Repeated unbind poll must not abort active settle-back", readPrivateBoolean("settling"))
        layoutAndDraw(view)

        ShadowSystemClock.advanceBy(Duration.ofMillis(StandbyAodPolicy.VISUAL_TRANSITION_DURATION_MS))
        layoutAndDraw(view)
        assertFalse("Settle-back must stop after transition duration", readPrivateBoolean("settling"))
        assertNull("Motion plan must be cleared after settle-back completes", readPrivateAny("motionPlan"))
    }

    @Test
    fun `seek before first word keeps unsung dst_in alpha without lift or residual`() {
        val text = "Hello love"
        val words = listOf(
            LyricWord(begin = 1_000L, end = 1_500L, text = "Hello "),
            LyricWord(begin = 1_500L, end = 3_500L, text = "love"),
        )
        view.text = text
        view.standbyWordMotion = true
        LyriconDataBridge.currentPosition = 2_500L
        view.bindWordSync("standby_main", text, words, playing = false, wordMotionEligible = true) {}
        val afterStart = layoutAndDraw(view)

        LyriconDataBridge.currentPosition = 200L
        val beforeStart = layoutAndDraw(view)
        assertEquals(false, readPrivateBoolean("settling"))
        assertTrue(pixelsDiffer(afterStart, beforeStart) > 200)
        assertTrue("Unsung pixels should match withDimAlpha 40% (~102/255), got ${maxChannel(beforeStart)}", maxChannel(beforeStart) in 96..108)
    }

    @Test
    fun `multiline wrapping and unicode surrogate pairs render cleanly`() {
        val text = "Hello \uD83D\uDE00 love this very long wrapping lyric line"
        val words = listOf(
            LyricWord(begin = 0L, end = 600L, text = "Hello "),
            LyricWord(begin = 600L, end = 1_200L, text = "\uD83D\uDE00 "),
            LyricWord(begin = 1_200L, end = 3_000L, text = "love "),
            LyricWord(begin = 3_000L, end = 3_600L, text = "this "),
            LyricWord(begin = 3_600L, end = 4_200L, text = "very "),
            LyricWord(begin = 4_200L, end = 4_800L, text = "long "),
            LyricWord(begin = 4_800L, end = 5_400L, text = "wrapping "),
            LyricWord(begin = 5_400L, end = 6_000L, text = "lyric "),
            LyricWord(begin = 6_000L, end = 6_600L, text = "line"),
        )
        view.text = text
        view.standbyWordMotion = true
        LyriconDataBridge.currentPosition = 2_200L
        view.bindWordSync("standby_main", text, words, playing = false, wordMotionEligible = true) {}
        val bmp = layoutAndDraw(view, width = 520, height = 280)
        assertTrue(view.layout.lineCount >= 2)
        assertTrue(maxChannel(bmp) >= 220)
    }

    private fun layoutAndDrawWithBg(
        target: AodWordSyncTextView,
        bgColor: Int,
        width: Int = 900,
        height: Int = 180,
    ): Bitmap {
        target.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        target.layout(0, 0, width, height)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        if (bgColor == Color.TRANSPARENT) {
            bitmap.eraseColor(Color.TRANSPARENT)
        } else {
            bitmap.eraseColor(bgColor)
        }
        target.draw(Canvas(bitmap))
        return bitmap
    }

    private fun maxAlphaInX(bitmap: Bitmap, xRange: IntRange, yRange: IntRange = 0 until bitmap.height): Int {
        var max = 0
        for (y in yRange) {
            for (x in xRange) {
                val a = Color.alpha(bitmap.getPixel(x, y))
                if (a > max) max = a
            }
        }
        return max
    }

    private fun maxRedInX(bitmap: Bitmap, xRange: IntRange, yRange: IntRange = 0 until bitmap.height): Int {
        var max = 0
        for (y in yRange) {
            for (x in xRange) {
                val r = Color.red(bitmap.getPixel(x, y))
                if (r > max) max = r
            }
        }
        return max
    }

    private fun setSyncLeaveMsForTest(target: AodWordSyncTextView, leaveMs: Long?) {
        AodWordSyncTextView::class.java.getDeclaredField("syncLeaveMs").apply {
            isAccessible = true
            set(target, leaveMs)
        }
    }

    private fun charXRange(target: AodWordSyncTextView, charIndex: Int): IntRange {
        val layout = target.layout
        val start = layout.getPrimaryHorizontal(charIndex)
        val end = layout.getPrimaryHorizontal(charIndex + 1)
        val lo = minOf(start, end).toInt().coerceIn(0, target.width - 1)
        val hi = maxOf(start, end).toInt().coerceIn(lo, target.width - 1)
        // 避开左右最边缘的抗锯齿像素，取字形主体区间。
        val pad = ((hi - lo) * 0.15f).toInt()
        return (lo + pad).coerceAtMost(hi)..(hi - pad).coerceAtLeast(lo)
    }

    @Test
    fun `motion on matches original AodWordFill profile brightness across pause tail early leave backing wrap untimed and seek`() {
        val outDir = File("build/reports/standby-word-brightness-fix")
        outDir.mkdirs()
        val warmRed = Color.rgb(0x8B, 0x20, 0x20)
        val report = StringBuilder()

        // 1) 中文逐字中途停顿：前段尾字“试”(index 3)必须完全白(255)，后段“继”(index 5)必须匹配 40%(102) 与邻行一致。
        val cnText = "停顿测试 继续唱"
        val cnWords = listOf(
            LyricWord(begin = 0L, end = 300L, text = "停"),
            LyricWord(begin = 300L, end = 600L, text = "顿"),
            LyricWord(begin = 600L, end = 900L, text = "测"),
            LyricWord(begin = 900L, end = 1_200L, text = "试"),
            LyricWord(begin = 1_800L, end = 2_100L, text = " 继"),
            LyricWord(begin = 2_100L, end = 2_400L, text = "续"),
            LyricWord(begin = 2_400L, end = 2_700L, text = "唱"),
        )
        // 真实行容器模拟邻行（非当前行 alpha=0.4，纯白文本）。
        val neighborView = android.widget.TextView(activity).apply {
            includeFontPadding = false
            setTextColor(Color.WHITE)
            textSize = 24f
            text = "邻近非当前行"
            alpha = StandbyAodPolicy.alphaForDistance(1)
        }
        val neighborContainer = FrameLayout(activity).apply {
            addView(neighborView, FrameLayout.LayoutParams(900, 140))
        }
        neighborContainer.measure(
            View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(140, View.MeasureSpec.EXACTLY),
        )
        neighborContainer.layout(0, 0, 900, 140)
        val neighborTrans = Bitmap.createBitmap(900, 140, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.TRANSPARENT)
            neighborContainer.draw(Canvas(this))
        }
        val neighborWarmRed = Bitmap.createBitmap(900, 140, Bitmap.Config.ARGB_8888).apply {
            eraseColor(warmRed)
            neighborContainer.draw(Canvas(this))
        }
        val neighborAlpha = maxAlphaInX(neighborTrans, 0 until 400)
        val neighborRedOnWarm = maxRedInX(neighborWarmRed, 0 until 400)

        view.text = cnText
        view.setTextColor(Color.WHITE)
        view.standbyBackgroundRow = false
        LyriconDataBridge.currentPosition = 1_550L

        view.standbyWordMotion = false
        view.bindWordSync("main", cnText, cnWords, playing = false, wordMotionEligible = false) {}
        setSyncLeaveMsForTest(view, null)
        val pauseOffTrans = layoutAndDrawWithBg(view, Color.TRANSPARENT, 900, 140)
        val pauseOffRed = layoutAndDrawWithBg(view, warmRed, 900, 140)
        val tailRange = charXRange(view, 3) // '试'
        val unsungRange = charXRange(view, 5) // '继'

        view.standbyWordMotion = true
        view.bindWordSync("main", cnText, cnWords, playing = false, wordMotionEligible = true) {}
        setSyncLeaveMsForTest(view, null)
        val pauseOnTrans = layoutAndDrawWithBg(view, Color.TRANSPARENT, 900, 140)
        val pauseOnRed = layoutAndDrawWithBg(view, warmRed, 900, 140)

        val tailOffA = maxAlphaInX(pauseOffTrans, tailRange)
        val tailOnA = maxAlphaInX(pauseOnTrans, tailRange)
        val unsungOffA = maxAlphaInX(pauseOffTrans, unsungRange)
        val unsungOnA = maxAlphaInX(pauseOnTrans, unsungRange)
        val tailOffR = maxRedInX(pauseOffRed, tailRange)
        val tailOnR = maxRedInX(pauseOnRed, tailRange)
        val unsungOffR = maxRedInX(pauseOffRed, unsungRange)
        val unsungOnR = maxRedInX(pauseOnRed, unsungRange)

        // 2) 句尾补满（3100ms > 2700 + 300）。
        LyriconDataBridge.currentPosition = 3_100L
        view.standbyWordMotion = false
        val endOffTrans = layoutAndDrawWithBg(view, Color.TRANSPARENT, 900, 140)
        val endRange = charXRange(view, 7) // '唱'
        view.standbyWordMotion = true
        val endOnTrans = layoutAndDrawWithBg(view, Color.TRANSPARENT, 900, 140)
        val endOffA = maxAlphaInX(endOffTrans, endRange)
        val endOnA = maxAlphaInX(endOnTrans, endRange)

        // 3) 提前切行（leaveMs=2500 < 2700）：t=2500 时整行含末字必须完全白 255。
        LyriconDataBridge.currentPosition = 2_500L
        view.standbyWordMotion = false
        view.bindWordSync("main", cnText, cnWords, playing = false, wordMotionEligible = false) {}
        setSyncLeaveMsForTest(view, 2_500L)
        val leaveOffTrans = layoutAndDrawWithBg(view, Color.TRANSPARENT, 900, 140)
        view.standbyWordMotion = true
        view.bindWordSync("main", cnText, cnWords, playing = false, wordMotionEligible = true) {}
        setSyncLeaveMsForTest(view, 2_500L)
        val leaveOnTrans = layoutAndDrawWithBg(view, Color.TRANSPARENT, 900, 140)
        val leaveOffA = maxAlphaInX(leaveOffTrans, endRange)
        val leaveOnA = maxAlphaInX(leaveOnTrans, endRange)

        // 4) 伴唱行（0xBFFFFFFF，原 SRC_OVER 规则：已唱≈210，未唱≈76）。
        LyriconDataBridge.currentPosition = 1_550L
        view.setTextColor(StandbyAodPolicy.BACKING_TEXT_COLOR_ARGB)
        view.standbyBackgroundRow = true
        view.standbyWordMotion = false
        view.bindWordSync("backing", cnText, cnWords, playing = false, wordMotionEligible = false) {}
        setSyncLeaveMsForTest(view, null)
        val bgOffTrans = layoutAndDrawWithBg(view, Color.TRANSPARENT, 900, 140)
        view.standbyWordMotion = true
        view.bindWordSync("backing", cnText, cnWords, playing = false, wordMotionEligible = true) {}
        setSyncLeaveMsForTest(view, null)
        val bgOnTrans = layoutAndDrawWithBg(view, Color.TRANSPARENT, 900, 140)
        val bgSungOffA = maxAlphaInX(bgOffTrans, tailRange)
        val bgSungOnA = maxAlphaInX(bgOnTrans, tailRange)
        val bgUnsungOffA = maxAlphaInX(bgOffTrans, unsungRange)
        val bgUnsungOnA = maxAlphaInX(bgOnTrans, unsungRange)

        // 5) Seek 回到开头（t=50ms）：未唱像素必须回到 40%（102），且不残留。
        view.setTextColor(Color.WHITE)
        view.standbyBackgroundRow = false
        LyriconDataBridge.currentPosition = 50L
        view.standbyWordMotion = false
        view.bindWordSync("main", cnText, cnWords, playing = false, wordMotionEligible = false) {}
        setSyncLeaveMsForTest(view, null)
        val seekOffTrans = layoutAndDrawWithBg(view, Color.TRANSPARENT, 900, 140)
        view.standbyWordMotion = true
        view.bindWordSync("main", cnText, cnWords, playing = false, wordMotionEligible = true) {}
        setSyncLeaveMsForTest(view, null)
        val seekOnTrans = layoutAndDrawWithBg(view, Color.TRANSPARENT, 900, 140)
        val seekOffA = maxAlphaInX(seekOffTrans, tailRange)
        val seekOnA = maxAlphaInX(seekOnTrans, tailRange)

        // 6) 保存对照合成图（上：关动效原版，中：开动效，下：邻近非当前行），暖红底 + 透明底。
        val sheet = Bitmap.createBitmap(1800, 480, Bitmap.Config.ARGB_8888)
        val sc = Canvas(sheet)
        sc.drawColor(Color.rgb(24, 24, 28))
        val lp = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.LTGRAY
            textSize = 22f
        }
        sc.drawText("LEFT: Transparent (composited on dark) | RIGHT: Warm Red #8B2020 (pause t=1550ms)", 16f, 34f, lp)
        sc.drawBitmap(pauseOffTrans, 0f, 50f, null)
        sc.drawBitmap(pauseOffRed, 900f, 50f, null)
        sc.drawText("OFF (AodWordFill): tailA=$tailOffA unsungA=$unsungOffA | tailR=$tailOffR unsungR=$unsungOffR", 16f, 180f, lp)

        sc.drawBitmap(pauseOnTrans, 0f, 195f, null)
        sc.drawBitmap(pauseOnRed, 900f, 195f, null)
        sc.drawText("ON (Standby): tailA=$tailOnA unsungA=$unsungOnA | tailR=$tailOnR unsungR=$unsungOnR", 16f, 325f, lp)

        sc.drawBitmap(neighborTrans, 0f, 340f, null)
        sc.drawBitmap(neighborWarmRed, 900f, 340f, null)
        sc.drawText("NEIGHBOR (alpha=0.4): A=$neighborAlpha | R=$neighborRedOnWarm", 16f, 470f, lp)

        val tag = if (File(outDir, "before_250301.png").exists()) "after_fixed.png" else "before_250301.png"
        savePng(sheet, File(outDir, tag))

        report.appendLine("PAUSE_TAIL_TRANS: off=$tailOffA on=$tailOnA")
        report.appendLine("PAUSE_UNSUNG_TRANS: off=$unsungOffA on=$unsungOnA neighbor=$neighborAlpha")
        report.appendLine("PAUSE_TAIL_WARM_RED: off=$tailOffR on=$tailOnR")
        report.appendLine("PAUSE_UNSUNG_WARM_RED: off=$unsungOffR on=$unsungOnR neighbor=$neighborRedOnWarm")
        report.appendLine("LINE_END_TRANS: off=$endOffA on=$endOnA")
        report.appendLine("EARLY_LEAVE_TRANS: off=$leaveOffA on=$leaveOnA")
        report.appendLine("BACKING_SUNG_TRANS: off=$bgSungOffA on=$bgSungOnA")
        report.appendLine("BACKING_UNSUNG_TRANS: off=$bgUnsungOffA on=$bgUnsungOnA")
        report.appendLine("SEEK_START_TRANS: off=$seekOffA on=$seekOnA")
        File(outDir, tag.replace(".png", ".txt")).writeText(report.toString())
        println("=== BRIGHTNESS REPORT ($tag) ===\n$report")

        assertTrue("Pause tail must be full white 255: off=$tailOffA on=$tailOnA", tailOnA >= 253 && kotlin.math.abs(tailOnA - tailOffA) <= 2)
        assertTrue("Pause unsung must match 40% & neighbor: off=$unsungOffA on=$unsungOnA neighbor=$neighborAlpha", kotlin.math.abs(unsungOnA - unsungOffA) <= 4 && kotlin.math.abs(unsungOnA - neighborAlpha) <= 4)
        assertTrue("Warm red tail must match: off=$tailOffR on=$tailOnR", kotlin.math.abs(tailOnR - tailOffR) <= 3)
        assertTrue("Warm red unsung must match neighbor: off=$unsungOffR on=$unsungOnR neighbor=$neighborRedOnWarm", kotlin.math.abs(unsungOnR - unsungOffR) <= 4 && kotlin.math.abs(unsungOnR - neighborRedOnWarm) <= 4)
        assertTrue("Line end must reach 255: off=$endOffA on=$endOnA", endOnA >= 253 && kotlin.math.abs(endOnA - endOffA) <= 2)
        assertTrue("Early leave must settle to 255: off=$leaveOffA on=$leaveOnA", leaveOnA >= 253 && kotlin.math.abs(leaveOnA - leaveOffA) <= 2)
        assertTrue("Backing sung must match original SRC_OVER: off=$bgSungOffA on=$bgSungOnA", kotlin.math.abs(bgSungOnA - bgSungOffA) <= 4)
        assertTrue("Backing unsung must match original dim: off=$bgUnsungOffA on=$bgUnsungOnA", kotlin.math.abs(bgUnsungOnA - bgUnsungOffA) <= 4)
        assertTrue("Seek start must match 40% dim: off=$seekOffA on=$seekOnA", kotlin.math.abs(seekOnA - seekOffA) <= 4)
    }

    private fun measureLiftYCentroid(bitmap: Bitmap, minAlpha: Int = 20): Double {
        var sumY = 0.0
        var sumW = 0.0
        for (y in 0 until bitmap.height) {
            for (x in 0 until bitmap.width) {
                val a = Color.alpha(bitmap.getPixel(x, y))
                if (a >= minAlpha) {
                    val w = a.toDouble()
                    sumY += y * w
                    sumW += w
                }
            }
        }
        return if (sumW > 0.0) sumY / sumW else Double.NaN
    }

    private fun measureLiftCurve(
        sampleText: String,
        frameStepMs: Double,
        totalMs: Double = 1_000.0,
    ): List<Triple<Double, Double, Double>> {
        val density = view.resources.displayMetrics.density
        val targetLiftPx = -AodWordMotion.LIFT_DP * density
        val words = listOf(LyricWord(begin = 0L, end = 500L, text = sampleText))
        // 用已补满的固定亮度 fill 隔离纯位移测量（消除亮度扫过对质心的干扰）。
        val settledWords = listOf(LyricWord(begin = -5_000L, end = -4_500L, text = sampleText))
        val fillField = AodWordSyncTextView::class.java.getDeclaredField("fill").apply { isAccessible = true }
        val syncWordsField = AodWordSyncTextView::class.java.getDeclaredField("syncWords").apply { isAccessible = true }

        view.text = sampleText
        view.setTextColor(Color.WHITE)
        view.standbyBackgroundRow = false
        view.standbyWordMotion = true
        LyriconDataBridge.currentPosition = 0L
        view.bindWordSync("main", sampleText, words, playing = false, wordMotionEligible = true) {}
        layoutAndDrawWithBg(view, Color.TRANSPARENT, 600, 140)

        // 构建一个在 t>=0 时恒为 1.0 亮度的 AodWordFill（与原排版逐字宽一致）。
        val charLeftField = AodWordSyncTextView::class.java.getDeclaredField("charLeft").apply { isAccessible = true }
        val charRightField = AodWordSyncTextView::class.java.getDeclaredField("charRight").apply { isAccessible = true }
        val charLeft = charLeftField.get(view) as FloatArray
        val charRight = charRightField.get(view) as FloatArray
        val fixedFill = AodWordFill.build(
            text = sampleText,
            words = settledWords,
            charWidth = { (charRight[it] - charLeft[it]).toDouble() },
            edgePx = 10.0,
            leaveMs = null,
        )!!
        fillField.set(view, fixedFill)
        // 保持 fill 缓存命中且 syncWords 仍为 words 以驱动 motionPlan；同时把 fillText/fillWords 同步到当前。
        val fillWordsField = AodWordSyncTextView::class.java.getDeclaredField("fillWords").apply { isAccessible = true }
        fillWordsField.set(view, syncWordsField.get(view))

        val rows = ArrayList<Triple<Double, Double, Double>>()
        var baseY = Double.NaN
        var t = 0.0
        while (t <= totalMs + 0.01) {
            LyriconDataBridge.currentPosition = t.toLong()
            val bmp = layoutAndDrawWithBg(view, Color.TRANSPARENT, 600, 140)
            val cy = measureLiftYCentroid(bmp)
            if (baseY.isNaN()) baseY = cy
            val actualDy = cy - baseY
            val theoryDy = AodWordMotion.liftAt(0f, t.toLong().toDouble(), targetLiftPx).toDouble()
            rows += Triple(t, actualDy, theoryDy)
            t += frameStepMs
        }
        return rows
    }

    private fun summarizeLiftStats(label: String, rows: List<Triple<Double, Double, Double>>): String {
        var stallFrames = 0
        var maxErr = 0.0
        var maxStepErr = 0.0
        val distinct = HashSet<Int>()
        for (i in rows.indices) {
            val (_, actual, theory) = rows[i]
            val err = kotlin.math.abs(actual - theory)
            if (err > maxErr) maxErr = err
            distinct += (actual * 100.0).toInt()
            if (i > 0) {
                val dActual = actual - rows[i - 1].second
                val dTheory = theory - rows[i - 1].third
                val stepErr = kotlin.math.abs(dActual - dTheory)
                if (stepErr > maxStepErr) maxStepErr = stepErr
                if (kotlin.math.abs(dTheory) >= 0.03 && kotlin.math.abs(dActual) < 0.01) {
                    stallFrames++
                }
            }
        }
        return "$label: frames=${rows.size} distinctY=${distinct.size} stallFrames=$stallFrames maxErrPx=${"%.3f".format(maxErr)} maxStepErrPx=${"%.3f".format(maxStepErr)}"
    }

    @Test
    fun `diagnostic lift smoothness and chinese long note glow baseline report`() {
        val outDir = File("build/reports/standby-lift-and-han-glow")
        outDir.mkdirs()
        val tag = if (File(outDir, "before_250302.txt").exists()) "after_fixed" else "before_250302"
        val sb = StringBuilder()

        listOf(
            "CN_60Hz" to ("歌" to 1000.0 / 60.0),
            "CN_120Hz" to ("歌" to 1000.0 / 120.0),
            "EN_60Hz" to ("Hello" to 1000.0 / 60.0),
            "EN_120Hz" to ("Hello" to 1000.0 / 120.0),
        ).forEach { (label, pair) ->
            val rows = measureLiftCurve(pair.first, pair.second)
            sb.appendLine(summarizeLiftStats(label, rows))
        }

        // 严格同位移/同亮度对比：中文单字长音（1500ms） vs 短音（500ms）在 t=900ms（两者 liftAt 与已补满亮度完全一致）。
        val hanLong = "爱"
        val hanLongWords = listOf(LyricWord(begin = 0L, end = 1_500L, text = hanLong))
        val hanShortWords = listOf(LyricWord(begin = 0L, end = 500L, text = hanLong))
        val settledHan = listOf(LyricWord(begin = -5_000L, end = -4_500L, text = hanLong))
        val fillField = AodWordSyncTextView::class.java.getDeclaredField("fill").apply { isAccessible = true }
        val fillWordsField = AodWordSyncTextView::class.java.getDeclaredField("fillWords").apply { isAccessible = true }
        val syncWordsField = AodWordSyncTextView::class.java.getDeclaredField("syncWords").apply { isAccessible = true }
        val charLeftField = AodWordSyncTextView::class.java.getDeclaredField("charLeft").apply { isAccessible = true }
        val charRightField = AodWordSyncTextView::class.java.getDeclaredField("charRight").apply { isAccessible = true }

        fun drawHanAtSameLift(wordsForPlan: List<LyricWord>, backing: Boolean = false, motion: Boolean = true): Bitmap {
            view.text = hanLong
            view.setTextColor(Color.WHITE)
            view.standbyBackgroundRow = backing
            view.standbyWordMotion = motion
            LyriconDataBridge.currentPosition = 900L
            view.bindWordSync("main", hanLong, wordsForPlan, playing = false, wordMotionEligible = motion) {}
            layoutAndDrawWithBg(view, Color.BLACK, 240, 140)
            val cl = charLeftField.get(view) as FloatArray
            val cr = charRightField.get(view) as FloatArray
            val fixed = AodWordFill.build(
                text = hanLong,
                words = settledHan,
                charWidth = { (cr[it] - cl[it]).toDouble() },
                edgePx = 10.0,
                leaveMs = null,
            )!!
            fillField.set(view, fixed)
            fillWordsField.set(view, syncWordsField.get(view))
            return layoutAndDrawWithBg(view, Color.BLACK, 240, 140)
        }

        val hanLongBmp = drawHanAtSameLift(hanLongWords, backing = false, motion = true)
        val hanShortNoGlowBmp = drawHanAtSameLift(hanShortWords, backing = false, motion = true)
        val hanBackingBmp = drawHanAtSameLift(hanLongWords, backing = true, motion = true)
        val hanOffBmp = drawHanAtSameLift(hanLongWords, backing = false, motion = false)

        fun countHaloOutsideRef(testBmp: Bitmap, refBmp: Bitmap): Int {
            var count = 0
            for (y in 2 until testBmp.height - 2) {
                for (x in 2 until testBmp.width - 2) {
                    val r = Color.red(testBmp.getPixel(x, y))
                    if (r in 10..150 && Color.red(refBmp.getPixel(x, y)) < 8) {
                        count++
                    }
                }
            }
            return count
        }

        val longHalo = countHaloOutsideRef(hanLongBmp, hanShortNoGlowBmp)
        val backingHalo = countHaloOutsideRef(hanBackingBmp, hanShortNoGlowBmp)
        val offHalo = countHaloOutsideRef(hanOffBmp, hanShortNoGlowBmp)
        // 验证中文单字长音同步具备英文同款缩放：主体亮像素（>=220）包围盒高度大于无柔光短音对照。
        fun brightHeight(bmp: Bitmap): Int {
            var minY = bmp.height
            var maxY = -1
            for (y in 0 until bmp.height) {
                for (x in 0 until bmp.width) {
                    if (Color.red(bmp.getPixel(x, y)) >= 220) {
                        if (y < minY) minY = y
                        if (y > maxY) maxY = y
                    }
                }
            }
            return if (maxY >= minY) maxY - minY + 1 else 0
        }
        val longCoreH = brightHeight(hanLongBmp)
        val shortCoreH = brightHeight(hanShortNoGlowBmp)

        val compare = Bitmap.createBitmap(240 * 3, 180, Bitmap.Config.ARGB_8888)
        val cc = Canvas(compare)
        cc.drawColor(Color.rgb(20, 20, 24))
        val lp = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.LTGRAY
            textSize = 18f
        }
        cc.drawBitmap(hanShortNoGlowBmp, 0f, 36f, null)
        cc.drawText("Short 500ms (no glow)", 8f, 24f, lp)
        cc.drawBitmap(hanLongBmp, 240f, 36f, null)
        cc.drawText("Long 1500ms (halo=$longHalo)", 248f, 24f, lp)
        cc.drawBitmap(hanBackingBmp, 480f, 36f, null)
        cc.drawText("Backing 1500ms (halo=$backingHalo)", 488f, 24f, lp)
        savePng(compare, File(outDir, "${tag}_han_compare.png"))

        sb.appendLine("HAN_LONG_HALO_PIXELS: $longHalo (backing=$backingHalo, off=$offHalo, coreH=$longCoreH vs shortCoreH=$shortCoreH)")
        File(outDir, "$tag.txt").writeText(sb.toString())
        println("=== DIAGNOSTIC ($tag) ===\n$sb")

        if (tag == "after_fixed") {
            assertTrue("Han long note must render visible halo outside glyph, got $longHalo", longHalo > 200)
            assertTrue("Backing Han must not emit long-note halo, got $backingHalo", backingHalo < 20)
            assertTrue(
                "Chinese long note must scale like English long note: longCoreH=$longCoreH shortCoreH=$shortCoreH",
                longCoreH in (shortCoreH + 2)..(shortCoreH + 16),
            )
        }
    }

    @Test
    fun `smooth subpixel lift eliminates integer staircase for chinese and english at 60hz and 120hz`() {
        listOf(
            "CN_60Hz" to ("歌" to 1000.0 / 60.0),
            "CN_120Hz" to ("歌" to 1000.0 / 120.0),
            "EN_60Hz" to ("Hello" to 1000.0 / 60.0),
            "EN_120Hz" to ("Hello" to 1000.0 / 120.0),
        ).forEach { (label, pair) ->
            val rows = measureLiftCurve(pair.first, pair.second)
            val stats = summarizeLiftStats(label, rows)
            var maxErr = 0.0
            var maxStepErr = 0.0
            val distinct = HashSet<Int>()
            for (i in rows.indices) {
                val (_, actual, theory) = rows[i]
                val err = kotlin.math.abs(actual - theory)
                if (err > maxErr) maxErr = err
                distinct += (actual * 100.0).toInt()
                if (i > 0) {
                    val dActual = actual - rows[i - 1].second
                    val dTheory = theory - rows[i - 1].third
                    val stepErr = kotlin.math.abs(dActual - dTheory)
                    if (stepErr > maxStepErr) maxStepErr = stepErr
                }
            }
            assertTrue("$stats -> expected smooth distinct Y positions", distinct.size >= 45)
            assertTrue("$stats -> maxErrPx too large: $maxErr", maxErr <= 0.15)
            assertTrue("$stats -> maxStepErrPx too large: $maxStepErr", maxStepErr <= 0.15)
        }
    }

    @Test
    fun `sdr extra glow trails smoothly left to right across english and single han char without dimming sung body`() {
        val outDir = File("build/reports/standby-trail-fade").apply { mkdirs() }
        val sb = StringBuilder()

        fun drawAt(text: String, words: List<LyricWord>, posMs: Long, motion: Boolean = true, backing: Boolean = false, w: Int = 520, h: Int = 140): Bitmap {
            view.text = text
            view.setTextColor(if (backing) StandbyAodPolicy.BACKING_TEXT_COLOR_ARGB else Color.WHITE)
            view.standbyBackgroundRow = backing
            view.standbyWordMotion = motion
            view.standbyWordHighlightHdr = false
            view.standbyWordHighlightHdrRatio = 1f
            LyriconDataBridge.currentPosition = posMs
            view.bindWordSync("main", text, words, playing = false, wordMotionEligible = motion) {}
            return layoutAndDrawWithBg(view, Color.BLACK, w, h)
        }

        fun haloSum(bmp: Bitmap, refNoGlow: Bitmap, xRange: IntRange): Long {
            var sum = 0L
            val lo = xRange.first.coerceIn(0, bmp.width - 1)
            val hi = xRange.last.coerceIn(lo, bmp.width - 1)
            for (y in 2 until bmp.height - 2) {
                for (x in lo..hi) {
                    val r = Color.red(bmp.getPixel(x, y))
                    val ref = Color.red(refNoGlow.getPixel(x, y))
                    if (ref < 8 && r > ref) {
                        sum += (r - ref)
                    }
                }
            }
            return sum
        }

        fun charBounds(target: AodWordSyncTextView, start: Int, end: Int): Pair<Int, Int> {
            val l = target.layout
            val left = minOf(l.getPrimaryHorizontal(start), l.getPrimaryHorizontal(end)).toInt().coerceIn(0, target.width - 1)
            val right = maxOf(l.getPrimaryHorizontal(start), l.getPrimaryHorizontal(end)).toInt().coerceIn(left + 1, target.width)
            return left to right
        }

        // 同时间戳同缩放去柔光参考帧（隔离英文末尾仍在进行中的缩放回落）。
        fun drawNoGlowRefAt(text: String, words: List<LyricWord>, posMs: Long, w: Int = 520, h: Int = 140): Bitmap {
            val orig = drawAt(text, words, posMs = posMs, motion = true, w = w, h = h)
            val planField = AodWordSyncTextView::class.java.getDeclaredField("motionPlan").apply { isAccessible = true }
            val plan = planField.get(view) as AodWordMotion.AodWordMotionPlan
            val glowRunsField = AodWordMotion.MotionWord::class.java.getDeclaredField("glowRuns").apply { isAccessible = true }
            val saved = plan.allWords.map { glowRunsField.get(it) }
            try {
                plan.allWords.forEach { glowRunsField.set(it, emptyArray<AodWordMotion.GlowRun>()) }
                return layoutAndDrawWithBg(view, Color.BLACK, w, h)
            } finally {
                plan.allWords.forEachIndexed { i, wd -> glowRunsField.set(wd, saved[i]) }
            }
            @Suppress("UNREACHABLE_CODE")
            return orig
        }

        // 1) 英文长词 "WWlove"（0..2000ms）：词末保持真实柔光，退光期从左向右退去，主体已唱白不降。
        val enText = "WWlove"
        val enWords = listOf(LyricWord(begin = 0L, end = 2_000L, text = enText))
        val enEndRef = drawNoGlowRefAt(enText, enWords, posMs = 2_000L)
        val (enL, enR) = charBounds(view, 0, enText.length)
        val enMid = (enL + enR) / 2
        val enEnd = drawAt(enText, enWords, posMs = 2_000L)
        val enTrailRef = drawNoGlowRefAt(enText, enWords, posMs = 2_300L)
        val enTrail = drawAt(enText, enWords, posMs = 2_300L)
        val enAfterRef = drawNoGlowRefAt(enText, enWords, posMs = 2_620L)
        val enAfter = drawAt(enText, enWords, posMs = 2_620L)
        val enEndSum = haloSum(enEnd, enEndRef, (enL - 12)..(enR + 12))
        val enTrailL = haloSum(enTrail, enTrailRef, (enL - 12) until enMid)
        val enTrailR = haloSum(enTrail, enTrailRef, enMid..(enR + 12))
        val enAfterSum = haloSum(enAfter, enAfterRef, (enL - 12)..(enR + 12))
        val enBodyMax = maxChannel(enTrail, enL..enR)
        val maxDiffInfo = run {
            var maxD = 0
            var loc = ""
            for (y in 0 until enAfter.height) {
                for (x in 0 until enAfter.width) {
                    val r1 = Color.red(enAfter.getPixel(x, y))
                    val r0 = Color.red(enAfterRef.getPixel(x, y))
                    val d = r1 - r0
                    if (d > maxD) {
                        maxD = d
                        loc = "($x,$y): after=$r1 ref=$r0"
                    }
                }
            }
            "maxD=$maxD at $loc"
        }
        sb.appendLine("EN_WWlove: endHalo=$enEndSum trailMid(L=$enTrailL, R=$enTrailR) afterHalo=$enAfterSum bodyMax=$enBodyMax ($maxDiffInfo)")
        assertTrue("English word must hold real glow at word end, got $enEndSum", enEndSum > 1_000L)
        assertTrue("English SDR trail must fade L->R: left=$enTrailL right=$enTrailR", enTrailL < enTrailR)
        assertTrue("English sung body must stay pure white 255 during trail exit, got $enBodyMax", enBodyMax >= 253)
        assertEquals("English SDR glow must vanish completely after 600ms trail ($maxDiffInfo)", 0L, enAfterSum)

        // 2) 单汉字长音 "爱"（0..1500ms）：单字内部也从左向右柔和渐变熄灭。
        val hanText = "爱"
        val hanWords = listOf(LyricWord(begin = 0L, end = 1_500L, text = hanText))
        val hanRef = drawNoGlowRefAt(hanText, hanWords, posMs = 1_800L, w = 260, h = 140)
        val (hL, hR) = charBounds(view, 0, 1)
        val hMid = (hL + hR) / 2
        val hanEndRef = drawNoGlowRefAt(hanText, hanWords, posMs = 1_500L, w = 260, h = 140)
        val hanEnd = drawAt(hanText, hanWords, posMs = 1_500L, w = 260, h = 140)
        val hanTrail = drawAt(hanText, hanWords, posMs = 1_800L, w = 260, h = 140)
        val hanAfterRef = drawNoGlowRefAt(hanText, hanWords, posMs = 2_120L, w = 260, h = 140)
        val hanAfter = drawAt(hanText, hanWords, posMs = 2_120L, w = 260, h = 140)
        val hEndSum = haloSum(hanEnd, hanEndRef, (hL - 18)..(hR + 18))
        val hTrailL = haloSum(hanTrail, hanRef, (hL - 18) until hMid)
        val hTrailR = haloSum(hanTrail, hanRef, hMid..(hR + 18))
        val hAfterSum = haloSum(hanAfter, hanAfterRef, (hL - 18)..(hR + 18))
        val hBodyMax = maxChannel(hanTrail, hL..hR)
        sb.appendLine("HAN_SINGLE_爱: endHalo=$hEndSum trailMid(L=$hTrailL, R=$hTrailR) afterHalo=$hAfterSum bodyMax=$hBodyMax")
        assertTrue("Single Han must hold glow at word end, got $hEndSum", hEndSum > 1_000L)
        assertTrue("Single Han SDR trail must fade L->R internally: left=$hTrailL right=$hTrailR", hTrailL < hTrailR)
        assertTrue("Single Han sung body must stay pure white 255 during trail exit, got $hBodyMax", hBodyMax >= 253)
        assertEquals("Single Han SDR glow must vanish completely after 600ms trail", 0L, hAfterSum)

        // 3) 中文多字 "爱歌"（0..3000ms）：退光跨两字从左向右连续推进。
        val pairText = "爱歌"
        val pairWords = listOf(LyricWord(begin = 0L, end = 3_000L, text = pairText))
        val pairRef = drawNoGlowRefAt(pairText, pairWords, posMs = 3_300L, w = 320, h = 140)
        val (pL, pR) = charBounds(view, 0, 2)
        val pMid = (pL + pR) / 2
        val pairTrail = drawAt(pairText, pairWords, posMs = 3_300L, w = 320, h = 140)
        val pairTrailL = haloSum(pairTrail, pairRef, (pL - 18) until pMid)
        val pairTrailR = haloSum(pairTrail, pairRef, pMid..(pR + 18))
        sb.appendLine("HAN_PAIR_爱歌: trailMid(L=$pairTrailL, R=$pairTrailR)")
        assertTrue("Han pair SDR trail must fade L->R: left=$pairTrailL right=$pairTrailR", pairTrailL < pairTrailR)

        // 4) 验证未唱字无提前光晕（t=0ms 与 t=400ms 右侧未唱字符）。
        val enPreRef = drawNoGlowRefAt(enText, enWords, posMs = 0L)
        val enPre = drawAt(enText, enWords, posMs = 0L)
        val enPreHalo = haloSum(enPre, enPreRef, (enL - 12)..(enR + 12))
        val pairPreRef = drawNoGlowRefAt(pairText, pairWords, posMs = 500L, w = 320, h = 140)
        val pairPre = drawAt(pairText, pairWords, posMs = 500L, w = 320, h = 140)
        val secondCharLeft = charBounds(view, 1, 2).first
        val unsungSecondHalo = haloSum(pairPre, pairPreRef, (secondCharLeft + 4)..(pR + 12))
        sb.appendLine("EARLY_HALO_CHECK: enPre=$enPreHalo pairUnsungSecond=$unsungSecondHalo")
        assertEquals("Pre-sing word must emit 0 early glow", 0L, enPreHalo)
        assertEquals("Unsung second Han char must emit 0 early glow", 0L, unsungSecondHalo)

        // 5) 输出原尺寸连续帧对照图（SDR，HDR 关；时间标签独立置于左侧栏，不遮挡任何字形）。
        val enTimes = listOf(2_000L, 2_150L, 2_300L, 2_450L, 2_620L)
        val hanTimes = listOf(1_500L, 1_650L, 1_800L, 1_950L, 2_120L)
        val labelGutterW = 140
        val sheet = Bitmap.createBitmap(labelGutterW + 780, 140 * (enTimes.size + 1), Bitmap.Config.ARGB_8888)
        val sc = Canvas(sheet)
        sc.drawColor(Color.rgb(16, 16, 20))
        val lp = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.LTGRAY
            textSize = 20f
        }
        sc.drawText("SDR EXTRA GLOW TRAIL (HDR OFF) | LEFT: WWlove | RIGHT: 爱 (labels outside glyph area)", 16f, 44f, lp)
        val sepPaint = android.graphics.Paint().apply { color = Color.rgb(48, 48, 56) }
        for (i in enTimes.indices) {
            val y = (i + 1) * 140f
            val eBmp = drawAt(enText, enWords, posMs = enTimes[i], w = 520, h = 140)
            val hBmp = drawAt(hanText, hanWords, posMs = hanTimes[i], w = 260, h = 140)
            sc.drawLine(0f, y, sheet.width.toFloat(), y, sepPaint)
            sc.drawText("+${enTimes[i] - 2_000L}ms", 16f, y + 76f, lp)
            sc.drawBitmap(eBmp, labelGutterW.toFloat(), y, null)
            sc.drawBitmap(hBmp, (labelGutterW + 520).toFloat(), y, null)
        }
        savePng(sheet, File(outDir, "sdr_trail_frames.png"))
        File(outDir, "sdr_trail_report.txt").writeText(sb.toString())
        println("=== SDR TRAIL REPORT ===\n$sb")
    }

    @Test
    fun `last word glow finishes left to right trail before leaveMs across gap cases and does not relight on unbind`() {
        val outDir = File("build/reports/standby-trail-leave").apply { mkdirs() }
        val sb = StringBuilder()

        fun drawWithLeave(text: String, words: List<LyricWord>, posMs: Long, leaveMs: Long?, w: Int = 520, h: Int = 140): Bitmap {
            view.text = text
            view.setTextColor(Color.WHITE)
            view.standbyBackgroundRow = false
            view.standbyWordMotion = true
            view.standbyWordHighlightHdr = false
            view.standbyWordHighlightHdrRatio = 1f
            LyriconDataBridge.currentPosition = posMs
            view.bindWordSync("main", text, words, playing = true, wordMotionEligible = true) {}
            setSyncLeaveMsForTest(view, leaveMs)
            return layoutAndDrawWithBg(view, Color.BLACK, w, h)
        }

        fun drawNoGlowRef(text: String, words: List<LyricWord>, posMs: Long, leaveMs: Long?, w: Int = 520, h: Int = 140): Bitmap {
            drawWithLeave(text, words, posMs, leaveMs, w, h)
            val planField = AodWordSyncTextView::class.java.getDeclaredField("motionPlan").apply { isAccessible = true }
            val plan = planField.get(view) as AodWordMotion.AodWordMotionPlan
            val glowRunsField = AodWordMotion.MotionWord::class.java.getDeclaredField("glowRuns").apply { isAccessible = true }
            val saved = plan.allWords.map { glowRunsField.get(it) }
            try {
                plan.allWords.forEach { glowRunsField.set(it, emptyArray<AodWordMotion.GlowRun>()) }
                return layoutAndDrawWithBg(view, Color.BLACK, w, h)
            } finally {
                plan.allWords.forEachIndexed { i, wd -> glowRunsField.set(wd, saved[i]) }
            }
        }

        fun excessHalo(bmp: Bitmap, ref: Bitmap): Long {
            var sum = 0L
            for (y in 2 until bmp.height - 2) {
                for (x in 2 until bmp.width - 2) {
                    val r = Color.red(bmp.getPixel(x, y))
                    val rr = Color.red(ref.getPixel(x, y))
                    if (rr < 8 && r > rr) sum += (r - rr)
                }
            }
            return sum
        }

        val text = "爱"
        val words = listOf(LyricWord(begin = 0L, end = 1_500L, text = text))
        val cases = listOf(
            "tight_0ms" to 1_500L,
            "gap_100ms" to 1_600L,
            "gap_300ms" to 1_800L,
            "early_cut_1200ms" to 1_200L,
            "gap_700ms" to 2_200L,
            "unknown_null" to null,
        )
        for ((name, leave) in cases) {
            val checkPos = leave?.let { (it - AodWordMotion.TRAIL_LEAVE_MARGIN_MS).toLong() } ?: 2_120L
            val ref = drawNoGlowRef(text, words, checkPos, leave, w = 260, h = 140)
            val bmp = drawWithLeave(text, words, checkPos, leave, w = 260, h = 140)
            val halo = excessHalo(bmp, ref)
            val body = maxChannel(bmp, 0 until bmp.width)
            sb.appendLine("$name (leave=$leave, check=$checkPos): beforeLeaveHalo=$halo bodyMax=$body")
            assertTrue("$name body must stay white >=253, got $body", body >= 253)
            if (leave != null) {
                assertTrue("$name glow must vanish strictly before leaveMs (at leave-16ms), got $halo", halo < 50L)
            } else {
                assertEquals("unknown leave must vanish cleanly after 600ms trail", 0L, halo)
            }
        }

        // 模拟真实紧接切句（leave=1600ms，fade=1320..1584ms）：激活态 1470ms 处柔和左暗右亮渐变退场，1584ms 切句前已完全清零。
        view.standbyWordHighlightHdr = true
        view.standbyWordHighlightHdrRatio = 2.5f
        val activeWipeRef = drawNoGlowRef(text, words, 1_470L, leaveMs = 1_600L, w = 260, h = 140)
        val activeWipeBmp = drawWithLeave(text, words, 1_470L, leaveMs = 1_600L, w = 260, h = 140)
        view.standbyWordHighlightHdr = true
        view.standbyWordHighlightHdrRatio = 2.5f
        val planRef = AodWordSyncTextView::class.java.getDeclaredField("motionPlan")
            .apply { isAccessible = true }.get(view) as AodWordMotion.AodWordMotionPlan
        val midX = planRef.allWords.single().centerX.toInt().coerceIn(8, activeWipeBmp.width - 8)
        var leftHalo = 0L
        var rightHalo = 0L
        for (y in 2 until activeWipeBmp.height - 2) {
            for (x in 2 until activeWipeBmp.width - 2) {
                val r = Color.red(activeWipeBmp.getPixel(x, y))
                val rr = Color.red(activeWipeRef.getPixel(x, y))
                if (rr < 8 && r > rr) {
                    if (x < midX) leftHalo += (r - rr) else rightHalo += (r - rr)
                }
            }
        }
        assertTrue(
            "Active-line exit at 1470ms (leave=1600ms) must fade L->R softly: left=$leftHalo right=$rightHalo",
            rightHalo > leftHalo * 1.5 && rightHalo > 150L,
        )

        val strip = Bitmap.createBitmap(140 + 260 * 5, 160, Bitmap.Config.ARGB_8888)
        val sc = Canvas(strip)
        sc.drawColor(Color.rgb(16, 16, 20))
        val lp = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Color.LTGRAY; textSize = 18f }
        fun drawNoGlowRefCurrentPose(target: AodWordSyncTextView, w: Int, h: Int): Bitmap {
            val planField = AodWordSyncTextView::class.java.getDeclaredField("motionPlan").apply { isAccessible = true }
            val plan = planField.get(target) as? AodWordMotion.AodWordMotionPlan
                ?: return layoutAndDrawWithBg(target, Color.BLACK, w, h)
            val glowRunsField = AodWordMotion.MotionWord::class.java.getDeclaredField("glowRuns").apply { isAccessible = true }
            val saved = plan.allWords.map { glowRunsField.get(it) }
            try {
                plan.allWords.forEach { glowRunsField.set(it, emptyArray<AodWordMotion.GlowRun>()) }
                return layoutAndDrawWithBg(target, Color.BLACK, w, h)
            } finally {
                plan.allWords.forEachIndexed { i, wd -> glowRunsField.set(wd, saved[i]) }
            }
        }

        val atLeave = drawWithLeave(text, words, 1_584L, leaveMs = 1_600L, w = 260, h = 140)
        // 切句解绑：退光已在 leave-16ms 前完成，进入 settling 不得复亮，且结束后自动释放 HDR。
        view.bindWordSync("main", text, words = null, playing = false, wordMotionEligible = false, allowSettleBack = true) {}
        assertTrue("Expected active settling after unbind", view.isSettlingMotion)
        val settledStart = layoutAndDrawWithBg(view, Color.BLACK, 260, 140)
        val startRef = drawNoGlowRefCurrentPose(view, 260, 140)
        val startHalo = excessHalo(settledStart, startRef)
        assertTrue("Settling start at leaveMs must already be glow-free (no blur smear), got $startHalo", startHalo < 50L)
        ShadowSystemClock.advanceBy(Duration.ofMillis(70))
        val settledMid = layoutAndDrawWithBg(view, Color.BLACK, 260, 140)
        val midRef = drawNoGlowRefCurrentPose(view, 260, 140)
        val midHalo = excessHalo(settledMid, midRef)
        assertTrue("Settling mid must not relight glow, got $midHalo", midHalo < 50L)
        ShadowSystemClock.advanceBy(Duration.ofMillis(270))
        val settledDone = layoutAndDrawWithBg(view, Color.BLACK, 260, 140)
        val doneRef = drawNoGlowRefCurrentPose(view, 260, 140)
        assertFalse("Settling must finish after transition duration", view.isSettlingMotion)
        assertFalse("HDR must auto-release when settling finishes with syncWords==null", view.standbyWordHighlightHdr)
        assertTrue("Settled frame after transition must not retain glow, got ${excessHalo(settledDone, doneRef)}", excessHalo(settledDone, doneRef) < 80L)
        listOf(activeWipeBmp, atLeave, settledStart, settledMid, settledDone).forEachIndexed { idx, bmp ->
            sc.drawBitmap(bmp, (140 + idx * 260).toFloat(), 0f, null)
            sc.drawText("step=$idx", (148 + idx * 260).toFloat(), 154f, lp)
        }
        sc.drawText("leave=1600ms", 12f, 80f, lp)
        savePng(strip, File(outDir, "leave_handoff_frames.png"))
        File(outDir, "leave_handoff_report.txt").writeText(sb.toString())
        println("=== LEAVE HANDOFF REPORT ===\n$sb")
    }

    @Test
    fun `tight line handoff unbinds old view and binds next view at leave on same clock for chinese and english`() {
        val outDir = File("build/reports/standby-trail-leave").apply { mkdirs() }
        val sb = StringBuilder()

        fun createLineView(): AodWordSyncTextView = AodWordSyncTextView(activity).apply {
            includeFontPadding = false
            setTextColor(Color.WHITE)
            textSize = 24f
            standbyBackgroundRow = false
            standbyWordMotion = true
            standbyWordHighlightHdr = false
            standbyWordHighlightHdrRatio = 1f
        }

        fun drawNoGlowRef(
            target: AodWordSyncTextView,
            w: Int,
            h: Int,
        ): Bitmap {
            val planField = AodWordSyncTextView::class.java.getDeclaredField("motionPlan").apply { isAccessible = true }
            val plan = planField.get(target) as? AodWordMotion.AodWordMotionPlan
                ?: return layoutAndDrawWithBg(target, Color.BLACK, w, h)
            val glowRunsField = AodWordMotion.MotionWord::class.java.getDeclaredField("glowRuns").apply { isAccessible = true }
            val saved = plan.allWords.map { glowRunsField.get(it) }
            try {
                plan.allWords.forEach { glowRunsField.set(it, emptyArray<AodWordMotion.GlowRun>()) }
                return layoutAndDrawWithBg(target, Color.BLACK, w, h)
            } finally {
                plan.allWords.forEachIndexed { i, wd -> glowRunsField.set(wd, saved[i]) }
            }
        }

        fun excessHalo(bmp: Bitmap, ref: Bitmap): Long {
            var sum = 0L
            for (y in 2 until bmp.height - 2) {
                for (x in 2 until bmp.width - 2) {
                    val r = Color.red(bmp.getPixel(x, y))
                    val rr = Color.red(ref.getPixel(x, y))
                    if (rr < 8 && r > rr) sum += (r - rr)
                }
            }
            return sum
        }

        fun redSum(bmp: Bitmap): Long {
            var sum = 0L
            for (y in 0 until bmp.height) {
                for (x in 0 until bmp.width) {
                    sum += Color.red(bmp.getPixel(x, y))
                }
            }
            return sum
        }

        fun wordXBounds(target: AodWordSyncTextView, start: Int, end: Int): IntRange {
            val l = target.layout
            val left = minOf(l.getPrimaryHorizontal(start), l.getPrimaryHorizontal(end)).toInt().coerceIn(0, target.width - 1)
            val right = maxOf(l.getPrimaryHorizontal(start), l.getPrimaryHorizontal(end)).toInt().coerceIn(left + 1, target.width - 1)
            return left..right
        }

        data class HandoffCase(
            val label: String,
            val oldText: String,
            val oldWords: List<LyricWord>,
            val leaveMs: Long,
            val nextText: String,
            val nextWords: List<LyricWord>,
            val nextFirstWordEndChar: Int,
            val nextSecondWordStartChar: Int,
            val midOffsetMs: Long,
            val w1DoneOffsetMs: Long,
            val endOffsetMs: Long,
            val w: Int,
        )

        val cases = listOf(
            HandoffCase(
                label = "CN_tight_handoff",
                oldText = "爱",
                oldWords = listOf(LyricWord(begin = 0L, end = 1_500L, text = "爱")),
                leaveMs = 1_500L,
                nextText = "歌声",
                nextWords = listOf(
                    LyricWord(begin = 1_500L, end = 1_900L, text = "歌"),
                    LyricWord(begin = 1_900L, end = 2_300L, text = "声"),
                ),
                nextFirstWordEndChar = 1,
                nextSecondWordStartChar = 1,
                midOffsetMs = 200L,
                w1DoneOffsetMs = 450L,
                endOffsetMs = 850L,
                w = 340,
            ),
            HandoffCase(
                label = "EN_tight_handoff",
                oldText = "WWlove",
                oldWords = listOf(LyricWord(begin = 0L, end = 2_000L, text = "WWlove")),
                leaveMs = 2_000L,
                nextText = "stay home",
                nextWords = listOf(
                    LyricWord(begin = 2_000L, end = 2_500L, text = "stay "),
                    LyricWord(begin = 2_500L, end = 3_000L, text = "home"),
                ),
                nextFirstWordEndChar = 4,
                nextSecondWordStartChar = 5,
                midOffsetMs = 250L,
                w1DoneOffsetMs = 550L,
                endOffsetMs = 1_050L,
                w = 460,
            ),
        )

        val rowH = 120
        val labelGutterW = 160
        val headerH = 44
        val frameLabels = listOf("leave-140", "leave-16", "leave", "midW1", "w1Done", "nextEnd")
        val maxCaseW = cases.maxOf { it.w }
        val sheetH = cases.size * (headerH + rowH * 2 + 24)
        val sheetW = labelGutterW + frameLabels.size * maxCaseW
        val sheet = Bitmap.createBitmap(sheetW, sheetH, Bitmap.Config.ARGB_8888)
        val sc = Canvas(sheet)
        sc.drawColor(Color.rgb(16, 16, 20))
        val lp = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.LTGRAY
            textSize = 18f
        }
        val divPaint = android.graphics.Paint().apply { color = Color.rgb(58, 58, 68) }

        cases.forEachIndexed { caseIdx, c ->
            val oldView = createLineView()
            val nextView = createLineView()
            val container = FrameLayout(activity).apply {
                addView(oldView, FrameLayout.LayoutParams(c.w, rowH))
                addView(nextView, FrameLayout.LayoutParams(c.w, rowH))
            }
            host.addView(container, FrameLayout.LayoutParams(c.w, rowH * 2))

            // 预热旧句绑定（含真实 leaveMs）
            oldView.text = c.oldText
            nextView.text = ""
            LyriconDataBridge.currentPosition = c.leaveMs - 140L
            oldView.bindWordSync("old_${c.label}", c.oldText, c.oldWords, playing = true, wordMotionEligible = true) {}
            setSyncLeaveMsForTest(oldView, c.leaveMs)

            val yBase = caseIdx * (headerH + rowH * 2 + 24)
            sc.drawText(
                "${c.label} | old=\"${c.oldText}\" -> next=\"${c.nextText}\" (leave=${c.leaveMs}ms)",
                16f,
                yBase + 28f,
                lp,
            )
            sc.drawText("OLD LINE", 16f, yBase + headerH + rowH * 0.5f + 6f, lp)
            sc.drawText("NEXT LINE", 16f, yBase + headerH + rowH * 1.5f + 6f, lp)

            val times = listOf(
                c.leaveMs - 140L,
                c.leaveMs - 16L,
                c.leaveMs,
                c.leaveMs + c.midOffsetMs,
                c.leaveMs + c.w1DoneOffsetMs,
                c.leaveMs + c.endOffsetMs,
            )
            var prevNextRedSum = -1L
            var nextMaxAtLeave = -1

            times.forEachIndexed { colIdx, t ->
                LyriconDataBridge.currentPosition = t
                if (colIdx == 2) {
                    // 在同一播放时钟 leave 时刻：旧句真实解绑 + 新句真实绑定
                    oldView.bindWordSync(
                        "old_${c.label}",
                        c.oldText,
                        words = null,
                        playing = false,
                        wordMotionEligible = false,
                        allowSettleBack = true,
                    ) {}
                    nextView.text = c.nextText
                    nextView.bindWordSync(
                        "next_${c.label}",
                        c.nextText,
                        c.nextWords,
                        playing = true,
                        wordMotionEligible = true,
                    ) {}
                } else if (colIdx > 2) {
                    val stepDelta = t - times[colIdx - 1]
                    if (stepDelta > 0L) {
                        ShadowSystemClock.advanceBy(Duration.ofMillis(stepDelta))
                    }
                }

                val oldBmp = layoutAndDrawWithBg(oldView, Color.BLACK, c.w, rowH)
                val nextBmp = if (t < c.leaveMs) {
                    Bitmap.createBitmap(c.w, rowH, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }
                } else {
                    layoutAndDrawWithBg(nextView, Color.BLACK, c.w, rowH)
                }

                val x = (labelGutterW + colIdx * maxCaseW).toFloat()
                val yOld = (yBase + headerH).toFloat()
                val yNext = yOld + rowH
                sc.drawBitmap(oldBmp, x, yOld, null)
                sc.drawBitmap(nextBmp, x, yNext, null)
                sc.drawLine(x, yNext, x + c.w, yNext, divPaint)
                sc.drawLine(x, yOld, x, yNext + rowH, divPaint)
                sc.drawText("${frameLabels[colIdx]} (${t}ms)", x + 8f, yNext + rowH + 17f, lp)

                when (colIdx) {
                    0 -> {
                        val ref = drawNoGlowRef(oldView, c.w, rowH)
                        val oldPlan = AodWordSyncTextView::class.java.getDeclaredField("motionPlan")
                            .apply { isAccessible = true }.get(oldView) as AodWordMotion.AodWordMotionPlan
                        val midX = oldPlan.allWords.single().centerX.toInt().coerceIn(8, c.w - 8)
                        var lHalo = 0L
                        var rHalo = 0L
                        for (y in 2 until rowH - 2) {
                            for (px in 2 until c.w - 2) {
                                val r = Color.red(oldBmp.getPixel(px, y))
                                val rr = Color.red(ref.getPixel(px, y))
                                if (rr < 8 && r > rr) {
                                    if (px < midX) lHalo += (r - rr) else rHalo += (r - rr)
                                }
                            }
                        }
                        sb.appendLine("${c.label} t=${t}ms (leave-140ms): activeWipeL=$lHalo activeWipeR=$rHalo")
                        assertTrue(
                            "${c.label} active-line exit at leave-140ms must fade L->R softly: left=$lHalo right=$rHalo",
                            rHalo > lHalo * 1.5 && rHalo > 150L,
                        )
                    }
                    1 -> {
                        val ref = drawNoGlowRef(oldView, c.w, rowH)
                        val oldHalo = excessHalo(oldBmp, ref)
                        val oldBody = maxChannel(oldBmp, 0 until oldBmp.width)
                        sb.appendLine("${c.label} t=${t}ms (leave-16ms): oldHalo=$oldHalo oldBody=$oldBody")
                        assertTrue("${c.label} old body at leave-16ms must stay full >=253, got $oldBody", oldBody >= 253)
                        assertTrue("${c.label} old trail must finish cleanly by leave-16ms, got $oldHalo", oldHalo < 50L)
                    }
                    2 -> {
                        val ref = drawNoGlowRef(oldView, c.w, rowH)
                        val oldHalo = excessHalo(oldBmp, ref)
                        val nextMax = maxChannel(nextBmp, 0 until nextBmp.width)
                        nextMaxAtLeave = nextMax
                        val nextSum = redSum(nextBmp)
                        prevNextRedSum = nextSum
                        sb.appendLine("${c.label} t=${t}ms (at leave): oldHalo=$oldHalo nextMax=$nextMax nextRedSum=$nextSum")
                        assertTrue("${c.label} old line must stay glow-free at leave (no blur smear), got $oldHalo", oldHalo < 50L)
                        assertTrue(
                            "${c.label} next line must start from unsung dim brightness (~102), got $nextMax",
                            nextMax in 96..115,
                        )
                    }
                    3 -> {
                        val ref = drawNoGlowRef(oldView, c.w, rowH)
                        val oldHalo = excessHalo(oldBmp, ref)
                        val w1Range = wordXBounds(nextView, 0, c.nextFirstWordEndChar)
                        val w2Range = wordXBounds(nextView, c.nextSecondWordStartChar, c.nextText.length)
                        val nextW1Max = maxChannel(nextBmp, w1Range)
                        val nextW2Max = maxChannel(nextBmp, w2Range)
                        val nextSum = redSum(nextBmp)
                        sb.appendLine(
                            "${c.label} t=${t}ms (midW1): oldHalo=$oldHalo nextW1Max=$nextW1Max nextW2Max=$nextW2Max nextRedSum=$nextSum",
                        )
                        assertTrue("${c.label} old line must stay cleared during settle, got $oldHalo", oldHalo < 50L)
                        assertTrue(
                            "${c.label} next line word1 must brighten above unsung baseline at midW1 (>$nextMaxAtLeave + 40), got $nextW1Max",
                            nextW1Max > nextMaxAtLeave + 40,
                        )
                        assertTrue("${c.label} next line word2 must stay unsung dim (96..115), got $nextW2Max", nextW2Max in 96..115)
                        assertTrue("${c.label} next line brightness must advance ($nextSum > $prevNextRedSum)", nextSum > prevNextRedSum)
                        prevNextRedSum = nextSum
                    }
                    4 -> {
                        val ref = drawNoGlowRef(oldView, c.w, rowH)
                        val oldHalo = excessHalo(oldBmp, ref)
                        val w1Range = wordXBounds(nextView, 0, c.nextFirstWordEndChar)
                        val nextW1Max = maxChannel(nextBmp, w1Range)
                        val nextSum = redSum(nextBmp)
                        sb.appendLine(
                            "${c.label} t=${t}ms (w1Done): oldHalo=$oldHalo nextW1Max=$nextW1Max nextRedSum=$nextSum",
                        )
                        assertTrue("${c.label} old line must finish fading after settle window, got $oldHalo", oldHalo < 80L)
                        assertTrue("${c.label} next line word1 must reach full white (>=253) after word1 end, got $nextW1Max", nextW1Max >= 253)
                        assertTrue("${c.label} next line brightness must continue advancing ($nextSum > $prevNextRedSum)", nextSum > prevNextRedSum)
                        prevNextRedSum = nextSum
                    }
                    5 -> {
                        val oldRef = drawNoGlowRef(oldView, c.w, rowH)
                        val oldHalo = excessHalo(oldBmp, oldRef)
                        val w1Range = wordXBounds(nextView, 0, c.nextFirstWordEndChar)
                        val w2Range = wordXBounds(nextView, c.nextSecondWordStartChar, c.nextText.length)
                        val nextW1Max = maxChannel(nextBmp, w1Range)
                        val nextW2Max = maxChannel(nextBmp, w2Range)
                        val nextSum = redSum(nextBmp)
                        sb.appendLine("${c.label} t=${t}ms (nextEnd): oldHalo=$oldHalo nextW1Max=$nextW1Max nextW2Max=$nextW2Max nextRedSum=$nextSum")
                        assertTrue("${c.label} old line must stay cleared at nextEnd, got $oldHalo", oldHalo < 80L)
                        assertTrue("${c.label} next line word1 must remain full white (>=253), got $nextW1Max", nextW1Max >= 253)
                        assertTrue("${c.label} next line word2 must reach full white (>=253) at line end, got $nextW2Max", nextW2Max >= 253)
                        assertTrue("${c.label} next line brightness must continue advancing ($nextSum > $prevNextRedSum)", nextSum > prevNextRedSum)

                        // 再次重复解绑旧句不得复亮
                        oldView.bindWordSync(
                            "old_${c.label}",
                            c.oldText,
                            words = null,
                            playing = false,
                            wordMotionEligible = false,
                            allowSettleBack = true,
                        ) {}
                        val repeatBmp = layoutAndDrawWithBg(oldView, Color.BLACK, c.w, rowH)
                        val repeatRef = drawNoGlowRef(oldView, c.w, rowH)
                        val repeatHalo = excessHalo(repeatBmp, repeatRef)
                        sb.appendLine("${c.label} repeat unbind: oldHalo=$repeatHalo")
                        assertTrue("${c.label} repeated unbind must not relight old line, got $repeatHalo", repeatHalo < 80L)
                    }
                }
            }
            host.removeView(container)
        }

        savePng(sheet, File(outDir, "dual_line_handoff_frames.png"))
        File(outDir, "dual_line_handoff_report.txt").writeText(sb.toString())
        println("=== DUAL LINE HANDOFF REPORT ===\n$sb")
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `steady state motion frame performs zero glyph cache map lookups and invalidates on style change`() {
        val text = "love"
        val words = listOf(LyricWord(begin = 0L, end = 2_000L, text = text))
        view.text = text
        view.setTextColor(Color.WHITE)
        view.standbyBackgroundRow = false
        view.standbyWordMotion = true
        view.standbyWordHighlightHdr = false
        view.standbyWordHighlightHdrRatio = 1f
        LyriconDataBridge.currentPosition = 1_200L
        view.bindWordSync("main", text, words, playing = false, wordMotionEligible = true) {}

        // 首帧填充 slot 缓存（每 cluster 最多查表一次）
        layoutAndDrawWithBg(view, Color.BLACK, 400, 140)
        assertTrue(
            "Expected initial frame to populate glyph slots, got ${view.lastFrameGlyphMapLookupsForTest}",
            view.lastFrameGlyphMapLookupsForTest in 1..text.length,
        )

        // 稳态后续帧：0 次 HashMap 查找
        LyriconDataBridge.currentPosition = 1_250L
        layoutAndDrawWithBg(view, Color.BLACK, 400, 140)
        assertEquals(0, view.lastFrameGlyphMapLookupsForTest)

        // 变更字号后必须自动失效重建
        view.paint.textSize += 2f
        LyriconDataBridge.currentPosition = 1_300L
        layoutAndDrawWithBg(view, Color.BLACK, 400, 140)
        assertTrue(
            "Expected paint change to invalidate glyph slots, got ${view.lastFrameGlyphMapLookupsForTest}",
            view.lastFrameGlyphMapLookupsForTest in 1..text.length,
        )

        // 再次稳态绘制：恢复 0 次 HashMap 查找
        LyriconDataBridge.currentPosition = 1_350L
        layoutAndDrawWithBg(view, Color.BLACK, 400, 140)
        assertEquals(0, view.lastFrameGlyphMapLookupsForTest)
    }
}
