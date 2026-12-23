package ru.vibemoments.vmtis

import android.app.Application
import ru.vibemoments.vmtis.catalog.OfficialCatalogRepository
import ru.vibemoments.vmtis.core.ApkInstaller
import ru.vibemoments.vmtis.core.AppContainer
import ru.vibemoments.vmtis.core.AppContainerProvider
import ru.vibemoments.vmtis.core.PackageStateReader
import ru.vibemoments.vmtis.install.AndroidPackageStateReader
import ru.vibemoments.vmtis.install.DefaultApkInstaller
import ru.vibemoments.vmtis.sources.SourcesRepository
import ru.vibemoments.vmtis.updates.UpdateChecker
import ru.vibemoments.vmtis.updates.UpdateWorker

class VmtisApplication : Application(), AppContainerProvider {

    override val container: AppContainer by lazy {
        object : AppContainer {
            override val catalogRepository: OfficialCatalogRepository by lazy { OfficialCatalogRepository(this@VmtisApplication) }
            override val sourcesRepository: SourcesRepository by lazy { SourcesRepository(this@VmtisApplication) }
            override val packageState: PackageStateReader by lazy { AndroidPackageStateReader(this@VmtisApplication) }
            override val installer: ApkInstaller by lazy { DefaultApkInstaller(this@VmtisApplication, packageState) }
            override val updateChecker: UpdateChecker by lazy {
                UpdateChecker(sourcesRepository, packageState)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        // Resource-conscious background checks (~6h), no polling service.
        UpdateWorker.schedule(this)
    }
}
