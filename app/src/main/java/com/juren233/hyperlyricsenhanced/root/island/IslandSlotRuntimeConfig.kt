package com.juren233.hyperlyricsenhanced.root.island

import com.juren233.hyperlyricsenhanced.common.FloatPreferences
import android.content.SharedPreferences
import android.view.View
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.IslandLyricPosition
import com.juren233.hyperlyricsenhanced.common.IslandSideLength
import com.juren233.hyperlyricsenhanced.common.IslandNextLineMode
import com.juren233.hyperlyricsenhanced.common.IslandFontWeightMode
import com.juren233.hyperlyricsenhanced.common.LyricModeResolver
import com.juren233.hyperlyricsenhanced.root.utils.IslandSystemFontWeight
import com.juren233.hyperlyricsenhanced.common.lyric.AdjacentTranslationPolicy

internal data class IslandSlotRuntimeConfig(
    val activeMode: Int,
    val leftMode: Int,
    val rightMode: Int,
    val showAlbum: Boolean,
    val showRhythm: Boolean,
    val leftPaddingLeftDp: Int,
    val leftPaddingRightDp: Int,
    val rightPaddingLeftDp: Int,
    val rightPaddingRightDp: Int,
    val leftMaxWidthDp: Int,
    val rightMaxWidthDp: Int,
    val dynamicWidthEnabled: Boolean,
    val duetFixedLengthEnabled: Boolean,
    val pauseBehavior: Int,
    val forceNextSongAtEnd: Boolean,
    val nextSongDurationSeconds: Int,
    val nextSongPreviewStyle: Int,
    val nextSongPreviewPosition: Int,
    val nextSongPreviewWeight: Int,
    val textSizeSp: Int,
    val textSizeRatio: Float,
    val fontWeight: Int,
    val fontItalic: Boolean,
    val fadingEdgeLength: Int,
    val gradientProgress: Boolean,
    val leftLyricPosition: Int,
    val rightLyricPosition: Int,
    val centerGroupVocals: Boolean,
    val lyricAnimationEnabled: Boolean,
    val lyricAnimationId: String,
    val switchAnimRate: String,
    val switchAnimCustomRate: Float,
    val lyricMarqueeEnabled: Boolean,
    val lyricMarqueeSpeed: Int,
    val lyricMarqueeDelay: Int,
    val lyricMarqueeLoopDelay: Int,
    val lyricMarqueeInfinite: Boolean,
    val lyricMarqueeStopEnd: Boolean,
    val metadataMarqueeEnabled: Boolean,
    val metadataMarqueeSpeed: Int,
    val metadataMarqueeDelay: Int,
    val metadataMarqueeLoopDelay: Int,
    val metadataMarqueeInfinite: Boolean,
    val syllableRelative: Boolean,
    val syllableHighlight: Boolean,
    val translationDisplayMode: Int,
    val translationFallback: Boolean,
    val translationOnly: Boolean,
    val swapTranslation: Boolean,
    val nextLyricLine: Boolean,
    val adjacentBackgroundTranslation: Boolean,
    val extractCoverTextColor: Boolean,
    val extractCoverTextGradient: Boolean,
    val customTextColorEnabled: Boolean,
    val customTextColor: Int,
    val monetTextColorEnabled: Boolean,
    val statusBarTextColorEnabled: Boolean = RootConstants.DEFAULT_HOOK_STATUS_BAR_TEXT_COLOR,
    /** 封面样式「应用 logo」的着色方式（ISLAND_APP_LOGO_TINT_*）。 */
    val appLogoTintMode: Int = RootConstants.DEFAULT_HOOK_ISLAND_APP_LOGO_TINT_MODE,
    val appLogoCustomColor: Int = RootConstants.DEFAULT_HOOK_ISLAND_APP_LOGO_CUSTOM_COLOR,
    val customFontPath: String,
    val narrowLatinFont: Boolean,
    val wordMotionEnabled: Boolean,
    val wordMotionCjkLift: Float,
    val wordMotionCjkWave: Float,
    val wordMotionLatinLift: Float,
    val wordMotionLatinWave: Float,
    val dynamicLimitEnabled: Boolean = false,
    val shortLyricSongInfo: Boolean = RootConstants.DEFAULT_HOOK_ISLAND_SHORT_LYRIC_SONG_INFO,
    val interludeMinimalDisplay: Boolean = RootConstants.DEFAULT_HOOK_ISLAND_INTERLUDE_MINIMAL_DISPLAY,
    val interludeMinimalRight: Int = RootConstants.DEFAULT_HOOK_ISLAND_INTERLUDE_MINIMAL_RIGHT,
    /** 「歌曲信息」状态下右侧歌名与歌手的位置（居中 / 靠右）。 */
    val songInfoPosition: Int = RootConstants.DEFAULT_HOOK_ISLAND_PURE_MUSIC_SONG_INFO_POSITION,
    /** 选了「歌曲信息」且其「音频律动」开关开启：「歌曲信息」状态下显示律动，不论「音频律动常驻」。 */
    val songInfoRhythm: Boolean = false,
    /**
     * 此刻处于「无歌词音乐期间音乐岛状态 = 歌曲信息」：选了该项且当前歌曲确定无歌词或判为纯音乐
     * （[IslandPureMusicGate.state]，找词期间不生效）。左槽清空、封面显示、右槽显示歌名与歌手两行。
     * 属于运行时状态，[from] 每次取用都重新判定，变化时重建配置。
     */
    val songInfoDisplay: Boolean = false,
    /** 全岛滚动时下一句歌词的位置（第二行 / 右侧）；是否显示由所有模式共用的 [nextLyricLine] 决定。 */
    val fullIslandNextLinePosition: Int = IslandNextLineMode.DEFAULT_FULL_ISLAND_POSITION,
    val fontWeightMode: Int = IslandFontWeightMode.CUSTOM,
    val systemFontWeight: IslandSystemFontWeight.State? = null,
) {
    val nextLineEnabled: Boolean
        get() = nextLyricLine

    val nextLineOnRight: Boolean
        get() = isFullIslandMode && nextLyricLine && fullIslandNextLinePosition == IslandNextLineMode.RIGHT

    val translationDisplay: Boolean
        get() = translationDisplayMode != RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_OFF

    /** 「右侧显示」选了音频律动或同时显示：极简显示期间显示律动，不论「音频律动常驻」是否开启。 */
    private val interludeMinimalShowsRhythm: Boolean
        get() = interludeMinimalRight != RootConstants.ISLAND_INTERLUDE_MINIMAL_RIGHT_DOTS

    /**
     * 极简显示只看开关与是否处于前奏/间奏，不要求封面或常驻律动开启（用户 2026-11-15 确认）：
     * 歌词槽的倒计时圆点或「右侧显示」带出的律动保留，岛上不会只剩空白。
     */
    fun usesInterludeMinimalDisplay(interludeActive: Boolean): Boolean =
        interludeMinimalDisplay && interludeActive

    /** 极简显示（间奏极简或「歌曲信息」状态）：左侧封面总是显示，非指示器槽位清空。 */
    fun usesMinimalDisplay(interludeActive: Boolean): Boolean =
        songInfoDisplay || usesInterludeMinimalDisplay(interludeActive)

    /** 极简显示期间「右侧显示」选了音频律动：倒计时圆点在此期间隐藏。 */
    fun hidesInterludeDots(interludeActive: Boolean): Boolean =
        usesInterludeMinimalDisplay(interludeActive) &&
            interludeMinimalRight == RootConstants.ISLAND_INTERLUDE_MINIMAL_RIGHT_RHYTHM

    /**
     * 音频律动此刻是否可见：间奏极简显示期间只看「右侧显示」（倒计时圆点时隐藏，音频律动或同时显示时显示），
     * 「歌曲信息」状态看「音频律动常驻」或该状态自己的「音频律动」开关，其余时间看「音频律动常驻」。
     */
    fun rhythmVisible(interludeActive: Boolean): Boolean = when {
        songInfoDisplay -> showRhythm || songInfoRhythm
        usesInterludeMinimalDisplay(interludeActive) -> interludeMinimalShowsRhythm
        else -> showRhythm
    }

    /**
     * 左侧封面此刻是否可见：「音频封面」开启时始终显示；关闭时极简显示期间（含「歌曲信息」状态）也显示
     * （用户 2026-11-15 要求）。
     */
    fun albumVisible(interludeActive: Boolean): Boolean =
        showAlbum || usesMinimalDisplay(interludeActive)

    /**
     * 律动可能出现在岛上（常驻，极简显示期间按「右侧显示」出现，或「歌曲信息」状态按其开关出现）：
     * 律动取色据此决定是否生效。
     */
    val rhythmMayShow: Boolean
        get() = showRhythm || (interludeMinimalDisplay && interludeMinimalShowsRhythm) || songInfoRhythm

    val isSingleSideMode: Boolean
        get() = activeMode == RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE

    val isFullIslandMode: Boolean
        get() = activeMode == RootConstants.HOOK_LYRIC_MODE_FULL_ISLAND

    val shouldSplitSeparatedLyrics: Boolean
        get() = isSeparatedMode && shouldInjectLeft && shouldInjectRight

    val isSeparatedMode: Boolean
        get() = activeMode == RootConstants.HOOK_LYRIC_MODE_SEPARATED

    val usesBothLyricSlots: Boolean
        get() = isFullIslandMode || isSeparatedMode

    val usesSpaceGateView: Boolean
        get() = isFullIslandMode

    fun lyricPosition(isLeft: Boolean): Int = if (isLeft) leftLyricPosition else rightLyricPosition

    // 全岛共用连续文本带；对半分离的两槽可独立对齐，渲染器仅对不溢出的行生效。
    // 「歌曲信息」状态下两槽各自独立（全岛模式同样），右槽按「歌曲信息位置」，左槽已清空。
    fun centerLyric(isLeft: Boolean): Boolean =
        if (songInfoDisplay) !isLeft && IslandLyricPosition.centers(songInfoPosition)
        else !isFullIslandMode && IslandLyricPosition.centers(lyricPosition(isLeft))

    fun rightAlignLyric(isLeft: Boolean): Boolean =
        if (songInfoDisplay) !isLeft && IslandLyricPosition.alignsRight(songInfoPosition)
        else !isFullIslandMode && IslandLyricPosition.alignsRight(lyricPosition(isLeft))

    /**
     * Horizontal placement for content-width slots. Apply this at both the
     * injected wrapper and the native module boundary: aligning only the inner
     * wrapper cannot override the right native module's END layout gravity.
     */
    fun wrapperHorizontalGravity(isLeft: Boolean): Int = when {
        centerLyric(isLeft) -> android.view.Gravity.CENTER_HORIZONTAL
        rightAlignLyric(isLeft) -> android.view.Gravity.END
        else -> android.view.Gravity.START
    }

    /**
     * 动态长度下歌词槽的行级对唱锚点：位置偏好为「默认」时，行级右对唱
     * （isAlignedRight）必须把 wrapper 与原生模块整体锚到 END 才可见——
     * 原生机型公式把左右 area 镜像成等宽，多出的镜像余量在 wrapper 之外，
     * 行内偏移够不到（160169 真机：42px 模块内部 + 27px area 余量全部留在右侧）。
     * 只在歌词槽（模式 7）且用户未显式选居中/靠右时生效；读「已绑定行」，
     * 淡出窗口内保持旧句方向，与内容同点落地。
     */
    fun wrapperHorizontalGravity(isLeft: Boolean, duetLineAlignedRight: Boolean?): Int {
        val base = wrapperHorizontalGravity(isLeft)
        // 双槽歌词由模式固定左右槽的位置，不再让单槽对唱锚点移动任一侧 wrapper。
        if (usesBothLyricSlots) return base
        if (duetLineAlignedRight != true || !dynamicWidthEnabled) return base
        if (centerLyric(isLeft) || rightAlignLyric(isLeft)) return base
        val isLyricSlot = (if (isLeft) leftMode else rightMode) == 7
        return if (isLyricSlot) android.view.Gravity.END else base
    }

    val groupVocalCenteringEnabled: Boolean
        get() = IslandLyricPosition.supportsGroupVocalCentering(
            lyricMode = activeMode,
            leftContent = leftMode,
            rightContent = rightMode
        )

    /** 换句动画速率倍率（各样式内置时长为 1x），仅用于歌词切换动画的出/入段缩放。 */
    val switchAnimRateFactor: Float
        get() = RootConstants.resolveSwitchAnimRateFactor(switchAnimRate, switchAnimCustomRate)

    val styleSignature: String by lazy(LazyThreadSafetyMode.PUBLICATION) {
        listOf(
            activeMode,
            shortLyricSongInfo,
            textSizeSp,
            dynamicWidthEnabled,
            duetFixedLengthEnabled,
            dynamicLimitEnabled,
            textSizeRatio,
            fontWeight,
            fontWeightMode,
            systemFontWeight,
            fontItalic,
            fadingEdgeLength,
            gradientProgress,
            leftLyricPosition,
            rightLyricPosition,
            songInfoPosition,
            songInfoRhythm,
            songInfoDisplay,
            centerGroupVocals,
            lyricAnimationEnabled,
            lyricAnimationId,
            switchAnimRate,
            switchAnimCustomRate,
            lyricMarqueeEnabled,
            lyricMarqueeSpeed,
            lyricMarqueeDelay,
            lyricMarqueeLoopDelay,
            lyricMarqueeInfinite,
            lyricMarqueeStopEnd,
            metadataMarqueeEnabled,
            metadataMarqueeSpeed,
            metadataMarqueeDelay,
            metadataMarqueeLoopDelay,
            metadataMarqueeInfinite,
            syllableRelative,
            syllableHighlight,
            translationDisplayMode,
            translationFallback,
            translationOnly,
            swapTranslation,
            nextLyricLine,
            fullIslandNextLinePosition,
            adjacentBackgroundTranslation,
            forceNextSongAtEnd,
            nextSongDurationSeconds,
            nextSongPreviewStyle,
            nextSongPreviewPosition,
            nextSongPreviewWeight,
            extractCoverTextColor,
            extractCoverTextGradient,
            customTextColorEnabled,
            customTextColor,
            monetTextColorEnabled,
            statusBarTextColorEnabled,
            appLogoTintMode,
            appLogoCustomColor,
            customFontPath,
            narrowLatinFont,
            wordMotionEnabled,
            wordMotionCjkLift,
            wordMotionCjkWave,
            wordMotionLatinLift,
            wordMotionLatinWave
        ).joinToString("|")
    }

    fun modeForTag(tag: String): Int {
        return if (tag == IslandProbeUtils.LEFT_TEST_VIEW_TAG) leftMode else rightMode
    }

    val supportsAdjacentBackgroundTranslation: Boolean
        get() = AdjacentTranslationPolicy.isEligible(activeMode, leftMode, rightMode)

    val adjacentTranslationTargetIsLeft: Boolean?
        get() = AdjacentTranslationPolicy.targetIsLeft(leftMode, rightMode)

    val shouldInjectLeft: Boolean
        get() = (dynamicLimitEnabled || leftMaxWidthDp > 0) && (leftMode != 0 ||
            nextSongPreviewStyle == RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_FULL ||
            (
                nextSongPreviewStyle == RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_HALF &&
                    halfPreviewTargetIsLeft
                ) || (
            adjacentBackgroundTranslation &&
                supportsAdjacentBackgroundTranslation &&
                adjacentTranslationTargetIsLeft == true
            ))

    // 「歌曲信息」状态的歌名与歌手写在右槽：单侧模式右侧选了「无内容」时，只在该状态期间注入右槽。
    val shouldInjectRight: Boolean
        get() = (dynamicLimitEnabled || rightMaxWidthDp > 0) && (rightMode != 0 || songInfoDisplay ||
            nextSongPreviewStyle == RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_FULL ||
            (
                nextSongPreviewStyle == RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_HALF &&
                    !halfPreviewTargetIsLeft
                ) || (
            adjacentBackgroundTranslation &&
                supportsAdjacentBackgroundTranslation &&
                adjacentTranslationTargetIsLeft == false
            ))

    val nextSongPreviewEnabled: Boolean
        get() = nextSongPreviewStyle != RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_NONE

    val nextSongDurationMs: Long
        get() = resolveNextSongPreviewDurationMs(
            style = nextSongPreviewStyle,
            fullDurationSeconds = nextSongDurationSeconds
        )

    val shouldForceNextSongPreview: Boolean
        get() = resolveShouldForceNextSongPreview(
            style = nextSongPreviewStyle,
            fullForceEnabled = forceNextSongAtEnd
        )

    val halfPreviewTargetIsLeft: Boolean
        get() = resolveHalfPreviewTargetIsLeft(
            position = nextSongPreviewPosition,
            leftMode = leftMode,
            rightMode = rightMode
        )

    fun isLeftTag(tag: String): Boolean {
        return tag == IslandProbeUtils.LEFT_TEST_VIEW_TAG
    }

    fun isLeftParent(parentName: String): Boolean {
        return parentName.contains("1")
    }

    fun maxWidthDp(parentName: String): Int {
        return if (isLeftParent(parentName)) leftMaxWidthDp else rightMaxWidthDp
    }

    fun paddingLeftDp(parentName: String): Int {
        return if (isLeftParent(parentName)) leftPaddingLeftDp else rightPaddingLeftDp
    }

    /** 参数 rhythmVisible：音频律动此刻是否可见，极简显示期间可能临时隐藏（由 rhythmVisible(interludeActive) 得出）。 */
    fun paddingRightDp(parentName: String, rhythmVisible: Boolean = showRhythm): Int {
        val base = if (isLeftParent(parentName)) leftPaddingRightDp else rightPaddingRightDp
        // 律动图标与注入内容在模块内各自布局，间隔只能由内容包装层的右内边距提供。
        return if (!isLeftParent(parentName) && rhythmVisible) base + RHYTHM_TRAILING_GAP_DP else base
    }

    fun widthPx(rootView: View, parentName: String): Int? {
        val isLeft = isLeftParent(parentName)
        return contentWidthPx(rootView, IslandIconReservation.containerOf(rootView, parentName), isLeft)
    }

    /** 以文字容器当前的图标预留换算文字上限；[container] 为 null 时不扣预留。 */
    fun contentWidthPx(view: View, container: View?, isLeft: Boolean): Int? {
        val metrics = view.resources.displayMetrics
        val placed = if (isLeft) IslandSlotContentAssembler.isAlbumPlaced(this)
        else IslandSlotContentAssembler.isRhythmVisible(this)
        val reserved = IslandIconReservation.reservedPx(container, isLeft, placed)
        val limit = contentWidthPx(metrics.widthPixels, metrics.density, isLeft, reserved)
        if (!dynamicLimitEnabled && limit != null) {
            val budget = ((if (isLeft) leftMaxWidthDp else rightMaxWidthDp) * metrics.density).toInt()
            IslandIconReservation.debugLog(container, isLeft, placed, budget, reserved, limit)
        }
        return limit
    }

    /** [reservedPx]：本侧图标被原生预留的宽度，从单侧长度预算里扣除（自动模式不使用预算）。 */
    internal fun contentWidthPx(screenWidthPx: Int, density: Float, isLeft: Boolean, reservedPx: Int = 0): Int? {
        // Automatic mode uses a physical measurement bound; the native-result limiter
        // supplies the final status-bar-safe geometry, including cover and cutout space.
        if (dynamicLimitEnabled) return (screenWidthPx / 2).coerceAtLeast(1)
        val maxWidthDp = if (isLeft) leftMaxWidthDp else rightMaxWidthDp
        if (maxWidthDp <= 0) return null
        return IslandIconReservation.textLimitPx((maxWidthDp * density).toInt(), reservedPx)
    }

    fun paddingLeftPx(rootView: View, parentName: String): Int {
        return (paddingLeftDp(parentName) * rootView.resources.displayMetrics.density).toInt()
    }

    fun paddingRightPx(rootView: View, parentName: String, rhythmVisible: Boolean = showRhythm): Int {
        return (paddingRightDp(parentName, rhythmVisible) * rootView.resources.displayMetrics.density).toInt()
    }

    companion object {
        private val configCacheLock = Any()
        private var cachedConfig: IslandSlotRuntimeConfig? = null
        private var cachedPrefs: SharedPreferences? = null
        private var cachedVersion = -1L
        private val configVersion = java.util.concurrent.atomic.AtomicLong(0L)

        /** 设置、运行时覆盖或系统字重变化后调用；下一次 from() 会重建配置。 */
        fun invalidate() {
            configVersion.incrementAndGet()
        }

        fun from(prefs: SharedPreferences): IslandSlotRuntimeConfig {
            val version = configVersion.get()
            // 运行时状态随歌词可用性与当前歌曲变化，不经设置失效；每次取用都判定，与缓存不符时重建。
            val songInfoDisplay = IslandPureMusicGate.isSongInfoActive(prefs)
            synchronized(configCacheLock) {
                cachedConfig?.let { config ->
                    if (cachedVersion == version && cachedPrefs === prefs &&
                        config.songInfoDisplay == songInfoDisplay
                    ) return config
                }
            }
            val config = build(prefs, songInfoDisplay)
            synchronized(configCacheLock) {
                cachedConfig = config
                cachedPrefs = prefs
                cachedVersion = version
            }
            return config
        }

        /** 音频律动开启时，右槽注入内容与律动图标之间的固定间隔。 */
        internal const val RHYTHM_TRAILING_GAP_DP = 6

        internal fun resolveNextSongPreviewStyle(
            hasStoredStyle: Boolean,
            storedStyle: Int,
            legacyDurationSeconds: Int
        ): Int {
            if (!hasStoredStyle) {
                return if (legacyDurationSeconds > 0) {
                    RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_FULL
                } else {
                    RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_NONE
                }
            }
            return storedStyle.coerceIn(
                RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_NONE,
                RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_HALF
            )
        }

        internal fun resolveHalfPreviewTargetIsLeft(
            position: Int,
            leftMode: Int,
            rightMode: Int
        ): Boolean {
            return when (position) {
                RootConstants.ISLAND_NEXT_SONG_PREVIEW_POSITION_LEFT -> true
                RootConstants.ISLAND_NEXT_SONG_PREVIEW_POSITION_RIGHT -> false
                else -> when {
                    leftMode == 7 && rightMode != 7 -> false
                    rightMode == 7 && leftMode != 7 -> true
                    else -> true
                }
            }
        }

        internal fun resolveNextSongPreviewDurationMs(
            style: Int,
            fullDurationSeconds: Int
        ): Long {
            return when (style) {
                RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_FULL,
                RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_HALF -> {
                    val seconds = fullDurationSeconds.takeIf { it > 0 }
                        ?: RootConstants.DEFAULT_HOOK_ISLAND_NEXT_SONG_DURATION
                    seconds * 1_000L
                }
                else -> 0L
            }
        }

        internal fun resolveShouldForceNextSongPreview(
            style: Int,
            fullForceEnabled: Boolean
        ): Boolean {
            return when (style) {
                RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_FULL,
                RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_HALF -> fullForceEnabled
                else -> false
            }
        }

        private fun build(prefs: SharedPreferences, songInfoDisplay: Boolean): IslandSlotRuntimeConfig {
            val dynamicLimitEnabled = runtimeBoolean(prefs,
                RootConstants.KEY_HOOK_ISLAND_DYNAMIC_LIMIT,
                RootConstants.DEFAULT_HOOK_ISLAND_DYNAMIC_LIMIT)
            // 自动模式下不读手动长度。
            val sideLengthDp = if (dynamicLimitEnabled) 0 else resolveSideLengthDp(prefs)
            // 横屏状态只换模式（方向变化时由 IslandOrientationState 让缓存失效）。
            val activeMode = LyricModeResolver.effective(
                portraitMode = runtimeInt(
                    prefs,
                    RootConstants.KEY_HOOK_LYRIC_MODE,
                    RootConstants.DEFAULT_HOOK_LYRIC_MODE
                ),
                landscapeMode = runtimeInt(
                    prefs,
                    RootConstants.KEY_HOOK_LYRIC_MODE_LANDSCAPE,
                    RootConstants.DEFAULT_HOOK_LYRIC_MODE_LANDSCAPE
                ),
                isLandscape = IslandOrientationState.isLandscape,
            )
            val nextSongDurationSeconds = prefs.getInt(
                RootConstants.KEY_HOOK_ISLAND_NEXT_SONG_DURATION,
                RootConstants.DEFAULT_HOOK_ISLAND_NEXT_SONG_DURATION
            ).coerceIn(0, 5)
            val storedNextSongPreviewStyle = prefs.getInt(
                RootConstants.KEY_HOOK_ISLAND_NEXT_SONG_PREVIEW_STYLE,
                Int.MIN_VALUE
            )
            return IslandSlotRuntimeConfig(
                activeMode = activeMode,
                shortLyricSongInfo = runtimeBoolean(
                    prefs,
                    RootConstants.KEY_HOOK_ISLAND_SHORT_LYRIC_SONG_INFO,
                    RootConstants.DEFAULT_HOOK_ISLAND_SHORT_LYRIC_SONG_INFO,
                ),
                interludeMinimalDisplay = runtimeBoolean(
                    prefs,
                    RootConstants.KEY_HOOK_ISLAND_INTERLUDE_MINIMAL_DISPLAY,
                    RootConstants.DEFAULT_HOOK_ISLAND_INTERLUDE_MINIMAL_DISPLAY,
                ),
                interludeMinimalRight = runtimeInt(
                    prefs,
                    RootConstants.KEY_HOOK_ISLAND_INTERLUDE_MINIMAL_RIGHT,
                    RootConstants.DEFAULT_HOOK_ISLAND_INTERLUDE_MINIMAL_RIGHT,
                ),
                songInfoPosition = runtimeInt(
                    prefs,
                    RootConstants.KEY_HOOK_ISLAND_PURE_MUSIC_SONG_INFO_POSITION,
                    RootConstants.DEFAULT_HOOK_ISLAND_PURE_MUSIC_SONG_INFO_POSITION,
                ),
                songInfoRhythm = runtimeInt(
                    prefs,
                    RootConstants.KEY_HOOK_ISLAND_PURE_MUSIC_MODE,
                    RootConstants.DEFAULT_HOOK_ISLAND_PURE_MUSIC_MODE,
                ) == RootConstants.ISLAND_PURE_MUSIC_MODE_SONG_INFO && runtimeBoolean(
                    prefs,
                    RootConstants.KEY_HOOK_ISLAND_PURE_MUSIC_SONG_INFO_RHYTHM,
                    RootConstants.DEFAULT_HOOK_ISLAND_PURE_MUSIC_SONG_INFO_RHYTHM,
                ),
                songInfoDisplay = songInfoDisplay,
                leftMode = if (activeMode == RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE) runtimeInt(
                    prefs,
                    RootConstants.KEY_HOOK_ISLAND_CONTENT_LEFT,
                    RootConstants.DEFAULT_HOOK_ISLAND_CONTENT_LEFT
                ) else 7,
                rightMode = if (activeMode == RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE) runtimeInt(
                    prefs,
                    RootConstants.KEY_HOOK_ISLAND_CONTENT_RIGHT,
                    RootConstants.DEFAULT_HOOK_ISLAND_CONTENT_RIGHT
                ) else 7,
                showAlbum = prefs.getBoolean(RootConstants.KEY_HOOK_ISLAND_LEFT_ALBUM, RootConstants.DEFAULT_HOOK_ISLAND_LEFT_ALBUM),
                showRhythm = prefs.getBoolean(RootConstants.KEY_HOOK_ISLAND_RIGHT_ICON, RootConstants.DEFAULT_HOOK_ISLAND_RIGHT_ICON),
                leftPaddingLeftDp = prefs.getInt(RootConstants.KEY_HOOK_ISLAND_LEFT_PADDING_LEFT, RootConstants.DEFAULT_HOOK_ISLAND_LEFT_PADDING_LEFT),
                leftPaddingRightDp = prefs.getInt(RootConstants.KEY_HOOK_ISLAND_LEFT_PADDING_RIGHT, RootConstants.DEFAULT_HOOK_ISLAND_LEFT_PADDING_RIGHT),
                rightPaddingLeftDp = prefs.getInt(RootConstants.KEY_HOOK_ISLAND_RIGHT_PADDING_LEFT, RootConstants.DEFAULT_HOOK_ISLAND_RIGHT_PADDING_LEFT),
                rightPaddingRightDp = prefs.getInt(RootConstants.KEY_HOOK_ISLAND_RIGHT_PADDING_RIGHT, RootConstants.DEFAULT_HOOK_ISLAND_RIGHT_PADDING_RIGHT),
                // Do not even read manual lengths while automatic control is active.
                leftMaxWidthDp = sideLengthDp,
                rightMaxWidthDp = sideLengthDp,
                dynamicLimitEnabled = dynamicLimitEnabled,
                dynamicWidthEnabled = prefs.getBoolean(RootConstants.KEY_HOOK_ISLAND_DYNAMIC_WIDTH, RootConstants.DEFAULT_HOOK_ISLAND_DYNAMIC_WIDTH),
                duetFixedLengthEnabled = prefs.getBoolean(
                    RootConstants.KEY_HOOK_ISLAND_DUET_FIXED_LENGTH,
                    RootConstants.DEFAULT_HOOK_ISLAND_DUET_FIXED_LENGTH
                ),
                pauseBehavior = prefs.getInt(RootConstants.KEY_HOOK_ISLAND_BEHAVIOR_AFTER_PAUSE, RootConstants.DEFAULT_HOOK_ISLAND_BEHAVIOR_AFTER_PAUSE),
                forceNextSongAtEnd = prefs.getBoolean(
                    RootConstants.KEY_HOOK_ISLAND_FORCE_NEXT_SONG_AT_END,
                    RootConstants.DEFAULT_HOOK_ISLAND_FORCE_NEXT_SONG_AT_END
                ),
                nextSongDurationSeconds = nextSongDurationSeconds,
                nextSongPreviewStyle = resolveNextSongPreviewStyle(
                    hasStoredStyle = storedNextSongPreviewStyle != Int.MIN_VALUE,
                    storedStyle = storedNextSongPreviewStyle,
                    legacyDurationSeconds = nextSongDurationSeconds
                ),
                nextSongPreviewPosition = prefs.getInt(
                    RootConstants.KEY_HOOK_ISLAND_NEXT_SONG_PREVIEW_POSITION,
                    RootConstants.DEFAULT_HOOK_ISLAND_NEXT_SONG_PREVIEW_POSITION
                ).coerceIn(
                    RootConstants.ISLAND_NEXT_SONG_PREVIEW_POSITION_OTHER_SIDE,
                    RootConstants.ISLAND_NEXT_SONG_PREVIEW_POSITION_RIGHT
                ),
                nextSongPreviewWeight = prefs.getInt(
                    RootConstants.KEY_HOOK_ISLAND_NEXT_SONG_PREVIEW_WEIGHT,
                    RootConstants.DEFAULT_HOOK_ISLAND_NEXT_SONG_PREVIEW_WEIGHT
                ).coerceIn(
                    RootConstants.ISLAND_NEXT_SONG_PREVIEW_WEIGHT_TOP,
                    RootConstants.ISLAND_NEXT_SONG_PREVIEW_WEIGHT_BOTTOM
                ),
                textSizeSp = prefs.getInt(RootConstants.KEY_HOOK_TEXT_SIZE, RootConstants.DEFAULT_HOOK_TEXT_SIZE),
                textSizeRatio = FloatPreferences.read(prefs, RootConstants.KEY_HOOK_TEXT_SIZE_RATIO, RootConstants.DEFAULT_HOOK_TEXT_SIZE_RATIO),
                fontWeight = runtimeInt(prefs, RootConstants.KEY_HOOK_FONT_WEIGHT, RootConstants.DEFAULT_HOOK_FONT_WEIGHT),
                fontWeightMode = IslandRuntimePreferenceReader.getFontWeightMode(prefs),
                systemFontWeight = IslandSystemFontWeight.state.takeIf {
                    IslandRuntimePreferenceReader.getFontWeightMode(prefs) == IslandFontWeightMode.SYSTEM
                },
                fontItalic = prefs.getBoolean(RootConstants.KEY_HOOK_FONT_ITALIC, RootConstants.DEFAULT_HOOK_FONT_ITALIC),
                fadingEdgeLength = prefs.getInt(RootConstants.KEY_HOOK_FADING_EDGE_LENGTH, RootConstants.DEFAULT_HOOK_FADING_EDGE_LENGTH),
                gradientProgress = prefs.getBoolean(RootConstants.KEY_HOOK_GRADIENT_PROGRESS, RootConstants.DEFAULT_HOOK_GRADIENT_PROGRESS),
                leftLyricPosition = resolveSideLyricPosition(
                    prefs = prefs,
                    key = RootConstants.KEY_HOOK_ISLAND_LEFT_LYRIC_POSITION
                ),
                rightLyricPosition = resolveSideLyricPosition(
                    prefs = prefs,
                    key = RootConstants.KEY_HOOK_ISLAND_RIGHT_LYRIC_POSITION
                ),
                centerGroupVocals = runtimeBoolean(
                    prefs,
                    RootConstants.KEY_HOOK_CENTER_GROUP_VOCALS,
                    RootConstants.DEFAULT_HOOK_CENTER_GROUP_VOCALS
                ),
                lyricAnimationEnabled = prefs.getBoolean(RootConstants.KEY_HOOK_ANIM_ENABLE, RootConstants.DEFAULT_HOOK_ANIM_ENABLE),
                lyricAnimationId = prefs.getString(RootConstants.KEY_HOOK_ANIM_ID, RootConstants.DEFAULT_HOOK_ANIM_ID) ?: RootConstants.DEFAULT_HOOK_ANIM_ID,
                switchAnimRate = prefs.getString(RootConstants.KEY_HOOK_SWITCH_ANIM_RATE, RootConstants.DEFAULT_HOOK_SWITCH_ANIM_RATE) ?: RootConstants.DEFAULT_HOOK_SWITCH_ANIM_RATE,
                switchAnimCustomRate = FloatPreferences.read(prefs, RootConstants.KEY_HOOK_SWITCH_ANIM_CUSTOM_RATE, RootConstants.DEFAULT_HOOK_SWITCH_ANIM_CUSTOM_RATE),
                lyricMarqueeEnabled = prefs.getBoolean(RootConstants.KEY_HOOK_MARQUEE_MODE, RootConstants.DEFAULT_HOOK_MARQUEE_MODE),
                lyricMarqueeSpeed = prefs.getInt(RootConstants.KEY_HOOK_MARQUEE_SPEED, RootConstants.DEFAULT_HOOK_MARQUEE_SPEED),
                lyricMarqueeDelay = prefs.getInt(RootConstants.KEY_HOOK_MARQUEE_DELAY, RootConstants.DEFAULT_HOOK_MARQUEE_DELAY),
                lyricMarqueeLoopDelay = prefs.getInt(RootConstants.KEY_HOOK_MARQUEE_LOOP_DELAY, RootConstants.DEFAULT_HOOK_MARQUEE_LOOP_DELAY),
                lyricMarqueeInfinite = prefs.getBoolean(RootConstants.KEY_HOOK_MARQUEE_INFINITE, RootConstants.DEFAULT_HOOK_MARQUEE_INFINITE),
                lyricMarqueeStopEnd = prefs.getBoolean(RootConstants.KEY_HOOK_MARQUEE_STOP_END, RootConstants.DEFAULT_HOOK_MARQUEE_STOP_END),
                metadataMarqueeEnabled = prefs.getBoolean(RootConstants.KEY_HOOK_MARQUEE_METADATA_MODE, RootConstants.DEFAULT_HOOK_MARQUEE_METADATA_MODE),
                metadataMarqueeSpeed = prefs.getInt(RootConstants.KEY_HOOK_MARQUEE_METADATA_SPEED, RootConstants.DEFAULT_HOOK_MARQUEE_METADATA_SPEED),
                metadataMarqueeDelay = prefs.getInt(RootConstants.KEY_HOOK_MARQUEE_METADATA_DELAY, RootConstants.DEFAULT_HOOK_MARQUEE_METADATA_DELAY),
                metadataMarqueeLoopDelay = prefs.getInt(RootConstants.KEY_HOOK_MARQUEE_METADATA_LOOP_DELAY, RootConstants.DEFAULT_HOOK_MARQUEE_METADATA_LOOP_DELAY),
                metadataMarqueeInfinite = prefs.getBoolean(RootConstants.KEY_HOOK_MARQUEE_METADATA_INFINITE, RootConstants.DEFAULT_HOOK_MARQUEE_METADATA_INFINITE),
                syllableRelative = prefs.getBoolean(RootConstants.KEY_HOOK_SYLLABLE_RELATIVE, RootConstants.DEFAULT_HOOK_SYLLABLE_RELATIVE),
                syllableHighlight = prefs.getBoolean(RootConstants.KEY_HOOK_SYLLABLE_HIGHLIGHT, RootConstants.DEFAULT_HOOK_SYLLABLE_HIGHLIGHT),
                translationDisplayMode = com.juren233.hyperlyricsenhanced.root.utils.TranslationHelper.getTranslationDisplayMode(prefs),
                translationFallback = com.juren233.hyperlyricsenhanced.root.utils.TranslationHelper.isTranslationFallback(prefs),
                translationOnly = prefs.getBoolean(RootConstants.KEY_HOOK_TRANSLATION_ONLY, RootConstants.DEFAULT_HOOK_TRANSLATION_ONLY),
                swapTranslation = prefs.getBoolean(RootConstants.KEY_HOOK_SWAP_TRANSLATION, RootConstants.DEFAULT_HOOK_SWAP_TRANSLATION),
                nextLyricLine = runtimeBoolean(
                    prefs,
                    RootConstants.KEY_HOOK_NEXT_LYRIC_LINE,
                    RootConstants.DEFAULT_HOOK_NEXT_LYRIC_LINE,
                ),
                fullIslandNextLinePosition = IslandNextLineMode.resolvePosition(
                    runtimeInt(prefs, RootConstants.KEY_HOOK_ISLAND_FULL_NEXT_LINE_POSITION, IslandNextLineMode.UNSPECIFIED),
                    runtimeInt(prefs, RootConstants.KEY_HOOK_ISLAND_NEXT_LINE_MODE, IslandNextLineMode.UNSPECIFIED),
                ),
                adjacentBackgroundTranslation = prefs.getBoolean(RootConstants.KEY_HOOK_ADJACENT_BACKGROUND_TRANSLATION, RootConstants.DEFAULT_HOOK_ADJACENT_BACKGROUND_TRANSLATION),
                extractCoverTextColor = runtimeBoolean(
                    prefs,
                    RootConstants.KEY_HOOK_EXTRACT_COVER_TEXT_COLOR,
                    RootConstants.DEFAULT_HOOK_EXTRACT_COVER_TEXT_COLOR
                ),
                extractCoverTextGradient = runtimeBoolean(
                    prefs,
                    RootConstants.KEY_HOOK_EXTRACT_COVER_TEXT_GRADIENT,
                    RootConstants.DEFAULT_HOOK_EXTRACT_COVER_TEXT_GRADIENT
                ),
                customTextColorEnabled = runtimeBoolean(
                    prefs,
                    RootConstants.KEY_HOOK_CUSTOM_TEXT_COLOR_ENABLED,
                    RootConstants.DEFAULT_HOOK_CUSTOM_TEXT_COLOR_ENABLED
                ),
                customTextColor = IslandRuntimePreferenceReader.getInt(
                    prefs,
                    RootConstants.KEY_HOOK_CUSTOM_TEXT_COLOR,
                    RootConstants.DEFAULT_HOOK_CUSTOM_TEXT_COLOR
                ),
                monetTextColorEnabled = runtimeBoolean(
                    prefs,
                    RootConstants.KEY_HOOK_MONET_TEXT_COLOR,
                    RootConstants.DEFAULT_HOOK_MONET_TEXT_COLOR
                ),
                statusBarTextColorEnabled = runtimeBoolean(
                    prefs,
                    RootConstants.KEY_HOOK_STATUS_BAR_TEXT_COLOR,
                    RootConstants.DEFAULT_HOOK_STATUS_BAR_TEXT_COLOR,
                ),
                appLogoTintMode = runtimeInt(
                    prefs,
                    RootConstants.KEY_HOOK_ISLAND_APP_LOGO_TINT_MODE,
                    RootConstants.DEFAULT_HOOK_ISLAND_APP_LOGO_TINT_MODE,
                ).coerceIn(RootConstants.ISLAND_APP_LOGO_TINT_FOLLOW_LYRIC, RootConstants.ISLAND_APP_LOGO_TINT_MAX),
                appLogoCustomColor = runtimeInt(
                    prefs,
                    RootConstants.KEY_HOOK_ISLAND_APP_LOGO_CUSTOM_COLOR,
                    RootConstants.DEFAULT_HOOK_ISLAND_APP_LOGO_CUSTOM_COLOR,
                ),
                customFontPath = prefs.getString(RootConstants.KEY_HOOK_CUSTOM_FONT_PATH, null).orEmpty(),
                narrowLatinFont = prefs.getBoolean(
                    RootConstants.KEY_HOOK_NARROW_LATIN_FONT,
                    RootConstants.DEFAULT_HOOK_NARROW_LATIN_FONT
                ),
                wordMotionEnabled = prefs.getBoolean(RootConstants.KEY_HOOK_WORD_MOTION_ENABLED, RootConstants.DEFAULT_HOOK_WORD_MOTION_ENABLED),
                wordMotionCjkLift = FloatPreferences.read(prefs, RootConstants.KEY_HOOK_WORD_MOTION_CJK_LIFT, RootConstants.DEFAULT_HOOK_WORD_MOTION_CJK_LIFT),
                wordMotionCjkWave = FloatPreferences.read(prefs, RootConstants.KEY_HOOK_WORD_MOTION_CJK_WAVE, RootConstants.DEFAULT_HOOK_WORD_MOTION_CJK_WAVE),
                wordMotionLatinLift = FloatPreferences.read(prefs, RootConstants.KEY_HOOK_WORD_MOTION_LATIN_LIFT, RootConstants.DEFAULT_HOOK_WORD_MOTION_LATIN_LIFT),
                wordMotionLatinWave = FloatPreferences.read(prefs, RootConstants.KEY_HOOK_WORD_MOTION_LATIN_WAVE, RootConstants.DEFAULT_HOOK_WORD_MOTION_LATIN_WAVE)
            )
        }

    private fun resolveSideLyricPosition(
        prefs: SharedPreferences,
        key: String
    ): Int {
        val legacyGlobalPosition = IslandLyricPosition.resolve(
            storedPosition = runtimeInt(
                prefs,
                RootConstants.KEY_HOOK_LYRIC_POSITION,
                Int.MIN_VALUE
            )
                .takeUnless { it == Int.MIN_VALUE },
            legacyCenterEnabled = runtimeBoolean(
                prefs,
                RootConstants.KEY_HOOK_CENTER_LYRIC,
                RootConstants.DEFAULT_HOOK_CENTER_LYRIC
            )
        )
        return IslandLyricPosition.resolveSide(
            storedSidePosition = runtimeInt(prefs, key, Int.MIN_VALUE)
                .takeUnless { it == Int.MIN_VALUE },
            legacyGlobalPosition = legacyGlobalPosition,
            legacyCenterEnabled = false
        )
    }

    /** 单侧长度：新键优先，没有时由旧左右文字上限推出（升级后 App 尚未打开、迁移未落盘的窗口期）。 */
    private fun resolveSideLengthDp(prefs: SharedPreferences): Int {
        fun stored(key: String): Int? = runtimeInt(prefs, key, ABSENT_PREFERENCE).takeIf { it >= 0 }
        return IslandSideLength.resolve(
            stored = stored(RootConstants.KEY_HOOK_ISLAND_SIDE_LENGTH),
            legacyLeft = stored(RootConstants.KEY_HOOK_ISLAND_LEFT_CONTENT_MAX_WIDTH),
            legacyRight = stored(RootConstants.KEY_HOOK_ISLAND_RIGHT_CONTENT_MAX_WIDTH),
        )
    }

    private const val ABSENT_PREFERENCE = -1

    private fun runtimeInt(
        prefs: SharedPreferences,
        key: String,
        default: Int
    ): Int = IslandRuntimePreferenceOverrides.getInt(
        key,
        prefs.getInt(key, default)
    )

    private fun runtimeBoolean(
        prefs: SharedPreferences,
        key: String,
        default: Boolean
    ): Boolean = IslandRuntimePreferenceReader.getBoolean(prefs, key, default)
}
}
