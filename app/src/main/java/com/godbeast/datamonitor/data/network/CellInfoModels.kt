package com.godbeast.datamonitor.data.network

import androidx.compose.runtime.Immutable

enum class CellFilterTab {
    ALL,
    SERVING,
    NEIGHBOURS,
}

enum class SignalQuality(val label: String) {
    EXCELLENT("Excellent"),
    GOOD("Good"),
    FAIR("Fair"),
    POOR("Poor"),
    WEAK("Weak"),
}

@Immutable
data class CellMetricItem(
    val label: String,
    val value: String,
    val unit: String = "",
)

data class CellTowerInfo(
    val id: String,
    val radioLabel: String,          // e.g. "5G NR", "4G LTE", "3G WCDMA", "2G GSM"
    val shortRadio: String,          // e.g. "NR", "LTE", "WCDMA", "GSM"
    val isServing: Boolean,
    val isPrimary: Boolean,
    val simLabel: String,            // e.g. "SIM1", "SIM2"
    val carrierName: String?,
    val dbm: Int?,
    val signalFraction: Float,       // 0f..1f for progress bar
    val quality: SignalQuality,
    val primaryMetrics: List<CellMetricItem>, // RSRP, RSRQ, SINR (or RSCP/RSSI/EcNo)
    val mccMnc: String?,
    val cellId: String?,
    val pciOrPscLabel: String,       // "PCI", "PSC", or "BSIC"
    val pciOrPsc: String?,
    val tacOrLacLabel: String,       // "TAC" or "LAC"
    val tacOrLac: String?,
    val channelLabel: String,        // "NRARFCN", "EARFCN", "UARFCN", "ARFCN"
    val channelNumber: Int?,
    val band: String?,               // e.g. "3", "41", "n78"
    val bandwidthKhz: Int?,
    val timingAdvance: Int?,
    val estimatedDistanceMeters: Int?,
) {
    fun formatCopyText(): String = buildString {
        appendLine("$radioLabel (${if (isServing) "Serving" else "Neighbour"} · $simLabel)")
        carrierName?.let { appendLine("Carrier: $it") }
        dbm?.let { appendLine("Signal: $it dBm (${quality.label})") }
        primaryMetrics.forEach { m ->
            appendLine("${m.label}: ${m.value}${if (m.unit.isNotBlank()) " ${m.unit}" else ""}")
        }
        mccMnc?.let { appendLine("MCC-MNC: $it") }
        cellId?.let { appendLine("Cell ID: $it") }
        pciOrPsc?.let { appendLine("$pciOrPscLabel: $it") }
        tacOrLac?.let { appendLine("$tacOrLacLabel: $it") }
        channelNumber?.let { appendLine("$channelLabel: $it") }
        band?.let { appendLine("Band: $it") }
        bandwidthKhz?.let { appendLine("Bandwidth: ${it / 1000} MHz") }
        timingAdvance?.let { appendLine("Timing advance: $it") }
        estimatedDistanceMeters?.let { appendLine("Distance: ${formatDistanceMeters(it)}") }
    }.trim()
}

data class CellSnapshot(
    val cells: List<CellTowerInfo> = emptyList(),
    val primaryServing: CellTowerInfo? = null,
    val totalCount: Int = 0,
    val servingCount: Int = 0,
    val isLocationEnabled: Boolean = true,
    val lastUpdatedMillis: Long = 0L,
)

fun formatDistanceMeters(meters: Int): String = when {
    meters < 1000 -> "about $meters m"
    else -> String.format(java.util.Locale.US, "about %.2f km", meters / 1000.0)
}
