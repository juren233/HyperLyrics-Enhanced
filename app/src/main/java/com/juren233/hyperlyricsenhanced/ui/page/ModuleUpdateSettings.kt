/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.ui.page

import android.Manifest
import android.content.res.Resources
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.BatteryOptimization
import com.juren233.hyperlyricsenhanced.common.CustomUpdateInterval
import com.juren233.hyperlyricsenhanced.root.utils.ShellUtils
import com.juren233.hyperlyricsenhanced.ui.component.AppWindowDialog
import com.juren233.hyperlyricsenhanced.ui.component.CustomUpdateIntervalDialog
import com.juren233.hyperlyricsenhanced.ui.component.CustomUpdateIntervalRow
import com.juren233.hyperlyricsenhanced.ui.component.SectionEnter
import com.juren233.hyperlyricsenhanced.ui.component.SectionExit
import com.juren233.hyperlyricsenhanced.ui.component.SimpleDialog
import com.juren233.hyperlyricsenhanced.ui.component.settingsCard
import com.juren233.hyperlyricsenhanced.update.ModuleBuildVariant
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateChannel
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateManualCheck
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateNotifications
import com.juren233.hyperlyricsenhanced.update.ModuleUpdatePrefs
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateProgress
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateProgressText
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateScheduler
import com.juren233.hyperlyricsenhanced.update.ModuleUpdateSession
import com.juren233.hyperlyricsenhanced.update.ModuleUpdater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.SnackbarDuration
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import com.juren233.hyperlyricsenhanced.ui.component.preference.ArrowPreference
import com.juren233.hyperlyricsenhanced.ui.component.preference.SwitchPreference
import com.juren233.hyperlyricsenhanced.ui.component.preference.WindowDropdownPreference
import com.juren233.hyperlyricsenhanced.ui.component.preference.WindowSpinnerPreference

/**
 * 设置页「更新」分类：模块自动更新的通道、频率、Debug 调试包与立即切换。
 * [installedChannel] 是已装的包所属通道；[runUpdate] 为空时交给 [ModuleUpdateSession] 在后台跑，进度弹窗和通知由它显示。
 */
@Composable
internal fun ModuleUpdateSettingsCard(
    installedChannel: ModuleUpdateChannel = ModuleUpdater.installedChannel,
    runUpdate: (suspend (ModuleUpdater.Request) -> ModuleUpdater.Outcome)? = null,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val update = runUpdate ?: { request -> ModuleUpdateSession.runAndAwait(context, request) }
    val prefs = remember { ModuleUpdatePrefs(context) }
    var channel by remember { mutableStateOf(prefs.channel) }
    var intervalHours by remember { mutableIntStateOf(prefs.intervalHours) }
    var customIntervalMode by remember { mutableStateOf(prefs.customIntervalMode) }
    var customIntervalHours by remember { mutableIntStateOf(prefs.customIntervalHours) }
    var debugPreferred by remember { mutableStateOf(prefs.debugPreferred) }
    var showCustomInterval by remember { mutableStateOf(false) }

    var pendingChannel by remember { mutableStateOf<ModuleUpdateChannel?>(null) }
    var showNoRoot by remember { mutableStateOf(false) }
    var showBattery by remember { mutableStateOf(false) }
    var askSwitchTo by remember { mutableStateOf<ModuleBuildVariant?>(null) }
    var showDowngrade by remember { mutableStateOf(false) }

    val wantedVariant = ModuleBuildVariant.wanted(channel, debugPreferred)
    // 已装的包不属于所选通道：不再切 Debug / Release 包，而是切到所选通道的版本。
    val channelDiffers = channel != ModuleUpdateChannel.OFF && channel != installedChannel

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

    fun showSwitchResult(outcome: ModuleUpdater.Outcome) {
        moduleSwitchResultMessage(resources, outcome)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
    }

    suspend fun runSwitch(request: ModuleUpdater.Request): ModuleUpdater.Outcome = runModuleSwitch(update, request)

    fun startSwitch(variant: ModuleBuildVariant) {
        scope.launch {
            showSwitchResult(runSwitch(ModuleUpdater.Request.SwitchVariant(variant)))
        }
    }

    /** 切到所选通道的版本，包类型跟随「Debug 调试包」；所选通道最新的比当前旧就弹窗说明不能切。 */
    fun startChannelSwitch(target: ModuleUpdateChannel) {
        scope.launch {
            val outcome = runSwitch(ModuleUpdater.Request.SwitchChannel(target, ModuleBuildVariant.wanted(target, debugPreferred)))
            if (outcome is ModuleUpdater.Outcome.Downgrade) {
                showDowngrade = true
            } else {
                showSwitchResult(outcome)
            }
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
    } + stringResource(R.string.update_interval_custom)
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
                    selectedIndex = CustomUpdateInterval.selectedIndex(intervalPresets, intervalHours, customIntervalMode),
                    onSelectedIndexChange = { index ->
                        if (CustomUpdateInterval.isCustomIndex(intervalPresets, index)) {
                            customIntervalMode = true
                            prefs.customIntervalMode = true
                            applyInterval(customIntervalHours)
                        } else {
                            customIntervalMode = false
                            prefs.customIntervalMode = false
                            applyInterval(intervalPresets[index])
                        }
                    },
                )
                CustomUpdateIntervalRow(
                    visible = customIntervalMode,
                    hours = customIntervalHours,
                    onClick = { showCustomInterval = true },
                )
                val canary = channel == ModuleUpdateChannel.CANARY
                SwitchPreference(
                    checked = canary || debugPreferred,
                    onCheckedChange = { checked ->
                        debugPreferred = checked
                        prefs.debugPreferred = checked
                        val target = ModuleBuildVariant.wanted(channel, checked)
                        // 通道不同时切通道那一行会跟随这个开关，不另外问切换包。
                        if (!channelDiffers && target != ModuleUpdater.installedVariant) askSwitchTo = target
                    },
                    title = stringResource(R.string.module_update_debug_title),
                    summary = if (canary) stringResource(R.string.module_update_debug_canary_summary) else null,
                    enabled = !canary,
                )
                AnimatedVisibility(
                    visible = !channelDiffers && wantedVariant != ModuleUpdater.installedVariant,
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
                AnimatedVisibility(visible = channelDiffers, enter = SectionEnter, exit = SectionExit) {
                    // 收起过程中保持原来的通道文案。
                    var shownChannel by remember { mutableStateOf(channel) }
                    if (channelDiffers) shownChannel = channel
                    ArrowPreference(
                        title = stringResource(ModuleUpdateProgressText.switchToChannelRes(shownChannel)),
                        onClick = { startChannelSwitch(shownChannel) },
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
    SimpleOkDialog(
        show = showDowngrade,
        title = stringResource(R.string.module_update_switch_downgrade_title),
        summary = stringResource(R.string.module_update_switch_downgrade_summary),
        onDismiss = { showDowngrade = false },
    )
    CustomUpdateIntervalDialog(
        show = showCustomInterval,
        initialHours = customIntervalHours,
        onDismiss = { showCustomInterval = false },
        onConfirm = { hours ->
            customIntervalHours = hours
            prefs.customIntervalHours = hours
            customIntervalMode = true
            prefs.customIntervalMode = true
            applyInterval(hours)
        },
    )
}

/** 立即切换后提示什么；为空表示不另外提示（降级由调用方弹窗说明）。 */
internal fun moduleSwitchResultMessage(resources: Resources, outcome: ModuleUpdater.Outcome): String? = when (outcome) {
    ModuleUpdater.Outcome.NoRoot -> resources.getString(R.string.module_update_no_root_title)
    ModuleUpdater.Outcome.Installed -> resources.getString(R.string.module_update_notification_title)
    ModuleUpdater.Outcome.UpToDate -> resources.getString(R.string.module_update_switch_unavailable)
    is ModuleUpdater.Outcome.Failed -> resources.getString(R.string.module_update_switch_failed, outcome.reason)
    is ModuleUpdater.Outcome.InstallFailed -> resources.getString(R.string.module_update_install_failed)
    // 用户取消、或已有一次在跑（已把它的进度弹窗显示出来）：不另外提示。
    is ModuleUpdater.Outcome.Downgrade, ModuleUpdater.Outcome.Disabled,
    ModuleUpdater.Outcome.Cancelled, ModuleUpdater.Outcome.Busy -> null
}

/** 跑一次切换；出了意外错误也当失败返回，进度弹窗随之关掉。 */
internal suspend fun runModuleSwitch(
    update: suspend (ModuleUpdater.Request) -> ModuleUpdater.Outcome,
    request: ModuleUpdater.Request,
): ModuleUpdater.Outcome = try {
    update(request)
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    ModuleUpdater.Outcome.Failed(e.message ?: e.javaClass.simpleName)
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

/**
 * 模块更新进度弹窗（关于页点版本号、设置页立即切换、定时自动检查共用），放在最外层，换页也不会丢。
 * 更新在后台任务里跑，弹窗只是看进度：「后台更新」、返回键、预测性返回都只是收起它，点进度通知再显示。
 */
@Composable
internal fun ModuleUpdateSessionDialog() {
    val context = LocalContext.current
    val resources = LocalResources.current
    val running by ModuleUpdateSession.running.collectAsState()
    // 收起动画过程中保持最后的标题和进度，不跳成空白。
    var last by remember { mutableStateOf<ModuleUpdateSession.Running?>(null) }
    running?.let { last = it }
    val shown = last
    ModuleUpdateRunDialog(
        show = running?.dialogVisible == true,
        title = shown?.let { ModuleUpdateProgressText.dialogTitle(resources, it.request) }.orEmpty(),
        progress = shown?.progress,
        cancellable = running?.cancellable == true,
        onCancel = { ModuleUpdateSession.cancel(context) },
        onBackground = ModuleUpdateSession::hideDialog,
    )
}

/** 根据弹窗可用宽度和实测按钮文案宽度判断是否改为上下排布（主操作在上、取消在下）。 */
internal fun shouldStackDialogButtons(
    availableWidthPx: Float,
    spacingPx: Float,
    cancelTextWidthPx: Float,
    backgroundTextWidthPx: Float,
    horizontalPaddingPerButtonPx: Float,
): Boolean {
    val halfWidth = (availableWidthPx - spacingPx) / 2f
    if (halfWidth <= 0f) return true
    return cancelTextWidthPx + horizontalPaddingPerButtonPx > halfWidth ||
        backgroundTextWidthPx + horizontalPaddingPerButtonPx > halfWidth
}

/** [progress] 为空时显示「正在检查更新」；进入安装那一步后「取消更新」置灰。 */
@Composable
internal fun ModuleUpdateRunDialog(
    show: Boolean,
    title: String,
    progress: ModuleUpdateProgress?,
    cancellable: Boolean,
    onCancel: () -> Unit,
    onBackground: () -> Unit,
) {
    val resources = LocalResources.current
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val buttonStyle = MiuixTheme.textStyles.button
    val cancelText = stringResource(R.string.module_update_cancel_update)
    val backgroundText = stringResource(R.string.module_update_run_in_background)
    AppWindowDialog(
        show = show,
        title = title,
        summary = ModuleUpdateProgressText.stage(resources, progress),
        onDismissRequest = onBackground,
    ) {
        Column {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), progress = ModuleUpdateProgressText.fraction(progress))
            Spacer(modifier = Modifier.height(16.dp))
            val cancelButton: @Composable (Modifier) -> Unit = { modifier ->
                TextButton(
                    text = cancelText,
                    enabled = cancellable,
                    modifier = modifier,
                    onClick = onCancel,
                )
            }
            val backgroundButton: @Composable (Modifier) -> Unit = { modifier ->
                TextButton(
                    text = backgroundText,
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = modifier,
                    onClick = onBackground,
                )
            }
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val cancelWidth = remember(cancelText, buttonStyle, density) {
                    textMeasurer.measure(cancelText, style = buttonStyle, maxLines = 1).size.width.toFloat()
                }
                val backgroundWidth = remember(backgroundText, buttonStyle, density) {
                    textMeasurer.measure(backgroundText, style = buttonStyle, maxLines = 1).size.width.toFloat()
                }
                val stackVertically = with(density) {
                    shouldStackDialogButtons(
                        availableWidthPx = constraints.maxWidth.toFloat(),
                        spacingPx = 20.dp.toPx(),
                        cancelTextWidthPx = cancelWidth,
                        backgroundTextWidthPx = backgroundWidth,
                        horizontalPaddingPerButtonPx = 32.dp.toPx(),
                    )
                }
                if (stackVertically) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        backgroundButton(Modifier.fillMaxWidth())
                        Spacer(modifier = Modifier.height(12.dp))
                        cancelButton(Modifier.fillMaxWidth())
                    }
                } else {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        cancelButton(Modifier.weight(1f))
                        backgroundButton(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/**
 * 关于页点版本号检查更新的提示：
 * - 开着自动更新时，检查和下载安装过程的进度弹窗由 [ModuleUpdateSessionDialog] 显示；
 * - 没开时检查过程不弹窗，有新版本只靠版本号下面那行「有新版本：x」，不另外提示；
 * - 已是最新、检查失败（含需要 root、安装失败）在应用内底部提示条里说。
 */
@Composable
internal fun ModuleUpdateManualCheckDialogs(check: ModuleUpdateManualCheck, snackbarHostState: SnackbarHostState) {
    val resources = LocalResources.current
    val state by check.state.collectAsState()
    val result = (state as? ModuleUpdateManualCheck.State.Finished)?.result
    LaunchedEffect(result) {
        val message = when (result) {
            null -> return@LaunchedEffect
            is ModuleUpdateManualCheck.Result.Available, ModuleUpdateManualCheck.Result.Cancelled -> null
            ModuleUpdateManualCheck.Result.Installed -> resources.getString(R.string.module_update_notification_title)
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
