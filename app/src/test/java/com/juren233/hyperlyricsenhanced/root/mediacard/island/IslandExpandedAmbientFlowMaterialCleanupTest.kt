/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.mediacard.island

import android.app.Activity
import android.content.Context
import android.view.View
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Method

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class IslandExpandedAmbientFlowMaterialCleanupTest {
    private lateinit var view: View

    @Before
    fun setUp() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        view = View(activity)
        FakeGlassCompat.reset()
    }

    @Test
    fun `clearNotificationGlassMaterial invokes cached setMiViewMaterialType with zero when available`() {
        val methods = createMethods(withGlassMethods = true)

        methods.clearNotificationGlassMaterial(view)

        assertEquals(listOf(0 to view), FakeGlassCompat.materialTypeCalls)
    }

    @Test
    fun `clearNotificationGlassMaterial is a safe no-op when glass methods are absent`() {
        val methods = createMethods(withGlassMethods = false)

        methods.clearNotificationGlassMaterial(view)

        assertEquals(emptyList<Pair<Int, View>>(), FakeGlassCompat.materialTypeCalls)
    }

    @Test
    fun `clearNotificationGlassMaterial catches reflection invocation exceptions`() {
        FakeGlassCompat.throwOnMaterialType = true
        val methods = createMethods(withGlassMethods = true)

        methods.clearNotificationGlassMaterial(view)
    }

    private fun createMethods(withGlassMethods: Boolean): ExpandedBackgroundMethods {
        val dummyMethod: Method = FakeGlassCompat::class.java.getDeclaredMethod("noop")
        val glassMethods = if (withGlassMethods) {
            NotificationGlassMethods(
                getBackgroundBlurOpened = dummyMethod,
                setMiViewBlurMode = dummyMethod,
                clearMiBackgroundBlendColor = dummyMethod,
                setMiBackgroundBlendColors = dummyMethod,
                setMiViewMaterialType = FakeGlassCompat::class.java.getDeclaredMethod(
                    "setMiViewMaterialTypeCompat",
                    Int::class.javaPrimitiveType,
                    View::class.java,
                ),
                setMiGlass = dummyMethod,
            )
        } else {
            null
        }
        return ExpandedBackgroundMethods(
            updateBackgroundBg = dummyMethod,
            clearBionicsMaterialMethod = null,
            notificationGlassMethods = glassMethods,
            getMiniBar = dummyMethod,
            isBackgroundOpened = dummyMethod,
            setMiViewBlurMode = dummyMethod,
            clearMiBackgroundBlendColor = dummyMethod,
            setMiBackgroundBlendColors = dummyMethod,
            liveUpdateBlendColor1Id = 0,
            liveUpdateBlendColor2Id = 0,
            liveUpdateBlendColor3Id = 0,
            blurModeLinearLightId = 0,
            blurModeLabId = 0,
            blurModePureId = 0,
            liveUpdateBackgroundDrawableId = 0,
        )
    }

    private object FakeGlassCompat {
        val materialTypeCalls = mutableListOf<Pair<Int, View>>()
        var throwOnMaterialType = false

        fun reset() {
            materialTypeCalls.clear()
            throwOnMaterialType = false
        }

        @JvmStatic
        fun noop() = Unit

        @JvmStatic
        @Suppress("unused")
        fun getBackgroundBlurOpened(@Suppress("UNUSED_PARAMETER") context: Context): Boolean = true

        @JvmStatic
        fun setMiViewMaterialTypeCompat(type: Int, view: View) {
            if (throwOnMaterialType) error("simulated glass api failure")
            materialTypeCalls += type to view
        }
    }
}
