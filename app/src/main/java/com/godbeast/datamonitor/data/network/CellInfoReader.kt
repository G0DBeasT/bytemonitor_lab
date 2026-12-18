package com.godbeast.datamonitor.data.network

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.telephony.CellInfo
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executor
import kotlin.coroutines.resume

/**
 * Multi-SIM cellular tower reader using Android TelephonyManager (API 29+).
 * Supports 5G NR, 4G LTE, 3G WCDMA, 2G GSM, and CDMA serving + neighbouring cells.
 */
object CellInfoReader {

    private val callbackExecutor = Executor { it.run() }

    fun hasRequiredPermissions(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val phone = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED
        return fine && phone
    }

    fun isLocationEnabled(context: Context): Boolean {
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return true
        return LocationManagerCompat.isLocationEnabled(lm)
    }

    @SuppressLint("MissingPermission")
    suspend fun readSnapshot(context: Context): CellSnapshot = withContext(Dispatchers.IO) {
        val locationOn = isLocationEnabled(context)
        if (!hasRequiredPermissions(context)) {
            return@withContext CellSnapshot(isLocationEnabled = locationOn)
        }

        try {
            readPermittedSnapshot(context.applicationContext, locationOn)
        } catch (_: SecurityException) {
            CellSnapshot(isLocationEnabled = locationOn)
        } catch (_: IllegalArgumentException) {
            CellSnapshot(isLocationEnabled = locationOn)
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun readPermittedSnapshot(appCtx: Context, locationOn: Boolean): CellSnapshot {
        val baseTm = appCtx.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            ?: return CellSnapshot(isLocationEnabled = locationOn)
        val subMgr = appCtx.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager

        val defaultDataSubId = SubscriptionManager.getDefaultDataSubscriptionId()
        val activeSubs = runCatching { subMgr?.activeSubscriptionInfoList.orEmpty() }.getOrDefault(emptyList())

        val collected = LinkedHashMap<String, CellTowerInfo>()

        if (activeSubs.isNotEmpty()) {
            for (sub in activeSubs.sortedBy { it.simSlotIndex }) {
                val simLabel = "SIM${sub.simSlotIndex + 1}"
                val carrier = sub.carrierName?.toString()?.takeIf { it.isNotBlank() }
                    ?: baseTm.networkOperatorName?.takeIf { it.isNotBlank() }
                val subTm = baseTm.createForSubscriptionId(sub.subscriptionId)
                val isDefaultDataSim = sub.subscriptionId == defaultDataSubId || activeSubs.size == 1
                val rawList = fetchCellsForManager(subTm)
                for (raw in rawList) {
                    val mapped = CellInfoMapper.mapCellInfo(
                        info = raw,
                        simLabel = simLabel,
                        fallbackCarrier = carrier,
                        isPrimarySim = isDefaultDataSim,
                    ) ?: continue
                    // Prefer serving record if duplicate key appears across SIM queries
                    val existing = collected[mapped.id]
                    if (existing == null || (mapped.isServing && !existing.isServing)) {
                        collected[mapped.id] = mapped
                    }
                }
            }
        } else {
            val carrier = baseTm.networkOperatorName?.takeIf { it.isNotBlank() }
            val rawList = fetchCellsForManager(baseTm)
            for (raw in rawList) {
                val mapped = CellInfoMapper.mapCellInfo(
                    info = raw,
                    simLabel = "SIM1",
                    fallbackCarrier = carrier,
                    isPrimarySim = true,
                ) ?: continue
                collected.putIfAbsent(mapped.id, mapped)
            }
        }

        val sorted = collected.values.sortedWith(
            compareByDescending<CellTowerInfo> { it.isServing }
                .thenByDescending { it.isPrimary }
                .thenBy { it.simLabel }
                .thenByDescending { it.dbm ?: Int.MIN_VALUE }
        )

        val primaryServing = sorted.firstOrNull { it.isServing && it.isPrimary }
            ?: sorted.firstOrNull { it.isServing }
            ?: sorted.firstOrNull()

        return CellSnapshot(
            cells = sorted,
            primaryServing = primaryServing,
            totalCount = sorted.size,
            servingCount = sorted.count { it.isServing },
            isLocationEnabled = locationOn,
            lastUpdatedMillis = System.currentTimeMillis(),
        )
    }

    @SuppressLint("MissingPermission")
    private suspend fun fetchCellsForManager(tm: TelephonyManager): List<CellInfo> {
        val updated = withTimeoutOrNull(1800L) {
            suspendCancellableCoroutine<List<CellInfo>> { cont ->
                runCatching {
                    tm.requestCellInfoUpdate(callbackExecutor, object : TelephonyManager.CellInfoCallback() {
                        override fun onCellInfo(cellInfo: MutableList<CellInfo>) {
                            if (cont.isActive) cont.resume(cellInfo)
                        }

                        override fun onError(errorCode: Int, detail: Throwable?) {
                            if (cont.isActive) cont.resume(emptyList())
                        }
                    })
                }.onFailure {
                    if (cont.isActive) cont.resume(emptyList())
                }
            }
        }
        return if (!updated.isNullOrEmpty()) updated else runCatching { tm.allCellInfo.orEmpty() }.getOrDefault(emptyList())
    }
}
