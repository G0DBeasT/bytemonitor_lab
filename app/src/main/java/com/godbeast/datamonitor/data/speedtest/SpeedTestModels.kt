package com.godbeast.datamonitor.data.speedtest

import kotlinx.serialization.Serializable

enum class SpeedTestPhase {
    IDLE,
    CONNECTING,
    LATENCY,
    DOWNLOAD,
    UPLOAD,
    PACKET_LOSS,
    COMPLETE,
    ERROR,
}

enum class SpeedTestChartTab {
    DOWNLOAD,
    UPLOAD,
}

@Serializable
data class SpeedTestRun(
    val timestampMillis: Long,
    val networkKey: String,
    val downloadMbps: Double,
    val uploadMbps: Double,
    val latencyMs: Double,
    val jitterMs: Double,
    val packetLossPercent: Int,
    val serverLabel: String,
    val providerLabel: String,
)

@Serializable
data class NetworkBestMetrics(
    val networkKey: String,
    val bestDownloadMbps: Double,
    val bestUploadMbps: Double,
    val bestLatencyMs: Double,
    val bestJitterMs: Double,
)

data class ConnectionMetadata(
    val ipv4: String? = null,
    val ipv6: String? = null,
    val serverLabel: String? = null,
    val providerLabel: String? = null,
)

data class SpeedTestUiState(
    val hasStartedSession: Boolean = false,
    val phase: SpeedTestPhase = SpeedTestPhase.IDLE,
    val progress: Float = 0f,
    val selectedTab: SpeedTestChartTab = SpeedTestChartTab.DOWNLOAD,
    val downloadSamples: List<Float> = emptyList(),
    val uploadSamples: List<Float> = emptyList(),
    val liveDownloadMbps: Double? = null,
    val liveUploadMbps: Double? = null,
    val downloadPeakMbps: Double? = null,
    val downloadAverageMbps: Double? = null,
    val uploadPeakMbps: Double? = null,
    val uploadAverageMbps: Double? = null,
    val finalDownloadMbps: Double? = null,
    val finalUploadMbps: Double? = null,
    val latencyMs: Double? = null,
    val jitterMs: Double? = null,
    val packetLossPercent: Int? = null,
    val ipv4Address: String? = null,
    val ipv6Address: String? = null,
    val serverLabel: String? = null,
    val providerLabel: String? = null,
    val networkKey: String = "default",
    val bestOnNetwork: NetworkBestMetrics? = null,
    val recentRuns: List<SpeedTestRun> = emptyList(),
    val errorMessage: String? = null,
) {
    val isRunning: Boolean
        get() = phase == SpeedTestPhase.CONNECTING ||
            phase == SpeedTestPhase.LATENCY ||
            phase == SpeedTestPhase.DOWNLOAD ||
            phase == SpeedTestPhase.UPLOAD ||
            phase == SpeedTestPhase.PACKET_LOSS

    val activeSamples: List<Float>
        get() = if (selectedTab == SpeedTestChartTab.DOWNLOAD) downloadSamples else uploadSamples

    val activeLiveMbps: Double?
        get() = if (selectedTab == SpeedTestChartTab.DOWNLOAD) liveDownloadMbps else liveUploadMbps

    val activePeakMbps: Double?
        get() = if (selectedTab == SpeedTestChartTab.DOWNLOAD) downloadPeakMbps else uploadPeakMbps

    val activeAverageMbps: Double?
        get() = if (selectedTab == SpeedTestChartTab.DOWNLOAD) downloadAverageMbps else uploadAverageMbps
}
