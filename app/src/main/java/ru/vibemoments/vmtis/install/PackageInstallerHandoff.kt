package ru.vibemoments.vmtis.install

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

/**
 * Hands a verified APK to Android's PackageInstaller session API. Android performs all
 * signature, downgrade and consent checks; this class only reports the resulting status.
 */
class PackageInstallerHandoff(private val context: Context) {

    suspend fun install(file: File): String = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val packageInstaller = pm.packageInstaller
        val action = "${context.packageName}.INSTALL_STATUS"
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        val sessionId = packageInstaller.createSession(params)
        val callbackIntent = Intent(action).setPackage(context.packageName)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        val pendingIntent = PendingIntent.getBroadcast(context, sessionId, callbackIntent, flags)

        suspendCancellableCoroutine { cont ->
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context, intent: Intent) {
                    val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                    val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                    context.unregisterReceiver(this)
                    if (!cont.isActive) return
                    cont.resume(describe(status, message))
                }
            }
            val filter = IntentFilter(action)
            if (Build.VERSION.SDK_INT >= 33) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                context.registerReceiver(receiver, filter)
            }
            cont.invokeOnCancellation { runCatching { context.unregisterReceiver(receiver) } }

            runCatching {
                packageInstaller.openSession(sessionId).use { session ->
                    file.inputStream().use { input ->
                        session.openWrite("base.apk", 0, file.length()).use { output ->
                            input.copyTo(output, 64 * 1024)
                            session.fsync(output)
                        }
                    }
                    session.commit(pendingIntent.intentSender)
                }
            }.onFailure { e ->
                runCatching { packageInstaller.abandonSession(sessionId) }
                runCatching { context.unregisterReceiver(receiver) }
                if (cont.isActive) cont.resume("Ошибка подготовки установки: ${e.message ?: e::class.simpleName}")
            }
        }
    }

    private fun describe(status: Int, message: String?): String = when (status) {
        PackageInstaller.STATUS_SUCCESS -> "Установлено"
        PackageInstaller.STATUS_FAILURE_ABORTED -> "Установка отменена пользователем"
        PackageInstaller.STATUS_FAILURE_BLOCKED -> "Установка заблокирована Android (проверьте разрешение на установку)"
        PackageInstaller.STATUS_FAILURE_CONFLICT -> "Конфликт подписи или версии с уже установленным приложением"
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "APK несовместим с этим устройством"
        PackageInstaller.STATUS_FAILURE_INVALID -> "APK повреждён или не прошёл проверку Android"
        PackageInstaller.STATUS_FAILURE_STORAGE -> "Недостаточно места для установки"
        else -> "Ошибка установки (код $status): ${message.orEmpty()}"
    }
}

/** Builds a content URI for sharing a cached APK with the system installer. */
internal fun apkContentUri(context: Context, file: File) =
    FileProvider.getUriForFile(context, "${context.packageName}.files", file)
