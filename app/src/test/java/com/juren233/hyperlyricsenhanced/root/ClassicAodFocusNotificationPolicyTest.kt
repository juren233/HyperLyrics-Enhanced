package com.juren233.hyperlyricsenhanced.root

import android.os.Process
import com.juren233.hyperlyricsenhanced.common.RootConstants
import com.juren233.hyperlyricsenhanced.service.ClassicAodFocusRefreshProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.InvocationTargetException

class ClassicAodFocusNotificationPolicyTest {

    @Test
    fun `requires autostart only for enabled classic aod song info`() {
        assertTrue(
            ClassicAodFocusNotificationPolicy.requiresAutoStart(
                aodLyricsEnabled = true,
                songInfoDisplayStyle =
                    RootConstants.AOD_SONG_INFO_DISPLAY_STYLE_FOCUS_NOTIFICATION
            )
        )
    }

    @Test
    fun `does not require autostart when aod lyrics are disabled`() {
        assertFalse(
            ClassicAodFocusNotificationPolicy.requiresAutoStart(
                aodLyricsEnabled = false,
                songInfoDisplayStyle =
                    RootConstants.AOD_SONG_INFO_DISPLAY_STYLE_FOCUS_NOTIFICATION
            )
        )
    }

    @Test
    fun `does not require autostart when song info is hidden`() {
        assertFalse(
            ClassicAodFocusNotificationPolicy.requiresAutoStart(
                aodLyricsEnabled = true,
                songInfoDisplayStyle =
                    RootConstants.AOD_SONG_INFO_DISPLAY_STYLE_TEXT_EMBEDDED
            )
        )
    }

    @Test
    fun `skips recovery while fullscreen aod is active and runs when disabled`() {
        assertFalse(
            ClassicAodFocusNotificationPolicy.shouldAttemptRecovery(
                aodLyricsEnabled = true,
                songInfoDisplayStyle =
                    RootConstants.AOD_SONG_INFO_DISPLAY_STYLE_FOCUS_NOTIFICATION,
                fullScreenAodActive = true,
            )
        )
        assertTrue(
            ClassicAodFocusNotificationPolicy.shouldAttemptRecovery(
                aodLyricsEnabled = true,
                songInfoDisplayStyle =
                    RootConstants.AOD_SONG_INFO_DISPLAY_STYLE_FOCUS_NOTIFICATION,
                fullScreenAodActive = false,
            )
        )
    }

    @Test
    fun `song signature changes for a different track identifier`() {
        val first = ClassicAodFocusNotificationPolicy.songSignature(
            packageName = "com.apple.android.music",
            identifier = "first",
            title = "Song",
            artist = "Artist",
            format = RootConstants.AOD_SONG_INFO_FORMAT_TITLE_ARTIST,
        )
        val second = ClassicAodFocusNotificationPolicy.songSignature(
            packageName = "com.apple.android.music",
            identifier = "second",
            title = "Song",
            artist = "Artist",
            format = RootConstants.AOD_SONG_INFO_FORMAT_TITLE_ARTIST,
        )

        assertNotEquals(first, second)
    }

    @Test
    fun `alternates classic aod notification ids on every new song`() {
        assertEquals(
            2004,
            ClassicAodFocusNotificationPolicy.nextNotificationId(
                activeNotificationId = null,
                primaryNotificationId = 2004,
                secondaryNotificationId = 2005,
            )
        )
        assertEquals(
            2005,
            ClassicAodFocusNotificationPolicy.nextNotificationId(
                activeNotificationId = 2004,
                primaryNotificationId = 2004,
                secondaryNotificationId = 2005,
            )
        )
    }

    @Test
    fun `fullscreen aod is active only for the enabled raw setting`() {
        assertTrue(ClassicAodFocusNotificationPolicy.isFullScreenAodActive("1"))
    }

    @Test
    fun `classic aod stays active when fullscreen aod is disabled or unknown`() {
        assertFalse(ClassicAodFocusNotificationPolicy.isFullScreenAodActive("0"))
        assertFalse(ClassicAodFocusNotificationPolicy.isFullScreenAodActive(null))
        assertFalse(ClassicAodFocusNotificationPolicy.isFullScreenAodActive(""))
        assertFalse(ClassicAodFocusNotificationPolicy.isFullScreenAodActive("2"))
        assertFalse(ClassicAodFocusNotificationPolicy.isFullScreenAodActive("true"))
    }

    @Test
    fun `fullscreen aod setting key matches the verified system key`() {
        assertEquals("full_screen_aod_on", ClassicAodFocusNotificationPolicy.SETTING_FULL_SCREEN_AOD_ON)
    }

    @Test
    fun `media session from the current lyric player is shown`() {
        assertTrue(
            ClassicAodFocusNotificationPolicy.isLyricPlayer(
                targetPackageName = "com.netease.cloudmusic",
                lyricPackageName = "com.netease.cloudmusic",
            )
        )
    }

    @Test
    fun `media session from another app is not shown`() {
        assertFalse(
            ClassicAodFocusNotificationPolicy.isLyricPlayer(
                targetPackageName = "tv.danmaku.bili",
                lyricPackageName = "com.netease.cloudmusic",
            )
        )
    }

    @Test
    fun `nothing is shown before systemui reports a lyric player`() {
        assertFalse(
            ClassicAodFocusNotificationPolicy.isLyricPlayer(
                targetPackageName = "com.netease.cloudmusic",
                lyricPackageName = null,
            )
        )
        assertFalse(
            ClassicAodFocusNotificationPolicy.isLyricPlayer(
                targetPackageName = "",
                lyricPackageName = "",
            )
        )
    }

    @Test
    fun `prefers the lyric player among concurrent sessions`() {
        val sessions = listOf("tv.danmaku.bili", "com.netease.cloudmusic")

        assertEquals(
            "com.netease.cloudmusic",
            ClassicAodFocusNotificationPolicy.preferLyricPlayer(
                items = sessions,
                packageOf = { it },
                lyricPackageName = "com.netease.cloudmusic",
            ),
        )
    }

    @Test
    fun `keeps the first session when no lyric player is known or present`() {
        val sessions = listOf("tv.danmaku.bili", "com.netease.cloudmusic")

        assertEquals(
            "tv.danmaku.bili",
            ClassicAodFocusNotificationPolicy.preferLyricPlayer(sessions, { it }, null),
        )
        assertEquals(
            "tv.danmaku.bili",
            ClassicAodFocusNotificationPolicy.preferLyricPlayer(sessions, { it }, "com.spotify.music"),
        )
        assertEquals(
            null,
            ClassicAodFocusNotificationPolicy.preferLyricPlayer(emptyList<String>(), { it }, "x"),
        )
    }

    @Test
    fun `detects security exception directly and inside invocation target exception`() {
        val direct = SecurityException("uid 10230 does not have android.permission.MANAGE_APP_OPS_MODES.")
        val wrapped = InvocationTargetException(direct)
        val deeplyWrapped = RuntimeException("wrapper", wrapped)

        assertTrue(ClassicAodFocusNotificationPolicy.isPermissionDenied(direct))
        assertTrue(ClassicAodFocusNotificationPolicy.isPermissionDenied(wrapped))
        assertTrue(ClassicAodFocusNotificationPolicy.isPermissionDenied(deeplyWrapped))
        assertFalse(ClassicAodFocusNotificationPolicy.isPermissionDenied(IllegalStateException("AppOpsManager unavailable")))
        assertFalse(ClassicAodFocusNotificationPolicy.isPermissionDenied(InvocationTargetException(IllegalArgumentException("bad op"))))
    }

    @Test
    fun `autostart permission denial does not block completed direct rebind`() {
        val eval = ClassicAodFocusNotificationPolicy.evaluateRecovery(
            autoStartOutcome = ClassicAodFocusNotificationPolicy.RecoveryStepOutcome.PERMISSION_DENIED,
            rebindOutcome = ClassicAodFocusNotificationPolicy.RecoveryStepOutcome.SUCCEEDED,
        )

        assertTrue(eval.markCompleted)
        assertFalse(eval.requestAppRebindFallback)
    }

    @Test
    fun `direct rebind permission denial marks recovery done and delegates to app refresh fallback`() {
        val eval = ClassicAodFocusNotificationPolicy.evaluateRecovery(
            autoStartOutcome = ClassicAodFocusNotificationPolicy.RecoveryStepOutcome.PERMISSION_DENIED,
            rebindOutcome = ClassicAodFocusNotificationPolicy.RecoveryStepOutcome.PERMISSION_DENIED,
        )

        assertTrue(eval.markCompleted)
        assertTrue(eval.requestAppRebindFallback)
    }

    @Test
    fun `non-permission rebind failure stays retryable without app fallback`() {
        val eval = ClassicAodFocusNotificationPolicy.evaluateRecovery(
            autoStartOutcome = ClassicAodFocusNotificationPolicy.RecoveryStepOutcome.SUCCEEDED,
            rebindOutcome = ClassicAodFocusNotificationPolicy.RecoveryStepOutcome.FAILED,
        )

        assertFalse(eval.markCompleted)
        assertFalse(eval.requestAppRebindFallback)
    }

    @Test
    fun `refresh provider authorizes system uid, multi-user system uid, and separated systemui uid`() {
        assertTrue(
            ClassicAodFocusRefreshProvider.isAuthorizedSystemUiCaller(
                callingUid = Process.SYSTEM_UID,
                callerPackages = emptyArray(),
            )
        )
        assertTrue(
            ClassicAodFocusRefreshProvider.isAuthorizedSystemUiCaller(
                callingUid = 99901000,
                callerPackages = emptyArray(),
            )
        )
        assertTrue(
            ClassicAodFocusRefreshProvider.isAuthorizedSystemUiCaller(
                callingUid = 10230,
                callerPackages = arrayOf("com.android.systemui"),
            )
        )
        assertFalse(
            ClassicAodFocusRefreshProvider.isAuthorizedSystemUiCaller(
                callingUid = 10230,
                callerPackages = arrayOf("com.example.untrusted"),
            )
        )
        assertFalse(
            ClassicAodFocusRefreshProvider.isAuthorizedSystemUiCaller(
                callingUid = 10230,
                callerPackages = emptyArray(),
            )
        )
        assertFalse(
            ClassicAodFocusRefreshProvider.isAuthorizedSystemUiCaller(
                callingUid = -1,
                callerPackages = emptyArray(),
            )
        )
    }
}
