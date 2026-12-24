/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.ui.page

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.ComponentDialog
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.work.Configuration
import androidx.work.WorkManager
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateChannel
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateManualCheck
import com.juren233.hyperlyricsenhanced.update.ModuleUpdatePrefs
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateProgress
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateProgressNotifier
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateSession
import com.juren233.hyperlyricsenhanced.update.ModuleUpdater
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState

/**
 * 下载安装模块更新时的进度弹窗（关于页点版本号、设置页立即切换、定时自动检查共用一个）：
 * - 有「取消更新」「后台更新」两个按钮，不再一直挡着；进入安装那一步后「取消更新」置灰；
 * - 返回键、预测性返回等同「后台更新」：弹窗正常收起，不会卡在看不见又点不动的状态；
 * - 后台时通知栏有进度条，点通知回到 App 重新显示弹窗和真实进度；
 * - 切换过程中出了意外错误，弹窗也要关掉并提示失败。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
class UpdateProgressDialogBackTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app get() = RuntimeEnvironment.getApplication()
    private var controller: ActivityController<ComponentActivity>? = null
    private val runs = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val requests = mutableListOf<ModuleUpdater.Request>()
    private var result = CompletableDeferred<ModuleUpdater.Outcome>()
    private var progressToReport: ModuleUpdateProgress? = downloading()
    private var throwInstead: Exception? = null

    @Before
    fun setUp() {
        // 界面要取 App 文案，只有带 -PhleTestResources 运行时才有资源；平时跳过。
        assumeTrue(runCatching { app.getString(R.string.module_update_check_title) }.isSuccess)
        runCatching { WorkManager.initialize(app, Configuration.Builder().build()) }
        app.getSharedPreferences(ModuleUpdatePrefs.PREF_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        ShadowToast.reset()
        ModuleUpdateSession.resetForTest()
        // 不走 WorkManager：直接在测试里跑后台那一段，进度通知用真的。
        ModuleUpdateSession.launcher = { context, id, request ->
            runs.launch { ModuleUpdateSession.execute(context, id, request, ModuleUpdateProgressNotifier(context)) }
        }
        ModuleUpdateSession.runner = { _, request, onProgress ->
            requests += request
            throwInstead?.let { throw it }
            progressToReport?.let(onProgress)
            result.await()
        }
    }

    @After
    fun tearDown() {
        compose.mainClock.autoAdvance = true
        result.complete(ModuleUpdater.Outcome.UpToDate)
        runs.cancel()
        controller?.let(ComposeMainDispatcher::closeActivity)
        ModuleUpdateSession.resetForTest()
    }

    private fun downloading() = ModuleUpdateProgress(ModuleUpdateProgress.Stage.DOWNLOAD_FULL, 300_000, 28_925_340)

    private fun setContent(content: @Composable () -> Unit) {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                content()
                ModuleUpdateSessionDialog()
            }
        }
        compose.waitForIdle()
    }

    private fun count(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().size

    private fun settle() {
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
    }

    private fun progressDialog() = ShadowDialog.getLatestDialog() as ComponentDialog

    /** 预测性返回：手势开始、拖到一半、松手。 */
    private fun predictiveBack() {
        compose.mainClock.autoAdvance = false
        val dispatcher = progressDialog().onBackPressedDispatcher
        dispatcher.dispatchOnBackStarted(BackEventCompat(10f, 500f, 0f, BackEventCompat.EDGE_LEFT))
        compose.mainClock.advanceTimeBy(50)
        dispatcher.dispatchOnBackProgressed(BackEventCompat(200f, 500f, 0.5f, BackEventCompat.EDGE_LEFT))
        compose.mainClock.advanceTimeBy(50)
        dispatcher.onBackPressed()
        settle()
        compose.mainClock.autoAdvance = true
    }

    private fun pressBack() {
        progressDialog().onBackPressedDispatcher.onBackPressed()
        settle()
    }

    private fun progressNotification(): Notification? =
        shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications
            .firstOrNull { it.extras.getInt(Notification.EXTRA_PROGRESS_MAX) > 0 }

    /** 关于页点版本号（开着自动更新）。 */
    private fun startManualCheck(): ModuleUpdateManualCheck {
        val check = ModuleUpdateManualCheck(
            channel = { ModuleUpdateChannel.CANARY },
            update = { ModuleUpdateSession.runAndAwait(app, ModuleUpdater.Request.Auto) },
            checkStable = { error("开着自动更新不应只查正式版") },
        )
        setContent {
            val host = remember { SnackbarHostState() }
            Box(Modifier.fillMaxSize()) {
                ModuleUpdateManualCheckDialogs(check = check, snackbarHostState = host)
                SnackbarHost(state = host, modifier = Modifier.align(Alignment.BottomCenter))
            }
            LaunchedEffect(Unit) { check.start(this) }
        }
        settle()
        assertEquals("下载中应显示进度弹窗", 1, count("正在下载 0.3 / 27.6 MB"))
        return check
    }

    @Test
    fun `the update dialog has cancel and run in background buttons`() {
        startManualCheck()
        assertEquals(1, count("检查更新"))
        compose.onNodeWithText("取消更新").assertIsEnabled()
        compose.onNodeWithText("后台更新").assertIsEnabled()
        val cancel = compose.onNodeWithText("取消更新").fetchSemanticsNode().boundsInRoot
        val background = compose.onNodeWithText("后台更新").fetchSemanticsNode().boundsInRoot
        assertTrue(cancel.right < background.left)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "en-rUS-w393dp-h852dp-xxhdpi")
    fun `English update buttons stack with the primary action above cancel`() {
        setContent {
            ModuleUpdateRunDialog(true, "Check for updates", downloading(), true, {}, {})
        }
        settle()
        val background = compose.onNodeWithText("Update in background").fetchSemanticsNode().boundsInRoot
        val cancel = compose.onNodeWithText("Cancel update").fetchSemanticsNode().boundsInRoot
        assertTrue(background.bottom < cancel.top)
        assertEquals(background.left, cancel.left, 0.5f)
        assertEquals(background.right, cancel.right, 0.5f)
    }

    @Test
    fun `back hides the dialog, the update keeps going and the notification shows progress`() {
        startManualCheck()
        pressBack()
        assertEquals("返回后弹窗应收起", 0, count("正在下载"))
        assertNotNull("更新应在后台继续", ModuleUpdateSession.running.value)
        val notification = progressNotification()
        assertNotNull("后台时应有进度通知", notification)
        assertEquals(28_925_340 / 1024, notification!!.extras.getInt(Notification.EXTRA_PROGRESS_MAX))
        assertEquals(300_000 / 1024, notification.extras.getInt(Notification.EXTRA_PROGRESS))
    }

    @Test
    fun `predictive back hides the dialog instead of leaving it stuck`() {
        startManualCheck()
        predictiveBack()
        assertEquals("预测性返回松手后弹窗应收起", 0, count("正在下载"))
        assertNotNull(ModuleUpdateSession.running.value)
        // 收起后页面能点：再显示也是正常的弹窗。
        ModuleUpdateSession.showDialog()
        settle()
        assertEquals(1, count("正在下载 0.3 / 27.6 MB"))
    }

    @Test
    fun `run in background hides the dialog and tapping the notification brings it back with real progress`() {
        startManualCheck()
        compose.onNodeWithText("后台更新").performClick()
        settle()
        assertEquals(0, count("正在下载"))

        val tap = progressNotification()!!.contentIntent
        val opened = shadowOf(tap).savedIntent
        assertEquals(ModuleUpdateSession.ACTION_SHOW_PROGRESS, opened.action)
        ModuleUpdateSession.handleIntent(Intent(opened))
        settle()
        assertEquals(1, count("正在下载 0.3 / 27.6 MB"))
    }

    @Test
    fun `failure in the background is still said in the bottom bar and the notification`() {
        startManualCheck()
        pressBack()
        result.complete(ModuleUpdater.Outcome.Failed("连接超时"))
        settle()
        assertEquals(1, count("检查更新失败：连接超时"))
        assertNull("失败后进度通知要收起", progressNotification())
        val failed = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications
            .single()
        assertEquals("连接超时", failed.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
    }

    @Test
    fun `cancel stops the update and removes the notification`() {
        startManualCheck()
        compose.onNodeWithText("取消更新").performClick()
        settle()
        assertNull(ModuleUpdateSession.running.value)
        assertEquals(0, count("正在下载"))
        assertNull(progressNotification())
        assertEquals("取消后不提示失败", 0, count("检查更新失败"))
    }

    @Test
    fun `cancel is disabled once installing has started`() {
        progressToReport = ModuleUpdateProgress(ModuleUpdateProgress.Stage.VERIFY, 0, 0)
        startManualCheckInstalling()
        compose.onNodeWithText("取消更新").assertIsNotEnabled()
        compose.onNodeWithText("后台更新").assertIsEnabled()
    }

    private fun startManualCheckInstalling() {
        val check = ModuleUpdateManualCheck(
            channel = { ModuleUpdateChannel.CANARY },
            update = { ModuleUpdateSession.runAndAwait(app, ModuleUpdater.Request.Auto) },
            checkStable = { error("开着自动更新不应只查正式版") },
        )
        setContent { LaunchedEffect(Unit) { check.start(this) } }
        settle()
        assertEquals(1, count("正在校验并安装"))
    }

    @Test
    fun `a scheduled update shows no dialog but a progress notification, tapping it shows the dialog`() {
        setContent {}
        runs.launch { ModuleUpdateSession.execute(app, 0, ModuleUpdater.Request.Auto, ModuleUpdateProgressNotifier(app)) }
        settle()
        assertEquals(0, count("正在下载"))
        assertNotNull(progressNotification())
        ModuleUpdateSession.handleIntent(Intent(ModuleUpdateSession.ACTION_SHOW_PROGRESS))
        settle()
        assertEquals(1, count("正在下载 0.3 / 27.6 MB"))
    }

    private fun showSwitchRow() {
        // 单测跑的是 Debug 包：所选通道和已装通道相同、「Debug 调试包」关着时显示「立即切换至 Release 包」。
        assumeTrue(BuildConfig.DEBUG)
        ModuleUpdatePrefs(app).apply {
            channel = ModuleUpdateChannel.STABLE
            debugPreferred = false
        }
        setContent { ModuleUpdateSettingsCard(installedChannel = ModuleUpdateChannel.STABLE) }
    }

    @Test
    fun `switch package uses the same dialog, back hides it and tapping the row brings it back`() {
        showSwitchRow()
        compose.onNodeWithText("立即切换至 Release 包").performClick()
        settle()
        assertEquals(1, count("正在下载 0.3 / 27.6 MB"))

        predictiveBack()
        assertEquals("返回后弹窗应收起", 0, count("正在下载"))

        // 还在下载时再点一次：重新显示进度，不重复开始。
        compose.onNodeWithText("立即切换至 Release 包").performClick()
        settle()
        assertEquals(1, count("正在下载 0.3 / 27.6 MB"))
        assertEquals(1, requests.size)
    }

    @Test
    fun `an unexpected error while switching closes the dialog and says it failed`() {
        throwInstead = IllegalStateException("中断")
        showSwitchRow()
        compose.onNodeWithText("立即切换至 Release 包").performClick()
        settle()
        assertEquals(0, count("正在下载"))
        assertNull(ModuleUpdateSession.running.value)
        assertEquals("切换失败：中断", ShadowToast.getTextOfLatestToast())
    }
}
