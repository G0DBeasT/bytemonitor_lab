package com.godbeast.datamonitor.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.ui.components.SettingsGroup
import com.godbeast.datamonitor.ui.components.SettingsItem
import java.net.Inet4Address
import java.net.Inet6Address
import java.util.Locale

private data class NetworkSnapshot(
    val isConnected: Boolean = false,
    val transportLabel: String = "Offline",
    val internetStatus: String = "No active network",
    val isMetered: Boolean = false,
    val isVpnActive: Boolean = false,
    val isCellular: Boolean = false,
    val isRoaming: Boolean = false,
    val interfaceName: String? = null,
    val downstreamKbps: Int = 0,
    val upstreamKbps: Int = 0,
    val signalStrengthDbm: Int? = null,
    val mtu: Int = 0,
    val ipv4Addresses: List<String> = emptyList(),
    val ipv6Addresses: List<String> = emptyList(),
    val dnsServers: List<String> = emptyList(),
    val privateDnsLabel: String = "Off",
)

private fun readNetworkSnapshot(cm: ConnectivityManager?): NetworkSnapshot {
    if (cm == null) return NetworkSnapshot()
    return runCatching {
        val network = cm.activeNetwork ?: return NetworkSnapshot()
        val caps = cm.getNetworkCapabilities(network) ?: return NetworkSnapshot()
        val link = cm.getLinkProperties(network)

        val transports = buildList {
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) add("Wi-Fi")
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) add("Cellular")
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) add("Ethernet")
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) add("VPN")
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH)) add("Bluetooth")
        }
        val transportLabel = if (transports.isEmpty()) "Connected" else transports.joinToString(" + ")

        val hasInternet = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val isValidated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val isCaptivePortal = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
        val internetStatus = when {
            isValidated -> "Connected & validated"
            isCaptivePortal -> "Sign-in required (captive portal)"
            hasInternet -> "Connected (unvalidated)"
            else -> "Local network only"
        }

        val isMetered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        val isVpn = caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
        val isCellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
        val isRoaming = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_ROAMING)

        val signal = caps.signalStrength.takeIf { it != NetworkCapabilities.SIGNAL_STRENGTH_UNSPECIFIED }

        val ipv4 = link?.linkAddresses
            ?.mapNotNull { la -> (la.address as? Inet4Address)?.hostAddress?.let { "$it/${la.prefixLength}" } }
            .orEmpty()
        val ipv6 = link?.linkAddresses
            ?.mapNotNull { la ->
                val addr = la.address as? Inet6Address ?: return@mapNotNull null
                if (addr.isLinkLocalAddress) null else addr.hostAddress?.substringBefore('%')
            }
            .orEmpty()
        val dns = link?.dnsServers?.mapNotNull { it.hostAddress }.orEmpty()
        val privateDns = when {
            link == null -> "Unavailable"
            !link.isPrivateDnsActive -> "Off"
            !link.privateDnsServerName.isNullOrBlank() -> "Strict (${link.privateDnsServerName})"
            else -> "Automatic (Opportunistic)"
        }

        NetworkSnapshot(
            isConnected = true,
            transportLabel = transportLabel,
            internetStatus = internetStatus,
            isMetered = isMetered,
            isVpnActive = isVpn,
            isCellular = isCellular,
            isRoaming = isRoaming,
            interfaceName = link?.interfaceName,
            downstreamKbps = caps.linkDownstreamBandwidthKbps.coerceAtLeast(0),
            upstreamKbps = caps.linkUpstreamBandwidthKbps.coerceAtLeast(0),
            signalStrengthDbm = signal,
            mtu = link?.mtu ?: 0,
            ipv4Addresses = ipv4,
            ipv6Addresses = ipv6,
            dnsServers = dns,
            privateDnsLabel = privateDns,
        )
    }.getOrDefault(NetworkSnapshot())
}

private fun formatBandwidth(kbps: Int): String = when {
    kbps <= 0 -> "Unavailable"
    kbps >= 1_000_000 -> String.format(Locale.ENGLISH, "%.2f Gbps", kbps / 1_000_000.0)
    kbps >= 1_000 -> String.format(Locale.ENGLISH, "%.1f Mbps", kbps / 1_000.0)
    else -> "$kbps Kbps"
}

private fun copyToClipboard(context: Context, label: String, value: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
    Toast.makeText(context, context.getString(R.string.toast_copied_value, label), Toast.LENGTH_SHORT).show()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NetworkInfoScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val cm = remember(context) {
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    }
    var snapshot by remember { mutableStateOf(readNetworkSnapshot(cm)) }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    DisposableEffect(cm) {
        if (cm == null) {
            onDispose { }
        } else {
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    snapshot = readNetworkSnapshot(cm)
                }

                override fun onLost(network: Network) {
                    snapshot = readNetworkSnapshot(cm)
                }

                override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                    snapshot = readNetworkSnapshot(cm)
                }

                override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
                    snapshot = readNetworkSnapshot(cm)
                }
            }
            val registered = runCatching { cm.registerDefaultNetworkCallback(callback) }.isSuccess
            onDispose {
                if (registered) {
                    runCatching { cm.unregisterNetworkCallback(callback) }
                }
            }
        }
    }

    BackHandler { onBack() }

    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.settings_network_info_title),
                        fontWeight = FontWeight.Black,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                },
                windowInsets = WindowInsets.statusBars,
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceColorAtElevation(3.dp),
                ),
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(padding)
                .consumeWindowInsets(padding)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        ) {
            SettingsGroup(
                title = stringResource(R.string.network_info_section_connection),
                icon = Icons.Outlined.Router,
                isFirstGroup = true,
            ) {
                item { position ->
                    SettingsItem(
                        icon = if (snapshot.isConnected) Icons.Rounded.Wifi else Icons.Rounded.WifiOff,
                        title = stringResource(R.string.network_info_transport),
                        subtitle = snapshot.transportLabel,
                        position = position,
                    )
                }
                item { position ->
                    SettingsItem(
                        icon = Icons.Rounded.CheckCircleOutline,
                        title = stringResource(R.string.network_info_status),
                        subtitle = snapshot.internetStatus,
                        position = position,
                    )
                }
                if (snapshot.isConnected) {
                    item { position ->
                        SettingsItem(
                            icon = Icons.Rounded.DataUsage,
                            title = stringResource(R.string.network_info_metered),
                            subtitle = if (snapshot.isMetered) "Metered" else "Unmetered",
                            position = position,
                        )
                    }
                    item { position ->
                        SettingsItem(
                            icon = Icons.Rounded.VpnKey,
                            title = stringResource(R.string.network_info_vpn),
                            subtitle = if (snapshot.isVpnActive) "Active" else "Inactive",
                            position = position,
                        )
                    }
                    if (snapshot.isCellular) {
                        item { position ->
                            SettingsItem(
                                icon = Icons.Rounded.CellTower,
                                title = stringResource(R.string.network_info_roaming),
                                subtitle = if (snapshot.isRoaming) "Roaming" else "Home network",
                                position = position,
                            )
                        }
                    }
                }
            }

            if (snapshot.isConnected) {
                SettingsGroup(
                    title = stringResource(R.string.network_info_section_link),
                    icon = Icons.Outlined.Speed,
                ) {
                    val iface = snapshot.interfaceName
                    if (!iface.isNullOrBlank()) {
                        item { position ->
                            SettingsItem(
                                icon = Icons.Rounded.SettingsEthernet,
                                title = stringResource(R.string.network_info_interface),
                                subtitle = iface,
                                position = position,
                            )
                        }
                    }
                    item { position ->
                        SettingsItem(
                            icon = Icons.Rounded.SwapVert,
                            title = stringResource(R.string.network_info_bandwidth),
                            subtitle = "Down ${formatBandwidth(snapshot.downstreamKbps)} • Up ${formatBandwidth(snapshot.upstreamKbps)}",
                            position = position,
                        )
                    }
                    val signalDbm = snapshot.signalStrengthDbm
                    if (signalDbm != null) {
                        item { position ->
                            SettingsItem(
                                icon = Icons.Rounded.SignalCellularAlt,
                                title = stringResource(R.string.network_info_signal),
                                subtitle = "$signalDbm dBm",
                                position = position,
                            )
                        }
                    }
                    if (snapshot.mtu > 0) {
                        item { position ->
                            SettingsItem(
                                icon = Icons.Rounded.Tune,
                                title = stringResource(R.string.network_info_mtu),
                                subtitle = "${snapshot.mtu} bytes",
                                position = position,
                            )
                        }
                    }
                }

                SettingsGroup(
                    title = stringResource(R.string.network_info_section_ip_dns),
                    icon = Icons.Outlined.Dns,
                ) {
                    val ipv4Value = snapshot.ipv4Addresses.joinToString("\n").ifBlank { "Unavailable" }
                    item { position ->
                        SettingsItem(
                            icon = Icons.Rounded.Language,
                            title = stringResource(R.string.network_info_ipv4),
                            subtitle = ipv4Value,
                            onClick = if (snapshot.ipv4Addresses.isNotEmpty()) {
                                { copyToClipboard(context, "IPv4", snapshot.ipv4Addresses.first()) }
                            } else null,
                            trailingIcon = if (snapshot.ipv4Addresses.isNotEmpty()) Icons.Rounded.ContentCopy else null,
                            position = position,
                        )
                    }
                    if (snapshot.ipv6Addresses.isNotEmpty()) {
                        val ipv6Value = snapshot.ipv6Addresses.joinToString("\n")
                        item { position ->
                            SettingsItem(
                                icon = Icons.Rounded.Public,
                                title = stringResource(R.string.network_info_ipv6),
                                subtitle = ipv6Value,
                                onClick = { copyToClipboard(context, "IPv6", snapshot.ipv6Addresses.first()) },
                                trailingIcon = Icons.Rounded.ContentCopy,
                                position = position,
                            )
                        }
                    }
                    val dnsValue = snapshot.dnsServers.joinToString("\n").ifBlank { "Unavailable" }
                    item { position ->
                        SettingsItem(
                            icon = Icons.Rounded.Dns,
                            title = stringResource(R.string.network_info_dns),
                            subtitle = dnsValue,
                            onClick = if (snapshot.dnsServers.isNotEmpty()) {
                                { copyToClipboard(context, "DNS", snapshot.dnsServers.joinToString(", ")) }
                            } else null,
                            trailingIcon = if (snapshot.dnsServers.isNotEmpty()) Icons.Rounded.ContentCopy else null,
                            position = position,
                        )
                    }
                    item { position ->
                        SettingsItem(
                            icon = Icons.Rounded.Security,
                            title = stringResource(R.string.network_info_private_dns),
                            subtitle = snapshot.privateDnsLabel,
                            position = position,
                        )
                    }
                }
            }
        }
    }
}
