/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.update

/**
 * 应用回到前台时最近一次读到的各通道更新信息（所有来源都读成功才留）。
 * 关于页显示了「有新版本」后点版本号或立即切换就直接拿它开始下载，不再把各通道重新读一遍。
 * 只在同一个通道、[maxAgeMs] 以内有效；更新信息里包含所有包类型，切换「Debug 调试包」不用重新读。
 */
class ModuleUpdateInfoCache(
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxAgeMs: Long = MAX_AGE_MS,
) {
    class Entry(val loaded: ModuleUpdateSources.Loaded, val ageMs: Long)

    private class Stored(val channel: ModuleUpdateChannel, val loaded: ModuleUpdateSources.Loaded, val atMs: Long)

    @Volatile
    private var stored: Stored? = null

    /** 记下 [channel] 读到的更新信息；有来源读取失败时不记，之前记下的也不动。 */
    fun put(channel: ModuleUpdateChannel, loaded: ModuleUpdateSources.Loaded) {
        if (loaded.failed.isEmpty()) stored = Stored(channel, loaded, clock())
    }

    /** [channel] 还有效的更新信息；没有、通道不同或已过期时为空。 */
    fun get(channel: ModuleUpdateChannel): Entry? {
        val current = stored ?: return null
        val age = clock() - current.atMs
        return if (current.channel == channel && age in 0..maxAgeMs) Entry(current.loaded, age) else null
    }

    fun clear() {
        stored = null
    }

    companion object {
        const val MAX_AGE_MS = 30 * 60 * 1000L

        /** 前台检查和更新流程共用的那一份。 */
        val shared = ModuleUpdateInfoCache()
    }
}
