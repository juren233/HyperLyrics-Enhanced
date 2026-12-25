/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.island

import android.app.Activity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class IslandAlbumCoverRotationControllerTest {

    @After
    fun tearDown() {
        IslandAlbumCoverRotationController.setScreenInteractive(true)
        IslandAlbumCoverRotationController.setPlaybackActive(true)
        IslandAlbumCoverRotationController.cleanup()
    }

    @Test
    fun `shouldRunAnimator requires playback interactive attached and shown`() {
        assertTrue(IslandAlbumCoverRotationController.shouldRunAnimator(true, true, true, true))
        assertFalse(IslandAlbumCoverRotationController.shouldRunAnimator(false, true, true, true))
        assertFalse(IslandAlbumCoverRotationController.shouldRunAnimator(true, false, true, true))
        assertFalse(IslandAlbumCoverRotationController.shouldRunAnimator(true, true, false, true))
        assertFalse(IslandAlbumCoverRotationController.shouldRunAnimator(true, true, true, false))
    }

    @Test
    fun `real and fake views share a single rotation phase across handoff without resetting to zero`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val root = FrameLayout(activity)
        val realView = ImageView(activity).apply {
            visibility = View.VISIBLE
            layout(0, 0, 80, 80)
        }
        val fakeView = ImageView(activity).apply {
            visibility = View.VISIBLE
            layout(0, 0, 80, 80)
        }
        root.addView(realView)
        activity.setContentView(root)

        // 1) realView 启动并转至 135°
        IslandAlbumCoverRotationController.attach(realView)
        val sharedAnimator = IslandAlbumCoverRotationController.sharedAnimatorForTest
        assertNotNull("Expected shared animator to start", sharedAnimator)
        assertTrue(sharedAnimator!!.isStarted)
        assertFalse(sharedAnimator.isPaused)

        IslandAlbumCoverRotationController.setSharedAngleForTest(135f)
        IslandAlbumCoverRotationController.syncViewAngle(realView)
        assertEquals(135f, realView.rotation, 0.001f)

        // 2) realView 隐藏：共享动画暂停且保留 135°
        realView.visibility = View.INVISIBLE
        IslandAlbumCoverRotationController.attach(realView)
        assertTrue("All views hidden must pause shared animator", sharedAnimator.isPaused)
        assertEquals(135f, IslandAlbumCoverRotationController.sharedAngleDegForTest, 0.001f)

        // 3) fakeView 挂载显示：立即继承 135° 且复用同一个共享动画实例
        root.addView(fakeView)
        IslandAlbumCoverRotationController.attach(fakeView)
        assertSame(sharedAnimator, IslandAlbumCoverRotationController.sharedAnimatorForTest)
        assertFalse("Visible fakeView must resume shared animator", sharedAnimator.isPaused)
        assertEquals(135f, fakeView.rotation, 0.001f)

        // 4) fakeView 推进至 210°（与 realView 共享相位）
        IslandAlbumCoverRotationController.setSharedAngleForTest(210f)
        IslandAlbumCoverRotationController.syncViewAngle(fakeView)
        assertEquals(210f, fakeView.rotation, 0.001f)

        // 5) fakeView 卸载：自身归零但绝不重置共享相位
        root.removeView(fakeView)
        assertEquals(0f, fakeView.rotation, 0.001f)
        assertTrue("No visible view left must pause shared animator", sharedAnimator.isPaused)
        assertEquals(210f, IslandAlbumCoverRotationController.sharedAngleDegForTest, 0.001f)

        // 6) realView 恢复显示：零跳变紧接 fakeView 最新角度 210°
        realView.visibility = View.VISIBLE
        IslandAlbumCoverRotationController.attach(realView)
        assertFalse(sharedAnimator.isPaused)
        assertEquals(210f, realView.rotation, 0.001f)
    }

    @Test
    fun `single view detach and reattach preserves shared angle while full unregister resets it`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val root = FrameLayout(activity)
        val imageView = ImageView(activity).apply {
            visibility = View.VISIBLE
            layout(0, 0, 80, 80)
        }
        root.addView(imageView)
        activity.setContentView(root)

        IslandAlbumCoverRotationController.attach(imageView)
        IslandAlbumCoverRotationController.setSharedAngleForTest(162f)
        IslandAlbumCoverRotationController.syncViewAngle(imageView)

        // 视图暂时从窗口 detach（未调用 controller.detach）再重挂：不得归零
        root.removeView(imageView)
        assertEquals(0f, imageView.rotation, 0.001f)
        assertEquals(162f, IslandAlbumCoverRotationController.sharedAngleDegForTest, 0.001f)

        root.addView(imageView)
        assertEquals(162f, imageView.rotation, 0.001f)
        assertEquals(162f, IslandAlbumCoverRotationController.sharedAngleDegForTest, 0.001f)

        // 用户切走旋转样式（controller.detach 清空受管集合）：取消共享动画并归零
        IslandAlbumCoverRotationController.detach(imageView)
        assertNull(IslandAlbumCoverRotationController.sharedAnimatorForTest)
        assertEquals(0f, IslandAlbumCoverRotationController.sharedAngleDegForTest, 0.001f)
        assertEquals(0f, imageView.rotation, 0.001f)
    }

    @Test
    fun `screen off and playback pause pause shared animator and resume seamlessly without resetting angle`() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val imageView = ImageView(activity).apply {
            visibility = View.VISIBLE
            layout(0, 0, 80, 80)
        }
        activity.setContentView(imageView)

        IslandAlbumCoverRotationController.attach(imageView)
        val animator = IslandAlbumCoverRotationController.sharedAnimatorForTest!!
        assertTrue(animator.isStarted)
        assertFalse(animator.isPaused)

        IslandAlbumCoverRotationController.setSharedAngleForTest(135f)
        IslandAlbumCoverRotationController.syncViewAngle(imageView)

        // 息屏暂停
        IslandAlbumCoverRotationController.setScreenInteractive(false)
        assertFalse(IslandAlbumCoverRotationController.isScreenInteractiveForTest)
        assertTrue("Screen off must pause shared animator", animator.isPaused)
        assertEquals(135f, IslandAlbumCoverRotationController.sharedAngleDegForTest, 0.001f)

        // 亮屏无缝续转
        IslandAlbumCoverRotationController.setScreenInteractive(true)
        assertTrue(IslandAlbumCoverRotationController.isScreenInteractiveForTest)
        assertFalse("Screen on must resume shared animator", animator.isPaused)
        assertEquals(135f, imageView.rotation, 0.001f)

        // 播放暂停
        IslandAlbumCoverRotationController.setPlaybackActive(false)
        assertTrue("Playback pause must pause shared animator", animator.isPaused)
        assertEquals(135f, IslandAlbumCoverRotationController.sharedAngleDegForTest, 0.001f)

        // 恢复播放无缝续转
        IslandAlbumCoverRotationController.setPlaybackActive(true)
        assertFalse("Playback resume must resume shared animator", animator.isPaused)
        assertEquals(135f, imageView.rotation, 0.001f)
    }
}
