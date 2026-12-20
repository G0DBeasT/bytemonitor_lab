package com.godbeast.datamonitor.data.speedtest

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import com.godbeast.datamonitor.data.dataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SpeedHistoryUnitsTest {
    @Test fun oldRecordsAndNewBestsShareOneScaleWithoutRewritingOnRead() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val runs = stringPreferencesKey("speed_test_recent_runs_json")
        val bests = stringPreferencesKey("speed_test_best_by_network_json")
        val old = SpeedTestRun(1, "wifi", 10.48576, 5.24288, 12.5, 1.25)
        val json = Json.encodeToString(listOf(old))
        context.dataStore.edit {
            it[runs] = json
            it[bests] = Json.encodeToString(mapOf("wifi" to NetworkBestMetrics("wifi", 10.48576, 5.24288, 12.5, 1.25)))
        }
        val store = SpeedTestHistoryStore(context)
        val prior = store.recentRuns.first().single()
        assertEquals(10.0, prior.downloadMBps, 1e-10)
        assertEquals(5.0, prior.uploadMBps, 1e-10)
        assertEquals(12.5, prior.latencyMs, 0.0)
        assertEquals(1.25, prior.jitterMs, 0.0)
        assertEquals(json, context.dataStore.data.first()[runs])

        store.recordRun(SpeedTestRun(2, "wifi", 10.1, 4.0, 20.0, 2.0))
        val reopened = SpeedTestHistoryStore(context)
        val saved = reopened.recentRuns.first()
        assertEquals(2, saved.size)
        assertEquals(prior, saved.last())
        assertEquals(10.1, saved.first().downloadMBps, 1e-10)
        val best = reopened.bestByNetwork.first().getValue("wifi")
        assertEquals(10.1, best.bestDownloadMBps, 1e-10)
        assertEquals(5.0, best.bestUploadMBps, 1e-10)
        val raw = Json.decodeFromString<List<SpeedTestRun>>(context.dataStore.data.first()[runs]!!)
        assertEquals(old, raw.last())
        assertEquals(10.1 * 1.048576, raw.first().downloadMBps, 1e-10)
    }
}
