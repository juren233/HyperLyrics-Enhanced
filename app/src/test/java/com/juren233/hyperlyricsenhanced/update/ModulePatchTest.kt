/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.tukaani.xz.MemoryLimitException
import java.io.File
import java.io.IOException

/**
 * 样本由 .github/scripts/test_module_update.py --fixtures 生成：
 * full-v1 是带内置插件、dex 压缩的完整包，slim-v1/slim-v2 是对应瘦包，
 * 两个补丁都还原出 slim-v2。
 */
class ModulePatchTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun fixture(name: String): File {
        val url = requireNotNull(javaClass.classLoader?.getResource("module-update/$name")) { name }
        return File(url.toURI())
    }

    private val target get() = fixture("slim-v2.apk")

    @Test
    fun `full package base appends its compressed dex in name order`() {
        val full = fixture("full-v1.apk")
        assertEquals(listOf("classes.dex", "classes2.dex"), PatchBase.compressedDexEntries(full))
        val base = PatchBase.prepare(full, tmp.newFolder())
        val dex = java.util.zip.ZipFile(full).use { zip ->
            listOf("classes.dex", "classes2.dex").flatMap { zip.getInputStream(zip.getEntry(it)).readBytes().toList() }
        }
        assertArrayEquals(full.readBytes() + dex.toByteArray(), base.readBytes())
    }

    @Test
    fun `slim package is its own base`() {
        val slim = fixture("slim-v1.apk")
        assertEquals(emptyList<String>(), PatchBase.compressedDexEntries(slim))
        assertSame(slim, PatchBase.prepare(slim, tmp.newFolder()))
    }

    @Test
    fun `patch from installed full package restores the slim target byte for byte`() {
        val base = PatchBase.prepare(fixture("full-v1.apk"), tmp.newFolder())
        val out = tmp.newFile("out.apk")
        val sha = ModulePatch.apply(base, fixture("full-v1-to-slim-v2.hlepatch"), out)
        assertArrayEquals(target.readBytes(), out.readBytes())
        assertEquals(PatchBase.sha256(target), sha)
    }

    @Test
    fun `patch from installed slim package restores the slim target byte for byte`() {
        val out = tmp.newFile("out.apk")
        val sha = ModulePatch.apply(fixture("slim-v1.apk"), fixture("slim-v1-to-slim-v2.hlepatch"), out)
        assertArrayEquals(target.readBytes(), out.readBytes())
        assertEquals(PatchBase.sha256(target), sha)
    }

    @Test
    fun `wrong base yields a different hash instead of the target`() {
        val out = tmp.newFile("out.apk")
        val sha = ModulePatch.apply(fixture("full-v1.apk"), fixture("slim-v1-to-slim-v2.hlepatch"), out)
        assert(sha != PatchBase.sha256(target))
    }

    @Test
    fun `corrupted or foreign patch files are rejected`() {
        val good = fixture("slim-v1-to-slim-v2.hlepatch").readBytes()
        val notPatch = tmp.newFile("a.hlepatch").apply { writeBytes(fixture("slim-v1.apk").readBytes()) }
        val truncated = tmp.newFile("b.hlepatch").apply { writeBytes(good.copyOf(good.size / 2)) }
        val flipped = tmp.newFile("c.hlepatch").apply {
            writeBytes(good.copyOf().also { it[60] = (it[60].toInt() xor 0xFF).toByte() })
        }
        for (patch in listOf(notPatch, truncated, flipped)) {
            assertThrows(IOException::class.java) {
                ModulePatch.apply(fixture("slim-v1.apk"), patch, tmp.newFile())
            }
        }
    }

    @Test
    fun `patch whose dictionary needs more memory than the limit is rejected`() {
        // 同一补丁按 xz 默认的 64 MiB 字典压缩：三段同时解压要近 200 MiB，手机上会内存不足。
        assertThrows(MemoryLimitException::class.java) {
            ModulePatch.apply(fixture("slim-v1.apk"), fixture("slim-v1-to-slim-v2-64m-dict.hlepatch"), tmp.newFile())
        }
    }

    @Test
    fun `sign magnitude int64 decoding matches bsdiff`() {
        fun enc(v: Long): ByteArray {
            val mag = kotlin.math.abs(v)
            return ByteArray(8) { i -> ((mag ushr (8 * i)) and 0xFF).toByte() }
                .also { if (v < 0) it[7] = (it[7].toInt() or 0x80).toByte() }
        }
        for (v in listOf(0L, 1L, -1L, 255L, -70_000L, 1L shl 40, -(1L shl 55))) {
            assertEquals(v, ModulePatch.decodeInt64(enc(v), 0))
        }
    }
}
