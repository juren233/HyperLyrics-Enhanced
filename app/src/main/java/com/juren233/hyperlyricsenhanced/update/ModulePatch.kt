/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

import org.tukaani.xz.XZInputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.security.DigestOutputStream
import java.security.MessageDigest

/**
 * 还原 HLEBSDF1 增量补丁（由 scripts/module_update.py 生成）。
 *
 * 格式：8 字节魔数 "HLEBSDF1"，三个小端 int64（控制块压缩长度、差异块压缩长度、
 * 新文件长度），随后依次是 xz 压缩的控制块、差异块、追加块。控制块是 BSDIFF40
 * 的符号-数值 int64 三元组。
 *
 * 底包整体映射到内存，三个块边读边解压，输出边写边算 SHA-256，
 * 69 MB 的 Debug 包也不需要整包读进内存。
 */
object ModulePatch {

    private val MAGIC = "HLEBSDF1".toByteArray(Charsets.US_ASCII)
    private const val HEADER_SIZE = 32
    private const val BUFFER_SIZE = 64 * 1024

    /**
     * 三段同时解压，每段的字典缓冲区不超过这个上限（KiB）。CI 生成补丁时字典封顶 8 MiB，
     * 与 module_update.py 的 XZ_MEMORY_LIMIT 一致；更大的字典直接拒收，改下完整包。
     */
    internal const val XZ_MEMORY_LIMIT_KIB = 9 * 1024

    data class Header(val controlLength: Long, val diffLength: Long, val newSize: Long)

    class PatchFormatException(message: String) : IOException(message)

    fun readHeader(patch: File): Header {
        DataInputStream(FileInputStream(patch)).use { input ->
            val raw = ByteArray(HEADER_SIZE)
            try {
                input.readFully(raw)
            } catch (_: EOFException) {
                throw PatchFormatException("补丁文件过短")
            }
            if (!raw.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) {
                throw PatchFormatException("不是 HLEBSDF1 补丁")
            }
            val buffer = ByteBuffer.wrap(raw, MAGIC.size, HEADER_SIZE - MAGIC.size).order(ByteOrder.LITTLE_ENDIAN)
            val header = Header(buffer.long, buffer.long, buffer.long)
            val bodySize = patch.length() - HEADER_SIZE
            if (header.controlLength < 0 || header.diffLength < 0 || header.newSize < 0 ||
                header.controlLength + header.diffLength > bodySize
            ) {
                throw PatchFormatException("补丁头长度不合法")
            }
            return header
        }
    }

    /**
     * 用 [base] 还原 [patch]，写到 [output]，返回输出文件的 SHA-256（小写十六进制）。
     */
    fun apply(base: File, patch: File, output: File): String {
        val header = readHeader(patch)
        if (base.length() > Int.MAX_VALUE) throw PatchFormatException("底包过大")
        val digest = MessageDigest.getInstance("SHA-256")
        RandomAccessFile(base, "r").use { baseFile ->
            val old = baseFile.channel.map(FileChannel.MapMode.READ_ONLY, 0, baseFile.length())
            val oldSize = baseFile.length()
            openBlock(patch, HEADER_SIZE.toLong()).use { control ->
                openBlock(patch, HEADER_SIZE + header.controlLength).use { diff ->
                    openBlock(patch, HEADER_SIZE + header.controlLength + header.diffLength).use { extra ->
                        DigestOutputStream(BufferedOutputStream(FileOutputStream(output), BUFFER_SIZE), digest).use { out ->
                            restore(old, oldSize, header.newSize, control, diff, extra, out)
                        }
                    }
                }
            }
        }
        return digest.digest().toHex()
    }

    private fun restore(
        old: ByteBuffer,
        oldSize: Long,
        newSize: Long,
        control: InputStream,
        diff: InputStream,
        extra: InputStream,
        out: java.io.OutputStream,
    ) {
        val triple = ByteArray(24)
        val chunk = ByteArray(BUFFER_SIZE)
        var oldPos = 0L
        var newPos = 0L
        while (newPos < newSize) {
            if (!readFully(control, triple)) throw PatchFormatException("控制块提前结束")
            val add = decodeInt64(triple, 0)
            val copy = decodeInt64(triple, 8)
            val seek = decodeInt64(triple, 16)
            if (add < 0 || copy < 0 || newPos + add + copy > newSize) {
                throw PatchFormatException("控制块数据不合法")
            }
            var remaining = add
            while (remaining > 0) {
                val n = minOf(remaining, chunk.size.toLong()).toInt()
                if (!readFully(diff, chunk, n)) throw PatchFormatException("差异块提前结束")
                for (i in 0 until n) {
                    val pos = oldPos + i
                    if (pos in 0 until oldSize) {
                        chunk[i] = (chunk[i] + old.get(pos.toInt())).toByte()
                    }
                }
                out.write(chunk, 0, n)
                oldPos += n
                remaining -= n
            }
            newPos += add
            remaining = copy
            while (remaining > 0) {
                val n = minOf(remaining, chunk.size.toLong()).toInt()
                if (!readFully(extra, chunk, n)) throw PatchFormatException("追加块提前结束")
                out.write(chunk, 0, n)
                remaining -= n
            }
            newPos += copy
            oldPos += seek
        }
    }

    private fun openBlock(patch: File, offset: Long): InputStream {
        val file = FileInputStream(patch)
        try {
            file.channel.position(offset)
            return XZInputStream(BufferedInputStream(file, BUFFER_SIZE), XZ_MEMORY_LIMIT_KIB)
        } catch (error: IOException) {
            file.close()
            throw error
        }
    }

    private fun readFully(input: InputStream, buffer: ByteArray, length: Int = buffer.size): Boolean {
        var read = 0
        while (read < length) {
            val n = input.read(buffer, read, length - read)
            if (n < 0) return false
            read += n
        }
        return true
    }

    /** BSDIFF40 的符号-数值编码：最高位是符号，其余 63 位是绝对值。 */
    internal fun decodeInt64(bytes: ByteArray, offset: Int): Long {
        var value = 0L
        for (i in 6 downTo 0) {
            value = (value shl 8) or (bytes[offset + i].toLong() and 0xFF)
        }
        val top = bytes[offset + 7].toInt() and 0xFF
        value = value or ((top and 0x7F).toLong() shl 56)
        return if (top and 0x80 != 0) -value else value
    }

    internal fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
