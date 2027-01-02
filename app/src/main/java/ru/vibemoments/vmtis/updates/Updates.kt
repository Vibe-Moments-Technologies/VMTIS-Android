package ru.vibemoments.vmtis.updates

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.edit
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.vibemoments.vmtis.catalog.AndroidRelease
import ru.vibemoments.vmtis.catalog.Channel
import ru.vibemoments.vmtis.catalog.OfficialCatalogState
import ru.vibemoments.vmtis.catalog.SourceFeedState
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

// Unsupported records need a publisher fix, not an endless WorkManager retry.
internal fun OfficialCatalogState.hasFreshFeeds(): Boolean =
    feeds.isNotEmpty() && !fromCache && feeds.values.all { it is SourceFeedState.Ready && !it.fromCache }

// Only a complete check of the current snapshot can invalidate a previously posted update.
internal fun OfficialCatalogState.canClearUpdates(latest: OfficialCatalogState?, result: UpdateCheckResult) =
    this === latest && !loading && hasFreshFeeds() && result.error == null && result.candidates.isEmpty()

private fun OfficialCatalogState.isFresh(id: String) = (feeds[id] as? SourceFeedState.Ready)?.fromCache == false

internal fun OfficialCatalogState.freshCandidates(candidates: List<UpdateCandidate>) =
    candidates.filter { isFresh(it.sourceId) }

internal fun UpdateCandidate.notificationKey() = "$sourceId:${release.packageName}:${release.versionCode}"

// Keep only the last known versions for a temporarily unavailable source.
internal fun OfficialCatalogState.notificationHistory(previous: Set<String>, current: Set<String>) =
    current + previous.filterNot { isFresh(it.substringBefore(':')) }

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
    suspend fun check() = checkWithCatalog().second

    internal suspend fun checkWithCatalog() = withContext(Dispatchers.IO) {
        val loaded = catalog.load(true)
        catalog.refreshIcons(loaded)
        val channels = sources.subscriptionsSnapshot().associate { "${it.sourceId}:${it.packageName}" to it.channel }
        loaded to evaluate(loaded, channelPreferences = channels)
    }

    suspend fun evaluate(
        state: OfficialCatalogState,
        snapshot: Map<String, InstalledApp>? = null,
        channelPreferences: Map<String, Channel> = emptyMap(),
    ): UpdateCheckResult {
        val feeds = state.feeds.mapNotNull { (id, feed) ->
            (feed as? SourceFeedState.Ready)?.let { id to it }
        }
        val releases = feeds.flatMap { (id, feed) ->
            feed.source.groupedApps().mapNotNull { app ->
                val channel = channelPreferences["$id:${app.packageName}"] ?: Channel.STABLE
                app.latestAllowedBy(channel, Build.VERSION.SDK_INT)?.let { id to it }
            }
        }
        val installed = snapshot ?: packageState.installedSubset(releases.map { it.second.packageName }.toSet())
        val candidates = availableUpdates(releases, installed, android.os.Build.VERSION.SDK_INT)
        val incomplete = !state.hasFreshFeeds() || feeds.any { it.second.skipped > 0 }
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
        val (state, result) = try {
            checker.checkWithCatalog()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return retryOnce()
        }
        if (isStopped || !prefs.getBoolean("background_checks", true) ||
            app.container.catalogRepository.latest.value !== state) return Result.success()
        val fresh = state.hasFreshFeeds()
        if (fresh && result.error == null) prefs.edit { putLong(LAST_CHECK, state.checkedAt) }
        val candidates = state.freshCandidates(result.candidates)
        if (state.canClearUpdates(app.container.catalogRepository.latest.value, result)) clear(applicationContext)
        if (candidates.isNotEmpty() && prefs.getBoolean("notifications", true)) {
            notify(candidates, prefs, state)
        }
        return if (fresh) Result.success() else retryOnce()
    }

    private fun retryOnce(): Result = if (runAttemptCount == 0) Result.retry() else Result.success()

    private fun notify(candidates: List<UpdateCandidate>, prefs: SharedPreferences, state: OfficialCatalogState) {
        if (Build.VERSION.SDK_INT >= 33 && applicationContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) return
        val nm = applicationContext.getSystemService(NotificationManager::class.java) ?: return
        if (!nm.areNotificationsEnabled()) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Обновления", NotificationManager.IMPORTANCE_DEFAULT),
        )
        if (nm.getNotificationChannel(CHANNEL_ID)?.importance == NotificationManager.IMPORTANCE_NONE) return

        val previous = prefs.getStringSet(NOTIFIED, null).orEmpty()
        val keys = candidates.mapTo(mutableSetOf()) { it.notificationKey() }
        if (previous.containsAll(keys)) {
            if (!state.hasFreshFeeds() || previous == keys) return
            // A smaller set may refresh a visible notification but must not restore a dismissed one.
            if (nm.activeNotifications.none { it.id == NOTIFICATION_ID }) {
                prefs.edit { putStringSet(NOTIFIED, keys) }
                return
            }
        }
        val open = android.content.Intent(applicationContext, ru.vibemoments.vmtis.MainActivity::class.java)
            .putExtra("updates", true).addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val names = candidates.joinToString("\n", limit = 4, truncated = "…") {
            "${it.release.name.take(64)} · ${it.release.version.take(40)}"
        }
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setContentIntent(android.app.PendingIntent.getActivity(applicationContext, 1, open,
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT))
            .setOnlyAlertOnce(true)
            .setSmallIcon(ru.vibemoments.vmtis.R.drawable.vmtis_mark)
            .setContentTitle(if (candidates.size == 1) "Доступно обновление" else "Доступны обновления")
            .setContentText(names.substringBefore('\n'))
            .setStyle(NotificationCompat.BigTextStyle().bigText("$names\nНажмите, чтобы открыть раздел «Обновления»."))
            .setNumber(candidates.size)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .build()
        try {
            nm.notify(NOTIFICATION_ID, notification)
            prefs.edit { putStringSet(NOTIFIED, state.notificationHistory(previous, keys)) }
        } catch (_: SecurityException) {
            // Android can revoke notification access between checking and posting.
        }
    }

    companion object {
        const val LAST_CHECK = "last_successful_update_check"
        const val CHANNEL_ID = "vmtis_updates"
        private const val NOTIFIED = "notified_update_versions"
        private const val NOTIFICATION_ID = 1001
        private const val WORK_NAME = "vmtis-periodic-update-check"

        fun clear(context: Context) {
            context.getSharedPreferences("vmtis_ui_settings", Context.MODE_PRIVATE).edit { remove(NOTIFIED) }
            context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        }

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
