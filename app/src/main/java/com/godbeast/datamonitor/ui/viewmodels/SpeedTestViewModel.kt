package com.godbeast.datamonitor.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.godbeast.datamonitor.data.speedtest.ConnectionMetadata
import com.godbeast.datamonitor.data.speedtest.SpeedTestChartTab
import com.godbeast.datamonitor.data.speedtest.SpeedTestEngine
import com.godbeast.datamonitor.data.speedtest.SpeedTestHistoryStore
import com.godbeast.datamonitor.data.speedtest.SpeedTestPhase
import com.godbeast.datamonitor.data.speedtest.SpeedTestRun
import com.godbeast.datamonitor.data.speedtest.SpeedTestUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class SpeedTestViewModel(
    private val historyStore: SpeedTestHistoryStore,
    private val engine: SpeedTestEngine = SpeedTestEngine(),
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        SpeedTestUiState(networkKey = historyStore.resolveCurrentNetworkKey())
    )
    val uiState: StateFlow<SpeedTestUiState> = _uiState.asStateFlow()

    private var activeTestJob: Job? = null

    init {
        viewModelScope.launch {
            combine(historyStore.recentRuns, historyStore.bestByNetwork) { runs, bestMap ->
                runs to bestMap
            }.collect { (runs, bestMap) ->
                val netKey = _uiState.value.networkKey
                _uiState.update { state ->
                    state.copy(
                        recentRuns = runs,
                        bestOnNetwork = bestMap[netKey],
                    )
                }
            }
        }
    }

    fun selectChartTab(tab: SpeedTestChartTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun startTest() {
        activeTestJob?.cancel()
        val currentNetKey = historyStore.resolveCurrentNetworkKey()

        _uiState.update { prev ->
            prev.copy(
                hasStartedSession = true,
                phase = SpeedTestPhase.CONNECTING,
                progress = 0.02f,
                selectedTab = SpeedTestChartTab.DOWNLOAD,
                downloadSamples = emptyList(),
                uploadSamples = emptyList(),
                liveDownloadMbps = null,
                liveUploadMbps = null,
                downloadPeakMbps = null,
                downloadAverageMbps = null,
                uploadPeakMbps = null,
                uploadAverageMbps = null,
                finalDownloadMbps = null,
                finalUploadMbps = null,
                latencyMs = null,
                jitterMs = null,
                packetLossPercent = null,
                ipv4Address = null,
                ipv6Address = null,
                serverLabel = null,
                providerLabel = null,
                networkKey = currentNetKey,
                errorMessage = null,
            )
        }

        activeTestJob = viewModelScope.launch {
            var latestDownload = 0.0
            var latestUpload = 0.0
            var latestLatency = 0.0
            var latestJitter = 0.0
            var latestPacketLoss = 0
            var latestServer = "-"
            var latestProvider = "-"

            try {
                engine.runFullTest(object : SpeedTestEngine.Listener {
                    override fun onMetadata(metadata: ConnectionMetadata) {
                        latestServer = metadata.serverLabel ?: "-"
                        latestProvider = metadata.providerLabel ?: "-"
                        _uiState.update {
                            it.copy(
                                ipv4Address = metadata.ipv4,
                                ipv6Address = metadata.ipv6,
                                serverLabel = metadata.serverLabel,
                                providerLabel = metadata.providerLabel,
                            )
                        }
                    }

                    override fun onPhaseChanged(phase: SpeedTestPhase, progress: Float) {
                        _uiState.update { state ->
                            val autoTab = when (phase) {
                                SpeedTestPhase.DOWNLOAD -> SpeedTestChartTab.DOWNLOAD
                                SpeedTestPhase.UPLOAD -> SpeedTestChartTab.UPLOAD
                                else -> state.selectedTab
                            }
                            state.copy(
                                phase = phase,
                                progress = progress.coerceIn(0f, 1f),
                                selectedTab = autoTab,
                            )
                        }
                    }

                    override fun onLatencyResult(latencyMs: Double, jitterMs: Double) {
                        latestLatency = latencyMs
                        latestJitter = jitterMs
                        _uiState.update {
                            it.copy(
                                latencyMs = latencyMs,
                                jitterMs = jitterMs,
                            )
                        }
                    }

                    override fun onDownloadSample(
                        currentMbps: Double,
                        peakMbps: Double,
                        averageMbps: Double,
                        progress: Float,
                    ) {
                        _uiState.update { state ->
                            state.copy(
                                phase = SpeedTestPhase.DOWNLOAD,
                                progress = progress.coerceIn(0f, 1f),
                                downloadSamples = state.downloadSamples + currentMbps.toFloat(),
                                liveDownloadMbps = currentMbps,
                                downloadPeakMbps = peakMbps,
                                downloadAverageMbps = averageMbps,
                            )
                        }
                    }

                    override fun onDownloadComplete(finalMbps: Double, peakMbps: Double) {
                        latestDownload = finalMbps
                        _uiState.update {
                            it.copy(
                                finalDownloadMbps = finalMbps,
                                downloadAverageMbps = finalMbps,
                                downloadPeakMbps = peakMbps,
                            )
                        }
                    }

                    override fun onUploadSample(
                        currentMbps: Double,
                        peakMbps: Double,
                        averageMbps: Double,
                        progress: Float,
                    ) {
                        _uiState.update { state ->
                            state.copy(
                                phase = SpeedTestPhase.UPLOAD,
                                progress = progress.coerceIn(0f, 1f),
                                uploadSamples = state.uploadSamples + currentMbps.toFloat(),
                                liveUploadMbps = currentMbps,
                                uploadPeakMbps = peakMbps,
                                uploadAverageMbps = averageMbps,
                            )
                        }
                    }

                    override fun onUploadComplete(finalMbps: Double, peakMbps: Double) {
                        latestUpload = finalMbps
                        _uiState.update {
                            it.copy(
                                finalUploadMbps = finalMbps,
                                uploadAverageMbps = finalMbps,
                                uploadPeakMbps = peakMbps,
                            )
                        }
                    }

                    override fun onPacketLossProgress(progress: Float) {
                        _uiState.update {
                            it.copy(
                                phase = SpeedTestPhase.PACKET_LOSS,
                                progress = progress.coerceIn(0f, 1f),
                            )
                        }
                    }

                    override fun onPacketLossComplete(lossPercent: Int) {
                        latestPacketLoss = lossPercent
                        _uiState.update {
                            it.copy(
                                packetLossPercent = lossPercent,
                                progress = 1f,
                            )
                        }
                    }
                })

                val completedRun = SpeedTestRun(
                    timestampMillis = System.currentTimeMillis(),
                    networkKey = currentNetKey,
                    downloadMbps = latestDownload,
                    uploadMbps = latestUpload,
                    latencyMs = latestLatency,
                    jitterMs = latestJitter,
                    packetLossPercent = latestPacketLoss,
                    serverLabel = latestServer,
                    providerLabel = latestProvider,
                )
                historyStore.recordRun(completedRun)

                _uiState.update {
                    it.copy(
                        phase = SpeedTestPhase.COMPLETE,
                        progress = 1f,
                    )
                }
            } catch (_: CancellationException) {
                _uiState.update {
                    it.copy(
                        phase = SpeedTestPhase.IDLE,
                        progress = 0f,
                    )
                }
            } catch (e: Throwable) {
                _uiState.update {
                    it.copy(
                        phase = SpeedTestPhase.ERROR,
                        progress = 0f,
                        errorMessage = e.message ?: "Speed test failed. Please check your connection.",
                    )
                }
            }
        }
    }

    fun stopTest() {
        activeTestJob?.cancel()
        activeTestJob = null
        _uiState.update {
            it.copy(
                phase = SpeedTestPhase.IDLE,
                progress = 0f,
            )
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            historyStore.clearHistory()
        }
    }

    override fun onCleared() {
        activeTestJob?.cancel()
        super.onCleared()
    }
}
