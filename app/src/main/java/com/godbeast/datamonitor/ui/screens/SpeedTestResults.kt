package com.godbeast.datamonitor.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.speedtest.SpeedTestChartTab
import com.godbeast.datamonitor.data.speedtest.SpeedTestPhase
import com.godbeast.datamonitor.data.speedtest.SpeedTestUiState
import com.godbeast.datamonitor.ui.theme.LocalAppExtendedColors
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.emptyFlow

@Composable
internal fun SpeedTestActiveView(
    uiState: SpeedTestUiState,
    onSelectTab: (SpeedTestChartTab) -> Unit,
    onStartTest: () -> Unit,
    onStopTest: () -> Unit,
    scrollToTopEvents: Flow<Unit> = emptyFlow(),
) {
    val navBarsBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val extendedColors = LocalAppExtendedColors.current
    val listState = rememberLazyListState()

    LaunchedEffect(scrollToTopEvents) {
        scrollToTopEvents.collectLatest {
            if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
                listState.animateScrollToItem(0)
            }
        }
    }

    val animatedProgress by animateFloatAsState(
        targetValue = uiState.progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 220, easing = LinearEasing),
        label = "SpeedTestProgress",
    )

    val running = uiState.isRunning
    val phase = uiState.phase
    val phaseText = when (phase) {
        SpeedTestPhase.CONNECTING -> stringResource(R.string.speed_test_phase_connecting)
        SpeedTestPhase.LATENCY -> stringResource(R.string.speed_test_phase_latency)
        SpeedTestPhase.DOWNLOAD -> stringResource(R.string.speed_test_phase_download)
        SpeedTestPhase.UPLOAD -> stringResource(R.string.speed_test_phase_upload)
        SpeedTestPhase.COMPLETE -> ""
        SpeedTestPhase.ERROR -> uiState.errorMessage ?: stringResource(R.string.speed_test_error_generic)
        SpeedTestPhase.IDLE -> ""
    }

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 4.dp,
            bottom = 96.dp + navBarsBottom,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Phase Status & Progress Bar
        item(key = "progress_banner", contentType = "progress_banner") {
            AnimatedVisibility(
                visible = running || phase == SpeedTestPhase.ERROR,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = phaseText,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = if (phase == SpeedTestPhase.ERROR) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    if (running) {
                        LinearProgressIndicator(
                            progress = { animatedProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(CircleShape),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        )
                    }
                }
            }
        }

        // Smooth Live Graph Card
        item(key = "live_graph_card", contentType = "live_graph_card") {
            SpeedTestGraphCard(
                selectedTab = uiState.selectedTab,
                downloadSamples = uiState.downloadSamples,
                uploadSamples = uiState.uploadSamples,
                phase = phase,
                downloadColor = extendedColors.chartDownload,
                uploadColor = extendedColors.chartUpload,
                onSelectTab = onSelectTab,
            )
        }

        // Download & Upload Result Cards
        item(key = "primary_speed_cards", contentType = "primary_speed_cards") {
            SpeedResultCards(uiState.finalDownloadMBps, uiState.finalUploadMBps)
        }

        // Latency & Jitter Cards
        item(key = "latency_jitter_cards", contentType = "latency_jitter_cards") {
            LatencyResultCards(uiState.latencyMs, uiState.jitterMs)
        }

        if (phase == SpeedTestPhase.COMPLETE && uiState.transfer != null) {
            item(key = "data_used", contentType = "data_used") {
                TestDataUsed(uiState.transfer)
                if (uiState.historySaveFailed) {
                    Text(
                        text = stringResource(R.string.speed_history_save_failed),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }

        // Action Pill ("Stop" while running, "Test again" when finished)
        item(key = "action_button", contentType = "action_button") {
            Spacer(modifier = Modifier.height(6.dp))
            if (running) {
                FilledTonalButton(
                    onClick = onStopTest,
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                ) {
                    Text(
                        text = stringResource(R.string.speed_test_stop_btn),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            } else {
                Button(
                    onClick = onStartTest,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                ) {
                    Text(
                        text = stringResource(R.string.speed_test_again_btn),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}
