package com.godbeast.datamonitor.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.ui.components.AppIcons
import com.godbeast.datamonitor.ui.components.charts.UsageSemiGauge
import com.godbeast.datamonitor.ui.theme.StaggeredEntrance
import com.godbeast.datamonitor.ui.viewmodels.HomeViewModel
import com.godbeast.datamonitor.utils.SizeFormatter

@Composable
internal fun HomeUsageSummary(viewModel: HomeViewModel, isScrubbing: Boolean) {
    val total = viewModel.periodTotalBytes
    val downFraction = if (total > 0) viewModel.periodDownBytes.toFloat() / total else 0f
    val totalText = SizeFormatter.format(total)
    val totalParts = totalText.split(" ")
    val totalValue = totalParts.firstOrNull() ?: "0"
    val totalUnit = totalParts.getOrNull(1) ?: "B"

    StaggeredEntrance(index = 1) {
        val extendedColors = com.godbeast.datamonitor.ui.theme.LocalAppExtendedColors.current
        Column(modifier = Modifier.fillMaxWidth()) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val compact = maxWidth < 340.dp
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    HomeStatCell(
                        icon = AppIcons.Download,
                        label = stringResource(R.string.label_download),
                        value = SizeFormatter.format(viewModel.periodDownBytes),
                        tint = extendedColors.statDownloadTint,
                        compact = compact,
                        modifier = Modifier.weight(1f)
                    )
                    HomeStatCell(
                        icon = AppIcons.Upload,
                        label = stringResource(R.string.label_upload),
                        value = SizeFormatter.format(viewModel.periodUpBytes),
                        tint = extendedColors.statUploadTint,
                        compact = compact,
                        modifier = Modifier.weight(1f)
                    )
                    UsageSemiGauge(
                        downFraction = downFraction,
                        totalValue = totalValue,
                        totalUnit = totalUnit,
                        width = if (compact) 72.dp else 86.dp,
                        height = if (compact) 40.dp else 48.dp,
                        animationEpoch = viewModel.chartAnimationEpoch,
                        isLoading = isScrubbing || viewModel.isChartLoading
                    )
                    HomeStatCell(
                        icon = AppIcons.Mobile,
                        label = stringResource(R.string.label_mobile),
                        value = SizeFormatter.format(viewModel.periodMobileBytes),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        compact = compact,
                        modifier = Modifier.weight(1f)
                    )
                    HomeStatCell(
                        icon = AppIcons.Wifi,
                        label = stringResource(R.string.label_wifi),
                        value = SizeFormatter.format(viewModel.periodWifiBytes),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        compact = compact,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            HorizontalDivider(
                modifier = Modifier.fillMaxWidth(),
                thickness = 0.75.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
            )
        }
    }
}

/** One compact cell of the single-line Home summary row. */
@Composable
fun HomeStatCell(
    icon: ImageVector,
    label: String,
    value: String,
    tint: Color,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    // The cell is weighted by the parent Row, so it never forces the five-cell
    // line wider than the screen. Long values step down before they ellipsize.
    val valueSize = when {
        value.length >= 10 -> if (compact) 9.sp else 11.sp
        value.length >= 8 -> if (compact) 10.sp else 12.sp
        else -> if (compact) 11.sp else 13.5.sp
    }
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (compact) 1.dp else 2.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(if (compact) 12.dp else 13.dp)
        )
        Text(
            text = label.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = if (compact) 7.5.sp else 8.5.sp,
                letterSpacing = 0.25.sp,
                lineHeight = 10.sp
            ),
            fontWeight = FontWeight.Black,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = valueSize,
                lineHeight = (valueSize.value + 2f).sp,
                fontFeatureSettings = "tnum"
            ),
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

fun getAppBadgeColor(appName: String): Color {
    val lower = appName.lowercase()
    return when {
        lower.contains("tethering") || lower.contains("hotspot") -> Color(0xFF7C8798)
        lower.contains("instagram") -> Color(0xFFE1306C)
        lower.contains("removed") -> Color(0xFF9AA0A6)
        lower.contains("play store") -> Color(0xFF34A853)
        lower.contains("chrome") -> Color(0xFF4285F4)
        lower.contains("brave") -> Color(0xFFFB542B)
        lower.contains("smash karts") -> Color(0xFF5B8DEF)
        lower.contains("youtube") -> Color(0xFFEA4335)
        lower.contains("whatsapp") -> Color(0xFF25D366)
        lower.contains("spotify") -> Color(0xFF1DB954)
        lower.contains("telegram") -> Color(0xFF2AABEE)
        else -> {
            val palette = listOf(
                Color(0xFF4285F4),
                Color(0xFF34A853),
                Color(0xFFFBBC05),
                Color(0xFFEA4335),
                Color(0xFF9C27B0),
                Color(0xFF00BCD4),
                Color(0xFFFF9800),
                Color(0xFF009688)
            )
            palette[kotlin.math.abs(appName.hashCode()) % palette.size]
        }
    }
}
