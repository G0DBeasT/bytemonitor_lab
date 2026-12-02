package com.godbeast.datamonitor.ui.screens

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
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
import com.godbeast.datamonitor.ui.components.CircularUsageWidgetPreview
import com.godbeast.datamonitor.ui.components.DayGraphWidgetPreview
import com.godbeast.datamonitor.ui.components.MonthHeatmapWidgetPreview
import com.godbeast.datamonitor.ui.theme.AppTheme
import com.godbeast.datamonitor.ui.theme.StaggeredEntrance
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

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

    val savedOpacity by repository.widgetBackgroundOpacity.collectAsState(initial = 100)
    val appTheme by repository.appTheme.collectAsState(initial = AppTheme.DEFAULT.key)
    val usePrimaryAccent = AppTheme.fromKey(appTheme) == AppTheme.DYNAMIC &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    var sliderOpacity by remember(savedOpacity) { mutableFloatStateOf(savedOpacity.toFloat()) }
    val snappedOpacityPercent = snapToNearestFive(sliderOpacity)
    val liveOpacityFraction = (snappedOpacityPercent / 100f).coerceIn(0f, 1f)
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
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. Background Opacity Slider (Top of screen, dot-free smooth glide)
            StaggeredEntrance(index = 0) {
                WidgetOpacitySliderCard(
                    rawOpacity = sliderOpacity,
                    snappedPercent = snappedOpacityPercent,
                    onOpacityChange = { sliderOpacity = it },
                    onOpacityChangeFinished = {
                        val finalPercent = snapToNearestFive(sliderOpacity)
                        sliderOpacity = finalPercent.toFloat()
                        if (finalPercent != savedOpacity) {
                            scope.launch {
                                repository.setWidgetBackgroundOpacity(finalPercent)
                            }
                        }
                    },
                )
            }

            // 2. Available Widgets Section Header
            StaggeredEntrance(index = 1) {
                Column(
                    modifier = Modifier.padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = stringResource(R.string.label_available_widgets),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        letterSpacing = 1.sp,
                    )
                    Text(
                        text = stringResource(R.string.desc_widget_preview_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // 3. Daily Usage Widget Preview
            StaggeredEntrance(index = 2) {
                WidgetPreviewCard(
                    title = stringResource(R.string.title_daily_usage_widget),
                    sizeInfo = stringResource(R.string.desc_daily_usage_widget_size),
                    showTransparencyBackdrop = showTransparencyBackdrop,
                    onAddClick = { pinWidget(context, DailyUsageWidget::class.java) }
                ) {
                    DayGraphWidgetPreview(
                        backgroundOpacity = liveOpacityFraction,
                        usePrimaryAccent = usePrimaryAccent,
                    )
                }
            }

            // 4. Monthly Usage Widget Preview
            StaggeredEntrance(index = 3) {
                WidgetPreviewCard(
                    title = stringResource(R.string.title_monthly_usage_widget),
                    sizeInfo = stringResource(R.string.desc_monthly_usage_widget_size),
                    showTransparencyBackdrop = showTransparencyBackdrop,
                    onAddClick = { pinWidget(context, MonthlyUsageWidget::class.java) }
                ) {
                    MonthHeatmapWidgetPreview(
                        backgroundOpacity = liveOpacityFraction,
                        usePrimaryAccent = usePrimaryAccent,
                    )
                }
            }

            // 5. Usage Ring Widget Preview (3x2)
            StaggeredEntrance(index = 4) {
                WidgetPreviewCard(
                    title = stringResource(R.string.title_circular_usage_widget),
                    sizeInfo = stringResource(R.string.desc_circular_usage_widget_size),
                    showTransparencyBackdrop = showTransparencyBackdrop,
                    onAddClick = { pinWidget(context, CircularUsageWidget::class.java) }
                ) {
                    CircularUsageWidgetPreview(
                        backgroundOpacity = liveOpacityFraction,
                        usePrimaryAccent = usePrimaryAccent,
                    )
                }
            }
        }
    }
}

private fun snapToNearestFive(raw: Float): Int {
    return ((raw / 5f).roundToInt() * 5).coerceIn(0, 100)
}

@Composable
private fun WidgetOpacitySliderCard(
    rawOpacity: Float,
    snappedPercent: Int,
    onOpacityChange: (Float) -> Unit,
    onOpacityChangeFinished: () -> Unit,
) {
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
                        text = "$snappedPercent%",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Smooth continuous slider with zero tick dots; snaps to nearest 5% on release
            Slider(
                value = rawOpacity.coerceIn(0f, 100f),
                onValueChange = onOpacityChange,
                onValueChangeFinished = onOpacityChangeFinished,
                valueRange = 0f..100f,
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
