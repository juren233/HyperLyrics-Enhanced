/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.update

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Looper
import android.os.PersistableBundle
import androidx.work.Configuration
import androidx.work.WorkManager
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.ui.MainActivity
import com.juren233.hyperlyricsenhanced.ui.navigation.PersistentRoutes
import com.juren233.hyperlyricsenhanced.ui.navigation.Route
import com.juren233.hyperlyricsenhanced.ui.page.main.OneTapRefreshRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
class ModuleUpdateRelaunchAndIntentTest {

    private val app: Application get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        runCatching { WorkManager.initialize(app, Configuration.Builder().build()) }
        OneTapRefreshRequest.consume()
        ModuleUpdateSession.resetForTest()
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
        OneTapRefreshRequest.consume()
        ModuleUpdateSession.resetForTest()
    }

    @Test
    fun `root installer keeps original command when relaunch disabled and traps SIGPIPE when enabled`() {
        val apk = File.createTempFile("hle-test-", ".apk").apply {
            writeBytes(ByteArray(1234))
            deleteOnExit()
        }
        val installer = RootPackageInstaller { _, _ -> RootCommandRunner.Result(0, "Success") }
        assertEquals("pm install -r -S 1234", installer.installCommand(apk, relaunchForeground = false))

        val relaunchCmd = installer.installCommand(apk, relaunchForeground = true)
        assertTrue(relaunchCmd.contains("trap '' PIPE"))
        assertTrue(relaunchCmd.contains("pm install -r -S 1234"))
        assertTrue(relaunchCmd.contains("grep -q 'Success'"))
        assertTrue(relaunchCmd.contains("am start --user current -n ${RootPackageInstaller.RELAUNCH_COMPONENT}"))
        assertTrue(relaunchCmd.contains("--ez ${RootPackageInstaller.EXTRA_MODULE_UPDATE_RELAUNCH} true"))
        assertTrue(relaunchCmd.contains("exit \$rc"))
    }

    @Test
    fun `prefs save and consume pending relaunch routes once`() {
        val prefs = ModuleUpdatePrefs(app)
        assertNull(prefs.consumePendingRelaunchRoutes())
        val routes = PersistentRoutes.encode(listOf(Route.Main, Route.Settings()))
        prefs.savePendingRelaunch(routes)
        assertTrue(prefs.pendingRelaunch)
        assertEquals(routes, prefs.consumePendingRelaunchRoutes())
        assertFalse(prefs.pendingRelaunch)
        assertNull(prefs.pendingRelaunchRoutes)
        assertNull(prefs.consumePendingRelaunchRoutes())
    }

    @Test
    fun `notification intent is still handled when persistedRoutes is present`() {
        val persisted = PersistentRoutes.encode(listOf(Route.Main, Route.Settings()))!!
        val persistentState = PersistableBundle().apply { putString("routes", persisted) }
        val intent = Intent(app, MainActivity::class.java)
            .putExtra(OneTapRefreshRequest.EXTRA_PACKAGES, arrayOf("com.apple.android.music"))

        val controller = Robolectric.buildActivity(MainActivity::class.java, intent)
        controller.get().onCreate(null, persistentState)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf("com.apple.android.music"), OneTapRefreshRequest.consume())
    }

    @Test
    fun `relaunch intent consumes saved routes into persistedRoutes`() {
        val saved = PersistentRoutes.encode(listOf(Route.Main, Route.Settings()))!!
        val prefs = ModuleUpdatePrefs(app)
        prefs.savePendingRelaunch(saved)

        val intent = Intent(app, MainActivity::class.java)
            .putExtra(RootPackageInstaller.EXTRA_MODULE_UPDATE_RELAUNCH, true)
        val controller = Robolectric.buildActivity(MainActivity::class.java, intent).create()
        val persistedField = MainActivity::class.java.getDeclaredField("persistedRoutes").apply { isAccessible = true }
        assertEquals(saved, persistedField.get(controller.get()))
        assertFalse(prefs.pendingRelaunch)
        assertNull(prefs.pendingRelaunchRoutes)
        controller.destroy()
    }
}
