package com.godbeast.datamonitor.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material.icons.rounded.Wifi

/**
 * Shared vector icon references used across Home, AppDetail, and chart summary cells.
 */
object AppIcons {
    val TodayUsage = Icons.Rounded.Today
    val ThisMonthUsage = Icons.Rounded.CalendarMonth

    val Download = Icons.Rounded.ArrowDownward
    val Upload = Icons.Rounded.ArrowUpward
    val Wifi = Icons.Rounded.Wifi
    val Mobile = Icons.Rounded.SignalCellularAlt
    val Filter = Icons.Rounded.FilterList
    val ChartMain = Icons.Rounded.BarChart
}
