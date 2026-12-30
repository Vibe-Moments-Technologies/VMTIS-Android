package ru.vibemoments.vmtis.install

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import ru.vibemoments.vmtis.core.InstallIssue
import java.io.File

/**
 * Hands a verified APK to the Android system installer via the public
 * ACTION_INSTALL_PACKAGE flow. Android performs all consent, signature and
 * downgrade checks. Returns immediately after launching the system UI;
 * the outcome is observed through PackageManager events and foreground refresh.
 */
class PackageInstallerHandoff(private val context: Context) {

    fun install(file: File) {
        try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
            val intent = Intent(Intent.ACTION_INSTALL_PACKAGE).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            throw InstallFailure(
                "Не удалось открыть установщик Android. Проверьте разрешение на установку приложений.",
                InstallIssue.INSTALLER
            )
        }
    }
}
