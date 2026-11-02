package com.godbeast.datamonitor.data.history

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * One archived day. [day] is the epoch day of the day-boundary date, so two
 * installs in different timezones still key the same calendar day.
 */
data class DayUsage(
    val day: Long,
    val cellularRx: Long,
    val cellularTx: Long,
    val wifiRx: Long,
    val wifiTx: Long
) {
    val cellular: Long get() = cellularRx + cellularTx
    val wifi: Long get() = wifiRx + wifiTx
    val total: Long get() = cellular + wifi
}

/**
 * Local archivist for daily totals.
 *
 * The app otherwise re-queries NetworkStatsManager every time it draws a chart, so
 * anything the OS prunes (roughly the last few months) is gone for good. This table
 * keeps one row per day forever: about 28 bytes a day, so ten years is roughly
 * 100 KB and there is nothing worth pruning.
 *
 * Deliberately plain SQLite rather than Room: one append-only table, a single
 * BETWEEN query and a single INSERT OR REPLACE, with no relation or migration that
 * would benefit from Room's code generation.
 */
class UsageHistoryDb private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, NAME, null, VERSION) {

    init {
        // The service writes while the chart and the widget read; WAL lets those
        // readers carry on instead of serialising behind a write.
        setWriteAheadLoggingEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        // `day` is the row id itself, so there is no surrogate key to store and no
        // second index to keep in step with the rows.
        db.execSQL(
            """
            CREATE TABLE $TABLE (
                day         INTEGER PRIMARY KEY,
                cellular_rx INTEGER NOT NULL DEFAULT 0,
                cellular_tx INTEGER NOT NULL DEFAULT 0,
                wifi_rx     INTEGER NOT NULL DEFAULT 0,
                wifi_tx     INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Version 1 is the first schema; nothing to migrate yet.
    }

    /** Inserts or replaces a single day. */
    fun upsert(row: DayUsage) {
        writableDatabase.insertWithOnConflict(
            TABLE, null, values(row), SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    /** Writes many days in one transaction, for the backfill. */
    fun upsertAll(rows: List<DayUsage>) {
        if (rows.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            rows.forEach { db.insertWithOnConflict(TABLE, null, values(it), SQLiteDatabase.CONFLICT_REPLACE) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Days inside [fromDay]..[toDay], oldest first. Missing days are simply absent. */
    fun read(fromDay: Long, toDay: Long): List<DayUsage> {
        if (toDay < fromDay) return emptyList()
        val rows = ArrayList<DayUsage>()
        readableDatabase.query(
            TABLE, COLUMNS, "day BETWEEN ? AND ?", arrayOf(fromDay.toString(), toDay.toString()),
            null, null, "day ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                rows.add(
                    DayUsage(
                        day = cursor.getLong(0),
                        cellularRx = cursor.getLong(1),
                        cellularTx = cursor.getLong(2),
                        wifiRx = cursor.getLong(3),
                        wifiTx = cursor.getLong(4)
                    )
                )
            }
        }
        return rows
    }

    /** Oldest and newest archived day, or null when the archive is still empty. */
    fun bounds(): Pair<Long, Long>? {
        readableDatabase.rawQuery("SELECT MIN(day), MAX(day) FROM $TABLE", null).use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) {
                return cursor.getLong(0) to cursor.getLong(1)
            }
        }
        return null
    }

    fun clear() {
        writableDatabase.delete(TABLE, null, null)
    }

    private fun values(row: DayUsage) = ContentValues().apply {
        put("day", row.day)
        put("cellular_rx", row.cellularRx)
        put("cellular_tx", row.cellularTx)
        put("wifi_rx", row.wifiRx)
        put("wifi_tx", row.wifiTx)
    }

    companion object {
        private const val NAME = "usage_history.db"
        private const val VERSION = 1
        private const val TABLE = "daily_usage"
        private val COLUMNS = arrayOf("day", "cellular_rx", "cellular_tx", "wifi_rx", "wifi_tx")

        @Volatile
        private var instance: UsageHistoryDb? = null

        fun get(context: Context): UsageHistoryDb =
            instance ?: synchronized(this) {
                instance ?: UsageHistoryDb(context).also { instance = it }
            }
    }
}
