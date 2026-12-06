/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.common

import android.graphics.Color
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 光效色板与 SystemUI 绘制用同一份「系统蓝」常量和「莫奈取色」资源。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37])
class IslandSystemColorsTest {

    @Test
    fun monetAccent_readsTheSystemAccentResource() {
        val resources = RuntimeEnvironment.getApplication().resources
        assertEquals(android.R.color.system_accent1_200, IslandSystemColors.MONET_ACCENT_RES)
        assertEquals(
            resources.getColor(android.R.color.system_accent1_200, null),
            IslandSystemColors.monetAccent(resources, Color.MAGENTA),
        )
    }

    @Test
    fun systemBlue_isTheColorSystemUiDraws() {
        assertEquals(0xFF5B8CFF.toInt(), IslandSystemColors.PROGRESS_BLUE)
    }

    @Test
    fun glowDrawingAndSwatches_takeBothColorsFromTheSharedSource() {
        fun source(path: String): String {
            val relative = "src/main/java/com/juren233/hyperlyricsenhanced/$path"
            return (File(relative).takeIf(File::isFile) ?: File("app/$relative")).readText()
        }
        val controller = source("root/island/IslandProgressGlowController.kt")
        val hooker = source("root/island/IslandProgressGlowHooker.kt")
        val textStyle = source("root/utils/LyricStyleHelper.kt")
        val swatches = source("ui/page/hooksettings/island/HyperIslandVisuals.kt")
        val preview = source("ui/page/hooksettings/lyrics/display/LyricDisplayPreview.kt")

        listOf(controller, hooker, swatches).forEach { assertTrue("IslandSystemColors.PROGRESS_BLUE" in it) }
        listOf(controller, textStyle, swatches).forEach { assertTrue("IslandSystemColors.monetAccent(" in it) }
        assertTrue("systemMonetAccent(" in preview)
        listOf(controller, hooker, textStyle, swatches, preview).forEach {
            assertFalse("系统蓝不能再各写各的", Regex("0xFF(5B8CFF|3482FF)", RegexOption.IGNORE_CASE).containsMatchIn(it))
            assertFalse("莫奈取色资源只在共享处引用", "system_accent1_200" in it)
        }
    }
}
