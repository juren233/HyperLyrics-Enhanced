/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.aod

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.PrefsBridge
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.WindowScreenshot
import com.juren233.hyperlyricsenhanced.ui.navigation.LocalNavigator
import com.juren233.hyperlyricsenhanced.ui.navigation.Navigator
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.InstalledAppRepository
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.LocalNowPlayingOverride
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.NowPlayingOverride
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import org.junit.After
import org.junit.Assert.assertEquals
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
import java.time.Duration
import kotlin.math.abs

/**
 * 自定义 AOD 预览的通知图标行和真机一样画 HyperLyrics 的彩色 App 图标（MIUIAod 图标行用的是彩色应用图标），
 * 不是通知小图标 lyrictile 的白色圆圈音符，也不是单色剪影；焦点通知胶囊和图标行之间留
 * focus_notification_gap 8dp（使用 -PhleTestResources 跑）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h2400dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AodAppIconPixelTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private var controller: ActivityController<ComponentActivity>? = null

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        assumeTrue(runCatching { context.getString(R.string.title_aod_section_content) }.isSuccess)
        context.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE).edit(commit = true) {
            clear()
            putInt(
                RootConstants.KEY_HOOK_CLASSIC_AOD_SONG_INFO_DISPLAY_STYLE,
                RootConstants.AOD_SONG_INFO_DISPLAY_STYLE_FOCUS_NOTIFICATION,
            )
        }
        PrefsBridge.init(context)
        InstalledAppRepository.clearIconCache()
    }

    @After
    fun tearDown() {
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
    }

    private class Shot(val screen: Bitmap, val slot: Rect, val pill: Rect) {
        fun pixel(xFraction: Float, yFraction: Float): Int = screen.getPixel(
            (slot.left + slot.width * xFraction).toInt(),
            (slot.top + slot.height * yFraction).toInt(),
        )
    }

    private fun render(installedIconColor: Int?): Shot {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller!!.get()
        if (installedIconColor != null) {
            val icon = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888).apply { eraseColor(installedIconColor) }
            shadowOf(activity.packageManager).setApplicationIcon(activity.packageName, BitmapDrawable(activity.resources, icon))
        }
        activity.setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(
                    LocalNavigator provides Navigator(mutableListOf()),
                    LocalNowPlayingOverride provides NowPlayingOverride(null),
                ) { ClassicAodSettingsPage(initialTab = 1) }
            }
        }
        // 已安装图标在后台线程读出来。
        repeat(10) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            compose.waitForIdle()
            Thread.sleep(20)
        }
        val slot = compose.onNodeWithTag(AOD_APP_ICON_TEST_TAG).fetchSemanticsNode().boundsInWindow
        val pill = compose.onNodeWithTag(AOD_FOCUS_PILL_TEST_TAG).fetchSemanticsNode().boundsInWindow
        return Shot(WindowScreenshot.capture(activity), slot, pill)
    }

    private fun near(expected: Int, actual: Int, tolerance: Int = 12): Boolean =
        abs(android.graphics.Color.red(expected) - android.graphics.Color.red(actual)) <= tolerance &&
            abs(android.graphics.Color.green(expected) - android.graphics.Color.green(actual)) <= tolerance &&
            abs(android.graphics.Color.blue(expected) - android.graphics.Color.blue(actual)) <= tolerance

    private fun hex(color: Int) = "#" + Integer.toHexString(color)

    @Test
    fun iconRowDrawsTheInstalledColorAppIcon() {
        val iconColor = android.graphics.Color.rgb(40, 170, 90)
        val shot = render(installedIconColor = iconColor)

        val center = shot.pixel(0.5f, 0.5f)
        assertTrue("图标行应画系统给的彩色应用图标：${hex(center)}", near(iconColor, center))
        val edge = shot.pixel(0.1f, 0.5f)
        assertTrue("彩色图标应铺满 26dp 图标位：${hex(edge)}", near(iconColor, edge))
    }

    @Test
    fun withoutInstalledIconItDrawsTheColorLauncherIconNotAWhiteGlyph() {
        val shot = render(installedIconColor = null)

        val context = RuntimeEnvironment.getApplication()
        val background = context.getColor(R.color.ic_launcher_background)
        // 启动图标前景是居中的扁胶囊（约占图标位宽 84%、高 27%），上下 15% 处只露出背景层，左侧 15% 处是胶囊。
        val top = shot.pixel(0.5f, 0.15f)
        assertTrue("读不到已安装图标时应画启动图标的彩色背景层 ${hex(background)}：${hex(top)}", near(background, top))
        val bottom = shot.pixel(0.5f, 0.85f)
        assertTrue("图标下方也应是背景层：${hex(bottom)}", near(background, bottom))
        val foreground = shot.pixel(0.15f, 0.5f)
        assertTrue("背景层上应叠着启动图标的胶囊前景：${hex(foreground)}", !near(background, foreground, 30))
    }

    @Test
    fun focusNotificationKeepsTheSystemGapAboveTheIconRow() {
        val shot = render(installedIconColor = android.graphics.Color.RED)

        // 预览整体按屏宽缩放，用 26dp 图标位换算比例。
        val pxPerDp = shot.slot.width / 26f
        val gapDp = (shot.slot.top - shot.pill.bottom) / pxPerDp
        assertEquals("胶囊和图标行之间应是 focus_notification_gap 8dp：${gapDp}dp", 8f, gapDp, 0.5f)
    }
}
