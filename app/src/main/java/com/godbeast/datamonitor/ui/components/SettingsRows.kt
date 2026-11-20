// Shared composable items for rendering Morphe-style segmented preference cards and section headers.
package com.godbeast.datamonitor.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.godbeast.datamonitor.ui.theme.StaggeredEntrance
import com.godbeast.datamonitor.ui.theme.bounceClick

enum class SettingsItemPosition {
    SINGLE,
    TOP,
    MIDDLE,
    BOTTOM
}

private fun shapeForPosition(position: SettingsItemPosition): Shape {
    val outer = 16.dp
    val inner = 4.dp
    return when (position) {
        SettingsItemPosition.SINGLE -> RoundedCornerShape(outer)
        SettingsItemPosition.TOP -> RoundedCornerShape(
            topStart = outer,
            topEnd = outer,
            bottomStart = inner,
            bottomEnd = inner
        )
        SettingsItemPosition.MIDDLE -> RoundedCornerShape(inner)
        SettingsItemPosition.BOTTOM -> RoundedCornerShape(
            topStart = inner,
            topEnd = inner,
            bottomStart = outer,
            bottomEnd = outer
        )
    }
}

class SettingsGroupScope {
    internal val items = mutableListOf<@Composable (SettingsItemPosition) -> Unit>()

    fun item(content: @Composable (SettingsItemPosition) -> Unit) {
        items += content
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
    val itemCount = scope.items.size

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
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                scope.items.forEachIndexed { index, itemComposable ->
                    val position = when {
                        itemCount == 1 -> SettingsItemPosition.SINGLE
                        index == 0 -> SettingsItemPosition.TOP
                        index == itemCount - 1 -> SettingsItemPosition.BOTTOM
                        else -> SettingsItemPosition.MIDDLE
                    }
                    itemComposable(position)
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
    val itemShape = shapeForPosition(position)
    val colorScheme = MaterialTheme.colorScheme
    // Ensure distinct elevation in Dark, Material You, Light, and AMOLED (where background == Black)
    val isAmoledSurface = colorScheme.background == Color.Black
    val containerColor = when {
        isAmoledSurface -> colorScheme.surfaceContainerHigh.copy(alpha = 0.72f)
        isSystemInDarkTheme() || colorScheme.background.red < 0.2f -> colorScheme.surfaceContainer
        else -> colorScheme.surfaceContainerLow
    }
    val borderColor = colorScheme.outlineVariant.copy(
        alpha = if (isAmoledSurface) 0.55f else 0.45f
    )

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(itemShape)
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
