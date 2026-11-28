package ir.subrunner.features.health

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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ir.subrunner.R
import ir.subrunner.health.Severity
import ir.subrunner.ui.AppViewModel
import ir.subrunner.ui.KeyValueRow
import ir.subrunner.ui.SectionCard

@Composable
fun HealthScreen(viewModel: AppViewModel) {
    val settings by viewModel.settingsFlow.collectAsStateWithLifecycle()
    val report = viewModel.healthReport
    LaunchedEffect(Unit) { if (report == null) viewModel.refreshHealth() }
    val fa = settings.language == "fa"

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.health_title), style = MaterialTheme.typography.titleLarge)
        SectionCard(title = stringResource(R.string.health_device)) {
            if (report == null) {
                Text(stringResource(R.string.common_loading))
            } else {
                KeyValueRow(stringResource(R.string.health_device), "${report.manufacturer} ${report.model}")
                KeyValueRow(stringResource(R.string.health_android), "${report.androidRelease} (API ${report.sdk})")
                KeyValueRow("ABI", report.abi)
                KeyValueRow(
                    stringResource(R.string.settings_device_class),
                    when (report.deviceClass) {
                        "LOW" -> stringResource(R.string.health_class_low)
                        "HIGH" -> stringResource(R.string.health_class_high)
                        else -> stringResource(R.string.health_class_mid)
                    },
                )
                KeyValueRow(stringResource(R.string.health_battery), yesNo(report.batteryUnrestricted))
                KeyValueRow(stringResource(R.string.health_notifications), yesNo(report.notificationsEnabled))
                KeyValueRow(stringResource(R.string.health_private_dns), report.privateDnsMode)
                KeyValueRow(stringResource(R.string.health_network), report.networkClass.ifBlank { "—" })
                KeyValueRow(stringResource(R.string.health_storage), "${report.freeStorageMb} MB")
                KeyValueRow(stringResource(R.string.health_ram), "${report.totalRamMb} MB")
            }
            OutlinedButton(onClick = { viewModel.refreshHealth() }) {
                Text(stringResource(R.string.health_recheck))
            }
        }

        SectionCard(title = stringResource(R.string.health_issues)) {
            if (report == null || report.items.isEmpty()) {
                Text(stringResource(R.string.common_empty))
            } else {
                report.items.forEach { item ->
                    Text(
                        (if (fa) item.titleFa else item.titleEn) + " · " + item.severity.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = when (item.severity) {
                            Severity.BLOCKER -> MaterialTheme.colorScheme.error
                            Severity.WARN -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                    )
                    val detail = if (fa) item.detailFa else item.detailEn
                    if (detail.isNotBlank()) {
                        Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    val action = if (fa) item.actionFa else item.actionEn
                    if (action.isNotBlank() && item.intentAction != null) {
                        TextButton(onClick = { viewModel.openSetting(item.intentAction) }) { Text(action) }
                    }
                }
            }
        }

        SectionCard(title = stringResource(R.string.health_oem_steps)) {
            val profile = report?.profile
            if (profile == null) {
                Text(stringResource(R.string.common_unknown))
            } else {
                Text(profile.title(settings.language), style = MaterialTheme.typography.titleMedium)
                profile.steps(settings.language).forEachIndexed { index, step ->
                    Text("${index + 1}. $step", style = MaterialTheme.typography.bodyMedium)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    profile.components.take(2).forEach { component ->
                        OutlinedButton(onClick = { viewModel.openComponent(component) }) {
                            Text(stringResource(R.string.health_open_setting))
                        }
                    }
                }
                if (profile.sources.isNotEmpty()) {
                    Text(
                        profile.sources.joinToString(" "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        SectionCard(title = stringResource(R.string.home_diagnostics)) {
            if (viewModel.diagnoses.isEmpty()) {
                Text(stringResource(R.string.common_empty))
            } else {
                viewModel.diagnoses.forEach { diagnosis ->
                    Text(
                        if (fa) diagnosis.titleFa else diagnosis.titleEn,
                        style = MaterialTheme.typography.titleMedium,
                        color = when (diagnosis.severity) {
                            Severity.BLOCKER -> MaterialTheme.colorScheme.error
                            Severity.WARN -> MaterialTheme.colorScheme.tertiary
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                    )
                    Text(
                        if (fa) diagnosis.bodyFa else diagnosis.bodyEn,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

private fun yesNo(value: Boolean): String = if (value) "✓" else "—"
