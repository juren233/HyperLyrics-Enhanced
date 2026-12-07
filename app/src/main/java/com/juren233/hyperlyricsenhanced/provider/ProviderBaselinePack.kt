/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.provider

import android.content.Context
import com.juren233.hyperlyricsenhanced.BuildConfig
import io.github.libxposed.api.XposedModule
import java.util.zip.ZipFile

/**
 * Baseline Provider Pack shipped inside the module APK under `assets/providers/`.
 *
 * The app process installs it as a regular remote Pack after the module is installed or
 * upgraded ([BundledProviderInstall]); target processes read it from the APK only as a fallback
 * while no installed Pack can be loaded (for example before the app is first opened). The Pack is fully
 * verified (catalog signature, SHA-256, Ed25519 and manifest compatibility) by the
 * `prepareAppleMusicBaselinePack` build task; at runtime it only gets the structural and
 * manifest checks of [ProviderPackVerifier.loadBundled], because it lives in the same APK as
 * the code that would verify it. The asset is stored uncompressed (`noCompress "hlp"`).
 */
internal object ProviderBaselinePack {
    private const val ASSET_PREFIX = "assets/providers/"

    @Volatile
    private var cached: Pair<String, VerifiedProviderPack?>? = null

    internal data class BaselineSnapshot(
        val manifest: ProviderPackManifest? = null,
        val present: Boolean = manifest != null,
    ) {
        companion object {
            val ABSENT = BaselineSnapshot()
        }
    }

    fun assetEntry(pluginId: String): String = "$ASSET_PREFIX$pluginId.hlp"

    /** [snapshot] 查过的「APK 里有没有这个基线条目」，与 [cached] 同一个键。 */
    @Volatile
    private var presence: Pair<String, Boolean>? = null

    /** [manifest] 查过的包内清单结果（含瘦包不存在时的 null），与 [cached] 同一个键。 */
    @Volatile
    private var cachedManifestEntry: Pair<String, ProviderPackManifest?>? = null

    /**
     * 同步读取基线包存在性与已缓存清单：已在内存缓存时直接返回缓存结果。
     * 未缓存时，只有 [checkArchive] 为 true 才打开 APK 检查 [assetEntry] 条目是否存在
     * （不读取内容也不验签），结果按 APK 与版本缓存；为 false 时不碰磁盘，只返回内存里已有的结果。
     */
    fun snapshot(context: Context, pluginId: String, checkArchive: Boolean = true): BaselineSnapshot =
        context.applicationInfo?.sourceDir?.let { apkPath -> snapshot(apkPath, pluginId, checkArchive) }
            ?: BaselineSnapshot.ABSENT

    fun snapshot(apkPath: String, pluginId: String, checkArchive: Boolean = true): BaselineSnapshot {
        val key = "$apkPath|$pluginId|${BuildConfig.VERSION_CODE}"
        cached?.let { (cachedKey, value) ->
            if (cachedKey == key) {
                return BaselineSnapshot(manifest = value?.manifest, present = value != null)
            }
        }
        cachedManifestEntry?.let { (cachedKey, manifest) ->
            if (cachedKey == key) {
                return BaselineSnapshot(manifest = manifest, present = manifest != null)
            }
        }
        presence?.let { (cachedKey, exists) ->
            if (cachedKey == key) return BaselineSnapshot(manifest = null, present = exists)
        }
        if (!checkArchive) return BaselineSnapshot.ABSENT
        val exists = runCatching {
            ZipFile(apkPath).use { apk ->
                apk.getEntry(assetEntry(pluginId)) != null
            }
        }.getOrDefault(false)
        presence = key to exists
        return BaselineSnapshot(manifest = null, present = exists)
    }

    fun verified(context: Context, pluginId: String): VerifiedProviderPack? =
        verified(context.applicationInfo.sourceDir, pluginId)

    fun verified(module: XposedModule, pluginId: String): VerifiedProviderPack? =
        runCatching { verified(module.getModuleApplicationInfo().sourceDir, pluginId) }
            .getOrNull()

    fun verified(apkPath: String, pluginId: String): VerifiedProviderPack? {
        val key = "$apkPath|$pluginId|${BuildConfig.VERSION_CODE}"
        cached?.let { (cachedKey, value) -> if (cachedKey == key) return value }
        return synchronized(this) {
            cached?.let { (cachedKey, value) -> if (cachedKey == key) return value }
            val result = runCatching {
                readBytes(apkPath, pluginId)?.let { packBytes ->
                    ProviderPackVerifier.loadBundled(packBytes = packBytes)
                }
            }.getOrNull()
            cached = key to result
            result
        }
    }

    fun manifest(context: Context, pluginId: String): ProviderPackManifest? =
        verified(context, pluginId)?.manifest

    /**
     * Only the baseline manifest, without reading its DEX. Target processes use it to
     * decide between an installed remote Pack and a newer baseline before loading either.
     */
    fun manifest(module: XposedModule, pluginId: String): ProviderPackManifest? =
        runCatching { module.getModuleApplicationInfo().sourceDir }.getOrNull()
            ?.let { apkPath -> manifest(apkPath, pluginId) }

    /** 只读包内清单并按路径与版本缓存（含瘦包无内置包时的 null），供主程序与目标进程复用。 */
    fun manifest(apkPath: String, pluginId: String): ProviderPackManifest? {
        val key = "$apkPath|$pluginId|${BuildConfig.VERSION_CODE}"
        cached?.takeIf { it.first == key }?.let { return it.second?.manifest }
        cachedManifestEntry?.takeIf { it.first == key }?.let { return it.second }
        return synchronized(this) {
            cached?.takeIf { it.first == key }?.let { return@synchronized it.second?.manifest }
            cachedManifestEntry?.takeIf { it.first == key }?.let { return@synchronized it.second }
            readManifest(apkPath, pluginId).also { result ->
                cachedManifestEntry = key to result
                presence = key to (result != null)
            }
        }
    }

    /** 内置包原始字节，交给 [OfficialProviderInstaller.install] 按远程包完整校验后安装。 */
    fun bytes(apkPath: String, pluginId: String): ByteArray? = readBytes(apkPath, pluginId)

    private fun readManifest(apkPath: String, pluginId: String): ProviderPackManifest? =
        runCatching {
            ZipFile(apkPath).use { apk ->
                val entry = apk.getEntry(assetEntry(pluginId)) ?: return@use null
                apk.getInputStream(entry).use(ProviderPackVerifier::readManifest)
            }
        }.getOrNull()

    private fun readBytes(apkPath: String, pluginId: String): ByteArray? = runCatching {
        ZipFile(apkPath).use { apk ->
            val entry = apk.getEntry(assetEntry(pluginId)) ?: return@use null
            apk.getInputStream(entry).use { it.readBytes() }
        }
    }.getOrNull()
}
