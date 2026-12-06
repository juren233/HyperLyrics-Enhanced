package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.display

import com.juren233.hyperlyricsenhanced.common.FloatPreferences
import android.content.SharedPreferences
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.IslandLyricPosition
import com.juren233.hyperlyricsenhanced.common.IslandFontWeightMode
import com.juren233.hyperlyricsenhanced.common.LyricModeResolver
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.ui.component.CustomFontColorPickerDialog
import com.juren233.hyperlyricsenhanced.ui.component.NumberInputDialog
import com.juren233.hyperlyricsenhanced.ui.component.TextInputDialog
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.common.XposedLyricSettingPage
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.common.rememberHookConfigSaver
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.common.rememberHookPrefs

internal const val FONT_COLOR_MODE_DEFAULT = 0
internal const val FONT_COLOR_MODE_MONET = 1
internal const val FONT_COLOR_MODE_COVER = 2
internal const val FONT_COLOR_MODE_COVER_GRADIENT = 3
internal const val FONT_COLOR_MODE_STATUS_BAR = 4
internal const val FONT_COLOR_MODE_CUSTOM = 5

internal fun resolveFontColorMode(
    customEnabled: Boolean,
    monetEnabled: Boolean,
    coverEnabled: Boolean,
    coverGradient: Boolean,
    statusBarEnabled: Boolean = false,
): Int = when {
    statusBarEnabled -> FONT_COLOR_MODE_STATUS_BAR
    customEnabled -> FONT_COLOR_MODE_CUSTOM
    monetEnabled -> FONT_COLOR_MODE_MONET
    !coverEnabled -> FONT_COLOR_MODE_DEFAULT
    coverGradient -> FONT_COLOR_MODE_COVER_GRADIENT
    else -> FONT_COLOR_MODE_COVER
}

/** 由偏好解析当前文字颜色模式；子页与「歌词」标签摘要共用。 */
internal fun readFontColorMode(prefs: SharedPreferences): Int = resolveFontColorMode(
    statusBarEnabled = prefs.getBoolean(
        RootConstants.KEY_HOOK_STATUS_BAR_TEXT_COLOR,
        RootConstants.DEFAULT_HOOK_STATUS_BAR_TEXT_COLOR,
    ),
    customEnabled = prefs.getBoolean(
        RootConstants.KEY_HOOK_CUSTOM_TEXT_COLOR_ENABLED,
        RootConstants.DEFAULT_HOOK_CUSTOM_TEXT_COLOR_ENABLED,
    ),
    monetEnabled = prefs.getBoolean(
        RootConstants.KEY_HOOK_MONET_TEXT_COLOR,
        RootConstants.DEFAULT_HOOK_MONET_TEXT_COLOR,
    ),
    coverEnabled = prefs.getBoolean(
        RootConstants.KEY_HOOK_EXTRACT_COVER_TEXT_COLOR,
        RootConstants.DEFAULT_HOOK_EXTRACT_COVER_TEXT_COLOR,
    ),
    coverGradient = prefs.getBoolean(
        RootConstants.KEY_HOOK_EXTRACT_COVER_TEXT_GRADIENT,
        RootConstants.DEFAULT_HOOK_EXTRACT_COVER_TEXT_GRADIENT,
    ),
)

@StringRes
internal fun fontColorModeLabelRes(mode: Int): Int = when (mode) {
    FONT_COLOR_MODE_MONET -> R.string.option_font_color_monet
    FONT_COLOR_MODE_COVER -> R.string.option_font_color_cover
    FONT_COLOR_MODE_COVER_GRADIENT -> R.string.option_font_color_cover_gradient
    FONT_COLOR_MODE_STATUS_BAR -> R.string.option_font_color_status_bar
    FONT_COLOR_MODE_CUSTOM -> R.string.option_font_color_custom
    else -> R.string.option_font_color_default
}

@Composable
fun LyricDisplayPage() {
    val prefs = rememberHookPrefs()
    val saveConfig = rememberHookConfigSaver(prefs)

    var textSize by remember { mutableIntStateOf(prefs.getInt(RootConstants.KEY_HOOK_TEXT_SIZE, RootConstants.DEFAULT_HOOK_TEXT_SIZE)) }
    var textSizeRatio by remember { mutableFloatStateOf(FloatPreferences.read(prefs, RootConstants.KEY_HOOK_TEXT_SIZE_RATIO, RootConstants.DEFAULT_HOOK_TEXT_SIZE_RATIO)) }
    var fadingEdge by remember { mutableIntStateOf(prefs.getInt(RootConstants.KEY_HOOK_FADING_EDGE_LENGTH, RootConstants.DEFAULT_HOOK_FADING_EDGE_LENGTH)) }
    var customFontColorEnabled by remember {
        mutableStateOf(
            prefs.getBoolean(
                RootConstants.KEY_HOOK_CUSTOM_TEXT_COLOR_ENABLED,
                RootConstants.DEFAULT_HOOK_CUSTOM_TEXT_COLOR_ENABLED
            )
        )
    }
    var customFontColor by remember {
        mutableIntStateOf(
            prefs.getInt(
                RootConstants.KEY_HOOK_CUSTOM_TEXT_COLOR,
                RootConstants.DEFAULT_HOOK_CUSTOM_TEXT_COLOR
            )
        )
    }
    var monetFontColorEnabled by remember {
        mutableStateOf(
            prefs.getBoolean(
                RootConstants.KEY_HOOK_MONET_TEXT_COLOR,
                RootConstants.DEFAULT_HOOK_MONET_TEXT_COLOR
            )
        )
    }
    var statusBarFontColorEnabled by remember {
        mutableStateOf(prefs.getBoolean(
            RootConstants.KEY_HOOK_STATUS_BAR_TEXT_COLOR,
            RootConstants.DEFAULT_HOOK_STATUS_BAR_TEXT_COLOR,
        ))
    }
    var fontColorMode by remember { mutableIntStateOf(readFontColorMode(prefs)) }
    var customFontPath by remember { mutableStateOf(prefs.getString(RootConstants.KEY_HOOK_CUSTOM_FONT_PATH, null) ?: "") }
    var narrowLatinFont by remember {
        mutableStateOf(
            prefs.getBoolean(
                RootConstants.KEY_HOOK_NARROW_LATIN_FONT,
                RootConstants.DEFAULT_HOOK_NARROW_LATIN_FONT
            )
        )
    }
    var fontWeight by remember { mutableIntStateOf(prefs.getInt(RootConstants.KEY_HOOK_FONT_WEIGHT, RootConstants.DEFAULT_HOOK_FONT_WEIGHT)) }
    var fontWeightMode by remember { mutableIntStateOf(IslandFontWeightMode.read(prefs)) }
    var fontItalic by remember { mutableStateOf(prefs.getBoolean(RootConstants.KEY_HOOK_FONT_ITALIC, RootConstants.DEFAULT_HOOK_FONT_ITALIC)) }
    val legacyLyricPosition = remember {
        IslandLyricPosition.resolve(
            storedPosition = prefs.getInt(RootConstants.KEY_HOOK_LYRIC_POSITION, Int.MIN_VALUE)
                .takeUnless { it == Int.MIN_VALUE },
            legacyCenterEnabled = prefs.getBoolean(
                RootConstants.KEY_HOOK_CENTER_LYRIC,
                RootConstants.DEFAULT_HOOK_CENTER_LYRIC
            )
        )
    }
    var leftLyricPosition by remember {
        mutableIntStateOf(
            IslandLyricPosition.resolveSide(
                storedSidePosition = prefs.getInt(RootConstants.KEY_HOOK_ISLAND_LEFT_LYRIC_POSITION, Int.MIN_VALUE)
                    .takeUnless { it == Int.MIN_VALUE },
                legacyGlobalPosition = legacyLyricPosition,
                legacyCenterEnabled = false
            )
        )
    }
    var rightLyricPosition by remember {
        mutableIntStateOf(
            IslandLyricPosition.resolveSide(
                storedSidePosition = prefs.getInt(RootConstants.KEY_HOOK_ISLAND_RIGHT_LYRIC_POSITION, Int.MIN_VALUE)
                    .takeUnless { it == Int.MIN_VALUE },
                legacyGlobalPosition = legacyLyricPosition,
                legacyCenterEnabled = false
            )
        )
    }
    var centerGroupVocals by remember { mutableStateOf(prefs.getBoolean(RootConstants.KEY_HOOK_CENTER_GROUP_VOCALS, RootConstants.DEFAULT_HOOK_CENTER_GROUP_VOCALS)) }
    // 竖屏模式与「横屏状态」任一方用到的模式，其设置都要显示；只对一个方向生效的标出方向。
    val lyricModes = LyricModeResolver.usage(prefs)
    val isSeparatedMode = !lyricModes.uses(RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE)
    val sideLyricPositionScope = lyricModes.scopeOf(
        RootConstants.HOOK_LYRIC_MODE_SINGLE_SIDE,
        RootConstants.HOOK_LYRIC_MODE_SEPARATED,
    )
    val leftContent = prefs.getInt(RootConstants.KEY_HOOK_ISLAND_CONTENT_LEFT, RootConstants.DEFAULT_HOOK_ISLAND_CONTENT_LEFT)
    val rightContent = prefs.getInt(RootConstants.KEY_HOOK_ISLAND_CONTENT_RIGHT, RootConstants.DEFAULT_HOOK_ISLAND_CONTENT_RIGHT)
    val centerGroupVocalsScope = lyricModes.scope { mode ->
        IslandLyricPosition.supportsGroupVocalCentering(
            lyricMode = mode,
            leftContent = leftContent,
            rightContent = rightContent
        )
    }

    var showTextSizeDialog by remember { mutableStateOf(false) }
    var showTextSizeRatioDialog by remember { mutableStateOf(false) }
    var showFadingEdgeDialog by remember { mutableStateOf(false) }
    var showFontPathDialog by remember { mutableStateOf(false) }
    var showFontWeightDialog by remember { mutableStateOf(false) }
    var showCustomFontColorDialog by remember { mutableStateOf(false) }

    CustomFontColorPickerDialog(
        show = showCustomFontColorDialog,
        initialColor = customFontColor,
        onDismiss = { showCustomFontColorDialog = false },
        onConfirm = { color ->
            customFontColor = color
            saveConfig(RootConstants.KEY_HOOK_CUSTOM_TEXT_COLOR, color)
        },
    )

    NumberInputDialog(
        show = showTextSizeDialog,
        title = stringResource(id = R.string.title_size),
        label = stringResource(id = R.string.label_size_range),
        initialValue = textSize,
        min = 8,
        max = 16,
        onDismiss = { showTextSizeDialog = false },
        onConfirm = { value ->
            textSize = value
            saveConfig(RootConstants.KEY_HOOK_TEXT_SIZE, value)
        }
    )
    NumberInputDialog(
        show = showTextSizeRatioDialog,
        title = stringResource(id = R.string.title_text_size_ratio),
        label = stringResource(id = R.string.label_text_size_ratio_range),
        initialValue = (textSizeRatio * 100).toInt(),
        min = 10,
        max = 100,
        onDismiss = { showTextSizeRatioDialog = false },
        onConfirm = { value ->
            textSizeRatio = value.toFloat() / 100f
            saveConfig(RootConstants.KEY_HOOK_TEXT_SIZE_RATIO, textSizeRatio)
        }
    )
    NumberInputDialog(
        show = showFadingEdgeDialog,
        title = stringResource(id = R.string.title_fading_edge),
        label = stringResource(id = R.string.label_fading_edge_range),
        initialValue = fadingEdge,
        min = 0,
        max = 100,
        onDismiss = { showFadingEdgeDialog = false },
        onConfirm = { value ->
            fadingEdge = value
            saveConfig(RootConstants.KEY_HOOK_FADING_EDGE_LENGTH, value)
        }
    )
    TextInputDialog(
        show = showFontPathDialog,
        title = stringResource(id = R.string.title_custom_font),
        label = stringResource(id = R.string.label_custom_font_path),
        initialValue = customFontPath,
        onDismiss = { showFontPathDialog = false },
        onConfirm = { path ->
            customFontPath = path
            saveConfig(RootConstants.KEY_HOOK_CUSTOM_FONT_PATH, path)
        }
    )
    NumberInputDialog(
        show = showFontWeightDialog,
        title = stringResource(id = R.string.title_font_weight),
        label = stringResource(id = R.string.label_font_weight_range),
        initialValue = fontWeight,
        min = 100,
        max = 900,
        onDismiss = { showFontWeightDialog = false },
        onConfirm = { value ->
            fontWeight = value
            saveConfig(RootConstants.KEY_HOOK_FONT_WEIGHT, value)
        }
    )

    XposedLyricSettingPage(
        title = stringResource(id = R.string.title_text),
        topBarBottomContent = {
            LyricDisplayPreview(
                textSize = textSize,
                textSizeRatio = textSizeRatio,
                fontColorMode = fontColorMode,
                customFontColor = customFontColor,
                customFontPath = customFontPath,
                fontWeight = fontWeight,
                fontWeightMode = fontWeightMode,
                fontItalic = fontItalic,
                narrowLatinFont = narrowLatinFont,
            )
        },
    ) {
        lyricDisplaySections(
            textSize = textSize,
            onTextSizeClick = { showTextSizeDialog = true },
            textSizeRatio = textSizeRatio,
            onTextSizeRatioClick = { showTextSizeRatioDialog = true },
            fadingEdge = fadingEdge,
            onFadingEdgeClick = { showFadingEdgeDialog = true },
            fontColorMode = fontColorMode,
            onFontColorModeChange = { mode ->
                fontColorMode = mode
                statusBarFontColorEnabled = mode == FONT_COLOR_MODE_STATUS_BAR
                saveConfig(RootConstants.KEY_HOOK_STATUS_BAR_TEXT_COLOR, statusBarFontColorEnabled)
                when (mode) {
                    FONT_COLOR_MODE_MONET -> {
                        monetFontColorEnabled = true
                        saveConfig(RootConstants.KEY_HOOK_MONET_TEXT_COLOR, true)
                        saveConfig(RootConstants.KEY_HOOK_EXTRACT_COVER_TEXT_COLOR, false)
                        saveConfig(RootConstants.KEY_HOOK_EXTRACT_COVER_TEXT_GRADIENT, false)
                        customFontColorEnabled = false
                        saveConfig(RootConstants.KEY_HOOK_CUSTOM_TEXT_COLOR_ENABLED, false)
                    }
                    FONT_COLOR_MODE_COVER -> {
                        monetFontColorEnabled = false
                        saveConfig(RootConstants.KEY_HOOK_MONET_TEXT_COLOR, false)
                        saveConfig(RootConstants.KEY_HOOK_EXTRACT_COVER_TEXT_GRADIENT, false)
                        saveConfig(RootConstants.KEY_HOOK_EXTRACT_COVER_TEXT_COLOR, true)
                        customFontColorEnabled = false
                        saveConfig(RootConstants.KEY_HOOK_CUSTOM_TEXT_COLOR_ENABLED, false)
                    }
                    FONT_COLOR_MODE_COVER_GRADIENT -> {
                        monetFontColorEnabled = false
                        saveConfig(RootConstants.KEY_HOOK_MONET_TEXT_COLOR, false)
                        saveConfig(RootConstants.KEY_HOOK_EXTRACT_COVER_TEXT_GRADIENT, true)
                        saveConfig(RootConstants.KEY_HOOK_EXTRACT_COVER_TEXT_COLOR, true)
                        customFontColorEnabled = false
                        saveConfig(RootConstants.KEY_HOOK_CUSTOM_TEXT_COLOR_ENABLED, false)
                    }
                    FONT_COLOR_MODE_CUSTOM -> {
                        monetFontColorEnabled = false
                        saveConfig(RootConstants.KEY_HOOK_MONET_TEXT_COLOR, false)
                        customFontColorEnabled = true
                        saveConfig(RootConstants.KEY_HOOK_CUSTOM_TEXT_COLOR_ENABLED, true)
                        saveConfig(RootConstants.KEY_HOOK_EXTRACT_COVER_TEXT_COLOR, false)
                    }
                    else -> {
                        monetFontColorEnabled = false
                        saveConfig(RootConstants.KEY_HOOK_MONET_TEXT_COLOR, false)
                        saveConfig(RootConstants.KEY_HOOK_EXTRACT_COVER_TEXT_COLOR, false)
                        saveConfig(RootConstants.KEY_HOOK_EXTRACT_COVER_TEXT_GRADIENT, false)
                        customFontColorEnabled = false
                        saveConfig(RootConstants.KEY_HOOK_CUSTOM_TEXT_COLOR_ENABLED, false)
                    }
                }
            },
            customFontColor = customFontColor,
            onCustomFontColorClick = { showCustomFontColorDialog = true },
            customFontPath = customFontPath,
            onFontPathClick = { showFontPathDialog = true },
            fontWeight = fontWeight,
            fontWeightMode = fontWeightMode,
            onFontWeightModeChange = {
                fontWeightMode = it
                saveConfig(RootConstants.KEY_HOOK_FONT_WEIGHT_MODE, it)
            },
            onFontWeightClick = { showFontWeightDialog = true },
            fontItalic = fontItalic,
            onFontItalicChange = {
                fontItalic = it
                saveConfig(RootConstants.KEY_HOOK_FONT_ITALIC, it)
            },
            narrowLatinFont = narrowLatinFont,
            onNarrowLatinFontChange = {
                narrowLatinFont = it
                saveConfig(RootConstants.KEY_HOOK_NARROW_LATIN_FONT, it)
            },
            leftLyricPosition = leftLyricPosition,
            onLeftLyricPositionChange = {
                leftLyricPosition = it
                saveConfig(RootConstants.KEY_HOOK_ISLAND_LEFT_LYRIC_POSITION, it)
            },
            rightLyricPosition = rightLyricPosition,
            onRightLyricPositionChange = {
                rightLyricPosition = it
                saveConfig(RootConstants.KEY_HOOK_ISLAND_RIGHT_LYRIC_POSITION, it)
            },
            centerGroupVocals = centerGroupVocals,
            centerGroupVocalsScope = centerGroupVocalsScope,
            sideLyricPositionScope = sideLyricPositionScope,
            sideLyricPositionsNonScrollingOnly = isSeparatedMode,
            onCenterGroupVocalsChange = {
                centerGroupVocals = it
                saveConfig(RootConstants.KEY_HOOK_CENTER_GROUP_VOCALS, it)
            }
        )
    }
}
