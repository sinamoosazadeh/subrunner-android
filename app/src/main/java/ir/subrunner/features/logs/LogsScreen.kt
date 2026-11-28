package ir.subrunner.features.logs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ir.subrunner.R
import ir.subrunner.database.LogEntity
import ir.subrunner.ui.AppViewModel
import ir.subrunner.ui.EmptyState

@Composable
fun LogsScreen(viewModel: AppViewModel) {
    val logs by viewModel.logs.collectAsState(initial = emptyList<LogEntity>())
    var query by remember { mutableStateOf("") }
    val filtered: List<LogEntity> = remember(query, logs) {
        if (query.isBlank()) logs else logs.filter {
            it.message.contains(query, ignoreCase = true) || it.tag.contains(query, ignoreCase = true)
        }
    }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.logs_title), style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            label = { Text(stringResource(R.string.logs_search)) },
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            stringResource(R.string.logs_redacted),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(onClick = { viewModel.clearLogs() }) { Text(stringResource(R.string.action_clear)) }
        if (filtered.isEmpty()) {
            EmptyState(stringResource(R.string.logs_empty))
        } else {
            LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(filtered, key = { it.id }) { entry ->
                    Text(
                        "${entry.level}/${entry.tag}: ${entry.message}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}
