package ru.vibemoments.vmtis.ui

import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Surface
import androidx.compose.material3.HorizontalDivider
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.vibemoments.vmtis.BuildConfig
import ru.vibemoments.vmtis.catalog.STORE_ID
import ru.vibemoments.vmtis.catalog.AndroidRelease
import ru.vibemoments.vmtis.catalog.Channel
import ru.vibemoments.vmtis.catalog.SourceFeedState
import ru.vibemoments.vmtis.core.InstallProgress
import ru.vibemoments.vmtis.core.UpdateStatus
import ru.vibemoments.vmtis.design.AppIconTile
import ru.vibemoments.vmtis.design.ChannelBadge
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
import ru.vibemoments.vmtis.sources.SourcePreview
import ru.vibemoments.vmtis.updates.UpdateCandidate

private val ContentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 120.dp)

@Composable
fun OfficialScreen(
    state: UiState,
    onRefresh: () -> Unit,
    onOpen: (AppDetail) -> Unit,
) {
    val catalogRows = state.officialRows.filterNot { it.sourceId == STORE_ID }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = ContentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                VmtisMark(34.dp)
                Spacer(Modifier.width(10.dp))
                Text("Insider Store", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Обновить каталог")
                }
            }
        }
        item {
            Text("Приложения", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 20.dp))
        }
        if (state.official.fromCache) {
            item {
                VmtisStatePanel(
                    icon = Icons.Filled.CloudOff,
                    title = "Нет соединения",
                    description = "Показан сохранённый каталог. Проверьте сеть и обновите при возможности.",
                    actionLabel = "Повторить",
                    onAction = onRefresh,
                )
            }
        }
        val failed = state.official.feeds.values.filterIsInstance<SourceFeedState.Failed>()
        if (state.official.loading && catalogRows.isEmpty()) {
            item { VmtisStatePanel(Icons.Filled.Download, "Загружаем каталог", "Получаем актуальные сборки официальных источников", loading = true) }
        } else if (catalogRows.isEmpty()) {
            item {
                VmtisStatePanel(
                    icon = Icons.Filled.CloudOff,
                    title = "Каталог пока недоступен",
                    description = failed.firstOrNull()?.message ?: "Не удалось получить официальный фид. Повторите попытку.",
                    actionLabel = "Обновить",
                    onAction = onRefresh,
                )
            }
        } else {
            items(catalogRows, key = { it.sourceId + ":" + it.app.packageName }) { row ->
                val info = row.app.byChannel[Channel.STABLE] ?: row.app.byChannel.values.first()
                val colors = MaterialTheme.colorScheme
                val type = MaterialTheme.typography
                Row(Modifier.fillMaxWidth().clickable { onOpen(row.detail()) }.padding(vertical = 14.dp)) {
                    AppIconTile(info, 60.dp)
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(info.cleanName(), style = type.titleLarge, modifier = Modifier.weight(1f))
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Открыть", tint = colors.onSurfaceVariant)
                        }
                        info.summary()?.let { Text(it, style = type.bodyMedium, color = colors.onSurfaceVariant) }
                        if (row.installed != null) Text(if (row.status == UpdateStatus.UPDATE_AVAILABLE) "Есть обновление" else "Установлено",
                            style = type.labelMedium, color = colors.primary)
                    }
                }
                HorizontalDivider(Modifier.padding(start = 76.dp), color = colors.outlineVariant)
            }
        }
    }
}

private fun AppRowUi.detail() =
    AppDetail(sourceId, sourceName, app, installed, selectedChannel, false, release)

@Composable
fun UpdatesScreen(state: UiState, onCheck: () -> Unit, onOpen: (AppDetail) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    LazyColumn(Modifier.fillMaxSize(), contentPadding = ContentPadding) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Обновления", style = type.headlineMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = onCheck, enabled = !state.updatesChecking) {
                    Icon(Icons.Filled.Refresh, "Проверить обновления", tint = colors.primary)
                }
            }
            if (state.lastCheck > 0) {
                val time = android.text.format.DateFormat.format("dd.MM.yyyy, HH:mm", state.lastCheck)
                Text("Последняя проверка · $time", style = type.bodyMedium, color = colors.onSurfaceVariant)
            }
        }
        if (state.updatesChecking) {
            item { androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 24.dp)) }
        } else {
            state.updatesError?.let { error ->
                item { Text(error, style = type.bodyMedium, color = colors.error, modifier = Modifier.padding(vertical = 20.dp)) }
            }
            if (state.updatesChecked && state.updatesError == null && state.updates.isEmpty()) {
                item {
                    val installed = state.officialRows.any { it.sourceId != STORE_ID && it.installed != null }
                    Column(Modifier.fillParentMaxHeight(0.78f).fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Icon(if (installed) Icons.Filled.CheckCircle else Icons.Filled.Download, null,
                            modifier = Modifier.size(52.dp), tint = colors.primary)
                        Spacer(Modifier.height(16.dp))
                        Text(if (installed) "Все приложения обновлены" else "Нет установленных приложений",
                            style = type.titleLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        Spacer(Modifier.height(6.dp))
                        Text(if (installed) "В выбранных каналах нет новых версий" else "Установите приложение из каталога",
                            style = type.bodyMedium, color = colors.onSurfaceVariant)
                    }
                }
            }
            items(state.updates) { candidate ->
                val info = candidate.release
                val row = state.officialRows.first { it.sourceId == candidate.sourceId && it.app.packageName == info.packageName }
                Row(Modifier.fillMaxWidth().clickable { onOpen(row.detail()) }.padding(vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    AppIconTile(info, 54.dp)
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(info.cleanName(), style = type.titleLarge)
                        Text(candidate.installed.versionName, style = type.bodyMedium, color = colors.onSurfaceVariant)
                        Text("→ ${info.version} · ${info.channel.label}", style = type.labelLarge, color = colors.primary)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Открыть", tint = colors.onSurfaceVariant)
                }
                HorizontalDivider(Modifier.padding(start = 70.dp), color = colors.outlineVariant)
            }
        }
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
) {
    val uriHandler = LocalUriHandler.current
    val themeLabels = listOf(null to "Системная", false to "Светлая", true to "Тёмная")

    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    LazyColumn(Modifier.fillMaxSize(), contentPadding = ContentPadding) {
        item {
            Text("Другое", style = type.headlineMedium, modifier = Modifier.padding(vertical = 8.dp))
            Text("Тема оформления", style = type.titleMedium, modifier = Modifier.padding(top = 18.dp, bottom = 10.dp))
            Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(colors.surfaceContainer).padding(4.dp)) {
                themeLabels.forEach { (value, label) ->
                    val selected = state.settings.darkTheme == value
                    Box(Modifier.weight(1f).clip(MaterialTheme.shapes.small)
                        .background(if (selected) colors.primary else colors.surfaceContainer)
                        .selectable(selected, role = androidx.compose.ui.semantics.Role.Tab) { onTheme(value) }
                        .heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                        Text(label, style = type.labelLarge, color = if (selected) colors.onPrimary else colors.onSurfaceVariant)
                    }
                }
            }
        }
        item {
            Text("Обновления", style = type.titleMedium, color = colors.primary, modifier = Modifier.padding(top = 24.dp))
            VmtisSettingsTile(Icons.Filled.Schedule, "Фоновая проверка", "Примерно раз в 6 часов при наличии сети",
                trailing = { Switch(state.settings.backgroundChecks, onBackground) })
            VmtisSettingsTile(Icons.Filled.Update, "Уведомления", when {
                !state.settings.backgroundChecks -> "Включите фоновую проверку"
                !state.canNotify -> "Разрешите уведомления в Android"
                else -> "О новых версиях в выбранных каналах"
            }, trailing = {
                Switch(state.settings.notifications && state.canNotify && state.settings.backgroundChecks,
                    onNotifications, enabled = state.settings.backgroundChecks)
            })
            HorizontalDivider(color = colors.outlineVariant)
            VmtisSettingsTile(Icons.Filled.Security, "Установка приложений",
                if (state.canInstall) "Разрешена в Android" else "Разрешить в настройках Android", onClick = onPermission)
            VmtisSettingsTile(Icons.Filled.Delete, "Очистить загрузки", "APK в кеше: ${state.cachedKeys.size}", onClick = onClearCache)
            HorizontalDivider(color = colors.outlineVariant)
        }
        item {
            Row(Modifier.padding(top = 20.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                VmtisMark(36.dp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("VMT Insider Store", style = type.titleMedium)
                    Text("Версия ${BuildConfig.VERSION_NAME} · сборка ${BuildConfig.VERSION_CODE}", style = type.bodySmall, color = colors.onSurfaceVariant)
                }
            }
            VmtisSettingsTile(Icons.AutoMirrored.Filled.OpenInNew, "Проект VMTIS", "Исходный код и описание", onClick = { runCatching { uriHandler.openUri("https://github.com/Vibe-Moments-Technologies/VMTIS-Android") } })
            VmtisSettingsTile(Icons.Filled.Info, "Лицензия", "GPL-3.0-only", onClick = { runCatching { uriHandler.openUri("https://www.gnu.org/licenses/gpl-3.0.txt") } })
        }
    }
}

private fun AndroidRelease.cleanName() = name.replace(Regex("""(?i)\s*\((stable|beta|dev|preview)\)$"""), "")
private fun AndroidRelease.summary() = description?.substringBefore("\n\nКанал:")?.trim()?.takeIf { it.isNotBlank() }

/** Full app detail screen with channel switcher and honest metadata. */
@Composable
fun AppDetailScreen(
    detail: AppDetail,
    progress: InstallProgress?,
    action: InstallAction,
    onBack: () -> Unit,
    onChannel: (Channel) -> Unit,
    onAction: () -> Unit,
) {
    val release = detail.release
    val info = release ?: detail.app.byChannel.values.first()
    val busy = action == InstallAction.CANCEL || action == InstallAction.HANDOFF
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    var expanded by androidx.compose.runtime.saveable.rememberSaveable(detail.app.packageName) { mutableStateOf(false) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
            Row(Modifier.padding(vertical = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIconTile(info, 80.dp)
                Spacer(Modifier.width(18.dp))
                Column {
                    Text(info.cleanName(), style = type.headlineMedium)
                    Text(info.developerName ?: detail.app.packageName, style = type.bodyMedium, color = colors.primary)
                }
            }
        }
        item {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (detail.sourceId == STORE_ID) {
                        Text("Обновление VMTIS", style = type.titleMedium)
                    } else {
                    Text("Канал обновлений", style = type.titleMedium)
                    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(colors.surfaceContainer).padding(4.dp)) {
                        Channel.entries.forEach { channel ->
                            val selected = detail.selectedChannel == channel
                            Box(
                                Modifier.weight(1f)
                                    .clip(MaterialTheme.shapes.small)
                                    .background(androidx.compose.animation.animateColorAsState(
                                        if (selected) colors.primary else colors.surfaceContainer, label = "channel").value)
                                    .heightIn(min = 48.dp)
                                    .selectable(selected, enabled = !busy, role = androidx.compose.ui.semantics.Role.Tab) { onChannel(channel) }
                                    .padding(horizontal = 4.dp, vertical = 11.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    channel.label,
                                    style = type.labelLarge,
                                    color = if (selected) colors.onPrimary else colors.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    }
                    if (release != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${release.channel.label} · ${release.version}", style = type.titleMedium, modifier = Modifier.weight(1f))
                            Text("${release.size / (1024 * 1024)} МБ", style = type.bodyMedium, color = colors.onSurfaceVariant)
                        }
                    }
                    if (detail.installed != null && detail.installed.versionCode != release?.versionCode) {
                        Text("На устройстве · ${detail.installed.versionName}", style = type.bodyMedium, color = colors.onSurfaceVariant)
                    }
            }
        }
        if (release == null) {
            item {
                VmtisCard {
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Lock, contentDescription = null, tint = colors.onSurfaceVariant)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("Нет доступных версий", style = type.titleMedium)
                            Text("В выбранном диапазоне каналов сборок нет.", style = type.bodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                }
            }
        } else {
            when (progress) {
                is InstallProgress.Downloading -> item {
                    VmtisDownloadProgress(
                        fraction = if (progress.totalBytes > 0) progress.bytesRead.toFloat() / progress.totalBytes else 0f,
                        label = "Загрузка ${progress.bytesRead * 100 / progress.totalBytes.coerceAtLeast(1)}%",
                    )
                }
                else -> Unit
            }
            item {
                when (action) {
                    InstallAction.CANCEL -> VmtisOutlinedButton("Отменить загрузку", onAction, modifier = Modifier.fillMaxWidth())
                    InstallAction.HANDOFF -> VmtisTonalButton("Ожидание установщика Android…", {}, enabled = false, modifier = Modifier.fillMaxWidth())
                    InstallAction.INSTALL -> VmtisPrimaryButton(if (detail.installed != null) "Обновить до ${release.version}" else "Установить ${release.version}", onAction, modifier = Modifier.fillMaxWidth())
                    InstallAction.DOWNLOAD_AND_INSTALL -> VmtisPrimaryButton(if (detail.installed != null) "Обновить до ${release.version}" else "Скачать и установить ${release.version}", onAction, modifier = Modifier.fillMaxWidth())
                    InstallAction.UNAVAILABLE -> if (detail.installed?.versionCode == release.versionCode) {
                        Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).background(colors.tertiaryContainer).padding(14.dp),
                            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.CheckCircle, null, tint = colors.onTertiaryContainer, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Установлено", style = type.labelLarge, color = colors.onTertiaryContainer)
                        }
                    } else if ((detail.installed?.versionCode ?: 0) > release.versionCode) {
                        VmtisTonalButton("Установлена более новая версия", {}, enabled = false, modifier = Modifier.fillMaxWidth())
                    } else VmtisTonalButton("Требуется Android API ${release.minSdk} или выше", {}, enabled = false, modifier = Modifier.fillMaxWidth())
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
                HorizontalDivider(color = colors.outlineVariant)
                Text("О приложении", style = type.titleLarge, modifier = Modifier.padding(vertical = 12.dp))
                Text(description, style = type.bodyLarge, color = colors.onSurfaceVariant)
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
            style = if (mono) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall,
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
                    VmtisPrimaryButton("Добавить", { onConfirm(state.preview as SourcePreview.Valid) }, modifier = Modifier.weight(1f))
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
