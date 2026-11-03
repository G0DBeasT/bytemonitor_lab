package com.godbeast.datamonitor.data.history

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * One archived day of device totals. [day] is the epoch day of the day-boundary
 * date, so two installs in different timezones still key the same calendar day.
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

/** One app's days worth of hour-by-hour usage, packed (see [HourBlob]). */
data class AppHourRow(val uid: Int, val hours: ByteArray)

/** One app's rolled-up day, used once the hourly tier ages out. */
data class AppDayRow(
    val day: Long,
    val uid: Int,
    val cellularRx: Long,
    val cellularTx: Long,
    val wifiRx: Long,
    val wifiTx: Long
) {
    val total: Long get() = cellularRx + cellularTx + wifiRx + wifiTx
}

/**
 * Local archive for usage history.
 *
 * The app otherwise re-queries NetworkStatsManager every time it draws a chart, so
 * anything the OS prunes (a few months at most) is gone for good. Three tiers keep
 * that from mattering:
 *
 *  - `daily_usage` — device totals, one row a day, kept forever (~100 KB a decade)
 *  - `app_hour`    — per-app hour-by-hour, packed, kept 5 years (~1 MB a year)
 *  - `app_day`     — per-app daily totals, what `app_hour` rolls into afterwards
 *
 * Deliberately plain SQLite rather than Room: append-only tables, a handful of
 * indexed range queries, no relations and no migration logic worth code generation.
 */
class UsageHistoryDb private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, NAME, null, VERSION) {

    init {
        // The service writes while the chart and the widget read; WAL lets those
        // readers carry on instead of serialising behind a write.
        setWriteAheadLoggingEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        createTotals(db)
        createAppTables(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createAppTables(db)
    }

    private fun createTotals(db: SQLiteDatabase) {
        // `day` is the row id itself, so there is no surrogate key to store and no
        // second index to keep in step with the rows.
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_TOTALS (
                day         INTEGER PRIMARY KEY,
                cellular_rx INTEGER NOT NULL DEFAULT 0,
                cellular_tx INTEGER NOT NULL DEFAULT 0,
                wifi_rx     INTEGER NOT NULL DEFAULT 0,
                wifi_tx     INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
    }

    private fun createAppTables(db: SQLiteDatabase) {
        // WITHOUT ROWID: the primary key *is* the table, so a row is stored once
        // instead of twice (row + unique index entry).
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_APP_HOUR (
                day   INTEGER NOT NULL,
                uid   INTEGER NOT NULL,
                hours BLOB    NOT NULL,
                PRIMARY KEY (day, uid)
            ) WITHOUT ROWID
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_APP_DAY (
                day         INTEGER NOT NULL,
                uid         INTEGER NOT NULL,
                cellular_rx INTEGER NOT NULL DEFAULT 0,
                cellular_tx INTEGER NOT NULL DEFAULT 0,
                wifi_rx     INTEGER NOT NULL DEFAULT 0,
                wifi_tx     INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY (day, uid)
            ) WITHOUT ROWID
            """.trimIndent()
        )
        // uids get recycled by Android, so a day is labelled with the app that held
        // the uid when it was recorded rather than whatever holds it now.
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_UID (
                uid       INTEGER PRIMARY KEY,
                package   TEXT NOT NULL,
                label     TEXT,
                last_seen INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    // --- device totals -------------------------------------------------------

    /** Inserts or replaces a single day. */
    fun upsert(row: DayUsage) {
        writableDatabase.insertWithOnConflict(
            TABLE_TOTALS, null, values(row), SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    /** Writes many days in one transaction, for the backfill. */
    fun upsertAll(rows: List<DayUsage>) {
        if (rows.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            rows.forEach { db.insertWithOnConflict(TABLE_TOTALS, null, values(it), SQLiteDatabase.CONFLICT_REPLACE) }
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
            TABLE_TOTALS, COLUMNS_TOTALS, "day BETWEEN ? AND ?",
            arrayOf(fromDay.toString(), toDay.toString()), null, null, "day ASC"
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
        readableDatabase.rawQuery("SELECT MIN(day), MAX(day) FROM $TABLE_TOTALS", null).use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) {
                return cursor.getLong(0) to cursor.getLong(1)
            }
        }
        return null
    }

    fun hasTotalsFor(day: Long): Boolean {
        readableDatabase.rawQuery("SELECT 1 FROM $TABLE_TOTALS WHERE day = ? LIMIT 1", arrayOf(day.toString()))
            .use { return it.moveToFirst() }
    }

    // --- per-app hourly tier -------------------------------------------------

    fun upsertAppHours(day: Long, uid: Int, hours: ByteArray) {
        writableDatabase.insertWithOnConflict(
            TABLE_APP_HOUR,
            null,
            ContentValues().apply {
                put("day", day)
                put("uid", uid)
                put("hours", hours)
            },
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    fun readAppHours(day: Long): List<AppHourRow> = readAppHours(day, day)

    fun readAppHours(fromDay: Long, toDay: Long): List<AppHourRow> {
        if (toDay < fromDay) return emptyList()
        val rows = ArrayList<AppHourRow>()
        readableDatabase.query(
            TABLE_APP_HOUR, arrayOf("uid", "hours"), "day BETWEEN ? AND ?",
            arrayOf(fromDay.toString(), toDay.toString()), null, null, "day ASC, uid ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                rows.add(AppHourRow(uid = cursor.getInt(0), hours = cursor.getBlob(1)))
            }
        }
        return rows
    }

    fun hasAppHoursFor(day: Long): Boolean {
        readableDatabase.rawQuery("SELECT 1 FROM $TABLE_APP_HOUR WHERE day = ? LIMIT 1", arrayOf(day.toString()))
            .use { return it.moveToFirst() }
    }

    fun deleteAppHoursBefore(day: Long) {
        writableDatabase.delete(TABLE_APP_HOUR, "day < ?", arrayOf(day.toString()))
    }

    // --- per-app daily tier --------------------------------------------------

    fun readAppDays(fromDay: Long, toDay: Long): List<AppDayRow> {
        if (toDay < fromDay) return emptyList()
        val rows = ArrayList<AppDayRow>()
        readableDatabase.query(
            TABLE_APP_DAY,
            arrayOf("day", "uid", "cellular_rx", "cellular_tx", "wifi_rx", "wifi_tx"),
            "day BETWEEN ? AND ?",
            arrayOf(fromDay.toString(), toDay.toString()), null, null, "day ASC, uid ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                rows.add(
                    AppDayRow(
                        day = cursor.getLong(0),
                        uid = cursor.getInt(1),
                        cellularRx = cursor.getLong(2),
                        cellularTx = cursor.getLong(3),
                        wifiRx = cursor.getLong(4),
                        wifiTx = cursor.getLong(5)
                    )
                )
            }
        }
        return rows
    }

    fun upsertAppDays(rows: List<AppDayRow>) {
        if (rows.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            rows.forEach { row ->
                db.insertWithOnConflict(
                    TABLE_APP_DAY, null,
                    ContentValues().apply {
                        put("day", row.day)
                        put("uid", row.uid)
                        put("cellular_rx", row.cellularRx)
                        put("cellular_tx", row.cellularTx)
                        put("wifi_rx", row.wifiRx)
                        put("wifi_tx", row.wifiTx)
                    },
                    SQLiteDatabase.CONFLICT_REPLACE
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Days between [fromDay] and [toDay] that still hold unrolled hourly rows. */
    fun appHourDays(fromDay: Long, toDay: Long): List<Long> {
        val days = ArrayList<Long>()
        readableDatabase.rawQuery(
            "SELECT DISTINCT day FROM $TABLE_APP_HOUR WHERE day BETWEEN ? AND ? ORDER BY day ASC",
            arrayOf(fromDay.toString(), toDay.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) days.add(cursor.getLong(0))
        }
        return days
    }

    // --- uid → app labels ----------------------------------------------------

    fun rememberUid(uid: Int, packageName: String, label: String?, now: Long) {
        writableDatabase.insertWithOnConflict(
            TABLE_UID, null,
            ContentValues().apply {
                put("uid", uid)
                put("package", packageName)
                put("label", label)
                put("last_seen", now)
            },
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    fun knownUids(): Map<Int, String> {
        val map = HashMap<Int, String>()
        readableDatabase.query(TABLE_UID, arrayOf("uid", "package"), null, null, null, null, null)
            .use { cursor ->
                while (cursor.moveToNext()) map[cursor.getInt(0)] = cursor.getString(1)
            }
        return map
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
        private const val VERSION = 2

        private const val TABLE_TOTALS = "daily_usage"
        private const val TABLE_APP_HOUR = "app_hour"
        private const val TABLE_APP_DAY = "app_day"
        private const val TABLE_UID = "app_uid"

        private val COLUMNS_TOTALS =
            arrayOf("day", "cellular_rx", "cellular_tx", "wifi_rx", "wifi_tx")

        @Volatile
        private var instance: UsageHistoryDb? = null

        fun get(context: Context): UsageHistoryDb =
            instance ?: synchronized(this) {
                instance ?: UsageHistoryDb(context).also { instance = it }
            }
    }
}
