/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

import android.content.Context
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.common.coroutines.ModuleDispatchers
import com.juren233.hyperlyricsenhanced.root.utils.ShellUtils
import com.juren233.hyperlyricsenhanced.ui.MainActivity
import com.juren233.hyperlyricsenhanced.utils.AvailableUpdate
import com.juren233.hyperlyricsenhanced.utils.UpdateData
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 检查、下载、校验、root 静默安装，自动更新和设置页里的「立即切换」共用。
 */
object ModuleUpdater {

    sealed interface Outcome {
        data object Disabled : Outcome
        data object NoRoot : Outcome
        data object UpToDate : Outcome
        data object Installed : Outcome
        data class Failed(val reason: String) : Outcome

        /** 安装命令返回了失败；成功时本进程通常已被系统结束，走不到这里。 */
        data class InstallFailed(val versionName: String) : Outcome

        /** 切换通道时，所选通道最新的版本比当前还旧，切过去是降级，没有下载。 */
        data class Downgrade(val versionName: String, val versionCode: Long) : Outcome

        /** 用户点了「取消更新」：下载停了，临时文件已清掉。 */
        data object Cancelled : Outcome

        /** 已经有另一次更新在进行，这次没有开始。 */
        data object Busy : Outcome
    }

    sealed interface Request {
        /** 按通道和「Debug 调试包」开关自动更新，只装更高的构建号。 */
        data object Auto : Request

        /** 立即切换到另一种包，允许同构建号，直接下完整包。没开自动更新时按已装的包所属通道去找。 */
        data class SwitchVariant(val variant: ModuleBuildVariant) : Request

        /** 已装的包和所选通道 [channel] 不同：切到这个通道最新的版本，允许同构建号，不降级。[variant] 跟随「Debug 调试包」。 */
        data class SwitchChannel(val channel: ModuleUpdateChannel, val variant: ModuleBuildVariant) : Request
    }

    val installedVariant: ModuleBuildVariant
        get() = if (BuildConfig.DEBUG) ModuleBuildVariant.DEBUG else ModuleBuildVariant.RELEASE

    /** 已装的包属于哪个通道，看版本名后缀。 */
    val installedChannel: ModuleUpdateChannel
        get() = ModuleUpdateChannel.ofVersionName(BuildConfig.VERSION_NAME)

    /**
     * 切到 [variant] 这种包要发的请求，和设置页「立即切换」一致：
     * 所选通道 [selected] 开着且和已装的包所属通道 [installed] 不同，就切到所选通道的这种包；否则只换包。
     */
    fun switchRequest(
        variant: ModuleBuildVariant,
        selected: ModuleUpdateChannel,
        installed: ModuleUpdateChannel = installedChannel,
    ): Request = if (selected != ModuleUpdateChannel.OFF && selected != installed) {
        Request.SwitchChannel(selected, ModuleBuildVariant.wanted(selected, variant == ModuleBuildVariant.DEBUG))
    } else {
        Request.SwitchVariant(variant)
    }

    suspend fun run(
        context: Context,
        request: Request,
        hasRoot: suspend () -> Boolean = { ShellUtils.hasRootAccess() },
        fetcher: TextFetcher = ModuleUpdateHttp(),
        api: ReleaseApi = fetcher as? ReleaseApi ?: ModuleUpdateHttp(),
        downloader: ReleaseDownloader = fetcher as? ReleaseDownloader ?: ModuleUpdateHttp(),
        installer: ((File) -> Boolean)? = null,
        installerWithRelaunch: (File, Boolean) -> Boolean = { apk, relaunch ->
            if (installer != null) installer(apk) else RootPackageInstaller().install(apk, relaunch)
        },
        silentBackground: Boolean = false,
        foregroundStateProvider: () -> Pair<Boolean, String?> = { MainActivity.foregroundInstallState() },
        infoCache: ModuleUpdateInfoCache = ModuleUpdateInfoCache.shared,
        onProgress: (ModuleUpdateProgress) -> Unit = {},
    ): Outcome = withContext(ModuleDispatchers.IO) {
        // 下载是阻塞读，每收到一段数据就看一次有没有被取消，取消了就停下。
        val job = coroutineContext[Job]
        val report: (ModuleUpdateProgress) -> Unit = { job?.ensureActive(); onProgress(it) }
        val appContext = context.applicationContext ?: context
        val prefs = ModuleUpdatePrefs(appContext)
        // 没开自动更新时，只有用户点的「切换 Debug / Release 包」照样能切：按已装的包所属通道去找。
        val channel = prefs.channel.let {
            if (it == ModuleUpdateChannel.OFF && request is Request.SwitchVariant) installedChannel else it
        }
        if (channel == ModuleUpdateChannel.OFF) return@withContext Outcome.Disabled
        if (!hasRoot()) return@withContext Outcome.NoRoot

        /**
         * 按 [loaded] 选版本、下载、安装。[fromCache] 为真时用的是之前查到的更新信息：
         * 里面没有能装的版本、或按它下载失败（比如 Canary 期间又发了新构建，旧文件已被替换），返回 null，由外面重新检查。
         */
        suspend fun attempt(loaded: ModuleUpdateSources.Loaded, fromCache: Boolean): Outcome? {
            val manifests = loaded.manifests
            val installedCode = BuildConfig.VERSION_CODE.toLong()
            val (variant, manifest) = when (request) {
                Request.Auto -> prefs.wantedVariant.let { it to ModuleUpdatePlanner.pickNewest(manifests, channel, it, installedCode) }
                is Request.SwitchVariant -> request.variant to
                    ModuleUpdatePlanner.pickForVariantSwitch(manifests, channel, request.variant, installedCode)
                is Request.SwitchChannel -> {
                    // 有来源没读到就不能断定通道最新是哪一版，直接算失败，不拿读到的部分判断降级。
                    if (loaded.failed.isNotEmpty()) return Outcome.Failed(loaded.failureReason())
                    when (val pick = ModuleUpdatePlanner.pickForChannelSwitch(manifests, channel, request.variant, installedCode)) {
                        is ChannelSwitchPick.Downgrade -> {
                            if (fromCache) return null
                            ModuleUpdateLog.info("切换通道会降级: $installedCode -> ${pick.newest.versionCode}，不切换")
                            return Outcome.Downgrade(pick.newest.versionName, pick.newest.versionCode)
                        }
                        is ChannelSwitchPick.Install -> request.variant to pick.manifest
                        ChannelSwitchPick.NoneAvailable -> request.variant to null
                    }
                }
            }
            if (manifest == null) {
                if (fromCache) return null
                // 通道的每个来源都读到了，或发布接口确认没有 manifest，才算已是最新；有一个来源读取失败就是失败。
                if (loaded.failed.isNotEmpty()) return Outcome.Failed(loaded.failureReason())
                return Outcome.UpToDate
            }
            val installedApk = File(appContext.applicationInfo.sourceDir)
            val installedSha = if (request !is Request.SwitchVariant && variant == installedVariant) {
                runCatching { PatchBase.sha256(installedApk) }.getOrNull()
            } else {
                null
            }
            val plan = ModuleUpdatePlanner.plan(manifest, variant, installedSha)
                ?: return if (fromCache) null else Outcome.Failed("更新信息不完整")
            ModuleUpdateLog.info(
                "准备更新: $installedCode -> ${manifest.versionCode} (${manifest.versionName}) " +
                    "variant=${variant.key} plan=${plan::class.simpleName}",
            )
            // 每次更新用自己的临时目录：取消后上一次还在收尾时，新开始的那次不会被它删掉文件。
            val workDir = newWorkDir(File(appContext.cacheDir, WORK_DIR))
            // 自动更新开始下载安装：主页头卡和关于页的「有新版本」改成「正在更新」，没装上就改回来。
            val updating = if (request is Request.Auto) AvailableUpdate(manifest.versionName, manifest.versionCode) else null
            updating?.let(UpdateData::beginUpdating)
            try {
                val prepared = ModuleUpdateEngine(downloader, AndroidApkVerifier(appContext), ModuleUpdateLog::info)
                    .prepare(plan, installedApk, workDir, report)
                job?.ensureActive()
                return when (prepared) {
                    is PreparedUpdate.Failed -> {
                        if (fromCache) {
                            ModuleUpdateLog.info("按之前查到的更新信息下载失败（${prepared.reason}），重新检查后再试一次")
                            null
                        } else {
                            Outcome.Failed(prepared.reason)
                        }
                    }
                    is PreparedUpdate.Ready -> {
                        ModuleUpdateLog.info("开始安装 ${manifest.versionName}，usedPatch=${prepared.usedPatch}")
                        val (isForeground, encodedRoutes) = if (!silentBackground) {
                            foregroundStateProvider()
                        } else {
                            false to null
                        }
                        val relaunchForeground = !silentBackground && isForeground
                        prefs.pendingVersionCode = manifest.versionCode
                        if (relaunchForeground) {
                            prefs.savePendingRelaunch(encodedRoutes)
                        } else {
                            prefs.clearPendingRelaunch()
                        }
                        // pm 可能先于进程结束返回。成功标记留给 MY_PACKAGE_REPLACED / 新进程启动消费。
                        var installed = false
                        try {
                            installed = installerWithRelaunch(prepared.apk, relaunchForeground)
                            if (installed) Outcome.Installed else Outcome.InstallFailed(manifest.versionName)
                        } finally {
                            if (!installed) {
                                prefs.pendingVersionCode = 0L
                                if (relaunchForeground) prefs.clearPendingRelaunch()
                            }
                        }
                    }
                }
            } catch (e: CancellationException) {
                ModuleUpdateLog.info("模块更新已取消，清理临时文件")
                throw e
            } finally {
                workDir.deleteRecursively()
                updating?.let(UpdateData::endUpdating)
            }
        }

        // 回到前台时刚查过、里面有能装的版本：直接下载，不再把各通道重新读一遍。
        infoCache.get(channel)?.let { cached ->
            ModuleUpdateLog.info("沿用 ${cached.ageMs / 1000} 秒前查到的更新信息，不重新检查")
            attempt(cached.loaded, fromCache = true)?.let { return@withContext it }
            infoCache.clear()
        }
        val loaded = ModuleUpdateSources.loadAll(channel, fetcher, api, ModuleUpdateLog::info)
        prefs.lastCheckMs = System.currentTimeMillis()
        attempt(loaded, fromCache = false)!!
    }

    private const val WORK_DIR = "module-update"
    private const val STALE_WORK_DIR_MS = 60 * 60 * 1000L

    /** 建一个这次更新专用的临时目录，顺手清掉一小时前留下的（进程被杀时没来得及删的）。 */
    private fun newWorkDir(root: File): File {
        val now = System.currentTimeMillis()
        root.listFiles()?.forEach { if (now - it.lastModified() > STALE_WORK_DIR_MS) it.deleteRecursively() }
        // 旧版本直接用 module-update 下的文件，不是目录，一并清掉。
        root.listFiles()?.filter { it.isFile }?.forEach { it.delete() }
        return File(root, "run-$now-${System.nanoTime()}").apply { mkdirs() }
    }
}
