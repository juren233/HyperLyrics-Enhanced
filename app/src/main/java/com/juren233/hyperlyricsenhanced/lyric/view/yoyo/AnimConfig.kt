package com.juren233.hyperlyricsenhanced.lyric.view.yoyo

import android.view.animation.Interpolator
import com.daimajia.androidanimations.library.BaseViewAnimator
import com.daimajia.androidanimations.library.Techniques
import com.juren233.hyperlyricsenhanced.lyric.view.yoyo.anim.MyTechniques

/**
 * 动画配置参数类
 *
 * @property technique 动画效果
 * @property duration 动画时长
 * @property interpolator 插值器
 */
data class AnimConfig(
    val technique: BaseViewAnimator,
    val duration: Long,
    val interpolator: Interpolator
) {

    constructor(tech: Techniques, duration: Long, interpolator: Interpolator) : this(
        tech.animator,
        duration,
        interpolator
    )

    constructor(
        tech: MyTechniques,
        duration: Long,
        interpolator: Interpolator
    ) : this(tech.getAnimator(), duration, interpolator)
}

/** 按动画速率缩放出场与入场时长；SystemUI 换句与设置页试播共用。 */
internal fun Pair<AnimConfig, AnimConfig>.scaleDurations(factor: Float): Pair<AnimConfig, AnimConfig> {
    fun scale(config: AnimConfig) = AnimConfig(
        technique = config.technique,
        duration = (config.duration * factor).toLong().coerceAtLeast(1L),
        interpolator = config.interpolator
    )
    return scale(first) to scale(second)
}
