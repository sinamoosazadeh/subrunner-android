package ir.subrunner.worker

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import ir.subrunner.SubRunnerApp
import ir.subrunner.data.TestEvent
import ir.subrunner.data.TestMode
import kotlinx.coroutines.flow.collect
import java.util.concurrent.TimeUnit

/**
 * Background maintenance: refresh the subscription sources, then re-test a bounded number of
 * candidates so the PASSED set does not silently rot.
 *
 * Runs inside the app process (WorkManager never runs in `:vpn` or `:tester`), is constrained to an
 * unmetered network by default and always respects the per-run cap from Settings.
 */
class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = SubRunnerApp.container(applicationContext)
        val settings = container.settings.current()
        if (!settings.backgroundEnabled) return Result.success()

        val lastRun = inputData.getLong(KEY_LAST, 0L)
        if (System.currentTimeMillis() - lastRun < TimeUnit.HOURS.toMillis(1)) return Result.success()

        return try {
            container.logRepository.append("INFO", "worker", "background refresh started")
            val sourceIds = container.sourceRepository.enabled().map { it.id }
            if (sourceIds.isNotEmpty()) {
                container.importPipeline.run(sourceIds).collect { event ->
                    if (event is ir.subrunner.data.ImportEvent.Finished) {
                        container.logRepository.append(
                            "INFO",
                            "worker",
                            "background import: unique=${event.counters.uniqueNodes} supported=${event.counters.supported}",
                        )
                    }
                }
            }
            val vpn = container.vpnController.state.value
            if (vpn.phase != "CONNECTED") {
                var passed = 0
                container.testCoordinator.run(TestMode.TOP_UP, requestedLimit = 60).collect { event ->
                    if (event is TestEvent.Finished) passed = event.summary.passed
                }
                container.logRepository.append("INFO", "worker", "background test: passed=$passed")
            } else {
                container.logRepository.append(
                    "INFO",
                    "worker",
                    "background test skipped: tunnel active (isolation rule)",
                )
            }
            Result.success()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "background refresh failed", e)
            container.logRepository.append("WARN", "worker", "background refresh failed: ${e.javaClass.simpleName}")
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "SubRunnerWorker"
        private const val KEY_LAST = "last_refresh"
        const val UNIQUE_NAME = "subrunner-refresh"
    }
}

object Scheduler {

    fun schedule(context: Context, settings: ir.subrunner.data.AppSettings) {
        if (!settings.backgroundEnabled) {
            cancel(context)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.UNMETERED)
            .setRequiresBatteryNotLow(true)
            .build()
        val interval = settings.backgroundIntervalHours.coerceIn(1, 24).toLong()
        val request = PeriodicWorkRequestBuilder<RefreshWorker>(interval, TimeUnit.HOURS)
            .setConstraints(constraints)
            .addTag(RefreshWorker.UNIQUE_NAME)
            .build()
        runCatching {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                RefreshWorker.UNIQUE_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request,
            )
        }
    }

    fun cancel(context: Context) {
        runCatching { WorkManager.getInstance(context).cancelUniqueWork(RefreshWorker.UNIQUE_NAME) }
    }
}
