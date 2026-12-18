package com.godbeast.datamonitor.receiver

import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetHourTotalsTest {
    @Test fun combinedAndDirectionalRoundingStayIndependent() {
        val all = WidgetHourTotals().apply { add(2, 1, 1, 0.5) }
        val perUid = WidgetHourTotals().apply { add(2, 12, 8, 0.5) }
        val result = WidgetHourTotals()
        result.addTransport(all, perUid)
        assertEquals(1L, result.combined[2])
        assertEquals(6L, result.rx[2])
        assertEquals(4L, result.tx[2])
    }

    @Test fun eachTransportUsesItsOwnAggregateOrUidFallback() {
        val all = WidgetHourTotals().apply {
            add(3, 9, 4, 1.0)
            fullWindowBytes = 13L
        }
        val perUid = WidgetHourTotals().apply {
            add(3, 8, 2, 1.0)
            fullWindowBytes = 10L
        }
        val result = WidgetHourTotals()
        result.addTransport(all, perUid)
        result.addTransport(WidgetHourTotals(), perUid)
        assertEquals(23L, result.combined.sum())
        assertEquals(17L, result.rx.sum())
        assertEquals(6L, result.tx.sum())
        assertEquals(23L, result.fullWindowBytes)
    }
}
