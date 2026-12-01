/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.work.Configuration
import androidx.work.WorkManager
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.MainActivity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
import java.time.Duration

/** 点「模块已更新」通知进应用：首页要弹出一键刷新面板。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
class ModuleUpdatedNotificationOneTapTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val controllers = mutableListOf<ActivityController<MainActivity>>()

    @Before
    fun setUp() {
        assumeTrue(runCatching { app.getString(R.string.title_one_tap_refresh) }.isSuccess)
        runCatching { WorkManager.initialize(app, Configuration.Builder().build()) }
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        app.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE).edit()
            .clear()
            .putBoolean(UIConstants.KEY_SETUP_COMPLETED, true)
            .putString(UIConstants.KEY_SETUP_FLOW_VERSION_NAME, "8.3.0")
            .putLong(UIConstants.KEY_LAST_SEEN_VERSION, BuildConfig.VERSION_CODE.toLong())
            .commit()
        app.getSharedPreferences(ModuleUpdatePrefs.PREF_NAME, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @After
    fun tearDown() {
        controllers.forEach { runCatching { ComposeMainDispatcher.closeActivity(it) } }
    }

    /** 模拟新版本进程收到 MY_PACKAGE_REPLACED 后发出的通知，取出点按时启动的 Intent。 */
    private fun updatedNotificationIntent(): Intent {
        ModuleUpdatePrefs(app).pendingVersionCode = BuildConfig.VERSION_CODE.toLong()
        ModuleUpdateCompletion.onPackageReplaced(app)
        val manager = app.getSystemService(NotificationManager::class.java)
        val notification = shadowOf(manager).allNotifications
            .firstOrNull { shadowOf(it).contentTitle == app.getString(R.string.module_update_notification_title) }
        assertNotNull("应发出「模块已更新」通知", notification)
        return shadowOf(notification!!.contentIntent).savedIntent
    }

    private fun launch(intent: Intent): ActivityController<MainActivity> =
        Robolectric.buildActivity(MainActivity::class.java, intent).setup().also {
            controllers += it
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
            compose.waitForIdle()
        }

    private fun oneTapShown() = compose.onAllNodesWithText(app.getString(R.string.title_one_tap_refresh)).fetchSemanticsNodes().size

    @Test
    fun `tapping the notification on a cold start opens one tap refresh`() {
        launch(updatedNotificationIntent())
        assertEquals(1, oneTapShown())
    }

    /**
     * 应用开着时下拉通知栏点「模块已更新」：系统先让旧首页进入暂停，再新建一个首页（NEW_TASK | CLEAR_TASK），
     * 新首页建好后旧首页才被销毁。这段时间旧首页还在出帧，一键刷新面板要弹在新首页上，不能被旧首页拿走。
     */
    @Test
    fun `tapping the notification while the app is open in front opens one tap refresh on the new page`() {
        val old = launch(Intent(app, MainActivity::class.java))
        assertEquals(0, oneTapShown())

        old.pause()
        val fresh = Robolectric.buildActivity(MainActivity::class.java, updatedNotificationIntent()).create()
        controllers += fresh
        // 新首页建好、还没显示时，旧首页仍在屏幕上照常出帧。
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        compose.waitForIdle()
        fresh.start().postCreate(null).resume().visible()
        ComposeMainDispatcher.closeActivity(old)
        controllers -= old
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
        compose.waitForIdle()

        assertEquals("新首页应弹出一键刷新", 1, oneTapShown())
    }
}
