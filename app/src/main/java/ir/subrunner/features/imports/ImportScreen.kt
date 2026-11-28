package ir.subrunner.features.imports

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ir.subrunner.R
import ir.subrunner.ui.AppViewModel
import ir.subrunner.ui.BarRow
import ir.subrunner.ui.EmptyState
import ir.subrunner.ui.KeyValueRow
import ir.subrunner.ui.SectionCard
import ir.subrunner.ui.StatTile

@Composable
fun ImportScreen(viewModel: AppViewModel) {
    val sources by viewModel.sources.collectAsStateWithLifecycle()
    val counters = viewModel.importCounters
    var url by remember { mutableStateOf("") }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SectionCard(title = stringResource(R.string.import_title)) {
            Text(
                stringResource(
                    R.string.import_sources_selected,
                    sources.count { it.enabled },
                    sources.size,
                ),
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { viewModel.startImport() },
                    enabled = !viewModel.importRunning && sources.any { it.enabled },
                ) { Text(stringResource(R.string.import_start)) }
                if (viewModel.importRunning) {
                    OutlinedButton(onClick = { viewModel.cancelImport() }) {
                        Text(stringResource(R.string.import_cancel))
                    }
                }
            }
            if (viewModel.importRunning) {
                val fraction = if (counters.sourcesTotal == 0) 0f else
                    counters.sourcesDone.toFloat() / counters.sourcesTotal.toFloat()
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                )
                Text(
                    stringResource(R.string.import_progress, counters.sourcesDone, counters.sourcesTotal),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            viewModel.importError?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            viewModel.lastImportSummary?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium)
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            StatTile(stringResource(R.string.import_unique), counters.uniqueNodes.toString(), Modifier.weight(1f))
            StatTile(stringResource(R.string.import_supported), counters.supported.toString(), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            StatTile(stringResource(R.string.import_duplicates), counters.duplicates.toString(), Modifier.weight(1f))
            StatTile(stringResource(R.string.import_unsupported), counters.unsupported.toString(), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            StatTile(stringResource(R.string.import_blocked), counters.blocked.toString(), Modifier.weight(1f))
            StatTile(stringResource(R.string.import_summary), counters.sourcesFailed.toString() + " ✕", Modifier.weight(1f))
        }

        SectionCard(title = stringResource(R.string.import_rejected_reasons)) {
            if (counters.reasonCounts.isEmpty()) {
                EmptyState(stringResource(R.string.import_nothing))
            } else {
                val max = counters.reasonCounts.values.maxOrNull() ?: 1L
                counters.reasonCounts.entries.sortedByDescending { it.value }.take(12).forEach { entry ->
                    BarRow(entry.key, entry.value, max)
                }
            }
        }

        SectionCard(title = stringResource(R.string.import_summary)) {
            if (viewModel.importPerSource.isEmpty()) {
                EmptyState(stringResource(R.string.import_nothing))
            } else {
                viewModel.importPerSource.takeLast(12).forEach { stat ->
                    KeyValueRow(
                        stat.name,
                        "${stat.status} · ${stat.parsed}/${stat.candidates} · ${stat.reason ?: ""}",
                    )
                }
            }
        }

        SectionCard(title = stringResource(R.string.import_add_url)) {
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                singleLine = true,
                label = { Text(stringResource(R.string.import_add_url)) },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                stringResource(R.string.sources_add_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        viewModel.addSource(url)
                        url = ""
                    },
                    enabled = url.isNotBlank(),
                ) { Text(stringResource(R.string.action_add)) }
            }
            viewModel.message?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
