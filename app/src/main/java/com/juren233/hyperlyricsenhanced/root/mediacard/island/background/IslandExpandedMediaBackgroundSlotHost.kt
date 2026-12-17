/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.mediacard.island.background

import android.graphics.Outline
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.ImageView
import com.juren233.hyperlyricsenhanced.root.mediacard.background.MediaFlowOverlayLayout
import java.util.Collections
import java.util.WeakHashMap

/**
 * 超级岛展开态媒体卡片内层自定义背景槽位适配器。
 *
 * 在各 holder（真卡 `holder` 与过渡/下拉卡 `dummyHolder`）的 `player` 内紧邻原 `mediaBgView`
 * 插入专属 `ImageView`，保留已暂停且透明的原 `MusicBgView` 以避免约束断裂或类型转换异常。
 */
internal object IslandExpandedMediaBackgroundSlotHost {
    internal const val CUSTOM_BACKGROUND_VIEW_TAG =
        "hyperlyricsenhanced.island_expanded_media_custom_background"
    private const val SYSTEMUI_PACKAGE = "com.android.systemui"
    private const val MEDIA_CONTROL_BG_RADIUS_DIMEN = "media_control_bg_radius"

    private val slots = Collections.synchronizedMap(WeakHashMap<View, SlotEntry>())

    fun ensureSlot(player: ViewGroup, anchor: View): ImageView? {
        val parent = anchor.parent as? ViewGroup ?: return null
        val anchorIndex = parent.indexOfChild(anchor)
        if (anchorIndex < 0) return null

        synchronized(slots) {
            val existing = slots[anchor]
            if (existing != null) {
                if (existing.imageView.parent === parent) {
                    configureCommonProperties(existing.imageView)
                    return existing.imageView
                }
                slots.remove(anchor)
                cleanupEntry(existing)
            }

            val trackedViews = slots.values.mapTo(HashSet()) { it.imageView }
            for (index in parent.childCount - 1 downTo 0) {
                val child = parent.getChildAt(index)
                if (child.tag == CUSTOM_BACKGROUND_VIEW_TAG && child !in trackedViews) {
                    cleanDetachedView(child)
                    parent.removeViewAt(index)
                }
            }

            val layoutParams = createFillLayoutParams(anchor)
            val outlineProvider = resolveOutlineProvider(anchor)
            val imageView = ImageView(anchor.context).apply {
                tag = CUSTOM_BACKGROUND_VIEW_TAG
                configureCommonProperties(this)
                this.outlineProvider = outlineProvider
                clipToOutline = true
                visibility = View.INVISIBLE
            }
            val layoutListener = View.OnLayoutChangeListener { view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
                val newWidth = right - left
                val newHeight = bottom - top
                val oldWidth = oldRight - oldLeft
                val oldHeight = oldBottom - oldTop
                if (newWidth != oldWidth || newHeight != oldHeight) {
                    view.invalidateOutline()
                    if (newWidth > 0 && newHeight > 0) {
                        view.invalidate()
                        val callback = synchronized(slots) { slots[anchor]?.onSizeChanged }
                        callback?.invoke()
                    }
                }
            }
            imageView.addOnLayoutChangeListener(layoutListener)
            val insertIndex = (anchorIndex + 1).coerceAtMost(parent.childCount)
            parent.addView(imageView, insertIndex, layoutParams)
            slots[anchor] = SlotEntry(imageView, layoutListener)
            return imageView
        }
    }

    fun findSlot(anchor: View): ImageView? = synchronized(slots) {
        slots[anchor]?.imageView
    }

    fun setOnSizeChanged(imageView: ImageView, callback: (() -> Unit)?) {
        synchronized(slots) {
            slots.values.firstOrNull { it.imageView === imageView }?.onSizeChanged = callback
        }
    }

    fun prepareSlot(imageView: ImageView) {
        configureCommonProperties(imageView)
        if (imageView.visibility != View.VISIBLE) {
            imageView.visibility = View.VISIBLE
        }
    }

    fun releaseSlot(imageView: ImageView) {
        val removed = synchronized(slots) {
            val iterator = slots.entries.iterator()
            var found: SlotEntry? = null
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (entry.value.imageView === imageView) {
                    found = entry.value
                    iterator.remove()
                    break
                }
            }
            found
        }
        if (removed != null) {
            cleanupEntry(removed)
        } else {
            cleanDetachedView(imageView)
            (imageView.parent as? ViewGroup)?.removeView(imageView)
        }
    }

    fun releaseAll() {
        val snapshot = synchronized(slots) {
            slots.values.toList().also { slots.clear() }
        }
        snapshot.forEach(::cleanupEntry)
    }

    private fun configureCommonProperties(imageView: ImageView) {
        imageView.isClickable = false
        imageView.isFocusable = false
        imageView.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        imageView.setPadding(0, 0, 0, 0)
        imageView.scaleType = ImageView.ScaleType.FIT_XY
        imageView.clipToOutline = true
    }

    private fun createFillLayoutParams(anchor: View): ViewGroup.LayoutParams {
        val source = anchor.layoutParams
        if (source != null) {
            MediaFlowOverlayLayout.createConstraintFill(source)?.let { return it }
            MediaFlowOverlayLayout.copyForOverlay(source)?.let { copied ->
                copied.width = ViewGroup.LayoutParams.MATCH_PARENT
                copied.height = ViewGroup.LayoutParams.MATCH_PARENT
                if (copied is ViewGroup.MarginLayoutParams) {
                    copied.setMargins(0, 0, 0, 0)
                }
                return copied
            }
        }
        return ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
    }

    private fun resolveOutlineProvider(anchor: View): ViewOutlineProvider {
        val resources = anchor.resources
        val radiusId = resources.getIdentifier(
            MEDIA_CONTROL_BG_RADIUS_DIMEN,
            "dimen",
            SYSTEMUI_PACKAGE
        )
        val radiusPx = if (radiusId != 0) {
            runCatching { resources.getDimension(radiusId) }.getOrDefault(0f)
        } else {
            0f
        }
        if (radiusPx > 0f) {
            return RoundedRectOutlineProvider(radiusPx)
        }
        return anchor.outlineProvider ?: ViewOutlineProvider.BACKGROUND
    }

    private fun cleanupEntry(entry: SlotEntry) {
        entry.onSizeChanged = null
        entry.imageView.removeOnLayoutChangeListener(entry.layoutListener)
        cleanDetachedView(entry.imageView)
        (entry.imageView.parent as? ViewGroup)?.removeView(entry.imageView)
    }

    private fun cleanDetachedView(view: View) {
        view.animate().cancel()
        if (view is ImageView) {
            view.setImageDrawable(null)
        }
        view.scaleX = 1f
        view.scaleY = 1f
        view.visibility = View.INVISIBLE
    }

    private class RoundedRectOutlineProvider(
        private val radiusPx: Float
    ) : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            if (view.width <= 0 || view.height <= 0) return
            outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
        }
    }

    private class SlotEntry(
        val imageView: ImageView,
        val layoutListener: View.OnLayoutChangeListener,
        var onSizeChanged: (() -> Unit)? = null
    )
}
