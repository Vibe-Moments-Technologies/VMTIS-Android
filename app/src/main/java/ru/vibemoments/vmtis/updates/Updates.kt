package ru.vibemoments.vmtis.updates

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import android.app.NotificationChannel
import android.app.NotificationManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.vibemoments.vmtis.catalog.AndroidRelease
import ru.vibemoments.vmtis.catalog.Channel
import ru.vibemoments.vmtis.catalog.FeedClient
import ru.vibemoments.vmtis.core.InstalledApp
import ru.vibemoments.vmtis.core.PackageStateReader
import ru.vibemoments.vmtis.core.UpdateStatus
import ru.vibemoments.vmtis.core.updateStatusFor
import ru.vibemoments.vmtis.sources.SourcesRepository
import java.util.concurrent.TimeUnit

/** One update candidate detected for a subscribed app. */
data class UpdateCandidate(
    val sourceId: String,
    val release: AndroidRelease,
    val installed: InstalledApp,
)

/** Result of a background or on-demand update check. */
data class UpdateCheckResult(val candidates: List<UpdateCandidate>, val checkedSources: Int, val error: String? = null)

/**
 * Checks subscribed channels of user-added sources against installed package state.
 * A higher versionCode on the same package/source/channel is an update candidate.
 */
class UpdateChecker(
    private val sourcesRepository: SourcesRepository,
    private val packageState: PackageStateReader,
    private val feedClient: FeedClient = FeedClient(),
) {
    suspend fun check(): UpdateCheckResult = withContext(Dispatchers.IO) {
        val subscriptions = sourcesRepository.subscriptionsSnapshot()
        if (subscriptions.isEmpty()) return@withContext UpdateCheckResult(emptyList(), 0)
        val sources = sourcesRepository.sourcesSnapshot().associateBy { it.id }
        val installed = packageState.installedSubset(subscriptions.map { it.packageName }.toSet())
        val candidates = mutableListOf<UpdateCandidate>()
        var checked = 0
        var firstError: String? = null

        subscriptions.groupBy { it.sourceId }.forEach { (sourceId, subs) ->
            val userSource = sources[sourceId] ?: return@forEach
            val result = feedClient.fetch(userSource.url)
            if (!result.isSuccess) {
                firstError = firstError ?: result.error
                return@forEach
            }
            checked++
            val grouped = result.source!!.groupedApps().associateBy { it.packageName }
            subs.forEach { sub ->
                val release = grouped[sub.packageName]?.byChannel?.get(sub.channel) ?: return@forEach
                val inst = installed[sub.packageName] ?: return@forEach
                if (updateStatusFor(inst, release) == UpdateStatus.UPDATE_AVAILABLE) {
                    candidates += UpdateCandidate(sourceId, release, inst)
                }
            }
        }
        UpdateCheckResult(candidates.distinctBy { it.sourceId to it.release.packageName }, checked, firstError)
    }
}

/**
 * Periodic background check. Resource-conscious: ~6h minimum interval, network
 * constraint, and no persistent polling service. Never installs anything on its own;
 * external APK updates require explicit user intent.
 */
class UpdateWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as ru.vibemoments.vmtis.core.AppContainerProvider
        val checker = app.container.updateChecker
        val result = checker.check()
        if (result.candidates.isNotEmpty() && canNotify()) {
            notify(result.candidates)
        }
        return Result.success()
    }

    private fun canNotify(): Boolean =
        NotificationManagerCompat.from(applicationContext).areNotificationsEnabled()

    private fun notify(candidates: List<UpdateCandidate>) {
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Обновления", NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
        val names = candidates.joinToString(", ") { it.release.name }
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Доступны обновления")
            .setContentText(names)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(NOTIFICATION_ID, notification) }
    }

    companion object {
        private const val CHANNEL_ID = "vmtis_updates"
        private const val NOTIFICATION_ID = 1001
        private const val WORK_NAME = "vmtis-periodic-update-check"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<UpdateWorker>(6, TimeUnit.HOURS)
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build(),
                )
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }

        fun cancel(context: Context) {
            WorkManager.getInstance(context).cancelUniqueWork(WORK_NAME)
        }
    }
}
