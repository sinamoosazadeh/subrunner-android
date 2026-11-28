package ir.subrunner.features.sources

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ir.subrunner.R
import ir.subrunner.database.SourceEntity
import ir.subrunner.ui.AppViewModel
import ir.subrunner.ui.ChipRow
import ir.subrunner.ui.EmptyState

private val REGIONS = listOf("GLOBAL", "IR", "RU", "CN")

@Composable
fun SourcesScreen(viewModel: AppViewModel) {
    val sources by viewModel.sources.collectAsStateWithLifecycle()
    val settings by viewModel.settingsFlow.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.sources_title), style = MaterialTheme.typography.titleLarge)
            Text(stringResource(R.string.sources_region), style = MaterialTheme.typography.bodyMedium)
            ChipRow(
                labels = REGIONS,
                selected = REGIONS.indexOf(settings.region).coerceAtLeast(0),
                onSelect = { index ->
                    viewModel.updateSettings { it.copy(region = REGIONS[index]) }
                },
            )
        }
        if (sources.isEmpty()) {
            EmptyState(stringResource(R.string.sources_never_fetched), stringResource(R.string.sources_add_hint))
        } else {
            LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(sources, key = { it.id }) { source ->
                    SourceRow(
                        source = source,
                        onToggle = { viewModel.toggleSource(source, it) },
                        onDelete = { viewModel.removeSource(source) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SourceRow(source: SourceEntity, onToggle: (Boolean) -> Unit, onDelete: () -> Unit) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(source.displayName, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${source.tier} · ${source.region} · ${source.family}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "${stringResource(R.string.sources_last_status)}: ${source.lastStatus} · " +
                            stringResource(R.string.sources_yield, source.passedTotal.toInt()),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (source.quarantined) {
                        Text(
                            stringResource(R.string.sources_quarantined),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                Switch(checked = source.enabled, onCheckedChange = onToggle)
            }
            if (source.userAdded) {
                TextButton(onClick = onDelete) { Text(stringResource(R.string.sources_remove)) }
            }
        }
    }
}
