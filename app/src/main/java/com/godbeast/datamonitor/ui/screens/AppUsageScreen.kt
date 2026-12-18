// Detailed breakdown listing network consumption per-app. Supports sorting/filtering
// by Wi-Fi/mobile usage and splitting applications into user and system categories.
package com.godbeast.datamonitor.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.WifiTethering
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.godbeast.datamonitor.ui.theme.LocalAppExtendedColors
import com.godbeast.datamonitor.ui.viewmodels.AppUsageInfo
import com.godbeast.datamonitor.utils.SizeFormatter
import kotlin.math.roundToInt

private fun formatUsage(bytes: Long): String = SizeFormatter.format(bytes)

@Composable
fun ModernUsageSubItem(
    label: String,
    value: String,
    icon: ImageVector,
    color: Color
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon, 
                contentDescription = null, 
                tint = color, 
                modifier = Modifier.size(14.dp)
            )
        }
        Spacer(modifier = Modifier.width(10.dp))

        Column {
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.5.sp
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
fun AppIconSlot(
    appUsage: AppUsageInfo,
    modifier: Modifier = Modifier,
    iconSize: Dp = 32.dp,
    cornerRadius: Dp = 8.dp
) {
    val pkg = appUsage.packageName
    val lowerName = remember(appUsage.appName) { appUsage.appName.lowercase() }
    val isTethering = pkg == "tethering" || pkg.startsWith("tethering") ||
        lowerName.contains("tethering") || lowerName.contains("hotspot")
    val isRemoved = pkg == "removed_apps" || pkg.startsWith("removed") ||
        lowerName.contains("removed")
    val isSystem = pkg == "android.system" || pkg.startsWith("sys_") ||
        pkg.startsWith("android.") || pkg == "root_0" ||
        (appUsage.iconBitmap == null && lowerName.contains("system"))

    val extendedColors = LocalAppExtendedColors.current
    val symbolTint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
    val glyphSize = (iconSize.value * 0.80f).dp

    Box(
        modifier = modifier.size(iconSize),
        contentAlignment = Alignment.Center
    ) {
        when {
            appUsage.iconBitmap != null -> {
                Image(
                    bitmap = appUsage.iconBitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(cornerRadius))
                )
            }
            isTethering -> {
                Icon(
                    imageVector = Icons.Outlined.WifiTethering,
                    contentDescription = null,
                    tint = extendedColors.tetheringBadge,
                    modifier = Modifier.size(glyphSize)
                )
            }
            isRemoved -> {
                Icon(
                    imageVector = Icons.Outlined.Delete,
                    contentDescription = null,
                    tint = extendedColors.removedAppBadge,
                    modifier = Modifier.size(glyphSize)
                )
            }
            isSystem -> {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = null,
                    tint = symbolTint,
                    modifier = Modifier.size(glyphSize)
                )
            }
            else -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(cornerRadius))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = appUsage.appName.take(1).uppercase(),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 14.sp),
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun AppUsageItem(
    appUsage: AppUsageInfo,
    displayUsage: Long,
    maxUsageBytes: Long,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {}
) {
    val progress = if (maxUsageBytes > 0) {
        (displayUsage.toFloat() / maxUsageBytes.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val animatedProgress by animateFloatAsState(
        targetValue = if (progress > 0f) progress.coerceIn(0.03f, 1f) else 0f,
        animationSpec = tween(durationMillis = 450),
        label = "appProgress"
    )

    Surface(
        color = Color.Transparent,
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 1. Compact 32.dp rounded-square icon or theme-synced outline symbol
                AppIconSlot(
                    appUsage = appUsage,
                    iconSize = 32.dp,
                    cornerRadius = 8.dp
                )

                Spacer(modifier = Modifier.width(14.dp))

                // 2. Middle column: App name + thin progress bar (stops before usage text)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = appUsage.appName,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Normal,
                            fontSize = 14.sp,
                            lineHeight = 18.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.5.dp)
                            .clip(RoundedCornerShape(50))
                    ) {
                        Surface(
                            modifier = Modifier
                                .layout { measurable, constraints ->
                                    val width = (constraints.maxWidth * animatedProgress).roundToInt()
                                        .coerceIn(constraints.minWidth, constraints.maxWidth)
                                    val child = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                                    layout(child.width, child.height) { child.place(0, 0) }
                                }
                                .fillMaxHeight(),
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.primary
                        ) {}
                    }
                }

                Spacer(modifier = Modifier.width(14.dp))

                // 3. Right column: Usage total vertically centered (GlassWire style)
                Text(
                    text = remember(displayUsage) { formatUsage(displayUsage) },
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Normal,
                        fontFeatureSettings = "tnum"
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }

            HorizontalDivider(
                modifier = Modifier.fillMaxWidth(),
                thickness = 0.5.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)
            )
        }
    }
}
