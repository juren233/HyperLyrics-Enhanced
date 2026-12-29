/*
 * Copyright 2026 juren233
 * Licensed under the Apache License, Version 2.0
 * http://www.apache.org/licenses/LICENSE-2.0
 */

package com.juren233.hyperlyricsenhanced.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LsposedManagerLauncherTest {

    @Test
    fun `candidateManagerPackages prioritizes Vector when framework name contains vector`() {
        assertEquals(
            listOf(
                LsposedManagerLauncher.VECTOR_MANAGER_PACKAGE,
                LsposedManagerLauncher.LSPOSED_MANAGER_PACKAGE,
            ),
            LsposedManagerLauncher.candidateManagerPackages("Vector"),
        )
        assertEquals(
            listOf(
                LsposedManagerLauncher.VECTOR_MANAGER_PACKAGE,
                LsposedManagerLauncher.LSPOSED_MANAGER_PACKAGE,
            ),
            LsposedManagerLauncher.candidateManagerPackages("JingMatrix-vector-102"),
        )
    }

    @Test
    fun `candidateManagerPackages prioritizes LSPosed otherwise`() {
        assertEquals(
            listOf(
                LsposedManagerLauncher.LSPOSED_MANAGER_PACKAGE,
                LsposedManagerLauncher.VECTOR_MANAGER_PACKAGE,
            ),
            LsposedManagerLauncher.candidateManagerPackages("LSPosed"),
        )
        assertEquals(
            listOf(
                LsposedManagerLauncher.LSPOSED_MANAGER_PACKAGE,
                LsposedManagerLauncher.VECTOR_MANAGER_PACKAGE,
            ),
            LsposedManagerLauncher.candidateManagerPackages(null),
        )
    }

    @Test
    fun `parseParasiticTargetFromActionScript extracts Vector and LSPosed targets`() {
        val vectorScript = """
            #!/system/bin/sh
            MANAGER_PACKAGE_NAME="org.matrix.vector.manager"
            INJECTED_PACKAGE_NAME="com.android.shell"
            am start -a android.intent.action.MAIN -c "${'$'}{MANAGER_PACKAGE_NAME}.LAUNCH_MANAGER" "${'$'}{INJECTED_PACKAGE_NAME}/.BugreportWarningActivity"
        """.trimIndent()
        assertEquals(
            "org.matrix.vector.manager" to "com.android.shell",
            LsposedManagerLauncher.parseParasiticTargetFromActionScript(vectorScript),
        )

        val lsposedScript = """
            MANAGER_PACKAGE_NAME='org.lsposed.manager'
            INJECTED_PACKAGE_NAME=com.android.systemui
            echo LAUNCH_MANAGER
        """.trimIndent()
        assertEquals(
            "org.lsposed.manager" to "com.android.systemui",
            LsposedManagerLauncher.parseParasiticTargetFromActionScript(lsposedScript),
        )
    }

    @Test
    fun `parseParasiticTargetFromActionScript rejects invalid package characters and missing fields`() {
        val injectedSemicolon = """
            MANAGER_PACKAGE_NAME="org.lsposed.manager;rm -rf /"
            INJECTED_PACKAGE_NAME="com.android.shell"
        """.trimIndent()
        val injectedSpace = """
            MANAGER_PACKAGE_NAME="org.lsposed.manager"
            INJECTED_PACKAGE_NAME="com.android.shell extra"
        """.trimIndent()
        val missingInjected = """
            MANAGER_PACKAGE_NAME="org.lsposed.manager"
        """.trimIndent()

        assertNull(LsposedManagerLauncher.parseParasiticTargetFromActionScript(injectedSemicolon))
        assertNull(LsposedManagerLauncher.parseParasiticTargetFromActionScript(injectedSpace))
        assertNull(LsposedManagerLauncher.parseParasiticTargetFromActionScript(missingInjected))
    }

    @Test
    fun `parseParasiticTargetFromActionScript ignores commented assignments`() {
        val script = """
            # MANAGER_PACKAGE_NAME="org.fake.commented"
            # INJECTED_PACKAGE_NAME="com.fake.shell"
            MANAGER_PACKAGE_NAME="org.matrix.vector.manager" # inline comment
            INJECTED_PACKAGE_NAME="com.android.shell"
        """.trimIndent()
        assertEquals(
            "org.matrix.vector.manager" to "com.android.shell",
            LsposedManagerLauncher.parseParasiticTargetFromActionScript(script),
        )
    }

    @Test
    fun `buildParasiticLaunchOrder prioritizes current framework and retains default fallback`() {
        val ordered = LsposedManagerLauncher.buildParasiticLaunchOrder(
            scriptTargets = listOf(
                "org.lsposed.manager" to "com.android.shell",
                "org.matrix.vector.manager" to "com.custom.host",
            ),
            candidateManagers = listOf("org.matrix.vector.manager", "org.lsposed.manager"),
            hasBoundService = true,
        )
        assertEquals(
            listOf(
                "org.matrix.vector.manager" to "com.custom.host",
                "org.lsposed.manager" to "com.android.shell",
                "org.matrix.vector.manager" to "com.android.shell",
            ),
            ordered,
        )
    }
}
