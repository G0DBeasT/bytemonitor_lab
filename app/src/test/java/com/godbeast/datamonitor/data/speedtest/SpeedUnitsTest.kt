package com.godbeast.datamonitor.data.speedtest

import com.godbeast.datamonitor.ui.screens.formatSpeed
import org.junit.Assert.assertEquals
import org.junit.Test

class SpeedUnitsTest {
    @Test fun rateUsesBinaryMegabytesAndElapsedSeconds() {
        assertEquals(1.0, SpeedTestEngine.bytesToMBps(1_048_576, 1.0), 0.0)
        assertEquals(0.95367431640625, SpeedTestEngine.bytesToMBps(1_000_000, 1.0), 0.0)
        assertEquals("0.50 MB/s", formatSpeed(SpeedTestEngine.bytesToMBps(1_048_576, 2.0)))
        assertEquals("1.00 GB/s", formatSpeed(SpeedTestEngine.bytesToMBps(536_870_912, 0.5)))
    }

    @Test fun peakAndFinalRatesSwitchToGigabytesAt1024() {
        assertEquals("-", formatSpeed(null))
        assertEquals("-", formatSpeed(Double.NaN))
        assertEquals("1000.0 MB/s", formatSpeed(1000.0))
        assertEquals("1023.0 MB/s", formatSpeed(1023.0))
        assertEquals("1.00 GB/s", formatSpeed(1024.0))
        assertEquals("1.50 GB/s", formatSpeed(1536.0))
    }
}
