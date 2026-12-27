package com.godbeast.datamonitor.data.speedtest

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.godbeast.datamonitor.data.dataStore
import com.godbeast.datamonitor.utils.SizeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray
import java.io.IOException

/**
 * Persisted speed JSON has always used decimal MB/s. Convert at the boundary
 * so existing records stay readable and bests are compared in the same units.
 * The engine and the public flows use binary MB/s.
 */
class SpeedTestHistoryStore(private val context: Context) {

    private object Keys {
        val RECENT_RUNS_JSON = stringPreferencesKey("speed_test_recent_runs_json")
        val BEST_BY_NETWORK_JSON = stringPreferencesKey("speed_test_best_by_network_json")
    }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val prefsFlow = context.dataStore.data.catch { e ->
        if (e is IOException) emit(emptyPreferences()) else throw e
    }

    val recentRuns: Flow<List<SpeedTestRun>> = prefsFlow.map { it[Keys.RECENT_RUNS_JSON] }
        .distinctUntilChanged()
        .map { value ->
            val raw = value ?: return@map emptyList()
            runCatching { json.decodeFromString<List<SpeedTestRun>>(raw) }.getOrDefault(emptyList())
                .map { it.scaleRates(STORED_TO_BINARY) }
        }.flowOn(Dispatchers.Default)

    val bestByNetwork: Flow<Map<String, NetworkBestMetrics>> = prefsFlow.map { it[Keys.BEST_BY_NETWORK_JSON] }
        .distinctUntilChanged()
        .map { value ->
            val raw = value ?: return@map emptyMap()
            runCatching { json.decodeFromString<Map<String, NetworkBestMetrics>>(raw) }
                .getOrDefault(emptyMap())
                .mapValues { (_, best) ->
                    best.copy(
                        bestDownloadMBps = best.bestDownloadMBps * STORED_TO_BINARY,
                        bestUploadMBps = best.bestUploadMBps * STORED_TO_BINARY,
                    )
                }
        }.flowOn(Dispatchers.Default)

    fun resolveCurrentNetworkKey(): String {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return "default"
        val network = cm.activeNetwork ?: return "offline"
        val caps = cm.getNetworkCapabilities(network) ?: return "default"
        return when {
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "vpn"
            else -> "other"
        }
    }

    private fun SpeedTestRun.scaleRates(factor: Double) = copy(
        downloadMBps = downloadMBps * factor,
        uploadMBps = uploadMBps * factor,
    )

    suspend fun recordRun(run: SpeedTestRun) {
        val stored = run.scaleRates(1.0 / STORED_TO_BINARY)
        context.dataStore.edit { prefs ->
            // A decoding failure aborts the atomic edit instead of silently erasing older tests.
            val currentRuns = prefs[Keys.RECENT_RUNS_JSON]?.let {
                json.decodeFromString<List<SpeedTestRun>>(it)
            } ?: emptyList()

            val updatedRuns = (listOf(stored) + currentRuns).take(MAX_RECENT_RUNS)
            prefs[Keys.RECENT_RUNS_JSON] = json.encodeToString(updatedRuns)

            val currentBestMap = prefs[Keys.BEST_BY_NETWORK_JSON]?.let {
                json.decodeFromString<Map<String, NetworkBestMetrics>>(it)
            }?.toMutableMap() ?: mutableMapOf()

            val existing = currentBestMap[run.networkKey]
            val merged = if (existing == null) {
                NetworkBestMetrics(
                    networkKey = run.networkKey,
                    bestDownloadMBps = stored.downloadMBps,
                    bestUploadMBps = stored.uploadMBps,
                    bestLatencyMs = run.latencyMs,
                    bestJitterMs = run.jitterMs,
                )
            } else {
                NetworkBestMetrics(
                    networkKey = run.networkKey,
                    bestDownloadMBps = maxOf(existing.bestDownloadMBps, stored.downloadMBps),
                    bestUploadMBps = maxOf(existing.bestUploadMBps, stored.uploadMBps),
                    bestLatencyMs = if (run.latencyMs > 0.0 && (existing.bestLatencyMs <= 0.0 || run.latencyMs < existing.bestLatencyMs)) {
                        run.latencyMs
                    } else {
                        existing.bestLatencyMs
                    },
                    bestJitterMs = if (run.jitterMs >= 0.0 && (existing.bestJitterMs <= 0.0 || run.jitterMs < existing.bestJitterMs)) {
                        run.jitterMs
                    } else {
                        existing.bestJitterMs
                    },
                )
            }
            currentBestMap[run.networkKey] = merged
            prefs[Keys.BEST_BY_NETWORK_JSON] = json.encodeToString(currentBestMap)
        }
    }

    suspend fun deleteRun(run: SpeedTestRun) {
        context.dataStore.edit { prefs ->
            val raw = prefs[Keys.RECENT_RUNS_JSON] ?: return@edit
            val records = json.parseToJsonElement(raw).jsonArray
            // Filtered positions can change during a test, and timestamps can repeat.
            // Compare in display units, but keep every surviving record in its original units.
            val index = records.indexOfFirst {
                json.decodeFromJsonElement<SpeedTestRun>(it).scaleRates(STORED_TO_BINARY) == run
            }
            if (index >= 0) {
                prefs[Keys.RECENT_RUNS_JSON] = JsonArray(records.toMutableList().apply { removeAt(index) }).toString()
            }
        }
    }

    suspend fun clearHistory() {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.RECENT_RUNS_JSON)
            prefs.remove(Keys.BEST_BY_NETWORK_JSON)
        }
    }

    companion object {
        internal const val MAX_RECENT_RUNS = 20
        private const val STORED_TO_BINARY = 1_000_000.0 / SizeFormatter.MB
    }
}
