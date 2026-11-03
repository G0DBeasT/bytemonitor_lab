// Custom Jetpack Compose bar chart used by the Home screen. Renders any number of
// buckets (hours, days, weeks or months) with relative y-axis labels, horizontal
// scrolling for dense ranges and a dropdown that switches the displayed period.
package com.godbeast.datamonitor.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
                .fillMaxWidth()
                .height(30.dp)
                .background(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(9.dp)
                )
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(9.dp)
                )
                .clickable { expanded = true }
                .padding(start = 11.dp, end = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = selected.getLabel(),
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp, lineHeight = 13.sp),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector = Icons.Rounded.ArrowDropDown,
                contentDescription = stringResource(R.string.cd_chart_range),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(15.dp)
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            ChartRange.entries.forEach { range ->
                DropdownMenuItem(
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.heightIn(min = 36.dp),
                    text = {
                        Text(
                            text = range.getLabel(),
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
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
 * Network filter dropdown (Mobile + Wi-Fi / Mobile only / Wi-Fi only).
 */
@Composable
fun ChartNetworkSelector(
    selected: ChartType,
    onSelect: (ChartType) -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }

    val label = when (selected) {
        ChartType.COMBINED -> stringResource(R.string.filter_both)
        ChartType.MOBILE -> stringResource(R.string.filter_mobile_only)
        ChartType.WIFI -> stringResource(R.string.filter_wifi_only)
    }

    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .background(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(9.dp)
                )
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(9.dp)
                )
                .clickable { expanded = true }
                .padding(start = 11.dp, end = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp, lineHeight = 13.sp),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector = Icons.Rounded.ArrowDropDown,
                contentDescription = stringResource(R.string.cd_chart_network),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(15.dp)
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            ChartType.entries.forEach { type ->
                val itemLabel = when (type) {
                    ChartType.COMBINED -> stringResource(R.string.filter_both)
                    ChartType.MOBILE -> stringResource(R.string.filter_mobile_only)
                    ChartType.WIFI -> stringResource(R.string.filter_wifi_only)
                }
                DropdownMenuItem(
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.heightIn(min = 36.dp),
                    text = {
                        Text(
                            text = itemLabel,
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                            fontWeight = if (type == selected) FontWeight.Bold else FontWeight.Normal
                        )
                    },
                    leadingIcon = {
                        if (type == selected) {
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
                        onSelect(type)
                    }
                )
            }
        }
    }
}

/** Bar width for a given number of buckets: fewer buckets → slightly wider bars. */
private fun barWidthFor(count: Int): Dp = when {
    count <= 7 -> 18.dp
    count <= 12 -> 13.dp
    count <= 16 -> 9.dp
    else -> 6.dp
}

/**
 * Thin pill bar chart, GlassWire style.
 *
 * Every bucket always fits the available width (no horizontal scrolling inside
 * one period). Swiping left / right walks to the next / previous period.
 */
@Composable
fun UsageBarChart(
    axisLabels: List<String>,
    maxLabel: String,
    mobileData: List<Float>,
    wifiData: List<Float>,
    selectedType: ChartType,
    highlightIndex: Int = -1,
    selectedIndex: Int = -1,
    onBarClick: (Int, Offset?) -> Unit,
    onSwipe: (Int) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val animationProgress = remember { Animatable(0f) }
    val bucketCount = axisLabels.size.coerceAtLeast(1)
    val isDataEmpty = axisLabels.isEmpty() ||
            (mobileData.none { it > 0.001f } && wifiData.none { it > 0.001f })

    val selectedColor = selectedType.getColor()
    val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.04f)
    val gridColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
    val barWidth = barWidthFor(bucketCount)

    // Entrance animation. It is keyed on the period and the network filter only -
    // deliberately NOT on mobileData / wifiData. The chart is re-read every few
    // seconds while the screen is open, and keying on the values made every tick
    // snap the progress back to zero, so the whole graph collapsed and grew again
    // while the user was looking at it.
    LaunchedEffect(axisLabels, selectedType) {
        animationProgress.snapTo(0f)
        animationProgress.animateTo(
            targetValue = 1f,
            animationSpec = premiumSpring()
        )
    }

    Column(modifier = modifier.fillMaxWidth().padding(top = 6.dp)) {
        Text(
            text = maxLabel,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 9.sp,
                fontWeight = FontWeight.ExtraBold
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            maxLines = 1
        )

        Spacer(modifier = Modifier.height(4.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .pointerInput(bucketCount) {
                    var dragged = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { dragged = 0f },
                        onDragEnd = {
                            val threshold = 48.dp.toPx()
                            if (dragged > threshold) onSwipe(-1)
                            else if (dragged < -threshold) onSwipe(1)
                            dragged = 0f
                        },
                        onHorizontalDrag = { _, amount -> dragged += amount }
                    )
                }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(112.dp)
            ) {
                if (isDataEmpty) {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            AppIcons.ChartMain,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.15f),
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.msg_no_usage_recorded),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    axisLabels.forEachIndexed { index, _ ->
                        val isSelected = index == selectedIndex

                        val mRaw = mobileData.getOrNull(index) ?: 0f
                        val wRaw = wifiData.getOrNull(index) ?: 0f
                        val rawVal = when (selectedType) {
                            ChartType.MOBILE -> mRaw
                            ChartType.WIFI -> wRaw
                            ChartType.COMBINED -> (mRaw + wRaw).coerceIn(0f, 1f)
                        }

                        var barCenter by remember(index) { mutableStateOf(Offset.Zero) }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .onGloballyPositioned { coordinates ->
                                    barCenter = coordinates.boundsInRoot().center
                                }
                                .bounceClick { onBarClick(index, barCenter) },
                            contentAlignment = Alignment.BottomCenter
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(barWidth)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(percent = 50))
                                    .background(trackColor)
                            )

                            if (rawVal > 0f) {
                                val visual = (rawVal.toDouble().pow(0.7)).toFloat().coerceIn(0.045f, 1f)
                                val finalHeight = (visual * animationProgress.value).coerceIn(0f, 1f)
                                if (finalHeight > 0f) {
                                    Box(
                                        modifier = Modifier
                                            .width(barWidth)
                                            .fillMaxHeight(finalHeight)
                                            .clip(RoundedCornerShape(percent = 50))
                                            .background(
                                                if (isSelected) MaterialTheme.colorScheme.secondary
                                                else selectedColor
                                            )
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Dotted baseline, directly under the bars.
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
            ) {
                val dot = 1.dp.toPx()
                val gap = 6.dp.toPx()
                var x = 0f
                while (x < size.width) {
                    drawCircle(
                        color = gridColor,
                        radius = dot,
                        center = Offset(x + dot, size.height / 2f)
                    )
                    x += gap
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Row(modifier = Modifier.fillMaxWidth()) {
                axisLabels.forEachIndexed { index, label ->
                    val isSelected = index == selectedIndex
                    val isCurrent = index == highlightIndex
                    Text(
                        text = label,
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontSize = 8.sp,
                            letterSpacing = 0.sp
                        ),
                        fontWeight = if (isCurrent || isSelected) FontWeight.Black else FontWeight.ExtraBold,
                        color = if (isSelected) MaterialTheme.colorScheme.secondary else labelColor,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

/**
 * Semi circular gauge showing download (light) and upload (dark) shares of the
 * selected period, with the total in the middle.
 */
@Composable
fun UsageSemiGauge(
    downFraction: Float,
    totalValue: String,
    totalUnit: String,
    animateKey: Any? = Unit,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val darkTheme = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val downColor = if (darkTheme) primary else lerp(primary, Color.White, 0.38f)
    val upColor = if (darkTheme) lerp(primary, Color.Black, 0.3f) else primary
    val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f)

    // Same rule as the bar chart: the sweep runs when the period, the selected bar or
    // the network filter changes. A plain data update only redraws the arc at its new
    // value; it never replays the sweep.
    val sweep = remember { Animatable(0f) }
    LaunchedEffect(animateKey) {
        sweep.snapTo(0f)
        sweep.animateTo(
            targetValue = 1f,
            animationSpec = premiumSpring()
        )
    }

    val fraction = (downFraction.coerceIn(0f, 1f) * sweep.value)

    Box(modifier = modifier.size(width = 104.dp, height = 58.dp)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeWidth = 7.dp.toPx()
            val inset = strokeWidth / 2f
            val arcSize = Size(size.width - strokeWidth, (size.width - strokeWidth))
            val topLeft = androidx.compose.ui.geometry.Offset(inset, inset)

            drawArc(
                color = trackColor,
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = topLeft,
                size = Size(arcSize.width, arcSize.height),
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
            drawArc(
                color = downColor,
                startAngle = 180f,
                sweepAngle = 180f * fraction,
                useCenter = false,
                topLeft = topLeft,
                size = Size(arcSize.width, arcSize.height),
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
            if (fraction < 0.999f) {
                drawArc(
                    color = upColor,
                    startAngle = 180f + 180f * fraction,
                    sweepAngle = 180f * (1f - fraction),
                    useCenter = false,
                    topLeft = topLeft,
                    size = Size(arcSize.width, arcSize.height),
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
                )
            }
        }

        Column(
            modifier = Modifier.align(Alignment.BottomCenter),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = totalValue,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = (-0.3).sp
                ),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
            Text(
                text = totalUnit,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 8.sp,
                    fontWeight = FontWeight.ExtraBold
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                maxLines = 1
            )
            Text(
                text = stringResource(R.string.chart_total_label).uppercase(),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 7.sp,
                    letterSpacing = 0.7.sp,
                    fontWeight = FontWeight.Black
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                maxLines = 1
            )
        }
    }
}
