/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/**
 * 走真实补丁还原：服务器上的文件用样本代替，只替换「下载」和「安装包签名检查」两个系统相关的口子。
 */
class ModuleUpdateEngineTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun fixture(name: String) =
        File(requireNotNull(javaClass.classLoader?.getResource("module-update/$name")).toURI())

    // 服务器上的完整包用 slim-v2 代替（装的是什么都行，只要校验对得上）。
    private val serverFull = fixture("slim-v2.apk")
    private val target = fixture("slim-v2.apk")

    private fun manifest(patchBase: File, patchName: String) = UpdateManifest(
        schema = 1, channel = "beta", tag = "v2", versionName = "2", versionCode = 2,
        variants = mapOf(
            "release" to VariantManifest(
                full = ReleaseFile("full-v2.apk", serverFull.length(), PatchBase.sha256(serverFull)),
                slim = SlimTarget(target.length(), PatchBase.sha256(target)),
                patches = listOf(
                    PatchFile(
                        1, PatchBase.sha256(patchBase), "patch.hlepatch",
                        fixture(patchName).length(), PatchBase.sha256(fixture(patchName)),
                    ),
                ),
            ),
        ),
    )

    private class FakeServer(val files: Map<String, File>) : ReleaseDownloader {
        val requested = mutableListOf<String>()
        override fun download(url: String, destination: File, expectedSize: Long, onProgress: (Long) -> Unit) {
            requested += url.substringAfterLast('/')
            val source = files[url.substringAfterLast('/')] ?: throw IOException("404 $url")
            source.copyTo(destination, overwrite = true)
            onProgress(destination.length())
        }
    }

    private fun prepare(installed: File, patchName: String, server: FakeServer, verifier: ApkVerifier = ApkVerifier { _, _ -> true }): PreparedUpdate {
        val m = manifest(installed, patchName)
        val plan = ModuleUpdatePlanner.plan(m, ModuleBuildVariant.RELEASE, PatchBase.sha256(installed))!!
        assertTrue(plan is ModuleUpdatePlan.Patch)
        return ModuleUpdateEngine(server, verifier).prepare(plan, installed, tmp.newFolder())
    }

    @Test
    fun `installed full package is updated through the patch`() {
        val server = FakeServer(mapOf("patch.hlepatch" to fixture("full-v1-to-slim-v2.hlepatch"), "full-v2.apk" to serverFull))
        val result = prepare(fixture("full-v1.apk"), "full-v1-to-slim-v2.hlepatch", server) as PreparedUpdate.Ready
        assertTrue(result.usedPatch)
        assertArrayEquals(target.readBytes(), result.apk.readBytes())
        assertEquals(listOf("patch.hlepatch"), server.requested)
    }

    @Test
    fun `installed slim package is updated through the patch`() {
        val server = FakeServer(mapOf("patch.hlepatch" to fixture("slim-v1-to-slim-v2.hlepatch")))
        val result = prepare(fixture("slim-v1.apk"), "slim-v1-to-slim-v2.hlepatch", server) as PreparedUpdate.Ready
        assertTrue(result.usedPatch)
        assertArrayEquals(target.readBytes(), result.apk.readBytes())
    }

    @Test
    fun `patch with an oversized dictionary falls back to the full package`() {
        val server = FakeServer(mapOf("patch.hlepatch" to fixture("slim-v1-to-slim-v2-64m-dict.hlepatch"), "full-v2.apk" to serverFull))
        val result = prepare(fixture("slim-v1.apk"), "slim-v1-to-slim-v2-64m-dict.hlepatch", server) as PreparedUpdate.Ready
        assertFalse(result.usedPatch)
        assertArrayEquals(serverFull.readBytes(), result.apk.readBytes())
    }

    @Test
    fun `corrupted patch download falls back to the full package`() {
        val bad = tmp.newFile("bad.hlepatch").apply { writeBytes(ByteArray(100)) }
        val server = FakeServer(mapOf("patch.hlepatch" to bad, "full-v2.apk" to serverFull))
        val result = prepare(fixture("slim-v1.apk"), "slim-v1-to-slim-v2.hlepatch", server) as PreparedUpdate.Ready
        assertFalse(result.usedPatch)
        assertArrayEquals(serverFull.readBytes(), result.apk.readBytes())
        assertEquals(listOf("patch.hlepatch", "full-v2.apk"), server.requested)
    }

    @Test
    fun `missing patch on the server falls back to the full package`() {
        val server = FakeServer(mapOf("full-v2.apk" to serverFull))
        val result = prepare(fixture("slim-v1.apk"), "slim-v1-to-slim-v2.hlepatch", server) as PreparedUpdate.Ready
        assertFalse(result.usedPatch)
    }

    @Test
    fun `patched apk failing the signature check falls back to the full package`() {
        val server = FakeServer(mapOf("patch.hlepatch" to fixture("slim-v1-to-slim-v2.hlepatch"), "full-v2.apk" to serverFull))
        var calls = 0
        val result = prepare(fixture("slim-v1.apk"), "slim-v1-to-slim-v2.hlepatch", server, ApkVerifier { _, _ -> ++calls > 1 })
        assertFalse((result as PreparedUpdate.Ready).usedPatch)
        assertEquals(2, calls)
    }

    @Test
    fun `nothing is installed when the full package is also wrong`() {
        val wrongFull = tmp.newFile("wrong.apk").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val server = FakeServer(mapOf("full-v2.apk" to wrongFull))
        val result = prepare(fixture("slim-v1.apk"), "slim-v1-to-slim-v2.hlepatch", server)
        assertTrue(result is PreparedUpdate.Failed)
    }

    @Test
    fun `manifest without a patch for the installed version downloads the full package`() {
        // 旧 Canary 的构建产物过期后，CI 不再给那个版本出补丁。
        val installed = fixture("slim-v1.apk")
        val m = manifest(fixture("full-v1.apk"), "full-v1-to-slim-v2.hlepatch")
        val plan = ModuleUpdatePlanner.plan(m, ModuleBuildVariant.RELEASE, PatchBase.sha256(installed))!!
        assertTrue(plan is ModuleUpdatePlan.Full)
        val server = FakeServer(mapOf("full-v2.apk" to serverFull))
        val result = ModuleUpdateEngine(server, ApkVerifier { _, _ -> true })
            .prepare(plan, installed, tmp.newFolder()) as PreparedUpdate.Ready
        assertFalse(result.usedPatch)
        assertEquals(listOf("full-v2.apk"), server.requested)
        assertArrayEquals(serverFull.readBytes(), result.apk.readBytes())
    }

    @Test
    fun `root install streams the apk into pm install`() {
        val apk = fixture("slim-v2.apk")
        var seenCommand = ""
        var seenBytes = ByteArray(0)
        val installer = RootPackageInstaller { command, stdin ->
            seenCommand = command
            seenBytes = stdin!!.readBytes()
            RootCommandRunner.Result(0, "Success\n")
        }
        assertTrue(installer.install(apk))
        assertEquals("pm install -r -S ${apk.length()}", seenCommand)
        assertArrayEquals(apk.readBytes(), seenBytes)
        assertFalse(RootPackageInstaller { _, _ -> RootCommandRunner.Result(1, "Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE]") }.install(apk))
        assertFalse(RootPackageInstaller { _, _ -> RootCommandRunner.Result(0, "") }.install(apk))
    }
}
