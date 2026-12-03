package com.godbeast.datamonitor.data.network

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import android.telephony.CellIdentityCdma
import android.telephony.CellIdentityGsm
import android.telephony.CellIdentityLte
import android.telephony.CellIdentityNr
import android.telephony.CellIdentityWcdma
import android.telephony.CellInfo
import android.telephony.CellInfoCdma
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoWcdma
import android.telephony.CellSignalStrengthCdma
import android.telephony.CellSignalStrengthGsm
import android.telephony.CellSignalStrengthLte
import android.telephony.CellSignalStrengthNr
import android.telephony.CellSignalStrengthWcdma
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.math.roundToInt

/**
 * Multi-SIM cellular tower reader using Android TelephonyManager (API 29+).
 * Supports 5G NR, 4G LTE, 3G WCDMA, 2G GSM, and CDMA serving + neighbouring cells.
 */
object CellInfoReader {

    private val callbackExecutor = Executors.newSingleThreadExecutor()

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

        val appCtx = context.applicationContext
        val baseTm = appCtx.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            ?: return@withContext CellSnapshot(isLocationEnabled = locationOn)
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
                    val mapped = mapCellInfo(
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
                val mapped = mapCellInfo(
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

        CellSnapshot(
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

    @Suppress("DEPRECATION")
    private fun mapCellInfo(
        info: CellInfo,
        simLabel: String,
        fallbackCarrier: String?,
        isPrimarySim: Boolean,
    ): CellTowerInfo? {
        val serving = info.isRegistered
        val primary = serving && isPrimarySim

        return when (info) {
            is CellInfoNr -> {
                val id = info.cellIdentity as? CellIdentityNr ?: return null
                val ss = info.cellSignalStrength as? CellSignalStrengthNr ?: return null
                val rsrp = validInt(ss.ssRsrp) ?: validInt(ss.csiRsrp) ?: validInt(ss.dbm)
                val rsrq = validInt(ss.ssRsrq) ?: validInt(ss.csiRsrq)
                val sinr = validInt(ss.ssSinr) ?: validInt(ss.csiSinr)
                val nrarfcn = validInt(id.nrarfcn)
                val band = extractNrBand(id, nrarfcn)
                val pci = validInt(id.pci)
                val tac = validInt(id.tac)
                val nci = id.nci.takeIf { it != CellInfo.UNAVAILABLE_LONG && it >= 0 }
                val mccMnc = formatMccMnc(id.mccString, id.mncString)
                val taMicros = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    validInt(ss.timingAdvanceMicros)
                } else {
                    null
                }
                val distanceM = taMicros?.let { (it * 150.0).roundToInt() }

                val metrics = listOf(
                    CellMetricItem("RSRP", rsrp?.toString() ?: "-", if (rsrp != null) "dBm" else ""),
                    CellMetricItem("RSRQ", rsrq?.toString() ?: "-", if (rsrq != null) "dB" else ""),
                    CellMetricItem("SINR", sinr?.toString() ?: "-", if (sinr != null) "dB" else ""),
                )

                val (fraction, quality) = evaluateRsrp(rsrp)
                CellTowerInfo(
                    id = "NR|$simLabel|$serving|${pci ?: -1}|${nrarfcn ?: -1}|${nci ?: -1}",
                    radioLabel = "5G NR",
                    shortRadio = "NR",
                    isServing = serving,
                    isPrimary = primary,
                    simLabel = simLabel,
                    carrierName = id.operatorAlphaLong?.toString()?.takeIf { it.isNotBlank() } ?: fallbackCarrier,
                    dbm = rsrp,
                    signalFraction = fraction,
                    quality = quality,
                    primaryMetrics = metrics,
                    mccMnc = mccMnc,
                    cellId = nci?.toString(),
                    pciOrPscLabel = "PCI",
                    pciOrPsc = pci?.toString(),
                    tacOrLacLabel = "TAC",
                    tacOrLac = tac?.toString(),
                    channelLabel = "NRARFCN",
                    channelNumber = nrarfcn,
                    band = band,
                    bandwidthKhz = null,
                    timingAdvance = taMicros,
                    estimatedDistanceMeters = distanceM,
                )
            }

            is CellInfoLte -> {
                val id: CellIdentityLte = info.cellIdentity
                val ss: CellSignalStrengthLte = info.cellSignalStrength
                val rsrp = validInt(ss.rsrp) ?: validInt(ss.dbm)
                val rsrq = validInt(ss.rsrq)
                val sinr = validInt(ss.rssnr)
                val earfcn = validInt(id.earfcn)
                val band = extractLteBand(id, earfcn)
                val pci = validInt(id.pci)
                val tac = validInt(id.tac)
                val ci = validInt(id.ci)
                val mccMnc = formatMccMnc(id.mccString, id.mncString)
                val bwKhz = validInt(id.bandwidth)?.takeIf { it > 0 }
                val ta = validInt(ss.timingAdvance)?.takeIf { it in 0..1282 }
                val distanceM = ta?.let { (it * 78.12).roundToInt() }

                val metrics = listOf(
                    CellMetricItem("RSRP", rsrp?.toString() ?: "-", if (rsrp != null) "dBm" else ""),
                    CellMetricItem("RSRQ", rsrq?.toString() ?: "-", if (rsrq != null) "dB" else ""),
                    CellMetricItem("SINR", sinr?.toString() ?: "-", if (sinr != null) "dB" else ""),
                )

                val (fraction, quality) = evaluateRsrp(rsrp)
                CellTowerInfo(
                    id = "LTE|$simLabel|$serving|${pci ?: -1}|${earfcn ?: -1}|${ci ?: -1}",
                    radioLabel = "4G LTE",
                    shortRadio = "LTE",
                    isServing = serving,
                    isPrimary = primary,
                    simLabel = simLabel,
                    carrierName = id.operatorAlphaLong?.toString()?.takeIf { it.isNotBlank() } ?: fallbackCarrier,
                    dbm = rsrp,
                    signalFraction = fraction,
                    quality = quality,
                    primaryMetrics = metrics,
                    mccMnc = mccMnc,
                    cellId = ci?.toString(),
                    pciOrPscLabel = "PCI",
                    pciOrPsc = pci?.toString(),
                    tacOrLacLabel = "TAC",
                    tacOrLac = tac?.toString(),
                    channelLabel = "EARFCN",
                    channelNumber = earfcn,
                    band = band,
                    bandwidthKhz = bwKhz,
                    timingAdvance = ta,
                    estimatedDistanceMeters = distanceM,
                )
            }

            is CellInfoWcdma -> {
                val id: CellIdentityWcdma = info.cellIdentity
                val ss: CellSignalStrengthWcdma = info.cellSignalStrength
                val dbm = validInt(ss.dbm)
                val ecNo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) validInt(ss.ecNo) else null
                val uarfcn = validInt(id.uarfcn)
                val psc = validInt(id.psc)
                val lac = validInt(id.lac)
                val cid = validInt(id.cid)
                val mccMnc = formatMccMnc(id.mccString, id.mncString)

                val metrics = listOf(
                    CellMetricItem("RSCP", dbm?.toString() ?: "-", if (dbm != null) "dBm" else ""),
                    CellMetricItem("Ec/No", ecNo?.toString() ?: "-", if (ecNo != null) "dB" else ""),
                    CellMetricItem("ASU", validInt(ss.asuLevel)?.toString() ?: "-"),
                )

                val (fraction, quality) = evaluateLegacyDbm(dbm)
                CellTowerInfo(
                    id = "WCDMA|$simLabel|$serving|${psc ?: -1}|${uarfcn ?: -1}|${cid ?: -1}",
                    radioLabel = "3G WCDMA",
                    shortRadio = "WCDMA",
                    isServing = serving,
                    isPrimary = primary,
                    simLabel = simLabel,
                    carrierName = id.operatorAlphaLong?.toString()?.takeIf { it.isNotBlank() } ?: fallbackCarrier,
                    dbm = dbm,
                    signalFraction = fraction,
                    quality = quality,
                    primaryMetrics = metrics,
                    mccMnc = mccMnc,
                    cellId = cid?.toString(),
                    pciOrPscLabel = "PSC",
                    pciOrPsc = psc?.toString(),
                    tacOrLacLabel = "LAC",
                    tacOrLac = lac?.toString(),
                    channelLabel = "UARFCN",
                    channelNumber = uarfcn,
                    band = null,
                    bandwidthKhz = null,
                    timingAdvance = null,
                    estimatedDistanceMeters = null,
                )
            }

            is CellInfoGsm -> {
                val id: CellIdentityGsm = info.cellIdentity
                val ss: CellSignalStrengthGsm = info.cellSignalStrength
                val dbm = validInt(ss.dbm)
                val arfcn = validInt(id.arfcn)
                val bsic = validInt(id.bsic)
                val lac = validInt(id.lac)
                val cid = validInt(id.cid)
                val mccMnc = formatMccMnc(id.mccString, id.mncString)
                val ta = validInt(ss.timingAdvance)?.takeIf { it in 0..63 }
                val distanceM = ta?.let { it * 554 }

                val metrics = listOf(
                    CellMetricItem("RSSI", dbm?.toString() ?: "-", if (dbm != null) "dBm" else ""),
                    CellMetricItem("BER", validInt(ss.bitErrorRate)?.toString() ?: "-"),
                    CellMetricItem("ASU", validInt(ss.asuLevel)?.toString() ?: "-"),
                )

                val (fraction, quality) = evaluateLegacyDbm(dbm)
                CellTowerInfo(
                    id = "GSM|$simLabel|$serving|${bsic ?: -1}|${arfcn ?: -1}|${cid ?: -1}",
                    radioLabel = "2G GSM",
                    shortRadio = "GSM",
                    isServing = serving,
                    isPrimary = primary,
                    simLabel = simLabel,
                    carrierName = id.operatorAlphaLong?.toString()?.takeIf { it.isNotBlank() } ?: fallbackCarrier,
                    dbm = dbm,
                    signalFraction = fraction,
                    quality = quality,
                    primaryMetrics = metrics,
                    mccMnc = mccMnc,
                    cellId = cid?.toString(),
                    pciOrPscLabel = "BSIC",
                    pciOrPsc = bsic?.toString(),
                    tacOrLacLabel = "LAC",
                    tacOrLac = lac?.toString(),
                    channelLabel = "ARFCN",
                    channelNumber = arfcn,
                    band = null,
                    bandwidthKhz = null,
                    timingAdvance = ta,
                    estimatedDistanceMeters = distanceM,
                )
            }

            is CellInfoCdma -> mapCdmaCellInfo(info, simLabel, fallbackCarrier, serving, primary)

            else -> null
        }
    }

    @Suppress("DEPRECATION")
    private fun mapCdmaCellInfo(
        info: CellInfoCdma,
        simLabel: String,
        fallbackCarrier: String?,
        serving: Boolean,
        primary: Boolean,
    ): CellTowerInfo {
        val id: CellIdentityCdma = info.cellIdentity
        val ss: CellSignalStrengthCdma = info.cellSignalStrength
        val dbm = validInt(ss.dbm)
        val bsid = validInt(id.basestationId)
        val nid = validInt(id.networkId)
        val sid = validInt(id.systemId)

        val metrics = listOf(
            CellMetricItem("RSSI", dbm?.toString() ?: "-", if (dbm != null) "dBm" else ""),
            CellMetricItem("Ec/Io", validInt(ss.cdmaEcio)?.toString() ?: "-", "dB"),
            CellMetricItem("SNR", validInt(ss.evdoSnr)?.toString() ?: "-"),
        )

        val (fraction, quality) = evaluateLegacyDbm(dbm)
        return CellTowerInfo(
            id = "CDMA|$simLabel|$serving|${bsid ?: -1}|${nid ?: -1}|${sid ?: -1}",
            radioLabel = "CDMA",
            shortRadio = "CDMA",
            isServing = serving,
            isPrimary = primary,
            simLabel = simLabel,
            carrierName = id.operatorAlphaLong?.toString()?.takeIf { it.isNotBlank() } ?: fallbackCarrier,
            dbm = dbm,
            signalFraction = fraction,
            quality = quality,
            primaryMetrics = metrics,
            mccMnc = sid?.let { "SID $it" },
            cellId = bsid?.toString(),
            pciOrPscLabel = "SID",
            pciOrPsc = sid?.toString(),
            tacOrLacLabel = "NID",
            tacOrLac = nid?.toString(),
            channelLabel = "Channel",
            channelNumber = null,
            band = null,
            bandwidthKhz = null,
            timingAdvance = null,
            estimatedDistanceMeters = null,
        )
    }

    private fun validInt(value: Int): Int? =
        if (value == CellInfo.UNAVAILABLE || value == Int.MAX_VALUE || value == Int.MIN_VALUE) null else value

    private fun formatMccMnc(mcc: String?, mnc: String?): String? {
        if (mcc.isNullOrBlank() || mnc.isNullOrBlank()) return null
        return "$mcc-$mnc"
    }

    private fun evaluateRsrp(rsrp: Int?): Pair<Float, SignalQuality> {
        if (rsrp == null) return 0f to SignalQuality.WEAK
        val fraction = ((rsrp + 125f) / 60f).coerceIn(0.05f, 1f)
        val quality = when {
            rsrp >= -85 -> SignalQuality.EXCELLENT
            rsrp >= -98 -> SignalQuality.GOOD
            rsrp >= -108 -> SignalQuality.FAIR
            rsrp >= -116 -> SignalQuality.POOR
            else -> SignalQuality.WEAK
        }
        return fraction to quality
    }

    private fun evaluateLegacyDbm(dbm: Int?): Pair<Float, SignalQuality> {
        if (dbm == null) return 0f to SignalQuality.WEAK
        val fraction = ((dbm + 115f) / 60f).coerceIn(0.05f, 1f)
        val quality = when {
            dbm >= -75 -> SignalQuality.EXCELLENT
            dbm >= -89 -> SignalQuality.GOOD
            dbm >= -99 -> SignalQuality.FAIR
            dbm >= -107 -> SignalQuality.POOR
            else -> SignalQuality.WEAK
        }
        return fraction to quality
    }

    private fun extractLteBand(id: CellIdentityLte, earfcn: Int?): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val apiBand = id.bands.firstOrNull { it > 0 }
            if (apiBand != null) return apiBand.toString()
        }
        return earfcn?.let { earfcnToLteBand(it)?.toString() }
    }

    private fun extractNrBand(id: CellIdentityNr, nrarfcn: Int?): String? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val apiBand = id.bands.firstOrNull { it > 0 }
            if (apiBand != null) return "n$apiBand"
        }
        return nrarfcn?.let { nrarfcnToNrBand(it)?.let { b -> "n$b" } }
    }

    /** Standard 3GPP TS 36.101 EARFCN-to-LTE-Band mapping (covers common global & Indian bands). */
    private fun earfcnToLteBand(earfcn: Int): Int? = when (earfcn) {
        in 0..599 -> 1
        in 600..1199 -> 2
        in 1200..1949 -> 3
        in 1950..2399 -> 4
        in 2400..2649 -> 5
        in 2750..3449 -> 7
        in 3450..3799 -> 8
        in 5010..5179 -> 12
        in 5180..5279 -> 13
        in 5730..5849 -> 17
        in 6150..6449 -> 20
        in 8040..8689 -> 25
        in 8690..9039 -> 26
        in 9210..9659 -> 28
        in 37750..38249 -> 38
        in 38250..38649 -> 39
        in 38650..39649 -> 40
        in 39650..41589 -> 41
        in 41590..43589 -> 42
        in 66436..67335 -> 66
        in 68586..68935 -> 71
        else -> null
    }

    /** Common 3GPP TS 38.101 NR-ARFCN band ranges (n1, n3, n5, n8, n28, n40, n41, n77, n78). */
    private fun nrarfcnToNrBand(nrarfcn: Int): Int? = when (nrarfcn) {
        in 422000..434000 -> 1
        in 361000..376000 -> 3
        in 173800..178800 -> 5
        in 185000..192000 -> 8
        in 151600..160600 -> 28
        in 460000..480000 -> 40
        in 499200..537999 -> 41
        in 620000..653333 -> 78
        in 653334..680000 -> 77
        else -> null
    }
}
