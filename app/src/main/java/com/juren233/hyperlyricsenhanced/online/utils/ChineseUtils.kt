package com.juren233.hyperlyricsenhanced.online.utils

import android.content.Context
import com.juren233.hyperlyricsenhanced.BuildConfig
import com.juren233.hyperlyricsenhanced.utils.LogManager
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.zip.ZipFile

/**
 * 极轻量级繁简转换工具（仅支持 繁体 -> 简体）
 * 基于正向最大匹配算法，避免了引入完整 opencc4j 导致的体积暴增
 */
object ChineseUtils {
    private const val DISPLAY_CACHE_MAX_SIZE = 512
    private val WHITESPACE_REGEX = Regex("\\s+")

    private class Dictionary(
        val phraseMap: Map<String, String>,
        val charMap: Map<Char, Char>,
        val maxPhraseLength: Int,
    )

    @Volatile
    private var dictionary: Dictionary? = null

    @Volatile
    private var moduleApkPath: String? = null

    @Volatile
    private var runtimeContext: Context? = null

    fun setRuntimeContext(context: Context?) {
        runtimeContext = context?.applicationContext ?: context
    }

    private val cacheLock = Any()
    private val conversionCache = object : LinkedHashMap<String, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
            size > DISPLAY_CACHE_MAX_SIZE
    }

    fun setModuleApkPath(path: String?) {
        if (path.isNullOrBlank()) return
        synchronized(this) {
            if (moduleApkPath == path && dictionary != null) return
            moduleApkPath = path
            dictionary = null
        }
        clearConversionCache()
    }

    /** 在后台线程预加载繁简转换词典，避免首次渲染在主线程触发 I/O。 */
    fun warmUp(context: Context) {
        ensureLoaded(context)
    }

    internal fun containsHan(text: String): Boolean {
        var index = 0
        while (index < text.length) {
            val codePoint = Character.codePointAt(text, index)
            if (Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.HAN) {
                return true
            }
            index += Character.charCount(codePoint)
        }
        return false
    }

    internal fun setTestDictionary(
        phrases: Map<String, String>,
        chars: Map<Char, Char>,
    ) {
        val maxLen = phrases.keys.maxOfOrNull(String::length)?.coerceAtLeast(1) ?: 1
        synchronized(this) {
            dictionary = Dictionary(
                phraseMap = phrases.toMap(),
                charMap = chars.toMap(),
                maxPhraseLength = maxLen,
            )
        }
        clearConversionCache()
    }

    internal fun clearTestDictionary() {
        synchronized(this) {
            dictionary = null
        }
        clearConversionCache()
    }

    private fun clearConversionCache() {
        synchronized(cacheLock) {
            conversionCache.clear()
        }
    }

    private fun ensureLoaded(context: Context): Dictionary {
        dictionary?.let { return it }
        synchronized(this) {
            dictionary?.let { return it }
            val phraseMap = HashMap<String, String>()
            val charMap = HashMap<Char, Char>()
            var maxPhraseLength = 1
            try {
                // 加载词组映射 (TSPhrases.txt)
                openDictionary(context, "dictionary/TSPhrases.txt").bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        val parts = line.trim().split(WHITESPACE_REGEX)
                        if (parts.size >= 2) {
                            val key = parts[0]
                            val value = parts[1]
                            phraseMap[key] = value
                            if (key.length > maxPhraseLength) {
                                maxPhraseLength = key.length
                            }
                        }
                    }
                }

                // 加载单字映射 (TSCharacters.txt)
                openDictionary(context, "dictionary/TSCharacters.txt").bufferedReader().useLines { lines ->
                    lines.forEach { line ->
                        val parts = line.trim().split(WHITESPACE_REGEX)
                        if (parts.size >= 2) {
                            val key = parts[0]
                            val value = parts[1]
                            if (key.isNotEmpty() && value.isNotEmpty()) {
                                charMap[key[0]] = value[0]
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                LogManager.e("ChineseUtils", "字典加载失败", e)
            }
            return Dictionary(phraseMap, charMap, maxPhraseLength).also {
                dictionary = it
            }
        }
    }

    private fun openDictionary(context: Context, path: String): InputStream {
        runCatching { context.assets.open(path) }.getOrNull()?.let { return it }
        moduleApkPath?.let { apkPath ->
            runCatching {
                ZipFile(apkPath).use { apk ->
                    val entry = apk.getEntry("assets/$path")
                        ?: error("Module asset not found: $path")
                    ByteArrayInputStream(apk.getInputStream(entry).use(InputStream::readBytes))
                }
            }.getOrNull()?.let { return it }
        }
        return context.createPackageContext(
            BuildConfig.APPLICATION_ID,
            Context.CONTEXT_IGNORE_SECURITY
        ).assets.open(path)
    }

    /**
     * 将繁体中文转换为简体中文 (附带基于上下文词组的转换纠正)
     */
    fun toSimplified(text: String): String {
        val context = runtimeContext ?: return text
        return toSimplified(context, text)
    }

    /**
     * 将繁体中文转换为简体中文 (附带基于上下文词组的转换纠正)
     */
    fun toSimplified(context: Context, text: String): String {
        if (text.isEmpty() || !containsHan(text)) return text
        synchronized(cacheLock) {
            conversionCache[text]?.let { return it }
        }
        val loaded = ensureLoaded(context)
        val converted = convertWithDictionary(loaded, text)
        synchronized(cacheLock) {
            conversionCache[text] = converted
        }
        return converted
    }

    private fun convertWithDictionary(loaded: Dictionary, text: String): String {
        val result = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            var matched = false
            // 基于长度的词组最长正向匹配
            for (len in loaded.maxPhraseLength downTo 2) {
                if (i + len <= text.length) {
                    val sub = text.substring(i, i + len)
                    val mapped = loaded.phraseMap[sub]
                    if (mapped != null) {
                        result.append(mapped)
                        i += len
                        matched = true
                        break
                    }
                }
            }
            // 未命中词组，查单字映射，再查不到保留原字
            if (!matched) {
                val c = text[i]
                result.append(loaded.charMap[c] ?: c)
                i++
            }
        }
        return result.toString()
    }
}
