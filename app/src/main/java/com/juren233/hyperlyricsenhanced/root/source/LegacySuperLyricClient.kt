/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.source

import android.os.IBinder
import com.hchen.superlyricapi.ISuperLyricManager
import com.hchen.superlyricapi.ISuperLyricReceiver
import com.hchen.superlyricapi.SuperLyricData

/**
 * SuperLyric 3.x 旧版服务客户端（替代已移除的 SuperLyricHelper）。
 * 注册时返回持有本次 [ISuperLyricManager] 的句柄，确保注册校验、取最新歌词与反注册始终作用于同一实例。
 */
internal object LegacySuperLyricClient {
    private const val SERVICE_NAME = "super_lyric"

    internal class RegistrationHandle(
        private val manager: ISuperLyricManager,
        val receiver: ISuperLyricReceiver,
    ) {
        fun isRegistered(): Boolean = manager.isReceiverRegistered(receiver)

        fun unregister() {
            manager.unregisterReceiver(receiver)
        }

        fun getLatestLyric(): SuperLyricData? =
            runCatching { manager.latestLyric }.getOrNull()
    }

    private fun getManager(): ISuperLyricManager? {
        val binder = runCatching {
            val serviceManager = Class.forName("android.os.ServiceManager")
            val getService = serviceManager.getMethod("getService", String::class.java)
            getService.invoke(null, SERVICE_NAME) as? IBinder
        }.getOrNull() ?: return null
        return ISuperLyricManager.Stub.asInterface(binder)
    }

    fun registerReceiver(receiver: ISuperLyricReceiver): RegistrationHandle {
        val manager = checkNotNull(getManager()) { "Legacy SuperLyric service is unavailable" }
        val handle = RegistrationHandle(manager, receiver)
        manager.registerReceiver(receiver)
        return handle
    }
}
