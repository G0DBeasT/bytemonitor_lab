// The single filter-chip control used by the Home graph card and the App Usage
// summary card. Both screens call this composable, so the two chips always
// behave identically.
package com.godbeast.datamonitor.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Compact period / network dropdown chip.
 *
 * The chip is exactly as wide as its longest option plus 12.dp of horizontal
 * padding on each side, so it never resizes when the selection changes and
 * never grows a trailing arrow (the option list is the affordance). This is
 * identical to the fitted chip in the browser preview: the button stacks every
 * option invisibly behind the selected one via intrinsic measurement.
 *
 * Metrics shared by every caller (Home graph card + App Usage summary card):
 * 30.dp tall, 9.dp corners, `surfaceContainerHigh` fill, 1.dp `outlineVariant`
 * border at 65% alpha (a 60% primary border + 10% primary wash while open),
 * 12.sp bold label with 0.1.sp tracking, and a 12.dp inset on both sides. The
 * caller supplies its own position via [modifier].
 */
@Composable
fun GraphFilterChip(
    selectedText: String,
    options: List<String>,
    contentDescription: String,
    modifier: Modifier = Modifier,
    isOptionEnabled: (String) -> Boolean = { true },
    onSelect: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    var buttonWidthDp by remember { mutableStateOf(0.dp) }
    val density = LocalDensity.current
    val labelStyle = TextStyle(
        fontSize = 12.sp,
        lineHeight = 13.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.1.sp,
    )
    val borderColor = if (expanded) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
    }

    Box(modifier = modifier) {
        Box(
            modifier = Modifier
                .width(IntrinsicSize.Max)
                .height(30.dp)
                .background(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(9.dp)
                )
                .then(
                    if (expanded) {
                        Modifier.background(
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                            shape = RoundedCornerShape(9.dp)
                        )
                    } else {
                        Modifier
                    }
                )
                .border(width = 1.dp, color = borderColor, shape = RoundedCornerShape(9.dp))
                .clipToBounds()
                .clickable { expanded = true }
                .onGloballyPositioned { coordinates ->
                    buttonWidthDp = with(density) { coordinates.size.width.toDp() }
                }
                .padding(horizontal = 12.dp)
                .semantics(mergeDescendants = true) {
                    role = Role.Button
                    this.contentDescription = contentDescription
                },
            contentAlignment = Alignment.CenterStart
        ) {
            // Invisible widest-option stack: fixes the width for every selection.
            Box {
                options.forEach { option ->
                    Text(
                        text = option,
                        style = labelStyle,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        color = Color.Transparent,
                        modifier = Modifier.clearAndSetSemantics { }
                    )
                }
                Text(
                    text = selectedText,
                    style = labelStyle,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            offset = DpOffset(0.dp, 4.dp),
            modifier = if (buttonWidthDp > 0.dp) Modifier.requiredWidth(buttonWidthDp) else Modifier,
            shape = RoundedCornerShape(12.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
        ) {
            options.forEach { option ->
                val enabled = isOptionEnabled(option)
                val isSelected = option == selectedText
                DropdownMenuItem(
                    enabled = enabled,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.heightIn(min = 36.dp)
                        .requiredHeight(36.dp)
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isSelected && enabled) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent),
                    text = {
                        Text(
                            text = option,
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp, lineHeight = 13.sp),
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = when {
                                !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                                isSelected -> MaterialTheme.colorScheme.onSecondaryContainer
                                else -> MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    onClick = {
                        if (enabled) {
                            expanded = false
                            onSelect(option)
                        }
                    }
                )
            }
        }
    }
}
