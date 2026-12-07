/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.provider.auto

import com.juren233.hyperlyricsenhanced.common.coroutines.ModuleDispatchers
import android.content.Context
import com.juren233.hyperlyricsenhanced.common.PrefsBridge
import com.juren233.hyperlyricsenhanced.provider.BundledProviderInstall
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderAcquisitionLog
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderItem
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderRepository
import com.juren233.hyperlyricsenhanced.provider.ProviderAutoUpdateDecision
import com.juren233.hyperlyricsenhanced.provider.ProviderBaselinePack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

/**
 * 后台自动更新已安装且已启用的插件（HLE 插件化计划 1.3）；模块是不带内置插件包的瘦包时，
 * 顺带装上没装过的内置插件。
 *
 * 分两步：[findUpdates] 只拉目录并判断哪些插件有新版本，不依赖 Xposed service，
 * 只有确有内置插件要补装时才通过 moduleScope 读作用域（调用方在里面等 service）；
 * 只有确有可更新项时，调用方才需要等 service 绑定并执行 [install]。这样没有更新的
 * 绝大多数检查周期里，后台进程很快就能结束，不必空等 service。
 *
 * 安装一律走 Remote File 并写后校验，不允许退回应用私有目录。每个插件更新成功后
 * 发一条通知，提醒用户重启对应的音乐 App 以加载新插件。
 */
object OfficialProviderAutoUpdater {

    data class Outcome(
        val checked: Int,
        val updated: List<String>,
        val failed: List<String>,
    )

    /** 一次检查的结果：已检查的插件数，以及其中确有新版本、待安装的插件。 */
    class Plan internal constructor(
        val checked: Int,
        internal val pending: List<OfficialProviderItem>,
    ) {
        val hasUpdates: Boolean get() = pending.isNotEmpty()

        fun pendingIds(): String = pending.joinToString { it.catalog.id }
    }

    suspend fun findUpdates(
        context: Context,
        moduleScope: suspend () -> Set<String>?,
    ): Plan = withContext(ModuleDispatchers.IO) {
        // includeTargetState=false：后台只读界面流程持久化的目标状态缓存，
        // 不触发 root 读回（未授权时会反复弹授权）；缓存为空时坏版本降级
        // 自然退化为不降级。
        val items = OfficialProviderRepository.loadItems(context, includeTargetState = false)
        plan(
            items = items,
            moduleApkPath = context.applicationInfo.sourceDir,
            removedByUser = { id -> PrefsBridge.getBoolean(OfficialProviderCatalog.removedKey(id), false) },
            hasInstalledTarget = { packages ->
                packages.any { pkg ->
                    runCatching { context.packageManager.getApplicationInfo(pkg, 0) }.isSuccess
                }
            },
            moduleScope = moduleScope,
        )
    }

    internal suspend fun plan(
        items: List<OfficialProviderItem>,
        moduleApkPath: String,
        removedByUser: (String) -> Boolean,
        hasInstalledTarget: (Collection<String>) -> Boolean = { true },
        moduleScope: suspend () -> Set<String>?,
    ): Plan {
        val updatable = items.filter { it.enabled && it.installed && !it.needsRepair }
        val pending = updatable.filter { item ->
            val release = item.selectedRelease ?: return@filter false
            ProviderAutoUpdateDecision.shouldReplace(
                installedVersionCode = item.installedVersionCode,
                candidateVersionCode = release.versionCode,
                badVersionCodes = item.badVersionCodes,
            )
        }
        // 应用内更新装的瘦包不带内置插件包，BundledProviderInstall 没有包可转存：
        // 没装过、也没被用户删除过的内置插件，在目标 App 已安装且模块作用域里启用了它时从目录装上。
        // 目标 App 本身没装时根本不可能在作用域内，直接跳过以避免空等 Xposed 服务绑定。
        // 删除插件不会撤掉作用域，所以删除标记先挡；作用域读不到（服务没绑上或读取失败）时这一轮不装。
        val bundledCandidates = items.filter { item ->
            item.catalog.id in BundledProviderInstall.BUNDLED_PLUGIN_IDS &&
                item.enabled && !item.installed && item.selectedRelease != null &&
                !removedByUser(item.catalog.id) &&
                hasInstalledTarget(targetPackages(item)) &&
                ProviderBaselinePack.manifest(moduleApkPath, item.catalog.id) == null
        }
        val missingBundled = if (bundledCandidates.isEmpty()) {
            emptyList()
        } else {
            val scope = moduleScope()
            if (scope == null) {
                OfficialProviderAcquisitionLog.info(
                    "读不到模块作用域，本轮不补装内置插件: ids=${bundledCandidates.joinToString { it.catalog.id }}",
                )
                emptyList()
            } else {
                bundledCandidates.filter { item -> targetPackages(item).any(scope::contains) }
            }
        }
        return Plan(checked = updatable.size + missingBundled.size, pending = pending + missingBundled)
    }

    private fun targetPackages(item: OfficialProviderItem): Collection<String> =
        OfficialProviderCatalog.definitionForId(item.catalog.id)?.targetPackages ?: item.catalog.targetPackages

    /** 模块在 LSPosed 里的作用域；服务没绑上（[readScope] 为 null）或读取失败时返回 null。 */
    internal fun moduleScopeOf(readScope: (() -> List<String>)?): Set<String>? =
        readScope?.let { read ->
            runCatching { read().toSet() }
                .onFailure { error ->
                    OfficialProviderAcquisitionLog.warn(
                        "读取模块作用域失败: error=${OfficialProviderAcquisitionLog.describe(error)}",
                        error,
                    )
                }
                .getOrNull()
        }

    suspend fun install(context: Context, plan: Plan): Outcome = withContext(ModuleDispatchers.IO) {
        val updated = mutableListOf<String>()
        val failed = mutableListOf<String>()
        plan.pending.forEach { item ->
            val release = item.selectedRelease ?: return@forEach
            try {
                OfficialProviderRepository.downloadAndInstall(
                    context = context,
                    item = item,
                    requireRemoteFile = true,
                )
                updated += item.catalog.id
                ProviderUpdateNotifier.notifyUpdated(context, item.catalog)
                OfficialProviderAcquisitionLog.info(
                    "插件后台自动更新完成: id=${item.catalog.id} " +
                        "${item.installedVersionCode} -> ${release.versionCode}",
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failed += item.catalog.id
                OfficialProviderAcquisitionLog.warn(
                    "插件后台自动更新失败: id=${item.catalog.id} " +
                        "${item.installedVersionCode} -> ${release.versionCode} " +
                        "error=${OfficialProviderAcquisitionLog.describe(e)}",
                )
            }
        }
        Outcome(checked = plan.checked, updated = updated, failed = failed)
    }
}
