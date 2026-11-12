package com.godbeast.datamonitor.data.history

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Handles archive survival across app uninstall:
 * 1. Primary: Automatic SQLite Auto Backup (configured via data_extraction_rules.xml / backup_rules.xml).
 * 2. Secondary: Export / import to/from user-picked file via SAF (.bmarchive).
 * 3. Tertiary: Periodic snapshot to MediaStore.Downloads (best-effort recovery hint).
 */
object ArchiveBackup {

    private const val TAG = "ArchiveBackup"
    private const val DB_NAME = "usage_history.db"
    const val ARCHIVE_EXTENSION = ".bmarchive"
    const val MIME_TYPE_ARCHIVE = "application/octet-stream"

    /** Exports the database to the destination [targetUri] chosen by the user via ACTION_CREATE_DOCUMENT. */
    suspend fun exportArchive(context: Context, targetUri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            val db = UsageHistoryDb.get(context)
            db.checkpoint()

            val dbFile = context.getDatabasePath(DB_NAME)
            if (!dbFile.exists()) return@withContext false

            context.contentResolver.openOutputStream(targetUri)?.use { out ->
                FileInputStream(dbFile).use { input ->
                    input.copyTo(out)
                }
                out.flush()
            } ?: return@withContext false

            Log.i(TAG, "Archive exported successfully to $targetUri")
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to export archive", e)
            false
        }
    }

    /** Imports a database from the source [sourceUri] chosen by the user via ACTION_OPEN_DOCUMENT. */
    suspend fun importArchive(context: Context, sourceUri: Uri): Boolean = withContext(Dispatchers.IO) {
        val tempFile = File(context.cacheDir, "import_temp.db")
        try {
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(tempFile).use { out ->
                    input.copyTo(out)
                }
            } ?: return@withContext false

            // Verify the imported file is a valid SQLite DB with the expected schema
            var isValid = false
            try {
                SQLiteDatabase.openDatabase(
                    tempFile.path, null, SQLiteDatabase.OPEN_READONLY
                ).use { testDb ->
                    testDb.rawQuery(
                        "SELECT 1 FROM sqlite_master WHERE type IN ('table', 'view') AND name IN ('tier_hour', 'app_hour', 'daily_usage')",
                        null
                    ).use { cursor ->
                        isValid = cursor.moveToFirst()
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Import validation failed: not a valid usage database", e)
                isValid = false
            }

            if (!isValid) {
                tempFile.delete()
                return@withContext false
            }

            // Reset the singleton instance and replace the database file
            UsageHistoryDb.resetInstanceForTest()
            val currentDbFile = context.getDatabasePath(DB_NAME)
            val walFile = File(currentDbFile.path + "-wal")
            val shmFile = File(currentDbFile.path + "-shm")

            if (currentDbFile.exists()) currentDbFile.delete()
            if (walFile.exists()) walFile.delete()
            if (shmFile.exists()) shmFile.delete()

            if (!tempFile.renameTo(currentDbFile)) {
                FileInputStream(tempFile).use { input ->
                    FileOutputStream(currentDbFile).use { out ->
                        input.copyTo(out)
                    }
                }
                tempFile.delete()
            }

            // Warm up the new database
            val newDb = UsageHistoryDb.get(context)
            newDb.checkpoint()
            UsageArchive.invalidateClosedWindows()

            Log.i(TAG, "Archive imported successfully from $sourceUri")
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to import archive", e)
            tempFile.delete()
            false
        }
    }

    /** Best-effort snapshot written to MediaStore.Downloads. */
    suspend fun createDownloadsSnapshot(context: Context): Boolean = withContext(Dispatchers.IO) {
        try {
            val db = UsageHistoryDb.get(context)
            db.checkpoint()

            val dbFile = context.getDatabasePath(DB_NAME)
            if (!dbFile.exists() || dbFile.length() == 0L) return@withContext false

            val monthStr = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMM"))
            val displayName = "bytemonitor-history-$monthStr$ARCHIVE_EXTENSION"

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, MIME_TYPE_ARCHIVE)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }

            val resolver = context.contentResolver
            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Files.getContentUri("external")
            }

            val uri = resolver.insert(collection, values) ?: return@withContext false

            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(dbFile).use { input ->
                    input.copyTo(out)
                }
                out.flush()
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }

            Log.i(TAG, "Saved snapshot to Downloads: $displayName")
            true
        } catch (e: Exception) {
            Log.w(TAG, "Could not write downloads snapshot", e)
            false
        }
    }
}
