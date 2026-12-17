/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.island.renderer

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.media.MediaDescription
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Looper
import android.widget.FrameLayout
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.media.MediaMetadataHelper
import com.juren233.hyperlyricsenhanced.common.media.NextTrackMetadataCache
import com.juren233.hyperlyricsenhanced.lyric.model.RichLyricLine
import com.juren233.hyperlyricsenhanced.lyric.model.Song
import com.juren233.hyperlyricsenhanced.lyric.view.InterludeTracker
import com.juren233.hyperlyricsenhanced.lyric.view.LyricLineAssembler
import com.juren233.hyperlyricsenhanced.lyric.view.RichLyricLineView
import com.juren233.hyperlyricsenhanced.lyric.view.SpaceGateRichLyricLineView
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
import com.juren233.hyperlyricsenhanced.provider.OfficialProviderNextTrackFrame
import com.juren233.hyperlyricsenhanced.root.LyriconDataBridge
import com.juren233.hyperlyricsenhanced.root.island.IslandHostFacade
import com.juren233.hyperlyricsenhanced.root.island.IslandMinimalCoverTransition
import com.juren233.hyperlyricsenhanced.root.island.IslandProbeUtils
import com.juren233.hyperlyricsenhanced.root.island.IslandRuntimePreferenceOverrides
import com.juren233.hyperlyricsenhanced.root.island.IslandSlotContentAssembler
import com.juren233.hyperlyricsenhanced.root.island.IslandSlotRuntimeConfig
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.lang.reflect.Proxy
import java.time.Duration
import java.util.WeakHashMap

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [37])
class BaseIslandRendererNextSongPreviewTest {

    private val testPlayerPackage = OfficialProviderCatalog.SALT_PLAYER_PACKAGE_NAME
    private lateinit var activity: Activity
    private lateinit var mediaSession: MediaSession
    private lateinit var hostRoot: FrameLayout
    private lateinit var leftView: SpaceGateRichLyricLineView
    private lateinit var rightView: SpaceGateRichLyricLineView

    @Before
    fun setUp() {
        ShadowChoreographer.setPaused(true)
        ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))

        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        mediaSession = MediaSession(activity, "preview-test").apply {
            isActive = true
        }
        shadowOf(mediaSession.controller).setPackageName(testPlayerPackage)
        val manager = activity.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        shadowOf(manager).addController(mediaSession.controller)

        leftView = SpaceGateRichLyricLineView(activity).apply {
            tag = IslandProbeUtils.LEFT_TEST_VIEW_TAG
        }
        rightView = SpaceGateRichLyricLineView(activity).apply {
            tag = IslandProbeUtils.RIGHT_TEST_VIEW_TAG
        }
        leftView.setSpaceGateConfig(isRightSide = false, sibling = rightView)
        rightView.setSpaceGateConfig(isRightSide = true, sibling = leftView)

        hostRoot = FrameLayout(activity).apply {
            addView(leftView, FrameLayout.LayoutParams(400, FrameLayout.LayoutParams.WRAP_CONTENT))
            addView(rightView, FrameLayout.LayoutParams(400, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
        activity.setContentView(hostRoot)
        idle(50)
    }

    @After
    fun tearDown() {
        BaseIslandRenderer.clearAllViews()
        IslandSlotContentAssembler.invalidate()
        IslandMinimalCoverTransition.cancel()
        IslandRuntimePreferenceOverrides.clear()
        LyriconDataBridge.clearState()
        MediaMetadataHelper.clearArtworkResolution()
        NextTrackMetadataCache.clearPlayers(setOf(testPlayerPackage))
        mediaSession.release()
    }

    private fun idle(ms: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
    }

    private fun preferences(
        lyricMode: Int = RootConstants.HOOK_LYRIC_MODE_FULL_ISLAND,
        previewStyle: Int = RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_HALF,
        interludeMinimalDisplay: Boolean = true,
        showAlbum: Boolean = false,
        relativeProgress: Boolean = true,
        relativeHighlight: Boolean = true,
    ): SharedPreferences {
        val values = mapOf<String, Any>(
            RootConstants.KEY_HOOK_ENABLE_HYPER_ISLAND to true,
            RootConstants.KEY_HOOK_LYRIC_MODE to lyricMode,
            RootConstants.KEY_HOOK_ISLAND_CONTENT_LEFT to 7,
            RootConstants.KEY_HOOK_ISLAND_CONTENT_RIGHT to 7,
            RootConstants.KEY_HOOK_ISLAND_NEXT_SONG_PREVIEW_STYLE to previewStyle,
            RootConstants.KEY_HOOK_ISLAND_NEXT_SONG_PREVIEW_POSITION to RootConstants.ISLAND_NEXT_SONG_PREVIEW_POSITION_RIGHT,
            RootConstants.KEY_HOOK_ISLAND_NEXT_SONG_DURATION to 5,
            RootConstants.KEY_HOOK_ISLAND_INTERLUDE_MINIMAL_DISPLAY to interludeMinimalDisplay,
            RootConstants.KEY_HOOK_ISLAND_INTERLUDE_MINIMAL_RIGHT to RootConstants.ISLAND_INTERLUDE_MINIMAL_RIGHT_DOTS,
            RootConstants.KEY_HOOK_ISLAND_LEFT_ALBUM to showAlbum,
            RootConstants.KEY_HOOK_ANIM_ENABLE to false,
            RootConstants.KEY_HOOK_NEXT_LYRIC_LINE to false,
            RootConstants.KEY_HOOK_SYLLABLE_RELATIVE to relativeProgress,
            RootConstants.KEY_HOOK_SYLLABLE_HIGHLIGHT to relativeHighlight,
        )
        return Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getAll" -> values
                "contains" -> values.containsKey(args!![0])
                "getInt" -> (values[args!![0] as String] as? Int) ?: args[1]
                "getBoolean" -> (values[args!![0] as String] as? Boolean) ?: args[1]
                "getLong" -> (values[args!![0] as String] as? Long) ?: args[1]
                "getFloat" -> (values[args!![0] as String] as? Float) ?: args[1]
                "getString" -> (values[args!![0] as String] as? String) ?: args[1]
                "getStringSet" -> args!![1]
                else -> null
            }
        } as SharedPreferences
    }

    private fun publishSessionTracks(currentTitle: String, nextTitle: String, durationMs: Long) {
        val metadata = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, currentTitle)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, "Current Artist")
            .putLong(MediaMetadata.METADATA_KEY_DURATION, durationMs)
            .build()
        val playbackState = PlaybackState.Builder()
            .setState(PlaybackState.STATE_PLAYING, 0L, 1f)
            .setActiveQueueItemId(1L)
            .build()
        mediaSession.setMetadata(metadata)
        mediaSession.setQueue(
            listOf(
                MediaSession.QueueItem(
                    MediaDescription.Builder()
                        .setMediaId("current")
                        .setTitle(currentTitle)
                        .setSubtitle("Current Artist")
                        .build(),
                    1L,
                ),
                MediaSession.QueueItem(
                    MediaDescription.Builder()
                        .setMediaId("next")
                        .setTitle(nextTitle)
                        .setSubtitle("Next Artist")
                        .build(),
                    2L,
                ),
            ),
        )
        mediaSession.setPlaybackState(playbackState)
        val controllerShadow = shadowOf(mediaSession.controller)
        controllerShadow.setPackageName(testPlayerPackage)
        controllerShadow.setMetadata(metadata)
        controllerShadow.setPlaybackState(playbackState)
        controllerShadow.executeOnMetadataChanged(metadata)
        controllerShadow.executeOnPlaybackStateChanged(playbackState)
        NextTrackMetadataCache.accept(
            providerPackageName = OfficialProviderCatalog.CORE_PACKAGE_NAME,
            playerPackageName = testPlayerPackage,
            frame = OfficialProviderNextTrackFrame(
                clear = false,
                currentId = currentTitle,
                currentTitle = currentTitle,
                currentArtist = "Current Artist",
                nextId = nextTitle,
                nextTitle = nextTitle,
                nextArtist = "Next Artist",
                nextAlbum = "",
                nextDurationMs = durationMs,
            ),
        )
        MediaMetadataHelper.clearArtworkResolution()
        idle(1)
    }

    private fun song(id: String, name: String, firstBeginMs: Long, durationMs: Long) = Song(
        id = id,
        name = name,
        artist = "Artist",
        duration = durationMs,
        lyrics = listOf(
            RichLyricLine(begin = firstBeginMs, end = firstBeginMs + 4_000L, text = "$name first line"),
        ),
    )

    private fun enterEndOfSongPreview(prefs: SharedPreferences, config: IslandSlotRuntimeConfig) {
        val pkg = testPlayerPackage
        LyriconDataBridge.updateLyricPackage(pkg)
        publishSessionTracks(currentTitle = "Song A", nextTitle = "Song B", durationMs = 60_000L)
        LyriconDataBridge.updateSong(song(id = "a", name = "Song A", firstBeginMs = 1_000L, durationMs = 60_000L))
        LyriconDataBridge.updatePosition(57_000L)
        assertEquals(null, LyriconDataBridge.currentInterludeType)

        IslandHostFacade.applyHostSettings(hostRoot, prefs)
        assertTrue(BaseIslandRenderer.updateLyricContentForView(hostRoot, prefs, config))
        assertTrue(BaseIslandRenderer.isSlotReservedByNextSongPreview(hostRoot, IslandProbeUtils.RIGHT_TEST_VIEW_TAG))
        assertTrue(IslandSlotContentAssembler.isNextSongPreviewContent(rightView))
        assertEquals("Song B - Next Artist", rightView.line?.text)
    }

    @Test
    fun `switching to a song with seven-second intro during preview immediately releases preview and syncs icons`() {
        val prefs = preferences()
        val config = IslandSlotRuntimeConfig.from(prefs)
        enterEndOfSongPreview(prefs, config)

        // 切换到新歌：前奏 >= 7s，InterludeTracker 判定 INTRO，触发极简显示。
        publishSessionTracks(currentTitle = "Song B", nextTitle = "Song C", durationMs = 120_000L)
        LyriconDataBridge.updateSong(song(id = "b", name = "Song B", firstBeginMs = 10_000L, durationMs = 120_000L))
        LyriconDataBridge.updatePosition(0L)
        assertEquals(InterludeTracker.Type.INTRO, LyriconDataBridge.currentInterludeType)

        val changed = BaseIslandRenderer.updateLyricContentForView(hostRoot, prefs, config)
        assertTrue(changed)
        assertFalse("切歌前奏进入极简时必须立即解除槽位预览归属", IslandSlotContentAssembler.isNextSongPreviewContent(rightView))
        assertFalse("nextSongPreviewActive 必须同时清除", BaseIslandRenderer.isSlotReservedByNextSongPreview(hostRoot, IslandProbeUtils.RIGHT_TEST_VIEW_TAG))
        assertEquals("右槽必须立即写回前奏指示器", "•••", rightView.line?.text)
        assertEquals("左槽必须写回极简空行", "", leftView.line?.text)
        assertTrue("预览释放同帧必须同步图标显隐并启动极简封面等待", IslandMinimalCoverTransition.entryPending)
    }

    @Test
    fun `debounce refresh clearing preview state still releases slot markers on intro arrival`() {
        val prefs = preferences(previewStyle = RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_FULL)
        val config = IslandSlotRuntimeConfig.from(prefs)
        val pkg = testPlayerPackage
        LyriconDataBridge.updateLyricPackage(pkg)
        publishSessionTracks(currentTitle = "Song A", nextTitle = "Song B", durationMs = 60_000L)
        LyriconDataBridge.updateSong(song(id = "a", name = "Song A", firstBeginMs = 1_000L, durationMs = 60_000L))
        LyriconDataBridge.updatePosition(57_000L)
        IslandHostFacade.applyHostSettings(hostRoot, prefs)

        assertTrue(BaseIslandRenderer.updateLyricContentForView(hostRoot, prefs, config))
        assertTrue(IslandSlotContentAssembler.isNextSongPreviewContent(leftView))
        assertTrue(IslandSlotContentAssembler.isNextSongPreviewContent(rightView))

        // 模拟 refreshActiveIsland() 32ms 防抖触发后清掉了 nextSongPreviewActive，但槽位标记仍在。
        val activeField = BaseIslandRenderer::class.java.getDeclaredField("nextSongPreviewActive").apply {
            isAccessible = true
        }
        @Suppress("UNCHECKED_CAST")
        (activeField.get(BaseIslandRenderer) as WeakHashMap<*, *>).clear()

        publishSessionTracks(currentTitle = "Song B", nextTitle = "Song C", durationMs = 120_000L)
        LyriconDataBridge.updateSong(song(id = "b", name = "Song B", firstBeginMs = 9_000L, durationMs = 120_000L))
        LyriconDataBridge.updatePosition(0L)
        assertEquals(InterludeTracker.Type.INTRO, LyriconDataBridge.currentInterludeType)

        val restored = BaseIslandRenderer.updateEndOfSongPreview(hostRoot, pkg, prefs, config, 0L)
        assertTrue(restored)
        assertFalse(IslandSlotContentAssembler.isNextSongPreviewContent(leftView))
        assertFalse(IslandSlotContentAssembler.isNextSongPreviewContent(rightView))
        assertEquals("•••", rightView.line?.text)
        assertEquals("", leftView.line?.text)
        assertTrue(IslandMinimalCoverTransition.entryPending)
    }

    @Test
    fun `single song repeat jumping back to zero releases preview and syncs icons on position update`() {
        val prefs = preferences()
        val config = IslandSlotRuntimeConfig.from(prefs)
        val pkg = testPlayerPackage
        LyriconDataBridge.updateLyricPackage(pkg)
        publishSessionTracks(currentTitle = "Loop Song", nextTitle = "Loop Song", durationMs = 60_000L)
        LyriconDataBridge.updateSong(song(id = "loop", name = "Loop Song", firstBeginMs = 8_000L, durationMs = 60_000L))
        LyriconDataBridge.updatePosition(57_000L)
        IslandHostFacade.applyHostSettings(hostRoot, prefs)

        assertTrue(BaseIslandRenderer.updateLyricContentForView(hostRoot, prefs, config))
        assertTrue(IslandSlotContentAssembler.isNextSongPreviewContent(rightView))

        // 单曲循环位置跳回 0（不经 onTrackTransition/updateSong），直接进入 ≥7s 前奏极简显示。
        LyriconDataBridge.updatePosition(0L)
        assertEquals(InterludeTracker.Type.INTRO, LyriconDataBridge.currentInterludeType)

        val released = BaseIslandRenderer.updateEndOfSongPreview(hostRoot, pkg, prefs, config, 0L)
        assertTrue(released)
        assertFalse(IslandSlotContentAssembler.isNextSongPreviewContent(rightView))
        assertFalse(BaseIslandRenderer.isSlotReservedByNextSongPreview(hostRoot, IslandProbeUtils.RIGHT_TEST_VIEW_TAG))
        assertEquals("•••", rightView.line?.text)
        assertTrue(IslandMinimalCoverTransition.entryPending)
    }

    @Test
    fun `minimal display continues suppressing starting a new preview`() {
        val prefs = preferences()
        val config = IslandSlotRuntimeConfig.from(prefs)
        val pkg = testPlayerPackage
        LyriconDataBridge.updateLyricPackage(pkg)
        publishSessionTracks(currentTitle = "Short Intro Track", nextTitle = "Next Track", durationMs = 10_000L)
        // 前奏 >= 7s 且时长仅 10s，position=6_000 同时落在前奏窗口和 5s 预览窗口内：极简生效期间不得新开预览。
        LyriconDataBridge.updateSong(song(id = "short", name = "Short Intro Track", firstBeginMs = 8_000L, durationMs = 10_000L))
        LyriconDataBridge.updatePosition(6_000L)
        assertEquals(InterludeTracker.Type.INTRO, LyriconDataBridge.currentInterludeType)

        assertFalse(BaseIslandRenderer.updateEndOfSongPreview(hostRoot, pkg, prefs, config, 6_000L))
        assertFalse(IslandSlotContentAssembler.hasAnyNextSongPreviewContent())
        assertFalse(BaseIslandRenderer.isSlotReservedByNextSongPreview(hostRoot, IslandProbeUtils.RIGHT_TEST_VIEW_TAG))
    }

    @Test
    fun `clearAllViews clears active preview state and slot preview markers`() {
        val prefs = preferences()
        val config = IslandSlotRuntimeConfig.from(prefs)
        enterEndOfSongPreview(prefs, config)

        BaseIslandRenderer.clearAllViews()

        assertFalse(BaseIslandRenderer.isSlotReservedByNextSongPreview(hostRoot, IslandProbeUtils.RIGHT_TEST_VIEW_TAG))
        assertFalse(IslandSlotContentAssembler.hasAnyNextSongPreviewContent())
    }

    @Test
    fun `two-line song info and next song preview stay plain text in both rich line views`() {
        val metadataLine = IslandSlotContentAssembler.buildMetadataLine(
            mode = 5,
            songName = "Song Title",
            artistName = "Very Long Artist Name For Marquee",
            albumName = "Album",
        )!!
        val previewLine = IslandSlotContentAssembler.buildHalfNextSongPreviewLine(
            title = "Next Song Title",
            artist = "Next Artist Name",
            label = "下一首",
            weight = RootConstants.ISLAND_NEXT_SONG_PREVIEW_WEIGHT_TOP,
        )

        val spaceGateView = SpaceGateRichLyricLineView(
            activity,
            enableRelativeProgress = true,
            enableRelativeProgressHighlight = true,
        ).apply {
            setSecondaryTextUnitProgress(true)
        }
        val classicView = RichLyricLineView(
            activity,
            enableRelativeProgress = true,
            enableRelativeProgressHighlight = true,
        ).apply {
            setSecondaryTextUnitProgress(true)
        }

        for (line in listOf(metadataLine, previewLine)) {
            spaceGateView.line = line
            spaceGateView.setPosition(200L)
            assertTrue(spaceGateView.main.isPlainText)
            assertTrue(spaceGateView.secondary.isPlainText)
            assertFalse(spaceGateView.secondary.isWordSync)
            assertTrue(spaceGateView.secondary.model.words.isEmpty())
            assertFalse(spaceGateView.secondary.needsFrequentPositionUpdates)
            assertTrue(spaceGateView.secondary.activeRenderer === spaceGateView.secondary.scrollRenderer)

            classicView.line = line
            classicView.setPosition(200L)
            assertTrue(classicView.main.isPlainText)
            assertTrue(classicView.secondary.isPlainText)
            assertFalse(classicView.secondary.isWordSync)
            assertTrue(classicView.secondary.model.words.isEmpty())
            assertFalse(classicView.secondary.needsFrequentPositionUpdates)
        }

        val secondary = LyricLineAssembler(
            enableRelativeProgress = true,
            enableRelativeHighlight = true,
            secondaryTextUnitProgress = true,
        ).buildSecondary(metadataLine)
        assertTrue(secondary.line.words.isNullOrEmpty())
        assertFalse(secondary.isScrollOnly)
    }
}
