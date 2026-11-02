package com.godbeast.datamonitor.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The figures the monitoring service already recomputes on every poll, published for
 * anything that wants to tick with them.
 *
 * The service queries the system every couple of seconds; the notification and the
 * widgets already follow that. The in-app screens did not — they only recalculated
 * when something was tapped, so the numbers sat still while you watched them. Reading
 * this flow costs nothing: no extra NetworkStatsManager query, just the value the
 * service has just calculated.
 *
 * This is a cache of *live* totals, not history. Anything older than today comes from
 * [com.godbeast.datamonitor.data.history.UsageArchive].
 */
object LiveUsage {

    data class Totals(
        val dailyMobile: Long = 0L,
        val dailyWifi: Long = 0L,
        val monthlyMobile: Long = 0L,
        val monthlyWifi: Long = 0L,
        val stamp: Long = 0L
    ) {
        val daily: Long get() = dailyMobile + dailyWifi
        val monthly: Long get() = monthlyMobile + monthlyWifi
    }

    private val _totals = MutableStateFlow(Totals())
    val totals: StateFlow<Totals> = _totals

    /** Called from the service's poll loop; a no-op when nothing actually moved. */
    fun publish(dailyMobile: Long, dailyWifi: Long, monthlyMobile: Long, monthlyWifi: Long) {
        val current = _totals.value
        if (current.dailyMobile == dailyMobile &&
            current.dailyWifi == dailyWifi &&
            current.monthlyMobile == monthlyMobile &&
            current.monthlyWifi == monthlyWifi
        ) {
            return
        }
        _totals.value = Totals(
            dailyMobile = dailyMobile,
            dailyWifi = dailyWifi,
            monthlyMobile = monthlyMobile,
            monthlyWifi = monthlyWifi,
            stamp = System.currentTimeMillis()
        )
    }
}
