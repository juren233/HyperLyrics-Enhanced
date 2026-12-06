/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings

import android.util.TypedValue
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.lyric.view.yoyo.YoYoAnimation
import com.juren233.hyperlyricsenhanced.lyric.view.yoyo.YoYoPresets
import com.juren233.hyperlyricsenhanced.lyric.view.yoyo.animateUpdate
import com.juren233.hyperlyricsenhanced.lyric.view.yoyo.scaleDurations
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island.IslandPreviewCard

internal const val LYRIC_ANIMATION_PREVIEW_TEST_TAG = "lyric_animation_preview"

/** 歌词切换动画的风格分类，按新歌词进场的效果划分，每种动画只归一类。 */
internal enum class LyricAnimationCategory(@param:StringRes val labelRes: Int, val animationIds: Set<String>?) {
    All(R.string.anim_category_all, null),
    Fade(
        R.string.anim_category_fade,
        setOf(
            "default",
            "fade_out_fade_in",
            "fade_out_up_fade_in_up",
            "fade_out_down_fade_in_down",
            "fade_out_left_fade_in_right",
            "fade_out_right_fade_in_left",
            "fade_out_left_fade_in_up",
            "fade_out_right_fade_in_up",
            "slide_out_left_fade_in_up",
            "slide_out_right_fade_in_up",
        ),
    ),
    Slide(
        R.string.anim_category_slide,
        setOf("slide_out_left_slide_in_right", "slide_out_right_slide_in_left"),
    ),
    Zoom(
        R.string.anim_category_zoom,
        setOf(
            "fade_out_left_zoom_in",
            "fade_out_right_zoom_in",
            "fade_out_left_zoom_in_right",
            "fade_out_right_zoom_in_left",
            "slide_out_left_zoom_in",
            "slide_out_left_landing",
            "slide_out_right_zoom_in",
            "slide_out_right_landing",
            "fade_out_left_landing",
            "fade_out_right_landing",
            "zoom_out_zoom_in",
        ),
    ),
    Flip(
        R.string.anim_category_flip,
        setOf("flip_out_x_flip_in_x", "flip_out_y_flip_in_y", "rotate_out_rotate_in"),
    );

    fun contains(animationId: String): Boolean = animationIds?.contains(animationId) ?: true
}

private const val PREVIEW_TEXT_SIZE_SP = 16f
private val PreviewLineHeight = 36.dp

/**
 * 歌词动画试播：胶囊里用与 SystemUI 相同的动画预设与速率切换示例歌词。
 * 点按整张预览卡重播；换选动画时自动播一次。
 */
@Composable
internal fun LyricAnimationPreview(animEnable: Boolean, animId: String, rateFactor: Float) {
    val lines = listOf(
        stringResource(R.string.sample_anim_line_1),
        stringResource(R.string.sample_anim_line_2),
        stringResource(R.string.sample_anim_line_3),
    )
    var replayCount by remember { mutableIntStateOf(0) }
    var lineIndex by remember { mutableIntStateOf(0) }
    var textView by remember { mutableStateOf<TextView?>(null) }
    // 进入页面时静止显示，之后换选或点按才播放。
    var entered by remember { mutableStateOf(false) }

    LaunchedEffect(animEnable, animId, replayCount) {
        if (!entered) {
            entered = true
            return@LaunchedEffect
        }
        val view = textView ?: return@LaunchedEffect
        lineIndex = (lineIndex + 1) % lines.size
        val next = lines[lineIndex]
        val preset = YoYoPresets.getById(animId).takeIf { animEnable }
        if (preset == null) {
            YoYoAnimation.cancelAnimation(view)
            view.text = next
        } else {
            view.animateUpdate(preset.scaleDurations(rateFactor)) { text = next }
        }
    }
    DisposableEffect(Unit) {
        onDispose { textView?.let(YoYoAnimation::cancelAnimation) }
    }

    IslandPreviewCard(
        modifier = Modifier.testTag(LYRIC_ANIMATION_PREVIEW_TEST_TAG),
        onClick = { replayCount++ },
        hint = stringResource(R.string.hint_anim_tap_to_preview),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxWidth().height(PreviewLineHeight),
            factory = { context ->
                FrameLayout(context).apply {
                    addView(
                        TextView(context).apply {
                            gravity = Gravity.CENTER
                            maxLines = 1
                            setTextColor(Color.White.toArgb())
                            setTextSize(TypedValue.COMPLEX_UNIT_SP, PREVIEW_TEXT_SIZE_SP)
                            text = lines[0]
                            textView = this
                        },
                        FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT,
                        ),
                    )
                }
            },
        )
    }
}
