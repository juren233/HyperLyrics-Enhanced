/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

import com.juren233.hyperlyricsenhanced.common.net.buildOwned
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderRepository
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** 取文本；返回 null 表示这个来源没有（404 等），抛异常表示网络失败。 */
fun interface TextFetcher {
    @Throws(IOException::class)
    fun fetch(url: String): String?
}

/**
 * 各发布来源的 update-manifest.json 在哪：
 * - 正式版：GitHub 的 latest 发布；
 * - Beta：发布订阅里最新的 `-beta.N` 标签；
 * - Canary：固定标签 `canary` 的预发布，每次构建覆盖。
 */
object ModuleUpdateSources {

    private const val REPO = "https://github.com/juren233/HyperLyrics-Enhanced/"
    const val CANARY_TAG = "canary"
    private val BETA_TAG = Regex("""/releases/tag/(v[0-9][A-Za-z0-9._+-]*-beta\.[0-9]+)"""")

    fun stableManifestUrl() = "${REPO}releases/latest/download/${UpdateManifest.FILE_NAME}"
    fun releasesFeedUrl() = "${REPO}releases.atom"
    fun manifestUrl(tag: String) = "${REPO}releases/download/$tag/${UpdateManifest.FILE_NAME}"

    /** 发布订阅里按时间倒序的第一个 Beta 标签。 */
    fun newestBetaTag(feed: String): String? = BETA_TAG.find(feed)?.groupValues?.get(1)

    /** 读取通道需要的各来源 manifest；单个来源失败只跳过它。 */
    fun load(channel: ModuleUpdateChannel, fetcher: TextFetcher, log: (String) -> Unit = {}): Map<ReleaseSource, UpdateManifest> =
        channel.sources.mapNotNull { source ->
            runCatching { loadSource(source, fetcher) }
                .onFailure { log("读取 $source 更新信息失败：${it.message}") }
                .getOrNull()
                ?.let { source to it }
        }.toMap()

    private fun loadSource(source: ReleaseSource, fetcher: TextFetcher): UpdateManifest? {
        val url = when (source) {
            ReleaseSource.STABLE -> stableManifestUrl()
            ReleaseSource.BETA -> newestBetaTag(fetcher.fetch(releasesFeedUrl()) ?: return null)?.let(::manifestUrl)
            ReleaseSource.CANARY -> manifestUrl(CANARY_TAG)
        } ?: return null
        val manifest = UpdateManifest.parse(fetcher.fetch(url) ?: return null)
        val expectedChannel = when (source) {
            ReleaseSource.STABLE -> "stable"
            ReleaseSource.BETA -> "beta"
            ReleaseSource.CANARY -> "canary"
        }
        // 来源和 manifest 自报的通道对不上就不用，免得 Beta 订阅把 Canary 当成 Beta。
        return manifest.takeIf { it.channel == expectedChannel }
    }
}

/**
 * 网络实现：先直连 GitHub，失败再走插件下载共用的加速镜像。
 * 镜像内容不可信也没关系：下载的文件都要对上 manifest 的 SHA-256，
 * 装之前还要核对签名和构建号。
 */
class ModuleUpdateHttp(
    private val mirrors: List<String> = OfficialProviderRepository.PACK_MIRROR_PREFIXES,
) : TextFetcher, ReleaseDownloader {

    private val textClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .buildOwned()
    private val fileClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .buildOwned()

    private fun candidates(url: String) = listOf(url) + mirrors.map { it + url }

    override fun fetch(url: String): String? {
        var lastError: IOException? = null
        var notFound = false
        for (candidate in candidates(url)) {
            try {
                textClient.newCall(request(candidate)).execute().use { response ->
                    when {
                        response.isSuccessful -> return response.body?.string()
                        response.code == 404 -> notFound = true
                        else -> lastError = IOException("HTTP ${response.code}")
                    }
                }
                // 直连明确 404：这个来源确实没有，不必再试镜像。
                if (notFound && candidate == url) return null
            } catch (error: IOException) {
                lastError = error
            }
        }
        if (notFound) return null
        throw lastError ?: IOException("无法连接 $url")
    }

    override fun download(url: String, destination: File, expectedSize: Long, onProgress: (Long) -> Unit) {
        var lastError: IOException? = null
        for (candidate in candidates(url)) {
            try {
                downloadOnce(candidate, destination, expectedSize, onProgress)
                return
            } catch (error: IOException) {
                destination.delete()
                lastError = error
            }
        }
        throw lastError ?: IOException("无法下载 $url")
    }

    private fun downloadOnce(url: String, destination: File, expectedSize: Long, onProgress: (Long) -> Unit) {
        fileClient.newCall(request(url)).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body ?: throw IOException("空响应")
            var written = 0L
            body.byteStream().use { input ->
                destination.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        written += n
                        if (written > expectedSize) throw IOException("文件比预期大")
                        output.write(buffer, 0, n)
                        onProgress(written)
                    }
                }
            }
            if (written != expectedSize) throw IOException("文件大小不符：$written / $expectedSize")
        }
    }

    private fun request(url: String) = Request.Builder()
        .url(url)
        .header("User-Agent", "HyperLyrics-Enhanced-Android")
        .header("Cache-Control", "no-cache")
        .build()
}
