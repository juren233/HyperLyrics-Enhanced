/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Insets
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.os.Looper
import android.os.PowerManager
import android.view.DisplayCutout
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.lyric.AppleLyricsBlurPolicy
import com.juren233.hyperlyricsenhanced.common.lyric.LyricMetadataKeys
import com.juren233.hyperlyricsenhanced.lyric.model.LyricWord
import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.model.Song
import com.juren233.hyperlyricsenhanced.lyric.model.lyricMetadataOf
import com.juren233.hyperlyricsenhanced.root.LyriconDataBridge
import com.juren233.hyperlyricsenhanced.root.mediacard.background.AppleLyricsFlowRenderer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
import java.time.Duration
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [37])
class NotificationMediaAodStandbyTest {

    private lateinit var activity: Activity
    private lateinit var prefs: SharedPreferences
    private lateinit var rootContainer: FrameLayout
    private lateinit var player: FrameLayout

    @Before
    fun setUp() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        prefs = activity.getSharedPreferences("standby_test_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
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
        LyriconDataBridge.clearState()
    }

    @Test
    fun `standby root swaps canvas dimensions and rotates 90 degrees in portrait host`() {
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        try {
            rootContainer.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            rootContainer.layout(0, 0, 1080, 2400)

            assertEquals(1080, standby.root.width)
            assertEquals(2400, standby.root.height)
            assertEquals(2400, standby.root.landscapeCanvas.width)
            assertEquals(1080, standby.root.landscapeCanvas.height)
            assertEquals(90f, standby.root.landscapeCanvas.rotation, 0.001f)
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
        val controllerKey = Any()
        val state = ControllerState(
            fullAod = true,
            aodActive = true,
            playing = true,
            standbyOverlay = standby,
        )
        NotificationMediaAodLyricHooker.states[controllerKey] = state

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
        NotificationMediaAodLyricHooker.states[Any()] = state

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
    fun `dual controllers sharing rootContainer keep only a single standby overlay`() {
        val controllerA = Any()
        val controllerB = Any()
        val standbyA = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        val stateA = ControllerState(fullAod = true, aodActive = true, playing = true, standbyOverlay = standbyA)
        val stateB = ControllerState(fullAod = true, aodActive = true, playing = true)
        NotificationMediaAodLyricHooker.states[controllerA] = stateA
        NotificationMediaAodLyricHooker.states[controllerB] = stateB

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
                fallbackAlbumDrawable = ColorDrawable(Color.MAGENTA),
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
            val coverCard = standby.coverImageView.parent as View
            val rightPanel = standby.titleView.parent as View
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
}
