package com.godbeast.datamonitor.data.history

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import com.godbeast.datamonitor.data.history.ArchiveBackup.MIME_TYPE_ARCHIVE
import com.godbeast.datamonitor.data.history.ArchiveBackup.SUBFOLDER
import com.godbeast.datamonitor.data.history.ArchiveBackup.TAG
import com.godbeast.datamonitor.data.history.ArchiveBackup.deleteMediaStoreBackup
import com.godbeast.datamonitor.data.history.ArchiveBackup.documentsCollection
import com.godbeast.datamonitor.data.history.db.inTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.OutputStream

internal object ArchiveExporter {
    data class Previous(val uri: Uri, val file: File)

    /** Keep a private copy until the provider closes the replacement stream successfully. */
    fun withPrevious(
        context: Context,
        latest: Uri?,
        monthly: Uri?,
        block: (Previous?, Previous?) -> Boolean,
    ): Boolean = withCopy(context, latest) { rolling ->
        withCopy(context, monthly) { checkpoint -> block(rolling, checkpoint) }
    }

    private fun withCopy(context: Context, uri: Uri?, block: (Previous?) -> Boolean): Boolean {
        if (uri == null) return block(null)
        val file = File.createTempFile("usage-previous-", ".db", context.cacheDir)
        try {
            val input = context.contentResolver.openInputStream(uri) ?: return false
            input.use { file.outputStream().buffered().use { out -> it.copyTo(out) } }
            return block(Previous(uri, file))
        } finally {
            SQLiteDatabase.deleteDatabase(file)
        }
    }

    fun write(context: Context, tree: Uri?, snapshot: File, name: String, previous: Previous?): Boolean {
        val resolver = context.contentResolver
        if (previous != null) {
            // Opening with "wt" may truncate immediately, even if a later write or close fails.
            val stream = resolver.openOutputStream(previous.uri, "wt") ?: return false
            try {
                copySnapshot(snapshot, stream)
                return true
            } catch (failure: Exception) {
                try {
                    copySnapshot(previous.file, checkNotNull(resolver.openOutputStream(previous.uri, "wt")))
                } catch (recovery: Exception) {
                    failure.addSuppressed(recovery)
                }
                throw failure
            }
        }

        val created = if (tree != null) {
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            DocumentsContract.createDocument(resolver, parent, MIME_TYPE_ARCHIVE, name)
        } else {
            resolver.insert(documentsCollection(), ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, MIME_TYPE_ARCHIVE)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOCUMENTS}/$SUBFOLDER")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            })
        } ?: return false

        var published = false
        try {
            copySnapshot(snapshot, resolver.openOutputStream(created, "wt") ?: return false)
            published = tree != null || resolver.update(
                created, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null,
            ) > 0
            return published
        } finally {
            if (!published) {
                if (tree == null) {
                    deleteMediaStoreBackup(resolver, created)
                } else {
                    try {
                        DocumentsContract.deleteDocument(resolver, created)
                    } catch (e: Exception) {
                        Log.w(TAG, "Could not remove incomplete document", e)
                    }
                }
            }
        }
    }

    private fun copySnapshot(file: File, stream: OutputStream) {
        stream.buffered().use { out -> file.inputStream().use { it.copyTo(out) } }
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
