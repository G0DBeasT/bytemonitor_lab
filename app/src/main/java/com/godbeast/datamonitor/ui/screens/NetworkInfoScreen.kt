package com.godbeast.datamonitor.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.AltRoute
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DataSaverOn
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Domain
import androidx.compose.material.icons.rounded.Http
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SettingsEthernet
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.network.NetworkInfoReader
import com.godbeast.datamonitor.data.network.NetworkSnapshot
import com.godbeast.datamonitor.data.network.NetworkTransport
import com.godbeast.datamonitor.data.network.WifiSsidState
import com.godbeast.datamonitor.ui.components.SettingsGroup
import com.godbeast.datamonitor.ui.components.SettingsItem

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NetworkInfoScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val cm = remember(context) {
        context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    }
    var latestCaps by remember { mutableStateOf<NetworkCapabilities?>(null) }
    var latestLink by remember { mutableStateOf<LinkProperties?>(null) }
    var snapshot by remember { mutableStateOf(NetworkInfoReader.readSnapshot(context, cm)) }
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    val refreshSnapshot = remember(context, cm) {
        { caps: NetworkCapabilities?, link: LinkProperties? ->
            snapshot = NetworkInfoReader.readSnapshot(context, cm, caps, link)
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        refreshSnapshot(latestCaps, latestLink)
    }

    DisposableEffect(lifecycleOwner, cm) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshSnapshot(latestCaps, latestLink)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(cm) {
        if (cm == null) {
            onDispose { }
        } else {
            val mainHandler = Handler(Looper.getMainLooper())
            val callback = NetworkInfoReader.createNetworkCallback { caps, link ->
                latestCaps = caps
                latestLink = link
                refreshSnapshot(caps, link)
            }
            val registered = runCatching {
                cm.registerDefaultNetworkCallback(callback, mainHandler)
            }.isSuccess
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
                actions = {
                    IconButton(onClick = { refreshSnapshot(latestCaps, latestLink) }) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.cd_network_info_refresh),
                        )
                    }
                    val copyAllLabel = stringResource(R.string.network_info_copy_all_label)
                    IconButton(
                        onClick = {
                            val summary = NetworkInfoReader.formatCopyAllText(context, snapshot)
                            copyToClipboard(
                                context = context,
                                label = copyAllLabel,
                                value = summary,
                            )
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = stringResource(R.string.cd_network_info_copy_all),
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
                .padding(top = 8.dp, bottom = 24.dp),
        ) {
            // 1. Connection
            SettingsGroup(
                title = stringResource(R.string.network_info_section_connection),
                icon = Icons.Outlined.Router,
                isFirstGroup = true,
            ) {
                item { position ->
                    val transportLabel = if (snapshot.transports.isEmpty()) {
                        if (snapshot.isConnected) {
                            stringResource(R.string.network_info_transport_connected)
                        } else {
                            stringResource(R.string.network_info_transport_offline)
                        }
                    } else {
                        snapshot.transports.map { stringResource(it.labelRes) }.joinToString(" + ")
                    }
                    SettingsItem(
                        icon = transportIcon(snapshot),
                        title = stringResource(R.string.network_info_transport),
                        subtitle = transportLabel,
                        position = position,
                    )
                }
                item { position ->
                    SettingsItem(
                        icon = Icons.Rounded.CheckCircleOutline,
                        title = stringResource(R.string.network_info_status),
                        subtitle = stringResource(snapshot.internetStatus.labelRes),
                        position = position,
                    )
                }
                item { position ->
                    SettingsItem(
                        icon = Icons.Rounded.DataSaverOn,
                        title = stringResource(R.string.network_info_data_saver),
                        subtitle = stringResource(snapshot.dataSaverState.labelRes),
                        position = position,
                    )
                }
                if (snapshot.isConnected) {
                    item { position ->
                        val meteredLabel = when {
                            snapshot.isMetered && snapshot.isWifi ->
                                stringResource(R.string.network_info_metered_wifi_hint)
                            snapshot.isMetered ->
                                stringResource(R.string.network_info_metered_yes)
                            else ->
                                stringResource(R.string.network_info_metered_no)
                        }
                        SettingsItem(
                            icon = Icons.Rounded.DataUsage,
                            title = stringResource(R.string.network_info_metered),
                            subtitle = meteredLabel,
                            position = position,
                        )
                    }
                    item { position ->
                        val vpnLabel = if (snapshot.isVpnActive) {
                            stringResource(R.string.network_info_vpn_active_note)
                        } else {
                            stringResource(R.string.network_info_vpn_inactive)
                        }
                        SettingsItem(
                            icon = Icons.Rounded.VpnKey,
                            title = stringResource(R.string.network_info_vpn),
                            subtitle = vpnLabel,
                            position = position,
                        )
                    }
                    if (snapshot.isCellular) {
                        item { position ->
                            SettingsItem(
                                icon = Icons.Rounded.CellTower,
                                title = stringResource(R.string.network_info_roaming),
                                subtitle = stringResource(
                                    if (snapshot.isRoaming) {
                                        R.string.network_info_roaming_yes
                                    } else {
                                        R.string.network_info_roaming_no
                                    },
                                ),
                                position = position,
                            )
                        }
                    }
                }
            }

            // 2. Wi-Fi (only when connected to Wi-Fi and not masked by VPN)
            val wifi = snapshot.wifiDetails
            if (snapshot.isConnected && wifi != null) {
                SettingsGroup(
                    title = stringResource(R.string.network_info_section_wifi),
                    icon = Icons.Outlined.Wifi,
                ) {
                    item { position ->
                        val ssidTitle = stringResource(R.string.network_info_wifi_ssid)
                        when (val state = wifi.ssidState) {
                            is WifiSsidState.Available -> SettingsItem(
                                icon = Icons.Rounded.Wifi,
                                title = ssidTitle,
                                subtitle = state.ssid,
                                trailingIcon = Icons.Rounded.ContentCopy,
                                onClick = { copyToClipboard(context, ssidTitle, state.ssid) },
                                position = position,
                            )
                            WifiSsidState.NeedsLocationPermission -> SettingsItem(
                                icon = Icons.Rounded.Wifi,
                                title = ssidTitle,
                                subtitle = stringResource(R.string.network_info_wifi_needs_location_perm),
                                onClick = {
                                    locationPermissionLauncher.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                                },
                                position = position,
                            )
                            WifiSsidState.LocationDisabled -> SettingsItem(
                                icon = Icons.Rounded.Wifi,
                                title = ssidTitle,
                                subtitle = stringResource(R.string.network_info_wifi_turn_on_location),
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                                    }
                                },
                                position = position,
                            )
                            WifiSsidState.HiddenOrUnavailable -> SettingsItem(
                                icon = Icons.Rounded.Wifi,
                                title = ssidTitle,
                                subtitle = stringResource(R.string.network_info_wifi_hidden_or_unavailable),
                                position = position,
                            )
                        }
                    }
                    wifi.bandChannel?.let { bc ->
                        item { position ->
                            val bandText = stringResource(bc.band.labelRes)
                            val bandValue = if (bc.channel != null) {
                                stringResource(
                                    R.string.network_info_wifi_band_channel_format,
                                    bandText,
                                    bc.channel,
                                    bc.frequencyMhz,
                                )
                            } else {
                                stringResource(
                                    R.string.network_info_wifi_band_only_format,
                                    bandText,
                                    bc.frequencyMhz,
                                )
                            }
                            SettingsItem(
                                icon = Icons.Rounded.Tune,
                                title = stringResource(R.string.network_info_wifi_band_channel),
                                subtitle = bandValue,
                                position = position,
                            )
                        }
                    }
                    wifi.generation.labelRes?.let { stdRes ->
                        item { position ->
                            SettingsItem(
                                icon = Icons.Rounded.Wifi,
                                title = stringResource(R.string.network_info_wifi_standard),
                                subtitle = stringResource(stdRes),
                                position = position,
                            )
                        }
                    }
                    NetworkInfoReader.formatWifiLinkSpeed(context, wifi)?.let { linkSpeed ->
                        item { position ->
                            SettingsItem(
                                icon = Icons.Rounded.Speed,
                                title = stringResource(R.string.network_info_wifi_link_speed),
                                subtitle = linkSpeed,
                                position = position,
                            )
                        }
                    }
                    wifi.security.labelRes?.let { secRes ->
                        item { position ->
                            SettingsItem(
                                icon = Icons.Rounded.Lock,
                                title = stringResource(R.string.network_info_wifi_security),
                                subtitle = stringResource(secRes),
                                position = position,
                            )
                        }
                    }
                }
            }

            if (snapshot.isConnected) {
                // 3. Link & Signal
                SettingsGroup(
                    title = stringResource(R.string.network_info_section_link),
                    icon = Icons.Outlined.Speed,
                ) {
                    val iface = snapshot.interfaceName
                    if (!iface.isNullOrBlank()) {
                        item { position ->
                            val title = stringResource(R.string.network_info_interface)
                            SettingsItem(
                                icon = Icons.Rounded.SettingsEthernet,
                                title = title,
                                subtitle = iface,
                                trailingIcon = Icons.Rounded.ContentCopy,
                                onClick = { copyToClipboard(context, title, iface) },
                                position = position,
                            )
                        }
                    }
                    item { position ->
                        val bwValue = stringResource(
                            R.string.network_info_bandwidth_format,
                            NetworkInfoReader.formatBandwidthValue(context, snapshot.downstreamKbps),
                            NetworkInfoReader.formatBandwidthValue(context, snapshot.upstreamKbps),
                        )
                        SettingsItem(
                            icon = Icons.Rounded.SwapVert,
                            title = stringResource(R.string.network_info_bandwidth),
                            subtitle = bwValue,
                            position = position,
                        )
                    }
                    val signalDbm = snapshot.signalStrengthDbm
                    val signalQuality = snapshot.signalQuality
                    if (signalDbm != null && signalQuality != null) {
                        item { position ->
                            val qualityLabel = stringResource(
                                NetworkInfoReader.signalQualityLabelRes(signalQuality),
                            )
                            SettingsItem(
                                icon = Icons.Rounded.SignalCellularAlt,
                                title = stringResource(R.string.network_info_signal),
                                subtitle = stringResource(
                                    R.string.network_info_signal_dbm_quality,
                                    signalDbm,
                                    qualityLabel,
                                ),
                                position = position,
                            )
                        }
                    }
                    if (snapshot.mtu > 0) {
                        item { position ->
                            SettingsItem(
                                icon = Icons.Rounded.Tune,
                                title = stringResource(R.string.network_info_mtu),
                                subtitle = stringResource(R.string.network_info_mtu_bytes, snapshot.mtu),
                                position = position,
                            )
                        }
                    }
                }

                // 4. IP & DNS
                SettingsGroup(
                    title = stringResource(R.string.network_info_section_ip_dns),
                    icon = Icons.Outlined.Dns,
                ) {
                    item { position ->
                        val unavailable = stringResource(R.string.network_info_unavailable)
                        val ipv4Title = stringResource(R.string.network_info_ipv4)
                        val ipv4Value = snapshot.ipv4Addresses.joinToString("\n").ifBlank { unavailable }
                        SettingsItem(
                            icon = Icons.Rounded.Language,
                            title = ipv4Title,
                            subtitle = ipv4Value,
                            trailingIcon = if (snapshot.ipv4Addresses.isNotEmpty()) Icons.Rounded.ContentCopy else null,
                            onClick = if (snapshot.ipv4Addresses.isNotEmpty()) {
                                { copyToClipboard(context, ipv4Title, ipv4Value) }
                            } else {
                                null
                            },
                            position = position,
                        )
                    }
                    if (snapshot.ipv6Addresses.isNotEmpty()) {
                        item { position ->
                            val ipv6Title = stringResource(R.string.network_info_ipv6)
                            val ipv6Display = snapshot.ipv6Addresses.map { entry ->
                                if (entry.isTemporary) {
                                    stringResource(R.string.network_info_ipv6_temporary, entry.addressWithPrefix)
                                } else {
                                    entry.addressWithPrefix
                                }
                            }.joinToString("\n")
                            val ipv6Copy = snapshot.ipv6Addresses.joinToString("\n") { it.addressWithPrefix }
                            SettingsItem(
                                icon = Icons.Rounded.Public,
                                title = ipv6Title,
                                subtitle = ipv6Display,
                                trailingIcon = Icons.Rounded.ContentCopy,
                                onClick = { copyToClipboard(context, ipv6Title, ipv6Copy) },
                                position = position,
                            )
                        }
                    }
                    if (snapshot.gateways.isNotEmpty()) {
                        item { position ->
                            val gatewayTitle = stringResource(R.string.network_info_gateway)
                            val gatewayValue = snapshot.gateways.joinToString("\n")
                            SettingsItem(
                                icon = Icons.AutoMirrored.Rounded.AltRoute,
                                title = gatewayTitle,
                                subtitle = gatewayValue,
                                trailingIcon = Icons.Rounded.ContentCopy,
                                onClick = { copyToClipboard(context, gatewayTitle, gatewayValue) },
                                position = position,
                            )
                        }
                    }
                    item { position ->
                        val unavailable = stringResource(R.string.network_info_unavailable)
                        val dnsTitle = stringResource(R.string.network_info_dns)
                        val dnsValue = snapshot.dnsServers.joinToString("\n").ifBlank { unavailable }
                        SettingsItem(
                            icon = Icons.Rounded.Dns,
                            title = dnsTitle,
                            subtitle = dnsValue,
                            trailingIcon = if (snapshot.dnsServers.isNotEmpty()) Icons.Rounded.ContentCopy else null,
                            onClick = if (snapshot.dnsServers.isNotEmpty()) {
                                { copyToClipboard(context, dnsTitle, dnsValue) }
                            } else {
                                null
                            },
                            position = position,
                        )
                    }
                    snapshot.dnsDomains?.let { domains ->
                        item { position ->
                            val domainsTitle = stringResource(R.string.network_info_dns_domains)
                            SettingsItem(
                                icon = Icons.Rounded.Domain,
                                title = domainsTitle,
                                subtitle = domains,
                                trailingIcon = Icons.Rounded.ContentCopy,
                                onClick = { copyToClipboard(context, domainsTitle, domains) },
                                position = position,
                            )
                        }
                    }
                    item { position ->
                        SettingsItem(
                            icon = Icons.Rounded.Security,
                            title = stringResource(R.string.network_info_private_dns),
                            subtitle = NetworkInfoReader.formatPrivateDns(context, snapshot),
                            position = position,
                        )
                    }
                    snapshot.httpProxy?.let { proxy ->
                        item { position ->
                            val proxyTitle = stringResource(R.string.network_info_proxy)
                            SettingsItem(
                                icon = Icons.Rounded.Http,
                                title = proxyTitle,
                                subtitle = proxy,
                                trailingIcon = Icons.Rounded.ContentCopy,
                                onClick = { copyToClipboard(context, proxyTitle, proxy) },
                                position = position,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun transportIcon(snapshot: NetworkSnapshot): ImageVector {
    if (!snapshot.isConnected) return Icons.Rounded.WifiOff
    return when (snapshot.transports.firstOrNull { it != NetworkTransport.VPN }) {
        NetworkTransport.WIFI -> Icons.Rounded.Wifi
        NetworkTransport.CELLULAR -> Icons.Rounded.CellTower
        NetworkTransport.ETHERNET -> Icons.Rounded.SettingsEthernet
        NetworkTransport.BLUETOOTH -> Icons.Rounded.Bluetooth
        else -> if (snapshot.isVpnActive) Icons.Rounded.VpnKey else Icons.Rounded.Wifi
    }
}

private fun copyToClipboard(context: Context, label: String, value: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, value))
    if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.S_V2) {
        Toast.makeText(
            context,
            context.getString(R.string.toast_copied_value, label),
            Toast.LENGTH_SHORT,
        ).show()
    }
}
