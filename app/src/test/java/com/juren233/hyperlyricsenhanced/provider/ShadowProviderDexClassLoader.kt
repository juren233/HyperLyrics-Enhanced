/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.provider

import dalvik.system.BaseDexClassLoader
import java.nio.ByteBuffer
import java.util.concurrent.CopyOnWriteArrayList
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

/**
 * JVM 上没法执行 dex：插件包的 dex 交给 InMemoryDexClassLoader 时记下实际收到的 dex 字节，
 * 再把插件入口类换成 [RecordingProviderPlugin]，让运行时后面的「取 INSTANCE → install(host)」照常走完。
 */
@Implements(BaseDexClassLoader::class)
class ShadowProviderDexClassLoader {

    @Implementation
    protected fun __constructor__(
        dexFiles: Array<ByteBuffer>,
        @Suppress("UNUSED_PARAMETER") librarySearchPath: String?,
        @Suppress("UNUSED_PARAMETER") parent: ClassLoader?,
    ) {
        loadedDexFiles += dexFiles.map { buffer ->
            val copy = buffer.duplicate()
            ByteArray(copy.remaining()).also(copy::get)
        }
    }

    @Implementation
    protected fun findClass(name: String): Class<*> {
        if (name.startsWith(PLUGIN_PACKAGE_PREFIX)) return RecordingProviderPlugin::class.java
        throw ClassNotFoundException(name)
    }

    companion object {
        private const val PLUGIN_PACKAGE_PREFIX = "com.juren233.hle.providers."

        /** 每次建插件类加载器时收到的 dex（按加载先后）。 */
        val loadedDexFiles: MutableList<List<ByteArray>> = CopyOnWriteArrayList()

        fun reset() {
            loadedDexFiles.clear()
            RecordingProviderPlugin.installedVersionCodes.clear()
        }
    }
}

/** 代替插件入口类：记下宿主交给插件的版本号。 */
object RecordingProviderPlugin : OfficialProviderPlugin {
    val installedVersionCodes: MutableList<Int> = CopyOnWriteArrayList()

    override fun install(host: OfficialProviderHost) {
        installedVersionCodes += host.pluginVersionCode
    }
}
