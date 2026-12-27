package com.godbeast.datamonitor.data.history

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteStatement
import android.database.sqlite.SQLiteOpenHelper
import androidx.compose.runtime.Immutable
import com.godbeast.datamonitor.data.history.db.AppDayRow
import com.godbeast.datamonitor.data.history.db.AppHourRow
import com.godbeast.datamonitor.data.history.db.AppIdentity
import com.godbeast.datamonitor.data.history.db.AppMonthRow
import com.godbeast.datamonitor.data.history.db.AppWeekRow
import com.godbeast.datamonitor.data.history.db.AppYearRow
import com.godbeast.datamonitor.data.history.db.ArchiveMetaInfo
import com.godbeast.datamonitor.data.history.db.DayUsage
import com.godbeast.datamonitor.data.history.db.inTransaction
import com.godbeast.datamonitor.data.history.db.queryList
import com.godbeast.datamonitor.data.history.db.upsertBatch

@Immutable
data class ArchiveCoverageSummary(
    val dailyFirstDay: Long?,
    val dailyLastDay: Long?,
    val dailyDaysCount: Int,
    val hourlyFirstDay: Long?,
    val hourlyLastDay: Long?,
    val hourlyDaysCount: Int,
    val lastUpdatedMs: Long? = null,
)

/**
 * Local SQLite archive for usage history across device-total and multi-tier per-app tables.
 */
class UsageHistoryDb private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, NAME, null, VERSION) {

    init {
        setWriteAheadLoggingEnabled(true)
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.enableWriteAheadLogging()
        // The primary connection handles all writes, including WAL checkpoints.
        db.execSQL("PRAGMA synchronous=NORMAL")
    }

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_tier_hour_uid_day ON $TABLE_TIER_HOUR (uid, day)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_tier_day_uid_day ON $TABLE_TIER_DAY (uid, day)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_tier_week_uid_start ON $TABLE_TIER_WEEK (uid, week_start)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_tier_month_uid_month ON $TABLE_TIER_MONTH (uid, month)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_tier_year_uid_year ON $TABLE_TIER_YEAR (uid, year)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_app_uid_package ON $TABLE_UID (package, uid)")
    }

    override fun onCreate(db: SQLiteDatabase) {
        createTotals(db)
        createAppTiers(db)
        createBookkeeping(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) createLegacyAppTables(db)
        if (oldVersion < 3) createBookkeeping(db)
        if (oldVersion < 4) migrateToVersion4(db)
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
            """.trimIndent(),
        )
    }

    private fun createAppTiers(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_TIER_HOUR (
                day   INTEGER NOT NULL,
                uid   INTEGER NOT NULL,
                hours BLOB    NOT NULL,
                PRIMARY KEY (day, uid)
            ) WITHOUT ROWID
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_TIER_DAY (
                day     INTEGER NOT NULL,
                uid     INTEGER NOT NULL,
                cell_rx INTEGER NOT NULL DEFAULT 0,
                cell_tx INTEGER NOT NULL DEFAULT 0,
                wifi_rx INTEGER NOT NULL DEFAULT 0,
                wifi_tx INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY (day, uid)
            ) WITHOUT ROWID
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_TIER_WEEK (
                week_start INTEGER NOT NULL,
                uid        INTEGER NOT NULL,
                cell_rx    INTEGER NOT NULL DEFAULT 0,
                cell_tx    INTEGER NOT NULL DEFAULT 0,
                wifi_rx    INTEGER NOT NULL DEFAULT 0,
                wifi_tx    INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY (week_start, uid)
            ) WITHOUT ROWID
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_TIER_MONTH (
                month   INTEGER NOT NULL,
                uid     INTEGER NOT NULL,
                cell_rx INTEGER NOT NULL DEFAULT 0,
                cell_tx INTEGER NOT NULL DEFAULT 0,
                wifi_rx INTEGER NOT NULL DEFAULT 0,
                wifi_tx INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY (month, uid)
            ) WITHOUT ROWID
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_TIER_YEAR (
                year    INTEGER NOT NULL,
                uid     INTEGER NOT NULL,
                cell_rx INTEGER NOT NULL DEFAULT 0,
                cell_tx INTEGER NOT NULL DEFAULT 0,
                wifi_rx INTEGER NOT NULL DEFAULT 0,
                wifi_tx INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY (year, uid)
            ) WITHOUT ROWID
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_UID (
                uid       INTEGER PRIMARY KEY,
                package   TEXT NOT NULL,
                label     TEXT,
                last_seen INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE VIEW IF NOT EXISTS $TABLE_APP_HOUR AS SELECT day, uid, hours FROM $TABLE_TIER_HOUR")
        db.execSQL(
            """
            CREATE VIEW IF NOT EXISTS $TABLE_APP_DAY AS
            SELECT day, uid, cell_rx AS cellular_rx, cell_tx AS cellular_tx, wifi_rx, wifi_tx FROM $TABLE_TIER_DAY
            """.trimIndent(),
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
            """.trimIndent(),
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
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_UID (
                uid       INTEGER PRIMARY KEY,
                package   TEXT NOT NULL,
                label     TEXT,
                last_seen INTEGER NOT NULL
            )
            """.trimIndent(),
        )
    }

    private fun createBookkeeping(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_HOUR_COVERAGE (
                day  INTEGER PRIMARY KEY,
                mask INTEGER NOT NULL
            ) WITHOUT ROWID
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_ARCHIVE_META (
                id             INTEGER PRIMARY KEY CHECK (id = 1),
                schema_version INTEGER,
                first_day      INTEGER,
                last_rollup    INTEGER,
                horizon_day    INTEGER
            )
            """.trimIndent(),
        )
        db.execSQL(
            "INSERT OR IGNORE INTO $TABLE_ARCHIVE_META (id, schema_version, first_day, last_rollup, horizon_day) VALUES (1, $VERSION, NULL, NULL, NULL)",
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_ARCHIVE_META_KV (
                key   TEXT PRIMARY KEY,
                value INTEGER NOT NULL
            ) WITHOUT ROWID
            """.trimIndent(),
        )
    }

    private fun migrateToVersion4(db: SQLiteDatabase) {
        db.inTransaction {
            createAppTiers(this)

            if (isRealTable(this, TABLE_APP_HOUR)) {
                execSQL("INSERT OR REPLACE INTO $TABLE_TIER_HOUR (day, uid, hours) SELECT day, uid, hours FROM $TABLE_APP_HOUR")
                execSQL("DROP TABLE $TABLE_APP_HOUR")
                execSQL("CREATE VIEW IF NOT EXISTS $TABLE_APP_HOUR AS SELECT day, uid, hours FROM $TABLE_TIER_HOUR")
            }

            if (isRealTable(this, TABLE_APP_DAY)) {
                execSQL("INSERT OR REPLACE INTO $TABLE_TIER_DAY (day, uid, cell_rx, cell_tx, wifi_rx, wifi_tx) SELECT day, uid, cellular_rx, cellular_tx, wifi_rx, wifi_tx FROM $TABLE_APP_DAY")
                execSQL("DROP TABLE $TABLE_APP_DAY")
                execSQL(
                    """
                    CREATE VIEW IF NOT EXISTS $TABLE_APP_DAY AS
                    SELECT day, uid, cell_rx AS cellular_rx, cell_tx AS cellular_tx, wifi_rx, wifi_tx FROM $TABLE_TIER_DAY
                    """.trimIndent(),
                )
            }

            if (isRealTable(this, TABLE_ARCHIVE_META) && hasColumn(this, TABLE_ARCHIVE_META, "key")) {
                execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS $TABLE_ARCHIVE_META_KV (
                        key   TEXT PRIMARY KEY,
                        value INTEGER NOT NULL
                    ) WITHOUT ROWID
                    """.trimIndent(),
                )
                execSQL("INSERT OR REPLACE INTO $TABLE_ARCHIVE_META_KV (key, value) SELECT key, value FROM $TABLE_ARCHIVE_META")
                execSQL("DROP TABLE $TABLE_ARCHIVE_META")
            }

            createBookkeeping(this)
        }
    }

    private fun isRealTable(db: SQLiteDatabase, tableName: String): Boolean {
        db.rawQuery("SELECT type FROM sqlite_master WHERE name = ?", arrayOf(tableName)).use { cursor ->
            if (cursor.moveToFirst()) return cursor.getString(0) == "table"
        }
        return false
    }

    private fun hasColumn(db: SQLiteDatabase, tableName: String, columnName: String): Boolean {
        db.rawQuery("PRAGMA table_info($tableName)", null).use { cursor ->
            while (cursor.moveToNext()) {
                if (cursor.getString(1) == columnName) return true
            }
        }
        return false
    }

    // --- device totals -------------------------------------------------------

    fun upsert(row: DayUsage) {
        writableDatabase.insertWithOnConflict(TABLE_TOTALS, null, totalsValues(row), SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun upsertAll(rows: List<DayUsage>) {
        writableDatabase.upsertBatch(TABLE_TOTALS, rows, ::totalsValues)
    }

    /** Late OS snapshots may omit one transport or an entire day. Keep the
     * original counters in that case, including rows restored during a refresh.
     */
    internal fun mergeCapturedTotals(rows: List<DayUsage>) {
        if (rows.isEmpty()) return
        writableDatabase.inTransaction {
            val previous = read(rows.minOf { it.day }, rows.maxOf { it.day }).associateBy { it.day }
            for (row in rows) {
                val old = previous[row.day]
                if (old == null) {
                    upsert(row)
                } else {
                    val merged = DayUsage(
                        row.day, maxOf(row.cellularRx, old.cellularRx), maxOf(row.cellularTx, old.cellularTx),
                        maxOf(row.wifiRx, old.wifiRx), maxOf(row.wifiTx, old.wifiTx),
                    )
                    if (merged != old) upsert(merged)
                }
            }
        }
    }

    fun read(fromDay: Long, toDay: Long): List<DayUsage> {
        if (toDay < fromDay) return emptyList()
        return readableDatabase.queryList(
            sql = "SELECT day, cellular_rx, cellular_tx, wifi_rx, wifi_tx FROM $TABLE_TOTALS WHERE day BETWEEN ? AND ? ORDER BY day ASC",
            args = arrayOf(fromDay.toString(), toDay.toString()),
        ) { c ->
            DayUsage(c.getLong(0), c.getLong(1), c.getLong(2), c.getLong(3), c.getLong(4))
        }
    }

    /** Count distinguishes missing days from explicitly recorded zeroes. */
    internal fun totalsWithCoverage(fromDay: Long, toDay: Long): Pair<DayUsage, Long>? {
        readableDatabase.rawQuery(
            """SELECT SUM(cellular_rx), SUM(cellular_tx), SUM(wifi_rx), SUM(wifi_tx), COUNT(*)
               FROM $TABLE_TOTALS WHERE day BETWEEN ? AND ?""",
            arrayOf(fromDay.toString(), toDay.toString()),
        ).use { c ->
            if (!c.moveToFirst() || c.isNull(0)) return null
            return DayUsage(fromDay, c.getLong(0), c.getLong(1), c.getLong(2), c.getLong(3)) to c.getLong(4)
        }
    }

    internal fun hourMasks(first: Long, last: Long): Map<Long, Long> = buildMap {
        readableDatabase.rawQuery(
            "SELECT day, mask FROM $TABLE_HOUR_COVERAGE WHERE day BETWEEN ? AND ?",
            arrayOf(first.toString(), last.toString()),
        ).use { c -> while (c.moveToNext()) put(c.getLong(0), c.getLong(1)) }
    }

    internal fun appDays(first: Long, last: Long) = recordedDays(TABLE_TIER_DAY, first, last)
    internal fun totalDays(first: Long, last: Long) = recordedDays(TABLE_TOTALS, first, last)

    private fun recordedDays(table: String, first: Long, last: Long): Set<Long> = buildSet {
        readableDatabase.rawQuery(
            "SELECT DISTINCT day FROM $table WHERE day BETWEEN ? AND ?",
            arrayOf(first.toString(), last.toString()),
        ).use { c -> while (c.moveToNext()) add(c.getLong(0)) }
    }

    /** Stream hourly blobs without materializing a full history or querying each day. */
    internal fun forEachAppHour(
        first: Long,
        last: Long,
        uids: Collection<Int>? = null,
        consume: (day: Long, uid: Int, blob: ByteArray) -> Unit,
    ) {
        if (first > last || uids?.isEmpty() == true) return
        val filter = if (uids == null) "" else " AND uid IN (" + uids.joinToString(",") { "?" } + ")"
        val args = arrayOf(first.toString(), last.toString()) + uids.orEmpty().map { it.toString() }
        readableDatabase.rawQuery(
            "SELECT day, uid, hours FROM $TABLE_TIER_HOUR WHERE day BETWEEN ? AND ?$filter ORDER BY day, uid",
            args,
        ).use { c ->
            while (c.moveToNext()) consume(c.getLong(0), c.getInt(1), c.getBlob(2))
        }
    }

    fun bounds(): Pair<Long, Long>? {
        readableDatabase.rawQuery("SELECT MIN(day), MAX(day) FROM $TABLE_TOTALS", null).use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) return cursor.getLong(0) to cursor.getLong(1)
        }
        return null
    }

    /**
     * Earliest epoch day across all archive tiers that has strictly non-zero traffic (> 0 bytes).
     * Ignores explicit zero-byte placeholder rows written by syncDeviceTotals().
     */
    fun earliestUsageDay(): Long? {
        val db = readableDatabase
        val candidates = ArrayList<Long>(5)

        fun queryMin(sql: String): Long? {
            db.rawQuery(sql, null).use { c ->
                if (c.moveToFirst() && !c.isNull(0)) return c.getLong(0)
            }
            return null
        }

        val minValid = UsageArchive.minimumValidDay()

        queryMin(
            "SELECT MIN(day) FROM $TABLE_TOTALS WHERE day >= $minValid AND (cellular_rx + cellular_tx + wifi_rx + wifi_tx) > 0"
        )?.let { candidates.add(it) }

        queryMin(
            "SELECT MIN(day) FROM $TABLE_TIER_DAY WHERE day >= $minValid AND (cell_rx + cell_tx + wifi_rx + wifi_tx) > 0"
        )?.let { candidates.add(it) }

        earliestNonZeroHourDay(minValid)?.let { candidates.add(it) }

        // Only check rolled-up tiers for >5-year archived data
        val fiveYearCutoff = java.time.LocalDate.now().minusYears(AppUsageArchive.HOURLY_RETENTION_YEARS)
        queryMin(
            "SELECT MIN(week_start) FROM $TABLE_TIER_WEEK WHERE week_start >= $minValid AND week_start < ${fiveYearCutoff.toEpochDay()} AND (cell_rx + cell_tx + wifi_rx + wifi_tx) > 0"
        )?.let { candidates.add(it) }

        val cutoffMonth = (fiveYearCutoff.year * 12 + (fiveYearCutoff.monthValue - 1)).toLong()
        queryMin(
            "SELECT MIN(month) FROM $TABLE_TIER_MONTH WHERE month < $cutoffMonth AND (cell_rx + cell_tx + wifi_rx + wifi_tx) > 0"
        )?.let { m ->
            val year = (m / 12L).toInt()
            val monthOfYear = ((m % 12L).toInt() + 1).coerceIn(1, 12)
            candidates.add(java.time.LocalDate.of(year, monthOfYear, 1).toEpochDay())
        }

        queryMin(
            "SELECT MIN(year) FROM $TABLE_TIER_YEAR WHERE year < ${fiveYearCutoff.year} AND (cell_rx + cell_tx + wifi_rx + wifi_tx) > 0"
        )?.let { y ->
            candidates.add(java.time.LocalDate.of(y.toInt(), 1, 1).toEpochDay())
        }

        return candidates.filter { it >= minValid }.minOrNull()
    }

    /**
     * Earliest epoch day with non-zero traffic for a specific app's UIDs across all tiers.
     */
    fun earliestAppUsageDay(uids: Collection<Int>): Long? {
        if (uids.isEmpty()) return null
        val db = readableDatabase
        val inClause = uids.joinToString(",") { "?" }
        val args = uids.map { it.toString() }.toTypedArray()
        val candidates = ArrayList<Long>(5)
        val minValid = UsageArchive.minimumValidDay()

        fun queryMin(sql: String): Long? {
            db.rawQuery(sql, args).use { c ->
                if (c.moveToFirst() && !c.isNull(0)) return c.getLong(0)
            }
            return null
        }

        queryMin(
            "SELECT MIN(day) FROM $TABLE_TIER_DAY WHERE day >= $minValid AND uid IN ($inClause) AND (cell_rx + cell_tx + wifi_rx + wifi_tx) > 0"
        )?.let { candidates.add(it) }

        earliestNonZeroHourDayForUids(minValid, uids)?.let { candidates.add(it) }

        val fiveYearCutoff = java.time.LocalDate.now().minusYears(AppUsageArchive.HOURLY_RETENTION_YEARS)
        queryMin(
            "SELECT MIN(week_start) FROM $TABLE_TIER_WEEK WHERE uid IN ($inClause) AND week_start >= $minValid AND week_start < ${fiveYearCutoff.toEpochDay()} AND (cell_rx + cell_tx + wifi_rx + wifi_tx) > 0"
        )?.let { candidates.add(it) }

        val cutoffMonth = (fiveYearCutoff.year * 12 + (fiveYearCutoff.monthValue - 1)).toLong()
        queryMin(
            "SELECT MIN(month) FROM $TABLE_TIER_MONTH WHERE uid IN ($inClause) AND month < $cutoffMonth AND (cell_rx + cell_tx + wifi_rx + wifi_tx) > 0"
        )?.let { m ->
            val year = (m / 12L).toInt()
            val monthOfYear = ((m % 12L).toInt() + 1).coerceIn(1, 12)
            candidates.add(java.time.LocalDate.of(year, monthOfYear, 1).toEpochDay())
        }

        queryMin(
            "SELECT MIN(year) FROM $TABLE_TIER_YEAR WHERE uid IN ($inClause) AND year < ${fiveYearCutoff.year} AND (cell_rx + cell_tx + wifi_rx + wifi_tx) > 0"
        )?.let { y ->
            candidates.add(java.time.LocalDate.of(y.toInt(), 1, 1).toEpochDay())
        }

        return candidates.filter { it >= minValid }.minOrNull()
    }

    private fun earliestNonZeroHourDay(minValid: Long): Long? {
        readableDatabase.rawQuery(
            "SELECT day, hours FROM $TABLE_TIER_HOUR WHERE day >= ? AND length(hours) > 0 ORDER BY day ASC",
            arrayOf(minValid.toString()),
        ).use { c ->
            while (c.moveToNext()) {
                val blob = c.getBlob(1) ?: continue
                if (blobHasNonZeroTraffic(blob)) return c.getLong(0)
            }
        }
        return null
    }

    private fun earliestNonZeroHourDayForUids(minValid: Long, uids: Collection<Int>): Long? {
        val inClause = uids.joinToString(",") { "?" }
        val args = arrayOf(minValid.toString()) + uids.map { it.toString() }.toTypedArray()
        readableDatabase.rawQuery(
            "SELECT day, hours FROM $TABLE_TIER_HOUR WHERE day >= ? AND uid IN ($inClause) AND length(hours) > 0 ORDER BY day ASC",
            args,
        ).use { c ->
            while (c.moveToNext()) {
                val blob = c.getBlob(1) ?: continue
                if (blobHasNonZeroTraffic(blob)) return c.getLong(0)
            }
        }
        return null
    }

    private fun blobHasNonZeroTraffic(blob: ByteArray): Boolean {
        for (v in HourBlob.decode(blob).values) {
            if (v[0] > 0L || v[1] > 0L || v[2] > 0L || v[3] > 0L) return true
        }
        return false
    }

    internal fun daysWithHourlyTraffic(first: Long, last: Long): Set<Long> = buildSet {
        forEachAppHour(first, last) { day, _, blob ->
            if (day !in this && blobHasNonZeroTraffic(blob)) add(day)
        }
    }

    fun deleteTotalsBefore(day: Long): Int =
        writableDatabase.inTransaction { delete(TABLE_TOTALS, "day < ?", arrayOf(day.toString())) }

    fun deleteAppDaysBefore(day: Long): Int =
        writableDatabase.inTransaction { delete(TABLE_TIER_DAY, "day < ?", arrayOf(day.toString())) }

    fun hasTotalsFor(day: Long): Boolean = rowExists(TABLE_TOTALS, "day = ?", day)

    // --- per-app hourly tier (tier_hour, 0..5y) ------------------------------

    fun upsertAppHours(day: Long, uid: Int, hours: ByteArray) {
        writableDatabase.insertWithOnConflict(
            TABLE_TIER_HOUR,
            null,
            ContentValues(3).apply {
                put("day", day)
                put("uid", uid)
                put("hours", hours)
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    fun readAppHours(day: Long): List<AppHourRow> = readAppHours(day, day)

    fun readAppHours(fromDay: Long, toDay: Long): List<AppHourRow> {
        if (toDay < fromDay) return emptyList()
        return readableDatabase.queryList(
            sql = "SELECT uid, hours FROM $TABLE_TIER_HOUR WHERE day BETWEEN ? AND ? ORDER BY day ASC, uid ASC",
            args = arrayOf(fromDay.toString(), toDay.toString()),
        ) { c -> AppHourRow(uid = c.getInt(0), hours = c.getBlob(1)) }
    }

    fun readAppHoursForUids(day: Long, uids: Collection<Int>): List<AppHourRow> {
        if (uids.isEmpty()) return emptyList()
        val inClause = uids.joinToString(",") { "?" }
        val args = arrayOf(day.toString()) + uids.map { it.toString() }.toTypedArray()
        return readableDatabase.queryList(
            sql = "SELECT uid, hours FROM $TABLE_TIER_HOUR WHERE day = ? AND uid IN ($inClause) ORDER BY uid ASC",
            args = args,
        ) { c -> AppHourRow(uid = c.getInt(0), hours = c.getBlob(1)) }
    }

    fun hasAppHoursFor(day: Long): Boolean = rowExists(TABLE_TIER_HOUR, "day = ?", day)

    fun hourMask(day: Long): Long {
        readableDatabase.query(
            TABLE_HOUR_COVERAGE, arrayOf("mask"), "day = ?",
            arrayOf(day.toString()), null, null, null,
        ).use { cursor -> return if (cursor.moveToFirst()) cursor.getLong(0) else 0L }
    }

    fun hasHour(day: Long, hour: Int): Boolean =
        hour in 0..23 && (hourMask(day) and (1L shl hour)) != 0L

    /**
     * Atomically replaces the captured app rows for one closed hour and marks that hour complete.
     */
    fun recordHourSlot(day: Long, hour: Int, rows: List<AppHourRow>) {
        if (hour in 0..23) recordDayHours(day, rows, 1L shl hour)
    }

    fun deleteAppHoursBefore(day: Long) {
        writableDatabase.inTransaction {
            delete(TABLE_TIER_HOUR, "day < ?", arrayOf(day.toString()))
            delete(TABLE_HOUR_COVERAGE, "day < ?", arrayOf(day.toString()))
        }
    }

    /** Total per-app hourly bytes currently stored in [TABLE_TIER_HOUR] for [day]. */
    fun dayHourlyTotalBytes(day: Long): Long {
        var sum = 0L
        readAppHours(day).forEach { row ->
            for (v in HourBlob.decode(row.hours).values) {
                sum += v[0] + v[1] + v[2] + v[3]
            }
        }
        return sum
    }

    /** Atomically stores per-UID hourly blobs for [day] and updates [TABLE_HOUR_COVERAGE] in one transaction. */
    fun recordDayHours(day: Long, rows: List<AppHourRow>, coverageMask: Long) {
        writableDatabase.inTransaction {
            compileStatement("INSERT OR REPLACE INTO $TABLE_TIER_HOUR (day, uid, hours) VALUES (?, ?, ?)").use { insert ->
                insert.bindLong(1, day)
                for (row in rows) {
                    if (row.hours.isEmpty()) {
                        delete(TABLE_TIER_HOUR, "day = ? AND uid = ?", arrayOf(day.toString(), row.uid.toString()))
                    } else {
                        insert.bindLong(2, row.uid.toLong())
                        insert.bindBlob(3, row.hours)
                        insert.executeInsert()
                    }
                }
            }
            val mergedMask = hourMask(day) or coverageMask
            insertWithOnConflict(
                TABLE_HOUR_COVERAGE,
                null,
                ContentValues(2).apply { put("day", day); put("mask", mergedMask) },
                SQLiteDatabase.CONFLICT_REPLACE,
            )
        }
    }

    /** Summarizes archived daily & hourly date coverage for diagnostics UI. */
    fun archiveCoverageSummary(): ArchiveCoverageSummary {
        val db = readableDatabase
        val minValid = UsageArchive.minimumValidDay()

        var dailyFirst: Long? = null
        var dailyLast: Long? = null
        var dailyCount = 0
        db.rawQuery(
            "SELECT MIN(day), MAX(day), COUNT(*) FROM $TABLE_TOTALS WHERE day >= ? AND (cellular_rx + cellular_tx + wifi_rx + wifi_tx) > 0",
            arrayOf(minValid.toString()),
        ).use { c ->
            if (c.moveToFirst()) {
                if (!c.isNull(0)) dailyFirst = c.getLong(0)
                if (!c.isNull(1)) dailyLast = c.getLong(1)
                dailyCount = c.getInt(2)
            }
        }

        // Also include tier_day if it extends earlier or fills missing days
        db.rawQuery(
            "SELECT MIN(day), MAX(day), COUNT(DISTINCT day) FROM $TABLE_TIER_DAY WHERE day >= ? AND (cell_rx + cell_tx + wifi_rx + wifi_tx) > 0",
            arrayOf(minValid.toString()),
        ).use { c ->
            if (c.moveToFirst()) {
                val appMin = if (c.isNull(0)) null else c.getLong(0)
                val appMax = if (c.isNull(1)) null else c.getLong(1)
                val appCnt = c.getInt(2)
                val currentFirst = dailyFirst
                val currentLast = dailyLast
                if (appMin != null && (currentFirst == null || appMin < currentFirst)) dailyFirst = appMin
                if (appMax != null && (currentLast == null || appMax > currentLast)) dailyLast = appMax
                if (appCnt > dailyCount) dailyCount = appCnt
            }
        }

        var hourlyFirst: Long? = null
        var hourlyLast: Long? = null
        var hourlyCount = 0
        db.rawQuery(
            "SELECT MIN(day), MAX(day), COUNT(DISTINCT day) FROM $TABLE_TIER_HOUR WHERE day >= ? AND length(hours) > 0",
            arrayOf(minValid.toString()),
        ).use { c ->
            if (c.moveToFirst()) {
                if (!c.isNull(0)) hourlyFirst = c.getLong(0)
                if (!c.isNull(1)) hourlyLast = c.getLong(1)
                hourlyCount = c.getInt(2)
            }
        }

        return ArchiveCoverageSummary(
            dailyFirstDay = dailyFirst,
            dailyLastDay = dailyLast,
            dailyDaysCount = dailyCount,
            hourlyFirstDay = hourlyFirst,
            hourlyLastDay = hourlyLast,
            hourlyDaysCount = hourlyCount,
            lastUpdatedMs = meta(META_LAST_DB_SYNC_MS),
        )
    }

    // --- per-app daily tier (tier_day, 0..5y) --------------------------------

    fun readAppDays(fromDay: Long, toDay: Long): List<AppDayRow> {
        if (toDay < fromDay) return emptyList()
        return readableDatabase.queryList(
            sql = "SELECT day, uid, cell_rx, cell_tx, wifi_rx, wifi_tx FROM $TABLE_TIER_DAY WHERE day BETWEEN ? AND ? ORDER BY day ASC, uid ASC",
            args = arrayOf(fromDay.toString(), toDay.toString()),
        ) { c -> AppDayRow(c.getLong(0), c.getInt(1), c.getLong(2), c.getLong(3), c.getLong(4), c.getLong(5)) }
    }

    fun readAppDaysForUids(fromDay: Long, toDay: Long, uids: Collection<Int>): List<AppDayRow> {
        if (toDay < fromDay || uids.isEmpty()) return emptyList()
        val inClause = uids.joinToString(",") { "?" }
        val args = arrayOf(fromDay.toString(), toDay.toString()) + uids.map { it.toString() }.toTypedArray()
        return readableDatabase.queryList(
            sql = "SELECT day, uid, cell_rx, cell_tx, wifi_rx, wifi_tx FROM $TABLE_TIER_DAY WHERE day BETWEEN ? AND ? AND uid IN ($inClause) ORDER BY day ASC, uid ASC",
            args = args,
        ) { c -> AppDayRow(c.getLong(0), c.getInt(1), c.getLong(2), c.getLong(3), c.getLong(4), c.getLong(5)) }
    }

    fun upsertAppDays(rows: List<AppDayRow>) {
        writableDatabase.upsertTier(TABLE_TIER_DAY, "day", rows) { r ->
            bindTier(r.day, r.uid, r.cellularRx, r.cellularTx, r.wifiRx, r.wifiTx)
        }
    }

    fun hasAppDaysFor(day: Long): Boolean = rowExists(TABLE_TIER_DAY, "day = ?", day)

    fun appHourDays(fromDay: Long, toDay: Long): List<Long> =
        readableDatabase.queryList(
            sql = "SELECT DISTINCT day FROM $TABLE_TIER_HOUR WHERE day BETWEEN ? AND ? ORDER BY day ASC",
            args = arrayOf(fromDay.toString(), toDay.toString()),
        ) { c -> c.getLong(0) }

    // --- per-app weekly tier (tier_week, >5y) --------------------------------

    fun readAppWeeks(fromWeekStart: Long, toWeekStart: Long): List<AppWeekRow> {
        if (toWeekStart < fromWeekStart) return emptyList()
        return readableDatabase.queryList(
            sql = "SELECT week_start, uid, cell_rx, cell_tx, wifi_rx, wifi_tx FROM $TABLE_TIER_WEEK WHERE week_start BETWEEN ? AND ? ORDER BY week_start ASC, uid ASC",
            args = arrayOf(fromWeekStart.toString(), toWeekStart.toString()),
        ) { c -> AppWeekRow(c.getLong(0), c.getInt(1), c.getLong(2), c.getLong(3), c.getLong(4), c.getLong(5)) }
    }

    fun upsertAppWeeks(rows: List<AppWeekRow>) {
        writableDatabase.upsertTier(TABLE_TIER_WEEK, "week_start", rows) { r ->
            bindTier(r.weekStart, r.uid, r.cellularRx, r.cellularTx, r.wifiRx, r.wifiTx)
        }
    }

    // --- per-app monthly tier (tier_month, >5y) ------------------------------

    fun readAppMonths(fromMonth: Long, toMonth: Long): List<AppMonthRow> {
        if (toMonth < fromMonth) return emptyList()
        return readableDatabase.queryList(
            sql = "SELECT month, uid, cell_rx, cell_tx, wifi_rx, wifi_tx FROM $TABLE_TIER_MONTH WHERE month BETWEEN ? AND ? ORDER BY month ASC, uid ASC",
            args = arrayOf(fromMonth.toString(), toMonth.toString()),
        ) { c -> AppMonthRow(c.getLong(0), c.getInt(1), c.getLong(2), c.getLong(3), c.getLong(4), c.getLong(5)) }
    }

    fun readAppMonthsForUids(fromMonth: Long, toMonth: Long, uids: Collection<Int>): List<AppMonthRow> {
        if (toMonth < fromMonth || uids.isEmpty()) return emptyList()
        val inClause = uids.joinToString(",") { "?" }
        val args = arrayOf(fromMonth.toString(), toMonth.toString()) + uids.map { it.toString() }.toTypedArray()
        return readableDatabase.queryList(
            sql = "SELECT month, uid, cell_rx, cell_tx, wifi_rx, wifi_tx FROM $TABLE_TIER_MONTH WHERE month BETWEEN ? AND ? AND uid IN ($inClause) ORDER BY month ASC, uid ASC",
            args = args,
        ) { c -> AppMonthRow(c.getLong(0), c.getInt(1), c.getLong(2), c.getLong(3), c.getLong(4), c.getLong(5)) }
    }

    fun upsertAppMonths(rows: List<AppMonthRow>) {
        writableDatabase.upsertTier(TABLE_TIER_MONTH, "month", rows) { r ->
            bindTier(r.month, r.uid, r.cellularRx, r.cellularTx, r.wifiRx, r.wifiTx)
        }
    }

    // --- per-app yearly tier (tier_year, >5y) --------------------------------

    fun readAppYears(fromYear: Long, toYear: Long): List<AppYearRow> {
        if (toYear < fromYear) return emptyList()
        return readableDatabase.queryList(
            sql = "SELECT year, uid, cell_rx, cell_tx, wifi_rx, wifi_tx FROM $TABLE_TIER_YEAR WHERE year BETWEEN ? AND ? ORDER BY year ASC, uid ASC",
            args = arrayOf(fromYear.toString(), toYear.toString()),
        ) { c -> AppYearRow(c.getLong(0), c.getInt(1), c.getLong(2), c.getLong(3), c.getLong(4), c.getLong(5)) }
    }

    fun upsertAppYears(rows: List<AppYearRow>) {
        writableDatabase.upsertTier(TABLE_TIER_YEAR, "year", rows) { r ->
            bindTier(r.year, r.uid, r.cellularRx, r.cellularTx, r.wifiRx, r.wifiTx)
        }
    }

    // --- uid → app labels ----------------------------------------------------

    fun rememberUid(uid: Int, packageName: String, label: String?, now: Long) {
        writableDatabase.insertWithOnConflict(
            TABLE_UID,
            null,
            ContentValues(4).apply {
                put("uid", uid)
                put("package", packageName)
                put("label", label)
                put("last_seen", now)
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    internal fun uidsForPackage(packageName: String): List<Int> =
        readableDatabase.queryList("SELECT uid FROM $TABLE_UID WHERE package = ?", arrayOf(packageName)) {
            it.getInt(0)
        }

    fun knownUids(): Map<Int, String> =
        readableDatabase.queryList("SELECT uid, package FROM $TABLE_UID") { c ->
            c.getInt(0) to c.getString(1)
        }.toMap()

    fun knownApps(): Map<Int, AppIdentity> =
        readableDatabase.queryList("SELECT uid, package, label FROM $TABLE_UID") { c ->
            c.getInt(0) to AppIdentity(c.getString(1), if (c.isNull(2)) null else c.getString(2))
        }.toMap()

    // --- recorder bookkeeping & meta -----------------------------------------

    fun readArchiveMeta(): ArchiveMetaInfo? {
        readableDatabase.query(
            TABLE_ARCHIVE_META,
            arrayOf("id", "schema_version", "first_day", "last_rollup", "horizon_day"),
            "id = 1", null, null, null, null,
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                return ArchiveMetaInfo(
                    id = cursor.getInt(0),
                    schemaVersion = cursor.getInt(1),
                    firstDay = if (cursor.isNull(2)) null else cursor.getLong(2),
                    lastRollup = if (cursor.isNull(3)) null else cursor.getLong(3),
                    horizonDay = if (cursor.isNull(4)) null else cursor.getLong(4),
                )
            }
        }
        return null
    }

    fun updateArchiveMeta(
        schemaVersion: Int? = null,
        firstDay: Long? = null,
        lastRollup: Long? = null,
        horizonDay: Long? = null,
    ) {
        val cv = ContentValues()
        if (schemaVersion != null) cv.put("schema_version", schemaVersion)
        if (firstDay != null) cv.put("first_day", firstDay)
        if (lastRollup != null) cv.put("last_rollup", lastRollup)
        if (horizonDay != null) cv.put("horizon_day", horizonDay)
        if (cv.size() > 0) writableDatabase.inTransaction {
            if (update(TABLE_ARCHIVE_META, cv, "id = 1", null) == 0) {
                cv.put("id", 1)
                insertWithOnConflict(TABLE_ARCHIVE_META, null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
        }
    }

    fun meta(key: String): Long? {
        when (key) {
            "last_rollup", "last_rollup_day" -> readArchiveMeta()?.lastRollup?.let { return it }
            "horizon_day" -> readArchiveMeta()?.horizonDay?.let { return it }
            "first_day" -> readArchiveMeta()?.firstDay?.let { return it }
        }
        readableDatabase.query(
            TABLE_ARCHIVE_META_KV, arrayOf("value"), "key = ?", arrayOf(key), null, null, null,
        ).use { cursor -> return if (cursor.moveToFirst()) cursor.getLong(0) else null }
    }

    fun setMeta(key: String, value: Long) {
        when (key) {
            "last_rollup", "last_rollup_day" -> updateArchiveMeta(lastRollup = value)
            "horizon_day" -> updateArchiveMeta(horizonDay = value)
            "first_day" -> updateArchiveMeta(firstDay = value)
        }
        writableDatabase.insertWithOnConflict(
            TABLE_ARCHIVE_META_KV,
            null,
            ContentValues(2).apply { put("key", key); put("value", value) },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    fun checkpoint() {
        try {
            checkpointForBackup()
        } catch (_: RuntimeException) {
            // Periodic checkpoints can be retried. Exports check the result directly.
        }
    }

    internal fun checkpointForBackup(): Boolean =
        writableDatabase.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { cursor ->
            // A busy checkpoint leaves committed rows in the WAL, outside the backup file.
            cursor.moveToFirst() && cursor.getInt(0) == 0
        }

    private fun rowExists(table: String, where: String, key: Long): Boolean {
        readableDatabase.rawQuery("SELECT 1 FROM $table WHERE $where LIMIT 1", arrayOf(key.toString()))
            .use { return it.moveToFirst() }
    }

    private fun totalsValues(row: DayUsage) = ContentValues(5).apply {
        put("day", row.day)
        put("cellular_rx", row.cellularRx)
        put("cellular_tx", row.cellularTx)
        put("wifi_rx", row.wifiRx)
        put("wifi_tx", row.wifiTx)
    }

    // Each batch shares a single statement. Every parameter is rebound for each row.
    private inline fun <T> SQLiteDatabase.upsertTier(
        table: String, key: String, rows: List<T>, bind: SQLiteStatement.(T) -> Unit,
    ) {
        if (rows.isEmpty()) return
        inTransaction {
            compileStatement(
                "INSERT OR REPLACE INTO $table ($key, uid, cell_rx, cell_tx, wifi_rx, wifi_tx) VALUES (?, ?, ?, ?, ?, ?)"
            ).use { insert ->
                for (row in rows) {
                    insert.bind(row)
                    insert.executeInsert()
                }
            }
        }
    }

    private fun SQLiteStatement.bindTier(
        key: Long, uid: Int, cellRx: Long, cellTx: Long, wifiRx: Long, wifiTx: Long,
    ) {
        bindLong(1, key)
        bindLong(2, uid.toLong())
        bindLong(3, cellRx)
        bindLong(4, cellTx)
        bindLong(5, wifiRx)
        bindLong(6, wifiTx)
    }

    companion object {
        private const val NAME = "usage_history.db"
        private const val VERSION = 4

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

        const val TABLE_APP_HOUR = "app_hour"
        const val TABLE_APP_DAY = "app_day"
        const val META_LAST_DB_SYNC_MS = "last_db_sync_ms"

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
