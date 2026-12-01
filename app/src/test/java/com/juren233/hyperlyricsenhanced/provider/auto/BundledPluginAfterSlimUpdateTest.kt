/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.provider.auto

import com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderItem
import com.juren233.hyperlyricsenhanced.provider.ProviderBaselinePack
import com.juren233.hyperlyricsenhanced.provider.ProviderCatalogEntry
import com.juren233.hyperlyricsenhanced.provider.ProviderCatalogRelease
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 应用内更新装的是瘦包：和完整包一样的模块，只是不带内置的 Apple Music 插件包。
 * 完整包装好后由 BundledProviderInstall 把内置包转存为已安装插件；瘦包里没有这个包，
 * 所以模块更新后的插件检查从插件目录补装，条件是用户没删过，并且模块的 LSPosed
 * 作用域里启用了 Apple Music；作用域读不到时这一轮不装。
 */
class BundledPluginAfterSlimUpdateTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val appleMusic = OfficialProviderCatalog.APPLE_MUSIC_PLUGIN_ID
    private val packBytes by lazy {
        val asset = File("src/main/assets/providers/applemusic.hlp")
        assertTrue("缺少内置包 ${asset.absolutePath}：先跑 prepareAppleMusicBaselinePack", asset.isFile)
        asset.readBytes()
    }

    private fun moduleApk(name: String, withBundledPlugin: Boolean): String {
        val apk = tmp.newFile(name)
        ZipOutputStream(apk.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("AndroidManifest.xml"))
            zip.write(ByteArray(8))
            zip.closeEntry()
            if (withBundledPlugin) {
                val bytes = packBytes
                zip.putNextEntry(
                    ZipEntry(ProviderBaselinePack.assetEntry(appleMusic)).apply {
                        method = ZipEntry.STORED
                        size = bytes.size.toLong()
                        compressedSize = bytes.size.toLong()
                        crc = CRC32().apply { update(bytes) }.value
                    },
                )
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return apk.path
    }

    private fun targetPackage(id: String) =
        if (id == appleMusic) OfficialProviderCatalog.APPLE_MUSIC_PACKAGE_NAME else "pkg.$id"

    private fun item(id: String, installedVersionCode: Int, release: Int, enabled: Boolean = true) =
        OfficialProviderItem(
            catalog = ProviderCatalogEntry(id = id, displayName = id, targetPackages = listOf(targetPackage(id)), available = true),
            installedVersionCode = installedVersionCode,
            installedVersionName = null,
            enabled = enabled,
            selectedRelease = ProviderCatalogRelease(
                versionCode = release,
                versionName = "1.0.$release",
                assetUrl = "https://github.com/juren233/HLE-Providers/releases/download/$id-v1.0.$release/$id-1.0.$release.hlp",
                sha256 = "0".repeat(64),
            ),
        )

    private fun pendingIds(plan: OfficialProviderAutoUpdater.Plan) = plan.pendingIds().split(", ").filter { it.isNotEmpty() }

    private val appleMusicScope = setOf(OfficialProviderCatalog.APPLE_MUSIC_PACKAGE_NAME, "com.android.systemui")
    private val neverInstalled = listOf(item(appleMusic, installedVersionCode = 0, release = 45))

    private suspend fun planFor(
        items: List<OfficialProviderItem>,
        apk: String,
        removed: (String) -> Boolean = { false },
        scope: Set<String>?,
    ) = OfficialProviderAutoUpdater.plan(items, apk, removed) { scope }

    @Test
    fun `slim update installs the never installed Apple Music plugin when its app is in the module scope`() = runTest {
        val plan = planFor(neverInstalled, moduleApk("slim.apk", withBundledPlugin = false), scope = appleMusicScope)
        assertEquals(listOf(appleMusic), pendingIds(plan))
    }

    @Test
    fun `slim update leaves the plugin alone when Apple Music is not in the module scope`() = runTest {
        val plan = planFor(
            neverInstalled,
            moduleApk("slim.apk", withBundledPlugin = false),
            scope = setOf("com.android.systemui", "com.tencent.qqmusic"),
        )
        assertEquals(emptyList<String>(), pendingIds(plan))
    }

    @Test
    fun `slim update leaves the plugin alone when the module scope cannot be read`() = runTest {
        // 服务没绑上或读取失败时作用域是 null：这一轮不装，下一轮再查。
        val plan = planFor(neverInstalled, moduleApk("slim.apk", withBundledPlugin = false), scope = null)
        assertEquals(emptyList<String>(), pendingIds(plan))
    }

    @Test
    fun `plugin the user removed is not installed back even with Apple Music in the scope`() = runTest {
        // 删除插件不会把 Apple Music 移出作用域，所以删除标记必须先挡住。
        val plan = planFor(
            neverInstalled,
            moduleApk("slim.apk", withBundledPlugin = false),
            removed = { it == appleMusic },
            scope = appleMusicScope,
        )
        assertEquals(emptyList<String>(), pendingIds(plan))
    }

    @Test
    fun `full package leaves the never installed plugin to the bundled transfer`() = runTest {
        val plan = planFor(neverInstalled, moduleApk("full.apk", withBundledPlugin = true), scope = appleMusicScope)
        assertEquals(emptyList<String>(), pendingIds(plan))
    }

    @Test
    fun `scope is only read when a bundled plugin is actually missing`() = runTest {
        // 没有要补装的插件时不读作用域，后台检查不必等服务绑定。
        var scopeReads = 0
        val items = listOf(item(appleMusic, installedVersionCode = 44, release = 45))
        val plan = OfficialProviderAutoUpdater.plan(items, moduleApk("slim.apk", withBundledPlugin = false), { false }) {
            scopeReads++
            appleMusicScope
        }
        assertEquals(listOf(appleMusic), pendingIds(plan))
        assertEquals(0, scopeReads)
    }

    @Test
    fun `other plugins the user never installed stay uninstalled`() = runTest {
        val items = listOf(
            item("qqmusic", installedVersionCode = 0, release = 40),
            item(appleMusic, installedVersionCode = 44, release = 45),
        )
        val plan = planFor(
            items,
            moduleApk("slim.apk", withBundledPlugin = false),
            scope = appleMusicScope + "pkg.qqmusic",
        )
        // Apple Music 已装，只按普通更新处理；没装过的 QQ 音乐插件不动。
        assertEquals(listOf(appleMusic), pendingIds(plan))
    }

    @Test
    fun `module scope is null when the service is not bound`() {
        assertNull(OfficialProviderAutoUpdater.moduleScopeOf(null))
    }

    @Test
    fun `module scope is null when reading it from LSPosed fails`() {
        assertNull(OfficialProviderAutoUpdater.moduleScopeOf { throw IllegalStateException("binder died") })
    }

    @Test
    fun `module scope is the list LSPosed reports`() {
        val scope = OfficialProviderAutoUpdater.moduleScopeOf { listOf(OfficialProviderCatalog.APPLE_MUSIC_PACKAGE_NAME) }
        assertEquals(setOf(OfficialProviderCatalog.APPLE_MUSIC_PACKAGE_NAME), scope)
    }
}
