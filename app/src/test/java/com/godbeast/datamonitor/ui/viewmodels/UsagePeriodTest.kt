package com.godbeast.datamonitor.ui.viewmodels

import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Test

class UsagePeriodTest {
    @Test fun monthlyBoundaryClampsAcrossFebruaryAndKeepsResetTime() {
        val date = Calendar.getInstance().apply {
            clear()
            set(2024, Calendar.MARCH, 31, 12, 29)
        }
        val previous = currentUsageMonth(date.timeInMillis, 31, 12, 30)
        assertEquals(Calendar.FEBRUARY, previous[Calendar.MONTH])
        assertEquals(29, previous[Calendar.DAY_OF_MONTH])
        assertEquals(12, previous[Calendar.HOUR_OF_DAY])
        assertEquals(30, previous[Calendar.MINUTE])

        date.add(Calendar.MINUTE, 1)
        val current = currentUsageMonth(date.timeInMillis, 31, 12, 30)
        assertEquals(date.timeInMillis, current.timeInMillis)
    }
}
