package ir.subrunner.features.home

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
import ir.subrunner.data.TestMode
import ir.subrunner.ui.AppViewModel
import ir.subrunner.ui.EmptyState
import ir.subrunner.ui.KeyValueRow
import ir.subrunner.ui.SectionCard
import ir.subrunner.ui.StatTile
import ir.subrunner.vpn.VpnPhase

@Composable
fun HomeScreen(viewModel: AppViewModel, navigate: (String) -> Unit) {
    val settings by viewModel.settingsFlow.collectAsStateWithLifecycle()
    val vpn by viewModel.vpnState.collectAsStateWithLifecycle()
    val passed by viewModel.passedCount.collectAsStateWithLifecycle()
    val counts by viewModel.statusCounts.collectAsStateWithLifecycle()
    val sources by viewModel.sources.collectAsStateWithLifecycle()
    val diagnostics = viewModel.diagnoses

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        SectionCard(title = stringResource(R.string.home_tunnel)) {
            KeyValueRow(
                stringResource(R.string.home_tunnel),
                when (vpn.phase) {
                    VpnPhase.CONNECTED.name -> stringResource(R.string.status_connected)
                    VpnPhase.CONNECTING.name, VpnPhase.PREPARING.name -> stringResource(R.string.status_connecting)
                    VpnPhase.RECONNECTING.name -> stringResource(R.string.status_reconnecting)
                    VpnPhase.ERROR.name -> stringResource(R.string.status_error)
                    else -> stringResource(R.string.status_disconnected)
                },
            )
            KeyValueRow(
                stringResource(R.string.home_no_node),
                vpn.nodeLabel.ifBlank { stringResource(R.string.home_no_node) },
            )
            if (vpn.error.isNotBlank()) {
                Text(vpn.error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (vpn.phase == VpnPhase.CONNECTED.name) {
                    FilledTonalButton(onClick = { viewModel.disconnect() }) {
                        Text(stringResource(R.string.action_disconnect))
                    }
                } else {
                    Button(onClick = { viewModel.connect() }) {
                        Text(stringResource(R.string.action_connect))
                    }
                }
                OutlinedButton(onClick = { navigate(ir.subrunner.Routes.CONNECTION) }) {
                    Text(stringResource(R.string.action_details))
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            StatTile(stringResource(R.string.home_passed_count), passed.toString(), Modifier.weight(1f))
            StatTile(
                stringResource(R.string.home_sources_count),
                sources.count { it.enabled }.toString(),
                Modifier.weight(1f),
            )
        }

        SectionCard(title = stringResource(R.string.action_run_test)) {
            Text(
                text = "NEW ${counts["NEW"] ?: 0} · PASSED ${counts["PASSED"] ?: 0} · FAILED ${counts["FAILED"] ?: 0}",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (viewModel.testRunning) {
                Text(
                    "${viewModel.testProgress.tested}/${viewModel.testProgress.total} · " +
                        "PASSED ${viewModel.testProgress.passed} · confirmed ${viewModel.testProgress.confirmed}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedButton(onClick = { viewModel.cancelTest() }) {
                    Text(stringResource(R.string.action_cancel))
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = { viewModel.startTest(TestMode.UNTESTED) }) {
                        Text(stringResource(R.string.action_test_untested))
                    }
                    OutlinedButton(onClick = { viewModel.startTest(TestMode.RECHECK) }) {
                        Text(stringResource(R.string.action_recheck))
                    }
                }
            }
            viewModel.testSummary?.let { summary ->
                Text(
                    "tested=${summary.tested} passed=${summary.passed} confirmed=${summary.confirmed} " +
                        "engine=${summary.engineVersion}",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            viewModel.testError?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            Text(
                stringResource(R.string.home_ttl_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        SectionCard(title = stringResource(R.string.home_diagnostics)) {
            if (diagnostics.isEmpty()) {
                EmptyState(stringResource(R.string.common_empty))
            } else {
                diagnostics.forEach { item ->
                    Text(
                        if (settings.language == "fa") item.titleFa else item.titleEn,
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        if (settings.language == "fa") item.bodyFa else item.bodyEn,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { viewModel.refreshHealth() }) {
                    Text(stringResource(R.string.action_diagnostics))
                }
                OutlinedButton(onClick = { navigate(ir.subrunner.Routes.HEALTH) }) {
                    Text(stringResource(R.string.nav_health))
                }
            }
        }

        SectionCard(title = stringResource(R.string.home_last_run)) {
            val summary = viewModel.testSummary
            if (summary == null) {
                Text(stringResource(R.string.home_never), style = MaterialTheme.typography.bodyMedium)
            } else {
                KeyValueRow(stringResource(R.string.results_tested), summary.tested.toString())
                KeyValueRow(stringResource(R.string.results_passed), summary.passed.toString())
                KeyValueRow(stringResource(R.string.results_engine), summary.engineVersion)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { navigate(ir.subrunner.Routes.RESULTS) }) {
                    Text(stringResource(R.string.nav_results))
                }
                OutlinedButton(onClick = { navigate(ir.subrunner.Routes.LOGS) }) {
                    Text(stringResource(R.string.nav_logs))
                }
            }
        }
    }
}
