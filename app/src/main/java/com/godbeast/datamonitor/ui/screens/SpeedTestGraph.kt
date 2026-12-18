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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.speedtest.SpeedSample
import com.godbeast.datamonitor.data.speedtest.SpeedTestChartTab
import com.godbeast.datamonitor.data.speedtest.SpeedTestEngine
import com.godbeast.datamonitor.ui.components.SlidingPillSegmentedBar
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
    samples: List<SpeedSample>,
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

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(224.dp),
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
                            peakLabelColor = MaterialTheme.colorScheme.onSurface,
                            peakLabelPrefix = stringResource(R.string.speed_test_peak),
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Live speed graph (origin-anchored, compressing X-axis)
//  * The curve always starts at the origin (0s on the left).
//  * While sampling is live, the head pointer stays pinned at the right edge
//    moving only vertically, while previous samples and bottom time ticks
//    smoothly compress leftward as elapsed time grows.
//  * When the phase finishes, the pulsing pointer fades out and the full
//    0..end graph remains on screen.
// ---------------------------------------------------------------------------
private val CHART_SPEED_STEPS = floatArrayOf(
    0.5f, 1f, 2f, 2.5f, 5f, 7.5f, 10f, 15f, 20f, 25f, 30f, 50f, 75f,
    100f, 150f, 200f, 300f, 500f, 750f, 1000f,
)
private val CHART_X_TICK_STEPS = floatArrayOf(0.5f, 1f, 2f, 5f, 10f)

@Composable
private fun LiveSpeedLineChart(
    samples: List<SpeedSample>,
    phaseDurationSec: Float,
    isLiveSampling: Boolean,
    lineColor: Color,
    gridColor: Color,
    labelColor: Color,
    peakLabelColor: Color,
    peakLabelPrefix: String,
    modifier: Modifier = Modifier,
) {
    val textMeasurer = rememberTextMeasurer(cacheSize = 32)
    val labelStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = 11.sp,
        fontWeight = FontWeight.Normal,
        color = labelColor,
    )
    val peakLabelStyle = MaterialTheme.typography.labelSmall.copy(
        fontSize = 11.5.sp,
        fontWeight = FontWeight.SemiBold,
        color = peakLabelColor,
    )

    val lastIndex = (samples.size - 1).coerceAtLeast(0)
    val peak = remember(samples) { samples.maxOfOrNull { it.mbPerSec } ?: 0f }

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

    val yTarget = chartNiceCeil(CHART_SPEED_STEPS, max(0.5f, peak * 1.15f))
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

    val pulseTransition = rememberInfiniteTransition(label = "SpeedChartPulse")
    val pulse by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "SpeedChartPulseValue",
    )

    val maxYLabelWidth = remember(yTarget, labelStyle, textMeasurer) {
        textMeasurer.measure(chartFormat(yTarget, ""), labelStyle).size.width
    }
    val linePath = remember { Path() }
    val fillPath = remember { Path() }
    val pts = remember { ArrayList<Offset>(104) }
    // Include the synthetic origin and gliding tip. Grow only for longer runs.
    val capacity = max(104, samples.size + 3)
    val dx = remember(capacity) { FloatArray(capacity) }
    val slopes = remember(capacity) { FloatArray(capacity) }
    val tangents = remember(capacity) { FloatArray(capacity) }
    Canvas(modifier = modifier.clipToBounds()) {
        val leftPad = max(34.dp.toPx(), maxYLabelWidth + 8.dp.toPx())
        val rightPad = 10.dp.toPx()
        val topPad = 14.dp.toPx()
        val bottomPad = 20.dp.toPx()
        val w = size.width - leftPad - rightPad
        val h = size.height - topPad - bottomPad
        if (w <= 0f || h <= 0f || samples.isEmpty()) return@Canvas

        // ---- Glided head position ----
        val clampedHead = head.coerceIn(0f, lastIndex.toFloat())
        val whole = floor(clampedHead).toInt().coerceIn(0, lastIndex)
        val frac = (clampedHead - whole).coerceIn(0f, 1f)

        val tHead = if (frac > 0.001f && whole < lastIndex) {
            lerp(samples[whole].fraction, samples[whole + 1].fraction, frac) * phaseDurationSec
        } else {
            samples[whole].fraction * phaseDurationSec
        }
        // Origin (0s) is always anchored at leftPad; head is always pinned at leftPad + w
        val xSpan = max(0.05f, tHead)

        fun px(t: Float) = leftPad + (t / xSpan) * w
        fun py(v: Float) = topPad + h - (v / yMax).coerceIn(0f, 1f) * h
        val bottomY = topPad + h

        // ---- Horizontal grid + Y labels ----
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

        // ---- Vertical grid + compressing X time labels from 0s..tHead ----
        val minMajorSpacingPx = 54.dp.toPx()
        val majorIdx = CHART_X_TICK_STEPS.indexOfFirst { (it / xSpan) * w >= minMajorSpacingPx }
            .let { if (it >= 0) it else CHART_X_TICK_STEPS.lastIndex }
        val majorStep = CHART_X_TICK_STEPS[majorIdx]
        val minorStep = if (majorIdx > 0 && abs(majorStep / CHART_X_TICK_STEPS[majorIdx - 1] - 2f) < 0.01f) {
            CHART_X_TICK_STEPS[majorIdx - 1]
        } else {
            majorStep
        }
        val minorSpacingPx = (minorStep / xSpan) * w
        val minorAlpha = if (minorStep < majorStep) {
            ((minorSpacingPx - 32.dp.toPx()) / (minMajorSpacingPx - 32.dp.toPx())).coerceIn(0f, 1f)
        } else {
            1f
        }
        val drawStep = if (minorAlpha > 0.02f) minorStep else majorStep

        var tickIdx = 0
        while (true) {
            val t = tickIdx * drawStep
            if (t > xSpan + 0.0001f) break
            val isMajor = minorStep >= majorStep || tickIdx % 2 == 0
            val densityAlpha = if (isMajor) 1f else minorAlpha
            val x = px(t)
            val rightEdgeFade = if (t <= 0.001f) {
                1f
            } else {
                lerp(1f, ((leftPad + w - x) / 14.dp.toPx()).coerceIn(0f, 1f), liveMix)
            }
            val alpha = densityAlpha * rightEdgeFade
            if (alpha > 0.02f) {
                drawLine(
                    color = gridColor.copy(alpha = gridColor.alpha * alpha),
                    start = Offset(x, topPad),
                    end = Offset(x, bottomY),
                    strokeWidth = 1.dp.toPx(),
                )
                val layout = textMeasurer.measure(chartFormat(t, "s"), labelStyle)
                val labelX = (x - layout.size.width / 2f)
                    .coerceIn(leftPad - layout.size.width / 2f, size.width - layout.size.width.toFloat())
                drawText(
                    textLayoutResult = layout,
                    topLeft = Offset(labelX, bottomY + 4.dp.toPx()),
                    alpha = alpha,
                )
            }
            tickIdx++
        }

        // ---- Build points from origin 0s up to the glided head & track exact visible peak ----
        pts.clear()
        var visiblePeak = 0f
        val firstSample = samples[0]
        val firstTimeSec = (firstSample.fraction * phaseDurationSec).coerceAtLeast(0f)
        if (firstTimeSec > 0.01f) {
            pts.add(Offset(px(0f), py(firstSample.mbPerSec)))
        }

        for (i in 0..whole) {
            val s = samples[i]
            if (s.mbPerSec > visiblePeak) visiblePeak = s.mbPerSec
            val ptX = px(s.fraction * phaseDurationSec)
            val ptY = py(s.mbPerSec)
            if (pts.isEmpty() || ptX > pts.last().x + 0.05f) {
                pts.add(Offset(ptX, ptY))
            } else {
                pts[pts.lastIndex] = Offset(pts.last().x, ptY)
            }
        }

        if (frac > 0.001f && whole < lastIndex) {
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
            pts.add(Offset(leftPad + w, pts[0].y))
        }

        // ---- High-water peak dashed line: locked 1:1 to the live pointer when climbing, pinned at peak otherwise ----
        val showPeak = peakAlpha > 0.01f && visiblePeak > 0.001f
        val peakY = py(visiblePeak)
        if (showPeak) {
            drawLine(
                color = lineColor.copy(alpha = 0.72f * peakAlpha),
                start = Offset(leftPad, peakY),
                end = Offset(leftPad + w, peakY),
                strokeWidth = 1.4.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(
                    intervals = floatArrayOf(5.dp.toPx(), 4.dp.toPx()),
                    phase = 0f,
                ),
            )
        }

        clipRect(left = leftPad, top = 0f, right = size.width, bottom = size.height) {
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

        // ---- Right-aligned live peak label above the dashed line ----
        if (showPeak) {
            val peakText = "$peakLabelPrefix ${formatSpeed(visiblePeak.toDouble())}"
            val peakLayout = textMeasurer.measure(peakText, peakLabelStyle)
            val aboveY = peakY - peakLayout.size.height - 6.dp.toPx()
            val labelY = if (aboveY >= topPad) aboveY else peakY + 6.dp.toPx()
            val liveRightInset = lerp(0f, 8.dp.toPx(), liveMix)
            val labelX = (leftPad + w - liveRightInset - peakLayout.size.width).coerceAtLeast(leftPad)
            drawText(
                textLayoutResult = peakLayout,
                topLeft = Offset(labelX, labelY),
                alpha = peakAlpha,
            )
        }

        // ---- Pointer: pinned at right edge moving only vertically while live, fades out when done ----
        if (liveMix > 0.01f && pts.isNotEmpty()) {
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
