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
import org.junit.Assert.assertNull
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
        assertEquals(0, AppUpdateHelper.compareVersions("v2.6.0+build.1", "2.6.0+build.2"))
        assertTrue(AppUpdateHelper.isNewerVersion("2.6.0-10", "2.6.0-2a"))
    }

    @Test
    fun latestStableReleasePrefersReleaseApkAndIgnoresPublishOrder() {
        val latest = ReleaseChangelogParser.parseLatestRelease(
            """
            [
              {"tag_name":"v3.0.0","draft":true},
              {"tag_name":"v2.0.0","prerelease":true},
              {"tag_name":"v2.0.0-rc.1"},
              {"tag_name":"v1.9.0","published_at":"2026-12-01T12:00:00Z"},
              {"tag_name":"V1.10.0","published_at":"2026-11-01T12:00:00Z",
               "body":"## Fixes\n- Fixed stale notifications",
               "assets":[
                 {"name":"app.aab","browser_download_url":"bundle"},
                 {"name":"ByteMonitor-Debug.apk","browser_download_url":"debug"},
                 {"name":"ByteMonitor-release-unsigned.apk","browser_download_url":"unsigned"},
                 {"name":"ByteMonitor-release.apk","browser_download_url":"release","size":1234}
               ]},
              {"tag_name":"v1.8.0","body":null}
            ]
            """.trimIndent(),
        )!!
        assertEquals("1.10.0", latest.versionClean)
        assertEquals("ByteMonitor-release.apk", latest.apkFileName)
        assertEquals("release", latest.apkDownloadUrl)
        assertEquals(1234L, latest.apkSizeBytes)
        assertEquals(ChangelogCategory.FIXES, latest.sections.single().category)
        assertFalse(AppUpdateHelper.isNewerVersion("1.10.0", latest.tagName))
    }

    @Test
    fun emptyOrUnpublishedReleasesDoNotProduceAnUpdate() {
        assertNull(ReleaseChangelogParser.parseLatestRelease("[]"))
        assertNull(ReleaseChangelogParser.parseLatestRelease(
            """[{"tag_name":"v2","draft":true},{"tag_name":"v1","prerelease":true},{"tag_name":"nightly"}]""",
        ))
    }

    @Test
    fun latestReleaseNeverBorrowsAnApkFromAnotherVersion() {
        val release = ReleaseChangelogParser.parseLatestRelease(
            """[
                {"tag_name":"v0.0.1","assets":[{"name":"old.apk","browser_download_url":"old"}]},
                {"tag_name":"v0.0.3","assets":[]}
            ]""",
        )!!
        assertEquals("v0.0.3", release.tagName)
        assertNull(release.apkDownloadUrl)
        assertTrue(release.sections.isEmpty())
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
            * feat(ui): Add a download progress ring by @G0DBeasT in https://github.com/G0DBeasT/bytemonitor_lab/pull/12
            * fix(update): Always target highest SemVer release by @G0DBeasT in https://github.com/G0DBeasT/bytemonitor_lab/pull/13

            **Full Changelog**: https://github.com/G0DBeasT/bytemonitor_lab/compare/v1.0.0...v1.1.0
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
    fun testFullChangelogOnlyProducesEmptySections() {
        val markdown = """
            **Full Changelog**:
            https://github.com/G0DBeasT/bytemonitor_lab/commits/v0.0.1
        """.trimIndent()

        val sections = ReleaseChangelogParser.parseSections(markdown)
        assertTrue(sections.isEmpty())
    }

    @Test
    fun testSkippedUpdatesCompareAndSortAgainstLatest() {
        assertTrue(AppUpdateHelper.compareVersions("2.8.0", "2.4.0") > 0)
        assertTrue(AppUpdateHelper.isNewerVersion("1.0.0", "2.8.0"))

        fun release(tag: String, epoch: Long) = AppReleaseInfo(
            tagName = tag,
            publishedEpochMillis = epoch,
            apkDownloadUrl = null,
            apkFileName = null,
            apkSizeBytes = 0L,
            sections = emptyList(),
        )

        val sorted = AppUpdateHelper.sortReleasesNewestFirst(
            listOf(
                release("v0.0.1", 100L),
                release("v0.0.3", 200L),
                release("v0.0.2", 300L),
            ),
        )
        assertEquals(listOf("v0.0.3", "v0.0.2", "v0.0.1"), sorted.map { it.tagName })
    }
}
