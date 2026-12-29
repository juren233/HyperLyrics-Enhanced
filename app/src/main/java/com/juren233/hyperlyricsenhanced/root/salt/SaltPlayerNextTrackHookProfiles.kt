package com.juren233.hyperlyricsenhanced.root.salt

import com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderDexMethodQuery

internal data class SaltPlayerNextTrackProfile(
    val versionName: String,
    val controllerClassName: String = "com.salt.music.service.MusicController",
    val songClassName: String = "com.salt.music.data.entry.Song",
)

internal object SaltPlayerNextTrackHookProfiles {
    const val CACHE_KEY = "salt-player-native-next-track-v1"
    const val CACHE_KEY_V13 = "salt-player-native-next-track-v2"

    fun resolve(versionName: String): SaltPlayerNextTrackProfile =
        SaltPlayerNextTrackProfile(versionName = versionName)

    fun usesNativeLyricon(versionName: String): Boolean =
        OfficialProviderCatalog.isSaltPlayerNativeLyriconVersion(versionName)

    internal fun isV13OrLater(versionName: String): Boolean {
        val major = versionName
            .substringBefore('-')
            .substringBefore('.')
            .toIntOrNull() ?: return false
        return major >= 13
    }

    /**
     * 兜底 DexKit 查询（仅在直接加载 [SaltPlayerNextTrackProfile.controllerClassName] 失败时使用）：
     * - 13.x（原 DEX 实证 13.1.0 / 2026122401）：`MusicController.<obf>(Song, List): void` 全局唯一；
     * - 12.x（原 DEX 实证 12.1.1 / 12.2.x）：`MusicController.<obf>(Song, long, long, Long): void` 全局唯一。
     */
    fun controllerQuery(profile: SaltPlayerNextTrackProfile): OfficialProviderDexMethodQuery =
        if (isV13OrLater(profile.versionName)) {
            OfficialProviderDexMethodQuery(
                cacheKey = CACHE_KEY_V13,
                declaringClassNamePrefix = profile.controllerClassName.substringBeforeLast('.') + ".",
                parameterTypeNames = listOf(profile.songClassName, "java.util.List"),
                returnTypeName = "void",
                isStatic = true,
            )
        } else {
            OfficialProviderDexMethodQuery(
                cacheKey = CACHE_KEY,
                declaringClassNamePrefix = profile.controllerClassName.substringBeforeLast('.') + ".",
                parameterTypeNames = listOf(profile.songClassName, "long", "long", "java.lang.Long"),
                returnTypeName = "void",
                isStatic = true,
            )
        }
}
