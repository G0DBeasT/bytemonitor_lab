package com.godbeast.datamonitor.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.update.DownloadEvent
import com.godbeast.datamonitor.utils.SizeFormatter
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private val RingSize = 280.dp
private const val FullTurn = 2.0 * PI

@Composable
internal fun WavyDownloadProgressView(
    progress: DownloadEvent.Progress?,
    status: String,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        // Measure the caption at the user's font size before sizing the ring.
        BoxWithConstraints(Modifier.weight(1f, fill = false)) {
            DownloadRing(progress, minOf(RingSize, maxWidth, maxHeight))
        }
        Text(
            text = status,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun DownloadRing(progress: DownloadEvent.Progress?, diameter: Dp) {
    // A null event means the APK is complete. A missing content length is still a live transfer.
    val target = progress?.fraction ?: 1f
    val unknownSize = target.isNaN()
    // A rotating segment has no numeric progress. Start at the first real reading if a
    // Content-Length arrives later, without counting backwards from the segment's length.
    // The installer can appear immediately. Start its completed state at 100% even
    // when the animation was still catching up with the final network event.
    val animated = if (unknownSize) null else key(progress == null) {
        animateFloatAsState(
            targetValue = target,
            animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 180f),
            visibilityThreshold = 0.0005f,
            label = "Downloaded fraction",
        )
    }
    val percent by remember(animated) {
        derivedStateOf { animated?.let { (it.value * 100).toInt().coerceIn(0, 100) } }
    }
    val motion = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor != 0f
    val phase = if (motion && (unknownSize || (target > 0f && percent != 100))) {
        rememberInfiniteTransition(label = "Download ring").animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(2000, easing = LinearEasing)),
            label = "Wave phase",
        )
    } else null

    val semantics = percent?.let { Modifier.progressSemantics(it / 100f) } ?: Modifier.progressSemantics()
    Box(
        modifier = Modifier.size(diameter).then(semantics).downloadRing(animated, phase),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(0.64f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (unknownSize) {
                Icon(
                    Icons.Rounded.Download,
                    contentDescription = null,
                    modifier = Modifier.size(minOf(48.dp, diameter * 0.24f)),
                )
            } else {
                Text(
                    text = "$percent%",
                    modifier = Modifier.heightIn(max = diameter * 0.25f),
                    style = MaterialTheme.typography.displayMedium.copy(
                        fontFeatureSettings = "tnum", lineHeight = 1.12.em,
                    ),
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    autoSize = TextAutoSize.StepBased(16.sp, 56.sp, 2.sp),
                )
            }
            val detail = when {
                progress == null -> stringResource(R.string.update_status_downloaded)
                animated == null -> stringResource(R.string.update_mb_downloaded, SizeFormatter.megabytes(progress.bytesDownloaded))
                else -> {
                    val totalMb = SizeFormatter.megabytes(progress.totalBytes)
                    val tenths by remember(animated, totalMb) {
                        derivedStateOf { (animated.value * totalMb * 10).roundToInt() }
                    }
                    stringResource(R.string.update_mb_pair, tenths / 10.0, totalMb)
                }
            }
            Text(
                text = detail,
                modifier = Modifier.heightIn(max = diameter * 0.12f),
                style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum", lineHeight = 1.25.em),
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                autoSize = TextAutoSize.StepBased(8.sp, 16.sp),
            )
        }
    }
}

@Composable
private fun Modifier.downloadRing(
    progress: State<Float>?,
    phase: State<Float>?,
): Modifier {
    val activeColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    return drawWithCache {
        val scale = (size.minDimension / RingSize.toPx()).coerceIn(0.7f, 1f)
        val stroke = Stroke(10.dp.toPx() * scale, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val height = 3.5.dp.toPx() * scale
        val radius = size.minDimension / 2 - height - stroke.width / 2
        val waveCount = (FullTurn * radius / (40.dp.toPx() * scale)).roundToInt()
        // Both round caps extend half a stroke into the gap. Leave another 4 dp of visible space.
        val gap = Math.toDegrees(((stroke.width + 4.dp.toPx()) / radius).toDouble()).toFloat()
        val origin = Offset(size.width / 2 - radius, size.height / 2 - radius)
        val bounds = Size(radius * 2, radius * 2)
        val path = Path()

        onDrawBehind {
            val fraction = progress?.value?.coerceIn(0f, 1f) ?: 0.3f
            val cycle = phase?.value ?: 0f
            val start = -90f + if (progress == null) cycle * 360f else 0f
            val sweep = 360f * fraction
            val remaining = 360f - sweep - 2 * gap
            if (fraction == 0f) {
                drawCircle(trackColor, radius, style = stroke)
                return@onDrawBehind
            }
            if (remaining > 0f) {
                drawArc(trackColor, start + sweep + gap, remaining, false, origin, bounds, style = stroke)
            }

            if (phase == null || fraction == 1f) {
                drawArc(activeColor, start, sweep, false, origin, bounds, style = stroke)
                return@onDrawBehind
            }
            // Shape the first and last 5% of the actual arc. Even a fast download gets
            // a visible wave without waiting for a separate entrance animation.
            val edge = (minOf(fraction, 1f - fraction) / 0.05f).coerceAtMost(1f)
            val waveHeight = height * edge * edge * (3f - 2f * edge)
            // The arc advances clockwise. The crests travel back along it once per second.
            path.rewind()
            val phaseAngle = cycle * FullTurn * 2
            for (step in 0..ceil(sweep / 2f).toInt()) {
                val degrees = minOf(step * 2f, sweep)
                val angle = (start + degrees) * PI / 180.0
                val wave = sin(waveCount * degrees * PI / 180.0 + phaseAngle)
                val r = radius + waveHeight * wave
                val x = center.x + (r * cos(angle)).toFloat()
                val y = center.y + (r * sin(angle)).toFloat()
                if (step == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, activeColor, style = stroke)
        }
    }
}
