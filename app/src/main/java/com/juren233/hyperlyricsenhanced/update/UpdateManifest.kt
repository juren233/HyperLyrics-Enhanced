/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 模块自动更新通道；数值写进偏好，顺序与设置页下拉一致。 */
enum class ModuleUpdateChannel(val prefValue: Int) {
    OFF(0),
    STABLE(1),
    BETA(2),
    CANARY(3);

    /** 这个通道会看哪些发布来源：选得越激进，看到的来源越多，取其中构建号最高的。 */
    val sources: List<ReleaseSource>
        get() = when (this) {
            OFF -> emptyList()
            STABLE -> listOf(ReleaseSource.STABLE)
            BETA -> listOf(ReleaseSource.STABLE, ReleaseSource.BETA)
            CANARY -> listOf(ReleaseSource.STABLE, ReleaseSource.BETA, ReleaseSource.CANARY)
        }

    companion object {
        fun fromPref(value: Int): ModuleUpdateChannel = entries.firstOrNull { it.prefValue == value } ?: OFF

        private val CHANNEL_SUFFIX = Regex("-(canary|beta)(\\.\\d+)?$", RegexOption.IGNORE_CASE)

        /** 已装的包属于哪个通道：版本名带 -canary 是 Canary，带 -beta 是 Beta，没有后缀是正式版。 */
        fun ofVersionName(versionName: String): ModuleUpdateChannel =
            when (CHANNEL_SUFFIX.find(versionName)?.groupValues?.get(1)?.lowercase()) {
                "canary" -> CANARY
                "beta" -> BETA
                else -> STABLE
            }
    }
}

/** 发布来源，按稳定程度从高到低。 */
enum class ReleaseSource { STABLE, BETA, CANARY }

/** 构建类型；key 与 update-manifest.json 的 variants 键一致。 */
enum class ModuleBuildVariant(val key: String) {
    RELEASE("release"),
    DEBUG("debug");

    companion object {
        /** Canary 只提供 Debug 包，所以 Canary 通道总是 Debug。 */
        fun wanted(channel: ModuleUpdateChannel, debugPreferred: Boolean): ModuleBuildVariant =
            if (channel == ModuleUpdateChannel.CANARY || debugPreferred) DEBUG else RELEASE
    }
}

@Serializable
data class UpdateManifest(
    val schema: Int,
    val channel: String,
    val tag: String,
    val versionName: String,
    val versionCode: Long,
    val variants: Map<String, VariantManifest> = emptyMap(),
) {
    fun variant(variant: ModuleBuildVariant): VariantManifest? = variants[variant.key]

    companion object {
        const val SCHEMA = 1
        const val FILE_NAME = "update-manifest.json"
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): UpdateManifest = json.decodeFromString(serializer(), text)
    }
}

@Serializable
data class VariantManifest(
    val full: ReleaseFile,
    val slim: SlimTarget,
    val patches: List<PatchFile> = emptyList(),
)

@Serializable
data class ReleaseFile(val file: String, val size: Long, val sha256: String)

@Serializable
data class SlimTarget(val size: Long, val sha256: String)

@Serializable
data class PatchFile(
    val fromVersionCode: Long,
    val baseApkSha256: String,
    val file: String,
    val size: Long,
    val sha256: String,
)
