/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.mediacard.island

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RuntimeShader
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaFlowBackgroundView
import com.juren233.hyperlyricsenhanced.root.mediacard.island.background.IslandExpandedMediaBackgroundController
import com.juren233.hyperlyricsenhanced.root.mediacard.island.background.IslandExpandedMediaBackgroundSlotHost
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.background.NotificationMediaColorConfig
import com.juren233.hyperlyricsenhanced.root.mediacard.notification.background.RenderedNotificationMediaBackground
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.net.URL
import java.net.URLClassLoader
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class IslandExpandedAmbientFlowAppearanceTest {
    private lateinit var activity: Activity
    private lateinit var prefs: InMemoryPreferences

    @Before
    fun setUp() {
        IslandExpandedMediaAmbientFlowHooker.releaseAll()
        IslandExpandedMediaAmbientFlowHooker.resetTestOverridesForTesting()
        IslandExpandedMediaBackgroundController.releaseAll()
        IslandExpandedMediaBackgroundController.resetTestOverridesForTesting()
        IslandExpandedMediaBackgroundController.ensureExecutorForTesting()
        ShadowLooper.idleMainLooper()

        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        prefs = InMemoryPreferences(
            mutableMapOf(
                RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE to
                    RootConstants.ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_DEFAULT,
                RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_AMBIENT_FLOW_MODE to
                    RootConstants.ISLAND_EXPANDED_MEDIA_AMBIENT_FLOW_MODE_DEFAULT,
                RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_CARD_THEME to
                    RootConstants.MEDIA_CARD_THEME_ALWAYS_DARK,
                RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_COLOR_ANIMATION to false,
            )
        )
        IslandExpandedMediaAmbientFlowHooker.testEnhancementEnabledOverride = true
        IslandExpandedMediaAmbientFlowHooker.testPrefsOverride = prefs
        IslandExpandedMediaBackgroundController.testEnhancementEnabledOverride = true
        IslandExpandedMediaBackgroundController.testPrefsOverride = prefs
        IslandExpandedMediaBackgroundController.testRenderBackgroundOverride =
            { _, _, _, _, _, _, _, width, height ->
                val bitmap = Bitmap.createBitmap(
                    width.coerceAtLeast(1),
                    height.coerceAtLeast(1),
                    Bitmap.Config.ARGB_8888
                )
                bitmap.eraseColor(Color.BLUE)
                RenderedNotificationMediaBackground(
                    bitmap = bitmap,
                    colors = NotificationMediaColorConfig(
                        textPrimary = Color.WHITE,
                        textSecondary = Color.LTGRAY,
                        backgroundStart = Color.BLACK,
                        backgroundEnd = Color.DKGRAY,
                    ),
                    artworkFingerprint = 1L,
                )
            }
    }

    @After
    fun tearDown() {
        IslandExpandedMediaBackgroundController.releaseAll()
        IslandExpandedMediaBackgroundController.resetTestOverridesForTesting()
        IslandExpandedMediaAmbientFlowHooker.releaseAll()
        IslandExpandedMediaAmbientFlowHooker.resetTestOverridesForTesting()
        ShadowLooper.idleMainLooper()
    }

    @Test
    fun `switching from light theme to custom background clears themeStates and suppressHeadGlow and mounts on attach`() {
        val fixture = createHostFixture()
        val api = fixture.createNativeApi()
        IslandExpandedMediaAmbientFlowHooker.nativeApi = api
        val binder = fixture.binder

        // 模拟此前启用过浅色卡片主题：themeStates 有记录，且 seekBar 处于高光抑制态。
        val originalTint = ColorStateListDrawableTint(Color.GRAY)
        fixture.miniBar.backgroundTintList = originalTint.list
        val lightTarget = IslandExpandedLightThemeTarget(fixture.contentView, fixture.expandedView)
        IslandExpandedMediaAmbientFlowHooker.themeStates[fixture.contentView] = ViewThemeState(
            target = lightTarget,
            miniBar = fixture.miniBar,
            originalMiniBarTint = originalTint.list,
            notificationLightContext = activity
        )
        IslandExpandedMediaAmbientFlowHooker.seekBarThemeStates[fixture.seekBar] = SeekBarThemeState(
            originalColorFilter = PorterDuffColorFilter(Color.CYAN, PorterDuff.Mode.SRC_IN),
            originalHeadGlowAlpha = 0.75f,
            suppressHeadGlow = true
        )
        fixture.seekBar.uHeadGlowAlpha = 0f

        // 切入自定义背景，且按 Action.ATTACH（allowCoverColor = false）调用 applyAppearance。
        prefs.values[RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE] =
            RootConstants.ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_LINEAR_GRADIENT
        fixture.binder.mediaBgTransYOffset = 40f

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
            IslandExpandedMediaAmbientFlowHooker.applyAppearance(binder, allowCoverColor = false)
            assertTrue(latch.await(3, TimeUnit.SECONDS))
            val deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
            while (
                IslandExpandedMediaBackgroundSlotHost.findSlot(fixture.realMusicBg)?.visibility != View.VISIBLE &&
                System.nanoTime() < deadlineNanos
            ) {
                ShadowLooper.idleMainLooper()
                Thread.sleep(2)
            }
            ShadowLooper.idleMainLooper()
        } finally {
            IslandExpandedMediaBackgroundController.testRenderBackgroundOverride = baseRenderer
        }

        // 1. 浅色外层主题残留必须清理，原生深色玻璃背景应恢复，且不可残留 themeStates。
        assertTrue(IslandExpandedMediaAmbientFlowHooker.themeStates.isEmpty())
        assertEquals(1, fixture.contentView.updateBackgroundBgCalls.size)
        assertEquals(fixture.expandedView to false, fixture.contentView.updateBackgroundBgCalls.single())

        // 2. 进度条高光抑制必须复位，并恢复到原始 headGlowAlpha。
        val seekBarState = IslandExpandedMediaAmbientFlowHooker.seekBarThemeStates[fixture.seekBar]
        assertNotNull(seekBarState)
        assertFalse(seekBarState!!.suppressHeadGlow)
        assertEquals(0.75f, fixture.seekBar.uHeadGlowAlpha, 0.001f)

        // 3. 原生流光视图已暂停且 alpha=0，Action.ATTACH 下双 holder 内层自定义背景均已挂载可见。
        assertEquals(0f, fixture.realMusicBg.alpha, 0.001f)
        assertEquals(0f, fixture.dummyMusicBg.alpha, 0.001f)
        assertEquals(1, fixture.realMusicBg.pauseCount)
        val realSlot = IslandExpandedMediaBackgroundSlotHost.findSlot(fixture.realMusicBg)
        val dummySlot = IslandExpandedMediaBackgroundSlotHost.findSlot(fixture.dummyMusicBg)
        assertEquals(View.VISIBLE, realSlot?.visibility)
        assertEquals(View.VISIBLE, dummySlot?.visibility)
        assertNotNull(realSlot?.drawable)
        assertNotNull(dummySlot?.drawable)

        // 4. dummyHolder 的初始 mediaBgTransYOffset（40f，高度 200）在 applyAppearance 时同步为 scaleY = 1.2f。
        assertEquals(0f, dummySlot!!.pivotY, 0.001f)
        assertEquals(1.2f, dummySlot.scaleY, 0.001f)
    }

    @Test
    fun `switching from custom background to custom ambient flow runs restore before applyMode and keeps flow view`() {
        val fixture = createHostFixture()
        val api = fixture.createNativeApi()
        IslandExpandedMediaAmbientFlowHooker.nativeApi = api
        val binder = fixture.binder

        prefs.values[RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE] =
            RootConstants.ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_LINEAR_GRADIENT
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
            IslandExpandedMediaAmbientFlowHooker.applyAppearance(binder, allowCoverColor = true)
            assertTrue(latch.await(3, TimeUnit.SECONDS))
            val deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
            while (
                IslandExpandedMediaBackgroundSlotHost.findSlot(fixture.realMusicBg)?.visibility != View.VISIBLE &&
                System.nanoTime() < deadlineNanos
            ) {
                ShadowLooper.idleMainLooper()
                Thread.sleep(2)
            }
            ShadowLooper.idleMainLooper()
        } finally {
            IslandExpandedMediaBackgroundController.testRenderBackgroundOverride = baseRenderer
        }
        assertNotNull(IslandExpandedMediaBackgroundSlotHost.findSlot(fixture.realMusicBg))

        // 切回默认背景并启用柔和流光（CUSTOM_FULL）：先 restore 再 applyMode + applyCardTheme。
        prefs.values[RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE] =
            RootConstants.ISLAND_EXPANDED_MEDIA_BACKGROUND_STYLE_DEFAULT
        prefs.values[RootConstants.KEY_HOOK_ISLAND_EXPANDED_MEDIA_AMBIENT_FLOW_MODE] =
            RootConstants.ISLAND_EXPANDED_MEDIA_AMBIENT_FLOW_MODE_CUSTOM_FULL

        IslandExpandedMediaAmbientFlowHooker.applyAppearance(binder, allowCoverColor = true)
        ShadowLooper.idleMainLooper()

        assertNull(
            "切回非自定义背景后内层自定义背景槽位必须移除",
            IslandExpandedMediaBackgroundSlotHost.findSlot(fixture.realMusicBg)
        )
        assertNull(IslandExpandedMediaBackgroundSlotHost.findSlot(fixture.dummyMusicBg))
        val binderState = IslandExpandedMediaAmbientFlowHooker.binderStates[binder]
        assertNotNull(binderState)
        assertTrue(
            "applyMode 应保留新建的柔和流光视图而非被晚到的 restore 清掉",
            binderState!!.customViews.values.any { it.parent != null }
        )
        assertEquals(2, fixture.binder.updateForegroundCalls.size)
    }

    @Test
    fun `nativeApi resolves optional pull down emitter and skips cleanly when optional members absent`() {
        val fixture = createHostFixture()
        val api = fixture.createNativeApi()
        assertNotNull(api.optionalPullDownEmitMethod)
        assertSame(fixture.dummyHolder, api.resolveEmitterDummyHolder(fixture.pullDownEmitter))

        val (action, extras) = api.extractPullDownEvent(
            "pull_down_type_update" to Bundle().apply {
                putFloat("pull_down_action_offset_y", 50f)
            }
        )!!
        assertEquals("pull_down_type_update", action)
        assertEquals(50f, extras!!.getFloat("pull_down_action_offset_y"), 0.001f)

        // 缺省可选类/字段的 ClassLoader 仍可正常构造 NativeApi。
        val minimalLoader = object : ClassLoader(fixture.classLoader) {
            override fun loadClass(name: String, resolve: Boolean): Class<*> {
                if (name == IslandExpandedMediaAmbientFlowHooker.PULL_DOWN_EMITTER_CLASS) {
                    throw ClassNotFoundException(name)
                }
                return super.loadClass(name, resolve)
            }
        }
        val minimalApi = NativeApi.create(minimalLoader)
        assertNull(minimalApi.optionalPullDownEmitMethod)
        assertEquals(9, minimalApi.hookMethods.size)
    }

    private class ColorStateListDrawableTint(color: Int) {
        val list: android.content.res.ColorStateList =
            android.content.res.ColorStateList.valueOf(color)
    }

    private fun createHostFixture(): HostFixture = HostFixture(activity)

    private class HostFixture(private val activity: Activity) {
        val expandedView = View(activity)
        val miniBar = View(activity)
        val contentView = FakeBaseContentView(activity, expandedView, miniBar)
        val realPlayer = FrameLayout(activity)
        val dummyPlayer = FrameLayout(activity)
        val realMusicBg = FakeMusicBgView(activity)
        val dummyMusicBg = FakeMusicBgView(activity)
        val seekBar = FakeSeekBar(activity)
        val dummySeekBar = FakeSeekBar(activity)
        val realHolder = FakeHolder(activity, realPlayer, realMusicBg, seekBar)
        val dummyHolder = FakeHolder(activity, dummyPlayer, dummyMusicBg, dummySeekBar)
        val mediaData = FakeMediaData("com.apple.android.music", true)
        val binder = FakeBinder(activity, realHolder, dummyHolder, mediaData)
        val pullDownEmitter = FakePullDownEmitter(dummyHolder)
        val classLoader: ClassLoader = FakeSystemUiClassLoader(activity.classLoader)

        init {
            val actionsId = activity.resources.getIdentifier("actions", "id", activity.packageName)
            val actionsIdResolved = if (actionsId != 0) actionsId else View.generateViewId()
            realPlayer.addView(realMusicBg)
            realPlayer.addView(View(activity).apply { id = actionsIdResolved })
            dummyPlayer.addView(dummyMusicBg)
            dummyPlayer.addView(View(activity).apply { id = actionsIdResolved })
            contentView.addView(expandedView)
            // realPlayer 挂到 contentView 下便于测试 light theme 与 miniBar 解析；dummyPlayer 保持独立。
            (contentView as ViewGroup).addView(realPlayer)

            realPlayer.measure(
                View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY)
            )
            realPlayer.layout(0, 0, 400, 200)
            dummyPlayer.measure(
                View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY)
            )
            dummyPlayer.layout(0, 0, 400, 200)
        }

        fun createNativeApi(): NativeApi = NativeApi.create(classLoader)
    }

    private class FakeSystemUiClassLoader(parent: ClassLoader) : URLClassLoader(emptyArray<URL>(), parent) {
        override fun loadClass(name: String, resolve: Boolean): Class<*> {
            return when (name) {
                IslandExpandedMediaAmbientFlowHooker.BINDER_CLASS -> FakeBinder::class.java
                "com.android.systemui.statusbar.notification.mediaisland.MiuiIslandMediaViewHolder" ->
                    FakeHolder::class.java
                IslandExpandedMediaAmbientFlowHooker.MUSIC_BG_VIEW_CLASS -> FakeMusicBgView::class.java
                "com.android.systemui.media.controls.shared.model.MediaData" -> FakeMediaData::class.java
                "miuix.mipalette.MiPalette" -> FakeMiPalette::class.java
                IslandExpandedMediaAmbientFlowHooker.SEEK_BAR_HEAD_ALPHA_LISTENER_CLASS ->
                    FakeHeadAlphaListener::class.java
                IslandExpandedMediaAmbientFlowHooker.BASE_CONTENT_VIEW_CLASS ->
                    FakeBaseContentView::class.java
                IslandExpandedMediaAmbientFlowHooker.EXPANDED_VIEW_CLASS -> View::class.java
                IslandExpandedMediaAmbientFlowHooker.MI_BLUR_COMPAT_CLASS -> FakeMiBlurCompat::class.java
                "miui.systemui.dynamicisland.R\$color" -> FakeRColor::class.java
                "miui.systemui.dynamicisland.R\$integer" -> FakeRInteger::class.java
                "miui.systemui.dynamicisland.R\$drawable" -> FakeRDrawable::class.java
                IslandExpandedMediaAmbientFlowHooker.PULL_DOWN_EMITTER_CLASS ->
                    FakePullDownEmitter::class.java
                else -> super.loadClass(name, resolve)
            }
        }
    }

    @Suppress("unused")
    private class FakeBinder(
        @JvmField val context: Context,
        @JvmField val holder: FakeHolder,
        @JvmField val dummyHolder: FakeHolder,
        @JvmField val mediaData: FakeMediaData
    ) {
        @JvmField
        var artWorkDrawable: Drawable = ColorDrawable(Color.RED)

        @JvmField
        var mediaBgTransYOffset: Float = 0f

        val updateForegroundCalls = mutableListOf<Any>()

        fun attach(holder: Any, dummyHolder: Any) = Unit
        fun bindMediaData(data: Any) = Unit
        fun detach() = Unit
        fun setAlbumImage(drawable: Drawable?) = Unit
        fun setSeamless(a: Any?, b: Boolean) = Unit
        fun updateForegroundColors(holder: Any) {
            updateForegroundCalls += holder
        }
    }

    @Suppress("unused")
    private class FakeHolder(
        context: Context,
        @JvmField val player: ViewGroup,
        @JvmField val mediaBgView: FakeMusicBgView,
        @JvmField val seekBar: FakeSeekBar
    ) {
        @JvmField val titleText = TextView(context)
        @JvmField val artistText = TextView(context)
        @JvmField val elapsedTimeView = TextView(context)
        @JvmField val totalTimeView = TextView(context)
        @JvmField val seamlessIcon = ImageView(context)
        @JvmField val albumView = View(context)
        @JvmField val albumImageView = ImageView(context)
        @JvmField val appIcon = ImageView(context)
        @JvmField val seamless = View(context)
        private val actions = listOf(ImageView(context))

        fun getActionList(): List<View> = actions
    }

    @Suppress("unused")
    private class FakeMusicBgView(context: Context) : View(context) {
        var pauseCount = 0
        fun start() = Unit
        fun resume() = Unit
        fun pause() {
            pauseCount++
        }
        fun setGradientColor(mainColor: Int, colors: IntArray) = Unit
    }

    @Suppress("unused")
    private class FakeSeekBar(context: Context) : View(context) {
        @JvmField val mPaint = Paint()
        @JvmField val runtimeShader: RuntimeShader? = null
        @JvmField var uHeadGlowAlpha: Float = 0.5f

        fun setForegroundPrimaryColor(color: Int) = Unit
        fun setBackgroundPrimaryColor(color: Int) = Unit
    }

    @Suppress("unused")
    private class FakeHeadAlphaListener(
        @JvmField val `this$0`: FakeSeekBar
    ) {
        fun onUpdate(a: Any?, b: Any?) = Unit
    }

    @Suppress("unused")
    private class FakeMediaData(
        @JvmField val packageName: String,
        @JvmField val isPlaying: Boolean
    )

    @Suppress("unused")
    private object FakeMiPalette {
        @JvmStatic
        fun init() = Unit

        @JvmStatic
        fun getPaletteColor(mainColor: Int, role: String, tone: Int): Int = mainColor
    }

    @Suppress("unused")
    private class FakeBaseContentView(
        context: Context,
        private val expanded: View,
        private val miniBarView: View
    ) : FrameLayout(context) {
        val updateBackgroundBgCalls = mutableListOf<Pair<View, Boolean>>()

        fun getExpandedView(): View = expanded
        fun getExpandedViewWidth(): Int = 400
        fun getExpandedViewHeight(): Int = 200
        fun getMiniBar(): View = miniBarView
        fun updateBackgroundBg(view: View, animate: Boolean) {
            updateBackgroundBgCalls += view to animate
        }
    }

    @Suppress("unused")
    private object FakeMiBlurCompat {
        @JvmStatic fun getBackgroundMaterialOpened(context: Context): Boolean = false
        @JvmStatic fun setMiViewBlurModeCompat(view: View, mode: Int) = Unit
        @JvmStatic fun clearMiBackgroundBlendColorCompat(view: View) = Unit
        @JvmStatic fun `setMiBackgroundBlendColors$default`(
            view: View,
            colors: IntArray,
            alpha: Float,
            mode: Int,
            extra: Any?
        ) = Unit
    }

    @Suppress("unused")
    private object FakeRColor {
        @JvmField val liveupdate_island_element_blend_shade_color_1: Int = 1
        @JvmField val liveupdate_island_element_blend_shade_color_2: Int = 2
        @JvmField val liveupdate_island_element_blend_shade_color_3: Int = 3
    }

    @Suppress("unused")
    private object FakeRInteger {
        @JvmField val blur_mode_linear_light: Int = 1
        @JvmField val blur_mode_lab: Int = 2
        @JvmField val blur_mode_pure: Int = 3
    }

    @Suppress("unused")
    private object FakeRDrawable {
        @JvmField val dynamic_island_liveupdate_background: Int = 1
    }

    @Suppress("unused")
    private class FakePullDownEmitter(
        @JvmField val `$dummyHolder`: FakeHolder
    ) {
        fun emit(event: Any, continuation: Any?): Any = Unit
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
