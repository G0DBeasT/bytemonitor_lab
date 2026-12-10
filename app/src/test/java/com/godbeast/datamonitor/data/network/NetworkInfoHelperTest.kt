package com.godbeast.datamonitor.data.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NetworkInfoHelperTest {

    @Test
    fun testFrequencyToBandAndChannel_24Ghz() {
        assertEquals(WifiBandChannel(WifiBand.BAND_24_GHZ, 1, 2412), NetworkInfoReader.frequencyToBandAndChannel(2412))
        assertEquals(WifiBandChannel(WifiBand.BAND_24_GHZ, 6, 2437), NetworkInfoReader.frequencyToBandAndChannel(2437))
        assertEquals(WifiBandChannel(WifiBand.BAND_24_GHZ, 11, 2462), NetworkInfoReader.frequencyToBandAndChannel(2462))
        assertEquals(WifiBandChannel(WifiBand.BAND_24_GHZ, 14, 2484), NetworkInfoReader.frequencyToBandAndChannel(2484))
    }

    @Test
    fun testFrequencyToBandAndChannel_5GhzAnd6Ghz() {
        assertEquals(WifiBandChannel(WifiBand.BAND_5_GHZ, 36, 5180), NetworkInfoReader.frequencyToBandAndChannel(5180))
        assertEquals(WifiBandChannel(WifiBand.BAND_5_GHZ, 149, 5745), NetworkInfoReader.frequencyToBandAndChannel(5745))
        assertEquals(WifiBandChannel(WifiBand.BAND_6_GHZ, 2, 5935), NetworkInfoReader.frequencyToBandAndChannel(5935))
        assertEquals(WifiBandChannel(WifiBand.BAND_6_GHZ, 1, 5955), NetworkInfoReader.frequencyToBandAndChannel(5955))
        assertEquals(WifiBandChannel(WifiBand.BAND_6_GHZ, 33, 6115), NetworkInfoReader.frequencyToBandAndChannel(6115))
    }

    @Test
    fun testFrequencyToBandAndChannel_invalid() {
        assertNull(NetworkInfoReader.frequencyToBandAndChannel(0))
        assertNull(NetworkInfoReader.frequencyToBandAndChannel(-1))
        assertNull(NetworkInfoReader.frequencyToBandAndChannel(1800))
    }

    @Test
    fun testClassifySignalQuality_wifiVsCellular() {
        assertEquals(SignalQuality.EXCELLENT, NetworkInfoReader.classifySignalQuality(-45, isWifi = true))
        assertEquals(SignalQuality.GOOD, NetworkInfoReader.classifySignalQuality(-58, isWifi = true))
        assertEquals(SignalQuality.FAIR, NetworkInfoReader.classifySignalQuality(-70, isWifi = true))
        assertEquals(SignalQuality.POOR, NetworkInfoReader.classifySignalQuality(-78, isWifi = true))
        assertEquals(SignalQuality.WEAK, NetworkInfoReader.classifySignalQuality(-88, isWifi = true))

        assertEquals(SignalQuality.EXCELLENT, NetworkInfoReader.classifySignalQuality(-75, isWifi = false))
        assertEquals(SignalQuality.GOOD, NetworkInfoReader.classifySignalQuality(-85, isWifi = false))
        assertEquals(SignalQuality.FAIR, NetworkInfoReader.classifySignalQuality(-95, isWifi = false))
        assertEquals(SignalQuality.POOR, NetworkInfoReader.classifySignalQuality(-108, isWifi = false))
        assertEquals(SignalQuality.WEAK, NetworkInfoReader.classifySignalQuality(-118, isWifi = false))
    }
}
