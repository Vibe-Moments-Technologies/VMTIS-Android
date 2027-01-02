package ru.vibemoments.vmtis.ui

import android.content.Context
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.vibemoments.vmtis.VmtisApplication
import ru.vibemoments.vmtis.catalog.AndroidRelease
import ru.vibemoments.vmtis.catalog.Channel
import ru.vibemoments.vmtis.catalog.GroupedApp
import ru.vibemoments.vmtis.catalog.OfficialCatalogState
import ru.vibemoments.vmtis.catalog.SourceFeedState
import ru.vibemoments.vmtis.core.InstalledApp
import ru.vibemoments.vmtis.core.InstallProgress
import ru.vibemoments.vmtis.core.UpdateStatus
import ru.vibemoments.vmtis.core.appContainer
import ru.vibemoments.vmtis.core.updateStatusFor
import ru.vibemoments.vmtis.sources.SourcePreview
import ru.vibemoments.vmtis.sources.UserSource
import ru.vibemoments.vmtis.install.PackageAddedObserver
import ru.vibemoments.vmtis.updates.UpdateCandidate
import ru.vibemoments.vmtis.updates.UpdateWorker
import ru.vibemoments.vmtis.updates.canClearUpdates
import ru.vibemoments.vmtis.updates.hasFreshFeeds

/** One catalog entry: one app, one selected channel, one install action. */
data class AppRowUi(
    val app: GroupedApp,
    val sourceId: String,
    val sourceName: String,
    val selectedChannel: Channel,
    val release: AndroidRelease?,
    val installed: InstalledApp?,
    val status: UpdateStatus?,
)

/** Trust disclosure for a first install without an independently trusted signer. */
data class TrustPrompt(
    val release: AndroidRelease,
    val signerSha256: List<String>,
    val deferred: CompletableDeferred<Boolean>,
)

data class AppSettings(
    val darkTheme: Boolean? = null, // null = follow system
    val backgroundChecks: Boolean = true,
    val notifications: Boolean = true,
    val removeInstalledApks: Boolean = false,
)

data class UiState(
    val official: OfficialCatalogState = OfficialCatalogState(loading = true),
    val officialRows: List<AppRowUi> = emptyList(),
    val userSources: List<UserSource> = emptyList(),
    val userRows: List<AppRowUi> = emptyList(),
    val updates: List<UpdateCandidate> = emptyList(),
    val updatesChecking: Boolean = false,
    val lastCheck: Long = 0L,
    val updatesChecked: Boolean = false,
    val updatesError: String? = null,
    val canInstall: Boolean = false,
    val canNotify: Boolean = false,
    val preview: SourcePreview? = null,
    val previewLoading: Boolean = false,
    val message: String? = null,
    val installProgress: Map<String, InstallProgress> = emptyMap(),
    val cachedFiles: Map<String, Long> = emptyMap(),
    val activeKey: String? = null,
    val trustPrompt: TrustPrompt? = null,
    val selectedApp: AppDetail? = null,
    val addSheetOpen: Boolean = false,
    val settings: AppSettings = AppSettings(),
)

/** Selected app + its available channels and source metadata. */
data class AppDetail(
    val sourceId: String,
    val sourceName: String,
    val app: GroupedApp,
    val installed: InstalledApp?,
    val selectedChannel: Channel,
    val isUserSource: Boolean,
    val release: AndroidRelease?,
) {
}

/** Action state for a given release, exposed to buttons. */
enum class InstallAction {
    DOWNLOAD_AND_INSTALL, // not cached yet
    INSTALL,              // verified APK in cache
    CANCEL,               // downloading right now
    HANDOFF,              // system installer open
    UNAVAILABLE,          // installed version is newer or equal
}

class StoreViewModel(private val context: VmtisApplication) : ViewModel() {
    private val container = context.appContainer
    private val coordinator = context.installCoordinator
    private val prefs = context.getSharedPreferences("vmtis_ui_settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(UiState(settings = loadSettings()))
    val state: StateFlow<UiState> = _state.asStateFlow()
    private val catalogLock = Mutex()
    private val repository = container.catalogRepository
    private val pendingChannels = mutableMapOf<String, Channel>()
    private var foreground = false
    private val packageObserver = PackageAddedObserver(context, viewModelScope) { refreshInstalledState() }

    init {
        viewModelScope.launch {
            coordinator.state.collect { s ->
                _state.update { it.copy(installProgress = s.progress, cachedFiles = s.cachedFiles, activeKey = s.activeKey) }
            }
        }
        viewModelScope.launch {
            repository.latest.filterNotNull().collect { applyCatalog(it) }
        }
        refreshOfficial()

        packageObserver.register()
    }

    override fun onCleared() {
        packageObserver.unregister()
    }

    fun setForeground(active: Boolean) {
        foreground = active
        if (active) refreshInstalledState()
    }

    fun refreshInstalledState() {
        val manager = context.getSystemService(android.app.NotificationManager::class.java)
        _state.update { it.copy(canInstall = context.packageManager.canRequestPackageInstalls(),
            canNotify = manager?.areNotificationsEnabled() == true &&
                manager.getNotificationChannel(UpdateWorker.CHANNEL_ID)?.importance != android.app.NotificationManager.IMPORTANCE_NONE) }
        viewModelScope.launch { coordinator.refreshCache(_state.value.settings.removeInstalledApks) }
        if (!_state.value.updatesChecking) viewModelScope.launch { applyCatalog() }
    }

    fun showMessage(text: String) = _state.update { it.copy(message = text) }

    private fun checkFailed() {
        val message = "Не удалось проверить версии. Повторите проверку позже."
        _state.update { it.copy(official = it.official.copy(loading = false), updatesChecking = false,
            updatesChecked = true, updatesError = message, message = message) }
    }

    private suspend fun applyCatalog(newCatalog: OfficialCatalogState? = null) = catalogLock.withLock {
        val loaded = repository.latest.value ?: newCatalog ?: _state.value.official
        val (rows, result) = try {
            withContext(Dispatchers.IO) {
                val channels = loadChannelPrefs()
                val feeds = loaded.feeds.mapNotNull { (id, feed) ->
                    (feed as? SourceFeedState.Ready)?.let { Triple(id, it.source.name, it.source.groupedApps()) }
                }
                val installed = container.packageState.installedSubset(feeds.flatMap { it.third }.map { it.packageName }.toSet())
                val rows = feeds.flatMap { (id, name, apps) -> buildRowsFor(id, name, apps, channels, installed) }
                rows to container.updateChecker.evaluate(loaded, installed, channels)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            if (!loaded.loading) checkFailed()
            return@withLock
        }
        // A worker may have finished while PackageManager or DataStore was being read.
        val latest = repository.latest.value
        if (latest != null && loaded !== latest) return@withLock
        val complete = loaded === latest && loaded.hasFreshFeeds() && result.error == null
        if (complete && newCatalog === loaded) prefs.edit { putLong(UpdateWorker.LAST_CHECK, loaded.checkedAt) }
        val lastCheck = prefs.getLong(UpdateWorker.LAST_CHECK, 0L)
        if (loaded.canClearUpdates(repository.latest.value, result)) UpdateWorker.clear(context)
        _state.update { old ->
            val detail = old.selectedApp?.let { d ->
                rows.find { it.sourceId == d.sourceId && it.app.packageName == d.app.packageName }?.let {
                    d.copy(app = it.app, installed = it.installed, selectedChannel = it.selectedChannel, release = it.release).withPendingChannel()
                }
            }
            val checking = if (newCatalog == null) old.updatesChecking else loaded.loading
            old.copy(official = loaded.copy(loading = checking), officialRows = rows, selectedApp = detail, updates = result.candidates,
                updatesChecking = checking, updatesChecked = !checking, lastCheck = lastCheck, updatesError = result.error)
        }
    }

    private fun loadSettings(): AppSettings = AppSettings(
        darkTheme = if (prefs.contains("dark_theme")) prefs.getInt("dark_theme", -1).let { if (it == -1) null else it == 1 } else null,
        backgroundChecks = prefs.getBoolean("background_checks", true),
        notifications = prefs.getBoolean("notifications", true),
        removeInstalledApks = prefs.getBoolean("remove_installed_apks", false),
    )

    fun setTheme(value: Boolean?) {
        if (value == _state.value.settings.darkTheme) return
        prefs.edit { putInt("dark_theme", when (value) { null -> -1; true -> 1; false -> 0 }) }
        _state.update { it.copy(settings = it.settings.copy(darkTheme = value)) }
    }

    fun setBackgroundChecks(enabled: Boolean) {
        if (!enabled) UpdateWorker.clear(context)
        prefs.edit { putBoolean("background_checks", enabled) }
        if (enabled) UpdateWorker.schedule(context) else UpdateWorker.cancel(context)
        _state.update { it.copy(settings = it.settings.copy(backgroundChecks = enabled)) }
    }

    fun setNotifications(enabled: Boolean) {
        if (!enabled) UpdateWorker.clear(context)
        prefs.edit { putBoolean("notifications", enabled) }
        _state.update { it.copy(settings = it.settings.copy(notifications = enabled)) }
    }

    fun setRemoveInstalledApks(enabled: Boolean) {
        prefs.edit { putBoolean("remove_installed_apks", enabled) }
        _state.update { it.copy(settings = it.settings.copy(removeInstalledApks = enabled)) }
        if (enabled) viewModelScope.launch { coordinator.refreshCache(true) }
    }

    fun clearDownloadCache() {
        viewModelScope.launch {
            val cleared = withContext(Dispatchers.IO) { runCatching { coordinator.clearCache() }.getOrDefault(false) }
            showMessage(if (cleared) "Загрузки очищены" else "Не удалось удалить все файлы. Повторите после завершения загрузок.")
        }
    }

    private suspend fun askTrust(release: AndroidRelease, signers: List<String>): Boolean {
        val answer = CompletableDeferred<Boolean>()
        _state.update { it.copy(trustPrompt = TrustPrompt(release, signers, answer)) }
        return try {
            answer.await()
        } finally {
            _state.update { it.copy(trustPrompt = null) }
        }
    }

    fun answerTrustPrompt(consent: Boolean) {
        val prompt = _state.value.trustPrompt ?: return
        _state.update { it.copy(trustPrompt = null) }
        prompt.deferred.complete(consent)
    }

    fun refreshOfficial(force: Boolean = false) {
        if (_state.value.updatesChecking) return
        _state.update { it.copy(updatesChecking = true, official = it.official.copy(loading = true)) }
        viewModelScope.launch {
            val loaded = try {
                if (_state.value.officialRows.isEmpty() && repository.latest.value == null) {
                    withContext(Dispatchers.IO) { repository.cached() }?.let { applyCatalog(it) }
                }
                repository.load(force)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                checkFailed()
                return@launch
            }
            repository.refreshIcons(loaded)
        }
    }

    private fun buildRowsFor(
        sourceId: String,
        sourceName: String,
        apps: List<GroupedApp>,
        channelPrefs: Map<String, Channel>,
        installed: Map<String, InstalledApp>,
    ): List<AppRowUi> {
        return apps.map { app ->
            val key = "$sourceId:${app.packageName}"
            val channel = channelPrefs[key] ?: Channel.STABLE
            val release = app.latestAllowedBy(channel, android.os.Build.VERSION.SDK_INT)
            val inst = installed[app.packageName]
            AppRowUi(app, sourceId, sourceName, channel, release, inst, release?.let { updateStatusFor(inst, it) })
        }
    }

    private suspend fun loadChannelPrefs(): Map<String, Channel> =
        container.sourcesRepository.subscriptionsSnapshot().associate { "${it.sourceId}:${it.packageName}" to it.channel }

    private fun AppDetail.withPendingChannel(): AppDetail {
        val choice = pendingChannels["$sourceId:${app.packageName}"] ?: return this
        return copy(selectedChannel = choice, release = app.latestAllowedBy(choice, android.os.Build.VERSION.SDK_INT))
    }

    fun openApp(detail: AppDetail) = _state.update { it.copy(selectedApp = detail.withPendingChannel()) }
    fun closeApp() = _state.update { it.copy(selectedApp = null) }

    fun selectChannel(channel: Channel) {
        val current = _state.value.selectedApp ?: return
        if (current.selectedChannel == channel) return
        val key = "${current.sourceId}:${current.app.packageName}"
        if (_state.value.activeKey?.startsWith("$key:") == true) return
        pendingChannels[key] = channel
        _state.update { it.copy(selectedApp = current.withPendingChannel()) }
        viewModelScope.launch {
            catalogLock.withLock {
                if (pendingChannels[key] != channel) return@launch
                try {
                    container.sourcesRepository.subscribe(current.sourceId, current.app.packageName, channel)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    showMessage("Не удалось сохранить канал. Проверьте свободное место и повторите попытку.")
                }
                if (pendingChannels[key] != channel) return@launch
                pendingChannels.remove(key)
            }
            applyCatalog()
        }
    }

    /** Derived button state: download / install / cancel / handoff / unavailable. */
    fun actionFor(sourceId: String, release: AndroidRelease, status: UpdateStatus): InstallAction {
        val key = coordinator.keyOf(sourceId, release)
        val progress = _state.value.installProgress[key]
        if (progress is InstallProgress.Downloading) return InstallAction.CANCEL
        if (progress is InstallProgress.Verifying || progress is InstallProgress.AwaitingUserConsent) return InstallAction.HANDOFF
        if ((release.minSdk ?: 1) > android.os.Build.VERSION.SDK_INT) return InstallAction.UNAVAILABLE
        if (status == UpdateStatus.UP_TO_DATE) return InstallAction.UNAVAILABLE
        if (status == UpdateStatus.DOWNGRADE_OR_SAME_FAMILY) return InstallAction.UNAVAILABLE
        return if (_state.value.cachedFiles.contains(coordinator.cacheKey(release))) InstallAction.INSTALL else InstallAction.DOWNLOAD_AND_INSTALL
    }

    fun startOrCancel(sourceId: String, release: AndroidRelease) {
        val key = coordinator.keyOf(sourceId, release)
        if (_state.value.installProgress[key] is InstallProgress.Downloading) {
            viewModelScope.launch {
                coordinator.cancel()
                showMessage("Загрузка отменена")
            }
            return
        }
        if (_state.value.activeKey != null) {
            showMessage("Дождитесь завершения текущей загрузки или отмените её.")
            return
        }
        fun stillSelected() = _state.value.selectedApp?.let { it.sourceId == sourceId && it.release == release } == true
        viewModelScope.launch {
            coordinator.downloadAndInstall(sourceId, release, ::askTrust, { foreground && stillSelected() }) { result ->
                if (result is InstallProgress.Failed && !stillSelected()) showMessage(result.reason)
            }
        }
    }

    fun checkUpdates() = refreshOfficial(true)

    fun openAddSheet() = _state.update { it.copy(addSheetOpen = true, preview = null) }
    fun closeAddSheet() = _state.update { it.copy(addSheetOpen = false, preview = null, previewLoading = false) }

    fun previewSource(url: String) {
        viewModelScope.launch {
            _state.update { it.copy(previewLoading = true, preview = null) }
            val preview = withContext(Dispatchers.IO) { container.sourcesRepository.preview(url) }
            _state.update { it.copy(previewLoading = false, preview = preview) }
        }
    }

    fun confirmAddSource(preview: SourcePreview.Valid) {
        viewModelScope.launch {
            val res = container.sourcesRepository.addConfirmed(preview.url, preview.source.name)
            _state.update {
                it.copy(
                    addSheetOpen = false,
                    preview = null,
                    message = res.fold(
                        onSuccess = { s -> "Источник «${s.name}» добавлен" },
                        onFailure = { "Не удалось сохранить источник. Проверьте адрес и свободное место." },
                    ),
                )
            }
        }
    }

    fun removeSource(sourceId: String) {
        viewModelScope.launch {
            container.sourcesRepository.remove(sourceId)
            _state.update { it.copy(message = "Источник удалён. Установленные приложения не затронуты.") }
        }
    }

    fun consumeMessage() = _state.update { it.copy(message = null) }
}
