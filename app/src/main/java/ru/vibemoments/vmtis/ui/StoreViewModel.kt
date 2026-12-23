package ru.vibemoments.vmtis.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.vibemoments.vmtis.catalog.AndroidRelease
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
import ru.vibemoments.vmtis.updates.UpdateCandidate

/** UI model for one app row. */
data class AppRowUi(
    val app: GroupedApp,
    val sourceId: String,
    val sourceName: String,
    val release: AndroidRelease,
    val installed: InstalledApp?,
    val status: UpdateStatus,
)

/** Pending first-install trust disclosure. */
data class TrustPrompt(val release: AndroidRelease, val signerSha256: List<String>, val deferred: kotlinx.coroutines.CompletableDeferred<Boolean>)

data class UiState(
    val official: OfficialCatalogState = OfficialCatalogState(loading = true),
    val officialRows: List<AppRowUi> = emptyList(),
    val userSources: List<UserSource> = emptyList(),
    val userRows: List<AppRowUi> = emptyList(),
    val updates: List<UpdateCandidate> = emptyList(),
    val updatesChecked: Boolean = false,
    val updatesError: String? = null,
    val preview: SourcePreview? = null,
    val previewLoading: Boolean = false,
    val message: String? = null,
    val installProgress: Map<String, InstallProgress> = emptyMap(),
    val trustPrompt: TrustPrompt? = null,
)

class StoreViewModel(private val context: Context) : ViewModel() {
    private val container = context.appContainer
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()
    private var lastRequestedKey: String? = null

    init {
        (container.installer as? ru.vibemoments.vmtis.install.DefaultApkInstaller)?.apply {
            onProgress = { p ->
                if (p is InstallProgress.Downloading) {
                    // Key is resolved via lastRequestedKey so the UI shows live percentage.
                    val key = lastRequestedKey
                    if (key != null) _state.update { it.copy(installProgress = it.installProgress + (key to p)) }
                }
            }
            onTrustWarning = { release, signers ->
                val deferred = kotlinx.coroutines.CompletableDeferred<Boolean>()
                _state.update { it.copy(trustPrompt = TrustPrompt(release, signers, deferred)) }
                deferred.await()
            }
        }
        refreshOfficial()
        observeUserSources()
    }

    fun answerTrustPrompt(consent: Boolean) {
        val prompt = _state.value.trustPrompt ?: return
        _state.update { it.copy(trustPrompt = null) }
        prompt.deferred.complete(consent)
    }

    fun refreshOfficial(force: Boolean = false) {
        viewModelScope.launch {
            _state.update { it.copy(official = it.official.copy(loading = true)) }
            val loaded = withContext(Dispatchers.IO) { container.catalogRepository.load(force) }
            val rows = buildRows(loaded)
            _state.update { it.copy(official = loaded, officialRows = rows) }
        }
    }

    private fun observeUserSources() {
        viewModelScope.launch {
            container.sourcesRepository.sources.collect { list ->
                _state.update { it.copy(userSources = list) }
                loadUserRows(list)
            }
        }
    }

    private suspend fun loadUserRows(list: List<UserSource>) {
        val rows = mutableListOf<AppRowUi>()
        list.forEach { source ->
            val fetched = withContext(Dispatchers.IO) { ru.vibemoments.vmtis.catalog.FeedClient().fetch(source.url) }
            val parsed = fetched.source ?: return@forEach
            parsed.groupedApps().forEach { app ->
                val release = pickHighest(app) ?: return@forEach
                val installed = container.packageState.installed(app.packageName)
                rows += AppRowUi(app, source.id, source.name, release, installed, updateStatusFor(installed, release))
            }
        }
        _state.update { it.copy(userRows = rows) }
    }

    private suspend fun buildRows(official: OfficialCatalogState): List<AppRowUi> {
        val rows = mutableListOf<AppRowUi>()
        official.feeds.forEach { (sourceId, state) ->
            if (state !is SourceFeedState.Ready) return@forEach
            val sourceName = state.source.name
            state.source.groupedApps().forEach { app ->
                val release = pickHighest(app) ?: return@forEach
                val installed = container.packageState.installed(app.packageName)
                rows += AppRowUi(app, sourceId, sourceName, release, installed, updateStatusFor(installed, release))
            }
        }
        return rows
    }

    private fun pickHighest(app: GroupedApp): AndroidRelease? =
        app.byChannel.values.maxByOrNull { it.versionCode }

    fun install(sourceId: String, release: AndroidRelease) {
        val key = "${sourceId}:${release.packageName}"
        lastRequestedKey = key
        viewModelScope.launch {
            _state.update { it.copy(installProgress = it.installProgress + (key to InstallProgress.Downloading(0, release.size))) }
            val result = container.installer.install(sourceId, release)
            _state.update {
                it.copy(
                    installProgress = it.installProgress + (key to result),
                    message = when (result) {
                        is InstallProgress.Failed -> result.reason
                        InstallProgress.Installed -> "Установка «${release.name}» передана Android"
                        else -> it.message
                    },
                )
            }
            // Refresh installed state after a handoff.
            refreshOfficial()
            loadUserRows(_state.value.userSources)
        }
    }

    fun checkUpdates() {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { container.updateChecker.check() }
            _state.update { it.copy(updates = result.candidates, updatesChecked = true, updatesError = result.error) }
        }
    }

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
                    preview = null,
                    message = res.fold(
                        onSuccess = { s -> "Источник «${s.name}» добавлен" },
                        onFailure = { e -> e.message ?: "Не удалось добавить источник" },
                    ),
                )
            }
        }
    }

    fun subscribe(sourceId: String, packageName: String, channel: ru.vibemoments.vmtis.catalog.Channel) {
        viewModelScope.launch {
            container.sourcesRepository.subscribe(sourceId, packageName, channel)
            _state.update { it.copy(message = "Подписка на ${channel.label} сохранена") }
        }
    }

    fun removeSource(sourceId: String) {
        viewModelScope.launch {
            container.sourcesRepository.remove(sourceId)
            _state.update { it.copy(message = "Источник удалён. Установленные приложения не затронуты.") }
        }
    }

    fun dismissPreview() = _state.update { it.copy(preview = null) }
    fun consumeMessage() = _state.update { it.copy(message = null) }
}
