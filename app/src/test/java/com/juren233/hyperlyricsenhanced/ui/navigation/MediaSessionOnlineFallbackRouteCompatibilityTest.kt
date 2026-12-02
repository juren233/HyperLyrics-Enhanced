/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.ui.navigation

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaSessionOnlineFallbackRouteCompatibilityTest {
    @Test fun `legacy parameterless json decodes to showGuide false`() {
        val saved = """{"type":"com.juren233.hyperlyricsenhanced.ui.navigation.Route.MediaSessionOnlineFallbackPlayers"}"""
        val restored = Json.decodeFromString<Route>(saved)
        assertEquals(Route.MediaSessionOnlineFallbackPlayers(showGuide = false), restored)
        assertFalse((restored as Route.MediaSessionOnlineFallbackPlayers).showGuide)
        assertEquals(saved, Json.encodeToString<Route>(Route.MediaSessionOnlineFallbackPlayers()))
    }

    @Test fun `showGuide true serializes and deserializes cleanly`() {
        val route = Route.MediaSessionOnlineFallbackPlayers(showGuide = true)
        val encoded = Json.encodeToString<Route>(route)
        assertEquals(
            """{"type":"com.juren233.hyperlyricsenhanced.ui.navigation.Route.MediaSessionOnlineFallbackPlayers","showGuide":true}""",
            encoded,
        )
        val decoded = Json.decodeFromString<Route>(encoded)
        assertEquals(route, decoded)
        assertTrue((decoded as Route.MediaSessionOnlineFallbackPlayers).showGuide)
    }

    @Test fun `guide and default entries produce distinct saveable content keys`() {
        val defaultRoute = Route.MediaSessionOnlineFallbackPlayers()
        val guideRoute = Route.MediaSessionOnlineFallbackPlayers(showGuide = true)
        assertNotEquals(defaultRoute.toString(), guideRoute.toString())
    }
}
