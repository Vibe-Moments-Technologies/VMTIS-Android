package ru.vibemoments.vmtis

import android.os.Bundle
import androidx.compose.ui.unit.dp
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.layout.Layout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.awaitCancellation
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import ru.vibemoments.vmtis.design.VmtisFloatingDock
import ru.vibemoments.vmtis.design.VmtisTab
import ru.vibemoments.vmtis.design.VmtisTheme
import ru.vibemoments.vmtis.ui.AboutScreen
import ru.vibemoments.vmtis.ui.AddSourceSheet
import ru.vibemoments.vmtis.ui.AppDetailScreen
import ru.vibemoments.vmtis.ui.OfficialScreen
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import ru.vibemoments.vmtis.ui.StoreViewModel
import ru.vibemoments.vmtis.ui.UpdatesScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val prefs = getSharedPreferences("vmtis_ui_settings", MODE_PRIVATE)
        setContent {
            var accepted by remember { mutableStateOf(prefs.getBoolean("risk_accepted_v1", false)) }
            if (accepted) VmtisRoot() else VmtisTheme(
                darkTheme = when (prefs.getInt("dark_theme", -1)) {
                    1 -> true
                    0 -> false
                    else -> androidx.compose.foundation.isSystemInDarkTheme()
                }
            ) {
                ru.vibemoments.vmtis.ui.RiskScreen(onExit = { finish() }) {
                    prefs.edit().putBoolean("risk_accepted_v1", true).apply()
                    if (prefs.getBoolean("background_checks", true)) {
                        ru.vibemoments.vmtis.updates.UpdateWorker.schedule(applicationContext)
                    }
                    accepted = true
                }
            }
        }
    }
}

@Composable
private fun VmtisRoot() {
    val context = LocalContext.current
    val viewModel: StoreViewModel = viewModel { StoreViewModel(context.applicationContext) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var selected by rememberSaveable { mutableStateOf(if ((context as MainActivity).intent.getBooleanExtra("updates", false)) VmtisTab.UPDATES else VmtisTab.HOME) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current

    LaunchedEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshInstalledState()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        try { awaitCancellation() } finally { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    androidx.activity.compose.BackHandler(state.selectedApp != null) { viewModel.closeApp() }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        viewModel.setNotifications(true)
        viewModel.refreshInstalledState()
        if (!allowed) openNotificationSettings(context)
    }
    fun installSettings() {
        val uri = android.net.Uri.parse("package:${context.packageName}")
        runCatching { context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, uri)) }
            .onFailure { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri)) }
    }

    VmtisTheme(
        darkTheme = state.settings.darkTheme ?: androidx.compose.foundation.isSystemInDarkTheme(),
    ) {
        LaunchedEffect(state.message) {
            state.message?.let {
                snackbar.showSnackbar(it)
                viewModel.consumeMessage()
            }
        }

        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (state.selectedApp == null) {
                    VmtisFloatingDock(current = selected, updateCount = state.updates.size, onSelect = { selected = it })
                }
            },
        ) { padding ->
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(top = padding.calculateTopPadding(), bottom = if (state.selectedApp == null) 0.dp else padding.calculateBottomPadding())
                    .pointerInput(state.selectedApp != null) {
                        if (state.selectedApp == null) return@pointerInput
                        var drag = 0f
                        detectHorizontalDragGestures(
                            onHorizontalDrag = { _, amount -> drag += amount },
                            onDragEnd = {
                                if (drag > 96f) viewModel.closeApp()
                                drag = 0f
                            },
                            onDragCancel = { drag = 0f },
                        )
                    },
            ) {
                val detail = state.selectedApp
                if (detail != null) {
                    val release = detail.release
                    val key = release?.let { "${detail.sourceId}:${it.packageName}:${it.versionCode}" }.orEmpty()
                    AppDetailScreen(
                        detail = detail,
                        progress = state.installProgress[key],
                        action = release?.let { viewModel.actionFor(detail.sourceId, it, ru.vibemoments.vmtis.core.updateStatusFor(detail.installed, it)) } ?: ru.vibemoments.vmtis.ui.InstallAction.UNAVAILABLE,
                        onBack = viewModel::closeApp,
                        onChannel = viewModel::selectChannel,
                        onAction = { release?.let { if (!context.packageManager.canRequestPackageInstalls() && state.activeKey != key) installSettings() else viewModel.startOrCancel(detail.sourceId, it) } },
                    )
                } else {
                    // Keep tab compositions and scroll state, but only lay out the active screen.
                    Layout(modifier = Modifier.fillMaxSize(), content = {
                        VmtisTab.entries.forEach { tab ->
                            Box(Modifier.fillMaxSize()) {
                                when (tab) {
                                    VmtisTab.HOME -> OfficialScreen(
                                        state = state,
                                        onRefresh = { viewModel.refreshOfficial(true) },
                                        onOpen = viewModel::openApp,
                                    )
                                    VmtisTab.UPDATES -> UpdatesScreen(state, viewModel::checkUpdates, viewModel::openApp)
                                    VmtisTab.SETTINGS -> AboutScreen(
                                        state = state,
                                        onTheme = viewModel::setTheme,
                                        onBackground = viewModel::setBackgroundChecks,
                                        onPermission = ::installSettings,
                                        onNotifications = { enabled ->
                                            when {
                                                !enabled || state.canNotify -> viewModel.setNotifications(enabled)
                                                android.os.Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED ->
                                                    permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                                else -> {
                                                    viewModel.setNotifications(true)
                                                    openNotificationSettings(context)
                                                }
                                            }
                                        },
                                        onClearCache = viewModel::clearDownloadCache,
                                    )
                                }
                            }
                        }
                    }) { screens, constraints ->
                        val page = screens[selected.ordinal].measure(constraints)
                        layout(page.width, page.height) { page.place(0, 0) }
                    }
                }
            }
        }

        state.trustPrompt?.let { prompt ->
            AlertDialog(
                onDismissRequest = { viewModel.answerTrustPrompt(false) },
                title = { Text("Неподтверждённый издатель") },
                text = {
                    Text(
                        "Это первая установка «${prompt.release.name}» (${prompt.release.packageName}). " +
                            "Отпечаток подписанта не подтверждён независимо.\n${prompt.signerSha256.joinToString()}\n " +
                            "SHA-256 проверяет целостность файла, но не личность издателя. Продолжить на ваш риск?",
                    )
                },
                confirmButton = { Button(onClick = { viewModel.answerTrustPrompt(true) }) { Text("Установить") } },
                dismissButton = { TextButton(onClick = { viewModel.answerTrustPrompt(false) }) { Text("Отмена") } },
            )
        }
    }
}

private fun openNotificationSettings(context: android.content.Context) {
    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
}
