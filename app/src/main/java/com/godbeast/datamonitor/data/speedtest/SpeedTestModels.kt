package com.godbeast.datamonitor.data.speedtest

import androidx.compose.runtime.Immutable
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

@Immutable
data class SpeedSample(
    val fraction: Float, // 0f..1f elapsed fraction across the phase
    val mbPerSec: Float,
)

@Serializable
@Immutable
data class SpeedTestRun(
    val timestampMillis: Long,
    val networkKey: String,
    val downloadMBps: Double,
    val uploadMBps: Double,
    val latencyMs: Double,
    val jitterMs: Double,
    val serverLabel: String = "-",
    val providerLabel: String = "-",
)

@Serializable
@Immutable
data class NetworkBestMetrics(
    val networkKey: String,
    val bestDownloadMBps: Double,
    val bestUploadMBps: Double,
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
    val liveDownloadMBps: Double? = null,
    val liveUploadMBps: Double? = null,
    val downloadPeakMBps: Double? = null,
    val downloadAverageMBps: Double? = null,
    val uploadPeakMBps: Double? = null,
    val uploadAverageMBps: Double? = null,
    val finalDownloadMBps: Double? = null,
    val finalUploadMBps: Double? = null,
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

    val activeLiveMBps: Double?
        get() = if (selectedTab == SpeedTestChartTab.DOWNLOAD) liveDownloadMBps else liveUploadMBps

    val activePeakMBps: Double?
        get() = if (selectedTab == SpeedTestChartTab.DOWNLOAD) downloadPeakMBps else uploadPeakMBps

    val activeAverageMBps: Double?
        get() = if (selectedTab == SpeedTestChartTab.DOWNLOAD) downloadAverageMBps else uploadAverageMBps
}
