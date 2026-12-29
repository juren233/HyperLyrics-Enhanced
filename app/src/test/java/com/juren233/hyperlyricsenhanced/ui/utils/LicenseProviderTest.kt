/*
 * Copyright 2026 juren233
 * Licensed under the GNU General Public License v3.0
 */

package com.juren233.hyperlyricsenhanced.ui.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class LicenseProviderTest {

    @Test
    fun hyperLyricIsFirstAndRestSortedAlphabeticallyIgnoreCase() {
        val licenses = LicenseProvider.getLicenses()
        assertTrue(licenses.size > 1)
        assertEquals("HyperLyric", licenses.first().name)

        val restNames = licenses.drop(1).map { it.name }
        val expectedOrder = restNames.sortedWith(
            compareBy<String> { it.lowercase(Locale.ROOT) }.thenBy { it },
        )
        assertEquals(expectedOrder, restNames)
    }

    @Test
    fun entriesAreCompleteAndUnique() {
        val licenses = LicenseProvider.getLicenses()
        assertEquals(licenses.size, licenses.map { it.name.lowercase(Locale.ROOT) }.toSet().size)
        assertEquals(licenses.size, licenses.map { it.url.lowercase(Locale.ROOT) }.toSet().size)
        licenses.forEach { item ->
            assertTrue("blank name: $item", item.name.isNotBlank())
            assertTrue("blank author: $item", item.author.isNotBlank())
            assertTrue("non-https url: $item", item.url.startsWith("https://"))
        }
    }
}
