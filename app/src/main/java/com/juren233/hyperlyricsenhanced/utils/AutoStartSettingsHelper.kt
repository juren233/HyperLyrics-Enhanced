/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.utils

import android.app.Activity
import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Process
import android.provider.Settings
import androidx.core.net.toUri
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.util.concurrent.TimeUnit

/**
 * 小米 / HyperOS 应用自启动权限（MIUIOP 10008）只读检查与设置页跳转。
 * 仅在模块自身 App 进程内调用，不在目标音乐 App 进程中使用。
 */
internal object AutoStartSettingsHelper {
    private const val MIUI_OP_AUTO_START = 10008
    private const val MIUI_SECURITY_CENTER_PACKAGE = "com.miui.securitycenter"
    private const val MIUI_AUTO_START_ACTIVITY =
        "com.miui.permcenter.autostart.AutoStartManagementActivity"
    private val PACKAGE_NAME_REGEX = Regex("""^[A-Za-z0-9._]+$""")
    private val APP_OPS_MODE_REGEX = Regex("""MIUIOP\(10008\)\s*:\s*([a-zA-Z_]+)""")

    /**
     * 检查本应用的 MIUI 自启动状态：
     * - `true`：已明确允许；
     * - `false`：已明确拒绝/默认未开启；
     * - `null`：无法判定（非 MIUI/HyperOS 或接口不可用）。
     */
    fun isAutoStartEnabled(context: Context, allowRootFallback: Boolean = false): Boolean? {
        checkViaAppOpsManager(context)?.let { return it }
        if (!allowRootFallback) return null
        return checkViaRootAppOps(context.packageName)
    }

    /** 打开系统「应用自启动」设置页；非小米系统或组件不可用时回退到应用详情页。 */
    fun openAutoStartSettings(context: Context): Boolean {
        val miuiIntent = Intent().apply {
            component = ComponentName(MIUI_SECURITY_CENTER_PACKAGE, MIUI_AUTO_START_ACTIVITY)
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(miuiIntent) }.isSuccess) return true
        val fallbackIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = "package:${context.packageName}".toUri()
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(fallbackIntent) }.isSuccess
    }

    private fun checkViaAppOpsManager(context: Context): Boolean? = runCatching {
        runCatching { HiddenApiBypass.addHiddenApiExemptions("Landroid/app/AppOpsManager;") }
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
            ?: return@runCatching null
        val method = AppOpsManager::class.java.getMethod(
            "checkOpNoThrow",
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            String::class.java,
        )
        val mode = method.invoke(appOps, MIUI_OP_AUTO_START, Process.myUid(), context.packageName) as? Int
            ?: return@runCatching null
        interpretAppOpsMode(mode)
    }.getOrNull()

    private fun checkViaRootAppOps(packageName: String): Boolean? {
        if (!PACKAGE_NAME_REGEX.matches(packageName)) return null
        return runCatching {
            val process = ProcessBuilder("su", "-c", "cmd appops get '$packageName' $MIUI_OP_AUTO_START")
                .redirectErrorStream(true)
                .start()
            try {
                if (!process.waitFor(5, TimeUnit.SECONDS)) return null
                parseAppOpsGetOutput(process.inputStream.bufferedReader().readText())
            } finally {
                process.destroy()
            }
        }.getOrNull()
    }

    internal fun interpretAppOpsMode(mode: Int): Boolean? = when (mode) {
        AppOpsManager.MODE_ALLOWED -> true
        AppOpsManager.MODE_IGNORED,
        AppOpsManager.MODE_ERRORED,
        AppOpsManager.MODE_DEFAULT,
        -> false
        else -> null
    }

    internal fun parseAppOpsGetOutput(output: String): Boolean? {
        val mode = APP_OPS_MODE_REGEX.find(output)?.groupValues?.getOrNull(1)?.lowercase()
            ?: return null
        return when (mode) {
            "allow" -> true
            "ignore", "deny", "default", "errored", "foreground" -> false
            else -> null
        }
    }
}
