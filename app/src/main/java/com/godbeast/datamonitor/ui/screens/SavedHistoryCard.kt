package com.godbeast.datamonitor.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.history.ArchiveCoverageSummary
import com.godbeast.datamonitor.ui.theme.LocalIsDarkTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
internal fun SavedHistoryCard(
    coverage: ArchiveCoverageSummary?,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    val isDark = LocalIsDarkTheme.current
    val isAmoledSurface = isDark && colorScheme.background == Color.Black
    val containerColor = when {
        isAmoledSurface -> colorScheme.surfaceContainerHigh.copy(alpha = 0.72f)
        isDark -> colorScheme.surfaceContainer
        else -> colorScheme.surfaceContainerLow
    }
    val borderColor = colorScheme.outlineVariant.copy(
        alpha = if (isAmoledSurface) 0.55f else 0.45f
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.settings_archive_coverage_title),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = colorScheme.onSurface,
                )
                val updatedLabel = coverage?.lastUpdatedMs?.takeIf { it > 0L }?.let {
                    "Updated ${formatShortTimestamp(it)}"
                } ?: if (coverage == null) "Loading…" else "Not synced"
                Text(
                    text = updatedLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HistoryStatColumn(
                    label = "Daily",
                    count = coverage?.dailyDaysCount,
                    range = formatCompactRange(coverage?.dailyFirstDay, coverage?.dailyLastDay),
                    modifier = Modifier.weight(1f),
                )
                VerticalDivider(
                    modifier = Modifier
                        .fillMaxHeight()
                        .padding(horizontal = 12.dp, vertical = 2.dp),
                    color = colorScheme.outlineVariant.copy(alpha = 0.4f),
                )
                HistoryStatColumn(
                    label = "Hourly",
                    count = coverage?.hourlyDaysCount,
                    range = formatCompactRange(coverage?.hourlyFirstDay, coverage?.hourlyLastDay),
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun HistoryStatColumn(
    label: String,
    count: Int?,
    range: String,
    modifier: Modifier = Modifier,
) {
    val colorScheme = MaterialTheme.colorScheme
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
        )
        Text(
            text = when {
                count == null -> "—"
                count == 1 -> "1 day"
                else -> "$count days"
            },
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
            ),
            color = colorScheme.onSurface,
        )
        Text(
            text = range,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp),
            color = colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun formatCompactRange(firstDay: Long?, lastDay: Long?): String {
    if (firstDay == null || lastDay == null) return "No data yet"
    val first = LocalDate.ofEpochDay(firstDay)
    val last = LocalDate.ofEpochDay(lastDay)
    val currentYear = LocalDate.now().year
    val fmt = if (first.year == currentYear && last.year == currentYear) {
        DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
    } else {
        DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)
    }
    val f = first.format(fmt)
    val l = last.format(fmt)
    return if (f == l) f else "$f – $l"
}

internal fun formatShortTimestamp(epochMs: Long): String {
    val zdt = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault())
    val pattern = if (zdt.year == LocalDate.now().year) "d MMM, HH:mm" else "d MMM yyyy, HH:mm"
    return zdt.format(DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH))
}
