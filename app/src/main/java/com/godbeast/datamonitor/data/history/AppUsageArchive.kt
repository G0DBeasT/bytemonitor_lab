package com.godbeast.datamonitor.data.history

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.NetworkCapabilities
import android.util.Log
import com.godbeast.datamonitor.data.UserPreferencesRepository
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import kotlinx.coroutines.flow.first

/** One app's share of a window, ready for the app list under the chart. */
data class AppUsageSlice(
    val uid: Int,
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
 * Packs one app's whole day into a single BLOB: a stream of
 * `hour, cellularRx, cellularTx, wifiRx, wifiTx` with the four counters written as
 * variable-length integers.
 *
 * A row per (day, hour, uid) costs ~27 bytes; packing costs ~14 bytes per hour that
 * actually moved data, and an hour that moved nothing costs nothing at all. That
 * difference is what makes five years of hourly per-app history affordable instead
 * of 20 MB.
 */
internal object HourBlob {

    /** hour → [cellularRx, cellularTx, wifiRx, wifiTx] */
    fun decode(blob: ByteArray): MutableMap<Int, LongArray> {
        val out = HashMap<Int, LongArray>()
        val pos = intArrayOf(0)
        while (pos[0] < blob.size) {
            val hour = blob[pos[0]++].toInt() and 0xFF
            if (hour > 23) break
            out[hour] = longArrayOf(
                readVarint(blob, pos),
                readVarint(blob, pos),
                readVarint(blob, pos),
                readVarint(blob, pos)
            )
        }
        return out
    }

    fun encode(hours: Map<Int, LongArray>): ByteArray {
        val out = ByteArrayOutputStream(hours.size * 14)
        hours.keys.sorted().forEach { hour ->
            val v = hours.getValue(hour)
            out.write(hour)
            writeVarint(out, v.getOrElse(0) { 0 })
            writeVarint(out, v.getOrElse(1) { 0 })
            writeVarint(out, v.getOrElse(2) { 0 })
            writeVarint(out, v.getOrElse(3) { 0 })
        }
        return out.toByteArray()
    }

    private fun writeVarint(out: ByteArrayOutputStream, value: Long) {
        var v = if (value < 0) 0 else value
        while (v >= 0x80) {
            out.write(((v and 0x7F) or 0x80).toInt())
            v = v ushr 7
        }
        out.write(v.toInt())
    }

    private fun readVarint(blob: ByteArray, pos: IntArray): Long {
        var result = 0L
        var shift = 0
        while (pos[0] < blob.size) {
            val b = blob[pos[0]++].toInt() and 0xFF
            result = result or ((b and 0x7F).toLong() shl shift)
            if (b and 0x80 == 0) break
            shift += 7
        }
        return result
    }
}

/**
 * Records per-app usage hour by hour and answers the app list for a tapped bar.
 *
 * The OS keeps hour-level per-app detail for only a few hours, so unlike device
 * totals this cannot be backfilled later — it is a recorder, not an index. Days
 * captured before the recorder ran will have no hourly detail; they fall back to the
 * daily per-app tier instead.
 *
 * Tiers: hourly for [HOURLY_RETENTION_YEARS], then per-app daily ([rollup] folds one
 * into the other), and device totals forever in [UsageArchive].
 */
object AppUsageArchive {

    private const val HOUR_MS = 60L * 60L * 1000L

    /** NetworkStats.Bucket.UID_ALL: the aggregate row, not an actual app. */
    private const val UID_ALL = -1

    /** Hours re-recorded at startup, covering a kill or a reboot. */
    private const val CATCH_UP_HOURS = 6

    /** How long hour-by-hour detail is kept before it rolls up into daily rows. */
    private const val HOURLY_RETENTION_YEARS = 5L

    /** The service polls every second; recomputing a day slot that often is waste. */
    private const val TICK_CHECK_INTERVAL_MS = 15_000L

    @Volatile private var lastTickCheck = 0L
    @Volatile private var lastSlotKey = Long.MIN_VALUE
    @Volatile private var caughtUp = false
    @Volatile private var rolledUp = false

    // --- recording -----------------------------------------------------------

    /**
     * Cheap hook for the service's poll loop: it only touches the database when the
     * clock has crossed an hour boundary.
     */
    suspend fun onTick(context: Context, resetHour: Int, resetMinute: Int) {
        val now = System.currentTimeMillis()
        if (now - lastTickCheck < TICK_CHECK_INTERVAL_MS) return
        lastTickCheck = now

        val slot = hourSlot(now, resetHour, resetMinute)
        val key = slot.first.toEpochDay() * 24 + slot.second
        if (key == lastSlotKey) return
        lastSlotKey = key

        // The hour that just closed belongs to the slot before this one.
        val closed = previousSlot(slot, resetHour, resetMinute)
        recordSlot(context, closed.first, closed.second, resetHour, resetMinute)
    }

    /** Records the last few closed hours, so a kill or reboot leaves no hole. */
    suspend fun catchUp(context: Context) {
        if (caughtUp) return
        caughtUp = true
        try {
            val repository = UserPreferencesRepository(context)
            val resetHour = repository.resetTimeHour.first()
            val resetMinute = repository.resetTimeMinute.first()

            var slot = hourSlot(System.currentTimeMillis(), resetHour, resetMinute)
            repeat(CATCH_UP_HOURS) {
                slot = previousSlot(slot, resetHour, resetMinute)
                recordSlot(context, slot.first, slot.second, resetHour, resetMinute)
            }
        } catch (e: Exception) {
            Log.w("AppUsageArchive", "catchUp failed", e)
        }
    }

    private fun recordSlot(context: Context, day: LocalDate, hour: Int, resetHour: Int, resetMinute: Int) {
        if (hour !in 0..23) return
        try {
            val start = UsageArchive.dayStart(day, resetHour, resetMinute) + hour * HOUR_MS
            val end = start + HOUR_MS - 1
            if (end > System.currentTimeMillis()) return

            val perUid = collectPerUid(context, start, end) ?: return
            if (perUid.isEmpty()) return

            val db = UsageHistoryDb.get(context)
            val epochDay = day.toEpochDay()
            val existing = db.readAppHours(epochDay).associateBy { it.uid }
            val now = System.currentTimeMillis()

            perUid.forEach { (uid, split) ->
                val hours = existing[uid]?.let { HourBlob.decode(it.hours) } ?: HashMap()
                hours[hour] = split
                db.upsertAppHours(epochDay, uid, HourBlob.encode(hours))
                rememberUid(context, db, uid, now)
            }
        } catch (e: Exception) {
            // One bad write must not take the recorder - or the service - down.
            Log.w("AppUsageArchive", "recordSlot failed", e)
        }
    }

    /**
     * Day-granular per-app record for a day whose hours were never captured — the
     * backfill path. Cheap: it rides on the same two queries the totals backfill
     * already makes for the day.
     */
    fun recordDay(context: Context, day: LocalDate, resetHour: Int, resetMinute: Int) {
        try {
            val start = UsageArchive.dayStart(day, resetHour, resetMinute)
            val end = UsageArchive.dayStart(day.plusDays(1), resetHour, resetMinute) - 1
            if (end <= start || start > System.currentTimeMillis()) return

            val perUid = collectPerUid(context, start, end) ?: return
            if (perUid.isEmpty()) return

            val db = UsageHistoryDb.get(context)
            val epochDay = day.toEpochDay()
            db.upsertAppDays(
                perUid.map { (uid, v) -> AppDayRow(epochDay, uid, v[0], v[1], v[2], v[3]) }
            )
            val now = System.currentTimeMillis()
            perUid.keys.forEach { rememberUid(context, db, it, now) }
        } catch (e: Exception) {
            Log.w("AppUsageArchive", "recordDay failed", e)
        }
    }

    /** Labels are captured as the data is captured: a uid is recycled by Android. */
    private fun rememberUid(context: Context, db: UsageHistoryDb, uid: Int, now: Long) {
        try {
            val packageName = context.packageManager.getNameForUid(uid) ?: return
            db.rememberUid(uid, packageName, null, now)
        } catch (_: Exception) {
        }
    }

    /** uid → [cellularRx, cellularTx, wifiRx, wifiTx] for the window, or null if empty. */
    private fun collectPerUid(context: Context, start: Long, end: Long): Map<Int, LongArray>? {
        val manager = context.getSystemService(NetworkStatsManager::class.java) ?: return null
        val result = HashMap<Int, LongArray>()

        fun collect(transportType: Int, slot: Int) {
            try {
                val stats = manager.querySummary(transportType, null, start, end)
                val bucket = NetworkStats.Bucket()
                while (stats.hasNextBucket()) {
                    stats.getNextBucket(bucket)
                    if (bucket.uid == UID_ALL) continue
                    val entry = result.getOrPut(bucket.uid) { LongArray(4) }
                    entry[slot * 2] += bucket.rxBytes
                    entry[slot * 2 + 1] += bucket.txBytes
                }
                stats.close()
            } catch (_: Exception) {
            }
        }

        collect(NetworkCapabilities.TRANSPORT_CELLULAR, 0)
        collect(NetworkCapabilities.TRANSPORT_WIFI, 1)
        return result
    }

    // --- rolling up ----------------------------------------------------------

    /**
     * Folds hourly rows older than [HOURLY_RETENTION_YEARS] into per-app daily rows.
     * Day-level history survives this; only the hour dimension is dropped.
     */
    suspend fun rollup(context: Context, force: Boolean = false) {
        if (rolledUp && !force) return
        rolledUp = true
        try {
            val db = UsageHistoryDb.get(context)
            val oldest = db.bounds()?.first ?: return
            val cutoff = LocalDate.now().minusYears(HOURLY_RETENTION_YEARS).toEpochDay()
            if (oldest >= cutoff) return

            db.appHourDays(oldest, cutoff - 1).forEach { day ->
                val totals = HashMap<Int, LongArray>()
                db.readAppHours(day).forEach { row ->
                    val acc = totals.getOrPut(row.uid) { LongArray(4) }
                    for (v in HourBlob.decode(row.hours).values) {
                        acc[0] += v[0]
                        acc[1] += v[1]
                        acc[2] += v[2]
                        acc[3] += v[3]
                    }
                }
                db.upsertAppDays(
                    totals.map { (uid, v) ->
                        AppDayRow(day, uid, v[0], v[1], v[2], v[3])
                    }
                )
            }
            db.deleteAppHoursBefore(cutoff)
        } catch (e: Exception) {
            Log.w("AppUsageArchive", "rollup failed", e)
        }
    }

    // --- reading -------------------------------------------------------------

    /**
     * Per-app usage for the window behind a tapped bar, or null when the archive
     * cannot answer it and the caller should query the OS instead.
     *
     * A window inside a single hour is the common case: one decoded BLOB per app that
     * was active that day.
     */
    fun appsForWindow(
        context: Context,
        startMillis: Long,
        endMillis: Long,
        resetHour: Int,
        resetMinute: Int,
        limit: Int = 10
    ): List<AppUsageSlice>? {
        if (endMillis <= startMillis) return null

        val today = UsageArchive.usageDayOf(System.currentTimeMillis(), resetHour, resetMinute)
        val first = UsageArchive.usageDayOf(startMillis, resetHour, resetMinute)
        val last = UsageArchive.usageDayOf(endMillis, resetHour, resetMinute)
        if (!last.isBefore(today)) return null

        val db = UsageHistoryDb.get(context)
        val bounds = db.bounds() ?: return null
        if (first.toEpochDay() < bounds.first || last.toEpochDay() > bounds.second) return null

        val onlyHour = singleHourIndex(startMillis, endMillis, first, resetHour, resetMinute)

        val acc = HashMap<Int, LongArray>()
        db.readAppHours(first.toEpochDay(), last.toEpochDay()).forEach { row ->
            val entry = acc.getOrPut(row.uid) { LongArray(4) }
            for ((hour, v) in HourBlob.decode(row.hours)) {
                if (onlyHour != null && hour != onlyHour) continue
                entry[0] += v[0]
                entry[1] += v[1]
                entry[2] += v[2]
                entry[3] += v[3]
            }
        }
        // Older days live in the rolled-up tier; its day-level rows are all that
        // survived the rollup, so they answer a whole-day window and nothing finer.
        if (onlyHour == null) {
            val hourlyDays = db.appHourDays(first.toEpochDay(), last.toEpochDay()).toHashSet()
            db.readAppDays(first.toEpochDay(), last.toEpochDay()).forEach { row ->
                // A day can hold rows in both tiers once a backfill has run; count it
                // from the hourly tier only, or it would be added twice.
                if (row.day in hourlyDays) return@forEach
                val entry = acc.getOrPut(row.uid) { LongArray(4) }
                entry[0] += row.cellularRx
                entry[1] += row.cellularTx
                entry[2] += row.wifiRx
                entry[3] += row.wifiTx
            }
        }

        if (acc.isEmpty()) return null
        return acc.entries
            .map { (uid, v) -> AppUsageSlice(uid, v[0], v[1], v[2], v[3]) }
            .sortedByDescending { it.total }
            .take(limit)
    }

    /** The hour index if the window is exactly one hour slot, else null. */
    private fun singleHourIndex(
        startMillis: Long,
        endMillis: Long,
        day: LocalDate,
        resetHour: Int,
        resetMinute: Int
    ): Int? {
        val dayStart = UsageArchive.dayStart(day, resetHour, resetMinute)
        val offset = startMillis - dayStart
        if (offset < 0 || offset % HOUR_MS != 0L) return null
        val hour = (offset / HOUR_MS).toInt()
        if (hour !in 0..23) return null
        val slotEnd = dayStart + (hour + 1) * HOUR_MS - 1
        return if (endMillis >= slotEnd) hour else null
    }

    /** uid → package as recorded when the data was captured. */
    fun knownPackages(context: Context): Map<Int, String> =
        UsageHistoryDb.get(context).knownUids()

    // --- day boundaries ------------------------------------------------------

    /** The usage day and hour index containing [millis]. */
    private fun hourSlot(millis: Long, resetHour: Int, resetMinute: Int): Pair<LocalDate, Int> {
        val day = UsageArchive.usageDayOf(millis, resetHour, resetMinute)
        val dayStart = UsageArchive.dayStart(day, resetHour, resetMinute)
        val hour = ((millis - dayStart) / HOUR_MS).toInt().coerceIn(0, 23)
        return day to hour
    }

    private fun previousSlot(
        slot: Pair<LocalDate, Int>,
        resetHour: Int,
        resetMinute: Int
    ): Pair<LocalDate, Int> {
        val (day, hour) = slot
        return if (hour > 0) {
            day to hour - 1
        } else {
            // Last hour of the day before, sitting just before this day's boundary.
            val before = UsageArchive.dayStart(day, resetHour, resetMinute) - 1
            UsageArchive.usageDayOf(before, resetHour, resetMinute) to 23
        }
    }
}
