/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

import android.app.Application
import com.juren233.hyperlyricsenhanced.BuildConfig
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

/**
 * 装的包和「模块自动更新」选的通道不同时，设置页点「立即切换至某通道版本」：
 * 当前构建号比所选通道最新的构建号还新就不能切（会降级）；否则（相等也可以）下载所选通道的版本，
 * 包类型跟随「Debug 调试包」。走真实的 ModuleUpdater.run，只替换 root 判断和网络。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ModuleChannelSwitchTest {

    private lateinit var app: Application
    private val installedCode = BuildConfig.VERSION_CODE.toLong()
    private val sha = "a".repeat(64)
    private val stableManifestUrl = "https://github.com/juren233/HyperLyrics-Enhanced/releases/latest/download/update-manifest.json"

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences(ModuleUpdatePrefs.PREF_NAME, 0).edit().clear().commit()
        // 别的用例前台检查时记下的更新信息不能带进来。
        ModuleUpdateInfoCache.shared.clear()
        ModuleUpdatePrefs(app).channel = ModuleUpdateChannel.STABLE
        app.applicationInfo.sourceDir = File.createTempFile("installed", ".apk").apply { deleteOnExit() }.absolutePath
    }

    private fun stableManifest(code: Long) = Json.encodeToString(
        UpdateManifest.serializer(),
        UpdateManifest(
            schema = 1,
            channel = "stable",
            tag = "v8.5.0",
            versionName = "8.5.0",
            versionCode = code,
            variants = listOf("release", "debug").associateWith { key ->
                VariantManifest(
                    full = ReleaseFile("HyperLyrics.Enhanced-$key-v8.5.0-$code.apk", 1_000, sha),
                    slim = SlimTarget(2_000, sha),
                )
            },
        ),
    )

    /** 假的 GitHub：正式版发布里的 manifest 由 [stable] 给出；下载时记下地址，然后断网结束。 */
    private class FakeGitHub(val stable: () -> String?) : TextFetcher, ReleaseApi, ReleaseDownloader {
        val downloads = mutableListOf<String>()
        override fun fetch(url: String): String? = stable()
        override fun get(path: String): String = throw HttpStatusException(503)
        override fun download(url: String, destination: File, expectedSize: Long, onProgress: (Long) -> Unit) {
            downloads += url
            throw IOException("连接超时")
        }
    }

    private fun switch(github: FakeGitHub, debugPreferred: Boolean = false): ModuleUpdater.Outcome {
        ModuleUpdatePrefs(app).debugPreferred = debugPreferred
        val variant = ModuleBuildVariant.wanted(ModuleUpdatePrefs(app).channel, debugPreferred)
        return runBlocking {
            ModuleUpdater.run(
                app,
                ModuleUpdater.Request.SwitchChannel(ModuleUpdateChannel.STABLE, variant),
                hasRoot = { true },
                fetcher = github,
                api = github,
                downloader = github,
                installer = { error("不应走到安装") },
            )
        }
    }

    @Test
    fun `current build newer than the chosen channel is a downgrade and nothing is downloaded`() {
        val github = FakeGitHub { stableManifest(installedCode - 5) }
        val outcome = switch(github)
        assertEquals(ModuleUpdater.Outcome.Downgrade("8.5.0", installedCode - 5), outcome)
        assertTrue(github.downloads.isEmpty())
    }

    @Test
    fun `same build number in the chosen channel can be switched to`() {
        val github = FakeGitHub { stableManifest(installedCode) }
        switch(github)
        assertEquals(1, github.downloads.size)
    }

    @Test
    fun `newer build follows the debug package choice`() {
        val release = FakeGitHub { stableManifest(installedCode + 5) }
        switch(release, debugPreferred = false)
        assertTrue(release.downloads.single(), release.downloads.single().endsWith("HyperLyrics.Enhanced-release-v8.5.0-${installedCode + 5}.apk"))

        val debug = FakeGitHub { stableManifest(installedCode + 5) }
        switch(debug, debugPreferred = true)
        assertTrue(debug.downloads.single(), debug.downloads.single().endsWith("HyperLyrics.Enhanced-debug-v8.5.0-${installedCode + 5}.apk"))
    }

    @Test
    fun `failing to read the chosen channel is a failure, not a downgrade`() {
        val github = FakeGitHub { throw IOException("断网") }
        val outcome = switch(github)
        assertTrue("应当提示失败，实际 $outcome", outcome is ModuleUpdater.Outcome.Failed)
        assertNull(github.downloads.firstOrNull())
    }
}
