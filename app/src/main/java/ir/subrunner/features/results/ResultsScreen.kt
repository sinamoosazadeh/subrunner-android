package ir.subrunner.features.results

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ir.subrunner.R
import ir.subrunner.database.RunEntity
import ir.subrunner.ui.AppViewModel
import ir.subrunner.ui.BarRow
import ir.subrunner.ui.EmptyState
import ir.subrunner.ui.KeyValueRow
import ir.subrunner.ui.SectionCard

@Composable
fun ResultsScreen(viewModel: AppViewModel) {
    val runs by viewModel.recentRuns.collectAsState(initial = emptyList<RunEntity>())
    val failures by viewModel.failures.collectAsStateWithLifecycle()

    Column(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.results_title), style = MaterialTheme.typography.titleLarge)
        SectionCard(title = stringResource(R.string.results_failures)) {
            if (failures.isEmpty()) {
                EmptyState(stringResource(R.string.results_empty))
            } else {
                val max = failures.values.maxOrNull() ?: 1L
                failures.entries.sortedByDescending { it.value }.take(10).forEach {
                    BarRow(it.key, it.value, max)
                }
            }
        }
        if (runs.isEmpty()) {
            EmptyState(stringResource(R.string.results_empty))
        } else {
            LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(runs, key = { it.id }) { run -> RunCard(run) }
            }
        }
    }
}

@Composable
private fun RunCard(run: RunEntity) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("${run.type} · ${run.state}", style = MaterialTheme.typography.titleMedium)
            Text(
                run.startedAt.toString(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (run.counters.isNotBlank()) {
                Text(run.counters, style = MaterialTheme.typography.bodyMedium)
            }
            if (run.params.isNotBlank()) {
                KeyValueRow(stringResource(R.string.results_network), run.params.take(160))
            }
        }
    }
}
