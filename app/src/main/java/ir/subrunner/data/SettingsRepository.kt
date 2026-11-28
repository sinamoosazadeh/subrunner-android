package ir.subrunner.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import ir.subrunner.engine.DnsConfig
import ir.subrunner.engine.DnsServerType
import ir.subrunner.engine.Ipv6Policy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "subrunner_settings")

/** Immutable snapshot of every user-tunable setting. */
data class AppSettings(
    val region: String = "GLOBAL",
    val language: String = "system",
    val theme: String = "system",
    val disclosureAccepted: Boolean = false,
    val disclosureAcceptedAt: Long = 0,
    val stage1Concurrency: Int = 250,
    val stage2Concurrency: Int = 32,
    val confirmK: Int = 100,
    val perRunCap: Int = 3000,
    val probeTimeoutMs: Int = 7000,
    val probeRetries: Int = 1,
    val probeUrls: List<String> = DEFAULT_PROBES,
    val passedTtlHours: Int = 24,
    val dnsType: DnsServerType = DnsServerType.HTTPS,
    val dnsServer: String = "1.1.1.1",
    val ipv6Policy: Ipv6Policy = Ipv6Policy.PREFER_IPV4,
    val mtu: Int = 9000,
    val strictRoute: Boolean = false,
    val failoverEnabled: Boolean = true,
    val backgroundEnabled: Boolean = true,
    val backgroundIntervalHours: Int = 6,
    val redactionEnabled: Boolean = true,
    val deviceClassOverride: String = "AUTO",
    val profileOverride: String = "",
    val allowInsecureNodes: Boolean = false,
    val optInProtocols: Boolean = false,
    val maxImportBytes: Int = 25 * 1024 * 1024,
    val maxCandidatesPerSource: Int = 50_000,
    val consentHosts: Set<String> = emptySet(),
    val notificationsAsked: Boolean = false,
    val batteryAsked: Boolean = false,
    val deviceClassDetected: String = "MID",
    val lastHealthCheckAt: Long = 0,
    val lastUnexpectedServiceDeathAt: Long = 0,
) {
    fun dnsConfig(): DnsConfig = DnsConfig(type = dnsType, server = dnsServer)

    companion object {
        val DEFAULT_PROBES = listOf(
            "https://cp.cloudflare.com/generate_204",
            "https://www.gstatic.com/generate_204",
        )
    }
}

/**
 * DataStore backed settings. Not cloud synced, never backed up (see data extraction rules).
 */
class SettingsRepository(private val context: Context) {

    private object Keys {
        val region = stringPreferencesKey("region")
        val language = stringPreferencesKey("language")
        val theme = stringPreferencesKey("theme")
        val disclosureAccepted = booleanPreferencesKey("disclosure_accepted")
        val disclosureAcceptedAt = longPreferencesKey("disclosure_accepted_at")
        val stage1Concurrency = intPreferencesKey("stage1_concurrency")
        val stage2Concurrency = intPreferencesKey("stage2_concurrency")
        val confirmK = intPreferencesKey("confirm_k")
        val perRunCap = intPreferencesKey("per_run_cap")
        val probeTimeoutMs = intPreferencesKey("probe_timeout_ms")
        val probeRetries = intPreferencesKey("probe_retries")
        val probeUrls = stringPreferencesKey("probe_urls")
        val passedTtlHours = intPreferencesKey("passed_ttl_hours")
        val dnsType = stringPreferencesKey("dns_type")
        val dnsServer = stringPreferencesKey("dns_server")
        val ipv6Policy = stringPreferencesKey("ipv6_policy")
        val mtu = intPreferencesKey("mtu")
        val strictRoute = booleanPreferencesKey("strict_route")
        val failoverEnabled = booleanPreferencesKey("failover_enabled")
        val backgroundEnabled = booleanPreferencesKey("background_enabled")
        val backgroundIntervalHours = intPreferencesKey("background_interval_hours")
        val redactionEnabled = booleanPreferencesKey("redaction_enabled")
        val deviceClassOverride = stringPreferencesKey("device_class_override")
        val profileOverride = stringPreferencesKey("profile_override")
        val allowInsecureNodes = booleanPreferencesKey("allow_insecure_nodes")
        val optInProtocols = booleanPreferencesKey("opt_in_protocols")
        val consentHosts = stringSetPreferencesKey("consent_hosts")
        val notificationsAsked = booleanPreferencesKey("notifications_asked")
        val batteryAsked = booleanPreferencesKey("battery_asked")
        val deviceClassDetected = stringPreferencesKey("device_class_detected")
        val lastHealthCheckAt = longPreferencesKey("last_health_check_at")
        val lastUnexpectedDeath = longPreferencesKey("last_unexpected_death")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { prefs -> prefs.toSettings() }

    suspend fun current(): AppSettings = settings.first()

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.dataStore.edit { prefs ->
            val updated = transform(prefs.toSettings())
            prefs[Keys.region] = updated.region
            prefs[Keys.language] = updated.language
            prefs[Keys.theme] = updated.theme
            prefs[Keys.disclosureAccepted] = updated.disclosureAccepted
            prefs[Keys.disclosureAcceptedAt] = updated.disclosureAcceptedAt
            prefs[Keys.stage1Concurrency] = updated.stage1Concurrency
            prefs[Keys.stage2Concurrency] = updated.stage2Concurrency
            prefs[Keys.confirmK] = updated.confirmK
            prefs[Keys.perRunCap] = updated.perRunCap
            prefs[Keys.probeTimeoutMs] = updated.probeTimeoutMs
            prefs[Keys.probeRetries] = updated.probeRetries
            prefs[Keys.probeUrls] = updated.probeUrls.joinToString("\n")
            prefs[Keys.passedTtlHours] = updated.passedTtlHours
            prefs[Keys.dnsType] = updated.dnsType.name
            prefs[Keys.dnsServer] = updated.dnsServer
            prefs[Keys.ipv6Policy] = updated.ipv6Policy.name
            prefs[Keys.mtu] = updated.mtu
            prefs[Keys.strictRoute] = updated.strictRoute
            prefs[Keys.failoverEnabled] = updated.failoverEnabled
            prefs[Keys.backgroundEnabled] = updated.backgroundEnabled
            prefs[Keys.backgroundIntervalHours] = updated.backgroundIntervalHours
            prefs[Keys.redactionEnabled] = updated.redactionEnabled
            prefs[Keys.deviceClassOverride] = updated.deviceClassOverride
            prefs[Keys.profileOverride] = updated.profileOverride
            prefs[Keys.allowInsecureNodes] = updated.allowInsecureNodes
            prefs[Keys.optInProtocols] = updated.optInProtocols
            prefs[Keys.consentHosts] = updated.consentHosts
            prefs[Keys.notificationsAsked] = updated.notificationsAsked
            prefs[Keys.batteryAsked] = updated.batteryAsked
            prefs[Keys.deviceClassDetected] = updated.deviceClassDetected
            prefs[Keys.lastHealthCheckAt] = updated.lastHealthCheckAt
            prefs[Keys.lastUnexpectedDeath] = updated.lastUnexpectedServiceDeathAt
        }
    }

    suspend fun grantHostConsent(host: String) = update { it.copy(consentHosts = it.consentHosts + host) }

    private fun Preferences.toSettings(): AppSettings {
        val defaults = AppSettings()
        return AppSettings(
            region = this[Keys.region] ?: defaults.region,
            language = this[Keys.language] ?: defaults.language,
            theme = this[Keys.theme] ?: defaults.theme,
            disclosureAccepted = this[Keys.disclosureAccepted] ?: false,
            disclosureAcceptedAt = this[Keys.disclosureAcceptedAt] ?: 0,
            stage1Concurrency = this[Keys.stage1Concurrency] ?: defaults.stage1Concurrency,
            stage2Concurrency = this[Keys.stage2Concurrency] ?: defaults.stage2Concurrency,
            confirmK = this[Keys.confirmK] ?: defaults.confirmK,
            perRunCap = this[Keys.perRunCap] ?: defaults.perRunCap,
            probeTimeoutMs = this[Keys.probeTimeoutMs] ?: defaults.probeTimeoutMs,
            probeRetries = this[Keys.probeRetries] ?: defaults.probeRetries,
            probeUrls = this[Keys.probeUrls]?.split("\n")?.filter { it.isNotBlank() }
                ?: AppSettings.DEFAULT_PROBES,
            passedTtlHours = this[Keys.passedTtlHours] ?: defaults.passedTtlHours,
            dnsType = this[Keys.dnsType]?.let { name ->
                runCatching { DnsServerType.valueOf(name) }.getOrNull()
            } ?: defaults.dnsType,
            dnsServer = this[Keys.dnsServer] ?: defaults.dnsServer,
            ipv6Policy = this[Keys.ipv6Policy]?.let { name ->
                runCatching { Ipv6Policy.valueOf(name) }.getOrNull()
            } ?: defaults.ipv6Policy,
            mtu = this[Keys.mtu] ?: defaults.mtu,
            strictRoute = this[Keys.strictRoute] ?: false,
            failoverEnabled = this[Keys.failoverEnabled] ?: true,
            backgroundEnabled = this[Keys.backgroundEnabled] ?: true,
            backgroundIntervalHours = this[Keys.backgroundIntervalHours] ?: defaults.backgroundIntervalHours,
            redactionEnabled = this[Keys.redactionEnabled] ?: true,
            deviceClassOverride = this[Keys.deviceClassOverride] ?: "AUTO",
            profileOverride = this[Keys.profileOverride] ?: "",
            allowInsecureNodes = this[Keys.allowInsecureNodes] ?: false,
            optInProtocols = this[Keys.optInProtocols] ?: false,
            maxImportBytes = defaults.maxImportBytes,
            maxCandidatesPerSource = defaults.maxCandidatesPerSource,
            consentHosts = this[Keys.consentHosts] ?: emptySet(),
            notificationsAsked = this[Keys.notificationsAsked] ?: false,
            batteryAsked = this[Keys.batteryAsked] ?: false,
            deviceClassDetected = this[Keys.deviceClassDetected] ?: "MID",
            lastHealthCheckAt = this[Keys.lastHealthCheckAt] ?: 0,
            lastUnexpectedServiceDeathAt = this[Keys.lastUnexpectedDeath] ?: 0,
        )
    }
}
