/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.provider

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.common.PrefsBridge
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.root.RootApplication
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.syncInstalledProviders
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.service.XposedServiceHelper
import java.io.File
import java.io.FileNotFoundException
import java.io.Serializable
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog

/**
 * 不打开 App 的升级、全新安装兜底、转存后的作用域与插件页刷新，按真机上的先后顺序走真实代码：
 *
 * - 目标 App 启动：[OfficialProviderRuntime.installIfAvailable]，模块 APK、远程偏好、远程文件由一个
 *   模拟 LSPosed 的 XposedModule 提供；远程偏好里的值只来自主程序经 Xposed 服务写过去的内容。
 * - 模块升级：系统广播 MY_PACKAGE_REPLACED 发给清单里注册的接收器。
 * - LSPosed 交出服务：[XposedServiceHelper] 收到 binder，回调 [RootApplication] 注册的监听。
 * - 插件页：[OfficialProviderInstaller.revision] 变化时页面调用的 [syncInstalledProviders]。
 *
 * 内置包用构建任务取来的真实已签名包；JVM 上执行不了 dex，插件类加载器只记下收到的 dex
 * 并换上 [RecordingProviderPlugin]（见 [ShadowProviderDexClassLoader]）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], application = RootApplication::class, shadows = [ShadowProviderDexClassLoader::class])
class BundledProviderUpgradeFlowTest {

    private val pluginId = OfficialProviderCatalog.APPLE_MUSIC_PLUGIN_ID
    private val applePackage = OfficialProviderCatalog.APPLE_MUSIC_PACKAGE_NAME

    private lateinit var context: Context
    private lateinit var prefs: SharedPreferences
    private lateinit var workDir: File
    private lateinit var remoteDir: File
    private lateinit var moduleApk: File
    private lateinit var packBytes: ByteArray
    private lateinit var bundledDex: List<ByteArray>
    private var bundledVersion = 0
    private var originalSourceDir: String? = null

    /** LSPosed 保存的模块远程偏好（组名 → 键值），只由主程序经服务写入。 */
    private val lsposedPreferences = ConcurrentHashMap<String, ConcurrentHashMap<String, Any>>()
    private val scopeRequests = CopyOnWriteArrayList<List<String>>()
    private val grantedScopes = CopyOnWriteArrayList<String>()

    /** 目标进程里打开过的远程文件、读模块 APK 的次数。 */
    private val remoteFileOpens = CopyOnWriteArrayList<String>()
    private var moduleApkReads = 0

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        prefs = context.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit(commit = true) { clear() }
        PrefsBridge.init(context)

        val asset = File("src/main/assets/providers/applemusic.hlp")
        assertTrue("缺少内置包 ${asset.absolutePath}：先跑 prepareAppleMusicBaselinePack", asset.isFile)
        packBytes = asset.readBytes()
        val verified = ProviderPackVerifier.verify(packBytes, expectedTargetPackage = applePackage)
        bundledVersion = verified.manifest.versionCode
        bundledDex = verified.dexFiles

        workDir = Files.createTempDirectory("bundled-upgrade").toFile()
        remoteDir = File(workDir, "remote").apply { mkdirs() }
        moduleApk = buildModuleApk()
        // 主程序进程里 BundledProviderInstall 读的是自己 APK 的路径。
        originalSourceDir = context.applicationInfo.sourceDir
        context.applicationInfo.sourceDir = moduleApk.path

        shadowOf(context.packageManager).installPackage(
            PackageInfo().apply {
                packageName = applePackage
                applicationInfo = ApplicationInfo().apply { packageName = applePackage }
            },
        )
        setServiceField(null)
        OfficialProviderScopeManager.onServiceDied()
        restartTargetProcess()
        ShadowLog.clear()
    }

    @After
    fun tearDown() {
        context.applicationInfo.sourceDir = originalSourceDir
        setServiceField(null)
        OfficialProviderScopeManager.onServiceDied()
        workDir.deleteRecursively()
    }

    // ---- 1. 不打开 App 直接升级 ----

    @Test
    fun 不打开App直接升级_转存前加载内置新版_收到升级广播和服务后转存_之后改用已装插件() {
        val oldName = seedInstalledByOldCore(bundledVersion - 1)

        // 升级装好，主程序还没拿到服务（没打开 App），Apple Music 先启动：内置包比已装的新，加载内置。
        assertTrue(launchAppleMusic())
        assertEquals(listOf(bundledVersion), RecordingProviderPlugin.installedVersionCodes)
        assertDexEquals(bundledDex, ShadowProviderDexClassLoader.loadedDexFiles.single())
        assertTrue("转存前不该读旧版插件文件", remoteFileOpens.isEmpty())

        // 系统发 MY_PACKAGE_REPLACED，清单里的接收器拉起进程等转存。
        // 单测不合并清单：按清单里的声明（不导出、只收这一个动作）注册同一个接收器。
        assertManifestDeclaresReplacedReceiver()
        context.registerReceiver(
            BundledProviderReplacedReceiver(),
            IntentFilter(Intent.ACTION_MY_PACKAGE_REPLACED),
            Context.RECEIVER_NOT_EXPORTED,
        )
        context.sendBroadcast(Intent(Intent.ACTION_MY_PACKAGE_REPLACED).setPackage(context.packageName))
        shadowOf(Looper.getMainLooper()).idle()
        awaitLog("模块已升级，等待 Xposed 服务以转存内置插件")

        // LSPosed 把服务交给主程序进程：RootApplication 的监听触发转存。
        deliverXposedServiceBinder()
        assertSynced()
        awaitLog("模块升级后内置插件转存等待结束: synced=true")
        awaitRemotePreference(BundledProviderInstall.SYNCED_CORE_VERSION_KEY, BuildConfig.VERSION_CODE)
        awaitRemotePreference(OfficialProviderCatalog.installedVersionKey(pluginId), bundledVersion)
        val newName = OfficialProviderCatalog.remoteFileName(pluginId, bundledVersion)
        assertArrayEquals(packBytes, File(remoteDir, newName).readBytes())
        assertTrue("旧版文件留给崩溃回退", File(remoteDir, oldName).isFile)

        // Apple Music 再启动：按已安装记录读远程文件，不再读 APK。
        restartTargetProcess()
        assertTrue(launchAppleMusic())
        assertEquals(listOf(bundledVersion), RecordingProviderPlugin.installedVersionCodes)
        assertDexEquals(bundledDex, ShadowProviderDexClassLoader.loadedDexFiles.single())
        assertEquals(listOf(newName), remoteFileOpens)
        assertEquals(0, moduleApkReads)
    }

    @Test
    fun 升级前已装版本不低于内置时_转存前后都加载已装的() {
        val sameName = seedInstalledByOldCore(bundledVersion, realPack = true)

        assertTrue(launchAppleMusic())
        assertEquals(listOf(sameName), remoteFileOpens)
        assertEquals(listOf(bundledVersion), RecordingProviderPlugin.installedVersionCodes)

        deliverXposedServiceBinder()
        assertSynced()
        awaitRemotePreference(BundledProviderInstall.SYNCED_CORE_VERSION_KEY, BuildConfig.VERSION_CODE)

        restartTargetProcess()
        assertTrue(launchAppleMusic())
        assertEquals(listOf(sameName), remoteFileOpens)
        assertEquals(0, moduleApkReads)
    }

    @Test
    fun 用户删过插件后升级_转存前后都不加载() {
        writeAsOldCore {
            putBoolean(OfficialProviderCatalog.removedKey(pluginId), true)
            putBoolean(OfficialProviderCatalog.enabledKey(pluginId), false)
            putInt(OfficialProviderCatalog.installedVersionKey(pluginId), 0)
            putInt(BundledProviderInstall.SYNCED_CORE_VERSION_KEY, BuildConfig.VERSION_CODE - 1)
        }

        assertFalse(launchAppleMusic())
        deliverXposedServiceBinder()
        assertSynced()
        awaitRemotePreference(BundledProviderInstall.SYNCED_CORE_VERSION_KEY, BuildConfig.VERSION_CODE)
        restartTargetProcess()
        assertFalse(launchAppleMusic())

        assertTrue(ShadowProviderDexClassLoader.loadedDexFiles.isEmpty())
        assertTrue(remoteDir.list()!!.isEmpty())
    }

    // ---- 2. 全新安装，没打开过 App ----

    @Test
    fun 全新安装没打开App时_AppleMusic启动从APK内置包兜底加载() {
        // 没有任何安装记录，LSPosed 里也没有模块写过的偏好。
        assertTrue(launchAppleMusic())

        assertEquals(listOf(bundledVersion), RecordingProviderPlugin.installedVersionCodes)
        assertDexEquals(bundledDex, ShadowProviderDexClassLoader.loadedDexFiles.single())
        assertTrue(remoteFileOpens.isEmpty())
        assertTrue(moduleApkReads > 0)
    }

    @Test
    fun 全新安装后第一次拿到服务就转存_之后AppleMusic改用已装插件() {
        assertTrue(launchAppleMusic())

        deliverXposedServiceBinder()
        assertSynced()
        awaitRemotePreference(BundledProviderInstall.SYNCED_CORE_VERSION_KEY, BuildConfig.VERSION_CODE)

        restartTargetProcess()
        assertTrue(launchAppleMusic())
        assertEquals(listOf(OfficialProviderCatalog.remoteFileName(pluginId, bundledVersion)), remoteFileOpens)
        assertEquals(0, moduleApkReads)
    }

    // ---- 3. 转存后的作用域申请和插件页刷新 ----

    @Test
    fun 转存时为AppleMusic申请作用域() {
        deliverXposedServiceBinder()
        assertSynced()

        assertEquals(listOf(listOf(applePackage)), scopeRequests)
    }

    @Test
    fun 已在作用域里时转存不重复申请() {
        grantedScopes += applePackage

        deliverXposedServiceBinder()
        assertSynced()

        assertTrue(scopeRequests.isEmpty())
    }

    @Test
    fun 插件页在转存后刷新成已安装的新版本() = runBlocking {
        seedInstalledByOldCore(bundledVersion - 1)
        val page = MutableStateFlow(OfficialProviderUiState())
        syncInstalledProviders(context, page, OfficialProviderInstallSync::installedList)
        // 转存前插件页已按 APK 内置包显示较新的版本，和目标 App 过渡期间实际加载的一致。
        assertEquals(bundledVersion, page.value.items.single().installedVersionCode)
        val revisionBefore = OfficialProviderInstaller.revision.value.value

        deliverXposedServiceBinder()
        assertSynced()

        // 页面收集 revision，变化后按本机安装记录重新合并列表。
        assertNotEquals(revisionBefore, OfficialProviderInstaller.revision.value.value)
        syncInstalledProviders(context, page, OfficialProviderInstallSync::installedList)
        val item = page.value.items.single()
        assertEquals(pluginId, item.catalog.id)
        assertEquals(bundledVersion, item.installedVersionCode)
        assertTrue(item.enabled)
        assertFalse(item.needsRepair)
        // 列表这时来自安装记录，不再靠 APK 内置包撑着。
        assertEquals(bundledVersion, PrefsBridge.getInt(OfficialProviderCatalog.installedVersionKey(pluginId), 0))
        assertEquals(
            bundledVersion,
            OfficialProviderInstaller.readInstalledManifest(context, pluginId, bundledVersion)?.versionCode,
        )
    }

    // ---- 目标进程 ----

    private fun launchAppleMusic(): Boolean =
        OfficialProviderRuntime.installIfAvailable(
            targetModule(),
            ClassLoader.getSystemClassLoader(),
            applePackage,
            applePackage,
        )

    /** 目标 App 重新启动：新进程里没有加载记录，也没有读过的东西。 */
    @Suppress("UNCHECKED_CAST")
    private fun restartTargetProcess() {
        (OfficialProviderRuntime::class.java.getDeclaredField("loadedPackages")
            .apply { isAccessible = true }
            .get(OfficialProviderRuntime) as MutableSet<String>).clear()
        ShadowProviderDexClassLoader.reset()
        remoteFileOpens.clear()
        moduleApkReads = 0
    }

    /** 目标进程里的 LSPosed：远程偏好只读、远程文件只读、模块 APK 由框架给出。 */
    private fun targetModule(): XposedModule {
        val framework = Proxy.newProxyInstance(
            XposedInterface::class.java.classLoader,
            arrayOf(XposedInterface::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getRemotePreferences" -> ReadOnlyPreferences(groupOf(args!![0] as String))
                "listRemoteFiles" -> remoteDir.list() ?: emptyArray<String>()
                "openRemoteFile" -> {
                    val name = args!![0] as String
                    remoteFileOpens += name
                    val file = File(remoteDir, name)
                    if (!file.isFile) throw FileNotFoundException(name)
                    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                }
                "getModuleApplicationInfo" -> {
                    moduleApkReads++
                    ApplicationInfo().apply { sourceDir = moduleApk.path }
                }
                "log" -> null
                "getApiVersion" -> XposedInterface.API_102
                else -> error("目标进程里不该调用: ${method.name}")
            }
        } as XposedInterface
        return object : XposedModule() {}.apply { attachFramework(framework) {} }
    }

    // ---- 主程序进程与 LSPosed 服务 ----

    /** LSPosed 把模块服务的 binder 交给主程序进程（XposedProvider 收到后调用的同一入口）。 */
    private fun deliverXposedServiceBinder() {
        XposedServiceHelper::class.java.getDeclaredMethod("onBinderReceived", IBinder::class.java)
            .apply { isAccessible = true }
            .invoke(null, serviceBinder())
    }

    private fun serviceBinder(): IBinder {
        val serviceInterface = Class.forName("io.github.libxposed.service.IXposedService")
        lateinit var binder: IBinder
        binder = Proxy.newProxyInstance(
            serviceInterface.classLoader,
            arrayOf(IBinder::class.java, serviceInterface),
        ) { _, method, args ->
            when (method.name) {
                "queryLocalInterface", "asBinder" -> binder
                "linkToDeath", "unlinkToDeath" -> if (method.returnType == java.lang.Boolean.TYPE) true else null
                "isBinderAlive", "pingBinder" -> true
                "getApiVersion" -> serviceInterface.getField("API_102").getInt(null)
                "getScope" -> grantedScopes.toList()
                "requestScope" -> {
                    @Suppress("UNCHECKED_CAST")
                    scopeRequests += (args!![0] as List<String>).toList()
                    null
                }
                "requestRemotePreferences" -> Bundle().apply {
                    putSerializable("map", HashMap(groupOf(args!![0] as String)) as Serializable)
                }
                "updateRemotePreferences" -> {
                    applyRemoteUpdate(args!![0] as String, args[1] as Bundle)
                    null
                }
                "listRemoteFiles" -> remoteDir.list() ?: emptyArray<String>()
                "openRemoteFile" -> ParcelFileDescriptor.open(
                    File(remoteDir, args!![0] as String),
                    ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE,
                )
                "deleteRemoteFile" -> File(remoteDir, args!![0] as String).delete()
                "hashCode" -> System.identityHashCode(binder)
                "equals" -> args!![0] === binder
                "toString" -> "FakeXposedServiceBinder"
                else -> when (method.returnType) {
                    java.lang.Boolean.TYPE -> false
                    java.lang.Integer.TYPE -> 0
                    java.lang.Long.TYPE -> 0L
                    else -> null
                }
            }
        } as IBinder
        return binder
    }

    @Suppress("UNCHECKED_CAST", "DEPRECATION")
    private fun applyRemoteUpdate(group: String, diff: Bundle) {
        val values = groupOf(group)
        if (diff.getBoolean("clear")) values.clear()
        (diff.getSerializable("delete") as? Collection<String>)?.forEach(values::remove)
        (diff.getSerializable("put") as? Map<String, Any?>)?.forEach { (key, value) ->
            if (value == null) values.remove(key) else values[key] = value
        }
    }

    private fun groupOf(group: String): ConcurrentHashMap<String, Any> =
        lsposedPreferences.getOrPut(group) { ConcurrentHashMap() }

    /** 旧核心写下的状态：主程序本地偏好和 LSPosed 远程偏好一致。 */
    private fun writeAsOldCore(block: SharedPreferences.Editor.() -> Unit) {
        prefs.edit(commit = true, action = block)
        prefs.all.forEach { (key, value) -> if (value != null) groupOf(UIConstants.PREF_NAME)[key] = value }
    }

    /**
     * 旧核心装过某个版本的插件：远程文件、安装记录都在，并记着旧核心已处理过内置包。
     * 不是真实包时写占位内容：一旦被当成插件读到，校验就会失败。
     */
    private fun seedInstalledByOldCore(versionCode: Int, realPack: Boolean = false): String {
        val name = OfficialProviderCatalog.remoteFileName(pluginId, versionCode)
        File(remoteDir, name).writeBytes(if (realPack) packBytes else "installed-$versionCode".toByteArray())
        writeAsOldCore {
            putInt(OfficialProviderCatalog.installedVersionKey(pluginId), versionCode)
            putString(OfficialProviderCatalog.installedVersionNameKey(pluginId), "old-$versionCode")
            putBoolean(OfficialProviderCatalog.enabledKey(pluginId), true)
            putString(OfficialProviderCatalog.activeFileKey(applePackage), name)
            putInt(BundledProviderInstall.SYNCED_CORE_VERSION_KEY, BuildConfig.VERSION_CODE - 1)
        }
        return name
    }

    // ---- 工具 ----

    private fun buildModuleApk(): File {
        val apk = File(workDir, "module.apk")
        ZipOutputStream(apk.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("AndroidManifest.xml"))
            zip.write(ByteArray(8))
            zip.closeEntry()
            val entry = ZipEntry(ProviderBaselinePack.assetEntry(pluginId)).apply {
                method = ZipEntry.STORED
                size = packBytes.size.toLong()
                compressedSize = packBytes.size.toLong()
                crc = CRC32().apply { update(packBytes) }.value
            }
            zip.putNextEntry(entry)
            zip.write(packBytes)
            zip.closeEntry()
        }
        return apk
    }

    private fun assertManifestDeclaresReplacedReceiver() {
        val document = javax.xml.parsers.DocumentBuilderFactory.newInstance()
            .apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(File("src/main/AndroidManifest.xml"))
        val androidNs = "http://schemas.android.com/apk/res/android"
        val receivers = document.getElementsByTagName("receiver")
        val receiver = (0 until receivers.length).map { receivers.item(it) as org.w3c.dom.Element }
            .single { it.getAttributeNS(androidNs, "name").endsWith(".provider.BundledProviderReplacedReceiver") }
        assertEquals("false", receiver.getAttributeNS(androidNs, "exported"))
        val actions = receiver.getElementsByTagName("action")
        assertEquals(
            listOf(Intent.ACTION_MY_PACKAGE_REPLACED),
            (0 until actions.length).map { (actions.item(it) as org.w3c.dom.Element).getAttributeNS(androidNs, "name") },
        )
    }

    private fun setServiceField(value: Any?) {
        RootApplication::class.java.getDeclaredField("xposedService").apply {
            isAccessible = true
            set(null, value)
        }
    }

    private fun assertSynced() {
        val synced = BundledProviderInstall.awaitSynced(TIMEOUT_MS)
        assertTrue(
            "转存没完成，日志：\n" + ShadowLog.getLogs().joinToString("\n") { "${it.tag}: ${it.msg} ${it.throwable ?: ""}" },
            synced,
        )
    }

    private fun awaitRemotePreference(key: String, expected: Any) {
        awaitTrue("远程偏好 $key=$expected，实际 ${groupOf(UIConstants.PREF_NAME)[key]}") {
            groupOf(UIConstants.PREF_NAME)[key] == expected
        }
    }

    private fun awaitLog(text: String) {
        awaitTrue("日志里没有「$text」") {
            shadowOf(Looper.getMainLooper()).idle()
            ShadowLog.getLogs().any { it.msg.contains(text) }
        }
    }

    private fun awaitTrue(message: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + TIMEOUT_MS * 1_000_000
        while (!condition()) {
            assertTrue(message, System.nanoTime() < deadline)
            Thread.sleep(POLL_MS)
        }
    }

    private fun assertDexEquals(expected: List<ByteArray>, actual: List<ByteArray>) {
        assertEquals(expected.size, actual.size)
        expected.zip(actual).forEach { (e, a) -> assertArrayEquals(e, a) }
    }

    /** 目标进程拿到的远程偏好：只读，内容是 LSPosed 当前保存的值。 */
    private class ReadOnlyPreferences(private val values: Map<String, Any>) : SharedPreferences {
        override fun getAll(): Map<String, *> = HashMap(values)
        override fun getString(key: String, defValue: String?): String? = values[key] as? String ?: defValue

        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, defValues: Set<String>?): Set<String>? =
            values[key] as? Set<String> ?: defValues
        override fun getInt(key: String, defValue: Int): Int = values[key] as? Int ?: defValue
        override fun getLong(key: String, defValue: Long): Long = values[key] as? Long ?: defValue
        override fun getFloat(key: String, defValue: Float): Float = values[key] as? Float ?: defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue
        override fun contains(key: String): Boolean = key in values
        override fun edit(): SharedPreferences.Editor = throw UnsupportedOperationException("远程偏好只读")
        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener,
        ) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener,
        ) = Unit
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
        const val POLL_MS = 20L
    }
}
