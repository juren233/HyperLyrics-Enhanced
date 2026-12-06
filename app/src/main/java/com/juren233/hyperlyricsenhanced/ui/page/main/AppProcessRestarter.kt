/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.main

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import com.juren233.hyperlyricsenhanced.common.InstalledAppsPermission
import com.juren233.hyperlyricsenhanced.common.coroutines.ModuleDispatchers
import com.juren233.hyperlyricsenhanced.root.utils.ShellUtils
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.OfficialProviderPendingRestartStore
import com.juren233.hyperlyricsenhanced.ui.utils.LocaleUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

/**
 * UI 层进程强停注入入口；默认走 [ShellUtils.killAppProcesses]，界面测试可替换为假实现。
 */
internal val LocalAppProcessKiller = staticCompositionLocalOf<suspend (Collection<String>) -> Boolean> {
    ShellUtils::killAppProcesses
}

/**
 * UI 层共用的「重启进程」入口。
 *
 * 1. 先调用 [killProcesses] 强停目标进程（异常按失败处理返回 `false`，取消异常照常向上抛出）；
 * 2. 仅当强停成功且存在待生效插件记录时，按真实权限读取完整已安装音乐 App 列表
 *    （或使用调用方显式传入的 [installedMusicPackages] 快照），同步清除已完成重启的待生效条目。
 */
internal suspend fun restartAppProcesses(
    context: Context,
    packages: Collection<String>,
    installedMusicPackages: (() -> Set<String>?)? = null,
    killProcesses: suspend (Collection<String>) -> Boolean = ShellUtils::killAppProcesses,
): Boolean {
    val success = try {
        killProcesses(packages)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        false
    }
    if (!success) return false
    if (OfficialProviderPendingRestartStore.state.value.entries.isNotEmpty()) {
        val installed = if (installedMusicPackages != null) {
            installedMusicPackages()
        } else {
            readInstalledMusicPackages(context)
        }
        OfficialProviderPendingRestartStore.onProcessesRestarted(
            restartedPackages = packages,
            installedPackages = installed,
        )
    }
    return true
}

private suspend fun readInstalledMusicPackages(context: Context): Set<String>? =
    withContext(ModuleDispatchers.IO) {
        val permission = InstalledAppsPermission.resolve(context)
        if (!InstalledAppsPermission.isGranted(context, permission)) return@withContext null
        val pm = LocaleUtils.systemLanguageContext(context).packageManager
        OneTapRefreshCatalog.installedMusicApps(pm).mapTo(hashSetOf()) { it.packageName }
    }
