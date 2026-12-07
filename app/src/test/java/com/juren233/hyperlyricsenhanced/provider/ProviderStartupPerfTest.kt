/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.provider

import android.content.Context
import android.os.Bundle
import android.os.IBinder
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.common.IslandAlbumCoverWhitelist
import com.juren233.hyperlyricsenhanced.provider.auto.OfficialProviderAutoUpdater
import com.juren233.hyperlyricsenhanced.root.RootApplication
import io.github.libxposed.service.XposedServiceHelper
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], application = RootApplication::class)
class ProviderStartupPerfTest {

    private lateinit var context: Context
    private val tempFiles = mutableListOf<File>()

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        RootApplication.setXposedServiceForTest(null)
    }

    @After
    fun tearDown() {
        RootApplication.setXposedServiceForTest(null)
        OfficialProviderScopeManager.onServiceDied()
        tempFiles.forEach { it.delete() }
        tempFiles.clear()
    }

    private fun createTempZip(withBundledPlugin: Boolean, pluginId: String = "applemusic"): File {
        val file = File.createTempFile("hle_pack_", ".apk", context.cacheDir).also { tempFiles += it }
        ZipOutputStream(FileOutputStream(file)).use { apk ->
            if (withBundledPlugin) {
                val manifest = ProviderPackManifest(
                    schemaVersion = 1,
                    pluginApiVersion = OfficialProviderCatalog.PLUGIN_API_VERSION,
                    pluginId = pluginId,
                    displayName = "Apple Music",
                    versionName = "1.0.99",
                    versionCode = 99,
                    minCoreVersionCode = BuildConfig.VERSION_CODE,
                    entryClass = "com.example.Entry",
                    providerPackageName = "com.example.provider",
                    targetPackages = listOf(OfficialProviderCatalog.APPLE_MUSIC_PACKAGE_NAME),
                    classesSha256 = "0".repeat(64),
                )
                val hlpBytes = ByteArrayOutputStream().use { baos ->
                    ZipOutputStream(baos).use { hlp ->
                        hlp.putNextEntry(ZipEntry("manifest.json"))
                        hlp.write(Json.encodeToString(manifest).toByteArray(Charsets.UTF_8))
                        hlp.closeEntry()
                    }
                    baos.toByteArray()
                }
                apk.putNextEntry(ZipEntry(ProviderBaselinePack.assetEntry(pluginId)))
                apk.write(hlpBytes)
                apk.closeEntry()
            } else {
                apk.putNextEntry(ZipEntry("AndroidManifest.xml"))
                apk.write(byteArrayOf(0))
                apk.closeEntry()
            }
        }
        return file
    }

    @Test
    fun providerBaselinePackManifestCachesBothPresentAndSlimNullWithoutReReadingDisk() {
        val fullApk = createTempZip(withBundledPlugin = true)
        val firstManifest = ProviderBaselinePack.manifest(fullApk.absolutePath, "applemusic")
        assertNotNull(firstManifest)
        assertEquals(99, firstManifest!!.versionCode)

        assertTrue(fullApk.delete())
        val cachedManifest = ProviderBaselinePack.manifest(fullApk.absolutePath, "applemusic")
        assertSame(firstManifest, cachedManifest)
        val cachedSnapshot = ProviderBaselinePack.snapshot(fullApk.absolutePath, "applemusic", checkArchive = true)
        assertTrue(cachedSnapshot.present)
        assertSame(firstManifest, cachedSnapshot.manifest)

        val slimApk = createTempZip(withBundledPlugin = false)
        assertNull(ProviderBaselinePack.manifest(slimApk.absolutePath, "applemusic"))
        val overwritten = createTempZip(withBundledPlugin = true)
        overwritten.copyTo(slimApk, overwrite = true)
        assertNull(
            "瘦包 manifest() 返回 null 也应该按路径+版本缓存",
            ProviderBaselinePack.manifest(slimApk.absolutePath, "applemusic"),
        )
        val slimSnap = ProviderBaselinePack.snapshot(slimApk.absolutePath, "applemusic", checkArchive = true)
        assertFalse(slimSnap.present)
    }

    @Test
    fun autoUpdaterSkipsModuleScopeQueryWhenNoTargetAppInstalled() = runBlocking {
        val catalogEntry = ProviderCatalogEntry(
            id = "applemusic",
            displayName = "Apple Music",
            targetPackages = listOf(OfficialProviderCatalog.APPLE_MUSIC_PACKAGE_NAME),
            available = true,
        )
        val release = ProviderCatalogRelease(
            versionCode = 99,
            versionName = "1.0.99",
            assetUrl = "https://example.com/applemusic.hlp",
            sha256 = "0".repeat(64),
        )
        val items = listOf(
            OfficialProviderItem(
                catalog = catalogEntry,
                installedVersionCode = 0,
                installedVersionName = null,
                enabled = true,
                selectedRelease = release,
            ),
        )
        val slimApk = createTempZip(withBundledPlugin = false)
        val scopeCalls = AtomicInteger(0)

        val skippedPlan = OfficialProviderAutoUpdater.plan(
            items = items,
            moduleApkPath = slimApk.absolutePath,
            removedByUser = { false },
            hasInstalledTarget = { false },
            moduleScope = {
                scopeCalls.incrementAndGet()
                setOf(OfficialProviderCatalog.APPLE_MUSIC_PACKAGE_NAME)
            },
        )
        assertEquals(0, scopeCalls.get())
        assertFalse(skippedPlan.hasUpdates)

        val activePlan = OfficialProviderAutoUpdater.plan(
            items = items,
            moduleApkPath = slimApk.absolutePath,
            removedByUser = { false },
            hasInstalledTarget = { true },
            moduleScope = {
                scopeCalls.incrementAndGet()
                setOf(OfficialProviderCatalog.APPLE_MUSIC_PACKAGE_NAME)
            },
        )
        assertEquals(1, scopeCalls.get())
        assertTrue(activePlan.hasUpdates)
        assertEquals("applemusic", activePlan.pendingIds())
    }

    @Test
    fun awaitXposedServiceWakesImmediatelyUponBind() = runBlocking {
        val binder = serviceBinder()
        val waiter = async {
            RootApplication.awaitXposedService(timeoutMs = 5_000L)
        }
        delay(20)
        XposedServiceHelper::class.java.getDeclaredMethod("onBinderReceived", IBinder::class.java)
            .apply { isAccessible = true }
            .invoke(null, binder)
        val startMs = System.currentTimeMillis()
        val service = waiter.await()
        val elapsedMs = System.currentTimeMillis() - startMs
        assertNotNull(service)
        assertTrue("StateFlow 唤醒应立即完成，实际耗时 ${elapsedMs}ms", elapsedMs < 200L)
    }

    @Test
    fun islandAlbumCoverWhitelistIsEnabledMatchesEffectiveEnabledPackages() {
        val supported = setOf("com.a", "com.b")
        val enabled = setOf("com.a", "com.custom")
        val seen = setOf("com.a")
        val universe = listOf("com.a", "com.b", "com.custom", "com.extra", "")
        val referenceSet = IslandAlbumCoverWhitelist.effectiveEnabledPackages(
            stored = enabled,
            seenCatalog = seen,
            supportedPackages = supported,
        )
        for (pkg in universe) {
            assertEquals(
                "pkg=$pkg 不一致",
                pkg in referenceSet,
                IslandAlbumCoverWhitelist.isEnabled(
                    enabledPackages = enabled,
                    seenCatalog = seen,
                    packageName = pkg,
                    supportedPackages = supported,
                ),
            )
        }
        val disabledSeen = setOf("com.a", "com.b")
        val ref2 = IslandAlbumCoverWhitelist.effectiveEnabledPackages(
            stored = enabled,
            seenCatalog = disabledSeen,
            supportedPackages = supported,
        )
        for (pkg in universe) {
            assertEquals(
                pkg in ref2,
                IslandAlbumCoverWhitelist.isEnabled(
                    enabledPackages = enabled,
                    seenCatalog = disabledSeen,
                    packageName = pkg,
                    supportedPackages = supported,
                ),
            )
        }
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
                "getScope" -> emptyList<String>()
                "requestRemotePreferences" -> Bundle().apply {
                    putSerializable("map", HashMap<String, Any>())
                }
                "hashCode" -> System.identityHashCode(binder)
                "equals" -> args!![0] === binder
                "toString" -> "FakeXposedBinder"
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
}
