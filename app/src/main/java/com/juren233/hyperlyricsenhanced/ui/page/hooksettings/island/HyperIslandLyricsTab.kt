/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.page.hooksettings.island

import android.content.SharedPreferences
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.FloatPreferences
import com.juren233.hyperlyricsenhanced.common.IslandFontWeightMode
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.root.utils.TranslationHelper
import com.juren233.hyperlyricsenhanced.ui.navigation.LocalNavigator
import com.juren233.hyperlyricsenhanced.ui.navigation.Route
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.animationLabelRes
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.display.fontColorModeLabelRes
import com.juren233.hyperlyricsenhanced.ui.page.hooksettings.lyrics.display.readFontColorMode
import top.yukonga.miuix.kmp.basic.SmallTitle
import com.juren233.hyperlyricsenhanced.ui.component.preference.ArrowPreference

/** 「歌词」标签：两张卡的每一行显示当前生效配置的摘要，点进去是对应子页。 */
internal fun LazyListScope.hyperIslandLyricsTab(state: HyperIslandWorkspaceState) {
    item(key = "typography_title") { SmallTitle(text = stringResource(R.string.title_island_lyrics_typography_language)) }
    item(key = "typography") {
        val navigator = LocalNavigator.current
        WorkspaceCard {
            // 在摘要所在的重组范围里读 prefsRevision：子页改写偏好后摘要随之刷新。
            state.prefsRevision
            ArrowPreference(
                title = stringResource(R.string.title_text),
                summary = textStyleSummary(state.prefs),
                onClick = { navigator.navigate(Route.LyricDisplay) },
            )
            ArrowPreference(
                title = stringResource(R.string.title_translation_and_pronunciation),
                summary = translationSummary(state.prefs),
                onClick = { navigator.navigate(Route.LyricTranslation) },
            )
        }
    }
    item(key = "motion_title") { SmallTitle(text = stringResource(R.string.title_island_lyrics_motion_scroll)) }
    item(key = "motion") {
        val navigator = LocalNavigator.current
        WorkspaceCard {
            state.prefsRevision
            ArrowPreference(
                title = stringResource(R.string.title_verbatim_lyric),
                summary = verbatimSummary(state.prefs),
                onClick = { navigator.navigate(Route.VerbatimLyric) },
            )
            ArrowPreference(
                title = stringResource(R.string.title_marquee),
                summary = scrollSummary(state.prefs, includeSongInfo = state.singleSideScope != null),
                onClick = { navigator.navigate(Route.LyricScroll) },
            )
            ArrowPreference(
                title = stringResource(R.string.title_lyric_anim),
                summary = animationSummary(state.prefs),
                onClick = { navigator.navigate(Route.LyricAnimation) },
            )
        }
    }
}

private fun joinSummary(parts: List<String?>): String = parts.filterNotNull().joinToString(" · ")

@Composable
private fun textStyleSummary(prefs: SharedPreferences): String {
    val size = prefs.getInt(RootConstants.KEY_HOOK_TEXT_SIZE, RootConstants.DEFAULT_HOOK_TEXT_SIZE)
    val weight = if (IslandFontWeightMode.read(prefs) == IslandFontWeightMode.CUSTOM) {
        stringResource(
            R.string.summary_lyrics_font_weight_custom,
            prefs.getInt(RootConstants.KEY_HOOK_FONT_WEIGHT, RootConstants.DEFAULT_HOOK_FONT_WEIGHT),
        )
    } else {
        stringResource(R.string.summary_lyrics_font_weight_system)
    }
    val fading = prefs.getInt(RootConstants.KEY_HOOK_FADING_EDGE_LENGTH, RootConstants.DEFAULT_HOOK_FADING_EDGE_LENGTH)
    return joinSummary(
        listOf(
            stringResource(R.string.summary_lyrics_display_size, size),
            stringResource(fontColorModeLabelRes(readFontColorMode(prefs))),
            weight,
            stringResource(R.string.summary_lyrics_display_fading, fading),
        ),
    )
}

@Composable
private fun translationSummary(prefs: SharedPreferences): String {
    val mode = TranslationHelper.getTranslationDisplayMode(prefs)
    if (mode == RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_OFF) {
        return stringResource(R.string.option_translation_pronunciation_off)
    }
    return joinSummary(
        listOf(
            stringResource(
                if (mode == RootConstants.TRANSLATION_PRONUNCIATION_DISPLAY_TRANSLATION) {
                    R.string.option_translation_pronunciation_translation
                } else {
                    R.string.option_translation_pronunciation_pronunciation
                },
            ),
            stringResource(R.string.summary_lyrics_translation_fallback_on)
                .takeIf { TranslationHelper.isTranslationFallback(prefs) },
            stringResource(R.string.title_translation_only).takeIf {
                prefs.getBoolean(RootConstants.KEY_HOOK_TRANSLATION_ONLY, RootConstants.DEFAULT_HOOK_TRANSLATION_ONLY)
            },
            stringResource(R.string.title_swap_translation).takeIf {
                prefs.getBoolean(RootConstants.KEY_HOOK_SWAP_TRANSLATION, RootConstants.DEFAULT_HOOK_SWAP_TRANSLATION)
            },
        ),
    )
}

@Composable
private fun verbatimSummary(prefs: SharedPreferences): String = joinSummary(
    listOf(
        stringResource(
            if (prefs.getBoolean(RootConstants.KEY_HOOK_GRADIENT_PROGRESS, RootConstants.DEFAULT_HOOK_GRADIENT_PROGRESS)) {
                R.string.summary_lyrics_verbatim_gradient
            } else {
                R.string.summary_lyrics_verbatim_crisp
            },
        ),
        stringResource(R.string.title_syllable_relative).takeIf {
            prefs.getBoolean(RootConstants.KEY_HOOK_SYLLABLE_RELATIVE, RootConstants.DEFAULT_HOOK_SYLLABLE_RELATIVE)
        },
        stringResource(R.string.summary_lyrics_verbatim_word_motion_on).takeIf {
            prefs.getBoolean(RootConstants.KEY_HOOK_WORD_MOTION_ENABLED, RootConstants.DEFAULT_HOOK_WORD_MOTION_ENABLED)
        },
    ),
)

@Composable
private fun scrollSummary(prefs: SharedPreferences, includeSongInfo: Boolean): String {
    val lyrics = if (prefs.getBoolean(RootConstants.KEY_HOOK_MARQUEE_MODE, RootConstants.DEFAULT_HOOK_MARQUEE_MODE)) {
        stringResource(
            R.string.summary_lyrics_scroll_enabled,
            prefs.getInt(RootConstants.KEY_HOOK_MARQUEE_SPEED, RootConstants.DEFAULT_HOOK_MARQUEE_SPEED),
        )
    } else {
        stringResource(R.string.summary_lyrics_scroll_disabled)
    }
    val songInfo = stringResource(R.string.summary_lyrics_scroll_metadata_on).takeIf {
        includeSongInfo && prefs.getBoolean(
            RootConstants.KEY_HOOK_MARQUEE_METADATA_MODE,
            RootConstants.DEFAULT_HOOK_MARQUEE_METADATA_MODE,
        )
    }
    return joinSummary(listOf(lyrics, songInfo))
}

@Composable
private fun animationSummary(prefs: SharedPreferences): String {
    if (!prefs.getBoolean(RootConstants.KEY_HOOK_ANIM_ENABLE, RootConstants.DEFAULT_HOOK_ANIM_ENABLE)) {
        return stringResource(R.string.option_anim_none)
    }
    val id = prefs.getString(RootConstants.KEY_HOOK_ANIM_ID, RootConstants.DEFAULT_HOOK_ANIM_ID)
        ?: RootConstants.DEFAULT_HOOK_ANIM_ID
    val rate = prefs.getString(RootConstants.KEY_HOOK_SWITCH_ANIM_RATE, RootConstants.DEFAULT_HOOK_SWITCH_ANIM_RATE)
    val rateText = if (rate == RootConstants.SWITCH_ANIM_RATE_CUSTOM) {
        val factor = RootConstants.resolveSwitchAnimRateFactor(
            rate,
            FloatPreferences.read(prefs, RootConstants.KEY_HOOK_SWITCH_ANIM_CUSTOM_RATE, RootConstants.DEFAULT_HOOK_SWITCH_ANIM_CUSTOM_RATE),
        )
        stringResource(R.string.summary_lyrics_anim_custom_rate, factor)
    } else {
        stringResource(
            when (rate) {
                RootConstants.SWITCH_ANIM_RATE_SWIFT -> R.string.option_switch_anim_rate_swift
                RootConstants.SWITCH_ANIM_RATE_MODERATE -> R.string.option_switch_anim_rate_moderate
                else -> R.string.option_switch_anim_rate_elegant
            },
        )
    }
    return joinSummary(listOf(animationLabelRes(id)?.let { stringResource(it) } ?: id, rateText))
}
