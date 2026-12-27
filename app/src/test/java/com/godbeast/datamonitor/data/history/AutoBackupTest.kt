package com.godbeast.datamonitor.data.history

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.MatrixCursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import com.godbeast.datamonitor.data.history.db.DayUsage
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.time.LocalDate
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AutoBackupTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = UsageHistoryDb.get(context)
    private val day = LocalDate.now().minusDays(2).toEpochDay()
    private val recent = DayUsage(day, 50, 60, 70, 80)
    private val older = DayUsage(day - 3, 1, 2, 3, 4)
    private val tree = DocumentsContract.buildTreeDocumentUri("backup.test", "root")
    private val latest = File(context.cacheDir, "bytemonitor-latest.bmarchive")
    private val monthly = File(context.cacheDir, "bytemonitor-${YearMonth.now()}.bmarchive")
    private val resolver = shadowOf(context.contentResolver)
    private val writes = mutableListOf<File>()
    private val provider = BackupProvider()

    private fun document(file: File) = DocumentsContract.buildDocumentUriUsingTree(tree, file.name)

    @Before fun setup() {
        db.upsert(recent)
        db.setMeta("last_auto_backup_ms", 123L)
        db.setMeta("last_auto_backup_day", 1L)
        ShadowContentResolver.registerProviderInternal(tree.authority!!, provider)
        ArchiveBackup.linkBackupFolder(context, tree)
        assertEquals(tree, ArchiveBackup.getLinkedFolderUri(context))
        runBlocking { assertTrue(ArchiveBackup.exportArchive(context, Uri.fromFile(latest))) }
        latest.copyTo(monthly)
        for (file in listOf(latest, monthly)) {
            resolver.registerInputStreamSupplier(document(file)) { file.inputStream() }
            resolver.registerOutputStreamSupplier(document(file)) {
                writes.add(file)
                file.outputStream()
            }
        }
    }

    @After fun close() {
        UsageHistoryDb.resetInstanceForTest()
        UsageArchive.invalidateClosedWindows()
    }

    private fun sync() = runBlocking { ArchiveBackup.syncAutoBackup(context) }

    private fun assertFailed() {
        assertFalse(sync())
        assertEquals(123L, ArchiveBackup.lastAutoBackupTimeMillis(context))
        assertEquals(1L, db.meta("last_auto_backup_day"))
        assertTrue(provider.deleted.isEmpty())
        assertEquals(recent, db.read(day, day).single())
    }

    private fun addOlderHistory(malformedTier: Boolean = false) {
        SQLiteDatabase.openDatabase(latest.path, null, SQLiteDatabase.OPEN_READWRITE).use {
            it.execSQL("INSERT INTO daily_usage VALUES (?, 1, 2, 3, 4)", arrayOf(older.day))
            if (malformedTier) {
                it.execSQL("DROP TABLE tier_week")
                it.execSQL("CREATE TABLE tier_week (unexpected INTEGER)")
            }
        }
        assertTrue(ArchiveBackup.isHealthySqliteArchive(latest))
    }

    @Test fun aRicherMonthlyCheckpointIsPreservedEvenWhenTheLatestFileIsNewer() {
        addOlderHistory()
        val recentOnly = monthly.readBytes()
        latest.copyTo(monthly, overwrite = true)
        latest.writeBytes(recentOnly)
        assertTrue(sync())
        assertEquals(listOf(older, recent), db.read(older.day, day))
    }

    @Test fun legacyDailyTablesMergeWithoutRequiringNewerTiers() = runBlocking {
        val legacy = File(context.cacheDir, "legacy.db")
        SQLiteDatabase.openOrCreateDatabase(legacy, null).use {
            it.execSQL("CREATE TABLE daily_usage(day, cellular_rx, cellular_tx, wifi_rx, wifi_tx)")
            it.execSQL("INSERT INTO daily_usage VALUES (?, 1, 2, 3, 4)", arrayOf(older.day))
            it.execSQL("CREATE TABLE app_day(day, uid, cellular_rx, cellular_tx, wifi_rx, wifi_tx)")
            it.execSQL("INSERT INTO app_day VALUES (?, 10001, 5, 6, 7, 8)", arrayOf(older.day))
        }
        assertTrue(ArchiveBackup.importArchive(context, Uri.fromFile(legacy)))
        assertEquals(listOf(older, recent), db.read(older.day, day))
        assertEquals(10001, db.readAppDays(older.day, older.day).single().uid)
    }

    @Test fun failedMergeRollsBackAndDoesNotReplaceEitherFile() {
        addOlderHistory(malformedTier = true)
        val original = latest.readBytes()
        assertFailed()
        assertTrue(writes.isEmpty())
        assertArrayEquals(original, latest.readBytes())
        assertTrue(db.read(older.day, older.day).isEmpty())
    }

    @Test fun unreadableArchiveDoesNotGetReplaced() {
        resolver.registerInputStreamSupplier(document(latest)) { throw IOException("provider offline") }
        assertFailed()
        assertTrue(writes.isEmpty())
    }

    @Test fun brokenArchiveDoesNotGetReplaced() {
        latest.writeText("incomplete copy")
        assertFailed()
        assertTrue(writes.isEmpty())
        assertEquals("incomplete copy", latest.readText())
    }

    @Test fun inaccessibleFolderIsNotAnEmptyFolder() {
        provider.unavailable = true
        assertFailed()
        assertTrue(writes.isEmpty())
    }

    @Test fun partialFolderListingDoesNotAllowReplacements() {
        provider.loading = true
        assertFailed()
        assertTrue(writes.isEmpty())
    }

    @Test fun invalidMonthlyArchiveAlsoBlocksReplacementOfBothFiles() {
        monthly.writeText("unreadable")
        assertFailed()
        assertTrue(writes.isEmpty())
        assertEquals("unreadable", monthly.readText())
    }

    @Test fun failedMonthlyWriteRestoresTruncatedFileAndLeavesRollingBackupAlone() {
        val original = monthly.readBytes()
        var fail = true
        resolver.registerOutputStreamSupplier(document(monthly)) {
            if (fail) {
                fail = false
                monthly.writeText("partial")
                object : OutputStream() {
                    override fun write(b: Int) = throw IOException("interrupted write")
                }
            } else {
                monthly.outputStream()
            }
        }
        assertFailed()
        assertFalse(fail)
        assertArrayEquals(original, monthly.readBytes())
        assertTrue(writes.isEmpty())
        assertTrue(sync())
        assertEquals(listOf(latest), writes)
    }

    @Test fun failedRollingWriteDoesNotClaimSuccessAfterMonthlyCheckpoint() {
        resolver.registerOutputStreamSupplier(document(latest)) { throw IOException("read only") }
        assertFailed()
        assertEquals(listOf(monthly), writes)
        assertTrue(ArchiveBackup.isHealthySqliteArchive(monthly))
    }

    @Test fun successfulSyncMergesOlderDaysAndWritesOneConsistentSnapshot() {
        addOlderHistory()
        assertTrue(sync())
        assertEquals(listOf(older, recent), db.read(older.day, day))
        assertEquals(listOf(monthly, latest), writes)
        assertArrayEquals(latest.readBytes(), monthly.readBytes())
        SQLiteDatabase.openDatabase(latest.path, null, SQLiteDatabase.OPEN_READONLY).use { backup ->
            backup.rawQuery("SELECT COUNT(*) FROM daily_usage", null).use {
                assertTrue(it.moveToFirst())
                assertEquals(2, it.getInt(0))
            }
        }
        assertTrue(ArchiveBackup.lastAutoBackupTimeMillis(context)!! > 123L)
        assertTrue(sync()) // Not due again
        assertEquals(2, writes.size)
    }

    @Test fun mediaStoreFailedPublicationPreservesPriorBackupsUntilRetry() {
        context.contentResolver.releasePersistableUriPermission(
            tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
        assertNull(ArchiveBackup.getLinkedFolderUri(context))
        val uri = provider.newRow
        ShadowContentResolver.registerProviderInternal(uri.authority!!, provider)
        resolver.registerOutputStreamSupplier(uri) { monthly.outputStream() }
        assertFalse(sync())
        assertEquals(123L, ArchiveBackup.lastAutoBackupTimeMillis(context))
        assertEquals(listOf(uri), provider.deleted)
        assertEquals(1, provider.publishAttempts)
        provider.canPublish = true
        resolver.registerOutputStreamSupplier(provider.latestRow) { latest.outputStream() }
        assertTrue(sync())
        assertEquals(3, provider.publishAttempts)
        // Only the oldest managed checkpoint expires after a successful retry.
        val expired = Uri.withAppendedPath(ArchiveBackup.documentsCollection(), "3")
        assertEquals(listOf(uri, expired), provider.deleted)
        assertTrue(ArchiveBackup.isHealthySqliteArchive(latest))
        assertArrayEquals(latest.readBytes(), monthly.readBytes())
    }

    private inner class BackupProvider : ContentProvider() {
        var unavailable = false
        var loading = false
        var canPublish = false
        var publishAttempts = 0
        val newRow = Uri.withAppendedPath(ArchiveBackup.documentsCollection(), "12")
        val latestRow = Uri.withAppendedPath(ArchiveBackup.documentsCollection(), "13")
        val deleted = mutableListOf<Uri>()
        override fun onCreate() = true
        override fun getType(uri: Uri) = null
        override fun query(
            uri: Uri, projection: Array<out String>?, selection: String?,
            selectionArgs: Array<out String>?, sortOrder: String?,
        ): MatrixCursor? {
            if (uri.authority == newRow.authority) return MatrixCursor(projection!!).apply {
                for (id in 1L..3L) {
                    addRow(arrayOf<Any>(id, "bytemonitor-${YearMonth.now().minusMonths(id)}.bmarchive"))
                }
                addRow(arrayOf<Any>(4L, "bytemonitor-latest-personal.bmarchive"))
                addRow(arrayOf<Any>(5L, "bytemonitor-2019-01-manual.bmarchive"))
            }
            if (unavailable) return null
            return MatrixCursor(projection!!).apply {
                if (loading) extras = Bundle().apply { putBoolean(DocumentsContract.EXTRA_LOADING, true) }
                for (file in listOf(latest, monthly)) addRow(arrayOf(file.name, file.name))
            }
        }
        override fun insert(uri: Uri, values: ContentValues?): Uri =
            if (values?.getAsString(MediaStore.MediaColumns.DISPLAY_NAME) == latest.name) latestRow else newRow
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int {
            assertEquals(0, values?.getAsInteger(MediaStore.MediaColumns.IS_PENDING))
            publishAttempts++
            return if (canPublish) 1 else 0
        }
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
            deleted.add(uri)
            return 1
        }
    }
}
