package com.godbeast.datamonitor.data.history

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ArchiveBackupPolicyTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun createValidHeaderFile(name: String, totalBytes: Int = 4096): File {
        val file = tempFolder.newFile(name)
        val bytes = ByteArray(totalBytes)
        val magic = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
        magic.copyInto(bytes)
        file.writeBytes(bytes)
        return file
    }

    @Test
    fun isHealthySqliteArchive_rejectsMissingEmptyTruncatedAndCorruptFiles() {
        val missing = File(tempFolder.root, "missing.bmarchive")
        assertFalse(ArchiveBackup.isHealthySqliteArchive(missing) { true })

        val empty = tempFolder.newFile("empty.bmarchive")
        assertFalse(ArchiveBackup.isHealthySqliteArchive(empty) { true })

        val truncated = tempFolder.newFile("truncated.bmarchive").apply {
            writeBytes("SQLite format 3\u0000short".toByteArray(Charsets.US_ASCII))
        }
        assertFalse(ArchiveBackup.isHealthySqliteArchive(truncated) { true })

        val corruptHeader = tempFolder.newFile("corrupt.bmarchive").apply {
            writeBytes(ByteArray(512) { 0x5A })
        }
        assertFalse(ArchiveBackup.isHealthySqliteArchive(corruptHeader) { true })
    }

    @Test
    fun isHealthySqliteArchive_acceptsHealthyAndRejectsFailedIntegrity() {
        val valid = createValidHeaderFile("healthy.bmarchive")

        assertTrue(ArchiveBackup.isHealthySqliteArchive(valid) { true })
        assertFalse(ArchiveBackup.isHealthySqliteArchive(valid) { false })
    }

    @Test
    fun selectBackupFilesToDelete_keepsAtMostLatestPlusThreeMonthlyAndRemovesDuplicates() {
        val entries = listOf(
            "bytemonitor-latest.bmarchive" to "latest-canonical",
            "bytemonitor-latest.bmarchive (1)" to "latest-dup-1",
            "bytemonitor-latest (2).bmarchive" to "latest-dup-2",
            "bytemonitor-2026-12.bmarchive" to "2026-12-canonical",
            "bytemonitor-2026-12 (1).bmarchive" to "2026-12-dup-1",
            "bytemonitor-2026-11 (1).bmarchive" to "2026-11-active-owned",
            "bytemonitor-2026-11.bmarchive (2)" to "2026-11-dup-2",
            "bytemonitor-2026-10.bmarchive" to "2026-10-canonical",
            "bytemonitor-2026-09.bmarchive" to "2026-09-old",
            "bytemonitor-2026-08 (1).bmarchive" to "2026-08-old-dup",
            "unrelated-notes.txt" to "unrelated",
        )

        val toDelete = ArchiveBackup.selectBackupFilesToDelete(entries, maxMonthlySnapshots = 3)
        val kept = entries.map { it.second }.filterNot { it in toDelete }

        assertEquals(
            listOf(
                "latest-canonical",
                "2026-12-canonical",
                "2026-11-active-owned",
                "2026-10-canonical",
                "unrelated",
            ),
            kept,
        )
        assertEquals(
            setOf(
                "latest-dup-1",
                "latest-dup-2",
                "2026-12-dup-1",
                "2026-11-dup-2",
                "2026-09-old",
                "2026-08-old-dup",
            ),
            toDelete.toSet(),
        )
    }

    @Test
    fun selectBackupFilesToDelete_keepsOnlyFourBackupFilesEvenWithManyLatestAndOldMonths() {
        val entries = listOf(
            "bytemonitor-latest (3).bmarchive" to "L3",
            "bytemonitor-latest (2).bmarchive" to "L2",
            "bytemonitor-latest (1).bmarchive" to "L1",
            "bytemonitor-2026-12.bmarchive" to "M12",
            "bytemonitor-2026-11.bmarchive" to "M11",
            "bytemonitor-2026-10.bmarchive" to "M10",
            "bytemonitor-2026-09.bmarchive" to "M09",
            "bytemonitor-2026-07.bmarchive" to "M07",
        )

        val toDelete = ArchiveBackup.selectBackupFilesToDelete(entries, maxMonthlySnapshots = 3)
        val remaining = entries.map { it.second }.filterNot { it in toDelete }

        assertEquals(4, remaining.size)
        assertEquals(listOf("L3", "M12", "M11", "M10"), remaining)
    }

    @Test
    fun orderRestoreCandidates_ordersLatestFirstThenMonthlyDescending() {
        val safEntries = listOf(
            "bytemonitor-2026-10.bmarchive" to "2026-10",
            "bytemonitor-2026-12 (1).bmarchive" to "2026-12-dup",
            "bytemonitor-latest (1).bmarchive" to "latest-dup",
            "bytemonitor-2026-11.bmarchive" to "2026-11",
            "bytemonitor-latest.bmarchive" to "latest",
            "bytemonitor-2026-12.bmarchive" to "2026-12",
            "other-file.txt" to "ignore",
        )

        val orderedSaf = ArchiveBackup.orderRestoreCandidates(safEntries, preferCanonicalFirst = true)
        assertEquals(
            listOf("latest", "latest-dup", "2026-12", "2026-12-dup", "2026-11", "2026-10"),
            orderedSaf,
        )

        // MediaStore mode preserves DATE_MODIFIED DESC order for latest and within the same month
        val mediaStoreEntries = listOf(
            "bytemonitor-latest (2).bmarchive" to "latest-newest-owned",
            "bytemonitor-latest.bmarchive" to "latest-older",
            "bytemonitor-2026-11 (1).bmarchive" to "2026-11-newest",
            "bytemonitor-2026-12.bmarchive" to "2026-12",
            "bytemonitor-2026-11.bmarchive" to "2026-11-older",
            "bytemonitor-2026-10.bmarchive" to "2026-10",
        )

        val orderedMediaStore = ArchiveBackup.orderRestoreCandidates(
            mediaStoreEntries,
            preferCanonicalFirst = false,
        )
        assertEquals(
            listOf(
                "latest-newest-owned",
                "latest-older",
                "2026-12",
                "2026-11-newest",
                "2026-11-older",
                "2026-10",
            ),
            orderedMediaStore,
        )
    }

    @Test
    fun isAutoBackupDue_respectsSixHourCadenceFailureRetryAndForce() {
        val sixHoursMs = ArchiveBackup.AUTO_BACKUP_INTERVAL_MS
        val t0 = 1_700_000_000_000L

        // Never backed up or previous write failed (timestamp not recorded) -> due immediately
        assertTrue(ArchiveBackup.isAutoBackupDue(lastBackupMs = null, nowMs = t0))
        assertTrue(ArchiveBackup.isAutoBackupDue(lastBackupMs = 0L, nowMs = t0))

        // Within 6 hours -> skip unless forced
        assertFalse(ArchiveBackup.isAutoBackupDue(lastBackupMs = t0, nowMs = t0 + sixHoursMs - 1L))
        assertTrue(ArchiveBackup.isAutoBackupDue(lastBackupMs = t0, nowMs = t0 + sixHoursMs - 1L, force = true))

        // At or beyond 6 hours -> due
        assertTrue(ArchiveBackup.isAutoBackupDue(lastBackupMs = t0, nowMs = t0 + sixHoursMs))
        assertTrue(ArchiveBackup.isAutoBackupDue(lastBackupMs = t0, nowMs = t0 + sixHoursMs + 60_000L))

        // Clock jumped backward -> due
        assertTrue(ArchiveBackup.isAutoBackupDue(lastBackupMs = t0, nowMs = t0 - 10_000L))
    }
}
