/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

import com.juren233.hyperlyricsenhanced.update.ModulePatch.toHex
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * 补丁底包：已安装 APK 的原始字节，后面接上「压缩存放的 classes*.dex」按文件名排序
 * 解压后的内容。瘦包的 dex 本来就不压缩，底包就是 APK 本身，不需要额外落盘。
 *
 * 与 scripts/module_update.py 的 patch_base 一一对应。
 */
object PatchBase {

    private val DEX_NAME = Regex("^classes\\d*\\.dex$")

    /** 需要追加到底包后面的 dex 条目名，按名排序。 */
    fun compressedDexEntries(apk: File): List<String> =
        ZipFile(apk).use { zip ->
            zip.entries().asSequence()
                .filter { DEX_NAME.matches(it.name) && it.method != ZipEntry.STORED }
                .map { it.name }
                .sorted()
                .toList()
        }

    /**
     * 准备底包文件。APK 里没有压缩的 dex 时直接返回 [apk]，否则在 [workDir] 写出拼接后的底包。
     */
    fun prepare(apk: File, workDir: File): File {
        val entries = compressedDexEntries(apk)
        if (entries.isEmpty()) return apk
        workDir.mkdirs()
        val base = File(workDir, "patch-base.bin")
        BufferedOutputStream(FileOutputStream(base)).use { out ->
            FileInputStream(apk).use { it.copyTo(out) }
            ZipFile(apk).use { zip ->
                entries.forEach { name -> zip.getInputStream(zip.getEntry(name)).use { it.copyTo(out) } }
            }
        }
        return base
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().toHex()
    }
}
