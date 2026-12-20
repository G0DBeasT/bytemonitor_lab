package com.godbeast.datamonitor.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.godbeast.datamonitor.receiver.UsageSplit
import com.godbeast.datamonitor.receiver.currentMonthDailyTotals
import com.godbeast.datamonitor.receiver.todayDownloadUploadTotals
import com.godbeast.datamonitor.receiver.todayHourlyTotals
import com.godbeast.datamonitor.ui.theme.LocalAppExtendedColors
import com.godbeast.datamonitor.ui.theme.LocalIsDarkTheme
import com.godbeast.datamonitor.ui.theme.WidgetThemeColors
import com.godbeast.datamonitor.ui.theme.WidgetThemeResolver
import com.godbeast.datamonitor.utils.PermissionHelper
import com.godbeast.datamonitor.utils.WidgetBitmaps
import java.time.LocalDate
import java.util.Calendar
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
private fun rememberWidgetThemeColors(
    backgroundOpacity: Float = 1f,
    usePrimaryAccent: Boolean = false,
): WidgetThemeColors {
    val scheme = MaterialTheme.colorScheme
    val extended = LocalAppExtendedColors.current
    val isDark = LocalIsDarkTheme.current
    val isAmoled = isDark && scheme.surface == Color.Black
    val clampedOpacity = backgroundOpacity.coerceIn(0f, 1f)
    return remember(scheme, extended, isDark, isAmoled, usePrimaryAccent, clampedOpacity) {
        WidgetThemeResolver.fromScheme(
            colorScheme = scheme,
            extendedColors = extended,
            isDark = isDark,
            isAmoled = isAmoled,
            usePrimaryAccent = usePrimaryAccent,
            backgroundOpacity = clampedOpacity,
        )
    }
}

@Composable
fun WidgetPreviewShell(
    height: Dp,
    backgroundOpacity: Float = 1f,
    usePrimaryAccent: Boolean = false,
    content: @Composable () -> Unit,
) {
    val theme = rememberWidgetThemeColors(backgroundOpacity, usePrimaryAccent)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(22.dp))
            .background(Color(theme.cardBackground))
            .then(
                if (theme.backgroundOpacity > 0.005f) {
                    Modifier.border(1.dp, Color(theme.cardBorder), RoundedCornerShape(22.dp))
                } else {
                    Modifier
                }
            ),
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
fun DayGraphWidgetPreview(
    backgroundOpacity: Float = 1f,
    usePrimaryAccent: Boolean = false,
) {
    val context = LocalContext.current
    val theme = rememberWidgetThemeColors(backgroundOpacity, usePrimaryAccent)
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
    val textMeasurer = rememberTextMeasurer()
    val axisLabelStyle = TextStyle(
        fontSize = 7.5.sp,
        fontWeight = FontWeight.ExtraBold,
        color = Color(theme.labelText),
        letterSpacing = 0.sp,
    )

    WidgetPreviewShell(
        height = 92.dp,
        backgroundOpacity = backgroundOpacity,
        usePrimaryAccent = usePrimaryAccent,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(8.dp)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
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

                for (i in 0 until count) {
                    val left = padX + i * cellW + (cellW - barW) / 2f
                    drawRoundRect(
                        color = Color(theme.barTrack),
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
                        color = if (i == currentHour) Color(theme.barActive) else Color(theme.barIdle),
                        topLeft = Offset(left, baselineY - barH),
                        size = Size(barW, barH),
                        cornerRadius = CornerRadius(radius, radius),
                    )
                }
            }

            // Sparse 24-hour axis labels matching the app: 00:00, 06:00, 12:00, 18:00, 23:00
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp)
                    .height(14.dp)
            ) {
                val count = 24
                val padX = max(4f, size.width * 0.02f)
                val availableW = size.width - padX * 2f
                val cellW = availableW / count
                val edgePadding = 2.dp.toPx()
                for ((hour, label) in WidgetBitmaps.HOURLY_AXIS_LABELS) {
                    val measured = textMeasurer.measure(text = label, style = axisLabelStyle, maxLines = 1)
                    val textW = measured.size.width.toFloat()
                    val cx = padX + hour * cellW + cellW / 2f
                    val drawX = (cx - textW / 2f).coerceIn(
                        edgePadding,
                        (size.width - textW - edgePadding).coerceAtLeast(edgePadding),
                    )
                    val drawY = (size.height - measured.size.height) / 2f
                    drawText(measured, topLeft = Offset(drawX, drawY))
                }
            }
        }
    }
}

@Composable
fun MonthHeatmapWidgetPreview(
    backgroundOpacity: Float = 1f,
    usePrimaryAccent: Boolean = false,
) {
    val context = LocalContext.current
    val theme = rememberWidgetThemeColors(backgroundOpacity, usePrimaryAccent)
    val today = remember { LocalDate.now() }
    val defaultDays = today.lengthOfMonth()
    val defaultElapsed = today.dayOfMonth

    var dailyBytes by remember { mutableStateOf(LongArray(defaultDays)) }
    var elapsedDays by remember { mutableIntStateOf(defaultElapsed) }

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

    WidgetPreviewShell(
        height = 92.dp,
        backgroundOpacity = backgroundOpacity,
        usePrimaryAccent = usePrimaryAccent,
    ) {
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
                        Color(theme.futureCell)
                    } else {
                        Color(theme.heatmapLevels[level.coerceIn(0, theme.heatmapLevels.lastIndex)])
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

@Composable
fun CircularUsageWidgetPreview(
    backgroundOpacity: Float = 1f,
    usePrimaryAccent: Boolean = false,
) {
    val context = LocalContext.current
    val theme = rememberWidgetThemeColors(backgroundOpacity, usePrimaryAccent)
    val density = LocalDensity.current.density

    var split by remember {
        mutableStateOf(
            UsageSplit(
                downloadBytes = (36.4 * 1024 * 1024 * 1024).toLong(),
                uploadBytes = (13.6 * 1024 * 1024 * 1024).toLong(),
            )
        )
    }

    LaunchedEffect(context) {
        withContext(Dispatchers.IO) {
            if (PermissionHelper.hasUsageAccess(context)) {
                val live = todayDownloadUploadTotals(context)
                if (live.totalBytes > 0L) {
                    split = live
                }
            }
        }
    }

    val previewSizeDp = 168.dp
    val previewPx = (168f * density).toInt().coerceIn(240, 560)
    val bitmap: Bitmap = remember(split, theme, previewPx, density) {
        WidgetBitmaps.circularUsageDial(
            downloadBytes = split.downloadBytes,
            uploadBytes = split.uploadBytes,
            widthPx = previewPx,
            heightPx = previewPx,
            density = density,
            theme = theme,
        )
    }

    Image(
        bitmap = bitmap.asImageBitmap(),
        contentDescription = null,
        modifier = Modifier.size(previewSizeDp),
    )
}
