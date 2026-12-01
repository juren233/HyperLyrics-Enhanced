package com.juren233.hyperlyricsenhanced.utils

import com.juren233.hyperlyricsenhanced.common.coroutines.ModuleDispatchers
import com.juren233.hyperlyricsenhanced.update.ModuleBuildVariant
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateChannel
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateHttp
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateInfoCache
import com.juren233.hyperlyricsenhanced.update.ModuleUpdatePlanner
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateSources
import com.juren233.hyperlyricsenhanced.update.ReleaseSource
import com.juren233.hyperlyricsenhanced.update.GitHubAsset
import com.juren233.hyperlyricsenhanced.update.GitHubRelease
import com.juren233.hyperlyricsenhanced.update.ReleaseApi
import com.juren233.hyperlyricsenhanced.update.TextFetcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.IOException

/** 版本显示格式「版本名-构建号」，如 8.4.0-canary-240114；关于页、主页头卡与新版本提示共用。 */
fun formatAppVersion(versionName: String, versionCode: Long): String = "$versionName-$versionCode"

data class AvailableUpdate(
    val versionName: String,
    val versionCode: Long,
) {
    val displayVersion: String = formatAppVersion(versionName, versionCode)
}

object UpdateData {
    private val _availableUpdate = MutableStateFlow<AvailableUpdate?>(null)
    val availableUpdate = _availableUpdate.asStateFlow()

    private val _updating = MutableStateFlow<AvailableUpdate?>(null)

    /** 自动更新正在下载安装的版本；主页头卡和关于页这时显示「正在更新 x」。 */
    val updating = _updating.asStateFlow()

    /** 自动更新开始下载安装 [update]；没装上时「有新版本」要能接着显示它。 */
    fun beginUpdating(update: AvailableUpdate) {
        _availableUpdate.update { current -> if (current == null || current.versionCode < update.versionCode) update else current }
        _updating.value = update
    }

    /** 下载安装结束（失败或中断）；成功时进程已被替换，走不到这里。 */
    fun endUpdating(update: AvailableUpdate) {
        _updating.compareAndSet(update, null)
    }

    /** 只给单测用：清掉别的用例留下的「有新版本」「正在更新」。 */
    internal fun resetForTest() {
        _availableUpdate.value = null
        _updating.value = null
    }

    /** 回到前台时调用：按所选通道刷新版本号下面那行「有新版本」。 */
    suspend fun refresh(
        channel: ModuleUpdateChannel,
        variant: ModuleBuildVariant,
        currentVersionName: String,
        currentVersionCode: Long,
    ) {
        check(channel, variant, currentVersionName, currentVersionCode)
    }

    /**
     * 查一次可用的新版本并更新 [availableUpdate]：
     * - 开了自动更新就按所选通道看（Beta 看正式版和 Beta，Canary 三个都看），没开只看正式版；
     * - 正式版还没有更新信息文件时（8.4.1 及更早），正式版部分用发布接口返回的这个正式版判断；
     * - 成功时返回比当前新的版本（没有为 null）；通道里有一个来源读取失败就返回失败，[availableUpdate] 保持不变。
     * - 读成功的更新信息记到 [infoCache]，接着点版本号或立即切换时直接拿来下载。
     * 关于页点版本号、未开启自动更新时也用这个。
     */
    internal suspend fun check(
        channel: ModuleUpdateChannel,
        variant: ModuleBuildVariant,
        currentVersionName: String,
        currentVersionCode: Long,
        fetcher: TextFetcher = ModuleUpdateHttp(),
        api: ReleaseApi = fetcher as? ReleaseApi ?: ModuleUpdateHttp(),
        infoCache: ModuleUpdateInfoCache = ModuleUpdateInfoCache.shared,
    ): Result<AvailableUpdate?> {
        val lookup = if (channel == ModuleUpdateChannel.OFF) ModuleUpdateChannel.STABLE else channel
        val loaded = withContext(ModuleDispatchers.IO) { ModuleUpdateSources.loadAll(lookup, fetcher, api) }
        if (loaded.failed.isNotEmpty()) return Result.failure(IOException(loaded.failureReason()))
        infoCache.put(lookup, loaded)
        val fromManifests = ModuleUpdatePlanner.pickNewest(loaded.manifests, lookup, variant, currentVersionCode)
            ?.let { AvailableUpdate(versionName = it.versionName, versionCode = it.versionCode) }
        val fromStableRelease = loaded.releases[ReleaseSource.STABLE]?.let { release ->
            val latest = latestFromRelease(release)
                ?: return Result.failure(IOException("${ModuleUpdateSources.label(ReleaseSource.STABLE)}（发布信息无法识别）"))
            latest.takeIf {
                isUpdateAvailable(
                    latestVersionName = it.versionName,
                    latestVersionCode = it.versionCode,
                    currentVersionName = currentVersionName,
                    currentVersionCode = currentVersionCode,
                )
            }
        }
        val latest = listOfNotNull(fromManifests, fromStableRelease).maxByOrNull { it.versionCode }
        _availableUpdate.value = latest
        return Result.success(latest)
    }

    /** 没有更新信息文件的正式版：版本名取自标签 vX.Y.Z，构建号取自 APK 文件名。认不出时为 null。 */
    internal fun latestFromRelease(release: GitHubRelease): AvailableUpdate? {
        val versionName = parseReleaseVersionName(release.tagName) ?: return null
        val versionCode = extractReleaseVersionCode(
            assetNames = release.assets.map(GitHubAsset::name),
            versionName = versionName,
        ) ?: return null
        return AvailableUpdate(versionName = versionName, versionCode = versionCode)
    }

    internal fun isUpdateAvailable(
        latestVersionName: String,
        latestVersionCode: Long,
        currentVersionName: String,
        currentVersionCode: Long,
    ): Boolean {
        if (parseVersionParts(latestVersionName) == null) return false
        if (parseVersionParts(currentVersionName) == null) return false
        return latestVersionCode > currentVersionCode
    }

    internal fun extractReleaseVersionCode(
        assetNames: List<String>,
        versionName: String,
    ): Long? {
        val versionCodeRegex = Regex(
            """v${Regex.escape(versionName)}-(\d+)\.apk$""",
            RegexOption.IGNORE_CASE,
        )
        return assetNames
            .sortedBy { assetName -> if (assetName.contains("release", ignoreCase = true)) 0 else 1 }
            .firstNotNullOfOrNull { assetName ->
                versionCodeRegex.find(assetName.trim())
                    ?.groupValues
                    ?.getOrNull(1)
                    ?.toLongOrNull()
            }
    }

    private fun parseReleaseVersionName(tagName: String): String? {
        val match = Regex("^v(\\d+\\.\\d+\\.\\d+)$").matchEntire(tagName.trim())
            ?: return null
        return match.groupValues[1]
    }

    private fun parseVersionParts(versionName: String): List<Int>? {
        val normalized = versionName.trim()
            .removePrefix("v")
            .substringBefore('-')
            .substringBefore('+')
        if (!normalized.matches(Regex("\\d+\\.\\d+\\.\\d+"))) return null
        return normalized.split('.').mapNotNull(String::toIntOrNull)
    }
}
