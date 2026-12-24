/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Gainmap
import android.os.Build
import android.os.Looper
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.View
import android.widget.FrameLayout
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.lyric.model.LyricWord
import com.juren233.hyperlyricsenhanced.root.LivePreferenceRefreshPolicy
import com.juren233.hyperlyricsenhanced.root.LyriconDataBridge
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.aod.AodSettingsSpec
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.aod.AodSettingsState
import java.io.File
import java.io.FileOutputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
class StandbyWordHighlightHdrTest {

    private class FakeDisplayProbe(
        private val displayProvider: () -> Display?,
        var isHdr: Boolean = true,
        var ratioAvailable: Boolean = true,
        var currentRatio: Float = 1f,
        var highestRatio: Float = 1f,
    ) : StandbyHdrWindowController.DisplayProbe {
        var lastSnapshotSdk: Int = -1
        var highestRatioReadCount: Int = 0

        override fun getDisplay(view: View): Display? = displayProvider()

        override fun snapshot(display: Display, sdkInt: Int): StandbyHdrWindowController.DisplayHdrSnapshot {
            lastSnapshotSdk = sdkInt
            val effectiveHighest = if (sdkInt >= StandbyHdrWindowController.API_LEVEL_BAKLAVA) {
                highestRatioReadCount++
                highestRatio
            } else {
                1f
            }
            return StandbyHdrWindowController.DisplayHdrSnapshot(
                isHdr = isHdr,
                ratioAvailable = ratioAvailable,
                currentRatio = currentRatio,
                highestRatio = effectiveHighest,
            )
        }
    }

    private class FakeWindowOps : StandbyHdrWindowController.WindowOps {
        val attached = mutableMapOf<View, Boolean>()
        val updatable = mutableMapOf<View, Boolean>()
        /** 模拟宿主实际持有但绝不能在失败时原地污染的 colorMode。 */
        val hostColorMode = mutableMapOf<View, Int>()
        val applyCalls = mutableListOf<Pair<View, Int>>()
        var throwOnApply: Throwable? = null
        var returnOnApply: Boolean = true

        override fun isAttached(rootView: View): Boolean = attached[rootView] ?: true

        override fun canUpdateWindow(rootView: View): Boolean = updatable[rootView] ?: true

        override fun readColorMode(rootView: View): Int? = hostColorMode[rootView]

        override fun applyColorModeCopy(rootView: View, colorMode: Int): Boolean {
            applyCalls += rootView to colorMode
            throwOnApply?.let { throw it }
            if (!returnOnApply) return false
            hostColorMode[rootView] = colorMode
            return true
        }
    }

    private fun loadStringFromXml(relativePath: String, name: String): String? {
        val file = File(relativePath).takeIf { it.isFile } ?: File("app/$relativePath")
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        for (i in 0 until nodes.length) {
            val node = nodes.item(i)
            val attr = node.attributes?.getNamedItem("name")?.nodeValue
            if (attr == name) return node.textContent
        }
        return null
    }

    private fun makeRootPair(): Triple<FrameLayout, FrameLayout, Display> {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val display = activity.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        return Triple(FrameLayout(activity), FrameLayout(activity), display)
    }

    @Test
    fun `strings default and preference refresh wiring match specification`() {
        assertEquals(
            "在锁屏Standby启用高光HDR",
            loadStringFromXml("src/main/res/values/strings.xml", "title_aod_standby_word_highlight_hdr"),
        )
        assertEquals(
            "只有支持局部HDR的设备有效",
            loadStringFromXml("src/main/res/values/strings.xml", "summary_aod_standby_word_highlight_hdr"),
        )
        val context = RuntimeEnvironment.getApplication()
        val compiledTitle = runCatching {
            context.getString(R.string.title_aod_standby_word_highlight_hdr)
        }.getOrNull()
        val compiledSummary = runCatching {
            context.getString(R.string.summary_aod_standby_word_highlight_hdr)
        }.getOrNull()
        if (compiledTitle != null) {
            assertEquals("在锁屏Standby启用高光HDR", compiledTitle)
            assertEquals("只有支持局部HDR的设备有效", compiledSummary)
        }
        assertFalse(RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_WORD_HIGHLIGHT_HDR)
        assertTrue(
            LivePreferenceRefreshPolicy.contains(
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_WORD_HIGHLIGHT_HDR
            )
        )
    }

    @Test
    fun `settings card order visibility and copy match specification`() {
        val file = File("src/main/java/com/juren233/hyperlyricsenhanced/ui/page/hooksettings/aod/AodSettingsSections.kt")
            .takeIf { it.isFile }
            ?: File("app/src/main/java/com/juren233/hyperlyricsenhanced/ui/page/hooksettings/aod/AodSettingsSections.kt")
        val source = file.readText()
        val dynamicIdx = source.indexOf("AodDynamicEffectsCard(state)")
        val hdrVisIdx = source.indexOf("visible = state.isStandbyStyle && state.standbyWordSyncEffect")
        val hdrTitleIdx = source.indexOf("R.string.title_aod_standby_word_highlight_hdr")
        val hdrSummaryIdx = source.indexOf("R.string.summary_aod_standby_word_highlight_hdr")
        val burnInIdx = source.indexOf("R.string.title_aod_standby_burn_in_protection")
        assertTrue("dynamicIdx=$dynamicIdx hdrVisIdx=$hdrVisIdx", dynamicIdx in 0 until hdrVisIdx)
        assertTrue("hdrVisIdx=$hdrVisIdx hdrTitleIdx=$hdrTitleIdx", hdrVisIdx in 0 until hdrTitleIdx)
        assertTrue("hdrTitleIdx=$hdrTitleIdx hdrSummaryIdx=$hdrSummaryIdx", hdrTitleIdx in 0 until hdrSummaryIdx)
        assertTrue("hdrSummaryIdx=$hdrSummaryIdx burnInIdx=$burnInIdx", hdrSummaryIdx in 0 until burnInIdx)
        val block = source.substring(hdrVisIdx, burnInIdx)
        assertTrue(block.contains("SectionEnter"))
        assertTrue(block.contains("SectionExit"))
        assertTrue(block.contains("WorkspaceCard"))
        assertTrue(block.contains("SwitchPreference"))
        assertTrue(block.contains("state.standbyWordHighlightHdr"))
        assertTrue(block.contains("state::updateStandbyWordHighlightHdr"))
    }

    @Test
    fun `settings state persists hdr toggle independently when parent word sync toggles off`() {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("test_hdr_prefs", Context.MODE_PRIVATE).apply {
            edit(commit = true) { clear() }
        }
        val state = AodSettingsState(
            spec = AodSettingsSpec.LockScreen,
            prefs = prefs,
            save = { key, value ->
                prefs.edit(commit = true) {
                    if (value is Boolean) putBoolean(key, value)
                }
            },
        )
        assertFalse(state.standbyWordHighlightHdr)
        assertTrue(state.standbyWordSyncEffect)

        state.updateStandbyWordHighlightHdr(true)
        assertTrue(state.standbyWordHighlightHdr)
        assertTrue(prefs.getBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_WORD_HIGHLIGHT_HDR, false))

        state.updateStandbyWordSyncEffect(false)
        assertFalse(state.standbyWordSyncEffect)
        assertTrue(state.standbyWordHighlightHdr)
        assertTrue(prefs.getBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_WORD_HIGHLIGHT_HDR, false))
    }

    @Test
    fun `controller enforces api 33 34 35 and 36 isolation and separates request from measured headroom`() {
        val (rootA, _, fakeDisplay) = makeRootPair()
        val hwRoot = object : FrameLayout(rootA.context) {
            override fun isHardwareAccelerated(): Boolean = true
        }

        // API 33：完全回落 SDR，不请求窗口模式。
        val probe33 = FakeDisplayProbe({ fakeDisplay }, isHdr = true, ratioAvailable = true, currentRatio = 2f, highestRatio = 8f)
        val ops33 = FakeWindowOps().apply { hostColorMode[hwRoot] = ActivityInfo.COLOR_MODE_DEFAULT }
        val ctrl33 = StandbyHdrWindowController(sdkInt = Build.VERSION_CODES.TIRAMISU, displayProbe = probe33, windowOps = ops33)
        assertEquals(1f, ctrl33.update(hwRoot, shouldRequestHdr = true), 0.0001f)
        assertFalse(ctrl33.isWindowHdrRequested)
        assertFalse(ctrl33.isWindowHdrApplied)
        assertFalse(ctrl33.hasMeasuredHdrHeadroom)
        assertFalse(ctrl33.isHdrWindowActive)
        assertEquals(0, ops33.applyCalls.size)
        assertEquals(0, probe33.highestRatioReadCount)

        // API 34/35：绝不读取 getHighestHdrSdrRatio；初始 currentRatio=1 仍发出 HDR 请求，
        // 但未实测到 headroom 前不激活叠加（返回 1f，保留原 SDR 观感）。
        for (sdk in listOf(34, 35)) {
            val probe = FakeDisplayProbe({ fakeDisplay }, isHdr = true, ratioAvailable = true, currentRatio = 1f, highestRatio = 8f)
            val ops = FakeWindowOps().apply { hostColorMode[hwRoot] = ActivityInfo.COLOR_MODE_DEFAULT }
            val ctrl = StandbyHdrWindowController(sdkInt = sdk, displayProbe = probe, windowOps = ops)

            assertEquals(1f, ctrl.update(hwRoot, shouldRequestHdr = true), 0.0001f)
            assertEquals(0, probe.highestRatioReadCount)
            assertTrue(ctrl.isWindowHdrRequested)
            assertTrue(ctrl.isWindowHdrApplied)
            assertFalse(ctrl.hasMeasuredHdrHeadroom)
            assertFalse(ctrl.isHdrWindowActive)
            assertEquals(listOf(hwRoot to ActivityInfo.COLOR_MODE_HDR), ops.applyCalls)

            // 系统提升 hdrSdrRatio 到 1.8f 后，不重复调用 updateViewLayout，直接按实测比值激活。
            probe.currentRatio = 1.8f
            assertEquals(1.8f, ctrl.update(hwRoot, shouldRequestHdr = true), 0.0001f)
            assertEquals(1, ops.applyCalls.size)
            assertTrue(ctrl.hasMeasuredHdrHeadroom)
            assertTrue(ctrl.isHdrWindowActive)

            // 超过上限钳制到 2.5f。
            probe.currentRatio = 4.0f
            assertEquals(2.5f, ctrl.update(hwRoot, shouldRequestHdr = true), 0.0001f)
            assertEquals(0, probe.highestRatioReadCount)

            // 退出恢复原模式。
            ctrl.release()
            assertEquals(ActivityInfo.COLOR_MODE_DEFAULT, ops.hostColorMode[hwRoot])
            assertFalse(ctrl.isWindowHdrRequested)
            assertFalse(ctrl.isWindowHdrApplied)
            assertFalse(ctrl.hasMeasuredHdrHeadroom)
            assertFalse(ctrl.isHdrWindowActive)
        }

        // API 36+：允许读取 highestHdrSdrRatio；未实测 headroom 时仍返回 1f，实测 >1.01 后按 highestRatio 钳制。
        val probe36 = FakeDisplayProbe({ fakeDisplay }, isHdr = true, ratioAvailable = true, currentRatio = 1f, highestRatio = 8f)
        val ops36 = FakeWindowOps().apply { hostColorMode[hwRoot] = ActivityInfo.COLOR_MODE_DEFAULT }
        val ctrl36 = StandbyHdrWindowController(sdkInt = 36, displayProbe = probe36, windowOps = ops36)
        assertEquals(1f, ctrl36.update(hwRoot, shouldRequestHdr = true), 0.0001f)
        assertTrue(probe36.highestRatioReadCount >= 1)
        assertTrue(ctrl36.isWindowHdrApplied)
        assertFalse(ctrl36.hasMeasuredHdrHeadroom)

        probe36.currentRatio = 1.6f
        assertEquals(2.5f, ctrl36.update(hwRoot, shouldRequestHdr = true), 0.0001f)
        assertEquals(1, ops36.applyCalls.size)
        assertTrue(ctrl36.hasMeasuredHdrHeadroom)
        assertTrue(ctrl36.isHdrWindowActive)

        // 若 ratioAvailable=false（无法实测 headroom），即使 highestRatio=8 也不盲目叠印白色 SDR 字形。
        probe36.ratioAvailable = false
        assertEquals(1f, ctrl36.update(hwRoot, shouldRequestHdr = true), 0.0001f)
        assertFalse(ctrl36.hasMeasuredHdrHeadroom)
        assertFalse(ctrl36.isHdrWindowActive)
    }

    @Test
    fun `controller handles apply exception rollback no retry storm root change and external overrides`() {
        val (baseA, baseB, fakeDisplay) = makeRootPair()
        val rootA = object : FrameLayout(baseA.context) {
            override fun isHardwareAccelerated(): Boolean = true
        }
        val rootB = object : FrameLayout(baseB.context) {
            override fun isHardwareAccelerated(): Boolean = true
        }

        // 1) updateViewLayout 抛异常：原 hostColorMode 绝不被污染，且同一根视图不发生逐帧重试风暴。
        val probe = FakeDisplayProbe({ fakeDisplay }, isHdr = true, ratioAvailable = true, currentRatio = 2f, highestRatio = 8f)
        val ops = FakeWindowOps().apply {
            hostColorMode[rootA] = ActivityInfo.COLOR_MODE_DEFAULT
            throwOnApply = RuntimeException("mock updateViewLayout failure")
        }
        val ctrl = StandbyHdrWindowController(sdkInt = 36, displayProbe = probe, windowOps = ops)
        assertEquals(1f, ctrl.update(rootA, shouldRequestHdr = true), 0.0001f)
        assertEquals(ActivityInfo.COLOR_MODE_DEFAULT, ops.hostColorMode[rootA])
        assertFalse(ctrl.isWindowHdrRequested)
        assertFalse(ctrl.isWindowHdrApplied)
        assertFalse(ctrl.isHdrWindowActive)
        assertEquals(1, ops.applyCalls.size)

        // 连续再次调用不得重试风暴，也不得把旧值误判为已有 HDR。
        assertEquals(1f, ctrl.update(rootA, shouldRequestHdr = true), 0.0001f)
        assertEquals(1, ops.applyCalls.size)

        // 关闭后重新开启允许再次尝试，成功后正常生效。
        assertEquals(1f, ctrl.update(rootA, shouldRequestHdr = false), 0.0001f)
        ops.throwOnApply = null
        assertEquals(2.5f, ctrl.update(rootA, shouldRequestHdr = true), 0.0001f)
        assertTrue(ctrl.isWindowHdrRequested)
        assertTrue(ctrl.isWindowHdrApplied)
        assertEquals(ActivityInfo.COLOR_MODE_HDR, ops.hostColorMode[rootA])

        // 2) 切换根视图时（即使新 rootB 已有 HDR），必须先释放旧 rootA 所有权，且不抢占 rootB。
        ops.hostColorMode[rootB] = ActivityInfo.COLOR_MODE_HDR
        val callsBeforeSwitch = ops.applyCalls.size
        assertEquals(2.5f, ctrl.update(rootB, shouldRequestHdr = true), 0.0001f)
        assertEquals(callsBeforeSwitch + 1, ops.applyCalls.size)
        assertEquals(rootA to ActivityInfo.COLOR_MODE_DEFAULT, ops.applyCalls.last())
        assertEquals(ActivityInfo.COLOR_MODE_DEFAULT, ops.hostColorMode[rootA])
        assertFalse(ctrl.isWindowHdrRequested)
        assertTrue(ctrl.isWindowHdrApplied)
        // 释放时绝不覆盖外部已有的 rootB HDR。
        ctrl.release()
        assertEquals(ActivityInfo.COLOR_MODE_HDR, ops.hostColorMode[rootB])

        // 3) 所有权期间外部改写 colorMode，释放时不得覆盖外部值。
        assertEquals(2.5f, ctrl.update(rootA, shouldRequestHdr = true), 0.0001f)
        ops.hostColorMode[rootA] = ActivityInfo.COLOR_MODE_WIDE_COLOR_GAMUT
        assertEquals(1f, ctrl.update(rootA, shouldRequestHdr = true), 0.0001f)
        assertFalse(ctrl.isWindowHdrApplied)
        assertFalse(ctrl.isHdrWindowActive)
        val callsBeforeRelease = ops.applyCalls.size
        ctrl.release()
        assertEquals(callsBeforeRelease, ops.applyCalls.size)
        assertEquals(ActivityInfo.COLOR_MODE_WIDE_COLOR_GAMUT, ops.hostColorMode[rootA])

        // 4) resolveTargetHdrRatioValue 边界。
        assertEquals(2.5f, StandbyHdrWindowController.resolveTargetHdrRatioValue(8f), 0.0001f)
        assertEquals(1.8f, StandbyHdrWindowController.resolveTargetHdrRatioValue(1.8f), 0.0001f)
        assertEquals(1f, StandbyHdrWindowController.resolveTargetHdrRatioValue(1f), 0.0001f)
        assertEquals(1f, StandbyHdrWindowController.resolveTargetHdrRatioValue(Float.NaN), 0.0001f)
    }

    @Test
    fun `gainmap applies positive hdr ratio only to glyph body caches failed attempt and clears on switch off`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val host = FrameLayout(activity)
        activity.setContentView(host)
        val view = AodWordSyncTextView(activity).apply {
            includeFontPadding = false
            setTextColor(Color.WHITE)
            textSize = 24f
            standbyWordMotion = true
            standbyBackgroundRow = false
            standbyWordHighlightHdr = true
            standbyWordHighlightHdrRatio = 2.5f
        }
        host.addView(view, FrameLayout.LayoutParams(900, 180))
        shadowOf(Looper.getMainLooper()).idle()

        val text = "Hi love"
        val words = listOf(
            LyricWord(begin = 0L, end = 400L, text = "Hi "),
            LyricWord(begin = 400L, end = 2_400L, text = "love"),
        )
        view.text = text
        LyriconDataBridge.currentPosition = 1_600L
        view.bindWordSync("standby_main", text, words, playing = false, wordMotionEligible = true) {}
        view.measure(
            View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(180, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 900, 180)
        val bmp = Bitmap.createBitmap(900, 180, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bmp))

        val glyphBmp = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.TRANSPARENT)
            for (y in 12..28) {
                for (x in 12..28) {
                    setPixel(x, y, Color.WHITE)
                }
            }
        }
        val buildMethod = AodWordSyncTextView::class.java.getDeclaredMethod(
            "buildHdrGlyphBitmap",
            Bitmap::class.java,
            Float::class.javaPrimitiveType,
        ).apply { isAccessible = true }
        val hdrBmp = buildMethod.invoke(view, glyphBmp, 2.5f) as Bitmap
        assertNotNull(hdrBmp)
        val gainmap: Gainmap? = hdrBmp.gainmap
        assertNotNull(gainmap)
        assertEquals(1f, gainmap!!.ratioMin[0], 0.0001f)
        assertEquals(2.5f, gainmap.ratioMax[0], 0.0001f)
        val gmContents = gainmap.gainmapContents
        assertEquals(0, Color.red(gmContents.getPixel(0, 0)))
        assertEquals(255, Color.red(gmContents.getPixel(20, 20)))

        // 验证 Gainmap 构造失败时（hdrGlyphBitmap=null 但 hdrAttemptedRatio=2.5f）缓存直接命中，不逐帧重建。
        val getOrRasterize = AodWordSyncTextView::class.java.getDeclaredMethod(
            "getOrRasterizeGlyph",
            CharSequence::class.java,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Float::class.javaPrimitiveType,
            Float::class.javaPrimitiveType,
            Float::class.javaPrimitiveType,
        ).apply { isAccessible = true }
        val cacheField = AodWordSyncTextView::class.java.getDeclaredField("glyphCache").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val cache = cacheField.get(view) as MutableMap<Any, Any>
        val first = getOrRasterize.invoke(view, "love", 0, 1, 0f, 0f, 1f)!!
        val firstKey = cache.entries.first { it.value === first }.key
        val cachedClass = first.javaClass
        val ctor = cachedClass.getDeclaredConstructor(
            Bitmap::class.java,
            Float::class.javaPrimitiveType,
            Float::class.javaPrimitiveType,
            Float::class.javaPrimitiveType,
            Float::class.javaPrimitiveType,
            Bitmap::class.java,
            Float::class.javaPrimitiveType,
            Float::class.javaPrimitiveType,
            Float::class.javaPrimitiveType,
            Float::class.javaPrimitiveType,
            Bitmap::class.java,
            Float::class.javaPrimitiveType,
            Float::class.javaPrimitiveType,
        ).apply { isAccessible = true }
        val failedHdrEntry = ctor.newInstance(
            glyphBmp, 0f, 0f, 10f, 10f, null, 0f, 0f, 0f, 0f, null, 1f, 2.5f,
        )
        cache[firstKey] = failedHdrEntry
        val hitAfterFailure = getOrRasterize.invoke(view, "love", 0, 1, 0f, 0f, 2.5f)
        assertSame(failedHdrEntry, hitAfterFailure)

        // 若此前仅构建了 SDR（hdrAttemptedRatio=1f），升级到 2.5f 必须复用原 glyphBitmap 而不是重栅格化。
        val sdrOnlyEntry = ctor.newInstance(
            glyphBmp, 0f, 0f, 10f, 10f, null, 0f, 0f, 0f, 0f, null, 1f, 1f,
        )
        cache[firstKey] = sdrOnlyEntry
        val upgraded = getOrRasterize.invoke(view, "love", 0, 1, 0f, 0f, 2.5f)!!
        val glyphBmpField = cachedClass.getDeclaredField("glyphBitmap").apply { isAccessible = true }
        assertSame(glyphBmp, glyphBmpField.get(upgraded))

        // 切换关闭必须清空缓存，不留 HDR 位图。
        view.standbyWordHighlightHdr = false
        assertEquals(0, cache.size)

        // SDR 回退路径不构建 Gainmap。
        assertNull(buildMethod.invoke(view, glyphBmp, 1f))
        LyriconDataBridge.currentLyricLine = null
        LyriconDataBridge.currentPosition = 0L
    }

    @Test
    fun `mask alpha fraction matches ltr and rtl feather smoothly`() {
        val ltr = AodWordMotion.LineMaskState(headNorm = 0.6f, featherNorm = 0.2f, isRtl = false, fullyUnsung = false, fullySung = false)
        assertEquals(1f, AodWordMotion.maskAlphaFraction(ltr, 200f, 0f, 1000f), 0.0001f)
        assertEquals(0.5f, AodWordMotion.maskAlphaFraction(ltr, 500f, 0f, 1000f), 0.0001f)
        assertEquals(0f, AodWordMotion.maskAlphaFraction(ltr, 800f, 0f, 1000f), 0.0001f)

        val rtl = AodWordMotion.LineMaskState(headNorm = 0.4f, featherNorm = 0.2f, isRtl = true, fullyUnsung = false, fullySung = false)
        assertEquals(0f, AodWordMotion.maskAlphaFraction(rtl, 200f, 0f, 1000f), 0.0001f)
        assertEquals(0.5f, AodWordMotion.maskAlphaFraction(rtl, 500f, 0f, 1000f), 0.0001f)
        assertEquals(1f, AodWordMotion.maskAlphaFraction(rtl, 800f, 0f, 1000f), 0.0001f)
    }

    private data class RecordedHdrDraw(
        val left: Float,
        val right: Float,
        val top: Float,
        val bottom: Float,
        val alpha: Int,
        val clipped: Boolean,
        val dstWidth: Float,
        val dstHeight: Float,
    )

    private class RecordingHwCanvas(backing: Bitmap) : Canvas(backing) {
        val hdrDraws = ArrayList<RecordedHdrDraw>()
        private var currentClip: android.graphics.RectF? = null
        private val clipStack = ArrayDeque<android.graphics.RectF?>()
        private val txStack = ArrayDeque<Float>()
        private var tx = 0f

        override fun isHardwareAccelerated(): Boolean = true

        override fun save(): Int {
            clipStack.addLast(currentClip?.let { android.graphics.RectF(it) })
            txStack.addLast(tx)
            return super.save()
        }

        override fun saveLayer(
            left: Float,
            top: Float,
            right: Float,
            bottom: Float,
            paint: android.graphics.Paint?,
        ): Int {
            clipStack.addLast(currentClip?.let { android.graphics.RectF(it) })
            txStack.addLast(tx)
            return super.saveLayer(left, top, right, bottom, paint)
        }

        override fun restore() {
            if (clipStack.isNotEmpty()) currentClip = clipStack.removeLast()
            if (txStack.isNotEmpty()) tx = txStack.removeLast()
            super.restore()
        }

        override fun restoreToCount(saveCount: Int) {
            super.restoreToCount(saveCount)
            currentClip = null
            clipStack.clear()
            txStack.clear()
        }

        override fun translate(dx: Float, dy: Float) {
            tx += dx
            super.translate(dx, dy)
        }

        override fun clipRect(left: Float, top: Float, right: Float, bottom: Float): Boolean {
            currentClip = android.graphics.RectF(left + tx, top, right + tx, bottom)
            return super.clipRect(left, top, right, bottom)
        }

        override fun drawBitmap(
            bitmap: Bitmap,
            src: android.graphics.Rect?,
            dst: android.graphics.RectF,
            paint: android.graphics.Paint?,
        ) {
            if (bitmap.gainmap != null) {
                val clip = currentClip
                val effLeft = if (clip != null) clip.left else dst.left + tx
                val effRight = if (clip != null) clip.right else dst.right + tx
                hdrDraws += RecordedHdrDraw(
                    left = effLeft,
                    right = effRight,
                    top = dst.top,
                    bottom = dst.bottom,
                    alpha = paint?.alpha ?: 255,
                    clipped = clip != null,
                    dstWidth = dst.width(),
                    dstHeight = dst.height(),
                )
            }
            super.drawBitmap(bitmap, src, dst, paint)
        }
    }

    @Test
    fun `hdr gainmap sweeps continuously across wide english letters and chinese chars without per-char restart`() {
        val outDir = File("build/reports/standby-hdr-sweep").apply { mkdirs() }
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val host = FrameLayout(activity)
        activity.setContentView(host)
        val view = AodWordSyncTextView(activity).apply {
            includeFontPadding = false
            setTextColor(Color.WHITE)
            textSize = 28f
            standbyWordMotion = true
            standbyBackgroundRow = false
            standbyWordHighlightHdr = true
            standbyWordHighlightHdrRatio = 2.5f
        }
        host.addView(view, FrameLayout.LayoutParams(900, 160))
        shadowOf(Looper.getMainLooper()).idle()

        fun drawHdrFrame(text: String, words: List<LyricWord>, posMs: Long, backing: Boolean = false, hdr: Boolean = true): Pair<Bitmap, List<RecordedHdrDraw>> {
            view.text = text
            view.standbyBackgroundRow = backing
            view.standbyWordHighlightHdr = hdr
            view.standbyWordHighlightHdrRatio = if (hdr) 2.5f else 1f
            LyriconDataBridge.currentPosition = posMs
            view.bindWordSync("main", text, words, playing = false, wordMotionEligible = true) {}
            view.measure(
                View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(160, View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, 900, 160)
            val bmp = Bitmap.createBitmap(900, 160, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }
            val rec = RecordingHwCanvas(bmp)
            view.draw(rec)
            return bmp to rec.hdrDraws
        }

        // 1) 英文宽字母连续多字母 "WWlove"（0..3000ms，每字母 500ms）。
        val enText = "WWlove"
        val enWords = listOf(LyricWord(begin = 0L, end = 3_000L, text = enText))
        val (_, enStart) = drawHdrFrame(enText, enWords, posMs = 0L)
        assertEquals("Unsung word must emit 0 HDR draws", 0, enStart.size)

        val (_, enMidW) = drawHdrFrame(enText, enWords, posMs = 350L)
        assertTrue("Expected feather slices splitting wide 'W', got ${enMidW.size}", enMidW.size in 2..16)
        assertTrue("Left side of 'W' must be brighter than right side: $enMidW", enMidW.first().alpha > enMidW.last().alpha)
        // 验证不重叠接缝（相邻切片右边界 == 左边界，零缝隙零叠加）。
        val sortedMidW = enMidW.sortedBy { it.left }
        for (i in 1 until sortedMidW.size) {
            assertEquals(sortedMidW[i - 1].right, sortedMidW[i].left, 0.05f)
            assertTrue("Expected monotonic non-increasing alpha LTR inside 'W'", sortedMidW[i].alpha <= sortedMidW[i - 1].alpha)
        }

        val (_, enMidWord) = drawHdrFrame(enText, enWords, posMs = 1_650L)
        assertTrue("Mid-word total HDR draws must stay bounded (<= 24), got ${enMidWord.size}", enMidWord.size in 2..24)
        assertEquals("Leftmost sung letter should hit full 255 without pulse dip", 255, enMidWord.minByOrNull { it.left }!!.alpha)

        // 2) 中文单字与多字 "爱歌"（0..3000ms，每字 1500ms）：不缩放、字内左右分亮度、不重启。
        val cnText = "爱歌"
        val cnWords = listOf(LyricWord(begin = 0L, end = 3_000L, text = cnText))
        val (_, cnStart) = drawHdrFrame(cnText, cnWords, posMs = 0L)
        assertEquals(0, cnStart.size)

        val (_, cnMidFirst) = drawHdrFrame(cnText, cnWords, posMs = 800L)
        assertTrue("Expected Han char '爱' to split brightness internally, got $cnMidFirst", cnMidFirst.size in 2..16)
        val sortedCn = cnMidFirst.sortedBy { it.left }
        assertTrue(sortedCn.first().alpha > sortedCn.last().alpha)

        val (_, cnMidSecond) = drawHdrFrame(cnText, cnWords, posMs = 2_250L)
        assertTrue(cnMidSecond.isNotEmpty())
        assertEquals("First Han char must stay full 255 while second sweeps", 255, cnMidSecond.minByOrNull { it.left }!!.alpha)
        assertEquals("Chinese HDR glyph height must not scale", sortedCn.first().dstHeight, cnMidSecond.first().dstHeight, 0.05f)

        // 词末保持满光（包络不提前衰减，左侧满亮；右侧按 AodWordFill 自身 300ms 柔边收尾），退光期从左向右扫退。
        val (_, cnEnd) = drawHdrFrame(cnText, cnWords, posMs = 3_000L)
        assertTrue("Expected full HDR glow at word end", cnEnd.isNotEmpty())
        val sortedCnEnd = cnEnd.sortedBy { it.left }
        assertTrue("Leftmost sung Han must stay full HDR (>=250) at word end: $sortedCnEnd", sortedCnEnd.first().alpha >= 250)

        val (_, cnTrailMid) = drawHdrFrame(cnText, cnWords, posMs = 3_300L)
        assertTrue("Expected continuous spatial trail fade slices during exit, got $cnTrailMid", cnTrailMid.size in 2..32)
        val sortedTrail = cnTrailMid.sortedBy { it.left }
        assertTrue("Left side must fade before right side during trailing exit: $sortedTrail",
            sortedTrail.first().alpha < sortedTrail.last().alpha)
        for (i in 1 until sortedTrail.size) {
            assertEquals(sortedTrail[i - 1].right, sortedTrail[i].left, 0.05f)
            assertTrue("Expected monotonic non-decreasing alpha L->R during exit",
                sortedTrail[i].alpha >= sortedTrail[i - 1].alpha)
        }

        // 单汉字 '爱' 内部空间退光连续性验证。
        val singleHan = "爱"
        val singleHanWords = listOf(LyricWord(begin = 0L, end = 1_500L, text = singleHan))
        val (_, singleMidTrail) = drawHdrFrame(singleHan, singleHanWords, posMs = 1_800L)
        assertTrue("Single Han char must sweep L->R internally on exit: $singleMidTrail", singleMidTrail.size in 2..16)
        val sortedSingle = singleMidTrail.sortedBy { it.left }
        assertTrue("Single Han left must drop before right: $sortedSingle",
            sortedSingle.first().alpha < sortedSingle.last().alpha)

        // 结束后（600ms）平滑消退归零。
        val (_, cnAfterFade) = drawHdrFrame(cnText, cnWords, posMs = 3_620L)
        assertEquals(0, cnAfterFade.size)

        // 英文长词词末保持满光（不被原缩放脉冲提前归零），退光期从左向右扫退。
        val (_, enEnd) = drawHdrFrame(enText, enWords, posMs = 3_000L)
        val sortedEnEnd = enEnd.sortedBy { it.left }
        assertTrue("English leftmost sung glyph must hold full HDR (>=250) at word end: $sortedEnEnd",
            sortedEnEnd.isNotEmpty() && sortedEnEnd.first().alpha >= 250)
        val (_, enTrailMid) = drawHdrFrame(enText, enWords, posMs = 3_300L)
        val sortedEnTrail = enTrailMid.sortedBy { it.left }
        assertTrue("English word must trail fade L->R: $sortedEnTrail",
            sortedEnTrail.size >= 2 && sortedEnTrail.first().alpha < sortedEnTrail.last().alpha)
        val (_, enAfterFade) = drawHdrFrame(enText, enWords, posMs = 3_620L)
        assertEquals(0, enAfterFade.size)

        // 伴唱 / 关闭 HDR / 短词：0 次 HDR 绘制。
        val (_, bgDraws) = drawHdrFrame(enText, enWords, posMs = 1_650L, backing = true)
        assertEquals(0, bgDraws.size)
        val (_, offDraws) = drawHdrFrame(enText, enWords, posMs = 1_650L, hdr = false)
        assertEquals(0, offDraws.size)
        val (_, shortDraws) = drawHdrFrame("hi", listOf(LyricWord(begin = 0L, end = 400L, text = "hi")), posMs = 200L)
        assertEquals(0, shortDraws.size)

        // 生成模拟 HDR 空间增益分布连续帧可视化图（同时包含进入帧 + 词末/退光 +150/+300/+450/+620ms，标注为模拟，非真机 HDR）。
        val entryTimes = listOf(200L, 600L, 1_100L, 1_650L, 2_250L, 2_900L)
        val exitTimes = listOf(3_000L, 3_150L, 3_300L, 3_450L, 3_620L)
        val allTimes = entryTimes + exitTimes
        val singleHanTimes = listOf(200L, 500L, 800L, 1_100L, 1_350L, 1_450L, 1_500L, 1_650L, 1_800L, 1_950L, 2_120L)
        val colW = 540
        val singleColW = 360
        val rowH = 136
        val sheet = Bitmap.createBitmap(colW * 2 + singleColW, rowH * (allTimes.size + 1), Bitmap.Config.ARGB_8888)
        val sc = Canvas(sheet)
        sc.drawColor(Color.rgb(18, 18, 22))
        val lp = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.LTGRAY
            textSize = 18f
        }
        val sepPaint = android.graphics.Paint().apply { color = Color.rgb(42, 42, 50) }
        sc.drawText("SIMULATED HDR GAINMAP ALPHA (NOT REAL HDR): ENTRY + EXIT (+150/+300/+450/+620ms) | WWlove (EN) | 爱歌 (HAN PAIR) | 爱 (SINGLE HAN)", 12f, 44f, lp)
        val report = StringBuilder()
        allTimes.forEachIndexed { idx, t ->
            val (enBmp, enDraws) = drawHdrFrame(enText, enWords, posMs = t)
            val (cnBmp, cnDraws) = drawHdrFrame(cnText, cnWords, posMs = t)
            val st = singleHanTimes[idx]
            val (sBmp, sDraws) = drawHdrFrame(singleHan, singleHanWords, posMs = st)
            val y = (idx + 1) * rowH.toFloat()
            sc.drawLine(0f, y, sheet.width.toFloat(), y, sepPaint)
            sc.save()
            sc.clipRect(0f, y, sheet.width.toFloat(), y + 92f)
            sc.drawBitmap(enBmp, 0f, y - 4f, null)
            sc.drawBitmap(cnBmp, colW.toFloat(), y - 4f, null)
            sc.drawBitmap(sBmp, (colW * 2).toFloat(), y - 4f, null)
            sc.restore()
            val barPaint = android.graphics.Paint()
            enDraws.forEach { d ->
                barPaint.color = Color.argb(d.alpha, 255, 210, 60)
                sc.drawRect(d.left, y + 94f, d.right, y + 106f, barPaint)
            }
            cnDraws.forEach { d ->
                barPaint.color = Color.argb(d.alpha, 255, 210, 60)
                sc.drawRect(colW + d.left, y + 94f, colW + d.right, y + 106f, barPaint)
            }
            sDraws.forEach { d ->
                barPaint.color = Color.argb(d.alpha, 255, 210, 60)
                sc.drawRect(colW * 2 + d.left, y + 94f, colW * 2 + d.right, y + 106f, barPaint)
            }
            val phaseTag = if (t >= 3_000L) "EXIT+${t - 3_000L}ms" else "ENTRY"
            val sPhaseTag = if (st >= 1_500L) "EXIT+${st - 1_500L}ms" else "ENTRY"
            sc.drawText("t=${t}ms ($phaseTag) enDraws=${enDraws.size} cnDraws=${cnDraws.size}", 12f, y + 128f, lp)
            sc.drawText("t=${st}ms ($sPhaseTag) sDraws=${sDraws.size}", colW * 2 + 12f, y + 128f, lp)
            report.appendLine("t=${t}ms ($phaseTag): enDraws=${enDraws.size} enAlphas=${enDraws.sortedBy { it.left }.map { it.alpha }} | cnDraws=${cnDraws.size} cnAlphas=${cnDraws.sortedBy { it.left }.map { it.alpha }} | single(${st}ms $sPhaseTag) sDraws=${sDraws.size} sAlphas=${sDraws.sortedBy { it.left }.map { it.alpha }}")
        }
        FileOutputStream(File(outDir, "hdr_sweep_frames.png")).use { sheet.compress(Bitmap.CompressFormat.PNG, 100, it) }
        File(outDir, "hdr_sweep_report.txt").writeText(report.toString())
        println("=== HDR SWEEP REPORT ===\n$report")
        LyriconDataBridge.currentLyricLine = null
        LyriconDataBridge.currentPosition = 0L
    }

    @Test
    fun `hdr last word trail finishes before leaveMs and handles same-words leave change`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val host = FrameLayout(activity)
        activity.setContentView(host)
        val view = AodWordSyncTextView(activity).apply {
            includeFontPadding = false
            setTextColor(Color.WHITE)
            textSize = 28f
            standbyWordMotion = true
            standbyBackgroundRow = false
            standbyWordHighlightHdr = true
            standbyWordHighlightHdrRatio = 2.5f
        }
        host.addView(view, FrameLayout.LayoutParams(900, 160))
        shadowOf(Looper.getMainLooper()).idle()

        val text = "WWlove"
        val words = listOf(LyricWord(begin = 0L, end = 1_800L, text = text))
        val leaveField = AodWordSyncTextView::class.java.getDeclaredField("syncLeaveMs").apply { isAccessible = true }

        fun drawHdrAt(posMs: Long, leaveMs: Long?): List<RecordedHdrDraw> {
            view.text = text
            LyriconDataBridge.currentPosition = posMs
            view.bindWordSync("main", text, words, playing = true, wordMotionEligible = true) {}
            leaveField.set(view, leaveMs)
            view.measure(
                View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(160, View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, 900, 160)
            val bmp = Bitmap.createBitmap(900, 160, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }
            val rec = RecordingHwCanvas(bmp)
            view.draw(rec)
            return rec.hdrDraws
        }

        // 同 words 首次 leave=2500ms（足够完整退光），t=1900ms 仍应有较强 HDR 退光。
        val generousMid = drawHdrAt(1_900L, leaveMs = 2_500L)
        assertTrue("Generous leave at t=1900 should still glow, got $generousMid", generousMid.isNotEmpty())

        // 同 words 仅将 leave 改为 1900ms（紧接切句），缓存必须刷新并在 leave-16ms 前完成退光。
        val tightBeforeLeave = drawHdrAt(1_884L, leaveMs = 1_900L)
        assertTrue("Tight leave must finish HDR trail before leaveMs, got $tightBeforeLeave",
            tightBeforeLeave.isEmpty() || tightBeforeLeave.maxOf { it.alpha } <= 4)

        // 紧接切句中途（t=1600ms）应呈左暗右亮连续退光。
        val tightMid = drawHdrAt(1_600L, leaveMs = 1_900L).sortedBy { it.left }
        assertTrue("Tight leave mid-trail must sweep L->R, got $tightMid",
            tightMid.size >= 2 && tightMid.first().alpha < tightMid.last().alpha)
    }

    @Test
    fun `hdr is strictly restricted to bright lockscreen standby and releases immediately on aod or exit`() {
        // 1) 穷举状态矩阵：任何非亮屏锁屏 Standby 或未知状态一律返回 false。
        assertTrue(
            isStandbyHdrDisplayStateAllowed(
                manualLockScreenStandby = true,
                interactive = true,
                fullAod = false,
                aodActive = false,
                chargingWakeStandby = false,
                keyguardLocked = true,
                keyguardGoingAway = false,
                displayState = Display.STATE_ON,
            )
        )
        // 桌面 / 未锁屏 / 正在解锁
        assertFalse(isStandbyHdrDisplayStateAllowed(false, true, false, false, false, true, false, Display.STATE_ON))
        assertFalse(isStandbyHdrDisplayStateAllowed(true, true, false, false, false, false, false, Display.STATE_ON))
        assertFalse(isStandbyHdrDisplayStateAllowed(true, true, false, false, false, true, true, Display.STATE_ON))
        // 息屏 / doze / fullAod / 非 STATE_ON
        assertFalse(isStandbyHdrDisplayStateAllowed(true, false, false, false, false, true, false, Display.STATE_ON))
        assertFalse(isStandbyHdrDisplayStateAllowed(true, true, true, false, false, true, false, Display.STATE_ON))
        assertFalse(isStandbyHdrDisplayStateAllowed(true, true, false, true, false, true, false, Display.STATE_ON))
        assertFalse(isStandbyHdrDisplayStateAllowed(true, true, false, false, false, true, false, Display.STATE_OFF))
        assertFalse(isStandbyHdrDisplayStateAllowed(true, true, false, false, false, true, false, Display.STATE_DOZE))
        assertFalse(isStandbyHdrDisplayStateAllowed(true, true, false, false, false, true, false, Display.STATE_DOZE_SUSPEND))
        assertFalse(isStandbyHdrDisplayStateAllowed(true, true, false, false, false, true, false, Display.STATE_UNKNOWN))
        // 充电唤醒非锁屏
        assertFalse(isStandbyHdrDisplayStateAllowed(true, true, false, false, true, true, false, Display.STATE_ON))
        // 未知状态默认关
        assertFalse(isStandbyHdrDisplayStateAllowed(true, true, false, false, false, null, false, Display.STATE_ON))
        assertFalse(isStandbyHdrDisplayStateAllowed(true, true, false, false, false, true, false, null))

        // 2) 实际 StandbyHdrWindowController 切换链路：息屏 0 次申请；亮屏锁屏→息屏立即释放；外部 HDR 不抢占；回锁屏恢复。
        val (baseRoot, _, fakeDisplay) = makeRootPair()
        val hwRoot = object : FrameLayout(baseRoot.context) {
            override fun isHardwareAccelerated(): Boolean = true
        }
        val probe = FakeDisplayProbe({ fakeDisplay }, isHdr = true, ratioAvailable = true, currentRatio = 2.0f, highestRatio = 8f)
        val ops = FakeWindowOps().apply { hostColorMode[hwRoot] = ActivityInfo.COLOR_MODE_DEFAULT }
        val ctrl = StandbyHdrWindowController(sdkInt = 36, displayProbe = probe, windowOps = ops)

        // 息屏 AOD：即使开关开且系统 headroom=2.0，申请次数必须严格为 0。
        val aodAllowed = isStandbyHdrDisplayStateAllowed(false, false, true, true, false, true, false, Display.STATE_DOZE)
        assertEquals(1f, ctrl.update(hwRoot, shouldRequestHdr = aodAllowed), 0.0001f)
        assertEquals(0, ops.applyCalls.size)

        // 亮屏锁屏 Standby：申请 HDR 成功。
        val brightAllowed = isStandbyHdrDisplayStateAllowed(true, true, false, false, false, true, false, Display.STATE_ON)
        assertEquals(2.5f, ctrl.update(hwRoot, shouldRequestHdr = brightAllowed), 0.0001f)
        assertEquals(ActivityInfo.COLOR_MODE_HDR, ops.hostColorMode[hwRoot])
        assertEquals(1, ops.applyCalls.size)
        assertTrue(ctrl.isWindowHdrRequested)

        // 切入息屏 / goingAway：立即释放并恢复原模式，且不重申请。
        val goingAwayAllowed = isStandbyHdrDisplayStateAllowed(true, true, false, false, false, true, true, Display.STATE_ON)
        assertEquals(1f, ctrl.update(hwRoot, shouldRequestHdr = goingAwayAllowed), 0.0001f)
        assertEquals(ActivityInfo.COLOR_MODE_DEFAULT, ops.hostColorMode[hwRoot])
        assertFalse(ctrl.isWindowHdrRequested)
        assertFalse(ctrl.isHdrWindowActive)
        val callsAfterRelease = ops.applyCalls.size
        assertEquals(1f, ctrl.update(hwRoot, shouldRequestHdr = aodAllowed), 0.0001f)
        assertEquals(callsAfterRelease, ops.applyCalls.size)

        // 回到亮屏锁屏 Standby：允许重新申请恢复。
        assertEquals(2.5f, ctrl.update(hwRoot, shouldRequestHdr = brightAllowed), 0.0001f)
        assertEquals(ActivityInfo.COLOR_MODE_HDR, ops.hostColorMode[hwRoot])
        assertTrue(ctrl.isWindowHdrRequested)

        // 外部已有 HDR：本方释放不得覆盖外部所有权。
        val extOps = FakeWindowOps().apply { hostColorMode[hwRoot] = ActivityInfo.COLOR_MODE_HDR }
        val extCtrl = StandbyHdrWindowController(sdkInt = 36, displayProbe = probe, windowOps = extOps)
        assertEquals(2.5f, extCtrl.update(hwRoot, shouldRequestHdr = brightAllowed), 0.0001f)
        assertFalse(extCtrl.isWindowHdrRequested)
        extCtrl.release()
        assertEquals(ActivityInfo.COLOR_MODE_HDR, extOps.hostColorMode[hwRoot])
        assertEquals(0, extOps.applyCalls.size)
    }

    @Test
    fun `real standby overlay releases hdr immediately on screen-off handoff without apply or rebind`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val host = FrameLayout(activity)
        activity.setContentView(host, FrameLayout.LayoutParams(1080, 2400))
        val overlay = NotificationMediaAodLyricHooker.createStandbyOverlay(host, activity)
        val fakeDisplay = activity.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        shadowOf(fakeDisplay).setState(Display.STATE_ON)
        host.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
        )
        host.layout(0, 0, 1080, 2400)
        shadowOf(Looper.getMainLooper()).idle()
        val windowRoot = overlay.root.rootView
        val probe = FakeDisplayProbe({ fakeDisplay }, isHdr = true, ratioAvailable = true, currentRatio = 2.0f, highestRatio = 8f)
        val ops = FakeWindowOps().apply { hostColorMode[windowRoot] = ActivityInfo.COLOR_MODE_DEFAULT }
        overlay.hdrWindowController = StandbyHdrWindowController(sdkInt = 36, displayProbe = probe, windowOps = ops)

        val text = "Hi love"
        val words = listOf(
            com.juren233.hyperlyricsenhanced.lyric.model.LyricWord(begin = 0L, end = 400L, text = "Hi "),
            com.juren233.hyperlyricsenhanced.lyric.model.LyricWord(begin = 400L, end = 2_400L, text = "love"),
        )
        val richLine = com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine(
            begin = 0L,
            end = 2_400L,
            text = text,
            words = words,
        )
        LyriconDataBridge.currentLyricLine = richLine
        LyriconDataBridge.currentPosition = 1_000L
        val prepared = StandbyPreparedLine(
            sourceLine = richLine,
            content = AodLyricContent(
                main = text,
                translation = "",
                backing = "",
                backingTranslation = "",
                overlappingMain = "",
                overlappingTranslation = "",
                overlappingBacking = "",
                overlappingBackingTranslation = "",
                next = "",
                mainAlignment = AodLyricAlignment.LEFT,
                backingAlignment = AodLyricAlignment.LEFT,
                overlappingAlignment = AodLyricAlignment.LEFT,
                overlappingBackingAlignment = AodLyricAlignment.LEFT,
                nextAlignment = AodLyricAlignment.CENTER,
            ),
            isInterlude = false,
            isNextSongPreview = false,
        )
        val prefs = activity.getSharedPreferences("test_hdr_overlay_prefs", Context.MODE_PRIVATE).apply {
            edit(commit = true) { clear() }
        }
        val style = lockScreenAodTextStyle(prefs).copy(
            standbyWordSyncEffect = true,
            standbyWordHighlightHdr = true,
        )

        overlay.setHdrDisplayStateAllowed(true)
        overlay.setManualLockScreenMode(
            touchExitEnabled = true,
            preventScreenOffEnabled = false,
            exitMode = RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_MANUAL_EXIT_MODE,
            onManualExitRequested = null,
        )
        overlay.bind(
            title = "Song",
            artist = "Artist",
            packageName = "com.example.music",
            artworkIcon = null,
            fallbackAlbumDrawable = null,
            timeline = LyriconDataBridge.LyricTimelineSnapshot(
                version = 1,
                songVersion = 1,
                isTextMode = false,
                lines = listOf(richLine),
                currentIndex = 0,
            ),
            preparedLines = listOf(prepared),
            activeIndex = 0,
            style = style,
            simplifyTraditional = false,
            removeCjkSpaces = false,
            playing = true,
            aodActive = true,
            mainTypeface = null,
            secondaryTypeface = null,
            prefsOverride = prefs,
        )

        fun allRowsHdrEnabled(): Boolean {
            val field = overlay.javaClass.getDeclaredField("itemViews").apply { isAccessible = true }
            val items = field.get(overlay) as List<*>
            return items.any { item ->
                val main = item!!.javaClass.getDeclaredField("main").apply { isAccessible = true }.get(item) as AodWordSyncTextView
                main.standbyWordHighlightHdr
            }
        }

        // 先确认亮屏锁屏 Standby 下确实激活了 HDR 窗口请求与当前行 HDR（真实 windowRoot）。
        assertEquals(
            "windowRoot=${windowRoot.javaClass.simpleName} applyCalls=${ops.applyCalls.map { it.first.javaClass.simpleName + ":" + it.second }} " +
                "req=${overlay.hdrWindowController.isWindowHdrRequested} applied=${overlay.hdrWindowController.isWindowHdrApplied} " +
                "active=${overlay.hdrWindowController.isHdrWindowActive} hostMode=${ops.hostColorMode.entries.map { it.key.javaClass.simpleName + "=" + it.value }} " +
                "rootDisp=${overlay.root.display?.state} exiting=${overlay.isExiting} " +
                "mainWords=${AodWordProgress.mainWords()?.size}",
            ActivityInfo.COLOR_MODE_HDR,
            ops.hostColorMode[windowRoot],
        )
        assertTrue(overlay.hdrWindowController.isWindowHdrRequested)
        assertTrue(overlay.hdrWindowController.isHdrWindowActive)
        assertTrue(allRowsHdrEnabled())

        // 模拟真实 onScreenOffForStandby：不调用 apply / 不重新 bind，显示器仍 STATE_ON，
        // 只走 setManualLockScreenMode(touchExitEnabled=false, ...)。
        overlay.setManualLockScreenMode(
            touchExitEnabled = false,
            preventScreenOffEnabled = false,
            exitMode = RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_MANUAL_EXIT_MODE,
            onManualExitRequested = null,
        )

        assertEquals(
            "Screen-off handoff must release owned HDR immediately without waiting for apply/bind",
            ActivityInfo.COLOR_MODE_DEFAULT,
            ops.hostColorMode[windowRoot],
        )
        assertFalse(overlay.hdrWindowController.isWindowHdrRequested)
        assertFalse(overlay.hdrWindowController.isHdrWindowActive)
        assertFalse("All rows must clear HDR immediately on screen-off handoff", allRowsHdrEnabled())

        // 幂等性：重复调用不得反复触发 updateViewLayout。
        val callsAfterOff = ops.applyCalls.size
        overlay.setManualLockScreenMode(
            touchExitEnabled = false,
            preventScreenOffEnabled = false,
            exitMode = RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_MANUAL_EXIT_MODE,
            onManualExitRequested = null,
        )
        overlay.setHdrDisplayStateAllowed(false)
        assertEquals(callsAfterOff, ops.applyCalls.size)

        // 仅恢复 setManualLockScreenMode(true) 不得凭旧状态擅自重启 HDR（它只是额外否决，不是开启依据）。
        overlay.setManualLockScreenMode(
            touchExitEnabled = true,
            preventScreenOffEnabled = false,
            exitMode = RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_MANUAL_EXIT_MODE,
            onManualExitRequested = null,
        )
        assertEquals(ActivityInfo.COLOR_MODE_DEFAULT, ops.hostColorMode[windowRoot])
        assertFalse(allRowsHdrEnabled())

        // 只有收到有效正向准入 setHdrDisplayStateAllowed(true) 才恢复。
        overlay.setHdrDisplayStateAllowed(true)
        assertEquals(ActivityInfo.COLOR_MODE_HDR, ops.hostColorMode[windowRoot])
        assertTrue(overlay.hdrWindowController.isWindowHdrRequested)
        assertTrue(allRowsHdrEnabled())

        // 验证 cancelExitAndAnimateEnter 之后再设 setHdrDisplayStateAllowed(true) 能正常恢复（不被陈旧 isExiting 拒绝）。
        overlay.animateExit { }
        assertTrue(overlay.isExiting)
        assertEquals(ActivityInfo.COLOR_MODE_DEFAULT, ops.hostColorMode[windowRoot])
        assertFalse(allRowsHdrEnabled())
        overlay.cancelExitAndAnimateEnter(
            anchor = null,
            nativeAlbumView = null,
            liveAnchorProvider = null,
            fromDesktop = false,
        )
        assertFalse(overlay.isExiting)
        overlay.setHdrDisplayStateAllowed(true)
        assertEquals(ActivityInfo.COLOR_MODE_HDR, ops.hostColorMode[windowRoot])
        assertTrue(overlay.hdrWindowController.isWindowHdrRequested)
        assertTrue(allRowsHdrEnabled())

        overlay.release()
        LyriconDataBridge.currentLyricLine = null
        LyriconDataBridge.currentPosition = 0L
    }
}
