/* Copyright 2026 juren233 */
package com.juren233.hyperlyricsenhanced.root.island

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MediaFreeformPendingIntentFallbackTest {

    @Test
    fun `non-activity media island pending intent resolves fallback target`() {
        val target = MediaFreeformPendingIntentFallback.resolveTarget(
            hasSbn = false,
            packageName = "com.luna.music",
            userId = 0,
            existingPendingIntentPresent = true,
            existingPendingIntentIsActivity = false,
        )
        assertEquals(MediaFreeformPendingIntentFallback.Target("com.luna.music", 0), target)
    }

    @Test
    fun `dual app user id is preserved and negative user id clamps to zero`() {
        assertEquals(
            MediaFreeformPendingIntentFallback.Target("com.luna.music", 999),
            MediaFreeformPendingIntentFallback.resolveTarget(
                hasSbn = false,
                packageName = "com.luna.music",
                userId = 999,
                existingPendingIntentPresent = true,
                existingPendingIntentIsActivity = false,
            ),
        )
        assertEquals(
            MediaFreeformPendingIntentFallback.Target("com.luna.music", 0),
            MediaFreeformPendingIntentFallback.resolveTarget(
                hasSbn = false,
                packageName = "com.luna.music",
                userId = -1,
                existingPendingIntentPresent = true,
                existingPendingIntentIsActivity = false,
            ),
        )
    }

    @Test
    fun `activity pending intent, sbn notifications, missing intent, and blank package are skipped`() {
        assertNull(
            MediaFreeformPendingIntentFallback.resolveTarget(
                hasSbn = false,
                packageName = "com.apple.android.music",
                userId = 0,
                existingPendingIntentPresent = true,
                existingPendingIntentIsActivity = true,
            ),
        )
        assertNull(
            MediaFreeformPendingIntentFallback.resolveTarget(
                hasSbn = true,
                packageName = "com.luna.music",
                userId = 0,
                existingPendingIntentPresent = true,
                existingPendingIntentIsActivity = false,
            ),
        )
        assertNull(
            MediaFreeformPendingIntentFallback.resolveTarget(
                hasSbn = false,
                packageName = "com.android.systemui",
                userId = 0,
                existingPendingIntentPresent = false,
                existingPendingIntentIsActivity = false,
            ),
        )
        assertNull(
            MediaFreeformPendingIntentFallback.resolveTarget(
                hasSbn = false,
                packageName = "  ",
                userId = 0,
                existingPendingIntentPresent = true,
                existingPendingIntentIsActivity = false,
            ),
        )
    }

    @Test
    fun `request codes separate packages and users`() {
        val mainLuna = MediaFreeformPendingIntentFallback.requestCodeFor("com.luna.music", 0)
        val dualLuna = MediaFreeformPendingIntentFallback.requestCodeFor("com.luna.music", 999)
        val otherApp = MediaFreeformPendingIntentFallback.requestCodeFor("com.salt.music", 0)
        assertNotEquals(mainLuna, dualLuna)
        assertNotEquals(mainLuna, otherApp)
    }
}
