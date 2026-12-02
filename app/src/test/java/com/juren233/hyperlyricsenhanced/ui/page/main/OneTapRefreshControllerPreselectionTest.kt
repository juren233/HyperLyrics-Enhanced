/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.ui.page.main

import android.app.Application
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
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
class OneTapRefreshControllerPreselectionTest {

    private lateinit var app: Application
    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val shadowPm = shadowOf(app.packageManager)
        listOf(
            "com.netease.cloudmusic" to "网易云音乐",
            "com.tencent.qqmusic" to "QQ音乐",
            "com.luna.music" to "汽水音乐",
        ).forEach { (pkg, label) ->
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

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun newController() = OneTapRefreshController(
        context = app,
        scope = scope,
        snackbarHostState = SnackbarHostState(),
        noRootMessage = "需要 Root 权限",
    )

    @Test
    fun `open with only system ui preselects system ui alone`() {
        val controller = newController()

        controller.open(preselectedPackages = listOf(OneTapRefreshSelectionPolicy.SYSTEM_UI_PACKAGE))

        assertTrue(controller.showDialog)
        assertEquals(setOf(OneTapRefreshSelectionPolicy.SYSTEM_UI_ID), controller.selectedIds)
    }

    @Test
    fun `open with system ui and music app preselects both without selecting all apps`() {
        val controller = newController()

        controller.open(
            preselectedPackages = listOf(
                OneTapRefreshSelectionPolicy.SYSTEM_UI_PACKAGE,
                "com.netease.cloudmusic",
            ),
        )

        assertEquals(
            setOf(OneTapRefreshSelectionPolicy.SYSTEM_UI_ID, "com.netease.cloudmusic"),
            controller.selectedIds,
        )
    }

    @Test
    fun `open with notification music app only preserves existing single app preselection`() {
        val controller = newController()

        controller.open(preselectedPackages = listOf("com.tencent.qqmusic"))

        assertEquals(setOf("com.tencent.qqmusic"), controller.selectedIds)
    }

    @Test
    fun `open with empty or null preselection falls back to default selection`() {
        val controller = newController()

        controller.open(preselectedPackages = emptyList())
        assertEquals(
            setOf(
                OneTapRefreshSelectionPolicy.SYSTEM_UI_ID,
                OneTapRefreshSelectionPolicy.ALL_MUSIC_APPS_ID,
            ),
            controller.selectedIds,
        )

        controller.open(preselectedPackages = null)
        assertEquals(
            setOf(
                OneTapRefreshSelectionPolicy.SYSTEM_UI_ID,
                OneTapRefreshSelectionPolicy.ALL_MUSIC_APPS_ID,
            ),
            controller.selectedIds,
        )
    }
}
