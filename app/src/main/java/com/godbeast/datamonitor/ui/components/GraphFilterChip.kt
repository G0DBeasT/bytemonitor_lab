// The single filter-chip control used by the Home graph card and the App Usage
// summary card. Both screens call this composable, so the two chips are always
// identical in size, shape, colours, typography and menu behaviour.
//
// Visual contract (mirrors `.filter-chip.fitted` in preview/styles.css):
//  * width fits the LONGEST menu option, so the chip never resizes when the
//    selection changes;
//  * symmetric horizontal padding, NO trailing drop-down arrow;
//  * the open menu marks the chosen row with a Material 3 tonal block, not a
//    leading check mark.
package com.godbeast.datamonitor.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.godbeast.datamonitor.ui.theme.ChipMenuMetrics
import com.godbeast.datamonitor.ui.theme.ChipMetrics

/**
 * Compact period / network dropdown chip, sized to its widest option.
 *
 * The caller places two of these in a `Row` with
 * `Arrangement.SpaceBetween` — the chip owns its own width and must never be
 * given `Modifier.weight(1f)`, which would stretch it back to half the card.
 */
@Composable
fun GraphFilterChip(
    selectedText: String,
    options: List<String>,
    contentDescription: String,
    modifier: Modifier = Modifier,
    onSelect: (String) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }

    // Local alias: inside a `semantics { }` block the receiver also exposes a
    // `contentDescription` extension, so referencing the parameter directly
    // there is ambiguous.
    val chipDescription = contentDescription
    val shape = RoundedCornerShape(ChipMetrics.corner)
    val labelStyle = MaterialTheme.typography.labelLarge.copy(
        fontSize = ChipMetrics.fontSize,
        lineHeight = ChipMetrics.lineHeight,
        letterSpacing = ChipMetrics.letterSpacing,
        fontWeight = FontWeight.Bold
    )

    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .height(ChipMetrics.height)
                .background(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = shape
                )
                .border(
                    width = ChipMetrics.borderWidth,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = ChipMetrics.borderAlpha),
                    shape = shape
                )
                .clip(shape)
                .clickable { expanded = true }
                .semantics { this.contentDescription = chipDescription }
                .padding(horizontal = ChipMetrics.paddingH),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Every option is stacked in the same box at zero alpha, so the box
            // measures as wide as the longest label. This is the Compose
            // equivalent of the preview's `.chip-fit` ghost-span grid.
            Box(contentAlignment = Alignment.CenterStart) {
                options.forEach { option ->
                    Text(
                        text = option,
                        style = labelStyle,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier
                            .alpha(0f)
                            .clearAndSetSemantics {}
                    )
                }
                Text(
                    text = selectedText,
                    style = labelStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.widthIn(min = ChipMenuMetrics.minWidth),
            shape = RoundedCornerShape(ChipMenuMetrics.corner),
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 0.dp,
            shadowElevation = 8.dp,
            border = BorderStroke(
                ChipMetrics.borderWidth,
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = ChipMenuMetrics.borderAlpha)
            )
        ) {
            options.forEach { option ->
                val isSelected = option == selectedText
                // A plain Row rather than DropdownMenuItem: the latter forces a
                // 48dp minimum touch height, which would make these rows taller
                // than the preview's compact menu.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(ChipMenuMetrics.itemCorner))
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.secondaryContainer
                            else Color.Transparent
                        )
                        .clickable {
                            expanded = false
                            onSelect(option)
                        }
                        .padding(
                            horizontal = ChipMenuMetrics.itemPaddingH,
                            vertical = ChipMenuMetrics.itemPaddingV
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = option,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = ChipMenuMetrics.itemFontSize
                        ),
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                        color = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer
                        else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
