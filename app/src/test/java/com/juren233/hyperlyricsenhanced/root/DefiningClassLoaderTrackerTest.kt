/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.ref.Reference
import java.lang.ref.WeakReference
import java.net.URLClassLoader

class DefiningClassLoaderTrackerFixture

class DefiningClassLoaderTrackerTest {
    private val fixtureName = DefiningClassLoaderTrackerFixture::class.java.name
    private val testLoader = DefiningClassLoaderTrackerFixture::class.java.classLoader!!

    @Test fun `child loaders that delegate to the same defining loader are recorded once`() {
        val tracker = DefiningClassLoaderTracker(fixtureName)
        val children = List(5) { URLClassLoader(emptyArray(), testLoader) }

        children.forEach { child ->
            assertSame(DefiningClassLoaderTrackerFixture::class.java, tracker.resolve(child))
        }

        assertEquals(listOf(testLoader), tracker.snapshot())
        assertEquals(listOf(DefiningClassLoaderTrackerFixture::class.java), tracker.knownClasses())
    }

    @Test fun `loaders that cannot see the target class are not recorded`() {
        val tracker = DefiningClassLoaderTracker("com.example.DoesNotExist")

        assertNull(tracker.resolve(URLClassLoader(emptyArray(), testLoader)))
        assertTrue(tracker.snapshot().isEmpty())
    }

    @Test fun `tracked defining loader is released once nothing else references it`() {
        val tracker = DefiningClassLoaderTracker(fixtureName)
        var isolated: ClassLoader? = isolatedLoader()
        val loaderRef = WeakReference(isolated)
        assertSame(isolated, tracker.resolve(isolated!!)!!.classLoader)
        assertEquals(1, tracker.snapshot().size)
        // 断言完之前 loader 还得活着，否则 GC 可能提前回收，上面就数到 0。
        Reference.reachabilityFence(isolated)
        isolated = null

        repeat(50) {
            if (loaderRef.get() == null) return@repeat
            System.gc()
            @Suppress("UNUSED_VARIABLE") val pressure = ByteArray(1 shl 20)
            Thread.sleep(10)
        }

        assertNull("tracker must not keep the defining loader alive", loaderRef.get())
        assertTrue(tracker.snapshot().isEmpty())
    }

    @Test fun `clear drops every record`() {
        val tracker = DefiningClassLoaderTracker(fixtureName)
        tracker.resolve(testLoader)

        tracker.clear()

        assertTrue(tracker.snapshot().isEmpty())
    }

    @Test fun `snapshot copes with a weak key collected between size and iteration`() {
        // WeakHashMap 的 key 被回收后，size 还没来得及减、迭代器已经跳过它：size 说有 1 个，迭代器一个也给不出。
        val collectedMidway = object : AbstractCollection<ClassLoader>() {
            override val size = 1
            override fun iterator(): Iterator<ClassLoader> = emptyList<ClassLoader>().iterator()
        }

        assertEquals(emptyList<ClassLoader>(), DefiningClassLoaderTracker.copyLiveKeys(collectedMidway))
    }

    /** 不委托给测试 loader 的独立 loader，自己定义 fixture 类。 */
    private fun isolatedLoader(): ClassLoader {
        val location = DefiningClassLoaderTrackerFixture::class.java.protectionDomain.codeSource.location
        return URLClassLoader(arrayOf(location), null)
    }
}
