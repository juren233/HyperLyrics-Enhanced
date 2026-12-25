/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.mediacard.notification

import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.lyric.AppleLyricsBlurPolicy
import com.juren233.hyperlyricsenhanced.ui.component.preference.formatLyricsBlurRangeText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
        assertEquals(AodWordSyncTextView.DIM_ALPHA_FACTOR, v1.alpha, 0.001f)
        assertEquals(AodWordSyncTextView.DIM_ALPHA_FACTOR, v2.alpha, 0.001f)
        assertEquals(AodWordSyncTextView.DIM_ALPHA_FACTOR, v3.alpha, 0.001f)
        assertEquals(v3.alpha, v5.alpha, 0.001f)
        assertTrue(v1.alpha < v0.alpha && v1.blurRadiusPx > v0.blurRadiusPx)
        assertTrue(v2.blurRadiusPx >= v1.blurRadiusPx)
        assertTrue(v3.blurRadiusPx >= v2.blurRadiusPx)
        assertEquals(0x66FFFFFF, StandbyAodPolicy.TRANSLATION_TEXT_COLOR_ARGB)
        assertEquals(
            AodWordSyncTextView.withDimAlpha(StandbyAodPolicy.BACKING_TEXT_COLOR_ARGB),
            StandbyAodPolicy.BACKING_TRANSLATION_COLOR_ARGB,
        )
        assertEquals(AodWordSyncTextView.DIM_ALPHA_FACTOR, StandbyAodPolicy.translationChildAlpha(1.0f), 0.001f)
        assertEquals(1.0f, StandbyAodPolicy.translationChildAlpha(AodWordSyncTextView.DIM_ALPHA_FACTOR), 0.001f)
        assertEquals(
            AodWordSyncTextView.DIM_ALPHA_FACTOR,
            0.7f * StandbyAodPolicy.translationChildAlpha(0.7f),
            0.001f,
        )
        assertEquals(1.0f, StandbyAodPolicy.translationChildAlpha(0f), 0.001f)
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
        val maxNativePx = AppleLyricsBlurPolicy.blurRadiusPx(
            mode = AppleLyricsBlurPolicy.NATIVE,
            rowDistance = 5,
            minRadius = 3f,
            maxRadius = 6.5f,
            density = density,
        )
        // 视口内距离超过 6 行的可见行保持最远档模糊，不得硬清零变成清晰文字。
        assertEquals(
            maxNativePx,
            StandbyAodPolicy.blurRadiusPx(
                distance = 7,
                mode = AppleLyricsBlurPolicy.NATIVE,
                nativeMinRadiusDp = 3f,
                nativeMaxRadiusDp = 6.5f,
                advancedMinRadiusPx = 13,
                advancedMaxRadiusPx = 26,
                density = density,
                inViewportWindow = true,
            ),
        )
        assertEquals(
            maxNativePx,
            StandbyAodPolicy.blurRadiusPx(
                distance = 12,
                mode = AppleLyricsBlurPolicy.NATIVE,
                nativeMinRadiusDp = 3f,
                nativeMaxRadiusDp = 6.5f,
                advancedMinRadiusPx = 13,
                advancedMaxRadiusPx = 26,
                density = density,
                inViewportWindow = true,
            ),
        )
        // 真正位于视口+出血+预取缓冲之外的行才清零避免浪费模糊层。
        assertEquals(
            0,
            StandbyAodPolicy.blurRadiusPx(
                distance = 7,
                mode = AppleLyricsBlurPolicy.NATIVE,
                nativeMinRadiusDp = 3f,
                nativeMaxRadiusDp = 6.5f,
                advancedMinRadiusPx = 13,
                advancedMaxRadiusPx = 26,
                density = density,
                inViewportWindow = false,
            ),
        )
        // 高级材质距离 7 以上同样保持最远档。
        assertEquals(
            26,
            StandbyAodPolicy.blurRadiusPx(
                distance = 8,
                mode = AppleLyricsBlurPolicy.ADVANCED_MATERIAL,
                nativeMinRadiusDp = 3f,
                nativeMaxRadiusDp = 6.5f,
                advancedMinRadiusPx = 13,
                advancedMaxRadiusPx = 26,
                density = density,
                inViewportWindow = true,
            ),
        )
        // 未布局兜底与视口相交范围（含平移、出血与预取缓冲）。
        val rowHeight = 140
        val count = 20
        val tops = IntArray(count) { it * rowHeight }
        val bottoms = IntArray(count) { (it + 1) * rowHeight }
        assertEquals(
            null,
            StandbyAodPolicy.resolveVisibleBlurRange(
                itemCount = count,
                viewportHeight = 0,
                minColumnY = 0f,
                maxColumnY = 0f,
                bleedYPx = 12f,
                prefetchPx = 144f,
                itemTopAt = { tops[it] },
                itemBottomAt = { bottoms[it] },
            ),
        )
        assertEquals(0..10, StandbyAodPolicy.fallbackBlurRange(count, activeIndex = 0))
        val tallRange = StandbyAodPolicy.resolveVisibleBlurRange(
            itemCount = count,
            viewportHeight = 1260,
            minColumnY = 0f,
            maxColumnY = 0f,
            bleedYPx = 12f,
            prefetchPx = 144f,
            itemTopAt = { tops[it] },
            itemBottomAt = { bottoms[it] },
        )!!
        assertTrue("tallRange=$tallRange must include row 7 and 8", 7 in tallRange && 8 in tallRange)
        assertTrue("tallRange=$tallRange must exclude far row 19", 19 !in tallRange)
        val shortRange = StandbyAodPolicy.resolveVisibleBlurRange(
            itemCount = count,
            viewportHeight = 560,
            minColumnY = 0f,
            maxColumnY = 0f,
            bleedYPx = 12f,
            prefetchPx = 144f,
            itemTopAt = { tops[it] },
            itemBottomAt = { bottoms[it] },
        )!!
        assertTrue("shortRange=$shortRange must be smaller than tallRange=$tallRange", shortRange.last < tallRange.last)
        val scrolledRange = StandbyAodPolicy.resolveVisibleBlurRange(
            itemCount = count,
            viewportHeight = 700,
            minColumnY = -700f,
            maxColumnY = -700f,
            bleedYPx = 12f,
            prefetchPx = 144f,
            itemTopAt = { tops[it] },
            itemBottomAt = { bottoms[it] },
        )!!
        assertTrue("scrolledRange=$scrolledRange must advance downward", scrolledRange.first > 0 && scrolledRange.last > shortRange.last)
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
    fun `next song preview row blurs before final lyric and clears only on final lyric`() {
        val density = 3f
        val baseStyle = AodTextStyleConfig(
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
            nextSongPreview = true,
            nextSongPreviewPosition = RootConstants.DEFAULT_HOOK_AOD_NEXT_SONG_PREVIEW_POSITION,
        )
        listOf(AppleLyricsBlurPolicy.NATIVE, AppleLyricsBlurPolicy.ADVANCED_MATERIAL).forEach { mode ->
            val style = baseStyle.copy(standbyBlurEffect = mode)
            val normalNeighbor = StandbyAodPolicy.visualForDistance(
                distance = 1,
                style = style,
                density = density,
                isNextSongPreview = false,
            )
            val nextPreviewOnFinalLyric = StandbyAodPolicy.visualForDistance(
                distance = 1,
                style = style,
                density = density,
                isNextSongPreview = true,
            )
            val normalDistance2 = StandbyAodPolicy.visualForDistance(
                distance = 2,
                style = style,
                density = density,
                isNextSongPreview = false,
            )
            val nextPreviewBeforeFinalLyric = StandbyAodPolicy.visualForDistance(
                distance = 2,
                style = style,
                density = density,
                isNextSongPreview = true,
            )
            assertTrue("普通非当前句应有模糊: mode=$mode", normalNeighbor.blurRadiusPx > 0)
            assertEquals("唱到最后一句（distance=1）时下首预告在 mode=$mode 下应免模糊", 0, nextPreviewOnFinalLyric.blurRadiusPx)
            assertEquals(AodWordSyncTextView.DIM_ALPHA_FACTOR, nextPreviewOnFinalLyric.alpha, 0.001f)
            assertTrue("未到最后一句（distance=2）时下首预告应保留模糊: mode=$mode", nextPreviewBeforeFinalLyric.blurRadiusPx > 0)
            assertEquals(
                "未到最后一句（distance=2）时下首预告模糊半径应与普通歌词一致: mode=$mode",
                normalDistance2.blurRadiusPx,
                nextPreviewBeforeFinalLyric.blurRadiusPx,
            )
        }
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
    fun `scroll translation anchors active item top at golden reading line without clipping tall entries`() {
        // 首行在顶部附近，不应向下拉出空白。
        assertEquals(
            0f,
            StandbyAodPolicy.computeScrollTranslationY(itemTop = 20, itemHeight = 80, viewportHeight = 600),
            0.001f,
        )
        // 后续行位于视口下方，应以当前句首行顶边对齐到 20%（120px）：120 - 460 = -340px。
        val shortLineTranslation = StandbyAodPolicy.computeScrollTranslationY(
            itemTop = 460,
            itemHeight = 80,
            viewportHeight = 600,
        )
        assertEquals(-340f, shortLineTranslation, 0.001f)
        // 多行含伴唱/重叠的高条目（如 6 行 460px）必须仍以第一行顶边为基准，绝不能把首行顶进顶部渐隐区。
        val tallEntryTranslation = StandbyAodPolicy.computeScrollTranslationY(
            itemTop = 460,
            itemHeight = 460,
            viewportHeight = 600,
        )
        assertEquals(shortLineTranslation, tallEntryTranslation, 0.001f)
        val landedTop = 460f + tallEntryTranslation
        assertTrue(
            "多行高条目顶边应稳落在顶部渐隐区（10%）下方: landedTop=$landedTop",
            landedTop > 600f * StandbyAodPolicy.LYRIC_TOP_FADE_FRACTION,
        )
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

    @Test
    fun `standby is never shown or re-raised once the screen is interactive`() {
        // 亮屏窗口期：ACTION_SCREEN_ON 后 interactive=true 但 onFullAodStateChanged(false) 尚未回调。
        assertFalse(
            AodMediaLyricPolicy.shouldShowStandby(
                enabled = true,
                fullAod = true,
                playing = true,
                hasContent = true,
                packageMatches = true,
                interactive = true,
            )
        )
        // 默认参数保持兼容：未传 interactive 时按原规则放行。
        assertTrue(
            AodMediaLyricPolicy.shouldShowStandby(
                enabled = true,
                fullAod = true,
                playing = true,
                hasContent = true,
                packageMatches = true,
            )
        )
        assertTrue(
            AodMediaLyricPolicy.shouldShowStandby(
                enabled = true,
                fullAod = true,
                playing = true,
                hasContent = true,
                packageMatches = true,
                interactive = false,
            )
        )
    }

    @Test
    fun `wave constants and scale ratios come from the single policy source`() {
        assertEquals(34L, StandbyAodPolicy.WAVE_STAGGER_STEP_MS)
        assertEquals(210L, StandbyAodPolicy.WAVE_MAX_STAGGER_MS)
        assertEquals(500L, StandbyAodPolicy.WAVE_ROW_DURATION_MS)
        assertEquals(1.0f, StandbyAodPolicy.NON_CURRENT_LINE_SCALE, 0.0001f)
        assertEquals(1.0f, StandbyAodPolicy.scaleForDistance(1), 0.0001f)
        assertEquals(1.0f, StandbyAodPolicy.scaleForDistance(5), 0.0001f)
        assertEquals(1.0f, StandbyAodPolicy.scaleForDistance(0), 0.0001f)
    }

    @Test
    fun `scale pivot follows the alignment edge`() {
        assertEquals(0f, StandbyAodPolicy.scalePivotX(AodLyricAlignment.LEFT, 800), 0.001f)
        assertEquals(800f, StandbyAodPolicy.scalePivotX(AodLyricAlignment.RIGHT, 800), 0.001f)
        assertEquals(400f, StandbyAodPolicy.scalePivotX(AodLyricAlignment.CENTER, 800), 0.001f)
    }

    @Test
    fun `wave stagger leads with earlier rows when scrolling down and reverses when scrolling up`() {
        // 向下滚动：上一句先行（order 0），其后各行依次靠后。
        assertEquals(0, StandbyAodPolicy.waveStaggerOrder(index = 9, activeIndex = 10, scrollingDown = true))
        assertEquals(1, StandbyAodPolicy.waveStaggerOrder(index = 10, activeIndex = 10, scrollingDown = true))
        assertEquals(3, StandbyAodPolicy.waveStaggerOrder(index = 12, activeIndex = 10, scrollingDown = true))
        assertEquals(0, StandbyAodPolicy.waveStaggerOrder(index = 6, activeIndex = 10, scrollingDown = true))
        // 向上回滚：下一句先行，其前各行依次靠后。
        assertEquals(0, StandbyAodPolicy.waveStaggerOrder(index = 11, activeIndex = 10, scrollingDown = false))
        assertEquals(1, StandbyAodPolicy.waveStaggerOrder(index = 10, activeIndex = 10, scrollingDown = false))
        assertEquals(3, StandbyAodPolicy.waveStaggerOrder(index = 8, activeIndex = 10, scrollingDown = false))
        // 可见窗口之外的行不参与错峰。
        assertEquals(0, StandbyAodPolicy.waveStaggerOrder(index = 30, activeIndex = 10, scrollingDown = true))
        assertEquals(0, StandbyAodPolicy.waveStaggerOrder(index = 0, activeIndex = 10, scrollingDown = false))
    }

    @Test
    fun `wave delay is stepped and capped and total duration covers the longest delay`() {
        assertEquals(0L, StandbyAodPolicy.waveDelayMs(0))
        assertEquals(34L, StandbyAodPolicy.waveDelayMs(1))
        assertEquals(170L, StandbyAodPolicy.waveDelayMs(5))
        assertEquals(204L, StandbyAodPolicy.waveDelayMs(6))
        assertEquals(210L, StandbyAodPolicy.waveDelayMs(7))
        assertEquals(210L, StandbyAodPolicy.waveDelayMs(40))
        assertEquals(500L, StandbyAodPolicy.waveTotalDurationMs(0))
        assertEquals(710L, StandbyAodPolicy.waveTotalDurationMs(99))
    }

    @Test
    fun `wave progress is staggered monotonic and reaches the target for every row`() {
        // 后续行在先行行已启动时仍停留在起点。
        val leading = StandbyAodPolicy.waveInterpolate(0f, 100f, elapsedMs = 34f, order = 0)
        val following = StandbyAodPolicy.waveInterpolate(0f, 100f, elapsedMs = 34f, order = 3)
        assertTrue(leading > 0f)
        assertEquals(0f, following, 0.0001f)
        var previous = 0f
        for (ms in 0..710 step 10) {
            val value = StandbyAodPolicy.waveInterpolate(0f, 100f, ms.toFloat(), order = 4)
            assertTrue("缓动应单调不减: ms=$ms", value >= previous - 0.0001f)
            previous = value
        }
        assertEquals(100f, previous, 0.0001f)
        assertEquals(0f, StandbyAodPolicy.easeOut(0f), 0.0001f)
        assertEquals(1f, StandbyAodPolicy.easeOut(1f), 0.0001f)
        // ease-out：前半程完成度大于一半。
        assertTrue(StandbyAodPolicy.easeOut(0.5f) > 0.5f)
    }

    @Test
    fun `scrolling direction follows the active line visual movement`() {
        assertTrue(StandbyAodPolicy.isScrollingDown(startVisualY = 300f, endVisualY = 100f))
        assertFalse(StandbyAodPolicy.isScrollingDown(startVisualY = 100f, endVisualY = 300f))
    }

    @Test
    fun `dynamic line diff only accepts interlude and next song preview edits`() {
        data class Line(val text: String, val dynamic: Boolean = false)
        val a = Line("A")
        val b = Line("B")
        val c = Line("C")
        val interlude = Line("•••", dynamic = true)
        val preview = Line("下一首", dynamic = true)

        // 前奏出现在 index 0。
        val insert = StandbyAodPolicy.diffDynamicLines(listOf(a, b, c), listOf(interlude, a, b, c)) { it.dynamic }!!
        assertEquals(listOf(0 to 1, 1 to 2, 2 to 3), insert.kept)
        assertEquals(listOf(0), insert.insertedNew)
        assertTrue(insert.removedOld.isEmpty())

        // 前奏在 index 0 消失。
        val remove = StandbyAodPolicy.diffDynamicLines(listOf(interlude, a, b, c), listOf(a, b, c)) { it.dynamic }!!
        assertEquals(listOf(0), remove.removedOld)
        assertEquals(listOf(1 to 0, 2 to 1, 3 to 2), remove.kept)
        assertTrue(remove.insertedNew.isEmpty())

        // 曲末下一首预告出现 / 消失。
        val previewIn = StandbyAodPolicy.diffDynamicLines(listOf(a, b), listOf(a, b, preview)) { it.dynamic }!!
        assertEquals(listOf(2), previewIn.insertedNew)
        val previewOut = StandbyAodPolicy.diffDynamicLines(listOf(a, b, preview), listOf(a, b)) { it.dynamic }!!
        assertEquals(listOf(2), previewOut.removedOld)

        // 间奏插在中间。
        val middle = StandbyAodPolicy.diffDynamicLines(listOf(a, b, c), listOf(a, b, interlude, c)) { it.dynamic }!!
        assertEquals(listOf(2), middle.insertedNew)

        // 基础歌词行集合变化 → 需要整体重建。
        assertNull(StandbyAodPolicy.diffDynamicLines(listOf(a, b), listOf(a, c)) { it.dynamic })
        assertNull(StandbyAodPolicy.diffDynamicLines(listOf(a, b), listOf(a, b, c)) { it.dynamic })
        assertNull(StandbyAodPolicy.diffDynamicLines(listOf(a, b, c), listOf(a, b)) { it.dynamic })
    }

    @Test
    fun `enter animation starts above the flow hidden probe threshold and morphs cleanly from card or fallback`() {
        assertTrue(
            "起始 alpha 必须 > 0.01 才不会触发 MediaFlowBackgroundView 的 250ms 隐藏探测降频",
            StandbyAodPolicy.ENTER_ROOT_START_ALPHA > 0.01f,
        )
        assertEquals(0.02f, StandbyAodPolicy.ENTER_ROOT_START_ALPHA, 0.0001f)
        assertEquals(780L, StandbyAodPolicy.ENTER_MORPH_DURATION_MS)
        assertEquals(640L, StandbyAodPolicy.EXIT_MORPH_DURATION_MS)

        // 桌面兜底模式（无锁屏卡片锚点）：全程 morphSurfaceAlpha > 0.01，缩放与圆角平滑归位。
        val fallbackStart = StandbyAodPolicy.evaluateMorphState(
            progress = 0f,
            entering = true,
            containerWidth = 1200,
            containerHeight = 2670,
            density = 3f,
            anchor = null,
            coverRectInCanvas = StandbyRect(140f, 140f, 1060f, 1060f),
        )
        assertEquals(0f, fallbackStart.backdropAlpha, 0.0001f)
        assertEquals(StandbyAodPolicy.ENTER_ROOT_START_ALPHA, fallbackStart.morphSurfaceAlpha, 0.0001f)
        assertEquals(StandbyAodPolicy.FALLBACK_SURFACE_START_SCALE, fallbackStart.morphSurfaceScale, 0.0001f)
        assertEquals(StandbyAodPolicy.ENTER_COVER_FALLBACK_ROTATION_DEG, fallbackStart.coverTransform.rotationDegrees, 0.001f)
        assertEquals(0f, fallbackStart.panelAlpha, 0.0001f)

        for (step in 0..20) {
            val p = step / 20f
            val s = StandbyAodPolicy.evaluateMorphState(
                progress = p,
                entering = true,
                containerWidth = 1200,
                containerHeight = 2670,
                density = 3f,
                anchor = null,
                coverRectInCanvas = StandbyRect(140f, 140f, 1060f, 1060f),
            )
            assertTrue("入场全程流光层 alpha 不得 <= 0.01: p=$p alpha=${s.morphSurfaceAlpha}", s.morphSurfaceAlpha > 0.01f)
        }

        val fallbackEnd = StandbyAodPolicy.evaluateMorphState(
            progress = 1f,
            entering = true,
            containerWidth = 1200,
            containerHeight = 2670,
            density = 3f,
            anchor = null,
            coverRectInCanvas = StandbyRect(140f, 140f, 1060f, 1060f),
        )
        assertEquals(1f, fallbackEnd.backdropAlpha, 0.0001f)
        assertEquals(1f, fallbackEnd.morphSurfaceAlpha, 0.0001f)
        assertEquals(1f, fallbackEnd.morphSurfaceScale, 0.0001f)
        assertNull(fallbackEnd.morphClipRect)
        assertEquals(0f, fallbackEnd.coverTransform.rotationDegrees, 0.0001f)
        assertEquals(1f, fallbackEnd.panelAlpha, 0.0001f)
    }

    @Test
    fun `container to canvas inverse mapping and anchored lockscreen card morph align pixel-exact`() {
        val w = 1200
        val h = 2670
        val geometry = StandbyAodPolicy.resolveCanvasGeometry(w, h)
        // 往返坐标变换精确可逆。
        val samples = listOf(StandbyPoint(188f, 1060f), StandbyPoint(600f, 1335f), StandbyPoint(1050f, 2200f))
        samples.forEach { pt ->
            val local = StandbyAodPolicy.mapContainerPointToCanvas(geometry, pt.x, pt.y)
            val back = StandbyAodPolicy.mapCanvasPointToContainer(geometry, local.x, local.y)
            assertEquals(pt.x, back.x, 0.01f)
            assertEquals(pt.y, back.y, 0.01f)
        }

        val cardRect = StandbyRect(48f, 920f, 1152f, 1420f)
        val albumRect = StandbyRect(96f, 968f, 280f, 1152f)
        val coverRectInCanvas = StandbyRect(140f, 140f, 1060f, 1060f)
        val anchor = StandbyTransitionAnchor(
            cardRect = cardRect,
            albumRect = albumRect,
            cardCornerRadiusPx = 84f,
        )

        val start = StandbyAodPolicy.evaluateMorphState(
            progress = 0f,
            entering = true,
            containerWidth = w,
            containerHeight = h,
            density = 3f,
            anchor = anchor,
            coverRectInCanvas = coverRectInCanvas,
        )
        assertEquals(cardRect, start.morphClipRect)
        assertEquals(84f, start.morphCornerRadiusPx, 0.01f)
        assertEquals(-90f, start.coverTransform.rotationDegrees, 0.001f)
        assertEquals(albumRect.width / coverRectInCanvas.width, start.coverTransform.scaleX, 0.001f)
        // 封面起始中心经 +90° 画布旋转回竖屏容器后，必须像素级重合于锁屏 albumRect 中心。
        val mappedStartCenter = StandbyAodPolicy.mapCanvasPointToContainer(
            geometry,
            coverRectInCanvas.centerX + start.coverTransform.translationX,
            coverRectInCanvas.centerY + start.coverTransform.translationY,
        )
        assertEquals(albumRect.centerX, mappedStartCenter.x, 0.5f)
        assertEquals(albumRect.centerY, mappedStartCenter.y, 0.5f)

        // 全程每一采样点：封面中心位于展开裁剪框内，且进/退场在中途同一 progress 下几何与背景完全连续。
        for (step in 0..20) {
            val p = step / 20f
            val enterState = StandbyAodPolicy.evaluateMorphState(
                progress = p,
                entering = true,
                containerWidth = w,
                containerHeight = h,
                density = 3f,
                anchor = anchor,
                coverRectInCanvas = coverRectInCanvas,
            )
            val exitState = StandbyAodPolicy.evaluateMorphState(
                progress = p,
                entering = false,
                containerWidth = w,
                containerHeight = h,
                density = 3f,
                anchor = anchor,
                coverRectInCanvas = coverRectInCanvas,
            )
            assertEquals(enterState.backdropAlpha, exitState.backdropAlpha, 0.0001f)
            assertEquals(enterState.morphClipRect, exitState.morphClipRect)
            assertEquals(enterState.morphCornerRadiusPx, exitState.morphCornerRadiusPx, 0.0001f)
            assertEquals(enterState.coverTransform, exitState.coverTransform)
            assertEquals(enterState.backgroundTransform, exitState.backgroundTransform)
            if (p <= 0.52f) {
                assertEquals("退场在 p<=0.52 歌词区必须已完成淡出", 0f, exitState.panelAlpha, 0.0001f)
            }
            val clip = enterState.morphClipRect
            if (clip != null) {
                val center = StandbyAodPolicy.mapCanvasPointToContainer(
                    geometry,
                    coverRectInCanvas.centerX + enterState.coverTransform.translationX,
                    coverRectInCanvas.centerY + enterState.coverTransform.translationY,
                )
                assertTrue("封面中心 X(${center.x}) 应落在裁剪框 [${clip.left}, ${clip.right}] 内", center.x in clip.left..clip.right)
                assertTrue("封面中心 Y(${center.y}) 应落在裁剪框 [${clip.top}, ${clip.bottom}] 内", center.y in clip.top..clip.bottom)
            }
        }
        // 1:1 裁剪扩张与退场不透明度策略：p=0.5 时裁剪框严格位于卡片与全屏中点，
        // 且退场前 75%（p=1.0→0.25）保持完全不透明以便肉眼清晰看到缩回卡片，末 25% 再柔和融回。
        val midEnter = StandbyAodPolicy.evaluateMorphState(
            progress = 0.5f,
            entering = true,
            containerWidth = w,
            containerHeight = h,
            density = 3f,
            anchor = anchor,
            coverRectInCanvas = coverRectInCanvas,
        )
        val midExit = StandbyAodPolicy.evaluateMorphState(
            progress = 0.5f,
            entering = false,
            containerWidth = w,
            containerHeight = h,
            density = 3f,
            anchor = anchor,
            coverRectInCanvas = coverRectInCanvas,
        )
        val quarterExit = StandbyAodPolicy.evaluateMorphState(
            progress = 0.25f,
            entering = false,
            containerWidth = w,
            containerHeight = h,
            density = 3f,
            anchor = anchor,
            coverRectInCanvas = coverRectInCanvas,
        )
        val nearEndExit = StandbyAodPolicy.evaluateMorphState(
            progress = 0.06f,
            entering = false,
            containerWidth = w,
            containerHeight = h,
            density = 3f,
            anchor = anchor,
            coverRectInCanvas = coverRectInCanvas,
        )
        val fadeMidExit = StandbyAodPolicy.evaluateMorphState(
            progress = 0.03f,
            entering = false,
            containerWidth = w,
            containerHeight = h,
            density = 3f,
            anchor = anchor,
            coverRectInCanvas = coverRectInCanvas,
        )
        val endExit = StandbyAodPolicy.evaluateMorphState(
            progress = 0f,
            entering = false,
            containerWidth = w,
            containerHeight = h,
            density = 3f,
            anchor = anchor,
            coverRectInCanvas = coverRectInCanvas,
        )
        assertEquals((cardRect.left + 0f) / 2f, requireNotNull(midEnter.morphClipRect).left, 0.01f)
        assertEquals((cardRect.right + w.toFloat()) / 2f, requireNotNull(midEnter.morphClipRect).right, 0.01f)
        assertEquals(1f, midEnter.morphSurfaceAlpha, 0.0001f)
        assertEquals(1f, midExit.morphSurfaceAlpha, 0.0001f)
        assertEquals(1f, quarterExit.morphSurfaceAlpha, 0.0001f)
        assertEquals("退场 p=0.06 背景框仍保持实心缩回", 1f, nearEndExit.morphSurfaceAlpha, 0.0001f)
        assertEquals("退场 p=0.03 进入末段 6% 平滑融隐", 0.5f, fadeMidExit.morphSurfaceAlpha, 0.0001f)
        assertEquals(0f, endExit.morphSurfaceAlpha, 0.0001f)
        assertTrue("退场 p=0.5 歌词已提前几乎淡出", midExit.panelAlpha < 0.01f)

        // 有锚点入场与退场对称：p=0 为 ENTER_ROOT_START_ALPHA，p=0.06 即达 1.0f 防止半透双卡片重影。
        val enterStart = StandbyAodPolicy.evaluateMorphState(
            progress = 0f,
            entering = true,
            containerWidth = w,
            containerHeight = h,
            density = 3f,
            anchor = anchor,
            coverRectInCanvas = coverRectInCanvas,
        )
        val enterAt06 = StandbyAodPolicy.evaluateMorphState(
            progress = 0.06f,
            entering = true,
            containerWidth = w,
            containerHeight = h,
            density = 3f,
            anchor = anchor,
            coverRectInCanvas = coverRectInCanvas,
        )
        assertEquals(StandbyAodPolicy.ENTER_ROOT_START_ALPHA, enterStart.morphSurfaceAlpha, 0.0001f)
        assertEquals(1f, enterAt06.morphSurfaceAlpha, 0.0001f)
    }

    @Test
    fun `exit animation parameters and progress are crisp ease-out`() {
        assertEquals(640L, StandbyAodPolicy.EXIT_DURATION_MS)
        assertEquals(0.92f, StandbyAodPolicy.EXIT_CONTENT_SCALE, 0.0001f)
        assertEquals(0f, StandbyAodPolicy.exitProgress(0f), 0.0001f)
        assertEquals(1f, StandbyAodPolicy.exitProgress(StandbyAodPolicy.EXIT_DURATION_MS.toFloat()), 0.0001f)
        assertTrue(StandbyAodPolicy.exitProgress(StandbyAodPolicy.EXIT_DURATION_MS / 2f) > 0.5f)
    }

    @Test
    fun `smooth interlude collapse and insert bloom curves avoid abrupt cuts`() {
        // 插入动效：前 70ms 等待空隙展开，之后柔缓绽放（不会在 80ms 内硬冲 65%）。
        assertEquals(0f, StandbyAodPolicy.INSERT_START_ALPHA, 0.0001f)
        assertEquals(0.25f, StandbyAodPolicy.INSERT_START_SCALE, 0.0001f)
        assertEquals(0f, StandbyAodPolicy.insertAlpha(elapsedMs = 60f, targetAlpha = 1f), 0.0001f)
        assertTrue(
            "80ms 时应刚起步，不得突兀冲高",
            StandbyAodPolicy.insertAlpha(elapsedMs = 80f, targetAlpha = 1f) < 0.05f,
        )
        assertEquals(
            1f,
            StandbyAodPolicy.insertAlpha(elapsedMs = StandbyAodPolicy.INSERT_TOTAL_DURATION_MS.toFloat(), targetAlpha = 1f),
            0.0001f,
        )
        assertEquals(
            1f,
            StandbyAodPolicy.insertScale(elapsedMs = StandbyAodPolicy.INSERT_TOTAL_DURATION_MS.toFloat(), targetScale = 1f),
            0.0001f,
        )

        // 曲中间奏插入坐标落在上下句空隙中点。
        val gapStart = StandbyAodPolicy.computeInsertedStartVisualY(
            itemHeight = 100,
            startColumnY = -200f,
            itemTop = 500,
            prevBottomVisual = 200f,
            nextTopVisual = 266f,
        )
        assertEquals(183f, gapStart, 0.5f)

        // Standby 已统一复用 InterludeDotsRenderer 的 1000ms Apple Music 退场（750ms 并行蓄力+250ms 收束）。
        val beginMs = 0L
        val endMs = 10_000L
        val atPeak = com.juren233.hyperlyricsenhanced.lyric.view.line.resolveInterludeDotsFrame(9_750L, beginMs, endMs)
        val atMid = com.juren233.hyperlyricsenhanced.lyric.view.line.resolveInterludeDotsFrame(9_875L, beginMs, endMs)
        val atEnd = com.juren233.hyperlyricsenhanced.lyric.view.line.resolveInterludeDotsFrame(endMs, beginMs, endMs)
        assertEquals(255, atPeak.groupAlpha)
        assertEquals(1.3f, atPeak.groupScale, 0.001f)
        assertEquals(listOf(240, 240, 240), atPeak.dotAlphas)
        assertTrue("收束中点透明度应处于 1..254: alpha=${atMid.groupAlpha}", atMid.groupAlpha in 1..254)
        assertTrue("收束中点缩放应处于 0.5..1.3: scale=${atMid.groupScale}", atMid.groupScale in 0.5f..1.3f)
        assertEquals(0, atEnd.groupAlpha)
        assertEquals(0.5f, atEnd.groupScale, 0.001f)
        assertTrue(StandbyAodPolicy.ARTWORK_CROSSFADE_MS in 360L..400L)
    }

    @Test
    fun `anchored hero cover starts at full opacity synthesizes album rect when hidden and preserves exit clarity`() {
        val w = 1200
        val h = 2670
        val geometry = StandbyAodPolicy.resolveCanvasGeometry(w, h)
        val cardRect = StandbyRect(46f, 920f, 1154f, 1502f) // 1108 x 582 实机尺寸
        val coverRectInCanvas = StandbyRect(140f, 140f, 1060f, 1060f)

        // 1. albumRect == null（隐藏封面模式）时合成卡片左侧默认封面矩形，中心严格落于卡片内。
        val hiddenAlbumAnchor = StandbyTransitionAnchor(
            cardRect = cardRect,
            albumRect = null,
            cardCornerRadiusPx = 84f,
        )
        val syntheticAlbum = StandbyAodPolicy.resolveAnchoredAlbumRect(hiddenAlbumAnchor)
        assertTrue(syntheticAlbum.isValid)
        assertEquals(syntheticAlbum.width, syntheticAlbum.height, 0.01f)
        assertTrue(syntheticAlbum.left >= cardRect.left)
        assertTrue(syntheticAlbum.right <= cardRect.right)
        assertEquals(cardRect.centerY, syntheticAlbum.centerY, 0.01f)

        val enterStart = StandbyAodPolicy.evaluateMorphState(
            progress = 0f,
            entering = true,
            containerWidth = w,
            containerHeight = h,
            density = 3f,
            anchor = hiddenAlbumAnchor,
            coverRectInCanvas = coverRectInCanvas,
            coverHasArtwork = true,
        )
        assertEquals("有图且有卡片锚点时入场帧 0 封面必须以 1.0f 直接起飞", 1f, enterStart.coverAlpha, 0.0001f)
        assertEquals(-90f, enterStart.coverTransform.rotationDegrees, 0.001f)
        val startCenter = StandbyAodPolicy.mapCanvasPointToContainer(
            geometry,
            coverRectInCanvas.centerX + enterStart.coverTransform.translationX,
            coverRectInCanvas.centerY + enterStart.coverTransform.translationY,
        )
        assertEquals(syntheticAlbum.centerX, startCenter.x, 0.5f)
        assertEquals(syntheticAlbum.centerY, startCenter.y, 0.5f)

        // 2. 合成兜底（albumRect == null）退场阶段：p: 1.0 -> 0.12 保持 coverAlpha=1.0 清晰缩回，末 12% 柔和融隐。
        val exitAtQuarter = StandbyAodPolicy.evaluateMorphState(
            progress = 0.25f,
            entering = false,
            containerWidth = w,
            containerHeight = h,
            density = 3f,
            anchor = hiddenAlbumAnchor,
            coverRectInCanvas = coverRectInCanvas,
            coverHasArtwork = true,
        )
        val exitAtThreshold = StandbyAodPolicy.evaluateMorphState(
            progress = 0.12f,
            entering = false,
            containerWidth = w,
            containerHeight = h,
            density = 3f,
            anchor = hiddenAlbumAnchor,
            coverRectInCanvas = coverRectInCanvas,
            coverHasArtwork = true,
        )
        val exitMidBlend = StandbyAodPolicy.evaluateMorphState(
            progress = 0.06f,
            entering = false,
            containerWidth = w,
            containerHeight = h,
            density = 3f,
            anchor = hiddenAlbumAnchor,
            coverRectInCanvas = coverRectInCanvas,
            coverHasArtwork = true,
        )
        val exitEnd = StandbyAodPolicy.evaluateMorphState(
            progress = 0f,
            entering = false,
            containerWidth = w,
            containerHeight = h,
            density = 3f,
            anchor = hiddenAlbumAnchor,
            coverRectInCanvas = coverRectInCanvas,
            coverHasArtwork = true,
        )
        assertEquals(1f, exitAtQuarter.coverAlpha, 0.0001f)
        assertEquals(1f, exitAtThreshold.coverAlpha, 0.0001f)
        assertEquals(0.5f, exitMidBlend.coverAlpha, 0.01f)
        assertEquals(0f, exitEnd.coverAlpha, 0.0001f)
    }

    @Test
    fun `anchored cover corner radius interpolates from album thumbnail corner to standby corner`() {
        val w = 1200
        val h = 2670
        val cardRect = StandbyRect(46f, 920f, 1154f, 1502f)
        val albumRect = StandbyRect(96f, 1347f, 259f, 1510f) // 163x163 实机尺寸
        val coverRectInCanvas = StandbyRect(140f, 140f, 1060f, 1060f) // 920x920
        val anchor = StandbyTransitionAnchor(
            cardRect = cardRect,
            albumRect = albumRect,
            cardCornerRadiusPx = 84f,
            albumCornerRadiusPx = 30f,
        )
        val startState = StandbyAodPolicy.evaluateMorphState(
            progress = 0f,
            entering = true,
            containerWidth = w,
            containerHeight = h,
            density = 3f,
            anchor = anchor,
            coverRectInCanvas = coverRectInCanvas,
        )
        val midState = StandbyAodPolicy.evaluateMorphState(
            progress = 0.5f,
            entering = true,
            containerWidth = w,
            containerHeight = h,
            density = 3f,
            anchor = anchor,
            coverRectInCanvas = coverRectInCanvas,
        )
        val endState = StandbyAodPolicy.evaluateMorphState(
            progress = 1f,
            entering = true,
            containerWidth = w,
            containerHeight = h,
            density = 3f,
            anchor = anchor,
            coverRectInCanvas = coverRectInCanvas,
        )
        val expectedStartScreenCorner = requireNotNull(startState.coverCornerRadiusPx) * startState.coverTransform.scaleX
        assertEquals(30f, expectedStartScreenCorner, 0.25f)
        val expectedEndCorner = 920f * StandbyAodPolicy.COVER_CORNER_FRACTION
        assertEquals(expectedEndCorner, requireNotNull(endState.coverCornerRadiusPx), 0.25f)
        val actualMidScreenCorner = requireNotNull(midState.coverCornerRadiusPx) * midState.coverTransform.scaleX
        assertTrue(actualMidScreenCorner in 30f..expectedEndCorner)
        // 在画布坐标系中保持饱满过渡：从 startLocalCorner 平滑递减到 8% 标准卡圆角
        assertTrue(
            requireNotNull(midState.coverCornerRadiusPx) >= expectedEndCorner - 0.5f,
        )
        // 无真实 albumRect 时直接使用目标圆角
        val syntheticOnly = StandbyAodPolicy.evaluateMorphState(
            progress = 0f,
            entering = true,
            containerWidth = w,
            containerHeight = h,
            density = 3f,
            anchor = anchor.copy(albumRect = null),
            coverRectInCanvas = coverRectInCanvas,
        )
        assertEquals(expectedEndCorner, requireNotNull(syntheticOnly.coverCornerRadiusPx), 0.25f)
    }

    @Test
    fun `background transform maps card 1-to-1 at p0 returns identity at p1 and morph corner lerps to screen corner`() {
        val w = 1200
        val h = 2670
        val density = 3f
        val geometry = StandbyAodPolicy.resolveCanvasGeometry(w, h)
        val cardRect = StandbyRect(46f, 920f, 1154f, 1502f) // 1108x582
        val anchor = StandbyTransitionAnchor(
            cardRect = cardRect,
            albumRect = StandbyRect(96f, 1347f, 259f, 1510f),
            cardCornerRadiusPx = 84f,
            albumCornerRadiusPx = 30f,
        )
        val coverRect = StandbyRect(140f, 140f, 1060f, 1060f)
        val screenCornerPx = 132f // 44dp @ 3x

        val start = StandbyAodPolicy.evaluateMorphState(
            progress = 0f,
            entering = true,
            containerWidth = w,
            containerHeight = h,
            density = density,
            anchor = anchor,
            coverRectInCanvas = coverRect,
            screenCornerRadiusPx = screenCornerPx,
        )
        assertEquals(84f, start.morphCornerRadiusPx, 0.01f)
        // 背景流光层锁定物理竖屏（1200x2670, 0°），Morph 期间等比居中缩放不压扁，scaleX == scaleY。
        val bgGeometry = StandbyAodPolicy.resolveCanvasGeometry(
            containerWidth = w,
            containerHeight = h,
            orientationMode = RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT,
        )
        val expectedUniformScale = maxOf(
            cardRect.width / bgGeometry.canvasWidth.toFloat(),
            cardRect.height / bgGeometry.canvasHeight.toFloat(),
        )
        assertEquals(expectedUniformScale, start.backgroundTransform.scaleX, 0.001f)
        assertEquals(expectedUniformScale, start.backgroundTransform.scaleY, 0.001f)
        val mappedBgCenter = StandbyAodPolicy.mapCanvasPointToContainer(
            bgGeometry,
            bgGeometry.canvasWidth / 2f + start.backgroundTransform.translationX,
            bgGeometry.canvasHeight / 2f + start.backgroundTransform.translationY,
        )
        assertEquals(cardRect.centerX, mappedBgCenter.x, 0.5f)
        assertEquals(cardRect.centerY, mappedBgCenter.y, 0.5f)

        val mid = StandbyAodPolicy.evaluateMorphState(
            progress = 0.5f,
            entering = true,
            containerWidth = w,
            containerHeight = h,
            density = density,
            anchor = anchor,
            coverRectInCanvas = coverRect,
            screenCornerRadiusPx = screenCornerPx,
        )
        assertEquals((84f + 132f) / 2f, mid.morphCornerRadiusPx, 0.1f)

        val end = StandbyAodPolicy.evaluateMorphState(
            progress = 1f,
            entering = true,
            containerWidth = w,
            containerHeight = h,
            density = density,
            anchor = anchor,
            coverRectInCanvas = coverRect,
            screenCornerRadiusPx = screenCornerPx,
        )
        assertEquals(StandbyBackgroundMorphTransform.IDENTITY, end.backgroundTransform)
        assertEquals(screenCornerPx, end.morphCornerRadiusPx, 0.01f)
        assertNull(end.morphClipRect)

        // screenCornerRadiusPx 未提供时回落到 DEFAULT_SCREEN_CORNER_RADIUS_DP * density
        val defaultEnd = StandbyAodPolicy.evaluateMorphState(
            progress = 1f,
            entering = true,
            containerWidth = w,
            containerHeight = h,
            density = density,
            anchor = anchor,
            coverRectInCanvas = coverRect,
        )
        assertEquals(StandbyAodPolicy.DEFAULT_SCREEN_CORNER_RADIUS_DP * density, defaultEnd.morphCornerRadiusPx, 0.01f)
    }

    @Test
    fun `backing and backing translation sizes preserve Apple Music ~70 percent hierarchy`() {
        val defaultMain = StandbyAodPolicy.standbyMainTextSizeSp(18)
        val defaultBacking = StandbyAodPolicy.standbyBackingTextSizeSp(cardBackingSp = 17, cardMainSp = 18)
        val defaultBackingTranslation = StandbyAodPolicy.standbyBackingTranslationTextSizeSp(
            cardTranslationSp = 15,
            cardMainSp = 18,
            cardBackingSp = 17,
        )
        assertEquals(23.4f, defaultMain, 0.05f)
        assertEquals(16.49f, defaultBacking, 0.05f)
        assertTrue(
            "默认伴唱字号应落在主句 ~70% 区间: ratio=${defaultBacking / defaultMain}",
            (defaultBacking / defaultMain) in 0.68f..0.72f,
        )
        assertTrue(defaultBackingTranslation <= defaultBacking * StandbyAodPolicy.MAX_BACKING_TRANSLATION_TO_BACKING_RATIO + 0.01f)
        assertEquals(14.84f, defaultBackingTranslation, 0.05f)

        // 即使伴唱字号被用户调得很大，也不得突破主句 MAX_BACKING_TO_MAIN_RATIO (0.72)
        val cappedBacking = StandbyAodPolicy.standbyBackingTextSizeSp(cardBackingSp = 24, cardMainSp = 18)
        assertTrue(cappedBacking <= defaultMain * StandbyAodPolicy.MAX_BACKING_TO_MAIN_RATIO + 0.001f)
        // 用户调大主句与伴唱字号时仍单调上升
        val largerBacking = StandbyAodPolicy.standbyBackingTextSizeSp(cardBackingSp = 22, cardMainSp = 24)
        assertTrue(largerBacking > defaultBacking)
    }

    @Test
    fun `resolveExitLiveAnchor filters squished full aod blends mid flight and locks final frame`() {
        val enterAnchor = StandbyTransitionAnchor(
            cardRect = StandbyRect(46f, 921f, 1154f, 1503f), // 1108x582
            albumRect = StandbyRect(96f, 967f, 259f, 1130f),
            cardCornerRadiusPx = 84f,
            albumCornerRadiusPx = 24f,
        )
        val squishedAod = StandbyTransitionAnchor(
            cardRect = StandbyRect(46f, 1000f, 1154f, 1429f), // 429px (< 0.88 * 582)
            albumRect = StandbyRect(96f, 1020f, 259f, 1183f),
            cardCornerRadiusPx = 84f,
            albumCornerRadiusPx = 24f,
        )
        val shiftedLive = StandbyTransitionAnchor(
            cardRect = StandbyRect(46f, 1041f, 1154f, 1623f), // +120px
            albumRect = StandbyRect(96f, 1087f, 259f, 1250f), // +120px
            cardCornerRadiusPx = 84f,
            albumCornerRadiusPx = 32f,
        )

        // 1. Full AOD 压缩高度 (< 0.88x) 必须被忽略
        val ignored = StandbyAodPolicy.resolveExitLiveAnchor(
            currentAnchor = enterAnchor,
            liveAnchor = squishedAod,
            referenceCardHeightPx = 582f,
            dtMs = 16f,
            progress = 0.8f,
        )
        assertEquals(enterAnchor, ignored)

        // 2. p > 0.20 指数平滑追随 120px 偏移：单帧只迈出一部分，不硬跳
        val midBlended = StandbyAodPolicy.resolveExitLiveAnchor(
            currentAnchor = enterAnchor,
            liveAnchor = shiftedLive,
            referenceCardHeightPx = 582f,
            dtMs = 16f,
            progress = 0.6f,
        )
        assertTrue(
            "p=0.6 应平滑追随而非单帧硬跳: albumTop=${midBlended.albumRect!!.top}",
            midBlended.albumRect.top > 967f && midBlended.albumRect.top < 1087f,
        )
        assertTrue(
            "albumCornerRadiusPx 应同步平滑过渡: corner=${midBlended.albumCornerRadiusPx}",
            midBlended.albumCornerRadiusPx > 24f && midBlended.albumCornerRadiusPx < 32f,
        )

        // 3. p <= 0.04 末段精确锁死真实锚点（0px 误差）
        val snapped = StandbyAodPolicy.resolveExitLiveAnchor(
            currentAnchor = midBlended,
            liveAnchor = shiftedLive,
            referenceCardHeightPx = 582f,
            dtMs = 16f,
            progress = 0.04f,
        )
        assertEquals(shiftedLive, snapped)
    }

    @Test
    fun `real album exit keeps cover opaque until final frame and converges elevation to zero`() {
        val w = 1200
        val h = 2670
        val anchor = StandbyTransitionAnchor(
            cardRect = StandbyRect(46f, 920f, 1154f, 1502f),
            albumRect = StandbyRect(96f, 967f, 259f, 1130f),
            cardCornerRadiusPx = 84f,
            albumCornerRadiusPx = 30f,
        )
        val coverRect = StandbyRect(140f, 140f, 1060f, 1060f)

        val exitMid = StandbyAodPolicy.evaluateMorphState(
            progress = 0.5f,
            entering = false,
            containerWidth = w,
            containerHeight = h,
            density = 3f,
            anchor = anchor,
            coverRectInCanvas = coverRect,
            coverHasArtwork = true,
        )
        val exitAlmostEnd = StandbyAodPolicy.evaluateMorphState(
            progress = 0.005f,
            entering = false,
            containerWidth = w,
            containerHeight = h,
            density = 3f,
            anchor = anchor,
            coverRectInCanvas = coverRect,
            coverHasArtwork = true,
        )
        val exitZero = StandbyAodPolicy.evaluateMorphState(
            progress = 0f,
            entering = false,
            containerWidth = w,
            containerHeight = h,
            density = 3f,
            anchor = anchor,
            coverRectInCanvas = coverRect,
            coverHasArtwork = true,
        )
        assertEquals(1f, exitMid.coverAlpha, 0.0001f)
        assertEquals("真实 albumRect 退场末帧前封面必须保持实心 1.0f", 1f, exitAlmostEnd.coverAlpha, 0.0001f)
        assertEquals(0f, exitZero.coverAlpha, 0.0001f)
        assertEquals(0.5f, exitMid.coverElevationFraction, 0.0001f)
        assertEquals(0.005f, exitAlmostEnd.coverElevationFraction, 0.0001f)
        assertEquals(0f, exitZero.coverElevationFraction, 0.0001f)
    }

    @Test
    fun `resolveExitLiveAnchor and evaluateMorphState align morphClipRect and backgroundTransform from shrunk card to expanded lockscreen card`() {
        val w = 1200
        val h = 2670
        val density = 3f
        val shrunkAnchor = StandbyTransitionAnchor(
            cardRect = StandbyRect(74f, 1188f, 1126f, 1734f), // 1053x546 (0.95x Full AOD)
            albumRect = StandbyRect(121f, 1231f, 276f, 1386f), // 155x155
            cardCornerRadiusPx = 78f,
            albumCornerRadiusPx = 28f,
        )
        val squishedAod = StandbyTransitionAnchor(
            cardRect = StandbyRect(46f, 1020f, 1154f, 1449f), // 429px (< 0.88 * 575)
            albumRect = StandbyRect(96f, 1050f, 259f, 1213f),
            cardCornerRadiusPx = 84f,
            albumCornerRadiusPx = 30f,
        )
        val expandedLockCard = StandbyTransitionAnchor(
            cardRect = StandbyRect(46f, 897f, 1154f, 1472f), // 1108x575
            albumRect = StandbyRect(96f, 940f, 259f, 1103f), // 163x163
            cardCornerRadiusPx = 84f,
            albumCornerRadiusPx = 32f,
        )
        val referenceHeight = expandedLockCard.cardRect.height // 575f
        // Full AOD 429px 必须被抗压缩基准过滤掉
        val stillShrunk = StandbyAodPolicy.resolveExitLiveAnchor(
            currentAnchor = shrunkAnchor,
            liveAnchor = squishedAod,
            referenceCardHeightPx = referenceHeight,
            dtMs = 16f,
            progress = 0.85f,
        )
        assertEquals(shrunkAnchor, stillShrunk)

        // 卡片展开后平滑追随，末帧锁死 expandedLockCard
        val midBlended = StandbyAodPolicy.resolveExitLiveAnchor(
            currentAnchor = stillShrunk,
            liveAnchor = expandedLockCard,
            referenceCardHeightPx = referenceHeight,
            dtMs = 16f,
            progress = 0.50f,
        )
        assertTrue(midBlended.cardRect.top < shrunkAnchor.cardRect.top && midBlended.cardRect.top > expandedLockCard.cardRect.top)
        assertTrue(midBlended.cardRect.width > shrunkAnchor.cardRect.width && midBlended.cardRect.width < expandedLockCard.cardRect.width)

        val finalAnchor = StandbyAodPolicy.resolveExitLiveAnchor(
            currentAnchor = midBlended,
            liveAnchor = expandedLockCard,
            referenceCardHeightPx = referenceHeight,
            dtMs = 16f,
            progress = 0f,
        )
        assertEquals(expandedLockCard, finalAnchor)

        val geometry = StandbyAodPolicy.resolveCanvasGeometry(w, h)
        val coverRect = StandbyRect(140f, 140f, 1060f, 1060f)
        val finalState = StandbyAodPolicy.evaluateMorphState(
            progress = 0f,
            entering = false,
            containerWidth = w,
            containerHeight = h,
            density = density,
            anchor = finalAnchor,
            coverRectInCanvas = coverRect,
            coverHasArtwork = true,
            screenCornerRadiusPx = 126f,
        )
        val clip = requireNotNull(finalState.morphClipRect)
        assertEquals(expandedLockCard.cardRect.left, clip.left, 0.5f)
        assertEquals(expandedLockCard.cardRect.top, clip.top, 0.5f)
        assertEquals(expandedLockCard.cardRect.right, clip.right, 0.5f)
        assertEquals(expandedLockCard.cardRect.bottom, clip.bottom, 0.5f)
        assertEquals(expandedLockCard.cardCornerRadiusPx, finalState.morphCornerRadiusPx, 0.5f)

        val bgGeometry = StandbyAodPolicy.resolveCanvasGeometry(
            containerWidth = w,
            containerHeight = h,
            orientationMode = RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT,
        )
        val expectedLocalCenter = StandbyAodPolicy.mapContainerPointToCanvas(
            geometry = bgGeometry,
            containerX = expandedLockCard.cardRect.centerX,
            containerY = expandedLockCard.cardRect.centerY,
        )
        assertEquals(expectedLocalCenter.x - bgGeometry.canvasWidth / 2f, finalState.backgroundTransform.translationX, 0.5f)
        assertEquals(expectedLocalCenter.y - bgGeometry.canvasHeight / 2f, finalState.backgroundTransform.translationY, 0.5f)
        val expectedScale = maxOf(
            expandedLockCard.cardRect.width / bgGeometry.canvasWidth.toFloat(),
            expandedLockCard.cardRect.height / bgGeometry.canvasHeight.toFloat(),
        )
        assertEquals(expectedScale, finalState.backgroundTransform.scaleX, 0.001f)
        assertEquals(expectedScale, finalState.backgroundTransform.scaleY, 0.001f)
    }

    @Test
    fun `direct biometric unlock mode and exit animation gate match HyperOS behavior`() {
        for (mode in intArrayOf(1, 2, 5, 6)) {
            assertTrue("mode=$mode 应判定为直进解锁", StandbyAodPolicy.isDirectBiometricUnlockMode(mode))
        }
        for (mode in intArrayOf(-1, 0, 3, 4, 7, 8)) {
            assertFalse("mode=$mode 不应判定为直进解锁", StandbyAodPolicy.isDirectBiometricUnlockMode(mode))
        }

        assertTrue(
            "普通亮屏回锁屏界面（非直进且锁屏锁定）必须播放退场动画",
            StandbyAodPolicy.shouldAnimateStandbyExit(directUnlockActive = false, keyguardLocked = true),
        )
        assertTrue(
            "非直进且无法读取 Keyguard 状态时兜底保留退场动画",
            StandbyAodPolicy.shouldAnimateStandbyExit(directUnlockActive = false, keyguardLocked = null),
        )
        assertFalse(
            "触发直进解锁信号即使 keyguard 尚未刷新为 false 也必须屏蔽退场动画",
            StandbyAodPolicy.shouldAnimateStandbyExit(directUnlockActive = true, keyguardLocked = true),
        )
        assertFalse(
            "触发直进解锁且已解锁必须屏蔽退场动画",
            StandbyAodPolicy.shouldAnimateStandbyExit(directUnlockActive = true, keyguardLocked = false),
        )
        assertFalse(
            "锁屏已解除（isKeyguardLocked=false）必须屏蔽退场动画",
            StandbyAodPolicy.shouldAnimateStandbyExit(directUnlockActive = false, keyguardLocked = false),
        )
    }

    @Test
    fun `dynamic cover morph aligns screen-space corners and inscribed outline bounds for square and circular lockscreen art`() {
        val w = 1200
        val h = 2670
        val geometry = StandbyAodPolicy.resolveCanvasGeometry(w, h)
        val metrics = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = geometry.canvasWidth.toFloat(),
            canvasHeight = geometry.canvasHeight.toFloat(),
            cutoutLeft = 140f,
            cutoutRight = 0f,
            density = 3f,
            fullHeightFraction = 1f,
            coverAspectRatio = 0.75f,
        )
        // coverRectInCanvas 对应 3:4 核心区 (width = 0.86H = 1032, height = 1200)
        val coverRectInCanvas = StandbyRect(
            left = metrics.coverCoreLeftOffset,
            top = 0f,
            right = metrics.coverCoreLeftOffset + metrics.coverCoreWidth,
            bottom = metrics.coverSide,
        )
        val squareAnchor = StandbyTransitionAnchor(
            cardRect = StandbyRect(46f, 920f, 1154f, 1480f),
            albumRect = StandbyRect(96f, 960f, 276f, 1140f), // 180x180 (1:1)
            cardCornerRadiusPx = 84f,
            albumCornerRadiusPx = 36f,
        )

        val p0Square = StandbyAodPolicy.evaluateMorphState(
            progress = 0f,
            entering = true,
            containerWidth = w,
            containerHeight = h,
            density = 3f,
            anchor = squareAnchor,
            coverRectInCanvas = coverRectInCanvas,
            fullHeightFraction = 1f,
        )
        val p0Bounds = StandbyAodPolicy.resolveDynamicCoverMorphOutlineBounds(
            totalWidthPx = metrics.coverWidth,
            totalHeightPx = metrics.coverSide,
            coreLeftPx = metrics.coverCoreLeftOffset,
            coreWidthPx = metrics.coverCoreWidth,
            fullHeightFraction = 1f,
            fadeFraction = p0Square.coverFadeFraction,
            albumAspectRatio = 1f,
        )!!
        // p=0：3:4 核心区内 1:1 内接矩形应居中且边长等于 coreWidth (=1032)
        assertEquals(metrics.coverCoreLeftOffset, p0Bounds.left, 0.5f)
        assertEquals((metrics.coverSide - metrics.coverCoreWidth) / 2f, p0Bounds.top, 0.5f)
        assertEquals(metrics.coverCoreWidth, p0Bounds.width, 0.5f)
        assertEquals(metrics.coverCoreWidth, p0Bounds.height, 0.5f)
        // 乘以 startScale 后在屏幕宽/高双轴均精准 1:1 匹配 180x180，圆角匹配 36px
        assertEquals(180f, p0Bounds.width * p0Square.coverTransform.scaleX, 0.5f)
        assertEquals(180f, p0Bounds.height * p0Square.coverTransform.scaleY, 0.5f)
        assertEquals(36f, requireNotNull(p0Square.coverCornerRadiusPx) * p0Square.coverTransform.scaleX, 0.5f)

        // p=1：全高稳态轮廓应完整覆盖 totalWidth x totalHeight 且圆角精确为 0f
        val p1Square = StandbyAodPolicy.evaluateMorphState(
            progress = 1f,
            entering = true,
            containerWidth = w,
            containerHeight = h,
            density = 3f,
            anchor = squareAnchor,
            coverRectInCanvas = coverRectInCanvas,
            fullHeightFraction = 1f,
        )
        val p1Bounds = StandbyAodPolicy.resolveDynamicCoverMorphOutlineBounds(
            totalWidthPx = metrics.coverWidth,
            totalHeightPx = metrics.coverSide,
            coreLeftPx = metrics.coverCoreLeftOffset,
            coreWidthPx = metrics.coverCoreWidth,
            fullHeightFraction = 1f,
            fadeFraction = p1Square.coverFadeFraction,
            albumAspectRatio = 1f,
        )!!
        assertEquals(0f, p1Bounds.left, 0.5f)
        assertEquals(0f, p1Bounds.top, 0.5f)
        assertEquals(metrics.coverWidth, p1Bounds.width, 0.5f)
        assertEquals(metrics.coverSide, p1Bounds.height, 0.5f)
        assertEquals(0f, requireNotNull(p1Square.coverCornerRadiusPx), 0.1f)

        // 圆形锁屏专辑封面（albumCorner = width / 2 = 90px）：p=0 处未截断且严格维持正圆比例
        val circleAnchor = squareAnchor.copy(albumCornerRadiusPx = 90f)
        val p0Circle = StandbyAodPolicy.evaluateMorphState(
            progress = 0f,
            entering = false,
            containerWidth = w,
            containerHeight = h,
            density = 3f,
            anchor = circleAnchor,
            coverRectInCanvas = coverRectInCanvas,
            fullHeightFraction = 1f,
        )
        assertEquals(90f, requireNotNull(p0Circle.coverCornerRadiusPx) * p0Circle.coverTransform.scaleX, 0.5f)
    }

    @Test
    fun `dynamic cover decouples core expand and edge bleed and eliminates midflight sharp corners`() {
        val w = 1200
        val h = 2670
        val geometry = StandbyAodPolicy.resolveCanvasGeometry(w, h)
        val metrics = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = geometry.canvasWidth.toFloat(),
            canvasHeight = geometry.canvasHeight.toFloat(),
            cutoutLeft = 140f,
            cutoutRight = 0f,
            density = 3.25f,
            fullHeightFraction = 1f,
            coverAspectRatio = 0.75f,
        )
        val coverRect = StandbyRect(
            metrics.coverCoreLeftOffset,
            0f,
            metrics.coverCoreLeftOffset + metrics.coverCoreWidth,
            metrics.coverSide,
        )
        val anchor = StandbyTransitionAnchor(
            cardRect = StandbyRect(46f, 920f, 1154f, 1502f),
            albumRect = StandbyRect(96f, 1347f, 267f, 1518f), // 171x171
            cardCornerRadiusPx = 84f,
            albumCornerRadiusPx = 32.5f,
        )

        assertEquals(0.72f, StandbyAodPolicy.FULL_HEIGHT_BLEED_START_PROGRESS, 0.0001f)
        assertTrue(
            "核心区展开终点必须早于或等于边缘出血起点，防止出血期间上下露黑边",
            StandbyAodPolicy.FULL_HEIGHT_CORE_EXPAND_END_PROGRESS <= StandbyAodPolicy.FULL_HEIGHT_BLEED_START_PROGRESS,
        )
        val checkpoints = listOf(0f, 0.25f, 0.50f, 0.60f, 0.72f, 0.85f, 0.95f, 1.0f)
        for (p in checkpoints) {
            val enterState = StandbyAodPolicy.evaluateMorphState(
                progress = p,
                entering = true,
                containerWidth = w,
                containerHeight = h,
                density = 3.25f,
                anchor = anchor,
                coverRectInCanvas = coverRect,
                fullHeightFraction = 1f,
            )
            val exitState = StandbyAodPolicy.evaluateMorphState(
                progress = p,
                entering = false,
                containerWidth = w,
                containerHeight = h,
                density = 3.25f,
                anchor = anchor,
                coverRectInCanvas = coverRect,
                fullHeightFraction = 1f,
            )
            if (p <= StandbyAodPolicy.FULL_HEIGHT_BLEED_START_PROGRESS + 0.0001f) {
                assertEquals("p=$p 空中飞行段不得提前展开 AGSL 出血", 0f, enterState.coverFadeFraction, 0.0001f)
            } else if (p < 1f) {
                assertEquals(1f, enterState.coverCoreExpandFraction, 0.0001f)
                assertTrue(enterState.coverFadeFraction > 0f && enterState.coverFadeFraction < 1f)
            }
            if (p < 0.999f) {
                val corner = requireNotNull(enterState.coverCornerRadiusPx)
                val (visW, visH) = StandbyAodPolicy.resolveDynamicCoverStaticVisibleSize(
                    coreWidthPx = metrics.coverCoreWidth,
                    totalHeightPx = metrics.coverSide,
                    fullHeightFraction = 1f,
                    coreExpandFraction = enterState.coverCoreExpandFraction,
                    albumAspectRatio = 1f,
                )
                assertTrue(
                    "p=$p 落位前圆角不得塌缩成尖角 (corner=$corner, side=${minOf(visW, visH)})",
                    corner >= minOf(visW, visH) * StandbyAodPolicy.COVER_CORNER_FRACTION - 0.5f,
                )
            }
            assertEquals(enterState.coverCornerRadiusPx ?: -1f, exitState.coverCornerRadiusPx ?: -1f, 0.01f)
            assertEquals(enterState.coverFadeFraction, exitState.coverFadeFraction, 0.001f)
            assertEquals(enterState.coverCoreExpandFraction, exitState.coverCoreExpandFraction, 0.001f)
        }

        // p=0 静态封面可见核心尺寸严格匹配 coreWidth x coreWidth 正方形（消除 1.163x 跳缩放）
        val p0State = StandbyAodPolicy.evaluateMorphState(
            progress = 0f,
            entering = true,
            containerWidth = w,
            containerHeight = h,
            density = 3.25f,
            anchor = anchor,
            coverRectInCanvas = coverRect,
            fullHeightFraction = 1f,
        )
        val (visW0, visH0) = StandbyAodPolicy.resolveDynamicCoverStaticVisibleSize(
            coreWidthPx = metrics.coverCoreWidth,
            totalHeightPx = metrics.coverSide,
            fullHeightFraction = 1f,
            coreExpandFraction = p0State.coverCoreExpandFraction,
            albumAspectRatio = 1f,
        )
        assertEquals(metrics.coverCoreWidth, visW0, 0.5f)
        assertEquals(metrics.coverCoreWidth, visH0, 0.5f)

        val p1State = StandbyAodPolicy.evaluateMorphState(
            progress = 1f,
            entering = true,
            containerWidth = w,
            containerHeight = h,
            density = 3.25f,
            anchor = anchor,
            coverRectInCanvas = coverRect,
            fullHeightFraction = 1f,
        )
        val (visW1, visH1) = StandbyAodPolicy.resolveDynamicCoverStaticVisibleSize(
            coreWidthPx = metrics.coverCoreWidth,
            totalHeightPx = metrics.coverSide,
            fullHeightFraction = 1f,
            coreExpandFraction = p1State.coverCoreExpandFraction,
            albumAspectRatio = 1f,
        )
        assertEquals(metrics.coverCoreWidth, visW1, 0.5f)
        assertEquals(metrics.coverSide, visH1, 0.5f)
        assertEquals(0f, requireNotNull(p1State.coverCornerRadiusPx), 0.01f)
        assertEquals(1f, p1State.coverFadeFraction, 0.001f)
    }

    @Test
    fun `dynamic cover 8 percent mirror sigma boost keeps static mode, gradients, and layout geometry untouched`() {
        val metrics = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 2670f,
            canvasHeight = 1200f,
            cutoutLeft = 140f,
            cutoutRight = 0f,
            density = 3.25f,
            fullHeightCover = true,
            coverAspectRatio = 0.75f,
        )
        val coreLeft = metrics.coverCoreLeftOffset
        val coreRight = coreLeft + metrics.coverCoreWidth
        val totalW = metrics.coverWidth
        val height = metrics.coverSide

        // 1. 静态圆角布局与全屏位置尺寸保持不变，渐进模糊适度内延
        assertEquals(0.72f, StandbyAodPolicy.FULL_HEIGHT_RIGHT_BLUR_START_CORE_FRACTION, 0.0001f)
        assertEquals(0.77f, StandbyAodPolicy.FULL_HEIGHT_RIGHT_ALPHA_START_CORE_FRACTION, 0.0001f)
        assertEquals(0.38f, StandbyAodPolicy.FULL_HEIGHT_MIRROR_EDGE_SIGMA_BOOST_FRACTION, 0.0001f)

        // 2. 采样对比：真实画面内保留基准 sigma，外扩区域向外按 easeOutQuad 递增加强至 1.38x
        val leftBoundary = StandbyAodPolicy.evaluateProgressiveBlurSample(
            xPx = coreLeft,
            totalWidthPx = totalW,
            heightPx = height,
            coreWidthPx = metrics.coverCoreWidth,
            leftBlurWidthPx = metrics.leftBlurWidth,
            fadeFraction = 1f,
            coreLeftPx = coreLeft,
        )
        val leftMidMirror = StandbyAodPolicy.evaluateProgressiveBlurSample(
            xPx = coreLeft * 0.5f,
            totalWidthPx = totalW,
            heightPx = height,
            coreWidthPx = metrics.coverCoreWidth,
            leftBlurWidthPx = metrics.leftBlurWidth,
            fadeFraction = 1f,
            coreLeftPx = coreLeft,
        )
        val leftOuterMirror = StandbyAodPolicy.evaluateProgressiveBlurSample(
            xPx = 0f,
            totalWidthPx = totalW,
            heightPx = height,
            coreWidthPx = metrics.coverCoreWidth,
            leftBlurWidthPx = metrics.leftBlurWidth,
            fadeFraction = 1f,
            coreLeftPx = coreLeft,
        )
        assertTrue(leftOuterMirror.sigmaLeftPx > leftMidMirror.sigmaLeftPx && leftMidMirror.sigmaLeftPx > leftBoundary.sigmaLeftPx)
        assertEquals(height * 0.030f * 1.38f, leftOuterMirror.sigmaLeftPx, 0.01f)

        val coreCenter = StandbyAodPolicy.evaluateProgressiveBlurSample(
            xPx = coreLeft + metrics.coverCoreWidth * 0.5f,
            totalWidthPx = totalW,
            heightPx = height,
            coreWidthPx = metrics.coverCoreWidth,
            leftBlurWidthPx = metrics.leftBlurWidth,
            fadeFraction = 1f,
            coreLeftPx = coreLeft,
        )
        assertEquals(0f, coreCenter.totalSigmaPx, 0.0001f)
        assertEquals(1f, coreCenter.alpha, 0.0001f)

        val rightBoundary = StandbyAodPolicy.evaluateProgressiveBlurSample(
            xPx = coreRight,
            totalWidthPx = totalW,
            heightPx = height,
            coreWidthPx = metrics.coverCoreWidth,
            leftBlurWidthPx = metrics.leftBlurWidth,
            fadeFraction = 1f,
            coreLeftPx = coreLeft,
        )
        val rightMidMirror = StandbyAodPolicy.evaluateProgressiveBlurSample(
            xPx = (coreRight + totalW) * 0.5f,
            totalWidthPx = totalW,
            heightPx = height,
            coreWidthPx = metrics.coverCoreWidth,
            leftBlurWidthPx = metrics.leftBlurWidth,
            fadeFraction = 1f,
            coreLeftPx = coreLeft,
        )
        val rightOuterMirror = StandbyAodPolicy.evaluateProgressiveBlurSample(
            xPx = totalW,
            totalWidthPx = totalW,
            heightPx = height,
            coreWidthPx = metrics.coverCoreWidth,
            leftBlurWidthPx = metrics.leftBlurWidth,
            fadeFraction = 1f,
            coreLeftPx = coreLeft,
        )
        assertTrue(rightOuterMirror.sigmaRightPx > rightMidMirror.sigmaRightPx && rightMidMirror.sigmaRightPx > rightBoundary.sigmaRightPx)
        assertEquals(height * 0.042f * 1.38f, rightOuterMirror.sigmaRightPx, 0.01f)
        // 3. 渐近浅色带延展与早起势曲线验证：越界再远也不会深层反折进封面产生倒影
        assertEquals(0f, StandbyAodPolicy.computeAsymptoticMirrorReach(0f), 0.0001f)
        val reachSmall = StandbyAodPolicy.computeAsymptoticMirrorReach(20f)
        val reachHuge = StandbyAodPolicy.computeAsymptoticMirrorReach(500f)
        assertTrue(reachSmall > 0f && reachSmall < reachHuge)
        assertTrue("expected saturated shallow reach < 4.5px, got $reachHuge", reachHuge < 4.5f)
        assertTrue(StandbyAodPolicy.mirrorEdgeBoostEase(0.25f) > StandbyAodPolicy.smootherStep(0.25f))
        assertEquals(0.4375f, StandbyAodPolicy.mirrorEdgeBoostEase(0.25f), 0.0001f)
    }

    @Test
    fun `orientation mode sanitization and missing key defaults to auto`() {
        assertEquals(
            RootConstants.AOD_STANDBY_ORIENTATION_AUTO,
            StandbyAodPolicy.sanitizeOrientationMode(RootConstants.DEFAULT_HOOK_LOCK_SCREEN_AOD_STANDBY_ORIENTATION),
        )
        assertEquals(
            RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT,
            StandbyAodPolicy.sanitizeOrientationMode(RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT),
        )
        assertEquals(
            RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE,
            StandbyAodPolicy.sanitizeOrientationMode(RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE),
        )
        assertEquals(
            RootConstants.AOD_STANDBY_ORIENTATION_AUTO,
            StandbyAodPolicy.sanitizeOrientationMode(-42),
        )
    }

    @Test
    fun `fixed orientation modes separate physical display and container dimensions`() {
        // 固定横屏：竖屏容器 (+90° 互换宽高) & 横屏容器 (0° 不互换) — 与既有行为完全一致。
        val fixedLandOnPortrait = StandbyAodPolicy.resolveCanvasGeometry(
            containerWidth = 1080,
            containerHeight = 2400,
            orientationMode = RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE,
        )
        assertEquals(StandbyDisplayOrientation.LANDSCAPE, fixedLandOnPortrait.displayOrientation)
        assertEquals(2400, fixedLandOnPortrait.canvasWidth)
        assertEquals(1080, fixedLandOnPortrait.canvasHeight)
        assertEquals(90f, fixedLandOnPortrait.rotationDegrees, 0.001f)

        val fixedLandOnLandscape = StandbyAodPolicy.resolveCanvasGeometry(
            containerWidth = 2400,
            containerHeight = 1080,
            orientationMode = RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE,
        )
        assertEquals(StandbyDisplayOrientation.LANDSCAPE, fixedLandOnLandscape.displayOrientation)
        assertEquals(2400, fixedLandOnLandscape.canvasWidth)
        assertEquals(1080, fixedLandOnLandscape.canvasHeight)
        assertEquals(0f, fixedLandOnLandscape.rotationDegrees, 0.001f)

        // 固定竖屏：竖屏容器 0° 竖向画布；横屏容器按 Display.rotation 逆旋 ±90° 并互换宽高保证竖向画布。
        val fixedPortOnPortrait = StandbyAodPolicy.resolveCanvasGeometry(
            containerWidth = 1080,
            containerHeight = 2400,
            orientationMode = RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT,
        )
        assertEquals(StandbyDisplayOrientation.PORTRAIT, fixedPortOnPortrait.displayOrientation)
        assertEquals(1080, fixedPortOnPortrait.canvasWidth)
        assertEquals(2400, fixedPortOnPortrait.canvasHeight)
        assertEquals(0f, fixedPortOnPortrait.rotationDegrees, 0.001f)

        val fixedPortOnLandscapeRot90 = StandbyAodPolicy.resolveCanvasGeometry(
            containerWidth = 2400,
            containerHeight = 1080,
            orientationMode = RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT,
            displayRotation = StandbyAodPolicy.DISPLAY_ROTATION_90,
        )
        assertEquals(StandbyDisplayOrientation.PORTRAIT, fixedPortOnLandscapeRot90.displayOrientation)
        assertEquals(1080, fixedPortOnLandscapeRot90.canvasWidth)
        assertEquals(2400, fixedPortOnLandscapeRot90.canvasHeight)
        assertEquals(-90f, fixedPortOnLandscapeRot90.rotationDegrees, 0.001f)

        val fixedPortOnLandscapeRot270 = StandbyAodPolicy.resolveCanvasGeometry(
            containerWidth = 2400,
            containerHeight = 1080,
            orientationMode = RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT,
            displayRotation = StandbyAodPolicy.DISPLAY_ROTATION_270,
        )
        assertEquals(StandbyDisplayOrientation.PORTRAIT, fixedPortOnLandscapeRot270.displayOrientation)
        assertEquals(1080, fixedPortOnLandscapeRot270.canvasWidth)
        assertEquals(2400, fixedPortOnLandscapeRot270.canvasHeight)
        assertEquals(90f, fixedPortOnLandscapeRot270.rotationDegrees, 0.001f)
    }

    @Test
    fun `auto orientation combines OrientationEventListener and Display rotation with unknown hysteresis`() {
        // 首次无传感器数据时按当前显示方向：竖屏容器 -> 竖屏画布 0°；横屏容器 -> 横屏画布 0°。
        val initPort = StandbyAodPolicy.resolveCanvasGeometry(
            containerWidth = 1080,
            containerHeight = 2400,
            orientationMode = RootConstants.AOD_STANDBY_ORIENTATION_AUTO,
            displayRotation = StandbyAodPolicy.DISPLAY_ROTATION_0,
            sensorQuadrant = null,
        )
        assertEquals(StandbyDisplayOrientation.PORTRAIT, initPort.displayOrientation)
        assertEquals(0f, initPort.rotationDegrees, 0.001f)

        // 锁屏/AOD 将窗口锁定为竖屏 ROTATION_0 时，物理顺时针左横握 (270°) -> 画布 +90° 互换宽高。
        val qLeftUp = StandbyAodPolicy.updateSensorQuadrant(270, previousQuadrant = null)
        assertEquals(270, qLeftUp)
        val lockedPortHeldLeftLandscape = StandbyAodPolicy.resolveCanvasGeometry(
            containerWidth = 1080,
            containerHeight = 2400,
            orientationMode = RootConstants.AOD_STANDBY_ORIENTATION_AUTO,
            displayRotation = StandbyAodPolicy.DISPLAY_ROTATION_0,
            sensorQuadrant = qLeftUp,
        )
        assertEquals(StandbyDisplayOrientation.LANDSCAPE, lockedPortHeldLeftLandscape.displayOrientation)
        assertEquals(2400, lockedPortHeldLeftLandscape.canvasWidth)
        assertEquals(1080, lockedPortHeldLeftLandscape.canvasHeight)
        assertEquals(90f, lockedPortHeldLeftLandscape.rotationDegrees, 0.001f)

        // 物理顺时针右横握 (90°) -> 画布 -90° 互换宽高（反向横屏文字不倒置）。
        val qRightUp = StandbyAodPolicy.updateSensorQuadrant(90, previousQuadrant = qLeftUp)
        assertEquals(90, qRightUp)
        val lockedPortHeldRightLandscape = StandbyAodPolicy.resolveCanvasGeometry(
            containerWidth = 1080,
            containerHeight = 2400,
            orientationMode = RootConstants.AOD_STANDBY_ORIENTATION_AUTO,
            displayRotation = StandbyAodPolicy.DISPLAY_ROTATION_0,
            sensorQuadrant = qRightUp,
        )
        assertEquals(StandbyDisplayOrientation.LANDSCAPE, lockedPortHeldRightLandscape.displayOrientation)
        assertEquals(-90f, lockedPortHeldRightLandscape.rotationDegrees, 0.001f)

        // 未知方向 (-1) 或处于 45°±15° 边界滞回区必须沿用最近有效方向。
        assertEquals(90, StandbyAodPolicy.updateSensorQuadrant(-1, previousQuadrant = qRightUp))
        assertEquals(90, StandbyAodPolicy.updateSensorQuadrant(45, previousQuadrant = qRightUp))
        assertEquals(0, StandbyAodPolicy.updateSensorQuadrant(355, previousQuadrant = qRightUp))

        // 系统已同步旋转为 ROTATION_90 横屏容器时，物理传感器同为 270° -> 相对旋转抵消为 0°。
        val syncedLandscape = StandbyAodPolicy.resolveCanvasGeometry(
            containerWidth = 2400,
            containerHeight = 1080,
            orientationMode = RootConstants.AOD_STANDBY_ORIENTATION_AUTO,
            displayRotation = StandbyAodPolicy.DISPLAY_ROTATION_90,
            sensorQuadrant = 270,
        )
        assertEquals(StandbyDisplayOrientation.LANDSCAPE, syncedLandscape.displayOrientation)
        assertEquals(0f, syncedLandscape.rotationDegrees, 0.001f)
    }

    @Test
    fun `four edge cutout rotation maps container insets across 0 90 -90 and 180 degrees`() {
        val rot0 = StandbyAodPolicy.resolveCutoutInsetsForRotation(0f, 10, 88, 20, 40)
        assertEquals(StandbyLandscapeCutoutInsets(10, 88, 20, 40), rot0)

        val rot90 = StandbyAodPolicy.resolveCutoutInsetsForRotation(90f, 10, 88, 20, 40)
        assertEquals(StandbyLandscapeCutoutInsets(88, 20, 40, 10), rot90)

        val rotNeg90 = StandbyAodPolicy.resolveCutoutInsetsForRotation(-90f, 10, 88, 20, 40)
        assertEquals(StandbyLandscapeCutoutInsets(40, 10, 88, 20), rotNeg90)

        val rot180 = StandbyAodPolicy.resolveCutoutInsetsForRotation(180f, 10, 88, 20, 40)
        assertEquals(StandbyLandscapeCutoutInsets(20, 40, 10, 88), rot180)
    }

    @Test
    fun `portrait static transposes landscape geometry and portrait dynamic fills top edge-to-edge 4 over 3 bleed`() {
        val portraitStatic = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 1200f,
            canvasHeight = 2670f,
            cutoutLeft = 0f,
            cutoutRight = 0f,
            density = 3f,
            fullHeightFraction = 0f,
            coverAspectRatio = 1f,
            cutoutTop = 140f,
            cutoutBottom = 0f,
        )
        assertTrue(portraitStatic.isPortraitLayout)
        assertEquals(140f, portraitStatic.coverLeft, 0.01f)
        assertEquals(140f, portraitStatic.coverTop, 0.01f)
        assertEquals(920f, portraitStatic.coverWidth, 0.01f)
        assertEquals(920f, portraitStatic.coverSide, 0.01f)
        assertEquals(140f + 920f + 36f * 3f, portraitStatic.rightPanelTop, 0.01f)
        assertEquals(portraitStatic.rightPanelLeft, 1200f - portraitStatic.rightPanelRight, 0.01f)
        assertTrue(
            StandbyAodPolicy.resolveCoverCornerRadiusPx(portraitStatic.coverSide, 0f, isPortraitLayout = true) > 0f,
        )

        val dynamicFullBleed = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 1200f,
            canvasHeight = 2670f,
            cutoutLeft = 0f,
            cutoutRight = 0f,
            density = 3f,
            fullHeightFraction = 1f,
            coverAspectRatio = 0.75f,
            cutoutTop = 140f,
            cutoutBottom = 0f,
        )
        assertEquals(0f, dynamicFullBleed.coverLeft, 0.001f)
        assertEquals(0f, dynamicFullBleed.coverTop, 0.001f)
        assertEquals(1200f, dynamicFullBleed.coverWidth, 0.001f)
        assertEquals(1600f, dynamicFullBleed.coverCoreHeight, 0.01f)
        assertEquals(1600f * StandbyAodPolicy.PORTRAIT_DYNAMIC_BLEED_HEIGHT_MULTIPLIER, dynamicFullBleed.coverSide, 0.01f)
        assertEquals(240f, dynamicFullBleed.bottomBlurHeight, 0.01f)
        assertEquals(
            0f,
            StandbyAodPolicy.resolveCoverCornerRadiusPx(dynamicFullBleed.coverSide, 1f, isPortraitLayout = true),
            0.001f,
        )
        assertEquals(
            dynamicFullBleed.coverCoreHeight * StandbyAodPolicy.PORTRAIT_DYNAMIC_PANEL_TOP_COVER_FRACTION,
            dynamicFullBleed.rightPanelTop,
            0.01f,
        )
        assertEquals(dynamicFullBleed.rightPanelLeft, 1200f - dynamicFullBleed.rightPanelRight, 0.01f)
        // 704x1568 预览参考画幅（3:4 动态封面）：歌名起点与渐进模糊起点单一来源保持一致。
        val preview704 = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 704f,
            canvasHeight = 1568f,
            cutoutLeft = 0f,
            cutoutRight = 0f,
            density = 704f / 393f,
            fullHeightFraction = 1f,
            coverAspectRatio = 0.75f,
            cutoutTop = 0f,
            cutoutBottom = 0f,
        )
        assertEquals(
            preview704.coverCoreHeight * StandbyAodPolicy.PORTRAIT_DYNAMIC_PANEL_TOP_COVER_FRACTION,
            preview704.rightPanelTop,
            0.01f,
        )
        assertTrue(
            "704x1568 3:4 预览歌名 top 应落在 846..866 (0.912 * 938.67): actual=${preview704.rightPanelTop}",
            preview704.rightPanelTop in 846f..866f,
        )
        val preview704BlurStart = preview704.coverCoreHeight * StandbyAodPolicy.PORTRAIT_BOTTOM_BLUR_START_CORE_FRACTION
        assertTrue(preview704.rightPanelTop > preview704BlurStart && preview704.rightPanelTop < preview704.coverSide)
        assertEquals(
            1568f - StandbyAodPolicy.RIGHT_BOTTOM_PADDING_DP * (704f / 393f),
            preview704.rightPanelBottom,
            0.01f,
        )

        // 1:1 静态封面走竖屏动态封面样式：真实核心区 1.0W，底部 0.36W 柔和云雾外扩（coverCoreHeight < coverSide），
        // 0.78W 起糊、0.85W 起溶、歌名/时间稳落 0.983W 渐进模糊延展带，且 fade <= 0.35 时轮廓严格收束至 1.0W 核心边界。
        val portraitStaticFullStyle = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 1080f,
            canvasHeight = 2400f,
            cutoutLeft = 0f,
            cutoutRight = 0f,
            density = 3f,
            fullHeightFraction = 1f,
            coverAspectRatio = 1f,
            cutoutTop = 120f,
            cutoutBottom = 0f,
        )
        assertTrue(portraitStaticFullStyle.isStaticFullHeightCover)
        assertFalse(dynamicFullBleed.isStaticFullHeightCover)
        assertEquals(1080f, portraitStaticFullStyle.coverCoreHeight, 0.01f)
        assertEquals(1080f * StandbyAodPolicy.PORTRAIT_STATIC_BLEED_HEIGHT_MULTIPLIER, portraitStaticFullStyle.coverSide, 0.01f)
        assertEquals(1.36f, StandbyAodPolicy.PORTRAIT_STATIC_BLEED_HEIGHT_MULTIPLIER, 0.0001f)
        assertTrue(portraitStaticFullStyle.coverCoreHeight < portraitStaticFullStyle.coverSide)
        assertEquals(
            portraitStaticFullStyle.coverSide - portraitStaticFullStyle.coverCoreHeight,
            portraitStaticFullStyle.bottomBlurHeight,
            0.01f,
        )
        val staticBlurStart = portraitStaticFullStyle.coverCoreHeight * StandbyAodPolicy.PORTRAIT_STATIC_BOTTOM_BLUR_START_CORE_FRACTION
        assertEquals(
            StandbyAodPolicy.lerp(
                staticBlurStart,
                portraitStaticFullStyle.coverSide,
                StandbyAodPolicy.PORTRAIT_DYNAMIC_PANEL_TOP_BLUR_PROGRESS,
            ),
            portraitStaticFullStyle.rightPanelTop,
            0.01f,
        )
        assertEquals(1080f * 0.983f, portraitStaticFullStyle.rightPanelTop, 0.5f)
        assertTrue(portraitStaticFullStyle.rightPanelTop > staticBlurStart && portraitStaticFullStyle.rightPanelTop < portraitStaticFullStyle.coverSide)
        val staticAtBottomEdge = StandbyAodPolicy.evaluateVerticalBottomProgressiveBlurSample(
            yPx = 1200f,
            widthPx = 1200f,
            totalHeightPx = 1200f * StandbyAodPolicy.PORTRAIT_STATIC_BLEED_HEIGHT_MULTIPLIER,
            coreHeightPx = 1200f,
            fadeFraction = 1f,
        )
        assertTrue("1:1 静态底缘 1.00W 仍应保留 >80% 不透明度向外延伸: ${staticAtBottomEdge.alpha}", staticAtBottomEdge.alpha > 0.80f)
        assertTrue("1:1 静态底缘 1.00W 处糊度应 >20px 实现无缝融边: ${staticAtBottomEdge.totalSigmaPx}", staticAtBottomEdge.totalSigmaPx > 20f)
        for (fade in listOf(0f, 0.2f, 0.35f)) {
            val bounds = StandbyAodPolicy.resolveDynamicCoverMorphOutlineBounds(
                totalWidthPx = portraitStaticFullStyle.coverWidth,
                totalHeightPx = portraitStaticFullStyle.coverSide,
                coreLeftPx = 0f,
                coreWidthPx = portraitStaticFullStyle.coverCoreWidth,
                fullHeightFraction = 1f,
                fadeFraction = fade,
                coreExpandFraction = 1f,
                coreHeightPx = portraitStaticFullStyle.coverCoreHeight,
            )!!
            assertEquals("fade=$fade top", 0f, bounds.top, 0.01f)
            assertEquals("fade=$fade height cropped to core", portraitStaticFullStyle.coverCoreHeight, bounds.height, 0.01f)
        }
        val steadyStaticBounds = StandbyAodPolicy.resolveDynamicCoverMorphOutlineBounds(
            totalWidthPx = portraitStaticFullStyle.coverWidth,
            totalHeightPx = portraitStaticFullStyle.coverSide,
            coreLeftPx = 0f,
            coreWidthPx = portraitStaticFullStyle.coverCoreWidth,
            fullHeightFraction = 1f,
            fadeFraction = 1f,
            coreExpandFraction = 1f,
            coreHeightPx = portraitStaticFullStyle.coverCoreHeight,
        )!!
        assertEquals(portraitStaticFullStyle.coverSide, steadyStaticBounds.height, 0.01f)

        // 中间过渡 t=0.5f 必须单调平滑插值 coverTop/coverLeft/宽高 与文字起始 Y。
        val midTransition = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 1200f,
            canvasHeight = 2670f,
            cutoutLeft = 0f,
            cutoutRight = 0f,
            density = 3f,
            fullHeightFraction = 0.5f,
            coverAspectRatio = 0.75f,
            cutoutTop = 140f,
            cutoutBottom = 0f,
        )
        assertEquals(70f, midTransition.coverLeft, 0.01f)
        assertEquals(70f, midTransition.coverTop, 0.01f)
        assertTrue(midTransition.coverWidth > portraitStatic.coverWidth && midTransition.coverWidth < dynamicFullBleed.coverWidth)
        assertTrue(midTransition.rightPanelTop > portraitStatic.rightPanelTop && midTransition.rightPanelTop < dynamicFullBleed.rightPanelTop)

        // 竖屏底部渐隐在清晰区保持 1.0，尾端严格衰减至 0 且不留硬边。
        val upperClearSample = StandbyAodPolicy.evaluateVerticalBottomProgressiveBlurSample(
            yPx = dynamicFullBleed.coverCoreHeight * 0.45f,
            widthPx = dynamicFullBleed.coverWidth,
            totalHeightPx = dynamicFullBleed.coverSide,
            coreHeightPx = dynamicFullBleed.coverCoreHeight,
            fadeFraction = 1f,
            hasStaticOutwardBleed = false,
        )
        assertEquals(1f, upperClearSample.alpha, 0.001f)
        assertEquals(0f, upperClearSample.totalSigmaPx, 0.001f)
        val tailSample = StandbyAodPolicy.evaluateVerticalBottomProgressiveBlurSample(
            yPx = dynamicFullBleed.coverSide,
            widthPx = dynamicFullBleed.coverWidth,
            totalHeightPx = dynamicFullBleed.coverSide,
            coreHeightPx = dynamicFullBleed.coverCoreHeight,
            fadeFraction = 1f,
            hasStaticOutwardBleed = false,
        )
        assertEquals(0f, tailSample.alpha, 0.001f)
        assertTrue(tailSample.totalSigmaPx > 0f)

        // 短屏边界（400x560dp）：保持全宽 x=0 y=0 贴顶不退化成有边框卡片，同时预留可读歌词高度。
        val shortScreen = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 400f,
            canvasHeight = 560f,
            cutoutLeft = 0f,
            cutoutRight = 0f,
            density = 1f,
            fullHeightFraction = 1f,
            coverAspectRatio = 1f,
            cutoutTop = 36f,
            cutoutBottom = 0f,
        )
        assertEquals(0f, shortScreen.coverLeft, 0.001f)
        assertEquals(0f, shortScreen.coverTop, 0.001f)
        assertEquals(400f, shortScreen.coverWidth, 0.001f)
        assertEquals(400f, shortScreen.coverCoreHeight, 0.001f)
        assertTrue(shortScreen.coverSide <= 560f)
        assertTrue(shortScreen.rightPanelHeight >= StandbyAodPolicy.PORTRAIT_MIN_LYRICS_PANEL_HEIGHT_DP - 1f)
        val shortScreenTall = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 400f,
            canvasHeight = 560f,
            cutoutLeft = 0f,
            cutoutRight = 0f,
            density = 1f,
            fullHeightFraction = 1f,
            coverAspectRatio = 0.75f,
            cutoutTop = 36f,
            cutoutBottom = 0f,
        )
        assertTrue(shortScreenTall.coverSide < 400f * 4f / 3f)
        assertTrue(shortScreenTall.rightPanelHeight >= StandbyAodPolicy.PORTRAIT_MIN_LYRICS_PANEL_HEIGHT_DP - 1f)

        // 竖屏容器 -> 竖屏动态画布 morph 保持 0° 且稳态不留卡片圆角。
        val portGeometry = StandbyAodPolicy.resolveCanvasGeometry(
            containerWidth = 1080,
            containerHeight = 2400,
            orientationMode = RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT,
        )
        val morphEnd = StandbyAodPolicy.evaluateMorphState(
            progress = 1f,
            entering = true,
            containerWidth = 1080,
            containerHeight = 2400,
            density = 3f,
            anchor = null,
            coverRectInCanvas = StandbyRect(0f, 0f, 1080f, 1440f),
            fullHeightFraction = 1f,
            geometry = portGeometry,
            coverCoreHeightPx = 1440f,
            isPortraitLayout = true,
        )
        assertEquals(0f, morphEnd.coverCornerRadiusPx ?: -1f, 0.001f)
    }

    @Test
    fun `portrait static and dynamic lyrics panels share identical 28dp side padding while keeping static cover margins`() {
        val density = 3f
        val staticNoCutout = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 1200f,
            canvasHeight = 2670f,
            cutoutLeft = 0f,
            cutoutRight = 0f,
            density = density,
            fullHeightFraction = 0f,
            coverAspectRatio = 1f,
            cutoutTop = 140f,
            cutoutBottom = 0f,
        )
        val dynamicNoCutout = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 1200f,
            canvasHeight = 2670f,
            cutoutLeft = 0f,
            cutoutRight = 0f,
            density = density,
            fullHeightFraction = 1f,
            coverAspectRatio = 0.75f,
            cutoutTop = 140f,
            cutoutBottom = 0f,
        )
        // 静态封面左右留白与尺寸保持不变（coverMargin = 140px）。
        assertEquals(140f, staticNoCutout.coverLeft, 0.01f)
        assertEquals(920f, staticNoCutout.coverWidth, 0.01f)
        assertEquals(920f, staticNoCutout.coverSide, 0.01f)
        // 歌词面板左右边距严格等于 28dp，静态与动态一致不重折行。
        assertEquals(28f * density, staticNoCutout.rightPanelLeft, 0.01f)
        assertEquals(1200f - 28f * density, staticNoCutout.rightPanelRight, 0.01f)
        assertEquals(dynamicNoCutout.rightPanelLeft, staticNoCutout.rightPanelLeft, 0.01f)
        assertEquals(dynamicNoCutout.rightPanelRight, staticNoCutout.rightPanelRight, 0.01f)
        assertEquals(dynamicNoCutout.rightPanelWidth, staticNoCutout.rightPanelWidth, 0.01f)

        // 有左右挖孔且大于 28dp 时取 max(cutoutLeft, cutoutRight)。
        val staticWithCutout = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 1200f,
            canvasHeight = 2670f,
            cutoutLeft = 100f,
            cutoutRight = 120f,
            density = density,
            fullHeightFraction = 0f,
            coverAspectRatio = 1f,
            cutoutTop = 140f,
            cutoutBottom = 0f,
        )
        val dynamicWithCutout = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 1200f,
            canvasHeight = 2670f,
            cutoutLeft = 100f,
            cutoutRight = 120f,
            density = density,
            fullHeightFraction = 1f,
            coverAspectRatio = 0.75f,
            cutoutTop = 140f,
            cutoutBottom = 0f,
        )
        assertEquals(120f, staticWithCutout.rightPanelLeft, 0.01f)
        assertEquals(1200f - 120f, staticWithCutout.rightPanelRight, 0.01f)
        assertEquals(dynamicWithCutout.rightPanelWidth, staticWithCutout.rightPanelWidth, 0.01f)
    }

    @Test
    fun `resolveShortestRotationDelta always picks shortest signed arc in minus 180 to 180`() {
        assertEquals(0f, StandbyAodPolicy.resolveShortestRotationDelta(90f, 90f), 0.001f)
        assertEquals(90f, StandbyAodPolicy.resolveShortestRotationDelta(0f, 90f), 0.001f)
        assertEquals(-90f, StandbyAodPolicy.resolveShortestRotationDelta(90f, 0f), 0.001f)
        assertEquals(-90f, StandbyAodPolicy.resolveShortestRotationDelta(0f, 270f), 0.001f)
        assertEquals(90f, StandbyAodPolicy.resolveShortestRotationDelta(270f, 0f), 0.001f)
        assertEquals(180f, StandbyAodPolicy.resolveShortestRotationDelta(90f, -90f), 0.001f)
        assertEquals(180f, StandbyAodPolicy.resolveShortestRotationDelta(-90f, 90f), 0.001f)
        assertEquals(180f, StandbyAodPolicy.resolveShortestRotationDelta(0f, 180f), 0.001f)
        assertEquals(180f, StandbyAodPolicy.resolveShortestRotationDelta(180f, 0f), 0.001f)
    }

    @Test
    fun `portrait fallback morph never applies -12 degree rotation across no-card, invalid-card, and missing-cover paths`() {
        val portraitGeo = StandbyAodPolicy.resolveCanvasGeometry(
            containerWidth = 1080,
            containerHeight = 2400,
            orientationMode = RootConstants.AOD_STANDBY_ORIENTATION_PORTRAIT,
        )
        val landscapeGeo = StandbyAodPolicy.resolveCanvasGeometry(
            containerWidth = 1080,
            containerHeight = 2400,
            orientationMode = RootConstants.AOD_STANDBY_ORIENTATION_LANDSCAPE,
        )
        val invalidAnchor = StandbyTransitionAnchor(
            cardRect = StandbyRect(0f, 0f, 0f, 0f),
            albumRect = null,
            cardCornerRadiusPx = 72f,
        )
        val validAnchor = StandbyTransitionAnchor(
            cardRect = StandbyRect(48f, 920f, 1032f, 1420f),
            albumRect = StandbyRect(96f, 968f, 260f, 1132f),
            cardCornerRadiusPx = 72f,
        )
        val invalidCover = StandbyRect(0f, 0f, 0f, 0f)
        val validCover = StandbyRect(140f, 140f, 940f, 940f)

        // 竖屏：无卡片、无效卡片、有卡但无有效封面矩形 — 全程 p ∈ [0,1]、进退场、静动态封面均恒为 0°。
        val cases = listOf(
            null to validCover,
            invalidAnchor to validCover,
            validAnchor to null,
            validAnchor to invalidCover,
        )
        for ((anchor, cover) in cases) {
            for (fullHeight in listOf(0f, 1f)) {
                for (entering in listOf(true, false)) {
                    for (p in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) {
                        val state = StandbyAodPolicy.evaluateMorphState(
                            progress = p,
                            entering = entering,
                            containerWidth = 1080,
                            containerHeight = 2400,
                            density = 3f,
                            anchor = anchor,
                            coverRectInCanvas = cover,
                            fullHeightFraction = fullHeight,
                            geometry = portraitGeo,
                            isPortraitLayout = true,
                        )
                        assertEquals(
                            "竖屏兜底不得误转: anchor=${anchor != null} cover=$cover full=$fullHeight enter=$entering p=$p",
                            0f,
                            state.coverTransform.rotationDegrees,
                            0.0001f,
                        )
                    }
                }
            }
        }

        // 横屏兜底保持既有 -12° 微旋转不变。
        val landscapeNoCard = StandbyAodPolicy.evaluateMorphState(
            progress = 0f,
            entering = true,
            containerWidth = 1080,
            containerHeight = 2400,
            density = 3f,
            anchor = null,
            coverRectInCanvas = validCover,
            geometry = landscapeGeo,
            isPortraitLayout = false,
        )
        assertEquals(
            StandbyAodPolicy.ENTER_COVER_FALLBACK_ROTATION_DEG,
            landscapeNoCard.coverTransform.rotationDegrees,
            0.0001f,
        )
        val landscapeMissingCover = StandbyAodPolicy.evaluateMorphState(
            progress = 0f,
            entering = true,
            containerWidth = 1080,
            containerHeight = 2400,
            density = 3f,
            anchor = validAnchor,
            coverRectInCanvas = null,
            geometry = landscapeGeo,
            isPortraitLayout = false,
        )
        assertEquals(
            StandbyAodPolicy.ENTER_COVER_FALLBACK_ROTATION_DEG,
            landscapeMissingCover.coverTransform.rotationDegrees,
            0.0001f,
        )
    }

    @Test
    fun `extended blur fractions and delayed bleed expansion prevent unblurred bleed exposure`() {
        assertEquals(0.72f, StandbyAodPolicy.FULL_HEIGHT_RIGHT_BLUR_START_CORE_FRACTION, 0.0001f)
        assertEquals(0.77f, StandbyAodPolicy.FULL_HEIGHT_RIGHT_ALPHA_START_CORE_FRACTION, 0.0001f)
        assertEquals(1.15f, StandbyAodPolicy.PORTRAIT_DYNAMIC_BLEED_HEIGHT_MULTIPLIER, 0.0001f)
        assertEquals(0.80f, StandbyAodPolicy.PORTRAIT_BOTTOM_BLUR_START_CORE_FRACTION, 0.0001f)
        assertEquals(0.85f, StandbyAodPolicy.PORTRAIT_BOTTOM_ALPHA_START_CORE_FRACTION, 0.0001f)
        assertEquals(0.064f, StandbyAodPolicy.PORTRAIT_BOTTOM_BLUR_MAX_SIGMA_FRACTION, 0.0001f)
        assertEquals(0.35f, StandbyAodPolicy.PORTRAIT_DYNAMIC_PANEL_TOP_BLUR_PROGRESS, 0.0001f)
        assertEquals(0.32f, StandbyAodPolicy.PORTRAIT_DYNAMIC_FULL_BLEED_PANEL_TOP_BLUR_PROGRESS, 0.0001f)
        assertEquals(0.912f, StandbyAodPolicy.PORTRAIT_DYNAMIC_PANEL_TOP_COVER_FRACTION, 0.0001f)
        assertEquals(0.20f, StandbyAodPolicy.FULL_HEIGHT_LEFT_BLUR_MIN_CORE_FRACTION, 0.0001f)
        assertEquals(0.28f, StandbyAodPolicy.FULL_HEIGHT_LEFT_BLUR_MAX_CORE_FRACTION, 0.0001f)

        // fade <= 0.35 时外扩比例严格为 0，轮廓收束在核心封面内不露外扩区。
        for (fade in listOf(0f, 0.15f, 0.35f)) {
            assertEquals("fade=$fade", 0f, StandbyAodPolicy.resolveBleedExpandFraction(fade), 0.0001f)
            val bounds = StandbyAodPolicy.resolveDynamicCoverMorphOutlineBounds(
                totalWidthPx = 1584f,
                totalHeightPx = 1200f,
                coreLeftPx = 140f,
                coreWidthPx = 1032f,
                fullHeightFraction = 1f,
                fadeFraction = fade,
                coreExpandFraction = 1f,
                coreHeightPx = 1200f,
            )!!
            assertEquals("fade=$fade left", 140f, bounds.left, 0.01f)
            assertEquals("fade=$fade top", 0f, bounds.top, 0.01f)
            assertEquals("fade=$fade width", 1032f, bounds.width, 0.01f)
            assertEquals("fade=$fade height", 1200f, bounds.height, 0.01f)
        }

        // fade > 0.35 后外扩平滑释出，且外扩区像素立刻获得 >= 0.65 的糊度因子避免生硬拉丝线。
        val midFade = 0.55f
        val midExpand = StandbyAodPolicy.resolveBleedExpandFraction(midFade)
        assertTrue(midExpand > 0f && midExpand < 1f)
        val midBounds = StandbyAodPolicy.resolveDynamicCoverMorphOutlineBounds(
            totalWidthPx = 1584f,
            totalHeightPx = 1200f,
            coreLeftPx = 140f,
            coreWidthPx = 1032f,
            fullHeightFraction = 1f,
            fadeFraction = midFade,
            coreExpandFraction = 1f,
            coreHeightPx = 1200f,
        )!!
        assertTrue(midBounds.left < 140f && midBounds.left > 0f)
        assertTrue(midBounds.left + midBounds.width > 1172f && midBounds.left + midBounds.width < 1584f)
        assertEquals(1f, StandbyAodPolicy.resolveBleedExpandFraction(1f), 0.0001f)

        val coreSample = StandbyAodPolicy.evaluateProgressiveBlurSample(
            xPx = 1172f,
            totalWidthPx = 1584f,
            heightPx = 1200f,
            coreWidthPx = 1032f,
            leftBlurWidthPx = 380f,
            fadeFraction = midFade,
            coreLeftPx = 140f,
        )
        val bleedSample = StandbyAodPolicy.evaluateProgressiveBlurSample(
            xPx = 1174f,
            totalWidthPx = 1584f,
            heightPx = 1200f,
            coreWidthPx = 1032f,
            leftBlurWidthPx = 380f,
            fadeFraction = midFade,
            coreLeftPx = 140f,
        )
        assertTrue(
            "bleed pixel should be blurred strongly immediately: core=${coreSample.sigmaRightPx} bleed=${bleedSample.sigmaRightPx}",
            bleedSample.sigmaRightPx > coreSample.sigmaRightPx * 1.1f,
        )
    }

    @Test
    fun `portrait dynamic full bleed clears 78 percent subject keeps 3_4 and distinguishes explicit source from aspect`() {
        val dynamic = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 1200f,
            canvasHeight = 2670f,
            cutoutLeft = 0f,
            cutoutRight = 0f,
            density = 3f,
            fullHeightFraction = 1f,
            coverAspectRatio = 0.75f,
            cutoutTop = 140f,
            cutoutBottom = 0f,
            isAnimatedCoverSource = true,
        )
        assertEquals(0f, dynamic.coverLeft, 0.01f)
        assertEquals(1200f, dynamic.coverWidth, 0.01f)
        assertEquals(1600f, dynamic.coverCoreHeight, 0.01f)
        assertEquals(1840f, dynamic.coverSide, 0.01f)
        assertEquals(240f, dynamic.bottomBlurHeight, 0.01f)
        assertEquals(1600f * 0.912f, dynamic.rightPanelTop, 0.01f)
        assertEquals(2670f - StandbyAodPolicy.RIGHT_BOTTOM_PADDING_DP * 3f, dynamic.rightPanelBottom, 0.01f)
        assertFalse(dynamic.isStaticFullHeightCover)

        val profile = StandbyAodPolicy.resolvePortraitBottomBlurProfile(hasStaticOutwardBleed = false)
        assertEquals(0.80f, profile.blurStartFrac, 0.0001f)
        assertEquals(0.85f, profile.alphaStartFrac, 0.0001f)
        assertEquals(0.064f, profile.maxSigmaFrac, 0.0001f)
        // 人物主体 78% 处（1248px）必须零模糊、完全不透明；溶解带厚度从 208px 增厚到 480px（1360..1840）。
        val blurStartY = dynamic.coverCoreHeight * profile.blurStartFrac
        val alphaStartY = dynamic.coverCoreHeight * profile.alphaStartFrac
        assertEquals(1280f, blurStartY, 0.01f)
        assertEquals(1360f, alphaStartY, 0.01f)
        assertEquals(480f, dynamic.coverSide - alphaStartY, 0.01f)
        val atSubject78 = StandbyAodPolicy.evaluateVerticalBottomProgressiveBlurSample(
            yPx = 1600f * 0.78f,
            widthPx = 1200f,
            totalHeightPx = dynamic.coverSide,
            coreHeightPx = 1600f,
            fadeFraction = 1f,
            hasStaticOutwardBleed = false,
        )
        val atBlurActive85 = StandbyAodPolicy.evaluateVerticalBottomProgressiveBlurSample(
            yPx = 1600f * 0.85f,
            widthPx = 1200f,
            totalHeightPx = dynamic.coverSide,
            coreHeightPx = 1600f,
            fadeFraction = 1f,
            hasStaticOutwardBleed = false,
        )
        val atCoreBottom = StandbyAodPolicy.evaluateVerticalBottomProgressiveBlurSample(
            yPx = 1600f,
            widthPx = 1200f,
            totalHeightPx = dynamic.coverSide,
            coreHeightPx = 1600f,
            fadeFraction = 1f,
            hasStaticOutwardBleed = false,
        )
        assertEquals(0f, atSubject78.totalSigmaPx, 0.0001f)
        assertEquals(1f, atSubject78.alpha, 0.0001f)
        assertTrue(atBlurActive85.totalSigmaPx > 0f)
        assertEquals(1f, atBlurActive85.alpha, 0.0001f)
        assertTrue("1600px 视频底缘应保持柔和云雾不透明度并向 1840px 蔓延: ${atCoreBottom.alpha}", atCoreBottom.alpha in 0.40f..0.70f)
        assertTrue("1600px 视频底缘糊度应显著增强: ${atCoreBottom.totalSigmaPx}", atCoreBottom.totalSigmaPx > atBlurActive85.totalSigmaPx)

        // 明确区分来源：3:4 静态封面仍走静态套动态样式（1.36x 外扩 + 0.78/0.85/0.983）；
        // 1:1 方形动态源仍走真动态 3:4 布局（无外扩 + 0.82/0.87/0.91）。
        val staticTall = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 1200f,
            canvasHeight = 2670f,
            cutoutLeft = 0f,
            cutoutRight = 0f,
            density = 3f,
            fullHeightFraction = 1f,
            coverAspectRatio = 0.75f,
            cutoutTop = 140f,
            cutoutBottom = 0f,
            isAnimatedCoverSource = false,
        )
        assertTrue(staticTall.isStaticFullHeightCover)
        assertEquals(1600f, staticTall.coverCoreHeight, 0.01f)
        assertEquals(1600f * 1.36f, staticTall.coverSide, 0.01f)
        assertEquals(1600f * 0.983f, staticTall.rightPanelTop, 0.5f)

        val animatedSquare = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 1200f,
            canvasHeight = 2670f,
            cutoutLeft = 0f,
            cutoutRight = 0f,
            density = 3f,
            fullHeightFraction = 1f,
            coverAspectRatio = 1f,
            cutoutTop = 140f,
            cutoutBottom = 0f,
            isAnimatedCoverSource = true,
        )
        assertFalse(animatedSquare.isStaticFullHeightCover)
        assertEquals(1600f, animatedSquare.coverCoreHeight, 0.01f)
        assertEquals(1840f, animatedSquare.coverSide, 0.01f)
        assertEquals(1600f * 0.912f, animatedSquare.rightPanelTop, 0.01f)

        // 4:3 非方形静态封面保留原比例（1200x900），模糊与面板顶边跟随底边 900px 动态调整。
        val staticWide = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 1200f,
            canvasHeight = 2670f,
            cutoutLeft = 0f,
            cutoutRight = 0f,
            density = 3f,
            fullHeightFraction = 1f,
            coverAspectRatio = 4f / 3f,
            cutoutTop = 140f,
            cutoutBottom = 0f,
            isAnimatedCoverSource = false,
        )
        assertTrue(staticWide.isStaticFullHeightCover)
        assertEquals(1200f, staticWide.coverWidth, 0.01f)
        assertEquals(900f, staticWide.coverCoreHeight, 0.01f)
        assertEquals(900f * 1.36f, staticWide.coverSide, 0.01f)
        assertEquals(900f * 0.983f, staticWide.rightPanelTop, 0.5f)

        // 非标准动态源 fitInside=true 时保持原比例不裁切。
        val (sx, sy, py) = StandbyAodPolicy.computeCropTransformSpec(
            viewWidth = 1200f,
            viewHeight = 1600f,
            contentWidth = 1000,
            contentHeight = 1000,
            fitInside = true,
        )
        assertEquals(1f, sx, 0.001f)
        assertEquals(0.75f, sy, 0.001f)
        assertEquals(0.5f, py, 0.001f)

        // 静态分支保持 0.78 / 0.85 / 0.35 / 0.983 不变。
        val staticProfile = StandbyAodPolicy.resolvePortraitBottomBlurProfile(hasStaticOutwardBleed = true)
        assertEquals(0.78f, staticProfile.blurStartFrac, 0.0001f)
        assertEquals(0.85f, staticProfile.alphaStartFrac, 0.0001f)
        assertEquals(0.068f, staticProfile.maxSigmaFrac, 0.0001f)
        val staticLayout = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 1080f,
            canvasHeight = 2400f,
            cutoutLeft = 0f,
            cutoutRight = 0f,
            density = 3f,
            fullHeightFraction = 1f,
            coverAspectRatio = 1f,
            cutoutTop = 120f,
            cutoutBottom = 0f,
            isAnimatedCoverSource = false,
        )
        assertEquals(1080f * 0.983f, staticLayout.rightPanelTop, 0.5f)

        // 短屏等比缩小居中并保留 3:4 与最小可读歌词区。
        val shortScreen = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 1080f,
            canvasHeight = 1650f,
            cutoutLeft = 0f,
            cutoutRight = 0f,
            density = 3f,
            fullHeightFraction = 1f,
            coverAspectRatio = 0.75f,
            cutoutTop = 80f,
            cutoutBottom = 0f,
            isAnimatedCoverSource = true,
        )
        val minReadableH = StandbyAodPolicy.PORTRAIT_MIN_LYRICS_PANEL_HEIGHT_DP * 3f
        assertTrue(
            "short screen must preserve minimum readable panel height: actual=${shortScreen.rightPanelBottom - shortScreen.rightPanelTop}",
            shortScreen.rightPanelBottom - shortScreen.rightPanelTop >= minReadableH - 1f,
        )
        assertEquals("short screen must keep exact 3:4 ratio", 0.75f, shortScreen.coverWidth / shortScreen.coverCoreHeight, 0.005f)
        assertTrue("short screen shrunk cover must be centered", shortScreen.coverLeft > 10f)
        assertEquals(shortScreen.coverLeft, 1080f - (shortScreen.coverLeft + shortScreen.coverWidth), 0.5f)

        // 进退场插值单调连续。
        val mid = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 1200f,
            canvasHeight = 2670f,
            cutoutLeft = 0f,
            cutoutRight = 0f,
            density = 3f,
            fullHeightFraction = 0.5f,
            coverAspectRatio = 0.75f,
            cutoutTop = 140f,
            cutoutBottom = 0f,
            isAnimatedCoverSource = true,
        )
        val std = StandbyAodPolicy.resolveLayoutMetrics(
            canvasWidth = 1200f,
            canvasHeight = 2670f,
            cutoutLeft = 0f,
            cutoutRight = 0f,
            density = 3f,
            fullHeightFraction = 0f,
            coverAspectRatio = 0.75f,
            cutoutTop = 140f,
            cutoutBottom = 0f,
            isAnimatedCoverSource = true,
        )
        assertEquals((std.rightPanelTop + dynamic.rightPanelTop) * 0.5f, mid.rightPanelTop, 0.01f)
    }
}
