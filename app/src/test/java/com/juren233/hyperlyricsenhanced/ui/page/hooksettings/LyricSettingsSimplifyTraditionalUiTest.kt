/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.ui.page.hooksettings

import android.content.Context
import android.content.SharedPreferences
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.text.TextLayoutResult
import androidx.core.content.edit
import com.juren233.hyperlyricsenhanced.R
import com.juren233.hyperlyricsenhanced.common.PrefsBridge
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.common.UIConstants
import com.juren233.hyperlyricsenhanced.ui.ComposeMainDispatcher
import com.juren233.hyperlyricsenhanced.ui.navigation.LocalNavigator
import com.juren233.hyperlyricsenhanced.ui.navigation.Navigator
import com.juren233.hyperlyricsenhanced.ui.utils.ThemeUtils
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [37], qualifiers = "zh-rCN-w393dp-h852dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LyricSettingsSimplifyTraditionalUiTest {

    @get:Rule
    val compose = createEmptyComposeRule()

    private lateinit var context: Context
    private lateinit var prefs: SharedPreferences
    private var controller: ActivityController<ComponentActivity>? = null

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        prefs = context.getSharedPreferences(UIConstants.PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit(commit = true) { clear() }
        PrefsBridge.init(context)
    }

    @After
    fun tearDown() {
        compose.mainClock.autoAdvance = true
        controller?.let(ComposeMainDispatcher::closeActivity)
        controller = null
        assertNull("Compose 主线程调度器还有没跑的任务", ComposeMainDispatcher.pendingWork())
    }

    private fun loadStrings(relativePath: String): Map<String, String> {
        val file = File(relativePath).takeIf(File::isFile) ?: File("app/$relativePath")
        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val nodes = doc.getElementsByTagName("string")
        return (0 until nodes.length).associate { index ->
            val node = nodes.item(index)
            node.attributes.getNamedItem("name").nodeValue to node.textContent.replace("\\'", "'")
        }
    }

    private fun assertTextDoesNotTruncate(text: String) {
        val node = compose.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
        val layout = layouts.first()
        for (line in 0 until layout.lineCount) {
            assertFalse("$text 第 $line 行不应被省略截断", layout.isLineEllipsized(line))
        }
        assertFalse("$text 不应高度溢出", layout.didOverflowHeight)
        assertFalse("$text 不应超出最大行数", layout.multiParagraph.didExceedMaxLines)
    }

    @Test
    fun pairedStrings_matchRequestedCopyAndExactAppleMusicPageName() {
        val zh = loadStrings("src/main/res/values/strings.xml")
        val en = loadStrings("src/main/res/values-en/strings.xml")

        assertEquals("繁中歌词转成简中", zh["title_simplify_traditional_lyrics"])
        assertEquals(
            "Apple Music 需在 Apple Music 体验优化页中设置",
            zh["summary_simplify_traditional_lyrics"],
        )
        assertEquals(
            "Convert Traditional Lyrics to Simplified",
            en["title_simplify_traditional_lyrics"],
        )
        assertEquals(
            "For Apple Music, configure in ${en["title_apple_music_optimization_page"]}",
            en["summary_simplify_traditional_lyrics"],
        )
        assertFalse(RootConstants.DEFAULT_HOOK_SIMPLIFY_TRADITIONAL_LYRICS)
    }

    @Test
    fun lyricSettingsPage_placesSwitchBelowRemoveSpacesAndPersistsToggle() {
        assumeTrue(runCatching { context.getString(R.string.title_simplify_traditional_lyrics) }.isSuccess)
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(LocalNavigator provides Navigator(mutableListOf())) {
                    LyricSettingsPage()
                }
            }
        }
        compose.waitForIdle()
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("繁中歌词转成简中"))
        compose.waitForIdle()

        val removeSpacesNode = compose.onNodeWithText("移除中日韩歌词中的空格").assertIsDisplayed()
        val simplifyNode = compose.onNodeWithText("繁中歌词转成简中").assertIsDisplayed()
        val summaryNode = compose.onNodeWithText("Apple Music 需在 Apple Music 体验优化页中设置").assertIsDisplayed()

        assertTrue(
            removeSpacesNode.getUnclippedBoundsInRoot().bottom <= simplifyNode.getUnclippedBoundsInRoot().top,
        )
        assertTextDoesNotTruncate("繁中歌词转成简中")
        assertTextDoesNotTruncate("Apple Music 需在 Apple Music 体验优化页中设置")

        assertFalse(
            prefs.getBoolean(
                RootConstants.KEY_HOOK_SIMPLIFY_TRADITIONAL_LYRICS,
                RootConstants.DEFAULT_HOOK_SIMPLIFY_TRADITIONAL_LYRICS,
            )
        )
        summaryNode.performClick()
        compose.waitForIdle()
        assertTrue(
            prefs.getBoolean(
                RootConstants.KEY_HOOK_SIMPLIFY_TRADITIONAL_LYRICS,
                RootConstants.DEFAULT_HOOK_SIMPLIFY_TRADITIONAL_LYRICS,
            )
        )

        simplifyNode.performClick()
        compose.waitForIdle()
        assertFalse(
            prefs.getBoolean(
                RootConstants.KEY_HOOK_SIMPLIFY_TRADITIONAL_LYRICS,
                RootConstants.DEFAULT_HOOK_SIMPLIFY_TRADITIONAL_LYRICS,
            )
        )
    }

    @Test
    @Config(qualifiers = "en-rUS-w393dp-h852dp-xxhdpi")
    fun lyricSettingsPage_englishCopyFitsWithoutTruncation() {
        assumeTrue(runCatching { context.getString(R.string.title_simplify_traditional_lyrics) }.isSuccess)
        controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller!!.get().setContent {
            ThemeUtils.MiuixThemeWrapper {
                CompositionLocalProvider(LocalNavigator provides Navigator(mutableListOf())) {
                    LyricSettingsPage()
                }
            }
        }
        compose.waitForIdle()
        compose.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasText("Convert Traditional Lyrics to Simplified"))
        compose.waitForIdle()

        compose.onNodeWithText("Convert Traditional Lyrics to Simplified").assertIsDisplayed()
        compose.onNodeWithText("For Apple Music, configure in Apple Music Optimizations").assertIsDisplayed()
        assertTextDoesNotTruncate("Convert Traditional Lyrics to Simplified")
        assertTextDoesNotTruncate("For Apple Music, configure in Apple Music Optimizations")
    }
}
