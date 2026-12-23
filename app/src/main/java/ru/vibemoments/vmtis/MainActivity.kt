package ru.vibemoments.vmtis

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import ru.vibemoments.vmtis.ui.AboutScreen
import ru.vibemoments.vmtis.ui.OfficialScreen
import ru.vibemoments.vmtis.ui.OtherScreen
import ru.vibemoments.vmtis.ui.StoreViewModel
import ru.vibemoments.vmtis.ui.UpdatesScreen
import ru.vibemoments.vmtis.ui.theme.VmtisTheme

private data class StoreTab(val title: String, val icon: ImageVector)

private val tabs = listOf(
    StoreTab("Главная", Icons.Filled.Home),
    StoreTab("Другие", Icons.Filled.Add),
    StoreTab("Обновления", Icons.Filled.Update),
    StoreTab("Другое", Icons.Filled.MoreHoriz),
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { VmtisTheme { StoreApp() } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StoreApp() {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val context = LocalContext.current
    val viewModel: StoreViewModel = viewModel { StoreViewModel(context) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text(tabs[selected].title) }) },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { index, tab ->
                    NavigationBarItem(
                        selected = selected == index,
                        onClick = { selected = index },
                        icon = { Icon(tab.icon, contentDescription = tab.title) },
                        label = { Text(tab.title, style = MaterialTheme.typography.labelSmall) },
                    )
                }
            }
        },
    ) { padding ->
        val modifier = Modifier.fillMaxSize().padding(padding)
        when (selected) {
            0 -> OfficialScreen(state, onRefresh = { viewModel.refreshOfficial(true) }, onInstall = viewModel::install)
            1 -> OtherScreen(
                state = state,
                onPreview = viewModel::previewSource,
                onConfirmAdd = viewModel::confirmAddSource,
                onDismissPreview = viewModel::dismissPreview,
                onRemove = viewModel::removeSource,
                onInstall = viewModel::install,
                onSubscribe = viewModel::subscribe,
            )
            2 -> UpdatesScreen(state, onCheck = viewModel::checkUpdates, onInstall = viewModel::install)
            else -> Box(modifier) { AboutScreen(state) }
        }
    }

    state.trustPrompt?.let { prompt ->
        AlertDialog(
            onDismissRequest = { viewModel.answerTrustPrompt(false) },
            title = { Text("Неподтверждённый издатель") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Это первая установка «${prompt.release.name}» (${prompt.release.packageName}). " +
                            "Фид не содержит независимо подтверждённого отпечатка подписанта. " +
                            "SHA-256 проверяет только целостность файла, но не личность издателя.",
                    )
                    if (prompt.signerSha256.isNotEmpty()) {
                        Text(
                            "Отпечаток сертификата из APK: ${prompt.signerSha256.first().take(16)}…",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Text("Продолжить установку на ваш риск?", style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = { Button(onClick = { viewModel.answerTrustPrompt(true) }) { Text("Установить") } },
            dismissButton = { TextButton(onClick = { viewModel.answerTrustPrompt(false) }) { Text("Отмена") } },
        )
    }
}
