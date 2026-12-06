package com.godbeast.datamonitor.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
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
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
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
                    val phaseDurationSec = if (selectedTab == SpeedTestChartTab.DOWNLOAD) {
                        SpeedTestEngine.DOWNLOAD_DURATION_MS / 1000f
                    } else {
                        SpeedTestEngine.UPLOAD_DURATION_MS / 1000f
                    }
                    key(selectedTab) {
                        LiveSpeedLineChart(
                            samples = samples,
                            phaseDurationSec = phaseDurationSec,
                            isLiveSampling = isLiveSampling,
                            lineColor = lineColor,
                            gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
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

// ---------------------------------------------------------------------------
// Live speed graph: both axes grow while the test runs and the curve
// compresses smoothly (animated axis maxima), head of the line glides
// between samples instead of jumping.
// ---------------------------------------------------------------------------
private val CHART_TIME_STEPS = floatArrayOf(2.5f, 5f, 7.5f, 10f, 12.5f, 15f, 20f, 30f)
private val CHART_SPEED_STEPS = floatArrayOf(
    5f, 10f, 20f, 25f, 50f, 75f, 100f, 150f, 200f, 300f, 500f, 750f,
    1000f, 1500f, 2000f, 3000f, 5000f,
)

@Composable
private fun LiveSpeedLineChart(
    samples: List<SpeedSample>,
    phaseDurationSec: Float,
    isLiveSampling: Boolean,
    lineColor: Color,
    gridColor: Color,
    labelColor: Color,
    modifier: Modifier = Modifier,
) {
    val textMeasurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = 11.sp,
        fontWeight = FontWeight.Normal,
        color = labelColor,
    )

    val lastIndex = (samples.size - 1).coerceAtLeast(0)
    val peak = samples.maxOfOrNull { it.mbps } ?: 0f
    val lastTimeSec = (samples.lastOrNull()?.fraction ?: 0f) * phaseDurationSec

    // Head glides smoothly from sample to sample (no stair-stepping)
    val head by animateFloatAsState(
        targetValue = lastIndex.toFloat(),
        animationSpec = tween(
            durationMillis = SpeedTestEngine.SAMPLE_INTERVAL_MS.toInt() + 15,
            easing = LinearEasing,
        ),
        label = "SpeedChartHead",
    )
    // Axis maxima: target jumps in "nice" steps, displayed value eases to it
    val xTarget = chartNiceCeil(
        CHART_TIME_STEPS,
        min(phaseDurationSec, max(2.5f, lastTimeSec * 1.08f)),
    )
    val yTarget = chartNiceCeil(CHART_SPEED_STEPS, max(5f, peak * 1.15f))
    val xMax by animateFloatAsState(
        targetValue = xTarget,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "SpeedChartXMax",
    )
    val yMax by animateFloatAsState(
        targetValue = yTarget,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "SpeedChartYMax",
    )

    Canvas(modifier = modifier.clipToBounds()) {
        val maxYLabelWidth = textMeasurer.measure(chartFormat(yTarget, ""), labelStyle).size.width
        val leftPad = max(34.dp.toPx(), maxYLabelWidth + 8.dp.toPx())
        val rightPad = 10.dp.toPx()
        val topPad = 10.dp.toPx()
        val bottomPad = 20.dp.toPx()
        val w = size.width - leftPad - rightPad
        val h = size.height - topPad - bottomPad
        if (w <= 0f || h <= 0f || samples.isEmpty()) return@Canvas

        fun px(t: Float) = leftPad + (t / xMax) * w
        fun py(v: Float) = topPad + h - (v / yMax).coerceIn(0f, 1f) * h

        // ---- Y grid + labels ----
        val yStep = chartNiceStep(yMax, 4)
        var v = 0f
        while (v <= yMax + yStep * 0.001f) {
            val y = py(v)
            drawLine(
                color = gridColor,
                start = Offset(leftPad, y),
                end = Offset(leftPad + w, y),
                strokeWidth = 1.dp.toPx(),
            )
            val layout = textMeasurer.measure(chartFormat(v, ""), labelStyle)
            drawText(
                textLayoutResult = layout,
                topLeft = Offset(
                    leftPad - 6.dp.toPx() - layout.size.width,
                    y - layout.size.height / 2f,
                ),
            )
            v += yStep
        }

        // ---- X labels (seconds) ----
        val xStep = chartNiceStep(xMax, 4)
        var t = 0f
        while (t <= xMax + xStep * 0.001f) {
            val layout = textMeasurer.measure(chartFormat(t, "s"), labelStyle)
            val x = (px(t) - layout.size.width / 2f)
                .coerceIn(leftPad - layout.size.width / 2f, size.width - layout.size.width.toFloat())
            drawText(
                textLayoutResult = layout,
                topLeft = Offset(x, topPad + h + 4.dp.toPx()),
            )
            t += xStep
        }

        // ---- Points up to the (animated) head ----
        val clampedHead = head.coerceIn(0f, lastIndex.toFloat())
        val whole = floor(clampedHead).toInt().coerceIn(0, lastIndex)
        val frac = (clampedHead - whole).coerceIn(0f, 1f)

        val pts = ArrayList<Offset>(whole + 3)
        val firstSample = samples[0]
        val firstTimeSec = (firstSample.fraction * phaseDurationSec).coerceAtLeast(0f)
        if (firstTimeSec > 0.01f) {
            pts.add(Offset(px(0f), py(firstSample.mbps)))
        }

        for (i in 0..whole) {
            val s = samples[i]
            val ptX = px(s.fraction * phaseDurationSec)
            val ptY = py(s.mbps)
            if (pts.isEmpty() || ptX > pts.last().x + 0.05f) {
                pts.add(Offset(ptX, ptY))
            } else {
                pts[pts.lastIndex] = Offset(pts.last().x, ptY)
            }
        }

        if (frac > 0.01f && whole < lastIndex) {
            val curr = samples[whole]
            val next = samples[whole + 1]
            val it = lerp(curr.fraction * phaseDurationSec, next.fraction * phaseDurationSec, frac)
            val iv = lerp(curr.mbps, next.mbps, frac)
            val tipX = px(it)
            val tipY = py(iv)
            if (pts.isEmpty() || tipX > pts.last().x + 0.05f) {
                pts.add(Offset(tipX, tipY))
            } else {
                pts[pts.lastIndex] = Offset(pts.last().x, tipY)
            }
        }

        val bottomY = topPad + h
        if (pts.size >= 2) {
            // Fritsch–Carlson Monotone Cubic Hermite Spline (smooth, zero overshoot)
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

            val line = Path().apply { moveTo(pts[0].x, pts[0].y) }
            val fill = Path().apply {
                moveTo(pts[0].x, bottomY)
                lineTo(pts[0].x, pts[0].y)
            }

            for (i in 0 until n - 1) {
                val p0 = pts[i]
                val p1 = pts[i + 1]
                val step = dx[i] / 3f
                val c1x = p0.x + step
                val c1y = (p0.y + tangents[i] * step).coerceIn(topPad, bottomY)
                val c2x = p1.x - step
                val c2y = (p1.y - tangents[i + 1] * step).coerceIn(topPad, bottomY)
                line.cubicTo(c1x, c1y, c2x, c2y, p1.x, p1.y)
                fill.cubicTo(c1x, c1y, c2x, c2y, p1.x, p1.y)
            }

            val tip = pts.last()
            fill.lineTo(tip.x, bottomY)
            fill.close()

            drawPath(
                path = fill,
                brush = Brush.verticalGradient(
                    colors = listOf(lineColor.copy(alpha = 0.30f), lineColor.copy(alpha = 0.02f)),
                    startY = topPad,
                    endY = bottomY,
                ),
            )
            drawPath(
                path = line,
                color = lineColor,
                style = Stroke(
                    width = 2.6.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )
        }

        // ---- Head dot with soft glow ----
        val tip = pts.last()
        if (isLiveSampling) {
            drawCircle(
                color = lineColor.copy(alpha = 0.22f),
                radius = 9.dp.toPx(),
                center = tip,
            )
        }
        drawCircle(
            color = lineColor,
            radius = if (isLiveSampling) 4.5.dp.toPx() else 3.5.dp.toPx(),
            center = tip,
        )
    }
}

private fun chartNiceCeil(steps: FloatArray, value: Float): Float =
    steps.firstOrNull { it >= value } ?: (ceil(value / steps.last()) * steps.last())

private fun chartNiceStep(range: Float, targetTicks: Int): Float {
    val raw = (range / targetTicks).coerceAtLeast(0.001f)
    val pow10 = 10f.pow(floor(log10(raw)))
    val m = raw / pow10
    return pow10 * when {
        m < 1.5f -> 1f
        m < 3.5f -> 2f
        m < 7.5f -> 5f
        else -> 10f
    }
}

private fun chartFormat(value: Float, suffix: String): String =
    if (abs(value - value.roundToInt()) < 0.01f) "${value.roundToInt()}$suffix"
    else String.format(Locale.US, "%.1f%s", value, suffix)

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
