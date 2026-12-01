/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.ui.page

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateChannel
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateManualCheck
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateManualCheck.StableCheck
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateProgress
import com.juren233.hyperlyricsenhanced.update.ModuleUpdater
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState

/**
 * 关于页点版本号后的提示：
 * - 没开自动更新、有新版本：不弹窗、不 toast、不出提示条，只靠版本号下面那行「有新版本：x」；检查过程中也不弹窗；
 * - 已是最新、检查失败：在应用内底部提示条里说，不用 toast；
 * - 开着自动更新：检查和安装过程仍显示进度弹窗。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
class ModuleUpdateManualCheckFeedbackTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private var controller: ActivityController<ComponentActivity>? = null

    /** 关掉 Activity、跑完收尾任务，别把没跑完的动画和提示条计时留给后面的测试类。 */
    @After
    fun tearDown() {
        compose.mainClock.autoAdvance = true
        controller?.let(ComposeMainDispatcher::closeActivity)
    }

    @Before
    fun setUp() {
        // 界面要取 App 文案，只有带 -PhleTestResources 运行时才有资源；平时跳过。
        assumeTrue(runCatching { RuntimeEnvironment.getApplication().getString(R.string.module_update_up_to_date) }.isSuccess)
        ShadowToast.reset()
    }

    private fun show(check: ModuleUpdateManualCheck) {
        compose.mainClock.autoAdvance = false
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                val host = remember { SnackbarHostState() }
                Box(Modifier.fillMaxSize()) {
                    ModuleUpdateManualCheckDialogs(check = check, snackbarHostState = host)
                    SnackbarHost(state = host, modifier = Modifier.align(Alignment.BottomCenter))
                }
                LaunchedEffect(Unit) { check.start(this) }
            }
        }
        compose.mainClock.advanceTimeBy(600)
    }

    private fun count(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().size

    private fun check(
        channel: ModuleUpdateChannel,
        update: suspend ((ModuleUpdateProgress) -> Unit) -> ModuleUpdater.Outcome = { ModuleUpdater.Outcome.UpToDate },
        checkStable: suspend () -> StableCheck = { StableCheck.UpToDate },
    ) = ModuleUpdateManualCheck(channel = { channel }, update = update, checkStable = checkStable)

    @Test
    fun `auto update off and a newer stable version shows no dialog, toast or bar`() {
        show(check(ModuleUpdateChannel.OFF, checkStable = { StableCheck.Available("8.5.0-250120") }))
        assertEquals(0, count("有新版本"))
        assertEquals(0, count("去开启"))
        assertEquals(0, count("已是最新版本"))
        assertEquals(0, count("检查更新失败"))
        assertNull(ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `auto update off shows no dialog while checking`() {
        val pending = CompletableDeferred<StableCheck>()
        show(check(ModuleUpdateChannel.OFF, checkStable = { pending.await() }))
        assertEquals(0, count("检查更新"))
        assertEquals(0, count("正在检查"))
    }

    @Test
    fun `already newest is said in the bottom bar, not a toast`() {
        show(check(ModuleUpdateChannel.OFF))
        assertEquals(1, count("已是最新版本"))
        assertNull(ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `the bottom bar stays for 3 seconds`() {
        show(check(ModuleUpdateChannel.OFF))
        assertEquals(1, count("已是最新版本"))
        compose.mainClock.advanceTimeBy(2_500)
        assertEquals("2.5 秒时提示条应还在", 1, count("已是最新版本"))
        compose.mainClock.advanceTimeBy(1_500)
        assertEquals("超过 3 秒后提示条应收起", 0, count("已是最新版本"))
    }

    @Test
    fun `already newest with auto update on is said in the bottom bar too`() {
        show(check(ModuleUpdateChannel.STABLE, update = { ModuleUpdater.Outcome.UpToDate }))
        assertEquals(1, count("已是最新版本"))
        assertNull(ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `a failed check is said in the bottom bar with its reason, not a toast`() {
        show(check(ModuleUpdateChannel.OFF, checkStable = { StableCheck.Failed("正式版（连接超时）") }))
        assertEquals(1, count("检查更新失败：正式版（连接超时）"))
        assertNull(ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `a failed update check with auto update on is said in the bottom bar too`() {
        show(check(ModuleUpdateChannel.CANARY, update = { ModuleUpdater.Outcome.Failed("Canary（HTTP 503）") }))
        assertEquals(1, count("检查更新失败：Canary（HTTP 503）"))
        assertNull(ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun `auto update on still shows the progress dialog while checking and installing`() {
        val pending = CompletableDeferred<ModuleUpdater.Outcome>()
        show(
            check(ModuleUpdateChannel.CANARY, update = { onProgress ->
                onProgress(ModuleUpdateProgress(ModuleUpdateProgress.Stage.DOWNLOAD_PATCH, 524_288, 983_040))
                pending.await()
            }),
        )
        assertEquals(1, count("检查更新"))
    }
}
