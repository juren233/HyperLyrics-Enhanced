/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.ui.page

import android.Manifest
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.BatteryOptimization
import com.juren233.hyperlyricsenhanced.common.CustomUpdateInterval
import com.juren233.hyperlyricsenhanced.root.utils.ShellUtils
import com.juren233.hyperlyricsenhanced.ui.component.AppWindowDialog
import com.juren233.hyperlyricsenhanced.ui.component.CustomUpdateIntervalDialog
import com.juren233.hyperlyricsenhanced.ui.component.SectionEnter
import com.juren233.hyperlyricsenhanced.ui.component.SectionExit
import com.juren233.hyperlyricsenhanced.ui.component.SimpleDialog
import com.juren233.hyperlyricsenhanced.ui.component.customUpdateIntervalItem
import com.juren233.hyperlyricsenhanced.ui.component.settingsCard
import com.juren233.hyperlyricsenhanced.update.ModuleBuildVariant
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateChannel
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateManualCheck
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateNotifications
import com.juren233.hyperlyricsenhanced.update.ModuleUpdatePrefs
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateProgress
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateScheduler
import com.juren233.hyperlyricsenhanced.update.ModuleUpdater
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.SnackbarDuration
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.preference.WindowDropdownPreference
import top.yukonga.miuix.kmp.preference.WindowSpinnerPreference

/** 设置页「更新」分类：模块自动更新的通道、频率、Debug 调试包与立即切换。 */
@Composable
internal fun ModuleUpdateSettingsCard() {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val prefs = remember { ModuleUpdatePrefs(context) }
    var channel by remember { mutableStateOf(prefs.channel) }
    var intervalHours by remember { mutableIntStateOf(prefs.intervalHours) }
    var debugPreferred by remember { mutableStateOf(prefs.debugPreferred) }
    var showCustomInterval by remember { mutableStateOf(false) }

    var pendingChannel by remember { mutableStateOf<ModuleUpdateChannel?>(null) }
    var showNoRoot by remember { mutableStateOf(false) }
    var showBattery by remember { mutableStateOf(false) }
    var askSwitchTo by remember { mutableStateOf<ModuleBuildVariant?>(null) }
    var switching by remember { mutableStateOf<ModuleBuildVariant?>(null) }
    var progress by remember { mutableStateOf<ModuleUpdateProgress?>(null) }

    val wantedVariant = ModuleBuildVariant.wanted(channel, debugPreferred)

    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        ModuleUpdateNotifications.onNotificationPermissionResult(context, prefs, granted)
    }

    fun applyChannel(target: ModuleUpdateChannel) {
        val previous = channel
        val wasOff = previous == ModuleUpdateChannel.OFF
        channel = target
        prefs.channel = target
        ModuleUpdateScheduler.refresh(context)
        // 首次开启时发「自动更新已开启」；没有通知权限就先申请，结果回来再决定发不发。
        if (ModuleUpdateNotifications.onChannelChanged(context, prefs, previous, target) ==
            ModuleUpdateNotifications.EnabledNotice.REQUEST_PERMISSION
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (wasOff && target != ModuleUpdateChannel.OFF && !BatteryOptimization.isSatisfied(context)) {
            showBattery = true
        }
    }

    fun requestChannel(target: ModuleUpdateChannel) {
        if (target == channel) return
        if (target == ModuleUpdateChannel.OFF) {
            applyChannel(target)
            return
        }
        scope.launch {
            if (!ShellUtils.hasRootAccess()) {
                // 没有 root 装不了更新：选项退回「不开启」。
                if (channel != ModuleUpdateChannel.OFF) applyChannel(ModuleUpdateChannel.OFF)
                showNoRoot = true
                return@launch
            }
            when (target) {
                ModuleUpdateChannel.BETA, ModuleUpdateChannel.CANARY -> pendingChannel = target
                else -> applyChannel(target)
            }
        }
    }

    fun startSwitch(variant: ModuleBuildVariant) {
        switching = variant
        progress = null
        scope.launch {
            val outcome = ModuleUpdater.run(context, ModuleUpdater.Request.SwitchVariant(variant)) { progress = it }
            // 安装成功时系统会结束本进程，能走到这里就是没装上。
            switching = null
            val message = when (outcome) {
                ModuleUpdater.Outcome.NoRoot -> resources.getString(R.string.module_update_no_root_title)
                ModuleUpdater.Outcome.UpToDate -> resources.getString(R.string.module_update_switch_unavailable)
                is ModuleUpdater.Outcome.Failed -> resources.getString(R.string.module_update_switch_failed, outcome.reason)
                is ModuleUpdater.Outcome.InstallFailed -> resources.getString(R.string.module_update_install_failed)
                ModuleUpdater.Outcome.Disabled -> null
            }
            message?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
        }
    }

    val channelItems = listOf(
        DropdownItem(text = stringResource(R.string.module_update_channel_off)),
        DropdownItem(text = stringResource(R.string.module_update_channel_stable)),
        DropdownItem(
            text = stringResource(R.string.module_update_channel_beta),
            summary = stringResource(R.string.module_update_channel_beta_summary),
        ),
        DropdownItem(
            text = stringResource(R.string.module_update_channel_canary),
            summary = stringResource(R.string.module_update_channel_canary_summary),
        ),
    )
    val intervalPresets = ModuleUpdatePrefs.INTERVAL_CHOICES
    val intervalLabels = intervalPresets.map {
        stringResource(R.string.module_update_interval_hours, it)
    } + customUpdateIntervalItem(intervalPresets, intervalHours)
    val applyInterval: (Int) -> Unit = { hours ->
        intervalHours = hours
        prefs.intervalHours = hours
        ModuleUpdateScheduler.refresh(context)
    }

    Card(modifier = Modifier.settingsCard()) {
        WindowSpinnerPreference(
            items = channelItems,
            selectedIndex = channel.prefValue,
            title = stringResource(R.string.module_update_title),
            onSelectedIndexChange = { index -> requestChannel(ModuleUpdateChannel.fromPref(index)) },
        )
        // 子项显示/隐藏都走全 App 统一的展开收起过渡（SectionEnter/SectionExit）。
        AnimatedVisibility(
            visible = channel != ModuleUpdateChannel.OFF,
            enter = SectionEnter,
            exit = SectionExit,
        ) {
            Column {
                WindowDropdownPreference(
                    title = stringResource(R.string.module_update_interval_title),
                    items = intervalLabels,
                    selectedIndex = CustomUpdateInterval.selectedIndex(intervalPresets, intervalHours),
                    onSelectedIndexChange = { index ->
                        if (CustomUpdateInterval.isCustomIndex(intervalPresets, index)) {
                            showCustomInterval = true
                        } else {
                            applyInterval(intervalPresets[index])
                        }
                    },
                )
                val canary = channel == ModuleUpdateChannel.CANARY
                SwitchPreference(
                    checked = canary || debugPreferred,
                    onCheckedChange = { checked ->
                        debugPreferred = checked
                        prefs.debugPreferred = checked
                        val target = ModuleBuildVariant.wanted(channel, checked)
                        if (target != ModuleUpdater.installedVariant) askSwitchTo = target
                    },
                    title = stringResource(R.string.module_update_debug_title),
                    summary = if (canary) stringResource(R.string.module_update_debug_canary_summary) else null,
                    enabled = !canary,
                )
                AnimatedVisibility(
                    visible = wantedVariant != ModuleUpdater.installedVariant,
                    enter = SectionEnter,
                    exit = SectionExit,
                ) {
                    // 收起过程中保持原来的文案，不在动画里跳成另一种包。
                    var shownVariant by remember { mutableStateOf(wantedVariant) }
                    if (wantedVariant != ModuleUpdater.installedVariant) shownVariant = wantedVariant
                    ArrowPreference(
                        title = stringResource(
                            if (shownVariant == ModuleBuildVariant.DEBUG) {
                                R.string.module_update_switch_to_debug
                            } else {
                                R.string.module_update_switch_to_release
                            },
                        ),
                        onClick = { startSwitch(shownVariant) },
                    )
                }
            }
        }
    }

    ChannelWarningDialog(
        channel = pendingChannel,
        onDismiss = { pendingChannel = null },
        onConfirm = { target -> applyChannel(target) },
    )
    SimpleOkDialog(
        show = showNoRoot,
        title = stringResource(R.string.module_update_no_root_title),
        summary = stringResource(R.string.module_update_no_root_summary),
        onDismiss = { showNoRoot = false },
    )
    SimpleDialog(
        show = showBattery,
        title = stringResource(R.string.module_update_battery_title),
        summary = stringResource(R.string.module_update_battery_summary),
        confirmText = stringResource(R.string.module_update_battery_confirm),
        onDismiss = { showBattery = false },
        onConfirm = { BatteryOptimization.request(context) },
    )
    askSwitchTo?.let { target ->
        SimpleDialog(
            show = true,
            title = stringResource(
                if (target == ModuleBuildVariant.DEBUG) R.string.module_update_ask_switch_debug else R.string.module_update_ask_switch_release,
            ),
            summary = stringResource(R.string.module_update_ask_switch_summary),
            confirmText = stringResource(R.string.module_update_switch_now),
            cancelText = stringResource(R.string.module_update_switch_later),
            onDismiss = { askSwitchTo = null },
            onConfirm = { startSwitch(target) },
        )
    }
    SwitchProgressDialog(variant = switching, progress = progress)
    CustomUpdateIntervalDialog(
        show = showCustomInterval,
        initialHours = intervalHours,
        onDismiss = { showCustomInterval = false },
        onConfirm = applyInterval,
    )
}

/** Beta 直接确认；Canary 要等 3 秒才能确认。 */
@Composable
internal fun ChannelWarningDialog(
    channel: ModuleUpdateChannel?,
    onDismiss: () -> Unit,
    onConfirm: (ModuleUpdateChannel) -> Unit,
) {
    val canary = channel == ModuleUpdateChannel.CANARY
    var secondsLeft by remember(channel) { mutableIntStateOf(if (canary) CANARY_WAIT_SECONDS else 0) }
    LaunchedEffect(channel) {
        while (secondsLeft > 0) {
            delay(1_000)
            secondsLeft--
        }
    }
    AppWindowDialog(
        show = channel != null,
        title = stringResource(if (canary) R.string.module_update_confirm_canary_title else R.string.module_update_confirm_beta_title),
        summary = stringResource(if (canary) R.string.module_update_canary_warning else R.string.module_update_beta_warning),
        onDismissRequest = onDismiss,
    ) {
        val confirm = stringResource(if (canary) R.string.module_update_canary_confirm else R.string.module_update_beta_confirm)
        val onConfirmClick = {
            channel?.let(onConfirm)
            onDismiss()
        }
        if (canary) {
            // 「我清楚我在做什么」加倒计时放不进半宽按钮，上下排开各占整行。
            Column(modifier = Modifier.fillMaxWidth()) {
                TextButton(
                    text = if (secondsLeft > 0) "$confirm ($secondsLeft)" else confirm,
                    enabled = secondsLeft == 0,
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = onConfirmClick,
                )
                Spacer(modifier = Modifier.height(12.dp))
                TextButton(text = stringResource(R.string.cancel), onClick = onDismiss, modifier = Modifier.fillMaxWidth())
            }
        } else {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(text = stringResource(R.string.cancel), onClick = onDismiss, modifier = Modifier.weight(1f))
                Spacer(modifier = Modifier.width(20.dp))
                TextButton(
                    text = confirm,
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier.weight(1f),
                    onClick = onConfirmClick,
                )
            }
        }
    }
}

@Composable
internal fun SimpleOkDialog(show: Boolean, title: String, summary: String, onDismiss: () -> Unit) {
    AppWindowDialog(show = show, title = title, summary = summary, onDismissRequest = onDismiss) {
        TextButton(
            text = stringResource(R.string.confirm),
            colors = ButtonDefaults.textButtonColorsPrimary(),
            modifier = Modifier.fillMaxWidth(),
            onClick = onDismiss,
        )
    }
}

/** 前台切换包时的进度；下载完交给 root 安装后，本进程会被系统结束并换成新版本。 */
@Composable
internal fun SwitchProgressDialog(variant: ModuleBuildVariant?, progress: ModuleUpdateProgress?) {
    ModuleUpdateProgressDialog(
        show = variant != null,
        title = stringResource(
            if (variant == ModuleBuildVariant.RELEASE) R.string.module_update_switch_to_release else R.string.module_update_switch_to_debug,
        ),
        progress = progress,
    )
}

/** 模块更新进度弹窗：切换包和关于页手动检查共用；[progress] 为空时显示「正在检查更新」。 */
@Composable
internal fun ModuleUpdateProgressDialog(show: Boolean, title: String, progress: ModuleUpdateProgress?) {
    val stage = when (progress?.stage) {
        null -> stringResource(R.string.module_update_progress_checking)
        ModuleUpdateProgress.Stage.DOWNLOAD_PATCH, ModuleUpdateProgress.Stage.DOWNLOAD_FULL ->
            stringResource(
                R.string.module_update_progress_downloading,
                progress.downloaded / 1_048_576f,
                progress.total / 1_048_576f,
            )
        ModuleUpdateProgress.Stage.APPLY_PATCH -> stringResource(R.string.module_update_progress_patching)
        ModuleUpdateProgress.Stage.VERIFY -> stringResource(R.string.module_update_progress_installing)
    }
    AppWindowDialog(show = show, title = title, summary = stage) {
        Column {
            val fraction = progress
                ?.takeIf { it.total > 0 && it.stage != ModuleUpdateProgress.Stage.VERIFY }
                ?.let { (it.downloaded.toFloat() / it.total).coerceIn(0f, 1f) }
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), progress = fraction)
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

/**
 * 关于页点版本号检查更新的提示：
 * - 开着自动更新时，检查和下载安装过程显示进度弹窗；
 * - 没开时检查过程不弹窗，有新版本只靠版本号下面那行「有新版本：x」，不另外提示；
 * - 已是最新、检查失败（含需要 root、安装失败）在应用内底部提示条里说。
 */
@Composable
internal fun ModuleUpdateManualCheckDialogs(check: ModuleUpdateManualCheck, snackbarHostState: SnackbarHostState) {
    val resources = LocalResources.current
    val state by check.state.collectAsState()
    val running = state as? ModuleUpdateManualCheck.State.Running
    ModuleUpdateProgressDialog(
        show = running?.installing == true,
        title = stringResource(R.string.module_update_check_title),
        progress = running?.progress,
    )
    val result = (state as? ModuleUpdateManualCheck.State.Finished)?.result
    LaunchedEffect(result) {
        val message = when (result) {
            null -> return@LaunchedEffect
            is ModuleUpdateManualCheck.Result.Available -> null
            ModuleUpdateManualCheck.Result.UpToDate -> resources.getString(R.string.module_update_up_to_date)
            ModuleUpdateManualCheck.Result.NoRoot -> resources.getString(R.string.module_update_no_root_title)
            is ModuleUpdateManualCheck.Result.Failed -> resources.getString(R.string.module_update_check_failed, result.reason)
            is ModuleUpdateManualCheck.Result.InstallFailed -> resources.getString(R.string.module_update_install_failed)
        }
        check.dismiss()
        if (message != null) snackbarHostState.showSnackbar(message = message, duration = SnackbarDuration.Custom(3000L))
    }
}

private const val CANARY_WAIT_SECONDS = 3
