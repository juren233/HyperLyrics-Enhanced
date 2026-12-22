/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

import com.juren233.hyperlyricsenhanced.update.ModuleUpdateManualCheck.Result
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateManualCheck.StableCheck
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateManualCheck.State
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 关于页点版本号：立即检查一次模块更新。 */
@OptIn(ExperimentalCoroutinesApi::class)
class ModuleUpdateManualCheckTest {

    private var updateCalls = 0
    private var stableCalls = 0

    @Test
    fun `successful install can return before process replacement`() = runTest {
        val check = check(ModuleUpdateChannel.CANARY, update = { ModuleUpdater.Outcome.Installed })
        assertTrue(check.start(this))
        assertEquals(Result.Installed, finished(check))
    }

    private fun check(
        channel: ModuleUpdateChannel,
        update: suspend ((ModuleUpdateProgress) -> Unit) -> ModuleUpdater.Outcome = { ModuleUpdater.Outcome.UpToDate },
        stable: suspend () -> StableCheck = { StableCheck.UpToDate },
    ) = ModuleUpdateManualCheck(
        channel = { channel },
        update = { onProgress -> updateCalls++; update(onProgress) },
        checkStable = { stableCalls++; stable() },
    )

    private fun TestScope.finished(check: ModuleUpdateManualCheck): Result {
        advanceUntilIdle()
        return (check.state.value as State.Finished).result
    }

    @Test
    fun `auto update on and a newer version goes through the update flow with progress`() = runTest {
        val progress = ModuleUpdateProgress(ModuleUpdateProgress.Stage.DOWNLOAD_PATCH, 1, 2)
        val seen = mutableListOf<State>()
        val gate = CompletableDeferred<Unit>()
        val check = check(ModuleUpdateChannel.CANARY, update = { onProgress ->
            onProgress(progress)
            gate.await()
            ModuleUpdater.Outcome.InstallFailed("8.5.0-canary.36")
        })
        assertTrue(check.start(this))
        advanceUntilIdle()
        seen += check.state.value
        gate.complete(Unit)
        assertEquals(Result.InstallFailed("8.5.0-canary.36"), finished(check))
        assertEquals(State.Running(installing = true, progress = progress), seen.single())
        assertEquals(1, updateCalls)
        assertEquals(0, stableCalls)
    }

    @Test
    fun `auto update on and already newest says up to date`() = runTest {
        val check = check(ModuleUpdateChannel.STABLE, update = { ModuleUpdater.Outcome.UpToDate })
        check.start(this)
        assertEquals(Result.UpToDate, finished(check))
        assertEquals(1, updateCalls)
    }

    @Test
    fun `auto update off only reports the stable version and never installs`() = runTest {
        val check = check(ModuleUpdateChannel.OFF, stable = { StableCheck.Available("8.5.0") })
        check.start(this)
        assertEquals(Result.Available("8.5.0"), finished(check))
        assertEquals(0, updateCalls)
        assertEquals(1, stableCalls)
    }

    @Test
    fun `auto update off and stable already newest says up to date`() = runTest {
        val check = check(ModuleUpdateChannel.OFF, stable = { StableCheck.UpToDate })
        check.start(this)
        assertEquals(Result.UpToDate, finished(check))
        assertEquals(0, updateCalls)
    }

    @Test
    fun `tapping again while checking does not start a second check`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val check = check(ModuleUpdateChannel.STABLE, update = { gate.await(); ModuleUpdater.Outcome.UpToDate })
        assertTrue(check.start(this))
        advanceUntilIdle()
        assertFalse(check.start(this))
        assertFalse(check.start(this))
        gate.complete(Unit)
        assertEquals(Result.UpToDate, finished(check))
        assertEquals(1, updateCalls)
        // 结束后可以再点一次。
        check.dismiss()
        assertTrue(check.start(this))
        advanceUntilIdle()
        assertEquals(2, updateCalls)
    }

    @Test
    fun `no root and failures are reported instead of crashing`() = runTest {
        val noRoot = check(ModuleUpdateChannel.BETA, update = { ModuleUpdater.Outcome.NoRoot })
        noRoot.start(this)
        assertEquals(Result.NoRoot, finished(noRoot))

        val boom = check(ModuleUpdateChannel.BETA, update = { error("网络断了") })
        boom.start(this)
        assertEquals(Result.Failed("网络断了"), finished(boom))
    }
}
