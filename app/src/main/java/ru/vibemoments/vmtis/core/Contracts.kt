package ru.vibemoments.vmtis.core

import android.content.Context
import kotlinx.coroutines.flow.StateFlow
import ru.vibemoments.vmtis.catalog.AndroidRelease
import ru.vibemoments.vmtis.catalog.Channel

/**
 * Shared, workstream-independent contract layer.
 *
 * Everything here is depended on by the UI, sources, install and updates workstreams,
 * so interfaces are agreed up front and kept small. Implementations live in the owning
 * package and are only referenced through these interfaces by other packages.
 */

/** Identifies an installable package inside a specific source. */
data class Subscription(
    val sourceId: String,
    val packageName: String,
    val channel: Channel,
)

/** Installed package facts read from PackageManager. */
data class InstalledApp(
    val packageName: String,
    val versionName: String,
    val versionCode: Long,
    val isSystem: Boolean = false,
)

/** Result of comparing an installed app with a source release. */
enum class UpdateStatus {
    NOT_INSTALLED,
    UP_TO_DATE,
    UPDATE_AVAILABLE,
    DOWNGRADE_OR_SAME_FAMILY, // installed versionCode is greater; not an update
}

fun updateStatusFor(installed: InstalledApp?, release: AndroidRelease): UpdateStatus = when {
    installed == null -> UpdateStatus.NOT_INSTALLED
    installed.versionCode < release.versionCode -> UpdateStatus.UPDATE_AVAILABLE
    installed.versionCode == release.versionCode -> UpdateStatus.UP_TO_DATE
    else -> UpdateStatus.DOWNGRADE_OR_SAME_FAMILY
}

/** Read-only access to installed package state (implemented in install workstream). */
interface PackageStateReader {
    suspend fun installed(packageName: String): InstalledApp?
    suspend fun installedSubset(packageNames: Collection<String>): Map<String, InstalledApp>
}

/** Where a downloaded, verified APK lives before being handed to PackageInstaller. */
data class DownloadedApk(val filePath: String, val packageName: String, val versionCode: Long)

enum class InstallIssue { NETWORK, STORAGE, INTEGRITY, INCOMPATIBLE, INSTALLER, UNKNOWN }

/** Progress of a single install/update. */
sealed interface InstallProgress {
    data object Idle : InstallProgress
    data class Downloading(val bytesRead: Long, val totalBytes: Long) : InstallProgress
    data class Verifying(val stage: String) : InstallProgress
    data object AwaitingUserConsent : InstallProgress
    data object HandedOff : InstallProgress
    data class Failed(val reason: String, val issue: InstallIssue = InstallIssue.UNKNOWN) : InstallProgress
}

/** Install/update entry point (implemented in install workstream). */
interface ApkInstaller {
    /**
     * Download [release] from [sourceId], verify size/hash/metadata/signature claims,
     * then hand the APK to PackageInstaller. Never bypasses Android checks.
     */
    suspend fun install(sourceId: String, release: AndroidRelease): InstallProgress
}

/**
 * Minimal app-wide container resolved from [Context]. Implementations are wired by each
 * owning package; other packages depend only on these interfaces so file ownership stays
 * disjoint.
 */
interface AppContainer {
    val catalogRepository: ru.vibemoments.vmtis.catalog.OfficialCatalogRepository
    val sourcesRepository: ru.vibemoments.vmtis.sources.SourcesRepository
    val packageState: PackageStateReader
    val installer: ApkInstaller
    val updateChecker: ru.vibemoments.vmtis.updates.UpdateChecker
}

/** Convenience accessor for the app container. */
val Context.appContainer: AppContainer
    get() = (applicationContext as AppContainerProvider).container

interface AppContainerProvider {
    val container: AppContainer
}

/** Flows exposed by repositories to the UI are plain kotlinx [StateFlow]s. */
typealias AppStateFlow<T> = StateFlow<T>
