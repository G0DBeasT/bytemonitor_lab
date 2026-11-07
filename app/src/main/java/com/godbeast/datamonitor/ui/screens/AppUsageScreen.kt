// Detailed breakdown listing network consumption per-app. Supports sorting/filtering
// by Wi-Fi/mobile usage and splitting applications into user and system categories.
package com.godbeast.datamonitor.ui.screens

import androidx.compose.animation.*
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.utils.SizeFormatter
import com.godbeast.datamonitor.utils.LiveRefreshEffect
import com.godbeast.datamonitor.ui.components.AppIcons
import com.godbeast.datamonitor.ui.components.GraphFilterChip
import com.godbeast.datamonitor.ui.viewmodels.AppUsageInfo
import com.godbeast.datamonitor.ui.dialogs.UnifiedPickerContainer
import com.godbeast.datamonitor.ui.dialogs.UnifiedPickerHeader
import com.godbeast.datamonitor.ui.theme.ChipMetrics
import com.godbeast.datamonitor.ui.theme.DateNavMetrics
import com.godbeast.datamonitor.ui.theme.UsageSummaryMetrics
import com.godbeast.datamonitor.ui.theme.bounceClick
import com.godbeast.datamonitor.ui.theme.premiumSpring
import com.godbeast.datamonitor.ui.theme.StaggeredEntrance
import com.godbeast.datamonitor.ui.viewmodels.AppUsageViewModel
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

private fun formatUsage(bytes: Long): String = SizeFormatter.format(bytes)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppUsageScreen(
    viewModel: AppUsageViewModel,
    modifier: Modifier = Modifier,
) {
    val locale = Locale.ENGLISH

    val filteredAppList by viewModel.filteredAppUsageList.collectAsState()
    val listState = rememberLazyListState()

    val pullRefreshState = rememberPullToRefreshState()

    // Live refresh while this screen is visible. The ViewModel skips static (past)
    // windows and never shows a spinner, so only the current day/month stays fresh.
    val liveRefreshSeconds by viewModel.liveRefreshSeconds.collectAsState()
    LiveRefreshEffect(intervalSeconds = liveRefreshSeconds) {
        viewModel.refreshLive()
    }

    val dayFilterLabel = stringResource(R.string.filter_daily)
    val monthFilterLabel = stringResource(R.string.filter_monthly)
    val customFilterLabel = stringResource(R.string.filter_custom)

    val savedTimeFilter by viewModel.timeFilter.collectAsState()
    val timeFilter = when (savedTimeFilter) {
        "month" -> monthFilterLabel
        "custom" -> customFilterLabel
        else -> dayFilterLabel
    }
    val (showTimeDropdown, setShowTimeDropdown) = remember { mutableStateOf(value = false) }
    val timeOptions = listOf(dayFilterLabel, monthFilterLabel, customFilterLabel)

    val mobileWifiFilterLabel = stringResource(R.string.filter_both)
    val mobileOnlyFilterLabel = stringResource(R.string.filter_mobile_only)
    val wifiOnlyFilterLabel = stringResource(R.string.filter_wifi_only)

    val savedNetworkFilter by viewModel.networkFilter.collectAsState()
    val networkFilter = when (savedNetworkFilter) {
        "mobile" -> mobileOnlyFilterLabel
        "wifi" -> wifiOnlyFilterLabel
        else -> mobileWifiFilterLabel
    }
    val (showNetworkDropdown, setShowNetworkDropdown) = remember { mutableStateOf(false) }
    val networkOptions = listOf(
        mobileWifiFilterLabel,
        mobileOnlyFilterLabel,
        wifiOnlyFilterLabel
    )

    val currentViewDate = viewModel.currentViewDate

    val (showDatePicker, setShowDatePicker) = remember { mutableStateOf(false) }
    val (showMonthPicker, setShowMonthPicker) = remember { mutableStateOf(false) }
    val (showDateRangePicker, setShowDateRangePicker) = remember { mutableStateOf(false) }



    LaunchedEffect(filteredAppList) {
        listState.scrollToItem(0)
    }

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = currentViewDate.timeInMillis,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                    val calendar = Calendar.getInstance()
                    calendar.set(Calendar.HOUR_OF_DAY, 23)
                    calendar.set(Calendar.MINUTE, 59)
                    calendar.set(Calendar.SECOND, 59)
                    calendar.set(Calendar.MILLISECOND, 999)
                    return utcTimeMillis <= calendar.timeInMillis
                }
            }
        )
        UnifiedPickerContainer(
            onDismissRequest = { setShowDatePicker(false) },
            onConfirm = {
                datePickerState.selectedDateMillis?.let { millis ->
                    viewModel.loadAppUsageForDate(millis)
                }
                setShowDatePicker(false)
            }
        ) {
            val selectedDate = datePickerState.selectedDateMillis ?: System.currentTimeMillis()
            val year = SimpleDateFormat("yyyy", locale).format(selectedDate)
            val date = SimpleDateFormat("MMM d", locale).format(selectedDate)

            UnifiedPickerHeader(
                title = date,
                subtitle = year,
                onPrevious = {
                    val cal = Calendar.getInstance()
                    cal.timeInMillis = datePickerState.selectedDateMillis ?: System.currentTimeMillis()
                    cal.add(Calendar.DAY_OF_YEAR, -1)
                    datePickerState.selectedDateMillis = cal.timeInMillis
                },
                onNext = {
                    val cal = Calendar.getInstance()
                    cal.timeInMillis = datePickerState.selectedDateMillis ?: System.currentTimeMillis()
                    val today = Calendar.getInstance()
                    if (cal.before(today)) {
                        cal.add(Calendar.DAY_OF_YEAR, 1)
                        datePickerState.selectedDateMillis = cal.timeInMillis
                    }
                },
                nextEnabled = (datePickerState.selectedDateMillis ?: 0L) <
                        Calendar.getInstance().apply {
                            set(Calendar.HOUR_OF_DAY, 0)
                            set(Calendar.MINUTE, 0)
                            set(Calendar.SECOND, 0)
                            set(Calendar.MILLISECOND, 0)
                        }.timeInMillis
            )

            DatePicker(
                state = datePickerState,
                showModeToggle = false,
                title = null,
                headline = null,
                colors = DatePickerDefaults.colors(
                    containerColor = Color.Transparent,
                    selectedDayContainerColor = MaterialTheme.colorScheme.primary,
                    todayContentColor = MaterialTheme.colorScheme.primary,
                    todayDateBorderColor = MaterialTheme.colorScheme.primary
                )
            )
        }
    }

    if (showDateRangePicker) {
        val todayCal = remember {
            Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
        }
        val yesterdayCal = remember {
            (todayCal.clone() as Calendar).apply {
                add(Calendar.DAY_OF_YEAR, -1)
            }
        }

        var startMillis by remember { mutableStateOf<Long?>(yesterdayCal.timeInMillis) }
        var endMillis by remember { mutableStateOf<Long?>(todayCal.timeInMillis) }

        val calendar = remember { Calendar.getInstance() }
        var viewMonth by remember { mutableIntStateOf(calendar[Calendar.MONTH]) }
        var viewYear by remember { mutableIntStateOf(calendar[Calendar.YEAR]) }

        UnifiedPickerContainer(
            onDismissRequest = { setShowDateRangePicker(false) },
            onConfirm = {
                if (startMillis != null && endMillis != null) {
                    viewModel.updateCustomRangeFilter(startMillis!!, endMillis!!)
                    setShowDateRangePicker(false)
                }
            },
            confirmEnabled = startMillis != null && endMillis != null
        ) {
            val startYear = startMillis?.let {
                SimpleDateFormat("yyyy", locale).format(it)
            } ?: "----"
            val startDate = startMillis?.let {
                SimpleDateFormat("MMM d", locale).format(it)
            } ?: stringResource(R.string.label_start_date)
            val endYear = endMillis?.let {
                SimpleDateFormat("yyyy", locale).format(it)
            } ?: "----"
            val endDate = endMillis?.let {
                SimpleDateFormat("MMM d", locale).format(it)
            } ?: stringResource(R.string.label_end_date)

            UnifiedPickerHeader(
                title = startDate,
                subtitle = startYear,
                title2 = endDate,
                subtitle2 = endYear,
                onPrevious = {
                    if (viewMonth == 0) {
                        viewMonth = 11
                        viewYear--
                    } else {
                        viewMonth--
                    }
                },
                onNext = {
                    if (viewMonth == 11) {
                        viewMonth = 0
                        viewYear++
                    } else {
                        viewMonth++
                    }
                }
            )

            Spacer(modifier = Modifier.height(8.dp))

            calendar[Calendar.YEAR] = viewYear
            calendar[Calendar.MONTH] = viewMonth
            Text(
                text = SimpleDateFormat("MMMM yyyy", locale).format(calendar.time),
                color = MaterialTheme.colorScheme.onSurface,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                textAlign = TextAlign.Center
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                listOf("M", "T", "W", "T", "F", "S", "S").forEach { day ->
                    Text(
                        text = day,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            calendar[Calendar.YEAR] = viewYear
            calendar[Calendar.MONTH] = viewMonth
            calendar[Calendar.DAY_OF_MONTH] = 1
            val firstDay = calendar[Calendar.DAY_OF_WEEK]
            val prefixDays = if (firstDay == Calendar.SUNDAY) 6 else firstDay - 2
            val daysInMonth = calendar.getActualMaximum(Calendar.DAY_OF_MONTH)

            calendar.add(Calendar.MONTH, -1)
            val daysInPrevMonth = calendar.getActualMaximum(Calendar.DAY_OF_MONTH)
            calendar.add(Calendar.MONTH, 1)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                for (row in 0..5) {
                    Row(modifier = Modifier.fillMaxWidth()) {
                        for (col in 0..6) {
                            val index = row * 7 + col
                            val dayNum: Int
                            val isCurrentMonth: Boolean

                            val cellCal = Calendar.getInstance().apply {
                                set(Calendar.HOUR_OF_DAY, 0)
                                set(Calendar.MINUTE, 0)
                                set(Calendar.SECOND, 0)
                                set(Calendar.MILLISECOND, 0)
                            }

                            if (index < prefixDays) {
                                dayNum = daysInPrevMonth - prefixDays + index + 1
                                isCurrentMonth = false
                                cellCal.set(
                                    if (viewMonth == 0) viewYear - 1 else viewYear,
                                    if (viewMonth == 0) 11 else viewMonth - 1,
                                    dayNum
                                )
                            } else if (index < prefixDays + daysInMonth) {
                                dayNum = index - prefixDays + 1
                                isCurrentMonth = true
                                cellCal.set(viewYear, viewMonth, dayNum)
                            } else {
                                dayNum = index - (prefixDays + daysInMonth) + 1
                                isCurrentMonth = false
                                cellCal.set(
                                    if (viewMonth == 11) viewYear + 1 else viewYear,
                                    if (viewMonth == 11) 0 else viewMonth + 1,
                                    dayNum
                                )
                            }

                            val cellMillis = cellCal.timeInMillis
                            val isFuture = cellMillis > todayCal.timeInMillis

                            fun isSameDay(m1: Long, m2: Long): Boolean {
                                val c1 = Calendar.getInstance().apply { timeInMillis = m1 }
                                val c2 = Calendar.getInstance().apply { timeInMillis = m2 }
                                return (c1[Calendar.YEAR] == c2[Calendar.YEAR]) &&
                                        (c1[Calendar.DAY_OF_YEAR] == c2[Calendar.DAY_OF_YEAR])
                            }

                            val isStart = startMillis != null && isSameDay(cellMillis, startMillis!!)
                            val isEnd = endMillis != null && isSameDay(cellMillis, endMillis!!)
                            val isBetween = startMillis != null &&
                                    endMillis != null &&
                                    cellMillis > startMillis!! &&
                                    cellMillis < endMillis!!

                            key(index) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .aspectRatio(1f)
                                        .padding(2.dp)
                                        .background(
                                            color = when {
                                                isStart || isEnd -> MaterialTheme.colorScheme.primary
                                                isBetween -> MaterialTheme.colorScheme.primaryContainer
                                                else -> Color.Transparent
                                            },
                                            shape = CircleShape
                                        )
                                        .clip(CircleShape)
                                        .bounceClick(enabled = !isFuture) {
                                            if (startMillis == null || (startMillis != null && endMillis != null)) {
                                                startMillis = cellMillis
                                                endMillis = null
                                            } else if (cellMillis >= startMillis!!) {
                                                endMillis = cellMillis
                                            } else {
                                                startMillis = cellMillis
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = dayNum.toString(),
                                        color = when {
                                            isStart || isEnd -> MaterialTheme.colorScheme.onPrimary
                                            isBetween -> MaterialTheme.colorScheme.onPrimaryContainer
                                            isFuture -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.2f)
                                            isCurrentMonth -> MaterialTheme.colorScheme.onSurface
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                        },
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showMonthPicker) {
        var pickerYear by remember {
            mutableIntStateOf(currentViewDate[Calendar.YEAR])
        }
        val currentYear = Calendar.getInstance()[Calendar.YEAR]
        val currentMonth = Calendar.getInstance()[Calendar.MONTH]

        UnifiedPickerContainer(
            onDismissRequest = { setShowMonthPicker(false) },
            onConfirm = { setShowMonthPicker(false) }
        ) {
            UnifiedPickerHeader(
                title = stringResource(R.string.title_select_month),
                subtitle = pickerYear.toString(),
                onPrevious = { pickerYear -= 1 },
                onNext = { if (pickerYear < currentYear) pickerYear += 1 },
                nextEnabled = pickerYear < currentYear
            )

            Spacer(modifier = Modifier.height(16.dp))

            val months = listOf(
                "Jan", "Feb", "Mar", "Apr",
                "May", "Jun", "Jul", "Aug",
                "Sep", "Oct", "Nov", "Dec"
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                for (row in 0..3) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly
                    ) {
                        for (col in 0..2) {
                            val monthIndex = row * 3 + col
                            val isFuture = pickerYear == currentYear && monthIndex > currentMonth
                            val isSelected =
                                (pickerYear == currentViewDate[Calendar.YEAR]) &&
                                        (monthIndex == currentViewDate[Calendar.MONTH])

                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(4.dp)
                                    .bounceClick(enabled = !isFuture) {
                                        val newCal = Calendar.getInstance()
                                        newCal[Calendar.YEAR] = pickerYear
                                        newCal[Calendar.MONTH] = monthIndex
                                        newCal[Calendar.DAY_OF_MONTH] = 1
                                        viewModel.updateMonthFilter(pickerYear, monthIndex)
                                        setShowMonthPicker(false)
                                    },
                                shape = RoundedCornerShape(16.dp),
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    Color.Transparent
                                }
                            ) {
                                Box(
                                    modifier = Modifier.padding(vertical = 12.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = months[monthIndex],
                                        color = if (isFuture) {
                                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                                        } else if (isSelected) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }

    // Period + network chips are permanent residents of the Total Usage card,
    // exactly like the Home graph card: the very same GraphFilterChip control,
    // each sized to its own longest option, pushed to opposite edges, with the
    // date navigation directly below.
    val summaryHeader: @Composable () -> Unit = {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            GraphFilterChip(
                selectedText = timeFilter,
                options = timeOptions,
                contentDescription = stringResource(R.string.cd_usage_time_filter)
            ) { filter ->
                val storeValue = when (filter) {
                    monthFilterLabel -> "month"
                    customFilterLabel -> "custom"
                    else -> "day"
                }
                viewModel.setTimeFilter(storeValue)
                if (filter != customFilterLabel) {
                    if (filter == monthFilterLabel) {
                        viewModel.updateToThisMonth()
                    } else {
                        viewModel.loadAppUsageForDate(System.currentTimeMillis())
                    }
                } else {
                    setShowDateRangePicker(true)
                }
            }

            Spacer(modifier = Modifier.width(ChipMetrics.gap))

            GraphFilterChip(
                selectedText = networkFilter,
                options = networkOptions,
                contentDescription = stringResource(R.string.cd_usage_network_filter)
            ) { filter ->
                val storeValue = when (filter) {
                    mobileOnlyFilterLabel -> "mobile"
                    wifiOnlyFilterLabel -> "wifi"
                    else -> "all"
                }
                viewModel.setNetworkFilter(storeValue)
            }
        }

        Spacer(modifier = Modifier.height(DateNavMetrics.marginTop))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DateNavMetrics.gap)
        ) {
            if (timeFilter != customFilterLabel) {
                IconButton(
                    onClick = { viewModel.moveDate(backwards = true) },
                    modifier = Modifier.size(DateNavMetrics.arrowSize)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronLeft,
                        contentDescription = stringResource(R.string.cd_prev_date),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(DateNavMetrics.arrowGlyph)
                    )
                }
            } else {
                Spacer(modifier = Modifier.size(DateNavMetrics.arrowSize))
            }

            val displayedDateText = viewModel.selectedDateString.ifBlank {
                if (timeFilter == monthFilterLabel) {
                    val now = Calendar.getInstance()
                    if (
                        (currentViewDate[Calendar.YEAR] == now[Calendar.YEAR]) &&
                        (currentViewDate[Calendar.MONTH] == now[Calendar.MONTH])
                    ) {
                        stringResource(R.string.label_this_month)
                    } else {
                        SimpleDateFormat("MMMM yyyy", locale).format(currentViewDate.time)
                    }
                } else {
                    stringResource(R.string.label_today)
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = displayedDateText,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = DateNavMetrics.labelFontSize,
                        lineHeight = DateNavMetrics.labelFontSize,
                        letterSpacing = DateNavMetrics.labelLetterSpacing
                    ),
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.bounceClick {
                        when (timeFilter) {
                            monthFilterLabel -> setShowMonthPicker(true)
                            customFilterLabel -> setShowDateRangePicker(true)
                            else -> setShowDatePicker(true)
                        }
                    }
                )
            }

            if (timeFilter != customFilterLabel) {
                val now = Calendar.getInstance()
                val isForwardDisabled = if (timeFilter == monthFilterLabel) {
                    (currentViewDate[Calendar.YEAR] >= now[Calendar.YEAR]) &&
                            (currentViewDate[Calendar.MONTH] >= now[Calendar.MONTH])
                } else {
                    (currentViewDate[Calendar.YEAR] >= now[Calendar.YEAR]) &&
                            (currentViewDate[Calendar.DAY_OF_YEAR] >= now[Calendar.DAY_OF_YEAR])
                }

                IconButton(
                    onClick = { viewModel.moveDate(backwards = false) },
                    enabled = !isForwardDisabled,
                    modifier = Modifier.size(DateNavMetrics.arrowSize)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = stringResource(R.string.cd_next_date),
                        tint = if (isForwardDisabled) {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(DateNavMetrics.arrowGlyph)
                    )
                }
            } else {
                Spacer(modifier = Modifier.size(DateNavMetrics.arrowSize))
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        PullToRefreshBox(
            isRefreshing = viewModel.isRefreshing,
            onRefresh = { viewModel.refreshData() },
            modifier = Modifier.fillMaxSize(),
            state = pullRefreshState,
            indicator = {
                val indicatorSize = 40.dp
                val restingDistance = 1.dp

                val totalTravel = restingDistance + indicatorSize

                val pullFraction = pullRefreshState.distanceFraction
                val isActivelyPulling = pullFraction > 0f

                val rawOffset = -indicatorSize + (totalTravel * pullFraction)
                val cappedOffset = rawOffset.coerceAtMost(restingDistance)

                val animatedOffset by animateDpAsState(
                    targetValue = when {
                        viewModel.isRefreshing -> restingDistance
                        isActivelyPulling -> cappedOffset
                        else -> -indicatorSize - 20.dp
                    },
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    label = "indicator_offset"
                )

                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .size(indicatorSize)
                        .graphicsLayer {
                            translationY = animatedOffset.toPx()
                            alpha = if (viewModel.isRefreshing) 1f else (pullFraction * 2f).coerceIn(0f, 1f)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Crossfade(
                        targetState = viewModel.isRefreshing,
                        animationSpec = tween(durationMillis = 200),
                        label = "indicator_content"
                    ) { isRefreshing ->
                        if (isRefreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                color = MaterialTheme.colorScheme.primary,
                                strokeWidth = 2.dp
                            )
                        } else {
                            val rotation = (pullFraction * 180f).coerceIn(0f, 180f)
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = stringResource(R.string.cd_pull_to_refresh),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .size(26.dp)
                                    .graphicsLayer { rotationZ = rotation }
                            )
                        }
                    }
                }
            }
        ) {
            AnimatedContent(
                targetState = Triple(currentViewDate.timeInMillis, savedTimeFilter, savedNetworkFilter),
                transitionSpec = {
                    val initialTime = initialState.first
                    val initialTimeFilter = initialState.second
                    val initialNetworkFilter = initialState.third

                    val targetTime = targetState.first
                    val targetTimeFilter = targetState.second
                    val targetNetworkFilter = targetState.third

                    if (initialTimeFilter == targetTimeFilter && initialNetworkFilter == targetNetworkFilter) {
                        // Date changed (Chevron click or date picker select)
                        if (targetTime > initialTime) {
                            // Forward in time: slide in from right, slide out to left
                            (slideInHorizontally(animationSpec = tween(250)) { width -> width } + fadeIn(animationSpec = tween(150)))
                                .togetherWith(slideOutHorizontally(animationSpec = tween(250)) { width -> -width } + fadeOut(animationSpec = tween(100)))
                        } else {
                            // Backward in time: slide in from left, slide out to right
                            (slideInHorizontally(animationSpec = tween(250)) { width -> -width } + fadeIn(animationSpec = tween(150)))
                                .togetherWith(slideOutHorizontally(animationSpec = tween(250)) { width -> width } + fadeOut(animationSpec = tween(100)))
                        }
                    } else {
                        // Filter type or network type changed: fade + scale
                        (fadeIn(animationSpec = tween(200)) + scaleIn(initialScale = 0.98f))
                            .togetherWith(fadeOut(animationSpec = tween(150)))
                    }
                },
                label = "AppUsageContentTransition",
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
            ) { targetStateTriple ->
                key(targetStateTriple) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        state = listState,
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item {
                            val displayGlobalDown = when (targetStateTriple.third) {
                                "mobile" -> viewModel.globalCellDown
                                "wifi" -> viewModel.globalWifiDown
                                else -> viewModel.globalCellDown + viewModel.globalWifiDown
                            }
                            val displayGlobalUp = when (targetStateTriple.third) {
                                "mobile" -> viewModel.globalCellUp
                                "wifi" -> viewModel.globalWifiUp
                                else -> viewModel.globalCellUp + viewModel.globalWifiUp
                            }
                            val displayGlobalTotal = displayGlobalDown + displayGlobalUp

                            StaggeredEntrance(index = 0) {
                                ModernUsageSummary(
                                    totalUsage = displayGlobalTotal,
                                    downUsage = displayGlobalDown,
                                    upUsage = displayGlobalUp,
                                    modifier = Modifier.padding(horizontal = 0.dp),
                                    header = summaryHeader
                                )
                            }
                        }

                        val maxUsageBytes = if (filteredAppList.isNotEmpty()) {
                            filteredAppList.maxOf {
                                when (targetStateTriple.third) {
                                    "mobile" -> it.cellUsage
                                    "wifi" -> it.wifiUsage
                                    else -> it.totalUsage
                                }
                            }.coerceAtLeast(1L)
                        } else {
                            1L
                        }

                        if (filteredAppList.isEmpty() && !viewModel.isLoading) {
                            item {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(32.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = stringResource(R.string.msg_no_usage_data),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodyLarge
                                    )
                                }
                            }
                        } else {
                            itemsIndexed(
                                items = filteredAppList,
                                key = { _, it -> it.packageName }
                            ) { index, appUsage ->
                                val displayUsage = when (targetStateTriple.third) {
                                    "mobile" -> appUsage.cellUsage
                                    "wifi" -> appUsage.wifiUsage
                                    else -> appUsage.totalUsage
                                }

                                StaggeredEntrance(index = index + 1) {
                                    AppUsageItem(
                                        appUsage = appUsage,
                                        displayUsage = displayUsage,
                                        maxUsageBytes = maxUsageBytes,
                                        onClick = {
                                            if (appUsage.isSystemGroup) {
                                                viewModel.isViewingSystemApps = true
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * "Total Usage" card.
 *
 * Every dimension comes from [UsageSummaryMetrics] so this card matches
 * `.usage-summary` in the HTML preview exactly: an 18dp body inset, a 36sp
 * total with a 17sp unit, an 8dp split bar and 27dp sub-item icons. It used to
 * use `displayMedium` (52sp) and 24dp padding, which is why the shipped app
 * looked far roomier than the preview.
 *
 * [header] carries the permanent period + network chips and the date navigation.
 */
@Composable
fun ModernUsageSummary(
    totalUsage: Long,
    downUsage: Long,
    upUsage: Long,
    modifier: Modifier = Modifier,
    header: (@Composable () -> Unit)? = null,
) {
    val downloadColor = MaterialTheme.colorScheme.primary
    val uploadColor = MaterialTheme.colorScheme.tertiary

    val totalParts = formatUsage(totalUsage).split(" ")
    val downRatio = if (totalUsage > 0) downUsage.toFloat() / totalUsage.toFloat() else 0.5f

    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(UsageSummaryMetrics.cardCorner),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
        )
    ) {
        if (header != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = UsageSummaryMetrics.headPaddingH,
                        end = UsageSummaryMetrics.headPaddingH,
                        top = UsageSummaryMetrics.headPaddingTop,
                        bottom = UsageSummaryMetrics.headPaddingBottom
                    )
            ) {
                header()
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(
                    start = UsageSummaryMetrics.bodyPaddingH,
                    end = UsageSummaryMetrics.bodyPaddingH,
                    top = if (header != null) UsageSummaryMetrics.bodyPaddingTop
                    else UsageSummaryMetrics.bodyPaddingH,
                    bottom = UsageSummaryMetrics.bodyPaddingBottom
                ),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = stringResource(R.string.label_total_usage).uppercase(),
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = UsageSummaryMetrics.labelFontSize,
                    lineHeight = UsageSummaryMetrics.labelFontSize,
                    letterSpacing = UsageSummaryMetrics.labelLetterSpacing,
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                    lineHeightStyle = LineHeightStyle(
                        alignment = LineHeightStyle.Alignment.Center,
                        trim = LineHeightStyle.Trim.Both
                    )
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                fontWeight = FontWeight.Black
            )

            Spacer(modifier = Modifier.height(UsageSummaryMetrics.totalMarginTop))

            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = totalParts[0],
                    style = MaterialTheme.typography.displayMedium.copy(
                        fontSize = UsageSummaryMetrics.totalFontSize,
                        lineHeight = UsageSummaryMetrics.totalLineHeight,
                        letterSpacing = UsageSummaryMetrics.totalLetterSpacing,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                        lineHeightStyle = LineHeightStyle(
                            alignment = LineHeightStyle.Alignment.Center,
                            trim = LineHeightStyle.Trim.Both
                        )
                    ),
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
                Spacer(modifier = Modifier.width(UsageSummaryMetrics.totalGap))
                Text(
                    text = totalParts.getOrNull(1) ?: "",
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontSize = UsageSummaryMetrics.unitFontSize,
                        lineHeight = UsageSummaryMetrics.unitFontSize,
                        platformStyle = PlatformTextStyle(includeFontPadding = false),
                        lineHeightStyle = LineHeightStyle(
                            alignment = LineHeightStyle.Alignment.Center,
                            trim = LineHeightStyle.Trim.Both
                        )
                    ),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.padding(bottom = UsageSummaryMetrics.unitPaddingBottom)
                )
            }

            Spacer(modifier = Modifier.height(UsageSummaryMetrics.barMarginTop))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(UsageSummaryMetrics.barHeight)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Row(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .weight(downRatio.coerceAtLeast(0.01f))
                            .background(downloadColor)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .weight((1f - downRatio).coerceAtLeast(0.01f))
                            .background(uploadColor)
                    )
                }
            }

            Spacer(modifier = Modifier.height(UsageSummaryMetrics.subRowMarginTop))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ModernUsageSubItem(
                    label = stringResource(R.string.label_download),
                    value = formatUsage(downUsage),
                    icon = AppIcons.Download,
                    color = downloadColor
                )

                Box(
                    modifier = Modifier
                        .height(UsageSummaryMetrics.dividerHeight)
                        .width(1.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                )

                ModernUsageSubItem(
                    label = stringResource(R.string.label_upload),
                    value = formatUsage(upUsage),
                    icon = AppIcons.Upload,
                    color = uploadColor
                )
            }
        }
    }
}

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
                .size(UsageSummaryMetrics.subIconSize)
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(UsageSummaryMetrics.subIconGlyph)
            )
        }
        Spacer(modifier = Modifier.width(UsageSummaryMetrics.subGap))

        Column {
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = UsageSummaryMetrics.subLabelFontSize,
                    lineHeight = UsageSummaryMetrics.subLabelFontSize,
                    letterSpacing = UsageSummaryMetrics.subLabelLetterSpacing
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.62f),
                fontWeight = FontWeight.Black,
                maxLines = 1
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = UsageSummaryMetrics.subValueFontSize,
                    lineHeight = UsageSummaryMetrics.subValueFontSize
                ),
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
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
    var expanded by remember { mutableStateOf(false) }
    val progress = if (maxUsageBytes > 0) (displayUsage.toFloat() / maxUsageBytes.toFloat()).coerceIn(0f, 1f) else 0f

    Card(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize()
            .bounceClick {
                if (appUsage.isSystemGroup) onClick()
                else expanded = !expanded
            },
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
        )
    ) {
        Column(modifier = Modifier
            .fillMaxWidth()
            .padding(9.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (appUsage.iconBitmap != null) {
                    Image(bitmap = appUsage.iconBitmap, contentDescription = null, modifier = Modifier.size(34.dp))
                } else {
                    val fallbackIcon = when {
                        appUsage.packageName.startsWith("removed") -> Icons.Default.Delete
                        appUsage.packageName.startsWith("tethering") -> Icons.Default.Router
                        else -> Icons.Default.Android
                    }
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = fallbackIcon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(9.dp))
                
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = appUsage.appName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    
                    Spacer(modifier = Modifier.height(3.dp))

                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.85f)
                            .height(5.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.1f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(progress)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                }
                
                Spacer(modifier = Modifier.width(8.dp))

                Text(
                    text = formatUsage(displayUsage),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AnimatedVisibility(
                visible = expanded && !appUsage.isSystemGroup,
                enter = fadeIn(premiumSpring()) + expandVertically(premiumSpring()),
                exit = fadeOut(premiumSpring()) + shrinkVertically(premiumSpring())
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Spacer(modifier = Modifier.height(11.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.2f))
                    Spacer(modifier = Modifier.height(11.dp))

                    val downloadColor = MaterialTheme.colorScheme.primary
                    val uploadColor = MaterialTheme.colorScheme.tertiary
                    val wifiColor = MaterialTheme.colorScheme.secondary

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Column(horizontalAlignment = Alignment.Start) {
                                ModernUsageSubItem(
                                    label = stringResource(R.string.label_download),
                                    value = formatUsage(appUsage.downUsage),
                                    icon = AppIcons.Download,
                                    color = downloadColor
                                )
                                Spacer(modifier = Modifier.height(13.dp))
                                ModernUsageSubItem(
                                    label = stringResource(R.string.label_wifi_usage),
                                    value = formatUsage(appUsage.wifiUsage),
                                    icon = AppIcons.Wifi,
                                    color = wifiColor
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .height(64.dp)
                                .width(1.dp)
                                .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        )

                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Column(horizontalAlignment = Alignment.Start) {
                                ModernUsageSubItem(
                                    label = stringResource(R.string.label_upload),
                                    value = formatUsage(appUsage.upUsage),
                                    icon = AppIcons.Upload,
                                    color = uploadColor
                                )
                                Spacer(modifier = Modifier.height(13.dp))
                                ModernUsageSubItem(
                                    label = stringResource(R.string.label_mobile_usage),
                                    value = formatUsage(appUsage.cellUsage),
                                    icon = AppIcons.Mobile,
                                    color = uploadColor
                                )
                            }
                        }
                    }
                    
                    Spacer(modifier = Modifier.height(8.dp))
                    
                    Spacer(modifier = Modifier.height(4.dp))
                }
            }
        }
    }
}





