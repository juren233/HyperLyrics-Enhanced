package com.juren233.hyperlyricsenhanced.service

import android.content.ComponentName
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.service.notification.NotificationListenerService
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.common.coroutines.ModuleDispatchers
import com.juren233.hyperlyricsenhanced.common.lyric.LyricSplitter
import com.juren233.hyperlyricsenhanced.lyric.ConfigRepository
import com.juren233.hyperlyricsenhanced.lyric.DynamicLyricData
import com.juren233.hyperlyricsenhanced.online.utils.ChineseUtils
import com.juren233.hyperlyricsenhanced.service.source.AppLyricSink
import com.juren233.hyperlyricsenhanced.service.source.MetadataSource
import com.juren233.hyperlyricsenhanced.utils.LogManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LiveLyricService : NotificationListenerService() {
    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private lateinit var metadataSource: MetadataSource
    private lateinit var appLyricSink: AppLyricSink
    private lateinit var notificationPresenter: NotificationPresenter
    private var prefListener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    override fun onCreate() {
        super.onCreate()
        activeInstance = this

        val textPaint = createTextPaint()
        val lyricSplitter = LyricSplitter(textPaint, resources.displayMetrics)

        notificationPresenter = NotificationPresenter(this, serviceScope, lyricSplitter)
        notificationPresenter.register()

        ConfigRepository.initWhitelist(this)

        val componentName = ComponentName(this, LiveLyricService::class.java)
        metadataSource = MetadataSource(
            context = this,
            scope = serviceScope,
            componentName = componentName,
            onMediaSessionAccessLost = {
                LogManager.w("LiveLyricService", "媒体会话访问失效，正在自动重绑通知监听服务")
                ensureListenerBound(this)
            },
            lyricPlayerPackage = { systemUiLyricPackage },
        )
        appLyricSink = AppLyricSink(this, serviceScope, notificationPresenter)

        val prefs = getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE)
        if (prefs.getBoolean(
                RootConstants.KEY_HOOK_SIMPLIFY_TRADITIONAL_LYRICS,
                RootConstants.DEFAULT_HOOK_SIMPLIFY_TRADITIONAL_LYRICS,
            )
        ) {
            serviceScope.launch(ModuleDispatchers.IO) {
                ChineseUtils.warmUp(this@LiveLyricService)
            }
        }
        prefListener = SharedPreferences.OnSharedPreferenceChangeListener { changedPrefs, key ->
            if (key != RootConstants.KEY_HOOK_SIMPLIFY_TRADITIONAL_LYRICS) return@OnSharedPreferenceChangeListener
            val enabled = changedPrefs.getBoolean(
                RootConstants.KEY_HOOK_SIMPLIFY_TRADITIONAL_LYRICS,
                RootConstants.DEFAULT_HOOK_SIMPLIFY_TRADITIONAL_LYRICS,
            )
            serviceScope.launch {
                if (enabled) {
                    withContext(ModuleDispatchers.IO) {
                        ChineseUtils.warmUp(this@LiveLyricService)
                    }
                }
                appLyricSink.refreshDisplayedLyric()
            }
        }.also { prefs.registerOnSharedPreferenceChangeListener(it) }

        appLyricSink.startCollecting(metadataSource.lyricUpdateFlow, metadataSource.newSongFlow)

        serviceScope.launch {
            combine(
                DynamicLyricData.musicState,
                DynamicLyricData.progressFlow.onStart { emit(0f) },
                ConfigRepository.whitelistState
            ) { state, _, _ -> state }.collect { state ->
                notificationPresenter.updateState(state, force = false)
            }
        }

        serviceScope.launch {
            var lastInteractive = DisplayStateResolver.isInteractive(this@LiveLyricService)
            while (isActive) {
                val interactive = DisplayStateResolver.isInteractive(this@LiveLyricService)
                if (interactive != lastInteractive) {
                    lastInteractive = interactive
                    notificationPresenter.refreshClassicAodSongInfo()
                }
                kotlinx.coroutines.delay(500L)
            }
        }
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        metadataSource.connect()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (activeInstance === this) {
            activeInstance = null
        }
        prefListener?.let { listener ->
            getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE)
                .unregisterOnSharedPreferenceChangeListener(listener)
        }
        prefListener = null
        appLyricSink.stop()
        metadataSource.disconnect()
        notificationPresenter.unregister()
        notificationPresenter.clearNotifications()
        serviceScope.cancel()
    }

    private fun createTextPaint(): Paint {
        val islandBitmapHeight = 128
        return Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.LEFT
            textSize = 100f
            val rawHeight = fontMetrics.descent - fontMetrics.ascent
            textSize = 100f * (islandBitmapHeight.toFloat() / rawHeight)
        }
    }

    companion object {
        @Volatile
        private var activeInstance: LiveLyricService? = null

        /** SystemUI 同步的当前歌词来源播放器包名，进程级保存以跨越监听服务重绑。 */
        @Volatile
        var systemUiLyricPackage: String? = null
            private set

        fun requestClassicAodRefresh(context: Context, lyricPackage: String?) {
            if (!lyricPackage.isNullOrBlank()) systemUiLyricPackage = lyricPackage
            val service = activeInstance
            if (service == null) {
                ensureListenerBound(context)
                return
            }
            service.serviceScope.launch {
                LogManager.d(
                    "LiveLyricService",
                    "收到 SystemUI AOD 焦点通知刷新请求: lyricPackage=$lyricPackage"
                )
                service.metadataSource.refreshNow()
                service.notificationPresenter.refreshClassicAodSongInfo()
            }
        }

        fun ensureListenerBound(context: Context) {
            LogManager.d("LiveLyricService", "正在尝试静默重连 NotificationListenerService")
            try {
                val pm = context.packageManager
                val cn = ComponentName(context, LiveLyricService::class.java)
                pm.setComponentEnabledSetting(cn, android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED, android.content.pm.PackageManager.DONT_KILL_APP)
                pm.setComponentEnabledSetting(cn, android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED, android.content.pm.PackageManager.DONT_KILL_APP)
                requestRebind(cn)
            } catch (e: Exception) {
                LogManager.e("LiveLyricService", "静默重连失败", e)
            }
        }
    }
}
