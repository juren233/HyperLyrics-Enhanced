/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.island

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import com.juren233.hyperlyricsenhanced.lyric.view.SpaceGateRichLyricLineView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IslandGaplessSeamPerfTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        IslandGaplessSeam.clearCache()
    }

    @After
    fun tearDown() {
        IslandGaplessSeam.clearCache()
    }

    @Test
    fun isActiveCachesSlotsAcrossCallsAndInvalidatesWhenDetachedOrRetagged() {
        val root = FrameLayout(context)
        val decoyBranch = FrameLayout(context)
        repeat(6) { decoyBranch.addView(View(context)) }
        root.addView(decoyBranch)

        val leftContainer = FrameLayout(context)
        val rightContainer = FrameLayout(context)
        val leftSlot = SpaceGateRichLyricLineView(context).apply {
            tag = IslandProbeUtils.LEFT_TEST_VIEW_TAG
            continuousSpaceGate = true
            seamOcclusion = false
        }
        val rightSlot = SpaceGateRichLyricLineView(context).apply {
            tag = IslandProbeUtils.RIGHT_TEST_VIEW_TAG
            continuousSpaceGate = true
            seamOcclusion = false
        }
        leftContainer.addView(leftSlot)
        rightContainer.addView(rightSlot)
        root.addView(leftContainer)
        root.addView(rightContainer)

        // 首次调用需要遍历树找槽位，结果准确
        assertTrue(IslandGaplessSeam.isActive(root))
        assertEquals(1, IslandGaplessSeam.slotFindTraversalsForTest)

        // 连续调用 10 次均命中 slotCache，不再走 findViewWithTag 遍历
        repeat(10) {
            assertTrue(IslandGaplessSeam.isActive(root))
        }
        assertEquals("命中缓存不应再遍历树找槽位", 1, IslandGaplessSeam.slotFindTraversalsForTest)

        // 状态变更（例如其中一槽打开 seamOcclusion）依然实时生效，因为只缓存 View 引用而非布尔结果
        rightSlot.seamOcclusion = true
        assertFalse(IslandGaplessSeam.isActive(root))
        assertEquals(1, IslandGaplessSeam.slotFindTraversalsForTest)
        rightSlot.seamOcclusion = false
        assertTrue(IslandGaplessSeam.isActive(root))
        assertEquals(1, IslandGaplessSeam.slotFindTraversalsForTest)

        // 槽位从树中移除时应立刻检测到并失效缓存、回退遍历并返回 false
        leftContainer.removeView(leftSlot)
        assertFalse(IslandGaplessSeam.isActive(root))
        assertEquals(2, IslandGaplessSeam.slotFindTraversalsForTest)

        // 重新挂回并替换不同 tag 时同样自动失效
        leftContainer.addView(leftSlot)
        assertTrue(IslandGaplessSeam.isActive(root))
        assertEquals(3, IslandGaplessSeam.slotFindTraversalsForTest)
        rightSlot.tag = "other_tag"
        assertFalse(IslandGaplessSeam.isActive(root))
        assertEquals(4, IslandGaplessSeam.slotFindTraversalsForTest)
    }
}
