package com.juren233.hyperlyricsenhanced.root

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import com.juren233.hyperlyricsenhanced.root.island.IslandAlbumCoverRotationController
import com.juren233.hyperlyricsenhanced.root.island.renderer.BaseIslandRenderer
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.NotificationMediaAodLyricHooker
import com.juren233.hyperlyricsenhanced.root.timeline.LocalTimelineDriver
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger
import com.juren233.hyperlyricsenhanced.root.utils.MediaCardDiagnosticLogger

internal object SystemUiScreenStateMonitor {
    private const val TAG = "SystemUiScreenState"

    private var registeredApp: Application? = null
    @Volatile private var receiver: BroadcastReceiver? = null
    @Volatile private var interactive = true
    private var cleanupFailure: Throwable? = null

    fun isInteractive(): Boolean = interactive

    fun initialize(app: Application) {
        if (registeredApp === app && receiver != null) return
        cleanup()
        interactive = app.getSystemService(PowerManager::class.java)?.isInteractive ?: true
        IslandAlbumCoverRotationController.setScreenInteractive(interactive)
        LocalTimelineDriver.refreshScreenSuspension(interactive = interactive)

        val screenReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (receiver !== this) return
                when (intent?.action) {
                    Intent.ACTION_SCREEN_ON -> {
                        interactive = true
                        MediaCardDiagnosticLogger.log(
                            stage = "screen",
                            event = "screen_on",
                            details = "action=${intent.action},source=${MediaCardDiagnosticLogger.identity(context)}",
                        )
                        HookLogger.d(TAG, "收到亮屏事件，刷新超级岛状态")
                        IslandAlbumCoverRotationController.setScreenInteractive(true)
                        LocalTimelineDriver.refreshScreenSuspension(interactive = true)
                        BaseIslandRenderer.onScreenInteractive()
                        NotificationMediaAodLyricHooker.hideLockScreenOverlays()
                    }

                    Intent.ACTION_SCREEN_OFF -> {
                        interactive = false
                        MediaCardDiagnosticLogger.log(
                            stage = "screen",
                            event = "screen_off",
                            details = "action=${intent.action},source=${MediaCardDiagnosticLogger.identity(context)}",
                        )
                        HookLogger.d(TAG, "收到息屏事件，取消超级岛亮屏恢复任务")
                        IslandAlbumCoverRotationController.setScreenInteractive(false)
                        BaseIslandRenderer.onScreenNonInteractive()
                        NotificationMediaAodLyricHooker.onScreenOffForStandby()
                        LocalTimelineDriver.refreshScreenSuspension(interactive = false)
                    }

                    Intent.ACTION_USER_PRESENT -> {
                        interactive = true
                        MediaCardDiagnosticLogger.log(
                            stage = "screen",
                            event = "user_present",
                            details = "action=${intent.action},source=${MediaCardDiagnosticLogger.identity(context)}",
                        )
                        HookLogger.d(TAG, "收到解锁完成广播，立即抑制 Standby 退场动画")
                        IslandAlbumCoverRotationController.setScreenInteractive(true)
                        LocalTimelineDriver.refreshScreenSuspension(interactive = true)
                        NotificationMediaAodLyricHooker.onDirectUnlockDetected("user_present")
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        registeredApp = app
        receiver = screenReceiver
        app.registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
    }

    fun cleanup() {
        val app = registeredApp
        val activeReceiver = receiver
        registeredApp = null
        receiver = null
        IslandAlbumCoverRotationController.setScreenInteractive(true)
        LocalTimelineDriver.refreshScreenSuspension(interactive = true)
        // Never let a failed release look clean to a later startup rollback.
        cleanupFailure?.let { throw it }
        if (app != null && activeReceiver != null) {
            try {
                app.unregisterReceiver(activeReceiver)
            } catch (failure: Throwable) {
                cleanupFailure = failure
                throw failure
            }
        }
    }
}
