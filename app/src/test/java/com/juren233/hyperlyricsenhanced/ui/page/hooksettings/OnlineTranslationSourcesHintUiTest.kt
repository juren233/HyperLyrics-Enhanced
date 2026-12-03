/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings

import android.content.Context
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.PrefsBridge
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.WindowScreenshot
import com.juren233.hyperlyricsenhanced.ui.component.LightbulbStatusGlyph
import com.juren233.hyperlyricsenhanced.ui.component.HeroTone
import com.juren233.hyperlyricsenhanced.ui.component.NoticeCard
import com.juren233.hyperlyricsenhanced.ui.component.StatusGlyphDefaults
import com.juren233.hyperlyricsenhanced.ui.component.WarningNoticeCard
import com.juren233.hyperlyricsenhanced.ui.component.heroPalette
import com.juren233.hyperlyricsenhanced.ui.component.noticeCardColors
import com.juren233.hyperlyricsenhanced.ui.component.settingsCard
import com.juren233.hyperlyricsenhanced.ui.navigation.LocalNavigator
import com.juren233.hyperlyricsenhanced.ui.navigation.Navigator
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import java.io.File
import java.time.Duration
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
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
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 「三方在线源配置」入口副标题、页内发亮灯泡提示横幅（[LightbulbStatusGlyph]，泡体浅底＋闪电＋五芒＋一格灯头）与
 * 统一圆润三角形警告横幅（[WarningNoticeCard]）UI 及渲染像素校验。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OnlineTranslationSourcesHintUiTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var context: Context
    private var controller: ActivityController<ComponentActivity>? = null

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE).edit(commit = true) { clear() }
        PrefsBridge.init(context)
    }

    @After
    fun tearDown() {
        compose.mainClock.autoAdvance = true
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
        assertNull("Compose 主线程调度器还有没跑的任务", ComposeMainDispatcher.pendingWork())
    }

    private fun loadStrings(relativePath: String): Map<String, String> {
        val file = File(relativePath).takeIf(File::isFile) ?: File("app/$relativePath")
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        return (0 until nodes.length).associate { index ->
            val node = nodes.item(index)
            node.attributes.getNamedItem("name").nodeValue to node.textContent.replace("\\'", "'")
        }
    }

    private fun requireTestResources() {
        assumeTrue(runCatching { context.getString(R.string.title_online_translation_sources) }.isSuccess)
    }

    @Test
    fun pairedStrings_matchRequestedChineseAndEnglishCopy() {
        val zh = loadStrings("src/main/res/values/strings.xml")
        val en = loadStrings("src/main/res/values-en/strings.xml")

        assertEquals(
            "无插件支持的音乐 App 可通过此功能获取歌词",
            zh["summary_online_translation_sources"],
        )
        assertEquals(
            "Music apps without plugin support can fetch lyrics here",
            en["summary_online_translation_sources"],
        )
        assertEquals(
            "无插件支持的音乐 App 可在更多 App 里启用以实现在线获取歌词",
            zh["notice_media_session_fallback_more_apps"],
        )
        assertEquals(
            "Music apps without plugin support can be enabled in More Apps to fetch lyrics online",
            en["notice_media_session_fallback_more_apps"],
        )
    }

    @Test
    fun lyricSettingsPage_rendersOnlineSourcesEntryWithSubtitle() {
        requireTestResources()
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(LocalNavigator provides Navigator(mutableListOf())) {
                    LyricSettingsPage()
                }
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("三方在线源配置").assertIsDisplayed()
        compose.onNodeWithText("无插件支持的音乐 App 可通过此功能获取歌词").assertIsDisplayed()
    }

    @Test
    fun onlineTranslationSourcesPage_hidesEntrySubtitle_andPlacesTipBetweenMoreAppsAndSpecialSettings() {
        requireTestResources()
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(LocalNavigator provides Navigator(mutableListOf())) {
                    OnlineTranslationSourcesPage()
                }
            }
        }
        compose.waitForIdle()

        assertTrue(compose.onAllNodesWithText("三方在线源配置").fetchSemanticsNodes().isNotEmpty())
        assertEquals(
            0,
            compose.onAllNodesWithText("无插件支持的音乐 App 可通过此功能获取歌词").fetchSemanticsNodes().size,
        )

        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("特殊设置"))
        compose.waitForIdle()

        val moreAppsNode = compose.onNodeWithText("更多App").assertIsDisplayed()
        val tipNode = compose.onNodeWithText("无插件支持的音乐 App 可在更多 App 里启用以实现在线获取歌词").assertIsDisplayed()
        val specialSettingsNode = compose.onNodeWithText("特殊设置").assertIsDisplayed()

        val moreAppsBounds = moreAppsNode.getUnclippedBoundsInRoot()
        val tipBounds = tipNode.getUnclippedBoundsInRoot()
        val specialSettingsBounds = specialSettingsNode.getUnclippedBoundsInRoot()

        assertTrue(
            "提示横幅应位于「更多App」下方：moreAppsBottom=${moreAppsBounds.bottom} tipTop=${tipBounds.top}",
            moreAppsBounds.bottom <= tipBounds.top,
        )
        assertTrue(
            "提示横幅应位于「特殊设置」上方：tipBottom=${tipBounds.bottom} specialTop=${specialSettingsBounds.top}",
            tipBounds.bottom <= specialSettingsBounds.top,
        )
    }

    @Test
    fun lightbulbStatusGlyph_lightAndDarkModesUseAccentTonalFillAndGlyphInk() {
        verifyStandaloneLightbulb("浅色", themeMode = 1)
        verifyStandaloneLightbulb("深色", themeMode = 2)
    }

    @Test
    fun lightbulbNoticeCard_rendersBulbBoltFiveRaysAndSingleBaseInLightAndDarkThemes() {
        verifyNoticeCardLightbulb("浅色", themeMode = 1)
        verifyNoticeCardLightbulb("深色", themeMode = 2)
    }

    @Test
    fun warningNoticeCard_rendersRoundedTriangleWarningGlyphInLightAndDarkThemes() {
        verifyWarningNoticeCardGlyph("浅色", themeMode = 1)
        verifyWarningNoticeCardGlyph("深色", themeMode = 2)
    }

    private fun near(a: Color, b: Color, tol: Float = 8f / 255f): Boolean =
        abs(a.red - b.red) <= tol && abs(a.green - b.green) <= tol && abs(a.blue - b.blue) <= tol

    private fun hex(c: Color): String = "#%06X".format(c.toArgb() and 0xFFFFFF)

    private fun verifyStandaloneLightbulb(label: String, themeMode: Int) {
        val activityController = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller = activityController
        val activity = activityController.get()
        var box = Rect.Zero
        var expectedFill = Color.Unspecified
        var expectedInk = Color.Unspecified
        var expectedBackground = Color.Unspecified

        activity.setContent {
            MiuixTheme(controller = ThemeUtils.themeController(themeMode, 0)) {
                val palette = heroPalette(HeroTone.Accent)
                val bg = MiuixTheme.colorScheme.surfaceContainer
                expectedBackground = bg
                expectedFill = palette.content.copy(alpha = StatusGlyphDefaults.SoftFillAlpha).compositeOver(bg)
                expectedInk = palette.glyphInk
                Box(Modifier.fillMaxSize().background(bg).padding(24.dp)) {
                    Box(Modifier.onGloballyPositioned { box = it.boundsInWindow() }) {
                        LightbulbStatusGlyph(tone = HeroTone.Accent, size = 48.dp)
                    }
                }
            }
        }

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        val bitmap = WindowScreenshot.capture(activity)
        ComposeMainDispatcher.closeActivity(activityController)
        controller = null

        fun at(ux: Float, uy: Float): Color =
            Color(bitmap.getPixel((box.left + box.width * ux / 24f).toInt(), (box.top + box.height * uy / 24f).toInt()))

        assertLightbulbGlyphPixels(
            label = "$label 独立 48dp",
            expectedBodyFill = expectedFill,
            expectedInk = expectedInk,
            background = expectedBackground,
            at = ::at,
        )
    }

    private fun verifyNoticeCardLightbulb(label: String, themeMode: Int) {
        val activityController = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller = activityController
        val activity = activityController.get()
        var card = Rect.Zero
        var cardBg = Color.Unspecified
        var expectedCircleFill = Color.Unspecified
        var expectedInk = Color.Unspecified

        activity.setContent {
            MiuixTheme(controller = ThemeUtils.themeController(themeMode, 0)) {
                val palette = heroPalette(HeroTone.Accent)
                cardBg = noticeCardColors().container
                expectedCircleFill = palette.content.copy(alpha = StatusGlyphDefaults.SoftFillAlpha).compositeOver(cardBg)
                expectedInk = palette.glyphInk
                Column(
                    Modifier
                        .fillMaxSize()
                        .background(MiuixTheme.colorScheme.surface)
                        .padding(top = 12.dp),
                ) {
                    NoticeCard(
                        text = "无插件支持的音乐 App 可在更多 App 里启用以实现在线获取歌词",
                        emphasized = true,
                        modifier = Modifier
                            .settingsCard()
                            .onGloballyPositioned { card = it.boundsInWindow() },
                        leadingIcon = { LightbulbStatusGlyph() },
                    )
                }
            }
        }

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        val bitmap = WindowScreenshot.capture(activity)
        val density = activity.resources.displayMetrics.density
        ComposeMainDispatcher.closeActivity(activityController)
        controller = null

        val iconSize = 24f * density
        val iconLeft = card.left + 16f * density
        val iconTop = card.center.y - iconSize / 2f

        fun at(ux: Float, uy: Float): Color = Color(
            bitmap.getPixel(
                (iconLeft + iconSize * ux / 24f).toInt(),
                (iconTop + iconSize * uy / 24f).toInt(),
            ),
        )

        assertLightbulbGlyphPixels(
            label = "$label NoticeCard 24dp",
            expectedBodyFill = expectedCircleFill,
            expectedInk = expectedInk,
            background = cardBg,
            at = ::at,
        )
    }

    /**
     * 采样点按 24×24 格子给出，对应 [com.juren233.hyperlyricsenhanced.ui.component.LightbulbGlyphGeometry]：
     * 泡头圆心 (12, 11.4) 半径 6.6，五芒在离圆心 9.4–10.2 处，灯头顶边 y=20、高 3。
     */
    private fun assertLightbulbGlyphPixels(
        label: String,
        expectedBodyFill: Color,
        expectedInk: Color,
        background: Color,
        at: (Float, Float) -> Color,
    ) {
        val inkPoints = listOf(
            "泡内闪电" to (12f to 12f),
            "正上光芒" to (12f to 1.6f),
            "左上光芒" to (5.07f to 4.47f),
            "右上光芒" to (18.93f to 4.47f),
            "正左光芒" to (2.2f to 11.4f),
            "正右光芒" to (21.8f to 11.4f),
            "一格灯头" to (12f to 21.5f),
        )
        inkPoints.forEach { (part, pt) ->
            val sampled = at(pt.first, pt.second)
            assertTrue(
                "$label $part 应着墨为 ${hex(expectedInk)}：实际=${hex(sampled)}",
                near(sampled, expectedInk, tol = 24f / 255f),
            )
        }

        val bodyPoints = listOf(
            "泡体左上（闪电外）" to (8f to 9f),
            "泡体顶部（闪电上方）" to (12f to 6f),
        )
        bodyPoints.forEach { (part, pt) ->
            val sampled = at(pt.first, pt.second)
            assertTrue(
                "$label $part 应为泡体浅底 ${hex(expectedBodyFill)}（主题色 16%），实际 ${hex(sampled)}",
                near(sampled, expectedBodyFill),
            )
        }

        // 泡体只画浅底、不套外圆：泡外、光芒与泡之间、泡颈与灯头之间都应露出背景色。
        val backgroundPoints = listOf(
            "左上角（无外圆）" to (1f to 1f),
            "泡体左下外侧" to (3f to 18f),
            "正上光芒与泡顶之间" to (12f to 4f),
            "泡颈与灯头之间" to (12f to 19.3f),
        )
        backgroundPoints.forEach { (part, pt) ->
            val sampled = at(pt.first, pt.second)
            assertTrue(
                "$label $part 应为背景色 ${hex(background)}，实际 ${hex(sampled)}",
                near(sampled, background),
            )
        }
    }

    private fun verifyWarningNoticeCardGlyph(label: String, themeMode: Int) {
        val activityController = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller = activityController
        val activity = activityController.get()
        var card = Rect.Zero
        var cardBg = Color.Unspecified
        var expectedTriangleFill = Color.Unspecified
        var expectedInk = Color.Unspecified

        activity.setContent {
            MiuixTheme(controller = ThemeUtils.themeController(themeMode, 0)) {
                val palette = heroPalette(HeroTone.Warning)
                cardBg = palette.container
                expectedTriangleFill = palette.content.copy(alpha = StatusGlyphDefaults.SoftFillAlpha).compositeOver(cardBg)
                expectedInk = palette.glyphInk
                Column(
                    Modifier
                        .fillMaxSize()
                        .background(MiuixTheme.colorScheme.surface)
                        .padding(top = 12.dp),
                ) {
                    WarningNoticeCard(
                        text = "提示",
                        modifier = Modifier
                            .settingsCard()
                            .onGloballyPositioned { card = it.boundsInWindow() },
                    )
                }
            }
        }

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
        val bitmap = WindowScreenshot.capture(activity)
        val density = activity.resources.displayMetrics.density
        ComposeMainDispatcher.closeActivity(activityController)
        controller = null

        val iconSize = 24f * density
        val iconLeft = card.left + 16f * density
        val iconTop = card.center.y - iconSize / 2f

        fun at(ux: Float, uy: Float): Color = Color(
            bitmap.getPixel(
                (iconLeft + iconSize * ux / 24f).toInt(),
                (iconTop + iconSize * uy / 24f).toInt(),
            ),
        )

        // 与 StatusGlyphShapeTest 同逻辑：A 点 (5,6) 在圆内但在圆润三角形外；B 点 (1.5,21.5) 在圆外但在圆润三角形左下角内。
        val outsideTriangle = at(5f, 6f)
        val insideTriangleCorner = at(1.5f, 21.5f)
        assertTrue(
            "$label WarningNoticeCard (5,6) 应为卡片底色 ${hex(cardBg)}（圆润三角形外），实际 ${hex(outsideTriangle)}",
            near(outsideTriangle, cardBg),
        )
        assertTrue(
            "$label WarningNoticeCard (1.5,21.5) 应为三角浅底 ${hex(expectedTriangleFill)}（圆润三角形内），实际 ${hex(insideTriangleCorner)}",
            near(insideTriangleCorner, expectedTriangleFill),
        )

        val stem = at(12f, 10.2f)
        val dot = at(12f, 16.8f)
        assertTrue(
            "$label WarningNoticeCard 感叹号竖线应为 ${hex(expectedInk)}，实际 ${hex(stem)}",
            near(stem, expectedInk),
        )
        assertTrue(
            "$label WarningNoticeCard 感叹号圆点应为 ${hex(expectedInk)}，实际 ${hex(dot)}",
            near(dot, expectedInk),
        )
    }
}
