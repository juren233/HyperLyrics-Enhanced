/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.source

import com.hchen.superlyricapi.ISuperLyricReceiver
import com.hchen.superlyricapi.LyricListener
import com.hchen.superlyricapi.LyricView
import com.hchen.superlyricapi.Receiver
import com.hchen.superlyricapi.SuperLyric
import com.hchen.superlyricapi.SuperLyricData
import com.hchen.superlyricapi.model.Stop
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.common.media.MediaMetadataHelper
import com.juren233.hyperlyricsenhanced.lyric.source.LyricSink
import com.juren233.hyperlyricsenhanced.lyric.source.LyricSource
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger
import com.juren233.hyperlyricsenhanced.root.utils.RuntimeResourceCleanup
import com.juren233.hyperlyricsenhanced.root.utils.RuntimeResourceCleanupException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SuperLyricSource : LyricSource {
    override val id = "superlyric"
    override val displayName = "SuperLyric"

    private var app: android.app.Application? = null
    private var sink: LyricSink? = null
    @Volatile
    private var v5Listener: LyricListener? = null
    @Volatile
    private var legacyHandle: LegacySuperLyricClient.RegistrationHandle? = null
    private var cleanupFailure: RuntimeResourceCleanupException? = null
    private val callbackScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val v5ContentAdapter = SuperLyricV5ContentAdapter()
    private val contentAdapter = SuperLyricContentAdapter { legacyHandle?.getLatestLyric() }

    fun initialize(app: android.app.Application) {
        this.app = app
    }

    override fun isAvailable(): Boolean = try {
        when (val status = SuperLyric.status()) {
            SuperLyric.ServiceStatus.V4,
            SuperLyric.ServiceStatus.V5,
            SuperLyric.ServiceStatus.LEGACY -> true
            SuperLyric.ServiceStatus.DENIED -> {
                HookLogger.w(TAG, "SuperLyric 服务拒绝访问: status=$status")
                false
            }
            SuperLyric.ServiceStatus.UNAVAILABLE -> false
        }
    } catch (e: Exception) {
        HookLogger.w(TAG, "检查数据源可用性失败", e)
        false
    }

    override fun start(sink: LyricSink) {
        cleanupFailure?.let { throw it }
        if (v5Listener != null || legacyHandle != null) stop()
        this.sink = sink
        v5ContentAdapter.clear()
        contentAdapter.clear()

        val status = try {
            SuperLyric.status()
        } catch (error: Throwable) {
            HookLogger.e(TAG, "注册接收端失败", error)
            throw error
        }

        when (status) {
            SuperLyric.ServiceStatus.V4,
            SuperLyric.ServiceStatus.V5 -> startV5(status)
            SuperLyric.ServiceStatus.LEGACY -> startLegacy()
            SuperLyric.ServiceStatus.DENIED,
            SuperLyric.ServiceStatus.UNAVAILABLE -> {
                val error = IllegalStateException("SuperLyric service is unavailable: status=$status")
                HookLogger.e(TAG, "注册接收端失败: status=$status", error)
                throw error
            }
        }
    }

    private fun startV5(status: SuperLyric.ServiceStatus) {
        val listener = object : LyricListener {
            private var firstCallback = true

            override fun onLyric(view: LyricView) {
                val callback = this
                callbackScope.launch {
                    if (v5Listener !== callback) return@launch
                    val currentSink = this@SuperLyricSource.sink ?: return@launch
                    if (BuildConfig.DEBUG && firstCallback) {
                        firstCallback = false
                        HookLogger.d(TAG, "首次歌词回调: mode=$status, publisher=${view.publisher}, lines=${view.lyric.lineCount}")
                    }
                    try {
                        v5ContentAdapter.publish(view, currentSink)
                    } catch (e: Exception) {
                        HookLogger.w(TAG, "处理歌词数据失败", e)
                    }
                }
            }

            override fun onStop(stop: Stop) {
                val callback = this
                callbackScope.launch {
                    if (v5Listener !== callback) return@launch
                    if (v5ContentAdapter.onStop(stop)) {
                        this@SuperLyricSource.sink?.onStop()
                    }
                }
            }
        }
        v5Listener = listener
        try {
            val result = SuperLyric.receiver().register(listener)
            check(result == Receiver.RegisterResult.OK) {
                "SuperLyric receiver registration failed: result=$result"
            }
            HookLogger.i(TAG, "更新接收端注册状态: mode=$status, registered=true")
        } catch (error: Throwable) {
            if (v5Listener === listener) v5Listener = null
            val cleanupResult = try {
                SuperLyric.receiver().unregister(listener)
            } catch (rollbackError: Throwable) {
                error.addSuppressed(rollbackError)
                null
            }
            HookLogger.e(TAG, "注册接收端失败: ${error.message}, cleanup=$cleanupResult", error)
            throw error
        }
    }

    private fun startLegacy() {
        val stub = object : ISuperLyricReceiver.Stub() {
            private var firstCallback = true

            override fun onLyric(publisher: String, data: SuperLyricData) {
                val callback = this
                // Binder callbacks share the main-thread owner with start/stop and the timeline.
                callbackScope.launch {
                    if (legacyHandle?.receiver !== callback) return@launch
                    val currentSink = this@SuperLyricSource.sink ?: return@launch
                    if (BuildConfig.DEBUG && firstCallback) {
                        firstCallback = false
                        HookLogger.d(TAG, "首次歌词回调: mode=LEGACY, publisher=$publisher, full=${data.hasAllLyrics()}")
                    }
                    try {
                        contentAdapter.publish(publisher, data, currentSink) {
                            app?.let { MediaMetadataHelper.getPlaybackPosition(it, publisher) }
                                ?.takeIf { it >= 0L }
                        }
                    } catch (e: Exception) {
                        HookLogger.w(TAG, "处理歌词数据失败", e)
                    }
                }
            }

            override fun onStop(publisher: String, data: SuperLyricData) {
                val callback = this
                callbackScope.launch {
                    if (legacyHandle?.receiver !== callback) return@launch
                    if (contentAdapter.onStop(publisher)) this@SuperLyricSource.sink?.onStop()
                }
            }
        }
        var handle: LegacySuperLyricClient.RegistrationHandle? = null
        try {
            handle = LegacySuperLyricClient.registerReceiver(stub)
            legacyHandle = handle
            val registered = handle.isRegistered()
            check(registered) { "SuperLyric receiver registration was not confirmed" }
            HookLogger.i(TAG, "更新接收端注册状态: mode=LEGACY, registered=$registered")
        } catch (error: Throwable) {
            if (legacyHandle === handle) legacyHandle = null
            if (handle != null) {
                try {
                    handle.unregister()
                } catch (rollbackError: Throwable) {
                    error.addSuppressed(rollbackError)
                }
            }
            HookLogger.e(TAG, "注册接收端失败", error)
            throw error
        }
    }

    override fun stop() {
        val previousV5Listener = v5Listener
        val previousLegacyHandle = legacyHandle
        val previousSink = sink
        v5Listener = null
        legacyHandle = null
        sink = null
        val cleanup = RuntimeResourceCleanup()
        cleanup.attempt("previous SuperLyric cleanup") { cleanupFailure?.let { throw it } }
        cleanup.attempt("SuperLyric V5 receiver") {
            previousV5Listener?.let {
                val result = SuperLyric.receiver().unregister(it)
                if (BuildConfig.DEBUG) HookLogger.d(TAG, "注销 V5 接收端: result=$result")
            }
        }
        cleanup.attempt("SuperLyric legacy receiver") {
            previousLegacyHandle?.unregister()
        }
        cleanup.attempt("SuperLyric content") {
            v5ContentAdapter.clear()
            contentAdapter.clear()
        }
        cleanup.attempt("SuperLyric sink") { previousSink?.onStop() }
        cleanupFailure = cleanup.failureOrNull()
        cleanupFailure?.let { throw it }
        HookLogger.i(TAG, "数据源已停止")
    }

    private companion object {
        const val TAG = "SuperLyricSource"
    }
}
