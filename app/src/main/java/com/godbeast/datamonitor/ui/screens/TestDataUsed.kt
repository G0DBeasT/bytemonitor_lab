package com.godbeast.datamonitor.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.godbeast.datamonitor.R
import com.godbeast.datamonitor.data.speedtest.SpeedTestTransfer
import com.godbeast.datamonitor.ui.theme.LocalAppExtendedColors
import com.godbeast.datamonitor.utils.SizeFormatter

@Composable
internal fun TestDataUsed(transfer: SpeedTestTransfer) {
    var expanded by rememberSaveable(transfer) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button) { expanded = !expanded }
            .padding(horizontal = 12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Rounded.SwapVert, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Text(
                stringResource(R.string.speed_data_used),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                SizeFormatter.format(transfer.totalBytes),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Icon(
                if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp),
            )
        }
        AnimatedVisibility(expanded) {
            TransferBreakdown(transfer, Modifier.padding(bottom = 8.dp))
        }
    }
}

@Composable
internal fun TransferBreakdown(transfer: SpeedTestTransfer, modifier: Modifier = Modifier) {
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        DirectionValue(true, SizeFormatter.format(transfer.downloadBytes))
        DirectionValue(false, SizeFormatter.format(transfer.uploadBytes))
    }
}

@Composable
internal fun DirectionValue(download: Boolean, value: String) {
    val colors = LocalAppExtendedColors.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Icon(
            imageVector = if (download) Icons.Rounded.ArrowDownward else Icons.Rounded.ArrowUpward,
            contentDescription = stringResource(if (download) R.string.label_download else R.string.label_upload),
            tint = if (download) colors.chartDownload else colors.chartUpload,
            modifier = Modifier.size(16.dp),
        )
        Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
    }
}
