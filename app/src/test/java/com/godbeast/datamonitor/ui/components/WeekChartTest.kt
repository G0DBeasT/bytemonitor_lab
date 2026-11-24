package com.godbeast.datamonitor.ui.components

import com.godbeast.datamonitor.ui.components.charts.UsageBarBucket
import org.junit.Assert.assertEquals
import org.junit.Test

class WeekChartTest {

    @Test
    fun testUsageBarBucketTotals() {
        val b1 = UsageBarBucket(label = "12 AM", downloadBytes = 1000L, uploadBytes = 500L)
        assertEquals(1500L, b1.totalBytes)

        val b2 = UsageBarBucket(label = "1 AM", downloadBytes = 0L, uploadBytes = 0L)
        assertEquals(0L, b2.totalBytes)
    }

    @Test
    fun testBucketRatioIntegrity() {
        val buckets = listOf(
            UsageBarBucket("10:00", 500L, 500L),
            UsageBarBucket("11:00", 2000L, 1000L),
            UsageBarBucket("12:00", 0L, 0L)
        )
        val maxBytes = (buckets.maxOfOrNull { it.totalBytes } ?: 1L).coerceAtLeast(1L)
        assertEquals(3000L, maxBytes)

        val b0Ratio = buckets[0].totalBytes.toFloat() / maxBytes.toFloat()
        assertEquals(1000f / 3000f, b0Ratio, 0.001f)

        val b1UploadRatio = buckets[1].uploadBytes.toFloat() / buckets[1].totalBytes.toFloat()
        assertEquals(1000f / 3000f, b1UploadRatio, 0.001f)
    }
}
