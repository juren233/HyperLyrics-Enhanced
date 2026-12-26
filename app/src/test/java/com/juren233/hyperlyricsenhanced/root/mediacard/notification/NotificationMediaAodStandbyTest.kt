/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.app.Activity
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Insets
import android.graphics.Outline
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.BatteryManager
import android.os.Bundle
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.text.TextUtils
import android.view.Display
import android.view.DisplayCutout
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.lyric.AppleLyricsBlurPolicy
import com.juren233.hyperlyricsenhanced.common.lyric.LyricMetadataKeys
import com.juren233.hyperlyricsenhanced.common.media.MediaMetadataHelper
import com.juren233.hyperlyricsenhanced.common.media.NextTrackMetadataCache
import com.juren233.hyperlyricsenhanced.lyric.model.LyricWord
import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.model.Song
import com.juren233.hyperlyricsenhanced.lyric.model.lyricMetadataOf
import com.juren233.hyperlyricsenhanced.lyric.view.SongPreprocessor
import com.juren233.hyperlyricsenhanced.lyric.view.line.InterludeDotsAnchor
import com.juren233.hyperlyricsenhanced.lyric.view.line.interludeDotsWidth
import com.juren233.hyperlyricsenhanced.lyric.view.line.resolveInterludeDotsAnchorX
import com.juren233.hyperlyricsenhanced.lyric.view.line.resolveInterludeDotsStartX
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderNextTrackFrame
import com.juren233.hyperlyricsenhanced.root.LyriconDataBridge
import com.juren233.hyperlyricsenhanced.root.LyricsAvailability
import com.juren233.hyperlyricsenhanced.root.mediacard.background.AppleLyricsFlowRenderer
import com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaFlowArtwork
import com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaFlowBackgroundView
import com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaFlowTimeline
import com.juren233.hyperlyricsenhanced.root.mediacard.background.SharedAmbientFlowClock
import com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaFlowTone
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [37])
class NotificationMediaAodStandbyTest {

    private lateinit var activity: Activity
    private lateinit var prefs: SharedPreferences
    private lateinit var rootContainer: FrameLayout
    private lateinit var player: FrameLayout
    /** 强引用持有注册进 `WeakHashMap` 的测试键，避免 CI GC 提前回收条目。 */
    private val retainedWeakMapKeys = mutableListOf<Any>()

    private fun registerControllerState(state: ControllerState, key: Any = Any()): Any {
        retainedWeakMapKeys += key
        NotificationMediaAodLyricHooker.states[key] = state
        return key
    }

    private fun registerAodPluginState(key: Any, state: AodPluginState) {
        retainedWeakMapKeys += key
        NotificationMediaAodLyricHooker.aodPluginStates[key] = state
    }

    @Before
    fun setUp() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        SharedAmbientFlowClock.resetForTest()
        StandbyAnimatedCoverRepository.awaitIdleForTest()
        StandbyAnimatedCoverRepository.resetDiskCacheForTest()
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        shadowOf(activity.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(true)
        prefs = activity.getSharedPreferences("standby_test_prefs", Context.MODE_PRIVATE)
        prefs.edit()
            .clear()
            .putInt(
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ORIENTATION,
                RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE,
            )
            .commit()
        rootContainer = FrameLayout(activity)
        player = FrameLayout(activity).apply {
            layoutParams = FrameLayout.LayoutParams(400, 200)
        }
        rootContainer.addView(player, FrameLayout.LayoutParams(400, 200))
        activity.setContentView(rootContainer)
        rootContainer.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
        )
        rootContainer.layout(0, 0, 1080, 2400)
    }

    @After
    fun tearDown() {
        AppleLyricsFlowRenderer.onLifecycleForTest = null
        NotificationMediaAodLyricHooker.releaseAll()
        StandbyAnimatedCoverRepository.awaitIdleForTest()
        StandbyAnimatedCoverRepository.resetDiskCacheForTest()
        retainedWeakMapKeys.clear()
        LyriconDataBridge.clearState()
    }

    @Test
    fun `standby root swaps canvas dimensions and rotates 90 degrees in portrait host`() {
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            standby.root.updateOrientationMode(RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE)
            rootContainer.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            rootContainer.layout(0, 0, 1080, 2400)

            assertEquals(1080, standby.root.width)
            assertEquals(2400, standby.root.height)
            // 背景流光层（morphFrame.landscapeCanvas）锁定正立竖屏画布 1080x2400 / 0°，
            // 前景封面与内容层仍按横屏策略互换宽高并旋转 +90°。
            assertEquals(1080, standby.root.landscapeCanvas.width)
            assertEquals(2400, standby.root.landscapeCanvas.height)
            assertEquals(0f, standby.root.landscapeCanvas.rotation, 0.001f)
            assertEquals(2400, standby.root.heroCoverLayer.heroCanvas.width)
            assertEquals(1080, standby.root.heroCoverLayer.heroCanvas.height)
            assertEquals(90f, standby.root.heroCoverLayer.heroCanvas.rotation, 0.001f)
            assertEquals(2400, standby.root.contentMorphFrame.landscapeCanvas.width)
            assertEquals(1080, standby.root.contentMorphFrame.landscapeCanvas.height)
            assertEquals(90f, standby.root.contentMorphFrame.landscapeCanvas.rotation, 0.001f)
            assertFalse(standby.root.isClickable)
            assertFalse(standby.root.isFocusable)
        } finally {
            standby.release()
        }
    }

    @Test
    fun `standby overlay binds multiline lyrics with word sync, duet alignment, and releases flow renderer`() {
        val createdRenderers = mutableListOf<AppleLyricsFlowRenderer>()
        val releasedRenderers = mutableListOf<AppleLyricsFlowRenderer>()
        AppleLyricsFlowRenderer.onLifecycleForTest = { renderer, created ->
            if (created) createdRenderers += renderer else releasedRenderers += renderer
        }

        LyriconDataBridge.updateSong(
            Song(
                id = "standby-song",
                name = "Night Drive",
                artist = "Luna",
                lyrics = listOf(
                    RichLyricLine(
                        begin = 1_000,
                        end = 4_000,
                        text = "First line",
                        translation = "第一句",
                        words = listOf(
                            LyricWord(begin = 1_000, end = 2_000, duration = 1_000, text = "First "),
                            LyricWord(begin = 2_000, end = 4_000, duration = 2_000, text = "line"),
                        ),
                    ),
                    RichLyricLine(
                        begin = 4_000,
                        end = 8_000,
                        text = "Second duet line",
                        isAlignedRight = true,
                    ),
                    RichLyricLine(
                        begin = 8_000,
                        end = 12_000,
                        text = "Third line",
                    ),
                ),
            )
        )
        LyriconDataBridge.updatePosition(2_000)

        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        val state = ControllerState(
            fullAod = true,
            aodActive = true,
            playing = true,
            standbyOverlay = standby,
        )
        registerControllerState(state)

        val style = lockScreenAodTextStyle(prefs).copy(
            lockScreenStyle = RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
            duetLyrics = true,
            translationDisplayMode = RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_TRANSLATION,
        )
        val timeline = LyriconDataBridge.timelineSnapshot()
        val (prepared, activeIndex) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
            timeline = timeline,
            style = style,
            playerPackageName = "com.example.music",
            context = activity,
            prefsOverride = prefs,
        )

        standby.bind(
            title = "Night Drive",
            artist = "Luna",
            packageName = "com.example.music",
            artworkIcon = null,
            fallbackAlbumDrawable = null,
            timeline = timeline,
            preparedLines = prepared,
            activeIndex = activeIndex,
            style = style,
            simplifyTraditional = false,
            removeCjkSpaces = false,
            playing = true,
            aodActive = true,
            mainTypeface = null,
            secondaryTypeface = null,
        )

        assertEquals("Night Drive", standby.titleView.text.toString())
        assertEquals("Luna", standby.artistView.text.toString())
        assertEquals(3, standby.lyricsColumn.childCount)
        assertEquals(0, activeIndex)
        assertTrue("playing 状态下 Standby 应持绘制唤醒锁", standby.drawWakeLock.isHeld)
        assertEquals(1f, standby.lyricsColumn.getChildAt(0).alpha, 0.001f)
        assertEquals(
            StandbyAodPolicy.alphaForDistance(1),
            standby.lyricsColumn.getChildAt(1).alpha,
            0.001f,
        )
        assertEquals(
            StandbyAodPolicy.alphaForDistance(2),
            standby.lyricsColumn.getChildAt(2).alpha,
            0.001f,
        )

        val currentItem = standby.lyricsColumn.getChildAt(0) as LinearLayout
        val mainWordView = currentItem.getChildAt(0) as AodWordSyncTextView
        assertTrue("Standby 当前句默认内置逐字效果", mainWordView.hasWordSync)
        assertEquals(1, createdRenderers.size)

        // 切为隐藏/亮屏清理时应释放唤醒锁、流光渲染器并摘除覆盖层。
        NotificationMediaAodLyricHooker.hideLockScreenOverlays()
        shadowOf(Looper.getMainLooper()).idle()
        // 亮屏广播走退场动画：先进入退场，动画结束后才释放并置空。
        assertTrue(standby.isExiting)
        assertSame(standby, state.standbyOverlay)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(StandbyAodPolicy.EXIT_DURATION_MS + 150L))
        assertNull(state.standbyOverlay)
        assertFalse(standby.drawWakeLock.isHeld)
        assertNull(standby.root.parent)
        assertEquals(1, releasedRenderers.size)
        assertTrue(releasedRenderers.first().isReleasedForTest)
    }

    @Test
    fun `switching between card overlay and standby overlay leaves no overlap and restores actions`() {
        val actionView = View(activity).apply { visibility = View.INVISIBLE }
        val cardOverlay = createMinimalCardOverlay()
        val state = ControllerState(
            fullAod = true,
            aodActive = true,
            playing = true,
            overlay = cardOverlay,
        ).apply {
            actionVisibilities[actionView] = View.VISIBLE
        }
        registerControllerState(state)

        // 切到 Standby：卡片覆盖层被移除、actions 还原、原 player 高度未被 Standby 改动。
        NotificationMediaAodLyricHooker.restoreActions(state)
        NotificationMediaAodLyricHooker.removeLockScreenCardOverlay(state)
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        state.standbyOverlay = standby

        assertEquals(View.VISIBLE, actionView.visibility)
        assertNull(state.overlay)
        assertNull(cardOverlay.root.parent)
        assertNotNull(standby.root.parent)
        assertEquals(200, player.layoutParams.height)

        // 再切回卡片模式或 releaseAll：Standby 被完整释放。
        NotificationMediaAodLyricHooker.removeStandbyOverlay(state)
        assertNull(state.standbyOverlay)
        assertNull(standby.root.parent)
    }

    @Test
    fun `standby degrades gracefully in plain text mode without timeline`() {
        LyriconDataBridge.updateLyric("单行纯文本歌词")
        val timeline = LyriconDataBridge.timelineSnapshot()
        val style = lockScreenAodTextStyle(prefs).copy(
            lockScreenStyle = RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
        )
        val (prepared, activeIndex) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
            timeline = timeline,
            style = style,
            playerPackageName = "com.example.music",
            context = activity,
            prefsOverride = prefs,
        )
        assertEquals(1, prepared.size)
        assertEquals(0, activeIndex)
        assertEquals("单行纯文本歌词", prepared[0].content.main)
    }

    @Test
    fun `disabled interlude animation keeps three static bullets during intro and mid-song gaps`() {
        LyriconDataBridge.updateSong(
            Song(
                id = "static-dots",
                name = "Static dots",
                artist = "Composer",
                lyrics = listOf(
                    RichLyricLine(begin = 0, end = 10_000, text = ""),
                    RichLyricLine(begin = 10_000, end = 14_000, text = "First"),
                    RichLyricLine(begin = 26_000, end = 30_000, text = "Second"),
                ),
            )
        )
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            for ((position, expectedIndex) in listOf(3_000L to 0, 18_000L to 1)) {
                LyriconDataBridge.updatePosition(position)
                for (animated in listOf(true, false, true)) {
                    val style = standbyStyle().copy(standbyInterludeDots = animated, standbyWordSyncEffect = true)
                    val (lines, index) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
                        timeline = LyriconDataBridge.timelineSnapshot(),
                        style = style,
                        playerPackageName = "com.example.music",
                        context = activity,
                        prefsOverride = prefs,
                    )
                    assertEquals(expectedIndex, index)
                    assertTrue(lines[index].isInterlude)
                    bindManual(standby, lines, index, style)
                    val row = standby.lyricsColumn.getChildAt(index) as LinearLayout
                    val main = row.getChildAt(0) as AodWordSyncTextView
                    assertEquals("•••", main.text.toString())
                    assertEquals(View.VISIBLE, main.visibility)
                    assertEquals(animated, main.interludePlaceholderMode)
                    assertEquals(animated, main.isInterludeIndicator)
                    if (!animated) assertFalse(main.hasWordSync)
                }
            }
        } finally {
            standby.release()
        }
    }

    @Test
    fun `standby respects pure music placeholder hide toggle and interlude dots`() {
        LyriconDataBridge.updateSong(
            Song(
                id = "interlude-song",
                name = "Intro Track",
                artist = "Composer",
                lyrics = listOf(
                    RichLyricLine(begin = 0, end = 10_000, text = ""),
                    RichLyricLine(begin = 10_000, end = 14_000, text = "Real lyric"),
                ),
            )
        )
        LyriconDataBridge.updatePosition(3_000)
        val timeline = LyriconDataBridge.timelineSnapshot()
        val style = lockScreenAodTextStyle(prefs).copy(
            lockScreenStyle = RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
        )
        val (prepared, activeIndex) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
            timeline = timeline,
            style = style,
            playerPackageName = "com.example.music",
            context = activity,
            prefsOverride = prefs,
        )
        assertEquals(0, activeIndex)
        assertTrue(prepared[0].isInterlude)
        assertEquals(2, prepared.size)
        assertEquals("Real lyric", prepared[1].content.main)

        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        standby.bind(
            title = "Intro Track",
            artist = "Composer",
            packageName = "com.example.music",
            artworkIcon = null,
            fallbackAlbumDrawable = null,
            timeline = timeline,
            preparedLines = prepared,
            activeIndex = activeIndex,
            style = style,
            simplifyTraditional = false,
            removeCjkSpaces = false,
            playing = true,
            aodActive = true,
            mainTypeface = null,
            secondaryTypeface = null,
        )
        val interludeItem = standby.lyricsColumn.getChildAt(0) as LinearLayout
        val mainWordView = interludeItem.getChildAt(0) as AodWordSyncTextView
        assertTrue("前奏/间奏当前行应启用灵动圆点指示器", mainWordView.isInterludeIndicator)
        assertEquals(
            LyricMetadataKeys.INSTRUMENTAL,
            timeline.lines[0].metadata?.keys?.firstOrNull { it == LyricMetadataKeys.INSTRUMENTAL },
        )
        standby.release()
    }

    @Test
    fun `switching songs consumes pending scroll when lyricsViewport dimensions stay unchanged`() {
        val style = lockScreenAodTextStyle(prefs).copy(
            lockScreenStyle = RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
        )
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        fun layoutRoot() {
            rootContainer.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            rootContainer.layout(0, 0, 1080, 2400)
        }
        try {
            val song1Lines = (0 until 10).map { idx ->
                RichLyricLine(
                    begin = (idx + 1) * 3_000L,
                    end = (idx + 2) * 3_000L,
                    text = "Song1 Line $idx",
                )
            }
            LyriconDataBridge.updateSong(Song(id = "song-1", name = "Song 1", artist = "Artist 1", lyrics = song1Lines))
            LyriconDataBridge.updatePosition(22_000L) // index 6
            val t1 = LyriconDataBridge.timelineSnapshot()
            val (p1, idx1) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
                timeline = t1,
                style = style,
                playerPackageName = "com.example.music",
                context = activity,
                prefsOverride = prefs,
            )
            standby.bind(
                title = "Song 1",
                artist = "Artist 1",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = t1,
                preparedLines = p1,
                activeIndex = idx1,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            layoutRoot()
            val song1TranslationY = standby.lyricsColumn.translationY
            assertTrue("Song 1 应向下滚动到较深行: translationY=$song1TranslationY", song1TranslationY < -50f)

            val viewportWidthBefore = standby.lyricsViewport.width
            val viewportHeightBefore = standby.lyricsViewport.height

            // 切换到新歌并定位到第 5 行（index 4），lyricsViewport 尺寸保持不变。
            val song2Lines = (0 until 10).map { idx ->
                RichLyricLine(
                    begin = (idx + 1) * 3_000L,
                    end = (idx + 2) * 3_000L,
                    text = "Song2 Very Long Lyric Line $idx",
                )
            }
            LyriconDataBridge.updateSong(Song(id = "song-2", name = "Song 2", artist = "Artist 2", lyrics = song2Lines))
            LyriconDataBridge.updatePosition(16_000L) // index 4
            val t2 = LyriconDataBridge.timelineSnapshot()
            val (p2, idx2) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
                timeline = t2,
                style = style,
                playerPackageName = "com.example.music",
                context = activity,
                prefsOverride = prefs,
            )
            standby.bind(
                title = "Song 2",
                artist = "Artist 2",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = t2,
                preparedLines = p2,
                activeIndex = idx2,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            layoutRoot()

            assertEquals(viewportWidthBefore, standby.lyricsViewport.width)
            assertEquals(viewportHeightBefore, standby.lyricsViewport.height)
            val targetItem = standby.lyricsColumn.getChildAt(idx2)
            val expectedTranslationY = StandbyAodPolicy.computeScrollTranslationY(
                itemTop = targetItem.top,
                itemHeight = targetItem.height,
                viewportHeight = standby.lyricsViewport.height,
            )
            assertEquals(
                "lyricsViewport 尺寸不变时切歌重排仍应由 lyricsColumn 消费 pendingScrollIndex 并滚到新活跃行",
                expectedTranslationY,
                standby.lyricsColumn.translationY,
                0.5f,
            )
        } finally {
            standby.release()
        }
    }

    @Test
    fun `custom aod mutual exclusion detects active standby overlay`() {
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        val state = ControllerState(
            fullAod = true,
            aodActive = true,
            playing = true,
            standbyOverlay = standby,
        )
        assertTrue(NotificationMediaAodLyricHooker.isAnyLockScreenAodActive(listOf(state)))
        standby.root.visibility = View.GONE
        assertFalse(NotificationMediaAodLyricHooker.isAnyLockScreenAodActive(listOf(state)))
        NotificationMediaAodLyricHooker.removeStandbyOverlay(state)
        assertFalse(NotificationMediaAodLyricHooker.isAnyLockScreenAodActive(listOf(state)))
    }

    @Test
    fun `custom aod mutual exclusion ignores a standby overlay that is exiting`() {
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        val state = ControllerState(fullAod = true, aodActive = true, playing = true, standbyOverlay = standby)
        assertTrue(NotificationMediaAodLyricHooker.isAnyLockScreenAodActive(listOf(state)))
        NotificationMediaAodLyricHooker.dismissStandbyOverlay(state, animate = true)
        assertTrue(standby.isExiting)
        assertFalse(NotificationMediaAodLyricHooker.isAnyLockScreenAodActive(listOf(state)))
        NotificationMediaAodLyricHooker.removeStandbyOverlay(state)
    }

    @Test
    fun `dual controllers sharing rootContainer keep only a single standby overlay`() {
        val controllerA = Any()
        val controllerB = Any()
        val standbyA = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        val stateA = ControllerState(fullAod = true, aodActive = true, playing = true, standbyOverlay = standbyA)
        val stateB = ControllerState(fullAod = true, aodActive = true, playing = true)
        registerControllerState(stateA, controllerA)
        registerControllerState(stateB, controllerB)

        NotificationMediaAodLyricHooker.releaseOtherStandbyOverlaysForHost(stateB, rootContainer)
        val standbyB = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity).also {
            stateB.standbyOverlay = it
        }

        assertNull(stateA.standbyOverlay)
        assertNull(standbyA.root.parent)
        assertNotNull(standbyB.root.parent)
        val standbyCount = (0 until rootContainer.childCount)
            .count { rootContainer.getChildAt(it).tag == NotificationMediaAodLyricHooker.STANDBY_OVERLAY_TAG }
        assertEquals(1, standbyCount)
    }

    @Test
    fun `paused keep-lyrics retains static frame wakelock on content or late fallback artwork update`() {
        val style = lockScreenAodTextStyle(prefs).copy(
            lockScreenStyle = RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
            pauseStyle = RootConstants.AOD_PAUSE_STYLE_KEEP_LYRICS,
        )
        LyriconDataBridge.updateSong(
            Song(
                id = "paused-song",
                name = "Paused Song",
                artist = "Artist",
                lyrics = listOf(RichLyricLine(begin = 1_000, end = 5_000, text = "Line 1")),
            )
        )
        LyriconDataBridge.updatePosition(2_000)
        val timeline = LyriconDataBridge.timelineSnapshot()
        val (prepared, activeIndex) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
            timeline = timeline,
            style = style,
            playerPackageName = "com.example.music",
            context = activity,
            prefsOverride = prefs,
        )
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            // 首次暂停态内容变化：应申请一次短超时唤醒锁提交静态帧。
            standby.bind(
                title = "Paused Song",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = timeline,
                preparedLines = prepared,
                activeIndex = activeIndex,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = false,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            assertTrue("暂停态首次绑定内容应保留一次唤醒锁窗口用于静态帧提交", standby.drawWakeLock.isHeld)

            // 相同内容与封面再次绑定（无视觉变化）：立即释放唤醒锁。
            standby.bind(
                title = "Paused Song",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = timeline,
                preparedLines = prepared,
                activeIndex = activeIndex,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = false,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            assertFalse("暂停态无变更时应释放唤醒锁", standby.drawWakeLock.isHeld)

            // 晚到的 fallbackAlbumDrawable 应触发 token 变更并再次申请静态帧唤醒锁。
            standby.bind(
                title = "Paused Song",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = testCoverDrawable(Color.MAGENTA),
                timeline = timeline,
                preparedLines = prepared,
                activeIndex = activeIndex,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = false,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            assertTrue("晚到的 fallbackAlbumDrawable 应触发封面更新与静态帧提交", standby.drawWakeLock.isHeld)
        } finally {
            standby.release()
        }
    }

    @Test
    fun `long 26-line lyrics are unclipped when scrolled to line 20 and top fade tracks translation`() {
        val style = lockScreenAodTextStyle(prefs).copy(
            lockScreenStyle = RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
        )
        val lines = (0 until 26).map { idx ->
            RichLyricLine(
                begin = (idx + 1) * 3_000L,
                end = (idx + 2) * 3_000L,
                text = "Long Song Lyric Line $idx",
            )
        }
        LyriconDataBridge.updateSong(Song(id = "long-song", name = "Long Song", artist = "Artist", lyrics = lines))
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        fun layoutRoot() {
            rootContainer.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            rootContainer.layout(0, 0, 1080, 2400)
        }
        try {
            // 首行：lyricsColumn 未被视口高度钳死，且顶部羽化进度为 0（不压暗首行）。
            LyriconDataBridge.updatePosition(4_000L) // index 0
            val t0 = LyriconDataBridge.timelineSnapshot()
            val (p0, idx0) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
                timeline = t0,
                style = style,
                playerPackageName = "com.example.music",
                context = activity,
                prefsOverride = prefs,
            )
            standby.bind(
                title = "Long Song",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = t0,
                preparedLines = p0,
                activeIndex = idx0,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            layoutRoot()

            assertEquals(26, standby.lyricsColumn.childCount)
            assertTrue(
                "lyricsColumn 测量高度(${standby.lyricsColumn.measuredHeight}) 应大于视口高度的两倍(${standby.lyricsViewport.height * 2})",
                standby.lyricsColumn.measuredHeight > standby.lyricsViewport.height * 2,
            )
            assertEquals(0f, standby.lyricsViewport.topFadeProgress, 0.001f)

            // 切到第 21 行（index 20）：当前行应在视口内且列底仍覆盖当前行之后的空间。
            LyriconDataBridge.updatePosition(64_000L) // index 20
            val t20 = LyriconDataBridge.timelineSnapshot()
            val (p20, idx20) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
                timeline = t20,
                style = style,
                playerPackageName = "com.example.music",
                context = activity,
                prefsOverride = prefs,
            )
            assertEquals(20, idx20)
            standby.bind(
                title = "Long Song",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = t20,
                preparedLines = p20,
                activeIndex = idx20,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(StandbyAodPolicy.SCROLL_DURATION_MS + 200L))
            layoutRoot()

            val activeItem = standby.lyricsColumn.getChildAt(20)
            val ty = standby.lyricsColumn.translationY
            val viewportH = standby.lyricsViewport.height
            assertTrue("第 20 行顶部应位于视口内: top=${activeItem.top}, ty=$ty", activeItem.top + ty >= 0f)
            assertTrue(
                "第 20 行底部应位于视口内: bottom=${activeItem.bottom}, ty=$ty, viewportH=$viewportH",
                activeItem.bottom + ty <= viewportH,
            )
            assertTrue(
                "列底平移后仍应有充足内容高度: bottom=${standby.lyricsColumn.bottom}, ty=$ty, itemH=${activeItem.height}",
                standby.lyricsColumn.bottom + ty > activeItem.height,
            )
            assertTrue(
                "深行滚动后顶部羽化应完全启用: topFadeProgress=${standby.lyricsViewport.topFadeProgress}",
                standby.lyricsViewport.topFadeProgress > 0.9f,
            )
        } finally {
            standby.release()
        }
    }

    @Test
    fun `single-singer song stays left-aligned when centerNonDuetSong is enabled while duet right lines stay right`() {
        val style = lockScreenAodTextStyle(prefs).copy(
            lockScreenStyle = RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
            duetLyrics = true,
            centerNonDuetSong = true,
        )
        LyriconDataBridge.updateSong(
            Song(
                id = "after-17",
                name = "After 17",
                artist = "Solo Artist",
                lyrics = listOf(
                    RichLyricLine(begin = 1_000, end = 4_000, text = "Solo line 1", isAlignedRight = false),
                    RichLyricLine(begin = 4_000, end = 8_000, text = "Solo line 2", isAlignedRight = false),
                ),
            )
        )
        LyriconDataBridge.updatePosition(2_000L)
        val soloTimeline = LyriconDataBridge.timelineSnapshot()
        val (soloPrepared, soloIdx) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
            timeline = soloTimeline,
            style = style,
            playerPackageName = "com.example.music",
            context = activity,
            prefsOverride = prefs,
        )
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            standby.bind(
                title = "After 17",
                artist = "Solo Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = soloTimeline,
                preparedLines = soloPrepared,
                activeIndex = soloIdx,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            for (i in 0 until standby.lyricsColumn.childCount) {
                val item = standby.lyricsColumn.getChildAt(i) as LinearLayout
                val mainView = item.getChildAt(0) as TextView
                assertEquals(
                    "单人歌曲在 Standby 中第 $i 行必须左对齐",
                    Gravity.LEFT,
                    mainView.gravity and Gravity.HORIZONTAL_GRAVITY_MASK,
                )
            }

            // 切到真实对唱歌曲时，左声道仍 LEFT、右声道仍 RIGHT。
            LyriconDataBridge.updateSong(
                Song(
                    id = "duet-song",
                    name = "Duet",
                    artist = "Two Singers",
                    lyrics = listOf(
                        RichLyricLine(begin = 1_000, end = 4_000, text = "Lead left", isAlignedRight = false),
                        RichLyricLine(begin = 4_000, end = 8_000, text = "Guest right", isAlignedRight = true),
                    ),
                )
            )
            LyriconDataBridge.updatePosition(2_000L)
            val duetTimeline = LyriconDataBridge.timelineSnapshot()
            val (duetPrepared, duetIdx) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
                timeline = duetTimeline,
                style = style,
                playerPackageName = "com.example.music",
                context = activity,
                prefsOverride = prefs,
            )
            standby.bind(
                title = "Duet",
                artist = "Two Singers",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = duetTimeline,
                preparedLines = duetPrepared,
                activeIndex = duetIdx,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            val leftMain = (standby.lyricsColumn.getChildAt(0) as LinearLayout).getChildAt(0) as TextView
            val rightMain = (standby.lyricsColumn.getChildAt(1) as LinearLayout).getChildAt(0) as TextView
            assertEquals(Gravity.LEFT, leftMain.gravity and Gravity.HORIZONTAL_GRAVITY_MASK)
            assertEquals(Gravity.RIGHT, rightMain.gravity and Gravity.HORIZONTAL_GRAVITY_MASK)
        } finally {
            standby.release()
        }
    }

    @Test
    fun `portrait top display cutout uses symmetric camera zone width for cover left top bottom margins and header anchor`() {
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        standby.root.updateOrientationMode(RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE)
        try {
            rootContainer.measure(
                View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2670, View.MeasureSpec.EXACTLY),
            )
            rootContainer.layout(0, 0, 1200, 2670)

            // 1. 贴合摄像头圆孔的 DisplayCutout：外侧 36px，孔径 68px（36..104），对称整宽 = 140px。
            val tightCutout = DisplayCutout(
                Insets.of(0, 104, 0, 0),
                null,
                Rect(566, 36, 634, 104),
                null,
                null,
            )
            standby.root.dispatchApplyWindowInsets(
                WindowInsets.Builder().setDisplayCutout(tightCutout).build()
            )
            rootContainer.measure(
                View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2670, View.MeasureSpec.EXACTLY),
            )
            rootContainer.layout(0, 0, 1200, 2670)

            val density = activity.resources.displayMetrics.density
            val coverCard = standby.coverCard
            val rightPanel = standby.rightPanel
            assertEquals("摄像头左右对称整宽应为 140px", 140, coverCard.left)
            assertEquals("封面上边距应等于摄像头区域整宽", 140, coverCard.top)
            assertEquals("封面下边距应等于摄像头区域整宽", 140, 1200 - coverCard.bottom)
            assertEquals("封面边长应为 1200 - 2*140 = 920px", 920, coverCard.width)
            assertEquals("封面应为正方形", coverCard.width, coverCard.height)
            assertEquals("歌曲信息区顶部应以封面上顶边为锚点", coverCard.top, rightPanel.top)
            assertTrue(
                "封面右缘(${coverCard.right})不得与右侧内容区左缘(${rightPanel.left})重叠",
                rightPanel.left >= coverCard.right + (StandbyAodPolicy.PANEL_GAP_DP * density).roundToInt() - 1,
            )

            // 2. HyperOS 状态栏式挖孔（Rect(566, 0, 634, 140)，safeInsetTop=140）：同样落位 140px。
            val hyperOsCutout = DisplayCutout(
                Insets.of(0, 140, 0, 0),
                null,
                Rect(566, 0, 634, 140),
                null,
                null,
            )
            standby.root.dispatchApplyWindowInsets(
                WindowInsets.Builder().setDisplayCutout(hyperOsCutout).build()
            )
            rootContainer.measure(
                View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2670, View.MeasureSpec.EXACTLY),
            )
            rootContainer.layout(0, 0, 1200, 2670)
            assertEquals(140, coverCard.left)
            assertEquals(140, coverCard.top)
            assertEquals(920, coverCard.width)
            assertEquals(coverCard.top, rightPanel.top)

            // 3. 绑定歌名后，titleView 应施加负向 topMargin 补偿字体 ascent 上空隙，且实际墨迹顶缘贴近封面上顶边。
            val style = lockScreenAodTextStyle(prefs).copy(
                lockScreenStyle = RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
            )
            LyriconDataBridge.updateLyric("测试歌词")
            val timeline = LyriconDataBridge.timelineSnapshot()
            val (prepared, activeIndex) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
                timeline = timeline,
                style = style,
                playerPackageName = "com.example.music",
                context = activity,
                prefsOverride = prefs,
            )
            standby.bind(
                title = "Dry Spell",
                artist = "Kacey Musgraves",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = timeline,
                preparedLines = prepared,
                activeIndex = activeIndex,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            rootContainer.measure(
                View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2670, View.MeasureSpec.EXACTLY),
            )
            rootContainer.layout(0, 0, 1200, 2670)
            val titleLp = standby.titleView.layoutParams as LinearLayout.LayoutParams
            assertTrue(
                "titleView 应通过负向 topMargin 补偿 ascent 上空隙（实际=${titleLp.topMargin}）",
                titleLp.topMargin < 0,
            )
        } finally {
            standby.release()
        }
    }

    @Test
    @Config(qualifiers = "w400dp-h890dp-xxhdpi")
    fun `first column dispatchDraw at translationY zero draws every child across 27 lines`() {
        val style = lockScreenAodTextStyle(prefs).copy(
            lockScreenStyle = RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
        )
        val lines = (0 until 27).map { idx ->
            RichLyricLine(
                begin = (idx + 1) * 3_000L,
                end = (idx + 2) * 3_000L,
                text = "Tai Cong Ming Line ${idx + 1} Render Check",
            )
        }
        LyriconDataBridge.updateSong(Song(id = "tcm-displaylist", name = "太聪明", artist = "陈绮贞", lyrics = lines))
        LyriconDataBridge.updatePosition(4_000L) // activeIndex = 0
        val timeline = LyriconDataBridge.timelineSnapshot()
        val (prepared, activeIndex) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
            timeline = timeline,
            style = style,
            playerPackageName = "com.example.music",
            context = activity,
            prefsOverride = prefs,
        )
        assertEquals(27, prepared.size)
        assertEquals(0, activeIndex)

        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        val columnBitmap = try {
            standby.bind(
                title = "太聪明",
                artist = "陈绮贞",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = timeline,
                preparedLines = prepared,
                activeIndex = activeIndex,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            rootContainer.measure(
                View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2670, View.MeasureSpec.EXACTLY),
            )
            rootContainer.layout(0, 0, 1200, 2670)

            assertEquals(27, standby.lyricsColumn.childCount)
            assertEquals(0f, standby.lyricsColumn.translationY, 0.5f)
            assertTrue(standby.lyricsColumn.measuredHeight > standby.lyricsViewport.height * 2)

            val bitmap = Bitmap.createBitmap(
                standby.lyricsColumn.width.coerceAtLeast(1),
                standby.lyricsColumn.measuredHeight.coerceAtLeast(1),
                Bitmap.Config.ARGB_8888,
            )
            standby.lyricsColumn.draw(Canvas(bitmap))

            val rowPixels = IntArray(bitmap.width)
            for (i in 0 until standby.lyricsColumn.childCount) {
                val child = standby.lyricsColumn.getChildAt(i)
                val top = child.top.coerceIn(0, bitmap.height - 1)
                val bottom = child.bottom.coerceIn(top + 1, bitmap.height)
                var drawnCount = 0
                for (y in top until bottom) {
                    bitmap.getPixels(rowPixels, 0, bitmap.width, 0, y, bitmap.width, 1)
                    for (px in rowPixels) {
                        if (Color.alpha(px) >= 30 && maxOf(Color.red(px), Color.green(px), Color.blue(px)) >= 120) {
                            drawnCount++
                        }
                    }
                }
                assertTrue(
                    "translationY=0 首次 dispatchDraw 时第 $i 行必须完成绘制并进入父容器 DisplayList（实际像素=$drawnCount）",
                    drawnCount > 0,
                )
            }
            bitmap
        } finally {
            standby.release()
        }
        columnBitmap.recycle()
    }

    @Test
    @Config(qualifiers = "w400dp-h890dp-xxhdpi")
    fun `continuous scroll across 28-to-27 lines renders active line left-aligned and trailing lines into Skia bitmap`() {
        val style = lockScreenAodTextStyle(prefs).copy(
            lockScreenStyle = RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
            duetLyrics = true,
            centerNonDuetSong = true,
        )
        val density = activity.resources.displayMetrics.density
        assertEquals(3f, density, 0.01f)
        val blurBleedX = (StandbyAodPolicy.LYRIC_BLUR_BLEED_X_DP * density).roundToInt()

        val introPlusLines = listOf(
            RichLyricLine(begin = 0L, end = 8_000L, text = ""),
        ) + (0 until 27).map { idx ->
            RichLyricLine(
                begin = 8_000L + idx * 3_000L,
                end = 8_000L + (idx + 1) * 3_000L,
                text = "Tai Cong Ming Row ${idx + 1}",
            )
        }
        val main27Lines = (0 until 27).map { idx ->
            RichLyricLine(
                begin = 8_000L + idx * 3_000L,
                end = 8_000L + (idx + 1) * 3_000L,
                text = "Tai Cong Ming Row ${idx + 1}",
            )
        }

        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        fun layoutRoot1200() {
            rootContainer.measure(
                View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2670, View.MeasureSpec.EXACTLY),
            )
            rootContainer.layout(0, 0, 1200, 2670)
        }
        try {
            // 先前奏（28 行 activeIndex=0）再重建为 27 行：
            LyriconDataBridge.updateSong(Song(id = "tcm-intro", name = "太聪明", artist = "陈绮贞", lyrics = introPlusLines))
            LyriconDataBridge.updatePosition(2_000L)
            val introTimeline = LyriconDataBridge.timelineSnapshot()
            val (introPrepared, introIdx) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
                timeline = introTimeline,
                style = style,
                playerPackageName = "com.example.music",
                context = activity,
                prefsOverride = prefs,
            )
            assertEquals(28, introPrepared.size)
            assertEquals(0, introIdx)
            standby.bind(
                title = "太聪明",
                artist = "陈绮贞",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = introTimeline,
                preparedLines = introPrepared,
                activeIndex = introIdx,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            layoutRoot1200()

            // 前奏结束切到 27 行主歌时间轴：
            LyriconDataBridge.updateSong(Song(id = "tcm-main", name = "太聪明", artist = "陈绮贞", lyrics = main27Lines))

            val steps = listOf(0, 1, 2, 3, 4, 5, 6, 7, 10, 15, 20, 26)
            val verifyMilestones = setOf(0, 5, 6, 7, 10, 15, 20, 26)
            val settleMs = maxOf(StandbyAodPolicy.SCROLL_DURATION_MS, StandbyAodPolicy.VISUAL_TRANSITION_DURATION_MS) + 250L

            for (idx in steps) {
                LyriconDataBridge.updatePosition(8_000L + idx * 3_000L + 500L)
                val timeline = LyriconDataBridge.timelineSnapshot()
                val (prepared, activeIndex) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
                    timeline = timeline,
                    style = style,
                    playerPackageName = "com.example.music",
                    context = activity,
                    prefsOverride = prefs,
                )
                assertEquals(27, prepared.size)
                assertEquals(idx, activeIndex)

                standby.bind(
                    title = "太聪明",
                    artist = "陈绮贞",
                    packageName = "com.example.music",
                    artworkIcon = null,
                    fallbackAlbumDrawable = null,
                    timeline = timeline,
                    preparedLines = prepared,
                    activeIndex = activeIndex,
                    style = style,
                    simplifyTraditional = false,
                    removeCjkSpaces = false,
                    playing = true,
                    aodActive = true,
                    mainTypeface = null,
                    secondaryTypeface = null,
                )
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(settleMs))
                layoutRoot1200()

                if (idx !in verifyMilestones) continue

                val viewportW = standby.lyricsViewport.width
                val viewportH = standby.lyricsViewport.height
                assertTrue(viewportW > 0 && viewportH > 0)

                val activeItem = standby.lyricsColumn.getChildAt(idx)
                val ty = standby.lyricsColumn.translationY
                val bandTopF = activeItem.top + ty
                val bandBottomF = activeItem.bottom + ty
                assertTrue(
                    "第 $idx 行顶部($bandTopF)应位于视口[0..$viewportH]内",
                    bandTopF >= -1f && bandBottomF <= viewportH + 1f,
                )

                val viewportBitmap = Bitmap.createBitmap(viewportW, viewportH, Bitmap.Config.ARGB_8888)
                try {
                    standby.lyricsViewport.draw(Canvas(viewportBitmap))
                    val bandTop = bandTopF.roundToInt().coerceIn(0, viewportH - 1)
                    val bandBottom = bandBottomF.roundToInt().coerceIn(bandTop + 1, viewportH)
                    val rowPixels = IntArray(viewportW)

                    var brightCount = 0
                    var minBrightX = Int.MAX_VALUE
                    for (y in bandTop until bandBottom) {
                        viewportBitmap.getPixels(rowPixels, 0, viewportW, 0, y, viewportW, 1)
                        for (x in 0 until viewportW) {
                            val px = rowPixels[x]
                            if (Color.alpha(px) >= 180 && Color.red(px) >= 180 && Color.green(px) >= 180 && Color.blue(px) >= 180) {
                                brightCount++
                                if (x < minBrightX) minBrightX = x
                            }
                        }
                    }
                    assertTrue(
                        "滚至第 $idx 行时视口当前行区域[$bandTop..$bandBottom)应存在高亮亮白像素（实际=$brightCount）",
                        brightCount > 0,
                    )
                    assertTrue(
                        "滚至第 $idx 行时最左亮像素($minBrightX)应左对齐贴近 blurBleedX($blurBleedX)，不得居中",
                        minBrightX in (blurBleedX - 4).coerceAtLeast(0)..(blurBleedX + 60),
                    )

                    if (idx < 26) {
                        var belowPixels = 0
                        for (y in bandBottom until viewportH) {
                            viewportBitmap.getPixels(rowPixels, 0, viewportW, 0, y, viewportW, 1)
                            for (px in rowPixels) {
                                if (Color.alpha(px) >= 20) {
                                    belowPixels++
                                }
                            }
                        }
                        assertTrue(
                            "第 $idx 行下方应继续渲染后续歌词，不能黑屏留白（下方可见像素=$belowPixels）",
                            belowPixels > 0,
                        )
                    }
                } finally {
                    viewportBitmap.recycle()
                }
            }
        } finally {
            standby.release()
        }
    }

    @Test
    fun `lockScreenAodTextStyle reads standby blur settings including floats and normalizes reversed bounds`() {
        val defaults = lockScreenAodTextStyle(null)
        assertEquals(AppleLyricsBlurPolicy.NATIVE, defaults.standbyBlurEffect)
        assertFalse(defaults.standbyBlurAnimation)
        assertEquals(3f, defaults.standbyNativeBlurMinRadiusDp, 0.001f)
        assertEquals(6.5f, defaults.standbyNativeBlurMaxRadiusDp, 0.001f)
        assertEquals(13, defaults.standbyAdvancedBlurMinRadiusPx)
        assertEquals(26, defaults.standbyAdvancedBlurMaxRadiusPx)

        prefs.edit()
            .putInt(
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_BLUR_EFFECT,
                AppleLyricsBlurPolicy.ADVANCED_MATERIAL,
            )
            .putBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_BLUR_ANIMATION, true)
            .putFloat(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NATIVE_BLUR_MIN_RADIUS_DP, 9f)
            .putFloat(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NATIVE_BLUR_MAX_RADIUS_DP, 2f)
            .putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ADVANCED_BLUR_MIN_RADIUS_PX, 40)
            .putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ADVANCED_BLUR_MAX_RADIUS_PX, 15)
            .commit()

        val loaded = lockScreenAodTextStyle(prefs)
        assertEquals(AppleLyricsBlurPolicy.ADVANCED_MATERIAL, loaded.standbyBlurEffect)
        assertTrue(loaded.standbyBlurAnimation)
        assertEquals(2f, loaded.standbyNativeBlurMinRadiusDp, 0.001f)
        assertEquals(9f, loaded.standbyNativeBlurMaxRadiusDp, 0.001f)
        assertEquals(15, loaded.standbyAdvancedBlurMinRadiusPx)
        assertEquals(40, loaded.standbyAdvancedBlurMaxRadiusPx)
    }

    @Test
    fun `standby blur controller supports off, native, advanced textures, animation, and release cleanup`() {
        val lines = (0 until 4).map { idx ->
            RichLyricLine(begin = (idx + 1) * 3_000L, end = (idx + 2) * 3_000L, text = "Blur Line $idx")
        }
        LyriconDataBridge.updateSong(Song(id = "blur-song", name = "Blur", artist = "Artist", lyrics = lines))
        LyriconDataBridge.updatePosition(4_000L) // activeIndex = 0
        val timeline = LyriconDataBridge.timelineSnapshot()
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)

        val nativeBlurRadii = mutableMapOf<View, Float?>()
        val applyCalls = mutableListOf<Pair<View, Int>>()
        val clearCalls = mutableListOf<View>()
        val recordingBackend = object : StandbyHyperOsBlurBackend {
            override fun apply(view: View, radiusPx: Int): Boolean {
                applyCalls += view to radiusPx
                return true
            }

            override fun clear(view: View) {
                clearCalls += view
            }
        }
        standby.setNativeBlurObserverForTest { view, radius -> nativeBlurRadii[view] = radius }
        standby.setHyperOsBlurBackendForTest(recordingBackend)

        try {
            val baseStyle = lockScreenAodTextStyle(prefs).copy(
                lockScreenStyle = RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
            )
            val (prepared, activeIndex) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
                timeline = timeline,
                style = baseStyle,
                playerPackageName = "com.example.music",
                context = activity,
                prefsOverride = prefs,
            )

            // 1. NATIVE 模式：当前行无 RenderEffect，后续行有 RenderEffect，未触发 HyperOS 反射。
            standby.bind(
                title = "Blur",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = timeline,
                preparedLines = prepared,
                activeIndex = activeIndex,
                style = baseStyle.copy(standbyBlurEffect = AppleLyricsBlurPolicy.NATIVE),
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            assertNull(nativeBlurRadii[standby.lyricsColumn.getChildAt(0)])
            assertTrue((nativeBlurRadii[standby.lyricsColumn.getChildAt(1)] ?: 0f) > 0f)
            assertTrue(applyCalls.isEmpty())

            // 2. 切为 ADVANCED_MATERIAL：清除 RenderEffect 并通过 backend 施加模糊。
            val advStyle = baseStyle.copy(
                standbyBlurEffect = AppleLyricsBlurPolicy.ADVANCED_MATERIAL,
                standbyAdvancedBlurMinRadiusPx = 13,
                standbyAdvancedBlurMaxRadiusPx = 26,
            )
            standby.bind(
                title = "Blur",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = timeline,
                preparedLines = prepared,
                activeIndex = activeIndex,
                style = advStyle,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            for (i in 0 until standby.lyricsColumn.childCount) {
                assertNull(nativeBlurRadii[standby.lyricsColumn.getChildAt(i)])
            }
            val item1 = standby.lyricsColumn.getChildAt(1)
            val item2 = standby.lyricsColumn.getChildAt(2)
            assertTrue(applyCalls.any { it.first === item1 && it.second == 13 })
            assertTrue(applyCalls.any { it.first === item2 && it.second > 13 })

            // 3. 打开 standbyBlurAnimation 换句（0 -> 1）：启动 300ms 过渡，最终清零新当前行 item1。
            val animAdvStyle = advStyle.copy(standbyBlurAnimation = true)
            standby.bind(
                title = "Blur",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = timeline,
                preparedLines = prepared,
                activeIndex = 0,
                style = animAdvStyle,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            // style 变更会重建 itemViews，需在重建后获取最新子项引用。
            val animItem1 = standby.lyricsColumn.getChildAt(1)
            val animItem2 = standby.lyricsColumn.getChildAt(2)
            applyCalls.clear()
            clearCalls.clear()
            standby.bind(
                title = "Blur",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = timeline,
                preparedLines = prepared,
                activeIndex = 1,
                style = animAdvStyle,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            // 动画尚未推进前，旧模糊尚未一步跳到 0。
            assertFalse("开启动画时不应用一帧立即清空 animItem1", clearCalls.contains(animItem1))
            assertTrue("模糊动画开始时应持有绘制唤醒锁", standby.drawWakeLock.isHeld)

            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(StandbyAodPolicy.BLUR_ANIMATION_DURATION_MS + 100L))
            assertTrue("动画结束后应逐步施加过渡并最终清空当前行 animItem1", clearCalls.contains(animItem1))
            assertTrue("过渡期应产出渐进半径帧", applyCalls.count { it.first === animItem1 } >= 2)

            // 4. 切回 OFF 并最终 release()：应调用 clear 清理曾施加的 HyperOS 模糊。
            clearCalls.clear()
            standby.bind(
                title = "Blur",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = timeline,
                preparedLines = prepared,
                activeIndex = 1,
                style = advStyle.copy(standbyBlurEffect = AppleLyricsBlurPolicy.OFF),
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            assertTrue(clearCalls.contains(animItem2))

            // 5. 再次启用 ADVANCED_MATERIAL 后调用 release()：验证退出时清理全部 HyperOS 模糊。
            standby.bind(
                title = "Blur",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = timeline,
                preparedLines = prepared,
                activeIndex = 1,
                style = advStyle,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            val releaseItem2 = standby.lyricsColumn.getChildAt(2)
            clearCalls.clear()
            standby.release()
            assertTrue(clearCalls.contains(releaseItem2))
        } finally {
            standby.release()
        }
    }

    @Test
    fun `reflection hyperos backend invokes cached setMiSelfBlur methods and never falls back on unsupported view`() {
        val backend = ReflectionStandbyHyperOsBlurBackend()
        val fakeView = object : View(activity) {
            var lastType: Int = -1
            val blurCalls = mutableListOf<Pair<Int, ArrayList<Any>>>()

            @Suppress("unused")
            fun setMiSelfBlurType(type: Int) {
                lastType = type
            }

            @Suppress("unused")
            fun setMiSelfBlur(radius: Int, params: ArrayList<Any>) {
                blurCalls += radius to params
            }
        }
        assertTrue(backend.apply(fakeView, 18))
        assertEquals(StandbyAodPolicy.HYPER_OS_SELF_BLUR_TYPE, fakeView.lastType)
        assertEquals(18, fakeView.blurCalls.last().first)
        backend.clear(fakeView)
        assertEquals(0, fakeView.blurCalls.last().first)

        val plainView = View(activity)
        assertFalse(backend.apply(plainView, 18))
    }

    // ---------------------------------------------------------------------------------------
    // 增量插删 / FLIP / 波浪滚动 / 缩放锚点 / 进退场 / 封面交叉淡变
    // ---------------------------------------------------------------------------------------

    private fun layoutRoot1200() {
        rootContainer.measure(
            View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2670, View.MeasureSpec.EXACTLY),
        )
        rootContainer.layout(0, 0, 1200, 2670)
    }

    private fun standbyStyle(): AodTextStyleConfig = lockScreenAodTextStyle(prefs).copy(
        lockScreenStyle = RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
    )

    private fun preparedLine(
        text: String,
        interlude: Boolean = false,
        preview: Boolean = false,
        alignment: AodLyricAlignment = AodLyricAlignment.LEFT,
    ): StandbyPreparedLine = StandbyPreparedLine(
        sourceLine = null,
        content = AodLyricContent(
            main = if (preview) "" else text,
            translation = "",
            backing = "",
            backingTranslation = "",
            overlappingMain = "",
            overlappingTranslation = "",
            overlappingBacking = "",
            overlappingBackingTranslation = "",
            next = if (preview) text else "",
            mainAlignment = alignment,
            backingAlignment = alignment,
            overlappingAlignment = alignment,
            overlappingBackingAlignment = alignment,
            nextAlignment = alignment,
        ),
        isInterlude = interlude,
        isNextSongPreview = preview,
    )

    private fun bindManual(
        standby: StandbyOverlay,
        lines: List<StandbyPreparedLine>,
        activeIndex: Int,
        style: AodTextStyleConfig = standbyStyle(),
        version: Int = 7,
    ) {
        standby.bind(
            title = "Manual",
            artist = "Artist",
            packageName = "com.example.music",
            artworkIcon = null,
            fallbackAlbumDrawable = null,
            timeline = LyriconDataBridge.LyricTimelineSnapshot(
                lines = emptyList(),
                currentIndex = -1,
                isTextMode = false,
                version = version,
            ),
            preparedLines = lines,
            activeIndex = activeIndex,
            style = style,
            simplifyTraditional = false,
            removeCjkSpaces = false,
            playing = true,
            aodActive = true,
            mainTypeface = null,
            secondaryTypeface = null,
        )
    }

    private fun idle(ms: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    }

    private fun visualTop(standby: StandbyOverlay, view: View): Float =
        standby.lyricsColumn.translationY + view.top + view.translationY

    private fun brightPixelsInBand(standby: StandbyOverlay, view: View, minChannel: Int = 100): Int {
        val w = standby.lyricsViewport.width
        val h = standby.lyricsViewport.height
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        try {
            standby.lyricsViewport.draw(Canvas(bitmap))
            val top = visualTop(standby, view).roundToInt().coerceIn(0, h - 1)
            val bottom = (visualTop(standby, view) + view.height).roundToInt().coerceIn(top + 1, h)
            val row = IntArray(w)
            var count = 0
            for (y in top until bottom) {
                bitmap.getPixels(row, 0, w, 0, y, w, 1)
                for (px in row) {
                    if (Color.alpha(px) >= 30 && maxOf(Color.red(px), Color.green(px), Color.blue(px)) >= minChannel) count++
                }
            }
            return count
        } finally {
            bitmap.recycle()
        }
    }

    @Test
    @Config(qualifiers = "w400dp-h890dp-xxhdpi")
    fun `interlude insert at index 0 keeps surviving row views and injects FLIP offsets that settle to zero`() {
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            val base = (0 until 6).map { preparedLine("Row $it") }
            bindManual(standby, base, activeIndex = 0)
            layoutRoot1200()
            val survivors = (0 until 6).map { standby.lyricsColumn.getChildAt(it) }
            val oldTops = survivors.map { it.top }

            // 前奏在 index 0 出现：不销毁重建其他行。
            bindManual(standby, listOf(preparedLine("•••", interlude = true)) + base, activeIndex = 0)
            assertEquals(7, standby.lyricsColumn.childCount)
            survivors.forEachIndexed { i, view ->
                assertSame("第 $i 行存活视图必须保持原实例", view, standby.lyricsColumn.getChildAt(i + 1))
            }
            val inserted = standby.lyricsColumn.getChildAt(0)
            assertEquals(0f, inserted.alpha, 0.001f)
            assertEquals(StandbyAodPolicy.INSERT_START_SCALE, inserted.scaleX, 0.001f)

            layoutRoot1200()
            val slot = survivors[0].top
            assertTrue("插入行应撑开位置: slot=$slot", slot > 0)
            survivors.forEachIndexed { i, view ->
                assertEquals(
                    "帧 0 FLIP 残差 = oldVisualTop - (newColumnBaseY + newTop)",
                    (oldTops[i] - view.top).toFloat(),
                    view.translationY,
                    1f,
                )
                assertEquals("帧 0 视觉位置零跳变", oldTops[i].toFloat(), visualTop(standby, view), 1f)
            }
            assertEquals(0f, standby.lyricsColumn.translationY, 0.5f)

            idle(120)
            assertTrue(
                "FLIP 残差应平滑收敛",
                kotlin.math.abs(survivors[0].translationY) < kotlin.math.abs((oldTops[0] - survivors[0].top).toFloat()),
            )
            idle(StandbyAodPolicy.waveTotalDurationMs(7) + 200L)
            survivors.forEach { assertEquals(0f, it.translationY, 0.01f) }
            assertEquals(1f, inserted.alpha, 0.01f)
            assertEquals(1f, inserted.scaleX, 0.01f)
            assertEquals(StandbyAodPolicy.NON_CURRENT_LINE_SCALE, survivors[0].scaleX, 0.01f)
        } finally {
            standby.release()
        }
    }

    @Test
    @Config(qualifiers = "w400dp-h890dp-xxhdpi")
    fun `interlude removal at index 0 floats row 1 up from plus slot height without a hard jump and stays visible in Skia`() {
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            val base = (0 until 6).map { preparedLine("Row $it") }
            val withInterlude = listOf(preparedLine("•••", interlude = true)) + base
            bindManual(standby, withInterlude, activeIndex = 0)
            layoutRoot1200()
            val survivors = (1..6).map { standby.lyricsColumn.getChildAt(it) }
            val removed = standby.lyricsColumn.getChildAt(0)
            val oldTops = survivors.map { it.top }
            val columnBefore = standby.lyricsColumn.translationY
            assertEquals(0f, columnBefore, 0.5f)

            // 前奏结束：移除 index 0，第 1 句成为当前句。
            bindManual(standby, base, activeIndex = 0)
            assertEquals(6, standby.lyricsColumn.childCount)
            assertNull("被移除的行必须摘除", removed.parent)
            survivors.forEachIndexed { i, view -> assertSame(view, standby.lyricsColumn.getChildAt(i)) }

            layoutRoot1200()
            assertEquals(0f, standby.lyricsColumn.translationY, 0.5f)
            val slot = oldTops[0]
            assertTrue(slot > 0)
            survivors.forEachIndexed { i, view ->
                assertEquals(
                    "第 ${i + 1} 句应从 +slotHeight 起步",
                    (oldTops[i] - view.top).toFloat(),
                    view.translationY,
                    1f,
                )
                // 视觉位置零跳变：旧视觉 top == 新布局 top + FLIP 残差；且各行均从正向偏移（下方）起步上浮。
                assertEquals("第 ${i + 1} 句帧 0 视觉位置零跳变", oldTops[i].toFloat(), visualTop(standby, view), 1.5f)
                assertTrue("第 ${i + 1} 句应从 +slotHeight 量级的正向偏移起步", view.translationY >= slot.toFloat() - view.top - 1.5f)
            }
            assertTrue(
                "帧 0 第 1 句在 Skia 渲染中必须可见",
                brightPixelsInBand(standby, survivors[0]) > 0,
            )

            idle(150)
            assertTrue(survivors[0].translationY in 0.01f..slot.toFloat())
            assertTrue("中途第 1 句在 Skia 渲染中必须可见", brightPixelsInBand(standby, survivors[0]) > 0)

            idle(StandbyAodPolicy.waveTotalDurationMs(7) + 200L)
            survivors.forEach { assertEquals(0f, it.translationY, 0.01f) }
            assertEquals(0f, standby.lyricsColumn.translationY, 0.5f)
            assertTrue("终态第 1 句亮白可见", brightPixelsInBand(standby, survivors[0], minChannel = 180) > 0)
            assertEquals(1f, survivors[0].alpha, 0.01f)
            assertEquals(1f, survivors[0].scaleX, 0.01f)
        } finally {
            standby.release()
        }
    }

    @Test
    @Config(qualifiers = "w400dp-h890dp-xxhdpi")
    fun `next song preview appears and disappears in place without rebuilding other rows or moving them`() {
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            val base = (0 until 6).map { preparedLine("Row $it") }
            bindManual(standby, base, activeIndex = 3)
            layoutRoot1200()
            idle(StandbyAodPolicy.waveTotalDurationMs(7) + 100L)
            val survivors = (0 until 6).map { standby.lyricsColumn.getChildAt(it) }
            val visualsBefore = survivors.map { visualTop(standby, it) }

            val preview = preparedLine("下一首：Song - Artist", preview = true)
            bindManual(standby, base + preview, activeIndex = 3)
            assertEquals(7, standby.lyricsColumn.childCount)
            survivors.forEachIndexed { i, v -> assertSame(v, standby.lyricsColumn.getChildAt(i)) }
            val previewItem = standby.lyricsColumn.getChildAt(6)
            assertEquals(0f, previewItem.alpha, 0.001f)
            layoutRoot1200()
            survivors.forEachIndexed { i, v ->
                assertEquals("尾部追加不应让存活行位移", visualsBefore[i], visualTop(standby, v), 1f)
            }
            idle(StandbyAodPolicy.INSERT_DURATION_MS + 200L)
            assertEquals(StandbyAodPolicy.alphaForDistance(3), previewItem.alpha, 0.01f)

            bindManual(standby, base, activeIndex = 3)
            layoutRoot1200()
            assertEquals(6, standby.lyricsColumn.childCount)
            assertNull(previewItem.parent)
            survivors.forEachIndexed { i, v ->
                assertSame(v, standby.lyricsColumn.getChildAt(i))
                assertEquals(visualsBefore[i], visualTop(standby, v), 1f)
            }
        } finally {
            standby.release()
        }
    }

    @Test
    @Config(qualifiers = "w400dp-h890dp-xxhdpi")
    fun `wave scroll interrupted mid-flight keeps every row visual position continuous`() {
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            val lines = (0 until 20).map { preparedLine("Wave line number $it") }
            bindManual(standby, lines, activeIndex = 0)
            layoutRoot1200()

            bindManual(standby, lines, activeIndex = 5)
            idle(110)
            val views = (0 until 20).map { standby.lyricsColumn.getChildAt(it) }
            val midVisuals = views.map { visualTop(standby, it) }
            val midColumnY = standby.lyricsColumn.translationY
            assertTrue("打断前应处于滚动中途", midColumnY < -1f)
            // 错峰：靠后的行滞后于先行行（相对终点的剩余距离更大）。
            val finalColumnForFive = StandbyAodPolicy.computeScrollTranslationY(
                views[5].top, views[5].height, standby.lyricsViewport.height,
            )
            val residualFirst = kotlin.math.abs(views[4].translationY)
            val residualLater = kotlin.math.abs(views[9].translationY)
            assertTrue("后续行应滞后: first=$residualFirst later=$residualLater", residualLater >= residualFirst)
            assertTrue(midColumnY > finalColumnForFive)

            // 打断：换到第 6 句。
            bindManual(standby, lines, activeIndex = 6)
            views.forEachIndexed { i, v ->
                assertEquals(
                    "打断瞬间第 $i 行视觉位置必须连续",
                    midVisuals[i],
                    visualTop(standby, v),
                    0.5f,
                )
            }
            idle(60)
            // 继续向目标推进而不是跳回。
            assertTrue(standby.lyricsColumn.translationY < midColumnY + 0.5f)

            idle(StandbyAodPolicy.waveTotalDurationMs(7) + 200L)
            val expected = StandbyAodPolicy.computeScrollTranslationY(
                views[6].top, views[6].height, standby.lyricsViewport.height,
            )
            assertEquals(expected, standby.lyricsColumn.translationY, 0.5f)
            views.forEach { assertEquals(0f, it.translationY, 0.01f) }
        } finally {
            standby.release()
        }
    }

    @Test
    @Config(qualifiers = "w400dp-h890dp-xxhdpi")
    fun `current and non-current rows scale around the alignment edge anchor`() {
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            val lines = listOf(
                preparedLine("Left line", alignment = AodLyricAlignment.LEFT),
                preparedLine("Right line", alignment = AodLyricAlignment.RIGHT),
                preparedLine("Center line", alignment = AodLyricAlignment.CENTER),
                preparedLine("Another left", alignment = AodLyricAlignment.LEFT),
            )
            bindManual(standby, lines, activeIndex = 0)
            layoutRoot1200()
            val left = standby.lyricsColumn.getChildAt(0)
            val right = standby.lyricsColumn.getChildAt(1)
            val center = standby.lyricsColumn.getChildAt(2)
            assertEquals(0f, left.pivotX, 0.001f)
            assertEquals(right.width.toFloat(), right.pivotX, 0.001f)
            assertEquals(center.width / 2f, center.pivotX, 0.001f)
            listOf(left, right, center).forEach { assertEquals(it.height / 2f, it.pivotY, 0.001f) }
            assertEquals(1.0f, StandbyAodPolicy.NON_CURRENT_LINE_SCALE, 0.001f)
            assertEquals(StandbyAodPolicy.CURRENT_LINE_SCALE, left.scaleX, 0.001f)
            assertEquals(StandbyAodPolicy.NON_CURRENT_LINE_SCALE, right.scaleX, 0.001f)
            assertEquals(StandbyAodPolicy.NON_CURRENT_LINE_SCALE, center.scaleY, 0.001f)

            // 切到右对齐行：当前行与其余行统一保持 1.0 原比例，锚点不变。
            bindManual(standby, lines, activeIndex = 1)
            idle(StandbyAodPolicy.VISUAL_TRANSITION_DURATION_MS + 100L)
            assertEquals(1.0f, right.scaleX, 0.001f)
            assertEquals(1.0f, right.scaleY, 0.001f)
            assertEquals(1.0f, left.scaleX, 0.001f)
            assertEquals(0f, left.pivotX, 0.001f)
        } finally {
            standby.release()
        }
    }

    @Test
    fun `enter animation starts above flow hidden threshold reaches full opacity and holds draw wakelock`() {
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            // 直接创建默认保持稳态 alpha = 1（不破坏既有直测渲染）。
            assertEquals(1f, standby.root.alpha, 0.0001f)
            assertEquals(1f, standby.root.morphFrame.alpha, 0.0001f)
            assertEquals(1f, standby.root.backdropScrim.alpha, 0.0001f)
            var refreshes = 0
            standby.animateEnter { refreshes++ }
            val density = activity.resources.displayMetrics.density
            assertEquals(StandbyAodPolicy.ENTER_ROOT_START_ALPHA, standby.root.morphFrame.alpha, 0.0001f)
            assertTrue("流光祖先起始 alpha 必须 >= 0.02 且 > 0.01", standby.root.morphFrame.alpha >= 0.02f)
            assertEquals(0f, standby.root.backdropScrim.alpha, 0.0001f)
            assertEquals(StandbyAodPolicy.FALLBACK_SURFACE_START_SCALE, standby.root.morphFrame.scaleX, 0.001f)
            assertEquals(0f, standby.coverCard.alpha, 0.0001f)
            assertEquals(StandbyAodPolicy.ENTER_COVER_START_SCALE, standby.coverCard.scaleX, 0.0001f)
            assertEquals(
                StandbyAodPolicy.ENTER_COVER_TRANSLATION_DP * density,
                standby.coverCard.translationY,
                0.01f,
            )
            // 默认竖屏宿主下无卡片兜底不再施加 -12° 误转。
            assertEquals(
                0f,
                standby.coverCard.rotation,
                0.01f,
            )
            assertEquals(0f, standby.rightPanel.alpha, 0.0001f)
            assertEquals(
                StandbyAodPolicy.ENTER_PANEL_TRANSLATION_DP * density,
                standby.rightPanel.translationY,
                0.01f,
            )
            assertEquals("进场应请求 AOD 帧刷新", 1, refreshes)
            assertTrue("进场动画期间应持绘制唤醒锁", standby.drawWakeLock.isHeld)

            var minAlpha = standby.root.morphFrame.alpha
            for (step in 0 until 40) {
                idle(16)
                minAlpha = minOf(minAlpha, standby.root.morphFrame.alpha)
            }
            assertTrue("动画全程变形层 alpha 不得 <= 0.01", minAlpha > 0.01f)
            idle(StandbyAodPolicy.ENTER_TOTAL_DURATION_MS + 200L)
            assertEquals(1f, standby.root.backdropScrim.alpha, 0.0001f)
            assertEquals(1f, standby.root.morphFrame.alpha, 0.0001f)
            assertEquals(1f, standby.root.morphFrame.scaleX, 0.0001f)
            assertFalse("稳态应关闭裁剪减少过绘", standby.root.morphFrame.clipToOutline)
            assertEquals(1f, standby.coverCard.alpha, 0.0001f)
            assertEquals(1f, standby.coverCard.scaleX, 0.0001f)
            assertEquals(0f, standby.coverCard.translationY, 0.01f)
            assertEquals(0f, standby.coverCard.rotation, 0.001f)
            assertEquals(1f, standby.rightPanel.alpha, 0.0001f)
            assertEquals(0f, standby.rightPanel.translationY, 0.01f)
        } finally {
            standby.release()
        }
    }

    @Test
    fun `exit animation is idempotent releases the overlay after it ends and never blocks touches`() {
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        val state = ControllerState(fullAod = true, aodActive = true, playing = true, standbyOverlay = standby)
        NotificationMediaAodLyricHooker.dismissStandbyOverlay(state, animate = true)
        assertTrue(standby.isExiting)
        assertSame(standby, state.standbyOverlay)
        assertFalse(standby.root.isClickable)
        assertFalse(standby.root.isFocusable)

        idle(120)
        val midProgress = standby.morphProgressForTest
        val midBackdropAlpha = standby.root.backdropScrim.alpha
        assertTrue("退场中 progress 应在 (0,1) 内: $midProgress", midProgress in 0.0001f..0.9999f)
        assertTrue("退场中背景幕布 alpha 应在 (0,1) 内: $midBackdropAlpha", midBackdropAlpha in 0.0001f..0.9999f)
        assertTrue(standby.coverCard.scaleX < 1f)

        // 重复信号：不重启、不提前硬删。
        NotificationMediaAodLyricHooker.dismissStandbyOverlay(state, animate = true)
        NotificationMediaAodLyricHooker.hideLockScreenOverlays()
        assertEquals(midProgress, standby.morphProgressForTest, 0.0001f)
        assertEquals(midBackdropAlpha, standby.root.backdropScrim.alpha, 0.0001f)
        assertSame(standby, state.standbyOverlay)
        assertNotNull(standby.root.parent)

        idle(StandbyAodPolicy.EXIT_DURATION_MS + 200L)
        assertNull("退场结束后应置空", state.standbyOverlay)
        assertNull("退场结束后应摘除视图", standby.root.parent)
        assertFalse(standby.drawWakeLock.isHeld)
    }

    @Test
    fun `quick re-entry during exit resumes from the current alpha and scale without releasing`() {
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        val state = ControllerState(fullAod = true, aodActive = true, playing = true, standbyOverlay = standby)
        try {
            NotificationMediaAodLyricHooker.dismissStandbyOverlay(state, animate = true)
            idle(120)
            val progressAtReentry = standby.morphProgressForTest
            val backdropAtReentry = standby.root.backdropScrim.alpha
            val scaleAtReentry = standby.coverCard.scaleX
            assertTrue(progressAtReentry < 1f)
            assertTrue(backdropAtReentry < 1f)

            standby.cancelExitAndAnimateEnter()
            assertFalse(standby.isExiting)
            assertEquals("反向接续应从当前进度起步，不跳变", progressAtReentry, standby.morphProgressForTest, 0.001f)
            assertEquals("反向接续背景幕布连续无闪屏", backdropAtReentry, standby.root.backdropScrim.alpha, 0.001f)
            assertEquals(scaleAtReentry, standby.coverCard.scaleX, 0.001f)
            idle(120)
            assertTrue("反向入场进度应回升", standby.morphProgressForTest > progressAtReentry)
            assertTrue("反向入场背景幕布 alpha 应回升", standby.root.backdropScrim.alpha > backdropAtReentry)

            idle(StandbyAodPolicy.ENTER_TOTAL_DURATION_MS + 300L)
            assertEquals(1f, standby.morphProgressForTest, 0.0001f)
            assertEquals(1f, standby.root.backdropScrim.alpha, 0.0001f)
            assertEquals(1f, standby.root.morphFrame.alpha, 0.0001f)
            assertEquals(1f, standby.coverCard.scaleX, 0.0001f)
            assertSame("反向入场不得误释放", standby, state.standbyOverlay)
            assertNotNull(standby.root.parent)
            // 旧的退场动画不得再在结束时释放覆盖层。
            idle(500)
            assertSame(standby, state.standbyOverlay)
            assertNotNull(standby.root.parent)
        } finally {
            standby.release()
        }
    }

    @Test
    fun `hard destroy paths release the standby overlay immediately even while exiting`() {
        val standbyA = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        val stateA = ControllerState(fullAod = true, aodActive = true, playing = true, standbyOverlay = standbyA)
        NotificationMediaAodLyricHooker.dismissStandbyOverlay(stateA, animate = true)
        NotificationMediaAodLyricHooker.removeStandbyOverlay(stateA)
        assertNull(stateA.standbyOverlay)
        assertNull(standbyA.root.parent)
        idle(StandbyAodPolicy.EXIT_DURATION_MS + 100L) // 已取消的退场动画不应再有副作用。

        // animate = false 等同硬销毁。
        val standbyB = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        val stateB = ControllerState(fullAod = true, aodActive = true, playing = true, standbyOverlay = standbyB)
        NotificationMediaAodLyricHooker.dismissStandbyOverlay(stateB, animate = false)
        assertNull(stateB.standbyOverlay)
        assertNull(standbyB.root.parent)

        // releaseAll：同步立即释放。
        val standbyC = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        val stateC = ControllerState(fullAod = true, aodActive = true, playing = true, standbyOverlay = standbyC)
        registerControllerState(stateC)
        NotificationMediaAodLyricHooker.releaseAll()
        assertNull(stateC.standbyOverlay)
        assertNull(standbyC.root.parent)
    }

    @Test
    fun `artwork change crossfades over the old cover and releases the old bitmap afterwards`() {
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            val first = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
            val second = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
            standby.commitArtworkForTest(first, MediaFlowArtwork.prepare(first, blur = false))
            assertNotNull(standby.coverImageView.drawable)
            assertNull("首次挂载没有上一张封面，不做淡变", standby.coverUnderlayView.drawable)
            assertEquals(1f, standby.coverImageView.alpha, 0.001f)

            standby.commitArtworkForTest(second, MediaFlowArtwork.prepare(second, blur = false))
            assertNotNull("旧封面应垫在底层", standby.coverUnderlayView.drawable)
            assertEquals(0f, standby.coverImageView.alpha, 0.001f)
            assertFalse(first.isRecycled)
            idle(StandbyAodPolicy.ARTWORK_CROSSFADE_MS / 2)
            val midAlpha = standby.coverImageView.alpha
            assertTrue("淡变中途 alpha 应在 (0,1): $midAlpha", midAlpha in 0.001f..0.999f)
            idle(StandbyAodPolicy.ARTWORK_CROSSFADE_MS)
            assertEquals(1f, standby.coverImageView.alpha, 0.001f)
            assertNull(standby.coverUnderlayView.drawable)
            assertTrue("淡变结束后旧封面位图应释放", first.isRecycled)
        } finally {
            standby.release()
        }
    }

    @Test
    fun `first mount shows the available fallback album drawable immediately before async loading`() {
        StandbyPlaceholderFingerprintCache.clearForTest()
        StandbyPlaceholderFingerprintCache.prewarmForContext(activity, "com.example.music")
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            standby.bind(
                title = "First Frame",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = testCoverDrawable(Color.MAGENTA),
                timeline = LyriconDataBridge.LyricTimelineSnapshot(emptyList(), -1, false, 3),
                preparedLines = listOf(preparedLine("Line")),
                activeIndex = 0,
                style = standbyStyle(),
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            assertNotNull("异步加载未完成前应先即时显示原生封面", standby.coverImageView.drawable)
        } finally {
            standby.release()
        }
    }

    @Test
    fun `one slot artwork cache returns independent copies and is cleared by releaseAll`() {
        StandbyArtworkCache.clear()
        val cover = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GREEN) }
        val flow = requireNotNull(MediaFlowArtwork.prepare(cover, blur = false))
        StandbyArtworkCache.put("track-a", cover, flow)
        val hit = requireNotNull(StandbyArtworkCache.obtain("track-a"))
        assertTrue(hit.cover !== cover)
        assertSame(flow, hit.flow)
        assertNull(StandbyArtworkCache.obtain("track-b"))

        // 1 槽位：写入新曲目会顶掉旧曲目。
        val cover2 = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        StandbyArtworkCache.put("track-b", cover2, flow)
        assertNull(StandbyArtworkCache.obtain("track-a"))
        assertNotNull(StandbyArtworkCache.obtain("track-b"))

        NotificationMediaAodLyricHooker.releaseAll()
        assertFalse(StandbyArtworkCache.hasEntry())
        assertNull(StandbyArtworkCache.obtain("track-b"))
    }

    @Test
    @Config(qualifiers = "w400dp-h890dp-xxhdpi")
    fun `mid-song interlude insertion starts below the previous active line without overlapping it`() {
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            val base = (0 until 10).map { preparedLine("Mid song line $it") }
            bindManual(standby, base, activeIndex = 4)
            layoutRoot1200()
            idle(StandbyAodPolicy.waveTotalDurationMs(8) + 100L)

            val prevActive = standby.lyricsColumn.getChildAt(4)
            val prevActiveVisualTop = visualTop(standby, prevActive)
            val prevActiveVisualBottom = prevActiveVisualTop + prevActive.height
            assertTrue("前置应已滚动到第 4 句", standby.lyricsColumn.translationY < -1f)

            // 在第 4 句与第 5 句之间插入曲中间奏，并切换焦点到间奏行（index = 5）。
            val withInterlude = base.take(5) + preparedLine("•••", interlude = true) + base.drop(5)
            bindManual(standby, withInterlude, activeIndex = 5)
            layoutRoot1200()

            val inserted = standby.lyricsColumn.getChildAt(5)
            val insertedStartVisualTop = visualTop(standby, inserted)
            assertSame("上一句视图必须保留原实例", prevActive, standby.lyricsColumn.getChildAt(4))
            assertEquals("帧 0 上一句视觉位置零跳变", prevActiveVisualTop, visualTop(standby, prevActive), 1f)
            assertTrue(
                "帧 0 新插入曲中间奏应从上一句下方起步，不得重叠在上一句正文之上: " +
                    "insertedTop=$insertedStartVisualTop prevBottom=$prevActiveVisualBottom",
                insertedStartVisualTop >= prevActiveVisualBottom - 1f,
            )

            idle(StandbyAodPolicy.waveTotalDurationMs(8) + 200L)
            val expectedTarget = StandbyAodPolicy.computeScrollTranslationY(
                inserted.top,
                inserted.height,
                standby.lyricsViewport.height,
            )
            assertEquals(expectedTarget, standby.lyricsColumn.translationY, 0.5f)
            assertEquals(0f, inserted.translationY, 0.01f)
            assertTrue("最终间奏应向上滑入阅读位", visualTop(standby, inserted) < insertedStartVisualTop - 10f)
        } finally {
            standby.release()
        }
    }

    @Test
    fun `paused standby keeps draw wakelock while enter animation is still running across no-op bind`() {
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            val lines = listOf(preparedLine("Paused line"))
            val style = standbyStyle().copy(pauseStyle = RootConstants.AOD_PAUSE_STYLE_KEEP_LYRICS)
            val timeline = LyriconDataBridge.LyricTimelineSnapshot(emptyList(), -1, false, 11)
            standby.animateEnter()
            standby.bind(
                title = "Paused",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = timeline,
                preparedLines = lines,
                activeIndex = 0,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = false,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            idle(100)
            // 进场动画中途触发无变化 bind，不应提前释放绘制唤醒锁。
            standby.bind(
                title = "Paused",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = timeline,
                preparedLines = lines,
                activeIndex = 0,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = false,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            assertTrue("暂停态进场动画中途不应释放绘制唤醒锁", standby.drawWakeLock.isHeld)
        } finally {
            standby.release()
        }
    }

    @Test
    @Config(qualifiers = "w400dp-h890dp-xxhdpi")
    fun `early interlude removal spawns shrinking ghost dots in exitingLayer visible in Skia and never hard cuts`() {
        val style = standbyStyle()
        LyriconDataBridge.updateSong(
            Song(
                id = "ghost-exit-song",
                name = "Intro Ghost",
                artist = "Artist",
                lyrics = listOf(
                    RichLyricLine(begin = 12_000, end = 16_000, text = "First lyric line"),
                    RichLyricLine(begin = 16_000, end = 20_000, text = "Second lyric line"),
                ),
            )
        )
        // 停在前奏亮起阶段（三点满亮可见，模拟提前切句/seek/位置跳变）。
        LyriconDataBridge.updatePosition(8_000L)
        val tIntro = LyriconDataBridge.timelineSnapshot()
        val (pIntro, idxIntro) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
            timeline = tIntro,
            style = style,
            playerPackageName = "com.example.music",
            context = activity,
            prefsOverride = prefs,
        )
        assertEquals(0, idxIntro)
        assertTrue(pIntro[0].isInterlude)

        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            standby.bind(
                title = "Intro Ghost",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = tIntro,
                preparedLines = pIntro,
                activeIndex = idxIntro,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            layoutRoot1200()
            // 提前跳到第一句歌词：前奏指示器在仍然可见状态下被移除。
            LyriconDataBridge.updatePosition(12_500L)
            val tFirst = LyriconDataBridge.timelineSnapshot()
            val (pFirst, idxFirst) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
                timeline = tFirst,
                style = style,
                playerPackageName = "com.example.music",
                context = activity,
                prefsOverride = prefs,
            )
            assertEquals(0, idxFirst)
            assertFalse(pFirst[0].isInterlude)

            standby.bind(
                title = "Intro Ghost",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = tFirst,
                preparedLines = pFirst,
                activeIndex = idxFirst,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            layoutRoot1200()

            assertEquals("提前移除可见间奏必须派生退场幽灵视图", 1, standby.exitingInterludeGhostCountForTest)
            assertEquals(1, standby.lyricsViewport.exitingLayer.childCount)
            val ghost = standby.lyricsViewport.exitingLayer.getChildAt(0)

            // 退场中途：幽灵仍在缩小淡出，并在 Skia 渲染中有可见亮像素。
            idle(100)
            assertTrue("退场中途幽灵透明度应在 (0,1): ${ghost.alpha}", ghost.alpha in 0.01f..0.99f)
            assertTrue("退场中途幽灵应持续缩小: ${ghost.scaleX}", ghost.scaleX < 0.99f)
            val ghostBitmap = Bitmap.createBitmap(
                standby.lyricsViewport.width,
                standby.lyricsViewport.height,
                Bitmap.Config.ARGB_8888,
            )
            try {
                standby.lyricsViewport.exitingLayer.draw(Canvas(ghostBitmap))
                val pixels = IntArray(ghostBitmap.width * ghostBitmap.height)
                ghostBitmap.getPixels(pixels, 0, ghostBitmap.width, 0, 0, ghostBitmap.width, ghostBitmap.height)
                val brightCount = pixels.count { Color.alpha(it) >= 20 && Color.red(it) >= 120 }
                assertTrue("Skia 渲染中退场幽灵圆点必须可见: brightCount=$brightCount", brightCount > 0)
            } finally {
                ghostBitmap.recycle()
            }

            // 退场结束：幽灵彻底移除且无残留。
            idle(StandbyAodPolicy.INTERLUDE_EXIT_GHOST_MS + 150L)
            assertEquals(0, standby.exitingInterludeGhostCountForTest)
            assertEquals(0, standby.lyricsViewport.exitingLayer.childCount)
        } finally {
            standby.release()
        }
    }

    @Test
    @Config(qualifiers = "w400dp-h890dp-xxhdpi")
    fun `waking during an interlude freezes dots instead of flashing literal bullet characters`() {
        val style = standbyStyle()
        LyriconDataBridge.updateSong(
            Song(
                id = "wake-interlude-song",
                name = "Wake Intro",
                artist = "Artist",
                lyrics = listOf(
                    RichLyricLine(begin = 12_000, end = 16_000, text = "Real lyric"),
                ),
            )
        )
        LyriconDataBridge.updatePosition(5_000L)
        val timeline = LyriconDataBridge.timelineSnapshot()
        val (prepared, activeIndex) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
            timeline = timeline,
            style = style,
            playerPackageName = "com.example.music",
            context = activity,
            prefsOverride = prefs,
        )
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            standby.bind(
                title = "Wake Intro",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = timeline,
                preparedLines = prepared,
                activeIndex = activeIndex,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            layoutRoot1200()
            val interludeItem = standby.lyricsColumn.getChildAt(0) as LinearLayout
            val mainView = interludeItem.getChildAt(0) as AodWordSyncTextView
            assertTrue(mainView.isInterludeIndicator)
            assertTrue(mainView.interludePlaceholderMode)

            standby.animateExit {}
            assertTrue("唤醒退场期间间奏行应保持冻结三点模式，不得退化为字面文本", mainView.isInterludeIndicator)
            assertTrue(mainView.interludePlaceholderMode)
        } finally {
            standby.release()
        }
    }

    @Test
    @Config(qualifiers = "w400dp-h890dp-xxhdpi")
    fun `anchored lockscreen card morph rotates cover 0 to 90 degrees expands clip rect and reverses cleanly on exit`() {
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        standby.root.updateOrientationMode(RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE)
        val state = ControllerState(fullAod = true, aodActive = true, playing = true, standbyOverlay = standby)
        try {
            layoutRoot1200()
            val anchor = StandbyTransitionAnchor(
                cardRect = StandbyRect(48f, 920f, 1152f, 1420f),
                albumRect = StandbyRect(96f, 968f, 280f, 1152f),
                cardCornerRadiusPx = 84f,
            )
            val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.CYAN) }
            standby.commitArtworkForTest(bitmap, MediaFlowArtwork.prepare(bitmap, blur = false))

            standby.animateEnter(anchor = anchor)
            assertTrue("入场帧 0 应开启卡片圆角裁剪", standby.root.morphFrame.clipToOutline)
            assertEquals(anchor.cardRect, standby.root.morphFrame.currentClipRectForTest)
            assertEquals(84f, standby.root.morphFrame.currentCornerRadiusPxForTest, 0.5f)
            assertEquals(-90f, standby.coverCard.rotation, 0.01f)
            assertEquals(0f, standby.root.backdropScrim.alpha, 0.001f)
            assertTrue(standby.root.morphFrame.alpha >= 0.02f)

            // 帧 0 封面中心叠加画布 +90° 后应精确落在锁屏 albumRect 中心。
            val geometry = StandbyAodPolicy.resolveCanvasGeometry(standby.root.width, standby.root.height)
            val mappedCenter = StandbyAodPolicy.mapCanvasPointToContainer(
                geometry,
                standby.coverCard.left + standby.coverCard.width / 2f + standby.coverCard.translationX,
                standby.coverCard.top + standby.coverCard.height / 2f + standby.coverCard.translationY,
            )
            assertEquals(anchor.albumRect!!.centerX, mappedCenter.x, 1.5f)
            assertEquals(anchor.albumRect.centerY, mappedCenter.y, 1.5f)

            idle(200)
            val midClip = requireNotNull(standby.root.morphFrame.currentClipRectForTest)
            assertTrue("裁剪框应向全屏扩张: width=${midClip.width}", midClip.width > anchor.cardRect.width)
            assertTrue(
                "圆角应随扩张从卡片圆角 (84px) 平滑过渡到屏幕圆角 (114px): corner=${standby.root.morphFrame.currentCornerRadiusPxForTest}",
                standby.root.morphFrame.currentCornerRadiusPxForTest > 84f &&
                    standby.root.morphFrame.currentCornerRadiusPxForTest <= StandbyAodPolicy.DEFAULT_SCREEN_CORNER_RADIUS_DP * 3f + 0.5f,
            )
            assertTrue("封面应从 -90° 旋转朝 0° 收敛: rot=${standby.coverCard.rotation}", standby.coverCard.rotation > -89f && standby.coverCard.rotation < 0f)

            idle(StandbyAodPolicy.ENTER_TOTAL_DURATION_MS + 200L)
            assertFalse("稳态应关闭裁剪", standby.root.morphFrame.clipToOutline)
            assertEquals(0f, standby.coverCard.rotation, 0.01f)
            assertEquals(1f, standby.coverCard.scaleX, 0.001f)
            assertEquals(0f, standby.coverCard.translationX, 0.1f)
            assertEquals(0f, standby.coverCard.translationY, 0.1f)
            assertEquals(1f, standby.root.backdropScrim.alpha, 0.001f)

            // 唤醒退场：反向缩回卡片与封面。
            NotificationMediaAodLyricHooker.dismissStandbyOverlay(state, animate = true, anchor = anchor)
            idle(120)
            assertTrue("退场中途应重新启用圆角裁剪缩回卡片", standby.root.morphFrame.clipToOutline)
            assertTrue("退场中途封面应反向旋转回 -90°", standby.coverCard.rotation < -1f)
            val exitMidRotation = standby.coverCard.rotation
            val exitMidProgress = standby.morphProgressForTest

            // 中途再次熄屏：从当前旋转与进度无缝接续回 Standby。
            standby.cancelExitAndAnimateEnter(anchor = anchor)
            assertEquals(exitMidProgress, standby.morphProgressForTest, 0.001f)
            assertEquals(exitMidRotation, standby.coverCard.rotation, 0.05f)
            idle(StandbyAodPolicy.ENTER_TOTAL_DURATION_MS + 200L)
            assertEquals(0f, standby.coverCard.rotation, 0.01f)
            assertSame(standby, state.standbyOverlay)
        } finally {
            standby.release()
        }
    }

    @Test
    fun `full aod transition hook ignores card style so classic lockscreen card timing is untouched`() {
        val state = ControllerState(fullAod = false, aodActive = false, playing = true)
        registerControllerState(state)
        // 默认样式为卡片模式（非 Standby），收到 NotifiFullAodController 起点信号不得提前改写 fullAod。
        NotificationMediaAodLyricHooker.onFullAodTransitionStarted(entering = true, fromDesktop = false)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse("卡片模式下不得提前将 fullAod 置为 true", state.fullAod)
        assertNull(state.standbyOverlay)
    }

    @Test
    fun `lazy item views only attach non-blank child rows instead of eight eager views`() {
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            val lines = listOf(
                preparedLine("Main only"),
                StandbyPreparedLine(
                    sourceLine = null,
                    content = AodLyricContent(
                        main = "Main with translation",
                        translation = "中文翻译",
                        backing = "",
                        backingTranslation = "",
                        overlappingMain = "",
                        overlappingTranslation = "",
                        overlappingBacking = "",
                        overlappingBackingTranslation = "",
                        next = "",
                        mainAlignment = AodLyricAlignment.LEFT,
                        backingAlignment = AodLyricAlignment.LEFT,
                        overlappingAlignment = AodLyricAlignment.LEFT,
                        overlappingBackingAlignment = AodLyricAlignment.LEFT,
                        nextAlignment = AodLyricAlignment.LEFT,
                    ),
                    isInterlude = false,
                    isNextSongPreview = false,
                ),
                StandbyPreparedLine(
                    sourceLine = null,
                    content = AodLyricContent(
                        main = "Main line",
                        translation = "主翻译",
                        backing = "Backing vocal",
                        backingTranslation = "",
                        overlappingMain = "",
                        overlappingTranslation = "",
                        overlappingBacking = "",
                        overlappingBackingTranslation = "",
                        next = "",
                        mainAlignment = AodLyricAlignment.LEFT,
                        backingAlignment = AodLyricAlignment.LEFT,
                        overlappingAlignment = AodLyricAlignment.LEFT,
                        overlappingBackingAlignment = AodLyricAlignment.LEFT,
                        nextAlignment = AodLyricAlignment.LEFT,
                    ),
                    isInterlude = false,
                    isNextSongPreview = false,
                ),
            )
            standby.bind(
                title = "Song",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = LyriconDataBridge.LyricTimelineSnapshot(emptyList(), 0, false, 81),
                preparedLines = lines,
                activeIndex = 0,
                style = standbyStyle(),
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            val mainOnlyItem = standby.lyricsColumn.getChildAt(0) as LinearLayout
            val bilingualItem = standby.lyricsColumn.getChildAt(1) as LinearLayout
            val backingItem = standby.lyricsColumn.getChildAt(2) as LinearLayout
            assertEquals("纯主句行应仅挂载 1 个子视图", 1, mainOnlyItem.childCount)
            assertEquals("双语行应仅挂载 2 个子视图", 2, bilingualItem.childCount)
            assertEquals("主句+翻译+伴唱行应仅挂载 3 个子视图", 3, backingItem.childCount)
            assertTrue(mainOnlyItem.getChildAt(0) is AodWordSyncTextView)
        } finally {
            standby.release()
        }
    }

    @Test
    fun `morph freezes flow background and toggles hardware layers then restores cleanly`() {
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        val state = ControllerState(fullAod = true, aodActive = true, playing = true, standbyOverlay = standby)
        try {
            layoutRoot1200()
            val anchor = StandbyTransitionAnchor(
                cardRect = StandbyRect(48f, 920f, 1152f, 1420f),
                albumRect = StandbyRect(96f, 968f, 280f, 1152f),
                cardCornerRadiusPx = 84f,
            )

            assertFalse(standby.flowBackground.isMorphFrozenForTest)
            assertEquals(View.LAYER_TYPE_NONE, standby.coverCard.layerType)
            assertEquals(View.LAYER_TYPE_NONE, standby.lyricsViewport.layerType)

            standby.animateEnter(anchor = anchor)
            assertTrue("入场变形期间流光背景必须冻结以防 CPU 模糊掉帧", standby.flowBackground.isMorphFrozenForTest)
            assertEquals("coverCard 禁止挂 LAYER_TYPE_HARDWARE 以免压制渐进模糊 RenderEffect", View.LAYER_TYPE_NONE, standby.coverCard.layerType)
            assertEquals(View.LAYER_TYPE_HARDWARE, standby.lyricsViewport.layerType)

            idle(StandbyAodPolicy.ENTER_TOTAL_DURATION_MS + 200L)
            assertFalse("入场结束后必须恢复流光流动", standby.flowBackground.isMorphFrozenForTest)
            assertEquals(View.LAYER_TYPE_NONE, standby.coverCard.layerType)
            assertEquals(View.LAYER_TYPE_NONE, standby.lyricsViewport.layerType)

            NotificationMediaAodLyricHooker.dismissStandbyOverlay(state, animate = true, anchor = anchor)
            assertTrue("退场变形期间流光背景必须冻结", standby.flowBackground.isMorphFrozenForTest)
            assertEquals("退场变形期间 coverCard 同样禁止挂 LAYER_TYPE_HARDWARE", View.LAYER_TYPE_NONE, standby.coverCard.layerType)
            assertEquals(View.LAYER_TYPE_HARDWARE, standby.lyricsViewport.layerType)

            idle(StandbyAodPolicy.EXIT_DURATION_MS + 200L)
            assertFalse("退场结束后必须恢复流光状态与硬件层", standby.flowBackground.isMorphFrozenForTest)
            assertEquals(View.LAYER_TYPE_NONE, standby.coverCard.layerType)
            assertEquals(View.LAYER_TYPE_NONE, standby.lyricsViewport.layerType)
            assertNull(state.standbyOverlay)
        } finally {
            standby.release()
        }
    }

    @Test
    fun `enter animation defers start until first layout predraw so layout time is not eaten`() {
        val unlaidHost = FrameLayout(activity)
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(unlaidHost, activity)
        standby.root.updateOrientationMode(RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE)
        try {
            assertFalse("新建覆盖层尚未布局", standby.root.isLaidOut)
            val anchor = StandbyTransitionAnchor(
                cardRect = StandbyRect(48f, 920f, 1152f, 1420f),
                albumRect = StandbyRect(96f, 968f, 280f, 1152f),
                cardCornerRadiusPx = 84f,
            )
            standby.animateEnter(anchor = anchor)
            assertTrue("未布局前应挂起等待首帧 OnPreDraw", standby.isEnterPendingLayoutForTest)
            assertEquals(0f, standby.morphProgressForTest, 0.0001f)
            assertTrue(standby.root.morphFrame.clipToOutline)
            assertEquals(-90f, standby.coverCard.rotation, 0.01f)

            // 模拟首帧排版延迟 50ms（短于兜底超时）：动画仍停在帧 0，未被吞掉时间。
            idle(50)
            assertEquals(0f, standby.morphProgressForTest, 0.0001f)

            // 首帧布局完成并触发 OnPreDraw：正式从 progress=0 起播并走完全程。
            unlaidHost.measure(
                View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2670, View.MeasureSpec.EXACTLY),
            )
            unlaidHost.layout(0, 0, 1200, 2670)
            standby.root.viewTreeObserver.dispatchOnPreDraw()
            assertFalse(standby.isEnterPendingLayoutForTest)

            idle(250)
            assertTrue(
                "250ms 处于 S 曲线主体展开段: progress=${standby.morphProgressForTest}",
                standby.morphProgressForTest in 0.25f..0.65f,
            )
            idle(StandbyAodPolicy.ENTER_TOTAL_DURATION_MS + 200L)
            assertEquals(1f, standby.morphProgressForTest, 0.0001f)
            assertFalse(standby.root.morphFrame.clipToOutline)
            assertFalse(standby.flowBackground.isMorphFrozenForTest)
            assertEquals(View.LAYER_TYPE_NONE, standby.coverCard.layerType)
        } finally {
            standby.release()
        }
    }

    @Test
    @Config(qualifiers = "w400dp-h890dp-xxhdpi")
    fun `hero cover lives above morphFrame without clipping or alpha fade and preserves lockscreen anchor on exit`() {
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        standby.root.updateOrientationMode(RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE)
        val state = ControllerState(fullAod = true, aodActive = true, playing = true, standbyOverlay = standby)
        try {
            layoutRoot1200()

            // 1. Hero Cover 层级不变量：位于 morphFrame 之上、无裁剪且不截获点击/焦点，coverCard 不在 morphFrame 内。
            val root = standby.root
            val morphIndex = root.indexOfChild(root.morphFrame)
            val heroIndex = root.indexOfChild(root.heroCoverLayer)
            assertTrue("heroCoverLayer 必须位于 morphFrame 之上", heroIndex > morphIndex)
            assertFalse(root.heroCoverLayer.clipChildren)
            assertFalse(root.heroCoverLayer.clipToPadding)
            assertFalse(root.heroCoverLayer.isClickable)
            assertFalse(root.heroCoverLayer.isFocusable)
            assertFalse(root.heroCoverLayer.heroCanvas.clipChildren)
            assertFalse(root.heroCoverLayer.heroCanvas.clipToPadding)
            assertSame(root.heroCoverLayer.heroCanvas, standby.coverCard.parent)

            // 2. 传入真实锁屏卡片锚点（1108x582）与封面图：帧 0 coverCard.alpha=1.0 且像素对齐 albumRect。
            val lockAnchor = StandbyTransitionAnchor(
                cardRect = StandbyRect(46f, 920f, 1154f, 1502f),
                albumRect = StandbyRect(94f, 968f, 278f, 1152f),
                cardCornerRadiusPx = 84f,
            )
            val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.CYAN) }
            standby.commitArtworkForTest(bitmap, MediaFlowArtwork.prepare(bitmap, blur = false))
            standby.animateEnter(anchor = lockAnchor)

            assertEquals("入场帧 0 封面不透明直接起飞", 1f, standby.coverCard.alpha, 0.0001f)
            assertEquals("morphFrame 起始 alpha 为 0.02 但不影响顶层 Hero Cover", StandbyAodPolicy.ENTER_ROOT_START_ALPHA, root.morphFrame.alpha, 0.0001f)
            assertEquals(-90f, standby.coverCard.rotation, 0.01f)

            // 验证帧 0 Skia 绘制时，即使 morphFrame 几乎透明且开启圆角裁剪，Hero Cover 仍在 albumRect 位置完整可见。
            val frame0Bitmap = Bitmap.createBitmap(1200, 2670, Bitmap.Config.ARGB_8888)
            try {
                root.draw(Canvas(frame0Bitmap))
                val samplePx = frame0Bitmap.getPixel(lockAnchor.albumRect!!.centerX.roundToInt(), lockAnchor.albumRect.centerY.roundToInt())
                assertTrue("帧 0 锁屏封面位置应清晰绘出顶层青色封面: alpha=${Color.alpha(samplePx)} blue=${Color.blue(samplePx)}", Color.alpha(samplePx) >= 240 && Color.blue(samplePx) >= 200)
            } finally {
                frame0Bitmap.recycle()
            }

            idle(StandbyAodPolicy.ENTER_TOTAL_DURATION_MS + 200L)

            // 3. 退场时系统 Full AOD 传入被压扁的 1108x429 锚点：必须保留锁屏态 1108x582 入场锚点不被覆盖。
            val squishedAodAnchor = StandbyTransitionAnchor(
                cardRect = StandbyRect(46f, 1000f, 1154f, 1429f),
                albumRect = StandbyRect(94f, 1020f, 250f, 1176f),
                cardCornerRadiusPx = 84f,
            )
            NotificationMediaAodLyricHooker.dismissStandbyOverlay(state, animate = true, anchor = squishedAodAnchor)
            assertSame("退场不得用压扁的 Full AOD 锚点覆盖入场锁屏锚点", lockAnchor, standby.transitionAnchorSnapshot)
            idle(StandbyAodPolicy.EXIT_DURATION_MS + 200L)
            assertNull(state.standbyOverlay)
        } finally {
            standby.release()
        }
    }

    @Test
    @Config(qualifiers = "w400dp-h890dp-xxhdpi")
    fun `hero cover synthesizes card-left launch rect when albumRect is null`() {
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        standby.root.updateOrientationMode(RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE)
        try {
            layoutRoot1200()
            val cardOnlyAnchor = StandbyTransitionAnchor(
                cardRect = StandbyRect(46f, 920f, 1154f, 1502f),
                albumRect = null,
                cardCornerRadiusPx = 84f,
            )
            val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.MAGENTA) }
            standby.commitArtworkForTest(bitmap, MediaFlowArtwork.prepare(bitmap, blur = false))
            standby.animateEnter(anchor = cardOnlyAnchor)

            assertEquals(1f, standby.coverCard.alpha, 0.0001f)
            assertEquals(-90f, standby.coverCard.rotation, 0.01f)
            val geometry = StandbyAodPolicy.resolveCanvasGeometry(standby.root.width, standby.root.height)
            val mappedCenter = StandbyAodPolicy.mapCanvasPointToContainer(
                geometry,
                standby.coverCard.left + standby.coverCard.width / 2f + standby.coverCard.translationX,
                standby.coverCard.top + standby.coverCard.height / 2f + standby.coverCard.translationY,
            )
            assertTrue("合成起始位置必须落在媒体卡片范围内", mappedCenter.x in cardOnlyAnchor.cardRect.left..cardOnlyAnchor.cardRect.right)
            assertEquals(cardOnlyAnchor.cardRect.centerY, mappedCenter.y, 1.5f)
            idle(StandbyAodPolicy.ENTER_TOTAL_DURATION_MS + 200L)
        } finally {
            standby.release()
        }
    }

    @Test
    fun `flow background morphFrozen and scrollFrozen are independent and startWave freezes flow during scroll`() {
        val flowView = MediaFlowBackgroundView(activity, appleMusicStyle = true)
        try {
            assertFalse(flowView.isFrozenForTest)
            flowView.setMorphFrozen(true)
            flowView.setScrollFrozen(true)
            assertTrue(flowView.isMorphFrozenForTest)
            assertTrue(flowView.isScrollFrozenForTest)
            assertTrue(flowView.isFrozenForTest)

            // 解除 scrollFrozen 时，morphFrozen 仍生效，绝不可提前解冻。
            flowView.setScrollFrozen(false)
            assertFalse(flowView.isScrollFrozenForTest)
            assertTrue(flowView.isMorphFrozenForTest)
            assertTrue("morphFrozen 仍开启时总冻结态必须保持", flowView.isFrozenForTest)

            // 再次同态叠加并解除 morphFrozen：仅在两者全 false 后恢复。
            flowView.setScrollFrozen(true)
            flowView.setMorphFrozen(false)
            assertTrue("scrollFrozen 仍开启时总冻结态必须保持", flowView.isFrozenForTest)
            flowView.setScrollFrozen(false)
            assertFalse(flowView.isFrozenForTest)
        } finally {
            flowView.release()
        }

        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            val lines = (0 until 20).map { preparedLine("Scroll Freeze Line $it") }
            bindManual(standby, lines, activeIndex = 0)
            layoutRoot1200()
            assertFalse(standby.flowBackground.isScrollFrozenForTest)

            bindManual(standby, lines, activeIndex = 6)
            assertFalse("波浪滚动期间不得冻结流光背景", standby.flowBackground.isScrollFrozenForTest)
            idle(StandbyAodPolicy.waveTotalDurationMs(8) + 200L)
            assertFalse("波浪滚动结束后流光背景保持流动", standby.flowBackground.isScrollFrozenForTest)
        } finally {
            standby.release()
        }
    }

    @Test
    fun `apple lyrics flow renderer computes subsequent frames asynchronously with double buffer and releases cleanly`() {
        val artworkBitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val artwork = requireNotNull(MediaFlowArtwork.prepare(artworkBitmap, blur = false))
        val readyCount = AtomicInteger(0)
        val renderer = AppleLyricsFlowRenderer(activity, artwork) {
            readyCount.incrementAndGet()
        }
        val target = Bitmap.createBitmap(120, 80, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(target)
            // 帧 0 冷绘制同步产出，确保首帧无黑屏。
            renderer.draw(canvas, 120, 80, seconds = 0f, fraction = 1f, tone = MediaFlowTone.DARK)
            val centerPixel = target.getPixel(60, 40)
            assertTrue("帧 0 应有非透明流光着色像素", Color.alpha(centerPixel) == 255)

            // 后续帧在后台单线程计算双缓冲并投递 onFrameReady 到主线程 Looper。
            renderer.draw(canvas, 120, 80, seconds = 2f, fraction = 1f, tone = MediaFlowTone.DARK)
            val deadline = System.currentTimeMillis() + 3_000L
            while (readyCount.get() == 0 && System.currentTimeMillis() < deadline) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
                if (readyCount.get() == 0) Thread.sleep(10)
            }
            assertNull("后台模糊线程不应抛出异常: ${renderer.lastWorkerErrorForTest}", renderer.lastWorkerErrorForTest)
            assertTrue(
                "后台模糊线程应在合理时间内触发 onFrameReady (pending=${renderer.hasPendingSwap}, active=${renderer.isWorkerActiveForTest}, notifyPending=${renderer.isFrameNotifyPendingForTest}, next=${shadowOf(Looper.getMainLooper()).nextScheduledTaskTime})",
                readyCount.get() >= 1,
            )
            assertTrue("后台产出帧在交换前应进入就绪双缓冲", renderer.hasPendingSwap)

            // 在非冻结状态下以相同 (seconds=2f, fraction=1f, tone=DARK) 交换上屏：绝不再自激触发后台线程。
            val countBeforeSwap = readyCount.get()
            renderer.draw(canvas, 120, 80, seconds = 2f, fraction = 1f, tone = MediaFlowTone.DARK)
            assertFalse("draw 交换后就绪双缓冲应清空", renderer.hasPendingSwap)
            assertFalse("交换同参数帧后不得再次启动后台线程", renderer.isWorkerActiveForTest)

            // 再次以相同 (seconds=2f, fraction=1f, tone=DARK, generation) 重绘，仍保持静默不空转。
            repeat(3) {
                renderer.draw(canvas, 120, 80, seconds = 2f, fraction = 1f, tone = MediaFlowTone.DARK)
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
            }
            assertFalse(renderer.isWorkerActiveForTest)
            assertFalse(renderer.hasPendingSwap)
            assertEquals("相同参数重复重绘不得产生额外 onFrameReady", countBeforeSwap, readyCount.get())

            // 仅当 seconds / fraction / tone / artwork 任一变化时才触发下一次异步渲染。
            val nextArtBmp = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
            val nextArt = requireNotNull(MediaFlowArtwork.prepare(nextArtBmp, blur = false))
            try {
                // (a) seconds 变化
                val beforeSec = readyCount.get()
                renderer.draw(canvas, 120, 80, seconds = 3f, fraction = 1f, tone = MediaFlowTone.DARK)
                val secDeadline = System.currentTimeMillis() + 3_000L
                while (readyCount.get() == beforeSec && System.currentTimeMillis() < secDeadline) {
                    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
                    if (readyCount.get() == beforeSec) Thread.sleep(10)
                }
                assertTrue("seconds 变化应触发下一次渲染", readyCount.get() > beforeSec)
                renderer.draw(canvas, 120, 80, seconds = 3f, fraction = 1f, tone = MediaFlowTone.DARK)
                assertFalse(renderer.isWorkerActiveForTest)

                // (b) fraction 变化
                val beforeFrac = readyCount.get()
                renderer.draw(canvas, 120, 80, seconds = 3f, fraction = 0.5f, tone = MediaFlowTone.DARK)
                val fracDeadline = System.currentTimeMillis() + 3_000L
                while (readyCount.get() == beforeFrac && System.currentTimeMillis() < fracDeadline) {
                    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
                    if (readyCount.get() == beforeFrac) Thread.sleep(10)
                }
                assertTrue("fraction 变化应触发下一次渲染", readyCount.get() > beforeFrac)
                renderer.draw(canvas, 120, 80, seconds = 3f, fraction = 0.5f, tone = MediaFlowTone.DARK)
                assertFalse(renderer.isWorkerActiveForTest)

                // (c) tone 变化
                val beforeTone = readyCount.get()
                renderer.draw(canvas, 120, 80, seconds = 3f, fraction = 0.5f, tone = MediaFlowTone.LIGHT)
                val toneDeadline = System.currentTimeMillis() + 3_000L
                while (readyCount.get() == beforeTone && System.currentTimeMillis() < toneDeadline) {
                    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
                    if (readyCount.get() == beforeTone) Thread.sleep(10)
                }
                assertTrue("tone 变化应触发下一次渲染", readyCount.get() > beforeTone)
                renderer.draw(canvas, 120, 80, seconds = 3f, fraction = 0.5f, tone = MediaFlowTone.LIGHT)
                assertFalse(renderer.isWorkerActiveForTest)

                // (d) artwork 变化
                val beforeArt = readyCount.get()
                renderer.updateArtwork(nextArt, playing = true)
                renderer.draw(canvas, 120, 80, seconds = 3f, fraction = 0.5f, tone = MediaFlowTone.LIGHT)
                val artDeadline = System.currentTimeMillis() + 3_000L
                while (readyCount.get() == beforeArt && System.currentTimeMillis() < artDeadline) {
                    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
                    if (readyCount.get() == beforeArt) Thread.sleep(10)
                }
                assertTrue("artwork 变化应触发下一次渲染", readyCount.get() > beforeArt)
                renderer.draw(canvas, 120, 80, seconds = 3f, fraction = 0.5f, tone = MediaFlowTone.LIGHT)
                assertFalse(renderer.isWorkerActiveForTest)
            } finally {
                nextArtBmp.recycle()
            }
        } finally {
            renderer.release()
            assertTrue(renderer.isReleasedForTest)
            target.recycle()
            artworkBitmap.recycle()
        }
    }

    @Test
    @Config(qualifiers = "w400dp-h890dp-xxhdpi")
    fun `blur controller uses single shared animator quantizes radii and skips unchanged rows on line advance`() {
        val lines = (0 until 55).map { idx ->
            RichLyricLine(begin = (idx + 1) * 3_000L, end = (idx + 2) * 3_000L, text = "Perf Line $idx")
        }
        LyriconDataBridge.updateSong(Song(id = "perf-55", name = "Perf", artist = "Artist", lyrics = lines))
        LyriconDataBridge.updatePosition(4_000L) // activeIndex = 0
        val timeline = LyriconDataBridge.timelineSnapshot()
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)

        val applyCalls = mutableListOf<Pair<View, Int>>()
        val backend = object : StandbyHyperOsBlurBackend {
            override fun apply(view: View, radiusPx: Int): Boolean {
                applyCalls += view to radiusPx
                return true
            }

            override fun clear(view: View) = Unit
        }
        standby.setHyperOsBlurBackendForTest(backend)

        try {
            val animAdvStyle = standbyStyle().copy(
                standbyBlurEffect = AppleLyricsBlurPolicy.ADVANCED_MATERIAL,
                standbyBlurAnimation = true,
                standbyAdvancedBlurMinRadiusPx = 13,
                standbyAdvancedBlurMaxRadiusPx = 26,
            )
            val (prepared0, idx0) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
                timeline = timeline,
                style = animAdvStyle,
                playerPackageName = "com.example.music",
                context = activity,
                prefsOverride = prefs,
            )
            standby.bind(
                title = "Perf",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = timeline,
                preparedLines = prepared0,
                activeIndex = idx0,
                style = animAdvStyle,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            layoutRoot1200()
            idle(100)

            // 切到第 10 句：最多 ~13 行变化模糊，必须只创建 1 个共享模糊 ValueAnimator，且视觉动画仅驱动变化行（远少于 55）。
            val visualBefore = standby.visualAnimatorStartsForTest
            val blurCreationsBefore = standby.blurAnimatorCreationsForTest
            applyCalls.clear()
            LyriconDataBridge.updatePosition(34_000L) // activeIndex = 10
            val timeline10 = LyriconDataBridge.timelineSnapshot()
            val (prepared10, idx10) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
                timeline = timeline10,
                style = animAdvStyle,
                playerPackageName = "com.example.music",
                context = activity,
                prefsOverride = prefs,
            )
            assertEquals(10, idx10)
            standby.bind(
                title = "Perf",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = timeline10,
                preparedLines = prepared10,
                activeIndex = idx10,
                style = animAdvStyle,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )

            val visualStarted = standby.visualAnimatorStartsForTest - visualBefore
            val blurCreated = standby.blurAnimatorCreationsForTest - blurCreationsBefore
            assertEquals("多行模糊过渡必须复用单个共享 ValueAnimator", 1, blurCreated)
            assertTrue("55 行换句仅应为实际变化行创建视觉动画（实际=$visualStarted）", visualStarted in 1..20)
            assertTrue(standby.hasActiveBlurAnimatorForTest)

            idle(StandbyAodPolicy.BLUR_ANIMATION_DURATION_MS + StandbyAodPolicy.waveTotalDurationMs(8) + 200L)
            assertFalse("动画完成后共享模糊动画器应自动停止", standby.hasActiveBlurAnimatorForTest)

            // 验证 ReflectionStandbyHyperOsBlurBackend 仅首次设置 setMiSelfBlurType，且复用同一个空 ArrayList。
            val reflectionBackend = ReflectionStandbyHyperOsBlurBackend()
            var typeCalls = 0
            val passedLists = mutableListOf<ArrayList<Any>>()
            val fakeView = object : View(activity) {
                @Suppress("unused")
                fun setMiSelfBlurType(type: Int) {
                    typeCalls++
                }

                @Suppress("unused")
                fun setMiSelfBlur(radius: Int, params: ArrayList<Any>) {
                    passedLists += params
                }
            }
            assertTrue(reflectionBackend.apply(fakeView, 13))
            assertTrue(reflectionBackend.apply(fakeView, 20))
            reflectionBackend.clear(fakeView)
            assertEquals("setMiSelfBlurType 每个 View 仅应调用一次", 1, typeCalls)
            assertEquals(3, passedLists.size)
            assertSame("应复用同一空 ArrayList 实例", passedLists[0], passedLists[1])
            assertSame("clear 也应复用同一空 ArrayList 实例", passedLists[0], passedLists[2])

            // 验证 StandbyBlurController 0.5px（原生）/ 1px（高级材质）量化与去重跳过。
            val nativeCalls = mutableListOf<Float?>()
            val controller = StandbyBlurController(
                backend = backend,
                nativeBlurObserver = { _, radius -> nativeCalls += radius },
            )
            val probeView = View(activity)
            controller.apply(probeView, AppleLyricsBlurPolicy.NATIVE, targetRadiusPx = 10, animate = false, isShown = true) {}
            controller.apply(probeView, AppleLyricsBlurPolicy.NATIVE, targetRadiusPx = 10, animate = false, isShown = true) {}
            assertEquals("相同量化半径应跳过重复 RenderEffect", 1, nativeCalls.size)

            applyCalls.clear()
            controller.apply(probeView, AppleLyricsBlurPolicy.ADVANCED_MATERIAL, targetRadiusPx = 15, animate = false, isShown = true) {}
            controller.apply(probeView, AppleLyricsBlurPolicy.ADVANCED_MATERIAL, targetRadiusPx = 15, animate = false, isShown = true) {}
            assertEquals("高级材质相同 1px 半径应跳过重复 backend.apply", 1, applyCalls.size)
        } finally {
            standby.release()
        }
    }

    private class FakeHolder(
        @JvmField val player: android.view.ViewGroup,
        @JvmField val mediaBg: View?,
        @JvmField val albumView: View?,
        @JvmField val albumImageView: ImageView?,
        @JvmField val titleText: TextView,
        @JvmField val artistText: TextView,
    )

    private class FakeMediaData(
        @JvmField val isPlaying: Boolean = true,
        @JvmField val packageName: String = "com.example.music",
    )

    private class FakeController(
        @JvmField val holder: FakeHolder,
        @JvmField val mediaData: FakeMediaData,
        @JvmField val mediaController: MediaController? = null,
    )

    @Test
    @Config(qualifiers = "w400dp-h890dp-xxhdpi")
    fun `captureStandbyTransitionAnchor handles flipped scaleX -1 rotationY 180 and 90 and albumImageView fallback`() {
        layoutRoot1200()
        val cardView = FrameLayout(activity)
        val albumContainer = FrameLayout(activity)
        val albumImage = ImageView(activity)
        albumContainer.addView(albumImage, FrameLayout.LayoutParams(163, 163))
        cardView.addView(albumContainer, FrameLayout.LayoutParams(163, 163).apply {
            leftMargin = 50
            topMargin = 427
        })
        player.addView(cardView, FrameLayout.LayoutParams(1108, 582))
        player.layoutParams = FrameLayout.LayoutParams(1108, 582).apply {
            leftMargin = 46
            topMargin = 920
        }
        layoutRoot1200()

        // 模拟 HyperOS FlipAnimation 结束后残留的 rotationY=180f, scaleX=-1f，且叠加卡片 translationY
        cardView.translationY = 12f
        albumContainer.rotationY = 180f
        albumContainer.scaleX = -1f
        albumImage.rotationY = 180f
        albumImage.scaleX = -1f

        val api = NativeApi.createForTest(
            holderClass = FakeHolder::class.java,
            controllerClass = FakeController::class.java,
            mediaDataClass = FakeMediaData::class.java,
        )
        val holder = FakeHolder(
            player = player,
            mediaBg = cardView,
            albumView = albumContainer,
            albumImageView = albumImage,
            titleText = TextView(activity),
            artistText = TextView(activity),
        )

        val anchor180 = captureStandbyTransitionAnchor(
            rootContainer = rootContainer,
            api = api,
            holder = holder,
            player = player,
            fromDesktop = false,
        )
        assertNotNull(anchor180)
        requireNotNull(anchor180)
        val rect180 = requireNotNull(anchor180.albumRect) { "scaleX=-1f & rotationY=180f 不得掉进 syntheticAlbum 兜底" }
        assertEquals(96f, rect180.left, 1.5f)
        assertEquals(1359f, rect180.top, 1.5f)
        assertEquals(163f, rect180.width, 1.5f)
        assertEquals(163f, rect180.height, 1.5f)
        assertFalse(formatStandbyAnchorDebug(anchor180).contains("syntheticAlbum=true"))

        // 模拟切歌翻转 90° 侧立瞬间：3D 投影宽度归零时仍能兜底拿到完整外包矩形
        albumContainer.rotationY = 90f
        albumImage.rotationY = 90f
        val anchor90 = captureStandbyTransitionAnchor(
            rootContainer = rootContainer,
            api = api,
            holder = holder,
            player = player,
            fromDesktop = false,
        )
        val rect90 = requireNotNull(anchor90?.albumRect)
        assertEquals(163f, rect90.width, 1.5f)
        assertEquals(163f, rect90.height, 1.5f)

        // albumImageView 不可用（GONE）时必须自动回落到有效的 albumView
        albumContainer.rotationY = 180f
        albumImage.visibility = View.GONE
        val anchorFallback = captureStandbyTransitionAnchor(
            rootContainer = rootContainer,
            api = api,
            holder = holder,
            player = player,
            fromDesktop = false,
        )
        val rectFallback = requireNotNull(anchorFallback?.albumRect)
        assertEquals(96f, rectFallback.left, 1.5f)
        assertEquals(163f, rectFallback.width, 1.5f)
    }

    @Test
    @Config(qualifiers = "w400dp-h890dp-xxhdpi")
    fun `coverCard corner radius interpolates and nativeAlbumView hides during flight then restores on all paths`() {
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        standby.root.updateOrientationMode(RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE)
        val state = ControllerState(fullAod = true, aodActive = true, playing = true, standbyOverlay = standby)
        val nativeAlbum = ImageView(activity).apply { alpha = 0.85f }
        try {
            layoutRoot1200()
            val lockAnchor = StandbyTransitionAnchor(
                cardRect = StandbyRect(46f, 920f, 1154f, 1502f),
                albumRect = StandbyRect(96f, 1347f, 259f, 1510f),
                cardCornerRadiusPx = 84f,
                albumCornerRadiusPx = 30f,
            )
            val bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.CYAN) }
            standby.commitArtworkForTest(bitmap, MediaFlowArtwork.prepare(bitmap, blur = false))

            standby.animateEnter(anchor = lockAnchor, nativeAlbumView = nativeAlbum)
            // p=0 帧 coverCard 圆角必须匹配缩略图圆角 / startScale，且此时 nativeAlbum 尚未隐身
            val outline0 = android.graphics.Outline()
            standby.coverCard.outlineProvider.getOutline(standby.coverCard, outline0)
            val expectedStartRadius = 30f / (163f / standby.coverCard.width.toFloat())
            assertEquals(expectedStartRadius, outline0.radius, 1.0f)
            assertEquals(0.85f, nativeAlbum.alpha, 0.001f)

            // 入场飞行段（p > 0.005f）：nativeAlbum 必须临时隐藏防止双封面，且圆角向 COVER_CORNER_FRACTION 收敛
            idle(200)
            assertEquals(0f, nativeAlbum.alpha, 0.001f)
            val outlineMid = android.graphics.Outline()
            standby.coverCard.outlineProvider.getOutline(standby.coverCard, outlineMid)
            val targetSteadyRadius = standby.coverCard.width * StandbyAodPolicy.COVER_CORNER_FRACTION
            assertTrue(
                "飞行中圆角应介于起点与终点之间: mid=${outlineMid.radius} start=$expectedStartRadius end=$targetSteadyRadius",
                outlineMid.radius < expectedStartRadius && outlineMid.radius > targetSteadyRadius,
            )

            idle(StandbyAodPolicy.ENTER_TOTAL_DURATION_MS + 200L)
            val outlineSteady = android.graphics.Outline()
            standby.coverCard.outlineProvider.getOutline(standby.coverCard, outlineSteady)
            assertEquals(targetSteadyRadius, outlineSteady.radius, 0.5f)
            assertEquals(0f, nativeAlbum.alpha, 0.001f)

            // 退场飞行段（p > 0.12f）仍隐藏，退场完成后立刻恢复原 alpha=0.85f
            NotificationMediaAodLyricHooker.dismissStandbyOverlay(
                state = state,
                animate = true,
                anchor = lockAnchor,
                nativeAlbumView = nativeAlbum,
            )
            idle(120)
            assertEquals(0f, nativeAlbum.alpha, 0.001f)
            idle(StandbyAodPolicy.EXIT_DURATION_MS + 200L)
            assertEquals("退场完成后必须恢复原生 albumView alpha", 0.85f, nativeAlbum.alpha, 0.001f)
            assertNull(state.standbyOverlay)

            // 验证退场中途 p > 0.02f 时原生封面仍隐藏、p <= 0.52 时歌词先淡出，且流光背景从卡片缩放铺满/缩回
            val standbyExitProbe = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
            val stateExitProbe = ControllerState(fullAod = true, aodActive = true, playing = true, standbyOverlay = standbyExitProbe)
            standbyExitProbe.bind(
                title = "Exit Probe",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = testCoverDrawable(Color.BLUE),
                timeline = LyriconDataBridge.LyricTimelineSnapshot(emptyList(), -1, false, 7),
                preparedLines = listOf(preparedLine("Exit Probe Line")),
                activeIndex = 0,
                style = standbyStyle(),
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            standbyExitProbe.animateEnter(anchor = lockAnchor, nativeAlbumView = nativeAlbum)
            assertEquals(
                "p=0 时 flowBackground 必须等比缩放（scaleX == scaleY），严禁压扁竖屏流光",
                standbyExitProbe.flowBackground.scaleX,
                standbyExitProbe.flowBackground.scaleY,
                0.001f,
            )
            val bgGeometry = standbyExitProbe.root.resolveBackgroundCanvasGeometryForContainer(
                rootContainer.width,
                rootContainer.height,
            )
            val expectedMorphScale = maxOf(
                lockAnchor.cardRect.width / bgGeometry.canvasWidth.toFloat(),
                lockAnchor.cardRect.height / bgGeometry.canvasHeight.toFloat(),
            )
            assertEquals(expectedMorphScale, standbyExitProbe.flowBackground.scaleX, 0.001f)
            idle(StandbyAodPolicy.ENTER_TOTAL_DURATION_MS + 200L)
            assertEquals(1f, standbyExitProbe.flowBackground.scaleX, 0.001f)
            assertEquals(1f, standbyExitProbe.flowBackground.scaleY, 0.001f)
            assertEquals(0f, standbyExitProbe.flowBackground.translationX, 0.1f)
            assertEquals(0f, standbyExitProbe.flowBackground.translationY, 0.1f)

            NotificationMediaAodLyricHooker.dismissStandbyOverlay(
                state = stateExitProbe,
                animate = true,
                anchor = lockAnchor,
                nativeAlbumView = nativeAlbum,
            )
            // 推进至退场后半段（0.02 < p < 0.52）：歌词已提前淡出，但 nativeAlbum 仍保持隐藏防双影
            var exitSteps = 0
            while (standbyExitProbe.morphProgressForTest > 0.45f && exitSteps++ < 25) {
                idle(32)
            }
            assertTrue(
                "退场 p=${standbyExitProbe.morphProgressForTest} 应在 (0.02, 0.48]",
                standbyExitProbe.morphProgressForTest in 0.021f..0.48f,
            )
            assertEquals("退场前半段结束后歌词必须已先行淡出", 0f, standbyExitProbe.rightPanel.alpha, 0.01f)
            assertEquals("退场落位前原生封面仍须保持隐藏", 0f, nativeAlbum.alpha, 0.001f)
            assertEquals("退场缩回过程中封面仍须保持实心 1.0f", 1f, standbyExitProbe.coverCard.alpha, 0.001f)
            idle(StandbyAodPolicy.EXIT_DURATION_MS + 200L)
            assertEquals(0.85f, nativeAlbum.alpha, 0.001f)

            // 验证 removeStandbyOverlay / releaseAll 路径同样幂等恢复
            val standby2 = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
            val state2 = ControllerState(fullAod = true, aodActive = true, playing = true, standbyOverlay = standby2)
            registerControllerState(state2)
            val bmp2 = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
            standby2.commitArtworkForTest(bmp2, MediaFlowArtwork.prepare(bmp2, blur = false))
            standby2.animateEnter(anchor = lockAnchor, nativeAlbumView = nativeAlbum)
            idle(150)
            assertEquals(0f, nativeAlbum.alpha, 0.001f)
            NotificationMediaAodLyricHooker.removeStandbyOverlay(state2)
            assertEquals("removeStandbyOverlay 必须恢复原生 alpha", 0.85f, nativeAlbum.alpha, 0.001f)

            val standby3 = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
            val state3 = ControllerState(fullAod = true, aodActive = true, playing = true, standbyOverlay = standby3)
            registerControllerState(state3)
            val bmp3 = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GREEN) }
            standby3.commitArtworkForTest(bmp3, MediaFlowArtwork.prepare(bmp3, blur = false))
            standby3.animateEnter(anchor = lockAnchor, nativeAlbumView = nativeAlbum)
            idle(150)
            assertEquals(0f, nativeAlbum.alpha, 0.001f)
            NotificationMediaAodLyricHooker.releaseAll()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("releaseAll 必须恢复原生 alpha", 0.85f, nativeAlbum.alpha, 0.001f)
        } finally {
            standby.release()
        }
    }

    @Test
    @Config(qualifiers = "w400dp-h890dp-xxhdpi")
    fun `standby artwork selects highest resolution up to 1024 prevents cross-track mismatch and upgrades cache`() {
        assertEquals(1024, MAX_COVER_BITMAP_SIDE)

        // 1. selectStandbyCoverBitmap 优先选高分图并安全回收未选中的自有副本，不回收 mediaArt
        val mediaArt = Bitmap.createBitmap(1024, 1024, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        val iconBmp = Bitmap.createBitmap(156, 156, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val fallbackBmp = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.YELLOW) }
        val chosenHigh = selectStandbyCoverBitmap(mediaArt, iconBmp, fallbackBmp)
        assertNotNull(chosenHigh)
        assertEquals("mediaMetadata", chosenHigh!!.source)
        assertEquals(1024, chosenHigh.bitmap.width)
        assertFalse(mediaArt.isRecycled)
        assertTrue(iconBmp.isRecycled)
        assertTrue(fallbackBmp.isRecycled)
        chosenHigh.bitmap.recycle()

        // 同分辨率优先级 mediaMetadata > artworkIcon > fallbackSnapshot
        val equalMedia = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val equalIcon = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val chosenTie = selectStandbyCoverBitmap(equalMedia, equalIcon, null)
        assertEquals("mediaMetadata", chosenTie!!.source)
        assertTrue(equalIcon.isRecycled)
        chosenTie.bitmap.recycle()
        equalMedia.recycle()

        // scaleBitmapCopy 超过 1024 缩到 1024，低分图绝不放大
        val huge = Bitmap.createBitmap(1500, 1500, Bitmap.Config.ARGB_8888)
        val scaledHuge = scaleBitmapCopy(huge)!!
        assertEquals(1024, scaledHuge.width)
        assertEquals(1024, scaledHuge.height)
        huge.recycle()
        scaledHuge.recycle()
        val tiny = Bitmap.createBitmap(156, 156, Bitmap.Config.ARGB_8888)
        val keptTiny = scaleBitmapCopy(tiny)!!
        assertEquals(156, keptTiny.width)
        tiny.recycle()
        keptTiny.recycle()

        // 2. StandbyArtworkCache 只允许升分辨率，禁止低分图覆盖已有高分缓存
        StandbyArtworkCache.clear()
        val flow = MediaFlowArtwork.prepare(mediaArt, blur = false)!!
        val lowCache = Bitmap.createBitmap(156, 156, Bitmap.Config.ARGB_8888)
        val highCache = Bitmap.createBitmap(1024, 1024, Bitmap.Config.ARGB_8888)
        val lowAgain = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        assertTrue(StandbyArtworkCache.put("track-1", lowCache, flow))
        assertTrue("高分图必须升级覆盖低分缓存", StandbyArtworkCache.put("track-1", highCache, flow))
        assertFalse("低分图不得覆盖高分缓存", StandbyArtworkCache.put("track-1", lowAgain, flow))
        val cacheHit = StandbyArtworkCache.obtain("track-1")!!
        assertEquals(1024, cacheHit.cover.width)
        cacheHit.cover.recycle()
        StandbyArtworkCache.clear()
        mediaArt.recycle()

        // 3. 端到端低分→高分热升级与防跨曲错图
        MediaMetadataHelper.clearArtworkResolution()
        val pkg = "com.example.music"
        val session = MediaSession(activity, "StandbyArtworkUpgradeTest").apply { isActive = true }
        shadowOf(session.controller).setPackageName(pkg)
        val sessionManager = activity.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        shadowOf(sessionManager).addController(session.controller)
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            // 3a. 跨曲错图保护：MediaSession 标题与当前绑定歌曲不同，跳过 MediaMetadata 1024 图而采用 156 Icon
            val wrongTrackArt = Bitmap.createBitmap(1024, 1024, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GREEN) }
            val wrongMeta = MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, "wrong-id")
                .putString(MediaMetadata.METADATA_KEY_TITLE, "Other Song")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "Artist")
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, wrongTrackArt)
                .build()
            session.setMetadata(wrongMeta)
            shadowOf(session.controller).setMetadata(wrongMeta)

            val smallIconBmp = Bitmap.createBitmap(156, 156, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.MAGENTA) }
            val smallIcon = Icon.createWithBitmap(smallIconBmp)
            val timeline = LyriconDataBridge.LyricTimelineSnapshot(
                lines = listOf(RichLyricLine(begin = 0L, end = 5_000L, text = "Line 1")),
                currentIndex = 0,
                isTextMode = false,
                version = 99,
            )
            val (prepared, idx) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
                timeline = timeline,
                style = standbyStyle(),
                playerPackageName = pkg,
                context = activity,
                prefsOverride = prefs,
            )
            standby.bind(
                title = "Target Song",
                artist = "Artist",
                packageName = pkg,
                artworkIcon = smallIcon,
                fallbackAlbumDrawable = null,
                timeline = timeline,
                preparedLines = prepared,
                activeIndex = idx,
                style = standbyStyle(),
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            val deadline1 = System.currentTimeMillis() + 3_000L
            while (standby.currentCoverBitmapForTest == null && System.currentTimeMillis() < deadline1) {
                idle(20)
                if (standby.currentCoverBitmapForTest == null) Thread.sleep(10)
            }
            assertEquals(156, standby.currentCoverBitmapForTest?.width)

            // 3b. 同曲高清封面到达：MediaSession 更新为同歌名 + 1024x1024 位图，即使 token 不变也能热升级
            val hdArt = Bitmap.createBitmap(1024, 1024, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.CYAN) }
            val rightMeta = MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, "target-id")
                .putString(MediaMetadata.METADATA_KEY_TITLE, "Target Song")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "Artist")
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, hdArt)
                .build()
            session.setMetadata(rightMeta)
            shadowOf(session.controller).setMetadata(rightMeta)
            MediaMetadataHelper.clearMediaInfoCache()

            standby.bind(
                title = "Target Song",
                artist = "Artist",
                packageName = pkg,
                artworkIcon = smallIcon,
                fallbackAlbumDrawable = null,
                timeline = timeline,
                preparedLines = prepared,
                activeIndex = idx,
                style = standbyStyle(),
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            val deadline2 = System.currentTimeMillis() + 3_000L
            while ((standby.currentCoverBitmapForTest?.width ?: 0) < 1024 && System.currentTimeMillis() < deadline2) {
                idle(20)
                if ((standby.currentCoverBitmapForTest?.width ?: 0) < 1024) Thread.sleep(10)
            }
            assertEquals("相同 token 必须热升级至 1024x1024", 1024, standby.currentCoverBitmapForTest?.width)
            wrongTrackArt.recycle()
            smallIconBmp.recycle()
            hdArt.recycle()
        } finally {
            standby.release()
            session.release()
            MediaMetadataHelper.clearArtworkResolution()
        }
    }

    @Test
    @Config(qualifiers = "w400dp-h890dp-xxhdpi")
    fun `flow timeline freezes cleanly and 60fps vsync flow view skips redundant old-frame invalidates`() {
        val timeline = MediaFlowTimeline()
        timeline.setPlaying(true)
        ShadowSystemClock.advanceBy(Duration.ofMillis(30))
        val beforeFreeze = timeline.currentTimeSeconds()
        assertTrue(beforeFreeze > 0f)

        timeline.setFrozen(true)
        val frozenT1 = timeline.currentTimeSeconds()
        ShadowSystemClock.advanceBy(Duration.ofMillis(40))
        val frozenT2 = timeline.currentTimeSeconds()
        assertEquals("冻结期间时间轴不得推进", frozenT1, frozenT2, 0.0001f)

        timeline.setFrozen(false)
        val resumed = timeline.currentTimeSeconds()
        assertTrue("解冻后不得把冻结期间时间计入造成跳帧: delta=${resumed - frozenT1}", resumed - frozenT1 < 0.02f)

        val flowView = MediaFlowBackgroundView(activity, timeline = timeline, appleMusicStyle = true, targetFps = 60)
        val target = Bitmap.createBitmap(1200, 2670, Bitmap.Config.ARGB_8888)
        try {
            rootContainer.addView(flowView, FrameLayout.LayoutParams(1200, 2670))
            layoutRoot1200()
            flowView.update(tone = MediaFlowTone.DARK, playing = true)

            // 冷首帧：在 doFrame + draw 后生成 frontBuffer
            flowView.doFrame(1_000_000_000L)
            val invalidatesAfterCold = flowView.doFrameInvalidatesForTest
            assertEquals(1, invalidatesAfterCold)
            flowView.draw(Canvas(target))
            assertTrue(requireNotNull(flowView.appleRendererForTest).hasReadyFrontFrame(1200, 2670))

            // 10ms 后（< 15ms 门限）VSync 跳过，不调度后台也不画旧帧
            flowView.doFrame(1_010_000_000L)
            assertEquals(1, flowView.doFrameInvalidatesForTest)
            assertFalse(requireNotNull(flowView.appleRendererForTest).isWorkerActiveForTest)

            // 16ms 后（>= 15ms 门限）直接触发 requestAsyncFrame，不在 doFrame 中重复 invalidate 旧帧
            ShadowSystemClock.advanceBy(Duration.ofMillis(25))
            flowView.doFrame(1_016_000_000L)
            assertEquals("稳态帧不得在 doFrame 先画一次旧帧", 1, flowView.doFrameInvalidatesForTest)
            val deadline = System.currentTimeMillis() + 3_000L
            while (flowView.onFrameReadyInvalidatesForTest == 0 && System.currentTimeMillis() < deadline) {
                idle(16)
                if (flowView.onFrameReadyInvalidatesForTest == 0) Thread.sleep(10)
            }
            assertTrue("后台计算完应通过 onFrameReady 触发单次 invalidate", flowView.onFrameReadyInvalidatesForTest >= 1)
        } finally {
            flowView.release()
            rootContainer.removeView(flowView)
            target.recycle()
        }
    }

    @Test
    @Config(qualifiers = "w400dp-h890dp-xxhdpi")
    fun `backing and backing translation render with reduced size and softer colors in StandbyLyricItemView`() {
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            val line = StandbyPreparedLine(
                sourceLine = null,
                content = AodLyricContent(
                    main = "Tell a lie, you're uptight",
                    translation = "说个谎，你很紧张",
                    backing = "What did I do?",
                    backingTranslation = "我做了什么？",
                    overlappingMain = "",
                    overlappingTranslation = "",
                    overlappingBacking = "",
                    overlappingBackingTranslation = "",
                    next = "",
                    mainAlignment = AodLyricAlignment.LEFT,
                    backingAlignment = AodLyricAlignment.LEFT,
                    overlappingAlignment = AodLyricAlignment.LEFT,
                    overlappingBackingAlignment = AodLyricAlignment.LEFT,
                    nextAlignment = AodLyricAlignment.LEFT,
                ),
                isInterlude = false,
                isNextSongPreview = false,
            )
            val style = standbyStyle().copy(mainTextSize = 18, backingTextSize = 17, translationTextSize = 15)
            bindManual(standby, listOf(line), activeIndex = 0, style = style)
            val itemView = standby.lyricsColumn.getChildAt(0) as LinearLayout
            val mainView = itemView.getChildAt(0) as TextView
            val translationView = itemView.getChildAt(1) as TextView
            val backingView = itemView.getChildAt(2) as TextView
            val backingTranslationView = itemView.getChildAt(3) as TextView

            assertTrue("伴唱字号必须明显小于主句", backingView.textSize < mainView.textSize * 0.75f)
            assertTrue("伴唱翻译字号必须小于伴唱原文", backingTranslationView.textSize < backingView.textSize)
            assertTrue("伴唱翻译字号必须小于主句翻译", backingTranslationView.textSize < translationView.textSize)
            assertEquals(StandbyAodPolicy.BACKING_TEXT_COLOR_ARGB, backingView.currentTextColor)
            assertEquals(StandbyAodPolicy.BACKING_TEXT_COLOR_ARGB, backingTranslationView.currentTextColor)
            assertEquals(AodWordSyncTextView.DIM_ALPHA_FACTOR, translationView.alpha, 0.001f)
            assertEquals(AodWordSyncTextView.DIM_ALPHA_FACTOR, backingTranslationView.alpha, 0.001f)
            val effectiveTranslationAlpha =
                (Color.alpha(translationView.currentTextColor) / 255f) * translationView.alpha * itemView.alpha
            val effectiveBackingTransAlpha =
                (Color.alpha(backingTranslationView.currentTextColor) / 255f) * backingTranslationView.alpha * itemView.alpha
            assertEquals(
                Color.alpha(StandbyAodPolicy.TRANSLATION_TEXT_COLOR_ARGB) / 255f,
                effectiveTranslationAlpha,
                0.01f,
            )
            assertEquals(
                Color.alpha(StandbyAodPolicy.BACKING_TRANSLATION_COLOR_ARGB) / 255f,
                effectiveBackingTransAlpha,
                0.01f,
            )
        } finally {
            standby.release()
        }
    }

    @Test
    @Config(qualifiers = "w400dp-h890dp-xxhdpi")
    fun `exit live anchor tracking ignores squished full aod follows +120px shift lands cleanly and keeps reversal safe`() {
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        standby.root.updateOrientationMode(RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE)
        val state = ControllerState(fullAod = true, aodActive = true, playing = true, standbyOverlay = standby)
        val nativeAlbum = ImageView(activity).apply { alpha = 1f }
        try {
            layoutRoot1200()
            val enterAnchor = StandbyTransitionAnchor(
                cardRect = StandbyRect(46f, 920f, 1154f, 1502f), // 1108x582
                albumRect = StandbyRect(96f, 968f, 259f, 1131f),
                cardCornerRadiusPx = 84f,
                albumCornerRadiusPx = 30f,
            )
            var currentLiveAnchor = StandbyTransitionAnchor(
                cardRect = StandbyRect(46f, 1000f, 1154f, 1429f), // Full AOD 压缩态 429px
                albumRect = StandbyRect(96f, 1020f, 259f, 1183f),
                cardCornerRadiusPx = 84f,
                albumCornerRadiusPx = 30f,
            )
            val finalLiveAnchor = StandbyTransitionAnchor(
                cardRect = StandbyRect(46f, 1040f, 1154f, 1622f), // +120px 展开稳态 582px
                albumRect = StandbyRect(96f, 1088f, 259f, 1251f), // +120px
                cardCornerRadiusPx = 84f,
                albumCornerRadiusPx = 36f,
            )
            val provider: () -> StandbyTransitionAnchor? = { currentLiveAnchor }

            standby.bind(
                title = "Live Exit",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = testCoverDrawable(Color.CYAN),
                timeline = LyriconDataBridge.LyricTimelineSnapshot(emptyList(), -1, false, 11),
                preparedLines = listOf(preparedLine("Live Exit Line")),
                activeIndex = 0,
                style = standbyStyle(),
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            standby.animateEnter(
                anchor = enterAnchor,
                nativeAlbumView = nativeAlbum,
                liveAnchorProvider = provider,
                fromDesktop = false,
            )
            assertEquals(0f, standby.coverCard.elevation, 0.01f)
            idle(StandbyAodPolicy.ENTER_TOTAL_DURATION_MS + 200L)
            assertTrue(standby.coverCard.elevation > 10f)
            assertEquals(0f, nativeAlbum.alpha, 0.001f)

            // 1. 开始退场：前 2 帧处于 Full AOD 429px 压缩态，必须被忽略（锚点停留在 enterAnchor）
            NotificationMediaAodLyricHooker.dismissStandbyOverlay(
                state = state,
                animate = true,
                anchor = currentLiveAnchor,
                nativeAlbumView = nativeAlbum,
                liveAnchorProvider = provider,
            )
            idle(32)
            assertEquals(968f, requireNotNull(standby.transitionAnchorSnapshot?.albumRect).top, 0.5f)
            assertEquals(0f, nativeAlbum.alpha, 0.001f)
            assertEquals(1f, standby.coverCard.alpha, 0.001f)

            // 2. 卡片展开并下移 +120px：飞行中平滑追随，始终不提前露底
            currentLiveAnchor = finalLiveAnchor
            var steps = 0
            while (standby.morphProgressForTest > 0.25f && steps++ < 20) {
                idle(32)
            }
            val midAlbumTop = requireNotNull(standby.transitionAnchorSnapshot?.albumRect).top
            assertTrue(
                "退场飞行段应实时追随 +120px 偏移: midAlbumTop=$midAlbumTop",
                midAlbumTop > 968f && midAlbumTop <= 1088f,
            )
            assertEquals(0f, nativeAlbum.alpha, 0.001f)
            assertEquals(1f, standby.coverCard.alpha, 0.001f)

            // 3. 验证退场中途反向接续入场不崩溃且位置连续
            standby.cancelExitAndAnimateEnter(
                anchor = finalLiveAnchor,
                nativeAlbumView = nativeAlbum,
                liveAnchorProvider = provider,
                fromDesktop = false,
            )
            assertEquals(midAlbumTop, requireNotNull(standby.transitionAnchorSnapshot?.albumRect).top, 1f)
            idle(StandbyAodPolicy.ENTER_TOTAL_DURATION_MS + 200L)

            // 4. 完整退场至终点：最终落位 0px 误差匹配 finalLiveAnchor，恢复原生封面且阴影归零
            NotificationMediaAodLyricHooker.dismissStandbyOverlay(
                state = state,
                animate = true,
                anchor = finalLiveAnchor,
                nativeAlbumView = nativeAlbum,
                liveAnchorProvider = provider,
            )
            idle(StandbyAodPolicy.EXIT_DURATION_MS + 200L)
            assertEquals(1088f, requireNotNull(standby.transitionAnchorSnapshot?.albumRect).top, 0.01f)
            assertEquals(1f, nativeAlbum.alpha, 0.001f)
            assertEquals(0f, standby.coverCard.elevation, 0.01f)
            assertNull(state.standbyOverlay)

            // 5. fromDesktop=true 无锚点入场：退场时即使外部传入兜底 anchor 也保持无锚点全屏淡出，不突变卡片缩回
            val desktopStandby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
            val desktopState = ControllerState(fullAod = true, aodActive = true, playing = true, standbyOverlay = desktopStandby)
            try {
                desktopStandby.animateEnter(
                    anchor = null,
                    nativeAlbumView = nativeAlbum,
                    liveAnchorProvider = provider,
                    fromDesktop = true,
                )
                idle(StandbyAodPolicy.ENTER_TOTAL_DURATION_MS + 200L)
                NotificationMediaAodLyricHooker.dismissStandbyOverlay(
                    state = desktopState,
                    animate = true,
                    anchor = finalLiveAnchor,
                    nativeAlbumView = nativeAlbum,
                    liveAnchorProvider = provider,
                )
                idle(100)
                assertNull("桌面无锚点入场退场不得突变成卡片缩回", desktopStandby.transitionAnchorSnapshot)
                idle(StandbyAodPolicy.EXIT_DURATION_MS + 200L)
                assertNull(desktopState.standbyOverlay)
                assertEquals(1f, nativeAlbum.alpha, 0.001f)
            } finally {
                desktopStandby.release()
            }
        } finally {
            standby.release()
        }
    }

    @Test
    @Config(qualifiers = "w400dp-h890dp-xxhdpi")
    fun `onFullAodTransitionStarted multi-stage retry mounts standby when isInteractive flips at 70ms`() {
        val powerManager = activity.getSystemService(PowerManager::class.java)
        shadowOf(powerManager).setIsInteractive(true)
        prefs.edit()
            .putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STYLE, RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY)
            .commit()
        val controller = Any()
        val state = ControllerState(fullAod = false, aodActive = false, playing = true)
        registerControllerState(state, controller)
        NotificationMediaAodLyricHooker.prefsOverrideForTest = prefs
        val attempts = mutableListOf<Boolean>()
        NotificationMediaAodLyricHooker.safeApplyForTest = { _, st ->
            val interactive = powerManager.isInteractive
            attempts += interactive
            if (!interactive && st.fullAod && st.standbyOverlay == null) {
                st.aodActive = true
                st.standbyOverlay = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
            }
            true
        }

        try {
            NotificationMediaAodLyricHooker.onFullAodTransitionStarted(entering = true, fromDesktop = false)
            assertNull("首帧仍亮屏时不得挂载", state.standbyOverlay)
            assertEquals(1, attempts.size)

            idle(32)
            assertNull("32ms 仍亮屏时不挂载", state.standbyOverlay)
            assertEquals(2, attempts.size)

            // 模拟 HyperOS PowerManager.isInteractive 延迟 ~70ms 才翻转 false
            idle(38)
            shadowOf(powerManager).setIsInteractive(false)

            // 80ms 重检应立刻命中并挂载 Standby，不必等到 800ms 后 onFullAodStateChanged(true)
            idle(12)
            assertNotNull("80ms 重检应在 isInteractive=false 后立刻挂载 Standby", state.standbyOverlay)
            assertEquals(3, attempts.size)
            assertEquals(listOf(true, true, false), attempts)
        } finally {
            NotificationMediaAodLyricHooker.safeApplyForTest = null
            NotificationMediaAodLyricHooker.prefsOverrideForTest = null
            state.standbyOverlay?.release()
            state.standbyOverlay = null
        }
    }

    @Test
    @Config(qualifiers = "w400dp-h890dp-xxhdpi")
    fun `exit tracks cardRect from shrunk full aod to expanded lock card within 1px and sets unlaid flowBackground pivot fallback`() {
        val unlaidStandby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        unlaidStandby.root.updateOrientationMode(RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE)
        try {
            // 验证首帧布局完成前（flowBackground.width == 0）pivot 兜底对齐画布中心，不偏向 (0,0)
            assertEquals(0, unlaidStandby.flowBackground.width)
            val bgGeometry = unlaidStandby.root.resolveBackgroundCanvasGeometryForContainer(
                rootContainer.width,
                rootContainer.height,
            )
            val enterAnchor = StandbyTransitionAnchor(
                cardRect = StandbyRect(74f, 1188f, 1126f, 1734f), // 1053x546 (0.95x Full AOD)
                albumRect = StandbyRect(121f, 1231f, 276f, 1386f), // 155x155
                cardCornerRadiusPx = 78f,
                albumCornerRadiusPx = 28f,
            )
            unlaidStandby.animateEnter(anchor = enterAnchor, fromDesktop = false)
            assertEquals(bgGeometry.canvasWidth / 2f, unlaidStandby.flowBackground.pivotX, 0.5f)
            assertEquals(bgGeometry.canvasHeight / 2f, unlaidStandby.flowBackground.pivotY, 0.5f)
        } finally {
            unlaidStandby.release()
        }

        // 校验 resolveStandbyExpandedCardHeightPx 在无 SystemUI 资源环境安全返回 0f
        assertEquals(0f, resolveStandbyExpandedCardHeightPx(activity), 0.01f)

        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        standby.root.updateOrientationMode(RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE)
        val state = ControllerState(fullAod = true, aodActive = true, playing = true, standbyOverlay = standby)
        val nativeAlbum = ImageView(activity).apply { alpha = 1f }
        try {
            layoutRoot1200()
            val enterAnchor = StandbyTransitionAnchor(
                cardRect = StandbyRect(74f, 1188f, 1126f, 1734f), // 1052x546
                albumRect = StandbyRect(121f, 1231f, 276f, 1386f), // 155x155
                cardCornerRadiusPx = 78f,
                albumCornerRadiusPx = 28f,
            )
            val squishedAod = StandbyTransitionAnchor(
                cardRect = StandbyRect(46f, 1020f, 1154f, 1449f), // 429px
                albumRect = StandbyRect(96f, 1050f, 259f, 1213f),
                cardCornerRadiusPx = 84f,
                albumCornerRadiusPx = 30f,
            )
            val expandedLockCard = StandbyTransitionAnchor(
                cardRect = StandbyRect(46f, 897f, 1154f, 1472f), // 1108x575
                albumRect = StandbyRect(96f, 940f, 259f, 1103f), // 163x163
                cardCornerRadiusPx = 84f,
                albumCornerRadiusPx = 32f,
            )
            var currentLiveAnchor = squishedAod
            val provider: () -> StandbyTransitionAnchor? = { currentLiveAnchor }

            standby.bind(
                title = "Card Scale Sync",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = testCoverDrawable(Color.MAGENTA),
                timeline = LyriconDataBridge.LyricTimelineSnapshot(emptyList(), -1, false, 12),
                preparedLines = listOf(preparedLine("Card Scale Sync Line")),
                activeIndex = 0,
                style = standbyStyle(),
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            standby.animateEnter(
                anchor = enterAnchor,
                nativeAlbumView = nativeAlbum,
                liveAnchorProvider = provider,
                fromDesktop = false,
            )
            idle(StandbyAodPolicy.ENTER_TOTAL_DURATION_MS + 200L)

            NotificationMediaAodLyricHooker.dismissStandbyOverlay(
                state = state,
                animate = true,
                anchor = squishedAod,
                nativeAlbumView = nativeAlbum,
                liveAnchorProvider = provider,
            )
            // 先忽略 429px Full AOD 压缩态，再切到 1108x575 @ 897 展开态
            idle(32)
            currentLiveAnchor = expandedLockCard
            idle(StandbyAodPolicy.EXIT_DURATION_MS + 200L)

            val finalClip = requireNotNull(standby.root.morphFrame.currentClipRectForTest)
            assertEquals(expandedLockCard.cardRect.left, finalClip.left, 1f)
            assertEquals(expandedLockCard.cardRect.top, finalClip.top, 1f)
            assertEquals(expandedLockCard.cardRect.right, finalClip.right, 1f)
            assertEquals(expandedLockCard.cardRect.bottom, finalClip.bottom, 1f)

            val bgGeometry = StandbyAodPolicy.resolveCanvasGeometry(
                containerWidth = 1200,
                containerHeight = 2670,
                orientationMode = RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT,
            )
            val expectedLocalCenter = StandbyAodPolicy.mapContainerPointToCanvas(
                geometry = bgGeometry,
                containerX = expandedLockCard.cardRect.centerX,
                containerY = expandedLockCard.cardRect.centerY,
            )
            assertEquals(
                expectedLocalCenter.x - bgGeometry.canvasWidth / 2f,
                standby.flowBackground.translationX,
                1f,
            )
            assertEquals(
                expectedLocalCenter.y - bgGeometry.canvasHeight / 2f,
                standby.flowBackground.translationY,
                1f,
            )
            val expectedUniformScale = maxOf(
                expandedLockCard.cardRect.width / bgGeometry.canvasWidth.toFloat(),
                expandedLockCard.cardRect.height / bgGeometry.canvasHeight.toFloat(),
            )
            assertEquals(expectedUniformScale, standby.flowBackground.scaleX, 0.001f)
            assertEquals(expectedUniformScale, standby.flowBackground.scaleY, 0.001f)
            assertEquals(expandedLockCard.albumRect!!.top, requireNotNull(standby.transitionAnchorSnapshot?.albumRect).top, 0.5f)
            assertEquals(1f, nativeAlbum.alpha, 0.001f)
            assertNull(state.standbyOverlay)
        } finally {
            standby.release()
        }
    }

    @Test
    @Config(qualifiers = "w400dp-h890dp-xxhdpi")
    fun `direct biometric unlock removes standby synchronously and suppresses exit animation while screen off restores normal lockscreen exit`() {
        // 进场前确保测试封面可同步显示，避免虚拟时钟先于后台图标校验完成。
        StandbyPlaceholderFingerprintCache.prewarmForContext(activity, "com.example.music")
        val keyguardManager = activity.getSystemService(KeyguardManager::class.java)
        shadowOf(keyguardManager).setKeyguardLocked(true)
        prefs.edit()
            .putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STYLE, RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY)
            .commit()
        NotificationMediaAodLyricHooker.prefsOverrideForTest = prefs

        val lockAnchor = StandbyTransitionAnchor(
            cardRect = StandbyRect(46f, 897f, 1154f, 1472f),
            albumRect = StandbyRect(96f, 940f, 259f, 1103f),
            cardCornerRadiusPx = 84f,
            albumCornerRadiusPx = 32f,
        )
        val nativeAlbum = ImageView(activity).apply { alpha = 1f }
        val controller = Any()
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        val state = ControllerState(fullAod = true, aodActive = true, playing = true, standbyOverlay = standby)
        registerControllerState(state, controller)

        try {
            layoutRoot1200()
            standby.bind(
                title = "Biometric Direct",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = testCoverDrawable(Color.GREEN),
                timeline = LyriconDataBridge.LyricTimelineSnapshot(emptyList(), -1, false, 15),
                preparedLines = listOf(preparedLine("Direct Unlock Line")),
                activeIndex = 0,
                style = standbyStyle(),
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            standby.animateEnter(anchor = lockAnchor, nativeAlbumView = nativeAlbum, fromDesktop = false)
            idle(StandbyAodPolicy.ENTER_TOTAL_DURATION_MS + 200L)
            assertEquals(0f, nativeAlbum.alpha, 0.001f)
            assertNotNull(standby.root.parent)

            // 1. 活跃态收到指纹直进解锁信号：立即同步硬撤除并恢复原生封面，抑制后续亮屏退场信号
            NotificationMediaAodLyricHooker.onDirectUnlockDetected("biometric_mode_1")
            assertNull("直进解锁后必须同步置空 standbyOverlay", state.standbyOverlay)
            assertNull("直进解锁后必须立即从容器摘除 Standby 根视图", standby.root.parent)
            assertFalse(state.fullAod)
            assertEquals("直进解锁后必须立即恢复原生 albumView alpha", 1f, nativeAlbum.alpha, 0.001f)
            assertFalse("抑制窗口内应禁止播放退场动画", NotificationMediaAodLyricHooker.shouldAnimateStandbyExit(activity))

            // 紧接着到达的 ACTION_SCREEN_ON / FullAod 退出信号也不得重启退场
            NotificationMediaAodLyricHooker.hideLockScreenOverlays()
            NotificationMediaAodLyricHooker.onFullAodTransitionStarted(entering = false, fromDesktop = false)
            assertNull(state.standbyOverlay)

            // 2. 再次息屏清除抑制窗；普通亮屏播放退场动画途中若突然指纹解锁（notifyKeyguardGoingAway），立刻硬打断
            NotificationMediaAodLyricHooker.onScreenOffForStandby()
            assertTrue("息屏复位且 Keyguard 锁定时应恢复正常退场资格", NotificationMediaAodLyricHooker.shouldAnimateStandbyExit(activity))

            val standby2 = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
            state.fullAod = true
            state.aodActive = true
            state.standbyOverlay = standby2
            try {
                standby2.bind(
                    title = "Biometric Mid Exit",
                    artist = "Artist",
                    packageName = "com.example.music",
                    artworkIcon = null,
                    fallbackAlbumDrawable = testCoverDrawable(Color.BLUE),
                    timeline = LyriconDataBridge.LyricTimelineSnapshot(emptyList(), -1, false, 16),
                    preparedLines = listOf(preparedLine("Mid Exit Direct Unlock")),
                    activeIndex = 0,
                    style = standbyStyle(),
                    simplifyTraditional = false,
                    removeCjkSpaces = false,
                    playing = true,
                    aodActive = true,
                    mainTypeface = null,
                    secondaryTypeface = null,
                )
                standby2.animateEnter(anchor = lockAnchor, nativeAlbumView = nativeAlbum, fromDesktop = false)
                idle(StandbyAodPolicy.ENTER_TOTAL_DURATION_MS + 200L)

                NotificationMediaAodLyricHooker.hideLockScreenOverlays()
                idle(120)
                assertTrue("普通亮屏回锁屏必须正在播放退场动画", standby2.isExiting)
                assertEquals(0f, nativeAlbum.alpha, 0.001f)

                NotificationMediaAodLyricHooker.onDirectUnlockDetected("keyguard_going_away")
                assertNull("退场中途收到 keyguardGoingAway 必须立刻硬撤除", state.standbyOverlay)
                assertNull(standby2.root.parent)
                assertEquals(1f, nativeAlbum.alpha, 0.001f)
            } finally {
                standby2.release()
            }

            // 3. 即使经过息屏复位，若 Keyguard 仍处于非锁定态（isKeyguardLocked=false），也不得播放退场动画
            NotificationMediaAodLyricHooker.onScreenOffForStandby()
            shadowOf(keyguardManager).setKeyguardLocked(false)
            assertFalse(NotificationMediaAodLyricHooker.shouldAnimateStandbyExit(activity))
        } finally {
            NotificationMediaAodLyricHooker.prefsOverrideForTest = null
            standby.release()
        }
    }

    @Test
    @Config(qualifiers = "w400dp-h890dp-xxhdpi")
    fun `same song updates preserve translationY and ghosts cleanly across isomorphic and line-count rebuilds`() {
        val style = standbyStyle()
        val song = Song(
            id = "steady-same-song",
            name = "Steady",
            artist = "Artist",
            lyrics = listOf(
                RichLyricLine(begin = 10_000, end = 14_000, text = "Line one"),
                RichLyricLine(begin = 14_000, end = 18_000, text = "Line two"),
                RichLyricLine(begin = 18_000, end = 22_000, text = "Line three"),
                RichLyricLine(begin = 22_000, end = 26_000, text = "Line four"),
                RichLyricLine(begin = 26_000, end = 30_000, text = "Line five"),
            ),
        )
        LyriconDataBridge.updateSong(song)
        // 先亮出前奏三点
        LyriconDataBridge.updatePosition(7_000L)
        val tIntro = LyriconDataBridge.timelineSnapshot()
        val (pIntro, idxIntro) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
            timeline = tIntro,
            style = style,
            playerPackageName = "com.example.music",
            context = activity,
            prefsOverride = prefs,
        )
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            standby.bind(
                title = "Steady",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = tIntro,
                preparedLines = pIntro,
                activeIndex = idxIntro,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            layoutRoot1200()

            // 推进到第 4 句建立非零滚动平移，然后移除前奏派生出活跃幽灵再紧接同构翻译更新。
            LyriconDataBridge.updatePosition(23_000L)
            val tFourth = LyriconDataBridge.timelineSnapshot()
            val (pFourth, idxFourth) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
                timeline = tFourth,
                style = style,
                playerPackageName = "com.example.music",
                context = activity,
                prefsOverride = prefs,
            )
            standby.bind(
                title = "Steady",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = tFourth,
                preparedLines = pFourth,
                activeIndex = idxFourth,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            layoutRoot1200()
            idle(StandbyAodPolicy.SCROLL_DURATION_MS + 100L)
            val steadyTranslationY = standby.lyricsColumn.translationY
            assertTrue("聚焦第 4 句后 lyricsColumn 应产生位移: $steadyTranslationY", kotlin.math.abs(steadyTranslationY) > 1f)

            // 同构原地快速路径：补齐翻译，songVersion 不变，version 递增。
            val firstRowBefore = standby.lyricsColumn.getChildAt(0)
            val translatedSong = song.copy(
                lyrics = song.lyrics!!.mapIndexed { idx, line ->
                    line.copy(translation = "翻译 $idx")
                },
            )
            assertTrue(LyriconDataBridge.replaceSameSongContent(translatedSong))
            assertTrue(LyriconDataBridge.updatePosition(23_000L))
            val tTranslated = LyriconDataBridge.timelineSnapshot()
            assertEquals(tFourth.songVersion, tTranslated.songVersion)
            assertTrue(tTranslated.version > tFourth.version)
            val (pTranslated, idxTranslated) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
                timeline = tTranslated,
                style = style,
                playerPackageName = "com.example.music",
                context = activity,
                prefsOverride = prefs,
            )
            standby.bind(
                title = "Steady",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = tTranslated,
                preparedLines = pTranslated,
                activeIndex = idxTranslated,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            assertSame("同构更新必须原地复用行视图不销毁重建", firstRowBefore, standby.lyricsColumn.getChildAt(0))
            assertEquals("同构同曲更新绝不能归零 lyricsColumn.translationY", steadyTranslationY, standby.lyricsColumn.translationY, 0.5f)
            layoutRoot1200()
            idle(StandbyAodPolicy.SCROLL_DURATION_MS + 100L)

            // 异构同曲平滑重建（模拟 Steady 5 行 -> 7 行 + 切句到第 5 句）：
            // 先让前奏退场幽灵活跃或切歌回到前奏再叠同曲移除，验证 ghosts 不被清空且平滑动画不硬切。
            val expandedSong = song.copy(
                lyrics = listOf(
                    RichLyricLine(begin = 10_000, end = 12_000, text = "Line one a"),
                    RichLyricLine(begin = 12_000, end = 14_000, text = "Line one b"),
                    RichLyricLine(begin = 14_000, end = 18_000, text = "Line two"),
                    RichLyricLine(begin = 18_000, end = 22_000, text = "Line three"),
                    RichLyricLine(begin = 22_000, end = 26_000, text = "Line four"),
                    RichLyricLine(begin = 26_000, end = 30_000, text = "Line five"),
                    RichLyricLine(begin = 30_000, end = 34_000, text = "Line six"),
                ),
            )
            assertTrue(LyriconDataBridge.replaceSameSongContent(expandedSong))
            assertTrue(LyriconDataBridge.updatePosition(27_000L))
            val tExpanded = LyriconDataBridge.timelineSnapshot()
            val (pExpanded, idxExpanded) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
                timeline = tExpanded,
                style = style,
                playerPackageName = "com.example.music",
                context = activity,
                prefsOverride = prefs,
            )
            val beforeRebuildY = standby.lyricsColumn.translationY
            standby.bind(
                title = "Steady",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = tExpanded,
                preparedLines = pExpanded,
                activeIndex = idxExpanded,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            assertEquals("异构同曲更新不能清零 translationY", beforeRebuildY, standby.lyricsColumn.translationY, 0.5f)
            layoutRoot1200()
            assertTrue("异构同曲切句应起播平滑波浪滚动动画", standby.isScrollAnimatorRunningForTest)
            idle(StandbyAodPolicy.SCROLL_DURATION_MS + 100L)
        } finally {
            standby.release()
        }
    }

    @Test
    @Config(qualifiers = "w400dp-h890dp-xxhdpi")
    fun `entry layout protections handle pendingScroll priority, zero-height retry, secondary bind protection, centered pivot, and live intro bloom during enter`() {
        val style = standbyStyle()
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            // 1. 先未布局状态下绑定到待滚动状态触发 pendingScrollIndex，随后同曲增量插入前奏写入 pendingInsertedSpecs
            val linesBase = listOf(
                preparedLine("Alpha"),
                preparedLine("Beta"),
            )
            bindManual(standby, linesBase, activeIndex = 1, version = 1)
            // 尚未布局时 bind 会写入 pendingScrollIndex = 1；接着插入前奏写入 pendingInsertedSpecs
            val linesWithIntro = listOf(
                preparedLine("•••", interlude = true, alignment = AodLyricAlignment.CENTER),
                preparedLine("Alpha"),
                preparedLine("Beta"),
            )
            bindManual(standby, linesWithIntro, activeIndex = 0, version = 1)
            assertTrue(standby.hasPendingStructuralForTest)

            // 模拟布局前第二次同 version bind()：新插入行仍维持 INSERT_START_ALPHA / INSERT_START_SCALE，不启动冲突视觉动画
            val startsBefore = standby.visualAnimatorStartsForTest
            bindManual(standby, linesWithIntro, activeIndex = 0, version = 1)
            val introItem = standby.lyricsColumn.getChildAt(0)
            assertEquals("第二次 bind 不得覆盖新插入行起始 alpha", StandbyAodPolicy.INSERT_START_ALPHA, introItem.alpha, 0.001f)
            assertEquals("第二次 bind 不得覆盖新插入行起始 scale", StandbyAodPolicy.INSERT_START_SCALE, introItem.scaleX, 0.001f)
            assertEquals("不得为未布局新插入行起冲突视觉动画", startsBefore, standby.visualAnimatorStartsForTest)

            // 模拟一次 height==0 时的 preDraw 分发（未就绪）：consumePendingStructural 返回 false 并保留挂起等待，绝不自删放弃
            standby.lyricsColumn.viewTreeObserver.dispatchOnPreDraw()
            assertTrue("未完成实际布局（height==0）时应保持 pending 等待消费", standby.hasPendingStructuralForTest)

            // 完成实际布局并分发 preDraw（viewport height > 0 且 item height > 0）：优先消费结构动画而非 pendingScrollIndex
            layoutRoot1200()
            standby.lyricsColumn.viewTreeObserver.dispatchOnPreDraw()
            assertFalse("布局就绪后结构动画必须被完整消费", standby.hasPendingStructuralForTest)

            // 校验居中对齐间奏行在 onLayout 后 pivotX 落在中心而非 width=0 时的 0f
            assertTrue("居中对齐间奏行 pivotX 必须接近水平中心: pivotX=${introItem.pivotX}, width=${introItem.width}", introItem.pivotX > introItem.width * 0.25f)

            // 完成插入绽放动画
            idle(StandbyAodPolicy.INSERT_TOTAL_DURATION_MS + StandbyAodPolicy.SCROLL_DURATION_MS + 100L)
            assertEquals(1f, introItem.alpha, 0.01f)

            // 2. enterAnimator 运行途中（息屏前 780ms 内）真换歌，新歌含前奏也必须触发 liveSongSwitchIntroBloom
            standby.animateEnter(fromDesktop = true)
            idle(100)
            assertTrue(standby.morphProgressForTest in 0.01f..0.99f)
            bindManual(
                standby,
                listOf(preparedLine("•••", interlude = true), preparedLine("New song line")),
                activeIndex = 0,
                version = 2,
            )
            val bloomIntro = standby.lyricsColumn.getChildAt(0)
            assertEquals("入场变形途中切歌，新歌前奏仍须从 INSERT_START_ALPHA 绽放", StandbyAodPolicy.INSERT_START_ALPHA, bloomIntro.alpha, 0.001f)
            assertEquals(StandbyAodPolicy.INSERT_START_SCALE, bloomIntro.scaleX, 0.001f)
        } finally {
            standby.release()
        }
    }

    @Test
    @Config(qualifiers = "w400dp-h890dp-xxhdpi")
    fun `bindWordSync keeps drawn interlude frame across duplicate binds and placeholder unbind, and ghost coordinates avoid double padding`() {
        val style = standbyStyle()
        LyriconDataBridge.updateSong(
            Song(
                id = "ghost-frame-align",
                name = "Ghost Frame",
                artist = "Artist",
                lyrics = listOf(
                    RichLyricLine(begin = 10_000, end = 14_000, text = "First lyric line"),
                ),
            )
        )
        // 1. 验证 AodWordSyncTextView 同间奏重复 bindWordSync 与占位解绑保留真实绘制亮帧
        LyriconDataBridge.updatePosition(8_000L)
        val dotView = AodWordSyncTextView(activity).apply {
            text = "•••"
            textSize = 26f
            interludePlaceholderMode = true
        }
        rootContainer.addView(dotView, FrameLayout.LayoutParams(400, 120))
        rootContainer.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
        )
        rootContainer.layout(0, 0, 1080, 2400)
        dotView.bindWordSync("test_interlude", "•••", null, 0L..9_999L, playing = true) {}
        val drawBmp = Bitmap.createBitmap(400, 120, Bitmap.Config.ARGB_8888)
        dotView.draw(Canvas(drawBmp))
        val drawnFrame = requireNotNull(dotView.currentInterludeFrame())
        assertEquals(255, drawnFrame.groupAlpha)

        // 估算时钟接近 interlude.last（9_990ms 会算出 groupAlpha=0），重复同区间 bindWordSync 不得覆写刚画出的亮帧
        LyriconDataBridge.updatePosition(9_990L)
        dotView.bindWordSync("test_interlude", "•••", null, 0L..9_999L, playing = true) {}
        assertEquals(255, requireNotNull(dotView.currentInterludeFrame()).groupAlpha)

        // 占位行先收到 unbind（interlude = null）也不得清空 lastDrawnInterludeFrame
        dotView.bindWordSync("test_interlude", "•••", null, null, playing = false) {}
        val frozen = requireNotNull(dotView.freezeInterludeForExit())
        assertEquals(255, frozen.groupAlpha)
        rootContainer.removeView(dotView)

        // 2. 验证带非零 paddingLeft/paddingTop 的间奏行被移除时，幽灵 dots 坐标不双倍叠加 padding
        LyriconDataBridge.updatePosition(7_500L)
        val tIntro = LyriconDataBridge.timelineSnapshot()
        val (pIntro, idxIntro) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
            timeline = tIntro,
            style = style,
            playerPackageName = "com.example.music",
            context = activity,
            prefsOverride = prefs,
        )
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            standby.bind(
                title = "Ghost Frame",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = tIntro,
                preparedLines = pIntro,
                activeIndex = idxIntro,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            val introItem = standby.lyricsColumn.getChildAt(0)
            introItem.setPadding(36, 18, 12, 18)
            layoutRoot1200()
            // 先实际画一帧让 main 写出真实 lastDrawnInterludeFrame
            val viewportBmp = Bitmap.createBitmap(
                standby.lyricsViewport.width,
                standby.lyricsViewport.height,
                Bitmap.Config.ARGB_8888,
            )
            standby.lyricsViewport.draw(Canvas(viewportBmp))

            val mainView = (introItem as LinearLayout).getChildAt(0) as AodWordSyncTextView
            val textSize = mainView.paint.textSize
            val dotsW = interludeDotsWidth(textSize)
            val layoutWidth = mainView.layout?.width?.toFloat()
                ?: (mainView.width - mainView.compoundPaddingLeft - mainView.compoundPaddingRight).toFloat()
            val expectedStartX = mainView.left + mainView.compoundPaddingLeft + resolveInterludeDotsStartX(
                totalWidth = dotsW,
                viewWidth = layoutWidth,
                isAlignedRight = false,
                centerIfPossible = false,
                alignRight = false,
            )
            val expectedPivotX = resolveInterludeDotsAnchorX(expectedStartX, dotsW, InterludeDotsAnchor.START)

            // 移除前奏触发幽灵
            LyriconDataBridge.updatePosition(11_000L)
            val tFirst = LyriconDataBridge.timelineSnapshot()
            val (pFirst, idxFirst) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
                timeline = tFirst,
                style = style,
                playerPackageName = "com.example.music",
                context = activity,
                prefsOverride = prefs,
            )
            standby.bind(
                title = "Ghost Frame",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = tFirst,
                preparedLines = pFirst,
                activeIndex = idxFirst,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            assertEquals(1, standby.exitingInterludeGhostCountForTest)
            val ghost = standby.lyricsViewport.exitingLayer.getChildAt(0)
            assertEquals("幽灵 dots X 轴不得双倍叠加 removed.paddingLeft", expectedPivotX, ghost.pivotX, 1f)
        } finally {
            standby.release()
        }
    }

    @Test
    @Config(qualifiers = "w400dp-h890dp-xxhdpi")
    fun `lockscreen card and standby non-current and translation opacity match unsung current line without double dimming`() {
        // 1. 锁屏 AOD 媒体卡片：翻译/发音与下一句歌词均使用主标题色按未唱亮度比例缩放后的颜色。
        val cardOverlay = createMinimalCardOverlay()
        val cardTitleColor = 0xE5FFFFFF.toInt()
        val expectedCardUnsung = AodWordSyncTextView.withDimAlpha(cardTitleColor)
        applyLockScreenAodRowColors(cardOverlay, cardTitleColor)
        assertEquals(cardTitleColor, cardOverlay.main.currentTextColor)
        assertEquals(cardTitleColor, cardOverlay.backing.currentTextColor)
        assertEquals(cardTitleColor, cardOverlay.overlappingMain.currentTextColor)
        assertEquals(cardTitleColor, cardOverlay.overlappingBacking.currentTextColor)
        assertEquals(expectedCardUnsung, cardOverlay.translation.currentTextColor)
        assertEquals(expectedCardUnsung, cardOverlay.backingTranslation.currentTextColor)
        assertEquals(expectedCardUnsung, cardOverlay.overlappingTranslation.currentTextColor)
        assertEquals(expectedCardUnsung, cardOverlay.overlappingBackingTranslation.currentTextColor)
        assertEquals(expectedCardUnsung, cardOverlay.next.currentTextColor)

        // 2. 全屏 Standby：当前句翻译与非当前句原文/翻译最终渲染透明度均为 0.4（无二次相乘发虚），
        // 且切入带逐字进度的新当前句时容器直接到 1.0，不出现 0.4×0.4=0.16 闪暗。
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            val l0 = StandbyPreparedLine(
                sourceLine = null,
                content = AodLyricContent(
                    main = "First line",
                    translation = "第一句翻译",
                    backing = "echo",
                    backingTranslation = "伴唱翻译",
                    overlappingMain = "",
                    overlappingTranslation = "",
                    overlappingBacking = "",
                    overlappingBackingTranslation = "",
                    next = "",
                    mainAlignment = AodLyricAlignment.LEFT,
                    backingAlignment = AodLyricAlignment.LEFT,
                    overlappingAlignment = AodLyricAlignment.LEFT,
                    overlappingBackingAlignment = AodLyricAlignment.LEFT,
                    nextAlignment = AodLyricAlignment.LEFT,
                ),
                isInterlude = false,
                isNextSongPreview = false,
            )
            val l1 = StandbyPreparedLine(
                sourceLine = null,
                content = l0.content.copy(main = "Second line", translation = "第二句翻译"),
                isInterlude = false,
                isNextSongPreview = false,
            )
            val preview = preparedLine("下一首：Next - Artist", preview = true)
            val words = listOf(
                LyricWord(begin = 1_000L, end = 1_400L, duration = 400L, text = "Second "),
                LyricWord(begin = 1_400L, end = 1_800L, duration = 400L, text = "line"),
            )
            val line0 = RichLyricLine(begin = 0L, end = 1_000L, text = "First line", translation = "第一句翻译")
            val line1 = RichLyricLine(begin = 1_000L, end = 2_000L, text = "Second line", translation = "第二句翻译", words = words)
            LyriconDataBridge.updateSong(
                Song(name = "Alpha", artist = "Test", lyrics = listOf(line0, line1)),
            )
            LyriconDataBridge.updatePosition(500L)
            val style = standbyStyle()
            standby.bind(
                title = "Alpha",
                artist = "Test",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = LyriconDataBridge.timelineSnapshot(),
                preparedLines = listOf(l0, l1, preview),
                activeIndex = 0,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            layoutRoot1200()

            val activeItem = standby.lyricsColumn.getChildAt(0) as LinearLayout
            val nonCurrentItem = standby.lyricsColumn.getChildAt(1) as LinearLayout
            val previewItem = standby.lyricsColumn.getChildAt(2) as LinearLayout

            assertEquals(1.0f, activeItem.alpha, 0.001f)
            assertEquals(AodWordSyncTextView.DIM_ALPHA_FACTOR, nonCurrentItem.alpha, 0.001f)
            assertEquals(AodWordSyncTextView.DIM_ALPHA_FACTOR, previewItem.alpha, 0.001f)

            val activeTrans = activeItem.getChildAt(1) as TextView
            val nonCurrentTrans = nonCurrentItem.getChildAt(1) as TextView
            val previewText = previewItem.getChildAt(0) as TextView

            assertEquals(
                AodWordSyncTextView.DIM_ALPHA_FACTOR,
                activeItem.alpha * activeTrans.alpha,
                0.001f,
            )
            assertEquals(
                "非当前句翻译最终透明度应维持 0.4，而非 0.4×0.4=0.16",
                AodWordSyncTextView.DIM_ALPHA_FACTOR,
                nonCurrentItem.alpha * nonCurrentTrans.alpha,
                0.001f,
            )
            assertEquals(
                "下一首预告最终透明度应为 0.4",
                AodWordSyncTextView.DIM_ALPHA_FACTOR,
                previewItem.alpha * previewText.alpha,
                0.001f,
            )

            // 同曲切到带逐字数据的下一句：新当前句立即 1.0（未唱部分 0.4 连续衔接），旧当前句平滑退回 0.4 且其翻译全程稳定在 0.4。
            LyriconDataBridge.updatePosition(1_050L)
            standby.bind(
                title = "Alpha",
                artist = "Test",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = LyriconDataBridge.timelineSnapshot(),
                preparedLines = listOf(l0, l1, preview),
                activeIndex = 1,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            assertSame(nonCurrentItem, standby.lyricsColumn.getChildAt(1))
            assertTrue((nonCurrentItem.getChildAt(0) as AodWordSyncTextView).hasWordSync)
            assertEquals("带逐字进度切入当前句须立刻升至 1.0 避免 0.16 闪暗", 1.0f, nonCurrentItem.alpha, 0.001f)
            assertEquals(
                AodWordSyncTextView.DIM_ALPHA_FACTOR,
                nonCurrentItem.alpha * nonCurrentTrans.alpha,
                0.001f,
            )
            idle(StandbyAodPolicy.VISUAL_TRANSITION_DURATION_MS + 100L)
            assertEquals(AodWordSyncTextView.DIM_ALPHA_FACTOR, activeItem.alpha, 0.001f)
            assertEquals(
                AodWordSyncTextView.DIM_ALPHA_FACTOR,
                activeItem.alpha * activeTrans.alpha,
                0.001f,
            )
        } finally {
            standby.release()
        }
    }

    @Test
    @Config(qualifiers = "w400dp-h890dp-xxhdpi")
    fun `next song preview row stays unblurred and clears residual blur in both native and advanced material modes`() {
        val line0 = RichLyricLine(begin = 0L, end = 2_000L, text = "Line 0")
        val line1 = RichLyricLine(begin = 2_000L, end = 4_000L, text = "Line 1")
        LyriconDataBridge.updateSong(Song(id = "next-blur-1", name = "Song", artist = "Artist", lyrics = listOf(line0, line1)))
        LyriconDataBridge.updatePosition(2_500L) // activeIndex = 1, line0 is neighbor (distance=1)
        val timeline = LyriconDataBridge.timelineSnapshot()

        val l0 = StandbyPreparedLine(
            sourceLine = line0,
            content = AodMediaLyricPolicy.assembleContent(
                main = "Line 0",
                translation = null,
                backing = null,
                backingTranslation = null,
                roma = null,
                defaultNonDuetAlignment = AodLyricAlignment.LEFT,
            ),
            isInterlude = false,
            isNextSongPreview = false,
        )
        val l1 = StandbyPreparedLine(
            sourceLine = line1,
            content = AodMediaLyricPolicy.assembleContent(
                main = "Line 1",
                translation = null,
                backing = null,
                backingTranslation = null,
                roma = null,
                defaultNonDuetAlignment = AodLyricAlignment.LEFT,
            ),
            isInterlude = false,
            isNextSongPreview = false,
        )
        val nextPreview = StandbyPreparedLine(
            sourceLine = null,
            content = AodMediaLyricPolicy.assembleContent(
                main = "",
                translation = null,
                backing = null,
                backingTranslation = null,
                roma = null,
                next = "下一首：Next Track",
                showNext = true,
                defaultNonDuetAlignment = AodLyricAlignment.LEFT,
            ),
            isInterlude = false,
            isNextSongPreview = true,
        )

        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        val nativeRadii = linkedMapOf<View, MutableList<Float?>>()
        val advApplies = linkedMapOf<View, MutableList<Int>>()
        val advClears = mutableListOf<View>()
        standby.setNativeBlurObserverForTest { view, radius ->
            nativeRadii.getOrPut(view) { mutableListOf() }.add(radius)
        }
        standby.setHyperOsBlurBackendForTest(
            object : StandbyHyperOsBlurBackend {
                override fun apply(view: View, radiusPx: Int): Boolean {
                    advApplies.getOrPut(view) { mutableListOf() }.add(radiusPx)
                    return true
                }

                override fun clear(view: View) {
                    advClears += view
                }
            },
        )

        try {
            val nativeStyle = standbyStyle().copy(
                standbyBlurEffect = AppleLyricsBlurPolicy.NATIVE,
                standbyBlurAnimation = true,
                nextSongPreview = true,
            )
            // 1. 还没唱到最后一句（activeIndex=0，下首预告 distance=2）：应保持歌词模糊设置。
            standby.bind(
                title = "Song",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = timeline,
                preparedLines = listOf(l0, l1, nextPreview),
                activeIndex = 0,
                style = nativeStyle,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            layoutRoot1200()
            val previewBeforeFinal = standby.lyricsColumn.getChildAt(2)
            assertTrue(
                "未唱到最后一句时下首预告在原生模糊下应保持 >0 模糊半径",
                (nativeRadii[previewBeforeFinal]?.lastOrNull() ?: 0f) > 0f,
            )

            // 2. 切到最后一句（activeIndex=1，下首预告 distance=1）：下首预告应变为清晰无模糊，普通相邻句仍模糊。
            standby.bind(
                title = "Song",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = timeline,
                preparedLines = listOf(l0, l1, nextPreview),
                activeIndex = 1,
                style = nativeStyle,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            idle(StandbyAodPolicy.BLUR_ANIMATION_DURATION_MS + 100L)

            val neighborView = standby.lyricsColumn.getChildAt(0)
            val previewView = standby.lyricsColumn.getChildAt(2)
            assertEquals(AodWordSyncTextView.DIM_ALPHA_FACTOR, previewView.alpha, 0.001f)
            assertTrue(
                "相邻普通非当前句在原生模糊下应有 >0 模糊半径",
                (nativeRadii[neighborView]?.lastOrNull() ?: 0f) > 0f,
            )
            assertNull(
                "唱到最后一句时下首预告行在原生模糊下应清零为 null(0)",
                nativeRadii[previewView]?.lastOrNull(),
            )

            // 3. 高级材质模式：未到最后一句（activeIndex=0）保持模糊，唱到最后一句（activeIndex=1）清除模糊。
            val advStyle = nativeStyle.copy(
                standbyBlurEffect = AppleLyricsBlurPolicy.ADVANCED_MATERIAL,
                standbyAdvancedBlurMinRadiusPx = 13,
                standbyAdvancedBlurMaxRadiusPx = 26,
            )
            standby.bind(
                title = "Song",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = timeline,
                preparedLines = listOf(l0, l1, nextPreview),
                activeIndex = 0,
                style = advStyle,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            idle(StandbyAodPolicy.BLUR_ANIMATION_DURATION_MS + 100L)
            val advPreviewBeforeFinal = standby.lyricsColumn.getChildAt(2)
            assertTrue(
                "未唱到最后一句时下首预告在高级材质下应施加 >0 模糊",
                (advApplies[advPreviewBeforeFinal]?.lastOrNull() ?: 0) > 0,
            )

            standby.bind(
                title = "Song",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = timeline,
                preparedLines = listOf(l0, l1, nextPreview),
                activeIndex = 1,
                style = advStyle,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            idle(StandbyAodPolicy.BLUR_ANIMATION_DURATION_MS + 100L)
            val advNeighborView = standby.lyricsColumn.getChildAt(0)
            val advPreviewView = standby.lyricsColumn.getChildAt(2)
            assertEquals(AodWordSyncTextView.DIM_ALPHA_FACTOR, advPreviewView.alpha, 0.001f)
            assertTrue(
                "相邻普通非当前句在高级材质下应施加 >0 模糊",
                (advApplies[advNeighborView]?.lastOrNull() ?: 0) > 0,
            )
            assertTrue(
                "唱到最后一句时下首预告行在高级材质下应清除模糊",
                advClears.contains(advPreviewView),
            )
            assertNull(
                "唱到最后一句时下首预告行原生模糊应维持 null",
                nativeRadii[advPreviewView]?.lastOrNull(),
            )

            // 模拟复用曾被高级材质模糊过的视图作为下首预告：传入 isNextSongPreview=true 的 0 半径后应立即调用 clear。
            val reusedController = StandbyBlurController(
                backend = object : StandbyHyperOsBlurBackend {
                    override fun apply(view: View, radiusPx: Int): Boolean {
                        advApplies.getOrPut(view) { mutableListOf() }.add(radiusPx)
                        return true
                    }

                    override fun clear(view: View) {
                        advClears += view
                    }
                },
            )
            val reusedView = View(activity)
            reusedController.apply(
                view = reusedView,
                mode = AppleLyricsBlurPolicy.ADVANCED_MATERIAL,
                targetRadiusPx = StandbyAodPolicy.blurRadiusPx(1, advStyle, 3f, isNextSongPreview = false),
                animate = false,
                isShown = true,
            ) {}
            assertTrue((advApplies[reusedView]?.lastOrNull() ?: 0) > 0)
            reusedController.apply(
                view = reusedView,
                mode = AppleLyricsBlurPolicy.ADVANCED_MATERIAL,
                targetRadiusPx = StandbyAodPolicy.blurRadiusPx(1, advStyle, 3f, isNextSongPreview = true),
                animate = false,
                isShown = true,
            ) {}
            assertTrue("复用视图转为下首预告后应立即清除高级材质模糊", advClears.contains(reusedView))
        } finally {
            standby.release()
        }
    }

    @Test
    fun `pixel shifts follow wall clock minute boundaries even with the clock hidden`() {
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            var offset = 59_750L - SystemClock.uptimeMillis()
            standby.clockMillisProviderForTest = { SystemClock.uptimeMillis() + offset }
            val style = standbyStyle().copy(
                standbyClockMode = RootConstants.STANDBY_CLOCK_MODE_OFF,
                standbyClockShowSeconds = true,
                standbyBurnInProtection = true,
            )
            val lines = listOf(preparedLine("First"))
            fun offsets() = listOf(standby.lyricsViewport, standby.titleView, standby.clockTimeView)
                .map { it.translationX to it.translationY }

            bindManual(standby, lines, 0, style)
            assertTrue(standby.root.isShown)
            assertTrue(standby.isClockTickScheduledForTest)
            val initial = offsets()
            val remaining = 60_000L - (SystemClock.uptimeMillis() + offset)
            assertTrue("remaining=$remaining", remaining > 1)
            idle(remaining - 1)
            assertEquals(initial, offsets())
            idle(StandbyPixelShift.DURATION_MS / 2)
            val halfway = offsets()
            standby.applyMinimalTransitionFrame(0.5f)
            standby.applyMinimalTransitionFrame(0f)
            assertEquals(halfway, offsets())
            idle(StandbyPixelShift.DURATION_MS / 2 + 100)
            val shifted = offsets()
            halfway.zip(shifted).forEach { (mid, end) ->
                val ratio = if (end.first != 0f) mid.first / end.first else mid.second / end.second
                assertTrue("mid=$mid end=$end", ratio in 0.1f..0.9f)
                assertEquals(end.first * ratio, mid.first, 0.001f)
                assertEquals(end.second * ratio, mid.second, 0.001f)
            }
            idle(100)
            assertEquals(shifted, offsets())

            // 整分广播与定时回调重复到达，同一分钟内不重复移动。
            activity.sendBroadcast(Intent(Intent.ACTION_TIME_TICK))
            idle(1)
            assertEquals(shifted, offsets())
            offset = 119_900L - SystemClock.uptimeMillis()
            activity.sendBroadcast(Intent(Intent.ACTION_TIME_CHANGED))
            idle(99)
            assertEquals(shifted, offsets())
            idle(StandbyPixelShift.DURATION_MS / 2)
            assertTrue(shifted.zip(offsets()).all { (before, after) -> before != after })

            bindManual(standby, lines, 0, style.copy(standbyBurnInProtection = false))
            assertEquals(initial, offsets())
            idle(StandbyPixelShift.DURATION_MS)
            assertEquals(initial, offsets())
            assertFalse(standby.isClockTickScheduledForTest)
            assertFalse(standby.isClockBroadcastRegisteredForTest)
        } finally {
            standby.release()
        }
    }

    @Test
    fun `lockScreenAodTextStyle reads standby clock settings and sanitizes invalid values`() {
        prefs.edit()
            .putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_MODE, 99)
            .putBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_SHOW_SECONDS, true)
            .putInt(
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_CLOCK_EXTRA_FLAGS,
                RootConstants.STANDBY_CLOCK_EXTRA_DATE or
                    RootConstants.STANDBY_CLOCK_EXTRA_MONTH_DAY or
                    RootConstants.STANDBY_CLOCK_EXTRA_LUNAR or
                    (1 shl 12),
            )
            .commit()

        val sanitized = lockScreenAodTextStyle(prefs)
        assertEquals(RootConstants.STANDBY_CLOCK_MODE_SYSTEM, sanitized.standbyClockMode)
        assertTrue(sanitized.standbyClockShowSeconds)
        assertEquals(
            RootConstants.STANDBY_CLOCK_EXTRA_MONTH_DAY or RootConstants.STANDBY_CLOCK_EXTRA_LUNAR,
            sanitized.standbyClockExtraFlags,
        )
    }

    @Test
    fun `standby overlay renders top-right clock and extra display across modes and cleans up callbacks on exit and release`() {
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            val shanghaiTz = java.util.TimeZone.getTimeZone("Asia/Shanghai")
            var currentNowMs = java.util.Calendar.getInstance(shanghaiTz, java.util.Locale.CHINA).apply {
                set(2026, java.util.Calendar.DECEMBER, 14, 23, 54, 8)
                set(java.util.Calendar.MILLISECOND, 0)
            }.timeInMillis
            standby.clockMillisProviderForTest = { currentNowMs }
            standby.is24HourFormatOverrideForTest = true
            standby.localeOverrideForTest = java.util.Locale.SIMPLIFIED_CHINESE
            standby.timeZoneOverrideForTest = shanghaiTz

            LyriconDataBridge.updateSong(
                Song(
                    id = "clock-song",
                    name = "Midnight City",
                    artist = "M83",
                    lyrics = listOf(RichLyricLine(begin = 1_000, end = 5_000, text = "Line 1")),
                ),
            )
            LyriconDataBridge.updatePosition(2_000)
            val timeline = LyriconDataBridge.timelineSnapshot()
            val baseStyle = lockScreenAodTextStyle(prefs).copy(
                lockScreenStyle = RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
            )

            fun bindWithStyle(
                style: AodTextStyleConfig,
                playing: Boolean = true,
                artist: String = "M83",
            ) {
                val (prepared, activeIndex) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
                    timeline = timeline,
                    style = style,
                    playerPackageName = "com.example.music",
                    context = activity,
                    prefsOverride = prefs,
                )
                standby.bind(
                    title = "Midnight City",
                    artist = artist,
                    packageName = "com.example.music",
                    artworkIcon = null,
                    fallbackAlbumDrawable = null,
                    timeline = timeline,
                    preparedLines = prepared,
                    activeIndex = activeIndex,
                    style = style,
                    simplifyTraditional = false,
                    removeCjkSpaces = false,
                    playing = playing,
                    aodActive = true,
                    mainTypeface = null,
                    secondaryTypeface = null,
                )
            }

            // 1. 不显示
            bindWithStyle(baseStyle.copy(standbyClockMode = RootConstants.STANDBY_CLOCK_MODE_OFF))
            assertEquals(View.GONE, standby.clockTimeView.visibility)
            assertEquals(View.GONE, standby.clockExtraView.visibility)
            assertEquals(View.VISIBLE, standby.artistRow.visibility)
            assertFalse(standby.isClockTickScheduledForTest)
            assertFalse(standby.isClockBroadcastRegisteredForTest)

            // 2. 跟随系统 (24h) 且无额外显示（1A：时间仍保持 19sp 与歌名同字号，右侧第二行隐藏）
            bindWithStyle(
                baseStyle.copy(
                    standbyClockMode = RootConstants.STANDBY_CLOCK_MODE_SYSTEM,
                    standbyClockShowSeconds = false,
                    standbyClockExtraFlags = 0,
                ),
            )
            assertEquals(View.VISIBLE, standby.clockTimeView.visibility)
            assertEquals("23:54", standby.clockTimeView.text.toString())
            assertEquals(standby.titleView.textSize, standby.clockTimeView.textSize, 0.01f)
            assertEquals(StandbyAodPolicy.TITLE_COLOR_ARGB, standby.clockTimeView.currentTextColor)
            assertEquals(View.GONE, standby.clockExtraView.visibility)
            assertTrue(standby.isClockTickScheduledForTest)
            assertTrue(standby.isClockBroadcastRegisteredForTest)

            // 3. 12小时制（0.82f 上午/下午）+ 秒数 + 单项额外显示（与歌手同字号同色）
            bindWithStyle(
                baseStyle.copy(
                    standbyClockMode = RootConstants.STANDBY_CLOCK_MODE_12H,
                    standbyClockShowSeconds = true,
                    standbyClockExtraFlags = RootConstants.STANDBY_CLOCK_EXTRA_WEEKDAY,
                ),
            )
            assertEquals("下午 11:54:08", standby.clockTimeView.text.toString())
            assertEquals(standby.titleView.textSize, standby.clockTimeView.textSize, 0.01f)
            val spanned = standby.clockTimeView.text as android.text.Spanned
            val sizeSpans = spanned.getSpans(0, spanned.length, android.text.style.RelativeSizeSpan::class.java)
            assertEquals(1, sizeSpans.size)
            assertEquals(StandbyAodPolicy.CLOCK_AM_PM_SIZE_RATIO, sizeSpans[0].sizeChange, 0.001f)
            assertEquals(View.VISIBLE, standby.clockExtraView.visibility)
            assertEquals("周一", standby.clockExtraView.text.toString())
            assertEquals(standby.artistView.textSize, standby.clockExtraView.textSize, 0.01f)
            assertEquals(StandbyAodPolicy.ARTIST_COLOR_ARGB, standby.clockExtraView.currentTextColor)

            // 4. 多项额外显示横向单行拼接（顺序：日期/月日 → 星期 → 农历，单空格）
            bindWithStyle(
                baseStyle.copy(
                    standbyClockMode = RootConstants.STANDBY_CLOCK_MODE_12H,
                    standbyClockShowSeconds = true,
                    standbyClockExtraFlags = RootConstants.STANDBY_CLOCK_EXTRA_MONTH_DAY or
                        RootConstants.STANDBY_CLOCK_EXTRA_LUNAR or
                        RootConstants.STANDBY_CLOCK_EXTRA_WEEKDAY,
                ),
                playing = false,
            )
            assertEquals(View.VISIBLE, standby.clockExtraView.visibility)
            assertEquals("12月14日 周一 冬月初六", standby.clockExtraView.text.toString())
            assertEquals(standby.artistView.textSize, standby.clockExtraView.textSize, 0.01f)

            // 5. 暂停状态下整秒推进触发时钟刷新并申请绘制唤醒锁
            if (standby.drawWakeLock.isHeld) standby.drawWakeLock.release()
            currentNowMs += 1_000L
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1_100L))
            assertEquals("下午 11:54:09", standby.clockTimeView.text.toString())
            assertTrue("暂停保留态下时钟变化应申请绘制唤醒锁", standby.drawWakeLock.isHeld)

            // 6. 歌手为空时额外显示保持可见与右对齐；歌手与额外显示均为空时隐藏 artistRow
            bindWithStyle(
                baseStyle.copy(
                    standbyClockMode = RootConstants.STANDBY_CLOCK_MODE_24H,
                    standbyClockShowSeconds = false,
                    standbyClockExtraFlags = RootConstants.STANDBY_CLOCK_EXTRA_MONTH_DAY or
                        RootConstants.STANDBY_CLOCK_EXTRA_WEEKDAY,
                ),
                artist = "",
            )
            assertEquals(View.GONE, standby.artistView.visibility)
            assertEquals(View.VISIBLE, standby.clockExtraView.visibility)
            assertEquals(View.VISIBLE, standby.artistRow.visibility)
            assertEquals(
                Gravity.END,
                (standby.artistRow as LinearLayout).gravity and Gravity.RELATIVE_HORIZONTAL_GRAVITY_MASK,
            )

            bindWithStyle(
                baseStyle.copy(
                    standbyClockMode = RootConstants.STANDBY_CLOCK_MODE_24H,
                    standbyClockShowSeconds = false,
                    standbyClockExtraFlags = 0,
                ),
                artist = "",
            )
            assertEquals(View.GONE, standby.artistView.visibility)
            assertEquals(View.GONE, standby.clockExtraView.visibility)
            assertEquals(View.GONE, standby.artistRow.visibility)

            // 7. 退场与释放应清理时钟回调与广播接收器，并保持 titleView 与 clockTimeView 相同负向 topMargin 对齐
            val titleLp = standby.titleView.layoutParams as LinearLayout.LayoutParams
            val clockLp = standby.clockTimeView.layoutParams as LinearLayout.LayoutParams
            assertTrue(titleLp.topMargin < 0)
            assertEquals(titleLp.topMargin, clockLp.topMargin)
            standby.animateExit {}
            assertFalse(standby.isClockTickScheduledForTest)
            assertFalse(standby.isClockBroadcastRegisteredForTest)
        } finally {
            standby.release()
            assertFalse(standby.isClockTickScheduledForTest)
            assertFalse(standby.isClockBroadcastRegisteredForTest)
        }
    }

    @Test
    fun `appendNextSongPreview handles earlyNextLinePreview, Apple Music merged lines, trailing blank or instrumental lines, and lyricTitle matching`() {
        val pkg = OfficialProviderCatalog.APPLE_MUSIC_PACKAGE_NAME
        val session = MediaSession(activity, "aod-card-preview").apply { isActive = true }
        val manager = activity.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        shadowOf(session.controller).setPackageName(pkg)
        shadowOf(manager).addController(session.controller)
        val metadata = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, "am-track-1")
            .putString(MediaMetadata.METADATA_KEY_TITLE, "Light up (Session)")
            .putString(MediaMetadata.METADATA_KEY_ARTIST, "Artist Session")
            .putLong(MediaMetadata.METADATA_KEY_DURATION, 197_582L)
            .build()
        session.setMetadata(metadata)
        shadowOf(session.controller).setMetadata(metadata)
        val playbackState = PlaybackState.Builder()
            .setState(PlaybackState.STATE_PLAYING, 151_842L, 1f)
            .build()
        session.setPlaybackState(playbackState)
        shadowOf(session.controller).setPlaybackState(playbackState)

        try {
            NotificationMediaAodLyricHooker.prefsOverrideForTest = prefs
            LyriconDataBridge.updateLyricPackage(pkg)
            LyriconDataBridge.configureEarlyNextLinePreview(4, 0) // 300ms early preview
            val accepted = NextTrackMetadataCache.accept(
                providerPackageName = "${OfficialProviderCatalog.OFFICIAL_PROVIDER_PACKAGE_PREFIX}applemusic",
                playerPackageName = pkg,
                frame = OfficialProviderNextTrackFrame(
                    clear = false,
                    currentId = "",
                    currentTitle = "Light up",
                    currentArtist = "Artist Lyric",
                    nextId = "am-next-1",
                    nextTitle = "淘汰 (國)",
                    nextArtist = "陈奕迅",
                    nextAlbum = "",
                    nextDurationMs = 280_000L,
                ),
            )
            assertEquals(NextTrackMetadataCache.ControlResult.UPDATED, accepted)
            // 含标题行、提前切入重叠末行、以及末尾空白行与间奏/器乐占位行。
            LyriconDataBridge.updateSong(
                Song(
                    id = "am-song-1",
                    name = "Light up",
                    artist = "Artist Lyric",
                    duration = 197_000L,
                    lyrics = listOf(
                        RichLyricLine(
                            begin = 0L,
                            end = 500L,
                            text = "Light up",
                            metadata = lyricMetadataOf(SongPreprocessor.KEY_TITLE_LINE to "true"),
                        ),
                        RichLyricLine(begin = 10_000L, end = 152_050L, text = "First line"),
                        RichLyricLine(begin = 152_050L, end = 180_000L, text = "Final line A"),
                        RichLyricLine(begin = 153_000L, end = 182_000L, text = "Final overlap B"),
                        RichLyricLine(begin = 185_000L, end = 190_000L, text = "   "),
                        RichLyricLine(
                            begin = 190_000L,
                            end = 197_000L,
                            text = "•••",
                            metadata = lyricMetadataOf(LyricMetadataKeys.INSTRUMENTAL to "true"),
                        ),
                    ),
                ),
            )

            val style = lockScreenAodTextStyle(prefs).copy(
                nextSongPreview = true,
                showNextLyric = true,
            )
            // 1. 唱第一句时绝不提前顶掉正常下一句歌词
            LyriconDataBridge.updatePosition(12_000L)
            val earlyContent = NotificationMediaAodLyricHooker.appendNextSongPreview(
                content = NotificationMediaAodLyricHooker.currentContent(style, pkg, activity),
                style = style,
                context = activity,
                packageName = pkg,
            )
            assertFalse(earlyContent.next.startsWith("下一首："))

            // 2. 开启提前显示下一句在 position=151_842 (< 152_050) 提前切入合并后的最后一句：必须立即显示下一首！
            LyriconDataBridge.updatePosition(151_842L)
            val finalEarlyContent = NotificationMediaAodLyricHooker.appendNextSongPreview(
                content = NotificationMediaAodLyricHooker.currentContent(style, pkg, activity),
                style = style,
                context = activity,
                packageName = pkg,
            )
            assertEquals("下一首：淘汰 (國) - 陈奕迅", finalEarlyContent.next)

            // 3. 唱完最后一句进入末尾空白与间奏尾奏区间（186_000ms），依旧保持显示下一首。
            LyriconDataBridge.updatePosition(186_000L)
            val outroContent = NotificationMediaAodLyricHooker.appendNextSongPreview(
                content = NotificationMediaAodLyricHooker.currentContent(style, pkg, activity),
                style = style,
                context = activity,
                packageName = pkg,
            )
            assertEquals("下一首：淘汰 (國) - 陈奕迅", outroContent.next)
        } finally {
            LyriconDataBridge.configureEarlyNextLinePreview(0, 0)
            shadowOf(manager).clearControllers()
            session.release()
            NextTrackMetadataCache.clearPlayers(setOf(pkg))
            MediaMetadataHelper.clearArtworkResolution()
        }
    }

    @Test
    fun `buildStandbyPreparedLines appends next song permanently for lyric tracks and uses 15s window for hidden pure music`() {
        val pkg = OfficialProviderCatalog.SALT_PLAYER_PACKAGE_NAME
        val session = MediaSession(activity, "standby-preview").apply { isActive = true }
        val manager = activity.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        shadowOf(session.controller).setPackageName(pkg)
        shadowOf(manager).addController(session.controller)
        val metadata = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, "salt-track-1")
            .putString(MediaMetadata.METADATA_KEY_TITLE, "Track A")
            .putString(MediaMetadata.METADATA_KEY_ARTIST, "Artist A")
            .putLong(MediaMetadata.METADATA_KEY_DURATION, 100_000L)
            .build()
        session.setMetadata(metadata)
        shadowOf(session.controller).setMetadata(metadata)

        try {
            prefs.edit()
                .putBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_NEXT_SONG_PREVIEW, true)
                .putBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_HIDE_PURE_MUSIC_PLACEHOLDER, true)
                .commit()
            NotificationMediaAodLyricHooker.prefsOverrideForTest = prefs
            LyriconDataBridge.updateLyricPackage(pkg)
            NextTrackMetadataCache.accept(
                providerPackageName = OfficialProviderCatalog.CORE_PACKAGE_NAME,
                playerPackageName = pkg,
                frame = OfficialProviderNextTrackFrame(
                    clear = false,
                    currentId = "salt-track-1",
                    currentTitle = "Track A",
                    currentArtist = "Artist A",
                    nextId = "salt-track-2",
                    nextTitle = "Next B",
                    nextArtist = "Artist B",
                    nextAlbum = "",
                    nextDurationMs = 120_000L,
                ),
            )

            // 1. 有实际歌词时：刚起播 position=1_000ms 就常驻追加在列表末尾。
            LyriconDataBridge.updateSong(
                Song(
                    id = "salt-track-1",
                    name = "Track A",
                    artist = "Artist A",
                    duration = 100_000L,
                    lyrics = listOf(
                        RichLyricLine(begin = 1_000L, end = 5_000L, text = "Line 1"),
                        RichLyricLine(begin = 5_000L, end = 9_000L, text = "Line 2"),
                    ),
                ),
            )
            LyriconDataBridge.updatePosition(1_500L)
            val style = lockScreenAodTextStyle(prefs)
            val (lyricLines, activeIdx) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
                timeline = LyriconDataBridge.timelineSnapshot(),
                style = style,
                playerPackageName = pkg,
                context = activity,
                prefsOverride = prefs,
            )
            assertEquals(0, activeIdx)
            assertEquals(3, lyricLines.size)
            assertTrue(lyricLines.last().isNextSongPreview)
            assertEquals("下一首：Next B - Artist B", lyricLines.last().content.next)

            // 2. 纯音乐隐藏占位歌词：wording duration=-1L 必须回退 mediaInfo.duration(100_000L)，按 15s 窗口控制显隐。
            LyriconDataBridge.updateSong(
                Song(
                    id = "salt-inst-1",
                    name = "Track A",
                    artist = "Artist A",
                    duration = -1L,
                    lyrics = listOf(
                        RichLyricLine(begin = 0L, end = 100_000L, text = "纯音乐，请欣赏"),
                    ),
                ),
            )
            LyriconDataBridge.updatePosition(84_000L)
            val (beforeWindow, _) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
                timeline = LyriconDataBridge.timelineSnapshot(),
                style = style,
                playerPackageName = pkg,
                context = activity,
                prefsOverride = prefs,
            )
            assertTrue(beforeWindow.isEmpty())

            LyriconDataBridge.updatePosition(85_000L)
            val (insideWindow, _) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
                timeline = LyriconDataBridge.timelineSnapshot(),
                style = style,
                playerPackageName = pkg,
                context = activity,
                prefsOverride = prefs,
            )
            assertEquals(1, insideWindow.size)
            assertTrue(insideWindow.single().isNextSongPreview)
            assertEquals("下一首：Next B - Artist B", insideWindow.single().content.next)
        } finally {
            shadowOf(manager).clearControllers()
            session.release()
            NextTrackMetadataCache.clearPlayers(setOf(pkg))
            MediaMetadataHelper.clearArtworkResolution()
        }
    }

    @Test
    fun `shouldRefreshNextSongPreview and nextPollBoundaryMs support hidden pure music, zero-delay window entry, revision updates, and release reset`() {
        val pkg = OfficialProviderCatalog.SALT_PLAYER_PACKAGE_NAME
        val session = MediaSession(activity, "aod-refresh-test").apply { isActive = true }
        val manager = activity.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        shadowOf(session.controller).setPackageName(pkg)
        shadowOf(manager).addController(session.controller)
        val metadata = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, "poll-track-1")
            .putString(MediaMetadata.METADATA_KEY_TITLE, "Instrumental Song")
            .putString(MediaMetadata.METADATA_KEY_ARTIST, "Artist")
            .putLong(MediaMetadata.METADATA_KEY_DURATION, 60_000L)
            .build()
        session.setMetadata(metadata)
        shadowOf(session.controller).setMetadata(metadata)

        val aodView = FrameLayout(activity)
        try {
            prefs.edit()
                .putBoolean(RootConstants.KEY_HOOK_ENABLE_AOD_LYRICS, true)
                .putBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_NEXT_SONG_PREVIEW, true)
                .putBoolean(RootConstants.KEY_HOOK_CLASSIC_AOD_NEXT_SONG_PREVIEW, true)
                .putBoolean(RootConstants.KEY_HOOK_CLASSIC_AOD_HIDE_PURE_MUSIC_PLACEHOLDER, true)
                .commit()
            NotificationMediaAodLyricHooker.prefsOverrideForTest = prefs
            LyriconDataBridge.updateLyricPackage(pkg)
            LyriconDataBridge.updateSong(
                Song(
                    id = "poll-track-1",
                    name = "Instrumental Song",
                    artist = "Artist",
                    duration = -1L,
                    lyrics = listOf(RichLyricLine(begin = 0L, end = 60_000L, text = "纯音乐，请欣赏")),
                ),
            )
            registerAodPluginState(
                aodView,
                AodPluginState(
                    attached = true,
                    playing = true,
                ),
            )

            // 1. 窗口外：不刷新；且 nextPollBoundaryMs 取到 15s 窗口起点 45_000L。
            assertFalse(NotificationMediaAodLyricHooker.shouldRefreshNextSongPreview(44_000L, emptyList()))
            assertEquals(45_000L, NotificationMediaAodLyricHooker.nextPollBoundaryMs(44_000L, emptyList()))

            // 2. 首次跨入 15s 窗口（纯音乐隐藏占位词 + 媒体时长回退）：0 延迟立即刷新！
            assertTrue(NotificationMediaAodLyricHooker.shouldRefreshNextSongPreview(45_000L, emptyList()))
            // 未命中且未满 500ms 节流间隔时跳过，推进 >= 500ms 后允许低频重试。
            assertFalse(NotificationMediaAodLyricHooker.shouldRefreshNextSongPreview(45_100L, emptyList()))
            ShadowSystemClock.advanceBy(Duration.ofMillis(550))
            assertTrue(NotificationMediaAodLyricHooker.shouldRefreshNextSongPreview(45_650L, emptyList()))

            // 3. 换歌自动复位状态后，即使在窗口外，Provider 修订号变更仍立即返回 true 刷新。
            LyriconDataBridge.updateSong(
                Song(
                    id = "poll-track-2",
                    name = "Vocal Song",
                    artist = "Artist",
                    duration = 120_000L,
                    lyrics = listOf(RichLyricLine(begin = 10_000L, end = 20_000L, text = "Line 1")),
                ),
            )
            assertFalse(NotificationMediaAodLyricHooker.shouldRefreshNextSongPreview(5_000L, emptyList()))
            NextTrackMetadataCache.accept(
                providerPackageName = OfficialProviderCatalog.CORE_PACKAGE_NAME,
                playerPackageName = pkg,
                frame = OfficialProviderNextTrackFrame(
                    clear = false,
                    currentId = "",
                    currentTitle = "Vocal Song",
                    currentArtist = "Artist",
                    nextId = "poll-next",
                    nextTitle = "Late Next",
                    nextArtist = "Next Artist",
                    nextAlbum = "",
                    nextDurationMs = 90_000L,
                ),
            )
            assertTrue(NotificationMediaAodLyricHooker.shouldRefreshNextSongPreview(5_100L, emptyList()))

            // 4. releaseAll() 自动复位所有状态字段。
            NotificationMediaAodLyricHooker.releaseAll()
            assertEquals(-1, NotificationMediaAodLyricHooker.lastNextPreviewSongVersion)
            assertFalse(NotificationMediaAodLyricHooker.lastNextPreviewWindowEntered)
            assertEquals(-1L, NotificationMediaAodLyricHooker.lastNextPreviewMediaRevision)
            assertEquals(-1L, NotificationMediaAodLyricHooker.lastNextPreviewProviderRevision)
            assertFalse(NotificationMediaAodLyricHooker.lastNextSongPreviewResolved)
        } finally {
            NotificationMediaAodLyricHooker.releaseAll()
            shadowOf(manager).clearControllers()
            session.release()
            NextTrackMetadataCache.clearPlayers(setOf(pkg))
            MediaMetadataHelper.clearArtworkResolution()
        }
    }

    private fun createMinimalCardOverlay(): LyricOverlay {
        val root = LinearLayout(activity)
        player.addView(root)
        val wakeLock = activity.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "test:card")
            .apply { setReferenceCounted(false) }
        val bg = View(activity)
        return LyricOverlay(
            root = root,
            main = AodWordSyncTextView(activity),
            translation = TextView(activity),
            backing = AodWordSyncTextView(activity),
            backingTranslation = TextView(activity),
            overlappingMain = AodWordSyncTextView(activity),
            overlappingTranslation = TextView(activity),
            overlappingBacking = AodWordSyncTextView(activity),
            overlappingBackingTranslation = TextView(activity),
            next = TextView(activity),
            artist = TextView(activity),
            album = ImageView(activity),
            player = player,
            playerSize = ViewSizeSnapshot(player, 200, 200, 200),
            backgroundSize = ViewSizeSnapshot(bg, 200, 200, 200),
            backgroundConstraints = null,
            headerHeightController = null,
            drawWakeLock = wakeLock,
        )
    }

    private fun bindShownStandbyForNotificationTest(
        notificationMode: Int = RootConstants.STANDBY_NOTIFICATION_MODE_CONTENT,
    ): Pair<StandbyOverlay, ControllerState> {
        LyriconDataBridge.updateSong(
            Song(
                id = "notif-song",
                name = "Standby Song",
                artist = "Artist",
                lyrics = listOf(RichLyricLine(begin = 0L, end = 10_000L, text = "Line 1")),
            ),
        )
        LyriconDataBridge.updatePosition(1_000L)
        prefs.edit().putInt(
            RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NOTIFICATION_MODE,
            notificationMode,
        ).commit()
        NotificationMediaAodLyricHooker.prefsOverrideForTest = prefs
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        val state = ControllerState(
            fullAod = true,
            aodActive = true,
            playing = true,
            standbyOverlay = standby,
        )
        registerControllerState(state)
        val style = lockScreenAodTextStyle(prefs).copy(
            lockScreenStyle = RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
            standbyNotificationMode = notificationMode,
        )
        val timeline = LyriconDataBridge.timelineSnapshot()
        val (prepared, activeIndex) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
            timeline = timeline,
            style = style,
            playerPackageName = "com.example.music",
            context = activity,
            prefsOverride = prefs,
        )
        standby.bind(
            title = "Standby Song",
            artist = "Artist",
            packageName = "com.example.music",
            artworkIcon = null,
            fallbackAlbumDrawable = null,
            timeline = timeline,
            preparedLines = prepared,
            activeIndex = activeIndex,
            style = style,
            simplifyTraditional = false,
            removeCjkSpaces = false,
            playing = true,
            aodActive = true,
            mainTypeface = null,
            secondaryTypeface = null,
        )
        rootContainer.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
        )
        rootContainer.layout(0, 0, 1080, 2400)
        return standby to state
    }

    @Test
    fun `standby notification icon and app mode blurs underlay, freezes flow, and restores clean state on finish`() {
        val (standby, _) = bindShownStandbyForNotificationTest(
            notificationMode = RootConstants.STANDBY_NOTIFICATION_MODE_ICON_AND_APP,
        )
        val payload = StandbyNotificationPolicy.buildPayload(
            mode = RootConstants.STANDBY_NOTIFICATION_MODE_ICON_AND_APP,
            candidate = StandbyNotificationCandidate(
                key = "k1",
                packageName = "com.tencent.mm",
                appName = "微信",
                title = "Secret Sender",
                text = "Secret Body",
                hasAvatarIcon = true,
            ),
            locale = java.util.Locale.SIMPLIFIED_CHINESE,
        )
        standby.showNotification(payload, mainIcon = ColorDrawable(Color.GREEN), badgeIcon = null)

        assertTrue(standby.isNotificationActiveForTest)
        assertEquals(View.VISIBLE, standby.root.notificationLayer.visibility)
        assertTrue(standby.flowBackground.isNotificationFrozenForTest)
        assertEquals(
            View.GONE,
            standby.root.notificationLayer.notificationCanvas.stageTwoContentGroup.visibility,
        )

        val timeline = StandbyNotificationPolicy.buildTimeline(supportsStageTwo = false)
        val canvas = standby.root.notificationLayer.notificationCanvas
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(80L))
        assertTrue("入场初期主图标应应用 Rack Focus RenderEffect", canvas.isIconBlurAppliedForTest)

        shadowOf(Looper.getMainLooper()).idleFor(
            Duration.ofMillis(StandbyNotificationPolicy.ENTER_DURATION_MS + 300L),
        )
        assertEquals(StandbyNotificationPhase.STAGE_ONE_HOLD, standby.currentNotificationFrameForTest.phase)
        assertFalse("停留期主图标焦点应回归锐利并清除 RenderEffect", canvas.isIconBlurAppliedForTest)
        assertFalse("停留期阶段一文字焦点应回归锐利并清除 RenderEffect", canvas.isStageOneTextBlurAppliedForTest)
        assertTrue(standby.isMorphBlurAppliedForTest)
        assertTrue(standby.isHeroBlurAppliedForTest)
        assertTrue(standby.lastAppliedNotificationBlurPxForTest > 0f)
        assertSame(standby.root.landscapeCanvas, standby.flowBackground.parent)
        assertSame(standby.root.contentMorphFrame.landscapeCanvas, standby.contentUnderlayLayer.parent)
        assertTrue(
            standby.root.indexOfChild(standby.root.contentMorphFrame) > standby.root.indexOfChild(standby.root.heroCoverLayer),
        )
        assertTrue(standby.root.contentMorphFrame.ownRenderEffectAttachedForTest)
        assertEquals(1f, standby.root.morphFrame.scaleX, 0.001f)
        assertEquals(1f, standby.root.morphFrame.scaleY, 0.001f)
        assertEquals(1f, standby.flowBackground.scaleX, 0.001f)
        assertEquals(1f, standby.flowBackground.scaleY, 0.001f)
        assertEquals(
            StandbyNotificationPolicy.UNDERLAY_MIN_SCALE,
            standby.contentUnderlayLayer.scaleX,
            0.001f,
        )
        assertEquals(
            StandbyNotificationPolicy.UNDERLAY_MIN_SCALE,
            standby.contentUnderlayLayer.scaleY,
            0.001f,
        )
        assertTrue(standby.contentUnderlayLayer.scaleX < 1f)
        assertEquals(
            StandbyNotificationPolicy.UNDERLAY_MIN_SCALE,
            standby.root.heroCoverLayer.scaleX,
            0.001f,
        )
        assertEquals(
            StandbyNotificationPolicy.UNDERLAY_MIN_SCALE,
            standby.root.heroCoverLayer.scaleY,
            0.001f,
        )
        assertTrue(standby.root.heroCoverLayer.scaleX < 1f)
        assertEquals(
            standby.root.contentMorphFrame.landscapeCanvas.width / 2f,
            standby.contentUnderlayLayer.pivotX,
            0.5f,
        )
        assertEquals(
            standby.root.contentMorphFrame.landscapeCanvas.height / 2f,
            standby.contentUnderlayLayer.pivotY,
            0.5f,
        )
        assertEquals(
            StandbyNotificationPolicy.STAGE_ONE_SCRIM_ALPHA,
            standby.root.notificationLayer.scrimView.alpha,
            0.02f,
        )

        // 退场前段触发前景柔焦消散，结束时全部前景与底层 RenderEffect 清零。
        shadowOf(Looper.getMainLooper()).idleFor(
            Duration.ofMillis(timeline.exitStartMs - (StandbyNotificationPolicy.ENTER_DURATION_MS + 380L) + 260L),
        )
        assertEquals(StandbyNotificationPhase.EXITING, standby.currentNotificationFrameForTest.phase)
        assertTrue(canvas.isIconBlurAppliedForTest)
        assertTrue(canvas.isStageOneTextBlurAppliedForTest)

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(timeline.totalDurationMs + 100L))
        assertFalse(standby.isNotificationActiveForTest)
        assertEquals(View.GONE, standby.root.notificationLayer.visibility)
        assertFalse(standby.isMorphBlurAppliedForTest)
        assertFalse(standby.isHeroBlurAppliedForTest)
        assertFalse(canvas.isIconBlurAppliedForTest)
        assertFalse(canvas.isStageOneTextBlurAppliedForTest)
        assertFalse(canvas.isStageTwoContentBlurAppliedForTest)
        assertEquals(0f, standby.lastAppliedNotificationBlurPxForTest, 0.001f)
        assertEquals(1f, standby.root.morphFrame.scaleX, 0.001f)
        assertEquals(1f, standby.root.morphFrame.scaleY, 0.001f)
        assertEquals(1f, standby.contentUnderlayLayer.scaleX, 0.001f)
        assertEquals(1f, standby.contentUnderlayLayer.scaleY, 0.001f)
        assertEquals(1f, standby.root.heroCoverLayer.scaleX, 0.001f)
        assertEquals(1f, standby.root.heroCoverLayer.scaleY, 0.001f)
        assertFalse(standby.flowBackground.isNotificationFrozenForTest)
    }

    @Test
    fun `standby notification content mode expands to stage two and chained notification preserves underlay blur`() {
        val (standby, _) = bindShownStandbyForNotificationTest(
            notificationMode = RootConstants.STANDBY_NOTIFICATION_MODE_CONTENT,
        )
        val firstPayload = StandbyNotificationPolicy.buildPayload(
            mode = RootConstants.STANDBY_NOTIFICATION_MODE_CONTENT,
            candidate = StandbyNotificationCandidate(
                key = "msg-1",
                packageName = "com.tencent.mm",
                appName = "微信",
                title = "林间微风",
                text = "第一条消息内容",
                isMessagingStyle = true,
                hasAvatarIcon = true,
            ),
            locale = java.util.Locale.SIMPLIFIED_CHINESE,
        )
        standby.showNotification(
            payload = firstPayload,
            mainIcon = ColorDrawable(Color.BLUE),
            badgeIcon = ColorDrawable(Color.GREEN),
        )
        val timeline = StandbyNotificationPolicy.buildTimeline(supportsStageTwo = true)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(timeline.stageTwoHoldStartMs + 200L))

        val canvas = standby.root.notificationLayer.notificationCanvas
        assertEquals(StandbyNotificationPhase.STAGE_TWO_HOLD, standby.currentNotificationFrameForTest.phase)
        assertEquals(View.VISIBLE, canvas.stageTwoContentGroup.visibility)
        assertTrue(canvas.stageTwoContentGroup.alpha > 0.9f)
        assertTrue(canvas.stageTwoMetaView.alpha > 0.9f)
        assertTrue(canvas.stageTwoHeadlineView.alpha > 0.9f)
        assertTrue(canvas.stageTwoBodyView.alpha > 0.9f)
        assertEquals(View.VISIBLE, canvas.appBadgeView.visibility)
        assertEquals(
            StandbyNotificationPolicy.STAGE_TWO_SCRIM_ALPHA,
            standby.root.notificationLayer.scrimView.alpha,
            0.02f,
        )

        // 连发第二条通知：保留已模糊暗化的底层，不闪回 blur=0。
        val secondPayload = StandbyNotificationPolicy.buildPayload(
            mode = RootConstants.STANDBY_NOTIFICATION_MODE_CONTENT,
            candidate = StandbyNotificationCandidate(
                key = "msg-2",
                packageName = "com.tencent.mm",
                appName = "微信",
                title = "好友 B",
                text = "第二条消息",
                isMessagingStyle = true,
                hasAvatarIcon = true,
            ),
            locale = java.util.Locale.SIMPLIFIED_CHINESE,
        )
        standby.showNotification(
            payload = secondPayload,
            mainIcon = ColorDrawable(Color.RED),
            badgeIcon = ColorDrawable(Color.GREEN),
        )
        assertTrue(standby.currentNotificationFrameForTest.blurFraction > 0.95f)
        assertTrue(standby.lastAppliedNotificationBlurPxForTest > 0f)
        assertEquals("好友 B", canvas.stageOneTitleView.text.toString())
        assertEquals(StandbyNotificationPhase.STAGE_ONE_ENTER, standby.currentNotificationFrameForTest.phase)
    }

    @Test
    fun `standby notification cancels immediately without residual blur on animateExit, release, and direct unlock`() {
        val payload = StandbyNotificationPolicy.buildPayload(
            mode = RootConstants.STANDBY_NOTIFICATION_MODE_CONTENT,
            candidate = StandbyNotificationCandidate(
                key = "exit-1",
                packageName = "com.tencent.mm",
                appName = "微信",
                title = "测试",
                text = "正文",
            ),
            locale = java.util.Locale.SIMPLIFIED_CHINESE,
        )

        // 1. animateExit 立即同步中断并清理模糊、景深缩放与冻结态。
        val (standbyExit, _) = bindShownStandbyForNotificationTest()
        standbyExit.showNotification(payload, mainIcon = ColorDrawable(Color.CYAN), badgeIcon = null)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(StandbyNotificationPolicy.ENTER_DURATION_MS + 100L))
        assertTrue(standbyExit.isMorphBlurAppliedForTest)
        assertEquals(1f, standbyExit.root.morphFrame.scaleX, 0.001f)
        assertEquals(StandbyNotificationPolicy.UNDERLAY_MIN_SCALE, standbyExit.contentUnderlayLayer.scaleX, 0.001f)
        assertEquals(StandbyNotificationPolicy.UNDERLAY_MIN_SCALE, standbyExit.root.heroCoverLayer.scaleX, 0.001f)
        val exitCanvas = standbyExit.root.notificationLayer.notificationCanvas
        standbyExit.animateExit(onFinished = {})
        assertFalse(standbyExit.isNotificationActiveForTest)
        assertEquals(View.GONE, standbyExit.root.notificationLayer.visibility)
        assertFalse(standbyExit.isMorphBlurAppliedForTest)
        assertFalse(standbyExit.isHeroBlurAppliedForTest)
        assertFalse(exitCanvas.isIconBlurAppliedForTest)
        assertFalse(exitCanvas.isStageOneTextBlurAppliedForTest)
        assertFalse(exitCanvas.isStageTwoContentBlurAppliedForTest)
        assertFalse(standbyExit.flowBackground.isNotificationFrozenForTest)
        assertEquals(1f, standbyExit.contentUnderlayLayer.scaleX, 0.001f)
        assertEquals(1f, standbyExit.contentUnderlayLayer.scaleY, 0.001f)
        assertEquals(1f, standbyExit.root.heroCoverLayer.scaleX, 0.001f)
        assertEquals(1f, standbyExit.root.heroCoverLayer.scaleY, 0.001f)
        NotificationMediaAodLyricHooker.releaseAll()

        // 2. release() 立即清理（含前景退场移焦与景深缩放）。
        val (standbyRelease, _) = bindShownStandbyForNotificationTest()
        standbyRelease.showNotification(payload, mainIcon = ColorDrawable(Color.CYAN), badgeIcon = null)
        val releaseTimeline = StandbyNotificationPolicy.buildTimeline(supportsStageTwo = true)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(releaseTimeline.exitStartMs + 260L))
        assertTrue(standbyRelease.isMorphBlurAppliedForTest)
        assertEquals(1f, standbyRelease.root.morphFrame.scaleX, 0.001f)
        assertTrue(standbyRelease.contentUnderlayLayer.scaleX < 1f)
        assertTrue(standbyRelease.root.heroCoverLayer.scaleX < 1f)
        val releaseCanvas = standbyRelease.root.notificationLayer.notificationCanvas
        assertTrue(releaseCanvas.isIconBlurAppliedForTest)
        assertTrue(releaseCanvas.isStageTwoContentBlurAppliedForTest)
        standbyRelease.release()
        assertFalse(standbyRelease.isNotificationActiveForTest)
        assertFalse(standbyRelease.isMorphBlurAppliedForTest)
        assertFalse(standbyRelease.isHeroBlurAppliedForTest)
        assertFalse(releaseCanvas.isIconBlurAppliedForTest)
        assertFalse(releaseCanvas.isStageOneTextBlurAppliedForTest)
        assertFalse(releaseCanvas.isStageTwoContentBlurAppliedForTest)
        assertFalse(standbyRelease.flowBackground.isNotificationFrozenForTest)
        assertEquals(1f, standbyRelease.root.morphFrame.scaleX, 0.001f)
        assertEquals(1f, standbyRelease.contentUnderlayLayer.scaleX, 0.001f)
        assertEquals(1f, standbyRelease.contentUnderlayLayer.scaleY, 0.001f)
        assertEquals(1f, standbyRelease.root.heroCoverLayer.scaleX, 0.001f)
        assertEquals(1f, standbyRelease.root.heroCoverLayer.scaleY, 0.001f)
        NotificationMediaAodLyricHooker.releaseAll()

        // 3. 指纹直进解锁立即硬撤除并清零通知覆盖层与景深缩放。
        val (standbyUnlock, _) = bindShownStandbyForNotificationTest()
        standbyUnlock.showNotification(payload, mainIcon = ColorDrawable(Color.CYAN), badgeIcon = null)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(StandbyNotificationPolicy.ENTER_DURATION_MS + 100L))
        assertTrue(standbyUnlock.isNotificationActiveForTest)
        assertEquals(1f, standbyUnlock.root.morphFrame.scaleX, 0.001f)
        assertEquals(StandbyNotificationPolicy.UNDERLAY_MIN_SCALE, standbyUnlock.contentUnderlayLayer.scaleX, 0.001f)
        assertEquals(StandbyNotificationPolicy.UNDERLAY_MIN_SCALE, standbyUnlock.root.heroCoverLayer.scaleX, 0.001f)
        val unlockCanvas = standbyUnlock.root.notificationLayer.notificationCanvas
        NotificationMediaAodLyricHooker.onDirectUnlockDetected("biometric")
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(standbyUnlock.isNotificationActiveForTest)
        assertFalse(standbyUnlock.isMorphBlurAppliedForTest)
        assertFalse(standbyUnlock.isHeroBlurAppliedForTest)
        assertFalse(unlockCanvas.isIconBlurAppliedForTest)
        assertFalse(unlockCanvas.isStageOneTextBlurAppliedForTest)
        assertFalse(unlockCanvas.isStageTwoContentBlurAppliedForTest)
        assertEquals(1f, standbyUnlock.root.morphFrame.scaleX, 0.001f)
        assertEquals(1f, standbyUnlock.contentUnderlayLayer.scaleX, 0.001f)
        assertEquals(1f, standbyUnlock.contentUnderlayLayer.scaleY, 0.001f)
        assertEquals(1f, standbyUnlock.root.heroCoverLayer.scaleX, 0.001f)
        assertEquals(1f, standbyUnlock.root.heroCoverLayer.scaleY, 0.001f)

        // 4. cancelNotification() 同步中断并归位全部景深缩放与模糊。
        val (standbyCancel, _) = bindShownStandbyForNotificationTest()
        standbyCancel.showNotification(payload, mainIcon = ColorDrawable(Color.CYAN), badgeIcon = null)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(StandbyNotificationPolicy.ENTER_DURATION_MS + 100L))
        assertEquals(1f, standbyCancel.root.morphFrame.scaleX, 0.001f)
        assertEquals(StandbyNotificationPolicy.UNDERLAY_MIN_SCALE, standbyCancel.contentUnderlayLayer.scaleX, 0.001f)
        assertEquals(StandbyNotificationPolicy.UNDERLAY_MIN_SCALE, standbyCancel.root.heroCoverLayer.scaleX, 0.001f)
        standbyCancel.cancelNotification()
        assertFalse(standbyCancel.isNotificationActiveForTest)
        assertFalse(standbyCancel.isMorphBlurAppliedForTest)
        assertFalse(standbyCancel.isHeroBlurAppliedForTest)
        assertEquals(0f, standbyCancel.lastAppliedNotificationBlurPxForTest, 0.001f)
        assertEquals(1f, standbyCancel.root.morphFrame.scaleX, 0.001f)
        assertEquals(1f, standbyCancel.contentUnderlayLayer.scaleX, 0.001f)
        assertEquals(1f, standbyCancel.contentUnderlayLayer.scaleY, 0.001f)
        assertEquals(1f, standbyCancel.root.heroCoverLayer.scaleX, 0.001f)
        assertEquals(1f, standbyCancel.root.heroCoverLayer.scaleY, 0.001f)
        NotificationMediaAodLyricHooker.releaseAll()
    }

    @Test
    fun `dispatchStandbyNotification enforces readiness, strict whitelist, and privacy stripping`() {
        val (standby, _) = bindShownStandbyForNotificationTest(
            notificationMode = RootConstants.STANDBY_NOTIFICATION_MODE_ICON_AND_APP,
        )
        prefs.edit().putBoolean(RootConstants.KEY_HOOK_ENABLE_AOD_LYRICS, true).commit()
        assertTrue(NotificationMediaAodLyricHooker.isStandbyNotificationReady())

        val notification = Notification.Builder(activity, "msg")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("绝密发件人")
            .setContentText("绝密验证码 8899")
            .build()
        val sbnUnlisted = StatusBarNotification(
            "com.unlisted.app",
            "com.unlisted.app",
            1,
            null,
            10001,
            0,
            0,
            notification,
            Process.myUserHandle(),
            1000L,
        )
        // 空白名单拦截一切应用。
        NotificationMediaAodLyricHooker.dispatchStandbyNotification(sbnUnlisted, null)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(standby.isNotificationActiveForTest)

        // own package 被拦截（即使放进白名单也过滤）。
        prefs.edit().putStringSet(
            RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NOTIFICATION_APP_WHITELIST,
            setOf(StandbyNotificationPolicy.MODULE_PACKAGE_NAME, "com.example.chat"),
        ).commit()
        val sbnOwn = StatusBarNotification(
            StandbyNotificationPolicy.MODULE_PACKAGE_NAME,
            StandbyNotificationPolicy.MODULE_PACKAGE_NAME,
            2,
            null,
            10002,
            0,
            0,
            notification,
            Process.myUserHandle(),
            2000L,
        )
        val sbnThirdParty = StatusBarNotification(
            "com.example.chat",
            "com.example.chat",
            3,
            null,
            10003,
            0,
            0,
            notification,
            Process.myUserHandle(),
            3000L,
        )
        NotificationMediaAodLyricHooker.dispatchStandbyNotification(sbnOwn, null)
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(standby.isNotificationActiveForTest)

        // 显式触发 GC，回归验证已注册的 Standby 控制器状态不会因弱引用键失活而被回收。
        System.gc()
        val listener = object : NotificationListenerService() {}
        assertNull(listener.baseContext)
        StandbyNotificationHooker.onLockSessionStarted(activity)
        try {
            StandbyNotificationHooker.handlePostedNotification(
                listener, sbnThirdParty, null, null,
                alertReady = NotificationMediaAodLyricHooker.isStandbyNotificationReady(),
                sessionActive = true, iconsReady = false,
            )
        } finally {
            StandbyNotificationHooker.onLockSessionEnded()
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(standby.isNotificationActiveForTest)
        val shownPayload = standby.currentNotificationPayloadForTest!!
        assertEquals("com.example.chat", shownPayload.packageName)
        assertEquals("", shownPayload.shortSubtitle)
        assertEquals("", shownPayload.bodyText)
        assertFalse(shownPayload.supportsStageTwo)
    }

    @Test
    fun `standby notification hooker matches HyperOS MiuiNotificationListener and NotifCollection postNotification targets`() {
        val fakeMiuiListenerClass = object {
            @Suppress("UNUSED_PARAMETER")
            fun onNotificationPosted(
                sbn: StatusBarNotification,
                rankingMap: NotificationListenerService.RankingMap,
            ) = Unit
        }.javaClass
        val fakeNotifCollectionClass = object {
            @Suppress("UNUSED_PARAMETER")
            fun postNotification(
                ranking: NotificationListenerService.Ranking,
                sbn: StatusBarNotification,
            ) = Unit
        }.javaClass

        // 同时存在 MiuiNotificationListener 与 NotifCollection 时优先命中 MiuiNotificationListener#onNotificationPosted。
        val hyperOsClassLoader = object : ClassLoader(javaClass.classLoader) {
            override fun loadClass(name: String, resolve: Boolean): Class<*> = when (name) {
                StandbyNotificationHooker.MIUI_NOTIFICATION_LISTENER_CLASS -> fakeMiuiListenerClass
                StandbyNotificationHooker.NOTIF_COLLECTION_CLASS -> fakeNotifCollectionClass
                else -> super.loadClass(name, resolve)
            }
        }
        val preferred = StandbyNotificationHooker.resolveOnNotificationPostedMethod(hyperOsClassLoader)
        assertNotNull(preferred)
        assertEquals("onNotificationPosted", preferred!!.name)
        assertEquals(StatusBarNotification::class.java, preferred.parameterTypes[0])
        assertEquals(NotificationListenerService.RankingMap::class.java, preferred.parameterTypes[1])

        // 仅存在 NotifCollection#postNotification(Ranking, StatusBarNotification) 时正确回落命中。
        val fallbackClassLoader = object : ClassLoader(javaClass.classLoader) {
            override fun loadClass(name: String, resolve: Boolean): Class<*> = when (name) {
                StandbyNotificationHooker.MIUI_NOTIFICATION_LISTENER_CLASS,
                StandbyNotificationHooker.NOTIFICATION_LISTENER_CLASS -> throw ClassNotFoundException(name)
                StandbyNotificationHooker.NOTIF_COLLECTION_CLASS -> fakeNotifCollectionClass
                else -> super.loadClass(name, resolve)
            }
        }
        val fallback = StandbyNotificationHooker.resolveOnNotificationPostedMethod(fallbackClassLoader)
        assertNotNull(fallback)
        assertEquals("postNotification", fallback!!.name)
        assertEquals(NotificationListenerService.Ranking::class.java, fallback.parameterTypes[0])
        assertEquals(StatusBarNotification::class.java, fallback.parameterTypes[1])
    }

    @Test
    fun `standby full-height fade style activates by mode and cached animated cover and lays out flush square`() {
        val appleProvider = com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
            .OFFICIAL_PROVIDER_PACKAGE_PREFIX + "applemusic"
        val applePkg = com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
            .APPLE_MUSIC_PACKAGE_NAME
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            LyriconDataBridge.updateSong(
                Song(
                    id = "anim-song-1",
                    name = "Animated Song",
                    artist = "Artist",
                    lyrics = listOf(RichLyricLine(begin = 0L, end = 10_000L, text = "Line 1")),
                ),
            )
            com.juren233.hyperlyricsenhanced.common.media.StandbyAnimatedArtworkCache.clearPlayers(setOf(applePkg))

            fun bindWithMode(mode: Int, playing: Boolean = true) {
                val style = lockScreenAodTextStyle(prefs).copy(
                    lockScreenStyle = RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
                    standbyAnimatedCoverMode = mode,
                )
                val timeline = LyriconDataBridge.timelineSnapshot()
                standby.bind(
                    title = "Animated Song",
                    artist = "Artist",
                    packageName = applePkg,
                    artworkIcon = null,
                    fallbackAlbumDrawable = testCoverDrawable(Color.BLUE),
                    timeline = timeline,
                    preparedLines = emptyList(),
                    activeIndex = -1,
                    style = style,
                    simplifyTraditional = false,
                    removeCjkSpaces = false,
                    playing = playing,
                    aodActive = true,
                    mainTypeface = null,
                    secondaryTypeface = null,
                )
                rootContainer.measure(
                    View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
                )
                rootContainer.layout(0, 0, 1080, 2400)
            }

            // Mode ON without animated cover -> classic rounded square
            bindWithMode(RootConstants.AOD_STANDBY_ANIMATED_COVER_ON)
            assertFalse(standby.isFullHeightCoverActiveForTest)
            assertEquals(0f, standby.coverFadeFractionForTest, 0.001f)
            assertEquals(0f, standby.fullHeightCoverFractionForTest, 0.001f)
            val standardCardHeight = standby.coverCard.height

            // Mode ALWAYS without animated cover -> smoothly transitions over FULL_HEIGHT_STYLE_TRANSITION_DURATION_MS
            bindWithMode(RootConstants.AOD_STANDBY_ANIMATED_COVER_ALWAYS)
            assertTrue(standby.isFullHeightCoverActiveForTest)
            assertTrue(standby.isFullHeightStyleAnimatingForTest)

            shadowOf(Looper.getMainLooper()).idleFor(
                Duration.ofMillis(StandbyAodPolicy.FULL_HEIGHT_STYLE_TRANSITION_DURATION_MS / 3L),
            )
            rootContainer.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            rootContainer.layout(0, 0, 1080, 2400)
            val midFraction = standby.fullHeightCoverFractionForTest
            assertTrue("过渡中进度应在 (0, 1) 之间: $midFraction", midFraction > 0.05f && midFraction < 0.99f)
            assertTrue(
                "过渡中封面尺寸应连续增大 (${standby.coverCard.height} vs $standardCardHeight..1080)",
                standby.coverCard.height > standardCardHeight && standby.coverCard.height < 1080,
            )

            shadowOf(Looper.getMainLooper()).idleFor(
                Duration.ofMillis(StandbyAodPolicy.FULL_HEIGHT_STYLE_TRANSITION_DURATION_MS + 300L),
            )
            rootContainer.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            rootContainer.layout(0, 0, 1080, 2400)
            assertEquals(1f, standby.fullHeightCoverFractionForTest, 0.001f)
            assertEquals(1f, standby.coverFadeFractionForTest, 0.001f)
            assertEquals(0, standby.coverCard.left)
            assertEquals(0, standby.coverCard.top)
            assertEquals(1080, standby.coverCard.height)
            val expectedSquareMetrics = StandbyAodPolicy.resolveLayoutMetrics(
                canvasWidth = 2400f,
                canvasHeight = 1080f,
                cutoutLeft = standby.root.landscapeCutoutInsets.left.toFloat(),
                cutoutRight = standby.root.landscapeCutoutInsets.right.toFloat(),
                density = activity.resources.displayMetrics.density,
                fullHeightCover = true,
                coverAspectRatio = 1f,
            )
            assertEquals(kotlin.math.round(expectedSquareMetrics.coverWidth).toInt(), standby.coverCard.width)
            assertEquals(kotlin.math.round(expectedSquareMetrics.coverCoreLeftOffset).toInt(), standby.staticCoverContainer.left)
            assertEquals(kotlin.math.round(expectedSquareMetrics.coverCoreWidth).toInt(), standby.staticCoverContainer.width)
            assertEquals(0, standby.staticCoverContainer.left)
            assertEquals(0f, standby.coverCard.elevation, 0.001f)
            assertEquals(View.LAYER_TYPE_NONE, standby.coverCard.layerType)
            val fadeCard = standby.coverCard as StandbyCoverFadeFrameLayout
            assertTrue(
                "硬件渐进模糊 RenderEffect 应成功挂载",
                standby.isProgressiveRenderEffectAttachedForTest,
            )
            assertFalse(
                "硬件加速路径挂载 RenderEffect 后禁止再走 software saveLayer+DST_IN，防止 alpha²",
                fadeCard.shouldDrawSoftwareFadeMask(isHardwareAccelerated = true),
            )

            // Back to OFF -> smooth return to rounded square
            bindWithMode(RootConstants.AOD_STANDBY_ANIMATED_COVER_OFF)
            shadowOf(Looper.getMainLooper()).idleFor(
                Duration.ofMillis(StandbyAodPolicy.FULL_HEIGHT_STYLE_TRANSITION_DURATION_MS + 300L),
            )
            assertFalse(standby.isFullHeightCoverActiveForTest)
            assertEquals(0f, standby.fullHeightCoverFractionForTest, 0.001f)
            assertFalse(standby.isProgressiveRenderEffectAttachedForTest)

            // Mode ON with animated cover cached -> smooth full-height + TextureView stays alpha=1f below staticCoverContainer
            val frame = com.juren233.hyperlyricsenhanced.provider.OfficialProviderControlProtocol
                .decodeAnimatedArtwork(
                    com.juren233.hyperlyricsenhanced.provider.OfficialProviderControlProtocol
                        .encodeAnimatedArtwork(
                            currentId = "anim-song-1",
                            currentTitle = "Animated Song",
                            currentArtist = "Artist",
                            albumId = "alb-1",
                            videoUrl = "https://127.0.0.1/mock.m3u8",
                            aspectRatio = 1f,
                        ),
                )!!
            com.juren233.hyperlyricsenhanced.common.media.StandbyAnimatedArtworkCache.accept(
                providerPackageName = appleProvider,
                playerPackageName = applePkg,
                frame = frame,
            )
            bindWithMode(RootConstants.AOD_STANDBY_ANIMATED_COVER_ON)
            shadowOf(Looper.getMainLooper()).idleFor(
                Duration.ofMillis(StandbyAodPolicy.FULL_HEIGHT_STYLE_TRANSITION_DURATION_MS + 300L),
            )
            rootContainer.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            rootContainer.layout(0, 0, 1080, 2400)
            assertTrue(standby.isFullHeightCoverActiveForTest)
            assertEquals(1f, standby.coverFadeFractionForTest, 0.001f)
            assertEquals(View.VISIBLE, standby.textureViewVisibilityForTest)
            assertEquals(kotlin.math.round(expectedSquareMetrics.coverCoreLeftOffset).toInt(), standby.coverTextureView?.left)
            assertEquals(kotlin.math.round(expectedSquareMetrics.coverCoreWidth).toInt(), standby.coverTextureView?.width)
            assertEquals(1f, standby.coverTextureView?.alpha ?: -1f, 0.001f)
            assertEquals(1f, standby.staticCoverAlphaForTest, 0.001f)

            // Verify TextureView sits below staticCoverContainer in effectHost child Z-order, and coverCard owns no RenderEffect
            val cardGroup = standby.coverCard as android.view.ViewGroup
            val fadeLayout = standby.coverCard as StandbyCoverFadeFrameLayout
            val effectHost = fadeLayout.effectHostForTest
            assertEquals(0, cardGroup.indexOfChild(effectHost))
            assertFalse(fadeLayout.ownRenderEffectAttachedForTest)
            val texIndex = effectHost.indexOfChild(standby.coverTextureView)
            val staticIndex = effectHost.indexOfChild(standby.staticCoverContainer)
            assertTrue("TextureView ($texIndex) 应位于 staticCoverContainer ($staticIndex) 下方", texIndex in 0 until staticIndex)

            // 切换为 3:4 竖屏动态封面：总宽度与右栏位置完全不变，仅核心画面区（staticCoverContainer & TextureView）收至 0.86H
            val widthBeforeTall = standby.coverCard.width
            val rightPanelLeftBeforeTall = standby.rightPanel.left
            val tallFrame = com.juren233.hyperlyricsenhanced.provider.OfficialProviderControlProtocol
                .decodeAnimatedArtwork(
                    com.juren233.hyperlyricsenhanced.provider.OfficialProviderControlProtocol
                        .encodeAnimatedArtwork(
                            currentId = "anim-song-1",
                            currentTitle = "Animated Song",
                            currentArtist = "Artist",
                            albumId = "alb-1-tall",
                            videoUrl = "https://127.0.0.1/mock_tall.m3u8",
                            aspectRatio = 0.75f,
                        ),
                )!!
            com.juren233.hyperlyricsenhanced.common.media.StandbyAnimatedArtworkCache.accept(
                providerPackageName = appleProvider,
                playerPackageName = applePkg,
                frame = tallFrame,
            )
            bindWithMode(RootConstants.AOD_STANDBY_ANIMATED_COVER_ON)
            shadowOf(Looper.getMainLooper()).idleFor(
                Duration.ofMillis(StandbyAodPolicy.FULL_HEIGHT_STYLE_TRANSITION_DURATION_MS + 300L),
            )
            rootContainer.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            rootContainer.layout(0, 0, 1080, 2400)
            val expectedTallCore = kotlin.math.round(1080f * StandbyAodPolicy.FULL_HEIGHT_TALL_CORE_WIDTH_HEIGHT_RATIO).toInt()
            assertEquals(widthBeforeTall, standby.coverCard.width)
            assertEquals(rightPanelLeftBeforeTall, standby.rightPanel.left)
            assertEquals(expectedTallCore, standby.staticCoverContainer.width)
            assertEquals(expectedTallCore, standby.coverTextureView?.width)

            // Pause & exit leave no leaked state or active exit crash
            bindWithMode(RootConstants.AOD_STANDBY_ANIMATED_COVER_ON, playing = false)
            assertTrue(standby.isFullHeightCoverActiveForTest)
        } finally {
            com.juren233.hyperlyricsenhanced.common.media.StandbyAnimatedArtworkCache.clearPlayers(setOf(applePkg))
            standby.release()
        }
    }

    @Test
    fun `animated cover player keeps textureView opaque on start and retries fetch after stopAndResetSurfaceState`() {
        val textureView = android.view.TextureView(activity)
        val staticContainer = FrameLayout(activity)
        val player = StandbyAnimatedCoverPlayer(
            context = activity,
            textureView = textureView,
            staticCoverContainer = staticContainer,
        )
        try {
            val art = com.juren233.hyperlyricsenhanced.common.media.StandbyAnimatedArtwork(
                currentId = "song-retry",
                currentTitle = "Retry Song",
                currentArtist = "Artist",
                albumId = "alb-retry",
                videoUrl = "https://127.0.0.1:1/never-reachable.m3u8",
                previewImageUrl = "",
                aspectRatio = 1f,
            )
            player.update(art, playbackActive = true, targetSidePx = 720)
            assertEquals(View.VISIBLE, textureView.visibility)
            assertEquals(1f, textureView.alpha, 0.001f)
            assertEquals(1f, staticContainer.alpha, 0.001f)
            assertTrue("首次拉流请求应已发起", player.hasActiveRequestForTest)

            // 模拟 StandBy 隐藏 / 视图 detach 取消在途请求
            player.stopAndResetSurfaceState()
            assertEquals(View.GONE, textureView.visibility)
            assertEquals(1f, staticContainer.alpha, 0.001f)
            assertFalse(player.hasActiveRequestForTest)
            assertFalse(player.hasActiveSourceForTest)

            // 同曲目重新进入活跃播放，必须重新触发拉流（不再因 !urlChanged 永久卡死）
            player.update(art, playbackActive = true, targetSidePx = 720)
            assertEquals(View.VISIBLE, textureView.visibility)
            assertEquals(1f, textureView.alpha, 0.001f)
            assertTrue("取消后同曲目重新 update 必须重启拉流请求", player.hasActiveRequestForTest)
        } finally {
            player.release()
        }
    }

    @Test
    fun `animated cover player uses MediaDataSource falls back to RemoteUrl on sync prepareAsync failure and locks failedTrackUrl`() {
        val textureView = android.view.TextureView(activity)
        val staticContainer = FrameLayout(activity)
        val videoUrl = "https://127.0.0.1/selinux-repro.m3u8"
        val seeded = StandbyAnimatedCoverRepository.seedCachedFileForTest(
            context = activity,
            videoUrl = videoUrl,
            targetSidePx = 720,
            payload = ByteArray(1024) { 0x5A },
        )
        assertNotNull(seeded)

        var dataSourceBindings = 0
        var urlBindings = 0
        var prepareCalls = 0
        var dsBeforeSurface = false
        val player = StandbyAnimatedCoverPlayer(
            context = activity,
            textureView = textureView,
            staticCoverContainer = staticContainer,
            playerFactory = {
                object : StandbyVideoPlayerHandle {
                    private var boundDataSource = false
                    override val videoWidth: Int = 720
                    override val videoHeight: Int = 720
                    override val isPlaying: Boolean = false

                    override fun setDataSource(dataSource: android.media.MediaDataSource) {
                        assertTrue(dataSource is FileChannelMediaDataSource)
                        dataSourceBindings++
                        boundDataSource = true
                    }

                    override fun setDataSource(path: String) {
                        assertEquals(videoUrl, path)
                        urlBindings++
                        boundDataSource = true
                    }

                    override fun setSurface(surface: android.view.Surface?) {
                        if (surface != null && boundDataSource) {
                            dsBeforeSurface = true
                        }
                    }

                    override fun setLooping(looping: Boolean) = Unit
                    override fun setVolume(left: Float, right: Float) = Unit
                    override fun setOnVideoSizeChangedListener(listener: (Int, Int) -> Unit) = Unit
                    override fun setOnInfoListener(listener: (Int) -> Boolean) = Unit
                    override fun setOnCompletionListener(listener: () -> Unit) = Unit
                    override fun setOnPreparedListener(listener: () -> Unit) = Unit
                    override fun setOnErrorListener(listener: (Int, Int) -> Boolean) = Unit
                    override fun start() = Unit
                    override fun pause() = Unit
                    override fun seekToStart() = Unit
                    override fun reset() = Unit
                    override fun release() = Unit

                    override fun prepareAsync() {
                        prepareCalls++
                        throw IllegalStateException("Prepare Async failed.: status=0x80000000")
                    }
                }
            },
        )
        try {
            textureView.surfaceTextureListener!!.onSurfaceTextureAvailable(
                android.graphics.SurfaceTexture(0),
                720,
                720,
            )
            val art = com.juren233.hyperlyricsenhanced.common.media.StandbyAnimatedArtwork(
                currentId = "song-fallback",
                currentTitle = "Fallback Song",
                currentArtist = "Artist",
                albumId = "alb-fallback",
                videoUrl = videoUrl,
                previewImageUrl = "",
                aspectRatio = 1f,
            )
            player.update(art, playbackActive = true, targetSidePx = 720)
            assertTrue("等待动态封面缓存解析完成", StandbyAnimatedCoverRepository.awaitIdleForTest())
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))

            assertEquals("本地缓存应通过 FileChannelMediaDataSource 供数", 1, dataSourceBindings)
            assertTrue("状态机顺序必须先 setDataSource 再 setSurface", dsBeforeSurface)
            assertEquals("LocalFile prepareAsync 同步抛错后应立即回退 RemoteUrl 重试一次", 1, urlBindings)
            assertEquals(2, prepareCalls)
            assertEquals(videoUrl, player.failedTrackUrlForTest)
            assertEquals(1f, staticContainer.alpha, 0.001f)
            assertEquals(View.GONE, textureView.visibility)

            // 同曲目后续高频 update 不得再反复创建失败 MediaPlayer 空转
            repeat(3) {
                player.update(art, playbackActive = true, targetSidePx = 720)
            }
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals("同曲目全失败锁定后不得空转重建播放器", 2, prepareCalls)

            // 切到下一首歌后重置 failedTrackUrl 锁定
            val nextArt = art.copy(currentId = "song-next", videoUrl = "https://127.0.0.1/next-song.m3u8")
            player.update(nextArt, playbackActive = true, targetSidePx = 720)
            assertNull(player.failedTrackUrlForTest)
        } finally {
            StandbyAnimatedCoverRepository.invalidateCachedFile(activity, videoUrl, 720)
            player.release()
        }
    }

    @Test
    fun `animated cover fadeToStaticForExit crossfades to static before exit morph and coverCard avoids layerTypeHardware during morph`() {
        val textureView = android.view.TextureView(activity)
        val staticContainer = FrameLayout(activity)
        var onInfoListener: ((Int) -> Boolean)? = null
        var onPreparedListener: (() -> Unit)? = null
        var releaseCalls = 0
        val player = StandbyAnimatedCoverPlayer(
            context = activity,
            textureView = textureView,
            staticCoverContainer = staticContainer,
            playerFactory = {
                object : StandbyVideoPlayerHandle {
                    override val videoWidth: Int = 810
                    override val videoHeight: Int = 1080
                    override val isPlaying: Boolean = true
                    override fun setDataSource(dataSource: android.media.MediaDataSource) = Unit
                    override fun setDataSource(path: String) = Unit
                    override fun setSurface(surface: android.view.Surface?) = Unit
                    override fun setLooping(looping: Boolean) = Unit
                    override fun setVolume(left: Float, right: Float) = Unit
                    override fun setOnVideoSizeChangedListener(listener: (Int, Int) -> Unit) = Unit
                    override fun setOnInfoListener(listener: (Int) -> Boolean) {
                        onInfoListener = listener
                    }
                    override fun setOnCompletionListener(listener: () -> Unit) = Unit
                    override fun setOnPreparedListener(listener: () -> Unit) {
                        onPreparedListener = listener
                    }
                    override fun setOnErrorListener(listener: (Int, Int) -> Boolean) = Unit
                    override fun start() = Unit
                    override fun pause() = Unit
                    override fun seekToStart() = Unit
                    override fun reset() = Unit
                    override fun release() {
                        releaseCalls++
                    }
                    override fun prepareAsync() {
                        onPreparedListener?.invoke()
                        onInfoListener?.invoke(android.media.MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START)
                    }
                }
            },
        )
        try {
            val videoUrl = "https://127.0.0.1/pause-exit-test.m3u8"
            StandbyAnimatedCoverRepository.seedCachedFileForTest(
                context = activity,
                videoUrl = videoUrl,
                targetSidePx = 720,
                payload = ByteArray(512) { 0x11 },
            )
            textureView.surfaceTextureListener!!.onSurfaceTextureAvailable(
                android.graphics.SurfaceTexture(0),
                720,
                720,
            )
            val art = com.juren233.hyperlyricsenhanced.common.media.StandbyAnimatedArtwork(
                currentId = "song-exit-frame",
                currentTitle = "Exit Frame Song",
                currentArtist = "Artist",
                albumId = "alb-exit",
                videoUrl = videoUrl,
                previewImageUrl = "",
                aspectRatio = 0.75f,
            )
            player.update(art, playbackActive = true, targetSidePx = 720)
            assertTrue("等待动态封面缓存解析完成", StandbyAnimatedCoverRepository.awaitIdleForTest())
            shadowOf(Looper.getMainLooper()).idleFor(
                Duration.ofMillis(StandbyAodPolicy.ANIMATED_COVER_CROSSFADE_DURATION_MS + 100L),
            )
            assertEquals(View.VISIBLE, textureView.visibility)
            assertEquals(0f, staticContainer.alpha, 0.001f)

            // 退场前置：先从动态平滑淡回静态封面（280ms），淡回完成前不得释放播放器或触发退场变形回调
            var staticReadyCount = 0
            player.fadeToStaticForExit { staticReadyCount++ }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            assertEquals("淡回静态中途不应提前触发退场变形", 0, staticReadyCount)
            assertEquals(0, releaseCalls)
            assertEquals(View.VISIBLE, textureView.visibility)

            // 淡回完成后：静态封面恢复不透明、释放播放器并隐藏 TextureView，随后触发退场变形回调
            shadowOf(Looper.getMainLooper()).idleFor(
                Duration.ofMillis(StandbyAodPolicy.ANIMATED_COVER_CROSSFADE_DURATION_MS + 60L),
            )
            assertEquals(1, staticReadyCount)
            assertEquals(1, releaseCalls)
            assertEquals(View.GONE, textureView.visibility)
            assertEquals(1f, staticContainer.alpha, 0.001f)

            // 纯静态状态下再次调用应同步立即回调，不引入额外延迟
            var immediateReady = 0
            player.fadeToStaticForExit { immediateReady++ }
            assertEquals(1, immediateReady)
        } finally {
            StandbyAnimatedCoverRepository.invalidateCachedFile(activity, "https://127.0.0.1/pause-exit-test.m3u8", 720)
            player.release()
        }

        // 同时验证 StandbyOverlay 退场前等待动态淡回静态后再缩回、中途反向取消安全，且 morph 期间 coverCard 不挂 LAYER_TYPE_HARDWARE
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            LyriconDataBridge.updateSong(
                Song(
                    id = "morph-layer-song",
                    name = "Morph Song",
                    artist = "Artist",
                    lyrics = listOf(RichLyricLine(begin = 0L, end = 5_000L, text = "Line")),
                ),
            )
            standby.bind(
                title = "Morph Song",
                artist = "Artist",
                packageName = "com.example.player",
                artworkIcon = null,
                fallbackAlbumDrawable = ColorDrawable(Color.DKGRAY),
                timeline = LyriconDataBridge.timelineSnapshot(),
                preparedLines = emptyList(),
                activeIndex = -1,
                style = lockScreenAodTextStyle(prefs).copy(
                    lockScreenStyle = RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
                    standbyAnimatedCoverMode = RootConstants.AOD_STANDBY_ANIMATED_COVER_ALWAYS,
                ),
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            rootContainer.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            rootContainer.layout(0, 0, 1080, 2400)
            standby.animateEnter()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(120))
            assertEquals(View.LAYER_TYPE_NONE, standby.coverCard.layerType)

            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(900))
            assertEquals(View.LAYER_TYPE_NONE, standby.coverCard.layerType)
            assertEquals(1f, standby.morphProgressForTest, 0.001f)

            // 模拟动态封面已呈现（staticCoverContainer.alpha=0f）：触发退场应先淡回静态再开始缩回
            standby.coverTextureView?.visibility = View.VISIBLE
            standby.staticCoverContainer.alpha = 0f
            var exitFinished = 0
            standby.animateExit { exitFinished++ }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            assertEquals("动态淡回静态阶段期间应暂缓退场变形", 1f, standby.morphProgressForTest, 0.001f)
            assertEquals(0, exitFinished)

            // 半途反向取消退场：不得触发退场变形与 onFinished
            standby.cancelExitAndAnimateEnter()
            shadowOf(Looper.getMainLooper()).idleFor(
                Duration.ofMillis(StandbyAodPolicy.ANIMATED_COVER_CROSSFADE_DURATION_MS + 100L),
            )
            assertEquals(0, exitFinished)
            assertEquals(1f, standby.morphProgressForTest, 0.001f)

            // 完整退场流程：先 280ms 淡回静态，再 640ms 缩回结束
            standby.coverTextureView?.visibility = View.VISIBLE
            standby.staticCoverContainer.alpha = 0f
            standby.animateExit { exitFinished++ }
            shadowOf(Looper.getMainLooper()).idleFor(
                Duration.ofMillis(StandbyAodPolicy.ANIMATED_COVER_CROSSFADE_DURATION_MS + 80L),
            )
            assertEquals(1f, standby.staticCoverContainer.alpha, 0.001f)
            assertEquals(View.GONE, standby.coverTextureView?.visibility)
            assertEquals(View.LAYER_TYPE_NONE, standby.coverCard.layerType)
            assertTrue("淡回静态后应已进入退场缩回变形: progress=${standby.morphProgressForTest}", standby.morphProgressForTest < 1f)

            shadowOf(Looper.getMainLooper()).idleFor(
                Duration.ofMillis(StandbyAodPolicy.EXIT_MORPH_DURATION_MS + 100L),
            )
            assertEquals(1, exitFinished)
            assertEquals(0f, standby.morphProgressForTest, 0.001f)
        } finally {
            standby.release()
        }
    }

    @Test
    fun `notification underlay keeps full-height cover at 1x scale with CLAMP blur while shrinking right panel and keeping standard card unclipped`() {
        val (fullStandby, fullState) = bindShownStandbyForNotificationTest(
            notificationMode = RootConstants.STANDBY_NOTIFICATION_MODE_ICON_AND_APP,
        )
        try {
            val fullStyle = lockScreenAodTextStyle(prefs).copy(
                lockScreenStyle = RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
                standbyAnimatedCoverMode = RootConstants.AOD_STANDBY_ANIMATED_COVER_ALWAYS,
            )
            fullStandby.bind(
                title = "Notif Full Height",
                artist = "Artist",
                packageName = "com.example.player",
                artworkIcon = null,
                fallbackAlbumDrawable = testCoverDrawable(Color.BLUE),
                timeline = LyriconDataBridge.timelineSnapshot(),
                preparedLines = emptyList(),
                activeIndex = -1,
                style = fullStyle,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            shadowOf(Looper.getMainLooper()).idleFor(
                Duration.ofMillis(StandbyAodPolicy.FULL_HEIGHT_STYLE_TRANSITION_DURATION_MS + 300L),
            )
            assertEquals(1f, fullStandby.fullHeightCoverFractionForTest, 0.001f)

            val payload = StandbyNotificationPolicy.buildPayload(
                mode = RootConstants.STANDBY_NOTIFICATION_MODE_CONTENT,
                candidate = StandbyNotificationCandidate(
                    key = "notif-full-clamp",
                    packageName = "com.example.chat",
                    appName = "Chat",
                    title = "测试",
                    text = "正文",
                ),
                locale = java.util.Locale.SIMPLIFIED_CHINESE,
            )
            fullStandby.showNotification(
                payload = payload,
                mainIcon = ColorDrawable(Color.GREEN),
                badgeIcon = null,
            )
            shadowOf(Looper.getMainLooper()).idleFor(
                Duration.ofMillis(StandbyNotificationPolicy.ENTER_DURATION_MS + 40L),
            )
            assertTrue(fullStandby.isNotificationActiveForTest)
            assertEquals("全高贴边态底层封面严禁内缩撕边", 1f, fullStandby.root.heroCoverLayer.scaleX, 0.001f)
            assertEquals(1f, fullStandby.root.heroCoverLayer.scaleY, 0.001f)
            assertTrue("右侧信息区仍需保持景深退远", fullStandby.contentUnderlayLayer.scaleX < 0.99f)
            assertTrue(fullStandby.isHeroBlurAppliedForTest)
            assertTrue("全高贴边态必须使用 TileMode.CLAMP 封住屏幕三边", fullStandby.isHeroBlurClampForTest)
            assertTrue("全高通知模糊必须链在 coverCard 单一链路末尾", fullStandby.isCoverCardNotificationBlurAttachedForTest)
            assertTrue("全高态父容器 heroCoverLayer 严禁叠挂第二层 RenderEffect", fullStandby.isHeroLayerRenderEffectNullForTest)

            // 切回标准圆角卡模式后，仍在通知态下平滑同步成退远 + DECAL
            fullStandby.bind(
                title = "Notif Full Height",
                artist = "Artist",
                packageName = "com.example.player",
                artworkIcon = null,
                fallbackAlbumDrawable = testCoverDrawable(Color.BLUE),
                timeline = LyriconDataBridge.timelineSnapshot(),
                preparedLines = emptyList(),
                activeIndex = -1,
                style = fullStyle.copy(standbyAnimatedCoverMode = RootConstants.AOD_STANDBY_ANIMATED_COVER_OFF),
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            shadowOf(Looper.getMainLooper()).idleFor(
                Duration.ofMillis(StandbyAodPolicy.FULL_HEIGHT_STYLE_TRANSITION_DURATION_MS + 60L),
            )
            assertTrue(fullStandby.isNotificationActiveForTest)
            assertTrue("标准态恢复退远缩放", fullStandby.root.heroCoverLayer.scaleX < 0.99f)
            assertFalse("标准态恢复 TileMode.DECAL", fullStandby.isHeroBlurClampForTest)
            assertFalse("标准态清空 coverCard 链尾通知模糊", fullStandby.isCoverCardNotificationBlurAttachedForTest)
            assertFalse("标准态恢复挂载在 heroCoverLayer 上的 DECAL 模糊", fullStandby.isHeroLayerRenderEffectNullForTest)
        } finally {
            NotificationMediaAodLyricHooker.releaseAll()
            fullStandby.release()
        }
    }

    @Test
    fun `animated cover defers start and reveal during enter morph until settle then immediately fades in`() {
        val textureView = android.view.TextureView(activity)
        val staticContainer = FrameLayout(activity)
        var onPreparedListener: (() -> Unit)? = null
        var onInfoListener: ((Int) -> Boolean)? = null
        var startCalls = 0
        val player = StandbyAnimatedCoverPlayer(
            context = activity,
            textureView = textureView,
            staticCoverContainer = staticContainer,
            playerFactory = {
                object : StandbyVideoPlayerHandle {
                    override val videoWidth: Int = 830
                    override val videoHeight: Int = 1106
                    override val isPlaying: Boolean get() = startCalls > 0
                    override fun setDataSource(dataSource: android.media.MediaDataSource) = Unit
                    override fun setDataSource(path: String) = Unit
                    override fun setSurface(surface: android.view.Surface?) = Unit
                    override fun setLooping(looping: Boolean) = Unit
                    override fun setVolume(left: Float, right: Float) = Unit
                    override fun setOnVideoSizeChangedListener(listener: (Int, Int) -> Unit) = Unit
                    override fun setOnInfoListener(listener: (Int) -> Boolean) {
                        onInfoListener = listener
                    }
                    override fun setOnCompletionListener(listener: () -> Unit) = Unit
                    override fun setOnPreparedListener(listener: () -> Unit) {
                        onPreparedListener = listener
                    }
                    override fun setOnErrorListener(listener: (Int, Int) -> Boolean) = Unit
                    override fun start() {
                        startCalls++
                        onInfoListener?.invoke(android.media.MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START)
                    }
                    override fun pause() = Unit
                    override fun seekToStart() = Unit
                    override fun reset() = Unit
                    override fun release() = Unit
                    override fun prepareAsync() {
                        onPreparedListener?.invoke()
                    }
                }
            },
        )
        val videoUrl = "https://127.0.0.1/enter-defer-test.m3u8"
        try {
            StandbyAnimatedCoverRepository.seedCachedFileForTest(
                context = activity,
                videoUrl = videoUrl,
                targetSidePx = 720,
                payload = ByteArray(512) { 0x22 },
            )
            textureView.surfaceTextureListener!!.onSurfaceTextureAvailable(
                android.graphics.SurfaceTexture(0),
                720,
                720,
            )
            val art = com.juren233.hyperlyricsenhanced.common.media.StandbyAnimatedArtwork(
                currentId = "song-enter-defer",
                currentTitle = "Defer Song",
                currentArtist = "Artist",
                albumId = "alb-defer",
                videoUrl = videoUrl,
                previewImageUrl = "",
                aspectRatio = 0.75f,
            )

            // 进场飞行期间：允许提前 prepareAsync，但严禁起播与淡出静态封面
            player.setRevealAllowed(false)
            player.update(art, playbackActive = true, targetSidePx = 720)
            assertTrue("等待动态封面缓存解析完成", StandbyAnimatedCoverRepository.awaitIdleForTest())
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350))
            assertTrue("进场未落位期间应已完成缓存源加载并静默准备", player.hasActiveSourceForTest)
            assertEquals("进场未落位时不得调用 start()", 0, startCalls)
            assertEquals("进场未落位时静态封面必须保持 1.0f", 1f, staticContainer.alpha, 0.001f)
            assertFalse(player.isFirstFrameShownForTest)

            // 封面落位瞬间（setRevealAllowed(true)）：立即起播并平滑淡出静态封面
            player.setRevealAllowed(true)
            assertEquals("落位后应立即 start()", 1, startCalls)
            shadowOf(Looper.getMainLooper()).idleFor(
                Duration.ofMillis(StandbyAodPolicy.ANIMATED_COVER_CROSSFADE_DURATION_MS + 60L),
            )
            assertTrue(player.isFirstFrameShownForTest)
            assertEquals(0f, staticContainer.alpha, 0.001f)
        } finally {
            StandbyAnimatedCoverRepository.invalidateCachedFile(activity, videoUrl, 720)
            player.release()
        }

        // 同时验证 StandbyOverlay.animateEnter 飞行期间 revealAllowed=false，动画结束后立刻解锁为 true
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            layoutRoot1200()
            standby.bind(
                title = "Enter Defer Overlay",
                artist = "Artist",
                packageName = "com.example.player",
                artworkIcon = null,
                fallbackAlbumDrawable = ColorDrawable(Color.DKGRAY),
                timeline = LyriconDataBridge.timelineSnapshot(),
                preparedLines = emptyList(),
                activeIndex = -1,
                style = lockScreenAodTextStyle(prefs).copy(
                    lockScreenStyle = RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
                    standbyAnimatedCoverMode = RootConstants.AOD_STANDBY_ANIMATED_COVER_ALWAYS,
                ),
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            val anchor = StandbyTransitionAnchor(
                cardRect = StandbyRect(48f, 920f, 1152f, 1420f),
                albumRect = StandbyRect(96f, 968f, 280f, 1152f),
                cardCornerRadiusPx = 84f,
            )
            standby.animateEnter(anchor = anchor)
            assertFalse("animateEnter 启动后未落位前必须禁止渐入动态封面", standby.isRevealAllowedForTest)
            idle(150L)
            assertFalse("进场飞行中途仍应保持禁止渐入", standby.isRevealAllowedForTest)
            idle(StandbyAodPolicy.ENTER_TOTAL_DURATION_MS + 200L)
            assertTrue("进场落位完成后必须立刻允许渐入动态封面", standby.isRevealAllowedForTest)
        } finally {
            standby.release()
        }
    }

    @Test
    fun `same-track update during first-frame fade-out never freezes static cover alpha half-transparent`() {
        val textureView = android.view.TextureView(activity)
        val staticContainer = FrameLayout(activity)
        var onPreparedListener: (() -> Unit)? = null
        var onInfoListener: ((Int) -> Boolean)? = null
        val player = StandbyAnimatedCoverPlayer(
            context = activity,
            textureView = textureView,
            staticCoverContainer = staticContainer,
            playerFactory = {
                object : StandbyVideoPlayerHandle {
                    override val videoWidth: Int = 830
                    override val videoHeight: Int = 1106
                    override val isPlaying: Boolean = true
                    override fun setDataSource(dataSource: android.media.MediaDataSource) = Unit
                    override fun setDataSource(path: String) = Unit
                    override fun setSurface(surface: android.view.Surface?) = Unit
                    override fun setLooping(looping: Boolean) = Unit
                    override fun setVolume(left: Float, right: Float) = Unit
                    override fun setOnVideoSizeChangedListener(listener: (Int, Int) -> Unit) = Unit
                    override fun setOnInfoListener(listener: (Int) -> Boolean) {
                        onInfoListener = listener
                    }
                    override fun setOnCompletionListener(listener: () -> Unit) = Unit
                    override fun setOnPreparedListener(listener: () -> Unit) {
                        onPreparedListener = listener
                    }
                    override fun setOnErrorListener(listener: (Int, Int) -> Boolean) = Unit
                    override fun start() {
                        onInfoListener?.invoke(android.media.MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START)
                    }
                    override fun pause() = Unit
                    override fun seekToStart() = Unit
                    override fun reset() = Unit
                    override fun release() = Unit
                    override fun prepareAsync() {
                        onPreparedListener?.invoke()
                    }
                }
            },
        )
        val videoUrl = "https://127.0.0.1/no-overlap-race-test.m3u8"
        try {
            StandbyAnimatedCoverRepository.seedCachedFileForTest(
                context = activity,
                videoUrl = videoUrl,
                targetSidePx = 720,
                payload = ByteArray(512) { 0x33 },
            )
            textureView.surfaceTextureListener!!.onSurfaceTextureAvailable(
                android.graphics.SurfaceTexture(0),
                720,
                720,
            )
            val art = com.juren233.hyperlyricsenhanced.common.media.StandbyAnimatedArtwork(
                currentId = "song-no-overlap",
                currentTitle = "No Overlap",
                currentArtist = "Artist",
                albumId = "alb-no-overlap",
                videoUrl = videoUrl,
                previewImageUrl = "",
                aspectRatio = 0.75f,
            )

            player.update(art, playbackActive = true, targetSidePx = 720)
            assertTrue("等待动态封面缓存解析完成", StandbyAnimatedCoverRepository.awaitIdleForTest())
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(80))
            assertTrue("首帧就绪后应处于淡出静态封面阶段", player.isFirstFrameShownForTest)

            // 模拟 280ms 淡出中途收到同曲目歌词/播放态刷新：绝不可打断淡出动画造成半透明双封面叠加
            player.update(art, playbackActive = true, targetSidePx = 720)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(80))
            player.update(art, playbackActive = true, targetSidePx = 720)
            shadowOf(Looper.getMainLooper()).idleFor(
                Duration.ofMillis(StandbyAodPolicy.ANIMATED_COVER_CROSSFADE_DURATION_MS + 60L),
            )
            assertEquals("淡出完成后静态封面 alpha 必须彻底归零", 0f, staticContainer.alpha, 0.001f)

            // 模拟半途触发退场淡回静态：按剩余透明度平滑收敛至 1f，绝不停留半透明叠加态
            staticContainer.alpha = 0.42f
            var ready = 0
            player.fadeToStaticForExit { ready++ }
            shadowOf(Looper.getMainLooper()).idleFor(
                Duration.ofMillis(StandbyAodPolicy.ANIMATED_COVER_CROSSFADE_DURATION_MS + 60L),
            )
            assertEquals(1, ready)
            assertEquals("fadeToStaticForExit 必须完整淡回静态 1f", 1f, staticContainer.alpha, 0.001f)
            assertEquals(View.GONE, textureView.visibility)
        } finally {
            StandbyAnimatedCoverRepository.invalidateCachedFile(activity, videoUrl, 720)
            player.release()
        }
    }

    private fun setupManualStandbyHarness(
        playing: Boolean = true,
        keyguardLocked: Boolean = true,
        interactive: Boolean = true,
        coverTapEnabled: Boolean = true,
        preventScreenOff: Boolean = false,
        exitMode: Int = RootConstants.AOD_STANDBY_MANUAL_EXIT_COVER_TAP,
    ): Triple<Any, ControllerState, Pair<ImageView, AtomicInteger>> {
        shadowOf(activity.getSystemService(KeyguardManager::class.java)).setKeyguardLocked(keyguardLocked)
        shadowOf(activity.getSystemService(PowerManager::class.java)).setIsInteractive(interactive)
        prefs.edit().apply {
            putBoolean(RootConstants.KEY_HOOK_ENABLE_AOD_LYRICS, true)
            putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STYLE, RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY)
            putBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_LOCK_SCREEN_COVER_TAP, coverTapEnabled)
            putBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_PREVENT_SCREEN_OFF, preventScreenOff)
            putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_MANUAL_EXIT_MODE, exitMode)
            commit()
        }
        NotificationMediaAodLyricHooker.prefsOverrideForTest = prefs

        val playerClickCount = AtomicInteger(0)
        player.setOnClickListener { playerClickCount.incrementAndGet() }
        player.layoutParams = FrameLayout.LayoutParams(1000, 500).apply {
            leftMargin = 40
            topMargin = 900
        }
        val mediaBg = FrameLayout(activity).apply {
            layoutParams = FrameLayout.LayoutParams(1000, 500)
        }
        val albumImage = ImageView(activity).apply {
            setImageDrawable(ColorDrawable(Color.BLUE))
            isClickable = false
            layoutParams = FrameLayout.LayoutParams(180, 180).apply {
                leftMargin = 40
                topMargin = 40
            }
        }
        val titleText = TextView(activity).apply { text = "Manual Song" }
        val artistText = TextView(activity).apply { text = "Manual Artist" }
        player.addView(mediaBg)
        player.addView(albumImage)
        player.addView(titleText)
        player.addView(artistText)
        layoutRoot1200()

        val api = NativeApi.createForTest(
            holderClass = FakeHolder::class.java,
            controllerClass = FakeController::class.java,
            mediaDataClass = FakeMediaData::class.java,
        )
        NotificationMediaAodLyricHooker.nativeApis[FakeController::class.java.classLoader!!] = api
        val holder = FakeHolder(
            player = player,
            mediaBg = mediaBg,
            albumView = albumImage,
            albumImageView = albumImage,
            titleText = titleText,
            artistText = artistText,
        )
        val mediaData = FakeMediaData(isPlaying = playing, packageName = "com.example.music")
        val controller = FakeController(holder = holder, mediaData = mediaData)
        val state = ControllerState(
            holder = holder,
            mediaData = mediaData,
            fullAod = false,
            playing = playing,
        )
        registerControllerState(state, controller)
        LyriconDataBridge.updateSong(
            Song(
                id = "manual-standby-song",
                name = "Manual Song",
                artist = "Manual Artist",
                lyrics = listOf(
                    RichLyricLine(begin = 1_000L, end = 6_000L, text = "First manual line"),
                    RichLyricLine(begin = 6_000L, end = 12_000L, text = "Second manual line"),
                ),
            ),
        )
        LyriconDataBridge.updatePlaybackState(playing)
        LyriconDataBridge.updatePosition(2_000L)
        NotificationMediaAodLyricHooker.applyState(controller, state)
        return Triple(controller, state, albumImage to playerClickCount)
    }

    private fun dispatchTap(view: View, x: Float, y: Float, downTimeMs: Long = SystemClock.uptimeMillis()): Boolean {
        val down = MotionEvent.obtain(downTimeMs, downTimeMs, MotionEvent.ACTION_DOWN, x, y, 0)
        val up = MotionEvent.obtain(downTimeMs, downTimeMs + 20L, MotionEvent.ACTION_UP, x, y, 0)
        return try {
            val handledDown = view.onTouchEvent(down)
            val handledUp = view.onTouchEvent(up)
            handledDown && handledUp
        } finally {
            down.recycle()
            up.recycle()
        }
    }

    @Test
    fun `lock screen cover tap enters standby even when paused and restores clickable on cleanup`() {
        val (controller, state, pair) = setupManualStandbyHarness(playing = false)
        val (albumImage, playerClickCount) = pair

        assertTrue("开启开关后封面视图应可点击", albumImage.isClickable)
        assertNull("未点击前不应显示 Standby", state.standbyOverlay)
        assertFalse(state.manualLockScreenStandby)

        assertTrue(albumImage.performClick())
        assertTrue("暂停态点击锁屏封面应进入手动 Standby", state.manualLockScreenStandby)
        assertNotNull("点击后应挂载 StandbyOverlay", state.standbyOverlay)
        assertTrue(state.standbyOverlay!!.root.manualTouchExitEnabled)
        assertEquals("满足条件进入 Standby 时不得转发点击给卡片", 0, playerClickCount.get())

        // 关闭开关并刷新应摘除监听并还原原始 isClickable=false，同时撤除手动 Standby。
        prefs.edit().putBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_LOCK_SCREEN_COVER_TAP, false).commit()
        NotificationMediaAodLyricHooker.refresh()
        assertFalse(state.manualLockScreenStandby)
        assertFalse("关闭开关后应还原原始 isClickable", albumImage.isClickable)
        assertFalse("关闭开关后不应再保留旧监听", albumImage.hasOnClickListeners())

        // 重新开启再验证 releaseAll 也能干净清理。
        prefs.edit().putBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_LOCK_SCREEN_COVER_TAP, true).commit()
        NotificationMediaAodLyricHooker.applyState(controller, state)
        assertTrue(albumImage.isClickable)
        NotificationMediaAodLyricHooker.releaseAll()
        assertFalse(albumImage.isClickable)
        assertFalse(albumImage.hasOnClickListeners())
    }

    @Test
    fun `unlocked notification shade cover tap forwards click to player without entering standby`() {
        val (_, state, pair) = setupManualStandbyHarness(
            playing = true,
            keyguardLocked = false,
            interactive = true,
        )
        val (albumImage, playerClickCount) = pair

        assertTrue(albumImage.performClick())
        assertFalse("已解锁态点击封面不得进入 Standby", state.manualLockScreenStandby)
        assertNull(state.standbyOverlay)
        assertEquals("已解锁态应直接转发 player.callOnClick()", 1, playerClickCount.get())
    }

    @Test
    fun `manual standby supports cover tap, any tap, and double tap exit modes with 90 degree rotated hit testing`() {
        // 1. 点击封面退出（包含 90° 旋转后的 coverCard 精确命中，点封面外仅消费不退出）
        val (_, stateCover, pairCover) = setupManualStandbyHarness(
            exitMode = RootConstants.AOD_STANDBY_MANUAL_EXIT_COVER_TAP,
        )
        assertTrue(pairCover.first.performClick())
        val standby = stateCover.standbyOverlay!!
        layoutRoot1200()
        idle(StandbyAodPolicy.ENTER_TOTAL_DURATION_MS + 100L)
        val coverRect = requireNotNull(viewRectInContainer(standby.coverCard, standby.root)) {
            "cover=(${standby.coverCard.width}x${standby.coverCard.height}, vis=${standby.coverCard.visibility}, sx=${standby.coverCard.scaleX}, sy=${standby.coverCard.scaleY}, rot=${standby.coverCard.rotation}), " +
                "heroCanvas=(${standby.root.heroCoverLayer.heroCanvas.width}x${standby.root.heroCoverLayer.heroCanvas.height}), " +
                "root=(${standby.root.width}x${standby.root.height})"
        }

        // 点封面外区域：消费点击（返回 true），但不退出。
        val outsideX = (coverRect.right + 120f).coerceAtMost(standby.root.width - 10f)
        val outsideY = (coverRect.bottom + 200f).coerceAtMost(standby.root.height - 10f)
        assertTrue("手动亮屏态点击封面外也应消费点击防穿透", dispatchTap(standby.root, outsideX, outsideY))
        assertTrue(stateCover.manualLockScreenStandby)

        // 点旋转后的封面中心：触发退出。
        assertTrue(dispatchTap(standby.root, coverRect.centerX, coverRect.centerY))
        assertFalse("点击封面后应退出手动 Standby", stateCover.manualLockScreenStandby)
        assertFalse(standby.root.manualTouchExitEnabled)
        assertFalse("非手动亮屏态/退场中 onTouchEvent 必须透传返回 false", dispatchTap(standby.root, coverRect.centerX, coverRect.centerY))

        NotificationMediaAodLyricHooker.releaseAll()

        // 2. 点击任意位置退出
        val (_, stateAny, pairAny) = setupManualStandbyHarness(
            exitMode = RootConstants.AOD_STANDBY_MANUAL_EXIT_ANY_TAP,
        )
        assertTrue(pairAny.first.performClick())
        val standbyAny = stateAny.standbyOverlay!!
        layoutRoot1200()
        assertTrue(dispatchTap(standbyAny.root, 900f, 1900f))
        assertFalse("点击任意位置应立即退出", stateAny.manualLockScreenStandby)

        NotificationMediaAodLyricHooker.releaseAll()

        // 3. 双击任意位置退出
        val (_, stateDouble, pairDouble) = setupManualStandbyHarness(
            exitMode = RootConstants.AOD_STANDBY_MANUAL_EXIT_DOUBLE_TAP,
        )
        assertTrue(pairDouble.first.performClick())
        val standbyDouble = stateDouble.standbyOverlay!!
        layoutRoot1200()
        val t0 = SystemClock.uptimeMillis()
        assertTrue(dispatchTap(standbyDouble.root, 500f, 1200f, downTimeMs = t0))
        assertTrue("单击不应触发双击退出", stateDouble.manualLockScreenStandby)

        val secondTapTime = t0 + (ViewConfiguration.getDoubleTapTimeout() / 2L).coerceAtLeast(30L)
        assertTrue(dispatchTap(standbyDouble.root, 504f, 1204f, downTimeMs = secondTapTime))
        assertFalse("超时内第二次点击应退出", stateDouble.manualLockScreenStandby)
    }

    @Test
    fun `prevent screen off holds keepScreenOn and bright wake lock only during manual mode and releases on all exit paths`() {
        val (controller, state, pair) = setupManualStandbyHarness(
            preventScreenOff = true,
            exitMode = RootConstants.AOD_STANDBY_MANUAL_EXIT_ANY_TAP,
        )
        assertTrue(pair.first.performClick())
        val standby = state.standbyOverlay!!
        assertTrue("手动 Standby 开启防息屏时应置位 keepScreenOn", standby.root.keepScreenOn)
        assertTrue("手动 Standby 开启防息屏时应持有 SCREEN_BRIGHT_WAKE_LOCK", standby.isPreventScreenOffWakeLockHeldForTest)

        // 路径 A：关闭防息屏子开关并刷新立即释放
        prefs.edit().putBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_PREVENT_SCREEN_OFF, false).commit()
        NotificationMediaAodLyricHooker.refresh()
        assertFalse(standby.root.keepScreenOn)
        assertFalse(standby.isPreventScreenOffWakeLockHeldForTest)
        assertTrue("仅关闭防息屏子开关不应退出 Standby", state.manualLockScreenStandby)

        // 重新打开防息屏
        prefs.edit().putBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_PREVENT_SCREEN_OFF, true).commit()
        NotificationMediaAodLyricHooker.refresh()
        assertTrue(standby.root.keepScreenOn)
        assertTrue(standby.isPreventScreenOffWakeLockHeldForTest)

        // 路径 B：点击退出立即释放
        layoutRoot1200()
        dispatchTap(standby.root, 300f, 300f)
        assertFalse(standby.root.keepScreenOn)
        assertFalse(standby.isPreventScreenOffWakeLockHeldForTest)

        // 路径 C：再次进入后由 onDirectUnlockDetected 立即释放
        idle(StandbyAodPolicy.EXIT_MORPH_DURATION_MS + 100L)
        assertTrue(pair.first.performClick())
        val standby2 = state.standbyOverlay!!
        assertTrue(standby2.isPreventScreenOffWakeLockHeldForTest)
        NotificationMediaAodLyricHooker.onDirectUnlockDetected("keyguard_going_away")
        assertFalse(standby2.root.keepScreenOn)
        assertFalse(standby2.isPreventScreenOffWakeLockHeldForTest)
        assertNull(state.standbyOverlay)

        // 路径 D：onScreenOffForStandby / onDetachedFromWindow 立即释放
        NotificationMediaAodLyricHooker.onScreenOffForStandby()
        shadowOf(activity.getSystemService(PowerManager::class.java)).setIsInteractive(true)
        assertTrue(pair.first.performClick())
        val standby3 = state.standbyOverlay!!
        assertTrue(standby3.isPreventScreenOffWakeLockHeldForTest)
        NotificationMediaAodLyricHooker.onScreenOffForStandby()
        assertFalse(standby3.root.keepScreenOn)
        assertFalse(standby3.isPreventScreenOffWakeLockHeldForTest)

        standby3.setPreventScreenOffEnabled(true)
        assertTrue(standby3.isPreventScreenOffWakeLockHeldForTest)
        (standby3.root.parent as? android.view.ViewGroup)?.removeView(standby3.root)
        assertFalse("detach 后必须释放 WakeLock 与 keepScreenOn", standby3.root.keepScreenOn)
        assertFalse(standby3.isPreventScreenOffWakeLockHeldForTest)
        assertSame(controller, controller)
    }

    @Test
    fun `screen off hands off seamlessly to full aod without replaying enter animation or cleans up after grace if full aod stays false`() {
        val (controller, state, pair) = setupManualStandbyHarness(preventScreenOff = true)
        assertTrue(pair.first.performClick())
        val originalStandby = state.standbyOverlay!!
        layoutRoot1200()
        idle(StandbyAodPolicy.ENTER_TOTAL_DURATION_MS + 100L)

        // 息屏（未开全屏息屏之前）保留 overlay，但立即清除 manual 状态与防息屏。
        shadowOf(activity.getSystemService(PowerManager::class.java)).setIsInteractive(false)
        NotificationMediaAodLyricHooker.onScreenOffForStandby()
        assertFalse(state.manualLockScreenStandby)
        assertFalse(originalStandby.root.keepScreenOn)
        assertFalse(originalStandby.isPreventScreenOffWakeLockHeldForTest)
        assertSame("息屏瞬间不得立即销毁 overlay，以保留无缝衔接", originalStandby, state.standbyOverlay)

        // 进入 fullAod = true，应复用同一个 StandbyOverlay 实例且不重播入场动画。
        NotificationMediaAodLyricHooker.onFullAodTransitionStarted(entering = true, fromDesktop = false)
        assertSame("进入 fullAod 后应无缝复用原 StandbyOverlay", originalStandby, state.standbyOverlay)
        assertFalse("复用时不得重播待布局入场动画", originalStandby.isEnterPendingLayoutForTest)
        assertFalse(originalStandby.isExiting)

        NotificationMediaAodLyricHooker.releaseAll()

        // 若系统未开启全屏息屏（600ms 后仍 fullAod=false && !interactive），延迟收口必须清理覆盖层。
        val (_, stateNoFullAod, pairNoFullAod) = setupManualStandbyHarness(preventScreenOff = false)
        assertTrue(pairNoFullAod.first.performClick())
        assertNotNull(stateNoFullAod.standbyOverlay)
        shadowOf(activity.getSystemService(PowerManager::class.java)).setIsInteractive(false)
        NotificationMediaAodLyricHooker.onScreenOffForStandby()
        assertNotNull("600ms 宽限期内暂存等待 fullAod", stateNoFullAod.standbyOverlay)

        idle(NotificationMediaAodLyricHooker.STANDBY_SCREEN_OFF_HANDOFF_GRACE_MS + 50L)
        assertNull("超过 600ms 仍无 fullAod 应自动清理覆盖层", stateNoFullAod.standbyOverlay)
    }

    @Test
    fun `manual standby ignores spurious header visibility and screen on dismissals, supports polling and notifications, and clears on unlock`() {
        val (_, state, pair) = setupManualStandbyHarness(playing = true)
        prefs.edit().putInt(
            RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NOTIFICATION_MODE,
            RootConstants.STANDBY_NOTIFICATION_MODE_CONTENT,
        ).commit()
        assertTrue(pair.first.performClick())
        val standby = state.standbyOverlay!!
        layoutRoot1200()
        idle(StandbyAodPolicy.ENTER_TOTAL_DURATION_MS + 50L)

        // 1. 头部恢复可见 / ACTION_SCREEN_ON / fullAod entering=false 不得误踢出手动亮屏 Standby。
        NotificationMediaAodLyricHooker.handleMediaHeaderVisibilityChanged(View(activity), View.VISIBLE)
        NotificationMediaAodLyricHooker.hideLockScreenOverlays()
        NotificationMediaAodLyricHooker.onFullAodTransitionStarted(entering = false, fromDesktop = false)
        assertTrue(state.manualLockScreenStandby)
        assertSame(standby, state.standbyOverlay)
        assertFalse(standby.isExiting)

        // 2. 亮屏手动 Standby 期间位置轮询与通知提醒均保持就绪可用。
        assertTrue(NotificationMediaAodLyricHooker.shouldPollPosition(state))
        assertTrue(NotificationMediaAodLyricHooker.isAnyLockScreenAodActive(listOf(state)))
        assertTrue(NotificationMediaAodLyricHooker.isStandbyNotificationReady())

        // 3. 位置推进后触发 positionPollRunnable 应刷新手动 Standby 歌词。
        LyriconDataBridge.updatePosition(7_000L)
        NotificationMediaAodLyricHooker.positionPollRunnable.run()
        idle(100L)

        // 4. 直进解锁必须同步清零状态并硬撤除。
        NotificationMediaAodLyricHooker.onDirectUnlockDetected("biometric_mode_1")
        assertFalse(state.manualLockScreenStandby)
        assertNull(state.standbyOverlay)
    }

    @Test
    fun `resolveLiveAlbumCornerRadiusPx reads rounded and circular native view outlines and dynamic morph updates pivotX and outline bounds`() {
        val albumRect = StandbyRect(96f, 940f, 259f, 1103f) // 163x163
        val imageView = ImageView(activity).apply {
            measure(
                View.MeasureSpec.makeMeasureSpec(163, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(163, View.MeasureSpec.EXACTLY),
            )
            layout(0, 0, 163, 163)
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, 42f)
                }
            }
        }
        assertEquals(
            42f,
            resolveLiveAlbumCornerRadiusPx(imageView, imageView, albumRect, activity),
            0.25f,
        )

        // 圆形 Outline（setOval -> outline.radius < 0）返回半宽作为最大圆角
        val circleView = ImageView(activity).apply {
            measure(
                View.MeasureSpec.makeMeasureSpec(163, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(163, View.MeasureSpec.EXACTLY),
            )
            layout(0, 0, 163, 163)
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setOval(0, 0, view.width, view.height)
                }
            }
        }
        assertEquals(
            81.5f,
            resolveLiveAlbumCornerRadiusPx(circleView, circleView, albumRect, activity),
            0.5f,
        )

        // 若子视图 Outline.radius == 0f（直角矩形），必须跳过并回落父容器圆角或默认圆角
        val zeroRectChild = ImageView(activity).apply {
            measure(
                View.MeasureSpec.makeMeasureSpec(163, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(163, View.MeasureSpec.EXACTLY),
            )
            layout(0, 0, 163, 163)
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRect(0, 0, view.width, view.height)
                }
            }
        }
        assertEquals(
            42f,
            resolveLiveAlbumCornerRadiusPx(imageView, zeroRectChild, albumRect, activity),
            0.25f,
        )

        // View 层全高动态封面 OutlineProvider + pivotX 对齐验证
        prefs.edit().apply {
            putInt(
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ANIMATED_COVER,
                RootConstants.AOD_STANDBY_ANIMATED_COVER_ALWAYS,
            )
            commit()
        }
        val (_, state, pair) = setupManualStandbyHarness(playing = true)
        pair.first.apply {
            clipToOutline = true
            outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, 36f)
                }
            }
        }
        assertTrue(pair.first.performClick())
        val standby = state.standbyOverlay!!
        standby.hostContainer.measure(
            View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2670, View.MeasureSpec.EXACTLY),
        )
        standby.hostContainer.layout(0, 0, 1200, 2670)

        // 退场/入场中全高 coverCard 应开启 clipToOutline 并保持核心中心为 pivotX
        val fadeCard = standby.coverCard as StandbyCoverFadeFrameLayout
        val expectedPivotX = fadeCard.resolvedCoreLeftPx(fadeCard.width) +
            fadeCard.resolvedCoreWidthPx(fadeCard.width) / 2f
        assertTrue(fadeCard.width > 0)
        assertEquals(expectedPivotX, fadeCard.pivotX, 1f)
        assertTrue("全高动态封面入场 p=0 应开启 clipToOutline 同步缩略图圆角与比例", fadeCard.clipToOutline)

        // p=0.85（出血已启动但尚未稳态）：parent 仍必须开启 clipToOutline 且 cornerRadiusPx > 0，RenderEffect 挂在 effectHost 上而非 coverCard 本身
        standby.setCoverAspectRatioForTest(0.75f)
        standby.applyMorphFrame(0.85f, entering = true)
        assertTrue("全高动态封面 p=0.85 仍必须保持 clipToOutline 消除直角边", fadeCard.clipToOutline)
        assertFalse("AGSL RenderEffect 必须挂在内部 effectHost 而非外层 coverCard", fadeCard.ownRenderEffectAttachedForTest)
        assertTrue("p=0.85 effectHost 必须挂载渐进模糊 RenderEffect", fadeCard.isProgressiveRenderEffectAttachedForTest)
        val providerMid = fadeCard.outlineProvider as StandbyCoverOutlineProvider
        assertTrue("p=0.85 轮廓圆角不得提前归零", (providerMid.cornerRadiusPx ?: 0f) > 20f)
        // 验证 Z-Order：contentMorphFrame（右侧歌名/歌词）严格位于 heroCoverLayer（渐进出血封面）之上
        assertTrue(
            "右侧歌名/歌词层必须在 heroCoverLayer 之上，杜绝被左侧渐进模糊染色发暗",
            standby.root.indexOfChild(standby.root.contentMorphFrame) > standby.root.indexOfChild(standby.root.heroCoverLayer),
        )
        assertTrue(
            "effectHost 尺寸必须填满父容器以承载全出血 RenderEffect",
            fadeCard.effectHostForTest.width == fadeCard.width && fadeCard.effectHostForTest.height == fadeCard.height,
        )

        idle(StandbyAodPolicy.ENTER_TOTAL_DURATION_MS + 100L)
        assertFalse("全高动态封面稳态 p=1 应关闭硬裁切保护右缘渐隐", fadeCard.clipToOutline)
        val provider = fadeCard.outlineProvider as StandbyCoverOutlineProvider
        assertEquals(0f, requireNotNull(provider.cornerRadiusPx), 0.1f)
    }

    @Test
    fun `charging overlay skips sticky broadcast shows on plug updates smoothly hands off with notification and unregisters receiver on exit and detach`() {
        prefs.edit().putInt(
            RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NOTIFICATION_MODE,
            RootConstants.STANDBY_NOTIFICATION_MODE_CONTENT,
        ).commit()
        val (_, state, pair) = setupManualStandbyHarness(playing = true)
        assertTrue(pair.first.performClick())
        val standby = state.standbyOverlay!!
        standby.hostContainer.measure(
            View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2670, View.MeasureSpec.EXACTLY),
        )
        standby.hostContainer.layout(0, 0, 1200, 2670)
        idle(StandbyAodPolicy.ENTER_TOTAL_DURATION_MS + 100L)

        var uptime = 10_000L
        standby.chargingMillisProviderForTest = { uptime }
        assertTrue("进入 Standby 时应注册 ACTION_BATTERY_CHANGED 接收器", standby.isBatteryReceiverRegisteredForTest)

        // 1. 首次未通过控制器触发（模拟注册粘性广播）仅初始化状态，不弹出充电层
        activity.sendBroadcast(
            Intent(Intent.ACTION_BATTERY_CHANGED).apply {
                putExtra(BatteryManager.EXTRA_LEVEL, 60)
                putExtra(BatteryManager.EXTRA_SCALE, 100)
                putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_DISCHARGING)
                putExtra(BatteryManager.EXTRA_PLUGGED, 0)
            },
        )
        idle(10L)
        assertFalse(standby.isChargingActiveForTest)

        // 2. 插入充电器（由广播送达）触发 StandBy 充电环与底层模糊压暗
        uptime = 11_000L
        activity.sendBroadcast(
            Intent(Intent.ACTION_BATTERY_CHANGED).apply {
                putExtra(BatteryManager.EXTRA_LEVEL, 65)
                putExtra(BatteryManager.EXTRA_SCALE, 100)
                putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_CHARGING)
                putExtra(BatteryManager.EXTRA_PLUGGED, BatteryManager.BATTERY_PLUGGED_AC)
            },
        )
        idle(20L)
        assertTrue(standby.isChargingActiveForTest)
        assertEquals(View.VISIBLE, standby.root.chargingLayer.visibility)
        assertEquals(65, standby.currentChargingPayloadForTest?.levelPercent)
        assertEquals(0.65f, standby.currentChargingFrameForTest.progress, 0.001f)

        // 3. 电量涨到 66%：原地平滑刷新文案，不重播入场
        uptime = 11_800L
        activity.sendBroadcast(
            Intent(Intent.ACTION_BATTERY_CHANGED).apply {
                putExtra(BatteryManager.EXTRA_LEVEL, 66)
                putExtra(BatteryManager.EXTRA_SCALE, 100)
                putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_CHARGING)
                putExtra(BatteryManager.EXTRA_PLUGGED, BatteryManager.BATTERY_PLUGGED_AC)
            },
        )
        idle(250L)
        assertEquals(66, standby.currentChargingPayloadForTest?.levelPercent)
        assertEquals(
            "66%",
            standby.root.chargingLayer.chargingCanvas.percentTextView.text.toString(),
        )
        assertEquals(
            "Charged",
            standby.root.chargingLayer.chargingCanvas.labelTextView.text.toString(),
        )
        assertEquals(1, standby.root.chargingLayer.chargingCanvas.percentTextView.maxLines)
        assertEquals(1, standby.root.chargingLayer.chargingCanvas.labelTextView.maxLines)
        val chargingCanvas = standby.root.chargingLayer.chargingCanvas
        val ringView = chargingCanvas.ringView
        assertTrue(
            "悬浮 MagSafe 充电环必须走硬件加速而非 LAYER_TYPE_SOFTWARE",
            ringView.layerType != View.LAYER_TYPE_SOFTWARE,
        )
        val expectedChargingLayout = chargingCanvas.resolveLayoutMetrics(
            chargingCanvas.width,
            chargingCanvas.height,
        )
        assertEquals(
            expectedChargingLayout.backdropDiameterPx,
            ringView.backdropDiameterPxForTest,
            0.5f,
        )
        assertTrue(
            "淡白色圆形遮罩直径必须大于充电圆环外径",
            ringView.backdropDiameterPxForTest > expectedChargingLayout.ringDiameterPx,
        )
        assertEquals(
            chargingCanvas.width * 0.5f,
            (ringView.left + ringView.right) * 0.5f,
            1.5f,
        )
        assertEquals(
            expectedChargingLayout.ringCenterY,
            (ringView.top + ringView.bottom) * 0.5f,
            1.5f,
        )
        assertEquals(StandbyChargingPolicy.COLOR_RING_BACKDROP_ARGB, ringView.backdropPaintForTest.color)
        assertEquals("闪电禁止携带阴影", 0f, ringView.boltPaintForTest.shadowLayerRadius, 0.001f)
        assertEquals("进度弧禁止携带阴影", 0f, ringView.progressPaintForTest.shadowLayerRadius, 0.001f)
        assertEquals("淡白圆形遮罩禁止携带阴影", 0f, ringView.backdropPaintForTest.shadowLayerRadius, 0.001f)
        assertFalse("充电糊底 RenderEffect 不应挂在外层 coverCard", (standby.coverCard as StandbyCoverFadeFrameLayout).ownRenderEffectAttachedForTest)
        assertTrue("充电展示时 contentMorphFrame 应同步挂模糊 RenderEffect", standby.root.contentMorphFrame.ownRenderEffectAttachedForTest)

        // 4. 通知与充电覆盖层互斥交接：切至通知时隐藏充电层，保持底板模糊连续；再切回无线充电时隐藏通知层
        standby.showNotification(
            payload = StandbyNotificationPayload(
                mode = RootConstants.STANDBY_NOTIFICATION_MODE_CONTENT,
                key = "k1",
                packageName = "com.example.msg",
                appName = "Msg",
                primaryTitle = "Hi",
                shortSubtitle = "New",
                metaText = "Msg",
                bodyText = "Body",
                useCircularAvatar = false,
                hasAppBadge = false,
                supportsStageTwo = true,
            ),
            mainIcon = ColorDrawable(Color.GREEN),
            badgeIcon = null,
        )
        assertFalse("展示通知时必须互斥关闭充电层避免双重黑底", standby.isChargingActiveForTest)
        assertEquals(View.GONE, standby.root.chargingLayer.visibility)
        assertTrue(standby.isNotificationActiveForTest)

        uptime = 13_000L
        standby.handleChargingEvent(
            levelPercent = 67,
            status = BatteryManager.BATTERY_STATUS_CHARGING,
            plugged = BatteryManager.BATTERY_PLUGGED_WIRELESS,
            wireState = StandbyChargingPolicy.MIUI_WIRE_STATE_WIRELESS,
            fromControllerHook = true,
        )
        assertTrue(standby.isChargingActiveForTest)
        assertFalse("展示充电层时必须互斥关闭通知层", standby.isNotificationActiveForTest)
        assertEquals(View.GONE, standby.root.notificationLayer.visibility)

        // 5. 拔电立即收起充电层
        uptime = 13_500L
        activity.sendBroadcast(
            Intent(Intent.ACTION_BATTERY_CHANGED).apply {
                putExtra(BatteryManager.EXTRA_LEVEL, 67)
                putExtra(BatteryManager.EXTRA_SCALE, 100)
                putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_DISCHARGING)
                putExtra(BatteryManager.EXTRA_PLUGGED, 0)
            },
        )
        idle(20L)
        assertFalse(standby.isChargingActiveForTest)
        assertEquals(View.GONE, standby.root.chargingLayer.visibility)

        // 6. animateExit 与 detach/releaseAll 必定注销广播接收器，不发生 Receiver 泄漏
        standby.animateExit(onFinished = {})
        assertFalse("退出 Standby 后必须注销电池广播接收器", standby.isBatteryReceiverRegisteredForTest)
    }

    @Test
    fun `dynamic cover applies static crop matrix at p0 without jump zoom and keeps Standby on plug wake then sleeps back to Full AOD`() {
        val powerManager = activity.getSystemService(PowerManager::class.java)!!
        shadowOf(powerManager).setIsInteractive(false)
        val keyguardManager = activity.getSystemService(KeyguardManager::class.java)!!
        shadowOf(keyguardManager).setKeyguardLocked(true)

        val (_, state, pair) = setupManualStandbyHarness(playing = true)
        val pm = activity.getSystemService(PowerManager::class.java)!!

        // 1. 验证静态封面 Matrix 在 3:4 全高动态封面进退场全链路行为（不中途重新 setImageBitmap）：
        //    - p=0：使用 ScaleType.MATRIX 匹配核心正方形，消除退场回卡片的 1.163x 跳缩放；
        //    - p=0.30：必须真实刷新绘制矩阵并触发 invalidate（回归 250244 原地改 imageMatrix 导致黑边卡死 bug）；
        //    - p=0.60 & p=1.0：必须在边缘出血启动前切回原生 ScaleType.CENTER_CROP，杜绝变动态封面之前出现黑边；
        //    - 退场回 p=0.30 -> p=0：真实回退至 1.0x 核心正方形。
        val squareBitmap = Bitmap.createBitmap(600, 600, Bitmap.Config.ARGB_8888)
        prefs.edit().putInt(
            RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ANIMATED_COVER,
            RootConstants.AOD_STANDBY_ANIMATED_COVER_ALWAYS,
        ).commit()
        shadowOf(pm).setIsInteractive(true)
        val decorRoot = player.rootView
        decorRoot.measure(
            View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2670, View.MeasureSpec.EXACTLY),
        )
        decorRoot.layout(0, 0, 1200, 2670)
        assertTrue(pair.first.performClick())
        val morphStandby = state.standbyOverlay!!
        morphStandby.setCoverAspectRatioForTest(0.75f)
        morphStandby.hostContainer.measure(
            View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2670, View.MeasureSpec.EXACTLY),
        )
        morphStandby.hostContainer.layout(0, 0, 1200, 2670)
        morphStandby.coverImageView.setImageBitmap(squareBitmap)
        val fadeCard = morphStandby.coverCard as StandbyCoverFadeFrameLayout
        val coreW = fadeCard.resolvedCoreWidthPx(fadeCard.width).toFloat()
        val viewH = fadeCard.height.toFloat()
        assertTrue("3:4 动态封面核心宽应小于高度 (coreW=$coreW, viewH=$viewH)", coreW < viewH - 50f)

        val drawMatrixField = ImageView::class.java.getDeclaredField("mDrawMatrix").apply { isAccessible = true }

        morphStandby.applyMorphFrame(0f, entering = true)
        assertEquals(ImageView.ScaleType.MATRIX, morphStandby.coverImageView.scaleType)
        val matrixValuesP0 = FloatArray(9)
        morphStandby.coverImageView.imageMatrix.getValues(matrixValuesP0)
        val expectedScaleP0 = (minOf(coreW, viewH) + 2f).coerceAtMost(viewH) / 600f
        assertEquals("p=0 静态图缩放应精准匹配核心正方形而非 view 高度（消除 1.163x 跳缩放）", expectedScaleP0, matrixValuesP0[android.graphics.Matrix.MSCALE_X], 0.02f)

        // 中段推进 p=0.30：不得复用原 imageMatrix 原地修改，必须真实更新 mDrawMatrix 且触发脏标记
        morphStandby.coverImageView.invalidate()
        val prevScaleP0 = matrixValuesP0[android.graphics.Matrix.MSCALE_X]
        morphStandby.applyMorphFrame(0.30f, entering = true)
        assertEquals(ImageView.ScaleType.MATRIX, morphStandby.coverImageView.scaleType)
        val matrixValuesP30 = FloatArray(9)
        (drawMatrixField.get(morphStandby.coverImageView) as android.graphics.Matrix).getValues(matrixValuesP30)
        assertTrue("p=0.30 mDrawMatrix 必须随进度放大 (p0=$prevScaleP0, p30=${matrixValuesP30[android.graphics.Matrix.MSCALE_X]})", matrixValuesP30[android.graphics.Matrix.MSCALE_X] > prevScaleP0 + 0.05f)

        // p=0.60（早于 0.72 出血起点）及 p=1.0 稳态：必须切回原生 CENTER_CROP，确保满铺 viewH 零黑边
        morphStandby.applyMorphFrame(0.60f, entering = true)
        assertEquals("p=0.60 核心撑满时必须切回原生 CENTER_CROP", ImageView.ScaleType.CENTER_CROP, morphStandby.coverImageView.scaleType)
        morphStandby.applyMorphFrame(1f, entering = true)
        assertEquals("p=1.0 稳态（变动态封面之前）必须为原生 CENTER_CROP，杜绝黑边", ImageView.ScaleType.CENTER_CROP, morphStandby.coverImageView.scaleType)
        val steadyDrawValues = FloatArray(9)
        (drawMatrixField.get(morphStandby.coverImageView) as android.graphics.Matrix).getValues(steadyDrawValues)
        assertEquals("p=1.0 稳态 mDrawMatrix 必须按全高满铺", maxOf(coreW / 600f, viewH / 600f), steadyDrawValues[android.graphics.Matrix.MSCALE_X], 0.02f)

        // 退场回 p=0.30 -> p=0.0：必须真实切回 MATRIX 并平滑退回核心正方形，消除退场回到媒体通知卡片时的 1.163x 跳缩放
        morphStandby.applyMorphFrame(0.30f, entering = false)
        assertEquals(ImageView.ScaleType.MATRIX, morphStandby.coverImageView.scaleType)
        morphStandby.applyMorphFrame(0f, entering = false)
        assertEquals(ImageView.ScaleType.MATRIX, morphStandby.coverImageView.scaleType)
        val exitValuesP0 = FloatArray(9)
        (drawMatrixField.get(morphStandby.coverImageView) as android.graphics.Matrix).getValues(exitValuesP0)
        assertEquals("退场 p=0 回到媒体通知卡片时必须精准收束到 1.0x 核心正方形", expectedScaleP0, exitValuesP0[android.graphics.Matrix.MSCALE_X], 0.02f)
        NotificationMediaAodLyricHooker.removeStandbyOverlay(state)
        state.manualLockScreenStandby = false

        // 2. 息屏 Full AOD Standby -> 插电唤醒(WAKE_REASON_PLUGGED_IN=3)：原地保留 Standby 播放充电后自动 goToSleep 回落 Full AOD
        prefs.edit().putInt(
            RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ANIMATED_COVER,
            RootConstants.AOD_STANDBY_ANIMATED_COVER_ON,
        ).commit()
        shadowOf(pm).setIsInteractive(false)
        NotificationMediaAodLyricHooker.onFullAodTransitionStarted(entering = true, fromDesktop = false)
        idle(20L)
        val aodStandby = state.standbyOverlay!!
        assertTrue(state.fullAod)
        assertFalse(state.chargingWakeStandby)

        var sleepRequests = 0
        NotificationMediaAodStandbySystemGuards.setWakeTestOverrides(
            recentWakeReason = NotificationMediaAodStandbySystemGuards.WAKE_REASON_PLUGGED_IN,
            recentWakeReasonUptimeMs = NotificationMediaAodLyricHooker.monotonicUptimeMs(),
            lastPlugInEdgeMs = NotificationMediaAodLyricHooker.monotonicUptimeMs(),
            lastPluggedActive = true,
            sleepRequester = {
                sleepRequests++
                shadowOf(pm).setIsInteractive(false)
                true
            },
        )
        var standbyClock = 20_000L
        aodStandby.chargingMillisProviderForTest = { standbyClock }

        // 模拟息屏插电引起 SYSTEM_UI 亮屏、隐藏头图、退出 fullAod 与主动刷新，同时发送真实电量广播快照
        activity.sendStickyBroadcast(
            Intent(Intent.ACTION_BATTERY_CHANGED).apply {
                putExtra(BatteryManager.EXTRA_LEVEL, 55)
                putExtra(BatteryManager.EXTRA_SCALE, 100)
                putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_CHARGING)
                putExtra(BatteryManager.EXTRA_PLUGGED, BatteryManager.BATTERY_PLUGGED_AC)
            },
        )
        shadowOf(pm).setIsInteractive(true)
        NotificationMediaAodLyricHooker.onWakeReasonObserved(NotificationMediaAodStandbySystemGuards.WAKE_REASON_PLUGGED_IN)
        NotificationMediaAodLyricHooker.hideLockScreenOverlays()
        NotificationMediaAodLyricHooker.onFullAodTransitionStarted(entering = false, fromDesktop = false)
        NotificationMediaAodLyricHooker.handleMediaHeaderVisibilityChanged(pair.first, View.VISIBLE)
        NotificationMediaAodLyricHooker.applyState(state.let { s ->
            NotificationMediaAodLyricHooker.states.entries.first { it.value === s }.key
        }, state)

        assertTrue("息屏插电亮屏后必须留守 chargingWakeStandby", state.chargingWakeStandby)
        assertSame(aodStandby, state.standbyOverlay)
        assertFalse(aodStandby.isExiting)
        assertTrue("插电唤醒留守期应自动补触发 MagSafe 充电动画", aodStandby.isChargingActiveForTest)

        // 等待 MagSafe 动画自然播完 + 350ms 延迟 -> 自动请求 goToSleep 并进入 900ms 宽限回落 Full AOD
        aodStandby.chargingMillisProviderForTest = { 20_000L + StandbyChargingTimeline().totalDurationMs + 50L }
        idle(StandbyChargingTimeline().totalDurationMs + NotificationMediaAodLyricHooker.CHARGING_WAKE_POST_COMPLETE_SLEEP_DELAY_MS + 120L)
        assertEquals("MagSafe 播完后应自动调用一次 goToSleep 回落息屏", 1, sleepRequests)
        assertFalse(state.chargingWakeStandby)
        assertTrue("回落息屏时应保留待交接宽限期无缝衔接 Full AOD", state.pendingFullAodGraceUntilMs > 0L)
        assertSame(aodStandby, state.standbyOverlay)
        NotificationMediaAodLyricHooker.onFullAodTransitionStarted(entering = true, fromDesktop = false)
        assertSame("进入 Full AOD 后原地复用同一个 StandbyOverlay 零闪烁", aodStandby, state.standbyOverlay)

        // 3. 主动按键唤醒（WAKE_REASON_POWER_BUTTON=1）立即退出 chargingWakeStandby 且不再触发自动息屏
        shadowOf(pm).setIsInteractive(true)
        NotificationMediaAodLyricHooker.onWakeReasonObserved(NotificationMediaAodStandbySystemGuards.WAKE_REASON_PLUGGED_IN)
        NotificationMediaAodLyricHooker.onFullAodTransitionStarted(entering = false, fromDesktop = false)
        assertTrue(state.chargingWakeStandby)
        NotificationMediaAodLyricHooker.onUserExplicitWakeObserved(NotificationMediaAodStandbySystemGuards.WAKE_REASON_POWER_BUTTON)
        assertFalse("主动电源键唤醒应立即退出 chargingWakeStandby", state.chargingWakeStandby)
        idle(NotificationMediaAodLyricHooker.CHARGING_WAKE_HARD_TIMEOUT_MS + 100L)
        assertEquals("主动唤醒退出后不得再误调用 goToSleep", 1, sleepRequests)

        // 4. 若极端无播完回调，4500ms 硬超时兜底仍自动回落息屏
        shadowOf(pm).setIsInteractive(false)
        NotificationMediaAodLyricHooker.onFullAodTransitionStarted(entering = true, fromDesktop = false)
        idle(20L)
        shadowOf(pm).setIsInteractive(true)
        NotificationMediaAodLyricHooker.onFullAodTransitionStarted(entering = false, fromDesktop = false)
        assertTrue(state.chargingWakeStandby)
        state.standbyOverlay?.cancelCharging()
        idle(NotificationMediaAodLyricHooker.CHARGING_WAKE_HARD_TIMEOUT_MS + 100L)
        assertEquals("4500ms 硬超时兜底必须自动调用 goToSleep", 2, sleepRequests)

        // 5. Full AOD 息屏拔电带来 WAKE_REASON_PLUGGED_IN=3：原地保留 Standby、不弹充电环，250ms 后自动 goToSleep 回落 Full AOD（不退回锁屏）
        activity.sendStickyBroadcast(
            Intent(Intent.ACTION_BATTERY_CHANGED).apply {
                putExtra(BatteryManager.EXTRA_LEVEL, 55)
                putExtra(BatteryManager.EXTRA_SCALE, 100)
                putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_DISCHARGING)
                putExtra(BatteryManager.EXTRA_PLUGGED, 0)
            },
        )
        val unplugBaseMs = NotificationMediaAodLyricHooker.monotonicUptimeMs()
        NotificationMediaAodStandbySystemGuards.setWakeTestOverrides(
            recentWakeReason = NotificationMediaAodStandbySystemGuards.WAKE_REASON_PLUGGED_IN,
            recentWakeReasonUptimeMs = unplugBaseMs,
            lastUnplugEdgeMs = unplugBaseMs,
            lastPluggedActive = false,
            sleepRequester = {
                sleepRequests++
                shadowOf(pm).setIsInteractive(false)
                true
            },
        )
        shadowOf(pm).setIsInteractive(false)
        NotificationMediaAodLyricHooker.onFullAodTransitionStarted(entering = true, fromDesktop = false)
        idle(20L)
        val unplugAodStandby = state.standbyOverlay!!
        shadowOf(pm).setIsInteractive(true)
        NotificationMediaAodLyricHooker.onFullAodTransitionStarted(entering = false, fromDesktop = false)
        assertTrue("息屏拔电亮屏应原地留守 chargingWakeStandby", state.chargingWakeStandby)
        assertTrue("拔电回落应标记 chargingWakeForUnplug=true", state.chargingWakeForUnplug)
        assertFalse("拔电亮屏不得播 MagSafe 充电动画", unplugAodStandby.isChargingActiveForTest)
        assertSame(unplugAodStandby, state.standbyOverlay)
        assertFalse(unplugAodStandby.isExiting)
        idle(NotificationMediaAodLyricHooker.UNPLUG_WAKE_RETURN_SLEEP_DELAY_MS + 100L)
        assertEquals("拔电留守 250ms 后应自动 goToSleep 回落息屏", 3, sleepRequests)
        assertFalse(state.chargingWakeStandby)
        assertFalse(state.chargingWakeForUnplug)
        assertTrue("拔电回落息屏应保留待交接宽限期无缝衔接 Full AOD", state.pendingFullAodGraceUntilMs > 0L)
        NotificationMediaAodLyricHooker.onFullAodTransitionStarted(entering = true, fromDesktop = false)
        assertSame("拔电回落 Full AOD 原地复用同一个 StandbyOverlay 零退场闪烁", unplugAodStandby, state.standbyOverlay)

        // 6. 插电唤醒播放 MagSafe 充电动画途中拔掉充电线 -> 取消充电层并在 250ms 后自动息屏回落 Full AOD
        activity.sendStickyBroadcast(
            Intent(Intent.ACTION_BATTERY_CHANGED).apply {
                putExtra(BatteryManager.EXTRA_LEVEL, 55)
                putExtra(BatteryManager.EXTRA_SCALE, 100)
                putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_CHARGING)
                putExtra(BatteryManager.EXTRA_PLUGGED, BatteryManager.BATTERY_PLUGGED_AC)
            },
        )
        val plugMidBaseMs = NotificationMediaAodLyricHooker.monotonicUptimeMs()
        NotificationMediaAodStandbySystemGuards.setWakeTestOverrides(
            recentWakeReason = NotificationMediaAodStandbySystemGuards.WAKE_REASON_PLUGGED_IN,
            recentWakeReasonUptimeMs = plugMidBaseMs,
            lastPlugInEdgeMs = plugMidBaseMs,
            lastPluggedActive = true,
            sleepRequester = {
                sleepRequests++
                shadowOf(pm).setIsInteractive(false)
                true
            },
        )
        shadowOf(pm).setIsInteractive(true)
        NotificationMediaAodLyricHooker.onFullAodTransitionStarted(entering = false, fromDesktop = false)
        assertTrue(state.chargingWakeStandby)
        assertFalse(state.chargingWakeForUnplug)
        assertTrue(unplugAodStandby.isChargingActiveForTest)
        activity.sendStickyBroadcast(
            Intent(Intent.ACTION_BATTERY_CHANGED).apply {
                putExtra(BatteryManager.EXTRA_LEVEL, 55)
                putExtra(BatteryManager.EXTRA_SCALE, 100)
                putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_DISCHARGING)
                putExtra(BatteryManager.EXTRA_PLUGGED, 0)
            },
        )
        NotificationMediaAodStandbySystemGuards.setWakeTestOverrides(
            recentWakeReason = NotificationMediaAodStandbySystemGuards.WAKE_REASON_PLUGGED_IN,
            recentWakeReasonUptimeMs = plugMidBaseMs,
            lastUnplugEdgeMs = NotificationMediaAodLyricHooker.monotonicUptimeMs(),
            lastPluggedActive = false,
            sleepRequester = {
                sleepRequests++
                shadowOf(pm).setIsInteractive(false)
                true
            },
        )
        NotificationMediaAodLyricHooker.dispatchStandbyChargingEvent(
            levelPercent = 55,
            status = BatteryManager.BATTERY_STATUS_DISCHARGING,
            plugged = 0,
            wireState = StandbyChargingPolicy.MIUI_WIRE_STATE_DISCONNECTED,
            fromControllerHook = true,
        )
        assertFalse("充电动画途中拔电应立即收起充电动画", unplugAodStandby.isChargingActiveForTest)
        assertTrue("充电动画途中拔电应原地留守并转入拔电自动息屏回落", state.chargingWakeStandby && state.chargingWakeForUnplug)
        idle(NotificationMediaAodLyricHooker.UNPLUG_WAKE_RETURN_SLEEP_DELAY_MS + 100L)
        assertEquals("充电途中拔电 250ms 后应自动 goToSleep 回落 Full AOD", 4, sleepRequests)

        // 7. 亮屏手动 Standby 下拔电不自动熄屏；且用户手动按键唤醒时立即退出不自动熄屏
        state.chargingWakeStandby = false
        state.chargingWakeForUnplug = false
        state.manualLockScreenStandby = true
        NotificationMediaAodLyricHooker.dispatchStandbyChargingEvent(
            levelPercent = 55,
            status = BatteryManager.BATTERY_STATUS_DISCHARGING,
            plugged = 0,
            wireState = StandbyChargingPolicy.MIUI_WIRE_STATE_DISCONNECTED,
            fromControllerHook = true,
        )
        idle(NotificationMediaAodLyricHooker.UNPLUG_WAKE_RETURN_SLEEP_DELAY_MS + 100L)
        assertEquals("手动 Standby 拔电绝不自动息屏", 4, sleepRequests)
    }

    @Test
    fun `charging overlay ignores duplicate same-level progress across ENTER to HOLD updates labels and smoothly bridges real level changes`() {
        val (_, state, pair) = setupManualStandbyHarness(playing = true)
        assertTrue(pair.first.performClick())
        val standby = state.standbyOverlay!!
        standby.hostContainer.measure(
            View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2670, View.MeasureSpec.EXACTLY),
        )
        standby.hostContainer.layout(0, 0, 1200, 2670)
        idle(StandbyAodPolicy.ENTER_TOTAL_DURATION_MS + 100L)

        var uptime = 10_000L
        standby.chargingMillisProviderForTest = { uptime }
        standby.localeOverrideForTest = java.util.Locale.US

        // 1. 复现 80% 充电入场并在 1000ms（扫弧中段）收到广播与控制器重复 80% 回调
        standby.handleChargingEvent(
            levelPercent = 80,
            status = BatteryManager.BATTERY_STATUS_CHARGING,
            plugged = BatteryManager.BATTERY_PLUGGED_AC,
            wireState = 0,
            fromControllerHook = true,
        )
        idle(1_000L)
        assertFalse("首帧可见后不得继续挂起 OnPreDraw", standby.isChargingPendingFirstFrameForTest)
        val progressAt1000 = standby.currentChargingFrameForTest.displayedProgress
        assertTrue("1000ms 应处于 1300ms 扫弧中段 (actual=$progressAt1000)", progressAt1000 in 0.20f..0.75f)

        // 1000ms 重复 80% 回调（广播 + 控制器）与超过 1500ms 防抖窗的控制器重复回调均不得重置或回退
        standby.handleChargingEvent(
            levelPercent = 80,
            status = BatteryManager.BATTERY_STATUS_CHARGING,
            plugged = BatteryManager.BATTERY_PLUGGED_AC,
            wireState = 0,
            fromControllerHook = false,
        )
        standby.handleChargingEvent(
            levelPercent = 80,
            status = BatteryManager.BATTERY_STATUS_CHARGING,
            plugged = BatteryManager.BATTERY_PLUGGED_AC,
            wireState = 0,
            fromControllerHook = true,
        )
        assertEquals(progressAt1000, standby.currentChargingFrameForTest.displayedProgress, 0.001f)

        // 跨越 1700ms (ENTER -> HOLD) 逐段采样：绝不回退、绝不突跳、绝不二次补跑
        var prevProgress = progressAt1000
        repeat(18) { step ->
            idle(50L)
            if (step == 10) {
                // 在 1500ms+ 防抖窗外再次送达同电量 80% 控制器回调与文案语言切换，文案照常刷新但进度零重置
                uptime += 1_600L
                standby.localeOverrideForTest = java.util.Locale.SIMPLIFIED_CHINESE
                standby.handleChargingEvent(
                    levelPercent = 80,
                    status = BatteryManager.BATTERY_STATUS_CHARGING,
                    plugged = BatteryManager.BATTERY_PLUGGED_AC,
                    wireState = 0,
                    fromControllerHook = true,
                )
                assertEquals("已充电", standby.root.chargingLayer.chargingCanvas.labelTextView.text.toString())
            }
            val current = standby.currentChargingFrameForTest
            assertTrue("进度必须单调不回退: prev=$prevProgress, cur=${current.displayedProgress}", current.displayedProgress >= prevProgress - 0.0001f)
            assertEquals("同电量重复回调不得重播入场缩放", 1f, current.ringScale, 0.001f)
            prevProgress = current.displayedProgress
        }
        assertEquals(StandbyChargingPhase.HOLD, standby.currentChargingFrameForTest.phase)
        assertEquals(0.80f, standby.currentChargingFrameForTest.displayedProgress, 0.001f)

        // 2. HOLD 期真实电量变化 80% -> 82%：从当前画面 0.80 平滑过渡至 0.82
        standby.handleChargingEvent(
            levelPercent = 82,
            status = BatteryManager.BATTERY_STATUS_CHARGING,
            plugged = BatteryManager.BATTERY_PLUGGED_AC,
            wireState = 0,
            fromControllerHook = false,
        )
        assertEquals("82%", standby.root.chargingLayer.chargingCanvas.percentTextView.text.toString())
        idle(240L)
        val midTransition = standby.currentChargingFrameForTest.displayedProgress
        assertTrue("HOLD 期真实涨电 240ms 应平滑走在 0.80..0.82 中间 ($midTransition)", midTransition > 0.801f && midTransition < 0.819f)
        idle(300L)
        assertEquals(0.82f, standby.currentChargingFrameForTest.displayedProgress, 0.001f)

        // 等待自然播完收口，然后验证 ENTER 中段真实涨电（99% + FULL -> 100%）跨 ENTER -> HOLD 无回退
        idle(StandbyChargingPolicy.EXIT_DURATION_MS + 1_200L)
        assertFalse(standby.isChargingActiveForTest)

        uptime += 2_000L
        standby.handleChargingEvent(
            levelPercent = 98,
            status = BatteryManager.BATTERY_STATUS_CHARGING,
            plugged = BatteryManager.BATTERY_PLUGGED_AC,
            wireState = 0,
            fromControllerHook = true,
        )
        idle(1_550L)
        val beforeFullChange = standby.currentChargingFrameForTest.displayedProgress
        standby.handleChargingEvent(
            levelPercent = 99,
            status = BatteryManager.BATTERY_STATUS_FULL,
            plugged = BatteryManager.BATTERY_PLUGGED_AC,
            wireState = 0,
            fromControllerHook = false,
        )
        assertEquals("100%", standby.root.chargingLayer.chargingCanvas.percentTextView.text.toString())
        assertEquals("已充满", standby.root.chargingLayer.chargingCanvas.labelTextView.text.toString())
        var prevFull = beforeFullChange
        repeat(14) {
            idle(50L)
            val frame = standby.currentChargingFrameForTest
            assertTrue("跨 ENTER->HOLD 真实涨电不得回退: prev=$prevFull, cur=${frame.displayedProgress}", frame.displayedProgress >= prevFull - 0.0001f)
            prevFull = frame.displayedProgress
        }
        assertEquals(StandbyChargingPhase.HOLD, standby.currentChargingFrameForTest.phase)
        assertEquals(1.0f, standby.currentChargingFrameForTest.displayedProgress, 0.001f)
    }

    @Test
    fun `charging animation starts on actual visible OnPreDraw without advancing while invisible or leaking after cancel`() {
        val (_, state, pair) = setupManualStandbyHarness(playing = true)
        assertTrue(pair.first.performClick())
        val standby = state.standbyOverlay!!
        standby.hostContainer.measure(
            View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2670, View.MeasureSpec.EXACTLY),
        )
        standby.hostContainer.layout(0, 0, 1200, 2670)
        idle(StandbyAodPolicy.ENTER_TOTAL_DURATION_MS + 100L)

        // 1. 宿主不可见（root.isShown == false）时触发插电：不得吞掉 TRIGGER 边沿也不得启动动画
        standby.root.visibility = View.INVISIBLE
        standby.handleChargingEvent(
            levelPercent = 70,
            status = BatteryManager.BATTERY_STATUS_CHARGING,
            plugged = BatteryManager.BATTERY_PLUGGED_AC,
            wireState = 0,
            fromControllerHook = true,
        )
        assertFalse("root 不可见时不得激活充电动画", standby.isChargingActiveForTest)

        // 2. 宿主恢复可见但屏幕仍处于 STATE_OFF（模拟息屏插电唤醒首帧尚未亮屏）：
        //    挂起等待首帧 OnPreDraw，300ms 延迟内 0ms 消耗（停在 45% 起点且透明度 0）
        standby.root.visibility = View.VISIBLE
        val display = standby.root.display
        assertNotNull(display)
        shadowOf(display!!).setState(Display.STATE_OFF)
        standby.handleChargingEvent(
            levelPercent = 70,
            status = BatteryManager.BATTERY_STATUS_CHARGING,
            plugged = BatteryManager.BATTERY_PLUGGED_AC,
            wireState = 0,
            fromControllerHook = true,
        )
        assertTrue("此前不可见触发未吞边沿，恢复可见后应成功挂载充电覆盖层", standby.isChargingActiveForTest)
        assertTrue("屏幕尚未可见时必须等待首帧 OnPreDraw", standby.isChargingPendingFirstFrameForTest)
        assertEquals(0.45f, standby.currentChargingFrameForTest.ringScale, 0.001f)
        assertEquals(0f, standby.currentChargingFrameForTest.ringAlpha, 0.001f)

        idle(300L)
        assertTrue("不可见延迟 300ms 期间仍不得消耗动画时长", standby.isChargingPendingFirstFrameForTest)
        assertEquals(0.45f, standby.currentChargingFrameForTest.ringScale, 0.001f)
        assertEquals(0f, standby.currentChargingFrameForTest.ringAlpha, 0.001f)
        assertEquals(0f, standby.currentChargingFrameForTest.displayedProgress, 0.001f)

        // 3. 等待首帧期间拔电取消：必须彻底清除挂起监听与视图，之后亮屏重绘也不得残留起播
        standby.handleChargingEvent(
            levelPercent = 70,
            status = BatteryManager.BATTERY_STATUS_DISCHARGING,
            plugged = 0,
            wireState = StandbyChargingPolicy.MIUI_WIRE_STATE_DISCONNECTED,
            fromControllerHook = false,
        )
        assertFalse(standby.isChargingPendingFirstFrameForTest)
        assertFalse(standby.isChargingActiveForTest)
        assertEquals(View.GONE, standby.root.chargingLayer.visibility)

        shadowOf(display).setState(Display.STATE_ON)
        standby.root.chargingLayer.invalidate()
        standby.root.chargingLayer.viewTreeObserver.dispatchOnPreDraw()
        idle(300L)
        assertFalse("取消后即使亮屏重绘也不得幽灵起播", standby.isChargingActiveForTest)
        assertEquals(View.GONE, standby.root.chargingLayer.visibility)

        // 4. 再度在 STATE_OFF 触发充电后亮屏 STATE_ON 触发可见首帧：完整从 0ms 起播
        shadowOf(display).setState(Display.STATE_OFF)
        standby.handleChargingEvent(
            levelPercent = 75,
            status = BatteryManager.BATTERY_STATUS_CHARGING,
            plugged = BatteryManager.BATTERY_PLUGGED_AC,
            wireState = 0,
            fromControllerHook = true,
        )
        assertTrue(standby.isChargingPendingFirstFrameForTest)
        idle(200L)
        assertEquals(0.45f, standby.currentChargingFrameForTest.ringScale, 0.001f)

        shadowOf(display).setState(Display.STATE_ON)
        standby.root.chargingLayer.invalidate()
        idle(16L)
        standby.root.chargingLayer.viewTreeObserver.dispatchOnPreDraw()
        assertFalse("屏幕可见首帧后正式起播", standby.isChargingPendingFirstFrameForTest)

        idle(128L)
        val startedFrame = standby.currentChargingFrameForTest
        assertTrue("起播后圆环可见并正在放大 (alpha=${startedFrame.ringAlpha})", startedFrame.ringAlpha > 0.85f)
        assertTrue("起播后圆环处于放大段 (scale=${startedFrame.ringScale})", startedFrame.ringScale in 0.55f..0.90f)
        idle(StandbyChargingPolicy.TOTAL_DURATION_MS + 100L)
        assertFalse(standby.isChargingActiveForTest)
    }

    private class FakeReplugBatteryStatus(
        @JvmField var level: Int,
        @JvmField var status: Int,
        @JvmField var plugged: Int,
        @JvmField var wireState: Int,
    )

    private class FakeReplugChargeController(
        @JvmField var mBatteryStatus: FakeReplugBatteryStatus,
    )

    @Test
    fun `replugging after Full AOD unplug does not let stale MiuiChargeController or wake reason 3 cancel charging animation into unplug sleep`() {
        val pm = activity.getSystemService(PowerManager::class.java)!!
        val km = activity.getSystemService(KeyguardManager::class.java)!!
        shadowOf(pm).setIsInteractive(false)
        shadowOf(km).setKeyguardLocked(true)

        val (_, state, _) = setupManualStandbyHarness(playing = true, interactive = false)
        var sleepRequests = 0
        val staleMcc = FakeReplugChargeController(
            mBatteryStatus = FakeReplugBatteryStatus(
                level = 64,
                status = BatteryManager.BATTERY_STATUS_CHARGING,
                plugged = BatteryManager.BATTERY_PLUGGED_AC,
                wireState = 11,
            ),
        )
        NotificationMediaAodStandbySystemGuards.setHostInstancesForTest(miuiChargeController = staleMcc)
        NotificationMediaAodStandbySystemGuards.setWakeTestOverrides(
            sleepRequester = {
                sleepRequests++
                shadowOf(pm).setIsInteractive(false)
                true
            },
        )

        // 0. 处于 Full AOD Standby 中
        NotificationMediaAodLyricHooker.onFullAodTransitionStarted(entering = true, fromDesktop = false)
        idle(20L)
        val standby = state.standbyOverlay!!
        var clockMs = 47_000L
        standby.chargingMillisProviderForTest = { clockMs }

        // 1. 47.057 拔电 -> checkBatteryStatus 更新为 status=3, plugged=0, wireState=-1 并产生拔电唤醒 reason=3
        val unplugStatus = FakeReplugBatteryStatus(
            level = 64,
            status = BatteryManager.BATTERY_STATUS_DISCHARGING,
            plugged = 0,
            wireState = StandbyChargingPolicy.MIUI_WIRE_STATE_DISCONNECTED,
        )
        staleMcc.mBatteryStatus = unplugStatus
        NotificationMediaAodStandbySystemGuards.handleCheckBatteryStatus(staleMcc, unplugStatus)
        activity.sendStickyBroadcast(
            Intent(Intent.ACTION_BATTERY_CHANGED).apply {
                putExtra(BatteryManager.EXTRA_LEVEL, 64)
                putExtra(BatteryManager.EXTRA_SCALE, 100)
                putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_DISCHARGING)
                putExtra(BatteryManager.EXTRA_PLUGGED, 0)
            },
        )
        idle(17L)
        clockMs += 17L
        shadowOf(pm).setIsInteractive(true)
        NotificationMediaAodStandbySystemGuards.handleKeyguardLifecycleMessage(
            handlerInstance = null,
            what = NotificationMediaAodStandbySystemGuards.MSG_STARTED_WAKING_UP,
            arg1 = NotificationMediaAodStandbySystemGuards.WAKE_REASON_PLUGGED_IN,
        )
        NotificationMediaAodLyricHooker.onFullAodTransitionStarted(entering = false, fromDesktop = false)
        assertTrue(state.chargingWakeForUnplug)

        idle(NotificationMediaAodLyricHooker.UNPLUG_WAKE_RETURN_SLEEP_DELAY_MS + 60L)
        clockMs += NotificationMediaAodLyricHooker.UNPLUG_WAKE_RETURN_SLEEP_DELAY_MS + 60L
        assertEquals(1, sleepRequests)
        NotificationMediaAodLyricHooker.onFullAodTransitionStarted(entering = true, fromDesktop = false)
        idle(20L)
        assertFalse(state.chargingWakeStandby)

        // 2. 4.2 秒后重新插线（复现 250250-events.log 51.010 -> 51.365 时序）：
        //    先到 ACTION_BATTERY_CHANGED(status=2, plug=0)，再亮屏与 plug=1 广播；
        //    此时 MiuiChargeController.mBatteryStatus 尚未更新（仍为 4.2 秒前的 unplugStatus）！
        idle(4_000L)
        clockMs += 4_000L
        activity.sendStickyBroadcast(
            Intent(Intent.ACTION_BATTERY_CHANGED).apply {
                putExtra(BatteryManager.EXTRA_LEVEL, 64)
                putExtra(BatteryManager.EXTRA_SCALE, 100)
                putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_CHARGING)
                putExtra(BatteryManager.EXTRA_PLUGGED, 0)
            },
        )
        idle(20L)
        clockMs += 20L
        assertTrue("再插首条 status=2 广播应启动 Standby 充电动画", standby.isChargingActiveForTest)

        idle(150L)
        clockMs += 150L
        shadowOf(pm).setIsInteractive(true)
        activity.sendStickyBroadcast(
            Intent(Intent.ACTION_BATTERY_CHANGED).apply {
                putExtra(BatteryManager.EXTRA_LEVEL, 64)
                putExtra(BatteryManager.EXTRA_SCALE, 100)
                putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_CHARGING)
                putExtra(BatteryManager.EXTRA_PLUGGED, BatteryManager.BATTERY_PLUGGED_AC)
            },
        )
        NotificationMediaAodStandbySystemGuards.handleKeyguardLifecycleMessage(
            handlerInstance = null,
            what = NotificationMediaAodStandbySystemGuards.MSG_STARTED_WAKING_UP,
            arg1 = NotificationMediaAodStandbySystemGuards.WAKE_REASON_PLUGGED_IN,
        )
        idle(20L)
        clockMs += 20L
        NotificationMediaAodLyricHooker.onFullAodTransitionStarted(entering = false, fromDesktop = false)

        // 核心断言：绝不能误判成 chargingWakeForUnplug 或在 230ms 取消充电动画，也不能在 250ms 提前睡回 AOD
        assertFalse(
            "再插电存在更新的插电证据时，绝不能用 4.2s 前拔电快照进入 chargingWakeForUnplug",
            state.chargingWakeForUnplug,
        )
        assertTrue("再插电唤醒必须停留在插电留守 Standby 态", state.chargingWakeStandby)
        assertTrue("再插电充电动画必须继续播放而不能一闪而过被取消", standby.isChargingActiveForTest)

        idle(350L)
        clockMs += 350L
        assertEquals("再插电未播完前不得被旧拔电睡眠任务误杀 goToSleep", 1, sleepRequests)
        assertTrue("350ms 后充电动画仍应持续播放", standby.isChargingActiveForTest)

        // 3. 随后迟到的 checkBatteryStatus(status=2, plugged=1, wireState=11) 到来，继续平滑播完再回落息屏
        val latePlugStatus = FakeReplugBatteryStatus(
            level = 64,
            status = BatteryManager.BATTERY_STATUS_CHARGING,
            plugged = BatteryManager.BATTERY_PLUGGED_AC,
            wireState = 11,
        )
        staleMcc.mBatteryStatus = latePlugStatus
        NotificationMediaAodStandbySystemGuards.handleCheckBatteryStatus(staleMcc, latePlugStatus)
        assertTrue(standby.isChargingActiveForTest)
        assertFalse(state.chargingWakeForUnplug)
    }

    @Test
    fun `rapid unplug then replug cancels stale unplug sleep task, supports reversed unplug callbacks, and stops mid-animation unplug cleanly`() {
        val pm = activity.getSystemService(PowerManager::class.java)!!
        val km = activity.getSystemService(KeyguardManager::class.java)!!
        shadowOf(km).setKeyguardLocked(true)

        val (_, state, _) = setupManualStandbyHarness(playing = true, interactive = false)
        var sleepRequests = 0
        val mcc = FakeReplugChargeController(
            mBatteryStatus = FakeReplugBatteryStatus(
                level = 72,
                status = BatteryManager.BATTERY_STATUS_CHARGING,
                plugged = BatteryManager.BATTERY_PLUGGED_AC,
                wireState = 11,
            ),
        )
        NotificationMediaAodStandbySystemGuards.setHostInstancesForTest(miuiChargeController = mcc)
        NotificationMediaAodStandbySystemGuards.setWakeTestOverrides(
            sleepRequester = {
                sleepRequests++
                shadowOf(pm).setIsInteractive(false)
                true
            },
        )

        NotificationMediaAodLyricHooker.onFullAodTransitionStarted(entering = true, fromDesktop = false)
        idle(20L)
        val standby = state.standbyOverlay!!
        var clockMs = 60_000L
        standby.chargingMillisProviderForTest = { clockMs }

        // 1. 拔电进入 chargingWakeForUnplug（挂上 250ms 自动睡眠任务）
        val unplugStatus = FakeReplugBatteryStatus(
            level = 72,
            status = BatteryManager.BATTERY_STATUS_DISCHARGING,
            plugged = 0,
            wireState = StandbyChargingPolicy.MIUI_WIRE_STATE_DISCONNECTED,
        )
        mcc.mBatteryStatus = unplugStatus
        NotificationMediaAodStandbySystemGuards.handleCheckBatteryStatus(mcc, unplugStatus)
        activity.sendStickyBroadcast(
            Intent(Intent.ACTION_BATTERY_CHANGED).apply {
                putExtra(BatteryManager.EXTRA_LEVEL, 72)
                putExtra(BatteryManager.EXTRA_SCALE, 100)
                putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_DISCHARGING)
                putExtra(BatteryManager.EXTRA_PLUGGED, 0)
            },
        )
        shadowOf(pm).setIsInteractive(true)
        NotificationMediaAodStandbySystemGuards.handleKeyguardLifecycleMessage(
            handlerInstance = null,
            what = NotificationMediaAodStandbySystemGuards.MSG_STARTED_WAKING_UP,
            arg1 = NotificationMediaAodStandbySystemGuards.WAKE_REASON_PLUGGED_IN,
        )
        NotificationMediaAodLyricHooker.onFullAodTransitionStarted(entering = false, fromDesktop = false)
        assertTrue(state.chargingWakeStandby && state.chargingWakeForUnplug)

        // 2. 100ms 后在 250ms 睡眠任务尚未触发前立即重插（逆向恢复 plug-in，再伴随同电量重复回调）
        idle(100L)
        clockMs += 100L
        val replugStatus = FakeReplugBatteryStatus(
            level = 72,
            status = BatteryManager.BATTERY_STATUS_CHARGING,
            plugged = BatteryManager.BATTERY_PLUGGED_AC,
            wireState = 11,
        )
        mcc.mBatteryStatus = replugStatus
        NotificationMediaAodStandbySystemGuards.handleCheckBatteryStatus(mcc, replugStatus)
        NotificationMediaAodStandbySystemGuards.handleShowChargeAnimation(mcc)
        assertFalse("重插后必须撤销 chargingWakeForUnplug 并取消旧睡眠任务", state.chargingWakeForUnplug)
        assertTrue("重插后必须保持在插电 chargingWakeStandby", state.chargingWakeStandby)
        assertTrue("重插后应正常启动 MagSafe 充电动画", standby.isChargingActiveForTest)

        // 跨过原本 250ms 拔电睡眠死线，旧任务绝不能误杀重插；重复同电量回调不重播
        idle(220L)
        clockMs += 220L
        assertEquals("旧拔电睡眠任务不得误杀重插", 0, sleepRequests)
        assertTrue(standby.isChargingActiveForTest)
        val midProgress = standby.currentChargingFrameForTest.displayedProgress
        NotificationMediaAodStandbySystemGuards.handleCheckBatteryStatus(mcc, replugStatus)
        assertEquals(midProgress, standby.currentChargingFrameForTest.displayedProgress, 0.05f)

        // 3. 相反回调顺序下的真实中途拔线：system sticky 广播仍滞留为充电中时，checkBatteryStatus(unplug) 率先到达，仍应取消充电并 250ms 留守回落
        activity.sendStickyBroadcast(
            Intent(Intent.ACTION_BATTERY_CHANGED).apply {
                putExtra(BatteryManager.EXTRA_LEVEL, 72)
                putExtra(BatteryManager.EXTRA_SCALE, 100)
                putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_CHARGING)
                putExtra(BatteryManager.EXTRA_PLUGGED, BatteryManager.BATTERY_PLUGGED_AC)
            },
        )
        idle(10L)
        clockMs += 10L
        mcc.mBatteryStatus = unplugStatus
        NotificationMediaAodStandbySystemGuards.handleCheckBatteryStatus(mcc, unplugStatus)
        assertFalse("动画途中真实拔线必须立即取消充电动画", standby.isChargingActiveForTest)
        assertTrue("真实拔线仍需进入 chargingWakeForUnplug 留守回落", state.chargingWakeForUnplug)
        idle(NotificationMediaAodLyricHooker.UNPLUG_WAKE_RETURN_SLEEP_DELAY_MS + 60L)
        clockMs += NotificationMediaAodLyricHooker.UNPLUG_WAKE_RETURN_SLEEP_DELAY_MS + 60L
        assertEquals("动画途中真实拔线应在 250ms 后自动息屏回落", 1, sleepRequests)
    }

    @Test
    fun `auto orientation listener lifecycle rotates all five layers on mismatch without recreating flow renderer`() {
        val createdRenderers = mutableListOf<AppleLyricsFlowRenderer>()
        val releasedRenderers = mutableListOf<AppleLyricsFlowRenderer>()
        AppleLyricsFlowRenderer.onLifecycleForTest = { renderer, created ->
            if (created) createdRenderers += renderer else releasedRenderers += renderer
        }

        prefs.edit().remove(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ORIENTATION).commit()
        val styleAuto = lockScreenAodTextStyle(prefs).copy(
            lockScreenStyle = RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
        )
        assertEquals(RootConstants.AOD_STANDBY_ORIENTATION_AUTO, styleAuto.standbyOrientationMode)

        LyriconDataBridge.updateSong(
            Song(
                id = "orient-song",
                name = "Orientation Test",
                artist = "Tester",
                lyrics = listOf(RichLyricLine(begin = 0, end = 5_000, text = "Line one")),
            ),
        )
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            val timeline = LyriconDataBridge.timelineSnapshot()
            val (prepared, activeIndex) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
                timeline = timeline,
                style = styleAuto,
                playerPackageName = "com.example.music",
                context = activity,
                prefsOverride = prefs,
            )

            // 首次无传感器数据时按当前竖屏容器方向（1080x2400，0°）排版并启动传感器监听。
            standby.bind(
                title = "Orientation Test",
                artist = "Tester",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = testCoverDrawable(Color.BLUE),
                timeline = timeline,
                preparedLines = prepared,
                activeIndex = activeIndex,
                style = styleAuto,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            rootContainer.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            rootContainer.layout(0, 0, 1080, 2400)

            assertTrue("自动模式在挂载可见时必须启用方向监听", standby.isOrientationListenerEnabledForTest)
            assertEquals(0f, standby.root.landscapeCanvas.rotation, 0.001f)
            assertEquals(1080, standby.root.landscapeCanvas.width)
            assertEquals(2400, standby.root.landscapeCanvas.height)
            assertEquals(1, createdRenderers.size)

            // 锁屏旋转被系统锁在 ROTATION_0 竖屏窗口，此时设备横持左抬 (270°) ->
            // 背景流光层（morphFrame.landscapeCanvas）锁定正立竖屏 0°/1080x2400，其余四层同源切为 +90° 横屏，不重建媒体/流光。
            standby.root.notificationLayer.visibility = View.VISIBLE
            standby.root.chargingLayer.visibility = View.VISIBLE
            standby.root.notifySensorOrientationForTest(270)
            rootContainer.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            rootContainer.layout(0, 0, 1080, 2400)

            assertEquals(0f, standby.root.landscapeCanvas.rotation, 0.001f)
            assertEquals(1080, standby.root.landscapeCanvas.width)
            assertEquals(2400, standby.root.landscapeCanvas.height)
            assertEquals(90f, standby.root.heroCoverLayer.heroCanvas.rotation, 0.001f)
            assertEquals(90f, standby.root.contentMorphFrame.landscapeCanvas.rotation, 0.001f)
            assertEquals(90f, standby.root.notificationLayer.notificationCanvas.rotation, 0.001f)
            assertEquals(90f, standby.root.chargingLayer.chargingCanvas.rotation, 0.001f)
            assertEquals(2400, standby.root.heroCoverLayer.heroCanvas.width)
            assertEquals(1080, standby.root.heroCoverLayer.heroCanvas.height)
            assertEquals(1, createdRenderers.size)
            assertEquals(0, releasedRenderers.size)

            // 未知 (-1) 必须保持最近有效方向（90°）。
            standby.root.notifySensorOrientationForTest(-1)
            assertEquals(90f, standby.root.heroCoverLayer.heroCanvas.rotation, 0.001f)
            assertEquals(0f, standby.root.landscapeCanvas.rotation, 0.001f)

            // 切至固定竖屏时立刻注销监听并切回 0° 竖屏。
            standby.bind(
                title = "Orientation Test",
                artist = "Tester",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = testCoverDrawable(Color.BLUE),
                timeline = timeline,
                preparedLines = prepared,
                activeIndex = activeIndex,
                style = styleAuto.copy(standbyOrientationMode = RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT),
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            rootContainer.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            rootContainer.layout(0, 0, 1080, 2400)
            assertFalse("切换到固定方向后必须注销方向监听", standby.isOrientationListenerEnabledForTest)
            assertEquals(0f, standby.root.landscapeCanvas.rotation, 0.001f)

            // 切回自动并不可见/退出时同样注销监听。
            standby.bind(
                title = "Orientation Test",
                artist = "Tester",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = testCoverDrawable(Color.BLUE),
                timeline = timeline,
                preparedLines = prepared,
                activeIndex = activeIndex,
                style = styleAuto,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            assertTrue(standby.isOrientationListenerEnabledForTest)
            standby.root.visibility = View.INVISIBLE
            standby.onHostVisibilityChanged(false)
            assertFalse("不可见时必须注销方向监听", standby.isOrientationListenerEnabledForTest)
            standby.root.visibility = View.VISIBLE
            standby.onHostVisibilityChanged(true)
            assertTrue(standby.isOrientationListenerEnabledForTest)
            standby.animateExit(onFinished = {})
            assertFalse("退场时必须注销方向监听", standby.isOrientationListenerEnabledForTest)
        } finally {
            standby.release()
            assertFalse(standby.isOrientationListenerEnabledForTest)
        }
    }

    @Test
    fun `portrait transposed static and top full bleed 4 over 3 dynamic layout transitions with morph and overlays`() {
        prefs.edit()
            .remove(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ORIENTATION)
            .putInt(
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_ANIMATED_COVER,
                RootConstants.AOD_STANDBY_ANIMATED_COVER_OFF,
            )
            .commit()
        val styleStatic = lockScreenAodTextStyle(prefs).copy(
            lockScreenStyle = RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
            standbyOrientationMode = RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT,
            standbyAnimatedCoverMode = RootConstants.AOD_STANDBY_ANIMATED_COVER_OFF,
        )
        LyriconDataBridge.updateSong(
            Song(
                id = "portrait-final-song",
                name = "Portrait Final",
                artist = "Tester",
                lyrics = listOf(
                    RichLyricLine(begin = 0, end = 4_000, text = "Portrait line one"),
                    RichLyricLine(begin = 4_000, end = 8_000, text = "Portrait line two"),
                ),
            ),
        )
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            val timeline = LyriconDataBridge.timelineSnapshot()
            val (prepared, activeIndex) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
                timeline = timeline,
                style = styleStatic,
                playerPackageName = "com.example.music",
                context = activity,
                prefsOverride = prefs,
            )

            // 1. 静态模式：横屏布局坐标旋转 90° 后居中圆角方形封面 + 下方歌曲信息与歌词。
            standby.bind(
                title = "Portrait Final",
                artist = "Tester",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = testCoverDrawable(Color.MAGENTA),
                timeline = timeline,
                preparedLines = prepared,
                activeIndex = activeIndex,
                style = styleStatic,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            rootContainer.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            rootContainer.layout(0, 0, 1080, 2400)

            assertEquals(1080, standby.root.landscapeCanvas.width)
            assertEquals(2400, standby.root.landscapeCanvas.height)
            assertEquals(0f, standby.root.landscapeCanvas.rotation, 0.001f)
            assertEquals(standby.coverCard.width, standby.coverCard.height)
            assertTrue(standby.coverCard.left > 0)
            assertTrue(standby.coverCard.top > 0)
            assertTrue(standby.rightPanel.top > standby.coverCard.bottom)

            // 2. 动态模式（ALWAYS）：x=0, y=0 顶部全出血画幅（W x 4W/3），无圆角无边框，底部渐隐不盖字。
            standby.bind(
                title = "Portrait Final",
                artist = "Tester",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = testCoverDrawable(Color.MAGENTA),
                timeline = timeline,
                preparedLines = prepared,
                activeIndex = activeIndex,
                style = styleStatic.copy(standbyAnimatedCoverMode = RootConstants.AOD_STANDBY_ANIMATED_COVER_ALWAYS),
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            idle(StandbyAodPolicy.FULL_HEIGHT_STYLE_TRANSITION_DURATION_MS + 100L)
            rootContainer.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            rootContainer.layout(0, 0, 1080, 2400)

            val expectedStaticHeight = kotlin.math.round(1080f * StandbyAodPolicy.PORTRAIT_STATIC_BLEED_HEIGHT_MULTIPLIER).toInt()
            val expectedStaticBlurStart = 1080f * StandbyAodPolicy.PORTRAIT_STATIC_BOTTOM_BLUR_START_CORE_FRACTION
            val expectedStaticPanelTop = StandbyAodPolicy.lerp(
                expectedStaticBlurStart,
                1080f * StandbyAodPolicy.PORTRAIT_STATIC_BLEED_HEIGHT_MULTIPLIER,
                StandbyAodPolicy.PORTRAIT_DYNAMIC_PANEL_TOP_BLUR_PROGRESS,
            )
            assertEquals(0, standby.coverCard.left)
            assertEquals(0, standby.coverCard.top)
            assertEquals(1080, standby.coverCard.width)
            assertEquals(expectedStaticHeight, standby.coverCard.height)
            assertEquals(0f, standby.coverCard.elevation, 0.01f)
            val fadeLayout = standby.coverCard as StandbyCoverFadeFrameLayout
            assertEquals(1080, fadeLayout.resolvedCoreHeightPx(standby.coverCard.height))
            assertFalse("竖屏动态全出血稳态不留卡片圆角硬裁剪", fadeLayout.clipToOutline)
            assertEquals(
                expectedStaticPanelTop,
                standby.rightPanel.top.toFloat(),
                1.5f,
            )

            // 3. 验证竖屏锚定进场 morph 在 p=0..1 始终为 0° 且稳态无圆角。
            val anchor = StandbyTransitionAnchor(
                cardRect = StandbyRect(48f, 920f, 1032f, 1420f),
                albumRect = StandbyRect(96f, 968f, 280f, 1152f),
                cardCornerRadiusPx = 72f,
            )
            standby.animateEnter(anchor = anchor)
            assertEquals(0f, standby.coverCard.rotation, 0.01f)
            idle(StandbyAodPolicy.ENTER_TOTAL_DURATION_MS + 120L)
            assertEquals(1f, standby.morphProgressForTest, 0.001f)
            val endOutline = android.graphics.Outline()
            standby.coverCard.outlineProvider.getOutline(standby.coverCard, endOutline)
            assertEquals(0f, endOutline.radius, 0.1f)

            // 4. 验证竖屏下充电与通知覆盖层正常布局且保持 0°。
            val chargingPayload = StandbyChargingPolicy.buildPayload(
                levelPercent = 85,
                status = BatteryManager.BATTERY_STATUS_CHARGING,
                plugged = BatteryManager.BATTERY_PLUGGED_AC,
                wireState = 11,
                locale = activity.resources.configuration.locales[0],
            )
            standby.showCharging(chargingPayload)
            rootContainer.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            rootContainer.layout(0, 0, 1080, 2400)
            assertTrue(standby.isChargingActiveForTest)
            assertEquals(0f, standby.root.chargingLayer.chargingCanvas.rotation, 0.001f)
            assertEquals(
                540f,
                standby.root.chargingLayer.chargingCanvas.ringView.x +
                    standby.root.chargingLayer.chargingCanvas.ringView.width / 2f,
                2f,
            )

            val notifPayload = StandbyNotificationPolicy.buildPayload(
                mode = RootConstants.STANDBY_NOTIFICATION_MODE_CONTENT,
                candidate = StandbyNotificationCandidate(
                    key = "portrait-notif",
                    packageName = "com.tencent.mm",
                    appName = "微信",
                    title = "竖屏通知标题",
                    text = "竖屏通知正文内容",
                    isMessagingStyle = true,
                    hasAvatarIcon = true,
                ),
                locale = activity.resources.configuration.locales[0],
            )
            standby.showNotification(notifPayload, ColorDrawable(Color.GREEN), null)
            rootContainer.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            rootContainer.layout(0, 0, 1080, 2400)
            assertTrue(standby.isNotificationActiveForTest)
            assertEquals(0f, standby.root.notificationLayer.notificationCanvas.rotation, 0.001f)
        } finally {
            standby.release()
        }
    }

    @Test
    fun `apple lyrics flow locks portrait buffer across targets and center crops uniformly`() {
        val artworkBitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val artwork = requireNotNull(MediaFlowArtwork.prepare(artworkBitmap, blur = false))
        val renderer = AppleLyricsFlowRenderer(activity, artwork)
        val wideTarget = Bitmap.createBitmap(400, 120, Bitmap.Config.ARGB_8888)
        val tallTarget = Bitmap.createBitmap(120, 400, Bitmap.Config.ARGB_8888)
        try {
            val (bufW, bufH) = renderer.portraitBufferSizeForTest
            assertTrue("竖屏基准缓冲必须满足 bufW < bufH: ${bufW}x${bufH}", bufW < bufH)

            // 无论目标为宽扁卡片还是竖屏全屏，同一渲染器均复用竖屏基准缓冲。
            renderer.draw(Canvas(wideTarget), 400, 120, seconds = 1f, fraction = 1f, tone = MediaFlowTone.DARK)
            assertTrue(renderer.hasReadyFrontFrame(400, 120))
            assertTrue(renderer.hasReadyFrontFrame(120, 400))
            assertEquals(bufW to bufH, renderer.portraitBufferSizeForTest)

            // 正方形或无效分辨率回退到 StandbyAodPolicy 参考竖屏比例且 bufW < bufH。
            val expectedFallbackRatio =
                StandbyAodPolicy.REFERENCE_LANDSCAPE_HEIGHT_DP /
                    StandbyAodPolicy.REFERENCE_LANDSCAPE_WIDTH_DP
            val (sqW, sqH) = AppleLyricsFlowRenderer.resolvePortraitReferenceSize(1000, 1000)
            assertTrue(sqW < sqH)
            assertEquals(expectedFallbackRatio, sqW.toFloat() / sqH.toFloat(), 0.01f)
            val (badW, badH) = AppleLyricsFlowRenderer.resolvePortraitReferenceSize(0, -10)
            assertTrue(badW < badH)
            assertEquals(expectedFallbackRatio, badW.toFloat() / badH.toFloat(), 0.01f)

            // Center-Crop 矩阵必须等比缩放（scaleX == scaleY），无旋转，居中映射。
            val values = FloatArray(9)
            val wideMatrix = AppleLyricsFlowRenderer.computeCenterCropMatrix(
                bufferW = 50,
                bufferH = 100,
                targetWidth = 400f,
                targetHeight = 120f,
            )
            wideMatrix.getValues(values)
            assertEquals(values[android.graphics.Matrix.MSCALE_X], values[android.graphics.Matrix.MSCALE_Y], 0.0001f)
            assertEquals(0f, values[android.graphics.Matrix.MSKEW_X], 0.0001f)
            assertEquals(0f, values[android.graphics.Matrix.MSKEW_Y], 0.0001f)
            val center = floatArrayOf(25f, 50f)
            wideMatrix.mapPoints(center)
            assertEquals(200f, center[0], 0.01f)
            assertEquals(60f, center[1], 0.01f)
        } finally {
            renderer.release()
            wideTarget.recycle()
            tallTarget.recycle()
            artworkBitmap.recycle()
        }
    }

    @Test
    fun `shared phase flow timelines stay synchronized while freezing independently and rotationFrozen isolates`() {
        val timelineA = MediaFlowTimeline.sharedPhase()
        val timelineB = MediaFlowTimeline.sharedPhase()
        timelineA.setPlaying(true)
        timelineB.setPlaying(true)
        ShadowSystemClock.advanceBy(Duration.ofMillis(100))
        assertEquals(timelineA.currentTimeSeconds(), timelineB.currentTimeSeconds(), 0.001f)

        // 冻结 A 不得影响 B 推进。
        timelineA.setFrozen(true)
        val frozenA = timelineA.currentTimeSeconds()
        ShadowSystemClock.advanceBy(Duration.ofMillis(200))
        assertEquals(frozenA, timelineA.currentTimeSeconds(), 0.0001f)
        assertTrue(timelineB.currentTimeSeconds() > frozenA + 0.1f)
        timelineA.setFrozen(false)
        val immediatelyResumedA = timelineA.currentTimeSeconds()
        assertTrue(
            "解冻瞬间不得单帧跳回共享时钟: frozenA=$frozenA resumed=$immediatelyResumedA",
            kotlin.math.abs(immediatelyResumedA - frozenA) < 0.005f,
        )
        // 解冻后逐段严格以 1x 匀速推进（无指数追赶加速），且保持与未冻结兄弟视图的固定相位差。
        val expectedGap = timelineB.currentTimeSeconds() - immediatelyResumedA
        var prevA = immediatelyResumedA
        var prevB = timelineB.currentTimeSeconds()
        for (dtMs in listOf(16L, 100L, 500L, 1_500L, 4_000L)) {
            ShadowSystemClock.advanceBy(Duration.ofMillis(dtMs))
            val curA = timelineA.currentTimeSeconds()
            val curB = timelineB.currentTimeSeconds()
            val expectedDelta = dtMs / 1_000f
            assertEquals("解冻后 A 必须严格 1x 推进 (+${dtMs}ms)", expectedDelta, curA - prevA, 0.005f)
            assertEquals("未冻结兄弟 B 必须严格 1x 推进 (+${dtMs}ms)", expectedDelta, curB - prevB, 0.005f)
            assertEquals("A/B 相位差必须保持恒定", expectedGap, curB - curA, 0.005f)
            prevA = curA
            prevB = curB
        }

        // MediaFlowBackgroundView.rotationFrozen 与其余冻结标志严格独立。
        val flowView = MediaFlowBackgroundView(activity, timeline = timelineA, appleMusicStyle = true)
        try {
            flowView.setRotationFrozen(true)
            flowView.setMorphFrozen(true)
            assertTrue(flowView.isRotationFrozenForTest)
            assertTrue(flowView.isFrozenForTest)
            flowView.setMorphFrozen(false)
            assertTrue("rotationFrozen 仍开启时总冻结态必须保持", flowView.isFrozenForTest)
            flowView.setRotationFrozen(false)
            assertFalse(flowView.isFrozenForTest)
        } finally {
            flowView.release()
        }
    }

    @Test
    fun `standby orientation transition animates cover snapshot below hero, reverses mid-flight, and cleans up`() {
        val styleAuto = lockScreenAodTextStyle(prefs).copy(
            lockScreenStyle = RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
            standbyOrientationMode = RootConstants.AOD_STANDBY_ORIENTATION_AUTO,
        )
        LyriconDataBridge.updateSong(
            Song(
                id = "rot-anim-song",
                name = "Rotation Anim",
                artist = "Tester",
                lyrics = listOf(RichLyricLine(begin = 0, end = 5_000, text = "Rotating line")),
            ),
        )
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            val timeline = LyriconDataBridge.timelineSnapshot()
            val (prepared, activeIndex) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
                timeline = timeline,
                style = styleAuto,
                playerPackageName = "com.example.music",
                context = activity,
                prefsOverride = prefs,
            )
            standby.bind(
                title = "Rotation Anim",
                artist = "Tester",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = testCoverDrawable(Color.CYAN),
                timeline = timeline,
                preparedLines = prepared,
                activeIndex = activeIndex,
                style = styleAuto,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            rootContainer.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            rootContainer.layout(0, 0, 1080, 2400)

            // 首次布局不得播旋转动画。
            assertFalse(standby.isOrientationAnimatingForTest)
            assertFalse(standby.flowBackground.isRotationFrozenForTest)

            // 竖屏 -> 横屏 (270° -> +90°)：触发动画、冻结旋转流光、幽灵快照位于 heroCoverLayer 下方。
            standby.root.notifySensorOrientationForTest(270)
            assertTrue("旋转后应启动旋转动画", standby.isOrientationAnimatingForTest)
            assertTrue("旋转期间应冻结流光 rotationFrozen", standby.flowBackground.isRotationFrozenForTest)
            assertTrue("旋转期间应持有内容幽灵快照", standby.hasOrientationSnapshotForTest)
            val firstSnapshot = requireNotNull(standby.orientationSnapshotBitmapForTest)
            val heroIdx = standby.root.indexOfChild(standby.root.heroCoverLayer)
            assertTrue("幽灵快照应插入在 heroCoverLayer 下方: heroIdx=$heroIdx", heroIdx >= 3)
            val snapIdx = (0 until heroIdx).firstOrNull { standby.root.getChildAt(it) is ImageView } ?: -1
            assertTrue("必须在 heroCoverLayer 下方找到幽灵快照 ImageView: snapIdx=$snapIdx heroIdx=$heroIdx", snapIdx in 2 until heroIdx)

            // 背景层仍锁竖屏 0°/1080x2400。
            assertEquals(0f, standby.root.landscapeCanvas.rotation, 0.001f)
            assertEquals(1080, standby.root.landscapeCanvas.width)
            assertEquals(2400, standby.root.landscapeCanvas.height)

            // 中途折返（横屏 -> 竖屏 0°）：旧快照必须立刻回收，新动画接管且无泄漏。
            idle(120)
            standby.root.notifySensorOrientationForTest(0)
            assertTrue("旧快照中途折返时应立即回收", firstSnapshot.isRecycled)
            assertTrue(standby.isOrientationAnimatingForTest)
            val secondSnapshot = requireNotNull(standby.orientationSnapshotBitmapForTest)
            assertFalse(secondSnapshot.isRecycled)

            // 动画结束后清理快照并解冻流光。
            idle(StandbyAodPolicy.ORIENTATION_TRANSITION_DURATION_MS + 120L)
            assertFalse(standby.isOrientationAnimatingForTest)
            assertFalse(standby.flowBackground.isRotationFrozenForTest)
            assertFalse(standby.hasOrientationSnapshotForTest)
            assertTrue(secondSnapshot.isRecycled)
            assertEquals(0f, standby.coverCard.rotation, 0.001f)
            assertEquals(1f, standby.root.contentMorphFrame.alpha, 0.001f)

            // 不可见状态下切方向不播动画。
            standby.root.visibility = View.INVISIBLE
            standby.root.notifySensorOrientationForTest(270)
            assertFalse(standby.isOrientationAnimatingForTest)
            assertFalse(standby.hasOrientationSnapshotForTest)
            standby.root.visibility = View.VISIBLE

            // Morph 期间（transitionProgress < 0.999f）切方向不播动画。
            standby.applyMorphFrame(0.5f, entering = true)
            standby.root.notifySensorOrientationForTest(0)
            assertFalse(standby.isOrientationAnimatingForTest)
            standby.applyMorphFrame(1f, entering = true)

            // 释放期间即使动画运行中也必须立即回收快照并解冻。
            standby.root.notifySensorOrientationForTest(270)
            assertTrue(standby.isOrientationAnimatingForTest)
            val thirdSnapshot = standby.orientationSnapshotBitmapForTest
            standby.release()
            assertFalse(standby.isOrientationAnimatingForTest)
            assertFalse(standby.hasOrientationSnapshotForTest)
            assertFalse(standby.flowBackground.isRotationFrozenForTest)
            if (thirdSnapshot != null) assertTrue(thirdSnapshot.isRecycled)
        } finally {
            standby.release()
        }
    }

    @Test
    fun `shared phase flow view cold draws at current shared clock after immediate morph freeze and paused freeze preserves snapshot`() {
        ShadowSystemClock.advanceBy(Duration.ofSeconds(12))
        val expectedPhase = com.juren233.hyperlyricsenhanced.root.mediacard.background.SharedAmbientFlowClock.currentSeconds()
        assertTrue("共享时钟应已推进: $expectedPhase", expectedPhase >= 11.9f)

        val artworkBitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.YELLOW) }
        val artwork = requireNotNull(MediaFlowArtwork.prepare(artworkBitmap, blur = false))
        val flowView = MediaFlowBackgroundView(
            activity,
            timeline = MediaFlowTimeline.sharedPhase(),
            appleMusicStyle = true,
        )
        val target = Bitmap.createBitmap(120, 240, Bitmap.Config.ARGB_8888)
        try {
            rootContainer.addView(flowView, FrameLayout.LayoutParams(120, 240))
            flowView.measure(
                View.MeasureSpec.makeMeasureSpec(120, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY),
            )
            flowView.layout(0, 0, 120, 240)

            // 复现真机 Standby 入场：update(playing=true) 后立刻 setMorphFrozen(true) 再冷绘制首帧。
            flowView.update(artwork = artwork, tone = MediaFlowTone.DARK, playing = true)
            flowView.setMorphFrozen(true)
            flowView.draw(Canvas(target))

            val firstSeconds = requireNotNull(flowView.appleRendererForTest).lastRenderedSecondsForTest
            assertTrue(
                "冷首帧 seconds 必须紧跟共享时钟（严禁锁死 0f）: actual=$firstSeconds expected=$expectedPhase",
                kotlin.math.abs(firstSeconds - expectedPhase) < 0.25f,
            )

            // 解冻后相位紧接当前共享时钟，不得从 0f 跳变。
            ShadowSystemClock.advanceBy(Duration.ofMillis(40))
            flowView.setMorphFrozen(false)
            val afterUnfreeze = com.juren233.hyperlyricsenhanced.root.mediacard.background.SharedAmbientFlowClock.currentSeconds()
            assertTrue(
                "解冻前后不得大幅跳变: delta=${afterUnfreeze - firstSeconds}",
                kotlin.math.abs(afterUnfreeze - firstSeconds) < 0.25f,
            )

            // 暂停态触发冻结不得覆盖暂停瞬间的 frozenSeconds。
            val pausedTimeline = MediaFlowTimeline.sharedPhase()
            pausedTimeline.setPlaying(true)
            val pausedAt = pausedTimeline.currentTimeSeconds()
            pausedTimeline.setPlaying(false)
            ShadowSystemClock.advanceBy(Duration.ofSeconds(5))
            pausedTimeline.setFrozen(true)
            assertEquals(
                "暂停态冻结不得覆盖暂停快照",
                pausedAt,
                pausedTimeline.currentTimeSeconds(),
                0.01f,
            )
            pausedTimeline.setFrozen(false)
            assertEquals(pausedAt, pausedTimeline.currentTimeSeconds(), 0.01f)
        } finally {
            flowView.release()
            rootContainer.removeView(flowView)
            target.recycle()
            artworkBitmap.recycle()
        }
    }

    @Test
    fun `apple lyrics flow dark to light blend matches light tone and standby morphs light blend only for anchored light card`() {
        val artworkBitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(180, 120, 40))
        }
        val artwork = requireNotNull(MediaFlowArtwork.prepare(artworkBitmap, blur = false))
        val darkRenderer = AppleLyricsFlowRenderer(activity, artwork)
        val lightRenderer = AppleLyricsFlowRenderer(activity, artwork)
        val blendedTarget = Bitmap.createBitmap(120, 240, Bitmap.Config.ARGB_8888)
        val lightTarget = Bitmap.createBitmap(120, 240, Bitmap.Config.ARGB_8888)
        try {
            // lightToneBlend = 0f 时必须保持 colorFilter == null（稳态零开销）。
            darkRenderer.draw(
                Canvas(blendedTarget), 120, 240, seconds = 2f, fraction = 1f,
                tone = MediaFlowTone.DARK, lightToneBlend = 0f,
            )
            assertNull("lightToneBlend=0 时 colorFilter 必须为 null", darkRenderer.outputColorFilterForTest)

            // DARK + lightToneBlend = 1f 与真实 LIGHT 渲染像素误差 <= 2。
            darkRenderer.draw(
                Canvas(blendedTarget), 120, 240, seconds = 2f, fraction = 1f,
                tone = MediaFlowTone.DARK, lightToneBlend = 1f,
            )
            assertNotNull("lightToneBlend=1 时应挂接仿射 ColorMatrixColorFilter", darkRenderer.outputColorFilterForTest)
            lightRenderer.draw(
                Canvas(lightTarget), 120, 240, seconds = 2f, fraction = 1f,
                tone = MediaFlowTone.LIGHT, lightToneBlend = 0f,
            )
            val blendedPx = blendedTarget.getPixel(60, 120)
            val lightPx = lightTarget.getPixel(60, 120)
            val dr = kotlin.math.abs(Color.red(blendedPx) - Color.red(lightPx))
            val dg = kotlin.math.abs(Color.green(blendedPx) - Color.green(lightPx))
            val db = kotlin.math.abs(Color.blue(blendedPx) - Color.blue(lightPx))
            assertTrue(
                "DARK+blend=1 与 LIGHT 像素误差必须 <= 2: dr=$dr dg=$dg db=$db blended=$blendedPx light=$lightPx",
                dr <= 2 && dg <= 2 && db <= 2,
            )
        } finally {
            darkRenderer.release()
            lightRenderer.release()
            blendedTarget.recycle()
            lightTarget.recycle()
            artworkBitmap.recycle()
        }

        // 验证 StandbyOverlay 浅色卡片锚点进退场时 morphLightToneBlend 从 1f 平滑落回 0f；暗色与桌面入场恒 0f。
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            rootContainer.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            rootContainer.layout(0, 0, 1080, 2400)
            val anchor = StandbyTransitionAnchor(
                cardRect = StandbyRect(46f, 920f, 1034f, 1480f),
                albumRect = StandbyRect(96f, 960f, 260f, 1124f),
                cardCornerRadiusPx = 72f,
                albumCornerRadiusPx = 24f,
            )

            // 浅色自定义流光卡片锚点：p=0 -> 1f，p=0.5 -> 0.5f，p=1 -> 0f。
            standby.lightCardCustomFlowProviderForTest = { true }
            standby.animateEnter(anchor = anchor, fromDesktop = false)
            assertEquals(1f, standby.flowBackground.morphLightToneBlendForTest, 0.001f)
            standby.applyMorphFrame(0.5f, entering = true)
            assertEquals(0.5f, standby.flowBackground.morphLightToneBlendForTest, 0.01f)
            standby.applyMorphFrame(1f, entering = true)
            assertEquals(0f, standby.flowBackground.morphLightToneBlendForTest, 0.001f)

            // 暗色卡片：全程恒 0f。
            standby.lightCardCustomFlowProviderForTest = { false }
            standby.applyMorphFrame(0f, entering = false)
            assertEquals(0f, standby.flowBackground.morphLightToneBlendForTest, 0.001f)

            // 桌面入场（无卡片锚点）：即使浅色卡片激活也恒 0f。
            standby.lightCardCustomFlowProviderForTest = { true }
            standby.animateEnter(anchor = anchor, fromDesktop = true)
            assertEquals(0f, standby.flowBackground.morphLightToneBlendForTest, 0.001f)
        } finally {
            standby.release()
        }
    }

    @Test
    fun `standby orientation transition preserves non-square cover local axes without swapping scaleX and scaleY`() {
        val styleFullPortrait = lockScreenAodTextStyle(prefs).copy(
            lockScreenStyle = RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
            standbyOrientationMode = RootConstants.AOD_STANDBY_ORIENTATION_AUTO,
            standbyAnimatedCoverMode = RootConstants.AOD_STANDBY_ANIMATED_COVER_ALWAYS,
        )
        LyriconDataBridge.updateSong(
            Song(
                id = "non-square-rot-song",
                name = "Non Square",
                artist = "Tester",
                lyrics = listOf(RichLyricLine(begin = 0, end = 5_000, text = "Full bleed line")),
            ),
        )
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            val timeline = LyriconDataBridge.timelineSnapshot()
            val (prepared, activeIndex) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
                timeline = timeline,
                style = styleFullPortrait,
                playerPackageName = "com.example.music",
                context = activity,
                prefsOverride = prefs,
            )
            standby.bind(
                title = "Non Square",
                artist = "Tester",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = testCoverDrawable(Color.MAGENTA),
                timeline = timeline,
                preparedLines = prepared,
                activeIndex = activeIndex,
                style = styleFullPortrait,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            standby.setCoverAspectRatioForTest(0.75f)
            rootContainer.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            rootContainer.layout(0, 0, 1080, 2400)

            val fadeLayout = standby.coverCard as StandbyCoverFadeFrameLayout
            val oldCoreW = fadeLayout.resolvedCoreWidthPx(standby.coverCard.width).toFloat()
            val oldCoreH = fadeLayout.resolvedCoreHeightPx(standby.coverCard.height).toFloat()
            assertTrue("前置断言：竖屏全出血动态封面必须非方形 (${oldCoreW}x${oldCoreH})", oldCoreW != oldCoreH)

            // 竖屏 -> 横屏 (270° -> +90°)：第 0 帧 scaleX/scaleY 必须严格为 oldCoreW/newCoreW 与 oldCoreH/newCoreH。
            standby.root.notifySensorOrientationForTest(270)
            val newCoreW = fadeLayout.resolvedCoreWidthPx(standby.coverCard.width).toFloat()
            val newCoreH = fadeLayout.resolvedCoreHeightPx(standby.coverCard.height).toFloat()
            val expectedScaleX = (oldCoreW / newCoreW).coerceIn(0.05f, 4f)
            val expectedScaleY = (oldCoreH / newCoreH).coerceIn(0.05f, 4f)
            assertEquals(expectedScaleX, standby.coverCard.scaleX, 0.01f)
            assertEquals(expectedScaleY, standby.coverCard.scaleY, 0.01f)
            assertEquals(0.0f, (standby.coverCard.scaleX - expectedScaleX), 0.01f)
            // 同时验证第 0 帧已立即按目标方向重算裁切矩阵/高度，不再滞留竖屏尺寸。
            assertEquals(1080, standby.coverCard.height)
        } finally {
            standby.release()
        }
    }

    @Test
    fun `standby morph handoff renders exact paused card frame, tone, and artwork without reusing stale frozen frontBuffer`() {
        // 构造含蓝灰天空 + 绿色草地的高对比封面（复现 Hallucinating）。
        val artworkBitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        for (y in 0 until 32) {
            for (x in 0 until 32) {
                val color = if (y < 16) Color.rgb(120, 180, 235) else Color.rgb(55, 110, 45)
                artworkBitmap.setPixel(x, y, color)
            }
        }
        val artwork = requireNotNull(MediaFlowArtwork.prepare(artworkBitmap, blur = false))

        // 1. 模拟锁屏卡片：浅色模式 + 暂停冻结在 t = 18.0s。
        val cardW = 862
        val cardH = 400
        val cardFlow = MediaFlowBackgroundView(activity, timeline = MediaFlowTimeline.sharedPhase(), appleMusicStyle = true)
        val cardBmp = Bitmap.createBitmap(cardW, cardH, Bitmap.Config.ARGB_8888)
        val standbyBmp = Bitmap.createBitmap(cardW, cardH, Bitmap.Config.ARGB_8888)
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            cardFlow.syncToHandoffFrame(seconds = 18.0f, tone = MediaFlowTone.LIGHT, artwork = artwork)
            cardFlow.update(artwork = artwork, tone = MediaFlowTone.LIGHT, playing = false)
            cardFlow.measure(
                View.MeasureSpec.makeMeasureSpec(cardW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(cardH, View.MeasureSpec.EXACTLY),
            )
            cardFlow.layout(0, 0, cardW, cardH)
            cardFlow.draw(Canvas(cardBmp))

            // 时钟前进 30 秒，模拟用户暂停很久后再熄屏进 Standby。
            ShadowSystemClock.advanceBy(Duration.ofSeconds(30))

            // 2. 先给 Standby 渲染一张陈旧相位（t = 48.0s DARK）的 frontBuffer 并冻结，模拟陈旧缓存陷阱。
            val bgW = 862
            val bgH = 1920
            rootContainer.measure(
                View.MeasureSpec.makeMeasureSpec(bgW, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(bgH, View.MeasureSpec.EXACTLY),
            )
            rootContainer.layout(0, 0, bgW, bgH)
            standby.flowBackground.syncToHandoffFrame(seconds = 48.0f, tone = MediaFlowTone.DARK, artwork = artwork)
            standby.flowBackground.draw(Canvas(Bitmap.createBitmap(bgW, bgH, Bitmap.Config.ARGB_8888)))
            assertEquals(48.0f, requireNotNull(standby.flowBackground.appleRendererForTest).lastRenderedSecondsForTest, 0.01f)

            // 3. 携真实卡片快照进场：即便 morphFrozen=true，markFrameStale() 也必须强制刷新为 18.0f + lightToneBlend=1f。
            val anchor = StandbyTransitionAnchor(
                cardRect = StandbyRect(0f, 760f, cardW.toFloat(), 760f + cardH),
                albumRect = StandbyRect(40f, 800f, 160f, 920f),
                cardCornerRadiusPx = 48f,
            )
            standby.cardFlowSnapshotProviderForTest = {
                NotificationMediaAmbientFlowHooker.ActiveCustomFlowSnapshot(
                    seconds = cardFlow.displayedSeconds,
                    tone = cardFlow.displayedTone,
                    playing = false,
                    artwork = artwork,
                )
            }
            standby.animateEnter(anchor = anchor, fromDesktop = false)
            assertEquals(1f, standby.flowBackground.morphLightToneBlendForTest, 0.001f)
            assertTrue(standby.flowBackground.isMorphFrozenForTest)

            // 将 Standby 的 flowBackground 渲染到与卡片同尺寸的目标位图比对（p=0 时等比居中 1:1）。
            val fullOut = Bitmap.createBitmap(bgW, bgH, Bitmap.Config.ARGB_8888)
            standby.flowBackground.draw(Canvas(fullOut))
            val actualSeconds = requireNotNull(standby.flowBackground.appleRendererForTest).lastRenderedSecondsForTest
            assertEquals("冻结态交接首帧严禁复用陈旧 48s frontBuffer", 18.0f, actualSeconds, 0.01f)

            // 同时直接校验渲染器输出像素：同封面 + 同 18s + DARK(blend=1) vs LIGHT 误差 <= 2。
            val directStandbyRenderer = AppleLyricsFlowRenderer(activity, artwork)
            val directCardRenderer = AppleLyricsFlowRenderer(activity, artwork)
            try {
                directCardRenderer.draw(
                    Canvas(cardBmp), cardW, cardH, seconds = 18.0f, fraction = 1f,
                    tone = MediaFlowTone.LIGHT, lightToneBlend = 0f,
                )
                directStandbyRenderer.draw(
                    Canvas(standbyBmp), cardW, cardH, seconds = 18.0f, fraction = 1f,
                    tone = MediaFlowTone.DARK, lightToneBlend = 1f,
                )
                var maxDiff = 0
                for (y in listOf(40, 200, 360)) {
                    for (x in listOf(40, 240, 430, 640, 820)) {
                        val p1 = cardBmp.getPixel(x, y)
                        val p2 = standbyBmp.getPixel(x, y)
                        maxDiff = maxOf(
                            maxDiff,
                            kotlin.math.abs(Color.red(p1) - Color.red(p2)),
                            kotlin.math.abs(Color.green(p1) - Color.green(p2)),
                            kotlin.math.abs(Color.blue(p1) - Color.blue(p2)),
                        )
                    }
                }
                assertTrue("卡片交接边界多点 RGB 最大误差必须 <= 2，实际 maxDiff=$maxDiff", maxDiff <= 2)
            } finally {
                directStandbyRenderer.release()
                directCardRenderer.release()
                fullOut.recycle()
            }
        } finally {
            cardFlow.release()
            standby.release()
            cardBmp.recycle()
            standbyBmp.recycle()
            artworkBitmap.recycle()
        }
    }

    @Test
    @Config(qualifiers = "w1080dp-h2400dp-mdpi")
    fun `portrait standby notification content mode uses single stage with landscape stage two typography and restores on rotation or reuse`() {
        val (standby, _) = bindShownStandbyForNotificationTest(
            notificationMode = RootConstants.STANDBY_NOTIFICATION_MODE_CONTENT,
        )
        try {
            val density = activity.resources.displayMetrics.density
            // 切换为竖屏画布（1080×2400，且带顶部/底部挖孔）；同步更新父容器尺寸，避免下一帧 Choreographer 回退到默认 320px。
            rootContainer.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            rootContainer.layout(0, 0, 1080, 2400)
            standby.root.updateOrientationMode(RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT)
            standby.root.notificationLayer.updateCutoutInsets(StandbyLandscapeCutoutInsets(0, 120, 0, 48))
            standby.root.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            standby.root.layout(0, 0, 1080, 2400)

            val longBody = "今晚一起去听音乐会吗？演出八点半开始，别忘了提前带好耳机和雨伞，顺便帮我带一杯冰美式过来，我们在地铁口见面！"
            val longPayload = StandbyNotificationPolicy.buildPayload(
                mode = RootConstants.STANDBY_NOTIFICATION_MODE_CONTENT,
                candidate = StandbyNotificationCandidate(
                    key = "portrait-long",
                    packageName = "com.tencent.mm",
                    appName = "微信",
                    title = "林间微风",
                    text = longBody,
                    isMessagingStyle = true,
                    hasAvatarIcon = true,
                ),
                locale = java.util.Locale.SIMPLIFIED_CHINESE,
            )
            standby.showNotification(
                payload = longPayload,
                mainIcon = ColorDrawable(Color.BLUE),
                badgeIcon = ColorDrawable(Color.GREEN),
            )
            standby.root.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            standby.root.layout(0, 0, 1080, 2400)

            val canvas = standby.root.notificationLayer.notificationCanvas
            assertTrue(canvas.usesPortraitSingleStageDetailsForTest)
            assertEquals(View.GONE, canvas.stageTwoContentGroup.visibility)
            assertEquals(View.VISIBLE, canvas.stageOneSubtitleView.visibility)
            assertEquals(View.VISIBLE, canvas.appBadgeView.visibility)
            assertEquals(1, canvas.stageOneTitleView.maxLines)
            assertEquals(TextUtils.TruncateAt.END, canvas.stageOneTitleView.ellipsize)
            assertEquals(Gravity.CENTER_HORIZONTAL, canvas.stageOneTitleView.gravity and Gravity.HORIZONTAL_GRAVITY_MASK)
            assertEquals(StandbyNotificationPolicy.STAGE_TWO_BODY_MAX_LINES, canvas.stageOneSubtitleView.maxLines)
            assertEquals(TextUtils.TruncateAt.END, canvas.stageOneSubtitleView.ellipsize)
            assertEquals(Gravity.CENTER_HORIZONTAL, canvas.stageOneSubtitleView.gravity and Gravity.HORIZONTAL_GRAVITY_MASK)
            assertEquals(
                StandbyNotificationPolicy.STAGE_TWO_BODY_LINE_MULTIPLIER,
                canvas.stageOneSubtitleView.lineSpacingMultiplier,
                0.001f,
            )
            val landscapeRef = StandbyNotificationPolicy.resolveLayout(
                canvasWidth = 2400f,
                canvasHeight = 1080f,
                cutoutLeft = 0f,
                cutoutRight = 0f,
                density = density,
                hasSubtitle = true,
            )
            assertEquals(
                landscapeRef.stageTwoHeadlineSizeSp,
                canvas.stageOneTitleView.textSize / activity.resources.displayMetrics.scaledDensity,
                0.05f,
            )
            assertEquals(
                landscapeRef.stageTwoBodySizeSp,
                canvas.stageOneSubtitleView.textSize / activity.resources.displayMetrics.scaledDensity,
                0.05f,
            )

            // 推进到横屏本应进入 STAGE_TWO_HOLD 的时间点（3000ms），竖屏仍保持单阶段停留且正文满不透明。
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(3000L))
            assertEquals(StandbyNotificationPhase.STAGE_ONE_HOLD, standby.currentNotificationFrameForTest.phase)
            assertEquals(1f, canvas.stageOneTitleView.alpha, 0.001f)
            assertEquals(1f, canvas.stageOneSubtitleView.alpha, 0.001f)
            assertEquals(View.GONE, canvas.stageTwoContentGroup.visibility)

            // 通知活跃期间旋转切换至横屏：立即恢复二阶段布局与单行副标题样式。
            standby.root.updateOrientationMode(RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE)
            standby.root.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            standby.root.layout(0, 0, 1080, 2400)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16L))
            assertFalse(canvas.usesPortraitSingleStageDetailsForTest)
            assertEquals(View.VISIBLE, canvas.stageTwoContentGroup.visibility)
            assertEquals(1, canvas.stageOneSubtitleView.maxLines)
            assertEquals(1f, canvas.stageOneSubtitleView.lineSpacingMultiplier, 0.001f)
            assertEquals(StandbyNotificationPhase.STAGE_TWO_HOLD, standby.currentNotificationFrameForTest.phase)
            assertEquals(
                landscapeRef.stageOneTitleSizeSp,
                canvas.stageOneTitleView.textSize / activity.resources.displayMetrics.scaledDensity,
                0.05f,
            )

            // 切回竖屏并复用为短正文 / 空正文 / ICON_AND_APP 隐私模式。
            standby.root.updateOrientationMode(RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT)
            val shortPayload = StandbyNotificationPolicy.buildPayload(
                mode = RootConstants.STANDBY_NOTIFICATION_MODE_CONTENT,
                candidate = StandbyNotificationCandidate(
                    key = "portrait-short",
                    packageName = "com.tencent.mm",
                    appName = "微信",
                    title = "微信",
                    text = "好",
                ),
                locale = java.util.Locale.SIMPLIFIED_CHINESE,
            )
            standby.showNotification(shortPayload, mainIcon = ColorDrawable(Color.GREEN), badgeIcon = null)
            standby.root.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            standby.root.layout(0, 0, 1080, 2400)
            assertTrue(canvas.usesPortraitSingleStageDetailsForTest)
            assertEquals(View.GONE, canvas.stageTwoContentGroup.visibility)
            assertEquals(View.VISIBLE, canvas.stageOneSubtitleView.visibility)
            assertEquals(StandbyNotificationPolicy.STAGE_TWO_BODY_MAX_LINES, canvas.stageOneSubtitleView.maxLines)

            val emptyBodyPayload = StandbyNotificationPolicy.buildPayload(
                mode = RootConstants.STANDBY_NOTIFICATION_MODE_CONTENT,
                candidate = StandbyNotificationCandidate(
                    key = "portrait-empty",
                    packageName = "com.tencent.mm",
                    appName = "微信",
                    title = "张三",
                    text = "",
                ),
                locale = java.util.Locale.SIMPLIFIED_CHINESE,
            )
            standby.showNotification(emptyBodyPayload, mainIcon = ColorDrawable(Color.CYAN), badgeIcon = null)
            standby.root.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            standby.root.layout(0, 0, 1080, 2400)
            assertTrue(canvas.usesPortraitSingleStageDetailsForTest)
            assertEquals(View.GONE, canvas.stageOneSubtitleView.visibility)
            assertEquals(
                landscapeRef.stageTwoHeadlineSizeSp,
                canvas.stageOneTitleView.textSize / activity.resources.displayMetrics.scaledDensity,
                0.05f,
            )

            // 复用为 ICON_AND_APP 隐私模式：完全恢复原有阶段一样式且不展示正文。
            val iconOnlyPayload = StandbyNotificationPolicy.buildPayload(
                mode = RootConstants.STANDBY_NOTIFICATION_MODE_ICON_AND_APP,
                candidate = StandbyNotificationCandidate(
                    key = "portrait-privacy",
                    packageName = "com.tencent.mm",
                    appName = "微信",
                    title = "秘密标题",
                    text = "秘密正文",
                    hasAvatarIcon = true,
                ),
                locale = java.util.Locale.SIMPLIFIED_CHINESE,
            )
            standby.showNotification(iconOnlyPayload, mainIcon = ColorDrawable(Color.MAGENTA), badgeIcon = null)
            standby.root.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            standby.root.layout(0, 0, 1080, 2400)
            assertFalse(canvas.usesPortraitSingleStageDetailsForTest)
            assertEquals(View.GONE, canvas.stageOneSubtitleView.visibility)
            assertEquals(View.GONE, canvas.stageTwoContentGroup.visibility)
            assertEquals(1, canvas.stageOneSubtitleView.maxLines)
            assertEquals(1f, canvas.stageOneSubtitleView.lineSpacingMultiplier, 0.001f)
            assertEquals(
                landscapeRef.stageOneTitleSizeSp,
                canvas.stageOneTitleView.textSize / activity.resources.displayMetrics.scaledDensity,
                0.05f,
            )
        } finally {
            standby.release()
        }
    }

    @Test
    fun `bidirectional card and standby flow handoff syncs visible phase without speed burst`() {
        val (standby, _) = bindShownStandbyForNotificationTest()
        val artworkBitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(60, 120, 210))
        }
        val artwork = requireNotNull(MediaFlowArtwork.prepare(artworkBitmap))
        try {
            val cardRect = StandbyRect(100f, 300f, 980f, 700f)
            val anchor = StandbyTransitionAnchor(
                cardRect = cardRect,
                albumRect = StandbyRect(130f, 330f, 290f, 490f),
                cardCornerRadiusPx = 48f,
            )
            standby.cardFlowSnapshotProviderForTest = {
                NotificationMediaAmbientFlowHooker.ActiveCustomFlowSnapshot(
                    seconds = 18.0f,
                    tone = MediaFlowTone.LIGHT,
                    playing = true,
                    artwork = artwork,
                )
            }
            var syncedBackSeconds: Float? = null
            var syncedBackArtwork: MediaFlowArtwork? = null
            standby.cardFlowSyncForTest = { sec, art ->
                syncedBackSeconds = sec
                syncedBackArtwork = art
            }

            // 1. 卡片 -> Standby 进场：精确对齐 18.0s。
            standby.animateEnter(anchor = anchor, fromDesktop = false)
            assertEquals(18.0f, standby.flowBackground.displayedSeconds, 0.01f)
            val out = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
            standby.flowBackground.layout(0, 0, 1080, 2400)
            standby.flowBackground.draw(Canvas(out))
            assertEquals(
                18.0f,
                requireNotNull(standby.flowBackground.appleRendererForTest).lastRenderedSecondsForTest,
                0.01f,
            )

            // 解冻并开始播放后推进 1.5s，验证 Standby 从 18.0s 以 1x 匀速推进至约 19.5s，
            // 并在退场归还给卡片时显式同步回传当前可见秒数。
            standby.flowBackground.setMorphFrozen(false)
            standby.flowBackground.update(artwork, MediaFlowTone.DARK, playing = true)
            ShadowSystemClock.advanceBy(Duration.ofMillis(1_500L))
            standby.flowBackground.update(artwork, MediaFlowTone.DARK, playing = true)
            standby.flowBackground.draw(Canvas(out))
            val renderer = requireNotNull(standby.flowBackground.appleRendererForTest)
            val deadlineMs = System.currentTimeMillis() + 2_000L
            while (System.currentTimeMillis() < deadlineMs) {
                shadowOf(Looper.getMainLooper()).idle()
                standby.flowBackground.draw(Canvas(out))
                if (kotlin.math.abs(renderer.lastRenderedSecondsForTest - 19.5f) < 0.05f) break
                Thread.sleep(15L)
            }
            val standbyExitSeconds = standby.flowBackground.displayedSeconds
            assertTrue(
                "进场交接后应以 1x 匀速推进至约 19.5s (实际=$standbyExitSeconds)",
                kotlin.math.abs(standbyExitSeconds - 19.5f) < 0.05f,
            )

            // 立即退场（startProgress <= 0.001f 路径）同样必须回传同步。
            var finished = false
            standby.animateExit(anchor = anchor, onFinished = { finished = true })
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(StandbyAodPolicy.EXIT_MORPH_DURATION_MS + 200L))
            assertTrue(finished)
            assertEquals(standbyExitSeconds, requireNotNull(syncedBackSeconds), 0.01f)
            assertEquals(artwork, syncedBackArtwork)
            out.recycle()
        } finally {
            standby.cardFlowSnapshotProviderForTest = null
            standby.cardFlowSyncForTest = null
            standby.release()
            artworkBitmap.recycle()
        }
    }
    @Test
    fun `untimed lyrics start at line zero render clear rows and support manual drag scroll without tap exit`() {
        val style = standbyStyle().copy(standbyBlurEffect = AppleLyricsBlurPolicy.NATIVE)
        val lines = (0 until 20).map { idx ->
            RichLyricLine(begin = 0L, end = 0L, text = "Untimed Line $idx")
        }
        LyriconDataBridge.updateSong(
            Song(id = "untimed-song", name = "Untimed", artist = "Artist", lyrics = lines)
        )
        LyriconDataBridge.updatePosition(120_000L)
        val timeline = LyriconDataBridge.timelineSnapshot()
        assertTrue(timeline.isUntimed)
        val (prepared, activeIndex) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
            timeline = timeline,
            style = style,
            playerPackageName = "com.example.music",
            context = activity,
            prefsOverride = prefs,
        )
        val allPrepared = prepared + preparedLine("下一首：Next Song", preview = true)
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        val blurRadii = mutableMapOf<View, Float?>()
        standby.setNativeBlurObserverForTest { view, radius -> blurRadii[view] = radius }
        try {
            standby.bind(
                title = "Untimed",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = timeline,
                preparedLines = allPrepared,
                activeIndex = activeIndex,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
                isUntimedLyrics = true,
            )
            layoutRoot1200()
            idle(StandbyAodPolicy.ENTER_TOTAL_DURATION_MS + 100L)
            assertTrue(standby.isUntimedLyricsActiveForTest)
            assertEquals(0f, standby.lyricsColumn.translationY, 0.5f)
            assertEquals(0f, standby.lyricsViewport.topFadeProgress, 0.001f)
            assertEquals(allPrepared.size, standby.lyricsColumn.childCount)
            for (i in prepared.indices) {
                val item = standby.lyricsColumn.getChildAt(i) as LinearLayout
                assertEquals("row $i alpha", 1f, item.alpha, 0.001f)
                assertEquals(1f, item.scaleX, 0.001f)
                assertEquals(1f, item.scaleY, 0.001f)
                assertTrue("row $i blur", (blurRadii[item] ?: 0f) <= 0f)
                val main = item.getChildAt(0) as AodWordSyncTextView
                assertFalse("row $i word sync must be unbound", main.hasWordSync)
            }
            val preview = standby.lyricsColumn.getChildAt(allPrepared.lastIndex)
            assertTrue("next song preview keeps weakened alpha", preview.alpha < 1f)

            var exitCount = 0
            standby.root.configureManualTouchExit(
                enabled = true,
                exitMode = RootConstants.AOD_STANDBY_MANUAL_EXIT_ANY_TAP,
                onExitRequested = { exitCount++ },
            )
            val viewportRect = requireNotNull(viewRectInContainer(standby.lyricsViewport, standby.root))
            val geometry = standby.root.resolveCurrentCanvasGeometry()
            val origin = StandbyAodPolicy.mapCanvasPointToContainer(geometry, geometry.pivotX, geometry.pivotY)
            fun canvasDelta(dx: Float, dy: Float): Pair<Float, Float> {
                val moved = StandbyAodPolicy.mapCanvasPointToContainer(geometry, geometry.pivotX + dx, geometry.pivotY + dy)
                return (moved.x - origin.x) to (moved.y - origin.y)
            }
            val startX = viewportRect.centerX
            val startY = viewportRect.centerY
            val visualHeight = if (kotlin.math.abs(geometry.rotationDegrees) == 90f) viewportRect.width else viewportRect.height
            val dragDistance = (visualHeight * 0.35f).coerceAtLeast(120f)
            // 横滑（视觉水平轴）不误触发竖向拖拽，也不触发点击退出。
            val (hDx, hDy) = canvasDelta(-220f, 12f)
            val horizontalDownTime = SystemClock.uptimeMillis()
            val hDown = MotionEvent.obtain(horizontalDownTime, horizontalDownTime, MotionEvent.ACTION_DOWN, startX, startY, 0)
            val hMove = MotionEvent.obtain(
                horizontalDownTime,
                horizontalDownTime + 20L,
                MotionEvent.ACTION_MOVE,
                startX + hDx,
                startY + hDy,
                0,
            )
            val hUp = MotionEvent.obtain(
                horizontalDownTime,
                horizontalDownTime + 40L,
                MotionEvent.ACTION_UP,
                startX + hDx,
                startY + hDy,
                0,
            )
            try {
                standby.root.onTouchEvent(hDown)
                standby.root.onTouchEvent(hMove)
                standby.root.onTouchEvent(hUp)
            } finally {
                hDown.recycle()
                hMove.recycle()
                hUp.recycle()
            }
            assertEquals("horizontal swipe must not scroll vertically", 0f, standby.lyricsColumn.translationY, 0.5f)
            assertEquals("horizontal swipe must not trigger tap exit", 0, exitCount)

            val (v1Dx, v1Dy) = canvasDelta(0f, -dragDistance)
            val (v2Dx, v2Dy) = canvasDelta(0f, -dragDistance - 80f)
            val downTime = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, startX, startY, 0)
            val firstMove = MotionEvent.obtain(
                downTime,
                downTime + 20L,
                MotionEvent.ACTION_MOVE,
                startX + v1Dx,
                startY + v1Dy,
                0,
            )
            val secondMove = MotionEvent.obtain(
                downTime,
                downTime + 30L,
                MotionEvent.ACTION_MOVE,
                startX + v2Dx,
                startY + v2Dy,
                0,
            )
            val up = MotionEvent.obtain(
                downTime,
                downTime + 40L,
                MotionEvent.ACTION_UP,
                startX + v2Dx,
                startY + v2Dy,
                0,
            )
            try {
                standby.root.onTouchEvent(down)
                standby.root.onTouchEvent(firstMove)
                assertEquals(
                    "first drag frame after crossing slop must not jump",
                    0f,
                    standby.lyricsColumn.translationY,
                    0.5f,
                )
                standby.root.onTouchEvent(secondMove)
                standby.root.onTouchEvent(up)
            } finally {
                down.recycle()
                firstMove.recycle()
                secondMove.recycle()
                up.recycle()
            }
            val minScroll = minOf(0f, (standby.lyricsViewport.height - standby.lyricsColumn.height).toFloat())
            assertTrue(
                "drag should scroll content up: ${standby.lyricsColumn.translationY}",
                standby.lyricsColumn.translationY < -10f,
            )
            assertTrue(standby.lyricsColumn.translationY >= minScroll - 0.5f)
            assertTrue(standby.lyricsColumn.translationY <= 0.5f)
            assertTrue("top fade tracks translation", standby.lyricsViewport.topFadeProgress > 0f)
            assertEquals("drag release must never trigger tap exit", 0, exitCount)
            assertTrue(standby.root.manualTouchExitEnabled)
            val scrollBeforeRebind = standby.lyricsColumn.translationY

            standby.bind(
                title = "Untimed",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = timeline,
                preparedLines = allPrepared,
                activeIndex = activeIndex,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
                isUntimedLyrics = true,
            )
            layoutRoot1200()
            assertEquals(scrollBeforeRebind, standby.lyricsColumn.translationY, 1f)

            // 快速拖动会触发惯性滑行，待滑行完全停稳后再单击，避免命中「滑行中按下刹停」保护。
            var settleTicks = 0
            while (standby.isLyricsFlingActiveForTest && settleTicks < 240) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16L))
                settleTicks++
            }
            assertFalse("untimed lyrics fling should settle", standby.isLyricsFlingActiveForTest)

            assertTrue(dispatchTap(standby.root, startX, startY))
            assertEquals(1, exitCount)

            val newLines = (0 until 20).map { idx ->
                RichLyricLine(begin = 0L, end = 0L, text = "New Song Line $idx")
            }
            LyriconDataBridge.updateSong(
                Song(id = "untimed-song-2", name = "Untimed 2", artist = "Artist", lyrics = newLines)
            )
            val newTimeline = LyriconDataBridge.timelineSnapshot()
            val (newPrepared, newIndex) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
                timeline = newTimeline,
                style = style,
                playerPackageName = "com.example.music",
                context = activity,
                prefsOverride = prefs,
            )
            standby.root.configureManualTouchExit(
                enabled = true,
                exitMode = RootConstants.AOD_STANDBY_MANUAL_EXIT_ANY_TAP,
                onExitRequested = { exitCount++ },
            )
            standby.bind(
                title = "Untimed 2",
                artist = "Artist",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = null,
                timeline = newTimeline,
                preparedLines = newPrepared,
                activeIndex = newIndex,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
                isUntimedLyrics = true,
            )
            layoutRoot1200()
            assertEquals(0f, standby.lyricsColumn.translationY, 0.5f)
        } finally {
            standby.release()
        }
    }

    @Test
    fun `standby confirms no lyrics after safe wait and recovers when untimed lyrics arrive`() {
        val (controller, state, pair) = setupManualStandbyHarness(playing = true)
        prefs.edit()
            .putInt(
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_STYLE,
                RootConstants.STANDBY_NO_LYRIC_STYLE_MINIMAL,
            )
            .commit()
        LyriconDataBridge.updateSong(
            Song(
                id = "manual-standby-song",
                name = "Manual Song",
                artist = "Manual Artist",
                duration = 200_000L,
                lyrics = emptyList(),
            )
        )
        LyriconDataBridge.updateLyric("<html><body>502 Bad Gateway</body></html>")
        LyriconDataBridge.updatePlaybackState(true)
        NotificationMediaAodLyricHooker.applyState(controller, state)
        assertTrue(pair.first.performClick())
        val standby = requireNotNull(state.standbyOverlay)
        assertTrue(state.manualLockScreenStandby)
        assertFalse(standby.isMinimalModeActiveForTest)
        assertTrue("wait timer should start", state.noLyricPendingSinceUptimeMs > 0L)

        NotificationMediaAodLyricHooker.applyState(controller, state)
        assertFalse("must not confirm before safe wait", standby.isMinimalModeActiveForTest)

        state.noLyricPendingSinceUptimeMs =
            NotificationMediaAodLyricHooker.monotonicUptimeMs() -
                StandbyNoLyricPolicy.NO_LYRIC_SAFE_WAIT_MS - 100L
        NotificationMediaAodLyricHooker.applyState(controller, state)
        assertTrue("confirmed no lyrics should enter minimal mode", standby.isMinimalModeActiveForTest)
        assertEquals(View.VISIBLE, standby.minimalContainer?.visibility)

        LyriconDataBridge.updateSong(
            Song(
                id = "manual-standby-song",
                name = "Manual Song",
                artist = "Manual Artist",
                duration = 200_000L,
                lyrics = listOf(
                    RichLyricLine(begin = 0L, end = 0L, text = "Late one"),
                    RichLyricLine(begin = 0L, end = 0L, text = "Late two"),
                ),
            )
        )
        NotificationMediaAodLyricHooker.applyState(controller, state)
        assertFalse(standby.isMinimalModeActiveForTest)
        assertTrue(standby.isUntimedLyricsActiveForTest)
        assertEquals(2, standby.lyricsColumn.childCount)
    }

    @Test
    fun `apple untimed marker without body waits for pending third party probe before confirming no lyrics`() {
        val (controller, state, pair) = setupManualStandbyHarness(playing = true)
        prefs.edit()
            .putInt(
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_STYLE,
                RootConstants.STANDBY_NO_LYRIC_STYLE_MINIMAL,
            )
            .commit()
        var pending = true
        val probe: () -> Boolean = { pending }
        LyricsAvailability.addThirdPartyProbe(probe)
        try {
            LyriconDataBridge.updateSong(
                Song(
                    id = "manual-standby-song",
                    name = "Manual Song",
                    artist = "Manual Artist",
                    duration = 200_000L,
                    metadata = lyricMetadataOf(
                        LyricMetadataKeys.APPLE_NATIVE_LYRICS_UNTIMED to "true",
                    ),
                    lyrics = emptyList(),
                )
            )
            LyriconDataBridge.updatePlaybackState(true)
            NotificationMediaAodLyricHooker.applyState(controller, state)
            assertTrue(pair.first.performClick())
            val standby = requireNotNull(state.standbyOverlay)
            assertFalse("pending third party search must keep loading state", standby.isMinimalModeActiveForTest)
            assertFalse(state.noLyricPendingConfirmed)

            pending = false
            NotificationMediaAodLyricHooker.applyState(controller, state)
            assertTrue("settled third party with no body should confirm no lyrics", state.noLyricPendingConfirmed)
            assertTrue(standby.isMinimalModeActiveForTest)
        } finally {
            LyricsAvailability.removeThirdPartyProbe(probe)
        }
    }

    @Test
    fun `paused standby schedules no lyric timeout and resets confirmation on same song research`() {
        val (controller, state, pair) = setupManualStandbyHarness(playing = false)
        prefs.edit()
            .putInt(
                RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_STYLE,
                RootConstants.STANDBY_NO_LYRIC_STYLE_MINIMAL,
            )
            .commit()
        var pending = false
        val probe: () -> Boolean = { pending }
        LyricsAvailability.addThirdPartyProbe(probe)
        try {
            LyriconDataBridge.updateSong(
                Song(
                    id = "manual-standby-song",
                    name = "Manual Song",
                    artist = "Manual Artist",
                    duration = 200_000L,
                    lyrics = emptyList(),
                )
            )
            LyriconDataBridge.updatePlaybackState(false)
            NotificationMediaAodLyricHooker.applyState(controller, state)
            assertTrue(pair.first.performClick())
            val standby = requireNotNull(state.standbyOverlay)
            assertFalse(state.noLyricPendingConfirmed)
            assertNotNull("paused standby should schedule timeout re-evaluation", state.noLyricPendingTimeoutRunnable)

            shadowOf(Looper.getMainLooper()).idleFor(
                Duration.ofMillis(StandbyNoLyricPolicy.NO_LYRIC_SAFE_WAIT_MS + 100L),
            )
            assertTrue(state.noLyricPendingConfirmed)
            assertTrue(standby.isMinimalModeActiveForTest)
            assertNull(state.noLyricPendingTimeoutRunnable)

            pending = true
            NotificationMediaAodLyricHooker.applyState(controller, state)
            assertFalse("same song re-search must clear confirmed state", state.noLyricPendingConfirmed)
            assertFalse(standby.isMinimalModeActiveForTest)
            assertTrue(state.noLyricPendingSinceUptimeMs > 0L)

            pending = false
            NotificationMediaAodLyricHooker.applyState(controller, state)
            assertNotNull(state.noLyricPendingTimeoutRunnable)
            shadowOf(Looper.getMainLooper()).idleFor(
                Duration.ofMillis(StandbyNoLyricPolicy.NO_LYRIC_SAFE_WAIT_MS + 100L),
            )
            assertTrue(state.noLyricPendingConfirmed)
            assertTrue(standby.isMinimalModeActiveForTest)
        } finally {
            LyricsAvailability.removeThirdPartyProbe(probe)
        }
    }

    @Test
    fun `header visibility change is ignored during non-interactive full aod and keeps standby and card overlay`() {
        val (_, state, pair) = setupManualStandbyHarness(playing = true, interactive = false)
        val pm = activity.getSystemService(PowerManager::class.java)
        shadowOf(pm).setIsInteractive(false)
        NotificationMediaAodLyricHooker.onFullAodTransitionStarted(entering = true, fromDesktop = true)
        idle(20L)
        val standby = requireNotNull(state.standbyOverlay)
        assertTrue(state.fullAod)
        assertFalse(state.manualLockScreenStandby)

        val cardOverlay = createMinimalCardOverlay()
        cardOverlay.root.visibility = View.VISIBLE
        state.overlay = cardOverlay
        assertTrue("card overlay must be shown before header visibility event", cardOverlay.root.isShown)

        NotificationMediaAodLyricHooker.handleMediaHeaderVisibilityChanged(pair.first, View.VISIBLE)

        assertSame(standby, state.standbyOverlay)
        assertFalse("full AOD standby must not exit when media header becomes visible while non-interactive", standby.isExiting)
        assertEquals("card overlay must not be hidden during non-interactive full AOD", View.VISIBLE, cardOverlay.root.visibility)
    }

    @Test
    fun `header visibility change is ignored during non-interactive pending full aod grace window`() {
        val (_, state, pair) = setupManualStandbyHarness(playing = true, interactive = false)
        val pm = activity.getSystemService(PowerManager::class.java)
        shadowOf(pm).setIsInteractive(false)
        NotificationMediaAodLyricHooker.onFullAodTransitionStarted(entering = true, fromDesktop = true)
        idle(20L)
        val standby = requireNotNull(state.standbyOverlay)
        state.fullAod = false
        state.manualLockScreenStandby = false
        state.pendingFullAodGraceUntilMs = NotificationMediaAodLyricHooker.monotonicUptimeMs() + 500L

        val cardOverlay = createMinimalCardOverlay()
        cardOverlay.root.visibility = View.VISIBLE
        state.overlay = cardOverlay
        assertTrue("card overlay must be shown before header visibility event", cardOverlay.root.isShown)

        NotificationMediaAodLyricHooker.handleMediaHeaderVisibilityChanged(pair.first, View.VISIBLE)

        assertSame(standby, state.standbyOverlay)
        assertFalse("standby must not exit during non-interactive pendingFullAodGraceUntilMs window", standby.isExiting)
        assertEquals("card overlay must not be hidden during non-interactive grace window", View.VISIBLE, cardOverlay.root.visibility)
    }

    @Test
    fun `header visibility change still dismisses normal standby when interactive even if fullAod is still true`() {
        val (_, state, pair) = setupManualStandbyHarness(playing = true, interactive = false)
        val pm = activity.getSystemService(PowerManager::class.java)
        shadowOf(pm).setIsInteractive(false)
        NotificationMediaAodLyricHooker.onFullAodTransitionStarted(entering = true, fromDesktop = true)
        idle(20L)
        val standby = requireNotNull(state.standbyOverlay)
        assertTrue(state.fullAod)
        assertFalse(state.manualLockScreenStandby)

        val cardOverlay = createMinimalCardOverlay()
        cardOverlay.root.visibility = View.VISIBLE
        state.overlay = cardOverlay
        assertTrue("card overlay must be shown before header visibility event", cardOverlay.root.isShown)

        shadowOf(pm).setIsInteractive(true)
        NotificationMediaAodLyricHooker.handleMediaHeaderVisibilityChanged(pair.first, View.VISIBLE)

        assertTrue(
            "interactive header visibility change must dismiss normal standby even if fullAod has not flipped yet",
            standby.isExiting || state.standbyOverlay == null,
        )
        assertEquals(View.GONE, cardOverlay.root.visibility)
    }

    private fun testCoverDrawable(color: Int): android.graphics.drawable.BitmapDrawable {
        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(color)
        }
        return android.graphics.drawable.BitmapDrawable(activity.resources, bmp)
    }

    @Test
    @Config(qualifiers = "w400dp-h890dp-xxhdpi")
    fun `portrait full height source and aspect changes animate panelTop smoothly without jump or lyrics reset`() {
        val outDir = java.io.File("build/reports/standby-portrait-geometry-transition").apply { mkdirs() }
        val sb = StringBuilder()
        val appleProvider = com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
            .OFFICIAL_PROVIDER_PACKAGE_PREFIX + "applemusic"
        val applePkg = com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
            .APPLE_MUSIC_PACKAGE_NAME
        val origLyricPkg = LyriconDataBridge.currentLyricPackageName
        val origSong = LyriconDataBridge.currentSong
        val prefs = activity.getSharedPreferences("test_standby_geo", android.content.Context.MODE_PRIVATE)
        com.juren233.hyperlyricsenhanced.common.media.StandbyAnimatedArtworkCache.clearPlayers(setOf(applePkg))
        val rootContainer = FrameLayout(activity)
        activity.setContentView(rootContainer)
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            standby.root.layoutParams = FrameLayout.LayoutParams(1200, 2670)
            standby.root.updateOrientationMode(RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT)
            val widthSpec = View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY)
            val heightSpec = View.MeasureSpec.makeMeasureSpec(2670, View.MeasureSpec.EXACTLY)
            fun doLayout() {
                rootContainer.measure(widthSpec, heightSpec)
                rootContainer.layout(0, 0, 1200, 2670)
            }
            doLayout()

            LyriconDataBridge.currentLyricPackageName = appleProvider
            LyriconDataBridge.updateSong(
                Song(
                    id = "geo-song-1",
                    name = "Geometry Song",
                    artist = "Artist",
                    lyrics = (0..5).map { idx ->
                        RichLyricLine(begin = idx * 3_000L, end = (idx + 1) * 3_000L, text = "Lyric line $idx")
                    },
                ),
            )
            val lines = (0..5).map { idx -> preparedLine("Lyric line $idx") }
            val style = lockScreenAodTextStyle(prefs).copy(
                lockScreenStyle = RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
                standbyAnimatedCoverMode = RootConstants.AOD_STANDBY_ANIMATED_COVER_ALWAYS,
                standbyOrientationMode = RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT,
            )
            val timeline = LyriconDataBridge.timelineSnapshot()
            fun bind(title: String = "Geometry Song") {
                standby.bind(
                    title = title,
                    artist = "Artist",
                    packageName = applePkg,
                    artworkIcon = null,
                    fallbackAlbumDrawable = null,
                    timeline = timeline,
                    preparedLines = lines,
                    activeIndex = 2,
                    style = style,
                    simplifyTraditional = false,
                    removeCjkSpaces = false,
                    playing = true,
                    aodActive = true,
                    mainTypeface = null,
                    secondaryTypeface = null,
                )
                doLayout()
            }
            fun cacheAnimated(aspect: Float) {
                val frame = com.juren233.hyperlyricsenhanced.provider.OfficialProviderControlProtocol
                    .decodeAnimatedArtwork(
                        com.juren233.hyperlyricsenhanced.provider.OfficialProviderControlProtocol
                            .encodeAnimatedArtwork(
                                currentId = "geo-song-1",
                                currentTitle = "Geometry Song",
                                currentArtist = "Artist",
                                albumId = "alb-geo",
                                videoUrl = "https://127.0.0.1/geo.m3u8",
                                aspectRatio = aspect,
                            ),
                    )!!
                com.juren233.hyperlyricsenhanced.common.media.StandbyAnimatedArtworkCache.accept(
                    providerPackageName = appleProvider,
                    playerPackageName = applePkg,
                    frame = frame,
                )
            }

            // 初始绑定：静态 1:1 全高样式（直接落位）。
            bind()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            doLayout()
            val expectedStatic = StandbyAodPolicy.resolveLayoutMetrics(
                canvasWidth = 1200f,
                canvasHeight = 2670f,
                cutoutLeft = 0f,
                cutoutRight = 0f,
                density = activity.resources.displayMetrics.density,
                fullHeightFraction = 1f,
                coverAspectRatio = 1f,
                isAnimatedCoverSource = false,
            )
            val expectedDyn = StandbyAodPolicy.resolveLayoutMetrics(
                canvasWidth = 1200f,
                canvasHeight = 2670f,
                cutoutLeft = 0f,
                cutoutRight = 0f,
                density = activity.resources.displayMetrics.density,
                fullHeightFraction = 1f,
                coverAspectRatio = 0.75f,
                isAnimatedCoverSource = true,
            )
            val staticPanelTop = expectedStatic.rightPanelTop
            val dynPanelTop = expectedDyn.rightPanelTop
            val fixedBottom = expectedStatic.rightPanelBottom
            assertEquals(fixedBottom, expectedDyn.rightPanelBottom, 0.5f)
            assertTrue("Expected dynamic 3:4 panelTop > static 1:1 panelTop", dynPanelTop > staticPanelTop + 100f)
            assertEquals(staticPanelTop, standby.currentDisplayedPanelTopForTest, 1f)

            // 模拟已初始化滚动位置，验证过渡期间不会被逐帧重置。
            standby.lyricsColumn.translationY = -123.5f

            // 1) 静态 1:1 → 动态 3:4：首帧无跳、底边固定、单调下移、歌词 translationY 不被重置。
            cacheAnimated(0.75f)
            bind()
            assertTrue("Portrait source change must animate smoothly", standby.isPortraitGeometryAnimatingForTest)
            val firstFrameTop = standby.currentDisplayedPanelTopForTest
            assertEquals("Frame 0 must stay at old static panelTop (zero jump)", staticPanelTop, firstFrameTop, 1f)

            val samplesStaticToDyn = ArrayList<Float>()
            samplesStaticToDyn += firstFrameTop
            repeat(12) { step ->
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(40))
                doLayout()
                val topNow = standby.currentDisplayedPanelTopForTest
                samplesStaticToDyn += topNow
                assertEquals("Bottom edge must stay fixed during transition", fixedBottom, standby.rightPanel.bottom.toFloat(), 2f)
                assertEquals("Lyrics translationY must not be reset on panel resize frame", -123.5f, standby.lyricsColumn.translationY, 0.5f)
                if (step == 2) {
                    // 重复 bind 同目标不得重启或回跳
                    bind()
                    assertTrue("Duplicate bind must keep animation running", standby.isPortraitGeometryAnimatingForTest)
                    assertTrue("Duplicate bind must not jump back", standby.currentDisplayedPanelTopForTest >= topNow - 0.5f)
                }
            }
            for (i in 1 until samplesStaticToDyn.size) {
                assertTrue(
                    "Static->Dynamic panelTop must be monotonically non-decreasing: $samplesStaticToDyn",
                    samplesStaticToDyn[i] >= samplesStaticToDyn[i - 1] - 0.5f,
                )
            }
            assertEquals(dynPanelTop, standby.currentDisplayedPanelTopForTest, 1.5f)
            sb.appendLine("STATIC_TO_DYN: $samplesStaticToDyn")

            // 2) 动态 3:4 → 静态 1:1，并在 ~120ms 快速反向回动态 3:4，检查无缝续接。
            com.juren233.hyperlyricsenhanced.common.media.StandbyAnimatedArtworkCache.clearPlayers(setOf(applePkg))
            bind()
            assertTrue(standby.isPortraitGeometryAnimatingForTest)
            assertEquals("Reverse start must stay at dynamic panelTop", dynPanelTop, standby.currentDisplayedPanelTopForTest, 1.5f)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(120))
            doLayout()
            val midBeforeReverse = standby.currentDisplayedPanelTopForTest
            assertTrue("Should be mid-flight before reverse: $midBeforeReverse (between $staticPanelTop and $dynPanelTop)", midBeforeReverse > staticPanelTop + 10f && midBeforeReverse < dynPanelTop - 10f)

            cacheAnimated(0.75f)
            bind()
            assertTrue(standby.isPortraitGeometryAnimatingForTest)
            val afterReverseStart = standby.currentDisplayedPanelTopForTest
            assertEquals("Mid-flight reverse must continue from exact displayed panelTop", midBeforeReverse, afterReverseStart, 1.5f)
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(StandbyAodPolicy.FULL_HEIGHT_STYLE_TRANSITION_DURATION_MS + 100L))
            doLayout()
            assertEquals(dynPanelTop, standby.currentDisplayedPanelTopForTest, 1.5f)
            sb.appendLine("MID_REVERSE: mid=$midBeforeReverse afterReverseStart=$afterReverseStart final=${standby.currentDisplayedPanelTopForTest}")

            // 3) 隐藏/释放取消检查。
            com.juren233.hyperlyricsenhanced.common.media.StandbyAnimatedArtworkCache.clearPlayers(setOf(applePkg))
            bind()
            assertTrue(standby.isPortraitGeometryAnimatingForTest)
            standby.onHostVisibilityChanged(false)
            assertFalse("Hide must cancel portrait geometry animation", standby.isPortraitGeometryAnimatingForTest)

            // 4) 输出真实 Standby View 渲染帧序列（首帧 / 中间 / 完成，含合成测试封面与标题/歌词）。
            val thumbW = 300
            val thumbH = 668
            val synthCover = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888).apply {
                val c = android.graphics.Canvas(this)
                c.drawColor(Color.rgb(34, 62, 108))
                c.drawCircle(200f, 175f, 110f, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(220, 150, 92) })
                c.drawRect(0f, 290f, 400f, 400f, android.graphics.Paint().apply { color = Color.rgb(24, 38, 66) })
            }
            standby.commitArtworkForTest(synthCover, MediaFlowArtwork.prepare(synthCover, blur = false))
            val labels = listOf("首帧(静态1:1)", "过渡中(~120ms)", "完成(动态3:4)")
            val sheet = Bitmap.createBitmap(thumbW * 3, thumbH + 56, Bitmap.Config.ARGB_8888)
            val sc = android.graphics.Canvas(sheet)
            sc.drawColor(Color.rgb(12, 12, 16))
            val lp = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Color.LTGRAY; textSize = 18f }
            fun snapView(col: Int, caption: String) {
                val full = Bitmap.createBitmap(1200, 2670, Bitmap.Config.ARGB_8888)
                standby.root.draw(android.graphics.Canvas(full))
                val scaled = Bitmap.createScaledBitmap(full, thumbW, thumbH, true)
                sc.drawBitmap(scaled, (col * thumbW).toFloat(), 0f, null)
                sc.drawText(caption, col * thumbW + 10f, thumbH + 28f, lp)
                full.recycle()
                scaled.recycle()
            }
            // 重新从静态 1:1 切到动态 3:4 采集真实 View 渲染帧
            com.juren233.hyperlyricsenhanced.common.media.StandbyAnimatedArtworkCache.clearPlayers(setOf(applePkg))
            standby.onHostVisibilityChanged(true)
            bind()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(StandbyAodPolicy.FULL_HEIGHT_STYLE_TRANSITION_DURATION_MS + 100L))
            doLayout()
            cacheAnimated(0.75f)
            bind()
            snapView(0, "${labels[0]} y=${standby.currentDisplayedPanelTopForTest.toInt()}")
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(120))
            doLayout()
            snapView(1, "${labels[1]} y=${standby.currentDisplayedPanelTopForTest.toInt()}")
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(StandbyAodPolicy.FULL_HEIGHT_STYLE_TRANSITION_DURATION_MS + 100L))
            doLayout()
            snapView(2, "${labels[2]} y=${standby.currentDisplayedPanelTopForTest.toInt()}")
            sc.drawText("Synthetic cover + Robolectric View render (not real GPU/OLED)", 10f, thumbH + 50f, lp)
            java.io.FileOutputStream(java.io.File(outDir, "transition_frames.png")).use {
                sheet.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            java.io.File(outDir, "transition_report.txt").writeText(sb.toString())
        } finally {
            standby.release()
            com.juren233.hyperlyricsenhanced.common.media.StandbyAnimatedArtworkCache.clearPlayers(setOf(applePkg))
            LyriconDataBridge.currentLyricPackageName = origLyricPkg
            LyriconDataBridge.currentSong = origSong
        }
    }

    @Test
    @Config(qualifiers = "w400dp-h890dp-xxhdpi")
    fun `standby artwork rejects app icon and system placeholders without dropping real low res art and handles stale callbacks`() {
        // 1) 占位 drawable 过滤验证：不按小尺寸/颜色盲删真实低清封面。
        assertTrue(
            "ColorDrawable placeholder must be rejected",
            isStandbyFallbackPlaceholderDrawable(activity, activity.packageName, android.graphics.drawable.ColorDrawable(Color.BLACK)),
        )
        assertTrue(
            "GradientDrawable placeholder must be rejected",
            isStandbyFallbackPlaceholderDrawable(activity, activity.packageName, android.graphics.drawable.GradientDrawable()),
        )
        val vector = android.graphics.drawable.VectorDrawable()
        assertTrue(
            "VectorDrawable placeholder must be rejected",
            isStandbyFallbackPlaceholderDrawable(activity, activity.packageName, vector),
        )
        val adaptive = android.graphics.drawable.AdaptiveIconDrawable(
            android.graphics.drawable.ColorDrawable(Color.DKGRAY),
            android.graphics.drawable.ColorDrawable(Color.WHITE),
        )
        assertTrue(
            "AdaptiveIconDrawable app icon must be rejected",
            isStandbyFallbackPlaceholderDrawable(activity, activity.packageName, adaptive),
        )
        val layeredPlaceholder = android.graphics.drawable.LayerDrawable(
            arrayOf(android.graphics.drawable.ColorDrawable(Color.BLACK), android.graphics.drawable.VectorDrawable()),
        )
        assertTrue(
            "LayerDrawable of only placeholders must be rejected",
            isStandbyFallbackPlaceholderDrawable(activity, activity.packageName, layeredPlaceholder),
        )

        // 与当前包桌面图标一致的位图必须被拦截。
        val appIconBmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            val c = android.graphics.Canvas(this)
            c.drawColor(Color.rgb(20, 140, 220))
            c.drawCircle(32f, 32f, 18f, android.graphics.Paint().apply { color = Color.WHITE })
        }
        val appIconDrawable = android.graphics.drawable.BitmapDrawable(activity.resources, appIconBmp)
        shadowOf(activity.packageManager).setApplicationIcon(activity.packageName, appIconDrawable)
        val sameAsAppIcon = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            val c = android.graphics.Canvas(this)
            c.drawColor(Color.rgb(20, 140, 220))
            c.drawCircle(32f, 32f, 18f, android.graphics.Paint().apply { color = Color.WHITE })
        }
        assertTrue(
            "Bitmap matching launcher app icon must be rejected",
            isStandbyFallbackPlaceholderDrawable(
                activity,
                activity.packageName,
                android.graphics.drawable.BitmapDrawable(activity.resources, sameAsAppIcon),
                snapshotBitmap = sameAsAppIcon,
            ),
        )

        // 真实低清封面（即便只有 48×48、偏暗配色）绝不误杀。
        val realLowRes = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888).apply {
            val c = android.graphics.Canvas(this)
            c.drawColor(Color.rgb(32, 24, 28))
            c.drawRect(4f, 6f, 44f, 30f, android.graphics.Paint().apply { color = Color.rgb(190, 90, 70) })
            c.drawCircle(18f, 36f, 8f, android.graphics.Paint().apply { color = Color.rgb(70, 160, 130) })
        }
        assertFalse(
            "Real low-res album cover must NOT be dropped",
            isStandbyFallbackPlaceholderDrawable(
                activity,
                activity.packageName,
                android.graphics.drawable.BitmapDrawable(activity.resources, realLowRes),
                snapshotBitmap = realLowRes,
            ),
        )
        // LayerDrawable 包裹真实封面也不得误杀。
        val layeredReal = android.graphics.drawable.LayerDrawable(
            arrayOf(
                android.graphics.drawable.ColorDrawable(Color.BLACK),
                android.graphics.drawable.BitmapDrawable(activity.resources, realLowRes),
            ),
        )
        assertFalse(
            "LayerDrawable wrapping real bitmap must NOT be dropped",
            isStandbyFallbackPlaceholderDrawable(activity, activity.packageName, layeredReal, snapshotBitmap = realLowRes),
        )

        // 1b) artworkIcon 入口：仅过滤可证实匹配应用图标/已知占位的资源或位图，不泛杀矢量或小图。
        StandbyPlaceholderFingerprintCache.clearForTest()
        assertFalse(
            "artworkIcon entry must NOT blanket-reject arbitrary VectorDrawable",
            isStandbyConfirmedPlaceholderDrawable(activity, activity.packageName, android.graphics.drawable.VectorDrawable()),
        )
        assertFalse(
            "artworkIcon entry must NOT reject real small 48x48 cover",
            isStandbyConfirmedPlaceholderDrawable(
                activity,
                activity.packageName,
                android.graphics.drawable.BitmapDrawable(activity.resources, realLowRes),
                snapshotBitmap = realLowRes,
            ),
        )
        assertTrue(
            "artworkIcon entry MUST reject bitmap matching launcher app icon",
            isStandbyConfirmedPlaceholderDrawable(
                activity,
                activity.packageName,
                android.graphics.drawable.BitmapDrawable(activity.resources, sameAsAppIcon),
                snapshotBitmap = sameAsAppIcon,
            ),
        )

        // 1c) 未预热（未确认）包在主线程禁止首帧直出 fallback，避免闪出占位。
        val unseenPkg = "com.example.unseen.placeholder"
        StandbyPlaceholderFingerprintCache.clearForTest()
        assertFalse(
            "Unconfirmed package fallback must NOT instant-display on main thread",
            StandbyPlaceholderFingerprintCache.isConfirmedSafeForInstantDisplay(
                activity,
                unseenPkg,
                android.graphics.drawable.BitmapDrawable(activity.resources, realLowRes),
            ),
        )
        StandbyPlaceholderFingerprintCache.prewarmForContext(activity, unseenPkg)
        assertTrue(
            "Verified real BitmapDrawable may instant-display once fingerprint cache is warmed",
            StandbyPlaceholderFingerprintCache.isConfirmedSafeForInstantDisplay(
                activity,
                unseenPkg,
                android.graphics.drawable.BitmapDrawable(activity.resources, realLowRes),
            ),
        )

        // 2) 验证 loadCoverBitmap 末尾已彻底删除 getApplicationIcon 兜底。
        val loadMethod = Class.forName(
            "com.juren233.hyperlyricsenhanced.root.mediacard.notification.NotificationMediaAodStandbyOverlayKt",
        ).getDeclaredMethod(
            "loadCoverBitmap",
            android.content.Context::class.java,
            String::class.java,
            android.graphics.drawable.Icon::class.java,
            String::class.java,
            Bitmap::class.java,
        ).apply { isAccessible = true }
        val loadedNull = loadMethod.invoke(null, activity, "No Cover Track", null, activity.packageName, null)
        assertNull("loadCoverBitmap must return null instead of falling back to appIcon", loadedNull)

        // 3) 真实 StandbyOverlay 生命周期：冷启动无图用背景、切歌等待保持旧封面与原几何、延迟/空结果/重复刷新/快切A→B→C、缓存命中失效旧请求、交叉淡入连续帧、释放清理。
        StandbyArtworkCache.clear()
        val outDir = java.io.File("build/reports/standby-cover-handoff").apply { mkdirs() }
        val report = StringBuilder()
        val prefs = activity.getSharedPreferences("test_standby_handoff", android.content.Context.MODE_PRIVATE)
        val rootContainer = FrameLayout(activity)
        activity.setContentView(rootContainer)
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            standby.root.layoutParams = FrameLayout.LayoutParams(1200, 2670)
            standby.root.updateOrientationMode(RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT)
            val widthSpec = View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY)
            val heightSpec = View.MeasureSpec.makeMeasureSpec(2670, View.MeasureSpec.EXACTLY)
            fun doLayout() {
                rootContainer.measure(widthSpec, heightSpec)
                rootContainer.layout(0, 0, 1200, 2670)
            }
            doLayout()
            val updateArtworkMethod = StandbyOverlay::class.java.getDeclaredMethod(
                "updateArtwork",
                String::class.java,
                String::class.java,
                String::class.java,
                android.graphics.drawable.Icon::class.java,
                android.graphics.drawable.Drawable::class.java,
                Boolean::class.javaPrimitiveType,
            ).apply { isAccessible = true }
            val commitMethod = StandbyOverlay::class.java.getDeclaredMethod(
                "commitArtwork",
                Bitmap::class.java,
                MediaFlowArtwork::class.java,
                Boolean::class.javaPrimitiveType,
            ).apply { isAccessible = true }
            val style = lockScreenAodTextStyle(prefs).copy(
                lockScreenStyle = RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
                standbyAnimatedCoverMode = RootConstants.AOD_STANDBY_ANIMATED_COVER_ALWAYS,
                standbyOrientationMode = RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT,
            )
            fun bindTrack(title: String, artist: String, fallback: android.graphics.drawable.Drawable? = null, ver: Int) {
                LyriconDataBridge.updateSong(
                    Song(
                        id = "song-$ver",
                        name = title,
                        artist = artist,
                        lyrics = listOf(RichLyricLine(begin = 0L, end = 5_000L, text = "Line of $title")),
                    ),
                )
                standby.bind(
                    title = title,
                    artist = artist,
                    packageName = activity.packageName,
                    artworkIcon = null,
                    fallbackAlbumDrawable = fallback,
                    timeline = LyriconDataBridge.timelineSnapshot(),
                    preparedLines = listOf(preparedLine("Line of $title")),
                    activeIndex = 0,
                    style = style,
                    simplifyTraditional = false,
                    removeCjkSpaces = false,
                    playing = true,
                    aodActive = true,
                    mainTypeface = null,
                    secondaryTypeface = null,
                )
                doLayout()
            }

            // (a) 冷启动 + 占位 ColorDrawable：不得直出占位，背景保持透明由流体承接。
            updateArtworkMethod.invoke(standby, "Cold", "A", activity.packageName, null, android.graphics.drawable.ColorDrawable(Color.BLACK), true)
            assertNull("Cold start placeholder must not render in coverImageView", standby.coverImageView.drawable)
            assertNull("Cold start no-cover staticCoverContainer background must stay transparent", standby.staticCoverBackgroundColorForTest)
            report.appendLine("COLD_START: drawable=null bg=null (fluid bg shows through)")

            // 同 token 空结果有界重试：超过 3 次后停止重复投递。
            standby.commitArtworkForTest(null, null)
            repeat(6) {
                updateArtworkMethod.invoke(standby, "Cold", "A", activity.packageName, null, null, true)
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(20))
            }
            assertTrue("Empty artwork retries must be bounded (<=3), got ${standby.artworkEmptyRetryCountForTest}", standby.artworkEmptyRetryCountForTest <= 3)

            // (b) Song A（合成纹理暖红 1:1 真实封面）就绪并显示，记录原几何 panelTop。
            bindTrack("SongA", "ArtistA", fallback = null, ver = 1)
            val songABmp = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888).apply {
                val c = android.graphics.Canvas(this)
                c.drawColor(Color.rgb(122, 34, 42))
                c.drawCircle(200f, 165f, 108f, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(228, 124, 96) })
                c.drawRect(0f, 285f, 400f, 400f, android.graphics.Paint().apply { color = Color.rgb(74, 20, 28) })
            }
            val songAFlow = MediaFlowArtwork.prepare(songABmp, blur = false)!!
            standby.commitArtworkForTest(songABmp, songAFlow)
            doLayout()
            assertSame(songABmp, standby.currentCoverBitmapForTest)
            assertNotNull("Real cover should restore backing color", standby.staticCoverBackgroundColorForTest)
            val panelTopA = standby.currentDisplayedPanelTopForTest

            // (b2) 同曲目仅歌词版本号变化（isSongVersionChanged）不得进入封面等待。
            bindTrack("SongA", "ArtistA", fallback = null, ver = 2)
            assertFalse(
                "Same-track songVersion change must NOT enter waitingForNewTrackCover",
                standby.waitingForNewTrackCoverForTest,
            )

            // (c) 切歌 Song A -> Song B（无封面/占位/空结果/重复刷新）：标题歌词更新，A 封面与原几何全程保持不清空/不回收/不淡出！
            bindTrack("SongB", "ArtistB", fallback = android.graphics.drawable.ColorDrawable(Color.BLACK), ver = 3)
            assertTrue("Switch to SongB with visible SongA must enter waiting state", standby.waitingForNewTrackCoverForTest)
            val seqB = standby.artworkRequestSeqForTest
            commitMethod.invoke(standby, null, null, true)
            repeat(4) {
                bindTrack("SongB", "ArtistB", fallback = null, ver = 3)
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(30))
                doLayout()
            }
            assertFalse("SongA bitmap must NOT be recycled while waiting for SongB", songABmp.isRecycled)
            assertSame("SongA must stay displayed while SongB has empty/placeholder result", songABmp, standby.currentCoverBitmapForTest)
            assertNotNull("Backing color must stay intact while holding SongA", standby.staticCoverBackgroundColorForTest)
            assertEquals("Geometry panelTop must NOT change while waiting for SongB", panelTopA, standby.currentDisplayedPanelTopForTest, 1f)
            assertEquals(1f, standby.coverImageView.alpha, 0.001f)
            report.appendLine("HOLD_A_FOR_B: waiting=${standby.waitingForNewTrackCoverForTest} recycled=${songABmp.isRecycled} panelTop=$panelTopA")

            // 拍摄真实 View 帧图（首帧 A / 等待 B 保留 A 封面+B 标题歌词 / C 交叉淡入中 / 完成 C）
            val thumbW = 280
            val thumbH = 623
            val sheet = Bitmap.createBitmap(4 * thumbW, thumbH + 56, Bitmap.Config.ARGB_8888)
            val sc = android.graphics.Canvas(sheet)
            sc.drawColor(Color.rgb(12, 12, 16))
            val lp = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Color.LTGRAY; textSize = 17f }
            fun snapRealView(col: Int, caption: String) {
                val full = Bitmap.createBitmap(1200, 2670, Bitmap.Config.ARGB_8888)
                standby.root.draw(android.graphics.Canvas(full))
                val scaled = Bitmap.createScaledBitmap(full, thumbW, thumbH, true)
                sc.drawBitmap(scaled, (col * thumbW).toFloat(), 0f, null)
                sc.drawText(caption, col * thumbW + 10f, thumbH + 28f, lp)
                full.recycle()
                scaled.recycle()
            }
            // 先切回 A 拍首帧，再切 B 拍等待帧
            bindTrack("SongA", "ArtistA", fallback = null, ver = 4)
            standby.commitArtworkForTest(songABmp, songAFlow)
            doLayout()
            snapRealView(0, "首帧 SongA")
            bindTrack("SongB", "ArtistB", fallback = android.graphics.drawable.ColorDrawable(Color.BLACK), ver = 5)
            commitMethod.invoke(standby, null, null, true)
            doLayout()
            snapRealView(1, "等待 B(保持A+B词)")

            // (d) 快切 B -> C（新曲 C 合成纹理蓝 4:5 封面到达）：B 序列号已失效，A 与 C 平滑交叉淡入并同步推进布局。
            bindTrack("SongC", "ArtistC", fallback = null, ver = 6)
            val seqC = standby.artworkRequestSeqForTest
            assertTrue("Fast switch B->C must invalidate B requestSeq ($seqC > $seqB)", seqC > seqB)
            assertSame("SongA must hold until SongC arrives", songABmp, standby.currentCoverBitmapForTest)

            val songCBmp = Bitmap.createBitmap(400, 500, Bitmap.Config.ARGB_8888).apply {
                val c = android.graphics.Canvas(this)
                c.drawColor(Color.rgb(28, 72, 134))
                c.drawCircle(200f, 195f, 118f, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(112, 186, 240) })
                c.drawRect(0f, 350f, 400f, 500f, android.graphics.Paint().apply { color = Color.rgb(18, 42, 82) })
            }
            val songCFlow = MediaFlowArtwork.prepare(songCBmp, blur = false)!!
            commitMethod.invoke(standby, songCBmp, songCFlow, true)
            assertFalse("Waiting state must clear when SongC real cover commits", standby.waitingForNewTrackCoverForTest)
            assertTrue("Crossfade A->C must start when SongC arrives", standby.isCoverCrossfadeRunningForTest)
            assertSame("Underlay must hold SongA during crossfade", songABmp, (standby.coverUnderlayView.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap)
            assertSame("Overlay must hold SongC during crossfade", songCBmp, (standby.coverImageView.drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap)

            val frameAlphas = ArrayList<Float>()
            val stepMs = listOf(0L, 60L, 80L, 80L, 80L, 140L)
            stepMs.forEachIndexed { idx, dt ->
                if (dt > 0L) shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(dt))
                doLayout()
                val a = standby.coverImageView.alpha
                frameAlphas += a
                if (idx == 2) snapRealView(2, "交叉淡入 a=${"%.2f".format(a)}")
            }
            snapRealView(3, "完成 SongC")
            sc.drawText("Synthetic covers + real Robolectric Standby View render (not real GPU/OLED/video)", 10f, thumbH + 50f, lp)
            assertEquals("Crossfade must end opaque at alpha=1", 1f, frameAlphas.last(), 0.001f)
            assertTrue("Crossfade start must be near 0", frameAlphas.first() <= 0.05f)
            for (i in 1 until frameAlphas.size) {
                assertTrue("Crossfade alpha must be monotonically non-decreasing: $frameAlphas", frameAlphas[i] >= frameAlphas[i - 1] - 0.001f)
            }
            java.io.FileOutputStream(java.io.File(outDir, "handoff_crossfade_frames.png")).use {
                sheet.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            report.appendLine("CROSSFADE_A_TO_C_ALPHAS: $frameAlphas")

            // (d2) 动态视频状态可控替身验证：
            // - 同 URL 复用直接结束等待；
            // - 稳定播放时迟到同曲静图只更新隐藏后备，不改变 staticCoverContainer.alpha (保持 0f)；
            // - 新视频尚未首帧时新曲静图先到，几何先跟可见静态，再随首帧切到动态；
            // - 抓帧失败且无静态后备时 pauseForTrackHandoff 不清空唯一旧视频帧。
            val player = requireNotNull(standby.animatedCoverPlayerForTest)
            val boundArtworkField = StandbyAnimatedCoverPlayer::class.java.getDeclaredField("boundArtwork").apply { isAccessible = true }
            val firstFrameField = StandbyAnimatedCoverPlayer::class.java.getDeclaredField("firstFrameShown").apply { isAccessible = true }
            val artSameUrl = com.juren233.hyperlyricsenhanced.common.media.StandbyAnimatedArtwork(
                currentId = "id-same",
                currentTitle = "Same",
                currentArtist = "Artist",
                albumId = "alb-same",
                videoUrl = "https://127.0.0.1/same.m3u8",
                previewImageUrl = "",
                aspectRatio = 0.75f,
            )
            boundArtworkField.set(player, artSameUrl)
            firstFrameField.setBoolean(player, true)
            standby.coverTextureView?.visibility = View.VISIBLE
            standby.staticCoverContainer.alpha = 0f

            // 稳定视频时迟到同曲静图 -> 只更新隐藏后备，alpha 保持 0f，且仍继续走共有尾部更新流体背景（避免沿用旧曲 A 背景）
            standby.flowBackground.syncToHandoffFrame(0f, artwork = songCFlow)
            val flowBeforeLateStatic = standby.flowBackground.displayedArtwork
            assertSame("Before late static arrives, flow still matches SongC", songCFlow, flowBeforeLateStatic)
            val waitingField = StandbyOverlay::class.java.getDeclaredField("waitingForNewTrackCover").apply { isAccessible = true }
            waitingField.setBoolean(standby, false)
            val lateStaticBmp = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.MAGENTA) }
            val lateStaticFlow = MediaFlowArtwork.prepare(lateStaticBmp, blur = false)!!
            commitMethod.invoke(standby, lateStaticBmp, lateStaticFlow, true)
            assertEquals("Late same-track static art must NOT cover active video", 0f, standby.staticCoverContainer.alpha, 0.001f)
            assertEquals("Active video TextureView must remain VISIBLE", View.VISIBLE, standby.textureViewVisibilityForTest)
            assertSame(lateStaticBmp, standby.currentCoverBitmapForTest)
            assertSame("Shared tail must update flowBackground to new artwork even while video is playing", lateStaticFlow, standby.flowBackground.displayedArtwork)
            assertTrue("Flow artwork must have updated from previous track", standby.flowBackground.displayedArtwork !== flowBeforeLateStatic)

            // 同 URL 复用直接结束等待
            waitingField.setBoolean(standby, true)
            val applyAnimMethod = StandbyOverlay::class.java.getDeclaredMethod(
                "applyAnimatedCoverState",
                com.juren233.hyperlyricsenhanced.common.media.StandbyAnimatedArtwork::class.java,
                Int::class.javaPrimitiveType,
                Boolean::class.javaPrimitiveType,
            ).apply { isAccessible = true }
            applyAnimMethod.invoke(standby, artSameUrl, RootConstants.AOD_STANDBY_ANIMATED_COVER_ALWAYS, true)
            assertFalse("Reusing currently displayed video URL must immediately exit waiting state", standby.waitingForNewTrackCoverForTest)

            // 抓帧失败且无静态后备 -> 保持唯一旧视频帧（TextureView 仍可见）
            standby.coverImageView.setImageDrawable(null)
            StandbyOverlay::class.java.getDeclaredField("ownedCoverBitmap").apply { isAccessible = true }.set(standby, null)
            firstFrameField.setBoolean(player, true)
            standby.coverTextureView?.visibility = View.VISIBLE
            waitingField.setBoolean(standby, true)
            val artNewUrl = com.juren233.hyperlyricsenhanced.common.media.StandbyAnimatedArtwork(
                currentId = "id-new",
                currentTitle = "New",
                currentArtist = "Artist",
                albumId = "alb-new",
                videoUrl = "https://127.0.0.1/new.m3u8",
                previewImageUrl = "",
                aspectRatio = 0.75f,
            )
            applyAnimMethod.invoke(standby, artNewUrl, RootConstants.AOD_STANDBY_ANIMATED_COVER_ALWAYS, true)
            assertEquals("Capture failure with no static backing must keep old TextureView VISIBLE", View.VISIBLE, standby.textureViewVisibilityForTest)
            assertTrue("Must remain waiting until new real frame/static arrives", standby.waitingForNewTrackCoverForTest)

            // 新视频未首帧前新曲静图先到 -> 几何先跟可见静态，再随首帧切动态
            firstFrameField.setBoolean(player, false)
            StandbyOverlay::class.java.getDeclaredField("pendingTrackAnimatedArtwork").apply { isAccessible = true }.set(standby, artNewUrl)
            val preVideoStatic = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.YELLOW) }
            commitMethod.invoke(standby, preVideoStatic, MediaFlowArtwork.prepare(preVideoStatic, blur = false)!!, true)
            assertTrue("Static arriving before pending video first frame must set showingStaticWhileAwaitingVideo", standby.showingStaticWhileAwaitingVideoForTest)
            assertEquals("Geometry must follow visible static cover first", false, standby.currentIsAnimatedCoverSourceForTest)
            player.onFirstFrameReady?.invoke(artNewUrl)
            assertFalse("First frame ready must clear showingStaticWhileAwaitingVideo", standby.showingStaticWhileAwaitingVideoForTest)
            assertEquals("Geometry must switch to dynamic once first frame arrives", true, standby.currentIsAnimatedCoverSourceForTest)
            report.appendLine("DYNAMIC_GUARDS: lateStaticAlpha=0.0 sameUrlCleared=true captureFailKeptTex=true staticBeforeVideo->firstFrame=OK")

            // (e) 快切到缓存命中的 Song D：artworkRequestSeq 必须立刻递增，使旧在途请求失效。
            val songDBmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GREEN) }
            val songDFlow = MediaFlowArtwork.prepare(songDBmp, blur = false)!!
            val seqBeforeHit = standby.artworkRequestSeqForTest
            val tokenD = "${activity.packageName}:SongD:ArtistD:0:0"
            StandbyArtworkCache.put(tokenD, songDBmp.copy(Bitmap.Config.ARGB_8888, false), songDFlow)
            updateArtworkMethod.invoke(standby, "SongD", "ArtistD", activity.packageName, null, null, true)
            assertTrue(
                "Cache hit on new token must immediately increment artworkRequestSeq to invalidate prior in-flight request",
                standby.artworkRequestSeqForTest > seqBeforeHit,
            )
            assertNotNull("Cache hit cover must display", standby.coverImageView.drawable)

            // (f) 释放清理：释放后 bitmap/waiting 状态必须全部清理。
            standby.release()
            assertFalse(standby.waitingForNewTrackCoverForTest)
            assertNull(standby.currentCoverBitmapForTest)
            assertNull(standby.coverImageView.drawable)
            java.io.File(outDir, "handoff_report.txt").writeText(report.toString())
        } finally {
            if (!standby.isReleased()) standby.release()
            StandbyArtworkCache.clear()
            appIconBmp.recycle()
            sameAsAppIcon.recycle()
            realLowRes.recycle()
        }
    }

    @Test
    fun `standby track switch rejects stale card refs and reloads when MEDIA_METADATA arrives for same token`() {
        // 1) selectBestStandbyCoverCandidate: 标题校验过的 MEDIA_METADATA（minSide >= 256）优先于滞后高分旧卡片图；
        //    过小（< 256）的 MEDIA_METADATA 仍回退到分辨率比较。
        val trustedMedia = Bitmap.createBitmap(320, 320, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GREEN) }
        val staleHighFallback = Bitmap.createBitmap(1024, 1024, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val staleHighIcon = Bitmap.createBitmap(1024, 1024, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        val pickedTrusted = selectBestStandbyCoverCandidate(
            listOf(
                StandbyCoverCandidate(StandbyCoverCandidateSource.FALLBACK_SNAPSHOT, staleHighFallback),
                StandbyCoverCandidate(StandbyCoverCandidateSource.ARTWORK_ICON, staleHighIcon),
                StandbyCoverCandidate(StandbyCoverCandidateSource.MEDIA_METADATA, trustedMedia),
            ),
        )
        assertEquals(StandbyCoverCandidateSource.MEDIA_METADATA, pickedTrusted?.source)

        val tinyMedia = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GREEN) }
        val pickedFallback = selectBestStandbyCoverCandidate(
            listOf(
                StandbyCoverCandidate(StandbyCoverCandidateSource.FALLBACK_SNAPSHOT, staleHighFallback),
                StandbyCoverCandidate(StandbyCoverCandidateSource.MEDIA_METADATA, tinyMedia),
            ),
        )
        assertEquals(StandbyCoverCandidateSource.FALLBACK_SNAPSHOT, pickedFallback?.source)

        // 2) StandbyArtworkCache: MEDIA_METADATA 可覆盖同 token 下高分旧兜底缓存，且新指纹 MEDIA_METADATA 可覆盖旧指纹。
        StandbyArtworkCache.clear()
        val flow = MediaFlowArtwork.prepare(trustedMedia, blur = false)!!
        assertTrue(
            StandbyArtworkCache.put(
                token = "same-token",
                cover = Bitmap.createBitmap(1024, 1024, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) },
                flow = flow,
                source = StandbyCoverCandidateSource.FALLBACK_SNAPSHOT,
                mediaArtFingerprint = null,
            ),
        )
        val fp1 = StandbyMediaArtFingerprint.of(trustedMedia)
        assertTrue(
            "MEDIA_METADATA must override FALLBACK_SNAPSHOT for same token even if smaller",
            StandbyArtworkCache.put(
                token = "same-token",
                cover = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GREEN) },
                flow = flow,
                source = StandbyCoverCandidateSource.MEDIA_METADATA,
                mediaArtFingerprint = fp1,
            ),
        )
        val hit1 = StandbyArtworkCache.obtain("same-token")!!
        assertEquals(StandbyCoverCandidateSource.MEDIA_METADATA, hit1.source)
        assertEquals(400, hit1.cover.width)
        hit1.cover.recycle()

        val updatedMedia = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.CYAN) }
        val fp2 = StandbyMediaArtFingerprint.of(updatedMedia)
        assertTrue(
            "Updated MEDIA_METADATA fingerprint must override prior MEDIA_METADATA entry",
            StandbyArtworkCache.put(
                token = "same-token",
                cover = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.CYAN) },
                flow = flow,
                source = StandbyCoverCandidateSource.MEDIA_METADATA,
                mediaArtFingerprint = fp2,
            ),
        )
        val hit2 = StandbyArtworkCache.obtain("same-token")!!
        assertEquals(fp2, hit2.mediaArtFingerprint)
        hit2.cover.recycle()
        StandbyArtworkCache.clear()

        // 3) 端到端切歌：旧卡片引用滞后被拦截，新歌 MEDIA_METADATA 同 token 到达后无条件重新加载并交叉淡入；
        //    即便同 token 先加载了 >=512px 非 MEDIA_METADATA 兜底图，新 MEDIA_METADATA 到达后仍必须覆盖。
        MediaMetadataHelper.clearArtworkResolution()
        MediaMetadataHelper.clearMediaInfoCache()
        val pkg = "com.example.standby.switch"
        val session = MediaSession(activity, "StandbyStaleCardRefTest").apply { isActive = true }
        shadowOf(session.controller).setPackageName(pkg)
        val sessionManager = activity.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        shadowOf(sessionManager).addController(session.controller)
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            val bmpA = Bitmap.createBitmap(600, 600, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
            val bmpB = Bitmap.createBitmap(420, 420, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.GREEN) }
            val bmpCHighFallback = Bitmap.createBitmap(640, 640, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.YELLOW) }
            val bmpCMedia = Bitmap.createBitmap(480, 480, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.CYAN) }
            val iconA = Icon.createWithBitmap(bmpA)
            val fallbackA = android.graphics.drawable.BitmapDrawable(activity.resources, bmpA)
            val fallbackCHigh = android.graphics.drawable.BitmapDrawable(activity.resources, bmpCHighFallback)

            fun bindSong(
                title: String,
                artist: String,
                icon: Icon?,
                fallback: android.graphics.drawable.Drawable?,
                ver: Int,
            ) {
                val timeline = LyriconDataBridge.LyricTimelineSnapshot(
                    lines = listOf(RichLyricLine(begin = 0L, end = 5_000L, text = "Line $title")),
                    currentIndex = 0,
                    isTextMode = false,
                    version = ver,
                )
                val (prepared, idx) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
                    timeline = timeline,
                    style = standbyStyle(),
                    playerPackageName = pkg,
                    context = activity,
                    prefsOverride = prefs,
                )
                standby.bind(
                    title = title,
                    artist = artist,
                    packageName = pkg,
                    artworkIcon = icon,
                    fallbackAlbumDrawable = fallback,
                    timeline = timeline,
                    preparedLines = prepared,
                    activeIndex = idx,
                    style = standbyStyle(),
                    simplifyTraditional = false,
                    removeCjkSpaces = false,
                    playing = true,
                    aodActive = true,
                    mainTypeface = null,
                    secondaryTypeface = null,
                )
            }

            fun waitForCondition(timeoutMs: Long = 3_000L, cond: () -> Boolean) {
                val deadline = System.currentTimeMillis() + timeoutMs
                while (!cond() && System.currentTimeMillis() < deadline) {
                    idle(20)
                    if (!cond()) Thread.sleep(10)
                }
            }

            // Song A 正常加载封面（RED, 600px）
            val metaA = MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, "Song A")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "Artist A")
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, bmpA)
                .build()
            session.setMetadata(metaA)
            shadowOf(session.controller).setMetadata(metaA)
            MediaMetadataHelper.clearMediaInfoCache()
            bindSong("Song A", "Artist A", iconA, fallbackA, ver = 1)
            waitForCondition { standby.currentCoverBitmapForTest?.getPixel(300, 300) == Color.RED }
            assertEquals(Color.RED, standby.currentCoverBitmapForTest?.getPixel(300, 300))

            // 切歌到 Song B：SystemUI 卡片仍滞后传入 Song A 的同一引用 (iconA, fallbackA)，MediaMetadata 还是 Song A
            bindSong("Song B", "Artist B", iconA, fallbackA, ver = 2)
            assertTrue(standby.waitingForNewTrackCoverForTest)
            idle(150)
            Thread.sleep(60)
            idle(150)
            assertTrue(
                "Stale card refs must keep waitingForNewTrackCover=true without replacing Song A cover",
                standby.waitingForNewTrackCoverForTest,
            )
            assertEquals(Color.RED, standby.currentCoverBitmapForTest?.getPixel(300, 300))

            // Song B 的 MEDIA_METADATA 到达（同 token!），必须无条件重新加载并交叉淡入为 GREEN (420px)
            val metaB = MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, "Song B")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "Artist B")
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, bmpB)
                .build()
            session.setMetadata(metaB)
            shadowOf(session.controller).setMetadata(metaB)
            MediaMetadataHelper.clearMediaInfoCache()
            bindSong("Song B", "Artist B", iconA, fallbackA, ver = 2)
            waitForCondition { standby.currentCoverBitmapForTest?.getPixel(210, 210) == Color.GREEN }
            assertFalse(standby.waitingForNewTrackCoverForTest)
            assertEquals(420, standby.currentCoverBitmapForTest?.width)
            assertEquals(Color.GREEN, standby.currentCoverBitmapForTest?.getPixel(210, 210))

            // Song C：新卡片先加载了 >=512px (640px) 的 FALLBACK_SNAPSHOT (YELLOW)，之后 480px MEDIA_METADATA (CYAN) 到达
            bindSong("Song C", "Artist C", null, fallbackCHigh, ver = 3)
            waitForCondition { standby.currentCoverBitmapForTest?.getPixel(320, 320) == Color.YELLOW }
            assertEquals(640, standby.currentCoverBitmapForTest?.width)
            val metaC = MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, "Song C")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, "Artist C")
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, bmpCMedia)
                .build()
            session.setMetadata(metaC)
            shadowOf(session.controller).setMetadata(metaC)
            MediaMetadataHelper.clearMediaInfoCache()
            bindSong("Song C", "Artist C", null, fallbackCHigh, ver = 3)
            waitForCondition { standby.currentCoverBitmapForTest?.getPixel(240, 240) == Color.CYAN }
            assertEquals(480, standby.currentCoverBitmapForTest?.width)
            assertEquals(Color.CYAN, standby.currentCoverBitmapForTest?.getPixel(240, 240))
        } finally {
            if (!standby.isReleased()) standby.release()
            session.release()
            StandbyArtworkCache.clear()
            MediaMetadataHelper.clearMediaInfoCache()
            MediaMetadataHelper.clearArtworkResolution()
            trustedMedia.recycle()
            staleHighFallback.recycle()
            staleHighIcon.recycle()
            tinyMedia.recycle()
            updatedMedia.recycle()
        }
    }

    @Test
    fun `progressive cover fade layout caches full bounds in RenderNode and invalidates on descendant updates`() {
        val fadeLayout = StandbyCoverFadeFrameLayout(activity)
        val childCover = ImageView(activity).apply {
            setImageDrawable(ColorDrawable(Color.MAGENTA))
        }
        fadeLayout.addView(childCover)
        rootContainer.addView(fadeLayout)
        try {
            fadeLayout.setCoreLayoutMetrics(
                coreLeftOffsetPx = 0f,
                coreWidthPx = 1200f,
                leftBlurWidthPx = 0f,
                coreHeightPx = 1200f,
                verticalFade = true,
                isStaticCover = true,
            )
            fadeLayout.measure(
                View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1488, View.MeasureSpec.EXACTLY),
            )
            fadeLayout.layout(0, 0, 1200, 1488)
            fadeLayout.setFullHeightAppearance(fullHeightFraction = 1f, fadeFraction = 1f)

            assertEquals("外层 coverCard 保持 LAYER_TYPE_NONE 与既有约束一致", View.LAYER_TYPE_NONE, fadeLayout.layerType)
            assertEquals("effectHost 仍为 coverCard 唯一直接子视图", 0, fadeLayout.indexOfChild(fadeLayout.effectHostForTest))
            assertTrue("全高渐进模糊 RenderEffect 应成功挂载", fadeLayout.isProgressiveRenderEffectAttachedForTest)
            assertTrue("初次挂载渐进模糊时缓存应标记为脏", fadeLayout.isProgressiveCacheDirtyForTest)

            // 模拟硬件加速 Canvas 首次绘制：创建全尺寸 RenderNode 离屏合成层并清除脏标
            val hwNode = android.graphics.RenderNode("TestHwHost").apply {
                setPosition(0, 0, 1200, 1488)
            }
            val firstCanvas = hwNode.beginRecording(1200, 1488)
            try {
                fadeLayout.draw(firstCanvas)
            } finally {
                hwNode.endRecording()
            }
            assertTrue("硬件加速绘制后应建立全尺寸离屏缓存 RenderNode", fadeLayout.hasProgressiveCacheNodeForTest)
            assertFalse("首次录完后缓存应处于干净态，供外部局部脏区直接复用", fadeLayout.isProgressiveCacheDirtyForTest)

            // 模拟切歌/动态封面帧更新触发内部子视图（仅 0..1200 核心区）重绘：必须向上标脏并全量重录缓存层，不得漏刷 1200..1488 镜像外扩区
            val beforeDescendantCount = fadeLayout.progressiveDescendantInvalidateCountForTest
            fadeLayout.onDescendantInvalidated(fadeLayout.effectHostForTest, childCover)
            assertEquals(beforeDescendantCount + 1, fadeLayout.progressiveDescendantInvalidateCountForTest)
            assertTrue("内部封面子视图刷新必须将全尺寸缓存层标脏", fadeLayout.isProgressiveCacheDirtyForTest)

            val secondCanvas = hwNode.beginRecording(1200, 1488)
            try {
                fadeLayout.draw(secondCanvas)
            } finally {
                hwNode.endRecording()
            }
            assertFalse("子视图变更重绘后缓存应恢复干净态", fadeLayout.isProgressiveCacheDirtyForTest)

            // 退回非全高样式（fade=0）时必须立即释放离屏缓存 RenderNode，避免常驻 GPU 纹理
            fadeLayout.setFullHeightAppearance(fullHeightFraction = 0f, fadeFraction = 0f)
            assertFalse(fadeLayout.isProgressiveRenderEffectAttachedForTest)
            assertFalse("关闭渐进模糊后必须释放缓存 RenderNode", fadeLayout.hasProgressiveCacheNodeForTest)

            // 重新开启后从窗口卸载也必须释放缓存 RenderNode
            fadeLayout.setFullHeightAppearance(fullHeightFraction = 1f, fadeFraction = 1f)
            val thirdCanvas = hwNode.beginRecording(1200, 1488)
            try {
                fadeLayout.draw(thirdCanvas)
            } finally {
                hwNode.endRecording()
            }
            assertTrue(fadeLayout.hasProgressiveCacheNodeForTest)
            rootContainer.removeView(fadeLayout)
            assertFalse("从窗口移除时必须释放缓存 RenderNode", fadeLayout.hasProgressiveCacheNodeForTest)
        } finally {
            if (fadeLayout.parent === rootContainer) {
                rootContainer.removeView(fadeLayout)
            }
        }
    }

    @Test
    fun `dynamic cover bypasses progressiveCacheNode and static dynamic toggle releases and recreates it`() {
        val fadeLayout = StandbyCoverFadeFrameLayout(activity)
        val childCover = ImageView(activity).apply {
            setImageDrawable(ColorDrawable(Color.CYAN))
        }
        fadeLayout.addView(childCover)
        rootContainer.addView(fadeLayout)
        try {
            val hwNode = android.graphics.RenderNode("TestDynamicCoverHost").apply {
                setPosition(0, 0, 1200, 1488)
            }
            fun drawHw() {
                val c = hwNode.beginRecording(1200, 1488)
                try {
                    fadeLayout.draw(c)
                } finally {
                    hwNode.endRecording()
                }
            }

            // 动态封面（isStaticCover = false）：渐进 RenderEffect 仍挂载，但绝不建离屏缓存 RenderNode，子视图刷新不标脏不计入重入。
            fadeLayout.setCoreLayoutMetrics(
                coreLeftOffsetPx = 0f,
                coreWidthPx = 1200f,
                leftBlurWidthPx = 0f,
                coreHeightPx = 1200f,
                verticalFade = true,
                isStaticCover = false,
            )
            fadeLayout.measure(
                View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1488, View.MeasureSpec.EXACTLY),
            )
            fadeLayout.layout(0, 0, 1200, 1488)
            fadeLayout.setFullHeightAppearance(fullHeightFraction = 1f, fadeFraction = 1f)
            assertTrue(fadeLayout.isProgressiveRenderEffectAttachedForTest)
            drawHw()
            assertFalse("动态封面不应创建 progressiveCacheNode", fadeLayout.hasProgressiveCacheNodeForTest)

            val beforeCount = fadeLayout.progressiveDescendantInvalidateCountForTest
            fadeLayout.onDescendantInvalidated(fadeLayout.effectHostForTest, childCover)
            assertEquals("动态封面子视图刷新不应触发缓存脏标计数", beforeCount, fadeLayout.progressiveDescendantInvalidateCountForTest)

            // 动 -> 静切换：应创建 progressiveCacheNode。
            fadeLayout.setCoreLayoutMetrics(
                coreLeftOffsetPx = 0f,
                coreWidthPx = 1200f,
                leftBlurWidthPx = 0f,
                coreHeightPx = 1200f,
                verticalFade = true,
                isStaticCover = true,
            )
            drawHw()
            assertTrue("切换回静态封面后应重建 progressiveCacheNode", fadeLayout.hasProgressiveCacheNodeForTest)
            assertFalse(fadeLayout.isProgressiveCacheDirtyForTest)

            // 静 -> 动切换：应立即释放 progressiveCacheNode，后续绘制不再重建。
            fadeLayout.setCoreLayoutMetrics(
                coreLeftOffsetPx = 0f,
                coreWidthPx = 1200f,
                leftBlurWidthPx = 0f,
                coreHeightPx = 1200f,
                verticalFade = true,
                isStaticCover = false,
            )
            assertFalse("切换至动态封面应立即释放 progressiveCacheNode", fadeLayout.hasProgressiveCacheNodeForTest)
            drawHw()
            assertFalse("动态封面重绘后仍不应持有 progressiveCacheNode", fadeLayout.hasProgressiveCacheNodeForTest)
        } finally {
            if (fadeLayout.parent === rootContainer) {
                rootContainer.removeView(fadeLayout)
            }
        }
    }

    @Test
    fun `auto orientation direct landscape reentry clears portraitFitMode so 3to4 video fills core width without transparent side gaps`() {
        val appleProvider = com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
            .OFFICIAL_PROVIDER_PACKAGE_PREFIX + "applemusic"
        val applePkg = com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
            .APPLE_MUSIC_PACKAGE_NAME
        val tallFrame = com.juren233.hyperlyricsenhanced.provider.OfficialProviderControlProtocol
            .decodeAnimatedArtwork(
                com.juren233.hyperlyricsenhanced.provider.OfficialProviderControlProtocol
                    .encodeAnimatedArtwork(
                        currentId = "reentry-tall-1",
                        currentTitle = "雨天的尾巴",
                        currentArtist = "Tester",
                        albumId = "alb-reentry-1",
                        videoUrl = "https://127.0.0.1/reentry_tall.m3u8",
                        aspectRatio = 0.75f,
                    ),
            )!!
        com.juren233.hyperlyricsenhanced.common.media.StandbyAnimatedArtworkCache.accept(
            providerPackageName = appleProvider,
            playerPackageName = applePkg,
            frame = tallFrame,
        )
        val styleAuto = lockScreenAodTextStyle(prefs).copy(
            lockScreenStyle = RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
            standbyOrientationMode = RootConstants.AOD_STANDBY_ORIENTATION_AUTO,
            standbyAnimatedCoverMode = RootConstants.AOD_STANDBY_ANIMATED_COVER_ON,
        )
        LyriconDataBridge.updateSong(
            Song(
                id = "reentry-tall-1",
                name = "雨天的尾巴",
                artist = "Tester",
                lyrics = listOf(RichLyricLine(begin = 0, end = 5_000, text = "第一句歌词")),
            ),
        )
        val timeline = LyriconDataBridge.timelineSnapshot()
        val (prepared, activeIndex) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
            timeline = timeline,
            style = styleAuto,
            playerPackageName = applePkg,
            context = activity,
            prefsOverride = prefs,
        )
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            // 1. 复现横持二次进入：新建 StandbyOverlay 时锁屏宿主为竖屏 1200x2670，
            //    bind() 早于传感器首帧运行，先按竖屏初始化（此时 portraitFitMode 会置为 true）。
            rootContainer.measure(
                View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2670, View.MeasureSpec.EXACTLY),
            )
            rootContainer.layout(0, 0, 1200, 2670)
            standby.bind(
                title = "雨天的尾巴",
                artist = "Tester",
                packageName = applePkg,
                artworkIcon = null,
                fallbackAlbumDrawable = testCoverDrawable(Color.BLUE),
                timeline = timeline,
                preparedLines = prepared,
                activeIndex = activeIndex,
                style = styleAuto,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
            )
            assertTrue(
                "bind() 在传感器未上报前先按竖屏初始化，portraitFitMode 初始应为 true",
                standby.animatedCoverPlayerForTest!!.isPortraitFitModeForTest,
            )

            // 2. 启动带锁屏锚点的进场变形（transitionProgress = 0），随后进场中途传感器回调横屏 270°。
            val anchor = StandbyTransitionAnchor(
                cardRect = StandbyRect(44f, 1200f, 1156f, 1520f),
                albumRect = StandbyRect(88f, 1250f, 259f, 1421f),
                cardCornerRadiusPx = 64f,
                albumCornerRadiusPx = 24f,
            )
            standby.animateEnter(anchor = anchor)
            assertTrue("进场动画启动后应处于变形中途", standby.morphProgressForTest < 0.999f)

            standby.root.notifySensorOrientationForTest(270)
            rootContainer.measure(
                View.MeasureSpec.makeMeasureSpec(1200, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2670, View.MeasureSpec.EXACTLY),
            )
            rootContainer.layout(0, 0, 1200, 2670)

            // 3. 推进至进场动画结束，确认横屏下 portraitFitMode 已同步清为 false，
            //    且 3:4 视频在 0.86H 核心 TextureView 中走 CENTER_CROP（scaleX == 1f），绝不缩成 0.872 留透明黑/透边。
            idle(StandbyAodPolicy.ENTER_TOTAL_DURATION_MS + 200L)
            standby.animatedCoverPlayerForTest!!.refreshTransform()

            assertFalse(
                "横屏进场后 portraitFitMode 必须同步归零，否则 3:4 视频左右留透明带导致 AGSL 渐进模糊延伸消失",
                standby.animatedCoverPlayerForTest!!.isPortraitFitModeForTest,
            )
            assertEquals(1f, standby.morphProgressForTest, 0.001f)
            assertEquals(1f, standby.coverFadeFractionForTest, 0.001f)
            assertFalse("稳态横屏全高封面不得保留 clipToOutline", standby.coverCard.clipToOutline)
            assertTrue(
                "稳态横屏全高封面必须挂载渐进模糊 RenderEffect",
                standby.isProgressiveRenderEffectAttachedForTest,
            )

            val texView = standby.coverTextureView!!
            assertTrue("横屏核心 TextureView 宽高比应约为 0.86", texView.width > 0 && texView.height > 0)
            val values = FloatArray(9)
            texView.getTransform(android.graphics.Matrix()).getValues(values)
            assertEquals("横屏 3:4 视频横向缩放必须满铺为 1.0，不得被 portrait fitInside 缩为 0.872", 1f, values[android.graphics.Matrix.MSCALE_X], 0.002f)
            assertTrue("横屏 3:4 视频纵向应走 CENTER_CROP 轻裁 (>1.10)，实际=${values[android.graphics.Matrix.MSCALE_Y]}", values[android.graphics.Matrix.MSCALE_Y] > 1.10f)

            // 4. 核对 coverCard 轮廓与稳态布局尺寸同步：横屏宽应大于核心宽（具备左右外扩区），且 outlineProvider 未残留竖屏宽度裁切。
            val fadeLayout = standby.coverCard as StandbyCoverFadeFrameLayout
            val coreW = fadeLayout.resolvedCoreWidthPx(fadeLayout.width)
            assertTrue("横屏 coverCard 宽(${fadeLayout.width})应大于核心宽($coreW)", fadeLayout.width > coreW)
            val outlineProvider = standby.coverCard.outlineProvider as StandbyCoverOutlineProvider
            assertEquals(fadeLayout.width.toFloat(), outlineProvider.outlineWidthPx ?: fadeLayout.width.toFloat(), 1f)
            assertEquals(fadeLayout.height.toFloat(), outlineProvider.outlineHeightPx ?: fadeLayout.height.toFloat(), 1f)
        } finally {
            standby.release()
            com.juren233.hyperlyricsenhanced.common.media.StandbyAnimatedArtworkCache.clearPlayers(setOf(applePkg))
        }
    }

    @Test
    fun `buildStandbyPreparedLines reuses static base lines and cached identities across line switches`() {
        clearStandbyPreparedLinesCacheForTest()
        val style = lockScreenAodTextStyle(prefs).copy(
            lockScreenStyle = RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
            nextSongPreview = false,
        )
        val song = Song(
            id = "cache-song",
            name = "Cache Song",
            artist = "Artist",
            lyrics = listOf(
                RichLyricLine(begin = 0L, end = 3_000L, text = "First line"),
                RichLyricLine(begin = 3_000L, end = 6_000L, text = "Second line"),
                RichLyricLine(begin = 6_000L, end = 9_000L, text = "Third line"),
            ),
        )
        LyriconDataBridge.updateSong(song)
        LyriconDataBridge.updatePosition(1_000L)
        val t0 = LyriconDataBridge.timelineSnapshot()
        val (lines0, idx0) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
            timeline = t0,
            style = style,
            playerPackageName = "com.example.music",
            context = activity,
            prefsOverride = prefs,
        )
        assertEquals(0, idx0)
        assertEquals(3, lines0.size)
        assertTrue(lines0.all { it.cachedIdentity != null })

        // 切句（仅 currentIndex 变化）：命中静态基础行缓存，复用同一列表与对象实例
        LyriconDataBridge.updatePosition(4_000L)
        val t1 = LyriconDataBridge.timelineSnapshot()
        val (lines1, idx1) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
            timeline = t1,
            style = style,
            playerPackageName = "com.example.music",
            context = activity,
            prefsOverride = prefs,
        )
        assertEquals(1, idx1)
        assertSame("同曲切句应复用缓存的静态基础行列表", lines0, lines1)

        // 影响组装的样式变化：自动失效重建
        val changedStyle = style.copy(translationDisplayMode = (style.translationDisplayMode + 1) % 3)
        val (lines2, idx2) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
            timeline = t1,
            style = changedStyle,
            playerPackageName = "com.example.music",
            context = activity,
            prefsOverride = prefs,
        )
        assertEquals(1, idx2)
        assertTrue("影响组装的样式变更后不得复用旧缓存列表", lines0 !== lines2)
    }

}
