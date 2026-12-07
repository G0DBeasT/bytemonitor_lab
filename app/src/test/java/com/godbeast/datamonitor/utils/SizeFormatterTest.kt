package com.godbeast.datamonitor.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class SizeFormatterTest {

    @Test
    fun testBytesAndExactDecimalBoundaries() {
        assertEquals("0 B", SizeFormatter.format(0L))
        assertEquals("0 B", SizeFormatter.format(-10L))
        assertEquals("999 B", SizeFormatter.format(999L))
        assertEquals("1 KB", SizeFormatter.format(1_000L))
        assertEquals("1 MB", SizeFormatter.format(1_000_000L))
        assertEquals("1 GB", SizeFormatter.format(1_000_000_000L))
        assertEquals("1 TB", SizeFormatter.format(1_000_000_000_000L))
        assertEquals("2 TB", SizeFormatter.format(1_999_999_000_000L))
    }

    @Test
    fun testIndependentStatCellsAndExact1000Transition() {
        val kb = 1_000L
        val mb = 1_000_000L
        val gb = 1_000_000_000L

        assertEquals("999.99 KB", SizeFormatter.format(999L * kb + 990L))
        assertEquals("1 MB", SizeFormatter.format(1_000L * kb))

        assertEquals("999.99 MB", SizeFormatter.format(999L * mb + 990L * kb))
        assertEquals("1 GB", SizeFormatter.format(1_000L * mb))

        val mobile = 977L * gb
        val wifi = 23L * gb
        val total = mobile + wifi
        assertEquals("977 GB", SizeFormatter.format(mobile))
        assertEquals("23 GB", SizeFormatter.format(wifi))
        assertEquals("1 TB", SizeFormatter.format(total))

        assertEquals("999.99 GB", SizeFormatter.format(999L * gb + 990L * mb))
        assertEquals("1 TB", SizeFormatter.format(999L * gb + 996L * mb))
        assertEquals("1.07 TB", SizeFormatter.format(1_074_106_897_858L))
    }
}
