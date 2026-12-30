package ru.vibemoments.vmtis.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ru.vibemoments.vmtis.BuildConfig
import ru.vibemoments.vmtis.catalog.OfficialCatalogState
import ru.vibemoments.vmtis.catalog.SourceFeedState
import ru.vibemoments.vmtis.core.InstallIssue
import ru.vibemoments.vmtis.design.VmtisCard
import ru.vibemoments.vmtis.design.VmtisOutlinedButton
import ru.vibemoments.vmtis.design.VmtisPrimaryButton

internal enum class HelpTopic(val title: String, val hint: String) {
    CATALOG("Каталог и обновления", "Проверьте подключение к интернету и нажмите кнопку обновления в правом верхнем углу. Если один источник недоступен, остальные приложения можно обновлять. Сохранённые версии могут устареть."),
    CHANNELS("Как выбрать канал", "Stable — стабильные версии. Beta добавляет тестовые, Dev — ещё и ранние сборки. Магазин выбирает самую новую версию из этих каналов. Смена канала не откатывает приложение."),
    INSTALL("Установка APK", "Разрешите установку для этого магазина в настройках Android. Вернитесь в карточку и нажмите кнопку установки ещё раз. Если Android отклонил обновление, проверьте подпись и версию. Удаление приложения может привести к потере данных."),
    NOTIFICATIONS("Уведомления", "Включите фоновую проверку и уведомления в разделе «Другое». Android может отложить проверку при экономии заряда. Проверить версии вручную можно на вкладке «Обновления»."),
}

// Only app-owned values go into a report. Feed text and exception messages stay out.
internal fun supportReport(topic: HelpTopic, issue: InstallIssue?, api: Int, catalog: OfficialCatalogState): String = buildString {
    appendLine("VMT Insider Store ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})" +
        if (BuildConfig.DEBUG) " · debug" else "")
    appendLine("Android API $api")
    append("Раздел — ${topic.title}")
    if (topic == HelpTopic.INSTALL && issue != null) append("\nКод ошибки — ${issue.name}")
    if (topic == HelpTopic.CATALOG) {
        val feeds = catalog.feeds.values
        val ready = feeds.filterIsInstance<SourceFeedState.Ready>()
        append("\nИсточников — ${feeds.size}, из кеша — ${ready.count { it.fromCache }}, недоступно — ${feeds.count { it is SourceFeedState.Failed }}")
        append("\nПропущено записей — ${ready.sumOf { it.skipped }}")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HelpSheet(initialTopic: HelpTopic?, issue: InstallIssue?, catalog: OfficialCatalogState, onClose: () -> Unit) {
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    var topic by remember { mutableStateOf(initialTopic) }
    var feedback by remember { mutableStateOf<String?>(null) }
    val selected = topic
    val type = MaterialTheme.typography
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        LazyColumn(Modifier.fillMaxWidth().padding(horizontal = 22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("Помощь и поддержка", Modifier.weight(1f).semantics { heading() }, style = type.titleLarge)
                    TextButton(onClick = onClose) { Text("Закрыть") }
                }
            }
            if (selected == null) {
                item { Text("Выберите тему, чтобы посмотреть подсказку или подготовить обращение.", color = colors.onSurfaceVariant) }
                HelpTopic.entries.forEach { choice ->
                    item {
                        VmtisCard(onClick = { topic = choice }) {
                            Text(choice.title, Modifier.padding(18.dp), style = type.titleMedium)
                        }
                    }
                }
            } else {
                val report = supportReport(selected, issue, Build.VERSION.SDK_INT, catalog)
                item {
                    Text(selected.title, style = type.titleMedium, color = colors.primary)
                    Text(selected.hint, Modifier.padding(top = 6.dp), style = type.bodyMedium)
                }
                item {
                    VmtisCard {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Текст отчёта", style = type.titleMedium)
                            SelectionContainer { Text(report, style = type.bodyMedium) }
                            Text("Отправка только по вашему выбору. В сообщении опишите, что вы нажали и что произошло. Не добавляйте пароли или личные данные.",
                                style = type.bodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        VmtisOutlinedButton("Копировать", {
                            feedback = runCatching {
                                context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("VMTIS", report))
                                "Отчёт скопирован"
                            }.getOrDefault("Выделите текст отчёта и скопируйте вручную.")
                        }, modifier = Modifier.weight(1f))
                        VmtisPrimaryButton("Поделиться", {
                            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report)
                            runCatching { context.startActivity(Intent.createChooser(send, "Поделиться отчётом")) }
                                .onFailure { feedback = "Не удалось открыть список приложений. Скопируйте отчёт." }
                        }, modifier = Modifier.weight(1f))
                    }
                    feedback?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = type.bodyMedium) }
                }
                item {
                    Text("Обращения на GitHub публичны. Вставьте отчёт и описание проблемы в форму самостоятельно.",
                        style = type.bodySmall, color = colors.onSurfaceVariant)
                    TextButton(onClick = {
                        runCatching { uri.openUri("https://github.com/Vibe-Moments-Technologies/VMTIS-Android/issues/new") }
                            .onFailure { feedback = "Не удалось открыть GitHub. Проверьте, установлен ли браузер." }
                    }) { Text("Открыть форму на GitHub ↗") }
                }
                item { TextButton(onClick = { topic = null; feedback = null }) { Text("Все темы помощи") } }
            }
            item { androidx.compose.foundation.layout.Spacer(Modifier.padding(6.dp)) }
        }
    }
}
