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
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposeShader
import android.graphics.Gainmap
import android.graphics.LinearGradient
import android.graphics.PorterDuff
import android.graphics.Shader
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
import java.time.Duration
import java.util.concurrent.Executor
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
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
import org.robolectric.shadows.ShadowChoreographer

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
        var supportsRatioListener: Boolean = true,
    ) : StandbyHdrWindowController.DisplayProbe {
        var lastSnapshotSdk: Int = -1
        var highestRatioReadCount: Int = 0
        var ratioListenerRegisterCount: Int = 0
        var ratioListenerUnregisterCount: Int = 0
        private val activeListeners = mutableListOf<Pair<Executor, () -> Unit>>()

        val activeRatioListenerCount: Int get() = activeListeners.size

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

        override fun registerHdrSdrRatioListener(
            display: Display,
            sdkInt: Int,
            executor: Executor,
            onChanged: () -> Unit,
        ): (() -> Unit)? {
            if (!supportsRatioListener || sdkInt < Build.VERSION_CODES.UPSIDE_DOWN_CAKE || !ratioAvailable) {
                return null
            }
            val entry = executor to onChanged
            activeListeners += entry
            ratioListenerRegisterCount++
            return {
                if (activeListeners.remove(entry)) {
                    ratioListenerUnregisterCount++
                }
            }
        }

        fun dispatchHdrSdrRatioChanged() {
            activeListeners.toList().forEach { (executor, callback) ->
                executor.execute { callback() }
            }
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
            "仅在屏幕硬件支持局部 HDR 的设备生效",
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
            assertEquals("仅在屏幕硬件支持局部 HDR 的设备生效", compiledSummary)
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
            // 半透明抗锯齿边缘像素（即便带非纯白 RGB 也必须只按 alpha 写入灰度增益）。
            setPixel(11, 20, Color.argb(128, 30, 80, 140))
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
        val aaPixel = gmContents.getPixel(11, 20)
        assertEquals(255, Color.alpha(aaPixel))
        assertTrue("Semi-transparent edge should map alpha to grayscale gain, got r=${Color.red(aaPixel)}", Color.red(aaPixel) in 127..129)
        assertEquals(Color.red(aaPixel), Color.green(aaPixel))
        assertEquals(Color.red(aaPixel), Color.blue(aaPixel))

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
        val startAlpha: Int = alpha,
        val endAlpha: Int = alpha,
        val gradientStops: List<Int>? = null,
        val gradientLeft: Float = left,
        val gradientRight: Float = right,
        val isContinuousGradient: Boolean = false,
        val clipped: Boolean,
        val dstWidth: Float,
        val dstHeight: Float,
    )

    private class RecordingHwCanvas(
        backing: Bitmap,
        private val isolatedHdrCanvas: Canvas? = null,
    ) : Canvas(backing) {
        val hdrDraws = ArrayList<RecordedHdrDraw>()
        private var currentClip: android.graphics.RectF? = null
        private val clipStack = ArrayDeque<android.graphics.RectF?>()
        private val txStack = ArrayDeque<Float>()
        private val tyStack = ArrayDeque<Float>()
        private val sxStack = ArrayDeque<Float>()
        private val syStack = ArrayDeque<Float>()
        private var tx = 0f
        private var ty = 0f
        private var sx = 1f
        private var sy = 1f

        override fun isHardwareAccelerated(): Boolean = true

        override fun save(): Int {
            clipStack.addLast(currentClip?.let { android.graphics.RectF(it) })
            txStack.addLast(tx)
            tyStack.addLast(ty)
            sxStack.addLast(sx)
            syStack.addLast(sy)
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
            tyStack.addLast(ty)
            sxStack.addLast(sx)
            syStack.addLast(sy)
            return super.saveLayer(left, top, right, bottom, paint)
        }

        override fun restore() {
            if (clipStack.isNotEmpty()) currentClip = clipStack.removeLast()
            if (txStack.isNotEmpty()) tx = txStack.removeLast()
            if (tyStack.isNotEmpty()) ty = tyStack.removeLast()
            if (sxStack.isNotEmpty()) sx = sxStack.removeLast()
            if (syStack.isNotEmpty()) sy = syStack.removeLast()
            super.restore()
        }

        override fun restoreToCount(saveCount: Int) {
            super.restoreToCount(saveCount)
            currentClip = null
            clipStack.clear()
            txStack.clear()
            tyStack.clear()
            sxStack.clear()
            syStack.clear()
            tx = 0f
            ty = 0f
            sx = 1f
            sy = 1f
        }

        override fun translate(dx: Float, dy: Float) {
            tx += sx * dx
            ty += sy * dy
            super.translate(dx, dy)
        }

        override fun scale(ksx: Float, ksy: Float) {
            sx *= ksx
            sy *= ksy
            super.scale(ksx, ksy)
        }

        override fun clipRect(left: Float, top: Float, right: Float, bottom: Float): Boolean {
            currentClip = android.graphics.RectF(
                tx + left * sx,
                ty + top * sy,
                tx + right * sx,
                ty + bottom * sy,
            )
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
                val dstLeft = tx + dst.left * sx
                val dstRight = tx + dst.right * sx
                val dstTop = ty + dst.top * sy
                val dstBottom = ty + dst.bottom * sy
                val effLeft = if (clip != null) clip.left else dstLeft
                val effRight = if (clip != null) clip.right else dstRight
                val alpha = paint?.alpha ?: 255
                hdrDraws += RecordedHdrDraw(
                    left = effLeft,
                    right = effRight,
                    top = dstTop,
                    bottom = dstBottom,
                    alpha = alpha,
                    startAlpha = alpha,
                    endAlpha = alpha,
                    isContinuousGradient = false,
                    clipped = clip != null,
                    dstWidth = dstRight - dstLeft,
                    dstHeight = dstBottom - dstTop,
                )
                isolatedHdrCanvas?.let { iso ->
                    iso.save()
                    if (clip != null) iso.clipRect(clip)
                    iso.translate(tx, ty)
                    iso.scale(sx, sy)
                    iso.drawBitmap(bitmap, src, dst, paint)
                    iso.restore()
                }
            }
            super.drawBitmap(bitmap, src, dst, paint)
        }

        override fun drawRect(
            left: Float,
            top: Float,
            right: Float,
            bottom: Float,
            paint: android.graphics.Paint,
        ) {
            val compose = paint.shader as? ComposeShader
            if (compose != null) {
                val shaderA = ComposeShader::class.java.getDeclaredField("mShaderA").apply { isAccessible = true }.get(compose) as? BitmapShader
                val shaderB = ComposeShader::class.java.getDeclaredField("mShaderB").apply { isAccessible = true }.get(compose) as? LinearGradient
                val bmp = shaderA?.let {
                    BitmapShader::class.java.getDeclaredField("mBitmap").apply { isAccessible = true }.get(it) as? Bitmap
                }
                if (bmp?.gainmap != null && shaderB != null) {
                    val x0 = LinearGradient::class.java.getDeclaredField("mX0").apply { isAccessible = true }.getFloat(shaderB)
                    val x1 = LinearGradient::class.java.getDeclaredField("mX1").apply { isAccessible = true }.getFloat(shaderB)
                    val colorLongs = LinearGradient::class.java.getDeclaredField("mColorLongs").apply { isAccessible = true }.get(shaderB) as LongArray
                    val stops = colorLongs.map { (Color.alpha(it) * 255f).roundToInt().coerceIn(0, 255) }
                    val clip = currentClip
                    val dstLeft = tx + left * sx
                    val dstRight = tx + right * sx
                    val dstTop = ty + top * sy
                    val dstBottom = ty + bottom * sy
                    val effLeft = if (clip != null) clip.left else dstLeft
                    val effRight = if (clip != null) clip.right else dstRight
                    hdrDraws += RecordedHdrDraw(
                        left = effLeft,
                        right = effRight,
                        top = dstTop,
                        bottom = dstBottom,
                        alpha = stops.maxOrNull() ?: 0,
                        startAlpha = stops.first(),
                        endAlpha = stops.last(),
                        gradientStops = stops,
                        gradientLeft = tx + x0 * sx,
                        gradientRight = tx + x1 * sx,
                        isContinuousGradient = true,
                        clipped = clip != null,
                        dstWidth = dstRight - dstLeft,
                        dstHeight = dstBottom - dstTop,
                    )
                    isolatedHdrCanvas?.let { iso ->
                        iso.save()
                        if (clip != null) iso.clipRect(clip)
                        iso.translate(tx, ty)
                        iso.scale(sx, sy)
                        iso.drawRect(left, top, right, bottom, paint)
                        iso.restore()
                    }
                }
            }
            super.drawRect(left, top, right, bottom, paint)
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
        assertTrue("Expected single-pass continuous ComposeShader draw for wide 'W', got $enMidW", enMidW.size in 1..2 && enMidW.any { it.isContinuousGradient })
        val sortedMidW = enMidW.sortedBy { it.left }
        assertTrue("Left side of 'W' must be brighter than right side: $sortedMidW", sortedMidW.first().startAlpha > sortedMidW.last().endAlpha)
        sortedMidW.forEach { d ->
            d.gradientStops?.let { stops ->
                assertEquals(AodWordSyncTextView.HDR_GRADIENT_STOPS, stops.size)
                for (i in 1 until stops.size) {
                    assertTrue("Expected monotonic non-increasing alpha LTR inside 'W': $stops", stops[i] <= stops[i - 1])
                }
            }
        }

        val (_, enMidWord) = drawHdrFrame(enText, enWords, posMs = 1_650L)
        assertTrue("Mid-word total HDR draws must stay <= 6 (1 per active cluster), got ${enMidWord.size}", enMidWord.size in 2..6)
        assertEquals("Leftmost sung letter should hit full 255 without pulse dip", 255, enMidWord.minByOrNull { it.left }!!.startAlpha)

        // 2) 中文单字与多字 "爱歌"（0..3000ms，每字 1500ms）：方案 A 启用整词柔光 + 缩放，字内单次连续梯度左右分亮度、不重启。
        com.juren233.hyperlyricsenhanced.common.lyric.ChineseLyricWordSegmenter.warmUp(activity)
        val cnText = "爱歌"
        val cnWords = listOf(LyricWord(begin = 0L, end = 3_000L, text = cnText))
        val (_, cnStart) = drawHdrFrame(cnText, cnWords, posMs = 0L)
        assertEquals(0, cnStart.size)

        val (_, cnMidFirst) = drawHdrFrame(cnText, cnWords, posMs = 800L)
        assertEquals("Expected 1 continuous ComposeShader HDR draw for Han char '爱', got $cnMidFirst", 1, cnMidFirst.size)
        assertTrue(cnMidFirst.first().isContinuousGradient)
        val sortedCn = cnMidFirst.sortedBy { it.left }
        assertTrue(sortedCn.first().startAlpha > sortedCn.last().endAlpha)

        val (_, cnMidSecond) = drawHdrFrame(cnText, cnWords, posMs = 2_250L)
        assertTrue(cnMidSecond.isNotEmpty())
        val sortedCnSecond = cnMidSecond.sortedBy { it.left }
        // "爱"(0..1500) 与 "歌"(1500..3000) 经 HMM 聚合成两字词时，t=2250ms 首字保持满 HDR，次字正在扫入并保持缩放区间 [1.0, 1.14]。
        assertTrue(
            "Second Han char '歌' should be actively sweeping HDR at 2250ms, got $sortedCnSecond",
            sortedCnSecond.first().startAlpha in 100..255,
        )
        assertTrue(
            "Chinese HDR glyph must scale smoothly under Scheme A within [1.0, 1.14]: first=${sortedCn.first().dstHeight} second=${sortedCnSecond.first().dstHeight}",
            sortedCnSecond.first().dstHeight >= sortedCn.first().dstHeight - 0.5f &&
                sortedCnSecond.first().dstHeight <= sortedCn.first().dstHeight * AodWordMotion.SCALE_MAX + 0.5f,
        )

        // 中文两字词 "我们"（0..3000ms）：整词共享一个 GlowRun，扫到第二字时第一字仍保持满 HDR 255。
        val pairText = "我们"
        val pairWords = listOf(LyricWord(begin = 0L, end = 3_000L, text = pairText))
        val (_, pairMidSecond) = drawHdrFrame(pairText, pairWords, posMs = 2_250L)
        assertTrue(pairMidSecond.isNotEmpty())
        assertEquals("First char of 2-char Chinese word must stay full 255 while second sweeps", 255, pairMidSecond.minByOrNull { it.left }!!.startAlpha)

        // 中文四字成语 "海阔天空"（1600ms）：整词连续 HDR 高光 + 缩放 + 退光，不拆成 2+2。
        val idiomText = "海阔天空"
        val idiomWords = listOf(
            LyricWord(begin = 0L, end = 300L, text = "海"),
            LyricWord(begin = 300L, end = 600L, text = "阔"),
            LyricWord(begin = 600L, end = 1_000L, text = "天"),
            LyricWord(begin = 1_000L, end = 1_600L, text = "空"),
        )
        val (_, idiomEnd) = drawHdrFrame(idiomText, idiomWords, posMs = 1_600L)
        val sortedIdiomEnd = idiomEnd.sortedBy { it.left }
        assertTrue("Expected whole idiom HDR glow at end, got $sortedIdiomEnd", sortedIdiomEnd.isNotEmpty() && sortedIdiomEnd.first().startAlpha >= 250)
        val (_, idiomTrail) = drawHdrFrame(idiomText, idiomWords, posMs = 1_900L)
        val sortedIdiomTrail = idiomTrail.sortedBy { it.left }
        assertTrue("Idiom HDR must sweep L->R on exit in <=4 continuous draws: $sortedIdiomTrail", sortedIdiomTrail.size in 1..4 && sortedIdiomTrail.first().startAlpha < sortedIdiomTrail.last().endAlpha)
        val (_, idiomAfter) = drawHdrFrame(idiomText, idiomWords, posMs = 2_220L)
        assertEquals(0, idiomAfter.size)

        // 词末保持满光（包络不提前衰减，左侧满亮；右侧按 AodWordFill 自身 300ms 柔边收尾），退光期从左向右柔和渐变熄灭。
        val (_, cnEnd) = drawHdrFrame(cnText, cnWords, posMs = 3_000L)
        assertTrue("Expected full HDR glow at word end", cnEnd.isNotEmpty())
        val sortedCnEnd = cnEnd.sortedBy { it.left }
        assertTrue("Leftmost sung Han must stay full HDR (>=250) at word end: $sortedCnEnd", sortedCnEnd.first().startAlpha >= 250)

        val (_, cnTrailMid) = drawHdrFrame(cnText, cnWords, posMs = 3_300L)
        assertTrue("Expected continuous spatial trail fade (<=2 draws for 2 chars), got ${cnTrailMid.size}: $cnTrailMid", cnTrailMid.size in 1..2 && cnTrailMid.all { it.isContinuousGradient })
        val sortedTrail = cnTrailMid.sortedBy { it.left }
        assertTrue("Left side must fade before right side during trailing exit: $sortedTrail",
            sortedTrail.first().startAlpha < sortedTrail.last().endAlpha)
        for (i in 1 until sortedTrail.size) {
            assertEquals("Adjacent clusters must share exact seam", sortedTrail[i - 1].right, sortedTrail[i].left, 0.05f)
            assertEquals("Adjacent cluster seam alpha must be continuous", sortedTrail[i - 1].endAlpha, sortedTrail[i].startAlpha)
        }
        sortedTrail.forEach { d ->
            val stops = d.gradientStops!!
            for (i in 1 until stops.size) {
                assertTrue("Expected monotonic non-decreasing alpha L->R during exit: $stops", stops[i] >= stops[i - 1])
            }
        }

        // 单汉字 '爱' 内部空间退光连续性验证（单次 GPU ComposeShader 绘制）。
        val singleHan = "爱"
        val singleHanWords = listOf(LyricWord(begin = 0L, end = 1_500L, text = singleHan))
        val (_, singleMidTrail) = drawHdrFrame(singleHan, singleHanWords, posMs = 1_800L)
        assertEquals("Single Han char exit must emit exactly 1 continuous GPU gradient draw: $singleMidTrail", 1, singleMidTrail.size)
        assertTrue(singleMidTrail.first().isContinuousGradient)
        assertTrue("Single Han left must drop before right: $singleMidTrail",
            singleMidTrail.first().startAlpha < singleMidTrail.first().endAlpha)

        // 结束后（600ms）平滑消退归零。
        val (_, cnAfterFade) = drawHdrFrame(cnText, cnWords, posMs = 3_620L)
        assertEquals(0, cnAfterFade.size)

        // 英文长词词末保持满光（不被原缩放脉冲提前归零），退光期从左向右柔和渐变熄灭。
        val (_, enEnd) = drawHdrFrame(enText, enWords, posMs = 3_000L)
        val sortedEnEnd = enEnd.sortedBy { it.left }
        assertTrue("English leftmost sung glyph must hold full HDR (>=250) at word end: $sortedEnEnd",
            sortedEnEnd.isNotEmpty() && sortedEnEnd.first().startAlpha >= 250)
        val (_, enTrailMid) = drawHdrFrame(enText, enWords, posMs = 3_300L)
        val sortedEnTrail = enTrailMid.sortedBy { it.left }
        assertTrue("English word must trail fade L->R in <=6 continuous draws: $sortedEnTrail",
            sortedEnTrail.size in 1..6 && sortedEnTrail.first().startAlpha < sortedEnTrail.last().endAlpha)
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
            fun drawHdrBar(draws: List<RecordedHdrDraw>, xOffset: Float) {
                draws.forEach { d ->
                    val stops = d.gradientStops
                    if (d.isContinuousGradient && stops != null && stops.size >= 2 && d.gradientRight > d.gradientLeft + 0.01f) {
                        val colors = IntArray(stops.size) { i -> Color.argb(stops[i], 255, 210, 60) }
                        barPaint.color = Color.WHITE
                        barPaint.shader = LinearGradient(
                            xOffset + d.gradientLeft,
                            0f,
                            xOffset + d.gradientRight,
                            0f,
                            colors,
                            null,
                            Shader.TileMode.CLAMP,
                        )
                    } else {
                        barPaint.shader = null
                        barPaint.color = Color.argb(d.alpha, 255, 210, 60)
                    }
                    sc.drawRect(xOffset + d.left, y + 94f, xOffset + d.right, y + 106f, barPaint)
                    barPaint.shader = null
                }
            }
            drawHdrBar(enDraws, 0f)
            drawHdrBar(cnDraws, colW.toFloat())
            drawHdrBar(sDraws, (colW * 2).toFloat())
            val phaseTag = if (t >= 3_000L) "EXIT+${t - 3_000L}ms" else "ENTRY"
            val sPhaseTag = if (st >= 1_500L) "EXIT+${st - 1_500L}ms" else "ENTRY"
            sc.drawText("t=${t}ms ($phaseTag) enDraws=${enDraws.size} cnDraws=${cnDraws.size}", 12f, y + 128f, lp)
            sc.drawText("t=${st}ms ($sPhaseTag) sDraws=${sDraws.size}", colW * 2 + 12f, y + 128f, lp)
            fun fmtDraws(ds: List<RecordedHdrDraw>) = ds.sortedBy { it.left }.map { d ->
                if (d.isContinuousGradient) "grad(${d.startAlpha}..${d.endAlpha})" else "flat(${d.alpha})"
            }
            report.appendLine("t=${t}ms ($phaseTag): enDraws=${enDraws.size} en=${fmtDraws(enDraws)} | cnDraws=${cnDraws.size} cn=${fmtDraws(cnDraws)} | single(${st}ms $sPhaseTag) sDraws=${sDraws.size} s=${fmtDraws(sDraws)}")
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

        // 同 words 首次 leave=2500ms（足够完整退光 1800..2400ms），t=2100ms 仍应有柔和左→右 HDR 渐变退光。
        val generousMid = drawHdrAt(2_100L, leaveMs = 2_500L).sortedBy { it.left }
        assertTrue("Generous leave at t=2100 should fade L->R, got $generousMid",
            generousMid.isNotEmpty() && generousMid.first().startAlpha < generousMid.last().endAlpha)

        // 同 words 仅将 leave 改为 1900ms（紧接切句，fade=1620..1884ms）：
        // 在激活态 t=1750ms 呈清晰左暗右亮连续退光，并在切句前 leaveMs-16ms=1884ms 彻底完成退光（不拖入旧行模糊窗口）。
        val tightMid = drawHdrAt(1_750L, leaveMs = 1_900L).sortedBy { it.left }
        assertTrue("Tight leave active-line mid-trail must sweep L->R before leaveMs, got $tightMid",
            tightMid.isNotEmpty() && tightMid.first().startAlpha < tightMid.last().endAlpha)

        val tightBeforeLeave = drawHdrAt(1_884L, leaveMs = 1_900L)
        assertTrue("Tight leave must finish HDR trail strictly before leaveMs (at 1884ms), got $tightBeforeLeave",
            tightBeforeLeave.isEmpty() || tightBeforeLeave.maxOf { it.alpha } <= 4)

        val tightAtLeave = drawHdrAt(1_900L, leaveMs = 1_900L)
        assertTrue("Tight leave must remain glow-free at leaveMs (1900ms), got $tightAtLeave",
            tightAtLeave.isEmpty() || tightAtLeave.maxOf { it.alpha } <= 4)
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

    @Test
    fun `sdr dst-in sweep mask tracks scaled and shifted Chinese idiom bounds without dimming expanded right edge`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        com.juren233.hyperlyricsenhanced.common.lyric.ChineseLyricWordSegmenter.warmUp(activity)
        val view = AodWordSyncTextView(activity).apply {
            includeFontPadding = false
            gravity = android.view.Gravity.START or android.view.Gravity.TOP
            setTextColor(Color.WHITE)
            textSize = 30f
            standbyWordMotion = true
            standbyBackgroundRow = false
            standbyWordHighlightHdr = false
        }
        val text = "海阔天空是我"
        val words = listOf(
            LyricWord(begin = 0L, end = 500L, text = "海"),
            LyricWord(begin = 500L, end = 1_000L, text = "阔"),
            LyricWord(begin = 1_000L, end = 1_500L, text = "天"),
            LyricWord(begin = 1_500L, end = 2_000L, text = "空"),
            LyricWord(begin = 2_000L, end = 2_300L, text = "是"),
            LyricWord(begin = 2_300L, end = 2_600L, text = "我"),
        )
        val w = 1080
        val h = 240
        view.text = text
        LyriconDataBridge.currentPosition = 2_000L
        view.bindWordSync("standby_main", text, words, playing = true, wordMotionEligible = true) {}
        view.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, w, h)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.BLACK)
        view.draw(canvas)

        val charRightField = AodWordSyncTextView::class.java.getDeclaredField("charRight").apply { isAccessible = true }
        val shiftedLeftField = AodWordSyncTextView::class.java.getDeclaredField("shiftedCharLeft").apply { isAccessible = true }
        val shiftedRightField = AodWordSyncTextView::class.java.getDeclaredField("shiftedCharRight").apply { isAccessible = true }
        val unshiftedRight = charRightField.get(view) as FloatArray
        val shiftedLeft = shiftedLeftField.get(view) as FloatArray
        val shiftedRight = shiftedRightField.get(view) as FloatArray

        // 左对齐 4 字成语放大 1.14x 后，第 4 字 "空" 实际右缘应远超未缩放 charRight[3]。
        assertTrue(
            "Expected expanded right edge of '空' (${shiftedRight[3]}) > unshifted (${unshiftedRight[3]}) + 20px",
            shiftedRight[3] > unshiftedRight[3] + 20f,
        )

        fun maxLumaInX(xStart: Int, xEnd: Int): Int {
            var best = 0
            val xs = xStart.coerceIn(0, w - 1)
            val xe = xEnd.coerceIn(xs + 1, w)
            for (y in 0 until h) {
                for (x in xs until xe) {
                    val r = Color.red(bmp.getPixel(x, y))
                    if (r > best) best = r
                }
            }
            return best
        }

        // 在超出未缩放右缘的扩展区间内，"空" 已唱完（词尾含 AodWordFill 300ms 柔边），SDR DST_IN 遮罩必须保持高亮（远高于 40% 暗态 ~102）。
        val expandedZoneMaxAtEnd = maxLumaInX((unshiftedRight[3] + 4f).toInt(), (shiftedRight[3] - 4f).toInt())
        assertTrue(
            "Expanded right edge of sung '空' at word end must stay bright (>= 200, not 40% dim ~102), got $expandedZoneMaxAtEnd",
            expandedZoneMaxAtEnd >= 200,
        )
        // 未唱到的第 6 字 "我"（位于右移后的 shiftedLeft[5]..shiftedRight[5]）仍应保持未唱暗态（<= 140）。
        val unsungZoneMax = maxLumaInX((shiftedLeft[5] + 4f).toInt(), (shiftedRight[5] - 4f).toInt())
        assertTrue(
            "Shifted unsung '我' must stay dim (<= 140), got $unsungZoneMax",
            unsungZoneMax in 40..140,
        )

        // 再推进 150ms 至 t=2150ms："空" 柔边完全扫过且成语仍在回落放大态，"我" 仍未开唱，扩展右缘须达满亮 (>= 245)。
        LyriconDataBridge.currentPosition = 2_150L
        canvas.drawColor(Color.BLACK)
        view.draw(canvas)
        val shiftedLeftMid = shiftedLeftField.get(view) as FloatArray
        val shiftedRightMid = shiftedRightField.get(view) as FloatArray
        assertTrue(
            "Expected '空' still expanded at t=2150ms (${shiftedRightMid[3]} > ${unshiftedRight[3]} + 10px)",
            shiftedRightMid[3] > unshiftedRight[3] + 10f,
        )
        val expandedZoneMaxMid = maxLumaInX((unshiftedRight[3] + 4f).toInt(), (shiftedRightMid[3] - 4f).toInt())
        assertTrue(
            "Expanded right edge of fully settled '空' must hit full brightness (>= 245), got $expandedZoneMaxMid",
            expandedZoneMaxMid >= 245,
        )
        val unsungZoneMaxMid = maxLumaInX((shiftedLeftMid[5] + 4f).toInt(), (shiftedRightMid[5] - 4f).toInt())
        assertTrue(
            "Shifted unsung '我' at t=2150ms must remain dim (<= 140), got $unsungZoneMaxMid",
            unsungZoneMaxMid in 40..140,
        )

        bmp.recycle()
        LyriconDataBridge.currentLyricLine = null
        LyriconDataBridge.currentPosition = 0L
    }

    @Test
    fun `hdr whole-word highlight works for japanese mixed words and korean aggregated eojeol`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        com.juren233.hyperlyricsenhanced.common.lyric.CjkLyricWordSegmenter.warmUp(activity)
        val view = AodWordSyncTextView(activity).apply {
            includeFontPadding = false
            setTextColor(Color.WHITE)
            textSize = 28f
            standbyWordMotion = true
            standbyBackgroundRow = false
            standbyWordHighlightHdr = true
            standbyWordHighlightHdrRatio = 2.5f
        }
        val w = 900
        val h = 160
        val host = FrameLayout(activity)
        activity.setContentView(host)
        host.addView(view, FrameLayout.LayoutParams(w, h))
        shadowOf(Looper.getMainLooper()).idle()

        fun drawHdr(text: String, words: List<LyricWord>, posMs: Long): List<RecordedHdrDraw> {
            view.text = text
            LyriconDataBridge.currentPosition = posMs
            view.bindWordSync("main", text, words, playing = false, wordMotionEligible = true) {}
            view.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, w, h)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }
            val rec = RecordingHwCanvas(bmp)
            view.draw(rec)
            bmp.recycle()
            return rec.hdrDraws
        }

        // 日文混合词 `愛してる`（1600ms >= 1400ms）：整词 HDR 高光 + 缩放
        val jaText = "愛してる"
        val jaWords = listOf(
            LyricWord(begin = 0L, end = 400L, text = "愛"),
            LyricWord(begin = 400L, end = 800L, text = "し"),
            LyricWord(begin = 800L, end = 1_200L, text = "て"),
            LyricWord(begin = 1_200L, end = 1_600L, text = "る"),
        )
        assertEquals(0, drawHdr(jaText, jaWords, 0L).size)
        val jaEnd = drawHdr(jaText, jaWords, 1_600L).sortedBy { it.left }
        assertTrue("Japanese '愛してる' must emit whole-word HDR draws at end, got $jaEnd", jaEnd.isNotEmpty() && jaEnd.first().alpha >= 250)
        assertEquals(0, drawHdr(jaText, jaWords, 2_220L).size)

        // 韩文逐音节 `사+랑+해`（1500ms >= 1350ms）：聚合为整词 HDR 高光 + 缩放
        val koText = "사랑해"
        val koWords = listOf(
            LyricWord(begin = 0L, end = 500L, text = "사"),
            LyricWord(begin = 500L, end = 1_000L, text = "랑"),
            LyricWord(begin = 1_000L, end = 1_500L, text = "해"),
        )
        assertEquals(0, drawHdr(koText, koWords, 0L).size)
        val koEnd = drawHdr(koText, koWords, 1_500L).sortedBy { it.left }
        assertTrue("Korean '사랑해' must emit whole-word HDR draws at end, got $koEnd", koEnd.isNotEmpty() && koEnd.first().alpha >= 250)
        assertEquals(0, drawHdr(koText, koWords, 2_120L).size)

        // 中文五字成语 `一去不复返`（1600ms >= 1500ms）：整词 HDR 高光
        val zh5Text = "一去不复返"
        val zh5Words = zh5Text.mapIndexed { idx, ch ->
            LyricWord(begin = idx * 320L, end = (idx + 1) * 320L, text = ch.toString())
        }
        val zh5End = drawHdr(zh5Text, zh5Words, 1_600L).sortedBy { it.left }
        assertTrue("5-char Chinese idiom '一去不复返' must emit whole-word HDR draws, got $zh5End", zh5End.isNotEmpty() && zh5End.first().alpha >= 250)

        LyriconDataBridge.currentLyricLine = null
        LyriconDataBridge.currentPosition = 0L
    }

    private fun buildPreparedLineForHdrTest(
        line: com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine,
        isInterlude: Boolean = false,
    ): StandbyPreparedLine = StandbyPreparedLine(
        sourceLine = line,
        content = AodLyricContent(
            main = line.text.orEmpty(),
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
        isInterlude = isInterlude,
        isNextSongPreview = false,
    )

    private fun readOverlayRowHdrState(overlay: StandbyOverlay): List<Pair<Boolean, Float>> {
        val field = overlay.javaClass.getDeclaredField("itemViews").apply { isAccessible = true }
        val items = field.get(overlay) as List<*>
        return items.map { item ->
            val main = item!!.javaClass.getDeclaredField("main").apply { isAccessible = true }.get(item) as AodWordSyncTextView
            main.standbyWordHighlightHdr to main.standbyWordHighlightHdrRatio
        }
    }

    @Test
    fun `async hdr headroom rise after COLOR_MODE_HDR request enables first line immediately via display listener without rebind`() {
        try {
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
            ShadowChoreographer.setPaused(true)

            val windowRoot = overlay.root.rootView
            // 复现真实冷启动：首次申请 COLOR_MODE_HDR 当下系统 display.hdrSdrRatio 仍为 1.0f。
            val probe = FakeDisplayProbe({ fakeDisplay }, isHdr = true, ratioAvailable = true, currentRatio = 1.0f, highestRatio = 5.0f)
            val ops = FakeWindowOps().apply { hostColorMode[windowRoot] = ActivityInfo.COLOR_MODE_DEFAULT }
            overlay.hdrWindowController = StandbyHdrWindowController(sdkInt = 36, displayProbe = probe, windowOps = ops)

            val line1 = com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine(
                begin = 15_000L,
                end = 19_000L,
                text = "关于爱的定义",
                words = listOf(
                    LyricWord(begin = 15_000L, end = 16_000L, text = "关于"),
                    LyricWord(begin = 16_000L, end = 19_000L, text = "爱的定义"),
                ),
            )
            LyriconDataBridge.currentLyricLine = line1
            LyriconDataBridge.currentPosition = 15_100L
            val prefs = activity.getSharedPreferences("test_hdr_async_listener", Context.MODE_PRIVATE).apply {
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
                title = "关于爱的定义",
                artist = "方大同",
                packageName = "com.apple.android.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = LyriconDataBridge.LyricTimelineSnapshot(
                    version = 1,
                    songVersion = 1,
                    isTextMode = false,
                    lines = listOf(line1),
                    currentIndex = 0,
                ),
                preparedLines = listOf(buildPreparedLineForHdrTest(line1)),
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

            // 首帧已发出 COLOR_MODE_HDR 并挂上 Display 监听，但因当前比值=1.0f 暂不叠印 HDR。
            assertEquals(ActivityInfo.COLOR_MODE_HDR, ops.hostColorMode[windowRoot])
            assertEquals(1, ops.applyCalls.size)
            assertEquals(1, probe.activeRatioListenerCount)
            assertFalse(overlay.hdrWindowController.isHdrWindowActive)
            assertEquals(listOf(false to 1f), readOverlayRowHdrState(overlay))

            // 模拟 16ms 后（早于 50ms 兜底重查）系统回调 Display.hdrSdrRatio 变化（不换句、不重新 bind）。
            probe.currentRatio = 2.0f
            probe.dispatchHdrSdrRatioChanged()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16L))

            assertTrue(
                "First line must activate HDR automatically when Display ratio rises",
                overlay.hdrWindowController.isHdrWindowActive,
            )
            assertEquals(listOf(true to 2.5f), readOverlayRowHdrState(overlay))
            assertEquals("Must not issue redundant updateViewLayout calls", 1, ops.applyCalls.size)

            // 退出/息屏释放后必须立即注销 Display 监听并清除行级 HDR。
            overlay.setHdrDisplayStateAllowed(false)
            assertEquals(ActivityInfo.COLOR_MODE_DEFAULT, ops.hostColorMode[windowRoot])
            assertEquals(0, probe.activeRatioListenerCount)
            assertEquals(1, probe.ratioListenerUnregisterCount)
            assertEquals(listOf(false to 1f), readOverlayRowHdrState(overlay))

            overlay.release()
        } finally {
            ShadowChoreographer.setPaused(false)
            LyriconDataBridge.currentLyricLine = null
            LyriconDataBridge.currentPosition = 0L
        }
    }

    @Test
    fun `bounded headroom recheck enables first line when display ratio listener is unavailable`() {
        try {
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
            ShadowChoreographer.setPaused(true)

            val windowRoot = overlay.root.rootView
            val probe = FakeDisplayProbe(
                displayProvider = { fakeDisplay },
                isHdr = true,
                ratioAvailable = true,
                currentRatio = 1.0f,
                highestRatio = 5.0f,
                supportsRatioListener = false,
            )
            val ops = FakeWindowOps().apply { hostColorMode[windowRoot] = ActivityInfo.COLOR_MODE_DEFAULT }
            overlay.hdrWindowController = StandbyHdrWindowController(sdkInt = 35, displayProbe = probe, windowOps = ops)

            val line1 = com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine(
                begin = 0L,
                end = 3_000L,
                text = "love",
                words = listOf(LyricWord(begin = 0L, end = 3_000L, text = "love")),
            )
            LyriconDataBridge.currentLyricLine = line1
            LyriconDataBridge.currentPosition = 100L
            val prefs = activity.getSharedPreferences("test_hdr_recheck", Context.MODE_PRIVATE).apply {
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
                packageName = "com.apple.android.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = LyriconDataBridge.LyricTimelineSnapshot(
                    version = 1,
                    songVersion = 1,
                    isTextMode = false,
                    lines = listOf(line1),
                    currentIndex = 0,
                ),
                preparedLines = listOf(buildPreparedLineForHdrTest(line1)),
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

            assertEquals(ActivityInfo.COLOR_MODE_HDR, ops.hostColorMode[windowRoot])
            assertEquals(listOf(false to 1f), readOverlayRowHdrState(overlay))

            // 40ms 后系统拉高比值至 1.9f，但未触发 Display 回调；有界兜底重查在 50ms 触发并补开第一句 HDR。
            probe.currentRatio = 1.9f
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(60L))

            assertTrue(overlay.hdrWindowController.isHdrWindowActive)
            assertEquals(listOf(true to 1.9f), readOverlayRowHdrState(overlay))
            assertEquals(1, ops.applyCalls.size)

            overlay.release()
        } finally {
            ShadowChoreographer.setPaused(false)
            LyriconDataBridge.currentLyricLine = null
            LyriconDataBridge.currentPosition = 0L
        }
    }

    @Test
    fun `song switch buffering intro interlude and inter-line gap keep HDR window warm while pause timeout or screen-off releases`() {
        try {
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
            ShadowChoreographer.setPaused(true)

            val windowRoot = overlay.root.rootView
            val probe = FakeDisplayProbe({ fakeDisplay }, isHdr = true, ratioAvailable = true, currentRatio = 2.5f, highestRatio = 5.0f)
            val ops = FakeWindowOps().apply { hostColorMode[windowRoot] = ActivityInfo.COLOR_MODE_DEFAULT }
            overlay.hdrWindowController = StandbyHdrWindowController(sdkInt = 36, displayProbe = probe, windowOps = ops)

            val songALine = com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine(
                begin = 0L,
                end = 4_000L,
                text = "Hello",
                words = listOf(LyricWord(begin = 0L, end = 4_000L, text = "Hello")),
            )
            val songBIntro = com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine(
                begin = 0L,
                end = 15_000L,
                text = "•••",
                words = null,
                metadata = com.juren233.hyperlyricsenhanced.lyric.model.LyricMetadata(
                    mapOf(com.juren233.hyperlyricsenhanced.common.lyric.LyricMetadataKeys.INSTRUMENTAL to "true")
                ),
            )
            val songBLine1 = com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine(
                begin = 15_000L,
                end = 19_000L,
                text = "第一句高光",
                words = listOf(
                    LyricWord(begin = 15_000L, end = 16_000L, text = "第一句"),
                    LyricWord(begin = 16_000L, end = 19_000L, text = "高光"),
                ),
            )
            val songBLine2 = com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine(
                begin = 21_000L,
                end = 25_000L,
                text = "第二句高光",
                words = listOf(
                    LyricWord(begin = 21_000L, end = 22_000L, text = "第二句"),
                    LyricWord(begin = 22_000L, end = 25_000L, text = "高光"),
                ),
            )
            val songBTimeline = LyriconDataBridge.LyricTimelineSnapshot(
                version = 2,
                songVersion = 2,
                isTextMode = false,
                lines = listOf(songBIntro, songBLine1, songBLine2),
                currentIndex = 0,
            )
            val songBPrepared = listOf(
                buildPreparedLineForHdrTest(songBIntro, isInterlude = true),
                buildPreparedLineForHdrTest(songBLine1),
                buildPreparedLineForHdrTest(songBLine2),
            )
            val prefs = activity.getSharedPreferences("test_hdr_warmth", Context.MODE_PRIVATE).apply {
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

            fun bindSong(
                title: String,
                timeline: LyriconDataBridge.LyricTimelineSnapshot,
                prepared: List<StandbyPreparedLine>,
                activeIndex: Int,
                playing: Boolean,
            ) {
                overlay.bind(
                    title = title,
                    artist = "Artist",
                    packageName = "com.apple.android.music",
                    artworkIcon = null,
                    fallbackAlbumDrawable = null,
                    timeline = timeline,
                    preparedLines = prepared,
                    activeIndex = activeIndex,
                    style = style,
                    simplifyTraditional = false,
                    removeCjkSpaces = false,
                    playing = playing,
                    aodActive = true,
                    mainTypeface = null,
                    secondaryTypeface = null,
                    prefsOverride = prefs,
                )
            }

            // 1) 歌曲 A 正常播放：窗口进入 COLOR_MODE_HDR 且行级 HDR 激活。
            LyriconDataBridge.currentLyricLine = songALine
            LyriconDataBridge.currentPosition = 1_000L
            bindSong(
                title = "Song A",
                timeline = LyriconDataBridge.LyricTimelineSnapshot(
                    version = 1,
                    songVersion = 1,
                    isTextMode = false,
                    lines = listOf(songALine),
                    currentIndex = 0,
                ),
                prepared = listOf(buildPreparedLineForHdrTest(songALine)),
                activeIndex = 0,
                playing = true,
            )
            assertEquals(ActivityInfo.COLOR_MODE_HDR, ops.hostColorMode[windowRoot])
            assertEquals(1, ops.applyCalls.size)
            assertTrue(readOverlayRowHdrState(overlay).single().first)

            // 2) 切歌瞬间 BUFFERING（playing=false 且当前行暂空）：行级 HDR 立即关闭，窗口 COLOR_MODE_HDR 在宽限内保持保温不拆装。
            LyriconDataBridge.currentLyricLine = null
            bindSong(
                title = "Song B",
                timeline = LyriconDataBridge.LyricTimelineSnapshot(
                    version = 1,
                    songVersion = 2,
                    isTextMode = false,
                    lines = emptyList(),
                    currentIndex = -1,
                ),
                prepared = emptyList(),
                activeIndex = -1,
                playing = false,
            )
            assertEquals(ActivityInfo.COLOR_MODE_HDR, ops.hostColorMode[windowRoot])
            assertEquals("Buffering must not tear down COLOR_MODE_HDR", 1, ops.applyCalls.size)
            assertTrue(readOverlayRowHdrState(overlay).none { it.first })

            // 3) 150ms 后 Song B 起播进入 15s 前奏（当前行无逐字，但整首有逐字歌词）：窗口保持 COLOR_MODE_HDR，行级 HDR 保持关闭。
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(150L))
            LyriconDataBridge.currentLyricLine = songBIntro
            LyriconDataBridge.currentPosition = 500L
            bindSong("Song B", songBTimeline, songBPrepared, activeIndex = 0, playing = true)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(2_000L))
            assertEquals(ActivityInfo.COLOR_MODE_HDR, ops.hostColorMode[windowRoot])
            assertEquals("Intro of word-sync song must keep COLOR_MODE_HDR warm without churning", 1, ops.applyCalls.size)
            assertTrue("Intro row must not enable Gainmap", readOverlayRowHdrState(overlay).none { it.first })

            // 4) 第一句开唱：窗口已保温，帧 0 立刻激活第一句 HDR。
            LyriconDataBridge.currentLyricLine = songBLine1
            LyriconDataBridge.currentPosition = 15_100L
            bindSong("Song B", songBTimeline.copy(currentIndex = 1), songBPrepared, activeIndex = 1, playing = true)
            assertEquals(ActivityInfo.COLOR_MODE_HDR, ops.hostColorMode[windowRoot])
            assertEquals(1, ops.applyCalls.size)
            assertEquals(listOf(false to 1f, true to 2.5f, false to 1f), readOverlayRowHdrState(overlay))

            // 5) 第一句与第二句之间短暂空白（currentLyricLine=null）：窗口仍保温，行级立即关闭；第二句开唱帧 0 即亮 HDR。
            LyriconDataBridge.currentLyricLine = null
            LyriconDataBridge.currentPosition = 19_500L
            bindSong("Song B", songBTimeline.copy(currentIndex = 1), songBPrepared, activeIndex = 1, playing = true)
            assertEquals(ActivityInfo.COLOR_MODE_HDR, ops.hostColorMode[windowRoot])
            assertTrue(readOverlayRowHdrState(overlay).none { it.first })

            LyriconDataBridge.currentLyricLine = songBLine2
            LyriconDataBridge.currentPosition = 21_100L
            bindSong("Song B", songBTimeline.copy(currentIndex = 2), songBPrepared, activeIndex = 2, playing = true)
            assertEquals(ActivityInfo.COLOR_MODE_HDR, ops.hostColorMode[windowRoot])
            assertEquals(1, ops.applyCalls.size)
            assertEquals(listOf(false to 1f, false to 1f, true to 2.5f), readOverlayRowHdrState(overlay))

            // 6) 真正暂停超过宽限（1200ms）：自动释放 COLOR_MODE_HDR 恢复 SDR。
            bindSong("Song B", songBTimeline.copy(currentIndex = 2), songBPrepared, activeIndex = 2, playing = false)
            assertTrue("Row HDR must turn off immediately on pause", readOverlayRowHdrState(overlay).none { it.first })
            assertEquals(ActivityInfo.COLOR_MODE_HDR, ops.hostColorMode[windowRoot])
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(StandbyOverlay.HDR_TRANSITION_RELEASE_GRACE_MS + 100L))
            assertEquals(
                "Sustained pause past grace must release COLOR_MODE_HDR",
                ActivityInfo.COLOR_MODE_DEFAULT,
                ops.hostColorMode[windowRoot],
            )
            assertFalse(overlay.hdrWindowController.isWindowHdrRequested)

            // 7) 恢复播放后模拟在宽限内息屏/退出：必须零延迟立即释放，绝不等待宽限。
            bindSong("Song B", songBTimeline.copy(currentIndex = 2), songBPrepared, activeIndex = 2, playing = true)
            assertEquals(ActivityInfo.COLOR_MODE_HDR, ops.hostColorMode[windowRoot])
            bindSong("Song B", songBTimeline.copy(currentIndex = 2), songBPrepared, activeIndex = 2, playing = false)
            assertEquals(ActivityInfo.COLOR_MODE_HDR, ops.hostColorMode[windowRoot])
            overlay.setHdrDisplayStateAllowed(false)
            assertEquals(
                "Screen-off/exit during grace must release COLOR_MODE_HDR immediately with 0ms delay",
                ActivityInfo.COLOR_MODE_DEFAULT,
                ops.hostColorMode[windowRoot],
            )
            assertFalse(overlay.hdrWindowController.isWindowHdrRequested)

            overlay.release()
        } finally {
            ShadowChoreographer.setPaused(false)
            LyriconDataBridge.currentLyricLine = null
            LyriconDataBridge.currentPosition = 0L
        }
    }

    @Test
    fun `playing line switch keeps HDR on settling old row until completion while pause releases immediately`() {
        try {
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
            ShadowChoreographer.setPaused(true)

            val windowRoot = overlay.root.rootView
            val probe = FakeDisplayProbe({ fakeDisplay }, isHdr = true, ratioAvailable = true, currentRatio = 2.5f, highestRatio = 5.0f)
            val ops = FakeWindowOps().apply { hostColorMode[windowRoot] = ActivityInfo.COLOR_MODE_DEFAULT }
            overlay.hdrWindowController = StandbyHdrWindowController(sdkInt = 36, displayProbe = probe, windowOps = ops)

            val line1 = com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine(
                begin = 0L,
                end = 1_000L,
                text = "爱",
                words = listOf(LyricWord(begin = 0L, end = 1_000L, text = "爱")),
            )
            val line2 = com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine(
                begin = 1_000L,
                end = 2_500L,
                text = "你",
                words = listOf(LyricWord(begin = 1_000L, end = 2_500L, text = "你")),
            )
            val timeline = LyriconDataBridge.LyricTimelineSnapshot(
                version = 1,
                songVersion = 1,
                isTextMode = false,
                lines = listOf(line1, line2),
                currentIndex = 0,
            )
            val prepared = listOf(buildPreparedLineForHdrTest(line1), buildPreparedLineForHdrTest(line2))
            val prefs = activity.getSharedPreferences("test_hdr_settling_row", Context.MODE_PRIVATE).apply {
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

            fun bindAt(activeIndex: Int, posMs: Long, playing: Boolean) {
                LyriconDataBridge.currentLyricLine = if (activeIndex == 0) line1 else line2
                LyriconDataBridge.currentPosition = posMs
                overlay.bind(
                    title = "Song",
                    artist = "Artist",
                    packageName = "com.apple.android.music",
                    artworkIcon = null,
                    fallbackAlbumDrawable = null,
                    timeline = timeline.copy(currentIndex = activeIndex),
                    preparedLines = prepared,
                    activeIndex = activeIndex,
                    style = style,
                    simplifyTraditional = false,
                    removeCjkSpaces = false,
                    playing = playing,
                    aodActive = true,
                    mainTypeface = null,
                    secondaryTypeface = null,
                    prefsOverride = prefs,
                )
            }

            // 首句播放并绘制一次，填充 fill/motionPlan
            bindAt(activeIndex = 0, posMs = 950L, playing = true)
            host.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            host.layout(0, 0, 1080, 2400)
            val canvasBmp = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
            overlay.root.draw(Canvas(canvasBmp))
            assertEquals(listOf(true to 2.5f, false to 1f), readOverlayRowHdrState(overlay))

            // 正常播放切至第二句：旧行进入 settling 且必须保留 HDR 平滑扫出
            bindAt(activeIndex = 1, posMs = 1_010L, playing = true)
            assertEquals(
                "Settling old row must keep HDR enabled during normal line switch",
                listOf(true to 2.5f, true to 2.5f),
                readOverlayRowHdrState(overlay),
            )

            // 暂停：立即关闭所有行 HDR（零延迟）
            bindAt(activeIndex = 1, posMs = 1_050L, playing = false)
            assertEquals(listOf(false to 1f, false to 1f), readOverlayRowHdrState(overlay))

            overlay.release()
        } finally {
            ShadowChoreographer.setPaused(false)
            LyriconDataBridge.currentLyricLine = null
            LyriconDataBridge.currentPosition = 0L
        }
    }

    @Test
    fun `pure unsung and background full lines skip saveLayer while sweep and active motion keep saveLayer`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val host = FrameLayout(activity)
        activity.setContentView(host)

        class SaveLayerRecordingCanvas(backing: Bitmap) : Canvas(backing) {
            var saveLayerCalls = 0
            val drawTextColors = ArrayList<Int>()
            override fun saveLayer(
                left: Float,
                top: Float,
                right: Float,
                bottom: Float,
                paint: android.graphics.Paint?,
            ): Int {
                saveLayerCalls++
                return super.saveLayer(left, top, right, bottom, paint)
            }

            override fun drawText(
                text: CharSequence,
                start: Int,
                end: Int,
                x: Float,
                y: Float,
                paint: android.graphics.Paint,
            ) {
                drawTextColors.add(paint.color)
                super.drawText(text, start, end, x, y, paint)
            }
        }

        val text = "Sing love"
        val words = listOf(
            LyricWord(begin = 1_000L, end = 1_400L, text = "Sing "),
            LyricWord(begin = 1_400L, end = 3_400L, text = "love"),
        )
        val bmp = Bitmap.createBitmap(900, 180, Bitmap.Config.ARGB_8888)
        try {
            // 1) 前景整行未唱（!lit 且无动效）：跳过 saveLayer，直接以 unsungMaskColor（0x66FFFFFF）绘制。
            val fgView = AodWordSyncTextView(activity).apply {
                includeFontPadding = false
                setTextColor(Color.WHITE)
                textSize = 24f
                standbyWordMotion = true
                standbyBackgroundRow = false
            }
            host.addView(fgView, FrameLayout.LayoutParams(900, 180))
            shadowOf(Looper.getMainLooper()).idle()
            fgView.text = text
            LyriconDataBridge.currentPosition = 0L
            fgView.bindWordSync("standby_main", text, words, playing = false, wordMotionEligible = true) {}
            fgView.measure(
                View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(180, View.MeasureSpec.EXACTLY),
            )
            fgView.layout(0, 0, 900, 180)
            val unsungCanvas = SaveLayerRecordingCanvas(bmp)
            fgView.draw(unsungCanvas)
            assertEquals("纯未唱前景行应跳过 saveLayer", 0, unsungCanvas.saveLayerCalls)
            assertEquals(0, fgView.lastLineSaveLayerCountForTest)
            assertEquals(
                "纯未唱前景行直绘颜色须与 compositeAlphaColor(0.0) 一致",
                listOf(AodWordSyncTextView.withDimAlpha(Color.WHITE)),
                unsungCanvas.drawTextColors,
            )

            // 2) 前景扫过中（lit && !full）：必须保留 saveLayer。
            LyriconDataBridge.currentPosition = 1_800L
            val sweepCanvas = SaveLayerRecordingCanvas(bmp)
            fgView.draw(sweepCanvas)
            assertTrue("扫过中的前景行必须走 saveLayer", sweepCanvas.saveLayerCalls > 0)
            assertTrue(fgView.lastLineSaveLayerCountForTest > 0)

            // 3) 伴唱满行（plan.isBackground && full，动效结束）：跳过 saveLayer，直接以 fullMaskColor 对应颜色绘制。
            val bgBright = Color.argb(191, 255, 255, 255)
            val bgView = AodWordSyncTextView(activity).apply {
                includeFontPadding = false
                setTextColor(bgBright)
                textSize = 20f
                standbyWordMotion = true
                standbyBackgroundRow = true
            }
            host.addView(bgView, FrameLayout.LayoutParams(900, 180))
            shadowOf(Looper.getMainLooper()).idle()
            bgView.text = text
            LyriconDataBridge.currentPosition = 10_000L
            bgView.bindWordSync("standby_bg", text, words, playing = false, wordMotionEligible = true) {}
            bgView.measure(
                View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(180, View.MeasureSpec.EXACTLY),
            )
            bgView.layout(0, 0, 900, 180)
            val bgFullCanvas = SaveLayerRecordingCanvas(bmp)
            bgView.draw(bgFullCanvas)
            assertEquals("伴唱满行且无动效时应跳过 saveLayer", 0, bgFullCanvas.saveLayerCalls)
            assertEquals(0, bgView.lastLineSaveLayerCountForTest)
            val expectedBgMask = AodWordMotion.compositeAlphaColor(
                bgBright,
                AodWordSyncTextView.withDimAlpha(bgBright),
                1.0,
            )
            val expectedBgColor = (expectedBgMask and 0xFF000000.toInt()) or (bgBright and 0x00FFFFFF)
            assertEquals(
                "伴唱满行直绘颜色须与 compositeAlphaColor(1.0) 一致",
                listOf(expectedBgColor),
                bgFullCanvas.drawTextColors,
            )

            // 4) 伴唱行处于扫过中（lit && !full）：必须保留 saveLayer。
            LyriconDataBridge.currentPosition = 1_800L
            val bgSweepCanvas = SaveLayerRecordingCanvas(bmp)
            bgView.draw(bgSweepCanvas)
            assertTrue("扫过中的伴唱行必须走 saveLayer", bgSweepCanvas.saveLayerCalls > 0)
            assertTrue(bgView.lastLineSaveLayerCountForTest > 0)
        } finally {
            bmp.recycle()
            LyriconDataBridge.currentPosition = 0L
        }
    }

    @Test
    fun `hdr ratio quantization filters jitter and ratio changes reuse glyph and glow bitmaps`() {
        // 1) 量化边界验证
        assertEquals(1f, StandbyHdrWindowController.resolveTargetHdrRatioValue(1.005f), 0.0001f)
        assertEquals(1f, StandbyHdrWindowController.resolveTargetHdrRatioValue(1.01f), 0.0001f)
        assertEquals(1.8f, StandbyHdrWindowController.resolveTargetHdrRatioValue(1.81f), 0.0001f)
        assertEquals(1.8f, StandbyHdrWindowController.resolveTargetHdrRatioValue(1.82f), 0.0001f)
        assertEquals(1.85f, StandbyHdrWindowController.resolveTargetHdrRatioValue(1.83f), 0.0001f)
        assertEquals(2.5f, StandbyHdrWindowController.resolveTargetHdrRatioValue(2.5f), 0.0001f)
        assertEquals(2.5f, StandbyHdrWindowController.resolveTargetHdrRatioValue(8f), 0.0001f)

        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val view = AodWordSyncTextView(activity).apply {
            textSize = 24f
            standbyWordMotion = true
            standbyWordHighlightHdr = true
            standbyWordHighlightHdrRatio = 1.81f
        }
        assertEquals(1.8f, view.standbyWordHighlightHdrRatio, 0.0001f)

        val versionField = AodWordSyncTextView::class.java.getDeclaredField("glyphCacheVersion").apply { isAccessible = true }
        val cacheField = AodWordSyncTextView::class.java.getDeclaredField("glyphCache").apply { isAccessible = true }
        val getOrRasterize = AodWordSyncTextView::class.java.getDeclaredMethod(
            "getOrRasterizeGlyph",
            CharSequence::class.java,
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            Float::class.javaPrimitiveType,
            Float::class.javaPrimitiveType,
            Float::class.javaPrimitiveType,
        ).apply { isAccessible = true }

        @Suppress("UNCHECKED_CAST")
        val cache = cacheField.get(view) as MutableMap<Any, Any>
        val seed = getOrRasterize.invoke(view, "A", 0, 1, 0f, 0f, 1.8f)!!
        val key = cache.entries.first { it.value === seed }.key
        val cachedClass = seed.javaClass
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
        val glyphBmpField = cachedClass.getDeclaredField("glyphBitmap").apply { isAccessible = true }
        val glowBmpField = cachedClass.getDeclaredField("glowBitmap").apply { isAccessible = true }
        val hdrBmpField = cachedClass.getDeclaredField("hdrGlyphBitmap").apply { isAccessible = true }

        val sdrGlyph = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val sdrGlow = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val oldHdr = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val seededEntry = ctor.newInstance(
            sdrGlyph, 0f, 0f, 16f, 16f, sdrGlow, -4f, -4f, 24f, 24f, oldHdr, 1.8f, 1.8f,
        )
        cache[key] = seededEntry

        // 2) 同档微小抖动（1.81f -> 1.82f）：不递增 glyphCacheVersion，不重建缓存。
        val versionBeforeJitter = versionField.getInt(view)
        view.standbyWordHighlightHdrRatio = 1.82f
        assertEquals(versionBeforeJitter, versionField.getInt(view))
        assertSame(seededEntry, cache[key])
        assertFalse(oldHdr.isRecycled)

        // 3) 跨档变化（1.8f -> 2.15f）：保留原 SDR glyphBitmap 与 glowBitmap 实例，仅替换缓存中的 hdrGlyphBitmap 且不对在飞位图同步 recycle。
        view.standbyWordHighlightHdrRatio = 2.15f
        assertEquals(2.15f, view.standbyWordHighlightHdrRatio, 0.0001f)
        assertTrue(versionField.getInt(view) > versionBeforeJitter)
        assertSame("跨档变化不得清空 glyphCache", seededEntry, cache[key])
        val rebuilt = getOrRasterize.invoke(view, "A", 0, 1, 0f, 0f, 2.15f)!!
        assertSame("必须复用原 glyphBitmap", sdrGlyph, glyphBmpField.get(rebuilt))
        assertSame("必须复用原 glowBitmap", sdrGlow, glowBmpField.get(rebuilt))
        assertNotSame("跨档变化应替换旧 hdrGlyphBitmap 引用", oldHdr, hdrBmpField.get(rebuilt))
        assertFalse(sdrGlyph.isRecycled)
        assertFalse(sdrGlow.isRecycled)
        assertFalse("不得对可能仍在 HWUI DisplayList 中的旧 hdrGlyphBitmap 同步 recycle", oldHdr.isRecycled)

        // 4) 回落 SDR（<= 1.01f）：清理 hdrGlyphBitmap 引用但继续保留 SDR glyphBitmap 与 glowBitmap，且不主动 recycle。
        val newHdr = hdrBmpField.get(rebuilt) as? Bitmap
        view.standbyWordHighlightHdrRatio = 1f
        val afterFallback = cache[key]!!
        assertSame(sdrGlyph, glyphBmpField.get(afterFallback))
        assertSame(sdrGlow, glowBmpField.get(afterFallback))
        assertNull(hdrBmpField.get(afterFallback))
        assertFalse(sdrGlyph.isRecycled)
        assertFalse(sdrGlow.isRecycled)
        if (newHdr != null && newHdr !== sdrGlyph) {
            assertFalse("回落 SDR 不得同步 recycle 仍在显示列表中的 hdrGlyphBitmap", newHdr.isRecycled)
        }
        oldHdr.recycle()
        sdrGlyph.recycle()
        sdrGlow.recycle()
    }

    @Test
    fun `settling motion rebuilds plan safely when rotation reflows line count from 1 to multi line and back`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val host = FrameLayout(activity)
        activity.setContentView(host)

        val text = "Every single moment shining bright tonight"
        val words = listOf(
            LyricWord(begin = 1_000L, end = 1_500L, text = "Every "),
            LyricWord(begin = 1_500L, end = 2_000L, text = "single "),
            LyricWord(begin = 2_000L, end = 3_200L, text = "moment "),
            LyricWord(begin = 3_200L, end = 4_400L, text = "shining "),
            LyricWord(begin = 4_400L, end = 5_000L, text = "bright "),
            LyricWord(begin = 5_000L, end = 5_600L, text = "tonight"),
        )
        val view = AodWordSyncTextView(activity).apply {
            includeFontPadding = false
            setTextColor(Color.WHITE)
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 24f)
            standbyWordMotion = true
            standbyBackgroundRow = false
        }
        val motionPlanField = AodWordSyncTextView::class.java.getDeclaredField("motionPlan").apply { isAccessible = true }
        val singleLineWidth = (kotlin.math.ceil(view.paint.measureText(text).toDouble()).toInt() + 160).coerceAtLeast(800)
        val narrowWidth = (singleLineWidth / 3).coerceAtLeast(140)
        val wideBmp = Bitmap.createBitmap(singleLineWidth, 300, Bitmap.Config.ARGB_8888)
        val narrowBmp = Bitmap.createBitmap(narrowWidth, 400, Bitmap.Config.ARGB_8888)
        try {
            host.addView(view, FrameLayout.LayoutParams(singleLineWidth, 300))
            shadowOf(Looper.getMainLooper()).idle()
            view.text = text
            LyriconDataBridge.currentPosition = 3_600L
            view.bindWordSync("standby_main", text, words, playing = true, wordMotionEligible = true) {}
            view.measure(
                View.MeasureSpec.makeMeasureSpec(singleLineWidth, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.AT_MOST),
            )
            view.layout(0, 0, singleLineWidth, view.measuredHeight.coerceAtLeast(100))
            assertEquals("宽屏基线应排版为 1 行", 1, view.layout.lineCount)
            view.draw(Canvas(wideBmp))
            val initialPlan = motionPlanField.get(view) as AodWordMotion.AodWordMotionPlan
            assertEquals(1, initialPlan.lineCount)

            // 切行进入 settling 回落动效期（syncWords=null，allowSettleBack=true）。
            view.bindWordSync("standby_main", text, null, playing = false, wordMotionEligible = true, allowSettleBack = true) {}
            assertTrue("切行后应进入 settling 回落动效", view.isSettlingMotion)

            // 回落期间旋转至窄屏：layout 折成多行（>=2），再次 onDraw 必须按新 layout 重建 plan 而不得越界崩溃。
            view.measure(
                View.MeasureSpec.makeMeasureSpec(narrowWidth, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.AT_MOST),
            )
            view.layout(0, 0, narrowWidth, view.measuredHeight.coerceAtLeast(160))
            assertTrue("窄屏重排后应折成多行", view.layout.lineCount >= 2)
            view.draw(Canvas(narrowBmp))
            assertTrue("旋转重排后仍应平滑保持 settling 状态", view.isSettlingMotion)
            val reflowedPlan = motionPlanField.get(view) as AodWordMotion.AodWordMotionPlan
            assertEquals("settling 期间应按新 layout 行数重建 motionPlan", view.layout.lineCount, reflowedPlan.lineCount)

            // 再旋回宽屏（多行 -> 1 行）：同样应平滑重建为 1 行且不崩溃。
            view.measure(
                View.MeasureSpec.makeMeasureSpec(singleLineWidth, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.AT_MOST),
            )
            view.layout(0, 0, singleLineWidth, view.measuredHeight.coerceAtLeast(100))
            assertEquals(1, view.layout.lineCount)
            view.draw(Canvas(wideBmp))
            val backWidePlan = motionPlanField.get(view) as AodWordMotion.AodWordMotionPlan
            assertEquals(1, backWidePlan.lineCount)
        } finally {
            wideBmp.recycle()
            narrowBmp.recycle()
            LyriconDataBridge.currentPosition = 0L
        }
    }

    @Test
    fun `adaptive hdr feather slicing prevents coarse banding at 44sp high dpi while keeping gentle fades cheap`() {
        // 1) 44sp 放大 1.14x 宽汉字在高 DPI（3.25x，宽 ~163px）满幅扫光时，切片宽度须保持 <= 5.0px（不再被 16 片封顶到 10px）。
        val largeSteepSlices = AodWordSyncTextView.resolveHdrFeatherSliceCount(
            advanceW = 163f,
            density = 3.25f,
            a0 = 255,
            a25 = 192,
            aMid = 128,
            a75 = 64,
            a1 = 0,
        )
        assertEquals(34, largeSteepSlices)
        assertTrue("44sp slice width must stay <= 5.0px, got ${163f / largeSteepSlices}", 163f / largeSteepSlices <= 5.0f)

        // 2) 局部集中在末四分之一段的陡峭边缘（前 75% 平坦 255，仅末 25% 跌 100）：仍保持 34 片细网格（平坦前段由 run 合并为 1 次绘制）。
        val localizedEdgeSlices = AodWordSyncTextView.resolveHdrFeatherSliceCount(
            advanceW = 163f,
            density = 3.25f,
            a0 = 255,
            a25 = 255,
            aMid = 255,
            a75 = 255,
            a1 = 155,
        )
        assertEquals(34, localizedEdgeSlices)

        // 3) 44sp 多字成语平缓退光段（单字总跨度仅 12）：按步长 <= 2 自动收敛至 6 片（少于旧版 16 片）。
        val gentleTrailSlices = AodWordSyncTextView.resolveHdrFeatherSliceCount(
            advanceW = 163f,
            density = 3.25f,
            a0 = 250,
            a25 = 247,
            aMid = 244,
            a75 = 241,
            a1 = 238,
        )
        assertEquals(6, gentleTrailSlices)

        // 4) 常规 28sp 英文字母（3.25x 下 ~55px）满幅扫光：按 1.5dp (~4.88px) 只需 12 片（少于旧版 16 片）。
        val normalLatinSlices = AodWordSyncTextView.resolveHdrFeatherSliceCount(
            advanceW = 55f,
            density = 3.25f,
            a0 = 255,
            a25 = 190,
            aMid = 120,
            a75 = 50,
            a1 = 0,
        )
        assertEquals(12, normalLatinSlices)

        // 5) mdpi（1.0x）28px 字形：沿用 2px 下限得到 14 片，兼容低密度与既有回归基线。
        val mdpiSlices = AodWordSyncTextView.resolveHdrFeatherSliceCount(
            advanceW = 28f,
            density = 1f,
            a0 = 255,
            a25 = 190,
            aMid = 128,
            a75 = 64,
            a1 = 0,
        )
        assertEquals(14, mdpiSlices)

        // 6) 真实 44sp AodWordSyncTextView（xxhdpi 3.0x，放大 1.14x 后宽 ~140px）端到端退光与扫入绘制：
        // 改走单次 GPU ComposeShader(BitmapShader(hdrBmp), LinearGradient, DST_IN) 后：
        // - 单字仅发射 1 次 drawRect（取代旧 17..36 次切片）；
        // - 独立 HDR 画布上逐物理像素亮度沿横笔画单调平滑递增，彻底消除 ~5px/-21 阶梯断层。
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        com.juren233.hyperlyricsenhanced.common.lyric.ChineseLyricWordSegmenter.warmUp(activity)
        val host = FrameLayout(activity)
        activity.setContentView(host)
        val view = AodWordSyncTextView(activity).apply {
            includeFontPadding = false
            setTextColor(Color.WHITE)
            textSize = 44f
            standbyWordMotion = true
            standbyBackgroundRow = false
            standbyWordHighlightHdr = true
            standbyWordHighlightHdrRatio = 2.5f
        }
        host.addView(view, FrameLayout.LayoutParams(900, 260))
        shadowOf(Looper.getMainLooper()).idle()
        val text = "一"
        val words = listOf(LyricWord(begin = 0L, end = 1_500L, text = text))
        view.text = text
        LyriconDataBridge.currentPosition = 1_800L
        view.bindWordSync("main", text, words, playing = false, wordMotionEligible = true) {}
        view.measure(
            View.MeasureSpec.makeMeasureSpec(900, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(260, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 900, 260)
        val bmp = Bitmap.createBitmap(900, 260, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }
        val isolatedHdr = Bitmap.createBitmap(900, 260, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }
        val rec = RecordingHwCanvas(bmp, Canvas(isolatedHdr))
        try {
            view.draw(rec)
            assertEquals("44sp single Han exit must emit exactly 1 continuous GPU ComposeShader draw", 1, rec.hdrDraws.size)
            assertEquals(1, view.lastHdrDrawCallsForTest)
            val draw = rec.hdrDraws.single()
            assertTrue("Expected continuous ComposeShader gradient draw, got $draw", draw.isContinuousGradient)
            val stops = draw.gradientStops!!
            assertEquals(AodWordSyncTextView.HDR_GRADIENT_STOPS, stops.size)
            assertTrue("Left must fade before right: $stops", stops.first() < stops.last())
            for (i in 1 until stops.size) {
                assertTrue("Expected monotonic non-decreasing stops L->R: $stops", stops[i] >= stops[i - 1])
            }

            // 扫描汉字 '一' 实心水平主笔画每一物理像素列的真实亮度：确认无离散 5px/-21 阶梯。
            var bestRow = -1
            var bestCount = 0
            for (y in 0 until isolatedHdr.height) {
                var litCols = 0
                for (x in 0 until isolatedHdr.width) {
                    if (Color.red(isolatedHdr.getPixel(x, y)) >= 20) litCols++
                }
                if (litCols > bestCount) {
                    bestCount = litCols
                    bestRow = y
                }
            }
            assertTrue("Expected wide horizontal stroke on '一' (>= 80px), got $bestCount px at row=$bestRow", bestRow >= 0 && bestCount >= 80)
            val rowLuma = (0 until isolatedHdr.width)
                .map { x -> x to Color.red(isolatedHdr.getPixel(x, bestRow)) }
                .filter { it.second >= 25 }
            // 剔除左右各 4px 抗锯齿端帽，仅检验实心笔画内部的连续像素斜坡。
            val interior = rowLuma.subList(4, rowLuma.size - 4).map { it.second }
            assertTrue("Interior stroke span must cover >= 60px, got ${interior.size}", interior.size >= 60)
            assertTrue("Interior stroke must ramp L->R smoothly (start=${interior.first()}, end=${interior.last()})", interior.last() - interior.first() >= 100)
            val maxAdjacentDelta = (1 until interior.size).maxOf { kotlin.math.abs(interior[it] - interior[it - 1]) }
            assertTrue(
                "Adjacent pixel luminance step inside 44sp stroke must stay <= 6 (no discrete banding cliffs), got maxDelta=$maxAdjacentDelta sample=${interior.take(30)}",
                maxAdjacentDelta <= 6,
            )
            // 验证相邻像素不再出现 5px 宽的平台后再断崖跳变：至少 60% 像素呈现逐像素增量变化。
            val distinctLevels = interior.toSet().size
            assertTrue(
                "Expected truly continuous per-pixel ramp (>= 45 distinct brightness levels across ${interior.size}px), got $distinctLevels",
                distinctLevels >= 45,
            )
        } finally {
            bmp.recycle()
            isolatedHdr.recycle()
            LyriconDataBridge.currentPosition = 0L
        }
    }
}
