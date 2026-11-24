package com.godbeast.datamonitor.utils

import com.godbeast.datamonitor.data.update.AppUpdateHelper
import com.godbeast.datamonitor.data.update.ReleaseChangelogParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateHelperTest {

    @Test
    fun testIsNewerVersionNumeric() {
        assertTrue(AppUpdateHelper.isNewerVersion("2.5.0", "2.5.1"))
        assertTrue(AppUpdateHelper.isNewerVersion("2.5.0", "v2.5.1"))
        assertTrue(AppUpdateHelper.isNewerVersion("v2.5.0", "V2.6.0"))
        assertTrue(AppUpdateHelper.isNewerVersion("2.5", "2.5.1"))
        assertTrue(AppUpdateHelper.isNewerVersion("2.5.0", "3.0.0"))

        assertFalse(AppUpdateHelper.isNewerVersion("2.5.1", "2.5.0"))
        assertFalse(AppUpdateHelper.isNewerVersion("2.5.0", "2.5.0"))
        assertFalse(AppUpdateHelper.isNewerVersion("v2.5.0", "2.5.0"))
        assertFalse(AppUpdateHelper.isNewerVersion("3.0.0", "2.9.9"))
    }

    @Test
    fun testIsNewerVersionPreRelease() {
        // Pre-release upgrading to higher pre-release
        assertTrue(AppUpdateHelper.isNewerVersion("2.6.0-dev.1", "2.6.0-dev.2"))
        assertTrue(AppUpdateHelper.isNewerVersion("2.6.0-dev.9", "2.6.0-dev.10"))
        assertFalse(AppUpdateHelper.isNewerVersion("2.6.0-dev.10", "2.6.0-dev.9"))

        // Pre-release upgrading to final stable
        assertTrue(AppUpdateHelper.isNewerVersion("2.6.0-dev.5", "2.6.0"))
        assertTrue(AppUpdateHelper.isNewerVersion("2.6.0-rc1", "2.6.0"))

        // Stable should not downgrade to pre-release of same base
        assertFalse(AppUpdateHelper.isNewerVersion("2.6.0", "2.6.0-dev.5"))
    }

    @Test
    fun testChangelogParserSections() {
        val markdown = """
            ## Features
            - Added interactive scrub bar chart with dual tones (#42)
            - Added skeleton shimmer loading animation
            
            ### Bug Fixes
            * Fixed UI lag on startup
            * Fixed zero-traffic bucket cache misses
            
            ## Performance
            - Reduced Binder IPC calls from 48 to 2
        """.trimIndent()

        val sections = ReleaseChangelogParser.parseSections(markdown)
        assertEquals(3, sections.size)

        val features = sections.firstOrNull { it.title.contains("Features", true) }
        val fixes = sections.firstOrNull { it.title.contains("Fixes", true) }
        val perf = sections.firstOrNull { it.title.contains("Performance", true) }

        assertEquals(2, features?.items?.size)
        assertEquals(2, fixes?.items?.size)
        assertEquals(1, perf?.items?.size)

        // Check that PR reference was stripped cleanly
        assertTrue(features?.items?.first()?.contains("dual tones") == true)
        assertFalse(features?.items?.first()?.contains("#42") == true)
    }
}
