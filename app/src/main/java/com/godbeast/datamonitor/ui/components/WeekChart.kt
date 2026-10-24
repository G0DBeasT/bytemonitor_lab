// Custom Jetpack Compose bar chart used by the Home screen. Renders any number of
// buckets (hours, days, weeks or months) with relative y-axis labels, horizontal
// scrolling for dense ranges and a dropdown that switches the displayed period.
package com.godbeast.datamonitor.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.ui.theme.bounceClick
import com.godbeast.datamonitor.ui.theme.premiumSpring
import kotlin.math.pow

object AppIcons {
    val TodayUsage = Icons.Rounded.Today
    val ThisMonthUsage = Icons.Rounded.CalendarMonth

    val Download = Icons.Rounded.ArrowDownward
    val Upload = Icons.Rounded.ArrowUpward
    val Wifi = Icons.Rounded.Wifi
    val Mobile = Icons.Rounded.SignalCellularAlt
    val Filter = Icons.Rounded.FilterList
    val ChartMain = Icons.Rounded.BarChart
}

enum class ChartType {
    COMBINED,
    WIFI,
    MOBILE;

    @Composable
    fun getLabel(): String = when (this) {
        COMBINED -> stringResource(R.string.label_combined)
        WIFI -> stringResource(R.string.label_wifi)
        MOBILE -> stringResource(R.string.label_mobile)
    }

    @Composable
    fun getColor(): Color = when (this) {
        COMBINED -> MaterialTheme.colorScheme.primary
        WIFI -> MaterialTheme.colorScheme.secondary
        MOBILE -> MaterialTheme.colorScheme.tertiary
    }
}

/**
 * Period displayed by the Home bar chart.
 * The order of the entries is the order used by the dropdown menu.
 */
enum class ChartRange {
    TODAY,
    WEEK,
    MONTH,
    YEAR,
    CUSTOM;

    @Composable
    fun getLabel(): String = when (this) {
        TODAY -> stringResource(R.string.chart_range_today)
        WEEK -> stringResource(R.string.chart_range_week)
        MONTH -> stringResource(R.string.chart_range_month)
        YEAR -> stringResource(R.string.chart_range_year)
        CUSTOM -> stringResource(R.string.chart_range_custom)
    }
}

/**
 * Compact dropdown that lets the user pick the chart period from a single control.
 * Selecting [ChartRange.CUSTOM] is delegated to the caller so it can open a
 * date-range picker instead of applying the range immediately.
 */
@Composable
fun ChartRangeSelector(
    selected: ChartRange,
    onSelect: (ChartRange) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }

    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.secondaryContainer)
                .clickable { expanded = true }
                .padding(start = 12.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = selected.getLabel(),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Icon(
                imageVector = Icons.Rounded.ArrowDropDown,
                contentDescription = stringResource(R.string.cd_chart_range),
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(20.dp)
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            ChartRange.entries.forEach { range ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = range.getLabel(),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (range == selected) FontWeight.Bold else FontWeight.Normal
                        )
                    },
                    leadingIcon = {
                        if (range == selected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            Spacer(modifier = Modifier.size(18.dp))
                        }
                    },
                    onClick = {
                        expanded = false
                        onSelect(range)
                    }
                )
            }
        }
    }
}

/**
 * Bar chart that renders [labels].size buckets inside the available width.
 *
 * Bars are measured from the plot width, so a 24 hour day, a 31 day month or a
 * 12 month year all fit without horizontal scrolling: the bars simply get
 * thinner (never below 2.5dp) and the x-axis labels are thinned out.
 */
@Composable
fun UsageBarChart(
    labels: List<String>,
    mobileData: List<Float>,
    wifiData: List<Float>,
    yLabels: List<String>,
    selectedType: ChartType,
    highlightIndex: Int = -1,
    onBarClick: (Int, Offset?) -> Unit,
    modifier: Modifier = Modifier
) {
    val animationProgress = remember { Animatable(0f) }
    val isDataEmpty = labels.isEmpty() ||
            (mobileData.none { it > 0.001f } && wifiData.none { it > 0.001f })

    val selectedColor = selectedType.getColor()
    val bucketCount = labels.size.coerceAtLeast(1)

    // Only some x-axis labels are drawn once the buckets get dense.
    val labelStep = when {
        bucketCount <= 14 -> 1
        bucketCount <= 18 -> 2
        bucketCount <= 26 -> 4
        bucketCount <= 32 -> 5
        else -> 8
    }

    LaunchedEffect(labels, mobileData, wifiData, selectedType) {
        animationProgress.snapTo(0f)
        animationProgress.animateTo(
            targetValue = 1f,
            animationSpec = premiumSpring()
        )
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(150.dp)
            .padding(top = 10.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .padding(bottom = 16.dp, end = 6.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.End
        ) {
            yLabels.forEach { label ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 9.sp,
                        fontWeight = FontWeight.ExtraBold
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f),
                    maxLines = 1
                )
            }
        }

        BoxWithConstraints(modifier = Modifier.weight(1f).fillMaxHeight()) {
            val columnWidth = maxWidth / bucketCount.toFloat()
            // Thin bars with a small, constant gap between them.
            val barWidth = (columnWidth * 0.62f).coerceIn(2.5.dp, 16.dp)

            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                repeat(yLabels.size) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.08f),
                        thickness = 1.dp,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            if (isDataEmpty) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            AppIcons.ChartMain,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.15f),
                            modifier = Modifier.size(34.dp)
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            stringResource(R.string.msg_no_usage_recorded),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                val dense = bucketCount > 14

                labels.forEachIndexed { index, label ->
                    val isHighlighted = index == highlightIndex
                    // Keep a small breathing space around the highlighted bucket
                    // when there is not much room between labels.
                    val nearHighlight = dense && highlightIndex >= 0 &&
                            kotlin.math.abs(index - highlightIndex) <= 1
                    val showLabel = isHighlighted || (index % labelStep == 0 && !nearHighlight)

                    var barCenter by remember(index) { mutableStateOf(Offset.Zero) }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(5.dp))
                            .onGloballyPositioned { coordinates ->
                                barCenter = coordinates.boundsInRoot().center
                            }
                            .bounceClick { onBarClick(index, barCenter) }
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.BottomCenter
                        ) {
                            val barShape = RoundedCornerShape(6.dp)

                            // Background Track (Shadow/Inner glow effect)
                            Box(
                                modifier = Modifier
                                    .width(barWidth)
                                    .fillMaxHeight()
                                    .clip(barShape)
                                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.04f))
                            )

                            val mRaw = mobileData.getOrNull(index) ?: 0f
                            val wRaw = wifiData.getOrNull(index) ?: 0f

                            val rawVal = when (selectedType) {
                                ChartType.MOBILE -> mRaw
                                ChartType.WIFI -> wRaw
                                ChartType.COMBINED -> (mRaw + wRaw).coerceIn(0f, 1f)
                            }

                            if (rawVal > 0f) {
                                val visualProgress = (rawVal.toDouble().pow(0.75)).toFloat().coerceIn(0.1f, 1f)
                                val finalHeight = (visualProgress * animationProgress.value).coerceIn(0f, 1f)

                                if (finalHeight > 0f) {
                                    Box(
                                        modifier = Modifier
                                            .width(barWidth)
                                            .fillMaxHeight(finalHeight)
                                            .clip(barShape)
                                            .background(
                                                Brush.verticalGradient(
                                                    colors = listOf(
                                                        selectedColor.copy(alpha = 0.6f),
                                                        selectedColor,
                                                        selectedColor
                                                    )
                                                )
                                            )
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(7.dp)
                                                .background(
                                                    Brush.verticalGradient(
                                                        listOf(Color.White.copy(alpha = 0.3f), Color.Transparent)
                                                    )
                                                )
                                        )
                                    }
                                }
                            }
                        }

                        if (isHighlighted) {
                            Surface(
                                color = MaterialTheme.colorScheme.primary,
                                shape = RoundedCornerShape(5.dp),
                                modifier = Modifier
                                    .widthIn(max = columnWidth)
                                    .padding(bottom = 2.dp)
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 8.sp,
                                        letterSpacing = 0.sp
                                    ),
                                    fontWeight = FontWeight.Black,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 3.dp)
                                )
                            }
                        } else {
                            Text(
                                text = if (showLabel) label else "",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 8.sp,
                                    letterSpacing = 0.sp
                                ),
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(bottom = 3.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
