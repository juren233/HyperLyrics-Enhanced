/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.island

import android.view.View
import android.view.ViewGroup
import com.juren233.hyperlyricsenhanced.lyric.view.METADATA_STATIC_CONTENT
import com.juren233.hyperlyricsenhanced.lyric.view.RichLyricLineView
import com.juren233.hyperlyricsenhanced.lyric.view.SpaceGateRichLyricLineView
import com.juren233.hyperlyricsenhanced.lyric.view.line.MarqueeSyncGroup
import com.juren233.hyperlyricsenhanced.lyric.view.line.marqueeDpPerSecToPxPerMs
import com.juren233.hyperlyricsenhanced.root.island.renderer.BaseIslandRenderer
import java.lang.ref.WeakReference
import java.util.WeakHashMap

/**
 * 左右分槽同时显示歌曲信息（`leftMode in 1..6 && rightMode in 1..6`）时的跨槽跑马灯同步协调器。
 * 同一宿主 rootView 下共享一个 [MarqueeSyncGroup]，避免歌词模式或单侧模式被误绑。
 */
internal object IslandMetadataMarqueeSync {

    private class HostGroupEntry(
        val group: MarqueeSyncGroup,
        var configSignature: String = "",
        var boundLeft: WeakReference<View>? = null,
        var boundRight: WeakReference<View>? = null,
    )

    private val hostGroups = WeakHashMap<ViewGroup, HostGroupEntry>()
    private val slotHosts = WeakHashMap<View, WeakReference<ViewGroup>>()

    fun shouldSyncCrossSlot(
        config: IslandSlotRuntimeConfig,
        interludeMinimalActive: Boolean = IslandSlotContentAssembler.isInterludeMinimalDisplayActive(config),
    ): Boolean =
        config.shouldInjectLeft &&
            config.shouldInjectRight &&
            config.leftMode in 1..6 &&
            config.rightMode in 1..6 &&
            config.metadataMarqueeEnabled &&
            !config.songInfoDisplay &&
            !interludeMinimalActive

    fun syncCrossSlotMetadataMarquee(
        rootView: ViewGroup,
        config: IslandSlotRuntimeConfig,
        restart: Boolean = false,
        leftView: View? = rootView.findViewWithTag(IslandProbeUtils.LEFT_TEST_VIEW_TAG),
        rightView: View? = rootView.findViewWithTag(IslandProbeUtils.RIGHT_TEST_VIEW_TAG),
    ): Boolean {
        synchronized(hostGroups) {
            leftView?.let { slotHosts[it] = WeakReference(rootView) }
            rightView?.let { slotHosts[it] = WeakReference(rootView) }
        }
        val eligible = shouldSyncCrossSlot(config) &&
            leftView != null &&
            rightView != null &&
            isMetadataView(leftView) &&
            isMetadataView(rightView) &&
            !BaseIslandRenderer.isSlotReservedByNextSongPreview(rootView, IslandProbeUtils.LEFT_TEST_VIEW_TAG) &&
            !BaseIslandRenderer.isSlotReservedByNextSongPreview(rootView, IslandProbeUtils.RIGHT_TEST_VIEW_TAG) &&
            !IslandSlotContentAssembler.isNextSongPreviewContent(leftView) &&
            !IslandSlotContentAssembler.isNextSongPreviewContent(rightView)

        if (!eligible) {
            clearCrossSlot(rootView, leftView, rightView)
            return false
        }

        val left = leftView
        val right = rightView
        val entry = synchronized(hostGroups) {
            hostGroups.getOrPut(rootView) { HostGroupEntry(MarqueeSyncGroup()) }
        }
        val group = entry.group
        val speedPxPerMs = marqueeDpPerSecToPxPerMs(config.metadataMarqueeSpeed.toFloat())
        val repeatCount = if (config.metadataMarqueeInfinite) -1 else 1
        val signature = buildString {
            append(config.metadataMarqueeSpeed).append('|')
            append(config.metadataMarqueeDelay).append('|')
            append(config.metadataMarqueeLoopDelay).append('|')
            append(repeatCount)
        }

        val prevLeft = entry.boundLeft?.get()
        val prevRight = entry.boundRight?.get()
        val viewsChanged = prevLeft !== left || prevRight !== right
        val configChanged = entry.configSignature != signature

        if (configChanged || viewsChanged) {
            group.configure(
                baseSpeedPxPerMs = speedPxPerMs,
                initialDelayMs = config.metadataMarqueeDelay,
                loopDelayMs = config.metadataMarqueeLoopDelay,
                repeatCount = repeatCount,
                stopAtEnd = true,
            )
            entry.configSignature = signature
        }

        if (viewsChanged) {
            prevLeft?.takeIf { it !== left && it !== right }?.let { setExternalGroup(it, null) }
            prevRight?.takeIf { it !== left && it !== right }?.let { setExternalGroup(it, null) }
            entry.boundLeft = WeakReference(left)
            entry.boundRight = WeakReference(right)
        }

        setExternalGroup(left, group)
        setExternalGroup(right, group)

        if (restart || viewsChanged || configChanged || group.phase == MarqueeSyncGroup.Phase.IDLE) {
            group.restart()
            restartMetadataMarqueeForSync(left)
            restartMetadataMarqueeForSync(right)
        }
        return true
    }

    fun onDeferredSlotContentApplied(
        slotView: View,
        config: IslandSlotRuntimeConfig,
    ): Boolean {
        val hasTrackedGroups = synchronized(hostGroups) { hostGroups.isNotEmpty() }
        if (!shouldSyncCrossSlot(config) && !hasTrackedGroups) return false
        val rootView = synchronized(hostGroups) {
            slotHosts[slotView]?.get()
        } ?: findCommonHost(slotView) ?: return false
        return syncCrossSlotMetadataMarquee(rootView, config, restart = true)
    }

    fun clearCrossSlot(
        rootView: ViewGroup,
        leftView: View? = rootView.findViewWithTag(IslandProbeUtils.LEFT_TEST_VIEW_TAG),
        rightView: View? = rootView.findViewWithTag(IslandProbeUtils.RIGHT_TEST_VIEW_TAG),
    ) {
        val removed = synchronized(hostGroups) { hostGroups.remove(rootView) }
        val prevLeft = removed?.boundLeft?.get()
        val prevRight = removed?.boundRight?.get()
        setExternalGroup(leftView, null)
        setExternalGroup(rightView, null)
        if (prevLeft != null && prevLeft !== leftView && prevLeft !== rightView) {
            setExternalGroup(prevLeft, null)
        }
        if (prevRight != null && prevRight !== leftView && prevRight !== rightView) {
            setExternalGroup(prevRight, null)
        }
    }

    fun clearAll() {
        val entries = synchronized(hostGroups) {
            slotHosts.clear()
            hostGroups.values.toList().also { hostGroups.clear() }
        }
        entries.forEach { entry ->
            entry.boundLeft?.get()?.let { setExternalGroup(it, null) }
            entry.boundRight?.get()?.let { setExternalGroup(it, null) }
        }
    }

    private fun findCommonHost(view: View): ViewGroup? {
        var parent = view.parent as? ViewGroup
        while (parent != null) {
            val left = parent.findViewWithTag<View>(IslandProbeUtils.LEFT_TEST_VIEW_TAG)
            val right = parent.findViewWithTag<View>(IslandProbeUtils.RIGHT_TEST_VIEW_TAG)
            if (left != null && right != null) return parent
            parent = parent.parent as? ViewGroup
        }
        return null
    }

    private fun isMetadataView(view: View): Boolean {
        val line = when (view) {
            is RichLyricLineView -> view.rawLine
            is SpaceGateRichLyricLineView -> view.rawLine
            else -> return false
        } ?: return false
        return line.metadata?.getBoolean(METADATA_STATIC_CONTENT) == true &&
            !line.text.isNullOrBlank()
    }

    private fun setExternalGroup(view: View?, group: MarqueeSyncGroup?) {
        when (view) {
            is RichLyricLineView -> view.setExternalMetadataMarqueeSyncGroup(group)
            is SpaceGateRichLyricLineView -> view.setExternalMetadataMarqueeSyncGroup(group)
        }
    }

    private fun restartMetadataMarqueeForSync(view: View) {
        when (view) {
            is RichLyricLineView -> view.restartMetadataMarqueeForSync()
            is SpaceGateRichLyricLineView -> view.restartMetadataMarqueeForSync()
        }
    }
}
