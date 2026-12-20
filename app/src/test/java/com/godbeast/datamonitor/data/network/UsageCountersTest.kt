package com.godbeast.datamonitor.data.network

import org.junit.Assert.assertEquals
import org.junit.Test

class UsageCountersTest {
    @Test fun midnightCrossingAndAdjacentHoursConserveEveryByte() {
        // A two-hour Android bucket crossing midnight in a half-hour time zone.
        val minute = 60_000L
        val start = 23 * 60 * minute + 30 * minute
        val midnight = 24 * 60 * minute
        val end = start + 120 * minute
        for (bytes in listOf(1L, 7L, 201L, 12_345_678_901L, Long.MAX_VALUE)) {
            val before = bytesInWindow(bytes, start, end, 0L, midnight)
            val first = bytesInWindow(bytes, start, end, midnight, midnight + 60 * minute)
            val second = bytesInWindow(bytes, start, end, midnight + 60 * minute, midnight + 120 * minute)
            assertEquals(bytes / 4, before)
            assertEquals(bytes, before + first + second)
            assertEquals(first + second, bytesInWindow(bytes, start, end, midnight, 2 * midnight))
        }
    }

    @Test fun paddingNeverAddsBytesOutsideTheWindow() {
        assertEquals(0L, bytesInWindow(10, 10, 20, 20, 30))
        assertEquals(0L, bytesInWindow(10, 20, 30, 10, 20))
        assertEquals(0L, bytesInWindow(10, 20, 20, 10, 30))
        assertEquals(2L, bytesInWindow(10, 10, 20, 12, 14))
        assertEquals(10L, bytesInWindow(10, 10, 20, 0, 30))
    }
}
