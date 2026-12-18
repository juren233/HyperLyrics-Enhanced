/*
 * Copyright 2026 Proify, Tomakino, juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package io.github.proify.lyricon.central

import com.juren233.hyperlyricsenhanced.root.diagnostics.SystemUiLyricDiagnostics
import com.juren233.hyperlyricsenhanced.root.reload.ModuleGeneration
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.juren233.hyperlyricsenhanced.root.utils.LyricRuntimeDiagnostics
import com.juren233.hyperlyricsenhanced.root.utils.RuntimeResourceCleanup
import com.juren233.hyperlyricsenhanced.root.utils.RuntimeResourceCleanupException
import io.github.proify.lyricon.central.provider.ProviderHandover
import io.github.proify.lyricon.central.provider.player.SystemActiveAudioPlaybackMonitor
import io.github.proify.lyricon.central.util.ScreenStateMonitor
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 中央桥接管理对象。
 *
 * 负责初始化全局 Context，并管理核心广播通信：
 * - 注册 [CentralReceiver] 接收提供者注册请求；
 * - 向系统或其他组件发送启动完成广播。
 */
@SuppressLint("StaticFieldLeak")
object BridgeCentral {

    /** 全局应用 Context，用于广播和注册接收器 */
    private lateinit var context: Context

    /** 用于接收中央控制广播的接收器实例 */
    private val receiver = CentralReceiver
    private var receiverRegistered = false

    private val active = AtomicBoolean(false)
    @Volatile private var retired = false
    private var cleanupFailure: RuntimeResourceCleanupException? = null

    /** End this generation before the replacement advertises its new Binder services. */
    fun releaseForReload() {
        retired = true
        active.set(false)
        discardPendingRegistrations()
        val wasRegistered = receiverRegistered
        receiverRegistered = false
        val cleanup = RuntimeResourceCleanup()
        cleanup.attempt("previous Central cleanup") { cleanupFailure?.let { throw it } }
        cleanup.attempt("retired Central receiver") {
            if (wasRegistered) context.unregisterReceiver(receiver)
        }
        cleanup.attempt("retired Central subscribers") { CentralRuntime.subscribers.closeAll() }
        cleanup.attempt("retired Central providers") { CentralRuntime.providers.closeAll() }
        cleanup.attempt("retired Central screen monitor") { ScreenStateMonitor.release() }
        cleanupFailure = cleanup.failureOrNull()
        SystemUiLyricDiagnostics.updateCentralState(active = false)
        SystemUiLyricDiagnostics.record("central", "bridge_central_reload_release", extra = { mapOf("wasRegistered" to wasRegistered.toString()) })
        cleanupFailure?.let { throw it }
    }

    /** Reversible shutdown when HLE no longer has a lyric display consuming Central. */
    fun deactivate() {
        val (wasActive, wasRegistered) = synchronized(this) {
            val previous = active.getAndSet(false)
            discardPendingRegistrations()
            val registered = receiverRegistered
            receiverRegistered = false
            previous to registered
        }
        val cleanup = RuntimeResourceCleanup()
        cleanup.attempt("previous Central cleanup") { cleanupFailure?.let { throw it } }
        cleanup.attempt("Central registration receiver") {
            if (wasRegistered) context.unregisterReceiver(receiver)
        }
        cleanup.attempt("Central subscribers") { CentralRuntime.subscribers.closeAll(retire = false) }
        cleanup.attempt("Central providers") { CentralRuntime.providers.closeAll(retire = false) }
        cleanup.attempt("Central screen monitor") { ScreenStateMonitor.release() }
        cleanupFailure = cleanup.failureOrNull()
        SystemUiLyricDiagnostics.updateCentralState(active = false)
        SystemUiLyricDiagnostics.record("central", "bridge_central_deactivated", extra = { mapOf("wasActive" to wasActive.toString()) })
        cleanupFailure?.let { throw it }
        if (wasActive && ::context.isInitialized) {
            // One handoff notification lets clients register with an existing standalone Central.
            // Our registration receiver is already detached, so this cannot reclaim their binding.
            runCatching { context.sendBroadcast(Intent(Constants.ACTION_CENTRAL_BOOT_COMPLETED)) }
        }
    }
    private val pendingRegistrations = LinkedHashMap<String, Intent>()

    /**
     * 初始化中央桥接。
     *
     * 仅在第一次调用时生效，后续调用将被忽略。
     *
     * @param appContext 应用级 Context
     */
    fun initialize(appContext: Context, startActive: Boolean = true) {
        synchronized(this) {
            check(!retired) { "Central has been retired" }
            cleanupFailure?.let { throw it }
            if (!::context.isInitialized) {
                context = appContext.applicationContext
            }
            if (!receiverRegistered) {
                ScreenStateMonitor.initialize(appContext)
                CentralRuntime.activePlayers.setActiveAudioPlaybackMonitor(
                    SystemActiveAudioPlaybackMonitor(context),
                )
                // Keep ownership even if registration fails with an uncertain outcome.
                receiverRegistered = true
                ContextCompat.registerReceiver(
                    context,
                    receiver,
                    IntentFilter().apply {
                        addAction(Constants.ACTION_REGISTER_PROVIDER)
                        addAction(Constants.ACTION_REGISTER_SUBSCRIBER)
                    },
                    ContextCompat.RECEIVER_EXPORTED
                )
            }
        }
        LyricRuntimeDiagnostics.record("central_bridge_initialized") {
            "startActive=$startActive receiverRegistered=$receiverRegistered active=${active.get()} " +
                "retired=$retired pending=${pendingRegistrations.size}"
        }
        SystemUiLyricDiagnostics.record(
            stage = "central",
            event = "bridge_central_init",
            extra = { mapOf("startActive" to startActive.toString(), "receiverRegistered" to receiverRegistered.toString()) },
        )
        if (startActive) activate()
    }

    /** Enables registration responses and replays Binder registrations captured in standby mode. */
    fun activate() {
        val pending = synchronized(this) {
            cleanupFailure?.let { throw it }
            if (!active.compareAndSet(false, true)) return
            pendingRegistrations.values.toList().also { pendingRegistrations.clear() }
        }
        LyricRuntimeDiagnostics.record("central_bridge_activated") {
            "replayPending=${pending.size} actions=${pending.map { it.action?.substringAfterLast('.') }}"
        }
        SystemUiLyricDiagnostics.updateCentralState(active = true)
        SystemUiLyricDiagnostics.record(
            stage = "central",
            event = "bridge_central_activated",
            extra = { mapOf("replayPending" to pending.size.toString()) },
        )
        // Providers the previous generation served keep their relays: adopt them before any new
        // registration of the same provider could create a second connection.
        ProviderHandover.adoptIncoming(CentralRuntime.providers)
        pending.forEach(CentralRuntime.registration::handle)
    }

    internal fun handleRegistration(intent: Intent) {
        var dispatchImmediately = false
        synchronized(this) {
            LyricRuntimeDiagnostics.record("central_bridge_handle_registration") {
                "action=${intent.action?.substringAfterLast('.')} active=${active.get()} " +
                    "retired=$retired receiverRegistered=$receiverRegistered pending=${pendingRegistrations.size}"
            }
            if (retired || !receiverRegistered) return
            if (active.get()) {
                dispatchImmediately = true
            } else {
                val key = registrationKey(intent)
                pendingRegistrations[key] = Intent(intent)
                while (pendingRegistrations.size > MAX_PENDING_REGISTRATIONS) {
                    pendingRegistrations.remove(pendingRegistrations.keys.first())
                }
            }
        }
        if (dispatchImmediately) CentralRuntime.registration.handle(intent)
    }

    internal fun discardPendingRegistrations() {
        ProviderHandover.discardIncoming()
        synchronized(this) {
            LyricRuntimeDiagnostics.record("central_bridge_pending_discarded") {
                "dropped=${pendingRegistrations.size} actions=${pendingRegistrations.values.map { it.action?.substringAfterLast('.') }}"
            }
            pendingRegistrations.clear()
        }
    }

    /**
     * 发送中央启动完成广播。
     *
     * 通知系统或其他组件中央模块已完成初始化。
     */
    fun sendBootCompleted() {
        if (!::context.isInitialized || !active.get()) return
        if (!ModuleGeneration.mayPublish("BridgeCentral.sendBootCompleted")) return
        context.sendBroadcast(Intent(Constants.ACTION_CENTRAL_BOOT_COMPLETED))
    }

    private fun registrationKey(intent: Intent): String {
        val binder = intent.getBundleExtra(Constants.EXTRA_BUNDLE)
            ?.getBinder(Constants.EXTRA_BINDER)
        return "${intent.action}:${binder?.hashCode() ?: intent.hashCode()}"
    }

    private const val MAX_PENDING_REGISTRATIONS = 64
}
