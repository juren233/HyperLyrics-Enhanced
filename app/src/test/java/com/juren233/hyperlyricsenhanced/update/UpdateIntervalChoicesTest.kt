/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

import android.app.Application
import android.content.Context
import androidx.work.Configuration
import androidx.work.WorkManager
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.PrefsBridge
import com.juren233.hyperlyricsenhanced.common.PreferenceKeys
import com.juren233.hyperlyricsenhanced.provider.auto.ProviderAutoUpdatePolicy
import com.juren233.hyperlyricsenhanced.provider.auto.ProviderAutoUpdateScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 自动更新频率：模块是 1、12、24、48、72、168 小时加「自定义」（去掉 2 和 6），
 * 插件保留原有选项只在末尾加「自定义」；自定义按整数小时，范围 1–720，后台调度按所选值生效。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class UpdateIntervalChoicesTest {

    private lateinit var app: Application
    private lateinit var prefs: ModuleUpdatePrefs
    private val hourMs = 3_600_000L

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences(ModuleUpdatePrefs.PREF_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences(PreferenceKeys.PREF_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        PrefsBridge.init(app)
        prefs = ModuleUpdatePrefs(app)
    }

    /**
     * WorkManager 初始化要读 App 资源，只有带 -PhleTestResources 运行时才有；没有资源时跳过排期断言，
     * 只验证选项和存取。
     */
    private fun useWorkManager() {
        assumeTrue(runCatching { app.getString(R.string.module_update_title) }.isSuccess)
        runCatching { WorkManager.initialize(app, Configuration.Builder().build()) }
        WorkManager.getInstance(app).cancelAllWork().result.get()
    }

    private fun repeatHours(name: String): Long =
        WorkManager.getInstance(app).getWorkInfosForUniqueWork(name).get().single()
            .periodicityInfo!!.repeatIntervalMillis / hourMs

    @Test
    fun `module presets are 1 12 24 48 72 168 hours and default stays 12`() {
        assertEquals(listOf(1, 12, 24, 48, 72, 168), ModuleUpdatePrefs.INTERVAL_CHOICES)
        assertEquals(12, prefs.intervalHours)
    }

    @Test
    fun `module custom hours accept 1 to 720 and nothing else`() {
        prefs.intervalHours = 720
        assertEquals(720, prefs.intervalHours)
        prefs.intervalHours = 5
        assertEquals(5, prefs.intervalHours)
        assertThrows(IllegalArgumentException::class.java) { prefs.intervalHours = 0 }
        assertThrows(IllegalArgumentException::class.java) { prefs.intervalHours = 721 }
        assertEquals(5, prefs.intervalHours)
    }

    @Test
    fun `module users who picked 2 or 6 hours keep it after the upgrade`() {
        for (old in listOf(2, 6)) {
            app.getSharedPreferences(ModuleUpdatePrefs.PREF_NAME, Context.MODE_PRIVATE).edit()
                .putInt("interval_hours", old).commit()
            assertEquals(old, prefs.intervalHours)
        }
    }

    @Test
    fun `module background schedule follows the chosen hours`() {
        useWorkManager()
        prefs.channel = ModuleUpdateChannel.STABLE
        prefs.intervalHours = 48
        ModuleUpdateScheduler.refresh(app)
        assertEquals(48L, repeatHours("module_auto_update_periodic"))
        prefs.intervalHours = 100
        ModuleUpdateScheduler.refresh(app)
        assertEquals(100L, repeatHours("module_auto_update_periodic"))
        prefs.lastCheckMs = System.currentTimeMillis() - 99 * hourMs
        assertFalse(prefs.shouldCheckNow())
        prefs.lastCheckMs = System.currentTimeMillis() - 100 * hourMs
        assertTrue(prefs.shouldCheckNow())
    }

    @Test
    fun `plugin presets stay as they were`() {
        assertEquals(listOf(0, 1, 2, 6, 12, 24), ProviderAutoUpdatePolicy.CHOICE_HOURS)
        for (hours in ProviderAutoUpdatePolicy.CHOICE_HOURS) {
            ProviderAutoUpdatePolicy.putIntervalHours(hours)
            assertEquals(hours, ProviderAutoUpdatePolicy.intervalHours())
        }
    }

    @Test
    fun `plugin custom hours accept 1 to 720 and nothing else`() {
        ProviderAutoUpdatePolicy.putIntervalHours(36)
        assertEquals(36, ProviderAutoUpdatePolicy.intervalHours())
        ProviderAutoUpdatePolicy.putIntervalHours(720)
        assertEquals(720, ProviderAutoUpdatePolicy.intervalHours())
        assertThrows(IllegalArgumentException::class.java) { ProviderAutoUpdatePolicy.putIntervalHours(721) }
        assertThrows(IllegalArgumentException::class.java) { ProviderAutoUpdatePolicy.putIntervalHours(-1) }
        assertEquals(720, ProviderAutoUpdatePolicy.intervalHours())
    }

    @Test
    fun `plugin custom hours drive the checks`() {
        val now = 1_800_000_000_000L
        // 不超过一天：和原来一样，后台每 24 小时一次，打开 App 时按所选间隔补查。
        assertFalse(ProviderAutoUpdatePolicy.shouldCheckOnAppOpen(intervalHours = 9, nowMs = now, lastCheckMs = now - 9 * hourMs + 1))
        assertTrue(ProviderAutoUpdatePolicy.shouldCheckOnAppOpen(intervalHours = 9, nowMs = now, lastCheckMs = now - 9 * hourMs))
        assertEquals(24L, ProviderAutoUpdatePolicy.periodHours(9))
        assertEquals(72L, ProviderAutoUpdatePolicy.periodHours(72))
        useWorkManager()
        ProviderAutoUpdatePolicy.putIntervalHours(9)
        ProviderAutoUpdateScheduler.onAppOpened(app)
        assertEquals(24L, repeatHours("provider_auto_update_periodic"))
        // 超过一天：后台也按所选间隔，不再每天查。
        ProviderAutoUpdatePolicy.putIntervalHours(72)
        ProviderAutoUpdateScheduler.onAppOpened(app)
        assertEquals(72L, repeatHours("provider_auto_update_periodic"))
        assertFalse(ProviderAutoUpdatePolicy.shouldCheckOnAppOpen(intervalHours = 72, nowMs = now, lastCheckMs = now - 71 * hourMs))
        assertTrue(ProviderAutoUpdatePolicy.shouldCheckOnAppOpen(intervalHours = 72, nowMs = now, lastCheckMs = now - 72 * hourMs))
    }

    @Test
    fun `plugin presets keep their old schedule`() {
        for (hours in listOf(1, 2, 6, 12, 24)) assertEquals(24L, ProviderAutoUpdatePolicy.periodHours(hours))
        useWorkManager()
        ProviderAutoUpdatePolicy.putIntervalHours(ProviderAutoUpdatePolicy.INTERVAL_PERIODIC_ONLY)
        ProviderAutoUpdateScheduler.onAppOpened(app)
        assertEquals(24L, repeatHours("provider_auto_update_periodic"))
        assertFalse(ProviderAutoUpdatePolicy.shouldCheckOnAppOpen(intervalHours = 24, nowMs = 10 * 24 * hourMs, lastCheckMs = 0))
    }
}
