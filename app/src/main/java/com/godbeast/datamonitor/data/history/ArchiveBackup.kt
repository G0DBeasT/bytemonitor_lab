package com.godbeast.datamonitor.data.history

import android.content.ContentUris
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

object ArchiveBackup {

    private const val TAG = "ArchiveBackup"
    private const val DB_NAME = "usage_history.db"
    const val ARCHIVE_EXTENSION = ".bmarchive"
    const val MIME_TYPE_ARCHIVE = "application/octet-stream"

    private const val SUBFOLDER = "ByteMonitor"
    private const val LATEST_FILENAME = "bytemonitor-latest.bmarchive"
    private const val META_LAST_AUTO_BACKUP_DAY = "last_auto_backup_day"
    private const val META_LAST_AUTO_BACKUP_MS = "last_auto_backup_ms"
    private const val MAX_MONTHLY_SNAPSHOTS = 3

    /**
     * Runs automatically once per calendar day (piggybacked on AppUsageArchive.rollup / startup):
     * 1. Overwrites the rolling daily backup: Downloads/ByteMonitor/bytemonitor-latest.bmarchive
     * 2. Updates the current month's checkpoint: Downloads/ByteMonitor/bytemonitor-YYYY-MM.bmarchive
     * 3. Prunes monthly checkpoints older than the most recent [MAX_MONTHLY_SNAPSHOTS] months.
     */
    suspend fun syncAutoBackup(context: Context, force: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        try {
            val db = UsageHistoryDb.get(context)
            val todayEpoch = LocalDate.now().toEpochDay()
            if (!force && db.meta(META_LAST_AUTO_BACKUP_DAY) == todayEpoch) {
                return@withContext true
            }

            // Only back up if we actually have recorded history
            if (db.bounds() == null) return@withContext false

            db.checkpoint()
            val dbFile = context.getDatabasePath(DB_NAME)
            if (!dbFile.exists() || dbFile.length() == 0L) return@withContext false

            // 1. Rolling Daily Backup (always up-to-date, single file)
            val dailyOk = writeOrUpdateDownloadsFile(context, dbFile, LATEST_FILENAME)

            // 2. Monthly Snapshot (one per month, e.g. bytemonitor-2026-11.bmarchive)
            val monthStr = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM"))
            val monthlyName = "bytemonitor-$monthStr$ARCHIVE_EXTENSION"
            writeOrUpdateDownloadsFile(context, dbFile, monthlyName)

            // 3. Automatically prune monthly snapshots older than 3 months
            pruneOldMonthlySnapshots(context)

            if (dailyOk) {
                db.setMeta(META_LAST_AUTO_BACKUP_DAY, todayEpoch)
                db.setMeta(META_LAST_AUTO_BACKUP_MS, System.currentTimeMillis())
            }
            dailyOk
        } catch (e: Exception) {
            Log.w(TAG, "syncAutoBackup failed", e)
            false
        }
    }

    /** Backward-compatible alias used by tests or callers. */
    suspend fun createDownloadsSnapshot(context: Context): Boolean =
        syncAutoBackup(context, force = true)

    /** Returns epoch millis of the last automatic device backup, or null if none yet. */
    fun lastAutoBackupTimeMillis(context: Context): Long? =
        UsageHistoryDb.get(context).meta(META_LAST_AUTO_BACKUP_MS)

    /**
     * Automatically checks Downloads/ByteMonitor/bytemonitor-latest.bmarchive on startup
     * if the local archive is empty or missing older history, and merges it in seamlessly.
     */
    suspend fun autoRestoreIfNeeded(context: Context): Boolean = withContext(Dispatchers.IO) {
        try {
            val db = UsageHistoryDb.get(context)
            if (db.meta("auto_restore_checked") == 1L && db.bounds() != null) {
                return@withContext false
            }
            db.setMeta("auto_restore_checked", 1L)

            val uri = findDownloadsFileUri(context, LATEST_FILENAME) ?: return@withContext false
            importArchive(context, uri)
        } catch (e: Exception) {
            Log.w(TAG, "autoRestoreIfNeeded skipped", e)
            false
        }
    }

    /** Writes or overwrites a single file in Downloads/ByteMonitor/ without creating (1), (2) duplicates. */
    private fun writeOrUpdateDownloadsFile(context: Context, sourceFile: File, displayName: String): Boolean {
        val resolver = context.contentResolver

        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Files.getContentUri("external")
        }

        // Check if file already exists in MediaStore
        val existingUri = findDownloadsFileUri(context, displayName)
        if (existingUri != null) {
            try {
                resolver.openOutputStream(existingUri, "wt")?.use { out ->
                    FileInputStream(sourceFile).use { input ->
                        input.copyTo(out)
                    }
                    out.flush()
                    return true
                }
            } catch (e: Exception) {
                Log.d(TAG, "Direct overwrite of $displayName failed, recreating entry: ${e.message}")
            }
            // If direct overwrite failed, delete stale entry
            try {
                resolver.delete(existingUri, null, null)
            } catch (_: Exception) {
            }
        }

        val relativePath = Environment.DIRECTORY_DOWNLOADS + "/" + SUBFOLDER
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, MIME_TYPE_ARCHIVE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }

        val uri = resolver.insert(collection, values) ?: return false
        resolver.openOutputStream(uri, "wt")?.use { out ->
            FileInputStream(sourceFile).use { input ->
                input.copyTo(out)
            }
            out.flush()
        } ?: return false

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val completeValues = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(uri, completeValues, null, null)
        }
        return true
    }

    private fun findDownloadsFileUri(context: Context, displayName: String): Uri? {
        val resolver = context.contentResolver
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Files.getContentUri("external")
        }
        val projection = arrayOf(MediaStore.MediaColumns._ID)
        val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} = ?"
        val args = arrayOf(displayName)

        try {
            resolver.query(collection, projection, selection, args, "${MediaStore.MediaColumns.DATE_MODIFIED} DESC")?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                    val id = cursor.getLong(idCol)
                    return ContentUris.withAppendedId(collection, id)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "findDownloadsFileUri failed for $displayName", e)
        }
        return null
    }

    private fun pruneOldMonthlySnapshots(context: Context) {
        try {
            val resolver = context.contentResolver
            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Files.getContentUri("external")
            }
            val projection = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME)
            val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?"
            val args = arrayOf("bytemonitor-____-__$ARCHIVE_EXTENSION")

            val monthlyFiles = ArrayList<Pair<String, Uri>>()
            resolver.query(collection, projection, selection, args, null)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val name = cursor.getString(nameCol) ?: continue
                    if (name != LATEST_FILENAME) {
                        monthlyFiles.add(name to ContentUris.withAppendedId(collection, id))
                    }
                }
            }

            // Sort newest first by YYYY-MM filename and delete anything beyond MAX_MONTHLY_SNAPSHOTS
            val sorted = monthlyFiles.sortedByDescending { it.first }
            if (sorted.size > MAX_MONTHLY_SNAPSHOTS) {
                sorted.drop(MAX_MONTHLY_SNAPSHOTS).forEach { (_, uri) ->
                    try {
                        resolver.delete(uri, null, null)
                    } catch (_: Exception) {
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to prune old monthly snapshots", e)
        }
    }

    /** Manual export to a user-chosen URI via SAF. */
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

            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to export archive", e)
            false
        }
    }

    /**
     * Non-destructively merges a backup SQLite database from [sourceUri] into the active
     * database (using SQLite ATTACH DATABASE) so existing recent usage is never lost.
     */
    suspend fun importArchive(context: Context, sourceUri: Uri): Boolean = withContext(Dispatchers.IO) {
        val tempFile = File(context.cacheDir, "import_temp.db")
        try {
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(tempFile).use { out ->
                    input.copyTo(out)
                }
            } ?: return@withContext false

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
            } catch (_: Exception) {
                isValid = false
            }

            if (!isValid) {
                tempFile.delete()
                return@withContext false
            }

            val historyDb = UsageHistoryDb.get(context)
            val writable = historyDb.writableDatabase
            val escapedPath = tempFile.absolutePath.replace("'", "''")

            writable.execSQL("ATTACH DATABASE '$escapedPath' AS imported")
            writable.beginTransaction()
            try {
                // Merge device daily_usage (keep maximum counters per day)
                writable.execSQL(
                    """
                    INSERT INTO daily_usage (day, cellular_rx, cellular_tx, wifi_rx, wifi_tx)
                    SELECT day, cellular_rx, cellular_tx, wifi_rx, wifi_tx FROM imported.daily_usage
                    WHERE TRUE
                    ON CONFLICT(day) DO UPDATE SET
                        cellular_rx = MAX(daily_usage.cellular_rx, excluded.cellular_rx),
                        cellular_tx = MAX(daily_usage.cellular_tx, excluded.cellular_tx),
                        wifi_rx     = MAX(daily_usage.wifi_rx, excluded.wifi_rx),
                        wifi_tx     = MAX(daily_usage.wifi_tx, excluded.wifi_tx)
                    """.trimIndent()
                )

                // Merge hourly blobs and coverage masks for days
                try {
                    writable.execSQL(
                        "INSERT OR IGNORE INTO tier_hour (day, uid, hours) SELECT day, uid, hours FROM imported.app_hour"
                    )
                } catch (_: Exception) {
                    try {
                        writable.execSQL(
                            "INSERT OR IGNORE INTO tier_hour (day, uid, hours) SELECT day, uid, hours FROM imported.tier_hour"
                        )
                    } catch (_: Exception) {}
                }

                try {
                    writable.execSQL(
                        """
                        INSERT INTO hour_coverage (day, mask)
                        SELECT day, mask FROM imported.hour_coverage
                        WHERE TRUE
                        ON CONFLICT(day) DO UPDATE SET mask = (hour_coverage.mask | excluded.mask)
                        """.trimIndent()
                    )
                } catch (_: Exception) {}

                // Merge daily per-app rows
                try {
                    writable.execSQL(
                        """
                        INSERT INTO tier_day (day, uid, cell_rx, cell_tx, wifi_rx, wifi_tx)
                        SELECT day, uid, cellular_rx, cellular_tx, wifi_rx, wifi_tx FROM imported.app_day
                        WHERE TRUE
                        ON CONFLICT(day, uid) DO UPDATE SET
                            cell_rx = MAX(tier_day.cell_rx, excluded.cell_rx),
                            cell_tx = MAX(tier_day.cell_tx, excluded.cell_tx),
                            wifi_rx = MAX(tier_day.wifi_rx, excluded.wifi_rx),
                            wifi_tx = MAX(tier_day.wifi_tx, excluded.wifi_tx)
                        """.trimIndent()
                    )
                } catch (_: Exception) {
                    try {
                        writable.execSQL(
                            """
                            INSERT INTO tier_day (day, uid, cell_rx, cell_tx, wifi_rx, wifi_tx)
                            SELECT day, uid, cell_rx, cell_tx, wifi_rx, wifi_tx FROM imported.tier_day
                            WHERE TRUE
                            ON CONFLICT(day, uid) DO UPDATE SET
                                cell_rx = MAX(tier_day.cell_rx, excluded.cell_rx),
                                cell_tx = MAX(tier_day.cell_tx, excluded.cell_tx),
                                wifi_rx = MAX(tier_day.wifi_rx, excluded.wifi_rx),
                                wifi_tx = MAX(tier_day.wifi_tx, excluded.wifi_tx)
                            """.trimIndent()
                        )
                    } catch (_: Exception) {}
                }

                // Merge multi-year tiers if present in imported db
                try {
                    writable.execSQL(
                        """
                        INSERT INTO tier_week (week_start, uid, cell_rx, cell_tx, wifi_rx, wifi_tx)
                        SELECT week_start, uid, cell_rx, cell_tx, wifi_rx, wifi_tx FROM imported.tier_week
                        WHERE TRUE
                        ON CONFLICT(week_start, uid) DO UPDATE SET
                            cell_rx = MAX(tier_week.cell_rx, excluded.cell_rx),
                            cell_tx = MAX(tier_week.cell_tx, excluded.cell_tx),
                            wifi_rx = MAX(tier_week.wifi_rx, excluded.wifi_rx),
                            wifi_tx = MAX(tier_week.wifi_tx, excluded.wifi_tx)
                        """.trimIndent()
                    )
                } catch (_: Exception) {}

                try {
                    writable.execSQL(
                        """
                        INSERT INTO tier_month (month, uid, cell_rx, cell_tx, wifi_rx, wifi_tx)
                        SELECT month, uid, cell_rx, cell_tx, wifi_rx, wifi_tx FROM imported.tier_month
                        WHERE TRUE
                        ON CONFLICT(month, uid) DO UPDATE SET
                            cell_rx = MAX(tier_month.cell_rx, excluded.cell_rx),
                            cell_tx = MAX(tier_month.cell_tx, excluded.cell_tx),
                            wifi_rx = MAX(tier_month.wifi_rx, excluded.wifi_rx),
                            wifi_tx = MAX(tier_month.wifi_tx, excluded.wifi_tx)
                        """.trimIndent()
                    )
                } catch (_: Exception) {}

                try {
                    writable.execSQL(
                        """
                        INSERT INTO tier_year (year, uid, cell_rx, cell_tx, wifi_rx, wifi_tx)
                        SELECT year, uid, cell_rx, cell_tx, wifi_rx, wifi_tx FROM imported.tier_year
                        WHERE TRUE
                        ON CONFLICT(year, uid) DO UPDATE SET
                            cell_rx = MAX(tier_year.cell_rx, excluded.cell_rx),
                            cell_tx = MAX(tier_year.cell_tx, excluded.cell_tx),
                            wifi_rx = MAX(tier_year.wifi_rx, excluded.wifi_rx),
                            wifi_tx = MAX(tier_year.wifi_tx, excluded.wifi_tx)
                        """.trimIndent()
                    )
                } catch (_: Exception) {}

                // Merge UID identities
                try {
                    writable.execSQL(
                        "INSERT OR IGNORE INTO app_uid (uid, package, label, last_seen) SELECT uid, package, label, last_seen FROM imported.app_uid"
                    )
                } catch (_: Exception) {}

                // Recompute oldest horizon_day from merged data
                writable.rawQuery("SELECT MIN(day) FROM daily_usage", null).use { c ->
                    if (c.moveToFirst() && !c.isNull(0)) {
                        val oldest = c.getLong(0)
                        historyDb.setMeta("horizon_day", oldest)
                        historyDb.updateArchiveMeta(firstDay = oldest, horizonDay = oldest)
                    }
                }

                writable.setTransactionSuccessful()
            } finally {
                writable.endTransaction()
                try {
                    writable.execSQL("DETACH DATABASE imported")
                } catch (_: Exception) {
                }
            }

            tempFile.delete()
            historyDb.checkpoint()
            UsageArchive.invalidateClosedWindows()
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to merge imported archive", e)
            tempFile.delete()
            false
        }
    }
}
