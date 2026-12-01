/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.provider

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.juren233.hyperlyricsenhanced.common.coroutines.ModuleThreads
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateCompletion

/**
 * 模块升级安装完成后系统发来 MY_PACKAGE_REPLACED：拉起主程序进程，LSPosed 随之把 Xposed 服务
 * 交给 [com.juren233.hyperlyricsenhanced.root.RootApplication]，由它触发内置插件转存。
 * 这里只把进程多留一会儿，等转存完成或超时。
 */
class BundledProviderReplacedReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        runCatching { ModuleUpdateCompletion.onPackageReplaced(context) }.onFailure { error ->
            OfficialProviderAcquisitionLog.warn("模块更新收尾失败: ${OfficialProviderAcquisitionLog.describe(error)}", error)
        }
        OfficialProviderAcquisitionLog.info("模块已升级，等待 Xposed 服务以转存内置插件")
        val pending = goAsync()
        ModuleThreads.newThread("hle-bundled-provider-wait") {
            try {
                val synced = BundledProviderInstall.awaitSynced(WAIT_TIMEOUT_MS)
                OfficialProviderAcquisitionLog.info("模块升级后内置插件转存等待结束: synced=$synced")
            } finally {
                pending.finish()
            }
        }.start()
    }

    private companion object {
        /** goAsync 的广播要在 10 秒内结束，留出余量。 */
        const val WAIT_TIMEOUT_MS = 8_000L
    }
}
