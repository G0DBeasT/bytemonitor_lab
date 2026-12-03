package com.godbeast.datamonitor.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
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
import com.godbeast.datamonitor.data.speedtest.SpeedSample
import com.godbeast.datamonitor.data.speedtest.SpeedTestChartTab
import com.godbeast.datamonitor.data.speedtest.SpeedTestEngine
import com.godbeast.datamonitor.data.speedtest.SpeedTestPhase
import com.godbeast.datamonitor.data.speedtest.SpeedTestUiState
import com.godbeast.datamonitor.ui.components.SlidingPillSegmentedBar
import com.godbeast.datamonitor.ui.theme.LocalAppExtendedColors
import com.godbeast.datamonitor.ui.theme.bounceClick
import com.godbeast.datamonitor.ui.viewmodels.SpeedTestViewModel
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.sqrt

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
        ) {
            Text(
                text = stringResource(R.string.title_speed_test),
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground,
            )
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
                SpeedTestReadyView(onStartTest = { viewModel.startTest() })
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
                    .bounceClick(scaleDown = 0.92f) { onStartTest() },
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
        animationSpec = tween(durationMillis = 220, easing = LinearEasing),
        label = "SpeedTestProgress",
    )

    val phaseText = when (uiState.phase) {
        SpeedTestPhase.CONNECTING -> stringResource(R.string.speed_test_phase_connecting)
        SpeedTestPhase.LATENCY -> stringResource(R.string.speed_test_phase_latency)
        SpeedTestPhase.DOWNLOAD -> stringResource(R.string.speed_test_phase_download)
        SpeedTestPhase.UPLOAD -> stringResource(R.string.speed_test_phase_upload)
        SpeedTestPhase.COMPLETE -> ""
        SpeedTestPhase.ERROR -> uiState.errorMessage ?: stringResource(R.string.speed_test_error_generic)
        SpeedTestPhase.IDLE -> ""
    }

    val isGraphLive = (uiState.phase == SpeedTestPhase.DOWNLOAD && uiState.selectedTab == SpeedTestChartTab.DOWNLOAD) ||
        (uiState.phase == SpeedTestPhase.UPLOAD && uiState.selectedTab == SpeedTestChartTab.UPLOAD)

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

        // Smooth Live Graph Card
        item(key = "live_graph_card") {
            SpeedTestGraphCard(
                selectedTab = uiState.selectedTab,
                samples = uiState.activeSamples,
                liveMbps = uiState.activeLiveMbps,
                peakMbps = uiState.activePeakMbps,
                averageMbps = uiState.activeAverageMbps,
                isLiveSampling = isGraphLive,
                lineColor = if (uiState.selectedTab == SpeedTestChartTab.DOWNLOAD) {
                    extendedColors.chartDownload
                } else {
                    extendedColors.chartUpload
                },
                onSelectTab = onSelectTab,
            )
        }

        // Download & Upload Result Cards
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

        // Action Pill ("Stop" while running, "Test again" when finished)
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
    samples: List<SpeedSample>,
    liveMbps: Double?,
    peakMbps: Double?,
    averageMbps: Double?,
    isLiveSampling: Boolean,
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
            SlidingPillSegmentedBar(
                options = listOf(
                    stringResource(R.string.label_download),
                    stringResource(R.string.label_upload),
                ),
                selectedIndex = if (selectedTab == SpeedTestChartTab.DOWNLOAD) 0 else 1,
                onSelect = { idx ->
                    onSelectTab(if (idx == 0) SpeedTestChartTab.DOWNLOAD else SpeedTestChartTab.UPLOAD)
                },
                height = 42.dp,
            )

            Spacer(modifier = Modifier.height(14.dp))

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
                        tabKey = selectedTab,
                        samples = samples,
                        isLiveSampling = isLiveSampling,
                        lineColor = lineColor,
                        gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.28f),
                        labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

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

/**
 * 60/120fps fixed-time left-to-right Monotone Cubic Hermite Spline chart:
 * - Plots each sample at its elapsed phase fraction (zero horizontal squishing).
 * - Smoothly interpolates the leading tip and Y-axis ceiling transitions.
 */
@Composable
private fun LiveSpeedLineChart(
    tabKey: SpeedTestChartTab,
    samples: List<SpeedSample>,
    isLiveSampling: Boolean,
    lineColor: Color,
    gridColor: Color,
    labelColor: Color,
    modifier: Modifier = Modifier,
) {
    val rawMax = samples.maxOfOrNull { it.mbps }?.coerceAtLeast(1f) ?: 1f
    val targetCeiling = computeNiceCeiling(rawMax)

    val animatedCeiling by animateFloatAsState(
        targetValue = targetCeiling.toFloat(),
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "SpeedChartCeiling",
    )

    val tipProgress = remember(tabKey) { Animatable(1f) }
    var lastObservedSize by remember(tabKey) { mutableIntStateOf(samples.size) }

    LaunchedEffect(tabKey, samples.size) {
        val currentSize = samples.size
        if (isLiveSampling && currentSize == lastObservedSize + 1 && currentSize >= 2) {
            tipProgress.snapTo(0f)
            tipProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = SpeedTestEngine.SAMPLE_INTERVAL_MS.toInt(),
                    easing = LinearEasing,
                ),
            )
        } else {
            tipProgress.snapTo(1f)
        }
        lastObservedSize = currentSize
    }

    val ticks = remember(targetCeiling) {
        listOf(
            targetCeiling,
            (targetCeiling * 2f / 3f).toInt(),
            (targetCeiling / 3f).toInt(),
            0,
        )
    }

    val dashEffect = remember { PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f) }

    Row(modifier = modifier) {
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

        Canvas(
            modifier = Modifier
                .weight(1f)
                .fillMaxSize()
                .padding(vertical = 10.dp),
        ) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f || samples.isEmpty()) return@Canvas

            val safeCeiling = animatedCeiling.coerceAtLeast(1f)

            for (i in 0..3) {
                val y = h * (i / 3f)
                drawLine(
                    color = gridColor,
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = if (i in 1..2) dashEffect else null,
                )
            }

            fun valueToY(mbps: Float): Float {
                val ratio = (mbps / safeCeiling).coerceIn(0f, 1f)
                return h - (ratio * h)
            }

            // Build time-anchored screen coordinates; anchor start at x = 0 so curve sweeps smoothly left -> right
            val pts = ArrayList<Offset>(samples.size + 1)
            val firstSample = samples.first()
            if (firstSample.fraction > 0.005f) {
                pts.add(Offset(0f, valueToY(firstSample.mbps)))
            }

            val t = tipProgress.value.coerceIn(0f, 1f)
            val lastIdx = samples.lastIndex

            for (i in 0 until lastIdx) {
                val s = samples[i]
                pts.add(Offset((s.fraction.coerceIn(0f, 1f)) * w, valueToY(s.mbps)))
            }

            if (samples.size == 1) {
                pts.add(Offset((firstSample.fraction.coerceIn(0.02f, 1f)) * w, valueToY(firstSample.mbps)))
            } else {
                val prev = samples[lastIdx - 1]
                val curr = samples[lastIdx]
                val interpFrac = prev.fraction + (curr.fraction - prev.fraction) * t
                val interpMbps = prev.mbps + (curr.mbps - prev.mbps) * t
                pts.add(Offset(interpFrac.coerceIn(0f, 1f) * w, valueToY(interpMbps)))
            }

            if (pts.size < 2) return@Canvas

            // Fritsch–Carlson Monotone Cubic Hermite Spline (zero overshoot, silky curves)
            val n = pts.size
            val dx = FloatArray(n - 1)
            val slopes = FloatArray(n - 1)
            for (i in 0 until n - 1) {
                dx[i] = (pts[i + 1].x - pts[i].x).coerceAtLeast(0.0001f)
                slopes[i] = (pts[i + 1].y - pts[i].y) / dx[i]
            }

            val tangents = FloatArray(n)
            tangents[0] = slopes[0]
            tangents[n - 1] = slopes[n - 2]
            for (i in 1 until n - 1) {
                tangents[i] = if (slopes[i - 1] * slopes[i] <= 0f) {
                    0f
                } else {
                    (slopes[i - 1] + slopes[i]) * 0.5f
                }
            }
            // Clamp tangents to preserve monotonicity (no artificial dips below 0 or overshoots)
            for (i in 0 until n - 1) {
                if (slopes[i] == 0f) {
                    tangents[i] = 0f
                    tangents[i + 1] = 0f
                } else {
                    val a = tangents[i] / slopes[i]
                    val b = tangents[i + 1] / slopes[i]
                    val sq = a * a + b * b
                    if (sq > 9f) {
                        val scale = 3f / sqrt(sq)
                        tangents[i] = scale * a * slopes[i]
                        tangents[i + 1] = scale * b * slopes[i]
                    }
                }
            }

            val strokePath = Path().apply { moveTo(pts[0].x, pts[0].y) }
            val fillPath = Path().apply {
                moveTo(pts[0].x, h)
                lineTo(pts[0].x, pts[0].y)
            }

            for (i in 0 until n - 1) {
                val p0 = pts[i]
                val p1 = pts[i + 1]
                val step = dx[i] / 3f
                val c1x = p0.x + step
                val c1y = (p0.y + tangents[i] * step).coerceIn(0f, h)
                val c2x = p1.x - step
                val c2y = (p1.y - tangents[i + 1] * step).coerceIn(0f, h)
                strokePath.cubicTo(c1x, c1y, c2x, c2y, p1.x, p1.y)
                fillPath.cubicTo(c1x, c1y, c2x, c2y, p1.x, p1.y)
            }

            val tip = pts.last()
            fillPath.lineTo(tip.x, h)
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
                    width = 2.5.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )

            if (isLiveSampling) {
                drawCircle(
                    color = lineColor.copy(alpha = 0.24f),
                    radius = 8.dp.toPx(),
                    center = tip,
                )
                drawCircle(
                    color = lineColor,
                    radius = 3.8.dp.toPx(),
                    center = tip,
                )
            }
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
