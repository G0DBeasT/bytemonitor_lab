// Theme appearance bottom sheets:
// - ThemeModeDialog: System / Light / Dark mode selection
// - ThemeDialog: Unified grid of all app themes (Default, Dynamic, and curated Light+Dark themes)
package com.godbeast.datamonitor.ui.dialogs

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.ui.theme.AppTheme
import com.godbeast.datamonitor.ui.theme.ByteMonitorTheme
import com.godbeast.datamonitor.ui.theme.LocalIsDarkTheme
import com.godbeast.datamonitor.ui.theme.LocalThemeTransition
import com.godbeast.datamonitor.ui.theme.ThemeMode
import com.godbeast.datamonitor.ui.theme.ThemePreviews
import com.godbeast.datamonitor.ui.theme.bounceClick
import com.godbeast.datamonitor.ui.theme.previewSwatches

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemeModeDialog(
    currentMode: String,
    onDismiss: () -> Unit,
    onSelectMode: (String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val themeTransition = LocalThemeTransition.current
    val isDark = LocalIsDarkTheme.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = {
            BottomSheetDefaults.DragHandle(
                width = 40.dp,
                height = 4.dp,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
            )
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        properties = ModalBottomSheetProperties(
            shouldDismissOnBackPress = true,
            isAppearanceLightStatusBars = !isDark,
            isAppearanceLightNavigationBars = !isDark
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.dialog_select_mode_title),
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.2).sp
                ),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
            )

            Spacer(modifier = Modifier.height(4.dp))

            ThemeModeRadioRow(
                title = stringResource(R.string.theme_system),
                selected = currentMode.equals(ThemeMode.SYSTEM, ignoreCase = true),
                onClick = { origin ->
                    if (!currentMode.equals(ThemeMode.SYSTEM, ignoreCase = true)) {
                        themeTransition.startTransition(origin = origin) {
                            onSelectMode(ThemeMode.SYSTEM)
                        }
                    } else {
                        onSelectMode(ThemeMode.SYSTEM)
                    }
                }
            )
            ThemeModeRadioRow(
                title = stringResource(R.string.theme_light),
                selected = currentMode.equals(ThemeMode.LIGHT, ignoreCase = true),
                onClick = { origin ->
                    if (!currentMode.equals(ThemeMode.LIGHT, ignoreCase = true)) {
                        themeTransition.startTransition(origin = origin) {
                            onSelectMode(ThemeMode.LIGHT)
                        }
                    } else {
                        onSelectMode(ThemeMode.LIGHT)
                    }
                }
            )
            ThemeModeRadioRow(
                title = stringResource(R.string.theme_dark),
                selected = currentMode.equals(ThemeMode.DARK, ignoreCase = true),
                onClick = { origin ->
                    if (!currentMode.equals(ThemeMode.DARK, ignoreCase = true)) {
                        themeTransition.startTransition(origin = origin) {
                            onSelectMode(ThemeMode.DARK)
                        }
                    } else {
                        onSelectMode(ThemeMode.DARK)
                    }
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemeDialog(
    currentAppTheme: String,
    onDismiss: () -> Unit,
    onSelectAppTheme: (String) -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val themeTransition = LocalThemeTransition.current
    val isDark = LocalIsDarkTheme.current

    val availableThemes = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            AppTheme.entries
        } else {
            AppTheme.entries.filterNot { it == AppTheme.DYNAMIC }
        }
    }

    val dynamicSwatches = remember(isDark, context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val scheme = if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            listOf(scheme.background, scheme.surfaceContainer, scheme.primary, scheme.secondary)
        } else {
            AppTheme.DEFAULT.previewSwatches(isDark = isDark)
        }
    }

    val selectedIndex = remember(availableThemes, currentAppTheme) {
        availableThemes.indexOfFirst { it.key.equals(currentAppTheme, ignoreCase = true) }.coerceAtLeast(0)
    }
    val gridState = rememberLazyGridState(initialFirstVisibleItemIndex = selectedIndex)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = {
            BottomSheetDefaults.DragHandle(
                width = 40.dp,
                height = 4.dp,
                shape = CircleShape,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
            )
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        properties = ModalBottomSheetProperties(
            shouldDismissOnBackPress = true,
            isAppearanceLightStatusBars = !isDark,
            isAppearanceLightNavigationBars = !isDark
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
        ) {
            Text(
                text = stringResource(R.string.dialog_select_theme_title),
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.2).sp
                ),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
            )

            Spacer(modifier = Modifier.height(12.dp))

            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                state = gridState,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
            ) {
                items(availableThemes, key = { it.key }) { theme ->
                    val swatches = remember(theme, isDark, dynamicSwatches) {
                        if (theme == AppTheme.DYNAMIC) {
                            dynamicSwatches
                        } else {
                            theme.previewSwatches(isDark = isDark)
                        }
                    }
                    PaletteSwatchCard(
                        name = theme.displayName,
                        swatches = swatches,
                        selected = currentAppTheme.equals(theme.key, ignoreCase = true),
                        onClick = { origin ->
                            if (!currentAppTheme.equals(theme.key, ignoreCase = true)) {
                                themeTransition.startTransition(origin = origin) {
                                    onSelectAppTheme(theme.key)
                                }
                            } else {
                                onSelectAppTheme(theme.key)
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun ThemeModeRadioRow(
    title: String,
    selected: Boolean,
    onClick: (Offset) -> Unit,
) {
    var itemCenter by remember { mutableStateOf(Offset.Zero) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { coordinates ->
                itemCenter = coordinates.boundsInRoot().center
            }
            .bounceClick { onClick(itemCenter) },
        shape = RoundedCornerShape(20.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        },
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                color = if (selected) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.weight(1f)
            )

            RadioButton(
                selected = selected,
                onClick = null,
                colors = RadioButtonDefaults.colors(
                    selectedColor = MaterialTheme.colorScheme.primary
                )
            )
        }
    }
}

@Composable
private fun PaletteSwatchCard(
    name: String,
    swatches: List<Color>,
    selected: Boolean,
    onClick: (Offset) -> Unit,
) {
    var cardCenter by remember { mutableStateOf(Offset.Zero) }
    val bgSwatch = swatches.getOrElse(0) { MaterialTheme.colorScheme.background }
    val surfaceSwatch = swatches.getOrElse(1) { MaterialTheme.colorScheme.surfaceContainer }
    val accent1 = swatches.getOrElse(2) { MaterialTheme.colorScheme.primary }
    val accent2 = swatches.getOrElse(3) { MaterialTheme.colorScheme.secondary }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { cardCenter = it.boundsInRoot().center }
            .bounceClick { onClick(cardCenter) },
        shape = RoundedCornerShape(18.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
            }
        )
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(bgSwatch)
                    .border(
                        width = 1.dp,
                        color = accent1.copy(alpha = 0.25f),
                        shape = RoundedCornerShape(12.dp)
                    )
                    .padding(6.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(18.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(accent1)
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(12.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(accent2)
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(22.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(accent1.copy(alpha = 0.75f))
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(12.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(surfaceSwatch)
                    )
                }

                if (selected) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = name,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) {
                    MaterialTheme.colorScheme.onSecondaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@ThemePreviews
@Composable
private fun ThemeSelectorRowPreview() {
    ByteMonitorTheme(themeMode = ThemeMode.SYSTEM) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ThemeModeRadioRow(
                title = "System",
                selected = true,
                onClick = {},
            )
            ThemeModeRadioRow(
                title = "Light",
                selected = false,
                onClick = {},
            )
            ThemeModeRadioRow(
                title = "Dark",
                selected = false,
                onClick = {},
            )
        }
    }
}
