package ir.subrunner.features.passed

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.compose.collectAsLazyPagingItems
import ir.subrunner.R
import ir.subrunner.data.NodeCodec
import ir.subrunner.database.PassedRow
import ir.subrunner.ui.AppViewModel
import ir.subrunner.ui.EmptyState
import ir.subrunner.ui.ChipRow

@Composable
fun PassedScreen(viewModel: AppViewModel) {
    val settings by viewModel.settingsFlow.collectAsStateWithLifecycle()
    var search by remember { mutableStateOf("") }
    var confirmedOnly by remember { mutableStateOf(false) }
    var protocolFilter by remember { mutableStateOf(0) }
    val protocols = listOf("", "VLESS", "VMESS", "TROJAN", "SHADOWSOCKS", "HYSTERIA2", "TUIC", "ANYTLS")

    val flow = remember(search, confirmedOnly, protocolFilter, settings.allowInsecureNodes) {
        viewModel.passedPager(
            includeInsecure = settings.allowInsecureNodes,
            protocol = protocols[protocolFilter],
            search = search.trim(),
            confirmedOnly = confirmedOnly,
        )
    }
    val items = flow.collectAsLazyPagingItems()

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.passed_title), style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                singleLine = true,
                label = { Text(stringResource(R.string.passed_search)) },
                modifier = Modifier.fillMaxWidth(),
            )
            ChipRow(
                labels = listOf(stringResource(R.string.passed_filter_all), stringResource(R.string.passed_confirmed_only)),
                selected = if (confirmedOnly) 1 else 0,
                onSelect = { confirmedOnly = it == 1 },
            )
            ChipRow(
                labels = listOf("All", "VLESS", "VMess", "Trojan", "SS", "Hysteria2", "TUIC", "AnyTLS"),
                selected = protocolFilter,
                onSelect = { protocolFilter = it },
            )
        }
        if (items.itemCount == 0) {
            EmptyState(stringResource(R.string.passed_empty), stringResource(R.string.passed_empty_hint))
        } else {
            LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(items.itemCount) { index ->
                    val row = items[index]
                    if (row != null) {
                        PassedRowCard(
                            row = row,
                            onConnect = {
                                NodeCodec.decode(row.specJson)?.let { viewModel.connectNode(it) }
                            },
                            onPin = { viewModel.togglePin(row.id, !row.pinned) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PassedRowCard(row: PassedRow, onConnect: () -> Unit, onPin: () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(row.displayName, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${row.protocol} · ${row.host}:${row.port}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    row.bestLatencyMs?.let { "${it}ms" } ?: "—",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            val lastPassLabel = stringResource(R.string.passed_last_pass)
            val unknownLabel = stringResource(R.string.common_unknown)
            val throughputLabel = stringResource(R.string.passed_throughput)
            val insecureLabel = stringResource(R.string.passed_insecure)
            val pinnedLabel = stringResource(R.string.passed_pinned)
            val badges = buildList {
                add("$lastPassLabel: " + (row.lastPassAt?.let { relativeTime(it) } ?: unknownLabel))
                row.bestThroughputKbps?.let { add("$throughputLabel ${it}kbps") }
                if (row.confirmed) add("✓")
                if (row.insecure) add(insecureLabel)
                if (row.pinned) add(pinnedLabel)
            }
            Text(
                badges.joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onConnect) { Text(stringResource(R.string.action_connect)) }
                TextButton(onClick = onPin) {
                    Text(stringResource(R.string.passed_pinned))
                }
            }
        }
    }
}

private fun relativeTime(timestamp: Long): String {
    val delta = (System.currentTimeMillis() - timestamp) / 1000
    return when {
        delta < 60 -> "${delta}s"
        delta < 3600 -> "${delta / 60}m"
        delta < 86400 -> "${delta / 3600}h"
        else -> "${delta / 86400}d"
    }
}
