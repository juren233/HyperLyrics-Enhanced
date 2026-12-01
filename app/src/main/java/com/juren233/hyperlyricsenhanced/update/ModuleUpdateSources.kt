/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

import com.juren233.hyperlyricsenhanced.common.net.buildOwned
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderRepository
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

/** 取文本；取到返回正文。返回 null 或抛异常都算没取到，是否「发布里没有」交给 [ReleaseApi] 判断。 */
fun interface TextFetcher {
    @Throws(IOException::class)
    fun fetch(url: String): String?
}

/**
 * GitHub 发布接口（api.github.com/repos/<仓库>/ 下的路径）。
 * 只有 HTTP 200 才返回正文；404、403/429、5xx、连不上、超时一律抛异常。
 */
fun interface ReleaseApi {
    @Throws(IOException::class)
    fun get(path: String): String
}

/** 服务器返回了非 2xx 的状态码。 */
class HttpStatusException(val code: Int) : IOException("HTTP $code")

/** 发布接口返回的一个发布；`assets` 必须有，缺了说明返回的不是发布。 */
@Serializable
data class GitHubRelease(
    @SerialName("tag_name") val tagName: String,
    val draft: Boolean = false,
    val assets: List<GitHubAsset>,
) {
    fun hasManifest() = assets.any { it.name == UpdateManifest.FILE_NAME }
}

@Serializable
data class GitHubAsset(val name: String)

/**
 * 各发布来源的 update-manifest.json 在哪：
 * - 正式版：GitHub 的 latest 发布；
 * - Beta：最新的 `-beta.N` 标签；
 * - Canary：固定标签 `canary` 的预发布，每次构建覆盖。
 *
 * 先按固定地址取 manifest（直连，失败走镜像）。没取到（404、出错、内容不对）时，
 * 只有发布接口明确返回了这个发布、并且它的文件列表里确实没有 update-manifest.json，才算「这个来源没有」；
 * 接口取不到或说有这个文件，都算读取失败。
 */
object ModuleUpdateSources {

    private const val REPO = "https://github.com/juren233/HyperLyrics-Enhanced/"
    const val CANARY_TAG = "canary"
    private val BETA_TAG_PATTERN = """v[0-9][A-Za-z0-9._+-]*-beta\.[0-9]+"""
    private val BETA_TAG = Regex("""/releases/tag/($BETA_TAG_PATTERN)"""")
    private val BETA_TAG_EXACT = Regex(BETA_TAG_PATTERN)
    internal const val RELEASE_LIST_PATH = "releases?per_page=30"
    private val json = Json { ignoreUnknownKeys = true }

    fun stableManifestUrl() = "${REPO}releases/latest/download/${UpdateManifest.FILE_NAME}"
    fun releasesFeedUrl() = "${REPO}releases.atom"
    fun manifestUrl(tag: String) = "${REPO}releases/download/$tag/${UpdateManifest.FILE_NAME}"

    /** 发布订阅里按时间倒序的第一个 Beta 标签。 */
    fun newestBetaTag(feed: String): String? = BETA_TAG.find(feed)?.groupValues?.get(1)

    /**
     * 读取结果：
     * - [manifests]：取到的 manifest；
     * - [releases]：发布接口确认没有 manifest 的来源，以及接口给的发布（Beta 没有任何发布时为 null）；
     * - [failures]：读取失败的来源和原因。
     */
    class Loaded(
        val manifests: Map<ReleaseSource, UpdateManifest>,
        val releases: Map<ReleaseSource, GitHubRelease?>,
        val failures: Map<ReleaseSource, String>,
    ) {
        val failed: Set<ReleaseSource> get() = failures.keys

        /** 给用户看的失败原因，如「正式版（连接超时）」。 */
        fun failureReason(): String = failures.entries.joinToString("；") { (source, cause) -> "${label(source)}（$cause）" }
    }

    /** 读取通道需要的各来源 manifest；单个来源失败只跳过它。 */
    fun load(
        channel: ModuleUpdateChannel,
        fetcher: TextFetcher,
        api: ReleaseApi,
        log: (String) -> Unit = {},
    ): Map<ReleaseSource, UpdateManifest> = loadAll(channel, fetcher, api, log).manifests

    fun loadAll(channel: ModuleUpdateChannel, fetcher: TextFetcher, api: ReleaseApi, log: (String) -> Unit = {}): Loaded {
        val manifests = mutableMapOf<ReleaseSource, UpdateManifest>()
        val releases = mutableMapOf<ReleaseSource, GitHubRelease?>()
        val failures = linkedMapOf<ReleaseSource, String>()
        for (source in channel.sources) {
            runCatching { loadSource(source, fetcher, api, log) }
                .onSuccess { found ->
                    when (found) {
                        is Found.Manifest -> manifests[source] = found.manifest
                        is Found.Absent -> {
                            releases[source] = found.release
                            log("${label(source)}：发布接口确认没有 ${UpdateManifest.FILE_NAME}（${found.release?.tagName ?: "没有发布"}）")
                        }
                    }
                }
                .onFailure {
                    failures[source] = describe(it)
                    log("读取${label(source)}更新信息失败：$it")
                }
        }
        return Loaded(manifests, releases, failures)
    }

    private sealed interface Found {
        class Manifest(val manifest: UpdateManifest) : Found
        class Absent(val release: GitHubRelease?) : Found
    }

    private fun loadSource(source: ReleaseSource, fetcher: TextFetcher, api: ReleaseApi, log: (String) -> Unit): Found {
        // 1. 按固定地址取；取到且内容对就用。
        val firstUrl = runCatching { fixedManifestUrl(source, fetcher) }.getOrNull()
        var firstError: Throwable? = null
        if (firstUrl != null) {
            try {
                return Found.Manifest(readManifest(source, fetcher, firstUrl))
            } catch (error: Exception) {
                firstError = error
                log("${label(source)}：$firstUrl 没取到（$error），改查发布接口")
            }
        }
        // 2. 问发布接口这个发布里有没有 manifest；接口出错或返回的不是发布直接抛，算读取失败。
        val release = releaseOf(source, api)
        if (release == null || !release.hasManifest()) return Found.Absent(release)
        // 3. 接口说有这个文件：第一步没取到就是读取失败；Beta 订阅没给出这个标签时按接口的标签再取一次。
        val url = if (source == ReleaseSource.STABLE) stableManifestUrl() else manifestUrl(release.tagName)
        if (url == firstUrl) throw firstError ?: IOException("没有取到 ${UpdateManifest.FILE_NAME}")
        return Found.Manifest(readManifest(source, fetcher, url))
    }

    /** 不经接口就能确定的 manifest 地址；Beta 要先从发布订阅里找到标签。 */
    private fun fixedManifestUrl(source: ReleaseSource, fetcher: TextFetcher): String? = when (source) {
        ReleaseSource.STABLE -> stableManifestUrl()
        ReleaseSource.BETA -> fetcher.fetch(releasesFeedUrl())?.let(::newestBetaTag)?.let(::manifestUrl)
        ReleaseSource.CANARY -> manifestUrl(CANARY_TAG)
    }

    private fun readManifest(source: ReleaseSource, fetcher: TextFetcher, url: String): UpdateManifest {
        val text = fetcher.fetch(url) ?: throw IOException("没有取到 ${UpdateManifest.FILE_NAME}")
        val manifest = UpdateManifest.parse(text)
        val expectedChannel = when (source) {
            ReleaseSource.STABLE -> "stable"
            ReleaseSource.BETA -> "beta"
            ReleaseSource.CANARY -> "canary"
        }
        // 来源和 manifest 自报的通道对不上就不用，免得 Beta 订阅把 Canary 当成 Beta。
        if (manifest.channel != expectedChannel) throw InvalidContentException("更新信息的通道不对")
        return manifest
    }

    /**
     * 发布接口给的这个来源的发布；只有 Beta 在发布列表里一个 Beta 都没有时返回 null。
     * 接口出错或返回的不是发布都会抛异常。
     */
    private fun releaseOf(source: ReleaseSource, api: ReleaseApi): GitHubRelease? = when (source) {
        ReleaseSource.STABLE -> parseRelease(api.get("releases/latest"))
        ReleaseSource.CANARY -> parseRelease(api.get("releases/tags/$CANARY_TAG")).also {
            if (it.tagName != CANARY_TAG) throw InvalidContentException("发布接口返回的不是 Canary 发布")
        }
        ReleaseSource.BETA -> parseReleaseList(api.get(RELEASE_LIST_PATH))
            .firstOrNull { !it.draft && BETA_TAG_EXACT.matches(it.tagName) }
    }

    private fun parseRelease(text: String): GitHubRelease = decode { json.decodeFromString(GitHubRelease.serializer(), text) }

    private fun parseReleaseList(text: String): List<GitHubRelease> =
        decode { json.decodeFromString(ListSerializer(GitHubRelease.serializer()), text) }

    private inline fun <T> decode(block: () -> T): T = try {
        block()
    } catch (error: SerializationException) {
        throw InvalidContentException("发布接口返回的内容无法解析")
    } catch (error: IllegalArgumentException) {
        throw InvalidContentException("发布接口返回的内容无法解析")
    }

    private class InvalidContentException(message: String) : IOException(message)

    internal fun label(source: ReleaseSource) = when (source) {
        ReleaseSource.STABLE -> "正式版"
        ReleaseSource.BETA -> "Beta"
        ReleaseSource.CANARY -> "Canary"
    }

    /** 把读取错误说成用户看得懂的一句。 */
    internal fun describe(error: Throwable): String = when (error) {
        is HttpStatusException -> "服务器返回 HTTP ${error.code}"
        is InvalidContentException -> error.message.orEmpty()
        is UnknownHostException -> "域名解析失败"
        is ConnectException -> "无法连接服务器"
        is InterruptedIOException -> "连接超时"
        is SSLException -> "安全连接失败"
        is SerializationException, is IllegalArgumentException -> "更新信息内容无法解析"
        else -> error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
    }
}

/**
 * 网络实现：manifest 和发布订阅先直连 GitHub，失败再走插件下载共用的加速镜像；发布接口只直连。
 * 镜像内容不可信也没关系：下载的文件都要对上 manifest 的 SHA-256，
 * 装之前还要核对签名和构建号。
 */
class ModuleUpdateHttp(
    private val mirrors: List<String> = OfficialProviderRepository.PACK_MIRROR_PREFIXES,
    private val apiBase: String = API_BASE,
    private val log: (String) -> Unit = ModuleUpdateLog::info,
) : TextFetcher, ReleaseApi, ReleaseDownloader {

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

    /** 只有某个地址返回 2xx 才算取到；直连明确 404 时不再试镜像。都没取到时抛直连的错误。 */
    override fun fetch(url: String): String {
        var directError: IOException? = null
        for (candidate in candidates(url)) {
            try {
                return fetchOnce(candidate)
            } catch (error: IOException) {
                if (candidate == url) {
                    directError = error
                    if (error is HttpStatusException && error.code == 404) throw error
                }
            }
        }
        throw directError ?: IOException("无法连接 $url")
    }

    private fun fetchOnce(url: String): String =
        textClient.newCall(request(url)).execute().use { response ->
            if (!response.isSuccessful) throw HttpStatusException(response.code)
            response.body?.string() ?: throw IOException("空响应")
        }

    override fun get(path: String): String {
        val request = Request.Builder()
            .url(apiBase + path)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "HyperLyrics-Enhanced-Android")
            .header("Cache-Control", "no-cache")
            .build()
        return textClient.newCall(request).execute().use { response ->
            if (response.code != 200) throw HttpStatusException(response.code)
            response.body?.string() ?: throw IOException("空响应")
        }
    }

    override fun download(url: String, destination: File, expectedSize: Long, onProgress: (Long) -> Unit) {
        var lastError: IOException? = null
        val all = candidates(url)
        for ((index, candidate) in all.withIndex()) {
            val where = "${index + 1}/${all.size} ${hostOf(candidate)}"
            log("开始下载 ${destination.name}（地址 $where，共 $expectedSize 字节）")
            try {
                downloadOnce(candidate, destination, expectedSize) { written ->
                    onProgress(written)
                }
                log("下载完成 ${destination.name}（地址 $where）")
                return
            } catch (error: IOException) {
                destination.delete()
                log("下载失败 ${destination.name}（地址 $where）：${error.javaClass.simpleName} ${error.message}")
                lastError = error
            } catch (error: Throwable) {
                destination.delete()
                log("下载中断 ${destination.name}（地址 $where）：${error.javaClass.simpleName} ${error.message}")
                throw error
            }
        }
        throw lastError ?: IOException("无法下载 $url")
    }

    private fun downloadOnce(url: String, destination: File, expectedSize: Long, onProgress: (Long) -> Unit) {
        fileClient.newCall(request(url)).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body ?: throw IOException("空响应")
            var written = 0L
            var loggedStep = 0L
            body.byteStream().use { input ->
                destination.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        written += n
                        if (written > expectedSize) throw IOException("文件比预期大")
                        output.write(buffer, 0, n)
                        // 每下到两成记一条，排查「下不动」时能看出停在哪。
                        val step = if (expectedSize > 0) written * 5 / expectedSize else 0
                        if (step > loggedStep && step < 5) {
                            loggedStep = step
                            log("已下载 ${destination.name} $written / $expectedSize 字节")
                        }
                        onProgress(written)
                    }
                }
            }
            if (written != expectedSize) throw IOException("文件大小不符：$written / $expectedSize")
        }
    }

    private fun hostOf(url: String): String =
        runCatching { java.net.URI(url).host }.getOrNull() ?: "?"

    private fun request(url: String) = Request.Builder()
        .url(url)
        .header("User-Agent", "HyperLyrics-Enhanced-Android")
        .header("Cache-Control", "no-cache")
        .build()

    companion object {
        const val API_BASE = "https://api.github.com/repos/juren233/HyperLyrics-Enhanced/"
    }
}
