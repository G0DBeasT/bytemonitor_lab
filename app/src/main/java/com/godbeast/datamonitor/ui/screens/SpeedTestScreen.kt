package com.godbeast.datamonitor.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.EaseInOutCubic
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.speedtest.NetworkBestMetrics
import com.godbeast.datamonitor.data.speedtest.SpeedTestChartTab
import com.godbeast.datamonitor.data.speedtest.SpeedTestPhase
import com.godbeast.datamonitor.data.speedtest.SpeedTestRun
import com.godbeast.datamonitor.data.speedtest.SpeedTestUiState
import com.godbeast.datamonitor.ui.theme.LocalAppExtendedColors
import com.godbeast.datamonitor.ui.theme.bounceClick
import com.godbeast.datamonitor.ui.viewmodels.SpeedTestViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil

@Composable
fun SpeedTestScreen(
    viewModel: SpeedTestViewModel,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.title_speed_test),
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground,
            )

            if (uiState.recentRuns.isNotEmpty()) {
                IconButton(onClick = { viewModel.clearHistory() }) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = stringResource(R.string.cd_clear_speed_history),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        AnimatedContent(
            targetState = uiState.hasStartedSession,
            transitionSpec = {
                (fadeIn(tween(320, easing = FastOutSlowInEasing)) +
                    scaleIn(initialScale = 0.94f, animationSpec = tween(320, easing = FastOutSlowInEasing)))
                    .togetherWith(
                        fadeOut(tween(220)) +
                            scaleOut(targetScale = 0.94f, animationSpec = tween(220))
                    )
            },
            label = "SpeedTestModeTransition",
            modifier = Modifier.weight(1f),
        ) { started ->
            if (!started) {
                SpeedTestReadyView(
                    onStartTest = { viewModel.startTest() },
                )
            } else {
                SpeedTestActiveView(
                    uiState = uiState,
                    onSelectTab = { viewModel.selectChartTab(it) },
                    onStartTest = { viewModel.startTest() },
                    onStopTest = { viewModel.stopTest() },
                )
            }
        }
    }
}

@Composable
private fun SpeedTestReadyView(
    onStartTest: () -> Unit,
) {
    val navBarsBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val infiniteTransition = rememberInfiniteTransition(label = "StartCirclePulse")

    val pulseScale1 by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.32f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = EaseInOutCubic),
            repeatMode = RepeatMode.Restart,
        ),
        label = "PulseScale1",
    )
    val pulseAlpha1 by infiniteTransition.animateFloat(
        initialValue = 0.32f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = EaseInOutCubic),
            repeatMode = RepeatMode.Restart,
        ),
        label = "PulseAlpha1",
    )

    val pulseScale2 by infiniteTransition.animateFloat(
        initialValue = 1.0f,
        targetValue = 1.18f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, delayMillis = 500, easing = EaseInOutCubic),
            repeatMode = RepeatMode.Restart,
        ),
        label = "PulseScale2",
    )
    val pulseAlpha2 by infiniteTransition.animateFloat(
        initialValue = 0.24f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, delayMillis = 500, easing = EaseInOutCubic),
            repeatMode = RepeatMode.Restart,
        ),
        label = "PulseAlpha2",
    )

    val primaryColor = MaterialTheme.colorScheme.primary
    val primaryContainer = MaterialTheme.colorScheme.primaryContainer
    val onPrimaryContainer = MaterialTheme.colorScheme.onPrimaryContainer

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp)
            .padding(bottom = 88.dp + navBarsBottom),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = stringResource(R.string.speed_test_ready_title),
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = stringResource(R.string.speed_test_ready_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(44.dp))

        // Large Animated Circular "Start test" Button
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(256.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(196.dp)
                    .graphicsLayer {
                        scaleX = pulseScale1
                        scaleY = pulseScale1
                        alpha = pulseAlpha1
                    }
                    .clip(CircleShape)
                    .border(2.dp, primaryColor, CircleShape)
            )
            Box(
                modifier = Modifier
                    .size(196.dp)
                    .graphicsLayer {
                        scaleX = pulseScale2
                        scaleY = pulseScale2
                        alpha = pulseAlpha2
                    }
                    .clip(CircleShape)
                    .background(primaryColor.copy(alpha = 0.18f))
            )

            Surface(
                shape = CircleShape,
                color = primaryContainer,
                border = BorderStroke(2.dp, primaryColor.copy(alpha = 0.65f)),
                shadowElevation = 10.dp,
                tonalElevation = 6.dp,
                modifier = Modifier
                    .size(192.dp)
                    .bounceClick(scaleDown = 0.92f) {
                        onStartTest()
                    },
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.radialGradient(
                                colors = listOf(
                                    primaryColor.copy(alpha = 0.22f),
                                    Color.Transparent,
                                )
                            )
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Speed,
                            contentDescription = null,
                            tint = onPrimaryContainer,
                            modifier = Modifier.size(34.dp),
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.speed_test_start_btn),
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 20.sp,
                            ),
                            color = onPrimaryContainer,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SpeedTestActiveView(
    uiState: SpeedTestUiState,
    onSelectTab: (SpeedTestChartTab) -> Unit,
    onStartTest: () -> Unit,
    onStopTest: () -> Unit,
) {
    val navBarsBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val extendedColors = LocalAppExtendedColors.current

    val animatedProgress by animateFloatAsState(
        targetValue = uiState.progress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 280, easing = LinearEasing),
        label = "SpeedTestProgress",
    )

    val phaseText = when (uiState.phase) {
        SpeedTestPhase.CONNECTING -> stringResource(R.string.speed_test_phase_connecting)
        SpeedTestPhase.LATENCY -> stringResource(R.string.speed_test_phase_latency)
        SpeedTestPhase.DOWNLOAD -> stringResource(R.string.speed_test_phase_download)
        SpeedTestPhase.UPLOAD -> stringResource(R.string.speed_test_phase_upload)
        SpeedTestPhase.PACKET_LOSS -> stringResource(R.string.speed_test_phase_packet_loss)
        SpeedTestPhase.COMPLETE -> ""
        SpeedTestPhase.ERROR -> uiState.errorMessage ?: stringResource(R.string.speed_test_error_generic)
        SpeedTestPhase.IDLE -> ""
    }

    LazyColumn(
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
        item(key = "progress_banner") {
            AnimatedVisibility(
                visible = uiState.isRunning || uiState.phase == SpeedTestPhase.ERROR,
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
                        color = if (uiState.phase == SpeedTestPhase.ERROR) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    if (uiState.isRunning) {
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

        // Live Graph Card with Download / Upload Segmented Pill
        item(key = "live_graph_card") {
            SpeedTestGraphCard(
                selectedTab = uiState.selectedTab,
                samples = uiState.activeSamples,
                liveMbps = uiState.activeLiveMbps,
                peakMbps = uiState.activePeakMbps,
                averageMbps = uiState.activeAverageMbps,
                lineColor = if (uiState.selectedTab == SpeedTestChartTab.DOWNLOAD) {
                    extendedColors.chartDownload
                } else {
                    extendedColors.chartUpload
                },
                onSelectTab = onSelectTab,
            )
        }

        // Primary Download & Upload Result Cards
        item(key = "primary_speed_cards") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                HighlightMetricCard(
                    label = stringResource(R.string.label_download),
                    value = formatMbps(uiState.finalDownloadMbps),
                    modifier = Modifier.weight(1f),
                )
                HighlightMetricCard(
                    label = stringResource(R.string.label_upload),
                    value = formatMbps(uiState.finalUploadMbps),
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Latency & Jitter Cards
        item(key = "latency_jitter_cards") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                InfoMetricCard(
                    label = stringResource(R.string.speed_test_latency),
                    value = formatMs(uiState.latencyMs),
                    modifier = Modifier.weight(1f),
                )
                InfoMetricCard(
                    label = stringResource(R.string.speed_test_jitter),
                    value = formatMs(uiState.jitterMs),
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // Packet Loss
        item(key = "packet_loss_card") {
            InfoMetricCard(
                label = stringResource(R.string.speed_test_packet_loss),
                value = uiState.packetLossPercent?.let { "$it%" } ?: "-",
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // IPv4, IPv6, Server, Provider
        item(key = "ipv4_card") {
            InfoMetricCard(
                label = stringResource(R.string.speed_test_ipv4),
                value = uiState.ipv4Address ?: "-",
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item(key = "ipv6_card") {
            InfoMetricCard(
                label = stringResource(R.string.speed_test_ipv6),
                value = uiState.ipv6Address ?: "-",
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item(key = "server_card") {
            InfoMetricCard(
                label = stringResource(R.string.speed_test_server),
                value = uiState.serverLabel ?: "-",
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item(key = "provider_card") {
            InfoMetricCard(
                label = stringResource(R.string.speed_test_provider),
                value = uiState.providerLabel ?: "-",
                modifier = Modifier.fillMaxWidth(),
            )
        }

        // Best on this network
        uiState.bestOnNetwork?.let { best ->
            item(key = "best_on_network_section") {
                BestOnNetworkSection(best = best)
            }
        }

        // Recent runs
        if (uiState.recentRuns.isNotEmpty()) {
            item(key = "recent_runs_header") {
                Text(
                    text = stringResource(R.string.speed_test_recent_runs),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp, start = 4.dp),
                )
            }
            items(
                items = uiState.recentRuns,
                key = { "run_${it.timestampMillis}" },
            ) { run ->
                RecentRunCard(run = run)
            }
        }

        // Bottom Action Pill ("Stop" while running, "Test again" when finished)
        item(key = "action_button") {
            Spacer(modifier = Modifier.height(6.dp))
            if (uiState.isRunning) {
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

@Composable
private fun SpeedTestGraphCard(
    selectedTab: SpeedTestChartTab,
    samples: List<Float>,
    liveMbps: Double?,
    peakMbps: Double?,
    averageMbps: Double?,
    lineColor: Color,
    onSelectTab: (SpeedTestChartTab) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            // Segmented Pill Toggle: Download | Upload
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SegmentedTabItem(
                        label = stringResource(R.string.label_download),
                        selected = selectedTab == SpeedTestChartTab.DOWNLOAD,
                        onClick = { onSelectTab(SpeedTestChartTab.DOWNLOAD) },
                        modifier = Modifier.weight(1f),
                    )
                    SegmentedTabItem(
                        label = stringResource(R.string.label_upload),
                        selected = selectedTab == SpeedTestChartTab.UPLOAD,
                        onClick = { onSelectTab(SpeedTestChartTab.UPLOAD) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Live Speed Indicator Dot + Value
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(lineColor)
                )
                Text(
                    text = formatMbps(liveMbps),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = lineColor,
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Live Area/Line Chart
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(176.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (samples.isEmpty()) {
                    Text(
                        text = stringResource(R.string.speed_test_waiting_sample),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LiveSpeedLineChart(
                        samples = samples,
                        lineColor = lineColor,
                        gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                        labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Peak & Average Footer
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.speed_test_peak),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = formatMbps(peakMbps),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.speed_test_average),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = formatMbps(averageMbps),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun SegmentedTabItem(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bgColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
        animationSpec = tween(220),
        label = "SegTabBg",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = tween(220),
        label = "SegTabText",
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .clip(CircleShape)
            .background(bgColor)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            ),
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LiveSpeedLineChart(
    samples: List<Float>,
    lineColor: Color,
    gridColor: Color,
    labelColor: Color,
    modifier: Modifier = Modifier,
) {
    val rawMax = samples.maxOrNull()?.coerceAtLeast(1f) ?: 1f
    val ceiling = computeNiceCeiling(rawMax)
    val ticks = remember(ceiling) {
        listOf(
            ceiling,
            (ceiling * 2f / 3f).toInt(),
            (ceiling / 3f).toInt(),
            0,
        )
    }

    Row(modifier = modifier) {
        // Y-axis numeric labels
        Column(
            modifier = Modifier
                .width(34.dp)
                .fillMaxSize()
                .padding(vertical = 4.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.Start,
        ) {
            ticks.forEach { tick ->
                Text(
                    text = tick.toString(),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Normal,
                    ),
                    color = labelColor,
                )
            }
        }

        // Line & gradient area canvas
        Canvas(
            modifier = Modifier
                .weight(1f)
                .fillMaxSize()
                .padding(vertical = 10.dp),
        ) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            // Horizontal subtle gridlines
            for (i in 0..3) {
                val y = h * (i / 3f)
                drawLine(
                    color = gridColor,
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = 1.dp.toPx(),
                )
            }

            if (samples.size == 1) {
                val y = h - (samples.first().coerceIn(0f, ceiling.toFloat()) / ceiling.toFloat()) * h
                drawLine(
                    color = lineColor,
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = 2.2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                return@Canvas
            }

            val stepX = w / (samples.size - 1).coerceAtLeast(1)
            val strokePath = Path()
            val fillPath = Path()

            samples.forEachIndexed { idx, value ->
                val x = idx * stepX
                val ratio = (value / ceiling.toFloat()).coerceIn(0f, 1f)
                val y = h - (ratio * h)
                if (idx == 0) {
                    strokePath.moveTo(x, y)
                    fillPath.moveTo(x, h)
                    fillPath.lineTo(x, y)
                } else {
                    strokePath.lineTo(x, y)
                    fillPath.lineTo(x, y)
                }
            }
            fillPath.lineTo(w, h)
            fillPath.close()

            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        lineColor.copy(alpha = 0.28f),
                        lineColor.copy(alpha = 0.02f),
                    ),
                    startY = 0f,
                    endY = h,
                ),
            )

            drawPath(
                path = strokePath,
                color = lineColor,
                style = Stroke(
                    width = 2.2.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )
        }
    }
}

@Composable
private fun HighlightMetricCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = 22.sp,
                ),
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun InfoMetricCard(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun BestOnNetworkSection(best: NetworkBestMetrics) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = stringResource(R.string.speed_test_best_on_network),
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            InfoMetricCard(
                label = stringResource(R.string.label_download),
                value = formatMbps(best.bestDownloadMbps),
                modifier = Modifier.weight(1f),
            )
            InfoMetricCard(
                label = stringResource(R.string.label_upload),
                value = formatMbps(best.bestUploadMbps),
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            InfoMetricCard(
                label = stringResource(R.string.speed_test_latency),
                value = formatMs(best.bestLatencyMs),
                modifier = Modifier.weight(1f),
            )
            InfoMetricCard(
                label = stringResource(R.string.speed_test_jitter),
                value = formatMs(best.bestJitterMs),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun RecentRunCard(run: SpeedTestRun) {
    val formatter = remember { SimpleDateFormat("dd/MM/yy HH:mm", Locale.getDefault()) }
    val dateStr = remember(run.timestampMillis) { formatter.format(Date(run.timestampMillis)) }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Text(
                text = dateStr,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = formatMbps(run.downloadMbps),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = formatMbps(run.uploadMbps),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun formatMbps(value: Double?): String {
    if (value == null || value.isNaN() || value.isInfinite()) return "-"
    return String.format(Locale.US, "%.1f Mbps", value.coerceAtLeast(0.0))
}

private fun formatMs(value: Double?): String {
    if (value == null || value.isNaN() || value.isInfinite()) return "-"
    return String.format(Locale.US, "%.1f ms", value.coerceAtLeast(0.0))
}

private fun computeNiceCeiling(rawMax: Float): Int {
    val padded = ceil(rawMax * 1.15f).toInt().coerceAtLeast(1)
    return when {
        padded <= 5 -> padded
        padded <= 30 -> ((padded + 2) / 3) * 3
        padded <= 100 -> ((padded + 9) / 10) * 10
        else -> ((padded + 24) / 25) * 25
    }
}
