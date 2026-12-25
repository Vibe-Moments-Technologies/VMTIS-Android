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
import ru.vibemoments.vmtis.core.InstalledApp
import ru.vibemoments.vmtis.core.PackageStateReader
import ru.vibemoments.vmtis.core.UpdateStatus
import ru.vibemoments.vmtis.core.updateStatusFor
import java.util.concurrent.TimeUnit

/** One update candidate detected for an installed app. */
data class UpdateCandidate(
    val sourceId: String,
    val release: AndroidRelease,
    val installed: InstalledApp,
)

/** Result of a background or on-demand update check. */
data class UpdateCheckResult(val candidates: List<UpdateCandidate>, val checkedSources: Int, val error: String? = null)

internal fun availableUpdates(
    releases: List<Pair<String, AndroidRelease>>,
    installed: Map<String, InstalledApp>,
    deviceApi: Int,
): List<UpdateCandidate> = releases.mapNotNull { (id, release) ->
    val current = installed[release.packageName] ?: return@mapNotNull null
    if (updateStatusFor(current, release) == UpdateStatus.UPDATE_AVAILABLE && (release.minSdk ?: 1) <= deviceApi)
        UpdateCandidate(id, release, current) else null
}

class UpdateChecker(
    private val catalog: ru.vibemoments.vmtis.catalog.OfficialCatalogRepository,
    private val packageState: PackageStateReader,
    private val sources: ru.vibemoments.vmtis.sources.SourcesRepository,
) {
    suspend fun check() = withContext(Dispatchers.IO) {
        val channels = sources.subscriptionsSnapshot().associate { "${it.sourceId}:${it.packageName}" to it.channel }
        val loaded = catalog.load(true)
        catalog.refreshIcons(loaded)
        evaluate(loaded, channelPreferences = channels)
    }

    suspend fun evaluate(
        state: ru.vibemoments.vmtis.catalog.OfficialCatalogState,
        snapshot: Map<String, InstalledApp>? = null,
        channelPreferences: Map<String, Channel> = emptyMap(),
    ): UpdateCheckResult {
        val feeds = state.feeds.mapNotNull { (id, feed) ->
            (feed as? ru.vibemoments.vmtis.catalog.SourceFeedState.Ready)?.let { id to it }
        }
        val releases = feeds.flatMap { (id, feed) ->
            feed.source.groupedApps().mapNotNull { app ->
                app.latestAllowedBy(channelPreferences["$id:${app.packageName}"] ?: Channel.STABLE)?.let { id to it }
            }
        }
        val installed = snapshot ?: packageState.installedSubset(releases.map { it.second.packageName }.toSet())
        val candidates = availableUpdates(releases, installed, android.os.Build.VERSION.SDK_INT)
        val incomplete = state.fromCache || feeds.isEmpty() || feeds.size != state.feeds.size || feeds.any { it.second.skipped > 0 }
        return UpdateCheckResult(candidates, feeds.size, if (incomplete) "Часть данных недоступна или устарела" else null)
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
        val prefs = applicationContext.getSharedPreferences("vmtis_ui_settings", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("risk_accepted_v1", false) || !prefs.getBoolean("background_checks", true)) return Result.success()
        val result = checker.check()
        if (result.error == null) prefs.edit().putLong(LAST_CHECK, System.currentTimeMillis()).apply()
        if (!prefs.getBoolean("notifications", true) || !prefs.getBoolean("background_checks", true)) return Result.success()
        if (result.error != null) return Result.retry()
        if (result.candidates.isEmpty()) clear(applicationContext)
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
        val open = android.content.Intent(applicationContext, ru.vibemoments.vmtis.MainActivity::class.java)
            .putExtra("updates", true).addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val names = candidates.joinToString(", ") { it.release.name }
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setContentIntent(android.app.PendingIntent.getActivity(applicationContext, 1, open,
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT))
            .setOnlyAlertOnce(true)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Доступны обновления")
            .setContentText(names)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(NOTIFICATION_ID, notification) }
    }

    companion object {
        const val LAST_CHECK = "last_successful_update_check"
        const val CHANNEL_ID = "vmtis_updates"
        private const val NOTIFICATION_ID = 1001
        private const val WORK_NAME = "vmtis-periodic-update-check"

        fun clear(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)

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
