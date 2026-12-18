package com.godbeast.datamonitor.ui.components.charts

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.godbeast.datamonitor.ui.theme.LocalAppExtendedColors
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Compact 180-degree dual-tone semicircle gauge showing download vs. upload share
 * with the numeric value and unit centered inside the arc.
 */
@Composable
fun UsageSemiGauge(
    downFraction: Float,
    totalValue: String,
    totalUnit: String,
    width: Dp = 86.dp,
    height: Dp = 48.dp,
    animationEpoch: Int = 0,
    isLoading: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val extendedColors = LocalAppExtendedColors.current
    val downColor = extendedColors.gaugeDownload
    val upColor = extendedColors.gaugeUpload
    val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.09f)
    val sheenColor = Color.White
    val fraction = downFraction.coerceIn(0f, 1f)

    val parsedTarget = remember(totalValue) { totalValue.toFloatOrNull() }
    val decimalPlaces = remember(totalValue) {
        val dotIdx = totalValue.indexOf('.')
        if (dotIdx >= 0) (totalValue.length - dotIdx - 1).coerceIn(0, 2) else 0
    }

    val fillProgress = remember { Animatable(0f) }
    val sheenProgress = remember { Animatable(0f) }
    val settleScale = remember { Animatable(1f) }

    LaunchedEffect(animationEpoch, isLoading) {
        if (isLoading) {
            fillProgress.snapTo(0f)
            sheenProgress.snapTo(0f)
        } else {
            fillProgress.snapTo(0f)
            sheenProgress.snapTo(0f)
            settleScale.snapTo(0.92f)
            launch {
                fillProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 680, easing = FastOutSlowInEasing),
                )
                sheenProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
                )
            }
            launch {
                settleScale.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = 0.62f,
                        stiffness = Spring.StiffnessMediumLow,
                    ),
                )
            }
        }
    }

    // Gate infinite loading animation strictly behind isLoading so idle gauges emit zero frames.
    val (loadingSweepPos, loadingPulseAlpha) = if (isLoading) {
        val loadingTransition = rememberInfiniteTransition(label = "semiGaugeLoading")
        val sweepPos = loadingTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1050, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "loadingSweepPos",
        )
        val pulseAlpha = loadingTransition.animateFloat(
            initialValue = 0.25f,
            targetValue = 0.65f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 800, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "loadingPulseAlpha",
        )
        sweepPos to pulseAlpha
    } else {
        null to null
    }

    val animatedFraction by animateFloatAsState(
        targetValue = fraction,
        animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing),
        label = "gaugeFraction",
    )

    val compact = width <= 60.dp
    val strokeDp = when {
        compact -> 5.dp
        width >= 80.dp -> 7.dp
        else -> 6.dp
    }
    val innerRadius = (width - strokeDp * 2f) / 2f
    val bottomInset = 0.5.dp
    val gapDp = 1.dp
    val safetyDp = 1.5.dp
    val unitSize = when {
        compact -> 6.sp
        width >= 80.dp -> 8.5.sp
        else -> 7.sp
    }

    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val (valueSize, maxValueWidth) = remember(totalValue, width, compact, unitSize, density, textMeasurer) {
        val maxSize = when {
            compact -> 11f
            width >= 80.dp -> 16f
            else -> 12f
        }
        val minSize = when {
            compact -> 7f
            width >= 80.dp -> 9f
            else -> 8f
        }
        with(density) {
            val unitDp = unitSize.toDp()
            val heightCap = innerRadius - bottomInset - safetyDp
            fun chordFor(size: TextUnit): Dp {
                val dy = bottomInset + size.toDp() + gapDp + unitDp
                if (dy >= innerRadius) return 0.dp
                val half = sqrt(innerRadius.value * innerRadius.value - dy.value * dy.value)
                return (half * 2f).dp - safetyDp
            }
            var chosen = minSize.sp
            var candidate = maxSize
            while (candidate >= minSize) {
                val size = candidate.sp
                if (size.toDp() + gapDp + unitDp <= heightCap) {
                    val allowed = chordFor(size)
                    val measuredPx = textMeasurer.measure(
                        text = totalValue.ifBlank { "000.0" },
                        style = TextStyle(
                            fontSize = size,
                            fontWeight = FontWeight.Black,
                            letterSpacing = (-0.2).sp,
                        ),
                        maxLines = 1,
                        softWrap = false,
                    ).size.width
                    if (allowed > 0.dp && measuredPx <= allowed.toPx()) {
                        chosen = size
                        break
                    }
                }
                candidate -= 0.5f
            }
            chosen to chordFor(chosen).coerceAtLeast(0.dp)
        }
    }

    Box(
        modifier = modifier
            .size(width = width, height = height)
            .graphicsLayer {
                scaleX = settleScale.value
                scaleY = settleScale.value
            },
    ) {
        val strokeWidth = with(density) { strokeDp.toPx() }
        val loadingBrush = remember(downColor, upColor) { Brush.horizontalGradient(listOf(downColor, upColor)) }
        val round = remember(strokeWidth) { Stroke(strokeWidth, cap = StrokeCap.Round) }
        val butt = remember(strokeWidth) { Stroke(strokeWidth, cap = StrokeCap.Butt) }
        val glow = remember(strokeWidth) { Stroke(strokeWidth * 1.55f, cap = StrokeCap.Round) }
        val sheen = remember(strokeWidth) { Stroke(strokeWidth * 1.15f, cap = StrokeCap.Round) }
        val placeholder = MaterialTheme.colorScheme.onSurfaceVariant
        Canvas(modifier = Modifier.fillMaxSize()) {
            val inset = strokeWidth / 2f
            val diameter = size.width - strokeWidth
            val arcSize = Size(diameter, diameter)
            val topLeft = Offset(inset, inset)
            val radius = diameter / 2f
            val center = Offset(inset + radius, inset + radius)

            drawArc(
                color = trackColor,
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = round,
            )

            if (isLoading) {
                val sweepSpan = 56f
                val startAngle = 180f + (loadingSweepPos?.value ?: 0f) * (180f - sweepSpan)
                drawArc(
                    color = downColor.copy(alpha = 0.22f),
                    startAngle = startAngle,
                    sweepAngle = sweepSpan,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = glow,
                )
                drawArc(
                    brush = loadingBrush,
                    startAngle = startAngle,
                    sweepAngle = sweepSpan,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = round,
                )
            } else {
                val fill = fillProgress.value
                val downSweep = 180f * animatedFraction * fill
                val upSweep = 180f * (1f - animatedFraction) * fill
                val hasDownload = downSweep > 0.01f
                val hasUpload = upSweep > 0.01f

                when {
                    hasDownload && hasUpload -> {
                        drawCircle(
                            color = downColor,
                            radius = inset,
                            center = Offset(center.x - radius, center.y),
                        )
                        drawArc(
                            color = downColor,
                            startAngle = 180f,
                            sweepAngle = downSweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = butt,
                        )
                        drawArc(
                            color = upColor,
                            startAngle = 180f + downSweep,
                            sweepAngle = upSweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = butt,
                        )
                        val endAngleRad = Math.toRadians((180f + downSweep + upSweep).toDouble())
                        drawCircle(
                            color = upColor,
                            radius = inset,
                            center = Offset(
                                x = center.x + (radius * cos(endAngleRad)).toFloat(),
                                y = center.y + (radius * sin(endAngleRad)).toFloat(),
                            ),
                        )
                    }
                    hasDownload -> {
                        drawArc(
                            color = downColor,
                            startAngle = 180f,
                            sweepAngle = downSweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = round,
                        )
                    }
                    hasUpload -> {
                        drawArc(
                            color = upColor,
                            startAngle = 180f,
                            sweepAngle = upSweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = round,
                        )
                    }
                }

                val sp = sheenProgress.value
                if (sp in 0.01f..0.99f) {
                    val sheenAlpha = sin(sp * PI).toFloat() * 0.65f
                    val sheenSpan = 34f
                    val sheenStart = 180f + sp * (180f - sheenSpan)
                    drawArc(
                        color = sheenColor.copy(alpha = sheenAlpha),
                        startAngle = sheenStart,
                        sweepAngle = sheenSpan,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = sheen,
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = strokeDp)
                .height(innerRadius)
                .fillMaxWidth()
                .padding(horizontal = safetyDp)
                .padding(bottom = bottomInset),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Bottom,
        ) {
            if (isLoading) {
                Box(
                    modifier = Modifier
                        .width((width * 0.44f).coerceAtLeast(24.dp))
                        .height(10.dp)
                        .clip(RoundedCornerShape(50))
                        .drawBehind {
                            drawRect(placeholder.copy(alpha = (loadingPulseAlpha?.value ?: 0f) * 0.45f))
                        },
                )
                Spacer(modifier = Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .width((width * 0.24f).coerceAtLeast(14.dp))
                        .height(6.dp)
                        .clip(RoundedCornerShape(50))
                        .drawBehind {
                            drawRect(placeholder.copy(alpha = (loadingPulseAlpha?.value ?: 0f) * 0.30f))
                        },
                )
            } else {
                GaugeValue(
                    totalValue = totalValue,
                    parsedTarget = parsedTarget,
                    decimalPlaces = decimalPlaces,
                    valueSize = valueSize,
                    maxValueWidth = maxValueWidth,
                    progress = { fillProgress.value },
                )
                Spacer(modifier = Modifier.height(gapDp))
                Text(
                    text = totalUnit,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = unitSize,
                        fontWeight = FontWeight.ExtraBold,
                        lineHeight = unitSize,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                        lineHeightStyle = LineHeightStyle(
                            alignment = LineHeightStyle.Alignment.Center,
                            trim = LineHeightStyle.Trim.Both,
                        ),
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun GaugeValue(
    totalValue: String,
    parsedTarget: Float?,
    decimalPlaces: Int,
    valueSize: TextUnit,
    maxValueWidth: Dp,
    progress: () -> Float,
) {
    val fill = progress()
    val displayedValue = remember(parsedTarget, totalValue, fill, decimalPlaces) {
        if (parsedTarget != null && fill < 0.999f) {
            val current = parsedTarget * fill
            when (decimalPlaces) {
                2 -> String.format(Locale.ENGLISH, "%.2f", current)
                1 -> String.format(Locale.ENGLISH, "%.1f", current)
                else -> current.toInt().toString()
            }
        } else {
            totalValue
        }
    }

    Text(
        text = displayedValue,
        style = MaterialTheme.typography.titleSmall.copy(
            fontSize = valueSize,
            fontWeight = FontWeight.Black,
            letterSpacing = (-0.2).sp,
            lineHeight = valueSize,
            platformStyle = PlatformTextStyle(includeFontPadding = false),
            lineHeightStyle = LineHeightStyle(
                alignment = LineHeightStyle.Alignment.Center,
                trim = LineHeightStyle.Trim.Both,
            ),
        ),
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.Center,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.widthIn(max = maxValueWidth),
    )
}
