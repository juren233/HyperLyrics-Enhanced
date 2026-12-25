/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.aod

import android.content.Context
import android.graphics.Bitmap
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import top.yukonga.miuix.kmp.basic.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.common.PrefsBridge
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.common.media.NowPlayingSnapshot
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.StandbyNoLyricPolicy
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.WindowScreenshot
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.LocalNowPlayingOverride
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.nowplaying.NowPlayingOverride
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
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
import kotlin.math.roundToInt

/**
 * 渲染全屏 Standby 极简无词状态下的横屏 / 竖屏不同小组件组合预览图，供视觉确认。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "zh-rCN-w1120dp-h1400dp-xhdpi")
class StandbyNoLyricPreviewRenderTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private var controller: org.robolectric.android.controller.ActivityController<ComponentActivity>? = null

    @After
    fun tearDown() {
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
    }

    @Test
    fun `render landscape and portrait minimal no-lyric combo boards`() {
        val outDir = File("build/standby-no-lyric-previews").apply { mkdirs() }
        val combos = listOf(
            "不展示" to RootConstants.STANDBY_NO_LYRIC_WIDGET_NONE,
            "音频律动" to RootConstants.STANDBY_NO_LYRIC_WIDGET_AUDIO_RHYTHM,
            "进度条" to RootConstants.STANDBY_NO_LYRIC_WIDGET_PROGRESS_BAR,
            "通知图标" to RootConstants.STANDBY_NO_LYRIC_WIDGET_NOTIFICATION_ICONS,
            "律动 + 进度条" to (
                RootConstants.STANDBY_NO_LYRIC_WIDGET_AUDIO_RHYTHM or
                    RootConstants.STANDBY_NO_LYRIC_WIDGET_PROGRESS_BAR
                ),
            "全部开启" to StandbyNoLyricPolicy.ALL_WIDGET_FLAGS,
        )

        val landscapeOut = renderBoard(
            tag = "minimal_landscape_board",
            outFile = File(outDir, "minimal_no_lyric_landscape_combos.png"),
            orientationMode = RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE,
            title = "全屏 Standby 极简无词模式 — 横屏组合预览",
            combos = combos,
            columns = 2,
        )
        val portraitOut = renderBoard(
            tag = "minimal_portrait_board",
            outFile = File(outDir, "minimal_no_lyric_portrait_combos.png"),
            orientationMode = RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT,
            title = "全屏 Standby 极简无词模式 — 竖屏组合预览",
            combos = combos,
            columns = 3,
        )
        assertTrue(landscapeOut.exists() && landscapeOut.length() > 10_000L)
        assertTrue(portraitOut.exists() && portraitOut.length() > 10_000L)
    }

    private fun renderBoard(
        tag: String,
        outFile: File,
        orientationMode: Int,
        title: String,
        combos: List<Pair<String, Int>>,
        columns: Int,
    ): File {
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
        val context = RuntimeEnvironment.getApplication()
        val sample = StandbyNoLyricPreviewSample(
            enabled = true,
            positionMs = 83_000L,
            durationMs = 225_000L,
            rhythmLevels = floatArrayOf(0.28f, 0.72f, 0.94f, 0.56f, 0.36f),
            notificationCount = 3,
            overflowCount = 1,
            nextSongPreviewText = "下一首：Moonlight Sonata · Beethoven",
        )
        val built = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller = built
        val activity = built.get()
        activity.setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(
                    LocalStandbyPreviewClockMillis provides { 1_700_000_000_000L },
                    LocalStandbyPreviewIs24Hour provides true,
                    LocalStandbyNoLyricPreviewSample provides sample,
                    LocalNowPlayingOverride provides NowPlayingOverride(
                        NowPlayingSnapshot(
                            packageName = "com.apple.android.music",
                            isPlaying = true,
                            title = "Gymnopédie No. 1",
                            artist = "Erik Satie",
                            lyric = "",
                            translation = "",
                            roma = "",
                            nextLyric = "",
                            coverKey = "preview_cover",
                        ),
                    ),
                ) {
                    Column(
                        modifier = Modifier
                            .background(Color(0xFF0E1014))
                            .padding(20.dp)
                            .testTag(tag),
                    ) {
                        Text(
                            text = title,
                            color = Color.White,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        val rows = combos.chunked(columns)
                        rows.forEachIndexed { rowIdx, rowItems ->
                            if (rowIdx > 0) Spacer(modifier = Modifier.height(16.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                rowItems.forEach { (label, flags) ->
                                    val prefsName = "preview_${orientationMode}_$flags"
                                    val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
                                    prefs.edit(commit = true) {
                                        clear()
                                        putInt(
                                            RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STYLE,
                                            RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
                                        )
                                        putInt(
                                            RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ORIENTATION,
                                            orientationMode,
                                        )
                                        putInt(
                                            RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_MODE,
                                            RootConstants.STANDBY_CLOCK_MODE_24H,
                                        )
                                        putInt(
                                            RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_EXTRA_FLAGS,
                                            RootConstants.STANDBY_CLOCK_EXTRA_DATE or
                                                RootConstants.STANDBY_CLOCK_EXTRA_WEEKDAY,
                                        )
                                        putInt(
                                            RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_STYLE,
                                            RootConstants.STANDBY_NO_LYRIC_STYLE_MINIMAL,
                                        )
                                        putInt(
                                            RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_WIDGETS,
                                            flags,
                                        )
                                    }
                                    val state = AodSettingsState(
                                        spec = AodSettingsSpec.LockScreen,
                                        prefs = prefs,
                                        save = { _, _ -> },
                                    )
                                    Column(horizontalAlignment = Alignment.Start) {
                                        Text(
                                            text = label,
                                            color = Color(0xCCFFFFFF),
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium,
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Box(
                                            modifier = Modifier.width(
                                                if (orientationMode == RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE) 500.dp else 310.dp,
                                            ),
                                        ) {
                                            AodPreview(state = state)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        repeat(3) {
            shadowOf(Looper.getMainLooper()).idle()
            compose.waitForIdle()
        }
        val bounds = compose.onNodeWithTag(tag, useUnmergedTree = true)
            .fetchSemanticsNode()
            .boundsInWindow
        val full = WindowScreenshot.capture(activity)
        val l = bounds.left.roundToInt().coerceIn(0, full.width - 1)
        val t = bounds.top.roundToInt().coerceIn(0, full.height - 1)
        val w = bounds.width.roundToInt().coerceIn(1, full.width - l)
        val h = bounds.height.roundToInt().coerceIn(1, full.height - t)
        val cropped = Bitmap.createBitmap(full, l, t, w, h)
        FileOutputStream(outFile).use { fos ->
            cropped.compress(Bitmap.CompressFormat.PNG, 100, fos)
        }
        return outFile
    }
}
