package com.godbeast.datamonitor.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.utils.SizeFormatter
import java.util.Locale

@Composable
internal fun SpeedResultCards(finalDownloadMBps: Double?, finalUploadMBps: Double?) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HighlightMetricCard(
            label = stringResource(R.string.label_download),
            value = formatSpeed(finalDownloadMBps),
            modifier = Modifier.weight(1f),
        )
        HighlightMetricCard(
            label = stringResource(R.string.label_upload),
            value = formatSpeed(finalUploadMBps),
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
internal fun LatencyResultCards(latencyMs: Double?, jitterMs: Double?) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        InfoMetricCard(
            label = stringResource(R.string.speed_test_latency),
            value = formatMs(latencyMs),
            modifier = Modifier.weight(1f),
        )
        InfoMetricCard(
            label = stringResource(R.string.speed_test_jitter),
            value = formatMs(jitterMs),
            modifier = Modifier.weight(1f),
        )
    }
}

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

internal fun formatSpeed(valueMBps: Double?): String {
    if (valueMBps == null || valueMBps.isNaN() || valueMBps.isInfinite()) return "-"
    val safe = valueMBps.coerceAtLeast(0.0)
    return when {
        safe >= SizeFormatter.UNIT_STEP -> String.format(Locale.US, "%.2f GB/s", safe / SizeFormatter.UNIT_STEP)
        safe >= 10.0 -> String.format(Locale.US, "%.1f MB/s", safe)
        else -> String.format(Locale.US, "%.2f MB/s", safe)
    }
}

internal fun formatMs(value: Double?): String {
    if (value == null || value.isNaN() || value.isInfinite()) return "-"
    return String.format(Locale.US, "%.1f ms", value.coerceAtLeast(0.0))
}
