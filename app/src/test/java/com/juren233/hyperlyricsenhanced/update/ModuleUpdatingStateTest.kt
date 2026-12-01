/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

import android.app.Application
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.utils.AvailableUpdate
import com.juren233.hyperlyricsenhanced.utils.UpdateData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * 开着自动更新、检测到新版本开始下载安装时（点版本号和后台到点检查走的是同一个 ModuleUpdater.run），
 * 主页头卡和关于页的「有新版本 x」改成「正在更新 x」；没装上就改回「有新版本 x」。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ModuleUpdatingStateTest {

    private lateinit var app: Application
    private val newerCode = BuildConfig.VERSION_CODE.toLong() + 10
    private val sha = "a".repeat(64)

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences(ModuleUpdatePrefs.PREF_NAME, 0).edit().clear().commit()
        // 别的用例前台检查时记下的更新信息不能带进来。
        ModuleUpdateInfoCache.shared.clear()
        ModuleUpdatePrefs(app).channel = ModuleUpdateChannel.CANARY
        // Robolectric 里没有已安装的 APK 路径，给一个临时文件代替。
        app.applicationInfo.sourceDir = File.createTempFile("installed", ".apk").apply { deleteOnExit() }.absolutePath
        UpdateData.resetForTest()
    }

    private val canaryManifest = Json.encodeToString(
        UpdateManifest.serializer(),
        UpdateManifest(
            schema = 1,
            channel = "canary",
            tag = "canary",
            versionName = "8.5.0-canary.36",
            versionCode = newerCode,
            variants = mapOf(
                "debug" to VariantManifest(
                    full = ReleaseFile("HyperLyrics.Enhanced-debug-v8.5.0-canary.36-$newerCode.apk", 1_000, sha),
                    slim = SlimTarget(2_000, sha),
                ),
            ),
        ),
    )

    /** 假的 GitHub：Canary 有新版本；Beta、正式版由发布接口确认没有 manifest。下载时记下当时的「正在更新」，然后按给定的方式结束。 */
    private inner class FakeGitHub(val onDownload: () -> Unit) : TextFetcher, ReleaseApi, ReleaseDownloader {
        var updatingDuringDownload: AvailableUpdate? = null
        override fun fetch(url: String): String? =
            if (url.endsWith("/releases/download/canary/update-manifest.json")) canaryManifest else null
        override fun get(path: String): String = when (path) {
            "releases/latest" -> """{"tag_name":"v8.4.1","assets":[{"name":"HyperLyrics.Enhanced-release-v8.4.1-241011.apk"}]}"""
            ModuleUpdateSources.RELEASE_LIST_PATH -> "[]"
            else -> throw HttpStatusException(404)
        }
        override fun download(url: String, destination: File, expectedSize: Long, onProgress: (Long) -> Unit) {
            updatingDuringDownload = UpdateData.updating.value
            onDownload()
        }
    }

    private fun run(github: FakeGitHub, request: ModuleUpdater.Request = ModuleUpdater.Request.Auto) = runBlocking {
        ModuleUpdater.run(
            app,
            request,
            hasRoot = { true },
            fetcher = github,
            api = github,
            downloader = github,
            installer = { error("不应走到安装") },
        )
    }

    @Test
    fun `while downloading the new version the app says it is updating to that version`() {
        val github = FakeGitHub { throw IOException("连接超时") }
        run(github)
        assertEquals("8.5.0-canary.36-$newerCode", github.updatingDuringDownload?.displayVersion)
    }

    @Test
    fun `when the update fails it goes back to new version available`() {
        val outcome = run(FakeGitHub { throw IOException("连接超时") })
        assertTrue(outcome is ModuleUpdater.Outcome.Failed)
        assertNull(UpdateData.updating.value)
        assertEquals("8.5.0-canary.36-$newerCode", UpdateData.availableUpdate.value?.displayVersion)
    }

    @Test
    fun `when the download is interrupted it goes back to new version available`() {
        runCatching { run(FakeGitHub { throw IllegalStateException("中断") }) }
        assertNull(UpdateData.updating.value)
    }

    @Test
    fun `cancelling during the download stops it right away, clears temp files and goes back to new version available`() = runBlocking {
        val github = FakeGitHub {}
        val started = CompletableDeferred<Unit>()
        val cancelled = AtomicBoolean(false)
        val chunksAfterCancel = AtomicInteger(0)
        val downloader = ReleaseDownloader { _, destination, _, onProgress ->
            destination.writeBytes(ByteArray(64))
            started.complete(Unit)
            repeat(200) { chunk ->
                Thread.sleep(10)
                if (cancelled.get()) chunksAfterCancel.incrementAndGet()
                onProgress(chunk * 64L)
            }
        }
        val run = async(Dispatchers.Default) {
            ModuleUpdater.run(
                app,
                ModuleUpdater.Request.Auto,
                hasRoot = { true },
                fetcher = github,
                api = github,
                downloader = downloader,
                installer = { error("不应走到安装") },
            )
        }
        started.await()
        val workRoot = File(app.cacheDir, "module-update")
        assertTrue("下载中应有临时文件", workRoot.walk().any { it.isFile })
        cancelled.set(true)
        run.cancel()
        assertTrue(runCatching { run.await() }.exceptionOrNull() is CancellationException)
        assertTrue("取消后下载应马上停，实际又收了 ${chunksAfterCancel.get()} 段", chunksAfterCancel.get() <= 1)
        assertTrue("取消后临时文件应清掉", workRoot.walk().none { it.isFile })
        assertNull(UpdateData.updating.value)
        assertEquals("8.5.0-canary.36-$newerCode", UpdateData.availableUpdate.value?.displayVersion)
    }

    @Test
    fun `switching to the other package is not shown as updating`() {
        val github = FakeGitHub { throw IOException("连接超时") }
        run(github, ModuleUpdater.Request.SwitchVariant(ModuleBuildVariant.DEBUG))
        assertNull(github.updatingDuringDownload)
    }
}
