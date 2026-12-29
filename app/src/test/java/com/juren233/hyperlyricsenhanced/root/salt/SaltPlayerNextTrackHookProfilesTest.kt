package com.juren233.hyperlyricsenhanced.root.salt

import com.juren233.hyperlyricsenhanced.provider.OfficialProviderCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SaltPlayerNextTrackHookProfilesTest {
    @Test
    fun `native Lyricon boundary starts at Salt Player 12 2 0`() {
        assertFalse(SaltPlayerNextTrackHookProfiles.usesNativeLyricon("12.1.9"))
        assertTrue(SaltPlayerNextTrackHookProfiles.usesNativeLyricon("12.2.0"))
        assertTrue(SaltPlayerNextTrackHookProfiles.usesNativeLyricon("12.2.0-beta02"))
        assertTrue(SaltPlayerNextTrackHookProfiles.usesNativeLyricon("13.1.0"))
    }

    @Test
    fun `official catalog requires salt plugin only below 12 2 0`() {
        assertTrue(OfficialProviderCatalog.requiresPluginForPlayer("com.salt.music", "12.1.1"))
        assertTrue(OfficialProviderCatalog.requiresPluginForPlayer("com.salt.music", null))
        assertFalse(OfficialProviderCatalog.requiresPluginForPlayer("com.salt.music", "12.2.0"))
        assertFalse(OfficialProviderCatalog.requiresPluginForPlayer("com.salt.music", "13.1.0"))
    }

    @Test
    fun `controller query keeps stable runtime contracts for 12 x`() {
        val query = SaltPlayerNextTrackHookProfiles.controllerQuery(
            SaltPlayerNextTrackHookProfiles.resolve("12.2.1"),
        )
        assertEquals(SaltPlayerNextTrackHookProfiles.CACHE_KEY, query.cacheKey)
        assertEquals("com.salt.music.service.", query.declaringClassNamePrefix)
        assertEquals(
            listOf("com.salt.music.data.entry.Song", "long", "long", "java.lang.Long"),
            query.parameterTypeNames,
        )
        assertEquals("void", query.returnTypeName)
        assertEquals(true, query.isStatic)
    }

    @Test
    fun `controller query uses verified 13 1 0 signature for 13 x fallback`() {
        val query = SaltPlayerNextTrackHookProfiles.controllerQuery(
            SaltPlayerNextTrackHookProfiles.resolve("13.1.0"),
        )
        assertEquals(SaltPlayerNextTrackHookProfiles.CACHE_KEY_V13, query.cacheKey)
        assertEquals("com.salt.music.service.", query.declaringClassNamePrefix)
        assertEquals(
            listOf("com.salt.music.data.entry.Song", "java.util.List"),
            query.parameterTypeNames,
        )
        assertEquals("void", query.returnTypeName)
        assertEquals(true, query.isStatic)
    }

    @Test
    fun `state holder discovery uses getValue semantics instead of Kotlin class name`() {
        assertTrue(SaltPlayerNextTrackResolver.hasStateHolderContract(ObfuscatedStateHolder::class.java))
        assertFalse(SaltPlayerNextTrackResolver.hasStateHolderContract(NotAStateHolder::class.java))
    }

    @Test
    fun `resolver class loading and field discovery do not trigger controller static initializer`() {
        val loaded = SaltPlayerNextTrackResolver.loadControllerClass(
            ExplodingClinitController::class.java.name,
            ExplodingClinitController::class.java.classLoader!!,
        )
        SaltPlayerNextTrackResolver.createFromClass(
            loaded,
            SaltPlayerNextTrackHookProfiles.resolve("13.1.0"),
        )
        assertFalse(explodingClinitRan)
    }

    private class ObfuscatedStateHolder {
        fun getValue(): Any = Any()
    }

    private class NotAStateHolder {
        fun value(): Any = Any()
    }

    private class ExplodingClinitController {
        companion object {
            @JvmField
            val stateHolder: ObfuscatedStateHolder = run {
                explodingClinitRan = true
                error("controller <clinit> must not run during resolver discovery")
            }
        }
    }

    companion object {
        @Volatile
        private var explodingClinitRan = false
    }
}
