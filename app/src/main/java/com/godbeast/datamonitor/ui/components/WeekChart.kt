// Custom Jetpack Compose bar chart used by the Home screen. Renders any number of
// buckets (hours, days, weeks or months) with relative y-axis labels, horizontal
// scrolling for dense ranges and a dropdown that switches the displayed period.
package com.godbeast.datamonitor.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import com.godbeast.datamonitor.ui.theme.LocalAppExtendedColors
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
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
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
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
    prevBuckets: List<UsageBarBucket> = emptyList(),
    nextBuckets: List<UsageBarBucket> = emptyList(),
    canGoBack: Boolean = true,
    canGoForward: Boolean = false,
    isLoading: Boolean = false,
    animationEpoch: Int = 0,
    maxLabel: String = "",
    downloadColor: Color = LocalAppExtendedColors.current.chartDownload,
    uploadColor: Color = LocalAppExtendedColors.current.chartUpload
) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    // 1:1 horizontal pan offset in pixels (+right = previous/older period, -left = next/newer period)
    val panOffsetPx = remember { Animatable(0f) }
    var isPanning by remember { mutableStateOf(false) }

    // Keep latest callbacks/flags accessible inside pointerInput without restarting mid-gesture
    val latestBuckets by rememberUpdatedState(buckets)
    val latestSelectedIndex by rememberUpdatedState(selectedIndex)
    val latestCanGoBack by rememberUpdatedState(canGoBack)
    val latestCanGoForward by rememberUpdatedState(canGoForward)
    val latestOnSelectIndex by rememberUpdatedState(onSelectIndex)
    val latestOnScrubChanged by rememberUpdatedState(onScrubStateChanged)
    val latestOnPrev by rememberUpdatedState(onSwipePreviousPeriod)
    val latestOnNext by rememberUpdatedState(onSwipeNextPeriod)

    // 1. Staggered incoming wave animation (0f -> 1f) whenever animationEpoch changes
    //    or when real non-zero data arrives after a loading skeleton.
    val hasRealData = remember(buckets) { buckets.any { it.totalBytes > 0L } }
    val entranceProgress = remember { Animatable(0f) }
    LaunchedEffect(animationEpoch, hasRealData) {
        if (hasRealData) {
            entranceProgress.snapTo(0f)
            entranceProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 620, easing = FastOutSlowInEasing)
            )
        } else {
            entranceProgress.snapTo(0f)
        }
    }

    // 2. Smooth shimmer wave while loading (when buckets are still empty/zero)
    val showLoadingWave = isLoading && !hasRealData
    val loadingPhase = if (showLoadingWave) {
        val infiniteTransition = rememberInfiniteTransition(label = "chartLoadingWave")
        val phase by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1150, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "loadingPhase"
        )
        phase
    } else {
        0f
    }

    val currentMaxBytes = remember(buckets) {
        (buckets.maxOfOrNull { it.totalBytes } ?: 1L).coerceAtLeast(1L)
    }
    val prevMaxBytes = remember(prevBuckets) {
        (prevBuckets.maxOfOrNull { it.totalBytes } ?: 1L).coerceAtLeast(1L)
    }
    val nextMaxBytes = remember(nextBuckets) {
        (nextBuckets.maxOfOrNull { it.totalBytes } ?: 1L).coerceAtLeast(1L)
    }

    val labelBaseColor = MaterialTheme.colorScheme.onSurfaceVariant
    val skeletonColor = MaterialTheme.colorScheme.onSurfaceVariant

    fun resolveIndexFromX(x: Float, width: Float, count: Int): Int {
        if (count <= 0 || width <= 0f) return 0
        val slotWidth = width / count
        return (x / slotWidth).toInt().coerceIn(0, count - 1)
    }

    // Shared helper to draw a single period pane of bars at horizontal translation `paneOffsetX`
    fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPane(
        paneBuckets: List<UsageBarBucket>,
        paneMaxBytes: Long,
        paneOffsetX: Float,
        paneSelectedIndex: Int?,
        applyEntrance: Boolean,
        applyLoadingWave: Boolean
    ) {
        if (paneBuckets.isEmpty()) return
        val count = paneBuckets.size
        val slotWidth = size.width / count
        val barWidth = (slotWidth * 0.42f).coerceIn(5.5.dp.toPx(), 16.dp.toPx())
        val maxBarHeight = size.height - 14.dp.toPx()
        val baselineY = size.height - 6.dp.toPx()
        val corner = CornerRadius(barWidth / 2f, barWidth / 2f)

        paneBuckets.forEachIndexed { index, bucket ->
            val centerX = paneOffsetX + slotWidth * index + slotWidth / 2f
            if (centerX < -slotWidth || centerX > size.width + slotWidth) return@forEachIndexed

            if (applyLoadingWave) {
                val wave = ((sin(loadingPhase - index * 0.42f) + 1f) / 2f)
                val waveHeight = (maxBarHeight * (0.14f + 0.34f * wave)).coerceAtLeast(barWidth)
                drawRoundRect(
                    color = skeletonColor.copy(alpha = 0.08f + 0.14f * wave),
                    topLeft = Offset(centerX - barWidth / 2f, baselineY - waveHeight),
                    size = Size(barWidth, waveHeight),
                    cornerRadius = corner
                )
                return@forEachIndexed
            }

            val isFocused = paneSelectedIndex == null || paneSelectedIndex == index
            val alphaMultiplier = if (isFocused) 1f else 0.28f

            if (bucket.totalBytes <= 0L) return@forEachIndexed

            // Staggered left-to-right rise from baseline
            val barReveal = if (applyEntrance) {
                val staggerFraction = if (count > 1) (index.toFloat() / (count - 1)) * 0.30f else 0f
                ((entranceProgress.value - staggerFraction) / (1f - staggerFraction)).coerceIn(0f, 1f)
            } else {
                1f
            }

            val targetHeight = ((bucket.totalBytes.toFloat() / paneMaxBytes.toFloat()) * maxBarHeight)
                .coerceAtLeast(barWidth)
            val animatedHeight = (targetHeight * barReveal).coerceAtLeast(if (barReveal > 0.02f) barWidth else 0f)
            if (animatedHeight <= 0f) return@forEachIndexed

            val uploadRatio = (bucket.uploadBytes.toFloat() / bucket.totalBytes.toFloat()).coerceIn(0f, 1f)
            val uploadHeight = animatedHeight * uploadRatio
            val topY = baselineY - animatedHeight

            // Download segment (Cyan pill)
            drawRoundRect(
                color = downloadColor.copy(alpha = alphaMultiplier),
                topLeft = Offset(centerX - barWidth / 2f, topY),
                size = Size(barWidth, animatedHeight),
                cornerRadius = corner
            )

            // Upload segment (Lime bottom stack)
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

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clipToBounds()
            .pointerInput(Unit) {
                val touchSlop = viewConfiguration.touchSlop
                val flingVelocityThresholdPx = with(density) { 420.dp.toPx() }

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downPos = down.position
                    val width = size.width.toFloat().coerceAtLeast(1f)
                    val velocityTracker = VelocityTracker()
                    velocityTracker.addPosition(down.uptimeMillis, downPos)

                    var gestureMode = 0 // 0 = undecided, 1 = horizontal graph pan, 2 = vertical scroll
                    var totalDx = 0f
                    var totalDy = 0f
                    var lastUpPos = downPos
                    var wasConsumedByChild = false

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            lastUpPos = change.position
                            if (gestureMode == 1) change.consume()
                            break
                        }

                        val dx = change.position.x - change.previousPosition.x
                        val dy = change.position.y - change.previousPosition.y
                        totalDx += dx
                        totalDy += dy
                        velocityTracker.addPosition(change.uptimeMillis, change.position)

                        if (gestureMode == 0 && hypot(totalDx, totalDy) > touchSlop) {
                            if (abs(totalDx) >= abs(totalDy)) {
                                gestureMode = 1
                                isPanning = true
                                latestOnScrubChanged(true)
                                // Apply initial drag displacement cleanly
                                val dampedInit = when {
                                    totalDx > 0f && !latestCanGoBack -> totalDx * 0.22f
                                    totalDx < 0f && !latestCanGoForward -> totalDx * 0.22f
                                    else -> totalDx
                                }
                                scope.launch { panOffsetPx.snapTo(dampedInit.coerceIn(-width, width)) }
                                change.consume()
                            } else {
                                // Vertical drag: yield to parent LazyColumn immediately
                                gestureMode = 2
                                break
                            }
                        } else if (gestureMode == 1) {
                            // Consume unconditionally so HorizontalPager NEVER hijacks graph swipes
                            change.consume()
                            val proposed = panOffsetPx.value + dx
                            val resisted = when {
                                proposed > 0f && !latestCanGoBack -> panOffsetPx.value + dx * 0.22f
                                proposed < 0f && !latestCanGoForward -> panOffsetPx.value + dx * 0.22f
                                else -> proposed
                            }.coerceIn(-width, width)
                            scope.launch { panOffsetPx.snapTo(resisted) }
                        } else if (change.isConsumed) {
                            wasConsumedByChild = true
                        }
                    }

                    when (gestureMode) {
                        0 -> {
                            // Clean TAP (no drag past touchSlop): toggle bar selection
                            if (!wasConsumedByChild && latestBuckets.isNotEmpty()) {
                                val tappedIdx = resolveIndexFromX(lastUpPos.x, width, latestBuckets.size)
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                if (latestSelectedIndex == tappedIdx) {
                                    latestOnSelectIndex(null)
                                } else {
                                    latestOnSelectIndex(tappedIdx)
                                }
                            }
                        }
                        1 -> {
                            // Released after horizontal pan: snap to adjacent period or spring back
                            val velocityX = velocityTracker.calculateVelocity().x
                            val offset = panOffsetPx.value
                            val snapThreshold = width * 0.25f

                            val goPrev = latestCanGoBack && (offset > snapThreshold || velocityX > flingVelocityThresholdPx)
                            val goNext = latestCanGoForward && (offset < -snapThreshold || velocityX < -flingVelocityThresholdPx)

                            scope.launch {
                                when {
                                    goPrev -> {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        panOffsetPx.animateTo(
                                            targetValue = width,
                                            animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)
                                        )
                                        latestOnPrev()
                                        panOffsetPx.snapTo(0f)
                                    }
                                    goNext -> {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        panOffsetPx.animateTo(
                                            targetValue = -width,
                                            animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing)
                                        )
                                        latestOnNext()
                                        panOffsetPx.snapTo(0f)
                                    }
                                    else -> {
                                        panOffsetPx.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(
                                                dampingRatio = 0.78f,
                                                stiffness = Spring.StiffnessMedium
                                            )
                                        )
                                    }
                                }
                                isPanning = false
                                latestOnScrubChanged(false)
                            }
                        }
                    }
                }
            }
    ) {
        // Optional GlassWire-style top-left Y-axis ceiling badge
        if (maxLabel.isNotBlank()) {
            Text(
                text = maxLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = labelBaseColor.copy(alpha = 0.55f),
                maxLines = 1,
                modifier = Modifier.padding(start = 6.dp, bottom = 2.dp)
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(166.dp)
        ) {
            val offsetX = panOffsetPx.value
            val width = size.width

            // Previous period pane (slides in from left when dragging right)
            if (offsetX > 1f && prevBuckets.isNotEmpty()) {
                drawPane(
                    paneBuckets = prevBuckets,
                    paneMaxBytes = prevMaxBytes,
                    paneOffsetX = offsetX - width,
                    paneSelectedIndex = null,
                    applyEntrance = false,
                    applyLoadingWave = false
                )
            }

            // Current active period pane
            drawPane(
                paneBuckets = buckets,
                paneMaxBytes = currentMaxBytes,
                paneOffsetX = offsetX,
                paneSelectedIndex = if (isPanning) null else selectedIndex,
                applyEntrance = !isPanning,
                applyLoadingWave = showLoadingWave
            )

            // Next period pane (slides in from right when dragging left)
            if (offsetX < -1f && nextBuckets.isNotEmpty()) {
                drawPane(
                    paneBuckets = nextBuckets,
                    paneMaxBytes = nextMaxBytes,
                    paneOffsetX = offsetX + width,
                    paneSelectedIndex = null,
                    applyEntrance = false,
                    applyLoadingWave = false
                )
            }
        }

        // X-Axis Labels translating 1:1 with the bar canvas
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp)
                .graphicsLayer { translationX = panOffsetPx.value }
        ) {
            buckets.forEachIndexed { index, bucket ->
                val active = isPanning || selectedIndex == null || selectedIndex == index
                Text(
                    text = bucket.label,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontSize = 8.5.sp,
                        letterSpacing = 0.sp
                    ),
                    fontWeight = if (!isPanning && selectedIndex == index) FontWeight.Black else FontWeight.Medium,
                    color = labelBaseColor.copy(alpha = if (active) 0.8f else 0.3f),
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
fun UsageSemiGauge(
    downFraction: Float,
    totalValue: String,
    totalUnit: String,
    width: Dp = 86.dp,
    height: Dp = 48.dp,
    animationEpoch: Int = 0,
    isLoading: Boolean = false,
    modifier: Modifier = Modifier
) {
    val extendedColors = LocalAppExtendedColors.current
    val downColor = extendedColors.gaugeDownload
    val upColor = extendedColors.gaugeUpload
    val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.09f)
    val sheenColor = Color.White
    val fraction = downFraction.coerceIn(0f, 1f)

    // Parse numeric value for smooth rolling counter (e.g. "173.30" -> 173.30f)
    val parsedTarget = remember(totalValue) { totalValue.toFloatOrNull() }
    val decimalPlaces = remember(totalValue) {
        val dotIdx = totalValue.indexOf('.')
        if (dotIdx >= 0) (totalValue.length - dotIdx - 1).coerceIn(0, 2) else 0
    }

    // 1. Arc sweep + completion sheen triggered on load-complete or epoch change
    val fillProgress = remember { Animatable(0f) }
    val sheenProgress = remember { Animatable(0f) }
    val settleScale = remember { Animatable(1f) }

    LaunchedEffect(animationEpoch, isLoading) {
        if (isLoading) {
            fillProgress.snapTo(0f)
            sheenProgress.snapTo(0f)
        } else {
            fillProgress.snapTo(0f)
            sheenProgress.snapTo(0f)
            settleScale.snapTo(0.92f)
            launch {
                fillProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 680, easing = FastOutSlowInEasing)
                )
                // Luminous completion sheen sweeps once across the 180° arc on finish
                sheenProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing)
                )
            }
            launch {
                settleScale.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = 0.62f,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
            }
        }
    }

    // 2. Indeterminate glowing scanner arc while loading / scrubbing
    val (loadingSweepPos, loadingPulseAlpha) = if (isLoading) {
        val loadingTransition = rememberInfiniteTransition(label = "semiGaugeLoading")
        val sweepPos by loadingTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1050, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "loadingSweepPos"
        )
        val pulseAlpha by loadingTransition.animateFloat(
            initialValue = 0.25f,
            targetValue = 0.65f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 800, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "loadingPulseAlpha"
        )
        Pair(sweepPos, pulseAlpha)
    } else {
        Pair(0f, 0f)
    }

    val animatedFraction by animateFloatAsState(
        targetValue = fraction,
        animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing),
        label = "gaugeFraction"
    )

    val fill = fillProgress.value
    val displayedValue = remember(parsedTarget, totalValue, fill, decimalPlaces, isLoading) {
        if (isLoading) ""
        else if (parsedTarget != null && fill < 0.999f) {
            val current = parsedTarget * fill
            when (decimalPlaces) {
                2 -> String.format(java.util.Locale.ENGLISH, "%.2f", current)
                1 -> String.format(java.util.Locale.ENGLISH, "%.1f", current)
                else -> current.toInt().toString()
            }
        } else {
            totalValue
        }
    }

    val compact = width <= 60.dp
    val strokeDp = when {
        compact -> 5.dp
        width >= 80.dp -> 7.dp
        else -> 6.dp
    }
    val innerRadius = (width - strokeDp * 2f) / 2f
    val bottomInset = 0.5.dp
    val gapDp = 1.dp
    val safetyDp = 1.5.dp
    val unitSize = when {
        compact -> 6.sp
        width >= 80.dp -> 8.5.sp
        else -> 7.sp
    }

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
            val heightCap = innerRadius - bottomInset - safetyDp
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
                        text = totalValue.ifBlank { "000.0" },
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
            Pair(chosen, chordFor(chosen).coerceAtLeast(0.dp))
        }
    }

    Box(
        modifier = modifier
            .size(width = width, height = height)
            .graphicsLayer {
                scaleX = settleScale.value
                scaleY = settleScale.value
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeWidth = strokeDp.toPx()
            val inset = strokeWidth / 2f
            val diameter = size.width - strokeWidth
            val arcSize = Size(diameter, diameter)
            val topLeft = Offset(inset, inset)
            val radius = diameter / 2f
            val center = Offset(inset + radius, inset + radius)

            // Base semicircle track
            drawArc(
                color = trackColor,
                startAngle = 180f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )

            if (isLoading) {
                // Indeterminate glowing scanner arc gliding smoothly along the 180° semicircle
                val sweepSpan = 56f
                val startAngle = 180f + loadingSweepPos * (180f - sweepSpan)
                // Soft outer halo
                drawArc(
                    color = downColor.copy(alpha = 0.22f),
                    startAngle = startAngle,
                    sweepAngle = sweepSpan,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth * 1.55f, cap = StrokeCap.Round)
                )
                // Bright foreground loading arc
                drawArc(
                    brush = Brush.horizontalGradient(listOf(downColor, upColor)),
                    startAngle = startAngle,
                    sweepAngle = sweepSpan,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                )
            } else {
                val downSweep = 180f * animatedFraction * fill
                val upSweep = 180f * (1f - animatedFraction) * fill
                val hasDownload = downSweep > 0.01f
                val hasUpload = upSweep > 0.01f

                when {
                    hasDownload && hasUpload -> {
                        // Left outer rounded cap (Download at 180° -> exact left end)
                        drawCircle(
                            color = downColor,
                            radius = inset,
                            center = Offset(center.x - radius, center.y)
                        )

                        // Download arc body (180° -> 180° + downSweep) with Butt for razor-sharp seam
                        drawArc(
                            color = downColor,
                            startAngle = 180f,
                            sweepAngle = downSweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
                        )

                        // Upload arc body (180° + downSweep -> 180° + downSweep + upSweep) with Butt
                        drawArc(
                            color = upColor,
                            startAngle = 180f + downSweep,
                            sweepAngle = upSweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
                        )

                        // Right outer rounded cap (Upload tip at end angle; at 1f -> center.x + radius, center.y)
                        val endAngleRad = Math.toRadians((180f + downSweep + upSweep).toDouble())
                        val rightCapCenter = Offset(
                            x = center.x + (radius * kotlin.math.cos(endAngleRad)).toFloat(),
                            y = center.y + (radius * kotlin.math.sin(endAngleRad)).toFloat()
                        )
                        drawCircle(
                            color = upColor,
                            radius = inset,
                            center = rightCapCenter
                        )
                    }

                    hasDownload -> {
                        drawArc(
                            color = downColor,
                            startAngle = 180f,
                            sweepAngle = downSweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                        )
                    }

                    hasUpload -> {
                        drawArc(
                            color = upColor,
                            startAngle = 180f,
                            sweepAngle = upSweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                        )
                    }
                }

                // Luminous completion sheen that glides across the finished arc and fades out
                val sp = sheenProgress.value
                if (sp in 0.01f..0.99f) {
                    val sheenAlpha = sin(sp * PI).toFloat() * 0.65f
                    val sheenSpan = 34f
                    val sheenStart = 180f + sp * (180f - sheenSpan)
                    drawArc(
                        color = sheenColor.copy(alpha = sheenAlpha),
                        startAngle = sheenStart,
                        sweepAngle = sheenSpan,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokeWidth * 1.15f, cap = StrokeCap.Round)
                    )
                }
            }
        }

        // Center value & unit (or pulsing shimmer pill while loading)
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
            if (isLoading) {
                Box(
                    modifier = Modifier
                        .width((width * 0.44f).coerceAtLeast(24.dp))
                        .height(10.dp)
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = loadingPulseAlpha * 0.45f))
                )
                Spacer(modifier = Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .width((width * 0.24f).coerceAtLeast(14.dp))
                        .height(6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = loadingPulseAlpha * 0.30f))
                )
            } else {
                Text(
                    text = displayedValue,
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
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}
