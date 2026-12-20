package com.godbeast.datamonitor.ui.components

import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.godbeast.datamonitor.ui.theme.bounceClick
import kotlin.math.abs
import kotlin.math.roundToInt

internal val PillSpring = spring<Float>(
    dampingRatio = 0.70f,
    stiffness = 520f,
    visibilityThreshold = 0.0005f,
)

/** Position is in tab widths. The caller owns the spring so gestures never chase a second animation. */
@Composable
internal fun SlidingPillSegmentedBar(
    options: List<String>,
    position: () -> Float,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 44.dp,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    pillColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    pillBorderColor: Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.42f),
    activeTextColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
    inactiveTextColor: Color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
) {
    if (options.isEmpty()) return
    val last = options.lastIndex
    val selectedIndex by remember(position, last) {
        derivedStateOf { position().roundToInt().coerceIn(0, last) }
    }
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1f else 1f
    val inset = 3.dp
    Surface(
        shape = CircleShape,
        color = containerColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.30f)),
        modifier = modifier.fillMaxWidth().height(height),
    ) {
        Box(Modifier.fillMaxSize().padding(inset)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(1f / options.size)
                    .fillMaxHeight()
                    .graphicsLayer {
                        val raw = position()
                        val page = raw.coerceIn(0f, last.toFloat())
                        val overshoot = (raw - page) * direction
                        val wallImpact = abs(overshoot).coerceAtMost(0.18f)
                        val travel = (inset - 1.dp).toPx()
                        translationX = direction * page * size.width +
                            (overshoot * size.width).coerceIn(-travel, travel)
                        // Compress towards the contact edge without crossing the track border.
                        transformOrigin = TransformOrigin(if (overshoot < 0f) 0f else 1f, 0.5f)
                        scaleX = 1f - wallImpact * 0.14f
                        scaleY = 1f + wallImpact * 0.05f
                    }
                    .clip(CircleShape)
                    .background(pillColor)
                    .border(BorderStroke(1.dp, pillBorderColor), CircleShape),
            )
            Row(Modifier.fillMaxSize().selectableGroup()) {
                options.forEachIndexed { index, label ->
                    val isSelected = index == selectedIndex
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .semantics {
                                role = Role.Tab
                                selected = isSelected
                            }
                            .bounceClick(scaleDown = 0.96f) { onSelect(index) },
                        contentAlignment = Alignment.Center,
                    ) {
                        val proximity = (1f - abs(position().coerceIn(0f, last.toFloat()) - index))
                            .coerceIn(0f, 1f)
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = lerp(inactiveTextColor, activeTextColor, proximity),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
