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

    fun installCommand(apk: File, relaunchForeground: Boolean = false): String {
        val base = "pm install -r -S ${apk.length()}"
        if (!relaunchForeground) return base
        // 安装成功后系统会结束本进程并关闭管道；忽略 SIGPIPE 确保输出读完后再执行 am start 拉回前台。
        return "trap '' PIPE; out=\$($base 2>&1); rc=\$?; printf '%s\\n' \"\$out\"; " +
            "if [ \$rc -eq 0 ] && printf '%s' \"\$out\" | grep -q 'Success'; then " +
            "am start --user current -n $RELAUNCH_COMPONENT --ez $EXTRA_MODULE_UPDATE_RELAUNCH true >/dev/null 2>&1 || true; " +
            "fi; exit \$rc"
    }

    fun install(apk: File, relaunchForeground: Boolean = false): Boolean {
        val result = runner.run(installCommand(apk, relaunchForeground), apk)
        return result.exitCode == 0 && result.output.contains("Success")
    }

    companion object {
        const val EXTRA_MODULE_UPDATE_RELAUNCH = "com.juren233.hyperlyricsenhanced.extra.MODULE_UPDATE_RELAUNCH"
        const val RELAUNCH_COMPONENT = "com.juren233.hyperlyricsenhanced/.ui.MainActivity"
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
