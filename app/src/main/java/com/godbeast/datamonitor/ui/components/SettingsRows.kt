// Shared composable items for rendering Morphe-style segmented preference cards and section headers.
package com.godbeast.datamonitor.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.godbeast.datamonitor.ui.theme.LocalIsDarkTheme
import com.godbeast.datamonitor.ui.theme.StaggeredEntrance
import com.godbeast.datamonitor.ui.theme.bounceClick

enum class SettingsItemPosition {
    SINGLE,
    TOP,
    MIDDLE,
    BOTTOM
}

private fun targetCornersForPosition(position: SettingsItemPosition): Pair<Dp, Dp> {
    val outer = 16.dp
    val inner = 4.dp
    return when (position) {
        SettingsItemPosition.SINGLE -> outer to outer
        SettingsItemPosition.TOP -> outer to inner
        SettingsItemPosition.MIDDLE -> inner to inner
        SettingsItemPosition.BOTTOM -> inner to outer
    }
}

internal data class SettingsGroupEntry(
    val visible: Boolean = true,
    val animated: Boolean = false,
    val content: @Composable (SettingsItemPosition) -> Unit,
)

class SettingsGroupScope {
    internal val items = mutableListOf<SettingsGroupEntry>()

    fun item(content: @Composable (SettingsItemPosition) -> Unit) {
        items += SettingsGroupEntry(visible = true, animated = false, content = content)
    }

    fun animatedItem(
        visible: Boolean,
        content: @Composable (SettingsItemPosition) -> Unit,
    ) {
        items += SettingsGroupEntry(visible = visible, animated = true, content = content)
    }
}

@Composable
fun SettingsGroup(
    title: String,
    icon: ImageVector? = null,
    staggerIndex: Int? = null,
    isFirstGroup: Boolean = false,
    content: SettingsGroupScope.() -> Unit
) {
    val scope = SettingsGroupScope().apply(content)
    val visibleIndices = scope.items.indices.filter { scope.items[it].visible }
    val visibleCount = visibleIndices.size

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = if (isFirstGroup) 6.dp else 18.dp)
    ) {
        // Morphe-style compact, Title Case section header with optional leading icon
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 16.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
            }
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.2.sp
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        StaggeredEntrance(index = staggerIndex) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
            ) {
                scope.items.forEachIndexed { index, entry ->
                    val visibleRank = visibleIndices.indexOf(index)
                    val position = when {
                        visibleRank < 0 -> SettingsItemPosition.BOTTOM
                        visibleCount == 1 -> SettingsItemPosition.SINGLE
                        visibleRank == 0 -> SettingsItemPosition.TOP
                        visibleRank == visibleCount - 1 -> SettingsItemPosition.BOTTOM
                        else -> SettingsItemPosition.MIDDLE
                    }
                    val needsTopSpacing = visibleRank > 0 || (!entry.visible && visibleCount > 0)

                    if (entry.animated) {
                        AnimatedVisibility(
                            visible = entry.visible,
                            enter = expandVertically(
                                animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
                                expandFrom = Alignment.Top,
                            ) + fadeIn(animationSpec = tween(durationMillis = 220)),
                            exit = shrinkVertically(
                                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                                shrinkTowards = Alignment.Top,
                            ) + fadeOut(animationSpec = tween(durationMillis = 180)),
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                if (needsTopSpacing) {
                                    Spacer(modifier = Modifier.height(3.dp))
                                }
                                entry.content(position)
                            }
                        }
                    } else if (entry.visible) {
                        if (visibleRank > 0) {
                            Spacer(modifier = Modifier.height(3.dp))
                        }
                        entry.content(position)
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsItem(
    icon: Any,
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    showChevron: Boolean = false,
    trailingIcon: ImageVector? = null,
    trailingContent: @Composable (() -> Unit)? = null,
    position: SettingsItemPosition = SettingsItemPosition.SINGLE,
) {
    val (targetTopCorner, targetBottomCorner) = targetCornersForPosition(position)
    val topCorner by animateDpAsState(
        targetValue = targetTopCorner,
        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
        label = "settingsTopCorner",
    )
    val bottomCorner by animateDpAsState(
        targetValue = targetBottomCorner,
        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
        label = "settingsBottomCorner",
    )
    val itemShape: Shape = RoundedCornerShape(
        topStart = topCorner,
        topEnd = topCorner,
        bottomStart = bottomCorner,
        bottomEnd = bottomCorner,
    )
    val colorScheme = MaterialTheme.colorScheme
    val isDark = LocalIsDarkTheme.current
    // Ensure distinct elevation in Dark, Material You, Light, and AMOLED (where background == Black)
    val isAmoledSurface = isDark && colorScheme.background == Color.Black
    val containerColor = when {
        isAmoledSurface -> colorScheme.surfaceContainerHigh.copy(alpha = 0.72f)
        isDark -> colorScheme.surfaceContainer
        else -> colorScheme.surfaceContainerLow
    }
    val borderColor = colorScheme.outlineVariant.copy(
        alpha = if (isAmoledSurface) 0.55f else 0.45f
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier.bounceClick(scaleDown = 0.985f) { onClick() }
                } else {
                    Modifier
                }
            ),
        shape = itemShape,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Bare, clean leading icon (no circular background bubble)
            Box(
                modifier = Modifier.size(24.dp),
                contentAlignment = Alignment.Center
            ) {
                when (icon) {
                    is ImageVector -> Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = colorScheme.primary,
                        modifier = Modifier.size(21.dp)
                    )
                    is Painter -> Icon(
                        painter = icon,
                        contentDescription = null,
                        tint = colorScheme.primary,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(16.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        letterSpacing = 0.sp
                    ),
                    color = colorScheme.onSurface
                )
                if (!subtitle.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontSize = 12.5.sp,
                            lineHeight = 16.sp,
                            letterSpacing = 0.1.sp
                        ),
                        color = colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
                    )
                }
            }

            if (trailingContent != null) {
                Spacer(modifier = Modifier.width(12.dp))
                trailingContent()
            } else if (trailingIcon != null) {
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = trailingIcon,
                    contentDescription = null,
                    tint = colorScheme.primary.copy(alpha = 0.75f),
                    modifier = Modifier.size(18.dp)
                )
            } else if (onClick != null || showChevron) {
                Spacer(modifier = Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = colorScheme.primary.copy(alpha = 0.75f),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
