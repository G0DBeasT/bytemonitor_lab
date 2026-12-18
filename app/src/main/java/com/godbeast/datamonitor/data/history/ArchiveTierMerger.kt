package com.godbeast.datamonitor.data.history

import com.godbeast.datamonitor.data.history.db.AppDayRow
import com.godbeast.datamonitor.data.history.db.AppMonthRow
import com.godbeast.datamonitor.data.history.db.AppWeekRow
import com.godbeast.datamonitor.data.history.db.AppYearRow
import com.godbeast.datamonitor.data.history.db.inTransaction
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

internal object ArchiveTierMerger {
    /** Folds a set of days into weekly, monthly, and yearly aggregates. */
    fun foldDaysIntoTiers(db: UsageHistoryDb, days: Collection<Long>) {
        if (days.isEmpty()) return
        val minDay = days.minOrNull() ?: return
        val maxDay = days.maxOrNull() ?: return
        val selected = days.toHashSet()
        val rows = db.readAppDays(minDay, maxDay).filter { it.day in selected }
        db.writableDatabase.inTransaction { foldRows(db, rows) }
    }

    fun foldRows(db: UsageHistoryDb, rows: List<AppDayRow>) {
        if (rows.isEmpty()) return

        val dates = HashMap<Long, LocalDate>()
        // Fold into tier_week
        val byWeek = rows.groupBy { row ->
            val date = dates.getOrPut(row.day) { LocalDate.ofEpochDay(row.day) }
            date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toEpochDay() to row.uid
        }
        val weekRows = byWeek.map { (key, list) ->
            AppWeekRow(
                weekStart = key.first,
                uid = key.second,
                cellularRx = list.sumOf { it.cellularRx },
                cellularTx = list.sumOf { it.cellularTx },
                wifiRx = list.sumOf { it.wifiRx },
                wifiTx = list.sumOf { it.wifiTx }
            )
        }
        db.upsertAppWeeks(weekRows)

        // Fold into tier_month
        val byMonth = rows.groupBy { row ->
            val date = dates.getOrPut(row.day) { LocalDate.ofEpochDay(row.day) }
            (date.year * 12 + (date.monthValue - 1)).toLong() to row.uid
        }
        val monthRows = byMonth.map { (key, list) ->
            AppMonthRow(
                month = key.first,
                uid = key.second,
                cellularRx = list.sumOf { it.cellularRx },
                cellularTx = list.sumOf { it.cellularTx },
                wifiRx = list.sumOf { it.wifiRx },
                wifiTx = list.sumOf { it.wifiTx }
            )
        }
        db.upsertAppMonths(monthRows)

        // Fold into tier_year
        val byYear = rows.groupBy { row ->
            val date = dates.getOrPut(row.day) { LocalDate.ofEpochDay(row.day) }
            date.year.toLong() to row.uid
        }
        val yearRows = byYear.map { (key, list) ->
            AppYearRow(
                year = key.first,
                uid = key.second,
                cellularRx = list.sumOf { it.cellularRx },
                cellularTx = list.sumOf { it.cellularTx },
                wifiRx = list.sumOf { it.wifiRx },
                wifiTx = list.sumOf { it.wifiTx }
            )
        }
        db.upsertAppYears(yearRows)
    }

    fun rollUpHours(db: UsageHistoryDb, cutoff: Long) {
        val batch = ArrayList<AppDayRow>(256)
        db.forEachAppHour(Long.MIN_VALUE, cutoff - 1) { day, uid, blob ->
            val totals = LongArray(4)
            for (values in HourBlob.decode(blob).values) {
                for (i in totals.indices) totals[i] += values[i]
            }
            batch.add(AppDayRow(day, uid, totals[0], totals[1], totals[2], totals[3]))
            if (batch.size == 256) {
                db.upsertAppDays(batch)
                batch.clear()
            }
        }
        db.upsertAppDays(batch)
        db.deleteAppHoursBefore(cutoff)
    }
}
