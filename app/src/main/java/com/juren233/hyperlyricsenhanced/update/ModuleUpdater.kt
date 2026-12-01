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
        data class Failed(val reason: String) : Outcome

        /** 安装命令返回了失败；成功时本进程通常已被系统结束，走不到这里。 */
        data class InstallFailed(val versionName: String) : Outcome
    }

    sealed interface Request {
        /** 按通道和「Debug 调试包」开关自动更新，只装更高的构建号。 */
        data object Auto : Request

        /** 立即切换到另一种包，允许同构建号，直接下完整包。 */
        data class SwitchVariant(val variant: ModuleBuildVariant) : Request
    }

    val installedVariant: ModuleBuildVariant
        get() = if (BuildConfig.DEBUG) ModuleBuildVariant.DEBUG else ModuleBuildVariant.RELEASE

    suspend fun run(
        context: Context,
        request: Request,
        onProgress: (ModuleUpdateProgress) -> Unit = {},
    ): Outcome = withContext(ModuleDispatchers.IO) {
        val appContext = context.applicationContext ?: context
        val prefs = ModuleUpdatePrefs(appContext)
        val channel = prefs.channel
        if (channel == ModuleUpdateChannel.OFF) return@withContext Outcome.Disabled
        if (!ShellUtils.hasRootAccess()) return@withContext Outcome.NoRoot

        val http = ModuleUpdateHttp()
        val manifests = ModuleUpdateSources.load(channel, http, ModuleUpdateLog::info)
        prefs.lastCheckMs = System.currentTimeMillis()
        val installedCode = BuildConfig.VERSION_CODE.toLong()
        val (variant, manifest) = when (request) {
            Request.Auto -> prefs.wantedVariant.let { it to ModuleUpdatePlanner.pickNewest(manifests, channel, it, installedCode) }
            is Request.SwitchVariant -> request.variant to
                ModuleUpdatePlanner.pickForVariantSwitch(manifests, channel, request.variant, installedCode)
        }
        if (manifest == null) {
            if (manifests.isEmpty()) return@withContext Outcome.Failed("没有取到更新信息")
            return@withContext Outcome.UpToDate
        }
        val installedApk = File(appContext.applicationInfo.sourceDir)
        val installedSha = if (request is Request.Auto && variant == installedVariant) {
            runCatching { PatchBase.sha256(installedApk) }.getOrNull()
        } else {
            null
        }
        val plan = ModuleUpdatePlanner.plan(manifest, variant, installedSha)
            ?: return@withContext Outcome.Failed("更新信息不完整")
        ModuleUpdateLog.info(
            "准备更新: $installedCode -> ${manifest.versionCode} (${manifest.versionName}) " +
                "variant=${variant.key} plan=${plan::class.simpleName}",
        )
        val workDir = File(appContext.cacheDir, "module-update")
        val prepared = ModuleUpdateEngine(ModuleUpdateHttp(), AndroidApkVerifier(appContext), ModuleUpdateLog::info)
            .prepare(plan, installedApk, workDir, onProgress)
        when (prepared) {
            is PreparedUpdate.Failed -> {
                workDir.deleteRecursively()
                Outcome.Failed(prepared.reason)
            }
            is PreparedUpdate.Ready -> {
                ModuleUpdateLog.info("开始安装 ${manifest.versionName}，usedPatch=${prepared.usedPatch}")
                prefs.pendingVersionCode = manifest.versionCode
                val installed = RootPackageInstaller().install(prepared.apk)
                // 走到这里说明本进程没被替换：安装失败。
                prefs.pendingVersionCode = 0L
                workDir.deleteRecursively()
                if (installed) Outcome.Failed("安装后模块未重启") else Outcome.InstallFailed(manifest.versionName)
            }
        }
    }
}
