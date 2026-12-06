/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.common

/**
 * 「自动更新频率」的自定义值：模块自动更新和插件自动更新共用。按整数小时填，范围 1–720。
 * 下拉里预设选项排在前面，「自定义」固定排最后。
 */
object CustomUpdateInterval {
    const val MIN_HOURS = 1
    const val MAX_HOURS = 720

    fun isValid(hours: Int): Boolean = hours in MIN_HOURS..MAX_HOURS

    /** 处于自定义模式或当前值不在预设里时选末尾的「自定义」，否则选对应预设。 */
    fun selectedIndex(presets: List<Int>, hours: Int, isCustomMode: Boolean = false): Int =
        if (isCustomMode) presets.size else presets.indexOf(hours).takeIf { it >= 0 } ?: presets.size

    /** 下拉里点的是不是「自定义」那一项。 */
    fun isCustomIndex(presets: List<Int>, index: Int): Boolean = index == presets.size
}
