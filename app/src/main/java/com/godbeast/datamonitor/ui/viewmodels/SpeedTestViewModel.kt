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
import kotlinx.coroutines.isActive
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
            val run = this
            fun publish(transform: (SpeedTestUiState) -> SpeedTestUiState) {
                _uiState.update { if (run.isActive) transform(it) else it }
            }

            try {
                engine.runFullTest(object : SpeedTestEngine.Listener {
                    override fun onPhaseChanged(phase: SpeedTestPhase, progress: Float) {
                        publish { state ->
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
                        publish {
                            it.copy(
                                latencyMs = latencyMs,
                                jitterMs = jitterMs,
                            )
                        }
                    }

                    override fun onDownloadSample(
                        currentMBps: Double,
                        peakMBps: Double,
                        averageMBps: Double,
                        phaseFraction: Float,
                        overallProgress: Float,
                    ) {
                        publish { state ->
                            state.copy(
                                phase = SpeedTestPhase.DOWNLOAD,
                                progress = overallProgress.coerceIn(0f, 1f),
                                downloadSamples = state.downloadSamples + SpeedSample(phaseFraction, currentMBps.toFloat()),
                                liveDownloadMBps = currentMBps,
                                downloadPeakMBps = peakMBps,
                                downloadAverageMBps = averageMBps,
                            )
                        }
                    }

                    override fun onDownloadComplete(finalMBps: Double, peakMBps: Double) {
                        publish {
                            it.copy(
                                finalDownloadMBps = finalMBps,
                                downloadAverageMBps = finalMBps,
                                downloadPeakMBps = peakMBps,
                            )
                        }
                    }

                    override fun onUploadSample(
                        currentMBps: Double,
                        peakMBps: Double,
                        averageMBps: Double,
                        phaseFraction: Float,
                        overallProgress: Float,
                    ) {
                        publish { state ->
                            state.copy(
                                phase = SpeedTestPhase.UPLOAD,
                                progress = overallProgress.coerceIn(0f, 1f),
                                uploadSamples = state.uploadSamples + SpeedSample(phaseFraction, currentMBps.toFloat()),
                                liveUploadMBps = currentMBps,
                                uploadPeakMBps = peakMBps,
                                uploadAverageMBps = averageMBps,
                            )
                        }
                    }

                    override fun onUploadComplete(finalMBps: Double, peakMBps: Double) {
                        publish {
                            it.copy(
                                finalUploadMBps = finalMBps,
                                uploadAverageMBps = finalMBps,
                                uploadPeakMBps = peakMBps,
                                progress = 1f,
                            )
                        }
                    }
                })

                publish {
                    it.copy(
                        phase = SpeedTestPhase.COMPLETE,
                        progress = 1f,
                    )
                }
            } catch (cancelled: CancellationException) {
                // stopTest owns the reset. A superseded job must never reset a new run.
                throw cancelled
            } catch (e: Throwable) {
                publish {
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
