/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.mediacard.island.background

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Resources
import android.graphics.Outline
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import androidx.constraintlayout.widget.ConstraintLayout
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
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class IslandExpandedMediaBackgroundSlotHostTest {
    private lateinit var activity: Activity

    @Before
    fun setUp() {
        IslandExpandedMediaBackgroundSlotHost.releaseAll()
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    }

    @After
    fun tearDown() {
        IslandExpandedMediaBackgroundSlotHost.releaseAll()
    }

    @Test
    fun `ensureSlot inserts non-interactive ImageView right after anchor with zero padding and constraint fill`() {
        val player = ConstraintLayout(activity)
        val anchor = View(activity)
        val foreground = View(activity)
        val anchorParams = ConstraintLayout.LayoutParams(0, 0).apply {
            leftToLeft = ConstraintLayout.LayoutParams.PARENT_ID
            topToTop = ConstraintLayout.LayoutParams.PARENT_ID
            rightToRight = ConstraintLayout.LayoutParams.PARENT_ID
            bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
            setMargins(12, 12, 12, 12)
        }
        player.addView(anchor, anchorParams)
        player.addView(foreground)

        val slot = IslandExpandedMediaBackgroundSlotHost.ensureSlot(player, anchor)
        assertNotNull(slot)
        slot!!

        assertEquals(1, player.indexOfChild(slot))
        assertEquals(2, player.indexOfChild(foreground))
        assertSame("原 MusicBgView 必须保留在容器内", player, anchor.parent)
        assertEquals(IslandExpandedMediaBackgroundSlotHost.CUSTOM_BACKGROUND_VIEW_TAG, slot.tag)
        assertFalse(slot.isClickable)
        assertFalse(slot.isFocusable)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, slot.importantForAccessibility)
        assertEquals(0, slot.paddingLeft)
        assertEquals(0, slot.paddingTop)
        assertEquals(0, slot.paddingRight)
        assertEquals(0, slot.paddingBottom)
        assertEquals(ImageView.ScaleType.FIT_XY, slot.scaleType)
        assertTrue(slot.clipToOutline)
        assertEquals(View.INVISIBLE, slot.visibility)

        val slotLp = slot.layoutParams as ConstraintLayout.LayoutParams
        assertEquals(0, slotLp.width)
        assertEquals(0, slotLp.height)
        assertEquals(ConstraintLayout.LayoutParams.PARENT_ID, slotLp.leftToLeft)
        assertEquals(ConstraintLayout.LayoutParams.PARENT_ID, slotLp.topToTop)
        assertEquals(ConstraintLayout.LayoutParams.PARENT_ID, slotLp.rightToRight)
        assertEquals(ConstraintLayout.LayoutParams.PARENT_ID, slotLp.bottomToBottom)
        assertEquals(0, slotLp.leftMargin)
        assertEquals(0, slotLp.topMargin)
        assertEquals(0, slotLp.rightMargin)
        assertEquals(0, slotLp.bottomMargin)

        IslandExpandedMediaBackgroundSlotHost.prepareSlot(slot)
        assertEquals(View.VISIBLE, slot.visibility)
    }

    @Test
    fun `ensureSlot falls back to MATCH_PARENT FrameLayout params and removes orphan tagged views`() {
        val player = FrameLayout(activity)
        val anchor = View(activity)
        val orphan = ImageView(activity).apply {
            tag = IslandExpandedMediaBackgroundSlotHost.CUSTOM_BACKGROUND_VIEW_TAG
        }
        player.addView(
            anchor,
            FrameLayout.LayoutParams(100, 80).apply { setMargins(8, 8, 8, 8) }
        )
        player.addView(orphan)

        val slot = IslandExpandedMediaBackgroundSlotHost.ensureSlot(player, anchor)!!

        assertNull("孤立残留视图应被清理", orphan.parent)
        assertNotSame(orphan, slot)
        val lp = slot.layoutParams as FrameLayout.LayoutParams
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, lp.width)
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, lp.height)
        assertEquals(0, lp.leftMargin)
        assertEquals(0, lp.topMargin)
        assertEquals(0, lp.rightMargin)
        assertEquals(0, lp.bottomMargin)
    }

    @Test
    fun `ensureSlot uses SystemUI media_control_bg_radius when present and falls back to anchor outline otherwise`() {
        val fakeRadiusId = 0x7f070001
        val fakeResources = object : Resources(
            activity.resources.assets,
            activity.resources.displayMetrics,
            activity.resources.configuration
        ) {
            override fun getIdentifier(name: String?, defType: String?, defPackage: String?): Int {
                return if (
                    name == "media_control_bg_radius" &&
                    defType == "dimen" &&
                    defPackage == "com.android.systemui"
                ) {
                    fakeRadiusId
                } else {
                    super.getIdentifier(name, defType, defPackage)
                }
            }

            override fun getDimension(id: Int): Float {
                return if (id == fakeRadiusId) 42f else super.getDimension(id)
            }
        }
        val themedContext = object : ContextWrapper(activity) {
            override fun getResources(): Resources = fakeResources
        }
        val playerWithDimen = FrameLayout(themedContext)
        val anchorWithDimen = View(themedContext)
        playerWithDimen.addView(anchorWithDimen)

        val slotWithDimen = IslandExpandedMediaBackgroundSlotHost.ensureSlot(playerWithDimen, anchorWithDimen)!!
        slotWithDimen.layout(0, 0, 300, 150)
        val outline = Outline()
        slotWithDimen.outlineProvider.getOutline(slotWithDimen, outline)
        assertEquals(42f, outline.radius, 0.01f)

        // 资源不存在时回退 anchor.outlineProvider。
        val customOutlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, 18f)
            }
        }
        val playerFallback = FrameLayout(activity)
        val anchorFallback = View(activity).apply { outlineProvider = customOutlineProvider }
        playerFallback.addView(anchorFallback)
        val slotFallback = IslandExpandedMediaBackgroundSlotHost.ensureSlot(playerFallback, anchorFallback)!!
        assertSame(customOutlineProvider, slotFallback.outlineProvider)
    }

    @Test
    fun `layout size change triggers invalidateOutline and size callback and releaseSlot detaches cleanly`() {
        val player = FrameLayout(activity)
        val anchor = View(activity)
        player.addView(anchor)
        activity.setContentView(player)
        val sizeCalls = AtomicInteger()
        var invalidated = false

        val outlineTestSlot = IslandExpandedMediaBackgroundSlotHost.ensureSlot(player, anchor)!!
        IslandExpandedMediaBackgroundSlotHost.setOnSizeChanged(outlineTestSlot) {
            sizeCalls.incrementAndGet()
        }
        outlineTestSlot.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                invalidated = true
                outline.setRoundRect(0, 0, view.width, view.height, 24f)
            }
        }
        outlineTestSlot.layout(0, 0, 320, 160)
        assertTrue("尺寸变化必须触发 invalidateOutline/轮廓刷新", invalidated)
        assertEquals(1, sizeCalls.get())

        outlineTestSlot.scaleX = 1.1f
        outlineTestSlot.scaleY = 1.35f
        IslandExpandedMediaBackgroundSlotHost.releaseSlot(outlineTestSlot)
        assertNull(outlineTestSlot.parent)
        assertEquals(1f, outlineTestSlot.scaleX, 0.001f)
        assertEquals(1f, outlineTestSlot.scaleY, 0.001f)
        assertEquals(View.INVISIBLE, outlineTestSlot.visibility)
    }
}
