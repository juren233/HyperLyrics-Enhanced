/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.media.NextTrackMetadataCache
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderNextTrackFrame
import com.juren233.hyperlyricsenhanced.root.LyriconDataBridge
import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.model.Song
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w852dp-h393dp-xhdpi")
class StandbyNoLyricRuntimeTest {

    private lateinit var activity: Activity
    private lateinit var rootContainer: FrameLayout

    @Test
    fun `unattached SystemUI listener and icon errors do not abort alert path`() {
        val listener = object : android.service.notification.NotificationListenerService() {}
        assertTrue(listener.baseContext == null)
        StandbyNotificationHooker.resolveIconContext(listener)
        StandbyNotificationHooker.observeIconsSafely { throw IllegalStateException("icon unavailable") }
    }

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        rootContainer = FrameLayout(activity)
        activity.setContentView(rootContainer)
        LyriconDataBridge.clearState()
    }

    @After
    fun tearDown() {
        LyriconDataBridge.clearState()
        NotificationMediaAodLyricHooker.prefsOverrideForTest = null
    }

    @Test
    fun `rhythm view subscribes only when active, playing, attached and visible`() {
        val events = mutableListOf<Boolean>()
        val rhythmView = StandbyMinimalRhythmView(activity, 2f).apply {
            externalRhythmOverrideForTest = { events += it }
        }
        rootContainer.addView(rhythmView)
        assertFalse(rhythmView.isSubscribedForTest)

        // 暂停态不订阅
        rhythmView.updateActive(active = true, playing = false, sharedPrefs = null)
        assertFalse(rhythmView.isSubscribedForTest)

        // 播放态订阅
        rhythmView.updateActive(active = true, playing = true, sharedPrefs = null)
        assertTrue(rhythmView.isSubscribedForTest)
        assertEquals(listOf(true), events)

        // 暂停后经过收尾时长释放
        rhythmView.updateActive(active = true, playing = false, sharedPrefs = null)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(StandbyNoLyricPolicy.RHYTHM_PAUSE_SETTLE_MS + 50L))
        assertFalse(rhythmView.isSubscribedForTest)
        assertEquals(listOf(true, false), events)

        // 隐藏时立即释放
        rhythmView.updateActive(active = true, playing = true, sharedPrefs = null)
        assertTrue(rhythmView.isSubscribedForTest)
        rhythmView.visibility = View.GONE
        assertFalse(rhythmView.isSubscribedForTest)

        // detach 时释放
        rhythmView.visibility = View.VISIBLE
        assertTrue(rhythmView.isSubscribedForTest)
        rootContainer.removeView(rhythmView)
        assertFalse(rhythmView.isSubscribedForTest)
    }

    @Test
    fun `muted wave samples the plugin path in screen order and loops`() {
        val layers = (5 downTo 1).joinToString(",") { x ->
            """{"ty":4,"ks":{"p":{"k":[$x,0]}},"shapes":[{"it":[
            {"ty":"tr","s":{"k":[300,300]}},{"ty":"sh","ks":{"k":[
            {"t":0,"s":[{"v":[[0,0],[0,${x + 4}]]}]},
            {"t":25,"s":[{"v":[[0,0],[0,14]]}]}]}}]}]}"""
        }
        val source = """{"fr":60,"ip":0,"op":50,"layers":[$layers]}"""
        val wave = com.juren233.hyperlyricsenhanced.root.island.StandbySystemWave.parse(source)
        val first = wave.sample(0L).copyOf()
        assertTrue(first.first() < first.last())
        assertTrue(wave.sample(250_000_000L).first() > first.first())
        assertEquals(first.first(), wave.sample(833_333_334L).first(), 0.001f)
    }

    @Test
    fun `progress view does not poll when paused or detached and handles seek and unknown duration`() {
        var now = 10_000L
        val progressView = StandbyMinimalProgressView(activity, 2f).apply {
            elapsedRealtimeProviderForTest = { now }
        }
        rootContainer.addView(progressView)

        // 暂停 seek：更新文案但不调度轮询
        progressView.update(
            active = true,
            playback = StandbyPlaybackSnapshot(
                positionMs = 45_000L,
                durationMs = 180_000L,
                playing = false,
                lastUpdateTimeMs = now,
            ),
        )
        assertFalse(progressView.isPollScheduledForTest)
        assertEquals("0:45", progressView.elapsedView.text.toString())
        assertEquals("3:00", progressView.durationView.text.toString())
        assertEquals(View.VISIBLE, progressView.durationView.visibility)

        // 未知时长：隐藏总时长 TextView，无占位文字
        progressView.update(
            active = true,
            playback = StandbyPlaybackSnapshot(
                positionMs = 12_000L,
                durationMs = -1L,
                playing = false,
                lastUpdateTimeMs = now,
            ),
        )
        assertEquals("0:12", progressView.elapsedView.text.toString())
        assertEquals(View.GONE, progressView.durationView.visibility)

        // 播放态调度轮询，detach 后立即取消
        progressView.update(
            active = true,
            playback = StandbyPlaybackSnapshot(
                positionMs = 20_000L,
                durationMs = 200_000L,
                playing = true,
                lastUpdateTimeMs = now,
            ),
        )
        assertTrue(progressView.isPollScheduledForTest)
        val start = requireNotNull(progressView.trackView.fraction)
        now += 48L
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(48L))
        assertEquals(start + 48f / 200000f, requireNotNull(progressView.trackView.fraction), 0.000001f)
        rootContainer.removeView(progressView)
        assertFalse(progressView.isPollScheduledForTest)
    }

    @Test
    fun `rendered lockscreen keys control visibility and session boundaries`() {
        val tracker = StandbyLockscreenNewNotificationsTracker()
        tracker.onLockSessionStarted(setOf("old"))
        listOf("old", "a", "b", "hidden").forEach(tracker::recordArrival)
        assertEquals(setOf("a", "b", "hidden"), tracker.postedKeysSnapshot())
        val keys = mutableListOf("old", "a", "b")
        fun entry(k: String) = object {
            val key = k
            val mSbn = android.service.notification.StatusBarNotification(
                "pkg", "pkg", 1, null, 1000, 1, 0, android.app.Notification(),
                android.os.Process.myUserHandle(), 1L,
            )
        }
        val listener = object {
            val `$tmp0` = object {
                val keyguardNotifController = object { val mSortedKeys = keys }
                val notifLiveData = object {
                    val activeNotifList = object {
                        val atomicValue = java.util.concurrent.atomic.AtomicReference(listOf(entry("a"), entry("b")))
                    }
                }
            }
        }
        fun read() = requireNotNull(StandbyNotificationHooker.readRenderedIcons(activity, listener, tracker.postedKeysSnapshot(), 3))
        assertEquals("a", read().icons.single().key)
        tracker.onNotificationRemoved("a")
        assertEquals("b", read().icons.single().key)
        keys.clear()
        assertTrue(read().icons.isEmpty())
        tracker.onLockSessionEnded()
        assertTrue(tracker.postedKeysSnapshot().isEmpty())
    }

    @Test
    fun `notification icons view hides when empty and renders overflow`() {
        var snapshot = StandbyNotificationHooker.LiveNotificationIconsSnapshot.EMPTY
        val iconsView = StandbyMinimalNotificationIconsView(activity, 2f).apply {
            snapshotProviderForTest = { snapshot }
        }
        var lastHasIcons: Boolean? = null
        iconsView.onHasIconsChanged = { lastHasIcons = it }
        rootContainer.addView(iconsView)
        iconsView.setActive(true)
        assertEquals(View.GONE, iconsView.visibility)
        assertFalse(iconsView.hasAnyIcons)

        snapshot = StandbyNotificationHooker.LiveNotificationIconsSnapshot(
            icons = listOf(
                StandbyNotificationHooker.LiveNotificationIcon("k1", "pkg.a", 100L, ColorDrawable(Color.WHITE)),
                StandbyNotificationHooker.LiveNotificationIcon("k2", "pkg.b", 90L, ColorDrawable(Color.WHITE)),
            ),
            overflowCount = 3,
            sourceAvailable = true,
        )
        iconsView.refreshIcons()
        assertEquals(View.VISIBLE, iconsView.visibility)
        assertTrue(iconsView.hasAnyIcons)
        assertEquals(true, lastHasIcons)
        assertEquals(3, iconsView.childCount) // 2 icons + "+3"
        snapshot.icons.forEachIndexed { index, item ->
            val icon = iconsView.getChildAt(index) as android.widget.ImageView
            assertTrue(icon.drawable === item.icon)
            assertTrue(icon.background == null)
            assertEquals(0, icon.paddingLeft + icon.paddingTop + icon.paddingRight + icon.paddingBottom)
        }

        val first = iconsView.getChildAt(0)
        val original = snapshot
        snapshot = StandbyNotificationHooker.LiveNotificationIconsSnapshot.UNAVAILABLE
        iconsView.refreshIcons()
        assertTrue(first === iconsView.getChildAt(0))
        snapshot = original.copy(icons = original.icons.reversed(), overflowCount = 0)
        iconsView.refreshIcons()
        assertTrue(first === iconsView.getChildAt(1))
        assertEquals(2, iconsView.childCount)
        snapshot = StandbyNotificationHooker.LiveNotificationIconsSnapshot.EMPTY
        iconsView.refreshIcons()
        assertEquals(0, iconsView.childCount)
        iconsView.setActive(false)
        assertEquals(View.GONE, iconsView.visibility)
        assertFalse(iconsView.hasAnyIcons)
        assertEquals(false, lastHasIcons)
    }

    @Test
    fun `standby overlay toggles minimal mode cleanly with no empty slots and releases widgets`() {
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        val rhythmEvents = mutableListOf<Boolean>()
        standby.minimalRhythmView?.externalRhythmOverrideForTest = { rhythmEvents += it }
        standby.minimalNotificationIconsView?.snapshotProviderForTest = {
            StandbyNotificationHooker.LiveNotificationIconsSnapshot.EMPTY
        }
        val timeline = LyriconDataBridge.LyricTimelineSnapshot(
            version = 1,
            songVersion = 1,
            isTextMode = false,
            lines = emptyList(),
            currentIndex = -1,
        )
        val baseStyle = lockScreenAodTextStyle(null).copy(
            standbyNoLyricStyle = RootConstants.STANDBY_NO_LYRIC_STYLE_MINIMAL,
            standbyNoLyricWidgets = RootConstants.STANDBY_NO_LYRIC_WIDGET_NONE,
        )

        // 极简 + 不展示：歌词区 GONE，方案 B 容器显示大时钟与曲目（不留空槽），可选小组件全部隐藏
        standby.bind(
            title = "Nocturne",
            artist = "Chopin",
            packageName = "com.example.music",
            artworkIcon = null,
            fallbackAlbumDrawable = ColorDrawable(Color.DKGRAY),
            timeline = timeline,
            preparedLines = emptyList(),
            activeIndex = -1,
            style = baseStyle,
            simplifyTraditional = false,
            removeCjkSpaces = false,
            playing = true,
            aodActive = true,
            mainTypeface = null,
            secondaryTypeface = null,
            minimalMode = true,
        )
        assertTrue(standby.isMinimalModeActiveForTest)
        assertEquals(1f, standby.minimalTransitionProgressForTest, 0.001f)
        assertEquals(View.GONE, standby.lyricsViewport.visibility)
        assertEquals(View.VISIBLE, standby.minimalContainer?.visibility)
        assertEquals(View.VISIBLE, standby.minimalTitleView?.visibility)
        assertEquals(View.VISIBLE, standby.minimalArtistView?.visibility)
        assertEquals(View.GONE, standby.minimalRhythmView?.visibility)
        assertEquals(View.GONE, standby.minimalProgressView?.visibility)
        assertEquals(View.GONE, standby.minimalNotificationIconsView?.visibility)
        assertEquals(View.GONE, standby.minimalNextSongView?.visibility)
        assertEquals(
            Gravity.TOP,
            (standby.rightPanel as LinearLayout).gravity and Gravity.VERTICAL_GRAVITY_MASK,
        )
        assertFalse(standby.minimalRhythmView!!.isSubscribedForTest)
        assertFalse(standby.minimalProgressView!!.isPollScheduledForTest)

        // 启用音频律动 + 进度条 + 通知图标（当前无通知，不留空隙）
        val allWidgetsStyle = baseStyle.copy(
            standbyNoLyricWidgets = StandbyNoLyricPolicy.ALL_WIDGET_FLAGS,
        )
        standby.bind(
            title = "Nocturne",
            artist = "Chopin",
            packageName = "com.example.music",
            artworkIcon = null,
            fallbackAlbumDrawable = ColorDrawable(Color.DKGRAY),
            timeline = timeline,
            preparedLines = emptyList(),
            activeIndex = -1,
            style = allWidgetsStyle,
            simplifyTraditional = false,
            removeCjkSpaces = false,
            playing = true,
            aodActive = true,
            mainTypeface = null,
            secondaryTypeface = null,
            minimalMode = true,
            playbackSnapshot = StandbyPlaybackSnapshot(positionMs = 30_000L, durationMs = 120_000L, playing = true),
            nextSongPreviewText = "Next: Waltz",
        )
        assertEquals(View.VISIBLE, standby.minimalContainer?.visibility)
        assertEquals(View.VISIBLE, standby.minimalRhythmView?.visibility)
        assertEquals(View.VISIBLE, standby.minimalProgressView?.visibility)
        assertEquals(View.GONE, standby.minimalNotificationIconsView?.visibility)
        assertEquals(View.GONE, standby.minimalNextSongView?.visibility)
        assertEquals("Next: Waltz", standby.minimalProgressView!!.nextView.text.toString())
        assertEquals(View.VISIBLE, standby.minimalProgressView!!.nextView.visibility)
        assertTrue(standby.minimalRhythmView!!.isSubscribedForTest)

        // 歌词到达 → 平滑切回正常歌词模式并释放所有采集/轮询
        standby.bind(
            title = "Nocturne",
            artist = "Chopin",
            packageName = "com.example.music",
            artworkIcon = null,
            fallbackAlbumDrawable = ColorDrawable(Color.DKGRAY),
            timeline = timeline.copy(version = 2),
            preparedLines = listOf(
                StandbyPreparedLine(
                    sourceLine = null,
                    content = AodLyricContent(
                        main = "Hello world",
                        translation = "",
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
                        nextAlignment = AodLyricAlignment.CENTER,
                    ),
                    isInterlude = false,
                    isNextSongPreview = false,
                ),
            ),
            activeIndex = 0,
            style = allWidgetsStyle,
            simplifyTraditional = false,
            removeCjkSpaces = false,
            playing = true,
            aodActive = true,
            mainTypeface = null,
            secondaryTypeface = null,
            minimalMode = false,
        )
        // 切回有词模式 → 启动平滑双向过渡（未完成前不硬切清空组件），推进动画后归零并释放全部采集/轮询
        assertFalse(standby.isMinimalModeActiveForTest)
        assertTrue(standby.isMinimalTransitionRunningForTest || standby.minimalTransitionProgressForTest == 0f)
        assertEquals(
            Gravity.TOP,
            (standby.rightPanel as LinearLayout).gravity and Gravity.VERTICAL_GRAVITY_MASK,
        )
        // 验证过渡完成态（直接推进主线程或调用 applyMinimalTransitionFrame + wait）
        standby.applyMinimalTransitionFrame(0.5f)
        assertEquals(0.5f, standby.minimalTransitionProgressForTest, 0.001f)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(StandbyNoLyricPolicy.TRANSITION_DURATION_MS + 100L))
        assertEquals(0f, standby.minimalTransitionProgressForTest, 0.001f)
        assertEquals(View.GONE, standby.minimalContainer?.visibility)
        assertEquals(View.VISIBLE, standby.lyricsViewport.visibility)
        assertFalse(standby.minimalRhythmView!!.isSubscribedForTest)
        assertFalse(standby.minimalProgressView!!.isPollScheduledForTest)
        standby.release()
        assertTrue(rhythmEvents.lastOrNull() == false)
    }

    @Test
    fun `no lyric minimal layer follows the same enter and exit panel fade as the lyric panel`() {
        val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
        val timeline = LyriconDataBridge.LyricTimelineSnapshot(
            version = 1,
            songVersion = 1,
            isTextMode = false,
            lines = emptyList(),
            currentIndex = -1,
        )
        val style = lockScreenAodTextStyle(null).copy(
            standbyNoLyricStyle = RootConstants.STANDBY_NO_LYRIC_STYLE_MINIMAL,
            standbyNoLyricWidgets = RootConstants.STANDBY_NO_LYRIC_WIDGET_NONE,
        )
        standby.bind(
            title = "Nocturne",
            artist = "Chopin",
            packageName = "com.example.music",
            artworkIcon = null,
            fallbackAlbumDrawable = ColorDrawable(Color.DKGRAY),
            timeline = timeline,
            preparedLines = emptyList(),
            activeIndex = -1,
            style = style,
            simplifyTraditional = false,
            removeCjkSpaces = false,
            playing = true,
            aodActive = true,
            mainTypeface = null,
            secondaryTypeface = null,
            minimalMode = true,
        )
        val minimal = requireNotNull(standby.minimalContainer)
        assertEquals(View.VISIBLE, minimal.visibility)
        fun assertMinimalMatchesPanel(label: String) {
            assertEquals("$label alpha", standby.rightPanel.alpha, minimal.alpha, 0.0001f)
            assertEquals("$label scaleX", standby.rightPanel.scaleX, minimal.scaleX, 0.0001f)
            assertEquals("$label scaleY", standby.rightPanel.scaleY, minimal.scaleY, 0.0001f)
            assertEquals("$label translationY", standby.rightPanel.translationY, minimal.translationY, 0.01f)
        }
        // 进场：无词层文字须与有词面板同样从 0 渐显
        for (p in listOf(0f, 0.2f, 0.4f, 0.6f, 0.8f, 1f)) {
            standby.applyMorphFrame(p, entering = true)
            assertMinimalMatchesPanel("enter p=$p")
        }
        assertEquals(1f, minimal.alpha, 0.0001f)
        // 布局回调会重放无词过渡帧，不得把进退场透明度覆盖回 1
        standby.applyMorphFrame(0.4f, entering = true)
        standby.applyMinimalTransitionFrame(1f)
        assertMinimalMatchesPanel("replay minimal frame during enter")
        // 退场：无词层文字须与有词面板同样渐隐
        for (p in listOf(1f, 0.8f, 0.6f, 0.55f, 0.4f, 0.2f, 0f)) {
            standby.applyMorphFrame(p, entering = false)
            assertMinimalMatchesPanel("exit p=$p")
        }
        assertEquals("退场终点无词层文字必须完全透明", 0f, minimal.alpha, 0.0001f)
        standby.applyMorphFrame(0.6f, entering = false)
        assertTrue("退场中段无词层文字应处于半透明过渡", minimal.alpha > 0f && minimal.alpha < 1f)
        standby.applyMorphFrame(1f, entering = true)
        assertMinimalMatchesPanel("steady")
        standby.release()
    }

    @Test
    fun `island real rhythm engine runs for external standby even when island off or non-interactive`() {
        val rhythm = com.juren233.hyperlyricsenhanced.root.island.IslandRealRhythm
        // 息屏（interactive=false）且超级岛关闭，有 Standby 外部消费方且未静音 → 允许采集
        assertTrue(
            rhythm.resolveEngineWanted(
                islandEnabled = false,
                anyBoundVisible = false,
                hasExternalConsumer = true,
                interactive = false,
                muted = false,
            ),
        )
        // 静音 → 停止采集
        assertFalse(
            rhythm.resolveEngineWanted(
                islandEnabled = true,
                anyBoundVisible = true,
                hasExternalConsumer = true,
                interactive = true,
                muted = true,
            ),
        )
        // 无 Standby 外部消费方且息屏 → 超级岛保持 interactive 门控省电
        assertFalse(
            rhythm.resolveEngineWanted(
                islandEnabled = true,
                anyBoundVisible = true,
                hasExternalConsumer = false,
                interactive = false,
                muted = false,
            ),
        )
    }

    @Test
    fun `buildStandbyPreparedLines ignores hidden legacy pure music switch when requested`() {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("test_standby_no_lyric", Context.MODE_PRIVATE)
        prefs.edit(commit = true) {
            clear()
            putBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_HIDE_PURE_MUSIC_PLACEHOLDER, true)
        }
        val song = Song(
            id = "s1",
            name = "Canon",
            artist = "Pachelbel",
            duration = 180_000L,
            lyrics = listOf(
                RichLyricLine(
                    begin = 0L,
                    end = 180_000L,
                    text = "纯音乐，请欣赏",
                ),
            ),
        )
        LyriconDataBridge.updateSong(song)
        val timeline = LyriconDataBridge.timelineSnapshot()
        val style = lockScreenAodTextStyle(prefs)

        // 旧行为（非忽略）：被隐藏旧开关抑制
        val (legacyLines, _) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
            timeline = timeline,
            style = style,
            playerPackageName = "com.example.music",
            context = context,
            prefsOverride = prefs,
            ignoreLegacyPureMusicHide = false,
        )
        assertTrue(legacyLines.isEmpty())

        // 全屏 Standby 忽略旧开关：若未显式 override 抑制，则不再受旧开关影响
        val (fullscreenLines, _) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
            timeline = timeline,
            style = style,
            playerPackageName = "com.example.music",
            context = context,
            prefsOverride = prefs,
            ignoreLegacyPureMusicHide = true,
            suppressAllLyricsOverride = false,
        )
        assertEquals(1, fullscreenLines.size)
    }

    @Test
    fun `track switch from lyric song to no lyric song never flashes stale preview across progress bar on and off`() {
        listOf(false, true).forEach { progressBarEnabled ->
            val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
            val rootContainer = FrameLayout(activity)
            activity.setContentView(rootContainer)
            val standby = NotificationMediaAodLyricHooker.createStandbyOverlay(rootContainer, activity)
            val prefs = activity.getSharedPreferences("test_preview_flash_$progressBarEnabled", Context.MODE_PRIVATE)
            prefs.edit(commit = true) {
                clear()
                putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STYLE, RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY)
                putBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_NEXT_SONG_PREVIEW, true)
                putInt(
                    RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_STYLE,
                    RootConstants.STANDBY_NO_LYRIC_STYLE_MINIMAL,
                )
                putInt(
                    RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STANDBY_NO_LYRIC_WIDGETS,
                    if (progressBarEnabled) {
                        RootConstants.STANDBY_NO_LYRIC_WIDGET_PROGRESS_BAR
                    } else {
                        RootConstants.STANDBY_NO_LYRIC_WIDGET_NONE
                    },
                )
            }
            val style = lockScreenAodTextStyle(prefs)
            val baseContent = AodLyricContent(
                main = "Old lyric line",
                translation = "",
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
                nextAlignment = AodLyricAlignment.CENTER,
            )
            val trackALines = listOf(
                StandbyPreparedLine(
                    sourceLine = null,
                    content = baseContent,
                    isInterlude = false,
                    isNextSongPreview = false,
                ),
                StandbyPreparedLine(
                    sourceLine = null,
                    content = baseContent.copy(main = "", next = "下一首：Track B"),
                    isInterlude = false,
                    isNextSongPreview = true,
                ),
            )
            val timelineA = LyriconDataBridge.LyricTimelineSnapshot(
                version = 1,
                songVersion = 1,
                isTextMode = false,
                lines = emptyList(),
                currentIndex = 0,
            )
            val ws = View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY)
            val hs = View.MeasureSpec.makeMeasureSpec(590, View.MeasureSpec.EXACTLY)

            // 1. 有词歌 Track A 末尾稳态：歌词列表含「下一首：Track B」预告行
            standby.bind(
                title = "Track A",
                artist = "Artist A",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = ColorDrawable(Color.DKGRAY),
                timeline = timelineA,
                preparedLines = trackALines,
                activeIndex = 0,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
                minimalMode = false,
                nextSongPreviewText = "下一首：Track B",
                prefsOverride = prefs,
            )
            rootContainer.measure(ws, hs)
            rootContainer.layout(0, 0, 1280, 590)
            assertEquals("Track A 稳态应含普通歌词行+预告行", 2, standby.lyricsColumn.childCount)

            // 2. 自然切到无词新歌 Track B 开头：新元数据先到，preparedLines 仍残余旧预告，nextSongPreviewText=""
            standby.bind(
                title = "Track B",
                artist = "Artist B",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = ColorDrawable(Color.DKGRAY),
                timeline = timelineA, // 模拟 LyriconDataBridge songVersion 尚未递增
                preparedLines = trackALines,
                activeIndex = -1,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
                minimalMode = true,
                playbackSnapshot = StandbyPlaybackSnapshot(
                    positionMs = 400L,
                    durationMs = 200_000L,
                    playing = true,
                ),
                nextSongPreviewText = "",
                prefsOverride = prefs,
            )
            val label = "progressBarEnabled=$progressBarEnabled"
            assertEquals("$label 极简独立预告必须为空", "", standby.minimalNextSongView?.text?.toString().orEmpty())
            assertTrue("$label 极简独立预告不得可见", standby.minimalNextSongView?.visibility != View.VISIBLE)
            assertEquals("$label 进度条内联预告必须为空", "", standby.minimalProgressView?.nextView?.text?.toString().orEmpty())
            assertTrue("$label 进度条内联预告不得可见", standby.minimalProgressView?.nextView?.visibility != View.VISIBLE)
            // 转场期间旧普通歌词行仍保留供平滑淡出，但旧预告行必须立即清掉！
            var hasPreviewRow = false
            var hasNormalLyricRow = false
            for (i in 0 until standby.lyricsColumn.childCount) {
                val child = standby.lyricsColumn.getChildAt(i)
                val isPreview = child.javaClass.getDeclaredMethod("isNextSongPreviewRow").invoke(child) as Boolean
                if (isPreview) hasPreviewRow = true else hasNormalLyricRow = true
            }
            assertFalse("$label 转场保留的旧歌词中不得残留旧曲预告行", hasPreviewRow)
            assertTrue("$label 普通歌词行应保留以完成平滑退场过渡", hasNormalLyricRow)

            // 3. Track B 到达自身有效末尾窗口后，正常显示 Track C 预告
            standby.bind(
                title = "Track B",
                artist = "Artist B",
                packageName = "com.example.music",
                artworkIcon = null,
                fallbackAlbumDrawable = ColorDrawable(Color.DKGRAY),
                timeline = timelineA.copy(version = 2, songVersion = 2),
                preparedLines = emptyList(),
                activeIndex = -1,
                style = style,
                simplifyTraditional = false,
                removeCjkSpaces = false,
                playing = true,
                aodActive = true,
                mainTypeface = null,
                secondaryTypeface = null,
                minimalMode = true,
                playbackSnapshot = StandbyPlaybackSnapshot(
                    positionMs = 190_000L,
                    durationMs = 200_000L,
                    playing = true,
                ),
                nextSongPreviewText = "下一首：Track C",
                prefsOverride = prefs,
            )
            if (progressBarEnabled) {
                assertEquals("下一首：Track C", standby.minimalProgressView?.nextView?.text?.toString())
                assertEquals(View.VISIBLE, standby.minimalProgressView?.nextView?.visibility)
            } else {
                assertEquals("下一首：Track C", standby.minimalNextSongView?.text?.toString())
                assertEquals(View.VISIBLE, standby.minimalNextSongView?.visibility)
            }
            standby.release()
        }
    }

    @Test
    fun `buildStandbyPreparedLines isolates stale lyric position and mismatched track preview`() {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("test_preview_window_isolation", Context.MODE_PRIVATE)
        prefs.edit(commit = true) {
            clear()
            putBoolean(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_NEXT_SONG_PREVIEW, true)
        }
        val pkg = OfficialProviderCatalog.SALT_PLAYER_PACKAGE_NAME
        val session = android.media.session.MediaSession(context, "standby-isolation-preview").apply { isActive = true }
        val manager = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as android.media.session.MediaSessionManager
        shadowOf(session.controller).setPackageName(pkg)
        shadowOf(manager).addController(session.controller)
        val trackBMeta = android.media.MediaMetadata.Builder()
            .putString(android.media.MediaMetadata.METADATA_KEY_MEDIA_ID, "track-b")
            .putString(android.media.MediaMetadata.METADATA_KEY_TITLE, "Track B")
            .putString(android.media.MediaMetadata.METADATA_KEY_ARTIST, "Artist B")
            .putLong(android.media.MediaMetadata.METADATA_KEY_DURATION, 200_000L)
            .build()
        session.setMetadata(trackBMeta)
        shadowOf(session.controller).setMetadata(trackBMeta)

        val song = Song(
            id = "track-a",
            name = "Track A",
            artist = "Artist A",
            duration = 197_000L,
            lyrics = listOf(
                RichLyricLine(begin = 0L, end = 5_000L, text = "Line 1"),
                RichLyricLine(begin = 190_000L, end = 197_000L, text = "Last line"),
            ),
        )
        LyriconDataBridge.updateLyricPackage(pkg)
        LyriconDataBridge.updateSong(song)
        LyriconDataBridge.updatePosition(195_000L) // 旧歌末尾窗口内
        NextTrackMetadataCache.accept(
            providerPackageName = OfficialProviderCatalog.CORE_PACKAGE_NAME,
            playerPackageName = pkg,
            frame = OfficialProviderNextTrackFrame(
                clear = false,
                currentId = "track-b",
                currentTitle = "Track B",
                currentArtist = "Artist B",
                nextId = "track-c",
                nextTitle = "Track C",
                nextArtist = "Artist C",
                nextAlbum = "",
                nextDurationMs = 210_000L,
            ),
        )
        val style = lockScreenAodTextStyle(prefs)
        val timeline = LyriconDataBridge.timelineSnapshot()

        try {
            // 1. 曲目不匹配（旧歌 A 歌词未清，媒体已切到无词歌 B）→ 绝不输出预告
            val (mismatchLines, _) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
                timeline = timeline,
                style = style,
                playerPackageName = pkg,
                context = context,
                prefsOverride = prefs,
                ignoreLegacyPureMusicHide = true,
                suppressAllLyricsOverride = true,
                lyricMatchesCurrentTrack = false,
                currentTrackPositionMs = 400L,
                currentTrackDurationMs = 200_000L,
            )
            assertTrue(mismatchLines.isEmpty())

            // 2. 曲目已匹配且无词，但桥接 position 仍滞留 195_000ms；以 controller 真实开头位置 400ms 为准 → 不输出预告
            val (startLines, _) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
                timeline = timeline,
                style = style,
                playerPackageName = pkg,
                context = context,
                prefsOverride = prefs,
                ignoreLegacyPureMusicHide = true,
                suppressAllLyricsOverride = true,
                lyricMatchesCurrentTrack = true,
                currentTrackPositionMs = 400L,
                currentTrackDurationMs = 200_000L,
            )
            assertTrue(startLines.isEmpty())

            // 3. 当前曲目（Track B 无词）真实进入末尾 15s 窗口（190_000 / 200_000）→ 正常输出下一首预告
            LyriconDataBridge.updateSong(
                Song(
                    id = "track-b",
                    name = "Track B",
                    artist = "Artist B",
                    duration = 200_000L,
                    lyrics = emptyList(),
                ),
            )
            val (endLines, _) = NotificationMediaAodLyricHooker.buildStandbyPreparedLines(
                timeline = LyriconDataBridge.timelineSnapshot(),
                style = style,
                playerPackageName = pkg,
                context = context,
                prefsOverride = prefs,
                ignoreLegacyPureMusicHide = true,
                suppressAllLyricsOverride = true,
                lyricMatchesCurrentTrack = true,
                currentTrackPositionMs = 190_000L,
                currentTrackDurationMs = 200_000L,
            )
            assertEquals(1, endLines.size)
            assertTrue(endLines.single().isNextSongPreview)
            assertEquals("下一首：Track C - Artist C", endLines.single().content.next)
        } finally {
            NextTrackMetadataCache.clearPlayers(setOf(pkg))
            shadowOf(manager).clearControllers()
            session.release()
        }
    }

    @Test
    fun `resolveStandbyAvailability keeps lyrics and clean title artist under NetEase car lyrics pollution`() {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("test_netease_car_lyrics", Context.MODE_PRIVATE)
        prefs.edit(commit = true) {
            clear()
            putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STYLE, RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY)
        }
        val pkg = "com.netease.cloudmusic"
        val session = android.media.session.MediaSession(context, "netease-car-lyrics").apply { isActive = true }
        shadowOf(session.controller).setPackageName(pkg)
        val pollutedMeta = android.media.MediaMetadata.Builder()
            .putString(android.media.MediaMetadata.METADATA_KEY_MEDIA_ID, "1382576173")
            .putString(android.media.MediaMetadata.METADATA_KEY_TITLE, "It's new, the shape of your body")
            .putString(android.media.MediaMetadata.METADATA_KEY_ARTIST, "Cruel Summer - Taylor Swift")
            .putString(android.media.MediaMetadata.METADATA_KEY_DISPLAY_TITLE, "Cruel Summer")
            .putString(android.media.MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, "Taylor Swift")
            .putString(android.media.MediaMetadata.METADATA_KEY_ALBUM, "Lover")
            .putLong(android.media.MediaMetadata.METADATA_KEY_DURATION, 178_000L)
            .build()
        session.setMetadata(pollutedMeta)
        shadowOf(session.controller).setMetadata(pollutedMeta)
        shadowOf(session.controller).setPlaybackState(
            android.media.session.PlaybackState.Builder()
                .setState(android.media.session.PlaybackState.STATE_PLAYING, 25_000L, 1f)
                .build(),
        )

        class FakeMediaData(
            @JvmField val isPlaying: Boolean,
            @JvmField val packageName: String,
            @JvmField val song: String,
            @JvmField val artist: String,
        )
        class FakeHolder(
            @JvmField val player: android.view.ViewGroup,
            @JvmField val titleText: android.widget.TextView,
            @JvmField val artistText: android.widget.TextView,
        )
        class FakeController(
            @JvmField val holder: FakeHolder,
            @JvmField val mediaData: FakeMediaData,
            @JvmField val mediaController: android.media.session.MediaController,
        )

        val player = FrameLayout(activity)
        val titleView = android.widget.TextView(activity).apply { text = "It's new, the shape of your body" }
        val artistView = android.widget.TextView(activity).apply { text = "Cruel Summer - Taylor Swift" }
        val holder = FakeHolder(player, titleView, artistView)
        val mediaData = FakeMediaData(
            isPlaying = true,
            packageName = pkg,
            song = "It's new, the shape of your body",
            artist = "Cruel Summer - Taylor Swift",
        )
        val controller = FakeController(holder, mediaData, session.controller)
        val api = NativeApi.createForTest(FakeHolder::class.java, FakeController::class.java, FakeMediaData::class.java)
        val state = ControllerState(mediaData = mediaData, holder = holder)

        LyriconDataBridge.updateLyricPackage(pkg)
        LyriconDataBridge.updateSong(
            Song(
                id = "1382576173",
                name = "Cruel Summer",
                artist = "Taylor Swift",
                duration = 178_000L,
                lyrics = listOf(
                    RichLyricLine(begin = 0L, end = 20_000L, text = "Fever dream high"),
                    RichLyricLine(begin = 20_000L, end = 40_000L, text = "It's new, the shape of your body"),
                ),
            ),
        )
        LyriconDataBridge.updatePosition(25_000L)
        com.juren233.hyperlyricsenhanced.common.media.MediaSessionMetadataAdapter.resetProcessState()
        NotificationMediaAodLyricHooker.prefsOverrideForTest = prefs

        try {
            val availability = NotificationMediaAodLyricHooker.resolveStandbyAvailability(
                controller = controller,
                state = state,
                api = api,
                holder = holder,
                player = player,
                mediaData = mediaData,
                textStyle = lockScreenAodTextStyle(prefs),
            )
            assertTrue("车载歌词污染不得导致 lyricMatchesCurrentTrack=false", availability.lyricMatchesCurrentTrack)
            assertEquals(StandbyNoLyricState.HAS_LYRICS, availability.noLyricState)
            assertTrue("Standby 必须产出完整歌词行", availability.preparedLines.isNotEmpty())
            assertEquals("Cruel Summer", availability.title)
            assertEquals("Taylor Swift", availability.artist)
            assertFalse(availability.isUntimedLyrics)

            // 切到 Apple Music 正常路径不受影响（processVerdict 对 Apple Music 返回 null，保留原始差异歌名）
            val applePkg = OfficialProviderCatalog.APPLE_MUSIC_PACKAGE_NAME
            val appleMeta = android.media.MediaMetadata.Builder()
                .putString(android.media.MediaMetadata.METADATA_KEY_MEDIA_ID, "am-1")
                .putString(android.media.MediaMetadata.METADATA_KEY_TITLE, "Original Title")
                .putString(android.media.MediaMetadata.METADATA_KEY_ARTIST, "Artist AM")
                .putLong(android.media.MediaMetadata.METADATA_KEY_DURATION, 180_000L)
                .build()
            session.setMetadata(appleMeta)
            shadowOf(session.controller).setMetadata(appleMeta)
            shadowOf(session.controller).setPackageName(applePkg)
            val appleMediaData = FakeMediaData(true, applePkg, "Original Title", "Artist AM")
            LyriconDataBridge.updateLyricPackage(applePkg)
            LyriconDataBridge.updateSong(
                Song(
                    id = "am-1",
                    name = "中文译名",
                    artist = "Artist AM",
                    duration = 180_000L,
                    lyrics = listOf(RichLyricLine(begin = 0L, end = 20_000L, text = "Apple line")),
                ),
            )
            val appleAvailability = NotificationMediaAodLyricHooker.resolveStandbyAvailability(
                controller = FakeController(holder, appleMediaData, session.controller),
                state = ControllerState(mediaData = appleMediaData, holder = holder),
                api = api,
                holder = holder,
                player = player,
                mediaData = appleMediaData,
                textStyle = lockScreenAodTextStyle(prefs),
            )
            assertTrue(appleAvailability.lyricMatchesCurrentTrack)
            assertEquals("Original Title", appleAvailability.title)
            assertEquals("Artist AM", appleAvailability.artist)
        } finally {
            NotificationMediaAodLyricHooker.prefsOverrideForTest = null
            com.juren233.hyperlyricsenhanced.common.media.MediaSessionMetadataAdapter.resetProcessState()
            session.release()
        }
    }

    @Test
    fun `resolveStandbyAvailability prefers rewritten Apple Music session metadata and refreshes matching controller`() {
        val context = RuntimeEnvironment.getApplication()
        val prefs = context.getSharedPreferences("test_apple_music_metadata_sync", Context.MODE_PRIVATE)
        prefs.edit(commit = true) {
            clear()
            putInt(RootConstants.KEY_HOOK_LOCK_SCREEN_AOD_STYLE, RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY)
        }
        val applePkg = OfficialProviderCatalog.APPLE_MUSIC_PACKAGE_NAME
        val session = android.media.session.MediaSession(context, "apple-music-rewrite").apply { isActive = true }
        shadowOf(session.controller).setPackageName(applePkg)
        val rewrittenMeta = android.media.MediaMetadata.Builder()
            .putString(android.media.MediaMetadata.METADATA_KEY_MEDIA_ID, "am-rewrite-1")
            .putString(android.media.MediaMetadata.METADATA_KEY_TITLE, "晴天")
            .putString(android.media.MediaMetadata.METADATA_KEY_ARTIST, "周杰伦")
            .putLong(android.media.MediaMetadata.METADATA_KEY_DURATION, 269_000L)
            .build()
        session.setMetadata(rewrittenMeta)
        shadowOf(session.controller).setMetadata(rewrittenMeta)
        shadowOf(session.controller).setPlaybackState(
            android.media.session.PlaybackState.Builder()
                .setState(android.media.session.PlaybackState.STATE_PLAYING, 12_000L, 1f)
                .build(),
        )

        class FakeMediaData(
            @JvmField val isPlaying: Boolean,
            @JvmField val packageName: String,
            @JvmField val song: String,
            @JvmField val artist: String,
        )
        class FakeHolder(
            @JvmField val player: android.view.ViewGroup,
            @JvmField val titleText: android.widget.TextView,
            @JvmField val artistText: android.widget.TextView,
        )
        class FakeController(
            @JvmField val holder: FakeHolder,
            @JvmField var mediaData: FakeMediaData,
            @JvmField val mediaController: android.media.session.MediaController,
        )

        val player = FrameLayout(activity)
        val titleView = android.widget.TextView(activity).apply { text = "Sunny Day" }
        val artistView = android.widget.TextView(activity).apply { text = "Jay Chou" }
        val holder = FakeHolder(player, titleView, artistView)
        val staleMediaData = FakeMediaData(true, applePkg, "Sunny Day", "Jay Chou")
        val liveMediaData = FakeMediaData(true, applePkg, "Live Title", "Live Artist")
        val controller = FakeController(holder, liveMediaData, session.controller)
        val api = NativeApi.createForTest(FakeHolder::class.java, FakeController::class.java, FakeMediaData::class.java)
        val state = ControllerState(mediaData = staleMediaData, holder = holder)

        LyriconDataBridge.updateLyricPackage(applePkg)
        LyriconDataBridge.updateSong(
            Song(
                id = "am-rewrite-1",
                name = "晴天",
                artist = "周杰伦",
                duration = 269_000L,
                lyrics = listOf(RichLyricLine(begin = 0L, end = 20_000L, text = "故事的小黄花")),
            ),
        )
        LyriconDataBridge.updatePosition(12_000L)
        NotificationMediaAodLyricHooker.prefsOverrideForTest = prefs
        try {
            // 1) resolveLiveMediaData 必须优先读取 controller 最新 mediaData 并回写 state.mediaData
            val resolvedMediaData = NotificationMediaAodLyricHooker.resolveLiveMediaData(api, controller, state)
            assertTrue(resolvedMediaData === liveMediaData)
            assertTrue(state.mediaData === liveMediaData)

            // 2) 非车载污染场景下，sessionMetadata 已校正时优先采用实时 sessionMetadata（即便 mediaData 与 holder 仍是旧英文）
            val rewrittenAvailability = NotificationMediaAodLyricHooker.resolveStandbyAvailability(
                controller = controller,
                state = state,
                api = api,
                holder = holder,
                player = player,
                mediaData = staleMediaData,
                textStyle = lockScreenAodTextStyle(prefs),
            )
            assertEquals("晴天", rewrittenAvailability.title)
            assertEquals("周杰伦", rewrittenAvailability.artist)

            // 3) sessionMetadata 无标题/歌手时回退到卡片实时 holder.titleText/artistText（高于过期 mediaData）
            val emptyMeta = android.media.MediaMetadata.Builder()
                .putString(android.media.MediaMetadata.METADATA_KEY_MEDIA_ID, "am-rewrite-1")
                .putLong(android.media.MediaMetadata.METADATA_KEY_DURATION, 269_000L)
                .build()
            session.setMetadata(emptyMeta)
            shadowOf(session.controller).setMetadata(emptyMeta)
            titleView.text = "卡片实时歌名"
            artistView.text = "卡片实时歌手"
            val holderFallbackAvailability = NotificationMediaAodLyricHooker.resolveStandbyAvailability(
                controller = controller,
                state = state,
                api = api,
                holder = holder,
                player = player,
                mediaData = staleMediaData,
                textStyle = lockScreenAodTextStyle(prefs),
            )
            assertEquals("卡片实时歌名", holderFallbackAvailability.title)
            assertEquals("卡片实时歌手", holderFallbackAvailability.artist)

            // 4) 当 LyriconDataBridge.currentLyricPackageName 不同，只要 Standby states 存在匹配包控制器仍须触发刷新
            LyriconDataBridge.updateLyricPackage("com.other.player")
            val loader = controller.javaClass.classLoader!!
            val previousApi = NotificationMediaAodLyricHooker.nativeApis.put(loader, api)
            NotificationMediaAodLyricHooker.states[controller] = state
            try {
                assertTrue(NotificationMediaAodLyricHooker.shouldRefreshForMediaInfoChange(applePkg))
                assertFalse(NotificationMediaAodLyricHooker.shouldRefreshForMediaInfoChange("com.unrelated.app"))

                // 5) 同 mediaId 元数据/封面刷新（sessionChanged）仅在 Standby 活跃上下文中触发
                assertFalse(NotificationMediaAodLyricHooker.shouldRefreshStandbyForSessionChange(applePkg))
                state.fullAod = true
                assertTrue(NotificationMediaAodLyricHooker.shouldRefreshStandbyForSessionChange(applePkg))
                assertFalse(NotificationMediaAodLyricHooker.shouldRefreshStandbyForSessionChange("com.unrelated.app"))
                state.fullAod = false
                state.manualLockScreenStandby = true
                assertTrue(NotificationMediaAodLyricHooker.shouldRefreshStandbyForSessionChange(applePkg))
                state.manualLockScreenStandby = false
            } finally {
                if (previousApi != null) {
                    NotificationMediaAodLyricHooker.nativeApis[loader] = previousApi
                } else {
                    NotificationMediaAodLyricHooker.nativeApis.remove(loader)
                }
            }
        } finally {
            NotificationMediaAodLyricHooker.states.remove(controller)
            NotificationMediaAodLyricHooker.prefsOverrideForTest = null
            com.juren233.hyperlyricsenhanced.common.media.MediaSessionMetadataAdapter.resetProcessState()
            session.release()
        }
    }

    @Test
    fun `minimal track view suppresses subpixel redraws while preserving exact fraction and boundaries`() {
        val track = StandbyMinimalTrackView(activity, density = 1f)
        track.layout(0, 0, 400, 6)
        val bitmap = android.graphics.Bitmap.createBitmap(400, 6, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)

        // 首帧边界态切换（null -> 0.5f）必须重绘
        assertTrue(track.setProgressFraction(0.5f))
        assertEquals(0.5f, track.fraction!!, 0f)
        track.draw(canvas)

        // 0.0002 * 400 = 0.08px < 0.25px：不触发 invalidate，但 fraction 仍保持精确浮点值
        assertFalse(track.setProgressFraction(0.5002f))
        assertEquals(0.5002f, track.fraction!!, 1e-7f)

        // 0.0008 * 400 = 0.32px >= 0.25px：触发 invalidate
        assertTrue(track.setProgressFraction(0.5008f))
        track.draw(canvas)

        // 满进度边界必须重绘
        assertTrue(track.setProgressFraction(1f))
        track.draw(canvas)

        // 尺寸变化后重置 lastDrawnFillRightPx，后续微小变化也必须重绘
        track.layout(0, 0, 500, 6)
        assertTrue(track.setProgressFraction(0.5f))
    }

    @Test
    fun `minimal progress poll delay scales dynamically for long short and speed-adjusted tracks`() {
        // 4 分钟长曲、400px 轨道、1x 速度：0.25 / 400 * 240_000 = 150ms
        assertEquals(
            150L,
            StandbyMinimalProgressView.computeNextPollDelayMs(
                trackWidthPx = 400f,
                durationMs = 240_000L,
                positionMs = 10_000L,
                speed = 1f,
            ),
        )
        // 距下一整秒仅 90ms 时提前唤醒保证秒数跳变零延迟
        assertEquals(
            90L,
            StandbyMinimalProgressView.computeNextPollDelayMs(
                trackWidthPx = 400f,
                durationMs = 240_000L,
                positionMs = 10_910L,
                speed = 1f,
            ),
        )
        // 30 秒短曲：0.25 / 400 * 30_000 = 18.75ms -> 钳制到 24ms
        assertEquals(
            StandbyMinimalProgressView.MIN_POLL_INTERVAL_MS,
            StandbyMinimalProgressView.computeNextPollDelayMs(
                trackWidthPx = 400f,
                durationMs = 30_000L,
                positionMs = 5_000L,
                speed = 1f,
            ),
        )
        // 2 倍速长曲：150ms / 2 = 75ms
        assertEquals(
            75L,
            StandbyMinimalProgressView.computeNextPollDelayMs(
                trackWidthPx = 400f,
                durationMs = 240_000L,
                positionMs = 10_000L,
                speed = 2f,
            ),
        )
        // 布局未完成（trackWidthPx <= 0）时保持短间隔
        assertEquals(
            StandbyMinimalProgressView.MIN_POLL_INTERVAL_MS,
            StandbyMinimalProgressView.computeNextPollDelayMs(
                trackWidthPx = 0f,
                durationMs = 240_000L,
                positionMs = 10_000L,
                speed = 1f,
            ),
        )
    }

    @Test
    fun `resolveVideoSourceAsync delivers cache hit off caller thread and suppresses cancelled callback`() {
        val context = RuntimeEnvironment.getApplication()
        val url = "https://cdn.example.com/cached_async_robolectric.m3u8"
        StandbyAnimatedCoverRepository.awaitIdleForTest()
        StandbyAnimatedCoverRepository.resetDiskCacheForTest()
        try {
            val seeded = StandbyAnimatedCoverRepository.seedCachedFileForTest(
                context = context,
                videoUrl = url,
                targetSidePx = 1080,
                payload = ByteArray(128) { 9 },
            )
            assertTrue("Expected seeded cache file", seeded != null && seeded.isFile)
            val callerThread = Thread.currentThread()
            val callbackThread = java.util.concurrent.atomic.AtomicReference<Thread>()
            val resultRef = java.util.concurrent.atomic.AtomicReference<StandbyAnimatedCoverRepository.VideoSource?>()
            val latch = java.util.concurrent.CountDownLatch(1)

            StandbyAnimatedCoverRepository.resolveVideoSourceAsync(
                context = context,
                videoUrl = url,
                targetSidePx = 1080,
                cancelled = java.util.concurrent.atomic.AtomicBoolean(false),
                activeCalls = ArrayList(),
            ) { source ->
                callbackThread.set(Thread.currentThread())
                resultRef.set(source)
                latch.countDown()
            }

            assertTrue("Timed out waiting for async cache hit", latch.await(5, java.util.concurrent.TimeUnit.SECONDS))
            assertTrue("Cache hit callback must run off caller thread", callbackThread.get() !== callerThread)
            assertTrue(
                "Expected LocalFile cache hit, got ${resultRef.get()}",
                resultRef.get() is StandbyAnimatedCoverRepository.VideoSource.LocalFile,
            )

            // 取消态回调返回 null 且同样在后台完成
            val cancelLatch = java.util.concurrent.CountDownLatch(1)
            val cancelResult = java.util.concurrent.atomic.AtomicReference<StandbyAnimatedCoverRepository.VideoSource?>(
                StandbyAnimatedCoverRepository.VideoSource.RemoteUrl("sentinel"),
            )
            StandbyAnimatedCoverRepository.resolveVideoSourceAsync(
                context = context,
                videoUrl = url,
                targetSidePx = 1080,
                cancelled = java.util.concurrent.atomic.AtomicBoolean(true),
                activeCalls = ArrayList(),
            ) { source ->
                cancelResult.set(source)
                cancelLatch.countDown()
            }
            assertTrue("Timed out waiting for cancelled callback", cancelLatch.await(5, java.util.concurrent.TimeUnit.SECONDS))
            assertEquals(null, cancelResult.get())
        } finally {
            StandbyAnimatedCoverRepository.invalidateCachedFile(context, url, 1080)
            StandbyAnimatedCoverRepository.awaitIdleForTest()
            StandbyAnimatedCoverRepository.resetDiskCacheForTest()
        }
    }

    @Test
    fun `findFieldCached hits cache for resolved and missing fields across readRenderedIcons calls`() {
        StandbyNotificationHooker.clearFieldCacheForTest()
        val sample = object {
            val existingField = "ok"
        }
        assertEquals("ok", StandbyNotificationHooker.findFieldCached(sample.javaClass, "existingField")?.get(sample))
        assertEquals(1, StandbyNotificationHooker.cachedFieldReflectionLookupsForTest)
        // 再次查询同一类同一字段必须命中缓存，不再反射查找。
        assertEquals("ok", StandbyNotificationHooker.findFieldCached(sample.javaClass, "existingField")?.get(sample))
        assertEquals(1, StandbyNotificationHooker.cachedFieldReflectionLookupsForTest)

        // 不存在的字段首次反射后缓存哨兵，二次直接返回 null 且不递增反射次数。
        assertEquals(null, StandbyNotificationHooker.findFieldCached(sample.javaClass, "nonExistentField"))
        assertEquals(2, StandbyNotificationHooker.cachedFieldReflectionLookupsForTest)
        assertEquals(null, StandbyNotificationHooker.findFieldCached(sample.javaClass, "nonExistentField"))
        assertEquals(2, StandbyNotificationHooker.cachedFieldReflectionLookupsForTest)
    }
}
