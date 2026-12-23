package ru.vibemoments.vmtis.install

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.vibemoments.vmtis.catalog.AndroidRelease
import ru.vibemoments.vmtis.core.ApkInstaller
import ru.vibemoments.vmtis.core.InstallProgress
import ru.vibemoments.vmtis.core.InstalledApp
import ru.vibemoments.vmtis.core.PackageStateReader
import ru.vibemoments.vmtis.core.UpdateStatus
import ru.vibemoments.vmtis.core.updateStatusFor

/**
 * Downloads, verifies and hands off one APK to Android's PackageInstaller.
 * Never bypasses Android consent, signature or downgrade checks.
 */
class DefaultApkInstaller(
    private val context: Context,
    private val packageState: PackageStateReader,
) : ApkInstaller {

    private val downloader = ApkDownloader(context)
    private val verifier = ApkVerifier(ApkMetadataInspector(context))
    private val handoff = PackageInstallerHandoff(context)

    /**
     * [onTrustWarning] must return true when the user explicitly consents to installing
     * an APK whose publisher identity is not independently verified. Called only for a
     * first install (or when the feed declares no signing certificate fingerprint).
     */
    var onTrustWarning: suspend (AndroidRelease, List<String>) -> Boolean = { _, _ -> false }

    var onProgress: (InstallProgress) -> Unit = {}

    override suspend fun install(sourceId: String, release: AndroidRelease): InstallProgress =
        withContext(Dispatchers.IO) {
            try {
                val installed: InstalledApp? = packageState.installed(release.packageName)
                when (updateStatusFor(installed, release)) {
                    UpdateStatus.DOWNGRADE_OR_SAME_FAMILY -> {
                        return@withContext InstallProgress.Failed(
                            "Установленная версия новее (${installed?.versionCode}); обновление до ${release.versionCode} невозможно без обхода защиты Android",
                        )
                    }
                    UpdateStatus.UP_TO_DATE -> {
                        return@withContext InstallProgress.Failed("Уже установлена актуальная версия ${release.version}")
                    }
                    else -> Unit
                }

                onProgress(InstallProgress.Downloading(0, release.size))
                val download = downloader.download(release.downloadUrl, release) { read, total ->
                    onProgress(InstallProgress.Downloading(read, total))
                }
                onProgress(InstallProgress.Verifying("SHA-256 и метаданные APK"))
                val facts = verifier.verify(download, release)

                // First install without an independently trusted fingerprint: disclose and require consent.
                val isFirstInstall = installed == null
                if (isFirstInstall && verifier.trustIsUnverified(release)) {
                    val consent = onTrustWarning(
                        release,
                        facts.signerSha256,
                    )
                    if (!consent) return@withContext InstallProgress.Failed(
                        "Установка отменена: подлинность издателя не подтверждена",
                    )
                }

                onProgress(InstallProgress.AwaitingUserConsent)
                when (val statusText = handoff.install(download.file)) {
                    "Установлено" -> InstallProgress.Installed
                    else -> InstallProgress.Failed(statusText)
                }
            } catch (e: SecurityException) {
                InstallProgress.Failed(e.message ?: "Нет разрешения на установку")
            } catch (e: Exception) {
                InstallProgress.Failed(e.message ?: "Ошибка установки")
            }
        }
}
