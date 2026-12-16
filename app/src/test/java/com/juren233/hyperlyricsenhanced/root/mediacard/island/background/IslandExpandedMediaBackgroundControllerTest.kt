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
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.TransitionDrawable
import android.view.View
import android.widget.FrameLayout
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.background.NotificationMediaColorConfig
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.background.RenderedNotificationMediaBackground
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class IslandExpandedMediaBackgroundControllerTest {
    private lateinit var activity: Activity
    private lateinit var container: FrameLayout
    private lateinit var ownerView: FrameLayout
    private lateinit var expandedView: View
    private lateinit var miniBar: View
    private lateinit var prefs: InMemoryPreferences
    private lateinit var api: FakeBackgroundApi
    private val binder = FakeBinder()
    private val holder = Any()
    private val renderCount = AtomicInteger()
    private var artwork: Drawable = ColorDrawable(Color.BLUE)

    @Before
    fun setUp() {
        IslandExpandedMediaBackgroundController.releaseAll()
        IslandExpandedMediaBackgroundController.resetTestOverridesForTesting()
        IslandExpandedMediaBackgroundController.ensureExecutorForTesting()
        ShadowLooper.idleMainLooper()

        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        container = FrameLayout(activity)
        ownerView = FrameLayout(activity)
        expandedView = View(activity)
        miniBar = View(activity)
        ownerView.addView(expandedView)
        container.addView(ownerView)
        activity.setContentView(container)
        ShadowLooper.idleMainLooper()

        expandedView.measure(
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY)
        )
        expandedView.layout(0, 0, 400, 200)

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
        api = FakeBackgroundApi()
        renderCount.set(0)

        IslandExpandedMediaBackgroundController.testEnhancementEnabledOverride = true
        IslandExpandedMediaBackgroundController.testPrefsOverride = prefs
        IslandExpandedMediaBackgroundController.testRenderBackgroundOverride =
            { _, _, _, _, _, _, _, width, height ->
                val count = renderCount.incrementAndGet()
                val bitmap = Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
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

    private fun applyInitialAndAwaitRender() {
        val previousCount = renderCount.get()
        val previousPrepare = api.prepareCount
        val latch = CountDownLatch(1)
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
            IslandExpandedMediaBackgroundController.apply(binder, api)
            assertTrue("后台渲染应在超时前完成", latch.await(3, TimeUnit.SECONDS))
            val deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
            while (api.prepareCount == previousPrepare && System.nanoTime() < deadlineNanos) {
                ShadowLooper.idleMainLooper()
                if (api.prepareCount == previousPrepare) Thread.sleep(2)
            }
            ShadowLooper.idleMainLooper()
            assertEquals(previousCount + 1, renderCount.get())
            assertTrue("主线程落地应调用 prepareCustomBackground", api.prepareCount > previousPrepare)
        } finally {
            IslandExpandedMediaBackgroundController.testRenderBackgroundOverride = baseRenderer
        }
    }

    @Test
    fun `steady state apply cache hit does not re-invoke prepareCustomBackground or renderer`() {
        applyInitialAndAwaitRender()
        val customBg = expandedView.background
        assertNotNull(customBg)
        assertEquals(1, api.prepareCount)

        // 稳态重复回调（BIND / ALBUM 命中缓存）：绝不重新调用 prepareCustomBackground 或渲染。
        IslandExpandedMediaBackgroundController.apply(binder, api)
        IslandExpandedMediaBackgroundController.apply(binder, api)
        ShadowLooper.idleMainLooper()

        assertEquals(1, renderCount.get())
        assertEquals(1, api.prepareCount)
        assertSame(customBg, expandedView.background)
    }

    @Test
    fun `re-expand when view background reference unchanged still reasserts material without re-rendering`() {
        applyInitialAndAwaitRender()
        val customBg = expandedView.background
        assertNotNull(customBg)
        assertEquals(1, api.prepareCount)

        // 模拟收起后第三方（如 HyperIsland）直接给 view 叠了系统模糊/玻璃材质但未改 view.background 引用。
        expandedView.visibility = View.GONE
        IslandExpandedMediaBackgroundController.onExpandedViewHidden(expandedView)
        api.thirdPartyMaterialActive = true

        // 重新展开。
        expandedView.visibility = View.VISIBLE
        IslandExpandedMediaBackgroundController.onExpandedViewShown(expandedView)

        // 首帧动画回调立即清掉材质，且不重复触发渲染。
        ShadowLooper.idleMainLooper()
        assertFalse("重展后必须清除第三方材质", api.thirdPartyMaterialActive)
        assertEquals(2, api.prepareCount)
        assertEquals(1, renderCount.get())
        assertSame(customBg, expandedView.background)

        // 模拟第三方在展开首 1-2 帧 post 写入材质，120ms 收尾复检应再次清理。
        api.thirdPartyMaterialActive = true
        ShadowLooper.idleMainLooper(150, TimeUnit.MILLISECONDS)
        assertFalse("120ms 收尾复检应再次清除晚到材质", api.thirdPartyMaterialActive)
        assertEquals(3, api.prepareCount)
        assertEquals(1, renderCount.get())
    }

    @Test
    fun `re-expand when view background replaced or cleared restores cached background and clears material`() {
        applyInitialAndAwaitRender()
        val customBg = expandedView.background
        assertNotNull(customBg)
        val prepareAfterInit = api.prepareCount

        expandedView.visibility = View.GONE
        IslandExpandedMediaBackgroundController.onExpandedViewHidden(expandedView)

        // 第三方替换或置空了 view.background，并施加材质。
        val foreignBg = ColorDrawable(Color.MAGENTA)
        expandedView.background = foreignBg
        api.thirdPartyMaterialActive = true

        expandedView.visibility = View.VISIBLE
        IslandExpandedMediaBackgroundController.onExpandedViewShown(expandedView)
        ShadowLooper.idleMainLooper()

        assertSame("应重新挂回缓存的自定义背景", customBg, expandedView.background)
        assertFalse(api.thirdPartyMaterialActive)
        assertEquals(prepareAfterInit + 1, api.prepareCount)
        assertEquals(1, renderCount.get())

        // 置空后再触发收尾复检同样能恢复。
        expandedView.background = null
        api.thirdPartyMaterialActive = true
        ShadowLooper.idleMainLooper(150, TimeUnit.MILLISECONDS)

        assertSame(customBg, expandedView.background)
        assertEquals(prepareAfterInit + 2, api.prepareCount)
        assertFalse(api.thirdPartyMaterialActive)
        assertEquals(1, renderCount.get())
    }

    @Test
    fun `reassert during song switch TransitionDrawable does not interrupt transitionBackground`() {
        prefs.values[RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_COLOR_ANIMATION] = true
        applyInitialAndAwaitRender()
        val firstBg = expandedView.background
        assertNotNull(firstBg)

        // 切歌触发 TransitionDrawable 过渡（333ms）。
        artwork = ColorDrawable(Color.YELLOW)
        applyInitialAndAwaitRender()

        val transition = expandedView.background
        assertTrue(
            "切歌应启动 TransitionDrawable 过渡，实际为 ${transition?.javaClass?.simpleName}",
            transition is TransitionDrawable
        )
        assertFalse(
            "满铺背景切歌过渡必须关闭 isCrossFadeEnabled，避免中点 25% 透底",
            (transition as TransitionDrawable).isCrossFadeEnabled
        )
        val prepareAfterTransitionStart = api.prepareCount

        // 过渡期内触发材质重申（如跳过原生 updateBackgroundBg 或重展），不得打断 transitionBackground。
        api.thirdPartyMaterialActive = true
        IslandExpandedMediaBackgroundController.onNativeBackgroundUpdateSkipped(expandedView)
        ShadowLooper.idleMainLooper()

        assertFalse(api.thirdPartyMaterialActive)
        assertEquals(prepareAfterTransitionStart + 1, api.prepareCount)
        assertSame("过渡中的 TransitionDrawable 不得被中断替换", transition, expandedView.background)

        // 350ms 过渡完成后再落位到新背景。
        ShadowLooper.idleMainLooper(350, TimeUnit.MILLISECONDS)
        assertNotSame(firstBg, expandedView.background)
        assertFalse(expandedView.background is TransitionDrawable)
    }

    @Test
    fun `rapid consecutive song switches do not nest TransitionDrawable and keep crossFade disabled`() {
        prefs.values[RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_COLOR_ANIMATION] = true
        applyInitialAndAwaitRender()

        // 第一次切歌，进入 333ms 过渡。
        artwork = ColorDrawable(Color.YELLOW)
        applyInitialAndAwaitRender()
        val firstTransition = expandedView.background as TransitionDrawable
        assertFalse(firstTransition.isCrossFadeEnabled)
        val secondStable = firstTransition.getDrawable(1)

        // 过渡尚未结束时立刻再次切歌，底层应解包为上一首稳定背景，不得嵌套 TransitionDrawable。
        artwork = ColorDrawable(Color.CYAN)
        applyInitialAndAwaitRender()
        val secondTransition = expandedView.background as TransitionDrawable
        assertFalse(secondTransition.isCrossFadeEnabled)
        assertFalse("连切不得嵌套 TransitionDrawable", secondTransition.getDrawable(0) is TransitionDrawable)
        assertSame("连切应以第二首稳定背景作为过渡底层", secondStable, secondTransition.getDrawable(0))

        ShadowLooper.idleMainLooper(350, TimeUnit.MILLISECONDS)
        assertSame(secondTransition.getDrawable(1), expandedView.background)
    }

    @Test
    fun `song switch ignores foreign translucent background on view and transitions from previous opaque background`() {
        prefs.values[RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_COLOR_ANIMATION] = true
        applyInitialAndAwaitRender()
        val firstBg = expandedView.background
        assertNotNull(firstBg)

        // 模拟切歌前视图背景被第三方替换为半透明 Drawable。
        val foreignTranslucent = ColorDrawable(Color.argb(64, 0, 0, 0))
        expandedView.background = foreignTranslucent

        artwork = ColorDrawable(Color.MAGENTA)
        applyInitialAndAwaitRender()

        val transition = expandedView.background as TransitionDrawable
        assertFalse(transition.isCrossFadeEnabled)
        assertSame("切歌过渡底层应使用已缓存的实底旧背景，而非外源半透明背景", firstBg, transition.getDrawable(0))
        assertNotSame(foreignTranslucent, transition.getDrawable(0))
    }

    @Test
    fun `onNativeBackgroundUpdateSkipped coalesces burst calls into single frame reassert and recovers after outer hook`() {
        applyInitialAndAwaitRender()
        val customBg = expandedView.background
        val prepareAfterInit = api.prepareCount

        // 同一帧内连续触发多次跳过，必须合并成单次帧回调。
        repeat(5) {
            IslandExpandedMediaBackgroundController.onNativeBackgroundUpdateSkipped(expandedView)
        }
        // 模拟外层高优先级模块在 afterHook 同步写入材质与背景（在当前帧排队回调运行之前）。
        api.thirdPartyMaterialActive = true
        expandedView.background = ColorDrawable(Color.GRAY)

        ShadowLooper.idleMainLooper()

        assertEquals("短时间多次触发应合并为 1 次 prepareCustomBackground", prepareAfterInit + 1, api.prepareCount)
        assertFalse(api.thirdPartyMaterialActive)
        assertSame(customBg, expandedView.background)
        assertEquals(1, renderCount.get())
    }

    @Test
    fun `onExpandedViewHidden cancels pending reassert and settle callbacks`() {
        applyInitialAndAwaitRender()
        val customBg = expandedView.background
        val prepareAfterInit = api.prepareCount

        expandedView.visibility = View.VISIBLE
        IslandExpandedMediaBackgroundController.onExpandedViewShown(expandedView)

        // 在帧回调与 120ms 收尾复检执行前立即收起。
        expandedView.visibility = View.GONE
        IslandExpandedMediaBackgroundController.onExpandedViewHidden(expandedView)

        api.thirdPartyMaterialActive = true
        expandedView.background = ColorDrawable(Color.DKGRAY)

        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS)

        assertEquals("收起后待执行的重申与收尾复检必须被取消", prepareAfterInit, api.prepareCount)
        assertTrue(api.thirdPartyMaterialActive)
        assertNotSame(customBg, expandedView.background)
    }

    @Test
    fun `restore and releaseAll cancel pending callbacks and prevent stale overwrite after switching to default`() {
        applyInitialAndAwaitRender()
        val prepareAfterInit = api.prepareCount

        // 展开并排队重申 + 120ms 收尾复检。
        IslandExpandedMediaBackgroundController.onExpandedViewShown(expandedView)

        // 切回系统默认样式触发 restore(binder)。
        prefs.values[RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE] =
            RootConstants.ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_DEFAULT
        IslandExpandedMediaBackgroundController.apply(binder, api)
        val nativeBgAfterRestore = ColorDrawable(Color.BLACK)
        expandedView.background = nativeBgAfterRestore

        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS)

        assertEquals(1, api.restoreCount)
        assertEquals("切回默认后陈旧回调不得再次调用 prepareCustomBackground", prepareAfterInit, api.prepareCount)
        assertSame("切回默认后不得回写自定义背景", nativeBgAfterRestore, expandedView.background)

        // 再测试 releaseAll() 取消待执行回调。
        prefs.values[RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE] =
            RootConstants.ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_LINEAR_GRADIENT
        applyInitialAndAwaitRender()
        val prepareAfterSecondInit = api.prepareCount
        IslandExpandedMediaBackgroundController.onExpandedViewShown(expandedView)
        IslandExpandedMediaBackgroundController.onNativeBackgroundUpdateSkipped(expandedView)
        IslandExpandedMediaBackgroundController.releaseAll()
        val nativeBgAfterRelease = ColorDrawable(Color.CYAN)
        expandedView.background = nativeBgAfterRelease

        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS)

        assertEquals(2, api.restoreCount)
        assertEquals(prepareAfterSecondInit, api.prepareCount)
        assertSame(nativeBgAfterRelease, expandedView.background)
    }

    @Test
    fun `settle recheck skips execution when view becomes detached before 120ms`() {
        applyInitialAndAwaitRender()
        val prepareAfterInit = api.prepareCount

        IslandExpandedMediaBackgroundController.onExpandedViewShown(expandedView)
        // 首帧运行完 1 次重申。
        ShadowLooper.idleMainLooper()
        assertEquals(prepareAfterInit + 1, api.prepareCount)

        // 视图脱离窗口，120ms 收尾复检必须跳过。
        container.removeView(ownerView)
        assertFalse(expandedView.isAttachedToWindow)
        ShadowLooper.idleMainLooper(150, TimeUnit.MILLISECONDS)

        assertEquals(prepareAfterInit + 1, api.prepareCount)
    }

    @Test
    fun `onNativeBackgroundUpdateSkipped also coalesces and reasserts FakeState without re-rendering`() {
        applyInitialAndAwaitRender()
        val transitionRoot = FrameLayout(activity)
        val fakeExpanded = View(activity)
        val occluding = View(activity)
        transitionRoot.addView(fakeExpanded)
        transitionRoot.addView(occluding)
        container.addView(transitionRoot)
        ShadowLooper.idleMainLooper()
        val foreignOccludingBg = ColorDrawable(Color.BLUE)
        occluding.background = foreignOccludingBg
        val fakeTarget = IslandExpandedBackgroundTarget(
            owner = transitionRoot,
            expandedView = fakeExpanded,
            customBackgroundView = fakeExpanded,
            extensionBackgroundView = transitionRoot,
            viewportWidth = 400,
            viewportHeight = 200,
            transitionContentBounds = android.graphics.Rect(0, 0, 400, 200),
            transitionOccludingViews = listOf(occluding),
            nativeBackgroundViews = listOf(fakeExpanded),
        )
        assertTrue(IslandExpandedMediaBackgroundController.applyFakeTransition(fakeTarget, miniBar, api))
        val transitionBg = transitionRoot.background
        assertNotNull(transitionBg)
        val prepareAfterFake = api.prepareCount

        // 多次跳过原生背景更新 + 模拟外层 Hook 覆盖背景与材质。
        repeat(3) {
            IslandExpandedMediaBackgroundController.onNativeBackgroundUpdateSkipped(fakeExpanded)
        }
        api.thirdPartyMaterialActive = true
        fakeExpanded.background = ColorDrawable(Color.RED)
        transitionRoot.background = ColorDrawable(Color.GREEN)
        occluding.background = ColorDrawable(Color.WHITE)

        ShadowLooper.idleMainLooper()

        assertEquals(prepareAfterFake + 1, api.prepareCount)
        assertFalse(api.thirdPartyMaterialActive)
        assertSame(transitionBg, transitionRoot.background)
        assertEquals(null, fakeExpanded.background)
        assertEquals(null, occluding.background)
        assertEquals(1, renderCount.get())

        IslandExpandedMediaBackgroundController.restoreFakeTransition(fakeTarget, api)
    }

    @Test
    fun `mid-collapse re-expand without visibility callback still runs 120ms settle recheck`() {
        applyInitialAndAwaitRender()
        val customBg = expandedView.background
        val prepareAfterInit = api.prepareCount

        // 收起动画尚未结束即重新展开：视图未切回 INVISIBLE/GONE，不会触发 onExpandedViewShown。
        IslandExpandedMediaBackgroundController.onNativeBackgroundUpdateSkipped(expandedView)
        api.thirdPartyMaterialActive = true
        expandedView.background = ColorDrawable(Color.GRAY)

        ShadowLooper.idleMainLooper()
        assertEquals(prepareAfterInit + 1, api.prepareCount)
        assertFalse(api.thirdPartyMaterialActive)
        assertSame(customBg, expandedView.background)

        // 展开后晚到的 HyperIsland 透明/玻璃材质与背景必须由 120ms 收尾复检清理。
        api.thirdPartyMaterialActive = true
        expandedView.background = ColorDrawable(Color.MAGENTA)
        ShadowLooper.idleMainLooper(150, TimeUnit.MILLISECONDS)

        assertEquals(prepareAfterInit + 2, api.prepareCount)
        assertFalse(api.thirdPartyMaterialActive)
        assertSame(customBg, expandedView.background)
        assertEquals(1, renderCount.get())
    }

    @Test
    fun `expand with both visibility and skipped-background callbacks coalesces to one settle recheck`() {
        applyInitialAndAwaitRender()
        val customBg = expandedView.background
        val prepareAfterInit = api.prepareCount

        IslandExpandedMediaBackgroundController.onNativeBackgroundUpdateSkipped(expandedView)
        IslandExpandedMediaBackgroundController.onExpandedViewShown(expandedView)

        ShadowLooper.idleMainLooper()
        assertEquals("两条入口的首帧重申应合并为一次", prepareAfterInit + 1, api.prepareCount)

        api.thirdPartyMaterialActive = true
        expandedView.background = ColorDrawable(Color.DKGRAY)
        ShadowLooper.idleMainLooper(150, TimeUnit.MILLISECONDS)

        assertEquals("两条入口的 120ms 收尾复检应合并为一次", prepareAfterInit + 2, api.prepareCount)
        assertFalse(api.thirdPartyMaterialActive)
        assertSame(customBg, expandedView.background)
        assertEquals(1, renderCount.get())
    }

    @Test
    fun `rapid re-expand resets settle recheck timer instead of firing early or stacking`() {
        applyInitialAndAwaitRender()
        val customBg = expandedView.background
        val prepareAfterInit = api.prepareCount

        IslandExpandedMediaBackgroundController.onNativeBackgroundUpdateSkipped(expandedView)
        ShadowLooper.idleMainLooper()
        assertEquals(prepareAfterInit + 1, api.prepareCount)

        // 第一次展开后 80ms 再次展开，此时第一次的 120ms 收尾复检尚未触发。
        ShadowLooper.idleMainLooper(80, TimeUnit.MILLISECONDS)
        IslandExpandedMediaBackgroundController.onNativeBackgroundUpdateSkipped(expandedView)
        ShadowLooper.idleMainLooper()
        assertEquals(prepareAfterInit + 2, api.prepareCount)

        // 距第一次调度已满 120ms，但计时器已重置，不得提前执行收尾复检。
        api.thirdPartyMaterialActive = true
        expandedView.background = ColorDrawable(Color.GRAY)
        ShadowLooper.idleMainLooper(40, TimeUnit.MILLISECONDS)
        assertEquals(prepareAfterInit + 2, api.prepareCount)
        assertTrue(api.thirdPartyMaterialActive)

        // 距第二次展开满 120ms 后只执行一次收尾复检，不堆积多个回调。
        ShadowLooper.idleMainLooper(100, TimeUnit.MILLISECONDS)
        assertEquals(prepareAfterInit + 3, api.prepareCount)
        assertFalse(api.thirdPartyMaterialActive)
        assertSame(customBg, expandedView.background)
        assertEquals(1, renderCount.get())
    }

    @Test
    fun `onExpandedViewHidden cancels settle recheck scheduled by skipped background update`() {
        applyInitialAndAwaitRender()
        val customBg = expandedView.background
        val prepareAfterInit = api.prepareCount

        IslandExpandedMediaBackgroundController.onNativeBackgroundUpdateSkipped(expandedView)
        expandedView.visibility = View.GONE
        IslandExpandedMediaBackgroundController.onExpandedViewHidden(expandedView)

        api.thirdPartyMaterialActive = true
        expandedView.background = ColorDrawable(Color.DKGRAY)
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS)

        assertEquals(prepareAfterInit, api.prepareCount)
        assertTrue(api.thirdPartyMaterialActive)
        assertNotSame(customBg, expandedView.background)
    }

    @Test
    fun `restore and releaseAll cancel settle recheck scheduled by skipped background update`() {
        applyInitialAndAwaitRender()
        val prepareAfterInit = api.prepareCount

        IslandExpandedMediaBackgroundController.onNativeBackgroundUpdateSkipped(expandedView)
        prefs.values[RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE] =
            RootConstants.ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_DEFAULT
        IslandExpandedMediaBackgroundController.apply(binder, api)
        val nativeBgAfterRestore = ColorDrawable(Color.BLACK)
        expandedView.background = nativeBgAfterRestore

        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS)
        assertEquals(1, api.restoreCount)
        assertEquals(prepareAfterInit, api.prepareCount)
        assertSame(nativeBgAfterRestore, expandedView.background)

        prefs.values[RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE] =
            RootConstants.ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_LINEAR_GRADIENT
        applyInitialAndAwaitRender()
        val prepareAfterSecondInit = api.prepareCount
        IslandExpandedMediaBackgroundController.onNativeBackgroundUpdateSkipped(expandedView)
        IslandExpandedMediaBackgroundController.releaseAll()
        val nativeBgAfterRelease = ColorDrawable(Color.CYAN)
        expandedView.background = nativeBgAfterRelease

        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS)
        assertEquals(2, api.restoreCount)
        assertEquals(prepareAfterSecondInit, api.prepareCount)
        assertSame(nativeBgAfterRelease, expandedView.background)
    }

    @Test
    fun `skipped background update on untracked view has zero extra calls`() {
        applyInitialAndAwaitRender()
        val customBg = expandedView.background
        val prepareAfterInit = api.prepareCount

        val unrelatedView = View(activity)
        IslandExpandedMediaBackgroundController.onNativeBackgroundUpdateSkipped(unrelatedView)
        ShadowLooper.idleMainLooper(200, TimeUnit.MILLISECONDS)

        assertEquals(prepareAfterInit, api.prepareCount)
        assertSame(customBg, expandedView.background)
        assertEquals(1, renderCount.get())
    }

    private class FakeBinder

    private inner class FakeBackgroundApi : IslandExpandedMediaBackgroundApi {
        var prepareCount = 0
        var restoreCount = 0
        var foregroundCount = 0
        var thirdPartyMaterialActive = false

        override fun getContext(binder: Any): Context = activity

        override fun getPackageName(binder: Any): String = "com.apple.android.music"

        override fun getArtwork(binder: Any): Drawable = artwork

        override fun getBackgroundHosts(binder: Any): List<IslandExpandedMediaBackgroundHost> {
            return listOf(
                IslandExpandedMediaBackgroundHost(
                    target = IslandExpandedBackgroundTarget(
                        owner = ownerView,
                        expandedView = expandedView,
                        viewportWidth = 400,
                        viewportHeight = 200,
                    ),
                    holder = holder,
                    miniBar = miniBar,
                )
            )
        }

        override fun prepareCustomBackground(target: IslandExpandedBackgroundTarget) {
            prepareCount++
            thirdPartyMaterialActive = false
        }

        override fun restoreNativeBackground(target: IslandExpandedBackgroundTarget) {
            restoreCount++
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
