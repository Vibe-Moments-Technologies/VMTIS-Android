package ru.vibemoments.vmtis.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ru.vibemoments.vmtis.core.InstallProgress
import ru.vibemoments.vmtis.core.UpdateStatus
import ru.vibemoments.vmtis.sources.SourcePreview

@Composable
fun OfficialScreen(state: UiState, onRefresh: () -> Unit, onInstall: (String, ru.vibemoments.vmtis.catalog.AndroidRelease) -> Unit) {
    when {
        state.official.loading && state.officialRows.isEmpty() -> Centered { CircularProgressIndicator() }
        state.officialRows.isEmpty() -> Centered {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Официальный каталог пуст или недоступен", style = MaterialTheme.typography.titleMedium)
                Text(state.official.feeds.values.filterIsInstance<ru.vibemoments.vmtis.catalog.SourceFeedState.Failed>().firstOrNull()?.message ?: "", style = MaterialTheme.typography.bodySmall)
                Button(onClick = onRefresh, modifier = Modifier.padding(top = 12.dp)) { Text("Обновить") }
            }
        }
        else -> LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.official.fromCache) {
                item { Text("Показан кеш: сеть недоступна", style = MaterialTheme.typography.bodySmall) }
            }
            items(state.officialRows, key = { it.sourceId + it.app.packageName + ":" + it.release.channel.wireName }) { row ->
                AppCard(row, state.installProgress["${row.sourceId}:${row.release.packageName}"], onInstall)
            }
        }
    }
}

@Composable
fun OtherScreen(
    state: UiState,
    onPreview: (String) -> Unit,
    onConfirmAdd: (SourcePreview.Valid) -> Unit,
    onDismissPreview: () -> Unit,
    onRemove: (String) -> Unit,
    onInstall: (String, ru.vibemoments.vmtis.catalog.AndroidRelease) -> Unit,
    onSubscribe: (String, String, ru.vibemoments.vmtis.catalog.Channel) -> Unit,
) {
    var url by remember { mutableStateOf("") }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Добавить источник по HTTPS-ссылке на JSON-фид", style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("https://example.com/apps-android.json") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                Button(onClick = { onPreview(url) }, enabled = url.isNotBlank() && !state.previewLoading) { Text("Проверить") }
                if (state.previewLoading) CircularProgressIndicator(modifier = Modifier.padding(8.dp))
            }
        }
        val preview = state.preview
        if (preview is SourcePreview.Invalid) {
            item { Text("Ошибка: ${preview.message}", color = MaterialTheme.colorScheme.error) }
        }
        if (preview is SourcePreview.Valid) {
            item {
                Card {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Найден источник: ${preview.source.name}", style = MaterialTheme.typography.titleMedium)
                        Text(preview.url, style = MaterialTheme.typography.bodySmall)
                        Text("Приложений: ${preview.source.groupedApps().size}. Пропущено записей: ${preview.skipped}")
                        Text("Источник добавится как пользовательский. Он локальный и не меняет официальный каталог.", style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { onConfirmAdd(preview) }) { Text("Добавить") }
                            TextButton(onClick = onDismissPreview) { Text("Отмена") }
                        }
                    }
                }
            }
        }
        if (state.userSources.isNotEmpty()) {
            item { HorizontalDivider() }
            item { Text("Мои источники", style = MaterialTheme.typography.titleSmall) }
            items(state.userSources, key = { it.id }) { source ->
                Card {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(source.name, fontWeight = FontWeight.SemiBold)
                            Text(source.url, style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(onClick = { onRemove(source.id) }) { Text("Удалить") }
                    }
                }
            }
        }
        if (state.userRows.isNotEmpty()) {
            item { HorizontalDivider() }
            item { Text("Приложения из моих источников", style = MaterialTheme.typography.titleSmall) }
            items(state.userRows, key = { "u:" + it.sourceId + it.app.packageName + ":" + it.release.channel.wireName }) { row ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    AppCard(row, state.installProgress["${row.sourceId}:${row.release.packageName}"], onInstall, showChannels = true, onSubscribe = onSubscribe)
                }
            }
        }
    }
}

@Composable
fun UpdatesScreen(state: UiState, onCheck: () -> Unit, onInstall: (String, ru.vibemoments.vmtis.catalog.AndroidRelease) -> Unit) {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = onCheck) { Text("Проверить обновления") }
            if (state.updatesError != null) Text("Ошибка: ${state.updatesError}", style = MaterialTheme.typography.bodySmall)
        }
        if (!state.updatesChecked) {
            Text("Проверка идёт по подпискам на каналы ваших источников. Обновления устанавливаются только по вашему действию.", style = MaterialTheme.typography.bodyMedium)
        } else if (state.updates.isEmpty()) {
            Text("Обновлений не найдено", style = MaterialTheme.typography.bodyMedium)
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                items(state.updates, key = { it.sourceId + it.release.packageName }) { c ->
                    Card {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(c.release.name, style = MaterialTheme.typography.titleMedium)
                            Text("Установлено: ${c.installed.versionName} (${c.installed.versionCode})", style = MaterialTheme.typography.bodySmall)
                            Text("Доступно: ${c.release.version} (${c.release.versionCode}) · ${c.release.channel.label}", style = MaterialTheme.typography.bodySmall)
                            Button(onClick = { onInstall(c.sourceId, c.release) }) { Text("Обновить") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AboutScreen(state: UiState) {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("VMT Insider Store", style = MaterialTheme.typography.headlineSmall)
        Text("Нативный Android-клиент для установки приложений VMT и явно добавленных источников.", style = MaterialTheme.typography.bodyMedium)
        Text("Официальные источники: ${state.official.feeds.size}", style = MaterialTheme.typography.bodySmall)
        Text("Мои источники: ${state.userSources.size}", style = MaterialTheme.typography.bodySmall)
        HorizontalDivider()
        Text(
            "Безопасность: хеш из фида проверяет целостность, но не подтверждает издателя. " +
                "Установка выполняется средствами Android с его обычными проверками подписи и согласия. " +
                "Пользовательские источники хранятся только на устройстве.",
            style = MaterialTheme.typography.bodySmall,
        )
        Text("Лицензия: GPL-3.0-only · Версия ${ru.vibemoments.vmtis.BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun AppCard(
    row: AppRowUi,
    progress: InstallProgress?,
    onInstall: (String, ru.vibemoments.vmtis.catalog.AndroidRelease) -> Unit,
    showChannels: Boolean = false,
    onSubscribe: (String, String, ru.vibemoments.vmtis.catalog.Channel) -> Unit = { _, _, _ -> },
) {
    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(row.release.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(row.release.developerName ?: row.app.packageName, style = MaterialTheme.typography.bodySmall)
                }
                AssistChip(onClick = {}, label = { Text(row.release.channel.label) })
            }
            Text("Версия ${row.release.version} (${row.release.versionCode})", style = MaterialTheme.typography.bodySmall)
            row.release.description?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 3) }
            Text(statusText(row.status, row.installed), style = MaterialTheme.typography.bodySmall)
            if (showChannels && row.app.byChannel.size > 1) {
                Text("Подписка на канал:", style = MaterialTheme.typography.labelSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.app.byChannel.keys.sortedBy { it.ordinal }.forEach { ch ->
                        AssistChip(
                            onClick = { onSubscribe(row.sourceId, row.app.packageName, ch) },
                            label = { Text(ch.label) },
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (row.status) {
                    UpdateStatus.UPDATE_AVAILABLE, UpdateStatus.NOT_INSTALLED -> {
                        Button(
                            onClick = { onInstall(row.sourceId, row.release) },
                            enabled = progress !is InstallProgress.Downloading,
                        ) { Text(if (row.status == UpdateStatus.UPDATE_AVAILABLE) "Обновить" else "Установить") }
                    }
                    UpdateStatus.UP_TO_DATE -> OutlinedButton(onClick = {}, enabled = false) { Text("Актуально") }
                    UpdateStatus.DOWNGRADE_OR_SAME_FAMILY -> OutlinedButton(onClick = {}, enabled = false) { Text("Версия новее") }
                }
                if (showChannels) {
                    OutlinedButton(
                        onClick = { onSubscribe(row.sourceId, row.app.packageName, row.release.channel) },
                    ) { Text("Следить за ${row.release.channel.label}") }
                }
            }
            if (progress is InstallProgress.Downloading && progress.totalBytes > 0) {
                Text("Загрузка ${progress.bytesRead * 100 / progress.totalBytes}%", style = MaterialTheme.typography.bodySmall)
            }
            if (progress is InstallProgress.Verifying) {
                Text("Проверка: ${progress.stage}", style = MaterialTheme.typography.bodySmall)
            }
            if (progress is InstallProgress.AwaitingUserConsent) {
                Text("Ожидание подтверждения Android…", style = MaterialTheme.typography.bodySmall)
            }
            if (progress is InstallProgress.Failed) {
                Text(progress.reason, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private fun statusText(status: UpdateStatus, installed: ru.vibemoments.vmtis.core.InstalledApp?): String = when (status) {
    UpdateStatus.NOT_INSTALLED -> "Не установлено"
    UpdateStatus.UP_TO_DATE -> "Установлено: ${installed?.versionName}"
    UpdateStatus.UPDATE_AVAILABLE -> "Установлено: ${installed?.versionName} → доступно обновление"
    UpdateStatus.DOWNGRADE_OR_SAME_FAMILY -> "Установлена более новая версия: ${installed?.versionName}"
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
}
