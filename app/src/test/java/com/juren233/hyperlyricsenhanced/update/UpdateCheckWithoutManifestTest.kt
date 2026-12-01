/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

import android.app.Application
import kotlinx.coroutines.flow.first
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
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * 「已是最新版本」只在 GitHub 发布接口明确返回成功、并确认所选通道的发布里没有 update-manifest.json 时才给；
 * 断网、DNS 失败、超时、5xx、403/429、镜像 404 或 HTML 错误页、发布列表拿不到、manifest 内容不对，一律提示失败。
 * 走真实的 ModuleUpdater.run 和 ModuleUpdateManualCheck，只替换 root 判断和网络。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class UpdateCheckWithoutManifestTest {

    private lateinit var app: Application
    private val repo = "https://github.com/juren233/HyperLyrics-Enhanced/"
    private val stableManifestUrl = "${repo}releases/latest/download/update-manifest.json"
    private val canaryManifestUrl = "${repo}releases/download/canary/update-manifest.json"
    private val feedUrl = "${repo}releases.atom"

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences(ModuleUpdatePrefs.PREF_NAME, 0).edit().clear().commit()
        // 别的用例前台检查时记下的更新信息不能带进来。
        ModuleUpdateInfoCache.shared.clear()
    }

    /**
     * 假的 GitHub：[texts] 是 update-manifest.json 和发布订阅这类下载地址，[api] 是发布接口路径；
     * 值是一个函数，返回正文或直接抛出这次请求的错误。没列出的下载地址返回 null（直连 GitHub 回 404 时网络层原来就这么报），
     * 没列出的接口路径按 HTTP 404 抛错。
     */
    private class FakeGitHub(
        val texts: Map<String, () -> String> = emptyMap(),
        val api: Map<String, () -> String> = emptyMap(),
    ) : TextFetcher, ReleaseApi {
        override fun fetch(url: String): String? = texts[url]?.invoke()
        override fun get(path: String): String = (api[path] ?: throw HttpStatusException(404))()
    }

    private fun release(tag: String, vararg assets: String) =
        """{"tag_name":"$tag","draft":false,"prerelease":${tag != "v8.4.1"},"assets":[${assets.joinToString { """{"name":"$it"}""" }}]}"""

    /** 现在的正式版 8.4.1：发布里只有 APK，没有 update-manifest.json。 */
    private val stableWithoutManifest = release("v8.4.1", "HyperLyrics.Enhanced-release-v8.4.1-241011.apk")

    private fun manifestJson(channel: String, tag: String, code: Long) = Json.encodeToString(
        UpdateManifest.serializer(),
        UpdateManifest(schema = 1, channel = channel, tag = tag, versionName = tag, versionCode = code),
    )

    private fun outcome(channel: ModuleUpdateChannel, github: FakeGitHub): ModuleUpdater.Outcome {
        ModuleUpdatePrefs(app).channel = channel
        return runBlocking {
            ModuleUpdater.run(app, ModuleUpdater.Request.Auto, hasRoot = { true }, fetcher = github, api = github)
        }
    }

    private fun manualCheck(channel: ModuleUpdateChannel, github: FakeGitHub): ModuleUpdateManualCheck.Result {
        ModuleUpdatePrefs(app).channel = channel
        val check = ModuleUpdateManualCheck(
            channel = { ModuleUpdatePrefs(app).channel },
            update = { onProgress ->
                ModuleUpdater.run(app, ModuleUpdater.Request.Auto, hasRoot = { true }, fetcher = github, api = github, onProgress = onProgress)
            },
            checkStable = { ModuleUpdateManualCheck.StableCheck.UpToDate },
        )
        return runBlocking {
            check.start(this)
            check.state.first { it is ModuleUpdateManualCheck.State.Finished }
                .let { (it as ModuleUpdateManualCheck.State.Finished).result }
        }
    }

    private fun assertFailed(outcome: ModuleUpdater.Outcome, vararg reasonParts: String) {
        assertTrue("应当提示失败，实际 $outcome", outcome is ModuleUpdater.Outcome.Failed)
        val reason = (outcome as ModuleUpdater.Outcome.Failed).reason
        reasonParts.forEach { assertTrue("失败原因「$reason」应包含「$it」", reason.contains(it)) }
    }

    // ---- 明确确认没有 manifest：已是最新 ----

    @Test
    fun `stable release confirmed by the api to have no manifest is up to date`() {
        val github = FakeGitHub(api = mapOf("releases/latest" to { stableWithoutManifest }))
        assertEquals(ModuleUpdater.Outcome.UpToDate, outcome(ModuleUpdateChannel.STABLE, github))
        assertEquals(ModuleUpdateManualCheck.Result.UpToDate, manualCheck(ModuleUpdateChannel.STABLE, github))
    }

    @Test
    fun `beta channel is up to date when the release list has no beta release or the newest beta has no manifest`() {
        val noBeta = FakeGitHub(
            texts = mapOf(feedUrl to { "<feed></feed>" }),
            api = mapOf(
                "releases/latest" to { stableWithoutManifest },
                "releases?per_page=30" to { "[${release("canary", "update-manifest.json")},$stableWithoutManifest]" },
            ),
        )
        assertEquals(ModuleUpdater.Outcome.UpToDate, outcome(ModuleUpdateChannel.BETA, noBeta))

        val betaWithoutManifest = FakeGitHub(
            texts = mapOf(feedUrl to { "<feed></feed>" }),
            api = mapOf(
                "releases/latest" to { stableWithoutManifest },
                "releases?per_page=30" to { "[${release("v8.4.1-beta.3", "HyperLyrics.Enhanced-release-v8.4.1-beta.3-241010.apk")}]" },
            ),
        )
        assertEquals(ModuleUpdater.Outcome.UpToDate, outcome(ModuleUpdateChannel.BETA, betaWithoutManifest))
    }

    // ---- 其余一律失败 ----

    @Test
    fun `no network at all is a failure`() {
        val down: () -> String = { throw UnknownHostException("github.com") }
        val github = FakeGitHub(texts = mapOf(stableManifestUrl to down), api = mapOf("releases/latest" to down))
        assertFailed(outcome(ModuleUpdateChannel.STABLE, github), "正式版", "域名解析失败")
    }

    @Test
    fun `timeout is a failure`() {
        val slow: () -> String = { throw SocketTimeoutException("timeout") }
        val github = FakeGitHub(texts = mapOf(stableManifestUrl to slow), api = mapOf("releases/latest" to slow))
        assertFailed(outcome(ModuleUpdateChannel.STABLE, github), "连接超时")
    }

    @Test
    fun `manifest missing but the release api answers 5xx 403 429 or 404 is a failure`() {
        for (code in listOf(500, 502, 403, 429, 404)) {
            val github = FakeGitHub(api = mapOf("releases/latest" to { throw HttpStatusException(code) }))
            assertFailed(outcome(ModuleUpdateChannel.STABLE, github), "HTTP $code")
        }
        assertTrue(manualCheck(ModuleUpdateChannel.STABLE, FakeGitHub()) is ModuleUpdateManualCheck.Result.Failed)
    }

    @Test
    fun `release api body that is not a release is a failure`() {
        for (body in listOf("<html>rate limited</html>", """{"message":"API rate limit exceeded"}""", "")) {
            val github = FakeGitHub(api = mapOf("releases/latest" to { body }))
            assertFailed(outcome(ModuleUpdateChannel.STABLE, github), "正式版")
        }
    }

    @Test
    fun `mirror html error page instead of the manifest is a failure`() {
        val html: () -> String = { "<html><body>502 Bad Gateway</body></html>" }
        // 接口也取不到时失败。
        assertFailed(outcome(ModuleUpdateChannel.CANARY, FakeGitHub(texts = mapOf(canaryManifestUrl to html))))
        // 接口说发布里明明有这个文件，取回来却不是它：同样失败。
        val listed = FakeGitHub(
            texts = mapOf(canaryManifestUrl to html),
            api = mapOf("releases/tags/canary" to { release("canary", "update-manifest.json") }),
        )
        assertFailed(outcome(ModuleUpdateChannel.CANARY, listed), "Canary")
    }

    @Test
    fun `manifest that reports another channel is a failure, not up to date`() {
        val github = FakeGitHub(
            texts = mapOf(canaryManifestUrl to { manifestJson("beta", "canary", 250140) }),
            api = mapOf("releases/tags/canary" to { release("canary", "update-manifest.json") }),
        )
        assertFailed(outcome(ModuleUpdateChannel.CANARY, github), "Canary")
    }

    @Test
    fun `beta feed that is an error page and an unreachable release list is a failure`() {
        val github = FakeGitHub(
            texts = mapOf(feedUrl to { "<html>Bad Gateway</html>" }),
            api = mapOf(
                "releases/latest" to { stableWithoutManifest },
                "releases?per_page=30" to { throw HttpStatusException(403) },
            ),
        )
        assertFailed(outcome(ModuleUpdateChannel.BETA, github), "Beta", "HTTP 403")
    }

    @Test
    fun `one source failing is a failure even when another source loaded and has nothing newer`() {
        val github = FakeGitHub(
            texts = mapOf(
                canaryManifestUrl to { manifestJson("canary", "canary", 1) },
                feedUrl to { throw SocketTimeoutException("timeout") },
            ),
            api = mapOf(
                "releases/latest" to { stableWithoutManifest },
                "releases?per_page=30" to { throw SocketTimeoutException("timeout") },
            ),
        )
        assertFailed(outcome(ModuleUpdateChannel.CANARY, github), "Beta", "连接超时")
    }
}
