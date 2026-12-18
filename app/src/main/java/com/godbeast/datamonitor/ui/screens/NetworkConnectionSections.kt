package com.godbeast.datamonitor.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.only
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Router
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CellTower
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DataSaverOn
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.SettingsEthernet
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.network.NetworkInfoReader
import com.godbeast.datamonitor.data.network.NetworkSnapshot
import com.godbeast.datamonitor.data.network.NetworkTransport
import com.godbeast.datamonitor.data.network.WifiSsidState
import com.godbeast.datamonitor.ui.components.SettingsGroup
import com.godbeast.datamonitor.ui.components.SettingsItem

@Composable
internal fun ConnectionSection(snapshot: NetworkSnapshot) {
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
}

@Composable
internal fun WifiSection(snapshot: NetworkSnapshot, onRequestLocation: () -> Unit) {
    val context = LocalContext.current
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
                            onRequestLocation()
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
