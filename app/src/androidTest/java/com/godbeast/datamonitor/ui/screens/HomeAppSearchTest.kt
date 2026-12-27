package com.godbeast.datamonitor.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import com.godbeast.datamonitor.ui.theme.ByteMonitorTheme
import com.godbeast.datamonitor.ui.viewmodels.AppUsageInfo
import com.godbeast.datamonitor.utils.DateFormats
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class HomeAppSearchTest {
    @get:Rule val compose = createComposeRule()

    private fun app(pkg: String, name: String) =
        AppUsageInfo(pkg, name, null, 1024, 1024, 0, 1024, 0, 1024, 0, 0, 0)

    @Test fun searchIconStaysImmediatelyLeftOfTheFixedTrailingDateSlot() {
        val date = mutableStateOf("15 Dec")
        compose.setContent {
            ByteMonitorTheme { HomeAppsHeader(date.value, rememberTextFieldState(), false, {}, true) }
        }
        val icon = compose.onNodeWithContentDescription("Search apps")
        val initial = icon.fetchSemanticsNode().boundsInRoot
        val title = compose.onNodeWithText("Apps").fetchSemanticsNode().boundsInRoot
        val slot = compose.onNodeWithText("15 Dec").fetchSemanticsNode().boundsInRoot
        assertTrue(initial.center.x > (title.left + slot.right) / 2)
        assertEquals(with(compose.density) { 18.dp.toPx() }, slot.left - initial.center.x, 1f)
        val labels = buildList {
            addAll(listOf("Today", "23:00–00:00", "2026", "1 Jan", "22 Nov – 28 Nov", "28 Dec – 3 Jan"))
            for (month in 1..12) {
                val sample = LocalDate.of(2026, month, 28)
                val day = DateFormats.DAY_MONTH.format(sample)
                add(DateFormats.MONTH_NAME_YEAR.format(sample))
                add("$day – $day")
            }
        }
        for (label in labels) {
            compose.runOnIdle { date.value = label }
            assertEquals(initial, icon.fetchSemanticsNode().boundsInRoot)
            val text = compose.onNodeWithText(label)
            assertEquals(slot, text.fetchSemanticsNode().boundsInRoot)
            val layouts = mutableListOf<TextLayoutResult>()
            text.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
            assertTrue(label, !layouts.single().isLineEllipsized(0))
        }
    }

    @Test fun fieldExpandsBetweenTitleAndDateAndOneTapClosesWithText() {
        compose.setContent {
            ByteMonitorTheme {
                val input = rememberTextFieldState()
                var open by remember { mutableStateOf(false) }
                Column(Modifier.width(320.dp)) {
                    Text("Summary")
                    HomeAppsHeader("22 Nov – 28 Nov", input, open, { open = it }, true)
                    Text("First result")
                }
            }
        }
        val title = compose.onNodeWithText("Apps")
        val period = compose.onNodeWithText("22 Nov – 28 Nov")
        val fixed = listOf(title, period, compose.onNodeWithText("Summary"), compose.onNodeWithText("First result"))
        fun bounds() = fixed.map { it.fetchSemanticsNode().boundsInRoot }
        val before = bounds()
        val icon = compose.onNodeWithContentDescription("Search apps")
        val anchor = icon.fetchSemanticsNode().boundsInRoot
        icon.performClick()
        val field = compose.onNode(hasSetTextAction()).assertIsFocused()
        val close = compose.onNodeWithContentDescription("Close search")
        val inputBounds = field.fetchSemanticsNode().boundsInRoot
        val closeBounds = close.fetchSemanticsNode().boundsInRoot
        assertTrue(inputBounds.left > before[0].right && inputBounds.right <= closeBounds.left)
        assertTrue(closeBounds.right < before[1].left)
        assertEquals(before[0].center.y, inputBounds.center.y, 1f)
        field.performTextInput("Chrome")
        assertEquals(before, bounds())
        close.performClick()
        field.assertDoesNotExist()
        assertEquals(before, bounds())
        assertEquals(anchor, icon.fetchSemanticsNode().boundsInRoot)
        icon.performClick()
        assertEquals("", field.fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
    }

    @Test fun eachKeystrokeNarrowsTheVisibleNamePrefixAndPreservesUsageOrder() {
        val apps = listOf(
            app("com.android.chrome", "Chrome"), app("com.chat.mail", "Inbox"),
            app("com.calculator", "Calculator"), app("app.music", "Music"), app("com.ai", "ChatGPT"),
        )
        compose.setContent {
            ByteMonitorTheme {
                val input = rememberTextFieldState()
                val matches = matchingUsageApps(apps, input.text.toString())
                LazyColumn {
                    item { HomeAppsHeader("15 Dec", input, true, {}, true) }
                    items(matches, key = { it.packageName }) { Text(it.appName) }
                }
            }
        }
        val field = compose.onNode(hasSetTextAction())
        field.performTextInput("c")
        compose.onNodeWithText("Inbox").assertDoesNotExist()
        compose.onNodeWithText("Music").assertDoesNotExist()
        compose.onNodeWithText("Calculator").assertIsDisplayed()
        field.performTextInput("H")
        compose.onNodeWithText("Calculator").assertDoesNotExist()
        val chrome = compose.onNodeWithText("Chrome").assertIsDisplayed().fetchSemanticsNode()
        val chat = compose.onNodeWithText("ChatGPT").assertIsDisplayed().fetchSemanticsNode()
        assertTrue(chrome.boundsInRoot.top < chat.boundsInRoot.top)
        field.performTextInput("r")
        compose.onNodeWithText("ChatGPT").assertDoesNotExist()
        field.performTextInput("ome")
        compose.onNodeWithText("Chrome").assertIsDisplayed()
        field.performTextReplacement("ch")
        compose.onNodeWithText("ChatGPT").assertIsDisplayed()
        field.performTextReplacement("xx")
        compose.onNodeWithText("Chrome").assertDoesNotExist()
        compose.onNodeWithText("ChatGPT").assertDoesNotExist()
        field.performTextClearance()
        compose.onNodeWithText("Music").assertIsDisplayed()
    }

    @Test fun searchByLabelAndPackageFollowsPeriodAndCanBeClearedAndClosed() {
        val apps = mutableStateOf(listOf(app("example.browser", "Blue Sky"), app("example.mail", "Inbox")))
        compose.setContent {
            ByteMonitorTheme {
                val input = rememberTextFieldState()
                var open by remember { mutableStateOf(false) }
                val matches = matchingUsageApps(apps.value, input.text.toString())
                LazyColumn {
                    item { HomeAppsHeader("December", input, open, { open = it }, true) }
                    items(matches) { Text(it.appName) }
                }
            }
        }
        compose.onNodeWithContentDescription("Search apps").performClick()
        val field = compose.onNode(hasSetTextAction())
        field.assertIsFocused().performTextInput("  bLu  ")
        compose.waitUntilDoesNotExist(hasText("Inbox"), 3000)
        compose.onNodeWithText("Blue Sky").assertIsDisplayed()
        field.performTextReplacement("EXAMPLE.MAIL")
        compose.waitUntilExactlyOneExists(hasText("Inbox"), 3000)
        compose.onNodeWithText("Blue Sky").assertDoesNotExist()
        compose.onNodeWithText("December").assertIsDisplayed()
        compose.runOnIdle { apps.value = listOf(app("example.browser", "Blue Sky")) }
        compose.waitUntilDoesNotExist(hasText("Inbox"), 3000)
        compose.onNodeWithContentDescription("Close search").performClick()
        compose.onNodeWithText("Blue Sky").assertIsDisplayed()
        field.assertDoesNotExist()
    }
}
