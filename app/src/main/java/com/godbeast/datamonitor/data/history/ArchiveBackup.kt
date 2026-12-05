package com.godbeast.datamonitor.data.history

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

object ArchiveBackup {

    private const val TAG = "ArchiveBackup"
    private const val DB_NAME = "usage_history.db"
    const val ARCHIVE_EXTENSION = ".bmarchive"
    const val MIME_TYPE_ARCHIVE = "application/octet-stream"

    private const val SUBFOLDER = "ByteMonitor"
    private const val RELATIVE_DOCUMENTS_DIR = "Documents/$SUBFOLDER/"
    private const val LATEST_FILENAME = "bytemonitor-latest.bmarchive"
    private const val META_LAST_AUTO_BACKUP_DAY = "last_auto_backup_day"
    private const val META_LAST_AUTO_BACKUP_MS = "last_auto_backup_ms"
    private const val MAX_MONTHLY_SNAPSHOTS = 3

    private const val PREFS_BACKUP = "bytemonitor_backup_prefs"
    private const val KEY_BACKUP_TREE_URI = "backup_tree_uri"

    private val backupMutex = Mutex()

    fun getLinkedFolderUri(context: Context): Uri? {
        val raw = context.getSharedPreferences(PREFS_BACKUP, Context.MODE_PRIVATE)
            .getString(KEY_BACKUP_TREE_URI, null) ?: return null
        val uri = Uri.parse(raw)
        val hasPerm = context.contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission && it.isWritePermission
        }
        return if (hasPerm) uri else null
    }

    fun linkBackupFolder(context: Context, treeUri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        runCatching { context.contentResolver.takePersistableUriPermission(treeUri, flags) }
        context.getSharedPreferences(PREFS_BACKUP, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_BACKUP_TREE_URI, treeUri.toString())
            .apply()
    }

    /**
     * Suggested initial URI for OpenDocumentTree so the picker opens directly in Documents.
     */
    fun suggestedInitialDocumentsUri(): Uri =
        DocumentsContract.buildDocumentUri(
            "com.android.externalstorage.documents",
            "primary:Documents"
        )

    /**
     * Scans all `.bmarchive` files inside the linked SAF folder (sorted oldest-first then latest)
     * and non-destructively merges them into the active database.
     */
    suspend fun restoreAllFromLinkedFolder(context: Context): Int = backupMutex.withLock {
        withContext(Dispatchers.IO) {
            val treeUri = getLinkedFolderUri(context) ?: return@withContext 0
            val files = listSafFiles(context, treeUri)
                .filter { it.first.endsWith(ARCHIVE_EXTENSION, ignoreCase = true) }
                .sortedBy { it.first }
            var mergedCount = 0
            for ((_, fileUri) in files) {
                if (importArchiveInternal(context, fileUri)) {
                    mergedCount++
                }
            }
            if (mergedCount > 0) {
                UsageHistoryDb.get(context).setMeta("auto_restore_checked", 1L)
            }
            mergedCount
        }
    }

    /**
     * Runs automatically once per calendar day (piggybacked on AppUsageArchive.rollup / startup):
     * 1. Overwrites the rolling daily backup in the linked SAF folder or Documents/ByteMonitor/bytemonitor-latest.bmarchive
     * 2. Updates the current month's checkpoint: bytemonitor-YYYY-MM.bmarchive
     * 3. Prunes monthly checkpoints older than the most recent [MAX_MONTHLY_SNAPSHOTS] months.
     */
    suspend fun syncAutoBackup(context: Context, force: Boolean = false): Boolean = backupMutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                val db = UsageHistoryDb.get(context)
                val todayEpoch = LocalDate.now().toEpochDay()
                if (!force && db.meta(META_LAST_AUTO_BACKUP_DAY) == todayEpoch) {
                    return@withContext true
                }

                // Only back up if we actually have recorded history
                val localBounds = db.bounds() ?: return@withContext false

                // Data-loss guard: if a linked SAF backup already has OLDER data than our local DB,
                // merge it into local DB FIRST before writing back so we never overwrite richer history!
                val linkedTree = getLinkedFolderUri(context)
                if (linkedTree != null) {
                    val existingLatest = findSafFile(context, linkedTree, LATEST_FILENAME)
                    if (existingLatest != null && backupHasOlderData(context, existingLatest, localBounds.first)) {
                        importArchiveInternal(context, existingLatest)
                    }
                }

                db.checkpoint()
                val dbFile = context.getDatabasePath(DB_NAME)
                if (!dbFile.exists() || dbFile.length() == 0L) return@withContext false

                val monthStr = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM"))
                val monthlyName = "bytemonitor-$monthStr$ARCHIVE_EXTENSION"

                val dailyOk = if (linkedTree != null) {
                    val ok1 = writeOrOverwriteSafFile(context, linkedTree, dbFile, LATEST_FILENAME)
                    writeOrOverwriteSafFile(context, linkedTree, dbFile, monthlyName)
                    pruneOldSafMonthlySnapshots(context, linkedTree)
                    ok1
                } else {
                    val ok1 = writeOrUpdateDocumentsMediaStore(context, dbFile, LATEST_FILENAME)
                    writeOrUpdateDocumentsMediaStore(context, dbFile, monthlyName)
                    pruneOldDocumentsSnapshots(context)
                    ok1
                }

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
    }

    /** Backward-compatible alias used by tests or callers. */
    suspend fun createDownloadsSnapshot(context: Context): Boolean =
        syncAutoBackup(context, force = true)

    /** Returns epoch millis of the last automatic device backup, or null if none yet. */
    fun lastAutoBackupTimeMillis(context: Context): Long? =
        UsageHistoryDb.get(context).meta(META_LAST_AUTO_BACKUP_MS)

    /**
     * Automatically checks the linked SAF folder (or Documents/ByteMonitor) on startup
     * if the local archive has not yet restored, and merges it in seamlessly.
     * Only marks `auto_restore_checked` when a backup was actually restored.
     */
    suspend fun autoRestoreIfNeeded(context: Context): Boolean = backupMutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                val db = UsageHistoryDb.get(context)
                if (db.meta("auto_restore_checked") == 1L && db.bounds() != null) {
                    return@withContext false
                }

                // 1. Prefer persisted SAF folder (survives uninstall/reinstall once linked)
                val treeUri = getLinkedFolderUri(context)
                if (treeUri != null) {
                    val safLatest = findSafFile(context, treeUri, LATEST_FILENAME)
                    if (safLatest != null && importArchiveInternal(context, safLatest)) {
                        db.setMeta("auto_restore_checked", 1L)
                        return@withContext true
                    }
                }

                // 2. Fallback: check Documents/ByteMonitor via MediaStore
                val docUri = findDocumentsMediaStoreUri(context, LATEST_FILENAME)
                if (docUri != null && importArchiveInternal(context, docUri)) {
                    db.setMeta("auto_restore_checked", 1L)
                    return@withContext true
                }

                // Do NOT set auto_restore_checked = 1 when nothing was found!
                false
            } catch (e: Exception) {
                Log.w(TAG, "autoRestoreIfNeeded skipped", e)
                false
            }
        }
    }

    private fun backupHasOlderData(context: Context, backupUri: Uri, localOldestDay: Long): Boolean {
        val probe = File(context.cacheDir, "probe_backup.db")
        return try {
            context.contentResolver.openInputStream(backupUri)?.use { input ->
                FileOutputStream(probe).use { out -> input.copyTo(out) }
            } ?: return false
            SQLiteDatabase.openDatabase(probe.path, null, SQLiteDatabase.OPEN_READONLY).use { bdb ->
                bdb.rawQuery(
                    "SELECT MIN(day) FROM daily_usage WHERE (cellular_rx + cellular_tx + wifi_rx + wifi_tx) > 0",
                    null,
                ).use { c ->
                    c.moveToFirst() && !c.isNull(0) && c.getLong(0) < localOldestDay
                }
            }
        } catch (_: Exception) {
            false
        } finally {
            probe.delete()
        }
    }

    // --- SAF (DocumentsContract) helpers: ZERO duplicates, full overwrite ---

    private fun listSafFiles(context: Context, treeUri: Uri): List<Pair<String, Uri>> {
        val docId = DocumentsContract.getTreeDocumentId(treeUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        )
        val results = mutableListOf<Pair<String, Uri>>()
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { c ->
            val idCol = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameCol = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            while (c.moveToNext()) {
                val childId = c.getString(idCol) ?: continue
                val name = c.getString(nameCol) ?: continue
                val childUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                results += name to childUri
            }
        }
        return results
    }

    private fun findSafFile(context: Context, treeUri: Uri, displayName: String): Uri? =
        listSafFiles(context, treeUri).firstOrNull { it.first.equals(displayName, ignoreCase = true) }?.second

    private fun writeOrOverwriteSafFile(
        context: Context,
        treeUri: Uri,
        sourceFile: File,
        displayName: String,
    ): Boolean {
        val resolver = context.contentResolver
        val existingUri = findSafFile(context, treeUri, displayName)
        val targetUri = existingUri ?: run {
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(
                treeUri,
                DocumentsContract.getTreeDocumentId(treeUri)
            )
            DocumentsContract.createDocument(resolver, parentDocUri, MIME_TYPE_ARCHIVE, displayName)
        } ?: return false

        resolver.openOutputStream(targetUri, "wt")?.use { out ->
            FileInputStream(sourceFile).use { input -> input.copyTo(out) }
            out.flush()
            return true
        }
        return false
    }

    private fun pruneOldSafMonthlySnapshots(context: Context, treeUri: Uri) {
        val regex = Regex("^bytemonitor-\\d{4}-\\d{2}\\.bmarchive$", RegexOption.IGNORE_CASE)
        val monthly = listSafFiles(context, treeUri)
            .filter { regex.matches(it.first) }
            .sortedByDescending { it.first }
        if (monthly.size > MAX_MONTHLY_SNAPSHOTS) {
            monthly.drop(MAX_MONTHLY_SNAPSHOTS).forEach { (_, uri) ->
                runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
            }
        }
    }

    // --- MediaStore Documents/ByteMonitor fallback (when SAF folder not yet linked) ---

    private fun documentsCollection(): Uri =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Files.getContentUri("external")
        }

    private fun findDocumentsMediaStoreUri(context: Context, displayName: String): Uri? {
        val resolver = context.contentResolver
        val collection = documentsCollection()
        val projection = arrayOf(MediaStore.MediaColumns._ID)
        val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND " +
                "(${MediaStore.MediaColumns.RELATIVE_PATH} = ? OR ${MediaStore.MediaColumns.RELATIVE_PATH} = ?)"
        } else {
            "${MediaStore.MediaColumns.DISPLAY_NAME} = ?"
        }
        val args = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            arrayOf(displayName, RELATIVE_DOCUMENTS_DIR, RELATIVE_DOCUMENTS_DIR.trimEnd('/'))
        } else {
            arrayOf(displayName)
        }
        runCatching {
            resolver.query(collection, projection, selection, args, "${MediaStore.MediaColumns.DATE_MODIFIED} DESC")
                ?.use { c ->
                    if (c.moveToFirst()) {
                        return ContentUris.withAppendedId(collection, c.getLong(0))
                    }
                }
        }
        return null
    }

    private fun writeOrUpdateDocumentsMediaStore(context: Context, sourceFile: File, displayName: String): Boolean {
        val resolver = context.contentResolver
        val collection = documentsCollection()

        val existingUri = findDocumentsMediaStoreUri(context, displayName)
        if (existingUri != null) {
            runCatching {
                resolver.openOutputStream(existingUri, "wt")?.use { out ->
                    FileInputStream(sourceFile).use { input -> input.copyTo(out) }
                    out.flush()
                    return true
                }
            }
            runCatching { resolver.delete(existingUri, null, null) }
        }

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, MIME_TYPE_ARCHIVE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOCUMENTS}/$SUBFOLDER")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }

        val uri = resolver.insert(collection, values) ?: return false
        resolver.openOutputStream(uri, "wt")?.use { out ->
            FileInputStream(sourceFile).use { input -> input.copyTo(out) }
            out.flush()
        } ?: return false

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        }
        return true
    }

    private fun pruneOldDocumentsSnapshots(context: Context) {
        val resolver = context.contentResolver
        val collection = documentsCollection()
        val projection = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME)
        val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? AND " +
                "(${MediaStore.MediaColumns.RELATIVE_PATH} = ? OR ${MediaStore.MediaColumns.RELATIVE_PATH} = ?)"
        } else {
            "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?"
        }
        val args = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            arrayOf(
                "bytemonitor-____-__$ARCHIVE_EXTENSION",
                RELATIVE_DOCUMENTS_DIR,
                RELATIVE_DOCUMENTS_DIR.trimEnd('/'),
            )
        } else {
            arrayOf("bytemonitor-____-__$ARCHIVE_EXTENSION")
        }

        val monthlyFiles = ArrayList<Pair<String, Uri>>()
        runCatching {
            resolver.query(collection, projection, selection, args, null)?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                val nameCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                while (c.moveToNext()) {
                    val name = c.getString(nameCol) ?: continue
                    if (name != LATEST_FILENAME) {
                        monthlyFiles.add(name to ContentUris.withAppendedId(collection, c.getLong(idCol)))
                    }
                }
            }
            val sorted = monthlyFiles.sortedByDescending { it.first }
            if (sorted.size > MAX_MONTHLY_SNAPSHOTS) {
                sorted.drop(MAX_MONTHLY_SNAPSHOTS).forEach { (_, uri) ->
                    runCatching { resolver.delete(uri, null, null) }
                }
            }
        }
    }

    /** Manual export to a user-chosen URI via SAF. */
    suspend fun exportArchive(context: Context, targetUri: Uri): Boolean = backupMutex.withLock {
        withContext(Dispatchers.IO) {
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
    }

    /**
     * Non-destructively merges a backup SQLite database from [sourceUri] into the active
     * database (using SQLite ATTACH DATABASE) so existing recent usage is never lost.
     */
    suspend fun importArchive(context: Context, sourceUri: Uri): Boolean = backupMutex.withLock {
        withContext(Dispatchers.IO) { importArchiveInternal(context, sourceUri) }
    }

    private fun importArchiveInternal(context: Context, sourceUri: Uri): Boolean {
        val tempFile = File(context.cacheDir, "import_temp.db")
        return try {
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(tempFile).use { out ->
                    input.copyTo(out)
                }
            } ?: return false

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
                return false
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

                // Merge hourly blobs (per-hour HourBlob merge so partial days never lose hours)
                val importedHoursSource = runCatching {
                    writable.rawQuery("SELECT 1 FROM imported.tier_hour LIMIT 1", null).use { "imported.tier_hour" }
                }.getOrElse {
                    runCatching {
                        writable.rawQuery("SELECT 1 FROM imported.app_hour LIMIT 1", null).use { "imported.app_hour" }
                    }.getOrNull()
                }
                if (importedHoursSource != null) {
                    val existingByDayUid = HashMap<Pair<Long, Int>, MutableMap<Int, LongArray>>()
                    writable.rawQuery("SELECT day, uid, hours FROM tier_hour", null).use { cur ->
                        while (cur.moveToNext()) {
                            val d = cur.getLong(0)
                            val u = cur.getInt(1)
                            val blob = cur.getBlob(2) ?: continue
                            existingByDayUid[d to u] = HourBlob.decode(blob)
                        }
                    }
                    writable.rawQuery("SELECT day, uid, hours FROM $importedHoursSource", null).use { cur ->
                        val cv = ContentValues(3)
                        while (cur.moveToNext()) {
                            val d = cur.getLong(0)
                            val u = cur.getInt(1)
                            val importedBlob = cur.getBlob(2) ?: continue
                            val importedMap = HourBlob.decode(importedBlob)
                            if (importedMap.isEmpty()) continue
                            val targetMap = existingByDayUid[d to u]
                            val mergedBlob = if (targetMap == null) {
                                importedBlob
                            } else {
                                var changed = false
                                importedMap.forEach { (h, impVals) ->
                                    val curVals = targetMap[h]
                                    if (curVals == null) {
                                        targetMap[h] = impVals
                                        changed = true
                                    } else {
                                        for (k in 0..3) {
                                            if (impVals[k] > curVals[k]) {
                                                curVals[k] = impVals[k]
                                                changed = true
                                            }
                                        }
                                    }
                                }
                                if (!changed) continue
                                HourBlob.encode(targetMap)
                            }
                            cv.clear()
                            cv.put("day", d)
                            cv.put("uid", u)
                            cv.put("hours", mergedBlob)
                            writable.insertWithOnConflict(
                                UsageHistoryDb.TABLE_TIER_HOUR,
                                null,
                                cv,
                                SQLiteDatabase.CONFLICT_REPLACE,
                            )
                        }
                    }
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

                // Recompute oldest horizon_day from merged non-zero data
                writable.rawQuery(
                    "SELECT MIN(day) FROM daily_usage WHERE (cellular_rx + cellular_tx + wifi_rx + wifi_tx) > 0",
                    null,
                ).use { c ->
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

            historyDb.earliestUsageDay()?.let { trueOldest ->
                historyDb.setMeta("horizon_day", trueOldest)
                historyDb.updateArchiveMeta(firstDay = trueOldest, horizonDay = trueOldest)
            }
            historyDb.checkpoint()
            UsageArchive.invalidateClosedWindows()
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to merge imported archive", e)
            false
        } finally {
            tempFile.delete()
        }
    }
}
