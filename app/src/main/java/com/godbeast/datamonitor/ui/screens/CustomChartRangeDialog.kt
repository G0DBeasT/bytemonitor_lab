package com.godbeast.datamonitor.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.godbeast.datamonitor.R
import java.util.Calendar

/**
 * Date range picker used by the chart period selector when "Custom" is chosen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomChartRangeDialog(
    initialStartMillis: Long,
    initialEndMillis: Long,
    onDismiss: () -> Unit,
    onConfirm: (Long, Long) -> Unit,
) {
    val today = remember {
        Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }.timeInMillis
    }
    val defaultStart = remember(initialStartMillis) {
        if (initialStartMillis > 0L) initialStartMillis
        else Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -29) }.timeInMillis
    }
    val defaultEnd = remember(initialEndMillis) {
        if (initialEndMillis > 0L) initialEndMillis else System.currentTimeMillis()
    }

    val rangeState = rememberDateRangePickerState(
        initialSelectedStartDateMillis = defaultStart,
        initialSelectedEndDateMillis = defaultEnd,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis <= today
        }
    )

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 3.dp
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = stringResource(R.string.chart_custom_range),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(12.dp))
                DateRangePicker(
                    state = rangeState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(420.dp),
                    showModeToggle = false,
                    title = null,
                    headline = null,
                    colors = DatePickerDefaults.colors(
                        containerColor = Color.Transparent
                    )
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.btn_cancel))
                    }
                    TextButton(
                        enabled = rangeState.selectedStartDateMillis != null &&
                                rangeState.selectedEndDateMillis != null,
                        onClick = {
                            val start = rangeState.selectedStartDateMillis
                            val end = rangeState.selectedEndDateMillis
                            if (start != null && end != null) {
                                onConfirm(start, end)
                            }
                        }
                    ) {
                        Text(stringResource(R.string.btn_ok))
                    }
                }
            }
        }
    }
}
