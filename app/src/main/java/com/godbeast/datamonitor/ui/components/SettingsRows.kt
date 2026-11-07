// Shared composable items for rendering standardized preference rows, switch toggles, and slider bars.
package com.godbeast.datamonitor.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import com.godbeast.datamonitor.ui.theme.SettingsMetrics
import com.godbeast.datamonitor.ui.theme.StaggeredEntrance
import com.godbeast.datamonitor.ui.theme.bounceClick

@Composable
fun SettingsItem(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    trailingContent: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.bounceClick { onClick() } else Modifier)
            .padding(
                horizontal = SettingsMetrics.rowPaddingH,
                vertical = SettingsMetrics.rowPaddingV
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(SettingsMetrics.iconCircle)
                .background(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(SettingsMetrics.iconGlyph)
            )
        }

        Spacer(modifier = Modifier.width(SettingsMetrics.rowGap))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = SettingsMetrics.titleFontSize,
                    lineHeight = SettingsMetrics.titleFontSize,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = SettingsMetrics.titleLetterSpacing,
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                    lineHeightStyle = LineHeightStyle(
                        alignment = LineHeightStyle.Alignment.Center,
                        trim = LineHeightStyle.Trim.Both
                    )
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
            subtitle?.let {
                Spacer(modifier = Modifier.height(SettingsMetrics.subMarginTop))
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = SettingsMetrics.subFontSize,
                        lineHeight = SettingsMetrics.subFontSize,
                        letterSpacing = 0.sp,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                        lineHeightStyle = LineHeightStyle(
                            alignment = LineHeightStyle.Alignment.Center,
                            trim = LineHeightStyle.Trim.Both
                        )
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (trailingContent != null) {
            Spacer(modifier = Modifier.width(SettingsMetrics.rowGap))
            trailingContent()
        } else if (onClick != null) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                modifier = Modifier.size(SettingsMetrics.chevron)
            )
        }
    }
}

@Composable
fun SettingsGroup(
    title: String,
    staggerIndex: Int? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth().padding(top = SettingsMetrics.groupPaddingTop)) {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelLarge.copy(
                fontSize = SettingsMetrics.groupLabelFontSize,
                lineHeight = SettingsMetrics.groupLabelFontSize,
                fontWeight = FontWeight.Black,
                letterSpacing = SettingsMetrics.groupLabelLetterSpacing
            ),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(
                horizontal = SettingsMetrics.groupLabelPaddingH,
                vertical = SettingsMetrics.groupLabelPaddingV
            )
        )
        StaggeredEntrance(index = staggerIndex) {
            Card(
                modifier = Modifier.padding(
                    horizontal = SettingsMetrics.cardMarginH,
                    vertical = SettingsMetrics.cardMarginV
                ),
                shape = RoundedCornerShape(SettingsMetrics.cardCorner),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = SettingsMetrics.cardPaddingV)
                ) {
                    content()
                }
            }
        }
    }
}
