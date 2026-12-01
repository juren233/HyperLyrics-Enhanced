/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

import java.io.File
import java.io.IOException
import java.util.concurrent.CancellationException

/** 下载发布文件；实现负责校验长度并在中途失败时删掉半截文件。 */
fun interface ReleaseDownloader {
    /** [onProgress] 参数是已下载字节数。 */
    @Throws(IOException::class)
    fun download(url: String, destination: File, expectedSize: Long, onProgress: (Long) -> Unit)
}

/** 装之前的最后一道检查：包名、构建号、签名都要和已装的模块一致。 */
fun interface ApkVerifier {
    fun verify(apk: File, expectedVersionCode: Long): Boolean
}

/** 下载进度，供前台切换时的进度弹窗显示。 */
data class ModuleUpdateProgress(val stage: Stage, val downloaded: Long, val total: Long) {
    enum class Stage { DOWNLOAD_PATCH, APPLY_PATCH, DOWNLOAD_FULL, VERIFY }
}

sealed interface PreparedUpdate {
    data class Ready(val apk: File, val usedPatch: Boolean, val manifest: UpdateManifest) : PreparedUpdate
    data class Failed(val reason: String) : PreparedUpdate
}

/**
 * 按计划准备一个可以直接安装的 APK：先试补丁，任何一步出错都回退到完整包。
 */
class ModuleUpdateEngine(
    private val downloader: ReleaseDownloader,
    private val verifier: ApkVerifier,
    private val log: (String) -> Unit = {},
) {

    fun prepare(
        plan: ModuleUpdatePlan,
        installedApk: File,
        workDir: File,
        onProgress: (ModuleUpdateProgress) -> Unit = {},
    ): PreparedUpdate {
        workDir.deleteRecursively()
        workDir.mkdirs()
        if (plan is ModuleUpdatePlan.Patch) {
            val patched = runCatching { applyPatch(plan, installedApk, workDir, onProgress) }
                .onFailure {
                    // 取消不是失败：不改下完整包，直接停。
                    if (it is CancellationException) throw it
                    log("补丁更新失败，改下完整包：${it.message}")
                }
                .getOrNull()
            if (patched != null) return PreparedUpdate.Ready(patched, usedPatch = true, manifest = plan.manifest)
        }
        return runCatching { downloadFull(plan, workDir, onProgress) }
            .fold(
                onSuccess = { PreparedUpdate.Ready(it, usedPatch = false, manifest = plan.manifest) },
                onFailure = {
                    if (it is CancellationException) throw it
                    log("完整包下载失败：${it.message}")
                    PreparedUpdate.Failed(it.message ?: it.javaClass.simpleName)
                },
            )
    }

    private fun applyPatch(
        plan: ModuleUpdatePlan.Patch,
        installedApk: File,
        workDir: File,
        onProgress: (ModuleUpdateProgress) -> Unit,
    ): File {
        val patchFile = File(workDir, "update.hlepatch")
        val out = File(workDir, "update-patched.apk")
        try {
            downloader.download(ModuleUpdatePlanner.downloadUrl(plan.manifest, plan.patch.file), patchFile, plan.patch.size) {
                onProgress(ModuleUpdateProgress(ModuleUpdateProgress.Stage.DOWNLOAD_PATCH, it, plan.patch.size))
            }
            check(PatchBase.sha256(patchFile) == plan.patch.sha256) { "补丁校验不通过" }
            check(PatchBase.sha256(installedApk) == plan.patch.baseApkSha256) { "已装模块和补丁底包不一致" }
            onProgress(ModuleUpdateProgress(ModuleUpdateProgress.Stage.APPLY_PATCH, 0, plan.target.size))
            val base = PatchBase.prepare(installedApk, File(workDir, "base"))
            val sha = ModulePatch.apply(base, patchFile, out)
            check(sha == plan.target.sha256 && out.length() == plan.target.size) { "补丁还原结果校验不通过" }
            onProgress(ModuleUpdateProgress(ModuleUpdateProgress.Stage.VERIFY, 0, 0))
            check(verifier.verify(out, plan.manifest.versionCode)) { "还原出的安装包与当前模块不匹配" }
            return out
        } catch (error: Throwable) {
            out.delete()
            throw error
        } finally {
            patchFile.delete()
            File(workDir, "base").deleteRecursively()
        }
    }

    private fun downloadFull(
        plan: ModuleUpdatePlan,
        workDir: File,
        onProgress: (ModuleUpdateProgress) -> Unit,
    ): File {
        val out = File(workDir, "update-full.apk")
        try {
            downloader.download(ModuleUpdatePlanner.downloadUrl(plan.manifest, plan.full.file), out, plan.full.size) {
                onProgress(ModuleUpdateProgress(ModuleUpdateProgress.Stage.DOWNLOAD_FULL, it, plan.full.size))
            }
            check(PatchBase.sha256(out) == plan.full.sha256) { "完整包校验不通过" }
            onProgress(ModuleUpdateProgress(ModuleUpdateProgress.Stage.VERIFY, 0, 0))
            check(verifier.verify(out, plan.manifest.versionCode)) { "下载的安装包与当前模块不匹配" }
            return out
        } catch (error: Throwable) {
            out.delete()
            throw error
        }
    }
}
