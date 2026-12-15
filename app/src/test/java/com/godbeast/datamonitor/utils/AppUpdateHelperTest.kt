package com.godbeast.datamonitor.utils

import com.godbeast.datamonitor.data.update.AppReleaseInfo
import com.godbeast.datamonitor.data.update.AppUpdateHelper
import com.godbeast.datamonitor.data.update.ChangelogCategory
import com.godbeast.datamonitor.data.update.ReleaseChangelogParser
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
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
    fun testClassifyCategory() {
        assertEquals(ChangelogCategory.NEW, ReleaseChangelogParser.classifyCategory("Features"))
        assertEquals(ChangelogCategory.NEW, ReleaseChangelogParser.classifyCategory("What's New"))
        assertEquals(ChangelogCategory.NEW, ReleaseChangelogParser.classifyCategory("Added"))
        assertEquals(ChangelogCategory.NEW, ReleaseChangelogParser.classifyCategory("Highlights"))

        assertEquals(ChangelogCategory.FIXES, ReleaseChangelogParser.classifyCategory("Bug Fixes"))
        assertEquals(ChangelogCategory.FIXES, ReleaseChangelogParser.classifyCategory("Fixes"))

        assertEquals(ChangelogCategory.PERFORMANCE, ReleaseChangelogParser.classifyCategory("Performance"))
        assertEquals(ChangelogCategory.PERFORMANCE, ReleaseChangelogParser.classifyCategory("Optimizations"))
        assertEquals(ChangelogCategory.PERFORMANCE, ReleaseChangelogParser.classifyCategory("Improvements"))
        assertEquals(ChangelogCategory.PERFORMANCE, ReleaseChangelogParser.classifyCategory("Refactors"))

        assertEquals(ChangelogCategory.OTHER, ReleaseChangelogParser.classifyCategory("Documentation"))
    }

    @Test
    fun testChangelogParserSectionsPrPreservationAndCommitStripping() {
        val markdown = """
            ## Features
            - **Scrub chart**: Added interactive scrub bar chart ([#1473](https://github.com/G0DBeasT/bytemonitor_lab/pull/1473)) (a1b2c3d)
            - Added skeleton shimmer loading animation [deadbeef](https://github.com/G0DBeasT/bytemonitor_lab/commit/deadbeef)
            
            ### Bug Fixes
            * Fixed UI lag on startup (#42)
            * Fixed zero-traffic bucket cache misses (0123456789abcdef)
            
            ## Performance
            - Reduced Binder IPC calls from 48 to 2
            
            ## Chores
            - Updated build scripts
        """.trimIndent()

        val sections = ReleaseChangelogParser.parseSections(markdown)
        assertEquals(4, sections.size)

        val newSection = sections.first { it.category == ChangelogCategory.NEW }
        val fixesSection = sections.first { it.category == ChangelogCategory.FIXES }
        val perfSection = sections.first { it.category == ChangelogCategory.PERFORMANCE }
        val otherSection = sections.first { it.category == ChangelogCategory.OTHER }

        assertEquals("New", newSection.title)
        assertEquals("Fixes", fixesSection.title)
        assertEquals("Performance", perfSection.title)
        assertEquals("Changes", otherSection.title)

        assertEquals(2, newSection.items.size)
        assertEquals(2, fixesSection.items.size)
        assertEquals(1, perfSection.items.size)
        assertEquals(1, otherSection.items.size)

        val firstNew = newSection.items[0]
        assertTrue(firstNew.contains("Scrub chart:"))
        assertFalse(firstNew.contains("**"))
        assertTrue("Expected #1473 PR ref to be preserved", firstNew.contains("#1473"))
        assertFalse("Expected commit hash to be stripped", firstNew.contains("a1b2c3d"))

        val secondNew = newSection.items[1]
        assertFalse("Expected linked commit hash to be stripped", secondNew.contains("deadbeef"))

        assertTrue("Expected #42 PR ref to be preserved", fixesSection.items[0].contains("#42"))
        assertFalse("Expected long commit hash to be stripped", fixesSection.items[1].contains("0123456789abcdef"))
    }

    @Test
    fun testFormatRelativeDate() {
        val zone = ZoneOffset.UTC
        val today = LocalDate.of(2026, 11, 28)

        fun instantFor(date: LocalDate): Instant = date.atTime(12, 0).toInstant(zone)

        assertEquals("Today", ReleaseChangelogParser.formatRelativeDate(instantFor(today), zone, today))
        assertEquals("Yesterday", ReleaseChangelogParser.formatRelativeDate(instantFor(today.minusDays(1)), zone, today))
        assertEquals("2 days ago", ReleaseChangelogParser.formatRelativeDate(instantFor(today.minusDays(2)), zone, today))
        assertEquals("10 days ago", ReleaseChangelogParser.formatRelativeDate(instantFor(today.minusDays(10)), zone, today))
        assertEquals("16-Nov-2026", ReleaseChangelogParser.formatRelativeDate(instantFor(LocalDate.of(2026, 11, 16)), zone, today))
    }

    @Test
    fun testWhatChangedConventionalBulletsSplitIntoNewAndFixes() {
        val markdown = """
            ## What's Changed
            * feat(ui): Add curvy wave release timeline by @G0DBeasT in https://github.com/G0DBeasT/bytemonitor/pull/12
            * fix(update): Always target highest SemVer release by @G0DBeasT in https://github.com/G0DBeasT/bytemonitor/pull/13

            **Full Changelog**: https://github.com/G0DBeasT/bytemonitor/compare/v1.0.0...v1.1.0
        """.trimIndent()

        val sections = ReleaseChangelogParser.parseSections(markdown)
        assertEquals(2, sections.size)
        assertEquals(ChangelogCategory.NEW, sections[0].category)
        assertEquals(ChangelogCategory.FIXES, sections[1].category)
        assertTrue(sections[0].items.first().contains("#12"))
        assertTrue(sections[1].items.first().contains("#13"))
        assertFalse(sections.any { s -> s.items.any { it.contains("Full Changelog") } })
    }

    @Test
    fun testSkippedUpdatesCompareAgainstLatest() {
        assertTrue(AppUpdateHelper.compareVersions("2.8.0", "2.4.0") > 0)
        assertTrue(AppUpdateHelper.isNewerVersion("1.0.0", "2.8.0"))
    }

    @Test
    fun testSortReleasesNewestFirstBySemVerAndTimestamp() {
        fun release(tag: String, epochMillis: Long) = AppReleaseInfo(
            tagName = tag,
            versionClean = tag.removePrefix("v"),
            publishedDate = "",
            relativeDate = "",
            publishedEpochMillis = epochMillis,
            isPreRelease = false,
            htmlUrl = "",
            apkDownloadUrl = null,
            apkFileName = null,
            apkSizeBytes = 0L,
            sections = emptyList(),
            featureCount = 0,
            fixCount = 0,
            optimizationCount = 0,
        )

        val unsorted = listOf(
            release("v2.4.0", 2000L),
            release("v2.8.0", 1000L),
            release("v2.5.1", 3000L),
        )
        val sorted = AppUpdateHelper.sortReleasesNewestFirst(unsorted)
        assertEquals(listOf("v2.8.0", "v2.5.1", "v2.4.0"), sorted.map { it.tagName })
    }
}
