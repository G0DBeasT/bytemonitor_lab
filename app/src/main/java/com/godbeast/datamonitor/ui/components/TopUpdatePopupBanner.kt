package com.godbeast.datamonitor.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Update
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.godbeast.datamonitor.R
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

@Composable
fun TopUpdatePopupBanner(
    visible: Boolean,
    latestTag: String?,
    onClick: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dismiss by rememberUpdatedState(onDismiss)
    val offsetX = remember(latestTag) { Animatable(0f) }
    // Modifier.offset mirrors X in RTL, but drag deltas are physical screen coordinates.
    val offsetDirection = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    val dismissThresholdPx = with(LocalDensity.current) { 88.dp.toPx() }

    LaunchedEffect(visible, latestTag) {
        if (visible) offsetX.snapTo(0f)
    }

    AnimatedVisibility(
        visible = visible && !latestTag.isNullOrBlank(),
        enter = slideInVertically(
            initialOffsetY = { -it - 32 },
            animationSpec = tween(280, easing = EaseOutCubic),
        ) + fadeIn(tween(200)),
        exit = slideOutVertically(
            targetOffsetY = { -it - 32 },
            animationSpec = tween(220, easing = EaseOutCubic),
        ) + fadeOut(tween(160)),
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 14.dp, vertical = 6.dp),
        ) {
            Surface(
                onClick = onClick,
                enabled = visible,
                modifier = Modifier
                    .fillMaxWidth()
                    .offset { IntOffset(offsetDirection * offsetX.value.roundToInt(), 0) }
                    .graphicsLayer {
                        val progress = (abs(offsetX.value) / (dismissThresholdPx * 2f)).coerceIn(0f, 1f)
                        alpha = 1f - progress * 0.75f
                    }
                    .pointerInput(latestTag, visible, dismissThresholdPx) {
                        if (visible) detectBannerSwipes(offsetX, dismissThresholdPx) { dismiss() }
                    }
                    .pointerInput(Unit) {
                        // A vertical swipe that ends inside the card must not become a tap.
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            awaitTouchSlopOrCancellation(down.id) { change, overSlop ->
                                if (abs(overSlop.y) > abs(overSlop.x)) change.consume()
                            }
                        }
                    },
                shape = RoundedCornerShape(16.dp),
                color = lerp(
                    MaterialTheme.colorScheme.surfaceContainerHigh,
                    MaterialTheme.colorScheme.primaryContainer,
                    0.42f,
                ),
                tonalElevation = 4.dp,
                shadowElevation = 8.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f),
                        modifier = Modifier.size(36.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Update,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.top_update_popup_title),
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp),
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = stringResource(R.string.top_update_popup_subtitle),
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

// Bind the animation to this pointer handler so hiding the card or changing
// the release cancels any pending dismissal along with the gesture.
private suspend fun PointerInputScope.detectBannerSwipes(
    offsetX: Animatable<Float, AnimationVector1D>,
    dismissThresholdPx: Float,
    dismiss: () -> Unit,
) = coroutineScope {
    var settling: Job? = null
    var dragX = 0f
    fun settle(dismissed: Boolean) {
        settling = launch {
            if (dismissed) {
                val distance = maxOf(420.dp.toPx(), size.width + 14.dp.toPx())
                val target = if (dragX > 0f) distance else -distance
                offsetX.animateTo(target, tween(180, easing = EaseOutCubic))
                dismiss()
            } else {
                offsetX.animateTo(
                    0f,
                    spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMedium,
                    ),
                )
            }
        }
    }

    detectHorizontalDragGestures(
        onDragStart = {
            settling?.cancel()
            dragX = offsetX.value
        },
        onHorizontalDrag = { change, delta ->
            change.consume()
            dragX += delta
            launch(start = CoroutineStart.UNDISPATCHED) { offsetX.snapTo(dragX) }
        },
        onDragEnd = { settle(abs(dragX) >= dismissThresholdPx) },
        onDragCancel = { settle(false) },
    )
}
