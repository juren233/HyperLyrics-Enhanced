/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

import java.io.File
import java.io.FileInputStream

/** 以 root 执行一条命令，把 [stdin] 文件内容喂给它，返回退出码和输出。 */
fun interface RootCommandRunner {
    data class Result(val exitCode: Int, val output: String)

    fun run(command: String, stdin: File?): Result
}

/**
 * 用 root 静默安装：`pm install -r -S <大小>` 从标准输入读安装包，
 * 不依赖 pm 能否读到 App 私有目录里的文件路径。
 *
 * 安装成功的那一刻系统会结束本进程，所以这里常常等不到返回；
 * 结果以新版本启动后 MY_PACKAGE_REPLACED 里的收尾为准。
 */
class RootPackageInstaller(private val runner: RootCommandRunner = SuCommandRunner) {

    fun installCommand(apk: File): String = "pm install -r -S ${apk.length()}"

    fun install(apk: File): Boolean {
        val result = runner.run(installCommand(apk), apk)
        return result.exitCode == 0 && result.output.contains("Success")
    }
}

/** 真实实现：su -c 执行，标准输入接文件。 */
object SuCommandRunner : RootCommandRunner {
    override fun run(command: String, stdin: File?): RootCommandRunner.Result {
        val process = ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
        return try {
            process.outputStream.use { out ->
                stdin?.let { file -> FileInputStream(file).use { it.copyTo(out) } }
            }
            val output = process.inputStream.bufferedReader().use { it.readText() }
            RootCommandRunner.Result(process.waitFor(), output)
        } catch (error: Exception) {
            RootCommandRunner.Result(-1, error.message.orEmpty())
        } finally {
            process.destroy()
        }
    }
}
