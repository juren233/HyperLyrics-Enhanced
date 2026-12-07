/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performClick
import androidx.core.content.edit
import androidx.core.graphics.createBitmap
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.common.media.NowPlayingSnapshot
import com.juren233.hyperlyricsenhanced.root.mediacard.background.AppleLyricsFlowRenderer
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.background.MediaMonetPalette
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.background.NotificationMediaBackgroundRenderer
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.WindowScreenshot
import com.juren233.hyperlyricsenhanced.ui.navigation.LocalNavigator
import com.juren233.hyperlyricsenhanced.ui.navigation.Navigator
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.LocalNowPlayingOverride
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.NowPlayingOverride
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h800dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MediaCardPreviewPerfTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private var controller: ActivityController<ComponentActivity>? = null

    @After
    fun tearDown() {
        MediaCardPreviewArt.onPaletteExtractedForTest = null
        AppleLyricsFlowRenderer.onLifecycleForTest = null
        onPreviewClockFrameForTest = null
        compose.mainClock.autoAdvance = true
        ShadowChoreographer.setPaused(false)
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
    }

    private fun refMix(a: Float, b: Float, t: Float) = a + (b - a) * t

    private fun refSmoothstep(e0: Float, e1: Float, x: Float): Float {
        val t = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun refRandom(x: Float, y: Float): Float {
        val value = sin(x * 12.9898f + y * 78.233f) * 43758.5453123f
        return value - floor(value)
    }

    private fun refNoise(x: Float, y: Float): Float {
        val ix = floor(x)
        val iy = floor(y)
        val fx = x - ix
        val fy = y - iy
        val a = refRandom(ix, iy)
        val b = refRandom(ix + 1f, iy)
        val c = refRandom(ix, iy + 1f)
        val d = refRandom(ix + 1f, iy + 1f)
        val ux = fx * fx * (3f - 2f * fx)
        val uy = fy * fy * (3f - 2f * fy)
        return refMix(a, b, ux) + (c - a) * uy * (1f - ux) + (d - b) * ux * uy
    }

    private fun refRgb2hsv(r: Float, g: Float, b: Float): FloatArray {
        val gb = g >= b
        val px = if (gb) g else b
        val py = if (gb) b else g
        val pz = if (gb) 0f else -1f
        val pw = if (gb) -1f / 3f else 2f / 3f
        val rx = r >= px
        val qx = if (rx) r else px
        val qz = if (rx) pz else pw
        val qw = if (rx) px else r
        val d = qx - min(qw, py)
        return floatArrayOf(abs(qz + (qw - py) / (6f * d + 1e-10f)), d / (qx + 1e-10f), qx)
    }

    private fun refHsv2rgb(h: Float, s: Float, v: Float): FloatArray {
        fun ch(offset: Float): Float {
            val k = h + offset
            val p = abs((k - floor(k)) * 6f - 3f)
            return refMix(1f, (p - 1f).coerceIn(0f, 1f), s) * v
        }
        return floatArrayOf(ch(1f), ch(2f / 3f), ch(1f / 3f))
    }

    private fun referenceNativeFlowRender(
        width: Int,
        height: Int,
        mainColor: Int,
        background: Int,
        seconds: Float,
    ): IntArray {
        val out = IntArray(width * height)
        val positions = floatArrayOf(0.9f, -0.21f, 0.1f, -0.26f, 0.5f, -0.28f)
        val baseHsv = refRgb2hsv(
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
            for (x in 0 until width) {
                val uvX = (x + 0.5f) / width
                var r = 0f
                var g = 0f
                var b = 0f
                var a = 0f
                val offsets = floatArrayOf(-0.08f, 0f, 0.08f)
                for (i in 0..2) {
                    val ox = refMix(-0.5f, 0.5f, refNoise(1f + i * 2f, seconds * 0.3f))
                    val oy = refMix(0f, 0.03f, refNoise(2f + i * 2f, seconds * 2f))
                    val oa = refMix(0.8f, 1f, refNoise(1.5f + i * 2f, seconds * 1f))
                    val dx = (positions[i * 2] + ox - uvX) * 1.2f
                    val dy = (positions[i * 2 + 1] + oy - uvY) * 1.2f
                    var factor = refSmoothstep(2f, 0f, sqrt(dx * dx + dy * dy))
                    factor = factor.pow(2.5f)
                    factor = refSmoothstep(0.1f, 1f, factor)
                    factor += refSmoothstep(0.8f, 0f, vy) * 0.2f
                    val light = refSmoothstep(0.3f, 0f, vy) * 0.1f
                    val rgb = refHsv2rgb(baseHsv[0] + offsets[i], 0.8f, baseHsv[2] + factor * factor * 0.2f)
                    val s = factor * oa
                    r += max(rgb[0] * 0.8f + (factor * factor * 0.2f + light * oa), 0f).pow(1.5f) * s
                    g += max(rgb[1] * 0.8f + (factor * factor * 0.2f + light * oa), 0f).pow(1.5f) * s
                    b += max(rgb[2] * 0.8f + (factor * factor * 0.2f + light * oa), 0f).pow(1.5f) * s
                    a += s
                }
                val outR = min(min(r, 1f) + bgR * (1f - min(a, 1f)), 1f)
                val outG = min(min(g, 1f) + bgG * (1f - min(a, 1f)), 1f)
                val outB = min(min(b, 1f) + bgB * (1f - min(a, 1f)), 1f)
                out[y * width + x] = (0xFF shl 24) or
                    ((outR * 255f + 0.5f).toInt() shl 16) or
                    ((outG * 255f + 0.5f).toInt() shl 8) or
                    (outB * 255f + 0.5f).toInt()
            }
        }
        return out
    }

    @Test
    fun nativeFlowRenderMatchesReferencePixelForPixel() {
        val w = 90
        val h = 46
        val actual = IntArray(w * h)
        val mainColor = Color.rgb(66, 150, 240)
        val background = Color.rgb(245, 245, 248)
        for (seconds in floatArrayOf(0f, 1.35f, 7.8f)) {
            MediaCardNativeFlow.render(actual, w, h, mainColor, background, seconds)
            val expected = referenceNativeFlowRender(w, h, mainColor, background, seconds)
            assertArrayEquals("seconds=$seconds 像素必须完全等价", expected, actual)
        }
    }

    @Test
    fun customBackgroundRedrawsWhenArtworkChangesBugFix() {
        val context = RuntimeEnvironment.getApplication()
        assumeTrue(runCatching { context.getString(R.string.media_card_preview_title) }.isSuccess)
        val prefs = context.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit(commit = true) { clear() }

        val renderer = NotificationMediaBackgroundRenderer { wp ->
            val argb = wp.primaryColor.toArgb()
            val shades = List(13) { argb }
            MediaMonetPalette(shades, shades, shades, shades)
        }
        val state = MediaCardSurfaceState(MediaCardSurface.NotificationCenter, prefs) { _, _ -> }
        state.updateBackgroundStyle(MediaCardSurface.BACKGROUND_RADIAL_GRADIENT)

        val redCover = createBitmap(64, 64).apply { eraseColor(Color.RED) }
        val blueCover = createBitmap(64, 64).apply { eraseColor(Color.BLUE) }
        fun snapshotFor(cover: Bitmap, key: String) = NowPlayingSnapshot(
            packageName = "com.example.player",
            isPlaying = true,
            title = "歌曲",
            artist = "歌手",
            lyric = "",
            translation = "",
            roma = "",
            nextLyric = "",
            coverKey = key,
            cover = cover,
        )

        var overrideState by mutableStateOf(NowPlayingOverride(snapshotFor(redCover, "k-red")))
        var cardBounds = Rect.Zero
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(
                    LocalMediaCardSystemCode provides MediaCardSystemCode(renderer, null, EmptyCoroutineContext),
                    LocalNowPlayingOverride provides overrideState,
                ) {
                    Box(Modifier.fillMaxSize()) {
                        MediaCardPreview(
                            state = state,
                            frozenTimeMillis = 0L,
                            modifier = Modifier.onGloballyPositioned { cardBounds = it.boundsInWindow() },
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        val shotRed = WindowScreenshot.capture(controller!!.get())
        // 避开外层边距、24dp 圆角裁剪、左上方封面与居中控制按钮，取封面正下方的背景区采样。
        val sampleX = (cardBounds.left + cardBounds.width * 0.14f).toInt()
        val sampleY = (cardBounds.top + cardBounds.height * 0.55f).toInt()
        val pixelRed = shotRed.getPixel(sampleX, sampleY)

        // 切歌并换蓝封面 -> 修复漏掉的 artwork/cover 键后自定义背景必须随之重画
        overrideState = NowPlayingOverride(snapshotFor(blueCover, "k-blue"))
        compose.waitForIdle()
        val shotBlue = WindowScreenshot.capture(controller!!.get())
        val pixelBlue = shotBlue.getPixel(sampleX, sampleY)

        assertTrue("切歌前自定义背景应偏红，实际=${Integer.toHexString(pixelRed)}", Color.red(pixelRed) > Color.blue(pixelRed))
        assertTrue("切歌后自定义背景应偏蓝，实际=${Integer.toHexString(pixelBlue)}", Color.blue(pixelBlue) > Color.red(pixelBlue))
        shotRed.recycle()
        shotBlue.recycle()
        redCover.recycle()
        blueCover.recycle()
        renderer.close()
    }

    @Test
    fun settingsPageSharesPaletteOnceStopsHiddenClockAndCreatesCoverFlowOnDemand() {
        val context = RuntimeEnvironment.getApplication()
        assumeTrue(runCatching { context.getString(R.string.title_media_cards) }.isSuccess)
        val prefs = context.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit(commit = true) { clear() }
        // 让两张卡片都配置动态流光（需要时钟但不在封面流光模式）：
        for (surface in MediaCardSurface.entries) {
            prefs.edit(commit = true) {
                putInt(surface.backgroundStyleKey, MediaCardSurface.BACKGROUND_SYSTEM)
                putInt(surface.flowModeKey, surface.flowModeValues[1]) // Dynamic
            }
        }

        val paletteCalls = AtomicInteger(0)
        val createdRenderers = mutableListOf<AppleLyricsFlowRenderer>()
        val releasedRenderers = AtomicInteger(0)
        val notificationTicks = AtomicInteger(0)
        val islandTicks = AtomicInteger(0)

        MediaCardPreviewArt.onPaletteExtractedForTest = { paletteCalls.incrementAndGet() }
        AppleLyricsFlowRenderer.onLifecycleForTest = { renderer, created ->
            if (created) createdRenderers += renderer else releasedRenderers.incrementAndGet()
        }
        onPreviewClockFrameForTest = { surface ->
            if (surface == MediaCardSurface.NotificationCenter) notificationTicks.incrementAndGet()
            else islandTicks.incrementAndGet()
        }

        val coverA = createBitmap(48, 48).apply { eraseColor(Color.GREEN) }
        val coverB = createBitmap(48, 48).apply { eraseColor(Color.MAGENTA) }
        var overrideState by mutableStateOf(
            NowPlayingOverride(
                NowPlayingSnapshot("com.example.player", true, "A", "B", "", "", "", "", "cA", coverA),
            ),
        )

        compose.mainClock.autoAdvance = false
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(
                    LocalNavigator provides Navigator(mutableListOf()),
                    LocalMediaCardSystemCode provides MediaCardSystemCode(null, null, EmptyCoroutineContext),
                    LocalNowPlayingOverride provides overrideState,
                ) {
                    MediaCardSettingsPage(previewTimeMillis = null)
                }
            }
        }
        compose.waitForIdle()
        // LaunchedEffect 需要推进帧时钟才会进入 withFrameMillis 循环
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()

        // 1. 两张卡片共享一份提取好的调色盘 -> extractPalette 只运行 1 次
        assertEquals("两张卡片共享调色盘只算一次", 1, paletteCalls.get())
        // 2. 非封面流光时 0 个 AppleLyricsFlowRenderer 被创建
        assertEquals("未选封面流光不应创建 AppleLyricsFlowRenderer", 0, createdRenderers.size)

        // 3. 推帧时钟：可见的第 0 页（通知中心）正常跑帧，隐藏的第 1 页（超级岛）停掉帧时钟
        repeat(5) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
        }
        assertTrue("可见页应当在运行流光帧时钟", notificationTicks.get() > 0)
        assertEquals("不可见的第 1 页不应该逐帧跑流光时钟", 0, islandTicks.get())

        // 4. 换新封面 B：共享调色盘仍只重算 1 次
        overrideState = NowPlayingOverride(
            NowPlayingSnapshot("com.example.player", true, "C", "D", "", "", "", "", "cB", coverB),
        )
        compose.waitForIdle()
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        assertEquals("切歌后两张卡仍只共享提取一次", 2, paletteCalls.get())

        // 5. 在当前页面打开「流光效果」下拉并选中「封面流光」：按需创建渲染器；切回「关闭」后立即 release()
        val flowTitle = context.getString(R.string.media_card_flow)
        compose.onAllNodesWithText(flowTitle).onFirst().performClick()
        repeat(10) {
            compose.mainClock.advanceTimeBy(32)
            compose.waitForIdle()
        }

        val coverFlowText = context.getString(R.string.media_card_option_flow_cover)
        compose.onAllNodesWithText(coverFlowText).onLast().performClick()
        repeat(10) {
            compose.mainClock.advanceTimeBy(32)
            compose.waitForIdle()
        }
        assertEquals("切到封面流光后才按需创建渲染器", 1, createdRenderers.size)
        assertEquals(0, releasedRenderers.get())

        // 重新打开「流光效果」下拉并切回「关闭」 -> 立刻释放该渲染器
        compose.onAllNodesWithText(flowTitle).onFirst().performClick()
        repeat(10) {
            compose.mainClock.advanceTimeBy(32)
            compose.waitForIdle()
        }
        val offFlowText = context.getString(R.string.media_card_option_off)
        compose.onAllNodesWithText(offFlowText).onLast().performClick()
        repeat(10) {
            compose.mainClock.advanceTimeBy(32)
            compose.waitForIdle()
        }
        assertTrue("切离封面流光应立即 release()", createdRenderers.first().isReleasedForTest)
        assertEquals(1, releasedRenderers.get())

        coverA.recycle()
        coverB.recycle()
    }
}
