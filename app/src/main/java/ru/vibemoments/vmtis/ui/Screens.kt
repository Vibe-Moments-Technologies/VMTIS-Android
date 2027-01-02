package ru.vibemoments.vmtis.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material3.TextButton
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import ru.vibemoments.vmtis.core.InstallIssue
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SystemUpdateAlt
import androidx.compose.material.icons.outlined.AutoDelete
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import ru.vibemoments.vmtis.BuildConfig
import ru.vibemoments.vmtis.catalog.Channel
import ru.vibemoments.vmtis.catalog.STORE_ID
import ru.vibemoments.vmtis.catalog.SourceFeedState
import ru.vibemoments.vmtis.core.InstallProgress
import ru.vibemoments.vmtis.design.AppIconTile
import ru.vibemoments.vmtis.design.ChoiceStrip
import ru.vibemoments.vmtis.design.VmtisAppCard
import ru.vibemoments.vmtis.design.VmtisCard
import ru.vibemoments.vmtis.design.VmtisDownloadProgress
import ru.vibemoments.vmtis.design.VmtisMark
import ru.vibemoments.vmtis.design.VmtisOutlinedButton
import ru.vibemoments.vmtis.design.VmtisPrimaryButton
import ru.vibemoments.vmtis.design.VmtisScreenTitle
import ru.vibemoments.vmtis.design.VmtisSectionLabel
import ru.vibemoments.vmtis.design.VmtisSettingsTile
import ru.vibemoments.vmtis.design.VmtisStatePanel
import ru.vibemoments.vmtis.design.VmtisTonalButton
import ru.vibemoments.vmtis.design.cleanName
import ru.vibemoments.vmtis.design.summary
import ru.vibemoments.vmtis.sources.SourcePreview

private val ContentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp)

@Composable
private fun RefreshAction(checking: Boolean, label: String, onRefresh: () -> Unit) {
    FilledTonalIconButton(
        onClick = onRefresh,
        enabled = !checking,
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            contentColor = MaterialTheme.colorScheme.primary,
        ),
    ) {
        if (checking) CircularProgressIndicator(Modifier.size(21.dp), strokeWidth = 2.dp)
        else Icon(Icons.Filled.Refresh, label)
    }
}

/** Lines from the VMT ocean mark, drawn once per layout and theme. */
@Composable
private fun Wave(modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Spacer(modifier.drawWithCache {
        val w = size.width
        val h = size.height
        val strokes = Path()
        repeat(14) { i ->
            val t = i / 13f
            strokes.moveTo(0f, h * (0.26f + t * 0.38f))
            strokes.cubicTo(w * 0.34f, h * (1.6f - t * 1.1f),
                w * 0.60f, h * (-0.73f + t * 1.22f), w, h * (0.54f + t * 0.17f))
        }
        val brush = Brush.horizontalGradient(listOf(
            colors.primary.copy(alpha = 0f), colors.primary.copy(alpha = 0.92f),
            colors.tertiary.copy(alpha = 0.82f), colors.primary.copy(alpha = 0f),
        ))
        val stroke = Stroke(width = 1.2.dp.toPx())
        onDrawBehind { drawPath(strokes, brush, style = stroke) }
    })
}

@Composable
fun OfficialScreen(
    state: UiState,
    onRefresh: () -> Unit,
    onOpen: (AppDetail) -> Unit,
    onHelp: () -> Unit,
) {
    val catalogRows = state.officialRows.filterNot { it.sourceId == STORE_ID }
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = ContentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                VmtisMark(36.dp)
                Spacer(Modifier.width(10.dp))
                Text("VMT Insider Store", style = type.titleMedium, modifier = Modifier.weight(1f))
                RefreshAction(state.official.loading, "Обновить каталог", onRefresh)
            }
            Row(Modifier.padding(start = 4.dp, top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Приложения", style = type.headlineLarge, modifier = Modifier.widthIn(max = 265.dp).semantics { heading() })
                Wave(Modifier.padding(start = 12.dp).weight(1f).height(72.dp))
            }
        }
        val failed = state.official.feeds.filterKeys { it != STORE_ID }.values.filterIsInstance<SourceFeedState.Failed>()
        if (catalogRows.isEmpty()) {
            item {
                if (state.official.loading) VmtisStatePanel(Icons.Filled.Download, "Загружаем каталог", "Проверяем доступные версии", loading = true)
                else VmtisStatePanel(Icons.Filled.CloudOff, "Каталог пока недоступен",
                    failed.firstOrNull()?.message ?: "Проверьте подключение к интернету.", "Повторить", onRefresh)
                if (!state.official.loading) TextButton(onClick = onHelp) { Text("Помощь с каталогом") }
            }
        } else {
            if (!state.official.loading && (state.official.fromCache || failed.isNotEmpty())) item {
                Row(Modifier.padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.CloudOff, null, tint = colors.onSurfaceVariant)
                    Spacer(Modifier.width(12.dp))
                    Text(if (failed.isEmpty()) "Показан сохранённый каталог" else "Часть каталога недоступна",
                        modifier = Modifier.weight(1f), style = type.bodyMedium, color = colors.onSurfaceVariant)
                    TextButton(onClick = onHelp) { Text("Помощь") }
                }
            }
            items(catalogRows, key = { it.sourceId + ":" + it.app.packageName }) { row ->
                VmtisAppCard(row) { onOpen(row.detail()) }
            }
        }
    }
}

private fun AppRowUi.detail() =
    AppDetail(sourceId, sourceName, app, installed, selectedChannel, false, release)

@Composable
fun UpdatesScreen(state: UiState, onCheck: () -> Unit, onOpen: (AppDetail) -> Unit, onHelp: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    LazyColumn(Modifier.fillMaxSize(), contentPadding = ContentPadding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            val checked = state.lastCheck.takeIf { it > 0 }?.let {
                val pattern = if (android.text.format.DateUtils.isToday(it)) "'сегодня в' HH:mm" else "dd.MM.yyyy, HH:mm"
                android.text.format.DateFormat.format(pattern, it).toString()
            }
            Row(Modifier.padding(start = 4.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                VmtisScreenTitle("Обновления", Modifier.weight(1f), when {
                    state.updatesChecking -> "Проверяем версии…"
                    checked != null -> "Проверено · $checked"
                    state.updates.isNotEmpty() -> "Доступно обновлений: ${state.updates.size}"
                    else -> null
                })
                RefreshAction(state.updatesChecking, "Проверить обновления", onCheck)
            }
        }
        if (state.updatesChecked && !state.updatesChecking && state.updates.isEmpty()) {
            item {
                val installed = state.officialRows.any { it.sourceId != STORE_ID && it.installed != null }
                val incomplete = state.updatesError != null
                val icon = when {
                    incomplete -> Icons.Outlined.Info
                    installed -> Icons.Filled.CheckCircle
                    else -> Icons.Filled.SystemUpdateAlt
                }
                val title = when {
                    incomplete -> "Проверка неполная"
                    installed -> "Всё обновлено"
                    else -> "Обновлений пока нет"
                }
                Column(Modifier.fillMaxWidth().padding(top = 42.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Wave(Modifier.fillMaxWidth().height(116.dp))
                        Box(Modifier.size(88.dp).background(colors.background, CircleShape), contentAlignment = Alignment.Center) {
                            Icon(icon, null, Modifier.size(60.dp), tint = colors.primary)
                        }
                    }
                    Text(title, style = type.headlineMedium, textAlign = TextAlign.Center)
                    Text(when {
                        incomplete -> state.checkExplanation()
                        installed -> "В выбранных каналах нет новых версий."
                        else -> "Здесь появятся обновления магазина и установленных приложений."
                    }, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        style = type.bodyLarge, textAlign = TextAlign.Center, color = colors.onSurfaceVariant)
                    if (incomplete) Row {
                        TextButton(onClick = onCheck) { Text("Повторить") }
                        TextButton(onClick = onHelp) { Text("Помощь") }
                    }
                }
            }
        }
        items(state.updates, key = { it.sourceId + ":" + it.release.packageName }) { candidate ->
            val info = candidate.release
            val row = state.officialRows.firstOrNull { it.sourceId == candidate.sourceId && it.app.packageName == info.packageName }
                ?: return@items
            VmtisCard(onClick = { onOpen(row.detail()) }) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIconTile(info, 54.dp)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(info.cleanName(), style = type.titleLarge)
                        Text(candidate.installed.versionName, style = type.bodyMedium, color = colors.onSurfaceVariant)
                        Text("→ ${info.version} · ${info.channel.label}", style = type.labelLarge, color = colors.primary)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = colors.onSurfaceVariant)
                }
            }
        }
        if (!state.updatesChecking && state.updatesError != null && state.updates.isNotEmpty()) item {
            Row(Modifier.padding(6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Outlined.Info, null, Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                Text(state.checkExplanation(), Modifier.weight(1f), style = type.bodyMedium, color = colors.onSurfaceVariant)
                TextButton(onClick = onHelp) { Text("Помощь") }
            }
        }
    }
}

private fun UiState.checkExplanation(): String {
    val skipped = official.feeds.values.filterIsInstance<SourceFeedState.Ready>()
        .filter { it.skipped > 0 }.joinToString { "«${it.source.name.take(48)}»" }
    return when {
        official.fromCache -> "Часть версий взята из сохранённого каталога. Проверьте подключение и повторите проверку."
        official.feeds.values.any { it is SourceFeedState.Failed } ->
            "Не удалось получить все версии. Попробуйте обновить список позже."
        skipped.isNotEmpty() -> "В каталоге $skipped есть неподдерживаемые записи. Остальные версии проверены."
        else -> updatesError.orEmpty()
    }
}

@Composable
fun AboutScreen(
    state: UiState,
    onTheme: (Boolean?) -> Unit,
    onBackground: (Boolean) -> Unit,
    onNotifications: (Boolean) -> Unit,
    onPermission: () -> Unit,
    onClearCache: () -> Unit,
    onRemoveInstalled: (Boolean) -> Unit,
    onHelp: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    fun openLink(url: String) {
        runCatching { uriHandler.openUri(url) }
            .onFailure { onMessage("Не удалось открыть ссылку. Проверьте, установлен ли браузер.") }
    }
    val settings = state.settings
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    LazyColumn(Modifier.fillMaxSize(), contentPadding = ContentPadding, verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item {
            VmtisScreenTitle("Другое", modifier = Modifier.padding(start = 4.dp, top = 4.dp))
        }
        item {
            VmtisSectionLabel("Тема оформления")
            val themes = listOf(null, false, true)
            ChoiceStrip(listOf("Система", "Светлая", "Тёмная"), themes.indexOf(settings.darkTheme)) { onTheme(themes[it]) }
        }
        item {
            VmtisSectionLabel("Обновления")
            VmtisCard {
                VmtisSettingsTile(Icons.Outlined.Schedule, "Фоновая проверка", "Примерно раз в 6 часов при наличии сети",
                    checked = settings.backgroundChecks, onCheckedChange = onBackground)
                GroupDivider()
                VmtisSettingsTile(Icons.Outlined.Notifications, "Уведомления", when {
                    !settings.backgroundChecks -> "Включите фоновую проверку"
                    !state.canNotify -> "Разрешите уведомления в Android"
                    else -> "О новых версиях приложений"
                }, checked = settings.notifications && state.canNotify && settings.backgroundChecks,
                    enabled = settings.backgroundChecks, onCheckedChange = onNotifications)
            }
        }
        item {
            VmtisSectionLabel("Установка и хранение")
            VmtisCard {
                VmtisSettingsTile(Icons.Outlined.Security, "Установка приложений",
                    if (state.canInstall) "Разрешена в Android" else "Разрешить в настройках Android", onClick = onPermission)
                GroupDivider()
                VmtisSettingsTile(Icons.Outlined.Delete, "Очистить загрузки", when {
                    state.activeKey != null -> "Дождитесь завершения загрузки"
                    state.cachedFiles.isEmpty() -> "Сохранённых APK нет"
                    else -> "APK в кеше · " + android.text.format.Formatter.formatShortFileSize(
                        LocalContext.current, state.cachedFiles.values.sum())
                }, onClick = onClearCache.takeIf { state.activeKey == null && state.cachedFiles.isNotEmpty() })
                GroupDivider()
                VmtisSettingsTile(Icons.Outlined.AutoDelete, "Автоочистка APK",
                    "Удалять из кеша файлы уже установленных версий",
                    checked = settings.removeInstalledApks, onCheckedChange = onRemoveInstalled)
            }
        }
        item {
            VmtisSectionLabel("О магазине")
            VmtisCard {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    VmtisMark(40.dp)
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text("VMT Insider Store", style = type.titleMedium)
                        Text("Версия ${BuildConfig.VERSION_NAME} · сборка ${BuildConfig.VERSION_CODE}", style = type.bodySmall, color = colors.onSurfaceVariant)
                    }
                }
                GroupDivider()
                VmtisSettingsTile(Icons.AutoMirrored.Outlined.HelpOutline, "Помощь и поддержка", "Подсказки и отчёт о проблеме", onClick = onHelp)
                GroupDivider()
                VmtisSettingsTile(Icons.AutoMirrored.Filled.OpenInNew, "Проект на GitHub",
                    onClick = { openLink("https://github.com/Vibe-Moments-Technologies/VMTIS-Android") })
                GroupDivider()
                VmtisSettingsTile(Icons.Outlined.Info, "Лицензия", "GPL-3.0-only",
                    onClick = { openLink("https://www.gnu.org/licenses/gpl-3.0.txt") })
            }
        }
    }
}

@Composable
private fun GroupDivider() {
    HorizontalDivider(Modifier.padding(start = 55.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

/** Full app detail screen with channel switcher and honest metadata. */
@Composable
internal fun AppDetailScreen(
    detail: AppDetail,
    progress: InstallProgress?,
    action: InstallAction,
    canInstall: Boolean,
    onBack: () -> Unit,
    onChannel: (Channel) -> Unit,
    onHelp: (HelpTopic) -> Unit,
    checking: Boolean,
    onRefresh: () -> Unit,
    onAction: () -> Unit,
) {
    val release = detail.release
    val latest = detail.app.latestAllowedBy(detail.selectedChannel)
    val info = release ?: latest ?: detail.app.byChannel.values.first()
    val busy = action == InstallAction.CANCEL || action == InstallAction.HANDOFF
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    var expanded by androidx.compose.runtime.saveable.rememberSaveable(detail.app.packageName) { mutableStateOf(false) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
                TextButton(onClick = { onHelp(HelpTopic.INSTALL) }) { Text("Как установить") }
            }
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Wave(Modifier.fillMaxWidth().height(116.dp))
                    AppIconTile(info, 88.dp)
                }
                Text(info.cleanName(), style = type.headlineMedium, textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { heading() })
                Text(info.developerName ?: detail.app.packageName, style = type.bodyMedium,
                    color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
            }
        }
        if (detail.sourceId != STORE_ID) item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { VmtisSectionLabel("Канал обновлений") }
                IconButton(onClick = { onHelp(HelpTopic.CHANNELS) }) {
                    Icon(Icons.AutoMirrored.Outlined.HelpOutline, "Как выбрать канал", tint = colors.onSurfaceVariant, modifier = Modifier.size(21.dp))
                }
            }
            ChoiceStrip(Channel.entries.map { it.label }, detail.selectedChannel.ordinal, enabled = !busy) {
                onChannel(Channel.entries[it])
            }
            Text(when {
                release != null && latest != null && latest.versionCode > release.versionCode ->
                    "Для ${latest.channel.label} ${latest.version} нужен Android API ${latest.minSdk}. Показана совместимая версия."
                detail.selectedChannel == Channel.STABLE -> "Только стабильные релизы"
                release != null && release.channel != detail.selectedChannel ->
                    "Последняя версия вышла в канале ${release.channel.label}"
                detail.selectedChannel == Channel.BETA -> "Самая свежая версия из Stable и Beta"
                else -> "Самая свежая версия из Stable, Beta и Dev"
            }, style = type.bodySmall, color = colors.onSurfaceVariant, modifier = Modifier.padding(start = 4.dp, top = 7.dp))
        }
        if (release == null) {
            item {
                VmtisCard {
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Lock, contentDescription = null, tint = colors.onSurfaceVariant)
                        Spacer(Modifier.width(14.dp))
                        Column {
                            val minApi = detail.app.byChannel.values.filter { it.channel <= detail.selectedChannel }
                                .mapNotNull { it.minSdk }.minOrNull()
                            val next = Channel.entries.firstOrNull {
                                it > detail.selectedChannel && detail.app.latestAllowedBy(it, android.os.Build.VERSION.SDK_INT) != null
                            }
                            Text(if (latest == null) "Нет доступных версий" else "Нет совместимых версий", style = type.titleMedium)
                            detail.installed?.let {
                                Text("На устройстве · ${it.versionName}", style = type.bodyMedium)
                            }
                            val reason = if (minApi != null) "Нужен Android API $minApi или выше."
                                else "В выбранных каналах пока нет сборок."
                            Text(if (next == null) reason else "$reason Попробуйте канал ${next.label}.",
                                style = type.bodyMedium, color = colors.onSurfaceVariant)
                        }
                    }
                }
            }
        } else {
            item {
                VmtisCard {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text("${release.channel.label} · ${release.version}", style = type.titleMedium)
                                if (detail.installed != null && detail.installed.versionCode != release.versionCode) {
                                    Text("На устройстве · ${detail.installed.versionName}", style = type.bodySmall, color = colors.onSurfaceVariant)
                                }
                            }
                            Text(android.text.format.Formatter.formatShortFileSize(LocalContext.current, release.size),
                                style = type.bodyMedium, color = colors.onSurfaceVariant)
                        }
                        if (progress is InstallProgress.Downloading) {
                            VmtisDownloadProgress(
                                fraction = if (progress.totalBytes > 0) progress.bytesRead.toFloat() / progress.totalBytes else 0f,
                                label = "Загрузка ${progress.bytesRead * 100 / progress.totalBytes.coerceAtLeast(1)}%",
                            )
                        }
                        if (progress is InstallProgress.HandedOff && action != InstallAction.UNAVAILABLE) {
                            Text("Android пока не подтвердил установку. Если вы отменили её, можно повторить попытку.",
                                style = type.bodyMedium, color = colors.onSurfaceVariant)
                        }
                        if (progress is InstallProgress.Failed && action != InstallAction.UNAVAILABLE) {
                            Text(progress.reason, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                style = type.bodyMedium, color = colors.error)
                            Row {
                                if (progress.issue == InstallIssue.INTEGRITY) {
                                    TextButton(onClick = onRefresh, enabled = !checking) { Text(if (checking) "Проверяем…" else "Обновить каталог") }
                                }
                                TextButton(onClick = { onHelp(HelpTopic.INSTALL) }) { Text("Помощь") }
                            }
                        }
                        when (action) {
                            InstallAction.CANCEL -> VmtisOutlinedButton("Отменить загрузку", onAction, modifier = Modifier.fillMaxWidth())
                            InstallAction.HANDOFF -> Text((progress as? InstallProgress.Verifying)?.stage ?: "Ожидаем подтверждения Android…", style = type.bodyMedium)
                            InstallAction.INSTALL, InstallAction.DOWNLOAD_AND_INSTALL -> {
                                if (!canInstall) {
                                    Text("Разрешите установку из этого источника в Android. Затем вернитесь сюда и нажмите кнопку ещё раз.",
                                        style = type.bodyMedium, color = colors.onSurfaceVariant)
                                }
                                val label = when {
                                    !canInstall -> "Разрешить установку"
                                    progress is InstallProgress.Failed || progress is InstallProgress.HandedOff -> "Повторить установку"
                                    detail.installed != null -> "Обновить"
                                    action == InstallAction.INSTALL -> "Установить"
                                    else -> "Скачать и установить"
                                }
                                VmtisPrimaryButton(label, onAction, modifier = Modifier.fillMaxWidth(),
                                    enabled = !(checking && progress is InstallProgress.Failed))
                            }
                            InstallAction.UNAVAILABLE -> {
                                val installed = detail.installed?.versionCode
                                val current = installed == release.versionCode
                                val newer = installed != null && installed > release.versionCode
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    val tint = if (current || newer) colors.tertiary else colors.error
                                    Icon(if (current || newer) Icons.Filled.CheckCircle else Icons.Outlined.Info,
                                        null, modifier = Modifier.size(20.dp), tint = tint)
                                    Text(when {
                                        current -> "Установлено"
                                        newer -> "Установлена более новая версия"
                                        else -> "Требуется Android API ${release.minSdk} или выше"
                                    }, style = type.labelLarge, color = tint)
                                }
                            }
                        }
                    }
                }
            }
            release.releaseNotes?.takeIf { it.isNotBlank() }?.let { notes ->
                item {
                    Column(Modifier.padding(horizontal = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Что нового", style = type.titleLarge)
                        Text(notes, style = type.bodyMedium, color = colors.onSurfaceVariant)
                    }
                }
            }
            item {
                VmtisCard {
                    Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Сведения о сборке", style = type.titleMedium, modifier = Modifier.weight(1f))
                        Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, if (expanded) "Свернуть" else "Подробнее")
                    }
                    androidx.compose.animation.AnimatedVisibility(visible = expanded) {
                        Column(Modifier.padding(horizontal = 18.dp).padding(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            MetaRow("Совместимость", release.minSdk?.let { "Android API $it+" } ?: "Проверим по APK")
                            MetaRow("Код версии", release.versionCode.toString())
                            MetaRow("Пакет", release.packageName)
                            MetaRow("Источник", detail.sourceName)
                            androidx.compose.foundation.text.selection.SelectionContainer {
                                MetaRow("SHA-256", release.sha256, mono = true)
                            }
                        }
                    }
                }
            }
        }
        info.summary()?.let { description ->
            item {
                Text("О приложении", style = type.titleLarge, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
                Text(description, style = type.bodyLarge, color = colors.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
            }
        }
    }
}

@Composable
private fun MetaRow(label: String, value: String, mono: Boolean = false) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.4f))
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = if (mono) androidx.compose.ui.text.font.FontFamily.Monospace else null,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(0.6f),
            softWrap = true,
        )
    }
}

/** Bottom sheet for adding a user HTTPS feed (preview before confirm). */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun AddSourceSheet(
    state: UiState,
    onPreview: (String) -> Unit,
    onConfirm: (SourcePreview.Valid) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var url by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { sheetState.expand() }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Добавить источник", style = MaterialTheme.typography.headlineSmall)
            Text(
                "Укажите прямую HTTPS-ссылку на JSON-фид формата v1. Ссылка и кеш сохранятся только на этом устройстве.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("https://example.com/apps-android.json") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
            )
            when (val preview = state.preview) {
                is SourcePreview.Invalid -> Text(preview.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                is SourcePreview.Valid -> {
                    VmtisCard {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(preview.source.name, style = MaterialTheme.typography.titleMedium)
                            Text("Найдено приложений: ${preview.source.groupedApps().size}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            preview.source.groupedApps().take(4).forEach { app ->
                                Text("• ${app.displayName}", style = MaterialTheme.typography.bodySmall)
                            }
                            if (preview.skipped > 0) Text("Пропущено некорректных записей: ${preview.skipped}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                null -> Unit
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VmtisOutlinedButton("Отмена", onDismiss, modifier = Modifier.weight(1f))
                if (state.preview is SourcePreview.Valid) {
                    VmtisPrimaryButton("Добавить", { onConfirm(state.preview) }, modifier = Modifier.weight(1f))
                } else {
                    VmtisTonalButton(
                        if (state.previewLoading) "Проверяем…" else "Проверить",
                        { onPreview(url) },
                        enabled = url.isNotBlank() && !state.previewLoading,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
fun RiskScreen(onExit: () -> Unit, onAccept: () -> Unit) {
    val type = MaterialTheme.typography
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(Modifier.safeDrawingPadding(), contentPadding = PaddingValues(24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    VmtisMark(44.dp)
                    Text("VMT Insider", style = type.titleLarge)
                    Wave(Modifier.weight(1f).height(58.dp))
                }
            }
            item { Text("Отказ от ответственности", style = type.headlineLarge) }
            item {
                Text("Вы участвуете в VMT Insider, используете VMT Insider Store (VMTIS) и все установленные через него приложения на свой страх и риск.",
                    style = type.titleMedium)
            }
            item {
                Text("Приложения предоставляются без гарантий. Тестовые сборки могут работать нестабильно, привести к сбоям и потере данных. Перед установкой сохраните резервные копии важных данных.", style = type.bodyLarge)
            }
            item {
                Text("Принимая настоящие условия, вы добровольно принимаете на себя все риски и ответственность за возможные последствия использования VMTIS и установленных через него приложений, а также отказываетесь от любых связанных с этим претензий к Vibe Moments Technologies и разработчикам. Настоящий отказ от ответственности действует в пределах применимого законодательства.", style = type.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    VmtisPrimaryButton("Принимаю условия и риски", onAccept, modifier = Modifier.fillMaxWidth())
                    androidx.compose.material3.TextButton(onClick = onExit, modifier = Modifier.fillMaxWidth()) {
                        Text("Не принимаю, выйти")
                    }
                }
            }
        }
    }
}
