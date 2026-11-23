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

/** App identity captured at record time, so recycled/reused uids stay labelled. */
data class AppIdentity(val packageName: String, val label: String?)

/** One app's rolled-up day, used once the hourly tier ages out (or up to 5y). */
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

/** One app's rolled-up week aggregate, kept permanently beyond 5y. */
data class AppWeekRow(
    val weekStart: Long,
    val uid: Int,
    val cellularRx: Long,
    val cellularTx: Long,
    val wifiRx: Long,
    val wifiTx: Long
) {
    val total: Long get() = cellularRx + cellularTx + wifiRx + wifiTx
}

/** One app's rolled-up month aggregate, kept permanently beyond 5y. month = year * 12 + month0 */
data class AppMonthRow(
    val month: Long,
    val uid: Int,
    val cellularRx: Long,
    val cellularTx: Long,
    val wifiRx: Long,
    val wifiTx: Long
) {
    val total: Long get() = cellularRx + cellularTx + wifiRx + wifiTx
}

/** One app's rolled-up year aggregate, kept permanently beyond 5y. */
data class AppYearRow(
    val year: Long,
    val uid: Int,
    val cellularRx: Long,
    val cellularTx: Long,
    val wifiRx: Long,
    val wifiTx: Long
) {
    val total: Long get() = cellularRx + cellularTx + wifiRx + wifiTx
}

/** Archive metadata snapshot. */
data class ArchiveMetaInfo(
    val id: Int,
    val schemaVersion: Int,
    val firstDay: Long?,
    val lastRollup: Long?,
    val horizonDay: Long?
)

/**
 * Local archive for usage history.
 *
 * The app otherwise re-queries NetworkStatsManager every time it draws a chart, so
 * anything the OS prunes (a few months at most) is gone for good.
 *
 * Storage tiers:
 *  - `daily_usage` — device totals, one row a day, kept forever (~100 KB a decade)
 *  - `tier_hour`   — per-app hour-by-hour (0..5y), packed BLOB (~1.1 MB a year)
 *  - `tier_day`    — per-app daily totals (0..5y), rollup source
 *  - `tier_week`   — per-app weekly aggregates (>5y, kept forever)
 *  - `tier_month`  — per-app monthly aggregates (>5y, kept forever)
 *  - `tier_year`   — per-app yearly aggregates (>5y, kept forever)
 *  - `archive_meta`— single row archive metadata (schema_version, first_day, last_rollup, horizon_day)
 *
 * Legacy views `app_hour` and `app_day` are preserved for backward compatibility.
 */
class UsageHistoryDb private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, NAME, null, VERSION) {

    init {
        setWriteAheadLoggingEnabled(true)
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.enableWriteAheadLogging()
    }

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_tier_hour_uid_day ON $TABLE_TIER_HOUR (uid, day)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_tier_day_uid_day ON $TABLE_TIER_DAY (uid, day)")
    }

    override fun onCreate(db: SQLiteDatabase) {
        createTotals(db)
        createAppTiers(db)
        createBookkeeping(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            createLegacyAppTables(db)
        }
        if (oldVersion < 3) {
            createBookkeeping(db)
        }
        if (oldVersion < 4) {
            migrateToVersion4(db)
        }
    }

    private fun createTotals(db: SQLiteDatabase) {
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

    private fun createAppTiers(db: SQLiteDatabase) {
        // tier_hour (0..5y, per app)
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_TIER_HOUR (
                day   INTEGER NOT NULL,
                uid   INTEGER NOT NULL,
                hours BLOB    NOT NULL,
                PRIMARY KEY (day, uid)
            ) WITHOUT ROWID
            """.trimIndent()
        )

        // tier_day (0..5y, per app, rollup source)
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_TIER_DAY (
                day         INTEGER NOT NULL,
                uid         INTEGER NOT NULL,
                cell_rx     INTEGER NOT NULL DEFAULT 0,
                cell_tx     INTEGER NOT NULL DEFAULT 0,
                wifi_rx     INTEGER NOT NULL DEFAULT 0,
                wifi_tx     INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY (day, uid)
            ) WITHOUT ROWID
            """.trimIndent()
        )

        // tier_week (>5y, per app)
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_TIER_WEEK (
                week_start  INTEGER NOT NULL,
                uid         INTEGER NOT NULL,
                cell_rx     INTEGER NOT NULL DEFAULT 0,
                cell_tx     INTEGER NOT NULL DEFAULT 0,
                wifi_rx     INTEGER NOT NULL DEFAULT 0,
                wifi_tx     INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY (week_start, uid)
            ) WITHOUT ROWID
            """.trimIndent()
        )

        // tier_month (>5y, per app)
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_TIER_MONTH (
                month       INTEGER NOT NULL,
                uid         INTEGER NOT NULL,
                cell_rx     INTEGER NOT NULL DEFAULT 0,
                cell_tx     INTEGER NOT NULL DEFAULT 0,
                wifi_rx     INTEGER NOT NULL DEFAULT 0,
                wifi_tx     INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY (month, uid)
            ) WITHOUT ROWID
            """.trimIndent()
        )

        // tier_year (>5y, per app)
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_TIER_YEAR (
                year        INTEGER NOT NULL,
                uid         INTEGER NOT NULL,
                cell_rx     INTEGER NOT NULL DEFAULT 0,
                cell_tx     INTEGER NOT NULL DEFAULT 0,
                wifi_rx     INTEGER NOT NULL DEFAULT 0,
                wifi_tx     INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY (year, uid)
            ) WITHOUT ROWID
            """.trimIndent()
        )

        // app_uid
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

        // Compatibility views
        db.execSQL("CREATE VIEW IF NOT EXISTS $TABLE_APP_HOUR AS SELECT day, uid, hours FROM $TABLE_TIER_HOUR")
        db.execSQL(
            """
            CREATE VIEW IF NOT EXISTS $TABLE_APP_DAY AS
            SELECT day, uid, cell_rx AS cellular_rx, cell_tx AS cellular_tx, wifi_rx, wifi_tx FROM $TABLE_TIER_DAY
            """.trimIndent()
        )
    }

    private fun createLegacyAppTables(db: SQLiteDatabase) {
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

    private fun createBookkeeping(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_HOUR_COVERAGE (
                day  INTEGER PRIMARY KEY,
                mask INTEGER NOT NULL
            ) WITHOUT ROWID
            """.trimIndent()
        )
        // Single row metadata table: archive_meta
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_ARCHIVE_META (
                id             INTEGER PRIMARY KEY CHECK (id = 1),
                schema_version INTEGER,
                first_day      INTEGER,
                last_rollup    INTEGER,
                horizon_day    INTEGER
            )
            """.trimIndent()
        )
        db.execSQL(
            "INSERT OR IGNORE INTO $TABLE_ARCHIVE_META (id, schema_version, first_day, last_rollup, horizon_day) VALUES (1, $VERSION, NULL, NULL, NULL)"
        )
        // Auxiliary key-value table for flags
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_ARCHIVE_META_KV (
                key   TEXT PRIMARY KEY,
                value INTEGER NOT NULL
            ) WITHOUT ROWID
            """.trimIndent()
        )
    }

    private fun migrateToVersion4(db: SQLiteDatabase) {
        db.beginTransaction()
        try {
            createAppTiers(db)

            // If app_hour is a table (not view), copy to tier_hour and replace with view
            if (isRealTable(db, TABLE_APP_HOUR)) {
                db.execSQL("INSERT OR REPLACE INTO $TABLE_TIER_HOUR (day, uid, hours) SELECT day, uid, hours FROM $TABLE_APP_HOUR")
                db.execSQL("DROP TABLE $TABLE_APP_HOUR")
                db.execSQL("CREATE VIEW IF NOT EXISTS $TABLE_APP_HOUR AS SELECT day, uid, hours FROM $TABLE_TIER_HOUR")
            }

            // If app_day is a table (not view), copy to tier_day and replace with view
            if (isRealTable(db, TABLE_APP_DAY)) {
                db.execSQL("INSERT OR REPLACE INTO $TABLE_TIER_DAY (day, uid, cell_rx, cell_tx, wifi_rx, wifi_tx) SELECT day, uid, cellular_rx, cellular_tx, wifi_rx, wifi_tx FROM $TABLE_APP_DAY")
                db.execSQL("DROP TABLE $TABLE_APP_DAY")
                db.execSQL(
                    """
                    CREATE VIEW IF NOT EXISTS $TABLE_APP_DAY AS
                    SELECT day, uid, cell_rx AS cellular_rx, cell_tx AS cellular_tx, wifi_rx, wifi_tx FROM $TABLE_TIER_DAY
                    """.trimIndent()
                )
            }

            // Migrate old archive_meta table if it was key-value
            if (isRealTable(db, TABLE_ARCHIVE_META) && hasColumn(db, TABLE_ARCHIVE_META, "key")) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS $TABLE_ARCHIVE_META_KV (
                        key   TEXT PRIMARY KEY,
                        value INTEGER NOT NULL
                    ) WITHOUT ROWID
                    """.trimIndent()
                )
                db.execSQL("INSERT OR REPLACE INTO $TABLE_ARCHIVE_META_KV (key, value) SELECT key, value FROM $TABLE_ARCHIVE_META")
                db.execSQL("DROP TABLE $TABLE_ARCHIVE_META")
            }

            createBookkeeping(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun isRealTable(db: SQLiteDatabase, tableName: String): Boolean {
        db.rawQuery("SELECT type FROM sqlite_master WHERE name = ?", arrayOf(tableName)).use { cursor ->
            if (cursor.moveToFirst()) {
                return cursor.getString(0) == "table"
            }
        }
        return false
    }

    private fun hasColumn(db: SQLiteDatabase, tableName: String, columnName: String): Boolean {
        db.rawQuery("PRAGMA table_info($tableName)", null).use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(1)
                if (name == columnName) return true
            }
        }
        return false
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

    /** Deletes every totals row before [day]. Returns rows removed. */
    fun deleteTotalsBefore(day: Long): Int {
        return writableDatabase.delete(TABLE_TOTALS, "day < ?", arrayOf(day.toString()))
    }

    /** Deletes every per-app rolled-up row before [day]. Returns rows removed. */
    fun deleteAppDaysBefore(day: Long): Int {
        return writableDatabase.delete(TABLE_TIER_DAY, "day < ?", arrayOf(day.toString()))
    }

    fun hasTotalsFor(day: Long): Boolean {
        readableDatabase.rawQuery("SELECT 1 FROM $TABLE_TOTALS WHERE day = ? LIMIT 1", arrayOf(day.toString()))
            .use { return it.moveToFirst() }
    }

    // --- per-app hourly tier (tier_hour, 0..5y) ------------------------------

    fun upsertAppHours(day: Long, uid: Int, hours: ByteArray) {
        writableDatabase.insertWithOnConflict(
            TABLE_TIER_HOUR,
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
            TABLE_TIER_HOUR, arrayOf("uid", "hours"), "day BETWEEN ? AND ?",
            arrayOf(fromDay.toString(), toDay.toString()), null, null, "day ASC, uid ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                rows.add(AppHourRow(uid = cursor.getInt(0), hours = cursor.getBlob(1)))
            }
        }
        return rows
    }

    fun readAppHoursForUids(day: Long, uids: Collection<Int>): List<AppHourRow> {
        if (uids.isEmpty()) return emptyList()
        val inClause = uids.joinToString(",") { "?" }
        val args = arrayOf(day.toString()) + uids.map { it.toString() }.toTypedArray()
        val rows = ArrayList<AppHourRow>()
        readableDatabase.query(
            TABLE_TIER_HOUR, arrayOf("uid", "hours"), "day = ? AND uid IN ($inClause)",
            args, null, null, "uid ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                rows.add(AppHourRow(uid = cursor.getInt(0), hours = cursor.getBlob(1)))
            }
        }
        return rows
    }

    fun hasAppHoursFor(day: Long): Boolean {
        readableDatabase.rawQuery("SELECT 1 FROM $TABLE_TIER_HOUR WHERE day = ? LIMIT 1", arrayOf(day.toString()))
            .use { return it.moveToFirst() }
    }

    fun hourMask(day: Long): Long {
        readableDatabase.query(
            TABLE_HOUR_COVERAGE, arrayOf("mask"), "day = ?",
            arrayOf(day.toString()), null, null, null
        ).use { cursor -> return if (cursor.moveToFirst()) cursor.getLong(0) else 0L }
    }

    fun hasHour(day: Long, hour: Int): Boolean =
        hour in 0..23 && (hourMask(day) and (1L shl hour)) != 0L

    /**
     * Atomically replaces the captured app rows for one closed hour and marks that
     * hour complete. Empty [rows] is meaningful: the hour was queried and no app
     * moved data, so catch-up must not keep re-querying it forever.
     */
    fun recordHourSlot(day: Long, hour: Int, rows: List<AppHourRow>) {
        if (hour !in 0..23) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            rows.forEach { row ->
                if (row.hours.isEmpty()) {
                    db.delete(TABLE_TIER_HOUR, "day = ? AND uid = ?", arrayOf(day.toString(), row.uid.toString()))
                } else {
                    db.insertWithOnConflict(
                        TABLE_TIER_HOUR, null,
                        ContentValues().apply {
                            put("day", day)
                            put("uid", row.uid)
                            put("hours", row.hours)
                        },
                        SQLiteDatabase.CONFLICT_REPLACE
                    )
                }
            }
            val mask = hourMask(day) or (1L shl hour)
            db.insertWithOnConflict(
                TABLE_HOUR_COVERAGE, null,
                ContentValues().apply { put("day", day); put("mask", mask) },
                SQLiteDatabase.CONFLICT_REPLACE
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun deleteAppHoursBefore(day: Long) {
        writableDatabase.delete(TABLE_TIER_HOUR, "day < ?", arrayOf(day.toString()))
        writableDatabase.delete(TABLE_HOUR_COVERAGE, "day < ?", arrayOf(day.toString()))
    }

    // --- per-app daily tier (tier_day, 0..5y) --------------------------------

    fun readAppDays(fromDay: Long, toDay: Long): List<AppDayRow> {
        if (toDay < fromDay) return emptyList()
        val rows = ArrayList<AppDayRow>()
        readableDatabase.query(
            TABLE_TIER_DAY,
            arrayOf("day", "uid", "cell_rx", "cell_tx", "wifi_rx", "wifi_tx"),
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

    fun readAppDaysForUids(fromDay: Long, toDay: Long, uids: Collection<Int>): List<AppDayRow> {
        if (toDay < fromDay || uids.isEmpty()) return emptyList()
        val inClause = uids.joinToString(",") { "?" }
        val args = arrayOf(fromDay.toString(), toDay.toString()) + uids.map { it.toString() }.toTypedArray()
        val rows = ArrayList<AppDayRow>()
        readableDatabase.query(
            TABLE_TIER_DAY,
            arrayOf("day", "uid", "cell_rx", "cell_tx", "wifi_rx", "wifi_tx"),
            "day BETWEEN ? AND ? AND uid IN ($inClause)",
            args, null, null, "day ASC, uid ASC"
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
                    TABLE_TIER_DAY, null,
                    ContentValues().apply {
                        put("day", row.day)
                        put("uid", row.uid)
                        put("cell_rx", row.cellularRx)
                        put("cell_tx", row.cellularTx)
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

    fun hasAppDaysFor(day: Long): Boolean {
        readableDatabase.rawQuery(
            "SELECT 1 FROM $TABLE_TIER_DAY WHERE day = ? LIMIT 1",
            arrayOf(day.toString())
        ).use { return it.moveToFirst() }
    }

    /** Days between [fromDay] and [toDay] that still hold unrolled hourly rows. */
    fun appHourDays(fromDay: Long, toDay: Long): List<Long> {
        val days = ArrayList<Long>()
        readableDatabase.rawQuery(
            "SELECT DISTINCT day FROM $TABLE_TIER_HOUR WHERE day BETWEEN ? AND ? ORDER BY day ASC",
            arrayOf(fromDay.toString(), toDay.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) days.add(cursor.getLong(0))
        }
        return days
    }

    // --- per-app weekly tier (tier_week, >5y) --------------------------------

    fun readAppWeeks(fromWeekStart: Long, toWeekStart: Long): List<AppWeekRow> {
        if (toWeekStart < fromWeekStart) return emptyList()
        val rows = ArrayList<AppWeekRow>()
        readableDatabase.query(
            TABLE_TIER_WEEK,
            arrayOf("week_start", "uid", "cell_rx", "cell_tx", "wifi_rx", "wifi_tx"),
            "week_start BETWEEN ? AND ?",
            arrayOf(fromWeekStart.toString(), toWeekStart.toString()), null, null, "week_start ASC, uid ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                rows.add(
                    AppWeekRow(
                        weekStart = cursor.getLong(0),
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

    fun upsertAppWeeks(rows: List<AppWeekRow>) {
        if (rows.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            rows.forEach { row ->
                db.insertWithOnConflict(
                    TABLE_TIER_WEEK, null,
                    ContentValues().apply {
                        put("week_start", row.weekStart)
                        put("uid", row.uid)
                        put("cell_rx", row.cellularRx)
                        put("cell_tx", row.cellularTx)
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

    // --- per-app monthly tier (tier_month, >5y) ------------------------------

    fun readAppMonths(fromMonth: Long, toMonth: Long): List<AppMonthRow> {
        if (toMonth < fromMonth) return emptyList()
        val rows = ArrayList<AppMonthRow>()
        readableDatabase.query(
            TABLE_TIER_MONTH,
            arrayOf("month", "uid", "cell_rx", "cell_tx", "wifi_rx", "wifi_tx"),
            "month BETWEEN ? AND ?",
            arrayOf(fromMonth.toString(), toMonth.toString()), null, null, "month ASC, uid ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                rows.add(
                    AppMonthRow(
                        month = cursor.getLong(0),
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

    fun readAppMonthsForUids(fromMonth: Long, toMonth: Long, uids: Collection<Int>): List<AppMonthRow> {
        if (toMonth < fromMonth || uids.isEmpty()) return emptyList()
        val inClause = uids.joinToString(",") { "?" }
        val args = arrayOf(fromMonth.toString(), toMonth.toString()) + uids.map { it.toString() }.toTypedArray()
        val rows = ArrayList<AppMonthRow>()
        readableDatabase.query(
            TABLE_TIER_MONTH,
            arrayOf("month", "uid", "cell_rx", "cell_tx", "wifi_rx", "wifi_tx"),
            "month BETWEEN ? AND ? AND uid IN ($inClause)",
            args, null, null, "month ASC, uid ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                rows.add(
                    AppMonthRow(
                        month = cursor.getLong(0),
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

    fun upsertAppMonths(rows: List<AppMonthRow>) {
        if (rows.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            rows.forEach { row ->
                db.insertWithOnConflict(
                    TABLE_TIER_MONTH, null,
                    ContentValues().apply {
                        put("month", row.month)
                        put("uid", row.uid)
                        put("cell_rx", row.cellularRx)
                        put("cell_tx", row.cellularTx)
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

    // --- per-app yearly tier (tier_year, >5y) --------------------------------

    fun readAppYears(fromYear: Long, toYear: Long): List<AppYearRow> {
        if (toYear < fromYear) return emptyList()
        val rows = ArrayList<AppYearRow>()
        readableDatabase.query(
            TABLE_TIER_YEAR,
            arrayOf("year", "uid", "cell_rx", "cell_tx", "wifi_rx", "wifi_tx"),
            "year BETWEEN ? AND ?",
            arrayOf(fromYear.toString(), toYear.toString()), null, null, "year ASC, uid ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                rows.add(
                    AppYearRow(
                        year = cursor.getLong(0),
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

    fun upsertAppYears(rows: List<AppYearRow>) {
        if (rows.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            rows.forEach { row ->
                db.insertWithOnConflict(
                    TABLE_TIER_YEAR, null,
                    ContentValues().apply {
                        put("year", row.year)
                        put("uid", row.uid)
                        put("cell_rx", row.cellularRx)
                        put("cell_tx", row.cellularTx)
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

    fun knownApps(): Map<Int, AppIdentity> {
        val map = HashMap<Int, AppIdentity>()
        readableDatabase.query(TABLE_UID, arrayOf("uid", "package", "label"), null, null, null, null, null)
            .use { cursor ->
                while (cursor.moveToNext()) {
                    map[cursor.getInt(0)] = AppIdentity(
                        packageName = cursor.getString(1),
                        label = if (cursor.isNull(2)) null else cursor.getString(2)
                    )
                }
            }
        return map
    }

    // --- recorder bookkeeping & meta -----------------------------------------

    fun readArchiveMeta(): ArchiveMetaInfo? {
        readableDatabase.query(
            TABLE_ARCHIVE_META,
            arrayOf("id", "schema_version", "first_day", "last_rollup", "horizon_day"),
            "id = 1", null, null, null, null
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                return ArchiveMetaInfo(
                    id = cursor.getInt(0),
                    schemaVersion = cursor.getInt(1),
                    firstDay = if (cursor.isNull(2)) null else cursor.getLong(2),
                    lastRollup = if (cursor.isNull(3)) null else cursor.getLong(3),
                    horizonDay = if (cursor.isNull(4)) null else cursor.getLong(4)
                )
            }
        }
        return null
    }

    fun updateArchiveMeta(
        schemaVersion: Int? = null,
        firstDay: Long? = null,
        lastRollup: Long? = null,
        horizonDay: Long? = null
    ) {
        val cv = ContentValues()
        if (schemaVersion != null) cv.put("schema_version", schemaVersion)
        if (firstDay != null) cv.put("first_day", firstDay)
        if (lastRollup != null) cv.put("last_rollup", lastRollup)
        if (horizonDay != null) cv.put("horizon_day", horizonDay)
        if (cv.size() > 0) {
            val updated = writableDatabase.update(TABLE_ARCHIVE_META, cv, "id = 1", null)
            if (updated == 0) {
                cv.put("id", 1)
                writableDatabase.insertWithOnConflict(
                    TABLE_ARCHIVE_META, null, cv, SQLiteDatabase.CONFLICT_REPLACE
                )
            }
        }
    }

    fun meta(key: String): Long? {
        // Direct mapping for known columns in archive_meta
        when (key) {
            "last_rollup", "last_rollup_day" -> {
                readArchiveMeta()?.lastRollup?.let { return it }
            }
            "horizon_day" -> {
                readArchiveMeta()?.horizonDay?.let { return it }
            }
            "first_day" -> {
                readArchiveMeta()?.firstDay?.let { return it }
            }
        }
        // Fallback to archive_meta_kv
        readableDatabase.query(
            TABLE_ARCHIVE_META_KV, arrayOf("value"), "key = ?", arrayOf(key), null, null, null
        ).use { cursor -> return if (cursor.moveToFirst()) cursor.getLong(0) else null }
    }

    fun setMeta(key: String, value: Long) {
        when (key) {
            "last_rollup", "last_rollup_day" -> {
                updateArchiveMeta(lastRollup = value)
            }
            "horizon_day" -> {
                updateArchiveMeta(horizonDay = value)
            }
            "first_day" -> {
                updateArchiveMeta(firstDay = value)
            }
        }
        writableDatabase.insertWithOnConflict(
            TABLE_ARCHIVE_META_KV, null,
            ContentValues().apply { put("key", key); put("value", value) },
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    /** Reclaims WAL space after the once-in-a-while five-year rollup. */
    fun checkpoint() {
        try {
            writableDatabase.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
        } catch (_: Exception) {
        }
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
        private const val VERSION = 4

        // Exact table names per spec
        const val TABLE_TOTALS = "daily_usage"
        const val TABLE_TIER_HOUR = "tier_hour"
        const val TABLE_TIER_DAY = "tier_day"
        const val TABLE_TIER_WEEK = "tier_week"
        const val TABLE_TIER_MONTH = "tier_month"
        const val TABLE_TIER_YEAR = "tier_year"
        const val TABLE_UID = "app_uid"
        const val TABLE_HOUR_COVERAGE = "hour_coverage"
        const val TABLE_ARCHIVE_META = "archive_meta"
        const val TABLE_ARCHIVE_META_KV = "archive_meta_kv"

        // Backward compatibility references for tests and migrations
        const val TABLE_APP_HOUR = "app_hour"
        const val TABLE_APP_DAY = "app_day"

        private val COLUMNS_TOTALS =
            arrayOf("day", "cellular_rx", "cellular_tx", "wifi_rx", "wifi_tx")

        @Volatile
        private var instance: UsageHistoryDb? = null

        fun get(context: Context): UsageHistoryDb =
            instance ?: synchronized(this) {
                instance ?: UsageHistoryDb(context).also { instance = it }
            }

        fun resetInstanceForTest() {
            synchronized(this) {
                instance?.close()
                instance = null
            }
        }
    }
}
