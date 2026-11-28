package ir.subrunner.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import ir.subrunner.BuildConfig
import ir.subrunner.SubRunnerApp
import ir.subrunner.data.AppSettings
import ir.subrunner.data.CatalogTransfer
import ir.subrunner.data.ImportCounters
import ir.subrunner.data.ImportEvent
import ir.subrunner.data.PassedPagingSource
import ir.subrunner.data.SourceStat
import ir.subrunner.data.TestEvent
import ir.subrunner.data.TestMode
import ir.subrunner.data.TestSummary
import ir.subrunner.database.SourceEntity
import ir.subrunner.domain.ReasonCode
import ir.subrunner.engine.DnsServerType
import ir.subrunner.engine.Ipv6Policy
import ir.subrunner.health.Diagnosis
import ir.subrunner.health.DiagnosisInput
import ir.subrunner.health.HealthReport
import ir.subrunner.network.UrlPolicy
import ir.subrunner.vpn.VpnPhase
import ir.subrunner.vpn.VpnRuntimeOptions
import ir.subrunner.vpn.VpnState
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.cachedIn
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

/** One place for the state the screens share. Manual DI, no framework magic. */
class AppViewModel(application: Application) : AndroidViewModel(application) {

    private val container = SubRunnerApp.container(application)
    private val app = application

    val settingsFlow: StateFlow<AppSettings> = container.settings.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val vpnState: StateFlow<VpnState> = container.vpnController.state

    val passedCount: StateFlow<Long> = container.nodeRepository.observePassedCount()
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0L)

    val statusCounts: StateFlow<Map<String, Long>> = container.nodeRepository.observeStatusCounts()
        .map { rows -> rows.associate { it.status to it.total } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val failures: StateFlow<Map<String, Long>> = container.nodeRepository.observeFailures()
        .map { rows -> rows.associate { it.reason to it.total } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    val recentRuns = container.runRepository.observeRecent(20)

    val sources: StateFlow<List<SourceEntity>> = container.sourceRepository.observe()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val logs = container.logRepository.observe(500)

    var importCounters by mutableStateOf(ImportCounters())
        private set
    var importRunning by mutableStateOf(false)
        private set
    var importPerSource by mutableStateOf<List<SourceStat>>(emptyList())
        private set
    var importError by mutableStateOf<String?>(null)
        private set
    var lastImportSummary by mutableStateOf<String?>(null)
        private set

    var testSummary by mutableStateOf<TestSummary?>(null)
        private set
    var testRunning by mutableStateOf(false)
        private set
    var testProgress by mutableStateOf(TestProgress())
        private set
    var testError by mutableStateOf<String?>(null)
        private set

    var healthReport by mutableStateOf<HealthReport?>(null)
        private set
    var diagnoses by mutableStateOf<List<Diagnosis>>(emptyList())
        private set

    var consentRequest by mutableStateOf<Intent?>(null)
        private set
    var connectError by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<String?>(null)

    var exportedFile by mutableStateOf<File?>(null)
        private set
    var transferResult by mutableStateOf<String?>(null)
        private set

    private var importJob: Job? = null
    private var testJob: Job? = null

    data class TestProgress(
        val tested: Int = 0,
        val total: Int = 0,
        val passed: Int = 0,
        val confirmed: Int = 0,
        val stage: Int = 0,
    )

    // ---- import -------------------------------------------------------------

    fun startImport(sourceIds: List<Long>? = null) {
        if (importRunning) return
        importRunning = true
        importError = null
        lastImportSummary = null
        importJob = viewModelScope.launch {
            try {
                container.importPipeline.run(sourceIds).collect { event ->
                    when (event) {
                        is ImportEvent.Started -> Unit
                        is ImportEvent.Progress -> {
                            importCounters = event.counters
                            importPerSource = event.counters.perSource
                        }
                        is ImportEvent.SourceFinished -> {
                            importPerSource = importPerSource + event.stat
                        }
                        is ImportEvent.Finished -> {
                            importCounters = event.counters
                            importPerSource = event.counters.perSource
                            lastImportSummary = buildString {
                                append("unique=${event.counters.uniqueNodes} ")
                                append("supported=${event.counters.supported} ")
                                append("dupes=${event.counters.duplicates} ")
                                append("unsupported=${event.counters.unsupported} ")
                                append("blocked=${event.counters.blocked}")
                            }
                        }
                        is ImportEvent.Fatal -> importError = event.reason.name
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                importError = e.javaClass.simpleName
            } finally {
                importRunning = false
                container.nodeRepository.expirePassed()
            }
        }
    }

    fun cancelImport() {
        importJob?.cancel()
        importJob = null
        importRunning = false
    }

    fun addSource(url: String) {
        viewModelScope.launch {
            val decision = UrlPolicy.decide(url, settingsFlow.value.consentHosts)
            if (!decision.allowed) {
                message = "rejected: ${decision.reason.name}"
                return@launch
            }
            container.sourceRepository.addCustom(decision.canonicalUrl, decision.host)
            message = null
        }
    }

    fun toggleSource(source: SourceEntity, enabled: Boolean) {
        viewModelScope.launch { container.sourceRepository.setEnabled(source.id, enabled) }
    }

    fun removeSource(source: SourceEntity) {
        viewModelScope.launch { container.sourceRepository.delete(source.id) }
    }

    fun grantConsent(host: String) {
        viewModelScope.launch { container.settings.grantHostConsent(host) }
    }

    // ---- testing ------------------------------------------------------------

    fun startTest(mode: TestMode) {
        if (testRunning) return
        if (vpnState.value.phase == VpnPhase.CONNECTED.name) {
            testError = "disconnect the tunnel before testing"
            return
        }
        testRunning = true
        testError = null
        testSummary = null
        testProgress = TestProgress()
        testJob = viewModelScope.launch {
            try {
                container.testCoordinator.run(mode).collect { event ->
                    when (event) {
                        is TestEvent.Started -> testProgress = TestProgress(total = event.queued)
                        is TestEvent.Progress -> testProgress = TestProgress(
                            tested = event.tested,
                            total = event.total,
                            passed = event.passed,
                            confirmed = event.confirmed,
                            stage = event.stage,
                        )
                        is TestEvent.Finished -> testSummary = event.summary
                        is TestEvent.Failed -> testError = "${event.reason.name}: ${event.message}"
                        is TestEvent.NodeResult -> Unit
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                testError = e.javaClass.simpleName
            } finally {
                testRunning = false
            }
        }
    }

    fun cancelTest() {
        testJob?.cancel()
        testJob = null
        testRunning = false
    }

    fun passedPager(
        includeInsecure: Boolean,
        protocol: String,
        search: String,
        confirmedOnly: Boolean,
    ): Flow<PagingData<ir.subrunner.database.PassedRow>> = Pager(
        config = PagingConfig(pageSize = 40, initialLoadSize = 60, enablePlaceholders = false),
        pagingSourceFactory = {
            PassedPagingSource(
                repository = container.nodeRepository,
                includeInsecure = includeInsecure,
                protocol = protocol,
                search = search,
                confirmedOnly = confirmedOnly,
            )
        },
    ).flow.cachedIn(viewModelScope)

    // ---- connection ---------------------------------------------------------

    fun connect() {
        val intent = container.vpnController.consentIntent()
        if (intent != null) {
            consentRequest = intent
            return
        }
        startTunnel()
    }

    fun onConsentResult(granted: Boolean) {
        consentRequest = null
        val pending = pendingNode
        pendingNode = null
        if (!granted) {
            connectError = "consent denied"
            return
        }
        if (pending != null) startTunnelWith(listOf(pending)) else startTunnel()
    }

    fun dismissConsentRequest() {
        consentRequest = null
    }

    private fun startTunnel() {
        viewModelScope.launch {
            connectError = null
            val config = settingsFlow.value
            val best = container.nodeRepository.bestPassed(
                limit = if (config.failoverEnabled) 8 else 1,
                includeInsecure = config.allowInsecureNodes,
            )
            if (best.isEmpty()) {
                connectError = ReasonCode.SOURCE_EMPTY.name
                return@launch
            }
            container.vpnController.attach()
            runCatching {
                container.vpnController.connect(
                    candidates = best.map { it.second },
                    options = VpnRuntimeOptions(
                        mtu = config.mtu,
                        ipv6Policy = config.ipv6Policy.name,
                        dnsType = config.dnsType.name,
                        dnsServer = config.dnsServer,
                        strictRoute = config.strictRoute,
                        probeUrl = config.probeUrls.firstOrNull() ?: AppSettings.DEFAULT_PROBES.first(),
                    ),
                )
            }.onFailure { connectError = it.message ?: it.javaClass.simpleName }
        }
    }

    fun disconnect() = container.vpnController.disconnect()

    /** Connects a single, explicitly chosen node (from the PASSED list). */
    fun connectNode(node: ir.subrunner.domain.Node) {
        val intent = container.vpnController.consentIntent()
        if (intent != null) {
            consentRequest = intent
            pendingNode = node
            return
        }
        startTunnelWith(listOf(node))
    }

    private var pendingNode: ir.subrunner.domain.Node? = null

    private fun startTunnelWith(nodes: List<ir.subrunner.domain.Node>) {
        viewModelScope.launch {
            connectError = null
            val config = settingsFlow.value
            container.vpnController.attach()
            runCatching {
                container.vpnController.connect(
                    candidates = nodes,
                    options = VpnRuntimeOptions(
                        mtu = config.mtu,
                        ipv6Policy = config.ipv6Policy.name,
                        dnsType = config.dnsType.name,
                        dnsServer = config.dnsServer,
                        strictRoute = config.strictRoute,
                        probeUrl = config.probeUrls.firstOrNull() ?: AppSettings.DEFAULT_PROBES.first(),
                    ),
                )
            }.onFailure { connectError = it.message ?: it.javaClass.simpleName }
        }
    }

    fun togglePin(nodeId: Long, pinned: Boolean) {
        viewModelScope.launch {
            container.nodeRepository.setPinned(nodeId, pinned)
        }
    }

    // ---- settings -----------------------------------------------------------

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch {
            val before = settingsFlow.value
            container.settings.update(transform)
            val after = transform(before)
            if (after.langKey() != before.langKey()) applyLanguageChoice(after.language)
            if (after.region != before.region) {
                container.sourceRepository.applyRegion(after.region)
            }
            if (after.backgroundEnabled != before.backgroundEnabled ||
                after.backgroundIntervalHours != before.backgroundIntervalHours
            ) {
                ir.subrunner.worker.Scheduler.schedule(app, after)
            }
        }
    }

    private fun AppSettings.langKey(): String = language

    fun acceptDisclosure() {
        viewModelScope.launch {
            container.settings.update {
                it.copy(disclosureAccepted = true, disclosureAcceptedAt = System.currentTimeMillis())
            }
        }
    }

    // ---- health -------------------------------------------------------------

    fun refreshHealth() {
        viewModelScope.launch {
            val config = settingsFlow.value
            val report = container.deviceHealth.inspect(config.profileOverride, config.deviceClassOverride)
            healthReport = report
            val failMap = failures.value
            val diagnosed = Diagnosis.diagnose(
                DiagnosisInput(
                    health = report,
                    vpn = vpnState.value,
                    lastFailCodes = container.nodeRepository.statusCounts().entries
                        .filter { it.key.startsWith("FAIL") }
                        .associate { it.key to it.value },
                    passedCount = passedCount.value,
                    ttlHours = config.passedTtlHours,
                    engineVersion = BuildConfig.SING_BOX_VERSION,
                ),
            )
            diagnoses = if (failMap.isNotEmpty() && diagnosed.size == 1) {
                diagnosed + Diagnosis.diagnose(
                    DiagnosisInput(null, vpnState.value, failMap, passedCount.value, config.passedTtlHours),
                )
            } else {
                diagnosed
            }
            container.settings.update { it.copy(lastHealthCheckAt = System.currentTimeMillis()) }
        }
    }

    fun openSetting(action: String?) = container.deviceHealth.openSettings(action)

    fun openComponent(component: String?): Boolean = container.deviceHealth.openComponent(component)

    // ---- transfer -----------------------------------------------------------

    fun exportCatalog() {
        viewModelScope.launch {
            runCatching {
                val nodes = container.nodeRepository.allNodes()
                val states = nodes.mapNotNull { entity ->
                    container.nodeRepository.state(entity.id)?.let { entity.id to it }
                }.toMap()
                CatalogTransfer.export(app, nodes, states, BuildConfig.VERSION_NAME)
            }.onSuccess {
                exportedFile = it
                transferResult = "exported ${it.name}"
            }.onFailure { transferResult = it.javaClass.simpleName }
        }
    }

    fun importCatalog(uri: Uri) {
        viewModelScope.launch {
            runCatching { CatalogTransfer.import(app, uri, container.database) }
                .onSuccess { transferResult = "imported=${it.imported} rejected=${it.rejected} dupes=${it.duplicates}" }
                .onFailure { transferResult = it.javaClass.simpleName }
        }
    }

    fun clearLogs() {
        viewModelScope.launch { container.logRepository.clear() }
    }

    fun dismissMessage() {
        message = null
        transferResult = null
        connectError = null
        testError = null
        importError = null
    }

    fun searchLogs(query: String): Flow<List<String>> = kotlinx.coroutines.flow.flow {
        if (query.isBlank()) {
            emit(emptyList())
        } else {
            emit(container.logRepository.search(query).map { "${it.level}/${it.tag}: ${it.message}" })
        }
    }

    fun refreshSourcesCaches() {
        viewModelScope.launch { container.nodeRepository.expirePassed() }
    }

    fun engineVersion(): String = BuildConfig.SING_BOX_VERSION

    fun upstreamCommit(): String = BuildConfig.SING_BOX_COMMIT

    fun dnsTypes(): List<DnsServerType> = DnsServerType.entries

    fun ipv6Policies(): List<Ipv6Policy> = Ipv6Policy.entries
}
