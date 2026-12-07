/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.ui.page

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.JUnitCore
import org.junit.runner.Request
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/**
 * 「更新」分类出图测试（[ModuleUpdateSettingsPreviewTest]）跑完后，同一进程里排在它后面的界面测试改状态还要能重组。
 * 按全量单测的真实顺序复现：先跑出图测试的弹窗那组，紧接着跑一个界面测试，看 Compose 主线程调度器有没有被留下的任务卡住。
 */
class ModuleUpdateSettingsPreviewFollowUpTest {

    @Test
    fun aUiTestRunAfterThePreviewStillRecomposes() {
        val preview = JUnitCore().run(Request.method(ModuleUpdateSettingsPreviewTest::class.java, "a_previewDialogs"))
        assertTrue(preview.failures.joinToString { it.trace }, preview.wasSuccessful())
        // 出图只在带 -PhleTestResources 运行时才真画；平时被跳过，也就没有可复现的东西。
        assumeTrue("出图测试被跳过", preview.assumptionFailureCount == 0)

        System.setProperty(ENABLED, "true")
        try {
            val next = JUnitCore().run(NextUiTest::class.java)
            assertEquals(1, next.runCount)
            assertTrue(next.failures.joinToString { it.trace }, next.wasSuccessful())
        } finally {
            System.clearProperty(ENABLED)
        }
    }

    /** 排在出图测试后面的界面测试：改一次状态，内容要跟着重组。单独跑时跳过。 */
    @RunWith(RobolectricTestRunner::class)
    @Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    class NextUiTest {
        @Test
        fun stateChangeRecomposes() {
            assumeTrue(System.getProperty(ENABLED) == "true")
            assertNull("Compose 主线程调度器还有没跑的任务", ComposeMainDispatcher.pendingWork())
            val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
            val state = mutableStateOf(1)
            var composed = 0
            controller.get().setContent { composed = state.value }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            state.value = 2
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            assertEquals("改状态后没有重组", 2, composed)
            ComposeMainDispatcher.closeActivity(controller)
        }
    }

    private companion object {
        const val ENABLED = "hle.test.previewFollowUp"
    }
}
