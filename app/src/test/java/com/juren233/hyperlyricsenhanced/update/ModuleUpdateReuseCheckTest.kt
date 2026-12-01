/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

import android.app.Application
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.utils.UpdateData
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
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
 * 应用回到前台时已经查过一次（关于页显示「有新版本」），这时点版本号或立即切换，
 * 直接拿查到的更新信息开始下载，不再把各通道的更新信息重新读一遍。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ModuleUpdateReuseCheckTest {

    private lateinit var app: Application
    private val installedCode = BuildConfig.VERSION_CODE.toLong()
    private val newerCode = installedCode + 10
    private val sha = "a".repeat(64)

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences(ModuleUpdatePrefs.PREF_NAME, 0).edit().clear().commit()
        app.applicationInfo.sourceDir = File.createTempFile("installed", ".apk").apply { deleteOnExit() }.absolutePath
        ModuleUpdateInfoCache.shared.clear()
        UpdateData.resetForTest()
    }

    private var nowMs = 1_000_000L
    private val cache = ModuleUpdateInfoCache(clock = { nowMs })

    private fun manifest(channel: String, tag: String, versionName: String, code: Long, vararg variants: String) =
        Json.encodeToString(
            UpdateManifest.serializer(),
            UpdateManifest(
                schema = 1,
                channel = channel,
                tag = tag,
                versionName = versionName,
                versionCode = code,
                variants = variants.associateWith { key ->
                    VariantManifest(
                        full = ReleaseFile("HyperLyrics.Enhanced-$key-v$versionName-$code.apk", 1_000, sha),
                        slim = SlimTarget(2_000, sha),
                    )
                },
            ),
        )

    /**
     * 假的 GitHub：[canaryCode] 是 Canary 当前最新的构建号，[stableCode] 是正式版的。
     * 记下读更新信息的次数、每次下载时已经读了几次，以及下载了哪些文件；下载一律失败，走不到安装。
     */
    private inner class FakeGitHub(var canaryCode: Long = newerCode, var stableCode: Long? = null) :
        TextFetcher, ReleaseApi, ReleaseDownloader {
        var infoRequests = 0
        val infoRequestsAtDownload = mutableListOf<Int>()
        val downloaded = mutableListOf<String>()

        override fun fetch(url: String): String? {
            infoRequests++
            return when {
                url.endsWith("/releases/download/canary/update-manifest.json") ->
                    manifest("canary", "canary", "8.5.0-canary.${canaryCode - installedCode}", canaryCode, "debug")
                url.endsWith("/releases/latest/download/update-manifest.json") ->
                    stableCode?.let { manifest("stable", "v8.5.0", "8.5.0", it, "release", "debug") }
                else -> null
            }
        }

        override fun get(path: String): String {
            infoRequests++
            return when (path) {
                "releases/latest" ->
                    if (stableCode == null) {
                        """{"tag_name":"v8.4.1","assets":[{"name":"HyperLyrics.Enhanced-release-v8.4.1-241011.apk"}]}"""
                    } else {
                        """{"tag_name":"v8.5.0","assets":[{"name":"update-manifest.json"}]}"""
                    }
                ModuleUpdateSources.RELEASE_LIST_PATH -> "[]"
                else -> throw HttpStatusException(404)
            }
        }

        override fun download(url: String, destination: File, expectedSize: Long, onProgress: (Long) -> Unit) {
            infoRequestsAtDownload += infoRequests
            downloaded += url.substringAfterLast('/')
            throw IOException("连接超时")
        }
    }

    private fun foregroundCheck(
        github: FakeGitHub,
        channel: ModuleUpdateChannel,
        infoCache: ModuleUpdateInfoCache = ModuleUpdateInfoCache.shared,
    ) = runBlocking {
        val prefs = ModuleUpdatePrefs(app)
        UpdateData.check(
            channel = channel,
            variant = prefs.wantedVariant,
            currentVersionName = BuildConfig.VERSION_NAME,
            currentVersionCode = installedCode,
            fetcher = github,
            api = github,
            infoCache = infoCache,
        ).getOrThrow()
    }

    private fun clickUpdate(
        github: FakeGitHub,
        request: ModuleUpdater.Request = ModuleUpdater.Request.Auto,
        infoCache: ModuleUpdateInfoCache = ModuleUpdateInfoCache.shared,
    ) = runBlocking {
        ModuleUpdater.run(
            app,
            request,
            hasRoot = { true },
            fetcher = github,
            api = github,
            downloader = github,
            installer = { error("不应走到安装") },
            infoCache = infoCache,
        )
    }

    @Test
    fun `after new version is shown, clicking the version starts downloading without checking again`() {
        ModuleUpdatePrefs(app).channel = ModuleUpdateChannel.CANARY
        val github = FakeGitHub()
        assertEquals(newerCode, foregroundCheck(github, ModuleUpdateChannel.CANARY)?.versionCode)
        val afterCheck = github.infoRequests

        clickUpdate(github)

        assertEquals("下载前不应再读更新信息", afterCheck, github.infoRequestsAtDownload.first())
        assertTrue(github.downloaded.first().endsWith("-$newerCode.apk"))
    }

    @Test
    fun `turning on the debug package after the check still downloads without checking again`() {
        val prefs = ModuleUpdatePrefs(app)
        prefs.channel = ModuleUpdateChannel.STABLE
        val github = FakeGitHub(stableCode = newerCode)
        foregroundCheck(github, ModuleUpdateChannel.STABLE)
        val afterCheck = github.infoRequests
        prefs.debugPreferred = true

        clickUpdate(github)

        assertEquals(afterCheck, github.infoRequestsAtDownload.first())
        assertEquals("HyperLyrics.Enhanced-debug-v8.5.0-$newerCode.apk", github.downloaded.first())
    }

    @Test
    fun `switching to the selected channel also uses the info found in the foreground`() {
        val prefs = ModuleUpdatePrefs(app)
        prefs.channel = ModuleUpdateChannel.CANARY
        val github = FakeGitHub()
        foregroundCheck(github, ModuleUpdateChannel.CANARY)
        val afterCheck = github.infoRequests

        clickUpdate(github, ModuleUpdater.Request.SwitchChannel(ModuleUpdateChannel.CANARY, ModuleBuildVariant.DEBUG))

        assertEquals(afterCheck, github.infoRequestsAtDownload.first())
    }

    @Test
    fun `info older than 30 minutes is checked again before downloading`() {
        ModuleUpdatePrefs(app).channel = ModuleUpdateChannel.CANARY
        val github = FakeGitHub()
        foregroundCheck(github, ModuleUpdateChannel.CANARY, cache)
        val afterCheck = github.infoRequests

        nowMs += 30 * 60 * 1000L + 1
        clickUpdate(github, infoCache = cache)

        assertTrue("过期后下载前应重新读更新信息", github.infoRequestsAtDownload.first() > afterCheck)
    }

    @Test
    fun `info found within 30 minutes is still used`() {
        ModuleUpdatePrefs(app).channel = ModuleUpdateChannel.CANARY
        val github = FakeGitHub()
        foregroundCheck(github, ModuleUpdateChannel.CANARY, cache)
        val afterCheck = github.infoRequests

        nowMs += 30 * 60 * 1000L
        clickUpdate(github, infoCache = cache)

        assertEquals(afterCheck, github.infoRequestsAtDownload.first())
    }

    @Test
    fun `info found for another channel is checked again`() {
        ModuleUpdatePrefs(app).channel = ModuleUpdateChannel.CANARY
        val github = FakeGitHub(canaryCode = newerCode + 1, stableCode = newerCode)
        // 前台查的时候选的是正式版，之后改成了 Canary。
        foregroundCheck(github, ModuleUpdateChannel.STABLE)
        val afterCheck = github.infoRequests

        clickUpdate(github)

        assertTrue(github.infoRequestsAtDownload.first() > afterCheck)
        assertTrue(github.downloaded.first().contains("canary"))
    }

    @Test
    fun `when the earlier info had no newer version clicking checks again and finds the new one`() {
        ModuleUpdatePrefs(app).channel = ModuleUpdateChannel.CANARY
        val github = FakeGitHub(canaryCode = installedCode)
        assertEquals(null, foregroundCheck(github, ModuleUpdateChannel.CANARY))
        // 查完之后 Canary 又发了新构建。
        github.canaryCode = newerCode + 1
        val afterCheck = github.infoRequests

        clickUpdate(github)

        assertTrue(github.infoRequestsAtDownload.first() > afterCheck)
        assertTrue(github.downloaded.first().endsWith("-${newerCode + 1}.apk"))
    }

    @Test
    fun `when downloading from the earlier info fails it checks again and tries once more`() {
        ModuleUpdatePrefs(app).channel = ModuleUpdateChannel.CANARY
        val github = FakeGitHub()
        foregroundCheck(github, ModuleUpdateChannel.CANARY)
        val afterCheck = github.infoRequests
        // Canary 期间又发了新构建，之前查到的文件已被替换。
        github.canaryCode = newerCode + 1

        val outcome = clickUpdate(github)

        assertEquals(2, github.downloaded.size)
        assertEquals(afterCheck, github.infoRequestsAtDownload[0])
        assertTrue("第二次下载前应重新读了更新信息", github.infoRequestsAtDownload[1] > afterCheck)
        assertTrue(github.downloaded[1].endsWith("-${newerCode + 1}.apk"))
        assertTrue(outcome is ModuleUpdater.Outcome.Failed)
    }

    @Test
    fun `a failed download after a fresh check is not retried`() {
        ModuleUpdatePrefs(app).channel = ModuleUpdateChannel.CANARY
        val github = FakeGitHub()

        val outcome = clickUpdate(github)

        assertEquals(1, github.downloaded.size)
        assertTrue(outcome is ModuleUpdater.Outcome.Failed)
    }
}
