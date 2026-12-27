package com.godbeast.datamonitor.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.ui.viewmodels.AppUsageInfo
import com.godbeast.datamonitor.utils.DateFormats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlin.math.roundToInt

// Filter only the current ranking. The totals, selected period and bar scale stay unchanged.
@Composable
internal fun matchingUsageApps(apps: List<AppUsageInfo>, query: String): List<AppUsageInfo> {
    val term = query.trim()
    if (term.isEmpty()) return apps
    // Match the visible name as the user types. Only search packages for a dotted
    // prefix, otherwise typing "c" would match virtually every com.* package.
    var matches by remember(apps) { mutableStateOf(apps) }
    // Cancel obsolete searches when the query or the selected period changes.
    LaunchedEffect(apps, term) {
        matches = withContext(Dispatchers.Default) {
            val packagePrefix = '.' in term
            apps.filter {
                it.appName.startsWith(term, ignoreCase = true) ||
                    (packagePrefix && it.packageName.startsWith(term, ignoreCase = true))
            }
        }
    }
    return matches
}

@Composable
internal fun HomeAppsHeader(
    scope: String,
    query: TextFieldState,
    expanded: Boolean,
    onSearchOpenChange: (Boolean) -> Unit,
    isHomeVisible: Boolean,
) {
    val dateStyle = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium)
    val dateWidth = rememberDateWidth(dateStyle)
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.chart_apps_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
        InlineAppSearch(
            query = query,
            expanded = expanded,
            onSearchOpenChange = onSearchOpenChange,
            isHomeVisible = isHomeVisible,
            modifier = Modifier.weight(1f).padding(start = 10.dp),
        )
        Text(
            text = scope,
            style = dateStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End,
            // Keep the input usable even with large accessibility fonts on a narrow screen.
            modifier = Modifier.layout { measurable, constraints ->
                val width = dateWidth.coerceAtMost((constraints.maxWidth - 128.dp.roundToPx()).coerceAtLeast(0))
                val label = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
                layout(width, label.height) { label.placeRelative(0, 0) }
            },
        )
    }
}

@Composable
private fun rememberDateWidth(style: TextStyle): Int {
    val measurer = rememberTextMeasurer()
    // One measurement for all months and both ends of a range, independent of the selected bar.
    return remember(measurer, style) {
        val samples = buildString {
            for (month in 1..12) {
                val date = LocalDate.of(2026, month, 28)
                val day = DateFormats.DAY_MONTH.format(date)
                appendLine(DateFormats.MONTH_NAME_YEAR.format(date))
                appendLine("$day – $day")
            }
            append("23:00–00:00")
        }
        measurer.measure(samples, style = style, softWrap = false).size.width
    }
}

@Composable
private fun InlineAppSearch(
    query: TextFieldState,
    expanded: Boolean,
    onSearchOpenChange: (Boolean) -> Unit,
    isHomeVisible: Boolean,
    modifier: Modifier,
) {
    val search = stringResource(R.string.search_apps)
    val close = stringResource(R.string.close_app_search)
    val focus = LocalFocusManager.current
    val requester = remember { FocusRequester() }
    var requestFocus by remember { mutableStateOf(false) }
    val transition = updateTransition(expanded, label = "App search")
    val progress by transition.animateFloat(
        transitionSpec = { tween(if (targetState) 330 else 260, easing = FastOutSlowInEasing) },
        label = "Search expansion",
    ) { if (it) 1f else 0f }

    Box(modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterEnd) {
        // The pill grows leftward from the lens. Its movement never resizes the text field or header.
        Box(
            modifier = Modifier.matchParentSize().padding(vertical = 6.dp)
                .layout { measurable, constraints ->
                    val fraction = progress
                    val width = constraints.maxWidth
                    val start = ((width - 36.dp.toPx()).coerceAtLeast(0f) * (1f - fraction)).roundToInt()
                    val end = (6.dp.toPx() * fraction).roundToInt().coerceAtMost(width)
                    val pillWidth = width - start - end
                    val pill = measurable.measure(constraints.copy(minWidth = pillWidth, maxWidth = pillWidth))
                    layout(width, pill.height) { pill.placeRelative(start, 0) }
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            Spacer(
                Modifier.matchParentSize().graphicsLayer { alpha = progress }
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
            )
            Icon(
                Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 6.dp).size(24.dp).graphicsLayer {
                    scaleX = 1f - 0.22f * progress
                    scaleY = scaleX
                },
            )
        }
        transition.AnimatedVisibility(
            visible = { it },
            enter = fadeIn(tween(130, delayMillis = 160)),
            exit = fadeOut(tween(75)),
        ) {
            val style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp)
            BasicTextField(
                state = query,
                modifier = Modifier.fillMaxWidth().padding(end = 48.dp)
                    .focusRequester(requester)
                    .focusProperties { canFocus = expanded && isHomeVisible }
                    .semantics { contentDescription = search },
                textStyle = style.copy(color = MaterialTheme.colorScheme.onSurface),
                lineLimits = TextFieldLineLimits.SingleLine,
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                onKeyboardAction = { focus.clearFocus() },
                decorator = { field ->
                    Box(
                        modifier = Modifier.heightIn(min = 48.dp).padding(start = 34.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        if (query.text.isEmpty() && expanded) {
                            Text(
                                stringResource(R.string.app_search_hint),
                                modifier = Modifier.clearAndSetSemantics {},
                                style = style, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        field()
                    }
                },
            )
            if (requestFocus && expanded) {
                SideEffect {
                    requester.requestFocus()
                    requestFocus = false
                }
            }
        }
        IconButton(
            onClick = {
                if (expanded) {
                    focus.clearFocus()
                    query.clearText()
                }
                requestFocus = !expanded
                onSearchOpenChange(!expanded)
            },
            modifier = Modifier.offset { IntOffset((6.dp.toPx() * (1f - progress)).roundToInt(), 0) }
                .semantics { contentDescription = if (expanded) close else search },
        ) {
            Icon(
                Icons.Rounded.Close, null, tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp).graphicsLayer {
                    alpha = ((progress - 0.35f) / 0.65f).coerceIn(0f, 1f)
                    rotationZ = -70f * (1f - progress)
                    scaleX = 0.6f + 0.4f * progress
                    scaleY = scaleX
                },
            )
        }
    }
}
