// Custom Jetpack Compose bar chart used by the Home screen. Renders any number of
// buckets (hours, days, weeks or months) with relative y-axis labels, horizontal
// scrolling for dense ranges and a dropdown that switches the displayed period.
package com.godbeast.datamonitor.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.ui.theme.bounceClick
import com.godbeast.datamonitor.ui.theme.premiumSpring
import kotlin.math.pow
import kotlin.math.sqrt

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
    isDailyEnabled: Boolean = true,
) {
    val options = ChartRange.entries.map { it.getLabel() }
    val todayLabel = ChartRange.TODAY.getLabel()
    GraphFilterChip(
        selectedText = selected.getLabel(),
        options = options,
        contentDescription = stringResource(R.string.cd_chart_range),
        modifier = modifier,
        isOptionEnabled = { option ->
            if (option == todayLabel) isDailyEnabled else true
        },
        onSelect = { label ->
            val index = options.indexOf(label)
            if (index >= 0) onSelect(ChartRange.entries[index])
        }
    )
}

/**
 * Network filter dropdown (Mobile + Wi-Fi / Mobile only / Wi-Fi only).
 * Shares [GraphFilterChip] with the period chip and with the App Usage summary
 * card, so all of them are pixel-identical.
 */
@Composable
fun ChartNetworkSelector(
    selected: ChartType,
    onSelect: (ChartType) -> Unit,
    modifier: Modifier = Modifier,
) {
    val labels = listOf(
        stringResource(R.string.filter_both),
        stringResource(R.string.filter_mobile_only),
        stringResource(R.string.filter_wifi_only)
    )
    val selectedIndex = when (selected) {
        ChartType.COMBINED -> 0
        ChartType.MOBILE -> 1
        ChartType.WIFI -> 2
    }
    GraphFilterChip(
        selectedText = labels[selectedIndex],
        options = labels,
        contentDescription = stringResource(R.string.cd_chart_network),
        modifier = modifier,
        onSelect = { label ->
            when (labels.indexOf(label)) {
                1 -> onSelect(ChartType.MOBILE)
                2 -> onSelect(ChartType.WIFI)
                else -> onSelect(ChartType.COMBINED)
            }
        }
    )
}

/** Bar width for a given number of buckets: fewer buckets → slightly wider bars. */
private fun barWidthFor(count: Int): Dp = when {
    count <= 7 -> 20.dp
    count <= 12 -> 14.dp
    count <= 16 -> 10.dp
    count <= 24 -> 8.dp
    else -> 6.5.dp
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
    animationEpoch: Int = 0,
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

    // Entrance animation: plays ONLY when the displayed view changes — app open,
    // period / offset / custom-range change, or network-source change — signalled
    // by [animationEpoch] from the ViewModel. Live data ticks never change the
    // epoch, so the bars are never collapsed and re-sprung while the graph is on
    // screen; live height changes glide per-bar via animateFloatAsState below.
    LaunchedEffect(animationEpoch) {
        animationProgress.snapTo(0f)
        animationProgress.animateTo(
            targetValue = 1f,
            animationSpec = premiumSpring()
        )
    }

    Column(modifier = modifier.fillMaxWidth().padding(top = 2.dp)) {
        Text(
            text = maxLabel,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 9.5.sp,
                fontWeight = FontWeight.ExtraBold
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            maxLines = 1,
            modifier = Modifier.padding(start = 12.dp, bottom = 4.dp)
        )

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
                    .height(138.dp)
                    .padding(horizontal = 8.dp)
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

                            // Glide each bar to its new height on live updates instead
                            // of snapping. The entrance multiplier (animationProgress)
                            // stays at 1 between period changes, so a refresh smoothly
                            // grows/shrinks only the bars whose data actually changed.
                            val targetVisual = if (rawVal > 0f) {
                                (rawVal.toDouble().pow(0.7)).toFloat().coerceIn(0.045f, 1f)
                            } else {
                                0f
                            }
                            val animatedVisual by animateFloatAsState(
                                targetValue = targetVisual,
                                animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing),
                                label = "barHeight"
                            )
                            val finalHeight = (animatedVisual * animationProgress.value).coerceIn(0f, 1f)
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

            // Dotted baseline, directly under the bars.
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .padding(horizontal = 8.dp)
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

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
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

data class UsageBarBucket(
    val label: String,
    val downloadBytes: Long,
    val uploadBytes: Long,
    val totalBytes: Long = downloadBytes + uploadBytes
)

@Composable
fun InteractiveScrubBarChart(
    buckets: List<UsageBarBucket>,
    selectedIndex: Int?,
    onSelectIndex: (Int?) -> Unit,
    onScrubStateChanged: (Boolean) -> Unit,
    onSwipePreviousPeriod: () -> Unit,
    onSwipeNextPeriod: () -> Unit,
    modifier: Modifier = Modifier,
    downloadColor: Color = Color(0xFF00B4D8), // GlassWire Cyan
    uploadColor: Color = Color(0xFF9EF01A)    // GlassWire Lime
) {
    val haptics = LocalHapticFeedback.current
    var isScrubbing by remember { mutableStateOf(false) }
    var overscrollAccumulator by remember { mutableFloatStateOf(0f) }

    val maxBytes = remember(buckets) {
        (buckets.maxOfOrNull { it.totalBytes } ?: 1L).coerceAtLeast(1L)
    }

    // Smooth height reveal when period changes
    val heightScale by animateFloatAsState(
        targetValue = 1f,
        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
        label = "barHeightScale"
    )

    fun resolveIndexFromX(x: Float, width: Float): Int {
        if (buckets.isEmpty() || width <= 0f) return 0
        val slotWidth = width / buckets.size
        return (x / slotWidth).toInt().coerceIn(0, buckets.lastIndex)
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(170.dp)
                .pointerInput(buckets, selectedIndex) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val downX = down.position.x
                        val width = size.width.toFloat()
                        val startIndex = resolveIndexFromX(downX, width)

                        isScrubbing = true
                        overscrollAccumulator = 0f
                        onScrubStateChanged(true)

                        var hasDragged = false
                        var lastIndex = startIndex

                        if (selectedIndex != startIndex) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectIndex(startIndex)
                        }

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            val currentX = change.position.x
                            val deltaX = currentX - downX
                            if (kotlin.math.abs(deltaX) > 4.dp.toPx()) {
                                hasDragged = true
                            }

                            if (currentX < 0f || currentX > width) {
                                val dragAmount = change.position.x - change.previousPosition.x
                                overscrollAccumulator += dragAmount
                                if (overscrollAccumulator > 140f) {
                                    overscrollAccumulator = 0f
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onSwipePreviousPeriod()
                                } else if (overscrollAccumulator < -140f) {
                                    overscrollAccumulator = 0f
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onSwipeNextPeriod()
                                }
                            } else {
                                val currentIndex = resolveIndexFromX(currentX, width)
                                if (currentIndex != lastIndex) {
                                    lastIndex = currentIndex
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelectIndex(currentIndex)
                                }
                            }
                            change.consume()
                        }

                        // Tap on already-selected bar without dragging toggles it off
                        if (!hasDragged && selectedIndex == startIndex && lastIndex == startIndex) {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectIndex(null)
                        }

                        isScrubbing = false
                        overscrollAccumulator = 0f
                        onScrubStateChanged(false)
                    }
                }
        ) {
            if (buckets.isEmpty()) return@Canvas
            val slotWidth = size.width / buckets.size
            val barWidth = (slotWidth * 0.42f).coerceIn(6.dp.toPx(), 16.dp.toPx())
            val maxBarHeight = size.height - 12.dp.toPx()
            val baselineY = size.height - 6.dp.toPx()

            buckets.forEachIndexed { index, bucket ->
                val centerX = slotWidth * index + slotWidth / 2f
                val isFocused = selectedIndex == null || selectedIndex == index
                val alphaMultiplier = if (isFocused) 1f else 0.28f

                if (bucket.totalBytes <= 0L) {
                    // Baseline dot for zero-traffic days/hours (GlassWire style)
                    drawCircle(
                        color = Color.Gray.copy(alpha = 0.45f * alphaMultiplier),
                        radius = barWidth / 2.4f,
                        center = Offset(centerX, baselineY)
                    )
                } else {
                    val totalHeight = ((bucket.totalBytes.toFloat() / maxBytes.toFloat()) * maxBarHeight * heightScale)
                        .coerceAtLeast(barWidth)
                    val uploadRatio = if (bucket.totalBytes > 0) bucket.uploadBytes.toFloat() / bucket.totalBytes.toFloat() else 0f
                    val uploadHeight = totalHeight * uploadRatio
                    val downloadHeight = totalHeight - uploadHeight

                    val topY = baselineY - totalHeight
                    val corner = CornerRadius(barWidth / 2f, barWidth / 2f)

                    // Full pill background (Download Cyan)
                    drawRoundRect(
                        color = downloadColor.copy(alpha = alphaMultiplier),
                        topLeft = Offset(centerX - barWidth / 2f, topY),
                        size = Size(barWidth, totalHeight),
                        cornerRadius = corner
                    )

                    // Bottom stacked segment (Upload Lime)
                    if (uploadHeight > 1.dp.toPx()) {
                        drawRoundRect(
                            color = uploadColor.copy(alpha = alphaMultiplier),
                            topLeft = Offset(centerX - barWidth / 2f, baselineY - uploadHeight),
                            size = Size(barWidth, uploadHeight),
                            cornerRadius = corner
                        )
                    }
                }
            }
        }

        // X-Axis Labels directly aligned under bucket slots
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp)
        ) {
            buckets.forEachIndexed { index, bucket ->
                val active = selectedIndex == null || selectedIndex == index
                Text(
                    text = bucket.label,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 8.5.sp,
                        letterSpacing = 0.sp
                    ),
                    fontWeight = if (selectedIndex == index) FontWeight.Black else FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (active) 0.8f else 0.3f),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

/**
 * Compact semicircular gauge showing download (light) and upload (dark) shares.
 * Inside the arc the numeric value is centred in the semicircle with its unit
 * (KB/MB/GB/TB) on the line below — never a "Total" caption, and both lines stay
 * within the arc. Default size is 68x38dp; narrow Home rows pass 60x34dp.
 */
@Composable
fun UsageSemiGauge(
    downFraction: Float,
    totalValue: String,
    totalUnit: String,
    width: Dp = 86.dp,
    height: Dp = 48.dp,
    animationEpoch: Int = 0,
    modifier: Modifier = Modifier
) {
    val primary = MaterialTheme.colorScheme.primary
    val darkTheme = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val downColor = if (darkTheme) primary else lerp(primary, Color.White, 0.38f)
    val upColor = if (darkTheme) lerp(primary, Color.Black, 0.3f) else primary
    val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f)
    val fraction = downFraction.coerceIn(0f, 1f)

    // Same rule as the bar chart: the fill-up entrance plays only when the
    // displayed view changes (open / period / network source), signalled by
    // [animationEpoch]. Live ticks leave the epoch untouched, so the arc never
    // empties and refills while on screen — it just glides to the new share.
    val fillProgress = remember { Animatable(0f) }
    LaunchedEffect(animationEpoch) {
        fillProgress.snapTo(0f)
        fillProgress.animateTo(targetValue = 1f, animationSpec = premiumSpring())
    }
    val animatedFraction by animateFloatAsState(
        targetValue = fraction,
        animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing),
        label = "gaugeFraction"
    )
    val fill = fillProgress.value

    // The arc is the upper half of a circle whose centre sits at (width/2,
    // width/2) with radius (width - stroke)/2. Its *inner* edge therefore has
    // radius (width - 2*stroke)/2 and spans y = stroke .. width/2. The text
    // block sits at the bottom of that inner half-disc: value with the unit
    // directly below it, just above the base line and fully inside the arc.
    val compact = width <= 60.dp
    val strokeDp = when {
        compact -> 5.dp
        width >= 80.dp -> 7.dp
        else -> 6.dp
    }
    val centerY = width / 2f
    val innerRadius = (width - strokeDp * 2f) / 2f
    // The value + unit block hangs just above the arc's base line (the circle's
    // centre line), which is where the eye expects it — centring it higher in
    // the half-disc made both lines look pushed up against the curve.
    val bottomInset = 0.5.dp
    val gapDp = 1.dp
    val safetyDp = 1.5.dp
    val unitSize = when {
        compact -> 6.sp
        width >= 80.dp -> 8.5.sp
        else -> 7.sp
    }

    // Pick the largest font size whose measured width still fits the circle's
    // chord at the top of the value line, so long values (e.g. 1023.99) never
    // touch or cross the arc. Measuring also respects the user's font scale.
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val (valueSize, maxValueWidth) = remember(totalValue, width, compact, unitSize, density) {
        val maxSize = when {
            compact -> 11f
            width >= 80.dp -> 16f
            else -> 12f
        }
        val minSize = when {
            compact -> 7f
            width >= 80.dp -> 9f
            else -> 8f
        }
        with(density) {
            val unitDp = unitSize.toDp()
            // The whole block must stay between the arc's inner top edge and
            // the base line, with a small safety margin at the top.
            val heightCap = innerRadius - bottomInset - safetyDp
            // Chord of the inner circle at the top of the value line: the
            // widest the number may be while staying inside the arc. The block
            // is bottom-anchored, so its top is blockHeight above the base.
            fun chordFor(size: TextUnit): Dp {
                val dy = bottomInset + size.toDp() + gapDp + unitDp
                if (dy >= innerRadius) return 0.dp
                val half = sqrt(innerRadius.value * innerRadius.value - dy.value * dy.value)
                return (half * 2f).dp - safetyDp
            }
            var chosen = minSize.sp
            var candidate = maxSize
            while (candidate >= minSize) {
                val size = candidate.sp
                if (size.toDp() + gapDp + unitDp <= heightCap) {
                    val allowed = chordFor(size)
                    val measuredPx = textMeasurer.measure(
                        text = totalValue,
                        style = TextStyle(
                            fontSize = size,
                            fontWeight = FontWeight.Black,
                            letterSpacing = (-0.2).sp
                        ),
                        maxLines = 1,
                        softWrap = false
                    ).size.width
                    if (allowed > 0.dp && measuredPx <= allowed.toPx()) {
                        chosen = size
                        break
                    }
                }
                candidate -= 0.5f
            }
            // Hard cap as well, so even at huge font scales the number is
            // clipped inside the arc instead of spilling over its edge.
            Pair(chosen, chordFor(chosen).coerceAtLeast(0.dp))
        }
    }

    Box(modifier = modifier.size(width = width, height = height)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeWidth = strokeDp.toPx()
            val inset = strokeWidth / 2f
            // Derive both arc dimensions from the gauge width so the path stays
            // a true semicircle even though the box is wider than it is tall.
            val diameter = size.width - strokeWidth
            val arcSize = Size(diameter, diameter)
            val topLeft = Offset(inset, inset)

            drawArc(
                color = trackColor,
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = topLeft,
                size = Size(arcSize.width, arcSize.height),
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
            val downSweep = 180f * animatedFraction * fill
            drawArc(
                color = downColor,
                startAngle = 180f,
                sweepAngle = downSweep,
                useCenter = false,
                topLeft = topLeft,
                size = Size(arcSize.width, arcSize.height),
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
            val upSweep = 180f * (1f - animatedFraction) * fill
            if (upSweep > 0.01f) {
                drawArc(
                    color = upColor,
                    startAngle = 180f + downSweep,
                    sweepAngle = upSweep,
                    useCenter = false,
                    topLeft = topLeft,
                    size = Size(arcSize.width, arcSize.height),
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
                )
            }
        }

        // Only the numeric value and its unit live inside the semicircle:
        // this box is exactly the inner half-disc, and the column is arranged
        // at its bottom so the pair rests just above the arc's base line.
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = strokeDp)
                .height(innerRadius)
                .fillMaxWidth()
                .padding(horizontal = safetyDp)
                .padding(bottom = bottomInset),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Bottom
        ) {
            Text(
                text = totalValue,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontSize = valueSize,
                    fontWeight = FontWeight.Black,
                    letterSpacing = (-0.2).sp,
                    lineHeight = valueSize,
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                    lineHeightStyle = LineHeightStyle(
                        alignment = LineHeightStyle.Alignment.Center,
                        trim = LineHeightStyle.Trim.Both
                    )
                ),
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = maxValueWidth)
            )
            Spacer(modifier = Modifier.height(gapDp))
            Text(
                text = totalUnit,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = unitSize,
                    fontWeight = FontWeight.ExtraBold,
                    lineHeight = unitSize,
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                    lineHeightStyle = LineHeightStyle(
                        alignment = LineHeightStyle.Alignment.Center,
                        trim = LineHeightStyle.Trim.Both
                    )
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}
