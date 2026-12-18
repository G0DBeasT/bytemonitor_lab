package com.godbeast.datamonitor.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.network.CellTowerInfo
import com.godbeast.datamonitor.data.network.SignalQuality
import kotlin.math.PI
import kotlin.math.sin

@Composable
internal fun CellHeroSummaryCard(
    primary: CellTowerInfo,
    visibleCount: Int,
    servingCount: Int,
    isLive: Boolean,
) {
    val signalColor by animateColorAsState(
        targetValue = signalQualityColor(primary.quality),
        animationSpec = tween(durationMillis = 320),
        label = "HeroSignalColor",
    )

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.SignalCellularAlt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Column {
                    Text(
                        text = primary.carrierName ?: stringResource(R.string.label_unknown),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "${primary.shortRadio} · ${primary.simLabel}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Text(
                    text = primary.dbm?.let { "$it dBm" } ?: "-",
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 30.sp,
                    ),
                    color = signalColor,
                )
                Text(
                    text = primary.quality.label,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Continuously moving wavy signal progress bar matching ByteMonitor's M3 Expressive style
            WavySignalProgressBar(
                progress = primary.signalFraction,
                isLive = isLive,
                activeColor = signalColor,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(12.dp),
            )

            Spacer(modifier = Modifier.height(16.dp))

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HeroStatColumn(
                        label = stringResource(R.string.cell_info_stat_visible),
                        value = visibleCount.toString(),
                        valueColor = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(28.dp)
                            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    )
                    HeroStatColumn(
                        label = stringResource(R.string.cell_info_stat_serving),
                        value = servingCount.toString(),
                        valueColor = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .height(28.dp)
                            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    )
                    HeroStatColumn(
                        label = stringResource(R.string.cell_info_stat_band),
                        value = primary.band ?: "-",
                        valueColor = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroStatColumn(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = valueColor,
        )
    }
}

@Composable
private fun WavySignalProgressBar(
    progress: Float,
    isLive: Boolean,
    activeColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier,
) {
    // Smoothly animate length whenever signal dBm changes
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0.05f, 1f),
        animationSpec = spring(
            dampingRatio = 0.80f,
            stiffness = Spring.StiffnessLow,
        ),
        label = "WavySignalLength",
    )

    // Smooth continuous wave motion while live; freezes cleanly when paused
    val wavePhase = if (isLive) {
        val infiniteTransition = rememberInfiniteTransition(label = "CellWaveMotion")
        val phase = infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1600, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "WavePhase",
        )
        phase
    } else {
        null
    }

    val path = remember { Path() }
    Canvas(modifier = modifier) {
        val phase = wavePhase?.value ?: 0f
        val w = size.width
        val h = size.height
        val cy = h / 2f
        val strokeW = 3.2.dp.toPx()
        val endDotRadius = 2.dp.toPx()
        val activeEnd = (w * animatedProgress).coerceIn(strokeW, w - endDotRadius)

        // Remaining flat track + subtle end dot
        val trackStart = activeEnd + 8.dp.toPx()
        if (trackStart < w - endDotRadius * 2f) {
            drawLine(
                color = trackColor,
                start = Offset(trackStart, cy),
                end = Offset(w - endDotRadius, cy),
                strokeWidth = strokeW,
                cap = StrokeCap.Round,
            )
            drawCircle(
                color = activeColor.copy(alpha = 0.75f),
                radius = endDotRadius,
                center = Offset(w - endDotRadius, cy),
            )
        }

        // Continuously moving sine wave segment
        val wavelength = 28.dp.toPx()
        val amplitude = (h * 0.30f).coerceAtMost(3.4.dp.toPx())
        path.reset()
        var x = 0f
        var started = false
        while (x <= activeEnd) {
            val y = cy + sin((x / wavelength) * (2f * PI.toFloat()) - phase) * amplitude
            if (!started) {
                path.moveTo(x, y)
                started = true
            } else {
                path.lineTo(x, y)
            }
            x += 2.5f
        }
        if (started) {
            val endY = cy + sin((activeEnd / wavelength) * (2f * PI.toFloat()) - phase) * amplitude
            path.lineTo(activeEnd, endY)
            drawPath(
                path = path,
                color = activeColor,
                style = Stroke(width = strokeW, cap = StrokeCap.Round),
            )
        }
    }
}

@Composable
internal fun signalQualityColor(quality: SignalQuality): Color = when (quality) {
    SignalQuality.EXCELLENT -> Color(0xFF4CAF7D)
    SignalQuality.GOOD -> Color(0xFF66BB6A)
    SignalQuality.FAIR -> Color(0xFFE5A93B)
    SignalQuality.POOR -> Color(0xFFE57348)
    SignalQuality.WEAK -> MaterialTheme.colorScheme.error
}
