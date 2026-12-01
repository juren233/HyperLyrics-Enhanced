/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

/** 一次更新要下载什么。 */
sealed interface ModuleUpdatePlan {
    val manifest: UpdateManifest
    val variant: ModuleBuildVariant
    val full: ReleaseFile

    /** 下补丁，用已装的 APK 还原出瘦包；任何一步失败都回退到 [full]。 */
    data class Patch(
        override val manifest: UpdateManifest,
        override val variant: ModuleBuildVariant,
        override val full: ReleaseFile,
        val patch: PatchFile,
        val target: SlimTarget,
    ) : ModuleUpdatePlan

    /** 直接下完整包。 */
    data class Full(
        override val manifest: UpdateManifest,
        override val variant: ModuleBuildVariant,
        override val full: ReleaseFile,
    ) : ModuleUpdatePlan
}

/** 「立即切换至某通道版本」选出的结果。 */
sealed interface ChannelSwitchPick {
    /** 所选通道最新的版本不比当前旧：装它。 */
    data class Install(val manifest: UpdateManifest) : ChannelSwitchPick

    /** 所选通道最新的版本 [newest] 比当前旧：切过去是降级，不切。 */
    data class Downgrade(val newest: UpdateManifest) : ChannelSwitchPick

    /** 所选通道没有这种包可装。 */
    data object NoneAvailable : ChannelSwitchPick
}

/**
 * 纯逻辑：从各来源的 manifest 里选出要装的版本，并决定走补丁还是完整包。
 */
object ModuleUpdatePlanner {

    const val RELEASE_DOWNLOAD_PREFIX = "https://github.com/juren233/HyperLyrics-Enhanced/releases/download/"

    private val SAFE_NAME = Regex("^[A-Za-z0-9._+-]{1,200}$")
    private val SAFE_TAG = Regex("^[A-Za-z0-9._+-]{1,100}$")
    private val SHA256 = Regex("^[0-9a-f]{64}$")

    /**
     * 自动更新：只在选定通道看得到的版本里取构建号最高、且严格高于 [installedVersionCode] 的那个，不降级。
     * 构建号相同时优先更稳定的来源。
     */
    fun pickNewest(
        manifests: Map<ReleaseSource, UpdateManifest>,
        channel: ModuleUpdateChannel,
        variant: ModuleBuildVariant,
        installedVersionCode: Long,
    ): UpdateManifest? = channel.sources
        .mapNotNull { source -> manifests[source]?.let { source to it } }
        .filter { (_, manifest) -> isUsable(manifest, variant) }
        .filter { (_, manifest) -> manifest.versionCode > installedVersionCode }
        .sortedWith(compareByDescending<Pair<ReleaseSource, UpdateManifest>> { it.second.versionCode }.thenBy { it.first.ordinal })
        .firstOrNull()?.second

    /**
     * 切换 Debug / Release：允许同构建号（只是换一种包），但仍不降级。
     */
    fun pickForVariantSwitch(
        manifests: Map<ReleaseSource, UpdateManifest>,
        channel: ModuleUpdateChannel,
        variant: ModuleBuildVariant,
        installedVersionCode: Long,
    ): UpdateManifest? = pickNewest(manifests, channel, variant, installedVersionCode - 1)

    /**
     * 装的包和所选通道不同时切到所选通道：取通道看得到的版本里构建号最高的那个（相同构建号时优先所选通道自己的发布），
     * 比当前构建号小就是降级；相等或更高就装它。
     */
    fun pickForChannelSwitch(
        manifests: Map<ReleaseSource, UpdateManifest>,
        channel: ModuleUpdateChannel,
        variant: ModuleBuildVariant,
        installedVersionCode: Long,
    ): ChannelSwitchPick {
        val newest = channel.sources
            .mapNotNull { source -> manifests[source]?.let { source to it } }
            .filter { (_, manifest) -> isUsable(manifest, variant) }
            .sortedWith(compareByDescending<Pair<ReleaseSource, UpdateManifest>> { it.second.versionCode }.thenByDescending { it.first.ordinal })
            .firstOrNull()?.second
            ?: return ChannelSwitchPick.NoneAvailable
        return if (newest.versionCode < installedVersionCode) ChannelSwitchPick.Downgrade(newest) else ChannelSwitchPick.Install(newest)
    }

    /** 有已装 APK 对得上的补丁就走补丁，否则走完整包。 */
    fun plan(manifest: UpdateManifest, variant: ModuleBuildVariant, installedApkSha256: String?): ModuleUpdatePlan? {
        if (!isUsable(manifest, variant)) return null
        val entry = manifest.variant(variant) ?: return null
        val patch = installedApkSha256?.lowercase()?.let { sha ->
            entry.patches.firstOrNull { it.baseApkSha256 == sha && isSafe(it.file, it.sha256) }
        }
        return if (patch != null) {
            ModuleUpdatePlan.Patch(manifest, variant, entry.full, patch, entry.slim)
        } else {
            ModuleUpdatePlan.Full(manifest, variant, entry.full)
        }
    }

    fun downloadUrl(manifest: UpdateManifest, file: String): String {
        require(SAFE_TAG.matches(manifest.tag) && SAFE_NAME.matches(file) && file != "." && file != "..") {
            "发布文件名不合法"
        }
        return "$RELEASE_DOWNLOAD_PREFIX${manifest.tag}/$file"
    }

    private fun isUsable(manifest: UpdateManifest, variant: ModuleBuildVariant): Boolean {
        if (manifest.schema != UpdateManifest.SCHEMA || !SAFE_TAG.matches(manifest.tag)) return false
        val entry = manifest.variant(variant) ?: return false
        return isSafe(entry.full.file, entry.full.sha256) && entry.full.size > 0 &&
            SHA256.matches(entry.slim.sha256)
    }

    private fun isSafe(file: String, sha256: String): Boolean =
        SAFE_NAME.matches(file) && file != "." && file != ".." && SHA256.matches(sha256)
}
