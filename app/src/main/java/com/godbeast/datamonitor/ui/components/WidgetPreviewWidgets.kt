package com.godbeast.datamonitor.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.godbeast.datamonitor.receiver.currentMonthDailyTotals
import com.godbeast.datamonitor.receiver.todayHourlyTotals
import com.godbeast.datamonitor.utils.PermissionHelper
import com.godbeast.datamonitor.utils.WidgetBitmaps
import java.time.LocalDate
import java.util.Calendar
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class WidgetPalette(
    val card: Color,
    val border: Color,
    val futureCell: Color,
    val levels: List<Color>,
)

@Composable
private fun widgetPalette(): WidgetPalette {
    val dark = isSystemInDarkTheme()
    val amoled = dark && MaterialTheme.colorScheme.surface == Color.Black
    return when {
        amoled -> WidgetPalette(
            card = Color(0xFF000000),
            border = Color(0xFF1C2128),
            futureCell = Color(0x0AFFFFFF),
            levels = listOf(Color(0xFF161B22), Color(0xFF0E3A6B), Color(0xFF155FA8), Color(0xFF2F8AE0), Color(0xFF6CB6FF)),
        )
        dark -> WidgetPalette(
            card = Color(0xFF0D1117),
            border = Color(0xFF21262D),
            futureCell = Color(0x0AFFFFFF),
            levels = listOf(Color(0xFF161B22), Color(0xFF0E3A6B), Color(0xFF155FA8), Color(0xFF2F8AE0), Color(0xFF6CB6FF)),
        )
        else -> WidgetPalette(
            card = Color(0xFFFFFFFF),
            border = Color(0xFFD0D7DE),
            futureCell = Color(0xFFF3F4F6),
            levels = listOf(Color(0xFFEBEDF0), Color(0xFFB6D3F7), Color(0xFF7AA7EC), Color(0xFF3B78D8), Color(0xFF0B4FC0)),
        )
    }
}

@Composable
fun WidgetPreviewShell(
    height: Dp,
    content: @Composable () -> Unit,
) {
    val palette = widgetPalette()
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(22.dp))
            .background(palette.card)
            .border(1.dp, palette.border, RoundedCornerShape(22.dp)),
    ) {
        content()
    }
}

// Realistic deterministic mock hourly pattern (afternoon/evening peak, low late night)
private val SAMPLE_HOUR_SHAPE = doubleArrayOf(
    0.05, 0.02, 0.01, 0.01, 0.02, 0.06, 0.12, 0.22,
    0.35, 0.48, 0.42, 0.55, 0.68, 0.85, 1.00, 0.78,
    0.65, 0.52, 0.40, 0.32, 0.25, 0.18, 0.11, 0.07
)

@Composable
fun DayGraphWidgetPreview() {
    val context = LocalContext.current
    val primary = MaterialTheme.colorScheme.primary
    val currentHour = remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }

    var hourlyBytes by remember { mutableStateOf(LongArray(24)) }

    LaunchedEffect(context) {
        withContext(Dispatchers.IO) {
            if (PermissionHelper.hasUsageAccess(context)) {
                hourlyBytes = todayHourlyTotals(context)
            } else {
                hourlyBytes = LongArray(24) { (SAMPLE_HOUR_SHAPE[it] * 250_000_000L).toLong() }
            }
        }
    }

    val maxValue = remember(hourlyBytes) { (hourlyBytes.maxOrNull() ?: 1L).coerceAtLeast(1L) }

    WidgetPreviewShell(height = 92.dp) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = 16.dp)
            ) {
                val count = 24
                val padX = max(4f, size.width * 0.02f)
                val availableW = size.width - padX * 2f
                val cellW = availableW / count
                val barW = (cellW * 0.60f).coerceAtLeast(2f)
                val radius = barW / 2f
                val plotH = size.height
                val baselineStroke = 1.dp.toPx()
                val baselineY = plotH - baselineStroke

                drawLine(
                    color = Color.White.copy(alpha = 0.20f),
                    start = Offset(padX, baselineY),
                    end = Offset(size.width - padX, baselineY),
                    strokeWidth = baselineStroke,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f)),
                )

                for (i in 0 until count) {
                    val left = padX + i * cellW + (cellW - barW) / 2f
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.10f),
                        topLeft = Offset(left, 0f),
                        size = Size(barW, baselineY),
                        cornerRadius = CornerRadius(radius, radius),
                    )
                }

                for (i in 0 until count) {
                    val v = hourlyBytes.getOrElse(i) { 0L }
                    if (v <= 0L) continue
                    val rawRatio = (v.toDouble() / maxValue.toDouble()).coerceIn(0.0, 1.0)
                    val visualRatio = rawRatio.pow(0.7)
                    val barH = max(radius * 1.5f, (baselineY * visualRatio).toFloat()).coerceAtMost(baselineY)
                    val left = padX + i * cellW + (cellW - barW) / 2f
                    drawRoundRect(
                        color = if (i == currentHour) primary else primary.copy(alpha = 0.85f),
                        topLeft = Offset(left, baselineY - barH),
                        size = Size(barW, barH),
                        cornerRadius = CornerRadius(radius, radius),
                    )
                }
            }

            // Sparse hour axis labels matching the app: 12a, 4a, 8a, 12p, 4p, 8p
            val hourLabels = mapOf(
                0 to "12a",
                4 to "4a",
                8 to "8a",
                12 to "12p",
                16 to "4p",
                20 to "8p"
            )
            androidx.compose.foundation.layout.Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(androidx.compose.ui.Alignment.BottomCenter)
            ) {
                for (i in 0 until 24) {
                    Text(
                        text = hourLabels[i] ?: "",
                        modifier = Modifier.weight(1f),
                        fontSize = 7.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.White.copy(alpha = 0.55f),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
fun MonthHeatmapWidgetPreview() {
    val context = LocalContext.current
    val palette = widgetPalette()
    val today = remember { LocalDate.now() }
    val defaultDays = today.lengthOfMonth()
    val defaultElapsed = today.dayOfMonth

    var dailyBytes by remember { mutableStateOf(LongArray(defaultDays)) }
    var elapsedDays by remember { mutableStateOf(defaultElapsed) }

    LaunchedEffect(context) {
        withContext(Dispatchers.IO) {
            if (PermissionHelper.hasUsageAccess(context)) {
                val (values, elapsed) = currentMonthDailyTotals(context)
                dailyBytes = values
                elapsedDays = elapsed
            } else {
                // Realistic non-random mock progression
                val sample = LongArray(defaultDays) { index ->
                    val day = index + 1
                    if (day > defaultElapsed) 0L
                    else {
                        val cycle = (index % 7)
                        val weekend = cycle == 0 || cycle == 6
                        val baseMb = if (weekend) 800L else 300L
                        (baseMb + (index * 37) % 500) * 1024L * 1024L
                    }
                }
                dailyBytes = sample
                elapsedDays = defaultElapsed
            }
        }
    }

    val levels = remember(dailyBytes, elapsedDays) {
        WidgetBitmaps.heatmapLevels(dailyBytes, elapsedDays)
    }

    WidgetPreviewShell(height = 92.dp) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val daysInMonth = dailyBytes.size
                val gap = 4.dp.toPx()
                val (rows, cols) = WidgetBitmaps.optimalHeatmapGrid(daysInMonth, size.width, size.height, gap)
                val cell = min(
                    (size.width - gap * (cols - 1)) / cols,
                    (size.height - gap * (rows - 1)) / rows,
                )
                if (cell <= 0f) return@Canvas

                val gridW = cols * cell + (cols - 1) * gap
                val gridH = rows * cell + (rows - 1) * gap
                val originX = (size.width - gridW) / 2f
                val originY = (size.height - gridH) / 2f
                val radius = cell * 0.24f

                val totalSlots = rows * cols
                for (index in 0 until totalSlots) {
                    val row = index / cols
                    val col = index % cols
                    val level = if (index < daysInMonth) levels.getOrElse(index) { 0 } else -1
                    val cellColor = if (level < 0) {
                        palette.futureCell
                    } else {
                        palette.levels[level.coerceIn(0, palette.levels.lastIndex)]
                    }
                    drawRoundRect(
                        color = cellColor,
                        topLeft = Offset(originX + col * (cell + gap), originY + row * (cell + gap)),
                        size = Size(cell, cell),
                        cornerRadius = CornerRadius(radius, radius),
                    )
                }
            }
        }
    }
}
