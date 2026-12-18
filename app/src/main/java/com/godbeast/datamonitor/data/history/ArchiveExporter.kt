package com.godbeast.datamonitor.data.history

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import com.godbeast.datamonitor.data.history.ArchiveBackup.ARCHIVE_EXTENSION
import com.godbeast.datamonitor.data.history.ArchiveBackup.MIME_TYPE_ARCHIVE
import com.godbeast.datamonitor.data.history.ArchiveBackup.SUBFOLDER
import com.godbeast.datamonitor.data.history.ArchiveBackup.TAG
import com.godbeast.datamonitor.data.history.ArchiveBackup.documentsCollection
import com.godbeast.datamonitor.data.history.ArchiveBackup.findDocumentsMediaStoreUrisByPrefix
import com.godbeast.datamonitor.data.history.ArchiveBackup.findSafFile
import com.godbeast.datamonitor.data.history.db.inTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream

internal object ArchiveExporter {
    fun writeOrOverwriteSafFile(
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

        resolver.openOutputStream(targetUri, "wt")?.buffered()?.use { out ->
            FileInputStream(sourceFile).buffered().use { input -> input.copyTo(out) }
            out.flush()
            return true
        }
        return false
    }

    fun writeOrUpdateDocumentsMediaStore(context: Context, sourceFile: File, displayName: String): Boolean {
        val resolver = context.contentResolver
        val collection = documentsCollection()
        val basePrefix = displayName.removeSuffix(ARCHIVE_EXTENSION)

        // Find all existing MediaStore entries matching this logical slot (including "(1)" owned by this install)
        val existingMatches = findDocumentsMediaStoreUrisByPrefix(context, basePrefix)
        var updatedUri: Uri? = null

        for ((_, uri) in existingMatches) {
            val wrote = runCatching {
                resolver.openOutputStream(uri, "wt")?.buffered()?.use { out ->
                    FileInputStream(sourceFile).buffered().use { input -> input.copyTo(out) }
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
            resolver.openOutputStream(uri, "wt")?.buffered()?.use { out ->
                FileInputStream(sourceFile).buffered().use { input -> input.copyTo(out) }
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

    /** Take one local copy. A slow document provider must never hold the writer lock. */
    fun withSnapshot(context: Context, write: (File) -> Boolean): Boolean {
        val db = UsageHistoryDb.get(context)
        if (!db.checkpointForBackup()) return false
        val snapshot = File.createTempFile("usage-export-", ".db", context.cacheDir)
        try {
            db.writableDatabase.inTransaction {
                // While the file is copied, no concurrent writer can checkpoint new pages into it.
                FileInputStream(path).buffered().use { input ->
                    snapshot.outputStream().buffered().use { output -> input.copyTo(output) }
                }
            }
            return write(snapshot)
        } finally {
            SQLiteDatabase.deleteDatabase(snapshot)
        }
    }

    suspend fun exportArchive(context: Context, targetUri: Uri): Boolean =
        withContext(Dispatchers.IO) {
            try {
                withSnapshot(context) { snapshot ->
                    context.contentResolver.openOutputStream(targetUri)?.buffered()?.use { out ->
                        FileInputStream(snapshot).buffered().use { input -> input.copyTo(out) }
                        true
                    } ?: false
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to export archive", e)
                false
            }
        }
}
