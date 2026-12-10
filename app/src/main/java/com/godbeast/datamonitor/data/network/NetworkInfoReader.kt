package com.godbeast.datamonitor.data.network

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.ScanResult
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import androidx.annotation.StringRes
import androidx.core.content.ContextCompat
import com.godbeast.datamonitor.R
import java.net.Inet4Address
import java.net.Inet6Address
import java.util.Locale

enum class NetworkTransport(@param:StringRes val labelRes: Int) {
    WIFI(R.string.label_wifi),
    CELLULAR(R.string.network_info_transport_cellular),
    ETHERNET(R.string.network_info_transport_ethernet),
    VPN(R.string.network_info_transport_vpn),
    BLUETOOTH(R.string.network_info_transport_bluetooth),
}

enum class InternetStatus(@param:StringRes val labelRes: Int) {
    OFFLINE(R.string.network_info_status_offline),
    VALIDATED(R.string.network_info_status_validated),
    CAPTIVE_PORTAL(R.string.network_info_status_captive_portal),
    UNVALIDATED(R.string.network_info_status_unvalidated),
    LOCAL_ONLY(R.string.network_info_status_local_only),
}

enum class DataSaverState(@param:StringRes val labelRes: Int) {
    DISABLED(R.string.network_info_data_saver_off),
    ENABLED(R.string.network_info_data_saver_on),
    WHITELISTED(R.string.network_info_data_saver_whitelisted),
}

enum class PrivateDnsMode {
    UNAVAILABLE,
    OFF,
    STRICT,
    OPPORTUNISTIC,
}

enum class WifiBand(@param:StringRes val labelRes: Int) {
    BAND_24_GHZ(R.string.network_info_wifi_band_24),
    BAND_5_GHZ(R.string.network_info_wifi_band_5),
    BAND_6_GHZ(R.string.network_info_wifi_band_6),
    BAND_60_GHZ(R.string.network_info_wifi_band_60),
}

enum class WifiGeneration(@param:StringRes val labelRes: Int?) {
    LEGACY(R.string.network_info_wifi_std_legacy),
    WIFI_4(R.string.network_info_wifi_std_4),
    WIFI_5(R.string.network_info_wifi_std_5),
    WIFI_6(R.string.network_info_wifi_std_6),
    WIFI_7(R.string.network_info_wifi_std_7),
    WIGIG(R.string.network_info_wifi_std_wigig),
    UNKNOWN(null),
}

enum class WifiSecurity(@param:StringRes val labelRes: Int?) {
    OPEN(R.string.network_info_wifi_sec_open),
    OWE(R.string.network_info_wifi_sec_owe),
    WEP(R.string.network_info_wifi_sec_wep),
    PSK(R.string.network_info_wifi_sec_psk),
    SAE(R.string.network_info_wifi_sec_sae),
    EAP(R.string.network_info_wifi_sec_eap),
    EAP_WPA3(R.string.network_info_wifi_sec_eap_wpa3),
    EAP_WPA3_192(R.string.network_info_wifi_sec_eap_wpa3_192),
    WAPI(R.string.network_info_wifi_sec_wapi),
    PASSPOINT(R.string.network_info_wifi_sec_passpoint),
    OSEN(R.string.network_info_wifi_sec_osen),
    UNKNOWN(null),
}

sealed interface WifiSsidState {
    data class Available(val ssid: String) : WifiSsidState
    data object NeedsLocationPermission : WifiSsidState
    data object LocationDisabled : WifiSsidState
    data object HiddenOrUnavailable : WifiSsidState
}

data class WifiBandChannel(
    val band: WifiBand,
    val channel: Int?,
    val frequencyMhz: Int,
)

data class Ipv6AddressInfo(
    val addressWithPrefix: String,
    val isTemporary: Boolean,
)

data class WifiDetailsSnapshot(
    val ssidState: WifiSsidState,
    val bandChannel: WifiBandChannel? = null,
    val generation: WifiGeneration = WifiGeneration.UNKNOWN,
    val txLinkSpeedMbps: Int? = null,
    val rxLinkSpeedMbps: Int? = null,
    val legacyLinkSpeedMbps: Int? = null,
    val security: WifiSecurity = WifiSecurity.UNKNOWN,
)

data class NetworkSnapshot(
    val isConnected: Boolean = false,
    val transports: List<NetworkTransport> = emptyList(),
    val internetStatus: InternetStatus = InternetStatus.OFFLINE,
    val isMetered: Boolean = false,
    val dataSaverState: DataSaverState = DataSaverState.DISABLED,
    val isVpnActive: Boolean = false,
    val isWifi: Boolean = false,
    val isCellular: Boolean = false,
    val isRoaming: Boolean = false,
    val wifiDetails: WifiDetailsSnapshot? = null,
    val interfaceName: String? = null,
    val downstreamKbps: Int = 0,
    val upstreamKbps: Int = 0,
    val signalStrengthDbm: Int? = null,
    val signalQuality: SignalQuality? = null,
    val mtu: Int = 0,
    val ipv4Addresses: List<String> = emptyList(),
    val ipv6Addresses: List<Ipv6AddressInfo> = emptyList(),
    val gateways: List<String> = emptyList(),
    val dnsServers: List<String> = emptyList(),
    val dnsDomains: String? = null,
    val privateDnsMode: PrivateDnsMode = PrivateDnsMode.OFF,
    val privateDnsHost: String? = null,
    val httpProxy: String? = null,
)

object NetworkInfoReader {

    private const val IFA_F_TEMPORARY = 0x01
    private const val INVALID_RSSI = -127
    // Matches WifiManager.UNKNOWN_SSID (public from API 30+)
    private const val UNKNOWN_SSID = "<unknown ssid>"

    fun hasLocationPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    fun createNetworkCallback(
        onUpdated: (NetworkCapabilities?, LinkProperties?) -> Unit,
    ): ConnectivityManager.NetworkCallback {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) {
                private var latestCaps: NetworkCapabilities? = null
                private var latestLink: LinkProperties? = null

                override fun onAvailable(network: Network) {
                    onUpdated(latestCaps, latestLink)
                }

                override fun onLost(network: Network) {
                    latestCaps = null
                    latestLink = null
                    onUpdated(null, null)
                }

                override fun onCapabilitiesChanged(
                    network: Network,
                    networkCapabilities: NetworkCapabilities,
                ) {
                    latestCaps = networkCapabilities
                    onUpdated(latestCaps, latestLink)
                }

                override fun onLinkPropertiesChanged(
                    network: Network,
                    linkProperties: LinkProperties,
                ) {
                    latestLink = linkProperties
                    onUpdated(latestCaps, latestLink)
                }
            }
        } else {
            object : ConnectivityManager.NetworkCallback() {
                private var latestCaps: NetworkCapabilities? = null
                private var latestLink: LinkProperties? = null

                override fun onAvailable(network: Network) {
                    onUpdated(latestCaps, latestLink)
                }

                override fun onLost(network: Network) {
                    latestCaps = null
                    latestLink = null
                    onUpdated(null, null)
                }

                override fun onCapabilitiesChanged(
                    network: Network,
                    networkCapabilities: NetworkCapabilities,
                ) {
                    latestCaps = networkCapabilities
                    onUpdated(latestCaps, latestLink)
                }

                override fun onLinkPropertiesChanged(
                    network: Network,
                    linkProperties: LinkProperties,
                ) {
                    latestLink = linkProperties
                    onUpdated(latestCaps, latestLink)
                }
            }
        }
    }

    fun readSnapshot(
        context: Context,
        cm: ConnectivityManager?,
        callbackCaps: NetworkCapabilities? = null,
        callbackLink: LinkProperties? = null,
    ): NetworkSnapshot {
        if (cm == null) return NetworkSnapshot()
        return runCatching {
            val dataSaverState = readDataSaverState(cm)
            val network = cm.activeNetwork ?: return NetworkSnapshot(dataSaverState = dataSaverState)
            val caps = callbackCaps ?: cm.getNetworkCapabilities(network)
                ?: return NetworkSnapshot(dataSaverState = dataSaverState)
            val link = callbackLink ?: cm.getLinkProperties(network)

            val transports = buildList {
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) add(NetworkTransport.WIFI)
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) add(NetworkTransport.CELLULAR)
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) add(NetworkTransport.ETHERNET)
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) add(NetworkTransport.VPN)
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH)) add(NetworkTransport.BLUETOOTH)
            }

            val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            val isValidated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            val isCaptivePortal = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
            val internetStatus = when {
                isValidated -> InternetStatus.VALIDATED
                isCaptivePortal -> InternetStatus.CAPTIVE_PORTAL
                hasInternet -> InternetStatus.UNVALIDATED
                else -> InternetStatus.LOCAL_ONLY
            }

            val isMetered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            val isVpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
            val isCellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
            val isRoaming = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING)

            val wifiInfo = if (isWifi && !isVpn) {
                resolveWifiInfo(context, caps)
            } else {
                null
            }
            val wifiDetails = if (isWifi && !isVpn) {
                readWifiDetails(context, wifiInfo)
            } else {
                null
            }

            val rawSignal = caps.signalStrength.takeIf { it != NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED }
                ?: wifiInfo?.rssi?.takeIf { it != INVALID_RSSI && it < 0 }
            val signalQuality = rawSignal?.let { dbm ->
                classifySignalQuality(dbm = dbm, isWifi = isWifi)
            }

            val ipv4 = link?.linkAddresses
                ?.mapNotNull { la ->
                    (la.address as? Inet4Address)?.hostAddress?.let { "$it/${la.prefixLength}" }
                }
                .orEmpty()

            val ipv6 = link?.linkAddresses
                ?.mapNotNull { la ->
                    val addr = la.address as? Inet6Address ?: return@mapNotNull null
                    if (addr.isLinkLocalAddress) return@mapNotNull null
                    val host = addr.hostAddress?.substringBefore('%') ?: return@mapNotNull null
                    val isTemp = (la.flags and IFA_F_TEMPORARY) != 0
                    Ipv6AddressInfo(
                        addressWithPrefix = "$host/${la.prefixLength}",
                        isTemporary = isTemp,
                    )
                }
                .orEmpty()

            val gateways = link?.routes
                ?.filter { it.isDefaultRoute && it.hasGateway() }
                ?.mapNotNull { it.gateway?.hostAddress?.substringBefore('%') }
                ?.distinct()
                .orEmpty()

            val dns = link?.dnsServers
                ?.mapNotNull { it.hostAddress?.substringBefore('%') }
                .orEmpty()

            val dnsDomains = link?.domains?.trim()?.takeIf { it.isNotEmpty() }

            val (privateDnsMode, privateDnsHost) = when {
                link == null -> PrivateDnsMode.UNAVAILABLE to null
                !link.isPrivateDnsActive -> PrivateDnsMode.OFF to null
                !link.privateDnsServerName.isNullOrBlank() ->
                    PrivateDnsMode.STRICT to link.privateDnsServerName
                else -> PrivateDnsMode.OPPORTUNISTIC to null
            }

            val httpProxy = link?.httpProxy?.let { proxy ->
                val pac = proxy.pacFileUrl
                when {
                    pac != null && pac != Uri.EMPTY -> pac.toString()
                    !proxy.host.isNullOrBlank() -> "${proxy.host}:${proxy.port}"
                    else -> null
                }
            }

            NetworkSnapshot(
                isConnected = true,
                transports = transports,
                internetStatus = internetStatus,
                isMetered = isMetered,
                dataSaverState = dataSaverState,
                isVpnActive = isVpn,
                isWifi = isWifi,
                isCellular = isCellular,
                isRoaming = isRoaming,
                wifiDetails = wifiDetails,
                interfaceName = link?.interfaceName,
                downstreamKbps = caps.linkDownstreamBandwidthKbps.coerceAtLeast(0),
                upstreamKbps = caps.linkUpstreamBandwidthKbps.coerceAtLeast(0),
                signalStrengthDbm = rawSignal,
                signalQuality = signalQuality,
                mtu = link?.mtu ?: 0,
                ipv4Addresses = ipv4,
                ipv6Addresses = ipv6,
                gateways = gateways,
                dnsServers = dns,
                dnsDomains = dnsDomains,
                privateDnsMode = privateDnsMode,
                privateDnsHost = privateDnsHost,
                httpProxy = httpProxy,
            )
        }.getOrDefault(NetworkSnapshot())
    }

    private fun readDataSaverState(cm: ConnectivityManager): DataSaverState =
        when (cm.restrictBackgroundStatus) {
            ConnectivityManager.RESTRICT_BACKGROUND_STATUS_ENABLED -> DataSaverState.ENABLED
            ConnectivityManager.RESTRICT_BACKGROUND_STATUS_WHITELISTED -> DataSaverState.WHITELISTED
            else -> DataSaverState.DISABLED
        }

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    private fun resolveWifiInfo(context: Context, caps: NetworkCapabilities): WifiInfo? {
        val fromTransport = caps.transportInfo as? WifiInfo
        if (fromTransport != null) return fromTransport
        // API 29-30 does not populate NetworkCapabilities.transportInfo for Wi-Fi
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            return runCatching { wm?.connectionInfo }.getOrNull()
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun readWifiDetails(context: Context, wifiInfo: WifiInfo?): WifiDetailsSnapshot {
        val hasPerm = hasLocationPermission(context)
        val locationOn = CellInfoReader.isLocationEnabled(context)

        val rawSsid = wifiInfo?.ssid?.takeIf {
            it.isNotBlank() && it != UNKNOWN_SSID
        }?.removeSurrounding("\"")?.takeIf { it.isNotBlank() }

        val ssidState = when {
            rawSsid != null -> WifiSsidState.Available(rawSsid)
            !hasPerm -> WifiSsidState.NeedsLocationPermission
            !locationOn -> WifiSsidState.LocationDisabled
            else -> WifiSsidState.HiddenOrUnavailable
        }

        val freq = wifiInfo?.frequency ?: 0
        val bandChannel = frequencyToBandAndChannel(freq)

        val generation = if (wifiInfo != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            mapWifiStandard(wifiInfo.wifiStandard)
        } else {
            WifiGeneration.UNKNOWN
        }

        val txSpeed = wifiInfo?.txLinkSpeedMbps?.takeIf { it > 0 }
        val rxSpeed = wifiInfo?.rxLinkSpeedMbps?.takeIf { it > 0 }
        val legacySpeed = if (txSpeed == null && rxSpeed == null) {
            wifiInfo?.linkSpeed?.takeIf { it > 0 }
        } else {
            null
        }

        val security = if (wifiInfo != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            mapWifiSecurity(wifiInfo.currentSecurityType)
        } else {
            WifiSecurity.UNKNOWN
        }

        return WifiDetailsSnapshot(
            ssidState = ssidState,
            bandChannel = bandChannel,
            generation = generation,
            txLinkSpeedMbps = txSpeed,
            rxLinkSpeedMbps = rxSpeed,
            legacyLinkSpeedMbps = legacySpeed,
            security = security,
        )
    }

    private fun mapWifiStandard(standard: Int): WifiGeneration {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            standard == ScanResult.WIFI_STANDARD_11BE
        ) {
            return WifiGeneration.WIFI_7
        }
        return when (standard) {
            ScanResult.WIFI_STANDARD_LEGACY -> WifiGeneration.LEGACY
            ScanResult.WIFI_STANDARD_11N -> WifiGeneration.WIFI_4
            ScanResult.WIFI_STANDARD_11AC -> WifiGeneration.WIFI_5
            ScanResult.WIFI_STANDARD_11AX -> WifiGeneration.WIFI_6
            ScanResult.WIFI_STANDARD_11AD -> WifiGeneration.WIGIG
            else -> WifiGeneration.UNKNOWN
        }
    }

    private fun mapWifiSecurity(securityType: Int): WifiSecurity = when (securityType) {
        WifiInfo.SECURITY_TYPE_OPEN -> WifiSecurity.OPEN
        WifiInfo.SECURITY_TYPE_OWE -> WifiSecurity.OWE
        WifiInfo.SECURITY_TYPE_WEP -> WifiSecurity.WEP
        WifiInfo.SECURITY_TYPE_PSK -> WifiSecurity.PSK
        WifiInfo.SECURITY_TYPE_SAE -> WifiSecurity.SAE
        WifiInfo.SECURITY_TYPE_EAP -> WifiSecurity.EAP
        WifiInfo.SECURITY_TYPE_EAP_WPA3_ENTERPRISE -> WifiSecurity.EAP_WPA3
        WifiInfo.SECURITY_TYPE_EAP_WPA3_ENTERPRISE_192_BIT -> WifiSecurity.EAP_WPA3_192
        WifiInfo.SECURITY_TYPE_WAPI_PSK, WifiInfo.SECURITY_TYPE_WAPI_CERT -> WifiSecurity.WAPI
        WifiInfo.SECURITY_TYPE_PASSPOINT_R1_R2, WifiInfo.SECURITY_TYPE_PASSPOINT_R3 -> WifiSecurity.PASSPOINT
        WifiInfo.SECURITY_TYPE_OSEN -> WifiSecurity.OSEN
        else -> WifiSecurity.UNKNOWN
    }

    fun frequencyToBandAndChannel(freqMhz: Int): WifiBandChannel? = when (freqMhz) {
        in 2412..2484 -> WifiBandChannel(
            band = WifiBand.BAND_24_GHZ,
            channel = if (freqMhz == 2484) 14 else (freqMhz - 2407) / 5,
            frequencyMhz = freqMhz,
        )
        in 5170..5895 -> WifiBandChannel(
            band = WifiBand.BAND_5_GHZ,
            channel = (freqMhz - 5000) / 5,
            frequencyMhz = freqMhz,
        )
        5935 -> WifiBandChannel(
            band = WifiBand.BAND_6_GHZ,
            channel = 2,
            frequencyMhz = freqMhz,
        )
        in 5955..7115 -> WifiBandChannel(
            band = WifiBand.BAND_6_GHZ,
            channel = (freqMhz - 5950) / 5,
            frequencyMhz = freqMhz,
        )
        in 58320..70200 -> WifiBandChannel(
            band = WifiBand.BAND_60_GHZ,
            channel = (freqMhz - 56160) / 2160,
            frequencyMhz = freqMhz,
        )
        else -> null
    }

    fun classifySignalQuality(dbm: Int, isWifi: Boolean): SignalQuality = if (isWifi) {
        when {
            dbm >= -50 -> SignalQuality.EXCELLENT
            dbm >= -60 -> SignalQuality.GOOD
            dbm >= -70 -> SignalQuality.FAIR
            dbm >= -80 -> SignalQuality.POOR
            else -> SignalQuality.WEAK
        }
    } else {
        when {
            dbm >= -80 -> SignalQuality.EXCELLENT
            dbm >= -90 -> SignalQuality.GOOD
            dbm >= -100 -> SignalQuality.FAIR
            dbm >= -110 -> SignalQuality.POOR
            else -> SignalQuality.WEAK
        }
    }

    fun formatBandwidthValue(context: Context, kbps: Int): String = when {
        kbps <= 0 -> context.getString(R.string.network_info_unavailable)
        kbps >= 1_000_000 -> context.getString(
            R.string.network_info_bandwidth_gbps,
            String.format(Locale.ENGLISH, "%.2f", kbps / 1_000_000.0),
        )
        kbps >= 1_000 -> context.getString(
            R.string.network_info_bandwidth_mbps,
            String.format(Locale.ENGLISH, "%.1f", kbps / 1_000.0),
        )
        else -> context.getString(R.string.network_info_bandwidth_kbps, kbps)
    }

    fun formatCopyAllText(context: Context, snapshot: NetworkSnapshot): String = buildString {
        val transportText = if (snapshot.transports.isEmpty()) {
            if (snapshot.isConnected) {
                context.getString(R.string.network_info_transport_connected)
            } else {
                context.getString(R.string.network_info_transport_offline)
            }
        } else {
            snapshot.transports.joinToString(" + ") { context.getString(it.labelRes) }
        }
        appendLine("${context.getString(R.string.network_info_transport)}: $transportText")
        appendLine("${context.getString(R.string.network_info_status)}: ${context.getString(snapshot.internetStatus.labelRes)}")
        appendLine("${context.getString(R.string.network_info_data_saver)}: ${context.getString(snapshot.dataSaverState.labelRes)}")

        if (!snapshot.isConnected) return@buildString

        val meteredText = when {
            snapshot.isMetered && snapshot.isWifi -> context.getString(R.string.network_info_metered_wifi_hint)
            snapshot.isMetered -> context.getString(R.string.network_info_metered_yes)
            else -> context.getString(R.string.network_info_metered_no)
        }
        appendLine("${context.getString(R.string.network_info_metered)}: $meteredText")

        val vpnText = if (snapshot.isVpnActive) {
            context.getString(R.string.network_info_vpn_active)
        } else {
            context.getString(R.string.network_info_vpn_inactive)
        }
        appendLine("${context.getString(R.string.network_info_vpn)}: $vpnText")

        if (snapshot.isCellular) {
            val roamingText = if (snapshot.isRoaming) {
                context.getString(R.string.network_info_roaming_yes)
            } else {
                context.getString(R.string.network_info_roaming_no)
            }
            appendLine("${context.getString(R.string.network_info_roaming)}: $roamingText")
        }

        snapshot.wifiDetails?.let { wifi ->
            if (wifi.ssidState is WifiSsidState.Available) {
                appendLine("${context.getString(R.string.network_info_wifi_ssid)}: ${wifi.ssidState.ssid}")
            }
            wifi.bandChannel?.let { bc ->
                val bandText = context.getString(bc.band.labelRes)
                val formatted = if (bc.channel != null) {
                    context.getString(R.string.network_info_wifi_band_channel_format, bandText, bc.channel, bc.frequencyMhz)
                } else {
                    context.getString(R.string.network_info_wifi_band_only_format, bandText, bc.frequencyMhz)
                }
                appendLine("${context.getString(R.string.network_info_wifi_band_channel)}: $formatted")
            }
            wifi.generation.labelRes?.let { res ->
                appendLine("${context.getString(R.string.network_info_wifi_standard)}: ${context.getString(res)}")
            }
            formatWifiLinkSpeed(context, wifi)?.let { speed ->
                appendLine("${context.getString(R.string.network_info_wifi_link_speed)}: $speed")
            }
            wifi.security.labelRes?.let { res ->
                appendLine("${context.getString(R.string.network_info_wifi_security)}: ${context.getString(res)}")
            }
        }

        snapshot.interfaceName?.takeIf { it.isNotBlank() }?.let {
            appendLine("${context.getString(R.string.network_info_interface)}: $it")
        }

        val bwText = context.getString(
            R.string.network_info_bandwidth_format,
            formatBandwidthValue(context, snapshot.downstreamKbps),
            formatBandwidthValue(context, snapshot.upstreamKbps),
        )
        appendLine("${context.getString(R.string.network_info_bandwidth)}: $bwText")

        if (snapshot.signalStrengthDbm != null && snapshot.signalQuality != null) {
            val qualityText = context.getString(signalQualityLabelRes(snapshot.signalQuality))
            val signalText = context.getString(
                R.string.network_info_signal_dbm_quality,
                snapshot.signalStrengthDbm,
                qualityText,
            )
            appendLine("${context.getString(R.string.network_info_signal)}: $signalText")
        }

        if (snapshot.mtu > 0) {
            appendLine("${context.getString(R.string.network_info_mtu)}: ${context.getString(R.string.network_info_mtu_bytes, snapshot.mtu)}")
        }

        if (snapshot.ipv4Addresses.isNotEmpty()) {
            appendLine("${context.getString(R.string.network_info_ipv4)}: ${snapshot.ipv4Addresses.joinToString(", ")}")
        }
        if (snapshot.ipv6Addresses.isNotEmpty()) {
            val v6 = snapshot.ipv6Addresses.joinToString(", ") { entry ->
                if (entry.isTemporary) {
                    context.getString(R.string.network_info_ipv6_temporary, entry.addressWithPrefix)
                } else {
                    entry.addressWithPrefix
                }
            }
            appendLine("${context.getString(R.string.network_info_ipv6)}: $v6")
        }
        if (snapshot.gateways.isNotEmpty()) {
            appendLine("${context.getString(R.string.network_info_gateway)}: ${snapshot.gateways.joinToString(", ")}")
        }
        if (snapshot.dnsServers.isNotEmpty()) {
            appendLine("${context.getString(R.string.network_info_dns)}: ${snapshot.dnsServers.joinToString(", ")}")
        }
        snapshot.dnsDomains?.let {
            appendLine("${context.getString(R.string.network_info_dns_domains)}: $it")
        }
        appendLine("${context.getString(R.string.network_info_private_dns)}: ${formatPrivateDns(context, snapshot)}")
        snapshot.httpProxy?.let {
            appendLine("${context.getString(R.string.network_info_proxy)}: $it")
        }
    }.trim()

    fun formatWifiLinkSpeed(context: Context, wifi: WifiDetailsSnapshot): String? = when {
        wifi.txLinkSpeedMbps != null && wifi.rxLinkSpeedMbps != null ->
            context.getString(R.string.network_info_wifi_link_speed_tx_rx, wifi.txLinkSpeedMbps, wifi.rxLinkSpeedMbps)
        wifi.txLinkSpeedMbps != null ->
            context.getString(R.string.network_info_wifi_link_speed_single, wifi.txLinkSpeedMbps)
        wifi.rxLinkSpeedMbps != null ->
            context.getString(R.string.network_info_wifi_link_speed_single, wifi.rxLinkSpeedMbps)
        wifi.legacyLinkSpeedMbps != null ->
            context.getString(R.string.network_info_wifi_link_speed_single, wifi.legacyLinkSpeedMbps)
        else -> null
    }

    fun formatPrivateDns(context: Context, snapshot: NetworkSnapshot): String = when (snapshot.privateDnsMode) {
        PrivateDnsMode.UNAVAILABLE -> context.getString(R.string.network_info_unavailable)
        PrivateDnsMode.OFF -> context.getString(R.string.network_info_private_dns_off)
        PrivateDnsMode.STRICT -> context.getString(
            R.string.network_info_private_dns_strict,
            snapshot.privateDnsHost.orEmpty(),
        )
        PrivateDnsMode.OPPORTUNISTIC -> context.getString(R.string.network_info_private_dns_opportunistic)
    }

    @StringRes
    fun signalQualityLabelRes(quality: SignalQuality): Int = when (quality) {
        SignalQuality.EXCELLENT -> R.string.network_info_signal_excellent
        SignalQuality.GOOD -> R.string.network_info_signal_good
        SignalQuality.FAIR -> R.string.network_info_signal_fair
        SignalQuality.POOR -> R.string.network_info_signal_poor
        SignalQuality.WEAK -> R.string.network_info_signal_weak
    }
}
