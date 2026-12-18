/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.provider

import android.app.Application
import android.content.SharedPreferences
import android.util.Log
import com.juren233.hyperlyricsenhanced.utils.loganalysis.FeatureSwitches
import com.juren233.hyperlyricsenhanced.utils.loganalysis.LogAnalysisEnvironment
import com.juren233.hyperlyricsenhanced.utils.loganalysis.LogAnalyzer
import com.juren233.hyperlyricsenhanced.utils.loganalysis.LogFinding
import com.juren233.hyperlyricsenhanced.utils.loganalysis.ModuleLogScan
import com.juren233.hyperlyricsenhanced.utils.loganalysis.ModuleLogSourceStatus
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Proxy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OfficialProviderSystemMediaRuntimeTest {
    private data class LogEntry(val priority: Int, val tag: String?, val message: String, val error: Throwable?)

    private val entries = mutableListOf<LogEntry>()
    private val prefValues = mutableMapOf<String, Any?>()

    @Before
    fun setUp() {
        OfficialProviderSystemMediaRuntime.releaseAll()
        entries.clear()
        prefValues.clear()
    }

    @After
    fun tearDown() {
        OfficialProviderSystemMediaRuntime.releaseAll()
    }

    private fun newModule(): XposedModule {
        val prefs = ReadOnlyMapPreferences(prefValues)
        val framework = Proxy.newProxyInstance(
            XposedInterface::class.java.classLoader,
            arrayOf(XposedInterface::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getRemotePreferences" -> prefs
                "listRemoteFiles" -> emptyArray<String>()
                "log" -> {
                    val values = requireNotNull(args)
                    entries += LogEntry(
                        priority = values[0] as Int,
                        tag = values[1] as String?,
                        message = values[2] as String,
                        error = values.getOrNull(3) as Throwable?,
                    )
                    null
                }
                else -> error("Unexpected framework call: ${method.name}")
            }
        } as XposedInterface
        return object : XposedModule() {}.apply { attachFramework(framework) {} }
    }

    @Test
    fun disabledProviderLogsInfoOnceResetByReleaseAllAndProducesNoUnrecognizedWarning() {
        val module = newModule()
        val app = Application()

        assertFalse(OfficialProviderSystemMediaRuntime.installIfAvailable(module, app))
        assertEquals(1, entries.size)
        assertEquals(Log.INFO, entries[0].priority)
        assertEquals(
            "[OfficialProviderSystemMediaRuntime] SystemMedia Provider 未加载: id=qishui package=com.luna.music reason=disabled",
            entries[0].message,
        )

        // 同一进程生命周期内重复探测去重，不刷屏；也不打 Log.WARN。
        assertFalse(OfficialProviderSystemMediaRuntime.installIfAvailable(module, app))
        assertEquals(1, entries.size)
        assertTrue(entries.none { it.priority >= Log.WARN })

        // releaseAll() 后去重集合重置，下次重装会再次记录一条 INFO。
        OfficialProviderSystemMediaRuntime.releaseAll()
        assertFalse(OfficialProviderSystemMediaRuntime.installIfAvailable(module, app))
        assertEquals(2, entries.size)
        assertEquals(Log.INFO, entries[1].priority)

        // 经 LogAnalyzer / ModuleLogScan 扫描后，不应产生任何「未识别警告/报错」。
        val sysUiLoad =
            "[ 2026-12-18T14:00:00.100     1000: 24949: 24949 I/LSPosedFramework ] (com.android.systemui)[com.juren233.hyperlyricsenhanced,null,6175-1a210671350-2-1,0,1] [HookEntry] 模块加载完成，当前应用版本8.5.0-canary-250246"
        val disabledLine =
            "[ 2026-12-18T14:00:00.200     1000: 24949: 24949 I/LSPosedFramework ] (com.android.systemui)[com.juren233.hyperlyricsenhanced,null,6175-1a210671350-2-2,0,1] ${entries[0].message}"
        val scan = ModuleLogScan().apply {
            acceptLine(sysUiLoad)
            acceptLine(disabledLine)
        }
        val env = LogAnalysisEnvironment(
            installedVersionCode = 250246,
            logSource = ModuleLogSourceStatus.Ok,
            moduleServiceBound = true,
            scope = setOf("com.android.systemui"),
            pluginScopeTargets = emptySet(),
            runningTargets = null,
            pidsOfProcess = { mapOf("com.android.systemui" to setOf(24949))[it] },
            activePlayerPackage = null,
            installedPluginIds = emptySet(),
            enabledPluginIds = emptySet(),
            dynamicIslandEnabled = false,
            aodFocusNotificationEnabled = false,
            hasPostNotificationPermission = true,
            hasNotificationListenerAccess = true,
            featureSwitches = FeatureSwitches(),
            debugBuild = true,
        )
        val findings = LogAnalyzer.analyze(scan, env)
        assertTrue(findings.none { it is LogFinding.UnrecognizedProblems })
    }

    @Test
    fun enabledProviderStillLogsWarnWhenVersionOrFileIsMissing() {
        val qishui = requireNotNull(OfficialProviderCatalog.definitionForId("qishui"))
        val module = newModule()
        val app = Application()

        prefValues[OfficialProviderCatalog.enabledKey(qishui.id)] = true
        assertFalse(OfficialProviderSystemMediaRuntime.installIfAvailable(module, app))
        assertEquals(1, entries.size)
        assertEquals(Log.WARN, entries[0].priority)
        assertTrue(entries[0].message.contains("reason=installed_version_missing"))

        prefValues[OfficialProviderCatalog.installedVersionKey(qishui.id)] = 10
        assertFalse(OfficialProviderSystemMediaRuntime.installIfAvailable(module, app))
        assertEquals(2, entries.size)
        assertEquals(Log.WARN, entries[1].priority)
        assertTrue(entries[1].message.contains("reason=active_file_missing"))
    }

    private class ReadOnlyMapPreferences(
        private val values: Map<String, Any?>,
    ) : SharedPreferences {
        override fun getAll(): MutableMap<String, *> = values.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? = values[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (values[key] as? Set<String>)?.toMutableSet() ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = values[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = values[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = values[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = values.containsKey(key)
        override fun edit(): SharedPreferences.Editor = error("Read-only preferences")
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    }
}
