/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import com.juren233.hyperlyricsenhanced.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** 「模块自动更新」首次从不开启切到任一通道时，发一次「自动更新已开启」通知。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN")
class AutoUpdateEnabledNoticeTest {

    private lateinit var app: Application
    private lateinit var prefs: ModuleUpdatePrefs
    private lateinit var manager: NotificationManager

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences(ModuleUpdatePrefs.PREF_NAME, 0).edit().clear().commit()
        prefs = ModuleUpdatePrefs(app)
        manager = app.getSystemService(NotificationManager::class.java)
    }

    /**
     * 发通知要取 App 文案，只有带 -PhleTestResources 运行时单测里才有资源；没有资源时跳过会发通知的用例，
     * 不发通知的用例（权限、重复开启）照常跑。
     */
    private fun assumeAppResources() =
        assumeTrue(runCatching { app.getString(R.string.module_update_enabled_notification_title) }.isSuccess)

    private fun grantNotifications() = shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    private fun denyNotifications() = shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)

    private fun enabledNotices(): List<Notification> =
        shadowOf(manager).allNotifications.filter {
            it.extras.getString(Notification.EXTRA_TITLE) == "自动更新已开启"
        }

    private fun switch(from: ModuleUpdateChannel, to: ModuleUpdateChannel) =
        ModuleUpdateNotifications.onChannelChanged(app, prefs, from, to)

    @Test
    fun `first switch from off to a channel posts the enabled notice once`() {
        assumeAppResources()
        grantNotifications()
        assertEquals(
            ModuleUpdateNotifications.EnabledNotice.POSTED,
            switch(ModuleUpdateChannel.OFF, ModuleUpdateChannel.STABLE),
        )
        val notice = enabledNotices().single()
        assertEquals("后台自动更新成功后会通知你", notice.extras.getString(Notification.EXTRA_TEXT))
        assertEquals("module_auto_update", notice.channelId)
        assertTrue(prefs.enabledNoticeShown)
    }

    @Test
    fun `switching between channels while enabled does not post again`() {
        assumeAppResources()
        grantNotifications()
        switch(ModuleUpdateChannel.OFF, ModuleUpdateChannel.STABLE)
        assertEquals(
            ModuleUpdateNotifications.EnabledNotice.NONE,
            switch(ModuleUpdateChannel.STABLE, ModuleUpdateChannel.BETA),
        )
        assertEquals(
            ModuleUpdateNotifications.EnabledNotice.NONE,
            switch(ModuleUpdateChannel.BETA, ModuleUpdateChannel.CANARY),
        )
        assertEquals(1, enabledNotices().size)
    }

    @Test
    fun `turning off and on again does not post a second time`() {
        assumeAppResources()
        grantNotifications()
        switch(ModuleUpdateChannel.OFF, ModuleUpdateChannel.CANARY)
        manager.cancelAll()
        assertEquals(
            ModuleUpdateNotifications.EnabledNotice.NONE,
            switch(ModuleUpdateChannel.CANARY, ModuleUpdateChannel.OFF),
        )
        assertEquals(
            ModuleUpdateNotifications.EnabledNotice.NONE,
            switch(ModuleUpdateChannel.OFF, ModuleUpdateChannel.STABLE),
        )
        assertTrue(enabledNotices().isEmpty())
    }

    @Test
    fun `without notification permission nothing is posted and permission is requested`() {
        denyNotifications()
        assertEquals(
            ModuleUpdateNotifications.EnabledNotice.REQUEST_PERMISSION,
            switch(ModuleUpdateChannel.OFF, ModuleUpdateChannel.STABLE),
        )
        assertTrue(enabledNotices().isEmpty())
        assertFalse(prefs.enabledNoticeShown)
    }

    @Test
    fun `permission denied at that moment posts nothing`() {
        denyNotifications()
        switch(ModuleUpdateChannel.OFF, ModuleUpdateChannel.STABLE)
        ModuleUpdateNotifications.onNotificationPermissionResult(app, prefs, granted = false)
        assertTrue(enabledNotices().isEmpty())
        assertFalse(prefs.enabledNoticeShown)
    }

    @Test
    fun `permission granted at that moment posts the notice`() {
        assumeAppResources()
        denyNotifications()
        switch(ModuleUpdateChannel.OFF, ModuleUpdateChannel.STABLE)
        grantNotifications()
        ModuleUpdateNotifications.onNotificationPermissionResult(app, prefs, granted = true)
        assertEquals(1, enabledNotices().size)
        assertTrue(prefs.enabledNoticeShown)
    }
}
