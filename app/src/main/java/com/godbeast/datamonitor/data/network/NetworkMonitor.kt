package com.godbeast.datamonitor.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn

/** Registration belongs to the collector, including when the screen stops. */
internal fun networkSnapshots(
    context: Context,
    manager: ConnectivityManager?,
    refresh: Flow<Int>,
): Flow<NetworkSnapshot> {
    val updates = callbackFlow<Pair<NetworkCapabilities?, LinkProperties?>> {
        trySend(null to null)
        if (manager == null) {
            close()
            return@callbackFlow
        }
        val callback = NetworkInfoReader.createNetworkCallback { caps, link -> trySend(caps to link) }
        try {
            manager.registerDefaultNetworkCallback(callback)
        } catch (_: RuntimeException) {
            // Permission, invalid registration or callback quota. Manual refresh still works.
            close()
            return@callbackFlow
        }
        awaitClose {
            try {
                manager.unregisterNetworkCallback(callback)
            } catch (_: RuntimeException) {
                // The callback may already be gone or access may have been revoked.
            }
        }
    }
    return combine(updates.conflate(), refresh) { (caps, link), _ ->
        NetworkInfoReader.readSnapshot(context, manager, caps, link)
    }.distinctUntilChanged().flowOn(Dispatchers.IO)
}
