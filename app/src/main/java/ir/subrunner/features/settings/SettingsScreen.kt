package ir.subrunner.features.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ir.subrunner.BuildConfig
import ir.subrunner.R
import ir.subrunner.engine.DnsServerType
import ir.subrunner.engine.Ipv6Policy
import ir.subrunner.ui.AppViewModel
import ir.subrunner.ui.ChipRow
import ir.subrunner.ui.IntStepper
import ir.subrunner.ui.KeyValueRow
import ir.subrunner.ui.SectionCard
import ir.subrunner.ui.SliderRow
import ir.subrunner.ui.ToggleRow

@Composable
fun SettingsScreen(viewModel: AppViewModel, navigate: (String) -> Unit) {
    val settings by viewModel.settingsFlow.collectAsStateWithLifecycle()
    val openDocument = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importCatalog(uri)
    }
    var dnsServer by remember(settings.dnsServer) { mutableStateOf(settings.dnsServer) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.titleLarge)

        SectionCard(title = stringResource(R.string.settings_appearance)) {
            Text(stringResource(R.string.settings_language), style = MaterialTheme.typography.bodyMedium)
            ChipRow(
                labels = listOf(
                    stringResource(R.string.settings_language_system),
                    "English",
                    "فارسی",
                ),
                selected = when (settings.language) {
                    "en" -> 1
                    "fa" -> 2
                    else -> 0
                },
                onSelect = { index ->
                    viewModel.updateSettings {
                        it.copy(language = when (index) {
                            1 -> "en"
                            2 -> "fa"
                            else -> "system"
                        })
                    }
                },
            )
            Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.bodyMedium)
            ChipRow(
                labels = listOf(
                    stringResource(R.string.settings_theme_system),
                    stringResource(R.string.settings_theme_light),
                    stringResource(R.string.settings_theme_dark),
                ),
                selected = when (settings.theme) {
                    "light" -> 1
                    "dark" -> 2
                    else -> 0
                },
                onSelect = { index ->
                    viewModel.updateSettings {
                        it.copy(theme = when (index) {
                            1 -> "light"
                            2 -> "dark"
                            else -> "system"
                        })
                    }
                },
            )
        }

        SectionCard(title = stringResource(R.string.settings_testing)) {
            Text(stringResource(R.string.settings_region), style = MaterialTheme.typography.bodyMedium)
            ChipRow(
                labels = listOf("GLOBAL", "IR", "RU", "CN"),
                selected = listOf("GLOBAL", "IR", "RU", "CN").indexOf(settings.region).coerceAtLeast(0),
                onSelect = { index ->
                    viewModel.updateSettings { it.copy(region = listOf("GLOBAL", "IR", "RU", "CN")[index]) }
                },
            )
            SliderRow(
                label = stringResource(R.string.settings_stage1),
                value = settings.stage1Concurrency,
                range = 32..512,
            ) { value -> viewModel.updateSettings { it.copy(stage1Concurrency = value) } }
            SliderRow(
                label = stringResource(R.string.settings_stage2),
                value = settings.stage2Concurrency,
                range = 2..32,
            ) { value -> viewModel.updateSettings { it.copy(stage2Concurrency = value) } }
            IntStepper(
                label = stringResource(R.string.settings_timeout),
                value = settings.probeTimeoutMs,
                range = 2000..20000,
                step = 1000,
            ) { value -> viewModel.updateSettings { it.copy(probeTimeoutMs = value) } }
            IntStepper(
                label = stringResource(R.string.settings_retries),
                value = settings.probeRetries,
                range = 0..3,
            ) { value -> viewModel.updateSettings { it.copy(probeRetries = value) } }
            IntStepper(
                label = stringResource(R.string.settings_confirm_k),
                value = settings.confirmK,
                range = 10..200,
                step = 10,
            ) { value -> viewModel.updateSettings { it.copy(confirmK = value) } }
            IntStepper(
                label = stringResource(R.string.settings_per_run),
                value = settings.perRunCap,
                range = 100..5000,
                step = 100,
            ) { value -> viewModel.updateSettings { it.copy(perRunCap = value) } }
            IntStepper(
                label = stringResource(R.string.settings_ttl),
                value = settings.passedTtlHours,
                range = 1..168,
            ) { value -> viewModel.updateSettings { it.copy(passedTtlHours = value) } }
            ToggleRow(
                label = stringResource(R.string.settings_allow_insecure),
                checked = settings.allowInsecureNodes,
            ) { value -> viewModel.updateSettings { it.copy(allowInsecureNodes = value) } }
            ToggleRow(
                label = stringResource(R.string.settings_optin_protocols),
                checked = settings.optInProtocols,
            ) { value -> viewModel.updateSettings { it.copy(optInProtocols = value) } }
        }

        SectionCard(title = stringResource(R.string.settings_network)) {
            Text(
                "${stringResource(R.string.settings_dns)} · ${settings.dnsType.name}",
                style = MaterialTheme.typography.bodyMedium,
            )
            ChipRow(
                labels = DnsServerType.entries.map { it.name },
                selected = DnsServerType.entries.indexOf(settings.dnsType).coerceAtLeast(0),
                onSelect = { index ->
                    viewModel.updateSettings { it.copy(dnsType = DnsServerType.entries[index]) }
                },
            )
            OutlinedTextField(
                value = dnsServer,
                onValueChange = { dnsServer = it },
                singleLine = true,
                label = { Text(stringResource(R.string.settings_dns_server)) },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        val clean = dnsServer.trim()
                        if (clean.isNotEmpty()) {
                            viewModel.updateSettings { it.copy(dnsServer = clean) }
                        }
                    },
                ) { Text(stringResource(R.string.action_save)) }
            }
            Text(
                settings.ipv6Policy.name,
                style = MaterialTheme.typography.bodyMedium,
            )
            ChipRow(
                labels = Ipv6Policy.entries.map { it.name },
                selected = Ipv6Policy.entries.indexOf(settings.ipv6Policy).coerceAtLeast(0),
                onSelect = { index ->
                    viewModel.updateSettings { it.copy(ipv6Policy = Ipv6Policy.entries[index]) }
                },
            )
            IntStepper(
                label = stringResource(R.string.settings_mtu),
                value = settings.mtu,
                range = 1280..9000,
                step = 100,
            ) { value -> viewModel.updateSettings { it.copy(mtu = value) } }
            ToggleRow(
                label = stringResource(R.string.settings_strict_route),
                checked = settings.strictRoute,
            ) { value -> viewModel.updateSettings { it.copy(strictRoute = value) } }
            ToggleRow(
                label = stringResource(R.string.settings_failover),
                checked = settings.failoverEnabled,
            ) { value -> viewModel.updateSettings { it.copy(failoverEnabled = value) } }
        }

        SectionCard(title = stringResource(R.string.settings_background)) {
            ToggleRow(
                label = stringResource(R.string.settings_background),
                checked = settings.backgroundEnabled,
            ) { value -> viewModel.updateSettings { it.copy(backgroundEnabled = value) } }
            IntStepper(
                label = stringResource(R.string.settings_background_interval),
                value = settings.backgroundIntervalHours,
                range = 1..24,
            ) { value -> viewModel.updateSettings { it.copy(backgroundIntervalHours = value) } }
        }

        SectionCard(title = stringResource(R.string.settings_privacy)) {
            ToggleRow(
                label = stringResource(R.string.settings_redaction),
                checked = settings.redactionEnabled,
            ) { value -> viewModel.updateSettings { it.copy(redactionEnabled = value) } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { viewModel.exportCatalog() }) {
                    Text(stringResource(R.string.settings_export))
                }
                OutlinedButton(onClick = { openDocument.launch(arrayOf("application/json", "*/*")) }) {
                    Text(stringResource(R.string.settings_import_file))
                }
            }
            viewModel.transferResult?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { viewModel.clearLogs() }) {
                    Text(stringResource(R.string.settings_clear_logs))
                }
                OutlinedButton(onClick = { navigate(ir.subrunner.Routes.LOGS) }) {
                    Text(stringResource(R.string.nav_logs))
                }
            }
        }

        SectionCard(title = stringResource(R.string.settings_about)) {
            KeyValueRow(stringResource(R.string.settings_version), BuildConfig.VERSION_NAME)
            KeyValueRow(stringResource(R.string.settings_engine_version), BuildConfig.SING_BOX_VERSION)
            KeyValueRow(stringResource(R.string.settings_commit), BuildConfig.SING_BOX_COMMIT.take(12))
            KeyValueRow("Channel", BuildConfig.BUILD_CHANNEL)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { navigate(ir.subrunner.Routes.HEALTH) }) {
                    Text(stringResource(R.string.nav_health))
                }
                OutlinedButton(onClick = { navigate(ir.subrunner.Routes.RESULTS) }) {
                    Text(stringResource(R.string.nav_results))
                }
            }
            TextButton(
                onClick = {
                    viewModel.updateSettings { it.copy(disclosureAccepted = false) }
                },
            ) { Text(stringResource(R.string.settings_replay_disclosure)) }
        }
    }
}
