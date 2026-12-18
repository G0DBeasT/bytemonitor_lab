package com.godbeast.datamonitor.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.network.CellTowerInfo
import com.godbeast.datamonitor.data.network.formatDistanceMeters

@Composable
internal fun ExpandableCellCard(
    cell: CellTowerInfo,
    expanded: Boolean,
    onToggle: () -> Unit,
    onCopy: () -> Unit,
) {
    val signalColor by animateColorAsState(
        targetValue = signalQualityColor(cell.quality),
        animationSpec = tween(durationMillis = 320),
        label = "CellCardSignalColor",
    )
    val animatedSignalFraction by animateFloatAsState(
        targetValue = cell.signalFraction.coerceIn(0.04f, 1f),
        animationSpec = spring(
            dampingRatio = 0.80f,
            stiffness = Spring.StiffnessLow,
        ),
        label = "CellCardSignalFraction",
    )
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = tween(220),
        label = "CellChevron",
    )

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onToggle),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
        ) {
            // Header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = cell.radioLabel,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    if (cell.isServing) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Text(
                                text = if (cell.isPrimary) {
                                    stringResource(R.string.cell_info_badge_primary)
                                } else {
                                    stringResource(R.string.cell_info_badge_serving)
                                },
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                        }
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = cell.dbm?.let { "$it dBm" } ?: "-",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = signalColor,
                    )
                    Icon(
                        imageVector = Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .size(20.dp)
                            .rotate(chevronRotation),
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Linear Signal Bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animatedSignalFraction)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(signalColor)
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Summary metadata chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                cell.band?.let { CellMetaChip("Band $it") }
                cell.channelNumber?.let { CellMetaChip("Ch $it") }
                cell.mccMnc?.let { CellMetaChip(it) }
                CellMetaChip(cell.simLabel)
            }

            // Expanded detailed sections (RSRP/RSRQ/SINR, Identity, Spectrum, Range, Copy)
            AnimatedVisibility(
                visible = expanded,
                enter = fadeIn(tween(180)) + expandVertically(tween(240)),
                exit = fadeOut(tween(150)) + shrinkVertically(tween(200)),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))

                    // Metric mini-cards row (e.g. RSRP / RSRQ / SINR)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        cell.primaryMetrics.forEachIndexed { idx, metric ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier.weight(1f),
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)) {
                                    Text(
                                        text = metric.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = if (metric.unit.isNotBlank()) "${metric.value} ${metric.unit}" else metric.value,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = if (idx == 0) signalColor else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }

                    // Identity section
                    val identityRows = buildList {
                        cell.carrierName?.let { add(stringResource(R.string.cell_info_carrier) to it) }
                        add(stringResource(R.string.cell_info_sim) to cell.simLabel)
                        cell.mccMnc?.let { add(stringResource(R.string.cell_info_mcc_mnc) to it) }
                        cell.cellId?.let { add(stringResource(R.string.cell_info_cell_id) to it) }
                        cell.pciOrPsc?.let { add(cell.pciOrPscLabel to it) }
                        cell.tacOrLac?.let { add(cell.tacOrLacLabel to it) }
                    }
                    if (identityRows.isNotEmpty()) {
                        CellDetailGroupCard(
                            title = stringResource(R.string.cell_info_group_identity),
                            rows = identityRows,
                        )
                    }

                    // Spectrum section
                    val spectrumRows = buildList {
                        cell.channelNumber?.let { add(cell.channelLabel to it.toString()) }
                        cell.band?.let { add(stringResource(R.string.cell_info_stat_band) to it) }
                        cell.bandwidthKhz?.let {
                            add(stringResource(R.string.cell_info_bandwidth) to "${it / 1000} MHz")
                        }
                    }
                    if (spectrumRows.isNotEmpty()) {
                        CellDetailGroupCard(
                            title = stringResource(R.string.cell_info_group_spectrum),
                            rows = spectrumRows,
                        )
                    }

                    // Range section (Timing Advance & Estimated Distance)
                    val rangeRows = buildList {
                        cell.timingAdvance?.let { add(stringResource(R.string.cell_info_timing_advance) to it.toString()) }
                        cell.estimatedDistanceMeters?.let {
                            add(stringResource(R.string.cell_info_distance) to formatDistanceMeters(it))
                        }
                    }
                    if (rangeRows.isNotEmpty()) {
                        CellDetailGroupCard(
                            title = stringResource(R.string.cell_info_group_range),
                            rows = rangeRows,
                        )
                    }

                    // Copy Details Button
                    FilledTonalButton(
                        onClick = onCopy,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.cell_info_copy_details),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CellMetaChip(text: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun CellDetailGroupCard(
    title: String,
    rows: List<Pair<String, String>>,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 2.dp),
        )
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rows.forEach { (k, v) ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = k,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = v,
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }
        }
    }
}

internal fun copyCellDetails(context: Context, cell: CellTowerInfo) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("Cell Info", cell.formatCopyText()))
    Toast.makeText(
        context,
        context.getString(R.string.toast_copied_value, "Cell details"),
        Toast.LENGTH_SHORT,
    ).show()
}
