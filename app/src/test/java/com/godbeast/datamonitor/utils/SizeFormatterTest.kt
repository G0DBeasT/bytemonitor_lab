package com.godbeast.datamonitor.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class SizeFormatterTest {
    @Test
    fun bytesAndBinaryBoundariesKeepTheExistingLabels() {
        assertEquals("0 B", SizeFormatter.format(0L))
        assertEquals("0 B", SizeFormatter.format(-10L))
        assertEquals("1000 B", SizeFormatter.format(1_000L))
        assertEquals("1023 B", SizeFormatter.format(1_023L))
        assertEquals("1 KB", SizeFormatter.format(1_024L))
        assertEquals("1 MB", SizeFormatter.format(1_048_576L))
        assertEquals("1 GB", SizeFormatter.format(1_073_741_824L))
        assertEquals("1 TB", SizeFormatter.format(1_099_511_627_776L))
        assertEquals("8388608 TB", SizeFormatter.format(Long.MAX_VALUE))
    }

    @Test
    fun roundOnlyAfterAddingTheRawByteCounters() {
        assertEquals("1023.99 KB", SizeFormatter.format(SizeFormatter.MB - 6))
        assertEquals("1 MB", SizeFormatter.format(SizeFormatter.MB - 5))
        assertEquals("1023.99 MB", SizeFormatter.format(SizeFormatter.GB - 10_000))
        assertEquals("1 GB", SizeFormatter.format(SizeFormatter.GB - 1))
        assertEquals("1 TB", SizeFormatter.format(SizeFormatter.TB - 1))
        assertEquals("953.67 MB", SizeFormatter.format(1_000_000_000L))
        assertEquals("133.11 GB", SizeFormatter.format(139_780_000_000L + 3_150_000_000L))
    }
}
