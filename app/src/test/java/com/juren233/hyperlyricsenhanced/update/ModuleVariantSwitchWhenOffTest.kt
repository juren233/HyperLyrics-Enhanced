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
 * 没开「模块自动更新」时，用户点的「切换到 Debug / Release 包」照样能切：按已装的包所属通道去找；
 * 自动更新本身仍不动。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class ModuleVariantSwitchWhenOffTest {

    private lateinit var app: Application
    private val installedCode = BuildConfig.VERSION_CODE.toLong()
    private val sha = "a".repeat(64)

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences(ModuleUpdatePrefs.PREF_NAME, 0).edit().clear().commit()
        app.applicationInfo.sourceDir = File.createTempFile("installed", ".apk").apply { deleteOnExit() }.absolutePath
        ModuleUpdateInfoCache.shared.clear()
        UpdateData.resetForTest()
    }

    private val installedChannel = ModuleUpdater.installedChannel
    private val installedTag = when (installedChannel) {
        ModuleUpdateChannel.CANARY -> ModuleUpdateSources.CANARY_TAG
        ModuleUpdateChannel.BETA ->
            if (Regex("""-beta\.\d+$""").containsMatchIn(BuildConfig.VERSION_NAME)) {
                "v${BuildConfig.VERSION_NAME}"
            } else {
                "v${BuildConfig.VERSION_NAME}.1"
            }
        ModuleUpdateChannel.STABLE, ModuleUpdateChannel.OFF -> "v${BuildConfig.VERSION_NAME}"
    }
    private val installedChannelKey = when (installedChannel) {
        ModuleUpdateChannel.CANARY -> "canary"
        ModuleUpdateChannel.BETA -> "beta"
        ModuleUpdateChannel.STABLE, ModuleUpdateChannel.OFF -> "stable"
    }

    /** 按当前测试包的所属通道提供同构建号的 Debug 包；其余通道不提供，验证确实查的是已装通道。下载一律失败，走不到安装。 */
    private inner class FakeGitHub : TextFetcher, ReleaseApi, ReleaseDownloader {
        val downloaded = mutableListOf<String>()

        private val expectedManifestUrl = when (installedChannel) {
            ModuleUpdateChannel.STABLE -> ModuleUpdateSources.stableManifestUrl()
            ModuleUpdateChannel.BETA, ModuleUpdateChannel.CANARY, ModuleUpdateChannel.OFF ->
                ModuleUpdateSources.manifestUrl(installedTag)
        }

        private fun installedManifestJson(): String = Json.encodeToString(
            UpdateManifest.serializer(),
            UpdateManifest(
                schema = 1,
                channel = installedChannelKey,
                tag = installedTag,
                versionName = BuildConfig.VERSION_NAME,
                versionCode = installedCode,
                variants = mapOf(
                    "debug" to VariantManifest(
                        full = ReleaseFile("HyperLyrics.Enhanced-debug-v${BuildConfig.VERSION_NAME}-$installedCode.apk", 1_000, sha),
                        slim = SlimTarget(2_000, sha),
                    ),
                ),
            ),
        )

        override fun fetch(url: String): String? = when (url) {
            expectedManifestUrl -> installedManifestJson()
            ModuleUpdateSources.releasesFeedUrl() ->
                if (installedChannel == ModuleUpdateChannel.BETA) {
                    """<link href="/juren233/HyperLyrics-Enhanced/releases/tag/$installedTag"/>"""
                } else {
                    null
                }
            else -> null
        }

        override fun get(path: String): String = when (path) {
            "releases/latest" ->
                if (installedChannel == ModuleUpdateChannel.STABLE) {
                    """{"tag_name":"$installedTag","assets":[{"name":"${UpdateManifest.FILE_NAME}"}]}"""
                } else {
                    """{"tag_name":"v8.4.1","assets":[{"name":"HyperLyrics.Enhanced-release-v8.4.1-241011.apk"}]}"""
                }
            ModuleUpdateSources.RELEASE_LIST_PATH ->
                if (installedChannel == ModuleUpdateChannel.BETA) {
                    """[{"tag_name":"$installedTag","assets":[{"name":"${UpdateManifest.FILE_NAME}"}]}]"""
                } else {
                    "[]"
                }
            else -> throw HttpStatusException(404)
        }

        override fun download(url: String, destination: File, expectedSize: Long, onProgress: (Long) -> Unit) {
            downloaded += url.substringAfterLast('/')
            throw IOException("连接超时")
        }
    }

    private fun run(github: FakeGitHub, request: ModuleUpdater.Request) = runBlocking {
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
    fun `switching package with auto update off looks in the installed build's channel`() {
        ModuleUpdatePrefs(app).channel = ModuleUpdateChannel.OFF
        val github = FakeGitHub()

        val outcome = run(github, ModuleUpdater.Request.SwitchVariant(ModuleBuildVariant.DEBUG))

        assertEquals(listOf("HyperLyrics.Enhanced-debug-v${BuildConfig.VERSION_NAME}-$installedCode.apk"), github.downloaded)
        assertTrue(outcome is ModuleUpdater.Outcome.Failed)
        assertEquals("自动更新保持关闭", ModuleUpdateChannel.OFF, ModuleUpdatePrefs(app).channel)
    }

    @Test
    fun `automatic updates still do nothing while auto update is off`() {
        ModuleUpdatePrefs(app).channel = ModuleUpdateChannel.OFF
        val github = FakeGitHub()

        assertEquals(ModuleUpdater.Outcome.Disabled, run(github, ModuleUpdater.Request.Auto))
        assertTrue(github.downloaded.isEmpty())
    }

    @Test
    fun `switch request follows the selected channel like settings`() {
        assertEquals(
            ModuleUpdater.Request.SwitchVariant(ModuleBuildVariant.DEBUG),
            ModuleUpdater.switchRequest(ModuleBuildVariant.DEBUG, ModuleUpdateChannel.OFF, ModuleUpdateChannel.STABLE),
        )
        assertEquals(
            ModuleUpdater.Request.SwitchVariant(ModuleBuildVariant.DEBUG),
            ModuleUpdater.switchRequest(ModuleBuildVariant.DEBUG, ModuleUpdateChannel.BETA, ModuleUpdateChannel.BETA),
        )
        assertEquals(
            ModuleUpdater.Request.SwitchChannel(ModuleUpdateChannel.BETA, ModuleBuildVariant.DEBUG),
            ModuleUpdater.switchRequest(ModuleBuildVariant.DEBUG, ModuleUpdateChannel.BETA, ModuleUpdateChannel.STABLE),
        )
    }
}
