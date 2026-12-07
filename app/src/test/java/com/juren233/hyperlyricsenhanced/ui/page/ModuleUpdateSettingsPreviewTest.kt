package com.juren233.hyperlyricsenhanced.ui.page

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.WindowScreenshot
import com.juren233.hyperlyricsenhanced.ui.component.CustomUpdateIntervalDialog
import com.juren233.hyperlyricsenhanced.ui.component.SimpleDialog
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateChannel
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateManualCheck
import com.juren233.hyperlyricsenhanced.update.ModuleUpdatePrefs
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateProgress
import com.juren233.hyperlyricsenhanced.update.ModuleUpdater
import org.junit.After
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.File
import java.time.Duration

/**
 * 按真机尺寸（宽 393dp、xxhdpi）把设置页「更新」分类和它的弹窗画成 PNG，浅色和深色各一张。
 * 只在带 -PhleTestResources 运行时出图，平时跳过。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ModuleUpdateSettingsPreviewTest {

    private val out = File("build/module-update-preview").apply { mkdirs() }

    /** 每个用例结束时 Compose 主线程调度器里不能留任务，否则后面别的测试类改状态不再重组。 */
    @After
    fun composeMainDispatcherHasNoPendingWork() {
        assertNull("Compose 主线程调度器还有没跑的任务", ComposeMainDispatcher.pendingWork())
    }

    private fun render(
        name: String,
        themeMode: Int,
        channel: ModuleUpdateChannel,
        debug: Boolean = false,
        intervalHours: Int = ModuleUpdatePrefs.DEFAULT_INTERVAL_HOURS,
        dialog: @Composable () -> Unit = {},
    ) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        assumeTrue(runCatching { activity.getString(R.string.title_update) }.isSuccess)
        activity.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE).edit(commit = true) {
            putInt(UIConstants.KEY_THEME_MODE, themeMode)
        }
        ModuleUpdatePrefs(activity).apply {
            this.channel = channel
            debugPreferred = debug
            this.intervalHours = intervalHours
        }
        val before = ShadowDialog.getShownDialogs().toSet()
        activity.setContent {
            ThemeUtils.MiuixThemeWrapper {
                Column(
                    Modifier
                        .fillMaxSize()
                        .background(MiuixTheme.colorScheme.surface)
                        .padding(vertical = 12.dp),
                ) {
                    SmallTitle(text = stringResource(R.string.title_update))
                    ModuleUpdateSettingsCard()
                    SmallTitle(text = stringResource(R.string.title_misc))
                }
                dialog()
            }
        }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        val page = WindowScreenshot.capture(activity)
        // 弹窗在自己的窗口里：只叠这次弹出来的弹窗。
        val windows = ShadowDialog.getShownDialogs()
            .filter { it !in before && it.isShowing }
            .mapNotNull { it.window?.decorView }
            .filter { it.width > 0 && it.height > 0 }
        val result = page.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(result)
        windows.forEach { window ->
            val shot = WindowScreenshot.capture(window)
            val location = IntArray(2).also { window.getLocationOnScreen(it) }
            canvas.drawBitmap(shot, location[0].toFloat(), location[1].toFloat(), null)
        }
        val suffix = if (themeMode == 2) "dark" else "light"
        File(out, "$name-$suffix.png").outputStream().use { result.compress(Bitmap.CompressFormat.PNG, 100, it) }
        ComposeMainDispatcher.closeActivity(controller)
    }

    private fun bothThemes(block: (Int) -> Unit) {
        block(1)
        block(2)
    }

    @Test
    fun b_previewSection() = bothThemes { theme ->
        render("1-off", theme, ModuleUpdateChannel.OFF)
        render("2-stable-release", theme, ModuleUpdateChannel.STABLE)
        render("3-beta-debug", theme, ModuleUpdateChannel.BETA, debug = true)
        render("4-canary", theme, ModuleUpdateChannel.CANARY)
        render("13-custom-6h", theme, ModuleUpdateChannel.STABLE, intervalHours = 6)
    }

    @Test
    fun a_previewDialogs() = bothThemes { theme ->
        render("5-beta-warning", theme, ModuleUpdateChannel.STABLE) {
            ChannelWarningDialog(channel = ModuleUpdateChannel.BETA, onDismiss = {}, onConfirm = {})
        }
        render("6-canary-warning", theme, ModuleUpdateChannel.STABLE) {
            ChannelWarningDialog(channel = ModuleUpdateChannel.CANARY, onDismiss = {}, onConfirm = {})
        }
        render("7-no-root", theme, ModuleUpdateChannel.OFF) {
            SimpleOkDialog(
                show = true,
                title = stringResource(R.string.module_update_no_root_title),
                summary = stringResource(R.string.module_update_no_root_summary),
                onDismiss = {},
            )
        }
        render("8-battery", theme, ModuleUpdateChannel.STABLE) {
            SimpleDialog(
                show = true,
                title = stringResource(R.string.module_update_battery_title),
                summary = stringResource(R.string.module_update_battery_summary),
                confirmText = stringResource(R.string.module_update_battery_confirm),
                onDismiss = {},
                onConfirm = {},
            )
        }
        render("9-ask-switch", theme, ModuleUpdateChannel.STABLE) {
            SimpleDialog(
                show = true,
                title = stringResource(R.string.module_update_ask_switch_release),
                summary = stringResource(R.string.module_update_ask_switch_summary),
                confirmText = stringResource(R.string.module_update_switch_now),
                cancelText = stringResource(R.string.module_update_switch_later),
                onDismiss = {},
                onConfirm = {},
            )
        }
        render("10-switch-progress", theme, ModuleUpdateChannel.STABLE) {
            ModuleUpdateRunDialog(
                show = true,
                title = stringResource(R.string.module_update_switch_to_release),
                progress = ModuleUpdateProgress(ModuleUpdateProgress.Stage.DOWNLOAD_FULL, 4_404_019, 6_798_146),
                cancellable = true,
                onCancel = {},
                onBackground = {},
            )
        }
        render("11-check-progress", theme, ModuleUpdateChannel.CANARY) {
            ModuleUpdateRunDialog(
                show = true,
                title = stringResource(R.string.module_update_check_title),
                progress = ModuleUpdateProgress(ModuleUpdateProgress.Stage.DOWNLOAD_PATCH, 524_288, 983_040),
                cancellable = true,
                onCancel = {},
                onBackground = {},
            )
        }
        render("17-downgrade", theme, ModuleUpdateChannel.STABLE) {
            SimpleOkDialog(
                show = true,
                title = stringResource(R.string.module_update_switch_downgrade_title),
                summary = stringResource(R.string.module_update_switch_downgrade_summary),
                onDismiss = {},
            )
        }
        render("14-custom-dialog", theme, ModuleUpdateChannel.STABLE, intervalHours = 6) {
            CustomUpdateIntervalDialog(show = true, initialHours = 6, onDismiss = {}, onConfirm = {})
        }
        render("12-check-up-to-date-bar", theme, ModuleUpdateChannel.OFF) {
            val check = remember {
                ModuleUpdateManualCheck(
                    channel = { ModuleUpdateChannel.OFF },
                    update = { ModuleUpdater.Outcome.UpToDate },
                    checkStable = { ModuleUpdateManualCheck.StableCheck.UpToDate },
                )
            }
            val host = remember { SnackbarHostState() }
            LaunchedEffect(Unit) { check.start(this) }
            ModuleUpdateManualCheckDialogs(check = check, snackbarHostState = host)
            Box(Modifier.fillMaxSize()) { SnackbarHost(state = host, modifier = Modifier.align(Alignment.BottomCenter)) }
        }
        render("15-check-failed-bar", theme, ModuleUpdateChannel.STABLE) {
            val check = remember {
                ModuleUpdateManualCheck(
                    channel = { ModuleUpdateChannel.STABLE },
                    update = { ModuleUpdater.Outcome.Failed("正式版（服务器返回 HTTP 403）") },
                    checkStable = { ModuleUpdateManualCheck.StableCheck.UpToDate },
                )
            }
            val host = remember { SnackbarHostState() }
            LaunchedEffect(Unit) { check.start(this) }
            ModuleUpdateManualCheckDialogs(check = check, snackbarHostState = host)
            Box(Modifier.fillMaxSize()) { SnackbarHost(state = host, modifier = Modifier.align(Alignment.BottomCenter)) }
        }
    }
}
