/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.island

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Looper
import androidx.core.content.edit
import androidx.core.graphics.createBitmap
import com.juren233.hyperlyricsenhanced.common.LogLevelPolicy
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.root.reload.SystemUiHookLifetime
import com.juren233.hyperlyricsenhanced.root.utils.HookLogger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLog
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IslandCoverSourceLogoPerfTest {

    private lateinit var context: Context
    private lateinit var originalAppDrawables: IslandCoverSourceLogo.AppDrawables

    @Before
    fun setUp() {
        SystemUiHookLifetime.retired = false
        originalAppDrawables = IslandCoverSourceLogo.appDrawables
        IslandCoverSourceLogo.cleanup()
        IslandReflect.clear()
        ShadowLog.clear()
        context = RuntimeEnvironment.getApplication()
        HookLogger.setLogPrefsForTest(null)
    }

    @After
    fun tearDown() {
        IslandCoverSourceLogo.cleanup()
        IslandCoverSourceLogo.appDrawables = originalAppDrawables
        IslandReflect.clear()
        SystemUiHookLifetime.retired = false
        HookLogger.setLogPrefsForTest(null)
        ShadowLog.clear()
    }

    private open class BaseData(
        @Suppress("unused") val packageName: String,
    )

    private class ChildData(
        packageName: String,
        @Suppress("unused") val appIcon: Icon?,
    ) : BaseData(packageName)

    private class VectorLikeDrawable(
        private val width: Int,
        private val height: Int,
        private val color: Int,
    ) : Drawable() {
        override fun getIntrinsicWidth(): Int = width
        override fun getIntrinsicHeight(): Int = height
        override fun draw(canvas: Canvas) {
            val b = bounds
            val paint = android.graphics.Paint().apply { this.color = this@VectorLikeDrawable.color }
            canvas.drawRect(b.left + 8f, b.top + 8f, b.right - 8f, b.bottom - 8f, paint)
        }
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Suppress("DEPRECATION")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    @Test
    fun hookLoggerDLazyDoesNotEvaluateOrLogInNormalMode() {
        val prefs = context.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit(commit = true) {
            putInt(UIConstants.KEY_LOG_LEVEL, LogLevelPolicy.LEVEL_NORMAL)
            putString(UIConstants.KEY_LOG_LEVEL_BUILD_KIND, LogLevelPolicy.BUILD_KIND_DEBUG)
        }
        HookLogger.setLogPrefsForTest(prefs)

        var evaluated = false
        HookLogger.dLazy("TestLogoTag") {
            evaluated = true
            "不应求值的日志"
        }
        assertFalse(evaluated)
        assertTrue(ShadowLog.getLogs().none { it.msg.contains("TestLogoTag") })

        prefs.edit(commit = true) {
            putInt(UIConstants.KEY_LOG_LEVEL, LogLevelPolicy.LEVEL_DEBUG)
        }
        HookLogger.dLazy("TestLogoTag") {
            evaluated = true
            "调试模式日志"
        }
        assertTrue(evaluated)
        assertTrue(ShadowLog.getLogs().any { it.msg.contains("[TestLogoTag] 调试模式日志") })
    }

    @Test
    fun islandReflectDeclaredFieldCachesHitsSuperclassAndMisses() {
        val pkgField1 = IslandReflect.declaredField(ChildData::class.java, "packageName")
        val pkgField2 = IslandReflect.declaredField(ChildData::class.java, "packageName")
        assertNotNull(pkgField1)
        assertSame(pkgField1, pkgField2)

        val iconField1 = IslandReflect.declaredField(ChildData::class.java, "appIcon")
        val iconField2 = IslandReflect.declaredField(ChildData::class.java, "appIcon")
        assertNotNull(iconField1)
        assertSame(iconField1, iconField2)

        assertNull(IslandReflect.declaredField(ChildData::class.java, "nonExistentField"))
        assertNull(IslandReflect.declaredField(ChildData::class.java, "nonExistentField"))

        IslandReflect.clear()
        val afterClear = IslandReflect.declaredField(ChildData::class.java, "packageName")
        assertNotNull(afterClear)
    }

    @Test
    fun rasterizeCapsOversizedDrawablesAndPreservesExternalBitmap() {
        val hugeVector = VectorLikeDrawable(512, 256, Color.WHITE)
        val trimmedVector = IslandCoverSourceLogo.trimToVisible(hugeVector)!!
        try {
            assertTrue(maxOf(trimmedVector.width, trimmedVector.height) <= 192)
        } finally {
            trimmedVector.recycle()
        }

        val hugeBitmap = createBitmap(480, 480).apply { eraseColor(Color.WHITE) }
        val trimmedExternal = IslandCoverSourceLogo.trimToVisible(BitmapDrawable(context.resources, hugeBitmap))!!
        try {
            assertFalse(hugeBitmap.isRecycled)
            assertEquals(192, maxOf(trimmedExternal.width, trimmedExternal.height))
        } finally {
            trimmedExternal.recycle()
            hugeBitmap.recycle()
        }

        // 小图 BitmapDrawable：裁边后低于 MIN_TRIMMED_SIZE(96) 时仍然按原规则放大到 96
        val tinyBitmap = createBitmap(24, 24).apply { eraseColor(Color.WHITE) }
        val trimmedTiny = IslandCoverSourceLogo.trimToVisible(BitmapDrawable(context.resources, tinyBitmap))!!
        try {
            assertEquals(96, maxOf(trimmedTiny.width, trimmedTiny.height))
        } finally {
            trimmedTiny.recycle()
            tinyBitmap.recycle()
        }
    }

    private fun referenceIsSilhouette(pixels: IntArray): Boolean {
        val counts = HashMap<Int, Int>()
        var visible = 0
        for (pixel in pixels) {
            if (pixel ushr 24 < 0x80) continue
            visible++
            val bucket = (pixel ushr 3) and 0x1F1F1F
            counts[bucket] = (counts[bucket] ?: 0) + 1
        }
        if (visible == 0) return false
        val dominant = counts.values.maxOrNull() ?: 0
        return dominant >= visible * 0.95f
    }

    @Test
    fun isSilhouetteIntArrayBucketMatchesHashMapReference() {
        val cases = listOf(
            IntArray(100) { Color.TRANSPARENT },
            IntArray(100) { idx ->
                when {
                    idx < 20 -> Color.TRANSPARENT
                    idx == 20 -> Color.argb(255, 252, 252, 252)
                    else -> Color.WHITE
                }
            },
            IntArray(100) { idx -> if (idx < 94) Color.WHITE else Color.RED },
            IntArray(100) { idx -> if (idx < 96) Color.WHITE else Color.RED },
            IntArray(200 * 200) { idx ->
                if (idx % 10 == 0) Color.BLUE else Color.WHITE
            },
        )
        for ((index, pixels) in cases.withIndex()) {
            assertEquals(
                "case $index 不一致",
                referenceIsSilhouette(pixels),
                IslandCoverSourceLogo.isSilhouette(pixels),
            )
        }
    }

    @Test
    fun cachedLogosUsesIconContentIdentityForResourceAndUri() {
        val calls = AtomicInteger(0)
        IslandCoverSourceLogo.appDrawables = object : IslandCoverSourceLogo.AppDrawables {
            override fun named(context: Context, packageName: String, name: String): Drawable? = null
            override fun launcherMonochrome(context: Context, packageName: String): Drawable {
                calls.incrementAndGet()
                val bmp = createBitmap(100, 100).apply { eraseColor(Color.WHITE) }
                return BitmapDrawable(context.resources, bmp)
            }
        }
        val pkg = "com.example.identity.player"

        val iconA1 = Icon.createWithResource("com.example.fake", 1001)
        val iconA2 = Icon.createWithResource("com.example.fake", 1001)
        assertNotSame(iconA1, iconA2)

        IslandCoverSourceLogo.record(ChildData(pkg, iconA1))
        assertNotNull(IslandCoverSourceLogo.resolve(context, pkg))
        assertEquals(1, calls.get())

        IslandCoverSourceLogo.record(ChildData(pkg, iconA2))
        assertNotNull(IslandCoverSourceLogo.resolve(context, pkg))
        assertEquals("同资源身份的新 Icon 实例应命中缓存", 1, calls.get())

        val iconB = Icon.createWithResource("com.example.fake", 1002)
        IslandCoverSourceLogo.record(ChildData(pkg, iconB))
        assertNotNull(IslandCoverSourceLogo.resolve(context, pkg))
        assertEquals(2, calls.get())

        val uri1 = Icon.createWithContentUri(Uri.parse("content://example.provider/logo/9"))
        val uri2 = Icon.createWithContentUri(Uri.parse("content://example.provider/logo/9"))
        assertNotSame(uri1, uri2)
        IslandCoverSourceLogo.record(ChildData(pkg, uri1))
        IslandCoverSourceLogo.resolve(context, pkg)
        assertEquals(3, calls.get())

        IslandCoverSourceLogo.record(ChildData(pkg, uri2))
        IslandCoverSourceLogo.resolve(context, pkg)
        assertEquals("同 URI 的新 Icon 实例应命中缓存", 3, calls.get())

        val rawBmp = createBitmap(20, 20).apply { eraseColor(Color.WHITE) }
        val bmpIcon1 = Icon.createWithBitmap(rawBmp)
        val bmpIcon2 = Icon.createWithBitmap(rawBmp)
        assertTrue(IslandCoverSourceLogo.iconIdentityOf(bmpIcon1) == IslandCoverSourceLogo.iconIdentityOf(bmpIcon1))
        assertFalse(IslandCoverSourceLogo.iconIdentityOf(bmpIcon1) == IslandCoverSourceLogo.iconIdentityOf(bmpIcon2))
        rawBmp.recycle()
    }

    @Test
    fun concurrentResolveRunsFindAppLogoOnlyOnceAndResolveAsyncPostsToMain() {
        val lookupCount = AtomicInteger(0)
        IslandCoverSourceLogo.appDrawables = object : IslandCoverSourceLogo.AppDrawables {
            override fun named(context: Context, packageName: String, name: String): Drawable? = null
            override fun launcherMonochrome(context: Context, packageName: String): Drawable {
                Thread.sleep(40)
                lookupCount.incrementAndGet()
                val bmp = createBitmap(100, 100).apply { eraseColor(Color.WHITE) }
                return BitmapDrawable(context.resources, bmp)
            }
        }
        val pkg = "com.example.concurrent.player"
        val barrier = CyclicBarrier(2)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val f1 = pool.submit<IslandCoverSourceLogo.Resolved?> {
                barrier.await(5, TimeUnit.SECONDS)
                IslandCoverSourceLogo.resolve(context, pkg)
            }
            val f2 = pool.submit<IslandCoverSourceLogo.Resolved?> {
                barrier.await(5, TimeUnit.SECONDS)
                IslandCoverSourceLogo.resolve(context, pkg)
            }
            assertNotNull(f1.get(5, TimeUnit.SECONDS))
            assertNotNull(f2.get(5, TimeUnit.SECONDS))
            assertEquals("并发请求同一未缓存包名应只算一次", 1, lookupCount.get())
        } finally {
            pool.shutdownNow()
        }

        IslandCoverSourceLogo.cleanup()
        lookupCount.set(0)
        val worker = Executors.newSingleThreadExecutor()
        IslandCoverSourceLogo.backgroundExecutor = worker
        try {
            val pkgAsync = "com.example.async.player"
            val callbackLatch = CountDownLatch(1)
            var resolvedAsync: IslandCoverSourceLogo.Resolved? = null
            var callbackOnMain = false
            IslandCoverSourceLogo.resolveAsync(context, pkgAsync) {
                resolvedAsync = it
                callbackOnMain = Looper.myLooper() == Looper.getMainLooper()
                callbackLatch.countDown()
            }
            val deadline = System.currentTimeMillis() + 5000L
            while (callbackLatch.count > 0 && System.currentTimeMillis() < deadline) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
                Thread.sleep(10)
            }
            assertEquals(0L, callbackLatch.count)
            assertTrue(callbackOnMain)
            assertNotNull(resolvedAsync)
            assertEquals(1, lookupCount.get())

            var syncHit: IslandCoverSourceLogo.Resolved? = null
            IslandCoverSourceLogo.resolveAsync(context, pkgAsync) { syncHit = it }
            assertNotNull(syncHit)
            assertEquals(1, lookupCount.get())
        } finally {
            worker.shutdownNow()
        }
    }

    @Test
    fun appLogoDrawableCachesLinearGradientAndBitmapAcrossDraws() {
        val whiteSquare = VectorLikeDrawable(128, 128, Color.WHITE)
        val drawable = IslandCoverSourceLogo.AppLogoDrawable(whiteSquare)
        drawable.gradientColors = intArrayOf(Color.RED, Color.BLUE)
        drawable.setBounds(0, 0, 128, 128)

        val output = createBitmap(128, 128)
        val canvas = Canvas(output)
        repeat(5) {
            output.eraseColor(Color.TRANSPARENT)
            drawable.draw(canvas)
        }
        assertEquals("同尺寸同颜色重复 draw 只建一次 Shader", 1, drawable.shaderBuildCount)
        assertEquals("同尺寸同颜色重复 draw 只建一次离屏缓存图", 1, drawable.bitmapBuildCount)

        assertEquals(Color.TRANSPARENT, output.getPixel(2, 64))
        val leftColor = output.getPixel(30, 64)
        val rightColor = output.getPixel(98, 64)
        assertTrue(Color.red(leftColor) > Color.blue(leftColor))
        assertTrue(Color.blue(rightColor) > Color.red(rightColor))

        drawable.setBounds(0, 0, 160, 160)
        val output2 = createBitmap(160, 160)
        drawable.draw(Canvas(output2))
        assertEquals(2, drawable.shaderBuildCount)
        assertEquals(2, drawable.bitmapBuildCount)

        drawable.gradientColors = intArrayOf(Color.GREEN, Color.YELLOW)
        drawable.draw(Canvas(output2))
        assertEquals(3, drawable.shaderBuildCount)
        assertEquals(3, drawable.bitmapBuildCount)

        drawable.gradientColors = null
        output2.eraseColor(Color.TRANSPARENT)
        drawable.draw(Canvas(output2))
        assertEquals(3, drawable.shaderBuildCount)
        assertEquals(3, drawable.bitmapBuildCount)
        assertEquals(Color.WHITE, output2.getPixel(80, 80))

        drawable.gradientColors = intArrayOf(Color.RED, Color.BLUE)
        drawable.setBounds(0, 0, 600, 600)
        val largeOut = createBitmap(600, 600)
        drawable.draw(Canvas(largeOut))
        assertEquals(4, drawable.shaderBuildCount)
        assertEquals(3, drawable.bitmapBuildCount)
        val largeLeft = largeOut.getPixel(120, 300)
        val largeRight = largeOut.getPixel(480, 300)
        assertTrue(Color.red(largeLeft) > Color.blue(largeLeft))
        assertTrue(Color.blue(largeRight) > Color.red(largeRight))

        output.recycle()
        output2.recycle()
        largeOut.recycle()
    }
}
