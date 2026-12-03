package com.godbeast.datamonitor.data.speedtest

import kotlinx.serialization.Serializable

enum class SpeedTestPhase {
    IDLE,
    CONNECTING,
    LATENCY,
    DOWNLOAD,
    UPLOAD,
    COMPLETE,
    ERROR,
}

enum class SpeedTestChartTab {
    DOWNLOAD,
    UPLOAD,
}

data class SpeedSample(
    val fraction: Float, // 0f..1f elapsed fraction across the phase
    val mbps: Float,
)

@Serializable
data class SpeedTestRun(
    val timestampMillis: Long,
    val networkKey: String,
    val downloadMbps: Double,
    val uploadMbps: Double,
    val latencyMs: Double,
    val jitterMs: Double,
    val serverLabel: String = "-",
    val providerLabel: String = "-",
)

@Serializable
data class NetworkBestMetrics(
    val networkKey: String,
    val bestDownloadMbps: Double,
    val bestUploadMbps: Double,
    val bestLatencyMs: Double,
    val bestJitterMs: Double,
)

data class SpeedTestUiState(
    val hasStartedSession: Boolean = false,
    val phase: SpeedTestPhase = SpeedTestPhase.IDLE,
    val progress: Float = 0f,
    val selectedTab: SpeedTestChartTab = SpeedTestChartTab.DOWNLOAD,
    val downloadSamples: List<SpeedSample> = emptyList(),
    val uploadSamples: List<SpeedSample> = emptyList(),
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
    val errorMessage: String? = null,
) {
    val isRunning: Boolean
        get() = phase == SpeedTestPhase.CONNECTING ||
            phase == SpeedTestPhase.LATENCY ||
            phase == SpeedTestPhase.DOWNLOAD ||
            phase == SpeedTestPhase.UPLOAD

    val activeSamples: List<SpeedSample>
        get() = if (selectedTab == SpeedTestChartTab.DOWNLOAD) downloadSamples else uploadSamples

    val activeLiveMbps: Double?
        get() = if (selectedTab == SpeedTestChartTab.DOWNLOAD) liveDownloadMbps else liveUploadMbps

    val activePeakMbps: Double?
        get() = if (selectedTab == SpeedTestChartTab.DOWNLOAD) downloadPeakMbps else uploadPeakMbps

    val activeAverageMbps: Double?
        get() = if (selectedTab == SpeedTestChartTab.DOWNLOAD) downloadAverageMbps else uploadAverageMbps
}
