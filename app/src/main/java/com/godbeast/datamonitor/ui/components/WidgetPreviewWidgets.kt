// Faithful, theme-aware renderings of the two home-screen widgets, used by the
// widget gallery. The Daily widget is an hour-by-hour graph of today; the
// Monthly widget is a GitHub-style heatmap with exactly one square per day of
// the month. Both mirror the browser preview (and the bitmap-rendered widgets,
// which share the same cell/level math) so the gallery never lies about what
// the pinned widget will look like.
package com.godbeast.datamonitor.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.godbeast.datamonitor.utils.WidgetBitmaps
import java.time.LocalDate
import java.util.Calendar
import kotlin.math.max
import kotlin.math.min

private data class WidgetPalette(
    val card: Color,
    val border: Color,
    val text: Color,
    val muted: Color,
    /** Empty + quartile levels for the month heatmap. */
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
            text = Color(0xFFE6EDF3),
            muted = Color(0xFF7D8590),
            levels = listOf(Color(0xFF10141A), Color(0xFF0E3A6B), Color(0xFF155FA8), Color(0xFF2F8AE0), Color(0xFF6CB6FF)),
        )
        dark -> WidgetPalette(
            card = Color(0xFF0D1117),
            border = Color(0xFF21262D),
            text = Color(0xFFE6EDF3),
            muted = Color(0xFF7D8590),
            levels = listOf(Color(0xFF161B22), Color(0xFF0E3A6B), Color(0xFF155FA8), Color(0xFF2F8AE0), Color(0xFF6CB6FF)),
        )
        else -> WidgetPalette(
            card = Color(0xFFFFFFFF),
            border = Color(0xFFD0D7DE),
            text = Color(0xFF1F2328),
            muted = Color(0xFF57606A),
            levels = listOf(Color(0xFFEBEDF0), Color(0xFFB6D3F7), Color(0xFF7AA7EC), Color(0xFF3B78D8), Color(0xFF0B4FC0)),
        )
    }
}

/** Shared frame of the gallery previews: the GitHub-style rounded widget card. */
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

// Normalised mock shape for the daily preview (afternoon/evening peak).
private val HOUR_SHAPE = floatArrayOf(
    0.06f, 0.03f, 0.015f, 0.01f, 0.02f, 0.05f, 0.09f, 0.16f,
    0.28f, 0.42f, 0.38f, 0.46f, 0.55f, 0.82f, 1.0f, 0.74f,
    0.62f, 0.47f, 0.36f, 0.30f, 0.24f, 0.19f, 0.12f, 0.08f,
)

/** Daily widget preview: TODAY'S USAGE · total, hour-by-hour pill bars on a
 * dashed baseline, current hour brighter, sparse hour axis (1, 5, 9, 13, 17, 21). */
@Composable
fun DayGraphWidgetPreview() {
    val palette = widgetPalette()
    val primary = MaterialTheme.colorScheme.primary
    val currentHour = remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }
    val maxValue = remember { HOUR_SHAPE.max() }

    WidgetPreviewShell(height = 150.dp) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 9.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "TODAY'S USAGE",
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = palette.muted,
                    letterSpacing = 0.8.sp,
                )
                Text(
                    text = "2.4 GB",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Black,
                    color = palette.text,
                    letterSpacing = (-0.3).sp,
                )
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(top = 6.dp),
            ) {
                val count = HOUR_SHAPE.size
                val cellW = size.width / count
                val barW = cellW * 0.58f
                val radius = barW / 2f
                val plotH = size.height
                val baselineStroke = 1.dp.toPx()
                val baselineY = plotH - baselineStroke

                drawLine(
                    color = palette.muted.copy(alpha = 0.45f),
                    start = Offset(0f, baselineY),
                    end = Offset(size.width, baselineY),
                    strokeWidth = baselineStroke,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f)),
                )

                // Background pill tracks for all 24 hours
                for (i in 0 until count) {
                    val left = i * cellW + (cellW - barW) / 2f
                    drawRoundRect(
                        color = palette.muted.copy(alpha = 0.15f),
                        topLeft = Offset(left, 0f),
                        size = Size(barW, baselineY),
                        cornerRadius = CornerRadius(radius, radius),
                    )
                }

                for (i in 0 until count) {
                    val v = HOUR_SHAPE[i]
                    if (v <= 0f) continue
                    val barH = max(plotH * 0.07f, baselineY * (v / maxValue))
                    val left = i * cellW + (cellW - barW) / 2f
                    drawRoundRect(
                        color = if (i == currentHour) primary else primary.copy(alpha = 0.85f),
                        topLeft = Offset(left, baselineY - barH),
                        size = Size(barW, barH),
                        cornerRadius = CornerRadius(radius, radius),
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth().padding(top = 2.dp)) {
                for (i in 0 until 24) {
                    Text(
                        text = if (i % 4 == 0) (i + 1).toString() else "",
                        modifier = Modifier.weight(1f),
                        fontSize = 7.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = palette.muted,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

/** Monthly widget preview: GitHub-style heat grid — exactly one rounded square
 * per day of the month (28–31), column-major in 7 rows, blue quartile intensity. */
@Composable
fun MonthHeatmapWidgetPreview() {
    val palette = widgetPalette()
    val today = remember { LocalDate.now() }
    val daysInMonth = today.lengthOfMonth()
    val elapsed = today.dayOfMonth

    val levels = remember(today.year, today.monthValue) {
        val rnd = kotlin.random.Random(20261110)
        val values = LongArray(daysInMonth) { index ->
            val day = index + 1
            if (day > elapsed || rnd.nextFloat() < 0.15f) {
                0L
            } else {
                (40L + rnd.nextLong(0, 620)) * 1024L * 1024L
            }
        }
        WidgetBitmaps.heatmapLevels(values, elapsed)
    }

    WidgetPreviewShell(height = 168.dp) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "MONTHLY USAGE",
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = palette.muted,
                    letterSpacing = 0.8.sp,
                )
                Text(
                    text = "124.1 GB",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Black,
                    color = palette.text,
                    letterSpacing = (-0.3).sp,
                )
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                val rows = 7
                val cols = (daysInMonth + rows - 1) / rows
                val gap = 4.dp.toPx()
                val cell = min(
                    (size.width - gap * (cols + 1)) / cols,
                    (size.height - gap * (rows + 1)) / rows,
                )
                if (cell <= 0f) return@Canvas

                val gridW = cols * cell + (cols - 1) * gap
                val gridH = rows * cell + (rows - 1) * gap
                val originX = (size.width - gridW) / 2f
                val originY = (size.height - gridH) / 2f
                val radius = cell * 0.22f

                for (col in 0 until cols) {
                    for (row in 0 until rows) {
                        val index = col * rows + row
                        val level = if (index < daysInMonth) levels[index] else 0
                        drawRoundRect(
                            color = palette.levels[level],
                            topLeft = Offset(originX + col * (cell + gap), originY + row * (cell + gap)),
                            size = Size(cell, cell),
                            cornerRadius = CornerRadius(radius, radius),
                        )
                    }
                }
            }
        }
    }
}
