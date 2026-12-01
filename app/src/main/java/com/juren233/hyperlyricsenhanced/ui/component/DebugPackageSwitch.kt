/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.ui.component

import android.content.Context
import android.content.res.Resources
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.ui.page.SimpleOkDialog
import com.juren233.hyperlyricsenhanced.ui.page.moduleSwitchResultMessage
import com.juren233.hyperlyricsenhanced.ui.page.runModuleSwitch
import com.juren233.hyperlyricsenhanced.update.ModuleBuildVariant
import com.juren233.hyperlyricsenhanced.update.ModuleUpdatePrefs
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateSession
import com.juren233.hyperlyricsenhanced.update.ModuleUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 跑一次模块切换。默认交给 [ModuleUpdateSession]，进度弹窗和进度通知由它显示；测试里换成假的。
 */
val LocalModuleSwitchRunner = staticCompositionLocalOf<suspend (Context, ModuleUpdater.Request) -> ModuleUpdater.Outcome> {
    { context, request -> ModuleUpdateSession.runAndAwait(context, request) }
}

/**
 * 日志里各处「立即切换至 Debug 包」共用：和设置页打开「Debug 调试包」后点「立即切换」一样，
 * 先记下要 Debug 包，再按所选通道切换；比当前旧就弹「无法切换」，其余没装上的情况提示一句。
 */
@Stable
class DebugPackageSwitch internal constructor(
    private val context: Context,
    private val resources: Resources,
    private val scope: CoroutineScope,
    private val run: suspend (Context, ModuleUpdater.Request) -> ModuleUpdater.Outcome,
) {
    internal var showDowngrade by mutableStateOf(false)

    fun start() {
        val prefs = ModuleUpdatePrefs(context)
        prefs.debugPreferred = true
        val request = ModuleUpdater.switchRequest(ModuleBuildVariant.DEBUG, prefs.channel)
        scope.launch {
            // 安装成功时系统会结束本进程，能返回就是没装上。
            val outcome = runModuleSwitch({ run(context, it) }, request)
            if (outcome is ModuleUpdater.Outcome.Downgrade) {
                showDowngrade = true
            } else {
                moduleSwitchResultMessage(resources, outcome)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
            }
        }
    }
}

@Composable
fun rememberDebugPackageSwitch(): DebugPackageSwitch {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val run = LocalModuleSwitchRunner.current
    return remember(context, resources, scope, run) { DebugPackageSwitch(context, resources, scope, run) }
}

/** 切换会降级时的「无法切换」弹窗，和设置页同一个。 */
@Composable
fun DebugPackageSwitchHost(switch: DebugPackageSwitch) {
    SimpleOkDialog(
        show = switch.showDowngrade,
        title = stringResource(R.string.module_update_switch_downgrade_title),
        summary = stringResource(R.string.module_update_switch_downgrade_summary),
        onDismiss = { switch.showDowngrade = false },
    )
}
