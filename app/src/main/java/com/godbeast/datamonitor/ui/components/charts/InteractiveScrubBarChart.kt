package com.godbeast.datamonitor.ui.components.charts

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.godbeast.datamonitor.ui.theme.LocalAppExtendedColors
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin

/** Single bucket rendered by [InteractiveScrubBarChart]. */
@Immutable
data class UsageBarBucket(
    val label: String,
    val downloadBytes: Long,
    val uploadBytes: Long,
    val totalBytes: Long = downloadBytes + uploadBytes,
)

/**
 * Dual-tone (Download top, Upload bottom) interactive pill bar chart supporting
 * bar selection and 1:1 horizontal period panning without dotted baselines or zero-dots.
 */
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
    uploadColor: Color = LocalAppExtendedColors.current.chartUpload,
) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    val panOffsetPx = remember { Animatable(0f) }
    var isPanning by remember { mutableStateOf(false) }

    val latestBuckets by rememberUpdatedState(buckets)
    val latestSelectedIndex by rememberUpdatedState(selectedIndex)
    val latestCanGoBack by rememberUpdatedState(canGoBack)
    val latestCanGoForward by rememberUpdatedState(canGoForward)
    val latestOnSelectIndex by rememberUpdatedState(onSelectIndex)
    val latestOnScrubChanged by rememberUpdatedState(onScrubStateChanged)
    val latestOnPrev by rememberUpdatedState(onSwipePreviousPeriod)
    val latestOnNext by rememberUpdatedState(onSwipeNextPeriod)

    val hasRealData = remember(buckets) { buckets.any { it.totalBytes > 0L } }
    val entranceProgress = remember { Animatable(0f) }
    LaunchedEffect(animationEpoch, hasRealData) {
        if (hasRealData) {
            entranceProgress.snapTo(0f)
            entranceProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 620, easing = FastOutSlowInEasing),
            )
        } else {
            entranceProgress.snapTo(0f)
        }
    }

    // Gate infinite shimmer animation strictly behind active loading so idle screens do zero frame work.
    val showLoadingWave = isLoading && !hasRealData
    val loadingPhase = if (showLoadingWave) {
        val infiniteTransition = rememberInfiniteTransition(label = "chartLoadingWave")
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1150, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "loadingPhase",
        )
    } else {
        null
    }

    val currentMaxBytes = remember(buckets) { (buckets.maxOfOrNull { it.totalBytes } ?: 1L).coerceAtLeast(1L) }
    val prevMaxBytes = remember(prevBuckets) { (prevBuckets.maxOfOrNull { it.totalBytes } ?: 1L).coerceAtLeast(1L) }
    val nextMaxBytes = remember(nextBuckets) { (nextBuckets.maxOfOrNull { it.totalBytes } ?: 1L).coerceAtLeast(1L) }

    val labelBaseColor = MaterialTheme.colorScheme.onSurfaceVariant
    val skeletonColor = MaterialTheme.colorScheme.onSurfaceVariant
    val textMeasurer = rememberTextMeasurer(cacheSize = 64)
    val baseLabelStyle = MaterialTheme.typography.labelSmall
    val normalLabel = remember(baseLabelStyle, labelBaseColor) {
        baseLabelStyle.copy(
            fontSize = 8.5.sp,
            letterSpacing = 0.sp,
            fontWeight = FontWeight.Medium,
            color = labelBaseColor.copy(alpha = 0.8f),
        )
    }
    val selectedLabel = remember(normalLabel) { normalLabel.copy(fontWeight = FontWeight.Black) }
    val dimLabel = remember(normalLabel, labelBaseColor) {
        normalLabel.copy(color = labelBaseColor.copy(alpha = 0.3f))
    }

    fun DrawScope.drawPaneAxisLabels(
        paneBuckets: List<UsageBarBucket>,
        paneOffsetX: Float,
        paneSelectedIndex: Int?,
    ) {
        if (paneBuckets.isEmpty()) return
        val count = paneBuckets.size
        val slotWidth = size.width / count
        val edgePadding = 2.dp.toPx()

        paneBuckets.forEachIndexed { index, bucket ->
            if (bucket.label.isBlank()) return@forEachIndexed
            val centerX = paneOffsetX + slotWidth * index + slotWidth / 2f
            if (centerX < -slotWidth * 2f || centerX > size.width + slotWidth * 2f) return@forEachIndexed

            val isSelected = !isPanning && paneSelectedIndex == index
            val active = isPanning || paneSelectedIndex == null || paneSelectedIndex == index
            val style = when {
                isSelected -> selectedLabel
                active -> normalLabel
                else -> dimLabel
            }
            val measured = textMeasurer.measure(text = bucket.label, style = style, maxLines = 1)
            val textW = measured.size.width.toFloat()
            val rawX = centerX - textW / 2f
            val drawX = if (paneOffsetX == 0f) {
                rawX.coerceIn(edgePadding, (size.width - textW - edgePadding).coerceAtLeast(edgePadding))
            } else {
                rawX
            }
            val drawY = (size.height - measured.size.height) / 2f
            drawText(measured, topLeft = Offset(drawX, drawY))
        }
    }

    fun resolveIndexFromX(x: Float, width: Float, count: Int): Int {
        if (count <= 0 || width <= 0f) return 0
        val slotWidth = width / count
        return (x / slotWidth).toInt().coerceIn(0, count - 1)
    }

    fun DrawScope.drawPane(
        paneBuckets: List<UsageBarBucket>,
        paneMaxBytes: Long,
        paneOffsetX: Float,
        paneSelectedIndex: Int?,
        applyEntrance: Boolean,
        applyLoadingWave: Boolean,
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
                val wave = ((sin((loadingPhase?.value ?: 0f) - index * 0.42f) + 1f) / 2f)
                val waveHeight = (maxBarHeight * (0.14f + 0.34f * wave)).coerceAtLeast(barWidth)
                drawRoundRect(
                    color = skeletonColor.copy(alpha = 0.08f + 0.14f * wave),
                    topLeft = Offset(centerX - barWidth / 2f, baselineY - waveHeight),
                    size = Size(barWidth, waveHeight),
                    cornerRadius = corner,
                )
                return@forEachIndexed
            }

            val isFocused = paneSelectedIndex == null || paneSelectedIndex == index
            val alphaMultiplier = if (isFocused) 1f else 0.28f
            if (bucket.totalBytes <= 0L) return@forEachIndexed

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

            drawRoundRect(
                color = downloadColor.copy(alpha = alphaMultiplier),
                topLeft = Offset(centerX - barWidth / 2f, topY),
                size = Size(barWidth, animatedHeight),
                cornerRadius = corner,
            )

            if (uploadHeight > 1.dp.toPx()) {
                drawRoundRect(
                    color = uploadColor.copy(alpha = alphaMultiplier),
                    topLeft = Offset(centerX - barWidth / 2f, baselineY - uploadHeight),
                    size = Size(barWidth, uploadHeight),
                    cornerRadius = corner,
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
                                val dampedInit = when {
                                    totalDx > 0f && !latestCanGoBack -> totalDx * 0.22f
                                    totalDx < 0f && !latestCanGoForward -> totalDx * 0.22f
                                    else -> totalDx
                                }
                                scope.launch { panOffsetPx.snapTo(dampedInit.coerceIn(-width, width)) }
                                change.consume()
                            } else {
                                gestureMode = 2
                                break
                            }
                        } else if (gestureMode == 1) {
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
                                            animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                                        )
                                        latestOnPrev()
                                        panOffsetPx.snapTo(0f)
                                    }
                                    goNext -> {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        panOffsetPx.animateTo(
                                            targetValue = -width,
                                            animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                                        )
                                        latestOnNext()
                                        panOffsetPx.snapTo(0f)
                                    }
                                    else -> {
                                        panOffsetPx.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(
                                                dampingRatio = 0.78f,
                                                stiffness = Spring.StiffnessMedium,
                                            ),
                                        )
                                    }
                                }
                                isPanning = false
                                latestOnScrubChanged(false)
                            }
                        }
                    }
                }
            },
    ) {
        if (maxLabel.isNotBlank()) {
            Text(
                text = maxLabel,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = labelBaseColor.copy(alpha = 0.55f),
                maxLines = 1,
                modifier = Modifier.padding(start = 6.dp, bottom = 2.dp),
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(166.dp),
        ) {
            val offsetX = panOffsetPx.value
            val width = size.width

            if (offsetX > 1f && canGoBack && prevBuckets.isNotEmpty()) {
                drawPane(
                    paneBuckets = prevBuckets,
                    paneMaxBytes = prevMaxBytes,
                    paneOffsetX = offsetX - width,
                    paneSelectedIndex = null,
                    applyEntrance = false,
                    applyLoadingWave = false,
                )
            }

            drawPane(
                paneBuckets = buckets,
                paneMaxBytes = currentMaxBytes,
                paneOffsetX = offsetX,
                paneSelectedIndex = if (isPanning) null else selectedIndex,
                applyEntrance = !isPanning,
                applyLoadingWave = showLoadingWave,
            )

            if (offsetX < -1f && canGoForward && nextBuckets.isNotEmpty()) {
                drawPane(
                    paneBuckets = nextBuckets,
                    paneMaxBytes = nextMaxBytes,
                    paneOffsetX = offsetX + width,
                    paneSelectedIndex = null,
                    applyEntrance = false,
                    applyLoadingWave = false,
                )
            }
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp)
                .height(16.dp),
        ) {
            val offsetX = panOffsetPx.value
            val width = size.width
            if (offsetX > 1f && canGoBack && prevBuckets.isNotEmpty()) {
                drawPaneAxisLabels(prevBuckets, offsetX - width, null)
            }
            drawPaneAxisLabels(buckets, offsetX, if (isPanning) null else selectedIndex)
            if (offsetX < -1f && canGoForward && nextBuckets.isNotEmpty()) {
                drawPaneAxisLabels(nextBuckets, offsetX + width, null)
            }
        }
    }
}
