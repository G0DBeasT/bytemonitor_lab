package com.godbeast.datamonitor.ui.screens

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.activity.compose.BackHandler
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.UserPreferencesRepository
import com.godbeast.datamonitor.receiver.BaseUsageWidgetProvider
import com.godbeast.datamonitor.receiver.CircularUsageWidget
import com.godbeast.datamonitor.receiver.DailyUsageWidget
import com.godbeast.datamonitor.receiver.MonthlyUsageWidget
import kotlinx.coroutines.launch
import androidx.compose.material.icons.rounded.Update
import com.godbeast.datamonitor.ui.components.CircularUsageWidgetPreview
import com.godbeast.datamonitor.ui.components.SettingsItem
import com.godbeast.datamonitor.ui.components.DayGraphWidgetPreview
import com.godbeast.datamonitor.ui.components.MonthHeatmapWidgetPreview
import com.godbeast.datamonitor.ui.theme.LocalIsDarkTheme
import com.godbeast.datamonitor.ui.theme.bounceClick
import com.godbeast.datamonitor.ui.theme.StaggeredEntrance

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WidgetsScreen(
    context: Context,
    repository: UserPreferencesRepository,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    val widgetUpdateInterval by repository.widgetUpdateInterval.collectAsState(initial = 30)
    val savedOpacity by repository.widgetBackgroundOpacity.collectAsState(initial = 100)
    var sliderOpacity by remember(savedOpacity) { mutableFloatStateOf(savedOpacity.toFloat()) }
    val liveOpacityFraction = (sliderOpacity / 100f).coerceIn(0f, 1f)
    val showTransparencyBackdrop = liveOpacityFraction < 0.99f

    BackHandler {
        onBack()
    }

    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.title_homescreen_widgets),
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                },
                windowInsets = WindowInsets.statusBars,
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceColorAtElevation(3.dp)
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            // Widget Settings Section
            StaggeredEntrance(index = 0) {
                Text(
                    text = stringResource(R.string.label_widget_settings_caps),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    letterSpacing = 1.sp,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }

            StaggeredEntrance(index = 1) {
                var showUpdateIntervalDialog by remember { mutableStateOf(false) }
                val intervalText = getIntervalText(widgetUpdateInterval)
                SettingsItem(
                    icon = Icons.Rounded.Update,
                    title = stringResource(R.string.label_update_interval),
                    subtitle = stringResource(R.string.desc_update_interval_format, intervalText),
                    onClick = { showUpdateIntervalDialog = true }
                )

                if (showUpdateIntervalDialog) {
                    WidgetUpdateIntervalDialog(
                        currentInterval = widgetUpdateInterval,
                        onDismiss = { showUpdateIntervalDialog = false },
                        onSelect = { selectedInterval ->
                            scope.launch {
                                repository.setWidgetUpdateInterval(selectedInterval)
                            }
                        }
                    )
                }
            }

            StaggeredEntrance(index = 2) {
                WidgetOpacitySliderCard(
                    opacityPercent = sliderOpacity,
                    onOpacityChange = { sliderOpacity = it },
                    onOpacityChangeFinished = {
                        val finalPercent = sliderOpacity.toInt().coerceIn(0, 100)
                        scope.launch {
                            repository.setWidgetBackgroundOpacity(finalPercent)
                        }
                    },
                )
            }

            // Widget Previews Section
            StaggeredEntrance(index = 3) {
                Text(
                    text = stringResource(R.string.label_available_widgets),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    letterSpacing = 1.sp,
                    modifier = Modifier.padding(top = 8.dp)
                )
            }

            StaggeredEntrance(index = 4) {
                Text(
                    text = stringResource(R.string.desc_widget_preview_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 2.dp)
                )
            }

            // 1. Daily Usage Widget Preview
            StaggeredEntrance(index = 5) {
                WidgetPreviewCard(
                    title = stringResource(R.string.title_daily_usage_widget),
                    sizeInfo = stringResource(R.string.desc_daily_usage_widget_size),
                    showTransparencyBackdrop = showTransparencyBackdrop,
                    onAddClick = { pinWidget(context, DailyUsageWidget::class.java) }
                ) {
                    DayGraphWidgetPreview(backgroundOpacity = liveOpacityFraction)
                }
            }

            // 2. Monthly Usage Widget Preview
            StaggeredEntrance(index = 6) {
                WidgetPreviewCard(
                    title = stringResource(R.string.title_monthly_usage_widget),
                    sizeInfo = stringResource(R.string.desc_monthly_usage_widget_size),
                    showTransparencyBackdrop = showTransparencyBackdrop,
                    onAddClick = { pinWidget(context, MonthlyUsageWidget::class.java) }
                ) {
                    MonthHeatmapWidgetPreview(backgroundOpacity = liveOpacityFraction)
                }
            }

            // 3. Circular Usage Widget Preview (3x2)
            StaggeredEntrance(index = 7) {
                WidgetPreviewCard(
                    title = stringResource(R.string.title_circular_usage_widget),
                    sizeInfo = stringResource(R.string.desc_circular_usage_widget_size),
                    showTransparencyBackdrop = showTransparencyBackdrop,
                    onAddClick = { pinWidget(context, CircularUsageWidget::class.java) }
                ) {
                    CircularUsageWidgetPreview(backgroundOpacity = liveOpacityFraction)
                }
            }
        }
    }
}

@Composable
private fun WidgetOpacitySliderCard(
    opacityPercent: Float,
    onOpacityChange: (Float) -> Unit,
    onOpacityChangeFinished: () -> Unit,
) {
    val displayPercent = opacityPercent.toInt().coerceIn(0, 100)
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.label_widget_opacity),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.desc_widget_opacity),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        text = "$displayPercent%",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            Slider(
                value = opacityPercent.coerceIn(0f, 100f),
                onValueChange = { raw ->
                    // Snap smoothly to 5% increments (0%, 5%, 10%, ..., 100%)
                    onOpacityChange((kotlin.math.round(raw / 5f) * 5f).coerceIn(0f, 100f))
                },
                onValueChangeFinished = onOpacityChangeFinished,
                valueRange = 0f..100f,
                steps = 19,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
fun WidgetPreviewCard(
    title: String,
    sizeInfo: String,
    showTransparencyBackdrop: Boolean = false,
    onAddClick: () -> Unit,
    previewContent: @Composable () -> Unit
) {
    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = sizeInfo,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Button(
                    onClick = onAddClick,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.height(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.btn_add),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (showTransparencyBackdrop) {
                            Modifier
                                .clip(RoundedCornerShape(24.dp))
                                .background(
                                    Brush.linearGradient(
                                        colors = listOf(
                                            MaterialTheme.colorScheme.primary.copy(alpha = 0.24f),
                                            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.24f),
                                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.24f),
                                        )
                                    )
                                )
                                .padding(8.dp)
                        } else {
                            Modifier.padding(vertical = 4.dp)
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                previewContent()
            }
        }
    }
}

private fun pinWidget(context: Context, providerClass: Class<out AppWidgetProvider>) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        val appWidgetManager = context.getSystemService(AppWidgetManager::class.java)
        val myProvider = ComponentName(context, providerClass)
        if (appWidgetManager != null && appWidgetManager.isRequestPinAppWidgetSupported) {
            val successIntent = Intent(context, providerClass).apply {
                action = BaseUsageWidgetProvider.ACTION_UPDATE_WIDGET
            }
            val successCallback = PendingIntent.getBroadcast(
                context,
                providerClass.name.hashCode(),
                successIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val requested = appWidgetManager.requestPinAppWidget(myProvider, null, successCallback)
            if (requested) {
                Toast.makeText(context, context.getString(R.string.msg_widget_pin_requested), Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, context.getString(R.string.msg_widget_pin_launcher_blocked), Toast.LENGTH_LONG).show()
            }
        } else {
            Toast.makeText(context, context.getString(R.string.msg_widget_pin_failed), Toast.LENGTH_LONG).show()
        }
    } else {
        Toast.makeText(context, context.getString(R.string.msg_widget_pin_api_error), Toast.LENGTH_SHORT).show()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WidgetUpdateIntervalDialog(
    currentInterval: Int,
    onDismiss: () -> Unit,
    onSelect: (Int) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isDark = LocalIsDarkTheme.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = { BottomSheetDefaults.DragHandle() },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        properties = ModalBottomSheetProperties(
            shouldDismissOnBackPress = false,
            isAppearanceLightStatusBars = !isDark,
            isAppearanceLightNavigationBars = !isDark,
        )
    ) {
        com.godbeast.datamonitor.ui.dialogs.AnimatedDialogContent(onBack = onDismiss) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 40.dp)
            ) {
                Text(
                    text = stringResource(R.string.title_select_update_interval),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(bottom = 24.dp)
                )

                val intervalOptions = listOf(0, 15, 30, 60, 120, 360, 720, 1440)

                intervalOptions.forEach { minutes ->
                    val label = getIntervalText(minutes)
                    val isSelected = currentInterval == minutes
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .bounceClick {
                                onSelect(minutes)
                                onDismiss()
                            },
                        shape = RoundedCornerShape(20.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                        border = BorderStroke(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                color = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            RadioButton(
                                selected = isSelected,
                                onClick = null
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun getIntervalText(minutes: Int): String {
    return when (minutes) {
        0 -> stringResource(R.string.option_update_interval_manual)
        60 -> stringResource(R.string.option_update_interval_hour)
        else -> {
            if (minutes % 60 == 0) {
                stringResource(R.string.option_update_interval_hours, minutes / 60)
            } else {
                stringResource(R.string.option_update_interval_minutes, minutes)
            }
        }
    }
}
