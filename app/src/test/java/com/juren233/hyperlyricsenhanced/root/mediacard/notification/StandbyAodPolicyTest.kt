/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.lyric.AppleLyricsBlurPolicy
import com.juren233.hyperlyricsenhanced.ui.component.preference.formatLyricsBlurRangeText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StandbyAodPolicyTest {

    @Test
    fun `portrait container swaps dimensions and rotates 90 degrees clockwise`() {
        val geometry = StandbyAodPolicy.resolveCanvasGeometry(
            containerWidth = 1080,
            containerHeight = 2400,
        )
        assertEquals(2400, geometry.canvasWidth)
        assertEquals(1080, geometry.canvasHeight)
        assertEquals(90f, geometry.rotationDegrees, 0.001f)
        assertEquals(1200f, geometry.pivotX, 0.001f)
        assertEquals(540f, geometry.pivotY, 0.001f)

        // 逆时针横持 90° 后：手机听筒（竖屏 y=0）在左，充电口（竖屏 y=2400）在右，手机右边（竖屏 x=1080）在上。
        val topLeft = StandbyAodPolicy.mapCanvasPointToContainer(geometry, 0f, 0f)
        assertEquals(1080f, topLeft.x, 0.05f)
        assertEquals(0f, topLeft.y, 0.05f)

        val bottomLeft = StandbyAodPolicy.mapCanvasPointToContainer(geometry, 0f, 1080f)
        assertEquals(0f, bottomLeft.x, 0.05f)
        assertEquals(0f, bottomLeft.y, 0.05f)

        val topRight = StandbyAodPolicy.mapCanvasPointToContainer(geometry, 2400f, 0f)
        assertEquals(1080f, topRight.x, 0.05f)
        assertEquals(2400f, topRight.y, 0.05f)

        val bottomRight = StandbyAodPolicy.mapCanvasPointToContainer(geometry, 2400f, 1080f)
        assertEquals(0f, bottomRight.x, 0.05f)
        assertEquals(2400f, bottomRight.y, 0.05f)

        val center = StandbyAodPolicy.mapCanvasPointToContainer(geometry, 1200f, 540f)
        assertEquals(540f, center.x, 0.05f)
        assertEquals(1200f, center.y, 0.05f)
    }

    @Test
    fun `landscape container keeps dimensions without extra rotation`() {
        val geometry = StandbyAodPolicy.resolveCanvasGeometry(
            containerWidth = 2400,
            containerHeight = 1080,
        )
        assertEquals(2400, geometry.canvasWidth)
        assertEquals(1080, geometry.canvasHeight)
        assertEquals(0f, geometry.rotationDegrees, 0.001f)
    }

    @Test
    fun `progressive blur and alpha degrade monotonically by distance`() {
        val style = AodTextStyleConfig(
            mainTextSize = 18,
            backingTextSize = 15,
            translationTextSize = 14,
            showNextLyric = false,
            nextLyricStyle = RootConstants.DEFAULT_HOOK_AOD_NEXT_LYRIC_STYLE,
            duetLyrics = false,
            centerNonDuetSong = false,
            centerGroupVocals = false,
            pauseStyle = RootConstants.DEFAULT_HOOK_AOD_PAUSE_STYLE,
            translationDisplayMode = RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_OFF,
            translationFallback = false,
            swapTranslation = false,
            nextSongPreview = false,
            nextSongPreviewPosition = RootConstants.DEFAULT_HOOK_AOD_NEXT_SONG_PREVIEW_POSITION,
        )
        val density = 3f
        val v0 = StandbyAodPolicy.visualForDistance(0, style, density)
        val v1 = StandbyAodPolicy.visualForDistance(1, style, density)
        val v2 = StandbyAodPolicy.visualForDistance(2, style, density)
        val v3 = StandbyAodPolicy.visualForDistance(3, style, density)
        val v5 = StandbyAodPolicy.visualForDistance(5, style, density)

        assertEquals(1.0f, v0.alpha, 0.001f)
        assertEquals(0, v0.blurRadiusPx)
        assertEquals(0.55f, v1.alpha, 0.001f)
        assertEquals(0.38f, v2.alpha, 0.001f)
        assertEquals(0.24f, v3.alpha, 0.001f)
        assertEquals(v3.alpha, v5.alpha, 0.001f)
        assertTrue(v1.alpha < v0.alpha && v1.blurRadiusPx > v0.blurRadiusPx)
        assertTrue(v2.alpha < v1.alpha && v2.blurRadiusPx >= v1.blurRadiusPx)
        assertTrue(v3.alpha < v2.alpha && v3.blurRadiusPx >= v2.blurRadiusPx)
        assertEquals(
            AppleLyricsBlurPolicy.blurRadiusPx(
                mode = AppleLyricsBlurPolicy.NATIVE,
                rowDistance = 2,
                minRadius = style.standbyNativeBlurMinRadiusDp,
                maxRadius = style.standbyNativeBlurMaxRadiusDp,
                density = density,
            ),
            v2.blurRadiusPx,
        )
    }

    @Test
    fun `standby blur radius delegates to AppleLyricsBlurPolicy across off, native, advanced, and window edge`() {
        val density = 3f
        assertEquals(
            0,
            StandbyAodPolicy.blurRadiusPx(
                distance = 2,
                mode = AppleLyricsBlurPolicy.OFF,
                nativeMinRadiusDp = 3f,
                nativeMaxRadiusDp = 6.5f,
                advancedMinRadiusPx = 13,
                advancedMaxRadiusPx = 26,
                density = density,
            ),
        )
        assertEquals(
            0,
            StandbyAodPolicy.blurRadiusPx(
                distance = StandbyAodPolicy.MAX_BLUR_WINDOW_DISTANCE + 1,
                mode = AppleLyricsBlurPolicy.NATIVE,
                nativeMinRadiusDp = 3f,
                nativeMaxRadiusDp = 6.5f,
                advancedMinRadiusPx = 13,
                advancedMaxRadiusPx = 26,
                density = density,
            ),
        )
        assertEquals(
            AppleLyricsBlurPolicy.blurRadiusPx(
                mode = AppleLyricsBlurPolicy.ADVANCED_MATERIAL,
                rowDistance = 3,
                minRadius = 13f,
                maxRadius = 26f,
                density = density,
            ),
            StandbyAodPolicy.blurRadiusPx(
                distance = 3,
                mode = AppleLyricsBlurPolicy.ADVANCED_MATERIAL,
                nativeMinRadiusDp = 3f,
                nativeMaxRadiusDp = 6.5f,
                advancedMinRadiusPx = 13,
                advancedMaxRadiusPx = 26,
                density = density,
            ),
        )
        assertEquals("3–6.5 dp", formatLyricsBlurRangeText(3f, 6.5f, "dp"))
        assertEquals("13–26 px", formatLyricsBlurRangeText(13f, 26f, "px"))
        assertEquals(10f to 20f, AodMediaLyricPolicy.sanitizeStandbyNativeBlurRange(20f, 10f))
        assertEquals(0f to 100f, AodMediaLyricPolicy.sanitizeStandbyNativeBlurRange(-5f, 200f))
        assertEquals(13 to 26, AodMediaLyricPolicy.sanitizeStandbyAdvancedBlurRange(26, 13))
        assertEquals(0 to 100, AodMediaLyricPolicy.sanitizeStandbyAdvancedBlurRange(-2, 150))
        assertEquals(AppleLyricsBlurPolicy.OFF, AodMediaLyricPolicy.sanitizeStandbyBlurEffect(-9))
        assertEquals(AppleLyricsBlurPolicy.ADVANCED_MATERIAL, AodMediaLyricPolicy.sanitizeStandbyBlurEffect(99))
    }

    @Test
    fun `landscape cutout insets map portrait top to landscape left`() {
        val portraitMapped = StandbyAodPolicy.resolveLandscapeCutoutInsets(
            containerWidth = 1080,
            containerHeight = 2400,
            insetLeft = 10,
            insetTop = 132,
            insetRight = 20,
            insetBottom = 48,
        )
        assertEquals(132, portraitMapped.left)
        assertEquals(20, portraitMapped.top)
        assertEquals(48, portraitMapped.right)
        assertEquals(10, portraitMapped.bottom)

        val landscapeMapped = StandbyAodPolicy.resolveLandscapeCutoutInsets(
            containerWidth = 2400,
            containerHeight = 1080,
            insetLeft = 132,
            insetTop = 20,
            insetRight = 48,
            insetBottom = 10,
        )
        assertEquals(132, landscapeMapped.left)
        assertEquals(20, landscapeMapped.top)
        assertEquals(48, landscapeMapped.right)
        assertEquals(10, landscapeMapped.bottom)
    }

    @Test
    fun `symmetric cutout zone balances camera outer and inner gaps for tight and edge-anchored rects`() {
        // 贴合挖孔矩形（外缘到摄像头 36px，摄像头内缘 104px）：补齐右侧 36px 留白，整宽 = 140px。
        assertEquals(
            140,
            StandbyAodPolicy.resolveSymmetricCutoutZone(
                safeInset = 104,
                boundingOuterGap = 36,
                boundingInnerEdge = 104,
                statusBarFallback = 136,
            ),
        )
        // HyperOS 状态栏式挖孔（Rect(566, 0, 634, 140)，safeInset=140，statusBar=140）：整宽即为 140px。
        assertEquals(
            140,
            StandbyAodPolicy.resolveSymmetricCutoutZone(
                safeInset = 140,
                boundingOuterGap = 0,
                boundingInnerEdge = 140,
                statusBarFallback = 140,
            ),
        )
        // safeInset 小于状态栏高度时，以状态栏高度作为摄像头对称区域整宽。
        assertEquals(
            140,
            StandbyAodPolicy.resolveSymmetricCutoutZone(
                safeInset = 105,
                boundingOuterGap = 0,
                boundingInnerEdge = 105,
                statusBarFallback = 140,
            ),
        )
        // 小米 15 系统资源实测：safeInset=140、cut_out_center_y=71.92px、status_bar_padding top=26/bottom=20 → 146px。
        assertEquals(
            146,
            StandbyAodPolicy.resolveSymmetricCutoutZone(
                safeInset = 140,
                boundingOuterGap = 0,
                boundingInnerEdge = 140,
                statusBarFallback = 140,
                cutoutCenterPx = 71.92f,
                statusBarPaddingTop = 26,
                statusBarPaddingBottom = 20,
            ),
        )
        // 若某机型 cut_out_center_y 更大（如 78px → 对称整宽 156px），优先取更大值。
        assertEquals(
            156,
            StandbyAodPolicy.resolveSymmetricCutoutZone(
                safeInset = 140,
                boundingOuterGap = 0,
                boundingInnerEdge = 140,
                statusBarFallback = 140,
                cutoutCenterPx = 78f,
                statusBarPaddingTop = 26,
                statusBarPaddingBottom = 20,
            ),
        )
    }

    @Test
    fun `glyph top inset compensates ascent leading above visible title strokes`() {
        assertEquals(12, StandbyAodPolicy.computeGlyphTopInset(ascent = -57f, glyphBoundsTop = -45, textSizePx = 62f))
        assertEquals(0, StandbyAodPolicy.computeGlyphTopInset(ascent = -45f, glyphBoundsTop = -48, textSizePx = 62f))
        assertEquals(0, StandbyAodPolicy.computeGlyphTopInset(ascent = -57f, glyphBoundsTop = 0, textSizePx = 62f))
        // 极端字体也受限于 textSize * 0.35 上限，避免标题过度上移。
        assertEquals(21, StandbyAodPolicy.computeGlyphTopInset(ascent = -90f, glyphBoundsTop = -20, textSizePx = 60f))
    }

    @Test
    fun `layout metrics match cover left top bottom margins to camera zone width and anchor header to cover top`() {
        val density = 3.25f
        val noCutout = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 2670f,
            canvasHeight = 1200f,
            cutoutLeft = 0f,
            cutoutRight = 0f,
            density = density,
        )
        val fallbackMargin = StandbyAodPolicy.DEFAULT_CAMERA_ZONE_DP * density
        assertEquals(fallbackMargin, noCutout.coverLeft, 0.01f)
        assertEquals(fallbackMargin, noCutout.coverTop, 0.01f)
        assertEquals(1200f - 2f * fallbackMargin, noCutout.coverSide, 0.01f)
        assertEquals(noCutout.coverTop, noCutout.rightPanelTop, 0.01f)
        assertEquals(
            noCutout.coverLeft + noCutout.coverSide + StandbyAodPolicy.PANEL_GAP_DP * density,
            noCutout.rightPanelLeft,
            0.01f,
        )

        // Xiaomi 15 实机参数：2670x1200，摄像头区整宽 140px → 封面左/上/下边距均为 140px，边长 920px。
        val xiaomi15 = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 2670f,
            canvasHeight = 1200f,
            cutoutLeft = 140f,
            cutoutRight = 0f,
            density = density,
        )
        assertEquals(140f, xiaomi15.coverLeft, 0.01f)
        assertEquals(140f, xiaomi15.coverTop, 0.01f)
        assertEquals(920f, xiaomi15.coverSide, 0.01f)
        assertEquals(140f, 1200f - (xiaomi15.coverTop + xiaomi15.coverSide), 0.01f)
        assertEquals(xiaomi15.coverTop, xiaomi15.rightPanelTop, 0.01f)
        assertTrue(xiaomi15.rightPanelLeft > xiaomi15.coverLeft + xiaomi15.coverSide)
        assertEquals(1200f - StandbyAodPolicy.RIGHT_BOTTOM_PADDING_DP * density, xiaomi15.rightPanelBottom, 0.01f)

        val rightCutout = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 2400f,
            canvasHeight = 1080f,
            cutoutLeft = 140f,
            cutoutRight = 150f,
            density = 3f,
        )
        assertEquals(140f, rightCutout.coverLeft, 0.01f)
        assertEquals(140f, rightCutout.coverTop, 0.01f)
        assertEquals(800f, rightCutout.coverSide, 0.01f)
        assertEquals(2400f - (150f + StandbyAodPolicy.RIGHT_CUTOUT_EXTRA_DP * 3f), rightCutout.rightPanelRight, 0.01f)
    }

    @Test
    fun `line distance before first lyric treats first row as distance 1`() {
        assertEquals(1, StandbyAodPolicy.lineDistance(index = 0, currentIndex = -1))
        assertEquals(2, StandbyAodPolicy.lineDistance(index = 1, currentIndex = -1))
        assertEquals(0, StandbyAodPolicy.lineDistance(index = 2, currentIndex = 2))
        assertEquals(2, StandbyAodPolicy.lineDistance(index = 0, currentIndex = 2))
    }

    @Test
    fun `standby font sizes scale with card settings and respect bounds`() {
        val defaultMain = StandbyAodPolicy.standbyMainTextSizeSp(
            RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_MAIN_TEXT_SIZE,
        )
        val biggerMain = StandbyAodPolicy.standbyMainTextSizeSp(24)
        assertTrue(defaultMain > RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_MAIN_TEXT_SIZE)
        assertTrue(biggerMain > defaultMain)
        assertEquals(StandbyAodPolicy.MAX_MAIN_TEXT_SIZE_SP, StandbyAodPolicy.standbyMainTextSizeSp(99), 0.001f)
        assertEquals(
            RootConstants.MIN_HOOK_AOD_MAIN_TEXT_SIZE * StandbyAodPolicy.TEXT_SIZE_SCALE,
            StandbyAodPolicy.standbyMainTextSizeSp(1),
            0.001f,
        )
        assertEquals(StandbyAodPolicy.MAX_TRANSLATION_TEXT_SIZE_SP, StandbyAodPolicy.standbyTranslationTextSizeSp(99), 0.001f)
    }

    @Test
    fun `scroll translation focuses active line at golden upper third without overscrolling top`() {
        // 首行在顶部附近，不应向下拉出空白。
        assertEquals(
            0f,
            StandbyAodPolicy.computeScrollTranslationY(itemTop = 20, itemHeight = 80, viewportHeight = 600),
            0.001f,
        )
        // 后续行位于视口下方，应滚动到约 30% 处（180px）。
        val translation = StandbyAodPolicy.computeScrollTranslationY(
            itemTop = 460,
            itemHeight = 80,
            viewportHeight = 600,
        )
        assertEquals(-320f, translation, 0.001f)
    }

    @Test
    fun `lock screen style sanitization and standby show policy behave accurately`() {
        assertEquals(
            RootConstants.LOCK_SCREEN_AOD_STYLE_CARD,
            AodMediaLyricPolicy.sanitizeLockScreenStyle(-1),
        )
        assertEquals(
            RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY,
            AodMediaLyricPolicy.sanitizeLockScreenStyle(RootConstants.LOCK_SCREEN_AOD_STYLE_STANDBY),
        )
        assertTrue(
            AodMediaLyricPolicy.shouldShowStandby(
                enabled = true,
                fullAod = true,
                playing = true,
                hasContent = true,
                packageMatches = true,
            )
        )
        assertFalse(
            AodMediaLyricPolicy.shouldShowStandby(
                enabled = true,
                fullAod = false,
                playing = true,
                hasContent = true,
                packageMatches = true,
            )
        )
        assertTrue(
            AodMediaLyricPolicy.shouldShowStandby(
                enabled = true,
                fullAod = true,
                playing = false,
                hasContent = true,
                packageMatches = true,
                pauseStyle = RootConstants.AOD_PAUSE_STYLE_KEEP_LYRICS,
            )
        )
    }
}
