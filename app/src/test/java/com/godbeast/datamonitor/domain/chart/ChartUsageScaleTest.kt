package com.godbeast.datamonitor.domain.chart

import org.junit.Assert.assertEquals
import org.junit.Test

class ChartUsageScaleTest {
    @Test fun homeAndDetailsUseBinaryStepsAtEachAxisBoundary() {
        for (ceilings in listOf(ChartPeriodPolicy.homeCeilings, ChartPeriodPolicy.appDetailCeilings)) {
            for ((bytes, labels) in listOf(
                1_048_576L to listOf("1 MB", "768 KB", "512 KB", "256 KB", "0 B"),
                1_073_741_824L to listOf("1 GB", "768 MB", "512 MB", "256 MB", "0 B"),
                1_099_511_627_776L to listOf("1 TB", "768 GB", "512 GB", "256 GB", "0 B"),
            )) {
                val (ceiling, axis) = ChartPeriodPolicy.computeScale(bytes, possibleCeilings = ceilings)
                assertEquals(bytes.toDouble(), ceiling, 0.0)
                assertEquals(labels, axis)
            }
        }
        val (_, axis) = ChartPeriodPolicy.computeScale(100 * 1024L)
        assertEquals(listOf("100 KB", "75 KB", "50 KB", "25 KB", "0 B"), axis)
    }
}
