package ir.subrunner.features.connection

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ir.subrunner.R
import ir.subrunner.ui.AppViewModel
import ir.subrunner.ui.KeyValueRow
import ir.subrunner.ui.SectionCard
import ir.subrunner.vpn.VpnPhase

@Composable
fun ConnectionScreen(viewModel: AppViewModel) {
    val vpn by viewModel.vpnState.collectAsStateWithLifecycle()
    val settings by viewModel.settingsFlow.collectAsStateWithLifecycle()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SectionCard(title = stringResource(R.string.connection_title)) {
            KeyValueRow(
                stringResource(R.string.status_connected),
                when (vpn.phase) {
                    VpnPhase.CONNECTED.name -> stringResource(R.string.status_connected)
                    VpnPhase.CONNECTING.name, VpnPhase.PREPARING.name -> stringResource(R.string.status_connecting)
                    VpnPhase.RECONNECTING.name -> stringResource(R.string.status_reconnecting)
                    VpnPhase.ERROR.name -> stringResource(R.string.status_error)
                    else -> stringResource(R.string.status_disconnected)
                },
            )
            KeyValueRow(stringResource(R.string.connection_node), vpn.nodeLabel.ifBlank { stringResource(R.string.home_no_node) })
            KeyValueRow(stringResource(R.string.connection_candidates), vpn.candidates.toString())
            KeyValueRow(stringResource(R.string.connection_upstream), vpn.upstream.ifBlank { stringResource(R.string.common_unknown) })
            KeyValueRow(stringResource(R.string.home_engine), vpn.engineVersion.ifBlank { viewModel.engineVersion() })
            KeyValueRow(stringResource(R.string.connection_failover), if (vpn.failover) stringResource(R.string.common_yes) else stringResource(R.string.common_no))
            if (vpn.since > 0 && vpn.phase == VpnPhase.CONNECTED.name) {
                KeyValueRow(
                    stringResource(R.string.connection_since),
                    formatDuration(System.currentTimeMillis() - vpn.since),
                )
            }
            if (vpn.rxBytes > 0 || vpn.txBytes > 0) {
                KeyValueRow(stringResource(R.string.connection_down), humanBytes(vpn.rxBytes))
                KeyValueRow(stringResource(R.string.connection_up), humanBytes(vpn.txBytes))
            }
            if (vpn.error.isNotBlank()) {
                Text(vpn.error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (vpn.phase == VpnPhase.CONNECTED.name) {
                    FilledTonalButton(onClick = { viewModel.disconnect() }) {
                        Text(stringResource(R.string.action_disconnect))
                    }
                } else {
                    Button(onClick = { viewModel.connect() }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.action_connect))
                    }
                }
            }
            viewModel.connectError?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
        }

        SectionCard(title = stringResource(R.string.settings_network)) {
            KeyValueRow(stringResource(R.string.settings_dns), settings.dnsType.name + " " + settings.dnsServer)
            KeyValueRow(stringResource(R.string.settings_ipv6), settings.ipv6Policy.name)
            KeyValueRow(stringResource(R.string.settings_mtu), settings.mtu.toString())
            KeyValueRow(
                stringResource(R.string.settings_strict_route),
                if (settings.strictRoute) stringResource(R.string.common_yes) else stringResource(R.string.common_no),
            )
            Text(
                stringResource(R.string.connection_isolated),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = { viewModel.dismissMessage() }) {
                Text(stringResource(R.string.common_done))
            }
        }
    }
}

private fun formatDuration(ms: Long): String {
    val totalSeconds = ms / 1000
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m ${seconds}s"
}

private fun humanBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return String.format("%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024) return String.format("%.1f MB", mb)
    return String.format("%.2f GB", mb / 1024.0)
}
