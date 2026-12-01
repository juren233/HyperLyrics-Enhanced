/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.utils

import com.juren233.hyperlyricsenhanced.update.ModuleBuildVariant
import com.juren233.hyperlyricsenhanced.update.HttpStatusException
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateChannel
import com.juren233.hyperlyricsenhanced.update.ReleaseApi
import com.juren233.hyperlyricsenhanced.update.ReleaseFile
import com.juren233.hyperlyricsenhanced.update.SlimTarget
import com.juren233.hyperlyricsenhanced.update.TextFetcher
import com.juren233.hyperlyricsenhanced.update.UpdateManifest
import com.juren233.hyperlyricsenhanced.update.VariantManifest
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 首页和关于页版本号下面那行「有新版本：x」：
 * 开了自动更新就按所选通道看（Beta 看正式版和 Beta，Canary 三个都看），没开只看正式版；
 * 正式版还没有更新信息文件时（8.4.1 及更早），正式版部分用发布接口返回的这个正式版判断；
 * 通道里有一个来源读取失败就不更新这一行。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class AvailableUpdateByChannelTest {

    private val repo = "https://github.com/juren233/HyperLyrics-Enhanced/"
    private val installed = 250116L
    private val sha = "a".repeat(64)

    private fun manifestJson(channel: String, tag: String, name: String, code: Long, debugOnly: Boolean = false): String {
        val variants = (if (debugOnly) listOf(ModuleBuildVariant.DEBUG) else ModuleBuildVariant.entries).associate { v ->
            v.key to VariantManifest(
                full = ReleaseFile("HyperLyrics.Enhanced-${v.key}-$tag-$code.apk", 30_000_000, sha),
                slim = SlimTarget(60_000_000, sha),
            )
        }
        return Json.encodeToString(
            UpdateManifest.serializer(),
            UpdateManifest(schema = 1, channel = channel, tag = tag, versionName = name, versionCode = code, variants = variants),
        )
    }

    private val feed = """
        <feed xmlns="http://www.w3.org/2005/Atom">
          <entry><link rel="alternate" type="text/html" href="${repo}releases/tag/canary"/><title>Canary</title></entry>
          <entry><link rel="alternate" type="text/html" href="${repo}releases/tag/v8.6.0-beta.1"/><title>v8.6.0-beta.1</title></entry>
        </feed>
    """.trimIndent()

    private val stableUrl = "${repo}releases/latest/download/update-manifest.json"
    private val allSources = mapOf(
        stableUrl to manifestJson("stable", "v8.5.0", "8.5.0", 250120),
        "${repo}releases.atom" to feed,
        "${repo}releases/download/v8.6.0-beta.1/update-manifest.json" to manifestJson("beta", "v8.6.0-beta.1", "8.6.0-beta.1", 250130),
        "${repo}releases/download/canary/update-manifest.json" to
            manifestJson("canary", "canary", "8.6.0-canary.40", 250140, debugOnly = true),
    )

    private var apiCalls = 0

    /** 发布接口返回的正式版（8.4.1 那样没有 update-manifest.json 的老发布）。 */
    private fun stableRelease(versionName: String, code: Long) =
        """{"tag_name":"v$versionName","assets":[{"name":"HyperLyrics.Enhanced-release-v$versionName-$code.apk"}]}"""

    private suspend fun check(
        channel: ModuleUpdateChannel,
        sources: Map<String, String> = allSources,
        latestRelease: () -> String = { stableRelease("8.5.0", 250120) },
    ): Result<AvailableUpdate?> = UpdateData.check(
        channel = channel,
        variant = ModuleBuildVariant.wanted(channel, debugPreferred = false),
        currentVersionName = "8.5.0-canary",
        currentVersionCode = installed,
        fetcher = TextFetcher { url -> sources[url] },
        api = ReleaseApi { path ->
            apiCalls++
            if (path == "releases/latest") latestRelease() else throw HttpStatusException(404)
        },
    )

    @Test
    fun `canary channel shows the newest of stable beta and canary`() = runTest {
        assertEquals("8.6.0-canary.40-250140", check(ModuleUpdateChannel.CANARY).getOrThrow()?.displayVersion)
    }

    @Test
    fun `beta channel shows beta and never looks at canary`() = runTest {
        assertEquals("8.6.0-beta.1-250130", check(ModuleUpdateChannel.BETA).getOrThrow()?.displayVersion)
    }

    @Test
    fun `stable channel and auto update off only look at the stable release`() = runTest {
        assertEquals("8.5.0-250120", check(ModuleUpdateChannel.STABLE).getOrThrow()?.displayVersion)
        assertEquals("8.5.0-250120", check(ModuleUpdateChannel.OFF).getOrThrow()?.displayVersion)
        // 正式版有更新信息文件时不用再问发布接口。
        assertEquals(0, apiCalls)
    }

    @Test
    fun `stable release without an update manifest uses the release the api returned`() = runTest {
        val noStableManifest = allSources - stableUrl
        assertEquals(
            "8.5.0-250120",
            check(ModuleUpdateChannel.OFF, noStableManifest).getOrThrow()?.displayVersion,
        )
        assertEquals(1, apiCalls)
        // Beta 通道：正式版用发布接口，Beta 更新，显示 Beta。
        assertEquals(
            "8.6.0-beta.1-250130",
            check(ModuleUpdateChannel.BETA, noStableManifest).getOrThrow()?.displayVersion,
        )
        // 正式版比 Beta 新时显示正式版。
        assertEquals(
            "8.7.0-250150",
            check(ModuleUpdateChannel.BETA, noStableManifest) { stableRelease("8.7.0", 250150) }.getOrThrow()?.displayVersion,
        )
    }

    @Test
    fun `nothing newer than the installed build shows nothing`() = runTest {
        val old = mapOf(stableUrl to manifestJson("stable", "v8.4.1", "8.4.1", 241011))
        assertNull(check(ModuleUpdateChannel.OFF, old).getOrThrow())
        assertNull(check(ModuleUpdateChannel.OFF, emptyMap()) { stableRelease("8.4.1", 241011) }.getOrThrow())
    }

    @Test
    fun `no information at all is a failure, not an empty result`() = runTest {
        val result = check(ModuleUpdateChannel.OFF, emptyMap()) { throw HttpStatusException(403) }
        assertTrue(result.isFailure)
    }

    @Test
    fun `one source failing is a failure even when another source has a newer version`() = runTest {
        val betaDown = allSources - "${repo}releases/download/v8.6.0-beta.1/update-manifest.json"
        // Beta 的 manifest 没取到，发布接口也问不到：这一行保持原样，不拿正式版顶替。
        assertTrue(check(ModuleUpdateChannel.BETA, betaDown).isFailure)
    }

    @Test
    fun `a stable release the app cannot read is a failure`() = runTest {
        val result = check(ModuleUpdateChannel.OFF, emptyMap()) { """{"tag_name":"latest","assets":[]}""" }
        assertTrue(result.isFailure)
    }
}
