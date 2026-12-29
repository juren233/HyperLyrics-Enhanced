package com.juren233.hyperlyricsenhanced.root

import android.app.Application
import android.content.Context
import android.content.Intent
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.common.FeatureEntryConfig
import com.juren233.hyperlyricsenhanced.common.FeatureEntryInitializer
import com.juren233.hyperlyricsenhanced.common.IslandFontWeightMode
import com.juren233.hyperlyricsenhanced.common.LogLevelPolicy
import com.juren233.hyperlyricsenhanced.common.PreferenceDiagnostics
import com.juren233.hyperlyricsenhanced.common.PrefsBridge
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.StorageKeyMigrator
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.common.bridge.sendBroadcastSharingIdentity
import com.juren233.hyperlyricsenhanced.provider.BundledProviderInstall
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderScopeManager
import com.juren233.hyperlyricsenhanced.root.utils.RuntimePerfDiagnostics
import com.juren233.hyperlyricsenhanced.ui.utils.AppUtils
import com.juren233.hyperlyricsenhanced.ui.utils.LocaleUtils
import com.juren233.hyperlyricsenhanced.utils.AmPlusPlusConflictStore
import com.juren233.hyperlyricsenhanced.utils.LogManager
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicLong

class RootApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        IslandFontWeightMode.initialize(getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE))
        LocaleUtils.clearLegacyPlatformLocale(this)
        AppUtils.initPredictiveBackGesture(this)
        applyBuildDefaultLogLevel()
        LogManager.init(this)
        // debug 包专用：性能/功耗采样（含设置页窗口帧耗时），release 为空操作。
        RuntimePerfDiagnostics.start(
            app = this,
            scope = "module",
            attachActivityFrameMetrics = true,
        )
        PrefsBridge.init(this)
        StorageKeyMigrator.migrateLegacyKeys(this)
        appContext = this
        initializeFeatureEntries()

        XposedServiceHelper.registerListener(object : XposedServiceHelper.OnServiceListener {
            override fun onServiceBind(service: XposedService) {
                val generation = onXposedServiceBound(service)
                LogManager.i("PrefsBridge", "xposed_service_bound")
                // 先同步除 Apple Music 总入口外的全部偏好；总入口交由冲突状态机串行对账，避免冷启动检测未决前抢先解禁。
                syncAllPreferences(this@RootApplication, skipAppleMusicEntry = true)
                AmPlusPlusConflictStore.onServiceBound(this@RootApplication, generation)
                OfficialProviderScopeManager.requestConfiguredScopes(service)
                // 模块装好或升级后首次拿到服务：把随 APK 内置的插件转存为已安装插件。
                BundledProviderInstall.syncInBackground(this@RootApplication)
            }
            override fun onServiceDied(service: XposedService) {
                onXposedServiceDied()
                LogManager.w("PrefsBridge", "xposed_service_died")
                OfficialProviderScopeManager.onServiceDied()
            }
        })
    }

    private fun applyBuildDefaultLogLevel() {
        val prefs = getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE)
        val currentBuildKind = LogLevelPolicy.buildKind(BuildConfig.DEBUG)
        if (prefs.getString(UIConstants.KEY_LOG_LEVEL_BUILD_KIND, null) == currentBuildKind) {
            return
        }
        prefs.edit()
            .putInt(
                UIConstants.KEY_LOG_LEVEL,
                LogLevelPolicy.defaultLevel(BuildConfig.DEBUG),
            )
            .putString(UIConstants.KEY_LOG_LEVEL_BUILD_KIND, currentBuildKind)
            .commit()
    }

    /**
     * 功能开关的一次性初始化。
     *
     * 仅在首次安装、或首次升级到带功能入口的版本时生效；已经存在的入口值（含用户手动开启的）
     * 不会被改写，因此后续版本更新不会再自动关闭这些入口。
     *
     * Apple Music 入口是例外：安装或卸载 Apple Music 时重新触发一次自动开关
     * （见 [FeatureEntryInitializer.syncAppleMusicEntryWithInstallState]），状态没变化时保持用户设置。
     * 写入后同步到宿主进程，使系统界面等进程立即读到新的入口与功能开关状态。
     */
    private fun initializeFeatureEntries() {
        val prefs = getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE)
        val appleMusicInstalled = FeatureEntryConfig.isAppleMusicInstalled(this)
        val writes = FeatureEntryInitializer.applyOnce(
            prefs = prefs,
            xiaomiDevice = FeatureEntryConfig.isXiaomiOrRedmiDevice(),
            appleMusicInstalled = appleMusicInstalled,
        ) + FeatureEntryInitializer.syncAppleMusicEntryWithInstallState(
            prefs = prefs,
            appleMusicInstalled = appleMusicInstalled,
        )
        writes.forEach { (key, value) -> PrefsBridge.putBoolean(key, value) }
    }

    companion object {
        
        @JvmStatic
        var xposedService: XposedService? = null
            private set

        private val xposedServiceState = MutableStateFlow<XposedService?>(null)
        private val xposedServiceGeneration = AtomicLong(0L)
        private val appleMusicSyncLock = Any()
        private var lastSyncedAppleMusicEntryGeneration: Long = -1L
        private var lastSyncedAppleMusicEntryValue: Boolean? = null

        @Volatile
        internal var remotePreferencesProviderForTest: ((String) -> android.content.SharedPreferences?)? = null

        internal fun currentServiceGeneration(): Long = xposedServiceGeneration.get()

        internal fun onXposedServiceBound(service: XposedService): Long {
            val generation = synchronized(appleMusicSyncLock) {
                xposedService = service
                lastSyncedAppleMusicEntryGeneration = -1L
                lastSyncedAppleMusicEntryValue = null
                xposedServiceGeneration.incrementAndGet()
            }
            xposedServiceState.value = service
            return generation
        }

        internal fun onXposedServiceDied() {
            synchronized(appleMusicSyncLock) {
                xposedService = null
                remotePreferencesProviderForTest = null
                lastSyncedAppleMusicEntryGeneration = -1L
                lastSyncedAppleMusicEntryValue = null
                xposedServiceGeneration.incrementAndGet()
            }
            xposedServiceState.value = null
        }

        internal fun simulateServiceBoundForTest(
            provider: (String) -> android.content.SharedPreferences?,
        ): Long = synchronized(appleMusicSyncLock) {
            remotePreferencesProviderForTest = provider
            lastSyncedAppleMusicEntryGeneration = -1L
            lastSyncedAppleMusicEntryValue = null
            xposedServiceGeneration.incrementAndGet()
        }

        internal suspend fun awaitXposedService(timeoutMs: Long): XposedService? {
            xposedService?.let { return it }
            return withTimeoutOrNull(timeoutMs) {
                xposedServiceState.filterNotNull().first()
            }
        }

        internal fun setXposedServiceForTest(service: XposedService?) {
            if (service != null) {
                onXposedServiceBound(service)
            } else {
                onXposedServiceDied()
            }
        }

        internal fun effectiveRemotePreferenceValue(
            key: String,
            value: Any?,
            amPlusPlusConflictActive: Boolean = AmPlusPlusConflictStore.isActive,
        ): Any? {
            if (key == UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC && value is Boolean) {
                return value && !amPlusPlusConflictActive
            }
            return value
        }

        internal fun readLocalAppleMusicFeatureEntry(context: Context): Boolean {
            val prefs = context.getSharedPreferences(UIConstants.PREF_NAME, MODE_PRIVATE)
            // 仅在本地缺键时查 PackageManager，避免已有键值时产生无谓的跨进程 IPC。
            return if (prefs.contains(UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC)) {
                prefs.getBoolean(UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC, false)
            } else {
                FeatureEntryConfig.isAppleMusicInstalled(context)
            }
        }

        /**
         * 在同一串行锁内按当前服务代次与本地值对账 Apple Music 总入口的远端有效值：
         * - 服务换代后旧结果直接失效；
         * - 远端已成功写入相同有效值时跳过重复写入与广播；
         * - 远端不可用或写入失败时不记录已同步，保留后续自动重试。
         */
        internal fun reconcileAppleMusicFeatureEntry(
            context: Context,
            conflictActive: Boolean,
            expectedGeneration: Long? = null,
        ): Boolean = synchronized(appleMusicSyncLock) {
            val currentGen = xposedServiceGeneration.get()
            if (expectedGeneration != null && expectedGeneration != currentGen) {
                return false
            }
            if (xposedService == null && remotePreferencesProviderForTest == null) {
                return false
            }
            val localValue = readLocalAppleMusicFeatureEntry(context)
            val desiredEffective = localValue && !conflictActive
            if (lastSyncedAppleMusicEntryGeneration == currentGen &&
                lastSyncedAppleMusicEntryValue == desiredEffective
            ) {
                return true
            }
            syncPreferenceLocked(
                group = UIConstants.PREF_NAME,
                key = UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC,
                value = localValue,
                effectiveValue = desiredEffective,
                serviceGeneration = currentGen,
            )
        }

        @JvmStatic
        fun syncAppleMusicFeatureEntry(context: Context) {
            reconcileAppleMusicFeatureEntry(
                context = context,
                conflictActive = AmPlusPlusConflictStore.isActive,
                expectedGeneration = null,
            )
        }

        @JvmStatic
        fun syncPreference(group: String, key: String, value: Any?) {
            if (group == UIConstants.PREF_NAME && key == UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC) {
                synchronized(appleMusicSyncLock) {
                    val effectiveValue = effectiveRemotePreferenceValue(key, value)
                    syncPreferenceLocked(
                        group = group,
                        key = key,
                        value = value,
                        effectiveValue = effectiveValue,
                        serviceGeneration = xposedServiceGeneration.get(),
                    )
                }
                return
            }
            val effectiveValue = effectiveRemotePreferenceValue(key, value)
            syncPreferenceUnchecked(group, key, effectiveValue)
        }

        private fun syncPreferenceLocked(
            group: String,
            key: String,
            value: Any?,
            effectiveValue: Any?,
            serviceGeneration: Long,
        ): Boolean {
            if (serviceGeneration != xposedServiceGeneration.get()) return false
            val committed = syncPreferenceUnchecked(group, key, effectiveValue)
            if (committed &&
                group == UIConstants.PREF_NAME &&
                key == UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC &&
                effectiveValue is Boolean
            ) {
                lastSyncedAppleMusicEntryGeneration = serviceGeneration
                lastSyncedAppleMusicEntryValue = effectiveValue
            }
            return committed
        }

        private fun syncPreferenceUnchecked(group: String, key: String, effectiveValue: Any?): Boolean {
            if (BuildConfig.DEBUG) {
                LogManager.i(
                    "PrefsBridge",
                    "sync_request group=$group key=$key " +
                        "type=${PreferenceDiagnostics.typeName(effectiveValue)} " +
                        "value=${PreferenceDiagnostics.formatValue(key, effectiveValue)}",
                )
            }
            val remotePrefs = try {
                remotePreferencesProviderForTest?.invoke(group) ?: xposedService?.getRemotePreferences(group)
            } catch (error: Exception) {
                LogManager.w("PrefsBridge", "remote_preferences_failed group=$group", error)
                null
            }
            if (remotePrefs == null) {
                LogManager.w("PrefsBridge", "sync_skipped reason=remote_unavailable group=$group key=$key")
                return false
            }

            val writeOk = try {
                remotePrefs.edit().apply {
                    when (effectiveValue) {
                        null -> remove(key)
                        is Boolean -> putBoolean(key, effectiveValue)
                        is Int -> putInt(key, effectiveValue)
                        is String -> putString(key, effectiveValue)
                        is Long -> putLong(key, effectiveValue)
                        is Float -> putFloat(key, effectiveValue)
                        is Set<*> -> @Suppress("UNCHECKED_CAST") putStringSet(key, effectiveValue as Set<String>)
                    }
                    apply()
                }
                true
            } catch (error: Exception) {
                LogManager.w("PrefsBridge", "remote_preferences_write_failed group=$group key=$key", error)
                false
            }
            if (!writeOk) return false
            if (BuildConfig.DEBUG) {
                val readBack = runCatching { remotePrefs.all[key] }
                    .getOrElse { error -> "<readback_failed:${error.javaClass.simpleName}>" }
                LogManager.i(
                    "PrefsBridge",
                    "sync_queued group=$group key=$key " +
                        "remote_readback=${PreferenceDiagnostics.formatValue(key, readBack)}",
                )
            }
            broadcastPreferenceChange(group, key, effectiveValue)
            return true
        }

        private fun broadcastPreferenceChange(group: String, key: String, value: Any?) {
            if (group != UIConstants.PREF_NAME) return
            if (!LivePreferenceRefreshPolicy.contains(key)) return
            val intent = Intent(RootConstants.ACTION_REMOTE_PREFERENCE_CHANGED)
                .setPackage("com.android.systemui")
                .putExtra(RootConstants.EXTRA_REMOTE_PREFERENCE_GROUP, group)
                .putExtra(RootConstants.EXTRA_REMOTE_PREFERENCE_KEY, key)
            when (value) {
                null -> intent.putExtra(RootConstants.EXTRA_REMOTE_PREFERENCE_TYPE, "clear")
                is Boolean -> intent
                    .putExtra(RootConstants.EXTRA_REMOTE_PREFERENCE_TYPE, "boolean")
                    .putExtra(RootConstants.EXTRA_REMOTE_PREFERENCE_BOOLEAN, value)
                is Int -> intent
                    .putExtra(RootConstants.EXTRA_REMOTE_PREFERENCE_TYPE, "int")
                    .putExtra(RootConstants.EXTRA_REMOTE_PREFERENCE_INT, value)
                is Long -> intent
                    .putExtra(RootConstants.EXTRA_REMOTE_PREFERENCE_TYPE, "long")
                    .putExtra(RootConstants.EXTRA_REMOTE_PREFERENCE_LONG, value)
                is Float -> intent
                    .putExtra(RootConstants.EXTRA_REMOTE_PREFERENCE_TYPE, "float")
                    .putExtra(RootConstants.EXTRA_REMOTE_PREFERENCE_FLOAT, value)
                is String -> intent
                    .putExtra(RootConstants.EXTRA_REMOTE_PREFERENCE_TYPE, "string")
                    .putExtra(RootConstants.EXTRA_REMOTE_PREFERENCE_STRING, value)
                is Set<*> -> intent
                    .putExtra(RootConstants.EXTRA_REMOTE_PREFERENCE_TYPE, "string_set")
                    .putStringArrayListExtra(
                        RootConstants.EXTRA_REMOTE_PREFERENCE_STRING_SET,
                        ArrayList(value.filterIsInstance<String>()),
                    )
                else -> return
            }
            // 共享身份：SystemUI 的接收器在 API 34+ 据此核对发送方是本应用。
            runCatching { appContext?.sendBroadcastSharingIdentity(intent) }
                .onFailure { error ->
                    LogManager.w("PrefsBridge", "preference_broadcast_failed key=$key", error)
                }
        }

        @JvmStatic
        internal fun syncAllPreferences(context: Context, skipAppleMusicEntry: Boolean = false) {
            val prefs = context.getSharedPreferences(UIConstants.PREF_NAME, MODE_PRIVATE)
            val allEntries = prefs.all
            LogManager.i("PrefsBridge", "sync_all_begin count=${allEntries.size}")
            allEntries.forEach { (key, value) ->
                if (key == UIConstants.KEY_FEATURE_ENTRY_APPLE_MUSIC) return@forEach
                syncPreference(UIConstants.PREF_NAME, key, value)
            }
            if (!skipAppleMusicEntry) {
                if (AmPlusPlusConflictStore.isKnown) {
                    reconcileAppleMusicFeatureEntry(
                        context = context,
                        conflictActive = AmPlusPlusConflictStore.isActive,
                        expectedGeneration = currentServiceGeneration(),
                    )
                } else {
                    AmPlusPlusConflictStore.refresh(context, force = true)
                }
            }
            LogManager.i("PrefsBridge", "sync_all_end count=${allEntries.size}")
        }

        @JvmStatic
        fun syncAllPreferences() {
            val context = appContext ?: return
            syncAllPreferences(context)
        }

        @JvmStatic
        internal fun currentContext(): Context? = appContext

        private var appContext: Context? = null
    }
}
