package com.godbeast.datamonitor.data.speedtest

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import com.godbeast.datamonitor.data.dataStore
import com.godbeast.datamonitor.ui.viewmodels.SpeedTestViewModel
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SpeedTestSessionTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val store = SpeedTestHistoryStore(context)

    // Robolectric reuses the Preferences delegate between tests in the same sandbox.
    @Before @After fun resetTestHistory() = runBlocking { store.clearHistory() }

    @Test fun historySurvivesReopeningAndKeepsTwentyNewestWithUnscaledBytes() = runBlocking {
        val transfer = SpeedTestTransfer(5_123_456L, 7_654_321L)
        repeat(22) { i ->
            store.recordRun(SpeedTestRun(i.toLong(), "wifi", 2.5, 1.25, 31.0, 1.0, transfer = transfer))
        }
        val saved = SpeedTestHistoryStore(context).recentRuns.first()
        assertEquals((21L downTo 2L).toList(), saved.map { it.timestampMillis })
        assertTrue(saved.all { it.transfer == transfer })
        assertEquals(12_777_777L, saved.first().transfer!!.totalBytes)
    }

    @Test fun unreadableHistoryIsPreservedOnWriteFailure() = runBlocking {
        val key = stringPreferencesKey("speed_test_recent_runs_json")
        context.dataStore.edit { it[key] = "unrecognized" }
        val failure = runCatching { store.recordRun(SpeedTestRun(1, "mobile", 1.0, 1.0, 1.0, 1.0)) }
        assertTrue(failure.isFailure)
        assertTrue(runCatching { store.deleteRun(SpeedTestRun(1, "mobile", 1.0, 1.0, 1.0, 1.0)) }.isFailure)
        assertEquals("unrecognized", context.dataStore.data.first()[key])
    }

    @Test fun deletingOneRunSurvivesReopeningAndPreservesSameTimeRunsAndNetworkBests() = runBlocking {
        val original = SpeedTestRun(123, "wifi", 3.14159265, 1.2, 33.0, 1.75)
        store.recordRun(original)
        store.recordRun(original.copy(transfer = SpeedTestTransfer(123L, 234L)))
        store.recordRun(original.copy(networkKey = "mobile"))
        val selected = store.recentRuns.first()[1]
        // A newer result arrives while the user is swiping in the Wi-Fi filter.
        store.recordRun(original.copy(timestampMillis = 124))
        val before = store.recentRuns.first()
        val bests = store.bestByNetwork.first()
        store.deleteRun(selected)
        store.deleteRun(selected)
        val reopened = SpeedTestHistoryStore(context)
        assertEquals(listOf(before[0], before[1], before[3]), reopened.recentRuns.first())
        assertEquals(bests, reopened.bestByNetwork.first())
    }

    @Test fun deletingALegacyRunKeepsUnknownFieldsAndDoesNotReencodeSurvivingSpeeds() = runBlocking {
        val key = stringPreferencesKey("speed_test_recent_runs_json")
        val legacy = """{"timestampMillis":1,"networkKey":"wifi","downloadMBps":10.48576,"uploadMBps":5.24288,"latencyMs":9,"jitterMs":1}"""
        val other = legacy.replace("\"wifi\"", "\"mobile\",\"extra\":9")
        context.dataStore.edit { it[key] = "[$legacy,$other]" }
        store.deleteRun(store.recentRuns.first().first())
        assertEquals("[$other]", context.dataStore.data.first()[key])
        val remaining = store.recentRuns.first().single()
        assertEquals(10.0, remaining.downloadMBps, 1e-10)
        store.deleteRun(remaining)
        assertTrue(SpeedTestHistoryStore(context).recentRuns.first().isEmpty())
    }

    @Test fun cancellationDoesNotSaveAnIncompleteTest() = runBlocking {
        val vm = SpeedTestViewModel(store, SpeedTestEngine("http://127.0.0.1:1"))
        vm.startTest()
        vm.stopTest()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(SpeedTestPhase.IDLE, vm.uiState.value.phase)
        assertNull(vm.uiState.value.transfer)
        assertTrue(store.recentRuns.first().isEmpty())
    }

    @Test fun completedRunCountsAllParallelStreamsAndPersistsOnce() = runBlocking {
        // Serve one known payload per stream and hold each connection open until cancellation.
        // The shortened phases fit wholly inside the normal rate warm-up period.
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val pool = Executors.newCachedThreadPool()
        val release = CountDownLatch(1)
        val received = AtomicLong()
        val payload = ByteArray(32771)
        server.executor = pool
        server.createContext("/__down") { exchange ->
            exchange.use {
                if (it.requestURI.query.startsWith("bytes=0&")) {
                    it.sendResponseHeaders(200, -1)
                } else {
                    it.sendResponseHeaders(200, 0)
                    it.responseBody.write(payload)
                    it.responseBody.flush()
                    release.await(10, TimeUnit.SECONDS)
                }
            }
        }
        server.createContext("/__up") { exchange ->
            exchange.use {
                received.addAndGet(it.requestBody.transferTo(java.io.OutputStream.nullOutputStream()))
                release.await(10, TimeUnit.SECONDS)
            }
        }
        server.start()
        try {
            val engine = SpeedTestEngine("http://127.0.0.1:${server.address.port}", 1350L, 1350L)
            val vm = SpeedTestViewModel(store, engine)
            vm.startTest()
            withTimeout(15000L) {
                while (vm.uiState.value.isRunning) {
                    shadowOf(Looper.getMainLooper()).idle()
                    delay(10L)
                }
            }
            val state = vm.uiState.value
            assertEquals(state.errorMessage, SpeedTestPhase.COMPLETE, state.phase)
            val transfer = requireNotNull(state.transfer)
            assertEquals(4L * payload.size, transfer.downloadBytes)
            assertEquals(3L * 4_000_000L, transfer.uploadBytes)
            assertEquals(received.get(), transfer.uploadBytes)
            val saved = withTimeout(5000L) { store.recentRuns.first { it.isNotEmpty() }.single() }
            assertEquals(transfer, saved.transfer)
            assertEquals(state.finalDownloadMBps!!, saved.downloadMBps, 1e-8)
            assertEquals(state.finalUploadMBps!!, saved.uploadMBps, 1e-8)
            assertEquals(state.latencyMs, saved.latencyMs)
            assertEquals(state.jitterMs, saved.jitterMs)
        } finally {
            release.countDown()
            server.stop(0)
            pool.shutdownNow()
        }
    }
}
