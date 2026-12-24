/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import android.app.Notification
import android.app.NotificationManager
import com.juren233.hyperlyricsenhanced.common.RootConstants
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StandbyNoLyricPolicyTest {

    @Test
    fun `sanitizeStyle falls back to minimal for unknown values`() {
        assertEquals(
            RootConstants.STANDBY_NO_LYRIC_STYLE_MINIMAL,
            StandbyNoLyricPolicy.sanitizeStyle(RootConstants.STANDBY_NO_LYRIC_STYLE_MINIMAL),
        )
        assertEquals(
            RootConstants.STANDBY_NO_LYRIC_STYLE_EXIT,
            StandbyNoLyricPolicy.sanitizeStyle(RootConstants.STANDBY_NO_LYRIC_STYLE_EXIT),
        )
        assertEquals(
            RootConstants.STANDBY_NO_LYRIC_STYLE_MINIMAL,
            StandbyNoLyricPolicy.sanitizeStyle(99),
        )
    }

    @Test
    fun `toggleWidgetFlag enforces mutual exclusion with none and returns none when last unchecked`() {
        var flags = RootConstants.STANDBY_NO_LYRIC_WIDGET_NONE
        assertTrue(StandbyNoLyricPolicy.isWidgetNone(flags))

        // 选中任意项自动清除「不展示」
        flags = StandbyNoLyricPolicy.toggleWidgetFlag(flags, RootConstants.STANDBY_NO_LYRIC_WIDGET_AUDIO_RHYTHM)
        assertFalse(StandbyNoLyricPolicy.isWidgetNone(flags))
        assertTrue(StandbyNoLyricPolicy.hasAudioRhythm(flags))
        assertFalse(StandbyNoLyricPolicy.hasProgressBar(flags))

        // 多选组合
        flags = StandbyNoLyricPolicy.toggleWidgetFlag(flags, RootConstants.STANDBY_NO_LYRIC_WIDGET_PROGRESS_BAR)
        flags = StandbyNoLyricPolicy.toggleWidgetFlag(flags, RootConstants.STANDBY_NO_LYRIC_WIDGET_NOTIFICATION_ICONS)
        assertTrue(StandbyNoLyricPolicy.hasAudioRhythm(flags))
        assertTrue(StandbyNoLyricPolicy.hasProgressBar(flags))
        assertTrue(StandbyNoLyricPolicy.hasNotificationIcons(flags))

        // 选中「不展示」清空全部其他项
        flags = StandbyNoLyricPolicy.toggleWidgetFlag(flags, RootConstants.STANDBY_NO_LYRIC_WIDGET_NONE)
        assertEquals(RootConstants.STANDBY_NO_LYRIC_WIDGET_NONE, flags)
        assertTrue(StandbyNoLyricPolicy.isWidgetNone(flags))

        // 取消最后一项自动回到「不展示」
        flags = StandbyNoLyricPolicy.toggleWidgetFlag(flags, RootConstants.STANDBY_NO_LYRIC_WIDGET_PROGRESS_BAR)
        assertEquals(RootConstants.STANDBY_NO_LYRIC_WIDGET_PROGRESS_BAR, flags)
        flags = StandbyNoLyricPolicy.toggleWidgetFlag(flags, RootConstants.STANDBY_NO_LYRIC_WIDGET_PROGRESS_BAR)
        assertEquals(RootConstants.STANDBY_NO_LYRIC_WIDGET_NONE, flags)
    }

    @Test
    fun `matchesPureMusicKeywords does not trigger on empty list`() {
        val keywords = setOf("纯音乐", "instrumental")
        assertFalse(StandbyNoLyricPolicy.matchesPureMusicKeywords(emptyList(), keywords))
        assertFalse(StandbyNoLyricPolicy.matchesPureMusicKeywords(listOf("", "   "), keywords))
        assertTrue(StandbyNoLyricPolicy.matchesPureMusicKeywords(listOf("纯音乐，请欣赏"), keywords))
        assertTrue(StandbyNoLyricPolicy.matchesPureMusicKeywords(listOf("Instrumental"), keywords))
        assertFalse(
            StandbyNoLyricPolicy.matchesPureMusicKeywords(
                listOf("line1", "line2", "line3", "line4", "line5", "纯音乐"),
                keywords,
            ),
        )
    }

    @Test
    fun `evaluateNoLyricState distinguishes loading, lyrics, pure music keyword, and final unavailable`() {
        assertEquals(
            StandbyNoLyricState.LOADING_OR_PENDING,
            StandbyNoLyricPolicy.evaluateNoLyricState(
                isTextMode = false,
                hasActualLyrics = false,
                pureMusicKeywordMatch = false,
                finalUnavailable = false,
            ),
        )
        assertEquals(
            StandbyNoLyricState.HAS_LYRICS,
            StandbyNoLyricPolicy.evaluateNoLyricState(
                isTextMode = false,
                hasActualLyrics = true,
                pureMusicKeywordMatch = false,
                finalUnavailable = false,
            ),
        )
        assertEquals(
            StandbyNoLyricState.HAS_LYRICS,
            StandbyNoLyricPolicy.evaluateNoLyricState(
                isTextMode = true,
                hasActualLyrics = false,
                pureMusicKeywordMatch = true,
                finalUnavailable = true,
            ),
        )
        assertEquals(
            StandbyNoLyricState.CONFIRMED_NO_LYRICS,
            StandbyNoLyricPolicy.evaluateNoLyricState(
                isTextMode = false,
                hasActualLyrics = true,
                pureMusicKeywordMatch = true,
                finalUnavailable = false,
            ),
        )
        assertEquals(
            StandbyNoLyricState.CONFIRMED_NO_LYRICS,
            StandbyNoLyricPolicy.evaluateNoLyricState(
                isTextMode = false,
                hasActualLyrics = false,
                pureMusicKeywordMatch = false,
                finalUnavailable = true,
            ),
        )
    }

    @Test
    fun `progressFraction and formatTimeMs handle unknown duration and hours`() {
        assertNull(StandbyNoLyricPolicy.progressFraction(10_000L, 0L))
        assertNull(StandbyNoLyricPolicy.progressFraction(10_000L, -1L))
        assertEquals(0.5f, StandbyNoLyricPolicy.progressFraction(50_000L, 100_000L)!!, 0.001f)
        assertEquals(1f, StandbyNoLyricPolicy.progressFraction(120_000L, 100_000L)!!, 0.001f)
        assertEquals("0:00", StandbyNoLyricPolicy.formatTimeMs(-5_000L))
        assertEquals("1:23", StandbyNoLyricPolicy.formatTimeMs(83_400L))
        assertEquals("1:02:03", StandbyNoLyricPolicy.formatTimeMs(3_723_000L))
    }

    @Test
    fun `notification icon policy enforces lockscreen toggle, privacy, silent filter, dedupe, and overflow`() {
        val entries = listOf(
            StandbyNoLyricNotificationEntry("k1", "com.app.a", postTimeMs = 100L),
            StandbyNoLyricNotificationEntry("k2", "com.app.a", postTimeMs = 300L),
            StandbyNoLyricNotificationEntry("k3", "com.app.secret", postTimeMs = 500L, visibility = Notification.VISIBILITY_SECRET),
            StandbyNoLyricNotificationEntry("k4", "com.app.chsecret", postTimeMs = 510L, channelLockscreenVisibility = Notification.VISIBILITY_SECRET),
            StandbyNoLyricNotificationEntry("k5", "com.app.silent", postTimeMs = 520L, importance = NotificationManager.IMPORTANCE_LOW),
            StandbyNoLyricNotificationEntry("k6", "com.app.summary", postTimeMs = 530L, isGroupSummary = true),
            StandbyNoLyricNotificationEntry("k7", "com.app.media", postTimeMs = 540L, hasMediaSession = true),
            StandbyNoLyricNotificationEntry("k8", "com.app.ambient", postTimeMs = 550L, isAmbient = true),
            StandbyNoLyricNotificationEntry("k9", "com.app.suppressed", postTimeMs = 560L, isSuppressedFromStatusBar = true),
            StandbyNoLyricNotificationEntry("k10", "com.app.otheruser", postTimeMs = 570L, userId = 10),
            StandbyNoLyricNotificationEntry("k11", "com.app.b", postTimeMs = 200L),
            StandbyNoLyricNotificationEntry("k12", "com.app.c", postTimeMs = 210L),
            StandbyNoLyricNotificationEntry("k13", "com.app.d", postTimeMs = 220L),
            StandbyNoLyricNotificationEntry("k14", "com.app.e", postTimeMs = 230L),
            StandbyNoLyricNotificationEntry("k15", "com.app.f", postTimeMs = 240L),
        )

        // 总开关关闭 → 全空
        assertEquals(
            StandbyNoLyricNotificationIconsPolicy.IconListSnapshot.EMPTY,
            StandbyNoLyricNotificationIconsPolicy.selectVisibleIcons(
                entries = entries,
                showLockscreenNotifications = false,
                showSilentNotifications = true,
                currentUserId = 0,
            ),
        )

        // 隐藏静默通知 → 去重后 6 个应用（a/f/e/d/c/b），最多显示 5 个 +1
        val hideSilent = StandbyNoLyricNotificationIconsPolicy.selectVisibleIcons(
            entries = entries,
            showLockscreenNotifications = true,
            showSilentNotifications = false,
            currentUserId = 0,
            maxVisible = 5,
        )
        assertEquals(listOf("com.app.a", "com.app.f", "com.app.e", "com.app.d", "com.app.c"), hideSilent.items.map { it.packageName })
        assertEquals("k2", hideSilent.items.first().key)
        assertEquals(1, hideSilent.overflowCount)
        assertEquals(6, hideSilent.totalDistinctApps)

        // 显示静默通知 → com.app.silent 进入第一位，共 7 个应用，溢出 2 个
        val showSilent = StandbyNoLyricNotificationIconsPolicy.selectVisibleIcons(
            entries = entries,
            showLockscreenNotifications = true,
            showSilentNotifications = true,
            currentUserId = 0,
            maxVisible = 5,
        )
        assertEquals("com.app.silent", showSilent.items.first().packageName)
        assertEquals(2, showSilent.overflowCount)
        assertEquals(7, showSilent.totalDistinctApps)
    }

    @Test
    fun `new message reusing a lock baseline key reaches both icon sources only in current session`() {
        val tracker = StandbyLockscreenNewNotificationsTracker()
        val key = "conversation"
        tracker.onLockSessionStarted(setOf(key), 1000L)
        tracker.recordArrival(key, Notification.CATEGORY_MESSAGE, Notification.FLAG_AUTO_CANCEL, 1500L, 1510L)
        assertEquals(setOf(key), tracker.postedKeysSnapshot())
        assertTrue(tracker.onNotificationPosted(key, 1510L, false, true))
        assertEquals(setOf(key), tracker.sessionNewKeysSnapshot())
        tracker.onLockSessionEnded()
        tracker.onLockSessionStarted(setOf(key), 1600L)
        tracker.recordArrival(key, Notification.CATEGORY_MESSAGE, 0, 1500L, 1800L)
        assertTrue(tracker.postedKeysSnapshot().isEmpty())
    }

    @Test
    fun `baseline refresh summaries and silent updates cannot restore history`() {
        val tracker = StandbyLockscreenNewNotificationsTracker()
        tracker.onLockSessionStarted(setOf("old"), 1000L)
        for (flags in listOf(Notification.FLAG_ONLY_ALERT_ONCE, Notification.FLAG_GROUP_SUMMARY, Notification.FLAG_ONGOING_EVENT)) {
            tracker.recordArrival("old", Notification.CATEGORY_MESSAGE, flags, 1500L, 1550L)
        }
        tracker.recordArrival("old", Notification.CATEGORY_PROGRESS, 0, 1500L, 1550L)
        tracker.recordArrival("old", Notification.CATEGORY_MESSAGE, 0, 2000L, 1550L)
        assertTrue(tracker.postedKeysSnapshot().isEmpty())
        assertFalse(tracker.onNotificationPosted("old", 1550L, false, true))
    }

    @Test
    fun `lockscreen new notification tracker isolates session baseline, updates, removals, and unlock`() {
        val tracker = StandbyLockscreenNewNotificationsTracker()
        // 未锁屏到达的通知不记录
        assertFalse(tracker.onNotificationPosted("pre_unlocked", 10L, false, true))
        assertTrue(tracker.sessionNewKeysSnapshot().isEmpty())

        // 锁屏开始：存量通知记为基线
        assertTrue(tracker.onLockSessionStarted(setOf("hist_1", "hist_2")))
        assertEquals(2, tracker.preExistingCountForTest())
        assertTrue(tracker.sessionNewKeysSnapshot().isEmpty())

        // 锁屏前存量即使更新也排除
        assertFalse(tracker.onNotificationPosted("hist_1", 999L, false, true))
        assertTrue(tracker.sessionNewKeysSnapshot().isEmpty())

        // 锁屏后、进 Standby 前到达的可见通知保留
        assertTrue(tracker.onNotificationPosted("new_1", 1000L, false, true))
        assertEquals(setOf("new_1"), tracker.sessionNewKeysSnapshot())

        // 同一轮锁屏再次息屏（未解锁）不清空已收到的本轮新通知
        assertFalse(tracker.onLockSessionStarted(setOf("hist_1", "hist_2", "new_1")))
        assertEquals(setOf("new_1"), tracker.sessionNewKeysSnapshot())

        // 重复安静更新不重复触发
        assertFalse(tracker.onNotificationPosted("new_1", 1010L, isOnlyAlertOnce = true, isVisibleOnLockscreen = true))
        assertEquals(setOf("new_1"), tracker.sessionNewKeysSnapshot())

        // 变成系统隐藏后立刻剔除
        assertFalse(tracker.onNotificationPosted("new_1", 1020L, false, isVisibleOnLockscreen = false))
        assertTrue(tracker.sessionNewKeysSnapshot().isEmpty())

        // 新通知到达后被移除
        assertTrue(tracker.onNotificationPosted("new_2", 1030L, false, true))
        tracker.onNotificationRemoved("new_2")
        assertTrue(tracker.sessionNewKeysSnapshot().isEmpty())

        // 存量被移除后同 key 若再次全新发布，视为新通知
        tracker.onNotificationRemoved("hist_2")
        assertTrue(tracker.onNotificationPosted("hist_2", 1050L, false, true))
        assertEquals(setOf("hist_2"), tracker.sessionNewKeysSnapshot())

        // 解锁清空，下次锁屏绝不回灌
        tracker.onLockSessionEnded()
        assertFalse(tracker.isSessionActive())
        assertTrue(tracker.sessionNewKeysSnapshot().isEmpty())
        assertTrue(tracker.onLockSessionStarted(emptySet()))
        assertTrue(tracker.sessionNewKeysSnapshot().isEmpty())
    }

    @Test
    fun `evaluateTransitionFrame uses single visible shared instance and 420ms smootherStep`() {
        assertEquals(6f, StandbyNoLyricPolicy.PROGRESS_BAR_HEIGHT_DP, 0.01f)
        assertEquals(420L, StandbyNoLyricPolicy.TRANSITION_DURATION_MS)

        val f0 = StandbyNoLyricPolicy.evaluateTransitionFrame(0f, density = 2f)
        val fEarly = StandbyNoLyricPolicy.evaluateTransitionFrame(0.05f, density = 2f)
        val fMid = StandbyNoLyricPolicy.evaluateTransitionFrame(0.50f, density = 2f)
        val fLate = StandbyNoLyricPolicy.evaluateTransitionFrame(0.80f, density = 2f)
        val f1 = StandbyNoLyricPolicy.evaluateTransitionFrame(1f, density = 2f)

        // p = 0：正常顶栏独占绘制（零双影、零空档）
        assertEquals(0f, f0.morphFactor, 0.001f)
        assertEquals(1f, f0.normalHeaderAlpha, 0.001f)
        assertEquals(1f, f0.lyricsAlpha, 0.001f)
        assertEquals(0f, f0.heroAlpha, 0.001f)
        assertEquals(0f, f0.heroSecondaryAlpha, 0.001f)
        assertEquals(0f, f0.extrasAlpha, 0.001f)
        assertFalse(f0.sharedElementOwnedByMinimal)

        // 0 < p <= 1：极简变形层独占共享元素，全程 alpha == 1f，无分段淡入淡出
        listOf(fEarly, fMid, fLate, f1).forEach { f ->
            assertTrue("p=${f.progress} must hand off shared elements", f.sharedElementOwnedByMinimal)
            assertEquals("p=${f.progress} no double image", 0f, f.normalHeaderAlpha, 0.001f)
            assertEquals("p=${f.progress} clock always opaque", 1f, f.heroAlpha, 0.001f)
            assertEquals("p=${f.progress} track/date always opaque", 1f, f.heroSecondaryAlpha, 0.001f)
            assertEquals("p=${f.progress} single owner sum=1", 1f, f.normalHeaderAlpha + f.heroAlpha, 0.001f)
        }

        // smootherStep 对称性：p=0.5 严格等于 0.5，p=0.05 起步柔和（< 0.01）
        assertEquals(StandbyAodPolicy.smootherStep(0.05f), fEarly.morphFactor, 0.0001f)
        assertTrue("smootherStep gentle start: ${fEarly.morphFactor}", fEarly.morphFactor < 0.01f)
        assertEquals(0.5f, fMid.morphFactor, 0.0001f)
        assertEquals(StandbyAodPolicy.smootherStep(0.80f), fLate.morphFactor, 0.0001f)
        assertEquals(1f, f1.morphFactor, 0.001f)

        // 仅非共享歌词与可选组件错峰避让
        assertTrue("early lyrics still visible: ${fEarly.lyricsAlpha}", fEarly.lyricsAlpha in 0.8f..1f)
        assertEquals(0f, fEarly.extrasAlpha, 0.001f)
        assertEquals(0f, fMid.lyricsAlpha, 0.001f)
        assertTrue("mid extras entering: ${fMid.extrasAlpha}", fMid.extrasAlpha in 0.01f..0.99f)
        assertTrue("late extras rising: ${fLate.extrasAlpha}", fLate.extrasAlpha > fMid.extrasAlpha)
        assertEquals(1f, f1.extrasAlpha, 0.001f)

        // 短进度圆帽、满进度不越界
        assertEquals(0f, StandbyNoLyricPolicy.resolveProgressFillWidthPx(200f, 12f, 0f), 0.01f)
        assertEquals(0f, StandbyNoLyricPolicy.resolveProgressFillWidthPx(200f, 12f, null), 0.01f)
        assertEquals(12f, StandbyNoLyricPolicy.resolveProgressFillWidthPx(200f, 12f, 0.01f), 0.01f)
        assertEquals(100f, StandbyNoLyricPolicy.resolveProgressFillWidthPx(200f, 12f, 0.5f), 0.01f)
        assertEquals(200f, StandbyNoLyricPolicy.resolveProgressFillWidthPx(200f, 12f, 1f), 0.01f)

        // 横屏安全垂直边界：静态封面 vs 动态满铺
        val staticMetrics = StandbyAodPolicy.resolveLayoutMetrics(1280f, 590f, 0f, 0f, 2f, 0f)
        val staticBounds = StandbyNoLyricPolicy.resolveLandscapeMinimalSafeBounds(staticMetrics, 0f)
        assertEquals(0f, staticBounds.topOffsetPx, 0.5f)
        assertEquals(staticMetrics.coverSide, staticBounds.bottomOffsetPx, 0.5f)
        assertTrue(staticBounds.bottomOffsetPx < (staticMetrics.rightPanelBottom - staticMetrics.rightPanelTop))

        val dynMetrics = StandbyAodPolicy.resolveLayoutMetrics(1280f, 590f, 0f, 0f, 2f, 1f)
        val dynBounds = StandbyNoLyricPolicy.resolveLandscapeMinimalSafeBounds(dynMetrics, 1f)
        assertEquals(0f, dynBounds.topOffsetPx, 0.5f)
        assertEquals(dynMetrics.rightPanelBottom - dynMetrics.rightPanelTop, dynBounds.bottomOffsetPx, 0.5f)

        // ARGB 插值端值精确
        assertEquals(0xFF000000.toInt(), StandbyNoLyricPolicy.interpolateColorArgb(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0f))
        assertEquals(0xFFFFFFFF.toInt(), StandbyNoLyricPolicy.interpolateColorArgb(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 1f))
        assertEquals(0xFF7F7F7F.toInt(), StandbyNoLyricPolicy.interpolateColorArgb(0xFF000000.toInt(), 0xFFFFFFFF.toInt(), 0.5f))

        // 横竖屏方案 B 单一来源参数
        val land = StandbyNoLyricPolicy.resolveMinimalLayoutMetrics(isPortrait = false)
        val port = StandbyNoLyricPolicy.resolveMinimalLayoutMetrics(isPortrait = true)
        assertEquals(56f, land.bigClockTextSizeSp, 0.01f)
        assertEquals(46f, port.bigClockTextSizeSp, 0.01f)
        assertEquals(20f, land.clockToTrackGapDp, 0.01f)
        assertEquals(24f, port.clockToTrackGapDp, 0.01f)
    }

    @Test
    fun `notification eligibility honors canShowOnKeyguard and forceHideOnKeyguard`() {
        val base = StandbyNoLyricNotificationEntry("k", "com.app.x", 100L)
        assertTrue(StandbyNoLyricNotificationIconsPolicy.isEntryEligibleForLockscreen(base, true, false, 0))
        assertFalse(StandbyNoLyricNotificationIconsPolicy.isEntryEligibleForLockscreen(base.copy(canShowOnKeyguard = false), true, true, 0))
        assertFalse(StandbyNoLyricNotificationIconsPolicy.isEntryEligibleForLockscreen(base.copy(forceHideOnKeyguard = true), true, true, 0))
        assertTrue(StandbyNoLyricNotificationIconsPolicy.isEntryEligibleForLockscreen(base.copy(forceShowOnKeyguard = true, forceHideOnKeyguard = true, importance = NotificationManager.IMPORTANCE_LOW), true, false, 0))
    }

    @Test
    fun `track identity matching isolates stale lyric song from new media track`() {
        assertEquals(
            "com.example.music|track a|artist a",
            StandbyNoLyricPolicy.buildTrackIdentityKey("com.example.music", " Track A ", "Artist A"),
        )
        assertNull(StandbyNoLyricPolicy.buildTrackIdentityKey("com.example.music", "   ", "Artist A"))

        // 同曲目忽略大小写与首尾空白
        assertTrue(StandbyNoLyricPolicy.doesLyricMatchMediaTrack("Track A", "Artist A", " track a ", "artist a"))
        // 媒体标题缺失时不误杀
        assertTrue(StandbyNoLyricPolicy.doesLyricMatchMediaTrack("", "Artist A", "Track A", "Artist A"))
        // 新歌标题已到但歌词仍是旧歌 → 判定不匹配
        assertFalse(StandbyNoLyricPolicy.doesLyricMatchMediaTrack("Track B", "Artist B", "Track A", "Artist A"))
        // 歌词标题为空 → 不匹配
        assertFalse(StandbyNoLyricPolicy.doesLyricMatchMediaTrack("Track B", "Artist B", "", "Artist B"))
        // 同名不同歌手 → 不匹配
        assertFalse(StandbyNoLyricPolicy.doesLyricMatchMediaTrack("Canon", "Artist B", "Canon", "Artist A"))
    }

    @Test
    fun `doesLyricMatchMediaTrack handles car lyrics pollution, mediaId, album subtitle, and rejects mismatch`() {
        // 1. 网易云车载歌词：TITLE 为当前歌词句、ARTIST 为「歌名 - 歌手」、MEDIA_ID 匹配
        assertTrue(
            StandbyNoLyricPolicy.doesLyricMatchMediaTrack(
                mediaTitle = "It's new, the shape of your body",
                mediaArtist = "Cruel Summer - Taylor Swift",
                lyricTitle = "Cruel Summer",
                lyricArtist = "Taylor Swift",
                mediaId = "1382576173",
                lyricSongId = "1382576173",
                mediaAlbum = "Lover",
            ),
        )
        // 跨命名空间 mediaId 不等时不得误杀，继续按组合歌手串匹配成功
        assertTrue(
            StandbyNoLyricPolicy.doesLyricMatchMediaTrack(
                mediaTitle = "It's new, the shape of your body",
                mediaArtist = "Cruel Summer - Taylor Swift",
                lyricTitle = "Cruel Summer",
                lyricArtist = "Taylor Swift",
                mediaId = "1382576173",
                lyricSongId = "netease_other_key",
            ),
        )

        // 2. 无 mediaId 车载歌词：Salt Player（歌手 - 歌名）与酷狗（歌手-歌名）
        assertTrue(
            StandbyNoLyricPolicy.doesLyricMatchMediaTrack(
                mediaTitle = "教佢揸车揾戏嚟做",
                mediaArtist = "许冠杰 - 跟佢做个 FRIEND",
                lyricTitle = "跟佢做个 FRIEND",
                lyricArtist = "许冠杰",
            ),
        )
        assertTrue(
            StandbyNoLyricPolicy.doesLyricMatchMediaTrack(
                mediaTitle = "某个歌词句",
                mediaArtist = "Taylor Swift-Cruel Summer",
                lyricTitle = "Cruel Summer",
                lyricArtist = "Taylor Swift",
            ),
        )

        // 3. 仅污染标题 + 干净歌手（小米音乐形态）：时长误差 <= 5s 匹配，相差大拒绝，未确认污染拒绝
        assertTrue(
            StandbyNoLyricPolicy.doesLyricMatchMediaTrack(
                mediaTitle = "当前歌词行",
                mediaArtist = "LAUV",
                lyricTitle = "Love Somebody",
                lyricArtist = "LAUV",
                sessionPolluted = true,
                mediaDurationMs = 180_000L,
                lyricDurationMs = 184_500L,
            ),
        )
        assertFalse(
            StandbyNoLyricPolicy.doesLyricMatchMediaTrack(
                mediaTitle = "当前歌词行",
                mediaArtist = "LAUV",
                lyricTitle = "Love Somebody",
                lyricArtist = "LAUV",
                sessionPolluted = true,
                mediaDurationMs = 180_000L,
                lyricDurationMs = 195_000L,
            ),
        )
        assertFalse(
            StandbyNoLyricPolicy.doesLyricMatchMediaTrack(
                mediaTitle = "另一首歌名",
                mediaArtist = "LAUV",
                lyricTitle = "Love Somebody",
                lyricArtist = "LAUV",
                sessionPolluted = false,
                mediaDurationMs = 180_000L,
                lyricDurationMs = 180_000L,
            ),
        )

        // 4. 通知副标题「歌手 - 专辑」：TITLE=歌名, ARTIST=歌手 - 专辑, ALBUM=专辑
        assertTrue(
            StandbyNoLyricPolicy.doesLyricMatchMediaTrack(
                mediaTitle = "Fun",
                mediaArtist = "Sasha Alex Sloan - Fun",
                lyricTitle = "Fun",
                lyricArtist = "Sasha Alex Sloan",
                mediaAlbum = "Fun",
            ),
        )

        // 5. 防回归：切歌旧歌词（组合串拼不出新歌）与同名不同歌手仍严格返回 false
        assertFalse(
            StandbyNoLyricPolicy.doesLyricMatchMediaTrack(
                mediaTitle = "New Song Lyric",
                mediaArtist = "New Song - Artist B",
                lyricTitle = "Old Song",
                lyricArtist = "Artist A",
            ),
        )
        assertFalse(
            StandbyNoLyricPolicy.doesLyricMatchMediaTrack(
                mediaTitle = "Canon",
                mediaArtist = "Artist B",
                lyricTitle = "Canon",
                lyricArtist = "Artist A",
                mediaAlbum = "Album B",
            ),
        )
    }
    @Test
    fun `no body standby fallback waits for settled sources and respects untimed marker and pure music priority`() {
        assertEquals(
            StandbyNoLyricState.LOADING_OR_PENDING,
            StandbyNoLyricPolicy.evaluateNoLyricState(
                isTextMode = false,
                hasActualLyrics = false,
                pureMusicKeywordMatch = false,
                finalUnavailable = false,
                untimedMarkerWithoutBody = false,
                hasPendingThirdPartyProbe = false,
                noLyricWaitMs = StandbyNoLyricPolicy.NO_LYRIC_SAFE_WAIT_MS - 1L,
            ),
        )
        assertEquals(
            StandbyNoLyricState.CONFIRMED_NO_LYRICS,
            StandbyNoLyricPolicy.evaluateNoLyricState(
                isTextMode = false,
                hasActualLyrics = false,
                pureMusicKeywordMatch = false,
                finalUnavailable = false,
                untimedMarkerWithoutBody = false,
                hasPendingThirdPartyProbe = false,
                noLyricWaitMs = StandbyNoLyricPolicy.NO_LYRIC_SAFE_WAIT_MS,
            ),
        )
        assertEquals(
            StandbyNoLyricState.LOADING_OR_PENDING,
            StandbyNoLyricPolicy.evaluateNoLyricState(
                isTextMode = false,
                hasActualLyrics = false,
                pureMusicKeywordMatch = false,
                finalUnavailable = false,
                untimedMarkerWithoutBody = false,
                hasPendingThirdPartyProbe = true,
                noLyricWaitMs = 99_999L,
            ),
        )
        assertEquals(
            StandbyNoLyricState.LOADING_OR_PENDING,
            StandbyNoLyricPolicy.evaluateNoLyricState(
                isTextMode = false,
                hasActualLyrics = false,
                pureMusicKeywordMatch = false,
                finalUnavailable = false,
                untimedMarkerWithoutBody = true,
                hasPendingThirdPartyProbe = true,
                noLyricWaitMs = 0L,
            ),
        )
        assertEquals(
            StandbyNoLyricState.CONFIRMED_NO_LYRICS,
            StandbyNoLyricPolicy.evaluateNoLyricState(
                isTextMode = false,
                hasActualLyrics = false,
                pureMusicKeywordMatch = false,
                finalUnavailable = false,
                untimedMarkerWithoutBody = true,
                hasPendingThirdPartyProbe = false,
                noLyricWaitMs = 0L,
            ),
        )
        assertEquals(
            StandbyNoLyricState.HAS_LYRICS,
            StandbyNoLyricPolicy.evaluateNoLyricState(
                isTextMode = false,
                hasActualLyrics = true,
                pureMusicKeywordMatch = false,
                finalUnavailable = false,
                untimedMarkerWithoutBody = false,
                hasPendingThirdPartyProbe = false,
                noLyricWaitMs = 99_999L,
            ),
        )
    }

}
