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
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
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
    currentAppTheme: String = AppTheme.DEFAULT.key,
    onDismiss: () -> Unit,
    onSelectMode: (String) -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val activeTheme = remember(currentAppTheme) { AppTheme.fromKey(currentAppTheme) }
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
                .padding(bottom = 20.dp)
        ) {
            Text(
                text = stringResource(R.string.dialog_select_mode_title),
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = (-0.2).sp
                ),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
            )

            Spacer(modifier = Modifier.height(12.dp))

            ThemeModeRow(currentMode, activeTheme, onSelectMode)
        }
    }
}

@Composable
private fun ThemeModeRow(
    currentMode: String,
    theme: AppTheme,
    onSelectMode: (String) -> Unit,
) {
    val themeTransition = LocalThemeTransition.current
    val light = rememberPreviewSwatches(theme, isDark = false)
    val dark = rememberPreviewSwatches(theme, isDark = true)
    val selectedMode = ThemeMode.normalize(currentMode)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectableGroup()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        for (mode in remember { ThemeMode.availableModes() }) {
            val label = when (mode) {
                ThemeMode.LIGHT -> R.string.theme_light
                ThemeMode.DARK -> R.string.theme_dark
                else -> R.string.theme_system
            }
            val isSelected = mode == selectedMode
            PaletteSwatchCard(
                name = stringResource(label),
                swatches = if (mode == ThemeMode.DARK) dark else light,
                darkHalfSwatches = if (mode == ThemeMode.SYSTEM) dark else null,
                selected = isSelected,
                modifier = Modifier.weight(1f).semantics {
                    role = Role.RadioButton
                    selected = isSelected
                },
                onClick = { origin ->
                    if (isSelected) {
                        onSelectMode(mode)
                    } else {
                        themeTransition.startTransition(origin = origin) { onSelectMode(mode) }
                    }
                },
            )
        }
    }
}

@Composable
private fun rememberPreviewSwatches(theme: AppTheme, isDark: Boolean): List<Color> {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    return remember(theme, isDark, context, configuration) {
        when {
            theme != AppTheme.DYNAMIC -> theme.previewSwatches(isDark)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                val scheme = if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
                listOf(scheme.background, scheme.surfaceContainer, scheme.primary, scheme.secondary)
            }
            else -> AppTheme.DEFAULT.previewSwatches(isDark)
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
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val themeTransition = LocalThemeTransition.current
    val isDark = LocalIsDarkTheme.current

    val availableThemes = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            AppTheme.entries
        } else {
            AppTheme.entries.filterNot { it == AppTheme.DYNAMIC }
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
                    PaletteSwatchCard(
                        name = theme.displayName,
                        swatches = rememberPreviewSwatches(theme, isDark),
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
private fun PaletteSwatchCard(
    name: String,
    swatches: List<Color>,
    selected: Boolean,
    onClick: (Offset) -> Unit,
    modifier: Modifier = Modifier,
    darkHalfSwatches: List<Color>? = null,
) {
    var cardCenter by remember { mutableStateOf(Offset.Zero) }
    val borderAccent = if (darkHalfSwatches == null) {
        swatches.getOrElse(2) { MaterialTheme.colorScheme.primary }
    } else {
        MaterialTheme.colorScheme.primary
    }

    Surface(
        modifier = modifier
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
                    .border(
                        width = 1.dp,
                        color = borderAccent.copy(alpha = 0.25f),
                        shape = RoundedCornerShape(12.dp)
                    )
            ) {
                MiniPalettePreview(swatches)
                if (darkHalfSwatches != null) {
                    // Clip a full-size preview so the bars line up across the System split.
                    MiniPalettePreview(
                        swatches = darkHalfSwatches,
                        modifier = Modifier.drawWithContent {
                            clipRect(left = size.width / 2f) {
                                this@drawWithContent.drawContent()
                            }
                        },
                    )
                    Box(
                        Modifier.align(Alignment.Center)
                            .width(1.dp)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                    )
                }

                if (selected) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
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

@Composable
private fun MiniPalettePreview(swatches: List<Color>, modifier: Modifier = Modifier) {
    val bgSwatch = swatches.getOrElse(0) { MaterialTheme.colorScheme.background }
    val surfaceSwatch = swatches.getOrElse(1) { MaterialTheme.colorScheme.surfaceContainer }
    val accent1 = swatches.getOrElse(2) { MaterialTheme.colorScheme.primary }
    val accent2 = swatches.getOrElse(3) { MaterialTheme.colorScheme.secondary }

    Column(
        modifier = modifier.fillMaxSize().background(bgSwatch).padding(6.dp),
        verticalArrangement = Arrangement.SpaceBetween,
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
}

@ThemePreviews
@Composable
private fun ThemeSelectorRowPreview() {
    ByteMonitorTheme(themeMode = ThemeMode.SYSTEM) {
        ThemeModeRow(currentMode = ThemeMode.SYSTEM, theme = AppTheme.CRIMSON, onSelectMode = {})
    }
}
