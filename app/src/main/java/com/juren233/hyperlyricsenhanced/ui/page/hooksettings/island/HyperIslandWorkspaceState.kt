/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island

import android.content.SharedPreferences
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.IslandMusicWaveColorMode
import com.juren233.hyperlyricsenhanced.common.IslandNextLineMode
import com.juren233.hyperlyricsenhanced.common.IslandProgressColorMode
import com.juren233.hyperlyricsenhanced.common.IslandRealRhythmConfig
import com.juren233.hyperlyricsenhanced.common.IslandSideLength
import com.juren233.hyperlyricsenhanced.common.LyricModeUsage
import com.juren233.hyperlyricsenhanced.common.PrefsBridge
import com.juren233.hyperlyricsenhanced.common.RootConstants

enum class HyperIslandWorkspaceTab(@param:StringRes val labelRes: Int) {
    Layout(R.string.tab_island_layout),
    Components(R.string.tab_island_components),
    Scenes(R.string.tab_island_scenes),
    Lyrics(R.string.tab_island_lyrics),
}

/**
 * 超级岛歌词配置 4 标签工作台的顶层共享状态。
 * 统一持久化读写（SharedPreferences + PrefsBridge），并保持跨标签实时联动：
 * - 「布局」切换竖/横屏模式 -> 「场景」的下一句位置、短歌词歌曲信息与半岛预览位置实时更新；
 * - 「组件」切换音频律动常驻 -> 「场景」无歌词歌曲信息下的音频律动开关实时显隐；
 * - 任一子页改写偏好 -> 通过 SharedPreferences 监听刷新「歌词」摘要。
 */
@Stable
internal class HyperIslandWorkspaceState(
    val prefs: SharedPreferences,
) {
    var lyricMode by mutableIntStateOf(readLyricMode())
        private set
    var landscapeLyricMode by mutableIntStateOf(readLandscapeLyricMode())
        private set
    var islandContentLeft by mutableIntStateOf(
        prefs.getInt(RootConstants.KEY_HOOK_ISLAND_CONTENT_LEFT, RootConstants.DEFAULT_HOOK_ISLAND_CONTENT_LEFT),
    )
        private set
    var islandContentRight by mutableIntStateOf(
        prefs.getInt(RootConstants.KEY_HOOK_ISLAND_CONTENT_RIGHT, RootConstants.DEFAULT_HOOK_ISLAND_CONTENT_RIGHT),
    )
        private set

    var dynamicWidth by mutableStateOf(
        prefs.getBoolean(RootConstants.KEY_HOOK_ISLAND_DYNAMIC_WIDTH, RootConstants.DEFAULT_HOOK_ISLAND_DYNAMIC_WIDTH),
    )
        private set
    var duetFixedLength by mutableStateOf(
        prefs.getBoolean(RootConstants.KEY_HOOK_ISLAND_DUET_FIXED_LENGTH, RootConstants.DEFAULT_HOOK_ISLAND_DUET_FIXED_LENGTH),
    )
        private set
    var dynamicLimit by mutableStateOf(
        prefs.getBoolean(RootConstants.KEY_HOOK_ISLAND_DYNAMIC_LIMIT, RootConstants.DEFAULT_HOOK_ISLAND_DYNAMIC_LIMIT),
    )
        private set
    var sideLength by mutableIntStateOf(readSideLength())
        private set
    var leftPaddingLeft by mutableIntStateOf(
        prefs.getInt(RootConstants.KEY_HOOK_ISLAND_LEFT_PADDING_LEFT, RootConstants.DEFAULT_HOOK_ISLAND_LEFT_PADDING_LEFT),
    )
        private set
    var leftPaddingRight by mutableIntStateOf(
        prefs.getInt(RootConstants.KEY_HOOK_ISLAND_LEFT_PADDING_RIGHT, RootConstants.DEFAULT_HOOK_ISLAND_LEFT_PADDING_RIGHT),
    )
        private set
    var rightPaddingLeft by mutableIntStateOf(
        prefs.getInt(RootConstants.KEY_HOOK_ISLAND_RIGHT_PADDING_LEFT, RootConstants.DEFAULT_HOOK_ISLAND_RIGHT_PADDING_LEFT),
    )
        private set
    var rightPaddingRight by mutableIntStateOf(
        prefs.getInt(RootConstants.KEY_HOOK_ISLAND_RIGHT_PADDING_RIGHT, RootConstants.DEFAULT_HOOK_ISLAND_RIGHT_PADDING_RIGHT),
    )
        private set

    var audioCover by mutableStateOf(
        prefs.getBoolean(RootConstants.KEY_HOOK_ISLAND_LEFT_ALBUM, RootConstants.DEFAULT_HOOK_ISLAND_LEFT_ALBUM),
    )
        private set
    var audioCoverStyle by mutableIntStateOf(readAudioCoverStyle())
        private set
    var appLogoTintMode by mutableIntStateOf(readAppLogoTintMode())
        private set
    var appLogoCustomColor by mutableIntStateOf(
        prefs.getInt(RootConstants.KEY_HOOK_ISLAND_APP_LOGO_CUSTOM_COLOR, RootConstants.DEFAULT_HOOK_ISLAND_APP_LOGO_CUSTOM_COLOR),
    )
        private set
    var audioRhythm by mutableStateOf(
        prefs.getBoolean(RootConstants.KEY_HOOK_ISLAND_RIGHT_ICON, RootConstants.DEFAULT_HOOK_ISLAND_RIGHT_ICON),
    )
        private set
    var realRhythmMode by mutableIntStateOf(readRealRhythmMode())
        private set
    var musicWaveColorMode by mutableIntStateOf(readMusicWaveColorMode())
        private set
    var progressColorMode by mutableIntStateOf(readProgressColorMode())
        private set
    var progressCustomColor by mutableIntStateOf(
        prefs.getInt(RootConstants.KEY_HOOK_ISLAND_PROGRESS_CUSTOM_COLOR, RootConstants.DEFAULT_HOOK_ISLAND_PROGRESS_CUSTOM_COLOR),
    )
        private set
    var progressStyle by mutableIntStateOf(readProgressStyle())
        private set

    var nextLyricLine by mutableStateOf(
        prefs.getBoolean(RootConstants.KEY_HOOK_NEXT_LYRIC_LINE, RootConstants.DEFAULT_HOOK_NEXT_LYRIC_LINE),
    )
        private set
    var fullIslandNextLinePosition by mutableIntStateOf(readFullIslandNextLinePosition())
        private set
    var shortLyricSongInfo by mutableStateOf(
        prefs.getBoolean(RootConstants.KEY_HOOK_ISLAND_SHORT_LYRIC_SONG_INFO, RootConstants.DEFAULT_HOOK_ISLAND_SHORT_LYRIC_SONG_INFO),
    )
        private set
    var interludeMinimalDisplay by mutableStateOf(
        prefs.getBoolean(
            RootConstants.KEY_HOOK_ISLAND_INTERLUDE_MINIMAL_DISPLAY,
            RootConstants.DEFAULT_HOOK_ISLAND_INTERLUDE_MINIMAL_DISPLAY,
        ),
    )
        private set
    var interludeMinimalRight by mutableIntStateOf(readInterludeMinimalRight())
        private set
    var pureMusicMode by mutableIntStateOf(readPureMusicMode())
        private set
    var pureMusicSongInfoPosition by mutableIntStateOf(readPureMusicSongInfoPosition())
        private set
    var pureMusicSongInfoRhythm by mutableStateOf(
        prefs.getBoolean(
            RootConstants.KEY_HOOK_ISLAND_PURE_MUSIC_SONG_INFO_RHYTHM,
            RootConstants.DEFAULT_HOOK_ISLAND_PURE_MUSIC_SONG_INFO_RHYTHM,
        ),
    )
        private set
    var nextSongPreviewStyle by mutableIntStateOf(readNextSongPreviewStyle())
        private set
    var nextSongDurationSeconds by mutableIntStateOf(readNextSongDurationSeconds())
        private set
    var forceNextSongAtEnd by mutableStateOf(
        prefs.getBoolean(
            RootConstants.KEY_HOOK_ISLAND_FORCE_NEXT_SONG_AT_END,
            RootConstants.DEFAULT_HOOK_ISLAND_FORCE_NEXT_SONG_AT_END,
        ),
    )
        private set
    var nextSongPreviewPosition by mutableIntStateOf(readNextSongPreviewPosition())
        private set
    var nextSongPreviewWeight by mutableIntStateOf(readNextSongPreviewWeight())
        private set
    var afterPauseBehavior by mutableIntStateOf(
        prefs.getInt(RootConstants.KEY_HOOK_ISLAND_BEHAVIOR_AFTER_PAUSE, RootConstants.DEFAULT_HOOK_ISLAND_BEHAVIOR_AFTER_PAUSE),
    )
        private set

    /** 任意偏好变更时递增，驱动「歌词」标签摘要即时刷新（子页改写偏好后返回即见）。 */
    var prefsRevision by mutableIntStateOf(0)
        private set

    var showLeftPaddingDialog by mutableStateOf(false)
    var showRightPaddingDialog by mutableStateOf(false)
    var showSideLengthDialog by mutableStateOf(false)
    var showProgressCustomColorDialog by mutableStateOf(false)
    var showAppLogoCustomColorDialog by mutableStateOf(false)

    val lyricModes: LyricModeUsage
        get() = LyricModeUsage(portraitMode = lyricMode, landscapeMode = landscapeLyricMode)

    val singleSideScope: LyricModeUsage.Scope?
        get() = lyricModes.scopeOf(RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE)

    val fullIslandScope: LyricModeUsage.Scope?
        get() = lyricModes.scopeOf(RootConstants.HOOK_LYRIC_MODE_FULL_ISLAND)

    fun saveInt(key: String, value: Int) {
        prefs.edit { putInt(key, value) }
        PrefsBridge.putInt(key, value)
    }

    fun saveBoolean(key: String, value: Boolean) {
        prefs.edit { putBoolean(key, value) }
        PrefsBridge.putBoolean(key, value)
    }

    fun updateLyricMode(mode: Int) {
        val coerced = mode.coerceIn(
            RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE,
            RootConstants.HOOK_LYRIC_MODE_SEPARATED,
        )
        lyricMode = coerced
        saveInt(RootConstants.KEY_HOOK_LYRIC_MODE, coerced)
    }

    fun updateLandscapeLyricMode(mode: Int) {
        landscapeLyricMode = mode
        saveInt(RootConstants.KEY_HOOK_LYRIC_MODE_LANDSCAPE, mode)
    }

    fun updateIslandContentLeft(value: Int) {
        islandContentLeft = value
        saveInt(RootConstants.KEY_HOOK_ISLAND_CONTENT_LEFT, value)
    }

    fun updateIslandContentRight(value: Int) {
        islandContentRight = value
        saveInt(RootConstants.KEY_HOOK_ISLAND_CONTENT_RIGHT, value)
    }

    fun updateDynamicWidth(enabled: Boolean) {
        dynamicWidth = enabled
        saveBoolean(RootConstants.KEY_HOOK_ISLAND_DYNAMIC_WIDTH, enabled)
    }

    fun updateDuetFixedLength(enabled: Boolean) {
        duetFixedLength = enabled
        saveBoolean(RootConstants.KEY_HOOK_ISLAND_DUET_FIXED_LENGTH, enabled)
    }

    fun updateDynamicLimit(enabled: Boolean) {
        dynamicLimit = enabled
        if (enabled) showSideLengthDialog = false
        saveBoolean(RootConstants.KEY_HOOK_ISLAND_DYNAMIC_LIMIT, enabled)
    }

    fun previewSideLength(value: Int) {
        sideLength = IslandSideLength.coerce(value)
    }

    fun commitSideLength(value: Int = sideLength) {
        if (!dynamicLimit) {
            val coerced = IslandSideLength.coerce(value)
            sideLength = coerced
            saveInt(RootConstants.KEY_HOOK_ISLAND_SIDE_LENGTH, coerced)
        }
    }

    fun updateLeftPadding(left: Int, right: Int) {
        leftPaddingLeft = left
        leftPaddingRight = right
        saveInt(RootConstants.KEY_HOOK_ISLAND_LEFT_PADDING_LEFT, left)
        saveInt(RootConstants.KEY_HOOK_ISLAND_LEFT_PADDING_RIGHT, right)
    }

    fun updateRightPadding(left: Int, right: Int) {
        rightPaddingLeft = left
        rightPaddingRight = right
        saveInt(RootConstants.KEY_HOOK_ISLAND_RIGHT_PADDING_LEFT, left)
        saveInt(RootConstants.KEY_HOOK_ISLAND_RIGHT_PADDING_RIGHT, right)
    }

    fun updateAudioCover(enabled: Boolean) {
        audioCover = enabled
        saveBoolean(RootConstants.KEY_HOOK_ISLAND_LEFT_ALBUM, enabled)
    }

    fun updateAudioCoverStyle(style: Int) {
        val coerced = style.coerceIn(
            RootConstants.ISLAND_ALBUM_COVER_STYLE_DEFAULT,
            RootConstants.ISLAND_ALBUM_COVER_STYLE_MAX,
        )
        audioCoverStyle = coerced
        saveInt(RootConstants.KEY_HOOK_ISLAND_ALBUM_COVER_STYLE, coerced)
    }

    fun updateAppLogoTintMode(mode: Int) {
        val coerced = mode.coerceIn(
            RootConstants.ISLAND_APP_LOGO_TINT_FOLLOW_LYRIC,
            RootConstants.ISLAND_APP_LOGO_TINT_MAX,
        )
        appLogoTintMode = coerced
        saveInt(RootConstants.KEY_HOOK_ISLAND_APP_LOGO_TINT_MODE, coerced)
    }

    fun updateAppLogoCustomColor(color: Int) {
        appLogoCustomColor = color
        saveInt(RootConstants.KEY_HOOK_ISLAND_APP_LOGO_CUSTOM_COLOR, color)
    }

    fun updateAudioRhythm(enabled: Boolean) {
        audioRhythm = enabled
        saveBoolean(RootConstants.KEY_HOOK_ISLAND_RIGHT_ICON, enabled)
    }

    fun updateRealRhythmMode(mode: Int) {
        val resolved = IslandRealRhythmConfig.resolveMode(mode)
        realRhythmMode = resolved
        saveInt(IslandRealRhythmConfig.KEY_MODE, resolved)
    }

    fun updateMusicWaveColorMode(mode: Int) {
        musicWaveColorMode = mode
        saveInt(RootConstants.KEY_HOOK_ISLAND_MUSIC_WAVE_COLOR_MODE, mode)
        saveBoolean(RootConstants.KEY_HOOK_ISLAND_MUSIC_WAVE_COLOR, IslandMusicWaveColorMode.isEnabled(mode))
        saveBoolean(RootConstants.KEY_HOOK_ISLAND_MUSIC_WAVE_GRADIENT, IslandMusicWaveColorMode.usesCoverGradient(mode))
    }

    fun updateProgressColorMode(mode: Int) {
        val coerced = mode.coerceIn(
            RootConstants.ISLAND_PROGRESS_COLOR_MODE_DISABLED,
            RootConstants.ISLAND_PROGRESS_COLOR_MODE_CUSTOM,
        )
        progressColorMode = coerced
        saveInt(RootConstants.KEY_HOOK_ISLAND_PROGRESS_COLOR_MODE, coerced)
        saveBoolean(RootConstants.KEY_HOOK_ISLAND_PROGRESS_GLOW, IslandProgressColorMode.isEnabled(coerced))
        saveBoolean(RootConstants.KEY_HOOK_ISLAND_GLOW_EXTRACT_COLOR, IslandProgressColorMode.usesCover(coerced))
        saveBoolean(RootConstants.KEY_HOOK_ISLAND_PROGRESS_GRADIENT, IslandProgressColorMode.usesCoverGradient(coerced))
    }

    fun updateProgressCustomColor(color: Int) {
        progressCustomColor = color
        saveInt(RootConstants.KEY_HOOK_ISLAND_PROGRESS_CUSTOM_COLOR, color)
    }

    fun updateProgressStyle(style: Int) {
        val coerced = style.coerceIn(
            RootConstants.ISLAND_PROGRESS_STYLE_TOP_CLOCKWISE,
            RootConstants.ISLAND_PROGRESS_STYLE_RIGHT_BIDIRECTIONAL,
        )
        progressStyle = coerced
        saveInt(RootConstants.KEY_HOOK_ISLAND_PROGRESS_STYLE, coerced)
    }

    fun updateNextLyricLine(enabled: Boolean) {
        nextLyricLine = enabled
        saveBoolean(RootConstants.KEY_HOOK_NEXT_LYRIC_LINE, enabled)
    }

    fun updateFullIslandNextLinePosition(position: Int) {
        fullIslandNextLinePosition = position
        saveInt(RootConstants.KEY_HOOK_ISLAND_FULL_NEXT_LINE_POSITION, position)
    }

    fun updateShortLyricSongInfo(enabled: Boolean) {
        shortLyricSongInfo = enabled
        saveBoolean(RootConstants.KEY_HOOK_ISLAND_SHORT_LYRIC_SONG_INFO, enabled)
    }

    fun updateInterludeMinimalDisplay(enabled: Boolean) {
        interludeMinimalDisplay = enabled
        saveBoolean(RootConstants.KEY_HOOK_ISLAND_INTERLUDE_MINIMAL_DISPLAY, enabled)
    }

    fun updateInterludeMinimalRight(value: Int) {
        val coerced = value.coerceIn(
            RootConstants.ISLAND_INTERLUDE_MINIMAL_RIGHT_DOTS,
            RootConstants.ISLAND_INTERLUDE_MINIMAL_RIGHT_BOTH,
        )
        interludeMinimalRight = coerced
        saveInt(RootConstants.KEY_HOOK_ISLAND_INTERLUDE_MINIMAL_RIGHT, coerced)
    }

    fun updatePureMusicMode(mode: Int) {
        val coerced = mode.coerceIn(
            RootConstants.ISLAND_PURE_MUSIC_MODE_KEEP,
            RootConstants.ISLAND_PURE_MUSIC_MODE_SONG_INFO,
        )
        pureMusicMode = coerced
        saveInt(RootConstants.KEY_HOOK_ISLAND_PURE_MUSIC_MODE, coerced)
    }

    fun updatePureMusicSongInfoPosition(position: Int) {
        pureMusicSongInfoPosition = position
        saveInt(RootConstants.KEY_HOOK_ISLAND_PURE_MUSIC_SONG_INFO_POSITION, position)
    }

    fun updatePureMusicSongInfoRhythm(enabled: Boolean) {
        pureMusicSongInfoRhythm = enabled
        saveBoolean(RootConstants.KEY_HOOK_ISLAND_PURE_MUSIC_SONG_INFO_RHYTHM, enabled)
    }

    fun updateNextSongPreviewStyle(style: Int) {
        val coerced = style.coerceIn(
            RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_NONE,
            RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_HALF,
        )
        nextSongPreviewStyle = coerced
        saveInt(RootConstants.KEY_HOOK_ISLAND_NEXT_SONG_PREVIEW_STYLE, coerced)
    }

    fun updateNextSongDurationSeconds(seconds: Int) {
        val coerced = seconds.coerceIn(1, 5)
        nextSongDurationSeconds = coerced
        saveInt(RootConstants.KEY_HOOK_ISLAND_NEXT_SONG_DURATION, coerced)
    }

    fun updateForceNextSongAtEnd(enabled: Boolean) {
        forceNextSongAtEnd = enabled
        saveBoolean(RootConstants.KEY_HOOK_ISLAND_FORCE_NEXT_SONG_AT_END, enabled)
    }

    fun updateNextSongPreviewPosition(position: Int) {
        nextSongPreviewPosition = position
        saveInt(RootConstants.KEY_HOOK_ISLAND_NEXT_SONG_PREVIEW_POSITION, position)
    }

    fun updateNextSongPreviewWeight(weight: Int) {
        nextSongPreviewWeight = weight
        saveInt(RootConstants.KEY_HOOK_ISLAND_NEXT_SONG_PREVIEW_WEIGHT, weight)
    }

    fun updateAfterPauseBehavior(behavior: Int) {
        afterPauseBehavior = behavior
        saveInt(RootConstants.KEY_HOOK_ISLAND_BEHAVIOR_AFTER_PAUSE, behavior)
    }

    fun onSharedPreferenceChanged() {
        prefsRevision++
    }

    private fun readLyricMode(): Int = prefs.getInt(
        RootConstants.KEY_HOOK_LYRIC_MODE,
        RootConstants.DEFAULT_HOOK_LYRIC_MODE,
    ).coerceIn(
        RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE,
        RootConstants.HOOK_LYRIC_MODE_SEPARATED,
    )

    private fun readLandscapeLyricMode(): Int = prefs.getInt(
        RootConstants.KEY_HOOK_LYRIC_MODE_LANDSCAPE,
        RootConstants.DEFAULT_HOOK_LYRIC_MODE_LANDSCAPE,
    )

    private fun readSideLength(): Int {
        fun stored(key: String): Int? = if (prefs.contains(key)) prefs.getInt(key, 0) else null
        return IslandSideLength.resolve(
            stored = stored(RootConstants.KEY_HOOK_ISLAND_SIDE_LENGTH),
            legacyLeft = stored(RootConstants.KEY_HOOK_ISLAND_LEFT_CONTENT_MAX_WIDTH),
            legacyRight = stored(RootConstants.KEY_HOOK_ISLAND_RIGHT_CONTENT_MAX_WIDTH),
        )
    }

    private fun readAppLogoTintMode(): Int = prefs.getInt(
        RootConstants.KEY_HOOK_ISLAND_APP_LOGO_TINT_MODE,
        RootConstants.DEFAULT_HOOK_ISLAND_APP_LOGO_TINT_MODE,
    ).coerceIn(
        RootConstants.ISLAND_APP_LOGO_TINT_FOLLOW_LYRIC,
        RootConstants.ISLAND_APP_LOGO_TINT_MAX,
    )

    private fun readAudioCoverStyle(): Int = prefs.getInt(
        RootConstants.KEY_HOOK_ISLAND_ALBUM_COVER_STYLE,
        RootConstants.DEFAULT_HOOK_ISLAND_ALBUM_COVER_STYLE,
    ).coerceIn(
        RootConstants.ISLAND_ALBUM_COVER_STYLE_DEFAULT,
        RootConstants.ISLAND_ALBUM_COVER_STYLE_MAX,
    )

    private fun readRealRhythmMode(): Int = IslandRealRhythmConfig.resolveMode(
        prefs.getInt(IslandRealRhythmConfig.KEY_MODE, IslandRealRhythmConfig.DEFAULT_MODE),
    )

    private fun readMusicWaveColorMode(): Int = IslandMusicWaveColorMode.resolve(
        storedMode = prefs.getInt(
            RootConstants.KEY_HOOK_ISLAND_MUSIC_WAVE_COLOR_MODE,
            IslandMusicWaveColorMode.UNSPECIFIED,
        ),
        hasLegacyCoverPreference = prefs.contains(RootConstants.KEY_HOOK_ISLAND_MUSIC_WAVE_COLOR),
        legacyCoverEnabled = prefs.getBoolean(
            RootConstants.KEY_HOOK_ISLAND_MUSIC_WAVE_COLOR,
            RootConstants.DEFAULT_HOOK_ISLAND_MUSIC_WAVE_COLOR,
        ),
        legacyCoverGradient = prefs.getBoolean(
            RootConstants.KEY_HOOK_ISLAND_MUSIC_WAVE_GRADIENT,
            RootConstants.DEFAULT_HOOK_ISLAND_MUSIC_WAVE_GRADIENT,
        ),
    )

    private fun readProgressColorMode(): Int = IslandProgressColorMode.resolve(
        storedMode = prefs.getInt(
            RootConstants.KEY_HOOK_ISLAND_PROGRESS_COLOR_MODE,
            IslandProgressColorMode.UNSPECIFIED,
        ),
        legacyProgressEnabled = prefs.getBoolean(
            RootConstants.KEY_HOOK_ISLAND_PROGRESS_GLOW,
            RootConstants.DEFAULT_HOOK_ISLAND_PROGRESS_GLOW,
        ),
        legacyCoverEnabled = prefs.getBoolean(
            RootConstants.KEY_HOOK_ISLAND_GLOW_EXTRACT_COLOR,
            RootConstants.DEFAULT_HOOK_ISLAND_GLOW_EXTRACT_COLOR,
        ),
        legacyCoverGradient = prefs.getBoolean(
            RootConstants.KEY_HOOK_ISLAND_PROGRESS_GRADIENT,
            RootConstants.DEFAULT_HOOK_ISLAND_PROGRESS_GRADIENT,
        ),
    )

    private fun readProgressStyle(): Int = prefs.getInt(
        RootConstants.KEY_HOOK_ISLAND_PROGRESS_STYLE,
        RootConstants.DEFAULT_HOOK_ISLAND_PROGRESS_STYLE,
    ).coerceIn(
        RootConstants.ISLAND_PROGRESS_STYLE_TOP_CLOCKWISE,
        RootConstants.ISLAND_PROGRESS_STYLE_RIGHT_BIDIRECTIONAL,
    )

    private fun readFullIslandNextLinePosition(): Int = IslandNextLineMode.resolvePosition(
        prefs.getInt(RootConstants.KEY_HOOK_ISLAND_FULL_NEXT_LINE_POSITION, IslandNextLineMode.UNSPECIFIED),
        prefs.getInt(RootConstants.KEY_HOOK_ISLAND_NEXT_LINE_MODE, IslandNextLineMode.UNSPECIFIED),
    )

    private fun readInterludeMinimalRight(): Int = prefs.getInt(
        RootConstants.KEY_HOOK_ISLAND_INTERLUDE_MINIMAL_RIGHT,
        RootConstants.DEFAULT_HOOK_ISLAND_INTERLUDE_MINIMAL_RIGHT,
    ).coerceIn(
        RootConstants.ISLAND_INTERLUDE_MINIMAL_RIGHT_DOTS,
        RootConstants.ISLAND_INTERLUDE_MINIMAL_RIGHT_BOTH,
    )

    private fun readPureMusicMode(): Int = prefs.getInt(
        RootConstants.KEY_HOOK_ISLAND_PURE_MUSIC_MODE,
        RootConstants.DEFAULT_HOOK_ISLAND_PURE_MUSIC_MODE,
    ).coerceIn(
        RootConstants.ISLAND_PURE_MUSIC_MODE_KEEP,
        RootConstants.ISLAND_PURE_MUSIC_MODE_SONG_INFO,
    )

    private fun readPureMusicSongInfoPosition(): Int = prefs.getInt(
        RootConstants.KEY_HOOK_ISLAND_PURE_MUSIC_SONG_INFO_POSITION,
        RootConstants.DEFAULT_HOOK_ISLAND_PURE_MUSIC_SONG_INFO_POSITION,
    ).takeIf {
        it == RootConstants.ISLAND_LYRIC_POSITION_CENTER ||
            it == RootConstants.ISLAND_LYRIC_POSITION_RIGHT
    } ?: RootConstants.DEFAULT_HOOK_ISLAND_PURE_MUSIC_SONG_INFO_POSITION

    private fun readNextSongPreviewStyle(): Int {
        val storedDuration = prefs.getInt(
            RootConstants.KEY_HOOK_ISLAND_NEXT_SONG_DURATION,
            RootConstants.DEFAULT_HOOK_ISLAND_NEXT_SONG_DURATION,
        ).coerceIn(0, 5)
        val storedStyle = prefs.getInt(
            RootConstants.KEY_HOOK_ISLAND_NEXT_SONG_PREVIEW_STYLE,
            Int.MIN_VALUE,
        )
        return when {
            storedStyle != Int.MIN_VALUE -> storedStyle.coerceIn(
                RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_NONE,
                RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_HALF,
            )
            storedDuration > 0 -> RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_FULL
            else -> RootConstants.ISLAND_NEXT_SONG_PREVIEW_STYLE_NONE
        }
    }

    private fun readNextSongDurationSeconds(): Int = prefs.getInt(
        RootConstants.KEY_HOOK_ISLAND_NEXT_SONG_DURATION,
        RootConstants.DEFAULT_HOOK_ISLAND_NEXT_SONG_DURATION,
    ).coerceIn(0, 5).takeIf { it > 0 } ?: RootConstants.DEFAULT_HOOK_ISLAND_NEXT_SONG_DURATION

    private fun readNextSongPreviewPosition(): Int = prefs.getInt(
        RootConstants.KEY_HOOK_ISLAND_NEXT_SONG_PREVIEW_POSITION,
        RootConstants.DEFAULT_HOOK_ISLAND_NEXT_SONG_PREVIEW_POSITION,
    ).coerceIn(
        RootConstants.ISLAND_NEXT_SONG_PREVIEW_POSITION_OTHER_SIDE,
        RootConstants.ISLAND_NEXT_SONG_PREVIEW_POSITION_RIGHT,
    )

    private fun readNextSongPreviewWeight(): Int = prefs.getInt(
        RootConstants.KEY_HOOK_ISLAND_NEXT_SONG_PREVIEW_WEIGHT,
        RootConstants.DEFAULT_HOOK_ISLAND_NEXT_SONG_PREVIEW_WEIGHT,
    ).coerceIn(
        RootConstants.ISLAND_NEXT_SONG_PREVIEW_WEIGHT_TOP,
        RootConstants.ISLAND_NEXT_SONG_PREVIEW_WEIGHT_BOTTOM,
    )
}

@Composable
internal fun rememberHyperIslandWorkspaceState(prefs: SharedPreferences): HyperIslandWorkspaceState {
    val state = remember(prefs) { HyperIslandWorkspaceState(prefs) }
    DisposableEffect(prefs, state) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            state.onSharedPreferenceChanged()
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return state
}
