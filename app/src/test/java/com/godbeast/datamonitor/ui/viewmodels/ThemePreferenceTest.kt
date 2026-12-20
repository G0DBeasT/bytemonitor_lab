package com.godbeast.datamonitor.ui.viewmodels

import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ThemePreferenceTest {
    @Test
    fun olderWriteCannotUndoSecondTapAndExternalChangesStillSync() = runTest {
        val stored = MutableStateFlow("System")
        val first = CompletableDeferred<Unit>()
        val second = CompletableDeferred<Unit>()
        val mode = ThemePreference(backgroundScope, stored.value, stored) { value ->
            if (value == "Light") first.await() else second.await()
            stored.value = value
        }
        runCurrent()
        mode.set("Light")
        assertEquals("Light", mode.state.value)
        mode.set("Dark")
        assertEquals("Dark", mode.state.value)
        first.complete(Unit)
        runCurrent()
        assertEquals("Light", stored.value)
        assertEquals("Dark", mode.state.value)
        second.complete(Unit)
        runCurrent()
        assertEquals("Dark", stored.value)
        stored.value = "System"
        runCurrent()
        assertEquals("System", mode.state.value)
    }

    @Test
    fun failedSaveRestoresLastPersistedChoice() = runTest {
        val stored = MutableStateFlow(false)
        val amoled = ThemePreference(backgroundScope, false, stored) { throw IOException("Write failed") }
        amoled.set(true)
        assertEquals(true, amoled.state.value)
        runCurrent()
        assertEquals(false, amoled.state.value)
        stored.value = true
        runCurrent()
        assertEquals(true, amoled.state.value)
    }
}
