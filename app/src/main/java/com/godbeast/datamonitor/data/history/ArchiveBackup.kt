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
    internal const val AUTO_BACKUP_INTERVAL_MS = 6L * 60L * 60L * 1000L
    private const val MAX_MONTHLY_SNAPSHOTS = 3

    private const val PREFS_BACKUP = "bytemonitor_backup_prefs"
    private const val KEY_BACKUP_TREE_URI = "backup_tree_uri"

    private val CANONICAL_MONTHLY_REGEX = Regex("^bytemonitor-(\\d{4}-\\d{2})\\.bmarchive$", RegexOption.IGNORE_CASE)
    private val MONTHLY_KEY_REGEX = Regex("^bytemonitor-(\\d{4}-\\d{2}).*\\.bmarchive.*$", RegexOption.IGNORE_CASE)
    private val SQLITE_MAGIC_HEADER = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
    private const val SQLITE_MIN_HEADER_BYTES = 100L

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

    internal fun isAutoBackupDue(
        lastBackupMs: Long?,
        nowMs: Long,
        force: Boolean = false,
        intervalMs: Long = AUTO_BACKUP_INTERVAL_MS,
    ): Boolean {
        if (force) return true
        if (lastBackupMs == null || lastBackupMs <= 0L) return true
        if (nowMs < lastBackupMs) return true
        return (nowMs - lastBackupMs) >= intervalMs
    }

    /**
     * Runs automatically every 6 hours (piggybacked on hourly ticks / startup), with automatic retry
     * on the next tick if the previous write failed:
     * 1. Overwrites the rolling backup in the linked SAF folder or Documents/ByteMonitor/bytemonitor-latest.bmarchive
     * 2. Updates the current month's checkpoint: bytemonitor-YYYY-MM.bmarchive
     * 3. Prunes monthly checkpoints older than the most recent [MAX_MONTHLY_SNAPSHOTS] months.
     */
    suspend fun syncAutoBackup(context: Context, force: Boolean = false): Boolean = backupMutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                val db = UsageHistoryDb.get(context)
                val nowMs = System.currentTimeMillis()
                val lastBackupMs = db.meta(META_LAST_AUTO_BACKUP_MS)
                if (!isAutoBackupDue(lastBackupMs = lastBackupMs, nowMs = nowMs, force = force)) {
                    return@withContext true
                }

                // Only back up if we actually have recorded history
                val localBounds = db.bounds() ?: return@withContext false
                val localOldest = db.earliestUsageDay() ?: localBounds.first

                // Data-loss guard: if a linked SAF backup already has OLDER data than our local DB,
                // merge it into local DB FIRST before writing back so we never overwrite richer history!
                val linkedTree = getLinkedFolderUri(context)
                if (linkedTree != null) {
                    val existingLatest = findSafFile(context, linkedTree, LATEST_FILENAME)
                    if (existingLatest != null && backupHasOlderData(context, existingLatest, localOldest)) {
                        importArchiveInternal(context, existingLatest)
                    }
                }

                db.checkpoint()
                val dbFile = context.getDatabasePath(DB_NAME)
                if (!isHealthySqliteArchive(dbFile)) {
                    Log.w(TAG, "syncAutoBackup aborted: local database failed integrity check")
                    return@withContext false
                }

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
                    db.setMeta(META_LAST_AUTO_BACKUP_DAY, LocalDate.now().toEpochDay())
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

                // 1. Prefer persisted SAF folder (latest first, then newest monthly checkpoints descending)
                val treeUri = getLinkedFolderUri(context)
                if (treeUri != null) {
                    val safCandidates = orderedRestoreCandidatesSaf(context, treeUri)
                    for (candidateUri in safCandidates) {
                        if (importArchiveInternal(context, candidateUri)) {
                            db.setMeta("auto_restore_checked", 1L)
                            return@withContext true
                        }
                    }
                }

                // 2. Fallback: Documents/ByteMonitor via MediaStore (latest first, then newest monthly checkpoints)
                val docCandidates = orderedRestoreCandidatesMediaStore(context)
                for (candidateUri in docCandidates) {
                    if (importArchiveInternal(context, candidateUri)) {
                        db.setMeta("auto_restore_checked", 1L)
                        return@withContext true
                    }
                }

                // Do NOT set auto_restore_checked = 1 when nothing was found!
                false
            } catch (e: Exception) {
                Log.w(TAG, "autoRestoreIfNeeded skipped", e)
                false
            }
        }
    }

    internal fun hasValidSqliteHeader(file: File): Boolean {
        if (!file.exists() || file.length() < SQLITE_MIN_HEADER_BYTES) return false
        return runCatching {
            val header = ByteArray(SQLITE_MAGIC_HEADER.size)
            FileInputStream(file).use { input ->
                var read = 0
                while (read < header.size) {
                    val count = input.read(header, read, header.size - read)
                    if (count <= 0) return false
                    read += count
                }
            }
            header.contentEquals(SQLITE_MAGIC_HEADER)
        }.getOrDefault(false)
    }

    internal fun isHealthySqliteArchive(
        file: File,
        integrityInspector: (File) -> Boolean = ::inspectSqliteWithAndroidDb,
    ): Boolean {
        if (!hasValidSqliteHeader(file)) return false
        return runCatching { integrityInspector(file) }.getOrDefault(false)
    }

    private fun inspectSqliteWithAndroidDb(file: File): Boolean {
        return try {
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { testDb ->
                val integrityOk = testDb.rawQuery("PRAGMA quick_check(1)", null).use { c ->
                    c.moveToFirst() && c.getString(0).equals("ok", ignoreCase = true)
                }
                if (!integrityOk) return false
                testDb.rawQuery(
                    "SELECT 1 FROM sqlite_master WHERE type IN ('table', 'view') AND name IN ('tier_hour', 'app_hour', 'daily_usage')",
                    null,
                ).use { it.moveToFirst() }
            }
        } catch (_: Exception) {
            false
        }
    }

    internal fun isLatestBackupName(name: String): Boolean =
        name.startsWith("bytemonitor-latest", ignoreCase = true) &&
            name.contains(ARCHIVE_EXTENSION, ignoreCase = true)

    internal fun isCanonicalBackupName(name: String): Boolean =
        name.equals(LATEST_FILENAME, ignoreCase = true) || CANONICAL_MONTHLY_REGEX.matches(name)

    internal fun extractMonthlyKey(name: String): String? =
        MONTHLY_KEY_REGEX.matchEntire(name)?.groupValues?.getOrNull(1)

    /**
     * Orders restore candidates: latest slot first, followed by monthly checkpoints in descending
     * `YYYY-MM` order.
     */
    internal fun <T> orderRestoreCandidates(
        entries: List<Pair<String, T>>,
        preferCanonicalFirst: Boolean = true,
    ): List<T> {
        val latest = entries
            .filter { isLatestBackupName(it.first) }
            .let { list ->
                if (preferCanonicalFirst) {
                    list.sortedByDescending { it.first.equals(LATEST_FILENAME, ignoreCase = true) }
                } else {
                    list
                }
            }
            .map { it.second }

        val monthly = entries
            .mapNotNull { (name, ref) ->
                extractMonthlyKey(name)?.let { month -> Triple(month, name, ref) }
            }
            .sortedWith(
                compareByDescending<Triple<String, String, T>> { it.first }
                    .thenByDescending {
                        if (preferCanonicalFirst) CANONICAL_MONTHLY_REGEX.matches(it.second) else false
                    }
            )
            .map { it.third }

        return latest + monthly
    }

    /**
     * Selects duplicate and expired backup files for deletion so total retained backups never
     * exceed 1 latest file + [maxMonthlySnapshots] newest `YYYY-MM` monthly checkpoints.
     * [entries] should already be ordered newest/preferred-first.
     */
    internal fun <T> selectBackupFilesToDelete(
        entries: List<Pair<String, T>>,
        maxMonthlySnapshots: Int = MAX_MONTHLY_SNAPSHOTS,
    ): List<T> {
        val toDelete = ArrayList<T>()

        val latestEntries = entries.filter { isLatestBackupName(it.first) }
        if (latestEntries.size > 1) {
            latestEntries.drop(1).forEach { toDelete.add(it.second) }
        }

        val byMonth = LinkedHashMap<String, MutableList<Pair<String, T>>>()
        entries.forEach { entry ->
            val month = extractMonthlyKey(entry.first) ?: return@forEach
            byMonth.getOrPut(month) { ArrayList() }.add(entry)
        }

        val monthsDesc = byMonth.keys.sortedDescending()
        monthsDesc.forEachIndexed { monthIdx, month ->
            val group = byMonth.getValue(month)
            if (monthIdx < maxMonthlySnapshots) {
                if (group.size > 1) {
                    group.drop(1).forEach { toDelete.add(it.second) }
                }
            } else {
                group.forEach { toDelete.add(it.second) }
            }
        }

        return toDelete
    }

    private fun backupHasOlderData(context: Context, backupUri: Uri, localOldestDay: Long): Boolean {
        val probe = File(context.cacheDir, "probe_backup.db")
        return try {
            context.contentResolver.openInputStream(backupUri)?.use { input ->
                FileOutputStream(probe).use { out -> input.copyTo(out) }
            } ?: return false
            if (!isHealthySqliteArchive(probe)) return false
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

    private fun orderedRestoreCandidatesSaf(context: Context, treeUri: Uri): List<Uri> =
        orderRestoreCandidates(
            entries = listSafFiles(context, treeUri)
                .filter { it.first.contains(ARCHIVE_EXTENSION, ignoreCase = true) },
            preferCanonicalFirst = true,
        )

    private fun pruneOldSafMonthlySnapshots(context: Context, treeUri: Uri) {
        val safEntries = listSafFiles(context, treeUri)
            .filter { it.first.contains(ARCHIVE_EXTENSION, ignoreCase = true) }
            .sortedByDescending { isCanonicalBackupName(it.first) }

        selectBackupFilesToDelete(safEntries, MAX_MONTHLY_SNAPSHOTS).forEach { uri ->
            runCatching { DocumentsContract.deleteDocument(context.contentResolver, uri) }
        }
    }

    // --- MediaStore Documents/ByteMonitor fallback (when SAF folder not yet linked) ---

    private fun documentsCollection(): Uri =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            MediaStore.Files.getContentUri("external")
        }

    private fun findDocumentsMediaStoreUrisByPrefix(context: Context, basePrefix: String): List<Pair<String, Uri>> {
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
            arrayOf("$basePrefix%", RELATIVE_DOCUMENTS_DIR, RELATIVE_DOCUMENTS_DIR.trimEnd('/'))
        } else {
            arrayOf("$basePrefix%")
        }
        val results = ArrayList<Pair<String, Uri>>()
        runCatching {
            resolver.query(collection, projection, selection, args, "${MediaStore.MediaColumns.DATE_MODIFIED} DESC")
                ?.use { c ->
                    val idCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                    val nameCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                    while (c.moveToNext()) {
                        val name = c.getString(nameCol) ?: continue
                        if (name.contains(ARCHIVE_EXTENSION, ignoreCase = true)) {
                            results.add(name to ContentUris.withAppendedId(collection, c.getLong(idCol)))
                        }
                    }
                }
        }
        return results
    }

    private fun orderedRestoreCandidatesMediaStore(context: Context): List<Uri> {
        val latest = findDocumentsMediaStoreUrisByPrefix(context, "bytemonitor-latest")
        val monthly = findDocumentsMediaStoreUrisByPrefix(context, "bytemonitor-____-__")
        return orderRestoreCandidates(
            entries = latest + monthly,
            preferCanonicalFirst = false,
        )
    }

    private fun writeOrUpdateDocumentsMediaStore(context: Context, sourceFile: File, displayName: String): Boolean {
        val resolver = context.contentResolver
        val collection = documentsCollection()
        val basePrefix = displayName.removeSuffix(ARCHIVE_EXTENSION)

        // Find all existing MediaStore entries matching this logical slot (including "(1)" owned by this install)
        val existingMatches = findDocumentsMediaStoreUrisByPrefix(context, basePrefix)
        var updatedUri: Uri? = null

        for ((_, uri) in existingMatches) {
            val wrote = runCatching {
                resolver.openOutputStream(uri, "wt")?.use { out ->
                    FileInputStream(sourceFile).use { input -> input.copyTo(out) }
                    out.flush()
                    true
                } ?: false
            }.getOrDefault(false)
            if (wrote) {
                updatedUri = uri
                break
            }
        }

        if (updatedUri != null) {
            // Delete any extra owned duplicates for this same slot
            existingMatches.forEach { (_, uri) ->
                if (uri != updatedUri) {
                    runCatching { resolver.delete(uri, null, null) }
                }
            }
            return true
        }

        // No writable existing file found: insert once
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, MIME_TYPE_ARCHIVE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOCUMENTS}/$SUBFOLDER")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }

        val uri = resolver.insert(collection, values) ?: return false
        val copied = runCatching {
            resolver.openOutputStream(uri, "wt")?.use { out ->
                FileInputStream(sourceFile).use { input -> input.copyTo(out) }
                out.flush()
                true
            } ?: false
        }.getOrDefault(false)

        if (!copied) {
            runCatching { resolver.delete(uri, null, null) }
            return false
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        }
        return true
    }

    private fun pruneOldDocumentsSnapshots(context: Context) {
        val resolver = context.contentResolver
        val allMatches = findDocumentsMediaStoreUrisByPrefix(context, "bytemonitor-")
        selectBackupFilesToDelete(allMatches, MAX_MONTHLY_SNAPSHOTS).forEach { uri ->
            runCatching { resolver.delete(uri, null, null) }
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

            if (!isHealthySqliteArchive(tempFile)) {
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
