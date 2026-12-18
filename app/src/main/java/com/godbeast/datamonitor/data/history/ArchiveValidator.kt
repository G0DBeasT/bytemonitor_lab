package com.godbeast.datamonitor.data.history

import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.io.FileInputStream

internal object ArchiveValidator {
    private val SQLITE_MAGIC_HEADER = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
    private const val SQLITE_MIN_HEADER_BYTES = 100L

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

    fun inspectSqliteWithAndroidDb(file: File): Boolean {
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
}
