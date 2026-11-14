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
 * - Width: ~148dp for 2 tabs (~70dp per tab), leaving full screen visibility on both sides.
 * - Height: ~46dp outer capsule with 38dp active indicator pill.
 * - Overlay style: floats cleanly above list content without creating an empty void or blocking views.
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

    val isSettings = activeDestination == Destination.Settings

    // Continuous fraction: 0f = Home, 1f = Settings
    val effectiveFraction = pagerOffsetFraction?.coerceIn(0f, 1f)
        ?: if (isSettings) 1f else 0f

    val totalSpan = itemWidth + itemGap

    val animatedOffset: Dp = if (pagerOffsetFraction != null) {
        totalSpan * effectiveFraction
    } else {
        val targetOffset = if (isSettings) totalSpan else 0.dp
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
    val isSettingsActive = effectiveFraction >= 0.5f

    // Signature Morphe Settings gear rotation (0° to 90° with spring physics)
    val targetRotation = effectiveFraction * 90f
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
                var homeCenter by remember { mutableStateOf(Offset.Zero) }

                val homeIconColor by animateColorAsState(
                    targetValue = if (isHomeActive) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                    },
                    label = "HomeIconColor"
                )
                val homeTextColor by animateColorAsState(
                    targetValue = if (isHomeActive) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                    },
                    label = "HomeTextColor"
                )
                val homeIconScale by animateFloatAsState(
                    targetValue = if (isHomeActive) 1.04f else 0.96f,
                    animationSpec = spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMedium),
                    label = "HomeIconScale"
                )

                Box(
                    modifier = Modifier
                        .width(itemWidth)
                        .height(itemHeight)
                        .clip(CircleShape)
                        .onGloballyPositioned { homeCenter = it.boundsInRoot().center }
                        .bounceClick(scaleDown = 0.94f) {
                            onNavigate(Destination.Home, homeCenter)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = if (isHomeActive) Icons.Filled.Home else Icons.Outlined.Home,
                            contentDescription = stringResource(R.string.title_home),
                            tint = homeIconColor,
                            modifier = Modifier
                                .size(18.dp)
                                .graphicsLayer {
                                    scaleX = homeIconScale
                                    scaleY = homeIconScale
                                }
                        )
                        Spacer(modifier = Modifier.height(1.dp))
                        Text(
                            text = stringResource(R.string.title_home),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                lineHeight = 11.sp,
                                fontWeight = if (isHomeActive) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = homeTextColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // 2. Settings Item
                var settingsCenter by remember { mutableStateOf(Offset.Zero) }

                val settingsIconColor by animateColorAsState(
                    targetValue = if (isSettingsActive) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                    },
                    label = "SettingsIconColor"
                )
                val settingsTextColor by animateColorAsState(
                    targetValue = if (isSettingsActive) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                    },
                    label = "SettingsTextColor"
                )
                val settingsIconScale by animateFloatAsState(
                    targetValue = if (isSettingsActive) 1.04f else 0.96f,
                    animationSpec = spring(dampingRatio = 0.75f, stiffness = Spring.StiffnessMedium),
                    label = "SettingsIconScale"
                )

                Box(
                    modifier = Modifier
                        .width(itemWidth)
                        .height(itemHeight)
                        .clip(CircleShape)
                        .onGloballyPositioned { settingsCenter = it.boundsInRoot().center }
                        .bounceClick(scaleDown = 0.94f) {
                            onNavigate(Destination.Settings, settingsCenter)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = if (isSettingsActive) Icons.Filled.Settings else Icons.Outlined.Settings,
                            contentDescription = stringResource(R.string.title_settings),
                            tint = settingsIconColor,
                            modifier = Modifier
                                .size(18.dp)
                                .graphicsLayer {
                                    scaleX = settingsIconScale
                                    scaleY = settingsIconScale
                                    rotationZ = settingsRotation
                                }
                        )
                        Spacer(modifier = Modifier.height(1.dp))
                        Text(
                            text = stringResource(R.string.title_settings),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 10.sp,
                                lineHeight = 11.sp,
                                fontWeight = if (isSettingsActive) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = settingsTextColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}
