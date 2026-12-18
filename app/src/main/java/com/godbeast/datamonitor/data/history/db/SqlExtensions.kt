package com.godbeast.datamonitor.data.history.db

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase

/** Runs [block] inside an atomic SQLite transaction with guaranteed endTransaction(). */
inline fun <T> SQLiteDatabase.inTransaction(block: SQLiteDatabase.() -> T): T {
    beginTransactionNonExclusive()
    return try {
        val result = block()
        setTransactionSuccessful()
        result
    } finally {
        endTransaction()
    }
}

/** Executes [sql] and maps every row via [mapper], closing the cursor automatically. */
inline fun <T> SQLiteDatabase.queryList(
    sql: String,
    args: Array<String> = emptyArray(),
    crossinline mapper: (Cursor) -> T,
): List<T> = rawQuery(sql, args).use { cursor ->
    buildList(cursor.count.coerceAtLeast(0)) {
        while (cursor.moveToNext()) add(mapper(cursor))
    }
}

/** Batch-upserts [rows] into [table] inside a single transaction. */
inline fun <T> SQLiteDatabase.upsertBatch(
    table: String,
    rows: List<T>,
    crossinline toValues: (T) -> ContentValues,
) {
    if (rows.isEmpty()) return
    inTransaction {
        for (row in rows) {
            insertWithOnConflict(table, null, toValues(row), SQLiteDatabase.CONFLICT_REPLACE)
        }
    }
}
