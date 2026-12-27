package com.godbeast.datamonitor.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.speedtest.SpeedTestHistoryStore
import com.godbeast.datamonitor.data.speedtest.SpeedTestRun
import com.godbeast.datamonitor.ui.components.PillSpring
import com.godbeast.datamonitor.ui.components.SlidingPillSegmentedBar
import com.godbeast.datamonitor.ui.theme.LocalIsDarkTheme
import com.godbeast.datamonitor.utils.SizeFormatter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

private typealias DeleteTest = (run: SpeedTestRun, onFailure: () -> Unit) -> Unit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SpeedTestHistorySheet(runs: List<SpeedTestRun>?, onDelete: DeleteTest, onDismiss: () -> Unit) {
    val light = !LocalIsDarkTheme.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        properties = ModalBottomSheetProperties(
            isAppearanceLightStatusBars = light,
            isAppearanceLightNavigationBars = light,
        ),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            HistoryHeader(onDismiss)
            Spacer(Modifier.height(14.dp))
            if (runs == null) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else {
                HistoryList(runs, onDelete)
            }
        }
    }
}

@Composable
private fun HistoryHeader(onDismiss: () -> Unit) {
    val limit = SpeedTestHistoryStore.MAX_RECENT_RUNS
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.speed_history_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                pluralStringResource(R.plurals.speed_history_limit, limit, limit),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onDismiss) {
            Icon(Icons.Rounded.Close, stringResource(R.string.speed_history_close))
        }
    }
}

@Composable
private fun HistoryList(runs: List<SpeedTestRun>, onDelete: DeleteTest) {
    var filter by rememberSaveable { mutableIntStateOf(0) }
    val options = listOf(
        stringResource(R.string.filter_all),
        stringResource(R.string.label_mobile),
        stringResource(R.string.label_wifi),
    )
    val position = animateFloatAsState(filter.toFloat(), animationSpec = PillSpring, label = "History filter")
    SlidingPillSegmentedBar(options, { position.value }, { filter = it })
    val zone = remember { ZoneId.systemDefault() }
    val context = LocalContext.current
    val clock = remember(context) { android.text.format.DateFormat.getTimeFormat(context) }
    val dateFormat = remember { DateTimeFormatter.ofPattern("d MMM yyyy") }
    val days = remember(runs, filter, zone) {
        val network = when (filter) {
            1 -> "mobile"
            2 -> "wifi"
            else -> null
        }
        // Timestamps can repeat after the device clock is set back.
        val occurrences = mutableMapOf<String, Int>()
        runs.filter { network == null || it.networkKey == network }
            .map { run ->
                val key = "${run.timestampMillis}-${run.networkKey}"
                val occurrence = occurrences.getOrDefault(key, 0)
                occurrences[key] = occurrence + 1
                "$key-$occurrence" to run
            }
            .groupBy { (_, run) -> Instant.ofEpochMilli(run.timestampMillis).atZone(zone).toLocalDate() }
    }
    if (days.isEmpty()) {
        Box(Modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) {
            Text(
                if (runs.isEmpty()) stringResource(R.string.speed_history_empty)
                else stringResource(R.string.speed_history_empty_network, options[filter]),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    val today = LocalDate.now(zone)
    val yesterday = today.minusDays(1)
    key(filter) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
            days.forEach { (day, tests) ->
                item(key = day.toString(), contentType = "date") {
                    Text(
                        when (day) {
                            today -> stringResource(R.string.label_today)
                            yesterday -> stringResource(R.string.speed_history_yesterday)
                            else -> day.format(dateFormat)
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 18.dp, bottom = 4.dp),
                    )
                }
                items(tests, key = { it.first }, contentType = { "run" }) { (_, run) ->
                    val time = remember(run.timestampMillis, clock) { clock.format(Date(run.timestampMillis)) }
                    SwipeableHistoryRow(run, time, onDelete)
                }
            }
        }
    }
}

@Composable
private fun SwipeableHistoryRow(run: SpeedTestRun, time: String, onDelete: DeleteTest) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val deleteLabel = stringResource(R.string.speed_history_delete)
    val ltr = LocalLayoutDirection.current == LayoutDirection.Ltr
    // A physical right swipe deletes even when the layout direction is RTL.
    val right = if (ltr) SwipeToDismissBoxValue.StartToEnd else SwipeToDismissBoxValue.EndToStart
    val swipe = remember(run) {
        SwipeToDismissBoxState(SwipeToDismissBoxValue.Settled, positionalThreshold = { it * 0.4f })
    }
    val delete = {
        onDelete(run) {
            scope.launch { swipe.reset() }
            Toast.makeText(context, R.string.speed_history_delete_failed, Toast.LENGTH_SHORT).show()
        }
    }
    SwipeToDismissBox(
        state = swipe,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)),
        enableDismissFromStartToEnd = ltr,
        enableDismissFromEndToStart = !ltr,
        onDismiss = { if (it == right) delete() },
        backgroundContent = {
            Box(
                Modifier.fillMaxSize()
                    .graphicsLayer { alpha = if (swipe.dismissDirection == right) 1f else 0f }
                    .background(colors.errorContainer)
                    .padding(horizontal = 16.dp),
                contentAlignment = if (ltr) Alignment.CenterStart else Alignment.CenterEnd,
            ) {
                Icon(Icons.Rounded.Delete, null, tint = colors.onErrorContainer)
            }
        },
    ) {
        HistoryRow(
            run, time,
            Modifier.background(colors.surfaceContainer).semantics {
                customActions = listOf(CustomAccessibilityAction(deleteLabel) {
                    delete()
                    true
                })
            },
        )
    }
    HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.35f))
}

@Composable
private fun HistoryRow(run: SpeedTestRun, time: String, modifier: Modifier) {
    var expanded by rememberSaveable(run) { mutableStateOf(false) }
    val requester = remember { BringIntoViewRequester() }
    val (network, icon) = when (run.networkKey) {
        "wifi" -> R.string.label_wifi to Icons.Rounded.Wifi
        "mobile" -> R.string.label_mobile to Icons.Rounded.SignalCellularAlt
        "ethernet" -> R.string.network_info_transport_ethernet to Icons.Rounded.Lan
        "vpn" -> R.string.network_info_transport_vpn to Icons.Rounded.VpnKey
        else -> R.string.label_unknown to Icons.Rounded.NetworkCheck
    }
    val colors = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxWidth().bringIntoViewRequester(requester)
            .clickable(role = Role.Button) { expanded = !expanded }
            .padding(vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Surface(color = colors.secondaryContainer, shape = CircleShape, modifier = Modifier.size(36.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(icon, null, tint = colors.onSecondaryContainer, modifier = Modifier.size(19.dp))
                }
            }
            Column {
                Text(stringResource(network), style = MaterialTheme.typography.labelLarge)
                Text(time, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                modifier = Modifier.weight(1f),
            ) {
                DirectionValue(true, formatSpeed(run.downloadMBps))
                DirectionValue(false, formatSpeed(run.uploadMBps))
            }
            Icon(
                if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                null, tint = colors.onSurfaceVariant, modifier = Modifier.size(17.dp),
            )
        }
        AnimatedVisibility(expanded) {
            // Only a new expansion should scroll. A recycled, already-open row must
            // never pull the list back while the user is scrolling past it.
            val visibility = transition
            LaunchedEffect(visibility) {
                if (visibility.currentState == EnterExitState.PreEnter) {
                    snapshotFlow { visibility.currentState }.first { it == EnterExitState.Visible }
                    requester.bringIntoView()
                }
            }
            Surface(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                color = colors.surfaceContainerHigh,
                shape = RoundedCornerShape(14.dp),
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            "${stringResource(R.string.speed_test_latency)}  ${formatMs(run.latencyMs)}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text(
                            "${stringResource(R.string.speed_test_jitter)}  ${formatMs(run.jitterMs)}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    run.transfer?.let { transfer ->
                        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(stringResource(R.string.speed_data_used), style = MaterialTheme.typography.bodySmall)
                            Text(
                                remember(transfer) { formatHistoryMb(transfer.totalBytes) },
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        TransferBreakdown(transfer)
                    }
                }
            }
        }
    }
}

private fun formatHistoryMb(bytes: Long): String = when {
    bytes % SizeFormatter.MB == 0L -> "${bytes / SizeFormatter.MB} MB"
    SizeFormatter.megabytes(bytes) < 0.005 -> "<0.01 MB"
    else -> String.format(Locale.US, "%.2f MB", SizeFormatter.megabytes(bytes))
}
