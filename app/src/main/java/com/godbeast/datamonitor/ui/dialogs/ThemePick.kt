// Single unified expandable theme bottom sheet:
// Compact when System is selected; smoothly expands upward with spring animation
// to display a directional animated carousel of curated color palette cards
// when Light or Dark is selected.
package com.godbeast.datamonitor.ui.dialogs

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.ui.theme.DarkThemePalette
import com.godbeast.datamonitor.ui.theme.LightThemePalette
import com.godbeast.datamonitor.ui.theme.LocalIsDarkTheme
import com.godbeast.datamonitor.ui.theme.LocalThemeTransition
import com.godbeast.datamonitor.ui.theme.ThemeMode
import com.godbeast.datamonitor.ui.theme.bounceClick

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemeDialog(
    currentTheme: String,
    currentLightPalette: String,
    currentDarkPalette: String,
    onDismiss: () -> Unit,
    onSelectMode: (String) -> Unit,
    onSelectLightPalette: (String) -> Unit,
    onSelectDarkPalette: (String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val themeTransition = LocalThemeTransition.current
    val isDark = LocalIsDarkTheme.current

    val activeLightName = remember(currentLightPalette) {
        LightThemePalette.fromKey(currentLightPalette).displayName
    }
    val activeDarkName = remember(currentDarkPalette) {
        DarkThemePalette.fromKey(currentDarkPalette).displayName
    }

    val showColorPalettes = currentTheme.equals(ThemeMode.LIGHT, ignoreCase = true) ||
        currentTheme.equals(ThemeMode.DARK, ignoreCase = true)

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
                .animateContentSize(
                    animationSpec = spring<IntSize>(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                )
        ) {
            // Single, reduced-size heading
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

            Spacer(modifier = Modifier.height(14.dp))

            // Mode selector rows (System / Light / Dark)
            Column(
                modifier = Modifier.padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ThemeModeRadioRow(
                    title = stringResource(R.string.theme_system),
                    subtitle = null,
                    selected = currentTheme.equals(ThemeMode.SYSTEM, ignoreCase = true),
                    onClick = { origin ->
                        if (!currentTheme.equals(ThemeMode.SYSTEM, ignoreCase = true)) {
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
                    subtitle = activeLightName,
                    selected = currentTheme.equals(ThemeMode.LIGHT, ignoreCase = true),
                    onClick = { origin ->
                        if (!currentTheme.equals(ThemeMode.LIGHT, ignoreCase = true)) {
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
                    subtitle = activeDarkName,
                    selected = currentTheme.equals(ThemeMode.DARK, ignoreCase = true),
                    onClick = { origin ->
                        if (!currentTheme.equals(ThemeMode.DARK, ignoreCase = true)) {
                            themeTransition.startTransition(origin = origin) {
                                onSelectMode(ThemeMode.DARK)
                            }
                        } else {
                            onSelectMode(ThemeMode.DARK)
                        }
                    }
                )
            }

            // Expandable color palette section (no second heading, no second popup)
            AnimatedVisibility(
                visible = showColorPalettes,
                enter = expandVertically(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    expandFrom = Alignment.Top
                ) + fadeIn(
                    animationSpec = tween(durationMillis = 220, delayMillis = 50)
                ),
                exit = shrinkVertically(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    ),
                    shrinkTowards = Alignment.Top
                ) + fadeOut(
                    animationSpec = tween(durationMillis = 150)
                )
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                        thickness = 1.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                    )

                    // Smooth directional cross-transition when switching Light <-> Dark
                    AnimatedContent(
                        targetState = currentTheme,
                        transitionSpec = {
                            val movingToDark = targetState.equals(ThemeMode.DARK, ignoreCase = true)
                            val slideDir = if (movingToDark) 1 else -1

                            (slideInHorizontally(
                                animationSpec = tween(240, easing = FastOutSlowInEasing),
                                initialOffsetX = { fullWidth -> (fullWidth / 5) * slideDir }
                            ) + fadeIn(
                                animationSpec = tween(220, delayMillis = 40)
                            ) + scaleIn(
                                initialScale = 0.96f,
                                animationSpec = tween(240, easing = FastOutSlowInEasing)
                            )).togetherWith(
                                slideOutHorizontally(
                                    animationSpec = tween(180, easing = FastOutSlowInEasing),
                                    targetOffsetX = { fullWidth -> -(fullWidth / 5) * slideDir }
                                ) + fadeOut(
                                    animationSpec = tween(150)
                                )
                            ).using(SizeTransform(clip = false))
                        },
                        label = "ThemePaletteModeTransition"
                    ) { activeMode ->
                        val isLightMode = activeMode.equals(ThemeMode.LIGHT, ignoreCase = true)
                        val activePaletteKey = if (isLightMode) currentLightPalette else currentDarkPalette

                        // Keyed list state so switching Light <-> Dark starts cleanly at the selected card
                        val listState = key(activeMode) {
                            val selectedIndex = if (isLightMode) {
                                LightThemePalette.entries.indexOfFirst {
                                    it.key.equals(activePaletteKey, ignoreCase = true)
                                }
                            } else {
                                DarkThemePalette.entries.indexOfFirst {
                                    it.key.equals(activePaletteKey, ignoreCase = true)
                                }
                            }.coerceAtLeast(0)
                            rememberLazyListState(initialFirstVisibleItemIndex = selectedIndex)
                        }

                        LazyRow(
                            state = listState,
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (isLightMode) {
                                items(LightThemePalette.entries, key = { it.key }) { palette ->
                                    PaletteSwatchCard(
                                        name = palette.displayName,
                                        swatches = palette.previewSwatches,
                                        selected = currentLightPalette.equals(palette.key, ignoreCase = true),
                                        onClick = { origin ->
                                            themeTransition.startTransition(origin = origin) {
                                                onSelectLightPalette(palette.key)
                                            }
                                        }
                                    )
                                }
                            } else {
                                items(DarkThemePalette.entries, key = { it.key }) { palette ->
                                    PaletteSwatchCard(
                                        name = palette.displayName,
                                        swatches = palette.previewSwatches,
                                        selected = currentDarkPalette.equals(palette.key, ignoreCase = true),
                                        onClick = { origin ->
                                            themeTransition.startTransition(origin = origin) {
                                                onSelectDarkPalette(palette.key)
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

@Composable
private fun ThemeModeRadioRow(
    title: String,
    subtitle: String?,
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

            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 10.dp)
                )
            }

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
            .width(108.dp)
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
            // Mini UI preview card showing background, surface card, and dual bar accents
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
