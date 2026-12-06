/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings

import com.juren233.hyperlyricsenhanced.lyric.view.yoyo.YoYoPresets
import org.junit.Assert.assertEquals
import org.junit.Test

class LyricAnimationCategoryTest {
    private val styles = LyricAnimationCategory.entries - LyricAnimationCategory.All

    @Test
    fun everyAnimation_belongsToExactlyOneStyle() {
        YoYoPresets.registry.keys.forEach { id ->
            assertEquals(id, 1, styles.count { it.contains(id) })
        }
        // 分类名单里不能有已经不存在的动画。
        assertEquals(YoYoPresets.registry.keys, styles.flatMap { it.animationIds.orEmpty() }.toSet())
    }

    @Test
    fun styleSizes_followTheEntranceEffectGrouping() {
        assertEquals(
            listOf(10, 2, 11, 3),
            styles.map { style -> YoYoPresets.registry.keys.count(style::contains) },
        )
        assertEquals(26, YoYoPresets.registry.keys.count(LyricAnimationCategory.All::contains))
    }
}
