/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** 交给后台任务的更新请求要原样带过去：切换通道还要记得是哪个通道、哪种包。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ModuleUpdateRunWorkerTest {

    @Test
    fun `every kind of update request survives the hand-off to the background task`() {
        listOf(
            ModuleUpdater.Request.Auto,
            ModuleUpdater.Request.SwitchVariant(ModuleBuildVariant.RELEASE),
            ModuleUpdater.Request.SwitchVariant(ModuleBuildVariant.DEBUG),
            ModuleUpdater.Request.SwitchChannel(ModuleUpdateChannel.STABLE, ModuleBuildVariant.DEBUG),
            ModuleUpdater.Request.SwitchChannel(ModuleUpdateChannel.BETA, ModuleBuildVariant.RELEASE),
            ModuleUpdater.Request.SwitchChannel(ModuleUpdateChannel.CANARY, ModuleBuildVariant.DEBUG),
        ).forEach { request ->
            assertEquals(request, ModuleUpdateRunWorker.decode(ModuleUpdateRunWorker.encode(7L, request)))
        }
    }
}
