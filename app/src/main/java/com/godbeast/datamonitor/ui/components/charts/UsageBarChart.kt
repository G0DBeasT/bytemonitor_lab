package com.godbeast.datamonitor.ui.components.charts

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.domain.chart.ChartType
import com.godbeast.datamonitor.ui.components.AppIcons
import com.godbeast.datamonitor.ui.theme.bounceClick
import com.godbeast.datamonitor.ui.theme.premiumSpring
import kotlin.math.pow
import kotlin.math.roundToInt

/** Bar width for a given number of buckets: fewer buckets -> slightly wider bars. */
private fun barWidthFor(count: Int): Dp = when {
    count <= 7 -> 20.dp
    count <= 12 -> 14.dp
    count <= 16 -> 10.dp
    count <= 24 -> 8.dp
    else -> 6.5.dp
}

/**
 * Thin pill bar chart without dotted baselines or zero-usage dots.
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
    modifier: Modifier = Modifier,
) {
    val animationProgress = remember { Animatable(0f) }
    val bucketCount = axisLabels.size.coerceAtLeast(1)
    val isDataEmpty = axisLabels.isEmpty() ||
        (mobileData.none { it > 0.001f } && wifiData.none { it > 0.001f })

    val selectedColor = selectedType.getColor()
    val trackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.04f)
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
    val barWidth = barWidthFor(bucketCount)
    val barShape = remember { RoundedCornerShape(percent = 50) }

    LaunchedEffect(animationEpoch) {
        animationProgress.snapTo(0f)
        animationProgress.animateTo(
            targetValue = 1f,
            animationSpec = premiumSpring(),
        )
    }

    Column(modifier = modifier.fillMaxWidth().padding(top = 2.dp)) {
        Text(
            text = maxLabel,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 9.5.sp,
                fontWeight = FontWeight.ExtraBold,
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
            maxLines = 1,
            modifier = Modifier.padding(start = 12.dp, bottom = 4.dp),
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
                        onHorizontalDrag = { _, amount -> dragged += amount },
                    )
                },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(138.dp)
                    .padding(horizontal = 8.dp),
            ) {
                if (isDataEmpty) {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            AppIcons.ChartMain,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.15f),
                            modifier = Modifier.size(28.dp),
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.msg_no_usage_recorded),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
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
                            contentAlignment = Alignment.BottomCenter,
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(barWidth)
                                    .fillMaxHeight()
                                    .clip(barShape)
                                    .background(trackColor),
                            )

                            val targetVisual = if (rawVal > 0f) {
                                (rawVal.toDouble().pow(0.7)).toFloat().coerceIn(0.045f, 1f)
                            } else {
                                0f
                            }
                            val animatedVisual by animateFloatAsState(
                                targetValue = targetVisual,
                                animationSpec = tween(durationMillis = 500, easing = FastOutSlowInEasing),
                                label = "barHeight",
                            )
                            Box(
                                modifier = Modifier
                                    .width(barWidth)
                                    .layout { measurable, constraints ->
                                        val fraction = (animatedVisual * animationProgress.value).coerceIn(0f, 1f)
                                        val height = (constraints.maxHeight * fraction).roundToInt()
                                            .coerceIn(constraints.minHeight, constraints.maxHeight)
                                        val child = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
                                        layout(child.width, child.height) { child.place(0, 0) }
                                    }
                                    .clip(barShape)
                                    .background(
                                        if (isSelected) MaterialTheme.colorScheme.secondary
                                        else selectedColor,
                                    ),
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp),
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
                            letterSpacing = 0.sp,
                        ),
                        fontWeight = if (isCurrent || isSelected) FontWeight.Black else FontWeight.ExtraBold,
                        color = if (isSelected) MaterialTheme.colorScheme.secondary else labelColor,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}
