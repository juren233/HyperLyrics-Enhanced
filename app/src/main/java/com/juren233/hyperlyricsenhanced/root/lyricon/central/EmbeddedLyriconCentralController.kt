/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.lyricon.central

import android.app.Application
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.root.diagnostics.SystemUiLyricDiagnostics
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger
import io.github.proify.lyricon.central.BridgeCentral
import io.github.proify.lyricon.central.CentralRuntime
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns the optional in-process Lyricon central running inside SystemUI.
 *
 * A separately installed Lyricon central gets the first chance to answer the normal Subscriber
 * registration. If no standalone package is installed, the embedded bridge starts immediately.
 * When a standalone package exists but does not answer, [onSubscriberConnectTimeout] activates the
 * embedded bridge and broadcasts Central boot completion so existing Providers and Subscribers
 * register again without being restarted.
 */
internal object EmbeddedLyriconCentralController {

    private const val TAG = "EmbeddedLyriconCentral"
    private const val STANDALONE_PROBE_TIMEOUT_MS = 3_500L
    private val started = AtomicBoolean(false)
    private var prepared = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private var standaloneProbeTimeout: Runnable? = null
    private var cleanupFailure: Throwable? = null

    internal fun releaseForReload() {
        standaloneProbeTimeout?.let(mainHandler::removeCallbacks)
        standaloneProbeTimeout = null
        prepared = false
        started.set(false)
        SystemUiLyricDiagnostics.updateCentralState(prepared = false, active = false, mode = "reloading")
        SystemUiLyricDiagnostics.record("central", "central_reload_release")
        BridgeCentral.releaseForReload()
    }

    fun prepare(app: Application, enabled: Boolean = true) {
        cleanupFailure?.let { throw it }
        if (!enabled) {
            standaloneProbeTimeout?.let(mainHandler::removeCallbacks)
            standaloneProbeTimeout = null
            if (!prepared) {
                // No lyric display after a hot reload: providers handed over will not be served.
                BridgeCentral.discardPendingRegistrations()
                return
            }
            prepared = false
            started.set(false)
            SystemUiLyricDiagnostics.updateCentralState(prepared = false, active = false, mode = "disabled")
            SystemUiLyricDiagnostics.record("central", "central_disabled", reason = "no_lyric_display")
            try {
                BridgeCentral.deactivate()
            } catch (error: Throwable) {
                cleanupFailure = error
                throw error
            }
            diagnostic("stage=central_disabled, reason=no_lyric_display")
            return
        }
        if (prepared) return
        prepared = true
        val installed = installedStandalonePackages(app.packageManager)
        SystemUiLyricDiagnostics.updateCentralState(
            prepared = true,
            mode = if (EmbeddedLyriconCentralPolicy.shouldStartImmediately(installed)) "embedded_immediate" else "standalone_wait",
        )
        SystemUiLyricDiagnostics.record(
            stage = "central",
            event = "central_prepare",
            reason = if (installed.isEmpty()) "standalone_absent" else "standalone_present",
            extra = { mapOf("standaloneCount" to installed.size.toString()) },
        )
        diagnostic(
            "stage=prepare_started, installedStandalone=${installed.sorted()}, " +
                "started=${started.get()}",
        )
        BridgeCentral.initialize(app, startActive = false)
        diagnostic("stage=bridge_initialized, startActive=false")
        if (EmbeddedLyriconCentralPolicy.shouldStartImmediately(installed)) {
            ensureStarted(app, reason = "standalone_package_absent")
        } else {
            HookLogger.i(
                TAG,
                "检测到独立 Lyricon Central，优先等待其连接: packages=${installed.sorted()}",
            )
            scheduleStandaloneProbeTimeout(app)
        }
    }

    fun onCentralConnected() {
        if (!prepared) return
        diagnostic("stage=subscriber_connected, started=${started.get()}")
        SystemUiLyricDiagnostics.record("central", "central_standalone_connected", extra = { mapOf("embeddedStarted" to started.get().toString()) })
        standaloneProbeTimeout?.let(mainHandler::removeCallbacks)
        standaloneProbeTimeout = null
        BridgeCentral.discardPendingRegistrations()
    }

    fun onSubscriberConnectTimeout(app: Application) {
        if (!prepared) return
        diagnostic("stage=subscriber_connect_timeout, started=${started.get()}")
        SystemUiLyricDiagnostics.record("central", "central_connect_timeout")
        ensureStarted(app, reason = "standalone_connection_timeout")
    }

    fun onOfficialProviderPreferencesChanged(playerPackageNames: Set<String>) {
        if (!started.get() || playerPackageNames.isEmpty()) return
        CentralRuntime.activePlayers.onOfficialProviderPreferencesChanged(playerPackageNames)
    }

    private fun ensureStarted(app: Application, reason: String) {
        if (!prepared) return
        diagnostic("stage=start_requested, reason=$reason, started=${started.get()}")
        if (!started.compareAndSet(false, true)) {
            diagnostic("stage=start_skipped, reason=already_started, trigger=$reason")
            return
        }

        runCatching {
            standaloneProbeTimeout?.let(mainHandler::removeCallbacks)
            standaloneProbeTimeout = null
            diagnostic("stage=bridge_activating, reason=$reason")
            BridgeCentral.activate()
            BridgeCentral.sendBootCompleted()
        }.onSuccess {
            SystemUiLyricDiagnostics.updateCentralState(active = true, mode = "embedded_active")
            SystemUiLyricDiagnostics.record("central", "central_activated", reason = reason)
            HookLogger.i(TAG, "内嵌 Lyricon Central 已启动: reason=$reason")
        }.onFailure { error ->
            started.set(false)
            SystemUiLyricDiagnostics.updateCentralState(active = false, mode = "start_failed")
            SystemUiLyricDiagnostics.record("central", "central_start_failed", reason = "${reason}:${error.javaClass.simpleName}")
            HookLogger.e(TAG, "内嵌 Lyricon Central 启动失败: reason=$reason", error)
        }
    }

    private fun scheduleStandaloneProbeTimeout(app: Application) {
        standaloneProbeTimeout?.let(mainHandler::removeCallbacks)
        standaloneProbeTimeout = Runnable {
            standaloneProbeTimeout = null
            diagnostic("stage=standalone_probe_timeout_fired")
            ensureStarted(app, reason = "standalone_probe_timeout")
        }.also { mainHandler.postDelayed(it, STANDALONE_PROBE_TIMEOUT_MS) }
        diagnostic("stage=standalone_probe_timeout_scheduled, delayMs=$STANDALONE_PROBE_TIMEOUT_MS")
    }

    private fun diagnostic(message: String) {
        if (BuildConfig.DEBUG) HookLogger.i(TAG, "[debug] $message")
    }

    private fun installedStandalonePackages(packageManager: PackageManager): Set<String> =
        EmbeddedLyriconCentralPolicy.knownStandalonePackages.filterTo(LinkedHashSet()) { packageName ->
            runCatching {
                packageManager.getApplicationInfo(
                    packageName,
                    PackageManager.ApplicationInfoFlags.of(
                        PackageManager.MATCH_DISABLED_COMPONENTS.toLong(),
                    ),
                )
            }.isSuccess
        }
}
