/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.ui.page.main

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.component.HeroCard
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import org.junit.After
import org.junit.Assert.assertEquals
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
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Notes

/**
 * 关于页版本号下面那行和主页「歌词源」头卡：自动更新开始下载安装后「有新版本 x」换成「正在更新 x」，
 * 没装上就换回来；换的时候走统一的展开收起过渡，不是一帧之内直接替换。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
class UpdatingNoteUiTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private var available by mutableStateOf<String?>("8.5.0-canary.36-250126")
    private var updating by mutableStateOf<String?>(null)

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
        assumeTrue(runCatching { RuntimeEnvironment.getApplication().getString(R.string.module_update_updating_version) }.isSuccess)
    }

    private fun show(content: @Composable () -> Unit) {
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent { ThemeUtils.MiuixThemeWrapper { content() } }
        compose.waitForIdle()
    }

    private fun count(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    private fun startThenFailUpdate(availableText: String, updatingText: String) {
        assertEquals(1, count(availableText))
        assertEquals(0, count(updatingText))

        compose.mainClock.autoAdvance = false
        updating = "8.5.0-canary.36-250126"
        compose.mainClock.advanceTimeBy(100)
        assertEquals("动画进行中「有新版本」还在收起", 1, count(availableText))
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(0, count(availableText))
        assertEquals(1, count(updatingText))

        // 没装上：换回「有新版本」。
        updating = null
        compose.mainClock.advanceTimeBy(100)
        assertEquals("动画进行中「正在更新」还在收起", 1, count(updatingText))
        compose.mainClock.advanceTimeBy(1_000)
        assertEquals(1, count(availableText))
        assertEquals(0, count(updatingText))
    }

    @Test
    fun `about page version line switches to updating and back`() {
        show {
            LazyColumn {
                aboutPageSections(
                    aboutAppVersion = "8.5.0-canary-250117",
                    availableUpdateVersion = available,
                    updatingVersion = updating,
                    aboutDeviceName = "",
                    aboutDeviceModel = "",
                    aboutOsVersion = "",
                    aboutAndroidVersion = "",
                    headerVersionAlpha = 1f,
                    headerVersionScale = 1f,
                    cardSurfaceRestoreProgress = 1f,
                    onHelpClick = {},
                    onLicensesClick = {},
                    onChangelogClick = {},
                    onContributorsClick = {},
                    onVersionClick = {},
                )
            }
        }
        startThenFailUpdate("有新版本：8.5.0-canary.36-250126", "正在更新 8.5.0-canary.36-250126")
    }

    @Test
    fun `home lyric source card switches to updating and back`() {
        show {
            HeroCard(
                title = "Lyricon",
                decorationIcon = MiuixIcons.Notes,
                animatedNotes = heroUpdateNotes(available, updating),
            )
        }
        startThenFailUpdate("有新版本 8.5.0-canary.36-250126", "正在更新 8.5.0-canary.36-250126")
    }
}
