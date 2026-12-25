/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.aod

import android.app.Activity
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Icon
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.root.LyriconDataBridge
import com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaFlowArtwork
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.AodLyricAlignment
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.AodLyricContent
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.NotificationMediaAodLyricHooker
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyAodPolicy
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyMinimalContainerLayout
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyNoLyricPolicy
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyNotificationHooker
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyOverlay
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyPlaybackSnapshot
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyPreparedLine
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.createStandbyOverlay
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.lockScreenAodTextStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 真实运行时 StandbyOverlay 方案 B（大时钟主角式）全量核验测试：
 * - 6dp 圆帽进度条与短/满进度裁切
 * - 横屏右上大时钟对齐封面顶边 + 底部组对齐封面底边（动静封面区分安全区）+ 短屏不重叠
 * - 420ms smootherStep 单一可见绘制实例 60fps 正向、反向、中途快速反转帧序列与逐帧 CSV 遥测
 * - 独立竖屏、双向旋转（横→竖、竖→横）、快速反转首个布局与稳态封面/rightPanel/minimalContainer/insets 一致性
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "zh-rCN-w852dp-h393dp-xhdpi")
class StandbyProposalBRuntimeRenderTest {

    @Test
    fun `render real runtime proposal B landscape portrait edge cases and 60fps morph sequences`() {
        val outDir = File("build/standby-proposal-b-runtime").apply { mkdirs() }
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("proposal_b_rt", Context.MODE_PRIVATE)
        prefs.edit(commit = true) {
            clear()
            putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STYLE, RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY)
            putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_MODE, RootConstants.STANDBY_CLOCK_MODE_24H)
            putInt(
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_EXTRA_FLAGS,
                RootConstants.STANDBY_CLOCK_EXTRA_MONTH_DAY or RootConstants.STANDBY_CLOCK_EXTRA_WEEKDAY,
            )
            putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_STYLE, RootConstants.STANDBY_NO_LYRIC_STYLE_MINIMAL)
            putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_WIDGETS, StandbyNoLyricPolicy.ALL_WIDGET_FLAGS)
        }
        val styleAll = lockScreenAodTextStyle(prefs)
        val styleOff = styleAll.copy(standbyNoLyricWidgets = RootConstants.STANDBY_NO_LYRIC_WIDGET_NONE)
        val lyricsLines = listOf(
            preparedLine("静かな夜に"),
            preparedLine("星が降る森の中で", "在群星坠落的森林里"),
            preparedLine("そっと目を閉じて"),
        )
        val timeline = LyriconDataBridge.LyricTimelineSnapshot(
            version = 1,
            songVersion = 1,
            isTextMode = false,
            lines = emptyList(),
            currentIndex = 1,
        )

        val landW = 1280
        val landH = 590
        val cover = buildCoverBitmap()
        val overlayCoverCopy = cover.copy(Bitmap.Config.ARGB_8888, false)
        val flowArtwork = MediaFlowArtwork.prepare(overlayCoverCopy, blur = false)
        val landOverlay = createConfiguredOverlay(landW, landH, overlayCoverCopy, flowArtwork)

        fun bindAndLayout(
            overlay: StandbyOverlay,
            wPx: Int,
            hPx: Int,
            minimalMode: Boolean,
            style: com.juren233.hyperlyricsenhanced.root.mediacard.notification.AodTextStyleConfig,
            title: String = "Gymnopédie No. 1",
            artist: String = "Erik Satie",
            nextSong: String = "下一首：Moonlight Sonata",
            positionMs: Long = 83_000L,
            durationMs: Long = 225_000L,
        ) {
            overlay.bind(
                title = title,
                artist = artist,
                packageName = "com.example.music",
                artworkIcon = Icon.createWithBitmap(cover),
                fallbackAlbumDrawable = null,
                timeline = timeline,
                preparedLines = if (minimalMode) emptyList() else lyricsLines,
                activeIndex = if (minimalMode) -1 else 1,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = false,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
                minimalMode = minimalMode,
                playbackSnapshot = StandbyPlaybackSnapshot(positionMs = positionMs, durationMs = durationMs, playing = false),
                nextSongPreviewText = nextSong,
                prefsOverride = prefs,
            )
            overlay.minimalRhythmView?.setLevelsForPreview(floatArrayOf(0.28f, 0.78f, 0.96f, 0.58f, 0.36f))
            overlay.hostContainer.layoutParams = FrameLayout.LayoutParams(wPx, hPx)
            val ws = View.MeasureSpec.makeMeasureSpec(wPx, View.MeasureSpec.EXACTLY)
            val hs = View.MeasureSpec.makeMeasureSpec(hPx, View.MeasureSpec.EXACTLY)
            overlay.hostContainer.measure(ws, hs)
            overlay.hostContainer.layout(0, 0, wPx, hPx)
            shadowOf(Looper.getMainLooper()).idle()
            overlay.hostContainer.measure(ws, hs)
            overlay.hostContainer.layout(0, 0, wPx, hPx)
            overlay.minimalRhythmView?.setLevelsForPreview(floatArrayOf(0.28f, 0.78f, 0.96f, 0.58f, 0.36f))
        }

        // 1. 横屏稳态全开：验证 6dp 进度条、右上大时钟顶 ink 对齐封面顶边、底部组下沿对齐封面底边
        bindAndLayout(landOverlay, landW, landH, minimalMode = true, style = styleAll)
        val density = landOverlay.root.resources.displayMetrics.density
        assertEquals(6f * density, landOverlay.minimalProgressView!!.trackView.height.toFloat(), 1.0f)
        assertEquals(
            StandbyNoLyricPolicy.MINIMAL_BIG_CLOCK_TEXT_SIZE_LANDSCAPE_SP * landOverlay.root.resources.displayMetrics.scaledDensity,
            landOverlay.minimalClockTimeView!!.textSize,
            1.0f,
        )
        val fullTel = landOverlay.snapshotMinimalTransitionForTest()
        assertFalse("landscape expected", fullTel.isPortrait)
        assertTrue(
            "clock top ink (${fullTel.clockVisibleTopInk}) should align cover top (${fullTel.coverTopInContent})",
            abs(fullTel.clockVisibleTopInk - fullTel.coverTopInContent) <= 2.5f,
        )
        assertTrue(
            "last bottom (${fullTel.lastVisibleBottomInContent}) should align cover bottom (${fullTel.coverBottomInContent})",
            abs(fullTel.lastVisibleBottomInContent - fullTel.coverBottomInContent) <= 2.5f,
        )
        assertTrue(
            "clock group bottom (${fullTel.clockBottomInPanel}) < bottom group top (${fullTel.bottomGroupTopInPanel})",
            fullTel.clockBottomInPanel < fullTel.bottomGroupTopInPanel,
        )
        assertEquals(landOverlay.minimalDateView!!.right, landOverlay.minimalNotificationIconsView!!.right)
        val landFullPng = captureView(landOverlay.root, landW, landH, File(outDir, "runtime_B_landscape_full.png"))
        assertTrue(landFullPng.length() > 10_000L)

        // 单条通知、带秒时钟、较长下一首，按实际 1568×705 横屏比例检查。
        val single = createConfiguredOverlay(1568, 705, cover, flowArtwork)
        val icons = requireNotNull(single.minimalNotificationIconsView)
        icons.snapshotProviderForTest = {
            val batch = mockNotificationSnapshot()
            batch.copy(icons = batch.icons.take(1), overflowCount = 0)
        }
        bindAndLayout(single, 1568, 705, true, styleAll.copy(standbyClockShowSeconds = true),
            title = "Floating Flowers", artist = "RUMTUM", nextSong = "下一首：天外来物 – 薛之谦",
            positionMs = 166000L, durationMs = 174000L)
        val date = requireNotNull(single.minimalDateView)
        assertTrue(icons.hasAnyIcons)
        assertEquals(date.right, icons.right)
        val bar = requireNotNull(single.minimalProgressView)
        assertEquals(View.VISIBLE, bar.nextView.visibility)
        assertTrue(bar.elapsedView.right < bar.nextView.left && bar.nextView.right < bar.durationView.left)
        assertEquals(bar.width / 2f, bar.nextView.left + bar.nextView.width / 2f, 1f)
        captureView(single.root, 1568, 705, File(outDir, "single_icon_clock.png"))
        single.release()

        // 2. 长标题无下一首
        bindAndLayout(
            landOverlay,
            landW,
            landH,
            minimalMode = true,
            style = styleAll,
            title = "Clair de Lune (Suite Bergamasque, L. 75 - III. Andante très expressif)",
            artist = "Claude Debussy · Orchestre Symphonique",
            nextSong = "",
        )
        val longTel = landOverlay.snapshotMinimalTransitionForTest()
        assertTrue(
            "long-title no-next bottom (${longTel.lastVisibleBottomInContent}) aligns cover bottom (${longTel.coverBottomInContent})",
            abs(longTel.lastVisibleBottomInContent - longTel.coverBottomInContent) <= 2.5f,
        )
        captureView(landOverlay.root, landW, landH, File(outDir, "runtime_B_landscape_long_title.png"))

        // 3. 全部关闭无下一首（底部组仅歌名歌手，仍紧贴封面底边）
        bindAndLayout(landOverlay, landW, landH, minimalMode = true, style = styleOff, nextSong = "")
        val offTel = landOverlay.snapshotMinimalTransitionForTest()
        assertTrue(
            "all-off bottom (${offTel.lastVisibleBottomInContent}) aligns cover bottom (${offTel.coverBottomInContent})",
            abs(offTel.lastVisibleBottomInContent - offTel.coverBottomInContent) <= 2.5f,
        )
        captureView(landOverlay.root, landW, landH, File(outDir, "runtime_B_landscape_all_off.png"))

        // 4. 短进度 / 满进度裁切核查（0%, 1.5%, 50%, 100%）
        val progStrip = Bitmap.createBitmap(landW, 200 * 4, Bitmap.Config.ARGB_8888)
        val progCanvas = Canvas(progStrip)
        val progCases = listOf(0L to 225_000L, 3_375L to 225_000L, 112_500L to 225_000L, 225_000L to 225_000L)
        progCases.forEachIndexed { idx, (pos, dur) ->
            bindAndLayout(landOverlay, landW, landH, minimalMode = true, style = styleAll, positionMs = pos, durationMs = dur)
            val fullBmp = drawToBitmap(landOverlay.root, landW, landH)
            val cropY = (landH - 210).coerceAtLeast(0)
            val cropH = 200.coerceAtMost(landH - cropY)
            progCanvas.drawBitmap(fullBmp, android.graphics.Rect(0, cropY, landW, cropY + cropH), android.graphics.Rect(0, idx * 200, landW, idx * 200 + cropH), null)
            fullBmp.recycle()
        }
        FileOutputStream(File(outDir, "runtime_B_landscape_progress_short_full.png")).use {
            progStrip.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        progStrip.recycle()

        // 5. 动态封面（fullHeightFraction = 1f）安全区沿用有词区
        bindAndLayout(landOverlay, landW, landH, minimalMode = true, style = styleAll)
        landOverlay.setCoverAspectRatioForTest(0.75f)
        val wsLand = View.MeasureSpec.makeMeasureSpec(landW, View.MeasureSpec.EXACTLY)
        val hsLand = View.MeasureSpec.makeMeasureSpec(landH, View.MeasureSpec.EXACTLY)
        landOverlay.hostContainer.measure(wsLand, hsLand)
        landOverlay.hostContainer.layout(0, 0, landW, landH)
        landOverlay.minimalRhythmView?.setLevelsForPreview(floatArrayOf(0.28f, 0.78f, 0.96f, 0.58f, 0.36f))
        captureView(landOverlay.root, landW, landH, File(outDir, "runtime_B_landscape_dynamic_cover.png"))

        // 6. 短屏（960×400 @ 2x）：零重叠验证
        landOverlay.setCoverAspectRatioForTest(1f)
        bindAndLayout(landOverlay, 960, 400, minimalMode = true, style = styleAll)
        val shortTel = landOverlay.snapshotMinimalTransitionForTest()
        assertTrue(
            "short screen clock bottom (${shortTel.clockBottomInPanel}) must not overlap bottom group top (${shortTel.bottomGroupTopInPanel})",
            shortTel.clockBottomInPanel <= shortTel.bottomGroupTopInPanel + 1f,
        )
        captureView(landOverlay.root, 960, 400, File(outDir, "runtime_B_landscape_short_screen.png"))

        // 7. 完整 60fps 正向 / 反向 / 中途快速反转序列与 CSV 遥测（420ms -> 26 帧）
        bindAndLayout(landOverlay, landW, landH, minimalMode = false, style = styleAll)
        // 先准备最小态内容与布局，验证单一可见实例贯穿全程、无双影、无空档、反转无瞬跳
        landOverlay.minimalClockTimeView.visibility = View.VISIBLE
        landOverlay.minimalClockTimeView.text = landOverlay.clockTimeView.text
        landOverlay.minimalDateView?.visibility = View.VISIBLE
        landOverlay.minimalDateView?.text = landOverlay.clockExtraView.text
        landOverlay.minimalTitleView?.visibility = View.VISIBLE
        landOverlay.minimalTitleView?.text = landOverlay.titleView.text
        landOverlay.minimalArtistView?.visibility = View.VISIBLE
        landOverlay.minimalArtistView?.text = landOverlay.artistView.text
        landOverlay.minimalNotificationIconsView?.setActive(true)
        landOverlay.minimalNotificationIconsView?.visibility = View.VISIBLE
        landOverlay.minimalRhythmView?.visibility = View.VISIBLE
        landOverlay.minimalRhythmView?.setLevelsForPreview(floatArrayOf(0.28f, 0.78f, 0.96f, 0.58f, 0.36f))
        landOverlay.minimalProgressView?.visibility = View.VISIBLE
        landOverlay.minimalProgressView?.update(true, StandbyPlaybackSnapshot(83_000L, 225_000L, false))
        landOverlay.minimalProgressView?.nextView?.visibility = View.VISIBLE
        landOverlay.minimalProgressView?.nextView?.text = "下一首：Moonlight Sonata"
        landOverlay.minimalContainer?.visibility = View.VISIBLE
        landOverlay.syncMinimalWidgetMargins()
        landOverlay.hostContainer.measure(wsLand, hsLand)
        landOverlay.hostContainer.layout(0, 0, landW, landH)

        val frameCount = 26 // 0..25 @ ~60fps (420ms)
        val forwardDir = File(outDir, "frames_forward").apply { deleteRecursively(); mkdirs() }
        val reverseDir = File(outDir, "frames_reverse").apply { deleteRecursively(); mkdirs() }
        val fastRevDir = File(outDir, "frames_fast_reversal").apply { deleteRecursively(); mkdirs() }

        val forwardTel = exportSequence(landOverlay, landW, landH, forwardDir, File(outDir, "transition_telemetry_forward.csv")) { i ->
            (i.toFloat() / (frameCount - 1).toFloat()) to (i * (StandbyNoLyricPolicy.TRANSITION_DURATION_MS / (frameCount - 1f)))
        }
        val reverseTel = exportSequence(landOverlay, landW, landH, reverseDir, File(outDir, "transition_telemetry_reverse.csv")) { i ->
            (1f - i.toFloat() / (frameCount - 1).toFloat()) to (i * (StandbyNoLyricPolicy.TRANSITION_DURATION_MS / (frameCount - 1f)))
        }
        // 中途快速反转：0 -> 0.48 -> 0（第 12 帧原地掉头，验证零跳变）
        val revPivot = 12
        val fastRevTel = exportSequence(landOverlay, landW, landH, fastRevDir, File(outDir, "transition_telemetry_fast_reversal.csv")) { i ->
            val p = if (i <= revPivot) {
                i.toFloat() / (frameCount - 1).toFloat()
            } else {
                val pivotP = revPivot.toFloat() / (frameCount - 1).toFloat()
                pivotP * (1f - (i - revPivot).toFloat() / revPivot.toFloat())
            }
            p to (i * 16.67f)
        }

        // 严格断言：无双影、无空档、时钟右上锚点单调移动、歌名/歌手左基线连续、快速反转无瞬跳
        forwardTel.forEachIndexed { i, t ->
            assertEquals("fwd frame $i single owner clock alpha", 1f, t.clockAlpha, 0.001f)
            assertEquals("fwd frame $i single owner title alpha", 1f, t.titleAlpha, 0.001f)
            assertEquals("fwd frame $i single owner artist alpha", 1f, t.artistAlpha, 0.001f)
            if (i > 0) {
                assertEquals("fwd frame $i no normal header ghost", 0f, t.normalHeaderAlpha, 0.001f)
                assertTrue("fwd frame $i monotonic morphFactor", t.morphFactor >= forwardTel[i - 1].morphFactor - 0.0001f)
                if (i == 1) {
                    val expectedStartScale = landOverlay.clockTimeView.textSize / landOverlay.minimalClockTimeView!!.textSize
                    assertEquals("fwd frame 1 start scale matches normal clock size", expectedStartScale, t.clockScale, 0.01f)
                } else {
                    assertTrue("fwd frame $i monotonic clockScale", t.clockScale >= forwardTel[i - 1].clockScale - 0.0001f)
                }
            } else {
                assertEquals("fwd frame 0 normal header owns", 1f, t.normalHeaderAlpha, 0.001f)
            }
        }
        // 验证 p=0 -> p=frame1（手交棒瞬间）零位置跳跃
        assertTrue(
            "clock top ink handoff jump: ${forwardTel[0].clockVisibleTopInk} -> ${forwardTel[1].clockVisibleTopInk}",
            abs(forwardTel[1].clockVisibleTopInk - forwardTel[0].clockVisibleTopInk) < 3.0f,
        )
        assertTrue(
            "clock right ink handoff jump: ${forwardTel[0].clockVisibleRightInk} -> ${forwardTel[1].clockVisibleRightInk}",
            abs(forwardTel[1].clockVisibleRightInk - forwardTel[0].clockVisibleRightInk) < 3.0f,
        )
        assertTrue(
            "title baseline handoff jump: ${forwardTel[0].titleVisibleBaseline} -> ${forwardTel[1].titleVisibleBaseline}",
            abs(forwardTel[1].titleVisibleBaseline - forwardTel[0].titleVisibleBaseline) < 3.0f,
        )
        // 验证反向对称
        assertEquals(1f, reverseTel.last().normalHeaderAlpha, 0.001f)
        assertEquals(0f, reverseTel.first().normalHeaderAlpha, 0.001f)
        // 验证中途反转相邻帧连续无瞬跳
        val beforeRev = fastRevTel[revPivot]
        val afterRev = fastRevTel[revPivot + 1]
        assertTrue(
            "fast reversal clock jump: ${beforeRev.clockVisibleTopInk} -> ${afterRev.clockVisibleTopInk}",
            abs(afterRev.clockVisibleTopInk - beforeRev.clockVisibleTopInk) < 12.0f,
        )
        assertTrue(
            "fast reversal title jump: ${beforeRev.titleVisibleBaseline} -> ${afterRev.titleVisibleBaseline}",
            abs(afterRev.titleVisibleBaseline - beforeRev.titleVisibleBaseline) < 16.0f,
        )

        // 输出关键帧拼接图（p=0, 0.2, 0.4, 0.6, 0.8, 1.0）
        val keyIndices = listOf(0, 5, 10, 15, 20, 25)
        val stripBmp = Bitmap.createBitmap(landW, landH * keyIndices.size, Bitmap.Config.ARGB_8888)
        val stripCanvas = Canvas(stripBmp)
        keyIndices.forEachIndexed { row, idx ->
            val frameBmp = android.graphics.BitmapFactory.decodeFile(File(forwardDir, "frame_%02d.png".format(idx)).absolutePath)
            stripCanvas.drawBitmap(frameBmp, 0f, (row * landH).toFloat(), null)
            frameBmp.recycle()
        }
        FileOutputStream(File(outDir, "runtime_B_transition_keyframes_landscape.png")).use {
            stripBmp.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        stripBmp.recycle()
        landOverlay.release()

        // 8. 独立初始竖屏渲染图
        val portW = 786
        val portH = 1704
        val coverP = buildCoverBitmap()
        val flowP = MediaFlowArtwork.prepare(coverP, blur = false)
        val portOverlay = createConfiguredOverlay(portW, portH, coverP, flowP)
        portOverlay.bind(
            title = "Gymnopédie No. 1",
            artist = "Erik Satie",
            packageName = "com.example.music",
            artworkIcon = Icon.createWithBitmap(coverP),
            fallbackAlbumDrawable = null,
            timeline = timeline,
            preparedLines = emptyList(),
            activeIndex = -1,
            style = styleAll,
            simplifyTraditional = false,
            removeCjkSpaces = false,
            playing = false,
            aodActive = true,
            mainTypeface = null,
            secondaryTypeface = null,
            minimalMode = true,
            playbackSnapshot = StandbyPlaybackSnapshot(83_000L, 225_000L, false),
            nextSongPreviewText = "下一首：Moonlight Sonata",
            prefsOverride = prefs,
        )
        layoutHost(portOverlay, portW, portH, settle = true)
        portOverlay.minimalRhythmView?.setLevelsForPreview(floatArrayOf(0.28f, 0.78f, 0.96f, 0.58f, 0.36f))
        assertEquals(
            StandbyNoLyricPolicy.MINIMAL_BIG_CLOCK_TEXT_SIZE_PORTRAIT_SP * portOverlay.root.resources.displayMetrics.scaledDensity,
            portOverlay.minimalClockTimeView!!.textSize,
            1.0f,
        )
        // 竖屏方案 A：通知图标位于日期右侧同一行
        assertTrue(portOverlay.minimalNotificationIconsView!!.left >= portOverlay.minimalDateView!!.right)
        assertTrue(portOverlay.minimalDateView!!.bottom <= portOverlay.minimalClockTimeView!!.top)
        captureView(portOverlay.root, portW, portH, File(outDir, "runtime_B_portrait_full.png"))
        portOverlay.release()
    }

    @Test
    fun `portrait no-lyric to lyric clock morph stays inside rightPanel with monotonic left ink and zero handoff jump`() {
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("proposal_b_portrait_clock_morph", Context.MODE_PRIVATE)
        prefs.edit(commit = true) {
            clear()
            putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STYLE, RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY)
            putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_MODE, RootConstants.STANDBY_CLOCK_MODE_24H)
            putInt(
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_EXTRA_FLAGS,
                RootConstants.STANDBY_CLOCK_EXTRA_MONTH_DAY or RootConstants.STANDBY_CLOCK_EXTRA_WEEKDAY,
            )
            putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_STYLE, RootConstants.STANDBY_NO_LYRIC_STYLE_MINIMAL)
            putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_WIDGETS, StandbyNoLyricPolicy.ALL_WIDGET_FLAGS)
        }
        val styleAll = lockScreenAodTextStyle(prefs)
        val lyricsLines = listOf(
            preparedLine("静かな夜に"),
            preparedLine("星が降る森の中で", "在群星坠落的森林里"),
        )
        val timeline = LyriconDataBridge.LyricTimelineSnapshot(
            version = 1,
            songVersion = 1,
            isTextMode = false,
            lines = emptyList(),
            currentIndex = 0,
        )
        val cover = buildCoverBitmap()
        val flowArtwork = MediaFlowArtwork.prepare(cover, blur = false)
        val portW = 786
        val portH = 1704
        val overlay = createConfiguredOverlay(portW, portH, cover, flowArtwork)
        overlay.bind(
            title = "Gymnopédie No. 1",
            artist = "Erik Satie",
            packageName = "com.example.music",
            artworkIcon = Icon.createWithBitmap(cover),
            fallbackAlbumDrawable = null,
            timeline = timeline,
            preparedLines = lyricsLines,
            activeIndex = 0,
            style = styleAll,
            simplifyTraditional = false,
            removeCjkSpaces = false,
            playing = false,
            aodActive = true,
            mainTypeface = null,
            secondaryTypeface = null,
            minimalMode = true,
            playbackSnapshot = StandbyPlaybackSnapshot(83_000L, 225_000L, false),
            nextSongPreviewText = "下一首：Moonlight Sonata",
            prefsOverride = prefs,
        )
        val ws = View.MeasureSpec.makeMeasureSpec(portW, View.MeasureSpec.EXACTLY)
        val hs = View.MeasureSpec.makeMeasureSpec(portH, View.MeasureSpec.EXACTLY)
        overlay.hostContainer.layoutParams = FrameLayout.LayoutParams(portW, portH)
        overlay.hostContainer.measure(ws, hs)
        overlay.hostContainer.layout(0, 0, portW, portH)
        shadowOf(Looper.getMainLooper()).idle()
        overlay.hostContainer.measure(ws, hs)
        overlay.hostContainer.layout(0, 0, portW, portH)

        val panelRightInContent = overlay.rightPanel.left + overlay.rightPanel.width.toFloat()
        val forwardSamples = listOf(1.0f, 0.8f, 0.6f, 0.4f, 0.2f, 0.05f, 0.0f)

        fun assertClockBoundsAndContinuity(samples: List<Float>, direction: String): List<Float> {
            val leftInks = ArrayList<Float>(samples.size)
            for (p in samples) {
                overlay.applyMinimalTransitionFrame(p)
                val tel = overlay.snapshotMinimalTransitionForTest()
                assertTrue("$direction portrait expected at p=$p", tel.isPortrait)
                val frame = StandbyNoLyricPolicy.evaluateTransitionFrame(p, density = overlay.root.resources.displayMetrics.density)
                val activeClock = if (frame.sharedElementOwnedByMinimal) overlay.minimalClockTimeView!! else overlay.clockTimeView
                val layout = requireNotNull(activeClock.layout)
                val inkRightLocal = activeClock.paddingLeft + layout.getLineRight(0)
                val activeLeftInContent = tel.clockVisibleRightInk
                val inkLeftLocal = activeClock.paddingLeft + layout.getLineLeft(0)
                val scaledWidth = (inkRightLocal - inkLeftLocal) * tel.clockScale
                val visibleRightEdge = activeLeftInContent + scaledWidth
                assertTrue(
                    "$direction p=$p clock right edge ($visibleRightEdge) exceeded rightPanel right ($panelRightInContent)",
                    visibleRightEdge <= panelRightInContent + 2f,
                )
                leftInks += activeLeftInContent
            }
            val totalTravel = abs(leftInks.last() - leftInks.first())
            val maxAllowedStep = maxOf(40f, totalTravel * 0.45f)
            for (i in 1 until leftInks.size) {
                val delta = abs(leftInks[i] - leftInks[i - 1])
                assertTrue(
                    "$direction step $i (${samples[i - 1]}->${samples[i]}) jumped by $delta px (max=$maxAllowedStep): $leftInks",
                    delta <= maxAllowedStep,
                )
            }
            val startX = leftInks.first()
            val endX = leftInks.last()
            if (endX >= startX) {
                for (i in 1 until leftInks.size) {
                    assertTrue("$direction expected monotonic non-decreasing left ink: $leftInks", leftInks[i] >= leftInks[i - 1] - 0.5f)
                }
            } else {
                for (i in 1 until leftInks.size) {
                    assertTrue("$direction expected monotonic non-increasing left ink: $leftInks", leftInks[i] <= leftInks[i - 1] + 0.5f)
                }
            }
            return leftInks
        }

        val toLyricInks = assertClockBoundsAndContinuity(forwardSamples, "noLyric->lyric")
        // p = 0.05 -> 0.0 交接瞬间必须近乎零跳变
        assertTrue(
            "Handoff jump at p=0.05->0.0 too large: ${abs(toLyricInks[toLyricInks.size - 1] - toLyricInks[toLyricInks.size - 2])}",
            abs(toLyricInks[toLyricInks.size - 1] - toLyricInks[toLyricInks.size - 2]) <= 4f,
        )
        // 反向（lyric->noLyric）同样单调且不越界
        val toMinimalInks = assertClockBoundsAndContinuity(forwardSamples.reversed(), "lyric->noLyric")
        assertEquals(toLyricInks.first(), toMinimalInks.last(), 1f)
        assertEquals(toLyricInks.last(), toMinimalInks.first(), 1f)
        overlay.release()
    }

    @Test
    fun `verify cover and right panel stay consistent across initial portrait bidirectional rotation and fast reversal`() {
        val outDir = File("build/standby-proposal-b-runtime").apply { mkdirs() }
        val prefs = RuntimeEnvironment.getApplication().getSharedPreferences("proposal_b_rot_consistency", Context.MODE_PRIVATE)
        prefs.edit(commit = true) {
            clear()
            putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STYLE, RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY)
            putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_MODE, RootConstants.STANDBY_CLOCK_MODE_24H)
            putInt(
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_EXTRA_FLAGS,
                RootConstants.STANDBY_CLOCK_EXTRA_MONTH_DAY or RootConstants.STANDBY_CLOCK_EXTRA_WEEKDAY,
            )
            putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_STYLE, RootConstants.STANDBY_NO_LYRIC_STYLE_MINIMAL)
            putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_WIDGETS, StandbyNoLyricPolicy.ALL_WIDGET_FLAGS)
        }
        val styleAll = lockScreenAodTextStyle(prefs)
        val timeline = LyriconDataBridge.LyricTimelineSnapshot(
            version = 1,
            songVersion = 1,
            isTextMode = false,
            lines = emptyList(),
            currentIndex = -1,
        )
        val portW = 786
        val portH = 1704
        val landW = 1280
        val landH = 590

        fun bindMinimal(overlay: StandbyOverlay, coverBmp: Bitmap) {
            overlay.bind(
                title = "Gymnopédie No. 1",
                artist = "Erik Satie",
                packageName = "com.example.music",
                artworkIcon = Icon.createWithBitmap(coverBmp),
                fallbackAlbumDrawable = null,
                timeline = timeline,
                preparedLines = emptyList(),
                activeIndex = -1,
                style = styleAll,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = false,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
                minimalMode = true,
                playbackSnapshot = StandbyPlaybackSnapshot(83_000L, 225_000L, false),
                nextSongPreviewText = "下一首：Moonlight Sonata",
                prefsOverride = prefs,
            )
        }

        val firstFrames = mutableMapOf<String, List<Float>>()
        fun assertFullGeometryAndEdges(tag: String, overlay: StandbyOverlay, wPx: Int, hPx: Int, saveFile: File? = null) {
            val bmp = drawToBitmap(overlay.root, wPx, hPx)
            if (saveFile != null) {
                FileOutputStream(saveFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            val density = overlay.root.resources.displayMetrics.density
            val insets = overlay.root.landscapeCutoutInsets
            val expected = StandbyAodPolicy.resolveLayoutMetrics(
                canvasWidth = wPx.toFloat(),
                canvasHeight = hPx.toFloat(),
                cutoutLeft = insets.left.toFloat(),
                cutoutRight = insets.right.toFloat(),
                density = density,
                fullHeightFraction = 0f,
                coverAspectRatio = 1f,
                cutoutTop = insets.top.toFloat(),
                cutoutBottom = insets.bottom.toFloat(),
            )
            val clock = requireNotNull(overlay.minimalClockTimeView)
            val expectedSize = StandbyNoLyricPolicy.resolveMinimalLayoutMetrics(expected.isPortraitLayout).bigClockTextSizeSp
            assertEquals("$tag clock text size", expectedSize * clock.resources.displayMetrics.scaledDensity, clock.textSize, 1f)
            val textLayout = requireNotNull(clock.layout) { "$tag clock layout invalidated after measurement" }
            assertEquals("$tag clock measured for current text", clock.textSize, textLayout.paint.textSize, 0.1f)
            assertTrue("$tag clock clipped", textLayout.height <= clock.height + 1)
            val frame = overlay.snapshotMinimalTransitionForTest()
            val anchors = listOf(
                frame.clockVisibleRightInk, frame.clockVisibleTopInk,
                frame.titleVisibleLeft, frame.titleVisibleBaseline,
                frame.artistVisibleLeft, frame.artistVisibleBaseline,
                frame.dateVisibleRight, frame.dateVisibleBaseline,
            )
            val direction = tag.substringBefore("_pass1").substringBefore("_settled")
            if (tag.endsWith("_pass1")) firstFrames[direction] = anchors
            if (tag.endsWith("_settled")) firstFrames[direction]?.forEachIndexed { i, start ->
                assertTrue("$tag invisible text anchor $i", start.isFinite())
                assertEquals("$tag text anchor $i jumped after first frame", start, anchors[i], 1f)
            }
            // 竖屏无词方案 A：静态封面与下方信息块（rightPanel 左右边）等宽
            val planAPortrait = expected.isPortraitLayout
            val expCoverW = if (planAPortrait) {
                (expected.rightPanelRight.roundToInt() - expected.rightPanelLeft.roundToInt()).coerceAtLeast(1)
            } else {
                expected.coverWidth.roundToInt().coerceAtLeast(1)
            }
            val expCoverH = if (planAPortrait) expCoverW else expected.coverSide.roundToInt().coerceAtLeast(1)
            val expPanelW = (expected.rightPanelRight.roundToInt() - expected.rightPanelLeft.roundToInt()).coerceAtLeast(1)
            val expPanelH = (expected.rightPanelBottom.roundToInt() - expected.rightPanelTop.roundToInt()).coerceAtLeast(1)

            val card = overlay.coverCard
            val effectHost = (card as ViewGroup).getChildAt(0)
            val static = overlay.staticCoverContainer
            val img = overlay.coverImageView
            val underlay = overlay.coverUnderlayView
            val rp = overlay.rightPanel
            val mc = overlay.minimalContainer!!

            // 封面整条子树 measured 与 layout 必须与最新安全区一致
            assertEquals("$tag card.w", expCoverW, card.width)
            assertEquals("$tag card.h", expCoverH, card.height)
            assertEquals("$tag card.mw", expCoverW, card.measuredWidth)
            assertEquals("$tag card.mh", expCoverH, card.measuredHeight)
            assertEquals("$tag effectHost.w", expCoverW, effectHost.width)
            assertEquals("$tag effectHost.h", expCoverH, effectHost.height)
            assertEquals("$tag static.w", expCoverW, static.width)
            assertEquals("$tag static.h", expCoverH, static.height)
            assertEquals("$tag img.w", expCoverW, img.width)
            assertEquals("$tag img.h", expCoverH, img.height)
            assertEquals("$tag img.mw", expCoverW, img.measuredWidth)
            assertEquals("$tag img.mh", expCoverH, img.measuredHeight)
            assertEquals("$tag underlay.w", expCoverW, underlay.width)
            assertEquals("$tag underlay.h", expCoverH, underlay.height)
            assertEquals("$tag underlay.mw", expCoverW, underlay.measuredWidth)
            assertEquals("$tag underlay.mh", expCoverH, underlay.measuredHeight)

            // rightPanel 与 minimalContainer measured 与 layout 必须与最新安全区一致
            assertEquals("$tag rightPanel.w", expPanelW, rp.width)
            assertEquals("$tag rightPanel.h", expPanelH, rp.height)
            assertEquals("$tag rightPanel.mw", expPanelW, rp.measuredWidth)
            assertEquals("$tag rightPanel.mh", expPanelH, rp.measuredHeight)
            assertEquals("$tag minimalContainer.w", expPanelW, mc.width)
            assertEquals("$tag minimalContainer.h", expPanelH, mc.height)
            assertEquals("$tag minimalContainer.mw", expPanelW, mc.measuredWidth)
            assertEquals("$tag minimalContainer.mh", expPanelH, mc.measuredHeight)

            // 断言四边与右下角全部铺满封面色彩（无 #1C1C1E 黑边）
            val loc = IntArray(2)
            card.getLocationInWindow(loc)
            val rootLoc = IntArray(2)
            overlay.root.getLocationInWindow(rootLoc)
            val l = (loc[0] - rootLoc[0]).coerceIn(0, bmp.width - 1)
            val t = (loc[1] - rootLoc[1]).coerceIn(0, bmp.height - 1)
            val r = (l + card.width - 1).coerceIn(l + 1, bmp.width - 1)
            val b = (t + card.height - 1).coerceIn(t + 1, bmp.height - 1)
            val midX = (l + r) / 2
            val midY = (t + b) / 2
            val samples = mapOf(
                "top" to bmp.getPixel(midX, (t + 4).coerceAtMost(b)),
                "bottom" to bmp.getPixel(midX, (b - 4).coerceAtLeast(t)),
                "left" to bmp.getPixel((l + 4).coerceAtMost(r), midY),
                "right" to bmp.getPixel((r - 4).coerceAtLeast(l), midY),
                "bottomRight" to bmp.getPixel((r - 4).coerceAtLeast(l), (b - 4).coerceAtLeast(t)),
            )
            samples.forEach { (edge, px) ->
                val maxCh = maxOf(Color.red(px), Color.green(px), Color.blue(px))
                assertTrue(
                    "$tag edge=$edge has dark border rgb=(${Color.red(px)},${Color.green(px)},${Color.blue(px)})",
                    maxCh > 60,
                )
            }
            bmp.recycle()
        }

        fun verifyDateRow(overlay: StandbyOverlay, width: Int, height: Int) {
            val icons = requireNotNull(overlay.minimalNotificationIconsView)
            val date = requireNotNull(overlay.minimalDateView)
            val reference = overlay.snapshotMinimalTransitionForTest()
            assertTrue(reference.dateVisibleBaseline.isFinite())
            val portraitRow = height > width
            if (portraitRow) {
                // 竖屏方案 A：图标在日期右侧
                assertTrue(icons.hasAnyIcons && icons.left >= date.right && icons.top < date.bottom && date.top < icons.bottom)
            } else {
                assertTrue(icons.hasAnyIcons && date.bottom <= icons.top)
            }
            for (snapshot in listOf(StandbyNotificationHooker.LiveNotificationIconsSnapshot.EMPTY, mockNotificationSnapshot())) {
                icons.snapshotProviderForTest = { snapshot }
                icons.refreshIcons()
                layoutHost(overlay, width, height, settle = false)
                assertEquals(snapshot.icons.isNotEmpty(), icons.hasAnyIcons)
                val frame = overlay.snapshotMinimalTransitionForTest()
                assertEquals("date y at width=$width", reference.dateVisibleBaseline, frame.dateVisibleBaseline, 0.1f)
                assertEquals("date x at width=$width", reference.dateVisibleRight, frame.dateVisibleRight, 0.1f)
                assertEquals("clock y at width=$width", reference.clockVisibleTopInk, frame.clockVisibleTopInk, 0.1f)
                assertEquals("clock x at width=$width", reference.clockVisibleRightInk, frame.clockVisibleRightInk, 0.1f)
            }
        }

        // 场景 A：独立初始竖屏（首帧 + 稳态）
        val coverA = buildCoverBitmap()
        val overlayA = createConfiguredOverlay(portW, portH, coverA, MediaFlowArtwork.prepare(coverA, blur = false))
        bindMinimal(overlayA, coverA)
        layoutHost(overlayA, portW, portH, settle = false)
        assertFullGeometryAndEdges("initial_portrait_pass1", overlayA, portW, portH)
        layoutHost(overlayA, portW, portH, settle = true)
        assertFullGeometryAndEdges("initial_portrait_settled", overlayA, portW, portH, File(outDir, "verify_B_initial_portrait.png"))
        verifyDateRow(overlayA, portW, portH)
        overlayA.release()

        // 场景 B：横 → 竖 → 横（双向旋转 + 快速反转，每步验证首帧 + 稳态）
        val coverB = buildCoverBitmap()
        val overlayB = createConfiguredOverlay(landW, landH, coverB, MediaFlowArtwork.prepare(coverB, blur = false))
        bindMinimal(overlayB, coverB)
        layoutHost(overlayB, landW, landH, settle = true)
        assertFullGeometryAndEdges("rot_land_initial", overlayB, landW, landH)
        verifyDateRow(overlayB, landW, landH)

        layoutHost(overlayB, portW, portH, settle = false)
        assertFullGeometryAndEdges("rot_land_to_port_pass1", overlayB, portW, portH)
        layoutHost(overlayB, portW, portH, settle = true)
        assertFullGeometryAndEdges("rot_land_to_port_settled", overlayB, portW, portH, File(outDir, "verify_B_attached_rotated_portrait.png"))

        layoutHost(overlayB, landW, landH, settle = false)
        assertFullGeometryAndEdges("rot_port_to_land_pass1", overlayB, landW, landH)
        layoutHost(overlayB, landW, landH, settle = true)
        assertFullGeometryAndEdges("rot_port_to_land_settled", overlayB, landW, landH)

        // 快速反转：横 → 竖（不 idle）→ 横（首帧）→ 竖（稳态）
        layoutHost(overlayB, portW, portH, settle = false)
        assertFullGeometryAndEdges("fast_rev_port_1", overlayB, portW, portH)
        layoutHost(overlayB, landW, landH, settle = false)
        assertFullGeometryAndEdges("fast_rev_land_1", overlayB, landW, landH)
        layoutHost(overlayB, portW, portH, settle = true)
        assertFullGeometryAndEdges("fast_rev_port_settled", overlayB, portW, portH)
        overlayB.release()

        // 场景 C：独立初始竖屏 → 横屏（首帧 + 稳态）
        val coverC = buildCoverBitmap()
        val overlayC = createConfiguredOverlay(portW, portH, coverC, MediaFlowArtwork.prepare(coverC, blur = false))
        bindMinimal(overlayC, coverC)
        layoutHost(overlayC, portW, portH, settle = true)
        assertFullGeometryAndEdges("indep_port_initial", overlayC, portW, portH)
        layoutHost(overlayC, landW, landH, settle = false)
        assertFullGeometryAndEdges("indep_port_to_land_pass1", overlayC, landW, landH)
        layoutHost(overlayC, landW, landH, settle = true)
        assertFullGeometryAndEdges("indep_port_to_land_settled", overlayC, landW, landH)
        overlayC.release()
    }

    private fun exportSequence(
        overlay: StandbyOverlay,
        wPx: Int,
        hPx: Int,
        frameDir: File,
        csvFile: File,
        step: (Int) -> Pair<Float, Float>,
    ): List<StandbyOverlay.MinimalTransitionTelemetry> {
        val list = mutableListOf<StandbyOverlay.MinimalTransitionTelemetry>()
        val sb = StringBuilder()
        sb.appendLine(
            "frame,time_ms,progress,morph_factor,normal_header_alpha,lyrics_alpha,extras_alpha," +
                "clock_alpha,clock_top_ink,clock_right_ink,clock_scale," +
                "title_alpha,title_left,title_baseline,title_scale," +
                "artist_alpha,artist_left,artist_baseline,artist_scale," +
                "date_alpha,date_right,date_baseline," +
                "last_bottom,cover_top,cover_bottom,top_margin_diff,bottom_margin_diff",
        )
        for (i in 0..25) {
            val (p, ms) = step(i)
            overlay.applyMinimalTransitionFrame(p)
            val t = overlay.snapshotMinimalTransitionForTest()
            list += t
            val topDiff = t.clockVisibleTopInk - t.coverTopInContent
            val botDiff = t.lastVisibleBottomInContent - t.coverBottomInContent
            sb.appendLine(
                "%d,%.2f,%.4f,%.4f,%.3f,%.3f,%.3f,%.3f,%.2f,%.2f,%.4f,%.3f,%.2f,%.2f,%.4f,%.3f,%.2f,%.2f,%.4f,%.3f,%.2f,%.2f,%.2f,%.2f,%.2f,%.2f,%.2f".format(
                    Locale.US,
                    i, ms, t.progress, t.morphFactor, t.normalHeaderAlpha, t.lyricsAlpha, t.extrasAlpha,
                    t.clockAlpha, t.clockVisibleTopInk, t.clockVisibleRightInk, t.clockScale,
                    t.titleAlpha, t.titleVisibleLeft, t.titleVisibleBaseline, t.titleScale,
                    t.artistAlpha, t.artistVisibleLeft, t.artistVisibleBaseline, t.artistScale,
                    t.dateAlpha, t.dateVisibleRight, t.dateVisibleBaseline,
                    t.lastVisibleBottomInContent, t.coverTopInContent, t.coverBottomInContent, topDiff, botDiff,
                ),
            )
            val bmp = drawToBitmap(overlay.root, wPx, hPx)
            FileOutputStream(File(frameDir, "frame_%02d.png".format(i))).use {
                bmp.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            bmp.recycle()
        }
        csvFile.writeText(sb.toString())
        return list
    }

    private fun createConfiguredOverlay(
        wPx: Int,
        hPx: Int,
        coverBmp: Bitmap,
        flowArt: MediaFlowArtwork?,
    ): StandbyOverlay {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val host = FrameLayout(activity)
        activity.setContentView(host, FrameLayout.LayoutParams(wPx, hPx))
        val overlay = NotificationMediaAodLyricHooker.createStandbyOverlay(host, activity)
        overlay.clockMillisProviderForTest = { 1_703_052_780_000L }
        overlay.is24HourFormatOverrideForTest = true
        overlay.localeOverrideForTest = Locale.SIMPLIFIED_CHINESE
        overlay.timeZoneOverrideForTest = TimeZone.getTimeZone("Asia/Shanghai")
        overlay.minimalNotificationIconsView?.snapshotProviderForTest = { mockNotificationSnapshot() }
        overlay.minimalRhythmView?.externalRhythmOverrideForTest = {}
        overlay.commitArtworkForTest(coverBmp.copy(Bitmap.Config.ARGB_8888, false), flowArt)
        return overlay
    }

    private fun layoutHost(overlay: StandbyOverlay, wPx: Int, hPx: Int, settle: Boolean) {
        val ws = View.MeasureSpec.makeMeasureSpec(wPx, View.MeasureSpec.EXACTLY)
        val hs = View.MeasureSpec.makeMeasureSpec(hPx, View.MeasureSpec.EXACTLY)
        val host = overlay.hostContainer
        host.layoutParams = FrameLayout.LayoutParams(wPx, hPx)
        host.measure(ws, hs)
        host.layout(0, 0, wPx, hPx)
        if (settle) {
            shadowOf(Looper.getMainLooper()).idle()
            host.measure(ws, hs)
            host.layout(0, 0, wPx, hPx)
            shadowOf(Looper.getMainLooper()).idle()
        }
        overlay.minimalRhythmView?.setLevelsForPreview(floatArrayOf(0.28f, 0.78f, 0.96f, 0.58f, 0.36f))
    }

    private fun mockNotificationSnapshot(): StandbyNotificationHooker.LiveNotificationIconsSnapshot =
        StandbyNotificationHooker.LiveNotificationIconsSnapshot(
            icons = listOf(
                StandbyNotificationHooker.LiveNotificationIcon("k1", "pkg.a", 100L, ColorDrawable(Color.WHITE)),
                StandbyNotificationHooker.LiveNotificationIcon("k2", "pkg.b", 90L, ColorDrawable(Color.WHITE)),
                StandbyNotificationHooker.LiveNotificationIcon("k3", "pkg.c", 80L, ColorDrawable(Color.WHITE)),
            ),
            overflowCount = 1,
            sourceAvailable = true,
        )

    private fun preparedLine(main: String, translation: String = ""): StandbyPreparedLine =
        StandbyPreparedLine(
            sourceLine = null,
            content = AodLyricContent(
                main = main,
                translation = translation,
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
                nextAlignment = AodLyricAlignment.LEFT,
            ),
            isInterlude = false,
            isNextSongPreview = false,
        )

    private fun drawToBitmap(view: View, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.BLACK)
        view.draw(c)
        return bmp
    }

    private fun captureView(view: View, w: Int, h: Int, out: File): File {
        val bmp = drawToBitmap(view, w, h)
        FileOutputStream(out).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        return out
    }

    private fun buildCoverBitmap(): Bitmap {
        val size = 512
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, size.toFloat(), size.toFloat(),
                intArrayOf(0xFF1A2952.toInt(), 0xFF3E4E88.toInt(), 0xFF7B6AA6.toInt(), 0xFFD99A8E.toInt()),
                floatArrayOf(0f, 0.35f, 0.68f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), bg)
        val moon = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                size * 0.3f, size * 0.18f, size * 0.7f, size * 0.62f,
                0xFFFDF3DF.toInt(), 0xFFE9C3B0.toInt(), Shader.TileMode.CLAMP,
            )
        }
        canvas.drawCircle(size * 0.5f, size * 0.42f, size * 0.2f, moon)
        canvas.drawRect(RectF(0f, size * 0.66f, size.toFloat(), size.toFloat()), Paint().apply { color = 0x55182240 })
        return bmp
    }
}
