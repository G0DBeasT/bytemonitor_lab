package com.godbeast.datamonitor.data.network

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.ScanResult
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import com.godbeast.datamonitor.data.network.NetworkInfoReader.classifySignalQuality
import com.godbeast.datamonitor.data.network.NetworkInfoReader.frequencyToBandAndChannel
import com.godbeast.datamonitor.data.network.NetworkInfoReader.hasLocationPermission
import java.net.Inet4Address
import java.net.Inet6Address

internal object NetworkSnapshotMapper {
    private const val IFA_F_TEMPORARY = 0x01
    private const val INVALID_RSSI = -127
    // Matches WifiManager.UNKNOWN_SSID (public from API 30+)
    private const val UNKNOWN_SSID = "<unknown ssid>"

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
}
