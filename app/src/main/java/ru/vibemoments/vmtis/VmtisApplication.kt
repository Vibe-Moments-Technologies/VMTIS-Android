package ru.vibemoments.vmtis

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import ru.vibemoments.vmtis.catalog.iconClient
import ru.vibemoments.vmtis.catalog.OfficialCatalogRepository
import ru.vibemoments.vmtis.core.ApkInstaller
import ru.vibemoments.vmtis.core.AppContainer
import ru.vibemoments.vmtis.core.AppContainerProvider
import ru.vibemoments.vmtis.core.PackageStateReader
import ru.vibemoments.vmtis.install.AndroidPackageStateReader
import ru.vibemoments.vmtis.install.InstallCoordinator
import ru.vibemoments.vmtis.sources.SourcesRepository
import ru.vibemoments.vmtis.updates.UpdateChecker
import ru.vibemoments.vmtis.updates.UpdateWorker

class VmtisApplication : Application(), AppContainerProvider, ImageLoaderFactory {

    // Icons are keyed by URL. Keep cached artwork usable past GitHub's short HTTP expiry.
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .okHttpClient { iconClient() }
        .respectCacheHeaders(false)
        .build()

    /** Single coordinator shared by all screens; enforces one active download at a time. */
    val installCoordinator: InstallCoordinator by lazy { InstallCoordinator(this, AndroidPackageStateReader(this)) }

    override val container: AppContainer by lazy {
        object : AppContainer {
            override val catalogRepository: OfficialCatalogRepository by lazy { OfficialCatalogRepository(this@VmtisApplication) }
            override val sourcesRepository: SourcesRepository by lazy { SourcesRepository(this@VmtisApplication) }
            override val packageState: PackageStateReader by lazy { AndroidPackageStateReader(this@VmtisApplication) }
            override val installer: ApkInstaller by lazy { NoopInstaller() }
            override val updateChecker: UpdateChecker by lazy { UpdateChecker(catalogRepository, packageState, sourcesRepository) }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val prefs = getSharedPreferences("vmtis_ui_settings", MODE_PRIVATE)
        if (prefs.getBoolean("risk_accepted_v1", false) && prefs.getBoolean("background_checks", true)) {
            UpdateWorker.schedule(this)
        } else UpdateWorker.cancel(this)
    }

    /** Kept for the shared contract; screens use [installCoordinator] directly. */
    private class NoopInstaller : ApkInstaller {
        override suspend fun install(sourceId: String, release: ru.vibemoments.vmtis.catalog.AndroidRelease) =
            ru.vibemoments.vmtis.core.InstallProgress.Failed("Используется InstallCoordinator")
    }
}
