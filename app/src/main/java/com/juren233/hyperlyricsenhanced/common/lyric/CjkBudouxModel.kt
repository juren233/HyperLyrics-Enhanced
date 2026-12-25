/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.common.lyric

import android.content.Context
import com.juren233.hyperlyricsenhanced.BuildConfig
import org.tukaani.xz.XZInputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.zip.ZipFile

/**
 * 轻量纯 Kotlin BudouX 边界打分模型（零 JSON 依赖）。
 *
 * 读取纯 TSV XZ 模型 `assets/dictionary/budoux_*.xz`（行格式 `featureGroup\tngram\tweight`），
 * 派生自 Google `BudouX` (Apache License 2.0)：
 * - `budoux_zh_hans.xz`（简体中文）
 * - `budoux_zh_hant.xz`（繁体中文）
 * - `budoux_ja.xz`（日文）
 */
internal class CjkBudouxModel private constructor(
    private val uw1: Map<String, Int>,
    private val uw2: Map<String, Int>,
    private val uw3: Map<String, Int>,
    private val uw4: Map<String, Int>,
    private val uw5: Map<String, Int>,
    private val uw6: Map<String, Int>,
    private val bw1: Map<String, Int>,
    private val bw2: Map<String, Int>,
    private val bw3: Map<String, Int>,
    private val tw1: Map<String, Int>,
    private val tw2: Map<String, Int>,
    private val tw3: Map<String, Int>,
    private val tw4: Map<String, Int>,
    private val baseScore: Int,
) {
    /**
     * 计算文本每个内部边界 `i in 1 until text.length` 的 BudouX 分数（越大越倾向在此处断句）。
     * `scores[0]` 恒为 `0`。
     */
    fun boundaryScores(text: String): IntArray {
        val n = text.length
        if (n <= 1) return IntArray(n)
        val scores = IntArray(n)
        for (i in 1 until n) {
            var score = baseScore
            if (i > 2) uw1[text.substring(i - 3, i - 2)]?.let { score += it }
            if (i > 1) uw2[text.substring(i - 2, i - 1)]?.let { score += it }
            uw3[text.substring(i - 1, i)]?.let { score += it }
            uw4[text.substring(i, i + 1)]?.let { score += it }
            if (i + 1 < n) uw5[text.substring(i + 1, i + 2)]?.let { score += it }
            if (i + 2 < n) uw6[text.substring(i + 2, i + 3)]?.let { score += it }

            if (i > 1) bw1[text.substring(i - 2, i)]?.let { score += it }
            bw2[text.substring(i - 1, i + 1)]?.let { score += it }
            if (i + 1 < n) bw3[text.substring(i, i + 2)]?.let { score += it }

            if (i > 2) tw1[text.substring(i - 3, i)]?.let { score += it }
            if (i > 1) tw2[text.substring(i - 2, i + 1)]?.let { score += it }
            if (i + 1 < n) tw3[text.substring(i - 1, i + 2)]?.let { score += it }
            if (i + 2 < n) tw4[text.substring(i, i + 3)]?.let { score += it }
            scores[i] = score
        }
        return scores
    }

    companion object {
        const val ZH_HANS_ASSET_PATH = "dictionary/budoux_zh_hans.xz"
        const val ZH_HANT_ASSET_PATH = "dictionary/budoux_zh_hant.xz"
        const val JA_ASSET_PATH = "dictionary/budoux_ja.xz"

        /**
         * 离线词典与 BudouX 模型 LZMA2 解压内存上限（KiB），防止异常大字典头导致高额分配。
         */
        internal const val XZ_MEMORY_LIMIT_KIB = 4 * 1024

        /**
         * 跨进程打开模块词典/模型资产（供 [CjkBudouxModel] 与 [CjkLyricWordSegmenter] 复用）。
         * 优先级：`context.assets` → `ZipFile(moduleApkPath)` → `createPackageContext` → 本地单测候选路径。
         */
        fun openAssetStream(
            assetPath: String,
            context: Context?,
            moduleApkPath: String?,
        ): InputStream? {
            if (context != null) {
                runCatching { context.assets.open(assetPath) }.getOrNull()?.let { return it }
            }
            if (!moduleApkPath.isNullOrBlank()) {
                val zipEntryName = "assets/$assetPath"
                runCatching {
                    ZipFile(moduleApkPath).use { apk ->
                        val entry = apk.getEntry(zipEntryName)
                            ?: error("Module asset not found: $assetPath")
                        ByteArrayInputStream(apk.getInputStream(entry).use(InputStream::readBytes))
                    }
                }.getOrNull()?.let { return it }
            }
            if (context != null) {
                runCatching {
                    context.createPackageContext(
                        BuildConfig.APPLICATION_ID,
                        Context.CONTEXT_IGNORE_SECURITY,
                    ).assets.open(assetPath)
                }.getOrNull()?.let { return it }
            }
            val localCandidates = arrayOf(
                "src/main/assets/$assetPath",
                "app/src/main/assets/$assetPath",
            )
            for (candidate in localCandidates) {
                val file = File(candidate)
                if (file.isFile) {
                    return FileInputStream(file)
                }
            }
            return null
        }

        fun load(
            assetPath: String,
            context: Context?,
            moduleApkPath: String?,
        ): CjkBudouxModel? = runCatching {
            openAssetStream(assetPath, context, moduleApkPath)?.use { raw ->
                XZInputStream(raw.buffered(), XZ_MEMORY_LIMIT_KIB).bufferedReader(Charsets.UTF_8).use { reader ->
                    parseTsv(reader.lineSequence())
                }
            }
        }.getOrNull()

        internal fun parseTsv(lines: Sequence<String>): CjkBudouxModel {
            val uw1 = HashMap<String, Int>()
            val uw2 = HashMap<String, Int>()
            val uw3 = HashMap<String, Int>()
            val uw4 = HashMap<String, Int>()
            val uw5 = HashMap<String, Int>()
            val uw6 = HashMap<String, Int>()
            val bw1 = HashMap<String, Int>()
            val bw2 = HashMap<String, Int>()
            val bw3 = HashMap<String, Int>()
            val tw1 = HashMap<String, Int>()
            val tw2 = HashMap<String, Int>()
            val tw3 = HashMap<String, Int>()
            val tw4 = HashMap<String, Int>()
            var totalWeight = 0L

            for (rawLine in lines) {
                if (rawLine.isEmpty()) continue
                val t1 = rawLine.indexOf('\t')
                if (t1 <= 0) continue
                val t2 = rawLine.indexOf('\t', t1 + 1)
                if (t2 <= t1 + 1 || t2 >= rawLine.lastIndex) continue
                val group = rawLine.substring(0, t1)
                val ngram = rawLine.substring(t1 + 1, t2)
                val weight = rawLine.substring(t2 + 1).trim().toIntOrNull() ?: continue
                val target = when (group) {
                    "UW1" -> uw1
                    "UW2" -> uw2
                    "UW3" -> uw3
                    "UW4" -> uw4
                    "UW5" -> uw5
                    "UW6" -> uw6
                    "BW1" -> bw1
                    "BW2" -> bw2
                    "BW3" -> bw3
                    "TW1" -> tw1
                    "TW2" -> tw2
                    "TW3" -> tw3
                    "TW4" -> tw4
                    else -> null
                } ?: continue
                target[ngram] = weight
                totalWeight += weight
            }

            return CjkBudouxModel(
                uw1 = uw1,
                uw2 = uw2,
                uw3 = uw3,
                uw4 = uw4,
                uw5 = uw5,
                uw6 = uw6,
                bw1 = bw1,
                bw2 = bw2,
                bw3 = bw3,
                tw1 = tw1,
                tw2 = tw2,
                tw3 = tw3,
                tw4 = tw4,
                baseScore = (-(totalWeight / 2L)).toInt(),
            )
        }
    }
}
