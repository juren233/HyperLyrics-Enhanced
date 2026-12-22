package com.juren233.hyperlyricsenhanced.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PersistentRoutesTest {
    @Test
    fun restoresStackAndArgumentsAfterUpdate() {
        val stack = listOf(Route.Main, Route.Settings(true), Route.MoreSettings)
        assertEquals(stack, PersistentRoutes.restore(PersistentRoutes.encode(stack), Route.Main))
    }

    @Test
    fun ignoresRemovedRoutesAndRespectsSetup() {
        assertEquals(listOf(Route.Main), PersistentRoutes.restore("""[{"type":"removed"}]""", Route.Main))
        val saved = PersistentRoutes.encode(listOf(Route.Main, Route.Settings()))
        assertEquals(listOf(Route.Setup), PersistentRoutes.restore(saved, Route.Setup))
        assertNull(PersistentRoutes.encode(listOf(Route.Setup)))
    }

    @Test
    fun skipsOversizedState() {
        assertNull(PersistentRoutes.encode(listOf(Route.Main, Route.OnlineLyricCacheSongDetail("a".repeat(20_000)))))
    }
}
