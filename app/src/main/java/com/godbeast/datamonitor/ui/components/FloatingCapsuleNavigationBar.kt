package com.godbeast.datamonitor.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.ui.screens.Destination
import com.godbeast.datamonitor.ui.theme.bounceClick

/**
 * Compact floating capsule navigation bar proportionally matched to the Morphe app.
 * - 3 tabs: Home (0), Speed Test (1), Settings (2) (~70dp per tab).
 * - Height: ~46dp outer capsule with 38dp active indicator pill.
 * - Real-time gesture sync: indicator pill and icon transitions glide seamlessly with pager swipes.
 * - Settings gear spin: dynamic rotation transition matching Morphe's iconic bottom bar.
 */
@Composable
fun FloatingCapsuleNavigationBar(
    activeDestination: Destination,
    onNavigate: (Destination, Offset) -> Unit,
    modifier: Modifier = Modifier,
    pagerOffsetFraction: Float? = null
) {
    val itemWidth = 70.dp
    val itemHeight = 38.dp
    val itemGap = 2.dp
    val outerPadding = 3.dp

    val destinationIndex = when (activeDestination) {
        Destination.Home -> 0f
        Destination.SpeedTest -> 1f
        Destination.Settings -> 2f
        else -> 0f
    }

    // Continuous fraction: 0f = Home, 1f = Speed Test, 2f = Settings
    val effectiveFraction = pagerOffsetFraction?.coerceIn(0f, 2f) ?: destinationIndex
    val latestFraction by rememberUpdatedState(effectiveFraction)
    val totalSpan = itemWidth + itemGap

    val animatedOffset: Dp = if (pagerOffsetFraction != null) {
        totalSpan * effectiveFraction
    } else {
        val targetOffset = totalSpan * destinationIndex
        val anim by animateDpAsState(
            targetValue = targetOffset,
            animationSpec = spring(
                dampingRatio = 0.82f,
                stiffness = Spring.StiffnessMediumLow
            ),
            label = "PillSlideAnimation"
        )
        anim
    }

    val isHomeActive = effectiveFraction < 0.5f
    val isSpeedActive = effectiveFraction >= 0.5f && effectiveFraction < 1.5f
    val isSettingsActive = effectiveFraction >= 1.5f

    // Signature Morphe Settings gear rotation (0° to 90° with spring physics when entering Settings)
    val targetRotation = (effectiveFraction - 1f).coerceIn(0f, 1f) * 90f
    val settingsRotation by animateFloatAsState(
        targetValue = targetRotation,
        animationSpec = spring(
            dampingRatio = 0.68f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "SettingsRotation"
    )

    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.95f),
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
        ),
        shadowElevation = 8.dp,
        tonalElevation = 2.dp,
        modifier = modifier
            .wrapContentSize()
            .shadow(
                elevation = 10.dp,
                shape = CircleShape,
                ambientColor = Color.Black.copy(alpha = 0.35f),
                spotColor = Color.Black.copy(alpha = 0.25f)
            )
    ) {
        Box(
            modifier = Modifier.padding(outerPadding)
        ) {
            // Sliding Active Capsule Indicator
            Box(
                modifier = Modifier
                    .offset(x = animatedOffset)
                    .width(itemWidth)
                    .height(itemHeight)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.secondaryContainer)
                    .border(
                        BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.42f)
                        ),
                        shape = CircleShape
                    )
            )

            // Navigation Items Row
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(itemGap)
            ) {
                // 1. Home Item
                CapsuleNavItem(
                    label = stringResource(R.string.title_home),
                    icon = if (isHomeActive) Icons.Filled.Home else Icons.Outlined.Home,
                    isActive = isHomeActive,
                    itemWidth = itemWidth,
                    itemHeight = itemHeight,
                    onClick = { center -> onNavigate(Destination.Home, center) },
                )

                // 2. Speed Test Item (between Home and Settings)
                CapsuleNavItem(
                    label = stringResource(R.string.nav_speed_test),
                    isActive = isSpeedActive,
                    itemWidth = itemWidth,
                    itemHeight = itemHeight,
                    onClick = { center -> onNavigate(Destination.SpeedTest, center) },
                    customIcon = { iconColor, iconModifier ->
                        AnimatedSpeedGaugeIcon(
                            pageProgress = { latestFraction },
                            color = iconColor,
                            modifier = iconModifier,
                            iconSize = 18.dp,
                            speedPageIndex = 1f,
                            mode = SpeedNeedleMode.REV_ON_SPEED,
                        )
                    },
                )

                // 3. Settings Item
                CapsuleNavItem(
                    label = stringResource(R.string.title_settings),
                    icon = if (isSettingsActive) Icons.Filled.Settings else Icons.Outlined.Settings,
                    isActive = isSettingsActive,
                    itemWidth = itemWidth,
                    itemHeight = itemHeight,
                    iconRotationZ = settingsRotation,
                    onClick = { center -> onNavigate(Destination.Settings, center) },
                )
            }
        }
    }
}

@Composable
private fun CapsuleNavItem(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    isActive: Boolean,
    itemWidth: Dp,
    itemHeight: Dp,
    iconRotationZ: Float = 0f,
    customIcon: (@Composable (Color, Modifier) -> Unit)? = null,
    onClick: (Offset) -> Unit,
) {
    var itemCenter by remember { mutableStateOf(Offset.Zero) }

    val iconColor by animateColorAsState(
        targetValue = if (isActive) {
            MaterialTheme.colorScheme.onSecondaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
        },
        label = "${label}IconColor"
    )
    val textColor by animateColorAsState(
        targetValue = if (isActive) {
            MaterialTheme.colorScheme.onSurface
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
        },
        label = "${label}TextColor"
    )
    val iconScale by animateFloatAsState(
        targetValue = if (isActive) 1.04f else 0.96f,
        animationSpec = spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMedium),
        label = "${label}IconScale"
    )

    Box(
        modifier = Modifier
            .width(itemWidth)
            .height(itemHeight)
            .clip(CircleShape)
            .onGloballyPositioned { itemCenter = it.boundsInRoot().center }
            .bounceClick(scaleDown = 0.94f) {
                onClick(itemCenter)
            },
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            val iconModifier = Modifier
                .size(18.dp)
                .graphicsLayer {
                    scaleX = iconScale
                    scaleY = iconScale
                    rotationZ = iconRotationZ
                }
            if (customIcon != null) {
                customIcon(iconColor, iconModifier)
            } else if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = iconColor,
                    modifier = iconModifier
                )
            }
            Spacer(modifier = Modifier.height(1.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 10.sp,
                    lineHeight = 11.sp,
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium
                ),
                color = textColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
