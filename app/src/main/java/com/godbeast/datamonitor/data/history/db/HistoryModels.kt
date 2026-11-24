package com.godbeast.datamonitor.data.history.db

/**
 * One archived day of device totals. [day] is the epoch day of the day-boundary
 * date, so two installs in different timezones still key the same calendar day.
 */
data class DayUsage(
    val day: Long,
    val cellularRx: Long,
    val cellularTx: Long,
    val wifiRx: Long,
    val wifiTx: Long,
) {
    val cellular: Long get() = cellularRx + cellularTx
    val wifi: Long get() = wifiRx + wifiTx
    val total: Long get() = cellular + wifi
}

/** One app's days worth of hour-by-hour usage, packed (see HourBlob). */
data class AppHourRow(val uid: Int, val hours: ByteArray)

/** App identity captured at record time, so recycled/reused UIDs stay labelled. */
data class AppIdentity(val packageName: String, val label: String?)

/** One app's rolled-up day, used once the hourly tier ages out (or up to 5y). */
data class AppDayRow(
    val day: Long,
    val uid: Int,
    val cellularRx: Long,
    val cellularTx: Long,
    val wifiRx: Long,
    val wifiTx: Long,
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
    val wifiTx: Long,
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
    val wifiTx: Long,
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
    val wifiTx: Long,
) {
    val total: Long get() = cellularRx + cellularTx + wifiRx + wifiTx
}

/** Archive metadata snapshot. */
data class ArchiveMetaInfo(
    val id: Int,
    val schemaVersion: Int,
    val firstDay: Long?,
    val lastRollup: Long?,
    val horizonDay: Long?,
)
