package ru.vibemoments.vmtis.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Update
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import ru.vibemoments.vmtis.catalog.IconRefresh
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import coil.compose.AsyncImage
import coil.request.ImageRequest
import ru.vibemoments.vmtis.catalog.AndroidRelease
import ru.vibemoments.vmtis.core.InstalledApp
import ru.vibemoments.vmtis.core.InstalledApp as Installed
import ru.vibemoments.vmtis.core.InstallProgress
import ru.vibemoments.vmtis.core.UpdateStatus
import ru.vibemoments.vmtis.ui.AppRowUi
import ru.vibemoments.vmtis.ui.InstallAction

/** App icon tile tinted from the feed's tintColor when available. */
@Composable
fun AppIconTile(release: AndroidRelease, size: androidx.compose.ui.unit.Dp = 56.dp) {
    if (release.packageName == ru.vibemoments.vmtis.BuildConfig.APPLICATION_ID) {
        VmtisMark(size)
        return
    }
    val tint = release.tintColor?.let { runCatching { Color(0xFF000000L or it.toLong(16)) }.getOrNull() }
    val bg = tint ?: MaterialTheme.colorScheme.primaryContainer
    val fg = if (tint != null) Color.White else MaterialTheme.colorScheme.onPrimaryContainer
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.28f))
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        if (release.iconUrl != null) {
            val context = LocalContext.current
            // Decode once at the largest displayed size, including on the catalog screen.
            val pixels = with(LocalDensity.current) { 80.dp.roundToPx() }
            val request = remember(context, release.iconUrl, pixels) {
                ImageRequest.Builder(context).data(release.iconUrl).memoryCacheKey(release.iconUrl).size(pixels).build()
            }
            key(IconRefresh.revisions.collectAsState().value[release.iconUrl]) {
                AsyncImage(
                    model = request,
                    contentDescription = null,
                    modifier = Modifier.size(size),
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                )
            }
        } else {
            Icon(
                Icons.Filled.Apps,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(size * 0.52f),
            )
        }
    }
}

/** Status action derived from installed versionCode vs release versionCode. */
@Composable
private fun StatusPill(row: AppRowUi) {
    val (label, container, onContainer, icon) = when {
        row.installedOther != null -> Quad("Установлено: ${row.installedOther.version}", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer, Icons.Filled.CheckCircle)
        row.status == UpdateStatus.UPDATE_AVAILABLE -> Quad("Доступно обновление", MaterialTheme.colorScheme.tertiaryContainer, MaterialTheme.colorScheme.onTertiaryContainer, Icons.Filled.Update)
        row.status == UpdateStatus.NOT_INSTALLED -> Quad("Не установлено", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer, Icons.Filled.Download)
        row.status == UpdateStatus.UP_TO_DATE -> Quad("Актуально", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer, Icons.Filled.CheckCircle)
        else -> Quad("Установлена новее", MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurfaceVariant, Icons.Filled.CheckCircle)
    }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(container)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = onContainer, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(5.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = onContainer, fontWeight = FontWeight.SemiBold)
    }
}

private data class Quad(val a: String, val b: Color, val c: Color, val d: androidx.compose.ui.graphics.vector.ImageVector)

/**
 * Hero catalog card: tinted app tile, prominent name, compact description,
 * channel badge, version/status row and a single clear action.
 */
@Composable
fun VmtisAppCard(
    row: AppRowUi,
    progress: InstallProgress?,
    action: InstallAction,
    onOpen: () -> Unit,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val release = row.release ?: row.app.byChannel.values.first()
    VmtisCard(onClick = onOpen, modifier = modifier) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIconTile(release)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        release.name,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        release.developerName ?: row.app.packageName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                ChannelBadge(release.channel)
            }
            val cleanDescription = release.description?.substringBefore("\n\nКанал:")
            if (!cleanDescription.isNullOrBlank()) {
                Text(
                    cleanDescription,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Версия ${release.version}",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.weight(1f))
                StatusPill(row)
            }
            if (row.installedOther != null && row.installedOther.channel != release.channel) {
                Text(
                    "На устройстве установлен канал ${row.installedOther.channel.label}. Откройте приложение, чтобы переключиться или обновить.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            when (progress) {
                is InstallProgress.Downloading -> VmtisDownloadProgress(
                    fraction = if (progress.totalBytes > 0) progress.bytesRead.toFloat() / progress.totalBytes else 0f,
                    label = "Загрузка ${progress.bytesRead * 100 / progress.totalBytes.coerceAtLeast(1)}%",
                )
                is InstallProgress.Verifying -> Text("Проверка: ${progress.stage}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                is InstallProgress.AwaitingUserConsent -> Text("Ожидание подтверждения Android…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                is InstallProgress.Failed -> Text(progress.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                else -> Unit
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (action) {
                    InstallAction.CANCEL -> VmtisOutlinedButton("Отменить", onAction, modifier = Modifier.weight(1f))
                    InstallAction.HANDOFF -> VmtisTonalButton("Установка…", onOpen, enabled = false, modifier = Modifier.weight(1f))
                    InstallAction.DOWNLOAD_AND_INSTALL, InstallAction.INSTALL -> VmtisPrimaryButton(
                        text = if (action == InstallAction.INSTALL) "Установить" else "Скачать и установить",
                        onClick = onAction,
                        modifier = Modifier.weight(1f),
                    )
                    InstallAction.UNAVAILABLE -> VmtisTonalButton("Подробнее", onOpen, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}
