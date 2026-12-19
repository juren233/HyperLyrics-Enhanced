/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.mediacard.island.background

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.TransitionDrawable
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.background.NotificationMediaColorConfig
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.background.RenderedNotificationMediaBackground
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
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowLooper
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IslandExpandedMediaBackgroundControllerTest {
    private lateinit var activity: Activity
    private lateinit var container: FrameLayout
    private lateinit var realPlayer: FrameLayout
    private lateinit var realAnchor: View
    private lateinit var dummyPlayer: FrameLayout
    private lateinit var dummyAnchor: View
    private lateinit var miniBar: View
    private lateinit var prefs: InMemoryPreferences
    private lateinit var api: FakeBackgroundApi
    private val binder = FakeBinder()
    private val realHolder = Any()
    private val dummyHolder = Any()
    private val renderCount = AtomicInteger()
    private var includeDummyHolder = true
    private var attachDummyPlayer = false
    private var includeMiniBar = true
    private var artwork: Drawable = ColorDrawable(Color.BLUE)

    @Before
    fun setUp() {
        // 暂停 Choreographer，避免非暂停态下每次 scheduleVsync() 在 ShadowLooper.idleMainLooper()
        // 内同步推进系统时钟，把 TransitionDrawable 333ms 帧序列跑完并提前触发 350ms 落稳任务。
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        IslandExpandedMediaBackgroundController.releaseAll()
        IslandExpandedMediaBackgroundController.resetTestOverridesForTesting()
        IslandExpandedMediaBackgroundController.ensureExecutorForTesting()
        ShadowLooper.idleMainLooper()

        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        container = FrameLayout(activity)
        realPlayer = FrameLayout(activity)
        realAnchor = View(activity)
        realPlayer.addView(
            realAnchor,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        dummyPlayer = FrameLayout(activity)
        dummyAnchor = View(activity)
        dummyPlayer.addView(
            dummyAnchor,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        miniBar = View(activity)
        container.addView(realPlayer, FrameLayout.LayoutParams(400, 200))
        activity.setContentView(container)
        // ShadowChoreographer 暂停态下需推进一帧完成 ViewRootImpl 首次 traversal 与窗口挂载。
        ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS)

        layoutPlayer(realPlayer, 400, 200)

        prefs = InMemoryPreferences(
            mutableMapOf(
                RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE to
                    RootConstants.ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_LINEAR_GRADIENT,
                RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_BLUR to 10,
                RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_AUTO_INVERT to true,
                RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_SOFT_COVER_TONE to
                    RootConstants.MEDIA_SOFT_COVER_TONE_DARK,
                RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_COLOR_ANIMATION to false,
            )
        )
        includeDummyHolder = true
        attachDummyPlayer = false
        includeMiniBar = true
        api = FakeBackgroundApi()
        renderCount.set(0)

        IslandExpandedMediaBackgroundController.testEnhancementEnabledOverride = true
        IslandExpandedMediaBackgroundController.testPrefsOverride = prefs
        IslandExpandedMediaBackgroundController.testRenderBackgroundOverride =
            { _, _, _, _, _, _, _, width, height ->
                val count = renderCount.incrementAndGet()
                val bitmap = Bitmap.createBitmap(
                    width.coerceAtLeast(1),
                    height.coerceAtLeast(1),
                    Bitmap.Config.ARGB_8888
                )
                bitmap.eraseColor(if (count % 2 == 1) Color.RED else Color.GREEN)
                RenderedNotificationMediaBackground(
                    bitmap = bitmap,
                    colors = NotificationMediaColorConfig(
                        textPrimary = Color.WHITE,
                        textSecondary = Color.LTGRAY,
                        backgroundStart = Color.BLACK,
                        backgroundEnd = Color.DKGRAY,
                    ),
                    artworkFingerprint = count.toLong(),
                )
            }
    }

    @After
    fun tearDown() {
        IslandExpandedMediaBackgroundController.releaseAll()
        IslandExpandedMediaBackgroundController.resetTestOverridesForTesting()
        ShadowLooper.idleMainLooper()
    }

    private fun layoutPlayer(player: FrameLayout, width: Int, height: Int) {
        player.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        )
        player.layout(0, 0, width, height)
    }

    private fun applyInitialAndAwaitRender(
        expectedNewRenders: Int = 1,
        targetAnchor: View = realAnchor,
        trigger: () -> Unit = { IslandExpandedMediaBackgroundController.apply(binder, api) }
    ) {
        val previousCount = renderCount.get()
        val previousPrepare = api.prepareCount
        val previousDrawable = IslandExpandedMediaBackgroundSlotHost.findSlot(targetAnchor)?.drawable
        val latch = CountDownLatch(expectedNewRenders)
        val baseRenderer = IslandExpandedMediaBackgroundController.testRenderBackgroundOverride!!
        IslandExpandedMediaBackgroundController.testRenderBackgroundOverride =
            { ctx, art, pkg, style, blur, invert, tone, w, h ->
                try {
                    baseRenderer(ctx, art, pkg, style, blur, invert, tone, w, h)
                } finally {
                    latch.countDown()
                }
            }
        try {
            trigger()
            assertTrue("后台渲染应在超时前完成", latch.await(3, TimeUnit.SECONDS))
            val deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
            while (
                (api.prepareCount == previousPrepare ||
                    IslandExpandedMediaBackgroundSlotHost.findSlot(targetAnchor)?.drawable === previousDrawable) &&
                System.nanoTime() < deadlineNanos
            ) {
                ShadowLooper.idleMainLooper()
                if (
                    api.prepareCount == previousPrepare ||
                    IslandExpandedMediaBackgroundSlotHost.findSlot(targetAnchor)?.drawable === previousDrawable
                ) {
                    // 推进一帧清掉 addView/requestLayout 留下的 Choreographer sync barrier，
                    // 暂停态下不会连续跑完 TransitionDrawable 帧序列而提前触发 350ms 落稳任务。
                    ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS)
                }
                if (
                    api.prepareCount == previousPrepare ||
                    IslandExpandedMediaBackgroundSlotHost.findSlot(targetAnchor)?.drawable === previousDrawable
                ) {
                    Thread.sleep(2)
                }
            }
            ShadowLooper.idleMainLooper()
            assertEquals(previousCount + expectedNewRenders, renderCount.get())
            assertTrue("主线程落地应调用 prepareCustomBackground", api.prepareCount > previousPrepare)
            assertNotSame(
                "主线程落地应提交新渲染背景",
                previousDrawable,
                IslandExpandedMediaBackgroundSlotHost.findSlot(targetAnchor)?.drawable
            )
        } finally {
            IslandExpandedMediaBackgroundController.testRenderBackgroundOverride = baseRenderer
        }
    }

    @Test
    fun `dual holder mount inserts inner slots and detached dummy borrows real size without blocking on null miniBar`() {
        includeMiniBar = false
        assertFalse(dummyPlayer.isAttachedToWindow)
        assertEquals(0, dummyPlayer.width)
        assertEquals(0, dummyPlayer.height)

        applyInitialAndAwaitRender(expectedNewRenders = 1)

        val realSlot = IslandExpandedMediaBackgroundSlotHost.findSlot(realAnchor)
        val dummySlot = IslandExpandedMediaBackgroundSlotHost.findSlot(dummyAnchor)
        assertNotNull("realHolder 应挂载内层 ImageView", realSlot)
        assertNotNull("未挂载且 0x0 的 dummyHolder 也应立即挂载内层 ImageView", dummySlot)
        assertEquals(realPlayer.indexOfChild(realAnchor) + 1, realPlayer.indexOfChild(realSlot))
        assertEquals(dummyPlayer.indexOfChild(dummyAnchor) + 1, dummyPlayer.indexOfChild(dummySlot))
        assertEquals(View.VISIBLE, realSlot!!.visibility)
        assertEquals(View.VISIBLE, dummySlot!!.visibility)
        assertNotNull(realSlot.drawable)
        assertNotNull("未挂载且 miniBar=null 的 dummyHolder 应完成渲染", dummySlot.drawable)
        assertEquals(ImageView.ScaleType.FIT_XY, realSlot.scaleType)
        assertEquals(ImageView.ScaleType.FIT_XY, dummySlot.scaleType)
        assertEquals(1, renderCount.get())
        assertEquals(2, api.foregroundCount)
    }

    @Test
    fun `all holders zero size defers render until layout then mounts and renders`() {
        val unlaidReal = FrameLayout(activity)
        val unlaidRealAnchor = View(activity)
        unlaidReal.addView(unlaidRealAnchor)
        realPlayer = unlaidReal
        realAnchor = unlaidRealAnchor

        IslandExpandedMediaBackgroundController.apply(binder, api)
        ShadowLooper.idleMainLooper()
        assertEquals("全部 0x0 时不应触发渲染", 0, renderCount.get())

        container.addView(realPlayer, FrameLayout.LayoutParams(360, 180))
        layoutPlayer(realPlayer, 360, 180)
        applyInitialAndAwaitRender(expectedNewRenders = 1)

        val realSlot = IslandExpandedMediaBackgroundSlotHost.findSlot(realAnchor)
        val dummySlot = IslandExpandedMediaBackgroundSlotHost.findSlot(dummyAnchor)
        assertNotNull(realSlot?.drawable)
        assertNotNull(dummySlot?.drawable)
    }

    @Test
    fun `dummy layout at different dimensions triggers re-render for dummy only and draws without gaps`() {
        applyInitialAndAwaitRender(expectedNewRenders = 1)
        val realSlot = IslandExpandedMediaBackgroundSlotHost.findSlot(realAnchor)!!
        val dummySlot = IslandExpandedMediaBackgroundSlotHost.findSlot(dummyAnchor)!!
        val originalRealDrawable = realSlot.drawable

        // dummy 挂载后以不同尺寸布局，应仅重渲染 dummy 且绘图不透底、不失真。
        container.addView(dummyPlayer, FrameLayout.LayoutParams(400, 260))
        applyInitialAndAwaitRender(expectedNewRenders = 1, targetAnchor = dummyAnchor) {
            layoutPlayer(dummyPlayer, 400, 260)
            ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS)
        }

        assertEquals(2, renderCount.get())
        assertSame("realHolder 未改尺寸不应重复替换", originalRealDrawable, realSlot.drawable)
        val dummyDrawable = dummySlot.drawable
        assertNotNull(dummyDrawable)
        assertEquals(400, dummyDrawable.bounds.width())
        assertEquals(260, dummyDrawable.bounds.height())

        val canvasBitmap = Bitmap.createBitmap(400, 260, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(canvasBitmap)
        dummyDrawable.draw(canvas)
        assertEquals(Color.GREEN, canvasBitmap.getPixel(200, 250))
    }

    @Test
    fun `steady state apply cache hit does not re-invoke prepareCustomBackground or renderer`() {
        includeDummyHolder = false
        applyInitialAndAwaitRender()
        val realSlot = IslandExpandedMediaBackgroundSlotHost.findSlot(realAnchor)!!
        val customDrawable = realSlot.drawable
        assertNotNull(customDrawable)
        assertEquals(1, api.prepareCount)

        IslandExpandedMediaBackgroundController.apply(binder, api)
        IslandExpandedMediaBackgroundController.apply(binder, api)
        ShadowLooper.idleMainLooper()

        assertEquals(1, renderCount.get())
        assertEquals(1, api.prepareCount)
        assertSame(customDrawable, realSlot.drawable)
    }

    @Test
    fun `song switch starts opaque TransitionDrawable with crossFade disabled and settles after delay`() {
        includeDummyHolder = false
        prefs.values[RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_COLOR_ANIMATION] = true
        applyInitialAndAwaitRender()
        val realSlot = IslandExpandedMediaBackgroundSlotHost.findSlot(realAnchor)!!
        val firstDrawable = realSlot.drawable
        assertNotNull(firstDrawable)

        artwork = ColorDrawable(Color.YELLOW)
        applyInitialAndAwaitRender()

        val transition = realSlot.drawable
        assertTrue(
            "切歌应启动 TransitionDrawable 过渡，实际为 ${transition?.javaClass?.simpleName}",
            transition is TransitionDrawable
        )
        assertFalse(
            "满铺背景切歌过渡必须关闭 isCrossFadeEnabled，避免中点 25% 透底",
            (transition as TransitionDrawable).isCrossFadeEnabled
        )
        assertSame(firstDrawable, transition.getDrawable(0))

        ShadowLooper.idleMainLooper(350, TimeUnit.MILLISECONDS)
        // 清掉 TransitionDrawable 末帧留下的 sync barrier，使已到期的 350ms 落稳任务执行。
        ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS)
        assertNotSame(firstDrawable, realSlot.drawable)
        assertFalse(realSlot.drawable is TransitionDrawable)
    }

    @Test
    fun `rapid consecutive song switches unwrap TransitionDrawable without nesting`() {
        includeDummyHolder = false
        prefs.values[RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_COLOR_ANIMATION] = true
        applyInitialAndAwaitRender()
        val realSlot = IslandExpandedMediaBackgroundSlotHost.findSlot(realAnchor)!!

        artwork = ColorDrawable(Color.YELLOW)
        applyInitialAndAwaitRender()
        val firstTransition = realSlot.drawable as TransitionDrawable
        assertFalse(firstTransition.isCrossFadeEnabled)
        val secondStable = firstTransition.getDrawable(1)

        artwork = ColorDrawable(Color.CYAN)
        applyInitialAndAwaitRender()
        val secondTransition = realSlot.drawable as TransitionDrawable
        assertFalse(secondTransition.isCrossFadeEnabled)
        assertFalse("连切不得嵌套 TransitionDrawable", secondTransition.getDrawable(0) is TransitionDrawable)
        assertSame("连切应以第二首稳定背景作为过渡底层", secondStable, secondTransition.getDrawable(0))

        ShadowLooper.idleMainLooper(350, TimeUnit.MILLISECONDS)
        ShadowLooper.idleMainLooper(16, TimeUnit.MILLISECONDS)
        assertSame(secondTransition.getDrawable(1), realSlot.drawable)
    }

    @Test
    fun `restore and releaseAll clean drawables reset scale and remove inner slots from both holders`() {
        applyInitialAndAwaitRender()
        val realSlot = IslandExpandedMediaBackgroundSlotHost.findSlot(realAnchor)!!
        val dummySlot = IslandExpandedMediaBackgroundSlotHost.findSlot(dummyAnchor)!!
        dummySlot.pivotY = 0f
        dummySlot.scaleY = 1.4f
        assertNotNull(miniBar.backgroundTintList)

        prefs.values[RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE] =
            RootConstants.ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_DEFAULT
        IslandExpandedMediaBackgroundController.apply(binder, api)
        ShadowLooper.idleMainLooper()

        assertEquals(2, api.restoreCount)
        assertNull(realSlot.drawable)
        assertNull(dummySlot.drawable)
        assertEquals(1f, dummySlot.scaleX, 0.001f)
        assertEquals(1f, dummySlot.scaleY, 0.001f)
        assertNull(realSlot.parent)
        assertNull(dummySlot.parent)
        assertSame(realPlayer, realAnchor.parent)
        assertSame(dummyPlayer, dummyAnchor.parent)
        assertNull(miniBar.backgroundTintList)

        prefs.values[RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE] =
            RootConstants.ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_LINEAR_GRADIENT
        applyInitialAndAwaitRender()
        val secondDummySlot = IslandExpandedMediaBackgroundSlotHost.findSlot(dummyAnchor)!!
        secondDummySlot.scaleY = 1.25f

        IslandExpandedMediaBackgroundController.releaseAll()
        ShadowLooper.idleMainLooper()

        assertEquals(4, api.restoreCount)
        assertNull(secondDummySlot.drawable)
        assertEquals(1f, secondDummySlot.scaleY, 0.001f)
        assertNull(secondDummySlot.parent)
    }

    @Test
    fun `style change while hidden still renders and updates inner slots immediately`() {
        applyInitialAndAwaitRender()
        realPlayer.visibility = View.INVISIBLE

        prefs.values[RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE] =
            RootConstants.ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_SOFT_COVER
        applyInitialAndAwaitRender()

        val realSlot = IslandExpandedMediaBackgroundSlotHost.findSlot(realAnchor)!!
        assertEquals(View.VISIBLE, realSlot.visibility)
        assertNotNull(realSlot.drawable)
    }

    @Test
    fun `pull down start update finish and mediaBgTransYOffset sync dummy scaleY around top pivot`() {
        applyInitialAndAwaitRender()
        val dummySlot = IslandExpandedMediaBackgroundSlotHost.findSlot(dummyAnchor)!!
        dummySlot.layout(0, 0, 400, 200)

        IslandExpandedMediaBackgroundController.applyPullDownEvent(
            dummySlot,
            IslandExpandedMediaBackgroundController.PULL_DOWN_TYPE_START,
            null
        )
        assertEquals(0f, dummySlot.pivotY, 0.001f)
        assertEquals(1f, dummySlot.scaleY, 0.001f)

        val extras = Bundle().apply {
            putFloat(IslandExpandedMediaBackgroundController.PULL_DOWN_OFFSET_KEY, 60f)
        }
        IslandExpandedMediaBackgroundController.applyPullDownEvent(
            dummySlot,
            IslandExpandedMediaBackgroundController.PULL_DOWN_TYPE_UPDATE,
            extras
        )
        assertEquals(0f, dummySlot.pivotY, 0.001f)
        assertEquals(1.3f, dummySlot.scaleY, 0.001f)

        IslandExpandedMediaBackgroundController.applyPullDownEvent(
            dummySlot,
            IslandExpandedMediaBackgroundController.PULL_DOWN_TYPE_FINISH,
            null
        )
        assertEquals(1f, dummySlot.scaleY, 0.001f)

        IslandExpandedMediaBackgroundController.syncDummyBackgroundOffset(binder, dummyHolder, 40f)
        assertEquals(0f, dummySlot.pivotY, 0.001f)
        assertEquals(1.2f, dummySlot.scaleY, 0.001f)

        IslandExpandedMediaBackgroundController.syncDummyBackgroundOffset(binder, dummyHolder, 0f)
        assertEquals(1f, dummySlot.scaleY, 0.001f)
    }

    private class FakeBinder

    private inner class FakeBackgroundApi : IslandExpandedMediaBackgroundApi {
        var prepareCount = 0
        var restoreCount = 0
        var foregroundCount = 0

        override fun getContext(binder: Any): Context = activity

        override fun getPackageName(binder: Any): String = "com.apple.android.music"

        override fun getArtwork(binder: Any): Drawable = artwork

        override fun getBackgroundHosts(binder: Any): List<IslandExpandedMediaBackgroundHost> {
            val hosts = mutableListOf<IslandExpandedMediaBackgroundHost>()
            val realSlot = IslandExpandedMediaBackgroundSlotHost.ensureSlot(realPlayer, realAnchor)
            if (realSlot != null) {
                hosts += IslandExpandedMediaBackgroundHost(
                    target = IslandExpandedBackgroundTarget(
                        player = realPlayer,
                        anchor = realAnchor,
                        customBackground = realSlot,
                        isDummy = false
                    ),
                    holder = realHolder,
                    miniBar = if (includeMiniBar) miniBar else null
                )
            }
            if (includeDummyHolder) {
                if (attachDummyPlayer && dummyPlayer.parent == null) {
                    container.addView(dummyPlayer)
                }
                val dummySlot = IslandExpandedMediaBackgroundSlotHost.ensureSlot(dummyPlayer, dummyAnchor)
                if (dummySlot != null) {
                    hosts += IslandExpandedMediaBackgroundHost(
                        target = IslandExpandedBackgroundTarget(
                            player = dummyPlayer,
                            anchor = dummyAnchor,
                            customBackground = dummySlot,
                            isDummy = true
                        ),
                        holder = dummyHolder,
                        miniBar = null
                    )
                }
            }
            return hosts
        }

        override fun prepareCustomBackground(target: IslandExpandedBackgroundTarget) {
            prepareCount++
            IslandExpandedMediaBackgroundSlotHost.prepareSlot(target.customBackground)
        }

        override fun restoreNativeBackground(target: IslandExpandedBackgroundTarget) {
            restoreCount++
            IslandExpandedMediaBackgroundSlotHost.releaseSlot(target.customBackground)
        }

        override fun applyCustomForeground(holder: Any, colors: NotificationMediaColorConfig) {
            foregroundCount++
        }
    }

    private class InMemoryPreferences(
        val values: MutableMap<String, Any>
    ) : SharedPreferences {
        override fun getAll(): MutableMap<String, *> = values
        override fun getString(key: String?, defValue: String?): String? = values[key] as? String ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String?, defValue: Int): Int = values[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = values[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = values[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = values.containsKey(key)
        override fun edit(): SharedPreferences.Editor = throw UnsupportedOperationException()
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    }
}
