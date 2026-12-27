package com.godbeast.datamonitor.data.history

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import androidx.core.content.edit
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter

object ArchiveBackup {

    internal const val TAG = "ArchiveBackup"
    const val ARCHIVE_EXTENSION = ".bmarchive"
    const val MIME_TYPE_ARCHIVE = "application/octet-stream"

    internal const val SUBFOLDER = "ByteMonitor"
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

    // Restore accepts older naming conventions. Only replace or prune the app's own slots
    // and the numeric suffixes added by Android when a filename is already taken.
    private val managedName = Regex(
        """bytemonitor-(?:latest|\d{4}-\d{2})(?: \(\d+\))?\.bmarchive(?: \(\d+\))?""",
        RegexOption.IGNORE_CASE,
    )

    private val backupMutex = Mutex()

    fun getLinkedFolderUri(context: Context): Uri? {
        val raw = context.getSharedPreferences(PREFS_BACKUP, Context.MODE_PRIVATE)
            .getString(KEY_BACKUP_TREE_URI, null) ?: return null
        val uri = raw.toUri()
        val hasPerm = context.contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission && it.isWritePermission
        }
        return if (hasPerm) uri else null
    }

    fun linkBackupFolder(context: Context, treeUri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        try {
            context.contentResolver.takePersistableUriPermission(treeUri, flags)
        } catch (e: RuntimeException) {
            Log.w(TAG, "The document provider did not grant persistent backup access", e)
        }
        context.getSharedPreferences(PREFS_BACKUP, Context.MODE_PRIVATE)
            .edit { putString(KEY_BACKUP_TREE_URI, treeUri.toString()) }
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
                if (ArchiveImporter.merge(context, fileUri)) {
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
     * 1. Check the previous rolling backup and merge any older history before writing.
     * 2. Write the monthly checkpoint first so a failed checkpoint leaves the rolling backup intact.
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

                val linkedTree = getLinkedFolderUri(context)
                val entries = managedBackups(context, linkedTree)
                val today = LocalDate.now()
                val month = today.format(DateTimeFormatter.ofPattern("yyyy-MM"))
                val monthlyName = "bytemonitor-$month$ARCHIVE_EXTENSION"
                val latest = entries.firstOrNull { isLatestBackupName(it.first) }?.second
                val monthly = entries.firstOrNull { extractMonthlyKey(it.first) == month }?.second

                val backedUp = ArchiveExporter.withPrevious(context, latest, monthly) { rolling, checkpoint ->
                    // Either slot may be the last good copy after an interrupted backup.
                    for (previous in listOfNotNull(rolling, checkpoint)) {
                        if (!preserveOlderHistory(context, previous.file, localOldest)) {
                            Log.w(TAG, "Cannot safely replace an existing backup")
                            return@withPrevious false
                        }
                    }
                    ArchiveExporter.withSnapshot(context) { snapshot ->
                        isHealthySqliteArchive(snapshot) &&
                            ArchiveExporter.write(context, linkedTree, snapshot, monthlyName, checkpoint) &&
                            ArchiveExporter.write(context, linkedTree, snapshot, LATEST_FILENAME, rolling)
                    }
                }
                if (!backedUp) return@withContext false

                // Prune only after both writes, using the exact document IDs we inspected.
                pruneOldSnapshots(context, linkedTree, entries, monthly)
                db.setMeta(META_LAST_AUTO_BACKUP_DAY, today.toEpochDay())
                db.setMeta(META_LAST_AUTO_BACKUP_MS, System.currentTimeMillis())
                true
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
                        if (ArchiveImporter.merge(context, candidateUri)) {
                            db.setMeta("auto_restore_checked", 1L)
                            return@withContext true
                        }
                    }
                }

                // 2. Fallback: Documents/ByteMonitor via MediaStore (latest first, then newest monthly checkpoints)
                val docCandidates = orderedRestoreCandidatesMediaStore(context)
                for (candidateUri in docCandidates) {
                    if (ArchiveImporter.merge(context, candidateUri)) {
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

    internal fun hasValidSqliteHeader(file: File) = ArchiveValidator.hasValidSqliteHeader(file)

    internal fun isHealthySqliteArchive(
        file: File,
        integrityInspector: (File) -> Boolean = ArchiveValidator::inspectSqliteWithAndroidDb,
    ) = ArchiveValidator.isHealthySqliteArchive(file, integrityInspector)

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

    /** Inspect and merge the same private copy. An unreadable backup must never count as empty. */
    private fun preserveOlderHistory(context: Context, previous: File, localOldest: Long): Boolean {
        if (!isHealthySqliteArchive(previous)) return false
        val older = SQLiteDatabase.openDatabase(previous.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
            db.rawQuery(
                "SELECT MIN(day) FROM daily_usage WHERE (cellular_rx + cellular_tx + wifi_rx + wifi_tx) > 0",
                null,
            ).use { cursor ->
                if (!cursor.moveToFirst()) return false
                !cursor.isNull(0) && cursor.getLong(0) < localOldest
            }
        }
        return !older || ArchiveImporter.mergeValidated(context, previous)
    }

    // --- SAF (DocumentsContract) helpers: ZERO duplicates, full overwrite ---

    private fun listSafFiles(
        context: Context,
        treeUri: Uri,
        requireComplete: Boolean = false,
    ): List<Pair<String, Uri>> {
        val docId = DocumentsContract.getTreeDocumentId(treeUri)
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        )
        val results = mutableListOf<Pair<String, Uri>>()
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { c ->
            if (requireComplete) {
                check(!c.extras.getBoolean(DocumentsContract.EXTRA_LOADING) &&
                    c.extras.getString(DocumentsContract.EXTRA_ERROR) == null) { "Incomplete folder listing" }
            }
            val idCol = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameCol = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            while (c.moveToNext()) {
                val childId = c.getString(idCol) ?: continue
                val name = c.getString(nameCol) ?: continue
                val childUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                results += name to childUri
            }
        } ?: check(!requireComplete) { "Cannot list the backup folder" }
        return results
    }

    private fun orderedRestoreCandidatesSaf(context: Context, treeUri: Uri): List<Uri> =
        orderRestoreCandidates(
            entries = listSafFiles(context, treeUri)
                .filter { it.first.contains(ARCHIVE_EXTENSION, ignoreCase = true) },
            preferCanonicalFirst = true,
        )

    private fun managedBackups(context: Context, tree: Uri?): List<Pair<String, Uri>> {
        val files = if (tree == null) {
            findDocumentsMediaStoreUrisByPrefix(context, "bytemonitor-")
        } else {
            listSafFiles(context, tree, requireComplete = true)
                .sortedByDescending { isCanonicalBackupName(it.first) }
        }
        return files.filter { managedName.matches(it.first) }
    }

    private fun pruneOldSnapshots(context: Context, tree: Uri?, entries: List<Pair<String, Uri>>, current: Uri?) {
        val limit = if (current == null) MAX_MONTHLY_SNAPSHOTS - 1 else MAX_MONTHLY_SNAPSHOTS
        selectBackupFilesToDelete(entries, limit).forEach { uri ->
            if (uri == current) return@forEach
            if (tree == null) {
                deleteMediaStoreBackup(context.contentResolver, uri)
            } else {
                try {
                    DocumentsContract.deleteDocument(context.contentResolver, uri)
                } catch (e: Exception) {
                    Log.w(TAG, "Could not remove an expired document backup", e)
                }
            }
        }
    }

    // --- MediaStore Documents/ByteMonitor fallback (when SAF folder not yet linked) ---

    internal fun documentsCollection(): Uri =
        MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    internal fun findDocumentsMediaStoreUrisByPrefix(context: Context, basePrefix: String): List<Pair<String, Uri>> {
        val resolver = context.contentResolver
        val collection = documentsCollection()
        val projection = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME)
        val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? AND " +
            "(${MediaStore.MediaColumns.RELATIVE_PATH} = ? OR ${MediaStore.MediaColumns.RELATIVE_PATH} = ?)"
        val args = arrayOf("$basePrefix%", RELATIVE_DOCUMENTS_DIR, RELATIVE_DOCUMENTS_DIR.trimEnd('/'))
        val results = ArrayList<Pair<String, Uri>>()
        val cursor = checkNotNull(
            resolver.query(collection, projection, selection, args, "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"),
        ) { "Cannot list backups in Documents" }
        cursor.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameCol = c.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            while (c.moveToNext()) {
                val name = c.getString(nameCol) ?: continue
                if (name.contains(ARCHIVE_EXTENSION, ignoreCase = true)) {
                    results.add(name to ContentUris.withAppendedId(collection, c.getLong(idCol)))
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

    internal fun deleteMediaStoreBackup(resolver: ContentResolver, uri: Uri) {
        try {
            resolver.delete(uri, null, null)
        } catch (e: Exception) {
            Log.w(TAG, "Could not remove a MediaStore backup", e)
        }
    }

    /** Manual export to a user-chosen URI via SAF. */
    suspend fun exportArchive(context: Context, targetUri: Uri): Boolean = backupMutex.withLock {
        ArchiveExporter.exportArchive(context, targetUri)
    }

    /**
     * Non-destructively merges a backup SQLite database from [sourceUri] into the active
     * database (using SQLite ATTACH DATABASE) so existing recent usage is never lost.
     */
    suspend fun importArchive(context: Context, sourceUri: Uri): Boolean = backupMutex.withLock {
        withContext(Dispatchers.IO) { ArchiveImporter.merge(context, sourceUri) }
    }

}
