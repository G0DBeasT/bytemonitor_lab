package com.godbeast.datamonitor.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.AltRoute
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Domain
import androidx.compose.material.icons.rounded.Http
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SettingsEthernet
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.network.NetworkInfoReader
import com.godbeast.datamonitor.data.network.NetworkSnapshot
import com.godbeast.datamonitor.ui.components.SettingsGroup
import com.godbeast.datamonitor.ui.components.SettingsItem

@Composable
internal fun NetworkLinkSection(snapshot: NetworkSnapshot) {
    val context = LocalContext.current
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
                    subtitle = pluralStringResource(R.plurals.network_info_mtu_bytes, snapshot.mtu, snapshot.mtu),
                    position = position,
                )
            }
        }
    }
}

@Composable
internal fun NetworkAddressSection(snapshot: NetworkSnapshot) {
    val context = LocalContext.current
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

internal fun copyToClipboard(context: Context, label: String, value: String) {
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
