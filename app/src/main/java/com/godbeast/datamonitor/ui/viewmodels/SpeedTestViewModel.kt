package com.godbeast.datamonitor.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.godbeast.datamonitor.data.speedtest.SpeedSample
import com.godbeast.datamonitor.data.speedtest.SpeedTestChartTab
import com.godbeast.datamonitor.data.speedtest.SpeedTestEngine
import com.godbeast.datamonitor.data.speedtest.SpeedTestHistoryStore
import com.godbeast.datamonitor.data.speedtest.SpeedTestPhase
import com.godbeast.datamonitor.data.speedtest.SpeedTestUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class SpeedTestViewModel(
    @Suppress("unused") private val historyStore: SpeedTestHistoryStore,
    private val engine: SpeedTestEngine = SpeedTestEngine(),
) : ViewModel() {

    private val _uiState = MutableStateFlow(SpeedTestUiState())
    val uiState: StateFlow<SpeedTestUiState> = _uiState.asStateFlow()

    private var activeTestJob: Job? = null

    fun selectChartTab(tab: SpeedTestChartTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun startTest() {
        activeTestJob?.cancel()

        _uiState.update {
            SpeedTestUiState(
                hasStartedSession = true,
                phase = SpeedTestPhase.LATENCY,
                progress = 0.03f,
                selectedTab = SpeedTestChartTab.DOWNLOAD,
            )
        }

        activeTestJob = viewModelScope.launch {
            try {
                engine.runFullTest(object : SpeedTestEngine.Listener {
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
                        phaseFraction: Float,
                        overallProgress: Float,
                    ) {
                        _uiState.update { state ->
                            state.copy(
                                phase = SpeedTestPhase.DOWNLOAD,
                                progress = overallProgress.coerceIn(0f, 1f),
                                downloadSamples = state.downloadSamples + SpeedSample(phaseFraction, currentMbps.toFloat()),
                                liveDownloadMbps = currentMbps,
                                downloadPeakMbps = peakMbps,
                                downloadAverageMbps = averageMbps,
                            )
                        }
                    }

                    override fun onDownloadComplete(finalMbps: Double, peakMbps: Double) {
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
                        phaseFraction: Float,
                        overallProgress: Float,
                    ) {
                        _uiState.update { state ->
                            state.copy(
                                phase = SpeedTestPhase.UPLOAD,
                                progress = overallProgress.coerceIn(0f, 1f),
                                uploadSamples = state.uploadSamples + SpeedSample(phaseFraction, currentMbps.toFloat()),
                                liveUploadMbps = currentMbps,
                                uploadPeakMbps = peakMbps,
                                uploadAverageMbps = averageMbps,
                            )
                        }
                    }

                    override fun onUploadComplete(finalMbps: Double, peakMbps: Double) {
                        _uiState.update {
                            it.copy(
                                finalUploadMbps = finalMbps,
                                uploadAverageMbps = finalMbps,
                                uploadPeakMbps = peakMbps,
                                progress = 1f,
                            )
                        }
                    }
                })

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

    override fun onCleared() {
        activeTestJob?.cancel()
        super.onCleared()
    }
}
