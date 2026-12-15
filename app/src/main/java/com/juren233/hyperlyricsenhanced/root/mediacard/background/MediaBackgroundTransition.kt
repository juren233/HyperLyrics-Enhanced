/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.root.mediacard.background

import android.graphics.drawable.Drawable
import android.graphics.drawable.TransitionDrawable

/**
 * 媒体通知卡片与超级岛展开态共用的切歌背景过渡参数与构造器。
 *
 * 满铺不透明背景切歌时必须关闭 [TransitionDrawable.isCrossFadeEnabled]：
 * 旧背景保持 100% 不透明垫底、新背景从 0→255 线性叠画，在 Porter-Duff SRC_OVER 下
 * 颜色严格等价于 `(1 - t) * prev + t * next` 且总不透明度恒为 1.0；
 * 若启用 cross-fade，两层同时按 `1 - t` 与 `t` 叠画会在中点跌至 0.75，
 * 当底层容器透明（如与 HyperIsland 共存）时会明显闪现 25% 透底。
 */
internal object MediaBackgroundTransition {
    const val DURATION_MS = 333
    const val COMMIT_DELAY_MS = 350L

    fun create(previous: Drawable, next: Drawable): TransitionDrawable {
        val base = unwrapBase(previous)
        return TransitionDrawable(arrayOf(base, next)).apply {
            isCrossFadeEnabled = false
        }
    }

    private fun unwrapBase(drawable: Drawable): Drawable {
        var current = drawable
        while (current is TransitionDrawable && current.numberOfLayers >= 2) {
            current = current.getDrawable(current.numberOfLayers - 1)
        }
        return current
    }
}
