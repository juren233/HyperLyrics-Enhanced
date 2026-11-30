/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.provider

import android.content.Context
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.common.PrefsBridge
import com.juren233.hyperlyricsenhanced.common.coroutines.ModuleThreads
import com.juren233.hyperlyricsenhanced.root.RootApplication
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * 随模块 APK 内置的插件包（`assets/providers/<id>.hlp`）在模块安装或升级后转存为已安装插件。
 *
 * 转存走 [OfficialProviderInstaller.install]，和用户从插件目录添加的插件完全一样：写入 LSPosed
 * 远程文件、验签缓存与安装记录，之后目标进程只按已安装插件加载。写远程文件需要 Xposed 服务，
 * 所以在主程序进程绑定服务后执行；服务未就绪或安装失败时不记完成，下次绑定再试。
 *
 * - 没装过，或已装版本比内置的旧：安装内置包；
 * - 已装版本不低于内置包：不动；
 * - 用户手动移除过：不装回。
 */
internal object BundledProviderInstall {

    /** 本核心版本的内置包已处理完（已转存、无需转存或用户移除过），同一版本不再读 APK。 */
    const val SYNCED_CORE_VERSION_KEY = "key_official_provider_bundled_synced_core"

    private const val AWAIT_POLL_MS = 200L

    /** 随 Release 包内置的插件。 */
    val BUNDLED_PLUGIN_IDS: List<String> = listOf(OfficialProviderCatalog.APPLE_MUSIC_PLUGIN_ID)

    enum class Decision {
        INSTALL,
        UP_TO_DATE,
        REMOVED_BY_USER,
        NO_BUNDLED_PACK,
    }

    enum class Result {
        /** 服务未就绪，没有处理，等下次绑定。 */
        SERVICE_UNAVAILABLE,

        /** 本核心版本已处理过，没有读 APK。 */
        ALREADY_SYNCED,

        /** 全部插件已处理，记下本核心版本。 */
        SYNCED,

        /** 至少一个插件转存失败，不记完成，下次绑定再试。 */
        FAILED,
    }

    private val executor: ExecutorService by lazy {
        Executors.newSingleThreadExecutor { runnable ->
            ModuleThreads.newThread("hle-bundled-provider", task = runnable)
        }
    }

    fun decide(
        bundledVersionCode: Int,
        installedVersionCode: Int,
        removedByUser: Boolean,
    ): Decision = when {
        bundledVersionCode <= 0 -> Decision.NO_BUNDLED_PACK
        removedByUser -> Decision.REMOVED_BY_USER
        installedVersionCode >= bundledVersionCode -> Decision.UP_TO_DATE
        else -> Decision.INSTALL
    }

    /** Xposed 服务绑定后调用；在单独线程里串行执行，不阻塞服务回调。 */
    fun syncInBackground(context: Context) {
        val appContext = context.applicationContext ?: context
        val apkPath = appContext.applicationInfo.sourceDir
        executor.execute {
            runCatching { sync(appContext, apkPath) }.onFailure { error ->
                OfficialProviderAcquisitionLog.error(
                    "内置插件转存异常: error=${OfficialProviderAcquisitionLog.describe(error)}",
                    error,
                )
            }
        }
    }

    fun isSyncedForCurrentCore(): Boolean =
        PrefsBridge.getInt(SYNCED_CORE_VERSION_KEY, 0) == BuildConfig.VERSION_CODE

    /** 等到本核心版本的内置包处理完或超时；返回是否已处理完。 */
    fun awaitSynced(timeoutMs: Long): Boolean {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000
        while (true) {
            if (isSyncedForCurrentCore()) return true
            if (System.nanoTime() >= deadline) return false
            Thread.sleep(AWAIT_POLL_MS)
        }
    }

    fun sync(context: Context, apkPath: String): Result {
        if (RootApplication.xposedService == null) return Result.SERVICE_UNAVAILABLE
        if (isSyncedForCurrentCore()) return Result.ALREADY_SYNCED
        var allSettled = true
        BUNDLED_PLUGIN_IDS.forEach { pluginId ->
            if (!syncPlugin(context, apkPath, pluginId)) allSettled = false
        }
        if (!allSettled) return Result.FAILED
        PrefsBridge.putInt(SYNCED_CORE_VERSION_KEY, BuildConfig.VERSION_CODE)
        return Result.SYNCED
    }

    /** @return 是否处理完（含无需转存）；安装失败返回 false。 */
    private fun syncPlugin(context: Context, apkPath: String, pluginId: String): Boolean {
        val installedVersionCode = PrefsBridge.getInt(
            OfficialProviderCatalog.installedVersionKey(pluginId),
            0,
        )
        val removedByUser = PrefsBridge.getBoolean(OfficialProviderCatalog.removedKey(pluginId), false)
        val bundledManifest = ProviderBaselinePack.manifest(apkPath, pluginId)
        val decision = decide(
            bundledVersionCode = bundledManifest?.versionCode ?: 0,
            installedVersionCode = installedVersionCode,
            removedByUser = removedByUser,
        )
        if (decision != Decision.INSTALL) {
            OfficialProviderAcquisitionLog.info(
                "内置插件无需转存: id=$pluginId decision=$decision " +
                    "bundled=${bundledManifest?.versionCode ?: 0} installed=$installedVersionCode",
            )
            return true
        }
        return runCatching {
            val packBytes = requireNotNull(ProviderBaselinePack.bytes(apkPath, pluginId)) {
                "内置插件包读取失败"
            }
            val installed = OfficialProviderInstaller.install(
                context = context,
                packBytes = packBytes,
                requireRemoteFile = true,
                // 沿用用户原来的开关：转存不该把用户关掉的插件重新打开。
                enabled = PrefsBridge.getBoolean(
                    OfficialProviderCatalog.enabledKey(pluginId),
                    pluginId == OfficialProviderCatalog.APPLE_MUSIC_PLUGIN_ID,
                ),
            )
            require(installed.pluginId == pluginId) {
                "内置插件 ID 不一致: expected=$pluginId actual=${installed.pluginId}"
            }
            OfficialProviderAcquisitionLog.info(
                "内置插件已转存为已安装插件: id=$pluginId version=${installed.versionCode} " +
                    "name=${installed.versionName} previousInstalled=$installedVersionCode",
            )
        }.onFailure { error ->
            OfficialProviderAcquisitionLog.warn(
                "内置插件转存失败，下次启动重试: id=$pluginId " +
                    "bundled=${bundledManifest?.versionCode} installed=$installedVersionCode " +
                    "error=${OfficialProviderAcquisitionLog.describe(error)}",
                error,
            )
        }.isSuccess
    }

    /**
     * 过渡规则：本核心版本的转存完成前，内置包比已安装的新就先加载内置包，
     * 免得模块升级后到转存完成这段时间里目标 App 用上旧版插件。
     *
     * 转存完成（[syncedCoreVersionCode] 等于当前核心版本）后直接返回 false，不读 APK；
     * 没装过（交给「没有可用已安装插件」的兜底）或用户移除过也返回 false。
     * [bundledVersionCode] 只在需要比较时才调用，调用方在里面读 APK 内置包清单。
     */
    fun preferBundledBeforeSync(
        syncedCoreVersionCode: Int,
        coreVersionCode: Int,
        installedVersionCode: Int,
        removedByUser: Boolean,
        bundledVersionCode: () -> Int,
    ): Boolean {
        if (syncedCoreVersionCode == coreVersionCode) return false
        if (installedVersionCode <= 0 || removedByUser) return false
        return bundledVersionCode() > installedVersionCode
    }

    /**
     * 目标进程读 APK 内置包兜底的条件：只在没有可用的已安装插件时由调用方使用；
     * 用户移除过不兜底，被判为坏版本的同一版本也不再从 APK 加载。
     */
    fun fallbackAllowed(
        removedByUser: Boolean,
        bundledVersionCode: Int,
        badVersionCodes: Set<Int>,
    ): Boolean = !removedByUser && bundledVersionCode > 0 && bundledVersionCode !in badVersionCodes
}
