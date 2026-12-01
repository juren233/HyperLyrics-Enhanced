package com.juren233.hyperlyricsenhanced.update

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 检查更新只认标签和 manifest，不看发布标题：Canary 的标题固定是「Canary」，不带版本号。 */
class ModuleUpdateSourcesTest {

    private val repo = "https://github.com/juren233/HyperLyrics-Enhanced/"

    private fun manifestJson(channel: String, tag: String, code: Long) = Json.encodeToString(
        UpdateManifest.serializer(),
        UpdateManifest(schema = 1, channel = channel, tag = tag, versionName = tag, versionCode = code),
    )

    // GitHub 发布订阅的样子：最新的在前；标题只有「Canary」，版本号只在正文里。
    private val feed = """
        <feed xmlns="http://www.w3.org/2005/Atom">
          <entry>
            <link rel="alternate" type="text/html" href="https://github.com/juren233/HyperLyrics-Enhanced/releases/tag/canary"/>
            <title>Canary</title>
          </entry>
          <entry>
            <link rel="alternate" type="text/html" href="https://github.com/juren233/HyperLyrics-Enhanced/releases/tag/v8.6.0-beta.2"/>
            <title>v8.6.0-beta.2</title>
          </entry>
          <entry>
            <link rel="alternate" type="text/html" href="https://github.com/juren233/HyperLyrics-Enhanced/releases/tag/v8.6.0-beta.1"/>
            <title>v8.6.0-beta.1</title>
          </entry>
        </feed>
    """.trimIndent()

    private class FakeFetcher(val responses: Map<String, String>) : TextFetcher {
        val requested = mutableListOf<String>()
        override fun fetch(url: String): String? {
            requested += url
            return responses[url]
        }
    }

    private val noApi = ReleaseApi { throw HttpStatusException(404) }

    @Test
    fun `canary channel reads the manifest under the fixed canary tag and never the release title`() {
        val fetcher = FakeFetcher(
            mapOf(
                "${repo}releases/latest/download/update-manifest.json" to manifestJson("stable", "v8.5.0", 250120),
                "${repo}releases.atom" to feed,
                "${repo}releases/download/v8.6.0-beta.2/update-manifest.json" to manifestJson("beta", "v8.6.0-beta.2", 250130),
                "${repo}releases/download/canary/update-manifest.json" to manifestJson("canary", "canary", 250140),
            ),
        )
        val loaded = ModuleUpdateSources.load(ModuleUpdateChannel.CANARY, fetcher, noApi)
        assertEquals(250140L, loaded.getValue(ReleaseSource.CANARY).versionCode)
        assertEquals("v8.6.0-beta.2", loaded.getValue(ReleaseSource.BETA).tag)
        assertEquals(250120L, loaded.getValue(ReleaseSource.STABLE).versionCode)
        // 只请求了这四个地址：版本信息全部来自 manifest。
        assertEquals(4, fetcher.requested.size)
        assertTrue(fetcher.requested.none { it.contains("Canary") })
    }

    @Test
    fun `beta discovery skips the rolling canary release at the top of the feed`() {
        assertEquals("v8.6.0-beta.2", ModuleUpdateSources.newestBetaTag(feed))
    }

    @Test
    fun `a manifest that reports another channel is not used`() {
        val fetcher = FakeFetcher(
            mapOf("${repo}releases/download/canary/update-manifest.json" to manifestJson("beta", "canary", 250140)),
        )
        val loaded = ModuleUpdateSources.load(ModuleUpdateChannel.CANARY, fetcher, noApi)
        assertTrue(ReleaseSource.CANARY !in loaded)
    }
}
