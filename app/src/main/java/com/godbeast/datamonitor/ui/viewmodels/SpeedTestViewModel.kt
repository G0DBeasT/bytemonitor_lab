package com.godbeast.datamonitor.ui.viewmodels

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.godbeast.datamonitor.data.speedtest.SpeedSample
import com.godbeast.datamonitor.data.speedtest.SpeedTestChartTab
import com.godbeast.datamonitor.data.speedtest.SpeedTestEngine
import com.godbeast.datamonitor.data.speedtest.SpeedTestHistoryStore
import com.godbeast.datamonitor.data.speedtest.SpeedTestPhase
import com.godbeast.datamonitor.data.speedtest.SpeedTestRun
import com.godbeast.datamonitor.data.speedtest.SpeedTestUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SpeedTestViewModel(
    private val historyStore: SpeedTestHistoryStore,
    private val engine: SpeedTestEngine = SpeedTestEngine(),
) : ViewModel() {

    private val _uiState = MutableStateFlow(SpeedTestUiState())
    val uiState: StateFlow<SpeedTestUiState> = _uiState.asStateFlow()

    val recentRuns = historyStore.recentRuns
    private var activeTestJob: Job? = null

    fun deleteRun(run: SpeedTestRun, onFailure: () -> Unit) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { historyStore.deleteRun(run) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w("SpeedTest", "Could not delete the saved test", failure)
                onFailure()
            }
        }
    }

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
                val network = withContext(Dispatchers.IO) {
                    try {
                        historyStore.resolveCurrentNetworkKey()
                    } catch (_: SecurityException) {
                        "default"
                    }
                }
                val transfer = engine.runFullTest(object : SpeedTestEngine.Listener {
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

                ensureActive()
                if (transfer.downloadBytes == 0L || transfer.uploadBytes == 0L) {
                    publish { it.copy(phase = SpeedTestPhase.ERROR, progress = 0f) }
                    return@launch
                }
                val result = _uiState.value
                val completed = SpeedTestRun(
                    timestampMillis = System.currentTimeMillis(),
                    networkKey = network,
                    downloadMBps = checkNotNull(result.finalDownloadMBps),
                    uploadMBps = checkNotNull(result.finalUploadMBps),
                    latencyMs = checkNotNull(result.latencyMs),
                    jitterMs = checkNotNull(result.jitterMs),
                    transfer = transfer,
                )
                publish {
                    it.copy(phase = SpeedTestPhase.COMPLETE, progress = 1f, transfer = transfer)
                }
                // A quick retest can cancel the measurement job, but must not cancel its completed save.
                viewModelScope.launch(Dispatchers.IO) {
                    try {
                        historyStore.recordRun(completed)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        Log.w("SpeedTest", "Could not save the completed test", failure)
                        _uiState.update {
                            if (it.transfer === transfer) it.copy(historySaveFailed = true) else it
                        }
                    }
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
    }
}
