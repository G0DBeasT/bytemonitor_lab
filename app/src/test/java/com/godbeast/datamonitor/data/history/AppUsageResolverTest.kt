package com.godbeast.datamonitor.data.history

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUsageResolverTest {
    @Test fun unrelatedUidNamesDoNotBecomeTethering() {
        listOf("", "native", "com.international.app", "donation", "com.nat.app", "android.uid.native:1012")
            .forEach { assertFalse(it, isTetheringUidName(it)) }
    }

    @Test fun explicitNetworkServiceNamesStillResolve() {
        listOf("NAT", "nat:1098", "android.uid.nat:1098", "com.android.networkstack.tethering", "WiFiHotspot")
            .forEach { assertTrue(it, isTetheringUidName(it)) }
    }
}
