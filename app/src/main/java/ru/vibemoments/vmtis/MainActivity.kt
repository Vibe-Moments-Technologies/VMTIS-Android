package ru.vibemoments.vmtis

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Alignment
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.awaitCancellation
import ru.vibemoments.vmtis.design.VmtisFloatingDock
import ru.vibemoments.vmtis.design.VmtisTab
import ru.vibemoments.vmtis.design.VmtisTheme
import ru.vibemoments.vmtis.core.InstallProgress
import ru.vibemoments.vmtis.ui.HelpSheet
import ru.vibemoments.vmtis.ui.HelpTopic
import ru.vibemoments.vmtis.ui.AboutScreen
import ru.vibemoments.vmtis.ui.AppDetailScreen
import ru.vibemoments.vmtis.ui.OfficialScreen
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
                    prefs.edit { putBoolean("risk_accepted_v1", true) }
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
    val viewModel: StoreViewModel = viewModel { StoreViewModel(context.applicationContext as VmtisApplication) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var selected by rememberSaveable { mutableStateOf(if ((context as MainActivity).intent.getBooleanExtra("updates", false)) VmtisTab.UPDATES else VmtisTab.HOME) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current

    var helpOpen by rememberSaveable { mutableStateOf(false) }
    var topic by rememberSaveable { mutableStateOf<HelpTopic?>(null) }
    var clearDownloads by rememberSaveable { mutableStateOf(false) }
    var permissionHelp by rememberSaveable { mutableStateOf(false) }
    var askedNotifications by rememberSaveable { mutableStateOf(false) }
    var enablingNotifications by rememberSaveable { mutableStateOf(false) }
    fun help(value: HelpTopic?) {
        topic = value
        helpOpen = true
    }

    LaunchedEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.setForeground(true)
                if (enablingNotifications) {
                    enablingNotifications = false
                    viewModel.setNotifications(viewModel.state.value.canNotify)
                }
            }
            if (event == Lifecycle.Event.ON_PAUSE) viewModel.setForeground(false)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        try { awaitCancellation() } finally {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.setForeground(false)
        }
    }

    androidx.activity.compose.BackHandler(state.selectedApp != null) { viewModel.closeApp() }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        viewModel.setNotifications(allowed)
        viewModel.refreshInstalledState()
        if (!allowed) viewModel.showMessage("Уведомления выключены. Проверять обновления можно вручную.")
    }
    val packageUri = "package:${context.packageName}".toUri()
    fun openSettings(intent: Intent): Boolean = runCatching { context.startActivity(intent) }
        .recoverCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)) }
        .onFailure { viewModel.showMessage("Откройте настройки VMTIS вручную в разделе «Приложения» Android.") }
        .isSuccess
    fun installSettings() {
        openSettings(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, packageUri))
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

        val detail = state.selectedApp
        val release = detail?.release
        val key = release?.let { "${detail.sourceId}:${it.packageName}:${it.versionCode}" }.orEmpty()
        val progress = state.installProgress[key]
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
                    .padding(padding)
                    .wrapContentWidth(Alignment.CenterHorizontally)
                    .widthIn(max = 680.dp)
                    .pointerInput(state.selectedApp != null) {
                        if (state.selectedApp == null) return@pointerInput
                        val threshold = 48.dp.toPx()
                        var drag = 0f
                        detectHorizontalDragGestures(
                            onHorizontalDrag = { _, amount -> drag += amount },
                            onDragEnd = {
                                if (drag > threshold) viewModel.closeApp()
                                drag = 0f
                            },
                            onDragCancel = { drag = 0f },
                        )
                    },
            ) {
                if (detail != null) {
                    AppDetailScreen(
                        detail = detail,
                        canInstall = state.canInstall,
                        progress = progress,
                        onHelp = ::help,
                        checking = state.updatesChecking,
                        onRefresh = viewModel::checkUpdates,
                        action = release?.let { viewModel.actionFor(detail.sourceId, it, ru.vibemoments.vmtis.core.updateStatusFor(detail.installed, it)) } ?: ru.vibemoments.vmtis.ui.InstallAction.UNAVAILABLE,
                        onBack = viewModel::closeApp,
                        onChannel = viewModel::selectChannel,
                        onAction = {
                            if (release != null) {
                                if (state.activeKey == null && !context.packageManager.canRequestPackageInstalls()) {
                                    installSettings()
                                } else viewModel.startOrCancel(detail.sourceId, release)
                            }
                        },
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
                                        onHelp = { help(HelpTopic.CATALOG) },
                                    )
                                    VmtisTab.UPDATES -> UpdatesScreen(state, viewModel::checkUpdates, viewModel::openApp) { help(HelpTopic.CATALOG) }
                                    VmtisTab.SETTINGS -> AboutScreen(
                                        state = state,
                                        onTheme = viewModel::setTheme,
                                        onBackground = viewModel::setBackgroundChecks,
                                        onPermission = ::installSettings,
                                        onNotifications = { enabled ->
                                            when {
                                                !enabled || state.canNotify -> viewModel.setNotifications(enabled)
                                                !askedNotifications && android.os.Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED -> {
                                                    askedNotifications = true
                                                    permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                                                }
                                                else -> permissionHelp = true
                                            }
                                        },
                                        onClearCache = { clearDownloads = true },
                                        onRemoveInstalled = viewModel::setRemoveInstalledApks,
                                        onHelp = { help(null) },
                                        onMessage = viewModel::showMessage,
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

        if (helpOpen) HelpSheet(topic, (progress as? InstallProgress.Failed)?.issue, state.official) { helpOpen = false }
        if (clearDownloads) AlertDialog(
            onDismissRequest = { clearDownloads = false },
            title = { Text("Очистить загрузки?") },
            text = { Text("Сохранённые APK придётся скачать заново. Приложения и их данные останутся на устройстве.") },
            confirmButton = { TextButton(onClick = {
                clearDownloads = false
                viewModel.clearDownloadCache()
            }) { Text("Очистить") } },
            dismissButton = { TextButton(onClick = { clearDownloads = false }) { Text("Отмена") } },
        )
        if (permissionHelp) AlertDialog(
            onDismissRequest = { permissionHelp = false },
            title = { Text("Разрешить уведомления?") },
            text = { Text("В настройках Android включите уведомления VMTIS и категорию «Обновления». Магазин сообщит о новых версиях. Установку всегда запускаете вы.") },
            confirmButton = { TextButton(onClick = {
                permissionHelp = false
                enablingNotifications = openSettings(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
            }) { Text("Открыть настройки") } },
            dismissButton = { TextButton(onClick = { permissionHelp = false }) { Text("Отмена") } },
        )
        state.trustPrompt?.let { prompt ->
            AlertDialog(
                onDismissRequest = { viewModel.answerTrustPrompt(false) },
                title = { Text("Неподтверждённый издатель") },
                text = {
                    SelectionContainer {
                        Text(
                            "Вы устанавливаете «${prompt.release.name}» (\u2066${prompt.release.packageName}\u2069). " +
                                "Магазин проверил целостность APK. Личность издателя не подтверждена. " +
                                "Сверьте отпечаток сертификата с данными разработчика. Если сомневаетесь, отмените установку." +
                                "\n\nSHA-256\n${prompt.signerSha256.joinToString("\n")}",
                            Modifier.verticalScroll(rememberScrollState()),
                        )
                    }
                },
                confirmButton = { Button(onClick = { viewModel.answerTrustPrompt(true) }) { Text("Продолжить") } },
                dismissButton = { TextButton(onClick = { viewModel.answerTrustPrompt(false) }) { Text("Отмена") } },
            )
        }
    }
}
