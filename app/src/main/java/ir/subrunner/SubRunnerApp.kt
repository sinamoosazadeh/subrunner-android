package ir.subrunner

import android.app.Application
import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.ConnectivityManager
import android.util.Log
import ir.subrunner.data.AppSettings
import ir.subrunner.data.Catalog
import ir.subrunner.data.CatalogFile
import ir.subrunner.data.ImportPipeline
import ir.subrunner.data.LogRepository
import ir.subrunner.data.NodeRepository
import ir.subrunner.data.RunRepository
import ir.subrunner.data.SettingsRepository
import ir.subrunner.data.SourceRepository
import ir.subrunner.data.TestCoordinator
import ir.subrunner.database.AppDatabase
import ir.subrunner.health.DeviceHealth
import ir.subrunner.health.OemProfiles
import ir.subrunner.network.HttpFetcher
import ir.subrunner.security.Redactor
import ir.subrunner.security.SecretStore
import ir.subrunner.tester.TesterClient
import ir.subrunner.vpn.VpnController
import ir.subrunner.worker.Scheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

/**
 * Manual dependency container.
 *
 * The UI process owns every repository. The `:vpn` and `:tester` processes deliberately create
 * none of these: they only receive explicit payloads, which keeps traffic handling free of the
 * database and keeps a tester crash away from an active tunnel.
 */
class AppContainer(private val context: Context) {

    val database: AppDatabase by lazy { AppDatabase.build(context) }
    val settings: SettingsRepository by lazy { SettingsRepository(context) }
    val redactor: Redactor by lazy { Redactor() }
    val secretStore: SecretStore by lazy { SecretStore() }
    val httpFetcher: HttpFetcher by lazy { HttpFetcher() }
    val catalog: CatalogFile by lazy { Catalog.load(context) }

    val nodeRepository: NodeRepository by lazy { NodeRepository(database) }
    val sourceRepository: SourceRepository by lazy { SourceRepository(database) }
    val runRepository: RunRepository by lazy { RunRepository(database) }
    val logRepository: LogRepository by lazy { LogRepository(database, redactor) }

    val importPipeline: ImportPipeline by lazy {
        ImportPipeline(context, database, httpFetcher, settings)
    }
    val testCoordinator: TestCoordinator by lazy {
        TestCoordinator(context, nodeRepository, settings, runRepository, TesterClient(context), logRepository)
    }
    val vpnController: VpnController by lazy { VpnController(context) }
    val oemProfiles: OemProfiles by lazy { OemProfiles.load(context) }
    val deviceHealth: DeviceHealth by lazy {
        DeviceHealth(
            context,
            connectivity = context.getSystemService(ConnectivityManager::class.java),
            profiles = oemProfiles,
        )
    }

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    fun bootstrap() {
        scope.launch {
            runCatching {
                val current = settings.current()
                sourceRepository.ensureSeeded(catalog, current.region)
                runRepository.repairInterrupted()
                nodeRepository.expirePassed()
                Scheduler.schedule(context, current)
                logRepository.append(
                    "INFO",
                    "app",
                    "SubRunner ${BuildConfig.VERSION_NAME} started · engine ${BuildConfig.SING_BOX_VERSION}",
                )
            }.onFailure { Log.e("SubRunnerApp", "bootstrap failed", it) }
        }
    }

    /** Export directory that the FileProvider exposes for backup/restore. */
    fun exportDir(): File = File(context.filesDir, "export").apply { mkdirs() }
}

class SubRunnerApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        if (isUiProcess()) {
            container.bootstrap()
        }
    }

    private fun isUiProcess(): Boolean {
        val process = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            getProcessName()
        } else {
            runCatching {
                File("/proc/self/cmdline").readText().trim().trimEnd('\u0000')
            }.getOrDefault("")
        }
        return process == packageName || process.endsWith(":ui")
    }

    companion object {
        fun container(context: Context): AppContainer =
            (context.applicationContext as SubRunnerApp).container

        fun isDebuggable(context: Context): Boolean =
            (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

        fun settingsOrDefault(settings: AppSettings?): AppSettings = settings ?: AppSettings()
    }
}
