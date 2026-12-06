/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.main

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PermissionInfo
import com.juren233.hyperlyricsenhanced.common.InstalledAppsPermission
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderItem
import com.juren233.hyperlyricsenhanced.provider.ProviderCatalogEntry
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.OfficialProviderPendingRestartStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.SnackbarHostState

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class AppProcessRestarterTest {

    private lateinit var app: Application
    private lateinit var scopeJob: Job
    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        OfficialProviderPendingRestartStore.resetForTest()
        app = RuntimeEnvironment.getApplication()
        scopeJob = SupervisorJob()
        scope = CoroutineScope(scopeJob + Dispatchers.Unconfined)
    }

    @After
    fun tearDown() {
        scope.cancel()
        OfficialProviderPendingRestartStore.resetForTest()
    }

    private fun installApps(vararg packages: Pair<String, String>) {
        val shadowPm = shadowOf(app.packageManager)
        packages.forEach { (pkg, label) ->
            shadowPm.installPackage(
                PackageInfo().apply {
                    packageName = pkg
                    applicationInfo = ApplicationInfo().apply {
                        packageName = pkg
                        nonLocalizedLabel = label
                    }
                },
            )
        }
    }

    private fun installDeniedMiuiAppListPermission() {
        val shadowPm = shadowOf(app.packageManager)
        shadowPm.installPackage(
            PackageInfo().apply {
                packageName = "com.lbe.security.miui"
                applicationInfo = ApplicationInfo().apply {
                    packageName = "com.lbe.security.miui"
                }
                permissions = arrayOf(
                    PermissionInfo().apply {
                        name = InstalledAppsPermission.PERMISSION
                        packageName = "com.lbe.security.miui"
                    },
                )
            },
        )
    }

    private fun providerItem(id: String): OfficialProviderItem {
        val definition = requireNotNull(OfficialProviderCatalog.definitionForId(id))
        return OfficialProviderItem(
            catalog = ProviderCatalogEntry(
                id = definition.id,
                displayName = definition.displayName,
                targetPackages = definition.targetPackages.toList(),
                available = true,
                versionName = "1.0.10",
                versionCode = 10,
            ),
            installedVersionCode = 10,
            installedVersionName = "1.0.10",
            enabled = true,
        )
    }

    private fun awaitControllerJobs() {
        runBlocking {
            scopeJob.children.toList().forEach { it.join() }
        }
    }

    @Test
    fun `home one-tap refresh clears matching pending entries on success`() {
        installApps(
            "com.netease.cloudmusic" to "网易云音乐",
            "com.luna.music" to "汽水音乐",
        )
        OfficialProviderPendingRestartStore.record(providerItem("netease"), requiresScope = true)
        OfficialProviderPendingRestartStore.record(providerItem("qishui"), requiresScope = true)
        assertEquals(listOf("netease"), OfficialProviderPendingRestartStore.state.value.entries.map { it.pluginId })

        val killedBatches = mutableListOf<List<String>>()
        val controller = OneTapRefreshController(
            context = app,
            scope = scope,
            snackbarHostState = SnackbarHostState(),
            noRootMessage = "需要 Root 权限",
            killProcesses = { packages ->
                killedBatches += packages.toList()
                true
            },
        )

        controller.open()
        controller.confirm()
        controller.onDismissFinished()
        awaitControllerJobs()

        assertEquals(1, killedBatches.size)
        assertTrue(OneTapRefreshSelectionPolicy.SYSTEM_UI_PACKAGE in killedBatches.single())
        assertTrue("com.netease.cloudmusic" in killedBatches.single())
        assertTrue(OfficialProviderPendingRestartStore.state.value.entries.isEmpty())
    }

    @Test
    fun `home one-tap refresh failure or exception keeps pending entries`() = runBlocking {
        installApps("com.netease.cloudmusic" to "网易云音乐")
        OfficialProviderPendingRestartStore.record(providerItem("netease"), requiresScope = true)
        val snackbarHostState = SnackbarHostState()
        val controller = OneTapRefreshController(
            context = app,
            scope = scope,
            snackbarHostState = snackbarHostState,
            noRootMessage = "需要 Root 权限",
            killProcesses = { false },
        )

        controller.open()
        controller.confirm()
        controller.onDismissFinished()

        val snackbarData = snackbarHostState.newestSnackbarData()
        assertEquals(listOf("netease"), OfficialProviderPendingRestartStore.state.value.entries.map { it.pluginId })
        assertEquals("需要 Root 权限", snackbarData?.visuals?.message)
        snackbarData?.dismiss()
        awaitControllerJobs()

        val threwOk = restartAppProcesses(
            context = app,
            packages = listOf(OneTapRefreshSelectionPolicy.SYSTEM_UI_PACKAGE, "com.netease.cloudmusic"),
            killProcesses = { error("su unavailable") },
        )
        assertFalse(threwOk)
        assertEquals(listOf("netease"), OfficialProviderPendingRestartStore.state.value.entries.map { it.pluginId })
    }

    @Test
    fun `appleMusicOnly home refresh keeps other installed music app pending entries intact`() {
        installApps(
            "com.apple.android.music" to "Apple Music",
            "com.netease.cloudmusic" to "网易云音乐",
            "com.tencent.qqmusic" to "QQ音乐",
        )
        OfficialProviderPendingRestartStore.record(providerItem("applemusic"), requiresScope = true)
        OfficialProviderPendingRestartStore.record(providerItem("netease"), requiresScope = true)
        OfficialProviderPendingRestartStore.record(providerItem("qqmusic"), requiresScope = true)

        val killedBatches = mutableListOf<List<String>>()
        val controller = OneTapRefreshController(
            context = app,
            scope = scope,
            snackbarHostState = SnackbarHostState(),
            noRootMessage = "需要 Root 权限",
            killProcesses = { packages ->
                killedBatches += packages.toList()
                true
            },
        )

        controller.open(appleMusicOnly = true)
        controller.confirm()
        controller.onDismissFinished()
        awaitControllerJobs()

        assertEquals(
            listOf(listOf(OneTapRefreshSelectionPolicy.SYSTEM_UI_PACKAGE, "com.apple.android.music")),
            killedBatches,
        )
        assertEquals(
            listOf("netease", "qqmusic"),
            OfficialProviderPendingRestartStore.state.value.entries.map { it.pluginId },
        )
    }

    @Test
    fun `home system ui refresh without app list permission preserves netease and ignores qishui`() {
        installDeniedMiuiAppListPermission()
        installApps(
            "com.luna.music" to "汽水音乐",
            "com.netease.cloudmusic" to "网易云音乐",
        )
        val permission = InstalledAppsPermission.resolve(app)
        assertEquals(InstalledAppsPermission.PERMISSION, permission)
        assertFalse(InstalledAppsPermission.isGranted(app, permission))

        OfficialProviderPendingRestartStore.record(providerItem("qishui"), requiresScope = true)
        OfficialProviderPendingRestartStore.record(providerItem("netease"), requiresScope = true)
        assertEquals(listOf("netease"), OfficialProviderPendingRestartStore.state.value.entries.map { it.pluginId })

        val killedBatches = mutableListOf<List<String>>()
        val controller = OneTapRefreshController(
            context = app,
            scope = scope,
            snackbarHostState = SnackbarHostState(),
            noRootMessage = "需要 Root 权限",
            killProcesses = { packages ->
                killedBatches += packages.toList()
                true
            },
        )

        controller.open(preselectedPackages = listOf(OneTapRefreshSelectionPolicy.SYSTEM_UI_PACKAGE))
        controller.confirm()
        controller.onDismissFinished()
        awaitControllerJobs()

        assertEquals(listOf(listOf(OneTapRefreshSelectionPolicy.SYSTEM_UI_PACKAGE)), killedBatches)
        assertEquals(listOf("netease"), OfficialProviderPendingRestartStore.state.value.entries.map { it.pluginId })
    }

    @Test
    fun `log analysis restart clears matching pending entry on music app restart and retains on partial restart`() = runBlocking {
        installApps(
            "com.tencent.qqmusic" to "QQ音乐",
            "com.miui.player" to "小米音乐",
        )
        OfficialProviderPendingRestartStore.record(providerItem("qqmusic"), requiresScope = true)

        assertTrue(
            restartAppProcesses(
                context = app,
                packages = listOf("com.tencent.qqmusic"),
                killProcesses = { true },
            ),
        )
        assertEquals(listOf("qqmusic"), OfficialProviderPendingRestartStore.state.value.entries.map { it.pluginId })

        assertTrue(
            restartAppProcesses(
                context = app,
                packages = listOf("com.miui.player"),
                killProcesses = { true },
            ),
        )
        assertEquals(listOf("qqmusic"), OfficialProviderPendingRestartStore.state.value.entries.map { it.pluginId })

        assertTrue(
            restartAppProcesses(
                context = app,
                packages = listOf(
                    "com.tencent.qqmusic",
                    "com.miui.player",
                ),
                killProcesses = { true },
            ),
        )
        assertTrue(OfficialProviderPendingRestartStore.state.value.entries.isEmpty())
    }

    @Test
    fun `restartAppProcesses skips installed app lookup when pending store is empty`() = runBlocking {
        var lookupCalls = 0
        val ok = restartAppProcesses(
            context = app,
            packages = listOf(OneTapRefreshSelectionPolicy.SYSTEM_UI_PACKAGE),
            installedMusicPackages = {
                lookupCalls++
                emptySet()
            },
            killProcesses = { true },
        )

        assertTrue(ok)
        assertEquals(0, lookupCalls)
    }
}
