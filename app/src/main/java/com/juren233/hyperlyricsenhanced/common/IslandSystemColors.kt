/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.common

import android.content.res.Resources

/** 超级岛光效与文字取色里的系统色；SystemUI 绘制与设置页示意图都从这里取。 */
object IslandSystemColors {
    /** 边缘光效进度条的「系统蓝色」。 */
    const val PROGRESS_BLUE = 0xFF5B8CFF.toInt()

    /** 「莫奈取色」实际使用的系统强调色（随壁纸取色）。 */
    val MONET_ACCENT_RES: Int = android.R.color.system_accent1_200

    /** 按 [resources] 解析「莫奈取色」的颜色；读不到时返回 [fallback]。 */
    fun monetAccent(resources: Resources, fallback: Int): Int = runCatching {
        resources.getColor(MONET_ACCENT_RES, null)
    }.getOrDefault(fallback)
}
