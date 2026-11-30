/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.provider

import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
import android.os.ParcelFileDescriptor
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.common.PrefsBridge
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.root.RootApplication
import io.github.libxposed.service.XposedService
import java.io.File
import java.io.Serializable
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * 内置 Apple Music 插件转存为已安装插件。
 *
 * 用构建任务取来的真实内置包（app/src/main/assets/providers/applemusic.hlp，已签名）放进一个
 * 模拟模块 APK 的 zip，经 [BundledProviderInstall.sync] → [OfficialProviderInstaller.install]
 * 的真实路径写进一个以目录充当 LSPosed 远程文件的 Xposed 服务，检查转存后的远程文件、
 * 验签缓存与安装记录和用户从插件目录添加的插件一致。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class BundledProviderInstallTest {

    private val pluginId = OfficialProviderCatalog.APPLE_MUSIC_PLUGIN_ID
    private val applePackage = OfficialProviderCatalog.APPLE_MUSIC_PACKAGE_NAME

    private lateinit var context: Context
    private lateinit var prefs: SharedPreferences
    private lateinit var workDir: File
    private lateinit var remoteDir: File
    private lateinit var packBytes: ByteArray
    private var bundledVersion = 0
    private lateinit var bundledVersionName: String

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        prefs = context.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit(commit = true) { clear() }
        PrefsBridge.init(context)

        val asset = File("src/main/assets/providers/applemusic.hlp")
        assertTrue(
            "缺少内置包 ${asset.absolutePath}：先跑 prepareAppleMusicBaselinePack（preBuild 会带上）",
            asset.isFile,
        )
        packBytes = asset.readBytes()
        val manifest = requireNotNull(ProviderPackVerifier.readManifest(packBytes.inputStream()))
        bundledVersion = manifest.versionCode
        bundledVersionName = manifest.versionName

        workDir = Files.createTempDirectory("bundled-provider").toFile()
        remoteDir = File(workDir, "remote").apply { mkdirs() }
        setService(fakeService())
    }

    @After
    fun tearDown() {
        setService(null)
        workDir.deleteRecursively()
    }

    // ---- 场景 ----

    @Test
    fun 首次安装_没装过插件时把内置包转存成和手动添加一样的已安装插件() {
        val apk = moduleApk(withBundledPack = true)

        val result = BundledProviderInstall.sync(context, apk.path)

        assertEquals(BundledProviderInstall.Result.SYNCED, result)
        val remoteName = OfficialProviderCatalog.remoteFileName(pluginId, bundledVersion)
        assertArrayEquals(packBytes, File(remoteDir, remoteName).readBytes())
        assertEquals(bundledVersion, prefs.getInt(OfficialProviderCatalog.installedVersionKey(pluginId), 0))
        assertEquals(bundledVersionName, prefs.getString(OfficialProviderCatalog.installedVersionNameKey(pluginId), null))
        assertTrue(prefs.getBoolean(OfficialProviderCatalog.enabledKey(pluginId), false))
        assertFalse(prefs.getBoolean(OfficialProviderCatalog.removedKey(pluginId), true))
        assertEquals(0, prefs.getInt(OfficialProviderCatalog.previousVersionKey(pluginId), -1))
        assertEquals(remoteName, prefs.getString(OfficialProviderCatalog.activeFileKey(applePackage), null))
        assertTrue(
            prefs.getString(OfficialProviderCatalog.VERIFIED_PACK_CACHE_KEY, null).orEmpty().contains(remoteName),
        )
        assertEquals(BuildConfig.VERSION_CODE, prefs.getInt(BundledProviderInstall.SYNCED_CORE_VERSION_KEY, 0))
        // 插件页读已安装插件的同一条路径能读回并校验通过：不会被当成需要修复。
        val installed = OfficialProviderInstaller.readInstalledManifest(context, pluginId, bundledVersion)
        assertNotNull(installed)
        assertEquals(bundledVersion, installed!!.versionCode)
    }

    @Test
    fun 升级_内置版本比已装的新时安装内置包并把原版本留作上一版() {
        val oldVersion = bundledVersion - 1
        val oldName = seedInstalled(oldVersion)

        val result = BundledProviderInstall.sync(context, moduleApk(withBundledPack = true).path)

        assertEquals(BundledProviderInstall.Result.SYNCED, result)
        val newName = OfficialProviderCatalog.remoteFileName(pluginId, bundledVersion)
        assertArrayEquals(packBytes, File(remoteDir, newName).readBytes())
        assertTrue("上一版文件要留着给崩溃回退用", File(remoteDir, oldName).isFile)
        assertEquals(bundledVersion, prefs.getInt(OfficialProviderCatalog.installedVersionKey(pluginId), 0))
        assertEquals(oldVersion, prefs.getInt(OfficialProviderCatalog.previousVersionKey(pluginId), 0))
        assertEquals(newName, prefs.getString(OfficialProviderCatalog.activeFileKey(applePackage), null))
    }

    @Test
    fun 已装版本比内置的新时不覆盖() {
        val newerVersion = bundledVersion + 1
        val newerName = seedInstalled(newerVersion)
        val filesBefore = remoteDir.list()!!.toSet()

        val result = BundledProviderInstall.sync(context, moduleApk(withBundledPack = true).path)

        assertEquals(BundledProviderInstall.Result.SYNCED, result)
        assertEquals(filesBefore, remoteDir.list()!!.toSet())
        assertEquals(newerVersion, prefs.getInt(OfficialProviderCatalog.installedVersionKey(pluginId), 0))
        assertEquals(newerName, prefs.getString(OfficialProviderCatalog.activeFileKey(applePackage), null))
    }

    @Test
    fun 已装版本和内置相同时不重复安装() {
        val sameName = seedInstalled(bundledVersion)
        val sameBytes = File(remoteDir, sameName).readBytes()

        val result = BundledProviderInstall.sync(context, moduleApk(withBundledPack = true).path)

        assertEquals(BundledProviderInstall.Result.SYNCED, result)
        assertArrayEquals(sameBytes, File(remoteDir, sameName).readBytes())
        assertEquals("seed", prefs.getString(OfficialProviderCatalog.installedVersionNameKey(pluginId), null))
    }

    @Test
    fun 用户删除过的插件不装回() {
        prefs.edit(commit = true) {
            putBoolean(OfficialProviderCatalog.removedKey(pluginId), true)
            putBoolean(OfficialProviderCatalog.enabledKey(pluginId), false)
        }

        val result = BundledProviderInstall.sync(context, moduleApk(withBundledPack = true).path)

        assertEquals(BundledProviderInstall.Result.SYNCED, result)
        assertTrue(remoteDir.list()!!.isEmpty())
        assertEquals(0, prefs.getInt(OfficialProviderCatalog.installedVersionKey(pluginId), 0))
        assertTrue(prefs.getBoolean(OfficialProviderCatalog.removedKey(pluginId), false))
        assertFalse(prefs.getBoolean(OfficialProviderCatalog.enabledKey(pluginId), true))
    }

    @Test
    fun 用户关掉过的插件转存后仍然是关的() {
        prefs.edit(commit = true) { putBoolean(OfficialProviderCatalog.enabledKey(pluginId), false) }

        BundledProviderInstall.sync(context, moduleApk(withBundledPack = true).path)

        assertEquals(bundledVersion, prefs.getInt(OfficialProviderCatalog.installedVersionKey(pluginId), 0))
        assertFalse(prefs.getBoolean(OfficialProviderCatalog.enabledKey(pluginId), true))
    }

    @Test
    fun 服务未就绪时不转存也不记完成_服务就绪后补转存() {
        setService(null)
        val apk = moduleApk(withBundledPack = true)

        assertEquals(BundledProviderInstall.Result.SERVICE_UNAVAILABLE, BundledProviderInstall.sync(context, apk.path))
        assertEquals(0, prefs.getInt(OfficialProviderCatalog.installedVersionKey(pluginId), 0))
        assertEquals(0, prefs.getInt(BundledProviderInstall.SYNCED_CORE_VERSION_KEY, 0))
        assertFalse(context.filesDir.list().orEmpty().any { it.startsWith("hle-provider-") })

        setService(fakeService())
        assertEquals(BundledProviderInstall.Result.SYNCED, BundledProviderInstall.sync(context, apk.path))
        assertEquals(bundledVersion, prefs.getInt(OfficialProviderCatalog.installedVersionKey(pluginId), 0))
    }

    @Test
    fun 安装记录引用的同名文件内容不同时仍拒绝() {
        val name = OfficialProviderCatalog.remoteFileName(pluginId, bundledVersion)
        File(remoteDir, name).writeBytes("tampered".toByteArray())
        prefs.edit(commit = true) {
            putInt(OfficialProviderCatalog.installedVersionKey(pluginId), bundledVersion)
        }

        val error = runCatching {
            OfficialProviderInstaller.install(context, packBytes, requireRemoteFile = true)
        }.exceptionOrNull()

        assertEquals("同一 Provider 版本对应了不同内容", error?.message)
        assertArrayEquals("tampered".toByteArray(), File(remoteDir, name).readBytes())
    }

    /** 写入中断留下未被安装记录引用的残缺文件：失败不记完成，下次转存删掉残缺文件重写。 */
    @Test
    fun 写远程文件失败时不记完成_下次再试() {
        setService(fakeService(failWrites = true))
        val apk = moduleApk(withBundledPack = true)

        assertEquals(BundledProviderInstall.Result.FAILED, BundledProviderInstall.sync(context, apk.path))
        assertEquals(0, prefs.getInt(OfficialProviderCatalog.installedVersionKey(pluginId), 0))
        assertEquals(0, prefs.getInt(BundledProviderInstall.SYNCED_CORE_VERSION_KEY, 0))

        val remoteName = OfficialProviderCatalog.remoteFileName(pluginId, bundledVersion)
        assertTrue("失败的写入留下了同名残缺文件", File(remoteDir, remoteName).isFile)

        setService(fakeService())
        assertEquals(BundledProviderInstall.Result.SYNCED, BundledProviderInstall.sync(context, apk.path))
        assertEquals(bundledVersion, prefs.getInt(OfficialProviderCatalog.installedVersionKey(pluginId), 0))
        assertArrayEquals(packBytes, File(remoteDir, remoteName).readBytes())
    }

    @Test
    fun 同一核心版本只处理一次_之后不再读APK() {
        assertEquals(
            BundledProviderInstall.Result.SYNCED,
            BundledProviderInstall.sync(context, moduleApk(withBundledPack = true).path),
        )

        val missingApk = File(workDir, "gone.apk").path
        assertEquals(BundledProviderInstall.Result.ALREADY_SYNCED, BundledProviderInstall.sync(context, missingApk))
        assertTrue(BundledProviderInstall.awaitSynced(timeoutMs = 0))
    }

    @Test
    fun 记录的是旧核心版本时重新检查() {
        seedInstalled(bundledVersion - 1)
        prefs.edit(commit = true) {
            putInt(BundledProviderInstall.SYNCED_CORE_VERSION_KEY, BuildConfig.VERSION_CODE - 1)
        }

        assertEquals(
            BundledProviderInstall.Result.SYNCED,
            BundledProviderInstall.sync(context, moduleApk(withBundledPack = true).path),
        )
        assertEquals(bundledVersion, prefs.getInt(OfficialProviderCatalog.installedVersionKey(pluginId), 0))
    }

    @Test
    fun APK里没有内置包时什么都不做() {
        val result = BundledProviderInstall.sync(context, moduleApk(withBundledPack = false).path)

        assertEquals(BundledProviderInstall.Result.SYNCED, result)
        assertTrue(remoteDir.list()!!.isEmpty())
        assertEquals(0, prefs.getInt(OfficialProviderCatalog.installedVersionKey(pluginId), 0))
    }

    // ---- 过渡规则：转存完成前内置比已装新就先加载内置（目标进程读的是同一组偏好） ----

    private fun preferBundled(apkPath: String, onBundledRead: () -> Unit = {}): Boolean =
        BundledProviderInstall.preferBundledBeforeSync(
            syncedCoreVersionCode = prefs.getInt(BundledProviderInstall.SYNCED_CORE_VERSION_KEY, 0),
            coreVersionCode = BuildConfig.VERSION_CODE,
            installedVersionCode = prefs.getInt(OfficialProviderCatalog.installedVersionKey(pluginId), 0),
            removedByUser = prefs.getBoolean(OfficialProviderCatalog.removedKey(pluginId), false),
            bundledVersionCode = {
                onBundledRead()
                ProviderBaselinePack.manifest(apkPath, pluginId)?.versionCode ?: 0
            },
        )

    @Test
    fun 升级后转存完成前_内置比已装新时先加载内置() {
        seedInstalled(bundledVersion - 1)
        prefs.edit(commit = true) {
            putInt(BundledProviderInstall.SYNCED_CORE_VERSION_KEY, BuildConfig.VERSION_CODE - 1)
        }

        assertTrue(preferBundled(moduleApk(withBundledPack = true).path))
    }

    @Test
    fun 转存完成后不再读APK_改用已安装插件() {
        seedInstalled(bundledVersion - 1)
        val apk = moduleApk(withBundledPack = true)
        assertTrue(preferBundled(apk.path))

        assertEquals(BundledProviderInstall.Result.SYNCED, BundledProviderInstall.sync(context, apk.path))

        var bundledReads = 0
        assertFalse(preferBundled(apk.path) { bundledReads++ })
        assertEquals(0, bundledReads)
        assertEquals(bundledVersion, prefs.getInt(OfficialProviderCatalog.installedVersionKey(pluginId), 0))
    }

    @Test
    fun 转存完成前_已装版本不低于内置时照旧用已装的() {
        val apk = moduleApk(withBundledPack = true)
        seedInstalled(bundledVersion)
        assertFalse(preferBundled(apk.path))

        seedInstalled(bundledVersion + 1)
        assertFalse(preferBundled(apk.path))
    }

    @Test
    fun 用户删过插件时过渡规则不加载内置包() {
        seedInstalled(bundledVersion - 1)
        prefs.edit(commit = true) { putBoolean(OfficialProviderCatalog.removedKey(pluginId), true) }
        var bundledReads = 0

        assertFalse(preferBundled(moduleApk(withBundledPack = true).path) { bundledReads++ })
        assertEquals(0, bundledReads)
    }

    @Test
    fun 转存完成前_APK里没有内置包时用已装的() {
        seedInstalled(bundledVersion - 1)

        assertFalse(preferBundled(moduleApk(withBundledPack = false).path))
    }

    @Test
    fun 目标进程兜底_只在没被移除且内置版本不是坏版本时读APK() {
        assertTrue(BundledProviderInstall.fallbackAllowed(false, bundledVersion, emptySet()))
        assertFalse(BundledProviderInstall.fallbackAllowed(true, bundledVersion, emptySet()))
        assertFalse(BundledProviderInstall.fallbackAllowed(false, bundledVersion, setOf(bundledVersion)))
        assertTrue(BundledProviderInstall.fallbackAllowed(false, bundledVersion, setOf(bundledVersion - 1)))
        assertFalse(BundledProviderInstall.fallbackAllowed(false, 0, emptySet()))
    }

    // ---- 工具 ----

    /** 模拟 module APK：内置包按 noCompress 原样存放在 assets/providers/。 */
    private fun moduleApk(withBundledPack: Boolean): File {
        val apk = File(workDir, "module-${System.nanoTime()}.apk")
        ZipOutputStream(apk.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("AndroidManifest.xml"))
            zip.write(ByteArray(8))
            zip.closeEntry()
            if (withBundledPack) {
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
        }
        return apk
    }

    /** 之前从插件目录装过某个版本：远程文件与安装记录都在。 */
    private fun seedInstalled(versionCode: Int): String {
        val name = OfficialProviderCatalog.remoteFileName(pluginId, versionCode)
        File(remoteDir, name).writeBytes("installed-$versionCode".toByteArray())
        prefs.edit(commit = true) {
            putInt(OfficialProviderCatalog.installedVersionKey(pluginId), versionCode)
            putString(OfficialProviderCatalog.installedVersionNameKey(pluginId), "seed")
            putBoolean(OfficialProviderCatalog.enabledKey(pluginId), true)
            putString(OfficialProviderCatalog.activeFileKey(applePackage), name)
        }
        return name
    }

    private fun setService(service: XposedService?) {
        RootApplication::class.java.getDeclaredField("xposedService").apply {
            isAccessible = true
            set(null, service)
        }
    }

    /**
     * LSPosed 远程文件与远程偏好的替身：文件落在 [remoteDir]，偏好只收不发。
     * IXposedService 只在运行时类路径上（libxposed interface 是 service 的传递依赖），用动态代理实现。
     */
    private fun fakeService(failWrites: Boolean = false): XposedService {
        val binderClass = Class.forName("io.github.libxposed.service.IXposedService")
        val binder = Proxy.newProxyInstance(binderClass.classLoader, arrayOf(binderClass)) { _, method, args ->
            when (method.name) {
                "getApiVersion" -> binderClass.getField("API_102").getInt(null)
                "getScope" -> emptyList<String>()
                "requestRemotePreferences" ->
                    Bundle().apply { putSerializable("map", HashMap<String, Any>() as Serializable) }
                "listRemoteFiles" -> remoteDir.list() ?: emptyArray<String>()
                "openRemoteFile" -> openRemote(args!![0] as String, failWrites)
                "deleteRemoteFile" -> File(remoteDir, args!![0] as String).delete()
                "asBinder" -> null
                else -> when (method.returnType) {
                    java.lang.Boolean.TYPE -> false
                    java.lang.Integer.TYPE -> 0
                    java.lang.Long.TYPE -> 0L
                    else -> null
                }
            }
        }
        return XposedService::class.java.getDeclaredConstructor(binderClass)
            .apply { isAccessible = true }
            .newInstance(binder)
    }

    private fun openRemote(path: String, failWrites: Boolean): ParcelFileDescriptor {
        val file = File(remoteDir, path)
        if (failWrites && !file.exists()) {
            // 写入中断：留下空文件，交给安装器的是只读描述符，写入失败。文件本身保持可写，
            // 下次服务正常时能照常读写（不改文件权限：非 root 环境下只读文件打不开读写模式）。
            file.writeBytes(ByteArray(0))
            return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        }
        return ParcelFileDescriptor.open(
            file,
            ParcelFileDescriptor.MODE_READ_WRITE or ParcelFileDescriptor.MODE_CREATE,
        )
    }
}
