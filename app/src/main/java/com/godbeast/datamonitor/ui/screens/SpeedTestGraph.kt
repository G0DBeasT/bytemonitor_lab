package com.godbeast.datamonitor.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.speedtest.SpeedSample
import com.godbeast.datamonitor.data.speedtest.SpeedTestChartTab
import com.godbeast.datamonitor.data.speedtest.SpeedTestEngine
import com.godbeast.datamonitor.data.speedtest.SpeedTestPhase
import com.godbeast.datamonitor.ui.components.SlidingPillSegmentedBar
import com.godbeast.datamonitor.utils.SizeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

@Composable
internal fun SpeedTestGraphCard(
    selectedTab: SpeedTestChartTab,
    downloadSamples: List<SpeedSample>,
    uploadSamples: List<SpeedSample>,
    phase: SpeedTestPhase,
    downloadColor: Color,
    uploadColor: Color,
    onSelectTab: (SpeedTestChartTab) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val swipe = remember(scope) { SpeedGraphSwipe(scope, selectedTab.ordinal) }
    LaunchedEffect(selectedTab) { swipe.select(selectedTab.ordinal) }

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
                .onSizeChanged { swipe.widthPx = it.width.coerceAtLeast(1).toFloat() }
                .draggable(
                    state = rememberDraggableState(swipe::dragBy),
                    orientation = Orientation.Horizontal,
                    reverseDirection = LocalLayoutDirection.current == LayoutDirection.Rtl,
                    onDragStarted = { swipe.startDrag() },
                    onDragStopped = { velocity ->
                        onSelectTab(SpeedTestChartTab.entries[swipe.release(velocity)])
                    },
                ),
        ) {
            SlidingPillSegmentedBar(
                options = listOf(
                    stringResource(R.string.label_download),
                    stringResource(R.string.label_upload),
                ),
                position = { swipe.position },
                onSelect = { index ->
                    swipe.select(index)
                    onSelectTab(SpeedTestChartTab.entries[index])
                },
                height = 42.dp,
            )

            Spacer(modifier = Modifier.height(10.dp))
            val download by remember(swipe) { derivedStateOf { swipe.position <= 0.5f } }
            val samples = if (download) downloadSamples else uploadSamples
            val downloadPeak = remember(downloadSamples) { downloadSamples.maxOfOrNull { it.mbPerSec } ?: 0f }
            val uploadPeak = remember(uploadSamples) { uploadSamples.maxOfOrNull { it.mbPerSec } ?: 0f }
            val labelStyle = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                fontWeight = FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // Use the same label column for both curves so the origin stays put during a swipe.
            val measurer = rememberTextMeasurer()
            val zero = remember(measurer, labelStyle) { measurer.measure("0", labelStyle) }
            val maxScale = chartUpperBound(max(downloadPeak, uploadPeak))
            val labelWidth = remember(measurer, labelStyle, maxScale) {
                max(
                    measurer.measure("0.0", labelStyle).size.width,
                    measurer.measure(chartFormat(maxScale), labelStyle).size.width,
                ).toFloat()
            }
            val plotLeft = labelWidth + with(LocalDensity.current) { TickGap.toPx() }
            val verticalInset = zero.size.height / 2f
            val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(224.dp)
                    .drawBehind {
                        val bottom = size.height - verticalInset
                        drawLine(gridColor, Offset(plotLeft, verticalInset), Offset(plotLeft, bottom), 1.dp.toPx())
                        drawText(zero, topLeft = Offset(labelWidth - zero.size.width, bottom - verticalInset))
                    },
                contentAlignment = Alignment.Center,
            ) {
                // Both series are transparent at halfway. Never mix sample indices or axis scales.
                val wave = Modifier.graphicsLayer { alpha = waveAlpha(swipe.position, download) }
                if (samples.isEmpty()) {
                    Text(
                        text = stringResource(R.string.speed_test_waiting_sample),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = wave,
                    )
                } else {
                    val durationMs = if (download) {
                        SpeedTestEngine.DOWNLOAD_DURATION_MS
                    } else {
                        SpeedTestEngine.UPLOAD_DURATION_MS
                    }
                    val livePhase = if (download) SpeedTestPhase.DOWNLOAD else SpeedTestPhase.UPLOAD
                    key(download) {
                        LiveSpeedLineChart(
                            samples = samples,
                            peak = if (download) downloadPeak else uploadPeak,
                            plotLeft = plotLeft,
                            verticalInset = verticalInset,
                            phaseDurationSec = durationMs / 1000f,
                            isLiveSampling = phase == livePhase,
                            verticalScale = { waveScale(swipe.position, download) },
                            lineColor = if (download) downloadColor else uploadColor,
                            gridColor = gridColor,
                            labelStyle = labelStyle,
                            peakLabelColor = MaterialTheme.colorScheme.onSurface,
                            peakLabelPrefix = stringResource(R.string.speed_test_peak),
                            modifier = wave.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }
}

private val TickGap = 6.dp

// ---------------------------------------------------------------------------
// Live speed graph (origin-anchored, compressing X-axis)
//  * The curve always starts at the origin (0s on the left).
//  * While sampling is live, the head pointer stays pinned at the right edge
//    moving only vertically as previous samples compress leftward.
//  * When the phase finishes, the pulsing pointer fades out and the full
//    0..end graph remains on screen.
// ---------------------------------------------------------------------------
private val CHART_SPEED_STEPS = floatArrayOf(
    0.5f, 1f, 2f, 2.5f, 5f, 7.5f, 10f, 15f, 20f, 25f, 30f, 50f, 75f,
    100f, 150f, 200f, 300f, 500f, 750f, SizeFormatter.UNIT_STEP.toFloat(),
)

@Composable
private fun LiveSpeedLineChart(
    samples: List<SpeedSample>,
    peak: Float,
    plotLeft: Float,
    verticalInset: Float,
    phaseDurationSec: Float,
    isLiveSampling: Boolean,
    verticalScale: () -> Float,
    lineColor: Color,
    gridColor: Color,
    labelStyle: TextStyle,
    peakLabelColor: Color,
    peakLabelPrefix: String,
    modifier: Modifier = Modifier,
) {
    val textMeasurer = rememberTextMeasurer(cacheSize = 32)
    val peakLabelStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = 11.5.sp,
        fontWeight = FontWeight.SemiBold,
        color = peakLabelColor,
    )

    val lastIndex = (samples.size - 1).coerceAtLeast(0)
    val firstPositive = remember(samples) { samples.indexOfFirst { it.mbPerSec > 0f } }

    // Constant-velocity glide between samples so the axis compresses smoothly frame-by-frame
    val head by animateFloatAsState(
        targetValue = lastIndex.toFloat(),
        animationSpec = tween(
            durationMillis = SpeedTestEngine.SAMPLE_INTERVAL_MS.toInt() + 15,
            easing = LinearEasing,
        ),
        label = "SpeedChartHead",
    )
    // 1 = live pointer visible at right edge, 0 = phase finished (pointer faded out)
    val liveMix by animateFloatAsState(
        targetValue = if (isLiveSampling) 1f else 0f,
        animationSpec = tween(durationMillis = 550, easing = FastOutSlowInEasing),
        label = "SpeedChartLiveMix",
    )

    val yTarget = chartUpperBound(peak)
    val yMax by animateFloatAsState(
        targetValue = yTarget,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "SpeedChartYMax",
    )

    val peakAlpha by animateFloatAsState(
        targetValue = if (peak > 0.001f) 1f else 0f,
        animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
        label = "SpeedChartPeakAlpha",
    )

    // The pager keeps results composed. Stop ticking when the live pointer finishes fading.
    val pointerVisible by remember { derivedStateOf { liveMix > 0.01f } }
    val pointerPulse = if (isLiveSampling || pointerVisible) {
        val pulseTransition = rememberInfiniteTransition(label = "SpeedChartPulse")
        pulseTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(1100, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "SpeedChartPulseValue",
        )
    } else null

    val linePath = remember { Path() }
    val fillPath = remember { Path() }
    val pts = remember { ArrayList<Offset>(104) }
    // Include the synthetic origin and gliding tip. Grow only for longer runs.
    val capacity = max(104, samples.size + 3)
    val dx = remember(capacity) { FloatArray(capacity) }
    val slopes = remember(capacity) { FloatArray(capacity) }
    val tangents = remember(capacity) { FloatArray(capacity) }
    Canvas(modifier = modifier.clipToBounds()) {
        val topPad = verticalInset
        val bottomY = size.height - verticalInset
        val plotRight = size.width - 10.dp.toPx() * liveMix
        val w = plotRight - plotLeft
        val h = (bottomY - topPad) * verticalScale()
        if (w <= 0f || h <= 0f || samples.isEmpty()) return@Canvas

        // ---- Glided head position ----
        val clampedHead = head.coerceIn(0f, lastIndex.toFloat())
        val whole = floor(clampedHead).toInt().coerceIn(0, lastIndex)
        val frac = (clampedHead - whole).coerceIn(0f, 1f)

        val betweenSamples = frac > 0.001f && whole < lastIndex
        val tHead = if (betweenSamples) {
            lerp(samples[whole].fraction, samples[whole + 1].fraction, frac) * phaseDurationSec
        } else {
            samples[whole].fraction * phaseDurationSec
        }
        val xSpan = max(0.05f, tHead)
        fun px(t: Float) = plotLeft + (t / xSpan) * w
        fun py(v: Float) = bottomY - (v / yMax).coerceIn(0f, 1f) * h

        // Gridlines and the curve share the same left boundary.
        val yStep = chartNiceStep(yMax, 4)
        var v = yStep
        while (v <= yMax + yStep * 0.001f) {
            val y = py(v)
            drawLine(gridColor, Offset(plotLeft, y), Offset(size.width, y), 1.dp.toPx())
            v += yStep
        }

        // ---- Build points from origin 0s up to the glided head & track exact visible peak ----
        pts.clear()
        var visiblePeak = 0f
        // Once the curve rises, keep just a short lead-in at zero. All positive
        // readings and later stalls retain their original time coordinates.
        val lastVisibleIndex = if (betweenSamples) whole + 1 else whole
        val trimLeadIn = firstPositive in 1..lastVisibleIndex
        val startIndex = if (trimLeadIn) firstPositive - 1 else 0
        val firstSample = samples[startIndex]
        val firstTimeSec = (firstSample.fraction * phaseDurationSec).coerceAtLeast(0f)
        if (firstTimeSec > 0.01f) {
            pts.add(Offset(px(0f), py(firstSample.mbPerSec)))
        }

        for (i in startIndex..whole) {
            val s = samples[i]
            if (s.mbPerSec > visiblePeak) visiblePeak = s.mbPerSec
            val x = px(s.fraction * phaseDurationSec)
            val ptX = if (trimLeadIn && i == startIndex) minOf(x, plotLeft + 2.dp.toPx()) else x
            val ptY = py(s.mbPerSec)
            if (pts.isEmpty() || ptX > pts.last().x + 0.05f) {
                pts.add(Offset(ptX, ptY))
            } else {
                pts[pts.lastIndex] = Offset(pts.last().x, ptY)
            }
        }

        if (betweenSamples) {
            val curr = samples[whole]
            val next = samples[whole + 1]
            val it = lerp(curr.fraction * phaseDurationSec, next.fraction * phaseDurationSec, frac)
            val iv = lerp(curr.mbPerSec, next.mbPerSec, frac)
            if (iv > visiblePeak) visiblePeak = iv
            val tipX = px(it)
            val tipY = py(iv)
            if (pts.isEmpty() || tipX > pts.last().x + 0.05f) {
                pts.add(Offset(tipX, tipY))
            } else {
                pts[pts.lastIndex] = Offset(pts.last().x, tipY)
            }
        } else if (pts.size == 1) {
            pts.add(Offset(plotRight, pts[0].y))
        }

        // ---- High-water peak dashed line: locked 1:1 to the live pointer when climbing, pinned at peak otherwise ----
        val showPeak = peakAlpha > 0.01f && visiblePeak > 0.001f
        val peakY = py(visiblePeak)
        if (showPeak) {
            drawLine(
                color = lineColor.copy(alpha = 0.72f * peakAlpha),
                start = Offset(plotLeft, peakY),
                end = Offset(size.width, peakY),
                strokeWidth = 1.4.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(
                    intervals = floatArrayOf(5.dp.toPx(), 4.dp.toPx()),
                    phase = 0f,
                ),
            )
        }

        clipRect(left = plotLeft, top = 0f, right = size.width, bottom = size.height) {
            if (pts.size >= 2) {
                // Fritsch–Carlson Monotone Cubic Hermite Spline (smooth, zero overshoot)
                val n = pts.size
                for (i in 0 until n - 1) {
                    dx[i] = (pts[i + 1].x - pts[i].x).coerceAtLeast(0.0001f)
                    slopes[i] = (pts[i + 1].y - pts[i].y) / dx[i]
                }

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

                val line = linePath.apply {
                    reset()
                    moveTo(pts[0].x, pts[0].y)
                }
                val fill = fillPath.apply {
                    reset()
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
        }

        // Skip labels that would collide as the wave flattens.
        v = yStep
        var previousTop = bottomY - verticalInset
        while (v <= yMax + yStep * 0.001f) {
            val y = py(v)
            val layout = textMeasurer.measure(chartFormat(v), labelStyle)
            val labelY = y - layout.size.height / 2f
            if (labelY + layout.size.height <= previousTop) {
                drawText(layout, topLeft = Offset(plotLeft - TickGap.toPx() - layout.size.width, labelY))
                previousTop = labelY
            }
            v += yStep
        }

        // ---- Right-aligned live peak label above the dashed line ----
        if (showPeak) {
            val peakText = "$peakLabelPrefix ${formatSpeed(visiblePeak.toDouble())}"
            val peakLayout = textMeasurer.measure(peakText, peakLabelStyle)
            val aboveY = peakY - peakLayout.size.height - 6.dp.toPx()
            val labelY = if (aboveY >= topPad) aboveY else peakY + 6.dp.toPx()
            val liveRightInset = lerp(6.dp.toPx(), 8.dp.toPx(), liveMix)
            val labelX = (plotRight - liveRightInset - peakLayout.size.width).coerceAtLeast(plotLeft)
            drawText(
                textLayoutResult = peakLayout,
                topLeft = Offset(labelX, labelY),
                alpha = peakAlpha,
            )
        }

        // ---- Pointer: pinned at right edge moving only vertically while live, fades out when done ----
        if (pointerVisible && pts.isNotEmpty()) {
            val pulse = pointerPulse?.value ?: 0f
            val tip = pts.last()
            drawCircle(
                color = lineColor.copy(alpha = (0.20f + 0.12f * pulse) * liveMix),
                radius = (8f + 4f * pulse).dp.toPx(),
                center = tip,
            )
            drawCircle(
                color = lineColor.copy(alpha = liveMix),
                radius = 4.5.dp.toPx(),
                center = tip,
            )
        }
    }
}

private fun chartUpperBound(peak: Float): Float {
    val value = max(0.5f, peak * 1.15f)
    val steps = CHART_SPEED_STEPS
    return steps.firstOrNull { it >= value } ?: (ceil(value / steps.last()) * steps.last())
}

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

private fun chartFormat(value: Float): String =
    if (abs(value - value.roundToInt()) < 0.01f) value.roundToInt().toString()
    else String.format(Locale.US, "%.1f", value)
