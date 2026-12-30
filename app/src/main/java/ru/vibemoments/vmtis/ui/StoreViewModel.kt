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
    /** Installed version of the same package from another channel, if any. */
    val installedOther: AndroidRelease? = null,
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
    val cachedKeys: Set<String> = emptySet(),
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
    private var foreground = false
    private val packageObserver = PackageAddedObserver(context, viewModelScope) { refreshInstalledState() }

    init {
        viewModelScope.launch {
            coordinator.state.collect { s ->
                _state.update { it.copy(installProgress = s.progress, cachedKeys = s.cachedKeys, activeKey = s.activeKey) }
            }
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
        if (!_state.value.updatesChecking) viewModelScope.launch { applyCatalog() }
    }

    fun showMessage(text: String) = _state.update { it.copy(message = text) }

    private fun checkFailed() {
        val message = "Не удалось проверить версии. Повторите проверку позже."
        _state.update { it.copy(official = it.official.copy(loading = false), updatesChecking = false,
            updatesChecked = true, updatesError = message, message = message) }
    }

    private suspend fun applyCatalog(newCatalog: OfficialCatalogState? = null, fetched: Boolean = false) = catalogLock.withLock {
        val loaded = newCatalog ?: _state.value.official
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
        if (fetched && loaded.hasFreshFeeds() && result.error == null) {
            prefs.edit { putLong(UpdateWorker.LAST_CHECK, System.currentTimeMillis()) }
        }
        val lastCheck = prefs.getLong(UpdateWorker.LAST_CHECK, 0L)
        if (loaded.hasFreshFeeds() && result.error == null && result.candidates.isEmpty()) UpdateWorker.clear(context)
        _state.update { old ->
            val detail = old.selectedApp?.let { d ->
                rows.find { it.sourceId == d.sourceId && it.app.packageName == d.app.packageName }?.let {
                    d.copy(app = it.app, installed = it.installed, selectedChannel = it.selectedChannel, release = it.release)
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
    )

    fun setTheme(value: Boolean?) {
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
            val repository = container.catalogRepository
            val loaded = try {
                if (_state.value.officialRows.isEmpty()) {
                    withContext(Dispatchers.IO) { repository.cached() }?.let { applyCatalog(it) }
                }
                repository.load(force)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                checkFailed()
                return@launch
            }
            applyCatalog(loaded, fetched = true)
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
            val release = app.latestAllowedBy(channel)
            val inst = installed[app.packageName]
            val installedOther = inst?.let { i ->
                app.byChannel.values.firstOrNull { it.versionCode == i.versionCode }
            }
            AppRowUi(app, sourceId, sourceName, channel, release, inst, release?.let { updateStatusFor(inst, it) }, installedOther)
        }
    }

    private suspend fun loadChannelPrefs(): Map<String, Channel> =
        container.sourcesRepository.subscriptionsSnapshot().associate { "${it.sourceId}:${it.packageName}" to it.channel }

    fun openApp(detail: AppDetail) = _state.update { it.copy(selectedApp = detail) }
    fun closeApp() = _state.update { it.copy(selectedApp = null) }

    fun selectChannel(channel: Channel) {
        val current = _state.value.selectedApp ?: return
        if (current.selectedChannel == channel) return
        if (_state.value.activeKey?.startsWith("${current.sourceId}:${current.app.packageName}:") == true) return
        viewModelScope.launch {
            try {
                container.sourcesRepository.subscribe(current.sourceId, current.app.packageName, channel)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                showMessage("Не удалось сохранить канал. Проверьте свободное место и повторите попытку.")
                return@launch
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
        return if (_state.value.cachedKeys.contains(coordinator.cacheKey(release))) InstallAction.INSTALL else InstallAction.DOWNLOAD_AND_INSTALL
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
